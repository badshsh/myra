package com.example.gemini

import android.util.Base64
import android.util.Log
import com.example.domain.model.AppSettings
import com.example.domain.model.ModelCatalog
import com.example.domain.model.VadSensitivityLevel
import com.google.firebase.ai.type.FunctionCallPart
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.InlineData
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.LiveServerContent
import com.google.firebase.ai.type.LiveServerGoAway
import com.google.firebase.ai.type.LiveServerMessage
import com.google.firebase.ai.type.LiveServerToolCall
import com.google.firebase.ai.type.LiveServerToolCallCancellation
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.LiveSessionResumptionUpdate
import com.google.firebase.ai.type.PublicPreviewAPI
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

internal data class LiveConnectProfile(
    val modelName: String,
    val includeRealtimeInputConfig: Boolean,
    val includeTranscription: Boolean,
    val includeTools: Boolean
)

internal fun buildLiveConnectProfiles(requestedModel: String): List<LiveConnectProfile> {
    val resolved = ModelCatalog.resolveBidirectionalLiveModel(requestedModel)
    val candidates = listOf(
        LiveConnectProfile(
            modelName = resolved,
            includeRealtimeInputConfig = true,
            includeTranscription = true,
            includeTools = true
        ),
        LiveConnectProfile(
            modelName = resolved,
            includeRealtimeInputConfig = false,
            includeTranscription = true,
            includeTools = true
        ),
        LiveConnectProfile(
            modelName = ModelCatalog.FALLBACK_LIVE_MODEL,
            includeRealtimeInputConfig = false,
            includeTranscription = true,
            includeTools = true
        ),
        LiveConnectProfile(
            modelName = ModelCatalog.FALLBACK_LIVE_MODEL,
            includeRealtimeInputConfig = false,
            includeTranscription = false,
            includeTools = false
        )
    )
    return candidates.distinct()
}

internal fun isNonRetryableLiveAuthError(error: Throwable): Boolean {
    val msg = generateSequence(error) { it.cause }
        .mapNotNull { it.message }
        .joinToString(" ")
        .lowercase()
    return "app check" in msg ||
        "appcheck" in msg ||
        "401" in msg ||
        "403" in msg ||
        "api_key_invalid" in msg ||
        "api key not valid" in msg ||
        "permission_denied" in msg
}

internal sealed interface MyraLiveEvent {
    data class Content(
        val interrupted: Boolean = false,
        val inputTranscription: String? = null,
        val outputTranscription: String? = null,
        val audioPcmChunks: List<ByteArray> = emptyList(),
        val turnComplete: Boolean = false
    ) : MyraLiveEvent

    data class ToolCall(val functionCalls: List<FunctionCallPart>) : MyraLiveEvent
    data class ToolCallCancellation(val functionIds: List<String>) : MyraLiveEvent
    data class ResumptionUpdate(val resumable: Boolean, val newHandle: String?) : MyraLiveEvent
    data object GoAway : MyraLiveEvent
}

internal interface MyraLiveSessionHandle {
    fun isClosed(): Boolean
    suspend fun sendText(text: String, endOfTurn: Boolean)
    suspend fun sendAudioPcm(bytes: ByteArray)
    suspend fun sendVideoJpeg(bytes: ByteArray)
    suspend fun sendFunctionResponses(responses: List<FunctionResponsePart>)
    fun events(): Flow<MyraLiveEvent>
    suspend fun close()
}

