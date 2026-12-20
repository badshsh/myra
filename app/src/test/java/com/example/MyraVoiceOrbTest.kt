package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.example.domain.model.OrbState
import com.example.domain.model.ThemeMode
import com.example.ui.theme.MyraTheme
import com.example.voice.MyraVoiceOrb
import com.example.voice.wakeword.WakeListenerState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MyraVoiceOrbTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun orbHandlesClickAndExposesAccessibilityInSpeakingState() {
        var clicks = 0
        composeRule.setContent {
            MyraTheme(themeMode = ThemeMode.DARK) {
                MyraVoiceOrb(
                    orbState = OrbState.SPEAKING,
                    audioLevel = 0.72f,
                    onClick = { clicks++ },
                    size = 196.dp,
                    showLabel = true
                )
            }
        }

        val orb = composeRule.onNodeWithTag("myra_voice_orb")
        orb.assertContentDescriptionEquals("MYRA Voice Orb: ${OrbState.SPEAKING.label}")
        orb.performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun orbRendersWakeArmedStateInLightTheme() {
        composeRule.setContent {
            MyraTheme(themeMode = ThemeMode.LIGHT) {
                MyraVoiceOrb(
                    orbState = OrbState.IDLE,
                    audioLevel = 0f,
                    onClick = {},
                    size = 186.dp,
                    showLabel = false,
                    wakeListenerState = WakeListenerState.ARMED
                )
            }
        }

        composeRule.onNodeWithTag("myra_voice_orb")
            .assertContentDescriptionEquals("MYRA Voice Orb: Wake Word Armed")
    }

    @Test
    fun orbTransitionsAcrossAllStatesThemesAndAudioLevels() {
        composeRule.mainClock.autoAdvance = false
        var currentState by mutableStateOf(OrbState.IDLE)
        var currentLevel by mutableFloatStateOf(0f)
        var currentTheme by mutableStateOf(ThemeMode.DARK)
        var currentLabel by mutableStateOf(true)

        composeRule.setContent {
            MyraTheme(themeMode = currentTheme) {
                MyraVoiceOrb(
                    orbState = currentState,
                    audioLevel = currentLevel,
                    onClick = {},
                    size = 132.dp,
                    showLabel = currentLabel
                )
            }
        }

        OrbState.entries.forEachIndexed { idx, state ->
            composeRule.runOnIdle {
                currentState = state
                currentLevel = when (idx % 3) {
                    0 -> 0f
                    1 -> 0.5f
                    else -> 1f
                }
                currentTheme = if (idx % 2 == 0) ThemeMode.DARK else ThemeMode.LIGHT
                currentLabel = idx % 3 != 0
            }
            composeRule.mainClock.advanceTimeBy(250L)
            composeRule.onNodeWithTag("myra_voice_orb")
                .assertContentDescriptionEquals("MYRA Voice Orb: ${state.label}")
        }
    }
}
