/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.codingagent

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.NetworkMonitor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface CodingAgentUiState {
    data object Idle : CodingAgentUiState
    data class Generating(
        val progressMessage: String,
        val charsStreamed: Int = 0
    ) : CodingAgentUiState
    data class Ready(val project: GeneratedAndroidProject) : CodingAgentUiState
    data class Error(val message: String) : CodingAgentUiState
}

enum class CodingAgentTab(val label: String) {
    PREVIEW("Preview"),
    FILES("Files & Code"),
    LIBRARY("Refine & Library")
}

data class CodingAgentControlsState(
    val promptInput: String = "",
    val refineInput: String = "",
    val selectedTab: CodingAgentTab = CodingAgentTab.PREVIEW,
    val selectedScreenIndex: Int = 0,
    val selectedFilePath: String? = null,
    val statusBanner: String? = null
)

@HiltViewModel
class CodingAgentViewModel @Inject constructor(
    private val agentService: AndroidAppCodingAgentService,
    private val projectRepository: AndroidProjectRepository,
    private val networkMonitor: NetworkMonitor
) : ViewModel() {

    private var boundUserId: String = ""

    private val _uiState = MutableStateFlow<CodingAgentUiState>(CodingAgentUiState.Idle)
    val uiState: StateFlow<CodingAgentUiState> = _uiState.asStateFlow()

    private val _controls = MutableStateFlow(CodingAgentControlsState())
    val controls: StateFlow<CodingAgentControlsState> = _controls.asStateFlow()

    val savedProjects: StateFlow<List<GeneratedAndroidProject>> = projectRepository.projects
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val isOnline: StateFlow<Boolean> = networkMonitor.isOnline
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = true
        )

    init {
        val latest = projectRepository.projects.value.firstOrNull()
        if (latest != null) {
            _uiState.value = CodingAgentUiState.Ready(latest)
            _controls.update {
                it.copy(
                    selectedFilePath = latest.files.firstOrNull()?.path,
                    selectedScreenIndex = 0
                )
            }
        }
    }

    fun bindUser(userId: String) {
        boundUserId = userId
    }

    fun updatePrompt(value: String) {
        _controls.update { it.copy(promptInput = value, statusBanner = null) }
    }

    fun updateRefinePrompt(value: String) {
        _controls.update { it.copy(refineInput = value) }
    }

    fun selectTab(tab: CodingAgentTab) {
        _controls.update { it.copy(selectedTab = tab) }
    }

    fun selectScreen(index: Int) {
        _controls.update { it.copy(selectedScreenIndex = index.coerceAtLeast(0)) }
    }

    fun selectFile(path: String) {
        _controls.update { it.copy(selectedFilePath = path) }
    }

    fun loadProject(project: GeneratedAndroidProject) {
        _uiState.value = CodingAgentUiState.Ready(project)
        _controls.update {
            it.copy(
                selectedTab = CodingAgentTab.PREVIEW,
                selectedScreenIndex = 0,
                selectedFilePath = project.files.firstOrNull()?.path,
                statusBanner = "Loaded ${project.appName}"
            )
        }
    }

    fun deleteProject(projectId: String) {
        projectRepository.deleteProject(projectId)
        val current = (_uiState.value as? CodingAgentUiState.Ready)?.project
        if (current?.id == projectId) {
            val replacement = projectRepository.projects.value.firstOrNull()
            _uiState.value = if (replacement != null) {
                CodingAgentUiState.Ready(replacement)
            } else {
                CodingAgentUiState.Idle
            }
        }
    }

    fun buildAppFromPrompt() {
        val prompt = _controls.value.promptInput.trim()
        if (prompt.isEmpty()) {
            _uiState.value = CodingAgentUiState.Error("Describe the Android app you want MYRA to build.")
            return
        }
        if (!networkMonitor.isOnlineNow()) {
            _uiState.value = CodingAgentUiState.Error("No internet connection. Connect to run MYRA Coding Agent.")
            return
        }
        if (_uiState.value is CodingAgentUiState.Generating) return

        viewModelScope.launch {
            _uiState.value = CodingAgentUiState.Generating("Designing Compose screens & Gradle files...", 0)
            _controls.update { it.copy(statusBanner = null) }
            try {
                val result = agentService.generateAndroidProject(prompt) { chars, modelLabel ->
                    _uiState.value = CodingAgentUiState.Generating(
                        progressMessage = "$modelLabel streaming Kotlin & Compose sources...",
                        charsStreamed = chars
                    )
                }
                result.fold(
                    onSuccess = { project ->
                        projectRepository.saveProject(project)
                        _uiState.value = CodingAgentUiState.Ready(project)
                        _controls.update {
                            it.copy(
                                selectedTab = CodingAgentTab.PREVIEW,
                                selectedScreenIndex = 0,
                                selectedFilePath = project.files.firstOrNull()?.path,
                                statusBanner = "Built ${project.appName} (${project.files.size} files)"
                            )
                        }
                    },
                    onFailure = { err ->
                        _uiState.value = CodingAgentUiState.Error(
                            err.localizedMessage ?: "Failed to generate Android project."
                        )
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.value = CodingAgentUiState.Error(
                    e.localizedMessage ?: "Coding Agent failed unexpectedly."
                )
            }
        }
    }

    fun refineCurrentProject() {
        val current = (_uiState.value as? CodingAgentUiState.Ready)?.project ?: return
        val instruction = _controls.value.refineInput.trim()
        if (instruction.isEmpty()) {
            _controls.update { it.copy(statusBanner = "Enter a refinement instruction first.") }
            return
        }
        if (!networkMonitor.isOnlineNow()) {
            _controls.update { it.copy(statusBanner = "No internet connection for refinement.") }
            return
        }

        viewModelScope.launch {
            _uiState.value = CodingAgentUiState.Generating("Refining ${current.appName}...", 0)
            try {
                val result = agentService.refineAndroidProject(current, instruction) { chars, modelLabel ->
                    _uiState.value = CodingAgentUiState.Generating(
                        progressMessage = "$modelLabel updating files...",
                        charsStreamed = chars
                    )
                }
                result.fold(
                    onSuccess = { updated ->
                        projectRepository.saveProject(updated)
                        _uiState.value = CodingAgentUiState.Ready(updated)
                        _controls.update {
                            it.copy(
                                refineInput = "",
                                selectedTab = CodingAgentTab.PREVIEW,
                                selectedScreenIndex = 0,
                                selectedFilePath = updated.files.firstOrNull()?.path,
                                statusBanner = "Updated ${updated.appName} (${updated.files.size} files)"
                            )
                        }
                    },
                    onFailure = { err ->
                        _uiState.value = CodingAgentUiState.Ready(current)
                        _controls.update {
                            it.copy(statusBanner = err.localizedMessage ?: "Refinement failed.")
                        }
                    }
                )
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    suspend fun exportProjectZipUri(project: GeneratedAndroidProject): Result<Uri> {
        return projectRepository.exportProjectZip(project).mapCatching { file ->
            projectRepository.resolveShareableZipUri(file)
                ?: error("Could not create shareable URI for ${file.name}")
        }
    }

    fun sendProjectToChat(project: GeneratedAndroidProject, onSent: () -> Unit) {
        if (boundUserId.isBlank()) {
            _controls.update { it.copy(statusBanner = "No active workspace available.") }
            return
        }
        viewModelScope.launch {
            projectRepository.sendProjectSummaryToChat(boundUserId, project).fold(
                onSuccess = {
                    _controls.update { it.copy(statusBanner = "Shared ${project.appName} summary to chat.") }
                    onSent()
                },
                onFailure = { err ->
                    _controls.update {
                        it.copy(statusBanner = err.localizedMessage ?: "Failed to share project to chat.")
                    }
                }
            )
        }
    }

    fun clearStatusBanner() {
        _controls.update { it.copy(statusBanner = null) }
    }
}
