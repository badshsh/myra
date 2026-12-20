package com.example.device.permissions

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.admin.DevicePolicyManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import android.service.voice.VoiceInteractionService
import android.view.accessibility.AccessibilityManager
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.example.assistant.MyraVoiceInteractionService
import com.example.device.MyraAccessibilityService
import com.example.device.MyraDeviceAdminReceiver

enum class PermissionCategory(val title: String, val description: String) {
    AUDIO("Audio & Voice", "Controls real-time MYRA Live voice capture and speech"),
    NOTIFICATIONS("Notifications & Alerts", "Displays foreground voice controls, reminders, and alarms"),
    DEVICE("Device, Location, Contacts & Camera", "Supports calling contacts, GPS navigation, Camera Vision, Bluetooth audio, and hardware flashlight"),
    FILES("Files & Storage", "Enables access to documents, photos, audio, video, and device files"),
    SCHEDULING("Scheduling & Exact Alarms", "Ensures alarms, timers, and reminders fire reliably on time"),
    SPECIAL_ACCESS("Special System Access", "System settings for default assistant, screen automation, modify system settings, and unrestricted battery")
}

enum class OsPermissionStatus(val label: String) {
    GRANTED("Granted"),
    DENIED("Not Granted"),
    PERMANENTLY_DENIED("Blocked in Settings"),
    NOT_REQUIRED("Ready (Built-in)"),
    UNSUPPORTED("Hardware Unsupported")
}

enum class PermissionActionType {
    RUNTIME_PERMISSION,
    RUNTIME_PERMISSION_GROUP,
    DEFAULT_ASSISTANT_ROLE,
    EXACT_ALARM_SETTINGS,
    DEVICE_ADMIN_SETTINGS,
    ACCESSIBILITY_SETTINGS,
    DND_POLICY_SETTINGS,
    WRITE_SETTINGS_ACCESS,
    BATTERY_OPTIMIZATION_SETTINGS,
    OVERLAY_PERMISSION,
    ALL_FILES_ACCESS,
    APP_DETAILS_SETTINGS,
    NONE
}

data class PermissionAuditItem(
    val id: String,
    val title: String,
    val category: PermissionCategory,
    val status: OsPermissionStatus,
    val whyNeeded: String,
    val howToRevoke: String,
    val runtimePermission: String? = null,
    val runtimePermissions: List<String> = emptyList(),
    val actionType: PermissionActionType = PermissionActionType.NONE
)

object PermissionInspector {

