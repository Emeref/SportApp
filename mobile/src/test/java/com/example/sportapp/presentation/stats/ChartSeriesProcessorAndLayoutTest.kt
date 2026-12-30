package com.example.sportapp.presentation.stats

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.patrykandpatrick.vico.core.entry.FloatEntry
import com.patrykandpatrick.vico.core.marker.Marker
import com.patrykandpatrick.vico.core.model.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.sin

class ChartSeriesProcessorAndLayoutTest {

    private val color1 = Color(0xFF2196F3)
    private val color2 = Color(0xFFFF9800)

    private fun testFormatter(): DecimalFormat {
        val symbols = DecimalFormatSymbols(Locale.US).apply { groupingSeparator = ' ' }
        return DecimalFormat("#,##0.##", symbols)
    }

    @Test
    fun `trailing SMA-5 smooths displayed y without forward lookahead while preserving exact rawY`() {
        val raw = listOf<Float?>(120f, 120f, 120f, 120f, 180f, 120f, 120f)
        val built = ChartSeriesProcessor.buildSeries("bpm", raw)

        assertEquals(7, built.entries.size)
        assertEquals(6, built.xSpan)

        // Index 3 must NOT see the future spike at index 4 (trailing window, not forward)
        val e3 = built.entries[3] as RawValueChartEntry
        assertEquals(120f, e3.y, 1e-4f)
        assertEquals(120f, e3.rawY, 1e-4f)

        // Index 4: SMA-5 of [120, 120, 120, 120, 180] = 132, tooltip rawY = 180
        val e4 = built.entries[4] as RawValueChartEntry
        assertEquals(132f, e4.y, 1e-4f)
        assertEquals(180f, e4.rawY, 1e-4f)
        assertEquals(180f, e4.tooltipValue(), 1e-4f)

        // Index 5: SMA-5 of [120, 120, 120, 180, 120] = 132, tooltip rawY = 120
        val e5 = built.entries[5] as RawValueChartEntry
        assertEquals(132f, e5.y, 1e-4f)
        assertEquals(120f, e5.rawY, 1e-4f)

        // Vico diff animations call withY(...) — rawY must remain intact
        val animated = e4.withY(126f)
        assertEquals(126f, animated.y, 1e-4f)
        assertEquals(180f, animated.tooltipValue(), 1e-4f)
        assertEquals(99f, FloatEntry(1f, 99f).tooltipValue(), 1e-4f)
    }

    @Test
    fun `trailing SMA-5 handles boundary lengths 0, 1, 3, 4, 5 and skips null or NaN gaps cleanly`() {
        assertTrue(ChartSeriesProcessor.buildSeries("bpm", emptyList()).entries.isEmpty())

        val single = ChartSeriesProcessor.buildSeries("bpm", listOf(155f))
        assertEquals(1, single.entries.size)
        assertEquals(1, single.xSpan)
        assertEquals(155f, single.entries[0].y, 1e-4f)
        assertEquals(155f, single.entries[0].tooltipValue(), 1e-4f)

        // Short 3-point series (< 5): progressively averages available trailing samples
        val short3 = ChartSeriesProcessor.buildSeries("predkosc", listOf(10f, 20f, 15f))
        assertEquals(listOf(10f, 15f, 15f), short3.entries.map { it.y })
        assertEquals(listOf(10f, 20f, 15f), short3.entries.map { it.tooltipValue() })

        // Long null/NaN gap (>= 5 indices): no fabricated points and no pre-gap bleed
        val withGap = listOf<Float?>(
            200f, null, Float.NaN, Float.POSITIVE_INFINITY, null, null, null, 100f
        )
        val gapResult = ChartSeriesProcessor.buildSeries("bpm", withGap)
        assertEquals(listOf(0f, 7f), gapResult.entries.map { it.x })
        assertEquals(200f, gapResult.entries[0].y, 1e-4f)
        assertEquals(100f, gapResult.entries[1].y, 1e-4f)
        assertEquals(100f, gapResult.entries[1].tooltipValue(), 1e-4f)
    }

    @Test
    fun `instantaneous charts including kalorie_min are smoothed while cumulative series stay raw`() {
        val jagged = listOf<Float?>(10f, 20f, 10f, 20f, 10f, 30f)

        for (id in listOf("bpm", "kalorie_min", "kroki_min", "wysokosc", "predkosc", "predkosc_kroki", "pressure", "avg_step_length_over_time")) {
            val built = ChartSeriesProcessor.buildSeries(id, jagged)
            val last = built.entries.last() as RawValueChartEntry
            assertEquals("Expected $id to smooth last point", 18f, last.y, 1e-4f)
            assertEquals("Expected $id to keep raw value", 30f, last.rawY, 1e-4f)
        }

        for (id in listOf("gps_dystans", "odl_kroki", "kalorie_suma", "przewyzszenia_gora", "przewyzszenia_dol")) {
            val built = ChartSeriesProcessor.buildSeries(id, jagged)
            val last = built.entries.last() as RawValueChartEntry
            assertEquals("Cumulative $id must not smooth y", 30f, last.y, 1e-4f)
            assertEquals(30f, last.rawY, 1e-4f)
        }
    }

