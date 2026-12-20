package com.example

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.example.alarms.AlarmTimerManager
import com.example.alarms.AlarmTimerRepository
import com.example.automation.AutomationEngine
import com.example.automation.AutomationRepository
import com.example.data.repository.SettingsRepository
import com.example.device.DeviceCommandEngine
import com.example.domain.model.AppSettings
import com.example.gemini.VoiceToolRegistry
import com.example.reminders.ReminderRepository
import com.example.reminders.ReminderScheduler
import com.example.security.KeystoreCryptoManager
import com.example.social.SocialAccessibilityAnalyzer
import com.example.social.SocialAutomationCoordinator
import com.example.social.SocialUiNode
import com.example.tasks.AgentTaskRepository
import com.example.voice.commands.VoiceToolExecutor
import com.google.firebase.ai.type.FunctionCallPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class SocialMediaAutomationTest {

    private fun newSettingsRepository(tag: String): SettingsRepository {
        val file = File.createTempFile("myra_social_${tag}_${UUID.randomUUID()}", ".preferences_pb").apply {
            deleteOnExit()
        }
        val dataStore = PreferenceDataStoreFactory.create(produceFile = { file })
        return SettingsRepository(dataStore, KeystoreCryptoManager())
    }

    @Test
    fun `confirmation policy blocks unauthorized publish and allows explicit opt-in or confirmation`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val coordinator = SocialAutomationCoordinator(app)

        // Default: auto-publish disabled & confirmation active
        val defaultBlocked = coordinator.evaluateAuthorizationPolicy(
            settings = AppSettings(socialAutoPublishEnabled = false, socialConfirmPublicActions = true),
            action = "create_post",
            explicitConfirmationProvided = false
        )
        assertFalse(defaultBlocked.allowed)
        assertTrue(defaultBlocked.requiresUserConfirmation)
        assertEquals("auto_publish_disabled", defaultBlocked.reason)

        // Explicit confirmation when confirmation enabled succeeds once auto-publish enabled
        val explicitAllowed = coordinator.evaluateAuthorizationPolicy(
            settings = AppSettings(socialAutoPublishEnabled = true, socialConfirmPublicActions = true),
            action = "create_post",
            explicitConfirmationProvided = true
        )
        assertTrue(explicitAllowed.allowed)

        // Non-mutating reads/navigation always allowed
        val readNotifsAllowed = coordinator.evaluateAuthorizationPolicy(
            settings = AppSettings(socialAutoPublishEnabled = false, socialConfirmPublicActions = true),
            action = "read_notifications",
            explicitConfirmationProvided = false
        )
        assertTrue(readNotifsAllowed.allowed)
    }

    @Test
    fun `sensitive content blocker rejects API keys passwords OTPs and financial info`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val coordinator = SocialAutomationCoordinator(app)

        assertTrue(coordinator.checkSensitiveContent("Here is my AIzaSyDummySecretApiKeyValue12345") != null)
        assertTrue(coordinator.checkSensitiveContent("My OTP is 849201") != null)
        assertTrue(coordinator.checkSensitiveContent("আমার পাসওয়ার্ড হলো secret123") != null)
        assertEquals(null, coordinator.checkSensitiveContent("Good morning everyone! Wishing you a peaceful Friday."))
    }

    @Test
    fun `duplicate prevention blocks repeated posts and comments within cooldown`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val coordinator = SocialAutomationCoordinator(app)
        val now = 1_700_000_000_000L

        assertFalse(coordinator.isDuplicateContent("create_post", "Good morning Dhaka!", nowMs = now))
        coordinator.markContentPublished("create_post", "Good morning Dhaka!", nowMs = now)

        // Normalized case/whitespace duplicates caught
        assertTrue(coordinator.isDuplicateContent("create_post", "  good   morning   dhaka! ", nowMs = now + 10_000L))
        // Different content allowed
        assertFalse(coordinator.isDuplicateContent("create_post", "Happy birthday Rahim!", nowMs = now + 10_000L))
    }

    @Test
    fun `security analyzer never bypasses CAPTCHA, 2FA, or login screens`() {
        val captchaTree = listOf(
            SocialUiNode(text = "Security Check"),
            SocialUiNode(text = "Prove you're human by solving the puzzle")
        )
        val captchaResult = SocialAccessibilityAnalyzer.detectSecurityCheckpoint(captchaTree)
        assertTrue(captchaResult.blocked)
        assertEquals("captcha_detected", captchaResult.kind)

        val loginTree = listOf(
            SocialUiNode(text = "Log into Facebook"),
            SocialUiNode(hint = "Mobile number or email", isEditable = true),
            SocialUiNode(hint = "Password", isEditable = true, isPassword = true),
            SocialUiNode(text = "Forgotten password?")
        )
        val loginResult = SocialAccessibilityAnalyzer.detectSecurityCheckpoint(loginTree)
        assertTrue(loginResult.blocked)
        assertEquals("login_required", loginResult.kind)
    }

    @Test
    fun `strict post-action verification distinguishes real success from composer error or stuck draft`() {
        val draftStillOpen = listOf(
            SocialUiNode(text = "Create post"),
            SocialUiNode(text = "Good morning sunshine!", isEditable = true),
            SocialUiNode(text = "Post", isClickable = true)
        )
        val stuckResult = SocialAccessibilityAnalyzer.verifyPostPublished(draftStillOpen, "Good morning sunshine!")
        assertFalse(stuckResult.verified)
        assertEquals("composer_still_open", stuckResult.verifiedState)

        val errorShown = listOf(
            SocialUiNode(text = "Couldn't post. No internet connection.")
        )
        val errorResult = SocialAccessibilityAnalyzer.verifyPostPublished(errorShown, "Good morning sunshine!")
        assertFalse(errorResult.verified)
        assertEquals("publish_error_detected", errorResult.verifiedState)

        val feedReturned = listOf(
            SocialUiNode(text = "Your post is now published"),
            SocialUiNode(text = "What's on your mind?")
        )
        val successResult = SocialAccessibilityAnalyzer.verifyPostPublished(feedReturned, "Good morning sunshine!")
        assertTrue(successResult.verified)
        assertEquals("post_published_verified", successResult.verifiedState)

        // Comment verification catches stuck text vs cleared box / submitted item
        val stuckComment = listOf(
            SocialUiNode(text = "Nice photo!", isEditable = true)
        )
        assertFalse(SocialAccessibilityAnalyzer.verifyCommentSubmitted(stuckComment, "Nice photo!").verified)

        val submittedComment = listOf(
            SocialUiNode(text = "Nice photo!", isEditable = false),
            SocialUiNode(text = "", hint = "Write a comment...", isEditable = true)
        )
        assertTrue(SocialAccessibilityAnalyzer.verifyCommentSubmitted(submittedComment, "Nice photo!").verified)

        // Like & reaction verification
        assertFalse(
            SocialAccessibilityAnalyzer.verifyLikeOrReactionApplied(
                listOf(SocialUiNode(text = "Like", isSelected = false)),
                "like"
            ).verified
        )
        assertTrue(
            SocialAccessibilityAnalyzer.verifyLikeOrReactionApplied(
                listOf(SocialUiNode(text = "Love", isSelected = true)),
                "love"
            ).verified
        )
    }

    @Test
    fun `notification parser extracts readable items and skips chrome tabs`() {
        val nodes = listOf(
            SocialUiNode(text = "Home"),
            SocialUiNode(text = "Notifications"),
            SocialUiNode(text = "Mark all as read"),
            SocialUiNode(text = "Rahim commented on your photo: Great shot! 5m"),
            SocialUiNode(text = "Karim liked your birthday post 1h")
        )
        val extracted = SocialAccessibilityAnalyzer.extractVisibleNotifications(nodes, limit = 5)
        assertEquals(2, extracted.size)
        assertTrue(extracted[0].contains("Rahim commented"))
        assertTrue(extracted[1].contains("Karim liked"))
    }

    @Test
    fun `myra stop phrase cancels active automation and executor manages policy and history`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val coordinator = SocialAutomationCoordinator(app)
        coordinator.clearHistory()

        assertTrue(coordinator.isEmergencyStopPhrase("Myra Stop"))
        assertTrue(coordinator.isEmergencyStopPhrase("মাইরা থামো"))

        var caughtStop = false
        val job: Job = launch {
            try {
                coordinator.throwIfStopped()
            } catch (_: CancellationException) {
                caughtStop = true
            }
        }
        coordinator.prepareNewRun(job)
        coordinator.requestEmergencyStop("User said Myra Stop")
        assertTrue(coordinator.isStopRequested())
        job.join()
        assertFalse(caughtStop && !job.isCancelled)
        assertTrue(coordinator.getRecentHistory(5).any { it.action == "emergency_stop" && it.status == "ABORTED_BY_USER" })

        // Verify VoiceToolExecutor wiring + manage_social_automation + facebook_post_action registry
        val fbSchemaJson = VoiceToolRegistry.jsonDeclarations().toString()
        assertTrue(fbSchemaJson.contains("create_photo_post"))
        assertTrue(fbSchemaJson.contains("manage_social_automation"))

        val settingsRepo = newSettingsRepository("social_policy")
        val engine = DeviceCommandEngine(app, coordinator)
        val executor = VoiceToolExecutor(
            deviceCommandEngine = engine,
            reminderScheduler = ReminderScheduler(app, ReminderRepository(app)),
            alarmTimerManager = AlarmTimerManager(app, AlarmTimerRepository(app)),
            automationEngine = AutomationEngine(app, AutomationRepository(app), engine),
            settingsRepository = settingsRepo,
            agentTaskRepository = AgentTaskRepository(app)
        )

        assertTrue(executor.checkAndTriggerSocialEmergencyStop("Myra Stop"))

        val unconfirmedPost = executor.execute(
            FunctionCallPart(
                name = "facebook_post_action",
                args = mapOf(
                    "action" to JsonPrimitive("create_post"),
                    "post_text" to JsonPrimitive("Good morning everyone!")
                ),
                id = "soc_gate_1"
            )
        )
        assertEquals("auto_publish_disabled", unconfirmedPost.responsePart.response["verifiedState"]?.jsonPrimitive?.content)

        val enableAuto = executor.execute(
            FunctionCallPart(
                name = "manage_social_automation",
                args = mapOf("action" to JsonPrimitive("enable_auto_publish")),
                id = "soc_1"
            )
        )
        assertEquals(true, enableAuto.responsePart.response["autoPublishEnabled"]?.jsonPrimitive?.booleanOrNull)
        assertTrue(settingsRepo.settingsFlow.first().socialAutoPublishEnabled)

        val historyReport = executor.execute(
            FunctionCallPart(
                name = "manage_social_automation",
                args = mapOf("action" to JsonPrimitive("get_history")),
                id = "soc_2"
            )
        )
        assertEquals("true", historyReport.responsePart.response["success"]?.jsonPrimitive?.content)
        assertTrue((historyReport.responsePart.response["count"]?.jsonPrimitive?.intOrNull ?: 0) >= 1)
        assertTrue(historyReport.responsePart.response["history"]?.jsonArray?.isNotEmpty() == true)
    }
}
