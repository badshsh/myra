package com.example.tools

import com.example.alarms.AlarmTimerManager
import com.example.device.DeviceCommandEngine
import com.example.reminders.ReminderScheduler
import com.example.tasks.AgentItemType
import com.example.tasks.AgentTaskRepository
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Modular toolkit for text analytics, writing utilities, checklist/summary automation,
 * Bangla/English numeral conversion, developer encoding/JSON/JWT/regex, and security hashing/passwords.
 */
object ExtendedTextDevToolkit {

    private val secureRandom = SecureRandom()

    fun analyzeTextStats(text: String): Pair<JsonObject, String> {
        val raw = text.trim()
        if (raw.isBlank()) return failure("Provide text to analyze.")
        val words = raw.split(Regex("\\s+")).filter { it.isNotBlank() }
        val charsWithSpaces = raw.length
        val charsNoSpaces = raw.count { !it.isWhitespace() }
        val sentences = raw.split(Regex("[.!?।]+")).count { it.isNotBlank() }.coerceAtLeast(1)
        val paragraphs = raw.split(Regex("\\n\\s*\\n")).count { it.isNotBlank() }.coerceAtLeast(1)
        val readSeconds = max(1, (words.size * 60) / 200)
        val speakSeconds = max(1, (words.size * 60) / 130)
        val msg = "${words.size} word(s), $charsWithSpaces chars ($charsNoSpaces no spaces), $sentences sentence(s), $paragraphs paragraph(s), ~${readSeconds}s read time."
        return buildJsonObject {
            put("success", true)
            put("wordCount", words.size)
            put("charCount", charsWithSpaces)
            put("charCountNoSpaces", charsNoSpaces)
            put("sentenceCount", sentences)
            put("paragraphCount", paragraphs)
            put("readingSeconds", readSeconds)
            put("speakingSeconds", speakSeconds)
            put("message", msg)
        } to msg
    }

    fun transformTextCase(text: String, style: String): Pair<JsonObject, String> {
        if (text.isEmpty()) return failure("Provide text to transform.")
        val cleanStyle = style.trim().lowercase(Locale.US)
        val tokens = text.trim()
            .replace(Regex("([a-z0-9])([A-Z])"), "$1 $2")
            .split(Regex("[\\s_\\-]+"))
            .filter { it.isNotBlank() }
        val transformed = when (cleanStyle) {
            "upper", "uppercase" -> text.uppercase(Locale.US)
            "lower", "lowercase" -> text.lowercase(Locale.US)
            "title", "title_case" -> text.split(Regex("\\s+")).joinToString(" ") { w ->
                w.lowercase(Locale.US).replaceFirstChar { it.uppercaseChar() }
            }
            "sentence", "sentence_case" -> text.lowercase(Locale.US).replaceFirstChar { it.uppercaseChar() }
            "camel", "camelcase" -> tokens.mapIndexed { idx, t ->
                val l = t.lowercase(Locale.US)
                if (idx == 0) l else l.replaceFirstChar { it.uppercaseChar() }
            }.joinToString("")
            "snake", "snake_case" -> tokens.joinToString("_") { it.lowercase(Locale.US) }
            "kebab", "kebab_case" -> tokens.joinToString("-") { it.lowercase(Locale.US) }
            "constant", "constant_case" -> tokens.joinToString("_") { it.uppercase(Locale.US) }
            "reverse" -> text.reversed()
            else -> text.uppercase(Locale.US)
        }
        val msg = "Transformed ($cleanStyle): $transformed"
        return buildJsonObject {
            put("success", true)
            put("style", cleanStyle)
            put("transformedText", transformed)
            put("message", msg)
        } to msg
    }

    fun findAndReplaceText(
        text: String,
        find: String,
        replaceWith: String,
        useRegex: Boolean,
        ignoreCase: Boolean
    ): Pair<JsonObject, String> {
        if (find.isEmpty()) return failure("Provide a non-empty 'find' query.")
        return try {
            var count = 0
            val result = if (useRegex) {
                val options = if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
                val regex = Regex(find, options)
                regex.replace(text) {
                    count++
                    replaceWith
                }
            } else {
                val regex = Regex(Regex.escape(find), if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet())
                regex.replace(text) {
                    count++
                    Regex.escapeReplacement(replaceWith)
                }
            }
            val msg = "Replaced $count occurrence(s): $result"
            buildJsonObject {
                put("success", true)
                put("replacementCount", count)
                put("resultText", result)
                put("message", msg)
            } to msg
        } catch (e: Exception) {
            failure("Invalid regex or pattern: ${e.localizedMessage ?: "error"}")
        }
    }

