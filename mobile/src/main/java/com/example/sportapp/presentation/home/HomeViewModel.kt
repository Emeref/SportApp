package com.example.sportapp.presentation.home

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sportapp.config.FeatureFlagProvider
import com.example.sportapp.config.StaticFeatureFlagProvider
import com.example.sportapp.data.IWorkoutRepository
import com.example.sportapp.data.SyncStatusManager
import com.example.sportapp.data.WearNodeResolver
import com.example.sportapp.data.db.LiveLocationDao
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.presentation.settings.MobileSettingsManager
import com.example.sportapp.presentation.settings.MobileSettingsState
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.wearable.*
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import java.util.Locale
import kotlin.math.abs

@HiltViewModel
class HomeViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: IWorkoutRepository,
    private val syncStatusManager: SyncStatusManager,
    private val liveLocationDao: LiveLocationDao,
    private val settingsManager: MobileSettingsManager,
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

    val stats: StateFlow<Map<String, Any>> = combine(_settings, repository.getAllWorkouts()) { currentSettings, _ ->
        repository.getStatsForPeriod(currentSettings.period, currentSettings.customDays)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyMap()
    )

    val isSyncing = syncStatusManager.isSyncing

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

    private var activityTimeoutJob: Job? = null

    init {
        if (featureFlagProvider.isLiveTrackingEnabled) {
            try {
                messageClient.addListener(this)
                dataClient.addListener(this)

                // Check if there is existing data on startup
                viewModelScope.launch {
                    try {
                        val dataItems = dataClient.dataItems.await()
                        try {
                            dataItems.forEach { item ->
                                if (item.uri.path == "/workout_data") {
                                    val dataMap = DataMapItem.fromDataItem(item).dataMap
                                    val ts = dataMap.getLong("timestamp", 0L)
                                    if (isFreshLiveWorkoutTimestamp(ts)) {
                                        processWorkoutData(item)
                                    }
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
        
        val isFinished = dataMap.getBoolean("isFinished", false)
        if (isFinished) {
            _activeWorkoutData.value = null
            _activeDefinition.value = null
            _currentDurationSeconds.value = 0L
            _isPaused.value = false
            activityTimeoutJob?.cancel()
            return
        }

        if (dataMap.containsKey("duration")) {
            val watchDuration = dataMap.getString("duration") ?: ""
            val watchSeconds = parseDurationToSeconds(watchDuration)
            // Synchronizuj jeśli różnica jest znacząca (powyżej 2s)
            if (abs(watchSeconds - _currentDurationSeconds.value) > 2) {
                _currentDurationSeconds.value = watchSeconds
            }
        }

        val status = dataMap.getString("status")
        if (status != null) {
            _isPaused.value = (status == "PAUSED")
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

        // Start or reset timeout job - if no data for 45s, assume finished
        activityTimeoutJob?.cancel()
        activityTimeoutJob = viewModelScope.launch {
            delay(45000)
            _activeWorkoutData.value = null
            _activeDefinition.value = null
            _currentDurationSeconds.value = 0L
            _isPaused.value = false
        }
    }

    private fun parseDurationToSeconds(duration: String): Long {
        val parts = duration.split(":")
        return try {
            when (parts.size) {
                3 -> parts[0].toLong() * 3600 + parts[1].toLong() * 60 + parts[2].toLong()
                2 -> parts[0].toLong() * 60 + parts[1].toLong()
                else -> 0L
            }
        } catch (e: Exception) {
            0L
        }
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

    fun startActivityOnWatch(definition: WorkoutDefinition) {
        if (!featureFlagProvider.isLiveTrackingEnabled) return
        viewModelScope.launch {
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

    companion object {
        const val LIVE_DATA_MAX_AGE_MS = 60_000L

        internal fun isFreshLiveWorkoutTimestamp(
            timestampMillis: Long,
            nowMillis: Long = System.currentTimeMillis()
        ): Boolean {
            if (timestampMillis <= 0L) return false
            val age = nowMillis - timestampMillis
            return age <= LIVE_DATA_MAX_AGE_MS
        }
    }
}
