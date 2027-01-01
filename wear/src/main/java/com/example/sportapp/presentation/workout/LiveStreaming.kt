package com.example.sportapp.presentation.workout

import androidx.annotation.Keep
import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import com.google.gson.Gson
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sprzęt zegarka wymagany przez aktywną definicję sportu (B1, PERF-02).
 * GPS uruchamiany wyłącznie dla trasy/dystansu/prędkości GPS albo jednorazowo do kalibracji barometru.
 */
data class RequiredWorkoutHardware(
    val heartRate: Boolean,
    val stepCounter: Boolean,
    val pressure: Boolean,
    val gps: Boolean,
    val gpsOnlyForAltitudeCalibration: Boolean
)

object WorkoutHardwarePlanner {
    private val HEART_RATE_SENSORS = setOf(
        WorkoutSensor.HEART_RATE, WorkoutSensor.CALORIES_SUM, WorkoutSensor.CALORIES_PER_MINUTE
    )
    private val STEP_SENSORS = setOf(
        WorkoutSensor.STEPS, WorkoutSensor.STEPS_PER_MINUTE, WorkoutSensor.DISTANCE_STEPS, WorkoutSensor.SPEED_STEPS
    )
    private val ALTITUDE_SENSORS = setOf(
        WorkoutSensor.ALTITUDE, WorkoutSensor.TOTAL_ASCENT, WorkoutSensor.TOTAL_DESCENT
    )
    private val GPS_TRACK_SENSORS = setOf(
        WorkoutSensor.MAP, WorkoutSensor.DISTANCE_GPS, WorkoutSensor.SPEED_GPS
    )

    fun resolve(definition: WorkoutDefinition?): RequiredWorkoutHardware {
        if (definition == null) {
            return RequiredWorkoutHardware(
                heartRate = true,
                stepCounter = true,
                pressure = true,
                gps = true,
                gpsOnlyForAltitudeCalibration = false
            )
        }
        val recordingIds = definition.sensors.filter { it.isRecording }.map { it.sensorId }.toSet()
        fun any(sensors: Set<WorkoutSensor>) = sensors.any { it.id in recordingIds }

        val needsAltitude = any(ALTITUDE_SENSORS)
        val needsGpsTrack = any(GPS_TRACK_SENSORS)
        val isIndoor = definition.isIndoor
        return RequiredWorkoutHardware(
            heartRate = any(HEART_RATE_SENSORS),
            stepCounter = any(STEP_SENSORS),
            pressure = needsAltitude || WorkoutSensor.PRESSURE.id in recordingIds,
            gps = needsGpsTrack || (needsAltitude && !isIndoor),
            gpsOnlyForAltitudeCalibration = needsAltitude && !needsGpsTrack && !isIndoor
        )
    }
}

/** Tryb pracy GPS zegarka (PERF-02 / Pre-Mortem PM2). */
enum class WatchGpsMode {
    OFF,
    ACTIVE_HIGH_ACCURACY,
    PAUSED_KEEP_WARM
}

/**
 * Rejestr subskrypcji telefonów na metryki na żywo (B6). Telefon odnawia subskrypcję co ~25 s,
 * a zegarek wysyła `/live_metrics` wyłącznie do węzłów z ważną subskrypcją.
 */
@Singleton
class LiveSubscriptionRegistry @Inject constructor() {
    private val expiryByNode = ConcurrentHashMap<String, Long>()
    private val pendingBackfill: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun subscribe(nodeId: String, nowMillis: Long, requestBackfill: Boolean) {
        val wasActive = (expiryByNode[nodeId] ?: 0L) > nowMillis
        expiryByNode[nodeId] = nowMillis + SUBSCRIPTION_TTL_MS
        if (!wasActive || requestBackfill) {
            pendingBackfill.add(nodeId)
        }
    }

    fun unsubscribe(nodeId: String) {
        expiryByNode.remove(nodeId)
        pendingBackfill.remove(nodeId)
    }