    @Test
    fun `buildSeries downsamples 36000 samples while every retained point preserves exact raw value`() {
        val raw = List<Float?>(36_000) { i ->
            130f + 20f * sin(i / 40.0).toFloat() + if (i % 13 == 0) 25f else 0f
        }
        val built = ChartSeriesProcessor.buildSeries("bpm", raw)
        assertEquals(LttbDownsampler.DEFAULT_MAX_POINTS, built.entries.size)
        assertEquals(35_999, built.xSpan)

        built.entries.forEach { entry ->
            val rawEntry = entry as RawValueChartEntry
            val expectedRaw = raw[rawEntry.x.toInt()]!!
            assertEquals(expectedRaw, rawEntry.rawY, 1e-4f)
        }
    }

    @Test
    fun `buildCompareSeries aligns shared X indices on long workouts so both series resolve together`() {
        val raw1 = List<Float?>(3_600) { i -> 140f + 15f * sin(i / 50.0).toFloat() }
        val raw2 = List<Float?>(2_400) { i -> 125f + 12f * sin(i / 35.0).toFloat() }

        val built = ChartSeriesProcessor.buildCompareSeries("bpm", raw1, raw2)
        assertTrue(built.series1.size <= LttbDownsampler.DEFAULT_MAX_POINTS)
        assertTrue(built.series2.size <= LttbDownsampler.DEFAULT_MAX_POINTS)
        assertEquals(3_599, built.xSpan)

        val xSet1 = built.series1.map { it.x.toInt() }.toSet()
        val xSet2 = built.series2.map { it.x.toInt() }.toSet()

        // Every X index in the shorter workout must also exist in the longer workout
        assertTrue(xSet2.all { it in xSet1 })
        // And every X in series1 within series2's timeline must exist in series2
        assertTrue(xSet1.filter { it < raw2.size }.all { it in xSet2 })

        // Verify exact rawY values on both series
        built.series1.forEach { entry ->
            val idx = entry.x.toInt()
            assertEquals(raw1[idx]!!, entry.tooltipValue(), 1e-4f)
        }
        built.series2.forEach { entry ->
            val idx = entry.x.toInt()
            assertEquals(raw2[idx]!!, entry.tooltipValue(), 1e-4f)
        }
    }

    @Test
    fun `buildCompareSeries handles one empty series cleanly without crash`() {
        val raw2 = List<Float?>(20) { i -> 120f + i }
        val built = ChartSeriesProcessor.buildCompareSeries("bpm", emptyList(), raw2)
        assertTrue(built.series1.isEmpty())
        assertEquals(20, built.series2.size)
        assertEquals(19, built.xSpan)
    }

    @Test
    fun `resolveCompareTooltipRows always shows both workouts with exact raw values and colors`() {
        val formatter = testFormatter()
        val e1 = RawValueChartEntry(x = 10f, y = 148.2f, rawY = 162f)
        val e2 = RawValueChartEntry(x = 10f, y = 135.4f, rawY = 129f)

        // Case 1: Both entries matched at x=10
        val both = resolveCompareTooltipRows(
            markedEntries = listOf(
                Marker.EntryModel(Point(10f, 10f), e1, color1.toArgb(), 10),
                Marker.EntryModel(Point(10f, 20f), e2, color2.toArgb(), 10)
            ),
            compareColors = listOf(color1, color2),
            compareRawSeries = null,
            unit = "bpm",
            formatter = formatter
        )
        assertEquals(2, both.size)
        assertEquals("162 bpm", both[0].formattedValue)
        assertEquals(color1, both[0].color)
        assertEquals("129 bpm", both[1].formattedValue)
        assertEquals(color2, both[1].color)

        // Case 2: Only workout 2 present in markedEntries (workout 1 ended earlier) -> no color swap, workout 1 shows "--"
        val onlySecond = resolveCompareTooltipRows(
            markedEntries = listOf(
                Marker.EntryModel(Point(10f, 20f), e2, color2.toArgb(), 10)
            ),
            compareColors = listOf(color1, color2),
            compareRawSeries = listOf(listOf(100f, 110f), List(15) { 129f }),
            unit = "bpm",
            formatter = formatter
        )
        assertEquals(2, onlySecond.size)
        assertEquals("-- bpm", onlySecond[0].formattedValue)
        assertEquals(color1, onlySecond[0].color)
        assertEquals("129 bpm", onlySecond[1].formattedValue)
        assertEquals(color2, onlySecond[1].color)

        // Case 3: Only workout 1 present in markedEntries, but raw series 2 has a valid sample at x=10 -> fallback fills exact raw value
        val fallbackSecond = resolveCompareTooltipRows(
            markedEntries = listOf(
                Marker.EntryModel(Point(10f, 10f), e1, color1.toArgb(), 10)
            ),
            compareColors = listOf(color1, color2),
            compareRawSeries = listOf(List(15) { 162f }, List(15) { if (it == 10) 144.5f else 130f }),
            unit = "bpm",
            formatter = formatter
        )
        assertEquals(2, fallbackSecond.size)
        assertEquals("162 bpm", fallbackSecond[0].formattedValue)
        assertEquals("144.5 bpm", fallbackSecond[1].formattedValue)

        // Case 4: Sub-1.0 values (e.g. step length 0.78 m) include leading zero
        val subOne = resolveCompareTooltipRows(
            markedEntries = listOf(
                Marker.EntryModel(Point(2f, 2f), RawValueChartEntry(2f, 0.75f, 0.78f), color1.toArgb(), 2),
                Marker.EntryModel(Point(2f, 3f), RawValueChartEntry(2f, 0.80f, 0.82f), color2.toArgb(), 2)
            ),
            compareColors = listOf(color1, color2),
            compareRawSeries = null,
            unit = "m",
            formatter = formatter
        )
        assertEquals("0.78 m", subOne[0].formattedValue)
        assertEquals("0.82 m", subOne[1].formattedValue)
    }

