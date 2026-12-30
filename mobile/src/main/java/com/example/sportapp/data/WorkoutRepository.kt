package com.example.sportapp.data

import android.content.Context
import android.util.Log
import com.example.sportapp.data.db.WorkoutDao
import com.example.sportapp.data.db.WorkoutDefinitionDao
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutLap
import com.example.sportapp.healthconnect.model.ExerciseSessionSyncDto
import com.example.sportapp.healthconnect.model.SessionTimeSeries
import com.example.sportapp.presentation.activities.ActivityItem
import com.example.sportapp.presentation.settings.ReportingPeriod
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.*
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WorkoutRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val workoutDao: WorkoutDao,
    private val workoutDefinitionDao: WorkoutDefinitionDao,
    private val lapManager: LapManager = LapManager()
) : IWorkoutRepository {

    override suspend fun insertWorkout(workout: WorkoutEntity): Long = withContext(Dispatchers.IO) {
        workoutDao.insertWorkout(workout)
    }

    override suspend fun updateWorkout(workout: WorkoutEntity) = withContext(Dispatchers.IO) {
        workoutDao.updateWorkout(workout)
    }

    override fun getAllWorkouts(): Flow<List<WorkoutEntity>> = workoutDao.getAllWorkouts()

    override suspend fun getWorkoutById(id: Long): WorkoutEntity? = withContext(Dispatchers.IO) {
        workoutDao.getWorkoutById(id)
    }

    override suspend fun deleteWorkout(workout: WorkoutEntity) = withContext(Dispatchers.IO) {
        val workoutId = workout.id
        val startTime = workout.startTime
        val activityName = workout.activityName

        // Usuwamy wszystko w jednej transakcji, aby uniknąć niespójności
        workoutDao.deleteWorkoutWithAllData(workout)

        // Synchronizacja usuwania z zegarkiem po kluczu naturalnym (startTime, activityName)
        syncDeletionWithWatch(workoutId, startTime, activityName)
    }

    private suspend fun syncDeletionWithWatch(workoutId: Long, startTime: Long, activityName: String) {
        try {
            val nodes = WearNodeResolver.resolveReachableWatchNodes(context)
            Log.d("WorkoutRepository", "Syncing deletion of '$activityName' (StartTime: $startTime) to ${nodes.size} nodes")

            val payload = "$workoutId|$startTime|$activityName".toByteArray(Charsets.UTF_8)

            nodes.forEach { node ->
                val requestId = Wearable.getMessageClient(context).sendMessage(node.id, "/delete_workout", payload).await()
                Log.d("WorkoutRepository", "Sent delete message to ${node.displayName} (Request ID: $requestId)")
            }

            // 2. Dodaj wpis do DataLayer dla synchronizacji offline
            val dataClient = Wearable.getDataClient(context)
            val request = PutDataMapRequest.create("/deleted_workouts/$workoutId").apply {
                dataMap.putLong("workoutId", workoutId)
                dataMap.putLong("startTime", startTime)
                dataMap.putString("activityName", activityName)
                dataMap.putLong("timestamp", System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()

            dataClient.putDataItem(request).await()

            Log.d("WorkoutRepository", "Synced deletion entry in DataLayer for workout $workoutId")
        } catch (e: Exception) {
            Log.e("WorkoutRepository", "Failed to sync deletion with watch", e)
        }
    }

    override suspend fun insertPoints(points: List<WorkoutPointEntity>) = withContext(Dispatchers.IO) {
        workoutDao.insertPoints(points)
    }

    override suspend fun insertLaps(laps: List<WorkoutLap>) = withContext(Dispatchers.IO) {
        workoutDao.insertLaps(laps)
    }

    override suspend fun getPointsForWorkout(workoutId: Long): List<WorkoutPointEntity> = withContext(Dispatchers.IO) {
        workoutDao.getPointsForWorkout(workoutId)
    }

    suspend fun getWorkoutsSince(since: Long): List<WorkoutEntity> = withContext(Dispatchers.IO) {
        workoutDao.getWorkoutsSince(since)
    }

    override suspend fun getUniqueActivityTypes(): List<String> = withContext(Dispatchers.IO) {
        workoutDao.getWorkoutsSince(0).map { it.activityName }.distinct().sorted()
    }

    override suspend fun trimWorkout(workout: WorkoutEntity, startPointId: Long, endPointId: Long) = withContext(Dispatchers.IO) {
        val allPoints = workoutDao.getPointsForWorkout(workout.id)
        val points = allPoints.filter { it.id in startPointId..endPointId }

        if (points.isEmpty()) return@withContext

        val firstPoint = points.first()
        val lastPoint = points.last()

        val hasSteps = points.any { it.steps != null }
        val hasDistSteps = points.any { it.distanceSteps != null }
        val hasDistGps = points.any { it.distanceGps != null }
        val hasCalories = points.any { it.calorieSum != null }
        val hasAscent = points.any { it.totalAscent != null }
        val hasDescent = points.any { it.totalDescent != null }

        val baseSteps = firstPoint.steps ?: 0
        val baseDistSteps = firstPoint.distanceSteps ?: 0
        val baseDistGps = firstPoint.distanceGps ?: 0
        val baseAscent = firstPoint.totalAscent ?: 0.0
        val baseDescent = firstPoint.totalDescent ?: 0.0
        val baseCalorieSum = firstPoint.calorieSum ?: 0.0

        val hasAltitude = points.any { it.altitude != null }
        val elevationSeries = if (hasAltitude && (hasAscent || hasDescent)) {
            ElevationProcessor.processPoints(points, baseType = workout.baseType)
        } else {
            null
        }

        val updatedPoints = points.mapIndexed { index, point ->
            val seconds = index.toLong()
            val h = seconds / 3600
            val m = (seconds % 3600) / 60
            val s = seconds % 60
            val newTime = String.format(Locale.US, "%02d:%02d:%02d", h, m, s)

            val newAscent = when {
                !hasAscent -> null
                elevationSeries != null -> elevationSeries.perPointAscent[index]
                else -> point.totalAscent?.let { (it - baseAscent).coerceAtLeast(0.0) }
            }
            val newDescent = when {
                !hasDescent -> null
                elevationSeries != null -> elevationSeries.perPointDescent[index]
                else -> point.totalDescent?.let { (it - baseDescent).coerceAtLeast(0.0) }
            }

            point.copy(
                time = newTime,
                steps = point.steps?.let { (it - baseSteps).coerceAtLeast(0) },
                distanceSteps = point.distanceSteps?.let { (it - baseDistSteps).coerceAtLeast(0) },
                distanceGps = point.distanceGps?.let { (it - baseDistGps).coerceAtLeast(0) },
                totalAscent = newAscent,
                totalDescent = newDescent,
                calorieSum = point.calorieSum?.let { (it - baseCalorieSum).coerceAtLeast(0.0) }
            )
        }

        val durationSeconds = updatedPoints.size.toLong()
        val durationHours = durationSeconds / 3600.0

        val trimmedSteps: Int? = if (hasSteps) {
            ((lastPoint.steps ?: baseSteps) - baseSteps).coerceAtLeast(0)
        } else null

        val trimmedDistanceSteps: Double? = if (hasDistSteps) {
            ((lastPoint.distanceSteps ?: baseDistSteps) - baseDistSteps).toDouble().coerceAtLeast(0.0)
        } else null

        val trimmedDistanceGps: Double? = if (hasDistGps) {
            ((lastPoint.distanceGps ?: baseDistGps) - baseDistGps).toDouble().coerceAtLeast(0.0)
        } else null

        val trimmedCalories: Double? = if (hasCalories) {
            ((lastPoint.calorieSum ?: baseCalorieSum) - baseCalorieSum).coerceAtLeast(0.0)
        } else workout.totalCalories

        val trimmedAscent: Double? = when {
            elevationSeries != null && hasAscent -> elevationSeries.totalAscent
            hasAscent -> kotlin.math.abs((lastPoint.totalAscent ?: baseAscent) - baseAscent)
            else -> workout.totalAscent
        }

        val trimmedDescent: Double? = when {
            elevationSeries != null && hasDescent -> elevationSeries.totalDescent
            hasDescent -> kotlin.math.abs((lastPoint.totalDescent ?: baseDescent) - baseDescent)
            else -> workout.totalDescent
        }

        val avgBpm = updatedPoints.mapNotNull { it.bpm }.average().takeIf { !it.isNaN() }
        val maxBpm = updatedPoints.mapNotNull { it.bpm }.maxOrNull()
        val maxCalorieMin = updatedPoints.mapNotNull { it.calorieMin }.maxOrNull()

        val avgSpeedGps = trimmedDistanceGps?.let {
            if (durationHours > 0.0) (it / 1000.0) / durationHours else 0.0
        }
        val avgSpeedSteps = trimmedDistanceSteps?.let {
            if (durationHours > 0.0) (it / 1000.0) / durationHours else 0.0
        }
        val avgPace = if (trimmedDistanceGps != null && trimmedDistanceGps > 500.0 && durationSeconds > 0L) {
            (durationSeconds / 60.0) / (trimmedDistanceGps / 1000.0)
        } else if (workout.avgPace != null) {
            0.0
        } else null

        val maxSpeed = updatedPoints.mapNotNull { pt ->
            val g = pt.speedGps ?: -1.0
            val st = pt.speedSteps ?: -1.0
            maxOf(g, st).takeIf { it >= 0.0 }
        }.maxOrNull()

        val maxAltitude = updatedPoints.mapNotNull { it.altitude }.maxOrNull()
        val minAltitude = updatedPoints.mapNotNull { it.altitude }.minOrNull()

        val cadences = updatedPoints.mapNotNull { it.stepsMin }
        val avgCadence = if (cadences.isNotEmpty()) cadences.average() else null
        val maxCadence = cadences.maxOrNull()

        val officialDistanceMeters = when {
            trimmedDistanceGps != null && trimmedDistanceGps > 0.0 -> trimmedDistanceGps
            trimmedDistanceSteps != null -> trimmedDistanceSteps
            else -> 0.0
        }
        val avgStepLength = if (trimmedSteps != null && trimmedSteps > 0) {
            officialDistanceMeters / trimmedSteps
        } else if (workout.avgStepLength != null) {
            0.0
        } else null

        val maxPressure = updatedPoints.mapNotNull { it.pressure }.maxOrNull()
        val minPressure = updatedPoints.mapNotNull { it.pressure }.minOrNull()
        val bestPace1km = computeBestPace1km(updatedPoints)

        val originalStartIndex = allPoints.indexOfFirst { it.id == startPointId }.coerceAtLeast(0)
        val newStartTime = workout.startTime + (originalStartIndex * 1000L)

        val effectiveAutoLapDist = workout.autoLapDistance
            ?: runCatching {
                workoutDefinitionDao.getAllDefinitionsOnce()
                    .find { it.name == workout.activityName }
                    ?.autoLapDistance
            }.getOrNull()

        val updatedWorkout = workout.copy(
            startTime = newStartTime,
            steps = trimmedSteps,
            distanceSteps = trimmedDistanceSteps,
            distanceGps = trimmedDistanceGps,
            avgSpeedSteps = avgSpeedSteps,
            avgSpeedGps = avgSpeedGps,
            avgPace = avgPace,
            maxSpeed = maxSpeed,
            maxAltitude = maxAltitude,
            minAltitude = minAltitude,
            avgStepLength = avgStepLength,
            avgCadence = avgCadence,
            maxCadence = maxCadence,
            maxPressure = maxPressure,
            minPressure = minPressure,
            bestPace1km = bestPace1km,
            autoLapDistance = effectiveAutoLapDist,
            avgBpm = avgBpm,
            maxBpm = maxBpm,
            totalCalories = trimmedCalories,
            maxCalorieMin = maxCalorieMin,
            totalAscent = trimmedAscent,
            totalDescent = trimmedDescent,
            durationSeconds = durationSeconds,
            durationFormatted = formatDuration(durationSeconds)
        )

        val updatedLaps = if (effectiveAutoLapDist != null && effectiveAutoLapDist > 0.0) {
            lapManager.processLaps(workout.id, updatedPoints, effectiveAutoLapDist)
        } else {
            emptyList()
        }

        workoutDao.trimWorkoutWithLaps(updatedWorkout, startPointId, endPointId, updatedPoints, updatedLaps)
    }

    private fun formatDuration(seconds: Long): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    override fun getFilteredStatsFlow(
        activityTypes: List<String>?,
        startDate: Date?,
        endDate: Date?
    ): Flow<Map<String, Any>> {
        return getAllWorkouts().map { list ->
            calculateStats(list, activityTypes, startDate, endDate)
        }
    }

    override suspend fun getFilteredStats(
        activityTypes: List<String>?,
        startDate: Date?,
        endDate: Date?
    ): Map<String, Any> = withContext(Dispatchers.IO) {
        val all = workoutDao.getWorkoutsSince(0)
        calculateStats(all, activityTypes, startDate, endDate)
    }

    override suspend fun getStatsForPeriod(
        period: ReportingPeriod,
        customDays: Int
    ): Map<String, Any> = withContext(Dispatchers.IO) {
        val since = resolvePeriodStartMillis(period, customDays)
        mapPeriodAggregateToStatsMap(workoutDao.getPeriodStatsAggregate(since))
    }

    override fun getStatsForPeriodFlow(
        period: ReportingPeriod,
        customDays: Int
    ): Flow<Map<String, Any>> {
        val since = resolvePeriodStartMillis(period, customDays)
        return workoutDao.getPeriodStatsAggregateFlow(since).map(::mapPeriodAggregateToStatsMap)
    }

    private fun resolvePeriodStartMillis(period: ReportingPeriod, customDays: Int): Long {
        val calendar = Calendar.getInstance()
        when (period) {
            ReportingPeriod.TODAY -> {
                calendar.set(Calendar.HOUR_OF_DAY, 0)
                calendar.set(Calendar.MINUTE, 0)
                calendar.set(Calendar.SECOND, 0)
                calendar.set(Calendar.MILLISECOND, 0)
            }
            ReportingPeriod.WEEK -> calendar.add(Calendar.DAY_OF_YEAR, -7)
            ReportingPeriod.MONTH -> calendar.add(Calendar.MONTH, -1)
            ReportingPeriod.YEAR -> calendar.add(Calendar.YEAR, -1)
            ReportingPeriod.CUSTOM -> calendar.add(Calendar.DAY_OF_YEAR, -customDays)
        }
        return calendar.timeInMillis
    }

    private fun mapPeriodAggregateToStatsMap(agg: com.example.sportapp.data.db.PeriodStatsAggregate): Map<String, Any> {
        return mapOf(
            "count" to agg.count,
            "totalWorkouts" to agg.count,
            "totalDuration" to agg.totalDuration,
            "totalDistance" to (agg.totalDistanceGps + agg.totalDistanceSteps),
            "distanceGpsM" to agg.totalDistanceGps,
            "distanceStepsM" to agg.totalDistanceSteps,
            "calories" to agg.totalCalories,
            "totalCalories" to agg.totalCalories,
            "steps" to agg.totalSteps,
            "ascent" to agg.totalAscent,
            "descent" to agg.totalDescent,
            "avgBpm" to agg.avgBpm,
            "avg_cadence" to agg.avgCadence,
            "max_speed" to agg.maxSpeed,
            "max_altitude" to agg.maxAltitude,
            "max_elevation_gain" to agg.maxElevationGain,
            "max_distance" to agg.maxDistance,
            "max_duration" to agg.maxDuration,
            "max_calories" to agg.maxCalories,
            "max_avg_cadence" to agg.maxAvgCadence,
            "max_avg_speed" to agg.maxAvgSpeed
        )
    }

    private fun calculateStats(
        list: List<WorkoutEntity>,
        activityTypes: List<String>?,
        startDate: Date?,
        endDate: Date?
    ): Map<String, Any> {
        val filtered = list.filter { w ->
            val typeMatch = activityTypes == null || activityTypes.contains(w.activityName)
            val startMatch = startDate == null || w.startTime >= startDate.time
            val endMatch = endDate == null || w.startTime <= endDate.time
            typeMatch && startMatch && endMatch
        }

        val totalWorkouts = filtered.size
        val totalDuration = filtered.sumOf { it.durationSeconds }
        val totalDistanceGps = filtered.sumOf { it.distanceGps ?: 0.0 }
        val totalDistanceSteps = filtered.sumOf { it.distanceSteps ?: 0.0 }
        val totalCalories = filtered.sumOf { it.totalCalories ?: 0.0 }
        val totalSteps = filtered.sumOf { it.steps ?: 0 }
        val totalAscent = filtered.sumOf { it.totalAscent ?: 0.0 }
        val totalDescent = filtered.sumOf { it.totalDescent ?: 0.0 }
        val avgBpm = if (filtered.any { it.avgBpm != null }) filtered.mapNotNull { it.avgBpm }.average() else 0.0
        val avgCadence = if (filtered.any { it.avgCadence != null }) filtered.mapNotNull { it.avgCadence }.average() else 0.0
        
        val maxSpeed = filtered.mapNotNull { it.maxSpeed }.maxOrNull() ?: 0.0
        val maxAltitude = filtered.mapNotNull { it.maxAltitude }.maxOrNull() ?: 0.0
        val maxElevationGain = filtered.mapNotNull { it.totalAscent }.maxOrNull() ?: 0.0
        val maxDistance = filtered.map { (it.distanceGps ?: 0.0) + (it.distanceSteps ?: 0.0) }.maxOrNull() ?: 0.0
        val maxDuration = filtered.map { it.durationSeconds }.maxOrNull() ?: 0L
        val maxCalories = filtered.mapNotNull { it.totalCalories }.maxOrNull() ?: 0.0
        val maxAvgCadence = filtered.mapNotNull { it.avgCadence }.maxOrNull() ?: 0.0
        
        val maxAvgSpeed = filtered
            .filter { it.durationSeconds >= 1800 } 
            .map { 
                val distanceKm = ((it.distanceGps ?: 0.0) + (it.distanceSteps ?: 0.0)) / 1000.0
                val durationHours = it.durationSeconds / 3600.0
                if (durationHours > 0) distanceKm / durationHours else 0.0
            }
            .maxOrNull() ?: 0.0

        return mapOf(
            "count" to totalWorkouts,
            "totalWorkouts" to totalWorkouts,
            "totalDuration" to totalDuration,
            "totalDistance" to (totalDistanceGps + totalDistanceSteps),
            "distanceGpsM" to totalDistanceGps,
            "distanceStepsM" to totalDistanceSteps,
            "calories" to totalCalories,
            "totalCalories" to totalCalories,
            "steps" to totalSteps,
            "ascent" to totalAscent,
            "descent" to totalDescent,
            "avgBpm" to avgBpm,
            "avg_cadence" to avgCadence,
            
            "max_speed" to maxSpeed,
            "max_altitude" to maxAltitude,
            "max_elevation_gain" to maxElevationGain,
            "max_distance" to maxDistance,
            "max_duration" to maxDuration,
            "max_calories" to maxCalories,
            "max_avg_cadence" to maxAvgCadence,
            "max_avg_speed" to maxAvgSpeed,

            "raw_data" to filtered
        )
    }

    override fun formatDistance(meters: Double): String {
        return when {
            meters < 1000 -> "${meters.toInt()} m"
            meters < 10000 -> String.format(Locale.US, "%.2f km", meters / 1000.0)
            meters < 100000 -> String.format(Locale.US, "%.1f km", meters / 1000.0)
            else -> String.format(Locale.US, "%.0f km", meters / 1000.0)
        }
    }

    override suspend fun getActivityItems(): List<ActivityItem> = withContext(Dispatchers.IO) {
        val zoneId = ZoneId.systemDefault()
        workoutDao.getWorkoutsSince(0)
            .map { workout -> mapWorkoutToActivityItem(workout, zoneId) }
    }

    override fun getActivityItemsFlow(): Flow<List<ActivityItem>> {
        return workoutDao.getAllWorkouts().map { list ->
            val zoneId = ZoneId.systemDefault()
            list.map { workout -> mapWorkoutToActivityItem(workout, zoneId) }
        }
    }

    override fun getAllDefinitions(): Flow<List<WorkoutDefinition>> = workoutDefinitionDao.getAllDefinitions()

    override suspend fun getDefinitionById(id: Long): WorkoutDefinition? = withContext(Dispatchers.IO) {
        workoutDefinitionDao.getDefinitionById(id)
    }

    override suspend fun existsByHCSessionId(hcSessionId: String): Boolean = withContext(Dispatchers.IO) {
        workoutDao.existsByHCSessionId(hcSessionId)
    }

    override suspend fun saveImportedSession(session: ExerciseSessionSyncDto, timeSeries: SessionTimeSeries?): Long = withContext(Dispatchers.IO) {
        val durationSeconds = Duration.between(session.startTime, session.endTime).seconds
        val workout = WorkoutEntity(
            activityName = session.title,
            startTime = session.startTime.toEpochMilli(),
            durationFormatted = formatDuration(durationSeconds),
            durationSeconds = durationSeconds,
            distanceGps = session.distanceMeters,
            totalCalories = session.activeCalories,
            avgBpm = session.avgHeartRate?.toDouble(),
            maxBpm = session.maxHeartRate,
            avgSpeedGps = resolveAvgSpeedKmh(
                explicitSpeedKmh = session.avgSpeedMps?.times(3.6),
                distanceMeters = session.distanceMeters,
                durationSeconds = durationSeconds
            ), // Convert MPS to KMH with distance/duration fallback
            maxSpeed = session.maxSpeedMps?.times(3.6), // Convert MPS to KMH
            hcSessionId = session.hcSessionId,
            isSynced = true
        )
        val workoutId = workoutDao.insertWorkout(workout)
        
        if (timeSeries != null) {
            val points = createPointsFromTimeSeries(workoutId, session.startTime, session.endTime, timeSeries)
            if (points.isNotEmpty()) {
                workoutDao.insertPoints(points)
            }
        }
        
        workoutId
    }

    override suspend fun saveImportedGpx(
        definitionId: Long,
        name: String,
        startTime: Long,
        endTime: Long,
        durationSeconds: Long,
        distanceGps: Double,
        calories: Double,
        avgBpm: Double?,
        maxBpm: Int?,
        totalAscent: Double,
        totalDescent: Double,
        points: List<WorkoutPointEntity>,
        laps: List<WorkoutLap>
    ): Long = withContext(Dispatchers.IO) {
        val workout = WorkoutEntity(
            activityName = name,
            startTime = startTime,
            durationFormatted = formatDuration(durationSeconds),
            durationSeconds = durationSeconds,
            distanceGps = distanceGps,
            totalCalories = calories,
            avgBpm = avgBpm,
            maxBpm = maxBpm,
            totalAscent = totalAscent,
            totalDescent = totalDescent,
            isSynced = false
        )
        workoutDao.insertWorkoutWithPointsAndLaps(workout, points, laps)
    }

    override suspend fun updateHCSessionId(activityId: Long, hcSessionId: String) = withContext(Dispatchers.IO) {
        workoutDao.updateHCSessionId(activityId, hcSessionId)
    }

    override suspend fun isExportedToHC(activityId: Long): Boolean = withContext(Dispatchers.IO) {
        workoutDao.isExportedToHC(activityId)
    }

    private fun createPointsFromTimeSeries(
        workoutId: Long,
        startTime: Instant,
        endTime: Instant,
        timeSeries: SessionTimeSeries
    ): List<WorkoutPointEntity> {
        val durationSeconds = Duration.between(startTime, endTime).seconds
        if (durationSeconds <= 0) return emptyList()

        val points = mutableListOf<WorkoutPointEntity>()
        
        val hrMap = timeSeries.heartRates.associateBy { Duration.between(startTime, it.time).seconds }
        val speedMap = timeSeries.speeds.associateBy { Duration.between(startTime, it.time).seconds }
        val cadenceMap = timeSeries.cadences.associateBy { Duration.between(startTime, it.time).seconds }
        val locationMap = timeSeries.locations.associateBy { Duration.between(startTime, it.time).seconds }
        
        var currentDistance = 0.0
        var currentAscent = 0.0
        var currentDescent = 0.0
        var currentCalories = 0.0
        
        val distanceBySec = timeSeries.distances.associateBy { Duration.between(startTime, it.endTime).seconds }
        val elevationBySec = timeSeries.elevations.associateBy { Duration.between(startTime, it.endTime).seconds }
        val caloriesBySec = timeSeries.calories.associateBy { Duration.between(startTime, it.endTime).seconds }

        for (i in 0..durationSeconds) {
            val hr = hrMap[i]?.bpm
            val speed = speedMap[i]?.speedMps
            val cadence = cadenceMap[i]?.rate
            val loc = locationMap[i]
            
            val distStep = distanceBySec[i]?.distanceMeters ?: 0.0
            currentDistance += distStep
            
            val eleStep = elevationBySec[i]?.elevationMeters ?: 0.0
            if (eleStep > 0) currentAscent += eleStep else currentDescent += Math.abs(eleStep)
            
            val calStep = caloriesBySec[i]?.kilocalories ?: 0.0
            currentCalories += calStep

            val h = i / 3600
            val m = (i % 3600) / 60
            val s = i % 60
            val timeStr = String.format(Locale.US, "%02d:%02d:%02d", h, m, s)

            points.add(WorkoutPointEntity(
                workoutId = workoutId,
                time = timeStr,
                latitude = loc?.latitude,
                longitude = loc?.longitude,
                bpm = hr,
                steps = null, 
                stepsMin = cadence,
                distanceSteps = null,
                distanceGps = currentDistance.toInt(),
                speedGps = speed?.times(3.6),
                speedSteps = null,
                altitude = loc?.altitude,
                horizontalAccuracy = loc?.horizontalAccuracy,
                totalAscent = currentAscent,
                totalDescent = currentDescent,
                calorieMin = calStep,
                calorieSum = currentCalories
            ))
        }

        return points
    }

    private fun resolveAvgSpeedKmh(
        explicitSpeedKmh: Double?,
        distanceMeters: Double?,
        durationSeconds: Long
    ): Double? {
        if (explicitSpeedKmh != null) return explicitSpeedKmh
        if (distanceMeters != null && distanceMeters > 0.0 && durationSeconds > 0L) {
            return (distanceMeters / durationSeconds.toDouble()) * 3.6
        }
        return null
    }

    override suspend fun insertWorkoutWithPointsAndLaps(
        workout: WorkoutEntity,
        points: List<WorkoutPointEntity>,
        laps: List<WorkoutLap>
    ): Long = withContext(Dispatchers.IO) {
        workoutDao.insertWorkoutWithPointsAndLaps(workout, points, laps)
    }

    override suspend fun recalculateWorkoutElevation(workoutId: Long): RecalculatedElevationResult? = withContext(Dispatchers.IO) {
        val workout = workoutDao.getWorkoutById(workoutId) ?: return@withContext null
        val points = workoutDao.getPointsForWorkout(workoutId)
        if (points.none { it.altitude != null }) return@withContext null

        val series = ElevationProcessor.processPoints(points, baseType = workout.baseType)
        val updatedPoints = points.mapIndexed { index, pt ->
            pt.copy(
                totalAscent = series.perPointAscent[index],
                totalDescent = series.perPointDescent[index]
            )
        }

        val updatedWorkout = workout.copy(
            totalAscent = series.totalAscent,
            totalDescent = series.totalDescent,
            maxAltitude = series.maxAltitude ?: workout.maxAltitude,
            minAltitude = series.minAltitude ?: workout.minAltitude
        )

        val effectiveAutoLapDist = workout.autoLapDistance
            ?: try {
                workoutDefinitionDao.getAllDefinitionsOnce()
                    .find { it.name == workout.activityName }
                    ?.autoLapDistance
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }

        val updatedLaps = if (effectiveAutoLapDist != null && effectiveAutoLapDist > 0.0) {
            lapManager.processLaps(workoutId, updatedPoints, effectiveAutoLapDist)
        } else {
            val existingLaps = workoutDao.getLapsForWorkout(workoutId)
            if (existingLaps.isNotEmpty()) {
                existingLaps.map { lap ->
                    val startIdx = lap.startLocationIndex.coerceIn(0, updatedPoints.lastIndex)
                    val endIdx = lap.endLocationIndex.coerceIn(startIdx, updatedPoints.lastIndex)
                    val startAsc = updatedPoints[startIdx].totalAscent ?: 0.0
                    val endAsc = updatedPoints[endIdx].totalAscent ?: startAsc
                    val startDesc = updatedPoints[startIdx].totalDescent ?: 0.0
                    val endDesc = updatedPoints[endIdx].totalDescent ?: startDesc
                    lap.copy(
                        totalAscent = (endAsc - startAsc).coerceAtLeast(0.0),
                        totalDescent = (endDesc - startDesc).coerceAtLeast(0.0)
                    )
                }
            } else {
                null
            }
        }

        workoutDao.updateWorkoutElevationWithPointsAndLaps(updatedWorkout, updatedPoints, updatedLaps)

        RecalculatedElevationResult(
            previousAscent = workout.totalAscent,
            previousDescent = workout.totalDescent,
            newAscent = series.totalAscent,
            newDescent = series.totalDescent,
            source = series.source
        )
    }

    private fun mapWorkoutToActivityItem(workout: WorkoutEntity, zoneId: ZoneId): ActivityItem {
        val formattedDate = Instant.ofEpochMilli(workout.startTime)
            .atZone(zoneId)
            .format(ACTIVITY_DATE_FORMATTER)

        return ActivityItem(
            id = workout.id.toString(),
            type = workout.activityName,
            date = formattedDate,
            duration = workout.durationFormatted,
            calories = "${workout.totalCalories?.toInt() ?: 0} kcal",
            distanceGps = formatDistance(workout.distanceGps ?: 0.0),
            distanceSteps = formatDistance(workout.distanceSteps ?: 0.0),
            rawTimestamp = workout.startTime,
            rawDurationSeconds = workout.durationSeconds,
            rawCalories = workout.totalCalories ?: 0.0,
            rawDistanceGps = workout.distanceGps,
            rawDistanceSteps = workout.distanceSteps,
            rawAvgSpeedGps = resolveAvgSpeedKmh(workout.avgSpeedGps, workout.distanceGps, workout.durationSeconds),
            rawAvgSpeedSteps = resolveAvgSpeedKmh(workout.avgSpeedSteps, workout.distanceSteps, workout.durationSeconds)
        )
    }

    companion object {
        private val ACTIVITY_DATE_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

        internal fun computeBestPace1km(points: List<WorkoutPointEntity>): Double? {
            if (points.size < 2) return null
            val hasGps = points.any { (it.distanceGps ?: 0) > 0 }
            var minSecondsFor1km = Long.MAX_VALUE
            var right = 0

            for (left in points.indices) {
                val startDist = if (hasGps) (points[left].distanceGps ?: 0) else (points[left].distanceSteps ?: 0)
                while (right < points.size) {
                    val endDist = if (hasGps) (points[right].distanceGps ?: 0) else (points[right].distanceSteps ?: 0)
                    if (endDist - startDist >= 1000) {
                        val deltaMillis = LapManager.parseElapsedMillis(points[right].time) -
                            LapManager.parseElapsedMillis(points[left].time)
                        val deltaSec = if (deltaMillis > 0L) deltaMillis / 1000L else (right - left).toLong()
                        if (deltaSec > 0L && deltaSec < minSecondsFor1km) {
                            minSecondsFor1km = deltaSec
                        }
                        break
                    }
                    right++
                }
                if (right == points.size) break
            }
            return if (minSecondsFor1km != Long.MAX_VALUE) minSecondsFor1km / 60.0 else null
        }
    }
}
