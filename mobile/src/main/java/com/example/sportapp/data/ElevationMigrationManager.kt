package com.example.sportapp.data

import android.content.Context
import android.util.Log
import androidx.annotation.Keep
import com.example.sportapp.data.db.WorkoutDao
import com.example.sportapp.data.db.WorkoutDefinitionDao
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.data.model.WorkoutLap
import com.example.sportapp.presentation.settings.MobileSettingsManager
import com.google.gson.GsonBuilder
import com.google.gson.annotations.SerializedName
import com.google.gson.stream.JsonWriter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

@Keep
data class FailedElevationMigrationItem(
    @SerializedName("workoutId") val workoutId: Long,
    @SerializedName("activityName") val activityName: String,
    @SerializedName("startTime") val startTime: Long,
    @SerializedName("reason") val reason: String
)

data class ElevationMigrationReport(
    val recalculatedCount: Int,
    val skippedCount: Int,
    val failedItems: List<FailedElevationMigrationItem>,
    val backupFilePath: String?
)

/**
 * Jednorazowa, bezpieczna migracja przewyższeń wszystkich zapisanych treningów po aktualizacji:
 * 1. Strumieniowo tworzy kopię zapasową oryginalnych danych w prywatnym katalogu aplikacji przed pierwszą zmianą.
 * 2. Dla każdej aktywności z danymi wysokości przelicza podejścia/zejścia algorytmem [ElevationProcessor]
 *    i zapisuje wynik w jednej transakcji Room (`workouts`, `workout_points`, `workout_laps`).
 * 3. Odczytuje zapisany rekord z bazy i weryfikuje pełną spójność danych nie-wysokościowych oraz poprawność
 *    matematyczną przeliczonych wartości.
 * 4. W razie błędu zapisu lub jakiejkolwiek niezgodności przywraca 1:1 kopię oryginalną danej aktywności
 *    i dopisuje ją do raportu prezentowanego użytkownikowi.
 */
