/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example

import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbManager
import android.os.BatteryManager
import android.os.PowerManager
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.example.automation.BootAndSystemReceiver
import com.example.background.AnnouncementEngine
import com.example.background.AnnouncementLanguage
import com.example.background.AnnouncementVoiceGender
import com.example.background.BackgroundEventEvaluator
import com.example.background.BackgroundEventMonitor
import com.example.background.BackgroundEventType
import com.example.background.BackgroundMonitorService
import com.example.background.BackgroundMonitoringSettings
import com.example.background.BackgroundPreferencesRepository
import com.example.background.FocusDriver
import com.example.background.MonitoringServiceStatus
import com.example.background.PlugType
import com.example.background.PowerAndUsbBroadcastReceiver
import com.example.background.SystemEventTriggerKind
import com.example.background.SystemPowerSnapshot
import com.example.background.VoiceEngineState
import com.example.background.VoiceOutputDriver
import com.example.voice.selection.VoiceCatalog
import com.example.voice.selection.VoiceOption
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackgroundAnnouncementSystemTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeVoiceDriver(
        var failInitOnce: Boolean = false,
        var failFirstSpeak: Boolean = false,
        var delayPerSpeakMs: Long = 20L
    ) : VoiceOutputDriver {
        var initCalls = 0
        var shutdownCalls = 0
        val spokenTexts = mutableListOf<String>()
        val configuredVoices = mutableListOf<Pair<AnnouncementLanguage, VoiceOption>>()
        private val activeConcurrent = AtomicInteger(0)
        var maxConcurrentObserved = 0
        private var hasFailedSpeak = false

        override suspend fun initialize(): Boolean {
            initCalls++
            if (failInitOnce) {
                failInitOnce = false
                return false
            }
            return true
        }

        override fun configure(
            language: AnnouncementLanguage,
            selectedVoice: VoiceOption,
            voiceModelId: String,
            outputVolume: Float,
            styleGuidance: String?
        ): String {
            configuredVoices += language to selectedVoice
            return "${selectedVoice.displayName} (${language.label})"
        }

        override suspend fun speakAndAwait(
            text: String,
            utteranceId: String,
            timeoutMs: Long
        ): Boolean {
            val concurrent = activeConcurrent.incrementAndGet()
            if (concurrent > maxConcurrentObserved) {
                maxConcurrentObserved = concurrent
            }
            try {
                if (delayPerSpeakMs > 0) {
                    delay(delayPerSpeakMs)
                }
                if (failFirstSpeak && !hasFailedSpeak) {
                    hasFailedSpeak = true
                    return false
                }
                spokenTexts += text
                return true
            } finally {
                activeConcurrent.decrementAndGet()
            }
        }

        override suspend fun shutdown() {
            shutdownCalls++
        }
    }

    private class FakeFocusDriver : FocusDriver {
        var requestCount = 0
        var abandonCount = 0

        override fun requestTransientDuck(): Boolean {
            requestCount++
            return true
        }

        override fun abandon() {
            abandonCount++
        }
    }

    private fun createTestPreferencesRepo(fileName: String): BackgroundPreferencesRepository {
        val ds = PreferenceDataStoreFactory.create(
            produceFile = { File(tempFolder.root, "$fileName.preferences_pb") }
        )
        return BackgroundPreferencesRepository.forDataStore(ds)
    }

    // 1. Charger connected while MYRA is open & deduplication of repeated BATTERY_CHANGED
    @Test
    fun `charger connected emits once and deduplicates repeated battery broadcasts`() {
        val settings = BackgroundMonitoringSettings(announcementLanguage = AnnouncementLanguage.BANGLA)
        val initial = SystemPowerSnapshot(batteryPercent = 42, plugType = PlugType.NONE, isCharging = false)

        val connectIntent = Intent(Intent.ACTION_BATTERY_CHANGED).apply {
            putExtra(BatteryManager.EXTRA_LEVEL, 42)
            putExtra(BatteryManager.EXTRA_SCALE, 100)
            putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING)
            putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_AC)
        }
        val firstSnap = BackgroundEventEvaluator.extractBatterySnapshot(connectIntent, initial)
        val firstEval = BackgroundEventEvaluator.evaluate(
            previous = initial,
            current = firstSnap,
            triggerKind = SystemEventTriggerKind.BATTERY_CHANGED,
            settings = settings,
            announcedMilestones = emptySet()
        )
        assertEquals(listOf(BackgroundEventType.CHARGER_CONNECTED), firstEval.detectedEvents)
        assertEquals(
            "Boss Charger Connect kora hoica.",
            settings.resolveAnnouncementText(firstEval.detectedEvents.first())
        )

        // Sticky duplicate BATTERY_CHANGED or POWER_CONNECTED at same state must NOT fire again
        val dupEval = BackgroundEventEvaluator.evaluate(
            previous = firstEval.updatedSnapshot,
            current = firstEval.updatedSnapshot,
            triggerKind = SystemEventTriggerKind.POWER_CONNECTED,
            settings = settings,
            announcedMilestones = firstEval.updatedMilestones
        )
        assertTrue("Duplicate connected event must be ignored", dupEval.detectedEvents.isEmpty())
    }

    // 2. Charger disconnected after exiting MYRA normally (no Activity required)
    @Test
    fun `charger disconnected via monitor works without any activity open`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = createTestPreferencesRepo("disconnect_test")
        val fakeVoice = FakeVoiceDriver(delayPerSpeakMs = 5L)
        val fakeFocus = FakeFocusDriver()
        val engine = AnnouncementEngine.createForTest(fakeVoice, fakeFocus)
        val monitor = BackgroundEventMonitor(context, repo, engine)

        // Seed connected state via POWER_CONNECTED broadcast (after baseline)
        monitor.refreshBaseline()
        monitor.onBroadcastIntent(Intent(Intent.ACTION_POWER_CONNECTED))
        delay(80L)
        assertTrue(fakeVoice.spokenTexts.contains("Boss Charger Connect kora hoica."))

        // Now unplug without any Activity open
        monitor.onBroadcastIntent(Intent(Intent.ACTION_POWER_DISCONNECTED))
        delay(80L)
        assertTrue(fakeVoice.spokenTexts.contains("Boss Charger Disconnect kora hoica."))
        assertTrue(
            monitor.recentLogs.value.any {
                it.eventType == BackgroundEventType.CHARGER_DISCONNECTED && it.spoken
            }
        )
    }

    // 3. Phone locked & 4. Screen off speech gating + 5. Live session switching
    @Test
    fun `speech gating respects screen off, phone locked, and live voice switching`() {
        val allEnabled = BackgroundMonitoringSettings(
            speakWhenScreenOff = true,
            speakWhenPhoneLocked = true
        )
        assertTrue(
            BackgroundEventEvaluator.shouldSpeakAnnouncement(
                settings = allEnabled,
                isScreenInteractive = false,
                isDeviceLocked = true,
                isVoiceLiveActive = false
            ).first
        )

        val muteScreenOff = allEnabled.copy(speakWhenScreenOff = false)
        assertFalse(
            BackgroundEventEvaluator.shouldSpeakAnnouncement(
                settings = muteScreenOff,
                isScreenInteractive = false,
                isDeviceLocked = false,
                isVoiceLiveActive = false
            ).first
        )

        val muteLocked = allEnabled.copy(speakWhenPhoneLocked = false)
        assertFalse(
            BackgroundEventEvaluator.shouldSpeakAnnouncement(
                settings = muteLocked,
                isScreenInteractive = true,
                isDeviceLocked = true,
                isVoiceLiveActive = false
            ).first
        )

        // Switching to a third-party app still speaks
        assertTrue(
            BackgroundEventEvaluator.shouldSpeakAnnouncement(
                settings = allEnabled,
                isScreenInteractive = true,
                isDeviceLocked = false,
                isVoiceLiveActive = false
            ).first
        )

        // Active full-duplex MYRA Live session defers announcement politely
        assertFalse(
            BackgroundEventEvaluator.shouldSpeakAnnouncement(
                settings = allEnabled,
                isScreenInteractive = true,
                isDeviceLocked = false,
                isVoiceLiveActive = true
            ).first
        )
    }

    // 4. USB / OTG / Attached & Detached + Fast / Wireless Charging
    @Test
    fun `usb, otg, device attach detach, fast charging, and wireless charging detect accurately`() {
        val settings = BackgroundMonitoringSettings()
        val base = SystemPowerSnapshot(batteryPercent = 65)

        // USB data connect & disconnect
        val usbOnSnap = BackgroundEventEvaluator.extractUsbStateSnapshot(
            Intent("android.hardware.usb.action.USB_STATE").putExtra("connected", true),
            base
        )
        val usbOnEval = BackgroundEventEvaluator.evaluate(
            previous = base,
            current = usbOnSnap,
            triggerKind = SystemEventTriggerKind.USB_STATE,
            settings = settings,
            announcedMilestones = emptySet()
        )
        assertEquals(listOf(BackgroundEventType.USB_CONNECTED), usbOnEval.detectedEvents)

        // OTG host connect + device attached
        val otgSnap = usbOnEval.updatedSnapshot.copy(
            isUsbHostOtgConnected = true,
            attachedUsbDeviceCount = 1
        )
        val otgEval = BackgroundEventEvaluator.evaluate(
            previous = usbOnEval.updatedSnapshot,
            current = otgSnap,
            triggerKind = SystemEventTriggerKind.USB_DEVICE_ATTACHED,
            settings = settings,
            announcedMilestones = emptySet()
        )
        assertTrue(otgEval.detectedEvents.contains(BackgroundEventType.USB_OTG_CONNECTED))
        assertTrue(otgEval.detectedEvents.contains(BackgroundEventType.USB_DEVICE_ATTACHED))

        // Swapping to AC charger with >= 15W clears USB data and triggers CHARGER_CONNECTED + FAST_CHARGING
        val fastAcIntent = Intent(Intent.ACTION_BATTERY_CHANGED).apply {
            putExtra(BatteryManager.EXTRA_LEVEL, 65)
            putExtra(BatteryManager.EXTRA_SCALE, 100)
            putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING)
            putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_AC)
            putExtra("max_charging_current", 3_000_000) // 3A
            putExtra("max_charging_voltage", 9_000_000) // 9V = 27W
        }
        val fastSnap = BackgroundEventEvaluator.extractBatterySnapshot(fastAcIntent, otgEval.updatedSnapshot)
        assertFalse(fastSnap.isUsbDataConnected)
        assertTrue(fastSnap.isFastCharging)
        val fastEval = BackgroundEventEvaluator.evaluate(
            previous = otgEval.updatedSnapshot,
            current = fastSnap,
            triggerKind = SystemEventTriggerKind.BATTERY_CHANGED,
            settings = settings,
            announcedMilestones = emptySet()
        )
        assertTrue(fastEval.detectedEvents.contains(BackgroundEventType.CHARGER_CONNECTED))
        assertTrue(fastEval.detectedEvents.contains(BackgroundEventType.FAST_CHARGING))

        // Wireless charging transition from unplugged
        val unplugged = SystemPowerSnapshot(batteryPercent = 65)
        val wirelessSnap = BackgroundEventEvaluator.extractBatterySnapshot(
            Intent(Intent.ACTION_BATTERY_CHANGED).apply {
                putExtra(BatteryManager.EXTRA_LEVEL, 65)
                putExtra(BatteryManager.EXTRA_SCALE, 100)
                putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING)
                putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_WIRELESS)
            },
            unplugged
        )
        val wirelessEval = BackgroundEventEvaluator.evaluate(
            previous = unplugged,
            current = wirelessSnap,
            triggerKind = SystemEventTriggerKind.BATTERY_CHANGED,
            settings = settings,
            announcedMilestones = emptySet()
        )
        assertEquals(listOf(BackgroundEventType.WIRELESS_CHARGING), wirelessEval.detectedEvents)
    }

    // 5 & 6. Battery 50%, 100%, Full, Low & hysteresis no-duplicate protection
    @Test
    fun `battery milestones fire once with hysteresis and full battery avoids double 100 alert`() {
        val settings = BackgroundMonitoringSettings()
        val at49 = SystemPowerSnapshot(
            batteryPercent = 49,
            plugType = PlugType.AC,
            isCharging = true
        )
        val at50 = at49.copy(batteryPercent = 50)
        val eval50 = BackgroundEventEvaluator.evaluate(
            previous = at49,
            current = at50,
            triggerKind = SystemEventTriggerKind.BATTERY_CHANGED,
            settings = settings,
            announcedMilestones = emptySet()
        )
        assertEquals(listOf(BackgroundEventType.BATTERY_50), eval50.detectedEvents)
        assertEquals(
            "Boss Battery 50% hoica.",
            settings.resolveAnnouncementText(BackgroundEventType.BATTERY_50)
        )

        // Bounce 50 -> 49 -> 50 within +/-3% hysteresis must NOT repeat BATTERY_50
        val bounce49 = BackgroundEventEvaluator.evaluate(
            previous = eval50.updatedSnapshot,
            current = eval50.updatedSnapshot.copy(batteryPercent = 49),
            triggerKind = SystemEventTriggerKind.BATTERY_CHANGED,
            settings = settings,
            announcedMilestones = eval50.updatedMilestones
        )
        val bounceBack50 = BackgroundEventEvaluator.evaluate(
            previous = bounce49.updatedSnapshot,
            current = bounce49.updatedSnapshot.copy(batteryPercent = 50),
            triggerKind = SystemEventTriggerKind.BATTERY_CHANGED,
            settings = settings,
            announcedMilestones = bounce49.updatedMilestones
        )
        assertTrue("Bounce within 3% must not re-fire 50%", bounceBack50.detectedEvents.isEmpty())

        // Reaching 100% + FULL emits BATTERY_FULL only (no duplicate BATTERY_100 + BATTERY_FULL pair)
        val at99 = SystemPowerSnapshot(batteryPercent = 99, plugType = PlugType.AC, isCharging = true)
        val at100Full = SystemPowerSnapshot(
            batteryPercent = 100,
            plugType = PlugType.AC,
            isCharging = false,
            isBatteryFull = true
        )
        val fullEval = BackgroundEventEvaluator.evaluate(
            previous = at99,
            current = at100Full,
            triggerKind = SystemEventTriggerKind.BATTERY_CHANGED,
            settings = settings,
            announcedMilestones = emptySet()
        )
        assertEquals(listOf(BackgroundEventType.BATTERY_FULL), fullEval.detectedEvents)
        assertEquals(
            "Boss Battery Fully Charged.",
            settings.resolveAnnouncementText(BackgroundEventType.BATTERY_FULL)
        )

        // Low battery event
        val at16 = SystemPowerSnapshot(batteryPercent = 16, plugType = PlugType.NONE, isCharging = false)
        val at15 = SystemPowerSnapshot(batteryPercent = 15, plugType = PlugType.NONE, isCharging = false, isBatteryLow = true)
        val lowEval = BackgroundEventEvaluator.evaluate(
            previous = at16,
            current = at15,
            triggerKind = SystemEventTriggerKind.BATTERY_CHANGED,
            settings = settings,
            announcedMilestones = emptySet()
        )
        assertEquals(listOf(BackgroundEventType.BATTERY_LOW), lowEval.detectedEvents)
        assertEquals(
            "Boss Battery Low, Please Charge.",
            settings.resolveAnnouncementText(BackgroundEventType.BATTERY_LOW)
        )
    }

    // 7. DataStore persistence of toggles, language, gender, custom messages, and dedup state
    @Test
    fun `preferences repository persists all toggles, language, gender, and custom messages`() = runBlocking {
        val repo = createTestPreferencesRepo("prefs_persist")
        repo.setMonitoringEnabled(true)
        repo.setUsbMonitoringEnabled(false)
        repo.setSpeakWhenPhoneLocked(false)
        repo.setAnnouncementLanguage(AnnouncementLanguage.ENGLISH)
        repo.setVoiceGender(AnnouncementVoiceGender.MALE)
        repo.setCustomMessage(BackgroundEventType.CHARGER_CONNECTED, "Power adapter active, Captain.")
        repo.saveDeduplicationState(
            snapshot = SystemPowerSnapshot(batteryPercent = 80, plugType = PlugType.AC, isCharging = true),
            announcedMilestones = setOf(50, 80)
        )

        val settings = repo.settingsFlow.first()
        assertTrue(settings.monitoringEnabled)
        assertFalse(settings.usbMonitoringEnabled)
        assertFalse(settings.speakWhenPhoneLocked)
        assertEquals(AnnouncementLanguage.ENGLISH, settings.announcementLanguage)
        assertEquals(AnnouncementVoiceGender.MALE, settings.voiceGender)
        assertEquals(
            "Power adapter active, Captain.",
            settings.resolveAnnouncementText(BackgroundEventType.CHARGER_CONNECTED)
        )

        val dedup = repo.readDeduplicationState()
        assertEquals(80, dedup.lastBatteryPercent)
        assertTrue(dedup.lastPlugged)
        assertEquals("50,80", dedup.announcedMilestonesCsv)

        repo.resetCustomMessage(BackgroundEventType.CHARGER_CONNECTED)
        assertEquals(
            "Charger connected.",
            repo.getSettingsSnapshot().resolveAnnouncementText(BackgroundEventType.CHARGER_CONNECTED)
        )
    }

    // 8. AnnouncementEngine sequential queue, selected MYRA Voice enforcement & reconnect recovery
    @Test
    fun `announcement engine queues sequentially using only selected voice and recovers from failure`() = runBlocking {
        val fakeVoice = FakeVoiceDriver(failFirstSpeak = true, delayPerSpeakMs = 25L)
        val fakeFocus = FakeFocusDriver()
        val engine = AnnouncementEngine.createForTest(fakeVoice, fakeFocus)

        val selectedKore = VoiceCatalog.resolveVoice("Kore")
        val selectedCharon = VoiceCatalog.resolveVoice("Charon")

        // Queue two announcements concurrently using exact selected voices
        assertTrue(
            engine.enqueue(
                message = "First message",
                language = AnnouncementLanguage.ENGLISH,
                selectedVoice = selectedKore
            )
        )
        val secondOk = engine.speakAndAwait(
            message = "Second message",
            language = AnnouncementLanguage.BANGLA,
            selectedVoice = selectedCharon
        )

        assertTrue(secondOk)
        assertEquals(1, fakeVoice.maxConcurrentObserved)
        assertEquals(listOf("First message", "Second message"), fakeVoice.spokenTexts)
        assertTrue(fakeVoice.configuredVoices.any { it.second.apiVoiceName == "Kore" })
        assertTrue(fakeVoice.configuredVoices.any { it.second.apiVoiceName == "Charon" })
        assertTrue("Selected voice engine should re-initialize after failure", fakeVoice.initCalls >= 2)
        assertEquals(2, fakeFocus.requestCount)
        assertEquals(2, fakeFocus.abandonCount)

        engine.releaseResources()
        delay(40L)
        assertEquals(VoiceEngineState.IDLE, engine.engineState.value)
    }

    // 9. Persistent Foreground Notification contract
    @Test
    fun `persistent notification matches required title, description, and 3 quick actions`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val activeNotification = BackgroundMonitorService.buildPersistentNotification(context, isPaused = false)
        val activeExtras = activeNotification.extras

        assertEquals(
            "MYRA Background Assistant",
            activeExtras.getString(android.app.Notification.EXTRA_TITLE)
        )
        assertEquals(
            "Battery, USB & Charging Monitoring Active",
            activeExtras.getString(android.app.Notification.EXTRA_TEXT)
        )
        val actionTitles = activeNotification.actions.map { it.title.toString() }
        assertEquals(listOf("Open MYRA", "Pause Monitoring", "Resume Monitoring"), actionTitles)

        val pausedNotification = BackgroundMonitorService.buildPersistentNotification(context, isPaused = true)
        assertTrue(
            pausedNotification.extras.getString(android.app.Notification.EXTRA_TEXT)
                ?.contains("Paused") == true
        )
    }

    // 10. Android Lifecycle: Manifest registration, Boot recovery & Locked/Screen-off monitor dispatch
    @Test
    fun `manifest registers background service and receivers and baseline sync suppresses false initial alerts`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager

        val serviceInfo = pm.getServiceInfo(
            ComponentName(context, BackgroundMonitorService::class.java),
            0
        )
        assertNotNull(serviceInfo)
        assertTrue(
            (serviceInfo.foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) != 0
        )
        assertTrue(
            (serviceInfo.foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) != 0
        )

        val powerReceiverInfo = pm.getReceiverInfo(
            ComponentName(context, PowerAndUsbBroadcastReceiver::class.java),
            0
        )
        assertTrue(powerReceiverInfo.enabled)

        val bootReceiverInfo = pm.getReceiverInfo(
            ComponentName(context, BootAndSystemReceiver::class.java),
            0
        )
        assertTrue(bootReceiverInfo.enabled)

        // Simulate device locked & screen off while PowerAndUsb event enters BackgroundEventMonitor
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        Shadows.shadowOf(powerManager).setIsInteractive(false)
        val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        Shadows.shadowOf(keyguardManager).setKeyguardLocked(true)

        val repo = createTestPreferencesRepo("locked_lifecycle")
        val fakeVoice = FakeVoiceDriver(delayPerSpeakMs = 5L)
        val engine = AnnouncementEngine.createForTest(fakeVoice, FakeFocusDriver())
        val monitor = BackgroundEventMonitor(context, repo, engine)

        // Baseline sync never emits false initial announcements
        monitor.refreshBaseline()
        assertTrue(fakeVoice.spokenTexts.isEmpty())

        // Connecting USB device while screen is off & locked triggers OTG + device attach announcements
        monitor.onBroadcastIntent(Intent(UsbManager.ACTION_USB_DEVICE_ATTACHED))
        delay(120L)
        assertEquals(
            listOf("Boss USB OTG Connected hoica.", "Boss USB Device Attach hoica."),
            fakeVoice.spokenTexts
        )

        monitor.updateServiceStatus(MonitoringServiceStatus.RESTRICTED_BY_OS, "OEM restricted")
        assertEquals(MonitoringServiceStatus.RESTRICTED_BY_OS, monitor.serviceStatus.value)
        assertEquals("OEM restricted", monitor.lastError.value)
    }

    // 11. Cold-start baseline refresh never clobbers persisted unplugged state before POWER_CONNECTED
    @Test
    fun `cold start refreshBaseline preserves persisted state so POWER_CONNECTED still announces`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = createTestPreferencesRepo("cold_start_race")
        repo.saveDeduplicationState(
            snapshot = SystemPowerSnapshot(
                batteryPercent = 52,
                plugType = PlugType.NONE,
                isCharging = false
            ),
            announcedMilestones = setOf(50),
            updatedAtMillis = System.currentTimeMillis() - 30_000L
        )

        // Sticky battery already flipped to AC plugged when OS wakes process for POWER_CONNECTED
        val stickyIntent = Intent(Intent.ACTION_BATTERY_CHANGED).apply {
            putExtra(BatteryManager.EXTRA_LEVEL, 52)
            putExtra(BatteryManager.EXTRA_SCALE, 100)
            putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING)
            putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_AC)
        }
        context.sendStickyBroadcast(stickyIntent)

        val fakeVoice = FakeVoiceDriver(delayPerSpeakMs = 5L)
        val engine = AnnouncementEngine.createForTest(fakeVoice, FakeFocusDriver())
        val monitor = BackgroundEventMonitor(context, repo, engine)

        monitor.refreshBaseline(forceResetMilestones = false)
        monitor.onBroadcastIntent(Intent(Intent.ACTION_POWER_CONNECTED), awaitSpeech = true)

        assertTrue(
            "Expected Boss Charger Connect kora hoica. even when sticky battery already updated; got ${fakeVoice.spokenTexts}",
            fakeVoice.spokenTexts.contains("Boss Charger Connect kora hoica.")
        )
    }

    // 12. Plugged bitmask, OEM fast-charge flags, and Call-for-You personalization
    @Test
    fun `bitmask plug decoding, OEM fast charge flags, and callForYou personalization work cleanly`() {
        val prev = SystemPowerSnapshot(batteryPercent = 40)
        val oemFastIntent = Intent(Intent.ACTION_BATTERY_CHANGED).apply {
            putExtra(BatteryManager.EXTRA_LEVEL, 40)
            putExtra(BatteryManager.EXTRA_SCALE, 100)
            putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING)
            putExtra(
                BatteryManager.EXTRA_PLUGGED,
                BatteryManager.BATTERY_PLUGGED_AC or BatteryManager.BATTERY_PLUGGED_USB
            )
            putExtra("hv_charger", true)
        }
        val snap = BackgroundEventEvaluator.extractBatterySnapshot(oemFastIntent, prev)
        assertEquals(PlugType.AC, snap.plugType)
        assertTrue(snap.isFastCharging)

        val settings = BackgroundMonitoringSettings(announcementLanguage = AnnouncementLanguage.BANGLA)
        assertEquals(
            "Boss Charger Connect kora hoica.",
            settings.resolveAnnouncementText(BackgroundEventType.CHARGER_CONNECTED)
        )
        assertEquals(
            "Sabbir Charger Connect kora hoica.",
            settings.resolveAnnouncementText(BackgroundEventType.CHARGER_CONNECTED, "Sabbir")
        )
    }
}
