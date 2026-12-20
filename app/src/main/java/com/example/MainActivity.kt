/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.background.BackgroundEventMonitor
import com.example.background.BackgroundMonitorService
import com.example.background.BackgroundMonitoringWorker
import com.example.background.BackgroundPreferencesRepository
import com.example.background.MonitoringServiceStatus
import com.example.data.repository.SettingsRepository
import com.example.domain.model.AppSettings
import com.example.domain.model.ThemeMode
import com.example.firebase.configureAppCheck
import com.example.navigation.MyraAppRoot
import com.example.navigation.MyraIntentRouter
import com.example.navigation.MyraLaunchRequest
import com.example.ui.theme.MyraTheme
import com.example.voice.audio.BackgroundVoiceService
import com.example.voice.audio.VoiceForegroundBridge
import com.example.voice.audio.WakeWordWatchdogWorker
import com.example.voice.wakeword.MultiPersonWakeRepository
import com.example.voice.wakeword.WakeListenerState
import com.example.voice.wakeword.WakeWordProfileStore
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var wakeWordProfileStore: WakeWordProfileStore

    @Inject
    lateinit var multiPersonWakeRepository: MultiPersonWakeRepository

    @Inject
    lateinit var backgroundPreferencesRepository: BackgroundPreferencesRepository

    @Inject
    lateinit var backgroundEventMonitor: BackgroundEventMonitor

    private var launchRequestCounter by mutableLongStateOf(0L)
    private var pendingLaunchRequest by mutableStateOf<MyraLaunchRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        configureAppCheck(this, intent)
        dispatchLaunchIntent(intent)

        setContent {
            val settings by settingsRepository.settingsFlow
                .collectAsStateWithLifecycle(initialValue = AppSettings())
            val systemDark = isSystemInDarkTheme()
            val useDark = when (settings.themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> systemDark
            }
            LaunchedEffect(useDark) {
                val applySystemBars = {
                    if (!isFinishing && !isDestroyed) {
                        val controller = WindowCompat.getInsetsController(window, window.decorView)
                        controller.isAppearanceLightStatusBars = !useDark
                        controller.isAppearanceLightNavigationBars = !useDark
                    }
                }
                if (window.decorView.isAttachedToWindow) {
                    applySystemBars()
                } else {
                    window.decorView.post { applySystemBars() }
                }
            }
            MyraTheme(themeMode = settings.themeMode) {
                MyraAppRoot(
                    launchRequest = pendingLaunchRequest,
                    onConsumeLaunchRequest = { pendingLaunchRequest = null }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        VoiceForegroundBridge.setAppInForeground(true)
        lifecycleScope.launch {
            val bgSettings = runCatching {
                backgroundPreferencesRepository.getSettingsSnapshot()
            }.getOrNull()
            if (bgSettings != null && bgSettings.monitoringEnabled && !bgSettings.isManuallyPaused) {
                if (backgroundEventMonitor.serviceStatus.value != MonitoringServiceStatus.ACTIVE) {
                    BackgroundMonitoringWorker.schedulePeriodic(this@MainActivity)
                    BackgroundMonitorService.startOrSync(this@MainActivity)
                }
            }

            if (VoiceForegroundBridge.isBackgroundManuallyPaused.value) {
                return@launch
            }
            val settings = runCatching { settingsRepository.settingsFlow.first() }.getOrNull() ?: return@launch
            val wantsOrb = settings.backgroundOrbEnabled && Settings.canDrawOverlays(this@MainActivity)
            val wantsWake = settings.wakeWordAlwaysOnEnabled &&
                (multiPersonWakeRepository.hasAnyEnrolledPerson() ||
                    wakeWordProfileStore.currentProfile()?.isComplete == true)
            val currentWakeState = VoiceForegroundBridge.wakeListenerState.value
            val healthyWake = currentWakeState == WakeListenerState.ARMED ||
                currentWakeState == WakeListenerState.VERIFIED ||
                currentWakeState == WakeListenerState.PAUSED_FOR_LIVE ||
                currentWakeState == WakeListenerState.PAUSED_FOR_ENROLLMENT
            val needsWakeSync = !VoiceForegroundBridge.isForegroundActive.value || (wantsWake && !healthyWake)
            if (wantsOrb || wantsWake) {
                WakeWordWatchdogWorker.schedulePeriodic(this@MainActivity)
                if (needsWakeSync) {
                    BackgroundVoiceService.syncBackgroundState(this@MainActivity)
                }
            } else {
                WakeWordWatchdogWorker.cancelPeriodic(this@MainActivity)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        VoiceForegroundBridge.setAppInForeground(false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configureAppCheck(this, intent)
        dispatchLaunchIntent(intent)
    }

    private fun dispatchLaunchIntent(intent: Intent?) {
        val targetTab = MyraIntentRouter.resolveLaunchTab(intent) ?: return
        launchRequestCounter += 1L
        pendingLaunchRequest = MyraLaunchRequest(
            requestId = launchRequestCounter,
            targetTab = targetTab,
            briefingHint = MyraIntentRouter.isBriefingHint(intent),
            autoStartVoice = MyraIntentRouter.isAutoStartVoice(intent),
            settingsSection = MyraIntentRouter.resolveSettingsSection(intent)
        )
    }
}
