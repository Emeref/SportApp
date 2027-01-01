package com.example.sportapp.data

import android.content.Context
import android.util.Log
import androidx.annotation.Keep
import com.example.sportapp.data.db.WorkoutDao
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.presentation.phoneworkout.PhoneActiveSessionStore
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

@Keep
data class WorkoutSummarySyncDto(
    @SerializedName("activityName") val activityName: String,
    @SerializedName("baseType") val baseType: String,
    @SerializedName("startTime") val startTime: Long,
    @SerializedName("durationFormatted") val durationFormatted: String,
    @SerializedName("durationSeconds") val durationSeconds: Long,
    @SerializedName("steps") val steps: Int? = null,
    @SerializedName("distanceSteps") val distanceSteps: Double? = null,
    @SerializedName("distanceGps") val distanceGps: Double? = null,
    @SerializedName("avgSpeedSteps") val avgSpeedSteps: Double? = null,
    @SerializedName("avgSpeedGps") val avgSpeedGps: Double? = null,
    @SerializedName("totalAscent") val totalAscent: Double? = null,
    @SerializedName("totalDescent") val totalDescent: Double? = null,
    @SerializedName("avgBpm") val avgBpm: Double? = null,
    @SerializedName("maxBpm") val maxBpm: Int? = null,
    @SerializedName("totalCalories") val totalCalories: Double? = null,
    @SerializedName("maxCalorieMin") val maxCalorieMin: Double? = null,
    @SerializedName("avgPace") val avgPace: Double? = null,
    @SerializedName("maxSpeed") val maxSpeed: Double? = null,
    @SerializedName("maxAltitude") val maxAltitude: Double? = null,
    @SerializedName("minAltitude") val minAltitude: Double? = null,
    @SerializedName("avgStepLength") val avgStepLength: Double? = null,
    @SerializedName("avgCadence") val avgCadence: Double? = null,
    @SerializedName("maxCadence") val maxCadence: Double? = null,
    @SerializedName("maxPressure") val maxPressure: Double? = null,
    @SerializedName("minPressure") val minPressure: Double? = null,
    @SerializedName("bestPace1km") val bestPace1km: Double? = null,
    @SerializedName("autoLapDistance") val autoLapDistance: Double? = null,
    @SerializedName("isIndoor") val isIndoor: Boolean = false
)

/**
 * Wysyła lekkie podsumowania treningów nagranych na telefonie (`WorkoutEntity` bez `workout_points`)
 * do zegarka przez Wear Data Layer (`/mobile_workout_summaries/<startTime>`).
 * Dzięki trwałości DataItem podsumowanie dotrze automatycznie także wtedy, gdy zegarek połączy się później.
 */
@Singleton
class MobileWorkoutSummarySyncManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val workoutDao: WorkoutDao,
    private val activeSessionStore: PhoneActiveSessionStore
) {
    private val gson = Gson()
    private val dataClient by lazy { Wearable.getDataClient(context) }

    /**
     * Kolejkuje trening nagrany na telefonie (wyłącznie z [PhoneWorkoutService] / crash recovery)
     * i natychmiast próbuje opublikować jego lekkie podsumowanie do zegarka.
     */
    suspend fun enqueueAndSyncWorkoutSummary(workout: WorkoutEntity): Boolean {
        if (!workout.isFinished || workout.startTime <= 0L) return false
        if (workout.id > 0L) {
            activeSessionStore.enqueuePendingSummaryWorkoutId(workout.id)
        }
        return syncWorkoutSummary(workout)
    }

    suspend fun syncWorkoutSummary(workout: WorkoutEntity): Boolean {
        if (!workout.isFinished || workout.startTime <= 0L) return false
        return try {
            val dto = toDto(workout)
            val json = gson.toJson(dto)
            val request = PutDataMapRequest.create("$PATH_PREFIX${workout.startTime}").apply {
                dataMap.putString(KEY_SUMMARY_JSON, json)
                dataMap.putLong(KEY_TIMESTAMP, System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()

            dataClient.putDataItem(request).await()
            if (workout.id > 0L) {
                if (!workout.isSynced) {
                    workoutDao.markWorkoutSynced(workout.id)
                }
                activeSessionStore.removePendingSummaryWorkoutId(workout.id)
            }
            Log.d(TAG, "Published mobile workout summary to DataLayer: ${workout.activityName} (${workout.startTime})")
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to publish mobile workout summary ${workout.id} to DataLayer", e)
            false
        }
    }

    /**
     * Ponawia synchronizację WYŁĄCZNIE zaległych treningów nagranych przez telefon
     * (nigdy nie rusza historycznych importów GPX/.SAE ani starych rekordów sprzed migracji).
     */
    suspend fun syncPendingMobileWorkouts(): Int {
        val pendingIds = activeSessionStore.getPendingSummaryWorkoutIds()
        var syncedCount = 0
        for (workoutId in pendingIds) {
            val workout = workoutDao.getWorkoutById(workoutId)
            if (workout == null || !workout.isFinished || workout.isSynced) {
                activeSessionStore.removePendingSummaryWorkoutId(workoutId)
                continue
            }
            if (syncWorkoutSummary(workout)) {
                syncedCount++
            }
        }
        return syncedCount
    }

    companion object {
        private const val TAG = "MobileSummarySync"
        const val PATH_PREFIX = "/mobile_workout_summaries/"
        const val KEY_SUMMARY_JSON = "summary_json"
        const val KEY_TIMESTAMP = "timestamp"

        private fun Double?.finiteOrNull(): Double? = this?.takeIf { it.isFinite() }

        fun toDto(workout: WorkoutEntity): WorkoutSummarySyncDto = WorkoutSummarySyncDto(
            activityName = workout.activityName,
            baseType = workout.baseType,
            startTime = workout.startTime,
            durationFormatted = workout.durationFormatted,
            durationSeconds = workout.durationSeconds,
            steps = workout.steps,
            distanceSteps = workout.distanceSteps.finiteOrNull(),
            distanceGps = workout.distanceGps.finiteOrNull(),
            avgSpeedSteps = workout.avgSpeedSteps.finiteOrNull(),
            avgSpeedGps = workout.avgSpeedGps.finiteOrNull(),
            totalAscent = workout.totalAscent.finiteOrNull(),
            totalDescent = workout.totalDescent.finiteOrNull(),
            avgBpm = workout.avgBpm.finiteOrNull(),
            maxBpm = workout.maxBpm,
            totalCalories = workout.totalCalories.finiteOrNull(),
            maxCalorieMin = workout.maxCalorieMin.finiteOrNull(),
            avgPace = workout.avgPace.finiteOrNull(),
            maxSpeed = workout.maxSpeed.finiteOrNull(),
            maxAltitude = workout.maxAltitude.finiteOrNull(),
            minAltitude = workout.minAltitude.finiteOrNull(),
            avgStepLength = workout.avgStepLength.finiteOrNull(),
            avgCadence = workout.avgCadence.finiteOrNull(),
            maxCadence = workout.maxCadence.finiteOrNull(),
            maxPressure = workout.maxPressure.finiteOrNull(),
            minPressure = workout.minPressure.finiteOrNull(),
            bestPace1km = workout.bestPace1km.finiteOrNull(),
            autoLapDistance = workout.autoLapDistance.finiteOrNull(),
            isIndoor = workout.isIndoor
        )
    }
}
