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
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.example.core.UiState
import com.example.domain.model.AppSettings
import com.example.domain.model.Conversation
import com.example.domain.model.ThemeMode
import com.example.navigation.MyraNavigationSidebar
import com.example.settings.SettingsSection
import com.example.ui.theme.MyraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MyraSidebarTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `sidebar renders new chat, searchable history, and more tools actions`() {
        var newChatClicked = false
        var selectedConvId: String? = null
        var openedHistory = false
        var openedVoice = false
        var openedSection: SettingsSection? = null
        var openedTolbd = false
        var toggledTheme: ThemeMode? = null

        val conversations = listOf(
            Conversation(
                id = "conv-text-1",
                title = "Compose Sidebar Architecture",
                modelName = "gemini-3.1-flash-lite"
            ),
            Conversation(
                id = "conv-voice-2",
                title = "Voice Session · Morning Briefing",
                modelName = "gemini-2.5-flash-native-audio-preview-12-2025"
            )
        )

        composeTestRule.setContent {
            MyraTheme(themeMode = ThemeMode.LIGHT) {
                MyraNavigationSidebar(
                    userName = "Sabbir Khan",
                    userEmail = "hr019553@gmail.com",
                    photoUrl = null,
                    isGuest = false,
                    settings = AppSettings(),
                    conversationsState = UiState.Success(conversations),
                    activeConversationId = "conv-text-1",
                    isVoiceConnected = false,
                    isOrbOverlayVisible = false,
                    onClose = {},
                    onNewChat = { newChatClicked = true },
                    onSelectConversation = { selectedConvId = it.id },
                    onOpenFullHistory = { openedHistory = true },
                    onOpenVoiceLive = { openedVoice = true },
                    onOpenProfile = {},
                    onOpenAllSettings = {},
                    onOpenSettingsSection = { openedSection = it },
                    onOpenAboutTolbd = { openedTolbd = true },
                    onToggleTheme = { toggledTheme = it }
                )
            }
        }

        // Verify New Chat button works
        composeTestRule.onNodeWithTag("sidebar_new_chat_button").assertIsDisplayed().performClick()
        assertTrue(newChatClicked)

        val listNode = composeTestRule.onNodeWithTag("sidebar_content_list")

        // Scroll to and verify both conversations are rendered
        listNode.performScrollToNode(hasTestTag("sidebar_conversation_conv-text-1"))
        composeTestRule.onNodeWithTag("sidebar_conversation_conv-text-1").assertIsDisplayed()

        listNode.performScrollToNode(hasTestTag("sidebar_conversation_conv-voice-2"))
        composeTestRule.onNodeWithTag("sidebar_conversation_conv-voice-2").assertIsDisplayed()

        // Filter to Voice only -> hides text chat, keeps voice chat
        listNode.performScrollToNode(hasTestTag("sidebar_filter_voice"))
        composeTestRule.onNodeWithTag("sidebar_filter_voice").performClick()
        listNode.performScrollToNode(hasTestTag("sidebar_conversation_conv-voice-2"))
        composeTestRule.onNodeWithTag("sidebar_conversation_conv-voice-2").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sidebar_conversation_conv-text-1").assertDoesNotExist()

        // Back to All and search
        listNode.performScrollToNode(hasTestTag("sidebar_filter_all"))
        composeTestRule.onNodeWithTag("sidebar_filter_all").performClick()
        listNode.performScrollToNode(hasTestTag("sidebar_history_search_input"))
        composeTestRule.onNodeWithTag("sidebar_history_search_input").performTextInput("Architecture")
        listNode.performScrollToNode(hasTestTag("sidebar_conversation_conv-text-1"))
        composeTestRule.onNodeWithTag("sidebar_conversation_conv-text-1").performClick()
        assertEquals("conv-text-1", selectedConvId)

        // Open See All History
        listNode.performScrollToNode(hasTestTag("sidebar_see_all_history_button"))
        composeTestRule.onNodeWithTag("sidebar_see_all_history_button").performClick()
        assertTrue(openedHistory)

        // Scroll to Explore & More items and verify callbacks
        listNode.performScrollToNode(hasTestTag("sidebar_more_voice"))
        composeTestRule.onNodeWithTag("sidebar_more_voice").performClick()
        assertTrue(openedVoice)

        listNode.performScrollToNode(hasTestTag("sidebar_more_wake_word"))
        composeTestRule.onNodeWithTag("sidebar_more_wake_word").performClick()
        assertEquals(SettingsSection.WAKE_WORD, openedSection)

        listNode.performScrollToNode(hasTestTag("sidebar_more_background_monitor"))
        composeTestRule.onNodeWithTag("sidebar_more_background_monitor").performClick()
        assertEquals(SettingsSection.BACKGROUND_MONITORING, openedSection)

        listNode.performScrollToNode(hasTestTag("sidebar_more_about_tolbd"))
        composeTestRule.onNodeWithTag("sidebar_more_about_tolbd").performClick()
        assertTrue(openedTolbd)

        // Theme toggle pill in footer
        composeTestRule.onNodeWithTag("sidebar_theme_toggle_chip").performClick()
        assertEquals(ThemeMode.DARK, toggledTheme)
    }

    @Test
    fun `sidebar renders active conversation badge and filter chips in dark theme`() {
        val conversations = listOf(
            Conversation(
                id = "conv-active-1",
                title = "cat image banao",
                modelName = "gemini-3.1-flash-lite"
            )
        )

        composeTestRule.setContent {
            MyraTheme(themeMode = ThemeMode.DARK) {
                MyraNavigationSidebar(
                    userName = "Sabbir Khan",
                    userEmail = "hr019553@gmail.com",
                    photoUrl = null,
                    isGuest = false,
                    settings = AppSettings(themeMode = ThemeMode.DARK),
                    conversationsState = UiState.Success(conversations),
                    activeConversationId = "conv-active-1",
                    isVoiceConnected = true,
                    isOrbOverlayVisible = false,
                    onClose = {},
                    onNewChat = {},
                    onSelectConversation = {},
                    onOpenFullHistory = {},
                    onOpenVoiceLive = {},
                    onOpenProfile = {},
                    onOpenAllSettings = {},
                    onOpenSettingsSection = {},
                    onOpenAboutTolbd = {},
                    onToggleTheme = {}
                )
            }
        }

        val listNode = composeTestRule.onNodeWithTag("sidebar_content_list")
        listNode.performScrollToNode(hasTestTag("sidebar_filter_all"))
        composeTestRule.onNodeWithTag("sidebar_filter_all").assertIsDisplayed()
        listNode.performScrollToNode(hasTestTag("sidebar_conversation_conv-active-1"))
        composeTestRule.onNodeWithTag("sidebar_conversation_conv-active-1").assertIsDisplayed()
    }

    @Test
    fun `sidebar section titles align strictly with menu icon left edge while highlight extends outward`() {
        val conversations = listOf(
            Conversation(
                id = "conv-align-1",
                title = "Optical Grid Check",
                modelName = "gemini-3.1-flash-lite"
            )
        )

        composeTestRule.setContent {
            MyraTheme(themeMode = ThemeMode.LIGHT) {
                MyraNavigationSidebar(
                    userName = "Sabbir Khan",
                    userEmail = "hr019553@gmail.com",
                    photoUrl = null,
                    isGuest = false,
                    settings = AppSettings(),
                    conversationsState = UiState.Success(conversations),
                    activeConversationId = "conv-align-1",
                    isVoiceConnected = false,
                    isOrbOverlayVisible = false,
                    onClose = {},
                    onNewChat = {},
                    onSelectConversation = {},
                    onOpenFullHistory = {},
                    onOpenVoiceLive = {},
                    onOpenProfile = {},
                    onOpenAllSettings = {},
                    onOpenSettingsSection = {},
                    onOpenAboutTolbd = {},
                    onToggleTheme = {}
                )
            }
        }

        val listNode = composeTestRule.onNodeWithTag("sidebar_content_list")

        // Verify Workspace group title aligns to Voice Live Mode icon left edge (0 px offset)
        listNode.performScrollToNode(hasTestTag("sidebar_section_workspace"))
        val workspaceTitleLeft = composeTestRule
            .onNodeWithTag("sidebar_section_workspace", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.left
        val voiceRowLeft = composeTestRule
            .onNodeWithTag("sidebar_more_voice", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.left
        val voiceIconLeft = composeTestRule
            .onNodeWithTag("sidebar_icon_voice", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.left

        assertEquals(voiceIconLeft, workspaceTitleLeft, 0.5f)
        assertTrue(voiceRowLeft < voiceIconLeft)

        // Verify Chat History group title aligns to conversation icon left edge (0 px offset)
        // and the active highlight box extends outward past the icon edge
        listNode.performScrollToNode(hasTestTag("sidebar_section_history"))
        val historyTitleLeft = composeTestRule
            .onNodeWithTag("sidebar_section_history", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.left
        listNode.performScrollToNode(hasTestTag("sidebar_conversation_conv-align-1"))
        val activeHighlightLeft = composeTestRule
            .onNodeWithTag("sidebar_conversation_conv-align-1", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.left
        val activeIconLeft = composeTestRule
            .onNodeWithTag("sidebar_conversation_icon_conv-align-1", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.left

        assertEquals(activeIconLeft, historyTitleLeft, 0.5f)
        assertTrue(activeHighlightLeft < activeIconLeft)
    }
}
