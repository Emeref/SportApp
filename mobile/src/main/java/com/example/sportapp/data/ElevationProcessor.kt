package com.example.sportapp.data

import com.example.sportapp.AppConstants
import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.data.model.BaseType
import kotlin.math.exp

enum class ElevationSource {
    BAROMETER,
    GPS,
    NONE
}

data class ElevationStepResult(
    val smoothedAltitude: Double?,
    val totalAscent: Double,
    val totalDescent: Double
)

data class ElevationSeriesResult(
    val totalAscent: Double,
    val totalDescent: Double,
    val minAltitude: Double?,
    val maxAltitude: Double?,
    val perPointAscent: List<Double?>,
    val perPointDescent: List<Double?>,
    val source: ElevationSource
)

/**
 * Deterministyczny silnik filtracji wysokości i zliczania przewyższeń (`totalAscent`/`totalDescent`),
 * identyczny z implementacją w module `:wear`.
 */
class ElevationProcessor(
    private val source: ElevationSource = ElevationSource.BAROMETER,
    baseType: String = BaseType.OTHER,
    isIndoor: Boolean = false,
    private val medianWindowSize: Int = defaultMedianWindowSizeFor(source, isIndoor),
    private val emaTimeConstantSeconds: Double = defaultEmaTauSecondsFor(source, isIndoor),
    private val hysteresisThresholdMeters: Double = defaultThresholdFor(source, isIndoor),
    private val maxAscentSpeedMps: Double = defaultMaxAscentSpeedFor(baseType, source, isIndoor),
    private val maxDescentSpeedMps: Double = defaultMaxDescentSpeedFor(baseType, source, isIndoor),
    private val stationaryGatingEnabled: Boolean = isStationaryGatingEnabledFor(baseType, source, isIndoor),
    private val stationaryReanchorSeconds: Double = DEFAULT_STATIONARY_REANCHOR_SECONDS
) {
    private enum class Trend {
        FLAT,
        ASCENDING,
        DESCENDING
    }

    private val medianWindow = ArrayDeque<Double>(medianWindowSize)
    private var samplesSinceAnchor: Int = 0
    private var lastClampedAltitude: Double? = null
    private var emaAltitude: Double? = null
    private var referenceAltitude: Double? = null
    private var trend: Trend = Trend.FLAT
    private var stationarySecondsAcc: Double = 0.0

    var totalAscent: Double = 0.0
        private set
    var totalDescent: Double = 0.0
        private set

    fun addSample(
        altitudeMeters: Double?,
        dtSeconds: Double = 1.0,
        isMoving: Boolean = true
    ): ElevationStepResult {
        if (altitudeMeters == null || !altitudeMeters.isFinite()) {
            return ElevationStepResult(emaAltitude, totalAscent, totalDescent)
        }
        val safeDt = if (dtSeconds.isFinite() && dtSeconds > 0.0) dtSeconds else 1.0

        // 1. Filtr medianowy
        if (medianWindow.size >= medianWindowSize) {
            medianWindow.removeFirst()
        }
        medianWindow.addLast(altitudeMeters)
        samplesSinceAnchor++
        val medianAlt = computeMedian(medianWindow)

        // Rozgrzewka okna (pierwsze 3 próbki): stabilizujemy punkt odniesienia bez fałszywych pików startowych
        val warmupLimit = minOf(WARMUP_SAMPLES, medianWindowSize)
        if (samplesSinceAnchor <= warmupLimit) {
            lastClampedAltitude = medianAlt
            emaAltitude = medianAlt
            referenceAltitude = medianAlt
            trend = Trend.FLAT
            stationarySecondsAcc = 0.0
            return ElevationStepResult(medianAlt, totalAscent, totalDescent)
        }

        // 2. Ograniczenie fizycznej prędkości pionowej (względem poprzedniej przefiltrowanej mediany,
        //    a nie opóźnionego EMA — dzięki temu stałe podejście 1 m/s nie jest sztucznie przycinane!)
        val prevClamped = lastClampedAltitude
        val effectiveDt = safeDt.coerceAtLeast(0.1)
        val maxUpDelta = maxAscentSpeedMps * effectiveDt
        val maxDownDelta = maxDescentSpeedMps * effectiveDt
        val clamped = if (prevClamped == null) {
            medianAlt
        } else {
            medianAlt.coerceIn(prevClamped - maxDownDelta, prevClamped + maxUpDelta)
        }
        lastClampedAltitude = clamped

        // 3. Time-aware EMA
        val prevEma = emaAltitude
        val smoothed = if (prevEma == null || emaTimeConstantSeconds <= 0.0) {
            clamped
        } else {
            val alpha = (1.0 - exp(-safeDt / emaTimeConstantSeconds)).coerceIn(0.05, 1.0)
            alpha * clamped + (1.0 - alpha) * prevEma
        }
        emaAltitude = smoothed

        // 4. Bramkowanie postoju
        val effectivelyMoving = !stationaryGatingEnabled || isMoving
        if (!effectivelyMoving) {
            if (referenceAltitude == null) {
                referenceAltitude = smoothed
            } else {
                stationarySecondsAcc += safeDt
                if (stationarySecondsAcc >= stationaryReanchorSeconds) {
                    referenceAltitude = smoothed
                    trend = Trend.FLAT
                }
            }
            return ElevationStepResult(smoothed, totalAscent, totalDescent)
        }
        stationarySecondsAcc = 0.0

        // 5. Histereza kierunkowa (śledzenie szczytu/doliny bez strat kwantyzacyjnych na szczytach)
        val ref = referenceAltitude
        if (ref == null) {
            referenceAltitude = smoothed
            trend = Trend.FLAT
        } else {
            when (trend) {
                Trend.FLAT -> {
                    val diff = smoothed - ref
                    if (diff >= hysteresisThresholdMeters) {
                        totalAscent += diff
                        referenceAltitude = smoothed
                        trend = Trend.ASCENDING
                    } else if (diff <= -hysteresisThresholdMeters) {
                        totalDescent += -diff
                        referenceAltitude = smoothed
                        trend = Trend.DESCENDING
                    }
                }
                Trend.ASCENDING -> {
                    if (smoothed > ref) {
                        totalAscent += smoothed - ref
                        referenceAltitude = smoothed
                    } else if (ref - smoothed >= hysteresisThresholdMeters) {
                        totalDescent += ref - smoothed
                        referenceAltitude = smoothed
                        trend = Trend.DESCENDING
                    }
                }
                Trend.DESCENDING -> {
                    if (smoothed < ref) {
                        totalDescent += ref - smoothed
                        referenceAltitude = smoothed
                    } else if (smoothed - ref >= hysteresisThresholdMeters) {
                        totalAscent += smoothed - ref
                        referenceAltitude = smoothed
                        trend = Trend.ASCENDING
                    }
                }
            }
        }

        return ElevationStepResult(smoothed, totalAscent, totalDescent)
    }

    fun onPauseOrResumeBoundary() {
        medianWindow.clear()
        samplesSinceAnchor = 0
        lastClampedAltitude = null
        emaAltitude = null
        referenceAltitude = null
        trend = Trend.FLAT
        stationarySecondsAcc = 0.0
    }

    fun seedFromRecovered(
        accumulatedAscent: Double,
        accumulatedDescent: Double,
        lastAltitude: Double?
    ) {
        totalAscent = accumulatedAscent.coerceAtLeast(0.0)
        totalDescent = accumulatedDescent.coerceAtLeast(0.0)
        medianWindow.clear()
        trend = Trend.FLAT
        stationarySecondsAcc = 0.0
        if (lastAltitude != null && lastAltitude.isFinite()) {
            medianWindow.addLast(lastAltitude)
            samplesSinceAnchor = WARMUP_SAMPLES
            lastClampedAltitude = lastAltitude
            emaAltitude = lastAltitude
            referenceAltitude = lastAltitude
        } else {
            samplesSinceAnchor = 0
            lastClampedAltitude = null
            emaAltitude = null
            referenceAltitude = null
        }
    }

    fun reset() {
        medianWindow.clear()
        samplesSinceAnchor = 0
        lastClampedAltitude = null
        emaAltitude = null
        referenceAltitude = null
        trend = Trend.FLAT
        stationarySecondsAcc = 0.0
        totalAscent = 0.0
        totalDescent = 0.0
    }

    companion object {
        const val DEFAULT_MEDIAN_WINDOW_SIZE = 5
        const val INDOOR_MEDIAN_WINDOW_SIZE = 3
        const val WARMUP_SAMPLES = 3
        const val DEFAULT_EMA_TAU_SECONDS = 4.481420117724551
        const val INDOOR_EMA_TAU_SECONDS = 1.0
        const val DEFAULT_MAX_VERTICAL_SPEED_MPS = 2.5
        const val FAST_DESCENT_MAX_VERTICAL_SPEED_MPS = 5.0
        const val INDOOR_MAX_ASCENT_SPEED_MPS = 3.0
        const val INDOOR_MAX_DESCENT_SPEED_MPS = 6.0
        const val DEFAULT_STATIONARY_REANCHOR_SECONDS = 10.0
        const val MOVING_SPEED_THRESHOLD_KMH = 0.5
        const val MOVING_DISTANCE_DELTA_METERS = 3.0

        private val VERTICAL_BASE_TYPES = setOf(
            BaseType.STAIR_CLIMBING,
            BaseType.STAIR_CLIMBING_MACHINE,
            BaseType.ROCK_CLIMBING,
            BaseType.BOULDERING
        )

        private val FAST_VERTICAL_BASE_TYPES = setOf(
            BaseType.SKIING,
            BaseType.SNOWBOARDING
        )

        private fun isIndoorBarometer(source: ElevationSource, isIndoor: Boolean): Boolean =
            isIndoor && source == ElevationSource.BAROMETER

        fun defaultMedianWindowSizeFor(source: ElevationSource, isIndoor: Boolean = false): Int =
            if (isIndoorBarometer(source, isIndoor)) INDOOR_MEDIAN_WINDOW_SIZE
            else DEFAULT_MEDIAN_WINDOW_SIZE

        fun defaultEmaTauSecondsFor(source: ElevationSource, isIndoor: Boolean = false): Double =
            if (isIndoorBarometer(source, isIndoor)) INDOOR_EMA_TAU_SECONDS
            else DEFAULT_EMA_TAU_SECONDS

        fun defaultThresholdFor(source: ElevationSource, isIndoor: Boolean = false): Double = when {
            source == ElevationSource.GPS -> AppConstants.ELEVATION_THRESHOLD_GPS
            isIndoorBarometer(source, isIndoor) -> AppConstants.ELEVATION_THRESHOLD_INDOOR_BAROMETER
            else -> AppConstants.ELEVATION_THRESHOLD_BAROMETER
        }

        fun defaultMaxAscentSpeedFor(
            baseType: String,
            source: ElevationSource = ElevationSource.BAROMETER,
            isIndoor: Boolean = false
        ): Double = when {
            isIndoorBarometer(source, isIndoor) -> INDOOR_MAX_ASCENT_SPEED_MPS
            baseType in FAST_VERTICAL_BASE_TYPES -> FAST_DESCENT_MAX_VERTICAL_SPEED_MPS
            else -> DEFAULT_MAX_VERTICAL_SPEED_MPS
        }

        fun defaultMaxDescentSpeedFor(
            baseType: String,
            source: ElevationSource = ElevationSource.BAROMETER,
            isIndoor: Boolean = false
        ): Double = when {
            isIndoorBarometer(source, isIndoor) -> INDOOR_MAX_DESCENT_SPEED_MPS
            baseType in FAST_VERTICAL_BASE_TYPES -> FAST_DESCENT_MAX_VERTICAL_SPEED_MPS
            else -> DEFAULT_MAX_VERTICAL_SPEED_MPS
        }

        fun isStationaryGatingEnabledFor(
            baseType: String,
            source: ElevationSource = ElevationSource.BAROMETER,
            isIndoor: Boolean = false
        ): Boolean = !isIndoorBarometer(source, isIndoor) && baseType !in VERTICAL_BASE_TYPES

        fun inferMoving(
            speedGpsKmh: Double?,
            speedStepsKmh: Double?,
            stepsPerMin: Double?,
            deltaDistanceMeters: Double?
        ): Boolean {
            val hasMovementTelemetry = speedGpsKmh != null ||
                speedStepsKmh != null ||
                stepsPerMin != null ||
                deltaDistanceMeters != null
            if (!hasMovementTelemetry) return true
            if (speedGpsKmh != null && speedGpsKmh >= MOVING_SPEED_THRESHOLD_KMH) return true
            if (speedStepsKmh != null && speedStepsKmh >= MOVING_SPEED_THRESHOLD_KMH) return true
            if (stepsPerMin != null && stepsPerMin > 0.0) return true
            if (deltaDistanceMeters != null && deltaDistanceMeters >= MOVING_DISTANCE_DELTA_METERS) return true
            return false
        }

        fun inferSourceFromPoints(
            points: List<WorkoutPointEntity>,
            isIndoor: Boolean = false
        ): ElevationSource {
            return if (points.any { it.pressure != null && it.pressure > 0.0 }) {
                ElevationSource.BAROMETER
            } else if (isIndoor && points.any { it.altitude != null && it.altitude.isFinite() }) {
                ElevationSource.BAROMETER
            } else if (points.any { it.altitude != null && it.altitude.isFinite() }) {
                ElevationSource.GPS
            } else {
                ElevationSource.NONE
            }
        }

        fun processPoints(
            points: List<WorkoutPointEntity>,
            baseType: String = BaseType.OTHER,
            sourceOverride: ElevationSource? = null,
            isIndoor: Boolean = false
        ): ElevationSeriesResult {
            val resolvedSource = sourceOverride ?: inferSourceFromPoints(points, isIndoor = isIndoor)
            val processor = ElevationProcessor(
                source = resolvedSource,
                baseType = baseType,
                isIndoor = isIndoor
            )
            val perPointAscent = ArrayList<Double?>(points.size)
            val perPointDescent = ArrayList<Double?>(points.size)
            var minAlt: Double? = null
            var maxAlt: Double? = null
            var prevAltitudeElapsedSec: Long? = null
            var prevDistMeters: Double? = null
            var hasSeenAltitude = false

            for (index in points.indices) {
                val pt = points[index]
                val elapsedSec = parseTimeSeconds(pt.time)

                val currentDist = pt.distanceGps?.toDouble() ?: pt.distanceSteps?.toDouble()
                val deltaDist = if (currentDist != null && prevDistMeters != null) {
                    (currentDist - prevDistMeters).coerceAtLeast(0.0)
                } else {
                    null
                }
                if (currentDist != null) {
                    prevDistMeters = currentDist
                }

                val isMoving = if (index == 0) {
                    true
                } else {
                    inferMoving(
                        speedGpsKmh = pt.speedGps,
                        speedStepsKmh = pt.speedSteps,
                        stepsPerMin = pt.stepsMin,
                        deltaDistanceMeters = deltaDist
                    )
                }

                val alt = pt.altitude
                if (alt != null && alt.isFinite()) {
                    val dtSeconds = if (prevAltitudeElapsedSec != null && elapsedSec != null && elapsedSec > prevAltitudeElapsedSec) {
                        (elapsedSec - prevAltitudeElapsedSec).toDouble()
                    } else {
                        1.0
                    }
                    if (elapsedSec != null) {
                        prevAltitudeElapsedSec = elapsedSec
                    }
                    hasSeenAltitude = true
                    if (minAlt == null || alt < minAlt) minAlt = alt
                    if (maxAlt == null || alt > maxAlt) maxAlt = alt
                    processor.addSample(
                        altitudeMeters = alt,
                        dtSeconds = dtSeconds,
                        isMoving = isMoving
                    )
                }

                if (hasSeenAltitude) {
                    perPointAscent.add(round2(processor.totalAscent))
                    perPointDescent.add(round2(processor.totalDescent))
                } else {
                    perPointAscent.add(null)
                    perPointDescent.add(null)
                }
            }

            return ElevationSeriesResult(
                totalAscent = round2(processor.totalAscent),
                totalDescent = round2(processor.totalDescent),
                minAltitude = minAlt,
                maxAltitude = maxAlt,
                perPointAscent = perPointAscent,
                perPointDescent = perPointDescent,
                source = resolvedSource
            )
        }

        private fun round2(value: Double): Double = Math.round(value * 100.0) / 100.0

        private fun parseTimeSeconds(time: String): Long? {
            if (time.isBlank()) return null
            val parts = time.trim().split(":")
            return try {
                when (parts.size) {
                    3 -> parts[0].toLong() * 3600L + parts[1].toLong() * 60L + parts[2].toLong()
                    2 -> parts[0].toLong() * 60L + parts[1].toLong()
                    else -> null
                }
            } catch (_: NumberFormatException) {
                null
            }
        }

        private fun computeMedian(window: ArrayDeque<Double>): Double {
            val sorted = window.sorted()
            val mid = sorted.size / 2
            return if (sorted.size % 2 == 1) {
                sorted[mid]
            } else {
                (sorted[mid - 1] + sorted[mid]) / 2.0
            }
        }
    }
}