    fun activeSubscribers(nowMillis: Long): List<String> {
        expiryByNode.entries.removeIf { it.value <= nowMillis }
        return expiryByNode.keys.toList()
    }

    fun drainPendingBackfill(nowMillis: Long): List<String> {
        val active = activeSubscribers(nowMillis).toSet()
        val drained = mutableListOf<String>()
        val iterator = pendingBackfill.iterator()
        while (iterator.hasNext()) {
            val nodeId = iterator.next()
            iterator.remove()
            if (nodeId in active) drained.add(nodeId)
        }
        return drained
    }

    fun requeueBackfillIfActive(nodeId: String, nowMillis: Long) {
        if ((expiryByNode[nodeId] ?: 0L) > nowMillis) {
            pendingBackfill.add(nodeId)
        }
    }

    fun clear() {
        expiryByNode.clear()
        pendingBackfill.clear()
    }

    companion object {
        const val SUBSCRIPTION_TTL_MS = 60_000L
    }
}

@Keep
data class LiveMetricsPayload(
    val timestamp: Long,
    val startTime: Long,
    val definitionId: Long,
    val duration: String,
    val status: String,
    val metrics: Map<String, String>
)

@Keep
data class LiveTraceBackfillPayload(
    val startTime: Long,
    val currentElapsedSeconds: Long,
    /** Każdy element: [lat, lon, elapsedSeconds] */
    val points: List<List<Double>>
)

@Keep
data class LiveMetricsBackfillPayload(
    val startTime: Long,
    val currentElapsedSeconds: Long,
    val sampledStepSeconds: Long = 0L,
    /** Aktywne kolumny metryk po kolumnie 0 = elapsedSeconds. */
    val columns: List<String>,
    /** Każdy wiersz: [elapsedSeconds, val_col0, val_col1, ...] (null gdy brak pomiaru). */
    val rows: List<List<Double?>>
)

object LiveMetricsCodec {
    const val PATH_SUBSCRIBE_LIVE = "/subscribe_live"
    const val PATH_UNSUBSCRIBE_LIVE = "/unsubscribe_live"
    const val PATH_LIVE_METRICS = "/live_metrics"
    const val PATH_LIVE_TRACE_BACKFILL = "/live_trace_backfill"
    const val PATH_LIVE_METRICS_BACKFILL = "/live_metrics_backfill"
    const val PATH_PAUSE_RESUME_ACTIVITY = "/pause_resume_activity"
    const val PATH_STOP_ACTIVITY = "/stop_activity"
    const val CMD_PAUSE = "PAUSE"
    const val CMD_RESUME = "RESUME"
    const val STATUS_FINISHED = "FINISHED"
    const val LIVE_METRICS_INTERVAL_MS = 3_000L
    const val MAX_BACKFILL_POINTS = 1_500
    const val MAX_METRICS_BACKFILL_SAMPLES = 300
    const val METRICS_BUCKET_SECONDS = 3L

    private val gson = Gson()

