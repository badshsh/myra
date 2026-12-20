package com.example.voice.selection

import android.content.Context
import android.util.Log
import com.example.core.toFriendlyMessage
import com.example.domain.model.ModelCatalog
import com.example.voice.audio.MyraAudioOutputHelper
import com.example.voice.audio.SpeechPlaybackHandle
import dagger.hilt.android.qualifiers.ApplicationContext
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.LiveServerContent
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.liveGenerationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

data class VoicePreviewState(
    val activeVoiceId: String? = null,
    val activeMessageId: String? = null,
    val isLoading: Boolean = false,
    val isPlaying: Boolean = false,
    val errorMessage: String? = null
)

@OptIn(PublicPreviewAPI::class)
@Singleton
class VoicePreviewPlayer @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Uncaught coroutine failure in VoicePreviewPlayer", throwable)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
    private val requestCounter = AtomicLong(0L)
    private var previewJob: Job? = null
    private var activeSession: LiveSession? = null
    private var playbackHandle: SpeechPlaybackHandle? = null

    private val _state = MutableStateFlow(VoicePreviewState())
    val state: StateFlow<VoicePreviewState> = _state.asStateFlow()

    fun previewVoice(
        voice: VoiceOption,
        modelId: String,
        language: String,
        outputVolume: Float = 1.0f
    ) {
        if (_state.value.activeVoiceId == voice.id && (_state.value.isLoading || _state.value.isPlaying)) {
            stop()
            return
        }

        stop()
        val token = requestCounter.incrementAndGet()
        _state.value = VoicePreviewState(
            activeVoiceId = voice.id,
            isLoading = true,
            isPlaying = false,
            errorMessage = null
        )

        previewJob = scope.launch {
            var localHandle: SpeechPlaybackHandle? = null
            var localSession: LiveSession? = null
            try {
                val langCode = VoiceCatalog.resolveLanguageCode(language)
                val prompt = when (language.lowercase()) {
                    "bangla" -> "নমস্কার বা আসসালামু আলাইকুম, আমি মাইরা। এক বাক্যে নিজের কণ্ঠস্বরের ছোট পরিচিতি দিন।"
                    "hindi" -> "नमस्ते, मैं मायरा हूँ। केवल एक छोटे वाक्य में अपनी आवाज़ का परिचय दें।"
                    else -> "Say one short 1-sentence greeting as MYRA introducing your ${voice.displayName} voice."
                }

                localHandle = MyraAudioOutputHelper.createSpeechPlayback(
                    context = context,
                    sampleRate = SAMPLE_RATE,
                    outputVolume = outputVolume
                )
                if (requestCounter.get() != token) return@launch
                playbackHandle = localHandle

                if (ModelCatalog.isTtsOnlyVoiceModel(modelId)) {
                    val ttsModel = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                        modelName = modelId,
                        generationConfig = generationConfig {
                            responseModalities = listOf(ResponseModality.AUDIO)
                            speechConfig = SpeechConfig(
                                voice = Voice(voice.apiVoiceName),
                                languageCode = langCode
                            )
                        }
                    )
                    val response = withTimeout(20_000L) {
                        ttsModel.generateContent(prompt)
                    }
                    if (requestCounter.get() != token) return@launch
                    var played = false
                    response.candidates.firstOrNull()?.content?.parts.orEmpty().forEach { part ->
                        if (requestCounter.get() != token) return@launch
                        if (part is InlineDataPart && part.mimeType.startsWith("audio/")) {
                            val pcm = stripWavHeaderIfPresent(part.inlineData)
                            if (pcm.isNotEmpty()) {
                                played = true
                                if (requestCounter.get() == token) {
                                    _state.value = _state.value.copy(isLoading = false, isPlaying = true)
                                }
                                localHandle.writePcm(pcm)
                            }
                        }
                    }
                    if (!played) {
                        throw IllegalStateException("No audio returned by ${ModelCatalog.displayLabelForModel(modelId)}.")
                    }
                    delay(200L)
                } else {
                    val primaryLive = ModelCatalog.resolveBidirectionalLiveModel(modelId)
                    val candidates = listOf(primaryLive, ModelCatalog.FALLBACK_LIVE_MODEL).distinct()
                    var previewCompleted = false
                    var lastErr: Exception? = null
                    for (candidateModel in candidates) {
                        var session: LiveSession? = null
                        try {
                            val liveModel = Firebase.ai(backend = GenerativeBackend.googleAI()).liveModel(
                                modelName = candidateModel,
                                generationConfig = liveGenerationConfig {
                                    responseModality = ResponseModality.AUDIO
                                    // Live models reject explicit languageCode in SpeechConfig
                                    speechConfig = SpeechConfig(
                                        voice = Voice(voice.apiVoiceName)
                                    )
                                },
                                systemInstruction = content {
                                    text("You are MYRA. Speak only one short, warm 1-sentence sample greeting in $language.")
                                }
                            )

                            session = withTimeout(18_000L) { liveModel.connect() }
                            if (requestCounter.get() != token) {
                                runCatching { session.close() }
                                return@launch
                            }
                            localSession = session
                            activeSession = session
                            session.send(prompt, true)

                            withTimeout(20_000L) {
                                session.receive().collect { msg ->
                                    if (requestCounter.get() != token) return@collect
                                    if (msg is LiveServerContent) {
                                        msg.content?.parts.orEmpty().forEach { part ->
                                            if (requestCounter.get() != token) return@collect
                                            if (part is InlineDataPart && part.mimeType.startsWith("audio/")) {
                                                val bytes = stripWavHeaderIfPresent(part.inlineData)
                                                if (bytes.isNotEmpty()) {
                                                    previewCompleted = true
                                                    if (requestCounter.get() == token) {
                                                        _state.value = _state.value.copy(isLoading = false, isPlaying = true)
                                                    }
                                                    localHandle.writePcm(bytes)
                                                }
                                            }
                                        }
                                        if (msg.turnComplete) {
                                            return@collect
                                        }
                                    }
                                }
                            }
                            if (previewCompleted) break
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (err: Exception) {
                            lastErr = err
                            val msg = err.message.orEmpty().lowercase()
                            if ("app check" in msg || "appcheck" in msg || "403" in msg || "401" in msg) {
                                throw err
                            }
                        } finally {
                            runCatching { session?.close() }
                            if (activeSession === session) activeSession = null
                            if (localSession === session) localSession = null
                        }
                    }
                    if (!previewCompleted && lastErr != null) {
                        throw lastErr
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Voice preview failed", e)
                if (requestCounter.get() == token) {
                    _state.value = _state.value.copy(
                        isLoading = false,
                        isPlaying = false,
                        errorMessage = e.toFriendlyMessage("Unable to preview ${voice.displayName} right now.")
                    )
                }
            } finally {
                runCatching { localSession?.close() }
                localHandle?.release()
                if (requestCounter.get() == token) {
                    if (activeSession === localSession) activeSession = null
                    if (playbackHandle === localHandle) playbackHandle = null
                    if (_state.value.errorMessage == null) {
                        _state.value = VoicePreviewState()
                    }
                }
            }
        }
    }

    private fun stripWavHeaderIfPresent(bytes: ByteArray): ByteArray {
        return if (
            bytes.size > 44 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()
        ) {
            bytes.copyOfRange(44, bytes.size)
        } else {
            bytes
        }
    }

    fun speakMessage(
        messageId: String,
        text: String,
        voiceName: String,
        language: String,
        outputVolume: Float = 1.0f,
        emotionDeliveryHint: String = ""
    ) {
        if (_state.value.activeMessageId == messageId && (_state.value.isLoading || _state.value.isPlaying)) {
            stop()
            return
        }
        val cleanText = text
            .replace(Regex("```[\\s\\S]*?```"), "Code block.")
            .replace(Regex("[*_`#>]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(1800)
        if (cleanText.isBlank()) return

        stop()
        val token = requestCounter.incrementAndGet()
        _state.value = VoicePreviewState(
            activeMessageId = messageId,
            isLoading = true,
            isPlaying = false,
            errorMessage = null
        )

        previewJob = scope.launch {
            var localHandle: SpeechPlaybackHandle? = null
            try {
                val resolvedVoice = VoiceCatalog.resolveVoice(voiceName).apiVoiceName
                val langCode = VoiceCatalog.resolveLanguageCode(language)
                localHandle = MyraAudioOutputHelper.createSpeechPlayback(
                    context = context,
                    sampleRate = SAMPLE_RATE,
                    outputVolume = outputVolume
                )
                if (requestCounter.get() != token) return@launch
                playbackHandle = localHandle

                val ttsModel = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                    modelName = ModelCatalog.DEFAULT_FREE_TTS_MODEL,
                    generationConfig = generationConfig {
                        responseModalities = listOf(ResponseModality.AUDIO)
                        speechConfig = SpeechConfig(
                            voice = Voice(resolvedVoice),
                            languageCode = langCode
                        )
                    }
                )
                val deliveryInstruction = if (emotionDeliveryHint.isNotBlank()) {
                    "Read aloud naturally $emotionDeliveryHint, like a real human speaking, without adding extra words:"
                } else {
                    "Read aloud clearly and naturally like a real human, without adding extra words:"
                }
                val response = withTimeout(25_000L) {
                    ttsModel.generateContent("$deliveryInstruction\n$cleanText")
                }
                if (requestCounter.get() != token) return@launch
                var played = false
                response.candidates.firstOrNull()?.content?.parts.orEmpty().forEach { part ->
                    if (requestCounter.get() != token) return@launch
                    if (part is InlineDataPart && part.mimeType.startsWith("audio/")) {
                        val pcm = stripWavHeaderIfPresent(part.inlineData)
                        if (pcm.isNotEmpty()) {
                            played = true
                            if (requestCounter.get() == token) {
                                _state.value = _state.value.copy(isLoading = false, isPlaying = true)
                            }
                            localHandle.writePcm(pcm)
                        }
                    }
                }
                if (!played) {
                    throw IllegalStateException("No speech audio returned.")
                }
                delay(200L)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Chat message speech failed", e)
                if (requestCounter.get() == token) {
                    _state.value = _state.value.copy(
                        isLoading = false,
                        isPlaying = false,
                        errorMessage = e.toFriendlyMessage("Unable to read message aloud right now.")
                    )
                }
            } finally {
                localHandle?.release()
                if (requestCounter.get() == token) {
                    if (playbackHandle === localHandle) playbackHandle = null
                    if (_state.value.errorMessage == null) {
                        _state.value = VoicePreviewState()
                    }
                }
            }
        }
    }

    fun clearError() {
        val current = _state.value
        if (current.errorMessage != null && !current.isLoading && !current.isPlaying) {
            _state.value = VoicePreviewState()
        }
    }

    fun stop() {
        requestCounter.incrementAndGet()
        val jobToCancel = previewJob
        previewJob = null
        jobToCancel?.cancel()

        val sessionToClose = activeSession
        activeSession = null
        val handleToRelease = playbackHandle
        playbackHandle = null

        _state.value = VoicePreviewState()
        if (sessionToClose != null || handleToRelease != null) {
            scope.launch {
                runCatching { sessionToClose?.close() }
                handleToRelease?.release()
            }
        }
    }

    private companion object {
        const val TAG = "VoicePreviewPlayer"
        const val SAMPLE_RATE = 24_000
    }
}
