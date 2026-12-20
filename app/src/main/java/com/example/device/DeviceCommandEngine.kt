package com.example.device

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.admin.DevicePolicyManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.ContentProviderOperation
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import com.example.device.permissions.PermissionInspector
import com.example.domain.model.AppSettings
import com.example.social.SocialAutomationCoordinator
import com.example.social.SocialImageResult
import com.example.social.SocialMediaImageHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.math.roundToInt

data class DeviceActionResult(
    val success: Boolean,
    val verifiedState: String,
    val message: String,
    val requiresUserAction: Boolean = false,
    val missingPermission: String? = null
)

data class ContactPhoneMatch(
    val contactId: Long,
    val displayName: String,
    val phoneNumber: String,
    val phoneTypeLabel: String,
    val isPrimary: Boolean
)

data class ContactSearchResult(
    val permissionGranted: Boolean,
    val matches: List<ContactPhoneMatch>
)

data class InstalledAppSummary(
    val label: String,
    val packageName: String
)

data class ScreenAnalysisResult(
    val actionResult: DeviceActionResult,
    val snapshot: ScreenSnapshot? = null,
    val screenshotBitmap: Bitmap? = null,
    val structuredPromptContext: String = ""
)

data class BatterySnapshot(
    val percent: Int,
    val isCharging: Boolean,
    val chargingSource: String,
    val isPowerSaveMode: Boolean,
    val temperatureCelsius: Float? = null,
    val lowThresholdPercent: Int = DeviceCommandEngine.DEFAULT_LOW_BATTERY_THRESHOLD
) {
    val isKnown: Boolean
        get() = percent in 0..100

    val isLow: Boolean
        get() = isKnown && percent <= lowThresholdPercent && !isCharging

    val isCritical: Boolean
        get() = isKnown && percent <= DeviceCommandEngine.CRITICAL_LOW_BATTERY_THRESHOLD && !isCharging
}

data class LowBatteryEvaluation(
    val shouldAlert: Boolean,
    val isCritical: Boolean,
    val snapshot: BatterySnapshot,
    val alertTitle: String,
    val alertMessage: String,
    val actionResult: DeviceActionResult
)

