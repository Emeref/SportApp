package com.example.sportapp.config

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.sportapp.LocalMobileTexts
import com.example.sportapp.TextsMobilePL
import com.example.sportapp.data.ExportImportManager
import com.example.sportapp.data.FakeWorkoutRepository
import com.example.sportapp.data.GpxImporter
import com.example.sportapp.data.IUserHealthRepository
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.healthconnect.HealthConnectManager
import com.example.sportapp.healthconnect.HealthDataSyncUseCase
import com.example.sportapp.presentation.activities.ActivityListScreen
import com.example.sportapp.presentation.activities.ActivityListViewModel
import com.example.sportapp.presentation.settings.HealthData
import com.example.sportapp.presentation.settings.HealthDataScreen
import com.example.sportapp.presentation.settings.HealthDataViewModel
import com.example.sportapp.presentation.settings.MobileSettingsManager
import com.example.sportapp.presentation.settings.MobileSettingsState
import com.example.sportapp.presentation.settings.SettingsScreen
import com.example.sportapp.presentation.stats.ExportSelectionDialog
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsAndDetailFeatureFlagsUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `SettingsScreen hides Strava row when isStravaEnabled is false and shows it when true`() {
        val flagsOff = AppFeatureFlags(isStravaEnabled = false, isHealthConnectEnabled = true)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalMobileTexts provides TextsMobilePL,
                LocalFeatureFlags provides flagsOff
            ) {
                SettingsScreen(
                    initialState = MobileSettingsState(),
                    onSave = {},
                    onCancel = {},
                    onNavigateToWidgetSelection = {},
                    onNavigateToWatchWidgetSelection = {},
                    onNavigateToDefinitions = {},
                    onNavigateToHealthData = {},
                    onNavigateToLanguageSelection = {},
                    onNavigateToSync = {},
                    onNavigateToStrava = {},
                    onNavigateToSupport = {}
                )
            }
        }

        composeTestRule.onNodeWithText(TextsMobilePL.SETTINGS_STRAVA).assertDoesNotExist()
        composeTestRule.onNodeWithText(TextsMobilePL.SETTINGS_HC_TITLE).assertIsDisplayed()
    }

    @Test
    fun `SettingsScreen hides entire Sync section when both Strava and Health Connect are disabled`() {
        val bothOff = AppFeatureFlags(isStravaEnabled = false, isHealthConnectEnabled = false)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalMobileTexts provides TextsMobilePL,
                LocalFeatureFlags provides bothOff
            ) {
                SettingsScreen(
                    initialState = MobileSettingsState(),
                    onSave = {},
                    onCancel = {},
                    onNavigateToWidgetSelection = {},
                    onNavigateToWatchWidgetSelection = {},
                    onNavigateToDefinitions = {},
                    onNavigateToHealthData = {},
                    onNavigateToLanguageSelection = {},
                    onNavigateToSync = {},
                    onNavigateToStrava = {},
                    onNavigateToSupport = {}
                )
            }
        }

        composeTestRule.onNodeWithText(TextsMobilePL.SETTINGS_SYNC).assertDoesNotExist()
        composeTestRule.onNodeWithText(TextsMobilePL.SETTINGS_STRAVA).assertDoesNotExist()
        composeTestRule.onNodeWithText(TextsMobilePL.SETTINGS_HC_TITLE).assertDoesNotExist()
    }

    @Test
    fun `ExportSelectionDialog hides Strava and FIT when disabled and shows enabled formats`() {
        val flags = AppFeatureFlags(
            isStravaEnabled = false,
            isHealthConnectEnabled = true,
            isExportFitEnabled = false,
            isExportGpxEnabled = true,
            isExportSaeEnabled = true
        )
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalMobileTexts provides TextsMobilePL,
                LocalFeatureFlags provides flags
            ) {
                ExportSelectionDialog(
                    isExportedToHC = false,
                    isExportedToStrava = false,
                    supportsGpx = true,
                    onDismiss = {},
                    onExport = { _, _, _, _, _ -> }
                )
            }
        }

        composeTestRule.onNodeWithText(TextsMobilePL.STR_STRAVA).assertDoesNotExist()
        composeTestRule.onNodeWithText("FIT (.fit)").assertDoesNotExist()
        composeTestRule.onNodeWithText(TextsMobilePL.STR_HEALTH_CONNECT).assertIsDisplayed()
        composeTestRule.onNodeWithText("GPX (.gpx)").assertIsDisplayed()
        composeTestRule.onNodeWithText("SAE (.sae)").assertIsDisplayed()
    }

    @Test
    fun `SettingsScreen hides Support row when support_billing flag is disabled`() {
        val flags = AppFeatureFlags(isSupportBillingEnabled = false)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalMobileTexts provides TextsMobilePL,
                LocalFeatureFlags provides flags
            ) {
                SettingsScreen(
                    initialState = MobileSettingsState(),
                    onSave = {},
                    onCancel = {},
                    onNavigateToWidgetSelection = {},
                    onNavigateToWatchWidgetSelection = {},
                    onNavigateToDefinitions = {},
                    onNavigateToHealthData = {},
                    onNavigateToLanguageSelection = {},
                    onNavigateToSync = {},
                    onNavigateToStrava = {},
                    onNavigateToSupport = {}
                )
            }
        }

        composeTestRule.onNodeWithText(TextsMobilePL.SUPPORT_TITLE).assertDoesNotExist()
    }

    @Test
    fun `SettingsScreen shows Strava row when isStravaEnabled is true`() {
        val flagsOn = AppFeatureFlags(isStravaEnabled = true, isHealthConnectEnabled = true)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalMobileTexts provides TextsMobilePL,
                LocalFeatureFlags provides flagsOn
            ) {
                SettingsScreen(
                    initialState = MobileSettingsState(),
                    onSave = {},
                    onCancel = {},
                    onNavigateToWidgetSelection = {},
                    onNavigateToWatchWidgetSelection = {},
                    onNavigateToDefinitions = {},
                    onNavigateToHealthData = {},
                    onNavigateToLanguageSelection = {},
                    onNavigateToSync = {},
                    onNavigateToStrava = {},
                    onNavigateToSupport = {}
                )
            }
        }

        composeTestRule.onNodeWithText(TextsMobilePL.SETTINGS_STRAVA).assertIsDisplayed()
    }

    @Test
    fun `ExportSelectionDialog shows Strava and FIT when enabled`() {
        val flagsOn = AppFeatureFlags(
            isStravaEnabled = true,
            isHealthConnectEnabled = true,
            isExportFitEnabled = true,
            isExportGpxEnabled = true,
            isExportSaeEnabled = true
        )
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalMobileTexts provides TextsMobilePL,
                LocalFeatureFlags provides flagsOn
            ) {
                ExportSelectionDialog(
                    isExportedToHC = false,
                    isExportedToStrava = false,
                    supportsGpx = true,
                    onDismiss = {},
                    onExport = { _, _, _, _, _ -> }
                )
            }
        }

        composeTestRule.onNodeWithText(TextsMobilePL.STR_STRAVA).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("FIT (.fit)").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `HealthDataScreen hides Health Connect sync actions when isHealthConnectEnabled is false`() {
        val hcManager = mockk<HealthConnectManager>(relaxed = true) {
            every { isAvailable() } returns true
        }
        val viewModel = HealthDataViewModel(
            healthConnectManager = hcManager,
            syncUseCase = mockk<HealthDataSyncUseCase>(relaxed = true),
            repository = mockk<IUserHealthRepository>(relaxed = true),
            featureFlagProvider = StaticFeatureFlagProvider(AppFeatureFlags(isHealthConnectEnabled = false))
        )

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalMobileTexts provides TextsMobilePL,
                LocalFeatureFlags provides AppFeatureFlags(isHealthConnectEnabled = false)
            ) {
                HealthDataScreen(
                    initialData = HealthData(),
                    onSave = {},
                    onCancel = {},
                    viewModel = viewModel
                )
            }
        }

        composeTestRule.onNodeWithText(TextsMobilePL.HC_SYNC_HEALTH_DATA).assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription(TextsMobilePL.HC_SYNC_HEALTH_DATA).assertDoesNotExist()
    }

    @Test
    fun `ActivityListScreen hides import icon, Edit button, and Compare button when corresponding flags are disabled`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fakeRepo = FakeWorkoutRepository().apply {
            workouts.value = listOf(
                WorkoutEntity(
                    id = 1L,
                    activityName = "Running",
                    startTime = 1_700_000_000_001L,
                    durationFormatted = "00:30:00",
                    durationSeconds = 1800L,
                    distanceGps = 5000.0
                ),
                WorkoutEntity(
                    id = 2L,
                    activityName = "Running",
                    startTime = 1_700_000_000_002L,
                    durationFormatted = "00:32:00",
                    durationSeconds = 1920L,
                    distanceGps = 5200.0
                )
            )
        }
        val restrictedFlags = AppFeatureFlags(
            isExportGpxEnabled = false,
            isExportSaeEnabled = false,
            isActivityTrimEnabled = false,
            isActivityCompareEnabled = false
        )
        val settingsManager = mockk<MobileSettingsManager>(relaxed = true) {
            every { settingsFlow } returns flowOf(MobileSettingsState())
        }
        val viewModel = ActivityListViewModel(
            repository = fakeRepo,
            gpxImporter = mockk<GpxImporter>(relaxed = true),
            settingsManager = settingsManager,
            exportImportManager = mockk<ExportImportManager>(relaxed = true),
            context = context,
            featureFlagProvider = StaticFeatureFlagProvider(restrictedFlags)
        )

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalMobileTexts provides TextsMobilePL,
                LocalFeatureFlags provides restrictedFlags
            ) {
                ActivityListScreen(
                    viewModel = viewModel,
                    onNavigateBack = {},
                    onNavigateToDetail = {},
                    onNavigateToTrim = {},
                    onNavigateToCompare = { _, _ -> },
                    onNavigateToSettings = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // 0 selected: import button must not exist when both GPX and SAE flags are disabled
        composeTestRule.onNodeWithContentDescription(TextsMobilePL.ACTIVITY_IMPORT_GPX).assertDoesNotExist()

        // 1 selected: Detail and Delete exist, but Edit (trim) must not exist
        viewModel.toggleSelection("1")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(TextsMobilePL.ACTIVITY_DETAIL).assertIsDisplayed()
        composeTestRule.onNodeWithText(TextsMobilePL.ACTIVITY_EDIT).assertDoesNotExist()

        // 2 selected of same sport: Compare must not exist
        viewModel.toggleSelection("2")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(TextsMobilePL.ACTIVITY_COMPARE).assertDoesNotExist()
    }

    @Test
    fun `SettingsScreen displays app version below logos`() {
        org.junit.Assert.assertTrue(
            "VERSION_NAME must match SemVer MAJOR.MINOR.PATCH, got ${com.example.sportapp.BuildConfig.VERSION_NAME}",
            com.example.sportapp.BuildConfig.VERSION_NAME.matches(Regex("""^\d+\.\d+\.\d+$"""))
        )
        org.junit.Assert.assertTrue(
            "Mobile VERSION_CODE must be in 10001..19999, got ${com.example.sportapp.BuildConfig.VERSION_CODE}",
            com.example.sportapp.BuildConfig.VERSION_CODE in 10_001..19_999
        )
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalMobileTexts provides TextsMobilePL,
                LocalFeatureFlags provides AppFeatureFlags()
            ) {
                SettingsScreen(
                    initialState = MobileSettingsState(),
                    onSave = {},
                    onCancel = {},
                    onNavigateToWidgetSelection = {},
                    onNavigateToWatchWidgetSelection = {},
                    onNavigateToDefinitions = {},
                    onNavigateToHealthData = {},
                    onNavigateToLanguageSelection = {},
                    onNavigateToSync = {},
                    onNavigateToStrava = {},
                    onNavigateToSupport = {}
                )
            }
        }

        val expectedVersionLabel = "${TextsMobilePL.SETTINGS_VERSION} ${com.example.sportapp.BuildConfig.VERSION_NAME}"
        composeTestRule.onNodeWithText(expectedVersionLabel)
            .performScrollTo()
            .assertIsDisplayed()
    }
}
