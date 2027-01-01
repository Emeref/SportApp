package com.example.sportapp.presentation.livetracking

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sportapp.AppConstants
import com.example.sportapp.data.IWorkoutRepository
import com.example.sportapp.data.WearNodeResolver
import com.example.sportapp.data.db.LiveLocationDao
import com.example.sportapp.data.db.LiveLocationPoint
import com.example.sportapp.data.db.LiveMetricSampleDao
import com.example.sportapp.data.db.LiveMetricSampleEntity
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.presentation.phoneworkout.LiveSessionSource
import com.example.sportapp.presentation.phoneworkout.PhoneHardwarePlan
import com.example.sportapp.presentation.phoneworkout.PhoneWorkoutSessionController
import com.example.sportapp.presentation.phoneworkout.PhoneWorkoutStatus
import com.example.sportapp.presentation.settings.AppMapType
import com.example.sportapp.presentation.settings.MobileSettingsManager
import com.example.sportapp.presentation.settings.MobileSettingsState
import com.example.sportapp.presentation.stats.ActivityDetailSettingsManager
import com.example.sportapp.presentation.stats.HeartRateMath
import com.google.android.gms.wearable.*
import com.patrykandpatrick.vico.core.entry.ChartEntryModelProducer
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import javax.inject.Inject
import kotlin.math.*
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LiveTrackingViewModel(
    private val context: Context,
    private val liveLocationDao: LiveLocationDao,
    private val repository: IWorkoutRepository,
    private val mobileSettingsManager: MobileSettingsManager,
    private val liveMetricSampleDao: LiveMetricSampleDao? = null,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
    private val activityDetailSettingsManager: ActivityDetailSettingsManager = ActivityDetailSettingsManager(context),
    private val computationDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val phoneWorkoutSessionController: PhoneWorkoutSessionController? = null
) : ViewModel(), DataClient.OnDataChangedListener, MessageClient.OnMessageReceivedListener {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        liveLocationDao: LiveLocationDao,
        liveMetricSampleDao: LiveMetricSampleDao,
        repository: IWorkoutRepository,
        mobileSettingsManager: MobileSettingsManager,
        savedStateHandle: SavedStateHandle,
        phoneWorkoutSessionController: PhoneWorkoutSessionController
    ) : this(
        context = context,
        liveLocationDao = liveLocationDao,
        repository = repository,
        mobileSettingsManager = mobileSettingsManager,
        liveMetricSampleDao = liveMetricSampleDao,
        savedStateHandle = savedStateHandle,
        activityDetailSettingsManager = ActivityDetailSettingsManager(context),
        computationDispatcher = Dispatchers.Default,
        ioDispatcher = Dispatchers.IO,
        clock = { System.currentTimeMillis() },
        phoneWorkoutSessionController = phoneWorkoutSessionController
    )

    private val dataClient by lazy { Wearable.getDataClient(context) }
    private val messageClient by lazy { Wearable.getMessageClient(context) }
    private var liveSubscriptionJob: Job? = null
    @Volatile private var subscribedNodeIds: List<String> = emptyList()
    @Volatile private var isScreenVisible = false

    private val _currentLocation = MutableStateFlow<Location?>(null)
    val currentLocation = _currentLocation.asStateFlow()

    private val _routePoints = liveLocationDao.getAllPoints().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList<LiveLocationPoint>()
    )
    val routePoints = _routePoints

    private val _sensorData = MutableStateFlow<Map<String, String>>(emptyMap())
    val sensorData = _sensorData.asStateFlow()

    private val _activeDefinition = MutableStateFlow<WorkoutDefinition?>(null)
    val activeDefinition = _activeDefinition.asStateFlow()

    private val _isFinished = MutableStateFlow(false)
    val isFinished = _isFinished.asStateFlow()
    
    private val _isPaused = MutableStateFlow(false)
    val isPaused = _isPaused.asStateFlow()

    private val _sessionSource = MutableStateFlow(
        if (phoneWorkoutSessionController?.isSessionActive == true) LiveSessionSource.PHONE else LiveSessionSource.WATCH
    )
    val sessionSource: StateFlow<LiveSessionSource> = _sessionSource.asStateFlow()

    private val _phoneHardwarePlan = MutableStateFlow<PhoneHardwarePlan?>(
        phoneWorkoutSessionController?.state?.value?.hardwarePlan
    )
    val phoneHardwarePlan: StateFlow<PhoneHardwarePlan?> = _phoneHardwarePlan.asStateFlow()

    val completedPhoneWorkoutId: StateFlow<Long?> =
        phoneWorkoutSessionController?.completedWorkoutId ?: MutableStateFlow<Long?>(null).asStateFlow()

    private val _remoteControlError = MutableSharedFlow<String>()
    val remoteControlError = _remoteControlError.asSharedFlow()

    private val _mapRotation = MutableStateFlow(0f)
    val mapRotation = _mapRotation.asStateFlow()

    private val _isLocked = MutableStateFlow(false)
    val isLocked = _isLocked.asStateFlow()

    private val _autoCenter = MutableStateFlow(true)
    val autoCenter = _autoCenter.asStateFlow()

    private val _isNorthOriented = MutableStateFlow(true)
    val isNorthOriented = _isNorthOriented.asStateFlow()

    private val _zoomLevel = MutableStateFlow(17f)
    val zoomLevel = _zoomLevel.asStateFlow()

    private val _selectedTab = MutableStateFlow(
        LiveTrackingTab.fromPageIndex(savedStateHandle.get<Int>(KEY_SELECTED_TAB) ?: 0)
    )
    val selectedTab = _selectedTab.asStateFlow()

    private val _keepScreenOn = MutableStateFlow(
        savedStateHandle.get<Boolean>(KEY_KEEP_SCREEN_ON) ?: true
    )
    val keepScreenOn: StateFlow<Boolean> = _keepScreenOn.asStateFlow()

    private val _isAmbientMode = MutableStateFlow(
        savedStateHandle.get<Boolean>(KEY_AMBIENT_MODE) ?: false
    )
    val isAmbientMode: StateFlow<Boolean> = _isAmbientMode.asStateFlow()

    private val _showAllLiveCharts = MutableStateFlow(false)
    val showAllLiveCharts = _showAllLiveCharts.asStateFlow()

    private val _lastSampleReceivedAtMillis = MutableStateFlow(0L)
    private val _isSignalStale = MutableStateFlow(false)
    private val _backfillGapThresholdSeconds = MutableStateFlow(LiveChartSeriesBuilder.TIME_GAP_THRESHOLD_SECONDS)
    private val _fallbackSamples = MutableStateFlow<List<LiveMetricSampleEntity>>(emptyList())

    private val _liveChartsUiState = MutableStateFlow(LiveChartsUiState())
    val liveChartsUiState = _liveChartsUiState.asStateFlow()

    val liveChartProducers: Map<String, ChartEntryModelProducer> = LiveChartCatalog.ALL_SPECS
        .filter { it.priority != LiveChartPriority.UNSUPPORTED }
        .associate { it.id to ChartEntryModelProducer() }

    internal var chartProducerUpdatesCount: Int = 0
        private set

    private var lastBearing = 0f
    private val _sessionStartTime = MutableStateFlow(0L)
    
    private val _currentDurationSeconds = MutableStateFlow(0L)
    val formattedDuration = _currentDurationSeconds.map { formatSeconds(it) }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = "00:00"
    )

    val mobileSettings: StateFlow<MobileSettingsState> = mobileSettingsManager.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = MobileSettingsState()
        )
    
    private val viewModelCreatedAt = System.currentTimeMillis()

    init {
        dataClient.addListener(this)
        messageClient.addListener(this)

        // Obsługa sesji rejestrowanej bezpośrednio na telefonie (PhoneWorkoutService)
        phoneWorkoutSessionController?.let { controller ->
            viewModelScope.launch {
                controller.state.collect { phoneState ->
                    if (phoneState.status == PhoneWorkoutStatus.ACTIVE ||
                        phoneState.status == PhoneWorkoutStatus.PAUSED ||
                        phoneState.status == PhoneWorkoutStatus.FINISHED
                    ) {
                        if (_sessionSource.value != LiveSessionSource.PHONE) {
                            _sessionSource.value = LiveSessionSource.PHONE
                            stopLiveSubscription()
                            stopTrackingService()
                        }
                        phoneState.definition?.let { _activeDefinition.value = it }
                        _sensorData.value = phoneState.liveMetrics
                        _isPaused.value = (phoneState.status == PhoneWorkoutStatus.PAUSED)
                        _isFinished.value = (phoneState.status == PhoneWorkoutStatus.FINISHED)
                        _currentDurationSeconds.value = phoneState.durationSeconds
                        _phoneHardwarePlan.value = phoneState.hardwarePlan
                        _isSignalStale.value = false
                        if (phoneState.sessionStartTime > 0L && _sessionStartTime.value != phoneState.sessionStartTime) {
                            _sessionStartTime.value = phoneState.sessionStartTime
                        }
                    } else if (_sessionSource.value == LiveSessionSource.PHONE) {
                        _sessionSource.value = LiveSessionSource.WATCH
                        _phoneHardwarePlan.value = null
                    }
                }
            }
        }

        // Usuwanie starych punktów przy wejściu/startie aktywności (wyłącznie w trybie zegarka —
        // w trybie telefonu cyklem tabel live zarządza PhoneWorkoutService)
        viewModelScope.launch {
            _sessionStartTime.collect { startTime ->
                if (startTime != 0L && _sessionSource.value != LiveSessionSource.PHONE) {
                    Log.d("LiveTrackingVM", "Clearing live location points older than $startTime")
                    liveLocationDao.deletePointsBefore(startTime)
                    withContext(ioDispatcher) {
                        liveMetricSampleDao?.deleteOtherSessions(startTime)
                    }
                    _fallbackSamples.update { list -> list.filter { it.sessionStartTime == startTime } }
                }
            }
        }
        
        // Pętla timera lokalnego (tylko w trybie zegarka; w trybie telefonu 1 Hz steruje PhoneWorkoutService)
        viewModelScope.launch {
            while (true) {
                delay(1000)
                if (_sessionSource.value == LiveSessionSource.PHONE) continue
                if (!_isFinished.value && !_isPaused.value && _sessionStartTime.value != 0L) {
                    _currentDurationSeconds.value++
                    val lastAt = _lastSampleReceivedAtMillis.value
                    _isSignalStale.value = isScreenVisible && lastAt > 0L && (clock() - lastAt) > STALE_SIGNAL_THRESHOLD_MS
                } else if (_isPaused.value || _isFinished.value) {
                    _isSignalStale.value = false
                }
            }
        }

        // Gate widoczności Vico: aktualizujemy serie i ChartEntryModelProducer WYŁĄCZNIE na zakładce CHARTS
        val sessionSamplesFlow: Flow<List<LiveMetricSampleEntity>> = _sessionStartTime.flatMapLatest { startTime ->
            when {
                startTime <= 0L -> flowOf(emptyList())
                liveMetricSampleDao != null -> liveMetricSampleDao.observeSessionSamples(startTime)
                else -> _fallbackSamples.map { list -> list.filter { it.sessionStartTime == startTime } }
            }
        }
        val detailChartsFlow = _activeDefinition.flatMapLatest { def ->
            if (def != null) {
                activityDetailSettingsManager.getSettingsFlow(def.name).map { it.visibleCharts }
            } else {
                flowOf(emptyList())
            }
        }
        viewModelScope.launch {
            combine(
                combine(_sessionStartTime, sessionSamplesFlow, _activeDefinition, detailChartsFlow, _sessionSource) { startTime, samples, def, detailCharts, source ->
                    LiveChartDataInputs(startTime, samples, def, detailCharts, source)
                },
                combine(
                    _showAllLiveCharts,
                    mobileSettings,
                    _isSignalStale,
                    _selectedTab,
                    _backfillGapThresholdSeconds
                ) { showAll, settings, isStale, tab, gapThreshold ->
                    LiveChartInputs(showAll, settings, isStale, tab, gapThreshold)
                },
                _isAmbientMode
            ) { data, inputs, isAmbient ->
                LiveChartPipelineInput(
                    sessionStartTime = data.sessionStartTime,
                    samples = data.samples,
                    definition = data.definition,
                    detailCharts = data.detailCharts,
                    sessionSource = data.sessionSource,
                    showAll = inputs.showAll,
                    settings = inputs.settings,
                    isStale = inputs.isStale,
                    tab = inputs.tab,
                    gapThresholdSeconds = inputs.gapThresholdSeconds,
                    isAmbientMode = isAmbient
                )
            }
                .collectLatest { input ->
                    if (input.tab != LiveTrackingTab.CHARTS || input.isAmbientMode) {
                        _liveChartsUiState.update { prev ->
                            prev.copy(
                                cards = if (input.samples.isEmpty()) emptyList() else prev.cards,
                                totalSampleCount = input.samples.size,
                                showAllCharts = input.showAll,
                                hasTimeGaps = if (input.samples.isEmpty()) false else prev.hasTimeGaps,
                                isSignalStale = input.isStale
                            )
                        }
                        return@collectLatest
                    }

                    val excludeSensors = if (input.sessionSource == LiveSessionSource.PHONE) {
                        setOf(WorkoutSensor.HEART_RATE.id)
                    } else {
                        emptySet()
                    }
                    val resolution = withContext(computationDispatcher) {
                        val chartRes = LiveChartCatalog.resolveVisibleCharts(
                            definition = input.definition,
                            detailChartSettings = input.detailCharts,
                            showAll = input.showAll,
                            excludeSensorIds = excludeSensors
                        )
                        val zoneBands = HeartRateMath.buildStaticZoneBands(input.settings.healthData.maxHR)
                        val hasGaps = LiveChartSeriesBuilder.hasTimeGaps(input.samples, input.gapThresholdSeconds)
                        val builtList = chartRes.visibleSpecs.map { spec ->
                            LiveChartSeriesBuilder.buildSeries(input.samples, spec)
                        }
                        Triple(chartRes, zoneBands, Pair(hasGaps, builtList))
                    }

                    if (_selectedTab.value != LiveTrackingTab.CHARTS || _sessionStartTime.value != input.sessionStartTime) {
                        return@collectLatest
                    }

                    val chartRes = resolution.first
                    val zoneBands = resolution.second
                    val (hasGaps, builtList) = resolution.third
                    val maxHr = input.settings.healthData.maxHR

                    val cards = builtList.map { built ->
                        liveChartProducers[built.spec.id]?.setEntries(built.entries)
                        chartProducerUpdatesCount++
                        val hrZone = if (built.spec.id == LiveChartCatalog.CHART_ID_BPM && built.latestValue != null) {
                            HeartRateMath.resolveZoneForBpm(built.latestValue.toInt(), maxHr)
                        } else {
                            null
                        }
                        LiveChartCardUiModel(
                            spec = built.spec,
                            sampleState = built.sampleState,
                            latestValue = built.latestValue,
                            minValue = built.minValue,
                            maxValue = built.maxValue,
                            minBucket = built.minBucket,
                            maxBucket = built.maxBucket,
                            pointCount = built.entries.size,
                            currentHrZone = hrZone,
                            xStep = built.xStep
                        )
                    }

                    _liveChartsUiState.value = LiveChartsUiState(
                        cards = cards,
                        totalSampleCount = input.samples.size,
                        hiddenOptionalCount = chartRes.hiddenOptionalCount,
                        showAllCharts = input.showAll,
                        hasTimeGaps = hasGaps,
                        isSignalStale = input.isStale,
                        hasEnabledCharts = chartRes.visibleSpecs.isNotEmpty() || chartRes.hiddenOptionalCount > 0,
                        hrZoneBands = zoneBands
                    )
                }
        }
        
        // Obserwuj bazę danych ORAZ sessionStartTime w poszukiwaniu zakończenia AKTUALNEJ aktywności (tryb zegarka)
        viewModelScope.launch {
            combine(_sessionStartTime, repository.getAllWorkouts()) { startTime, workouts ->
                if (startTime != 0L && _sessionSource.value != LiveSessionSource.PHONE) {
                    workouts.find { it.startTime == startTime }
                } else null
            }.collect { currentWorkout ->
                if (currentWorkout?.isFinished == true && !_isFinished.value && _sessionSource.value != LiveSessionSource.PHONE) {
                    Log.d("LiveTrackingVM", "Detected current workout finished in DB, stopping service")
                    markSessionFinished()
                }
            }
        }

        // Sprawdzamy stan początkowy (wybieramy najświeższy DataItem /workout_data) — pomijane gdy trwa sesja z telefonu
        viewModelScope.launch {
            if (_sessionSource.value == LiveSessionSource.PHONE) return@launch
            try {
                val dataItemBuffer = dataClient.dataItems.await()
                try {
                    val latestDataMap = dataItemBuffer
                        .filter { it.uri.path == LiveSessionProtocol.PATH_WORKOUT_DATA }
                        .map { DataMapItem.fromDataItem(it).dataMap }
                        .maxByOrNull { it.getLong("timestamp", 0L) }
                    if (latestDataMap != null) {
                        val timestamp = latestDataMap.getLong("timestamp", 0L)
                        // Stan sesji jest publikowany tylko przy przejściach (START/PAUSE/RESUME/STOP)
                        if (LiveSessionProtocol.isFreshSessionState(timestamp)) {
                            processDataMap(latestDataMap)
                        }
                    }
                } finally {
                    dataItemBuffer.release()
                }
            } catch (e: Exception) {
                Log.e("LiveTrackingViewModel", "Error fetching initial state", e)
            }
        }

        // Aktualizuj currentLocation na podstawie punktów z bazy (dla orientacji mapy)
        viewModelScope.launch {
            _routePoints.collect { points ->
                if (points.isNotEmpty()) {
                    val lastPoint = points.last()
                    val location = Location("DB").apply {
                        latitude = lastPoint.latitude
                        longitude = lastPoint.longitude
                        time = lastPoint.timestamp
                        lastPoint.bearing?.let { bearing = it }
                        lastPoint.altitude?.let { altitude = it }
                        lastPoint.accuracy?.let { accuracy = it }
                    }
                    _currentLocation.value = location
                    if (!_isNorthOriented.value) {
                        updateRotation(location)
                    }
                }
            }
        }
    }

    private fun startTrackingService(sessionStartTime: Long = _sessionStartTime.value) {
        if (!hasLocationPermission(context)) {
            Log.w("LiveTrackingVM", "Skipping LiveTrackingService start: location permission not granted")
            return
        }
        val intent = Intent(context, LiveTrackingService::class.java).apply {
            action = LiveTrackingService.ACTION_START
            if (sessionStartTime > 0L) {
                putExtra(LiveTrackingService.EXTRA_SESSION_START_TIME, sessionStartTime)
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    private fun pauseTrackingService() {
        if (!LiveTrackingService.isServiceRunning()) return
        runCatching {
            context.startService(Intent(context, LiveTrackingService::class.java).apply {
                action = LiveTrackingService.ACTION_PAUSE
            })
        }.onFailure { Log.w("LiveTrackingVM", "Failed to pause LiveTrackingService", it) }
    }

    private fun resumeTrackingService() {
        if (LiveTrackingService.isServiceRunning()) {
            runCatching {
                context.startService(Intent(context, LiveTrackingService::class.java).apply {
                    action = LiveTrackingService.ACTION_RESUME
                })
            }.onFailure { Log.w("LiveTrackingVM", "Failed to resume LiveTrackingService", it) }
        } else {
            startTrackingService(_sessionStartTime.value)
        }
    }

    private fun stopTrackingService() {
        context.stopService(Intent(context, LiveTrackingService::class.java))
    }

    fun setActiveDefinition(definitionId: Long) {
        viewModelScope.launch {
            val loaded = repository.getDefinitionById(definitionId)
            _activeDefinition.value = loaded
            if (loaded != null && !definitionRequiresPhoneGps(loaded)) {
                stopTrackingService()
            } else if (loaded != null && definitionRequiresPhoneGps(loaded) && _sessionStartTime.value > 0L && !_isFinished.value && !_isPaused.value) {
                startTrackingService(_sessionStartTime.value)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        dataClient.removeListener(this)
        messageClient.removeListener(this)
        stopLiveSubscription()
        // NIE zatrzymujemy serwisu tutaj, bo chcemy śledzić dalej po wyjściu z ekranu
    }

    /**
     * Subskrypcja metryk na żywo tylko gdy ekran jest widoczny (ON_START/ON_STOP) — zegarek wysyła
     * `/live_metrics` wyłącznie do subskrybentów, więc przy zgaszonym ekranie telefonu BT śpi (B6).
     */
    fun setScreenVisible(visible: Boolean) {
        isScreenVisible = visible
        if (_sessionSource.value == LiveSessionSource.PHONE) {
            stopLiveSubscription()
            return
        }
        if (visible) {
            if (_isFinished.value) return
            if (liveSubscriptionJob?.isActive == true) return
            liveSubscriptionJob = viewModelScope.launch {
                var requestBackfill = true
                while (isActive && !_isFinished.value) {
                    sendSubscribe(requestBackfill || _isSignalStale.value)
                    requestBackfill = false
                    delay(LiveSessionProtocol.SUBSCRIPTION_RENEW_INTERVAL_MS)
                }
            }
        } else {
            stopLiveSubscription()
        }
    }

    private fun stopLiveSubscription() {
        if (liveSubscriptionJob == null && subscribedNodeIds.isEmpty()) return
        liveSubscriptionJob?.cancel()
        liveSubscriptionJob = null
        sendUnsubscribe()
    }

    private fun markSessionFinished() {
        val wasFinished = _isFinished.value
        _isFinished.value = true
        _isPaused.value = false
        _isSignalStale.value = false
        if (!wasFinished) {
            stopTrackingService()
        }
        stopLiveSubscription()
    }

    fun setSelectedTab(tab: LiveTrackingTab) {
        _selectedTab.value = tab
        savedStateHandle[KEY_SELECTED_TAB] = tab.pageIndex
    }

    fun setKeepScreenOn(enabled: Boolean) {
        _keepScreenOn.value = enabled
        savedStateHandle[KEY_KEEP_SCREEN_ON] = enabled
    }

    fun setAmbientMode(enabled: Boolean) {
        _isAmbientMode.value = enabled
        savedStateHandle[KEY_AMBIENT_MODE] = enabled
    }

    fun toggleLiveChartsTab() {
        val next = if (_selectedTab.value == LiveTrackingTab.TRACKING) {
            LiveTrackingTab.CHARTS
        } else {
            LiveTrackingTab.TRACKING
        }
        setSelectedTab(next)
    }

    fun setShowAllLiveCharts(showAll: Boolean) {
        _showAllLiveCharts.value = showAll
    }

    private fun resetChartProducers() {
        liveChartProducers.values.forEach { it.setEntries(emptyList<com.patrykandpatrick.vico.core.entry.FloatEntry>()) }
    }

    private fun persistLiveMetricsSample(
        sessionStart: Long,
        metrics: Map<String, String>,
        duration: String?,
        status: String?
    ) {
        if (sessionStart <= 0L || metrics.isEmpty() || status == "PAUSED") return
        val elapsedSeconds = duration
            ?.takeIf { it.isNotBlank() && it.contains(':') }
            ?.let { LiveSessionProtocol.parseDurationToSeconds(it) }
            ?: _currentDurationSeconds.value
        val now = clock()
        val parsed = LiveMetricParser.parseMetrics(
            metrics = metrics,
            elapsedSeconds = elapsedSeconds,
            recordedAtMillis = now
        )
        if (!parsed.hasAnyMetric()) return
        _lastSampleReceivedAtMillis.value = now
        _isSignalStale.value = false
        val entity = parsed.toEntity(sessionStart)
        if (liveMetricSampleDao != null) {
            viewModelScope.launch(ioDispatcher) {
                try {
                    liveMetricSampleDao.upsert(entity)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("LiveTrackingVM", "Failed to persist live metric sample", e)
                }
            }
        } else {
            _fallbackSamples.update { current ->
                val filtered = current.filterNot {
                    it.sessionStartTime == entity.sessionStartTime && it.elapsedBucket == entity.elapsedBucket
                }
                (filtered + entity).sortedBy { it.elapsedBucket }
            }
        }
    }

    private suspend fun sendSubscribe(requestBackfill: Boolean) {
        try {
            val nodes = WearNodeResolver.resolveReachableWatchNodes(context).map { it.id }
            subscribedNodeIds = nodes
            val payload = (if (requestBackfill) "1" else "0").toByteArray(Charsets.UTF_8)
            nodes.forEach { nodeId ->
                messageClient.sendMessage(nodeId, LiveSessionProtocol.PATH_SUBSCRIBE_LIVE, payload).await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("LiveTrackingVM", "Failed to subscribe for live metrics", e)
        }
    }

    private fun sendUnsubscribe() {
        val nodes = subscribedNodeIds
        subscribedNodeIds = emptyList()
        // Fire-and-forget (Task GMS) — działa również po anulowaniu viewModelScope w onCleared()
        nodes.forEach { nodeId ->
            runCatching { messageClient.sendMessage(nodeId, LiveSessionProtocol.PATH_UNSUBSCRIBE_LIVE, null) }
        }
    }

    fun togglePauseOnWatch() {
        if (_sessionSource.value == LiveSessionSource.PHONE) {
            if (_isPaused.value) {
                phoneWorkoutSessionController?.resumeWorkout()
            } else {
                phoneWorkoutSessionController?.pauseWorkout()
            }
            return
        }
        val command = resolvePauseControlPayload(_isPaused.value)
        sendRemoteControl(
            path = LiveSessionProtocol.PATH_PAUSE_RESUME_ACTIVITY,
            payload = command.toByteArray(Charsets.UTF_8)
        )
    }

    fun stopOnWatch() {
        if (_sessionSource.value == LiveSessionSource.PHONE) {
            phoneWorkoutSessionController?.stopWorkout()
            return
        }
        sendRemoteControl(LiveSessionProtocol.PATH_STOP_ACTIVITY)
    }

    fun consumeCompletedPhoneWorkout() {
        phoneWorkoutSessionController?.clearCompletedWorkoutId()
        clearLiveTrackingData()
    }

    fun refreshPhonePermissions() {
        if (_sessionSource.value == LiveSessionSource.PHONE) {
            phoneWorkoutSessionController?.refreshPermissions()
        }
    }

    private fun sendRemoteControl(path: String, payload: ByteArray? = null) {
        viewModelScope.launch {
            try {
                val nodes = WearNodeResolver.resolveReachableWatchNodes(context)
                if (nodes.isEmpty()) {
                    _remoteControlError.emit(REMOTE_ERROR_NO_WATCH)
                    return@launch
                }
                nodes.forEach { node -> messageClient.sendMessage(node.id, path, payload).await() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("LiveTrackingVM", "Failed to send remote control $path", e)
                _remoteControlError.emit(REMOTE_ERROR_NO_WATCH)
            }
        }
    }

    override fun onMessageReceived(event: MessageEvent) {
        if (_sessionSource.value == LiveSessionSource.PHONE) return
        when (event.path) {
            LiveSessionProtocol.PATH_LIVE_METRICS -> {
                LiveSessionProtocol.parseMetrics(event.data)?.let { payload ->
                    viewModelScope.launch { processLiveMetrics(payload) }
                }
            }
            LiveSessionProtocol.PATH_LIVE_TRACE_BACKFILL -> {
                val receipt = System.currentTimeMillis()
                LiveSessionProtocol.parseBackfill(event.data)?.let { payload ->
                    viewModelScope.launch(Dispatchers.IO) { applyTraceBackfill(payload, receipt) }
                }
            }
            LiveSessionProtocol.PATH_LIVE_METRICS_BACKFILL -> {
                val receipt = clock()
                LiveSessionProtocol.parseMetricsBackfill(event.data)?.let { payload ->
                    viewModelScope.launch(ioDispatcher) { applyMetricsBackfill(payload, receipt) }
                }
            }
        }
    }

    internal fun processLiveMetrics(payload: LiveMetricsPayload) {
        val sessionStart = _sessionStartTime.value
        // Metryki z innej (starej) sesji ignorujemy; stan sesji ustala DataClient (/workout_data)
        if (sessionStart != 0L && payload.startTime != 0L && payload.startTime != sessionStart) return
        if (sessionStart == 0L && payload.startTime > 0L && payload.status != LiveSessionProtocol.STATUS_FINISHED) {
            _lastSampleReceivedAtMillis.value = 0L
            _isSignalStale.value = false
            _backfillGapThresholdSeconds.value = LiveChartSeriesBuilder.TIME_GAP_THRESHOLD_SECONDS
            _sessionStartTime.value = payload.startTime
        }
        val merged = _sensorData.value.toMutableMap()
        payload.metrics.orEmpty().forEach { (key, value) -> merged[key] = value }
        payload.duration?.let { merged["duration"] = it }
        payload.status?.let { merged["status"] = it }
        _sensorData.value = merged
        if (payload.status == LiveSessionProtocol.STATUS_FINISHED) {
            markSessionFinished()
        }
        applyDurationAndStatus(payload.duration, payload.status, payload.timestamp)
        val effectiveStart = _sessionStartTime.value
        if (effectiveStart > 0L && payload.metrics != null && payload.status != LiveSessionProtocol.STATUS_FINISHED) {
            persistLiveMetricsSample(
                sessionStart = effectiveStart,
                metrics = payload.metrics,
                duration = payload.duration,
                status = payload.status
            )
        }
    }

    private suspend fun applyTraceBackfill(payload: LiveTraceBackfillPayload, receiptMillis: Long) {
        val sessionStart = _sessionStartTime.value
        if (sessionStart != 0L && payload.startTime != 0L && payload.startTime != sessionStart) return
        val points = LiveSessionProtocol.buildBackfillLocationPoints(
            payload = payload,
            receiptMillis = receiptMillis,
            firstExistingTimestamp = liveLocationDao.getFirstPointTimestamp(),
            sessionStartTime = if (sessionStart != 0L) sessionStart else payload.startTime
        )
        if (points.isNotEmpty()) {
            liveLocationDao.insertAll(points)
            Log.d("LiveTrackingVM", "Inserted ${points.size} backfilled GPS points recorded before screen open")
        }
    }

    internal suspend fun applyMetricsBackfill(
        payload: LiveMetricsBackfillPayload,
        receiptMillis: Long = clock()
    ) {
        if (payload.startTime <= 0L) return
        val sessionStart = _sessionStartTime.value
        if (sessionStart != 0L && payload.startTime != sessionStart) return
        if (sessionStart == 0L) {
            if (_isFinished.value) return
            _backfillGapThresholdSeconds.value = LiveChartSeriesBuilder.TIME_GAP_THRESHOLD_SECONDS
            _sessionStartTime.value = payload.startTime
        }
        val effectiveStart = if (sessionStart != 0L) sessionStart else payload.startTime
        val entities = LiveSessionProtocol.buildBackfillMetricSamples(
            payload = payload,
            sessionStartTime = effectiveStart,
            receiptMillis = receiptMillis
        )
        if (entities.isEmpty()) return
        val adaptiveThreshold = (payload.sampledStepSeconds * 2L)
            .coerceAtLeast(LiveChartSeriesBuilder.TIME_GAP_THRESHOLD_SECONDS)
        _backfillGapThresholdSeconds.update { current -> maxOf(current, adaptiveThreshold) }
        if (liveMetricSampleDao != null) {
            try {
                liveMetricSampleDao.insertBackfill(entities)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("LiveTrackingVM", "Failed to persist live metrics backfill", e)
            }
        } else {
            _fallbackSamples.update { current ->
                val existingKeys = current.mapTo(HashSet()) { it.sessionStartTime to it.elapsedBucket }
                val missing = entities.filterNot { (it.sessionStartTime to it.elapsedBucket) in existingKeys }
                if (missing.isEmpty()) current else (current + missing).sortedBy { it.elapsedBucket }
            }
        }
        _lastSampleReceivedAtMillis.update { prev -> maxOf(prev, receiptMillis) }
        _isSignalStale.value = false
        Log.d("LiveTrackingVM", "Applied ${entities.size} backfilled metric samples (step=${payload.sampledStepSeconds}s)")
    }

    private fun applyDurationAndStatus(duration: String?, status: String?, stateTimestamp: Long) {
        if (duration != null) {
            val watchSeconds = LiveSessionProtocol.extrapolateElapsedSeconds(
                durationSeconds = LiveSessionProtocol.parseDurationToSeconds(duration),
                status = status,
                stateTimestampMillis = stateTimestamp
            )
            if (abs(watchSeconds - _currentDurationSeconds.value) > 2) {
                _currentDurationSeconds.value = watchSeconds
            }
        }
        when (status) {
            "PAUSED" -> {
                _isPaused.value = true
                pauseTrackingService()
            }
            "ACTIVE" -> {
                val wasPaused = _isPaused.value
                _isPaused.value = false
                if (wasPaused) {
                    _lastSampleReceivedAtMillis.value = if (_lastSampleReceivedAtMillis.value > 0L) clock() else 0L
                    _isSignalStale.value = false
                }
                if (_activeDefinition.value?.let(::definitionRequiresPhoneGps) == true && _sessionStartTime.value > 0L && !_isFinished.value) {
                    resumeTrackingService()
                }
            }
            LiveSessionProtocol.STATUS_FINISHED -> {
                markSessionFinished()
            }
        }
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        try {
            if (_sessionSource.value == LiveSessionSource.PHONE) return
            dataEvents.forEach { event ->
                if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == LiveSessionProtocol.PATH_WORKOUT_DATA) {
                    processDataMap(DataMapItem.fromDataItem(event.dataItem).dataMap)
                }
            }
        } finally {
            dataEvents.release()
        }
    }

    internal fun processDataMap(dataMap: DataMap) {
        val stateTimestamp = dataMap.getLong("timestamp", 0L)
        val incomingStatus = dataMap.getString("status")
        val isFinishedOnWatch = dataMap.getBoolean("isFinished", false) ||
            incomingStatus == LiveSessionProtocol.STATUS_FINISHED
        
        // Ignorujemy stare dane oznaczone jako zakończone sprzed otwarcia ekranu
        // (zapobiega to wyświetlaniu popupu "Zakończono" ze starych danych z DataLayer)
        if (isFinishedOnWatch && _sessionStartTime.value == 0L && stateTimestamp < viewModelCreatedAt) {
            return
        }

        val incomingStartTime = if (dataMap.containsKey("startTime")) dataMap.getLong("startTime") else 0L
        val isNewSession = incomingStartTime != 0L && _sessionStartTime.value != 0L && incomingStartTime != _sessionStartTime.value

        val newData = mutableMapOf<String, String>()
        dataMap.keySet().forEach { key ->
            val value = dataMap.get<Any>(key)
            if (value != null) {
                newData[key] = value.toString()
            }
        }
        _sensorData.value = if (isNewSession) {
            newData
        } else {
            _sensorData.value.toMutableMap().apply { putAll(newData) }
        }

        val hasDefinitionId = dataMap.containsKey("definitionId")
        val incomingDefId = if (hasDefinitionId) dataMap.getLong("definitionId", -1L) else -1L
        
        if (incomingStartTime != 0L && _sessionStartTime.value != incomingStartTime) {
            if (isNewSession) {
                resetChartProducers()
                _liveChartsUiState.value = LiveChartsUiState()
            }
            _lastSampleReceivedAtMillis.value = 0L
            _isSignalStale.value = false
            _backfillGapThresholdSeconds.value = LiveChartSeriesBuilder.TIME_GAP_THRESHOLD_SECONDS
            _sessionStartTime.value = incomingStartTime
            if (isFinishedOnWatch) {
                markSessionFinished()
            } else {
                _isFinished.value = false
                if (isScreenVisible) {
                    setScreenVisible(true)
                }
            }
            if (!isFinishedOnWatch && incomingStatus != "PAUSED") {
                when (resolvePhoneGpsStartDecision(_activeDefinition.value, incomingDefId)) {
                    PhoneGpsStartDecision.START -> {
                        Log.d("LiveTrackingVM", "New GPS session started, starting foreground service")
                        startTrackingService(incomingStartTime)
                    }
                    PhoneGpsStartDecision.SKIP_INDOOR -> {
                        Log.d("LiveTrackingVM", "New indoor/non-GPS session started; skipping phone GPS service")
                    }
                    PhoneGpsStartDecision.DEFER_UNTIL_DEFINITION_LOADED -> {
                        // setActiveDefinition(incomingDefId) poniżej załaduje definicję z Room i uruchomi
                        // LiveTrackingService WYŁĄCZNIE wtedy, gdy definitionRequiresPhoneGps(loaded) == true
                        Log.d("LiveTrackingVM", "Deferring phone GPS service start until definition $incomingDefId loads")
                    }
                }
            }
        }

        if (incomingDefId > 0L && _activeDefinition.value?.id != incomingDefId) {
            setActiveDefinition(incomingDefId)
        }

        if (isFinishedOnWatch && !_isFinished.value) {
            markSessionFinished()
        }

        applyDurationAndStatus(
            duration = if (dataMap.containsKey("duration")) dataMap.getString("duration") else null,
            status = incomingStatus,
            stateTimestamp = stateTimestamp
        )
        val effectiveStart = if (_sessionStartTime.value > 0L) _sessionStartTime.value else incomingStartTime
        if (effectiveStart > 0L && !isFinishedOnWatch && incomingStatus != "PAUSED") {
            val metricOnly = newData.filterKeys { it !in LiveSessionProtocol.METADATA_KEYS }
            if (metricOnly.isNotEmpty()) {
                persistLiveMetricsSample(
                    sessionStart = effectiveStart,
                    metrics = metricOnly,
                    duration = if (dataMap.containsKey("duration")) dataMap.getString("duration") else null,
                    status = incomingStatus
                )
            }
        }
    }

    private fun formatSeconds(seconds: Long): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    private fun updateRotation(location: Location) {
        val points = _routePoints.value
        if (points.isEmpty()) return

        val lastPoint = points.last()
        // Szukamy punktu sprzed ok. 5 sekund
        val targetTimestamp = lastPoint.timestamp - 5000
        val prevPoint = points.findLast { it.timestamp <= targetTimestamp } ?: points.first()

        // Jeśli nie mamy wystarczającej odległości czasowej/przestrzennej, by wyznaczyć wektor, wychodzimy
        if (prevPoint.id == lastPoint.id) return

        val bearing = calculateBearing(
            prevPoint.latitude, prevPoint.longitude,
            lastPoint.latitude, lastPoint.longitude
        )

        // Obliczamy najkrótszą różnicę kątową (uwzględniając przejście przez 0/360)
        var diff = abs(bearing - lastBearing)
        if (diff > 180) diff = 360 - diff

        if (diff > AppConstants.MAP_ROTATION_THRESHOLD_DEGREES) {
            _mapRotation.value = bearing
            lastBearing = bearing
        }
    }

    private fun calculateBearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val deltaLambda = Math.toRadians(lon2 - lon1)

        val y = sin(deltaLambda) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(deltaLambda)
        val theta = atan2(y, x)

        return ((Math.toDegrees(theta) + 360) % 360).toFloat()
    }

    fun setLocked(locked: Boolean) {
        _isLocked.value = locked
    }

    fun setAutoCenter(enabled: Boolean) {
        _autoCenter.value = enabled
    }

    fun setZoomLevel(zoom: Float) {
        _zoomLevel.value = zoom.coerceIn(2f, 21f)
    }

    fun zoomIn() {
        setZoomLevel(_zoomLevel.value + 1f)
    }

    fun zoomOut() {
        setZoomLevel(_zoomLevel.value - 1f)
    }

    fun toggleOrientation() {
        _isNorthOriented.value = !_isNorthOriented.value
        if (_isNorthOriented.value) {
            _mapRotation.value = 0f
        } else {
            // Przy przełączeniu na tryb kierunku, od razu spróbujmy ustawić właściwą rotację
            _currentLocation.value?.let { updateRotation(it) }
        }
    }

    fun setMapType(mapType: AppMapType) {
        viewModelScope.launch {
            mobileSettingsManager.updateMapType(mapType)
        }
    }

    fun clearLiveTrackingData() {
        stopTrackingService()
        _fallbackSamples.value = emptyList()
        _sensorData.value = emptyMap()
        _lastSampleReceivedAtMillis.value = 0L
        _isSignalStale.value = false
        _backfillGapThresholdSeconds.value = LiveChartSeriesBuilder.TIME_GAP_THRESHOLD_SECONDS
        setSelectedTab(LiveTrackingTab.TRACKING)
        setAmbientMode(false)
        resetChartProducers()
        _liveChartsUiState.value = LiveChartsUiState()
        _isFinished.value = false
        _isPaused.value = false
        _sessionStartTime.value = 0L
        _currentDurationSeconds.value = 0L
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable + ioDispatcher) {
                runCatching { liveLocationDao.clear() }
                    .onFailure { Log.w("LiveTrackingVM", "Failed to clear live location points", it) }
                runCatching { liveMetricSampleDao?.clear() }
                    .onFailure { Log.w("LiveTrackingVM", "Failed to clear live metric samples", it) }
            }
        }
    }

    companion object {
        const val REMOTE_ERROR_NO_WATCH = "ERROR_NO_WATCH_CONNECTED"
        const val STALE_SIGNAL_THRESHOLD_MS = 15_000L
        const val MAX_AMBIENT_WIDGETS = 6
        private const val KEY_SELECTED_TAB = "live_selected_tab"
        private const val KEY_KEEP_SCREEN_ON = "live_keep_screen_on"
        private const val KEY_AMBIENT_MODE = "live_ambient_mode"

        internal fun resolvePauseControlPayload(currentlyPaused: Boolean): String {
            return if (currentlyPaused) LiveSessionProtocol.CMD_RESUME else LiveSessionProtocol.CMD_PAUSE
        }

        internal fun resolvePhoneGpsStartDecision(
            currentDefinition: WorkoutDefinition?,
            incomingDefinitionId: Long
        ): PhoneGpsStartDecision {
            val definitionMatches = currentDefinition != null &&
                (incomingDefinitionId <= 0L || currentDefinition.id == incomingDefinitionId)
            return when {
                definitionMatches && definitionRequiresPhoneGps(currentDefinition!!) -> PhoneGpsStartDecision.START
                definitionMatches -> PhoneGpsStartDecision.SKIP_INDOOR
                incomingDefinitionId > 0L -> PhoneGpsStartDecision.DEFER_UNTIL_DEFINITION_LOADED
                else -> PhoneGpsStartDecision.START
            }
        }

        internal fun hasLocationPermission(context: Context): Boolean {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
        }

        internal fun definitionRequiresPhoneGps(definition: WorkoutDefinition): Boolean {
            return definition.sensors.any { sensor ->
                sensor.isRecording && (
                    sensor.sensorId == WorkoutSensor.MAP.id ||
                        sensor.sensorId == WorkoutSensor.DISTANCE_GPS.id ||
                        sensor.sensorId == WorkoutSensor.SPEED_GPS.id
                    )
            }
        }
    }
}


internal enum class PhoneGpsStartDecision {
    START,
    SKIP_INDOOR,
    DEFER_UNTIL_DEFINITION_LOADED
}

private data class LiveChartDataInputs(
    val sessionStartTime: Long,
    val samples: List<LiveMetricSampleEntity>,
    val definition: WorkoutDefinition?,
    val detailCharts: List<com.example.sportapp.presentation.settings.WidgetItem>,
    val sessionSource: LiveSessionSource
)

private data class LiveChartInputs(
    val showAll: Boolean,
    val settings: MobileSettingsState,
    val isStale: Boolean,
    val tab: LiveTrackingTab,
    val gapThresholdSeconds: Long
)

private data class LiveChartPipelineInput(
    val sessionStartTime: Long,
    val samples: List<LiveMetricSampleEntity>,
    val definition: WorkoutDefinition?,
    val detailCharts: List<com.example.sportapp.presentation.settings.WidgetItem>,
    val sessionSource: LiveSessionSource,
    val showAll: Boolean,
    val settings: MobileSettingsState,
    val isStale: Boolean,
    val tab: LiveTrackingTab,
    val gapThresholdSeconds: Long,
    val isAmbientMode: Boolean = false
)
