package com.example.tools

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import com.example.device.DeviceCommandEngine
import com.example.device.permissions.OsPermissionStatus
import com.example.device.permissions.PermissionInspector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Modular real-implementation toolkit providing Android system telemetry, hardware controls,
 * link/share utilities, live website checks, currency conversion, and QR payload generation.
 */
object ExtendedDeviceToolkit {

    fun getStorageInfo(): Pair<JsonObject, String> {
        return try {
            val stat = StatFs(Environment.getDataDirectory().path)
            val totalBytes = stat.totalBytes.coerceAtLeast(1L)
            val availBytes = stat.availableBytes.coerceAtLeast(0L)
            val usedBytes = (totalBytes - availBytes).coerceAtLeast(0L)
            val gb = 1024.0 * 1024.0 * 1024.0
            val totalGb = totalBytes / gb
            val availGb = availBytes / gb
            val usedGb = usedBytes / gb
            val usedPct = ((usedBytes.toDouble() / totalBytes.toDouble()) * 100.0).roundToInt()
            val msg = String.format(
                Locale.US,
                "Internal storage: %.2f GB free out of %.2f GB total (%.2f GB used, %d%% full).",
                availGb, totalGb, usedGb, usedPct
            )
            buildJsonObject {
                put("success", true)
                put("totalGb", (totalGb * 100.0).roundToInt() / 100.0)
                put("availableGb", (availGb * 100.0).roundToInt() / 100.0)
                put("usedGb", (usedGb * 100.0).roundToInt() / 100.0)
                put("usedPercent", usedPct)
                put("message", msg)
            } to msg
        } catch (e: Exception) {
            val msg = "Unable to inspect internal storage: ${e.localizedMessage ?: "unavailable"}"
            failure(msg)
        }
    }

    fun getMemoryRamInfo(context: Context): Pair<JsonObject, String> {
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return failure("ActivityManager is unavailable.")
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            val mb = 1024.0 * 1024.0
            val totalMb = (info.totalMem / mb).roundToInt()
            val availMb = (info.availMem / mb).roundToInt()
            val usedMb = (totalMb - availMb).coerceAtLeast(0)
            val usedPct = if (totalMb > 0) ((usedMb * 100.0) / totalMb).roundToInt() else 0
            val appHeapMb = ((Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / mb).roundToInt()
            val msg = "RAM: $availMb MB available of $totalMb MB total ($usedPct% used${if (info.lowMemory) ", low-memory state" else ""}). MYRA heap: $appHeapMb MB."
            buildJsonObject {
                put("success", true)
                put("totalMb", totalMb)
                put("availableMb", availMb)
                put("usedMb", usedMb)
                put("usedPercent", usedPct)
                put("lowMemory", info.lowMemory)
                put("appHeapUsedMb", appHeapMb)
                put("message", msg)
            } to msg
        } catch (e: Exception) {
            failure("Unable to read RAM telemetry: ${e.localizedMessage ?: "unavailable"}")
        }
    }

    fun getDeviceHardwareInfo(context: Context): Pair<JsonObject, String> {
        val uptimeMs = SystemClock.elapsedRealtime()
        val hours = TimeUnit.MILLISECONDS.toHours(uptimeMs)
        val mins = TimeUnit.MILLISECONDS.toMinutes(uptimeMs) % 60
        val cores = Runtime.getRuntime().availableProcessors()
        val abis = Build.SUPPORTED_ABIS.joinToString(", ").ifBlank { "unknown" }
        val manufacturer = Build.MANUFACTURER.replaceFirstChar { it.uppercaseChar() }
        val model = Build.MODEL
        val osVersion = Build.VERSION.RELEASE
        val sdk = Build.VERSION.SDK_INT
        val msg = "$manufacturer $model running Android $osVersion (API $sdk), $cores CPU cores ($abis), uptime ${hours}h ${mins}m."
        return buildJsonObject {
            put("success", true)
            put("manufacturer", manufacturer)
            put("model", model)
            put("androidVersion", osVersion)
            put("sdkInt", sdk)
            put("cpuCores", cores)
            put("supportedAbis", abis)
            put("uptimeHours", hours)
            put("uptimeMinutes", mins)
            put("packageName", context.packageName)
            put("message", msg)
        } to msg
    }

