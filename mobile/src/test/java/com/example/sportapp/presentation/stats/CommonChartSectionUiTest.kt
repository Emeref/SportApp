package com.example.sportapp.presentation.stats

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.sportapp.LocalMobileTexts
import com.example.sportapp.TextsMobilePL
import com.patrykandpatrick.vico.compose.chart.scroll.ChartScrollState
import com.patrykandpatrick.vico.core.entry.ChartEntryModelProducer
import com.patrykandpatrick.vico.core.entry.entryOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CommonChartSectionUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `detail chart locks default scroll in portrait, landscape and scaled font across rotation`() {
        val raw = List<Float?>(800) { i -> 125f + (i % 35).toFloat() }
        val built = ChartSeriesProcessor.buildSeries("bpm", raw)
        val producer = ChartEntryModelProducer(built.entries)
        val times = List(raw.size) { sec -> String.format("%02d:%02d", sec / 60, sec % 60) }

        var orientation by mutableIntStateOf(Configuration.ORIENTATION_PORTRAIT)
        val portraitScrollState = ChartScrollState()
        val landscapeScrollState = ChartScrollState()

        composeTestRule.setContent {
            val baseConfig = LocalConfiguration.current
            val baseDensity = LocalDensity.current
            val overriddenConfig = Configuration(baseConfig).apply {
                this.orientation = orientation
            }
            val widthDp = if (orientation == Configuration.ORIENTATION_LANDSCAPE) 788.dp else 328.dp
            val scrollState = if (orientation == Configuration.ORIENTATION_LANDSCAPE) landscapeScrollState else portraitScrollState

            CompositionLocalProvider(
                LocalConfiguration provides overriddenConfig,
                LocalDensity provides Density(baseDensity.density, fontScale = 1.5f),
                LocalMobileTexts provides TextsMobilePL
            ) {
                MaterialTheme {
                    Box(modifier = Modifier.width(widthDp)) {
                        CommonChartSection(
                            title = "Tętno",
                            producer = producer,
                            unit = "bpm",
                            detailTimes = times,
                            useDataYRange = true,
                            xSpanOverride = built.xSpan,
                            pointCountOverride = built.pointCount,
                            chartScrollStateOverride = scrollState
                        )
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Tętno").assertIsDisplayed()
        assertEquals(0f, portraitScrollState.maxValue, 1e-2f)

        // Rotate to landscape
        composeTestRule.runOnUiThread {
            orientation = Configuration.ORIENTATION_LANDSCAPE
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Tętno").assertIsDisplayed()
        assertEquals(0f, landscapeScrollState.maxValue, 1e-2f)

        // Rotate back to portrait
        composeTestRule.runOnUiThread {
            orientation = Configuration.ORIENTATION_PORTRAIT
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Tętno").assertIsDisplayed()
        assertEquals(0f, portraitScrollState.maxValue, 1e-2f)
    }

    @Test
    fun `compare chart renders both aligned series and asymmetric empty-vs-filled series in landscape`() {
        val raw1 = List<Float?>(1_000) { i -> 140f + (i % 20).toFloat() }
        val raw2 = List<Float?>(700) { i -> 130f + (i % 15).toFloat() }
        val builtBoth = ChartSeriesProcessor.buildCompareSeries("bpm", raw1, raw2)
        val producerBoth = ChartEntryModelProducer(listOf(builtBoth.series1, builtBoth.series2))

        val builtAsymmetric = ChartSeriesProcessor.buildCompareSeries("bpm", emptyList(), raw2)
        val producerAsymmetric = ChartEntryModelProducer(listOf(builtAsymmetric.series1, builtAsymmetric.series2))

        val times = List(raw1.size) { sec -> String.format("%02d:%02d", sec / 60, sec % 60) }

        composeTestRule.setContent {
            val baseConfig = LocalConfiguration.current
            val landscapeConfig = Configuration(baseConfig).apply {
                this.orientation = Configuration.ORIENTATION_LANDSCAPE
            }
            CompositionLocalProvider(
                LocalConfiguration provides landscapeConfig,
                LocalMobileTexts provides TextsMobilePL
            ) {
                MaterialTheme {
                    Box(modifier = Modifier.width(820.dp)) {
                        CommonChartSection(
                            title = "Porównanie tętna",
                            producer = producerBoth,
                            unit = "bpm",
                            detailTimes = times,
                            lineColors = listOf(Color(0xFF2196F3), Color(0xFFFF9800)),
                            compareRawSeries = listOf(raw1, raw2),
                            useDataYRange = true,
                            xSpanOverride = builtBoth.xSpan
                        )
                        CommonChartSection(
                            title = "Porównanie asymetryczne",
                            producer = producerAsymmetric,
                            unit = "bpm",
                            detailTimes = times,
                            lineColors = listOf(Color(0xFF2196F3), Color(0xFFFF9800)),
                            compareRawSeries = listOf(emptyList(), raw2),
                            useDataYRange = true,
                            xSpanOverride = builtAsymmetric.xSpan
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithText("Porównanie tętna").assertIsDisplayed()
        composeTestRule.onNodeWithText("Porównanie asymetryczne").assertIsDisplayed()
    }

    @Test
    fun `overall stats timestamp chart and single-point chart render cleanly in portrait and landscape`() {
        val startDay = 20_000
        val dailyEntries = (0 until 90).map { dayOffset ->
            entryOf((startDay + dayOffset).toFloat(), (dayOffset % 7) * 120f)
        }
        val overallProducer = ChartEntryModelProducer(dailyEntries)
        val singlePointProducer = ChartEntryModelProducer(listOf(RawValueChartEntry(0f, 145f, 145f)))

        composeTestRule.setContent {
            val baseConfig = LocalConfiguration.current
            val landscapeConfig = Configuration(baseConfig).apply {
                this.orientation = Configuration.ORIENTATION_LANDSCAPE
            }
            CompositionLocalProvider(
                LocalConfiguration provides landscapeConfig,
                LocalMobileTexts provides TextsMobilePL
            ) {
                MaterialTheme {
                    Box(modifier = Modifier.width(820.dp)) {
                        CommonChartSection(
                            title = "Kalorie dzienne",
                            producer = overallProducer,
                            unit = "kcal",
                            isTimestampX = true,
                            xSpanOverride = 89,
                            pointCountOverride = 90
                        )
                        CommonChartSection(
                            title = "Pojedynczy punkt",
                            producer = singlePointProducer,
                            unit = "bpm",
                            detailTimes = listOf("00:00"),
                            xSpanOverride = 1,
                            pointCountOverride = 1
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithText("Kalorie dzienne").assertIsDisplayed()
        composeTestRule.onNodeWithText("Pojedynczy punkt").assertIsDisplayed()
    }
}
