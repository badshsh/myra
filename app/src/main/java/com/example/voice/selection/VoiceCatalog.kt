/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.voice.selection

enum class VoiceCategory(val label: String) {
    MALE("Male Voices"),
    FEMALE("Female Voices")
}

data class VoiceOption(
    val id: String,
    val slotLabel: String,
    val displayName: String,
    val apiVoiceName: String,
    val category: VoiceCategory,
    val toneDescription: String,
    val styleTag: String = "Natural",
    val isFree: Boolean = true
)

data class VoiceLanguageOption(
    val id: String,
    val label: String,
    val nativeLabel: String,
    val bcp47Code: String,
    val pronunciationNote: String
)

enum class AudioQualityPreference(
    val label: String,
    val subtitle: String,
    val inputChunkBytes: Int
) {
    LOW_BANDWIDTH("Compact (Low Data)", "Smaller audio frames for slower networks", 1024),
    BALANCED("Balanced (Recommended)", "Standard 16kHz capture & 24kHz HD playback", 2048),
    HIGH_CLARITY("High Clarity", "Larger buffered frames for studio clarity", 4096)
}

object VoiceCatalog {
    val maleVoices: List<VoiceOption> = listOf(
        VoiceOption("male_1", "Male Voice 1", "Puck", "Puck", VoiceCategory.MALE, "Upbeat, warm & conversational", "Warm"),
        VoiceOption("male_2", "Male Voice 2", "Charon", "Charon", VoiceCategory.MALE, "Calm, steady & informative", "Calm"),
        VoiceOption("male_3", "Male Voice 3", "Fenrir", "Fenrir", VoiceCategory.MALE, "Dynamic, expressive & energetic", "Energetic"),
        VoiceOption("male_4", "Male Voice 4", "Orus", "Orus", VoiceCategory.MALE, "Firm, composed & authoritative", "Authoritative"),
        VoiceOption("male_5", "Male Voice 5", "Achird", "Achird", VoiceCategory.MALE, "Friendly, approachable & natural", "Warm"),
        VoiceOption("male_6", "Male Voice 6", "Enceladus", "Enceladus", VoiceCategory.MALE, "Soft, thoughtful & relaxed", "Calm"),
        VoiceOption("male_7", "Male Voice 7", "Iapetus", "Iapetus", VoiceCategory.MALE, "Clear, crisp & articulate", "Crisp"),
        VoiceOption("male_8", "Male Voice 8", "Algieba", "Algieba", VoiceCategory.MALE, "Smooth, balanced & grounded", "Calm"),
        VoiceOption("male_9", "Male Voice 9", "Algenib", "Algenib", VoiceCategory.MALE, "Deep, gravelly & commanding", "Authoritative"),
        VoiceOption("male_10", "Male Voice 10", "Alnilam", "Alnilam", VoiceCategory.MALE, "Firm, steady & resonant", "Authoritative"),
        VoiceOption("male_11", "Male Voice 11", "Rasalgethi", "Rasalgethi", VoiceCategory.MALE, "Informative, analytical & poised", "Crisp"),
        VoiceOption("male_12", "Male Voice 12", "Schedar", "Schedar", VoiceCategory.MALE, "Even, balanced & dependable", "Calm"),
        VoiceOption("male_13", "Male Voice 13", "Umbriel", "Umbriel", VoiceCategory.MALE, "Easy-going, warm & relaxed", "Warm"),
        VoiceOption("male_14", "Male Voice 14", "Zubenelgenubi", "Zubenelgenubi", VoiceCategory.MALE, "Casual, approachable & laid-back", "Warm"),
        VoiceOption("male_15", "Male Voice 15", "Sadaltager", "Sadaltager", VoiceCategory.MALE, "Knowledgeable, articulate & calm", "Crisp")
    )

    val femaleVoices: List<VoiceOption> = listOf(
        VoiceOption("female_1", "Female Voice 1", "Aoede", "Aoede", VoiceCategory.FEMALE, "Breezy, expressive & natural", "Bright"),
        VoiceOption("female_2", "Female Voice 2", "Zephyr", "Zephyr", VoiceCategory.FEMALE, "Bright, uplifting & clear", "Bright"),
        VoiceOption("female_3", "Female Voice 3", "Kore", "Kore", VoiceCategory.FEMALE, "Firm, poised & confident", "Authoritative"),
        VoiceOption("female_4", "Female Voice 4", "Sulafat", "Sulafat", VoiceCategory.FEMALE, "Warm, caring & empathetic", "Warm"),
        VoiceOption("female_5", "Female Voice 5", "Achernar", "Achernar", VoiceCategory.FEMALE, "Soft, gentle & reassuring", "Calm"),
        VoiceOption("female_6", "Female Voice 6", "Vindemiatrix", "Vindemiatrix", VoiceCategory.FEMALE, "Gentle, serene & attentive", "Calm"),
        VoiceOption("female_7", "Female Voice 7", "Leda", "Leda", VoiceCategory.FEMALE, "Youthful, crisp & articulate", "Crisp"),
        VoiceOption("female_8", "Female Voice 8", "Callirrhoe", "Callirrhoe", VoiceCategory.FEMALE, "Easy-going, calm & fluent", "Calm"),
        VoiceOption("female_9", "Female Voice 9", "Autonoe", "Autonoe", VoiceCategory.FEMALE, "Bright, optimistic & engaging", "Bright"),
        VoiceOption("female_10", "Female Voice 10", "Despina", "Despina", VoiceCategory.FEMALE, "Smooth, polished & graceful", "Warm"),
        VoiceOption("female_11", "Female Voice 11", "Erinome", "Erinome", VoiceCategory.FEMALE, "Clear, studio-crisp & precise", "Crisp"),
        VoiceOption("female_12", "Female Voice 12", "Gacrux", "Gacrux", VoiceCategory.FEMALE, "Mature, grounded & reassuring", "Authoritative"),
        VoiceOption("female_13", "Female Voice 13", "Laomedeia", "Laomedeia", VoiceCategory.FEMALE, "Upbeat, cheerful & lively", "Energetic"),
        VoiceOption("female_14", "Female Voice 14", "Pulcherrima", "Pulcherrima", VoiceCategory.FEMALE, "Forward, expressive & vivid", "Energetic"),
        VoiceOption("female_15", "Female Voice 15", "Sadachbia", "Sadachbia", VoiceCategory.FEMALE, "Lively, sparkling & energetic", "Energetic")
    )

