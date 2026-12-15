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
}
