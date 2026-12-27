package com.example.sportapp.presentation.activities

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.sportapp.LocalMobileTexts
import com.example.sportapp.TextsMobileDE
import com.example.sportapp.TextsMobilePL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FilterDialogUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `FilterDialog shows single reset button and pinned action footer`() {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalMobileTexts provides TextsMobilePL) {
                FilterDialog(
                    initialFilters = ActivityFilters(),
                    onDismiss = {},
                    onApply = {}
                )
            }
        }

        composeTestRule.onAllNodesWithText(TextsMobilePL.FILTER_RESET).assertCountEquals(1)
        composeTestRule.onNodeWithText(TextsMobilePL.FILTER_RESET).assertIsDisplayed()
        composeTestRule.onNodeWithText(TextsMobilePL.SETTINGS_CANCEL).assertIsDisplayed()
        composeTestRule.onNodeWithText(TextsMobilePL.FILTER_APPLY).assertIsDisplayed()
    }

    @Test
    fun `FilterDialog reset button clears initial filters before apply`() {
        var appliedFilters: ActivityFilters? = null

        composeTestRule.setContent {
            CompositionLocalProvider(LocalMobileTexts provides TextsMobilePL) {
                FilterDialog(
                    initialFilters = ActivityFilters(
                        minCalories = 200.0,
                        maxCalories = 800.0,
                        minDurationMinutes = 30.0
                    ),
                    onDismiss = {},
                    onApply = { appliedFilters = it }
                )
            }
        }

        composeTestRule.onNodeWithText(TextsMobilePL.FILTER_RESET).performClick()
        composeTestRule.onNodeWithText(TextsMobilePL.FILTER_APPLY).performClick()

        assertNotNull(appliedFilters)
        assertEquals(ActivityFilters(), appliedFilters)
    }

    @Test
    fun `FilterDialog renders German footer buttons cleanly`() {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalMobileTexts provides TextsMobileDE) {
                FilterDialog(
                    initialFilters = ActivityFilters(),
                    onDismiss = {},
                    onApply = {}
                )
            }
        }

        composeTestRule.onAllNodesWithText(TextsMobileDE.FILTER_RESET).assertCountEquals(1)
        composeTestRule.onNodeWithText(TextsMobileDE.FILTER_RESET).assertIsDisplayed()
        composeTestRule.onNodeWithText(TextsMobileDE.SETTINGS_CANCEL).assertIsDisplayed()
        composeTestRule.onNodeWithText(TextsMobileDE.FILTER_APPLY).assertIsDisplayed()
    }
}
