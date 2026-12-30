package com.example.sportapp.config

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.example.sportapp.data.ExportImportManager
import com.example.sportapp.data.FakeWorkoutRepository
import com.example.sportapp.data.GpxImporter
import com.example.sportapp.data.IUserHealthRepository
import com.example.sportapp.data.LapManager
import com.example.sportapp.data.SessionRepository
import com.example.sportapp.data.SyncStatusManager
import com.example.sportapp.data.db.LiveLocationDao
import com.example.sportapp.data.db.SyncMetadataDao
import com.example.sportapp.data.db.SyncMetadataEntity
import com.example.sportapp.data.db.WorkoutDao
import com.example.sportapp.data.model.BaseType
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.shouldAutoExportToHealthConnect
import com.example.sportapp.data.shouldAutoExportToStrava
import com.example.sportapp.data.strava.StravaStorage
import com.example.sportapp.data.strava.StravaSyncWorker
import com.example.sportapp.data.strava.api.StravaUploadApi
import com.example.sportapp.data.billing.BillingRepository
import com.example.sportapp.healthconnect.ExerciseExportUseCase
import com.example.sportapp.healthconnect.ExerciseSyncUseCase
import com.example.sportapp.healthconnect.HealthConnectManager
import com.example.sportapp.healthconnect.HealthConnectSyncWorker
import com.example.sportapp.healthconnect.HealthDataSyncUseCase
import com.example.sportapp.presentation.activities.ActivityListViewModel
import com.example.sportapp.presentation.activities.ExportState
import com.example.sportapp.presentation.activities.ImportState
import com.example.sportapp.presentation.home.HomeViewModel
import com.example.sportapp.presentation.settings.ExportFormat
import com.example.sportapp.presentation.settings.HealthDataViewModel
import com.example.sportapp.presentation.settings.IconManager
import com.example.sportapp.presentation.settings.MobileSettingsManager
import com.example.sportapp.presentation.settings.MobileSettingsState
import com.example.sportapp.presentation.settings.filterSyncHistoryByFlags
import com.example.sportapp.presentation.stats.ActivityDetailViewModel
import com.example.sportapp.presentation.stats.computeIsFullyExported
import com.android.billingclient.api.BillingClient
import com.google.android.gms.wearable.MessageEvent
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FeatureFlagGatingTest {

    @Test
    fun `decision table for computeIsFullyExported covers all Strava x HealthConnect flag combinations`() {
        val bothOn = AppFeatureFlags(isStravaEnabled = true, isHealthConnectEnabled = true)
        assertFalse(computeIsFullyExported(hcSessionId = null, isExportedToStrava = false, flags = bothOn))
        assertFalse(computeIsFullyExported(hcSessionId = "hc-1", isExportedToStrava = false, flags = bothOn))
        assertFalse(computeIsFullyExported(hcSessionId = null, isExportedToStrava = true, flags = bothOn))
        assertTrue(computeIsFullyExported(hcSessionId = "hc-1", isExportedToStrava = true, flags = bothOn))

        // Default release config: Strava OFF, Health Connect ON -> green badge depends solely on HC
        val stravaOffHcOn = AppFeatureFlags(isStravaEnabled = false, isHealthConnectEnabled = true)
        assertFalse(computeIsFullyExported(hcSessionId = null, isExportedToStrava = false, flags = stravaOffHcOn))
        assertFalse(computeIsFullyExported(hcSessionId = null, isExportedToStrava = true, flags = stravaOffHcOn))
        assertTrue(computeIsFullyExported(hcSessionId = "hc-1", isExportedToStrava = false, flags = stravaOffHcOn))
        assertTrue(computeIsFullyExported(hcSessionId = "hc-1", isExportedToStrava = true, flags = stravaOffHcOn))

        // Strava ON, Health Connect OFF -> green badge depends solely on Strava
        val stravaOnHcOff = AppFeatureFlags(isStravaEnabled = true, isHealthConnectEnabled = false)
        assertFalse(computeIsFullyExported(hcSessionId = "hc-1", isExportedToStrava = false, flags = stravaOnHcOff))
        assertTrue(computeIsFullyExported(hcSessionId = null, isExportedToStrava = true, flags = stravaOnHcOff))

        // Both cloud syncs OFF -> never claim "already synced"
        val bothOff = AppFeatureFlags(isStravaEnabled = false, isHealthConnectEnabled = false)
        assertFalse(computeIsFullyExported(hcSessionId = "hc-1", isExportedToStrava = true, flags = bothOff))
    }

    @Test
    fun `SyncService auto-export guards block Strava and HC even when legacy DataStore booleans are true`() {
        val stravaOff = AppFeatureFlags(isStravaEnabled = false, isHealthConnectEnabled = true)
        assertFalse(shouldAutoExportToStrava(autoExportSetting = true, flags = stravaOff))
        assertTrue(shouldAutoExportToHealthConnect(autoExportSetting = true, flags = stravaOff))

        val hcOff = AppFeatureFlags(isStravaEnabled = true, isHealthConnectEnabled = false)
        assertTrue(shouldAutoExportToStrava(autoExportSetting = true, flags = hcOff))
        assertFalse(shouldAutoExportToHealthConnect(autoExportSetting = true, flags = hcOff))
    }

    @Test
    fun `StravaSyncWorker returns immediate no-op success when Strava flag is disabled`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val workoutDao = mockk<WorkoutDao>(relaxed = true)
        val syncMetadataDao = mockk<SyncMetadataDao>(relaxed = true)
        val stravaUploadApi = mockk<StravaUploadApi>(relaxed = true)
        val stravaStorage = mockk<StravaStorage>(relaxed = true)
        val settingsManager = mockk<MobileSettingsManager>(relaxed = true)

        val worker = TestListenableWorkerBuilder<StravaSyncWorker>(context)
            .setInputData(workDataOf(StravaSyncWorker.EXTRA_WORKOUT_ID to 42L))
            .setWorkerFactory(object : androidx.work.WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: androidx.work.WorkerParameters
                ): ListenableWorker {
                    return StravaSyncWorker(
                        appContext,
                        workerParameters,
                        workoutDao,
                        syncMetadataDao,
                        stravaUploadApi,
                        stravaStorage,
                        settingsManager,
                        StaticFeatureFlagProvider(AppFeatureFlags(isStravaEnabled = false))
                    )
                }
            })
            .build()

        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.success(), result)
        coVerify(exactly = 0) { workoutDao.getWorkoutById(any()) }
        coVerify(exactly = 0) { stravaUploadApi.uploadActivity(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `filterSyncHistoryByFlags hides TO_STRAVA when Strava is disabled and HC entries when HC is disabled`() {
        val entries = listOf(
            SyncMetadataEntity("hc_1", 1L, "EXERCISE", 100L, "TO_HC", 100L, 100L),
            SyncMetadataEntity("hc_2", 2L, "EXERCISE", 200L, "FROM_HC", 200L, 200L),
            SyncMetadataEntity("strava_3", 3L, "EXERCISE", 300L, "TO_STRAVA", 300L, 0L)
        )

        val defaultFlags = AppFeatureFlags(isStravaEnabled = false, isHealthConnectEnabled = true)
        assertEquals(
            listOf("TO_HC", "FROM_HC"),
            filterSyncHistoryByFlags(entries, defaultFlags).map { it.syncDirection }
        )

        val stravaOnlyFlags = AppFeatureFlags(isStravaEnabled = true, isHealthConnectEnabled = false)
        assertEquals(
            listOf("TO_STRAVA"),
            filterSyncHistoryByFlags(entries, stravaOnlyFlags).map { it.syncDirection }
        )
    }

    @Test
    fun `IconManager forces DefaultAlias tier 0 when support_billing flag is disabled`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val billingOnManager = IconManager(
            context = context,
            featureFlagProvider = StaticFeatureFlagProvider(AppFeatureFlags(isSupportBillingEnabled = true))
        )
        assertEquals(4, billingOnManager.resolveEffectiveTier(4))

        val billingOffManager = IconManager(
            context = context,
            featureFlagProvider = StaticFeatureFlagProvider(AppFeatureFlags(isSupportBillingEnabled = false))
        )
        assertEquals(0, billingOffManager.resolveEffectiveTier(4))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `billing_test_unlock flag disables debugUnlockAllTiers and enforces real Play Billing entitlements`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val settingsState = MutableStateFlow(
            MobileSettingsState(activeIconTier = 5, testBillingUnlocked = true)
        )
        val settingsManager = mockk<MobileSettingsManager>(relaxed = true) {
            every { settingsFlow } returns settingsState
        }
        val iconManager = mockk<IconManager>(relaxed = true)
        val releaseFlags = StaticFeatureFlagProvider(
            AppFeatureFlags(
                isSupportBillingEnabled = true,
                isBillingTestUnlockEnabled = false
            )
        )
        val repository = BillingRepository(
            context = mockk<Context>(relaxed = true),
            settingsManager = settingsManager,
            iconManager = iconManager,
            autoConnect = false,
            ioDispatcher = dispatcher,
            featureFlagProvider = releaseFlags
        )
        advanceUntilIdle()

        // Persisted testBillingUnlocked must be ignored when feature.billing_test_unlock.enabled=false
        assertTrue(repository.purchasedTiers.value.isEmpty())

        // Long-press debugUnlockAllTiers() must also be a no-op
        repository.debugUnlockAllTiers()
        assertTrue(repository.purchasedTiers.value.isEmpty())

        // Empty Play Billing query resets previously test-unlocked Tier 5 icon back to Default (0)
        repository.onProductTypePurchasesLoaded(BillingClient.ProductType.INAPP, emptyList())
        repository.onProductTypePurchasesLoaded(BillingClient.ProductType.SUBS, emptyList())
        advanceUntilIdle()

        coVerify(exactly = 1) { settingsManager.updateActiveIconTier(0) }
        verify(exactly = 1) { iconManager.setActiveTier(0) }
    }

    @Test
    fun `HealthConnectSyncWorker returns immediate no-op success when Health Connect flag is disabled`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val hcManager = mockk<HealthConnectManager>(relaxed = true)
        val healthSync = mockk<HealthDataSyncUseCase>(relaxed = true)
        val exerciseSync = mockk<ExerciseSyncUseCase>(relaxed = true)
        val exerciseExport = mockk<ExerciseExportUseCase>(relaxed = true)

        val worker = TestListenableWorkerBuilder<HealthConnectSyncWorker>(context)
            .setWorkerFactory(object : androidx.work.WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: androidx.work.WorkerParameters
                ): ListenableWorker {
                    return HealthConnectSyncWorker(
                        appContext,
                        workerParameters,
                        healthSync,
                        exerciseSync,
                        exerciseExport,
                        hcManager,
                        StaticFeatureFlagProvider(AppFeatureFlags(isHealthConnectEnabled = false))
                    )
                }
            })
            .build()

        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.success(), result)
        coVerify(exactly = 0) { healthSync.sync() }
        coVerify(exactly = 0) { exerciseSync.sync() }
        coVerify(exactly = 0) { exerciseExport.exportAllUnsynced() }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `HealthDataViewModel forces isAvailable false and blocks sync calls when Health Connect flag is disabled`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val hcManager = mockk<HealthConnectManager>(relaxed = true) {
                every { isAvailable() } returns true
            }
            val syncUseCase = mockk<HealthDataSyncUseCase>(relaxed = true)
            val viewModel = HealthDataViewModel(
                healthConnectManager = hcManager,
                syncUseCase = syncUseCase,
                repository = mockk<IUserHealthRepository>(relaxed = true),
                featureFlagProvider = StaticFeatureFlagProvider(AppFeatureFlags(isHealthConnectEnabled = false))
            )

            assertFalse(viewModel.uiState.value.isAvailable)
            verify(exactly = 0) { hcManager.isAvailable() }

            var permissionCallbackCalled = false
            viewModel.onSyncClick { permissionCallbackCalled = true }
            viewModel.syncHealthData()
            advanceUntilIdle()

            assertFalse(permissionCallbackCalled)
            coVerify(exactly = 0) { hcManager.hasPermissions(any()) }
            coVerify(exactly = 0) { syncUseCase.readHealthDataFromHC() }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `ActivityDetailViewModel blocks file exports when export_sae, export_gpx, and export_fit flags are disabled`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val fakeRepo = mockk<FakeWorkoutRepository>(relaxed = true)
            val workoutDao = mockk<WorkoutDao>(relaxed = true) {
                every { getWorkoutFlowById(any()) } returns flowOf(null)
                every { getPointsFlowForWorkout(any()) } returns flowOf(emptyList())
                every { getLapsFlowForWorkout(any()) } returns flowOf(emptyList())
            }
            val settingsManager = mockk<MobileSettingsManager>(relaxed = true) {
                every { settingsFlow } returns flowOf(MobileSettingsState())
            }
            val exportImportManager = mockk<ExportImportManager>(relaxed = true)
            val disabledExportFlags = StaticFeatureFlagProvider(
                AppFeatureFlags(
                    isExportFitEnabled = false,
                    isExportGpxEnabled = false,
                    isExportSaeEnabled = false
                )
            )

            val viewModel = ActivityDetailViewModel(
                context = context,
                repository = fakeRepo,
                sessionRepository = mockk<SessionRepository>(relaxed = true),
                workoutDao = workoutDao,
                lapManager = mockk<LapManager>(relaxed = true),
                mobileSettingsManager = settingsManager,
                exerciseExportUseCase = mockk<ExerciseExportUseCase>(relaxed = true),
                exportImportManager = exportImportManager,
                healthConnectManager = mockk<HealthConnectManager>(relaxed = true),
                savedStateHandle = SavedStateHandle(mapOf("activityId" to 10L)),
                featureFlagProvider = disabledExportFlags
            )

            val targetUri = Uri.parse("content://com.example.sportapp/export/test")
            viewModel.exportToFile(useSae = true)
            viewModel.exportToFile(useSae = false)
            viewModel.exportUriToFormat(targetUri, ExportFormat.FIT)
            viewModel.exportUriToFormat(targetUri, ExportFormat.GPX)
            advanceUntilIdle()

            assertEquals(ExportState.Idle, viewModel.fileExportState.value)
            coVerify(exactly = 0) { fakeRepo.getWorkoutById(any()) }
            coVerify(exactly = 0) { exportImportManager.exportToSae(any()) }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `ActivityListViewModel blocks exportSelected, importGpx, and importSae when export_sae and export_gpx flags are disabled`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val fakeRepo = FakeWorkoutRepository()
            val gpxImporter = mockk<GpxImporter>(relaxed = true)
            val exportImportManager = mockk<ExportImportManager>(relaxed = true)
            val settingsManager = mockk<MobileSettingsManager>(relaxed = true) {
                every { settingsFlow } returns flowOf(MobileSettingsState())
            }
            val disabledFlags = StaticFeatureFlagProvider(
                AppFeatureFlags(isExportGpxEnabled = false, isExportSaeEnabled = false)
            )
            val viewModel = ActivityListViewModel(
                repository = fakeRepo,
                gpxImporter = gpxImporter,
                settingsManager = settingsManager,
                exportImportManager = exportImportManager,
                context = mockk<Context>(relaxed = true),
                featureFlagProvider = disabledFlags
            )

            val uri = Uri.parse("content://com.example.sportapp/import/test")
            val def = WorkoutDefinition(id = 1L, name = "Running", iconName = "Run", sensors = emptyList(), baseType = BaseType.RUNNING)

            viewModel.toggleSelection("1")
            viewModel.exportSelected(useSae = true)
            viewModel.exportSelected(useSae = false)
            viewModel.importGpx(uri, def)
            viewModel.importSae(uri)
            advanceUntilIdle()

            assertEquals(ExportState.Idle, viewModel.exportState.value)
            assertEquals(ImportState.Idle, viewModel.importState.value)
            coVerify(exactly = 0) { exportImportManager.exportToSae(any()) }
            coVerify(exactly = 0) { exportImportManager.importFromSae(any()) }
            verify(exactly = 0) { gpxImporter.importGpx(any(), any(), any(), any()) }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `HomeViewModel blocks startActivityOnWatch and activity_started navigation when live_tracking flag is disabled`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val liveLocationDao = mockk<LiveLocationDao>(relaxed = true)
            val viewModel = HomeViewModel(
                context = context,
                repository = FakeWorkoutRepository(),
                syncStatusManager = mockk<SyncStatusManager>(relaxed = true),
                liveLocationDao = liveLocationDao,
                settingsManager = mockk<MobileSettingsManager>(relaxed = true) {
                    every { settingsFlow } returns flowOf(MobileSettingsState())
                    every { elevationMigrationFailedReportFlow } returns flowOf(emptyList())
                },
                elevationMigrationManager = mockk(relaxed = true),
                phoneWorkoutSessionController = mockk(relaxed = true),
                mobileWorkoutSummarySyncManager = mockk(relaxed = true),
                featureFlagProvider = StaticFeatureFlagProvider(AppFeatureFlags(isLiveTrackingEnabled = false))
            )

            val def = WorkoutDefinition(id = 1L, name = "Running", iconName = "Run", sensors = emptyList(), baseType = BaseType.RUNNING)
            viewModel.startActivityOnWatch(def)

            val msg = mockk<MessageEvent>(relaxed = true) {
                every { path } returns "/activity_started"
            }
            viewModel.onMessageReceived(msg)
            advanceUntilIdle()

            coVerify(exactly = 0) { liveLocationDao.clear() }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `IconManager skips setComponentEnabledSetting when DefaultAlias is already active in default manifest state`() {
        val pm = mockk<PackageManager>(relaxed = true) {
            every { getComponentEnabledSetting(any()) } returns PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        }
        val ctx = mockk<Context>(relaxed = true) {
            every { packageManager } returns pm
            every { packageName } returns "com.example.sportapp"
        }
        val manager = IconManager(
            context = ctx,
            featureFlagProvider = StaticFeatureFlagProvider(AppFeatureFlags(isSupportBillingEnabled = false))
        )

        manager.setActiveTier(5)

        // Effective tier is 0 (DefaultAlias), and all aliases are in COMPONENT_ENABLED_STATE_DEFAULT
        // (index 0 enabled in manifest, index 1..6 disabled in manifest) -> zero PackageManager writes!
        verify(exactly = 0) { pm.setComponentEnabledSetting(any(), any(), any()) }
    }

    @Test
    fun `isEffectiveLiveChartsEnabled requires both liveTracking and liveCharts flags`() {
        assertTrue(AppFeatureFlags().isLiveChartsEnabled)
        assertTrue(AppFeatureFlags(isLiveTrackingEnabled = true, isLiveChartsEnabled = true).isEffectiveLiveChartsEnabled)
        assertFalse(AppFeatureFlags(isLiveTrackingEnabled = true, isLiveChartsEnabled = false).isEffectiveLiveChartsEnabled)
        assertFalse(AppFeatureFlags(isLiveTrackingEnabled = false, isLiveChartsEnabled = true).isEffectiveLiveChartsEnabled)
        assertFalse(AppFeatureFlags(isLiveTrackingEnabled = false, isLiveChartsEnabled = false).isEffectiveLiveChartsEnabled)
    }

    @Test
    fun `isEffectivePhoneWorkoutEnabled requires both liveTracking and phoneWorkout flags`() {
        assertTrue(AppFeatureFlags().isPhoneWorkoutEnabled)
        assertTrue(AppFeatureFlags(isLiveTrackingEnabled = true, isPhoneWorkoutEnabled = true).isEffectivePhoneWorkoutEnabled)
        assertFalse(AppFeatureFlags(isLiveTrackingEnabled = true, isPhoneWorkoutEnabled = false).isEffectivePhoneWorkoutEnabled)
        assertFalse(AppFeatureFlags(isLiveTrackingEnabled = false, isPhoneWorkoutEnabled = true).isEffectivePhoneWorkoutEnabled)
        assertFalse(AppFeatureFlags(isLiveTrackingEnabled = false, isPhoneWorkoutEnabled = false).isEffectivePhoneWorkoutEnabled)
    }
}
