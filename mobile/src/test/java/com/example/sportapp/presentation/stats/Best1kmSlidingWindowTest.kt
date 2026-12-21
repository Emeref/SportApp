package com.example.sportapp.presentation.stats

import com.example.sportapp.data.LapManager
import com.example.sportapp.data.db.WorkoutPointEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class Best1kmSlidingWindowTest {

    private fun point(sec: Long, distMeters: Int): WorkoutPointEntity {
        val h = sec / 3600L
        val m = (sec % 3600L) / 60L
        val s = sec % 60L
        return WorkoutPointEntity(
            workoutId = 1L,
            time = String.format(Locale.US, "%02d:%02d:%02d", h, m, s),
            latitude = null,
            longitude = null,
            bpm = null,
            steps = null,
            stepsMin = null,
            distanceSteps = null,
            distanceGps = distMeters,
            speedGps = null,
            speedSteps = null,
            altitude = null,
            totalAscent = null,
            totalDescent = null,
            calorieMin = null,
            calorieSum = null
        )
    }

    private fun bruteForceBest1kmDurationMs(points: List<WorkoutPointEntity>): Long? {
        var best = Long.MAX_VALUE
        for (i in points.indices) {
            val dStart = points[i].distanceGps ?: 0
            for (j in i + 1 until points.size) {
                val dEnd = points[j].distanceGps ?: 0
                if (dEnd - dStart >= 1000) {
                    val dur = LapManager.parseElapsedMillis(points[j].time) -
                        LapManager.parseElapsedMillis(points[i].time)
                    if (dur in 1 until best) best = dur
                    break
                }
            }
        }
        return if (best == Long.MAX_VALUE) null else best
    }

    @Test
    fun `3-value BVA around 1000m distance boundary`() {
        assertNull(ActivityDetailViewModel.findBest1kmSegmentIndices(listOf(point(0, 0), point(300, 999))))

        val exact1000 = listOf(point(0, 0), point(240, 1000))
        assertEquals(0..1, ActivityDetailViewModel.findBest1kmSegmentIndices(exact1000))

        val over1000 = listOf(point(0, 0), point(241, 1001))
        assertEquals(0..1, ActivityDetailViewModel.findBest1kmSegmentIndices(over1000))
    }

    @Test
    fun `sliding window matches brute-force oracle on variable-pace run`() {
        val points = mutableListOf<WorkoutPointEntity>()
        var dist = 0
        for (sec in 0L..900L) {
            val speedMps = when {
                sec in 300L..550L -> 5 // fastest burst
                sec in 100L..299L -> 3
                else -> 2
            }
            if (sec > 0L) dist += speedMps
            points.add(point(sec, dist))
        }

        val range = ActivityDetailViewModel.findBest1kmSegmentIndices(points)
        assertNotNull(range)
        val actualDurationMs = LapManager.parseElapsedMillis(points[range!!.last].time) -
            LapManager.parseElapsedMillis(points[range.first].time)
        assertEquals(bruteForceBest1kmDurationMs(points), actualDurationMs)
    }

    @Test
    fun `supports multi-day workouts crossing 24h boundary without wraparound`() {
        val base = 23L * 3600L + 58L * 60L // 23:58:00
        val points = listOf(
            point(base, 0),
            point(base + 100L, 400),
            point(base + 300L, 1000), // 24:03:00 (300s)
            point(base + 500L, 2000)  // 24:06:20 (200s — fastest 1km crossing 24h!)
        )
        val range = ActivityDetailViewModel.findBest1kmSegmentIndices(points)
        assertEquals(2..3, range)
    }

    @Test
    fun `handles 36000-point 10h workout accurately`() {
        val points = (0L until 36_000L).map { sec ->
            val dist = (sec * 3L + if (sec in 18_000L..18_250L) (sec - 18_000L) * 2L else 0L).toInt()
            point(sec, dist)
        }
        val range = ActivityDetailViewModel.findBest1kmSegmentIndices(points)
        assertNotNull(range)
        assertTrue(range!!.first in 17_900..18_300)
        assertTrue(points[range.last].distanceGps!! - points[range.first].distanceGps!! >= 1000)
    }
}
