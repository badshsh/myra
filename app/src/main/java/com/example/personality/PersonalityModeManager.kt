/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.personality

import com.example.data.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

data class PersonalityActivationResult(
    val success: Boolean,
    val activeMode: PersonalityMode,
    val message: String
)

@Singleton
class PersonalityModeManager @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val profileRepository: BehaviorProfileRepository
) {
    val activeModeFlow: Flow<PersonalityMode> = settingsRepository.settingsFlow
        .map { it.personalityMode }
        .distinctUntilChanged()

    internal val activeProfileFlow: Flow<BehaviorProfile> = activeModeFlow
        .map { mode -> profileRepository.getProfile(mode) }

    suspend fun getActiveMode(): PersonalityMode =
        settingsRepository.settingsFlow.first().personalityMode

    internal suspend fun getActiveProfile(): BehaviorProfile =
        profileRepository.getProfile(getActiveMode())

    /**
     * Activates and locks [mode] across Text Chat, Live Voice, and all model providers.
     * Enforces Persistent Personality Lock: only explicit user actions change the locked mode.
     */
    suspend fun activateMode(
        mode: PersonalityMode,
        explicitUserAction: Boolean = true
    ): PersonalityActivationResult {
        if (!explicitUserAction) {
            val current = getActiveMode()
            return PersonalityActivationResult(
                success = false,
                activeMode = current,
                message = "Personality Lock prevented automatic mode change; remaining in ${current.displayName}."
            )
        }
        settingsRepository.setPersonalityMode(mode)
        return PersonalityActivationResult(
            success = true,
            activeMode = mode,
            message = "MYRA switched to ${mode.displayName} and locked it across Text Chat and Live Voice."
        )
    }

    suspend fun activateFromCommand(rawModeName: String): PersonalityActivationResult {
        val resolved = PersonalityMode.fromInput(rawModeName)
        if (resolved == null) {
            val current = getActiveMode()
            val supported = PersonalityMode.entries.joinToString(", ") { it.displayName }
            return PersonalityActivationResult(
                success = false,
                activeMode = current,
                message = "Could not match '$rawModeName' to a personality mode. Current locked mode is ${current.displayName}. Available modes: $supported."
            )
        }
        return activateMode(resolved, explicitUserAction = true)
    }
}