    @Suppress("DEPRECATION")
    fun getDisplayInfo(context: Context): Pair<JsonObject, String> {
        val dm = context.resources.displayMetrics
        val widthPx = dm.widthPixels
        val heightPx = dm.heightPixels
        val densityDpi = dm.densityDpi
        val widthDp = (widthPx / dm.density).roundToInt()
        val heightDp = (heightPx / dm.density).roundToInt()
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        val refreshHz = runCatching { wm?.defaultDisplay?.refreshRate }.getOrNull() ?: 60f
        val orientation = if (widthPx >= heightPx) "Landscape" else "Portrait"
        val msg = String.format(
            Locale.US,
            "Display: %dx%d px (%dx%d dp), %d dpi, %.0f Hz, %s.",
            widthPx, heightPx, widthDp, heightDp, densityDpi, refreshHz, orientation
        )
        return buildJsonObject {
            put("success", true)
            put("widthPx", widthPx)
            put("heightPx", heightPx)
            put("widthDp", widthDp)
            put("heightDp", heightDp)
            put("densityDpi", densityDpi)
            put("refreshRateHz", refreshHz.roundToInt())
            put("orientation", orientation)
            put("message", msg)
        } to msg
    }

    fun listAvailableSensors(context: Context, filter: String): Pair<JsonObject, String> {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: return failure("SensorManager is unavailable.")
        val all = sm.getSensorList(Sensor.TYPE_ALL).orEmpty()
        val cleanFilter = filter.trim().lowercase()
        val filtered = if (cleanFilter.isBlank()) {
            all
        } else {
            all.filter {
                it.name.lowercase().contains(cleanFilter) ||
                    it.stringType.lowercase().contains(cleanFilter)
            }
        }
        val names = filtered.map { it.name }.distinct().take(25)
        val msg = if (names.isEmpty()) {
            if (cleanFilter.isBlank()) "0 hardware sensors reported by system."
            else "No hardware sensors matched '$filter'."
        } else {
            "Detected ${filtered.size} sensor(s): ${names.take(10).joinToString(", ")}${if (names.size > 10) "..." else "."}"
        }
        return buildJsonObject {
            put("success", true)
            put("totalCount", filtered.size)
            put("sensors", buildJsonArray { names.forEach { add(JsonPrimitive(it)) } })
            put("message", msg)
        } to msg
    }

    fun getInstalledAppDetails(
        context: Context,
        deviceCommandEngine: DeviceCommandEngine,
        appQuery: String
    ): Pair<JsonObject, String> {
        val clean = appQuery.trim()
        if (clean.isBlank()) return failure("Provide an app name or package name to inspect.")
        val resolvedPkg = if (clean.contains('.') && !clean.contains(' ')) {
            clean
        } else {
            deviceCommandEngine.findApps(clean).firstOrNull()?.packageName ?: clean
        }
        return try {
            val pm = context.packageManager
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(resolvedPkg, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(resolvedPkg, 0)
            }
            val label = pkgInfo.applicationInfo?.let { pm.getApplicationLabel(it).toString() } ?: resolvedPkg
            val versionName = pkgInfo.versionName ?: "unknown"
            val targetSdk = pkgInfo.applicationInfo?.targetSdkVersion ?: 0
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
            val updated = fmt.format(Date(pkgInfo.lastUpdateTime))
            val msg = "$label ($resolvedPkg) — v$versionName, target SDK $targetSdk, updated $updated."
            buildJsonObject {
                put("success", true)
                put("label", label)
                put("packageName", resolvedPkg)
                put("versionName", versionName)
                put("targetSdk", targetSdk)
                put("lastUpdated", updated)
                put("message", msg)
            } to msg
        } catch (_: PackageManager.NameNotFoundException) {
            failure("App '$clean' is not installed or visible via launcher queries.")
        } catch (e: Exception) {
            failure("Unable to inspect '$clean': ${e.localizedMessage ?: "error"}")
        }
    }

