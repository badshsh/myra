/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.domain.model.ThemeMode
import com.example.navigation.LiquidGlassHopNavigationBar
import com.example.navigation.LiquidGlassNavItem
import com.example.ui.theme.MyraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LiquidGlassHopNavigationBarTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val demoItems = listOf(
        LiquidGlassNavItem("VOICE", "Voice", Icons.Rounded.GraphicEq, Icons.Outlined.GraphicEq, "nav_tab_voice"),
        LiquidGlassNavItem("CHAT", "Chat", Icons.Rounded.ChatBubble, Icons.Outlined.ChatBubbleOutline, "nav_tab_chat"),
        LiquidGlassNavItem("HISTORY", "History", Icons.Rounded.History, Icons.Outlined.History, "nav_tab_history"),
        LiquidGlassNavItem("SETTINGS", "Settings", Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_tab_settings"),
        LiquidGlassNavItem("PROFILE", "Profile", Icons.Rounded.AccountCircle, Icons.Outlined.AccountCircle, "nav_tab_profile")
    )

    @Test
    fun `liquid glass hop nav bar renders all 5 tabs and switches selection smoothly`() {
        var selectedIndex by mutableIntStateOf(0)

        composeTestRule.setContent {
            MyraTheme(themeMode = ThemeMode.DARK) {
                LiquidGlassHopNavigationBar(
                    items = demoItems,
                    selectedIndex = selectedIndex,
                    onSelectIndex = { selectedIndex = it }
                )
            }
        }

        composeTestRule.onNodeWithTag("nav_tab_voice").assertIsDisplayed().assertIsSelected()
        composeTestRule.onNodeWithTag("nav_tab_chat").assertIsDisplayed().assertIsNotSelected()
        composeTestRule.onNodeWithTag("nav_tab_history").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_tab_settings").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_tab_profile").assertIsDisplayed()

        // Tap Settings (index 3) to trigger the parabolic hop transition
        composeTestRule.onNodeWithTag("nav_tab_settings").performClick()
        composeTestRule.waitForIdle()
        assertEquals(3, selectedIndex)
        composeTestRule.onNodeWithTag("nav_tab_settings").assertIsSelected()
        composeTestRule.onNodeWithTag("nav_tab_voice").assertIsNotSelected()

        // Tap Chat (index 1) to hop back left
        composeTestRule.onNodeWithTag("nav_tab_chat").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, selectedIndex)
        composeTestRule.onNodeWithTag("nav_tab_chat").assertIsSelected()
    }
}
