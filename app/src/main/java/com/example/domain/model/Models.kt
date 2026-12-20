/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.domain.model

import androidx.annotation.Keep
import com.example.personality.BehaviorProfileRepository
import com.example.personality.PersonalityMode
import com.example.voice.personality.VoiceBehaviorConfig
import com.example.voice.personality.VoiceEmotionalStyle
import com.example.voice.personality.VoiceLanguageSettings
import com.example.voice.personality.VoicePersonalityPreset
import com.example.voice.personality.VoiceResponseStyle
import com.example.voice.selection.AudioQualityPreference
import com.example.voice.selection.VoiceCatalog
import com.example.voice.selection.VoiceOption
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

data class ProfileCompletionStats(
    val completedCount: Int,
    val totalCount: Int,
    val percentage: Int,
    val fraction: Float,
    val missingFields: List<String>
)

object ProfileValidator {
    val usernameRegex = Regex("^[a-zA-Z0-9._]{3,32}$")
    val phoneRegex = Regex("^[0-9+()\\-\\s]{5,24}$")

    fun validate(
        fullName: String,
        username: String,
        phoneNumber: String,
        bio: String,
        country: String,
        language: String
    ): String? {
        val cleanName = fullName.trim()
        if (cleanName.isEmpty()) return "Full name is required."
        if (cleanName.length > 80) return "Full name must be 80 characters or fewer."

        val cleanUsername = username.trim()
        if (cleanUsername.isNotEmpty() && !usernameRegex.matches(cleanUsername)) {
            return "Username must be 3–32 characters using letters, numbers, dots, or underscores."
        }

        val cleanPhone = phoneNumber.trim()
        if (cleanPhone.isNotEmpty()) {
            if (cleanPhone.length > 24 || !phoneRegex.matches(cleanPhone)) {
                return "Enter a valid phone number (5–24 digits/symbols)."
            }
        }

        if (bio.trim().length > 300) return "Bio must be 300 characters or fewer."
        if (country.trim().length > 64) return "Country must be 64 characters or fewer."

        val cleanLanguage = language.trim()
        if (cleanLanguage.isEmpty()) return "Language is required."
        if (cleanLanguage.length > 40) return "Language must be 40 characters or fewer."
        return null
    }

