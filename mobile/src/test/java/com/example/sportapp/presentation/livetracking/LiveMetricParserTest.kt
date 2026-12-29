package com.example.sportapp.presentation.livetracking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveMetricParserTest {

    @Test
    fun `computeBucket groups elapsed seconds into 3-second buckets`() {
        assertEquals(0, LiveMetricParser.computeBucket(-5L))
        assertEquals(0, LiveMetricParser.computeBucket(0L))
        assertEquals(0, LiveMetricParser.computeBucket(2L))
        assertEquals(1, LiveMetricParser.computeBucket(3L))
        assertEquals(1, LiveMetricParser.computeBucket(5L))
        assertEquals(2, LiveMetricParser.computeBucket(6L))
    }

    @Test
    fun `3-value BVA rejects out-of-range bpm, pressure and altitude`() {
        val belowBpm = LiveMetricParser.parseMetrics(mapOf("bpm" to "19"), 3L, 1_000L)
        val minBpm = LiveMetricParser.parseMetrics(mapOf("bpm" to "20"), 3L, 1_000L)
        val maxBpm = LiveMetricParser.parseMetrics(mapOf("bpm" to "250"), 3L, 1_000L)
        val aboveBpm = LiveMetricParser.parseMetrics(mapOf("bpm" to "251"), 3L, 1_000L)
        val zeroBpm = LiveMetricParser.parseMetrics(mapOf("bpm" to "0"), 3L, 1_000L)
        assertNull(belowBpm.bpm)
        assertEquals(20f, minBpm.bpm)
        assertEquals(250f, maxBpm.bpm)
        assertNull(aboveBpm.bpm)
        assertNull(zeroBpm.bpm)

        val belowP = LiveMetricParser.parseMetrics(mapOf("pressure" to "299.9 hPa"), 3L, 1_000L)
        val minP = LiveMetricParser.parseMetrics(mapOf("pressure" to "300.0 hPa"), 3L, 1_000L)
        val maxP = LiveMetricParser.parseMetrics(mapOf("pressure" to "1200.0 hPa"), 3L, 1_000L)
        val aboveP = LiveMetricParser.parseMetrics(mapOf("pressure" to "1200.1 hPa"), 3L, 1_000L)
        assertNull(belowP.pressureHpa)
        assertEquals(300.0f, minP.pressureHpa!!, 0.01f)
        assertEquals(1200.0f, maxP.pressureHpa!!, 0.01f)
        assertNull(aboveP.pressureHpa)

        val belowAlt = LiveMetricParser.parseMetrics(mapOf("altitude" to "-501 m"), 3L, 1_000L)
        val minAlt = LiveMetricParser.parseMetrics(mapOf("altitude" to "-500 m"), 3L, 1_000L)
        val zeroAlt = LiveMetricParser.parseMetrics(mapOf("altitude" to "0 m"), 3L, 1_000L)
        val maxAlt = LiveMetricParser.parseMetrics(mapOf("altitude" to "9000 m"), 3L, 1_000L)
        val aboveAlt = LiveMetricParser.parseMetrics(mapOf("altitude" to "9001 m"), 3L, 1_000L)
        assertNull(belowAlt.altitude)
        assertEquals(-500f, minAlt.altitude)
        assertEquals(0f, zeroAlt.altitude)
        assertEquals(9000f, maxAlt.altitude)
        assertNull(aboveAlt.altitude)
    }

    @Test
    fun `parses formatted wear strings including negative descent, km conversion and decimal commas`() {
        val sample = LiveMetricParser.parseMetrics(
            metrics = mapOf(
                "bpm" to "142",
                "distanceGps" to "4.12 km",
                "speedGps" to "12,5 km/h",
                "altitude" to "215 m",
                "calorieSum" to "340",
                "calorieMin" to "11.4",
                "steps" to "5120",
                "stepsMin" to "172",
                "totalAscent" to "+120 m",
                "totalDescent" to "-95 m",
                "pressure" to "1013,2 hPa",
                "distanceSteps" to "1.85 km",
                "speedSteps" to "8.5 km/h"
            ),
            elapsedSeconds = 60L,
            recordedAtMillis = 12_345L
        )

        assertTrue(sample.hasAnyMetric())
        assertEquals(20, sample.elapsedBucket)
        assertEquals(142f, sample.bpm)
        assertEquals(4120f, sample.distanceGpsMeters!!, 0.01f)
        assertEquals(12.5f, sample.speedGps!!, 0.01f)
        assertEquals(215f, sample.altitude)
        assertEquals(340f, sample.calorieSum)
        assertEquals(11.4f, sample.calorieMin!!, 0.01f)
        assertEquals(172f, sample.stepsMin)
        assertEquals(120f, sample.totalAscentMeters)
        assertEquals(95f, sample.totalDescentMeters)
        assertEquals(1013.2f, sample.pressureHpa!!, 0.01f)
        assertEquals(1850f, sample.distanceStepsMeters!!, 0.01f)
        assertEquals(8.5f, sample.speedSteps!!, 0.01f)
    }

    @Test
    fun `rejects invalid garbage strings and supports zero or positive descent`() {
        val invalid = LiveMetricParser.parseMetrics(
            metrics = mapOf(
                "bpm" to "--",
                "speedGps" to "---",
                "altitude" to "",
                "pressure" to "NaN",
                "calorieMin" to "Infinity"
            ),
            elapsedSeconds = 9L,
            recordedAtMillis = 500L
        )
        assertFalse(invalid.hasAnyMetric())

        assertEquals(0f, LiveMetricParser.parseMetrics(mapOf("totalDescent" to "-0 m"), 3L, 1L).totalDescentMeters)
        assertEquals(45f, LiveMetricParser.parseMetrics(mapOf("totalDescent" to "45 m"), 3L, 1L).totalDescentMeters)
    }

    @Test
    fun `rawMetrics overrides formatted strings when provided`() {
        val sample = LiveMetricParser.parseMetrics(
            metrics = mapOf("bpm" to "120", "distanceGps" to "1.00 km", "totalDescent" to "-10 m"),
            elapsedSeconds = 30L,
            recordedAtMillis = 9_999L,
            rawMetrics = mapOf("bpm" to 155.0, "distanceGps" to 1012.5, "totalDescent" to -12.3)
        )

        assertNotNull(sample)
        assertEquals(155f, sample.bpm)
        assertEquals(1012.5f, sample.distanceGpsMeters!!, 0.01f)
        assertEquals(12.3f, sample.totalDescentMeters!!, 0.01f)
    }

    @Test
    fun `rawMetrics Double overflow to Float infinity is rejected and huge elapsedSeconds clamps bucket`() {
        val overflow = LiveMetricParser.parseMetrics(
            metrics = emptyMap(),
            elapsedSeconds = Long.MAX_VALUE,
            recordedAtMillis = 1_000L,
            rawMetrics = mapOf(
                "speedGps" to Double.MAX_VALUE,
                "distanceGps" to 1e308,
                "altitude" to 1e50
            )
        )
        assertNull(overflow.speedGps)
        assertNull(overflow.distanceGpsMeters)
        assertNull(overflow.altitude)
        assertEquals(Int.MAX_VALUE, overflow.elapsedBucket)
    }
}
