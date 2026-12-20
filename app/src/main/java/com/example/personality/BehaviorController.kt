/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.personality

import com.example.domain.model.AppSettings
import javax.inject.Inject
import javax.inject.Singleton

internal data class ResolvedBehaviorDirective(
    val mode: PersonalityMode,
    val profile: BehaviorProfile,
    val seriousContextOverride: Boolean,
    val emotionSnapshot: EmotionStateSnapshot = EmotionStateSnapshot()
)

@Singleton
class BehaviorController @Inject constructor(
    private val profileRepository: BehaviorProfileRepository
) {
    internal fun resolveForSettings(
        settings: AppSettings,
        userMessage: String = "",
        previousEmotion: MyraEmotion = MyraEmotion.NEUTRAL
    ): ResolvedBehaviorDirective {
        val mode = settings.personalityMode
        val profile = profileRepository.getProfile(mode)
        val seriousContext = isSeriousOrSensitiveContext(userMessage)
        val emotionSnapshot = MyraEmotionEngine.analyzeTransition(
            userMessage = userMessage,
            personalityMode = mode,
            previousEmotion = previousEmotion,
            seriousOverride = seriousContext
        )
        return ResolvedBehaviorDirective(
            mode = mode,
            profile = profile,
            seriousContextOverride = seriousContext,
            emotionSnapshot = emotionSnapshot
        )
    }

    fun isSeriousOrSensitiveContext(text: String): Boolean {
        val normalized = text.trim().lowercase()
        if (normalized.isEmpty()) return false
        return SERIOUS_CONTEXT_PATTERNS.any { pattern -> pattern.containsMatchIn(normalized) }
    }

    companion object {
        private val SERIOUS_CONTEXT_PATTERNS = listOf(
            Regex("\\b(emergency|ambulance|hospital|chest pain|can't breathe|cannot breathe|suicide|self[- ]harm|kill myself|hurt myself|overdose|bleeding|accident|stroke|heart attack)\\b"),
            Regex("\\b(passed away|funeral|grief|bereavement|died|death of|mourning)\\b"),
            Regex("\\b(panic attack|severe anxiety|depressed|crisis|abuse|threatened|stalking|assault)\\b"),
            Regex("\\b(hacked|ransomware|fraud|stolen card|unauthorized transaction|password leak|security breach)\\b")
        )
    }
}