    fun validateCallForYouName(rawName: String): String? {
        if (rawName.trim().length > 40) {
            return "Call-for-you name must be 40 characters or fewer."
        }
        return null
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val uid: String = "",
    val displayName: String = "",
    val fullName: String = "",
    val username: String = "",
    val email: String = "",
    val phoneNumber: String = "",
    val photoUrl: String? = null,
    val bio: String = "",
    val country: String = "",
    val preferredLanguage: String = "English",
    val language: String = "English",
    val personality: String = AiPersonality.BALANCED.name,
    val personalityMode: String = "",
    val voiceName: String = VoiceCatalog.femaleVoices.first().apiVoiceName,
    val callForYouName: String = "",
    val preferredTextModelId: String = ModelCatalog.DEFAULT_TEXT_MODEL,
    val preferredVoiceModelId: String = ModelCatalog.DEFAULT_LIVE_MODEL,
    val preferredImageModelId: String = ModelCatalog.DEFAULT_IMAGE_MODEL,
    val setupCompleted: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val effectiveUid: String
        get() = uid.ifBlank { userId }.ifBlank { id }

    val effectiveFullName: String
        get() = fullName.ifBlank { displayName }

    val effectiveLanguage: String
        get() = language.ifBlank { preferredLanguage }.ifBlank { "English" }

    fun effectiveCallForYouName(fallbackSettingsName: String = ""): String =
        callForYouName.trim()
            .ifBlank { fallbackSettingsName.trim() }
            .ifBlank { effectiveFullName.trim().substringBefore(" ") }
            .ifBlank { "Boss" }

    fun resolvedPreferredTextModel(): String =
        ModelCatalog.normalizeTextModelId(preferredTextModelId)

    fun resolvedPreferredVoiceModel(): String =
        preferredVoiceModelId.trim().ifBlank { ModelCatalog.DEFAULT_LIVE_MODEL }

    fun resolvedPreferredImageModel(): String =
        preferredImageModelId.trim().ifBlank { ModelCatalog.DEFAULT_IMAGE_MODEL }

    fun completionStats(): ProfileCompletionStats {
        val checks = listOf(
            "Profile photo" to !photoUrl.isNullOrBlank(),
            "Full name" to effectiveFullName.isNotBlank(),
            "Username" to username.isNotBlank(),
            "Email" to email.isNotBlank(),
            "Phone number" to phoneNumber.isNotBlank(),
            "Bio" to bio.isNotBlank(),
            "Country" to country.isNotBlank(),
            "Language" to effectiveLanguage.isNotBlank()
        )
        val completed = checks.count { it.second }
        val missing = checks.filterNot { it.second }.map { it.first }
        val fraction = completed.toFloat() / checks.size.toFloat()
        return ProfileCompletionStats(
            completedCount = completed,
            totalCount = checks.size,
            percentage = (fraction * 100f).toInt(),
            fraction = fraction,
            missingFields = missing
        )
    }

    fun resolvedPersonality(): AiPersonality =
        AiPersonality.entries.firstOrNull { it.name == personality } ?: AiPersonality.BALANCED

    fun resolvedPersonalityMode(): PersonalityMode {
        val explicit = PersonalityMode.entries.firstOrNull { it.name == personalityMode }
        if (explicit != null) return explicit
        return BehaviorProfileRepository.migrateLegacy(
            oldTextPersonality = personality.takeIf { it.isNotBlank() },
            oldVoicePersonality = null
        )
    }
}

@Keep
@IgnoreExtraProperties
data class VoicePreferenceProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val selectedVoice: String = VoiceCatalog.femaleVoices.first().apiVoiceName,
    val voiceCategory: String = VoiceCatalog.femaleVoices.first().category.name,
    val language: String = "English",
    val speakingSpeed: Double = 1.0,
    val personality: String = VoicePersonalityPreset.FRIENDLY.name,
    val personalityMode: String = PersonalityMode.DEFAULT.name,
    val responseStyle: String = VoiceResponseStyle.NATURAL.name,
    val emotionalStyle: String = VoiceEmotionalStyle.SUPPORTIVE.name,
    val customPrompt: String = VoiceBehaviorConfig.DEFAULT_VOICE_PROMPT,
    val interruptionEnabled: Boolean = true,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PermissionPreferencesProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val saveVoiceTranscripts: Boolean = true,
    val backgroundListeningOptIn: Boolean = false,
    val wakePhraseEnabled: Boolean = true,
    val onboardingStep: Int = 0,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ApiKeySyncProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val encryptedTextApiKey: String = "",
    val encryptedVoiceApiKey: String = "",
    val maskedTextKey: String = "Not set",
    val maskedVoiceKey: String = "Not set",
    val textRoutingMode: String = ApiRoutingMode.FIREBASE_AI_LOGIC.name,
    val voiceRoutingMode: String = ApiRoutingMode.FIREBASE_AI_LOGIC.name,
    val textKeyStatus: String = KeyHealthStatus.NOT_CONFIGURED.name,
    val voiceKeyStatus: String = KeyHealthStatus.NOT_CONFIGURED.name,
    val syncEnabled: Boolean = true,
    val keyVersion: Int = 1,
    val clientUpdatedAtMillis: Long = 0L,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun resolvedTextRoutingMode(): ApiRoutingMode =
        ApiRoutingMode.entries.firstOrNull { it.name == textRoutingMode }
            ?: ApiRoutingMode.FIREBASE_AI_LOGIC

    fun resolvedVoiceRoutingMode(): ApiRoutingMode =
        ApiRoutingMode.entries.firstOrNull { it.name == voiceRoutingMode }
            ?: ApiRoutingMode.FIREBASE_AI_LOGIC

    fun resolvedTextKeyStatus(): KeyHealthStatus =
        KeyHealthStatus.entries.firstOrNull { it.name == textKeyStatus }
            ?: KeyHealthStatus.NOT_CONFIGURED

