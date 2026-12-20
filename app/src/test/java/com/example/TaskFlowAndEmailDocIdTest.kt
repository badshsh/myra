package com.example

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.alarms.AlarmTimerManager
import com.example.alarms.AlarmTimerRepository
import com.example.automation.AutomationEngine
import com.example.automation.AutomationRepository
import com.example.brain.AutoToolCreatorService
import com.example.brain.BrainIntentCategory
import com.example.brain.BrainPipelineStage
import com.example.brain.DynamicToolRegistry
import com.example.brain.GeminiBrainEngine
import com.example.brain.TaskFlowTerminationReason
import com.example.data.repository.SettingsRepository
import com.example.data.repository.UserDocumentIdResolver
import com.example.data.repository.myraDataStore
import com.example.device.DeviceCommandEngine
import com.example.gemini.VoiceToolRegistry
import com.example.memory.AndroidKeystoreMemoryCipher
import com.example.memory.MemoryManager
import com.example.memory.MyraMemoryDatabase
import com.example.reminders.ReminderRepository
import com.example.reminders.ReminderScheduler
import com.example.security.KeystoreCryptoManager
import com.example.tasks.AgentTaskRepository
import com.example.voice.commands.VoiceToolExecutor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TaskFlowAndEmailDocIdTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var registryFile: File
    private lateinit var memoryDb: MyraMemoryDatabase
    private lateinit var brain: GeminiBrainEngine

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
        val deviceEngine = DeviceCommandEngine(app)
        val toolExecutor = VoiceToolExecutor(
            deviceCommandEngine = deviceEngine,
            reminderScheduler = ReminderScheduler(app, ReminderRepository(app)),
            alarmTimerManager = AlarmTimerManager(app, AlarmTimerRepository(app)),
            automationEngine = AutomationEngine(app, AutomationRepository(app), deviceEngine),
            settingsRepository = settingsRepo,
            agentTaskRepository = AgentTaskRepository(app)
        )
        val registry = DynamicToolRegistry(app)
        brain = GeminiBrainEngine(
            dynamicToolRegistry = registry,
            autoToolCreatorService = AutoToolCreatorService(registry),
            voiceToolExecutor = toolExecutor,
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

    // -------------------------------------------------------------------------
    // PART 1: Automatic Intelligent Task Flow System Tests
    // -------------------------------------------------------------------------

    @Test
    fun normalConversationAndGreetings_neverActivateTaskFlow() {
        val prompts = listOf(
            "Hello.",
            "How are you?",
            "Tell me something.",
            "Explain artificial intelligence.",
            "What do you think?",
            "হ্যালো",
            "কেমন আছো?",
            "Facebook কী?",
            "Flashlight কীভাবে কাজ করে?",
            "Contact কী?",
            "What is a flashlight?",
            "How do I open Facebook?",
            "How to turn on flashlight?",
            "Tell me about YouTube."
        )
        for (prompt in prompts) {
            val intent = brain.detectIntent(prompt)
            assertEquals("Expected CONVERSATION for '$prompt'", BrainIntentCategory.CONVERSATION, intent.category)
            assertFalse("Must NOT be executable task for '$prompt'", intent.isExecutableTask)
            assertTrue("Must NOT suggest tools for '$prompt'", intent.suggestedTools.isEmpty())
            val session = brain.beginTaskFlowIfNeeded(intent, prompt)
            assertNull("Task Flow must NOT activate for '$prompt'", session)
            assertFalse("Task Flow active flag must stay false for '$prompt'", brain.isTaskFlowActive())
            assertEquals("Stage must stay IDLE for '$prompt'", BrainPipelineStage.IDLE, brain.runtimeState.value.stage)
        }
    }

    @Test
    fun deviceCommands_automaticallyActivateTaskFlow() {
        val singleStepCommands = listOf(
            "Open Facebook.",
            "Facebook খুলে দাও।",
            "Turn on the flashlight.",
            "Flashlight অন করো।",
            "Turn off Bluetooth.",
            "Save a new contact.",
            "Rahim-এর নম্বর Contact-এ সেভ করো।",
            "Open Spotify",
            "Navigate to Android Settings."
        )
        for (cmd in singleStepCommands) {
            val intent = brain.detectIntent(cmd)
            assertTrue("Expected executable task for '$cmd' (got ${intent.category})", intent.isExecutableTask)
            val session = brain.beginTaskFlowIfNeeded(intent, cmd)
            assertNotNull("Task Flow should auto-activate for '$cmd'", session)
            assertTrue(brain.isTaskFlowActive())
            brain.completeTaskFlow(TaskFlowTerminationReason.COMPLETED_VERIFIED)
            assertFalse("Task Flow should auto-close after completion for '$cmd'", brain.isTaskFlowActive())
        }
    }

    @Test
    fun multiStepCommands_keepTaskFlowActiveAcrossToolsUntilCompletion() {
        val prompt = "Facebook-এ আমার প্রথম পোস্টে কমেন্ট করো।"
        val intent = brain.detectIntent(prompt)
        assertTrue(intent.isExecutableTask)
        assertTrue("Expected multi-step detection for '$prompt'", intent.isMultiStepTask)

        val firstSession = brain.beginTaskFlowIfNeeded(intent, prompt)
        assertNotNull(firstSession)
        assertTrue(firstSession!!.isMultiStep)

        // Calling beginTaskFlowIfNeeded again reuses the active session (no duplicate sessions)
        val reusedSession = brain.beginTaskFlowIfNeeded(intent, prompt)
        assertEquals(firstSession.sessionId, reusedSession?.sessionId)

        // Recording an individual tool completion must NOT prematurely close a multi-step session
        brain.recordTaskFlowToolResult(toolName = "launch_app", success = true)
        assertTrue("Multi-step session must remain active after first step", brain.isTaskFlowActive())
        assertEquals(listOf("launch_app"), brain.runtimeState.value.taskFlowSession?.executedToolNames)

        brain.recordTaskFlowToolResult(toolName = "screen_interact", success = true)
        assertTrue(brain.isTaskFlowActive())
        assertEquals(listOf("launch_app", "screen_interact"), brain.runtimeState.value.taskFlowSession?.executedToolNames)

        // Final verification closes and clears temporary state
        brain.completeTaskFlow(TaskFlowTerminationReason.COMPLETED_VERIFIED)
        assertFalse(brain.isTaskFlowActive())
        assertNull(brain.runtimeState.value.taskFlowSession)
        assertEquals(TaskFlowTerminationReason.COMPLETED_VERIFIED, brain.runtimeState.value.lastTaskFlowTermination)
        assertEquals(BrainPipelineStage.IDLE, brain.runtimeState.value.stage)
    }

    @Test
    fun youtubePlayback_andConsecutiveCommands_manageCleanSessions() {
        val ytPrompt = "Open YouTube and play a video"
        val ytIntent = brain.detectIntent(ytPrompt)
        assertTrue(ytIntent.isExecutableTask)
        assertTrue(ytIntent.isMultiStepTask)
        val s1 = brain.beginTaskFlowIfNeeded(ytIntent, ytPrompt)
        assertNotNull(s1)
        brain.completeTaskFlow(TaskFlowTerminationReason.COMPLETED_VERIFIED)
        assertFalse(brain.isTaskFlowActive())

        val torchPrompt = "Turn on the flashlight"
        val torchIntent = brain.detectIntent(torchPrompt)
        val s2 = brain.beginTaskFlowIfNeeded(torchIntent, torchPrompt)
        assertNotNull(s2)
        assertTrue("Consecutive commands must start a clean fresh session", s1!!.sessionId != s2!!.sessionId)
        brain.completeTaskFlow(TaskFlowTerminationReason.COMPLETED_VERIFIED)
        assertFalse(brain.isTaskFlowActive())
    }

    @Test
    fun cancellationPermissionFailureAndUnrecoverableError_autoTerminateAndCleanUp() {
        // Explicit cancellation
        val cancelIntent = brain.detectIntent("Open Facebook")
        brain.beginTaskFlowIfNeeded(cancelIntent, "Open Facebook")
        brain.cancelActiveTaskFlow()
        assertFalse(brain.isTaskFlowActive())
        assertNull(brain.runtimeState.value.taskFlowSession)
        assertNull(brain.runtimeState.value.pendingConfirmation)
        assertEquals(TaskFlowTerminationReason.CANCELLED_BY_USER, brain.runtimeState.value.lastTaskFlowTermination)

        // Missing required permission auto-terminates
        val permIntent = brain.detectIntent("Save contact Rahim 01711002233")
        brain.beginTaskFlowIfNeeded(permIntent, "Save contact Rahim")
        brain.recordTaskFlowToolResult(
            toolName = "save_contact",
            success = false,
            missingPermission = "android.permission.WRITE_CONTACTS",
            errorMessage = "Contacts permission required"
        )
        assertFalse(brain.isTaskFlowActive())
        assertEquals(TaskFlowTerminationReason.PERMISSION_REQUIRED, brain.runtimeState.value.lastTaskFlowTermination)

        // Unrecoverable failure auto-terminates
        val errIntent = brain.detectIntent("Turn on the flashlight")
        brain.beginTaskFlowIfNeeded(errIntent, "Turn on flashlight")
        brain.completeTaskFlow(TaskFlowTerminationReason.FAILED_UNRECOVERABLE)
        assertFalse(brain.isTaskFlowActive())
        assertEquals(TaskFlowTerminationReason.FAILED_UNRECOVERABLE, brain.runtimeState.value.lastTaskFlowTermination)
        assertEquals(BrainPipelineStage.IDLE, brain.runtimeState.value.stage)
    }

    // -------------------------------------------------------------------------
    // PART 2: Firebase Email-as-Document-ID Helper & Migration Tests
    // -------------------------------------------------------------------------

    @Test
    fun emailNormalizationAndDocIdResolution_handlesVerifiedAndUnverifiedAccounts() {
        assertEquals("user1@gmail.com", UserDocumentIdResolver.normalizeEmail("  User1@Gmail.COM  "))
        assertTrue(UserDocumentIdResolver.isValidEmailDocId("user1@gmail.com"))
        assertFalse(UserDocumentIdResolver.isValidEmailDocId("User1@Gmail.COM"))
        assertFalse(UserDocumentIdResolver.isValidEmailDocId("not-an-email"))
        assertFalse(UserDocumentIdResolver.isValidEmailDocId("a/b@gmail.com"))

        // Verified Google login uses normalized email
        assertEquals(
            "alice@gmail.com",
            UserDocumentIdResolver.resolveTargetDocId(uid = "uid_alice", email = "  Alice@Gmail.com ", emailVerified = true)
        )
        // Unverified email falls back safely to UID
        assertEquals(
            "uid_alice",
            UserDocumentIdResolver.resolveTargetDocId(uid = "uid_alice", email = "alice@gmail.com", emailVerified = false)
        )
        // Distinct users resolve to distinct document IDs
        val aliceDoc = UserDocumentIdResolver.resolveTargetDocId("uid_a", "alice@gmail.com", true)
        val bobDoc = UserDocumentIdResolver.resolveTargetDocId("uid_b", "bob@gmail.com", true)
        assertTrue(aliceDoc != bobDoc)
    }

    @Test
    fun legacyMigration_preservesAllExistingFieldsAndPermanentUid() {
        val originalCreatedAt = "2025-01-01T00:00:00Z"
        val legacyData = mapOf<String, Any?>(
            "userId" to "uid_alice",
            "uid" to "uid_alice",
            "displayName" to "Alice Rahman",
            "fullName" to "Alice Rahman",
            "username" to "alice.r",
            "email" to "OLD@GMAIL.COM",
            "phoneNumber" to "+8801700000000",
            "photoUrl" to "https://example.com/alice.png",
            "bio" to "AI explorer",
            "country" to "Bangladesh",
            "preferredLanguage" to "Bangla",
            "language" to "Bangla",
            "personality" to "FRIENDLY",
            "personalityMode" to "FRIENDLY",
            "voiceName" to "Aoede",
            "callForYouName" to "Ali",
            "preferredTextModelId" to "gemini-2.5-flash",
            "preferredVoiceModelId" to "gemini-live",
            "preferredImageModelId" to "imagen-3",
            "setupCompleted" to true,
            "createdAt" to originalCreatedAt
        )

        val migrated = UserDocumentIdResolver.mergeUserDocumentForMigration(
            oldData = legacyData,
            uid = "uid_alice",
            normalizedEmail = "alice.new@gmail.com",
            fallbackDisplayName = "Fallback",
            updatedAtValue = "2026-01-01T00:00:00Z"
        )

        assertEquals("uid_alice", migrated["userId"])
        assertEquals("uid_alice", migrated["uid"])
        assertEquals("alice.new@gmail.com", migrated["email"])
        assertEquals("Alice Rahman", migrated["displayName"])
        assertEquals("alice.r", migrated["username"])
        assertEquals("AI explorer", migrated["bio"])
        assertEquals("Bangladesh", migrated["country"])
        assertEquals("Bangla", migrated["preferredLanguage"])
        assertEquals("Ali", migrated["callForYouName"])
        assertEquals(true, migrated["setupCompleted"])
        assertEquals(originalCreatedAt, migrated["createdAt"])

        assertTrue(
            UserDocumentIdResolver.verifyMigratedDocumentData(
                migrated = migrated,
                expectedUid = "uid_alice",
                expectedTargetDocId = "alice.new@gmail.com",
                sourceData = legacyData
            )
        )
    }

    @Test
    fun unmatchedUidAndVerificationChecks_preventUnsafeDeletion() {
        val bobLegacyDoc = mapOf<String, Any?>(
            "userId" to "uid_bob",
            "uid" to "uid_bob",
            "displayName" to "Bob",
            "email" to "bob@gmail.com",
            "preferredLanguage" to "English",
            "setupCompleted" to true
        )
        // Alice must never match Bob's document
        assertFalse(UserDocumentIdResolver.matchesOwnerUid(bobLegacyDoc, "uid_alice"))
        assertTrue(UserDocumentIdResolver.matchesOwnerUid(bobLegacyDoc, "uid_bob"))

        // Missing populated field fails verification
        val brokenMigration = bobLegacyDoc.toMutableMap().apply { remove("displayName") }
        assertFalse(
            UserDocumentIdResolver.verifyMigratedDocumentData(
                migrated = brokenMigration,
                expectedUid = "uid_bob",
                expectedTargetDocId = "bob@gmail.com",
                sourceData = bobLegacyDoc
            )
        )

        // Duplicate-safe backfill does not overwrite existing non-blank edits
        val existingTarget = mapOf<String, Any?>(
            "displayName" to "Updated Alice",
            "bio" to "",
            "country" to "Bangladesh"
        )
        val source = mapOf<String, Any?>(
            "displayName" to "Old Alice",
            "bio" to "Saved bio",
            "country" to "India"
        )
        val backfill = UserDocumentIdResolver.buildMissingFieldsBackfill(existingTarget, source)
        assertFalse("Must not overwrite existing displayName", backfill.containsKey("displayName"))
        assertFalse("Must not overwrite existing country", backfill.containsKey("country"))
        assertEquals("Saved bio", backfill["bio"])
    }
}