    /** Format metryk zgodny z dotychczasowym `/workout_data` (klucze = `WorkoutSensor.id`). */
    fun buildMetricsMap(point: WorkoutPointEntity?): Map<String, String> {
        if (point == null) return emptyMap()
        val map = LinkedHashMap<String, String>()
        point.bpm?.let { map[WorkoutSensor.HEART_RATE.id] = it.toString() }
        point.distanceGps?.let { map[WorkoutSensor.DISTANCE_GPS.id] = String.format(Locale.US, "%.2f km", it / 1000.0) }
        point.speedGps?.let { map[WorkoutSensor.SPEED_GPS.id] = String.format(Locale.US, "%.1f km/h", it) }
        point.altitude?.let {
            val normalized = if (kotlin.math.abs(it) < 0.5) 0.0 else it
            map[WorkoutSensor.ALTITUDE.id] = String.format(Locale.US, "%.0f m", normalized)
        }
        point.calorieSum?.let { map[WorkoutSensor.CALORIES_SUM.id] = it.toInt().toString() }
        point.calorieMin?.let { map[WorkoutSensor.CALORIES_PER_MINUTE.id] = String.format(Locale.US, "%.1f", it) }
        point.steps?.let { map[WorkoutSensor.STEPS.id] = it.toString() }
        point.stepsMin?.let { map[WorkoutSensor.STEPS_PER_MINUTE.id] = it.toInt().toString() }
        point.totalAscent?.let { map[WorkoutSensor.TOTAL_ASCENT.id] = String.format(Locale.US, "+%.0f m", it) }
        point.totalDescent?.let { map[WorkoutSensor.TOTAL_DESCENT.id] = String.format(Locale.US, "-%.0f m", it) }
        point.pressure?.let { map[WorkoutSensor.PRESSURE.id] = String.format(Locale.US, "%.1f hPa", it) }
        point.distanceSteps?.let { map[WorkoutSensor.DISTANCE_STEPS.id] = String.format(Locale.US, "%.2f km", it / 1000.0) }
        point.speedSteps?.let { map[WorkoutSensor.SPEED_STEPS.id] = String.format(Locale.US, "%.1f km/h", it) }
        return map
    }

    fun encodeMetrics(payload: LiveMetricsPayload): ByteArray = gson.toJson(payload).toByteArray(Charsets.UTF_8)

    fun encodeBackfill(payload: LiveTraceBackfillPayload): ByteArray = gson.toJson(payload).toByteArray(Charsets.UTF_8)

    fun encodeMetricsBackfill(payload: LiveMetricsBackfillPayload): ByteArray = gson.toJson(payload).toByteArray(Charsets.UTF_8)

    private val METRIC_EXTRACTORS: List<Pair<String, (WorkoutPointEntity) -> Double?>> = listOf(
        WorkoutSensor.HEART_RATE.id to { p -> p.bpm?.takeIf { it > 0 }?.toDouble() },
        WorkoutSensor.SPEED_GPS.id to { p -> p.speedGps },
        WorkoutSensor.SPEED_STEPS.id to { p -> p.speedSteps },
        WorkoutSensor.ALTITUDE.id to { p -> p.altitude },
        WorkoutSensor.STEPS_PER_MINUTE.id to { p -> p.stepsMin },
        WorkoutSensor.CALORIES_PER_MINUTE.id to { p -> p.calorieMin },
        WorkoutSensor.CALORIES_SUM.id to { p -> p.calorieSum },
        WorkoutSensor.DISTANCE_GPS.id to { p -> p.distanceGps?.toDouble() },
        WorkoutSensor.DISTANCE_STEPS.id to { p -> p.distanceSteps?.toDouble() },
        WorkoutSensor.TOTAL_ASCENT.id to { p -> p.totalAscent },
        WorkoutSensor.TOTAL_DESCENT.id to { p -> p.totalDescent },
        WorkoutSensor.PRESSURE.id to { p -> p.pressure?.takeIf { it > 0.0 } }
    )

