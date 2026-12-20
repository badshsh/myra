/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.AudioManager
import android.net.Uri
import android.provider.ContactsContract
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
import com.example.device.MyraAccessibilityService
import com.example.device.RawScreenNode
import com.example.device.ScreenAnalysisResult
import com.example.device.ScreenContextAnalyzer
import com.example.device.ScreenSnapshot
import com.example.device.permissions.PermissionInspector
import com.example.domain.model.AppSettings
import com.example.gemini.VoiceToolRegistry
import com.example.memory.AndroidKeystoreMemoryCipher
import com.example.memory.MemoryManager
import com.example.memory.MyraMemoryDatabase
import com.example.reminders.ReminderRepository
import com.example.reminders.ReminderScheduler
import com.example.security.KeystoreCryptoManager
import com.example.tasks.AgentTaskRepository
import com.example.voice.commands.VoiceToolExecutor
import com.google.firebase.ai.type.FunctionCallPart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UniversalVisualIntelligenceTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var registryFile: File
    private lateinit var memoryDb: MyraMemoryDatabase
    private lateinit var registry: DynamicToolRegistry
    private lateinit var deviceEngine: DeviceCommandEngine
    private lateinit var executor: VoiceToolExecutor
    private lateinit var engine: GeminiBrainEngine

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        registryFile = File(context.filesDir, "myra_dynamic_tool_registry.json")
        if (registryFile.exists()) registryFile.delete()
        context.deleteDatabase(MyraMemoryDatabase.DB_NAME)

        ScreenContextAnalyzer.clearAssistSnapshot()
        ScreenContextAnalyzer.ocrExtractorOverride = null
        MyraAccessibilityService.testSnapshotOverride = null

        memoryDb = MyraMemoryDatabase.build(context)
        val memoryManager = MemoryManager(
            memoryDb.memoryDao(),
            AndroidKeystoreMemoryCipher(context, KeystoreCryptoManager())
        )
        val settingsRepo = SettingsRepository(app.myraDataStore, KeystoreCryptoManager())
        deviceEngine = DeviceCommandEngine(app)
        val reminderScheduler = ReminderScheduler(app, ReminderRepository(app))
        val alarmManager = AlarmTimerManager(app, AlarmTimerRepository(app))
        val automationEngine = AutomationEngine(app, AutomationRepository(app), deviceEngine)
        val taskRepo = AgentTaskRepository(app)

        executor = VoiceToolExecutor(
            deviceCommandEngine = deviceEngine,
            reminderScheduler = reminderScheduler,
            alarmTimerManager = alarmManager,
            automationEngine = automationEngine,
            settingsRepository = settingsRepo,
            agentTaskRepository = taskRepo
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
        ScreenContextAnalyzer.clearAssistSnapshot()
        ScreenContextAnalyzer.ocrExtractorOverride = null
        MyraAccessibilityService.testSnapshotOverride = null
        executor.visualDecisionOverride = null
        executor.sensitiveConfirmHandler = null
        if (memoryDb.isOpen) memoryDb.close()
        context.deleteDatabase(MyraMemoryDatabase.DB_NAME)
        if (registryFile.exists()) registryFile.delete()
        VoiceToolRegistry.syncDynamicConfiguration(emptyList(), emptySet(), emptyMap())
    }

    @Test
    fun `screen analyzer enriches bounds percentages, section detection, sponsored counts, and privacy redaction`() {
        val snapshot = ScreenContextAnalyzer.extractFromRawNodes(
            nodes = listOf(
                RawScreenNode(
                    text = "Search results",
                    viewId = "search_header",
                    className = "android.widget.TextView",
                    left = 20, top = 40, right = 500, bottom = 120,
                    centerXPercent = 24f, centerYPercent = 4f
                ),
                RawScreenNode(
                    text = "Sponsored · Buy Super App Now",
                    viewId = "ad_badge",
                    className = "android.widget.Button",
                    isClickable = true,
                    centerXPercent = 50f, centerYPercent = 22f,
                    containerHint = "Sponsored"
                ),
                RawScreenNode(
                    text = "Midnight Lofi Beats 24/7",
                    viewId = "video_title",
                    className = "android.view.ViewGroup",
                    isClickable = true,
                    isScrollable = true,
                    centerXPercent = 50f, centerYPercent = 55f
                ),
                RawScreenNode(
                    text = "secret999",
                    viewId = "user_pin_input",
                    isEditable = true,
                    isPassword = true
                )
            ),
            packageName = "com.google.android.youtube",
            appLabel = "YouTube",
            windowTitle = "Search results",
            isExternalApp = true
        )

        assertEquals("YouTube Search / Feed", snapshot.inferredSection)
        assertTrue(snapshot.hasScrollableContent)
        assertEquals(1, snapshot.sponsoredCount)
        assertEquals(1, snapshot.redactedSensitiveCount)
        assertTrue(snapshot.structuredElements.any { it.isSponsoredOrAd && it.label.contains("Sponsored") })
        assertTrue(snapshot.structuredElements.any { !it.isSponsoredOrAd && it.label.contains("Midnight Lofi") })

        val formatted = ScreenContextAnalyzer.formatForAiPrompt(snapshot)
        assertTrue(formatted.contains("Detected Section: YouTube Search / Feed"))
        assertTrue(formatted.contains("[AD/SPONSORED]"))
        assertTrue(formatted.contains("@(50%,55%)"))
        assertFalse(formatted.contains("secret999"))
    }

    @Test
    fun `visual decision parser strips fences, blocks clicking sponsored ads, and enforces confirmation on sensitive actions`() {
        val snapshot = ScreenContextAnalyzer.extractFromRawNodes(
            nodes = listOf(
                RawScreenNode(
                    text = "Sponsored Best Deal",
                    viewId = "sponsored_badge",
                    isClickable = true,
                    isScrollable = true,
                    centerXPercent = 50f,
                    centerYPercent = 30f
                ),
                RawScreenNode(
                    text = "Delete Account",
                    viewId = "delete_btn",
                    className = "android.widget.Button",
                    isClickable = true,
                    centerXPercent = 50f,
                    centerYPercent = 70f
                )
            ),
            packageName = "com.example.demo",
            appLabel = "DemoApp"
        )

        // 1. Clicking a sponsored item must be redirected to SCROLL_DOWN unless user asked for an ad
        val adRawJson = """
            ```json
            {
              "currentApp": "DemoApp",
              "recommendedAction": "CLICK_ELEMENT",
              "targetLabel": "Sponsored Best Deal",
              "targetIndex": 0,
              "confidence": 0.91
            }
            ```
        """.trimIndent()
        val safeAdDecision = VisualScreenDecisionParser.parseAndValidate(adRawJson, "Open organic review", snapshot).getOrThrow()
        assertEquals(ScreenNextActionType.SCROLL_DOWN, safeAdDecision.actionType())
        assertTrue(safeAdDecision.isTargetAd)

        // 2. Sensitive target automatically forces requiresUserConfirmation = true
        val deleteJson = """
            {
              "currentApp": "DemoApp",
              "recommendedAction": "CLICK_ELEMENT",
              "targetLabel": "Delete Account",
              "targetIndex": 1,
              "requiresUserConfirmation": false,
              "confidence": 0.88
            }
        """.trimIndent()
        val safeDeleteDecision = VisualScreenDecisionParser.parseAndValidate(deleteJson, "Remove old entry", snapshot).getOrThrow()
        assertEquals(ScreenNextActionType.CLICK_ELEMENT, safeDeleteDecision.actionType())
        assertTrue(safeDeleteDecision.requiresUserConfirmation)
        assertEquals(50f, safeDeleteDecision.xPercent, 0.1f)
        assertEquals(70f, safeDeleteDecision.yPercent, 0.1f)
    }

    @Test
    fun `heuristic analyzer skips sponsored content, handles read goals, scrolls when target hidden, and stops on security wall`() {
        val feedSnapshot = ScreenContextAnalyzer.extractFromRawNodes(
            nodes = listOf(
                RawScreenNode(text = "Sponsored Travel Promo", isClickable = true, containerHint = "Sponsored"),
                RawScreenNode(text = "Latest News Feed", isScrollable = true),
                RawScreenNode(text = "Open Settings", className = "android.widget.Button", isClickable = true, centerXPercent = 80f, centerYPercent = 15f)
            ),
            packageName = "com.example.news",
            appLabel = "News"
        )

        val clickSettings = VisualScreenHeuristicAnalyzer.analyze(feedSnapshot, "Click Settings")
        assertEquals(ScreenNextActionType.CLICK_ELEMENT, clickSettings.actionType())
        assertEquals("Open Settings", clickSettings.targetLabel)

        val missingTargetScroll = VisualScreenHeuristicAnalyzer.analyze(feedSnapshot, "Find Privacy Policy")
        assertEquals(ScreenNextActionType.SCROLL_DOWN, missingTargetScroll.actionType())

        val readScreen = VisualScreenHeuristicAnalyzer.analyze(feedSnapshot, "Read what is on the screen")
        assertEquals(ScreenNextActionType.COMPLETE, readScreen.actionType())
        assertTrue(readScreen.goalAlreadySatisfied)

        val captchaSnapshot = ScreenContextAnalyzer.extractFromRawNodes(
            nodes = listOf(
                RawScreenNode(text = "Security check"),
                RawScreenNode(text = "Verify you are human CAPTCHA challenge")
            ),
            packageName = "com.example.auth",
            appLabel = "Auth"
        )
        val blocked = VisualScreenHeuristicAnalyzer.analyze(captchaSnapshot, "Continue to account")
        assertEquals(ScreenNextActionType.STOP_BLOCKED, blocked.actionType())
    }

    @Test
    fun `youtube html and title matchers skip sponsored ads and rank organic matching videos first`() {
        val html = """
            {"promotedVideoRenderer":{"videoId":"AdVideo0001","title":{"runs":[{"text":"Ad Sponsored Product"}]}}}
            {"videoRenderer":{"videoId":"OtherVid123","title":{"runs":[{"text":"Random Cooking Tutorial"}]}}}
            {"videoRenderer":{"videoId":"LofiBeat999","title":{"runs":[{"text":"Relaxing Lofi Hip Hop Mix 2026"}]}}}
        """.trimIndent()

        val chosenId = DeviceCommandEngine.extractTopVideoIdFromHtml(html, query = "relaxing lofi hip hop mix")
        assertEquals("LofiBeat999", chosenId)

        assertTrue(MyraAccessibilityService.scoreYouTubeTitleMatch("Sponsored · Buy Headphones", "lofi music") < 0.0)
        val matchScore = MyraAccessibilityService.scoreYouTubeTitleMatch("Best Lofi Music Playlist", "lofi music")
        val shortPenalty = MyraAccessibilityService.scoreYouTubeTitleMatch("Best Lofi Music #shorts", "lofi music")
        assertTrue(matchScore > shortPenalty)
    }

    @Test
    fun `autonomous screen loop scrolls until target appears, avoids duplicate loops, stops at end of scroll, and enforces confirmation`() = runTest {
        val executorLoop = AutonomousScreenLoopExecutor(maxSteps = 6, maxScrollsWithoutProgress = 2, stepDelayMs = 0L)

        // Scenario 1: Target appears after 1 scroll and gets clicked + verified
        val page1 = ScreenContextAnalyzer.extractFromRawNodes(
            nodes = listOf(
                RawScreenNode(text = "Post 1", isScrollable = true),
                RawScreenNode(text = "Sponsored Deal", isClickable = true, containerHint = "Sponsored")
            ),
            packageName = "com.facebook.katana",
            appLabel = "Facebook"
        )
        val page2 = ScreenContextAnalyzer.extractFromRawNodes(
            nodes = listOf(
                RawScreenNode(text = "Friend Update"),
                RawScreenNode(text = "Comment", className = "android.widget.Button", isClickable = true, centerXPercent = 50f, centerYPercent = 65f)
            ),
            packageName = "com.facebook.katana",
            appLabel = "Facebook"
        )
        val page3 = ScreenContextAnalyzer.extractFromRawNodes(
            nodes = listOf(
                RawScreenNode(text = "Write a comment", isEditable = true)
            ),
            packageName = "com.facebook.katana",
            appLabel = "Facebook"
        )

        var currentScreen = page1
        val report = executorLoop.run(
            userGoal = "Open Comment on Facebook post",
            observeScreen = {
                ScreenAnalysisResult(
                    actionResult = DeviceActionResult(true, "captured_tree", "Captured screen"),
                    snapshot = currentScreen
                )
            },
            decideNextAction = { analysis, goal, hist ->
                VisualScreenHeuristicAnalyzer.analyze(analysis.snapshot, goal, hist)
            },
            confirmSensitiveAction = { _, _ -> true },
            executeDecision = { decision, _ ->
                when (decision.actionType()) {
                    ScreenNextActionType.SCROLL_DOWN -> {
                        currentScreen = page2
                        DeviceActionResult(true, "scrolled:down", "Scrolled down.")
                    }
                    ScreenNextActionType.CLICK_ELEMENT -> {
                        currentScreen = page3
                        DeviceActionResult(true, "ui_verified_hint:com.facebook.katana", "Opened Comment.")
                    }
                    else -> DeviceActionResult(false, "unexpected", "Unexpected")
                }
            }
        )
        assertTrue(report.success)
        assertTrue(report.actionHistory.any { it.startsWith("SCROLL_DOWN") })
        assertTrue(report.actionHistory.any { it.contains("Comment") })

        // Scenario 2: User denies sensitive action confirmation
        val sensitivePage = ScreenContextAnalyzer.extractFromRawNodes(
            nodes = listOf(RawScreenNode(text = "Confirm Purchase", className = "android.widget.Button", isClickable = true)),
            packageName = "com.shop.app",
            appLabel = "Shop"
        )
        val deniedReport = executorLoop.run(
            userGoal = "Confirm Purchase",
            observeScreen = {
                ScreenAnalysisResult(DeviceActionResult(true, "captured_tree", "OK"), snapshot = sensitivePage)
            },
            decideNextAction = { analysis, goal, hist ->
                VisualScreenHeuristicAnalyzer.analyze(analysis.snapshot, goal, hist)
            },
            confirmSensitiveAction = { _, _ -> false },
            executeDecision = { _, _ -> DeviceActionResult(true, "clicked", "Clicked") }
        )
        assertFalse(deniedReport.success)
        assertEquals("denied_by_user", deniedReport.verifiedState)

        // Scenario 3: End of scrollable content detection when screen fingerprint never changes after scrolling
        val stagnantPage = ScreenContextAnalyzer.extractFromRawNodes(
            nodes = listOf(RawScreenNode(text = "Bottom of Feed", isScrollable = true)),
            packageName = "com.example.list",
            appLabel = "Feed"
        )
        val endReport = executorLoop.run(
            userGoal = "Find Nonexistent Item",
            observeScreen = {
                ScreenAnalysisResult(DeviceActionResult(true, "captured_tree", "OK"), snapshot = stagnantPage)
            },
            decideNextAction = { analysis, goal, hist ->
                VisualScreenHeuristicAnalyzer.analyze(analysis.snapshot, goal, hist)
            },
            confirmSensitiveAction = { _, _ -> true },
            executeDecision = { _, _ -> DeviceActionResult(true, "scrolled:down", "Scrolled") }
        )
        assertFalse(endReport.success)
        assertEquals("end_of_scrollable_content", endReport.verifiedState)
    }

    @Test
    fun `pure android ocr and bitmap band fallback enriches sparse accessibility snapshots`() {
        val bmp = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        // High-contrast alternating bars simulating text lines at y = 40..60
        for (y in 40..60) {
            for (x in 10..110) {
                if ((x / 3) % 2 == 0) {
                    bmp.setPixel(x, y, Color.BLACK)
                }
            }
        }

        val bands = ScreenContextAnalyzer.detectVisualTextRegionsFromBitmap(bmp)
        assertTrue(bands.isNotEmpty())

        val sparseSnapshot = ScreenContextAnalyzer.extractFromRawNodes(
            nodes = emptyList(),
            packageName = "com.example.game",
            appLabel = "CanvasGame"
        )
        assertTrue(ScreenContextAnalyzer.shouldUseOcrFallback(sparseSnapshot))

        val merged = ScreenContextAnalyzer.mergeOcrFallback(
            snapshot = sparseSnapshot,
            ocrLines = listOf("Start New Match", "Leaderboard"),
            visualBands = bands
        )!!
        assertEquals(listOf("Start New Match", "Leaderboard"), merged.ocrTexts)
        assertTrue(merged.visibleTexts.contains("Start New Match"))
        assertTrue(merged.structuredElements.any { it.role == "VisualOCR" && it.label == "Start New Match" })
    }

    @Test
    fun `saveContact enforces missing inputs, confirmation gate, write permission, and saves with verification`() {
        val shadowApp = Shadows.shadowOf(app)

        // 1. Missing name & missing phone prompts
        val missingName = deviceEngine.saveContact(name = "", phoneNumber = "01711223344", confirmed = true)
        assertFalse(missingName.success)
        assertEquals("missing_contact_name", missingName.verifiedState)

        val missingPhone = deviceEngine.saveContact(name = "Rahim", phoneNumber = "", confirmed = true)
        assertFalse(missingPhone.success)
        assertEquals("missing_contact_phone", missingPhone.verifiedState)

        // 2. Confirmation gate before mutating Contacts
        shadowApp.grantPermissions(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
        val unconfirmed = deviceEngine.saveContact(name = "Rahim Ahmed", phoneNumber = "+8801711223344", confirmed = false)
        assertFalse(unconfirmed.success)
        assertEquals("confirmation_required", unconfirmed.verifiedState)

        // 3. Missing WRITE_CONTACTS without fallback reports permission required cleanly
        shadowApp.denyPermissions(Manifest.permission.WRITE_CONTACTS)
        val missingPerm = deviceEngine.saveContact(
            name = "Rahim Ahmed",
            phoneNumber = "+8801711223344",
            confirmed = true,
            allowIntentFallback = false
        )
        assertFalse(missingPerm.success)
        assertEquals(Manifest.permission.WRITE_CONTACTS, missingPerm.missingPermission)
        assertFalse(PermissionInspector.isWriteContactsGranted(context))

        // 4. Grant WRITE_CONTACTS + register test Contacts ContentProvider to verify end-to-end save & readback
        shadowApp.grantPermissions(Manifest.permission.WRITE_CONTACTS)
        assertTrue(PermissionInspector.isWriteContactsGranted(context))

        val fakeProvider = object : ContentProvider() {
            var savedInserted = false
            override fun onCreate(): Boolean = true
            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?
            ): Cursor {
                val cursor = MatrixCursor(
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                        ContactsContract.CommonDataKinds.Phone.TYPE
                    )
                )
                if (savedInserted) {
                    cursor.addRow(arrayOf<Any?>("Rahim Ahmed", "+8801711223344", ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE))
                }
                return cursor
            }
            override fun getType(uri: Uri): String = ContactsContract.Contacts.CONTENT_TYPE
            override fun insert(uri: Uri, values: ContentValues?): Uri {
                savedInserted = true
                return Uri.withAppendedPath(uri, "42")
            }
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
        }
        Robolectric.buildContentProvider(fakeProvider.javaClass).create(ContactsContract.AUTHORITY)
        // Replace with our stateful provider instance via ShadowContentResolver
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(ContactsContract.AUTHORITY, fakeProvider)

        val saved = deviceEngine.saveContact(
            name = "Rahim Ahmed",
            phoneNumber = "+8801711223344",
            confirmed = true
        )
        assertTrue("Expected contact save success, got: ${saved.message}", saved.success)
        assertEquals("contact_saved_verified", saved.verifiedState)
    }

    @Test
    fun `settings diagnosis identifies muted audio root cause, enforces confirmation, applies fix, and reverifies`() {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)

        // Attach active Settings screen context
        ScreenContextAnalyzer.updateAssistSnapshot(
            ScreenSnapshot(
                packageName = "com.android.settings",
                appLabel = "Settings",
                windowTitle = "Sound & vibration",
                visibleTexts = listOf("Media volume", "Do Not Disturb"),
                inferredSection = "Android Settings",
                isExternalApp = true
            )
        )

        val diag = deviceEngine.diagnoseAndFixSetting(settingArea = "sound", issueDescription = "No audio", applyFix = false)
        assertTrue(diag.success)
        assertTrue(diag.message.contains("Media volume is muted"))
        assertTrue(diag.message.contains("Vibrate"))
        assertTrue(diag.message.contains("Sound & vibration"))

        val unconfirmedFix = deviceEngine.diagnoseAndFixSetting(settingArea = "sound", applyFix = true, confirmed = false)
        assertFalse(unconfirmedFix.success)
        assertEquals("confirmation_required", unconfirmedFix.verifiedState)

        val fixed = deviceEngine.diagnoseAndFixSetting(settingArea = "sound", applyFix = true, confirmed = true)
        assertTrue(fixed.success)
        assertEquals("verified_fixed:sound", fixed.verifiedState)
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)
        assertTrue(audio.getStreamVolume(AudioManager.STREAM_MUSIC) > 0)
    }

    @Test
    fun `registry schemas, voice executor, orchestrator fallback, and brain confirmation wiring work end to end`() = runBlocking {
        val toolNames = VoiceToolRegistry.builtInToolsInfo().map { it.name }.toSet()
        assertTrue("save_contact" in toolNames)
        assertTrue("autonomous_screen_task" in toolNames)
        assertTrue("diagnose_device_setting" in toolNames)

        assertTrue(registry.requiresSensitiveConfirmation("save_contact"))
        assertEquals(BrainIntentCategory.COMMUNICATION, engine.detectIntent("save contact Rahim 01711002233").category)
        assertEquals(BrainIntentCategory.DEVICE_CONTROL, engine.detectIntent("diagnose why my sound is muted").category)

        // Brain confirmation gate denies save_contact if declined, and forwards confirmed=true if approved
        val deniedDeferred = async {
            engine.executeToolCall(
                call = FunctionCallPart(
                    name = "save_contact",
                    args = mapOf(
                        "name" to JsonPrimitive("Karim"),
                        "phone_number" to JsonPrimitive("01711223344")
                    ),
                    id = "c1"
                ),
                settings = AppSettings(confirmSensitiveActions = true),
                intentSummary = "Save contact Karim"
            )
        }
        val pendingDeny = withTimeout(3_000L) {
            engine.runtimeState.first { it.pendingConfirmation?.toolName == "save_contact" }.pendingConfirmation!!
        }
        engine.resolveSensitiveConfirmation(pendingDeny.id, approved = false)
        val deniedReport = deniedDeferred.await()
        assertFalse(deniedReport.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull ?: true)

        // When user approves Brain confirmation on save_contact (with WRITE_CONTACTS denied),
        // confirm=true is forwarded automatically and Level 4 opens Contacts INSERT form fallback cleanly.
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.WRITE_CONTACTS)
        val approvedDeferred = async {
            engine.executeToolCall(
                call = FunctionCallPart(
                    name = "save_contact",
                    args = mapOf(
                        "name" to JsonPrimitive("Karim"),
                        "phone_number" to JsonPrimitive("01711223344")
                    ),
                    id = "c2"
                ),
                settings = AppSettings(confirmSensitiveActions = true),
                intentSummary = "Save contact Karim"
            )
        }
        val pendingApprove = withTimeout(3_000L) {
            engine.runtimeState.first { it.pendingConfirmation?.toolName == "save_contact" }.pendingConfirmation!!
        }
        engine.resolveSensitiveConfirmation(pendingApprove.id, approved = true)
        val approvedFallbackReport = approvedDeferred.await()
        assertTrue(approvedFallbackReport.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull == true)
        assertEquals(
            "contacts_insert_form_opened",
            approvedFallbackReport.responsePart.response["verifiedState"]?.jsonPrimitive?.content
        )

        // VoiceToolExecutor analyze_screen uses visualDecisionOverride and returns structured visualAnalysis + section
        ScreenContextAnalyzer.updateAssistSnapshot(
            ScreenContextAnalyzer.extractFromRawNodes(
                nodes = listOf(
                    RawScreenNode(text = "Android Settings", className = "android.widget.TextView"),
                    RawScreenNode(text = "Sound & vibration", isClickable = true)
                ),
                packageName = "com.android.settings",
                appLabel = "Settings",
                windowTitle = "Settings"
            )
        )
        executor.visualDecisionOverride = { _, _, _ ->
            VisualScreenDecision(
                currentApp = "Settings",
                currentSection = "Android Settings",
                screenSummary = "Top-level Android Settings list",
                recommendedAction = "CLICK_ELEMENT",
                targetLabel = "Sound & vibration",
                reasoning = "Matches user audio troubleshooting goal."
            )
        }
        val screenReport = executor.execute(
            call = FunctionCallPart(
                name = "analyze_screen",
                args = mapOf(
                    "focus" to JsonPrimitive("interactive_elements"),
                    "question" to JsonPrimitive("Where is sound?"),
                    "include_screenshot" to JsonPrimitive(false),
                    "open_settings_if_missing" to JsonPrimitive(false)
                ),
                id = "s1"
            )
        )
        val resp = screenReport.responsePart.response
        assertTrue(resp["success"]?.jsonPrimitive?.booleanOrNull == true)
        assertEquals("Android Settings", resp["inferredSection"]?.jsonPrimitive?.content)
        val visualObj = resp["visualAnalysis"]?.jsonObject
        assertNotNull(visualObj)
        assertEquals("Sound & vibration", visualObj?.get("targetLabel")?.jsonPrimitive?.content)
        assertEquals("CLICK_ELEMENT", visualObj?.get("recommendedAction")?.jsonPrimitive?.content)

        // Level 2 Brain fallback maps disabled diagnose_device_setting -> open_system_settings
        registry.setToolEnabled("diagnose_device_setting", false)
        val diagFallback = engine.executeToolCall(
            call = FunctionCallPart(
                name = "diagnose_device_setting",
                args = mapOf("setting_area" to JsonPrimitive("sound")),
                id = "d1"
            ),
            settings = AppSettings(confirmSensitiveActions = false),
            intentSummary = "Check sound settings"
        )
        assertTrue(diagFallback.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull == true)
    }
}