    fun resolvedVoiceKeyStatus(): KeyHealthStatus =
        KeyHealthStatus.entries.firstOrNull { it.name == voiceKeyStatus }
            ?: KeyHealthStatus.NOT_CONFIGURED
}

@Keep
@IgnoreExtraProperties
data class Conversation(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "New Conversation",
    val modelName: String = ModelCatalog.DEFAULT_TEXT_MODEL,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val conversationId: String = "",
    val role: String = MessageRole.USER.wireValue,
    val content: String = "",
    val modelName: String = ModelCatalog.DEFAULT_TEXT_MODEL,
    val hasImage: Boolean = false,
    val imageUri: String = "",
    val sourceMode: String = "text",
    @ServerTimestamp val timestamp: Timestamp? = null
) {
    fun resolvedRole(): MessageRole =
        MessageRole.entries.firstOrNull { it.wireValue == role } ?: MessageRole.USER
}

enum class MessageRole(val wireValue: String) {
    USER("user"),
    MODEL("model")
}

enum class AiPersonality(
    val title: String,
    val subtitle: String,
    val systemDirective: String
) {
    BALANCED(
        title = "Balanced",
        subtitle = "Thoughtful, clear, and adaptable",
        systemDirective = "You are MYRA, a perceptive and futuristic AI companion. Be clear, helpful, accurate, and warm."
    ),
    CONCISE(
        title = "Precision",
        subtitle = "Ultra-concise, fast, high-signal",
        systemDirective = "You are MYRA in Precision mode. Give crisp, direct, high-signal answers with zero fluff."
    ),
    CREATIVE(
        title = "Visionary",
        subtitle = "Imaginative, expressive, exploratory",
        systemDirective = "You are MYRA in Visionary mode. Think creatively, offer vivid analogies, and explore novel angles."
    ),
    TECHNICAL(
        title = "Architect",
        subtitle = "Deep engineering and analytical rigor",
        systemDirective = "You are MYRA in Architect mode. Provide deep technical rigor, edge-case analysis, and clean code."
    )
}

enum class MyraVoicePreset(
    val displayName: String,
    val apiVoiceName: String,
    val character: String
) {
    AOEDE("Aoede", "Aoede", "Breezy & expressive"),
    ZEPHYR("Zephyr", "Zephyr", "Bright & energetic"),
    PUCK("Puck", "Puck", "Upbeat & conversational"),
    FENRIR("Fenrir", "Fenrir", "Dynamic & animated"),
    CHARON("Charon", "Charon", "Calm & informative"),
    KORE("Kore", "Kore", "Clear & grounded"),
    SULAFAT("Sulafat", "Sulafat", "Warm & empathetic"),
    ORUS("Orus", "Orus", "Firm & composed"),
    ACHIRD("Achird", "Achird", "Friendly & natural"),
    ENCELADUS("Enceladus", "Enceladus", "Soft & relaxed"),
    IAPETUS("Iapetus", "Iapetus", "Clear & crisp"),
    ALGIEBA("Algieba", "Algieba", "Smooth & balanced"),
    ALGENIB("Algenib", "Algenib", "Deep & commanding"),
    ALNILAM("Alnilam", "Alnilam", "Firm & resonant"),
    RASALGETHI("Rasalgethi", "Rasalgethi", "Informative & poised"),
    SCHEDAR("Schedar", "Schedar", "Even & dependable"),
    UMBRIEL("Umbriel", "Umbriel", "Easy-going & warm"),
    ZUBENELGENUBI("Zubenelgenubi", "Zubenelgenubi", "Casual & chill"),
    SADALTAGER("Sadaltager", "Sadaltager", "Knowledgeable & calm"),
    ACHERNAR("Achernar", "Achernar", "Soft & reassuring"),
    VINDEMIATRIX("Vindemiatrix", "Vindemiatrix", "Gentle & serene"),
    LEDA("Leda", "Leda", "Youthful & articulate"),
    CALLIRRHOE("Callirrhoe", "Callirrhoe", "Easy-going & fluent"),
    AUTONOE("Autonoe", "Autonoe", "Bright & optimistic"),
    DESPINA("Despina", "Despina", "Smooth & polished"),
    ERINOME("Erinome", "Erinome", "Clear & precise"),
    GACRUX("Gacrux", "Gacrux", "Mature & reassuring"),
    LAOMEDEIA("Laomedeia", "Laomedeia", "Upbeat & cheerful"),
    PULCHERRIMA("Pulcherrima", "Pulcherrima", "Forward & expressive"),
    SADACHBIA("Sadachbia", "Sadachbia", "Lively & sparkling")
}

