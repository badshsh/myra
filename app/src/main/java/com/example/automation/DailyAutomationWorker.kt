package com.example.automation

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface AutomationWorkerEntryPoint {
    fun automationEngine(): AutomationEngine
}

class DailyAutomationWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val ruleId = inputData.getString(KEY_RULE_ID) ?: return Result.failure()
        val ep = EntryPointAccessors.fromApplication(
            applicationContext,
            AutomationWorkerEntryPoint::class.java
        )
        ep.automationEngine().onScheduledRuleFired(ruleId)
        return Result.success()
    }

    companion object {
        const val KEY_RULE_ID = "rule_id"
    }
}
