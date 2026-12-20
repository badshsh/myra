/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.background

import java.util.Locale

enum class BackgroundEventCategory(val label: String) {
    CHARGING("Charging Events"),
    USB("USB & OTG Events"),
    BATTERY("Battery Milestones")
}

enum class AnnouncementLanguage(
    val label: String,
    val nativeLabel: String,
    val bcp47Tag: String,
    val locale: Locale
) {
    BANGLA("Bangla", "বাংলা / Banglish", "bn-BD", Locale("bn", "BD")),
    ENGLISH("English", "English", "en-US", Locale.US),
    HINDI("Hindi", "हिन्दी", "hi-IN", Locale("hi", "IN"))
}

enum class AnnouncementVoiceGender(val label: String) {
    FEMALE("Female Voice"),
    MALE("Male Voice")
}

enum class MonitoringServiceStatus(val label: String) {
    STOPPED("Stopped"),
    ACTIVE("Active · Monitoring"),
    PAUSED("Paused"),
    RESTRICTED_BY_OS("Restricted by Android")
}

enum class VoiceEngineState(val label: String) {
    IDLE("Standby (Idle)"),
    INITIALIZING("Connecting AI Voice"),
    READY("AI Voice Ready"),
    SPEAKING("Speaking via MYRA Voice"),
    RECOVERING("Reconnecting AI Voice"),
    FAILED("AI Voice Unavailable")
}

enum class PlugType(val label: String) {
    NONE("Unplugged"),
    AC("AC Charger"),
    USB("USB Cable"),
    WIRELESS("Wireless Pad"),
    DOCK("Dock")
}