    val allVoices: List<VoiceOption> = maleVoices + femaleVoices

    val styleFilterOptions: List<String> = listOf(
        "All Styles",
        "Warm",
        "Calm",
        "Bright",
        "Crisp",
        "Energetic",
        "Authoritative"
    )

    val primaryVoiceLanguages: List<VoiceLanguageOption> = listOf(
        VoiceLanguageOption(
            id = "English",
            label = "English",
            nativeLabel = "English",
            bcp47Code = "en-US",
            pronunciationNote = "Natural conversational English pronunciation."
        ),
        VoiceLanguageOption(
            id = "Bangla",
            label = "Bangla",
            nativeLabel = "বাংলা (Bangla)",
            bcp47Code = "bn-BD",
            pronunciationNote = "Authentic Bengali phrasing and natural Bangla cadence."
        ),
        VoiceLanguageOption(
            id = "Hindi",
            label = "Hindi",
            nativeLabel = "हिन्दी (Hindi)",
            bcp47Code = "hi-IN",
            pronunciationNote = "Natural conversational Hindi with polite phrasing."
        )
    )

    fun filterVoices(
        category: VoiceCategory? = null,
        query: String = "",
        styleTag: String? = null
    ): List<VoiceOption> {
        val base = when (category) {
            VoiceCategory.MALE -> maleVoices
            VoiceCategory.FEMALE -> femaleVoices
            null -> allVoices
        }
        val cleanQuery = query.trim().lowercase()
        val cleanStyle = styleTag?.trim()?.takeIf { it.isNotEmpty() && !it.equals("All Styles", ignoreCase = true) }
        return base.filter { voice ->
            val matchesQuery = cleanQuery.isEmpty() ||
                voice.displayName.lowercase().contains(cleanQuery) ||
                voice.slotLabel.lowercase().contains(cleanQuery) ||
                voice.toneDescription.lowercase().contains(cleanQuery) ||
                voice.styleTag.lowercase().contains(cleanQuery)
            val matchesStyle = cleanStyle == null || voice.styleTag.equals(cleanStyle, ignoreCase = true)
            matchesQuery && matchesStyle
        }
    }

    fun resolveVoice(apiVoiceNameOrId: String?): VoiceOption {
        if (apiVoiceNameOrId.isNullOrBlank()) return femaleVoices.first()
        val trimmed = apiVoiceNameOrId.trim()
        return allVoices.firstOrNull {
            it.apiVoiceName.equals(trimmed, ignoreCase = true) ||
                it.id.equals(trimmed, ignoreCase = true) ||
                it.displayName.equals(trimmed, ignoreCase = true)
        } ?: femaleVoices.first()
    }

    fun resolveByVoiceCommand(query: String): VoiceOption? {
        val q = query.trim().lowercase()
        allVoices.firstOrNull { voice ->
            val apiPattern = Regex("\\b${Regex.escape(voice.apiVoiceName.lowercase())}\\b")
            val slotPattern = Regex("\\b${Regex.escape(voice.slotLabel.lowercase())}\\b")
            apiPattern.containsMatchIn(q) || slotPattern.containsMatchIn(q)
        }?.let { return it }

        val numberMatch = Regex("\\b(1[0-5]|[1-9])\\b").find(q)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val wantsFemale = Regex("\\b(female|woman|girl)\\b").containsMatchIn(q)
        val wantsMale = Regex("\\b(male|man|boy)\\b").containsMatchIn(q)

        return when {
            wantsFemale && numberMatch != null -> femaleVoices.getOrNull(numberMatch - 1)
            wantsMale && numberMatch != null -> maleVoices.getOrNull(numberMatch - 1)
            wantsFemale -> femaleVoices.first()
            wantsMale -> maleVoices.first()
            else -> null
        }
    }

    fun resolveLanguageCode(language: String): String {
        return primaryVoiceLanguages.firstOrNull {
            it.id.equals(language, ignoreCase = true) ||
                it.label.equals(language, ignoreCase = true)
        }?.bcp47Code ?: "en-US"
    }
}
