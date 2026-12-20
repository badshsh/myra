/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.example.alarms.AlarmTimerManager
import com.example.alarms.AlarmTimerRepository
import com.example.automation.AutomationEngine
import com.example.automation.AutomationRepository
import com.example.data.repository.SettingsRepository
import com.example.device.DeviceCommandEngine
import com.example.domain.model.AiPersonality
import com.example.domain.model.AppSettings
import com.example.domain.model.ChatMessage
import com.example.domain.model.MessageRole
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserProfile
import com.example.gemini.GeminiTextService
import com.example.gemini.VoiceToolRegistry
import com.example.personality.BehaviorController
import com.example.personality.BehaviorProfileRepository
import com.example.personality.PersonalityMode
import com.example.personality.PersonalityModeManager
import com.example.personality.ResponseStyleProcessor
import com.example.reminders.ReminderRepository
import com.example.reminders.ReminderScheduler
import com.example.security.KeystoreCryptoManager
import com.example.settings.BehaviorSettingsContent
import com.example.settings.SettingsHubContent
import com.example.settings.SettingsSection
import com.example.tasks.AgentTaskRepository
import com.example.ui.theme.MyraTheme
import com.example.voice.commands.VoiceToolExecutor
import com.example.voice.personality.VoicePersonalityPreset
import com.example.voice.wakeword.WakeListenerState
import com.google.firebase.ai.type.FunctionCallPart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PersonalitySystemTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun newTestSettingsRepository(prefix: String): SettingsRepository {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dsFile = File(context.filesDir, "${prefix}_${System.nanoTime()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { dsFile }
        )
        return SettingsRepository(dataStore, KeystoreCryptoManager())
    }

    @Test
    fun `all 13 personality modes resolve aliases and map to calibrated behavior profiles`() {
        val repo = BehaviorProfileRepository()
        assertEquals(13, PersonalityMode.entries.size)

        PersonalityMode.entries.forEach { mode ->
            val profile = repo.getProfile(mode)
            assertEquals(mode, profile.mode)
            assertTrue(mode.displayName.isNotBlank())
            assertTrue(mode.modeDescription.isNotBlank())
            assertTrue(mode.behaviorDescription.isNotBlank())
            assertTrue(mode.communicationStyle.isNotBlank())
            assertTrue(mode.voiceStyle.isNotBlank())
            assertEquals(mode, PersonalityMode.fromInput(mode.displayName))
            assertEquals(mode, PersonalityMode.fromInput(mode.name))
        }

        assertEquals(PersonalityMode.FUNNY, PersonalityMode.fromInput("Activate Funny Mode"))
        assertEquals(PersonalityMode.SCI_FI, PersonalityMode.fromInput("sci-fi"))
        assertEquals(PersonalityMode.AI_ASSISTANT, PersonalityMode.fromInput("assistant"))
        assertEquals(PersonalityMode.AFFECTIONATE, PersonalityMode.fromInput("sweet"))
        assertEquals(PersonalityMode.GF, PersonalityMode.fromInput("gf mode"))
        assertEquals(PersonalityMode.GF, PersonalityMode.fromInput("girlfriend"))
        assertEquals(PersonalityMode.TEACHER, PersonalityMode.fromInput("tutor"))
        assertEquals(PersonalityMode.MOTIVATIONAL, PersonalityMode.fromInput("inspire"))
        assertEquals(PersonalityMode.PROFESSIONAL, PersonalityMode.fromInput("executive"))
    }

    @Test
    fun `legacy personality migration maps old text and voice settings safely`() {
        assertEquals(
            PersonalityMode.PROFESSIONAL,
            BehaviorProfileRepository.migrateLegacy(AiPersonality.CONCISE.name, VoicePersonalityPreset.FORMAL.name)
        )
        assertEquals(
            PersonalityMode.AI_ASSISTANT,
            BehaviorProfileRepository.migrateLegacy(AiPersonality.TECHNICAL.name, VoicePersonalityPreset.PROFESSIONAL.name)
        )
        assertEquals(
            PersonalityMode.FUNNY,
            BehaviorProfileRepository.migrateLegacy(AiPersonality.CREATIVE.name, VoicePersonalityPreset.FUNNY.name)
        )
        assertEquals(
            PersonalityMode.DRAMATIC,
            BehaviorProfileRepository.migrateLegacy(AiPersonality.CREATIVE.name, VoicePersonalityPreset.FRIENDLY.name)
        )
        assertEquals(
            PersonalityMode.CARING,
            BehaviorProfileRepository.migrateLegacy(AiPersonality.BALANCED.name, VoicePersonalityPreset.CARING.name)
        )
        assertEquals(
            PersonalityMode.MOTIVATIONAL,
            BehaviorProfileRepository.migrateLegacy(AiPersonality.BALANCED.name, VoicePersonalityPreset.ENERGETIC.name)
        )
        assertEquals(
            PersonalityMode.DEFAULT,
            BehaviorProfileRepository.migrateLegacy(null, null)
        )

        val legacyProfile = UserProfile(personality = AiPersonality.CONCISE.name, personalityMode = "")
        assertEquals(PersonalityMode.PROFESSIONAL, legacyProfile.resolvedPersonalityMode())
    }

    @Test
    fun `datastore legacy migration upgrades stored keys cleanly and locks persistent mode`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dsFile = File(context.filesDir, "legacy_mig_${System.nanoTime()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { dsFile }
        )

        // Seed only legacy preferences without unified key
        dataStore.edit { prefs ->
            prefs[stringPreferencesKey("ai_personality")] = AiPersonality.TECHNICAL.name
            prefs[stringPreferencesKey("voice_personality")] = VoicePersonalityPreset.CALM.name
        }

        val repo = SettingsRepository(dataStore, KeystoreCryptoManager())
        repo.migrateLegacyPersonalityIfNeeded()
        val migrated = repo.settingsFlow.first()
        assertEquals(PersonalityMode.CALM, migrated.personalityMode)
        assertTrue(migrated.personalityLocked)

        // Switch model across providers -> Personality Lock preserves selected mode
        repo.setPersonalityMode(PersonalityMode.SCI_FI)
        repo.updateTextModelConfig("openai/gpt-4o", "", false, 0.7f, 2048)
        repo.updateTextModelConfig("deepseek/deepseek-chat", "", false, 0.7f, 2048)
        repo.updateTextModelConfig("x-ai/grok-2", "", false, 0.7f, 2048)
        repo.updateTextModelConfig("google/gemini-2.5-flash", "", false, 0.7f, 2048)

        val afterSwitches = repo.settingsFlow.first()
        assertEquals(PersonalityMode.SCI_FI, afterSwitches.personalityMode)
        assertEquals("google/gemini-2.5-flash", afterSwitches.activeTextModel)

        // Non-explicit automatic change is blocked by PersonalityModeManager
        val manager = PersonalityModeManager(repo, BehaviorProfileRepository())
        val blocked = manager.activateMode(PersonalityMode.FUNNY, explicitUserAction = false)
        assertFalse(blocked.success)
        assertEquals(PersonalityMode.SCI_FI, manager.getActiveMode())
    }

    @Test
    fun `response style processor enforces priority order, openrouter parity, live voice parity, and serious safety restraint`() {
        val profileRepo = BehaviorProfileRepository()
        val controller = BehaviorController(profileRepo)
        val processor = ResponseStyleProcessor(controller)
        val settingsRepo = newTestSettingsRepository("processor_parity")
        val textService = GeminiTextService(settingsRepo, OkHttpClient(), processor)

        val funnyOpenRouterSettings = AppSettings(
            personalityMode = PersonalityMode.FUNNY,
            personalityLocked = true,
            textModelId = "openai/gpt-4o",
            preferredLanguage = "English"
        )

        val normalInstruction = textService.buildSystemDirectiveText(
            settings = funnyOpenRouterSettings,
            memoryContext = "User prefers short code snippets.",
            toolsEnabled = true,
            userPrompt = "Explain dependency injection like we're at a coffee shop"
        )

        // Priority sections exist in strict descending order
        val p1 = normalInstruction.indexOf("1. GLOBAL SAFETY RULES")
        val p2 = normalInstruction.indexOf("2. SYSTEM-LEVEL INSTRUCTIONS")
        val p3 = normalInstruction.indexOf("3. USER PERMISSIONS & PRIVACY")
        val p4 = normalInstruction.indexOf("4. SELECTED PERSONALITY PROFILE")
        val p5 = normalInstruction.indexOf("5. CONVERSATION CONTEXT")
        val p6 = normalInstruction.indexOf("6. INDIVIDUAL RESPONSE STYLE")
        assertTrue(p1 in 0 until p2)
        assertTrue(p2 < p3)
        assertTrue(p3 < p4)
        assertTrue(p4 < p5)
        assertTrue(p5 < p6)
        assertTrue(normalInstruction.contains("Funny Mode"))
        assertTrue(normalInstruction.contains("User prefers short code snippets."))
        assertTrue(normalInstruction.contains("manage_personality_mode"))
        assertFalse(normalInstruction.contains("humorLevel"))
        assertFalse(normalInstruction.contains("BehaviorResponseStyle"))

        // OpenRouter request body carries the exact unified system instruction
        val openRouterBody = textService.buildOpenRouterRequestBody(
            history = listOf(ChatMessage(id = "1", role = MessageRole.USER.name, content = "Hi")),
            prompt = "Tell me a tech joke",
            attachedImage = null,
            settings = funnyOpenRouterSettings,
            memoryContext = "Remember my Kotlin project."
        )
        assertEquals("openai/gpt-4o", openRouterBody.getString("model"))
        val systemMsg = openRouterBody.getJSONArray("messages").getJSONObject(0).getString("content")
        assertTrue(systemMsg.contains("LOCKED: Funny Mode"))
        assertTrue(systemMsg.contains("Remember my Kotlin project."))

        // Serious context temporarily enforces safety restraint while preserving locked mode in settings
        val emergencyInstruction = textService.buildSystemDirectiveText(
            settings = funnyOpenRouterSettings,
            userPrompt = "My dad is having severe chest pain and an ambulance is on the way"
        )
        assertTrue(emergencyInstruction.contains("SERIOUS CONTEXT DETECTED"))
        assertEquals(PersonalityMode.FUNNY, funnyOpenRouterSettings.personalityMode)

        val liveProfile = com.example.domain.model.UserProfile(
            userId = "u_1",
            fullName = "Sabbir Khan",
            username = "sabbir_dev",
            country = "Bangladesh",
            bio = "Android & AI builder",
            preferredLanguage = "Bangla",
            callForYouName = "Captain",
            preferredTextModelId = "gemini-3.8-flash",
            preferredVoiceModelId = "gemini-2.5-flash-native-audio-preview-12-2025",
            preferredImageModelId = "gemini-3-pro-image"
        )
        val profileLinkedTextInstruction = textService.buildSystemDirectiveText(
            settings = funnyOpenRouterSettings,
            memoryContext = "User prefers short code snippets.",
            toolsEnabled = true,
            userPrompt = "Say hi",
            userProfile = liveProfile
        )
        assertTrue(profileLinkedTextInstruction.contains("Captain"))
        assertTrue(profileLinkedTextInstruction.contains("openai/gpt-4o") || profileLinkedTextInstruction.contains("gemini-3.8-flash"))
        assertTrue(profileLinkedTextInstruction.contains("Nano Banana Pro"))

        val liveInstruction = processor.buildLiveVoiceSystemInstruction(
            settings = funnyOpenRouterSettings,
            userName = "Sabbir",
            memoryContext = "Remember my Kotlin project.",
            userProfile = liveProfile
        )
        assertTrue(liveInstruction.contains("LOCKED: Funny Mode"))
        assertTrue(liveInstruction.contains("comedic timing"))
        assertTrue(liveInstruction.contains("manage_personality_mode"))
        assertTrue(liveInstruction.contains("youtube_control"))
        assertTrue(liveInstruction.contains("@sabbir_dev"))
        assertTrue(liveInstruction.contains("Bangladesh"))
        assertTrue(liveInstruction.contains("Android & AI builder"))
        assertTrue(liveInstruction.contains("Captain"))
        assertTrue(liveInstruction.contains("Nano Banana Pro"))
        assertTrue(liveInstruction.contains("Remember my Kotlin project."))
    }

    @Test
    fun `voice and chat commands activate personality modes via manage_personality_mode and update_voice_settings`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val engine = DeviceCommandEngine(app)
        val reminderScheduler = ReminderScheduler(app, ReminderRepository(app))
        val alarmManager = AlarmTimerManager(app, AlarmTimerRepository(app))
        val automationEngine = AutomationEngine(app, AutomationRepository(app), engine)
        val settingsRepo = newTestSettingsRepository("cmd_exec")
        val executor = VoiceToolExecutor(
            deviceCommandEngine = engine,
            reminderScheduler = reminderScheduler,
            alarmTimerManager = alarmManager,
            automationEngine = automationEngine,
            settingsRepository = settingsRepo,
            agentTaskRepository = AgentTaskRepository(app)
        )

        // 1. Registered in VoiceToolRegistry
        assertEquals(99, VoiceToolRegistry.declarations.size)

        // 2. Activate Dramatic Mode via manage_personality_mode
        val switchReport = executor.execute(
            FunctionCallPart(
                name = "manage_personality_mode",
                args = mapOf(
                    "action" to JsonPrimitive("set_mode"),
                    "mode" to JsonPrimitive("Dramatic Mode")
                ),
                id = "pers_1"
            )
        )
        assertTrue(switchReport.requiresSessionRefresh)
        assertTrue(switchReport.summaryNote.contains("Dramatic Mode"))
        assertEquals(PersonalityMode.DRAMATIC, settingsRepo.settingsFlow.first().personalityMode)

        // 3. Query active mode without throttle
        val queryReport = executor.execute(
            FunctionCallPart(
                name = "manage_personality_mode",
                args = mapOf("action" to JsonPrimitive("get_active_mode")),
                id = "pers_2"
            )
        )
        assertFalse(queryReport.requiresSessionRefresh)
        assertTrue(queryReport.summaryNote.contains("Dramatic Mode"))

        // 4. Legacy update_voice_settings personality routes through unified PersonalityModeManager
        val legacyToolReport = executor.execute(
            FunctionCallPart(
                name = "update_voice_settings",
                args = mapOf("personality" to JsonPrimitive("Teacher")),
                id = "pers_3"
            )
        )
        assertTrue(legacyToolReport.requiresSessionRefresh)
        assertEquals(PersonalityMode.TEACHER, settingsRepo.settingsFlow.first().personalityMode)
    }

    @Test
    fun `settings behavior screen renders all 13 personality cards including GF Mode and updates active locked mode`() {
        var activeMode = PersonalityMode.DEFAULT
        composeTestRule.setContent {
            MyraTheme(themeMode = ThemeMode.DARK) {
                BehaviorSettingsContent(
                    activeMode = activeMode,
                    isLocked = true,
                    feedbackMessage = null,
                    onSelectMode = { activeMode = it },
                    onBack = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("behavior_active_indicator")
            .assertIsDisplayed()
            .assertTextContains("Default Mode", substring = true)

        // Scroll to and click Sci-Fi Mode card
        composeTestRule.onNodeWithTag("behavior_mode_sci_fi")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        assertEquals(PersonalityMode.SCI_FI, activeMode)

        // Scroll to Affectionate Mode card and verify key explanatory metadata renders
        composeTestRule.onNodeWithTag("behavior_mode_affectionate")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Affectionate Mode").assertIsDisplayed()

        // Scroll to GF Mode card and verify it renders & selects GF mode
        composeTestRule.onNodeWithTag("behavior_mode_gf")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertEquals(PersonalityMode.GF, activeMode)
        composeTestRule.onNodeWithText("GF Mode").assertIsDisplayed()

        val gfPrompt = com.example.voice.session.ActivationAnnouncementSelector().next(PersonalityMode.GF)
        assertTrue(gfPrompt.phrase.isNotBlank())
        assertTrue(gfPrompt.styleGuidance.contains("warm", ignoreCase = true))
    }

    @Test
    fun `settings hub exposes single unified Behavior menu entry`() {
        var openedSection: SettingsSection? = null
        composeTestRule.setContent {
            MyraTheme(themeMode = ThemeMode.LIGHT) {
                SettingsHubContent(
                    isGuest = false,
                    profile = null,
                    settings = AppSettings(personalityMode = PersonalityMode.AI_ASSISTANT),
                    wakeEnrolled = false,
                    wakeListenerState = WakeListenerState.ARMED,
                    isOrbOverlayVisible = false,
                    onOpenSection = { openedSection = it },
                    onOpenSidebar = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_behavior"))
        composeTestRule.onNodeWithTag("settings_behavior")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertEquals(SettingsSection.BEHAVIOR, openedSection)
    }
}