enum class BackgroundEventType(
    val id: String,
    val category: BackgroundEventCategory,
    val title: String,
    val defaultBanglaMessage: String,
    val defaultEnglishMessage: String,
    val defaultHindiMessage: String,
    val batteryMilestonePercent: Int? = null
) {
    // USB Events
    USB_CONNECTED(
        id = "usb_connected",
        category = BackgroundEventCategory.USB,
        title = "USB Connected",
        defaultBanglaMessage = "Boss USB Connected hoica.",
        defaultEnglishMessage = "USB cable has been connected.",
        defaultHindiMessage = "बॉस, यूएसबी कनेक्ट हो गया है।"
    ),
    USB_DISCONNECTED(
        id = "usb_disconnected",
        category = BackgroundEventCategory.USB,
        title = "USB Disconnected",
        defaultBanglaMessage = "Boss USB Disconnect hoica.",
        defaultEnglishMessage = "USB cable has been disconnected.",
        defaultHindiMessage = "बॉस, यूएसबी डिस्कनेक्ट हो गया है।"
    ),
    USB_OTG_CONNECTED(
        id = "usb_otg_connected",
        category = BackgroundEventCategory.USB,
        title = "USB OTG Connected",
        defaultBanglaMessage = "Boss USB OTG Connected hoica.",
        defaultEnglishMessage = "USB OTG host mode is now connected.",
        defaultHindiMessage = "बॉस, यूएसबी ओटीजी कनेक्ट हो गया है।"
    ),
    USB_OTG_DISCONNECTED(
        id = "usb_otg_disconnected",
        category = BackgroundEventCategory.USB,
        title = "USB OTG Disconnected",
        defaultBanglaMessage = "Boss USB OTG Disconnect hoica.",
        defaultEnglishMessage = "USB OTG host mode disconnected.",
        defaultHindiMessage = "बॉस, यूएसबी ओटीजी डिस्कनेक्ट हो गया है।"
    ),
    USB_DEVICE_ATTACHED(
        id = "usb_device_attached",
        category = BackgroundEventCategory.USB,
        title = "USB Device Attached",
        defaultBanglaMessage = "Boss USB Device Attach hoica.",
        defaultEnglishMessage = "External USB device attached.",
        defaultHindiMessage = "बॉस, यूएसबी डिवाइस जुड़ गया है।"
    ),
    USB_DEVICE_DETACHED(
        id = "usb_device_detached",
        category = BackgroundEventCategory.USB,
        title = "USB Device Detached",
        defaultBanglaMessage = "Boss USB Device Detach hoica.",
        defaultEnglishMessage = "External USB device removed.",
        defaultHindiMessage = "बॉस, यूएसबी डिवाइस हटा दिया गया है।"
    ),

    // Charging Events
    CHARGER_CONNECTED(
        id = "charger_connected",
        category = BackgroundEventCategory.CHARGING,
        title = "Charger Connected",
        defaultBanglaMessage = "Boss Charger Connect kora hoica.",
        defaultEnglishMessage = "Charger connected.",
        defaultHindiMessage = "बॉस, चार्जर कनेक्ट हो गया है।"
    ),
    CHARGER_DISCONNECTED(
        id = "charger_disconnected",
        category = BackgroundEventCategory.CHARGING,
        title = "Charger Disconnected",
        defaultBanglaMessage = "Boss Charger Disconnect kora hoica.",
        defaultEnglishMessage = "Charger disconnected.",
        defaultHindiMessage = "बॉस, चार्जर डिस्कनेक्ट हो गया है।"
    ),
    CHARGING_STARTED(
        id = "charging_started",
        category = BackgroundEventCategory.CHARGING,
        title = "Charging Started",
        defaultBanglaMessage = "Boss Charging Start hoica.",
        defaultEnglishMessage = "Battery charging has started.",
        defaultHindiMessage = "बॉस, चार्जिंग शुरू हो गई है।"
    ),
    CHARGING_STOPPED(
        id = "charging_stopped",
        category = BackgroundEventCategory.CHARGING,
        title = "Charging Stopped",
        defaultBanglaMessage = "Boss Charging Stop hoica.",
        defaultEnglishMessage = "Battery charging has paused or stopped.",
        defaultHindiMessage = "बॉस, चार्जिंग रुक गई है।"
    ),
    FAST_CHARGING(
        id = "fast_charging",
        category = BackgroundEventCategory.CHARGING,
        title = "Fast Charging",
        defaultBanglaMessage = "Boss Fast Charging Start hoica.",
        defaultEnglishMessage = "Fast charging mode is active.",
        defaultHindiMessage = "बॉस, फास्ट चार्जिंग शुरू हो गई है।"
    ),
    WIRELESS_CHARGING(
        id = "wireless_charging",
        category = BackgroundEventCategory.CHARGING,
        title = "Wireless Charging",
        defaultBanglaMessage = "Boss Wireless Charging Connect kora hoica.",
        defaultEnglishMessage = "Wireless charging connected.",
        defaultHindiMessage = "बॉस, वायरलेस चार्जिंग कनेक्ट हो गई है।"
    ),

    // Battery Events
    BATTERY_5(
        id = "battery_5",
        category = BackgroundEventCategory.BATTERY,
        title = "Battery 5%",
        defaultBanglaMessage = "Boss Battery 5% hoica. Please Charge!",
        defaultEnglishMessage = "Battery is at 5 percent. Please charge now.",
        defaultHindiMessage = "बॉस, बैटरी 5 प्रतिशत हो गई है। कृपया चार्ज करें।",
        batteryMilestonePercent = 5
    ),
    BATTERY_10(
        id = "battery_10",
        category = BackgroundEventCategory.BATTERY,
        title = "Battery 10%",
        defaultBanglaMessage = "Boss Battery 10% hoica.",
        defaultEnglishMessage = "Battery is at 10 percent.",
        defaultHindiMessage = "बॉस, बैटरी 10 प्रतिशत हो गई है।",
        batteryMilestonePercent = 10
    ),
    BATTERY_20(
        id = "battery_20",
        category = BackgroundEventCategory.BATTERY,
        title = "Battery 20%",
        defaultBanglaMessage = "Boss Battery 20% hoica.",
        defaultEnglishMessage = "Battery is at 20 percent.",
        defaultHindiMessage = "बॉस, बैटरी 20 प्रतिशत हो गई है।",
        batteryMilestonePercent = 20
    ),
    BATTERY_30(
        id = "battery_30",
        category = BackgroundEventCategory.BATTERY,
        title = "Battery 30%",
        defaultBanglaMessage = "Boss Battery 30% hoica.",
        defaultEnglishMessage = "Battery is at 30 percent.",
        defaultHindiMessage = "बॉस, बैटरी 30 प्रतिशत हो गई है।",
        batteryMilestonePercent = 30
    ),
    BATTERY_40(
        id = "battery_40",
        category = BackgroundEventCategory.BATTERY,
        title = "Battery 40%",
        defaultBanglaMessage = "Boss Battery 40% hoica.",
        defaultEnglishMessage = "Battery is at 40 percent.",
        defaultHindiMessage = "बॉस, बैटरी 40 प्रतिशत हो गई है।",
        batteryMilestonePercent = 40
    ),
    BATTERY_50(
        id = "battery_50",
        category = BackgroundEventCategory.BATTERY,
        title = "Battery 50%",
        defaultBanglaMessage = "Boss Battery 50% hoica.",
        defaultEnglishMessage = "Battery is at 50 percent.",
        defaultHindiMessage = "बॉस, बैटरी 50 प्रतिशत हो गई है।",
        batteryMilestonePercent = 50
    ),
    BATTERY_60(
        id = "battery_60",
        category = BackgroundEventCategory.BATTERY,
        title = "Battery 60%",
        defaultBanglaMessage = "Boss Battery 60% hoica.",
        defaultEnglishMessage = "Battery is at 60 percent.",
        defaultHindiMessage = "बॉस, बैटरी 60 प्रतिशत हो गई है।",
        batteryMilestonePercent = 60
    ),
    BATTERY_70(
        id = "battery_70",
        category = BackgroundEventCategory.BATTERY,
        title = "Battery 70%",
        defaultBanglaMessage = "Boss Battery 70% hoica.",
        defaultEnglishMessage = "Battery is at 70 percent.",
        defaultHindiMessage = "बॉस, बैटरी 70 प्रतिशत हो गई है।",
        batteryMilestonePercent = 70
    ),
    BATTERY_80(
        id = "battery_80",
        category = BackgroundEventCategory.BATTERY,
        title = "Battery 80%",
        defaultBanglaMessage = "Boss Battery 80% hoica.",
        defaultEnglishMessage = "Battery is at 80 percent.",
        defaultHindiMessage = "बॉस, बैटरी 80 प्रतिशत हो गई है।",
        batteryMilestonePercent = 80
    ),
    BATTERY_90(
        id = "battery_90",
        category = BackgroundEventCategory.BATTERY,
        title = "Battery 90%",
        defaultBanglaMessage = "Boss Battery 90% hoica.",
        defaultEnglishMessage = "Battery is at 90 percent.",
        defaultHindiMessage = "बॉस, बैटरी 90 प्रतिशत हो गई है।",
        batteryMilestonePercent = 90
    ),
    BATTERY_100(
        id = "battery_100",
        category = BackgroundEventCategory.BATTERY,
        title = "Battery 100%",
        defaultBanglaMessage = "Boss Battery 100% hoica.",
        defaultEnglishMessage = "Battery reached 100 percent.",
        defaultHindiMessage = "बॉस, बैटरी 100 प्रतिशत हो गई है।",
        batteryMilestonePercent = 100
    ),
    BATTERY_LOW(
        id = "battery_low",
        category = BackgroundEventCategory.BATTERY,
        title = "Battery Low",
        defaultBanglaMessage = "Boss Battery Low, Please Charge.",
        defaultEnglishMessage = "Battery is low. Please connect a charger.",
        defaultHindiMessage = "बॉस, बैटरी कम है, कृपया चार्ज करें।"
    ),
    BATTERY_FULL(
        id = "battery_full",
        category = BackgroundEventCategory.BATTERY,
        title = "Battery Fully Charged",
        defaultBanglaMessage = "Boss Battery Fully Charged.",
        defaultEnglishMessage = "Battery is fully charged.",
        defaultHindiMessage = "बॉस, बैटरी पूरी तरह चार्ज हो गई है।"
    );

    fun defaultMessageFor(language: AnnouncementLanguage): String = when (language) {
        AnnouncementLanguage.BANGLA -> defaultBanglaMessage
        AnnouncementLanguage.ENGLISH -> defaultEnglishMessage
        AnnouncementLanguage.HINDI -> defaultHindiMessage
    }

    companion object {
        val batteryMilestoneMap: Map<Int, BackgroundEventType> = entries
            .mapNotNull { event -> event.batteryMilestonePercent?.let { it to event } }
            .toMap()

        fun fromId(id: String): BackgroundEventType? =
            entries.firstOrNull { it.id == id }
    }
}

