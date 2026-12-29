package com.example.sportapp.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "live_metric_samples",
    primaryKeys = ["sessionStartTime", "elapsedBucket"]
)
data class LiveMetricSampleEntity(
    val sessionStartTime: Long,
    /** Kubełek czasu aktywnego: elapsedSeconds / 3 (gwarantuje xGcd = 1 w Vico 1.14.0). */
    val elapsedBucket: Int,
    val elapsedSeconds: Long,
    val recordedAtMillis: Long,
    val bpm: Float? = null,
    val speedGps: Float? = null,
    val speedSteps: Float? = null,
    val altitude: Float? = null,
    val stepsMin: Float? = null,
    val calorieMin: Float? = null,
    val calorieSum: Float? = null,
    val distanceGpsMeters: Float? = null,
    val distanceStepsMeters: Float? = null,
    val totalAscentMeters: Float? = null,
    val totalDescentMeters: Float? = null,
    val pressureHpa: Float? = null
)

@Dao
interface LiveMetricSampleDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(sample: LiveMetricSampleEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBackfill(samples: List<LiveMetricSampleEntity>)

    @Query("SELECT * FROM live_metric_samples WHERE sessionStartTime = :sessionStartTime ORDER BY elapsedBucket ASC")
    fun observeSessionSamples(sessionStartTime: Long): Flow<List<LiveMetricSampleEntity>>

    @Query("DELETE FROM live_metric_samples WHERE sessionStartTime != :sessionStartTime")
    suspend fun deleteOtherSessions(sessionStartTime: Long)

    @Query("DELETE FROM live_metric_samples")
    suspend fun clear()
}
