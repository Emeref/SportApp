package com.example.sportapp.presentation.workout

import android.content.Context
import android.util.Log
import com.example.sportapp.data.db.WorkoutDao
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.presentation.settings.SettingsManager
import com.google.gson.GsonBuilder
import com.google.gson.stream.JsonWriter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

data class WearElevationMigrationReport(
    val recalculatedCount: Int,
    val skippedCount: Int,
    val failedWorkoutIds: List<Long>,
    val backupFilePath: String?
)

/**
 * Jednorazowa automatyczna migracja przewyższeń w lokalnej bazie zegarka (`:wear`):
 * - Przetwarza wyłącznie zakończone treningi (`isFinished = 1`), nie naruszając aktywnej sesji ani flagi `isSynced`.
 * - Tworzy strumieniową kopię zapasową przed zmianą, weryfikuje spójność po zapisie i przywraca oryginał w razie problemu.
 */
@Singleton
class WearElevationMigrationManager internal constructor(
    private val context: Context,
    private val workoutDao: WorkoutDao,
    private val settingsManager: SettingsManager,
    private val postWriteHook: (suspend (Long) -> Unit)? = null
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        workoutDao: WorkoutDao,
        settingsManager: SettingsManager
    ) : this(
        context = context,
        workoutDao = workoutDao,
        settingsManager = settingsManager,
        postWriteHook = null
    )

    private val gson = GsonBuilder().serializeSpecialFloatingPointValues().create()
    private val migrationMutex = Mutex()
    private val migrationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun triggerMigrationIfNeeded() {
        migrationScope.launch {
            try {
                runMigrationIfNeeded()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Unexpected error during Wear elevation migration", e)
            }
        }
    }

    suspend fun runMigrationIfNeeded(): WearElevationMigrationReport? = migrationMutex.withLock {
        val currentVersion = settingsManager.getElevationMigrationVersion()
        if (currentVersion >= TARGET_MIGRATION_VERSION) {
            return@withLock null
        }
        val onlyIndoor = currentVersion >= 1

        val report = withContext(Dispatchers.IO) { executeMigration(onlyIndoor = onlyIndoor) }
        if (report != null) {
            settingsManager.setElevationMigrationVersion(TARGET_MIGRATION_VERSION)
        }
        report
    }

    private suspend fun executeMigration(onlyIndoor: Boolean): WearElevationMigrationReport? {
        val workouts = workoutDao.getAllFinishedWorkoutsOnce()
        if (workouts.isEmpty()) {
            return WearElevationMigrationReport(
                recalculatedCount = 0,
                skippedCount = 0,
                failedWorkoutIds = emptyList(),
                backupFilePath = null
            )
        }

        val candidateWorkouts = if (onlyIndoor) workouts.filter { it.isIndoor } else workouts
        val preFilteredOutCount = workouts.size - candidateWorkouts.size
        if (candidateWorkouts.isEmpty()) {
            return WearElevationMigrationReport(
                recalculatedCount = 0,
                skippedCount = workouts.size,
                failedWorkoutIds = emptyList(),
                backupFilePath = null
            )
        }

        val backupResult = createPreMigrationBackup(candidateWorkouts)
        if (backupResult == null) {
            Log.e(TAG, "Aborting Wear elevation migration: unable to write backup file")
            return null
        }
        val (backupFile, eligibleIds) = backupResult
        if (eligibleIds.isEmpty()) {
            backupFile?.delete()
            return WearElevationMigrationReport(
                recalculatedCount = 0,
                skippedCount = workouts.size,
                failedWorkoutIds = emptyList(),
                backupFilePath = null
            )
        }

        var recalculatedCount = 0
        var skippedCount = preFilteredOutCount + (candidateWorkouts.size - eligibleIds.size)
        val failedIds = mutableListOf<Long>()

        for (listedWorkout in candidateWorkouts) {
            if (listedWorkout.id !in eligibleIds) continue

            val originalWorkout = workoutDao.getWorkoutById(listedWorkout.id) ?: continue
            if (!originalWorkout.isFinished) continue
            val originalPoints = workoutDao.getPointsForWorkout(originalWorkout.id)
            if (originalPoints.none { it.altitude != null && it.altitude.isFinite() }) {
                skippedCount++
                continue
            }

            try {
                val (updatedWorkout, updatedPoints) = withContext(Dispatchers.Default) {
                    computeRecalculated(originalWorkout, originalPoints)
                }

                val updated = workoutDao.updateWorkoutElevationWithPoints(updatedWorkout, updatedPoints)
                if (!updated) {
                    skippedCount++
                    continue
                }
                postWriteHook?.invoke(originalWorkout.id)

                val reloadedWorkout = workoutDao.getWorkoutById(originalWorkout.id)
                if (reloadedWorkout == null) {
                    skippedCount++
                    continue
                }
                val reloadedPoints = workoutDao.getPointsForWorkout(originalWorkout.id)

                val mismatch = verifyPostUpdateConsistency(
                    originalWorkout = originalWorkout,
                    originalPoints = originalPoints,
                    expectedWorkout = updatedWorkout,
                    expectedPoints = updatedPoints,
                    reloadedWorkout = reloadedWorkout,
                    reloadedPoints = reloadedPoints
                )
                if (mismatch != null) {
                    throw IllegalStateException(mismatch)
                }
                recalculatedCount++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Wear elevation migration failed for workout id=${originalWorkout.id}; restoring backup", e)
                restoreAndVerifyOriginal(originalWorkout, originalPoints)
                failedIds.add(originalWorkout.id)
            }
        }

        val retainedBackup = if (failedIds.isEmpty()) {
            backupFile?.delete()
            null
        } else {
            backupFile?.absolutePath
        }

        return WearElevationMigrationReport(
            recalculatedCount = recalculatedCount,
            skippedCount = skippedCount,
            failedWorkoutIds = failedIds,
            backupFilePath = retainedBackup
        )
    }

    private suspend fun createPreMigrationBackup(
        workouts: List<WorkoutEntity>
    ): Pair<File?, Set<Long>>? {
        val eligibleIds = LinkedHashSet<Long>()
        val backupDir = File(context.filesDir, BACKUP_DIR_NAME)
        val tempFile = File(backupDir, "pre_migration_v${TARGET_MIGRATION_VERSION}.tmp.json")
        val targetFile = File(backupDir, "pre_migration_v${TARGET_MIGRATION_VERSION}.json")

        return try {
            if (!backupDir.exists() && !backupDir.mkdirs()) {
                return null
            }
            FileOutputStream(tempFile).use { fos ->
                JsonWriter(BufferedWriter(OutputStreamWriter(fos, Charsets.UTF_8))).use { writer ->
                    writer.isLenient = true
                    writer.beginObject()
                    writer.name("migrationVersion").value(TARGET_MIGRATION_VERSION)
                    writer.name("createdAt").value(System.currentTimeMillis())
                    writer.name("workouts").beginArray()
                    for (workout in workouts) {
                        val points = workoutDao.getPointsForWorkout(workout.id)
                        if (points.none { it.altitude != null && it.altitude.isFinite() }) continue
                        eligibleIds.add(workout.id)

                        writer.beginObject()
                        writer.name("workout")
                        gson.toJson(workout, WorkoutEntity::class.java, writer)
                        writer.name("points").beginArray()
                        for (pt in points) {
                            gson.toJson(pt, WorkoutPointEntity::class.java, writer)
                        }
                        writer.endArray()
                        writer.endObject()
                    }
                    writer.endArray()
                    writer.endObject()
                }
            }

            if (eligibleIds.isEmpty()) {
                tempFile.delete()
                return null to emptySet()
            }

            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            targetFile to eligibleIds
        } catch (e: CancellationException) {
            tempFile.delete()
            throw e
        } catch (e: Exception) {
            tempFile.delete()
            Log.e(TAG, "Failed to create Wear elevation backup", e)
            null
        }
    }

    private fun computeRecalculated(
        originalWorkout: WorkoutEntity,
        originalPoints: List<WorkoutPointEntity>
    ): Pair<WorkoutEntity, List<WorkoutPointEntity>> {
        val series = ElevationProcessor.processPoints(
            points = originalPoints,
            baseType = originalWorkout.baseType,
            isIndoor = originalWorkout.isIndoor
        )
        if (!series.totalAscent.isFinite() || series.totalAscent < 0.0 ||
            !series.totalDescent.isFinite() || series.totalDescent < 0.0
        ) {
            throw IllegalStateException("Computed non-finite or negative Wear elevation totals")
        }
        if (series.perPointAscent.size != originalPoints.size ||
            series.perPointDescent.size != originalPoints.size
        ) {
            throw IllegalStateException("Computed Wear per-point elevation size mismatch")
        }

        val updatedPoints = originalPoints.mapIndexed { idx, pt ->
            pt.copy(
                totalAscent = if (pt.totalAscent != null) series.perPointAscent[idx] else null,
                totalDescent = if (pt.totalDescent != null) series.perPointDescent[idx] else null
            )
        }

        val updatedWorkout = originalWorkout.copy(
            totalAscent = series.totalAscent,
            totalDescent = series.totalDescent,
            maxAltitude = series.maxAltitude ?: originalWorkout.maxAltitude,
            minAltitude = series.minAltitude ?: originalWorkout.minAltitude
        )

        return updatedWorkout to updatedPoints
    }

    private suspend fun restoreAndVerifyOriginal(
        originalWorkout: WorkoutEntity,
        originalPoints: List<WorkoutPointEntity>
    ) {
        try {
            val restored = workoutDao.restoreWorkoutBackup(originalWorkout, originalPoints)
            if (!restored) return
            val afterWorkout = workoutDao.getWorkoutById(originalWorkout.id)
            val afterPoints = workoutDao.getPointsForWorkout(originalWorkout.id)
            val elevationMatch = afterWorkout != null &&
                afterWorkout.totalAscent == originalWorkout.totalAscent &&
                afterWorkout.totalDescent == originalWorkout.totalDescent &&
                afterWorkout.maxAltitude == originalWorkout.maxAltitude &&
                afterWorkout.minAltitude == originalWorkout.minAltitude
            if (!elevationMatch || afterPoints != originalPoints) {
                Log.e(TAG, "Wear rollback verification mismatch for workout id=${originalWorkout.id}")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to restore Wear backup for workout id=${originalWorkout.id}", e)
        }
    }

    companion object {
        private const val TAG = "WearElevationMigration"
        const val TARGET_MIGRATION_VERSION = 2
        const val BACKUP_DIR_NAME = "elevation_migration_backup"
        private const val FLOAT_TOLERANCE_M = 0.05

        internal fun verifyPostUpdateConsistency(
            originalWorkout: WorkoutEntity,
            originalPoints: List<WorkoutPointEntity>,
            expectedWorkout: WorkoutEntity,
            expectedPoints: List<WorkoutPointEntity>,
            reloadedWorkout: WorkoutEntity?,
            reloadedPoints: List<WorkoutPointEntity>
        ): String? {
            if (reloadedWorkout == null) return "reloaded_workout_missing"

            // Wszystkie niemodyfikowalne pola nie-wysokościowe muszą pozostać identyczne 1:1
            // (flaga isSynced może zostać równolegle ustawiona na true przez WearSyncService i nie jest nadpisywana)
            val nonElevationCheck = reloadedWorkout.copy(
                totalAscent = originalWorkout.totalAscent,
                totalDescent = originalWorkout.totalDescent,
                maxAltitude = originalWorkout.maxAltitude,
                minAltitude = originalWorkout.minAltitude,
                isSynced = originalWorkout.isSynced,
                hcSessionId = originalWorkout.hcSessionId
            )
            if (nonElevationCheck != originalWorkout) {
                return "workout_non_elevation_fields_changed"
            }

            val newAsc = reloadedWorkout.totalAscent ?: return "workout_ascent_null"
            val newDesc = reloadedWorkout.totalDescent ?: return "workout_descent_null"
            val expAsc = expectedWorkout.totalAscent ?: return "expected_ascent_null"
            val expDesc = expectedWorkout.totalDescent ?: return "expected_descent_null"
            if (!newAsc.isFinite() || newAsc < 0.0 || !newDesc.isFinite() || newDesc < 0.0) {
                return "workout_elevation_invalid"
            }
            if (abs(newAsc - expAsc) > FLOAT_TOLERANCE_M || abs(newDesc - expDesc) > FLOAT_TOLERANCE_M) {
                return "workout_elevation_mismatch"
            }

            val minAlt = reloadedWorkout.minAltitude
            val maxAlt = reloadedWorkout.maxAltitude
            if (minAlt != null && !minAlt.isFinite()) return "min_altitude_non_finite"
            if (maxAlt != null && !maxAlt.isFinite()) return "max_altitude_non_finite"
            if (minAlt != null && maxAlt != null && minAlt > maxAlt + 0.01) {
                return "min_altitude_greater_than_max"
            }

            if (reloadedPoints.size != originalPoints.size || reloadedPoints.size != expectedPoints.size) {
                return "points_count_mismatch"
            }
            var prevAsc = 0.0
            var prevDesc = 0.0
            for (i in originalPoints.indices) {
                val orig = originalPoints[i]
                val exp = expectedPoints[i]
                val rel = reloadedPoints[i]
                if (rel.copy(totalAscent = orig.totalAscent, totalDescent = orig.totalDescent) != orig) {
                    return "point_non_elevation_fields_changed_at_$i"
                }
                val relAsc = rel.totalAscent
                val expPtAsc = exp.totalAscent
                if ((relAsc == null) != (expPtAsc == null)) return "point_ascent_null_mismatch_at_$i"
                if (relAsc != null && expPtAsc != null) {
                    if (!relAsc.isFinite() || relAsc < -0.001 || relAsc + 0.001 < prevAsc) {
                        return "point_ascent_invalid_at_$i"
                    }
                    if (abs(relAsc - expPtAsc) > FLOAT_TOLERANCE_M) return "point_ascent_mismatch_at_$i"
                    prevAsc = relAsc
                }
                val relDesc = rel.totalDescent
                val expPtDesc = exp.totalDescent
                if ((relDesc == null) != (expPtDesc == null)) return "point_descent_null_mismatch_at_$i"
                if (relDesc != null && expPtDesc != null) {
                    if (!relDesc.isFinite() || relDesc < -0.001 || relDesc + 0.001 < prevDesc) {
                        return "point_descent_invalid_at_$i"
                    }
                    if (abs(relDesc - expPtDesc) > FLOAT_TOLERANCE_M) return "point_descent_mismatch_at_$i"
                    prevDesc = relDesc
                }
            }

            val lastPointWithAscent = reloadedPoints.lastOrNull { it.totalAscent != null }
            val lastPointWithDescent = reloadedPoints.lastOrNull { it.totalDescent != null }
            if (lastPointWithAscent != null && lastPointWithDescent != null) {
                val lastAsc = lastPointWithAscent.totalAscent ?: 0.0
                val lastDesc = lastPointWithDescent.totalDescent ?: 0.0
                if (abs(lastAsc - newAsc) > FLOAT_TOLERANCE_M || abs(lastDesc - newDesc) > FLOAT_TOLERANCE_M) {
                    return "last_point_summary_mismatch"
                }
            }

            return null
        }
    }
}