    fun inspectAll(
        context: Context,
        previouslyAskedRuntimePerms: Set<String> = emptySet()
    ): List<PermissionAuditItem> {
        val activity = context.findActivity()
        val items = mutableListOf<PermissionAuditItem>()

        // 1. Audio
        items += inspectRuntime(
            context = context,
            activity = activity,
            previouslyAsked = previouslyAskedRuntimePerms,
            id = "mic",
            title = "Microphone (RECORD_AUDIO)",
            category = PermissionCategory.AUDIO,
            permission = Manifest.permission.RECORD_AUDIO,
            whyNeeded = "Streams your live voice to MYRA Live and enables hands-free voice commands.",
            howToRevoke = "Revoke anytime in Android Settings -> Apps -> MYRA -> Permissions -> Microphone."
        )

        // 1b. Camera Vision
        val hasAnyCamera = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        if (hasAnyCamera) {
            items += inspectRuntime(
                context = context,
                activity = activity,
                previouslyAsked = previouslyAskedRuntimePerms,
                id = "camera",
                title = "Camera Vision (CAMERA)",
                category = PermissionCategory.DEVICE,
                permission = Manifest.permission.CAMERA,
                whyNeeded = "Powers MYRA Camera Vision for live visual assistance in Voice Mode and photo Q&A in Chat.",
                howToRevoke = "Revoke anytime in Android Settings -> Apps -> MYRA -> Permissions -> Camera."
            )
        } else {
            items += PermissionAuditItem(
                id = "camera",
                title = "Camera Vision",
                category = PermissionCategory.DEVICE,
                status = OsPermissionStatus.UNSUPPORTED,
                whyNeeded = "Powers MYRA Camera Vision for live visual assistance and photo Q&A.",
                howToRevoke = "Camera hardware was not detected on this device."
            )
        }

        // 1c. Contacts & Direct Phone Calling
        items += inspectRuntime(
            context = context,
            activity = activity,
            previouslyAsked = previouslyAskedRuntimePerms,
            id = "contacts",
            title = "Contacts (READ_CONTACTS)",
            category = PermissionCategory.DEVICE,
            permission = Manifest.permission.READ_CONTACTS,
            whyNeeded = "Lets MYRA look up saved names from your Contacts when you ask to call, text, or WhatsApp someone.",
            howToRevoke = "Revoke anytime in Android Settings -> Apps -> MYRA -> Permissions -> Contacts."
        )

        items += inspectRuntime(
            context = context,
            activity = activity,
            previouslyAsked = previouslyAskedRuntimePerms,
            id = "write_contacts",
            title = "Save Contacts (WRITE_CONTACTS)",
            category = PermissionCategory.DEVICE,
            permission = Manifest.permission.WRITE_CONTACTS,
            whyNeeded = "Lets MYRA create and save new contacts safely after your confirmation.",
            howToRevoke = "Revoke anytime in Android Settings -> Apps -> MYRA -> Permissions -> Contacts."
        )

        items += inspectRuntime(
            context = context,
            activity = activity,
            previouslyAsked = previouslyAskedRuntimePerms,
            id = "call_phone",
            title = "Make Phone Calls (CALL_PHONE)",
            category = PermissionCategory.DEVICE,
            permission = Manifest.permission.CALL_PHONE,
            whyNeeded = "Allows MYRA to place phone calls immediately by voice or chat command without extra dialer taps.",
            howToRevoke = "Revoke anytime in Android Settings -> Apps -> MYRA -> Permissions -> Phone."
        )

        items += inspectRuntimeGroup(
            context = context,
            activity = activity,
            previouslyAsked = previouslyAskedRuntimePerms,
            id = "location",
            title = "Location (GPS & Navigation)",
            category = PermissionCategory.DEVICE,
            permissions = listOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ),
            whyNeeded = "Helps MYRA find nearby places and launch accurate turn-by-turn navigation from your current position.",
            howToRevoke = "Revoke anytime in Android Settings -> Apps -> MYRA -> Permissions -> Location."
        )

