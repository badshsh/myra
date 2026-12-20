/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.background

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import android.os.PowerManager
import android.util.Log
import com.example.data.repository.SettingsRepository
import com.example.domain.model.ModelCatalog
import com.example.voice.audio.VoiceForegroundBridge
import com.example.voice.selection.VoiceCatalog
import com.example.voice.selection.VoiceOption
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BackgroundEventMonitor private constructor(
    context: Context,
    private val preferencesRepository: BackgroundPreferencesRepository,
    private val announcementEngine: AnnouncementEngine,
    private val settingsRepository: SettingsRepository?,
    @Suppress("UNUSED_PARAMETER") internalMarker: Byte
) {
    private val context: Context = context.applicationContext

    @Inject
    constructor(
        @ApplicationContext context: Context,
        preferencesRepository: BackgroundPreferencesRepository,
        announcementEngine: AnnouncementEngine,
        settingsRepository: SettingsRepository
    ) : this(
        context = context,
        preferencesRepository = preferencesRepository,
        announcementEngine = announcementEngine,
        settingsRepository = settingsRepository,
        internalMarker = 0
    )

    internal constructor(
        context: Context,
        preferencesRepository: BackgroundPreferencesRepository,
        announcementEngine: AnnouncementEngine
    ) : this(
        context = context,
        preferencesRepository = preferencesRepository,
        announcementEngine = announcementEngine,
        settingsRepository = null,
        internalMarker = 0
    )

    private val evaluationMutex = Mutex()

    private val _serviceStatus = MutableStateFlow(MonitoringServiceStatus.STOPPED)
    val serviceStatus: StateFlow<MonitoringServiceStatus> = _serviceStatus.asStateFlow()

    private val _powerSnapshot = MutableStateFlow(SystemPowerSnapshot())
    val powerSnapshot: StateFlow<SystemPowerSnapshot> = _powerSnapshot.asStateFlow()

    private val _recentLogs = MutableStateFlow<List<AnnouncementLogEntry>>(emptyList())
    val recentLogs: StateFlow<List<AnnouncementLogEntry>> = _recentLogs.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    @Volatile
    private var inMemoryPreviousSnapshot: SystemPowerSnapshot? = null

    @Volatile
    private var announcedMilestones: Set<Int> = emptySet()

    @Volatile
    private var lastEventDispatchedAt = mutableMapOf<BackgroundEventType, Long>()

    fun updateServiceStatus(status: MonitoringServiceStatus, errorMessage: String? = null) {
        _serviceStatus.value = status
        _lastError.value = errorMessage
    }

    suspend fun refreshBaseline(forceResetMilestones: Boolean = false) {
        evaluationMutex.withLock {
            if (!forceResetMilestones && inMemoryPreviousSnapshot != null) {
                return@withLock
            }

            val persisted = runCatching { preferencesRepository.readDeduplicationState() }.getOrNull()
            if (!forceResetMilestones && persisted != null && persisted.lastSnapshotUpdatedAtMillis > 0L) {
                val restored = persistedToSnapshot(persisted)
                val savedMilestones = parseMilestonesCsv(persisted.announcedMilestonesCsv)
                inMemoryPreviousSnapshot = restored
                announcedMilestones = savedMilestones
                _powerSnapshot.value = restored
                return@withLock
            }

            val batteryIntent = runCatching {
                context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            }.getOrNull()

            val usbDeviceCount = readAttachedUsbDeviceCount()
            val base = SystemPowerSnapshot(attachedUsbDeviceCount = usbDeviceCount)
            val hydrated = if (batteryIntent != null) {
                BackgroundEventEvaluator.extractBatterySnapshot(batteryIntent, base)
            } else {
                base
            }

            announcedMilestones = hydrated.batteryPercent
                .takeIf { it in BackgroundEventType.batteryMilestoneMap }
                ?.let { setOf(it) } ?: emptySet()

            inMemoryPreviousSnapshot = hydrated
            _powerSnapshot.value = hydrated
            runCatching {
                preferencesRepository.saveDeduplicationState(hydrated, announcedMilestones)
            }
        }
    }

    suspend fun onBroadcastIntent(intent: Intent, awaitSpeech: Boolean = false) {
        val action = intent.action ?: return
        evaluationMutex.withLock {
            val settings = runCatching { preferencesRepository.getSettingsSnapshot() }
                .getOrDefault(BackgroundMonitoringSettings())

            val wasInMemoryNull = inMemoryPreviousSnapshot == null
            val persistedBefore = if (wasInMemoryNull) {
                runCatching { preferencesRepository.readDeduplicationState() }.getOrNull()
            } else null

            var prev = ensurePreviousSnapshotLocked(action = action, persisted = persistedBefore)
            val usbCount = readAttachedUsbDeviceCount()

            if (wasInMemoryNull && persistedBefore != null && persistedBefore.lastSnapshotUpdatedAtMillis > 0L) {
                val ageMs = System.currentTimeMillis() - persistedBefore.lastSnapshotUpdatedAtMillis
                if (ageMs > COLD_WAKE_RECONCILE_MS) {
                    if (action == Intent.ACTION_POWER_CONNECTED && prev.isPluggedIn) {
                        prev = prev.copy(
                            plugType = PlugType.NONE,
                            isCharging = false,
                            isFastCharging = false,
                            isBatteryFull = false
                        )
                    } else if (action == Intent.ACTION_POWER_DISCONNECTED && !prev.isPluggedIn && !prev.isCharging) {
                        prev = prev.copy(
                            plugType = PlugType.AC,
                            isCharging = true
                        )
                    }
                }
            }

            val (triggerKind, nextSnapshot) = when (action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    SystemEventTriggerKind.BATTERY_CHANGED to
                        BackgroundEventEvaluator.extractBatterySnapshot(
                            intent,
                            prev.copy(attachedUsbDeviceCount = usbCount)
                        )
                }
                Intent.ACTION_POWER_CONNECTED -> {
                    val stickyBattery = runCatching {
                        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    }.getOrNull()
                    val pluggedSnapshot = if (stickyBattery != null) {
                        BackgroundEventEvaluator.extractBatterySnapshot(stickyBattery, prev)
                    } else {
                        prev.copy(plugType = PlugType.AC, isCharging = true)
                    }
                    val finalSnap = if (!pluggedSnapshot.isPluggedIn) {
                        pluggedSnapshot.copy(
                            plugType = PlugType.AC,
                            isCharging = true,
                            isBatteryFull = false
                        )
                    } else {
                        pluggedSnapshot
                    }
                    SystemEventTriggerKind.POWER_CONNECTED to finalSnap.copy(attachedUsbDeviceCount = usbCount)
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    SystemEventTriggerKind.POWER_DISCONNECTED to prev.copy(
                        plugType = PlugType.NONE,
                        isCharging = false,
                        isBatteryFull = false,
                        isFastCharging = false,
                        isUsbDataConnected = false,
                        attachedUsbDeviceCount = usbCount
                    )
                }
                Intent.ACTION_BATTERY_LOW -> {
                    SystemEventTriggerKind.BATTERY_LOW to prev.copy(
                        isBatteryLow = true,
                        attachedUsbDeviceCount = usbCount
                    )
                }
                Intent.ACTION_BATTERY_OKAY -> {
                    SystemEventTriggerKind.BATTERY_OKAY to prev.copy(
                        isBatteryLow = false,
                        attachedUsbDeviceCount = usbCount
                    )
                }
                "android.hardware.usb.action.USB_STATE" -> {
                    SystemEventTriggerKind.USB_STATE to
                        BackgroundEventEvaluator.extractUsbStateSnapshot(
                            intent,
                            prev.copy(attachedUsbDeviceCount = usbCount)
                        )
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    SystemEventTriggerKind.USB_DEVICE_ATTACHED to prev.copy(
                        attachedUsbDeviceCount = usbCount.coerceAtLeast(prev.attachedUsbDeviceCount + 1),
                        isUsbHostOtgConnected = true
                    )
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    SystemEventTriggerKind.USB_DEVICE_DETACHED to prev.copy(
                        attachedUsbDeviceCount = usbCount.coerceAtMost((prev.attachedUsbDeviceCount - 1).coerceAtLeast(0)),
                        isUsbHostOtgConnected = usbCount > 0
                    )
                }
                else -> return@withLock
            }

            val eval = BackgroundEventEvaluator.evaluate(
                previous = prev,
                current = nextSnapshot,
                triggerKind = triggerKind,
                settings = settings,
                announcedMilestones = announcedMilestones
            )

            inMemoryPreviousSnapshot = eval.updatedSnapshot
            announcedMilestones = eval.updatedMilestones
            _powerSnapshot.value = eval.updatedSnapshot

            runCatching {
                preferencesRepository.saveDeduplicationState(
                    eval.updatedSnapshot,
                    eval.updatedMilestones
                )
            }

            if (eval.detectedEvents.isEmpty()) return@withLock

            dispatchDetectedEvents(eval.detectedEvents, settings, awaitSpeech = awaitSpeech)
        }
    }

    suspend fun testAnnouncement(eventType: BackgroundEventType = BackgroundEventType.CHARGER_CONNECTED): Boolean {
        val settings = preferencesRepository.getSettingsSnapshot()
        val (selectedVoice, voiceModelId, outputVolume, callForYouName) = resolveSelectedVoiceProfile(settings)
        val message = settings.resolveAnnouncementText(eventType, callForYouName)
        val spoken = announcementEngine.speakAndAwait(
            message = message,
            language = settings.announcementLanguage,
            selectedVoice = selectedVoice,
            voiceModelId = voiceModelId,
            outputVolume = outputVolume,
            eventType = eventType
        )
        appendLog(
            AnnouncementLogEntry(
                id = UUID.randomUUID().toString(),
                timestampMillis = System.currentTimeMillis(),
                eventType = eventType,
                message = message,
                spoken = spoken,
                detailNote = if (spoken) {
                    "Manual Test Spoken (${selectedVoice.displayName})"
                } else {
                    "Selected MYRA Voice (${selectedVoice.displayName}) unavailable"
                }
            )
        )
        return spoken
    }

    suspend fun checkPeriodicBatteryFallback(awaitSpeech: Boolean = false) {
        val batteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull() ?: return
        onBroadcastIntent(batteryIntent, awaitSpeech = awaitSpeech)
    }

    fun clearLogs() {
        _recentLogs.value = emptyList()
    }

    private data class ResolvedVoiceConfig(
        val selectedVoice: VoiceOption,
        val voiceModelId: String,
        val outputVolume: Float,
        val callForYouName: String
    )

    private suspend fun resolveSelectedVoiceProfile(
        bgSettings: BackgroundMonitoringSettings
    ): ResolvedVoiceConfig {
        val appSettings = runCatching { settingsRepository?.settingsFlow?.first() }.getOrNull()
        if (appSettings != null) {
            return ResolvedVoiceConfig(
                selectedVoice = appSettings.activeVoiceOption,
                voiceModelId = appSettings.activeVoiceModel,
                outputVolume = appSettings.voiceOutputVolume,
                callForYouName = appSettings.callForYouName
            )
        }
        val fallbackVoice = when (bgSettings.voiceGender) {
            AnnouncementVoiceGender.FEMALE -> VoiceCatalog.femaleVoices.first()
            AnnouncementVoiceGender.MALE -> VoiceCatalog.maleVoices.first()
        }
        return ResolvedVoiceConfig(
            selectedVoice = fallbackVoice,
            voiceModelId = ModelCatalog.DEFAULT_LIVE_MODEL,
            outputVolume = 1.0f,
            callForYouName = ""
        )
    }

    private fun parseMilestonesCsv(csv: String): Set<Int> = csv
        .split(',')
        .mapNotNull { it.trim().toIntOrNull() }
        .toSet()

    private fun persistedToSnapshot(persisted: PersistedEventDeduplicationState): SystemPowerSnapshot =
        SystemPowerSnapshot(
            batteryPercent = persisted.lastBatteryPercent,
            isCharging = persisted.lastCharging,
            isBatteryFull = persisted.lastBatteryFull,
            isBatteryLow = persisted.lastBatteryLow,
            plugType = enumValues<PlugType>().firstOrNull { it.name == persisted.lastPlugTypeName } ?: PlugType.NONE,
            isFastCharging = persisted.lastFastCharging,
            isUsbDataConnected = persisted.lastUsbConnected,
            isUsbHostOtgConnected = persisted.lastOtgConnected,
            attachedUsbDeviceCount = persisted.lastUsbDeviceCount
        )

    private suspend fun ensurePreviousSnapshotLocked(
        action: String,
        persisted: PersistedEventDeduplicationState?
    ): SystemPowerSnapshot {
        inMemoryPreviousSnapshot?.let { return it }

        val effectivePersisted = persisted ?: runCatching { preferencesRepository.readDeduplicationState() }.getOrNull()
        val restored = if (effectivePersisted != null && effectivePersisted.lastSnapshotUpdatedAtMillis > 0L) {
            announcedMilestones = parseMilestonesCsv(effectivePersisted.announcedMilestonesCsv)
            persistedToSnapshot(effectivePersisted)
        } else {
            val batteryIntent = runCatching {
                context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            }.getOrNull()
            val base = SystemPowerSnapshot(attachedUsbDeviceCount = readAttachedUsbDeviceCount())
            val hydrated = if (batteryIntent != null) {
                BackgroundEventEvaluator.extractBatterySnapshot(batteryIntent, base)
            } else {
                base
            }
            when (action) {
                Intent.ACTION_POWER_CONNECTED -> hydrated.copy(
                    plugType = PlugType.NONE,
                    isCharging = false,
                    isFastCharging = false,
                    isBatteryFull = false
                )
                Intent.ACTION_POWER_DISCONNECTED -> hydrated.copy(
                    plugType = if (hydrated.isPluggedIn) hydrated.plugType else PlugType.AC,
                    isCharging = true
                )
                Intent.ACTION_BATTERY_LOW -> hydrated.copy(isBatteryLow = false)
                else -> hydrated
            }
        }

        inMemoryPreviousSnapshot = restored
        _powerSnapshot.value = restored
        return restored
    }

    private suspend fun dispatchDetectedEvents(
        events: List<BackgroundEventType>,
        settings: BackgroundMonitoringSettings,
        awaitSpeech: Boolean
    ) {
        val now = System.currentTimeMillis()
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isInteractive = powerManager?.isInteractive ?: true
        val isLocked = keyguardManager?.isKeyguardLocked ?: false
        val isVoiceLive = VoiceForegroundBridge.isLiveSessionActive.value

        val (canSpeak, gateReason) = BackgroundEventEvaluator.shouldSpeakAnnouncement(
            settings = settings,
            isScreenInteractive = isInteractive,
            isDeviceLocked = isLocked,
            isVoiceLiveActive = isVoiceLive
        )
        val voiceConfig = resolveSelectedVoiceProfile(settings)

        for (event in events) {
            val lastFired = lastEventDispatchedAt[event] ?: 0L
            if (now - lastFired < MIN_SAME_EVENT_COOLDOWN_MS) {
                continue
            }
            lastEventDispatchedAt[event] = now

            val message = settings.resolveAnnouncementText(event, voiceConfig.callForYouName)
            if (canSpeak) {
                val spokenOrQueued = if (awaitSpeech) {
                    announcementEngine.speakAndAwait(
                        message = message,
                        language = settings.announcementLanguage,
                        selectedVoice = voiceConfig.selectedVoice,
                        voiceModelId = voiceConfig.voiceModelId,
                        outputVolume = voiceConfig.outputVolume,
                        eventType = event
                    )
                } else {
                    announcementEngine.enqueue(
                        message = message,
                        language = settings.announcementLanguage,
                        selectedVoice = voiceConfig.selectedVoice,
                        voiceModelId = voiceConfig.voiceModelId,
                        outputVolume = voiceConfig.outputVolume,
                        eventType = event
                    )
                }
                appendLog(
                    AnnouncementLogEntry(
                        id = UUID.randomUUID().toString(),
                        timestampMillis = now,
                        eventType = event,
                        message = message,
                        spoken = spokenOrQueued,
                        detailNote = when {
                            awaitSpeech && spokenOrQueued ->
                                "Spoken via ${voiceConfig.selectedVoice.displayName} (${settings.announcementLanguage.label})"
                            awaitSpeech ->
                                announcementEngine.lastStatusMessage.value
                            spokenOrQueued ->
                                "Queued via ${voiceConfig.selectedVoice.displayName} (${settings.announcementLanguage.label})"
                            else -> "Speech queue full"
                        }
                    )
                )
                Log.i(TAG, "Event ${event.id} dispatched (await=$awaitSpeech, ok=$spokenOrQueued) via ${voiceConfig.selectedVoice.displayName}")
            } else {
                appendLog(
                    AnnouncementLogEntry(
                        id = UUID.randomUUID().toString(),
                        timestampMillis = now,
                        eventType = event,
                        message = message,
                        spoken = false,
                        detailNote = gateReason
                    )
                )
            }
        }
    }

    private fun readAttachedUsbDeviceCount(): Int = runCatching {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
        usbManager?.deviceList?.size ?: 0
    }.getOrDefault(0)

    private fun appendLog(entry: AnnouncementLogEntry) {
        _recentLogs.update { current ->
            (listOf(entry) + current).take(MAX_LOG_ENTRIES)
        }
    }

    companion object {
        private const val TAG = "BackgroundEventMonitor"
        private const val MIN_SAME_EVENT_COOLDOWN_MS = 1_500L
        private const val COLD_WAKE_RECONCILE_MS = 10_000L
        private const val MAX_LOG_ENTRIES = 30
    }
}
