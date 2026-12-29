package com.example.sportapp.presentation.settings

import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.sportapp.BuildConfig
import com.example.sportapp.LocalWearTexts
import com.example.sportapp.TextsWearPL
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WearSettingsVersionUiTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `SettingsScreen displays app version label at bottom of list`() {
        composeTestRule.activityRule.scenario.onActivity { activity ->
            activity.setShowWhenLocked(true)
            activity.setTurnScreenOn(true)
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        assertTrue(
            "VERSION_NAME must match SemVer MAJOR.MINOR.PATCH, got ${BuildConfig.VERSION_NAME}",
            BuildConfig.VERSION_NAME.matches(Regex("""^\d+\.\d+\.\d+$"""))
        )
        assertTrue(
            "Wear VERSION_CODE must be in 20001..29999, got ${BuildConfig.VERSION_CODE}",
            BuildConfig.VERSION_CODE in 20_001..29_999
        )
        composeTestRule.setContent {
            CompositionLocalProvider(LocalWearTexts provides TextsWearPL) {
                SettingsScreen(
                    navController = rememberNavController(),
                    currentClockColor = Color.White,
                    currentScreenBehavior = ScreenBehavior.AMBIENT,
                    currentLanguage = AppLanguage.POLISH
                )
            }
        }

        val expectedVersionLabel = "${TextsWearPL.SETTINGS_VERSION} ${BuildConfig.VERSION_NAME}"
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText(expectedVersionLabel))
        composeTestRule.onNodeWithText(expectedVersionLabel).assertIsDisplayed()
    }
}
