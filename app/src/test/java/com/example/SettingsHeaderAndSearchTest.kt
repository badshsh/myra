/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.example.domain.model.AppSettings
import com.example.domain.model.ThemeMode
import com.example.settings.SettingsHubContent
import com.example.settings.SettingsSection
import com.example.ui.theme.MyraTheme
import com.example.voice.wakeword.WakeListenerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SettingsHeaderAndSearchTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `settings header and floating search bar stay pinned while scrolling and filter settings`() {
        var openedSection: SettingsSection? = null
        var openedSidebar = false

        composeTestRule.setContent {
            MyraTheme(themeMode = ThemeMode.LIGHT) {
                SettingsHubContent(
                    isGuest = false,
                    profile = null,
                    settings = AppSettings(),
                    wakeEnrolled = true,
                    wakeListenerState = WakeListenerState.ARMED,
                    isOrbOverlayVisible = false,
                    onOpenSection = { openedSection = it },
                    onOpenSidebar = { openedSidebar = true }
                )
            }
        }

        // Pinned Settings header & floating search bar render initially
        composeTestRule.onNodeWithTag("settings_pinned_header").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_floating_search_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_search_input").assertIsDisplayed()

        // Scroll to bottom of settings list
        composeTestRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_about"))
        composeTestRule.onNodeWithTag("settings_about").performScrollTo().assertIsDisplayed()

        // Header and floating search bar MUST remain pinned and visible after scrolling
        composeTestRule.onNodeWithTag("settings_pinned_header").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_floating_search_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_search_input").assertIsDisplayed()

        // Sidebar button in pinned header works
        composeTestRule.onNodeWithTag("settings_open_sidebar_button").performClick()
        assertTrue(openedSidebar)

        // Filtering via pinned floating search bar shows matching entry + match count badge
        composeTestRule.onNodeWithTag("settings_search_input").performTextInput("Background")
        composeTestRule.onNodeWithText("1 found").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_background_monitoring").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_appearance").assertDoesNotExist()

        composeTestRule.onNodeWithTag("settings_background_monitoring").performClick()
        assertEquals(SettingsSection.BACKGROUND_MONITORING, openedSection)

        // Clear search button restores all items
        composeTestRule.onNodeWithTag("settings_clear_search_button").performClick()
        composeTestRule.onNodeWithTag("settings_wake_word").assertIsDisplayed()

        // Search for API Keys menu entry and open it
        composeTestRule.onNodeWithTag("settings_search_input").performTextInput("API")
        composeTestRule.onNodeWithTag("settings_api_keys").assertIsDisplayed().performClick()
        assertEquals(SettingsSection.API_KEYS, openedSection)

        // Search for Call for you menu entry and open it
        composeTestRule.onNodeWithTag("settings_clear_search_button").performClick()
        composeTestRule.onNodeWithTag("settings_search_input").performTextInput("Call")
        composeTestRule.onNodeWithTag("settings_call_for_you").assertIsDisplayed().performClick()
        assertEquals(SettingsSection.CALL_FOR_YOU, openedSection)
    }
}
