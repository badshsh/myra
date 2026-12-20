/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example

import com.example.domain.model.AppSettings
import com.example.personality.BehaviorController
import com.example.personality.BehaviorProfileRepository
import com.example.personality.MyraEmotion
import com.example.personality.MyraEmotionEngine
import com.example.personality.PersonalityMode
import com.example.personality.ResponseStyleProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MyraEmotionEngineTest {

    @Test
    fun `detects laughter in English, Bangla, and Banglish`() {
        val en = MyraEmotionEngine.analyzeTransition("Hahaha that joke was hilarious!", PersonalityMode.FRIENDLY)
        val bn = MyraEmotionEngine.analyzeTransition("হাহা দারুণ মজা লাগলো!", PersonalityMode.FUNNY)
        val banglish = MyraEmotionEngine.analyzeTransition("haha tui onek mojar kotha bolis", PersonalityMode.GF)

        assertEquals(MyraEmotion.LAUGHING, en.emotion)
        assertEquals(MyraEmotion.LAUGHING, bn.emotion)
        assertEquals(MyraEmotion.LAUGHING, banglish.emotion)
        assertTrue(en.shouldShowChip)
    }

    @Test
    fun `detects annoyance and escalates to sulking on repeated rudeness then softens on apology`() {
        val annoyed = MyraEmotionEngine.analyzeTransition(
            userMessage = "tui ekta faltu ar baje bot, chup kor",
            personalityMode = PersonalityMode.GF,
            previousEmotion = MyraEmotion.NEUTRAL
        )
        assertEquals(MyraEmotion.ANNOYED_ANGRY, annoyed.emotion)
        assertTrue(annoyed.emotion.isIntenseNegative)

        val sulking = MyraEmotionEngine.analyzeTransition(
            userMessage = "stupid idiot",
            personalityMode = PersonalityMode.GF,
            previousEmotion = annoyed.emotion
        )
        assertEquals(MyraEmotion.SULKING, sulking.emotion)

        val softened = MyraEmotionEngine.analyzeTransition(
            userMessage = "sorry yaar, rag koro na please",
            personalityMode = PersonalityMode.GF,
            previousEmotion = sulking.emotion
        )
        assertEquals(MyraEmotion.SHY, softened.emotion)
        assertFalse(softened.emotion.isIntenseNegative)
    }

    @Test
    fun `detects obhiman, empathy, shyness, affection, surprise, and pride naturally`() {
        assertEquals(
            MyraEmotion.SULKING,
            MyraEmotionEngine.analyzeTransition("তুমি আমাকে ভুলে গেছো, আর কথা বলবো না", PersonalityMode.AFFECTIONATE).emotion
        )
        assertEquals(
            MyraEmotion.SAD_EMPATHETIC,
            MyraEmotionEngine.analyzeTransition("আজকে অনেক মন খারাপ, খুব ক্লান্ত লাগছে", PersonalityMode.CARING).emotion
        )
        assertEquals(
            MyraEmotion.SHY,
            MyraEmotionEngine.analyzeTransition("তুমি অনেক কিউট আর সুন্দর!", PersonalityMode.GF).emotion
        )
        assertEquals(
            MyraEmotion.LOVING,
            MyraEmotionEngine.analyzeTransition("onek miss kori tomake, love you", PersonalityMode.AFFECTIONATE).emotion
        )
        assertEquals(
            MyraEmotion.SURPRISED,
            MyraEmotionEngine.analyzeTransition("Sotti naki?! OMG no way!", PersonalityMode.FRIENDLY).emotion
        )
        assertEquals(
            MyraEmotion.PROUD,
            MyraEmotionEngine.analyzeTransition("I passed the exam and got hired!", PersonalityMode.MOTIVATIONAL).emotion
        )
    }

    @Test
    fun `serious emergency context suppresses jokes anger and teasing`() {
        val controller = BehaviorController(BehaviorProfileRepository())
        val processor = ResponseStyleProcessor(controller)
        val settings = AppSettings(personalityMode = PersonalityMode.FUNNY)

        val emergencyPrompt = processor.buildTextChatSystemInstruction(
            settings = settings,
            userPrompt = "Emergency! My chest pain is getting worse, call an ambulance"
        )
        assertTrue(emergencyPrompt.contains("SERIOUS CONTEXT DETECTED"))
        assertTrue(emergencyPrompt.contains("no jokes, no anger, no teasing"))
        assertFalse(emergencyPrompt.contains("Current Emotional Mood: Laughing"))
        assertFalse(emergencyPrompt.contains("Current Emotional Mood: Annoyed"))
    }

    @Test
    fun `prompt directive injects human style rules in strict section order without leaking internal names`() {
        val processor = ResponseStyleProcessor(BehaviorController(BehaviorProfileRepository()))
        val settings = AppSettings(personalityMode = PersonalityMode.FRIENDLY)

        val textPrompt = processor.buildTextChatSystemInstruction(
            settings = settings,
            userPrompt = "haha ei joke ta shono!"
        )
        val p1 = textPrompt.indexOf("1. GLOBAL SAFETY RULES")
        val p2 = textPrompt.indexOf("2. SYSTEM-LEVEL INSTRUCTIONS")
        val p3 = textPrompt.indexOf("3. USER PERMISSIONS & PRIVACY")
        val p4 = textPrompt.indexOf("4. SELECTED PERSONALITY PROFILE")
        val p5 = textPrompt.indexOf("5. CONVERSATION CONTEXT")
        val p6 = textPrompt.indexOf("6. INDIVIDUAL RESPONSE STYLE")
        assertTrue(p1 in 0 until p2)
        assertTrue(p2 < p3)
        assertTrue(p3 < p4)
        assertTrue(p4 < p5)
        assertTrue(p5 < p6)
        assertTrue(textPrompt.contains("Laughing (হাসি)"))
        assertTrue(textPrompt.contains("Human Speech & Style Rules"))
        assertFalse(textPrompt.contains("humorLevel"))
        assertFalse(textPrompt.contains("BehaviorResponseStyle"))
        assertFalse(textPrompt.contains("EmotionStateSnapshot"))

        val voicePrompt = processor.buildLiveVoiceSystemInstruction(
            settings = settings,
            userName = "Sabbir",
            previousEmotion = MyraEmotion.ANNOYED_ANGRY
        )
        assertTrue(voicePrompt.contains("Human Speech & Style Rules"))
        assertTrue(voicePrompt.contains("Sulking (অভিমান)"))
    }

    @Test
    fun `gf mode uses lifelike tumi voice, natural jealousy obhiman, and phone-call wake greetings`() {
        val processor = ResponseStyleProcessor(BehaviorController(BehaviorProfileRepository()))
        val gfSettings = AppSettings(personalityMode = PersonalityMode.GF)

        val gfPrompt = processor.buildTextChatSystemInstruction(
            settings = gfSettings,
            userPrompt = "ajke onno meyer sathe kotha bolbo"
        )
        assertTrue(gfPrompt.contains("Sulking (অভিমান)"))
        assertTrue(gfPrompt.contains("Lifelike GF Mode Voice & Realism"))
        assertTrue(gfPrompt.contains("তুমি"))
        assertTrue(gfPrompt.contains("খেয়েছো?"))
        assertFalse(gfPrompt.contains("EmotionStateSnapshot"))

        val activation = com.example.voice.session.ActivationAnnouncementSelector().next(PersonalityMode.GF)
        assertTrue(activation.phrase.isNotBlank())
        assertFalse(activation.phrase.contains("বস"))
        assertTrue(activation.styleGuidance.contains("warm", ignoreCase = true))
    }
}