@Singleton
class ElevationMigrationManager internal constructor(
    private val context: Context,
    private val workoutDao: WorkoutDao,
    private val workoutDefinitionDao: WorkoutDefinitionDao,
    private val lapManager: LapManager,
    private val settingsManager: MobileSettingsManager,
    private val postWriteHook: (suspend (Long) -> Unit)? = null
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        workoutDao: WorkoutDao,
        workoutDefinitionDao: WorkoutDefinitionDao,
        lapManager: LapManager,
        settingsManager: MobileSettingsManager
    ) : this(
        context = context,
        workoutDao = workoutDao,
        workoutDefinitionDao = workoutDefinitionDao,
        lapManager = lapManager,
        settingsManager = settingsManager,
        postWriteHook = null
    )

    private val gson = GsonBuilder().serializeSpecialFloatingPointValues().create()
    private val migrationMutex = Mutex()
    private val migrationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _isMigrating = MutableStateFlow(false)
    val isMigrating: StateFlow<Boolean> = _isMigrating.asStateFlow()

    private val _completedSuccessCount = MutableStateFlow<Int?>(null)
    val completedSuccessCount: StateFlow<Int?> = _completedSuccessCount.asStateFlow()

    fun triggerMigrationIfNeeded() {
        migrationScope.launch {
            try {
                runMigrationIfNeeded()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Unexpected error during automatic elevation migration", e)
            }
        }
    }

    fun consumeSuccessNotification() {
        _completedSuccessCount.value = null
    }

    suspend fun runMigrationIfNeeded(): ElevationMigrationReport? = migrationMutex.withLock {
        val currentVersion = settingsManager.getElevationMigrationVersion()
        if (currentVersion >= TARGET_MIGRATION_VERSION) {
            return@withLock null
        }
        val onlyIndoor = currentVersion >= 1

        _isMigrating.value = true
        try {
            val report = withContext(Dispatchers.IO) { executeMigration(onlyIndoor = onlyIndoor) }
            if (report != null) {
                if (report.failedItems.isNotEmpty()) {
                    settingsManager.saveElevationMigrationFailedReport(report.failedItems)
                } else {
                    settingsManager.clearElevationMigrationFailedReport()
                    if (report.recalculatedCount > 0) {
                        _completedSuccessCount.value = report.recalculatedCount
                    }
                }
                settingsManager.setElevationMigrationVersion(TARGET_MIGRATION_VERSION)
            }
            report
        } finally {
            _isMigrating.value = false
        }
    }

    private suspend fun executeMigration(onlyIndoor: Boolean): ElevationMigrationReport? {
        val workouts = workoutDao.getAllFinishedWorkoutsOnce()
        if (workouts.isEmpty()) {
            return ElevationMigrationReport(
                recalculatedCount = 0,
                skippedCount = 0,
                failedItems = emptyList(),
                backupFilePath = null
            )
        }

        val candidateWorkouts = if (onlyIndoor) workouts.filter { it.isIndoor } else workouts
        val preFilteredOutCount = workouts.size - candidateWorkouts.size
        if (candidateWorkouts.isEmpty()) {
            return ElevationMigrationReport(
                recalculatedCount = 0,
                skippedCount = workouts.size,
                failedItems = emptyList(),
                backupFilePath = null
            )
        }

        val definitionsByName = try {
            workoutDefinitionDao.getAllDefinitionsOnce().associateBy { it.name }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Unable to read workout definitions before elevation migration; continuing with workout fields", e)
            emptyMap()
        }

        // Krok 1: strumieniowa kopia zapasowa wyłącznie kandydatów do przeliczenia przed jakąkolwiek modyfikacją DB
        val backupResult = createPreMigrationBackup(candidateWorkouts)
        if (backupResult == null) {
            Log.e(TAG, "Aborting elevation migration: failed to create pre-migration backup file")
            return null
        }
        val (backupFile, eligibleWorkoutIds) = backupResult
        if (eligibleWorkoutIds.isEmpty()) {
            backupFile?.delete()
            return ElevationMigrationReport(
                recalculatedCount = 0,
                skippedCount = workouts.size,
                failedItems = emptyList(),
                backupFilePath = null
            )
        }

        var recalculatedCount = 0
        var skippedCount = preFilteredOutCount + (candidateWorkouts.size - eligibleWorkoutIds.size)
        val failedItems = mutableListOf<FailedElevationMigrationItem>()

        for (listedWorkout in candidateWorkouts) {
            if (listedWorkout.id !in eligibleWorkoutIds) continue

            val originalWorkout = workoutDao.getWorkoutById(listedWorkout.id) ?: continue
            val originalPoints = workoutDao.getPointsForWorkout(originalWorkout.id)
            if (originalPoints.none { it.altitude != null && it.altitude.isFinite() }) {
                skippedCount++
                continue
            }
            val originalLaps = workoutDao.getLapsForWorkout(originalWorkout.id)

            try {
                val computed = withContext(Dispatchers.Default) {
                    computeRecalculatedState(
                        originalWorkout = originalWorkout,
                        originalPoints = originalPoints,
                        originalLaps = originalLaps,
                        definitionAutoLapDistance = definitionsByName[originalWorkout.activityName]?.autoLapDistance
                    )
                }

                val updated = workoutDao.updateWorkoutElevationWithPointsAndLaps(
                    workout = computed.updatedWorkout,
                    updatedPoints = computed.updatedPoints,
                    updatedLaps = computed.updatedLaps
                )
                if (!updated) {
                    // Trening został równolegle usunięty przed zapisem — pomijamy bez tworzenia osieroconych punktów
                    skippedCount++
                    continue
                }

                postWriteHook?.invoke(originalWorkout.id)

                val reloadedWorkout = workoutDao.getWorkoutById(originalWorkout.id)
                if (reloadedWorkout == null) {
                    // Trening został równolegle usunięty tuż po zapisie — nie przywracamy osieroconych punktów
                    skippedCount++
                    continue
                }
                val reloadedPoints = workoutDao.getPointsForWorkout(originalWorkout.id)
                val reloadedLaps = workoutDao.getLapsForWorkout(originalWorkout.id)

                val mismatchReason = verifyPostUpdateConsistency(
                    originalWorkout = originalWorkout,
                    originalPoints = originalPoints,
                    originalLaps = originalLaps,
                    expectedWorkout = computed.updatedWorkout,
                    expectedPoints = computed.updatedPoints,
                    expectedLaps = computed.updatedLaps,
                    reloadedWorkout = reloadedWorkout,
                    reloadedPoints = reloadedPoints,
                    reloadedLaps = reloadedLaps
                )
                if (mismatchReason != null) {
                    throw ElevationVerificationException(mismatchReason)
                }

                recalculatedCount++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = e.message ?: e::class.java.simpleName
                Log.e(
                    TAG,
                    "Elevation migration failed for workout id=${originalWorkout.id} (${originalWorkout.activityName}): $reason — restoring original backup",
                    e
                )
                val restoredOk = restoreAndVerifyOriginal(originalWorkout, originalPoints, originalLaps)
                val failureReason = if (restoredOk) reason else "$reason (restore_check_failed)"
                failedItems.add(
                    FailedElevationMigrationItem(
                        workoutId = originalWorkout.id,
                        activityName = originalWorkout.activityName,
                        startTime = originalWorkout.startTime,
                        reason = failureReason
                    )
                )
            }
        }

        val retainedBackupPath = if (failedItems.isEmpty()) {
            backupFile?.delete()
            null
        } else {
            backupFile?.absolutePath
        }

        return ElevationMigrationReport(
            recalculatedCount = recalculatedCount,
            skippedCount = skippedCount,
            failedItems = failedItems,
            backupFilePath = retainedBackupPath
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
                        val laps = workoutDao.getLapsForWorkout(workout.id)
                        eligibleIds.add(workout.id)

                        writer.beginObject()
                        writer.name("workout")
                        gson.toJson(workout, WorkoutEntity::class.java, writer)
                        writer.name("points").beginArray()
                        for (pt in points) {
                            gson.toJson(pt, WorkoutPointEntity::class.java, writer)
                        }
                        writer.endArray()
                        writer.name("laps").beginArray()
                        for (lap in laps) {
                            gson.toJson(lap, WorkoutLap::class.java, writer)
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
            Log.e(TAG, "Failed to write pre-migration backup", e)
            null
        }
    }

    private suspend fun restoreAndVerifyOriginal(
        originalWorkout: WorkoutEntity,
        originalPoints: List<WorkoutPointEntity>,
        originalLaps: List<WorkoutLap>
    ): Boolean {
        return try {
            val restored = workoutDao.restoreWorkoutBackup(originalWorkout, originalPoints, originalLaps)
            if (!restored) return true
            val afterWorkout = workoutDao.getWorkoutById(originalWorkout.id) ?: return false
            val afterPoints = workoutDao.getPointsForWorkout(originalWorkout.id)
            val afterLaps = workoutDao.getLapsForWorkout(originalWorkout.id)
            val elevationMatch = afterWorkout.totalAscent == originalWorkout.totalAscent &&
                afterWorkout.totalDescent == originalWorkout.totalDescent &&
                afterWorkout.maxAltitude == originalWorkout.maxAltitude &&
                afterWorkout.minAltitude == originalWorkout.minAltitude
            val exactMatch = elevationMatch &&
                afterPoints == originalPoints &&
                afterLaps == originalLaps
            if (!exactMatch) {
                Log.e(TAG, "Rollback verification mismatch for workout id=${originalWorkout.id}")
            }
            exactMatch
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to restore backup for workout id=${originalWorkout.id}", e)
            false
        }
    }

    private data class ComputedElevationUpdate(
        val updatedWorkout: WorkoutEntity,
        val updatedPoints: List<WorkoutPointEntity>,
        val updatedLaps: List<WorkoutLap>?
    )

    private fun computeRecalculatedState(
        originalWorkout: WorkoutEntity,
        originalPoints: List<WorkoutPointEntity>,
        originalLaps: List<WorkoutLap>,
        definitionAutoLapDistance: Double?
    ): ComputedElevationUpdate {
        val series = ElevationProcessor.processPoints(
            points = originalPoints,
            baseType = originalWorkout.baseType,
            isIndoor = originalWorkout.isIndoor
        )
        if (!series.totalAscent.isFinite() || series.totalAscent < 0.0 ||
            !series.totalDescent.isFinite() || series.totalDescent < 0.0
        ) {
            throw ElevationVerificationException("Computed non-finite or negative elevation totals")
        }
        if (series.perPointAscent.size != originalPoints.size ||
            series.perPointDescent.size != originalPoints.size
        ) {
            throw ElevationVerificationException("Computed per-point elevation array size mismatch")
        }

        val updatedPoints = originalPoints.mapIndexed { index, pt ->
            pt.copy(
                totalAscent = series.perPointAscent[index],
                totalDescent = series.perPointDescent[index]
            )
        }

        val updatedWorkout = originalWorkout.copy(
            totalAscent = series.totalAscent,
            totalDescent = series.totalDescent,
            maxAltitude = series.maxAltitude ?: originalWorkout.maxAltitude,
            minAltitude = series.minAltitude ?: originalWorkout.minAltitude
        )

        val effectiveAutoLapDist = originalWorkout.autoLapDistance ?: definitionAutoLapDistance
        val updatedLaps = if (effectiveAutoLapDist != null && effectiveAutoLapDist > 0.0) {
            lapManager.processLaps(originalWorkout.id, updatedPoints, effectiveAutoLapDist)
        } else if (originalLaps.isNotEmpty()) {
            originalLaps.map { lap ->
                val startIdx = lap.startLocationIndex.coerceIn(0, updatedPoints.lastIndex)
                val endIdx = lap.endLocationIndex.coerceIn(startIdx, updatedPoints.lastIndex)
                val startAsc = updatedPoints[startIdx].totalAscent ?: 0.0
                val endAsc = updatedPoints[endIdx].totalAscent ?: startAsc
                val startDesc = updatedPoints[startIdx].totalDescent ?: 0.0
                val endDesc = updatedPoints[endIdx].totalDescent ?: startDesc
                lap.copy(
                    totalAscent = (endAsc - startAsc).coerceAtLeast(0.0),
                    totalDescent = (endDesc - startDesc).coerceAtLeast(0.0)
                )
            }
        } else {
            null
        }

        return ComputedElevationUpdate(
            updatedWorkout = updatedWorkout,
            updatedPoints = updatedPoints,
            updatedLaps = updatedLaps
        )
    }

    internal class ElevationVerificationException(message: String) : IllegalStateException(message)

    companion object {
        private const val TAG = "ElevationMigration"
        const val TARGET_MIGRATION_VERSION = 2
        const val BACKUP_DIR_NAME = "elevation_migration_backup"
        private const val FLOAT_TOLERANCE_M = 0.05
        private const val LAP_DISTANCE_TOLERANCE_M = 0.5

        internal fun verifyPostUpdateConsistency(
            originalWorkout: WorkoutEntity,
            originalPoints: List<WorkoutPointEntity>,
            originalLaps: List<WorkoutLap>,
            expectedWorkout: WorkoutEntity,
            expectedPoints: List<WorkoutPointEntity>,
            expectedLaps: List<WorkoutLap>?,
            reloadedWorkout: WorkoutEntity?,
            reloadedPoints: List<WorkoutPointEntity>,
            reloadedLaps: List<WorkoutLap>
        ): String? {
            if (reloadedWorkout == null) return "reloaded_workout_missing"

            // 1. Wszystkie niemodyfikowalne pola nie-wysokościowe treningu muszą pozostać 1:1 identyczne z oryginałem
            //    (flagi synchronizacji w tle isSynced / hcSessionId / isExportedToStrava nie są nadpisywane przez UPDATE)
            val nonElevationCheck = reloadedWorkout.copy(
                totalAscent = originalWorkout.totalAscent,
                totalDescent = originalWorkout.totalDescent,
                maxAltitude = originalWorkout.maxAltitude,
                minAltitude = originalWorkout.minAltitude,
                isSynced = originalWorkout.isSynced,
                hcSessionId = originalWorkout.hcSessionId,
                isExportedToStrava = originalWorkout.isExportedToStrava
            )
            if (nonElevationCheck != originalWorkout) {
                return "workout_non_elevation_fields_changed"
            }

            // 2. Spójność sumarycznych pól wysokości
            val newAscent = reloadedWorkout.totalAscent ?: return "workout_ascent_null"
            val newDescent = reloadedWorkout.totalDescent ?: return "workout_descent_null"
            if (!newAscent.isFinite() || newAscent < 0.0 || !newDescent.isFinite() || newDescent < 0.0) {
                return "workout_elevation_invalid"
            }
            val expAscent = expectedWorkout.totalAscent ?: return "expected_ascent_null"
            val expDescent = expectedWorkout.totalDescent ?: return "expected_descent_null"
            if (abs(newAscent - expAscent) > FLOAT_TOLERANCE_M || abs(newDescent - expDescent) > FLOAT_TOLERANCE_M) {
                return "workout_elevation_mismatch"
            }

            val minAlt = reloadedWorkout.minAltitude
            val maxAlt = reloadedWorkout.maxAltitude
            if (minAlt != null && !minAlt.isFinite()) return "min_altitude_non_finite"
            if (maxAlt != null && !maxAlt.isFinite()) return "max_altitude_non_finite"
            if (minAlt != null && maxAlt != null && minAlt > maxAlt + 0.01) {
                return "min_altitude_greater_than_max"
            }

            // 3. Integralność i monotoniczność punktów
            if (reloadedPoints.size != originalPoints.size || reloadedPoints.size != expectedPoints.size) {
                return "points_count_mismatch"
            }
            var prevAsc = 0.0
            var prevDesc = 0.0
            for (i in originalPoints.indices) {
                val orig = originalPoints[i]
                val exp = expectedPoints[i]
                val rel = reloadedPoints[i]

                val pointNonElevationCheck = rel.copy(
                    totalAscent = orig.totalAscent,
                    totalDescent = orig.totalDescent
                )
                if (pointNonElevationCheck != orig) {
                    return "point_non_elevation_fields_changed_at_$i"
                }

                val ptAsc = rel.totalAscent
                val expPtAsc = exp.totalAscent
                if ((ptAsc == null) != (expPtAsc == null)) {
                    return "point_ascent_null_mismatch_at_$i"
                }
                if (ptAsc != null && expPtAsc != null) {
                    if (!ptAsc.isFinite() || ptAsc < -0.001) {
                        return "point_ascent_invalid_at_$i"
                    }
                    if (ptAsc + 0.001 < prevAsc) {
                        return "point_ascent_non_monotonic_at_$i"
                    }
                    if (abs(ptAsc - expPtAsc) > FLOAT_TOLERANCE_M) {
                        return "point_ascent_mismatch_at_$i"
                    }
                    prevAsc = ptAsc
                }

                val ptDesc = rel.totalDescent
                val expPtDesc = exp.totalDescent
                if ((ptDesc == null) != (expPtDesc == null)) {
                    return "point_descent_null_mismatch_at_$i"
                }
                if (ptDesc != null && expPtDesc != null) {
                    if (!ptDesc.isFinite() || ptDesc < -0.001) {
                        return "point_descent_invalid_at_$i"
                    }
                    if (ptDesc + 0.001 < prevDesc) {
                        return "point_descent_non_monotonic_at_$i"
                    }
                    if (abs(ptDesc - expPtDesc) > FLOAT_TOLERANCE_M) {
                        return "point_descent_mismatch_at_$i"
                    }
                    prevDesc = ptDesc
                }
            }

            val lastPointWithAscent = reloadedPoints.lastOrNull { it.totalAscent != null }
            val lastPointWithDescent = reloadedPoints.lastOrNull { it.totalDescent != null }
            if (lastPointWithAscent != null && lastPointWithDescent != null) {
                val lastAsc = lastPointWithAscent.totalAscent ?: 0.0
                val lastDesc = lastPointWithDescent.totalDescent ?: 0.0
                if (abs(lastAsc - newAscent) > FLOAT_TOLERANCE_M || abs(lastDesc - newDescent) > FLOAT_TOLERANCE_M) {
                    return "last_point_summary_mismatch"
                }
            }

            // 4. Integralność odcinków (laps)
            if (expectedLaps == null) {
                if (reloadedLaps != originalLaps) {
                    return "unexpected_laps_modification"
                }
            } else {
                if (reloadedLaps.size != expectedLaps.size) {
                    return "laps_count_mismatch"
                }
                for (i in expectedLaps.indices) {
                    val expLap = expectedLaps[i]
                    val relLap = reloadedLaps[i]
                    if (relLap.lapNumber != expLap.lapNumber ||
                        relLap.durationMillis != expLap.durationMillis ||
                        relLap.startLocationIndex != expLap.startLocationIndex ||
                        relLap.endLocationIndex != expLap.endLocationIndex ||
                        abs(relLap.distanceMeters - expLap.distanceMeters) > LAP_DISTANCE_TOLERANCE_M
                    ) {
                        return "lap_metadata_mismatch_at_$i"
                    }
                    if (!relLap.totalAscent.isFinite() || relLap.totalAscent < 0.0 ||
                        !relLap.totalDescent.isFinite() || relLap.totalDescent < 0.0 ||
                        abs(relLap.totalAscent - expLap.totalAscent) > FLOAT_TOLERANCE_M ||
                        abs(relLap.totalDescent - expLap.totalDescent) > FLOAT_TOLERANCE_M
                    ) {
                        return "lap_elevation_mismatch_at_$i"
                    }
                }
            }

            return null
        }
    }
}
