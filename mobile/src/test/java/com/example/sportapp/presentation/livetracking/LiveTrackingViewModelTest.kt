package com.example.sportapp.presentation.livetracking

import android.Manifest
import android.app.Application
import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.example.sportapp.data.FakeWorkoutRepository
import com.example.sportapp.data.WearNodeResolver
import com.example.sportapp.data.db.AppDatabase
import com.example.sportapp.data.db.LiveLocationDao
import com.example.sportapp.data.db.LiveMetricSampleDao
import com.example.sportapp.data.db.LiveMetricSampleEntity
import com.example.sportapp.data.model.BaseType
import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import com.example.sportapp.data.model.SensorConfig
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.presentation.settings.MobileSettingsManager
import com.example.sportapp.presentation.settings.MobileSettingsState
import com.example.sportapp.presentation.stats.ActivityDetailSettings
import com.example.sportapp.presentation.stats.ActivityDetailSettingsManager
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveTrackingViewModelTest {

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
        context: Context = ApplicationProvider.getApplicationContext(),
        liveLocationDao: LiveLocationDao = mockk(relaxed = true),
        liveMetricSampleDao: LiveMetricSampleDao? = null,
        repository: FakeWorkoutRepository = FakeWorkoutRepository(),
        mobileSettingsManager: MobileSettingsManager = mockk(relaxed = true) {
            every { settingsFlow } returns flowOf(MobileSettingsState())
        },
        savedStateHandle: SavedStateHandle = SavedStateHandle(),
        activityDetailSettingsManager: ActivityDetailSettingsManager = mockk(relaxed = true) {
            every { getSettingsFlow(any()) } returns flowOf(
                ActivityDetailSettings(
                    ActivityDetailSettingsManager.DEFAULT_CHARTS,
                    emptyList(),
                    ActivityDetailSettingsManager.DEFAULT_COLOR
                )
            )
        },
        computationDispatcher: CoroutineDispatcher = Dispatchers.Default,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        clock: () -> Long = { System.currentTimeMillis() }
    ): LiveTrackingViewModel {
        return ViewModelProvider(
            viewModelStore,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return LiveTrackingViewModel(
                        context = context,
                        liveLocationDao = liveLocationDao,
                        repository = repository,
                        mobileSettingsManager = mobileSettingsManager,
                        liveMetricSampleDao = liveMetricSampleDao,
                        savedStateHandle = savedStateHandle,
                        activityDetailSettingsManager = activityDetailSettingsManager,
                        computationDispatcher = computationDispatcher,
                        ioDispatcher = ioDispatcher,
                        clock = clock
                    ) as T
                }
            }
        )["vm_${vmCounter++}", LiveTrackingViewModel::class.java]
    }

    private val gpsRunning = WorkoutDefinition(
        id = 1L,
        name = "Running",
        iconName = "DirectionsRun",
        sensors = listOf(
            SensorConfig(WorkoutSensor.MAP.id, isVisible = true, isRecording = true),
            SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true)
        ),
        baseType = BaseType.RUNNING
    )

    private val indoorYoga = WorkoutDefinition(
        id = 3L,
        name = "Joga",
        iconName = "SelfImprovement",
        sensors = listOf(SensorConfig(WorkoutSensor.HEART_RATE.id, isVisible = true, isRecording = true)),
        baseType = BaseType.YOGA
    )

    @Test
    fun `decision table - first workout_data packet with unloaded definition defers phone GPS start`() {
        // Pierwszy pakiet nowej sesji: definicja jeszcze nie załadowana z Room, ale znane definitionId
        assertEquals(
            PhoneGpsStartDecision.DEFER_UNTIL_DEFINITION_LOADED,
            LiveTrackingViewModel.resolvePhoneGpsStartDecision(currentDefinition = null, incomingDefinitionId = 3L)
        )
        // Załadowana definicja innego sportu niż przychodzący -> też czekamy na właściwą definicję
        assertEquals(
            PhoneGpsStartDecision.DEFER_UNTIL_DEFINITION_LOADED,
            LiveTrackingViewModel.resolvePhoneGpsStartDecision(currentDefinition = gpsRunning, incomingDefinitionId = 3L)
        )
    }

    @Test
    fun `decision table - loaded indoor definition never starts phone GPS service`() {
        assertEquals(
            PhoneGpsStartDecision.SKIP_INDOOR,
            LiveTrackingViewModel.resolvePhoneGpsStartDecision(currentDefinition = indoorYoga, incomingDefinitionId = 3L)
        )
        assertEquals(
            PhoneGpsStartDecision.SKIP_INDOOR,
            LiveTrackingViewModel.resolvePhoneGpsStartDecision(currentDefinition = indoorYoga, incomingDefinitionId = -1L)
        )
    }

    @Test
    fun `decision table - loaded GPS definition or legacy packet without definitionId starts phone GPS service`() {
        assertEquals(
            PhoneGpsStartDecision.START,
            LiveTrackingViewModel.resolvePhoneGpsStartDecision(currentDefinition = gpsRunning, incomingDefinitionId = 1L)
        )
        assertEquals(
            PhoneGpsStartDecision.START,
            LiveTrackingViewModel.resolvePhoneGpsStartDecision(currentDefinition = null, incomingDefinitionId = -1L)
        )
    }

    @Test
    fun `hasLocationPermission is false when denied and true when fine or coarse location granted`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowApp = shadowOf(app)
        shadowApp.denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        assertFalse(LiveTrackingViewModel.hasLocationPermission(app))

        shadowApp.grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        assertTrue(LiveTrackingViewModel.hasLocationPermission(app))

        shadowApp.denyPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        shadowApp.grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertTrue(LiveTrackingViewModel.hasLocationPermission(app))
    }

    @Test
    fun `LiveSessionProtocol isFreshSessionState BVA around 12h and extrapolateElapsedSeconds`() {
        val now = 1_702_500_000_000L
        val maxAge = LiveSessionProtocol.MAX_SESSION_STATE_AGE_MS
        assertFalse(LiveSessionProtocol.isFreshSessionState(0L, now))
        assertTrue(LiveSessionProtocol.isFreshSessionState(now - (maxAge - 1L), now))
        assertTrue(LiveSessionProtocol.isFreshSessionState(now - maxAge, now))
        assertFalse(LiveSessionProtocol.isFreshSessionState(now - (maxAge + 1L), now))

        // ACTIVE extrapolates elapsed time since state publication; PAUSED stays frozen
        assertEquals(
            180L,
            LiveSessionProtocol.extrapolateElapsedSeconds(
                durationSeconds = 120L,
                status = "ACTIVE",
                stateTimestampMillis = now - 60_000L,
                nowMillis = now
            )
        )
        assertEquals(
            120L,
            LiveSessionProtocol.extrapolateElapsedSeconds(
                durationSeconds = 120L,
                status = "PAUSED",
                stateTimestampMillis = now - 60_000L,
                nowMillis = now
            )
        )
    }

    @Test
    fun `LiveSessionProtocol parses valid JSON and returns null for malformed payloads`() {
        val validMetrics = """{"timestamp":1000,"startTime":900,"definitionId":2,"duration":"05:10","status":"ACTIVE","metrics":{"bpm":"152"}}"""
        val parsedMetrics = LiveSessionProtocol.parseMetrics(validMetrics.toByteArray(Charsets.UTF_8))
        assertNotNull(parsedMetrics)
        assertEquals("152", parsedMetrics!!.metrics?.get("bpm"))
        assertEquals("ACTIVE", parsedMetrics.status)
        assertNull(LiveSessionProtocol.parseMetrics("{broken json".toByteArray(Charsets.UTF_8)))

        val validBackfill = """{"startTime":900,"currentElapsedSeconds":120,"points":[[52.23,21.01,10.0]]}"""
        val parsedBackfill = LiveSessionProtocol.parseBackfill(validBackfill.toByteArray(Charsets.UTF_8))
        assertNotNull(parsedBackfill)
        assertEquals(1, parsedBackfill!!.points?.size)
        assertNull(LiveSessionProtocol.parseBackfill("not-json".toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun `LiveSessionProtocol buildBackfillLocationPoints filters duplicates, clamps start and drops invalid coords`() {
        val sessionStart = 1_000_000L
        val receipt = sessionStart + 120_000L
        val firstPhoneGps = sessionStart + 60_000L
        val payload = LiveTraceBackfillPayload(
            startTime = sessionStart,
            currentElapsedSeconds = 120L,
            points = listOf(
                listOf(52.20, 21.00, 0.0),    // timestamp == sessionStart -> kept
                listOf(52.21, 21.01, 30.0),   // timestamp == sessionStart + 30s -> kept
                listOf(52.22, 21.02, 60.0),   // timestamp == firstPhoneGps -> dropped (>=)
                listOf(52.23, 21.03, 90.0),   // timestamp > firstPhoneGps -> dropped
                listOf(95.0, 21.00, 10.0),    // invalid latitude -> dropped
                listOf(52.20, 200.0, 10.0),   // invalid longitude -> dropped
                listOf(52.20, 21.00)          // malformed entry (< 3 values) -> dropped
            )
        )

        val result = LiveSessionProtocol.buildBackfillLocationPoints(
            payload = payload,
            receiptMillis = receipt,
            firstExistingTimestamp = firstPhoneGps,
            sessionStartTime = sessionStart
        )

        assertEquals(2, result.size)
        assertEquals(sessionStart, result[0].timestamp)
        assertEquals(sessionStart + 30_000L, result[1].timestamp)
        assertEquals(52.20, result[0].latitude, 1e-6)
        assertEquals(52.21, result[1].latitude, 1e-6)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `processLiveMetrics merges metrics, updates pause state and ignores packets from another session`() {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val settingsManager = mockk<MobileSettingsManager>(relaxed = true) {
                every { settingsFlow } returns flowOf(MobileSettingsState())
            }
            val vm = createViewModel(
                context = context,
                liveLocationDao = mockk<LiveLocationDao>(relaxed = true),
                repository = FakeWorkoutRepository(),
                mobileSettingsManager = settingsManager
            )

            // Seed session startTime via reflection or direct field? Actually startTime starts at 0L -> first packet accepted
            val firstPayload = LiveMetricsPayload(
                timestamp = System.currentTimeMillis(),
                startTime = 5_000L,
                definitionId = 1L,
                duration = "02:30",
                status = "ACTIVE",
                metrics = mapOf("bpm" to "148", "distanceGps" to "0.50 km")
            )
            vm.processLiveMetrics(firstPayload)
            assertEquals("148", vm.sensorData.value["bpm"])
            assertEquals("0.50 km", vm.sensorData.value["distanceGps"])
            assertFalse(vm.isPaused.value)

            // Pause update preserves previous keys not present in the new map
            val pausePayload = LiveMetricsPayload(
                timestamp = System.currentTimeMillis(),
                startTime = 5_000L,
                definitionId = 1L,
                duration = "03:00",
                status = "PAUSED",
                metrics = mapOf("bpm" to "130")
            )
            vm.processLiveMetrics(pausePayload)
            assertEquals("130", vm.sensorData.value["bpm"])
            assertEquals("0.50 km", vm.sensorData.value["distanceGps"])
            assertTrue(vm.isPaused.value)

            // Simulate active sessionStartTime = 5_000L and verify stale session payload is ignored
            val startTimeField = LiveTrackingViewModel::class.java.getDeclaredField("_sessionStartTime")
            startTimeField.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            (startTimeField.get(vm) as kotlinx.coroutines.flow.MutableStateFlow<Long>).value = 5_000L

            vm.processLiveMetrics(
                LiveMetricsPayload(
                    timestamp = System.currentTimeMillis(),
                    startTime = 1_111L,
                    definitionId = 1L,
                    duration = "00:10",
                    status = "ACTIVE",
                    metrics = mapOf("bpm" to "99")
                )
            )
            assertEquals("130", vm.sensorData.value["bpm"])
            assertTrue(vm.isPaused.value)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `resolvePauseControlPayload sends explicit PAUSE and RESUME commands`() {
        assertEquals(LiveSessionProtocol.CMD_PAUSE, LiveTrackingViewModel.resolvePauseControlPayload(currentlyPaused = false))
        assertEquals(LiveSessionProtocol.CMD_RESUME, LiveTrackingViewModel.resolvePauseControlPayload(currentlyPaused = true))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `processLiveMetrics marks workout finished for current session and ignores FINISHED from another session`() {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val settingsManager = mockk<MobileSettingsManager>(relaxed = true) {
                every { settingsFlow } returns flowOf(MobileSettingsState())
            }
            val vm = createViewModel(
                context = context,
                liveLocationDao = mockk<LiveLocationDao>(relaxed = true),
                repository = FakeWorkoutRepository(),
                mobileSettingsManager = settingsManager
            )

            vm.processLiveMetrics(
                LiveMetricsPayload(
                    timestamp = System.currentTimeMillis(),
                    startTime = 9_000L,
                    definitionId = 2L,
                    duration = "01:00",
                    status = "PAUSED",
                    metrics = mapOf("bpm" to "120")
                )
            )
            assertTrue(vm.isPaused.value)
            assertFalse(vm.isFinished.value)

            // FINISHED from a stale/other session is ignored
            vm.processLiveMetrics(
                LiveMetricsPayload(
                    timestamp = System.currentTimeMillis(),
                    startTime = 1_234L,
                    definitionId = 2L,
                    duration = "00:30",
                    status = LiveSessionProtocol.STATUS_FINISHED,
                    metrics = emptyMap()
                )
            )
            assertFalse(vm.isFinished.value)
            assertTrue(vm.isPaused.value)

            // FINISHED from the current session clears pause and ends tracking
            vm.processLiveMetrics(
                LiveMetricsPayload(
                    timestamp = System.currentTimeMillis(),
                    startTime = 9_000L,
                    definitionId = 2L,
                    duration = "01:02",
                    status = LiveSessionProtocol.STATUS_FINISHED,
                    metrics = mapOf("bpm" to "68")
                )
            )
            assertTrue(vm.isFinished.value)
            assertFalse(vm.isPaused.value)
            assertEquals("68", vm.sensorData.value["bpm"])
        } finally {
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `live subscription cancels on FINISHED and does not resend subscribe_live afterwards`() {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        val subscribeCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val unsubscribeCalls = java.util.concurrent.atomic.AtomicInteger(0)
        try {
            val watchNode = mockk<com.google.android.gms.wearable.Node>(relaxed = true) {
                every { id } returns "watch-1"
            }
            val messageClient = mockk<com.google.android.gms.wearable.MessageClient>(relaxed = true) {
                every {
                    sendMessage(any(), eq(LiveSessionProtocol.PATH_SUBSCRIBE_LIVE), any())
                } answers {
                    subscribeCalls.incrementAndGet()
                    com.google.android.gms.tasks.Tasks.forResult(1)
                }
                every {
                    sendMessage(any(), eq(LiveSessionProtocol.PATH_UNSUBSCRIBE_LIVE), any())
                } answers {
                    unsubscribeCalls.incrementAndGet()
                    com.google.android.gms.tasks.Tasks.forResult(2)
                }
            }
            val dataClient = mockk<com.google.android.gms.wearable.DataClient>(relaxed = true)
            every {
                com.google.android.gms.wearable.Wearable.getMessageClient(any<Context>())
            } returns messageClient
            every {
                com.google.android.gms.wearable.Wearable.getDataClient(any<Context>())
            } returns dataClient
            io.mockk.coEvery {
                com.example.sportapp.data.WearNodeResolver.resolveReachableWatchNodes(any())
            } returns listOf(watchNode)

            val context = ApplicationProvider.getApplicationContext<Context>()
            val settingsManager = mockk<MobileSettingsManager>(relaxed = true) {
                every { settingsFlow } returns flowOf(MobileSettingsState())
            }
            val vm = createViewModel(
                context = context,
                liveLocationDao = mockk<LiveLocationDao>(relaxed = true),
                repository = FakeWorkoutRepository(),
                mobileSettingsManager = settingsManager
            )

            vm.setScreenVisible(true)
            dispatcher.scheduler.advanceTimeBy(100)
            dispatcher.scheduler.runCurrent()
            assertEquals(1, subscribeCalls.get())

            vm.processLiveMetrics(
                LiveMetricsPayload(
                    timestamp = System.currentTimeMillis(),
                    startTime = 12_345L,
                    definitionId = 1L,
                    duration = "00:45",
                    status = "ACTIVE",
                    metrics = mapOf("bpm" to "140")
                )
            )
            dispatcher.scheduler.runCurrent()

            vm.processLiveMetrics(
                LiveMetricsPayload(
                    timestamp = System.currentTimeMillis(),
                    startTime = 12_345L,
                    definitionId = 1L,
                    duration = "00:50",
                    status = LiveSessionProtocol.STATUS_FINISHED,
                    metrics = mapOf("bpm" to "110")
                )
            )
            dispatcher.scheduler.runCurrent()
            assertTrue(vm.isFinished.value)
            assertEquals(1, unsubscribeCalls.get())

            dispatcher.scheduler.advanceTimeBy(2 * LiveSessionProtocol.SUBSCRIPTION_RENEW_INTERVAL_MS)
            dispatcher.scheduler.runCurrent()
            vm.setScreenVisible(true)
            dispatcher.scheduler.advanceTimeBy(100)
            dispatcher.scheduler.runCurrent()

            assertEquals(1, subscribeCalls.get())
        } finally {
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `live subscription restarts when a new active session arrives while screen stays visible`() {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        val subscribeCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val unsubscribeCalls = java.util.concurrent.atomic.AtomicInteger(0)
        try {
            val watchNode = mockk<com.google.android.gms.wearable.Node>(relaxed = true) {
                every { id } returns "watch-1"
            }
            val messageClient = mockk<com.google.android.gms.wearable.MessageClient>(relaxed = true) {
                every {
                    sendMessage(any(), eq(LiveSessionProtocol.PATH_SUBSCRIBE_LIVE), any())
                } answers {
                    subscribeCalls.incrementAndGet()
                    com.google.android.gms.tasks.Tasks.forResult(1)
                }
                every {
                    sendMessage(any(), eq(LiveSessionProtocol.PATH_UNSUBSCRIBE_LIVE), any())
                } answers {
                    unsubscribeCalls.incrementAndGet()
                    com.google.android.gms.tasks.Tasks.forResult(2)
                }
            }
            val dataClient = mockk<com.google.android.gms.wearable.DataClient>(relaxed = true)
            every {
                com.google.android.gms.wearable.Wearable.getMessageClient(any<Context>())
            } returns messageClient
            every {
                com.google.android.gms.wearable.Wearable.getDataClient(any<Context>())
            } returns dataClient
            io.mockk.coEvery {
                com.example.sportapp.data.WearNodeResolver.resolveReachableWatchNodes(any())
            } returns listOf(watchNode)

            val context = ApplicationProvider.getApplicationContext<Context>()
            val settingsManager = mockk<MobileSettingsManager>(relaxed = true) {
                every { settingsFlow } returns flowOf(MobileSettingsState())
            }
            val vm = createViewModel(
                context = context,
                liveLocationDao = mockk<LiveLocationDao>(relaxed = true),
                repository = FakeWorkoutRepository(),
                mobileSettingsManager = settingsManager
            )

            vm.setScreenVisible(true)
            dispatcher.scheduler.advanceTimeBy(100)
            dispatcher.scheduler.runCurrent()
            assertEquals(1, subscribeCalls.get())

            vm.processLiveMetrics(
                LiveMetricsPayload(
                    timestamp = System.currentTimeMillis(),
                    startTime = 12_345L,
                    definitionId = 1L,
                    duration = "00:45",
                    status = LiveSessionProtocol.STATUS_FINISHED,
                    metrics = mapOf("bpm" to "110")
                )
            )
            dispatcher.scheduler.runCurrent()
            assertTrue(vm.isFinished.value)
            assertEquals(1, unsubscribeCalls.get())

            vm.processDataMap(
                com.google.android.gms.wearable.DataMap().apply {
                    putLong("startTime", 99_999L)
                    putLong("timestamp", System.currentTimeMillis())
                    putString("status", "ACTIVE")
                    putBoolean("isFinished", false)
                }
            )
            dispatcher.scheduler.advanceTimeBy(100)
            dispatcher.scheduler.runCurrent()

            assertFalse(vm.isFinished.value)
            assertEquals(2, subscribeCalls.get())
        } finally {
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `chart producers stay gated on TRACKING tab and populate immediately on CHARTS tab`() {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val settingsManager = mockk<MobileSettingsManager>(relaxed = true) {
                every { settingsFlow } returns flowOf(MobileSettingsState())
            }
            val vm = createViewModel(
                context = context,
                liveLocationDao = mockk<LiveLocationDao>(relaxed = true),
                repository = FakeWorkoutRepository(),
                mobileSettingsManager = settingsManager,
                computationDispatcher = dispatcher,
                ioDispatcher = dispatcher
            )

            vm.processLiveMetrics(
                LiveMetricsPayload(
                    timestamp = 1_000L,
                    startTime = 50_000L,
                    definitionId = 1L,
                    duration = "00:03",
                    status = "ACTIVE",
                    metrics = mapOf("bpm" to "130")
                )
            )
            vm.processLiveMetrics(
                LiveMetricsPayload(
                    timestamp = 4_000L,
                    startTime = 50_000L,
                    definitionId = 1L,
                    duration = "00:06",
                    status = "ACTIVE",
                    metrics = mapOf("bpm" to "145")
                )
            )
            dispatcher.scheduler.runCurrent()

            assertEquals(0, vm.chartProducerUpdatesCount)
            assertEquals(2, vm.liveChartsUiState.value.totalSampleCount)

            vm.setSelectedTab(LiveTrackingTab.CHARTS)
            dispatcher.scheduler.runCurrent()
            assertTrue(vm.chartProducerUpdatesCount > 0)
            val bpmCard = vm.liveChartsUiState.value.cards.first { it.spec.id == LiveChartCatalog.CHART_ID_BPM }
            assertEquals(145f, bpmCard.latestValue)
            assertEquals(2, bpmCard.pointCount)

            val updatesAfterCharts = vm.chartProducerUpdatesCount
            vm.setSelectedTab(LiveTrackingTab.TRACKING)
            vm.processLiveMetrics(
                LiveMetricsPayload(
                    timestamp = 7_000L,
                    startTime = 50_000L,
                    definitionId = 1L,
                    duration = "00:09",
                    status = "ACTIVE",
                    metrics = mapOf("bpm" to "150")
                )
            )
            dispatcher.scheduler.runCurrent()
            assertEquals(updatesAfterCharts, vm.chartProducerUpdatesCount)
            assertEquals(3, vm.liveChartsUiState.value.totalSampleCount)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `paused metrics are ignored, new session clears old samples, clearLiveTrackingData resets state`() {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val settingsManager = mockk<MobileSettingsManager>(relaxed = true) {
                every { settingsFlow } returns flowOf(MobileSettingsState())
            }
            val vm = createViewModel(
                context = context,
                liveLocationDao = mockk<LiveLocationDao>(relaxed = true),
                repository = FakeWorkoutRepository(),
                mobileSettingsManager = settingsManager,
                computationDispatcher = dispatcher,
                ioDispatcher = dispatcher
            )
            vm.setSelectedTab(LiveTrackingTab.CHARTS)

            vm.processLiveMetrics(
                LiveMetricsPayload(1_000L, 10_000L, 1L, "00:03", "ACTIVE", mapOf("bpm" to "125"))
            )
            vm.processLiveMetrics(
                LiveMetricsPayload(2_000L, 10_000L, 1L, "00:06", "PAUSED", mapOf("bpm" to "110"))
            )
            dispatcher.scheduler.runCurrent()
            assertEquals(1, vm.liveChartsUiState.value.totalSampleCount)

            // Session 2 starts without leaving screen
            vm.processDataMap(
                com.google.android.gms.wearable.DataMap().apply {
                    putLong("startTime", 20_000L)
                    putLong("timestamp", 10_000L)
                    putString("status", "ACTIVE")
                    putString("duration", "00:03")
                    putString("bpm", "152")
                    putBoolean("isFinished", false)
                }
            )
            dispatcher.scheduler.runCurrent()
            assertEquals(1, vm.liveChartsUiState.value.totalSampleCount)
            val bpmCard = vm.liveChartsUiState.value.cards.first { it.spec.id == LiveChartCatalog.CHART_ID_BPM }
            assertEquals(152f, bpmCard.latestValue)

            vm.clearLiveTrackingData()
            dispatcher.scheduler.runCurrent()
            assertEquals(LiveTrackingTab.TRACKING, vm.selectedTab.value)
            assertTrue(vm.sensorData.value.isEmpty())
            assertEquals(0, vm.liveChartsUiState.value.totalSampleCount)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `SavedStateHandle restores CHARTS tab and stale signal follows 15s BVA`() {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        var nowMs = 100_000L
        try {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val settingsManager = mockk<MobileSettingsManager>(relaxed = true) {
                every { settingsFlow } returns flowOf(MobileSettingsState())
            }
            val handle = androidx.lifecycle.SavedStateHandle(mapOf("live_selected_tab" to LiveTrackingTab.CHARTS.pageIndex))
            val vm = createViewModel(
                context = context,
                liveLocationDao = mockk<LiveLocationDao>(relaxed = true),
                repository = FakeWorkoutRepository(),
                mobileSettingsManager = settingsManager,
                savedStateHandle = handle,
                computationDispatcher = dispatcher,
                ioDispatcher = dispatcher,
                clock = { nowMs }
            )
            assertEquals(LiveTrackingTab.CHARTS, vm.selectedTab.value)
            vm.setScreenVisible(true)

            vm.processLiveMetrics(
                LiveMetricsPayload(nowMs, 77_000L, 1L, "00:03", "ACTIVE", mapOf("bpm" to "140"))
            )
            dispatcher.scheduler.runCurrent()
            assertFalse(vm.liveChartsUiState.value.isSignalStale)

            // 14s -> false
            nowMs = 114_000L
            dispatcher.scheduler.advanceTimeBy(1_000L)
            dispatcher.scheduler.runCurrent()
            assertFalse(vm.liveChartsUiState.value.isSignalStale)

            // 15s -> false
            nowMs = 115_000L
            dispatcher.scheduler.advanceTimeBy(1_000L)
            dispatcher.scheduler.runCurrent()
            assertFalse(vm.liveChartsUiState.value.isSignalStale)

            // 16s -> true
            nowMs = 116_000L
            dispatcher.scheduler.advanceTimeBy(1_000L)
            dispatcher.scheduler.runCurrent()
            assertTrue(vm.liveChartsUiState.value.isSignalStale)

            // New sample resets stale back to false
            vm.processLiveMetrics(
                LiveMetricsPayload(nowMs, 77_000L, 1L, "00:18", "ACTIVE", mapOf("bpm" to "142"))
            )
            dispatcher.scheduler.runCurrent()
            assertFalse(vm.liveChartsUiState.value.isSignalStale)

            // Long pause -> resume without metrics refreshes timestamp and must NOT immediately trigger stale
            vm.processLiveMetrics(
                LiveMetricsPayload(nowMs, 77_000L, 1L, "00:21", "PAUSED", null)
            )
            nowMs += 60_000L
            vm.processLiveMetrics(
                LiveMetricsPayload(nowMs, 77_000L, 1L, "00:21", "ACTIVE", null)
            )
            dispatcher.scheduler.advanceTimeBy(1_000L)
            dispatcher.scheduler.runCurrent()
            assertFalse(vm.liveChartsUiState.value.isSignalStale)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun awaitCondition(
        dispatcher: kotlinx.coroutines.test.TestDispatcher,
        timeoutMs: Long = 2_000L,
        condition: () -> Boolean
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            dispatcher.scheduler.runCurrent()
            shadowOf(android.os.Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10L)
        }
        dispatcher.scheduler.runCurrent()
        shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `Room LiveMetricSampleDao persists samples, clears other sessions on new session, and survives immediate onCleared on clearLiveTrackingData`() {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        try {
            val dao = db.liveMetricSampleDao()
            val vm = createViewModel(
                context = context,
                liveMetricSampleDao = dao,
                computationDispatcher = dispatcher,
                ioDispatcher = dispatcher
            )
            vm.setSelectedTab(LiveTrackingTab.CHARTS)

            vm.processLiveMetrics(
                LiveMetricsPayload(1_000L, 100_000L, 1L, "00:03", "ACTIVE", mapOf("bpm" to "132"))
            )
            awaitCondition(dispatcher) {
                vm.liveChartsUiState.value.totalSampleCount == 1
            }
            val session1Rows = runBlocking { dao.observeSessionSamples(100_000L).first() }
            assertEquals(1, session1Rows.size)
            assertEquals(132f, session1Rows.first().bpm)

            // Switch back to TRACKING and start Session 2 without metrics -> stale Session 1 cards must be cleared
            vm.setSelectedTab(LiveTrackingTab.TRACKING)
            dispatcher.scheduler.runCurrent()
            vm.processDataMap(
                com.google.android.gms.wearable.DataMap().apply {
                    putLong("startTime", 200_000L)
                    putLong("timestamp", 2_000L)
                    putString("status", "ACTIVE")
                    putBoolean("isFinished", false)
                }
            )
            awaitCondition(dispatcher) {
                vm.liveChartsUiState.value.cards.isEmpty() &&
                    vm.liveChartsUiState.value.totalSampleCount == 0 &&
                    runBlocking { dao.observeSessionSamples(100_000L).first().isEmpty() }
            }
            assertTrue(vm.liveChartsUiState.value.cards.isEmpty())
            assertEquals(0, vm.liveChartsUiState.value.totalSampleCount)
            assertTrue(runBlocking { dao.observeSessionSamples(100_000L).first().isEmpty() })

            // Write sample in Session 2, then clearLiveTrackingData() followed IMMEDIATELY by viewModelStore.clear()
            vm.processLiveMetrics(
                LiveMetricsPayload(3_000L, 200_000L, 1L, "00:06", "ACTIVE", mapOf("bpm" to "148"))
            )
            awaitCondition(dispatcher) {
                runBlocking { dao.observeSessionSamples(200_000L).first().size == 1 }
            }
            assertEquals(1, runBlocking { dao.observeSessionSamples(200_000L).first().size })

            vm.clearLiveTrackingData()
            viewModelStore.clear()
            awaitCondition(dispatcher) {
                runBlocking { dao.observeSessionSamples(200_000L).first().isEmpty() }
            }
            assertTrue(runBlocking { dao.observeSessionSamples(200_000L).first().isEmpty() })
        } finally {
            db.close()
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `process death restoration rebuilds charts from pre-populated Room DAO and SavedStateHandle without new packets`() {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        try {
            val dao = db.liveMetricSampleDao()
            runBlocking {
                dao.upsert(LiveMetricSampleEntity(77_000L, elapsedBucket = 1, elapsedSeconds = 3L, recordedAtMillis = 100L, bpm = 135f))
                dao.upsert(LiveMetricSampleEntity(77_000L, elapsedBucket = 2, elapsedSeconds = 6L, recordedAtMillis = 200L, bpm = 150f))
            }

            val handle = SavedStateHandle(mapOf("live_selected_tab" to LiveTrackingTab.CHARTS.pageIndex))
            val vm = createViewModel(
                context = context,
                liveMetricSampleDao = dao,
                savedStateHandle = handle,
                computationDispatcher = dispatcher,
                ioDispatcher = dispatcher
            )

            // Session metadata arrives without any metric values (simulating DataClient /workout_data after process death)
            vm.processDataMap(
                com.google.android.gms.wearable.DataMap().apply {
                    putLong("startTime", 77_000L)
                    putLong("timestamp", 500L)
                    putString("status", "ACTIVE")
                    putBoolean("isFinished", false)
                }
            )
            awaitCondition(dispatcher) {
                vm.liveChartsUiState.value.cards.any { it.spec.id == LiveChartCatalog.CHART_ID_BPM }
            }

            assertEquals(LiveTrackingTab.CHARTS, vm.selectedTab.value)
            val bpmCard = vm.liveChartsUiState.value.cards.first { it.spec.id == LiveChartCatalog.CHART_ID_BPM }
            assertEquals(2, bpmCard.pointCount)
            assertEquals(150f, bpmCard.latestValue)
        } finally {
            db.close()
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `applyMetricsBackfill fills pre-open and ON_STOP sleep gaps in Room without overwriting live samples`() {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        try {
            val dao = db.liveMetricSampleDao()
            val sessionStart = 88_000L
            runBlocking {
                // Existing live samples captured around an ON_STOP sleep gap (90s .. 600s)
                dao.upsert(LiveMetricSampleEntity(sessionStart, elapsedBucket = 30, elapsedSeconds = 90L, recordedAtMillis = 90_000L, bpm = 155f))
                dao.upsert(LiveMetricSampleEntity(sessionStart, elapsedBucket = 200, elapsedSeconds = 600L, recordedAtMillis = 600_000L, bpm = 148f))
            }

            val vm = createViewModel(
                context = context,
                liveMetricSampleDao = dao,
                computationDispatcher = dispatcher,
                ioDispatcher = dispatcher,
                clock = { 605_000L }
            )
            vm.setSelectedTab(LiveTrackingTab.CHARTS)
            vm.processDataMap(
                com.google.android.gms.wearable.DataMap().apply {
                    putLong("startTime", sessionStart)
                    putLong("timestamp", 600_000L)
                    putString("status", "ACTIVE")
                    putBoolean("isFinished", false)
                }
            )
            awaitCondition(dispatcher) { vm.liveChartsUiState.value.hasTimeGaps }
            assertTrue(vm.liveChartsUiState.value.hasTimeGaps)

            val backfillRows = (0..200).map { bucket ->
                val sec = bucket * 3L
                listOf<Double?>(sec.toDouble(), (120 + (bucket % 20)).toDouble(), 10.5)
            }
            val backfillPayload = LiveMetricsBackfillPayload(
                startTime = sessionStart,
                currentElapsedSeconds = 600L,
                sampledStepSeconds = 3L,
                columns = listOf("bpm", "calorieMin"),
                rows = backfillRows
            )

            runBlocking {
                vm.applyMetricsBackfill(backfillPayload, receiptMillis = 605_000L)
            }
            awaitCondition(dispatcher) { vm.liveChartsUiState.value.totalSampleCount == 201 }

            assertFalse(vm.liveChartsUiState.value.hasTimeGaps)
            val bpmCard = vm.liveChartsUiState.value.cards.first { it.spec.id == LiveChartCatalog.CHART_ID_BPM }
            assertEquals(LiveChartSeriesBuilder.LIVE_MAX_POINTS, bpmCard.pointCount)
            assertEquals(148f, bpmCard.latestValue)

            // Verify IGNORE semantics: existing live sample at bucket 30 kept its live bpm (155f)
            val samples = runBlocking {
                dao.observeSessionSamples(sessionStart).first { it.size == 201 }
            }
            assertEquals(201, samples.size)
            assertEquals(155f, samples.first { it.elapsedBucket == 30 }.bpm)
            assertEquals(120f, samples.first { it.elapsedBucket == 0 }.bpm)
            assertEquals(10.5f, samples.first { it.elapsedBucket == 100 }.calorieMin)
        } finally {
            db.close()
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `applyMetricsBackfill ignores mismatched session, adopts startTime on late open, and avoids false gap banner on 4h backfill`() {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            val vm = createViewModel(
                computationDispatcher = dispatcher,
                ioDispatcher = dispatcher,
                clock = { 14_400_000L }
            )
            vm.setSelectedTab(LiveTrackingTab.CHARTS)

            val fourHourPayload = LiveMetricsBackfillPayload(
                startTime = 99_000L,
                currentElapsedSeconds = 14_399L,
                sampledStepSeconds = 48L,
                columns = listOf("bpm", "distanceGps"),
                rows = listOf(
                    listOf(0.0, 120.0, 0.0),
                    listOf(48.0, 130.0, 150.0),
                    listOf(96.0, 140.0, 310.0)
                )
            )

            // Adopts startTime on late open before DataClient arrives
            runBlocking {
                vm.applyMetricsBackfill(fourHourPayload, receiptMillis = 14_400_000L)
            }
            dispatcher.scheduler.runCurrent()
            assertEquals(3, vm.liveChartsUiState.value.totalSampleCount)
            assertFalse(vm.liveChartsUiState.value.hasTimeGaps)

            // Mismatched session backfill is ignored
            val wrongSession = LiveMetricsBackfillPayload(
                startTime = 11_111L,
                currentElapsedSeconds = 10L,
                sampledStepSeconds = 3L,
                columns = listOf("bpm"),
                rows = listOf(listOf(3.0, 199.0))
            )
            runBlocking {
                vm.applyMetricsBackfill(wrongSession, receiptMillis = 14_405_000L)
            }
            dispatcher.scheduler.runCurrent()
            assertEquals(3, vm.liveChartsUiState.value.totalSampleCount)
            val bpmCard = vm.liveChartsUiState.value.cards.first { it.spec.id == LiveChartCatalog.CHART_ID_BPM }
            assertEquals(140f, bpmCard.latestValue)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `liveSubscriptionJob re-requests backfill when recovering from stale signal over 15s`() {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        var nowMs = 100_000L
        val sentPayloads = mutableListOf<String>()
        val fakeNode = mockk<com.google.android.gms.wearable.Node> {
            every { id } returns "watch-node-1"
        }
        coEvery { WearNodeResolver.resolveReachableWatchNodes(any()) } returns listOf(fakeNode)
        val capturingMessageClient = mockk<MessageClient>(relaxed = true) {
            every { addListener(any()) } returns Tasks.forResult(null)
            every { removeListener(any()) } returns Tasks.forResult(true)
            every { sendMessage(any(), any(), any()) } answers {
                val path = secondArg<String>()
                val data = thirdArg<ByteArray?>()
                if (path == LiveSessionProtocol.PATH_SUBSCRIBE_LIVE) {
                    sentPayloads.add(data?.let { String(it, Charsets.UTF_8) } ?: "")
                }
                Tasks.forResult(1)
            }
        }
        every { Wearable.getMessageClient(any<Context>()) } returns capturingMessageClient

        try {
            val vm = createViewModel(
                computationDispatcher = dispatcher,
                ioDispatcher = dispatcher,
                clock = { nowMs }
            )
            vm.setScreenVisible(true)
            vm.processLiveMetrics(
                LiveMetricsPayload(nowMs, 77_000L, 1L, "00:03", "ACTIVE", mapOf("bpm" to "140"))
            )
            dispatcher.scheduler.runCurrent()
            // Initial subscribe requests backfill ("1")
            assertEquals(listOf("1"), sentPayloads)

            // Cross >15s stale threshold before next 25s renew tick
            nowMs = 120_000L
            dispatcher.scheduler.advanceTimeBy(16_000L)
            dispatcher.scheduler.runCurrent()
            assertTrue(vm.liveChartsUiState.value.isSignalStale)

            // Advance to next 25s renew tick -> must request backfill ("1") again because stale!
            dispatcher.scheduler.advanceTimeBy(10_000L)
            dispatcher.scheduler.runCurrent()
            assertTrue("Expected renew while stale to send backfill=1, got $sentPayloads", sentPayloads.size >= 2)
            assertEquals("1", sentPayloads.last())
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `keepScreenOn and isAmbientMode persist in SavedStateHandle and clearLiveTrackingData resets ambient mode`() {
        val savedState = SavedStateHandle()
        val vm1 = createViewModel(savedStateHandle = savedState)
        assertTrue(vm1.keepScreenOn.value)
        assertFalse(vm1.isAmbientMode.value)

        vm1.setKeepScreenOn(false)
        vm1.setAmbientMode(true)
        assertFalse(vm1.keepScreenOn.value)
        assertTrue(vm1.isAmbientMode.value)

        // Simulating rotation/process recreation with same SavedStateHandle preserves both flags
        val vm2 = createViewModel(savedStateHandle = savedState)
        assertFalse(vm2.keepScreenOn.value)
        assertTrue(vm2.isAmbientMode.value)

        vm2.clearLiveTrackingData()
        assertFalse("Clearing live workout must exit ambient mode", vm2.isAmbientMode.value)
    }
}
