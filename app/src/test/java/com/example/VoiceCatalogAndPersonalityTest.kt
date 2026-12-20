package com.example

import com.example.gemini.VoiceToolRegistry
import com.example.voice.personality.VoiceBehaviorConfig
import com.example.voice.personality.VoiceEmotionalStyle
import com.example.voice.personality.VoiceInstructionBuilder
import com.example.voice.personality.VoiceLanguageSettings
import com.example.voice.personality.VoicePersonalityPreset
import com.example.voice.personality.VoicePromptTemplates
import com.example.voice.personality.VoiceResponseStyle
import com.example.voice.selection.VoiceCatalog
import com.example.voice.selection.VoiceCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCatalogAndPersonalityTest {

    @Test
    fun `voice catalog exposes at least 6 authentic male and 6 authentic female Gemini Live voices`() {
        assertTrue(VoiceCatalog.maleVoices.size >= 6)
        assertTrue(VoiceCatalog.femaleVoices.size >= 6)
        assertTrue(VoiceCatalog.maleVoices.all { it.category == VoiceCategory.MALE })
        assertTrue(VoiceCatalog.femaleVoices.all { it.category == VoiceCategory.FEMALE })
        val uniqueApiNames = VoiceCatalog.allVoices.map { it.apiVoiceName }.toSet()
        assertEquals(VoiceCatalog.allVoices.size, uniqueApiNames.size)
    }

    @Test
    fun `voice commands resolve both numbered and named male and female voices`() {
        val male2 = VoiceCatalog.resolveByVoiceCommand("switch to male voice 2")
        assertNotNull(male2)
        assertEquals(VoiceCategory.MALE, male2!!.category)
        assertEquals(VoiceCatalog.maleVoices[1].apiVoiceName, male2.apiVoiceName)

        val female1 = VoiceCatalog.resolveByVoiceCommand("change voice to female voice 1")
        assertNotNull(female1)
        assertEquals(VoiceCategory.FEMALE, female1!!.category)
        assertEquals(VoiceCatalog.femaleVoices[0].apiVoiceName, female1.apiVoiceName)

        val byName = VoiceCatalog.resolveByVoiceCommand("use Fenrir please")
        assertNotNull(byName)
        assertEquals("Fenrir", byName!!.apiVoiceName)

        assertNull(VoiceCatalog.resolveByVoiceCommand("switch to robot voice 99"))
    }

    @Test
    fun `voice language config supports Bangla English Hindi BCP-47 tags`() {
        assertEquals("bn-BD", VoiceCatalog.resolveLanguageCode("Bangla"))
        assertEquals("hi-IN", VoiceCatalog.resolveLanguageCode("Hindi"))
        assertEquals("en-US", VoiceCatalog.resolveLanguageCode("English"))
    }

    @Test
    fun `voice instruction builder injects personality, language, custom prompt, and no fake execution rule`() {
        val customPrompt = "Always answer calmly and confirm reminders twice."
        val instruction = VoiceInstructionBuilder.buildLiveSystemInstruction(
            userName = "Amina",
            behavior = VoiceBehaviorConfig(
                personality = VoicePersonalityPreset.CALM,
                responseStyle = VoiceResponseStyle.SHORT,
                emotionalStyle = VoiceEmotionalStyle.CALM,
                customPrompt = customPrompt
            ),
            languageSettings = VoiceLanguageSettings(
                defaultLanguage = "Bangla",
                autoDetectLanguage = true,
                multilingualConversation = true,
                banglaEnglishMixedSpeech = true
            ),
            speakingSpeed = 0.85f
        )

        assertTrue(instruction.contains("Amina"))
        assertTrue(instruction.contains("Bangla"))
        assertTrue(instruction.contains("Bangla-English"))
        assertTrue(instruction.contains("Calm"))
        assertTrue(instruction.contains(customPrompt))
        assertTrue(instruction.contains("speak slightly slower"))
        assertTrue(instruction.contains("facebook_post_action"))
        assertTrue(instruction.contains("get_daily_briefing"))
        assertTrue(instruction.contains("manage_personal_tasks"))
        assertTrue(instruction.contains("analyze_screen"))
    }

    @Test
    fun `voice tool registry registers complete set of voice-first tools and prompt templates`() {
        assertEquals(99, VoiceToolRegistry.declarations.size)
        assertTrue(VoicePromptTemplates.presets.size >= 4)
        assertFalse(VoicePromptTemplates.presets.any { it.prompt.isBlank() })
    }
}
