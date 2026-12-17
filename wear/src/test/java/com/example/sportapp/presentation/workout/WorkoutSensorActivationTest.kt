package com.example.sportapp.presentation.workout

import android.location.Location
import com.example.sportapp.data.db.WorkoutDao
import com.example.sportapp.data.model.SensorConfig
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.presentation.sensors.WorkoutStatus
import com.example.sportapp.presentation.settings.HealthData
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkoutSensorActivationTest {

    @Test
    fun `multiple ACTIVE to PAUSED to ACTIVE transitions freeze time, steps, GPS distance and calories during pause`() = runBlocking {
        val healthData = HealthData(weight = 75.0, restingHR = 60, maxHR = 190, stepLength = 80)
        val t0 = 1_702_100_000_000L
        val tracker = WorkoutPauseSessionTracker(startTimeMillis = t0)

        fun loc(lat: Double, lon: Double, speedMps: Float) = Location("gps").apply {
            latitude = lat
            longitude = lon
            speed = speedMps
        }

        // Phase 1: ACTIVE for 10 seconds (t0 .. t0 + 10s), hardware step counter 1000 -> 1030 (+30 steps)
        tracker.onStepCounterEvent(1000) // baseline
        tracker.onLocationUpdate(loc(52.2300, 21.0100, 3.0f))
        for (sec in 1..10) {
            tracker.onStepCounterEvent(1000 + sec * 3)
            tracker.onTimerTick(t0 + sec * 1000L, heartRate = 150f, healthData = healthData)
        }
        tracker.onLocationUpdate(loc(52.2309, 21.0100, 3.5f)) // ~100 m north
        val distAfterPhase1 = tracker.totalDistanceMeters
        val caloriesAfterPhase1 = tracker.totalCaloriesKcal

        assertEquals(10L, tracker.elapsedSeconds(t0 + 10_000L))
        assertEquals(30, tracker.currentSteps)

        // Phase 2: PAUSED for 15 minutes (t0 + 10s .. t0 + 910s)
        // Athlete walks +500 steps in a cafe and rides 2 km on transit while paused!
        tracker.pause(t0 + 10_000L)
        assertEquals(WorkoutStatus.PAUSED, tracker.status)
        assertEquals(0f, tracker.speedKmH, 0.001f)

        tracker.onStepCounterEvent(1300) // ignored while PAUSED
        tracker.onLocationUpdate(loc(52.2500, 21.0300, 12.0f)) // ignored while PAUSED
        tracker.onTimerTick(t0 + 400_000L, heartRate = 110f, healthData = healthData)

        assertEquals(10L, tracker.elapsedSeconds(t0 + 910_000L))
        assertEquals(30, tracker.currentSteps)
        assertEquals(distAfterPhase1, tracker.totalDistanceMeters, 0.001f)
        assertEquals(caloriesAfterPhase1, tracker.totalCaloriesKcal, 0.0001)

        // Phase 3: RESUME at t0 + 910s for 5 seconds (hardware step counter is now at 1530 -> 1545 = +15 steps)
        val tResume1 = t0 + 910_000L
        tracker.resume(tResume1)
        assertEquals(WorkoutStatus.ACTIVE, tracker.status)
        assertEquals(0f, tracker.speedKmH, 0.001f)

        // First post-resume step event re-establishes baseline (1530) -> +0 jump from paused 500 steps!
        tracker.onStepCounterEvent(1530)
        assertEquals(30, tracker.currentSteps)

        // First post-resume GPS fix at new location re-establishes baseline -> +0 straight-line jump!
        tracker.onLocationUpdate(loc(52.2500, 21.0300, 3.0f))
        assertEquals(distAfterPhase1, tracker.totalDistanceMeters, 0.001f)

        for (sec in 1..5) {
            tracker.onStepCounterEvent(1530 + sec * 3)
            tracker.onTimerTick(tResume1 + sec * 1000L, heartRate = 150f, healthData = healthData)
        }
        tracker.onLocationUpdate(loc(52.25045, 21.0300, 3.2f)) // ~50 m further north

        assertEquals(15L, tracker.elapsedSeconds(tResume1 + 5_000L))
        assertEquals(45, tracker.currentSteps) // 30 + 15 (zero paused steps leaked!)
        assertEquals(distAfterPhase1 + 50f, tracker.totalDistanceMeters, 5f)

        // Phase 4: Second PAUSE (30s) and second RESUME (5s, +10 steps)
        val tPause2 = tResume1 + 5_000L
        tracker.pause(tPause2)
        val caloriesAtPause2 = tracker.totalCaloriesKcal
        val tResume2 = tPause2 + 30_000L
        assertEquals(15L, tracker.elapsedSeconds(tResume2))

        tracker.resume(tResume2)
        tracker.onStepCounterEvent(2000) // +455 paused steps ignored!
        tracker.onStepCounterEvent(2010) // +10 active steps counted
        tracker.onTimerTick(tResume2 + 1_000L, heartRate = 150f, healthData = healthData)

        assertEquals(16L, tracker.elapsedSeconds(tResume2 + 1_000L))
        assertEquals(55, tracker.currentSteps)
        // First post-resume tick adds only 1s of calories, NOT 31s!
        val singleSecondCalorieIncrement = tracker.totalCaloriesKcal - caloriesAtPause2
        assertEquals(CalorieCalculator_expectedOneSecond(150f, healthData), singleSecondCalorieIncrement, 0.01)
    }

    @Test
    fun `WorkoutLogger cadence window uses active workout seconds so wall-clock pause does not depress cadence`() = runBlocking {
        val dao = mockk<WorkoutDao>(relaxed = true)
        val sensors = WorkoutSensor.entries.map { SensorConfig(it.id, isVisible = true, isRecording = true) }
        val logger = WorkoutLogger(
            workoutDao = dao,
            workoutId = 1L,
            healthData = HealthData(stepLength = 80),
            sensorConfigs = sensors
        )

        // 10 seconds of running at 180 spm (3 steps/sec) -> pause -> 5 more active seconds at 180 spm
        for (sec in 1L..10L) {
            logger.logData(durationSeconds = sec, kroki = (sec * 3).toInt())
        }
        // Even if 10 minutes of wall-clock pause happen here, active durationSeconds resumes at 11..15!
        var lastPoint = logger.logData(durationSeconds = 11L, kroki = 33)
        for (sec in 12L..15L) {
            lastPoint = logger.logData(durationSeconds = sec, kroki = (sec * 3).toInt())
        }

        assertNotNull(lastPoint.stepsMin)
        assertEquals(180.0, lastPoint.stepsMin!!, 0.5)
    }

    private fun CalorieCalculator_expectedOneSecond(hr: Float, data: HealthData): Double {
        val intensity = (hr - data.restingHR) / (data.maxHR - data.restingHR).toDouble()
        val vo2 = (intensity * 40.0) + 3.5
        val perMin = (vo2 * data.weight / 1000.0) * 5.0
        return perMin / 60.0
    }
}
