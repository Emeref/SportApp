package com.example.sportapp.presentation.workout

import android.Manifest
import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.*
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import com.example.sportapp.R
import com.example.sportapp.TextsWearPL
import com.example.sportapp.WearTexts
import com.example.sportapp.config.WearFeatureFlagProvider
import com.example.sportapp.data.db.WorkoutDao
import com.example.sportapp.data.db.WorkoutDefinitionDao
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.data.model.getLocalizedActivityName
import com.example.sportapp.presentation.sensors.*
import com.example.sportapp.presentation.settings.HealthData
import com.example.sportapp.presentation.settings.ScreenBehavior
import com.example.sportapp.presentation.settings.SettingsManager
import com.google.android.gms.location.*
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.gson.Gson
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import java.util.*
import javax.inject.Inject

data class WorkoutData(
    val status: WorkoutStatus = WorkoutStatus.IDLE,
    val totalSeconds: Long = 0L,
    val formattedTime: String = "00:00",
    val lastPoint: WorkoutPointEntity? = null,
    val allPoints: List<WorkoutPointEntity> = emptyList(),
    val maxBpm: Int = 0,
    val maxSpeedGps: Double = 0.0,
    val maxSpeedSteps: Double = 0.0,
    val avgSpeedGps: Double = 0.0,
    val avgSpeedSteps: Double = 0.0,
    val sessionId: Long = -1L,
    val isFinished: Boolean = false,
    val finishedAvgBpm: Int = 0
)

@AndroidEntryPoint
class WorkoutService : Service(), SensorEventListener {

    @Inject lateinit var workoutDao: WorkoutDao
    @Inject lateinit var workoutDefinitionDao: WorkoutDefinitionDao
    @Inject lateinit var dataLayerManager: DataLayerManager
    @Inject lateinit var altitudeManager: AltitudeManager
    @Inject lateinit var wearFeatureFlagProvider: WearFeatureFlagProvider
    @Inject lateinit var activeWorkoutSessionStore: ActiveWorkoutSessionStore
    @Inject lateinit var liveSubscriptionRegistry: LiveSubscriptionRegistry
    @Inject lateinit var settingsManager: SettingsManager

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val gson = Gson()
    
    private lateinit var sensorManager: SensorManager
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private var wakeLock: PowerManager.WakeLock? = null
    private var logger: WorkoutLogger? = null
    
    private var _workoutState = MutableStateFlow<WorkoutData>(WorkoutData())
    val workoutState = _workoutState.asStateFlow()

    private var status = WorkoutStatus.IDLE
    private var isStartingOrResuming = false
    private var sessionGeneration: Long = 0L
    private var pendingStopRequested = false
    private var pendingPauseRequested = false
    private var currentWorkoutId: Long = -1
    private var currentDefinitionId: Long = -1
    private var startTimeMillis: Long = 0L
    private var totalMillisBeforePause: Long = 0L
    private var lastResumeTimeMillis: Long = 0L
    private var lastActiveCalorieTickMillis: Long = 0L
    private var totalSeconds = 0L
    private var heartRate = 0f
    private var maxBpm = 0
    private var currentSteps = 0
    private var lastSensorStepCount = -1
    private var totalDistance = 0f
    private var lastLocation: Location? = null
    private var speedKmH = 0f
    private var maxSpeedGps = 0.0
    private var maxSpeedSteps = 0.0
    private var altitude: Double? = null
    private var pressureValue = 0.0
    private var healthData: HealthData? = null
    @Volatile private var activeTexts: WearTexts = TextsWearPL
    private var sportDefinition: WorkoutDefinition? = null
    @Volatile private var activeBaseType: String = "Other"
    @Volatile private var activeIsIndoor: Boolean = false
    private var fallbackActivityName: String = ""
    private var totalCaloriesAcc = 0.0
    
    private val pointsList = mutableListOf<WorkoutPointEntity>()

    private var timerJob: Job? = null
    private var autosaveJob: Job? = null
    private var locationCallback: LocationCallback? = null
    private var requiredHardware: RequiredWorkoutHardware = WorkoutHardwarePlanner.resolve(null)
    private var gpsMode: WatchGpsMode = WatchGpsMode.OFF
    private var gpsPauseShutdownJob: Job? = null
    private var gpsAltitudeCalibrated = false
    private var hasHardwareBarometer = true

