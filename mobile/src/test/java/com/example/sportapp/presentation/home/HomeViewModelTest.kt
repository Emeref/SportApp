package com.example.sportapp.presentation.home

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.example.sportapp.config.AppFeatureFlags
import com.example.sportapp.config.StaticFeatureFlagProvider
import com.example.sportapp.data.FakeWorkoutRepository
import com.example.sportapp.data.SyncStatusManager
import com.example.sportapp.data.db.LiveLocationDao
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.model.BaseType
import com.example.sportapp.data.model.SensorConfig
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.presentation.livetracking.LiveTrackingViewModel
import com.example.sportapp.presentation.settings.MobileSettingsManager
import com.example.sportapp.presentation.settings.MobileSettingsState
import com.example.sportapp.presentation.stats.OverallStatsViewModel
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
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
class HomeViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `HomeViewModel exposes both GPS and indoor non-GPS sport definitions in plus start menu`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val gpsRunning = WorkoutDefinition(
            id = 1L,
            name = "Running",
            iconName = "DirectionsRun",
            sensors = listOf(
                SensorConfig(WorkoutSensor.MAP.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.DISTANCE_GPS.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true)
            ),
            baseType = BaseType.RUNNING
        )
        val indoorGym = WorkoutDefinition(
            id = 2L,
            name = "Siłownia",
            iconName = "FitnessCenter",
            sensors = listOf(
                SensorConfig(WorkoutSensor.MAP.id, isVisible = false, isRecording = false),
                SensorConfig(WorkoutSensor.DISTANCE_GPS.id, isVisible = false, isRecording = false),
                SensorConfig(WorkoutSensor.SPEED_GPS.id, isVisible = false, isRecording = false),
                SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.CALORIES_SUM.id, isVisible = true, isRecording = true)
            ),
            baseType = BaseType.STRENGTH_TRAINING
        )
        val indoorYoga = WorkoutDefinition(
            id = 3L,
            name = "Joga",
            iconName = "SelfImprovement",
            sensors = listOf(
                SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true)
            ),
            baseType = BaseType.YOGA
        )

        val fakeRepo = FakeWorkoutRepository().apply {
            definitions.value = listOf(gpsRunning, indoorGym, indoorYoga)
        }
        val settingsManager = mockk<MobileSettingsManager>(relaxed = true) {
            every { settingsFlow } returns flowOf(MobileSettingsState())
        }
        val viewModel = HomeViewModel(
            context = context,
            repository = fakeRepo,
            syncStatusManager = mockk<SyncStatusManager>(relaxed = true),
            liveLocationDao = mockk<LiveLocationDao>(relaxed = true),
            settingsManager = settingsManager,
            featureFlagProvider = StaticFeatureFlagProvider(AppFeatureFlags(isLiveTrackingEnabled = false))
        )

        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.locationDefinitions.collect()
        }
        advanceUntilIdle()

        assertEquals(
            listOf("Running", "Siłownia", "Joga"),
            viewModel.locationDefinitions.value.map { it.name }
        )

        // Phone GPS foreground service is required only for GPS/MAP sports, not indoor sports
        assertTrue(LiveTrackingViewModel.definitionRequiresPhoneGps(gpsRunning))
        assertFalse(LiveTrackingViewModel.definitionRequiresPhoneGps(indoorGym))
        assertFalse(LiveTrackingViewModel.definitionRequiresPhoneGps(indoorYoga))
        collectJob.cancel()
    }

    @Test
    fun `3-value BVA on isFreshLiveWorkoutTimestamp rejects stale or zero timestamps older than 60s`() {
        val now = 1_702_000_000_000L
        assertFalse(HomeViewModel.isFreshLiveWorkoutTimestamp(0L, nowMillis = now))
        assertTrue(HomeViewModel.isFreshLiveWorkoutTimestamp(now - 59_999L, nowMillis = now))
        assertTrue(HomeViewModel.isFreshLiveWorkoutTimestamp(now - 60_000L, nowMillis = now))
        assertFalse(HomeViewModel.isFreshLiveWorkoutTimestamp(now - 60_001L, nowMillis = now))
    }

    @Test
    fun `OverallStatsViewModel resets default date filter range back to full history on null reset`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fakeRepo = FakeWorkoutRepository().apply {
            workouts.value = listOf(
                WorkoutEntity(
                    id = 1L,
                    activityName = "Running",
                    startTime = System.currentTimeMillis() - 90L * 86_400_000L, // 90 days ago
                    durationFormatted = "00:30:00",
                    durationSeconds = 1800L,
                    distanceGps = 5000.0
                ),
                WorkoutEntity(
                    id = 2L,
                    activityName = "Running",
                    startTime = System.currentTimeMillis() - 2L * 86_400_000L, // 2 days ago
                    durationFormatted = "00:30:00",
                    durationSeconds = 1800L,
                    distanceGps = 5000.0
                )
            )
        }
        val settingsManager = mockk<MobileSettingsManager>(relaxed = true) {
            every { settingsFlow } returns flowOf(MobileSettingsState())
        }
        val overallVm = OverallStatsViewModel(
            context = context,
            repository = fakeRepo,
            mobileSettingsManager = settingsManager
        )
        advanceUntilIdle()

        overallVm.stats.test {
            var currentStats = awaitItem()
            while (currentStats["count"] != 1) {
                currentStats = awaitItem()
            }

            // Default startup filter sets startDate to 1 month ago -> only 1 of the 2 workouts matches
            assertNotNull(overallVm.startDate.value)
            assertNotNull(overallVm.endDate.value)
            assertEquals(1, currentStats["count"])

            // Clicking Reset triggers onDateRangeSelected(null, null) -> clears both dates and shows all 2 workouts
            overallVm.onDateRangeSelected(null, null)
            advanceUntilIdle()

            while (currentStats["count"] != 2) {
                currentStats = awaitItem()
            }
            assertNull(overallVm.startDate.value)
            assertNull(overallVm.endDate.value)
            assertEquals(2, currentStats["count"])
            cancelAndIgnoreRemainingEvents()
        }
    }
}
