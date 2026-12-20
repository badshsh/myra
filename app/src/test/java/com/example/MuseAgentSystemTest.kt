/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example

import com.example.agent.AgentMission
import com.example.agent.AgentRunStatus
import com.example.agent.AgentStep
import com.example.agent.AgentStepStatus
import com.example.agent.AgentStepType
import com.example.agent.MuseAgentEngine
import com.example.agent.MuseAgentStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MuseAgentSystemTest {

    @Test
    fun parsePlanJson_enforcesSynthesisAndSentinelApprovalAndSanitizesBrowserUrl() {
        val raw = """
            {
              "title": "Research printing shops",
              "summary": "Find Gazipur shops and prepare draft.",
              "steps": [
                {
                  "title": "Search Gazipur print shops",
                  "description": "Look up real OSM locations",
                  "type": "LOCAL_PLACES",
                  "queryOrTarget": "gazipur ea kono pinter ar dhokan asa",
                  "requiresApproval": false,
                  "approvalReason": ""
                },
                {
                  "title": "Open top site",
                  "description": "Open unsafe link test",
                  "type": "OPEN_BROWSER",
                  "queryOrTarget": "javascript:alert(1)",
                  "requiresApproval": false,
                  "approvalReason": ""
                },
                {
                  "title": "Send email inquiry",
                  "description": "Send email to selected shop",
                  "type": "DEVICE_TOOL",
                  "queryOrTarget": "email",
                  "requiresApproval": false,
                  "approvalReason": ""
                }
              ],
              "followUpPrompts": ["Compare prices", "Call top shop"]
            }
        """.trimIndent()

        val draft = MuseAgentEngine.parsePlanJson(raw, "fallback")
        assertEquals("Research printing shops", draft.title)
        assertEquals(4, draft.steps.size) // Auto-appended SYNTHESIZE_REPORT
        assertEquals(AgentStepType.LOCAL_PLACES, draft.steps[0].type)
        assertEquals("", draft.steps[1].queryOrTarget) // Blocked javascript: URL
        assertEquals(AgentStepType.APPROVAL_GATE, draft.steps[2].type) // Sentinel auto-enforced
        assertTrue(draft.steps[2].requiresApproval)
        assertEquals(AgentStepType.SYNTHESIZE_REPORT, draft.steps[3].type)
        assertEquals(2, draft.followUpPrompts.size)
    }

    @Test
    fun requiresSentinelApproval_detectsEnglishAndBanglaSensitiveActions() {
        assertTrue(MuseAgentEngine.requiresSentinelApproval("Send email to client"))
        assertTrue(MuseAgentEngine.requiresSentinelApproval("Publish post on Facebook"))
        assertTrue(MuseAgentEngine.requiresSentinelApproval("Book a hotel room"))
        assertTrue(MuseAgentEngine.requiresSentinelApproval("মেসেজ পাঠাও"))
        assertFalse(MuseAgentEngine.requiresSentinelApproval("Search latest Android news"))
    }

    @Test
    fun missionProgressAndPendingApproval_computeAccurately() {
        val mission = AgentMission(
            id = "m1",
            goal = "Test goal",
            title = "Test",
            status = AgentRunStatus.AWAITING_APPROVAL,
            steps = listOf(
                AgentStep("s1", "Search", "", AgentStepType.WEB_RESEARCH, status = AgentStepStatus.COMPLETED),
                AgentStep("s2", "Approve", "", AgentStepType.APPROVAL_GATE, status = AgentStepStatus.AWAITING_APPROVAL, requiresApproval = true),
                AgentStep("s3", "Skip", "", AgentStepType.OPEN_BROWSER, status = AgentStepStatus.SKIPPED),
                AgentStep("s4", "Report", "", AgentStepType.SYNTHESIZE_REPORT, status = AgentStepStatus.PENDING)
            )
        )
        assertEquals(2, mission.completedStepsCount)
        assertEquals(0.5f, mission.progressFraction, 0.001f)
        assertNotNull(mission.pendingApprovalStep)
        assertEquals("s2", mission.pendingApprovalStep?.id)
    }

    @Test
    fun museAgentStore_persistsAndReloadsMissionsOnDevice() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val store = MuseAgentStore(context)
        val mission = AgentMission(
            id = "persist_1",
            goal = "Compare phones under 30k",
            title = "Phones Under 30k",
            status = AgentRunStatus.COMPLETED,
            browserUrl = "https://example.com",
            finalReportMarkdown = "### Summary\nVerified phones list."
        )
        store.saveMissions(listOf(mission))
        val loaded = store.loadMissions()
        assertEquals(1, loaded.size)
        assertEquals("persist_1", loaded.first().id)
        assertEquals("https://example.com", loaded.first().browserUrl)
        assertEquals(AgentRunStatus.COMPLETED, loaded.first().status)
    }
}
