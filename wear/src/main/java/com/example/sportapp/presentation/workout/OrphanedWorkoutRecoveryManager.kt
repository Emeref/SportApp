package com.example.sportapp.presentation.workout

import android.util.Log
import com.example.sportapp.data.db.WorkoutDao
import com.example.sportapp.data.db.WorkoutDefinitionDao
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.presentation.sensors.WorkoutStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

sealed class RecoveryOutcome {
    object None : RecoveryOutcome()
    object ActiveSessionInProgress : RecoveryOutcome()
    data class PausedSessionResumable(
        val workoutId: Long,
        val definitionId: Long,
        val activityName: String,
        val durationSeconds: Long
    ) : RecoveryOutcome()
    data class Recovered(
        val finalizedWorkoutIds: List<Long>,
        val deletedEmptyWorkoutIds: List<Long>
    ) : RecoveryOutcome()
}

@Singleton
class OrphanedWorkoutRecoveryManager(
    private val workoutDao: WorkoutDao,
    private val workoutDefinitionDao: WorkoutDefinitionDao,
    private val activeSessionStorage: ActiveSessionStorage,
    private val dataLayerManager: DataLayerManager,
    private val isServiceRunningProvider: () -> Boolean = { WorkoutService.isSessionInMemory() }
) {
    @Inject
    constructor(
        workoutDao: WorkoutDao,
        workoutDefinitionDao: WorkoutDefinitionDao,
        activeWorkoutSessionStore: ActiveWorkoutSessionStore,
        dataLayerManager: DataLayerManager
    ) : this(
        workoutDao = workoutDao,
        workoutDefinitionDao = workoutDefinitionDao,
        activeSessionStorage = activeWorkoutSessionStore,
        dataLayerManager = dataLayerManager,
        isServiceRunningProvider = { WorkoutService.isSessionInMemory() }
    )

    private val recoveryMutex = Mutex()

    companion object {
        const val PAUSED_RESUME_WINDOW_MS = 30 * 60 * 1000L // 30 minutes (Assumption Attack A2)

        internal fun parseElapsedSeconds(timeFormatted: String): Long {
            val parts = timeFormatted.trim().split(":")
            return try {
                when (parts.size) {
                    3 -> parts[0].toLong() * 3600L + parts[1].toLong() * 60L + parts[2].toLong()
                    2 -> parts[0].toLong() * 60L + parts[1].toLong()
                    else -> 0L
                }
            } catch (_: NumberFormatException) {
                0L
            }
        }

        internal fun formatDuration(seconds: Long): String {
            val h = seconds / 3600
            val m = (seconds % 3600) / 60
            val s = seconds % 60
            return if (h > 0) String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
            else String.format(Locale.US, "%02d:%02d", m, s)
        }
    }

    suspend fun inspectAndRecover(
        nowMillis: Long = System.currentTimeMillis(),
        allowInteractivePausePrompt: Boolean = true
    ): RecoveryOutcome = withContext(Dispatchers.IO) {
        recoveryMutex.withLock {
            if (isServiceRunningProvider()) {
                return@withLock RecoveryOutcome.ActiveSessionInProgress
            }

            val persistedSession = activeSessionStorage.readSession()
            val unfinishedWorkouts = workoutDao.getUnfinishedWorkouts()

            if (unfinishedWorkouts.isEmpty()) {
                if (persistedSession.hasActiveWorkout) {
                    activeSessionStorage.clearSession()
                }
                return@withLock RecoveryOutcome.None
            }

            // Check if there is a fresh PAUSED session (< 30 min) that should not be auto-closed yet
            val recentPausedId: Long? = if (
                persistedSession.status == WorkoutStatus.PAUSED &&
                persistedSession.activeWorkoutId > 0L &&
                persistedSession.lastCheckpointAt > 0L &&
                (nowMillis - persistedSession.lastCheckpointAt) in 0..PAUSED_RESUME_WINDOW_MS
            ) {
                persistedSession.activeWorkoutId
            } else {
                null
            }

            val definitions = runCatching { workoutDefinitionDao.getAllDefinitions().first() }
                .getOrDefault(emptyList())

            val finalizedIds = mutableListOf<Long>()
            val deletedEmptyIds = mutableListOf<Long>()
            var resumablePausedWorkout: WorkoutEntity? = null

            for (workout in unfinishedWorkouts) {
                if (recentPausedId != null && workout.id == recentPausedId) {
                    resumablePausedWorkout = workout
                    continue
                }

                val wasFinalized = finalizeOrDeleteSingleWorkout(workout, definitions)
                if (wasFinalized) {
                    finalizedIds.add(workout.id)
                } else {
                    deletedEmptyIds.add(workout.id)
                }
            }

            if (finalizedIds.isNotEmpty()) {
                runCatching { dataLayerManager.syncAll() }
                    .onFailure { Log.w("OrphanedRecovery", "Deferred sync after recovery (offline)", it) }
            }

            if (resumablePausedWorkout != null) {
                val matchedDefinition = definitions.firstOrNull { it.id == persistedSession.definitionId }
                    ?: definitions.firstOrNull { it.name == resumablePausedWorkout.activityName }

                if (matchedDefinition == null) {
                    // Sport definition no longer exists on watch -> finalize safely so UI never hangs
                    val wasFinalized = finalizeOrDeleteSingleWorkout(resumablePausedWorkout, definitions)
                    if (wasFinalized) {
                        finalizedIds.add(resumablePausedWorkout.id)
                        runCatching { dataLayerManager.syncAll() }
                            .onFailure { Log.w("OrphanedRecovery", "Deferred sync after missing-def finalize", it) }
                    } else {
                        deletedEmptyIds.add(resumablePausedWorkout.id)
                    }
                    activeSessionStorage.clearSession()
                    return@withLock if (finalizedIds.isEmpty() && deletedEmptyIds.isEmpty()) {
                        RecoveryOutcome.None
                    } else {
                        RecoveryOutcome.Recovered(finalizedIds, deletedEmptyIds)
                    }
                }

                if (allowInteractivePausePrompt) {
                    val durationSec = maxOf(
                        resumablePausedWorkout.durationSeconds,
                        persistedSession.accumulatedDurationSeconds
                    )
                    return@withLock RecoveryOutcome.PausedSessionResumable(
                        workoutId = resumablePausedWorkout.id,
                        definitionId = matchedDefinition.id,
                        activityName = resumablePausedWorkout.activityName,
                        durationSeconds = durationSec
                    )
                } else {
                    // Background sync while a fresh PAUSED session exists: leave the paused session untouched
                    return@withLock if (finalizedIds.isEmpty() && deletedEmptyIds.isEmpty()) {
                        RecoveryOutcome.None
                    } else {
                        RecoveryOutcome.Recovered(finalizedIds, deletedEmptyIds)
                    }
                }
            }

            activeSessionStorage.clearSession()

            if (finalizedIds.isEmpty() && deletedEmptyIds.isEmpty()) {
                RecoveryOutcome.None
            } else {
                RecoveryOutcome.Recovered(finalizedIds, deletedEmptyIds)
            }
        }
    }

    suspend fun finalizePausedSession(workoutId: Long): Boolean = withContext(Dispatchers.IO) {
        recoveryMutex.withLock {
            val workout = workoutDao.getWorkoutById(workoutId)
            if (workout == null || workout.isFinished) {
                activeSessionStorage.clearSession()
                return@withLock false
            }
            val definitions = runCatching { workoutDefinitionDao.getAllDefinitions().first() }
                .getOrDefault(emptyList())
            val wasFinalized = finalizeOrDeleteSingleWorkout(workout, definitions)
            activeSessionStorage.clearSession()
            if (wasFinalized) {
                runCatching { dataLayerManager.syncAll() }
                    .onFailure { Log.w("OrphanedRecovery", "Deferred sync after paused session finalize", it) }
            }
            wasFinalized
        }
    }

    private suspend fun finalizeOrDeleteSingleWorkout(
        workout: WorkoutEntity,
        definitions: List<WorkoutDefinition>
    ): Boolean {
        val points = workoutDao.getPointsForWorkout(workout.id)
        if (points.isEmpty() && workout.durationSeconds <= 0L) {
            Log.i("OrphanedRecovery", "Deleting empty orphaned workout id=${workout.id}")
            workoutDao.deleteWorkoutWithPoints(workout.id)
            return false
        }

        val lastPointSeconds = points.lastOrNull()?.let { parseElapsedSeconds(it.time) } ?: 0L
        val durationSeconds = maxOf(workout.durationSeconds, lastPointSeconds)
        val durationHours = durationSeconds / 3600.0

        val definition = definitions.find { it.name == workout.activityName }
        fun shouldKeepMetric(sensor: WorkoutSensor, hasRecordedValue: Boolean): Boolean {
            val configured = definition?.sensors?.find { it.sensorId == sensor.id }?.isRecording
            return configured ?: hasRecordedValue
        }

        val totalSteps = points.lastOrNull { it.steps != null }?.steps ?: (workout.steps ?: 0)
        val distanceStepsMeters = points.lastOrNull { it.distanceSteps != null }?.distanceSteps?.toDouble()
            ?: (workout.distanceSteps ?: 0.0)
        val distanceGpsMeters = points.lastOrNull { it.distanceGps != null }?.distanceGps?.toDouble()
            ?: (workout.distanceGps ?: 0.0)

        val officialDistanceMeters = if (distanceGpsMeters > 0.0) distanceGpsMeters else distanceStepsMeters
        val sessionStats = WorkoutMath.calculateSessionStats(
            points = points,
            durationSeconds = durationSeconds,
            totalDistanceMeters = officialDistanceMeters,
            totalSteps = totalSteps,
            totalDistanceGpsMeters = distanceGpsMeters,
            baseType = workout.baseType,
            isIndoor = workout.isIndoor
        )

        val avgSpeedSteps = if (durationHours > 0) (distanceStepsMeters / 1000.0) / durationHours else 0.0
        val avgSpeedGps = if (durationHours > 0) (distanceGpsMeters / 1000.0) / durationHours else 0.0

        val recoveredAscent = if (sessionStats.totalAscent > 0.0) {
            sessionStats.totalAscent
        } else {
            points.lastOrNull { it.totalAscent != null }?.totalAscent ?: (workout.totalAscent ?: 0.0)
        }
        val recoveredDescent = if (sessionStats.totalDescent > 0.0) {
            sessionStats.totalDescent
        } else {
            points.lastOrNull { it.totalDescent != null }?.totalDescent ?: (workout.totalDescent ?: 0.0)
        }
        val recoveredCalories = points.lastOrNull { it.calorieSum != null }?.calorieSum ?: workout.totalCalories
        val recoveredMaxCalMin = points.mapNotNull { it.calorieMin }.maxOrNull() ?: workout.maxCalorieMin
        val recoveredMinAltitude = points.mapNotNull { it.altitude }.minOrNull() ?: workout.minAltitude

        val hasSteps = points.any { it.steps != null } || (workout.steps ?: 0) > 0
        val hasDistSteps = points.any { it.distanceSteps != null } || (workout.distanceSteps ?: 0.0) > 0.0
        val hasDistGps = points.any { it.distanceGps != null } || (workout.distanceGps ?: 0.0) > 0.0
        val hasSpeedSteps = points.any { it.speedSteps != null } || hasDistSteps
        val hasSpeedGps = points.any { it.speedGps != null } || hasDistGps
        val hasAscent = points.any { it.totalAscent != null || it.altitude != null }
        val hasDescent = points.any { it.totalDescent != null || it.altitude != null }
        val hasHr = points.any { it.bpm != null }
        val hasCalories = points.any { it.calorieSum != null } || (workout.totalCalories ?: 0.0) > 0.0
        val hasCalorieMin = points.any { it.calorieMin != null }
        val hasPressure = points.any { it.pressure != null }

        val finalized = workout.copy(
            durationFormatted = formatDuration(durationSeconds),
            durationSeconds = durationSeconds,
            steps = if (shouldKeepMetric(WorkoutSensor.STEPS, hasSteps)) totalSteps else null,
            distanceSteps = if (shouldKeepMetric(WorkoutSensor.DISTANCE_STEPS, hasDistSteps)) distanceStepsMeters else null,
            distanceGps = if (shouldKeepMetric(WorkoutSensor.DISTANCE_GPS, hasDistGps)) distanceGpsMeters else null,
            avgSpeedSteps = if (shouldKeepMetric(WorkoutSensor.SPEED_STEPS, hasSpeedSteps)) avgSpeedSteps else null,
            avgSpeedGps = if (shouldKeepMetric(WorkoutSensor.SPEED_GPS, hasSpeedGps)) avgSpeedGps else null,
            totalAscent = if (shouldKeepMetric(WorkoutSensor.TOTAL_ASCENT, hasAscent)) recoveredAscent else null,
            totalDescent = if (shouldKeepMetric(WorkoutSensor.TOTAL_DESCENT, hasDescent)) recoveredDescent else null,
            avgBpm = if (shouldKeepMetric(WorkoutSensor.HEART_RATE, hasHr)) sessionStats.avgHr.toDouble() else null,
            maxBpm = if (shouldKeepMetric(WorkoutSensor.HEART_RATE, hasHr)) sessionStats.maxHr else null,
            totalCalories = if (shouldKeepMetric(WorkoutSensor.CALORIES_SUM, hasCalories)) recoveredCalories else null,
            maxCalorieMin = if (shouldKeepMetric(WorkoutSensor.CALORIES_PER_MINUTE, hasCalorieMin)) recoveredMaxCalMin else null,
            avgPace = sessionStats.avgPace,
            maxSpeed = sessionStats.maxSpeed,
            maxAltitude = if (points.any { it.altitude != null }) sessionStats.maxAltitude else workout.maxAltitude,
            minAltitude = recoveredMinAltitude,
            avgStepLength = sessionStats.avgStepLength,
            avgCadence = sessionStats.avgCadence,
            maxCadence = sessionStats.maxCadence,
            maxPressure = if (shouldKeepMetric(WorkoutSensor.PRESSURE, hasPressure)) sessionStats.maxPressure else null,
            minPressure = if (shouldKeepMetric(WorkoutSensor.PRESSURE, hasPressure)) sessionStats.minPressure else null,
            bestPace1km = sessionStats.bestPace1km,
            isSynced = false,
            isFinished = true
        )

        workoutDao.updateWorkout(finalized)
        Log.i("OrphanedRecovery", "Finalized orphaned workout id=${workout.id}, points=${points.size}, duration=${durationSeconds}s")
        return true
    }
}
