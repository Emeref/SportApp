package com.example.sportapp.presentation.workout

import android.content.ComponentName
import android.content.Intent
import android.util.Log
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import com.example.sportapp.complication.MainComplicationService
import com.example.sportapp.config.WearFeatureFlagProvider
import com.example.sportapp.data.db.WorkoutDao
import com.example.sportapp.data.db.WorkoutDefinitionDao
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.createDefaultWorkoutDefinition
import com.example.sportapp.presentation.MainActivity
import com.example.sportapp.presentation.settings.HealthData
import com.example.sportapp.presentation.settings.ReportingPeriod
import com.example.sportapp.presentation.settings.SettingsManager
import com.example.sportapp.presentation.settings.WidgetItem
import com.example.sportapp.presentation.settings.IconManager
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.Locale
import javax.inject.Inject

@AndroidEntryPoint
class WearSyncService : WearableListenerService() {

    @Inject
    lateinit var dataLayerManager: DataLayerManager

    @Inject
    lateinit var workoutDefinitionDao: WorkoutDefinitionDao
    
    @Inject
    lateinit var workoutDao: WorkoutDao
    
    @Inject
    lateinit var settingsManager: SettingsManager

    @Inject
    lateinit var iconManager: IconManager

    @Inject
    lateinit var wearFeatureFlagProvider: WearFeatureFlagProvider

    @Inject
    lateinit var orphanedWorkoutRecoveryManager: OrphanedWorkoutRecoveryManager

    @Inject
    lateinit var liveSubscriptionRegistry: LiveSubscriptionRegistry

