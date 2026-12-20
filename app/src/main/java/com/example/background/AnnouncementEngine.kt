/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.background

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import android.util.Log
import com.example.domain.model.ModelCatalog
import com.example.voice.audio.MyraAudioOutputHelper
import com.example.voice.audio.SpeechPlaybackHandle
import com.example.voice.selection.VoiceCatalog
import com.example.voice.selection.VoiceOption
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
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class AnnouncementRequest(
    val id: String = UUID.randomUUID().toString(),
    val eventType: BackgroundEventType?,
    val message: String,
    val language: AnnouncementLanguage,
    val selectedVoice: VoiceOption,
    val voiceModelId: String = ModelCatalog.DEFAULT_LIVE_MODEL,
    val outputVolume: Float = 1.0f,
    val styleGuidance: String? = null,
    val completion: CompletableDeferred<Boolean>? = null
)

internal interface VoiceOutputDriver {
    suspend fun initialize(): Boolean
    fun configure(
        language: AnnouncementLanguage,
        selectedVoice: VoiceOption,
        voiceModelId: String,
        outputVolume: Float,
        styleGuidance: String? = null
    ): String
    suspend fun speakAndAwait(text: String, utteranceId: String, timeoutMs: Long): Boolean
    suspend fun shutdown()
}

internal interface FocusDriver {
    fun requestTransientDuck(): Boolean
    fun abandon()
}

private class AndroidFocusDriver(context: Context) : FocusDriver {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var currentRequest: AudioFocusRequest? = null

    override fun requestTransientDuck(): Boolean {
        val manager = audioManager ?: return false
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(MyraAudioOutputHelper.speechPlaybackAttributes())
            .setAcceptsDelayedFocusGain(false)
            .setWillPauseWhenDucked(false)
            .build()
        currentRequest = req
        return manager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    override fun abandon() {
        val manager = audioManager ?: return
        currentRequest?.let { req ->
            runCatching { manager.abandonAudioFocusRequest(req) }
        }
        currentRequest = null
    }
}

@OptIn(PublicPreviewAPI::class)
private class GeminiVoiceDriver(
    private val appContext: Context
) : VoiceOutputDriver {

    @Volatile
    private var configuredLanguage: AnnouncementLanguage = AnnouncementLanguage.BANGLA

    @Volatile
    private var configuredVoice: VoiceOption = VoiceCatalog.femaleVoices.first()

    @Volatile
    private var configuredModelId: String = ModelCatalog.DEFAULT_LIVE_MODEL

    @Volatile
    private var configuredVolume: Float = 1.0f

    @Volatile
    private var configuredStyleGuidance: String? = null

    @Volatile
    private var activeSession: LiveSession? = null

    @Volatile
    private var activePlaybackHandle: SpeechPlaybackHandle? = null

    override suspend fun initialize(): Boolean {
        return isNetworkAvailable()
    }

    override fun configure(
        language: AnnouncementLanguage,
        selectedVoice: VoiceOption,
        voiceModelId: String,
        outputVolume: Float,
        styleGuidance: String?
    ): String {
        configuredLanguage = language
        configuredVoice = selectedVoice
        configuredModelId = voiceModelId.ifBlank { ModelCatalog.DEFAULT_LIVE_MODEL }
        configuredVolume = outputVolume.coerceIn(0.1f, 1.5f)
        configuredStyleGuidance = styleGuidance?.takeIf { it.isNotBlank() }
        return "${selectedVoice.displayName} (${language.label})"
    }

    private val pcmCacheLock = Any()
    private val pcmCache = object : LinkedHashMap<String, ByteArray>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean = size > 32
    }

