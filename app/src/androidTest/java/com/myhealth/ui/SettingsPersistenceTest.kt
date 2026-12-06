package com.myhealth.ui

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.myhealth.MainActivity
import com.myhealth.resources.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * PLAN P10.2: toggling "Use wallpaper colours" and changing the sleep target in Settings survives
 * an activity recreation (a configuration change, or — as used here — a fresh process read of the
 * same DataStore/Room-backed state).
 */
@RunWith(AndroidJUnit4::class)
class SettingsPersistenceTest {

    private val dynamicColorSwitchTag = "settings_dynamic_color_switch"

    @get:Rule(order = 0)
    val clearState = ClearAppStateRule()

    @get:Rule(order = 1)
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Before
    fun seedProfile() {
        testGraph().seedProfileBlocking()
        composeTestRule.activityRule.scenario.recreate()
        composeTestRule.waitForIdle()
    }

    @Test
    fun toggleWallpaperColours_andSleepTarget_persistAcrossRecreate() {
        val activity = composeTestRule.activity

        // 1) Today -> Settings Hub -> Preferences -> toggle wallpaper colours
        openSettingsSubpage(str(Res.string.settings_hub_prefs_title))
        composeTestRule.verticalScroller().performScrollToNode(hasTestTag(dynamicColorSwitchTag))
        composeTestRule.onNodeWithTag(dynamicColorSwitchTag).assertIsOff()
        composeTestRule.onNodeWithTag(dynamicColorSwitchTag).performClick()
        composeTestRule.onNodeWithTag(dynamicColorSwitchTag).assertIsOn()

        // Navigate back to Settings Hub -> Profile & Zones -> update Sleep target
        composeTestRule.onNodeWithText(str(Res.string.nav_today)).performClick()
        composeTestRule.waitForIdle()
        openSettingsSubpage(str(Res.string.settings_hub_profile_title))
        val sleepTargetLabel = str(Res.string.settings_profile_sleep_target_label)
        composeTestRule.verticalScroller().performScrollToNode(hasText(sleepTargetLabel))
        composeTestRule.onNodeWithText(sleepTargetLabel).performTextReplacement("9.5")
        composeTestRule.waitForIdle()

        // Recreate Activity in place: lands back on Profile & Zones -> Sleep target persisted
        composeTestRule.activityRule.scenario.recreate()
        composeTestRule.waitForIdle()

        composeTestRule.verticalScroller().performScrollToNode(hasText(sleepTargetLabel))
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("9.5", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        // Open Preferences again -> wallpaper colours persisted
        composeTestRule.onNodeWithText(str(Res.string.nav_today)).performClick()
        composeTestRule.waitForIdle()
        openSettingsSubpage(str(Res.string.settings_hub_prefs_title))
        composeTestRule.verticalScroller().performScrollToNode(hasTestTag(dynamicColorSwitchTag))
        composeTestRule.onNodeWithTag(dynamicColorSwitchTag).assertIsOn()
    }

    private fun openSettingsSubpage(title: String) {
        composeTestRule.onNodeWithTag("today_settings_button").performClick()
        composeTestRule.waitUntilTextExists(str(Res.string.settings_hub_profile_title))
        composeTestRule.verticalScroller().performScrollToNode(hasText(title))
        composeTestRule.onNodeWithText(title).performClick()
        composeTestRule.waitForIdle()
    }
}
