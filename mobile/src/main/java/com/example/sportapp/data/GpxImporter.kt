package com.example.sportapp.data

import com.example.sportapp.MobileTexts
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.data.model.BaseType
import com.example.sportapp.presentation.settings.HealthData
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutLap
import com.example.sportapp.data.model.WorkoutSensor
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale
import javax.inject.Inject

class GpxImporter @Inject constructor() {

    data class ImportResult(
        val workout: WorkoutEntity,
        val points: List<WorkoutPointEntity>,
        val laps: List<WorkoutLap>,
        val warnings: List<String>
    )

    fun importGpx(
        inputStream: InputStream,
        definition: WorkoutDefinition,
        healthData: HealthData,
        texts: MobileTexts,
        maxBytes: Long = ImportSecurityGuards.MAX_IMPORT_BYTES,
        maxPoints: Int = ImportSecurityGuards.MAX_IMPORT_POINTS
    ): ImportResult {
        val rawPoints = parseGpx(inputStream, maxBytes, maxPoints)
        if (rawPoints.isEmpty()) throw Exception(texts.GPX_NO_POINTS)

        val startTime = rawPoints.first().timestamp
        val endTime = rawPoints.last().timestamp
        require(endTime >= startTime) { "Invalid GPX timestamps: endTime before startTime" }
        val durationSeconds = (endTime - startTime) / 1000

        val workoutPoints = mutableListOf<WorkoutPointEntity>()
        var totalDistance = 0.0
        val elevationProcessor = ElevationProcessor(
            source = ElevationSource.GPS,
            baseType = definition.baseType
        )
        
        var hasHr = false
        var hasEle = false
        var hasCadence = false
        val baseMet = resolveBaseMet(definition.baseType)
        val safeWeightKg = if (healthData.weight > 0.0) healthData.weight else 75.0
        var runningCalories = 0.0
        var lastElevationTimestampMs: Long? = null

        for (i in rawPoints.indices) {
            val p = rawPoints[i]
            var speedGpsVal = 0.0
            var dtSeconds = 0.0
            var segmentDistance = 0.0
            if (i > 0) {
                val prev = rawPoints[i - 1]
                segmentDistance = calculateDistance(prev.lat, prev.lon, p.lat, p.lon)
                totalDistance += segmentDistance

                val timeDiff = (p.timestamp - prev.timestamp) / 1000.0
                if (timeDiff > 0) {
                    dtSeconds = timeDiff
                    speedGpsVal = (segmentDistance / timeDiff) * 3.6
                }
            }

            if (p.ele != null) {
                val eleDtSeconds = lastElevationTimestampMs?.let { prevTs ->
                    val diff = (p.timestamp - prevTs) / 1000.0
                    if (diff > 0.0) diff else 1.0
                } ?: 1.0
                lastElevationTimestampMs = p.timestamp
                val isMoving = if (i == 0) {
                    true
                } else {
                    ElevationProcessor.inferMoving(
                        speedGpsKmh = if (dtSeconds > 0.0) speedGpsVal else null,
                        speedStepsKmh = null,
                        stepsPerMin = p.cadence?.toDouble(),
                        deltaDistanceMeters = segmentDistance
                    )
                }
                elevationProcessor.addSample(
                    altitudeMeters = p.ele,
                    dtSeconds = eleDtSeconds,
                    isMoving = isMoving
                )
            }
            val currentAscent = elevationProcessor.totalAscent
            val currentDescent = elevationProcessor.totalDescent

            if (p.hr != null) hasHr = true
            if (p.ele != null) hasEle = true
            if (p.cadence != null) hasCadence = true

            val calMinNow = if (p.hr != null && p.hr > 0) {
                calculateHrrCaloriesPerMinute(p.hr.toFloat(), healthData, safeWeightKg, baseMet)
            } else {
                calculateMetCaloriesPerMinute(baseMet, safeWeightKg)
            }
            if (dtSeconds > 0.0) {
                runningCalories += calMinNow * (dtSeconds / 60.0)
            }

            val seconds = (p.timestamp - startTime) / 1000
            val h = seconds / 3600
            val m = (seconds % 3600) / 60
            val s = seconds % 60
            val timeStr = String.format(Locale.US, "%02d:%02d:%02d", h, m, s)

            workoutPoints.add(WorkoutPointEntity(
                workoutId = 0,
                time = timeStr,
                latitude = p.lat,
                longitude = p.lon,
                bpm = p.hr,
                steps = null,
                stepsMin = p.cadence?.toDouble(),
                distanceSteps = null,
                distanceGps = totalDistance.toInt(),
                speedGps = speedGpsVal,
                speedSteps = null,
                altitude = p.ele,
                horizontalAccuracy = null,
                totalAscent = currentAscent,
                totalDescent = currentDescent,
                calorieMin = calMinNow,
                calorieSum = runningCalories,
                pressure = null
            ))
        }

        val avgBpm = workoutPoints.mapNotNull { it.bpm }.average().takeIf { !it.isNaN() }
        val maxBpm = workoutPoints.mapNotNull { it.bpm }.maxOrNull()
        val calories = if (runningCalories > 0.0) {
            runningCalories
        } else {
            estimateCalories(definition, durationSeconds, avgBpm, healthData)
        }

        val workout = WorkoutEntity(
            activityName = definition.name,
            baseType = definition.baseType,
            startTime = startTime,
            durationSeconds = durationSeconds,
            durationFormatted = formatDuration(durationSeconds),
            distanceGps = totalDistance,
            totalCalories = calories,
            avgBpm = avgBpm,
            maxBpm = maxBpm,
            totalAscent = elevationProcessor.totalAscent,
            totalDescent = elevationProcessor.totalDescent,
            avgSpeedGps = if (durationSeconds > 0) (totalDistance / durationSeconds) * 3.6 else 0.0,
            maxSpeed = workoutPoints.mapNotNull { it.speedGps }.maxOrNull(),
            maxAltitude = workoutPoints.mapNotNull { it.altitude }.maxOrNull(),
            minAltitude = workoutPoints.mapNotNull { it.altitude }.minOrNull(),
            autoLapDistance = definition.autoLapDistance
        )

        val laps = generateLaps(workoutPoints, definition.autoLapDistance ?: 1000.0)
        val warnings = getCompatibilityWarnings(definition, hasHr, hasEle, hasCadence, texts)

        return ImportResult(workout, workoutPoints, laps, warnings)
    }

