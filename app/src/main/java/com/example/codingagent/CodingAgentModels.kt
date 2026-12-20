/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.codingagent

import kotlinx.serialization.Serializable

@Serializable
data class GeneratedScreenSpec(
    val name: String,
    val headline: String,
    val subtitle: String,
    val primaryActionLabel: String = "Continue",
    val components: List<String> = emptyList()
)

@Serializable
data class GeneratedAppFile(
    val path: String,
    val language: String,
    val content: String
)

@Serializable
data class GeneratedAndroidProject(
    val id: String,
    val appName: String,
    val packageName: String,
    val prompt: String,
    val architectureSummary: String,
    val screens: List<GeneratedScreenSpec>,
    val dependencies: List<String>,
    val files: List<GeneratedAppFile>,
    val buildReadme: String,
    val createdAtMillis: Long
)
