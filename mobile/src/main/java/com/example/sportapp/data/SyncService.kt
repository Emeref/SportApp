package com.example.sportapp.data

import android.content.Intent
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.workDataOf
import com.example.sportapp.config.AppFeatureFlags
import com.example.sportapp.config.FeatureFlagProvider
import com.example.sportapp.data.db.WorkoutDefinitionDao
import com.example.sportapp.presentation.settings.MobileSettingsManager
import com.example.sportapp.presentation.livetracking.LiveSessionProtocol
import com.example.sportapp.presentation.livetracking.LiveTrackingService
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@AndroidEntryPoint
class SyncService : WearableListenerService() {

    @Inject lateinit var workoutDefinitionDao: WorkoutDefinitionDao
    @Inject lateinit var syncManager: WorkoutDefinitionSyncManager
    @Inject lateinit var syncStatusManager: SyncStatusManager
    @Inject lateinit var mobileSettingsManager: MobileSettingsManager
    @Inject lateinit var featureFlagProvider: FeatureFlagProvider
    
    private val gson = Gson()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onMessageReceived(messageEvent: MessageEvent) {
        when (messageEvent.path) {
            "/request_definitions" -> {
                Log.d("SyncService", "Request for definitions received from wear")
                scope.launch {
                    val definitions = workoutDefinitionDao.getAllDefinitionsOnce()
                    syncManager.syncDefinitions(definitions)
                }
            }
            "/sync_status" -> {
                val status = String(messageEvent.data)
                Log.d("SyncService", "Sync status received: $status")
                syncStatusManager.setSyncing(status == "STARTED")
            }
        }
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        Log.d("SyncService", "onDataChanged: Received ${dataEvents.count} events")
        dataEvents.forEach { event ->
            if (event.type == DataEvent.TYPE_CHANGED) {
                val path = event.dataItem.uri.path ?: return@forEach
                
                if (path.startsWith("/db_workouts/")) {
                    val dataMapItem = DataMapItem.fromDataItem(event.dataItem)
                    if (dataMapItem.dataMap.getAsset("workout_asset") == null) return@forEach
                    val uriString = event.dataItem.uri.toString()
                    val wearId = path.substringAfter("/db_workouts/").toLongOrNull() ?: -1L
                    enqueueWearWorkoutSync(uriString, wearId, event.dataItem.uri.host ?: "wear")
                } else if (path == "/wear_settings") {
                     val dataMapItem = DataMapItem.fromDataItem(event.dataItem)
                     val json = dataMapItem.dataMap.getString("settings_json") ?: return@forEach
                     Log.d("SyncService", "Received wear settings update")
                     scope.launch {
                         try {
                             // Wearable sends UserSettings which contains healthData
                             val type = object : TypeToken<Map<String, Any>>() {}.type
                             val wearSettings: Map<String, Any> = gson.fromJson(json, type)
                             val healthDataMap = wearSettings["healthData"]

                             if (healthDataMap != null) {
                                 val healthDataJson = gson.toJson(healthDataMap)
                                 val incomingHealthData = gson.fromJson(healthDataJson, com.example.sportapp.presentation.settings.HealthData::class.java)
                                 
                                 val currentSettings = mobileSettingsManager.settingsFlow.first()
                                 if (currentSettings.healthData != incomingHealthData) {
                                     mobileSettingsManager.saveSettings(currentSettings.copy(healthData = incomingHealthData))
                                     Log.d("SyncService", "Updated mobile health data from wear sync")
                                 }
                             }
                         } catch (e: Exception) {
                             Log.e("SyncService", "Failed to process wear settings sync", e)
                         }
                     }
                } else if (path == "/workout_data") {
                    if (!featureFlagProvider.isLiveTrackingEnabled) return@forEach
                    val dataMap = DataMapItem.fromDataItem(event.dataItem).dataMap
                    val status = dataMap.getString("status")
                    val isFinishedOnWatch = dataMap.getBoolean("isFinished", false) ||
                        status == LiveSessionProtocol.STATUS_FINISHED
                    if (isFinishedOnWatch) {
                        Log.d("SyncService", "Detected workout finished on watch via /workout_data in background, stopping LiveTrackingService")
                        stopService(Intent(this, LiveTrackingService::class.java))
                    } else if (LiveTrackingService.isServiceRunning()) {
                        when (status) {
                            "PAUSED" -> runCatching {
                                startService(Intent(this, LiveTrackingService::class.java).apply {
                                    action = LiveTrackingService.ACTION_PAUSE
                                })
                            }.onFailure { Log.w("SyncService", "Failed to pause LiveTrackingService", it) }
                            "ACTIVE" -> runCatching {
                                startService(Intent(this, LiveTrackingService::class.java).apply {
                                    action = LiveTrackingService.ACTION_RESUME
                                })
                            }.onFailure { Log.w("SyncService", "Failed to resume LiveTrackingService", it) }
                        }
                    }
                }
            }
        }
    }

    private fun enqueueWearWorkoutSync(dataItemUri: String, wearId: Long, hostNode: String) {
        val request = OneTimeWorkRequestBuilder<WearWorkoutSyncWorker>()
            .setInputData(
                workDataOf(
                    WearWorkoutSyncWorker.KEY_DATA_ITEM_URI to dataItemUri,
                    WearWorkoutSyncWorker.KEY_WEAR_WORKOUT_ID to wearId
                )
            )
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                WorkRequest.MIN_BACKOFF_MILLIS,
                TimeUnit.MILLISECONDS
            )
            .addTag("WearWorkoutSync_$wearId")
            .build()

        WorkManager.getInstance(this).enqueueUniqueWork(
            "wear_workout_sync_${hostNode}_$wearId",
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

internal fun shouldAutoExportToHealthConnect(autoExportSetting: Boolean, flags: AppFeatureFlags): Boolean {
    return autoExportSetting && flags.isHealthConnectEnabled
}

internal fun shouldAutoExportToStrava(autoExportSetting: Boolean, flags: AppFeatureFlags): Boolean {
    return autoExportSetting && flags.isStravaEnabled
}