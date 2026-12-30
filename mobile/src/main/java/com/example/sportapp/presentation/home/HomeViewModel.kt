package com.example.sportapp.presentation.home

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sportapp.config.FeatureFlagProvider
import com.example.sportapp.config.StaticFeatureFlagProvider
import com.example.sportapp.data.ElevationMigrationManager
import com.example.sportapp.data.FailedElevationMigrationItem
import com.example.sportapp.data.IWorkoutRepository
import com.example.sportapp.data.MobileWorkoutSummarySyncManager
import com.example.sportapp.data.SyncStatusManager
import com.example.sportapp.data.WearNodeResolver
import com.example.sportapp.data.db.LiveLocationDao
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.presentation.livetracking.LiveSessionProtocol
import com.example.sportapp.presentation.phoneworkout.PhoneSensorCapabilities
import com.example.sportapp.presentation.phoneworkout.PhoneSensorCapabilityResolver
import com.example.sportapp.presentation.phoneworkout.PhoneWorkoutSessionController
import com.example.sportapp.presentation.phoneworkout.PhoneWorkoutUiState
import com.example.sportapp.presentation.settings.MobileSettingsManager
import com.example.sportapp.presentation.settings.MobileSettingsState
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.wearable.*
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import java.util.Locale
import kotlin.math.abs

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: IWorkoutRepository,
    private val syncStatusManager: SyncStatusManager,
    private val liveLocationDao: LiveLocationDao,
    private val settingsManager: MobileSettingsManager,
    private val elevationMigrationManager: ElevationMigrationManager,
    private val phoneWorkoutSessionController: PhoneWorkoutSessionController,
    private val mobileWorkoutSummarySyncManager: MobileWorkoutSummarySyncManager,
    private val featureFlagProvider: FeatureFlagProvider = StaticFeatureFlagProvider()
) : ViewModel(), MessageClient.OnMessageReceivedListener, DataClient.OnDataChangedListener {
    private val messageClient by lazy { Wearable.getMessageClient(context) }
    private val dataClient by lazy { Wearable.getDataClient(context) }

    private val _settings = settingsManager.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = MobileSettingsState()
    )
    val settings = _settings

    val stats: StateFlow<Map<String, Any>> = _settings
        .map { it.period to it.customDays }
        .distinctUntilChanged()
        .flatMapLatest { (period, customDays) ->
            repository.getStatsForPeriodFlow(period, customDays)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyMap()
        )

    val isSyncing = syncStatusManager.isSyncing

    val isElevationMigrating: StateFlow<Boolean> = elevationMigrationManager.isMigrating

    val elevationMigrationSuccessCount: StateFlow<Int?> = elevationMigrationManager.completedSuccessCount

    val elevationMigrationFailedItems: StateFlow<List<FailedElevationMigrationItem>> =
        settingsManager.elevationMigrationFailedReportFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    // Wszystkie zdefiniowane sporty (również halowe/siłowe bez GPS — wymóg B1)
    val locationDefinitions: StateFlow<List<WorkoutDefinition>> = repository.getAllDefinitions()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private val _navigationEvent = MutableSharedFlow<String>()
    val navigationEvent = _navigationEvent.asSharedFlow()

    private val _errorEvent = MutableSharedFlow<String>()
    val errorEvent = _errorEvent.asSharedFlow()

    private val _activeWorkoutData = MutableStateFlow<Map<String, String>?>(null)
    val activeWorkoutData = _activeWorkoutData.asStateFlow()

    private val _activeDefinition = MutableStateFlow<WorkoutDefinition?>(null)
    val activeDefinition = _activeDefinition.asStateFlow()
    
    private val _currentDurationSeconds = MutableStateFlow(0L)
    val formattedDuration = _currentDurationSeconds.map { formatSeconds(it) }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = "00:00"
    )

    private val _isPaused = MutableStateFlow(false)
    val isPaused = _isPaused.asStateFlow()

    val phoneWorkoutState: StateFlow<PhoneWorkoutUiState> = phoneWorkoutSessionController.state

    private val _isWatchConnected = MutableStateFlow<Boolean?>(null)
    val isWatchConnected: StateFlow<Boolean?> = _isWatchConnected.asStateFlow()

    private val _phoneSensorCapabilities = MutableStateFlow(PhoneSensorCapabilityResolver.detect(context))
    val phoneSensorCapabilities: StateFlow<PhoneSensorCapabilities> = _phoneSensorCapabilities.asStateFlow()

    private var activityTimeoutJob: Job? = null

    init {
        elevationMigrationManager.triggerMigrationIfNeeded()
        if (featureFlagProvider.isEffectivePhoneWorkoutEnabled) {
            viewModelScope.launch {
                phoneWorkoutSessionController.recoverOrphanedSessionIfNeeded()
            }
        }
        if (featureFlagProvider.isLiveTrackingEnabled) {
            try {
                messageClient.addListener(this)
                dataClient.addListener(this)

                // Check if there is existing data on startup
                viewModelScope.launch {
                    try {
                        val dataItems = dataClient.dataItems.await()
                        try {
                            val latestWorkoutItem = dataItems
                                .filter { it.uri.path == LiveSessionProtocol.PATH_WORKOUT_DATA }
                                .maxByOrNull { DataMapItem.fromDataItem(it).dataMap.getLong("timestamp", 0L) }
                            if (latestWorkoutItem != null) {
                                val dataMap = DataMapItem.fromDataItem(latestWorkoutItem).dataMap
                                val ts = dataMap.getLong("timestamp", 0L)
                                val isFinished = dataMap.getBoolean("isFinished", false) ||
                                    dataMap.getString("status") == LiveSessionProtocol.STATUS_FINISHED
                                if (!isFinished && isFreshLiveWorkoutTimestamp(ts)) {
                                    processWorkoutData(latestWorkoutItem)
                                }
                            }
                        } finally {
                            dataItems.release()
                        }
                    } catch (e: Exception) {
                        Log.e("HomeViewModel", "Error fetching initial data items", e)
                    }
                }

                // Pętla timera lokalnego
                viewModelScope.launch {
                    while (true) {
                        delay(1000)
                        if (_activeWorkoutData.value != null && !_isPaused.value) {
                            _currentDurationSeconds.value++
                        }
                    }
                }

                // Trening zakończony/sfinalizowany na zegarku (np. po rozładowaniu baterii, B7) trafia do Room
                // przez synchronizację — wtedy zamykamy baner aktywnej sesji bez czekania na /workout_data.
                viewModelScope.launch {
                    _activeWorkoutData
                        .map { it?.get("startTime")?.toLongOrNull() ?: 0L }
                        .distinctUntilChanged()
                        .flatMapLatest { startTime ->
                            if (startTime > 0L) {
                                repository.getAllWorkouts().map { list ->
                                    list.any { it.startTime == startTime && it.isFinished }
                                }
                            } else {
                                flowOf(false)
                            }
                        }
                        .collect { finished -> if (finished) clearActiveWorkout() }
                }
            } catch (e: Exception) {
                Log.e("HomeViewModel", "init: Error adding listeners", e)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        if (featureFlagProvider.isLiveTrackingEnabled) {
            try {
                messageClient.removeListener(this)
                dataClient.removeListener(this)
            } catch (e: Exception) {
                Log.e("HomeViewModel", "onCleared: Error removing listeners", e)
            }
        }
    }

    override fun onMessageReceived(event: MessageEvent) {
        if (!featureFlagProvider.isLiveTrackingEnabled) return
        if (event.path == "/activity_started") {
            viewModelScope.launch {
                liveLocationDao.clear() // Clear old data before starting new session
                _navigationEvent.emit("live_tracking")
            }
        }
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        try {
            if (!featureFlagProvider.isLiveTrackingEnabled) return
            dataEvents.forEach { event ->
                if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == "/workout_data") {
                    processWorkoutData(event.dataItem)
                }
            }
        } finally {
            dataEvents.release()
        }
    }

    private fun processWorkoutData(dataItem: DataItem) {
        val dataMap = DataMapItem.fromDataItem(dataItem).dataMap
        val newData = mutableMapOf<String, String>()
        dataMap.keySet().forEach { key ->
            newData[key] = dataMap.get<Any>(key).toString()
        }
        
        val isFinished = dataMap.getBoolean("isFinished", false) ||
            dataMap.getString("status") == LiveSessionProtocol.STATUS_FINISHED
        if (isFinished) {
            _activeWorkoutData.value = null
            _activeDefinition.value = null
            _currentDurationSeconds.value = 0L
            _isPaused.value = false
            activityTimeoutJob?.cancel()
            return
        }

        val status = dataMap.getString("status")
        if (status != null) {
            _isPaused.value = (status == "PAUSED")
        }

        val stateTimestamp = dataMap.getLong("timestamp", 0L)
        if (dataMap.containsKey("duration")) {
            val watchSeconds = LiveSessionProtocol.extrapolateElapsedSeconds(
                durationSeconds = LiveSessionProtocol.parseDurationToSeconds(dataMap.getString("duration")),
                status = status,
                stateTimestampMillis = stateTimestamp
            )
            // Synchronizuj jeśli różnica jest znacząca (powyżej 2s)
            if (abs(watchSeconds - _currentDurationSeconds.value) > 2) {
                _currentDurationSeconds.value = watchSeconds
            }
        }

        _activeWorkoutData.value = newData
        
        if (dataMap.containsKey("definitionId")) {
            val defId = dataMap.getLong("definitionId")
            if (_activeDefinition.value?.id != defId) {
                viewModelScope.launch {
                    _activeDefinition.value = repository.getDefinitionById(defId)
                }
            }
        }

        // Stan sesji w DataClient jest publikowany wyłącznie przy START/PAUSE/RESUME/STOP (B6),
        // więc baner aktywnego treningu wygasa dopiero po MAX_SESSION_STATE_AGE_MS (porzucona sesja).
        activityTimeoutJob?.cancel()
        val remainingMs = resolveActiveSessionTimeoutMs(stateTimestamp)
        activityTimeoutJob = viewModelScope.launch {
            delay(remainingMs)
            clearActiveWorkout()
        }
    }

    private fun clearActiveWorkout() {
        _activeWorkoutData.value = null
        _activeDefinition.value = null
        _currentDurationSeconds.value = 0L
        _isPaused.value = false
        activityTimeoutJob?.cancel()
    }

    private fun formatSeconds(seconds: Long): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    fun triggerSync() {
        if (isSyncing.value) {
            Log.d("HomeViewModel", "triggerSync: Sync already in progress, ignoring.")
            return
        }
        
        Log.d("HomeViewModel", "triggerSync: Starting sync request...")
        viewModelScope.launch {
            try {
                // Wypychamy też zaległe podsumowania treningów nagranych wyłącznie na telefonie (:mobile -> :wear)
                if (featureFlagProvider.isEffectivePhoneWorkoutEnabled) {
                    try {
                        mobileWorkoutSummarySyncManager.syncPendingMobileWorkouts()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("HomeViewModel", "triggerSync: Failed syncing mobile workout summaries", e)
                    }
                }
                val nodes = WearNodeResolver.resolveReachableWatchNodes(context)
                if (nodes.isNotEmpty()) {
                    nodes.forEach { node ->
                        messageClient.sendMessage(node.id, "/request_sync", byteArrayOf()).await()
                    }
                } else {
                    Log.w("HomeViewModel", "No connected nodes found for sync")
                }
            } catch (e: ApiException) {
                Log.e("HomeViewModel", "triggerSync: Wearable API error", e)
                if (e.statusCode == 17) {
                    _errorEvent.emit("ERROR_WEARABLE_NOT_AVAILABLE")
                }
            } catch (e: Exception) {
                Log.e("HomeViewModel", "triggerSync: Error", e)
            }
        }
    }

    fun refreshStartSheetEnvironment() {
        _phoneSensorCapabilities.value = PhoneSensorCapabilityResolver.detect(context)
        viewModelScope.launch {
            val connected = try {
                WearNodeResolver.resolveReachableWatchNodes(context).isNotEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("HomeViewModel", "refreshStartSheetEnvironment: Failed to check watch nodes", e)
                false
            }
            _isWatchConnected.value = connected
        }
    }

    fun startActivityOnWatch(definition: WorkoutDefinition) {
        if (!featureFlagProvider.isLiveTrackingEnabled) return
        viewModelScope.launch {
            if (phoneWorkoutSessionController.isSessionActive) {
                _errorEvent.emit(ERROR_WORKOUT_ALREADY_ACTIVE)
                return@launch
            }
            try {
                val nodes = WearNodeResolver.resolveReachableWatchNodes(context)
                if (nodes.isNotEmpty()) {
                    nodes.forEach { node ->
                        messageClient.sendMessage(node.id, "/start_activity", definition.id.toString().toByteArray()).await()
                    }
                } else {
                    _errorEvent.emit("ERROR_NO_WATCH_CONNECTED")
                }
            } catch (e: ApiException) {
                Log.e("HomeViewModel", "startActivityOnWatch: Wearable API error", e)
                if (e.statusCode == 17) {
                    _errorEvent.emit("ERROR_WEARABLE_NOT_AVAILABLE")
                }
            } catch (e: Exception) {
                Log.e("HomeViewModel", "startActivityOnWatch: Error", e)
            }
        }
    }

    fun startActivityOnPhone(definition: WorkoutDefinition) {
        if (!featureFlagProvider.isEffectivePhoneWorkoutEnabled) return
        viewModelScope.launch {
            if (_activeWorkoutData.value != null || phoneWorkoutSessionController.isSessionActive) {
                _errorEvent.emit(ERROR_WORKOUT_ALREADY_ACTIVE)
                return@launch
            }
            val started = phoneWorkoutSessionController.startWorkout(definition)
            if (started) {
                _navigationEvent.emit("live_tracking")
            }
        }
    }

    fun consumeElevationMigrationSuccess() {
        elevationMigrationManager.consumeSuccessNotification()
    }

    fun dismissElevationMigrationFailedReport() {
        viewModelScope.launch {
            settingsManager.clearElevationMigrationFailedReport()
        }
    }

    companion object {
        const val LIVE_DATA_MAX_AGE_MS = LiveSessionProtocol.MAX_SESSION_STATE_AGE_MS
        const val ERROR_WORKOUT_ALREADY_ACTIVE = "ERROR_WORKOUT_ALREADY_ACTIVE"

        internal fun isFreshLiveWorkoutTimestamp(
            timestampMillis: Long,
            nowMillis: Long = System.currentTimeMillis()
        ): Boolean = LiveSessionProtocol.isFreshSessionState(timestampMillis, nowMillis)

        internal fun resolveActiveSessionTimeoutMs(
            stateTimestampMillis: Long,
            nowMillis: Long = System.currentTimeMillis()
        ): Long {
            val age = if (stateTimestampMillis > 0L) (nowMillis - stateTimestampMillis).coerceAtLeast(0L) else 0L
            return (LIVE_DATA_MAX_AGE_MS - age).coerceAtLeast(60_000L)
        }
    }
}
