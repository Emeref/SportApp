package com.example.sportapp.data

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.sportapp.config.FeatureFlagProvider
import com.example.sportapp.data.strava.StravaSyncWorker
import com.example.sportapp.healthconnect.ExerciseExportUseCase
import com.example.sportapp.presentation.settings.MobileSettingsManager
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

@HiltWorker
class WearWorkoutSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val workoutSyncProcessor: WorkoutSyncProcessor,
    private val mobileSettingsManager: MobileSettingsManager,
    private val exerciseExportUseCase: ExerciseExportUseCase,
    private val featureFlagProvider: FeatureFlagProvider
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        const val KEY_DATA_ITEM_URI = "data_item_uri"
        const val KEY_WEAR_WORKOUT_ID = "wear_workout_id"
        const val ACK_MESSAGE_PATH = "/workout_sync_ack"
        const val ACK_DATA_PATH_PREFIX = "/workout_sync_ack/"
    }

    override suspend fun doWork(): Result {
        val uriString = inputData.getString(KEY_DATA_ITEM_URI)
        if (uriString.isNullOrBlank()) {
            return Result.failure()
        }
        val fallbackWearId = inputData.getLong(KEY_WEAR_WORKOUT_ID, -1L)
        val dataItemUri = Uri.parse(uriString)
        val dataClient = Wearable.getDataClient(applicationContext)

        return try {
            val dataItem = runCatching { dataClient.getDataItem(dataItemUri).await() }.getOrNull()
            if (dataItem == null) {
                Log.d("WearWorkoutSyncWorker", "DataItem already processed/deleted: $uriString")
                return Result.success()
            }

            val asset = DataMapItem.fromDataItem(dataItem).dataMap.getAsset("workout_asset")
                ?: return Result.failure()

            val fd = dataClient.getFdForAsset(asset).await()
            val ackInfo = fd.inputStream.use { inputStream ->
                workoutSyncProcessor.processAssetStream(inputStream, fallbackWearId = fallbackWearId)
            }

            Log.d(
                "WearWorkoutSyncWorker",
                "Synced workout '${ackInfo.activityName}' (localId=${ackInfo.localWorkoutId}, wearId=${ackInfo.wearWorkoutId})"
            )

            // 1. Send durable + immediate ACK back to watch BEFORE deleting DataItem
            sendWorkoutSyncAck(ackInfo)

            // 2. Clean up processed incoming DataItem from Play Services cache
            runCatching { dataClient.deleteDataItems(dataItemUri).await() }
                .onFailure { Log.w("WearWorkoutSyncWorker", "Could not delete processed DataItem $dataItemUri", it) }

            // 3. Run post-sync cloud auto-exports (gated by feature flags)
            if (ackInfo.isFinished) {
                val durationOk = ackInfo.durationSeconds >= 60L
                val distanceGpsOk = (ackInfo.distanceGps ?: 0.0) >= 10.0
                if (durationOk && distanceGpsOk) {
                    val settings = mobileSettingsManager.settingsFlow.first()
                    val flags = featureFlagProvider.flags

                    if (shouldAutoExportToHealthConnect(settings.autoExportToHC, flags)) {
                        runCatching { exerciseExportUseCase.exportActivityToHC(ackInfo.localWorkoutId) }
                            .onFailure { Log.e("WearWorkoutSyncWorker", "Auto-export to HC failed", it) }
                    }

                    if (shouldAutoExportToStrava(settings.autoExportToStrava, flags)) {
                        enqueueStravaSync(ackInfo.localWorkoutId)
                    }
                }
            }

            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("WearWorkoutSyncWorker", "Error processing workout asset from $uriString", e)
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    private suspend fun sendWorkoutSyncAck(ackInfo: SyncedWorkoutAckInfo) {
        val wearId = ackInfo.wearWorkoutId
        if (wearId <= 0L) return

        // Immediate online ACK via MessageClient to capable SportApp watch nodes
        runCatching {
            val messageClient = Wearable.getMessageClient(applicationContext)
            val payload = "$wearId|${ackInfo.startTime}|${ackInfo.activityName}".toByteArray(Charsets.UTF_8)
            val nodes = WearNodeResolver.resolveReachableWatchNodes(applicationContext)
            nodes.forEach { node ->
                messageClient.sendMessage(node.id, ACK_MESSAGE_PATH, payload).await()
            }
        }.onFailure {
            Log.w("WearWorkoutSyncWorker", "MessageClient ACK failed (watch may be offline), relying on DataLayer ACK", it)
        }

        // Durable offline-capable ACK via DataClient
        runCatching {
            val request = PutDataMapRequest.create("$ACK_DATA_PATH_PREFIX$wearId").apply {
                dataMap.putLong("wearWorkoutId", wearId)
                dataMap.putLong("startTime", ackInfo.startTime)
                dataMap.putString("activityName", ackInfo.activityName)
                dataMap.putLong("timestamp", System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(applicationContext).putDataItem(request).await()
        }.onFailure {
            Log.e("WearWorkoutSyncWorker", "Failed to publish DataLayer ACK for wearId=$wearId", it)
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
}
