package com.example.sportapp.healthconnect

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.*
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.example.sportapp.data.IWorkoutRepository
import com.example.sportapp.data.SyncStatusManager
import com.example.sportapp.data.db.SyncMetadataDao
import com.example.sportapp.data.db.SyncMetadataEntity
import com.example.sportapp.healthconnect.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject

class ExerciseSyncUseCase @Inject constructor(
    private val healthConnectClient: HealthConnectClient,
    private val activityRepository: IWorkoutRepository,
    private val syncMetadataDao: SyncMetadataDao,
    private val syncStatusManager: SyncStatusManager
) {
    suspend fun sync(daysBack: Int = 30) {
        withContext(Dispatchers.IO) {
            val sessions = readExerciseSessions(daysBack)
            sessions.forEach { sessionDto ->
                if (!sessionDto.alreadyImported) {
                    val timeSeries = readSessionTimeSeries(sessionDto.hcSessionId)
                    val localId = activityRepository.saveImportedSession(sessionDto, timeSeries)
                    
                    syncMetadataDao.insert(
                        SyncMetadataEntity(
                            hcRecordId = sessionDto.hcSessionId,
                            localRecordId = localId,
                            recordType = "EXERCISE",
                            lastSyncTime = System.currentTimeMillis(),
                            syncDirection = "FROM_HC",
                            localModifiedTime = sessionDto.startTime.toEpochMilli(),
                            hcModifiedTime = sessionDto.startTime.toEpochMilli(),
                            activityName = sessionDto.title,
                            startTime = sessionDto.startTime.toEpochMilli()
                        )
                    )
                }
            }
            syncStatusManager.updateLastWorkoutSync(System.currentTimeMillis())
        }
    }

    suspend fun readExerciseSessions(daysBack: Int = 30): List<ExerciseSessionSyncDto> {
        return withContext(Dispatchers.IO) {
            val endTime = Instant.now()
            val startTime = endTime.minus(daysBack.toLong(), ChronoUnit.DAYS)

            val sessions = healthConnectClient.readAllRecords(
                ExerciseSessionRecord::class,
                ReadRecordsRequest(
                    ExerciseSessionRecord::class,
                    TimeRangeFilter.between(startTime, endTime)
                )
            )

            sessions.mapNotNull { session ->
                try {
                    val aggregates = readSessionAggregates(session)
                    val alreadyImported = activityRepository.existsByHCSessionId(session.metadata.id)
                    val routeConsentRequired = session.exerciseRouteResult is ExerciseRouteResult.ConsentRequired
                    ExerciseSessionSyncDto(
                        hcSessionId = session.metadata.id,
                        title = session.title ?: "Workout",
                        exerciseType = session.exerciseType,
                        startTime = session.startTime,
                        endTime = session.endTime,
                        distanceMeters = aggregates.distance,
                        activeCalories = aggregates.calories,
                        avgHeartRate = aggregates.avgHR,
                        maxHeartRate = aggregates.maxHR,
                        avgSpeedMps = aggregates.avgSpeed,
                        maxSpeedMps = aggregates.maxSpeed,
                        alreadyImported = alreadyImported,
                        routeConsentRequired = routeConsentRequired
                    )
                } catch (e: Exception) {
                    null
                }
            }
        }
    }

    private suspend fun readSessionAggregates(session: ExerciseSessionRecord): SessionAggregates {
        val timeFilter = TimeRangeFilter.between(session.startTime, session.endTime)
        val response = healthConnectClient.aggregate(
            AggregateRequest(
                metrics = setOf(
                    DistanceRecord.DISTANCE_TOTAL,
                    ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL,
                    HeartRateRecord.BPM_AVG,
                    HeartRateRecord.BPM_MAX,
                    SpeedRecord.SPEED_MAX
                ),
                timeRangeFilter = timeFilter
            )
        )
        return SessionAggregates(
            distance = response[DistanceRecord.DISTANCE_TOTAL]?.inMeters,
            calories = response[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories,
            avgHR = response[HeartRateRecord.BPM_AVG]?.toInt(),
            maxHR = response[HeartRateRecord.BPM_MAX]?.toInt(),
            avgSpeed = null, // speed_avg can be unstable
            maxSpeed = response[SpeedRecord.SPEED_MAX]?.inMetersPerSecond
        )
    }

    suspend fun readSessionTimeSeries(
        hcSessionId: String,
        preConsentedRoute: List<LocationSample>? = null
    ): SessionTimeSeries {
        return withContext(Dispatchers.IO) {
            val sessionRecord = healthConnectClient.readRecord(ExerciseSessionRecord::class, hcSessionId).record
            val timeFilter = TimeRangeFilter.between(sessionRecord.startTime, sessionRecord.endTime)

            val heartRates = try {
                healthConnectClient.readAllRecords(
                    HeartRateRecord::class,
                    ReadRecordsRequest(HeartRateRecord::class, timeFilter)
                ).flatMap { record ->
                    record.samples.map { sample ->
                        HeartRateSample(sample.time, sample.beatsPerMinute.toInt())
                    }
                }
            } catch (e: Exception) { emptyList() }

            val speeds = try {
                healthConnectClient.readAllRecords(
                    SpeedRecord::class,
                    ReadRecordsRequest(SpeedRecord::class, timeFilter)
                ).flatMap { record ->
                    record.samples.map { sample ->
                        SpeedSample(sample.time, sample.speed.inMetersPerSecond)
                    }
                }
            } catch (e: Exception) { emptyList() }

            val cadences = try {
                healthConnectClient.readAllRecords(
                    StepsCadenceRecord::class,
                    ReadRecordsRequest(StepsCadenceRecord::class, timeFilter)
                ).flatMap { record ->
                    record.samples.map { sample ->
                        CadenceSample(sample.time, sample.rate)
                    }
                }
            } catch (e: Exception) { emptyList() }

            val distances = try {
                healthConnectClient.readAllRecords(
                    DistanceRecord::class,
                    ReadRecordsRequest(DistanceRecord::class, timeFilter)
                ).map { record -> 
                    DistanceSample(record.startTime, record.endTime, record.distance.inMeters) 
                }
            } catch (e: Exception) { emptyList() }

            val elevations = try {
                healthConnectClient.readAllRecords(
                    ElevationGainedRecord::class,
                    ReadRecordsRequest(ElevationGainedRecord::class, timeFilter)
                ).map { record -> 
                    ElevationSample(record.startTime, record.endTime, record.elevation.inMeters) 
                }
            } catch (e: Exception) { emptyList() }

            val calories = try {
                healthConnectClient.readAllRecords(
                    ActiveCaloriesBurnedRecord::class,
                    ReadRecordsRequest(ActiveCaloriesBurnedRecord::class, timeFilter)
                ).map { record -> 
                    CaloriesSample(record.startTime, record.endTime, record.energy.inKilocalories) 
                }
            } catch (e: Exception) { emptyList() }

            // Trasa GPS z oficjalnego API ExerciseRouteResult (Health Connect 1.1.0+)
            val route = preConsentedRoute ?: extractRouteLocations(sessionRecord.exerciseRouteResult)

            SessionTimeSeries(
                heartRates = heartRates,
                speeds = speeds,
                cadences = cadences,
                distances = distances,
                elevations = elevations,
                locations = route,
                calories = calories
            )
        }
    }

    private data class SessionAggregates(
        val distance: Double?,
        val calories: Double?,
        val avgHR: Int?,
        val maxHR: Int?,
        val avgSpeed: Double?,
        val maxSpeed: Double?
    )

    companion object {
        internal fun extractRouteLocations(routeResult: ExerciseRouteResult): List<LocationSample> {
            return when (routeResult) {
                is ExerciseRouteResult.Data -> mapExerciseRoute(routeResult.exerciseRoute)
                is ExerciseRouteResult.ConsentRequired,
                is ExerciseRouteResult.NoData -> emptyList()
                else -> emptyList()
            }
        }

        internal fun mapExerciseRoute(exerciseRoute: ExerciseRoute): List<LocationSample> {
            return exerciseRoute.route.map { loc ->
                LocationSample(
                    time = loc.time,
                    latitude = loc.latitude,
                    longitude = loc.longitude,
                    altitude = loc.altitude?.inMeters,
                    horizontalAccuracy = loc.horizontalAccuracy?.inMeters
                )
            }
        }
    }
}