    fun deduplicateAndSortLines(
        text: String,
        sortOrder: String,
        removeEmpty: Boolean,
        numberLines: Boolean
    ): Pair<JsonObject, String> {
        val rawLines = text.split('\n', ',').map { it.trim() }
        val filtered = if (removeEmpty) rawLines.filter { it.isNotEmpty() } else rawLines
        val unique = filtered.distinct()
        val ordered = when (sortOrder.trim().lowercase(Locale.US)) {
            "desc", "za", "z-a" -> unique.sortedDescending()
            "numeric" -> unique.sortedBy { it.toDoubleOrNull() ?: Double.MAX_VALUE }
            "reverse" -> unique.reversed()
            "none", "keep" -> unique
            else -> unique.sorted()
        }
        val finalLines = if (numberLines) ordered.mapIndexed { idx, line -> "${idx + 1}. $line" } else ordered
        val joined = finalLines.joinToString("\n")
        val msg = "Processed ${rawLines.size} line(s) -> ${ordered.size} unique line(s):\n$joined"
        return buildJsonObject {
            put("success", true)
            put("originalCount", rawLines.size)
            put("uniqueCount", ordered.size)
            put("outputText", joined)
            put("message", msg)
        } to msg
    }

    suspend fun generatePomodoroPlan(
        tasksCsv: String,
        focusMinutes: Int,
        breakMinutes: Int,
        startFirstTimer: Boolean,
        alarmTimerManager: AlarmTimerManager
    ): Pair<JsonObject, String> {
        val tasks = tasksCsv.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }
            .ifEmpty { listOf("Deep Focus Block 1", "Deep Focus Block 2") }
        val focus = focusMinutes.coerceIn(5, 120)
        val brk = breakMinutes.coerceIn(1, 30)
        var minuteCursor = 0
        val schedule = mutableListOf<String>()
        tasks.forEachIndexed { idx, task ->
            val endFocus = minuteCursor + focus
            schedule += "${idx + 1}. [$minuteCursor-${endFocus}m] Focus: $task"
            minuteCursor = endFocus
            if (idx < tasks.lastIndex) {
                val endBrk = minuteCursor + brk
                schedule += "   [$minuteCursor-${endBrk}m] Break"
                minuteCursor = endBrk
            }
        }
        var timerStarted = false
        if (startFirstTimer) {
            alarmTimerManager.startTimer(
                durationSeconds = focus * 60L,
                label = "Pomodoro: ${tasks.first().take(32)}",
                scheduleSystemClockApp = false
            )
            timerStarted = true
        }
        val msg = "Pomodoro plan (${minuteCursor}m total${if (timerStarted) ", started timer for first ${focus}m block" else ""}):\n${schedule.joinToString("\n")}"
        return buildJsonObject {
            put("success", true)
            put("totalMinutes", minuteCursor)
            put("blockCount", tasks.size)
            put("timerStarted", timerStarted)
            put("schedule", buildJsonArray { schedule.forEach { add(JsonPrimitive(it)) } })
            put("message", msg)
        } to msg
    }

    suspend fun createChecklistFromItems(
        itemsText: String,
        details: String,
        asNotes: Boolean,
        agentTaskRepository: AgentTaskRepository
    ): Pair<JsonObject, String> {
        val items = itemsText.split(',', '\n', ';')
            .map { it.trim().removePrefix("-").removePrefix("*").trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(25)
        if (items.isEmpty()) return failure("Provide comma or newline-separated items to save.")
        val type = if (asNotes) AgentItemType.NOTE else AgentItemType.TASK
        val createdTitles = mutableListOf<String>()
        for (title in items) {
            val saved = agentTaskRepository.addItem(type, title, details)
            createdTitles += saved.title
        }
        val kindLabel = if (asNotes) "note" else "task"
        val msg = "Created ${createdTitles.size} $kindLabel(s): ${createdTitles.joinToString(", ")}."
        return buildJsonObject {
            put("success", true)
            put("createdCount", createdTitles.size)
            put("itemType", type.name)
            put("message", msg)
        } to msg
    }

    suspend fun exportNotesAndTasksSummary(
        includeCompleted: Boolean,
        copyToClipboard: Boolean,
        deviceCommandEngine: DeviceCommandEngine,
        agentTaskRepository: AgentTaskRepository,
        reminderScheduler: ReminderScheduler
    ): Pair<JsonObject, String> {
        val all = agentTaskRepository.getAll()
        val pending = all.filter { it.type == AgentItemType.TASK && !it.completed }
        val completed = if (includeCompleted) all.filter { it.type == AgentItemType.TASK && it.completed } else emptyList()
        val notes = all.filter { it.type == AgentItemType.NOTE }
        val reminders = reminderScheduler.listActiveReminders()
        val fmt = SimpleDateFormat("MMM d h:mm a", Locale.US)

        val digest = buildString {
            appendLine("# MYRA Tasks & Notes Digest")
            appendLine("## Pending Tasks (${pending.size})")
            if (pending.isEmpty()) appendLine("- None")
            pending.forEach { appendLine("- [ ] ${it.title}${if (it.details.isNotBlank()) " — ${it.details}" else ""}") }
            if (includeCompleted) {
                appendLine("## Completed Tasks (${completed.size})")
                if (completed.isEmpty()) appendLine("- None")
                completed.forEach { appendLine("- [x] ${it.title}") }
            }
            appendLine("## Notes (${notes.size})")
            if (notes.isEmpty()) appendLine("- None")
            notes.forEach { appendLine("- ${it.title}${if (it.details.isNotBlank()) ": ${it.details}" else ""}") }
            appendLine("## Active Reminders (${reminders.size})")
            if (reminders.isEmpty()) appendLine("- None")
            reminders.forEach { appendLine("- ${it.title} (${fmt.format(Date(it.triggerAtMillis))})") }
        }.trim()

        var copied = false
        if (copyToClipboard) {
            copied = deviceCommandEngine.manageClipboard("copy", digest).success
        }
        val msg = if (copied) "Compiled & copied digest to clipboard:\n$digest" else digest
        return buildJsonObject {
            put("success", true)
            put("pendingCount", pending.size)
            put("notesCount", notes.size)
            put("remindersCount", reminders.size)
            put("copiedToClipboard", copied)
            put("markdown", digest)
            put("message", msg)
        } to msg
    }

    fun convertNumberWords(numberValue: Long, language: String): Pair<JsonObject, String> {
        val cleanLang = language.trim().lowercase(Locale.US)
        val englishWords = numberToEnglishWords(numberValue)
        val southAsianWords = numberToSouthAsianEnglishWords(numberValue)
        val bengaliDigits = convertDigits(numberValue.toString(), toBengali = true)
        val msg = if (cleanLang.contains("bn") || cleanLang.contains("bangla") || cleanLang.contains("bengali")) {
            "$numberValue ($bengaliDigits) -> $southAsianWords (International: $englishWords)."
        } else {
            "$numberValue -> $englishWords (South Asian: $southAsianWords | Bangla numerals: $bengaliDigits)."
        }
        return buildJsonObject {
            put("success", true)
            put("number", numberValue)
            put("englishWords", englishWords)
            put("southAsianWords", southAsianWords)
            put("bengaliNumerals", bengaliDigits)
            put("message", msg)
        } to msg
    }

    fun generateMeetingAgenda(topic: String, durationMinutes: Int, goalsCsv: String): Pair<JsonObject, String> {
        val cleanTopic = topic.trim().ifBlank { "Team Sync" }
        val totalMin = durationMinutes.coerceIn(10, 240)
        val customTopics = goalsCsv.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }
        val introMin = max(2, (totalMin * 0.12).roundToInt())
        val wrapMin = max(3, (totalMin * 0.15).roundToInt())
        val bodyMin = (totalMin - introMin - wrapMin).coerceAtLeast(5)
        val agendaItems = if (customTopics.isEmpty()) {
            listOf("Current Status & Context", "Core Discussion & Decisions", "Action Owners & Deadlines")
        } else {
            customTopics
        }
        val perItemMin = max(2, bodyMin / agendaItems.size)
        val lines = mutableListOf<String>()
        lines += "1. Welcome & Goals ($introMin min)"
        agendaItems.forEachIndexed { idx, item ->
            lines += "${idx + 2}. $item ($perItemMin min)"
        }
        lines += "${agendaItems.size + 2}. Action Items & Next Steps ($wrapMin min)"
        val text = "Agenda for '$cleanTopic' ($totalMin min):\n${lines.joinToString("\n")}"
        return buildJsonObject {
            put("success", true)
            put("topic", cleanTopic)
            put("totalMinutes", totalMin)
            put("agendaText", text)
            put("message", text)
        } to text
    }

    fun convertBengaliEnglishDigits(text: String, direction: String): Pair<JsonObject, String> {
        if (text.isEmpty()) return failure("Provide text containing numbers to convert.")
        val toBengali = direction.trim().lowercase(Locale.US) in setOf("en_to_bn", "bn", "bengali", "bangla", "to_bangla", "to_bengali")
        val converted = convertDigits(text, toBengali = toBengali)
        val label = if (toBengali) "English -> Bangla numerals" else "Bangla -> English numerals"
        val msg = "$label: $converted"
        return buildJsonObject {
            put("success", true)
            put("direction", if (toBengali) "en_to_bn" else "bn_to_en")
            put("convertedText", converted)
            put("message", msg)
        } to msg
    }

    fun generateSecurePassword(
        length: Int,
        includeSymbols: Boolean,
        includeNumbers: Boolean,
        includeUppercase: Boolean,
        count: Int
    ): Pair<JsonObject, String> {
        val len = length.coerceIn(8, 64)
        val numPasswords = count.coerceIn(1, 5)
        val lower = "abcdefghijkmnopqrstuvwxyz"
        val upper = "ABCDEFGHJKLMNPQRSTUVWXYZ"
        val digits = "23456789"
        val symbols = "!@#$%^&*()-_=+[]{}"
        val pools = mutableListOf(lower)
        if (includeUppercase) pools += upper
        if (includeNumbers) pools += digits
        if (includeSymbols) pools += symbols
        val combined = pools.joinToString("")
        val passwords = List(numPasswords) {
            val chars = mutableListOf<Char>()
            pools.forEach { pool -> chars += pool[secureRandom.nextInt(pool.length)] }
            while (chars.size < len) {
                chars += combined[secureRandom.nextInt(combined.length)]
            }
            java.util.Collections.shuffle(chars, secureRandom)
            chars.joinToString("")
        }
        val entropyBits = (len * log2(combined.length.toDouble())).roundToInt()
        val msg = "Generated ${passwords.size} secure password(s) ($len chars, ~${entropyBits}-bit entropy): ${passwords.joinToString(" | ")}"
        return buildJsonObject {
            put("success", true)
            put("length", len)
            put("entropyBits", entropyBits)
            put("passwords", buildJsonArray { passwords.forEach { add(JsonPrimitive(it)) } })
            put("message", msg)
        } to msg
    }

    fun generateUuidBatch(count: Int, uppercase: Boolean, compact: Boolean): Pair<JsonObject, String> {
        val n = count.coerceIn(1, 20)
        val uuids = List(n) {
            var u = UUID.randomUUID().toString()
            if (compact) u = u.replace("-", "")
            if (uppercase) u = u.uppercase(Locale.US)
            u
        }
        val msg = "Generated $n UUID(s): ${uuids.joinToString(", ")}"
        return buildJsonObject {
            put("success", true)
            put("count", n)
            put("uuids", buildJsonArray { uuids.forEach { add(JsonPrimitive(it)) } })
            put("message", msg)
        } to msg
    }

    fun computeTextHash(text: String, algorithm: String): Pair<JsonObject, String> {
        val algo = when (algorithm.trim().uppercase(Locale.US)) {
            "MD5" -> "MD5"
            "SHA-1", "SHA1" -> "SHA-1"
            "SHA-512", "SHA512" -> "SHA-512"
            else -> "SHA-256"
        }
        val digest = MessageDigest.getInstance(algo).digest(text.toByteArray(StandardCharsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        val msg = "$algo: $hex"
        return buildJsonObject {
            put("success", true)
            put("algorithm", algo)
            put("hash", hex)
            put("message", msg)
        } to msg
    }

    fun encodeDecodeBase64(text: String, mode: String, urlSafe: Boolean): Pair<JsonObject, String> {
        val decode = mode.trim().lowercase(Locale.US) == "decode"
        return try {
            val out = if (decode) {
                val decoder = if (urlSafe) Base64.getUrlDecoder() else Base64.getDecoder()
                String(decoder.decode(text.trim()), StandardCharsets.UTF_8)
            } else {
                val encoder = if (urlSafe) Base64.getUrlEncoder().withoutPadding() else Base64.getEncoder()
                encoder.encodeToString(text.toByteArray(StandardCharsets.UTF_8))
            }
            val msg = "Base64 ${if (decode) "decoded" else "encoded"}: $out"
            buildJsonObject {
                put("success", true)
                put("mode", if (decode) "decode" else "encode")
                put("result", out)
                put("message", msg)
            } to msg
        } catch (e: Exception) {
            failure("Base64 ${if (decode) "decoding" else "encoding"} failed: ${e.localizedMessage ?: "invalid input"}")
        }
    }

    fun encodeDecodeUrl(text: String, mode: String): Pair<JsonObject, String> {
        val decode = mode.trim().lowercase(Locale.US) == "decode"
        return try {
            val out = if (decode) {
                URLDecoder.decode(text, "UTF-8")
            } else {
                URLEncoder.encode(text, "UTF-8")
            }
            val msg = "URL ${if (decode) "decoded" else "encoded"}: $out"
            buildJsonObject {
                put("success", true)
                put("mode", if (decode) "decode" else "encode")
                put("result", out)
                put("message", msg)
            } to msg
        } catch (e: Exception) {
            failure("URL operation failed: ${e.localizedMessage ?: "invalid input"}")
        }
    }

    fun formatOrValidateJson(jsonText: String, action: String, indentSpaces: Int): Pair<JsonObject, String> {
        val clean = jsonText.trim()
        if (clean.isBlank()) return failure("Provide a JSON string to validate or format.")
        return try {
            val spaces = indentSpaces.coerceIn(2, 8)
            val mode = action.trim().lowercase(Locale.US).ifBlank { "format" }
            val keys = mutableListOf<String>()
            val output = when {
                clean.startsWith("{") -> {
                    val obj = JSONObject(clean)
                    obj.keys().forEachRemaining { keys += it }
                    when (mode) {
                        "minify" -> obj.toString()
                        "keys" -> keys.joinToString(", ")
                        else -> obj.toString(spaces)
                    }
                }
                clean.startsWith("[") -> {
                    val arr = JSONArray(clean)
                    when (mode) {
                        "minify" -> arr.toString()
                        "keys" -> "JSON array with ${arr.length()} element(s)"
                        else -> arr.toString(spaces)
                    }
                }
                else -> return failure("Valid JSON objects must start with '{' or '['.")
            }
            val msg = if (mode == "validate") "Valid JSON (${keys.size} top-level key(s))." else output
            buildJsonObject {
                put("success", true)
                put("valid", true)
                put("topLevelKeys", buildJsonArray { keys.forEach { add(JsonPrimitive(it)) } })
                put("output", output)
                put("message", msg)
            } to msg
        } catch (e: Exception) {
            failure("Invalid JSON: ${e.localizedMessage ?: "syntax error"}")
        }
    }

    fun decodeJwtClaims(token: String): Pair<JsonObject, String> {
        val parts = token.trim().removePrefix("Bearer ").trim().split('.')
        if (parts.size < 2) return failure("Invalid JWT format. Expected header.payload.signature.")
        return try {
            val decoder = Base64.getUrlDecoder()
            val headerJson = String(decoder.decode(padBase64Url(parts[0])), StandardCharsets.UTF_8)
            val payloadJson = String(decoder.decode(padBase64Url(parts[1])), StandardCharsets.UTF_8)
            val payloadObj = JSONObject(payloadJson)
            val expSec = if (payloadObj.has("exp")) payloadObj.optLong("exp", -1L) else -1L
            val nowSec = System.currentTimeMillis() / 1000L
            val expiredStatus = when {
                expSec <= 0L -> "No expiration claim"
                expSec < nowSec -> "EXPIRED (${nowSec - expSec}s ago)"
                else -> "Valid (expires in ${expSec - nowSec}s)"
            }
            val sub = payloadObj.optString("sub", "")
            val msg = "JWT decoded — $expiredStatus${if (sub.isNotBlank()) ", sub=$sub" else ""}. Payload: $payloadJson"
            buildJsonObject {
                put("success", true)
                put("header", headerJson)
                put("payload", payloadJson)
                put("expirationStatus", expiredStatus)
                put("message", msg)
            } to msg
        } catch (e: Exception) {
            failure("Failed to decode JWT: ${e.localizedMessage ?: "malformed token"}")
        }
    }

    fun testRegexPattern(pattern: String, inputText: String, ignoreCase: Boolean): Pair<JsonObject, String> {
        if (pattern.isEmpty()) return failure("Provide a regular expression pattern.")
        return try {
            val options = if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
            val regex = Regex(pattern, options)
            val matches = regex.findAll(inputText).take(25).map { it.value }.toList()
            val fullMatch = regex.matches(inputText)
            val msg = if (matches.isEmpty()) {
                "No matches found for /$pattern/."
            } else {
                "Found ${matches.size} match(es)${if (fullMatch) " (full match)" else ""}: ${matches.joinToString(" | ")}"
            }
            buildJsonObject {
                put("success", true)
                put("fullMatch", fullMatch)
                put("matchCount", matches.size)
                put("matches", buildJsonArray { matches.forEach { add(JsonPrimitive(it)) } })
                put("message", msg)
            } to msg
        } catch (e: Exception) {
            failure("Invalid regex pattern: ${e.localizedMessage ?: "syntax error"}")
        }
    }

    fun convertNumberBase(value: String, fromBase: Int, toBase: Int): Pair<JsonObject, String> {
        val clean = value.trim()
            .removePrefix("0x").removePrefix("0X")
            .removePrefix("0b").removePrefix("0B")
        val fBase = fromBase.coerceIn(2, 36)
        val tBase = toBase.coerceIn(2, 36)
        val parsed = clean.toLongOrNull(fBase)
            ?: return failure("Could not parse '$value' in base $fBase.")
        val target = parsed.toString(tBase).uppercase(Locale.US)
        val msg = "$value (base $fBase) = $target (base $tBase) | Dec: $parsed | Hex: ${parsed.toString(16).uppercase(Locale.US)} | Bin: ${parsed.toString(2)}"
        return buildJsonObject {
            put("success", true)
            put("decimal", parsed)
            put("converted", target)
            put("binary", parsed.toString(2))
            put("octal", parsed.toString(8))
            put("hex", parsed.toString(16).uppercase(Locale.US))
            put("message", msg)
        } to msg
    }

    fun convertColorCodes(colorInput: String): Pair<JsonObject, String> {
        val clean = colorInput.trim()
        val rgb = parseColorRgb(clean)
            ?: return failure("Provide a Hex color (#FF5733) or RGB (rgb(255, 87, 51)).")
        val (r, g, b) = rgb
        val hex = String.format(Locale.US, "#%02X%02X%02X", r, g, b)
        val hsl = rgbToHsl(r, g, b)
        val luminance = (0.2126 * linearize(r / 255.0) + 0.7152 * linearize(g / 255.0) + 0.0722 * linearize(b / 255.0))
        val contrastWhite = (1.05 / (luminance + 0.05))
        val contrastBlack = ((luminance + 0.05) / 0.05)
        val bestText = if (contrastWhite >= contrastBlack) "White (#FFFFFF)" else "Black (#000000)"
        val msg = "$hex | rgb($r, $g, $b) | hsl(${hsl.first}°, ${hsl.second}%, ${hsl.third}%) | Best text contrast: $bestText"
        return buildJsonObject {
            put("success", true)
            put("hex", hex)
            put("r", r)
            put("g", g)
            put("b", b)
            put("hsl", "hsl(${hsl.first}, ${hsl.second}%, ${hsl.third}%)")
            put("recommendedTextColor", bestText)
            put("message", msg)
        } to msg
    }

    private fun convertDigits(input: String, toBengali: Boolean): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when {
                toBengali && ch in '0'..'9' -> sb.append(('০'.code + (ch - '0')).toChar())
                !toBengali && ch in '০'..'৯' -> sb.append(('0'.code + (ch - '০')).toChar())
                !toBengali && ch in '०'..'९' -> sb.append(('0'.code + (ch - '०')).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun padBase64Url(segment: String): String {
        val rem = segment.length % 4
        return if (rem == 0) segment else segment + "=".repeat(4 - rem)
    }

    private fun parseColorRgb(raw: String): Triple<Int, Int, Int>? {
        val hex3Match = Regex("^#?([0-9a-fA-F]{3})$").matchEntire(raw)
        if (hex3Match != null) {
            val h = hex3Match.groupValues[1]
            val r = "${h[0]}${h[0]}".toInt(16)
            val g = "${h[1]}${h[1]}".toInt(16)
            val b = "${h[2]}${h[2]}".toInt(16)
            return Triple(r, g, b)
        }
        val hexMatch = Regex("^#?([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$").matchEntire(raw)
        if (hexMatch != null) {
            val h = hexMatch.groupValues[1].let { if (it.length == 8) it.substring(2) else it }
            return Triple(h.substring(0, 2).toInt(16), h.substring(2, 4).toInt(16), h.substring(4, 6).toInt(16))
        }
        val rgbMatch = Regex("""(?:rgb\s*\()?\s*(\d{1,3})\s*,\s*(\d{1,3})\s*,\s*(\d{1,3})\s*\)?""", RegexOption.IGNORE_CASE)
            .matchEntire(raw)
        if (rgbMatch != null) {
            val r = rgbMatch.groupValues[1].toInt().coerceIn(0, 255)
            val g = rgbMatch.groupValues[2].toInt().coerceIn(0, 255)
            val b = rgbMatch.groupValues[3].toInt().coerceIn(0, 255)
            return Triple(r, g, b)
        }
        return null
    }

    private fun rgbToHsl(rInt: Int, gInt: Int, bInt: Int): Triple<Int, Int, Int> {
        val r = rInt / 255.0
        val g = gInt / 255.0
        val b = bInt / 255.0
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val l = (maxC + minC) / 2.0
        val d = maxC - minC
        if (d == 0.0) return Triple(0, 0, (l * 100.0).roundToInt())
        val s = if (l > 0.5) d / (2.0 - maxC - minC) else d / (maxC + minC)
        var h = when (maxC) {
            r -> (g - b) / d + (if (g < b) 6.0 else 0.0)
            g -> (b - r) / d + 2.0
            else -> (r - g) / d + 4.0
        }
        h /= 6.0
        return Triple((h * 360.0).roundToInt(), (s * 100.0).roundToInt(), (l * 100.0).roundToInt())
    }

    private fun linearize(c: Double): Double =
        if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)

    private fun numberToEnglishWords(n: Long): String {
        if (n == 0L) return "Zero"
        if (n < 0L) return "Minus ${numberToEnglishWords(-n)}"
        val units = arrayOf("", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten",
            "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen", "Seventeen", "Eighteen", "Nineteen")
        val tens = arrayOf("", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety")
        fun underThousand(num: Long): String {
            return when {
                num < 20 -> units[num.toInt()]
                num < 100 -> tens[(num / 10).toInt()] + if (num % 10 != 0L) " ${units[(num % 10).toInt()]}" else ""
                else -> "${units[(num / 100).toInt()]} Hundred" + if (num % 100 != 0L) " ${underThousand(num % 100)}" else ""
            }
        }
        val scales = arrayOf("", "Thousand", "Million", "Billion", "Trillion")
        var rem = n
        var idx = 0
        val parts = mutableListOf<String>()
        while (rem > 0 && idx < scales.size) {
            val chunk = rem % 1000
            if (chunk > 0) {
                val label = if (scales[idx].isNotEmpty()) "${underThousand(chunk)} ${scales[idx]}" else underThousand(chunk)
                parts.add(0, label)
            }
            rem /= 1000
            idx++
        }
        return parts.joinToString(" ").trim()
    }

    private fun numberToSouthAsianEnglishWords(n: Long): String {
        if (n == 0L) return "Zero"
        if (n < 0L) return "Minus ${numberToSouthAsianEnglishWords(-n)}"
        val crore = n / 10_000_000L
        val lakh = (n / 100_000L) % 100L
        val thousand = (n / 1_000L) % 100L
        val rest = n % 1_000L
        return buildList {
            if (crore > 0) add("${numberToEnglishWords(crore)} Crore")
            if (lakh > 0) add("${numberToEnglishWords(lakh)} Lakh")
            if (thousand > 0) add("${numberToEnglishWords(thousand)} Thousand")
            if (rest > 0) add(numberToEnglishWords(rest))
        }.joinToString(" ")
    }

    private fun failure(message: String): Pair<JsonObject, String> =
        buildJsonObject {
            put("success", false)
            put("message", message)
        } to message
}
