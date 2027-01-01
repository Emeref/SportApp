package com.example.sportapp.presentation.phoneworkout

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.example.sportapp.config.AppFeatureFlags
import com.example.sportapp.config.StaticFeatureFlagProvider
import com.example.sportapp.data.ElevationMigrationManager
import com.example.sportapp.data.ElevationSource
import com.example.sportapp.data.FakeWorkoutRepository
import com.example.sportapp.data.GpxImporter
import com.example.sportapp.data.LapManager
import com.example.sportapp.data.MobileWorkoutSummarySyncManager
import com.example.sportapp.data.SyncStatusManager
import com.example.sportapp.data.WearNodeResolver
import com.example.sportapp.data.db.AppDatabase
import com.example.sportapp.data.db.LiveLocationDao
import com.example.sportapp.data.db.LiveMetricSampleDao
import com.example.sportapp.data.db.LiveMetricSampleEntity
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.data.model.BaseType
import com.example.sportapp.data.model.SensorConfig
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.presentation.home.HomeViewModel
import com.example.sportapp.presentation.livetracking.LiveChartCatalog
import com.example.sportapp.presentation.livetracking.LiveTrackingTab
import com.example.sportapp.presentation.livetracking.LiveTrackingViewModel
import com.example.sportapp.presentation.settings.HealthData
import com.example.sportapp.presentation.settings.MobileSettingsManager
import com.example.sportapp.presentation.settings.MobileSettingsState
import com.example.sportapp.presentation.stats.ActivityDetailSettings
import com.example.sportapp.presentation.stats.ActivityDetailSettingsManager
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import com.google.gson.Gson
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PhoneWorkoutTest {

    private lateinit var db: AppDatabase
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun runningDefinition(): WorkoutDefinition = WorkoutDefinition(
        id = 10L,
        name = "Running",
        iconName = "DirectionsRun",
        sensors = listOf(
            SensorConfig(WorkoutSensor.MAP.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.DISTANCE_GPS.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.SPEED_GPS.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.ALTITUDE.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.TOTAL_ASCENT.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.TOTAL_DESCENT.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.STEPS.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.STEPS_PER_MINUTE.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.PRESSURE.id, isVisible = false, isRecording = true),
            SensorConfig(WorkoutSensor.CALORIES_PER_MINUTE.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.CALORIES_SUM.id, isVisible = true, isRecording = true)
        ),
        baseType = BaseType.RUNNING,
        autoLapDistance = 1000.0
    )

    private fun indoorGymDefinition(): WorkoutDefinition = WorkoutDefinition(
        id = 20L,
        name = "Siłownia",
        iconName = "FitnessCenter",
        sensors = listOf(
            SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.CALORIES_PER_MINUTE.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.CALORIES_SUM.id, isVisible = true, isRecording = true)
        ),
        baseType = BaseType.STRENGTH_TRAINING
    )

    @Test
    fun `PhoneSensorCapabilityResolver decision table selects sensors and permission warnings accurately`() {
        val runDef = runningDefinition()
        val gymDef = indoorGymDefinition()

        // 1. Full hardware + all permissions -> everything active, zero warnings
        val fullCaps = PhoneSensorCapabilities(
            hasGpsHardware = true,
            hasLocationPermission = true,
            hasBarometer = true,
            hasStepCounter = true,
            hasActivityRecognitionPermission = true
        )
        val fullPlan = PhoneSensorCapabilityResolver.resolveHardwarePlan(runDef, fullCaps)
        assertTrue(fullPlan.useGpsTrack)
        assertTrue(fullPlan.useBarometer)
        assertTrue(fullPlan.useGpsForAltitude)
        assertTrue(fullPlan.useStepCounter)
        assertFalse(fullPlan.needsLocationPermissionWarning)
        assertFalse(fullPlan.needsActivityPermissionWarning)

        // 2. No barometer -> GPS fallback for altitude
        val noBaroCaps = fullCaps.copy(hasBarometer = false)
        val noBaroPlan = PhoneSensorCapabilityResolver.resolveHardwarePlan(runDef, noBaroCaps)
        assertFalse(noBaroPlan.useBarometer)
        assertTrue(noBaroPlan.useGpsForAltitude)
        assertTrue(noBaroPlan.useGpsTrack)

        // 3. Location + Activity permissions denied -> disables GPS & steps, raises both warnings
        val deniedCaps = fullCaps.copy(
            hasLocationPermission = false,
            hasActivityRecognitionPermission = false
        )
        val deniedPlan = PhoneSensorCapabilityResolver.resolveHardwarePlan(runDef, deniedCaps)
        assertFalse(deniedPlan.useGpsTrack)
        assertFalse(deniedPlan.useGpsForAltitude)
        assertFalse(deniedPlan.useStepCounter)
        assertTrue(deniedPlan.useBarometer) // Barometer needs no runtime permission
        assertTrue(deniedPlan.needsLocationPermissionWarning)
        assertTrue(deniedPlan.needsActivityPermissionWarning)

        // 4. Indoor gym -> no GPS/baro/steps needed and zero permission warnings even when permissions denied
        val gymPlan = PhoneSensorCapabilityResolver.resolveHardwarePlan(gymDef, deniedCaps)
        assertFalse(gymPlan.needsGps)
        assertFalse(gymPlan.useBarometer)
        assertFalse(gymPlan.useStepCounter)
        assertFalse(gymPlan.needsLocationPermissionWarning)
        assertFalse(gymPlan.needsActivityPermissionWarning)
    }

    @Test
    fun `PhoneWorkoutService resolveForegroundServiceType prevents SecurityException across API 35 permission matrix`() {
        val loc = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        val health = ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH

        // API 35 (targetSdk=35)
        assertEquals(
            loc or health,
            PhoneWorkoutService.resolveForegroundServiceType(
                hasLocationPermission = true,
                hasActivityRecognitionPermission = true,
                needsGps = true,
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM
            )
        )
        assertEquals(
            loc,
            PhoneWorkoutService.resolveForegroundServiceType(
                hasLocationPermission = true,
                hasActivityRecognitionPermission = false,
                needsGps = true,
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM
            )
        )
        assertEquals(
            health,
            PhoneWorkoutService.resolveForegroundServiceType(
                hasLocationPermission = false,
                hasActivityRecognitionPermission = true,
                needsGps = true,
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM
            )
        )
        assertEquals(
            health,
            PhoneWorkoutService.resolveForegroundServiceType(
                hasLocationPermission = false,
                hasActivityRecognitionPermission = true,
                needsGps = false,
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM
            )
        )
        // Indoor sport with only location permission -> falls back to LOCATION for background survival
        assertEquals(
            loc,
            PhoneWorkoutService.resolveForegroundServiceType(
                hasLocationPermission = true,
                hasActivityRecognitionPermission = false,
                needsGps = false,
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM
            )
        )
        // Both permissions denied -> 0 (never passes unpermitted FGS type)
        assertEquals(
            0,
            PhoneWorkoutService.resolveForegroundServiceType(
                hasLocationPermission = false,
                hasActivityRecognitionPermission = false,
                needsGps = false,
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM
            )
        )

        // API 33 (pre-UPSIDE_DOWN_CAKE)
        assertEquals(
            loc,
            PhoneWorkoutService.resolveForegroundServiceType(
                hasLocationPermission = true,
                hasActivityRecognitionPermission = true,
                needsGps = true,
                sdkInt = Build.VERSION_CODES.TIRAMISU
            )
        )
        assertEquals(
            0,
            PhoneWorkoutService.resolveForegroundServiceType(
                hasLocationPermission = false,
                hasActivityRecognitionPermission = true,
                needsGps = false,
                sdkInt = Build.VERSION_CODES.TIRAMISU
            )
        )
    }

    @Test
    fun `PhoneCalorieEstimator adjusts locomotive MET for speed and stationary idle and clamps invalid weight`() {
        val idleRunning = PhoneCalorieEstimator.estimateCaloriesPerMinute(
            baseType = BaseType.RUNNING,
            weightKg = 70.0,
            speedKmh = 0.0,
            stepsPerMin = 0.0
        )
        val fastRunning = PhoneCalorieEstimator.estimateCaloriesPerMinute(
            baseType = BaseType.RUNNING,
            weightKg = 70.0,
            speedKmh = 12.5,
            stepsPerMin = 175.0
        )
        assertEquals((1.5 * 3.5 * 70.0) / 200.0, idleRunning, 0.001)
        assertEquals((12.8 * 3.5 * 70.0) / 200.0, fastRunning, 0.001)
        assertTrue(fastRunning > idleRunning * 5.0)

        // Indoor stationary sport keeps base MET even with zero speed telemetry
        val gymKcal = PhoneCalorieEstimator.estimateCaloriesPerMinute(
            baseType = BaseType.STRENGTH_TRAINING,
            weightKg = 80.0,
            speedKmh = 0.0,
            stepsPerMin = 0.0
        )
        assertEquals((5.0 * 3.5 * 80.0) / 200.0, gymKcal, 0.001)

        // Invalid / extreme weights clamp cleanly
        assertEquals(
            PhoneCalorieEstimator.calculateMetCaloriesPerMinute(6.0, 75.0),
            PhoneCalorieEstimator.calculateMetCaloriesPerMinute(6.0, Double.NaN),
            0.001
        )
        assertEquals(
            PhoneCalorieEstimator.calculateMetCaloriesPerMinute(6.0, 30.0),
            PhoneCalorieEstimator.calculateMetCaloriesPerMinute(6.0, 5.0),
            0.001
        )
        assertEquals(
            PhoneCalorieEstimator.calculateMetCaloriesPerMinute(6.0, 250.0),
            PhoneCalorieEstimator.calculateMetCaloriesPerMinute(6.0, 600.0),
            0.001
        )

        // Base MET table check
        assertEquals(8.0, PhoneCalorieEstimator.resolveBaseMet(BaseType.CYCLING), 0.0001)
        assertEquals(10.0, PhoneCalorieEstimator.resolveBaseMet(BaseType.RUNNING), 0.0001)
    }

    @Test
    fun `PhoneWorkoutLogger buffers 1Hz points, suppresses bpm, handles pause elevation boundary, and builds final workout`() = runBlocking {
        val def = runningDefinition()
        val startTime = 1_704_000_000_000L
        val baseWorkout = WorkoutEntity(
            activityName = def.name,
            baseType = def.baseType,
            startTime = startTime,
            durationFormatted = "00:00:00",
            durationSeconds = 0L,
            autoLapDistance = def.autoLapDistance,
            isSynced = false,
            isFinished = false
        )
        val workoutId = db.workoutDao().insertWorkout(baseWorkout)
        val savedBase = baseWorkout.copy(id = workoutId)

        val logger = PhoneWorkoutLogger(
            workoutDao = db.workoutDao(),
            workoutId = workoutId,
            sessionStartTime = startTime,
            healthData = HealthData(weight = 75.0, stepLength = 80),
            sensorConfigs = def.sensors,
            baseType = def.baseType,
            elevationSource = ElevationSource.BAROMETER
        )

        var totalCal = 0.0
        var lastTick: PhoneWorkoutLogger.LoggedTick? = null
        // 12 seconds climbing +24m with GPS & steps
        for (sec in 1L..12L) {
            totalCal += 10.0 / 60.0
            lastTick = logger.logSecond(
                durationSeconds = sec,
                lat = 52.0 + sec * 0.0001,
                lon = 21.0,
                accuracy = 5f,
                steps = (sec * 3).toInt(),
                distanceGpsMeters = (sec * 3.0f),
                speedGpsKmh = 10.8f,
                altitudeMeters = 100.0 + sec * 2.0,
                pressureHpa = 1012.0 - sec * 0.2,
                calorieMin = 10.0,
                calorieSum = totalCal
            )
            // First second and every 3rd second emits a LiveMetricSampleEntity
            if (sec == 1L || sec % 3L == 0L) {
                assertNotNull("Expected live sample at sec=$sec", lastTick.liveSampleEntity)
                assertNull("Phone mode must not emit BPM", lastTick.liveSampleEntity!!.bpm)
            }
        }
        assertFalse("Live metrics map must not contain bpm", lastTick!!.liveMetricsMap.containsKey("bpm"))
        assertTrue(lastTick.liveMetricsMap.containsKey(WorkoutSensor.DISTANCE_GPS.id))
        assertTrue(lastTick.liveMetricsMap.containsKey(WorkoutSensor.ALTITUDE.id))

        val ascentBeforePause = logger.currentTotalAscent
        assertTrue("Expected positive ascent during climb, got $ascentBeforePause", ascentBeforePause > 5.0)

        // Simulate pause/resume at a completely different altitude (e.g. elevator during pause)
        logger.onPauseOrResumeBoundary()
        logger.logSecond(
            durationSeconds = 13L,
            lat = 52.005,
            lon = 21.0,
            accuracy = 5f,
            steps = 36,
            distanceGpsMeters = 36f,
            speedGpsKmh = 10.0f,
            altitudeMeters = 250.0,
            pressureHpa = 995.0,
            calorieMin = 10.0,
            calorieSum = totalCal
        )
        assertEquals(
            "Pause/resume boundary must not count altitude jump across pause",
            ascentBeforePause,
            logger.currentTotalAscent,
            0.01
        )

        logger.flushPoints()
        val persistedPoints = db.workoutDao().getPointsForWorkout(workoutId)
        assertEquals(13, persistedPoints.size)
        assertTrue(persistedPoints.all { it.bpm == null })

        val finalWorkout = logger.buildFinalWorkoutEntity(
            baseWorkout = savedBase,
            durationSeconds = 13L,
            totalDistanceGpsMeters = 36.0,
            totalSteps = 36,
            totalCalories = totalCal,
            allSavedPoints = persistedPoints
        )
        assertTrue(finalWorkout.isFinished)
        assertFalse(finalWorkout.isSynced)
        assertNull(finalWorkout.avgBpm)
        assertNull(finalWorkout.maxBpm)
        assertEquals(36.0, finalWorkout.distanceGps!!, 0.01)
        assertEquals(36, finalWorkout.steps)
        assertTrue((finalWorkout.totalAscent ?: 0.0) > 5.0)
        assertEquals("00:00:13", finalWorkout.durationFormatted)
    }

    @Test
    fun `PhoneWorkoutSessionController recovers orphaned phone session from Room + checkpoint and syncs summary`() = runBlocking {
        val startTime = 1_704_100_000_000L
        val workoutId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Running",
                baseType = BaseType.RUNNING,
                startTime = startTime,
                durationFormatted = "00:00:00",
                durationSeconds = 0L,
                autoLapDistance = 500.0,
                isFinished = false,
                isSynced = false
            )
        )
        val points = (1..20).map { sec ->
            WorkoutPointEntity(
                workoutId = workoutId,
                time = PhoneWorkoutLogger.formatElapsedTime(sec.toLong()),
                latitude = 52.0 + sec * 0.0002,
                longitude = 21.0,
                bpm = null,
                steps = sec * 3,
                stepsMin = 175.0,
                distanceSteps = sec * 2,
                distanceGps = sec * 30,
                speedGps = 10.8,
                speedSteps = 10.0,
                altitude = 100.0 + sec * 1.5,
                totalAscent = null,
                totalDescent = null,
                calorieMin = 10.5,
                calorieSum = sec * (10.5 / 60.0),
                pressure = 1010.0
            )
        }
        db.workoutDao().insertPoints(points)

        val fakeStore = mockk<PhoneActiveSessionStore>(relaxed = true) {
            coEvery { readSession() } returns PersistedPhoneSession(
                workoutId = workoutId,
                definitionId = 10L,
                activityName = "Running",
                baseType = BaseType.RUNNING,
                startTime = startTime,
                status = PhoneWorkoutStatus.ACTIVE.name,
                elapsedSeconds = 20L,
                lastCheckpointMillis = startTime + 20_000L,
                autoLapDistance = 500.0
            )
        }
        val summarySync = mockk<MobileWorkoutSummarySyncManager>(relaxed = true) {
            coEvery { enqueueAndSyncWorkoutSummary(any()) } returns true
        }
        val controller = PhoneWorkoutSessionController(
            context = context,
            workoutDao = db.workoutDao(),
            lapManager = LapManager(),
            activeSessionStore = fakeStore,
            summarySyncManager = summarySync,
            liveLocationDao = db.liveLocationDao(),
            liveMetricSampleDao = db.liveMetricSampleDao(),
            featureFlagProvider = StaticFeatureFlagProvider()
        )

        val recoveredId = controller.recoverOrphanedSessionIfNeeded()
        assertEquals(workoutId, recoveredId)

        val recovered = db.workoutDao().getWorkoutById(workoutId)!!
        assertTrue(recovered.isFinished)
        assertEquals(20L, recovered.durationSeconds)
        assertEquals("00:00:20", recovered.durationFormatted)
        assertEquals(600.0, recovered.distanceGps!!, 0.01)
        assertTrue((recovered.totalAscent ?: 0.0) > 10.0)
        assertTrue(db.workoutDao().getLapsForWorkout(workoutId).isNotEmpty())
        coVerify(exactly = 1) { fakeStore.clear() }
        coVerify(exactly = 1) { summarySync.enqueueAndSyncWorkoutSummary(match { it.id == workoutId && it.isFinished }) }
    }

    @Test
    fun `PhoneWorkoutSessionController deletes empty orphaned workout with zero points and zero elapsed time`() = runBlocking {
        val workoutId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Yoga",
                baseType = BaseType.YOGA,
                startTime = 1_704_200_000_000L,
                durationFormatted = "00:00:00",
                durationSeconds = 0L,
                isFinished = false,
                isSynced = false
            )
        )
        val fakeStore = mockk<PhoneActiveSessionStore>(relaxed = true) {
            coEvery { readSession() } returns PersistedPhoneSession(
                workoutId = workoutId,
                definitionId = 1L,
                activityName = "Yoga",
                baseType = BaseType.YOGA,
                startTime = 1_704_200_000_000L,
                status = PhoneWorkoutStatus.ACTIVE.name,
                elapsedSeconds = 0L,
                lastCheckpointMillis = 1_704_200_000_000L
            )
        }
        val summarySync = mockk<MobileWorkoutSummarySyncManager>(relaxed = true)
        val controller = PhoneWorkoutSessionController(
            context = context,
            workoutDao = db.workoutDao(),
            lapManager = LapManager(),
            activeSessionStore = fakeStore,
            summarySyncManager = summarySync,
            liveLocationDao = db.liveLocationDao(),
            liveMetricSampleDao = db.liveMetricSampleDao(),
            featureFlagProvider = StaticFeatureFlagProvider()
        )

        val recoveredId = controller.recoverOrphanedSessionIfNeeded()
        assertNull(recoveredId)
        assertNull(db.workoutDao().getWorkoutById(workoutId))
        coVerify(exactly = 1) { fakeStore.clear() }
        coVerify(exactly = 0) { summarySync.enqueueAndSyncWorkoutSummary(any()) }
    }

    @Test
    fun `PhoneWorkoutLogger window cadence drops to zero on stationary stop so calories fall to 1_5 MET`() = runBlocking {
        val def = runningDefinition()
        val workoutId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = def.name,
                baseType = def.baseType,
                startTime = 1_704_500_000_000L,
                durationFormatted = "00:00:00",
                durationSeconds = 0L,
                isFinished = false,
                isSynced = false
            )
        )
        val logger = PhoneWorkoutLogger(
            workoutDao = db.workoutDao(),
            workoutId = workoutId,
            sessionStartTime = 1_704_500_000_000L,
            healthData = HealthData(weight = 70.0, stepLength = 80),
            sensorConfigs = def.sensors,
            baseType = def.baseType,
            elevationSource = ElevationSource.NONE
        )

        // 1. Run for 30s at 3 steps/sec (180 spm) without altitude -> totalAscent/totalDescent must stay null!
        for (sec in 1L..30L) {
            val tick = logger.logSecond(
                durationSeconds = sec,
                steps = (sec * 3).toInt(),
                speedGpsKmh = 10.5f,
                altitudeMeters = null
            )
            assertNull("totalAscent must be null before any altitude fix", tick.point.totalAscent)
            assertNull("totalDescent must be null before any altitude fix", tick.point.totalDescent)
        }

        val runningCadence = logger.peekWindowCadence(31L, 93)!!
        assertTrue("Expected running cadence >= 150 spm, got $runningCadence", runningCadence >= 150.0)

        // 2. Stand completely still for 25s (steps frozen at 90, GPS speed = 0)
        for (sec in 31L..55L) {
            logger.logSecond(
                durationSeconds = sec,
                steps = 90,
                speedGpsKmh = 0f,
                altitudeMeters = null
            )
        }
        val stoppedCadence = logger.peekWindowCadence(56L, 90)!!
        assertEquals("After >20s stationary stop, window cadence must drop to 0.0", 0.0, stoppedCadence, 0.001)

        val stoppedKcalMin = PhoneCalorieEstimator.estimateCaloriesPerMinute(
            baseType = BaseType.RUNNING,
            weightKg = 70.0,
            speedKmh = 0.0,
            stepsPerMin = stoppedCadence
        )
        assertEquals(
            "Stationary running must drop to 1.5 MET idle calories",
            (1.5 * 3.5 * 70.0) / 200.0,
            stoppedKcalMin,
            0.001
        )
    }

    @Test
    fun `MobileWorkoutSummarySyncManager syncPendingMobileWorkouts ignores unqueued GPX or historical unsynced workouts`() = runBlocking {
        // Historical / GPX workout with isSynced=false NOT in PhoneActiveSessionStore pending queue
        val gpxWorkoutId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Imported GPX",
                baseType = BaseType.CYCLING,
                startTime = 1_704_600_000_000L,
                durationFormatted = "01:00:00",
                durationSeconds = 3600L,
                distanceGps = 25000.0,
                isFinished = true,
                isSynced = false
            )
        )
        // Phone-recorded workout queued in PhoneActiveSessionStore
        val phoneWorkoutId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Running",
                baseType = BaseType.RUNNING,
                startTime = 1_704_610_000_000L,
                durationFormatted = "00:20:00",
                durationSeconds = 1200L,
                distanceGps = 3500.0,
                isFinished = true,
                isSynced = false
            )
        )

        val fakeStore = mockk<PhoneActiveSessionStore>(relaxed = true) {
            coEvery { getPendingSummaryWorkoutIds() } returns setOf(phoneWorkoutId)
        }
        mockkStatic(Wearable::class)
        try {
            val mockDataClient = mockk<DataClient>(relaxed = true) {
                every { putDataItem(any()) } returns Tasks.forResult(mockk(relaxed = true))
            }
            every { Wearable.getDataClient(any<Context>()) } returns mockDataClient

            val manager = MobileWorkoutSummarySyncManager(
                context = context,
                workoutDao = db.workoutDao(),
                activeSessionStore = fakeStore
            )
            val synced = manager.syncPendingMobileWorkouts()
            assertEquals(1, synced)
            // Phone workout marked synced and dequeued; GPX workout untouched!
            assertTrue(db.workoutDao().getWorkoutById(phoneWorkoutId)!!.isSynced)
            assertFalse(db.workoutDao().getWorkoutById(gpxWorkoutId)!!.isSynced)
            coVerify(exactly = 1) { fakeStore.removePendingSummaryWorkoutId(phoneWorkoutId) }
            verify(exactly = 1) { mockDataClient.putDataItem(any()) }
        } finally {
            unmockkStatic(Wearable::class)
        }
    }

    @Test
    fun `LiveChartCatalog excludes HR chart in phone-only mode and promotes calories_min for indoor gym`() {
        val runResolution = LiveChartCatalog.resolveVisibleCharts(
            definition = runningDefinition(),
            detailChartSettings = emptyList(),
            showAll = true,
            excludeSensorIds = setOf(WorkoutSensor.HEART_RATE.id)
        )
        assertFalse(runResolution.visibleSpecs.any { it.id == LiveChartCatalog.CHART_ID_BPM })
        assertTrue(runResolution.visibleSpecs.any { it.id == LiveChartCatalog.CHART_ID_SPEED_GPS })
        assertTrue(runResolution.visibleSpecs.any { it.id == LiveChartCatalog.CHART_ID_ALTITUDE })

        // Indoor gym has HR + calories_min + calories_sum -> excluding HR promotes calories_min to core!
        val gymResolution = LiveChartCatalog.resolveVisibleCharts(
            definition = indoorGymDefinition(),
            detailChartSettings = emptyList(),
            showAll = false,
            excludeSensorIds = setOf(WorkoutSensor.HEART_RATE.id)
        )
        assertFalse(gymResolution.visibleSpecs.any { it.id == LiveChartCatalog.CHART_ID_BPM })
        assertTrue(gymResolution.visibleSpecs.any { it.id == LiveChartCatalog.CHART_ID_CALORIES_MIN })
    }

    @Test
    fun `HomeViewModel starts phone workout, prevents concurrent sessions, and triggers pending summary sync`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        mockkStatic(Wearable::class)
        mockkObject(WearNodeResolver)
        try {
            val mockDataClient = mockk<DataClient>(relaxed = true) {
                every { dataItems } returns Tasks.forException(IllegalStateException("no gms"))
                every { addListener(any()) } returns Tasks.forResult(null)
                every { removeListener(any()) } returns Tasks.forResult(true)
            }
            val mockMessageClient = mockk<MessageClient>(relaxed = true) {
                every { addListener(any()) } returns Tasks.forResult(null)
                every { removeListener(any()) } returns Tasks.forResult(true)
            }
            every { Wearable.getDataClient(any<Context>()) } returns mockDataClient
            every { Wearable.getMessageClient(any<Context>()) } returns mockMessageClient
            coEvery { WearNodeResolver.resolveReachableWatchNodes(any()) } returns emptyList()

            val phoneStateFlow = MutableStateFlow(PhoneWorkoutUiState())
            val controller = mockk<PhoneWorkoutSessionController>(relaxed = true) {
                every { state } returns phoneStateFlow
                every { isSessionActive } answers { phoneStateFlow.value.isActiveOrPaused }
                every { startWorkout(any()) } returns true
                coEvery { recoverOrphanedSessionIfNeeded() } returns null
            }
            val summarySync = mockk<MobileWorkoutSummarySyncManager>(relaxed = true) {
                coEvery { syncPendingMobileWorkouts() } returns 1
            }
            val settingsManager = mockk<MobileSettingsManager>(relaxed = true) {
                every { settingsFlow } returns flowOf(MobileSettingsState())
                every { elevationMigrationFailedReportFlow } returns flowOf(emptyList())
            }

            val vmStore = androidx.lifecycle.ViewModelStore()
            val viewModel = androidx.lifecycle.ViewModelProvider(
                vmStore,
                object : androidx.lifecycle.ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                        return HomeViewModel(
                            context = context,
                            repository = FakeWorkoutRepository(),
                            syncStatusManager = mockk<SyncStatusManager>(relaxed = true) {
                                every { isSyncing } returns MutableStateFlow(false)
                            },
                            liveLocationDao = mockk<LiveLocationDao>(relaxed = true),
                            settingsManager = settingsManager,
                            elevationMigrationManager = mockk<ElevationMigrationManager>(relaxed = true),
                            featureFlagProvider = StaticFeatureFlagProvider(AppFeatureFlags(isLiveTrackingEnabled = true, isPhoneWorkoutEnabled = true)),
                            phoneWorkoutSessionController = controller,
                            mobileWorkoutSummarySyncManager = summarySync
                        ) as T
                    }
                }
            )[HomeViewModel::class.java]

            try {
                val def = runningDefinition()
                viewModel.navigationEvent.test {
                    viewModel.startActivityOnPhone(def)
                    runCurrent()
                    assertEquals("live_tracking", awaitItem())
                    verify(exactly = 1) { controller.startWorkout(def) }
                    cancelAndIgnoreRemainingEvents()
                }

                // Active phone session must block starting another workout on watch
                phoneStateFlow.value = PhoneWorkoutUiState(status = PhoneWorkoutStatus.ACTIVE, definition = def)
                viewModel.errorEvent.test {
                    viewModel.startActivityOnWatch(def)
                    runCurrent()
                    assertEquals(HomeViewModel.ERROR_WORKOUT_ALREADY_ACTIVE, awaitItem())
                    cancelAndIgnoreRemainingEvents()
                }

                // Manual sync pushes pending phone-recorded workout summaries to watch
                viewModel.triggerSync()
                runCurrent()
                coVerify(exactly = 1) { summarySync.syncPendingMobileWorkouts() }
            } finally {
                vmStore.clear()
            }
        } finally {
            unmockkObject(WearNodeResolver)
            unmockkStatic(Wearable::class)
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `LiveTrackingViewModel in PHONE mode routes pause and stop locally without watch messages and hides HR chart`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        mockkStatic(Wearable::class)
        mockkObject(WearNodeResolver)
        try {
            val mockDataClient = mockk<DataClient>(relaxed = true) {
                every { dataItems } returns Tasks.forException(IllegalStateException("no gms"))
                every { addListener(any()) } returns Tasks.forResult(null)
                every { removeListener(any()) } returns Tasks.forResult(true)
            }
            val mockMessageClient = mockk<MessageClient>(relaxed = true) {
                every { addListener(any()) } returns Tasks.forResult(null)
                every { removeListener(any()) } returns Tasks.forResult(true)
            }
            every { Wearable.getDataClient(any<Context>()) } returns mockDataClient
            every { Wearable.getMessageClient(any<Context>()) } returns mockMessageClient
            coEvery { WearNodeResolver.resolveReachableWatchNodes(any()) } returns emptyList()

            val def = runningDefinition()
            val startTime = 1_704_300_000_000L
            val phoneStateFlow = MutableStateFlow(
                PhoneWorkoutUiState(
                    status = PhoneWorkoutStatus.ACTIVE,
                    workoutId = 42L,
                    definition = def,
                    sessionStartTime = startTime,
                    durationSeconds = 12L,
                    liveMetrics = mapOf(
                        WorkoutSensor.SPEED_GPS.id to "11.2 km/h",
                        WorkoutSensor.DISTANCE_GPS.id to "35 m"
                    )
                )
            )
            val completedIdFlow = MutableStateFlow<Long?>(null)
            val controller = mockk<PhoneWorkoutSessionController>(relaxed = true) {
                every { state } returns phoneStateFlow
                every { completedWorkoutId } returns completedIdFlow
                every { isSessionActive } returns true
            }
            val sampleDao = mockk<LiveMetricSampleDao>(relaxed = true) {
                every { observeSessionSamples(startTime) } returns flowOf(
                    listOf(
                        LiveMetricSampleEntity(startTime, 0, 1L, startTime + 1000L, speedGps = 10.5f, altitude = 110f),
                        LiveMetricSampleEntity(startTime, 1, 3L, startTime + 3000L, speedGps = 11.2f, altitude = 111f)
                    )
                )
            }
            val detailSettingsMgr = mockk<ActivityDetailSettingsManager>(relaxed = true) {
                every { getSettingsFlow(any()) } returns flowOf(
                    ActivityDetailSettings(
                        ActivityDetailSettingsManager.DEFAULT_CHARTS,
                        emptyList(),
                        ActivityDetailSettingsManager.DEFAULT_COLOR
                    )
                )
            }
            val vmStore = androidx.lifecycle.ViewModelStore()
            val vm = androidx.lifecycle.ViewModelProvider(
                vmStore,
                object : androidx.lifecycle.ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                        return LiveTrackingViewModel(
                            context = context,
                            liveLocationDao = mockk<LiveLocationDao>(relaxed = true) {
                                every { getAllPoints() } returns flowOf(emptyList())
                            },
                            repository = FakeWorkoutRepository(),
                            mobileSettingsManager = mockk<MobileSettingsManager>(relaxed = true) {
                                every { settingsFlow } returns flowOf(MobileSettingsState())
                            },
                            liveMetricSampleDao = sampleDao,
                            savedStateHandle = SavedStateHandle(),
                            activityDetailSettingsManager = detailSettingsMgr,
                            computationDispatcher = dispatcher,
                            ioDispatcher = dispatcher,
                            phoneWorkoutSessionController = controller
                        ) as T
                    }
                }
            )[LiveTrackingViewModel::class.java]

            try {
                vm.setScreenVisible(true)
                vm.setSelectedTab(LiveTrackingTab.CHARTS)
                runCurrent()

                assertEquals(LiveSessionSource.PHONE, vm.sessionSource.value)
                assertEquals("11.2 km/h", vm.sensorData.value[WorkoutSensor.SPEED_GPS.id])
                assertFalse(vm.liveChartsUiState.value.cards.any { it.spec.id == LiveChartCatalog.CHART_ID_BPM })
                assertTrue(vm.liveChartsUiState.value.cards.any { it.spec.id == LiveChartCatalog.CHART_ID_SPEED_GPS })

                // Pause -> routes to PhoneWorkoutSessionController, never MessageClient
                vm.togglePauseOnWatch()
                verify(exactly = 1) { controller.pauseWorkout() }

                // Resume when paused
                phoneStateFlow.value = phoneStateFlow.value.copy(status = PhoneWorkoutStatus.PAUSED)
                runCurrent()
                assertTrue(vm.isPaused.value)
                vm.togglePauseOnWatch()
                verify(exactly = 1) { controller.resumeWorkout() }

                // Stop -> routes to PhoneWorkoutSessionController
                vm.stopOnWatch()
                verify(exactly = 1) { controller.stopWorkout() }
                verify(exactly = 0) { mockMessageClient.sendMessage(any(), any(), any()) }
            } finally {
                vmStore.clear()
            }
        } finally {
            unmockkObject(WearNodeResolver)
            unmockkStatic(Wearable::class)
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `MobileWorkoutSummarySyncManager toDto sanitizes NaN and Infinity so Gson never crashes`() {
        val workout = WorkoutEntity(
            id = 5L,
            activityName = "Running",
            baseType = BaseType.RUNNING,
            startTime = 1_704_400_000_000L,
            durationFormatted = "00:15:00",
            durationSeconds = 900L,
            distanceGps = 2500.0,
            avgPace = Double.NaN,
            maxSpeed = Double.POSITIVE_INFINITY,
            totalCalories = 180.5,
            isFinished = true,
            isSynced = false
        )
        val dto = MobileWorkoutSummarySyncManager.toDto(workout)
        assertNull(dto.avgPace)
        assertNull(dto.maxSpeed)
        assertEquals(2500.0, dto.distanceGps!!, 0.001)
        val json = Gson().toJson(dto)
        assertTrue(json.contains("\"activityName\":\"Running\""))
    }

    @Test
    fun `indoor phone bouldering disables GPS altitude calibration, suppresses location warning, and normalizes near-zero negative altitude`() = runBlocking {
        val indoorBoulder = WorkoutDefinition(
            id = 30L,
            name = "Wspinaczka ",
            iconName = "Terrain",
            sensors = listOf(
                SensorConfig(WorkoutSensor.ALTITUDE.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.TOTAL_ASCENT.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.TOTAL_DESCENT.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.CALORIES_SUM.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.MAP.id, isVisible = false, isRecording = false)
            ),
            baseType = BaseType.BOULDERING,
            isIndoor = true
        )

        val capsFull = PhoneSensorCapabilities(
            hasGpsHardware = true,
            hasLocationPermission = true,
            hasBarometer = true,
            hasStepCounter = true,
            hasActivityRecognitionPermission = true
        )
        val planFull = PhoneSensorCapabilityResolver.resolveHardwarePlan(indoorBoulder, capsFull)
        assertTrue(planFull.useBarometer)
        assertFalse("Indoor sport with altitude must not start GPS for altitude", planFull.useGpsForAltitude)
        assertFalse(planFull.needsGps)
        assertFalse(planFull.needsLocationPermissionWarning)

        // Nawet przy odmowie lokalizacji i braku barometru sport halowy bez mapy nie ostrzega o GPS
        val capsNoPermNoBaro = capsFull.copy(hasLocationPermission = false, hasBarometer = false)
        val planNoBaro = PhoneSensorCapabilityResolver.resolveHardwarePlan(indoorBoulder, capsNoPermNoBaro)
        assertFalse(planNoBaro.useBarometer)
        assertFalse(planNoBaro.useGpsForAltitude)
        assertFalse(planNoBaro.needsLocationPermissionWarning)

        // PhoneWorkoutLogger w trybie halowym normalizuje -0.1 m -> "0 m" i zalicza 2.8m bouldery
        val workoutId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Wspinaczka ",
                baseType = BaseType.BOULDERING,
                startTime = 1_704_700_000_000L,
                durationFormatted = "00:00:00",
                durationSeconds = 0L,
                isIndoor = true,
                isFinished = false
            )
        )
        val logger = PhoneWorkoutLogger(
            workoutDao = db.workoutDao(),
            workoutId = workoutId,
            sessionStartTime = 1_704_700_000_000L,
            healthData = HealthData(weight = 75.0),
            sensorConfigs = indoorBoulder.sensors,
            baseType = BaseType.BOULDERING,
            elevationSource = ElevationSource.BAROMETER,
            isIndoor = true
        )
        val tick0 = logger.logSecond(durationSeconds = 1L, altitudeMeters = -0.1, calorieSum = 0.1)
        assertEquals("0 m", tick0.liveMetricsMap[WorkoutSensor.ALTITUDE.id])

        val alts = listOf(0.0, 0.0, 0.0, 0.7, 1.4, 2.1, 2.9, 2.9, 0.0, 0.0, 0.0, 0.0, 0.0)
        alts.forEachIndexed { idx, alt ->
            logger.logSecond(durationSeconds = (idx + 2).toLong(), altitudeMeters = alt, calorieSum = (idx + 2) * 0.1)
        }
        assertTrue("Expected indoor phone ascent >= 2.5m, got ${logger.currentTotalAscent}", logger.currentTotalAscent >= 2.5)
        assertTrue("Expected indoor phone descent >= 2.5m, got ${logger.currentTotalDescent}", logger.currentTotalDescent >= 2.5)
    }

    @Test
    fun `pressure-only outdoor definition keeps useBarometerForAltitude=false so altitude is never polluted`() {
        val pressureOnlyOutdoor = WorkoutDefinition(
            id = 31L,
            name = "Spacer z ciśnieniem",
            iconName = "DirectionsWalk",
            sensors = listOf(
                SensorConfig(WorkoutSensor.MAP.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.PRESSURE.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.ALTITUDE.id, isVisible = false, isRecording = false),
                SensorConfig(WorkoutSensor.TOTAL_ASCENT.id, isVisible = false, isRecording = false),
                SensorConfig(WorkoutSensor.TOTAL_DESCENT.id, isVisible = false, isRecording = false)
            ),
            baseType = BaseType.WALKING,
            isIndoor = false
        )
        val fullCaps = PhoneSensorCapabilities(
            hasGpsHardware = true,
            hasLocationPermission = true,
            hasBarometer = true,
            hasStepCounter = true,
            hasActivityRecognitionPermission = true
        )
        val plan = PhoneSensorCapabilityResolver.resolveHardwarePlan(pressureOnlyOutdoor, fullCaps)
        assertTrue("Barometer sensor still registers for PRESSURE", plan.useBarometer)
        assertFalse("Pressure-only workout must NOT feed AltitudeManager", plan.useBarometerForAltitude)
        assertFalse(plan.useGpsForAltitude)
        assertTrue(plan.useGpsTrack)
    }

    @Test
    fun `PhoneWorkoutSessionController crash recovery preserves isIndoor snapshot and recalculates 2_8m boulder`() = runBlocking {
        val startTime = 1_704_800_000_000L
        val orphanedId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Wspinaczka ",
                baseType = BaseType.BOULDERING,
                startTime = startTime,
                durationFormatted = "00:00:00",
                durationSeconds = 0L,
                isIndoor = true,
                isFinished = false,
                isSynced = false
            )
        )
        val alts = listOf(0.0, 0.0, 0.0, 0.0, 0.7, 1.4, 2.1, 2.8, 2.8, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        db.workoutDao().insertPoints(
            alts.mapIndexed { idx, alt ->
                WorkoutPointEntity(
                    workoutId = orphanedId,
                    time = String.format(java.util.Locale.US, "00:00:%02d", idx + 1),
                    latitude = null,
                    longitude = null,
                    bpm = null,
                    steps = null,
                    stepsMin = null,
                    distanceSteps = null,
                    distanceGps = null,
                    speedGps = null,
                    speedSteps = null,
                    altitude = alt,
                    totalAscent = 0.0,
                    totalDescent = 0.0,
                    calorieMin = 5.0,
                    calorieSum = (idx + 1) * 0.1,
                    pressure = null
                )
            }
        )

        val mockStore = mockk<PhoneActiveSessionStore>(relaxed = true)
        coEvery { mockStore.readSession() } returns PersistedPhoneSession(
            workoutId = orphanedId,
            definitionId = 6L,
            activityName = "Wspinaczka ",
            baseType = BaseType.BOULDERING,
            startTime = startTime,
            status = PhoneWorkoutStatus.ACTIVE.name,
            elapsedSeconds = 15L,
            lastCheckpointMillis = startTime + 15_000L,
            isIndoor = true
        )
        val mockSummarySync = mockk<MobileWorkoutSummarySyncManager>(relaxed = true)
        coEvery { mockSummarySync.enqueueAndSyncWorkoutSummary(any()) } returns true

        val controller = PhoneWorkoutSessionController(
            context = context,
            workoutDao = db.workoutDao(),
            liveLocationDao = db.liveLocationDao(),
            liveMetricSampleDao = db.liveMetricSampleDao(),
            lapManager = LapManager(),
            activeSessionStore = mockStore,
            summarySyncManager = mockSummarySync,
            featureFlagProvider = StaticFeatureFlagProvider(AppFeatureFlags(isPhoneWorkoutEnabled = true))
        )

        val recoveredId = controller.recoverOrphanedSessionIfNeeded()
        assertEquals(orphanedId, recoveredId)
        val finalized = db.workoutDao().getWorkoutById(orphanedId)!!
        assertTrue(finalized.isFinished)
        assertTrue(finalized.isIndoor)
        assertTrue("Expected recovered indoor phone ascent >= 2.4m, got ${finalized.totalAscent}", (finalized.totalAscent ?: 0.0) >= 2.4)
        assertTrue("Expected recovered indoor phone descent >= 2.4m, got ${finalized.totalDescent}", (finalized.totalDescent ?: 0.0) >= 2.4)
    }
}