data class BackgroundMonitoringSettings(
    val monitoringEnabled: Boolean = true,
    val isManuallyPaused: Boolean = false,
    val usbMonitoringEnabled: Boolean = true,
    val chargingMonitoringEnabled: Boolean = true,
    val batteryMonitoringEnabled: Boolean = true,
    val backgroundVoiceEnabled: Boolean = true,
    val speakWhenScreenOff: Boolean = true,
    val speakWhenPhoneLocked: Boolean = true,
    val startMonitoringAfterReboot: Boolean = true,
    val announcementLanguage: AnnouncementLanguage = AnnouncementLanguage.BANGLA,
    val voiceGender: AnnouncementVoiceGender = AnnouncementVoiceGender.FEMALE,
    val customMessages: Map<String, String> = emptyMap()
) {
    fun resolveAnnouncementText(
        eventType: BackgroundEventType,
        callForYouName: String = ""
    ): String {
        val custom = customMessages[eventType.id]?.trim()
        val base = if (!custom.isNullOrEmpty()) {
            custom
        } else {
            eventType.defaultMessageFor(announcementLanguage)
        }
        val cleanCall = callForYouName.trim()
        if (cleanCall.isEmpty() || cleanCall.equals("Boss", ignoreCase = true)) {
            return base
        }
        return base
            .replace("Boss", cleanCall)
            .replace("बॉस", cleanCall)
    }
}

data class SystemPowerSnapshot(
    val batteryPercent: Int = -1,
    val isCharging: Boolean = false,
    val isBatteryFull: Boolean = false,
    val isBatteryLow: Boolean = false,
    val plugType: PlugType = PlugType.NONE,
    val isFastCharging: Boolean = false,
    val isUsbDataConnected: Boolean = false,
    val isUsbHostOtgConnected: Boolean = false,
    val attachedUsbDeviceCount: Int = 0
) {
    val isPluggedIn: Boolean
        get() = plugType != PlugType.NONE
}

data class AnnouncementLogEntry(
    val id: String,
    val timestampMillis: Long,
    val eventType: BackgroundEventType,
    val message: String,
    val spoken: Boolean,
    val detailNote: String
)
