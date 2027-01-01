package com.example.sportapp.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkoutDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWorkout(workout: WorkoutEntity): Long

    @Update
    suspend fun updateWorkout(workout: WorkoutEntity)

    @Query("SELECT * FROM workouts ORDER BY startTime DESC")
    fun getAllWorkouts(): Flow<List<WorkoutEntity>>

    @Query("SELECT * FROM workouts WHERE isFinished = 1 ORDER BY startTime DESC")
    suspend fun getAllFinishedWorkoutsOnce(): List<WorkoutEntity>

    @Query("SELECT * FROM workouts WHERE id = :id")
    suspend fun getWorkoutById(id: Long): WorkoutEntity?

    @Delete
    suspend fun deleteWorkout(workout: WorkoutEntity)

    @Query("DELETE FROM workouts WHERE id = :id")
    suspend fun deleteWorkoutById(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPoint(point: WorkoutPointEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPoints(points: List<WorkoutPointEntity>)

    @Query("SELECT * FROM workout_points WHERE workoutId = :workoutId ORDER BY id ASC")
    suspend fun getPointsForWorkout(workoutId: Long): List<WorkoutPointEntity>

    @Query("DELETE FROM workout_points WHERE workoutId = :workoutId")
    suspend fun deletePointsForWorkout(workoutId: Long)
    
    @Query("SELECT * FROM workouts WHERE startTime >= :since")
    suspend fun getWorkoutsSince(since: Long): List<WorkoutEntity>

    @Query("SELECT * FROM workouts WHERE isSynced = 0 AND isFinished = 1")
    suspend fun getUnsyncedWorkouts(): List<WorkoutEntity>

    @Query("UPDATE workouts SET isSynced = 1 WHERE id = :id")
    suspend fun markAsSynced(id: Long)

    @Query("SELECT MAX(id) FROM workouts")
    suspend fun getMaxId(): Long?

    @Transaction
    suspend fun deleteWorkoutWithPoints(id: Long) {
        deletePointsForWorkout(id)
        deleteWorkoutById(id)
    }

    @Query("SELECT * FROM workouts WHERE isFinished = 0 ORDER BY startTime ASC")
    suspend fun getUnfinishedWorkouts(): List<WorkoutEntity>

    @Query("UPDATE workouts SET isSynced = 1 WHERE startTime = :startTime AND activityName = :activityName")
    suspend fun markAsSyncedByStartTimeAndName(startTime: Long, activityName: String)

    @Query("SELECT * FROM workouts WHERE startTime = :startTime AND activityName = :activityName")
    suspend fun getWorkoutsByStartTimeAndName(startTime: Long, activityName: String): List<WorkoutEntity>

    @Query("SELECT * FROM workouts WHERE startTime = :startTime")
    suspend fun getWorkoutsByStartTime(startTime: Long): List<WorkoutEntity>

    @Transaction
    suspend fun deleteWorkoutsMatchingRemote(
        workoutId: Long,
        startTime: Long,
        activityName: String?
    ): Int {
        val matches = when {
            startTime > 0L && !activityName.isNullOrBlank() -> getWorkoutsByStartTimeAndName(startTime, activityName)
            startTime > 0L -> getWorkoutsByStartTime(startTime)
            workoutId > 0L -> listOfNotNull(getWorkoutById(workoutId))
            else -> emptyList()
        }
        matches.forEach { match ->
            deleteWorkoutWithPoints(match.id)
        }
        return matches.size
    }

    @Query("UPDATE workouts SET totalAscent = :totalAscent, totalDescent = :totalDescent, maxAltitude = :maxAltitude, minAltitude = :minAltitude WHERE id = :id")
    suspend fun updateWorkoutElevationFields(
        id: Long,
        totalAscent: Double?,
        totalDescent: Double?,
        maxAltitude: Double?,
        minAltitude: Double?
    ): Int

    @Transaction
    suspend fun updateWorkoutElevationWithPoints(
        workout: WorkoutEntity,
        updatedPoints: List<WorkoutPointEntity>
    ): Boolean {
        val updatedRows = updateWorkoutElevationFields(
            id = workout.id,
            totalAscent = workout.totalAscent,
            totalDescent = workout.totalDescent,
            maxAltitude = workout.maxAltitude,
            minAltitude = workout.minAltitude
        )
        if (updatedRows == 0) return false
        if (updatedPoints.isNotEmpty()) {
            insertPoints(updatedPoints)
        }
        return true
    }

    @Transaction
    suspend fun restoreWorkoutBackup(
        originalWorkout: WorkoutEntity,
        originalPoints: List<WorkoutPointEntity>
    ): Boolean {
        val updatedRows = updateWorkoutElevationFields(
            id = originalWorkout.id,
            totalAscent = originalWorkout.totalAscent,
            totalDescent = originalWorkout.totalDescent,
            maxAltitude = originalWorkout.maxAltitude,
            minAltitude = originalWorkout.minAltitude
        )
        if (updatedRows == 0) return false
        deletePointsForWorkout(originalWorkout.id)
        if (originalPoints.isNotEmpty()) {
            insertPoints(originalPoints)
        }
        return true
    }

    /**
     * Zapisuje lub aktualizuje podsumowanie treningu nagranego na telefonie (`:mobile -> :wear`).
     * Inwariant anty-pętlowy: zawsze zapisuje `isSynced = true, isFinished = true`, więc
     * `DataLayerManager.syncActivities()` (`WHERE isSynced = 0`) nigdy nie odeśle go z powrotem.
     */
    @Transaction
    suspend fun upsertMobileSummaryWorkout(incoming: WorkoutEntity): Long {
        val safeSummary = incoming.copy(
            isSynced = true,
            isFinished = true
        )
        val existing = getWorkoutsByStartTimeAndName(safeSummary.startTime, safeSummary.activityName).firstOrNull()
        return if (existing != null) {
            updateWorkout(
                safeSummary.copy(
                    id = existing.id,
                    hcSessionId = existing.hcSessionId ?: safeSummary.hcSessionId,
                    destinationLatitude = existing.destinationLatitude ?: safeSummary.destinationLatitude,
                    destinationLongitude = existing.destinationLongitude ?: safeSummary.destinationLongitude,
                    isIndoor = existing.isIndoor || safeSummary.isIndoor
                )
            )
            existing.id
        } else {
            insertWorkout(safeSummary.copy(id = 0L))
        }
    }
}
