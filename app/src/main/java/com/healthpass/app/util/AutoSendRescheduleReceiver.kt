package com.healthpass.app.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.healthpass.app.data.RecipientStore

class AutoSendRescheduleReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                val store = RecipientStore(context)
                store.getAll()
                    .filter { it.autoSendEnabled }
                    .forEach { recipient ->
                        AutoSendScheduler.scheduleAll(
                            context = context,
                            recipientId = recipient.id,
                            times = recipient.autoSendTimes,
                            previousTimes = recipient.autoSendTimes
                        )
                    }
            }
        }
    }
}
