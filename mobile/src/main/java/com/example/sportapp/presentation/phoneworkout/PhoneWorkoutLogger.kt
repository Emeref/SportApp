package com.example.sportapp.presentation.phoneworkout

import com.example.sportapp.data.ElevationProcessor
import com.example.sportapp.data.ElevationSource
import com.example.sportapp.data.db.LiveMetricSampleEntity
import com.example.sportapp.data.db.WorkoutDao
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.data.model.SensorConfig
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.presentation.livetracking.LiveMetricParser
import com.example.sportapp.presentation.settings.HealthData
import com.example.sportapp.presentation.stats.ActivityDetailViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Logger sesji rejestrowanej bezpośrednio na telefonie (bez zegarka):
 * - Buforuje punkty 1 Hz w RAM i zapisuje blokami do Room (`flushPoints`).
 * - Używa deterministycznego [ElevationProcessor] (z obsługą granic pauzy/wznowienia).
 * - Zlicza kadencję z 20-sekundowego okna czasu aktywnego (odporne na pauzę).
 * - Generuje mapę metryk live dla `LiveTrackingScreen` oraz próbki `LiveMetricSampleEntity` (kubełki 3 s).
 */
class PhoneWorkoutLogger(
    private val workoutDao: WorkoutDao,
    private val workoutId: Long,
    private val sessionStartTime: Long,
    private val healthData: HealthData,
    private val sensorConfigs: List<SensorConfig>,
    private val baseType: String,
    elevationSource: ElevationSource,
    isIndoor: Boolean = false
) {
    private val elevationLock = Any()
    private val elevationProcessor = ElevationProcessor(
        source = elevationSource,
        baseType = baseType,
        isIndoor = isIndoor
    )

    private val pointBuffer = mutableListOf<WorkoutPointEntity>()
    private val stepHistoryLock = Any()
    private val stepHistory = mutableListOf<Pair<Long, Int>>()

    private var lastLoggedDurationSeconds: Long? = null
    private var lastAltitudeDurationSeconds: Long? = null
    private var lastLoggedDistanceMeters: Double? = null
    private var hasSeenAltitude: Boolean = false

    private var maxCalorieMin: Double = 0.0
    private var maxSpeedGps: Double = 0.0
    private var maxSpeedSteps: Double = 0.0
    private var maxCadence: Double = 0.0
    private var minAltitude: Double? = null
    private var maxAltitude: Double? = null
    private var minPressure: Double? = null
    private var maxPressure: Double? = null
    private var cadenceSum: Double = 0.0
    private var cadenceCount: Int = 0

    val currentTotalAscent: Double
        get() = synchronized(elevationLock) { round2(elevationProcessor.totalAscent) }

    val currentTotalDescent: Double
        get() = synchronized(elevationLock) { round2(elevationProcessor.totalDescent) }

    private fun isRecording(sensor: WorkoutSensor): Boolean =
        sensorConfigs.find { it.sensorId == sensor.id }?.isRecording == true

    private fun isVisibleOrRecording(sensor: WorkoutSensor): Boolean =
        sensorConfigs.find { it.sensorId == sensor.id }?.let { it.isRecording || it.isVisible } == true

    data class LoggedTick(
        val point: WorkoutPointEntity,
        val liveMetricsMap: Map<String, String>,
        val liveSampleEntity: LiveMetricSampleEntity?
    )

    /**
     * Wylicza chwilową kadencję (kroki/min) z 20-sekundowego okna czasu aktywnego bez mutowania historii.
     * Dzięki temu na postoju (> 20 s bez nowych kroków) zwraca `0.0`, pozwalając [PhoneCalorieEstimator]
     * przejść w tryb spoczynkowy `1.5 MET`.
     */
    fun peekWindowCadence(durationSeconds: Long, steps: Int?): Double? {
        if (steps == null) return null
        val activeTimeMs = durationSeconds * 1000L
        return synchronized(stepHistoryLock) {
            val cutoff = activeTimeMs - CADENCE_WINDOW_MS
            val oldest = stepHistory.firstOrNull { it.first >= cutoff }
            when {
                oldest != null && activeTimeMs > oldest.first -> {
                    val timeDiffMin = (activeTimeMs - oldest.first) / 60_000.0
                    val stepDiff = (steps - oldest.second).coerceAtLeast(0)
                    if (timeDiffMin > 0.0) stepDiff / timeDiffMin else 0.0
                }
                steps > 0 && durationSeconds > 0L -> steps.toDouble() / (durationSeconds / 60.0)
                durationSeconds > 0L -> 0.0
                else -> null
            }
        }
    }

    suspend fun logSecond(
        durationSeconds: Long,
        lat: Double? = null,
        lon: Double? = null,
        accuracy: Float? = null,
        steps: Int? = null,
        distanceGpsMeters: Float? = null,
        speedGpsKmh: Float? = null,
        altitudeMeters: Double? = null,
        pressureHpa: Double? = null,
        calorieMin: Double? = null,
        calorieSum: Double? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): LoggedTick = withContext(Dispatchers.Default) {
        val timeFormatted = formatElapsedTime(durationSeconds)

        val activeTimeMs = durationSeconds * 1000L
        val stepsMin: Double? = synchronized(stepHistoryLock) {
            if (steps != null) {
                stepHistory.add(activeTimeMs to steps)
                stepHistory.removeAll { it.first < activeTimeMs - CADENCE_WINDOW_MS }
            }
            if (stepHistory.size >= 2) {
                val (oldTime, oldSteps) = stepHistory.first()
                val (newTime, newSteps) = stepHistory.last()
                val timeDiffMin = (newTime - oldTime) / 60_000.0
                val stepDiff = (newSteps - oldSteps).coerceAtLeast(0)
                if (timeDiffMin > 0.0) stepDiff / timeDiffMin else 0.0
            } else if (steps != null && steps > 0 && durationSeconds > 0L) {
                steps.toDouble() / (durationSeconds / 60.0)
            } else {
                null
            }
        }

        val speedStepsKmh = if (stepsMin != null && stepsMin > 0.0) {
            (stepsMin * healthData.stepLength * 60.0) / 100_000.0
        } else {
            null
        }
        val distanceStepsRounded = steps?.let { (it * (healthData.stepLength / 100.0)).roundToInt() }
        val distanceGpsRounded = distanceGpsMeters?.roundToInt()

        if (calorieMin != null) maxCalorieMin = max(maxCalorieMin, calorieMin)
        if (speedGpsKmh != null && speedGpsKmh > 0f) maxSpeedGps = max(maxSpeedGps, speedGpsKmh.toDouble())
        if (speedStepsKmh != null && speedStepsKmh > 0.0) maxSpeedSteps = max(maxSpeedSteps, speedStepsKmh)
        if (stepsMin != null && stepsMin > 0.0) {
            maxCadence = max(maxCadence, stepsMin)
            cadenceSum += stepsMin
            cadenceCount++
        }
        if (altitudeMeters != null && altitudeMeters.isFinite()) {
            hasSeenAltitude = true
            minAltitude = minAltitude?.let { minOf(it, altitudeMeters) } ?: altitudeMeters
            maxAltitude = maxAltitude?.let { maxOf(it, altitudeMeters) } ?: altitudeMeters
        }
        if (pressureHpa != null && pressureHpa.isFinite() && pressureHpa > 0.0) {
            minPressure = minPressure?.let { minOf(it, pressureHpa) } ?: pressureHpa
            maxPressure = maxPressure?.let { maxOf(it, pressureHpa) } ?: pressureHpa
        }

        val tracksGps = isRecording(WorkoutSensor.DISTANCE_GPS) ||
            isRecording(WorkoutSensor.SPEED_GPS) ||
            isRecording(WorkoutSensor.MAP)
        val tracksSteps = isRecording(WorkoutSensor.STEPS) ||
            isRecording(WorkoutSensor.STEPS_PER_MINUTE) ||
            isRecording(WorkoutSensor.DISTANCE_STEPS) ||
            isRecording(WorkoutSensor.SPEED_STEPS)

        val effectiveSpeedGps = if (tracksGps) speedGpsKmh?.toDouble() else null
        val effectiveSpeedSteps = if (tracksSteps) speedStepsKmh else null
        val effectiveStepsMin = if (tracksSteps) stepsMin else null
        val currentDistanceMeters = when {
            tracksGps && distanceGpsMeters != null -> distanceGpsMeters.toDouble()
            tracksSteps && distanceStepsRounded != null -> distanceStepsRounded.toDouble()
            else -> null
        }

        val (totalAscent, totalDescent) = synchronized(elevationLock) {
            val prevDuration = lastLoggedDurationSeconds
            lastLoggedDurationSeconds = durationSeconds

            val prevDist = lastLoggedDistanceMeters
            val deltaDist = if (currentDistanceMeters != null && prevDist != null) {
                (currentDistanceMeters - prevDist).coerceAtLeast(0.0)
            } else {
                null
            }
            if (currentDistanceMeters != null) {
                lastLoggedDistanceMeters = currentDistanceMeters
            }

            val isMoving = if (prevDuration == null) {
                true
            } else {
                ElevationProcessor.inferMoving(
                    speedGpsKmh = effectiveSpeedGps,
                    speedStepsKmh = effectiveSpeedSteps,
                    stepsPerMin = effectiveStepsMin,
                    deltaDistanceMeters = deltaDist
                )
            }

            if (altitudeMeters != null && altitudeMeters.isFinite()) {
                val prevAltDur = lastAltitudeDurationSeconds
                val dtSec = if (prevAltDur != null && durationSeconds > prevAltDur) {
                    (durationSeconds - prevAltDur).toDouble()
                } else {
                    1.0
                }
                lastAltitudeDurationSeconds = durationSeconds
                elevationProcessor.addSample(
                    altitudeMeters = altitudeMeters,
                    dtSeconds = dtSec,
                    isMoving = isMoving
                )
            }
            round2(elevationProcessor.totalAscent) to round2(elevationProcessor.totalDescent)
        }

        val point = WorkoutPointEntity(
            workoutId = workoutId,
            time = timeFormatted,
            latitude = if (isRecording(WorkoutSensor.MAP)) lat else null,
            longitude = if (isRecording(WorkoutSensor.MAP)) lon else null,
            bpm = null, // Brak wbudowanego czujnika tętna w telefonie (gotowość pod przyszły pas BLE HR)
            steps = if (isRecording(WorkoutSensor.STEPS)) steps else null,
            stepsMin = if (isRecording(WorkoutSensor.STEPS_PER_MINUTE)) stepsMin?.let(::round2) else null,
            distanceSteps = if (isRecording(WorkoutSensor.DISTANCE_STEPS)) distanceStepsRounded else null,
            distanceGps = if (isRecording(WorkoutSensor.DISTANCE_GPS)) distanceGpsRounded else null,
            speedGps = if (isRecording(WorkoutSensor.SPEED_GPS)) speedGpsKmh?.toDouble()?.let(::round2) else null,
            speedSteps = if (isRecording(WorkoutSensor.SPEED_STEPS)) speedStepsKmh?.let(::round2) else null,
            altitude = if (isRecording(WorkoutSensor.ALTITUDE)) altitudeMeters?.let(::round2) else null,
            horizontalAccuracy = if (isRecording(WorkoutSensor.MAP)) accuracy?.toDouble()?.let(::round2) else null,
            totalAscent = if (isRecording(WorkoutSensor.TOTAL_ASCENT) && hasSeenAltitude) totalAscent else null,
            totalDescent = if (isRecording(WorkoutSensor.TOTAL_DESCENT) && hasSeenAltitude) totalDescent else null,
            calorieMin = if (isRecording(WorkoutSensor.CALORIES_PER_MINUTE)) calorieMin?.let(::round2) else null,
            calorieSum = if (isRecording(WorkoutSensor.CALORIES_SUM)) calorieSum?.let(::round2) else null,
            pressure = if (isRecording(WorkoutSensor.PRESSURE)) pressureHpa?.let(::round2) else null
        )

        synchronized(pointBuffer) {
            pointBuffer.add(point)
        }

        val liveMetrics = buildLiveMetricsMap(
            distanceGpsMeters = distanceGpsMeters,
            speedGpsKmh = speedGpsKmh,
            steps = steps,
            stepsMin = stepsMin,
            distanceStepsMeters = distanceStepsRounded?.toDouble(),
            speedStepsKmh = speedStepsKmh,
            altitudeMeters = altitudeMeters,
            totalAscent = totalAscent,
            totalDescent = totalDescent,
            pressureHpa = pressureHpa,
            calorieMin = calorieMin,
            calorieSum = calorieSum
        )

        val liveSample = if (durationSeconds == 1L || durationSeconds % LiveMetricParser.BUCKET_SECONDS == 0L) {
            LiveMetricSampleEntity(
                sessionStartTime = sessionStartTime,
                elapsedBucket = (durationSeconds / LiveMetricParser.BUCKET_SECONDS).toInt(),
                elapsedSeconds = durationSeconds,
                recordedAtMillis = nowMillis,
                bpm = null,
                speedGps = if (isVisibleOrRecording(WorkoutSensor.SPEED_GPS)) speedGpsKmh else null,
                speedSteps = if (isVisibleOrRecording(WorkoutSensor.SPEED_STEPS)) speedStepsKmh?.toFloat() else null,
                altitude = if (isVisibleOrRecording(WorkoutSensor.ALTITUDE)) altitudeMeters?.toFloat() else null,
                stepsMin = if (isVisibleOrRecording(WorkoutSensor.STEPS_PER_MINUTE)) stepsMin?.toFloat() else null,
                calorieMin = if (isVisibleOrRecording(WorkoutSensor.CALORIES_PER_MINUTE)) calorieMin?.toFloat() else null,
                calorieSum = if (isVisibleOrRecording(WorkoutSensor.CALORIES_SUM)) calorieSum?.toFloat() else null,
                distanceGpsMeters = if (isVisibleOrRecording(WorkoutSensor.DISTANCE_GPS)) distanceGpsMeters else null,
                distanceStepsMeters = if (isVisibleOrRecording(WorkoutSensor.DISTANCE_STEPS)) distanceStepsRounded?.toFloat() else null,
                totalAscentMeters = if (isVisibleOrRecording(WorkoutSensor.TOTAL_ASCENT) && hasSeenAltitude) totalAscent.toFloat() else null,
                totalDescentMeters = if (isVisibleOrRecording(WorkoutSensor.TOTAL_DESCENT) && hasSeenAltitude) totalDescent.toFloat() else null,
                pressureHpa = if (isVisibleOrRecording(WorkoutSensor.PRESSURE)) pressureHpa?.toFloat() else null
            )
        } else {
            null
        }

        LoggedTick(point = point, liveMetricsMap = liveMetrics, liveSampleEntity = liveSample)
    }

    private fun buildLiveMetricsMap(
        distanceGpsMeters: Float?,
        speedGpsKmh: Float?,
        steps: Int?,
        stepsMin: Double?,
        distanceStepsMeters: Double?,
        speedStepsKmh: Double?,
        altitudeMeters: Double?,
        totalAscent: Double,
        totalDescent: Double,
        pressureHpa: Double?,
        calorieMin: Double?,
        calorieSum: Double?
    ): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        if (isVisibleOrRecording(WorkoutSensor.DISTANCE_GPS) && distanceGpsMeters != null) {
            map[WorkoutSensor.DISTANCE_GPS.id] = formatDistanceMetric(distanceGpsMeters.toDouble())
        }
        if (isVisibleOrRecording(WorkoutSensor.SPEED_GPS) && speedGpsKmh != null) {
            map[WorkoutSensor.SPEED_GPS.id] = String.format(Locale.US, "%.1f km/h", speedGpsKmh)
        }
        if (isVisibleOrRecording(WorkoutSensor.STEPS) && steps != null) {
            map[WorkoutSensor.STEPS.id] = steps.toString()
        }
        if (isVisibleOrRecording(WorkoutSensor.STEPS_PER_MINUTE) && stepsMin != null) {
            map[WorkoutSensor.STEPS_PER_MINUTE.id] = String.format(Locale.US, "%.0f/min", stepsMin)
        }
        if (isVisibleOrRecording(WorkoutSensor.DISTANCE_STEPS) && distanceStepsMeters != null) {
            map[WorkoutSensor.DISTANCE_STEPS.id] = formatDistanceMetric(distanceStepsMeters)
        }
        if (isVisibleOrRecording(WorkoutSensor.SPEED_STEPS) && speedStepsKmh != null) {
            map[WorkoutSensor.SPEED_STEPS.id] = String.format(Locale.US, "%.1f km/h", speedStepsKmh)
        }
        if (isVisibleOrRecording(WorkoutSensor.ALTITUDE) && altitudeMeters != null) {
            val normalized = if (kotlin.math.abs(altitudeMeters) < 0.5) 0.0 else altitudeMeters
            map[WorkoutSensor.ALTITUDE.id] = String.format(Locale.US, "%.0f m", normalized)
        }
        if (isVisibleOrRecording(WorkoutSensor.TOTAL_ASCENT) && altitudeMeters != null) {
            map[WorkoutSensor.TOTAL_ASCENT.id] = String.format(Locale.US, "+%.0f m", totalAscent)
        }
        if (isVisibleOrRecording(WorkoutSensor.TOTAL_DESCENT) && altitudeMeters != null) {
            map[WorkoutSensor.TOTAL_DESCENT.id] = String.format(Locale.US, "-%.0f m", totalDescent)
        }
        if (isVisibleOrRecording(WorkoutSensor.PRESSURE) && pressureHpa != null) {
            map[WorkoutSensor.PRESSURE.id] = String.format(Locale.US, "%.1f hPa", pressureHpa)
        }
        if (isVisibleOrRecording(WorkoutSensor.CALORIES_PER_MINUTE) && calorieMin != null) {
            map[WorkoutSensor.CALORIES_PER_MINUTE.id] = String.format(Locale.US, "%.1f kcal/m", calorieMin)
        }
        if (isVisibleOrRecording(WorkoutSensor.CALORIES_SUM) && calorieSum != null) {
            map[WorkoutSensor.CALORIES_SUM.id] = String.format(Locale.US, "%.0f kcal", calorieSum)
        }
        return map
    }

    suspend fun flushPoints() = withContext(Dispatchers.IO) {
        val toSave = synchronized(pointBuffer) {
            val copy = pointBuffer.toList()
            pointBuffer.clear()
            copy
        }
        if (toSave.isNotEmpty()) {
            workoutDao.insertPoints(toSave)
        }
    }

    fun onPauseOrResumeBoundary() {
        synchronized(elevationLock) {
            elevationProcessor.onPauseOrResumeBoundary()
            lastLoggedDistanceMeters = null
            lastAltitudeDurationSeconds = null
        }
    }

    fun buildFinalWorkoutEntity(
        baseWorkout: WorkoutEntity,
        durationSeconds: Long,
        totalDistanceGpsMeters: Double?,
        totalSteps: Int?,
        totalCalories: Double,
        allSavedPoints: List<WorkoutPointEntity>
    ): WorkoutEntity {
        val distSteps = totalSteps?.let { round2(it * (healthData.stepLength / 100.0)) }
        val distGps = totalDistanceGpsMeters?.let(::round2)
        val hours = durationSeconds / 3600.0
        val avgSpeedGps = if (distGps != null && distGps > 0.0 && hours > 0.0) round2((distGps / 1000.0) / hours) else null
        val avgSpeedSteps = if (distSteps != null && distSteps > 0.0 && hours > 0.0) round2((distSteps / 1000.0) / hours) else null

        val primaryDistMeters = distGps?.takeIf { it > 0.0 } ?: distSteps?.takeIf { it > 0.0 }
        val avgPace = if (primaryDistMeters != null && durationSeconds > 0L) {
            round2((durationSeconds / 60.0) / (primaryDistMeters / 1000.0))
        } else {
            null
        }

        val maxSpeed = max(maxSpeedGps, maxSpeedSteps).takeIf { it > 0.0 }?.let(::round2)
        val avgCadence = if (cadenceCount > 0) round2(cadenceSum / cadenceCount) else null
        val avgStepLength = if (distGps != null && distGps > 0.0 && totalSteps != null && totalSteps > 0) {
            round2(distGps / totalSteps)
        } else {
            null
        }

        val bestPace1km = computeBestPace1km(allSavedPoints)
        val hasAlt = minAltitude != null || maxAltitude != null

        return baseWorkout.copy(
            durationFormatted = formatElapsedTime(durationSeconds),
            durationSeconds = durationSeconds,
            steps = totalSteps,
            distanceSteps = distSteps,
            distanceGps = distGps,
            avgSpeedSteps = avgSpeedSteps,
            avgSpeedGps = avgSpeedGps,
            totalAscent = if (hasAlt) currentTotalAscent else null,
            totalDescent = if (hasAlt) currentTotalDescent else null,
            avgBpm = null,
            maxBpm = null,
            totalCalories = round2(totalCalories),
            maxCalorieMin = maxCalorieMin.takeIf { it > 0.0 }?.let(::round2),
            avgPace = avgPace,
            maxSpeed = maxSpeed,
            maxAltitude = maxAltitude?.let(::round2),
            minAltitude = minAltitude?.let(::round2),
            avgStepLength = avgStepLength,
            avgCadence = avgCadence,
            maxCadence = maxCadence.takeIf { it > 0.0 }?.let(::round2),
            maxPressure = maxPressure?.let(::round2),
            minPressure = minPressure?.let(::round2),
            bestPace1km = bestPace1km,
            isFinished = true,
            isSynced = false
        )
    }

    private fun computeBestPace1km(points: List<WorkoutPointEntity>): Double? {
        val range = ActivityDetailViewModel.findBest1kmSegmentIndices(points) ?: return null
        val startPt = points[range.first]
        val endPt = points[range.last]
        val startDist = (startPt.distanceGps ?: startPt.distanceSteps ?: 0).toDouble()
        val endDist = (endPt.distanceGps ?: endPt.distanceSteps ?: 0).toDouble()
        val deltaKm = (endDist - startDist) / 1000.0
        if (deltaKm <= 0.0) return null
        val startMs = com.example.sportapp.data.LapManager.parseElapsedMillis(startPt.time)
        val endMs = com.example.sportapp.data.LapManager.parseElapsedMillis(endPt.time)
        val deltaMin = (endMs - startMs) / 60_000.0
        return if (deltaMin > 0.0) round2(deltaMin / deltaKm) else null
    }

    companion object {
        private const val CADENCE_WINDOW_MS = 20_000L

        fun formatElapsedTime(seconds: Long): String {
            val safe = seconds.coerceAtLeast(0L)
            val h = safe / 3600L
            val m = (safe % 3600L) / 60L
            val s = safe % 60L
            return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
        }

        private fun formatDistanceMetric(meters: Double): String {
            return if (meters >= 1000.0) {
                String.format(Locale.US, "%.2f km", meters / 1000.0)
            } else {
                String.format(Locale.US, "%.0f m", meters)
            }
        }

        private fun round2(value: Double): Double = Math.round(value * 100.0) / 100.0
    }
}
