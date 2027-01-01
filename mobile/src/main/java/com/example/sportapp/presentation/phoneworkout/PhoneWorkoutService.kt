package com.example.sportapp.presentation.phoneworkout

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.workDataOf
import com.example.sportapp.MainActivity
import com.example.sportapp.MobileTexts
import com.example.sportapp.TextsMobilePL
import com.example.sportapp.config.FeatureFlagProvider
import com.example.sportapp.data.AltitudeManager
import com.example.sportapp.data.ElevationSource
import com.example.sportapp.data.LapManager
import com.example.sportapp.data.MobileWorkoutSummarySyncManager
import com.example.sportapp.data.db.LiveLocationDao
import com.example.sportapp.data.db.LiveLocationPoint
import com.example.sportapp.data.db.LiveMetricSampleDao
import com.example.sportapp.data.db.WorkoutDao
import com.example.sportapp.data.db.WorkoutDefinitionDao
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.data.model.getLocalizedActivityName
import com.example.sportapp.data.shouldAutoExportToHealthConnect
import com.example.sportapp.data.shouldAutoExportToStrava
import com.example.sportapp.data.strava.StravaSyncWorker
import com.example.sportapp.healthconnect.ExerciseExportUseCase
import com.example.sportapp.presentation.settings.HealthData
import com.example.sportapp.presentation.settings.MobileSettingsManager
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Provider

/**
 * Niezależny Foreground Service do rejestrowania pełnego treningu bezpośrednio na telefonie (bez zegarka):
 * - Korzysta wyłącznie z dostępnych czujników telefonu (GPS, barometr, krokomierz) z bezpieczną degradacją.
 * - Zapisuje punkty 1 Hz buforowane w RAM do `workouts` + `workout_points` + `workout_laps`
 *   oraz na żywo do `live_location_points` i `live_metric_samples` (mapa i wykresy live).
 * - Publikuje lekkie podsumowanie zakończonego treningu do zegarka przez [MobileWorkoutSummarySyncManager].
 */
@AndroidEntryPoint
class PhoneWorkoutService : Service(), SensorEventListener {

    @Inject lateinit var workoutDao: WorkoutDao
    @Inject lateinit var workoutDefinitionDao: WorkoutDefinitionDao
    @Inject lateinit var liveLocationDao: LiveLocationDao
    @Inject lateinit var liveMetricSampleDao: LiveMetricSampleDao
    @Inject lateinit var lapManager: LapManager
    @Inject lateinit var mobileSettingsManager: MobileSettingsManager
    @Inject lateinit var altitudeManager: AltitudeManager
    @Inject lateinit var activeSessionStore: PhoneActiveSessionStore
    @Inject lateinit var sessionController: PhoneWorkoutSessionController
    @Inject lateinit var summarySyncManager: MobileWorkoutSummarySyncManager
    @Inject lateinit var exerciseExportUseCaseProvider: Provider<ExerciseExportUseCase>
    @Inject lateinit var featureFlagProvider: FeatureFlagProvider

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private var sensorManager: SensorManager? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var locationCallback: LocationCallback? = null

    private var startInitJob: Job? = null
    private var tickJob: Job? = null
    private var isForegroundStarted: Boolean = false
    private val isStopping = AtomicBoolean(false)

    // Ochrona przed wyścigami START / PAUSE / STOP w oknie asynchronicznej inicjalizacji
    @Volatile private var isStarting: Boolean = false
    @Volatile private var pendingStopRequested: Boolean = false
    @Volatile private var pendingPauseRequested: Boolean = false

    // Stan aktywnej sesji
    @Volatile private var sessionStatus: PhoneWorkoutStatus = PhoneWorkoutStatus.IDLE
    private var currentWorkout: WorkoutEntity? = null
    private var currentDefinition: WorkoutDefinition? = null
    private var currentHardwarePlan: PhoneHardwarePlan? = null
    private var currentCapabilities: PhoneSensorCapabilities? = null
    private var currentHealthData: HealthData = HealthData()
    @Volatile private var currentTexts: MobileTexts = TextsMobilePL
    private var logger: PhoneWorkoutLogger? = null

    @Volatile private var elapsedSeconds: Long = 0L
    @Volatile private var totalCalories: Double = 0.0

    // Telemetria GPS
    @Volatile private var lastValidLocation: Location? = null
    @Volatile private var lastGpsFixElapsedMs: Long = 0L
    @Volatile private var latestLat: Double? = null
    @Volatile private var latestLon: Double? = null
    @Volatile private var latestAccuracy: Float? = null
    @Volatile private var latestGpsSpeedKmh: Float? = null
    @Volatile private var totalDistanceGpsMeters: Float = 0f
    private var isGpsTrackingActive: Boolean = false

