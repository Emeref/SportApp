package com.example.sportapp.presentation.workout

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import com.example.sportapp.data.db.WorkoutDao
import com.example.sportapp.presentation.settings.SettingsManager
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import com.google.gson.Gson
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DataLayerManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val workoutDao: WorkoutDao,
    private val settingsManager: SettingsManager
) {
    private val gson = Gson()
    private val messageClient by lazy { Wearable.getMessageClient(context) }

    private suspend fun sendSyncStatus(status: String) {
        try {
            val nodes = PhoneNodeResolver.resolveReachablePhoneNodes(context)
            nodes.forEach { node ->
                messageClient.sendMessage(node.id, "/sync_status", status.toByteArray()).await()
            }
        } catch (e: Exception) {
            Log.e("DataLayerManager", "Failed to send sync status: $status", e)
        }
    }

    suspend fun syncAll() {
        Log.d("DataLayerManager", "syncAll: Starting full sync...")
        sendSyncStatus("STARTED")
        try {
            syncActivities()
            syncSettings()
            requestDefinitionsSync()
        } finally {
            sendSyncStatus("FINISHED")
            Log.d("DataLayerManager", "syncAll: Full sync finished")
        }
    }

    suspend fun syncActivities() {
        Log.d("DataLayerManager", "syncActivities: Starting database sync (only unsynced, awaiting phone ACK)...")
        val dataClient = Wearable.getDataClient(context)
        val syncDir = File(context.cacheDir, "sync_assets").apply { mkdirs() }

        // Pobieramy tylko te treningi, które nie zostały jeszcze potwierdzone przez telefon
        val workouts = workoutDao.getUnsyncedWorkouts()

        workouts.forEach { workout ->
            val tempFile = File(syncDir, "workout_${workout.id}_${System.currentTimeMillis()}.json")
            var pfd: ParcelFileDescriptor? = null
            try {
                val points = workoutDao.getPointsForWorkout(workout.id)
                FileOutputStream(tempFile).buffered().use { out ->
                    WorkoutAssetStreamingCodec.writeWorkoutToStream(out, workout, points)
                }
                pfd = ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY)
                val asset = Asset.createFromFd(pfd)

                val request = PutDataMapRequest.create("/db_workouts/${workout.id}").apply {
                    dataMap.putAsset("workout_asset", asset)
                    dataMap.putLong("wearWorkoutId", workout.id)
                    dataMap.putLong("startTime", workout.startTime)
                    dataMap.putString("activityName", workout.activityName)
                    dataMap.putLong("timestamp", System.currentTimeMillis())
                }.asPutDataRequest().setUrgent()

                dataClient.putDataItem(request).await()

                // NIE oznaczamy jako isSynced = 1 przed odebraniem /workout_sync_ack z telefonu!
                Log.d("DataLayerManager", "Uploaded workout ID ${workout.id} to DataLayer; awaiting ACK from phone")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("DataLayerManager", "Error uploading workout ID: ${workout.id}", e)
            } finally {
                runCatching { pfd?.close() }
                runCatching { if (tempFile.exists()) tempFile.delete() }
            }
        }
    }

    suspend fun syncSettings() {
        try {
            val settings = settingsManager.settingsFlow.first()
            val request = PutDataMapRequest.create("/wear_settings").apply {
                dataMap.putString("settings_json", gson.toJson(settings))
                dataMap.putLong("timestamp", System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()
            
            Wearable.getDataClient(context).putDataItem(request).await()
            Log.d("DataLayerManager", "Successfully synced wear settings to mobile")
        } catch (e: Exception) {
            Log.e("DataLayerManager", "Failed to sync wear settings", e)
        }
    }

    suspend fun requestDefinitionsSync() {
        try {
            val nodes = PhoneNodeResolver.resolveReachablePhoneNodes(context)
            nodes.forEach { node ->
                messageClient.sendMessage(node.id, "/request_definitions", null).await()
            }
            Log.d("DataLayerManager", "Requested definitions sync from ${nodes.size} nodes")
        } catch (e: Exception) {
            Log.e("DataLayerManager", "Failed to request definitions sync", e)
        }
    }

    suspend fun acknowledgeWorkoutSynced(
        wearWorkoutId: Long,
        startTime: Long = 0L,
        activityName: String? = null,
        ackDataItemUri: Uri? = null
    ) {
        markWorkoutSyncedInDb(workoutDao, wearWorkoutId, startTime, activityName)
        val dataClient = Wearable.getDataClient(context)
        if (wearWorkoutId > 0L) {
            runCatching {
                val ownWorkoutUri = PutDataRequest.create("/db_workouts/$wearWorkoutId").uri
                dataClient.deleteDataItems(ownWorkoutUri, DataClient.FILTER_LITERAL).await()
            }.onFailure {
                Log.w("DataLayerManager", "Failed to clean up /db_workouts/$wearWorkoutId", it)
            }
        }
        if (ackDataItemUri != null) {
            runCatching {
                dataClient.deleteDataItems(ackDataItemUri).await()
            }.onFailure {
                Log.w("DataLayerManager", "Failed to clean up ACK DataItem $ackDataItemUri", it)
            }
        }
        Log.d("DataLayerManager", "Confirmed ACK and marked synced: wearId=$wearWorkoutId, name=$activityName")
    }

    companion object {
        internal suspend fun markWorkoutSyncedInDb(
            workoutDao: WorkoutDao,
            wearWorkoutId: Long,
            startTime: Long = 0L,
            activityName: String? = null
        ) {
            if (startTime > 0L && !activityName.isNullOrBlank()) {
                workoutDao.markAsSyncedByStartTimeAndName(startTime, activityName)
            } else if (wearWorkoutId > 0L) {
                workoutDao.markAsSynced(wearWorkoutId)
            }
        }
    }
}
