package com.example.sportapp.presentation.livetracking

import com.example.sportapp.data.db.LiveMetricSampleEntity
import java.util.Locale
import kotlin.math.abs

data class ParsedLiveMetricSample(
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
) {
    fun hasAnyMetric(): Boolean =
        bpm != null ||
            speedGps != null ||
            speedSteps != null ||
            altitude != null ||
            stepsMin != null ||
            calorieMin != null ||
            calorieSum != null ||
            distanceGpsMeters != null ||
            distanceStepsMeters != null ||
            totalAscentMeters != null ||
            totalDescentMeters != null ||
            pressureHpa != null
}

object LiveMetricParser {
    const val BUCKET_SECONDS = 3L

    private val NUMBER_AND_UNIT_REGEX = Regex("""^\s*([+-]?\d+(?:[.,]\d+)?)\s*(.*)$""")

    private val BPM_RANGE = 20f..250f
    private val PRESSURE_RANGE = 300f..1200f
    private val ALTITUDE_RANGE = -500f..9000f

    fun computeBucket(elapsedSeconds: Long): Int =
        (elapsedSeconds.coerceAtLeast(0L) / BUCKET_SECONDS)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()

    fun parseNumber(raw: String?): Pair<Float, String>? {
        if (raw.isNullOrBlank()) return null
        val match = NUMBER_AND_UNIT_REGEX.matchEntire(raw) ?: return null
        val normalized = match.groupValues[1].replace(',', '.')
        val value = normalized.toFloatOrNull() ?: return null
        if (!value.isFinite()) return null
        val unit = match.groupValues[2].trim().lowercase(Locale.US)
        return value to unit
    }

    fun parseMetrics(
        metrics: Map<String, String>,
        elapsedSeconds: Long,
        recordedAtMillis: Long,
        rawMetrics: Map<String, Double>? = null
    ): ParsedLiveMetricSample {
        val safeElapsed = elapsedSeconds.coerceAtLeast(0L)

        fun rawOrParsed(
            key: String,
            transform: (value: Float, unit: String) -> Float?
        ): Float? {
            val rawDouble = rawMetrics?.get(key)
            if (rawDouble != null && rawDouble.isFinite()) {
                val rawFloat = rawDouble.toFloat()
                if (rawFloat.isFinite()) {
                    return transform(rawFloat, "")
                }
                return null
            }
            val (value, unit) = parseNumber(metrics[key]) ?: return null
            return transform(value, unit)
        }

        val bpm = rawOrParsed("bpm") { value, _ ->
            value.takeIf { it in BPM_RANGE }
        }
        val speedGps = rawOrParsed("speedGps") { value, _ ->
            value.takeIf { it >= 0f }
        }
        val speedSteps = rawOrParsed("speedSteps") { value, _ ->
            value.takeIf { it >= 0f }
        }
        val altitude = rawOrParsed("altitude") { value, _ ->
            value.takeIf { it in ALTITUDE_RANGE }
        }
        val stepsMin = rawOrParsed("stepsMin") { value, _ ->
            value.takeIf { it >= 0f }
        }
        val calorieMin = rawOrParsed("calorieMin") { value, _ ->
            value.takeIf { it >= 0f }
        }
        val calorieSum = rawOrParsed("calorieSum") { value, _ ->
            value.takeIf { it >= 0f }
        }
        val distanceGpsMeters = rawOrParsed("distanceGps") { value, unit ->
            if (value < 0f) null else if (unit == "km") value * 1000f else value
        }
        val distanceStepsMeters = rawOrParsed("distanceSteps") { value, unit ->
            if (value < 0f) null else if (unit == "km") value * 1000f else value
        }
        val totalAscentMeters = rawOrParsed("totalAscent") { value, _ ->
            value.takeIf { it >= 0f }
        }
        val totalDescentMeters = rawOrParsed("totalDescent") { value, _ ->
            abs(value).takeIf { it >= 0f }
        }
        val pressureHpa = rawOrParsed("pressure") { value, _ ->
            value.takeIf { it in PRESSURE_RANGE }
        }

        return ParsedLiveMetricSample(
            elapsedBucket = computeBucket(safeElapsed),
            elapsedSeconds = safeElapsed,
            recordedAtMillis = recordedAtMillis,
            bpm = bpm,
            speedGps = speedGps,
            speedSteps = speedSteps,
            altitude = altitude,
            stepsMin = stepsMin,
            calorieMin = calorieMin,
            calorieSum = calorieSum,
            distanceGpsMeters = distanceGpsMeters,
            distanceStepsMeters = distanceStepsMeters,
            totalAscentMeters = totalAscentMeters,
            totalDescentMeters = totalDescentMeters,
            pressureHpa = pressureHpa
        )
    }
}

fun ParsedLiveMetricSample.toEntity(sessionStartTime: Long): LiveMetricSampleEntity =
    LiveMetricSampleEntity(
        sessionStartTime = sessionStartTime,
        elapsedBucket = elapsedBucket,
        elapsedSeconds = elapsedSeconds,
        recordedAtMillis = recordedAtMillis,
        bpm = bpm,
        speedGps = speedGps,
        speedSteps = speedSteps,
        altitude = altitude,
        stepsMin = stepsMin,
        calorieMin = calorieMin,
        calorieSum = calorieSum,
        distanceGpsMeters = distanceGpsMeters,
        distanceStepsMeters = distanceStepsMeters,
        totalAscentMeters = totalAscentMeters,
        totalDescentMeters = totalDescentMeters,
        pressureHpa = pressureHpa
    )
