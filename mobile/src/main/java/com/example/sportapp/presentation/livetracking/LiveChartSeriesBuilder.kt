package com.example.sportapp.presentation.livetracking

import com.example.sportapp.data.db.LiveMetricSampleEntity
import com.example.sportapp.data.model.HeartRateZone
import com.example.sportapp.data.model.ZoneStat
import com.example.sportapp.presentation.stats.IndexedPoint
import com.example.sportapp.presentation.stats.LttbDownsampler
import com.patrykandpatrick.vico.core.entry.FloatEntry
import com.patrykandpatrick.vico.core.entry.entryOf
import java.util.Locale

enum class LiveTrackingTab(val pageIndex: Int) {
    TRACKING(0),
    CHARTS(1);

    companion object {
        fun fromPageIndex(index: Int): LiveTrackingTab =
            if (index == CHARTS.pageIndex) CHARTS else TRACKING
    }
}

enum class LiveChartSampleState {
    EMPTY,
    SINGLE_POINT,
    READY
}

data class BuiltLiveChartSeries(
    val spec: LiveChartSpec,
    val entries: List<FloatEntry>,
    val sampleState: LiveChartSampleState,
    val latestValue: Float?,
    val minValue: Float?,
    val maxValue: Float?,
    val minBucket: Int,
    val maxBucket: Int,
    val xStep: Int = 1
)

data class LiveChartCardUiModel(
    val spec: LiveChartSpec,
    val sampleState: LiveChartSampleState,
    val latestValue: Float?,
    val minValue: Float?,
    val maxValue: Float?,
    val minBucket: Int,
    val maxBucket: Int,
    val pointCount: Int,
    val currentHrZone: HeartRateZone? = null,
    val xStep: Int = 1
)

data class LiveChartsUiState(
    val cards: List<LiveChartCardUiModel> = emptyList(),
    val totalSampleCount: Int = 0,
    val hiddenOptionalCount: Int = 0,
    val showAllCharts: Boolean = false,
    val hasTimeGaps: Boolean = false,
    val isSignalStale: Boolean = false,
    val hasEnabledCharts: Boolean = true,
    val hrZoneBands: List<ZoneStat> = emptyList()
)

object LiveChartSeriesBuilder {
    const val LIVE_MAX_POINTS = 200
    const val TIME_GAP_THRESHOLD_SECONDS = 30L

    fun extractMetricValue(sample: LiveMetricSampleEntity, chartId: String): Float? = when (chartId) {
        LiveChartCatalog.CHART_ID_BPM -> sample.bpm
        LiveChartCatalog.CHART_ID_SPEED_GPS -> sample.speedGps
        LiveChartCatalog.CHART_ID_ALTITUDE -> sample.altitude
        LiveChartCatalog.CHART_ID_STEPS_MIN -> sample.stepsMin
        LiveChartCatalog.CHART_ID_SPEED_STEPS -> sample.speedSteps
        LiveChartCatalog.CHART_ID_CALORIES_MIN -> sample.calorieMin
        LiveChartCatalog.CHART_ID_PRESSURE -> sample.pressureHpa
        LiveChartCatalog.CHART_ID_DISTANCE_GPS -> sample.distanceGpsMeters
        LiveChartCatalog.CHART_ID_DISTANCE_STEPS -> sample.distanceStepsMeters
        LiveChartCatalog.CHART_ID_TOTAL_ASCENT -> sample.totalAscentMeters
        LiveChartCatalog.CHART_ID_TOTAL_DESCENT -> sample.totalDescentMeters
        LiveChartCatalog.CHART_ID_CALORIES_SUM -> sample.calorieSum
        else -> null
    }

    fun hasTimeGaps(
        samples: List<LiveMetricSampleEntity>,
        gapThresholdSeconds: Long = TIME_GAP_THRESHOLD_SECONDS
    ): Boolean {
        if (samples.size < 2) return false
        val threshold = gapThresholdSeconds.coerceAtLeast(TIME_GAP_THRESHOLD_SECONDS)
        for (i in 1 until samples.size) {
            if (samples[i].elapsedSeconds - samples[i - 1].elapsedSeconds > threshold) {
                return true
            }
        }
        return false
    }

    fun buildSeries(
        samples: List<LiveMetricSampleEntity>,
        spec: LiveChartSpec,
        maxPoints: Int = LIVE_MAX_POINTS
    ): BuiltLiveChartSeries {
        val rawPoints = samples.mapNotNull { sample ->
            val value = extractMetricValue(sample, spec.id) ?: return@mapNotNull null
            if (!value.isFinite()) return@mapNotNull null
            IndexedPoint(index = sample.elapsedBucket, value = value)
        }

        if (rawPoints.isEmpty()) {
            return BuiltLiveChartSeries(
                spec = spec,
                entries = emptyList(),
                sampleState = LiveChartSampleState.EMPTY,
                latestValue = null,
                minValue = null,
                maxValue = null,
                minBucket = 0,
                maxBucket = 0
            )
        }

        if (rawPoints.size == 1) {
            val single = rawPoints.first()
            return BuiltLiveChartSeries(
                spec = spec,
                entries = listOf(entryOf(single.index.toFloat(), single.value)),
                sampleState = LiveChartSampleState.SINGLE_POINT,
                latestValue = single.value,
                minValue = single.value,
                maxValue = single.value,
                minBucket = single.index,
                maxBucket = single.index
            )
        }

        val smoothedPoints = applyTrailingSma(rawPoints, spec.smoothingWindow)
        val downsampled = LttbDownsampler.downsample(smoothedPoints, maxPoints)
        val entries = downsampled.map { entryOf(it.index.toFloat(), it.value) }

        val minVal = smoothedPoints.minOf { it.value }
        val maxVal = smoothedPoints.maxOf { it.value }

        return BuiltLiveChartSeries(
            spec = spec,
            entries = entries,
            sampleState = LiveChartSampleState.READY,
            latestValue = rawPoints.last().value,
            minValue = minVal,
            maxValue = maxVal,
            minBucket = rawPoints.first().index,
            maxBucket = rawPoints.last().index,
            xStep = computeEntriesXGcd(entries)
        )
    }

    internal fun computeEntriesXGcd(entries: List<FloatEntry>): Int {
        if (entries.size < 2) return 1
        var gcd = 0
        for (i in 1 until entries.size) {
            val diff = entries[i].x.toInt() - entries[i - 1].x.toInt()
            if (diff <= 0) return 1
            gcd = if (gcd == 0) diff else computeGcd(gcd, diff)
            if (gcd == 1) return 1
        }
        return gcd.coerceAtLeast(1)
    }

    private fun computeGcd(a: Int, b: Int): Int {
        var x = a
        var y = b
        while (y != 0) {
            val r = x % y
            x = y
            y = r
        }
        return x
    }

    private fun applyTrailingSma(
        points: List<IndexedPoint>,
        windowSize: Int
    ): List<IndexedPoint> {
        if (windowSize <= 1 || points.size <= 1) return points
        return points.indices.map { i ->
            val start = (i - windowSize + 1).coerceAtLeast(0)
            var sum = 0f
            var count = 0
            for (j in start..i) {
                sum += points[j].value
                count++
            }
            IndexedPoint(index = points[i].index, value = sum / count)
        }
    }

    fun formatLiveElapsedTime(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val hours = safe / 3600L
        val minutes = (safe % 3600L) / 60L
        val seconds = safe % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }
}
