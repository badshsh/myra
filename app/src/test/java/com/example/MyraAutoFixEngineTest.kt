package com.example

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.alarms.AlarmTimerManager
import com.example.alarms.AlarmTimerRepository
import com.example.automation.AutomationEngine
import com.example.automation.AutomationRepository
import com.example.brain.AutoToolCreatorService
import com.example.brain.AutonomousScreenLoopExecutor
import com.example.brain.BrainIntentCategory
import com.example.brain.DynamicToolRegistry
import com.example.brain.GeminiBrainEngine
import com.example.brain.ScreenNextActionType
import com.example.brain.VisualScreenDecision
import com.example.brain.VisualScreenDecisionParser
import com.example.brain.VisualScreenHeuristicAnalyzer
import com.example.data.repository.SettingsRepository
import com.example.data.repository.myraDataStore
import com.example.device.DeviceActionResult
import com.example.device.DeviceCommandEngine
import com.example.device.RawScreenNode
import com.example.device.ScreenAnalysisResult
import com.example.device.ScreenContextAnalyzer
import com.example.device.ScreenSnapshot
import com.example.domain.model.AppSettings
import com.example.gemini.VoiceToolRegistry
import com.example.memory.AndroidKeystoreMemoryCipher
import com.example.memory.MemoryManager
import com.example.memory.MyraMemoryDatabase
import com.example.reminders.ReminderRepository
import com.example.reminders.ReminderScheduler
import com.example.security.KeystoreCryptoManager
import com.example.social.SocialAccessibilityAnalyzer
import com.example.social.SocialAutomationCoordinator
import com.example.social.SocialUiNode
import com.example.tasks.AgentTaskRepository
import com.example.voice.commands.VoiceToolExecutor
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MyraAutoFixEngineTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var registryFile: File
    private lateinit var memoryDb: MyraMemoryDatabase
    private lateinit var engine: GeminiBrainEngine
    private lateinit var registry: DynamicToolRegistry
    private lateinit var deviceEngine: DeviceCommandEngine
    private lateinit var executor: VoiceToolExecutor

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        registryFile = File(context.filesDir, "myra_dynamic_tool_registry.json")
        if (registryFile.exists()) registryFile.delete()
        context.deleteDatabase(MyraMemoryDatabase.DB_NAME)

        memoryDb = MyraMemoryDatabase.build(context)
        val memoryManager = MemoryManager(
            memoryDb.memoryDao(),
            AndroidKeystoreMemoryCipher(context, KeystoreCryptoManager())
        )
        val settingsRepo = SettingsRepository(app.myraDataStore, KeystoreCryptoManager())
        deviceEngine = DeviceCommandEngine(app)
        executor = VoiceToolExecutor(
            deviceCommandEngine = deviceEngine,
            reminderScheduler = ReminderScheduler(app, ReminderRepository(app)),
            alarmTimerManager = AlarmTimerManager(app, AlarmTimerRepository(app)),
            automationEngine = AutomationEngine(app, AutomationRepository(app), deviceEngine),
            settingsRepository = settingsRepo,
            agentTaskRepository = AgentTaskRepository(app)
        )
        registry = DynamicToolRegistry(app)
        engine = GeminiBrainEngine(
            dynamicToolRegistry = registry,
            autoToolCreatorService = AutoToolCreatorService(registry),
            voiceToolExecutor = executor,
            memoryManager = memoryManager
        )
    }

    @After
    fun tearDown() {
        if (memoryDb.isOpen) memoryDb.close()
        context.deleteDatabase(MyraMemoryDatabase.DB_NAME)
        if (registryFile.exists()) registryFile.delete()
        VoiceToolRegistry.syncDynamicConfiguration(emptyList(), emptySet(), emptyMap())
    }

    @Test
    fun `facebook profile detection distinguishes real profile from menu drawer`() {
        val menuDrawerNodes = listOf(
            SocialUiNode(text = "See your profile"),
            SocialUiNode(text = "Friends"),
            SocialUiNode(text = "Settings & privacy"),
            SocialUiNode(text = "Log Out")
        )
        assertFalse(SocialAccessibilityAnalyzer.isFacebookProfileScreen(menuDrawerNodes))

        val profileNodes = listOf(
            SocialUiNode(text = "Sabbir Khan", top = 120, bottom = 180),
            SocialUiNode(text = "Edit profile", top = 220, bottom = 270),
            SocialUiNode(text = "Add to story", top = 220, bottom = 270),
            SocialUiNode(text = "Posts", isSelected = true, top = 310, bottom = 360)
        )
        assertTrue(SocialAccessibilityAnalyzer.isFacebookProfileScreen(profileNodes))
    }

    @Test
    fun `facebook post discovery extracts pinned vs ordinary posts and skips duplicates`() {
        val boundedNodes = listOf(
            // Pinned post
            SocialUiNode(text = "Pinned post", left = 20, top = 400, right = 300, bottom = 435),
            SocialUiNode(text = "Sabbir Khan", left = 20, top = 445, right = 350, bottom = 485),
            SocialUiNode(text = "2d", left = 20, top = 490, right = 120, bottom = 520),
            SocialUiNode(text = "Welcome to my pinned announcement!", left = 20, top = 530, right = 900, bottom = 590),
            SocialUiNode(text = "Like", isClickable = true, left = 20, top = 610, right = 220, bottom = 660),
            SocialUiNode(text = "Comment", isClickable = true, left = 300, top = 610, right = 540, bottom = 660),
            SocialUiNode(text = "Share", isClickable = true, left = 600, top = 610, right = 820, bottom = 660),
            // Ordinary first post
            SocialUiNode(text = "Sabbir Khan", left = 20, top = 730, right = 350, bottom = 770),
            SocialUiNode(text = "3h", left = 20, top = 775, right = 120, bottom = 805),
            SocialUiNode(text = "Evening coffee by the lake in Dhaka", left = 20, top = 815, right = 900, bottom = 875),
            SocialUiNode(text = "Like", isClickable = true, left = 20, top = 900, right = 220, bottom = 950),
            SocialUiNode(text = "Comment", isClickable = true, left = 300, top = 900, right = 540, bottom = 950),
            SocialUiNode(text = "Share", isClickable = true, left = 600, top = 900, right = 820, bottom = 950)
        )

        val posts = SocialAccessibilityAnalyzer.extractPostsFromProfile(boundedNodes)
        assertEquals(2, posts.size)
        assertTrue(posts[0].isPinned)
        assertFalse(posts[1].isPinned)
        assertEquals("Sabbir Khan", posts[1].author)
        assertEquals("3h", posts[1].timestamp)
        assertTrue(posts[1].content.contains("Evening coffee"))
        assertEquals(925, posts[1].commentControlCenterY)
        assertNotEquals(posts[0].signature, posts[1].signature)

        val topPost = SocialAccessibilityAnalyzer.selectTargetPost(posts, query = "first post", preferNonPinned = false)
        assertEquals(posts[0].signature, topPost?.signature)

        val ordinaryFirst = SocialAccessibilityAnalyzer.selectTargetPost(posts, query = "first post", preferNonPinned = true)
        assertEquals(posts[1].signature, ordinaryFirst?.signature)

        val deduped = SocialAccessibilityAnalyzer.selectTargetPost(
            posts = posts,
            query = "first post",
            skipSignatures = setOf(posts[0].signature)
        )
        assertEquals(posts[1].signature, deduped?.signature)
    }

    @Test
    fun `facebook post discovery handles flat unbounded nodes and comments extraction`() {
        val unbounded = listOf(
            SocialUiNode(text = "Rahim Uddin"),
            SocialUiNode(text = "1h"),
            SocialUiNode(text = "Great photo from Sylhet trip"),
            SocialUiNode(text = "Like"),
            SocialUiNode(text = "Comment"),
            SocialUiNode(text = "Share")
        )
        val posts = SocialAccessibilityAnalyzer.extractPostsFromProfile(unbounded)
        assertEquals(1, posts.size)
        assertTrue(posts[0].content.contains("Sylhet trip"))

        val commentNodes = listOf(
            SocialUiNode(text = "Karim Ahmed", top = 300, bottom = 335),
            SocialUiNode(text = "Nice shot brother!", top = 340, bottom = 380),
            SocialUiNode(text = "20m", top = 390, bottom = 420),
            SocialUiNode(text = "Reply", isClickable = true, top = 390, bottom = 425),
            SocialUiNode(text = "Nadia Islam", top = 460, bottom = 495),
            SocialUiNode(text = "Where is this place?", top = 500, bottom = 540),
            SocialUiNode(text = "10m", top = 550, bottom = 580),
            SocialUiNode(text = "Reply", isClickable = true, top = 550, bottom = 585)
        )
        val comments = SocialAccessibilityAnalyzer.extractCommentsFromScreen(commentNodes)
        assertEquals(2, comments.size)
        val matched = SocialAccessibilityAnalyzer.selectTargetComment(comments, "Nadia")
        assertNotNull(matched)
        assertEquals("Nadia Islam", matched?.author)
        assertEquals(567, matched?.replyControlCenterY)
    }

    @Test
    fun `tightened verifications reject ambiguous empty screens and verify replies`() {
        // Generic non-composer screen without feed signals must NOT falsely verify publish
        val ambiguousNodes = listOf(SocialUiNode(text = "Okay"))
        val publishOutcome = SocialAccessibilityAnalyzer.verifyPostPublished(ambiguousNodes, "Hello world")
        assertFalse(publishOutcome.verified)
        assertEquals("publish_unverified", publishOutcome.verifiedState)

        // Share sheet closing without confirmation or feed signals must NOT falsely verify share
        val shareOutcome = SocialAccessibilityAnalyzer.verifyShareCompleted(ambiguousNodes)
        assertFalse(shareOutcome.verified)
        assertEquals("share_unverified", shareOutcome.verifiedState)

        // Cleared input alone without comment in list or feedback must NOT falsely verify comment
        val clearedOnly = listOf(SocialUiNode(text = "", hint = "Write a comment...", isEditable = true))
        val commentOutcome = SocialAccessibilityAnalyzer.verifyCommentSubmitted(clearedOnly, "Nice post!")
        assertFalse(commentOutcome.verified)
        assertEquals("comment_unverified", commentOutcome.verifiedState)

        // Reply verification checks editable vs rendered list
        val replyStillInBox = listOf(SocialUiNode(text = "Thanks a lot!", isEditable = true))
        assertFalse(SocialAccessibilityAnalyzer.verifyReplySubmitted(replyStillInBox, "Thanks a lot!").verified)

        val replyPublished = listOf(SocialUiNode(text = "Thanks a lot!", isEditable = false))
        assertTrue(SocialAccessibilityAnalyzer.verifyReplySubmitted(replyPublished, "Thanks a lot!").verified)
    }

    @Test
    fun `social coordinator gates reply_comment behind confirmation and allows discovery`() {
        val coordinator = SocialAutomationCoordinator(app)
        val discoveryAllowed = coordinator.evaluateAuthorizationPolicy(
            settings = AppSettings(socialAutoPublishEnabled = false, socialConfirmPublicActions = true),
            action = "find_post",
            explicitConfirmationProvided = false
        )
        assertTrue(discoveryAllowed.allowed)

        val replyBlocked = coordinator.evaluateAuthorizationPolicy(
            settings = AppSettings(socialAutoPublishEnabled = false, socialConfirmPublicActions = true),
            action = "reply_comment",
            explicitConfirmationProvided = false
        )
        assertFalse(replyBlocked.allowed)
        assertTrue(replyBlocked.requiresUserConfirmation)
    }

    @Test
    fun `visual parser distinguishes safe Posts tab from sensitive Post publish button`() {
        assertFalse(VisualScreenDecisionParser.isSensitiveUiTarget("Posts"))
        assertFalse(VisualScreenDecisionParser.isSensitiveUiTarget("All Posts"))
        assertFalse(VisualScreenDecisionParser.isSensitiveUiTarget("Saved"))
        assertTrue(VisualScreenDecisionParser.isSensitiveUiTarget("Post"))
        assertTrue(VisualScreenDecisionParser.isSensitiveUiTarget("Reply"))
        assertTrue(VisualScreenDecisionParser.isSensitiveUiTarget("Delete Account"))
        assertTrue(VisualScreenDecisionParser.isSensitiveUiTarget("Confirm Purchase"))
        assertTrue(VisualScreenDecisionParser.isSensitiveUiTarget("Save"))
    }

    @Test
    fun `autonomous loop waits for dynamic content and returns honest failure on maxSteps`() = runTest {
        val snapshot = ScreenSnapshot(
            packageName = "com.facebook.katana",
            appLabel = "Facebook",
            inferredSection = "Facebook Profile Posts",
            visibleTexts = listOf("Loading..."),
            hasScrollableContent = true,
            layoutFingerprint = "fp_loading"
        )
        val analysis = ScreenAnalysisResult(
            actionResult = DeviceActionResult(true, "screen_read", "Loaded"),
            snapshot = snapshot
        )
        val waitDecision = VisualScreenHeuristicAnalyzer.analyze(
            snapshot = snapshot,
            userGoal = "Find the first post and reply to a comment",
            actionHistory = emptyList()
        )
        assertEquals(ScreenNextActionType.WAIT_FOR_CONTENT, waitDecision.actionType())

        val executorLoop = AutonomousScreenLoopExecutor(maxSteps = 2, stepDelayMs = 0L)
        val report = executorLoop.run(
            userGoal = "Find the first post and reply to a comment",
            observeScreen = { analysis },
            decideNextAction = { _, _, _ ->
                VisualScreenDecision(recommendedAction = ScreenNextActionType.WAIT_FOR_CONTENT.name)
            },
            confirmSensitiveAction = { _, _ -> false },
            executeDecision = { _, _ -> DeviceActionResult(true, "ok", "ok") }
        )
        assertFalse(report.success)
        assertEquals("max_steps_reached", report.verifiedState)
        assertTrue(report.requiresUserAction)
    }

    @Test
    fun `screen analyzer infers Facebook profile sections and keeps non-editable password labels readable`() {
        assertFalse(ScreenContextAnalyzer.isSensitiveNode(isPassword = false, viewId = "tv_link", label = "Forgotten password?", isEditable = false))
        assertFalse(ScreenContextAnalyzer.isSensitiveNode(isPassword = false, viewId = "title", label = "Passwords & accounts", isEditable = false))
        assertTrue(ScreenContextAnalyzer.isSensitiveNode(isPassword = false, viewId = "et_secret", label = "Password", isEditable = true))
        assertTrue(ScreenContextAnalyzer.isSensitiveNode(isPassword = true, viewId = "input", label = "Enter", isEditable = true))

        val profileSnap = ScreenContextAnalyzer.extractFromRawNodes(
            nodes = listOf(
                RawScreenNode(text = "Edit profile", isClickable = true),
                RawScreenNode(text = "Add to story", isClickable = true),
                RawScreenNode(text = "Posts", isClickable = true, isSelected = true),
                RawScreenNode(text = "Like", isClickable = true),
                RawScreenNode(text = "Comment", isClickable = true)
            ),
            packageName = "com.facebook.katana",
            appLabel = "Facebook",
            isExternalApp = true
        )
        assertEquals("Facebook Profile Posts", profileSnap.inferredSection)
    }

    @Test
    fun `brain intent detection and tool registry expose updated workflows cleanly`() {
        assertEquals(BrainIntentCategory.AUTOMATION_WORKFLOW, engine.detectIntent("Find the first post on my Facebook profile and reply to a comment").category)
        assertEquals(BrainIntentCategory.DEVICE_CONTROL, engine.detectIntent("Open Android settings and check Wi-Fi").category)
        assertEquals(BrainIntentCategory.MEDIA_GENERATION, engine.detectIntent("Play lofi music on YouTube").category)

        val readContactIntent = engine.detectIntent("Search contact Rahim")
        assertEquals(BrainIntentCategory.COMMUNICATION, readContactIntent.category)
        assertFalse(readContactIntent.requiresSensitiveConfirmation)

        val replyIntent = engine.detectIntent("Reply to comment saying thank you")
        assertTrue(replyIntent.requiresSensitiveConfirmation)

        val decls = VoiceToolRegistry.jsonDeclarations()
        var fbParams: org.json.JSONObject? = null
        var fbActions: org.json.JSONArray? = null
        for (i in 0 until decls.length()) {
            val obj = decls.getJSONObject(i)
            if (obj.optString("name") == "facebook_post_action") {
                fbParams = obj.getJSONObject("parameters").getJSONObject("properties")
                fbActions = fbParams.getJSONObject("action").optJSONArray("enum")
                break
            }
        }
        assertNotNull(fbParams)
        assertTrue(fbParams!!.has("post_query"))
        assertTrue(fbParams.has("comment_target"))
        assertTrue(fbParams.has("prefer_non_pinned"))
        val actionValues = (0 until (fbActions?.length() ?: 0)).map { fbActions!!.getString(it) }.toSet()
        assertTrue(actionValues.containsAll(setOf("find_post", "discover_posts", "open_post_comments", "reply_comment")))

        val fbIntent = engine.detectIntent("Find the first post on my Facebook profile")
        assertTrue(fbIntent.suggestedTools.contains("facebook_post_action"))
        val ytIntent = engine.detectIntent("Play lofi music on YouTube")
        assertTrue(ytIntent.suggestedTools.contains("youtube_control"))
        val settingsIntent = engine.detectIntent("Open Android settings and check Wi-Fi")
        assertTrue(settingsIntent.suggestedTools.contains("open_system_settings"))
    }
}
