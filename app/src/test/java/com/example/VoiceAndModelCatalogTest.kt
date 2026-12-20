/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example

import com.example.domain.model.ModelCatalog
import com.example.domain.model.MyraVoicePreset
import com.example.voice.selection.VoiceCatalog
import com.example.voice.selection.VoiceCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceAndModelCatalogTest {

    @Test
    fun `voice catalog exposes all 30 unique free studio voices`() {
        assertEquals(15, VoiceCatalog.maleVoices.size)
        assertEquals(15, VoiceCatalog.femaleVoices.size)
        assertEquals(30, VoiceCatalog.allVoices.size)
        assertEquals(30, VoiceCatalog.allVoices.map { it.apiVoiceName.lowercase() }.distinct().size)
        assertEquals(30, VoiceCatalog.allVoices.map { it.id }.distinct().size)
        assertTrue(VoiceCatalog.allVoices.all { it.isFree && it.styleTag.isNotBlank() })
        assertEquals(30, MyraVoicePreset.entries.size)
    }

    @Test
    fun `voice filtering and numbered voice commands resolve new voices`() {
        val male12 = VoiceCatalog.resolveByVoiceCommand("Change to Male Voice 12")
        assertNotNull(male12)
        assertEquals("Schedar", male12?.apiVoiceName)

        val female14 = VoiceCatalog.resolveByVoiceCommand("Switch to Female Voice 14")
        assertNotNull(female14)
        assertEquals("Pulcherrima", female14?.apiVoiceName)

        val searchResult = VoiceCatalog.filterVoices(category = null, query = "Despina")
        assertEquals(listOf("Despina"), searchResult.map { it.displayName })

        val warmFemales = VoiceCatalog.filterVoices(
            category = VoiceCategory.FEMALE,
            styleTag = "Warm"
        )
        assertTrue(warmFemales.any { it.apiVoiceName == "Sulafat" })
        assertTrue(warmFemales.any { it.apiVoiceName == "Despina" })
    }

    @Test
    fun `model catalog exposes free live and flash tts voice models with safe live routing`() {
        assertEquals(3, ModelCatalog.liveVoiceModels.size)
        assertEquals(4, ModelCatalog.ttsVoiceModels.size)
        assertEquals(7, ModelCatalog.voiceModels.size)
        assertTrue(ModelCatalog.voiceModels.all { it.isFree })

        assertTrue(ModelCatalog.isTtsOnlyVoiceModel("gemini-3.1-flash-tts-preview"))
        assertTrue(ModelCatalog.isTtsOnlyVoiceModel("gemini-3.8-flash-tts"))
        assertFalse(ModelCatalog.isTtsOnlyVoiceModel("gemini-3.1-flash-live-preview"))

        assertEquals(
            ModelCatalog.DEFAULT_LIVE_MODEL,
            ModelCatalog.resolveBidirectionalLiveModel("gemini-3.1-flash-tts-preview")
        )
        assertEquals(
            "gemini-2.5-flash-native-audio-preview-12-2025",
            ModelCatalog.resolveBidirectionalLiveModel("gemini-2.5-flash-native-audio-preview-12-2025")
        )
    }
}
