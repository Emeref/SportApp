package com.example.sportapp.presentation.workout

import com.example.sportapp.data.db.WorkoutDao
import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.data.model.SensorConfig
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.presentation.settings.HealthData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.*
import kotlin.math.max
import kotlin.math.roundToInt

class WorkoutLogger(
    private val workoutDao: WorkoutDao,
    private val workoutId: Long,
    private val healthData: HealthData,
    private val sensorConfigs: List<SensorConfig>,
    baseType: String = "Other",
    elevationSource: ElevationSource = ElevationSource.BAROMETER,
    isIndoor: Boolean = false
) {
    // Logika przewyższeń (filtracja medianowa + EMA + clamp pionowy + histereza + bramkowanie postoju)
    private val elevationLock = Any()
    private val elevationProcessor = ElevationProcessor(
        source = elevationSource,
        baseType = baseType,
        isIndoor = isIndoor
    )
    private var lastLoggedDurationSeconds: Long? = null
    private var lastAltitudeDurationSeconds: Long? = null
    private var lastLoggedDistanceMeters: Double? = null

    val currentTotalAscent: Double
        get() = synchronized(elevationLock) { Math.round(elevationProcessor.totalAscent * 100.0) / 100.0 }

    val currentTotalDescent: Double
        get() = synchronized(elevationLock) { Math.round(elevationProcessor.totalDescent * 100.0) / 100.0 }

    private val heartRates = mutableListOf<Float>()
    private var maxCalorieMin: Double = 0.0

    // Historia kroków do obliczania kadencji z ostatnich 20 sekund
    private val stepHistory = mutableListOf<Pair<Long, Int>>()
    private val CADENCE_WINDOW_MS = 20000L
    
    // Bufor punktów w RAM dla optymalizacji zapisu
    private val pointBuffer = mutableListOf<WorkoutPointEntity>()

    private fun Double?.round(decimals: Int = 2): Double? {
        if (this == null) return null
        return "%.${decimals}f".format(Locale.US, this).toDouble()
    }

    private fun isRecording(sensor: WorkoutSensor): Boolean {
        return sensorConfigs.find { it.sensorId == sensor.id }?.isRecording == true
    }

    fun getAvgBpm(): Int = if (heartRates.isNotEmpty()) heartRates.average().toInt() else 0
    
    fun getMaxCalorieMin(): Double = maxCalorieMin

    suspend fun logData(
        durationSeconds: Long,
        lat: Double? = null,
        lon: Double? = null,
        bpm: Float? = null,
        kroki: Int? = null,
        gpsDystans: Float? = null,
        predkoscGps: Float? = null,
        wysokosc: Double? = null,
        calorieMin: Double? = null,
        calorieSum: Double? = null,
        pressure: Double? = null,
        accuracy: Float? = null
    ): WorkoutPointEntity = withContext(Dispatchers.Default) {
        val h = durationSeconds / 3600
        val m = (durationSeconds % 3600) / 60
        val s = durationSeconds % 60
        val timeFormatted = String.format(Locale.US, "%02d:%02d:%02d", h, m, s)

        if (bpm != null && bpm > 0) heartRates.add(bpm)

        val activeTimeMs = durationSeconds * 1000L
        // Obliczanie stepsMin (kadencji) na podstawie okna 20 sekund aktywnego czasu (odporne na pauzę!)
        if (kroki != null) {
            stepHistory.add(activeTimeMs to kroki)
            // Usuwamy wpisy starsze niż 20 sekund aktywnego biegu
            stepHistory.removeAll { it.first < activeTimeMs - CADENCE_WINDOW_MS }
        }

        val stepsMin = if (stepHistory.size >= 2) {
            val (oldTime, oldSteps) = stepHistory.first()
            val (newTime, newSteps) = stepHistory.last()
            val timeDiffMin = (newTime - oldTime) / 60000.0
            val stepDiff = newSteps - oldSteps
            if (timeDiffMin > 0) (stepDiff / timeDiffMin) else 0.0
        } else if (kroki != null && kroki > 0 && durationSeconds > 0) {
            // Fallback na średnią globalną, jeśli mamy za mało danych w oknie (początek treningu)
            (kroki.toDouble() / (durationSeconds / 60.0))
        } else null

        val predkoscKroki = if (stepsMin != null && stepsMin > 0) (stepsMin * healthData.stepLength * 60.0) / 100000.0 else null
        val odlKrokiRounded = (kroki?.times(healthData.stepLength / 100.0))?.roundToInt()
        val gpsDystansRounded = gpsDystans?.roundToInt()

        if (calorieMin != null) {
            maxCalorieMin = max(maxCalorieMin, calorieMin)
        }

        // Logika przewyższeń przez deterministyczny ElevationProcessor (zabezpieczona przed wyścigiem z resumeWorkout)
        val tracksGps = isRecording(WorkoutSensor.DISTANCE_GPS) ||
            isRecording(WorkoutSensor.SPEED_GPS) ||
            isRecording(WorkoutSensor.MAP)
        val tracksSteps = isRecording(WorkoutSensor.STEPS) ||
            isRecording(WorkoutSensor.STEPS_PER_MINUTE) ||
            isRecording(WorkoutSensor.DISTANCE_STEPS) ||
            isRecording(WorkoutSensor.SPEED_STEPS)

        val effectiveSpeedGps = if (tracksGps) predkoscGps?.toDouble() else null
        val effectiveSpeedSteps = if (tracksSteps) predkoscKroki else null
        val effectiveStepsMin = if (tracksSteps) stepsMin else null
        val currentDistanceMeters = when {
            tracksGps && gpsDystans != null -> gpsDystans.toDouble()
            tracksSteps && odlKrokiRounded != null -> odlKrokiRounded.toDouble()
            else -> null
        }

        val (totalAscent, totalDescent) = synchronized(elevationLock) {
            val prevDuration = lastLoggedDurationSeconds
            lastLoggedDurationSeconds = durationSeconds

            val prevDist = lastLoggedDistanceMeters
            val deltaDistanceMeters = if (currentDistanceMeters != null && prevDist != null) {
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
                    deltaDistanceMeters = deltaDistanceMeters
                )
            }

            if (wysokosc != null) {
                val prevAltDuration = lastAltitudeDurationSeconds
                val dtSeconds = if (prevAltDuration != null && durationSeconds > prevAltDuration) {
                    (durationSeconds - prevAltDuration).toDouble()
                } else {
                    1.0
                }
                lastAltitudeDurationSeconds = durationSeconds
                elevationProcessor.addSample(
                    altitudeMeters = wysokosc,
                    dtSeconds = dtSeconds,
                    isMoving = isMoving
                )
            }
            elevationProcessor.totalAscent to elevationProcessor.totalDescent
        }

        val point = WorkoutPointEntity(
            workoutId = workoutId,
            time = timeFormatted,
            latitude = if (isRecording(WorkoutSensor.MAP)) lat else null,
            longitude = if (isRecording(WorkoutSensor.MAP)) lon else null,
            bpm = if (isRecording(WorkoutSensor.HEART_RATE)) bpm?.toInt() else null,
            steps = if (isRecording(WorkoutSensor.STEPS)) kroki else null,
            stepsMin = if (isRecording(WorkoutSensor.STEPS_PER_MINUTE)) stepsMin.round(2) else null,
            distanceSteps = if (isRecording(WorkoutSensor.DISTANCE_STEPS)) odlKrokiRounded else null,
            distanceGps = if (isRecording(WorkoutSensor.DISTANCE_GPS)) gpsDystansRounded else null,
            speedGps = if (isRecording(WorkoutSensor.SPEED_GPS)) predkoscGps?.toDouble().round(2) else null,
            speedSteps = if (isRecording(WorkoutSensor.SPEED_STEPS)) predkoscKroki.round(2) else null,
            altitude = if (isRecording(WorkoutSensor.ALTITUDE)) wysokosc.round(2) else null,
            horizontalAccuracy = if (isRecording(WorkoutSensor.MAP)) accuracy?.toDouble().round(2) else null,
            totalAscent = if (isRecording(WorkoutSensor.TOTAL_ASCENT)) totalAscent.round(2) else null,
            totalDescent = if (isRecording(WorkoutSensor.TOTAL_DESCENT)) totalDescent.round(2) else null,
            calorieMin = if (isRecording(WorkoutSensor.CALORIES_PER_MINUTE)) calorieMin.round(2) else null,
            calorieSum = if (isRecording(WorkoutSensor.CALORIES_SUM)) calorieSum.round(2) else null,
            pressure = if (isRecording(WorkoutSensor.PRESSURE)) pressure.round(2) else null
        )
        
        synchronized(pointBuffer) {
            pointBuffer.add(point)
        }
        point
    }

    /**
     * Zapisuje zbuforowane punkty do bazy danych.
     */
    suspend fun flushPoints() = withContext(Dispatchers.IO) {
        val pointsToSave = synchronized(pointBuffer) {
            val list = pointBuffer.toList()
            pointBuffer.clear()
            list
        }
        if (pointsToSave.isNotEmpty()) {
            workoutDao.insertPoints(pointsToSave)
        }
    }

    suspend fun getFinalStats(): Map<String, Any?> {
        return mapOf(
            "totalAscent" to currentTotalAscent,
            "totalDescent" to currentTotalDescent,
            "avgBpm" to if (heartRates.isNotEmpty()) heartRates.average() else null,
            "maxCalorieMin" to maxCalorieMin,
            "maxBpm" to if (heartRates.isNotEmpty()) heartRates.maxOrNull()?.toInt() else null
        )
    }

    fun onPauseOrResumeBoundary() {
        synchronized(elevationLock) {
            elevationProcessor.onPauseOrResumeBoundary()
            lastLoggedDistanceMeters = null
            lastAltitudeDurationSeconds = null
        }
    }

    fun seedFromExistingPoints(points: List<WorkoutPointEntity>) {
        if (points.isEmpty()) return
        points.forEach { pt ->
            pt.bpm?.let { if (it > 0) heartRates.add(it.toFloat()) }
            pt.calorieMin?.let { maxCalorieMin = max(maxCalorieMin, it) }
        }
        val lastWithAscent = points.lastOrNull { it.totalAscent != null }?.totalAscent
        val lastWithDescent = points.lastOrNull { it.totalDescent != null }?.totalDescent
        val lastAltitudePt = points.lastOrNull { it.altitude != null }
        val lastPt = points.last()
        synchronized(elevationLock) {
            elevationProcessor.seedFromRecovered(
                accumulatedAscent = lastWithAscent ?: 0.0,
                accumulatedDescent = lastWithDescent ?: 0.0,
                lastAltitude = lastAltitudePt?.altitude
            )
            lastLoggedDurationSeconds = OrphanedWorkoutRecoveryManager.parseElapsedSeconds(lastPt.time)
            lastAltitudeDurationSeconds = lastAltitudePt?.let { OrphanedWorkoutRecoveryManager.parseElapsedSeconds(it.time) }
            lastLoggedDistanceMeters = lastPt.distanceGps?.toDouble() ?: lastPt.distanceSteps?.toDouble()
        }
    }
}