    private fun parseGpx(
        inputStream: InputStream,
        maxBytes: Long,
        maxPoints: Int
    ): List<RawPoint> {
        val points = mutableListOf<RawPoint>()
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = false
        }
        val parser = factory.newPullParser()
        runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
        parser.setInput(BoundedInputStream(inputStream, maxBytes), "UTF-8")

        var eventType = parser.eventType
        while (eventType != XmlPullParser.START_TAG && eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.DOCDECL) {
                throw IllegalArgumentException("DOCTYPE declarations are not allowed in GPX files")
            }
            eventType = parser.nextToken()
        }

        var currentLat: Double? = null
        var currentLon: Double? = null
        var currentEle: Double? = null
        var currentTime: Long? = null
        var currentHr: Int? = null
        var currentCadence: Int? = null
        var text: String? = null

        while (eventType != XmlPullParser.END_DOCUMENT) {
            val tagName = parser.name
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    if (tagName == "trkpt") {
                        currentLat = parser.getAttributeValue(null, "lat")?.toDoubleOrNull()
                        currentLon = parser.getAttributeValue(null, "lon")?.toDoubleOrNull()
                        currentEle = null
                        currentTime = null
                        currentHr = null
                        currentCadence = null
                    }
                }
                XmlPullParser.TEXT -> {
                    text = parser.text
                }
                XmlPullParser.END_TAG -> {
                    when (tagName) {
                        "ele" -> currentEle = text?.toDoubleOrNull()?.takeIf { it.isFinite() }
                        "time" -> currentTime = text?.let {
                            try {
                                Instant.parse(it).toEpochMilli()
                            } catch (e: Exception) {
                                try {
                                    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).parse(it)?.time
                                } catch (e2: Exception) {
                                    null
                                }
                            }
                        }
                        "hr", "gpxtpx:hr" -> currentHr = text?.toIntOrNull()
                        "cad", "gpxtpx:cad" -> currentCadence = text?.toIntOrNull()
                        "trkpt" -> {
                            val lat = currentLat
                            val lon = currentLon
                            val ts = currentTime
                            if (lat != null && lon != null && ts != null && ts > 0L) {
                                require(ImportSecurityGuards.isValidCoordinatePair(lat, lon)) {
                                    "Invalid GPS coordinates in GPX trackpoint ($lat, $lon)"
                                }
                                if (points.size >= maxPoints) {
                                    throw IllegalArgumentException("GPX file exceeds maximum allowed points ($maxPoints)")
                                }
                                points.add(RawPoint(lat, lon, ts, currentEle, currentHr, currentCadence))
                            }
                        }
                    }
                }
            }
            eventType = parser.next()
        }
        return points
    }

    private fun calculateDistance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0 // Earth radius in meters
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
                Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
                Math.sin(dLon / 2) * Math.sin(dLon / 2)
        val c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a))
        return r * c
    }

    private fun getCompatibilityWarnings(definition: WorkoutDefinition, hasHr: Boolean, hasEle: Boolean, hasCadence: Boolean, texts: MobileTexts): List<String> {
        val warnings = mutableListOf<String>()
        val supportedSensors = definition.sensors.filter { it.isRecording }.map { it.sensorId }
        
        if (hasHr && !supportedSensors.contains(WorkoutSensor.HEART_RATE.id)) {
            warnings.add(texts.GPX_WARN_HR)
        }
        if (hasEle && !supportedSensors.contains(WorkoutSensor.ALTITUDE.id)) {
            warnings.add(texts.GPX_WARN_ELE)
        }
        if (hasCadence && !supportedSensors.contains(WorkoutSensor.STEPS_PER_MINUTE.id)) {
            warnings.add(texts.GPX_WARN_CADENCE)
        }
        
        return warnings
    }

    private fun resolveBaseMet(baseType: String): Double {
        return when (baseType) {
            BaseType.RUNNING, BaseType.TREADMILL_RUNNING -> 10.0
            BaseType.CYCLING, BaseType.MOUNTAIN_BIKING, BaseType.ROAD_BIKING -> 8.0
            BaseType.WALKING, BaseType.SPEED_WALKING -> 4.0
            BaseType.HIKING -> 6.0
            BaseType.SWIMMING_POOL, BaseType.SWIMMING_OPEN_WATER -> 8.0
            BaseType.STRENGTH_TRAINING, BaseType.CALISTHENICS -> 5.0
            BaseType.HIIT -> 12.0
            BaseType.YOGA, BaseType.PILATES -> 3.0
            BaseType.FOOTBALL, BaseType.BASKETBALL -> 8.0
            else -> 6.0
        }
    }

    private fun calculateMetCaloriesPerMinute(met: Double, weightKg: Double): Double {
        return (met * 3.5 * weightKg) / 200.0
    }

    private fun calculateHrrCaloriesPerMinute(
        hr: Float,
        healthData: HealthData,
        safeWeightKg: Double,
        fallbackMet: Double
    ): Double {
        val reserve = healthData.maxHR - healthData.restingHR
        if (hr <= 0f || reserve <= 0) {
            return calculateMetCaloriesPerMinute(fallbackMet, safeWeightKg)
        }
        if (hr < healthData.restingHR) {
            // Below resting HR: basal/light effort ~1.2 MET
            return calculateMetCaloriesPerMinute(1.2, safeWeightKg)
        }
        val intensity = ((hr - healthData.restingHR) / reserve.toDouble()).coerceIn(0.0, 1.5)
        val estimatedVo2 = (intensity * 40.0) + 3.5
        return (estimatedVo2 * safeWeightKg / 1000.0) * 5.0
    }

    private fun estimateCalories(
        definition: WorkoutDefinition,
        durationSeconds: Long,
        avgBpm: Double?,
        healthData: HealthData
    ): Double {
        val durationMinutes = durationSeconds / 60.0
        if (durationMinutes <= 0.0) return 0.0
        val baseMet = resolveBaseMet(definition.baseType)
        val safeWeightKg = if (healthData.weight > 0.0) healthData.weight else 75.0

        val calPerMin = if (avgBpm != null && avgBpm > 0.0) {
            calculateHrrCaloriesPerMinute(avgBpm.toFloat(), healthData, safeWeightKg, baseMet)
        } else {
            calculateMetCaloriesPerMinute(baseMet, safeWeightKg)
        }
        return calPerMin * durationMinutes
    }

    private fun generateLaps(points: List<WorkoutPointEntity>, lapDistanceMeters: Double): List<WorkoutLap> {
        val laps = mutableListOf<WorkoutLap>()
        var currentLapStartIdx = 0
        var lastLapDistance = 0.0
        var lapNumber = 1

        for (i in points.indices) {
            val currentDistance = points[i].distanceGps?.toDouble() ?: 0.0
            if (currentDistance - lastLapDistance >= lapDistanceMeters || i == points.size - 1) {
                val lapPoints = points.subList(currentLapStartIdx, i + 1)
                if (lapPoints.isEmpty()) continue

                val lapDist = currentDistance - lastLapDistance
                val firstP = lapPoints.first()
                val lastP = lapPoints.last()
                
                val startMillis = LapManager.parseElapsedMillis(firstP.time)
                val endMillis = LapManager.parseElapsedMillis(lastP.time)
                val lapDurationSec = if (endMillis >= startMillis) {
                    (endMillis - startMillis) / 1000L
                } else {
                    lapPoints.size.toLong()
                }
                
                val avgSpeed = if (lapDurationSec > 0) (lapDist / lapDurationSec) * 3.6 else 0.0
                val avgHr = lapPoints.mapNotNull { it.bpm }.average().toInt().takeIf { it > 0 } ?: 0
                
                laps.add(WorkoutLap(
                    workoutId = 0,
                    lapNumber = lapNumber++,
                    durationMillis = lapDurationSec * 1000,
                    distanceMeters = lapDist,
                    avgPaceSecondsPerKm = if (lapDist > 10) (lapDurationSec / (lapDist / 1000.0)).toInt() else 0,
                    avgSpeed = avgSpeed,
                    maxSpeed = lapPoints.mapNotNull { it.speedGps }.maxOrNull() ?: 0.0,
                    avgHeartRate = avgHr,
                    maxHeartRate = lapPoints.mapNotNull { it.bpm }.maxOrNull() ?: 0,
                    totalAscent = (lastP.totalAscent ?: 0.0) - (firstP.totalAscent ?: 0.0),
                    totalDescent = (lastP.totalDescent ?: 0.0) - (firstP.totalDescent ?: 0.0),
                    startLocationIndex = currentLapStartIdx,
                    endLocationIndex = i
                ))
                
                lastLapDistance = currentDistance
                currentLapStartIdx = i
            }
        }
        return laps
    }

    private fun formatDuration(seconds: Long): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    private data class RawPoint(
        val lat: Double,
        val lon: Double,
        val timestamp: Long,
        val ele: Double?,
        val hr: Int?,
        val cadence: Int?
    )
}