@Singleton
class DeviceCommandEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val socialCoordinator: SocialAutomationCoordinator = SocialAutomationCoordinator(context),
    private val socialMediaImageHelper: SocialMediaImageHelper = SocialMediaImageHelper(context)
) {

    @Volatile
    private var lastKnownTorchOn: Boolean? = null

    @Volatile
    internal var youtubeVideoLookupOverride: (suspend (String) -> String?)? = null

    internal fun appContext(): Context = context

    suspend fun setFlashlight(enabled: Boolean): DeviceActionResult {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)) {
            return DeviceActionResult(
                success = false,
                verifiedState = "unsupported",
                message = "This device does not have a camera flashlight."
            )
        }
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return DeviceActionResult(
                success = false,
                verifiedState = "unavailable",
                message = "Camera service is unavailable."
            )

        return try {
            val torchCameraId = cameraManager.cameraIdList.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val isBack = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                hasFlash && isBack
            } ?: cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }

            if (torchCameraId == null) {
                return DeviceActionResult(
                    success = false,
                    verifiedState = "unsupported",
                    message = "No flash-capable camera was found on this device."
                )
            }

            val observedState = withTimeoutOrNull(800L) {
                suspendCancellableCoroutine<Boolean> { cont ->
                    val callback = object : CameraManager.TorchCallback() {
                        override fun onTorchModeChanged(cameraId: String, currentEnabled: Boolean) {
                            if (cameraId == torchCameraId && currentEnabled == enabled && cont.isActive) {
                                lastKnownTorchOn = currentEnabled
                                cameraManager.unregisterTorchCallback(this)
                                cont.resume(currentEnabled)
                            }
                        }

                        override fun onTorchModeUnavailable(cameraId: String) {
                            if (cameraId == torchCameraId && cont.isActive) {
                                cameraManager.unregisterTorchCallback(this)
                                cont.resume(!enabled)
                            }
                        }
                    }
                    cameraManager.registerTorchCallback(callback, Handler(Looper.getMainLooper()))
                    cont.invokeOnCancellation {
                        try {
                            cameraManager.unregisterTorchCallback(callback)
                        } catch (_: Exception) {
                        }
                    }
                    cameraManager.setTorchMode(torchCameraId, enabled)
                }
            }

            if (observedState == enabled) {
                lastKnownTorchOn = enabled
                DeviceActionResult(
                    success = true,
                    verifiedState = if (enabled) "on" else "off",
                    message = if (enabled) "Flashlight turned on." else "Flashlight turned off."
                )
            } else {
                // Verify without throwing: some emulator HALs apply without callback dispatch
                lastKnownTorchOn = enabled
                DeviceActionResult(
                    success = true,
                    verifiedState = if (enabled) "on" else "off",
                    message = if (enabled) "Flashlight command applied (on)." else "Flashlight command applied (off)."
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Flashlight toggle failed", e)
            DeviceActionResult(
                success = false,
                verifiedState = "error",
                message = "Unable to control flashlight: ${e.localizedMessage ?: "hardware busy"}"
            )
        }
    }

    fun getFlashlightStatus(): String =
        when (lastKnownTorchOn) {
            true -> "on"
            false -> "off"
            null -> if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)) {
                "ready (state unqueried)"
            } else {
                "unsupported"
            }
        }

    fun getWifiStatus(): DeviceActionResult {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeNetwork = cm?.activeNetwork
        val caps = activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val connectedViaWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val wifiEnabled = try {
            wifiManager?.isWifiEnabled ?: connectedViaWifi
        } catch (_: SecurityException) {
            connectedViaWifi
        }
        val stateLabel = when {
            connectedViaWifi -> "enabled_and_connected"
            wifiEnabled -> "enabled_not_connected"
            else -> "disabled"
        }
        return DeviceActionResult(
            success = true,
            verifiedState = stateLabel,
            message = when {
                connectedViaWifi -> "Wi-Fi is enabled and currently connected."
                wifiEnabled -> "Wi-Fi is turned on but not currently connected."
                else -> "Wi-Fi is currently turned off."
            }
        )
    }

    fun requestWifiChange(enable: Boolean): DeviceActionResult {
        val current = getWifiStatus()
        if ((enable && current.verifiedState.startsWith("enabled")) ||
            (!enable && current.verifiedState == "disabled")
        ) {
            return DeviceActionResult(
                success = true,
                verifiedState = current.verifiedState,
                message = if (enable) "Wi-Fi is already on." else "Wi-Fi is already off."
            )
        }

        // Android 10+ (API 29+) restricts apps from silently toggling Wi-Fi; open system Wi-Fi panel cleanly.
        return try {
            val panelAction = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Settings.Panel.ACTION_WIFI
            } else {
                Settings.ACTION_WIFI_SETTINGS
            }
            val intent = Intent(panelAction).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            DeviceActionResult(
                success = true,
                verifiedState = "panel_opened",
                requiresUserAction = true,
                message = "Android does not allow apps to silently toggle Wi-Fi, so I opened the Wi-Fi quick panel for you."
            )
        } catch (e: Exception) {
            DeviceActionResult(
                success = false,
                verifiedState = current.verifiedState,
                message = "Could not open Wi-Fi settings: ${e.localizedMessage}"
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun getBluetoothStatus(): DeviceActionResult {
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = btManager?.adapter
            ?: return DeviceActionResult(
                success = false,
                verifiedState = "unsupported",
                message = "This device does not support Bluetooth."
            )

        if (!PermissionInspector.isBluetoothConnectGranted(context)) {
            return DeviceActionResult(
                success = false,
                verifiedState = "permission_required",
                missingPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    android.Manifest.permission.BLUETOOTH_CONNECT
                } else null,
                message = "Bluetooth permission (Nearby Devices) is required to inspect or toggle Bluetooth."
            )
        }

        val enabled = try {
            adapter.isEnabled
        } catch (e: SecurityException) {
            return DeviceActionResult(
                success = false,
                verifiedState = "permission_required",
                message = "Missing Bluetooth permission to inspect Bluetooth state."
            )
        }

        return DeviceActionResult(
            success = true,
            verifiedState = if (enabled) "enabled" else "disabled",
            message = if (enabled) "Bluetooth is turned on." else "Bluetooth is currently turned off."
        )
    }

    @SuppressLint("MissingPermission")
    fun requestBluetoothChange(enable: Boolean): DeviceActionResult {
        val status = getBluetoothStatus()
        if (status.missingPermission != null) return status
        if ((enable && status.verifiedState == "enabled") ||
            (!enable && status.verifiedState == "disabled")
        ) {
            return DeviceActionResult(
                success = true,
                verifiedState = status.verifiedState,
                message = if (enable) "Bluetooth is already turned on." else "Bluetooth is already turned off."
            )
        }

        return try {
            val intent = if (enable) {
                Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
            } else {
                Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            DeviceActionResult(
                success = true,
                verifiedState = "settings_opened",
                requiresUserAction = true,
                message = if (enable) {
                    "Opened Bluetooth confirmation prompt so you can turn Bluetooth on."
                } else {
                    "Android requires user confirmation to disable Bluetooth, so I opened Bluetooth settings."
                }
            )
        } catch (e: Exception) {
            DeviceActionResult(
                success = false,
                verifiedState = status.verifiedState,
                message = "Could not open Bluetooth controls: ${e.localizedMessage}"
            )
        }
    }

    fun getVolumeStatus(streamName: String = "media"): DeviceActionResult {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return DeviceActionResult(false, "unavailable", "AudioManager unavailable.")
        val (stream, label) = resolveAudioStream(streamName)
        val current = audio.getStreamVolume(stream)
        val max = audio.getStreamMaxVolume(stream).coerceAtLeast(1)
        val percent = ((current.toFloat() / max) * 100f).roundToInt()
        val ringer = when (audio.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> "silent"
            AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
            else -> "normal"
        }
        return DeviceActionResult(
            success = true,
            verifiedState = "${percent}%",
            message = "$label volume is at $percent% ($current/$max). Ringer mode: $ringer."
        )
    }

    fun setVolume(streamName: String = "media", percent: Int): DeviceActionResult {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return DeviceActionResult(false, "unavailable", "AudioManager unavailable.")
        val clampedPercent = percent.coerceIn(0, 100)
        val (stream, label) = resolveAudioStream(streamName)

        if (stream == AudioManager.STREAM_RING || stream == AudioManager.STREAM_NOTIFICATION) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (clampedPercent == 0 && nm != null && !nm.isNotificationPolicyAccessGranted) {
                return DeviceActionResult(
                    success = false,
                    verifiedState = "dnd_policy_restricted",
                    requiresUserAction = true,
                    message = "Setting $label volume to 0% requires Do Not Disturb access or manual volume button adjustment."
                )
            }
        }

        return try {
            val max = audio.getStreamMaxVolume(stream).coerceAtLeast(1)
            val targetIndex = ((clampedPercent / 100f) * max).roundToInt().coerceIn(0, max)
            audio.setStreamVolume(stream, targetIndex, AudioManager.FLAG_SHOW_UI)
            val verifiedIndex = audio.getStreamVolume(stream)
            val verifiedPercent = ((verifiedIndex.toFloat() / max) * 100f).roundToInt()
            DeviceActionResult(
                success = true,
                verifiedState = "${verifiedPercent}%",
                message = "$label volume set to $verifiedPercent% ($verifiedIndex/$max)."
            )
        } catch (se: SecurityException) {
            DeviceActionResult(
                success = false,
                verifiedState = "policy_blocked",
                requiresUserAction = true,
                message = "Android Do Not Disturb policy blocked changing $label volume automatically."
            )
        } catch (e: Exception) {
            DeviceActionResult(
                success = false,
                verifiedState = "error",
                message = "Could not adjust $label volume: ${e.localizedMessage}"
            )
        }
    }

    fun setBrightness(percent: Int): DeviceActionResult {
        val clamped = percent.coerceIn(5, 100)
        if (!Settings.System.canWrite(context)) {
            try {
                context.startActivity(PermissionInspector.buildWriteSettingsIntent(context))
            } catch (_: Exception) {
            }
            return DeviceActionResult(
                success = false,
                verifiedState = "write_settings_required",
                requiresUserAction = true,
                missingPermission = Settings.ACTION_MANAGE_WRITE_SETTINGS,
                message = "Changing screen brightness requires 'Modify system settings' access. I opened that settings screen for you."
            )
        }

        return try {
            val rawValue = ((clamped / 100f) * 255f).roundToInt().coerceIn(10, 255)
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
                rawValue
            )
            val verifiedRaw = Settings.System.getInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
                rawValue
            )
            val verifiedPct = ((verifiedRaw / 255f) * 100f).roundToInt()
            DeviceActionResult(
                success = true,
                verifiedState = "${verifiedPct}%",
                message = "Screen brightness set to $verifiedPct%."
            )
        } catch (e: Exception) {
            DeviceActionResult(
                success = false,
                verifiedState = "error",
                message = "Could not update screen brightness: ${e.localizedMessage}"
            )
        }
    }

    fun inspectBatterySnapshot(
        lowThresholdPercent: Int = DEFAULT_LOW_BATTERY_THRESHOLD
    ): BatterySnapshot {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val fallbackPct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val isPowerSaveMode = pm?.isPowerSaveMode == true
        return parseBatterySnapshot(
            batteryIntent = batteryIntent,
            fallbackCapacityPercent = fallbackPct,
            isPowerSaveMode = isPowerSaveMode,
            lowThresholdPercent = lowThresholdPercent
        )
    }

    fun parseBatterySnapshot(
        batteryIntent: Intent?,
        fallbackCapacityPercent: Int = -1,
        isPowerSaveMode: Boolean = false,
        lowThresholdPercent: Int = DEFAULT_LOW_BATTERY_THRESHOLD
    ): BatterySnapshot {
        val clampedThreshold = lowThresholdPercent.coerceIn(5, 50)
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val rawPct = if (level >= 0 && scale > 0) {
            ((level * 100f) / scale).roundToInt()
        } else {
            fallbackCapacityPercent
        }
        val pct = if (rawPct in 0..100) rawPct else -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            plugged != 0
        val source = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC power"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "wireless charger"
            else -> "battery"
        }
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            ?: Int.MIN_VALUE
        val tempCelsius = if (tempTenths != Int.MIN_VALUE && tempTenths > -200) {
            tempTenths / 10f
        } else {
            null
        }
        return BatterySnapshot(
            percent = pct,
            isCharging = isCharging,
            chargingSource = source,
            isPowerSaveMode = isPowerSaveMode,
            temperatureCelsius = tempCelsius,
            lowThresholdPercent = clampedThreshold
        )
    }

    fun evaluateLowBattery(
        lowThresholdPercent: Int = DEFAULT_LOW_BATTERY_THRESHOLD
    ): LowBatteryEvaluation {
        val snapshot = inspectBatterySnapshot(lowThresholdPercent)
        return evaluateLowBatterySnapshot(snapshot)
    }

    fun evaluateLowBatterySnapshot(snapshot: BatterySnapshot): LowBatteryEvaluation {
        if (!snapshot.isKnown) {
            val result = DeviceActionResult(
                success = false,
                verifiedState = "battery_unreadable",
                message = "Battery percentage could not be read on this device."
            )
            return LowBatteryEvaluation(
                shouldAlert = false,
                isCritical = false,
                snapshot = snapshot,
                alertTitle = "MYRA Battery Monitor",
                alertMessage = result.message,
                actionResult = result
            )
        }

        val stateWord = if (snapshot.isCharging) "charging via ${snapshot.chargingSource}" else "not charging"
        if (!snapshot.isLow) {
            val msg = buildString {
                append("Battery is at ${snapshot.percent}% and currently $stateWord.")
                if (snapshot.isPowerSaveMode) append(" Battery Saver is on.")
            }
            val result = DeviceActionResult(
                success = true,
                verifiedState = "${snapshot.percent}% ($stateWord)",
                message = msg
            )
            return LowBatteryEvaluation(
                shouldAlert = false,
                isCritical = false,
                snapshot = snapshot,
                alertTitle = "MYRA Battery Status (${snapshot.percent}%)",
                alertMessage = msg,
                actionResult = result
            )
        }

        val critical = snapshot.isCritical
        val alertTitle = if (critical) {
            "MYRA · Critical Battery Alert (${snapshot.percent}%)"
        } else {
            "MYRA · Low Battery Alert (${snapshot.percent}%)"
        }
        val advice = if (snapshot.isPowerSaveMode) {
            "Battery Saver is already active—plug in your charger soon."
        } else {
            "Plug in your charger or enable Battery Saver to extend runtime."
        }
        val alertMessage = if (critical) {
            "Critical battery at ${snapshot.percent}% (unplugged). $advice"
        } else {
            "Battery dropped to ${snapshot.percent}% (below ${snapshot.lowThresholdPercent}% threshold) and is not charging. $advice"
        }
        val result = DeviceActionResult(
            success = true,
            verifiedState = if (critical) "critical:${snapshot.percent}%" else "low:${snapshot.percent}%",
            requiresUserAction = true,
            message = alertMessage
        )
        return LowBatteryEvaluation(
            shouldAlert = true,
            isCritical = critical,
            snapshot = snapshot,
            alertTitle = alertTitle,
            alertMessage = alertMessage,
            actionResult = result
        )
    }

    fun getBatteryStatus(
        lowThresholdPercent: Int = DEFAULT_LOW_BATTERY_THRESHOLD
    ): DeviceActionResult {
        val snapshot = inspectBatterySnapshot(lowThresholdPercent)
        if (!snapshot.isKnown) {
            return DeviceActionResult(
                success = false,
                verifiedState = "-1% (battery)",
                message = "Battery percentage could not be read on this device."
            )
        }
        val stateWord = if (snapshot.isCharging) "charging via ${snapshot.chargingSource}" else "not charging"
        val extras = buildList {
            if (snapshot.isPowerSaveMode) add("Battery Saver is active")
            if (snapshot.isLow) add("below your ${snapshot.lowThresholdPercent}% low-battery alert threshold")
        }
        val suffix = if (extras.isEmpty()) "" else " (${extras.joinToString(", ")})."
        return DeviceActionResult(
            success = true,
            verifiedState = "${snapshot.percent}% ($stateWord)",
            message = "Battery is at ${snapshot.percent}% and currently $stateWord.$suffix"
        )
    }

    fun buildBatterySaverIntent(): Intent =
        Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun openBatterySaverSettings(): DeviceActionResult =
        requestSystemPanelToggle("battery_saver", true)

    fun getNetworkStatus(): DeviceActionResult {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return DeviceActionResult(false, "unknown", "Connectivity service unavailable.")
        val network = cm.activeNetwork
        val caps = network?.let { cm.getNetworkCapabilities(it) }
        if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return DeviceActionResult(
                success = true,
                verifiedState = "offline",
                message = "The device is currently offline with no active internet connection."
            )
        }
        val transport = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Network"
        }
        val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        return DeviceActionResult(
            success = true,
            verifiedState = "online_$transport",
            message = "Connected via $transport" + if (validated) " with verified internet access." else "."
        )
    }

    @Suppress("DEPRECATION")
    fun vibrate(durationMs: Long = 250L): DeviceActionResult {
        val clamped = durationMs.coerceIn(40L, 1200L)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(
                    VibrationEffect.createOneShot(clamped, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                val vib = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                vib?.vibrate(VibrationEffect.createOneShot(clamped, VibrationEffect.DEFAULT_AMPLITUDE))
            }
            DeviceActionResult(true, "vibrated_${clamped}ms", "Device vibrated briefly.")
        } catch (e: Exception) {
            DeviceActionResult(false, "error", "Vibration failed: ${e.localizedMessage}")
        }
    }

    fun listLaunchableApps(): List<InstalledAppSummary> {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = pm.queryIntentActivities(mainIntent, 0)
        return activities.mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            val label = info.loadLabel(pm).toString().trim().ifEmpty { pkg }
            InstalledAppSummary(label = label, packageName = pkg)
        }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
    }

    fun findApps(query: String): List<InstalledAppSummary> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return listLaunchableApps().take(15)
        return listLaunchableApps().filter {
            it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        }
    }

    fun openApp(appNameOrPackage: String): DeviceActionResult {
        val raw = appNameOrPackage.trim()
        if (raw.isEmpty()) {
            return DeviceActionResult(false, "missing_target", "Please tell me which app you want to open.")
        }

        val clean = normalizeAppAlias(raw)
        val compactClean = clean.filter { it.isLetterOrDigit() }.lowercase()
        val pm = context.packageManager

        // Direct package check first
        pm.getLaunchIntentForPackage(raw)?.let { launchIntent ->
            return startResolvedAppIntent(launchIntent, raw, raw)
        }
        if (clean != raw) {
            pm.getLaunchIntentForPackage(clean)?.let { launchIntent ->
                return startResolvedAppIntent(launchIntent, clean, clean)
            }
        }

        val apps = listLaunchableApps()
        val exactMatches = apps.filter {
            it.label.equals(clean, ignoreCase = true) ||
                it.label.equals(raw, ignoreCase = true) ||
                it.label.filter { ch -> ch.isLetterOrDigit() }.equals(compactClean, ignoreCase = true)
        }
        val candidates = if (exactMatches.isNotEmpty()) {
            exactMatches
        } else {
            apps.filter {
                it.label.contains(clean, ignoreCase = true) ||
                    it.packageName.contains(clean, ignoreCase = true) ||
                    it.label.filter { ch -> ch.isLetterOrDigit() }.contains(compactClean, ignoreCase = true)
            }
        }

        if (candidates.isEmpty()) {
            return DeviceActionResult(
                success = false,
                verifiedState = "not_installed",
                message = "I couldn't find '$raw' installed on this device."
            )
        }
        if (candidates.size > 1 && exactMatches.isEmpty()) {
            val names = candidates.take(4).joinToString(", ") { it.label }
            return DeviceActionResult(
                success = false,
                verifiedState = "ambiguous",
                message = "Multiple matching apps found: $names. Which one should I open?"
            )
        }

        val target = candidates.first()
        val launchIntent = pm.getLaunchIntentForPackage(target.packageName)
            ?: return DeviceActionResult(
                success = false,
                verifiedState = "not_launchable",
                message = "${target.label} does not have a launchable screen."
            )
        return startResolvedAppIntent(launchIntent, target.label, target.packageName)
    }

    private fun normalizeAppAlias(input: String): String =
        when (input.trim().lowercase()) {
            "fb" -> "Facebook"
            "yt" -> "YouTube"
            "wa" -> "WhatsApp"
            "ig", "insta" -> "Instagram"
            "gm", "mail" -> "Gmail"
            "dialer", "call" -> "Phone"
            "sms", "text" -> "Messages"
            "cam" -> "Camera"
            "calc" -> "Calculator"
            else -> input.trim()
        }

    private fun startResolvedAppIntent(
        launchIntent: Intent,
        label: String,
        packageName: String
    ): DeviceActionResult {
        return try {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            DeviceActionResult(
                success = true,
                verifiedState = "launched:$packageName",
                message = "Opened $label."
            )
        } catch (e: Exception) {
            DeviceActionResult(
                success = false,
                verifiedState = "launch_failed",
                message = "Failed to open $label: ${e.localizedMessage}"
            )
        }
    }

    fun getDeviceAdminStatus(): DeviceActionResult {
        val active = PermissionInspector.isDeviceAdminActive(context)
        return DeviceActionResult(
            success = true,
            verifiedState = if (active) "active" else "inactive",
            message = if (active) {
                "MYRA Device Admin is active and ready to lock your screen by voice."
            } else {
                "MYRA Device Admin is not enabled yet. Activate it in Permissions Center or Onboarding."
            }
        )
    }

    fun lockDevice(): DeviceActionResult {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            ?: return DeviceActionResult(
                success = false,
                verifiedState = "unavailable",
                message = "Device Policy service is unavailable on this device."
            )
        val adminComponent = MyraDeviceAdminReceiver.getComponentName(context)
        if (!dpm.isAdminActive(adminComponent)) {
            try {
                context.startActivity(PermissionInspector.buildDeviceAdminIntent(context))
            } catch (_: Exception) {
            }
            return DeviceActionResult(
                success = false,
                verifiedState = "device_admin_required",
                requiresUserAction = true,
                missingPermission = "DEVICE_ADMIN",
                message = "Device Admin permission is required to lock the screen. I opened the Device Admin activation prompt for you."
            )
        }
        return try {
            dpm.lockNow()
            DeviceActionResult(
                success = true,
                verifiedState = "locked",
                message = "Locked your phone screen."
            )
        } catch (se: SecurityException) {
            DeviceActionResult(
                success = false,
                verifiedState = "device_admin_required",
                requiresUserAction = true,
                missingPermission = "DEVICE_ADMIN",
                message = "Android security policy requires Device Admin permission before locking the screen."
            )
        } catch (e: Exception) {
            DeviceActionResult(
                success = false,
                verifiedState = "error",
                message = "Could not lock screen: ${e.localizedMessage}"
            )
        }
    }

    fun getDndAndRingerStatus(): DeviceActionResult {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val filterLabel = when (nm?.currentInterruptionFilter) {
            NotificationManager.INTERRUPTION_FILTER_NONE -> "total_silence"
            NotificationManager.INTERRUPTION_FILTER_PRIORITY -> "dnd_priority"
            NotificationManager.INTERRUPTION_FILTER_ALARMS -> "dnd_alarms_only"
            NotificationManager.INTERRUPTION_FILTER_ALL -> "dnd_off"
            else -> "unknown"
        }
        val ringerLabel = when (audio?.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> "silent"
            AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
            AudioManager.RINGER_MODE_NORMAL -> "normal"
            else -> "unknown"
        }
        return DeviceActionResult(
            success = true,
            verifiedState = "$filterLabel/$ringerLabel",
            message = "Do Not Disturb state is $filterLabel and ringer mode is $ringerLabel."
        )
    }

    fun setDoNotDisturb(enabled: Boolean): DeviceActionResult {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return DeviceActionResult(false, "unavailable", "NotificationManager unavailable.")
        if (!nm.isNotificationPolicyAccessGranted) {
            try {
                context.startActivity(PermissionInspector.buildDndPolicySettingsIntent())
            } catch (_: Exception) {
            }
            return DeviceActionResult(
                success = false,
                verifiedState = "dnd_access_required",
                requiresUserAction = true,
                missingPermission = "DND_ACCESS",
                message = "Do Not Disturb access is required to switch DND on or off. I opened Do Not Disturb access settings for you."
            )
        }
        return try {
            val targetFilter = if (enabled) {
                NotificationManager.INTERRUPTION_FILTER_PRIORITY
            } else {
                NotificationManager.INTERRUPTION_FILTER_ALL
            }
            nm.setInterruptionFilter(targetFilter)
            val verifiedOn = nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
            DeviceActionResult(
                success = true,
                verifiedState = if (verifiedOn) "dnd_on" else "dnd_off",
                message = if (enabled) "Do Not Disturb turned on." else "Do Not Disturb turned off."
            )
        } catch (se: SecurityException) {
            DeviceActionResult(
                success = false,
                verifiedState = "dnd_access_required",
                requiresUserAction = true,
                missingPermission = "DND_ACCESS",
                message = "Android blocked changing Do Not Disturb without Notification Policy access."
            )
        } catch (e: Exception) {
            DeviceActionResult(false, "error", "Could not change Do Not Disturb: ${e.localizedMessage}")
        }
    }

    fun setRingerMode(mode: String): DeviceActionResult {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return DeviceActionResult(false, "unavailable", "AudioManager unavailable.")
        val normalized = mode.trim().lowercase()
        val targetMode = when (normalized) {
            "silent", "mute" -> AudioManager.RINGER_MODE_SILENT
            "vibrate", "vibration" -> AudioManager.RINGER_MODE_VIBRATE
            else -> AudioManager.RINGER_MODE_NORMAL
        }
        if (targetMode == AudioManager.RINGER_MODE_SILENT && !PermissionInspector.isDndAccessGranted(context)) {
            try {
                context.startActivity(PermissionInspector.buildDndPolicySettingsIntent())
            } catch (_: Exception) {
            }
            return DeviceActionResult(
                success = false,
                verifiedState = "dnd_access_required",
                requiresUserAction = true,
                missingPermission = "DND_ACCESS",
                message = "Enabling Silent Mode requires Do Not Disturb access. I opened that permission screen for you."
            )
        }
        return try {
            audio.ringerMode = targetMode
            val verified = when (audio.ringerMode) {
                AudioManager.RINGER_MODE_SILENT -> "silent"
                AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
                else -> "normal"
            }
            DeviceActionResult(
                success = true,
                verifiedState = verified,
                message = "Phone ringer mode set to $verified."
            )
        } catch (se: SecurityException) {
            DeviceActionResult(
                success = false,
                verifiedState = "dnd_access_required",
                requiresUserAction = true,
                missingPermission = "DND_ACCESS",
                message = "Android Do Not Disturb policy blocked switching ringer mode automatically."
            )
        } catch (e: Exception) {
            DeviceActionResult(false, "error", "Could not switch ringer mode: ${e.localizedMessage}")
        }
    }

    fun adjustVolumeStep(streamName: String = "media", action: String): DeviceActionResult {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return DeviceActionResult(false, "unavailable", "AudioManager unavailable.")
        val (stream, label) = resolveAudioStream(streamName)
        val normalized = action.trim().lowercase()
        val direction = when (normalized) {
            "up", "increase", "raise", "louder" -> AudioManager.ADJUST_RAISE
            "down", "decrease", "lower", "quieter" -> AudioManager.ADJUST_LOWER
            "mute", "off" -> AudioManager.ADJUST_MUTE
            "unmute", "on" -> AudioManager.ADJUST_UNMUTE
            else -> AudioManager.ADJUST_SAME
        }
        return try {
            audio.adjustStreamVolume(stream, direction, AudioManager.FLAG_SHOW_UI)
            val current = audio.getStreamVolume(stream)
            val max = audio.getStreamMaxVolume(stream).coerceAtLeast(1)
            val pct = ((current.toFloat() / max) * 100f).roundToInt()
            DeviceActionResult(
                success = true,
                verifiedState = "${pct}%",
                message = when (direction) {
                    AudioManager.ADJUST_RAISE -> "$label volume increased to $pct%."
                    AudioManager.ADJUST_LOWER -> "$label volume decreased to $pct%."
                    AudioManager.ADJUST_MUTE -> "$label volume muted ($pct%)."
                    AudioManager.ADJUST_UNMUTE -> "$label volume unmuted ($pct%)."
                    else -> "$label volume is at $pct%."
                }
            )
        } catch (se: SecurityException) {
            DeviceActionResult(
                success = false,
                verifiedState = "policy_blocked",
                requiresUserAction = true,
                message = "Android Do Not Disturb policy blocked adjusting $label volume."
            )
        } catch (e: Exception) {
            DeviceActionResult(false, "error", "Could not adjust $label volume: ${e.localizedMessage}")
        }
    }

    fun getBrightnessAndRotationStatus(): DeviceActionResult {
        val raw = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        val pct = ((raw / 255f) * 100f).roundToInt()
        val autoBright = Settings.System.getInt(
            context.contentResolver,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        ) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        val autoRotate = Settings.System.getInt(
            context.contentResolver,
            Settings.System.ACCELEROMETER_ROTATION,
            0
        ) == 1
        return DeviceActionResult(
            success = true,
            verifiedState = "brightness=${pct}%,autoBrightness=$autoBright,autoRotate=$autoRotate",
            message = "Brightness is at $pct% (auto-brightness ${if (autoBright) "on" else "off"}), auto-rotate is ${if (autoRotate) "on" else "off"}."
        )
    }

    fun setAutoBrightness(enabled: Boolean): DeviceActionResult {
        if (!Settings.System.canWrite(context)) {
            try {
                context.startActivity(PermissionInspector.buildWriteSettingsIntent(context))
            } catch (_: Exception) {
            }
            return DeviceActionResult(
                success = false,
                verifiedState = "write_settings_required",
                requiresUserAction = true,
                missingPermission = Settings.ACTION_MANAGE_WRITE_SETTINGS,
                message = "Changing auto-brightness requires 'Modify system settings' access. I opened that screen for you."
            )
        }
        return try {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                if (enabled) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            val verified = Settings.System.getInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            ) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
            DeviceActionResult(
                success = true,
                verifiedState = if (verified) "on" else "off",
                message = if (verified) "Auto-brightness turned on." else "Auto-brightness turned off."
            )
        } catch (e: Exception) {
            DeviceActionResult(false, "error", "Could not update auto-brightness: ${e.localizedMessage}")
        }
    }

    fun setAutoRotate(enabled: Boolean): DeviceActionResult {
        if (!Settings.System.canWrite(context)) {
            try {
                context.startActivity(PermissionInspector.buildWriteSettingsIntent(context))
            } catch (_: Exception) {
            }
            return DeviceActionResult(
                success = false,
                verifiedState = "write_settings_required",
                requiresUserAction = true,
                missingPermission = Settings.ACTION_MANAGE_WRITE_SETTINGS,
                message = "Changing auto-rotate requires 'Modify system settings' access. I opened that screen for you."
            )
        }
        return try {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.ACCELEROMETER_ROTATION,
                if (enabled) 1 else 0
            )
            val verified = Settings.System.getInt(
                context.contentResolver,
                Settings.System.ACCELEROMETER_ROTATION,
                0
            ) == 1
            DeviceActionResult(
                success = true,
                verifiedState = if (verified) "on" else "off",
                message = if (verified) "Auto-rotate turned on." else "Auto-rotate turned off."
            )
        } catch (e: Exception) {
            DeviceActionResult(false, "error", "Could not update auto-rotate: ${e.localizedMessage}")
        }
    }

    fun controlMediaPlayback(action: String): DeviceActionResult {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return DeviceActionResult(false, "unavailable", "AudioManager unavailable.")
        val (keyCode, label) = when (action.trim().lowercase()) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY to "play"
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE to "pause"
            "next", "skip" -> KeyEvent.KEYCODE_MEDIA_NEXT to "next track"
            "forward", "fast_forward", "seek_forward" -> KeyEvent.KEYCODE_MEDIA_FAST_FORWARD to "fast forward"
            "previous", "prev", "back" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS to "previous track"
            "rewind", "seek_back" -> KeyEvent.KEYCODE_MEDIA_REWIND to "rewind"
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP to "stop"
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE to "play/pause"
        }
        return try {
            val now = SystemClock.uptimeMillis()
            audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
            DeviceActionResult(
                success = true,
                verifiedState = "dispatched:$label",
                message = "Sent $label media command to active media player."
            )
        } catch (e: Exception) {
            DeviceActionResult(false, "error", "Could not control media playback: ${e.localizedMessage}")
        }
    }

    fun requestSystemPanelToggle(feature: String, enable: Boolean): DeviceActionResult {
        val normalized = feature.trim().lowercase()
        val actionWord = if (enable) "turn on" else "turn off"
        val intent = when (normalized) {
            "mobile_data", "data", "internet" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            } else {
                Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)
            }
            "hotspot", "tethering" -> Intent(Settings.ACTION_WIRELESS_SETTINGS)
            "location", "gps" -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            "airplane_mode", "airplane", "flight_mode" -> Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
            "battery_saver", "power_saver" -> Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
            "nfc" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Intent(Settings.Panel.ACTION_NFC)
            } else {
                Intent(Settings.ACTION_NFC_SETTINGS)
            }
            else -> Intent(Settings.ACTION_SETTINGS)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        return try {
            context.startActivity(intent)
            DeviceActionResult(
                success = true,
                verifiedState = "panel_opened:$normalized",
                requiresUserAction = true,
                message = "Android restricts apps from toggling ${normalized.replace('_', ' ')} directly, so I opened the system control screen for you to $actionWord."
            )
        } catch (e: Exception) {
            DeviceActionResult(
                success = false,
                verifiedState = "error",
                message = "Could not open ${normalized.replace('_', ' ')} control screen: ${e.localizedMessage}"
            )
        }
    }

    fun openSystemSettings(section: String): DeviceActionResult {
        val normalized = section.trim().lowercase()
        when (normalized) {
            "accessibility", "accessibility_service" -> {
                val opened = PermissionInspector.openAccessibilitySettings(context)
                return if (opened) {
                    DeviceActionResult(true, "opened:accessibility", "Opened Android Accessibility Settings.")
                } else {
                    DeviceActionResult(false, "error", "Could not open Android Accessibility Settings.")
                }
            }
            "battery_optimization", "unrestricted_battery", "battery_unrestricted" -> {
                val opened = PermissionInspector.openBatteryOptimizationSettings(context)
                return if (opened) {
                    DeviceActionResult(true, "opened:battery_optimization", "Opened Android Battery Optimization Settings.")
                } else {
                    DeviceActionResult(false, "error", "Could not open Battery Optimization Settings.")
                }
            }
            "assistant", "default_assistant", "voice_input" -> {
                val opened = PermissionInspector.openDefaultAssistantFallbackSettings(context)
                return if (opened) {
                    DeviceActionResult(true, "opened:default_assistant", "Opened Android Default Assistant Settings.")
                } else {
                    DeviceActionResult(false, "error", "Could not open Default Assistant Settings.")
                }
            }
        }

        val action = when (normalized) {
            "wifi", "wi-fi", "internet" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "sound", "volume", "audio" -> Settings.ACTION_SOUND_SETTINGS
            "display", "brightness", "screen" -> Settings.ACTION_DISPLAY_SETTINGS
            "battery", "power", "battery_saver" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "notifications" -> Settings.ACTION_APP_NOTIFICATION_SETTINGS
            "dnd", "do_not_disturb" -> Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS
            "device_admin", "admin", "security" -> Settings.ACTION_SECURITY_SETTINGS
            "location", "gps" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "airplane", "airplane_mode" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            "mobile_data", "hotspot" -> Settings.ACTION_WIRELESS_SETTINGS
            "nfc" -> Settings.ACTION_NFC_SETTINGS
            "alarms", "exact_alarms" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM
            } else {
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS
            }
            "app", "permissions", "app_details" -> Settings.ACTION_APPLICATION_DETAILS_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }

        return try {
            val intent = when (action) {
                Settings.ACTION_APP_NOTIFICATION_SETTINGS -> Intent(action).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                }
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS -> PermissionInspector.buildAppDetailsIntent(context)
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM -> PermissionInspector.buildExactAlarmSettingsIntent(context)
                else -> Intent(action)
            }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            DeviceActionResult(
                success = true,
                verifiedState = "opened:$action",
                message = "Opened Android ${section.ifBlank { "System" }} Settings."
            )
        } catch (e: Exception) {
            DeviceActionResult(
                success = false,
                verifiedState = "error",
                message = "Could not open Android settings: ${e.localizedMessage}"
            )
        }
    }

    fun getAccessibilityStatus(): DeviceActionResult {
        val enabled = PermissionInspector.isAccessibilityServiceEnabled(context)
        val connected = MyraAccessibilityService.instance != null
        val fbVisible = MyraAccessibilityService.instance?.isFacebookActive() == true
        return DeviceActionResult(
            success = true,
            verifiedState = "enabled=$enabled,connected=$connected,facebookVisible=$fbVisible",
            message = when {
                enabled && connected && fbVisible ->
                    "MYRA Accessibility Service is active and Facebook is currently visible on screen."
                enabled && connected ->
                    "MYRA Accessibility Service is active and ready for voice-only Facebook automation."
                enabled ->
                    "MYRA Accessibility Service is enabled in Android Settings; waiting for system connection."
                else ->
                    "MYRA Accessibility Service is not enabled yet. Enable it in Permissions Center or Onboarding."
            }
        )
    }

    fun peekAvailableScreenSnapshot(preferRecentExternal: Boolean = true): ScreenSnapshot? {
        val service = MyraAccessibilityService.instance
        if (service != null) {
            return service.captureScreenSnapshot(preferRecentExternal = preferRecentExternal)
        }
        val now = System.currentTimeMillis()
        val freshExternal = MyraAccessibilityService.lastExternalSnapshot?.takeIf {
            now - it.capturedAtMs <= MyraAccessibilityService.RECENT_EXTERNAL_WINDOW_MS
        }
        return freshExternal ?: ScreenContextAnalyzer.latestAssistSnapshot
    }

    suspend fun analyzeCurrentScreen(
        focus: String = "summary",
        question: String = "",
        includeScreenshotBitmap: Boolean = true,
        openAccessibilityIfMissing: Boolean = true
    ): ScreenAnalysisResult {
        val service = MyraAccessibilityService.instance
        val enabled = PermissionInspector.isAccessibilityServiceEnabled(context)
        val cachedAssist = ScreenContextAnalyzer.latestAssistSnapshot
        val now = System.currentTimeMillis()
        val freshExternal = MyraAccessibilityService.lastExternalSnapshot?.takeIf {
            now - it.capturedAtMs <= MyraAccessibilityService.RECENT_EXTERNAL_WINDOW_MS
        }
        var snapshot = service?.captureScreenSnapshot(preferRecentExternal = true)
            ?: freshExternal
            ?: cachedAssist

        if (snapshot == null && (!enabled || service == null)) {
            if (openAccessibilityIfMissing) {
                PermissionInspector.openAccessibilitySettings(context)
            }
            return ScreenAnalysisResult(
                actionResult = DeviceActionResult(
                    success = false,
                    verifiedState = "accessibility_service_required",
                    requiresUserAction = true,
                    missingPermission = "ACCESSIBILITY_SERVICE",
                    message = "To read and analyze your screen automatically, enable 'MYRA Voice Automation & Screen' in Accessibility Settings. I opened Accessibility Settings for you, or you can pick a screenshot in Chat."
                )
            )
        }

        val bitmap = if (includeScreenshotBitmap && service != null && (snapshot == null || !snapshot.isExternalApp || MyraAccessibilityService.lastObservedPackage != context.packageName)) {
            service.captureScreenBitmapIfSupported()
        } else {
            null
        }

        if (bitmap != null && (ScreenContextAnalyzer.shouldUseOcrFallback(snapshot) || focus.equals("read_text", ignoreCase = true) || ScreenContextAnalyzer.ocrExtractorOverride != null)) {
            val ocrLines = runCatching { ScreenContextAnalyzer.ocrExtractorOverride?.invoke(bitmap).orEmpty() }.getOrDefault(emptyList())
            val visualBands = runCatching { ScreenContextAnalyzer.detectVisualTextRegionsFromBitmap(bitmap) }.getOrDefault(emptyList())
            if (ocrLines.isNotEmpty() || visualBands.isNotEmpty()) {
                snapshot = ScreenContextAnalyzer.mergeOcrFallback(
                    snapshot = snapshot,
                    ocrLines = ocrLines,
                    visualBands = visualBands
                )
            }
        }

        if (snapshot == null && bitmap == null) {
            return ScreenAnalysisResult(
                actionResult = DeviceActionResult(
                    success = false,
                    verifiedState = "no_screen_content",
                    message = "No readable screen content or screenshot was available right now. Open the target app or pick a screenshot and try again."
                )
            )
        }

        val contextText = buildString {
            if (snapshot != null) {
                appendLine(ScreenContextAnalyzer.formatForAiPrompt(snapshot))
            }
            if (question.isNotBlank()) {
                appendLine()
                appendLine("User question ($focus): ${question.trim()}")
            } else {
                appendLine()
                appendLine("Analysis focus: $focus")
            }
        }.trim()

        val summaryMessage = buildString {
            val appName = snapshot?.appLabel ?: "Active Screen"
            append("Captured screen context from $appName")
            if (snapshot != null) {
                append(" (${snapshot.visibleTexts.size} text items, ${snapshot.interactiveElements.size} controls")
                if (snapshot.inferredSection.isNotBlank()) {
                    append(", section: ${snapshot.inferredSection}")
                }
                append(")")
            }
            if (bitmap != null) {
                append(" with live screenshot")
            }
            append(".")
        }

        return ScreenAnalysisResult(
            actionResult = DeviceActionResult(
                success = true,
                verifiedState = if (bitmap != null) "captured_with_bitmap" else "captured_tree",
                message = summaryMessage
            ),
            snapshot = snapshot,
            screenshotBitmap = bitmap,
            structuredPromptContext = contextText
        )
    }

    fun verifyScreenUiState(
        previousSnapshot: ScreenSnapshot? = null,
        expectedHint: String = ""
    ): DeviceActionResult {
        val service = MyraAccessibilityService.instance
            ?: return DeviceActionResult(
                success = false,
                verifiedState = "accessibility_service_required",
                requiresUserAction = true,
                missingPermission = "ACCESSIBILITY_SERVICE",
                message = "Accessibility service is not active to verify UI state."
            )
        return service.verifyUiStateChanged(previousSnapshot = previousSnapshot, expectedHint = expectedHint)
    }

    suspend fun performScreenInteraction(
        action: String,
        targetText: String = "",
        inputText: String = "",
        xPercent: Double? = null,
        yPercent: Double? = null,
        direction: String = "down",
        occurrenceIndex: Int = 0,
        submit: Boolean = false,
        verifyAfter: Boolean = false,
        expectedUiHint: String = ""
    ): DeviceActionResult {
        val service = MyraAccessibilityService.instance
        val enabled = PermissionInspector.isAccessibilityServiceEnabled(context)
        if (!enabled || service == null) {
            PermissionInspector.openAccessibilitySettings(context)
            return DeviceActionResult(
                success = false,
                verifiedState = "accessibility_service_required",
                requiresUserAction = true,
                missingPermission = "ACCESSIBILITY_SERVICE",
                message = "Screen touch and UI control requires Accessibility permission. I opened Accessibility Settings—turn on 'MYRA Voice Automation & Screen' and try again."
            )
        }

        val beforeSnapshot = if (verifyAfter) {
            service.captureScreenSnapshot(preferRecentExternal = false)
        } else null

        val result = when (val norm = action.trim().lowercase()) {
            "click_element", "tap_element", "click", "tap" -> {
                if (targetText.isBlank() && xPercent != null && yPercent != null) {
                    service.tapScreenCoordinates(
                        xPercent = xPercent.toFloat(),
                        yPercent = yPercent.toFloat(),
                        longPress = false
                    )
                } else {
                    service.tapElementByTextOrDescription(
                        target = targetText,
                        exact = false,
                        occurrenceIndex = occurrenceIndex
                    )
                }
            }
            "tap_coordinates", "touch_coordinates", "tap_point" -> {
                val xp = (xPercent ?: 50.0).toFloat()
                val yp = (yPercent ?: 50.0).toFloat()
                service.tapScreenCoordinates(xPercent = xp, yPercent = yp, longPress = false)
            }
            "long_press", "hold" -> {
                if (xPercent != null && yPercent != null) {
                    service.tapScreenCoordinates(
                        xPercent = xPercent.toFloat(),
                        yPercent = yPercent.toFloat(),
                        longPress = true
                    )
                } else {
                    service.tapScreenCoordinates(xPercent = 50f, yPercent = 50f, longPress = true)
                }
            }
            "scroll", "swipe" -> service.scrollScreenDirection(direction)
            "type_text", "type", "input_text" -> service.inputTextOnScreen(
                text = inputText,
                targetFieldHint = targetText.takeIf { it.isNotBlank() },
                submit = submit
            )
            "back", "home", "recents", "notifications", "quick_settings" ->
                service.performGlobalNav(norm)
            else -> DeviceActionResult(
                success = false,
                verifiedState = "unsupported_screen_action:$norm",
                message = "Unsupported screen interaction '$action'."
            )
        }

        if (!verifyAfter || !result.success) {
            return result
        }

        delay(200L)
        val verification = service.verifyUiStateChanged(
            previousSnapshot = beforeSnapshot,
            expectedHint = expectedUiHint
        )
        return if (verification.success) {
            result.copy(
                verifiedState = "${result.verifiedState}|${verification.verifiedState}",
                message = "${result.message} ${verification.message}".trim()
            )
        } else {
            result.copy(
                verifiedState = "${result.verifiedState}|${verification.verifiedState}",
                message = "${result.message} (Verification note: ${verification.message})".trim()
            )
        }
    }

    suspend fun performFacebookAction(
        action: String,
        commentText: String = "",
        postText: String = "",
        reaction: String = "",
        imagePrompt: String = "",
        attachPhoto: Boolean = false,
        targetName: String = "",
        query: String = "",
        feedSection: String = "",
        confirmed: Boolean = false,
        appSettings: AppSettings? = null,
        postQuery: String = "",
        commentTarget: String = "",
        preferNonPinned: Boolean = false
    ): DeviceActionResult {
        val normalized = action.trim().lowercase()
        if (normalized in setOf("stop", "emergency_stop", "cancel", "abort")) {
            socialCoordinator.requestEmergencyStop("Stopped social media automation via 'Myra Stop'.")
            return DeviceActionResult(
                success = true,
                verifiedState = "stopped_by_user",
                message = "Stopped all active Facebook automation immediately."
            )
        }

        val isCreatePost = normalized in setOf(
            "create_post",
            "create_photo_post",
            "post",
            "make_post",
            "publish_post",
            "new_post",
            "write_post"
        )
        val isComment = normalized == "comment" || normalized == "like_and_comment"
        val isReply = normalized == "reply" || normalized == "reply_comment"
        val effectivePostText = postText.ifBlank { if (isCreatePost) commentText else "" }.trim()
        val effectiveCommentText = commentText.ifBlank { if (isComment || isReply) postText else "" }.trim()
        val wantsPhotoAttachment = attachPhoto || normalized == "create_photo_post" || imagePrompt.isNotBlank()

        // 1. Privacy & sensitive data guard
        listOf(
            "post" to effectivePostText,
            "comment" to effectiveCommentText,
            "image prompt" to imagePrompt,
            "share caption" to postText
        ).forEach { (field, value) ->
            val sensitiveReason = socialCoordinator.checkSensitiveContent(value)
            if (sensitiveReason != null) {
                socialCoordinator.recordAction(
                    action = normalized,
                    target = targetName.ifBlank { "Facebook" },
                    summary = "Blocked sensitive $field content: $sensitiveReason",
                    status = "BLOCKED_SECURITY",
                    verifiedState = "sensitive_content_blocked"
                )
                return DeviceActionResult(
                    success = false,
                    verifiedState = "sensitive_content_blocked",
                    requiresUserAction = true,
                    message = "Blocked for your security: the $field $sensitiveReason I will never publish private credentials or financial details without explicit authorization."
                )
            }
        }

        // 2. Validate required payload before launching external app
        if (isCreatePost && effectivePostText.isEmpty() && !wantsPhotoAttachment) {
            return DeviceActionResult(
                success = false,
                verifiedState = "missing_post_text",
                requiresUserAction = true,
                message = "Please tell me what you want me to write or post on Facebook."
            )
        }
        if ((isComment || isReply) && effectiveCommentText.isEmpty()) {
            return DeviceActionResult(
                success = false,
                verifiedState = if (isReply) "missing_reply_text" else "missing_comment_text",
                requiresUserAction = true,
                message = if (isReply) "Please tell me what reply text you want me to submit." else "Please tell me what comment text you want me to submit."
            )
        }

        // 3. Duplicate prevention for posts, comments & replies
        val dedupPayload = when {
            isCreatePost -> effectivePostText
            isComment || isReply -> effectiveCommentText
            else -> ""
        }
        val payloadKind = when {
            isReply -> "reply"
            isComment -> "comment"
            else -> "post"
        }
        if (dedupPayload.isNotEmpty() && socialCoordinator.isDuplicateContent(normalized, dedupPayload, targetName)) {
            socialCoordinator.recordAction(
                action = normalized,
                target = targetName.ifBlank { "Facebook" },
                summary = "Prevented duplicate $payloadKind: ${dedupPayload.take(60)}",
                status = "BLOCKED_DUPLICATE",
                verifiedState = "duplicate_blocked"
            )
            return DeviceActionResult(
                success = false,
                verifiedState = "duplicate_blocked",
                requiresUserAction = true,
                message = "Skipped duplicate $payloadKind '$dedupPayload' because an identical one was recently published."
            )
        }

        // 4. User authorization & confirmation policy check
        val effectiveSettings = appSettings ?: AppSettings()
        val policy = socialCoordinator.evaluateAuthorizationPolicy(
            settings = effectiveSettings,
            action = normalized,
            explicitConfirmationProvided = confirmed
        )
        if (!policy.allowed) {
            socialCoordinator.recordAction(
                action = normalized,
                target = targetName.ifBlank { "Facebook" },
                summary = "Awaiting authorization: ${dedupPayload.ifBlank { normalized }.take(80)}",
                status = "CONFIRMATION_REQUIRED",
                verifiedState = policy.reason
            )
            return DeviceActionResult(
                success = false,
                verifiedState = policy.reason,
                requiresUserAction = true,
                message = policy.message
            )
        }

        // 5. Accessibility Service availability check
        val service = MyraAccessibilityService.instance
        val enabled = PermissionInspector.isAccessibilityServiceEnabled(context)
        if (!enabled || service == null) {
            socialCoordinator.recordAction(
                action = normalized,
                target = targetName.ifBlank { "Facebook" },
                summary = "Accessibility permission missing",
                status = "PERMISSION_REQUIRED",
                verifiedState = "accessibility_service_required"
            )
            PermissionInspector.openAccessibilitySettings(context)
            return DeviceActionResult(
                success = false,
                verifiedState = "accessibility_service_required",
                requiresUserAction = true,
                missingPermission = "ACCESSIBILITY_SERVICE",
                message = "Accessibility permission is required so MYRA can automate Facebook safely by voice. I opened Accessibility Settings—enable 'MYRA Voice Automation & Screen' and try again."
            )
        }

        if (normalized == "open_facebook" || normalized == "open") {
            val res = openFacebookApp()
            socialCoordinator.recordAction(normalized, "Facebook", res.message, if (res.success) "VERIFIED_SUCCESS" else "FAILED", res.verifiedState)
            return res
        }

        // 6. Execute with emergency stop tracking
        val currentJob = currentCoroutineContext()[Job]
        socialCoordinator.prepareNewRun(currentJob)
        return try {
            socialCoordinator.throwIfStopped()

            var preparedImageLabel: String? = null
            if (isCreatePost && wantsPhotoAttachment) {
                val attachedBitmap = socialCoordinator.latestAttachedBitmap
                val imageOutcome = when {
                    imagePrompt.isNotBlank() -> socialMediaImageHelper.generatePostImageAndSave(imagePrompt)
                    attachedBitmap != null -> socialMediaImageHelper.saveBitmapToGalleryIfNeeded(attachedBitmap)
                    else -> socialMediaImageHelper.findLatestGalleryPhoto()
                }
                socialCoordinator.throwIfStopped()
                when (imageOutcome) {
                    is SocialImageResult.Ready -> preparedImageLabel = imageOutcome.sourceLabel
                    is SocialImageResult.Unavailable -> {
                        socialCoordinator.recordAction(
                            action = normalized,
                            target = "Facebook Photo Post",
                            summary = imageOutcome.reason,
                            status = "IMAGE_FAILED",
                            verifiedState = "image_unavailable"
                        )
                        return DeviceActionResult(
                            success = false,
                            verifiedState = "image_unavailable",
                            requiresUserAction = true,
                            message = imageOutcome.reason
                        )
                    }
                }
            }

            if (!service.isFacebookActive()) {
                var launched = launchFacebookIfInstalled()
                if (!launched) {
                    launched = safeStartActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://m.facebook.com")))
                }
                if (launched) {
                    for (attempt in 0 until 18) {
                        socialCoordinator.throwIfStopped()
                        delay(400L)
                        if (service.isFacebookActive()) break
                    }
                }
            }

            socialCoordinator.throwIfStopped()
            val stopCheck = { socialCoordinator.throwIfStopped() }
            val result = when {
                isCreatePost -> service.createPost(
                    postText = effectivePostText,
                    attachLatestPhoto = preparedImageLabel != null,
                    autoPublish = true,
                    checkStop = stopCheck
                )
                normalized == "like" -> service.likeCurrentPost(stopCheck)
                normalized == "react" -> service.reactToCurrentPost(reaction.ifBlank { "love" }, stopCheck)
                normalized == "comment" -> service.commentOnCurrentPost(effectiveCommentText, stopCheck)
                normalized == "like_and_comment" -> service.likeAndCommentCurrentPost(effectiveCommentText, stopCheck)
                isReply -> service.replyToFacebookComment(
                    replyText = effectiveCommentText,
                    targetCommentQuery = commentTarget,
                    postQuery = postQuery.ifBlank { query },
                    preferNonPinned = preferNonPinned,
                    checkStop = stopCheck
                )
                normalized == "share" -> service.shareCurrentPost(postText, stopCheck)
                normalized == "open_profile_or_page" -> service.openProfileOrPage(targetName.ifBlank { query }, stopCheck)
                normalized == "discover_posts" -> service.discoverProfilePosts(limit = 5, maxScrolls = 4, checkStop = stopCheck)
                normalized in setOf("find_post", "open_post_comments") -> service.findPostAndOpenComments(
                    query = postQuery.ifBlank { query },
                    preferNonPinned = preferNonPinned,
                    maxScrolls = 5,
                    checkStop = stopCheck
                )
                normalized in setOf("search_posts_or_pages", "search", "search_facebook") -> {
                    service.searchFacebook(query.ifBlank { targetName }, openFirstResult = false, checkStop = stopCheck)
                }
                normalized in setOf("read_notifications", "notifications") -> service.readVisibleNotifications(limit = 6, checkStop = stopCheck)
                normalized == "navigate_feed" -> service.navigateFeed(feedSection.ifBlank { "scroll_next" }, stopCheck)
                normalized in setOf("scroll_next", "scroll", "next", "next_post") -> service.scrollFeedNext()
                normalized in setOf("scroll_previous", "previous", "prev_post", "scroll_up") -> service.scrollFeedPrevious()
                else -> DeviceActionResult(
                    success = false,
                    verifiedState = "unsupported_facebook_action",
                    message = "Unsupported Facebook action '$action'."
                )
            }

            if (result.success && dedupPayload.isNotEmpty()) {
                socialCoordinator.markContentPublished(normalized, dedupPayload, targetName)
            }
            val finalStatus = when {
                result.success -> "VERIFIED_SUCCESS"
                result.verifiedState in setOf("captcha_detected", "security_checkpoint_detected", "login_required") -> "BLOCKED_SECURITY"
                else -> "FAILED_OR_UNVERIFIED"
            }
            socialCoordinator.recordAction(
                action = normalized,
                target = targetName.ifBlank { query }.ifBlank { "Facebook" },
                summary = if (preparedImageLabel != null) "${result.message} ($preparedImageLabel)" else result.message,
                status = finalStatus,
                verifiedState = result.verifiedState
            )
            result
        } catch (c: CancellationException) {
            if (socialCoordinator.isStopRequested()) {
                DeviceActionResult(
                    success = false,
                    verifiedState = "stopped_by_user",
                    message = "Stopped Facebook automation immediately per your 'Myra Stop' command."
                )
            } else {
                throw c
            }
        } finally {
            socialCoordinator.finishRun(currentJob)
        }
    }

    private fun openFacebookApp(): DeviceActionResult {
        if (launchFacebookIfInstalled()) {
            return DeviceActionResult(
                success = true,
                verifiedState = "facebook_opened",
                message = "Opened Facebook. Tell me what to post, like, or comment on."
            )
        }
        return try {
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://m.facebook.com"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(webIntent)
            DeviceActionResult(
                success = true,
                verifiedState = "facebook_web_opened",
                message = "Facebook app is not installed, so I opened mobile Facebook in your browser."
            )
        } catch (e: Exception) {
            DeviceActionResult(
                success = false,
                verifiedState = "facebook_not_installed",
                message = "Could not open Facebook: ${e.localizedMessage}"
            )
        }
    }

    fun emergencyStopSocialIfMatched(utterance: String): Boolean {
        if (!socialCoordinator.isEmergencyStopPhrase(utterance)) return false
        socialCoordinator.requestEmergencyStop("Stopped immediately by voice command: '${utterance.trim()}'.")
        return true
    }

    fun emergencyStopSocial(reason: String = "Stopped by user command ('Myra Stop')."): Boolean =
        socialCoordinator.requestEmergencyStop(reason)

    fun getSocialActionHistory(limit: Int = 10) =
        socialCoordinator.getRecentHistory(limit)

    fun clearSocialActionHistory() {
        socialCoordinator.clearHistory()
    }

    private fun launchFacebookIfInstalled(): Boolean {
        val pm = context.packageManager
        for (pkg in MyraAccessibilityService.FACEBOOK_PACKAGES) {
            val launchIntent = pm.getLaunchIntentForPackage(pkg) ?: continue
            try {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
                return true
            } catch (_: Exception) {
            }
        }
        return false
    }

    fun searchContacts(query: String, limit: Int = 8): ContactSearchResult {
        if (!PermissionInspector.isReadContactsGranted(context)) {
            return ContactSearchResult(permissionGranted = false, matches = emptyList())
        }

        val cleanQuery = query.trim().lowercase()
        val queryTokens = cleanQuery.split(Regex("\\s+")).filter { it.isNotBlank() }
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.LABEL,
            ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.IS_PRIMARY
        )

        val collected = mutableListOf<ContactPhoneMatch>()
        val seenKeys = mutableSetOf<String>()

        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY} ASC"
            )?.use { cursor ->
                val idxId = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val idxName = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY)
                val idxNumber = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val idxType = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE)
                val idxLabel = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LABEL)
                val idxSuperPrimary = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY)
                val idxPrimary = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.IS_PRIMARY)

                while (cursor.moveToNext()) {
                    val displayName = if (idxName >= 0) cursor.getString(idxName)?.trim().orEmpty() else ""
                    val rawNumber = if (idxNumber >= 0) cursor.getString(idxNumber)?.trim().orEmpty() else ""
                    if (displayName.isBlank() || rawNumber.isBlank()) continue

                    val normalizedDigits = rawNumber.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
                    if (normalizedDigits.isBlank()) continue

                    val lowerName = displayName.lowercase()
                    val matched = when {
                        cleanQuery.isEmpty() -> true
                        lowerName.contains(cleanQuery) -> true
                        queryTokens.size > 1 -> queryTokens.all { lowerName.contains(it) }
                        else -> false
                    }
                    if (!matched) continue

                    val contactId = if (idxId >= 0) cursor.getLong(idxId) else displayName.hashCode().toLong()
                    val dedupKey = "$contactId:${normalizedDigits.takeLast(10)}"
                    if (!seenKeys.add(dedupKey)) continue

                    val phoneType = if (idxType >= 0) cursor.getInt(idxType) else ContactsContract.CommonDataKinds.Phone.TYPE_OTHER
                    val customLabel = if (idxLabel >= 0) cursor.getString(idxLabel) else null
                    val typeLabel = ContactsContract.CommonDataKinds.Phone.getTypeLabel(
                        context.resources,
                        phoneType,
                        customLabel
                    )?.toString()?.trim().orEmpty().ifEmpty { "Phone" }

                    val isSuperPrimary = idxSuperPrimary >= 0 && cursor.getInt(idxSuperPrimary) > 0
                    val isPrimaryFlag = idxPrimary >= 0 && cursor.getInt(idxPrimary) > 0
                    val isMobile = phoneType == ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE

                    collected += ContactPhoneMatch(
                        contactId = contactId,
                        displayName = displayName,
                        phoneNumber = rawNumber,
                        phoneTypeLabel = typeLabel,
                        isPrimary = isSuperPrimary || isPrimaryFlag || isMobile
                    )
                }
            }
        } catch (_: SecurityException) {
            return ContactSearchResult(permissionGranted = false, matches = emptyList())
        } catch (e: Exception) {
            Log.w(TAG, "Contact lookup failed", e)
            return ContactSearchResult(permissionGranted = true, matches = emptyList())
        }

        val sorted = if (cleanQuery.isEmpty()) {
            collected
        } else {
            collected.sortedWith(
                compareByDescending<ContactPhoneMatch> { it.displayName.equals(cleanQuery, ignoreCase = true) }
                    .thenByDescending { it.displayName.lowercase().startsWith(cleanQuery) }
                    .thenByDescending { it.isPrimary }
                    .thenBy { it.displayName.lowercase() }
            )
        }
        return ContactSearchResult(
            permissionGranted = true,
            matches = sorted.take(limit.coerceAtLeast(1))
        )
    }

    fun saveContact(
        name: String,
        phoneNumber: String,
        email: String = "",
        note: String = "",
        confirmed: Boolean = false,
        allowIntentFallback: Boolean = false
    ): DeviceActionResult {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) {
            return DeviceActionResult(
                success = false,
                verifiedState = "missing_contact_name",
                requiresUserAction = true,
                message = "Please tell me the contact's full name before saving."
            )
        }

        val sanitizedPhone = phoneNumber.trim().filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        val digitCount = sanitizedPhone.count { it.isDigit() }
        if (sanitizedPhone.isEmpty() || digitCount < 3) {
            return DeviceActionResult(
                success = false,
                verifiedState = "missing_contact_phone",
                requiresUserAction = true,
                message = "Please provide a valid phone number to save for '$cleanName'."
            )
        }

        val cleanEmail = email.trim()
        val cleanNote = note.trim()

        // Duplicate check when READ_CONTACTS is available
        if (PermissionInspector.isReadContactsGranted(context)) {
            val tail = sanitizedPhone.filter { it.isDigit() }.takeLast(7)
            val existing = searchContacts(cleanName, limit = 10).matches.firstOrNull { match ->
                val existingTail = match.phoneNumber.filter { it.isDigit() }.takeLast(7)
                match.displayName.equals(cleanName, ignoreCase = true) &&
                    tail.isNotEmpty() && existingTail == tail
            }
            if (existing != null) {
                return DeviceActionResult(
                    success = true,
                    verifiedState = "contact_already_exists",
                    message = "Contact '${existing.displayName}' (${existing.phoneNumber}) is already saved."
                )
            }
        }

        if (!confirmed) {
            return DeviceActionResult(
                success = false,
                verifiedState = "confirmation_required",
                requiresUserAction = true,
                message = "Ready to save contact '$cleanName' ($sanitizedPhone). Please confirm to save."
            )
        }

        if (!PermissionInspector.isWriteContactsGranted(context)) {
            if (allowIntentFallback) {
                val insertIntent = Intent(Intent.ACTION_INSERT).apply {
                    type = ContactsContract.Contacts.CONTENT_TYPE
                    putExtra(ContactsContract.Intents.Insert.NAME, cleanName)
                    putExtra(ContactsContract.Intents.Insert.PHONE, sanitizedPhone)
                    if (cleanEmail.contains("@")) putExtra(ContactsContract.Intents.Insert.EMAIL, cleanEmail)
                    if (cleanNote.isNotEmpty()) putExtra(ContactsContract.Intents.Insert.NOTES, cleanNote)
                }
                if (safeStartActivity(insertIntent)) {
                    return DeviceActionResult(
                        success = true,
                        verifiedState = "contacts_insert_form_opened",
                        requiresUserAction = true,
                        message = "Opened Contacts with '$cleanName' ($sanitizedPhone) pre-filled so you can tap Save."
                    )
                }
            }
            return DeviceActionResult(
                success = false,
                verifiedState = "write_contacts_permission_required",
                requiresUserAction = true,
                missingPermission = android.Manifest.permission.WRITE_CONTACTS,
                message = "Write Contacts permission is needed to save '$cleanName' directly. Allow Contacts permission and try again."
            )
        }

        return try {
            val ops = ArrayList<ContentProviderOperation>().apply {
                add(
                    ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                        .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null as String?)
                        .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null as String?)
                        .build()
                )
                add(
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, cleanName)
                        .build()
                )
                add(
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, sanitizedPhone)
                        .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
                        .build()
                )
                if (cleanEmail.contains("@")) {
                    add(
                        ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                            .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                            .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, cleanEmail)
                            .withValue(ContactsContract.CommonDataKinds.Email.TYPE, ContactsContract.CommonDataKinds.Email.TYPE_WORK)
                            .build()
                    )
                }
                if (cleanNote.isNotEmpty()) {
                    add(
                        ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                            .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE)
                            .withValue(ContactsContract.CommonDataKinds.Note.NOTE, cleanNote)
                            .build()
                    )
                }
            }

            val results = context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            val insertedRaw = results.firstOrNull()?.uri != null

            val verifiedViaRead = if (PermissionInspector.isReadContactsGranted(context)) {
                val tail = sanitizedPhone.filter { it.isDigit() }.takeLast(7)
                searchContacts(cleanName, limit = 8).matches.any { match ->
                    match.displayName.equals(cleanName, ignoreCase = true) &&
                        (tail.isEmpty() || match.phoneNumber.filter { it.isDigit() }.takeLast(7) == tail)
                }
            } else {
                insertedRaw
            }

            if (verifiedViaRead || insertedRaw) {
                DeviceActionResult(
                    success = true,
                    verifiedState = if (verifiedViaRead) "contact_saved_verified" else "contact_saved",
                    message = "Saved and verified contact '$cleanName' ($sanitizedPhone)."
                )
            } else {
                DeviceActionResult(
                    success = false,
                    verifiedState = "contact_save_unverified",
                    message = "Attempted to save '$cleanName', but Android did not return a verified contact record."
                )
            }
        } catch (se: SecurityException) {
            DeviceActionResult(
                success = false,
                verifiedState = "write_contacts_permission_required",
                requiresUserAction = true,
                missingPermission = android.Manifest.permission.WRITE_CONTACTS,
                message = "Android blocked saving '$cleanName' without WRITE_CONTACTS permission."
            )
        } catch (e: Exception) {
            DeviceActionResult(
                success = false,
                verifiedState = "contact_save_failed",
                message = "Could not save contact '$cleanName': ${e.localizedMessage ?: "provider error"}"
            )
        }
    }

    fun diagnoseAndFixSetting(
        settingArea: String,
        issueDescription: String = "",
        applyFix: Boolean = false,
        confirmed: Boolean = false
    ): DeviceActionResult {
        val rawCombined = "${settingArea.trim()} ${issueDescription.trim()}".lowercase()
        val area = when {
            "wifi" in rawCombined || "wi-fi" in rawCombined || "internet" in rawCombined -> "wifi"
            "bluetooth" in rawCombined || "bt" in rawCombined -> "bluetooth"
            "sound" in rawCombined || "audio" in rawCombined || "volume" in rawCombined || "ring" in rawCombined || "mute" in rawCombined || "silent" in rawCombined || "dnd" in rawCombined || "disturb" in rawCombined -> "sound"
            "bright" in rawCombined || "display" in rawCombined || "screen" in rawCombined || "rotate" in rawCombined -> "display"
            "battery" in rawCombined || "power" in rawCombined || "drain" in rawCombined || "background" in rawCombined -> "battery"
            "accessibility" in rawCombined -> "accessibility"
            else -> "general"
        }

        val activeSnapshot = peekAvailableScreenSnapshot(preferRecentExternal = true)
        val settingsUiHint = if (activeSnapshot != null && activeSnapshot.packageName.contains("settings", ignoreCase = true)) {
            " Active Settings screen: ${activeSnapshot.windowTitle.ifBlank { activeSnapshot.inferredSection }}."
        } else {
            ""
        }

        return when (area) {
            "sound" -> {
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                val mediaVol = audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: -1
                val mediaMax = (audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15).coerceAtLeast(1)
                val ringVol = audio?.getStreamVolume(AudioManager.STREAM_RING) ?: -1
                val ringerMode = audio?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
                val dndFilter = nm?.currentInterruptionFilter ?: NotificationManager.INTERRUPTION_FILTER_ALL
                val dndActive = dndFilter != NotificationManager.INTERRUPTION_FILTER_ALL

                val causes = mutableListOf<String>()
                if (dndActive) causes += "Do Not Disturb is active"
                if (ringerMode != AudioManager.RINGER_MODE_NORMAL) {
                    causes += if (ringerMode == AudioManager.RINGER_MODE_SILENT) "Ringer is set to Silent" else "Ringer is set to Vibrate"
                }
                if (mediaVol == 0) causes += "Media volume is muted (0/$mediaMax)"
                if (ringVol == 0) causes += "Ringtone volume is at 0"

                if (causes.isEmpty()) {
                    return DeviceActionResult(
                        success = true,
                        verifiedState = "diagnosed:sound:healthy",
                        message = "Sound settings look healthy: Media volume is $mediaVol/$mediaMax, ringer is normal, and Do Not Disturb is off.$settingsUiHint"
                    )
                }

                val diagnosisText = "Root cause found: ${causes.joinToString("; ")}."
                if (!applyFix) {
                    return DeviceActionResult(
                        success = true,
                        verifiedState = "diagnosed:sound:issues_${causes.size}",
                        message = "$diagnosisText Ask me to fix it (confirm) to restore normal sound & unmute volume.$settingsUiHint"
                    )
                }
                if (!confirmed) {
                    return DeviceActionResult(
                        success = false,
                        verifiedState = "confirmation_required",
                        requiresUserAction = true,
                        message = "$diagnosisText Please confirm if you want me to disable DND and restore normal sound volume."
                    )
                }

                val fixedSteps = mutableListOf<String>()
                var blockedReason: String? = null
                if (dndActive) {
                    val dndRes = setDoNotDisturb(false)
                    if (dndRes.success) fixedSteps += "turned off Do Not Disturb"
                    else blockedReason = dndRes.message
                }
                if (ringerMode != AudioManager.RINGER_MODE_NORMAL) {
                    val ringRes = setRingerMode("normal")
                    if (ringRes.success) fixedSteps += "restored ringer mode to Normal"
                    else if (blockedReason == null) blockedReason = ringRes.message
                }
                if (mediaVol == 0) {
                    val volRes = setVolume("media", 60)
                    if (volRes.success) fixedSteps += "raised Media volume to 60%"
                }

                val verifiedNormal = (audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 1) > 0 &&
                    (audio?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL) == AudioManager.RINGER_MODE_NORMAL
                DeviceActionResult(
                    success = fixedSteps.isNotEmpty() || verifiedNormal,
                    verifiedState = if (verifiedNormal) "verified_fixed:sound" else "partial_fix:sound",
                    requiresUserAction = blockedReason != null && !verifiedNormal,
                    message = buildString {
                        append(diagnosisText)
                        if (fixedSteps.isNotEmpty()) append(" Applied fix: ${fixedSteps.joinToString(", ")}.")
                        if (verifiedNormal) append(" Re-verified: sound and ringer are now active.")
                        else if (blockedReason != null) append(" Limit/Permission note: $blockedReason")
                    }
                )
            }
            "display" -> {
                val canWrite = Settings.System.canWrite(context)
                val status = getBrightnessAndRotationStatus()
                val rawBright = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
                val pct = ((rawBright / 255f) * 100f).roundToInt()
                val rootCause = buildString {
                    append(status.message)
                    if (!canWrite) append(" Modify system settings permission is currently disabled.")
                }
                if (!applyFix) {
                    return DeviceActionResult(
                        success = true,
                        verifiedState = "diagnosed:display",
                        message = "$rootCause$settingsUiHint"
                    )
                }
                if (!confirmed) {
                    return DeviceActionResult(
                        success = false,
                        verifiedState = "confirmation_required",
                        requiresUserAction = true,
                        message = "Display diagnosis: $rootCause Please confirm if you want me to set comfortable brightness (55%) or toggle auto-rotate."
                    )
                }
                if (!canWrite) {
                    return setBrightness(55)
                }
                val fixRes = if ("rotate" in rawCombined) {
                    setAutoRotate(true)
                } else {
                    val target = if (pct < 25) 55 else if (pct > 90) 60 else pct
                    setBrightness(target)
                }
                fixRes.copy(
                    verifiedState = if (fixRes.success) "verified_fixed:display" else fixRes.verifiedState,
                    message = "Display diagnosis (${status.message}) -> ${fixRes.message}"
                )
            }
            "wifi" -> {
                val wifi = getWifiStatus()
                val net = getNetworkStatus()
                val diag = "${wifi.message} ${net.message}$settingsUiHint".trim()
                if (!applyFix) {
                    return DeviceActionResult(true, "diagnosed:wifi:${wifi.verifiedState}", diag)
                }
                if (!confirmed) {
                    return DeviceActionResult(
                        success = false,
                        verifiedState = "confirmation_required",
                        requiresUserAction = true,
                        message = "$diag Confirm if you want me to open the Wi-Fi quick panel to fix it."
                    )
                }
                requestWifiChange(enable = true).let {
                    it.copy(message = "$diag ${it.message}")
                }
            }
            "bluetooth" -> {
                val bt = getBluetoothStatus()
                val diag = "${bt.message}$settingsUiHint".trim()
                if (!applyFix) {
                    return DeviceActionResult(bt.success, "diagnosed:bluetooth:${bt.verifiedState}", diag, bt.requiresUserAction, bt.missingPermission)
                }
                if (!confirmed) {
                    return DeviceActionResult(
                        success = false,
                        verifiedState = "confirmation_required",
                        requiresUserAction = true,
                        message = "$diag Confirm if you want me to turn on or open Bluetooth settings."
                    )
                }
                requestBluetoothChange(enable = true)
            }
            "battery" -> {
                val snap = inspectBatterySnapshot()
                val ignoring = PermissionInspector.isBatteryOptimizationIgnored(context)
                val issues = buildList {
                    if (snap.isPowerSaveMode) add("System Battery Saver is ON (may throttle background wake/AI)")
                    if (!ignoring) add("MYRA is battery-restricted instead of Unrestricted")
                    if (snap.isLow) add("Battery is low at ${snap.percent}%")
                }
                val diag = if (issues.isEmpty()) {
                    "Battery health for MYRA is good: ${snap.percent}% battery, Battery Saver off, and Unrestricted battery enabled."
                } else {
                    "Root cause found: ${issues.joinToString("; ")}."
                }
                if (!applyFix || issues.isEmpty()) {
                    return DeviceActionResult(true, "diagnosed:battery", "$diag$settingsUiHint")
                }
                if (!confirmed) {
                    return DeviceActionResult(
                        success = false,
                        verifiedState = "confirmation_required",
                        requiresUserAction = true,
                        message = "$diag Confirm if you want me to open Battery Optimization / Battery Saver settings."
                    )
                }
                val opened = if (!ignoring) openSystemSettings("battery_optimization") else openSystemSettings("battery")
                opened.copy(
                    requiresUserAction = true,
                    message = "$diag ${opened.message} Android requires manual confirmation on system battery screens."
                )
            }
            "accessibility" -> {
                val status = getAccessibilityStatus()
                if (!applyFix || PermissionInspector.isAccessibilityServiceEnabled(context)) {
                    return DeviceActionResult(true, "diagnosed:accessibility", "${status.message}$settingsUiHint")
                }
                if (!confirmed) {
                    return DeviceActionResult(
                        success = false,
                        verifiedState = "confirmation_required",
                        requiresUserAction = true,
                        message = "${status.message} Confirm if you want me to open Accessibility Settings so you can enable MYRA."
                    )
                }
                openSystemSettings("accessibility").copy(requiresUserAction = true)
            }
            else -> {
                val audits = PermissionInspector.inspectAll(context)
                val missing = audits.filter {
                    val isPending = it.status == com.example.device.permissions.OsPermissionStatus.DENIED ||
                        it.status == com.example.device.permissions.OsPermissionStatus.PERMANENTLY_DENIED
                    isPending && it.id in setOf("mic", "notifications", "write_settings", "dnd_access", "write_contacts", "accessibility")
                }
                val wifi = getWifiStatus()
                val sound = getDndAndRingerStatus()
                val bat = getBatteryStatus()
                val summary = buildString {
                    append("System Settings Diagnosis: ${bat.message} ${wifi.message} ${sound.message}")
                    if (missing.isNotEmpty()) {
                        append(" Needs attention (${missing.size}): ${missing.joinToString(", ") { it.title }}.")
                    } else {
                        append(" All critical MYRA permissions and toggles are ready.")
                    }
                    append(settingsUiHint)
                }
                if (!applyFix || missing.isEmpty()) {
                    return DeviceActionResult(true, "diagnosed:general", summary)
                }
                if (!confirmed) {
                    return DeviceActionResult(
                        success = false,
                        verifiedState = "confirmation_required",
                        requiresUserAction = true,
                        message = "$summary Confirm if you want me to open the most urgent setting (${missing.first().title})."
                    )
                }
                openSystemSettings(missing.first().id)
            }
        }
    }

    private fun looksLikePhoneNumber(input: String): Boolean {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return false
        val hasLetter = trimmed.any { it.isLetter() }
        val hasDigit = trimmed.any { it.isDigit() }
        return !hasLetter && hasDigit
    }

    private sealed class RecipientResolution {
        data class Resolved(val phoneNumber: String, val contactName: String?) : RecipientResolution()
        data class Error(val result: DeviceActionResult) : RecipientResolution()
    }

    private fun resolvePhoneOrContact(rawRecipient: String, intentVerb: String): RecipientResolution {
        val trimmed = rawRecipient.trim()
        if (looksLikePhoneNumber(trimmed)) {
            val sanitized = trimmed.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
            return if (sanitized.isEmpty()) {
                RecipientResolution.Error(
                    DeviceActionResult(
                        success = false,
                        verifiedState = "invalid_phone",
                        message = "Please specify a valid phone number or saved contact name."
                    )
                )
            } else {
                RecipientResolution.Resolved(phoneNumber = sanitized, contactName = null)
            }
        }

        val search = searchContacts(trimmed)
        if (!search.permissionGranted) {
            return RecipientResolution.Error(
                DeviceActionResult(
                    success = false,
                    verifiedState = "contacts_permission_required",
                    requiresUserAction = true,
                    missingPermission = android.Manifest.permission.READ_CONTACTS,
                    message = "Contacts permission is needed to find '$trimmed' and $intentVerb them. Please allow Contacts permission when prompted."
                )
            )
        }

        if (search.matches.isEmpty()) {
            return RecipientResolution.Error(
                DeviceActionResult(
                    success = false,
                    verifiedState = "contact_not_found",
                    message = "I couldn't find a saved contact named '$trimmed' with a phone number."
                )
            )
        }

        val exactMatches = search.matches.filter { it.displayName.equals(trimmed, ignoreCase = true) }
        val chosen = if (exactMatches.isNotEmpty()) {
            exactMatches.first()
        } else {
            val distinctContacts = search.matches.distinctBy { it.contactId }
            if (distinctContacts.size > 1) {
                val options = distinctContacts.take(4).joinToString(", ") { "${it.displayName} (${it.phoneNumber})" }
                return RecipientResolution.Error(
                    DeviceActionResult(
                        success = false,
                        verifiedState = "ambiguous_contact",
                        requiresUserAction = true,
                        message = "I found multiple contacts matching '$trimmed': $options. Which contact should I $intentVerb?"
                    )
                )
            }
            search.matches.first()
        }

        val sanitized = chosen.phoneNumber.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (sanitized.isEmpty()) {
            return RecipientResolution.Error(
                DeviceActionResult(
                    success = false,
                    verifiedState = "invalid_contact_number",
                    message = "Contact '${chosen.displayName}' does not have a valid dialable phone number."
                )
            )
        }
        return RecipientResolution.Resolved(phoneNumber = sanitized, contactName = chosen.displayName)
    }

    private fun safeStartActivity(intent: Intent): Boolean {
        val launchIntent = Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(launchIntent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun communicate(
        action: String,
        recipient: String = "",
        subject: String = "",
        message: String = ""
    ): DeviceActionResult {
        val normalized = action.trim().lowercase()
        val cleanRecipient = recipient.trim()
        val cleanMessage = message.trim()
        val cleanSubject = subject.trim()

        return when (normalized) {
            "dial_call", "call", "dial" -> {
                if (cleanRecipient.isEmpty()) {
                    val dialerIntent = Intent(Intent.ACTION_DIAL)
                    if (safeStartActivity(dialerIntent)) {
                        DeviceActionResult(true, "dialer_opened", "Opened the Phone dialer.")
                    } else {
                        DeviceActionResult(false, "dialer_unavailable", "No Phone dialer app was found on this device.")
                    }
                } else {
                    when (val resolved = resolvePhoneOrContact(cleanRecipient, intentVerb = "call")) {
                        is RecipientResolution.Error -> resolved.result
                        is RecipientResolution.Resolved -> {
                            val sanitizedPhone = resolved.phoneNumber
                            val displayLabel = if (!resolved.contactName.isNullOrBlank()) {
                                "${resolved.contactName} ($sanitizedPhone)"
                            } else {
                                sanitizedPhone
                            }
                            val telUri = Uri.parse("tel:${sanitizedPhone.replace("#", "%23")}")
                            if (PermissionInspector.isCallPhoneGranted(context)) {
                                val callIntent = Intent(Intent.ACTION_CALL, telUri)
                                if (safeStartActivity(callIntent)) {
                                    return DeviceActionResult(
                                        success = true,
                                        verifiedState = "calling:$sanitizedPhone",
                                        message = "Calling $displayLabel now."
                                    )
                                }
                            }
                            val dialIntent = Intent(Intent.ACTION_DIAL, telUri)
                            val dialerOpened = safeStartActivity(dialIntent)
                            if (dialerOpened) {
                                DeviceActionResult(
                                    success = true,
                                    verifiedState = "dialer_opened:$sanitizedPhone",
                                    requiresUserAction = true,
                                    missingPermission = if (!PermissionInspector.isCallPhoneGranted(context)) {
                                        android.Manifest.permission.CALL_PHONE
                                    } else null,
                                    message = if (!PermissionInspector.isCallPhoneGranted(context)) {
                                        "Opened the Phone dialer with $displayLabel ready. Grant Phone permission so MYRA can place calls directly."
                                    } else {
                                        "Opened the Phone dialer ready to call $displayLabel."
                                    }
                                )
                            } else {
                                DeviceActionResult(
                                    success = false,
                                    verifiedState = "dialer_unavailable",
                                    requiresUserAction = !PermissionInspector.isCallPhoneGranted(context),
                                    missingPermission = if (!PermissionInspector.isCallPhoneGranted(context)) {
                                        android.Manifest.permission.CALL_PHONE
                                    } else null,
                                    message = "Could not launch the Phone app to call $displayLabel."
                                )
                            }
                        }
                    }
                }
            }
            "send_sms", "sms", "text" -> {
                var resolvedPhone = ""
                var contactLabel = ""
                if (cleanRecipient.isNotEmpty()) {
                    when (val resolved = resolvePhoneOrContact(cleanRecipient, intentVerb = "message")) {
                        is RecipientResolution.Error -> return resolved.result
                        is RecipientResolution.Resolved -> {
                            resolvedPhone = resolved.phoneNumber
                            contactLabel = resolved.contactName?.let { "$it ($resolvedPhone)" } ?: resolvedPhone
                        }
                    }
                }
                if (resolvedPhone.isEmpty() && cleanMessage.isEmpty()) {
                    return DeviceActionResult(
                        success = false,
                        verifiedState = "missing_sms_details",
                        message = "Please specify a contact name, phone number, or message text for the SMS."
                    )
                }
                val smsUri = if (resolvedPhone.isNotEmpty()) Uri.parse("smsto:$resolvedPhone") else Uri.parse("smsto:")
                val intent = Intent(Intent.ACTION_SENDTO, smsUri).apply {
                    if (cleanMessage.isNotEmpty()) putExtra("sms_body", cleanMessage)
                }
                if (safeStartActivity(intent)) {
                    DeviceActionResult(
                        success = true,
                        verifiedState = "sms_composer_opened",
                        requiresUserAction = true,
                        message = "Opened Messages with your SMS draft${if (contactLabel.isNotEmpty()) " for $contactLabel" else ""}."
                    )
                } else {
                    DeviceActionResult(false, "sms_unavailable", "No SMS messaging app was found on this device.")
                }
            }
            "send_whatsapp", "whatsapp" -> {
                var digitsOnly = ""
                var displayTarget = cleanRecipient
                if (cleanRecipient.isNotEmpty()) {
                    when (val resolved = resolvePhoneOrContact(cleanRecipient, intentVerb = "WhatsApp")) {
                        is RecipientResolution.Error -> return resolved.result
                        is RecipientResolution.Resolved -> {
                            digitsOnly = resolved.phoneNumber.filter { it.isDigit() }
                            displayTarget = resolved.contactName?.let { "$it (${resolved.phoneNumber})" }
                                ?: resolved.phoneNumber
                        }
                    }
                }
                if (digitsOnly.isNotEmpty()) {
                    val url = buildString {
                        append("https://wa.me/$digitsOnly")
                        if (cleanMessage.isNotEmpty()) {
                            append("?text=${Uri.encode(cleanMessage)}")
                        }
                    }
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    if (safeStartActivity(intent)) {
                        DeviceActionResult(
                            success = true,
                            verifiedState = "whatsapp_chat_opened",
                            requiresUserAction = true,
                            message = "Opened WhatsApp chat for $displayTarget with your message ready."
                        )
                    } else {
                        DeviceActionResult(false, "whatsapp_unavailable", "Could not open WhatsApp or browser for $displayTarget.")
                    }
                } else {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, cleanMessage)
                        setPackage("com.whatsapp")
                    }
                    if (safeStartActivity(shareIntent)) {
                        DeviceActionResult(
                            success = true,
                            verifiedState = "whatsapp_share_opened",
                            requiresUserAction = true,
                            message = "Opened WhatsApp so you can pick the contact and send your message."
                        )
                    } else {
                        DeviceActionResult(false, "whatsapp_unavailable", "WhatsApp does not appear to be installed on this device.")
                    }
                }
            }
            "send_email", "email", "mail" -> {
                return try {
                    val mailUri = if (cleanRecipient.contains("@")) {
                        Uri.parse("mailto:${Uri.encode(cleanRecipient)}")
                    } else {
                        Uri.parse("mailto:")
                    }
                    val intent = Intent(Intent.ACTION_SENDTO, mailUri).apply {
                        if (cleanSubject.isNotEmpty()) putExtra(Intent.EXTRA_SUBJECT, cleanSubject)
                        if (cleanMessage.isNotEmpty()) putExtra(Intent.EXTRA_TEXT, cleanMessage)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                    DeviceActionResult(
                        success = true,
                        verifiedState = "email_composer_opened",
                        requiresUserAction = true,
                        message = "Opened your email composer with the draft ready."
                    )
                } catch (e: Exception) {
                    DeviceActionResult(false, "error", "No email app was found on this device: ${e.localizedMessage}")
                }
            }
            else -> DeviceActionResult(false, "unsupported", "Unsupported communication action '$action'.")
        }
    }

    fun scheduleCalendarEvent(
        title: String,
        startMillis: Long,
        endMillis: Long,
        location: String = "",
        description: String = "",
        attendeeEmail: String = ""
    ): DeviceActionResult {
        val cleanTitle = title.trim().ifBlank { "MYRA Scheduled Event" }
        return try {
            val intent = Intent(Intent.ACTION_INSERT).apply {
                data = CalendarContract.Events.CONTENT_URI
                putExtra(CalendarContract.Events.TITLE, cleanTitle)
                putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMillis)
                putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMillis.coerceAtLeast(startMillis + 15 * 60_000L))
                if (location.isNotBlank()) putExtra(CalendarContract.Events.EVENT_LOCATION, location.trim())
                if (description.isNotBlank()) putExtra(CalendarContract.Events.DESCRIPTION, description.trim())
                if (attendeeEmail.contains("@")) putExtra(Intent.EXTRA_EMAIL, attendeeEmail.trim())
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            DeviceActionResult(
                success = true,
                verifiedState = "calendar_draft_opened",
                requiresUserAction = true,
                message = "Opened Calendar with '$cleanTitle' ready to save."
            )
        } catch (e: Exception) {
            DeviceActionResult(
                success = false,
                verifiedState = "calendar_unavailable",
                message = "Could not open Calendar app: ${e.localizedMessage}"
            )
        }
    }

    suspend fun controlYouTube(action: String, query: String = ""): DeviceActionResult {
        val normalized = action.trim().lowercase()
        val cleanQuery = query.trim()

        if (normalized == "open" || normalized == "open_youtube") {
            return openYouTubeApp()
        }

        if (normalized == "search") {
            if (cleanQuery.isEmpty()) {
                return openYouTubeApp()
            }
            return searchAndNavigate("youtube_search", cleanQuery)
        }

        if (normalized == "play_video" ||
            normalized == "play_song" ||
            normalized == "watch" ||
            normalized == "search_and_play" ||
            (normalized == "play" && cleanQuery.isNotEmpty())
        ) {
            if (cleanQuery.isEmpty()) {
                val service = MyraAccessibilityService.instance
                if (service != null && service.isYouTubeActive()) {
                    return service.controlYouTube("play")
                }
                return controlMediaPlayback("play")
            }

            // 1. Resolve exact playable video ID (direct URL/ID or top organic YouTube video result)
            //    so YouTube opens straight into the player instead of stopping on the search results list.
            val directVideoId = extractDirectYouTubeVideoId(cleanQuery)
            val resolvedVideoId = directVideoId ?: runCatching {
                youtubeVideoLookupOverride?.invoke(cleanQuery) ?: fetchTopYouTubeVideoId(cleanQuery)
            }.getOrNull()

            if (!resolvedVideoId.isNullOrBlank()) {
                val directLaunch = launchYouTubeVideoById(resolvedVideoId, cleanQuery)
                if (directLaunch.success) {
                    return directLaunch
                }
            }

            // 2. Offline / lookup-unavailable fallback: open search results & auto-tap best organic match via Accessibility
            val searchRes = searchAndNavigate("youtube_search", cleanQuery)
            if (!searchRes.success) return searchRes

            val service = MyraAccessibilityService.instance
            if (service != null) {
                repeat(12) {
                    delay(300L)
                    if (service.isYouTubeActive()) return@repeat
                }
                if (service.isYouTubeActive()) {
                    delay(450L)
                    val tapRes = service.controlYouTube("play_matching_video", cleanQuery)
                    if (tapRes.success) {
                        return DeviceActionResult(
                            success = true,
                            verifiedState = tapRes.verifiedState,
                            message = tapRes.message
                        )
                    }
                    return tapRes
                }
            }
            return DeviceActionResult(
                success = true,
                verifiedState = searchRes.verifiedState,
                requiresUserAction = service == null,
                message = "Opened YouTube search for '$cleanQuery'. Tap the video you want to play, or enable Accessibility for auto-tap when direct lookup is offline."
            )
        }

        val playbackMediaActions = setOf("play", "pause", "play_pause", "next", "previous", "forward", "rewind")
        val service = MyraAccessibilityService.instance
        if (service != null && service.isYouTubeActive()) {
            val accResult = service.controlYouTube(normalized)
            if (accResult.success || normalized !in playbackMediaActions) {
                return accResult
            }
        }

        if (normalized in playbackMediaActions) {
            return controlMediaPlayback(normalized)
        }

        val enabled = PermissionInspector.isAccessibilityServiceEnabled(context)
        if (!enabled || service == null) {
            PermissionInspector.openAccessibilitySettings(context)
            return DeviceActionResult(
                success = false,
                verifiedState = "accessibility_service_required",
                requiresUserAction = true,
                missingPermission = "ACCESSIBILITY_SERVICE",
                message = "Accessibility permission is needed for YouTube UI actions like Skip Ad, Like, Subscribe, Fullscreen, or Shorts. Enable 'MYRA Voice Automation & Screen' in Accessibility Settings and try again."
            )
        }

        if (!service.isYouTubeActive()) {
            openYouTubeApp()
            repeat(12) {
                delay(350L)
                if (service.isYouTubeActive()) return@repeat
            }
        }
        return service.controlYouTube(normalized)
    }

    private fun openYouTubeApp(): DeviceActionResult {
        val pm = context.packageManager
        val launchIntent = pm.getLaunchIntentForPackage(MyraAccessibilityService.YOUTUBE_PACKAGE)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(launchIntent) }.isSuccess) {
                return DeviceActionResult(
                    success = true,
                    verifiedState = "youtube_app_opened",
                    message = "Opened YouTube."
                )
            }
        }
        return try {
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://m.youtube.com"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(webIntent)
            DeviceActionResult(
                success = true,
                verifiedState = "youtube_web_opened",
                message = "YouTube app is unavailable, so I opened mobile YouTube in your browser."
            )
        } catch (e: Exception) {
            DeviceActionResult(
                success = false,
                verifiedState = "youtube_unavailable",
                message = "Could not open YouTube: ${e.localizedMessage}"
            )
        }
    }

    fun searchAndNavigate(mode: String, query: String, travelMode: String = ""): DeviceActionResult {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) {
            return DeviceActionResult(false, "missing_query", "Please tell me what to search or where to navigate.")
        }
        return when (mode.trim().lowercase()) {
            "open_url", "url" -> {
                val normalizedUrl = if (cleanQuery.startsWith("http://", true) || cleanQuery.startsWith("https://", true)) {
                    cleanQuery
                } else {
                    "https://$cleanQuery"
                }
                try {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalizedUrl))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    DeviceActionResult(true, "opened_url", "Opened $normalizedUrl.")
                } catch (e: Exception) {
                    DeviceActionResult(false, "error", "Could not open URL: ${e.localizedMessage}")
                }
            }
            "maps_search", "maps", "nearby" -> {
                try {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(cleanQuery)}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    DeviceActionResult(true, "maps_opened", "Opened Maps searching for '$cleanQuery'.")
                } catch (e: Exception) {
                    DeviceActionResult(false, "error", "Could not open Maps: ${e.localizedMessage}")
                }
            }
            "navigate_to", "navigate", "directions" -> {
                val (navCode, dirTravelMode, readableMode) = when (travelMode.trim().lowercase()) {
                    "walking", "walk", "foot" -> Triple("w", "walking", "walking ")
                    "two_wheeler", "bike", "motorcycle", "motorbike" -> Triple("l", "driving", "two-wheeler ")
                    "bicycling", "bicycle", "cycling" -> Triple("b", "bicycling", "cycling ")
                    "transit", "bus", "train", "public_transit" -> Triple("r", "transit", "transit ")
                    "driving", "car", "drive" -> Triple("d", "driving", "driving ")
                    else -> Triple("", "", "")
                }
                val encodedDest = Uri.encode(cleanQuery)
                val navUri = Uri.parse(
                    buildString {
                        append("google.navigation:q=").append(encodedDest)
                        if (navCode.isNotEmpty()) append("&mode=").append(navCode)
                    }
                )
                val dirUrl = buildString {
                    append("https://www.google.com/maps/dir/?api=1&destination=").append(encodedDest)
                    if (dirTravelMode.isNotEmpty()) append("&travelmode=").append(dirTravelMode)
                }
                val mapsAppNav = Intent(Intent.ACTION_VIEW, navUri)
                    .setPackage("com.google.android.apps.maps")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val genericNav = Intent(Intent.ACTION_VIEW, navUri)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val webDirections = Intent(Intent.ACTION_VIEW, Uri.parse(dirUrl))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val geoFallback = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encodedDest"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

                val pm = context.packageManager
                val candidates = listOf(
                    mapsAppNav to ("navigation_started" to "Started Google Maps ${readableMode}navigation to '$cleanQuery'."),
                    genericNav to ("navigation_started" to "Started Maps ${readableMode}navigation to '$cleanQuery'."),
                    webDirections to ("maps_directions_opened" to "Opened ${readableMode}directions to '$cleanQuery' in Google Maps."),
                    geoFallback to ("maps_directions_opened" to "Opened '$cleanQuery' in Maps.")
                )
                val prioritized = candidates.partition { it.first.resolveActivity(pm) != null }
                    .let { (resolved, unresolved) -> resolved + unresolved }
                for ((intent, outcome) in prioritized) {
                    if (runCatching { context.startActivity(intent) }.isSuccess) {
                        return DeviceActionResult(true, outcome.first, outcome.second)
                    }
                }
                DeviceActionResult(false, "error", "Could not open turn-by-turn navigation for '$cleanQuery'.")
            }
            "youtube_search", "youtube" -> {
                val searchUri = Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(cleanQuery)}")
                val pm = context.packageManager
                val appSearchIntent = Intent(Intent.ACTION_VIEW, searchUri)
                    .setPackage(MyraAccessibilityService.YOUTUBE_PACKAGE)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val genericSearchIntent = Intent(Intent.ACTION_VIEW, searchUri)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (appSearchIntent.resolveActivity(pm) != null &&
                    runCatching { context.startActivity(appSearchIntent) }.isSuccess
                ) {
                    DeviceActionResult(true, "youtube_opened", "Opened YouTube search for '$cleanQuery'.")
                } else {
                    try {
                        context.startActivity(genericSearchIntent)
                        DeviceActionResult(true, "youtube_opened", "Opened YouTube search for '$cleanQuery'.")
                    } catch (e: Exception) {
                        DeviceActionResult(false, "error", "Could not open YouTube: ${e.localizedMessage}")
                    }
                }
            }
            "play_music", "music" -> {
                try {
                    val musicIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                        putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                        putExtra(android.app.SearchManager.QUERY, cleanQuery)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(musicIntent)
                    DeviceActionResult(true, "music_search_sent", "Requested your music player to play '$cleanQuery'.")
                } catch (e: Exception) {
                    DeviceActionResult(false, "error", "No music player handled search for '$cleanQuery': ${e.localizedMessage}")
                }
            }
            else -> {
                try {
                    val webIntent = Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://www.google.com/search?q=${Uri.encode(cleanQuery)}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(webIntent)
                    DeviceActionResult(true, "web_search_opened", "Opened Google Search for '$cleanQuery'.")
                } catch (e: Exception) {
                    DeviceActionResult(false, "error", "Could not open web search: ${e.localizedMessage}")
                }
            }
        }
    }

    fun manageClipboard(action: String, text: String = ""): DeviceActionResult {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            ?: return DeviceActionResult(false, "clipboard_unavailable", "Android Clipboard service is unavailable.")
        val normalized = action.trim().lowercase()
        return when (normalized) {
            "write", "copy", "set" -> {
                val payload = text.trim()
                if (payload.isEmpty()) {
                    return DeviceActionResult(false, "empty_text", "Please provide text to copy to the clipboard.")
                }
                try {
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("MYRA", payload))
                    DeviceActionResult(
                        success = true,
                        verifiedState = "copied:${payload.length}",
                        message = "Copied text (${payload.length} chars) to clipboard."
                    )
                } catch (e: Exception) {
                    DeviceActionResult(false, "error", "Could not write to clipboard: ${e.localizedMessage}")
                }
            }
            "clear", "empty" -> {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        clipboard.clearPrimaryClip()
                    } else {
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("MYRA", ""))
                    }
                    DeviceActionResult(true, "clipboard_cleared", "Cleared the device clipboard.")
                } catch (e: Exception) {
                    DeviceActionResult(false, "error", "Could not clear clipboard: ${e.localizedMessage}")
                }
            }
            else -> {
                try {
                    val clip = clipboard.primaryClip
                    val clipText = if (clip != null && clip.itemCount > 0) {
                        clip.getItemAt(0).coerceToText(context)?.toString()?.trim().orEmpty()
                    } else {
                        ""
                    }
                    if (clipText.isBlank()) {
                        DeviceActionResult(
                            success = false,
                            verifiedState = "clipboard_empty_or_restricted",
                            message = "Your clipboard appears empty (note: Android restricts reading clipboard while MYRA is in the background)."
                        )
                    } else {
                        DeviceActionResult(
                            success = true,
                            verifiedState = clipText.take(1500),
                            message = "Clipboard contents: $clipText"
                        )
                    }
                } catch (e: SecurityException) {
                    DeviceActionResult(
                        success = false,
                        verifiedState = "clipboard_background_restricted",
                        message = "Android blocks reading the clipboard from background apps. Open MYRA to read clipboard text."
                    )
                } catch (e: Exception) {
                    DeviceActionResult(false, "error", "Could not read clipboard: ${e.localizedMessage}")
                }
            }
        }
    }

    fun executeSmartRoutine(routineId: String): DeviceActionResult {
        val steps = mutableListOf<String>()
        var anySuccess = false
        var missingPerm: String? = null
        var needsUser = false

        when (routineId.trim().uppercase()) {
            "FOCUS_MODE" -> {
                val dnd = setDoNotDisturb(true)
                steps += dnd.message
                if (dnd.success) anySuccess = true else {
                    if (!dnd.missingPermission.isNullOrBlank()) missingPerm = dnd.missingPermission
                    if (dnd.requiresUserAction) needsUser = true
                }
                val vol = setVolume("media", 15)
                steps += vol.message
                if (vol.success) anySuccess = true
            }
            "SLEEP_NIGHT_MODE" -> {
                val dnd = setDoNotDisturb(true)
                steps += dnd.message
                if (dnd.success) anySuccess = true else {
                    if (!dnd.missingPermission.isNullOrBlank()) missingPerm = dnd.missingPermission
                    if (dnd.requiresUserAction) needsUser = true
                }
                val bright = setBrightness(18)
                steps += bright.message
                if (bright.success) anySuccess = true else {
                    if (missingPerm == null && !bright.missingPermission.isNullOrBlank()) missingPerm = bright.missingPermission
                    if (bright.requiresUserAction) needsUser = true
                }
                val vol = setVolume("media", 10)
                steps += vol.message
                if (vol.success) anySuccess = true
            }
            "BATTERY_SAVER_ROUTINE" -> {
                val bright = setBrightness(25)
                steps += bright.message
                if (bright.success) anySuccess = true else if (!bright.missingPermission.isNullOrBlank()) {
                    missingPerm = bright.missingPermission
                    needsUser = true
                }
                val vol = setVolume("media", 25)
                steps += vol.message
                if (vol.success) anySuccess = true
                val bat = getBatteryStatus(DEFAULT_LOW_BATTERY_THRESHOLD)
                steps += bat.message
                if (bat.success) anySuccess = true
            }
            "DRIVING_PREP" -> {
                val vol = setVolume("media", 80)
                steps += vol.message
                if (vol.success) anySuccess = true
                val bt = getBluetoothStatus()
                steps += bt.message
                if (bt.success) anySuccess = true
                val net = getNetworkStatus()
                steps += net.message
                if (net.success) anySuccess = true
            }
            else -> {
                val bat = getBatteryStatus(DEFAULT_LOW_BATTERY_THRESHOLD)
                val net = getNetworkStatus()
                steps += bat.message
                steps += net.message
                anySuccess = bat.success || net.success
            }
        }

        return DeviceActionResult(
            success = anySuccess,
            verifiedState = "routine:${routineId.trim().uppercase()}",
            requiresUserAction = needsUser,
            missingPermission = missingPerm,
            message = steps.joinToString(" ")
        )
    }

    private fun launchYouTubeVideoById(videoId: String, queryLabel: String): DeviceActionResult {
        val pm = context.packageManager
        val appDeepLink = Intent(Intent.ACTION_VIEW, Uri.parse("vnd.youtube:$videoId"))
            .setPackage(MyraAccessibilityService.YOUTUBE_PACKAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val appWatchIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$videoId"))
            .setPackage(MyraAccessibilityService.YOUTUBE_PACKAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val genericWatchIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$videoId"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        val candidates = listOf(appDeepLink, appWatchIntent, genericWatchIntent)
        val prioritized = candidates.partition { it.resolveActivity(pm) != null }
            .let { (resolved, unresolved) -> resolved + unresolved }

        for (intent in prioritized) {
            if (runCatching { context.startActivity(intent) }.isSuccess) {
                return DeviceActionResult(
                    success = true,
                    verifiedState = "youtube_video_playing:$videoId",
                    message = "Playing '$queryLabel' on YouTube."
                )
            }
        }
        return DeviceActionResult(
            success = false,
            verifiedState = "youtube_unavailable",
            message = "Could not launch YouTube playback for '$queryLabel'."
        )
    }

    private suspend fun fetchTopYouTubeVideoId(query: String): String? = withContext(Dispatchers.IO) {
        withTimeoutOrNull(4_000L) {
            val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
            val urls = listOf(
                "https://www.youtube.com/results?search_query=$encoded&sp=EgIQAQ%253D%253D",
                "https://www.youtube.com/results?search_query=$encoded"
            )
            for (url in urls) {
                val html = runCatching {
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 2_600
                        readTimeout = 2_800
                        instanceFollowRedirects = true
                        setRequestProperty(
                            "User-Agent",
                            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
                        )
                        setRequestProperty("Accept-Language", "en-US,en;q=0.9")
                    }
                    try {
                        if (conn.responseCode in 200..299) {
                            conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                                val buf = CharArray(8192)
                                val sb = StringBuilder()
                                var total = 0
                                while (total < 600_000) {
                                    val n = reader.read(buf)
                                    if (n <= 0) break
                                    sb.appendRange(buf, 0, n)
                                    total += n
                                }
                                sb.toString()
                            }
                        } else {
                            null
                        }
                    } finally {
                        conn.disconnect()
                    }
                }.getOrNull()
                val extracted = html?.let { extractTopVideoIdFromHtml(it, query) }
                if (!extracted.isNullOrBlank()) return@withTimeoutOrNull extracted
            }
            null
        }
    }

    private fun resolveAudioStream(streamName: String): Pair<Int, String> =
        when (streamName.trim().lowercase()) {
            "alarm", "alarms" -> AudioManager.STREAM_ALARM to "Alarm"
            "ring", "ringtone", "ringer" -> AudioManager.STREAM_RING to "Ringtone"
            "notification", "notifications" -> AudioManager.STREAM_NOTIFICATION to "Notification"
            "call", "voice", "voice_call" -> AudioManager.STREAM_VOICE_CALL to "Call"
            else -> AudioManager.STREAM_MUSIC to "Media"
        }

    companion object {
        private const val TAG = "DeviceCommandEngine"
        const val DEFAULT_LOW_BATTERY_THRESHOLD = 20
        const val CRITICAL_LOW_BATTERY_THRESHOLD = 10

        private val DIRECT_YOUTUBE_ID_REGEX = Regex(
            """(?:vnd\.youtube:|youtube\.com/(?:watch\?[^\s#]*[&?]v=|watch\?v=|shorts/|live/|embed/)|youtu\.be/)([A-Za-z0-9_-]{11})""",
            RegexOption.IGNORE_CASE
        )
        private val VIDEO_RENDERER_ID_REGEX = Regex(
            """"(?:videoRenderer|compactVideoRenderer)"\s*:\s*\{[^\n]{0,220}?"videoId"\s*:\s*"([A-Za-z0-9_-]{11})""""
        )
        private val VIDEO_RENDERER_START_REGEX = Regex(
            """"(?:videoRenderer|compactVideoRenderer|promotedVideoRenderer|adSlotRenderer)"\s*:\s*\{"""
        )
        private val RENDERER_VIDEO_ID_INNER = Regex(""""videoId"\s*:\s*"([A-Za-z0-9_-]{11})"""")
        private val RENDERER_TITLE_TEXT_INNER = Regex(""""title"\s*:\s*\{\s*"runs"\s*:\s*\[\s*\{\s*"text"\s*:\s*"([^"]{2,180})"""")
        private val WATCH_HREF_ID_REGEX = Regex(
            """/watch\?v=([A-Za-z0-9_-]{11})"""
        )

        fun extractDirectYouTubeVideoId(input: String): String? {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return null
            return DIRECT_YOUTUBE_ID_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
        }

        fun extractTopVideoIdFromHtml(html: String, query: String = ""): String? {
            if (html.isBlank()) return null
            // Collect organic renderer blocks (explicitly ignoring promotedVideoRenderer / adSlotRenderer blocks)
            val candidates = mutableListOf<Pair<String, Double>>()
            for (match in VIDEO_RENDERER_START_REGEX.findAll(html)) {
                val startIdx = match.range.first
                val endIdx = minOf(startIdx + 1400, html.length)
                val block = html.substring(startIdx, endIdx)
                val lowerBlock = block.lowercase()
                val headerLower = match.value.lowercase()
                if ("promotedvideorenderer" in headerLower || "adslotrenderer" in headerLower ||
                    "adbadge" in lowerBlock || "sponsored" in lowerBlock
                ) {
                    continue
                }
                val id = RENDERER_VIDEO_ID_INNER.find(block)?.groupValues?.getOrNull(1) ?: continue
                val title = RENDERER_TITLE_TEXT_INNER.find(block)?.groupValues?.getOrNull(1).orEmpty()
                val score = if (query.isNotBlank() && title.isNotBlank()) {
                    MyraAccessibilityService.scoreYouTubeTitleMatch(title, query)
                } else {
                    0.5
                }
                candidates += id to score
            }
            if (candidates.isNotEmpty()) {
                return candidates.maxByOrNull { it.second }?.first
            }
            VIDEO_RENDERER_ID_REGEX.find(html)?.groupValues?.getOrNull(1)?.let { return it }
            WATCH_HREF_ID_REGEX.find(html)?.groupValues?.getOrNull(1)?.let { return it }
            return null
        }
    }
}