    private val gson = Gson()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onMessageReceived(messageEvent: MessageEvent) {
        Log.d("WearSyncService", "onMessageReceived: path=${messageEvent.path}")
        when (messageEvent.path) {
            "/request_sync" -> {
                scope.launch {
                    orphanedWorkoutRecoveryManager.inspectAndRecover(allowInteractivePausePrompt = false)
                    dataLayerManager.syncAll()
                }
            }
            "/workout_sync_ack" -> {
                val parsed = parseAckMessagePayload(String(messageEvent.data, Charsets.UTF_8))
                if (parsed != null) {
                    scope.launch {
                        dataLayerManager.acknowledgeWorkoutSynced(
                            wearWorkoutId = parsed.first,
                            startTime = parsed.second,
                            activityName = parsed.third
                        )
                    }
                }
            }
            "/update_workout_id" -> {
                // Deprecated: local primary keys are no longer overwritten across devices to prevent ID collisions
                Log.d("WearSyncService", "Ignoring legacy /update_workout_id message")
            }
            "/delete_workout" -> {
                try {
                    val payload = String(messageEvent.data, Charsets.UTF_8)
                    Log.d("WearSyncService", "Received delete request with payload: $payload")
                    val parsed = parseDeletePayload(payload)
                    if (parsed != null) {
                        scope.launch {
                            val deletedCount = workoutDao.deleteWorkoutsMatchingRemote(
                                workoutId = parsed.first,
                                startTime = parsed.second,
                                activityName = parsed.third
                            )
                            Log.d("WearSyncService", "Deleted $deletedCount workout(s) matching remote request")
                        }
                    }
                } catch (e: Exception) {
                    Log.e("WearSyncService", "Failed to parse delete_workout message", e)
                }
            }
            LiveMetricsCodec.PATH_SUBSCRIBE_LIVE -> {
                if (!wearFeatureFlagProvider.isLiveTrackingEnabled) return
                val requestBackfill = String(messageEvent.data, Charsets.UTF_8) == "1"
                liveSubscriptionRegistry.subscribe(
                    nodeId = messageEvent.sourceNodeId,
                    nowMillis = System.currentTimeMillis(),
                    requestBackfill = requestBackfill
                )
            }
            LiveMetricsCodec.PATH_UNSUBSCRIBE_LIVE -> {
                liveSubscriptionRegistry.unsubscribe(messageEvent.sourceNodeId)
            }
            LiveMetricsCodec.PATH_PAUSE_RESUME_ACTIVITY, LiveMetricsCodec.PATH_STOP_ACTIVITY -> {
                if (!wearFeatureFlagProvider.isLiveTrackingEnabled) return
                val action = resolveRemoteControlAction(
                    path = messageEvent.path,
                    isSessionActive = WorkoutService.isSessionInMemoryOrStarting(),
                    payload = messageEvent.data
                ) ?: run {
                    Log.d("WearSyncService", "Ignoring remote ${messageEvent.path}: no active workout session or invalid command")
                    return
                }
                // Usługa jest już uruchomiona jako foreground, więc startService nie narusza limitów startu w tle
                runCatching {
                    startService(Intent(this, WorkoutService::class.java).apply { this.action = action })
                }.onFailure { Log.e("WearSyncService", "Failed to forward remote control ${messageEvent.path}", it) }
            }
            "/start_activity" -> {
                if (!wearFeatureFlagProvider.isLiveTrackingEnabled) return
                val definitionId = String(messageEvent.data).toLongOrNull() ?: return
                Log.d("WearSyncService", "Start activity request received: $definitionId")
                
                scope.launch {
                    try {
                        val targetDefinitionId = if (WorkoutService.isSessionInMemory()) {
                            val activeDefId = WorkoutService.currentInMemoryDefinitionId().takeIf { it > 0L } ?: definitionId
                            runCatching {
                                startService(Intent(this@WearSyncService, WorkoutService::class.java).apply {
                                    action = WorkoutService.ACTION_PUBLISH_STATE
                                })
                            }.onFailure { Log.w("WearSyncService", "Failed to request state publish for active session", it) }
                            activeDefId
                        } else {
                            val settings = settingsManager.settingsFlow.first()
                            val hData = settings.healthData
                            val intent = Intent(this@WearSyncService, WorkoutService::class.java).apply {
                                action = WorkoutService.ACTION_START
                                putExtra(WorkoutService.EXTRA_DEFINITION_ID, definitionId)
                                putExtra(WorkoutService.EXTRA_HEALTH_DATA_JSON, gson.toJson(hData))
                            }
                            startForegroundService(intent)
                            definitionId
                        }
                        
                        val activityIntent = Intent(this@WearSyncService, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            putExtra("EXTRA_DEFINITION_ID", targetDefinitionId)
                        }
                        runCatching { startActivity(activityIntent) }
                            .onFailure { Log.w("WearSyncService", "Could not bring MainActivity to foreground", it) }
                        
                        val messageClient = Wearable.getMessageClient(this@WearSyncService)
                        val nodes = PhoneNodeResolver.resolveReachablePhoneNodes(this@WearSyncService)
                        nodes.forEach { node ->
                            messageClient.sendMessage(node.id, "/activity_started", null).await()
                        }
                    } catch (e: Exception) {
                        Log.e("WearSyncService", "Failed to handle start_activity request", e)
                    }
                }
            }
        }
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        dataEvents.forEach { event ->
            val path = event.dataItem.uri.path ?: return@forEach
            Log.d("WearSyncService", "onDataChanged: path=$path, type=${event.type}")
            
            if (event.type == DataEvent.TYPE_CHANGED) {
                when {
                    path == "/workout_definitions" -> {
                        val dataMapItem = DataMapItem.fromDataItem(event.dataItem)
                        val json = dataMapItem.dataMap.getString("definitions_json") ?: return@forEach
                        
                        scope.launch {
                            try {
                                val previousById = workoutDefinitionDao.getAllDefinitionsOnce().associateBy { it.id }
                                val definitions = parseSyncedDefinitionsPreservingLegacyIndoor(
                                    json = json,
                                    previousById = previousById,
                                    gson = gson
                                )
                                
                                // Cel: Zawsze co najmniej 1 aktywność. Jeśli z telefonu przyszło 0, tworzymy standardową.
                                // Jeśli przyszło >0, używamy TYLKO tych z telefonu (nie dodajemy lokalnej).
                                val finalDefinitions = if (definitions.isEmpty()) {
                                    listOf(createDefaultWorkoutDefinition())
                                } else {
                                    definitions
                                }
                                
                                workoutDefinitionDao.syncDefinitionsAndMigrateRenames(finalDefinitions)
                                Log.d("WearSyncService", "Successfully synced ${finalDefinitions.size} definitions from mobile")
                            } catch (e: Exception) {
                                Log.e("WearSyncService", "Failed to process definitions JSON", e)
                            }
                        }
                    }
                    path == "/mobile_settings" -> {
                        val dataMapItem = DataMapItem.fromDataItem(event.dataItem)
                        val widgetsJson = dataMapItem.dataMap.getString("watch_widgets_json")
                        val periodName = dataMapItem.dataMap.getString("watch_period")
                        val customDays = dataMapItem.dataMap.getInt("watch_custom_days")
                        val healthDataJson = dataMapItem.dataMap.getString("health_data_json")
                        val activeIconTier = dataMapItem.dataMap.getInt("active_icon_tier", 0)
                        
                        scope.launch {
                            try {
                                if (widgetsJson != null && periodName != null) {
                                    val type = object : TypeToken<List<WidgetItem>>() {}.type
                                    val widgets: List<WidgetItem> = gson.fromJson(widgetsJson, type)
                                    val period = ReportingPeriod.valueOf(periodName)
                                    settingsManager.saveWatchStatsSettings(widgets, period, customDays)
                                }
                                
                                if (healthDataJson != null) {
                                    val healthData = gson.fromJson(healthDataJson, HealthData::class.java)
                                    settingsManager.saveHealthData(healthData)
                                }

                                settingsManager.saveActiveIconTier(activeIconTier)
                                iconManager.setActiveTier(activeIconTier)
                                Log.d("WearSyncService", "Successfully synced all mobile settings (tier: $activeIconTier)")
                            } catch (e: Exception) {
                                Log.e("WearSyncService", "Failed to process mobile settings sync", e)
                            }
                        }
                    }
                    path == "/watch_stats_settings" -> {
                        val dataMapItem = DataMapItem.fromDataItem(event.dataItem)
                        val widgetsJson = dataMapItem.dataMap.getString("widgets_json") ?: return@forEach
                        val periodName = dataMapItem.dataMap.getString("period") ?: return@forEach
                        val customDays = dataMapItem.dataMap.getInt("custom_days")
                        
                        scope.launch {
                            try {
                                val type = object : TypeToken<List<WidgetItem>>() {}.type
                                val widgets: List<WidgetItem> = gson.fromJson(widgetsJson, type)
                                val period = ReportingPeriod.valueOf(periodName)
                                settingsManager.saveWatchStatsSettings(widgets, period, customDays)
                                Log.d("WearSyncService", "Successfully synced watch stats settings (legacy path)")
                            } catch (e: Exception) {
                                Log.e("WearSyncService", "Failed to process watch stats settings", e)
                            }
                        }
                    }
                    path == "/health_data" -> {
                        val dataMapItem = DataMapItem.fromDataItem(event.dataItem)
                        val json = dataMapItem.dataMap.getString("health_data_json") ?: return@forEach
                        scope.launch {
                            try {
                                val healthData = gson.fromJson(json, HealthData::class.java)
                                settingsManager.saveHealthData(healthData)
                                Log.d("WearSyncService", "Successfully synced health data (legacy path)")
                            } catch (e: Exception) {
                                Log.e("WearSyncService", "Failed to process health data sync", e)
                            }
                        }
                    }
                    path.startsWith("/workout_sync_ack/") -> {
                        val dataMap = DataMapItem.fromDataItem(event.dataItem).dataMap
                        val wearWorkoutId = dataMap.getLong(
                            "wearWorkoutId",
                            path.substringAfter("/workout_sync_ack/").toLongOrNull() ?: -1L
                        )
                        val startTime = dataMap.getLong("startTime", 0L)
                        val activityName = dataMap.getString("activityName")
                        val ackUri = event.dataItem.uri
                        scope.launch {
                            dataLayerManager.acknowledgeWorkoutSynced(
                                wearWorkoutId = wearWorkoutId,
                                startTime = startTime,
                                activityName = activityName,
                                ackDataItemUri = ackUri
                            )
                        }
                    }
                    path.startsWith("/deleted_workouts/") -> {
                        val dataMap = DataMapItem.fromDataItem(event.dataItem).dataMap
                        val workoutId = dataMap.getLong("workoutId", -1L)
                        val startTime = dataMap.getLong("startTime", 0L)
                        val activityName = dataMap.getString("activityName")
                        val itemUri = event.dataItem.uri
                        scope.launch {
                            val deletedCount = workoutDao.deleteWorkoutsMatchingRemote(
                                workoutId = workoutId,
                                startTime = startTime,
                                activityName = activityName
                            )
                            runCatching {
                                Wearable.getDataClient(this@WearSyncService).deleteDataItems(itemUri).await()
                            }
                            Log.d("WearSyncService", "Deleted $deletedCount workout(s) from DataLayer tombstone & cleaned DataItem")
                        }
                    }
                    path.startsWith("/id_updates/") -> {
                        val itemUri = event.dataItem.uri
                        scope.launch {
                            // Clean up legacy /id_updates/* DataItems without mutating local primary keys
                            runCatching {
                                Wearable.getDataClient(this@WearSyncService).deleteDataItems(itemUri).await()
                            }
                        }
                    }
                    path.startsWith("/mobile_workout_summaries/") -> {
                        val dataMap = DataMapItem.fromDataItem(event.dataItem).dataMap
                        val summaryJson = dataMap.getString("summary_json") ?: return@forEach
                        val itemUri = event.dataItem.uri
                        scope.launch {
                            try {
                                val summaryEntity = parseMobileWorkoutSummary(summaryJson, gson)
                                if (summaryEntity != null) {
                                    val savedId = workoutDao.upsertMobileSummaryWorkout(summaryEntity)
                                    Log.d(
                                        "WearSyncService",
                                        "Upserted mobile workout summary id=$savedId (${summaryEntity.activityName}, start=${summaryEntity.startTime}, isSynced=true)"
                                    )
                                    if (wearFeatureFlagProvider.isWearTilesComplicationsEnabled) {
                                        runCatching {
                                            ComplicationDataSourceUpdateRequester.create(
                                                this@WearSyncService,
                                                ComponentName(this@WearSyncService, MainComplicationService::class.java)
                                            ).requestUpdateAll()
                                        }.onFailure {
                                            Log.w("WearSyncService", "Failed to request complication refresh after summary sync", it)
                                        }
                                    }
                                    try {
                                        Wearable.getDataClient(this@WearSyncService).deleteDataItems(itemUri).await()
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        Log.w("WearSyncService", "Failed to delete processed mobile summary DataItem", e)
                                    }
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.e("WearSyncService", "Failed to process mobile workout summary", e)
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        internal fun resolveRemoteControlAction(
            path: String,
            isSessionActive: Boolean,
            payload: ByteArray? = null
        ): String? {
            if (!isSessionActive) return null
            return when (path) {
                LiveMetricsCodec.PATH_PAUSE_RESUME_ACTIVITY -> {
                    when (payload?.toString(Charsets.UTF_8)?.trim()?.uppercase(Locale.US)) {
                        LiveMetricsCodec.CMD_PAUSE -> WorkoutService.ACTION_PAUSE
                        LiveMetricsCodec.CMD_RESUME -> WorkoutService.ACTION_RESUME
                        null, "" -> WorkoutService.ACTION_PAUSE_RESUME
                        else -> null
                    }
                }
                LiveMetricsCodec.PATH_STOP_ACTIVITY -> WorkoutService.ACTION_STOP
                else -> null
            }
        }

        internal fun parseAckMessagePayload(payload: String): Triple<Long, Long, String?>? {
            val parts = payload.split("|", limit = 3)
            val wearId = parts.getOrNull(0)?.toLongOrNull() ?: return null
            val startTime = parts.getOrNull(1)?.toLongOrNull() ?: 0L
            val activityName = parts.getOrNull(2)?.takeIf { it.isNotBlank() }
            return Triple(wearId, startTime, activityName)
        }

        internal fun parseDeletePayload(payload: String): Triple<Long, Long, String?>? {
            return if (payload.contains("|")) {
                val parts = payload.split("|", limit = 3)
                val workoutId = parts.getOrNull(0)?.toLongOrNull() ?: -1L
                val startTime = parts.getOrNull(1)?.toLongOrNull() ?: 0L
                val activityName = parts.getOrNull(2)?.takeIf { it.isNotBlank() }
                if (workoutId <= 0L && startTime <= 0L) null else Triple(workoutId, startTime, activityName)
            } else {
                val parts = payload.split(":")
                val workoutId = parts.getOrNull(0)?.toLongOrNull() ?: return null
                val startTime = parts.getOrNull(1)?.toLongOrNull() ?: 0L
                Triple(workoutId, startTime, null)
            }
        }

        internal fun parseMobileWorkoutSummary(json: String, gson: Gson = Gson()): WorkoutEntity? {
            return runCatching {
                val parsed = gson.fromJson(json, WorkoutEntity::class.java) ?: return null
                val safeName = (parsed.activityName as String?)?.trim()
                if (safeName.isNullOrEmpty() || parsed.startTime <= 0L) return null
                val safeBaseType = (parsed.baseType as String?)?.takeIf { it.isNotBlank() } ?: "Other"
                val safeDurationFormatted = (parsed.durationFormatted as String?)?.takeIf { it.isNotBlank() } ?: "00:00:00"
                parsed.copy(
                    id = 0L,
                    activityName = safeName,
                    baseType = safeBaseType,
                    durationFormatted = safeDurationFormatted,
                    durationSeconds = parsed.durationSeconds.coerceAtLeast(0L),
                    isSynced = true,
                    isFinished = true
                )
            }.getOrNull()
        }

        internal fun parseSyncedDefinitionsPreservingLegacyIndoor(
            json: String,
            previousById: Map<Long, WorkoutDefinition>,
            gson: Gson = Gson()
        ): List<WorkoutDefinition> {
            val root = JsonParser.parseString(json)
            if (!root.isJsonArray) return emptyList()
            val result = mutableListOf<WorkoutDefinition>()
            for (element in root.asJsonArray) {
                if (!element.isJsonObject) continue
                val obj = element.asJsonObject
                val parsed = gson.fromJson(obj, WorkoutDefinition::class.java) ?: continue
                val hasExplicitIndoor = obj.has("isIndoor") && !obj.get("isIndoor").isJsonNull
                val resolved = if (hasExplicitIndoor) {
                    parsed
                } else {
                    val preservedIndoor = previousById[parsed.id]?.isIndoor
                        ?: (parsed.baseType in com.example.sportapp.data.db.AppDatabase.DEFAULT_INDOOR_BASE_TYPES)
                    parsed.copy(isIndoor = preservedIndoor)
                }
                result.add(resolved)
            }
            return result
        }
    }
}
