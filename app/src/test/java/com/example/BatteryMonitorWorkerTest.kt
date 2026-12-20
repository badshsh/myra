package com.example

import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import androidx.test.core.app.ApplicationProvider
import com.example.alarms.AlarmTimerManager
import com.example.alarms.AlarmTimerRepository
import com.example.automation.AutomationEngine
import com.example.automation.AutomationRepository
import com.example.data.repository.SettingsRepository
import com.example.data.repository.myraDataStore
import com.example.device.DeviceCommandEngine
import com.example.notifications.BatteryMonitorWorker
import com.example.reminders.ReminderRepository
import com.example.reminders.ReminderScheduler
import com.example.security.KeystoreCryptoManager
import com.example.tasks.AgentTaskRepository
import com.example.voice.commands.VoiceToolExecutor
import com.google.firebase.ai.type.FunctionCallPart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BatteryMonitorWorkerTest {

    private fun batteryIntent(
        level: Int,
        scale: Int = 100,
        status: Int = BatteryManager.BATTERY_STATUS_DISCHARGING,
        plugged: Int = 0
    ): Intent = Intent(Intent.ACTION_BATTERY_CHANGED).apply {
        putExtra(BatteryManager.EXTRA_LEVEL, level)
        putExtra(BatteryManager.EXTRA_SCALE, scale)
        putExtra(BatteryManager.EXTRA_STATUS, status)
        putExtra(BatteryManager.EXTRA_PLUGGED, plugged)
        putExtra(BatteryManager.EXTRA_TEMPERATURE, 315)
    }

    @Test
    fun `device command engine evaluates low critical charging and healthy battery states`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = DeviceCommandEngine(context)

        val lowSnap = engine.parseBatterySnapshot(
            batteryIntent = batteryIntent(level = 16),
            isPowerSaveMode = false,
            lowThresholdPercent = 20
        )
        assertEquals(16, lowSnap.percent)
        assertFalse(lowSnap.isCharging)
        assertTrue(lowSnap.isLow)
        assertFalse(lowSnap.isCritical)
        assertEquals(31.5f, lowSnap.temperatureCelsius ?: 0f, 0.05f)

        val lowEval = engine.evaluateLowBatterySnapshot(lowSnap)
        assertTrue(lowEval.shouldAlert)
        assertFalse(lowEval.isCritical)
        assertTrue(lowEval.alertTitle.contains("Low Battery Alert"))
        assertTrue(lowEval.alertMessage.contains("Battery Saver"))

        val critSnap = engine.parseBatterySnapshot(
            batteryIntent = batteryIntent(level = 8),
            isPowerSaveMode = true,
            lowThresholdPercent = 20
        )
        val critEval = engine.evaluateLowBatterySnapshot(critSnap)
        assertTrue(critEval.shouldAlert)
        assertTrue(critEval.isCritical)
        assertTrue(critEval.alertTitle.contains("Critical Battery Alert"))
        assertTrue(critEval.alertMessage.contains("Battery Saver is already active"))

        val chargingSnap = engine.parseBatterySnapshot(
            batteryIntent = batteryIntent(
                level = 14,
                status = BatteryManager.BATTERY_STATUS_CHARGING,
                plugged = BatteryManager.BATTERY_PLUGGED_USB
            ),
            isPowerSaveMode = false,
            lowThresholdPercent = 20
        )
        val chargingEval = engine.evaluateLowBatterySnapshot(chargingSnap)
        assertFalse(chargingEval.shouldAlert)
        assertTrue(chargingEval.alertMessage.contains("charging via USB"))

        val healthySnap = engine.parseBatterySnapshot(
            batteryIntent = batteryIntent(level = 72),
            isPowerSaveMode = false,
            lowThresholdPercent = 20
        )
        assertFalse(engine.evaluateLowBatterySnapshot(healthySnap).shouldAlert)
    }

    @Test
    fun `battery monitor cooldown prevents duplicate alerts unless drop is significant critical or expired`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = DeviceCommandEngine(context)

        val eval18 = engine.evaluateLowBatterySnapshot(
            engine.parseBatterySnapshot(batteryIntent(18), lowThresholdPercent = 20)
        )
        val t0 = 1_700_000_000_000L

        assertTrue(BatteryMonitorWorker.shouldNotifyLowBattery(eval18, 0L, -1, t0))
        assertFalse(BatteryMonitorWorker.shouldNotifyLowBattery(eval18, t0, 18, t0 + TimeUnit.MINUTES.toMillis(20)))

        val eval12 = engine.evaluateLowBatterySnapshot(
            engine.parseBatterySnapshot(batteryIntent(12), lowThresholdPercent = 20)
        )
        assertTrue(BatteryMonitorWorker.shouldNotifyLowBattery(eval12, t0, 18, t0 + TimeUnit.MINUTES.toMillis(20)))

        val eval9 = engine.evaluateLowBatterySnapshot(
            engine.parseBatterySnapshot(batteryIntent(9), lowThresholdPercent = 20)
        )
        assertTrue(BatteryMonitorWorker.shouldNotifyLowBattery(eval9, t0, 12, t0 + TimeUnit.MINUTES.toMillis(10)))

        assertTrue(
            BatteryMonitorWorker.shouldNotifyLowBattery(
                eval18,
                t0,
                18,
                t0 + BatteryMonitorWorker.ALERT_COOLDOWN_MS + 1_000L
            )
        )
    }

    @Test
    fun `settings repository and voice tool configure low battery monitor threshold and toggle`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settingsRepo = SettingsRepository(context.myraDataStore, KeystoreCryptoManager())
        val reminderRepo = ReminderRepository(context)
        val alarmRepo = AlarmTimerRepository(context)
        val automationRepo = AutomationRepository(context)
        val deviceEngine = DeviceCommandEngine(context)
        val automationEngine = AutomationEngine(context, automationRepo, deviceEngine)

        val executor = VoiceToolExecutor(
            deviceCommandEngine = deviceEngine,
            reminderScheduler = ReminderScheduler(context, reminderRepo),
            alarmTimerManager = AlarmTimerManager(context, alarmRepo),
            automationEngine = automationEngine,
            settingsRepository = settingsRepo,
            agentTaskRepository = AgentTaskRepository(context)
        )

        val res = executor.execute(
            FunctionCallPart(
                name = "configure_low_battery_alert",
                args = mapOf(
                    "enabled" to JsonPrimitive(true),
                    "threshold_percent" to JsonPrimitive(25)
                ),
                id = "bat_1"
            )
        )
        assertTrue(res.summaryNote.contains("enabled"))
        assertTrue(res.summaryNote.contains("25%"))
        val updated = settingsRepo.settingsFlow.first()
        assertTrue(updated.lowBatteryAlertsEnabled)
        assertEquals(25, updated.lowBatteryThresholdPercent)

        val pauseRes = executor.execute(
            FunctionCallPart(
                name = "configure_low_battery_alert",
                args = mapOf("enabled" to JsonPrimitive(false)),
                id = "bat_2"
            )
        )
        assertTrue(pauseRes.summaryNote.contains("paused"))
        assertFalse(settingsRepo.settingsFlow.first().lowBatteryAlertsEnabled)

        settingsRepo.setLowBatteryAlertConfig(enabled = true, thresholdPercent = 20)
    }
}