enum class ThemeMode(val label: String) {
    LIGHT("Light (Default)"),
    DARK("Dark"),
    SYSTEM("System")
}

enum class VadSensitivityLevel(val label: String) {
    LOW("Balanced (Low noise sensitivity)"),
    HIGH("Sensitive (Picks up quiet speech)")
}

enum class ApiRoutingMode(val label: String) {
    FIREBASE_AI_LOGIC("Firebase AI Logic (App Check)"),
    CUSTOM_USER_KEY("Personal MYRA API Key (BYOK)")
}

data class GeminiModelOption(
    val id: String,
    val displayName: String,
    val badge: String,
    val description: String,
    val supportsImages: Boolean = true,
    val supportsTemperature: Boolean = true,
    val isFree: Boolean = true,
    val isTtsOnly: Boolean = false
)

object ModelCatalog {
    const val DEFAULT_TEXT_MODEL = "gemini-4-hydrogen"
    const val FALLBACK_TEXT_MODEL = "gemini-3.5-flash-lite"
    const val DEFAULT_LIVE_MODEL = "gemini-3.1-flash-live-preview"
    const val FALLBACK_LIVE_MODEL = "gemini-2.5-flash-native-audio-preview-12-2025"
    const val DEFAULT_FREE_TTS_MODEL = "gemini-3.1-flash-tts-preview"
    const val DEFAULT_IMAGE_MODEL = "gemini-nano-banana-2.1"
    const val FALLBACK_IMAGE_MODEL = "gemini-3.1-flash-lite-image"
    const val PRO_IMAGE_MODEL = "gemini-3-pro-image"
    const val FREE_FLUX_IMAGE_MODEL = "flux-free"
    const val FREE_HORDE_IMAGE_MODEL = "aihorde-sd"
    const val FREE_VISION_EDIT_MODEL = "vision-edit-free"
    const val OPENROUTER_IMAGE_MODEL = "google/gemini-2.5-flash-image-preview"
    const val VEO_VIDEO_MODEL = "veo-2.0-generate-001"
    const val FREE_AI_VIDEO_MODEL = "myra-motion-video-v1"

    private val legacyTextModelAliases = setOf(
        "gemini-3.1-flash-lite",
        "gemini-2.5-flash",
        "gemini-2.5-flash-lite",
        "gemini-2.5-pro",
        "gemini-2.0-flash",
        "gemini-2.0-pro",
        "gemini-1.5-flash",
        "gemini-1.5-pro",
        "gemini-pro"
    )

    val textModels = listOf(
        GeminiModelOption(
            id = "gemini-4-hydrogen",
            displayName = "MYRA 4 Hydrogen",
            badge = "Fast · Recommended",
            description = "Flagship efficiency model tuned for fast streaming, multimodal reasoning, and everyday chat.",
            supportsImages = true,
            supportsTemperature = true
        ),
        GeminiModelOption(
            id = "gemini-3.5-flash-lite",
            displayName = "MYRA 3.5 Flash-Lite",
            badge = "Ultra-Fast",
            description = "Ultra-low-latency lightweight model for rapid everyday answers and instant chat.",
            supportsImages = true,
            supportsTemperature = true
        ),
        GeminiModelOption(
            id = "gemini-3.8-flash",
            displayName = "MYRA 3.8 Flash",
            badge = "Versatile",
            description = "Frontier-class general intelligence for multimodal, coding, and deep explanations.",
            supportsImages = true,
            supportsTemperature = true
        ),
        GeminiModelOption(
            id = "gemini-4-argon",
            displayName = "MYRA 4 Argon",
            badge = "Reasoning · Pro",
            description = "Deep analytical reasoning for complex STEM, math, and architecture (auto-fallbacks if unavailable).",
            supportsImages = true,
            supportsTemperature = true
        )
    )

