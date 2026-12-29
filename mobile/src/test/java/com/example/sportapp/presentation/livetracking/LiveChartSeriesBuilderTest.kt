package com.example.sportapp.presentation.livetracking

import com.example.sportapp.data.db.LiveMetricSampleEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveChartSeriesBuilderTest {

    private val bpmSpec = LiveChartCatalog.getSpec(LiveChartCatalog.CHART_ID_BPM)!!
    private val speedSpec = LiveChartCatalog.getSpec(LiveChartCatalog.CHART_ID_SPEED_GPS)!!

    private fun sample(bucket: Int, elapsedSec: Long = bucket * 3L, bpm: Float? = null, speed: Float? = null) =
        LiveMetricSampleEntity(
            sessionStartTime = 1_000L,
            elapsedBucket = bucket,
            elapsedSeconds = elapsedSec,
            recordedAtMillis = 1_000L + elapsedSec * 1_000L,
            bpm = bpm,
            speedGps = speed
        )

    @Test
    fun `3-value BVA sample counts handle 0, 1, 2, 199, 200, 201 and 2400 points`() {
        val empty = LiveChartSeriesBuilder.buildSeries(emptyList(), bpmSpec)
        assertEquals(LiveChartSampleState.EMPTY, empty.sampleState)
        assertTrue(empty.entries.isEmpty())
        assertNull(empty.latestValue)

        val single = LiveChartSeriesBuilder.buildSeries(listOf(sample(4, bpm = 135f)), bpmSpec)
        assertEquals(LiveChartSampleState.SINGLE_POINT, single.sampleState)
        assertEquals(1, single.entries.size)
        assertEquals(4f, single.entries.first().x)
        assertEquals(135f, single.latestValue)

        val two = LiveChartSeriesBuilder.buildSeries(listOf(sample(0, bpm = 120f), sample(1, bpm = 140f)), bpmSpec)
        assertEquals(LiveChartSampleState.READY, two.sampleState)
        assertEquals(2, two.entries.size)

        val s199 = (0 until 199).map { sample(it, bpm = 120f + (it % 20)) }
        assertEquals(199, LiveChartSeriesBuilder.buildSeries(s199, bpmSpec).entries.size)

        val s200 = (0 until 200).map { sample(it, bpm = 120f + (it % 20)) }
        assertEquals(200, LiveChartSeriesBuilder.buildSeries(s200, bpmSpec).entries.size)

        val s201 = (0 until 201).map { sample(it, bpm = 120f + (it % 20)) }
        assertEquals(200, LiveChartSeriesBuilder.buildSeries(s201, bpmSpec).entries.size)

        val s2400 = (0 until 2400).map { idx ->
            val v = when (idx) {
                500 -> 62f
                1500 -> 194f
                else -> 130f + (idx % 10)
            }
            sample(idx, bpm = v)
        }
        val built = LiveChartSeriesBuilder.buildSeries(s2400, bpmSpec)
        assertEquals(200, built.entries.size)
        assertEquals(62f, built.minValue)
        assertEquals(194f, built.maxValue)
        assertTrue(built.entries.any { it.y == 62f })
        assertTrue(built.entries.any { it.y == 194f })
    }

    @Test
    fun `hasTimeGaps enforces 3-value BVA around 30 seconds`() {
        assertFalse(LiveChartSeriesBuilder.hasTimeGaps(emptyList()))
        assertFalse(LiveChartSeriesBuilder.hasTimeGaps(listOf(sample(0, elapsedSec = 0L))))
        assertFalse(LiveChartSeriesBuilder.hasTimeGaps(listOf(sample(0, elapsedSec = 0L), sample(9, elapsedSec = 29L))))
        assertFalse(LiveChartSeriesBuilder.hasTimeGaps(listOf(sample(0, elapsedSec = 0L), sample(10, elapsedSec = 30L))))
        assertTrue(LiveChartSeriesBuilder.hasTimeGaps(listOf(sample(0, elapsedSec = 0L), sample(10, elapsedSec = 31L))))
    }

    @Test
    fun `smoothing window 3 smooths curve without shortening series and keeps raw latestValue`() {
        val samples = listOf(
            sample(0, speed = 10f),
            sample(1, speed = 20f),
            sample(2, speed = 30f),
            sample(3, speed = 40f)
        )
        val built = LiveChartSeriesBuilder.buildSeries(samples, speedSpec)
        assertEquals(4, built.entries.size)
        assertEquals(10f, built.entries[0].y, 0.01f)
        assertEquals(15f, built.entries[1].y, 0.01f)
        assertEquals(20f, built.entries[2].y, 0.01f)
        assertEquals(30f, built.entries[3].y, 0.01f)
        assertEquals(40f, built.latestValue!!, 0.01f)
    }

    @Test
    fun `formatLiveElapsedTime formats seconds, minutes and hours`() {
        assertEquals("0:00", LiveChartSeriesBuilder.formatLiveElapsedTime(-5L))
        assertEquals("0:00", LiveChartSeriesBuilder.formatLiveElapsedTime(0L))
        assertEquals("0:59", LiveChartSeriesBuilder.formatLiveElapsedTime(59L))
        assertEquals("1:00", LiveChartSeriesBuilder.formatLiveElapsedTime(60L))
        assertEquals("59:59", LiveChartSeriesBuilder.formatLiveElapsedTime(3599L))
        assertEquals("1:00:00", LiveChartSeriesBuilder.formatLiveElapsedTime(3600L))
        assertEquals("1:01:01", LiveChartSeriesBuilder.formatLiveElapsedTime(3661L))
    }

    @Test
    fun `hasTimeGaps respects adaptive backfill threshold for long decimated sessions`() {
        val evenlyDecimated = listOf(
            sample(0, elapsedSec = 0L, bpm = 120f),
            sample(16, elapsedSec = 48L, bpm = 125f),
            sample(32, elapsedSec = 96L, bpm = 130f)
        )
        assertTrue(LiveChartSeriesBuilder.hasTimeGaps(evenlyDecimated))
        assertFalse(LiveChartSeriesBuilder.hasTimeGaps(evenlyDecimated, gapThresholdSeconds = 96L))

        val withRealGap = evenlyDecimated + sample(65, elapsedSec = 193L, bpm = 135f) // delta = 97s > 96s
        assertTrue(LiveChartSeriesBuilder.hasTimeGaps(withRealGap, gapThresholdSeconds = 96L))
    }
}
