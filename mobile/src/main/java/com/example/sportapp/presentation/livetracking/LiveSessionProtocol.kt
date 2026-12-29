package com.example.sportapp.presentation.livetracking

import androidx.annotation.Keep
import com.example.sportapp.data.db.LiveLocationPoint
import com.example.sportapp.data.db.LiveMetricSampleEntity
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException

/** Lekkie metryki na żywo wysyłane przez zegarek przez MessageClient (`/live_metrics`, co 3–5 s). */
@Keep
data class LiveMetricsPayload(
    val timestamp: Long = 0L,
    val startTime: Long = 0L,
    val definitionId: Long = -1L,
    val duration: String? = null,
    val status: String? = null,
    val metrics: Map<String, String>? = null
)

/** Jednorazowy ślad GPS sprzed otwarcia ekranu (`/live_trace_backfill`); punkt = [lat, lon, elapsedSeconds]. */
@Keep
data class LiveTraceBackfillPayload(
    val startTime: Long = 0L,
    val currentElapsedSeconds: Long = 0L,
    val points: List<List<Double>>? = null
)

/** Jednorazowy backfill metryk z zegarka (`/live_metrics_backfill`) dla luk po wygaszeniu ekranu / późnego wejścia. */
@Keep
data class LiveMetricsBackfillPayload(
    val startTime: Long = 0L,
    val currentElapsedSeconds: Long = 0L,
    val sampledStepSeconds: Long = 0L,
    val columns: List<String>? = null,
    val rows: List<List<Double?>>? = null
)

object LiveSessionProtocol {
    const val PATH_WORKOUT_DATA = "/workout_data"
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

    /** Telefon odnawia subskrypcję częściej niż TTL zegarka (60 s). */
    const val SUBSCRIPTION_RENEW_INTERVAL_MS = 25_000L

    /**
     * Stan sesji w DataClient jest publikowany tylko przy START/PAUSE/RESUME/STOP, więc ostatni
     * DataItem aktywnego treningu może mieć kilka godzin. Starszy stan uznajemy za porzucony.
     */
    const val MAX_SESSION_STATE_AGE_MS = 12L * 60L * 60L * 1000L

    val METADATA_KEYS = setOf("duration", "timestamp", "definitionId", "isFinished", "startTime", "status")

    private val gson = Gson()

    fun isFreshSessionState(timestampMillis: Long, nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (timestampMillis <= 0L) return false
        return nowMillis - timestampMillis <= MAX_SESSION_STATE_AGE_MS
    }

    fun parseDurationToSeconds(duration: String?): Long {
        if (duration.isNullOrBlank()) return 0L
        val parts = duration.split(":")
        return try {
            when (parts.size) {
                3 -> parts[0].toLong() * 3600 + parts[1].toLong() * 60 + parts[2].toLong()
                2 -> parts[0].toLong() * 60 + parts[1].toLong()
                else -> 0L
            }
        } catch (e: NumberFormatException) {
            0L
        }
    }

    /**
     * Czas aktywności w chwili [nowMillis]: dla ACTIVE dolicza czas od publikacji stanu,
     * dla PAUSED zwraca zamrożoną wartość.
     */
    fun extrapolateElapsedSeconds(
        durationSeconds: Long,
        status: String?,
        stateTimestampMillis: Long,
        nowMillis: Long = System.currentTimeMillis()
    ): Long {
        if (status != "ACTIVE" || stateTimestampMillis <= 0L) return durationSeconds
        val sinceState = ((nowMillis - stateTimestampMillis) / 1000L).coerceAtLeast(0L)
        return durationSeconds + sinceState
    }

    fun parseMetrics(bytes: ByteArray): LiveMetricsPayload? = try {
        gson.fromJson(String(bytes, Charsets.UTF_8), LiveMetricsPayload::class.java)
    } catch (e: JsonSyntaxException) {
        null
    }

    fun parseBackfill(bytes: ByteArray): LiveTraceBackfillPayload? = try {
        gson.fromJson(String(bytes, Charsets.UTF_8), LiveTraceBackfillPayload::class.java)
    } catch (e: JsonSyntaxException) {
        null
    }

    fun parseMetricsBackfill(bytes: ByteArray): LiveMetricsBackfillPayload? = try {
        gson.fromJson(String(bytes, Charsets.UTF_8), LiveMetricsBackfillPayload::class.java)
    } catch (e: JsonSyntaxException) {
        null
    }

    fun buildBackfillMetricSamples(
        payload: LiveMetricsBackfillPayload,
        sessionStartTime: Long,
        receiptMillis: Long
    ): List<LiveMetricSampleEntity> {
        val columns = payload.columns
        val rows = payload.rows
        if (sessionStartTime <= 0L || columns.isNullOrEmpty() || rows.isNullOrEmpty()) {
            return emptyList()
        }
        val byBucket = sortedMapOf<Int, LiveMetricSampleEntity>()
        for (row in rows) {
            val rawElapsed = row.firstOrNull() ?: continue
            if (!rawElapsed.isFinite()) continue
            val elapsed = rawElapsed.toLong().coerceAtLeast(0L)
            val rawMap = LinkedHashMap<String, Double>()
            for (colIdx in columns.indices) {
                val value = row.getOrNull(colIdx + 1) ?: continue
                if (value.isFinite()) {
                    rawMap[columns[colIdx]] = value
                }
            }
            if (rawMap.isEmpty()) continue
            val estimatedRecordedAt = (receiptMillis - (payload.currentElapsedSeconds - elapsed).coerceAtLeast(0L) * 1000L)
                .coerceAtLeast(sessionStartTime)
            val parsed = LiveMetricParser.parseMetrics(
                metrics = emptyMap(),
                elapsedSeconds = elapsed,
                recordedAtMillis = estimatedRecordedAt,
                rawMetrics = rawMap
            )
            if (!parsed.hasAnyMetric()) continue
            val entity = parsed.toEntity(sessionStartTime)
            byBucket[entity.elapsedBucket] = entity
        }
        return byBucket.values.toList()
    }

    /**
     * Mapuje ślad z zegarka na punkty mapy telefonu. Czas ściany punktu i szacujemy jako
     * `receipt - (currentElapsed - elapsed_i)` (dokładne dla odcinka bez pauz po punkcie i),
     * a do bazy trafiają wyłącznie punkty starsze niż pierwszy punkt GPS zapisany przez telefon.
     */
    fun buildBackfillLocationPoints(
        payload: LiveTraceBackfillPayload,
        receiptMillis: Long,
        firstExistingTimestamp: Long?,
        sessionStartTime: Long
    ): List<LiveLocationPoint> {
        val rawPoints = payload.points.orEmpty()
        if (rawPoints.isEmpty()) return emptyList()
        return rawPoints.mapNotNull { raw ->
            if (raw.size < 3) return@mapNotNull null
            val lat = raw[0]
            val lon = raw[1]
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return@mapNotNull null
            val elapsed = raw[2].toLong()
            val estimated = receiptMillis - (payload.currentElapsedSeconds - elapsed).coerceAtLeast(0L) * 1000L
            val timestamp = estimated.coerceAtLeast(sessionStartTime)
            if (firstExistingTimestamp != null && timestamp >= firstExistingTimestamp) return@mapNotNull null
            LiveLocationPoint(latitude = lat, longitude = lon, timestamp = timestamp)
        }
    }
}
