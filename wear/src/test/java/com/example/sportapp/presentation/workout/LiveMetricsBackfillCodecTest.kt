package com.example.sportapp.presentation.workout

import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.data.model.WorkoutSensor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class LiveMetricsBackfillCodecTest {

    private fun formatElapsed(sec: Long): String {
        val h = sec / 3600L
        val m = (sec % 3600L) / 60L
        val s = sec % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    }

    private fun fullPoint(sec: Long, bpm: Int = 135): WorkoutPointEntity = WorkoutPointEntity(
        workoutId = 1L,
        time = formatElapsed(sec),
        latitude = 52.23 + sec * 0.00001,
        longitude = 21.01 + sec * 0.00001,
        bpm = bpm,
        steps = sec.toInt() * 2,
        stepsMin = 172.0,
        distanceSteps = (sec * 1.4).toInt(),
        distanceGps = (sec * 1.5).toInt(),
        speedGps = 11.4,
        speedSteps = 10.9,
        altitude = 112.5,
        horizontalAccuracy = 4.2,
        totalAscent = (sec / 30L).toDouble(),
        totalDescent = (sec / 60L).toDouble(),
        calorieMin = 11.7,
        calorieSum = sec * 0.19,
        pressure = 1013.2
    )

    @Test
    fun `3-value BVA sample counts handle 0, 1, 299, 300, 301 buckets and 14400 points under 32KB`() {
        val empty = LiveMetricsCodec.buildMetricsBackfillPayload(1_000L, 0L, emptyList())
        assertTrue(empty.columns.isEmpty())
        assertTrue(empty.rows.isEmpty())
        assertEquals(0L, empty.sampledStepSeconds)

        val single = LiveMetricsCodec.buildMetricsBackfillPayload(1_000L, 5L, listOf(fullPoint(5L)))
        assertEquals(1, single.rows.size)
        assertEquals(0L, single.sampledStepSeconds)
        assertEquals(5.0, single.rows.first().first()!!, 0.01)

        val p299 = (0 until 299).map { fullPoint(it * 3L) }
        val res299 = LiveMetricsCodec.buildMetricsBackfillPayload(1_000L, 298 * 3L, p299)
        assertEquals(299, res299.rows.size)
        assertEquals(3L, res299.sampledStepSeconds)

        val p300 = (0 until 300).map { fullPoint(it * 3L) }
        val res300 = LiveMetricsCodec.buildMetricsBackfillPayload(1_000L, 299 * 3L, p300)
        assertEquals(300, res300.rows.size)
        assertEquals(3L, res300.sampledStepSeconds)

        val p301 = (0 until 301).map { fullPoint(it * 3L) }
        val res301 = LiveMetricsCodec.buildMetricsBackfillPayload(1_000L, 300 * 3L, p301)
        assertEquals(300, res301.rows.size)
        assertEquals(0.0, res301.rows.first().first()!!, 0.01)
        assertEquals(900.0, res301.rows.last().first()!!, 0.01)

        // 4 hours at 1 Hz with all 12 sensors active
        val fourHours = (0 until 14_400).map { fullPoint(it.toLong(), bpm = 120 + (it % 40)) }
        val res4h = LiveMetricsCodec.buildMetricsBackfillPayload(1_000L, 14_399L, fourHours)
        assertEquals(300, res4h.rows.size)
        assertEquals(12, res4h.columns.size)
        assertEquals(2.0, res4h.rows.first().first()!!, 0.01) // latest in bucket 0 (0s,1s,2s)
        assertEquals(14_399.0, res4h.rows.last().first()!!, 0.01)
        assertTrue("Expected step ~48s, got ${res4h.sampledStepSeconds}", res4h.sampledStepSeconds in 45L..55L)

        val encodedBytes = LiveMetricsCodec.encodeMetricsBackfill(res4h)
        assertTrue(
            "4h backfill payload must stay well under MessageClient limit (< 32 KB), was ${encodedBytes.size} B",
            encodedBytes.size < 32_768
        )
    }

    @Test
    fun `indoor workout omits null GPS columns and filters invalid non-positive bpm and pressure`() {
        val indoorPoints = listOf(
            WorkoutPointEntity(
                workoutId = 2L,
                time = "00:00:03",
                latitude = null,
                longitude = null,
                bpm = 0,
                steps = 10,
                stepsMin = 100.0,
                distanceSteps = null,
                distanceGps = null,
                speedGps = null,
                speedSteps = null,
                altitude = null,
                totalAscent = null,
                totalDescent = null,
                calorieMin = 5.2,
                calorieSum = null,
                pressure = 0.0
            ),
            WorkoutPointEntity(
                workoutId = 2L,
                time = "00:00:06",
                latitude = null,
                longitude = null,
                bpm = 132,
                steps = 20,
                stepsMin = 110.0,
                distanceSteps = null,
                distanceGps = null,
                speedGps = null,
                speedSteps = null,
                altitude = null,
                totalAscent = null,
                totalDescent = null,
                calorieMin = 8.4,
                calorieSum = null,
                pressure = -1.0
            )
        )

        val payload = LiveMetricsCodec.buildMetricsBackfillPayload(5_000L, 6L, indoorPoints)
        assertEquals(
            listOf(
                WorkoutSensor.HEART_RATE.id,
                WorkoutSensor.STEPS_PER_MINUTE.id,
                WorkoutSensor.CALORIES_PER_MINUTE.id
            ),
            payload.columns
        )
        assertFalse(payload.columns.contains(WorkoutSensor.SPEED_GPS.id))
        assertFalse(payload.columns.contains(WorkoutSensor.PRESSURE.id))
        assertEquals(2, payload.rows.size)
        // Row 0 has filtered bpm = null (0 filtered out)
        assertEquals(null, payload.rows[0][1])
        assertEquals(132.0, payload.rows[1][1])
    }
}
