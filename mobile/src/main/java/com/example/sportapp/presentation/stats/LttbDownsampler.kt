package com.example.sportapp.presentation.stats

import com.google.android.gms.maps.model.LatLng
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sqrt

/** Punkt serii wykresu zachowujący oryginalny indeks X (1:1 z `detailTimes` i `data.route`) oraz surową wartość dla tooltipu. */
data class IndexedPoint(
    val index: Int,
    val value: Float,
    val rawValue: Float = value
)

/**
 * Deterministyczny downsampling serii czasowych (LTTB z zachowaniem ekstremów globalnych)
 * oraz iteracyjna decymacja polilinii GPS (algorytm Douglasa-Peuckera w metrach).
 */
object LttbDownsampler {
    const val DEFAULT_MAX_POINTS = 500
    const val DEFAULT_POLYLINE_MIN_SIZE = 1_500
    const val DEFAULT_POLYLINE_TOLERANCE_METERS = 2.5

    private const val METERS_PER_DEGREE_LAT = 111_320.0

    fun downsample(
        points: List<IndexedPoint>,
        maxPoints: Int = DEFAULT_MAX_POINTS
    ): List<IndexedPoint> {
        if (maxPoints <= 0 || points.isEmpty()) return emptyList()
        if (points.size <= maxPoints) return points
        if (maxPoints == 1) return listOf(points.first())
        if (maxPoints == 2) return listOf(points.first(), points.last())

        val selected = ArrayList<IndexedPoint>(maxPoints)
        val bucketSize = (points.size - 2).toDouble() / (maxPoints - 2).toDouble()

        var previousIndex = 0
        selected.add(points[0])

        for (bucket in 0 until maxPoints - 2) {
            val rangeStart = ((bucket * bucketSize).toInt() + 1).coerceAtLeast(1)
            val rangeEnd = (((bucket + 1) * bucketSize).toInt() + 1).coerceAtMost(points.size - 1)

            val avgStart = (((bucket + 1) * bucketSize).toInt() + 1).coerceAtMost(points.size - 1)
            val avgEnd = (((bucket + 2) * bucketSize).toInt() + 1).coerceAtMost(points.size)
            var avgX = 0.0
            var avgY = 0.0
            var avgCount = 0
            for (j in avgStart until avgEnd) {
                avgX += points[j].index.toDouble()
                avgY += points[j].value.toDouble()
                avgCount++
            }
            if (avgCount > 0) {
                avgX /= avgCount
                avgY /= avgCount
            } else {
                avgX = points.last().index.toDouble()
                avgY = points.last().value.toDouble()
            }

            val aX = points[previousIndex].index.toDouble()
            val aY = points[previousIndex].value.toDouble()

            var bestArea = -1.0
            var bestIdx = rangeStart
            for (j in rangeStart until rangeEnd) {
                val pX = points[j].index.toDouble()
                val pY = points[j].value.toDouble()
                val area = abs((aX - avgX) * (pY - aY) - (aX - pX) * (avgY - aY))
                if (area > bestArea) {
                    bestArea = area
                    bestIdx = j
                }
            }

            selected.add(points[bestIdx])
            previousIndex = bestIdx
        }

        selected.add(points.last())

        // Zachowanie globalnego minimum i maksimum (piki tętna, prędkości, wysokości)
        if (maxPoints >= 4) {
            val globalMin = points.minByOrNull { it.value }
            val globalMax = points.maxByOrNull { it.value }
            val pinnedIndices = mutableSetOf<Int>()

            listOfNotNull(globalMin, globalMax).forEach { extremum ->
                val existingPos = selected.indexOfFirst { it.index == extremum.index }
                if (existingPos >= 0) {
                    pinnedIndices.add(existingPos)
                } else {
                    var replacePos = -1
                    var bestDist = Int.MAX_VALUE
                    for (pos in 1 until selected.lastIndex) {
                        if (pos in pinnedIndices) continue
                        val dist = abs(selected[pos].index - extremum.index)
                        if (dist < bestDist) {
                            bestDist = dist
                            replacePos = pos
                        }
                    }
                    if (replacePos != -1) {
                        selected[replacePos] = extremum
                        pinnedIndices.add(replacePos)
                    }
                }
            }
            selected.sortBy { it.index }
        }

        return selected
    }

    /**
     * Iteracyjny algorytm Douglasa-Peuckera bez rekurencji (bezpieczny dla tras 36 000+ punktów).
     */
    fun decimatePolyline(
        route: List<LatLng>,
        toleranceMeters: Double = DEFAULT_POLYLINE_TOLERANCE_METERS,
        minSizeToDecimate: Int = DEFAULT_POLYLINE_MIN_SIZE
    ): List<LatLng> {
        if (route.size <= minSizeToDecimate || route.size <= 2 || toleranceMeters <= 0.0) {
            return route
        }

        val lat0 = route[0].latitude
        val lon0 = route[0].longitude
        val cosLat = cos(Math.toRadians(lat0)).coerceAtLeast(1e-6)
        val metersPerDegLon = METERS_PER_DEGREE_LAT * cosLat

        val xs = DoubleArray(route.size)
        val ys = DoubleArray(route.size)
        for (i in route.indices) {
            xs[i] = (route[i].longitude - lon0) * metersPerDegLon
            ys[i] = (route[i].latitude - lat0) * METERS_PER_DEGREE_LAT
        }

        val keep = BooleanArray(route.size)
        keep[0] = true
        keep[route.lastIndex] = true

        val stack = ArrayDeque<Pair<Int, Int>>()
        stack.addLast(0 to route.lastIndex)

        while (stack.isNotEmpty()) {
            val (start, end) = stack.removeLast()
            if (end - start <= 1) continue

            val sx = xs[start]
            val sy = ys[start]
            val dx = xs[end] - sx
            val dy = ys[end] - sy
            val segLenSq = dx * dx + dy * dy
            val segLen = if (segLenSq > 0.0) sqrt(segLenSq) else 0.0

            var maxDist = -1.0
            var splitIdx = -1
            for (i in start + 1 until end) {
                val dist = if (segLen == 0.0) {
                    hypot(xs[i] - sx, ys[i] - sy)
                } else {
                    abs(dy * (xs[i] - sx) - dx * (ys[i] - sy)) / segLen
                }
                if (dist > maxDist) {
                    maxDist = dist
                    splitIdx = i
                }
            }

            if (maxDist > toleranceMeters && splitIdx != -1) {
                keep[splitIdx] = true
                stack.addLast(start to splitIdx)
                stack.addLast(splitIdx to end)
            }
        }

        val decimated = ArrayList<LatLng>()
        for (i in route.indices) {
            if (keep[i]) decimated.add(route[i])
        }
        return decimated
    }
}
