package com.example.sportapp.presentation.stats

import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class DownsamplingLttbTest {

    @Test
    fun `downsample handles empty, single and under-limit series without mutation`() {
        assertTrue(LttbDownsampler.downsample(emptyList(), 500).isEmpty())
        assertTrue(LttbDownsampler.downsample(listOf(IndexedPoint(0, 1f)), 0).isEmpty())

        val single = listOf(IndexedPoint(5, 42f))
        assertEquals(single, LttbDownsampler.downsample(single, 500))

        val small = (0 until 500).map { IndexedPoint(it, it.toFloat()) }
        assertEquals(small, LttbDownsampler.downsample(small, 500))
    }

    @Test
    fun `downsample reduces 36000 points deterministically to 500 preserving endpoints and global extrema`() {
        val raw = (0 until 36_000).map { i ->
            val value = when (i) {
                7_777 -> 215.0f   // sharp global max spike (e.g. HR peak)
                22_222 -> 42.0f   // sharp global min dip
                else -> 130.0f + 15.0f * sin(i / 200.0).toFloat()
            }
            IndexedPoint(i, value)
        }

        val firstRun = LttbDownsampler.downsample(raw, LttbDownsampler.DEFAULT_MAX_POINTS)
        val secondRun = LttbDownsampler.downsample(raw, LttbDownsampler.DEFAULT_MAX_POINTS)

        assertEquals(500, firstRun.size)
        assertEquals(firstRun, secondRun)
        assertEquals(raw.first(), firstRun.first())
        assertEquals(raw.last(), firstRun.last())
        assertTrue(firstRun.any { it.index == 7_777 && it.value == 215.0f })
        assertTrue(firstRun.any { it.index == 22_222 && it.value == 42.0f })
        // Strictly increasing original X indices so detailTimes[x] & route[x] stay aligned 1:1
        assertTrue(firstRun.zipWithNext().all { (a, b) -> a.index < b.index })
    }

    @Test
    fun `decimatePolyline preserves routes under threshold and collapses collinear 5000-point line to 2 points`() {
        val shortRoute = (0 until 1_500).map { i -> LatLng(52.0 + i * 0.0001, 21.0) }
        assertEquals(shortRoute, LttbDownsampler.decimatePolyline(shortRoute))

        val straightLine = (0 until 5_000).map { i -> LatLng(52.0 + i * 0.00001, 21.0) }
        val decimated = LttbDownsampler.decimatePolyline(straightLine)
        assertEquals(2, decimated.size)
        assertEquals(straightLine.first(), decimated.first())
        assertEquals(straightLine.last(), decimated.last())
    }

    @Test
    fun `decimatePolyline keeps sharp corners and handles 36000-point route iteratively without StackOverflow`() {
        val route = (0 until 36_000).map { i ->
            val lat = 52.0 + i * 0.00001
            val lon = if (i == 18_000) 21.005 else 21.0 // ~340 m sharp detour peak
            LatLng(lat, lon)
        }

        val decimated = LttbDownsampler.decimatePolyline(route)
        assertTrue(decimated.size < 20)
        assertEquals(route.first(), decimated.first())
        assertEquals(route.last(), decimated.last())
        assertTrue(decimated.any { it.longitude == 21.005 })
    }

    @Test
    fun `downsample preserves rawValue metadata on selected points and pinned extrema`() {
        val points = (0 until 2_000).map { i ->
            val smoothed = if (i == 999) 190f else 120f + (i % 10).toFloat()
            val raw = if (i == 999) 204f else smoothed + 3.5f
            IndexedPoint(index = i, value = smoothed, rawValue = raw)
        }

        val sampled = LttbDownsampler.downsample(points, 200)
        assertEquals(200, sampled.size)
        val peak = sampled.first { it.index == 999 }
        assertEquals(190f, peak.value, 1e-4f)
        assertEquals(204f, peak.rawValue, 1e-4f)
        assertTrue(sampled.all { it.rawValue == points[it.index].rawValue })
    }
}