        // 2. Notifications
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            items += inspectRuntime(
                context = context,
                activity = activity,
                previouslyAsked = previouslyAskedRuntimePerms,
                id = "notifications",
                title = "Notifications (POST_NOTIFICATIONS)",
                category = PermissionCategory.NOTIFICATIONS,
                permission = Manifest.permission.POST_NOTIFICATIONS,
                whyNeeded = "Shows active background voice controls, scheduled reminders, and ringing alarms.",
                howToRevoke = "Disable in Android Settings -> Apps -> MYRA -> Notifications."
            )
        } else {
            items += PermissionAuditItem(
                id = "notifications",
                title = "Notifications",
                category = PermissionCategory.NOTIFICATIONS,
                status = OsPermissionStatus.NOT_REQUIRED,
                whyNeeded = "Shows background voice controls, scheduled reminders, and ringing alarms.",
                howToRevoke = "Manage notification channels in Android App Settings.",
                actionType = PermissionActionType.APP_DETAILS_SETTINGS
            )
        }

        // 3. Device & Bluetooth
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            items += inspectRuntime(
                context = context,
                activity = activity,
                previouslyAsked = previouslyAskedRuntimePerms,
                id = "bluetooth",
                title = "Bluetooth Devices (BLUETOOTH_CONNECT)",
                category = PermissionCategory.DEVICE,
                permission = Manifest.permission.BLUETOOTH_CONNECT,
                whyNeeded = "Checks Bluetooth connection state and detects Bluetooth headset/audio changes.",
                howToRevoke = "Revoke Nearby Devices permission in Android Settings -> Apps -> MYRA -> Permissions."
            )
        } else {
            items += PermissionAuditItem(
                id = "bluetooth",
                title = "Bluetooth Devices",
                category = PermissionCategory.DEVICE,
                status = OsPermissionStatus.NOT_REQUIRED,
                whyNeeded = "Checks Bluetooth audio routing and automation state changes.",
                howToRevoke = "Manage Bluetooth permissions in Android App Settings."
            )
        }

        val hasFlash = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)
        items += PermissionAuditItem(
            id = "flashlight",
            title = "Device Flashlight Control",
            category = PermissionCategory.DEVICE,
            status = if (hasFlash) OsPermissionStatus.NOT_REQUIRED else OsPermissionStatus.UNSUPPORTED,
            whyNeeded = "Lets MYRA turn your phone's torch on or off via CameraManager without needing camera recording.",
            howToRevoke = "Flashlight control only runs when explicitly triggered by MYRA."
        )

        // 3b. Files & Storage
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val allFilesGranted = isAllFilesAccessGranted(context)
            items += PermissionAuditItem(
                id = "all_files_access",
                title = "All Files Access (MANAGE_EXTERNAL_STORAGE)",
                category = PermissionCategory.FILES,
                status = if (allFilesGranted) OsPermissionStatus.GRANTED else OsPermissionStatus.DENIED,
                whyNeeded = "Grants full device file access so MYRA can read, organize, and manage documents or downloads across folders.",
                howToRevoke = "Revoke anytime in Android Settings -> Apps -> Special app access -> All files access -> MYRA.",
                actionType = PermissionActionType.ALL_FILES_ACCESS
            )
        } else {
            items += inspectRuntime(
                context = context,
                activity = activity,
                previouslyAsked = previouslyAskedRuntimePerms,
                id = "all_files_access",
                title = "Storage Write Access (WRITE_EXTERNAL_STORAGE)",
                category = PermissionCategory.FILES,
                permission = Manifest.permission.WRITE_EXTERNAL_STORAGE,
                whyNeeded = "Lets MYRA read and save files in shared device storage.",
                howToRevoke = "Revoke anytime in Android Settings -> Apps -> MYRA -> Permissions -> Files and media."
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            items += inspectRuntimeGroup(
                context = context,
                activity = activity,
                previouslyAsked = previouslyAskedRuntimePerms,
                id = "media_files",
                title = "Media Files (Photos, Video & Audio)",
                category = PermissionCategory.FILES,
                permissions = listOf(
                    Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_AUDIO
                ),
                whyNeeded = "Allows MYRA to access saved images, video clips, and audio files from device storage.",
                howToRevoke = "Revoke anytime in Android Settings -> Apps -> MYRA -> Permissions -> Photos and videos / Music and audio."
            )
        } else {
            items += inspectRuntime(
                context = context,
                activity = activity,
                previouslyAsked = previouslyAskedRuntimePerms,
                id = "media_files",
                title = "Device Storage & Files (READ_EXTERNAL_STORAGE)",
                category = PermissionCategory.FILES,
                permission = Manifest.permission.READ_EXTERNAL_STORAGE,
                whyNeeded = "Allows MYRA to read photos, audio, and saved documents on your device.",
                howToRevoke = "Revoke anytime in Android Settings -> Apps -> MYRA -> Permissions -> Storage."
            )
        }

        // 4. Scheduling & Exact Alarms
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val exactAlarmGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager?.canScheduleExactAlarms() == true
        } else {
            true
        }
        items += PermissionAuditItem(
            id = "exact_alarms",
            title = "Exact Alarms & Timers",
            category = PermissionCategory.SCHEDULING,
            status = when {
                Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> OsPermissionStatus.NOT_REQUIRED
                exactAlarmGranted -> OsPermissionStatus.GRANTED
                else -> OsPermissionStatus.DENIED
            },
            whyNeeded = "Allows MYRA alarms, timers, and timed automation triggers to fire at the exact requested second.",
            howToRevoke = "Revoke in Android Settings -> Apps -> Special app access -> Alarms & reminders.",
            actionType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PermissionActionType.EXACT_ALARM_SETTINGS
            } else {
                PermissionActionType.NONE
            }
        )

        // 5. Special Access
        val deviceAdminGranted = isDeviceAdminActive(context)
        items += PermissionAuditItem(
            id = "device_admin",
            title = "Device Administrator (Screen Lock)",
            category = PermissionCategory.SPECIAL_ACCESS,
            status = if (deviceAdminGranted) OsPermissionStatus.GRANTED else OsPermissionStatus.DENIED,
            whyNeeded = "Lets MYRA lock your phone screen immediately via voice or chat command.",
            howToRevoke = "Disable anytime in Android Settings -> Security -> Device admin apps -> MYRA.",
            actionType = PermissionActionType.DEVICE_ADMIN_SETTINGS
        )

        val defaultAssistantActive = isDefaultAssistant(context)
        items += PermissionAuditItem(
            id = "default_assistant",
            title = "Default Digital Assistant (Home Long-Press)",
            category = PermissionCategory.SPECIAL_ACCESS,
            status = if (defaultAssistantActive) OsPermissionStatus.GRANTED else OsPermissionStatus.DENIED,
            whyNeeded = "Sets MYRA as your device's Default Assistant so long-pressing the Home button launches MYRA Live Voice immediately.",
            howToRevoke = "Change anytime in Android Settings -> Apps -> Default apps -> Digital assistant app.",
            actionType = PermissionActionType.DEFAULT_ASSISTANT_ROLE
        )

        val accessibilityGranted = isAccessibilityServiceEnabled(context)
        items += PermissionAuditItem(
            id = "accessibility_service",
            title = "Accessibility Service (Screen Analysis & Automation)",
            category = PermissionCategory.SPECIAL_ACCESS,
            status = if (accessibilityGranted) OsPermissionStatus.GRANTED else OsPermissionStatus.DENIED,
            whyNeeded = "Allows MYRA to read/analyze your screen and automate Facebook post likes & comments. Note: On Android 13+, if greyed out, tap Open App Info -> 3-dot menu -> Allow restricted settings first.",
            howToRevoke = "Disable anytime in Android Settings -> Accessibility -> MYRA Voice Automation & Screen.",
            actionType = PermissionActionType.ACCESSIBILITY_SETTINGS
        )

        val dndAccessGranted = isDndAccessGranted(context)
        items += PermissionAuditItem(
            id = "dnd_access",
            title = "Do Not Disturb Access",
            category = PermissionCategory.SPECIAL_ACCESS,
            status = if (dndAccessGranted) OsPermissionStatus.GRANTED else OsPermissionStatus.DENIED,
            whyNeeded = "Allows MYRA to toggle Do Not Disturb, Silent Mode, and Vibrate Mode.",
            howToRevoke = "Disable anytime in Android Settings -> Apps -> Special app access -> Do Not Disturb access.",
            actionType = PermissionActionType.DND_POLICY_SETTINGS
        )

        val canWriteSettings = Settings.System.canWrite(context)
        items += PermissionAuditItem(
            id = "write_settings",
            title = "Modify System Settings (Brightness & Rotate)",
            category = PermissionCategory.SPECIAL_ACCESS,
            status = if (canWriteSettings) OsPermissionStatus.GRANTED else OsPermissionStatus.DENIED,
            whyNeeded = "Optional access so MYRA can directly adjust screen brightness, auto-brightness, and auto-rotate.",
            howToRevoke = "Revoke anytime in Android Settings -> Apps -> Special app access -> Modify system settings.",
            actionType = PermissionActionType.WRITE_SETTINGS_ACCESS
        )

        val overlayGranted = isOverlayPermissionGranted(context)
        items += PermissionAuditItem(
            id = "overlay_orb",
            title = "Floating MYRA Orb (Appear on Top)",
            category = PermissionCategory.SPECIAL_ACCESS,
            status = if (overlayGranted) OsPermissionStatus.GRANTED else OsPermissionStatus.DENIED,
            whyNeeded = "Displays the floating 'MYRA' background orb over other apps for instant wake feedback and one-tap voice activation.",
            howToRevoke = "Revoke anytime in Android Settings -> Apps -> Special app access -> Display over other apps -> MYRA.",
            actionType = PermissionActionType.OVERLAY_PERMISSION
        )

        val ignoringBatteryOpt = isBatteryOptimizationIgnored(context)
        items += PermissionAuditItem(
            id = "battery_optimization",
            title = "Unrestricted Battery Usage",
            category = PermissionCategory.SPECIAL_ACCESS,
            status = if (ignoringBatteryOpt) OsPermissionStatus.GRANTED else OsPermissionStatus.DENIED,
            whyNeeded = "Reduces Android background throttling during always-on wake-word monitoring, floating orb, and scheduled automations.",
            howToRevoke = "Change anytime in Android Settings -> Apps -> MYRA -> App battery usage.",
            actionType = PermissionActionType.BATTERY_OPTIMIZATION_SETTINGS
        )

        return items
    }

    fun isMicGranted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun isReadContactsGranted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    fun isWriteContactsGranted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    fun isCallPhoneGranted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED

    fun isLocationGranted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun isNotificationsGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    fun isBluetoothConnectGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    fun isAllFilesAccessGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { Environment.isExternalStorageManager() }.getOrElse {
                val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? android.app.AppOpsManager
                val mode = if (appOps != null) {
                    runCatching {
                        appOps.unsafeCheckOpNoThrow(
                            "android:manage_external_storage",
                            android.os.Process.myUid(),
                            context.packageName
                        )
                    }.getOrDefault(android.app.AppOpsManager.MODE_IGNORED)
                } else {
                    android.app.AppOpsManager.MODE_IGNORED
                }
                mode == android.app.AppOpsManager.MODE_ALLOWED
            }
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }

    fun isMediaStorageGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            listOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO
            ).all { perm ->
                ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
            }
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }

    fun canScheduleExactAlarms(context: Context): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun isDeviceAdminActive(context: Context): Boolean {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            ?: return false
        return dpm.isAdminActive(MyraDeviceAdminReceiver.getComponentName(context))
    }

    fun isDndAccessGranted(context: Context): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return false
        return nm.isNotificationPolicyAccessGranted
    }

    fun isBatteryOptimizationIgnored(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        if (MyraAccessibilityService.instance != null) return true
        val targetComponent = ComponentName(context, MyraAccessibilityService::class.java)

        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val activeServices = runCatching {
            am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        }.getOrNull().orEmpty()
        if (activeServices.any { info ->
                val svcInfo = info.resolveInfo?.serviceInfo ?: return@any false
                svcInfo.packageName == targetComponent.packageName &&
                    svcInfo.name == targetComponent.className
            }
        ) {
            return true
        }

        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        val fullName = targetComponent.flattenToString()
        val shortName = targetComponent.flattenToShortString()
        return enabled.split(':').any { rawEntry ->
            val trimmed = rawEntry.trim()
            if (trimmed.isEmpty()) return@any false
            val parsed = ComponentName.unflattenFromString(trimmed)
            parsed == targetComponent ||
                trimmed.equals(fullName, ignoreCase = true) ||
                trimmed.equals(shortName, ignoreCase = true)
        }
    }

    fun isDefaultAssistant(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = context.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
                return true
            }
        }
        val component = ComponentName(context, MyraVoiceInteractionService::class.java)
        if (VoiceInteractionService.isActiveService(context, component)) {
            return true
        }
        val pkgPrefix = "${context.packageName}/"
        val currentAssist = Settings.Secure.getString(context.contentResolver, "assistant").orEmpty()
        val currentVoiceSvc = Settings.Secure.getString(context.contentResolver, "voice_interaction_service").orEmpty()
        return currentAssist.startsWith(pkgPrefix, ignoreCase = true) ||
            currentVoiceSvc.startsWith(pkgPrefix, ignoreCase = true)
    }

    fun isOverlayPermissionGranted(context: Context): Boolean =
        Settings.canDrawOverlays(context)

    fun isPermanentlyDeniedInActivity(context: Context, permission: String): Boolean {
        val activity = context.findActivity() ?: return false
        val granted = ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED
        return !granted && !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
    }

    private fun inspectRuntime(
        context: Context,
        activity: Activity?,
        previouslyAsked: Set<String>,
        id: String,
        title: String,
        category: PermissionCategory,
        permission: String,
        whyNeeded: String,
        howToRevoke: String
    ): PermissionAuditItem {
        val granted = ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED
        val status = when {
            granted -> OsPermissionStatus.GRANTED
            activity != null &&
                previouslyAsked.contains(permission) &&
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission) ->
                OsPermissionStatus.PERMANENTLY_DENIED
            else -> OsPermissionStatus.DENIED
        }
        return PermissionAuditItem(
            id = id,
            title = title,
            category = category,
            status = status,
            whyNeeded = whyNeeded,
            howToRevoke = howToRevoke,
            runtimePermission = permission,
            runtimePermissions = listOf(permission),
            actionType = if (status == OsPermissionStatus.PERMANENTLY_DENIED) {
                PermissionActionType.APP_DETAILS_SETTINGS
            } else {
                PermissionActionType.RUNTIME_PERMISSION
            }
        )
    }

    private fun inspectRuntimeGroup(
        context: Context,
        activity: Activity?,
        previouslyAsked: Set<String>,
        id: String,
        title: String,
        category: PermissionCategory,
        permissions: List<String>,
        whyNeeded: String,
        howToRevoke: String
    ): PermissionAuditItem {
        val missing = permissions.filter { perm ->
            ContextCompat.checkSelfPermission(context, perm) != PackageManager.PERMISSION_GRANTED
        }
        val permanentlyDenied = activity != null && missing.isNotEmpty() && missing.all { perm ->
            previouslyAsked.contains(perm) &&
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, perm)
        }
        val status = when {
            missing.isEmpty() -> OsPermissionStatus.GRANTED
            permanentlyDenied -> OsPermissionStatus.PERMANENTLY_DENIED
            else -> OsPermissionStatus.DENIED
        }
        return PermissionAuditItem(
            id = id,
            title = title,
            category = category,
            status = status,
            whyNeeded = whyNeeded,
            howToRevoke = howToRevoke,
            runtimePermission = missing.firstOrNull() ?: permissions.firstOrNull(),
            runtimePermissions = permissions,
            actionType = if (status == OsPermissionStatus.PERMANENTLY_DENIED) {
                PermissionActionType.APP_DETAILS_SETTINGS
            } else {
                PermissionActionType.RUNTIME_PERMISSION_GROUP
            }
        )
    }

    fun prepareForActivityLauncher(context: Context, intent: Intent): Intent {
        val activity = context.findActivity() ?: return intent
        return Intent(intent).apply {
            if (activity != null) {
                flags = flags and Intent.FLAG_ACTIVITY_NEW_TASK.inv()
            }
        }
    }

    fun buildAppDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    @SuppressLint("InlinedApi")
    fun buildExactAlarmSettingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            buildAppDetailsIntent(context)
        }

    fun openExactAlarmSettings(context: Context): Boolean {
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(buildExactAlarmSettingsIntent(context))
                add(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            add(buildAppDetailsIntent(context))
        }
        return startFirstAvailable(context, candidates)
    }

    fun buildWriteSettingsIntent(context: Context): Intent {
        val packageIntent = Intent(
            Settings.ACTION_MANAGE_WRITE_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (packageIntent.resolveActivity(context.packageManager) != null) {
            return packageIntent
        }
        val genericIntent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (genericIntent.resolveActivity(context.packageManager) != null) {
            return genericIntent
        }
        return buildAppDetailsIntent(context)
    }

    fun openWriteSettings(context: Context): Boolean =
        startFirstAvailable(
            context,
            listOf(
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                buildAppDetailsIntent(context),
                Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        )

    @SuppressLint("InlinedApi")
    fun buildAllFilesAccessIntent(context: Context): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val appIntent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.fromParts("package", context.packageName, null)
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (appIntent.resolveActivity(context.packageManager) != null) {
                return appIntent
            }
            val listIntent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (listIntent.resolveActivity(context.packageManager) != null) {
                return listIntent
            }
        }
        return buildAppDetailsIntent(context)
    }

    @SuppressLint("InlinedApi")
    fun openAllFilesAccessSettings(context: Context): Boolean {
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(
                    Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.fromParts("package", context.packageName, null)
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                add(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            add(buildAppDetailsIntent(context))
        }
        return startFirstAvailable(context, candidates)
    }

    @SuppressLint("BatteryLife")
    fun buildBatterySettingsIntent(context: Context): Intent {
        val pm = context.packageManager
        val directRequest = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.fromParts("package", context.packageName, null)
        )
        if (!isBatteryOptimizationIgnored(context) && directRequest.resolveActivity(pm) != null) {
            return directRequest
        }
        return buildBatteryOptimizationListIntent(context)
    }

    fun buildBatteryOptimizationListIntent(context: Context? = null): Intent {
        val listIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (context != null && listIntent.resolveActivity(context.packageManager) == null) {
            return buildAppDetailsIntent(context)
        }
        return listIntent
    }

    fun openBatteryOptimizationSettings(context: Context): Boolean {
        val candidates = buildList {
            if (!isBatteryOptimizationIgnored(context)) {
                add(
                    Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.fromParts("package", context.packageName, null)
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            add(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            add(buildAppDetailsIntent(context))
        }
        return startFirstAvailable(context, candidates)
    }

    fun buildDeviceAdminIntent(context: Context): Intent =
        Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(
                DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                MyraDeviceAdminReceiver.getComponentName(context)
            )
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Enable Device Admin so MYRA Voice Assistant can lock your phone screen when requested."
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun openDeviceAdminSettings(context: Context): Boolean =
        startFirstAvailable(
            context,
            listOf(
                buildDeviceAdminIntent(context),
                Intent().setComponent(
                    ComponentName("com.android.settings", "com.android.settings.Settings\$DeviceAdminSettingsActivity")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                buildAppDetailsIntent(context)
            )
        )

    fun buildDndPolicySettingsIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun openDndPolicySettings(context: Context): Boolean =
        startFirstAvailable(
            context,
            listOf(
                buildDndPolicySettingsIntent(),
                Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                buildAppDetailsIntent(context)
            )
        )

    fun buildAccessibilitySettingsIntent(context: Context? = null): Intent {
        val base = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (context != null) {
            val componentKey = ComponentName(context, MyraAccessibilityService::class.java).flattenToString()
            base.putExtra(":settings:fragment_args_key", componentKey)
            base.putExtra(
                ":settings:show_fragment_args",
                Bundle().apply { putString(":settings:fragment_args_key", componentKey) }
            )
            if (base.resolveActivity(context.packageManager) != null) {
                return base
            }
        }
        return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun openAccessibilitySettings(context: Context): Boolean =
        startFirstAvailable(
            context,
            listOf(
                buildAccessibilitySettingsIntent(context),
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        )

    fun buildDefaultAssistantIntent(context: Context): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = context.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                val roleIntent = rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT)
                if (roleIntent.resolveActivity(context.packageManager) != null) {
                    return roleIntent
                }
            }
        }
        return buildVoiceInputSettingsIntent(context)
    }

    fun buildVoiceInputSettingsIntent(context: Context? = null): Intent {
        val candidates = listOf(
            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        if (context != null) {
            candidates.firstOrNull { it.resolveActivity(context.packageManager) != null }?.let { return it }
        }
        return candidates.first()
    }

    fun openDefaultAssistantFallbackSettings(context: Context): Boolean =
        startFirstAvailable(
            context,
            listOf(
                Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                buildAppDetailsIntent(context),
                Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        )

    fun buildOverlaySettingsIntent(context: Context): Intent {
        val appOverlay = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.fromParts("package", context.packageName, null)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (appOverlay.resolveActivity(context.packageManager) != null) {
            return appOverlay
        }
        val genericOverlay = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (genericOverlay.resolveActivity(context.packageManager) != null) {
            return genericOverlay
        }
        return buildAppDetailsIntent(context)
    }

    fun openOverlaySettings(context: Context): Boolean =
        startFirstAvailable(
            context,
            listOf(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                buildAppDetailsIntent(context)
            )
        )

    private fun startFirstAvailable(context: Context, intents: List<Intent>): Boolean {
        val pm = context.packageManager
        val activity = context.findActivity()
        val (resolved, unresolved) = intents.partition { it.resolveActivity(pm) != null }
        for (candidate in resolved + unresolved) {
            val started = runCatching {
                if (activity != null) {
                    val activityIntent = Intent(candidate).apply {
                        flags = flags and Intent.FLAG_ACTIVITY_NEW_TASK.inv()
                    }
                    activity.startActivity(activityIntent)
                } else {
                    context.startActivity(candidate)
                }
            }.isSuccess
            if (started) return true
        }
        return false
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
