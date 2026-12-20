package com.example.assistant

import android.app.assist.AssistContent
import android.app.assist.AssistStructure
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.util.Log
import com.example.device.ScreenContextAnalyzer
import com.example.navigation.MyraIntentRouter

/**
 * Registers MYRA with Android's Digital Assistant role (Home button long-press / corner swipe).
 */
class MyraVoiceInteractionService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
        Log.i(TAG, "MYRA VoiceInteractionService ready as system assistant")
    }

    companion object {
        private const val TAG = "MyraAssistantSvc"
    }
}

class MyraVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession =
        MyraVoiceInteractionSession(this)
}

class MyraVoiceInteractionSession(
    private val serviceContext: Context
) : VoiceInteractionSession(serviceContext) {

    @Suppress("DEPRECATION")
    override fun onHandleAssist(
        data: Bundle?,
        structure: AssistStructure?,
        content: AssistContent?
    ) {
        super.onHandleAssist(data, structure, content)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            captureAssistSnapshot(structure)
        }
    }

    override fun onHandleAssist(state: AssistState) {
        super.onHandleAssist(state)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            captureAssistSnapshot(state.assistStructure)
        }
    }

    override fun onCreate() {
        super.onCreate()
        runCatching { setUiEnabled(false) }
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        runCatching {
            val launchIntent = MyraIntentRouter.buildAssistLaunchIntent(serviceContext)
            serviceContext.startActivity(launchIntent)
        }.onFailure { err ->
            Log.e(TAG, "Failed launching MYRA from assistant trigger", err)
        }
        Handler(Looper.getMainLooper()).post {
            runCatching { finish() }
        }
    }

    private fun captureAssistSnapshot(structure: AssistStructure?) {
        if (structure == null) return
        runCatching {
            val snapshot = ScreenContextAnalyzer.extractFromAssistStructure(serviceContext, structure)
            ScreenContextAnalyzer.updateAssistSnapshot(snapshot)
        }.onFailure { err ->
            Log.w(TAG, "Assist structure screen snapshot failed: ${err.message}")
        }
    }

    companion object {
        private const val TAG = "MyraAssistSession"
    }
}

/**
 * Minimal RecognitionService companion declared in voice_interaction_service.xml
 * for full compatibility with Android 8-15 Default Assistant role verification.
 */
class MyraRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        listener?.error(android.speech.SpeechRecognizer.ERROR_CLIENT)
    }

    override fun onCancel(listener: Callback?) = Unit

    override fun onStopListening(listener: Callback?) = Unit
}
