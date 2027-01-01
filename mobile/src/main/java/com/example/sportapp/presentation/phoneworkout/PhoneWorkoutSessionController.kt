package com.example.sportapp.presentation.phoneworkout

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.sportapp.config.FeatureFlagProvider
import com.example.sportapp.data.ElevationProcessor
import com.example.sportapp.data.LapManager
import com.example.sportapp.data.MobileWorkoutSummarySyncManager
import com.example.sportapp.data.db.LiveLocationDao
import com.example.sportapp.data.db.LiveMetricSampleDao
import com.example.sportapp.data.db.WorkoutDao
import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.presentation.stats.ActivityDetailViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

enum class LiveSessionSource {
    NONE,
    WATCH,
    PHONE
}

enum class PhoneWorkoutStatus {
    IDLE,
    ACTIVE,
    PAUSED,
    FINISHED
}

data class PhoneWorkoutUiState(
    val status: PhoneWorkoutStatus = PhoneWorkoutStatus.IDLE,
    val workoutId: Long = -1L,
    val definition: WorkoutDefinition? = null,
    val sessionStartTime: Long = 0L,
    val durationSeconds: Long = 0L,
    val liveMetrics: Map<String, String> = emptyMap(),
    val hardwarePlan: PhoneHardwarePlan? = null,
    val capabilities: PhoneSensorCapabilities? = null
) {
    val isActiveOrPaused: Boolean
        get() = status == PhoneWorkoutStatus.ACTIVE || status == PhoneWorkoutStatus.PAUSED
}

/**
 * Centralny singleton zarządzający cyklem życia treningu rejestrowanego bezpośrednio na telefonie
 * (komunikacja UI <-> [PhoneWorkoutService] oraz bezpieczne odzyskiwanie sesji po ubiciu procesu).
 */
