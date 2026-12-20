package com.example.memory

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Pure Kotlin offline-capable semantic embedding and retrieval engine.
 * Combines bilingual (English + Bangla + Banglish) concept expansion, hashed character
 * n-grams, L2-normalized vector cosine similarity, importance, confirmation, and recency.
 */
object SemanticMemoryEngine {

    private const val VECTOR_DIM = 96

    /**
     * Concept clusters allow natural queries in English, Bangla, or Banglish
     * (e.g., "AI Model Connection ঠিক করো") to strongly match stored concepts
     * (e.g., "OpenRouter API setup") even when exact words differ.
     */
    private val conceptClusters: Map<String, Set<String>> = mapOf(
        "concept_ai_model" to setOf(
            "ai", "model", "models", "llm", "gemini", "openrouter", "openai", "gpt", "chatgpt",
            "deepseek", "grok", "claude", "api", "connection", "routing", "provider", "endpoint",
            "এআই", "মডেল", "কানেকশন", "ওপেনরাউটার", "জেমিনি", "জিপিটি", "সেটআপ", "সংযোগ"
        ),
        "concept_android_project" to setOf(
            "project", "android", "kotlin", "compose", "app", "myra", "room", "gradle", "hilt",
            "build", "apk", "code", "bug", "error", "feature", "architecture", "ui", "screen",
            "প্রজেক্ট", "অ্যান্ড্রয়েড", "অ্যাপ", "কোড", "বানানো", "তৈরি", "কাজ", "ফিচার"
        ),
        "concept_identity" to setOf(
            "name", "call", "who", "identity", "developer", "engineer", "student", "boss", "creator",
            "নাম", "পরিচয়", "পরিচয়", "আমি", "কে", "ডাকবে", "বস"
        ),
        "concept_preference" to setOf(
            "prefer", "preference", "like", "love", "hate", "dislike", "favorite", "style", "tone",
            "concise", "short", "detailed", "bangla", "english", "hindi", "banglish", "language",
            "পছন্দ", "অপছন্দ", "ভালোবাসি", "ভালো", "ভাষা", "স্টাইল", "সংক্ষেপে", "বাংলা", "ইংরেজি"
        ),
        "concept_recall_continue" to setOf(
            "previous", "before", "earlier", "last", "past", "history", "resume", "continue",
            "status", "progress", "unfinished", "pending", "stopped", "where", "remember",
            "আগে", "আগের", "অবস্থা", "কাজ", "কোথায়", "শেষ", "চালিয়ে", "চালিয়ে", "মনে", "বলেছিলাম"
        ),
        "concept_database_security" to setOf(
            "database", "db", "sqlite", "firestore", "firebase", "storage", "memory", "persist",
            "encrypt", "encryption", "keystore", "security", "privacy", "backup",
            "ডাটাবেস", "মেমোরি", "সিকিউরিটি", "এনক্রিপশন", "সেভ"
        ),
        "concept_task_schedule" to setOf(
            "task", "todo", "reminder", "alarm", "schedule", "deadline", "meeting", "event",
            "tomorrow", "today", "next", "plan", "roadmap",
            "রিমাইন্ডার", "অ্যালার্ম", "কাজ", "প্ল্যান", "পরিকল্পনা", "আগামীকাল"
        ),
        "concept_voice_audio" to setOf(
            "voice", "audio", "live", "mic", "microphone", "speak", "speech", "tts",
            "ভয়েস", "ভয়েস", "কথা", "মাইক", "অডিও"
        )
    )

    fun extractConceptTags(text: String): Set<String> {
        val tokens = tokenizeNormalized(text)
        val tags = linkedSetOf<String>()
        for ((concept, keywords) in conceptClusters) {
            if (tokens.any { token ->
                    keywords.contains(token) || keywords.any { kw -> kw.length >= 4 && token.contains(kw) }
                }
            ) {
                tags += concept
            }
        }
        return tags
    }

    fun computeVector(text: String): FloatArray {
        val vec = FloatArray(VECTOR_DIM)
        val normalized = normalizeText(text)
        if (normalized.isBlank()) return vec

        val tokens = tokenizeNormalized(normalized)
        for (token in tokens) {
            addHashedFeature(vec, "tok:$token", 1.25f)
            if (token.length >= 4) {
                for (i in 0..token.length - 3) {
                    val tri = token.substring(i, i + 3)
                    addHashedFeature(vec, "tri:$tri", 0.55f)
                }
            }
        }

        // Strongly project semantic concept clusters so cross-lingual queries align cleanly
        val concepts = extractConceptTags(normalized)
        for (concept in concepts) {
            addHashedFeature(vec, "c:$concept#1", 2.4f)
            addHashedFeature(vec, "c:$concept#2", 1.8f)
        }

        return l2Normalize(vec)
    }