    override suspend fun speakAndAwait(text: String, utteranceId: String, timeoutMs: Long): Boolean {
        val language = configuredLanguage
        val voiceOption = configuredVoice
        val modelId = configuredModelId
        val volume = configuredVolume
        val effectiveTtsModel = if (ModelCatalog.isTtsOnlyVoiceModel(modelId)) {
            modelId
        } else {
            ModelCatalog.DEFAULT_FREE_TTS_MODEL
        }
        val cacheKey = "$effectiveTtsModel|${voiceOption.apiVoiceName}|${language.bcp47Tag}|$text"
        val cachedPcm = synchronized(pcmCacheLock) { pcmCache[cacheKey] }

        var session: LiveSession? = null
        var playbackHandle: SpeechPlaybackHandle? = null
        return try {
            playbackHandle = MyraAudioOutputHelper.createSpeechPlayback(
                context = appContext,
                sampleRate = SAMPLE_RATE,
                outputVolume = volume
            )
            activePlaybackHandle = playbackHandle

            if (cachedPcm != null && cachedPcm.isNotEmpty()) {
                playbackHandle.writePcm(cachedPcm)
                playbackHandle.drainAndWait(SAMPLE_RATE)
                return true
            }

            if (!isNetworkAvailable()) {
                Log.w(TAG, "Network unavailable for selected MYRA Voice utterance $utteranceId")
                return false
            }

            var receivedAudio = false
            val synthesizedChunks = mutableListOf<ByteArray>()
            val ttsPrompt = configuredStyleGuidance
                ?.takeIf { it.isNotBlank() }
                ?.let { "$it Say only: $text" }
                ?: text
            val ttsTimeoutMs = minOf((timeoutMs * 45L) / 100L, 7_000L).coerceAtLeast(3_000L)

            val ttsSucceeded = runCatching {
                val ttsModel = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                    modelName = effectiveTtsModel,
                    generationConfig = generationConfig {
                        responseModalities = listOf(ResponseModality.AUDIO)
                        speechConfig = SpeechConfig(
                            voice = Voice(voiceOption.apiVoiceName),
                            languageCode = language.bcp47Tag
                        )
                    }
                )
                val response = withTimeout(ttsTimeoutMs) {
                    ttsModel.generateContent(ttsPrompt)
                }
                response.candidates.firstOrNull()?.content?.parts.orEmpty().forEach { part ->
                    if (part is InlineDataPart && part.mimeType.startsWith("audio/")) {
                        val pcm = stripWavHeaderIfPresent(part.inlineData)
                        if (pcm.isNotEmpty()) {
                            receivedAudio = true
                            synthesizedChunks += pcm
                            playbackHandle.writePcm(pcm)
                        }
                    }
                }
                receivedAudio
            }.getOrElse { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "TTS announcement failed on $effectiveTtsModel: ${error.message}")
                false
            }

