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
import android.content.Intent
import android.os.BatteryManager
import androidx.test.core.app.ApplicationProvider
import com.example.alarms.AlarmTimerManager
import com.example.alarms.AlarmTimerRepository
import com.example.automation.AutomationEngine
import com.example.automation.AutomationRepository
import com.example.brain.AutoToolCreatorService
import com.example.brain.AutoToolValidator
import com.example.brain.BrainIntentCategory
import com.example.brain.DynamicToolRegistry
import com.example.brain.DynamicToolStep
import com.example.brain.FallbackLevel
import com.example.brain.GeminiBrainEngine
import com.example.brain.MultiToolExecutionPlan
import com.example.brain.OrchestratedToolStep
import com.example.brain.StepExecutionMode
import com.example.brain.ToolCreationProposal
import com.example.brain.ToolParamType
import com.example.brain.ToolParameterSpec
import com.example.data.repository.SettingsRepository
import com.example.data.repository.myraDataStore
import com.example.device.DeviceCommandEngine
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
import com.example.tasks.AgentItemType
import com.example.tasks.AgentTaskRepository
import com.example.voice.commands.VoiceToolExecutor
import com.google.firebase.ai.type.FunctionCallPart
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class UniversalMultiToolBrainTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var registryFile: File
    private lateinit var memoryDb: MyraMemoryDatabase
    private lateinit var memoryManager: MemoryManager
    private lateinit var reminderRepo: ReminderRepository
    private lateinit var taskRepo: AgentTaskRepository
    private lateinit var registry: DynamicToolRegistry
    private lateinit var engine: GeminiBrainEngine

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        registryFile = File(context.filesDir, "myra_dynamic_tool_registry.json")
        if (registryFile.exists()) registryFile.delete()
        context.deleteDatabase(MyraMemoryDatabase.DB_NAME)
        ScreenContextAnalyzer.clearAssistSnapshot()

        memoryDb = MyraMemoryDatabase.build(context)
        memoryManager = MemoryManager(
            memoryDb.memoryDao(),
            AndroidKeystoreMemoryCipher(context, KeystoreCryptoManager())
        )
        val settingsRepo = SettingsRepository(app.myraDataStore, KeystoreCryptoManager())
        val deviceEngine = DeviceCommandEngine(app)
        reminderRepo = ReminderRepository(app)
        val reminderScheduler = ReminderScheduler(app, reminderRepo)
        val alarmManager = AlarmTimerManager(app, AlarmTimerRepository(app))
        val automationEngine = AutomationEngine(app, AutomationRepository(app), deviceEngine)
        taskRepo = AgentTaskRepository(app)
        val executor = VoiceToolExecutor(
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
        runBlocking {
            taskRepo.deleteItem("Chained Calculation Result", AgentItemType.NOTE)
        }
        if (memoryDb.isOpen) memoryDb.close()
        context.deleteDatabase(MyraMemoryDatabase.DB_NAME)
        if (registryFile.exists()) registryFile.delete()
        VoiceToolRegistry.syncDynamicConfiguration(emptyList(), emptySet(), emptyMap())
    }

    @Test
    fun `universal capability discovery, schema exposure, and legacy registry backward compatibility`() {
        // Legacy persisted JSON (no capabilities / alternativeToolIds / fallbackLevel fields) still loads cleanly
        registryFile.writeText(
            """
            {
              "disabledBuiltInIds": ["control_wifi"],
              "customTools": [],
              "proposals": [],
              "auditLog": [
                {
                  "id": "legacy-audit-1",
                  "toolId": "get_device_status",
                  "toolName": "Device Status",
                  "intentSummary": "Check battery",
                  "argumentsSummary": "{}",
                  "success": true,
                  "resultSummary": "Battery 90%",
                  "durationMs": 12
                }
              ],
              "diagnostics": []
            }
            """.trimIndent()
        )
        val reloaded = DynamicToolRegistry(context)
        assertEquals(1, reloaded.auditLog.value.size)
        assertFalse(reloaded.getTool("control_wifi")?.isEnabled ?: true)

        // Discover alternatives when control_wifi is disabled
        val wifiAlts = reloaded.findAlternativeTools(
            failedToolId = "control_wifi",
            intentSummary = "turn on wifi network",
            args = mapOf("enable" to JsonPrimitive(true))
        )
        assertTrue(
            "Expected control_device_toggle or open_system_settings in alternatives",
            wifiAlts.any { it.toolId == "control_device_toggle" || it.toolId == "open_system_settings" }
        )

        // Discover tools by natural capability query & inject prompt context
        val screenTools = reloaded.discoverToolsForCapability(
            query = "read screen and click button in app",
            intentCategory = BrainIntentCategory.DEVICE_CONTROL
        )
        assertTrue(screenTools.any { it.toolId == "analyze_screen" || it.toolId == "screen_interact" })

        val intent = engine.detectIntent("battery ar wifi status check koro", "Bangla")
        val promptCtx = engine.buildToolDiscoveryContext("battery check", intent)
        assertTrue(promptCtx.contains("Discovered Tools"))

        // Verify Gemini + OpenRouter tool schemas expose verify_after on screen_interact
        val openAiArray = VoiceToolRegistry.openAiToolsJsonArray()
        val screenInteractSchema = (0 until openAiArray.length())
            .map { openAiArray.getJSONObject(it).getJSONObject("function") }
            .firstOrNull { it.getString("name") == "screen_interact" }
        assertNotNull(screenInteractSchema)
        val props = screenInteractSchema!!.getJSONObject("parameters").getJSONObject("properties")
        assertTrue(props.has("verify_after"))
        assertTrue(props.has("expected_ui_hint"))
    }

    @Test
    fun `batch execution and multi-tool plan support parallel reads and intermediate result chaining`() = runTest {
        // 1. Batch tool execution preserves exact call order across parallel-safe calls
        val batchCalls = listOf(
            FunctionCallPart(
                name = "calculate_or_convert",
                args = mapOf("expression" to JsonPrimitive("12 * 8")),
                id = "b1"
            ),
            FunctionCallPart(
                name = "get_device_status",
                args = emptyMap(),
                id = "b2"
            )
        )
        val batchReports = engine.executeToolCallsBatch(
            calls = batchCalls,
            settings = AppSettings(confirmSensitiveActions = false),
            intentSummary = "Parallel check"
        )
        assertEquals(2, batchReports.size)
        assertTrue(batchReports[0].responsePart.response["success"]?.jsonPrimitive?.booleanOrNull == true)
        assertTrue(batchReports[0].responsePart.response.toString().contains("96"))
        assertTrue(batchReports[1].responsePart.response["success"]?.jsonPrimitive?.booleanOrNull == true)

        // 2. Multi-tool plan runs parallel batch and passes {{step-math.summary}} into dependent step
        val plan = MultiToolExecutionPlan(
            planId = "plan-chain-1",
            goalSummary = "Calculate math and save note",
            steps = listOf(
                OrchestratedToolStep(
                    stepId = "step-math",
                    toolName = "calculate_or_convert",
                    argsJsonStrings = mapOf("expression" to "25% of 400"),
                    executionMode = StepExecutionMode.PARALLEL,
                    parallelGroup = "grpA"
                ),
                OrchestratedToolStep(
                    stepId = "step-status",
                    toolName = "get_device_status",
                    argsJsonStrings = emptyMap(),
                    executionMode = StepExecutionMode.PARALLEL,
                    parallelGroup = "grpA"
                ),
                OrchestratedToolStep(
                    stepId = "step-note",
                    toolName = "manage_personal_tasks",
                    argsJsonStrings = mapOf(
                        "action" to "add_note",
                        "title" to "Chained Calculation Result",
                        "details" to "Computed value: {{step-math.summary}}"
                    ),
                    executionMode = StepExecutionMode.SEQUENTIAL,
                    dependsOnStepIds = listOf("step-math", "step-status")
                )
            )
        )
        val result = engine.executeMultiToolPlan(
            plan = plan,
            settings = AppSettings(confirmSensitiveActions = false),
            promptUserConfirmation = false
        )
        assertTrue("Expected multi-tool plan success: ${result.summaryMessage}", result.overallSuccess)
        assertEquals(listOf("step-math", "step-status", "step-note"), result.completedStepIds)
        val noteOutcome = result.stepOutcomes.last()
        assertEquals("manage_personal_tasks", noteOutcome.executedTool)
        assertTrue(noteOutcome.success)
    }

    @Test
    fun `universal fallback ladder recovers disabled and unknown tools without bypassing user confirmation denial`() = runTest {
        // 1. Disabled primary tool (control_wifi) recovers cleanly via Level 2 (control_device_toggle) or Level 4
        registry.setToolEnabled("control_wifi", false)
        val disabledWifiReport = engine.executeToolCall(
            call = FunctionCallPart(
                name = "control_wifi",
                args = mapOf("enable" to JsonPrimitive(true)),
                id = "fb-wifi-1"
            ),
            settings = AppSettings(confirmSensitiveActions = false),
            intentSummary = "Enable wifi"
        )
        val fallbackLvl = disabledWifiReport.responsePart.response["fallbackLevel"]?.jsonPrimitive?.intOrNull
        assertNotNull("Expected fallbackLevel metadata on recovered call", fallbackLvl)
        assertTrue("Expected fallbackLevel >= 2, was $fallbackLvl", (fallbackLvl ?: 0) >= 2)
        assertEquals(
            true,
            disabledWifiReport.responsePart.response["repairedViaFallback"]?.jsonPrimitive?.booleanOrNull
        )
        assertTrue(
            "Expected audit log to record fallbackLevel",
            registry.auditLog.value.any { it.toolId == "control_wifi" && it.fallbackLevel != null }
        )

        // 2. Unknown hallucinated tool ("check_battery_info") discovers compatible tool `get_device_status`
        val batteryIntent = Intent(Intent.ACTION_BATTERY_CHANGED).apply {
            putExtra(BatteryManager.EXTRA_LEVEL, 84)
            putExtra(BatteryManager.EXTRA_SCALE, 100)
            putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING)
            putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_USB)
        }
        app.sendStickyBroadcast(batteryIntent)

        val unknownReport = engine.executeToolCall(
            call = FunctionCallPart(
                name = "check_battery_info",
                args = emptyMap(),
                id = "fb-unknown-1"
            ),
            settings = AppSettings(confirmSensitiveActions = false),
            intentSummary = "Check battery percentage and charging status"
        )
        assertTrue(
            "Expected discovered alternative tool to succeed: ${unknownReport.summaryNote}",
            unknownReport.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull == true
        )
        assertEquals(
            "get_device_status",
            unknownReport.responsePart.response["executedTool"]?.jsonPrimitive?.content
        )

        // 3. Level 6 honest limitation when no tool or Accessibility UI can fulfill impossible request
        val impossibleReport = engine.executeToolCall(
            call = FunctionCallPart(
                name = "teleport_to_mars",
                args = mapOf("target_text" to JsonPrimitive("Launch Pad 9")),
                id = "fb-imp-1"
            ),
            settings = AppSettings(confirmSensitiveActions = false),
            intentSummary = "click Launch Pad 9 on screen"
        )
        assertFalse(
            "Expected Level 6 failure but got success: executedTool=${impossibleReport.responsePart.response["executedTool"]}, fallback=${impossibleReport.responsePart.response["fallbackLevel"]}, summary=${impossibleReport.summaryNote}",
            impossibleReport.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull ?: true
        )
        assertEquals(
            FallbackLevel.LEVEL_6_UNSUPPORTED.levelNumber,
            impossibleReport.responsePart.response["fallbackLevel"]?.jsonPrimitive?.intOrNull
        )

        // 4. Sensitive confirmation gate MUST NEVER be bypassed by fallback when user declines
        val sensitiveCall = FunctionCallPart(
            name = "agent_communicate",
            args = mapOf(
                "recipient" to JsonPrimitive("12345"),
                "action" to JsonPrimitive("call")
            ),
            id = "fb-sens-deny"
        )
        val deferred = async {
            engine.executeToolCall(
                call = sensitiveCall,
                settings = AppSettings(confirmSensitiveActions = true),
                intentSummary = "Call 12345",
                promptUserConfirmation = true,
                enableUniversalFallback = true
            )
        }
        var pending = engine.runtimeState.value.pendingConfirmation
        var waits = 0
        while (pending == null && waits < 30) {
            delay(15)
            pending = engine.runtimeState.value.pendingConfirmation
            waits++
        }
        assertNotNull(pending)
        engine.resolveSensitiveConfirmation(pending!!.id, approved = false)
        val deniedReport = deferred.await()
        assertFalse(deniedReport.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull ?: true)
        assertTrue(deniedReport.summaryNote.contains("cancelled", ignoreCase = true))
        assertEquals(null, deniedReport.responsePart.response["fallbackLevel"])
    }

    @Test
    fun `multi-tool plan replans failed step and preserves partial progress without duplicate mutating runs`() = runTest {
        // Clear existing reminders cleanly
        reminderRepo.getAll().forEach { reminderRepo.deleteById(it.id) }

        // Disable primary control_wifi so step 2 fails Level 1 and triggers self-replanning via fallback
        registry.setToolEnabled("control_wifi", false)

        val plan = MultiToolExecutionPlan(
            planId = "plan-replan-1",
            goalSummary = "Create reminder, toggle wifi, avoid duplicate reminder",
            steps = listOf(
                OrchestratedToolStep(
                    stepId = "step-create-reminder",
                    toolName = "create_reminder",
                    argsJsonStrings = mapOf(
                        "title" to "Team Standup Meeting",
                        "delay_minutes" to "30"
                    ),
                    executionMode = StepExecutionMode.SEQUENTIAL
                ),
                OrchestratedToolStep(
                    stepId = "step-toggle-wifi",
                    toolName = "control_wifi",
                    argsJsonStrings = mapOf("enable" to "true"),
                    executionMode = StepExecutionMode.SEQUENTIAL,
                    dependsOnStepIds = listOf("step-create-reminder"),
                    allowFallback = true
                ),
                // Re-list same completed stepId to verify partial-progress guard never re-executes it
                OrchestratedToolStep(
                    stepId = "step-create-reminder",
                    toolName = "create_reminder",
                    argsJsonStrings = mapOf(
                        "title" to "Team Standup Meeting",
                        "delay_minutes" to "30"
                    ),
                    executionMode = StepExecutionMode.SEQUENTIAL
                ),
                OrchestratedToolStep(
                    stepId = "step-final-math",
                    toolName = "calculate_or_convert",
                    argsJsonStrings = mapOf("expression" to "10 + 15"),
                    executionMode = StepExecutionMode.SEQUENTIAL
                )
            )
        )

        val result = engine.executeMultiToolPlan(
            plan = plan,
            settings = AppSettings(confirmSensitiveActions = false),
            promptUserConfirmation = false
        )
        assertTrue("Expected replanned workflow to succeed: ${result.summaryMessage}", result.overallSuccess)
        assertEquals(
            listOf("step-create-reminder", "step-toggle-wifi", "step-final-math"),
            result.completedStepIds
        )
        assertTrue(
            "Duplicate completed stepId must be marked skippedDuplicate",
            result.stepOutcomes.any { it.stepId == "step-create-reminder" && it.skippedDuplicate }
        )

        // Mutating reminder must have executed exactly once
        val savedReminders = reminderRepo.getAll()
        assertEquals(1, savedReminders.size)
        assertEquals("Team Standup Meeting", savedReminders.first().title)
    }

    @Test
    fun `analyze_screen exposes live interactiveElements and visibleTexts arrays for universal screen intelligence`() = runTest {
        ScreenContextAnalyzer.updateAssistSnapshot(
            ScreenSnapshot(
                packageName = "com.spotify.music",
                appLabel = "Spotify",
                windowTitle = "Home",
                visibleTexts = listOf("Liked Songs", "Daily Mix 1"),
                interactiveElements = listOf("[Button] Play", "[Input] Search"),
                isExternalApp = true
            )
        )

        val screenReport = engine.executeToolCall(
            call = FunctionCallPart(
                name = "analyze_screen",
                args = mapOf(
                    "focus" to JsonPrimitive("interactive_elements"),
                    "include_screenshot" to JsonPrimitive(false),
                    "open_settings_if_missing" to JsonPrimitive(false)
                ),
                id = "scr-1"
            ),
            settings = AppSettings(confirmSensitiveActions = false),
            intentSummary = "Inspect Spotify screen"
        )

        assertTrue(screenReport.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull == true)
        val interactive = (screenReport.responsePart.response["interactiveElements"] as? JsonArray)
            ?.jsonArray
            ?.map { it.jsonPrimitive.content }
            .orEmpty()
        assertTrue(interactive.contains("[Button] Play"))
        assertTrue(interactive.contains("[Input] Search"))

        // Verify approved dynamic workflow tool can also be discovered alongside built-in tools
        val proposal = ToolCreationProposal(
            proposalId = "prop-univ-1",
            toolId = "spotify_helper",
            toolName = "Spotify Helper",
            description = "Inspects current screen elements and opens music controls.",
            category = "Media",
            missingCapabilitySummary = "Custom media screen helper",
            analysisNotes = "Wraps analyze_screen safely",
            parameters = listOf(
                ToolParameterSpec("focus", ToolParamType.STRING, "Focus mode", required = false)
            ),
            workflowSteps = listOf(
                DynamicToolStep(
                    toolName = "analyze_screen",
                    argsTemplate = mapOf(
                        "focus" to "interactive_elements",
                        "include_screenshot" to "false",
                        "open_settings_if_missing" to "false"
                    )
                )
            ),
            kotlinCode = "suspend fun inspectMedia(): String = \"ok\""
        )
        val checks = AutoToolValidator.validateProposal(
            proposal,
            VoiceToolRegistry.builtInToolsInfo().map { it.name }.toSet()
        )
        registry.stageProposal(proposal.copy(validationChecks = checks, allChecksPassed = checks.all { it.passed }))
        assertTrue(registry.approveAndRegisterProposal("prop-univ-1").isSuccess)

        val discovered = engine.discoverToolsForPrompt("spotify media music controls")
        assertTrue(discovered.any { it.toolId == "spotify_helper" })
    }
}
