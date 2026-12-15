package com.example.sportapp.presentation.workout

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.sportapp.presentation.sensors.WorkoutStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private val Context.activeWorkoutSessionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "active_workout_session"
)

data class PersistedActiveSession(
    val activeWorkoutId: Long = -1L,
    val definitionId: Long = -1L,
    val activityName: String = "",
    val status: WorkoutStatus = WorkoutStatus.IDLE,
    val accumulatedDurationSeconds: Long = 0L,
    val lastCheckpointAt: Long = 0L
) {
    val hasActiveWorkout: Boolean
        get() = activeWorkoutId > 0L && status != WorkoutStatus.IDLE
}

interface ActiveSessionStorage {
    suspend fun readSession(): PersistedActiveSession
    suspend fun saveCheckpoint(
        workoutId: Long,
        definitionId: Long,
        activityName: String,
        status: WorkoutStatus,
        accumulatedDurationSeconds: Long,
        checkpointTimeMillis: Long = System.currentTimeMillis()
    )
    suspend fun clearSession()
}

@Singleton
class ActiveWorkoutSessionStore @Inject constructor(
    @ApplicationContext private val context: Context
) : ActiveSessionStorage {

    companion object {
        private val KEY_ACTIVE_WORKOUT_ID = longPreferencesKey("active_workout_id")
        private val KEY_DEFINITION_ID = longPreferencesKey("definition_id")
        private val KEY_ACTIVITY_NAME = stringPreferencesKey("activity_name")
        private val KEY_STATUS = stringPreferencesKey("status")
        private val KEY_ACCUMULATED_DURATION_SEC = longPreferencesKey("accumulated_duration_sec")
        private val KEY_LAST_CHECKPOINT_AT = longPreferencesKey("last_checkpoint_at")
    }

    override suspend fun readSession(): PersistedActiveSession {
        val prefs = context.activeWorkoutSessionDataStore.data
            .catch { e ->
                if (e is IOException) emit(emptyPreferences()) else throw e
            }
            .first()

        val statusStr = prefs[KEY_STATUS]
        val parsedStatus = statusStr?.let {
            runCatching { WorkoutStatus.valueOf(it) }.getOrNull()
        } ?: WorkoutStatus.IDLE

        return PersistedActiveSession(
            activeWorkoutId = prefs[KEY_ACTIVE_WORKOUT_ID] ?: -1L,
            definitionId = prefs[KEY_DEFINITION_ID] ?: -1L,
            activityName = prefs[KEY_ACTIVITY_NAME] ?: "",
            status = parsedStatus,
            accumulatedDurationSeconds = prefs[KEY_ACCUMULATED_DURATION_SEC] ?: 0L,
            lastCheckpointAt = prefs[KEY_LAST_CHECKPOINT_AT] ?: 0L
        )
    }

    override suspend fun saveCheckpoint(
        workoutId: Long,
        definitionId: Long,
        activityName: String,
        status: WorkoutStatus,
        accumulatedDurationSeconds: Long,
        checkpointTimeMillis: Long
    ) {
        context.activeWorkoutSessionDataStore.edit { prefs ->
            prefs[KEY_ACTIVE_WORKOUT_ID] = workoutId
            prefs[KEY_DEFINITION_ID] = definitionId
            prefs[KEY_ACTIVITY_NAME] = activityName
            prefs[KEY_STATUS] = status.name
            prefs[KEY_ACCUMULATED_DURATION_SEC] = accumulatedDurationSeconds
            prefs[KEY_LAST_CHECKPOINT_AT] = checkpointTimeMillis
        }
    }

    override suspend fun clearSession() {
        context.activeWorkoutSessionDataStore.edit { prefs ->
            prefs.clear()
        }
    }
}