@OptIn(PublicPreviewAPI::class)
internal class FirebaseLiveSessionAdapter(
    private val liveSession: LiveSession
) : MyraLiveSessionHandle {

    override fun isClosed(): Boolean = liveSession.isClosed()

    override suspend fun sendText(text: String, endOfTurn: Boolean) {
        liveSession.send(text, endOfTurn)
    }

    override suspend fun sendAudioPcm(bytes: ByteArray) {
        liveSession.sendAudioRealtime(InlineData(bytes, "audio/pcm"))
    }

    override suspend fun sendVideoJpeg(bytes: ByteArray) {
        liveSession.sendVideoRealtime(InlineData(bytes, "image/jpeg"))
    }

    override suspend fun sendFunctionResponses(responses: List<FunctionResponsePart>) {
        liveSession.sendFunctionResponse(responses)
    }

    override fun events(): Flow<MyraLiveEvent> =
        liveSession.receive().map { msg: LiveServerMessage ->
            when (msg) {
                is LiveServerContent -> MyraLiveEvent.Content(
                    interrupted = msg.interrupted,
                    inputTranscription = msg.inputTranscription?.text,
                    outputTranscription = msg.outputTranscription?.text,
                    audioPcmChunks = msg.content?.parts.orEmpty()
                        .filterIsInstance<InlineDataPart>()
                        .filter { it.mimeType.startsWith("audio/") }
                        .map { stripWavHeaderIfPresent(it.inlineData) }
                        .filter { it.isNotEmpty() },
                    turnComplete = msg.turnComplete
                )
                is LiveServerToolCall -> MyraLiveEvent.ToolCall(msg.functionCalls)
                is LiveServerToolCallCancellation -> MyraLiveEvent.ToolCallCancellation(msg.functionIds)
                is LiveSessionResumptionUpdate -> MyraLiveEvent.ResumptionUpdate(
                    resumable = msg.resumable == true,
                    newHandle = msg.newHandle
                )
                is LiveServerGoAway -> MyraLiveEvent.GoAway
                else -> MyraLiveEvent.Content()
            }
        }

    override suspend fun close() {
        liveSession.close()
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

internal object ByokGeminiLiveClient {
    private const val TAG = "ByokGeminiLiveClient"
    private const val WS_ENDPOINT =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

    private val lenientJson = Json { ignoreUnknownKeys = true }

    internal fun buildSetupJson(
        profile: LiveConnectProfile,
        settings: AppSettings,
        systemInstructionText: String,
        resumeHandle: String?
    ): String {
        val setup = JSONObject().apply {
            val qualifiedModel = if (profile.modelName.startsWith("models/")) {
                profile.modelName
            } else {
                "models/${profile.modelName}"
            }
            put("model", qualifiedModel)
            put("generationConfig", JSONObject().apply {
                put("responseModalities", JSONArray().put("AUDIO"))
                put("speechConfig", JSONObject().apply {
                    put("voiceConfig", JSONObject().apply {
                        put("prebuiltVoiceConfig", JSONObject().apply {
                            put("voiceName", settings.activeVoiceOption.apiVoiceName)
                        })
                    })
                })
            })
            if (systemInstructionText.isNotBlank()) {
                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().put("text", systemInstructionText)))
                })
            }
            if (profile.includeTools) {
                put("tools", JSONArray().put(JSONObject().apply {
                    put("functionDeclarations", VoiceToolRegistry.jsonDeclarations())
                }))
            }
            if (profile.includeTranscription) {
                put("inputAudioTranscription", JSONObject())
                put("outputAudioTranscription", JSONObject())
            }
            if (profile.includeRealtimeInputConfig) {
                val sens = if (settings.vadSensitivity == VadSensitivityLevel.HIGH) {
                    "START_SENSITIVITY_HIGH"
                } else {
                    "START_SENSITIVITY_LOW"
                }
                val endSens = if (settings.vadSensitivity == VadSensitivityLevel.HIGH) {
                    "END_SENSITIVITY_HIGH"
                } else {
                    "END_SENSITIVITY_LOW"
                }
                val handling = if (settings.interruptionEnabled) {
                    "START_OF_ACTIVITY_INTERRUPTS"
                } else {
                    "NO_INTERRUPTION"
                }
                put("realtimeInputConfig", JSONObject().apply {
                    put("automaticActivityDetection", JSONObject().apply {
                        put("startOfSpeechSensitivity", sens)
                        put("endOfSpeechSensitivity", endSens)
                        put("prefixPaddingMs", 30)
                        put("silenceDurationMs", 600)
                    })
                    put("activityHandling", handling)
                    put("turnCoverage", "TURN_INCLUDES_ONLY_ACTIVITY")
                })
            }
            if (!resumeHandle.isNullOrBlank()) {
                put("sessionResumption", JSONObject().put("handle", resumeHandle))
            }
        }
        return JSONObject().put("setup", setup).toString()
    }

    internal fun parseServerMessageJson(rawJson: String): MyraLiveEvent? {
        if (rawJson.isBlank()) return null
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null

        val serverContent = obj.optJSONObject("serverContent")
        if (serverContent != null) {
            val interrupted = serverContent.optBoolean("interrupted", false)
            val turnComplete = serverContent.optBoolean("turnComplete", false)
            val inputTrans = serverContent.optJSONObject("inputTranscription")
                ?.optString("text", "")
                ?.takeIf { it.isNotEmpty() }
            val outputTrans = serverContent.optJSONObject("outputTranscription")
                ?.optString("text", "")
                ?.takeIf { it.isNotEmpty() }

            val audioChunks = mutableListOf<ByteArray>()
            val parts = serverContent.optJSONObject("modelTurn")?.optJSONArray("parts")
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    val inline = part.optJSONObject("inlineData") ?: continue
                    val mime = inline.optString("mimeType", "")
                    val b64 = inline.optString("data", "")
                    if (mime.startsWith("audio/") && b64.isNotBlank()) {
                        val rawBytes = runCatching {
                            Base64.decode(b64, Base64.DEFAULT)
                        }.getOrNull()
                        if (rawBytes != null && rawBytes.isNotEmpty()) {
                            val clean = stripWavHeaderIfPresent(rawBytes)
                            if (clean.isNotEmpty()) {
                                audioChunks += clean
                            }
                        }
                    }
                }
            }

            return MyraLiveEvent.Content(
                interrupted = interrupted,
                inputTranscription = inputTrans,
                outputTranscription = outputTrans,
                audioPcmChunks = audioChunks,
                turnComplete = turnComplete
            )
        }

        val toolCall = obj.optJSONObject("toolCall")
        if (toolCall != null) {
            val callsArr = toolCall.optJSONArray("functionCalls")
            val calls = mutableListOf<FunctionCallPart>()
            if (callsArr != null) {
                for (i in 0 until callsArr.length()) {
                    val item = callsArr.optJSONObject(i) ?: continue
                    val name = item.optString("name", "").trim()
                    if (name.isEmpty()) continue
                    val id = item.optString("id", "").takeIf { it.isNotBlank() }
                    val argsObj = item.optJSONObject("args")
                    val argsMap: Map<String, JsonElement> = if (argsObj != null) {
                        runCatching {
                            lenientJson.parseToJsonElement(argsObj.toString()).jsonObject
                        }.getOrDefault(emptyMap())
                    } else {
                        emptyMap()
                    }
                    calls += FunctionCallPart(name = name, args = argsMap, id = id)
                }
            }
            return MyraLiveEvent.ToolCall(calls)
        }

        val cancellation = obj.optJSONObject("toolCallCancellation")
        if (cancellation != null) {
            val idsArr = cancellation.optJSONArray("ids")
            val ids = buildList {
                if (idsArr != null) {
                    for (i in 0 until idsArr.length()) {
                        idsArr.optString(i, "").takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }
            }
            return MyraLiveEvent.ToolCallCancellation(ids)
        }

        val resumption = obj.optJSONObject("sessionResumptionUpdate")
        if (resumption != null) {
            return MyraLiveEvent.ResumptionUpdate(
                resumable = resumption.optBoolean("resumable", false),
                newHandle = resumption.optString("newHandle", "").takeIf { it.isNotBlank() }
            )
        }

        if (obj.has("goAway")) {
            return MyraLiveEvent.GoAway
        }

        return null
    }

    suspend fun connect(
        okHttpClient: OkHttpClient,
        apiKey: String,
        profile: LiveConnectProfile,
        settings: AppSettings,
        systemInstructionText: String,
        resumeHandle: String?
    ): MyraLiveSessionHandle {
        val setupJson = buildSetupJson(
            profile = profile,
            settings = settings,
            systemInstructionText = systemInstructionText,
            resumeHandle = resumeHandle
        )
        val setupReady = CompletableDeferred<Unit>()
        val closedFlag = AtomicBoolean(false)
        val eventChannel = Channel<MyraLiveEvent>(capacity = Channel.UNLIMITED)

        val request = Request.Builder()
            .url(WS_ENDPOINT)
            .header("x-goog-api-key", apiKey.trim())
            .build()

        lateinit var webSocketRef: WebSocket
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(setupJson)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleFrame(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleFrame(bytes.utf8())
            }

            private fun handleFrame(raw: String) {
                if (!setupReady.isCompleted) {
                    val obj = runCatching { JSONObject(raw) }.getOrNull()
                    if (obj?.has("setupComplete") == true) {
                        setupReady.complete(Unit)
                        return
                    }
                    val err = obj?.optJSONObject("error")?.optString("message", "")
                    if (!err.isNullOrBlank()) {
                        setupReady.completeExceptionally(IllegalStateException(err))
                        return
                    }
                }
                parseServerMessageJson(raw)?.let { ev ->
                    eventChannel.trySend(ev)
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                val closeReason = reason.ifBlank { "Channel was closed by the server." }
                Log.w(TAG, "BYOK Live WebSocket closing ($code): $closeReason")
                if (!setupReady.isCompleted) {
                    setupReady.completeExceptionally(IllegalStateException(closeReason))
                }
                closedFlag.set(true)
                webSocket.close(code, reason)
                if (code == 1000) {
                    eventChannel.close()
                } else {
                    eventChannel.close(IllegalStateException(closeReason))
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                closedFlag.set(true)
                if (!setupReady.isCompleted) {
                    setupReady.completeExceptionally(
                        IllegalStateException(reason.ifBlank { "Channel was closed by the server." })
                    )
                }
                eventChannel.close()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val httpInfo = response?.let { "HTTP ${it.code} ${it.message}".trim() }
                val message = httpInfo?.takeIf { it.isNotBlank() }
                    ?: t.localizedMessage
                    ?: "Channel was closed by the server."
                val wrapped = IllegalStateException(message, t)
                Log.w(TAG, "BYOK Live WebSocket failure: $message")
                closedFlag.set(true)
                if (!setupReady.isCompleted) {
                    setupReady.completeExceptionally(wrapped)
                }
                eventChannel.close(wrapped)
            }
        }

        webSocketRef = okHttpClient.newWebSocket(request, listener)
        try {
            withTimeout(18_000L) {
                setupReady.await()
            }
        } catch (t: Throwable) {
            closedFlag.set(true)
            runCatching { webSocketRef.close(1000, "setup_aborted") }
            eventChannel.close()
            throw t
        }

        return object : MyraLiveSessionHandle {
            override fun isClosed(): Boolean = closedFlag.get()

            override suspend fun sendText(text: String, endOfTurn: Boolean) {
                if (closedFlag.get()) return
                val payload = JSONObject().put(
                    "clientContent",
                    JSONObject().apply {
                        put("turns", JSONArray().put(JSONObject().apply {
                            put("role", "user")
                            put("parts", JSONArray().put(JSONObject().put("text", text)))
                        }))
                        put("turnComplete", endOfTurn)
                    }
                ).toString()
                webSocketRef.send(payload)
            }

            override suspend fun sendAudioPcm(bytes: ByteArray) {
                if (closedFlag.get() || bytes.isEmpty()) return
                val payload = JSONObject().put(
                    "realtimeInput",
                    JSONObject().put(
                        "mediaChunks",
                        JSONArray().put(JSONObject().apply {
                            put("mimeType", "audio/pcm;rate=16000")
                            put("data", Base64.encodeToString(bytes, Base64.NO_WRAP))
                        })
                    )
                ).toString()
                webSocketRef.send(payload)
            }

            override suspend fun sendVideoJpeg(bytes: ByteArray) {
                if (closedFlag.get() || bytes.isEmpty()) return
                val payload = JSONObject().put(
                    "realtimeInput",
                    JSONObject().put(
                        "mediaChunks",
                        JSONArray().put(JSONObject().apply {
                            put("mimeType", "image/jpeg")
                            put("data", Base64.encodeToString(bytes, Base64.NO_WRAP))
                        })
                    )
                ).toString()
                webSocketRef.send(payload)
            }

            override suspend fun sendFunctionResponses(responses: List<FunctionResponsePart>) {
                if (closedFlag.get() || responses.isEmpty()) return
                val arr = JSONArray()
                responses.forEach { part ->
                    val respObj = runCatching {
                        JSONObject((part.response as JsonObject).toString())
                    }.getOrDefault(JSONObject())
                    arr.put(JSONObject().apply {
                        part.id?.let { put("id", it) }
                        put("name", part.name)
                        put("response", respObj)
                    })
                }
                val payload = JSONObject().put(
                    "toolResponse",
                    JSONObject().put("functionResponses", arr)
                ).toString()
                webSocketRef.send(payload)
            }

            override fun events(): Flow<MyraLiveEvent> = eventChannel.receiveAsFlow()

            override suspend fun close() {
                if (closedFlag.compareAndSet(false, true)) {
                    runCatching { webSocketRef.close(1000, "session_closed") }
                    eventChannel.close()
                }
            }
        }
    }
}
