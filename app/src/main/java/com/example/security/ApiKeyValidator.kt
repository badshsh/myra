package com.example.security

import com.example.domain.model.ModelCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class ApiKeyValidationResult(
    val isValid: Boolean,
    val message: String
)

object ApiKeyValidator {

    fun validateFormat(rawKey: String, allowOpenRouter: Boolean = false): ApiKeyValidationResult {
        val trimmed = rawKey.trim()
        val matchesGemini = trimmed.startsWith("AIza")
        val matchesOpenRouter = allowOpenRouter && trimmed.startsWith("sk-or-", ignoreCase = true)
        return when {
            trimmed.isEmpty() -> ApiKeyValidationResult(false, "API key cannot be empty.")
            trimmed.contains(" ") -> ApiKeyValidationResult(false, "API key must not contain spaces.")
            trimmed.length < 24 -> ApiKeyValidationResult(false, "API key appears too short.")
            !matchesGemini && !matchesOpenRouter -> ApiKeyValidationResult(
                false,
                if (allowOpenRouter) {
                    "Enter a Gemini key starting with 'AIza' or an OpenRouter key starting with 'sk-or-'."
                } else {
                    "MYRA API keys typically begin with 'AIza'."
                }
            )
            else -> ApiKeyValidationResult(true, "Key format looks valid.")
        }
    }

    fun maskKey(rawKey: String): String {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) return "Not set"
        if (trimmed.length <= 10) return "••••••••"
        val prefix = trimmed.take(6)
        val suffix = trimmed.takeLast(4)
        return "$prefix••••••••••••$suffix"
    }

    suspend fun testTextKey(
        okHttpClient: OkHttpClient,
        apiKey: String,
        modelId: String
    ): ApiKeyValidationResult {
        val trimmed = apiKey.trim()
        return if (trimmed.startsWith("sk-or-", ignoreCase = true)) {
            testOpenRouterKey(okHttpClient, trimmed)
        } else {
            testGeminiRestKey(okHttpClient, trimmed, modelId)
        }
    }

    suspend fun testOpenRouterKey(
        okHttpClient: OkHttpClient,
        apiKey: String
    ): ApiKeyValidationResult = withContext(Dispatchers.IO) {
        val formatCheck = validateFormat(apiKey, allowOpenRouter = true)
        if (!formatCheck.isValid) return@withContext formatCheck
        try {
            val request = Request.Builder()
                .url("https://openrouter.ai/api/v1/key")
                .header("Authorization", "Bearer ${apiKey.trim()}")
                .get()
                .build()
            okHttpClient.newCall(request).execute().use { response ->
                when (response.code) {
                    in 200..299 -> ApiKeyValidationResult(true, "OpenRouter API key connected and verified.")
                    401, 403 -> ApiKeyValidationResult(false, "OpenRouter rejected the key (HTTP ${response.code}).")
                    429 -> ApiKeyValidationResult(false, "OpenRouter rate limit exceeded (HTTP 429).")
                    else -> ApiKeyValidationResult(false, "OpenRouter endpoint returned HTTP ${response.code}.")
                }
            }
        } catch (e: Exception) {
            ApiKeyValidationResult(
                false,
                "Network error while testing OpenRouter key: ${e.localizedMessage ?: "Connection failed"}"
            )
        }
    }

    suspend fun testGeminiRestKey(
        okHttpClient: OkHttpClient,
        apiKey: String,
        modelId: String
    ): ApiKeyValidationResult = withContext(Dispatchers.IO) {
        val formatCheck = validateFormat(apiKey)
        if (!formatCheck.isValid) return@withContext formatCheck

        try {
            val safeModel = ModelCatalog.normalizeTextModelId(modelId)
            val request = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/$safeModel")
                .header("x-goog-api-key", apiKey.trim())
                .get()
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                when (response.code) {
                    in 200..299 -> ApiKeyValidationResult(true, "Connected & verified for ${ModelCatalog.displayLabelForModel(safeModel)}.")
                    400, 401, 403 -> ApiKeyValidationResult(false, "Authentication rejected (HTTP ${response.code}). Check key permissions.")
                    404 -> ApiKeyValidationResult(false, "Key accepted, but model '${ModelCatalog.displayLabelForModel(safeModel)}' was not found (HTTP 404).")
                    429 -> ApiKeyValidationResult(false, "Quota or rate limit exceeded (HTTP 429).")
                    else -> ApiKeyValidationResult(false, "MYRA endpoint returned HTTP ${response.code}.")
                }
            }
        } catch (e: Exception) {
            ApiKeyValidationResult(
                false,
                "Network error while testing key: ${e.localizedMessage ?: "Connection failed"}"
            )
        }
    }
}
