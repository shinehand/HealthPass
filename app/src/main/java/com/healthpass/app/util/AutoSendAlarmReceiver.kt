package com.healthpass.app.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AutoSendAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val recipientId = intent.getLongExtra(AutoSendScheduler.EXTRA_RECIPIENT_ID, -1L)
        val scheduledTime = intent.getStringExtra(AutoSendScheduler.EXTRA_SCHEDULED_TIME)
            ?: AutoSendScheduler.DEFAULT_SCHEDULED_TIME_LABEL
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AutoSendDispatcher.handle(context.applicationContext, recipientId, scheduledTime)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
