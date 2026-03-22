package com.healthpass.app.util

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class AutoSendWorker(
    private val context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val recipientId = inputData.getLong(AutoSendScheduler.EXTRA_RECIPIENT_ID, -1L)
        val scheduledTime = inputData.getString(AutoSendScheduler.EXTRA_SCHEDULED_TIME)
            ?: AutoSendScheduler.DEFAULT_SCHEDULED_TIME_LABEL
        return if (AutoSendDispatcher.handle(context, recipientId, scheduledTime)) {
            Result.success()
        } else {
            Result.failure()
        }
    }
}
