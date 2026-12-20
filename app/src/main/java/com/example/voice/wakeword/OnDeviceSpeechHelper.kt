/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.voice.wakeword

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * On-device Bangla & English speech recognition helper wrapping Android [SpeechRecognizer]
 * with offline preference when supported on device.
 */
object OnDeviceSpeechHelper {

    fun isSpeechRecognitionAvailable(context: Context): Boolean =
        runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)

    suspend fun listenSingleUtterance(
        context: Context,
        languageTag: String = "bn-BD",
        preferOffline: Boolean = true,
        timeoutMs: Long = 5_500L
    ): String? = withContext(Dispatchers.Main) {
        if (!isSpeechRecognitionAvailable(context)) return@withContext null
        withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val recognizer = runCatching {
                    SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
                }.getOrNull()
                if (recognizer == null) {
                    if (cont.isActive) cont.resume(null)
                    return@suspendCancellableCoroutine
                }

                fun finish(text: String?) {
                    runCatching { recognizer.destroy() }
                    if (cont.isActive) cont.resume(text?.trim()?.takeIf { it.isNotBlank() })
                }

                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) = Unit
                    override fun onBeginningOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() = Unit
                    override fun onPartialResults(partialResults: Bundle?) = Unit
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                    override fun onError(error: Int) = finish(null)
                    override fun onResults(results: Bundle?) {
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        finish(matches?.firstOrNull())
                    }
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
                    putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                    if (preferOffline) {
                        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    }
                }

                cont.invokeOnCancellation {
                    runCatching { recognizer.cancel() }
                    runCatching { recognizer.destroy() }
                }

                runCatching { recognizer.startListening(intent) }
                    .onFailure { finish(null) }
            }
        }
    }

    fun matchesWakePhraseText(
        transcript: String,
        wakeWords: List<BuiltInWakeWord> = MultiPersonWakeStateSnapshot.builtInWakeWords()
    ): BuiltInWakeWord? {
        val cleanTranscript = normalizeText(transcript)
        if (cleanTranscript.isBlank()) return null

        // Prefer longer / multi-word built-in wake phrases first ("Hey Myra" before "Myra", "ও মায়রা" before "মায়রা")
        val sorted = wakeWords.sortedByDescending { it.phrase.length }
        for (entry in sorted) {
            val cleanPhrase = normalizeText(entry.phrase)
            if (cleanPhrase.isNotBlank() && containsWholePhrase(cleanTranscript, cleanPhrase)) {
                return entry
            }
        }
        // Common phonetic Bangla/English ASR spellings for built-in Myra triggers
        val aliases = listOf("hey myra", "hi myra", "o myra", "ও মায়রা", "হেই মায়রা", "myra", "মায়রা")
        for (alias in aliases) {
            if (containsWholePhrase(cleanTranscript, alias)) {
                return sorted.firstOrNull { normalizeText(it.phrase) == alias }
                    ?: if (alias.contains("hey") || alias.contains("hi") || alias.contains("ও") || alias.contains("হেই")) {
                        sorted.firstOrNull { it.syllableTarget >= 3 }
                    } else {
                        sorted.firstOrNull { it.syllableTarget <= 2 }
                    }
            }
        }
        return null
    }

    private fun containsWholePhrase(normalizedTranscript: String, normalizedPhrase: String): Boolean {
        val pattern = Regex("(^|\\s)${Regex.escape(normalizedPhrase)}(\\s|$)")
        return pattern.containsMatchIn(normalizedTranscript)
    }

    private fun normalizeText(raw: String): String = raw
        .lowercase()
        .replace("য়", "য়")
        .replace(Regex("[,.!?।\\-_'\"`]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}