    val imageModels = listOf(
        GeminiModelOption(
            id = DEFAULT_IMAGE_MODEL,
            displayName = "Nano Banana 2.1",
            badge = "Fast · Image AI",
            description = "Default high-speed Nano Banana image generation and photo editing inside Text Chat & Studio.",
            supportsImages = true,
            supportsTemperature = false,
            isFree = true
        ),
        GeminiModelOption(
            id = FALLBACK_IMAGE_MODEL,
            displayName = "Nano Banana 2 Lite",
            badge = "High Quota · Lite",
            description = "Ultra-low latency image engine tuned for high-volume requests and rate-limit resilience.",
            supportsImages = true,
            supportsTemperature = false,
            isFree = true
        ),
        GeminiModelOption(
            id = PRO_IMAGE_MODEL,
            displayName = "Nano Banana Pro",
            badge = "Studio · Pro Art",
            description = "Studio-grade creative image synthesis with rich text rendering and intricate scene detail.",
            supportsImages = true,
            supportsTemperature = false,
            isFree = true
        )
    )

    val liveVoiceModels = listOf(
        GeminiModelOption(
            id = "gemini-3.1-flash-live-preview",
            displayName = "MYRA 3.1 Live Voice",
            badge = "Free · Recommended",
            description = "Latest low-latency bidirectional native audio Live API model with function calling and vision.",
            supportsImages = false,
            supportsTemperature = false,
            isFree = true,
            isTtsOnly = false
        ),
        GeminiModelOption(
            id = "gemini-2.5-flash-native-audio-preview-12-2025",
            displayName = "MYRA 2.5 Voice Audio (Dec)",
            badge = "Free · Native Audio",
            description = "Natural conversational speech with instant interruption handling.",
            supportsImages = false,
            supportsTemperature = false,
            isFree = true,
            isTtsOnly = false
        ),
        GeminiModelOption(
            id = "gemini-2.5-flash-native-audio-preview-09-2025",
            displayName = "MYRA 2.5 Voice Audio (Sep)",
            badge = "Free · Legacy Live",
            description = "Previous native audio preview release for real-time voice chats.",
            supportsImages = false,
            supportsTemperature = false,
            isFree = true,
            isTtsOnly = false
        )
    )

    val ttsVoiceModels = listOf(
        GeminiModelOption(
            id = "gemini-3.1-flash-tts-preview",
            displayName = "MYRA 3.1 Flash TTS",
            badge = "Free · Flash TTS",
            description = "Powerful low-latency expressive speech generation from text — billing not required.",
            supportsImages = false,
            supportsTemperature = false,
            isFree = true,
            isTtsOnly = true
        ),
        GeminiModelOption(
            id = "gemini-3.8-flash-tts",
            displayName = "MYRA 3.8 Flash TTS",
            badge = "Free · Studio TTS",
            description = "Studio-grade expressive voice synthesis supporting Bangla, English, Hindi & 130+ languages.",
            supportsImages = false,
            supportsTemperature = false,
            isFree = true,
            isTtsOnly = true
        ),
        GeminiModelOption(
            id = "gemini-3.8-flash-lite-tts",
            displayName = "MYRA 3.8 Flash-Lite TTS",
            badge = "Free · Ultra-Fast",
            description = "Lightweight low-latency TTS model tuned for rapid alerts and previews.",
            supportsImages = false,
            supportsTemperature = false,
            isFree = true,
            isTtsOnly = true
        ),
        GeminiModelOption(
            id = "gemini-2.5-flash-preview-tts",
            displayName = "MYRA 2.5 Flash TTS",
            badge = "Free · Flash Speech",
            description = "Compact Flash text-to-speech preview engine with crisp natural phrasing.",
            supportsImages = false,
            supportsTemperature = false,
            isFree = true,
            isTtsOnly = true
        )
    )

