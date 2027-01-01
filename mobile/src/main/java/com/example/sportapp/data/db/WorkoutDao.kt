package com.example.sportapp.data.db

import androidx.annotation.Keep
import androidx.room.*
import com.example.sportapp.data.model.WorkoutLap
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

    @Query("UPDATE workouts SET isSynced = 1 WHERE id = :id")
    suspend fun markWorkoutSynced(id: Long)

    @Transaction
    suspend fun finalizeWorkoutWithLaps(workout: WorkoutEntity, laps: List<WorkoutLap>) {
        updateWorkout(workout)
        if (laps.isNotEmpty()) {
            updateLapsForWorkout(workout.id, laps)
        }
    }

    @Query("SELECT * FROM workouts WHERE id = :id")
    suspend fun getWorkoutById(id: Long): WorkoutEntity?

    @Query("SELECT * FROM workouts WHERE id = :id")
    fun getWorkoutFlowById(id: Long): Flow<WorkoutEntity?>

    @Delete
    suspend fun deleteWorkout(workout: WorkoutEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPoints(points: List<WorkoutPointEntity>)

    @Query("SELECT * FROM workout_points WHERE workoutId = :workoutId ORDER BY id ASC")
    suspend fun getPointsForWorkout(workoutId: Long): List<WorkoutPointEntity>

    @Query("SELECT * FROM workout_points WHERE workoutId = :workoutId ORDER BY id ASC")
    fun getPointsFlowForWorkout(workoutId: Long): Flow<List<WorkoutPointEntity>>
    
    @Query("SELECT * FROM workouts WHERE startTime >= :since")
    suspend fun getWorkoutsSince(since: Long): List<WorkoutEntity>

    @Query("DELETE FROM workout_points WHERE workoutId = :workoutId")
    suspend fun deletePointsForWorkout(workoutId: Long)

    @Query("DELETE FROM workout_points WHERE workoutId = :workoutId AND id NOT BETWEEN :startId AND :endId")
    suspend fun deletePointsOutsideRange(workoutId: Long, startId: Long, endId: Long)

    @Transaction
    suspend fun trimWorkout(workout: WorkoutEntity, startId: Long, endId: Long, updatedPoints: List<WorkoutPointEntity>) {
        deletePointsOutsideRange(workout.id, startId, endId)
        insertPoints(updatedPoints)
        updateWorkout(workout)
    }

    @Query("SELECT MAX(speedGps) FROM workout_points WHERE workoutId = :workoutId")
    suspend fun getMaxSpeedGps(workoutId: Long): Double?

    @Query("SELECT MAX(speedSteps) FROM workout_points WHERE workoutId = :workoutId")
    suspend fun getMaxSpeedSteps(workoutId: Long): Double?

    @Query("SELECT MAX(distanceGps) FROM workout_points WHERE workoutId = :workoutId")
    suspend fun getMaxDistanceGps(workoutId: Long): Double?

    @Query("SELECT MAX(distanceSteps) FROM workout_points WHERE workoutId = :workoutId")
    suspend fun getMaxDistanceSteps(workoutId: Long): Double?

    @Query("SELECT MAX(steps) FROM workout_points WHERE workoutId = :workoutId")
    suspend fun getMaxSteps(workoutId: Long): Int?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLaps(laps: List<WorkoutLap>)

    @Query("SELECT * FROM workout_laps WHERE workoutId = :workoutId ORDER BY lapNumber ASC")
    suspend fun getLapsForWorkout(workoutId: Long): List<WorkoutLap>

    @Query("SELECT * FROM workout_laps WHERE workoutId = :workoutId ORDER BY lapNumber ASC")
    fun getLapsFlowForWorkout(workoutId: Long): Flow<List<WorkoutLap>>

    @Query("DELETE FROM workout_laps WHERE workoutId = :workoutId")
    suspend fun deleteLapsForWorkout(workoutId: Long)

    @Transaction
    suspend fun updateLapsForWorkout(workoutId: Long, laps: List<WorkoutLap>) {
        deleteLapsForWorkout(workoutId)
        insertLaps(laps)
    }

    @Query("SELECT EXISTS(SELECT 1 FROM workouts WHERE hc_session_id = :hcSessionId LIMIT 1)")
    suspend fun existsByHCSessionId(hcSessionId: String): Boolean

    @Query("UPDATE workouts SET hc_session_id = :hcSessionId WHERE id = :activityId")
    suspend fun updateHCSessionId(activityId: Long, hcSessionId: String)

    @Query("UPDATE workouts SET isExportedToStrava = :isExported WHERE id = :activityId")
    suspend fun updateStravaExportStatus(activityId: Long, isExported: Boolean)

    @Query("SELECT EXISTS(SELECT 1 FROM workouts WHERE id = :activityId AND hc_session_id IS NOT NULL)")
    suspend fun isExportedToHC(activityId: Long): Boolean

    @Query("""
        SELECT * FROM workouts 
        WHERE isFinished = 1 
        AND id NOT IN (SELECT localRecordId FROM sync_metadata WHERE stravaUploadId IS NOT NULL)
        AND isExportedToStrava = 0
    """)
    suspend fun getWorkoutsToStravaSync(): List<WorkoutEntity>

    @Query("SELECT MAX(id) FROM workouts")
    suspend fun getMaxId(): Long?

    @Query("SELECT EXISTS(SELECT 1 FROM workouts WHERE id = :id LIMIT 1)")
    suspend fun existsById(id: Long): Boolean

    @Transaction
    suspend fun deleteWorkoutWithAllData(workout: WorkoutEntity) {
        deletePointsForWorkout(workout.id)
        deleteLapsForWorkout(workout.id)
        deleteWorkout(workout)
    }

    @Transaction
    suspend fun updateWorkoutWithPoints(workout: WorkoutEntity, points: List<WorkoutPointEntity>) {
        insertWorkout(workout) // OnConflictStrategy.REPLACE zajmie się aktualizacją
        deletePointsForWorkout(workout.id)
        insertPoints(points)
    }

    @Transaction
    suspend fun insertWorkoutWithPointsAndLaps(
        workout: WorkoutEntity,
        points: List<WorkoutPointEntity>,
        laps: List<WorkoutLap>
    ): Long {
        val workoutId = insertWorkout(workout)
        if (points.isNotEmpty()) {
            insertPoints(points.map { it.copy(workoutId = workoutId) })
        }
        if (laps.isNotEmpty()) {
            insertLaps(laps.map { it.copy(workoutId = workoutId) })
        }
        return workoutId
    }

    @Query("SELECT * FROM workouts WHERE startTime = :startTime AND activityName = :activityName LIMIT 1")
    suspend fun getWorkoutByStartTimeAndName(startTime: Long, activityName: String): WorkoutEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertWorkoutAbortOnConflict(workout: WorkoutEntity): Long

    @Transaction
    suspend fun upsertSyncedWorkoutPreservingRelations(
        incoming: WorkoutEntity,
        points: List<WorkoutPointEntity>,
        generatedLapsProvider: (Long, List<WorkoutPointEntity>) -> List<WorkoutLap>?
    ): Long {
        val existing = getWorkoutByStartTimeAndName(incoming.startTime, incoming.activityName)
        return if (existing != null) {
            val localId = existing.id
            val merged = incoming.copy(
                id = localId,
                autoLapDistance = incoming.autoLapDistance ?: existing.autoLapDistance,
                hcSessionId = existing.hcSessionId ?: incoming.hcSessionId,
                isExportedToStrava = existing.isExportedToStrava || incoming.isExportedToStrava,
                isIndoor = incoming.isIndoor || existing.isIndoor,
                isSynced = true
            )
            // Pure SQL UPDATE avoids ON DELETE CASCADE on workout_laps
            updateWorkout(merged)
            deletePointsForWorkout(localId)
            val mappedPoints = points.map { it.copy(id = 0, workoutId = localId) }
            if (mappedPoints.isNotEmpty()) {
                insertPoints(mappedPoints)
            }
            val generatedLaps = generatedLapsProvider(localId, mappedPoints)
            if (generatedLaps != null) {
                updateLapsForWorkout(localId, generatedLaps)
            }
            localId
        } else {
            val canKeepWearId = incoming.id > 0L && !existsById(incoming.id)
            val toInsert = if (canKeepWearId) {
                incoming.copy(isSynced = true)
            } else {
                incoming.copy(id = 0L, isSynced = true)
            }
            val localId = insertWorkoutAbortOnConflict(toInsert)
            val mappedPoints = points.map { it.copy(id = 0, workoutId = localId) }
            if (mappedPoints.isNotEmpty()) {
                insertPoints(mappedPoints)
            }
            val generatedLaps = generatedLapsProvider(localId, mappedPoints)
            if (!generatedLaps.isNullOrEmpty()) {
                insertLaps(generatedLaps)
            }
            localId
        }
    }

    @Transaction
    suspend fun trimWorkoutWithLaps(
        workout: WorkoutEntity,
        startId: Long,
        endId: Long,
        updatedPoints: List<WorkoutPointEntity>,
        updatedLaps: List<WorkoutLap>
    ) {
        deletePointsOutsideRange(workout.id, startId, endId)
        insertPoints(updatedPoints)
        updateWorkout(workout)
        updateLapsForWorkout(workout.id, updatedLaps)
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
    suspend fun updateWorkoutElevationWithPointsAndLaps(
        workout: WorkoutEntity,
        updatedPoints: List<WorkoutPointEntity>,
        updatedLaps: List<WorkoutLap>?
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
        if (updatedLaps != null) {
            updateLapsForWorkout(workout.id, updatedLaps)
        }
        return true
    }

    @Transaction
    suspend fun restoreWorkoutBackup(
        originalWorkout: WorkoutEntity,
        originalPoints: List<WorkoutPointEntity>,
        originalLaps: List<WorkoutLap>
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
        deleteLapsForWorkout(originalWorkout.id)
        if (originalLaps.isNotEmpty()) {
            insertLaps(originalLaps)
        }
        return true
    }

    @Query("""
        SELECT
            COUNT(*) AS count,
            COALESCE(SUM(durationSeconds), 0) AS totalDuration,
            COALESCE(SUM(distanceGps), 0.0) AS totalDistanceGps,
            COALESCE(SUM(distanceSteps), 0.0) AS totalDistanceSteps,
            COALESCE(SUM(totalCalories), 0.0) AS totalCalories,
            COALESCE(SUM(steps), 0) AS totalSteps,
            COALESCE(SUM(totalAscent), 0.0) AS totalAscent,
            COALESCE(SUM(totalDescent), 0.0) AS totalDescent,
            COALESCE(AVG(avgBpm), 0.0) AS avgBpm,
            COALESCE(AVG(avgCadence), 0.0) AS avgCadence,
            COALESCE(MAX(maxSpeed), 0.0) AS maxSpeed,
            COALESCE(MAX(maxAltitude), 0.0) AS maxAltitude,
            COALESCE(MAX(totalAscent), 0.0) AS maxElevationGain,
            COALESCE(MAX(COALESCE(distanceGps, 0.0) + COALESCE(distanceSteps, 0.0)), 0.0) AS maxDistance,
            COALESCE(MAX(durationSeconds), 0) AS maxDuration,
            COALESCE(MAX(totalCalories), 0.0) AS maxCalories,
            COALESCE(MAX(avgCadence), 0.0) AS maxAvgCadence,
            COALESCE(MAX(
                CASE WHEN durationSeconds >= 1800 THEN
                    ((COALESCE(distanceGps, 0.0) + COALESCE(distanceSteps, 0.0)) / 1000.0) / (durationSeconds / 3600.0)
                ELSE NULL END
            ), 0.0) AS maxAvgSpeed
        FROM workouts
        WHERE startTime >= :since
    """)
    suspend fun getPeriodStatsAggregate(since: Long): PeriodStatsAggregate

    @Query("""
        SELECT
            COUNT(*) AS count,
            COALESCE(SUM(durationSeconds), 0) AS totalDuration,
            COALESCE(SUM(distanceGps), 0.0) AS totalDistanceGps,
            COALESCE(SUM(distanceSteps), 0.0) AS totalDistanceSteps,
            COALESCE(SUM(totalCalories), 0.0) AS totalCalories,
            COALESCE(SUM(steps), 0) AS totalSteps,
            COALESCE(SUM(totalAscent), 0.0) AS totalAscent,
            COALESCE(SUM(totalDescent), 0.0) AS totalDescent,
            COALESCE(AVG(avgBpm), 0.0) AS avgBpm,
            COALESCE(AVG(avgCadence), 0.0) AS avgCadence,
            COALESCE(MAX(maxSpeed), 0.0) AS maxSpeed,
            COALESCE(MAX(maxAltitude), 0.0) AS maxAltitude,
            COALESCE(MAX(totalAscent), 0.0) AS maxElevationGain,
            COALESCE(MAX(COALESCE(distanceGps, 0.0) + COALESCE(distanceSteps, 0.0)), 0.0) AS maxDistance,
            COALESCE(MAX(durationSeconds), 0) AS maxDuration,
            COALESCE(MAX(totalCalories), 0.0) AS maxCalories,
            COALESCE(MAX(avgCadence), 0.0) AS maxAvgCadence,
            COALESCE(MAX(
                CASE WHEN durationSeconds >= 1800 THEN
                    ((COALESCE(distanceGps, 0.0) + COALESCE(distanceSteps, 0.0)) / 1000.0) / (durationSeconds / 3600.0)
                ELSE NULL END
            ), 0.0) AS maxAvgSpeed
        FROM workouts
        WHERE startTime >= :since
    """)
    fun getPeriodStatsAggregateFlow(since: Long): Flow<PeriodStatsAggregate>
}

@Keep
data class PeriodStatsAggregate(
    val count: Int,
    val totalDuration: Long,
    val totalDistanceGps: Double,
    val totalDistanceSteps: Double,
    val totalCalories: Double,
    val totalSteps: Long,
    val totalAscent: Double,
    val totalDescent: Double,
    val avgBpm: Double,
    val avgCadence: Double,
    val maxSpeed: Double,
    val maxAltitude: Double,
    val maxElevationGain: Double,
    val maxDistance: Double,
    val maxDuration: Long,
    val maxCalories: Double,
    val maxAvgCadence: Double,
    val maxAvgSpeed: Double
)
