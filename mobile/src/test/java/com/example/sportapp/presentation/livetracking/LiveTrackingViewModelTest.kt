package com.example.sportapp.presentation.livetracking

import android.Manifest
import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.sportapp.data.FakeWorkoutRepository
import com.example.sportapp.data.db.LiveLocationDao
import com.example.sportapp.data.model.BaseType
import com.example.sportapp.data.model.SensorConfig
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.presentation.settings.MobileSettingsManager
import com.example.sportapp.presentation.settings.MobileSettingsState
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveTrackingViewModelTest {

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
            val vm = LiveTrackingViewModel(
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
            val vm = LiveTrackingViewModel(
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
        io.mockk.mockkObject(com.example.sportapp.data.WearNodeResolver)
        io.mockk.mockkStatic(com.google.android.gms.wearable.Wearable::class)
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
            val vm = LiveTrackingViewModel(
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
            io.mockk.unmockkObject(com.example.sportapp.data.WearNodeResolver)
            io.mockk.unmockkStatic(com.google.android.gms.wearable.Wearable::class)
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
        io.mockk.mockkObject(com.example.sportapp.data.WearNodeResolver)
        io.mockk.mockkStatic(com.google.android.gms.wearable.Wearable::class)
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
            val vm = LiveTrackingViewModel(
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
            io.mockk.unmockkObject(com.example.sportapp.data.WearNodeResolver)
            io.mockk.unmockkStatic(com.google.android.gms.wearable.Wearable::class)
            Dispatchers.resetMain()
        }
    }
}
