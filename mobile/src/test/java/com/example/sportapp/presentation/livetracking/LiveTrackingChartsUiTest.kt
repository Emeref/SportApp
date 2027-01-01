package com.example.sportapp.presentation.livetracking

import android.Manifest
import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.example.sportapp.LocalMobileTexts
import com.example.sportapp.TextsMobilePL
import com.example.sportapp.config.AppFeatureFlags
import com.example.sportapp.config.LocalFeatureFlags
import com.example.sportapp.data.FakeWorkoutRepository
import com.example.sportapp.data.WearNodeResolver
import com.example.sportapp.data.db.LiveLocationDao
import com.example.sportapp.data.model.BaseType
import com.example.sportapp.data.model.HeartRateZone
import com.example.sportapp.data.model.SensorConfig
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.presentation.settings.MobileSettingsManager
import com.example.sportapp.presentation.settings.MobileSettingsState
import com.example.sportapp.presentation.stats.ActivityDetailSettings
import com.example.sportapp.presentation.stats.ActivityDetailSettingsManager
import com.example.sportapp.presentation.stats.HeartRateMath
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import com.patrykandpatrick.vico.core.entry.ChartEntryModelProducer
import com.patrykandpatrick.vico.core.entry.entryOf
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveTrackingChartsUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var viewModelStore: ViewModelStore
    private var vmCounter = 0

    @Before
    fun setUp() {
        viewModelStore = ViewModelStore()
        vmCounter = 0
        mockkStatic(Wearable::class)
        mockkObject(WearNodeResolver)
        val mockDataClient = mockk<DataClient>(relaxed = true) {
            every { dataItems } returns Tasks.forException(IllegalStateException("no gms in unit test"))
            every { addListener(any()) } returns Tasks.forResult(null)
            every { removeListener(any()) } returns Tasks.forResult(true)
        }
        val mockMessageClient = mockk<MessageClient>(relaxed = true) {
            every { addListener(any()) } returns Tasks.forResult(null)
            every { removeListener(any()) } returns Tasks.forResult(true)
            every { sendMessage(any(), any(), any()) } returns Tasks.forResult(1)
        }
        every { Wearable.getDataClient(any<Context>()) } returns mockDataClient
        every { Wearable.getMessageClient(any<Context>()) } returns mockMessageClient
        coEvery { WearNodeResolver.resolveReachableWatchNodes(any()) } returns emptyList()
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        unmockkObject(WearNodeResolver)
        unmockkStatic(Wearable::class)
    }

    private fun createViewModel(
        repository: FakeWorkoutRepository = FakeWorkoutRepository()
    ): LiveTrackingViewModel {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settingsManager = mockk<MobileSettingsManager>(relaxed = true) {
            every { settingsFlow } returns flowOf(MobileSettingsState())
        }
        val detailSettingsManager = mockk<ActivityDetailSettingsManager>(relaxed = true) {
            every { getSettingsFlow(any()) } returns flowOf(
                ActivityDetailSettings(
                    ActivityDetailSettingsManager.DEFAULT_CHARTS,
                    emptyList(),
                    ActivityDetailSettingsManager.DEFAULT_COLOR
                )
            )
        }
        return ViewModelProvider(
            viewModelStore,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return LiveTrackingViewModel(
                        context = context,
                        liveLocationDao = mockk<LiveLocationDao>(relaxed = true),
                        repository = repository,
                        mobileSettingsManager = settingsManager,
                        activityDetailSettingsManager = detailSettingsManager
                    ) as T
                }
            }
        )["vm_${vmCounter++}", LiveTrackingViewModel::class.java]
    }

    @Test
    fun `TopAppBar hides charts toggle when isLiveChartsEnabled is false`() {
        val vm = createViewModel()
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalMobileTexts provides TextsMobilePL,
                LocalFeatureFlags provides AppFeatureFlags(isLiveTrackingEnabled = true, isLiveChartsEnabled = false)
            ) {
                LiveTrackingScreen(
                    viewModel = vm,
                    onBack = {},
                    mapContent = { Box(it) }
                )
            }
        }

        composeTestRule.onNodeWithContentDescription(TextsMobilePL.LIVE_TAB_CHARTS).assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription(TextsMobilePL.LIVE_TAB_TRACKING).assertDoesNotExist()
    }

    @Test
    fun `TopAppBar toggles between tracking and charts views showing empty state when 0 samples`() {
        val vm = createViewModel()
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalMobileTexts provides TextsMobilePL,
                LocalFeatureFlags provides AppFeatureFlags(isLiveTrackingEnabled = true, isLiveChartsEnabled = true)
            ) {
                LiveTrackingScreen(
                    viewModel = vm,
                    onBack = {},
                    mapContent = { Box(it) }
                )
            }
        }

        composeTestRule.onNodeWithContentDescription(TextsMobilePL.LIVE_TAB_CHARTS).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(TextsMobilePL.LIVE_TAB_CHARTS).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(TextsMobilePL.LIVE_CHARTS_WAITING_DATA).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(TextsMobilePL.LIVE_TAB_TRACKING).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(TextsMobilePL.LIVE_TAB_TRACKING).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithContentDescription(TextsMobilePL.LIVE_TAB_CHARTS).assertIsDisplayed()
    }

    @Test
    fun `LiveChartsTabContent renders single point collecting state, ready cards and gap hint`() {
        val bpmSpec = LiveChartCatalog.getSpec(LiveChartCatalog.CHART_ID_BPM)!!
        val producer = ChartEntryModelProducer(listOf(entryOf(1f, 142f)))
        val singleState = LiveChartsUiState(
            cards = listOf(
                LiveChartCardUiModel(
                    spec = bpmSpec,
                    sampleState = LiveChartSampleState.SINGLE_POINT,
                    latestValue = 142f,
                    minValue = 142f,
                    maxValue = 142f,
                    minBucket = 1,
                    maxBucket = 1,
                    pointCount = 1,
                    currentHrZone = HeartRateZone.Z3
                )
            ),
            totalSampleCount = 1,
            hasTimeGaps = true,
            hrZoneBands = HeartRateMath.buildStaticZoneBands(180)
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalMobileTexts provides TextsMobilePL) {
                LiveChartsTabContent(
                    uiState = singleState,
                    producers = mapOf(bpmSpec.id to producer),
                    isPaused = false,
                    onToggleShowAll = {}
                )
            }
        }

        composeTestRule.onNodeWithText("142 bpm").assertIsDisplayed()
        composeTestRule.onNodeWithText("Z3").assertIsDisplayed()
        composeTestRule.onNodeWithText(TextsMobilePL.LIVE_CHARTS_COLLECTING).assertIsDisplayed()
        composeTestRule.onNodeWithText(TextsMobilePL.LIVE_CHARTS_GAP_HINT).assertIsDisplayed()
    }

    @Test
    fun `LiveChartsTabContent keeps charts visible under paused banner`() {
        val bpmSpec = LiveChartCatalog.getSpec(LiveChartCatalog.CHART_ID_BPM)!!
        val producer = ChartEntryModelProducer(listOf(entryOf(0f, 130f), entryOf(1f, 145f)))
        val state = LiveChartsUiState(
            cards = listOf(
                LiveChartCardUiModel(
                    spec = bpmSpec,
                    sampleState = LiveChartSampleState.READY,
                    latestValue = 145f,
                    minValue = 130f,
                    maxValue = 145f,
                    minBucket = 0,
                    maxBucket = 1,
                    pointCount = 2,
                    currentHrZone = HeartRateZone.Z3
                )
            ),
            totalSampleCount = 2,
            hrZoneBands = HeartRateMath.buildStaticZoneBands(180)
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalMobileTexts provides TextsMobilePL) {
                LiveChartsTabContent(
                    uiState = state,
                    producers = mapOf(bpmSpec.id to producer),
                    isPaused = true,
                    onToggleShowAll = {}
                )
            }
        }

        composeTestRule.onNodeWithText(TextsMobilePL.LIVE_TRACKING_PAUSED).assertIsDisplayed()
        composeTestRule.onNodeWithText("145 bpm").assertIsDisplayed()
    }

    @Test
    fun `Lock overlay blocks tab switching while locked`() {
        val vm = createViewModel()
        vm.setLocked(true)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalMobileTexts provides TextsMobilePL,
                LocalFeatureFlags provides AppFeatureFlags(isLiveTrackingEnabled = true, isLiveChartsEnabled = true)
            ) {
                LiveTrackingScreen(
                    viewModel = vm,
                    onBack = {},
                    mapContent = { Box(it) }
                )
            }
        }

        composeTestRule.onNodeWithText(TextsMobilePL.LIVE_TRACKING_UNLOCK_SWIPE).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(TextsMobilePL.LIVE_TAB_CHARTS).performClick()
        composeTestRule.waitForIdle()
        assertEquals(LiveTrackingTab.TRACKING, vm.selectedTab.value)
    }

    @Test
    fun `filter chips toggle showAll callback when optional charts exist`() {
        var lastShowAll: Boolean? = null
        val state = LiveChartsUiState(
            totalSampleCount = 0,
            hiddenOptionalCount = 2,
            showAllCharts = false
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalMobileTexts provides TextsMobilePL) {
                LiveChartsTabContent(
                    uiState = state,
                    producers = emptyMap(),
                    isPaused = false,
                    onToggleShowAll = { lastShowAll = it }
                )
            }
        }

        composeTestRule.onNodeWithText(TextsMobilePL.LIVE_CHARTS_FILTER_ALL).performClick()
        assertEquals(true, lastShowAll)
        composeTestRule.onNodeWithText(TextsMobilePL.LIVE_CHARTS_FILTER_KEY).performClick()
        assertEquals(false, lastShowAll)
    }

    @Test
    fun `Full-screen map mode after finish hides charts toggle icon`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

        val gpsDefinition = WorkoutDefinition(
            id = 1L,
            name = "Running",
            iconName = "DirectionsRun",
            sensors = listOf(
                SensorConfig(WorkoutSensor.MAP.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true)
            ),
            baseType = BaseType.RUNNING
        )
        val repository = FakeWorkoutRepository().apply {
            definitions.value = listOf(gpsDefinition)
        }
        val vm = createViewModel(repository = repository)
        vm.setActiveDefinition(1L)
        vm.processLiveMetrics(
            LiveMetricsPayload(
                timestamp = System.currentTimeMillis(),
                startTime = 10_000L,
                definitionId = 1L,
                duration = "01:00",
                status = LiveSessionProtocol.STATUS_FINISHED,
                metrics = mapOf("bpm" to "120")
            )
        )

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalMobileTexts provides TextsMobilePL,
                LocalFeatureFlags provides AppFeatureFlags(isLiveTrackingEnabled = true, isLiveChartsEnabled = true)
            ) {
                LiveTrackingScreen(
                    viewModel = vm,
                    onBack = {},
                    mapContent = { Box(it) }
                )
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(TextsMobilePL.LIVE_TRACKING_BTN_VIEW_MAP).assertIsDisplayed()
        composeTestRule.onNodeWithText(TextsMobilePL.LIVE_TRACKING_BTN_VIEW_MAP).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithContentDescription(TextsMobilePL.LIVE_TAB_CHARTS).assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription(TextsMobilePL.LIVE_TAB_TRACKING).assertDoesNotExist()
    }

    @Test
    fun `LiveChartsTabContent shows stale banner only when not paused and renders no-enabled state`() {
        val staleState = LiveChartsUiState(
            totalSampleCount = 0,
            isSignalStale = true,
            hasEnabledCharts = false
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalMobileTexts provides TextsMobilePL) {
                LiveChartsTabContent(
                    uiState = staleState,
                    producers = emptyMap(),
                    isPaused = false,
                    onToggleShowAll = {}
                )
            }
        }

        composeTestRule.onNodeWithText(TextsMobilePL.LIVE_CHARTS_STALE_SIGNAL).assertIsDisplayed()
        composeTestRule.onNodeWithText(TextsMobilePL.LIVE_CHARTS_NO_ENABLED).assertIsDisplayed()
    }

    @Test
    fun `Swipe right from charts returns cleanly to tracking tab even when showMap is true`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

        val gpsDefinition = WorkoutDefinition(
            id = 1L,
            name = "Running",
            iconName = "DirectionsRun",
            sensors = listOf(
                SensorConfig(WorkoutSensor.MAP.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true)
            ),
            baseType = BaseType.RUNNING
        )
        val repository = FakeWorkoutRepository().apply {
            definitions.value = listOf(gpsDefinition)
        }
        val vm = createViewModel(repository = repository)
        vm.setActiveDefinition(1L)
        vm.setSelectedTab(LiveTrackingTab.CHARTS)

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalMobileTexts provides TextsMobilePL,
                LocalFeatureFlags provides AppFeatureFlags(isLiveTrackingEnabled = true, isLiveChartsEnabled = true)
            ) {
                LiveTrackingScreen(
                    viewModel = vm,
                    onBack = {},
                    mapContent = { Box(it) }
                )
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        composeTestRule.waitForIdle()
        assertEquals(LiveTrackingTab.CHARTS, vm.selectedTab.value)

        composeTestRule.onRoot().performTouchInput { swipeRight() }
        composeTestRule.waitForIdle()
        assertEquals(LiveTrackingTab.TRACKING, vm.selectedTab.value)
    }

    @Test
    fun `TopAppBar does not duplicate drawer pause or stop buttons and Hamburger drawer exposes all controls`() {
        val defWith8Sensors = WorkoutDefinition(
            id = 5L,
            name = "Bieg testowy",
            iconName = "DirectionsRun",
            sensors = listOf(
                SensorConfig(WorkoutSensor.MAP.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.SPEED_GPS.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.DISTANCE_GPS.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.ALTITUDE.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.STEPS.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.CALORIES_SUM.id, isVisible = true, isRecording = true),
                SensorConfig(WorkoutSensor.STEPS_PER_MINUTE.id, isVisible = true, isRecording = true)
            ),
            baseType = BaseType.RUNNING
        )
        val repository = FakeWorkoutRepository().apply {
            definitions.value = listOf(defWith8Sensors)
        }
        val vm = createViewModel(repository = repository)
        vm.setActiveDefinition(5L)
        vm.processLiveMetrics(
            LiveMetricsPayload(
                timestamp = System.currentTimeMillis(),
                startTime = 20_000L,
                definitionId = 5L,
                duration = "04:20",
                status = "ACTIVE",
                metrics = mapOf(
                    WorkoutSensor.HEART_RATE.id to "148",
                    WorkoutSensor.SPEED_GPS.id to "10.5 km/h",
                    WorkoutSensor.DISTANCE_GPS.id to "720 m",
                    WorkoutSensor.ALTITUDE.id to "152 m",
                    WorkoutSensor.STEPS.id to "612",
                    WorkoutSensor.CALORIES_SUM.id to "55 kcal",
                    WorkoutSensor.STEPS_PER_MINUTE.id to "168"
                )
            )
        )

        var backCalled = false
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalMobileTexts provides TextsMobilePL,
                LocalFeatureFlags provides AppFeatureFlags(isLiveTrackingEnabled = true, isLiveChartsEnabled = true)
            ) {
                LiveTrackingScreen(
                    viewModel = vm,
                    onBack = { backCalled = true },
                    mapContent = { Box(it) }
                )
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        composeTestRule.waitForIdle()

        // TopAppBar must NOT duplicate Pause/Stop icons that live in the side drawer
        composeTestRule.onNodeWithContentDescription(TextsMobilePL.LIVE_TRACKING_ACTION_PAUSE).assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription(TextsMobilePL.LIVE_TRACKING_ACTION_STOP).assertDoesNotExist()
        composeTestRule.onNodeWithTag("live_drawer_menu_button").assertIsDisplayed()

        // Open Hamburger drawer
        composeTestRule.onNodeWithTag("live_drawer_menu_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("live_drawer_pause_item").assertIsDisplayed()
        composeTestRule.onNodeWithTag("live_drawer_stop_item").assertIsDisplayed()
        composeTestRule.onNodeWithTag("live_drawer_keep_screen_on").assertIsDisplayed().assertIsOn()
        composeTestRule.onNodeWithTag("live_drawer_ambient_mode").assertIsDisplayed().assertIsOff()
        composeTestRule.onNodeWithTag("live_drawer_exit_item").assertIsDisplayed()

        // Toggle keepScreenOn off and Ambient mode on
        composeTestRule.onNodeWithTag("live_drawer_keep_screen_on").performClick()
        composeTestRule.onNodeWithTag("live_drawer_ambient_mode").performClick()
        composeTestRule.waitForIdle()

        assertEquals(false, vm.keepScreenOn.value)
        assertEquals(true, vm.isAmbientMode.value)
        composeTestRule.onNodeWithTag("live_drawer_keep_screen_on").assertIsOff()
        composeTestRule.onNodeWithTag("live_drawer_ambient_mode").assertIsOn()

        // Ambient mode renders max 6 primary widgets (excluding 7th sensor CADENCE and MAP)
        composeTestRule.onNodeWithTag("live_ambient_content").assertIsDisplayed()
        composeTestRule.onAllNodesWithTag("live_ambient_widget").assertCountEquals(6)
        // Charts toggle is hidden in ambient mode
        composeTestRule.onNodeWithContentDescription(TextsMobilePL.LIVE_TAB_CHARTS).assertDoesNotExist()

        // Click Stop in drawer -> opens confirmation dialog
        composeTestRule.onNodeWithTag("live_drawer_stop_item").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(TextsMobilePL.LIVE_TRACKING_STOP_CONFIRM_TITLE).assertIsDisplayed()
        composeTestRule.onNodeWithText(TextsMobilePL.SETTINGS_CANCEL).performClick()
        composeTestRule.waitForIdle()

        // Uncheck Ambient mode -> exits ambient and restores normal charts toggle
        composeTestRule.onNodeWithTag("live_drawer_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("live_drawer_ambient_mode").performClick()
        composeTestRule.waitForIdle()
        assertEquals(false, vm.isAmbientMode.value)
        composeTestRule.onNodeWithTag("live_ambient_content").assertDoesNotExist()

        // Exit to home item invokes onBack
        composeTestRule.onNodeWithTag("live_drawer_exit_item").performClick()
        composeTestRule.waitForIdle()
        assertEquals(true, backCalled)
    }
}