    private val batteryReceiver = object : BroadcastReceiver() {
        private var lastTriggeredLevel = -1
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_BATTERY_CHANGED && status != WorkoutStatus.IDLE) {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                val batteryPct = if (scale > 0) (level * 100 / scale.toFloat()).toInt() else -1
                val batteryStatus = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val isCharging = batteryStatus == BatteryManager.BATTERY_STATUS_CHARGING ||
                    batteryStatus == BatteryManager.BATTERY_STATUS_FULL

                when (resolveBatteryAction(batteryPct, isCharging)) {
                    BatteryAction.CHECKPOINT_SAVE -> {
                        if (batteryPct != lastTriggeredLevel) {
                            lastTriggeredLevel = batteryPct
                            serviceScope.launch(Dispatchers.IO) {
                                Log.w("WorkoutService", "Low battery checkpoint save triggered at $batteryPct% battery")
                                performSave(isFinal = false)
                            }
                        }
                    }
                    BatteryAction.CONTROLLED_STOP -> {
                        if (batteryPct != lastTriggeredLevel) {
                            lastTriggeredLevel = batteryPct
                            Log.w("WorkoutService", "Critical battery ($batteryPct%) without charger — stopping workout safely")
                            stopWorkout()
                        }
                    }
                    BatteryAction.NONE -> {
                        if (isCharging || batteryPct > 5) {
                            lastTriggeredLevel = -1
                        }
                    }
                }
            }
        }
    }

    fun getSportDefinition(): WorkoutDefinition? = sportDefinition

    fun getAvgBpm(): Int = logger?.getAvgBpm() ?: 0

    private fun isRecording(sensor: WorkoutSensor): Boolean {
        return sportDefinition?.sensors?.find { it.sensorId == sensor.id }?.isRecording == true
    }

    inner class LocalBinder : Binder() {
        fun getService(): WorkoutService = this@WorkoutService
    }

    override fun onBind(intent: Intent): IBinder = binder

    override fun onCreate() {
        super.onCreate()

        // Tworzymy kontekst z przypisaniem
        val attributionContext = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            createAttributionContext("workout_service")
        } else {
            this
        }

        // WAŻNE: Używamy attributionContext zamiast 'this' lub 'getSystemService'
        sensorManager = attributionContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(attributionContext)

        createNotificationChannel()
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) return START_STICKY
        
        when (intent.action) {
            ACTION_START -> {
                if (status != WorkoutStatus.IDLE || isStartingOrResuming) {
                    Log.d("WorkoutService", "Workout already starting or in progress, ignoring ACTION_START")
                    return START_STICKY
                }
                val definitionId = intent.getLongExtra(EXTRA_DEFINITION_ID, -1L)
                isStartingOrResuming = true
                pendingStopRequested = false
                pendingPauseRequested = false
                val myGeneration = ++sessionGeneration
                currentDefinitionId = definitionId
                updateInMemorySessionState(WorkoutStatus.IDLE, -1L, definitionId, starting = true)
                _workoutState.value = WorkoutData(status = WorkoutStatus.IDLE, sessionId = -1L, isFinished = false)
                ensureForegroundStarted()

                val explicitActivityName = intent.getStringExtra(EXTRA_ACTIVITY_NAME)
                val hDataJson = intent.getStringExtra(EXTRA_HEALTH_DATA_JSON)
                val hData = if (hDataJson != null) gson.fromJson(hDataJson, HealthData::class.java) else HealthData()

                serviceScope.launch {
                    try {
                        activeTexts = runCatching { settingsManager.settingsFlow.first().language.texts }.getOrDefault(TextsWearPL)
                        fallbackActivityName = explicitActivityName ?: activeTexts.GEN_ACTIVITY
                        val definition = if (definitionId != -1L) workoutDefinitionDao.getDefinitionById(definitionId) else null
                        sportDefinition = definition
                        startTimeMillis = System.currentTimeMillis()

                        val workout = WorkoutEntity(
                            activityName = definition?.name ?: fallbackActivityName,
                            baseType = definition?.baseType ?: "Other",
                            startTime = startTimeMillis,
                            durationFormatted = "00:00",
                            steps = 0,
                            distanceSteps = 0.0,
                            distanceGps = 0.0,
                            avgSpeedSteps = 0.0,
                            avgSpeedGps = 0.0,
                            totalAscent = 0.0,
                            totalDescent = 0.0,
                            avgBpm = 0.0,
                            maxBpm = 0,
                            totalCalories = 0.0,
                            maxCalorieMin = 0.0,
                            durationSeconds = 0,
                            autoLapDistance = definition?.autoLapDistance,
                            isIndoor = definition?.isIndoor ?: false,
                            isFinished = false // Startujemy z false
                        )
                        currentWorkoutId = workoutDao.insertWorkout(workout)
                        val shouldStopBeforeStart = withContext(Dispatchers.Main) { pendingStopRequested }
                        if (shouldStopBeforeStart) {
                            handlePendingStopDuringStartup(myGeneration)
                            return@launch
                        }
                        withContext(Dispatchers.Main) {
                            startWorkout(hData)
                            if (pendingPauseRequested) {
                                pendingPauseRequested = false
                                pauseWorkout()
                            }
                        }
                    } finally {
                        withContext(Dispatchers.Main) {
                            if (sessionGeneration == myGeneration) {
                                isStartingOrResuming = false
                                if (status == WorkoutStatus.IDLE) {
                                    updateInMemorySessionState(WorkoutStatus.IDLE, -1L, -1L, starting = false)
                                }
                            }
                        }
                    }
                }
            }
            ACTION_RESUME_RECOVERED -> {
                if (status != WorkoutStatus.IDLE || isStartingOrResuming) {
                    Log.d("WorkoutService", "Workout already starting or in progress, ignoring ACTION_RESUME_RECOVERED")
                    return START_STICKY
                }
                val recoveredWorkoutId = intent.getLongExtra(EXTRA_RECOVERED_WORKOUT_ID, -1L)
                if (recoveredWorkoutId <= 0L) {
                    abortForegroundStartupSafely()
                    return START_NOT_STICKY
                }
                val definitionId = intent.getLongExtra(EXTRA_DEFINITION_ID, -1L)
                isStartingOrResuming = true
                pendingStopRequested = false
                pendingPauseRequested = false
                val myGeneration = ++sessionGeneration
                currentDefinitionId = definitionId
                updateInMemorySessionState(WorkoutStatus.IDLE, -1L, definitionId, starting = true)
                _workoutState.value = WorkoutData(status = WorkoutStatus.IDLE, sessionId = -1L, isFinished = false)
                ensureForegroundStarted()

                val hDataJson = intent.getStringExtra(EXTRA_HEALTH_DATA_JSON)
                val hData = if (hDataJson != null) gson.fromJson(hDataJson, HealthData::class.java) else HealthData()

                serviceScope.launch {
                    try {
                        activeTexts = runCatching { settingsManager.settingsFlow.first().language.texts }.getOrDefault(TextsWearPL)
                        val existingWorkout = workoutDao.getWorkoutById(recoveredWorkoutId)
                        if (existingWorkout == null || existingWorkout.isFinished) {
                            activeWorkoutSessionStore.clearSession()
                            withContext(Dispatchers.Main) {
                                abortForegroundStartupSafely()
                            }
                            return@launch
                        }
                        val existingPoints = workoutDao.getPointsForWorkout(recoveredWorkoutId)
                        val definition = if (definitionId != -1L) {
                            workoutDefinitionDao.getDefinitionById(definitionId)
                        } else {
                            null
                        }
                        sportDefinition = definition
                        fallbackActivityName = existingWorkout.activityName
                        startTimeMillis = existingWorkout.startTime
                        currentWorkoutId = recoveredWorkoutId
                        val shouldStopBeforeStart = withContext(Dispatchers.Main) { pendingStopRequested }
                        if (shouldStopBeforeStart) {
                            handlePendingStopDuringStartup(myGeneration)
                            return@launch
                        }
                        withContext(Dispatchers.Main) {
                            startWorkout(hData, existingWorkout = existingWorkout, existingPoints = existingPoints)
                            if (pendingPauseRequested) {
                                pendingPauseRequested = false
                                pauseWorkout()
                            }
                        }
                    } finally {
                        withContext(Dispatchers.Main) {
                            if (sessionGeneration == myGeneration) {
                                isStartingOrResuming = false
                                if (status == WorkoutStatus.IDLE) {
                                    updateInMemorySessionState(WorkoutStatus.IDLE, -1L, -1L, starting = false)
                                }
                            }
                        }
                    }
                }
            }
            ACTION_PAUSE_RESUME -> togglePause()
            ACTION_PAUSE -> {
                if (isStartingOrResuming) {
                    pendingPauseRequested = true
                } else {
                    pauseWorkout()
                }
            }
            ACTION_RESUME -> {
                if (isStartingOrResuming) {
                    pendingPauseRequested = false
                } else {
                    resumeWorkout()
                }
            }
            ACTION_STOP -> {
                if (isStartingOrResuming) {
                    pendingStopRequested = true
                } else {
                    stopWorkout()
                }
            }
            ACTION_PUBLISH_STATE -> {
                if (status != WorkoutStatus.IDLE) {
                    val point = _workoutState.value.lastPoint ?: existingPointsFallback()
                    serviceScope.launch {
                        publishLiveSessionState(point, isFinished = false)
                    }
                }
            }
        }
        return START_STICKY
    }

    private fun startWorkout(
        hData: HealthData,
        existingWorkout: WorkoutEntity? = null,
        existingPoints: List<WorkoutPointEntity> = emptyList()
    ) {
        if (status != WorkoutStatus.IDLE) return

        val priorSeconds = if (existingWorkout != null) {
            val lastPtSec = existingPoints.lastOrNull()?.let {
                OrphanedWorkoutRecoveryManager.parseElapsedSeconds(it.time)
            } ?: 0L
            maxOf(existingWorkout.durationSeconds, lastPtSec)
        } else {
            0L
        }

        this.healthData = hData
        status = WorkoutStatus.ACTIVE
        updateInMemorySessionState(status, currentWorkoutId, currentDefinitionId)
        val startOrResumeNow = System.currentTimeMillis()
        lastResumeTimeMillis = startOrResumeNow
        lastActiveCalorieTickMillis = startOrResumeNow
        totalMillisBeforePause = priorSeconds * 1000L
        totalSeconds = priorSeconds
        heartRate = 0f
        maxBpm = if (existingWorkout != null) {
            existingPoints.mapNotNull { it.bpm }.maxOrNull() ?: (existingWorkout.maxBpm ?: 0)
        } else 0
        lastSensorStepCount = -1
        currentSteps = if (existingWorkout != null) {
            existingPoints.lastOrNull { it.steps != null }?.steps ?: (existingWorkout.steps ?: 0)
        } else 0
        totalDistance = if (existingWorkout != null) {
            existingPoints.lastOrNull { it.distanceGps != null }?.distanceGps?.toFloat()
                ?: (existingWorkout.distanceGps?.toFloat() ?: 0f)
        } else 0f
        lastLocation = null
        speedKmH = 0f
        maxSpeedGps = existingPoints.mapNotNull { it.speedGps }.maxOrNull() ?: 0.0
        maxSpeedSteps = existingPoints.mapNotNull { it.speedSteps }.maxOrNull() ?: 0.0
        altitude = existingPoints.lastOrNull { it.altitude != null }?.altitude
        pressureValue = 0.0
        totalCaloriesAcc = if (existingWorkout != null) {
            existingPoints.lastOrNull { it.calorieSum != null }?.calorieSum ?: (existingWorkout.totalCalories ?: 0.0)
        } else 0.0
        pointsList.clear()
        if (existingPoints.isNotEmpty()) {
            pointsList.addAll(existingPoints.takeLast(200))
        }

        activeBaseType = existingWorkout?.baseType ?: sportDefinition?.baseType ?: "Other"
        activeIsIndoor = existingWorkout?.isIndoor ?: sportDefinition?.isIndoor ?: false
        val effectiveDefinitionForHardware = sportDefinition?.copy(isIndoor = activeIsIndoor)
        requiredHardware = WorkoutHardwarePlanner.resolve(effectiveDefinitionForHardware).let { hw ->
            if (effectiveDefinitionForHardware == null && activeIsIndoor) {
                hw.copy(gps = false, gpsOnlyForAltitudeCalibration = false)
            } else {
                hw
            }
        }
        gpsAltitudeCalibrated = false
        hasHardwareBarometer = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE) != null
        val hasLocationPermission =
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val useRelativeBarometer = hasHardwareBarometer && (activeIsIndoor || !hasLocationPermission)
        val recoveredLastAltitude = existingPoints.lastOrNull { it.altitude != null }?.altitude ?: 0.0
        altitudeManager.reset(
            hasBarometer = hasHardwareBarometer,
            relativeBarometerMode = useRelativeBarometer,
            initialReferenceAltitude = recoveredLastAltitude
        )
        val elevationSource = when {
            hasHardwareBarometer -> ElevationSource.BAROMETER
            activeIsIndoor -> ElevationSource.NONE
            else -> ElevationSource.GPS
        }
        logger = WorkoutLogger(
            workoutDao = workoutDao,
            workoutId = currentWorkoutId,
            healthData = hData,
            sensorConfigs = sportDefinition?.sensors ?: emptyList(),
            baseType = activeBaseType,
            elevationSource = elevationSource,
            isIndoor = activeIsIndoor
        ).also {
            it.seedFromExistingPoints(existingPoints)
        }
        serviceScope.launch(Dispatchers.IO) {
            persistActiveSessionCheckpoint()
        }
        
        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK, "SportApp:WorkoutWakeLock"
        ).apply { acquire(10*60*60*1000L) }

        ensureForegroundStarted()
        
        setupOngoingActivity()
        
        registerSensors()
        startTimer()
        startAutosave()
        val shouldStartGps = requiredHardware.gps &&
            !(requiredHardware.gpsOnlyForAltitudeCalibration && altitudeManager.isRelativeMode())
        if (shouldStartGps) {
            applyGpsMode(WatchGpsMode.ACTIVE_HIGH_ACCURACY)
        }
        updateState(null)
        serviceScope.launch {
            publishLiveSessionState(null, isFinished = false)
        }
    }

    private suspend fun handlePendingStopDuringStartup(myGeneration: Long) {
        val finishedWorkoutId = currentWorkoutId
        val subscribers = liveSubscriptionRegistry.activeSubscribers(System.currentTimeMillis())
        liveSubscriptionRegistry.clear()
        withContext(Dispatchers.Main) {
            pendingStopRequested = false
            pendingPauseRequested = false
            status = WorkoutStatus.IDLE
            isStartingOrResuming = false
            updateInMemorySessionState(WorkoutStatus.IDLE, -1L, -1L, starting = false)
            updateState(
                lastPoint = null,
                isFinished = true,
                finishedAvgBpm = 0,
                sessionIdOverride = finishedWorkoutId
            )
            val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.cancel(NOTIFICATION_ID)
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        performSave(isFinal = true)
        publishLiveSessionState(null, isFinished = true)
        if (subscribers.isNotEmpty()) {
            sendFinishedMetrics(subscribers, null)
        }
        dataLayerManager.syncAll()
        withContext(Dispatchers.Main) {
            if (sessionGeneration == myGeneration && status == WorkoutStatus.IDLE && !isStartingOrResuming) {
                stopSelf()
            }
        }
    }

    private fun ensureForegroundStarted() {
        val notification = createNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val hasLocationPermission =
                ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            val fgType = if (hasLocationPermission) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
            }
            val startedTyped = runCatching {
                startForeground(NOTIFICATION_ID, notification, fgType)
            }
            if (startedTyped.isFailure) {
                Log.w("WorkoutService", "Typed startForeground failed, falling back", startedTyped.exceptionOrNull())
                runCatching { startForeground(NOTIFICATION_ID, notification) }
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun setupOngoingActivity() {
        val intent = Intent(this, com.example.sportapp.presentation.MainActivity::class.java).apply {
            putExtra("EXTRA_DEFINITION_ID", currentDefinitionId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        val ongoingActivity = OngoingActivity.Builder(
            applicationContext, NOTIFICATION_ID, createNotificationBuilder()
        ).setStaticIcon(R.mipmap.ic_launcher)
            .setTouchIntent(pendingIntent)
            .setStatus(
                Status.Builder()
                    .addPart("name", Status.TextPart(getLocalizedActivityName(sportDefinition?.name ?: fallbackActivityName.ifBlank { activeTexts.GEN_ACTIVITY }, activeTexts)))
                    .build()
            )
            .build()

        ongoingActivity.apply(applicationContext)
    }

    private fun togglePause() {
        if (status == WorkoutStatus.ACTIVE) {
            pauseWorkout()
        } else if (status == WorkoutStatus.PAUSED) {
            resumeWorkout()
        }
    }

    private fun pauseWorkout() {
        if (status != WorkoutStatus.ACTIVE) return
        status = WorkoutStatus.PAUSED
        totalMillisBeforePause += (System.currentTimeMillis() - lastResumeTimeMillis)
        totalSeconds = totalMillisBeforePause / 1000
        speedKmH = 0f

        updateInMemorySessionState(status, currentWorkoutId, currentDefinitionId)
        updateGpsForPauseState(wasActive = true)
        updateNotification()
        val point = existingPointsFallback()
        updateState(point)

        val subscribers = liveSubscriptionRegistry.activeSubscribers(System.currentTimeMillis())
        if (subscribers.isNotEmpty()) {
            sendLiveMetrics(subscribers, point)
        }
        serviceScope.launch {
            publishLiveSessionState(point, isFinished = false)
            performSave(isFinal = false)
        }
    }

    private fun resumeWorkout() {
        if (status != WorkoutStatus.PAUSED) return
        val resumeNow = System.currentTimeMillis()
        lastResumeTimeMillis = resumeNow
        lastActiveCalorieTickMillis = resumeNow
        // Resetuj parametry ruchu PRZED przełączeniem statusu na ACTIVE (unika wyścigu z timerJob/Dispatchers.Default)
        lastLocation = null
        lastSensorStepCount = -1
        speedKmH = 0f
        altitudeManager.onPauseOrResume()
        logger?.onPauseOrResumeBoundary()
        status = WorkoutStatus.ACTIVE

        updateInMemorySessionState(status, currentWorkoutId, currentDefinitionId)
        updateGpsForPauseState(wasActive = false)
        updateNotification()
        val point = existingPointsFallback()
        updateState(point)

        val subscribers = liveSubscriptionRegistry.activeSubscribers(System.currentTimeMillis())
        if (subscribers.isNotEmpty()) {
            sendLiveMetrics(subscribers, point)
        }
        serviceScope.launch {
            publishLiveSessionState(point, isFinished = false)
            persistActiveSessionCheckpoint()
        }
    }

    private fun existingPointsFallback(): WorkoutPointEntity? = pointsList.lastOrNull()

    private fun stopWorkout() {
        if (status == WorkoutStatus.IDLE) return

        // Natychmiastowe zatrzymanie timerów
        timerJob?.cancel()
        autosaveJob?.cancel()
        
        if (status == WorkoutStatus.ACTIVE) {
            totalMillisBeforePause += (System.currentTimeMillis() - lastResumeTimeMillis)
        }
        totalSeconds = totalMillisBeforePause / 1000

        val finishedWorkoutId = currentWorkoutId
        val finishedAvgBpm = getAvgBpm()
        val finalPoint = _workoutState.value.lastPoint ?: existingPointsFallback()
        val subscribers = liveSubscriptionRegistry.activeSubscribers(System.currentTimeMillis())
        val myGeneration = sessionGeneration

        status = WorkoutStatus.IDLE
        isStartingOrResuming = false
        pendingStopRequested = false
        pendingPauseRequested = false
        updateInMemorySessionState(WorkoutStatus.IDLE, -1L, -1L, starting = false)
        unregisterSensors()
        applyGpsMode(WatchGpsMode.OFF)
        liveSubscriptionRegistry.clear()
        wakeLock?.let { if (it.isHeld) it.release() }
        
        // Priorytetowe usunięcie Ongoing Activity i powiadomienia
        val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(NOTIFICATION_ID)
        stopForeground(STOP_FOREGROUND_REMOVE)

        // Natychmiastowa emisja zakończenia do UI zegarka (niezależnie od źródła stopu)
        updateState(
            lastPoint = finalPoint,
            isFinished = true,
            finishedAvgBpm = finishedAvgBpm,
            sessionIdOverride = finishedWorkoutId
        )
        
        serviceScope.launch {
            // Wykonujemy ostatni zapis (Flush) z flagą isFinished = true
            performSave(isFinal = true)
            publishLiveSessionState(finalPoint, isFinished = true) // await zanim wywołamy stopSelf()
            if (subscribers.isNotEmpty()) {
                sendFinishedMetrics(subscribers, finalPoint)
            }
            dataLayerManager.syncAll() // Pełna synchronizacja po zakończeniu (teraz wyśle trening na telefon)
            
            withContext(Dispatchers.Main) {
                if (sessionGeneration == myGeneration && status == WorkoutStatus.IDLE && !isStartingOrResuming) {
                    stopSelf()
                }
            }
        }
    }

    private suspend fun performSave(isFinal: Boolean = false) {
        if (currentWorkoutId == -1L) return
        
        withContext(Dispatchers.IO) {
            // Zapisujemy zbuforowane punkty przed obliczeniem statystyk
            logger?.flushPoints()

            val points = workoutDao.getPointsForWorkout(currentWorkoutId)
            val durationHours = totalSeconds / 3600.0
            val distanceStepsMeters = (currentSteps * (healthData?.stepLength ?: 0).toDouble() / 100.0)
            
            val officialDistanceMeters = if (totalDistance > 0) totalDistance.toDouble() else distanceStepsMeters
            
            val resolvedElevationSource = when {
                hasHardwareBarometer -> ElevationSource.BAROMETER
                activeIsIndoor -> ElevationSource.NONE
                else -> ElevationSource.GPS
            }
            val sessionStats = WorkoutMath.calculateSessionStats(
                points = points,
                durationSeconds = totalSeconds,
                totalDistanceMeters = officialDistanceMeters,
                totalSteps = currentSteps,
                totalDistanceGpsMeters = totalDistance.toDouble(),
                baseType = activeBaseType,
                elevationSource = resolvedElevationSource,
                isIndoor = activeIsIndoor
            )
            
            val avgSpeedSteps = if (durationHours > 0) (distanceStepsMeters / 1000.0) / durationHours else 0.0
            val avgSpeedGps = if (durationHours > 0) (totalDistance / 1000.0) / durationHours else 0.0

            val workout = workoutDao.getWorkoutById(currentWorkoutId)
            val updatedWorkout = workout?.copy(
                durationFormatted = formatTime(totalSeconds),
                steps = if (isRecording(WorkoutSensor.STEPS)) currentSteps else null,
                distanceSteps = if (isRecording(WorkoutSensor.DISTANCE_STEPS)) distanceStepsMeters else null,
                distanceGps = if (isRecording(WorkoutSensor.DISTANCE_GPS)) totalDistance.toDouble() else null,
                avgSpeedSteps = if (isRecording(WorkoutSensor.SPEED_STEPS)) avgSpeedSteps else null,
                avgSpeedGps = if (isRecording(WorkoutSensor.SPEED_GPS)) avgSpeedGps else null,
                totalAscent = if (isRecording(WorkoutSensor.TOTAL_ASCENT)) (logger?.currentTotalAscent ?: sessionStats.totalAscent) else null,
                totalDescent = if (isRecording(WorkoutSensor.TOTAL_DESCENT)) (logger?.currentTotalDescent ?: sessionStats.totalDescent) else null,
                avgBpm = if (isRecording(WorkoutSensor.HEART_RATE)) sessionStats.avgHr.toDouble() else null,
                maxBpm = if (isRecording(WorkoutSensor.HEART_RATE)) sessionStats.maxHr else null,
                totalCalories = if (isRecording(WorkoutSensor.CALORIES_SUM)) totalCaloriesAcc else null,
                maxCalorieMin = if (isRecording(WorkoutSensor.CALORIES_PER_MINUTE)) logger?.getMaxCalorieMin() else null,
                durationSeconds = totalSeconds,
                avgPace = sessionStats.avgPace,
                maxSpeed = sessionStats.maxSpeed,
                maxAltitude = sessionStats.maxAltitude,
                minAltitude = sessionStats.minAltitude,
                avgStepLength = sessionStats.avgStepLength,
                avgCadence = sessionStats.avgCadence,
                maxCadence = sessionStats.maxCadence,
                maxPressure = if (isRecording(WorkoutSensor.PRESSURE)) sessionStats.maxPressure else null,
                minPressure = if (isRecording(WorkoutSensor.PRESSURE)) sessionStats.minPressure else null,
                bestPace1km = sessionStats.bestPace1km,
                isSynced = false,
                isFinished = isFinal // Ustawiamy flagę zakończenia
            )
            
            if (updatedWorkout != null) {
                workoutDao.updateWorkout(updatedWorkout)
                Log.d("WorkoutService", "Workout session $currentWorkoutId saved (isFinal=$isFinal)")
            }

            if (isFinal) {
                activeWorkoutSessionStore.clearSession()
            } else {
                persistActiveSessionCheckpoint()
            }
        }
    }

    private suspend fun persistActiveSessionCheckpoint() {
        if (currentWorkoutId <= 0L || status == WorkoutStatus.IDLE) return
        runCatching {
            activeWorkoutSessionStore.saveCheckpoint(
                workoutId = currentWorkoutId,
                definitionId = currentDefinitionId,
                activityName = sportDefinition?.name ?: fallbackActivityName,
                status = status,
                accumulatedDurationSeconds = totalSeconds,
                checkpointTimeMillis = System.currentTimeMillis()
            )
        }.onFailure { Log.w("WorkoutService", "Failed to persist active session checkpoint", it) }
    }

    private fun registerSensors() {
        // Selektywne włączanie sensorów sprzętowych wyłącznie dla zapisywanych metryk sportu (PERF-02)
        if (requiredHardware.heartRate) {
            sensorManager.getDefaultSensor(Sensor.TYPE_HEART_RATE)?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
            }
        }
        if (requiredHardware.stepCounter) {
            sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
            }
        }
        if (requiredHardware.pressure) {
            sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE)?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
            }
        }
    }

    private fun unregisterSensors() {
        sensorManager.unregisterListener(this)
    }

    private fun startTimer() {
        timerJob = serviceScope.launch {
            var lastNotificationUpdateMillis = 0L
            var lastLiveMetricsMillis = 0L
            while (isActive) {
                serveLiveBackfillRequests()
                if (status == WorkoutStatus.ACTIVE) {
                    delay(1000)
                    if (status != WorkoutStatus.ACTIVE) continue

                    val now = System.currentTimeMillis()
                    val deltaMillis = (now - lastActiveCalorieTickMillis).coerceIn(0L, 5_000L)
                    lastActiveCalorieTickMillis = now

                    val totalMillis = totalMillisBeforePause + (now - lastResumeTimeMillis)
                    totalSeconds = totalMillis / 1000

                    val calorieMinNow = healthData?.let { CalorieCalculator.calculateHRR(heartRate, it) } ?: 0.0
                    totalCaloriesAcc += (calorieMinNow / 60000.0) * deltaMillis
                    
                    val tracksGps = requiredHardware.gps && !requiredHardware.gpsOnlyForAltitudeCalibration
                    val lastPoint = logger?.logData(
                        durationSeconds = totalSeconds,
                        lat = if (tracksGps) lastLocation?.latitude else null,
                        lon = if (tracksGps) lastLocation?.longitude else null,
                        bpm = if (requiredHardware.heartRate) heartRate else null,
                        kroki = if (requiredHardware.stepCounter) currentSteps else null,
                        gpsDystans = if (tracksGps) totalDistance else null,
                        predkoscGps = if (tracksGps) speedKmH else null,
                        wysokosc = altitude,
                        calorieMin = calorieMinNow,
                        calorieSum = totalCaloriesAcc,
                        pressure = if (pressureValue > 0) pressureValue else null,
                        accuracy = if (tracksGps) lastLocation?.accuracy else null
                    )
                    
                    if (lastPoint != null) {
                        pointsList.add(lastPoint)
                        if (pointsList.size > 200) pointsList.removeAt(0)
                    }
                    
                    if (heartRate > maxBpm) maxBpm = heartRate.toInt()
                    if (speedKmH > maxSpeedGps) maxSpeedGps = speedKmH.toDouble()
                    lastPoint?.speedSteps?.let { if (it > maxSpeedSteps) maxSpeedSteps = it }

                    updateState(lastPoint)

                    if (now - lastNotificationUpdateMillis > 5000) {
                        updateNotification()
                        lastNotificationUpdateMillis = now
                    }
                    // Metryki na żywo (MessageClient) tylko gdy telefon ma otwarty ekran i ważną subskrypcję (B6)
                    if (now - lastLiveMetricsMillis >= LiveMetricsCodec.LIVE_METRICS_INTERVAL_MS) {
                        val subscribers = liveSubscriptionRegistry.activeSubscribers(now)
                        if (subscribers.isNotEmpty()) {
                            sendLiveMetrics(subscribers, lastPoint)
                        }
                        lastLiveMetricsMillis = now
                    }
                } else {
                    delay(500)
                }
            }
        }
    }

    /**
     * Stan sesji w DataClient (`/workout_data`) publikowany WYŁĄCZNIE przy przejściach stanu
     * START / PAUSE / RESUME / STOP — bez ciągłego 1 Hz (oszczędność baterii, B6).
     */
    private suspend fun publishLiveSessionState(lastPoint: WorkoutPointEntity?, isFinished: Boolean = false) {
        if (!wearFeatureFlagProvider.isLiveTrackingEnabled) return
        try {
            val dataClient = Wearable.getDataClient(this@WorkoutService)
            val request = PutDataMapRequest.create("/workout_data").apply {
                dataMap.putLong("timestamp", System.currentTimeMillis())
                dataMap.putLong("definitionId", currentDefinitionId)
                dataMap.putLong("startTime", startTimeMillis)
                dataMap.putString("duration", formatTime(totalSeconds))
                dataMap.putBoolean("isFinished", isFinished)
                dataMap.putString("status", if (isFinished) LiveMetricsCodec.STATUS_FINISHED else status.name)
                LiveMetricsCodec.buildMetricsMap(lastPoint).forEach { (key, value) ->
                    dataMap.putString(key, value)
                }
            }.asPutDataRequest().setUrgent()

            dataClient.putDataItem(request).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("WorkoutService", "Failed to publish live session state", e)
        }
    }

    private fun startAutosave() {
        autosaveJob = serviceScope.launch {
            while (isActive) {
                delay(AUTOSAVE_INTERVAL_MS) // Checkpoint co 15 sekund (ochrona B7)
                if (status == WorkoutStatus.ACTIVE) {
                    performSave(isFinal = false)
                }
            }
        }
    }

    private fun ensureLocationCallback(): LocationCallback {
        locationCallback?.let { return it }
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                if (status != WorkoutStatus.ACTIVE) return
                for (location in result.locations) {
                    lastLocation?.let { totalDistance += it.distanceTo(location) }
                    lastLocation = location
                    speedKmH = location.speed * 3.6f
                    
                    // Kalibracja wysokości barometru na podstawie stabilnych fixów GPS (lub fallback GPS bez barometru).
                    // W trybie halowym bez sprzętowego barometru nie zapisujemy zaszumionej wysokości GPS.
                    if (!activeIsIndoor || hasHardwareBarometer) {
                        val updatedAlt = altitudeManager.onGpsLocation(location)
                        if (!hasHardwareBarometer && updatedAlt != null) {
                            altitude = updatedAlt
                        }
                    }
                    if (requiredHardware.gpsOnlyForAltitudeCalibration && hasHardwareBarometer && !gpsAltitudeCalibrated && altitudeManager.isCalibrated()) {
                        // GPS włączony wyłącznie do kalibracji barometru — wyłączamy po stabilnej kalibracji
                        gpsAltitudeCalibrated = true
                        speedKmH = 0f
                        applyGpsMode(WatchGpsMode.OFF)
                        return
                    }
                }
            }
        }
        locationCallback = callback
        return callback
    }

    private fun applyGpsMode(mode: WatchGpsMode) {
        if (mode == gpsMode) return
        if (mode == WatchGpsMode.OFF) {
            gpsPauseShutdownJob?.cancel()
            gpsPauseShutdownJob = null
            locationCallback?.let { fusedLocationClient.removeLocationUpdates(it) }
            gpsMode = WatchGpsMode.OFF
            return
        }
        val request = buildLocationRequest(mode) ?: return
        try {
            // Ten sam callback — nowe żądanie zastępuje poprzednie (FusedLocationProviderClient)
            fusedLocationClient.requestLocationUpdates(request, ensureLocationCallback(), Looper.getMainLooper())
            gpsMode = mode
        } catch (e: SecurityException) {
            Log.e("WorkoutService", "No location permission", e)
        }
    }

    private fun updateGpsForPauseState(wasActive: Boolean) {
        val gpsStillNeeded = requiredHardware.gps &&
            !(requiredHardware.gpsOnlyForAltitudeCalibration && hasHardwareBarometer && (gpsAltitudeCalibrated || altitudeManager.isRelativeMode()))
        if (!gpsStillNeeded) return
        when (resolveGpsModeOnPauseToggle(wasActive = wasActive, nowPaused = status == WorkoutStatus.PAUSED)) {
            WatchGpsMode.PAUSED_KEEP_WARM -> {
                applyGpsMode(WatchGpsMode.PAUSED_KEEP_WARM)
                gpsPauseShutdownJob?.cancel()
                gpsPauseShutdownJob = serviceScope.launch {
                    delay(GPS_PAUSE_KEEP_WARM_MS)
                    withContext(Dispatchers.Main) {
                        if (status == WorkoutStatus.PAUSED) {
                            Log.d("WorkoutService", "Long pause — removing location updates to save battery")
                            applyGpsMode(WatchGpsMode.OFF)
                        }
                    }
                }
            }
            WatchGpsMode.ACTIVE_HIGH_ACCURACY -> {
                gpsPauseShutdownJob?.cancel()
                gpsPauseShutdownJob = null
                applyGpsMode(WatchGpsMode.ACTIVE_HIGH_ACCURACY)
            }
            WatchGpsMode.OFF -> Unit
        }
    }

    private suspend fun serveLiveBackfillRequests() {
        if (!wearFeatureFlagProvider.isLiveTrackingEnabled) return
        val nodes = liveSubscriptionRegistry.drainPendingBackfill(System.currentTimeMillis())
        if (nodes.isEmpty() || currentWorkoutId <= 0L) return
        try {
            val points = withContext(Dispatchers.IO) {
                logger?.flushPoints()
                workoutDao.getPointsForWorkout(currentWorkoutId)
            }
            val payload = LiveTraceBackfillPayload(
                startTime = startTimeMillis,
                currentElapsedSeconds = totalSeconds,
                points = LiveMetricsCodec.buildBackfillPoints(points)
            )
            val bytes = LiveMetricsCodec.encodeBackfill(payload)
            val metricsPayload = LiveMetricsCodec.buildMetricsBackfillPayload(
                startTime = startTimeMillis,
                currentElapsedSeconds = totalSeconds,
                points = points
            )
            val metricsBytes = if (metricsPayload.rows.isNotEmpty()) {
                LiveMetricsCodec.encodeMetricsBackfill(metricsPayload)
            } else {
                null
            }
            val messageClient = Wearable.getMessageClient(this@WorkoutService)
            val deliveredNodes = mutableListOf<String>()
            nodes.forEach { nodeId ->
                try {
                    messageClient.sendMessage(nodeId, LiveMetricsCodec.PATH_LIVE_TRACE_BACKFILL, bytes).await()
                    if (metricsBytes != null) {
                        messageClient.sendMessage(nodeId, LiveMetricsCodec.PATH_LIVE_METRICS_BACKFILL, metricsBytes).await()
                        Log.d(
                            "WorkoutService",
                            "Sent live metrics backfill to $nodeId (${metricsPayload.rows.size} rows, ${metricsBytes.size} B)"
                        )
                    }
                    deliveredNodes.add(nodeId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("WorkoutService", "Failed to send live backfill to $nodeId, will retry", e)
                    liveSubscriptionRegistry.requeueBackfillIfActive(nodeId, System.currentTimeMillis())
                }
            }
            // Natychmiastowa próbka metryk dla dostarczonych węzłów (również podczas pauzy)
            if (deliveredNodes.isNotEmpty()) {
                sendLiveMetrics(deliveredNodes, _workoutState.value.lastPoint ?: pointsList.lastOrNull())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("WorkoutService", "Failed to send live trace backfill", e)
        }
    }

    private fun sendLiveMetrics(nodeIds: List<String>, lastPoint: WorkoutPointEntity?) {
        if (!wearFeatureFlagProvider.isLiveTrackingEnabled || nodeIds.isEmpty()) return
        val payload = LiveMetricsPayload(
            timestamp = System.currentTimeMillis(),
            startTime = startTimeMillis,
            definitionId = currentDefinitionId,
            duration = formatTime(totalSeconds),
            status = status.name,
            metrics = LiveMetricsCodec.buildMetricsMap(lastPoint)
        )
        val bytes = LiveMetricsCodec.encodeMetrics(payload)
        serviceScope.launch {
            val messageClient = Wearable.getMessageClient(this@WorkoutService)
            nodeIds.forEach { nodeId ->
                try {
                    messageClient.sendMessage(nodeId, LiveMetricsCodec.PATH_LIVE_METRICS, bytes).await()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("WorkoutService", "Failed to send live metrics to $nodeId", e)
                    liveSubscriptionRegistry.unsubscribe(nodeId)
                }
            }
        }
    }

    private suspend fun sendFinishedMetrics(nodeIds: List<String>, lastPoint: WorkoutPointEntity?) {
        if (!wearFeatureFlagProvider.isLiveTrackingEnabled || nodeIds.isEmpty()) return
        val payload = LiveMetricsPayload(
            timestamp = System.currentTimeMillis(),
            startTime = startTimeMillis,
            definitionId = currentDefinitionId,
            duration = formatTime(totalSeconds),
            status = LiveMetricsCodec.STATUS_FINISHED,
            metrics = LiveMetricsCodec.buildMetricsMap(lastPoint)
        )
        val bytes = LiveMetricsCodec.encodeMetrics(payload)
        val messageClient = Wearable.getMessageClient(this@WorkoutService)
        nodeIds.forEach { nodeId ->
            try {
                messageClient.sendMessage(nodeId, LiveMetricsCodec.PATH_LIVE_METRICS, bytes).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("WorkoutService", "Failed to send FINISHED live metrics to $nodeId", e)
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (status != WorkoutStatus.ACTIVE) return
        event?.let {
            when (it.sensor.type) {
                Sensor.TYPE_HEART_RATE -> if (it.values.isNotEmpty()) heartRate = it.values[0]
                Sensor.TYPE_STEP_COUNTER -> if (it.values.isNotEmpty()) {
                    val sensorSteps = it.values[0].toInt()
                    val (addedDelta, nextBaseline) = computeStepDeltaOnActiveEvent(
                        status = status,
                        previousBaseline = lastSensorStepCount,
                        rawHardwareStepCounter = sensorSteps
                    )
                    currentSteps += addedDelta
                    lastSensorStepCount = nextBaseline
                }
                Sensor.TYPE_PRESSURE -> if (it.values.isNotEmpty()) {
                    pressureValue = it.values[0].toDouble()
                    // Używamy AltitudeManager do wyliczenia wysokości z offsetem GPS
                    altitude = altitudeManager.processPressure(it.values[0])
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun updateState(
        lastPoint: WorkoutPointEntity?,
        isFinished: Boolean = false,
        finishedAvgBpm: Int = 0,
        sessionIdOverride: Long = currentWorkoutId
    ) {
        val hours = totalSeconds / 3600.0
        val avgGps = if (hours > 0) (totalDistance / 1000.0) / hours else 0.0
        val distanceStepsMeters = (currentSteps * (healthData?.stepLength ?: 0).toDouble() / 100.0)
        val avgSteps = if (hours > 0) (distanceStepsMeters / 1000.0) / hours else 0.0

        _workoutState.value = WorkoutData(
            status = status,
            totalSeconds = totalSeconds,
            formattedTime = formatTime(totalSeconds),
            lastPoint = lastPoint,
            allPoints = pointsList.toList(),
            maxBpm = maxBpm,
            maxSpeedGps = maxSpeedGps,
            maxSpeedSteps = maxSpeedSteps,
            avgSpeedGps = avgGps,
            avgSpeedSteps = avgSteps,
            sessionId = sessionIdOverride,
            isFinished = isFinished,
            finishedAvgBpm = finishedAvgBpm
        )
    }

    private fun createNotificationBuilder(): NotificationCompat.Builder {
        val intent = Intent(this, com.example.sportapp.presentation.MainActivity::class.java).apply {
            putExtra("EXTRA_DEFINITION_ID", currentDefinitionId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getLocalizedActivityName(sportDefinition?.name ?: fallbackActivityName.ifBlank { activeTexts.GEN_ACTIVITY }, activeTexts))
            .setContentText("${activeTexts.SUMMARY_DURATION}: ${formatTime(totalSeconds)}")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
    }

    private fun createNotification(): Notification {
        return createNotificationBuilder().build()
    }

    private fun updateNotification() {
        val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(NOTIFICATION_ID, createNotification())
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel = NotificationChannel(CHANNEL_ID, "Workout Service Channel", NotificationManager.IMPORTANCE_LOW)
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(serviceChannel)
        }
    }

    private fun formatTime(seconds: Long): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    private fun abortForegroundStartupSafely() {
        runCatching {
            val notification = createNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    override fun onDestroy() {
        updateInMemorySessionState(WorkoutStatus.IDLE, -1L, -1L)
        applyGpsMode(WatchGpsMode.OFF)
        unregisterReceiver(batteryReceiver)
        serviceScope.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    enum class BatteryAction {
        NONE,
        CHECKPOINT_SAVE,
        CONTROLLED_STOP
    }

    companion object {
        const val CHANNEL_ID = "WorkoutServiceChannel"
        const val NOTIFICATION_ID = 1
        const val AUTOSAVE_INTERVAL_MS = 15_000L
        const val ACTION_START = "ACTION_START"
        const val ACTION_RESUME_RECOVERED = "ACTION_RESUME_RECOVERED"
        const val ACTION_PAUSE_RESUME = "ACTION_PAUSE_RESUME"
        const val ACTION_PAUSE = "ACTION_PAUSE"
        const val ACTION_RESUME = "ACTION_RESUME"
        const val ACTION_STOP = "ACTION_STOP"
        const val ACTION_PUBLISH_STATE = "ACTION_PUBLISH_STATE"
        const val EXTRA_ACTIVITY_NAME = "EXTRA_ACTIVITY_NAME"
        const val EXTRA_DEFINITION_ID = "EXTRA_DEFINITION_ID"
        const val EXTRA_RECOVERED_WORKOUT_ID = "EXTRA_RECOVERED_WORKOUT_ID"
        const val EXTRA_HEALTH_DATA_JSON = "EXTRA_HEALTH_DATA_JSON"
        const val GPS_ACTIVE_INTERVAL_MS = 3_000L
        const val GPS_PAUSE_KEEP_WARM_INTERVAL_MS = 15_000L
        const val GPS_PAUSE_KEEP_WARM_MS = 180_000L

        internal fun resolveGpsModeOnPauseToggle(wasActive: Boolean, nowPaused: Boolean): WatchGpsMode {
            return when {
                wasActive && nowPaused -> WatchGpsMode.PAUSED_KEEP_WARM
                !wasActive && !nowPaused -> WatchGpsMode.ACTIVE_HIGH_ACCURACY
                else -> WatchGpsMode.OFF
            }
        }

        internal fun buildLocationRequest(mode: WatchGpsMode): LocationRequest? {
            return when (mode) {
                WatchGpsMode.ACTIVE_HIGH_ACCURACY -> LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, GPS_ACTIVE_INTERVAL_MS)
                    .setMinUpdateDistanceMeters(2f)
                    .build()
                WatchGpsMode.PAUSED_KEEP_WARM -> LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, GPS_PAUSE_KEEP_WARM_INTERVAL_MS)
                    .build()
                WatchGpsMode.OFF -> null
            }
        }

        @Volatile
        private var inMemoryStatus: WorkoutStatus = WorkoutStatus.IDLE

        @Volatile
        private var inMemoryWorkoutId: Long = -1L

        @Volatile
        private var inMemoryDefinitionId: Long = -1L

        @Volatile
        private var inMemoryStarting: Boolean = false

        private fun updateInMemorySessionState(
            status: WorkoutStatus,
            workoutId: Long,
            definitionId: Long,
            starting: Boolean = false
        ) {
            inMemoryStatus = status
            inMemoryWorkoutId = workoutId
            inMemoryDefinitionId = definitionId
            inMemoryStarting = starting
        }

        fun isSessionInMemory(): Boolean = inMemoryStatus != WorkoutStatus.IDLE && inMemoryWorkoutId > 0L

        fun isSessionInMemoryOrStarting(): Boolean = isSessionInMemory() || inMemoryStarting

        fun currentInMemoryDefinitionId(): Long = inMemoryDefinitionId

        internal fun resolveBatteryAction(batteryPct: Int, isCharging: Boolean): BatteryAction {
            if (isCharging || batteryPct <= 0) return BatteryAction.NONE
            return when {
                batteryPct <= 3 -> BatteryAction.CONTROLLED_STOP
                batteryPct <= 5 -> BatteryAction.CHECKPOINT_SAVE
                else -> BatteryAction.NONE
            }
        }

        internal fun computeStepDeltaOnActiveEvent(
            status: WorkoutStatus,
            previousBaseline: Int,
            rawHardwareStepCounter: Int
        ): Pair<Int, Int> {
            if (status != WorkoutStatus.ACTIVE) {
                return 0 to previousBaseline
            }
            if (previousBaseline == -1) {
                return 0 to rawHardwareStepCounter
            }
            val delta = (rawHardwareStepCounter - previousBaseline).coerceAtLeast(0)
            return delta to rawHardwareStepCounter
        }
    }
}

internal class WorkoutPauseSessionTracker(startTimeMillis: Long) {
    var status: WorkoutStatus = WorkoutStatus.ACTIVE
        private set
    var totalMillisBeforePause: Long = 0L
        private set
    var lastResumeTimeMillis: Long = startTimeMillis
        private set
    var lastActiveCalorieTickMillis: Long = startTimeMillis
        private set
    var currentSteps: Int = 0
        private set
    private var lastSensorStepCount: Int = -1
    var totalDistanceMeters: Float = 0f
        private set
    private var lastLocation: Location? = null
    var speedKmH: Float = 0f
        private set
    var totalCaloriesKcal: Double = 0.0
        private set

    fun pause(nowMillis: Long) {
        if (status != WorkoutStatus.ACTIVE) return
        status = WorkoutStatus.PAUSED
        totalMillisBeforePause += (nowMillis - lastResumeTimeMillis).coerceAtLeast(0L)
        speedKmH = 0f
    }

    fun resume(nowMillis: Long) {
        if (status != WorkoutStatus.PAUSED) return
        status = WorkoutStatus.ACTIVE
        lastResumeTimeMillis = nowMillis
        lastActiveCalorieTickMillis = nowMillis
        lastLocation = null
        lastSensorStepCount = -1
        speedKmH = 0f
    }

    fun elapsedSeconds(nowMillis: Long): Long {
        val activeSegment = if (status == WorkoutStatus.ACTIVE) {
            (nowMillis - lastResumeTimeMillis).coerceAtLeast(0L)
        } else {
            0L
        }
        return (totalMillisBeforePause + activeSegment) / 1000L
    }

    fun onStepCounterEvent(rawHardwareStepCounter: Int) {
        if (status != WorkoutStatus.ACTIVE) return
        val (added, nextBaseline) = WorkoutService.computeStepDeltaOnActiveEvent(
            status = status,
            previousBaseline = lastSensorStepCount,
            rawHardwareStepCounter = rawHardwareStepCounter
        )
        currentSteps += added
        lastSensorStepCount = nextBaseline
    }

    fun onLocationUpdate(location: Location) {
        if (status != WorkoutStatus.ACTIVE) return
        lastLocation?.let { prev ->
            totalDistanceMeters += prev.distanceTo(location)
        }
        lastLocation = location
        speedKmH = location.speed * 3.6f
    }

    fun onTimerTick(nowMillis: Long, heartRate: Float, healthData: HealthData): Long {
        if (status != WorkoutStatus.ACTIVE) return elapsedSeconds(nowMillis)
        val deltaMillis = (nowMillis - lastActiveCalorieTickMillis).coerceIn(0L, 5_000L)
        lastActiveCalorieTickMillis = nowMillis
        val calPerMin = CalorieCalculator.calculateHRR(heartRate, healthData)
        totalCaloriesKcal += (calPerMin / 60_000.0) * deltaMillis
        return elapsedSeconds(nowMillis)
    }
}
