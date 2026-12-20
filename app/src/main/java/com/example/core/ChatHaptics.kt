package com.example.core

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType

enum class ChatHapticCue {
    MESSAGE_SENT,
    RESPONSE_STARTED,
    RESPONSE_RECEIVED,
    ERROR,
    LIGHT_TAP
}

fun performChatHaptic(
    view: View,
    composeHaptic: HapticFeedback,
    cue: ChatHapticCue,
    enabled: Boolean
) {
    if (!enabled) return
    val constant = when (cue) {
        ChatHapticCue.MESSAGE_SENT -> HapticFeedbackConstants.KEYBOARD_TAP
        ChatHapticCue.RESPONSE_STARTED -> HapticFeedbackConstants.CLOCK_TICK
        ChatHapticCue.RESPONSE_RECEIVED -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
        ChatHapticCue.ERROR -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        ChatHapticCue.LIGHT_TAP -> HapticFeedbackConstants.CONTEXT_CLICK
    }
    val handled = view.performHapticFeedback(constant, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING)
    if (!handled) {
        val fallbackType = when (cue) {
            ChatHapticCue.ERROR -> HapticFeedbackType.LongPress
            else -> HapticFeedbackType.TextHandleMove
        }
        composeHaptic.performHapticFeedback(fallbackType)
    }
}
