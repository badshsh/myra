/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.codingagent

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.authentication.AuthErrorBanner
import com.example.presentation.components.MyraFloatingActionPill
import com.example.presentation.components.MyraFloatingChip
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.MyraPrimaryButton
import com.example.presentation.components.MyraScreenHeaderBar
import com.example.presentation.components.OfflineBanner
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.myraColors
import kotlinx.coroutines.launch

@Composable
fun CodingAgentScreen(
    viewModel: CodingAgentViewModel,
    onBack: () -> Unit,
    onSendToChatComplete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val controls by viewModel.controls.collectAsStateWithLifecycle()
    val savedProjects by viewModel.savedProjects.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val myra = MaterialTheme.myraColors

    var isExportingZip by remember { mutableStateOf(false) }

    val starterTemplates = remember {
        listOf(
            "Expense Tracker" to "Build a clean Material 3 Personal Expense Tracker Android app with category chips, monthly budget bar, and transaction list.",
            "Habit Coach" to "Create a Daily Habit & Streak Tracker Android app in Kotlin + Jetpack Compose with check-in toggles and weekly progress.",
            "Recipe Vault" to "Build an offline-friendly Recipe Book Android app with search, ingredient checklist, and step-by-step cooking timer.",
            "Study Timer" to "Build a Pomodoro Focus & Study Timer Android app with customizable work/break intervals and session counter."
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("coding_agent_screen")
    ) {
        MyraScreenHeaderBar(
            title = "Android App Builder",
            subtitle = "Prompt -> Kotlin & Compose Studio",
            leftIcon = Icons.AutoMirrored.Rounded.ArrowBack,
            leftContentDescription = "Back",
            onLeftClick = onBack,
            leftTestTag = "coding_agent_back_button"
        )

        OfflineBanner(isOnline = isOnline)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (!controls.statusBanner.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = myra.accentPrimary.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, myra.accentPrimary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = controls.statusBanner.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = viewModel::clearStatusBanner,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Dismiss banner", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }

                // App Prompt Composer Card
                MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Android, contentDescription = null, tint = myra.success)
                            Text(
                                text = "Describe your Android app",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                        StatusBadgePill(label = "COMPOSE M3", accentColor = myra.accentPrimary)
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = controls.promptInput,
                        onValueChange = viewModel::updatePrompt,
                        placeholder = {
                            Text("e.g., Build a clean To-Do & Mood Journal app with filters, calendar strip, and dark mode...")
                        },
                        minLines = 3,
                        maxLines = 5,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("coding_agent_prompt_input")
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        starterTemplates.forEach { (label, fullPrompt) ->
                            MyraFloatingChip(
                                selected = controls.promptInput.trim() == fullPrompt,
                                onClick = { viewModel.updatePrompt(fullPrompt) },
                                label = label
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    MyraPrimaryButton(
                        text = if (uiState is CodingAgentUiState.Generating) "Building Android Project..." else "Build Android App",
                        icon = Icons.Rounded.Build,
                        enabled = uiState !is CodingAgentUiState.Generating && isOnline,
                        onClick = viewModel::buildAppFromPrompt,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("coding_agent_build_button")
                    )
                }

                when (val state = uiState) {
                    is CodingAgentUiState.Idle -> {
                        MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 18.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Code,
                                    contentDescription = null,
                                    tint = myra.accentPrimary,
                                    modifier = Modifier.size(34.dp)
                                )
                                Text(
                                    text = "Full Kotlin + Jetpack Compose Project Generator",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                )
                                Text(
                                    text = "Describe any Android app idea above. MYRA writes Gradle files, Material 3 themes, ViewModels, and Compose screens—then lets you preview screens, copy code, refine, or export a ready-to-open Android Studio ZIP.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    is CodingAgentUiState.Generating -> {
                        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.5.dp,
                                        color = myra.accentPrimary
                                    )
                                    Text(
                                        text = state.progressMessage,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                    )
                                }
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(CircleShape),
                                    color = myra.accentPrimary
                                )
                                val kb = "%.1f".format(state.charsStreamed / 1024f)
                                Text(
                                    text = "Generated ${kb} KB of structured Android Studio files...",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    is CodingAgentUiState.Error -> {
                        AuthErrorBanner(state.message)
                    }

                    is CodingAgentUiState.Ready -> {
                        val project = state.project

                        // Project Summary + Export/Share Actions
                        MyraGlassCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("coding_agent_project_card"),
                            highlighted = true
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = project.appName,
                                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${project.packageName} · ${project.files.size} files",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = myra.accentPrimary
                                    )
                                }
                                StatusBadgePill(label = "READY", accentColor = myra.success)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = project.architectureSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MyraFloatingActionPill(
                                    label = if (isExportingZip) "Exporting..." else "Export ZIP",
                                    icon = Icons.Rounded.FolderZip,
                                    highlighted = true,
                                    onClick = {
                                        if (!isExportingZip) {
                                            isExportingZip = true
                                            scope.launch {
                                                val res = viewModel.exportProjectZipUri(project)
                                                isExportingZip = false
                                                res.fold(
                                                    onSuccess = { zipUri ->
                                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                                            type = "application/zip"
                                                            putExtra(Intent.EXTRA_STREAM, zipUri)
                                                            putExtra(Intent.EXTRA_SUBJECT, "${project.appName}.zip")
                                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                        }
                                                        context.startActivity(
                                                            Intent.createChooser(intent, "Export ${project.appName} Android Project")
                                                        )
                                                    },
                                                    onFailure = { err ->
                                                        Toast.makeText(
                                                            context,
                                                            err.localizedMessage ?: "Could not export ZIP",
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    }
                                                )
                                            }
                                        }
                                    },
                                    modifier = Modifier.testTag("coding_agent_export_zip_button")
                                )
                                MyraFloatingActionPill(
                                    label = "Send to Chat",
                                    icon = Icons.AutoMirrored.Rounded.Send,
                                    accentColor = myra.accentSecondary,
                                    onClick = { viewModel.sendProjectToChat(project, onSendToChatComplete) },
                                    modifier = Modifier.testTag("coding_agent_send_chat_button")
                                )
                            }
                        }

                        // 3 Studio Tabs: Preview | Files & Code | Refine & Library
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CodingAgentTab.entries.forEach { tab ->
                                MyraFloatingChip(
                                    selected = controls.selectedTab == tab,
                                    onClick = { viewModel.selectTab(tab) },
                                    label = tab.label,
                                    modifier = Modifier.testTag("coding_tab_${tab.name.lowercase()}")
                                )
                            }
                        }

                        when (controls.selectedTab) {
                            CodingAgentTab.PREVIEW -> {
                                CodingAgentPreviewPane(
                                    project = project,
                                    selectedScreenIndex = controls.selectedScreenIndex,
                                    onSelectScreen = viewModel::selectScreen,
                                    onSimulatedAction = { label ->
                                        Toast.makeText(
                                            context,
                                            "Preview action: \"$label\" verified",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                )
                            }

                            CodingAgentTab.FILES -> {
                                CodingAgentFilesPane(
                                    files = project.files,
                                    selectedPath = controls.selectedFilePath,
                                    onSelectFile = viewModel::selectFile,
                                    onCopyFile = { file ->
                                        clipboard.setText(AnnotatedString(file.content))
                                        Toast.makeText(context, "Copied ${file.path}", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }

                            CodingAgentTab.LIBRARY -> {
                                CodingAgentRefineAndLibraryPane(
                                    refineInput = controls.refineInput,
                                    onRefineInputChange = viewModel::updateRefinePrompt,
                                    onRefineSubmit = viewModel::refineCurrentProject,
                                    savedProjects = savedProjects,
                                    activeProjectId = project.id,
                                    onLoadProject = viewModel::loadProject,
                                    onDeleteProject = viewModel::deleteProject
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun CodingAgentPreviewPane(
    project: GeneratedAndroidProject,
    selectedScreenIndex: Int,
    onSelectScreen: (Int) -> Unit,
    onSimulatedAction: (String) -> Unit
) {
    val myra = MaterialTheme.myraColors
    val safeIndex = selectedScreenIndex.coerceIn(0, (project.screens.size - 1).coerceAtLeast(0))
    val activeScreen = project.screens.getOrNull(safeIndex)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (project.screens.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                project.screens.forEachIndexed { idx, spec ->
                    MyraFloatingChip(
                        selected = idx == safeIndex,
                        onClick = { onSelectScreen(idx) },
                        label = spec.name,
                        leadingIcon = Icons.Rounded.PhoneAndroid
                    )
                }
            }
        }

        if (activeScreen != null) {
            // Interactive Device Preview Frame
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(2.dp, myra.accentPrimary.copy(alpha = 0.45f)),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("coding_agent_preview_frame")
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = project.appName,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = myra.accentPrimary
                        )
                        StatusBadgePill(label = activeScreen.name.uppercase(), accentColor = myra.accentSecondary)
                    }

                    Text(
                        text = activeScreen.headline,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    if (activeScreen.subtitle.isNotBlank()) {
                        Text(
                            text = activeScreen.subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    activeScreen.components.forEach { item ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = myra.accentPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = item,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    Button(
                        onClick = { onSimulatedAction(activeScreen.primaryActionLabel) },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(activeScreen.primaryActionLabel)
                    }
                }
            }
        }

        if (project.dependencies.isNotEmpty()) {
            MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Included Libraries (${project.dependencies.size})",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = myra.accentPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                project.dependencies.forEach { dep ->
                    Text(
                        text = "• $dep",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun CodingAgentFilesPane(
    files: List<GeneratedAppFile>,
    selectedPath: String?,
    onSelectFile: (String) -> Unit,
    onCopyFile: (GeneratedAppFile) -> Unit
) {
    val activeFile = files.firstOrNull { it.path == selectedPath } ?: files.firstOrNull()
    val myra = MaterialTheme.myraColors

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            files.forEach { file ->
                val shortName = file.path.substringAfterLast('/')
                MyraFloatingChip(
                    selected = file.path == activeFile?.path,
                    onClick = { onSelectFile(file.path) },
                    label = shortName
                )
            }
        }

        activeFile?.let { file ->
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (myra.isDark) Color(0xFF0E1626) else Color(0xFFF6F9FE),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("coding_agent_code_viewer")
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = file.path,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = myra.accentPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { onCopyFile(file) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("coding_agent_copy_file_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Copy file source",
                                tint = myra.accentPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = file.content,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                lineHeight = 18.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CodingAgentRefineAndLibraryPane(
    refineInput: String,
    onRefineInputChange: (String) -> Unit,
    onRefineSubmit: () -> Unit,
    savedProjects: List<GeneratedAndroidProject>,
    activeProjectId: String,
    onLoadProject: (GeneratedAndroidProject) -> Unit,
    onDeleteProject: (String) -> Unit
) {
    val myra = MaterialTheme.myraColors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
            Text(
                text = "Refine Current App",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = refineInput,
                onValueChange = onRefineInputChange,
                placeholder = { Text("e.g., Add Room database persistence and dark theme toggle") },
                minLines = 2,
                maxLines = 4,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("coding_agent_refine_input")
            )
            Spacer(modifier = Modifier.height(10.dp))
            MyraPrimaryButton(
                text = "Apply Changes",
                icon = Icons.Rounded.AutoAwesome,
                onClick = onRefineSubmit,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("coding_agent_refine_button")
            )
        }

        if (savedProjects.isNotEmpty()) {
            Text(
                text = "Saved Projects (${savedProjects.size})",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
            )
            savedProjects.forEach { proj ->
                val isCurrent = proj.id == activeProjectId
                MyraGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    highlighted = isCurrent,
                    onClick = { onLoadProject(proj) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = proj.appName,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${proj.packageName} · ${proj.files.size} files",
                                style = MaterialTheme.typography.labelSmall,
                                color = myra.accentPrimary
                            )
                        }
                        IconButton(
                            onClick = { onDeleteProject(proj.id) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete saved project",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}
