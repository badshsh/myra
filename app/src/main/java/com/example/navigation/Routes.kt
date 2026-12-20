/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.navigation

import kotlinx.serialization.Serializable

@Serializable
data object ChatRoute

@Serializable
data object VoiceRoute

@Serializable
data object HistoryRoute

@Serializable
data object SettingsHubRoute

@Serializable
data object ProfileRoute

@Serializable
data object EditProfileRoute

@Serializable
data class SettingsDetailRoute(val sectionName: String)

@Serializable
data object AboutTolbdRoute

@Serializable
data class LegalPageRoute(val sectionName: String)

@Serializable
data object ImageStudioRoute

@Serializable
data object CodingAgentRoute

@Serializable
data object MuseAgentRoute