            if (!ttsSucceeded) {
                val styleNote = configuredStyleGuidance?.let { " $it" }.orEmpty()
                val candidates = listOf(
                    ModelCatalog.resolveBidirectionalLiveModel(modelId),
                    ModelCatalog.FALLBACK_LIVE_MODEL
                ).distinct()
                for (candidateModel in candidates) {
                    runCatching {
                        val liveModel = Firebase.ai(backend = GenerativeBackend.googleAI()).liveModel(
                            modelName = candidateModel,
                            generationConfig = liveGenerationConfig {
                                responseModality = ResponseModality.AUDIO
                                // Live models reject explicit speechConfig.languageCode
                                speechConfig = SpeechConfig(
                                    voice = Voice(voiceOption.apiVoiceName)
                                )
                            },
                            systemInstruction = content {
                                text(
                                    "You are MYRA Assistant.$styleNote Speak the exact announcement message below clearly and naturally in ${language.label}. " +
                                        "Do not add extra words, greetings, or explanations—just speak the exact phrase once."
                                )
                            }
                        )

                        session = withTimeout(CONNECT_TIMEOUT_MS) { liveModel.connect() }
                        activeSession = session
                        session.send(text, true)

                        withTimeout(timeoutMs) {
                            session.receive().collect { msg ->
                                if (msg is LiveServerContent) {
                                    msg.content?.parts.orEmpty().forEach { part ->
                                        if (part is InlineDataPart && part.mimeType.startsWith("audio/")) {
                                            val bytes = stripWavHeaderIfPresent(part.inlineData)
                                            if (bytes.isNotEmpty()) {
                                                receivedAudio = true
                                                synthesizedChunks += bytes
                                                playbackHandle.writePcm(bytes)
                                            }
                                        }
                                    }
                                    if (msg.turnComplete) {
                                        return@collect
                                    }
                                }
                            }
                        }
                    }.onFailure { err ->
                        if (err is CancellationException) throw err
                        Log.w(TAG, "Live announcement attempt failed on $candidateModel: ${err.message}")
                    }
                    runCatching { session?.close() }
                    session = null
                    activeSession = null
                    if (receivedAudio) break
                }
            }
            if (receivedAudio) {
                val totalSize = synthesizedChunks.sumOf { it.size }
                if (totalSize in 1..(1024 * 1024)) {
                    val combined = ByteArray(totalSize)
                    var offset = 0
                    synthesizedChunks.forEach { chunk ->
                        chunk.copyInto(combined, offset)
                        offset += chunk.size
                    }
                    synchronized(pcmCacheLock) { pcmCache[cacheKey] = combined }
                }
                playbackHandle.drainAndWait(SAMPLE_RATE)
            }
            receivedAudio
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "MYRA selected voice (${voiceOption.displayName}) failed for utterance $utteranceId", e)
            false
        } finally {
            runCatching { session?.close() }
            activeSession = null
            playbackHandle?.release()
            activePlaybackHandle = null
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

    override suspend fun shutdown() {
        runCatching { activeSession?.close() }
        activeSession = null
        activePlaybackHandle?.release()
        activePlaybackHandle = null
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    companion object {
        private const val TAG = "GeminiVoiceDriver"
        private const val SAMPLE_RATE = 24_000
        private const val CONNECT_TIMEOUT_MS = 10_000L
    }
}

@Singleton
class AnnouncementEngine private constructor(
    private val voiceDriver: VoiceOutputDriver,
    private val focusDriver: FocusDriver,
    private val appContext: Context?,
    dispatcher: CoroutineDispatcher,
    private val idleReleaseDelayMs: Long,
    private val utteranceTimeoutMs: Long
) {

    @Inject
    constructor(
        @ApplicationContext context: Context
    ) : this(
        voiceDriver = GeminiVoiceDriver(context.applicationContext),
        focusDriver = AndroidFocusDriver(context.applicationContext),
        appContext = context.applicationContext,
        dispatcher = Dispatchers.IO,
        idleReleaseDelayMs = DEFAULT_IDLE_RELEASE_MS,
        utteranceTimeoutMs = DEFAULT_UTTERANCE_TIMEOUT_MS
    )

    companion object {
        private const val TAG = "AnnouncementEngine"
        private const val DEFAULT_IDLE_RELEASE_MS = 45_000L
        private const val DEFAULT_UTTERANCE_TIMEOUT_MS = 16_000L

        internal fun createForTest(
            voiceDriver: VoiceOutputDriver,
            focusDriver: FocusDriver,
            dispatcher: CoroutineDispatcher = Dispatchers.IO,
            idleReleaseDelayMs: Long = 5_000L,
            utteranceTimeoutMs: Long = 2_000L
        ): AnnouncementEngine = AnnouncementEngine(
            voiceDriver = voiceDriver,
            focusDriver = focusDriver,
            appContext = null,
            dispatcher = dispatcher,
            idleReleaseDelayMs = idleReleaseDelayMs,
            utteranceTimeoutMs = utteranceTimeoutMs
        )
    }

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Uncaught coroutine failure in AnnouncementEngine", throwable)
    }
    private val scope = CoroutineScope(SupervisorJob() + dispatcher + exceptionHandler)
    private val engineMutex = Mutex()
    private val queue = Channel<AnnouncementRequest>(capacity = 32)

    private val _engineState = MutableStateFlow(VoiceEngineState.IDLE)
    val engineState: StateFlow<VoiceEngineState> = _engineState.asStateFlow()

    private val _lastStatusMessage = MutableStateFlow("Selected MYRA Voice Standby · On demand")
    val lastStatusMessage: StateFlow<String> = _lastStatusMessage.asStateFlow()

    @Volatile
    private var isInitialized = false
    private var idleReleaseJob: Job? = null

    init {
        scope.launch {
            for (request in queue) {
                val success = processRequest(request)
                request.completion?.complete(success)
                scheduleIdleRelease()
            }
        }
    }

    fun isSpeakingNow(): Boolean = _engineState.value == VoiceEngineState.SPEAKING

    fun enqueue(
        message: String,
        language: AnnouncementLanguage,
        selectedVoice: VoiceOption,
        voiceModelId: String = ModelCatalog.DEFAULT_LIVE_MODEL,
        outputVolume: Float = 1.0f,
        eventType: BackgroundEventType? = null,
        styleGuidance: String? = null
    ): Boolean {
        val clean = message.trim()
        if (clean.isEmpty()) return false
        val request = AnnouncementRequest(
            eventType = eventType,
            message = clean,
            language = language,
            selectedVoice = selectedVoice,
            voiceModelId = voiceModelId,
            outputVolume = outputVolume,
            styleGuidance = styleGuidance
        )
        return queue.trySend(request).isSuccess
    }

    suspend fun speakAndAwait(
        message: String,
        language: AnnouncementLanguage,
        selectedVoice: VoiceOption,
        voiceModelId: String = ModelCatalog.DEFAULT_LIVE_MODEL,
        outputVolume: Float = 1.0f,
        eventType: BackgroundEventType? = null,
        styleGuidance: String? = null
    ): Boolean {
        val clean = message.trim()
        if (clean.isEmpty()) return false
        val completion = CompletableDeferred<Boolean>()
        val request = AnnouncementRequest(
            eventType = eventType,
            message = clean,
            language = language,
            selectedVoice = selectedVoice,
            voiceModelId = voiceModelId,
            outputVolume = outputVolume,
            styleGuidance = styleGuidance,
            completion = completion
        )
        if (!queue.trySend(request).isSuccess) {
            return false
        }
        return withTimeoutOrNull(utteranceTimeoutMs + 10_000L) { completion.await() } ?: false
    }

    suspend fun recoverEngine(): Boolean = engineMutex.withLock {
        _engineState.value = VoiceEngineState.RECOVERING
        _lastStatusMessage.value = "Reconnecting selected MYRA Voice..."
        isInitialized = false
        voiceDriver.shutdown()
        val ready = voiceDriver.initialize()
        isInitialized = ready
        _engineState.value = if (ready) VoiceEngineState.READY else VoiceEngineState.FAILED
        _lastStatusMessage.value = if (ready) {
            "Selected MYRA Voice ready"
        } else {
            "Selected MYRA Voice unavailable (check network connection)"
        }
        ready
    }

    fun releaseResources() {
        idleReleaseJob?.cancel()
        idleReleaseJob = null
        scope.launch {
            engineMutex.withLock {
                voiceDriver.shutdown()
                focusDriver.abandon()
                isInitialized = false
                _engineState.value = VoiceEngineState.IDLE
                _lastStatusMessage.value = "Selected MYRA Voice standby (idle)"
            }
        }
    }

    private suspend fun processRequest(request: AnnouncementRequest): Boolean = engineMutex.withLock {
        idleReleaseJob?.cancel()
        idleReleaseJob = null

        if (!ensureInitializedLocked()) {
            _engineState.value = VoiceEngineState.FAILED
            _lastStatusMessage.value = "Selected MYRA Voice offline or unavailable"
            return@withLock false
        }

        val voiceProfileDesc = voiceDriver.configure(
            language = request.language,
            selectedVoice = request.selectedVoice,
            voiceModelId = request.voiceModelId,
            outputVolume = request.outputVolume,
            styleGuidance = request.styleGuidance
        )
        _engineState.value = VoiceEngineState.SPEAKING
        _lastStatusMessage.value = "Speaking via $voiceProfileDesc"

        val wakeLock = runCatching {
            val pm = appContext?.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "myra:AnnouncementWakeLock")?.apply {
                setReferenceCounted(false)
                acquire(25_000L)
            }
        }.getOrNull()

        focusDriver.requestTransientDuck()
        return@withLock try {
            var spoken = voiceDriver.speakAndAwait(
                text = request.message,
                utteranceId = request.id,
                timeoutMs = utteranceTimeoutMs
            )
            if (!spoken) {
                Log.w(TAG, "Selected MYRA Voice failed on utterance ${request.id}, attempting reconnect...")
                _engineState.value = VoiceEngineState.RECOVERING
                isInitialized = false
                voiceDriver.shutdown()
                if (voiceDriver.initialize()) {
                    isInitialized = true
                    voiceDriver.configure(
                        language = request.language,
                        selectedVoice = request.selectedVoice,
                        voiceModelId = request.voiceModelId,
                        outputVolume = request.outputVolume,
                        styleGuidance = request.styleGuidance
                    )
                    _engineState.value = VoiceEngineState.SPEAKING
                    spoken = voiceDriver.speakAndAwait(
                        text = request.message,
                        utteranceId = "${request.id}_retry",
                        timeoutMs = utteranceTimeoutMs
                    )
                }
            }

            _engineState.value = if (spoken) VoiceEngineState.READY else VoiceEngineState.FAILED
            _lastStatusMessage.value = if (spoken) {
                "Spoke via $voiceProfileDesc"
            } else {
                "Selected MYRA Voice failed after reconnect attempt"
            }
            spoken
        } finally {
            focusDriver.abandon()
            runCatching {
                if (wakeLock?.isHeld == true) wakeLock.release()
            }
        }
    }

    private suspend fun ensureInitializedLocked(): Boolean {
        if (isInitialized) return true
        _engineState.value = VoiceEngineState.INITIALIZING
        val ok = voiceDriver.initialize()
        isInitialized = ok
        if (ok) {
            _engineState.value = VoiceEngineState.READY
            _lastStatusMessage.value = "Selected MYRA Voice ready"
        }
        return ok
    }

    private fun scheduleIdleRelease() {
        idleReleaseJob?.cancel()
        idleReleaseJob = scope.launch {
            delay(idleReleaseDelayMs)
            engineMutex.withLock {
                if (_engineState.value != VoiceEngineState.SPEAKING && isInitialized) {
                    voiceDriver.shutdown()
                    isInitialized = false
                    _engineState.value = VoiceEngineState.IDLE
                    _lastStatusMessage.value = "Selected MYRA Voice standby · Idle"
                }
            }
        }
    }
}