    val voiceModels = liveVoiceModels + ttsVoiceModels

    fun isTtsOnlyVoiceModel(modelId: String): Boolean {
        val clean = modelId.trim()
        if (clean.isEmpty()) return false
        return ttsVoiceModels.any { it.id.equals(clean, ignoreCase = true) } ||
            (clean.contains("tts", ignoreCase = true) && !clean.contains("live", ignoreCase = true))
    }

    fun resolveBidirectionalLiveModel(modelId: String): String {
        val clean = modelId.trim()
        return if (clean.isEmpty() || isTtsOnlyVoiceModel(clean)) DEFAULT_LIVE_MODEL else clean
    }

    val supportedLanguages = listOf(
        "English",
        "Bangla",
        "Hindi",
        "Spanish",
        "French",
        "German",
        "Japanese",
        "Korean",
        "Portuguese",
        "Arabic"
    )

    private val geminiBrandRegex = Regex("(?i)gemini")

    fun normalizeTextModelId(modelId: String): String {
        val clean = modelId.trim()
        if (clean.isEmpty() || clean.lowercase() in legacyTextModelAliases) {
            return DEFAULT_TEXT_MODEL
        }
        return clean
    }

    fun displayLabelForModel(modelId: String): String {
        val clean = modelId.trim()
        if (clean.isEmpty()) return "MYRA Engine"
        if (clean.equals("gemini-3.1-flash-lite", ignoreCase = true)) return "MYRA 3.1 Flash-Lite"
        if (clean.equals(FREE_FLUX_IMAGE_MODEL, ignoreCase = true)) return "MYRA Free Art (Flux)"
        if (clean.equals(FREE_HORDE_IMAGE_MODEL, ignoreCase = true)) return "MYRA Community Art"
        if (clean.equals(FREE_VISION_EDIT_MODEL, ignoreCase = true)) return "MYRA Vision Edit"
        if (clean.equals(OPENROUTER_IMAGE_MODEL, ignoreCase = true)) return "Nano Banana (OpenRouter)"
        if (clean.equals(VEO_VIDEO_MODEL, ignoreCase = true)) return "Google Veo 2"
        if (clean.equals(FREE_AI_VIDEO_MODEL, ignoreCase = true)) return "MYRA Motion Video AI"
        (textModels + voiceModels + imageModels).firstOrNull { it.id == clean }?.let { return it.displayName }
        return geminiBrandRegex.replace(clean, "MYRA")
    }

    fun supportsImages(modelId: String): Boolean =
        textModels.firstOrNull { it.id == modelId }?.supportsImages ?: true
}

enum class OrbState(val label: String, val subtitle: String) {
    IDLE("Ready", "Tap the orb to begin a live voice session"),
    CONNECTING("Connecting", "Establishing secure MYRA Live channel..."),
    LISTENING("Listening", "MYRA is tuned in — speak naturally"),
    THINKING("Thinking", "Synthesizing response & checking tools..."),
    SPEAKING("Speaking", "Speak anytime to interrupt"),
    INTERRUPTED("Interrupted", "Listening to your follow-up..."),
    ERROR("Connection Issue", "Tap reconnect to restore live audio")
}

enum class KeyHealthStatus(val label: String) {
    NOT_CONFIGURED("Not Configured"),
    VALID_FORMAT("Saved (Unverified)"),
    VERIFIED("Verified"),
    INVALID("Invalid Key")
}