    fun encodeVector(vec: FloatArray): String =
        vec.joinToString(",") { "%.4f".format(it) }

    fun decodeVector(encoded: String): FloatArray {
        if (encoded.isBlank()) return FloatArray(VECTOR_DIM)
        val parts = encoded.split(',')
        if (parts.size != VECTOR_DIM) return FloatArray(VECTOR_DIM)
        val out = FloatArray(VECTOR_DIM)
        for (i in parts.indices) {
            out[i] = parts[i].toFloatOrNull() ?: 0f
        }
        return out
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
        }
        return dot.coerceIn(0f, 1f)
    }

    fun scoreRecord(
        queryText: String,
        queryVector: FloatArray,
        queryConcepts: Set<String>,
        queryTokens: Set<String>,
        record: MemoryRecord,
        recordVector: FloatArray,
        recordConcepts: Set<String>,
        nowMillis: Long
    ): Float {
        val vectorSim = cosineSimilarity(queryVector, recordVector)

        val conceptSim = if (queryConcepts.isEmpty() || recordConcepts.isEmpty()) {
            0f
        } else {
            val overlap = queryConcepts.intersect(recordConcepts).size.toFloat()
            val denom = minOf(queryConcepts.size, recordConcepts.size).coerceAtLeast(1).toFloat()
            (overlap / denom).coerceIn(0f, 1f)
        }

        val recordTokens = tokenizeNormalized("${record.content} ${record.summary} ${record.topicKey}")
        val lexicalSim = if (queryTokens.isEmpty() || recordTokens.isEmpty()) {
            0f
        } else {
            val matches = queryTokens.count { qt ->
                recordTokens.contains(qt) || (qt.length >= 4 && recordTokens.any { rt -> rt.contains(qt) || qt.contains(rt) })
            }.toFloat()
            (matches / queryTokens.size.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
        }

        val ageDays = ((nowMillis - record.updatedAtMillis).coerceAtLeast(0L) / 86_400_000.0)
        val recencyScore = exp(-ageDays / 45.0).toFloat().coerceIn(0f, 1f)
        val confirmBoost = if (record.isUserConfirmed) 1.0f else 0.0f
        val categoryBoost = (record.category.weight * 0.5f + 0.5f).coerceIn(0f, 1f)

        return (
            vectorSim * 0.40f +
                conceptSim * 0.28f +
                lexicalSim * 0.14f +
                record.importanceScore.coerceIn(0f, 1f) * 0.10f +
                recencyScore * 0.04f +
                confirmBoost * 0.02f +
                categoryBoost * 0.02f
            ).coerceIn(0f, 1f)
    }

    fun tokenizeNormalized(text: String): Set<String> {
        val norm = normalizeText(text)
        return norm.split(Regex("""[\s,.;:!?/\\|()\[\]{}"'`~@#$%^&*+=<>-]+"""))
            .asSequence()
            .map { it.trim() }
            .filter { it.length >= 2 && it !in stopWords }
            .toSet()
    }

    fun normalizeText(raw: String): String =
        raw.lowercase()
            .replace("ঃ", "")
            .replace("।", " ")
            .replace("?", " ")
            .replace("!", " ")
            .replace("—", " ")
            .replace("-", " ")
            .trim()

    private fun addHashedFeature(vec: FloatArray, feature: String, weight: Float) {
        val hash = feature.hashCode()
        val idx = abs(hash) % vec.size
        val sign = if ((hash and 1) == 0) 1f else 0.85f
        vec[idx] += weight * sign
    }

    private fun l2Normalize(vec: FloatArray): FloatArray {
        var normSq = 0.0
        for (v in vec) {
            normSq += (v * v).toDouble()
        }
        val norm = sqrt(normSq).toFloat()
        if (norm <= 1e-6f) return vec
        for (i in vec.indices) {
            vec[i] /= norm
        }
        return vec
    }

    private val stopWords = setOf(
        "the", "is", "am", "are", "was", "were", "a", "an", "and", "or", "to", "of", "in", "on",
        "at", "for", "with", "that", "this", "it", "be", "do", "you", "me", "my", "we", "our",
        "এটা", "এই", "ওটা", "সেটা", "আর", "করে", "হবে", "হয়েছে", "হয়েছে", "না", "হ্যাঁ", "কি", "কী"
    )
}
