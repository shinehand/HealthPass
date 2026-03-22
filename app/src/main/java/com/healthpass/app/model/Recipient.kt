package com.healthpass.app.model

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/** 단일 전송 수단 (타입 + 연락처) */
@Parcelize
data class SendMethod(
    val type: ContactType,
    val contact: String   // 전화번호
) : Parcelable

@Parcelize
data class Recipient(
    val id: Long = System.currentTimeMillis(),
    val name: String,
    val sendMethods: List<SendMethod> = emptyList(),  // 다중 전송 수단
    val autoSendEnabled: Boolean = false,
    val autoSendTimes: List<String> = listOf("08:00")
) : Parcelable

enum class ContactType {
    SMS;

    fun label(): String = when (this) {
        SMS -> "문자(SMS)"
    }

    fun icon(): String = when (this) {
        SMS -> "💬"
    }
}