    // Telemetria barometru
    @Volatile private var latestPressureHpa: Double? = null

    // Telemetria krokomierza (odporna na wielokrotne pauzy)
    private val stepLock = Any()
    private var cumulativeStepsBeforePause: Int = 0
    private var segmentBaseHardwareSteps: Int? = null
    @Volatile private var currentSessionSteps: Int = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            Log.w(TAG, "Restarted with null intent — stopping safely; recovery will handle checkpoint")
            serviceRunning = false
            stopSelf()
            return START_NOT_STICKY
        }

        val startedAsFgs = intent.getBooleanExtra(EXTRA_STARTED_AS_FGS, false)
        val requestedNeedsGps = intent.getBooleanExtra(EXTRA_NEEDS_GPS, true)

        if (!featureFlagProvider.isEffectivePhoneWorkoutEnabled) {
            Log.w(TAG, "Phone workout feature flag is disabled — stopping")
            if (startedAsFgs) {
                enterForegroundIfPermitted(definitionName = null, needsGps = requestedNeedsGps)
            }
            stopForegroundSafely()
            sessionController.resetToIdle()
            serviceRunning = false
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent.action) {
            ACTION_START -> {
                if (isStarting || (currentWorkout != null && sessionStatus != PhoneWorkoutStatus.IDLE)) {
                    Log.d(TAG, "Session already starting or active — ignoring duplicate ACTION_START")
                    return START_NOT_STICKY
                }
                val definitionId = intent.getLongExtra(EXTRA_DEFINITION_ID, -1L)
                if (definitionId <= 0L) {
                    Log.e(TAG, "ACTION_START missing valid definitionId")
                    if (startedAsFgs) {
                        enterForegroundIfPermitted(definitionName = null, needsGps = requestedNeedsGps)
                    }
                    stopForegroundSafely()
                    sessionController.resetToIdle()
                    serviceRunning = false
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (!enterForegroundIfPermitted(
                        definitionName = sessionController.state.value.definition?.name,
                        needsGps = requestedNeedsGps
                    )
                ) {
                    sessionController.resetToIdle()
                    serviceRunning = false
                    stopSelf()
                    return START_NOT_STICKY
                }
                serviceRunning = true
                isStopping.set(false)
                isStarting = true
                pendingStopRequested = false
                pendingPauseRequested = false
                startInitJob = serviceScope.launch {
                    initializeAndStartSession(definitionId)
                }
            }
            ACTION_PAUSE -> handlePause()
            ACTION_RESUME -> handleResume()
            ACTION_STOP -> handleStop()
            ACTION_REFRESH_PERMISSIONS -> handleRefreshPermissions()
            else -> Log.w(TAG, "Unknown action: ${intent.action}")
        }
        return START_NOT_STICKY
    }

    /**
     * Bezpiecznie uruchamia Foreground Service wyłącznie z typami uprawnień faktycznie przyznanymi w runtime
     * (Android 14/15 `targetSdk=35`). Gdy `fgsType == 0`, usługa działa jako zwykły foreground-app service
     * bez wywoływania `startForeground` (brak crashu `SecurityException`).
     */
    private fun enterForegroundIfPermitted(definitionName: String?, needsGps: Boolean): Boolean {
        val capabilities = PhoneSensorCapabilityResolver.detect(this)
        val fgsType = resolveForegroundServiceType(
            hasLocationPermission = capabilities.hasLocationPermission,
            hasActivityRecognitionPermission = capabilities.hasActivityRecognitionPermission,
            needsGps = needsGps
        )
        if (fgsType == 0) {
            isForegroundStarted = false
            return true
        }
        val notification = buildNotification(
            activityName = definitionName,
            elapsedSeconds = 0L,
            isPaused = false
        )
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, fgsType)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            isForegroundStarted = true
            true
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException starting foreground phone workout service (type=$fgsType)", e)
            false
        } catch (e: IllegalStateException) {
            Log.e(TAG, "IllegalStateException starting foreground phone workout service (type=$fgsType)", e)
            false
        }
    }

    private fun stopForegroundSafely() {
        if (isForegroundStarted) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            isForegroundStarted = false
        }
    }

    private suspend fun initializeAndStartSession(definitionId: Long) {
        try {
            val definition = withContext(Dispatchers.IO) {
                workoutDefinitionDao.getDefinitionById(definitionId)
            }
            if (definition == null || pendingStopRequested || isStopping.get()) {
                if (definition == null) Log.e(TAG, "Definition $definitionId not found in DB")
                abortStartup(insertedWorkout = null)
                return
            }

            val settings = withContext(Dispatchers.IO) {
                mobileSettingsManager.settingsFlow.first()
            }
            if (pendingStopRequested || isStopping.get()) {
                abortStartup(insertedWorkout = null)
                return
            }

            val capabilities = PhoneSensorCapabilityResolver.detect(this)
            val hardwarePlan = PhoneSensorCapabilityResolver.resolveHardwarePlan(definition, capabilities)
            val startTime = System.currentTimeMillis()

            val initialWorkout = WorkoutEntity(
                activityName = definition.name,
                baseType = definition.baseType,
                startTime = startTime,
                durationFormatted = "00:00:00",
                durationSeconds = 0L,
                autoLapDistance = definition.autoLapDistance,
                isIndoor = definition.isIndoor,
                isSynced = false,
                isFinished = false
            )

            val workoutId = withContext(Dispatchers.IO) {
                liveLocationDao.clear()
                liveMetricSampleDao.clear()
                workoutDao.insertWorkout(initialWorkout)
            }
            val savedWorkout = initialWorkout.copy(id = workoutId)

            if (pendingStopRequested || isStopping.get()) {
                abortStartup(insertedWorkout = savedWorkout)
                return
            }

            val elevationSource = when {
                hardwarePlan.useBarometerForAltitude -> ElevationSource.BAROMETER
                hardwarePlan.useGpsForAltitude -> ElevationSource.GPS
                else -> ElevationSource.NONE
            }
            val useRelativeBarometer = hardwarePlan.useBarometerForAltitude &&
                (definition.isIndoor || !hardwarePlan.useGpsForAltitude)
            altitudeManager.reset(
                hasBarometer = hardwarePlan.useBarometerForAltitude,
                relativeBarometerMode = useRelativeBarometer,
                initialReferenceAltitude = 0.0
            )

            currentDefinition = definition
            currentWorkout = savedWorkout
            currentHardwarePlan = hardwarePlan
            currentCapabilities = capabilities
            currentHealthData = settings.healthData
            currentTexts = settings.language.texts
            elapsedSeconds = 0L
            totalCalories = 0.0
            lastValidLocation = null
            lastGpsFixElapsedMs = 0L
            latestLat = null
            latestLon = null
            latestAccuracy = null
            latestGpsSpeedKmh = null
            totalDistanceGpsMeters = 0f
            latestPressureHpa = null
            synchronized(stepLock) {
                cumulativeStepsBeforePause = 0
                segmentBaseHardwareSteps = null
                currentSessionSteps = 0
            }

            logger = PhoneWorkoutLogger(
                workoutDao = workoutDao,
                workoutId = workoutId,
                sessionStartTime = startTime,
                healthData = settings.healthData,
                sensorConfigs = definition.sensors,
                baseType = definition.baseType,
                elevationSource = elevationSource,
                isIndoor = definition.isIndoor
            )

            val startPaused = pendingPauseRequested
            pendingPauseRequested = false
            sessionStatus = if (startPaused) PhoneWorkoutStatus.PAUSED else PhoneWorkoutStatus.ACTIVE
            isStarting = false

            sessionController.updateState {
                PhoneWorkoutUiState(
                    status = sessionStatus,
                    workoutId = workoutId,
                    definition = definition,
                    sessionStartTime = startTime,
                    durationSeconds = 0L,
                    liveMetrics = emptyMap(),
                    hardwarePlan = hardwarePlan,
                    capabilities = capabilities
                )
            }

            saveCheckpoint()
            updateNotification()
            if (!startPaused) {
                acquireWakeLock()
                registerHardwareSensors(hardwarePlan)
                if (hardwarePlan.needsGps) {
                    startGpsUpdates()
                }
                startTickLoop()
            }
            Log.i(TAG, "Started phone workout id=$workoutId (${definition.name}, paused=$startPaused, plan=$hardwarePlan)")
        } catch (e: CancellationException) {
            isStarting = false
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error initializing phone workout session", e)
            abortStartup(insertedWorkout = currentWorkout)
        }
    }

    private suspend fun abortStartup(insertedWorkout: WorkoutEntity?) {
        isStarting = false
        pendingStopRequested = false
        pendingPauseRequested = false
        releaseWakeLock()
        unregisterHardwareSensors()
        stopGpsUpdates()
        withContext(NonCancellable + Dispatchers.IO) {
            if (insertedWorkout != null) {
                try {
                    workoutDao.deleteWorkoutWithAllData(insertedWorkout)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to delete aborted startup workout ${insertedWorkout.id}", e)
                }
            }
            try {
                activeSessionStore.clear()
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clear activeSessionStore on abort", e)
            }
        }
        withContext(NonCancellable + Dispatchers.Main) {
            stopForegroundSafely()
            currentWorkout = null
            currentDefinition = null
            currentHardwarePlan = null
            logger = null
            sessionStatus = PhoneWorkoutStatus.IDLE
            sessionController.resetToIdle()
            serviceRunning = false
            stopSelf()
        }
    }

    private fun startTickLoop() {
        tickJob?.cancel()
        tickJob = serviceScope.launch {
            var nextTickElapsedMs = SystemClock.elapsedRealtime() + 1_000L
            while (isActive && sessionStatus == PhoneWorkoutStatus.ACTIVE) {
                val waitMs = (nextTickElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(50L)
                delay(waitMs)
                if (sessionStatus != PhoneWorkoutStatus.ACTIVE) break

                nextTickElapsedMs += 1_000L
                val nowElapsed = SystemClock.elapsedRealtime()
                if (nextTickElapsedMs < nowElapsed - 2_000L) {
                    nextTickElapsedMs = nowElapsed + 1_000L
                }

                elapsedSeconds += 1L
                processOneSecondTick(nowElapsed)
            }
        }
    }

    private suspend fun processOneSecondTick(nowElapsedMs: Long) {
        val activeLogger = logger ?: return
        val plan = currentHardwarePlan ?: return
        val definition = currentDefinition ?: return

        val gpsSpeedKmh: Float? = if (plan.useGpsTrack) {
            val stale = lastGpsFixElapsedMs == 0L || (nowElapsedMs - lastGpsFixElapsedMs) > GPS_STALE_SPEED_TIMEOUT_MS
            if (stale) 0f else (latestGpsSpeedKmh ?: 0f)
        } else {
            null
        }
        val distanceGps: Float? = if (plan.useGpsTrack) totalDistanceGpsMeters else null
        val steps: Int? = if (plan.useStepCounter) currentSessionSteps else null
        val altitudeMeters: Double? = if (plan.useBarometerForAltitude || plan.useGpsForAltitude) {
            altitudeManager.currentAltitude
        } else {
            null
        }
        val pressureHpa: Double? = if (plan.useBarometer) latestPressureHpa else null

        // Chwilowa kadencja z 20-sekundowego okna kroczącego (na postoju > 20 s spada do 0.0 -> 1.5 MET)
        val windowCadence: Double? = activeLogger.peekWindowCadence(elapsedSeconds, steps)
        val effectiveSpeedKmh: Double? = gpsSpeedKmh?.toDouble()
            ?: windowCadence?.let { (it * currentHealthData.stepLength * 60.0) / 100_000.0 }

        val calorieMin = PhoneCalorieEstimator.estimateCaloriesPerMinute(
            baseType = definition.baseType,
            weightKg = currentHealthData.weight,
            speedKmh = effectiveSpeedKmh,
            stepsPerMin = windowCadence
        )
        totalCalories += calorieMin / 60.0

        val tick = activeLogger.logSecond(
            durationSeconds = elapsedSeconds,
            lat = if (plan.useGpsTrack) latestLat else null,
            lon = if (plan.useGpsTrack) latestLon else null,
            accuracy = if (plan.useGpsTrack) latestAccuracy else null,
            steps = steps,
            distanceGpsMeters = distanceGps,
            speedGpsKmh = gpsSpeedKmh,
            altitudeMeters = altitudeMeters,
            pressureHpa = pressureHpa,
            calorieMin = calorieMin,
            calorieSum = totalCalories
        )

        if (tick.liveSampleEntity != null) {
            withContext(Dispatchers.IO) {
                try {
                    liveMetricSampleDao.upsert(tick.liveSampleEntity)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to upsert live metric sample", e)
                }
            }
        }

        sessionController.updateState { prev ->
            prev.copy(
                status = sessionStatus,
                durationSeconds = elapsedSeconds,
                liveMetrics = tick.liveMetricsMap
            )
        }

        if (elapsedSeconds % FLUSH_INTERVAL_SECONDS == 0L) {
            activeLogger.flushPoints()
            saveCheckpoint()
            updateNotification()
        }
    }

    private fun handlePause() {
        if (isStarting) {
            pendingPauseRequested = true
            sessionController.updateState { prev -> prev.copy(status = PhoneWorkoutStatus.PAUSED) }
            return
        }
        if (sessionStatus != PhoneWorkoutStatus.ACTIVE) return
        sessionStatus = PhoneWorkoutStatus.PAUSED
        tickJob?.cancel()
        tickJob = null

        stopGpsUpdates()
        unregisterHardwareSensors()
        releaseWakeLock()
        synchronized(stepLock) {
            cumulativeStepsBeforePause = currentSessionSteps
            segmentBaseHardwareSteps = null
        }
        lastValidLocation = null
        latestGpsSpeedKmh = null
        lastGpsFixElapsedMs = 0L

        altitudeManager.onPauseOrResume()
        logger?.onPauseOrResumeBoundary()

        sessionController.updateState { prev ->
            prev.copy(status = PhoneWorkoutStatus.PAUSED, durationSeconds = elapsedSeconds)
        }
        updateNotification()

        serviceScope.launch(Dispatchers.IO) {
            try {
                logger?.flushPoints()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to flush points on pause", e)
            }
            saveCheckpoint()
        }
        Log.i(TAG, "Paused phone workout at ${elapsedSeconds}s")
    }

    private fun handleResume() {
        if (isStarting) {
            pendingPauseRequested = false
            sessionController.updateState { prev -> prev.copy(status = PhoneWorkoutStatus.ACTIVE) }
            return
        }
        if (sessionStatus != PhoneWorkoutStatus.PAUSED) return

        // Reset filtrów wysokości i kotwicy kroków PRZED przejściem do ACTIVE
        altitudeManager.onPauseOrResume()
        logger?.onPauseOrResumeBoundary()
        synchronized(stepLock) {
            segmentBaseHardwareSteps = null
        }
        lastValidLocation = null
        latestGpsSpeedKmh = null
        lastGpsFixElapsedMs = 0L

        sessionStatus = PhoneWorkoutStatus.ACTIVE
        sessionController.updateState { prev ->
            prev.copy(status = PhoneWorkoutStatus.ACTIVE, durationSeconds = elapsedSeconds)
        }
        acquireWakeLock()
        val plan = currentHardwarePlan
        if (plan != null) {
            registerHardwareSensors(plan)
            if (plan.useGpsTrack || (plan.useGpsForAltitude && !altitudeManager.isRelativeMode() && (!plan.useBarometerForAltitude || !altitudeManager.isCalibrated()))) {
                startGpsUpdates()
            }
        }
        updateNotification()
        startTickLoop()

        serviceScope.launch(Dispatchers.IO) {
            saveCheckpoint()
        }
        Log.i(TAG, "Resumed phone workout at ${elapsedSeconds}s")
    }

    private fun handleRefreshPermissions() {
        val definition = currentDefinition ?: return
        if (sessionStatus != PhoneWorkoutStatus.ACTIVE && sessionStatus != PhoneWorkoutStatus.PAUSED) return

        val updatedCaps = PhoneSensorCapabilityResolver.detect(this)
        val updatedPlan = PhoneSensorCapabilityResolver.resolveHardwarePlan(definition, updatedCaps)
        val previousPlan = currentHardwarePlan
        currentCapabilities = updatedCaps
        currentHardwarePlan = updatedPlan

        sessionController.updateState { prev ->
            prev.copy(
                hardwarePlan = updatedPlan,
                capabilities = updatedCaps
            )
        }

        if (sessionStatus == PhoneWorkoutStatus.ACTIVE) {
            if (previousPlan != updatedPlan) {
                unregisterHardwareSensors()
                registerHardwareSensors(updatedPlan)
            }
            val shouldRunGps = updatedPlan.useGpsTrack ||
                (updatedPlan.useGpsForAltitude && !altitudeManager.isRelativeMode() && (!updatedPlan.useBarometerForAltitude || !altitudeManager.isCalibrated()))
            if (shouldRunGps && !isGpsTrackingActive) {
                startGpsUpdates()
            }
        }
        Log.i(TAG, "Refreshed phone workout permissions (plan=$updatedPlan)")
    }

    private fun handleStop() {
        if (isStarting) {
            // Inicjalizacja w toku — sygnalizujemy przerwanie, a initializeAndStartSession bezpiecznie posprząta
            pendingStopRequested = true
            return
        }
        if (!isStopping.compareAndSet(false, true)) return
        sessionStatus = PhoneWorkoutStatus.FINISHED

        val activeTickJob = tickJob
        tickJob = null
        stopGpsUpdates()
        unregisterHardwareSensors()
        releaseWakeLock()

        serviceScope.launch {
            // Gwarantujemy zakończenie bieżącego tiku PRZED flushem i podsumowaniem (brak wyścigu na PhoneWorkoutLogger)
            activeTickJob?.cancelAndJoin()

            val activeLogger = logger
            val baseWorkout = currentWorkout
            val definition = currentDefinition
            val plan = currentHardwarePlan
            val finalDurationSec = elapsedSeconds
            val finalDistGps = if (plan?.useGpsTrack == true) totalDistanceGpsMeters.toDouble() else null
            val finalSteps = if (plan?.useStepCounter == true) currentSessionSteps else null
            val finalCalories = totalCalories

            withContext(NonCancellable + Dispatchers.IO) {
                var finishedWorkout: WorkoutEntity? = null
                try {
                    if (activeLogger != null && baseWorkout != null) {
                        activeLogger.flushPoints()
                        val allPoints = workoutDao.getPointsForWorkout(baseWorkout.id)
                        val entity = activeLogger.buildFinalWorkoutEntity(
                            baseWorkout = baseWorkout,
                            durationSeconds = finalDurationSec,
                            totalDistanceGpsMeters = finalDistGps,
                            totalSteps = finalSteps,
                            totalCalories = finalCalories,
                            allSavedPoints = allPoints
                        )
                        val autoLap = definition?.autoLapDistance ?: baseWorkout.autoLapDistance
                        val laps = if (autoLap != null && autoLap > 0.0 && allPoints.size >= 2) {
                            lapManager.processLaps(entity.id, allPoints, autoLap)
                        } else {
                            emptyList()
                        }
                        workoutDao.finalizeWorkoutWithLaps(entity, laps)
                        finishedWorkout = entity
                    }
                    activeSessionStore.clear()
                    try {
                        liveLocationDao.clear()
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to clear liveLocationDao on stop", e)
                    }
                    try {
                        liveMetricSampleDao.clear()
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to clear liveMetricSampleDao on stop", e)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error finalizing phone workout in Room", e)
                }

                // Natychmiast powiadamiamy UI o zapisanym workoutId (nie blokujemy nawigacji na Wear/HC)
                if (finishedWorkout != null) {
                    sessionController.markFinished(finishedWorkout.id)
                } else {
                    sessionController.resetToIdle()
                }

                // Post-save: kolejkowanie + synchronizacja lekkiego podsumowania do zegarka oraz auto-eksporty
                if (finishedWorkout != null) {
                    withTimeoutOrNull(SUMMARY_SYNC_TIMEOUT_MS) {
                        summarySyncManager.enqueueAndSyncWorkoutSummary(finishedWorkout)
                    }
                    runPostSaveCloudExports(finishedWorkout)
                }
            }

            withContext(NonCancellable + Dispatchers.Main) {
                stopForegroundSafely()
                currentWorkout = null
                currentDefinition = null
                currentHardwarePlan = null
                logger = null
                serviceRunning = false
                stopSelf()
            }
        }
    }

    private suspend fun runPostSaveCloudExports(workout: WorkoutEntity) {
        if (!workout.isFinished || workout.durationSeconds < 60L) return
        val settings = try {
            mobileSettingsManager.settingsFlow.first()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not read settings for post-save exports", e)
            return
        }
        val flags = featureFlagProvider.flags

        if (shouldAutoExportToHealthConnect(settings.autoExportToHC, flags)) {
            try {
                withTimeoutOrNull(HC_EXPORT_TIMEOUT_MS) {
                    exerciseExportUseCaseProvider.get().exportActivityToHC(workout.id)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Auto-export phone workout ${workout.id} to HC failed", e)
            }
        }

        if (shouldAutoExportToStrava(settings.autoExportToStrava, flags) && (workout.distanceGps ?: 0.0) >= 10.0) {
            try {
                enqueueStravaSync(workout.id)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to enqueue Strava sync for phone workout ${workout.id}", e)
            }
        }
    }

    private fun enqueueStravaSync(workoutId: Long) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val syncRequest = OneTimeWorkRequestBuilder<StravaSyncWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(StravaSyncWorker.EXTRA_WORKOUT_ID to workoutId))
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                WorkRequest.MIN_BACKOFF_MILLIS,
                TimeUnit.MILLISECONDS
            )
            .addTag("StravaSync_$workoutId")
            .build()
        WorkManager.getInstance(applicationContext).enqueue(syncRequest)
    }

    private suspend fun saveCheckpoint() {
        val workout = currentWorkout ?: return
        val definition = currentDefinition ?: return
        try {
            activeSessionStore.saveCheckpoint(
                PersistedPhoneSession(
                    workoutId = workout.id,
                    definitionId = definition.id,
                    activityName = definition.name,
                    baseType = definition.baseType,
                    startTime = workout.startTime,
                    status = sessionStatus.name,
                    elapsedSeconds = elapsedSeconds,
                    lastCheckpointMillis = System.currentTimeMillis(),
                    autoLapDistance = definition.autoLapDistance,
                    isIndoor = definition.isIndoor
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save PhoneActiveSessionStore checkpoint", e)
        }
    }

    private fun registerHardwareSensors(plan: PhoneHardwarePlan) {
        val manager = sensorManager ?: return
        if (plan.useBarometer) {
            manager.getDefaultSensor(Sensor.TYPE_PRESSURE)?.let { pressureSensor ->
                manager.registerListener(this, pressureSensor, SensorManager.SENSOR_DELAY_NORMAL)
            }
        }
        if (plan.useStepCounter) {
            manager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)?.let { stepSensor ->
                manager.registerListener(this, stepSensor, SensorManager.SENSOR_DELAY_NORMAL)
            }
        }
    }

    private fun unregisterHardwareSensors() {
        runCatching { sensorManager?.unregisterListener(this) }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.values.isEmpty()) return
        if (sessionStatus != PhoneWorkoutStatus.ACTIVE) return
        when (event.sensor.type) {
            Sensor.TYPE_PRESSURE -> {
                val hpa = event.values[0]
                if (hpa.isFinite() && hpa > 0f) {
                    latestPressureHpa = hpa.toDouble()
                    if (currentHardwarePlan?.useBarometerForAltitude == true) {
                        altitudeManager.processPressure(hpa)
                    }
                }
            }
            Sensor.TYPE_STEP_COUNTER -> {
                val rawSteps = event.values[0].toInt()
                synchronized(stepLock) {
                    val base = segmentBaseHardwareSteps
                    if (base == null || rawSteps < base) {
                        segmentBaseHardwareSteps = rawSteps
                    }
                    val delta = (rawSteps - (segmentBaseHardwareSteps ?: rawSteps)).coerceAtLeast(0)
                    currentSessionSteps = cumulativeStepsBeforePause + delta
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    @SuppressLint("MissingPermission")
    private fun startGpsUpdates() {
        if (isGpsTrackingActive) return
        val caps = PhoneSensorCapabilityResolver.detect(this)
        if (!caps.canTrackGps) return

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000L)
            .setMinUpdateIntervalMillis(1_000L)
            .setWaitForAccurateLocation(false)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                for (location in result.locations) {
                    handleGpsLocation(location)
                }
            }
        }

        try {
            fusedLocationClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
            locationCallback = callback
            isGpsTrackingActive = true
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException requesting phone GPS updates", e)
            locationCallback = null
            isGpsTrackingActive = false
        } catch (e: Exception) {
            Log.e(TAG, "Error requesting phone GPS updates", e)
            locationCallback = null
            isGpsTrackingActive = false
        }
    }

    private fun stopGpsUpdates() {
        locationCallback?.let { cb ->
            runCatching { fusedLocationClient.removeLocationUpdates(cb) }
        }
        locationCallback = null
        isGpsTrackingActive = false
    }

    private fun handleGpsLocation(location: Location) {
        if (sessionStatus != PhoneWorkoutStatus.ACTIVE) return
        val plan = currentHardwarePlan ?: return
        if (location.hasAccuracy() && location.accuracy > MAX_HORIZONTAL_ACCURACY_M) return

        if (plan.useGpsForAltitude) {
            altitudeManager.onGpsLocation(location)
            // Jeśli GPS służył wyłącznie do kalibracji barometru (sport bez trasy/dystansu GPS),
            // po udanej kalibracji wyłączamy GPS dla oszczędności baterii.
            if (!plan.useGpsTrack && plan.useBarometer && altitudeManager.isCalibrated()) {
                Log.d(TAG, "Barometer calibrated via GPS — disabling calibration-only GPS")
                stopGpsUpdates()
                return
            }
        }

        if (!plan.useGpsTrack) return

        val prev = lastValidLocation
        if (prev != null) {
            val distMeters = prev.distanceTo(location)
            val dtSec = ((location.time - prev.time) / 1000.0).coerceAtLeast(0.5)
            val impliedSpeedMps = distMeters / dtSec
            if (impliedSpeedMps > MAX_REALISTIC_SPEED_MPS) {
                Log.w(TAG, "Rejected GPS teleport: ${distMeters}m in ${dtSec}s")
                return
            }
            val moving = distMeters >= MIN_GPS_STEP_METERS || (location.hasSpeed() && location.speed >= 0.4f)
            if (moving) {
                totalDistanceGpsMeters += distMeters
            }
            val speedMps = if (location.hasSpeed() && location.speed >= 0f) {
                location.speed.toDouble()
            } else if (moving) {
                impliedSpeedMps
            } else {
                0.0
            }
            latestGpsSpeedKmh = (speedMps * 3.6).toFloat()
        } else {
            latestGpsSpeedKmh = if (location.hasSpeed() && location.speed >= 0f) location.speed * 3.6f else 0f
        }

        lastValidLocation = location
        lastGpsFixElapsedMs = SystemClock.elapsedRealtime()
        latestLat = location.latitude
        latestLon = location.longitude
        latestAccuracy = if (location.hasAccuracy()) location.accuracy else null

        val recordMap = currentDefinition?.sensors?.any {
            it.sensorId == WorkoutSensor.MAP.id && (it.isRecording || it.isVisible)
        } == true
        if (recordMap) {
            serviceScope.launch(Dispatchers.IO) {
                try {
                    liveLocationDao.insert(
                        LiveLocationPoint(
                            latitude = location.latitude,
                            longitude = location.longitude,
                            timestamp = location.time.takeIf { it > 0L } ?: System.currentTimeMillis(),
                            bearing = if (location.hasBearing()) location.bearing else null,
                            altitude = (if (plan.useBarometerForAltitude || plan.useGpsForAltitude) {
                                altitudeManager.currentAltitude
                            } else {
                                null
                            }) ?: if (location.hasAltitude()) location.altitude else null,
                            accuracy = if (location.hasAccuracy()) location.accuracy else null
                        )
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to insert LiveLocationPoint", e)
                }
            }
        }
    }

    private fun acquireWakeLock() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not acquire WakeLock", e)
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not release WakeLock", e)
        }
    }

    private fun updateNotification() {
        if (!isForegroundStarted) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val notification = buildNotification(
            activityName = currentDefinition?.name,
            elapsedSeconds = elapsedSeconds,
            isPaused = sessionStatus == PhoneWorkoutStatus.PAUSED
        )
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    private fun buildNotification(
        activityName: String?,
        elapsedSeconds: Long,
        isPaused: Boolean
    ): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val localizedName = activityName?.takeIf { it.isNotBlank() }?.let {
            getLocalizedActivityName(it, currentTexts)
        }
        val title = if (!localizedName.isNullOrBlank()) "SportApp — $localizedName" else "SportApp"
        val elapsedStr = PhoneWorkoutLogger.formatElapsedTime(elapsedSeconds)
        val contentText = if (isPaused) "${currentTexts.LIVE_TRACKING_PAUSED.uppercase()} • $elapsedStr" else elapsedStr

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                currentTexts.LIVE_TAB_TRACKING,
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        startInitJob?.cancel()
        tickJob?.cancel()
        stopGpsUpdates()
        unregisterHardwareSensors()
        releaseWakeLock()
        isStarting = false
        serviceRunning = false
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "PhoneWorkoutService"
        private const val NOTIFICATION_ID = 1002
        private const val CHANNEL_ID = "phone_workout_channel"
        private const val WAKE_LOCK_TAG = "SportApp:PhoneWorkoutWakeLock"
        private const val WAKE_LOCK_TIMEOUT_MS = 10L * 60L * 60L * 1000L

        const val ACTION_START = "com.example.sportapp.phoneworkout.ACTION_START"
        const val ACTION_PAUSE = "com.example.sportapp.phoneworkout.ACTION_PAUSE"
        const val ACTION_RESUME = "com.example.sportapp.phoneworkout.ACTION_RESUME"
        const val ACTION_STOP = "com.example.sportapp.phoneworkout.ACTION_STOP"
        const val ACTION_REFRESH_PERMISSIONS = "com.example.sportapp.phoneworkout.ACTION_REFRESH_PERMISSIONS"
        const val EXTRA_DEFINITION_ID = "EXTRA_DEFINITION_ID"
        const val EXTRA_NEEDS_GPS = "EXTRA_NEEDS_GPS"
        const val EXTRA_STARTED_AS_FGS = "EXTRA_STARTED_AS_FGS"

        const val MAX_HORIZONTAL_ACCURACY_M = 25f
        const val MAX_REALISTIC_SPEED_MPS = 50.0
        const val MIN_GPS_STEP_METERS = 1.5f
        const val GPS_STALE_SPEED_TIMEOUT_MS = 5_000L
        const val FLUSH_INTERVAL_SECONDS = 15L
        private const val SUMMARY_SYNC_TIMEOUT_MS = 5_000L
        private const val HC_EXPORT_TIMEOUT_MS = 10_000L

        @Volatile
        private var serviceRunning: Boolean = false

        fun isServiceRunning(): Boolean = serviceRunning

        /**
         * Wylicza bezpieczną maskę typów Foreground Service zgodnie z ograniczeniami Androida 14/15 (`targetSdk=35`):
         * - `FOREGROUND_SERVICE_TYPE_LOCATION` dodawany tylko z przyznanym uprawnieniem lokalizacji;
         * - `FOREGROUND_SERVICE_TYPE_HEALTH` dodawany tylko z przyznanym `ACTIVITY_RECOGNITION` (API 34+);
         * - `0` gdy brak obu uprawnień (bezpieczny fallback bez `SecurityException`).
         */
        fun resolveForegroundServiceType(
            hasLocationPermission: Boolean,
            hasActivityRecognitionPermission: Boolean,
            needsGps: Boolean,
            sdkInt: Int = Build.VERSION.SDK_INT
        ): Int {
            if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                var types = 0
                if (needsGps && hasLocationPermission) {
                    types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                }
                if (hasActivityRecognitionPermission) {
                    types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
                }
                if (types == 0 && hasLocationPermission) {
                    types = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                }
                return types
            }
            if (sdkInt >= Build.VERSION_CODES.Q) {
                return if (hasLocationPermission) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
            }
            return 0
        }
    }
}
