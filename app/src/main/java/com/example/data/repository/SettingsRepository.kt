package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AiPersonality
import com.example.domain.model.ApiRoutingMode
import com.example.domain.model.AppSettings
import com.example.domain.model.KeyHealthStatus
import com.example.domain.model.ModelCatalog
import com.example.domain.model.MyraVoicePreset
import com.example.domain.model.ThemeMode
import com.example.domain.model.VadSensitivityLevel
import com.example.personality.BehaviorProfileRepository
import com.example.personality.PersonalityMode
import com.example.security.KeystoreCryptoManager
import com.example.voice.personality.VoiceBehaviorConfig
import com.example.voice.personality.VoiceEmotionalStyle
import com.example.voice.personality.VoiceLanguageSettings
import com.example.voice.personality.VoicePersonalityPreset
import com.example.voice.personality.VoiceResponseStyle
import com.example.voice.selection.AudioQualityPreference
import com.example.voice.selection.VoiceCatalog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

val Context.myraDataStore: DataStore<Preferences> by preferencesDataStore(name = "myra_settings")

class SettingsRepository(
    private val dataStore: DataStore<Preferences>,
    private val cryptoManager: KeystoreCryptoManager
) {
    private object Keys {
        val TEXT_MODEL_ID = stringPreferencesKey("text_model_id")
        val CUSTOM_TEXT_MODEL_ID = stringPreferencesKey("custom_text_model_id")
        val USE_CUSTOM_TEXT_MODEL = booleanPreferencesKey("use_custom_text_model")
        val TEMPERATURE = floatPreferencesKey("temperature")
        val MAX_OUTPUT_TOKENS = intPreferencesKey("max_output_tokens")

        val VOICE_MODEL_ID = stringPreferencesKey("voice_model_id")
        val CUSTOM_VOICE_MODEL_ID = stringPreferencesKey("custom_voice_model_id")
        val USE_CUSTOM_VOICE_MODEL = booleanPreferencesKey("use_custom_voice_model")
        val VOICE_NAME = stringPreferencesKey("voice_name")
        val VOICE_PRESET = stringPreferencesKey("voice_preset")
        val VAD_SENSITIVITY = stringPreferencesKey("vad_sensitivity")
        val INTERRUPTION_ENABLED = booleanPreferencesKey("interruption_enabled")
        val AUTO_GAIN_CONTROL = booleanPreferencesKey("auto_gain_control")
        val NOISE_SUPPRESSION = booleanPreferencesKey("noise_suppression")
        val ECHO_CANCELLATION = booleanPreferencesKey("echo_cancellation")
        val SPEAKING_SPEED = floatPreferencesKey("speaking_speed")
        val VOICE_OUTPUT_VOLUME = floatPreferencesKey("voice_output_volume")
        val MIC_SENSITIVITY_GAIN = floatPreferencesKey("mic_sensitivity_gain")
        val AUDIO_QUALITY = stringPreferencesKey("audio_quality")
        val BACKGROUND_LISTENING = booleanPreferencesKey("background_listening")
        val WAKE_PHRASE_ENABLED = booleanPreferencesKey("wake_phrase_enabled")

        val PREFERRED_LANGUAGE = stringPreferencesKey("preferred_language")
        val VOICE_DEFAULT_LANGUAGE = stringPreferencesKey("voice_default_language")
        val VOICE_AUTO_DETECT_LANG = booleanPreferencesKey("voice_auto_detect_lang")
        val VOICE_MULTILINGUAL = booleanPreferencesKey("voice_multilingual")
        val VOICE_BANGLISH_MIXED = booleanPreferencesKey("voice_banglish_mixed")
        val VOICE_PRONUNCIATION_BOOST = booleanPreferencesKey("voice_pronunciation_boost")

        val PERSONALITY = stringPreferencesKey("personality")
        val PERSONALITY_MODE = stringPreferencesKey("personality_mode_v2")
        val PERSONALITY_LOCKED = booleanPreferencesKey("personality_locked")
        val PERSONALITY_MIGRATION_DONE = booleanPreferencesKey("personality_migration_v2_done")
        val VOICE_PERSONALITY = stringPreferencesKey("voice_personality")
        val VOICE_RESPONSE_STYLE = stringPreferencesKey("voice_response_style")
        val VOICE_EMOTIONAL_STYLE = stringPreferencesKey("voice_emotional_style")
        val VOICE_EXPLAIN_SENSITIVE = booleanPreferencesKey("voice_explain_sensitive")
        val VOICE_ASK_MISSING = booleanPreferencesKey("voice_ask_missing")
        val VOICE_AVOID_REPETITION = booleanPreferencesKey("voice_avoid_repetition")
        val VOICE_REMEMBER_CONTEXT = booleanPreferencesKey("voice_remember_context")
        val VOICE_CONFIRM_ACTIONS = booleanPreferencesKey("voice_confirm_actions")
        val VOICE_GREETING_PREF = stringPreferencesKey("voice_greeting_pref")
        val VOICE_WAKE_RESPONSE = stringPreferencesKey("voice_wake_response")
        val VOICE_FOLLOW_UP = booleanPreferencesKey("voice_follow_up")
        val VOICE_CUSTOM_PROMPT = stringPreferencesKey("voice_custom_prompt")

        val THEME_MODE = stringPreferencesKey("theme_mode")
        val STREAMING_ENABLED = booleanPreferencesKey("streaming_enabled")
        val MARKDOWN_ENABLED = booleanPreferencesKey("markdown_enabled")
        val HAPTIC_FEEDBACK = booleanPreferencesKey("haptic_feedback")
        val SAVE_VOICE_TRANSCRIPTS = booleanPreferencesKey("save_voice_transcripts")

        val TEXT_ROUTING_MODE = stringPreferencesKey("text_routing_mode")
        val VOICE_ROUTING_MODE = stringPreferencesKey("voice_routing_mode")
        val ENCRYPTED_TEXT_API_KEY = stringPreferencesKey("encrypted_text_api_key")
        val ENCRYPTED_VOICE_API_KEY = stringPreferencesKey("encrypted_voice_api_key")
        val TEXT_KEY_STATUS = stringPreferencesKey("text_key_status")
        val VOICE_KEY_STATUS = stringPreferencesKey("voice_key_status")
        val ONBOARDING_LOCAL_COMPLETED = booleanPreferencesKey("onboarding_local_completed")
        val ONBOARDING_STEP = intPreferencesKey("onboarding_step")
        val IS_GUEST_MODE = booleanPreferencesKey("is_guest_mode")
        val GUEST_DISPLAY_NAME = stringPreferencesKey("guest_display_name")
        val CALL_FOR_YOU_NAME = stringPreferencesKey("call_for_you_name")
        val IMAGE_MODEL_ID = stringPreferencesKey("image_model_id")
        val DAILY_BRIEFING_NOTIF = booleanPreferencesKey("daily_briefing_notif")
        val LOW_BATTERY_ALERTS_ENABLED = booleanPreferencesKey("low_battery_alerts_enabled")
        val LOW_BATTERY_THRESHOLD_PERCENT = intPreferencesKey("low_battery_threshold_percent")
        val WAKE_WORD_ALWAYS_ON = booleanPreferencesKey("wake_word_always_on")
        val WAKE_WORD_SOUND_EFFECTS = booleanPreferencesKey("wake_word_sound_effects")
        val REQUIRE_SPEAKER_VERIFICATION = booleanPreferencesKey("require_speaker_verification")
        val BACKGROUND_ORB_ENABLED = booleanPreferencesKey("background_orb_enabled")
        val API_KEY_CLOUD_SYNC_ENABLED = booleanPreferencesKey("api_key_cloud_sync_enabled")
        val LAST_API_KEY_SYNC_AT_MILLIS = longPreferencesKey("last_api_key_sync_at_millis")
        val LOCAL_API_KEY_UPDATED_AT_MILLIS = longPreferencesKey("local_api_key_updated_at_millis")
        val SOCIAL_AUTO_PUBLISH_ENABLED = booleanPreferencesKey("social_auto_publish_enabled")
        val SOCIAL_CONFIRM_PUBLIC_ACTIONS = booleanPreferencesKey("social_confirm_public_actions")
        val CONFIRM_SENSITIVE_ACTIONS = booleanPreferencesKey("confirm_sensitive_actions")
    }

    val settingsFlow: Flow<AppSettings> = dataStore.data.map { prefs ->
        val legacyPreset = enumValues<MyraVoicePreset>()
            .firstOrNull { it.name == prefs[Keys.VOICE_PRESET] } ?: MyraVoicePreset.AOEDE
        val resolvedVoiceName = VoiceCatalog.resolveVoice(
            prefs[Keys.VOICE_NAME] ?: legacyPreset.apiVoiceName
        ).apiVoiceName
        val primaryLang = prefs[Keys.PREFERRED_LANGUAGE] ?: "English"
        val voiceDefaultLang = prefs[Keys.VOICE_DEFAULT_LANGUAGE]
            ?: if (primaryLang in listOf("English", "Bangla", "Hindi")) primaryLang else "English"

        val rawLegacyText = prefs[Keys.PERSONALITY]
        val rawLegacyVoice = prefs[Keys.VOICE_PERSONALITY]
        val storedUnifiedMode = enumValues<PersonalityMode>()
            .firstOrNull { it.name == prefs[Keys.PERSONALITY_MODE] }
        val resolvedMode = storedUnifiedMode ?: if (rawLegacyText != null || rawLegacyVoice != null) {
            BehaviorProfileRepository.migrateLegacy(rawLegacyText, rawLegacyVoice)
        } else {
            PersonalityMode.DEFAULT
        }

        AppSettings(
            textModelId = ModelCatalog.normalizeTextModelId(prefs[Keys.TEXT_MODEL_ID] ?: ModelCatalog.DEFAULT_TEXT_MODEL),
            customTextModelId = prefs[Keys.CUSTOM_TEXT_MODEL_ID] ?: "",
            useCustomTextModel = prefs[Keys.USE_CUSTOM_TEXT_MODEL] ?: false,
            temperature = (prefs[Keys.TEMPERATURE] ?: 0.7f).coerceIn(0f, 2f),
            maxOutputTokens = (prefs[Keys.MAX_OUTPUT_TOKENS] ?: 4096).coerceIn(128, 8192),
            voiceModelId = prefs[Keys.VOICE_MODEL_ID] ?: ModelCatalog.DEFAULT_LIVE_MODEL,
            customVoiceModelId = prefs[Keys.CUSTOM_VOICE_MODEL_ID] ?: "",
            useCustomVoiceModel = prefs[Keys.USE_CUSTOM_VOICE_MODEL] ?: false,
            voiceName = resolvedVoiceName,
            voicePreset = enumValues<MyraVoicePreset>()
                .firstOrNull { it.apiVoiceName.equals(resolvedVoiceName, ignoreCase = true) }
                ?: legacyPreset,
            vadSensitivity = enumValues<VadSensitivityLevel>()
                .firstOrNull { it.name == prefs[Keys.VAD_SENSITIVITY] } ?: VadSensitivityLevel.LOW,
            interruptionEnabled = prefs[Keys.INTERRUPTION_ENABLED] ?: true,
            autoGainControl = prefs[Keys.AUTO_GAIN_CONTROL] ?: true,
            noiseSuppressionEnabled = prefs[Keys.NOISE_SUPPRESSION] ?: true,
            echoCancellationEnabled = prefs[Keys.ECHO_CANCELLATION] ?: true,
            speakingSpeed = (prefs[Keys.SPEAKING_SPEED] ?: 1.0f).coerceIn(0.75f, 1.5f),
            voiceOutputVolume = (prefs[Keys.VOICE_OUTPUT_VOLUME] ?: 1.0f).coerceIn(0.1f, 1.5f),
            micSensitivityGain = (prefs[Keys.MIC_SENSITIVITY_GAIN] ?: 1.0f).coerceIn(0.5f, 2.0f),
            audioQuality = enumValues<AudioQualityPreference>()
                .firstOrNull { it.name == prefs[Keys.AUDIO_QUALITY] } ?: AudioQualityPreference.BALANCED,
            backgroundListeningEnabled = prefs[Keys.BACKGROUND_LISTENING] ?: false,
            wakePhraseEnabled = prefs[Keys.WAKE_PHRASE_ENABLED] ?: true,
            preferredLanguage = primaryLang,
            voiceLanguageSettings = VoiceLanguageSettings(
                defaultLanguage = voiceDefaultLang,
                autoDetectLanguage = prefs[Keys.VOICE_AUTO_DETECT_LANG] ?: true,
                multilingualConversation = prefs[Keys.VOICE_MULTILINGUAL] ?: true,
                banglaEnglishMixedSpeech = prefs[Keys.VOICE_BANGLISH_MIXED] ?: true,
                regionalPronunciationBoost = prefs[Keys.VOICE_PRONUNCIATION_BOOST] ?: true
            ),
            personality = enumValues<AiPersonality>()
                .firstOrNull { it.name == rawLegacyText }
                ?: BehaviorProfileRepository.toCompatibleAiPersonality(resolvedMode),
            personalityMode = resolvedMode,
            personalityLocked = prefs[Keys.PERSONALITY_LOCKED] ?: true,
            voiceBehavior = VoiceBehaviorConfig(
                personality = enumValues<VoicePersonalityPreset>()
                    .firstOrNull { it.name == rawLegacyVoice }
                    ?: BehaviorProfileRepository.toCompatibleVoicePreset(resolvedMode),
                responseStyle = enumValues<VoiceResponseStyle>()
                    .firstOrNull { it.name == prefs[Keys.VOICE_RESPONSE_STYLE] }
                    ?: VoiceResponseStyle.NATURAL,
                emotionalStyle = enumValues<VoiceEmotionalStyle>()
                    .firstOrNull { it.name == prefs[Keys.VOICE_EMOTIONAL_STYLE] }
                    ?: VoiceEmotionalStyle.SUPPORTIVE,
                explainBeforeSensitiveActions = prefs[Keys.VOICE_EXPLAIN_SENSITIVE] ?: true,
                askWhenInfoMissing = prefs[Keys.VOICE_ASK_MISSING] ?: true,
                avoidRepetition = prefs[Keys.VOICE_AVOID_REPETITION] ?: true,
                rememberContext = prefs[Keys.VOICE_REMEMBER_CONTEXT] ?: true,
                confirmDeviceActions = prefs[Keys.VOICE_CONFIRM_ACTIONS] ?: true,
                greetingPreference = prefs[Keys.VOICE_GREETING_PREF]
                    ?: "Greet me warmly by name when a voice session opens.",
                wakeWordResponse = prefs[Keys.VOICE_WAKE_RESPONSE] ?: "Yes, I'm listening.",
                followUpBehavior = prefs[Keys.VOICE_FOLLOW_UP] ?: false,
                customPrompt = prefs[Keys.VOICE_CUSTOM_PROMPT]
                    ?: VoiceBehaviorConfig.DEFAULT_VOICE_PROMPT
            ),
            themeMode = enumValues<ThemeMode>()
                .firstOrNull { it.name == prefs[Keys.THEME_MODE] } ?: ThemeMode.LIGHT,
            streamingEnabled = prefs[Keys.STREAMING_ENABLED] ?: true,
            markdownEnabled = prefs[Keys.MARKDOWN_ENABLED] ?: true,
            hapticFeedback = prefs[Keys.HAPTIC_FEEDBACK] ?: true,
            saveVoiceTranscripts = prefs[Keys.SAVE_VOICE_TRANSCRIPTS] ?: true,
            textRoutingMode = enumValues<ApiRoutingMode>()
                .firstOrNull { it.name == prefs[Keys.TEXT_ROUTING_MODE] }
                ?: ApiRoutingMode.FIREBASE_AI_LOGIC,
            voiceRoutingMode = enumValues<ApiRoutingMode>()
                .firstOrNull { it.name == prefs[Keys.VOICE_ROUTING_MODE] }
                ?: ApiRoutingMode.FIREBASE_AI_LOGIC,
            textKeyStatus = enumValues<KeyHealthStatus>()
                .firstOrNull { it.name == prefs[Keys.TEXT_KEY_STATUS] }
                ?: KeyHealthStatus.NOT_CONFIGURED,
            voiceKeyStatus = enumValues<KeyHealthStatus>()
                .firstOrNull { it.name == prefs[Keys.VOICE_KEY_STATUS] }
                ?: KeyHealthStatus.NOT_CONFIGURED,
            onboardingLocalCompleted = prefs[Keys.ONBOARDING_LOCAL_COMPLETED] ?: false,
            onboardingStep = (prefs[Keys.ONBOARDING_STEP] ?: 0).coerceIn(0, 15),
            isGuestMode = prefs[Keys.IS_GUEST_MODE] ?: false,
            guestDisplayName = prefs[Keys.GUEST_DISPLAY_NAME]?.ifBlank { "Guest" } ?: "Guest",
            callForYouName = (prefs[Keys.CALL_FOR_YOU_NAME] ?: "").take(40),
            imageModelId = (prefs[Keys.IMAGE_MODEL_ID] ?: ModelCatalog.DEFAULT_IMAGE_MODEL)
                .ifBlank { ModelCatalog.DEFAULT_IMAGE_MODEL },
            dailyBriefingNotificationsEnabled = prefs[Keys.DAILY_BRIEFING_NOTIF] ?: true,
            lowBatteryAlertsEnabled = prefs[Keys.LOW_BATTERY_ALERTS_ENABLED] ?: true,
            lowBatteryThresholdPercent = (prefs[Keys.LOW_BATTERY_THRESHOLD_PERCENT] ?: 20).coerceIn(5, 50),
            wakeWordAlwaysOnEnabled = prefs[Keys.WAKE_WORD_ALWAYS_ON] ?: false,
            wakeWordSoundEffectsEnabled = prefs[Keys.WAKE_WORD_SOUND_EFFECTS] ?: true,
            requireSpeakerVerification = prefs[Keys.REQUIRE_SPEAKER_VERIFICATION] ?: true,
            backgroundOrbEnabled = prefs[Keys.BACKGROUND_ORB_ENABLED] ?: false,
            apiKeyCloudSyncEnabled = prefs[Keys.API_KEY_CLOUD_SYNC_ENABLED] ?: true,
            lastApiKeySyncAtMillis = prefs[Keys.LAST_API_KEY_SYNC_AT_MILLIS] ?: 0L,
            localApiKeyUpdatedAtMillis = prefs[Keys.LOCAL_API_KEY_UPDATED_AT_MILLIS] ?: 0L,
            socialAutoPublishEnabled = prefs[Keys.SOCIAL_AUTO_PUBLISH_ENABLED] ?: false,
            socialConfirmPublicActions = prefs[Keys.SOCIAL_CONFIRM_PUBLIC_ACTIONS] ?: true,
            confirmSensitiveActions = prefs[Keys.CONFIRM_SENSITIVE_ACTIONS] ?: true
        )
    }

    suspend fun updateTextModelConfig(
        modelId: String,
        customModelId: String,
        useCustomModel: Boolean,
        temperature: Float,
        maxOutputTokens: Int
    ) {
        dataStore.edit { prefs ->
            prefs[Keys.TEXT_MODEL_ID] = ModelCatalog.normalizeTextModelId(modelId)
            prefs[Keys.CUSTOM_TEXT_MODEL_ID] = customModelId.trim()
            prefs[Keys.USE_CUSTOM_TEXT_MODEL] = useCustomModel
            prefs[Keys.TEMPERATURE] = temperature.coerceIn(0f, 2f)
            prefs[Keys.MAX_OUTPUT_TOKENS] = maxOutputTokens.coerceIn(128, 8192)
        }
    }

    suspend fun setActiveTextModel(modelId: String, isCustom: Boolean = false) {
        dataStore.edit { prefs ->
            if (isCustom) {
                prefs[Keys.CUSTOM_TEXT_MODEL_ID] = modelId.trim()
                prefs[Keys.USE_CUSTOM_TEXT_MODEL] = true
            } else {
                prefs[Keys.TEXT_MODEL_ID] = ModelCatalog.normalizeTextModelId(modelId)
                prefs[Keys.USE_CUSTOM_TEXT_MODEL] = false
            }
        }
    }

    suspend fun updateVoiceConfig(
        voiceModelId: String,
        customVoiceModelId: String,
        useCustomVoiceModel: Boolean,
        voicePreset: MyraVoicePreset,
        vadSensitivity: VadSensitivityLevel,
        interruptionEnabled: Boolean,
        autoGainControl: Boolean
    ) {
        dataStore.edit { prefs ->
            prefs[Keys.VOICE_MODEL_ID] = voiceModelId.ifBlank { ModelCatalog.DEFAULT_LIVE_MODEL }
            prefs[Keys.CUSTOM_VOICE_MODEL_ID] = customVoiceModelId.trim()
            prefs[Keys.USE_CUSTOM_VOICE_MODEL] = useCustomVoiceModel
            prefs[Keys.VOICE_PRESET] = voicePreset.name
            if (prefs[Keys.VOICE_NAME].isNullOrBlank()) {
                prefs[Keys.VOICE_NAME] = voicePreset.apiVoiceName
            }
            prefs[Keys.VAD_SENSITIVITY] = vadSensitivity.name
            prefs[Keys.INTERRUPTION_ENABLED] = interruptionEnabled
            prefs[Keys.AUTO_GAIN_CONTROL] = autoGainControl
        }
    }

    suspend fun setSelectedVoiceName(voiceNameOrId: String) {
        val resolved = VoiceCatalog.resolveVoice(voiceNameOrId)
        dataStore.edit { prefs ->
            prefs[Keys.VOICE_NAME] = resolved.apiVoiceName
            enumValues<MyraVoicePreset>()
                .firstOrNull { it.apiVoiceName.equals(resolved.apiVoiceName, ignoreCase = true) }
                ?.let { prefs[Keys.VOICE_PRESET] = it.name }
        }
    }

    suspend fun setVoicePreset(preset: MyraVoicePreset) {
        dataStore.edit { prefs ->
            prefs[Keys.VOICE_PRESET] = preset.name
            prefs[Keys.VOICE_NAME] = preset.apiVoiceName
        }
    }

    suspend fun updateVoiceAudioPreferences(
        speakingSpeed: Float,
        outputVolume: Float,
        micSensitivityGain: Float,
        audioQuality: AudioQualityPreference,
        vadSensitivity: VadSensitivityLevel,
        interruptionEnabled: Boolean,
        autoGainControl: Boolean,
        noiseSuppressionEnabled: Boolean,
        echoCancellationEnabled: Boolean,
        backgroundListeningEnabled: Boolean,
        wakePhraseEnabled: Boolean
    ) {
        dataStore.edit { prefs ->
            prefs[Keys.SPEAKING_SPEED] = speakingSpeed.coerceIn(0.75f, 1.5f)
            prefs[Keys.VOICE_OUTPUT_VOLUME] = outputVolume.coerceIn(0.1f, 1.5f)
            prefs[Keys.MIC_SENSITIVITY_GAIN] = micSensitivityGain.coerceIn(0.5f, 2.0f)
            prefs[Keys.AUDIO_QUALITY] = audioQuality.name
            prefs[Keys.VAD_SENSITIVITY] = vadSensitivity.name
            prefs[Keys.INTERRUPTION_ENABLED] = interruptionEnabled
            prefs[Keys.AUTO_GAIN_CONTROL] = autoGainControl
            prefs[Keys.NOISE_SUPPRESSION] = noiseSuppressionEnabled
            prefs[Keys.ECHO_CANCELLATION] = echoCancellationEnabled
            prefs[Keys.BACKGROUND_LISTENING] = backgroundListeningEnabled
            prefs[Keys.WAKE_PHRASE_ENABLED] = wakePhraseEnabled
        }
    }

    suspend fun setBackgroundListeningEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.BACKGROUND_LISTENING] = enabled }
    }

    suspend fun updateVoiceLanguageSettings(config: VoiceLanguageSettings) {
        dataStore.edit { prefs ->
            prefs[Keys.VOICE_DEFAULT_LANGUAGE] = config.defaultLanguage
            prefs[Keys.VOICE_AUTO_DETECT_LANG] = config.autoDetectLanguage
            prefs[Keys.VOICE_MULTILINGUAL] = config.multilingualConversation
            prefs[Keys.VOICE_BANGLISH_MIXED] = config.banglaEnglishMixedSpeech
            prefs[Keys.VOICE_PRONUNCIATION_BOOST] = config.regionalPronunciationBoost
            prefs[Keys.PREFERRED_LANGUAGE] = config.defaultLanguage
        }
    }

    suspend fun updateVoiceBehaviorConfig(config: VoiceBehaviorConfig) {
        dataStore.edit { prefs ->
            prefs[Keys.VOICE_PERSONALITY] = config.personality.name
            prefs[Keys.VOICE_RESPONSE_STYLE] = config.responseStyle.name
            prefs[Keys.VOICE_EMOTIONAL_STYLE] = config.emotionalStyle.name
            prefs[Keys.VOICE_EXPLAIN_SENSITIVE] = config.explainBeforeSensitiveActions
            prefs[Keys.VOICE_ASK_MISSING] = config.askWhenInfoMissing
            prefs[Keys.VOICE_AVOID_REPETITION] = config.avoidRepetition
            prefs[Keys.VOICE_REMEMBER_CONTEXT] = config.rememberContext
            prefs[Keys.VOICE_CONFIRM_ACTIONS] = config.confirmDeviceActions
            prefs[Keys.VOICE_GREETING_PREF] = config.greetingPreference.take(180)
            prefs[Keys.VOICE_WAKE_RESPONSE] = config.wakeWordResponse.take(100)
            prefs[Keys.VOICE_FOLLOW_UP] = config.followUpBehavior
            prefs[Keys.VOICE_CUSTOM_PROMPT] = config.customPrompt.take(2000)
        }
    }

    suspend fun setPreferredLanguage(language: String) {
        val clean = language.ifBlank { "English" }
        dataStore.edit { prefs ->
            prefs[Keys.PREFERRED_LANGUAGE] = clean
            if (clean in listOf("English", "Bangla", "Hindi")) {
                prefs[Keys.VOICE_DEFAULT_LANGUAGE] = clean
            }
        }
    }

    suspend fun setPersonalityMode(mode: PersonalityMode) {
        dataStore.edit { prefs ->
            prefs[Keys.PERSONALITY_MODE] = mode.name
            prefs[Keys.PERSONALITY_LOCKED] = true
            prefs[Keys.PERSONALITY_MIGRATION_DONE] = true
            prefs[Keys.PERSONALITY] = BehaviorProfileRepository.toCompatibleAiPersonality(mode).name
            prefs[Keys.VOICE_PERSONALITY] = BehaviorProfileRepository.toCompatibleVoicePreset(mode).name
        }
    }

    suspend fun migrateLegacyPersonalityIfNeeded(): PersonalityMode {
        var resolvedResult = PersonalityMode.DEFAULT
        dataStore.edit { prefs ->
            val alreadyMigrated = prefs[Keys.PERSONALITY_MIGRATION_DONE] ?: false
            val existingUnified = enumValues<PersonalityMode>()
                .firstOrNull { it.name == prefs[Keys.PERSONALITY_MODE] }
            if (alreadyMigrated && existingUnified != null) {
                resolvedResult = existingUnified
                return@edit
            }
            val legacyText = prefs[Keys.PERSONALITY]
            val legacyVoice = prefs[Keys.VOICE_PERSONALITY]
            val migrated = existingUnified ?: if (legacyText != null || legacyVoice != null) {
                BehaviorProfileRepository.migrateLegacy(legacyText, legacyVoice)
            } else {
                PersonalityMode.DEFAULT
            }
            prefs[Keys.PERSONALITY_MODE] = migrated.name
            prefs[Keys.PERSONALITY_LOCKED] = true
            prefs[Keys.PERSONALITY_MIGRATION_DONE] = true
            prefs[Keys.PERSONALITY] = BehaviorProfileRepository.toCompatibleAiPersonality(migrated).name
            prefs[Keys.VOICE_PERSONALITY] = BehaviorProfileRepository.toCompatibleVoicePreset(migrated).name
            resolvedResult = migrated
        }
        return resolvedResult
    }

    suspend fun setPersonality(personality: AiPersonality) {
        val mapped = BehaviorProfileRepository.migrateLegacy(personality.name, null)
        setPersonalityMode(mapped)
    }

    suspend fun setThemeMode(themeMode: ThemeMode) {
        dataStore.edit { it[Keys.THEME_MODE] = themeMode.name }
    }

    suspend fun updateChatBehavior(
        streamingEnabled: Boolean,
        markdownEnabled: Boolean,
        hapticFeedback: Boolean,
        saveVoiceTranscripts: Boolean
    ) {
        dataStore.edit { prefs ->
            prefs[Keys.STREAMING_ENABLED] = streamingEnabled
            prefs[Keys.MARKDOWN_ENABLED] = markdownEnabled
            prefs[Keys.HAPTIC_FEEDBACK] = hapticFeedback
            prefs[Keys.SAVE_VOICE_TRANSCRIPTS] = saveVoiceTranscripts
        }
    }

    suspend fun setRoutingModes(textMode: ApiRoutingMode, voiceMode: ApiRoutingMode) {
        dataStore.edit { prefs ->
            prefs[Keys.TEXT_ROUTING_MODE] = textMode.name
            prefs[Keys.VOICE_ROUTING_MODE] = voiceMode.name
            prefs[Keys.LOCAL_API_KEY_UPDATED_AT_MILLIS] = System.currentTimeMillis()
        }
    }

    suspend fun setOnboardingStep(step: Int) {
        dataStore.edit { it[Keys.ONBOARDING_STEP] = step.coerceIn(0, 15) }
    }

    suspend fun setOnboardingLocalCompleted(completed: Boolean) {
        dataStore.edit { it[Keys.ONBOARDING_LOCAL_COMPLETED] = completed }
    }

    suspend fun setGuestMode(enabled: Boolean) {
        dataStore.edit { it[Keys.IS_GUEST_MODE] = enabled }
    }

    suspend fun setGuestDisplayName(name: String) {
        val clean = name.trim().ifEmpty { "Guest" }.take(80)
        dataStore.edit { it[Keys.GUEST_DISPLAY_NAME] = clean }
    }

    suspend fun setCallForYouName(name: String) {
        val clean = name.trim().take(40)
        dataStore.edit { it[Keys.CALL_FOR_YOU_NAME] = clean }
    }

    suspend fun setImageModelId(modelId: String) {
        val clean = modelId.trim().ifBlank { ModelCatalog.DEFAULT_IMAGE_MODEL }.take(120)
        dataStore.edit { it[Keys.IMAGE_MODEL_ID] = clean }
    }

    suspend fun setDailyBriefingNotificationsEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.DAILY_BRIEFING_NOTIF] = enabled }
    }

    suspend fun setLowBatteryAlertConfig(
        enabled: Boolean? = null,
        thresholdPercent: Int? = null
    ) {
        dataStore.edit { prefs ->
            enabled?.let { prefs[Keys.LOW_BATTERY_ALERTS_ENABLED] = it }
            thresholdPercent?.let { prefs[Keys.LOW_BATTERY_THRESHOLD_PERCENT] = it.coerceIn(5, 50) }
        }
    }

    suspend fun setWakeWordAlwaysOnEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.WAKE_WORD_ALWAYS_ON] = enabled
            if (enabled) prefs[Keys.BACKGROUND_LISTENING] = true
        }
    }

    suspend fun setWakeWordSoundEffectsEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.WAKE_WORD_SOUND_EFFECTS] = enabled }
    }

    suspend fun setRequireSpeakerVerification(enabled: Boolean) {
        dataStore.edit { it[Keys.REQUIRE_SPEAKER_VERIFICATION] = enabled }
    }

    suspend fun setBackgroundOrbEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.BACKGROUND_ORB_ENABLED] = enabled }
    }

    suspend fun setSocialAutomationPolicy(
        autoPublishEnabled: Boolean? = null,
        confirmPublicActions: Boolean? = null
    ) {
        dataStore.edit { prefs ->
            autoPublishEnabled?.let { prefs[Keys.SOCIAL_AUTO_PUBLISH_ENABLED] = it }
            confirmPublicActions?.let { prefs[Keys.SOCIAL_CONFIRM_PUBLIC_ACTIONS] = it }
        }
    }

    suspend fun saveTextApiKey(plainKey: String, status: KeyHealthStatus) {
        val encrypted = cryptoManager.encrypt(plainKey.trim())
        dataStore.edit { prefs ->
            prefs[Keys.ENCRYPTED_TEXT_API_KEY] = encrypted
            prefs[Keys.TEXT_KEY_STATUS] = status.name
            prefs[Keys.LOCAL_API_KEY_UPDATED_AT_MILLIS] = System.currentTimeMillis()
        }
    }

    suspend fun saveVoiceApiKey(plainKey: String, status: KeyHealthStatus) {
        val encrypted = cryptoManager.encrypt(plainKey.trim())
        dataStore.edit { prefs ->
            prefs[Keys.ENCRYPTED_VOICE_API_KEY] = encrypted
            prefs[Keys.VOICE_KEY_STATUS] = status.name
            prefs[Keys.LOCAL_API_KEY_UPDATED_AT_MILLIS] = System.currentTimeMillis()
        }
    }

    suspend fun updateTextKeyStatus(status: KeyHealthStatus) {
        dataStore.edit { prefs ->
            prefs[Keys.TEXT_KEY_STATUS] = status.name
            prefs[Keys.LOCAL_API_KEY_UPDATED_AT_MILLIS] = System.currentTimeMillis()
        }
    }

    suspend fun updateVoiceKeyStatus(status: KeyHealthStatus) {
        dataStore.edit { prefs ->
            prefs[Keys.VOICE_KEY_STATUS] = status.name
            prefs[Keys.LOCAL_API_KEY_UPDATED_AT_MILLIS] = System.currentTimeMillis()
        }
    }

    suspend fun clearTextApiKey() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.ENCRYPTED_TEXT_API_KEY)
            prefs[Keys.TEXT_KEY_STATUS] = KeyHealthStatus.NOT_CONFIGURED.name
            prefs[Keys.TEXT_ROUTING_MODE] = ApiRoutingMode.FIREBASE_AI_LOGIC.name
            prefs[Keys.LOCAL_API_KEY_UPDATED_AT_MILLIS] = System.currentTimeMillis()
        }
    }

    suspend fun clearVoiceApiKey() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.ENCRYPTED_VOICE_API_KEY)
            prefs[Keys.VOICE_KEY_STATUS] = KeyHealthStatus.NOT_CONFIGURED.name
            prefs[Keys.VOICE_ROUTING_MODE] = ApiRoutingMode.FIREBASE_AI_LOGIC.name
            prefs[Keys.LOCAL_API_KEY_UPDATED_AT_MILLIS] = System.currentTimeMillis()
        }
    }

    suspend fun setApiKeyCloudSyncEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.API_KEY_CLOUD_SYNC_ENABLED] = enabled
        }
    }

    suspend fun markApiKeySynced(syncedAtMillis: Long = System.currentTimeMillis()) {
        dataStore.edit { prefs ->
            prefs[Keys.LAST_API_KEY_SYNC_AT_MILLIS] = syncedAtMillis
        }
    }

    suspend fun restoreSyncedApiKeys(
        plainTextKey: String,
        plainVoiceKey: String,
        textRoutingMode: ApiRoutingMode,
        voiceRoutingMode: ApiRoutingMode,
        textKeyStatus: KeyHealthStatus,
        voiceKeyStatus: KeyHealthStatus,
        syncEnabled: Boolean,
        remoteUpdatedAtMillis: Long,
        syncedAtMillis: Long = System.currentTimeMillis()
    ) {
        val cleanText = plainTextKey.trim()
        val cleanVoice = plainVoiceKey.trim()
        val encryptedText = if (cleanText.isNotEmpty()) cryptoManager.encrypt(cleanText) else ""
        val encryptedVoice = if (cleanVoice.isNotEmpty()) cryptoManager.encrypt(cleanVoice) else ""

        dataStore.edit { prefs ->
            if (encryptedText.isNotEmpty()) {
                prefs[Keys.ENCRYPTED_TEXT_API_KEY] = encryptedText
                prefs[Keys.TEXT_KEY_STATUS] = textKeyStatus.name
                prefs[Keys.TEXT_ROUTING_MODE] = textRoutingMode.name
            } else {
                prefs.remove(Keys.ENCRYPTED_TEXT_API_KEY)
                prefs[Keys.TEXT_KEY_STATUS] = KeyHealthStatus.NOT_CONFIGURED.name
                prefs[Keys.TEXT_ROUTING_MODE] = ApiRoutingMode.FIREBASE_AI_LOGIC.name
            }

            if (encryptedVoice.isNotEmpty()) {
                prefs[Keys.ENCRYPTED_VOICE_API_KEY] = encryptedVoice
                prefs[Keys.VOICE_KEY_STATUS] = voiceKeyStatus.name
                prefs[Keys.VOICE_ROUTING_MODE] = voiceRoutingMode.name
            } else {
                prefs.remove(Keys.ENCRYPTED_VOICE_API_KEY)
                prefs[Keys.VOICE_KEY_STATUS] = KeyHealthStatus.NOT_CONFIGURED.name
                prefs[Keys.VOICE_ROUTING_MODE] = ApiRoutingMode.FIREBASE_AI_LOGIC.name
            }

            prefs[Keys.API_KEY_CLOUD_SYNC_ENABLED] = syncEnabled
            prefs[Keys.LOCAL_API_KEY_UPDATED_AT_MILLIS] = remoteUpdatedAtMillis.coerceAtLeast(0L)
            prefs[Keys.LAST_API_KEY_SYNC_AT_MILLIS] = syncedAtMillis
        }
    }

    suspend fun getDecryptedTextApiKey(): String {
        val encrypted = dataStore.data.first()[Keys.ENCRYPTED_TEXT_API_KEY].orEmpty()
        return cryptoManager.decrypt(encrypted)
    }

    suspend fun getDecryptedVoiceApiKey(): String {
        val encrypted = dataStore.data.first()[Keys.ENCRYPTED_VOICE_API_KEY].orEmpty()
        return cryptoManager.decrypt(encrypted)
    }

    suspend fun setConfirmSensitiveActions(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.CONFIRM_SENSITIVE_ACTIONS] = enabled
        }
    }

    suspend fun clearAllLocalCredentialsAndSettings() {
        dataStore.edit { it.clear() }
    }
}