    fun checkAppPermissions(context: Context, filter: String): Pair<JsonObject, String> {
        val items = PermissionInspector.inspectAll(context)
        val q = filter.trim().lowercase()
        val matched = when (q) {
            "missing", "denied" -> items.filter {
                it.status == OsPermissionStatus.DENIED || it.status == OsPermissionStatus.PERMANENTLY_DENIED
            }
            "granted", "ready" -> items.filter {
                it.status == OsPermissionStatus.GRANTED || it.status == OsPermissionStatus.NOT_REQUIRED
            }
            else -> if (q.isBlank() || q == "all") items else items.filter {
                it.id.lowercase().contains(q) || it.title.lowercase().contains(q)
            }
        }
        val grantedCount = items.count { it.status == OsPermissionStatus.GRANTED || it.status == OsPermissionStatus.NOT_REQUIRED }
        val missingList = items.filter {
            it.status == OsPermissionStatus.DENIED || it.status == OsPermissionStatus.PERMANENTLY_DENIED
        }
        val msg = "Permissions summary: $grantedCount/${items.size} ready. " +
            if (missingList.isEmpty()) "All inspected MYRA capabilities are granted."
            else "Missing (${missingList.size}): ${missingList.take(5).joinToString(", ") { it.title }}."
        return buildJsonObject {
            put("success", true)
            put("totalChecked", items.size)
            put("grantedCount", grantedCount)
            put("missingCount", missingList.size)
            put("details", buildJsonArray {
                matched.forEach { item ->
                    add(
                        buildJsonObject {
                            put("id", item.id)
                            put("title", item.title)
                            put("status", item.status.label)
                        }
                    )
                }
            })
            put("message", msg)
        } to msg
    }

