package com.example.sportapp.data

import com.example.sportapp.data.db.WorkoutDao
import com.example.sportapp.data.db.WorkoutDefinitionDao
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

data class SyncedWorkoutAckInfo(
    val localWorkoutId: Long,
    val wearWorkoutId: Long,
    val startTime: Long,
    val activityName: String,
    val isFinished: Boolean,
    val durationSeconds: Long,
    val distanceGps: Double?
)

@Singleton
class WorkoutSyncProcessor @Inject constructor(
    private val workoutDao: WorkoutDao,
    private val workoutDefinitionDao: WorkoutDefinitionDao,
    private val lapManager: LapManager
) {
    suspend fun processAssetStream(
        inputStream: InputStream,
        fallbackWearId: Long = -1L
    ): SyncedWorkoutAckInfo {
        val payload = WorkoutAssetStreamingParser.parseWorkoutStream(inputStream)
        val incoming = payload.workout
        val wearWorkoutId = if (incoming.id > 0L) incoming.id else fallbackWearId

        val effectiveAutoLapDist = incoming.autoLapDistance
            ?: runCatching {
                workoutDefinitionDao.getAllDefinitionsOnce()
                    .find { it.name == incoming.activityName }
                    ?.autoLapDistance
            }.getOrNull()

        val normalizedIncoming = incoming.copy(autoLapDistance = effectiveAutoLapDist)

        val localId = workoutDao.upsertSyncedWorkoutPreservingRelations(
            incoming = normalizedIncoming,
            points = payload.points,
            generatedLapsProvider = { assignedWorkoutId, savedPoints ->
                if (effectiveAutoLapDist != null && effectiveAutoLapDist > 0.0) {
                    lapManager.processLaps(assignedWorkoutId, savedPoints, effectiveAutoLapDist)
                } else {
                    null
                }
            }
        )

        return SyncedWorkoutAckInfo(
            localWorkoutId = localId,
            wearWorkoutId = wearWorkoutId,
            startTime = normalizedIncoming.startTime,
            activityName = normalizedIncoming.activityName,
            isFinished = normalizedIncoming.isFinished,
            durationSeconds = normalizedIncoming.durationSeconds,
            distanceGps = normalizedIncoming.distanceGps
        )
    }
}
