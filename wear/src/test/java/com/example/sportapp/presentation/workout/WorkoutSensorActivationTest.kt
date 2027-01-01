package com.example.sportapp.presentation.workout

import android.location.Location
import com.example.sportapp.TextsWearPL
import com.example.sportapp.data.db.WorkoutDao
import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.data.model.SensorConfig
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.presentation.sensors.WorkoutStatus
import com.example.sportapp.presentation.settings.HealthData
import com.google.android.gms.location.Priority
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun `WorkoutHardwarePlanner enables only hardware required by active sport definition`() {
        val strengthOnlyHr = WorkoutDefinition(
            id = 1L,
            name = "Siłownia",
            iconName = "FitnessCenter",
            sensors = listOf(
                SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.CALORIES_SUM.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.MAP.id, isVisible = true, isRecording = false)
            ),
            baseType = "Strength"
        )
        assertEquals(
            RequiredWorkoutHardware(
                heartRate = true,
                stepCounter = false,
                pressure = false,
                gps = false,
                gpsOnlyForAltitudeCalibration = false
            ),
            WorkoutHardwarePlanner.resolve(strengthOnlyHr)
        )

        val stepsOnlyIndoor = WorkoutDefinition(
            id = 2L,
            name = "Bieżnia",
            iconName = "DirectionsRun",
            sensors = listOf(
                SensorConfig(WorkoutSensor.STEPS.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.DISTANCE_STEPS.id, isVisible = true, isRecording = true)
            ),
            baseType = "Treadmill"
        )
        assertEquals(
            RequiredWorkoutHardware(
                heartRate = false,
                stepCounter = true,
                pressure = false,
                gps = false,
                gpsOnlyForAltitudeCalibration = false
            ),
            WorkoutHardwarePlanner.resolve(stepsOnlyIndoor)
        )

        val altitudeBaroOnly = WorkoutDefinition(
            id = 3L,
            name = "Schody",
            iconName = "Stairs",
            sensors = listOf(
                SensorConfig(WorkoutSensor.ALTITUDE.id, isVisible = true, isRecording = true)
            ),
            baseType = "Stairs"
        )
        assertEquals(
            RequiredWorkoutHardware(
                heartRate = false,
                stepCounter = false,
                pressure = true,
                gps = true,
                gpsOnlyForAltitudeCalibration = true
            ),
            WorkoutHardwarePlanner.resolve(altitudeBaroOnly)
        )

        val gpsRun = WorkoutDefinition(
            id = 4L,
            name = "Bieg",
            iconName = "DirectionsRun",
            sensors = listOf(
                SensorConfig(WorkoutSensor.MAP.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.DISTANCE_GPS.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.ALTITUDE.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true)
            ),
            baseType = "Running"
        )
        assertEquals(
            RequiredWorkoutHardware(
                heartRate = true,
                stepCounter = false,
                pressure = true,
                gps = true,
                gpsOnlyForAltitudeCalibration = false
            ),
            WorkoutHardwarePlanner.resolve(gpsRun)
        )

        val fallback = WorkoutHardwarePlanner.resolve(null)
        assertTrue(fallback.heartRate)
        assertTrue(fallback.stepCounter)
        assertTrue(fallback.pressure)
        assertTrue(fallback.gps)
        assertFalse(fallback.gpsOnlyForAltitudeCalibration)
    }

    @Test
    fun `GPS pause toggle switches between low-power keep-warm 15s and high-accuracy 3s`() {
        assertEquals(
            WatchGpsMode.PAUSED_KEEP_WARM,
            WorkoutService.resolveGpsModeOnPauseToggle(wasActive = true, nowPaused = true)
        )
        assertEquals(
            WatchGpsMode.ACTIVE_HIGH_ACCURACY,
            WorkoutService.resolveGpsModeOnPauseToggle(wasActive = false, nowPaused = false)
        )
        assertEquals(
            WatchGpsMode.OFF,
            WorkoutService.resolveGpsModeOnPauseToggle(wasActive = false, nowPaused = true)
        )

        val pausedRequest = WorkoutService.buildLocationRequest(WatchGpsMode.PAUSED_KEEP_WARM)!!
        assertEquals(Priority.PRIORITY_BALANCED_POWER_ACCURACY, pausedRequest.priority)
        assertEquals(WorkoutService.GPS_PAUSE_KEEP_WARM_INTERVAL_MS, pausedRequest.intervalMillis)

        val activeRequest = WorkoutService.buildLocationRequest(WatchGpsMode.ACTIVE_HIGH_ACCURACY)!!
        assertEquals(Priority.PRIORITY_HIGH_ACCURACY, activeRequest.priority)
        assertEquals(WorkoutService.GPS_ACTIVE_INTERVAL_MS, activeRequest.intervalMillis)

        assertNull(WorkoutService.buildLocationRequest(WatchGpsMode.OFF))
    }

    @Test
    fun `LiveSubscriptionRegistry queues backfill once, renews TTL, expires after 60s and unsubscribes`() {
        val registry = LiveSubscriptionRegistry()
        val t0 = 1_000_000L

        registry.subscribe("phone-1", nowMillis = t0, requestBackfill = false)
        assertEquals(listOf("phone-1"), registry.activeSubscribers(t0))
        // First subscription always queues one-shot backfill
        assertEquals(listOf("phone-1"), registry.drainPendingBackfill(t0))
        assertTrue(registry.drainPendingBackfill(t0).isEmpty())

        // Renewal without requestBackfill extends TTL without re-queuing backfill
        registry.subscribe("phone-1", nowMillis = t0 + 25_000L, requestBackfill = false)
        assertTrue(registry.drainPendingBackfill(t0 + 25_000L).isEmpty())
        assertEquals(listOf("phone-1"), registry.activeSubscribers(t0 + 84_999L))

        // Expires at TTL boundary
        assertTrue(registry.activeSubscribers(t0 + 85_000L).isEmpty())

        // Explicit unsubscribe drops node immediately
        registry.subscribe("phone-2", nowMillis = t0 + 90_000L, requestBackfill = true)
        registry.unsubscribe("phone-2")
        assertTrue(registry.activeSubscribers(t0 + 90_000L).isEmpty())
        assertTrue(registry.drainPendingBackfill(t0 + 90_000L).isEmpty())
    }

    @Test
    fun `LiveMetricsCodec buildBackfillPoints skips null GPS and decimates preserving first and last`() {
        val points = (0 until 4_000).map { idx ->
            val hasGps = idx % 2 == 0 || idx == 3_999
            WorkoutPointEntity(
                workoutId = 1L,
                time = String.format(java.util.Locale.US, "%02d:%02d:%02d", idx / 3600, (idx % 3600) / 60, idx % 60),
                latitude = if (hasGps) 52.0 + idx * 0.0001 else null,
                longitude = if (hasGps) 21.0 + idx * 0.0001 else null,
                bpm = null,
                steps = null,
                stepsMin = null,
                distanceSteps = null,
                distanceGps = null,
                speedGps = null,
                speedSteps = null,
                altitude = null,
                totalAscent = null,
                totalDescent = null,
                calorieMin = null,
                calorieSum = null
            )
        }

        val backfill = LiveMetricsCodec.buildBackfillPoints(points, maxPoints = LiveMetricsCodec.MAX_BACKFILL_POINTS)
        assertEquals(LiveMetricsCodec.MAX_BACKFILL_POINTS, backfill.size)
        assertEquals(52.0, backfill.first()[0], 1e-6)
        assertEquals(0.0, backfill.first()[2], 1e-6)
        assertEquals(52.0 + 3_999 * 0.0001, backfill.last()[0], 1e-6)
        assertEquals(3_999.0, backfill.last()[2], 1e-6)
    }

    @Test
    fun `WearSyncService resolveRemoteControlAction maps commands only when session is active`() {
        assertEquals(
            WorkoutService.ACTION_PAUSE_RESUME,
            WearSyncService.resolveRemoteControlAction(LiveMetricsCodec.PATH_PAUSE_RESUME_ACTIVITY, isSessionActive = true)
        )
        assertEquals(
            WorkoutService.ACTION_STOP,
            WearSyncService.resolveRemoteControlAction(LiveMetricsCodec.PATH_STOP_ACTIVITY, isSessionActive = true)
        )
        assertNull(
            WearSyncService.resolveRemoteControlAction(LiveMetricsCodec.PATH_PAUSE_RESUME_ACTIVITY, isSessionActive = false)
        )
        assertNull(
            WearSyncService.resolveRemoteControlAction(LiveMetricsCodec.PATH_STOP_ACTIVITY, isSessionActive = false)
        )
        assertNull(
            WearSyncService.resolveRemoteControlAction("/unknown", isSessionActive = true)
        )
    }

    @Test
    fun `WearSyncService resolveRemoteControlAction handles explicit PAUSE, RESUME, legacy toggle and invalid payload`() {
        assertEquals(
            WorkoutService.ACTION_PAUSE,
            WearSyncService.resolveRemoteControlAction(
                path = LiveMetricsCodec.PATH_PAUSE_RESUME_ACTIVITY,
                isSessionActive = true,
                payload = LiveMetricsCodec.CMD_PAUSE.toByteArray(Charsets.UTF_8)
            )
        )
        assertEquals(
            WorkoutService.ACTION_RESUME,
            WearSyncService.resolveRemoteControlAction(
                path = LiveMetricsCodec.PATH_PAUSE_RESUME_ACTIVITY,
                isSessionActive = true,
                payload = "  resume ".toByteArray(Charsets.UTF_8)
            )
        )
        assertEquals(
            WorkoutService.ACTION_PAUSE_RESUME,
            WearSyncService.resolveRemoteControlAction(
                path = LiveMetricsCodec.PATH_PAUSE_RESUME_ACTIVITY,
                isSessionActive = true,
                payload = ByteArray(0)
            )
        )
        assertNull(
            WearSyncService.resolveRemoteControlAction(
                path = LiveMetricsCodec.PATH_PAUSE_RESUME_ACTIVITY,
                isSessionActive = true,
                payload = "INVALID".toByteArray(Charsets.UTF_8)
            )
        )
        assertNull(
            WearSyncService.resolveRemoteControlAction(
                path = LiveMetricsCodec.PATH_PAUSE_RESUME_ACTIVITY,
                isSessionActive = false,
                payload = LiveMetricsCodec.CMD_PAUSE.toByteArray(Charsets.UTF_8)
            )
        )
        assertEquals(
            WorkoutService.ACTION_STOP,
            WearSyncService.resolveRemoteControlAction(
                path = LiveMetricsCodec.PATH_STOP_ACTIVITY,
                isSessionActive = true,
                payload = null
            )
        )
    }

    @Test
    fun `buildWorkoutSummary uses finishedAvgBpm and formats recorded metrics from finished WorkoutData`() {
        val lastPoint = WorkoutPointEntity(
            workoutId = 42L,
            time = "00:01:02",
            latitude = null,
            longitude = null,
            bpm = 68,
            steps = 120,
            stepsMin = 115.0,
            distanceSteps = 95,
            distanceGps = null,
            speedGps = null,
            speedSteps = 5.4,
            altitude = null,
            totalAscent = null,
            totalDescent = null,
            calorieMin = 3.4,
            calorieSum = 4.0
        )
        val finishedData = WorkoutData(
            status = WorkoutStatus.IDLE,
            totalSeconds = 62L,
            formattedTime = "01:02",
            lastPoint = lastPoint,
            maxBpm = 142,
            avgSpeedSteps = 5.2,
            maxSpeedSteps = 6.1,
            sessionId = 42L,
            isFinished = true,
            finishedAvgBpm = 128
        )
        val sensors = listOf(
            SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.STEPS.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.DISTANCE_STEPS.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.SPEED_STEPS.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.CALORIES_SUM.id, isVisible = true, isRecording = true)
        )

        val summary = buildWorkoutSummary(
            data = finishedData,
            definitionSensors = sensors,
            avgBpm = finishedData.finishedAvgBpm,
            texts = TextsWearPL
        )

        assertTrue(summary.contains(TextsWearPL.SUMMARY_DURATION to "01:02"))
        assertTrue(summary.contains(TextsWearPL.SUMMARY_AVG_HR to "128 BPM"))
        assertTrue(summary.contains(TextsWearPL.SUMMARY_MAX_HR to "142 BPM"))
        assertTrue(summary.contains(TextsWearPL.SUMMARY_STEPS to "120"))
        assertTrue(summary.contains(TextsWearPL.SUMMARY_DISTANCE_STEPS to "95 m"))
        assertTrue(summary.contains(TextsWearPL.SUMMARY_CALORIES to "4 kcal"))
        assertFalse(summary.any { it.first == TextsWearPL.SUMMARY_DISTANCE })
    }

    @Test
    fun `indoor WorkoutDefinition with altitude disables calibration GPS, skips location permission, and formats -0_1m without minus sign`() {
        val indoorBoulder = WorkoutDefinition(
            id = 6L,
            name = "Wspinaczka",
            iconName = "Terrain",
            sensors = listOf(
                SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.ALTITUDE.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.TOTAL_ASCENT.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.TOTAL_DESCENT.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.MAP.id, isVisible = false, isRecording = false)
            ),
            baseType = "Bouldering",
            isIndoor = true
        )
        val hw = WorkoutHardwarePlanner.resolve(indoorBoulder)
        assertTrue(hw.heartRate)
        assertTrue(hw.pressure)
        assertFalse("Indoor altitude-only sport must not start GPS", hw.gps)
        assertFalse(hw.gpsOnlyForAltitudeCalibration)

        val perms = com.example.sportapp.presentation.permissions.WorkoutPermissionManager.requiredPermissions(indoorBoulder)
        assertFalse("Indoor altitude-only sport must not require ACCESS_FINE_LOCATION", perms.contains(android.Manifest.permission.ACCESS_FINE_LOCATION))

        // Gdy użytkownik świadomie włączy mapę w sporcie halowym -> GPS aktywny dla mapy, ale nie jako calibration-only
        val indoorWithMap = indoorBoulder.copy(
            sensors = indoorBoulder.sensors.map {
                if (it.sensorId == WorkoutSensor.MAP.id) it.copy(isRecording = true) else it
            }
        )
        val hwMap = WorkoutHardwarePlanner.resolve(indoorWithMap)
        assertTrue(hwMap.gps)
        assertFalse(hwMap.gpsOnlyForAltitudeCalibration)

        // Brak kosmetycznego "-0 m" w LiveMetricsCodec dla małych ujemnych odchyleń wokół 0.0 m
        val nearZeroPoint = WorkoutPointEntity(
            workoutId = 1L,
            time = "00:00:05",
            latitude = null,
            longitude = null,
            bpm = 110,
            steps = null,
            stepsMin = null,
            distanceSteps = null,
            distanceGps = null,
            speedGps = null,
            speedSteps = null,
            altitude = -0.1,
            totalAscent = 0.0,
            totalDescent = 0.0,
            calorieMin = 4.0,
            calorieSum = 1.0
        )
        val metrics = LiveMetricsCodec.buildMetricsMap(nearZeroPoint)
        assertEquals("0 m", metrics[WorkoutSensor.ALTITUDE.id])
    }
}