data class AppSettings(
    val textModelId: String = ModelCatalog.DEFAULT_TEXT_MODEL,
    val customTextModelId: String = "",
    val useCustomTextModel: Boolean = false,
    val temperature: Float = 0.7f,
    val maxOutputTokens: Int = 4096,
    val voiceModelId: String = ModelCatalog.DEFAULT_LIVE_MODEL,
    val customVoiceModelId: String = "",
    val useCustomVoiceModel: Boolean = false,
    val voiceName: String = VoiceCatalog.femaleVoices.first().apiVoiceName,
    val voicePreset: MyraVoicePreset = MyraVoicePreset.AOEDE,
    val vadSensitivity: VadSensitivityLevel = VadSensitivityLevel.LOW,
    val interruptionEnabled: Boolean = true,
    val autoGainControl: Boolean = true,
    val noiseSuppressionEnabled: Boolean = true,
    val echoCancellationEnabled: Boolean = true,
    val speakingSpeed: Float = 1.0f,
    val voiceOutputVolume: Float = 1.0f,
    val micSensitivityGain: Float = 1.0f,
    val audioQuality: AudioQualityPreference = AudioQualityPreference.BALANCED,
    val backgroundListeningEnabled: Boolean = false,
    val wakePhraseEnabled: Boolean = true,
    val preferredLanguage: String = "English",
    val voiceLanguageSettings: VoiceLanguageSettings = VoiceLanguageSettings(),
    val personality: AiPersonality = AiPersonality.BALANCED,
    val personalityMode: PersonalityMode = PersonalityMode.DEFAULT,
    val personalityLocked: Boolean = true,
    val voiceBehavior: VoiceBehaviorConfig = VoiceBehaviorConfig(),
    val themeMode: ThemeMode = ThemeMode.LIGHT,
    val streamingEnabled: Boolean = true,
    val markdownEnabled: Boolean = true,
    val hapticFeedback: Boolean = true,
    val saveVoiceTranscripts: Boolean = true,
    val textRoutingMode: ApiRoutingMode = ApiRoutingMode.FIREBASE_AI_LOGIC,
    val voiceRoutingMode: ApiRoutingMode = ApiRoutingMode.FIREBASE_AI_LOGIC,
    val textKeyStatus: KeyHealthStatus = KeyHealthStatus.NOT_CONFIGURED,
    val voiceKeyStatus: KeyHealthStatus = KeyHealthStatus.NOT_CONFIGURED,
    val onboardingLocalCompleted: Boolean = false,
    val onboardingStep: Int = 0,
    val isGuestMode: Boolean = false,
    val guestDisplayName: String = "Guest",
    val callForYouName: String = "",
    val imageModelId: String = ModelCatalog.DEFAULT_IMAGE_MODEL,
    val dailyBriefingNotificationsEnabled: Boolean = true,
    val lowBatteryAlertsEnabled: Boolean = true,
    val lowBatteryThresholdPercent: Int = 20,
    val wakeWordAlwaysOnEnabled: Boolean = false,
    val wakeWordSoundEffectsEnabled: Boolean = true,
    val requireSpeakerVerification: Boolean = true,
    val backgroundOrbEnabled: Boolean = false,
    val apiKeyCloudSyncEnabled: Boolean = true,
    val lastApiKeySyncAtMillis: Long = 0L,
    val localApiKeyUpdatedAtMillis: Long = 0L,
    val socialAutoPublishEnabled: Boolean = false,
    val socialConfirmPublicActions: Boolean = true,
    val confirmSensitiveActions: Boolean = true
) {
    companion object {
        const val GUEST_UID = "__guest__"
    }
    val effectiveCallForYou: String
        get() = callForYouName.trim().ifBlank { "Boss" }

    val activeTextModel: String
        get() = if (useCustomTextModel && customTextModelId.isNotBlank()) {
            customTextModelId.trim()
        } else {
            textModelId
        }

    val activeVoiceModel: String
        get() = if (useCustomVoiceModel && customVoiceModelId.isNotBlank()) {
            customVoiceModelId.trim()
        } else {
            voiceModelId
        }

    val activeVoiceOption: VoiceOption
        get() = VoiceCatalog.resolveVoice(voiceName)
}

data class VoiceTranscriptEntry(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val isToolNote: Boolean = false,
    val timestampMillis: Long = System.currentTimeMillis(),
    val mediaUri: String = "",
    val isVideoMedia: Boolean = false
)
