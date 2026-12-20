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
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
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
import com.example.brain.GeminiBrainEngine
import com.example.brain.ProposalStatus
import com.example.brain.ToolCreationProposal
import com.example.brain.ToolParamType
import com.example.brain.ToolParameterSpec
import com.example.data.repository.SettingsRepository
import com.example.data.repository.myraDataStore
import com.example.device.DeviceCommandEngine
import com.example.domain.model.AppSettings
import com.example.domain.model.ThemeMode
import com.example.gemini.VoiceToolRegistry
import com.example.memory.AndroidKeystoreMemoryCipher
import com.example.memory.MemoryManager
import com.example.memory.MyraMemoryDatabase
import com.example.reminders.ReminderRepository
import com.example.reminders.ReminderScheduler
import com.example.security.KeystoreCryptoManager
import com.example.settings.SettingsHubContent
import com.example.settings.SettingsSection
import com.example.tasks.AgentTaskRepository
import com.example.ui.theme.MyraTheme
import com.example.voice.commands.VoiceToolExecutor
import com.example.voice.wakeword.WakeListenerState
import com.google.firebase.ai.type.FunctionCallPart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GeminiBrainAndAutoToolTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var registryFile: File
    private lateinit var memoryDb: MyraMemoryDatabase
    private lateinit var memoryManager: MemoryManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        registryFile = File(context.filesDir, "myra_dynamic_tool_registry.json")
        if (registryFile.exists()) registryFile.delete()
        context.deleteDatabase(MyraMemoryDatabase.DB_NAME)
        memoryDb = MyraMemoryDatabase.build(context)
        memoryManager = MemoryManager(
            memoryDb.memoryDao(),
            AndroidKeystoreMemoryCipher(context, KeystoreCryptoManager())
        )
    }

    @After
    fun tearDown() {
        if (memoryDb.isOpen) memoryDb.close()
        context.deleteDatabase(MyraMemoryDatabase.DB_NAME)
        if (registryFile.exists()) registryFile.delete()
        VoiceToolRegistry.syncDynamicConfiguration(emptyList(), emptySet(), emptyMap())
    }

    private fun buildSafeProposal(
        proposalId: String = "prop-1",
        toolId: String = "quick_tax_calc"
    ): ToolCreationProposal {
        val raw = ToolCreationProposal(
            proposalId = proposalId,
            toolId = toolId,
            toolName = "Quick Tax Calculator",
            description = "Computes exact percentage or tax totals via MYRA math workflow.",
            category = "Productivity",
            missingCapabilitySummary = "Shortcut for tax calculation expression.",
            analysisNotes = "Binds safely to calculate_or_convert built-in handler.",
            parameters = listOf(
                ToolParameterSpec(
                    name = "expression",
                    type = ToolParamType.STRING,
                    description = "Math expression such as '15% of 2000'",
                    required = true
                )
            ),
            requiredPermissions = emptyList(),
            requiresConfirmation = false,
            workflowSteps = listOf(
                DynamicToolStep(
                    toolName = "calculate_or_convert",
                    argsTemplate = mapOf("expression" to "{{expression}}"),
                    note = "Run safe math evaluator"
                )
            ),
            kotlinCode = """
                suspend fun executeQuickTax(expression: String): String {
                    return SmartUtilityEngine.calculateOrConvert(expression).formattedResult
                }
            """.trimIndent()
        )
        val checks = AutoToolValidator.validateProposal(
            proposal = raw,
            existingBuiltInToolIds = VoiceToolRegistry.builtInToolsInfo().map { it.name }.toSet()
        )
        return raw.copy(
            validationChecks = checks,
            allChecksPassed = checks.all { it.passed }
        )
    }

    @Test
    fun `auto tool validator passes valid workflow and blocks DCL, keys, and recursion`() {
        val builtIns = VoiceToolRegistry.builtInToolsInfo().map { it.name }.toSet()

        val valid = buildSafeProposal()
        assertTrue("Safe proposal should pass all checks", valid.allChecksPassed)

        val dclProposal = valid.copy(
            kotlinCode = "val loader = DexClassLoader(path, outDir, null, classLoader); loader.loadClass(\"Evil\")"
        )
        val dclChecks = AutoToolValidator.validateProposal(dclProposal, builtIns)
        assertFalse(dclChecks.all { it.passed })
        assertFalse(dclChecks.first { it.checkName.contains("Security") }.passed)

        val leakedKeyProposal = valid.copy(
            kotlinCode = "private const val KEY = \"AIzaSyFakeSecretCredentialForTest\"; fun run() {}"
        )
        val keyChecks = AutoToolValidator.validateProposal(leakedKeyProposal, builtIns)
        assertFalse(keyChecks.first { it.checkName.contains("Security") }.passed)

        val recursiveProposal = valid.copy(
            workflowSteps = listOf(DynamicToolStep(toolName = "propose_new_tool"))
        )
        val recursionChecks = AutoToolValidator.validateProposal(recursiveProposal, builtIns)
        assertFalse(recursionChecks.first { it.checkName.contains("Workflow") }.passed)
    }

    @Test
    fun `dynamic tool registry stages proposals, requires approval, supports self-improvement rollback and audit`() {
        val registry = DynamicToolRegistry(context)
        assertTrue(registry.tools.value.isNotEmpty())
        assertTrue(registry.findDynamicTool("quick_tax_calc") == null)

        fun isToolInActiveDeclarations(toolName: String): Boolean {
            val arr = VoiceToolRegistry.jsonDeclarations()
            return (0 until arr.length()).any { idx ->
                arr.optJSONObject(idx)?.optString("name") == toolName
            }
        }

        // Unapproved proposals must NOT appear in VoiceToolRegistry declarations
        val baseDeclCount = VoiceToolRegistry.declarations.size
        val safe = buildSafeProposal()
        registry.stageProposal(safe)
        assertEquals(1, registry.proposals.value.size)
        assertEquals(ProposalStatus.PENDING_APPROVAL, registry.proposals.value.first().status)
        assertFalse(isToolInActiveDeclarations("quick_tax_calc"))

        // Reject invalid unsafe proposal approval attempt
        val unsafe = safe.copy(
            proposalId = "prop-bad",
            toolId = "unsafe_exec",
            kotlinCode = "Runtime.getRuntime().exec(\"su\")"
        )
        registry.stageProposal(unsafe)
        val badApprove = registry.approveAndRegisterProposal("prop-bad")
        assertTrue(badApprove.isFailure)

        // Explicit approval registers dynamic tool & updates VoiceToolRegistry
        val goodApprove = registry.approveAndRegisterProposal("prop-1")
        assertTrue(goodApprove.isSuccess)
        assertTrue(isToolInActiveDeclarations("quick_tax_calc"))
        assertEquals(baseDeclCount + 1, VoiceToolRegistry.declarations.size)

        // Record failure -> creates diagnostic -> self-improve description -> rollback works
        registry.recordExecutionAudit(
            toolId = "quick_tax_calc",
            intentSummary = "Calculate VAT",
            argumentsSummary = "expression=bad",
            success = false,
            resultSummary = "Failed expression parse",
            errorMessage = "Syntax error in input"
        )
        assertEquals(1, registry.auditLog.value.size)
        assertTrue(registry.diagnostics.value.any { it.toolId == "quick_tax_calc" && !it.resolved })

        val improved = registry.applySelfImprovementDescription(
            toolId = "quick_tax_calc",
            improvedDescription = "Computes arithmetic, tax percentages (e.g. '15% of 2000'), and unit conversions safely.",
            diagnosticId = registry.diagnostics.value.first().id
        )
        assertTrue(improved)
        val updatedDescriptor = registry.getTool("quick_tax_calc")
        assertNotNull(updatedDescriptor)
        assertEquals(2, updatedDescriptor!!.version)
        assertTrue(updatedDescriptor.versionHistory.isNotEmpty())
        assertTrue(registry.diagnostics.value.none { it.toolId == "quick_tax_calc" && !it.resolved })

        val rolledBack = registry.rollbackToolVersion("quick_tax_calc", targetVersion = 1)
        assertTrue(rolledBack.isSuccess)
        assertEquals(safe.description, registry.getTool("quick_tax_calc")?.description)

        // Removing custom tool cleans up VoiceToolRegistry
        registry.removeDynamicTool("quick_tax_calc")
        assertNull(registry.getTool("quick_tax_calc"))
        assertFalse(isToolInActiveDeclarations("quick_tax_calc"))
    }

    @Test
    fun `brain engine detects multilingual intent, gates sensitive calls with confirmation, and executes approved dynamic workflow`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val settingsRepo = SettingsRepository(app.myraDataStore, KeystoreCryptoManager())
        val deviceEngine = DeviceCommandEngine(app)
        val reminderScheduler = ReminderScheduler(app, ReminderRepository(app))
        val alarmManager = AlarmTimerManager(app, AlarmTimerRepository(app))
        val automationEngine = AutomationEngine(app, AutomationRepository(app), deviceEngine)
        val executor = VoiceToolExecutor(
            deviceCommandEngine = deviceEngine,
            reminderScheduler = reminderScheduler,
            alarmTimerManager = alarmManager,
            automationEngine = automationEngine,
            settingsRepository = settingsRepo,
            agentTaskRepository = AgentTaskRepository(app)
        )
        val registry = DynamicToolRegistry(app)
        val engine = GeminiBrainEngine(
            dynamicToolRegistry = registry,
            autoToolCreatorService = AutoToolCreatorService(registry),
            voiceToolExecutor = executor,
            memoryManager = memoryManager
        )

        // 1. Multilingual intent detection (Bangla + English)
        val banglaIntent = engine.detectIntent("আমার টর্চ অন করো", "Bangla")
        assertEquals(BrainIntentCategory.DEVICE_CONTROL, banglaIntent.category)
        assertEquals("Bangla", banglaIntent.languageHint)
        assertTrue(banglaIntent.suggestedTools.contains("control_flashlight"))

        val alarmIntent = engine.detectIntent("Set an alarm for 6:30 am", "English")
        assertEquals(BrainIntentCategory.SCHEDULING, alarmIntent.category)

        // 2. Approve dynamic workflow tool and execute with {{expression}} substitution
        registry.stageProposal(buildSafeProposal())
        assertTrue(registry.approveAndRegisterProposal("prop-1").isSuccess)

        val workflowCall = FunctionCallPart(
            name = "quick_tax_calc",
            args = mapOf("expression" to JsonPrimitive("18% of 2450")),
            id = "call-wf-1"
        )
        val wfReport = engine.executeToolCall(
            call = workflowCall,
            settings = AppSettings(confirmSensitiveActions = true),
            intentSummary = "Tax calculation"
        )
        val wfSuccess = wfReport.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull ?: false
        assertTrue("Expected dynamic workflow success: ${wfReport.summaryNote}", wfSuccess)
        assertTrue(wfReport.responsePart.response.toString().contains("441"))

        // 3. Sensitive action triggers confirmation dialog state and blocks if declined
        val sensitiveCall = FunctionCallPart(
            name = "agent_communicate",
            args = mapOf("recipient_or_number" to JsonPrimitive("12345"), "action" to JsonPrimitive("call")),
            id = "call-sens-1"
        )
        val deferredReport = async {
            engine.executeToolCall(
                call = sensitiveCall,
                settings = AppSettings(confirmSensitiveActions = true),
                intentSummary = "Place call",
                promptUserConfirmation = true
            )
        }
        // Wait briefly for pendingConfirmation to populate
        var pending = engine.runtimeState.value.pendingConfirmation
        var attempts = 0
        while (pending == null && attempts < 20) {
            kotlinx.coroutines.delay(15)
            pending = engine.runtimeState.value.pendingConfirmation
            attempts++
        }
        assertNotNull("Sensitive action should request user confirmation", pending)
        engine.resolveSensitiveConfirmation(pending!!.id, approved = false)

        val cancelledReport = deferredReport.await()
        assertFalse(cancelledReport.responsePart.response["success"]?.jsonPrimitive?.booleanOrNull ?: true)
        assertTrue(cancelledReport.summaryNote.contains("cancelled", ignoreCase = true))
    }

    @Test
    fun `memory manager supports single memory deletion and full account memory purge`() = runTest {
        val uid = "brain_mem_user"
        memoryManager.processConversationTurn(
            userId = uid,
            conversationId = "c-mem-1",
            userText = "Remember that my favorite language is Kotlin and I live in Dhaka.",
            assistantText = "Saved your Kotlin and Dhaka notes."
        )
        val initial = memoryManager.getAllActiveMemories(uid)
        assertTrue("Expected saved memories", initial.isNotEmpty())

        val firstId = initial.first().id
        assertTrue(memoryManager.deleteMemoryById(uid, firstId))
        assertTrue(memoryManager.getAllActiveMemories(uid).none { it.id == firstId })

        assertTrue(memoryManager.clearAllMemoriesForUser(uid))
        assertTrue(memoryManager.getAllActiveMemories(uid).isEmpty())
    }

    @Test
    fun `settings hub exposes AI Brain Auto Tools entry and filters cleanly`() {
        var openedSection: SettingsSection? = null
        composeTestRule.setContent {
            MyraTheme(themeMode = ThemeMode.LIGHT) {
                SettingsHubContent(
                    isGuest = false,
                    profile = null,
                    settings = AppSettings(),
                    wakeEnrolled = false,
                    wakeListenerState = WakeListenerState.ARMED,
                    isOrbOverlayVisible = false,
                    onOpenSection = { openedSection = it },
                    onOpenSidebar = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("settings_search_input").performTextInput("Auto Tools")
        composeTestRule.onNodeWithTag("settings_ai_brain_tools").assertIsDisplayed().performClick()
        assertEquals(SettingsSection.AI_BRAIN_TOOLS, openedSection)
    }
}