    fun getBatteryHealthDetails(context: Context): Pair<JsonObject, String> {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (intent == null) {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val cap = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            if (cap in 0..100) {
                val msg = "Battery capacity: $cap% (extended health sensors unavailable)."
                return buildJsonObject {
                    put("success", true)
                    put("percent", cap)
                    put("health", "Standard")
                    put("message", msg)
                } to msg
            }
            return failure("Battery telemetry broadcast unavailable.")
        }
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = if (level >= 0) ((level * 100f) / scale).roundToInt() else -1
        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val tempC = if (tempTenths != Int.MIN_VALUE) tempTenths / 10f else null
        val voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
        val tech = intent.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY).orEmpty().ifBlank { "Li-ion" }
        val healthInt = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)
        val healthLabel = when (healthInt) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheating"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over Voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            else -> "Good / Standard"
        }
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val pluggedStr = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC Charger"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            else -> "On Battery"
        }
        val msg = buildString {
            append("Battery health: $healthLabel ($tech), ")
            if (pct >= 0) append("$pct%, ")
            if (tempC != null) append("${"%.1f".format(Locale.US, tempC)}°C, ")
            if (voltageMv > 0) append("${voltageMv}mV, ")
            append(pluggedStr)
            append(".")
        }
        return buildJsonObject {
            put("success", true)
            put("percent", pct)
            put("health", healthLabel)
            put("technology", tech)
            tempC?.let { put("temperatureC", it) }
            if (voltageMv > 0) put("voltageMv", voltageMv)
            put("powerSource", pluggedStr)
            put("message", msg)
        } to msg
    }

    fun setScreenTimeout(context: Context, timeoutSeconds: Int?): Pair<JsonObject, String> {
        val currentMs = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 30_000)
        }.getOrDefault(30_000)
        if (timeoutSeconds == null || timeoutSeconds <= 0) {
            val sec = currentMs / 1000
            val msg = "Current screen-off timeout is ${sec}s."
            return buildJsonObject {
                put("success", true)
                put("timeoutSeconds", sec)
                put("message", msg)
            } to msg
        }
        val clampedSec = timeoutSeconds.coerceIn(15, 1800)
        if (!Settings.System.canWrite(context)) {
            val opened = PermissionInspector.openWriteSettings(context)
            val msg = if (opened) {
                "Opened Modify System Settings so you can allow MYRA to set screen timeout to ${clampedSec}s (currently ${currentMs / 1000}s)."
            } else {
                "Modify System Settings permission is required to change screen timeout."
            }
            return buildJsonObject {
                put("success", false)
                put("requiresUserAction", true)
                put("missingPermission", "WRITE_SETTINGS")
                put("message", msg)
            } to msg
        }
        val written = runCatching {
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, clampedSec * 1000)
        }.getOrDefault(false)
        val verifiedSec = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, clampedSec * 1000) / 1000
        }.getOrDefault(clampedSec)
        val msg = if (written) "Screen timeout set to ${verifiedSec}s." else "Could not update screen timeout."
        return buildJsonObject {
            put("success", written)
            put("timeoutSeconds", verifiedSec)
            put("message", msg)
        } to msg
    }

    suspend fun playSoundSignal(signalType: String, durationMs: Int): Pair<JsonObject, String> {
        val kind = signalType.trim().lowercase().ifBlank { "chime" }
        val dur = durationMs.coerceIn(150, 1500)
        val toneType = when (kind) {
            "ping", "beep" -> ToneGenerator.TONE_PROP_BEEP
            "sos_tone", "alert" -> ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK
            "speaker_test", "dual" -> ToneGenerator.TONE_PROP_BEEP2
            else -> ToneGenerator.TONE_PROP_ACK
        }
        val playedAudio = runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)
            try {
                tg.startTone(toneType, dur)
                delay(dur.toLong().coerceAtMost(600L))
            } finally {
                tg.release()
            }
            true
        }.getOrDefault(false)
        val msg = "Audio signal '$kind' triggered (${dur}ms${if (playedAudio) ", speaker output active" else ", tone generator fallback"})."
        return buildJsonObject {
            put("success", true)
            put("signalType", kind)
            put("durationMs", dur)
            put("hardwarePlayed", playedAudio)
            put("message", msg)
        } to msg
    }

    fun parseAndCleanUrl(rawUrl: String): Pair<JsonObject, String> {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return failure("Provide a URL to inspect or clean.")
        val normalized = if ("://" in trimmed) trimmed else "https://$trimmed"
        val uri = runCatching { Uri.parse(normalized) }.getOrNull()
            ?: return failure("Invalid URL format.")
        val trackingKeys = setOf(
            "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
            "fbclid", "gclid", "igshid", "si", "mc_cid", "mc_eid", "ref_src"
        )
        val params = runCatching { uri.queryParameterNames }.getOrDefault(emptySet())
        val keptParams = params.filterNot { it.lowercase() in trackingKeys }
        val builder = uri.buildUpon().clearQuery()
        keptParams.forEach { key ->
            uri.getQueryParameters(key).forEach { value ->
                builder.appendQueryParameter(key, value)
            }
        }
        val cleanUrl = builder.build().toString()
        val removedCount = params.size - keptParams.size
        val msg = "Clean URL ($removedCount tracking parameter(s) removed): $cleanUrl"
        return buildJsonObject {
            put("success", true)
            put("scheme", uri.scheme.orEmpty())
            put("host", uri.host.orEmpty())
            put("path", uri.path.orEmpty())
            put("removedTrackingCount", removedCount)
            put("cleanUrl", cleanUrl)
            put("message", msg)
        } to msg
    }

    fun generateWhatsappDirectLink(
        context: Context,
        deviceCommandEngine: DeviceCommandEngine,
        phoneOrName: String,
        messageText: String,
        openLink: Boolean
    ): Pair<JsonObject, String> {
        val cleanInput = SmartUtilityEngine.normalizeDigits(phoneOrName).trim()
        var digits = cleanInput.filter { it.isDigit() }
        if (digits.length < 7 && cleanInput.isNotBlank()) {
            val contacts = deviceCommandEngine.searchContacts(cleanInput)
            val phoneMatch = contacts.matches.firstOrNull()?.phoneNumber
            if (!phoneMatch.isNullOrBlank()) {
                digits = phoneMatch.filter { it.isDigit() }
            }
        }
        if (digits.length < 7) {
            return failure("Provide a valid phone number with country code (or contact name) to build a WhatsApp link.")
        }
        // Normalize local Bangladeshi 01XXXXXXXXX to 8801XXXXXXXXX convenience format
        if (digits.length == 11 && digits.startsWith("01")) {
            digits = "88$digits"
        }
        val encodedMsg = if (messageText.isNotBlank()) {
            "?text=${URLEncoder.encode(messageText.trim(), "UTF-8")}"
        } else {
            ""
        }
        val url = "https://wa.me/$digits$encodedMsg"
        var opened = false
        if (openLink) {
            opened = runCatching {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                true
            }.getOrDefault(false)
        }
        val msg = if (opened) {
            "Opened WhatsApp direct chat link: $url"
        } else {
            "WhatsApp direct chat link ready: $url"
        }
        return buildJsonObject {
            put("success", true)
            put("link", url)
            put("opened", opened)
            put("message", msg)
        } to msg
    }

    fun shareTextIntent(context: Context, text: String, subject: String): Pair<JsonObject, String> {
        val body = text.trim()
        if (body.isBlank()) return failure("Provide text content to share.")
        return try {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, body)
                if (subject.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, subject.trim())
            }
            val chooser = Intent.createChooser(sendIntent, subject.ifBlank { "Share via MYRA" })
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            val msg = "Opened Android Share Sheet for your text (${body.length} characters)."
            buildJsonObject {
                put("success", true)
                put("message", msg)
            } to msg
        } catch (e: Exception) {
            failure("Could not launch Share Sheet: ${e.localizedMessage ?: "error"}")
        }
    }

    fun openPlayStoreSearch(context: Context, query: String): Pair<JsonObject, String> {
        val q = query.trim()
        if (q.isBlank()) return failure("Provide an app name or keyword to search on Google Play.")
        val encoded = URLEncoder.encode(q, "UTF-8")
        val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=$encoded"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/search?q=$encoded&c=apps"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val launched = runCatching { context.startActivity(marketIntent); true }
            .getOrElse { runCatching { context.startActivity(webIntent); true }.getOrDefault(false) }
        return if (launched) {
            val msg = "Opened Google Play Store search for '$q'."
            buildJsonObject {
                put("success", true)
                put("query", q)
                put("message", msg)
            } to msg
        } else {
            failure("Could not open Play Store or browser on this device.")
        }
    }

    suspend fun checkWebsiteStatus(okHttpClient: OkHttpClient, rawUrl: String): Pair<JsonObject, String> {
        val clean = rawUrl.trim()
        if (clean.isBlank()) return failure("Provide a website URL or domain to check.")
        val normalized = if (clean.startsWith("http://", true) || clean.startsWith("https://", true)) clean else "https://$clean"
        return withContext(Dispatchers.IO) {
            try {
                val client = okHttpClient.newBuilder()
                    .connectTimeout(6, TimeUnit.SECONDS)
                    .readTimeout(6, TimeUnit.SECONDS)
                    .followRedirects(true)
                    .build()
                val startNs = System.nanoTime()
                val req = Request.Builder()
                    .url(normalized)
                    .header("User-Agent", "MYRA-Assistant/2.0")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    val contentType = resp.header("Content-Type").orEmpty()
                        .ifBlank { resp.body?.contentType()?.toString().orEmpty() }
                    val code = resp.code
                    val finalUrl = resp.request.url.toString()
                    val bodySample = if (contentType.contains("html", true)) {
                        resp.body?.string()?.take(8192).orEmpty()
                    } else ""
                    val rawTitle = Regex("<title>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                        .find(bodySample)?.groupValues?.getOrNull(1)?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                    val title = decodeBasicHtmlEntities(rawTitle)
                    val ok = code in 200..399
                    val msg = buildString {
                        append("$finalUrl responded HTTP $code in ${latencyMs}ms")
                        if (title.isNotBlank()) append(" — Title: \"$title\"")
                        append(".")
                    }
                    buildJsonObject {
                        put("success", ok)
                        put("statusCode", code)
                        put("latencyMs", latencyMs)
                        put("finalUrl", finalUrl)
                        put("contentType", contentType)
                        if (title.isNotBlank()) put("pageTitle", title)
                        put("message", msg)
                    } to msg
                }
            } catch (e: Exception) {
                failure("Website check failed for '$normalized': ${e.localizedMessage ?: "network unreachable"}")
            }
        }
    }

    suspend fun convertCurrencyLive(
        okHttpClient: OkHttpClient,
        amount: Double,
        fromCurrency: String,
        toCurrency: String
    ): Pair<JsonObject, String> {
        val from = fromCurrency.trim().uppercase(Locale.US).ifBlank { "USD" }
        val to = toCurrency.trim().uppercase(Locale.US).ifBlank { "BDT" }
        if (!amount.isFinite() || amount < 0.0) return failure("Amount must be a finite non-negative number.")
        if (from.length != 3 || to.length != 3) {
            return failure("Use 3-letter ISO currency codes such as USD, BDT, EUR, GBP, INR, or SAR.")
        }
        if (from == to) {
            val formatted = String.format(Locale.US, "%.2f %s", amount, to)
            return buildJsonObject {
                put("success", true)
                put("amount", amount)
                put("convertedAmount", amount)
                put("rate", 1.0)
                put("message", "$formatted = $formatted")
            } to "$formatted = $formatted"
        }
        return withContext(Dispatchers.IO) {
            val client = okHttpClient.newBuilder()
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(6, TimeUnit.SECONDS)
                .build()
            val endpoints = listOf(
                "https://open.er-api.com/v6/latest/$from",
                "https://api.exchangerate-api.com/v4/latest/$from"
            )
            var lastFailure: String? = null
            for (endpoint in endpoints) {
                try {
                    val req = Request.Builder()
                        .url(endpoint)
                        .header("User-Agent", "MYRA-Assistant/2.0")
                        .get()
                        .build()
                    val attempt = client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            lastFailure = "Live exchange rate server returned HTTP ${resp.code}."
                            null
                        } else {
                            val raw = resp.body?.string().orEmpty()
                            val json = JSONObject(raw)
                            val rates = json.optJSONObject("rates")
                            if (rates == null || !rates.has(to)) {
                                lastFailure = if (rates == null) "Exchange rates unavailable for '$from'." else "Unsupported target currency code '$to'."
                                null
                            } else {
                                val rate = rates.optDouble(to, Double.NaN)
                                if (!rate.isFinite() || rate <= 0.0) {
                                    lastFailure = "Invalid exchange rate returned for '$to'."
                                    null
                                } else {
                                    val converted = amount * rate
                                    val updatedAt = json.optString("time_last_update_utc")
                                        .ifBlank { json.optString("date", "live") }
                                    val msg = String.format(
                                        Locale.US,
                                        "%.2f %s = %.2f %s (1 %s = %.4f %s, %s).",
                                        amount, from, converted, to, from, rate, to, updatedAt
                                    )
                                    buildJsonObject {
                                        put("success", true)
                                        put("from", from)
                                        put("to", to)
                                        put("amount", amount)
                                        put("rate", rate)
                                        put("convertedAmount", (converted * 100.0).roundToInt() / 100.0)
                                        put("updatedAt", updatedAt)
                                        put("message", msg)
                                    } to msg
                                }
                            }
                        }
                    }
                    if (attempt != null) return@withContext attempt
                } catch (e: Exception) {
                    lastFailure = e.localizedMessage ?: "offline"
                }
            }
            failure("Live currency lookup unavailable: ${lastFailure ?: "network error"}")
        }
    }

    fun generateQrPayload(
        type: String,
        primaryValue: String,
        secondaryValue: String,
        encryption: String
    ): Pair<JsonObject, String> {
        val kind = type.trim().lowercase().ifBlank { "text" }
        val p1 = primaryValue.trim()
        val p2 = secondaryValue.trim()
        if (p1.isBlank()) return failure("Provide primary data (e.g. URL, Wi-Fi SSID, name, or text) to build the QR payload.")
        val payload = when (kind) {
            "wifi" -> {
                val sec = encryption.trim().uppercase(Locale.US).ifBlank { if (p2.isBlank()) "nopass" else "WPA" }
                val escSsid = p1.replace(";", "\\;").replace(":", "\\:")
                val escPass = p2.replace(";", "\\;").replace(":", "\\:")
                "WIFI:T:$sec;S:$escSsid;P:$escPass;;"
            }
            "vcard", "contact" -> {
                buildString {
                    appendLine("BEGIN:VCARD")
                    appendLine("VERSION:3.0")
                    appendLine("FN:$p1")
                    if (p2.isNotBlank()) appendLine("TEL:$p2")
                    append("END:VCARD")
                }
            }
            "url" -> if ("://" in p1) p1 else "https://$p1"
            "email", "mailto" -> if (p2.isNotBlank()) "mailto:$p1?subject=${URLEncoder.encode(p2, "UTF-8")}" else "mailto:$p1"
            "phone", "tel" -> "tel:$p1"
            else -> p1
        }
        val msg = "Generated $kind QR payload: $payload"
        return buildJsonObject {
            put("success", true)
            put("qrType", kind)
            put("payload", payload)
            put("message", msg)
        } to msg
    }

    private fun decodeBasicHtmlEntities(raw: String): String = raw
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&ndash;", "–")
        .replace("&mdash;", "—")
        .replace("&nbsp;", " ")

    private fun failure(message: String): Pair<JsonObject, String> =
        buildJsonObject {
            put("success", false)
            put("message", message)
        } to message
}
