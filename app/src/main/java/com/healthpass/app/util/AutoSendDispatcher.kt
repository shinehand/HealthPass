package com.healthpass.app.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.healthpass.app.R
import com.healthpass.app.data.HealthConnectManager
import com.healthpass.app.data.RecipientStore
import com.healthpass.app.model.ContactType
import com.healthpass.app.model.HealthSnapshot
import com.healthpass.app.model.Recipient
import com.healthpass.app.ui.PermissionSetupActivity
import com.healthpass.app.ui.SendActivity

object AutoSendDispatcher {

    private const val CHANNEL_ID = "scheduled_send_reminders"
    private const val CHANNEL_NAME = "예약 전송 알림"

    suspend fun handle(context: Context, recipientId: Long, scheduledTime: String): Boolean {
        return try {
            val manager = HealthConnectManager(context)
            if (!manager.isAvailable() || !manager.hasAutoSendPermissions()) {
                postPermissionWarning(context)
                false
            } else {
                val snapshot = manager.readDailySnapshot()
                val store = RecipientStore(context)
                val targets = if (recipientId != -1L) {
                    store.getAll().filter { it.id == recipientId && it.autoSendEnabled }
                } else {
                    store.getAll().filter { it.autoSendEnabled }
                }

                targets.forEach { recipient ->
                    sendScheduledMessage(context, recipient, snapshot, scheduledTime)
                }
                true
            }
        } catch (_: SecurityException) {
            postPermissionWarning(context)
            false
        } catch (_: Exception) {
            false
        } finally {
            if (recipientId != -1L) {
                AutoSendScheduler.rescheduleIfStillEnabled(context, recipientId, scheduledTime)
            }
        }
    }

    private fun sendScheduledMessage(
        context: Context,
        recipient: Recipient,
        snapshot: HealthSnapshot,
        scheduledTime: String
    ) {
        createNotificationChannel(context)
        val smsTargets = recipient.sendMethods
            .filter { it.type == ContactType.SMS }
            .map { it.contact.trim() }
            .filter { it.isNotBlank() }
            .distinct()
        var sentCount = 0
        var failedCount = 0
        val canAutoSendSms = SmsSender.canSend(context)
        val smsBody = snapshot.toSmsText()
        if (canAutoSendSms) {
            smsTargets.forEach { phone ->
                runCatching {
                    SmsSender.sendText(context, phone, smsBody)
                }.onSuccess {
                    sentCount += 1
                }.onFailure {
                    failedCount += 1
                }
            }
        } else if (smsTargets.isNotEmpty()) {
            failedCount = smsTargets.size
        }

        val shouldNotify = canPostNotifications(context) && (failedCount > 0 || sentCount > 0)
        if (!shouldNotify) return

        val openSendIntent = Intent(context, SendActivity::class.java).apply {
            putExtra(SendActivity.EXTRA_SNAPSHOT, snapshot)
            putExtra(SendActivity.EXTRA_HEALTH_TEXT, snapshot.toFormattedText())
            putExtra(SendActivity.EXTRA_SELECTED_RECIPIENT_ID, recipient.id)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            recipient.id.toInt(),
            openSendIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = when {
            sentCount > 0 && failedCount == 0 ->
                "${recipient.name} 자동 문자 전송 완료"
            sentCount > 0 ->
                "${recipient.name} 예약 전송 일부 완료"
            smsTargets.isNotEmpty() && !canAutoSendSms ->
                "${recipient.name} 자동 문자 전송 실패"
            else ->
                "${recipient.name} 예약 전송 확인 필요"
        }
        val content = buildNotificationText(
            recipient = recipient,
            scheduledTime = scheduledTime,
            sentCount = sentCount,
            failedCount = failedCount,
            hasSmsTargets = smsTargets.isNotEmpty(),
            canAutoSendSms = canAutoSendSms
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        NotificationManagerCompat.from(context).notify(recipient.id.toInt(), notification)
    }

    private fun buildNotificationText(
        recipient: Recipient,
        scheduledTime: String,
        sentCount: Int,
        failedCount: Int,
        hasSmsTargets: Boolean,
        canAutoSendSms: Boolean
    ): String {
        val parts = mutableListOf<String>()
        if (sentCount > 0) {
            parts += "$scheduledTime 예약 문자 ${sentCount}건을 자동 발송했습니다."
        }
        if (hasSmsTargets && !canAutoSendSms) {
            parts += "문자 권한이 없어 자동 발송하지 못했습니다."
        } else if (failedCount > 0) {
            parts += "문자 ${failedCount}건은 자동 발송에 실패했습니다."
        }
        if (parts.isEmpty()) {
            parts += "${recipient.name} 예약 전송을 확인하세요."
        }
        return parts.joinToString(" ")
    }

    private fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "예약된 건강 리포트 전송 시간을 알려줍니다."
        }
        manager.createNotificationChannel(channel)
    }

    private fun postPermissionWarning(context: Context) {
        createNotificationChannel(context)
        if (!canPostNotifications(context)) return

        val intent = Intent(context, PermissionSetupActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            9001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("예약 전송 권한 필요")
            .setContentText("Health Connect 백그라운드 읽기 권한을 허용해야 예약 전송이 동작합니다.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "Health Connect 백그라운드 읽기 권한이 없어 예약 전송을 실행하지 못했습니다. 앱을 열고 권한을 다시 허용하세요."
                )
            )
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        NotificationManagerCompat.from(context).notify(9001, notification)
    }

    private fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }
}
