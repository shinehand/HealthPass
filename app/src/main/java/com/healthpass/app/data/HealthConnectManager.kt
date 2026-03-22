package com.healthpass.app.data

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.permission.HealthPermission.Companion.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
import androidx.health.connect.client.records.*
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.healthpass.app.model.HealthSnapshot
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class HealthConnectManager(private val context: Context) {

    private val client: HealthConnectClient by lazy {
        HealthConnectClient.getOrCreate(context)
    }

    /** Health Connect 설치 여부 확인 */
    fun isAvailable(): Boolean {
        return HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE
    }

    /** 기본(포그라운드) 조회 권한 목록 */
    private val foregroundPermissions = setOf(
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(HeartRateRecord::class),
        HealthPermission.getReadPermission(SleepSessionRecord::class),
        HealthPermission.getReadPermission(WeightRecord::class),
        HealthPermission.getReadPermission(BloodPressureRecord::class),
        HealthPermission.getReadPermission(BloodGlucoseRecord::class),
        HealthPermission.getReadPermission(OxygenSaturationRecord::class),
        HealthPermission.getReadPermission(DistanceRecord::class),
        HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class),
    )

    fun getPermissions(): Set<String> = foregroundPermissions

    fun getAutoSendPermissions(): Set<String> {
        return foregroundPermissions + backgroundReadPermissions()
    }

    fun supportsBackgroundRead(): Boolean {
        return client.features.getFeatureStatus(
            HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND
        ) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
    }

    private fun backgroundReadPermissions(): Set<String> {
        return if (supportsBackgroundRead()) {
            setOf(PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND)
        } else {
            emptySet()
        }
    }

    suspend fun hasForegroundPermissions(): Boolean {
        val granted = client.permissionController.getGrantedPermissions()
        return granted.containsAll(foregroundPermissions)
    }

    suspend fun hasAutoSendPermissions(): Boolean {
        val granted = client.permissionController.getGrantedPermissions()
        return granted.containsAll(getAutoSendPermissions())
    }

    suspend fun hasBackgroundReadPermission(): Boolean {
        if (!supportsBackgroundRead()) return true
        val granted = client.permissionController.getGrantedPermissions()
        return granted.contains(PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND)
    }

    /**
     * 특정 날짜의 건강 스냅샷 조회
     * @param date 조회할 날짜 (기본값: 오늘)
     */
    suspend fun readDailySnapshot(date: LocalDate = LocalDate.now()): HealthSnapshot {
        val zone = ZoneId.systemDefault()
        val start = date.atStartOfDay(zone).toInstant()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant()
        val timeRange = TimeRangeFilter.between(start, end)

        return HealthSnapshot(
            date = date,
            steps = readSteps(timeRange),
            heartRateAvg = readHeartRateAvg(timeRange),
            heartRateMin = readHeartRateMin(timeRange),
            heartRateMax = readHeartRateMax(timeRange),
            sleepHours = readSleepHours(date),
            weightKg = readLatestWeight(timeRange),
            systolicBP = readLatestSystolic(timeRange),
            diastolicBP = readLatestDiastolic(timeRange),
            bloodGlucose = readLatestGlucose(timeRange),
            oxygenSaturation = readLatestSpO2(timeRange),
            distanceKm = readDistance(timeRange),
            activeCalories = readActiveCalories(timeRange),
        )
    }

    private suspend fun readSteps(range: TimeRangeFilter): Long? {
        val result = client.readRecords(ReadRecordsRequest(StepsRecord::class, range))
        return result.records.sumOf { it.count }.takeIf { it > 0 }
    }

    private suspend fun readHeartRateAvg(range: TimeRangeFilter): Double? {
        val records = client.readRecords(ReadRecordsRequest(HeartRateRecord::class, range)).records
        val samples = records.flatMap { it.samples }
        return if (samples.isEmpty()) null
        else samples.map { it.beatsPerMinute.toDouble() }.average()
    }

    private suspend fun readHeartRateMin(range: TimeRangeFilter): Double? {
        val records = client.readRecords(ReadRecordsRequest(HeartRateRecord::class, range)).records
        return records.flatMap { it.samples }.minOfOrNull { it.beatsPerMinute.toDouble() }
    }

    private suspend fun readHeartRateMax(range: TimeRangeFilter): Double? {
        val records = client.readRecords(ReadRecordsRequest(HeartRateRecord::class, range)).records
        return records.flatMap { it.samples }.maxOfOrNull { it.beatsPerMinute.toDouble() }
    }

    private suspend fun readSleepHours(date: LocalDate): Double? {
        val zone = ZoneId.systemDefault()
        // 수면은 전날 저녁 ~ 당일 오전까지 포함
        val start = date.minusDays(1).atTime(18, 0).atZone(zone).toInstant()
        val end = date.atTime(12, 0).atZone(zone).toInstant()
        val range = TimeRangeFilter.between(start, end)
        val records = client.readRecords(ReadRecordsRequest(SleepSessionRecord::class, range)).records
        if (records.isEmpty()) return null
        val totalMs = records.sumOf {
            it.endTime.toEpochMilli() - it.startTime.toEpochMilli()
        }
        return totalMs / 3_600_000.0
    }

    private suspend fun readLatestWeight(range: TimeRangeFilter): Double? {
        val records = client.readRecords(ReadRecordsRequest(WeightRecord::class, range)).records
        return records.lastOrNull()?.weight?.inKilograms
    }

    private suspend fun readLatestSystolic(range: TimeRangeFilter): Double? {
        val records = client.readRecords(ReadRecordsRequest(BloodPressureRecord::class, range)).records
        return records.lastOrNull()?.systolic?.inMillimetersOfMercury
    }

    private suspend fun readLatestDiastolic(range: TimeRangeFilter): Double? {
        val records = client.readRecords(ReadRecordsRequest(BloodPressureRecord::class, range)).records
        return records.lastOrNull()?.diastolic?.inMillimetersOfMercury
    }

    private suspend fun readLatestGlucose(range: TimeRangeFilter): Double? {
        val records = client.readRecords(ReadRecordsRequest(BloodGlucoseRecord::class, range)).records
        // mmol/L → mg/dL 변환
        return records.lastOrNull()?.level?.inMillimolesPerLiter?.let { it * 18.0182 }
    }

    private suspend fun readLatestSpO2(range: TimeRangeFilter): Double? {
        val records = client.readRecords(ReadRecordsRequest(OxygenSaturationRecord::class, range)).records
        return records.lastOrNull()?.percentage?.value
    }

    private suspend fun readDistance(range: TimeRangeFilter): Double? {
        val records = client.readRecords(ReadRecordsRequest(DistanceRecord::class, range)).records
        return records.sumOf { it.distance.inKilometers }.takeIf { it > 0 }
    }

    private suspend fun readActiveCalories(range: TimeRangeFilter): Double? {
        val records = client.readRecords(ReadRecordsRequest(ActiveCaloriesBurnedRecord::class, range)).records
        return records.sumOf { it.energy.inKilocalories }.takeIf { it > 0 }
    }
}