    @Test
    fun `computeLockedDefaultSpacingDp guarantees zero default scroll drift across portrait, landscape, fontScale and extreme label padding`() {
        val screenWidths = listOf(288f, 328f, 360f, 392f, 600f, 820f, 1024f)
        val fontScales = listOf(1.0f, 1.25f, 1.5f, 2.0f)
        val stepCounts = listOf(1, 2, 10, 30, 365, 730, 500, 3_600, 36_000)

        for (maxWidthDp in screenWidths) {
            for (fontScale in fontScales) {
                val realisticAxisWidths = listOf(24f * fontScale, 42f * fontScale, 55f * fontScale)
                // Simulate Vico HorizontalAxis addExtremeLabelPadding = true (~18-22 dp * fontScale per side)
                val vicoExtremeStart = 20f * fontScale
                val vicoExtremeEnd = maxOf(DEFAULT_CHART_UNSCALABLE_END_PADDING_DP, 22f * fontScale)
                val vicoUnscalableTotal = vicoExtremeStart + vicoExtremeEnd

                for (axisWidthDp in realisticAxisWidths) {
                    val chartBoundsWidth = maxWidthDp - axisWidthDp
                    val reducedChartWidth = chartBoundsWidth - vicoUnscalableTotal
                    if (reducedChartWidth <= DEFAULT_CHART_MIN_WIDTH_DP + 16f) continue

                    for (steps in stepCounts) {
                        val isSingle = steps == 1
                        val spacingDp = computeLockedDefaultSpacingDp(
                            maxWidthDp = maxWidthDp,
                            effectiveSteps = steps,
                            unscalableStartPaddingDp = if (isSingle) 16f else 0f,
                            unscalableEndPaddingDp = DEFAULT_CHART_UNSCALABLE_END_PADDING_DP,
                            fontScale = fontScale,
                            hasSinglePointMarker = isSingle
                        )

                        // Mirror Vico 1.14 ChartDrawContextKt.getAutoZoom & getMaxScrollDistance
                        val scalableContentWidth = spacingDp * steps.toFloat()
                        assertTrue(
                            "Expected scalableContentWidth ($scalableContentWidth) < reducedChartWidth ($reducedChartWidth) for width=$maxWidthDp fontScale=$fontScale axis=$axisWidthDp steps=$steps",
                            scalableContentWidth < reducedChartWidth
                        )
                        val autoZoom = (reducedChartWidth / scalableContentWidth).coerceAtMost(10f)
                        assertTrue(
                            "Expected autoZoom ($autoZoom) < 3.5f so generous pinch-zoom headroom remains (width=$maxWidthDp fontScale=$fontScale axis=$axisWidthDp steps=$steps)",
                            autoZoom < 3.5f
                        )

                        val defaultContentWidth = scalableContentWidth * autoZoom + vicoUnscalableTotal
                        val defaultMaxScrollDistance = (defaultContentWidth - chartBoundsWidth).coerceAtLeast(0f)
                        assertTrue(
                            "Expected zero default scroll drift, got $defaultMaxScrollDistance dp (width=$maxWidthDp fontScale=$fontScale axis=$axisWidthDp steps=$steps)",
                            defaultMaxScrollDistance <= 1e-3f
                        )

                        // After user pinches to 2x zoom, horizontal panning must unlock
                        val zoomedContentWidth = scalableContentWidth * (autoZoom * 2f) + vicoUnscalableTotal
                        val zoomedMaxScrollDistance = (zoomedContentWidth - chartBoundsWidth).coerceAtLeast(0f)
                        assertTrue(
                            "Expected unlocked scroll after 2x pinch zoom",
                            zoomedMaxScrollDistance > 40f
                        )
                    }
                }
            }
        }
    }
}
