/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.example.domain.model.ThemeMode
import com.example.onboarding.StepVoiceSelection
import com.example.settings.VoiceOptionPreviewCard
import com.example.settings.VoicePreviewErrorBanner
import com.example.ui.theme.MyraTheme
import com.example.voice.selection.VoiceCatalog
import com.example.voice.selection.VoiceCategory
import com.example.voice.selection.VoicePreviewState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VoicePreviewUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `voice preview card supports long names badges clickable loading cancel playing stop and visible error banner`() {
        val longVoice = VoiceCatalog.maleVoices.first { it.displayName == "Zubenelgenubi" }
        var isLoading by mutableStateOf(false)
        var isPlaying by mutableStateOf(false)
        var errorMsg by mutableStateOf<String?>("Unable to preview Zubenelgenubi right now.")
        var previewClicks = 0
        var dismissed = false

        composeTestRule.setContent {
            MyraTheme(themeMode = ThemeMode.LIGHT) {
                Column(modifier = Modifier.width(340.dp)) {
                    errorMsg?.let { msg ->
                        VoicePreviewErrorBanner(
                            message = msg,
                            onDismiss = {
                                dismissed = true
                                errorMsg = null
                            }
                        )
                    }
                    VoiceOptionPreviewCard(
                        voice = longVoice,
                        selected = true,
                        isLoading = isLoading,
                        isPlaying = isPlaying,
                        inlineError = errorMsg,
                        onSelect = {},
                        onPreviewClick = { previewClicks += 1 }
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Zubenelgenubi").assertIsDisplayed()
        composeTestRule.onNodeWithText("FREE").assertIsDisplayed()
        composeTestRule.onNodeWithText("WARM").assertIsDisplayed()
        composeTestRule.onNodeWithText("Preview").assertIsDisplayed()
        composeTestRule.onNodeWithTag("preview_${longVoice.id}").performClick()
        assertEquals(1, previewClicks)

        // Loading state MUST remain clickable with Stop label (no untappable spinner jump)
        isLoading = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("preview_${longVoice.id}").assertIsDisplayed().performClick()
        assertEquals(2, previewClicks)

        // Playing state shows Stop
        isLoading = false
        isPlaying = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Stop").assertIsDisplayed()

        // Error banner dismiss works
        composeTestRule.onNodeWithContentDescription("Dismiss preview error").performClick()
        assertTrue(dismissed)
    }

    @Test
    fun `onboarding voice selection displays error banner above list and clickable loading stop button`() {
        val voice = VoiceCatalog.femaleVoices.first()
        var previewTapped = 0
        var errorCleared = false

        composeTestRule.setContent {
            MyraTheme(themeMode = ThemeMode.LIGHT) {
                StepVoiceSelection(
                    category = VoiceCategory.FEMALE,
                    selectedVoice = voice,
                    previewState = VoicePreviewState(
                        activeVoiceId = voice.id,
                        isLoading = true,
                        errorMessage = "Network busy"
                    ),
                    onCategorySelect = {},
                    onVoiceSelect = {},
                    onPreviewVoice = { previewTapped += 1 },
                    onClearPreviewError = { errorCleared = true }
                )
            }
        }

        composeTestRule.onNodeWithTag("onboarding_voice_preview_error").assertIsDisplayed()
        composeTestRule.onNodeWithTag("onboarding_preview_${voice.id}")
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, previewTapped)

        composeTestRule.onNodeWithContentDescription("Dismiss preview error").performClick()
        assertTrue(errorCleared)
    }
}
