package com.healthpass.app.util

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.AlarmManagerCompat
import java.util.Calendar

object AutoSendScheduler {

    const val EXTRA_RECIPIENT_ID = "recipient_id"
    const val EXTRA_SCHEDULED_TIME = "scheduled_time"
    const val DEFAULT_SCHEDULED_TIME_LABEL = "예약 시각"

    /**
     * 수신자별 각 시각마다 exact alarm 등록
     * 실행 후 리시버가 다음 날 같은 시각을 다시 예약한다.
     */
    fun scheduleAll(
        context: Context,
        recipientId: Long,
        times: List<String>,
        previousTimes: List<String> = emptyList()
    ) {
        cancelForRecipient(context, recipientId, previousTimes + times)
        times.distinct().forEach { time -> scheduleTime(context, recipientId, time) }
    }

    fun scheduleTime(context: Context, recipientId: Long, time: String) {
        val parsed = parseTime(time) ?: return
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val triggerAtMillis = triggerAtMillis(parsed.first, parsed.second)
        val pendingIntent = buildPendingIntent(context, recipientId, time) ?: return

        if (AlarmPermissionHelper.canScheduleExactAlarms(context)) {
            AlarmManagerCompat.setExactAndAllowWhileIdle(
                alarmManager,
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent
            )
        } else {
            AlarmManagerCompat.setAndAllowWhileIdle(
                alarmManager,
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent
            )
        }
    }

    fun rescheduleIfStillEnabled(context: Context, recipientId: Long, time: String) {
        val recipient = com.healthpass.app.data.RecipientStore(context).getAll()
            .firstOrNull { it.id == recipientId && it.autoSendEnabled }
            ?: return
        if (recipient.autoSendTimes.contains(time)) {
            scheduleTime(context, recipientId, time)
        }
    }

    fun cancelForRecipient(context: Context, recipientId: Long, times: List<String>? = null) {
        val knownTimes = times
            ?.distinct()
            ?.filter { parseTime(it) != null }
            ?: com.healthpass.app.data.RecipientStore(context).getAll()
                .firstOrNull { it.id == recipientId }
                ?.autoSendTimes
                ?.distinct()
                ?.filter { parseTime(it) != null }
                .orEmpty()
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        knownTimes.forEach { time ->
            buildPendingIntent(
                context = context,
                recipientId = recipientId,
                time = time,
                createIfMissing = false
            )?.let { pendingIntent ->
                alarmManager.cancel(pendingIntent)
                pendingIntent.cancel()
            }
        }
    }

    fun cancelAll(context: Context) {
        val recipients = com.healthpass.app.data.RecipientStore(context).getAll()
        recipients.forEach { recipient ->
            cancelForRecipient(context, recipient.id, recipient.autoSendTimes)
        }
    }

    private fun parseTime(time: String): Pair<Int, Int>? {
        val parts = time.split(":")
        if (parts.size != 2) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour to minute
    }

    private fun triggerAtMillis(hour: Int, minute: Int): Long {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (!after(now)) add(Calendar.DAY_OF_YEAR, 1)
        }
        return target.timeInMillis
    }

    private fun buildPendingIntent(
        context: Context,
        recipientId: Long,
        time: String,
        createIfMissing: Boolean = true
    ): PendingIntent? {
        val flags = if (createIfMissing) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode(recipientId, time),
            Intent(context, AutoSendAlarmReceiver::class.java).apply {
                action = "com.healthpass.app.AUTO_SEND"
                data = Uri.parse("healthpass://auto-send/$recipientId/$time")
                putExtra(EXTRA_RECIPIENT_ID, recipientId)
                putExtra(EXTRA_SCHEDULED_TIME, time)
            },
            flags
        )
    }

    private fun requestCode(recipientId: Long, time: String): Int {
        return "${recipientId}_$time".hashCode()
    }
}
