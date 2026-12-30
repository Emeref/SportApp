package com.example.sportapp.presentation.stats

import com.patrykandpatrick.vico.core.entry.ChartEntry

/**
 * Custom Vico [ChartEntry] storing the smoothed curve value in [y]
 * while preserving the exact unsmoothed sensor measurement in [rawY] for tooltips.
 */
data class RawValueChartEntry(
    override val x: Float,
    override val y: Float,
    val rawY: Float
) : ChartEntry {
    override fun withY(y: Float): ChartEntry = copy(y = y)
}

/** Returns the exact raw measurement for tooltip display, falling back to [ChartEntry.y]. */
fun ChartEntry.tooltipValue(): Float = (this as? RawValueChartEntry)?.rawY ?: y

data class ChartSeriesMeta(
    val xSpan: Int,
    val pointCount: Int
)

data class ChartSeriesResult(
    val entries: List<ChartEntry>,
    val xSpan: Int,
    val pointCount: Int = entries.size
) {
    val meta: ChartSeriesMeta get() = ChartSeriesMeta(xSpan = xSpan, pointCount = pointCount)
}

data class CompareChartSeriesResult(
    val series1: List<ChartEntry>,
    val series2: List<ChartEntry>,
    val xSpan: Int,
    val pointCount: Int = maxOf(series1.size, series2.size)
) {
    val meta: ChartSeriesMeta get() = ChartSeriesMeta(xSpan = xSpan, pointCount = pointCount)
}

/**
 * Shared deterministic chart-series pipeline for single-workout detail and two-workout comparison:
 * 1. Applies trailing SMA (default 5 samples) to noisy instantaneous metrics while preserving raw values.
 * 2. Downsamples long series via LTTB; in comparison mode projects both series onto a shared X-index grid
 *    so Vico's marker resolves both workouts at the exact same timestamp.
 */
object ChartSeriesProcessor {
    const val DEFAULT_SMOOTHING_WINDOW = 5

    val SMOOTHED_CHART_IDS: Set<String> = setOf(
        "bpm",
        "kalorie_min",
        "kroki_min",
        "wysokosc",
        "predkosc",
        "predkosc_kroki",
        "pressure",
        "avg_step_length_over_time"
    )

    fun shouldSmooth(chartId: String): Boolean = chartId in SMOOTHED_CHART_IDS

    fun buildIndexedPoints(
        chartId: String,
        rawPoints: List<Float?>,
        smoothingWindow: Int = DEFAULT_SMOOTHING_WINDOW
    ): List<IndexedPoint> {
        if (rawPoints.isEmpty()) return emptyList()
        val applySmoothing = shouldSmooth(chartId) && smoothingWindow > 1
        val result = ArrayList<IndexedPoint>(rawPoints.size)

        for (i in rawPoints.indices) {
            val raw = rawPoints[i]
            if (raw == null || !raw.isFinite()) continue

            val smoothed = if (applySmoothing) {
                val windowStart = (i - smoothingWindow + 1).coerceAtLeast(0)
                var sum = 0.0
                var count = 0
                for (j in windowStart..i) {
                    val sample = rawPoints[j]
                    if (sample != null && sample.isFinite()) {
                        sum += sample.toDouble()
                        count++
                    }
                }
                if (count > 0) (sum / count).toFloat() else raw
            } else {
                raw
            }

            result.add(IndexedPoint(index = i, value = smoothed, rawValue = raw))
        }
        return result
    }

    fun buildSeries(
        chartId: String,
        rawPoints: List<Float?>,
        maxPoints: Int = LttbDownsampler.DEFAULT_MAX_POINTS,
        smoothingWindow: Int = DEFAULT_SMOOTHING_WINDOW
    ): ChartSeriesResult {
        val indexed = buildIndexedPoints(chartId, rawPoints, smoothingWindow)
        if (indexed.isEmpty()) return ChartSeriesResult(emptyList(), 1)

        val sampled = LttbDownsampler.downsample(indexed, maxPoints)
        val entries = sampled.map { pt ->
            RawValueChartEntry(
                x = pt.index.toFloat(),
                y = pt.value,
                rawY = pt.rawValue
            )
        }
        return ChartSeriesResult(
            entries = entries,
            xSpan = computeXSpan(entries)
        )
    }

    fun buildCompareSeries(
        chartId: String,
        rawPoints1: List<Float?>,
        rawPoints2: List<Float?>,
        maxPoints: Int = LttbDownsampler.DEFAULT_MAX_POINTS,
        smoothingWindow: Int = DEFAULT_SMOOTHING_WINDOW
    ): CompareChartSeriesResult {
        val indexed1 = buildIndexedPoints(chartId, rawPoints1, smoothingWindow)
        val indexed2 = buildIndexedPoints(chartId, rawPoints2, smoothingWindow)

        if (indexed1.isEmpty() && indexed2.isEmpty()) {
            return CompareChartSeriesResult(emptyList(), emptyList(), 1)
        }
        if (indexed1.isEmpty()) {
            val sampled2 = LttbDownsampler.downsample(indexed2, maxPoints)
                .map { RawValueChartEntry(it.index.toFloat(), it.value, it.rawValue) }
            return CompareChartSeriesResult(emptyList(), sampled2, computeXSpan(sampled2))
        }
        if (indexed2.isEmpty()) {
            val sampled1 = LttbDownsampler.downsample(indexed1, maxPoints)
                .map { RawValueChartEntry(it.index.toFloat(), it.value, it.rawValue) }
            return CompareChartSeriesResult(sampled1, emptyList(), computeXSpan(sampled1))
        }

        val map1 = indexed1.associateBy { it.index }
        val map2 = indexed2.associateBy { it.index }
        val unionCount = map1.size + map2.keys.count { it !in map1 }

        val (entries1, entries2) = if (unionCount <= maxPoints) {
            indexed1.map { RawValueChartEntry(it.index.toFloat(), it.value, it.rawValue) } to
                indexed2.map { RawValueChartEntry(it.index.toFloat(), it.value, it.rawValue) }
        } else {
            val budget1 = (maxPoints / 2).coerceAtLeast(2)
            val budget2 = (maxPoints - budget1).coerceAtLeast(2)
            val selectedX = (
                LttbDownsampler.downsample(indexed1, budget1).map { it.index } +
                    LttbDownsampler.downsample(indexed2, budget2).map { it.index }
                ).distinct().sorted()

            val aligned1 = selectedX.mapNotNull { x ->
                map1[x]?.let { RawValueChartEntry(it.index.toFloat(), it.value, it.rawValue) }
            }
            val aligned2 = selectedX.mapNotNull { x ->
                map2[x]?.let { RawValueChartEntry(it.index.toFloat(), it.value, it.rawValue) }
            }
            aligned1 to aligned2
        }

        val minX = minOf(
            entries1.firstOrNull()?.x ?: Float.MAX_VALUE,
            entries2.firstOrNull()?.x ?: Float.MAX_VALUE
        )
        val maxX = maxOf(
            entries1.lastOrNull()?.x ?: -Float.MAX_VALUE,
            entries2.lastOrNull()?.x ?: -Float.MAX_VALUE
        )
        val xSpan = if (minX <= maxX) (maxX - minX).toInt().coerceAtLeast(1) else 1

        return CompareChartSeriesResult(
            series1 = entries1,
            series2 = entries2,
            xSpan = xSpan
        )
    }

    private fun computeXSpan(entries: List<ChartEntry>): Int {
        if (entries.size < 2) return 1
        return (entries.last().x - entries.first().x).toInt().coerceAtLeast(1)
    }
}
