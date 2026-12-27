package com.example.sportapp.presentation.permissions

import android.Manifest
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.sportapp.LocalWearTexts
import com.example.sportapp.TextsWearPL
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PermissionDeniedScreenTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `PermissionDeniedScreen renders missing GPS label and invokes all action callbacks`() {
        composeTestRule.activityRule.scenario.onActivity { activity ->
            activity.setShowWhenLocked(true)
            activity.setTurnScreenOn(true)
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        var requestClicked = false
        var settingsClicked = false
        var continueClicked = false

        composeTestRule.setContent {
            CompositionLocalProvider(LocalWearTexts provides TextsWearPL) {
                PermissionDeniedScreen(
                    missingPermissions = listOf(Manifest.permission.ACCESS_FINE_LOCATION),
                    onRequestPermissions = { requestClicked = true },
                    onOpenSettings = { settingsClicked = true },
                    onContinueWithoutSensor = { continueClicked = true }
                )
            }
        }

        composeTestRule.onNodeWithText(TextsWearPL.PERM_DENIED_TITLE).assertIsDisplayed()
        composeTestRule.onNodeWithText("GPS", substring = true).assertIsDisplayed()

        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText(TextsWearPL.PERM_REQUEST_BTN))
        composeTestRule.onNodeWithText(TextsWearPL.PERM_REQUEST_BTN).performClick()

        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText(TextsWearPL.PERM_OPEN_SETTINGS))
        composeTestRule.onNodeWithText(TextsWearPL.PERM_OPEN_SETTINGS).performClick()

        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText(TextsWearPL.PERM_CONTINUE_WITHOUT))
        composeTestRule.onNodeWithText(TextsWearPL.PERM_CONTINUE_WITHOUT).performClick()

        assertTrue(requestClicked)
        assertTrue(settingsClicked)
        assertTrue(continueClicked)
    }
}
