package com.healthpass.app.model

import java.io.Serializable
import java.time.LocalDate

/**
 * 특정 날짜 기준 건강 데이터 스냅샷
 */
data class HealthSnapshot(
    val date: LocalDate = LocalDate.now(),
    val steps: Long? = null,                    // 걸음 수
    val heartRateAvg: Double? = null,           // 평균 심박수 (bpm)
    val heartRateMin: Double? = null,
    val heartRateMax: Double? = null,
    val sleepHours: Double? = null,             // 수면 시간
    val weightKg: Double? = null,               // 몸무게 (kg)
    val systolicBP: Double? = null,             // 수축기 혈압 (mmHg)
    val diastolicBP: Double? = null,            // 이완기 혈압 (mmHg)
    val bloodGlucose: Double? = null,           // 혈당 (mg/dL)
    val oxygenSaturation: Double? = null,       // 산소포화도 (%)
    val distanceKm: Double? = null,             // 이동 거리 (km)
    val activeCalories: Double? = null          // 소모 칼로리 (kcal)
) : Serializable {
    fun toFormattedText(): String = buildString {
        appendLine("=== HealthPass 건강 데이터 리포트 ===")
        appendLine("측정일: $date")
        appendLine()
        steps?.let { appendLine("걸음 수: ${"%,d".format(it)} 걸음") }
        heartRateAvg?.let {
            appendLine("심박수: 평균 ${it.toInt()} bpm " +
                    "(최저 ${heartRateMin?.toInt()} / 최고 ${heartRateMax?.toInt()})")
        }
        sleepHours?.let { appendLine("수면 시간: ${"%.1f".format(it)}시간") }
        weightKg?.let { appendLine("체중: ${"%.1f".format(it)} kg") }
        if (systolicBP != null && diastolicBP != null) {
            appendLine("혈압: ${systolicBP.toInt()}/${diastolicBP.toInt()} mmHg")
        }
        bloodGlucose?.let { appendLine("혈당: ${"%.1f".format(it)} mg/dL") }
        oxygenSaturation?.let { appendLine("산소포화도: ${"%.1f".format(it)}%") }
        distanceKm?.let { appendLine("이동 거리: ${"%.2f".format(it)} km") }
        activeCalories?.let { appendLine("소모 칼로리: ${"%.0f".format(it)} kcal") }
        appendLine()
        appendLine("* HealthPass 앱으로 전송된 데이터입니다.")
    }

    fun toSmsText(): String = buildString {
        appendLine("[HealthPass] 건강 데이터")
        appendLine("측정일: $date")
        steps?.let { appendLine("걸음 수: ${"%,d".format(it)} 걸음") }
        heartRateAvg?.let {
            append("심박수: 평균 ${it.toInt()} bpm")
            if (heartRateMin != null || heartRateMax != null) {
                append(" (최저 ${heartRateMin?.toInt() ?: "-"} / 최고 ${heartRateMax?.toInt() ?: "-"})")
            }
            appendLine()
        }
        sleepHours?.let { appendLine("수면 시간: ${"%.1f".format(it)}시간") }
        weightKg?.let { appendLine("체중: ${"%.1f".format(it)} kg") }
        if (systolicBP != null && diastolicBP != null) {
            appendLine("혈압: ${systolicBP.toInt()}/${diastolicBP.toInt()} mmHg")
        }
        bloodGlucose?.let { appendLine("혈당: ${"%.1f".format(it)} mg/dL") }
        oxygenSaturation?.let { appendLine("산소포화도: ${"%.1f".format(it)}%") }
        distanceKm?.let { appendLine("이동 거리: ${"%.2f".format(it)} km") }
        activeCalories?.let { appendLine("소모 칼로리: ${"%.0f".format(it)} kcal") }
    }

    fun toJson(): String {
        val sb = StringBuilder("{")
        sb.append("\"date\":\"$date\"")
        steps?.let { sb.append(",\"steps\":$it") }
        heartRateAvg?.let { sb.append(",\"heart_rate_avg\":$it") }
        heartRateMin?.let { sb.append(",\"heart_rate_min\":$it") }
        heartRateMax?.let { sb.append(",\"heart_rate_max\":$it") }
        sleepHours?.let { sb.append(",\"sleep_hours\":$it") }
        weightKg?.let { sb.append(",\"weight_kg\":$it") }
        systolicBP?.let { sb.append(",\"systolic_bp\":$it") }
        diastolicBP?.let { sb.append(",\"diastolic_bp\":$it") }
        bloodGlucose?.let { sb.append(",\"blood_glucose\":$it") }
        oxygenSaturation?.let { sb.append(",\"oxygen_saturation\":$it") }
        distanceKm?.let { sb.append(",\"distance_km\":$it") }
        activeCalories?.let { sb.append(",\"active_calories\":$it") }
        sb.append("}")
        return sb.toString()
    }
}
