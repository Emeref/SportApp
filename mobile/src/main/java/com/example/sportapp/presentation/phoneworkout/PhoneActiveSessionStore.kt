package com.example.sportapp.presentation.phoneworkout

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

private val Context.phoneActiveSessionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "phone_active_session"
)

data class PersistedPhoneSession(
    val workoutId: Long = -1L,
    val definitionId: Long = -1L,
    val activityName: String = "",
    val baseType: String = "Other",
    val startTime: Long = 0L,
    val status: String = "IDLE",
    val elapsedSeconds: Long = 0L,
    val lastCheckpointMillis: Long = 0L,
    val autoLapDistance: Double? = null,
    val isIndoor: Boolean = false
) {
    val hasActiveSession: Boolean get() = workoutId > 0L && startTime > 0L && status != "IDLE"
}

/**
 * Przechowuje w DataStore lekki checkpoint aktywnej sesji nagrywanej na telefonie,
 * umożliwiając bezpieczne odzyskanie i sfinalizowanie treningu po ubiciu procesu przez system.
 */
@Singleton
class PhoneActiveSessionStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private val KEY_WORKOUT_ID = longPreferencesKey("workout_id")
        private val KEY_DEFINITION_ID = longPreferencesKey("definition_id")
        private val KEY_ACTIVITY_NAME = stringPreferencesKey("activity_name")
        private val KEY_BASE_TYPE = stringPreferencesKey("base_type")
        private val KEY_START_TIME = longPreferencesKey("start_time")
        private val KEY_STATUS = stringPreferencesKey("status")
        private val KEY_ELAPSED_SECONDS = longPreferencesKey("elapsed_seconds")
        private val KEY_LAST_CHECKPOINT = longPreferencesKey("last_checkpoint")
        private val KEY_AUTO_LAP_DISTANCE = doublePreferencesKey("auto_lap_distance")
        private val KEY_IS_INDOOR = booleanPreferencesKey("is_indoor")
        private val KEY_PENDING_SUMMARY_IDS = stringSetPreferencesKey("pending_summary_workout_ids")
    }

    suspend fun saveCheckpoint(session: PersistedPhoneSession) {
        context.phoneActiveSessionDataStore.edit { prefs ->
            prefs[KEY_WORKOUT_ID] = session.workoutId
            prefs[KEY_DEFINITION_ID] = session.definitionId
            prefs[KEY_ACTIVITY_NAME] = session.activityName
            prefs[KEY_BASE_TYPE] = session.baseType
            prefs[KEY_START_TIME] = session.startTime
            prefs[KEY_STATUS] = session.status
            prefs[KEY_ELAPSED_SECONDS] = session.elapsedSeconds
            prefs[KEY_LAST_CHECKPOINT] = session.lastCheckpointMillis
            if (session.autoLapDistance != null) {
                prefs[KEY_AUTO_LAP_DISTANCE] = session.autoLapDistance
            } else {
                prefs.remove(KEY_AUTO_LAP_DISTANCE)
            }
            prefs[KEY_IS_INDOOR] = session.isIndoor
        }
    }

    suspend fun readSession(): PersistedPhoneSession {
        val prefs = context.phoneActiveSessionDataStore.data.first()
        return PersistedPhoneSession(
            workoutId = prefs[KEY_WORKOUT_ID] ?: -1L,
            definitionId = prefs[KEY_DEFINITION_ID] ?: -1L,
            activityName = prefs[KEY_ACTIVITY_NAME] ?: "",
            baseType = prefs[KEY_BASE_TYPE] ?: "Other",
            startTime = prefs[KEY_START_TIME] ?: 0L,
            status = prefs[KEY_STATUS] ?: "IDLE",
            elapsedSeconds = prefs[KEY_ELAPSED_SECONDS] ?: 0L,
            lastCheckpointMillis = prefs[KEY_LAST_CHECKPOINT] ?: 0L,
            autoLapDistance = prefs[KEY_AUTO_LAP_DISTANCE],
            isIndoor = prefs[KEY_IS_INDOOR] ?: false
        )
    }

    suspend fun clear() {
        context.phoneActiveSessionDataStore.edit { prefs ->
            prefs.remove(KEY_WORKOUT_ID)
            prefs.remove(KEY_DEFINITION_ID)
            prefs.remove(KEY_ACTIVITY_NAME)
            prefs.remove(KEY_BASE_TYPE)
            prefs.remove(KEY_START_TIME)
            prefs.remove(KEY_STATUS)
            prefs.remove(KEY_ELAPSED_SECONDS)
            prefs.remove(KEY_LAST_CHECKPOINT)
            prefs.remove(KEY_AUTO_LAP_DISTANCE)
            prefs.remove(KEY_IS_INDOOR)
        }
    }

    suspend fun enqueuePendingSummaryWorkoutId(workoutId: Long) {
        if (workoutId <= 0L) return
        context.phoneActiveSessionDataStore.edit { prefs ->
            val current = prefs[KEY_PENDING_SUMMARY_IDS] ?: emptySet()
            prefs[KEY_PENDING_SUMMARY_IDS] = current + workoutId.toString()
        }
    }

    suspend fun removePendingSummaryWorkoutId(workoutId: Long) {
        if (workoutId <= 0L) return
        context.phoneActiveSessionDataStore.edit { prefs ->
            val current = prefs[KEY_PENDING_SUMMARY_IDS] ?: emptySet()
            val updated = current - workoutId.toString()
            if (updated.isEmpty()) {
                prefs.remove(KEY_PENDING_SUMMARY_IDS)
            } else {
                prefs[KEY_PENDING_SUMMARY_IDS] = updated
            }
        }
    }

    suspend fun getPendingSummaryWorkoutIds(): Set<Long> {
        val prefs = context.phoneActiveSessionDataStore.data.first()
        return (prefs[KEY_PENDING_SUMMARY_IDS] ?: emptySet())
            .mapNotNull { it.toLongOrNull() }
            .filter { it > 0L }
            .toSet()
    }
}