@Singleton
class PhoneWorkoutSessionController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val workoutDao: WorkoutDao,
    private val lapManager: LapManager,
    private val activeSessionStore: PhoneActiveSessionStore,
    private val summarySyncManager: MobileWorkoutSummarySyncManager,
    private val liveLocationDao: LiveLocationDao,
    private val liveMetricSampleDao: LiveMetricSampleDao,
    private val featureFlagProvider: FeatureFlagProvider
) {
    private val _state = MutableStateFlow(PhoneWorkoutUiState())
    val state: StateFlow<PhoneWorkoutUiState> = _state.asStateFlow()

    private val _completedWorkoutId = MutableStateFlow<Long?>(null)
    val completedWorkoutId: StateFlow<Long?> = _completedWorkoutId.asStateFlow()

    private val recoveryMutex = Mutex()

    val isSessionActive: Boolean
        get() = _state.value.isActiveOrPaused || PhoneWorkoutService.isServiceRunning()

    fun startWorkout(definition: WorkoutDefinition): Boolean {
        if (!featureFlagProvider.isEffectivePhoneWorkoutEnabled) return false
        if (isSessionActive) return false

        val capabilities = PhoneSensorCapabilityResolver.detect(context)
        val hardwarePlan = PhoneSensorCapabilityResolver.resolveHardwarePlan(definition, capabilities)
        val fgsType = PhoneWorkoutService.resolveForegroundServiceType(
            hasLocationPermission = capabilities.hasLocationPermission,
            hasActivityRecognitionPermission = capabilities.hasActivityRecognitionPermission,
            needsGps = hardwarePlan.needsGps
        )

        _completedWorkoutId.value = null
        _state.value = PhoneWorkoutUiState(
            status = PhoneWorkoutStatus.ACTIVE,
            workoutId = -1L,
            definition = definition,
            sessionStartTime = 0L,
            durationSeconds = 0L,
            liveMetrics = emptyMap(),
            hardwarePlan = hardwarePlan,
            capabilities = capabilities
        )

        val intent = Intent(context, PhoneWorkoutService::class.java).apply {
            action = PhoneWorkoutService.ACTION_START
            putExtra(PhoneWorkoutService.EXTRA_DEFINITION_ID, definition.id)
            putExtra(PhoneWorkoutService.EXTRA_NEEDS_GPS, hardwarePlan.needsGps)
            putExtra(PhoneWorkoutService.EXTRA_STARTED_AS_FGS, fgsType != 0)
        }

        return try {
            if (fgsType != 0) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                // Brak uprawnień dla FGS location|health — uruchamiamy jako zwykły service foreground-app,
                // aby na Androidzie 14/15 (targetSdk=35) uniknąć SecurityException / ForegroundServiceDidNotStartInTimeException.
                context.startService(intent)
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start PhoneWorkoutService for definition ${definition.id}", e)
            _state.value = PhoneWorkoutUiState()
            false
        }
    }

    fun pauseWorkout() {
        if (!PhoneWorkoutService.isServiceRunning()) return
        runCatching {
            context.startService(
                Intent(context, PhoneWorkoutService::class.java).apply {
                    action = PhoneWorkoutService.ACTION_PAUSE
                }
            )
        }.onFailure { Log.w(TAG, "Failed to send ACTION_PAUSE to PhoneWorkoutService", it) }
    }

    fun resumeWorkout() {
        if (!PhoneWorkoutService.isServiceRunning()) return
        runCatching {
            context.startService(
                Intent(context, PhoneWorkoutService::class.java).apply {
                    action = PhoneWorkoutService.ACTION_RESUME
                }
            )
        }.onFailure { Log.w(TAG, "Failed to send ACTION_RESUME to PhoneWorkoutService", it) }
    }

    fun stopWorkout() {
        if (!PhoneWorkoutService.isServiceRunning()) {
            if (_state.value.isActiveOrPaused) {
                _state.value = PhoneWorkoutUiState()
            }
            return
        }
        runCatching {
            context.startService(
                Intent(context, PhoneWorkoutService::class.java).apply {
                    action = PhoneWorkoutService.ACTION_STOP
                }
            )
        }.onFailure { Log.w(TAG, "Failed to send ACTION_STOP to PhoneWorkoutService", it) }
    }

    fun refreshPermissions() {
        if (!PhoneWorkoutService.isServiceRunning()) return
        runCatching {
            context.startService(
                Intent(context, PhoneWorkoutService::class.java).apply {
                    action = PhoneWorkoutService.ACTION_REFRESH_PERMISSIONS
                }
            )
        }.onFailure { Log.w(TAG, "Failed to send ACTION_REFRESH_PERMISSIONS to PhoneWorkoutService", it) }
    }

    internal fun updateState(transform: (PhoneWorkoutUiState) -> PhoneWorkoutUiState) {
        _state.update(transform)
    }

    internal fun markFinished(workoutId: Long) {
        _completedWorkoutId.value = workoutId
        _state.update { current ->
            current.copy(
                status = PhoneWorkoutStatus.FINISHED,
                workoutId = workoutId
            )
        }
    }

    internal fun resetToIdle() {
        _completedWorkoutId.value = null
        _state.value = PhoneWorkoutUiState()
    }

    fun clearCompletedWorkoutId() {
        _completedWorkoutId.value = null
        if (_state.value.status == PhoneWorkoutStatus.FINISHED) {
            _state.value = PhoneWorkoutUiState()
        }
    }

    /**
     * Jeśli proces aplikacji został zabity w trakcie nagrywania na telefonie, bezpiecznie finalizuje
     * osierocony trening z zapisanych punktów Room, przelicza statystyki/okrążenia i wysyła podsumowanie na zegarek.
     */
    suspend fun recoverOrphanedSessionIfNeeded(): Long? = recoveryMutex.withLock {
        if (PhoneWorkoutService.isServiceRunning() || _state.value.isActiveOrPaused) {
            return@withLock null
        }
        return@withLock withContext(Dispatchers.IO) {
            try {
                val persisted = activeSessionStore.readSession()
                if (!persisted.hasActiveSession) return@withContext null

                val workout = workoutDao.getWorkoutById(persisted.workoutId)
                if (workout == null || workout.isFinished) {
                    activeSessionStore.clear()
                    return@withContext null
                }

                val points = workoutDao.getPointsForWorkout(workout.id)
                if (points.isEmpty() && persisted.elapsedSeconds <= 0L) {
                    workoutDao.deleteWorkoutWithAllData(workout)
                    activeSessionStore.clear()
                    clearLiveTablesSafely()
                    return@withContext null
                }

                val lastPointDurationSec = points.lastOrNull()
                    ?.let { LapManager.parseElapsedMillis(it.time) / 1000L }
                    ?: 0L
                val durationSec = maxOf(persisted.elapsedSeconds, lastPointDurationSec, 1L)

                val effectiveIsIndoor = workout.isIndoor || persisted.isIndoor
                val elevationResult = ElevationProcessor.processPoints(
                    points = points,
                    baseType = workout.baseType,
                    isIndoor = effectiveIsIndoor
                )
                val hasAltitude = elevationResult.minAltitude != null || elevationResult.maxAltitude != null

                val maxSteps = points.mapNotNull { it.steps }.maxOrNull()
                val maxDistGps = points.mapNotNull { it.distanceGps?.toDouble() }.maxOrNull()
                val maxDistSteps = points.mapNotNull { it.distanceSteps?.toDouble() }.maxOrNull()
                val hours = durationSec / 3600.0
                val avgSpeedGps = if (maxDistGps != null && maxDistGps > 0.0 && hours > 0.0) {
                    round2((maxDistGps / 1000.0) / hours)
                } else null
                val avgSpeedSteps = if (maxDistSteps != null && maxDistSteps > 0.0 && hours > 0.0) {
                    round2((maxDistSteps / 1000.0) / hours)
                } else null
                val primaryDist = maxDistGps?.takeIf { it > 0.0 } ?: maxDistSteps?.takeIf { it > 0.0 }
                val avgPace = if (primaryDist != null && durationSec > 0L) {
                    round2((durationSec / 60.0) / (primaryDist / 1000.0))
                } else null

                val maxSpeedGps = points.mapNotNull { it.speedGps }.maxOrNull() ?: 0.0
                val maxSpeedSteps = points.mapNotNull { it.speedSteps }.maxOrNull() ?: 0.0
                val maxSpeed = max(maxSpeedGps, maxSpeedSteps).takeIf { it > 0.0 }?.let(::round2)

                val cadences = points.mapNotNull { it.stepsMin }.filter { it > 0.0 }
                val avgCadence = if (cadences.isNotEmpty()) round2(cadences.average()) else null
                val maxCadence = cadences.maxOrNull()?.let(::round2)

                val totalCalories = points.mapNotNull { it.calorieSum }.maxOrNull()?.let(::round2)
                    ?: workout.totalCalories
                val maxCalorieMin = points.mapNotNull { it.calorieMin }.maxOrNull()?.let(::round2)

                val pressures = points.mapNotNull { it.pressure }.filter { it > 0.0 }
                val maxPressure = pressures.maxOrNull()?.let(::round2)
                val minPressure = pressures.minOrNull()?.let(::round2)
                val avgStepLength = if (maxDistGps != null && maxDistGps > 0.0 && maxSteps != null && maxSteps > 0) {
                    round2(maxDistGps / maxSteps)
                } else null

                val bestPace1km = computeBestPace1km(points)

                val finalized = workout.copy(
                    durationFormatted = PhoneWorkoutLogger.formatElapsedTime(durationSec),
                    durationSeconds = durationSec,
                    steps = maxSteps,
                    distanceSteps = maxDistSteps?.let(::round2),
                    distanceGps = maxDistGps?.let(::round2),
                    avgSpeedSteps = avgSpeedSteps,
                    avgSpeedGps = avgSpeedGps,
                    totalAscent = if (hasAltitude) elevationResult.totalAscent else null,
                    totalDescent = if (hasAltitude) elevationResult.totalDescent else null,
                    totalCalories = totalCalories,
                    maxCalorieMin = maxCalorieMin,
                    avgPace = avgPace,
                    maxSpeed = maxSpeed,
                    maxAltitude = elevationResult.maxAltitude?.let(::round2),
                    minAltitude = elevationResult.minAltitude?.let(::round2),
                    avgStepLength = avgStepLength,
                    avgCadence = avgCadence,
                    maxCadence = maxCadence,
                    maxPressure = maxPressure,
                    minPressure = minPressure,
                    bestPace1km = bestPace1km,
                    isIndoor = effectiveIsIndoor,
                    isFinished = true,
                    isSynced = false
                )

                val autoLap = persisted.autoLapDistance ?: workout.autoLapDistance
                val laps = if (autoLap != null && autoLap > 0.0 && points.size >= 2) {
                    lapManager.processLaps(finalized.id, points, autoLap)
                } else {
                    emptyList()
                }
                workoutDao.finalizeWorkoutWithLaps(finalized, laps)

                activeSessionStore.clear()
                clearLiveTablesSafely()

                withTimeoutOrNull(SUMMARY_SYNC_TIMEOUT_MS) {
                    summarySyncManager.enqueueAndSyncWorkoutSummary(finalized)
                }

                Log.i(TAG, "Recovered orphaned phone workout id=${finalized.id} (${finalized.activityName}, ${durationSec}s)")
                finalized.id
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to recover orphaned phone workout session", e)
                null
            }
        }
    }

    private suspend fun clearLiveTablesSafely() {
        try {
            liveLocationDao.clear()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to clear liveLocationDao", e)
        }
        try {
            liveMetricSampleDao.clear()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to clear liveMetricSampleDao", e)
        }
    }

    private fun computeBestPace1km(points: List<WorkoutPointEntity>): Double? {
        val range = ActivityDetailViewModel.findBest1kmSegmentIndices(points) ?: return null
        val startPt = points[range.first]
        val endPt = points[range.last]
        val startDist = (startPt.distanceGps ?: startPt.distanceSteps ?: 0).toDouble()
        val endDist = (endPt.distanceGps ?: endPt.distanceSteps ?: 0).toDouble()
        val deltaKm = (endDist - startDist) / 1000.0
        if (deltaKm <= 0.0) return null
        val startMs = LapManager.parseElapsedMillis(startPt.time)
        val endMs = LapManager.parseElapsedMillis(endPt.time)
        val deltaMin = (endMs - startMs) / 60_000.0
        return if (deltaMin > 0.0) round2(deltaMin / deltaKm) else null
    }

    companion object {
        private const val TAG = "PhoneWorkoutController"
        private const val SUMMARY_SYNC_TIMEOUT_MS = 5_000L

        private fun round2(value: Double): Double = Math.round(value * 100.0) / 100.0
    }
}
