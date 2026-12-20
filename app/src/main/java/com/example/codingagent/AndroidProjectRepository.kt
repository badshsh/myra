/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.codingagent

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import com.example.conversation.UnifiedConversationCoordinator
import com.example.domain.model.MessageRole
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidProjectRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val unifiedConversationCoordinator: UnifiedConversationCoordinator
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val projectsFile: File
        get() = File(context.filesDir, PROJECTS_FILE_NAME)

    private val exportedAppsDir: File
        get() = File(context.filesDir, "exported_apps").apply { mkdirs() }

    private val _projects = MutableStateFlow<List<GeneratedAndroidProject>>(loadFromDisk())
    val projects: StateFlow<List<GeneratedAndroidProject>> = _projects.asStateFlow()

    fun saveProject(project: GeneratedAndroidProject) {
        val next = (listOf(project) + _projects.value.filterNot { it.id == project.id })
            .take(MAX_SAVED_PROJECTS)
        _projects.value = next
        persistToDisk(next)
    }

    fun deleteProject(projectId: String) {
        val next = _projects.value.filterNot { it.id == projectId }
        _projects.value = next
        persistToDisk(next)
    }

    suspend fun exportProjectZip(project: GeneratedAndroidProject): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val safeSlug = project.appName
                .lowercase()
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
                .ifBlank { "myra_android_app" }
            val zipFile = File(exportedAppsDir, "${safeSlug}_${System.currentTimeMillis()}.zip")
            val addedPaths = mutableSetOf<String>()

            ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zipOut ->
                project.files.forEach { file ->
                    val normalized = normalizeZipEntryPath(file.path)
                    if (normalized.isNotBlank() && addedPaths.add(normalized)) {
                        zipOut.putNextEntry(ZipEntry(normalized))
                        zipOut.write(file.content.toByteArray(Charsets.UTF_8))
                        zipOut.closeEntry()
                    }
                }
                if (addedPaths.add("README.md")) {
                    val readmeContent = buildString {
                        appendLine("# ${project.appName}")
                        appendLine()
                        appendLine("Package: `${project.packageName}`")
                        appendLine()
                        appendLine(project.architectureSummary)
                        appendLine()
                        appendLine("## Build & Run")
                        appendLine(project.buildReadme)
                    }
                    zipOut.putNextEntry(ZipEntry("README.md"))
                    zipOut.write(readmeContent.toByteArray(Charsets.UTF_8))
                    zipOut.closeEntry()
                }
            }
            zipFile
        }
    }

    fun resolveShareableZipUri(zipFile: File): Uri? = runCatching {
        if (!zipFile.exists()) return@runCatching null
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", zipFile)
    }.getOrNull()

    suspend fun sendProjectSummaryToChat(
        uid: String,
        project: GeneratedAndroidProject
    ): Result<String> {
        if (uid.isBlank()) {
            return Result.failure(IllegalStateException("No active workspace available."))
        }
        val summary = buildString {
            appendLine("## Built Android App: ${project.appName}")
            appendLine("**Package:** `${project.packageName}`")
            appendLine()
            appendLine(project.architectureSummary)
            appendLine()
            appendLine("**Generated Files (${project.files.size}):**")
            project.files.take(10).forEach { f ->
                appendLine("- `${f.path}`")
            }
            if (project.files.size > 10) {
                appendLine("- ...and ${project.files.size - 10} more files")
            }
            appendLine()
            appendLine("Open **Android App Builder** from the menu to inspect full source code, switch screen previews, refine features, or export the `.zip` project.")
        }
        return unifiedConversationCoordinator.appendMessage(
            uid = uid,
            role = MessageRole.MODEL,
            content = summary,
            modelName = AndroidAppCodingAgentService.PRIMARY_MODEL_ID,
            sourceMode = "coding_agent",
            defaultTitle = "App: ${project.appName}"
        )
    }

    private fun normalizeZipEntryPath(rawPath: String): String {
        val cleaned = rawPath.replace('\\', '/').trim().trimStart('/')
        return cleaned.split('/')
            .filter { it.isNotBlank() && it != "." && it != ".." }
            .joinToString("/")
    }

    private fun loadFromDisk(): List<GeneratedAndroidProject> = runCatching {
        if (!projectsFile.exists()) return emptyList()
        val raw = projectsFile.readText()
        if (raw.isBlank()) return emptyList()
        json.decodeFromString<List<GeneratedAndroidProject>>(raw)
    }.getOrDefault(emptyList())

    private fun persistToDisk(list: List<GeneratedAndroidProject>) {
        runCatching {
            projectsFile.writeText(json.encodeToString(list))
        }.onFailure { err ->
            Log.w(TAG, "Unable to persist generated projects", err)
        }
    }

    companion object {
        private const val TAG = "AndroidProjectRepo"
        private const val PROJECTS_FILE_NAME = "myra_coding_projects.json"
        private const val MAX_SAVED_PROJECTS = 15
    }
}