    /**
     * Buduje kompaktowy kolumnowy pakiet historii metryk sprzed otwarcia / z czasu wygaszenia ekranu telefonu.
     * Deduplikuje do kubełków 3 s i decymuje równomiernie do max [maxSamples] próbek (limit ~100 KB MessageClient).
     */
    fun buildMetricsBackfillPayload(
        startTime: Long,
        currentElapsedSeconds: Long,
        points: List<WorkoutPointEntity>,
        maxSamples: Int = MAX_METRICS_BACKFILL_SAMPLES
    ): LiveMetricsBackfillPayload {
        if (points.isEmpty() || maxSamples <= 0) {
            return LiveMetricsBackfillPayload(
                startTime = startTime,
                currentElapsedSeconds = currentElapsedSeconds,
                sampledStepSeconds = 0L,
                columns = emptyList(),
                rows = emptyList()
            )
        }

        val byBucket = sortedMapOf<Long, Pair<Long, WorkoutPointEntity>>()
        for (p in points) {
            val hasMetric = METRIC_EXTRACTORS.any { (_, extract) -> extract(p) != null }
            if (!hasMetric) continue
            val elapsed = OrphanedWorkoutRecoveryManager.parseElapsedSeconds(p.time).coerceAtLeast(0L)
            val bucket = elapsed / METRICS_BUCKET_SECONDS
            byBucket[bucket] = elapsed to p
        }

        val bucketed = byBucket.values.toList()
        if (bucketed.isEmpty()) {
            return LiveMetricsBackfillPayload(
                startTime = startTime,
                currentElapsedSeconds = currentElapsedSeconds,
                sampledStepSeconds = 0L,
                columns = emptyList(),
                rows = emptyList()
            )
        }

        val sampled = if (bucketed.size <= maxSamples) {
            bucketed
        } else {
            val step = (bucketed.size - 1).toDouble() / (maxSamples - 1).coerceAtLeast(1)
            val indices = LinkedHashSet<Int>(maxSamples)
            for (i in 0 until maxSamples) {
                indices.add((i * step).toInt().coerceAtMost(bucketed.lastIndex))
            }
            indices.add(bucketed.lastIndex)
            indices.map { bucketed[it] }
        }

        val activeColumns = METRIC_EXTRACTORS.filter { (_, extract) ->
            sampled.any { (_, point) -> extract(point) != null }
        }
        if (activeColumns.isEmpty()) {
            return LiveMetricsBackfillPayload(
                startTime = startTime,
                currentElapsedSeconds = currentElapsedSeconds,
                sampledStepSeconds = 0L,
                columns = emptyList(),
                rows = emptyList()
            )
        }

        val sampledStepSeconds = if (sampled.size >= 2) {
            (1 until sampled.size).maxOf { (sampled[it].first - sampled[it - 1].first).coerceAtLeast(0L) }
        } else {
            0L
        }

        val rows = sampled.map { (elapsed, point) ->
            ArrayList<Double?>(activeColumns.size + 1).apply {
                add(elapsed.toDouble())
                for ((_, extract) in activeColumns) {
                    add(extract(point))
                }
            }
        }

        return LiveMetricsBackfillPayload(
            startTime = startTime,
            currentElapsedSeconds = currentElapsedSeconds,
            sampledStepSeconds = sampledStepSeconds,
            columns = activeColumns.map { it.first },
            rows = rows
        )
    }

    /**
     * Buduje jednorazowy ślad GPS sprzed otwarcia ekranu na telefonie, zdecymowany równomiernie do
     * [maxPoints] z zachowaniem pierwszego i ostatniego punktu (limit rozmiaru wiadomości MessageClient).
     */
    fun buildBackfillPoints(points: List<WorkoutPointEntity>, maxPoints: Int = MAX_BACKFILL_POINTS): List<List<Double>> {
        val gpsPoints = points.mapNotNull { p ->
            val lat = p.latitude
            val lon = p.longitude
            if (lat != null && lon != null) {
                Triple(lat, lon, OrphanedWorkoutRecoveryManager.parseElapsedSeconds(p.time).toDouble())
            } else {
                null
            }
        }
        if (gpsPoints.isEmpty() || maxPoints <= 0) return emptyList()
        val sampled = if (gpsPoints.size <= maxPoints) {
            gpsPoints
        } else {
            val step = (gpsPoints.size - 1).toDouble() / (maxPoints - 1).coerceAtLeast(1)
            (0 until maxPoints).map { i -> gpsPoints[(i * step).toInt().coerceAtMost(gpsPoints.lastIndex)] }
                .let { if (it.last() != gpsPoints.last()) it.dropLast(1) + gpsPoints.last() else it }
        }
        return sampled.map { (lat, lon, elapsed) -> listOf(lat, lon, elapsed) }
    }
}
