package com.example.gemini

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.example.data.repository.SettingsRepository
import com.example.domain.model.ApiRoutingMode
import com.example.domain.model.AppSettings
import com.example.domain.model.ChatMessage
import com.example.domain.model.MessageRole
import com.example.domain.model.ModelCatalog
import com.example.domain.model.UserProfile
import com.example.personality.BehaviorController
import com.example.personality.BehaviorProfileRepository
import com.example.personality.MyraEmotion
import com.example.personality.ResponseStyleProcessor
import com.example.voice.commands.VoiceToolExecutionReport
import com.example.web.LiveQueryKind
import com.example.web.WebSearchAndNewsRepository
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.FunctionCallPart
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

class GeminiTextService(
    private val settingsRepository: SettingsRepository,
    private val okHttpClient: OkHttpClient,
    private val responseStyleProcessor: ResponseStyleProcessor = ResponseStyleProcessor(
        BehaviorController(BehaviorProfileRepository())
    ),
    private val webSearchAndNewsRepository: WebSearchAndNewsRepository = WebSearchAndNewsRepository(okHttpClient)
) {
    internal fun buildSystemDirectiveText(
        settings: AppSettings,
        memoryContext: String = "",
        toolsEnabled: Boolean = false,
        userPrompt: String = "",
        userProfile: UserProfile? = null,
        previousEmotion: MyraEmotion = MyraEmotion.NEUTRAL
    ): String = responseStyleProcessor.buildTextChatSystemInstruction(
        settings = settings,
        userPrompt = userPrompt,
        memoryContext = memoryContext,
        toolsEnabled = toolsEnabled,
        userProfile = userProfile,
        previousEmotion = previousEmotion
    )

    private fun buildSystemInstruction(
        settings: AppSettings,
        memoryContext: String = "",
        toolsEnabled: Boolean = false,
        userPrompt: String = "",
        userProfile: UserProfile? = null,
        previousEmotion: MyraEmotion = MyraEmotion.NEUTRAL
    ): Content = content {
        text(
            buildSystemDirectiveText(
                settings = settings,
                memoryContext = memoryContext,
                toolsEnabled = toolsEnabled,
                userPrompt = userPrompt,
                userProfile = userProfile,
                previousEmotion = previousEmotion
            )
        )
    }

    internal fun preferredThinkingLevelForModel(modelId: String): ThinkingLevel? {
        val clean = modelId.trim().lowercase()
        return when {
            clean == "gemini-3.5-flash-lite" || clean.startsWith("gemini-3.5") -> ThinkingLevel.MINIMAL
            clean == "gemini-4-hydrogen" ||
                clean == "gemini-3.8-flash" ||
                clean == "gemini-4-argon" ||
                clean.startsWith("gemini-4") ||
                clean.startsWith("gemini-3.8") -> ThinkingLevel.LOW
            else -> null
        }
    }

    private fun createFirebaseModel(
        modelId: String,
        settings: AppSettings,
        tools: List<Tool>,
        systemInstruction: Content
    ): GenerativeModel {
        val level = preferredThinkingLevelForModel(modelId)
        val effectiveTokens = settings.maxOutputTokens.coerceIn(256, 8192)
        return Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelId,
            generationConfig = generationConfig {
                temperature = settings.temperature
                maxOutputTokens = effectiveTokens
                if (level != null) {
                    thinkingConfig = thinkingConfig {
                        thinkingLevel = level
                    }
                }
            },
            tools = tools,
            systemInstruction = systemInstruction
        )
    }

    fun streamReply(
        history: List<ChatMessage>,
        prompt: String,
        attachedImage: Bitmap?,
        settings: AppSettings,
        memoryContext: String = "",
        userProfile: UserProfile? = null,
        previousEmotion: MyraEmotion = MyraEmotion.NEUTRAL,
        onToolCall: (suspend (FunctionCallPart) -> VoiceToolExecutionReport)? = null,
        onToolCallsBatch: (suspend (List<FunctionCallPart>) -> List<VoiceToolExecutionReport>)? = null
    ): Flow<String> = flow {
        val customKey = if (settings.textRoutingMode == ApiRoutingMode.CUSTOM_USER_KEY) {
            settingsRepository.getDecryptedTextApiKey()
        } else {
            ""
        }

        val hasToolExecutor = onToolCall != null || onToolCallsBatch != null
        if (settings.textRoutingMode == ApiRoutingMode.CUSTOM_USER_KEY && customKey.isNotBlank()) {
            val isOpenRouter = isOpenRouterModelOrKey(settings.activeTextModel, customKey)
            val effectivePrompt = if (!hasToolExecutor) {
                enrichPromptWithLiveWebOrNewsIfNeeded(prompt, settings)
            } else {
                prompt
            }
            if (isOpenRouter) {
                streamViaOpenRouter(
                    apiKey = customKey,
                    history = history,
                    prompt = effectivePrompt,
                    attachedImage = attachedImage,
                    settings = settings,
                    memoryContext = memoryContext,
                    userProfile = userProfile,
                    previousEmotion = previousEmotion,
                    onToolCall = onToolCall,
                    onToolCallsBatch = onToolCallsBatch
                ).collect { emit(it) }
            } else {
                streamViaCustomKey(
                    apiKey = customKey,
                    history = history,
                    prompt = effectivePrompt,
                    attachedImage = attachedImage,
                    settings = settings,
                    memoryContext = memoryContext,
                    userProfile = userProfile,
                    previousEmotion = previousEmotion,
                    onToolCall = onToolCall,
                    onToolCallsBatch = onToolCallsBatch
                ).collect { emit(it) }
            }
            return@flow
        }

        val useTools = hasToolExecutor
        val requestedModel = if (settings.useCustomTextModel && settings.customTextModelId.isNotBlank()) {
            settings.customTextModelId.trim()
        } else {
            ModelCatalog.normalizeTextModelId(settings.textModelId)
        }

        val sdkHistory = history
            .filter { it.content.isNotBlank() }
            .takeLast(20)
            .map { msg ->
                val role = if (msg.resolvedRole() == MessageRole.USER) "user" else "model"
                content(role) { text(msg.content) }
            }

        val outgoing = content("user") {
            if (attachedImage != null) {
                image(attachedImage)
            }
            if (prompt.isNotBlank()) {
                text(prompt)
            } else if (attachedImage != null) {
                text("Analyze this image and describe what you see.")
            }
        }

        val systemInstruction = buildSystemInstruction(
            settings = settings,
            memoryContext = memoryContext,
            toolsEnabled = useTools,
            userPrompt = prompt,
            userProfile = userProfile,
            previousEmotion = previousEmotion
        )
        val primaryTools = listOf(if (useTools) VoiceToolRegistry.voiceTool else Tool.googleSearch())

        var emittedAnyChunk = false

        suspend fun executeAttempt(
            modelId: String,
            tools: List<Tool>,
            timeoutMs: Long,
            emitChunk: suspend (String) -> Unit
        ) {
            val model = createFirebaseModel(
                modelId = modelId,
                settings = settings,
                tools = tools,
                systemInstruction = systemInstruction
            )
            val chat = model.startChat(history = sdkHistory)
            withTimeout(timeoutMs) {
                var nextTurnContent: Content = outgoing
                var round = 0
                while (round < MAX_TOOL_ROUNDS) {
                    round++
                    val pendingCalls = mutableListOf<FunctionCallPart>()
                    if (settings.streamingEnabled) {
                        chat.sendMessageStream(nextTurnContent).collect { chunk ->
                            val chunkText = chunk.text.orEmpty()
                            if (chunkText.isNotEmpty()) {
                                emittedAnyChunk = true
                                emitChunk(chunkText)
                            }
                            if (chunk.functionCalls.isNotEmpty()) {
                                pendingCalls += chunk.functionCalls
                            }
                        }
                    } else {
                        val response = chat.sendMessage(nextTurnContent)
                        val fullText = response.text.orEmpty()
                        if (fullText.isNotEmpty()) {
                            emittedAnyChunk = true
                            emitChunk(fullText)
                        }
                        if (response.functionCalls.isNotEmpty()) {
                            pendingCalls += response.functionCalls
                        }
                    }

                    if (pendingCalls.isEmpty() || !useTools) {
                        break
                    }

                    val toolHandler = onToolCall
                    val reports = if (onToolCallsBatch != null) {
                        onToolCallsBatch(pendingCalls)
                    } else if (toolHandler != null) {
                        pendingCalls.map { call -> toolHandler(call) }
                    } else {
                        emptyList()
                    }
                    val responseParts = reports.map { it.responsePart }
                    if (responseParts.isEmpty()) {
                        break
                    }
                    // Firebase AI Logic SDK only accepts "user" or "model" roles;
                    // function response parts must be sent with role "user".
                    nextTurnContent = content("user") {
                        responseParts.forEach { part(it) }
                    }
                }
            }
        }

        try {
            executeAttempt(
                modelId = requestedModel,
                tools = primaryTools,
                timeoutMs = PRIMARY_TIMEOUT_MS,
                emitChunk = { emit(it) }
            )
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            if (emittedAnyChunk) throw e
            val fallbackModel = ModelCatalog.FALLBACK_TEXT_MODEL
            Log.w(TAG, "Primary model $requestedModel timed out; falling back to $fallbackModel", e)
            executeAttempt(
                modelId = fallbackModel,
                tools = primaryTools,
                timeoutMs = FALLBACK_TIMEOUT_MS,
                emitChunk = { emit(it) }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (emittedAnyChunk || !shouldAttemptModelFailover(e, requestedModel)) {
                throw e
            }
            val fallbackModel = if (requestedModel != ModelCatalog.FALLBACK_TEXT_MODEL) {
                ModelCatalog.FALLBACK_TEXT_MODEL
            } else {
                requestedModel
            }
            val fallbackTools = if (isToolUnsupportedError(e)) emptyList() else primaryTools
            Log.w(TAG, "Model $requestedModel failed before first token (${e.message}); retrying with $fallbackModel", e)
            executeAttempt(
                modelId = fallbackModel,
                tools = fallbackTools,
                timeoutMs = FALLBACK_TIMEOUT_MS,
                emitChunk = { emit(it) }
            )
        }
    }.flowOn(Dispatchers.IO)

    private fun shouldAttemptModelFailover(e: Exception, modelId: String): Boolean {
        val message = e.message.orEmpty().lowercase()
        if ("app check" in message || "appcheck" in message) return false
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (isToolUnsupportedError(e)) return true
        val hasBillingOrTierIssue = "billing" in message ||
            "blaze" in message ||
            "not found" in message ||
            "unsupported" in message ||
            "not supported" in message ||
            modelId.equals("gemini-4-argon", ignoreCase = true)
        if (hasBillingOrTierIssue) return true
        if (e is ServerException) {
            if (NON_TRANSIENT_HTTP_REGEX.containsMatchIn(message)) return false
            return TRANSIENT_HTTP_REGEX.containsMatchIn(message) ||
                TRANSIENT_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return TRANSIENT_HTTP_REGEX.containsMatchIn(message) ||
            TRANSIENT_ERROR_PHRASES.any { phrase -> phrase in message }
    }

    private fun isToolUnsupportedError(e: Exception): Boolean {
        val msg = e.message.orEmpty().lowercase()
        return "function calling" in msg ||
            "tool_use" in msg ||
            "tools are not supported" in msg ||
            ("tool" in msg && "400" in msg)
    }

    internal fun buildOpenRouterRequestBody(
        history: List<ChatMessage>,
        prompt: String,
        attachedImage: Bitmap?,
        settings: AppSettings,
        memoryContext: String,
        includeTools: Boolean = false,
        userProfile: UserProfile? = null,
        previousEmotion: MyraEmotion = MyraEmotion.NEUTRAL
    ): JSONObject {
        val messages = buildOpenRouterInitialMessages(
            history = history,
            prompt = prompt,
            attachedImage = attachedImage,
            settings = settings,
            memoryContext = memoryContext,
            toolsEnabled = includeTools,
            userProfile = userProfile,
            previousEmotion = previousEmotion
        )
        return JSONObject().apply {
            put("model", settings.activeTextModel)
            put("messages", messages)
            put("temperature", settings.temperature.toDouble())
            put("max_tokens", settings.maxOutputTokens)
            put("stream", true)
            if (includeTools) {
                put("tools", VoiceToolRegistry.openAiToolsJsonArray())
            }
        }
    }

    private fun buildOpenRouterInitialMessages(
        history: List<ChatMessage>,
        prompt: String,
        attachedImage: Bitmap?,
        settings: AppSettings,
        memoryContext: String,
        toolsEnabled: Boolean,
        userProfile: UserProfile? = null,
        previousEmotion: MyraEmotion = MyraEmotion.NEUTRAL
    ): JSONArray {
        val messages = JSONArray()
        messages.put(
            JSONObject().apply {
                put("role", "system")
                put(
                    "content",
                    buildSystemDirectiveText(
                        settings = settings,
                        memoryContext = memoryContext,
                        toolsEnabled = toolsEnabled,
                        userPrompt = prompt,
                        userProfile = userProfile,
                        previousEmotion = previousEmotion
                    )
                )
            }
        )
        history.filter { it.content.isNotBlank() }.takeLast(20).forEach { msg ->
            messages.put(
                JSONObject().apply {
                    put("role", if (msg.resolvedRole() == MessageRole.USER) "user" else "assistant")
                    put("content", msg.content)
                }
            )
        }
        val effectivePrompt = prompt.ifBlank { "Analyze this image." }
        if (attachedImage != null) {
            val stream = ByteArrayOutputStream()
            attachedImage.compress(Bitmap.CompressFormat.JPEG, 85, stream)
            val b64 = Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
            val contentParts = JSONArray().apply {
                put(JSONObject().apply {
                    put("type", "text")
                    put("text", effectivePrompt)
                })
                put(JSONObject().apply {
                    put("type", "image_url")
                    put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                })
            }
            messages.put(JSONObject().apply {
                put("role", "user")
                put("content", contentParts)
            })
        } else {
            messages.put(JSONObject().apply {
                put("role", "user")
                put("content", effectivePrompt)
            })
        }
        return messages
    }

    internal fun extractOpenRouterChunkText(jsonLine: String): String {
        val obj = JSONObject(jsonLine)
        val errObj = obj.optJSONObject("error")
        if (errObj != null) {
            val errMsg = if (!errObj.isNull("message")) errObj.optString("message", "") else ""
            if (errMsg.isNotBlank()) throw IllegalStateException("OpenRouter error: $errMsg")
        }
        val choices = obj.optJSONArray("choices") ?: return ""
        if (choices.length() == 0) return ""
        val first = choices.optJSONObject(0) ?: return ""
        val delta = first.optJSONObject("delta") ?: first.optJSONObject("message") ?: return ""
        return if (!delta.isNull("content")) delta.optString("content", "") else ""
    }

    private class OpenAiPendingToolCall(
        var id: String = "",
        var name: String = "",
        val argsBuilder: StringBuilder = StringBuilder()
    )

    private fun streamViaOpenRouter(
        apiKey: String,
        history: List<ChatMessage>,
        prompt: String,
        attachedImage: Bitmap?,
        settings: AppSettings,
        memoryContext: String,
        userProfile: UserProfile? = null,
        previousEmotion: MyraEmotion = MyraEmotion.NEUTRAL,
        onToolCall: (suspend (FunctionCallPart) -> VoiceToolExecutionReport)? = null,
        onToolCallsBatch: (suspend (List<FunctionCallPart>) -> List<VoiceToolExecutionReport>)? = null
    ): Flow<String> = flow {
        var useTools = onToolCall != null || onToolCallsBatch != null
        val messages = buildOpenRouterInitialMessages(
            history = history,
            prompt = prompt,
            attachedImage = attachedImage,
            settings = settings,
            memoryContext = memoryContext,
            toolsEnabled = useTools,
            userProfile = userProfile,
            previousEmotion = previousEmotion
        )

        var emittedAnyText = false
        var round = 0
        while (round < MAX_TOOL_ROUNDS) {
            round++
            val bodyJson = JSONObject().apply {
                put("model", settings.activeTextModel)
                put("messages", messages)
                put("temperature", settings.temperature.toDouble())
                put("max_tokens", settings.maxOutputTokens)
                put("stream", true)
                if (useTools) {
                    put("tools", VoiceToolRegistry.openAiToolsJsonArray())
                }
            }
            val request = Request.Builder()
                .url("https://openrouter.ai/api/v1/chat/completions")
                .header("Authorization", "Bearer $apiKey")
                .header("X-Title", "MYRA Assistant")
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .build()

            val roundToolCalls = linkedMapOf<Int, OpenAiPendingToolCall>()
            val roundAssistantText = StringBuilder()
            var shouldRetryWithoutTools = false

            withTimeout(60_000L) {
                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val errorText = response.body?.string().orEmpty()
                        if (useTools && !emittedAnyText && (response.code == 400 || response.code == 404 || response.code == 422)) {
                            Log.w(TAG, "OpenRouter model rejected tools (HTTP ${response.code}); retrying without tools")
                            shouldRetryWithoutTools = true
                            return@use
                        }
                        throw IllegalStateException("OpenRouter API HTTP ${response.code}: ${errorText.take(240)}")
                    }
                    val source = response.body?.source()
                        ?: throw IllegalStateException("Empty response stream")
                    while (!source.exhausted()) {
                        val line = source.readUtf8Line() ?: break
                        if (line.startsWith("data:")) {
                            val jsonStr = line.removePrefix("data:").trim()
                            if (jsonStr.isNotEmpty() && jsonStr != "[DONE]") {
                                val obj = JSONObject(jsonStr)
                                val errObj = obj.optJSONObject("error")
                                if (errObj != null) {
                                    val errMsg = if (!errObj.isNull("message")) errObj.optString("message", "") else ""
                                    if (errMsg.isNotBlank()) throw IllegalStateException("OpenRouter error: $errMsg")
                                }
                                val first = obj.optJSONArray("choices")?.optJSONObject(0) ?: continue
                                val delta = first.optJSONObject("delta") ?: first.optJSONObject("message") ?: continue
                                val chunkText = if (!delta.isNull("content")) delta.optString("content", "") else ""
                                if (chunkText.isNotEmpty()) {
                                    emittedAnyText = true
                                    roundAssistantText.append(chunkText)
                                    emit(chunkText)
                                }
                                val tcArray = delta.optJSONArray("tool_calls")
                                if (tcArray != null) {
                                    for (i in 0 until tcArray.length()) {
                                        val tc = tcArray.optJSONObject(i) ?: continue
                                        val idx = tc.optInt("index", i)
                                        val pending = roundToolCalls.getOrPut(idx) { OpenAiPendingToolCall() }
                                        val tcId = tc.optString("id", "")
                                        if (tcId.isNotBlank()) pending.id = tcId
                                        val fnObj = tc.optJSONObject("function")
                                        if (fnObj != null) {
                                            val fnName = fnObj.optString("name", "")
                                            if (fnName.isNotBlank()) pending.name += fnName
                                            val fnArgs = if (!fnObj.isNull("arguments")) fnObj.optString("arguments", "") else ""
                                            if (fnArgs.isNotEmpty()) pending.argsBuilder.append(fnArgs)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (shouldRetryWithoutTools) {
                useTools = false
                round = 0
                val enriched = enrichPromptWithLiveWebOrNewsIfNeeded(prompt, settings)
                val fallbackMessages = buildOpenRouterInitialMessages(
                    history = history,
                    prompt = enriched,
                    attachedImage = attachedImage,
                    settings = settings,
                    memoryContext = memoryContext,
                    toolsEnabled = false,
                    userProfile = userProfile
                )
                while (messages.length() > 0) messages.remove(messages.length() - 1)
                for (i in 0 until fallbackMessages.length()) {
                    messages.put(fallbackMessages.get(i))
                }
                continue
            }

            if (roundToolCalls.isEmpty() || (onToolCall == null && onToolCallsBatch == null)) {
                break
            }

            val assistantToolCallsJson = JSONArray()
            val orderedCalls = roundToolCalls.entries.sortedBy { it.key }.map { it.value }
            orderedCalls.forEachIndexed { idx, tc ->
                val resolvedId = tc.id.ifBlank { "call_${round}_$idx" }
                tc.id = resolvedId
                assistantToolCallsJson.put(
                    JSONObject().apply {
                        put("id", resolvedId)
                        put("type", "function")
                        put("function", JSONObject().apply {
                            put("name", tc.name)
                            put("arguments", tc.argsBuilder.toString().ifBlank { "{}" })
                        })
                    }
                )
            }
            messages.put(
                JSONObject().apply {
                    put("role", "assistant")
                    put("content", if (roundAssistantText.isNotEmpty()) roundAssistantText.toString() else JSONObject.NULL)
                    put("tool_calls", assistantToolCallsJson)
                }
            )

            val batchCalls = orderedCalls.map { tc ->
                FunctionCallPart(
                    name = tc.name.trim(),
                    args = parseJsonArgsMap(tc.argsBuilder.toString()),
                    id = tc.id
                )
            }
            val toolHandler = onToolCall
            val reports = if (onToolCallsBatch != null) {
                onToolCallsBatch(batchCalls)
            } else if (toolHandler != null) {
                batchCalls.map { toolHandler(it) }
            } else {
                emptyList()
            }
            batchCalls.zip(reports).forEach { (call, report) ->
                val responseJsonString = runCatching {
                    (report.responsePart.response as JsonObject).toString()
                }.getOrDefault(JSONObject().put("message", report.summaryNote).toString())

                messages.put(
                    JSONObject().apply {
                        put("role", "tool")
                        put("tool_call_id", call.id.orEmpty())
                        put("content", responseJsonString)
                    }
                )
            }
        }
    }

    private fun streamViaCustomKey(
        apiKey: String,
        history: List<ChatMessage>,
        prompt: String,
        attachedImage: Bitmap?,
        settings: AppSettings,
        memoryContext: String,
        userProfile: UserProfile? = null,
        previousEmotion: MyraEmotion = MyraEmotion.NEUTRAL,
        onToolCall: (suspend (FunctionCallPart) -> VoiceToolExecutionReport)? = null,
        onToolCallsBatch: (suspend (List<FunctionCallPart>) -> List<VoiceToolExecutionReport>)? = null
    ): Flow<String> = flow {
        val modelId = if (settings.useCustomTextModel && settings.customTextModelId.isNotBlank()) {
            settings.customTextModelId.trim()
        } else {
            ModelCatalog.normalizeTextModelId(settings.textModelId)
        }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$modelId:streamGenerateContent?alt=sse"
        var useTools = onToolCall != null || onToolCallsBatch != null

        val contentsArray = JSONArray()
        history.filter { it.content.isNotBlank() }.takeLast(20).forEach { msg ->
            contentsArray.put(
                JSONObject().apply {
                    put("role", if (msg.resolvedRole() == MessageRole.USER) "user" else "model")
                    put("parts", JSONArray().put(JSONObject().put("text", msg.content)))
                }
            )
        }

        val userParts = JSONArray()
        if (attachedImage != null) {
            val stream = ByteArrayOutputStream()
            attachedImage.compress(Bitmap.CompressFormat.JPEG, 85, stream)
            val b64 = Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
            userParts.put(
                JSONObject().put(
                    "inlineData",
                    JSONObject().apply {
                        put("mimeType", "image/jpeg")
                        put("data", b64)
                    }
                )
            )
        }
        val effectivePrompt = prompt.ifBlank { "Analyze this image." }
        userParts.put(JSONObject().put("text", effectivePrompt))
        contentsArray.put(
            JSONObject().apply {
                put("role", "user")
                put("parts", userParts)
            }
        )

        var emittedAnyText = false
        var round = 0
        while (round < MAX_TOOL_ROUNDS) {
            round++
            val bodyJson = JSONObject().apply {
                put("contents", contentsArray)
                put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(
                            JSONObject().put(
                                "text",
                                buildSystemDirectiveText(
                                    settings = settings,
                                    memoryContext = memoryContext,
                                    toolsEnabled = useTools,
                                    userPrompt = prompt,
                                    userProfile = userProfile,
                                    previousEmotion = previousEmotion
                                )
                            )
                        )
                    )
                )
                put(
                    "generationConfig",
                    JSONObject().apply {
                        put("temperature", settings.temperature.toDouble())
                        put("maxOutputTokens", settings.maxOutputTokens)
                    }
                )
                if (useTools) {
                    put(
                        "tools",
                        JSONArray().put(
                            JSONObject().put("functionDeclarations", VoiceToolRegistry.jsonDeclarations())
                        )
                    )
                }
            }

            val request = Request.Builder()
                .url(url)
                .header("x-goog-api-key", apiKey)
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .build()

            val modelPartsForRound = JSONArray()
            val pendingCalls = mutableListOf<FunctionCallPart>()
            var retryWithoutTools = false

            withTimeout(60_000L) {
                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val errorText = response.body?.string().orEmpty()
                        if (useTools && !emittedAnyText && response.code == 400 &&
                            (errorText.contains("tool", ignoreCase = true) || errorText.contains("function", ignoreCase = true))
                        ) {
                            Log.w(TAG, "Custom Gemini model $modelId rejected tools; retrying without tools")
                            retryWithoutTools = true
                            return@use
                        }
                        throw IllegalStateException("MYRA API HTTP ${response.code}: ${errorText.take(240)}")
                    }
                    val source = response.body?.source()
                        ?: throw IllegalStateException("Empty response stream")
                    while (!source.exhausted()) {
                        val line = source.readUtf8Line() ?: break
                        if (line.startsWith("data:")) {
                            val jsonStr = line.removePrefix("data:").trim()
                            if (jsonStr.isNotEmpty() && jsonStr != "[DONE]") {
                                val obj = JSONObject(jsonStr)
                                obj.optJSONObject("error")?.let { errObj ->
                                    val msg = errObj.optString("message").ifBlank { "Gemini API error" }
                                    throw IllegalStateException("MYRA API error: $msg")
                                }
                                val candidates = obj.optJSONArray("candidates") ?: continue
                                if (candidates.length() > 0) {
                                    val parts = candidates.getJSONObject(0)
                                        .optJSONObject("content")
                                        ?.optJSONArray("parts")
                                    if (parts != null) {
                                        for (i in 0 until parts.length()) {
                                            val partObj = parts.getJSONObject(i)
                                            modelPartsForRound.put(partObj)
                                            val chunkText = if (!partObj.isNull("text")) {
                                                partObj.optString("text", "")
                                            } else {
                                                ""
                                            }
                                            if (chunkText.isNotEmpty()) {
                                                emittedAnyText = true
                                                emit(chunkText)
                                            }
                                            val fcObj = partObj.optJSONObject("functionCall")
                                            if (fcObj != null) {
                                                val fnName = fcObj.optString("name", "").trim()
                                                if (fnName.isNotEmpty()) {
                                                    val argsObj = fcObj.optJSONObject("args")
                                                    val argsMap = parseJsonArgsMap(argsObj?.toString().orEmpty())
                                                    pendingCalls += FunctionCallPart(
                                                        name = fnName,
                                                        args = argsMap,
                                                        id = fcObj.optString("id", "").takeIf { it.isNotBlank() }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (retryWithoutTools) {
                useTools = false
                round = 0
                continue
            }

            if (pendingCalls.isEmpty() || (onToolCall == null && onToolCallsBatch == null)) {
                break
            }

            contentsArray.put(
                JSONObject().apply {
                    put("role", "model")
                    put("parts", modelPartsForRound)
                }
            )

            val functionResponseParts = JSONArray()
            val toolHandler = onToolCall
            val reports = if (onToolCallsBatch != null) {
                onToolCallsBatch(pendingCalls)
            } else if (toolHandler != null) {
                pendingCalls.map { toolHandler(it) }
            } else {
                emptyList()
            }
            pendingCalls.zip(reports).forEach { (call, report) ->
                val respObj = runCatching {
                    JSONObject((report.responsePart.response as JsonObject).toString())
                }.getOrDefault(JSONObject().put("message", report.summaryNote))

                functionResponseParts.put(
                    JSONObject().put(
                        "functionResponse",
                        JSONObject().apply {
                            put("name", call.name)
                            call.id?.let { put("id", it) }
                            put("response", respObj)
                        }
                    )
                )
            }
            contentsArray.put(
                JSONObject().apply {
                    put("role", "user")
                    put("parts", functionResponseParts)
                }
            )
        }
    }

    private fun parseJsonArgsMap(rawJson: String): Map<String, kotlinx.serialization.json.JsonElement> {
        if (rawJson.isBlank()) return emptyMap()
        return runCatching {
            lenientJson.parseToJsonElement(rawJson).jsonObject
        }.getOrDefault(emptyMap())
    }

    private val lenientJson = Json { ignoreUnknownKeys = true }

    suspend fun testFirebaseConnection(modelId: String): Result<String> {
        val safeModel = ModelCatalog.normalizeTextModelId(modelId)
        val level = preferredThinkingLevelForModel(safeModel)
        return try {
            val model = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                modelName = safeModel,
                generationConfig = generationConfig {
                    maxOutputTokens = 128
                    temperature = 0.2f
                    if (level != null) {
                        thinkingConfig = thinkingConfig {
                            thinkingLevel = level
                        }
                    }
                }
            )
            val response = withTimeout(20_000L) {
                model.generateContent("Reply with OK.")
            }
            val reply = response.text?.trim().orEmpty()
            if (reply.isNotEmpty()) {
                Result.success("Connected to ${ModelCatalog.displayLabelForModel(safeModel)} via Cloud AI.")
            } else {
                Result.failure(IllegalStateException("Model returned an empty response."))
            }
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                try {
                    val fallback = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                        modelName = ModelCatalog.FALLBACK_TEXT_MODEL,
                        generationConfig = generationConfig {
                            maxOutputTokens = 128
                            temperature = 0.2f
                            thinkingConfig = thinkingConfig {
                                thinkingLevel = ThinkingLevel.MINIMAL
                            }
                        }
                    )
                    val fbReply = withTimeout(15_000L) { fallback.generateContent("Reply with OK.") }.text?.trim().orEmpty()
                    if (fbReply.isNotEmpty()) {
                        Result.success(
                            "${ModelCatalog.displayLabelForModel(safeModel)} was busy; Cloud AI verified via ${ModelCatalog.displayLabelForModel(ModelCatalog.FALLBACK_TEXT_MODEL)} fallback."
                        )
                    } else {
                        Result.failure(e)
                    }
                } catch (fbErr: CancellationException) {
                    throw fbErr
                } catch (fbErr: Exception) {
                    Result.failure(fbErr)
                }
            } else {
                throw e
            }
        } catch (e: Exception) {
            Log.e(TAG, "Connection test failed for $safeModel", e)
            Result.failure(e)
        }
    }

    suspend fun analyzeScreenVisualContext(
        bitmap: Bitmap?,
        structuredScreenText: String,
        userGoal: String,
        settings: AppSettings,
        actionHistory: List<String> = emptyList(),
        snapshot: com.example.device.ScreenSnapshot? = null
    ): Result<com.example.brain.VisualScreenDecision> = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val promptText = buildString {
            appendLine("You are MYRA's Visual Screen Intelligence Engine.")
            appendLine("Understand the UI purpose, distinguish ads/sponsored cards from real organic content, extract any visible OCR text missing from the accessibility tree, and output STRICT JSON matching VisualScreenDecision.")
            appendLine("Fields: currentApp, currentSection, screenSummary, ocrExtractedTexts (array of strings), goalAlreadySatisfied (boolean), recommendedAction (one of CLICK_ELEMENT, TAP_COORDINATES, TYPE_TEXT, SCROLL_DOWN, SCROLL_UP, SCROLL_LEFT, SCROLL_RIGHT, OPEN_MENU, NAVIGATE_BACK, WAIT_FOR_CONTENT, ASK_USER_INFO, ASK_CONFIRMATION, STOP_BLOCKED, COMPLETE), targetLabel, targetIndex, xPercent (0..100), yPercent (0..100), inputText, submitAfterTyping, isTargetAd, requiresUserConfirmation, confirmationReason, missingUserInfoQuestion, expectedVerificationHint, confidence (0.0..1.0), reasoning.")
            appendLine("Safety: NEVER click Sponsored/Ad cards unless the user explicitly asked for ads. Set requiresUserConfirmation=true for publishing/submitting/destructive actions (delete/send/post/reply/pay/save/confirm), not harmless navigation tabs like 'Posts' or 'About'. Return JSON ONLY with no prose.")
            appendLine()
            appendLine("User Goal: $userGoal")
            if (actionHistory.isNotEmpty()) {
                appendLine("Previous Actions: ${actionHistory.joinToString(" -> ")}")
            }
            appendLine()
            appendLine("Structured Screen & Accessibility Tree:")
            append(structuredScreenText.take(3200))
        }

        val customKey = if (settings.textRoutingMode == ApiRoutingMode.CUSTOM_USER_KEY) {
            settingsRepository.getDecryptedTextApiKey()
        } else {
            ""
        }

        val rawResult = runCatching {
            if (customKey.isNotBlank() && isOpenRouterModelOrKey(settings.activeTextModel, customKey)) {
                val contentParts = JSONArray().apply {
                    put(JSONObject().put("type", "text").put("text", promptText))
                    if (bitmap != null) {
                        val stream = ByteArrayOutputStream()
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 82, stream)
                        val b64 = Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
                        put(
                            JSONObject().put("type", "image_url")
                                .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                        )
                    }
                }
                val body = JSONObject().apply {
                    put("model", settings.activeTextModel)
                    put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", contentParts)))
                    put("temperature", 0.15)
                    put("max_tokens", 700)
                }
                val req = Request.Builder()
                    .url("https://openrouter.ai/api/v1/chat/completions")
                    .header("Authorization", "Bearer $customKey")
                    .header("Content-Type", "application/json")
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                withTimeout(18_000L) {
                    okHttpClient.newCall(req).execute().use { resp ->
                        val respText = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) throw IllegalStateException("Vision HTTP ${resp.code}")
                        JSONObject(respText).optJSONArray("choices")?.optJSONObject(0)
                            ?.optJSONObject("message")?.optString("content").orEmpty()
                    }
                }
            } else {
                val primaryModel = ModelCatalog.normalizeTextModelId(settings.activeTextModel)
                suspend fun queryFirebaseVision(modelId: String): String {
                    val level = preferredThinkingLevelForModel(modelId)
                    val model = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                        modelName = modelId,
                        generationConfig = generationConfig {
                            temperature = 0.15f
                            maxOutputTokens = 768
                            if (level != null) {
                                thinkingConfig = thinkingConfig { thinkingLevel = level }
                            }
                        }
                    )
                    val input = content("user") {
                        if (bitmap != null) image(bitmap)
                        text(promptText)
                    }
                    return withTimeout(16_000L) { model.generateContent(input).text.orEmpty() }
                }

                try {
                    queryFirebaseVision(primaryModel)
                } catch (e: CancellationException) {
                    if (e is TimeoutCancellationException) {
                        currentCoroutineContext().ensureActive()
                        queryFirebaseVision(ModelCatalog.FALLBACK_TEXT_MODEL)
                    } else throw e
                } catch (e: Exception) {
                    if (primaryModel != ModelCatalog.FALLBACK_TEXT_MODEL) {
                        queryFirebaseVision(ModelCatalog.FALLBACK_TEXT_MODEL)
                    } else throw e
                }
            }
        }

        rawResult.fold(
            onSuccess = { text ->
                com.example.brain.VisualScreenDecisionParser.parseAndValidate(
                    rawResponse = text,
                    userGoal = userGoal,
                    snapshot = snapshot
                )
            },
            onFailure = { Result.failure(it) }
        )
    }

    private suspend fun enrichPromptWithLiveWebOrNewsIfNeeded(
        prompt: String,
        settings: AppSettings
    ): String {
        val intent = WebSearchAndNewsRepository.detectLiveQueryIntent(prompt) ?: return prompt
        val langHint = settings.voiceLanguageSettings.defaultLanguage.ifBlank { settings.preferredLanguage }
        val liveContext = when (intent.kind) {
            LiveQueryKind.LATEST_NEWS -> {
                val report = webSearchAndNewsRepository.fetchLatestNews(
                    topic = intent.queryOrTopic,
                    languageOrRegion = langHint,
                    maxItems = 8
                )
                if (report.success) report.summaryText else ""
            }
            LiveQueryKind.WEB_SEARCH -> {
                val report = webSearchAndNewsRepository.searchWeb(
                    query = intent.queryOrTopic,
                    languageHint = langHint,
                    maxResults = 6
                )
                if (report.success) report.summaryText else ""
            }
        }
        if (liveContext.isBlank()) return prompt
        return buildString {
            appendLine(prompt)
            appendLine()
            appendLine("[LIVE INTERNET DATA — Use these real-time retrieved facts/headlines to answer accurately:]")
            append(liveContext)
        }
    }

    private fun isOpenRouterModelOrKey(modelId: String, apiKey: String): Boolean =
        apiKey.startsWith("sk-or-", ignoreCase = true) || modelId.contains("/")

    private companion object {
        const val TAG = "GeminiTextService"
        const val MAX_TOOL_ROUNDS = 8
        const val PRIMARY_TIMEOUT_MS = 25_000L
        const val FALLBACK_TIMEOUT_MS = 32_000L
        val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
        val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:401|403)\\b")
        val TRANSIENT_ERROR_PHRASES = listOf(
            "unavailable",
            "overloaded",
            "high demand",
            "resource exhausted",
            "resource_exhausted",
            "quota",
            "rate limit",
            "too many requests",
            "deadline exceeded"
        )
    }
}
