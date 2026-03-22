package com.healthpass.app.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat

object SmsSender {

    fun canSend(context: Context): Boolean {
        return hasSmsPermission(context) && hasMessagingFeature(context)
    }

    fun hasSmsPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasMessagingFeature(context: Context): Boolean {
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_MESSAGING)
    }

    fun sendText(context: Context, phone: String, message: String) {
        require(phone.isNotBlank()) { "전화번호가 비어 있습니다." }
        require(message.isNotBlank()) { "문자 내용이 비어 있습니다." }

        val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java) ?: defaultSmsManager()
        } else {
            defaultSmsManager()
        }

        val parts = smsManager.divideMessage(message)
        if (parts.size <= 1) {
            smsManager.sendTextMessage(phone, null, message, null, null)
        } else {
            smsManager.sendMultipartTextMessage(phone, null, parts, null, null)
        }
    }

    private fun defaultSmsManager(): SmsManager {
        @Suppress("DEPRECATION")
        return SmsManager.getDefault()
    }
}
