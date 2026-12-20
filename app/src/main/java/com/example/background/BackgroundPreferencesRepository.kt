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
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

val Context.myraBackgroundDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "myra_background_announcement_prefs"
)

data class PersistedEventDeduplicationState(
    val lastBatteryPercent: Int = -1,
    val lastPlugged: Boolean = false,
    val lastPlugTypeName: String = PlugType.NONE.name,
    val lastCharging: Boolean = false,
    val lastBatteryFull: Boolean = false,
    val lastBatteryLow: Boolean = false,
    val lastFastCharging: Boolean = false,
    val lastUsbConnected: Boolean = false,
    val lastOtgConnected: Boolean = false,
    val lastUsbDeviceCount: Int = 0,
    val announcedMilestonesCsv: String = "",
    val lastSnapshotUpdatedAtMillis: Long = 0L
)

@Singleton
class BackgroundPreferencesRepository private constructor(
    private val dataStore: DataStore<Preferences>
) {

    @Inject
    constructor(
        @ApplicationContext context: Context
    ) : this(context.myraBackgroundDataStore)

    companion object {
        fun forDataStore(dataStore: DataStore<Preferences>): BackgroundPreferencesRepository =
            BackgroundPreferencesRepository(dataStore)
    }

    private object Keys {
        val MONITORING_ENABLED = booleanPreferencesKey("bg_monitoring_enabled")
        val MANUALLY_PAUSED = booleanPreferencesKey("bg_manually_paused")
        val USB_MONITORING = booleanPreferencesKey("bg_usb_monitoring")
        val CHARGING_MONITORING = booleanPreferencesKey("bg_charging_monitoring")
        val BATTERY_MONITORING = booleanPreferencesKey("bg_battery_monitoring")
        val BACKGROUND_VOICE = booleanPreferencesKey("bg_voice_enabled")
        val SPEAK_SCREEN_OFF = booleanPreferencesKey("bg_speak_screen_off")
        val SPEAK_PHONE_LOCKED = booleanPreferencesKey("bg_speak_phone_locked")
        val START_AFTER_REBOOT = booleanPreferencesKey("bg_start_after_reboot")
        val ANNOUNCEMENT_LANGUAGE = stringPreferencesKey("bg_announcement_language")
        val VOICE_GENDER = stringPreferencesKey("bg_voice_gender")

        // Deduplication persistence keys across service / process restarts
        val DEDUP_BATTERY_PERCENT = intPreferencesKey("dedup_battery_pct")
        val DEDUP_PLUGGED = booleanPreferencesKey("dedup_plugged")
        val DEDUP_PLUG_TYPE = stringPreferencesKey("dedup_plug_type")
        val DEDUP_CHARGING = booleanPreferencesKey("dedup_charging")
        val DEDUP_BATTERY_FULL = booleanPreferencesKey("dedup_battery_full")
        val DEDUP_BATTERY_LOW = booleanPreferencesKey("dedup_battery_low")
        val DEDUP_FAST_CHARGING = booleanPreferencesKey("dedup_fast_charging")
        val DEDUP_USB_CONNECTED = booleanPreferencesKey("dedup_usb_connected")
        val DEDUP_OTG_CONNECTED = booleanPreferencesKey("dedup_otg_connected")
        val DEDUP_USB_DEVICE_COUNT = intPreferencesKey("dedup_usb_device_count")
        val DEDUP_ANNOUNCED_MILESTONES = stringPreferencesKey("dedup_announced_milestones")
        val DEDUP_UPDATED_AT = longPreferencesKey("dedup_updated_at")

        fun customMessageKey(eventType: BackgroundEventType) =
            stringPreferencesKey("custom_msg_${eventType.id}")
    }

    val settingsFlow: Flow<BackgroundMonitoringSettings> = dataStore.data.map { prefs ->
        val customMap = buildMap<String, String> {
            BackgroundEventType.entries.forEach { eventType ->
                val value = prefs[Keys.customMessageKey(eventType)]?.trim()
                if (!value.isNullOrEmpty()) {
                    put(eventType.id, value)
                }
            }
        }
        BackgroundMonitoringSettings(
            monitoringEnabled = prefs[Keys.MONITORING_ENABLED] ?: true,
            isManuallyPaused = prefs[Keys.MANUALLY_PAUSED] ?: false,
            usbMonitoringEnabled = prefs[Keys.USB_MONITORING] ?: true,
            chargingMonitoringEnabled = prefs[Keys.CHARGING_MONITORING] ?: true,
            batteryMonitoringEnabled = prefs[Keys.BATTERY_MONITORING] ?: true,
            backgroundVoiceEnabled = prefs[Keys.BACKGROUND_VOICE] ?: true,
            speakWhenScreenOff = prefs[Keys.SPEAK_SCREEN_OFF] ?: true,
            speakWhenPhoneLocked = prefs[Keys.SPEAK_PHONE_LOCKED] ?: true,
            startMonitoringAfterReboot = prefs[Keys.START_AFTER_REBOOT] ?: true,
            announcementLanguage = enumValues<AnnouncementLanguage>()
                .firstOrNull { it.name == prefs[Keys.ANNOUNCEMENT_LANGUAGE] }
                ?: AnnouncementLanguage.BANGLA,
            voiceGender = enumValues<AnnouncementVoiceGender>()
                .firstOrNull { it.name == prefs[Keys.VOICE_GENDER] }
                ?: AnnouncementVoiceGender.FEMALE,
            customMessages = customMap
        )
    }

    suspend fun getSettingsSnapshot(): BackgroundMonitoringSettings = settingsFlow.first()

    suspend fun setMonitoringEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.MONITORING_ENABLED] = enabled
            if (enabled) {
                prefs[Keys.MANUALLY_PAUSED] = false
            }
        }
    }

    suspend fun setPaused(paused: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.MANUALLY_PAUSED] = paused
        }
    }

    suspend fun setUsbMonitoringEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.USB_MONITORING] = enabled }
    }

    suspend fun setChargingMonitoringEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.CHARGING_MONITORING] = enabled }
    }

    suspend fun setBatteryMonitoringEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.BATTERY_MONITORING] = enabled }
    }

    suspend fun setBackgroundVoiceEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.BACKGROUND_VOICE] = enabled }
    }

    suspend fun setSpeakWhenScreenOff(enabled: Boolean) {
        dataStore.edit { it[Keys.SPEAK_SCREEN_OFF] = enabled }
    }

    suspend fun setSpeakWhenPhoneLocked(enabled: Boolean) {
        dataStore.edit { it[Keys.SPEAK_PHONE_LOCKED] = enabled }
    }

    suspend fun setStartMonitoringAfterReboot(enabled: Boolean) {
        dataStore.edit { it[Keys.START_AFTER_REBOOT] = enabled }
    }

    suspend fun setAnnouncementLanguage(language: AnnouncementLanguage) {
        dataStore.edit { it[Keys.ANNOUNCEMENT_LANGUAGE] = language.name }
    }

    suspend fun setVoiceGender(gender: AnnouncementVoiceGender) {
        dataStore.edit { it[Keys.VOICE_GENDER] = gender.name }
    }

    suspend fun setCustomMessage(eventType: BackgroundEventType, message: String) {
        val clean = message.trim().take(240)
        dataStore.edit { prefs ->
            val key = Keys.customMessageKey(eventType)
            if (clean.isEmpty()) {
                prefs.remove(key)
            } else {
                prefs[key] = clean
            }
        }
    }

    suspend fun resetCustomMessage(eventType: BackgroundEventType) {
        dataStore.edit { it.remove(Keys.customMessageKey(eventType)) }
    }

    suspend fun resetAllCustomMessages() {
        dataStore.edit { prefs ->
            BackgroundEventType.entries.forEach { prefs.remove(Keys.customMessageKey(it)) }
        }
    }

    suspend fun readDeduplicationState(): PersistedEventDeduplicationState {
        val prefs = dataStore.data.first()
        return PersistedEventDeduplicationState(
            lastBatteryPercent = prefs[Keys.DEDUP_BATTERY_PERCENT] ?: -1,
            lastPlugged = prefs[Keys.DEDUP_PLUGGED] ?: false,
            lastPlugTypeName = prefs[Keys.DEDUP_PLUG_TYPE] ?: PlugType.NONE.name,
            lastCharging = prefs[Keys.DEDUP_CHARGING] ?: false,
            lastBatteryFull = prefs[Keys.DEDUP_BATTERY_FULL] ?: false,
            lastBatteryLow = prefs[Keys.DEDUP_BATTERY_LOW] ?: false,
            lastFastCharging = prefs[Keys.DEDUP_FAST_CHARGING] ?: false,
            lastUsbConnected = prefs[Keys.DEDUP_USB_CONNECTED] ?: false,
            lastOtgConnected = prefs[Keys.DEDUP_OTG_CONNECTED] ?: false,
            lastUsbDeviceCount = prefs[Keys.DEDUP_USB_DEVICE_COUNT] ?: 0,
            announcedMilestonesCsv = prefs[Keys.DEDUP_ANNOUNCED_MILESTONES].orEmpty(),
            lastSnapshotUpdatedAtMillis = prefs[Keys.DEDUP_UPDATED_AT] ?: 0L
        )
    }

    suspend fun saveDeduplicationState(
        snapshot: SystemPowerSnapshot,
        announcedMilestones: Set<Int>,
        updatedAtMillis: Long = System.currentTimeMillis()
    ) {
        dataStore.edit { prefs ->
            prefs[Keys.DEDUP_BATTERY_PERCENT] = snapshot.batteryPercent
            prefs[Keys.DEDUP_PLUGGED] = snapshot.isPluggedIn
            prefs[Keys.DEDUP_PLUG_TYPE] = snapshot.plugType.name
            prefs[Keys.DEDUP_CHARGING] = snapshot.isCharging
            prefs[Keys.DEDUP_BATTERY_FULL] = snapshot.isBatteryFull
            prefs[Keys.DEDUP_BATTERY_LOW] = snapshot.isBatteryLow
            prefs[Keys.DEDUP_FAST_CHARGING] = snapshot.isFastCharging
            prefs[Keys.DEDUP_USB_CONNECTED] = snapshot.isUsbDataConnected
            prefs[Keys.DEDUP_OTG_CONNECTED] = snapshot.isUsbHostOtgConnected
            prefs[Keys.DEDUP_USB_DEVICE_COUNT] = snapshot.attachedUsbDeviceCount
            prefs[Keys.DEDUP_ANNOUNCED_MILESTONES] = announcedMilestones.sorted().joinToString(",")
            prefs[Keys.DEDUP_UPDATED_AT] = updatedAtMillis
        }
    }
}
