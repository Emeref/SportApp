package com.example.sportapp.presentation.workout

import com.example.sportapp.data.db.WorkoutDao
import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.data.model.SensorConfig
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.presentation.settings.HealthData
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ElevationProcessorTest {

    @Test
    fun `flat walk with wind gusts and 1 to 5m spikes produces zero phantom elevation`() {
        val processor = ElevationProcessor(source = ElevationSource.BAROMETER, baseType = "Walking")
        // Symulacja wietrznego spaceru (jak ID=501 / ID=481): szum +/-1.8 m + nagłe piki +5.2 m
        val noisyFlat = (0 until 300).map { sec ->
            when {
                sec % 47 == 0 -> 155.2 // nagły podmuch wiatru +5.2 m
                sec % 31 == 0 -> 147.8 // ujemny pik -2.2 m
                sec % 2 == 0 -> 151.4
                else -> 149.6
            }
        }
        noisyFlat.forEach { alt ->
            processor.addSample(altitudeMeters = alt, dtSeconds = 1.0, isMoving = true)
        }

        assertEquals(0.0, processor.totalAscent, 0.01)
        assertEquals(0.0, processor.totalDescent, 0.01)
    }

    @Test
    fun `3-value BVA on barometric 3m hysteresis threshold`() {
        // 2.9 m (< 3.0 m) -> brak zaliczenia podejścia
        val pBelow = ElevationProcessor(source = ElevationSource.BAROMETER)
        repeat(10) { pBelow.addSample(100.0) }
        repeat(40) { pBelow.addSample(102.9) }
        assertEquals(0.0, pBelow.totalAscent, 0.01)

        // 3.1 m (> 3.0 m) -> zaliczenie podejścia po ustabilizowaniu EMA
        val pAbove = ElevationProcessor(source = ElevationSource.BAROMETER)
        repeat(10) { pAbove.addSample(100.0) }
        repeat(40) { pAbove.addSample(103.1) }
        assertTrue("Expected ascent >= 3.0m for 3.1m climb, got ${pAbove.totalAscent}", pAbove.totalAscent >= 3.0)
        assertEquals(0.0, pAbove.totalDescent, 0.01)
    }

    @Test
    fun `GPS-only 5m hysteresis ignores 4m noise and captures real 20m climb`() {
        val processor = ElevationProcessor(source = ElevationSource.GPS, baseType = "Running")
        repeat(10) { processor.addSample(200.0) }
        repeat(20) { processor.addSample(204.0) }
        repeat(20) { processor.addSample(200.0) }
        assertEquals(0.0, processor.totalAscent, 0.01)
        assertEquals(0.0, processor.totalDescent, 0.01)

        repeat(40) { step ->
            processor.addSample(200.0 + (step + 1) * 0.5) // +20 m w 40 s
        }
        repeat(15) { processor.addSample(220.0) }
        assertTrue("Expected ~20m ascent, got ${processor.totalAscent}", processor.totalAscent in 17.0..21.0)
    }

    @Test
    fun `stationary gating blocks weather drift during standstill and reanchors after 10s`() {
        val processor = ElevationProcessor(source = ElevationSource.BAROMETER, baseType = "Walking")
        repeat(10) { processor.addSample(150.0, isMoving = true) }

        // Postój 30 s na wietrze/zmianie ciśnienia (+8 m pozornej wysokości)
        repeat(30) { idx ->
            processor.addSample(150.0 + (idx + 1) * (8.0 / 30.0), isMoving = false)
        }
        assertEquals(0.0, processor.totalAscent, 0.01)

        // Wznowienie marszu na nowej wysokości 158 m nie może wywołać fałszywego skoku +8 m
        repeat(10) { processor.addSample(158.0, isMoving = true) }
        assertEquals(0.0, processor.totalAscent, 0.01)
    }

    @Test
    fun `vertical sports disable stationary gating so stair climbing with zero GPS speed counts elevation`() {
        val processor = ElevationProcessor(source = ElevationSource.BAROMETER, baseType = "StairClimbing")
        repeat(5) { processor.addSample(100.0, isMoving = false) }
        repeat(30) { i ->
            processor.addSample(100.0 + (i + 1) * 0.5, isMoving = false) // +15 m na klatce schodowej
        }
        repeat(10) { processor.addSample(115.0, isMoving = false) }

        assertTrue("Expected StairClimbing ascent >= 12m, got ${processor.totalAscent}", processor.totalAscent >= 12.0)
    }

    @Test
    fun `pause resume boundary ignores altitude change taken while paused`() {
        val processor = ElevationProcessor(source = ElevationSource.BAROMETER, baseType = "Hiking")
        repeat(5) { processor.addSample(500.0, isMoving = true) }
        repeat(20) { i -> processor.addSample(500.0 + (i + 1) * 0.5, isMoving = true) } // +10 m
        repeat(10) { processor.addSample(510.0, isMoving = true) }
        val ascentBeforePause = processor.totalAscent
        assertTrue(ascentBeforePause >= 8.0)

        // Pauza + wjazd kolejką o +200 m -> wznowienie na 710 m
        processor.onPauseOrResumeBoundary()
        repeat(15) { processor.addSample(710.0, isMoving = true) }

        assertEquals(ascentBeforePause, processor.totalAscent, 0.01)
        assertEquals(0.0, processor.totalDescent, 0.01)
    }

    @Test
    fun `cycling hill loop with superimposed jitter preserves true ascent and loop closure`() {
        val processor = ElevationProcessor(source = ElevationSource.BAROMETER, baseType = "Cycling")
        // Podjazd 100 m w 200 s, potem zjazd 100 m w 200 s, z szumem +/-1.2 m
        for (sec in 0 until 420) {
            val trueAlt = when {
                sec < 10 -> 150.0
                sec < 210 -> 150.0 + (sec - 10) * 0.5
                sec < 220 -> 250.0
                else -> (250.0 - (sec - 220) * 0.5).coerceAtLeast(150.0)
            }
            val jitter = if (sec % 2 == 0) 1.2 else -1.2
            processor.addSample(trueAlt + jitter, dtSeconds = 1.0, isMoving = true)
        }

        assertTrue("Expected ascent ~100m, got ${processor.totalAscent}", processor.totalAscent in 94.0..103.0)
        assertTrue("Expected descent ~100m, got ${processor.totalDescent}", processor.totalDescent in 94.0..103.0)
        assertTrue("Loop closure |asc - desc| should be <= 4m", abs(processor.totalAscent - processor.totalDescent) <= 4.0)
    }

    @Test
    fun `live WorkoutLogger and batch WorkoutMath produce matching ascent and descent`() = runBlocking {
        val dao = mockk<WorkoutDao>(relaxed = true)
        val sensors = listOf(
            SensorConfig(WorkoutSensor.ALTITUDE.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.TOTAL_ASCENT.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.TOTAL_DESCENT.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.SPEED_GPS.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.DISTANCE_GPS.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.PRESSURE.id, isVisible = true, isRecording = true)
        )
        val logger = WorkoutLogger(
            workoutDao = dao,
            workoutId = 42L,
            healthData = HealthData(),
            sensorConfigs = sensors,
            baseType = "Running",
            elevationSource = ElevationSource.BAROMETER
        )

        val loggedPoints = mutableListOf<WorkoutPointEntity>()
        for (sec in 1L..80L) {
            val alt = when {
                sec <= 40L -> 100.0 + sec * 0.4
                else -> 116.0 - (sec - 40L) * 0.3
            }
            val pt = logger.logData(
                durationSeconds = sec,
                gpsDystans = sec * 3.0f,
                predkoscGps = 10.8f,
                wysokosc = alt,
                pressure = 1013.2 - (alt - 100.0) * 0.12
            )
            loggedPoints.add(pt)
        }

        val finalStats = logger.getFinalStats()
        val batchStats = WorkoutMath.calculateSessionStats(
            points = loggedPoints,
            durationSeconds = 80L,
            totalDistanceMeters = 240.0,
            totalSteps = 0,
            totalDistanceGpsMeters = 240.0,
            baseType = "Running",
            elevationSource = ElevationSource.BAROMETER
        )

        assertEquals(finalStats["totalAscent"] as Double, batchStats.totalAscent, 0.05)
        assertEquals(finalStats["totalDescent"] as Double, batchStats.totalDescent, 0.05)
        assertTrue(batchStats.totalAscent > 10.0)
        assertTrue(batchStats.totalDescent > 6.0)
    }

    @Test
    fun `Skiing allows fast 4m per second descent while Walking clamps to 2_5m per second`() {
        val ski = ElevationProcessor(source = ElevationSource.BAROMETER, baseType = "Skiing")
        val walk = ElevationProcessor(source = ElevationSource.BAROMETER, baseType = "Walking")

        // Stabilizacja na 1000 m, potem 30 s zjazdu -4.0 m/s (-120 m) + 15 s plateau
        repeat(5) {
            ski.addSample(1000.0, dtSeconds = 1.0, isMoving = true)
            walk.addSample(1000.0, dtSeconds = 1.0, isMoving = true)
        }
        for (s in 1..30) {
            val alt = 1000.0 - s * 4.0
            ski.addSample(alt, dtSeconds = 1.0, isMoving = true)
            walk.addSample(alt, dtSeconds = 1.0, isMoving = true)
        }
        repeat(15) {
            ski.addSample(880.0, dtSeconds = 1.0, isMoving = true)
            walk.addSample(880.0, dtSeconds = 1.0, isMoving = true)
        }

        // Narciarz (limit 5 m/s) rejestruje prawie cały 120 m zjazd; piechur (limit 2.5 m/s) jest wyraźnie przycięty podczas zjazdu
        assertTrue("Expected Skiing descent >= 110m, got ${ski.totalDescent}", ski.totalDescent >= 110.0)
        assertTrue(
            "Expected Skiing descent (${ski.totalDescent}) to stay cleanly above clamped Walking intermediate response",
            ski.totalDescent > 110.0
        )
        // Sprawdź bezpośrednio w trakcie samego zjazdu (przed plateau) dla jasnego rozdzielenia clampu
        val skiMid = ElevationProcessor(source = ElevationSource.BAROMETER, baseType = "Skiing")
        val walkMid = ElevationProcessor(source = ElevationSource.BAROMETER, baseType = "Walking")
        repeat(5) {
            skiMid.addSample(1000.0, dtSeconds = 1.0, isMoving = true)
            walkMid.addSample(1000.0, dtSeconds = 1.0, isMoving = true)
        }
        for (s in 1..20) {
            val alt = 1000.0 - s * 4.0
            skiMid.addSample(alt, dtSeconds = 1.0, isMoving = true)
            walkMid.addSample(alt, dtSeconds = 1.0, isMoving = true)
        }
        assertTrue(
            "Expected Skiing (${skiMid.totalDescent}) >> clamped Walking (${walkMid.totalDescent}) during -4m/s descent",
            skiMid.totalDescent > walkMid.totalDescent + 15.0
        )
    }

    @Test
    fun `non-1Hz dtSeconds sampling and null altitude gaps preserve true climb without false clamping`() {
        // Punkty z lukami altitude == null co 10 s (realny wzrost +15 m co 10 s = 1.5 m/s <= 2.5 m/s)
        val points = mutableListOf<WorkoutPointEntity>()
        for (sec in 0..100) {
            val hasAlt = sec % 10 == 0
            val alt = if (hasAlt) 100.0 + sec * 1.5 else null
            points.add(
                WorkoutPointEntity(
                    workoutId = 1L,
                    time = String.format(java.util.Locale.US, "00:%02d:%02d", sec / 60, sec % 60),
                    latitude = null,
                    longitude = null,
                    bpm = 130,
                    steps = null,
                    stepsMin = null,
                    distanceSteps = null,
                    distanceGps = sec * 3,
                    speedGps = 10.8,
                    speedSteps = null,
                    altitude = alt,
                    totalAscent = null,
                    totalDescent = null,
                    calorieMin = 8.0,
                    calorieSum = sec * 0.1,
                    pressure = 1000.0
                )
            )
        }
        val batch = ElevationProcessor.processPoints(points, baseType = "Running")
        // Z prawidłowym dt=10s zamiast błędnego dt=1s podejście 1.5 m/s NIE jest przycinane do 2.5m/10s!
        assertTrue(
            "Expected ascent >= 80m across 10s altitude gaps, got ${batch.totalAscent}",
            batch.totalAscent >= 80.0
        )
        assertEquals(0.0, batch.totalDescent, 0.01)
    }

    @Test
    fun `barometer-only WorkoutLogger without GPS or steps still counts ascent and ignores paused jump`() = runBlocking {
        val dao = mockk<WorkoutDao>(relaxed = true)
        // Tylko barometr / wysokość — GPS i kroki NIE są rejestrowane (np. GPS użyty wyłącznie do kalibracji)
        val sensors = listOf(
            SensorConfig(WorkoutSensor.ALTITUDE.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.TOTAL_ASCENT.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.TOTAL_DESCENT.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.PRESSURE.id, isVisible = true, isRecording = true)
        )
        val logger = WorkoutLogger(
            workoutDao = dao,
            workoutId = 77L,
            healthData = HealthData(),
            sensorConfigs = sensors,
            baseType = "Hiking",
            elevationSource = ElevationSource.BAROMETER
        )

        // Nawet jeśli caller przekaże zera GPS/kroków, brak rejestrowanej telemetrii ruchu -> isMoving = true
        for (sec in 1L..50L) {
            val alt = 100.0 + minOf(sec, 35L) * 0.5
            logger.logData(
                durationSeconds = sec,
                kroki = 0,
                gpsDystans = 0f,
                predkoscGps = 0f,
                wysokosc = alt,
                pressure = 1005.0
            )
        }
        val ascentBeforePause = logger.currentTotalAscent
        assertTrue("Expected barometer-only ascent >= 14m, got $ascentBeforePause", ascentBeforePause >= 14.0)

        // Pauza + skok o +150 m na wyciągu -> wznowienie nie może doliczyć 150 m
        logger.onPauseOrResumeBoundary()
        for (sec in 51L..65L) {
            logger.logData(
                durationSeconds = sec,
                kroki = 0,
                gpsDystans = 0f,
                predkoscGps = 0f,
                wysokosc = 267.5,
                pressure = 988.0
            )
        }
        assertEquals(ascentBeforePause, logger.currentTotalAscent, 0.01)
        assertEquals(0.0, logger.currentTotalDescent, 0.01)
    }
}
