/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.settings

import android.content.Context
import android.os.PowerManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.background.AnnouncementEngine
import com.example.background.AnnouncementLanguage
import com.example.background.AnnouncementLogEntry
import com.example.background.AnnouncementVoiceGender
import com.example.background.BackgroundEventMonitor
import com.example.background.BackgroundEventType
import com.example.background.BackgroundMonitorService
import com.example.background.BackgroundMonitoringSettings
import com.example.background.BackgroundMonitoringWorker
import com.example.background.BackgroundPreferencesRepository
import com.example.background.MonitoringServiceStatus
import com.example.background.SystemPowerSnapshot
import com.example.background.VoiceEngineState
import com.example.data.repository.SettingsRepository
import com.example.device.permissions.PermissionInspector
import com.example.voice.selection.VoiceCatalog
import com.example.voice.selection.VoiceCategory
import com.example.voice.selection.VoiceOption
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class BackgroundSettingsUiFeedback(
    val isBatteryOptimizationIgnored: Boolean = false,
    val isNotificationsGranted: Boolean = true,
    val feedbackMessage: String? = null,
    val errorMessage: String? = null,
    val isTestingSpeech: Boolean = false
)

@HiltViewModel
class BackgroundSettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesRepository: BackgroundPreferencesRepository,
    private val settingsRepository: SettingsRepository,
    private val eventMonitor: BackgroundEventMonitor,
    private val announcementEngine: AnnouncementEngine
) : ViewModel() {

    val settings: StateFlow<BackgroundMonitoringSettings> = preferencesRepository.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = BackgroundMonitoringSettings()
        )

    val selectedVoice: StateFlow<VoiceOption> = settingsRepository.settingsFlow
        .map { it.activeVoiceOption }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = VoiceCatalog.femaleVoices.first()
        )

    val serviceStatus: StateFlow<MonitoringServiceStatus> = eventMonitor.serviceStatus
    val powerSnapshot: StateFlow<SystemPowerSnapshot> = eventMonitor.powerSnapshot
    val recentLogs: StateFlow<List<AnnouncementLogEntry>> = eventMonitor.recentLogs
    val monitorError: StateFlow<String?> = eventMonitor.lastError
    val voiceEngineState: StateFlow<VoiceEngineState> = announcementEngine.engineState
    val voiceStatusMessage: StateFlow<String> = announcementEngine.lastStatusMessage

    private val _uiFeedback = MutableStateFlow(BackgroundSettingsUiFeedback())
    val uiFeedback: StateFlow<BackgroundSettingsUiFeedback> = _uiFeedback.asStateFlow()

    init {
        refreshSystemStatus()
    }

    fun refreshSystemStatus() {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryIgnored = powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
        val notifGranted = PermissionInspector.isNotificationsGranted(context)
        _uiFeedback.update {
            it.copy(
                isBatteryOptimizationIgnored = batteryIgnored,
                isNotificationsGranted = notifGranted
            )
        }
        viewModelScope.launch {
            eventMonitor.refreshBaseline(forceResetMilestones = false)
        }
    }

    fun setMonitoringEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setMonitoringEnabled(enabled)
            if (enabled) {
                preferencesRepository.setPaused(false)
                BackgroundMonitoringWorker.schedulePeriodic(context)
                val started = BackgroundMonitorService.startOrSync(context)
                _uiFeedback.update {
                    it.copy(
                        feedbackMessage = if (started) {
                            "MYRA Always Active Background Monitoring enabled."
                        } else {
                            "Monitoring preference saved; Android deferred immediate foreground startup."
                        },
                        errorMessage = null
                    )
                }
            } else {
                BackgroundMonitoringWorker.cancelPeriodic(context)
                BackgroundMonitorService.stop(context)
                announcementEngine.releaseResources()
                eventMonitor.updateServiceStatus(MonitoringServiceStatus.STOPPED)
                _uiFeedback.update {
                    it.copy(
                        feedbackMessage = "Background monitoring stopped.",
                        errorMessage = null
                    )
                }
            }
        }
    }

    fun togglePauseResume() {
        viewModelScope.launch {
            val paused = settings.value.isManuallyPaused
            if (paused) {
                preferencesRepository.setMonitoringEnabled(true)
                preferencesRepository.setPaused(false)
                BackgroundMonitoringWorker.schedulePeriodic(context)
                BackgroundMonitorService.resume(context)
                _uiFeedback.update {
                    it.copy(feedbackMessage = "Background monitoring resumed.", errorMessage = null)
                }
            } else {
                preferencesRepository.setPaused(true)
                BackgroundMonitorService.pause(context)
                _uiFeedback.update {
                    it.copy(feedbackMessage = "Background monitoring paused.", errorMessage = null)
                }
            }
        }
    }

    fun setUsbMonitoringEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setUsbMonitoringEnabled(enabled)
        }
    }

    fun setChargingMonitoringEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setChargingMonitoringEnabled(enabled)
        }
    }

    fun setBatteryMonitoringEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setBatteryMonitoringEnabled(enabled)
        }
    }

    fun setBackgroundVoiceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setBackgroundVoiceEnabled(enabled)
            if (!enabled) {
                announcementEngine.releaseResources()
            }
        }
    }

    fun setSpeakWhenScreenOff(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setSpeakWhenScreenOff(enabled)
        }
    }

    fun setSpeakWhenPhoneLocked(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setSpeakWhenPhoneLocked(enabled)
        }
    }

    fun setStartMonitoringAfterReboot(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setStartMonitoringAfterReboot(enabled)
        }
    }

    fun setAnnouncementLanguage(language: AnnouncementLanguage) {
        viewModelScope.launch {
            preferencesRepository.setAnnouncementLanguage(language)
            _uiFeedback.update {
                it.copy(feedbackMessage = "Announcement language set to ${language.label}.")
            }
        }
    }

    fun selectVoiceOption(voice: VoiceOption) {
        viewModelScope.launch {
            settingsRepository.setSelectedVoiceName(voice.apiVoiceName)
            preferencesRepository.setVoiceGender(
                if (voice.category == VoiceCategory.FEMALE) {
                    AnnouncementVoiceGender.FEMALE
                } else {
                    AnnouncementVoiceGender.MALE
                }
            )
            _uiFeedback.update {
                it.copy(
                    feedbackMessage = "Active announcement voice set to ${voice.displayName} (${voice.category.label}).",
                    errorMessage = null
                )
            }
        }
    }

    fun saveCustomMessage(eventType: BackgroundEventType, message: String) {
        viewModelScope.launch {
            preferencesRepository.setCustomMessage(eventType, message)
            _uiFeedback.update {
                it.copy(
                    feedbackMessage = "Saved custom announcement for ${eventType.title}.",
                    errorMessage = null
                )
            }
        }
    }

    fun resetCustomMessage(eventType: BackgroundEventType) {
        viewModelScope.launch {
            preferencesRepository.resetCustomMessage(eventType)
            _uiFeedback.update {
                it.copy(feedbackMessage = "Reset ${eventType.title} to default phrasing.")
            }
        }
    }

    fun resetAllCustomMessages() {
        viewModelScope.launch {
            preferencesRepository.resetAllCustomMessages()
            _uiFeedback.update {
                it.copy(feedbackMessage = "All custom announcements restored to defaults.")
            }
        }
    }

    fun testAnnouncement(eventType: BackgroundEventType = BackgroundEventType.CHARGER_CONNECTED) {
        viewModelScope.launch {
            val activeVoice = selectedVoice.value
            _uiFeedback.update { it.copy(isTestingSpeech = true, errorMessage = null) }
            val success = eventMonitor.testAnnouncement(eventType)
            _uiFeedback.update {
                it.copy(
                    isTestingSpeech = false,
                    feedbackMessage = if (success) {
                        "Test announcement spoken via ${activeVoice.displayName}."
                    } else null,
                    errorMessage = if (!success) {
                        "Selected voice (${activeVoice.displayName}) could not speak right now. Check internet connection and tap Reconnect Voice Engine."
                    } else null
                )
            }
        }
    }

    fun recoverVoiceEngine() {
        viewModelScope.launch {
            val recovered = announcementEngine.recoverEngine()
            _uiFeedback.update {
                it.copy(
                    feedbackMessage = if (recovered) {
                        "Selected MYRA Voice (${selectedVoice.value.displayName}) ready."
                    } else null,
                    errorMessage = if (!recovered) {
                        "Selected MYRA Voice is offline. Connect to internet to stream voice announcements."
                    } else null
                )
            }
        }
    }

    fun clearLogs() {
        eventMonitor.clearLogs()
    }

    fun clearFeedback() {
        _uiFeedback.update { it.copy(feedbackMessage = null, errorMessage = null) }
    }
}
