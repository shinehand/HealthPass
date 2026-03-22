package com.healthpass.app.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.healthpass.app.model.ContactType
import com.healthpass.app.model.Recipient
import com.healthpass.app.model.SendMethod

/**
 * SharedPreferences 기반 수신자 저장소
 * 구버전(type+contact 단일, 시간 단위 예약) → 신버전(sendMethods 다중, 시:분 예약) 자동 마이그레이션
 */
class RecipientStore(context: Context) {

    private val prefs = context.getSharedPreferences("recipients", Context.MODE_PRIVATE)
    private val gson = Gson()

    fun getAll(): List<Recipient> {
        val json = prefs.getString("list", "[]") ?: "[]"
        return try {
            val array = gson.fromJson(json, JsonArray::class.java)
            array.map { parseRecipient(it.asJsonObject) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun parseRecipient(obj: JsonObject): Recipient {
        val id = obj.get("id")?.asLong ?: System.currentTimeMillis()
        val name = obj.get("name")?.asString ?: ""
        val autoSendEnabled = obj.get("autoSendEnabled")?.asBoolean ?: false

        // 전송 수단: 신버전(sendMethods 배열) 또는 구버전(type+contact) 마이그레이션
        val sendMethods: List<SendMethod> = when {
            obj.has("sendMethods") && obj.get("sendMethods").isJsonArray -> {
                obj.getAsJsonArray("sendMethods").mapNotNull { elem ->
                    val m = elem.asJsonObject
                    val t = try { ContactType.valueOf(m.get("type")?.asString ?: "") }
                            catch (e: Exception) { return@mapNotNull null }
                    SendMethod(t, m.get("contact")?.asString ?: "")
                }.filter { it.type == ContactType.SMS }
            }
            obj.has("type") -> {
                // 구버전 단일 type+contact
                val t = try { ContactType.valueOf(obj.get("type").asString) }
                        catch (e: Exception) { ContactType.SMS }
                val c = obj.get("contact")?.asString ?: ""
                listOf(SendMethod(t, c)).filter { it.type == ContactType.SMS }
            }
            else -> emptyList()
        }

        // 자동 전송 시각: 신버전(autoSendTimes) 또는 구버전(autoSendHours / autoSendHour) 마이그레이션
        val times: List<String> = when {
            obj.has("autoSendTimes") && obj.get("autoSendTimes").isJsonArray -> {
                val arr = obj.getAsJsonArray("autoSendTimes")
                arr.mapNotNull { normalizeTime(it.asString) }
            }
            obj.has("autoSendHours") && obj.get("autoSendHours").isJsonArray -> {
                val arr = obj.getAsJsonArray("autoSendHours")
                arr.mapNotNull { hourToTime(it.asInt) }
            }
            obj.has("autoSendHour") -> listOfNotNull(hourToTime(obj.get("autoSendHour").asInt))
            else -> emptyList()
        }.distinct().sortedBy { toMinutes(it) ?: Int.MAX_VALUE }

        return Recipient(
            id = id,
            name = name,
            sendMethods = sendMethods,
            autoSendEnabled = autoSendEnabled,
            autoSendTimes = times.ifEmpty { listOf(DEFAULT_TIME) }
        )
    }

    fun save(recipient: Recipient) {
        val list = getAll().toMutableList()
        val idx = list.indexOfFirst { it.id == recipient.id }
        if (idx >= 0) list[idx] = recipient else list.add(recipient)
        prefs.edit().putString("list", gson.toJson(list)).apply()
    }

    fun delete(id: Long) {
        val list = getAll().filter { it.id != id }
        prefs.edit().putString("list", gson.toJson(list)).apply()
    }

    private fun normalizeTime(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val parts = value.split(":")
        if (parts.size != 2) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return String.format("%02d:%02d", hour, minute)
    }

    private fun hourToTime(hour: Int): String? {
        if (hour !in 0..23) return null
        return String.format("%02d:00", hour)
    }

    private fun toMinutes(value: String): Int? {
        val parts = value.split(":")
        if (parts.size != 2) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].toIntOrNull() ?: return null
        return hour * 60 + minute
    }

    companion object {
        private const val DEFAULT_TIME = "08:00"
    }
}
