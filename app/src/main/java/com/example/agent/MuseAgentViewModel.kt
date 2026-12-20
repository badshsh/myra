/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.agent

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.location.DeviceLocationSnapshot
import com.example.location.LiveLocationProvider
import com.example.places.LocalPlacesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

enum class AgentWorkspaceTab(val label: String) {
    TIMELINE("Timeline"),
    BROWSER("Live Browser"),
    HISTORY("Missions")
}

data class MuseAgentUiState(
    val goalInput: String = "",
    val activeTab: AgentWorkspaceTab = AgentWorkspaceTab.TIMELINE,
    val missions: List<AgentMission> = emptyList(),
    val activeMissionId: String? = null,
    val isBusy: Boolean = false,
    val capturedBrowserExcerpt: String = "",
    val errorBanner: String? = null,
    val statusBanner: String? = null,
    val liveLocation: DeviceLocationSnapshot? = null
) {
    val activeMission: AgentMission?
        get() = missions.firstOrNull { it.id == activeMissionId } ?: missions.firstOrNull()
}

@HiltViewModel
class MuseAgentViewModel @Inject constructor(
    private val agentEngine: MuseAgentEngine,
    private val agentStore: MuseAgentStore,
    private val liveLocationProvider: LiveLocationProvider
) : ViewModel() {

    private val _uiState = MutableStateFlow(MuseAgentUiState())
    val uiState: StateFlow<MuseAgentUiState> = _uiState.asStateFlow()

    private var runnerJob: Job? = null

    init {
        viewModelScope.launch {
            val saved = agentStore.loadMissions()
            _uiState.update { state ->
                state.copy(
                    missions = saved,
                    activeMissionId = saved.firstOrNull()?.id
                )
            }
        }
    }

    fun onGoalInputChanged(value: String) {
        _uiState.update { it.copy(goalInput = value, errorBanner = null) }
    }

    fun selectTab(tab: AgentWorkspaceTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun clearBanners() {
        _uiState.update { it.copy(errorBanner = null, statusBanner = null) }
    }

    fun selectMission(missionId: String) {
        _uiState.update {
            it.copy(
                activeMissionId = missionId,
                activeTab = AgentWorkspaceTab.TIMELINE,
                capturedBrowserExcerpt = "",
                errorBanner = null
            )
        }
    }

    fun deleteMission(missionId: String) {
        if (_uiState.value.activeMissionId == missionId && _uiState.value.isBusy) {
            runnerJob?.cancel()
        }
        val remaining = _uiState.value.missions.filterNot { it.id == missionId }
        _uiState.update {
            it.copy(
                missions = remaining,
                activeMissionId = if (it.activeMissionId == missionId) remaining.firstOrNull()?.id else it.activeMissionId,
                isBusy = if (it.activeMissionId == missionId) false else it.isBusy
            )
        }
        viewModelScope.launch { agentStore.saveMissions(remaining) }
    }

    fun openSourceInBrowser(rawUrl: String) {
        val safeUrl = LocalPlacesRepository.sanitizeHttpUrl(rawUrl)
        if (safeUrl.isBlank()) return
        val mission = _uiState.value.activeMission
        if (mission != null) {
            updateMission(mission.id) { it.copy(browserUrl = safeUrl) }
        }
        _uiState.update { it.copy(activeTab = AgentWorkspaceTab.BROWSER) }
    }

    fun onBrowserUrlChanged(safeUrl: String) {
        val mission = _uiState.value.activeMission ?: return
        if (mission.browserUrl != safeUrl) {
            updateMission(mission.id) { it.copy(browserUrl = safeUrl) }
        }
    }

    fun onCapturedBrowserPage(title: String, excerpt: String) {
        val cleaned = "Page: $title\n${excerpt.take(2200)}"
        _uiState.update {
            it.copy(
                capturedBrowserExcerpt = cleaned,
                statusBanner = "Captured live browser text for agent synthesis."
            )
        }
        val mission = _uiState.value.activeMission ?: return
        appendLog(mission.id, "BROWSER", "Read live page: ${title.take(60)}")
    }

    fun launchStarterGoal(prompt: String) {
        _uiState.update { it.copy(goalInput = prompt) }
        startMission(prompt)
    }

    fun startMission(explicitGoal: String? = null) {
        val goal = (explicitGoal ?: _uiState.value.goalInput).trim()
        if (goal.isBlank()) {
            _uiState.update { it.copy(errorBanner = "Enter a goal for MYRA Agent to execute.") }
            return
        }
        runnerJob?.cancel()
        val missionId = "agent_${UUID.randomUUID().toString().take(8)}"
        val initialMission = AgentMission(
            id = missionId,
            goal = goal,
            title = goal.take(44),
            summary = "Analyzing goal and creating autonomous execution timeline...",
            status = AgentRunStatus.PLANNING,
            logs = listOf(AgentLogEntry(tag = "PLAN", message = "Mission created: $goal"))
        )
        _uiState.update { state ->
            state.copy(
                goalInput = "",
                missions = listOf(initialMission) + state.missions,
                activeMissionId = missionId,
                activeTab = AgentWorkspaceTab.TIMELINE,
                isBusy = true,
                capturedBrowserExcerpt = "",
                errorBanner = null,
                statusBanner = "Planning autonomous workflow..."
            )
        }

        runnerJob = viewModelScope.launch {
            try {
                // Opportunistically read live GPS if permission is already granted
                var locationSnapshot = _uiState.value.liveLocation
                if (locationSnapshot == null && liveLocationProvider.hasLocationPermission()) {
                    liveLocationProvider.fetchCurrentLocation(timeoutMs = 4500L).onSuccess { snap ->
                        locationSnapshot = snap
                        _uiState.update { it.copy(liveLocation = snap) }
                    }
                }

                val planResult = agentEngine.planMission(goal, locationSnapshot)
                val draft = planResult.getOrElse { err ->
                    val msg = err.localizedMessage ?: "Failed to plan mission."
                    updateMission(missionId) {
                        it.copy(
                            status = AgentRunStatus.FAILED,
                            logs = it.logs + AgentLogEntry(tag = "PLAN", message = msg, isError = true)
                        )
                    }
                    _uiState.update { it.copy(isBusy = false, errorBanner = msg, statusBanner = null) }
                    persistCurrentMissions()
                    return@launch
                }

                updateMission(missionId) {
                    it.copy(
                        title = draft.title,
                        summary = draft.summary,
                        steps = draft.steps,
                        followUpPrompts = draft.followUpPrompts,
                        status = AgentRunStatus.RUNNING,
                        activeStepIndex = 0,
                        logs = it.logs + AgentLogEntry(
                            tag = "PLAN",
                            message = "Created ${draft.steps.size}-step execution plan."
                        )
                    )
                }
                persistCurrentMissions()
                executeFromStep(missionId = missionId, startIndex = 0, userLocation = locationSnapshot)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Agent execution failed."
                updateMission(missionId) {
                    it.copy(
                        status = AgentRunStatus.FAILED,
                        logs = it.logs + AgentLogEntry(tag = "AGENT", message = msg, isError = true)
                    )
                }
                _uiState.update { it.copy(isBusy = false, errorBanner = msg, statusBanner = null) }
                persistCurrentMissions()
            }
        }
    }

    fun approvePendingStep() {
        val mission = _uiState.value.activeMission ?: return
        val pendingIdx = mission.steps.indexOfFirst { it.status == AgentStepStatus.AWAITING_APPROVAL }
        if (pendingIdx == -1) return
        val step = mission.steps[pendingIdx]
        val updatedSteps = mission.steps.toMutableList().apply {
            this[pendingIdx] = step.copy(
                status = AgentStepStatus.COMPLETED,
                outputSummary = "Approved by user via Sentinel checkpoint.",
                completedAtMillis = System.currentTimeMillis()
            )
        }
        updateMission(mission.id) {
            it.copy(
                steps = updatedSteps,
                status = AgentRunStatus.RUNNING,
                logs = it.logs + AgentLogEntry(tag = "SENTINEL", message = "Approved: ${step.title}")
            )
        }
        persistAndResume(mission.id, pendingIdx + 1)
    }

    fun skipPendingStep() {
        val mission = _uiState.value.activeMission ?: return
        val pendingIdx = mission.steps.indexOfFirst { it.status == AgentStepStatus.AWAITING_APPROVAL }
        if (pendingIdx == -1) return
        val step = mission.steps[pendingIdx]
        val updatedSteps = mission.steps.toMutableList().apply {
            this[pendingIdx] = step.copy(
                status = AgentStepStatus.SKIPPED,
                outputSummary = "Skipped by user at Sentinel checkpoint.",
                completedAtMillis = System.currentTimeMillis()
            )
        }
        updateMission(mission.id) {
            it.copy(
                steps = updatedSteps,
                status = AgentRunStatus.RUNNING,
                logs = it.logs + AgentLogEntry(tag = "SENTINEL", message = "Skipped: ${step.title}")
            )
        }
        persistAndResume(mission.id, pendingIdx + 1)
    }

    fun pauseActiveMission() {
        val mission = _uiState.value.activeMission ?: return
        if (!_uiState.value.isBusy) return
        runnerJob?.cancel()
        updateMission(mission.id) {
            it.copy(
                status = AgentRunStatus.PAUSED,
                logs = it.logs + AgentLogEntry(tag = "AGENT", message = "Paused by user.")
            )
        }
        _uiState.update { it.copy(isBusy = false, statusBanner = "Mission paused.") }
        viewModelScope.launch { persistCurrentMissions() }
    }

    fun resumeActiveMission() {
        val mission = _uiState.value.activeMission ?: return
        if (mission.status != AgentRunStatus.PAUSED) return
        val nextIdx = mission.steps.indexOfFirst {
            it.status == AgentStepStatus.PENDING || it.status == AgentStepStatus.RUNNING
        }
        if (nextIdx == -1) return
        updateMission(mission.id) {
            it.copy(
                status = AgentRunStatus.RUNNING,
                logs = it.logs + AgentLogEntry(tag = "AGENT", message = "Resumed by user.")
            )
        }
        persistAndResume(mission.id, nextIdx)
    }

    fun cancelActiveMission() {
        val mission = _uiState.value.activeMission ?: return
        runnerJob?.cancel()
        updateMission(mission.id) {
            it.copy(
                status = AgentRunStatus.CANCELLED,
                logs = it.logs + AgentLogEntry(tag = "AGENT", message = "Cancelled by user.")
            )
        }
        _uiState.update { it.copy(isBusy = false, statusBanner = "Mission cancelled.") }
        viewModelScope.launch { persistCurrentMissions() }
    }

    private fun persistAndResume(missionId: String, nextIdx: Int) {
        runnerJob?.cancel()
        _uiState.update { it.copy(isBusy = true, errorBanner = null) }
        runnerJob = viewModelScope.launch {
            persistCurrentMissions()
            executeFromStep(
                missionId = missionId,
                startIndex = nextIdx,
                userLocation = _uiState.value.liveLocation
            )
        }
    }

    private suspend fun executeFromStep(
        missionId: String,
        startIndex: Int,
        userLocation: DeviceLocationSnapshot?
    ) {
        val current = _uiState.value.missions.firstOrNull { it.id == missionId } ?: return
        val stepCount = current.steps.size
        for (idx in startIndex until stepCount) {
            val missionSnapshot = _uiState.value.missions.firstOrNull { it.id == missionId } ?: return
            val step = missionSnapshot.steps.getOrNull(idx) ?: continue

            // Sentinel Human-in-the-Loop checkpoint
            if (step.requiresApproval || step.type == AgentStepType.APPROVAL_GATE) {
                if (step.status != AgentStepStatus.COMPLETED && step.status != AgentStepStatus.SKIPPED) {
                    val waitingSteps = missionSnapshot.steps.toMutableList().apply {
                        this[idx] = step.copy(
                            status = AgentStepStatus.AWAITING_APPROVAL,
                            startedAtMillis = System.currentTimeMillis()
                        )
                    }
                    updateMission(missionId) {
                        it.copy(
                            steps = waitingSteps,
                            activeStepIndex = idx,
                            status = AgentRunStatus.AWAITING_APPROVAL,
                            logs = it.logs + AgentLogEntry(
                                tag = "SENTINEL",
                                message = "Paused for approval: ${step.title}"
                            )
                        )
                    }
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            statusBanner = "Sentinel paused: approval required for \"${step.title}\"."
                        )
                    }
                    persistCurrentMissions()
                    return
                }
            }

            // Mark running
            val runningSteps = missionSnapshot.steps.toMutableList().apply {
                this[idx] = step.copy(
                    status = AgentStepStatus.RUNNING,
                    startedAtMillis = System.currentTimeMillis()
                )
            }
            updateMission(missionId) {
                it.copy(
                    steps = runningSteps,
                    activeStepIndex = idx,
                    status = AgentRunStatus.RUNNING,
                    logs = it.logs + AgentLogEntry(
                        tag = step.type.name.take(8),
                        message = "Running: ${step.title}"
                    )
                )
            }
            _uiState.update { it.copy(statusBanner = "${step.type.label}: ${step.title}") }

            when (step.type) {
                AgentStepType.WEB_RESEARCH -> {
                    val query = step.queryOrTarget.ifBlank { missionSnapshot.goal }
                    val res = agentEngine.executeWebResearch(query)
                    res.fold(
                        onSuccess = { (summary, newSources) ->
                            val firstUrl = newSources.firstOrNull()?.url.orEmpty()
                            applyStepOutcome(missionId, idx) { s ->
                                s.copy(
                                    status = AgentStepStatus.COMPLETED,
                                    outputSummary = summary,
                                    sources = newSources,
                                    completedAtMillis = System.currentTimeMillis()
                                )
                            }
                            updateMission(missionId) { m ->
                                val mergedSources = (m.sources + newSources).distinctBy { it.url }
                                m.copy(
                                    sources = mergedSources,
                                    browserUrl = m.browserUrl.ifBlank { firstUrl },
                                    logs = m.logs + AgentLogEntry(
                                        tag = "WEB",
                                        message = "Collected ${newSources.size} live sources."
                                    )
                                )
                            }
                        },
                        onFailure = { err ->
                            val msg = err.localizedMessage ?: "Web search failed."
                            applyStepOutcome(missionId, idx) { s ->
                                s.copy(
                                    status = AgentStepStatus.FAILED,
                                    errorDetail = msg,
                                    completedAtMillis = System.currentTimeMillis()
                                )
                            }
                            appendLog(missionId, "WEB", msg, isError = true)
                        }
                    )
                }

                AgentStepType.LOCAL_PLACES -> {
                    val query = step.queryOrTarget.ifBlank { missionSnapshot.goal }
                    val res = agentEngine.executeLocalPlaces(query, userLocation)
                    res.fold(
                        onSuccess = { (summary, placesFence) ->
                            applyStepOutcome(missionId, idx) { s ->
                                s.copy(
                                    status = AgentStepStatus.COMPLETED,
                                    outputSummary = summary,
                                    completedAtMillis = System.currentTimeMillis()
                                )
                            }
                            updateMission(missionId) { m ->
                                m.copy(
                                    placesFencePayload = placesFence,
                                    logs = m.logs + AgentLogEntry(tag = "MAP", message = "Loaded real OpenStreetMap places.")
                                )
                            }
                        },
                        onFailure = { err ->
                            val msg = err.localizedMessage ?: "Local places lookup returned no results."
                            applyStepOutcome(missionId, idx) { s ->
                                s.copy(
                                    status = AgentStepStatus.FAILED,
                                    errorDetail = msg,
                                    completedAtMillis = System.currentTimeMillis()
                                )
                            }
                            appendLog(missionId, "MAP", msg, isError = true)
                        }
                    )
                }

                AgentStepType.OPEN_BROWSER -> {
                    val latestMission = _uiState.value.missions.firstOrNull { it.id == missionId }
                    val candidateUrl = LocalPlacesRepository.sanitizeHttpUrl(
                        step.queryOrTarget.ifBlank { latestMission?.sources?.firstOrNull()?.url.orEmpty() }
                    )
                    if (candidateUrl.isNotBlank()) {
                        updateMission(missionId) { it.copy(browserUrl = candidateUrl) }
                        applyStepOutcome(missionId, idx) { s ->
                            s.copy(
                                status = AgentStepStatus.COMPLETED,
                                outputSummary = "Opened live verified page: $candidateUrl",
                                completedAtMillis = System.currentTimeMillis()
                            )
                        }
                        appendLog(missionId, "BROWSER", "Live browser loaded: $candidateUrl")
                    } else {
                        applyStepOutcome(missionId, idx) { s ->
                            s.copy(
                                status = AgentStepStatus.SKIPPED,
                                outputSummary = "No verified HTTPS URL available to load yet.",
                                completedAtMillis = System.currentTimeMillis()
                            )
                        }
                    }
                }

                AgentStepType.DEVICE_TOOL, AgentStepType.APPROVAL_GATE -> {
                    applyStepOutcome(missionId, idx) { s ->
                        s.copy(
                            status = AgentStepStatus.COMPLETED,
                            outputSummary = "Checkpoint cleared.",
                            completedAtMillis = System.currentTimeMillis()
                        )
                    }
                }

                AgentStepType.SYNTHESIZE_REPORT -> {
                    val latest = _uiState.value.missions.firstOrNull { it.id == missionId } ?: return
                    val synth = agentEngine.synthesizeFinalReport(
                        mission = latest,
                        capturedBrowserText = _uiState.value.capturedBrowserExcerpt
                    )
                    synth.fold(
                        onSuccess = { report ->
                            val fullReport = if (latest.placesFencePayload.isNotBlank()) {
                                "$report\n\n${latest.placesFencePayload}"
                            } else {
                                report
                            }
                            applyStepOutcome(missionId, idx) { s ->
                                s.copy(
                                    status = AgentStepStatus.COMPLETED,
                                    outputSummary = "Synthesized final report (${report.length} chars).",
                                    completedAtMillis = System.currentTimeMillis()
                                )
                            }
                            updateMission(missionId) { m ->
                                m.copy(
                                    finalReportMarkdown = fullReport,
                                    status = AgentRunStatus.COMPLETED,
                                    logs = m.logs + AgentLogEntry(tag = "DONE", message = "Final report ready.")
                                )
                            }
                        },
                        onFailure = { err ->
                            val msg = err.localizedMessage ?: "Failed to synthesize final report."
                            applyStepOutcome(missionId, idx) { s ->
                                s.copy(
                                    status = AgentStepStatus.FAILED,
                                    errorDetail = msg,
                                    completedAtMillis = System.currentTimeMillis()
                                )
                            }
                            updateMission(missionId) { m ->
                                m.copy(
                                    status = AgentRunStatus.FAILED,
                                    logs = m.logs + AgentLogEntry(tag = "DONE", message = msg, isError = true)
                                )
                            }
                            _uiState.update { it.copy(errorBanner = msg) }
                        }
                    )
                }
            }
            persistCurrentMissions()
        }

        val finalState = _uiState.value.missions.firstOrNull { it.id == missionId }
        if (finalState != null && finalState.status == AgentRunStatus.RUNNING) {
            updateMission(missionId) { it.copy(status = AgentRunStatus.COMPLETED) }
            persistCurrentMissions()
        }
        _uiState.update {
            it.copy(
                isBusy = false,
                statusBanner = if (finalState?.status == AgentRunStatus.FAILED) null else "Mission finished."
            )
        }
    }

    private fun applyStepOutcome(
        missionId: String,
        stepIndex: Int,
        transform: (AgentStep) -> AgentStep
    ) {
        updateMission(missionId) { mission ->
            val updated = mission.steps.toMutableList()
            if (stepIndex in updated.indices) {
                updated[stepIndex] = transform(updated[stepIndex])
            }
            mission.copy(steps = updated, updatedAtMillis = System.currentTimeMillis())
        }
    }

    private fun appendLog(missionId: String, tag: String, message: String, isError: Boolean = false) {
        updateMission(missionId) { m ->
            m.copy(
                logs = (m.logs + AgentLogEntry(tag = tag, message = message, isError = isError)).takeLast(40),
                updatedAtMillis = System.currentTimeMillis()
            )
        }
    }

    private fun updateMission(missionId: String, transform: (AgentMission) -> AgentMission) {
        _uiState.update { state ->
            state.copy(
                missions = state.missions.map { m ->
                    if (m.id == missionId) transform(m).copy(updatedAtMillis = System.currentTimeMillis())
                    else m
                }
            )
        }
    }

    private suspend fun persistCurrentMissions() {
        agentStore.saveMissions(_uiState.value.missions)
    }
}
