package com.example.sportapp.presentation.stats

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.sportapp.LocalMobileTexts
import com.example.sportapp.TextsMobilePL
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.presentation.settings.WidgetItem
import com.patrykandpatrick.vico.core.entry.ChartEntryModelProducer
import org.junit.Rule
import org.junit.Test

class OverallStatsScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val sampleWidgets = listOf(
        WidgetItem("calories", "Kalorie", true),
        WidgetItem("steps", "Kroki", true)
    )

    @Test
    fun overallStatsContent_hidesNoDataMessage_whenStatsAreEmpty() {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalMobileTexts provides TextsMobilePL) {
                OverallStatsContent(
                    stats = emptyMap(),
                    widgets = sampleWidgets,
                    charts = sampleWidgets,
                    activityTypes = emptyList(),
                    selectedTypes = null,
                    startDate = null,
                    endDate = null,
                    chartProducers = emptyMap(),
                    chartMaxValues = emptyMap(),
                    activeIconTier = 0,
                    onTypeToggle = {},
                    onToggleAllTypes = {},
                    onDateRangeSelected = { _, _ -> },
                    onNavigateBack = {},
                    onNavigateToOptions = {}
                )
            }
        }

        composeTestRule.onNodeWithText(TextsMobilePL.STATS_ALL_TYPES).assertIsDisplayed()
        composeTestRule.onNodeWithText(TextsMobilePL.STATS_NO_DATA).assertDoesNotExist()
    }

    @Test
    fun overallStatsContent_showsEmptyDataMessage_whenRawDataIsEmpty() {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalMobileTexts provides TextsMobilePL) {
                OverallStatsContent(
                    stats = mapOf("raw_data" to emptyList<WorkoutEntity>()),
                    widgets = sampleWidgets,
                    charts = sampleWidgets,
                    activityTypes = emptyList(),
                    selectedTypes = null,
                    startDate = null,
                    endDate = null,
                    chartProducers = emptyMap(),
                    chartMaxValues = emptyMap(),
                    activeIconTier = 0,
                    onTypeToggle = {},
                    onToggleAllTypes = {},
                    onDateRangeSelected = { _, _ -> },
                    onNavigateBack = {},
                    onNavigateToOptions = {}
                )
            }
        }

        composeTestRule.onNodeWithText(TextsMobilePL.STATS_NO_DATA).assertIsDisplayed()
    }

    @Test
    fun overallStatsContent_showsCharts_whenDataIsAvailable() {
        val testRawData = listOf(
            WorkoutEntity(
                activityName = "Bieganie",
                startTime = System.currentTimeMillis(),
                durationFormatted = "00:10:00",
                steps = 1000,
                distanceSteps = 700.0,
                distanceGps = 800.0,
                avgSpeedSteps = 4.0,
                avgSpeedGps = 4.5,
                totalAscent = 0.0,
                totalDescent = 0.0,
                avgBpm = 120.0,
                maxBpm = 140,
                totalCalories = 100.0,
                maxCalorieMin = 10.0,
                durationSeconds = 600
            )
        )
        val producers = mapOf("calories" to ChartEntryModelProducer())

        composeTestRule.setContent {
            CompositionLocalProvider(LocalMobileTexts provides TextsMobilePL) {
                OverallStatsContent(
                    stats = mapOf("raw_data" to testRawData),
                    widgets = sampleWidgets,
                    charts = sampleWidgets,
                    activityTypes = listOf("Bieganie"),
                    selectedTypes = null,
                    startDate = null,
                    endDate = null,
                    chartProducers = producers,
                    chartMaxValues = mapOf("calories" to 200.0),
                    activeIconTier = 0,
                    onTypeToggle = {},
                    onToggleAllTypes = {},
                    onDateRangeSelected = { _, _ -> },
                    onNavigateBack = {},
                    onNavigateToOptions = {}
                )
            }
        }

        composeTestRule.onNodeWithText(TextsMobilePL.STATS_TREND_CHARTS).assertIsDisplayed()
        composeTestRule.onAllNodesWithText(TextsMobilePL.WIDGET_CALORIES).onFirst().assertIsDisplayed()
    }

    @Test
    fun filterSection_displaysSelectedType() {
        val selectedType = "Rower"

        composeTestRule.setContent {
            CompositionLocalProvider(LocalMobileTexts provides TextsMobilePL) {
                OverallStatsContent(
                    stats = emptyMap(),
                    widgets = emptyList(),
                    charts = emptyList(),
                    activityTypes = listOf("Rower", "Spacer"),
                    selectedTypes = setOf(selectedType),
                    startDate = null,
                    endDate = null,
                    chartProducers = emptyMap(),
                    chartMaxValues = emptyMap(),
                    activeIconTier = 0,
                    onTypeToggle = {},
                    onToggleAllTypes = {},
                    onDateRangeSelected = { _, _ -> },
                    onNavigateBack = {},
                    onNavigateToOptions = {}
                )
            }
        }

        composeTestRule.onNodeWithText(selectedType).assertIsDisplayed()
    }
}
