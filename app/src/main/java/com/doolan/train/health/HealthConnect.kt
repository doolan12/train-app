package com.doolan.train.health

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.doolan.train.data.TrainingStore
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/** What Forge reads from Health Connect. Read-only: Forge never writes to it. */
object HealthConnect {
    private const val PROVIDER = "com.google.android.apps.healthdata"

    enum class Status { READY, NEEDS_UPDATE, NOT_AVAILABLE }

    val PERMISSIONS: Set<String> = setOf(
        HealthPermission.getReadPermission(ExerciseSessionRecord::class),
        HealthPermission.getReadPermission(DistanceRecord::class),
        HealthPermission.getReadPermission(ElevationGainedRecord::class),
        HealthPermission.getReadPermission(HeartRateRecord::class),
        HealthPermission.getReadPermission(RestingHeartRateRecord::class),
        HealthPermission.getReadPermission(SleepSessionRecord::class),
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(WeightRecord::class),
        HealthPermission.getReadPermission(BodyFatRecord::class),
    )

    fun status(context: Context): Status = when (HealthConnectClient.getSdkStatus(context, PROVIDER)) {
        HealthConnectClient.SDK_AVAILABLE -> Status.READY
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> Status.NEEDS_UPDATE
        else -> Status.NOT_AVAILABLE
    }

    fun permissionContract() = PermissionController.createRequestPermissionResultContract()

    suspend fun granted(context: Context): Set<String> =
        HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions()

    /** Opens the Play Store page for Health Connect (older Android) or Garmin Connect. */
    fun playStore(packageName: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName&url=healthconnect%3A%2F%2Fonboarding"))
            .setPackage("com.android.vending")

    fun healthConnectPackage() = PROVIDER

    private val zone: ZoneId get() = ZoneId.systemDefault()
    private fun Instant.day(): LocalDate = atZone(zone).toLocalDate()

    /** Runs from the last [days] days, with distance, climb and heart rate. */
    suspend fun runs(context: Context, days: Long = 30): List<WatchRun> {
        val client = HealthConnectClient.getOrCreate(context)
        val end = Instant.now()
        val start = end.minus(Duration.ofDays(days))
        val sessions = client.readRecords(
            ReadRecordsRequest(ExerciseSessionRecord::class, TimeRangeFilter.between(start, end)),
        ).records.filter {
            it.exerciseType == ExerciseSessionRecord.EXERCISE_TYPE_RUNNING ||
                it.exerciseType == ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL
        }
        return sessions.map { s ->
            val origin = s.metadata.dataOrigin
            val agg = runCatching {
                client.aggregate(
                    AggregateRequest(
                        metrics = setOf(
                            DistanceRecord.DISTANCE_TOTAL,
                            ElevationGainedRecord.ELEVATION_GAINED_TOTAL,
                            HeartRateRecord.BPM_AVG,
                            HeartRateRecord.BPM_MAX,
                        ),
                        timeRangeFilter = TimeRangeFilter.between(s.startTime, s.endTime),
                        dataOriginFilter = setOf(origin),
                    ),
                )
            }.getOrNull()
            WatchRun(
                id = s.metadata.id,
                date = s.startTime.day(),
                durationSec = Duration.between(s.startTime, s.endTime).seconds.toInt(),
                km = agg?.get(DistanceRecord.DISTANCE_TOTAL)?.inKilometers ?: 0.0,
                climbM = agg?.get(ElevationGainedRecord.ELEVATION_GAINED_TOTAL)?.inMeters?.roundToInt(),
                avgHr = agg?.get(HeartRateRecord.BPM_AVG)?.toInt(),
                maxHr = agg?.get(HeartRateRecord.BPM_MAX)?.toInt(),
                source = WatchImport.sourceName(origin.packageName),
            )
        }
    }

    /** Last night's sleep, resting heart rate against your normal, and steps. */
    suspend fun today(context: Context): WatchDay {
        val client = HealthConnectClient.getOrCreate(context)
        val now = Instant.now()
        val midnight = LocalDate.now().atStartOfDay(zone).toInstant()

        val sleep = runCatching {
            client.readRecords(
                ReadRecordsRequest(SleepSessionRecord::class, TimeRangeFilter.between(now.minus(Duration.ofHours(30)), now)),
            ).records.maxByOrNull { it.endTime }
        }.getOrNull()
        val sleepMin = sleep?.let { s ->
            val awake = s.stages.filter { it.stage == SleepSessionRecord.STAGE_TYPE_AWAKE }
                .sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }
            (Duration.between(s.startTime, s.endTime).toMinutes() - awake).toInt()
        }?.takeIf { it > 0 }

        val resting = runCatching {
            client.readRecords(
                ReadRecordsRequest(RestingHeartRateRecord::class, TimeRangeFilter.between(now.minus(Duration.ofDays(30)), now)),
            ).records
        }.getOrDefault(emptyList())
        var restingToday = resting.filter { it.time.isAfter(now.minus(Duration.ofHours(30))) }.maxByOrNull { it.time }
            ?.beatsPerMinute?.toInt()
        var baseline = resting.takeIf { it.size >= 5 }?.map { it.beatsPerMinute }?.average()?.roundToInt()
        // No resting heart rate shared? Use the lowest heart rate during last night's sleep instead.
        if (restingToday == null && sleep != null) {
            restingToday = runCatching {
                client.aggregate(
                    AggregateRequest(setOf(HeartRateRecord.BPM_MIN), TimeRangeFilter.between(sleep.startTime, sleep.endTime)),
                )[HeartRateRecord.BPM_MIN]?.toInt()
            }.getOrNull()
            if (baseline == null) {
                baseline = runCatching {
                    client.aggregate(
                        AggregateRequest(setOf(HeartRateRecord.BPM_MIN), TimeRangeFilter.between(now.minus(Duration.ofDays(30)), now)),
                    )[HeartRateRecord.BPM_MIN]?.toInt()?.plus(3)
                }.getOrNull()
            }
        }

        val stepsToday = runCatching {
            client.aggregate(AggregateRequest(setOf(StepsRecord.COUNT_TOTAL), TimeRangeFilter.between(midnight, now)))[
                StepsRecord.COUNT_TOTAL,
            ]
        }.getOrNull()
        val steps7 = runCatching {
            client.aggregate(
                AggregateRequest(
                    setOf(StepsRecord.COUNT_TOTAL),
                    TimeRangeFilter.between(midnight.minus(Duration.ofDays(7)), midnight),
                ),
            )[StepsRecord.COUNT_TOTAL]?.div(7)
        }.getOrNull()

        return WatchDay(sleepMin, restingToday, baseline, stepsToday, steps7)
    }

    /** Latest weigh-in per day over the last 60 days. */
    suspend fun weights(context: Context): Map<LocalDate, Double> {
        val now = Instant.now()
        return HealthConnectClient.getOrCreate(context).readRecords(
            ReadRecordsRequest(WeightRecord::class, TimeRangeFilter.between(now.minus(Duration.ofDays(60)), now)),
        ).records.groupBy { it.time.day() }.mapValues { (_, v) -> v.maxBy { it.time }.weight.inKilograms }
    }

    suspend fun bodyFat(context: Context): Map<LocalDate, Double> {
        val now = Instant.now()
        return HealthConnectClient.getOrCreate(context).readRecords(
            ReadRecordsRequest(BodyFatRecord::class, TimeRangeFilter.between(now.minus(Duration.ofDays(60)), now)),
        ).records.groupBy { it.time.day() }.mapValues { (_, v) -> v.maxBy { it.time }.percentage.value }
    }

    data class SyncResult(val runs: Int, val weights: Int, val bodyFat: Int)

    /** Brings new runs, weigh-ins and body fat into Forge. Each part is skipped if its permission is off. */
    suspend fun sync(context: Context): SyncResult {
        val store = TrainingStore(context)
        val granted = granted(context)
        fun has(c: kotlin.reflect.KClass<out androidx.health.connect.client.records.Record>) =
            HealthPermission.getReadPermission(c) in granted

        var runCount = 0
        if (has(ExerciseSessionRecord::class)) {
            val existing = store.loadRuns()
            val added = WatchImport.newRunLogs(runs(context), existing, store.loadRunProgram())
            if (added.isNotEmpty()) store.saveRuns(existing + added)
            runCount = added.size
        }
        var weightCount = 0
        if (has(WeightRecord::class)) {
            val old = store.loadWeights()
            val merged = WatchImport.mergeWeights(old, weights(context))
            weightCount = merged.size - old.size
            if (weightCount > 0) store.saveWeights(merged)
        }
        var fatCount = 0
        if (has(BodyFatRecord::class)) {
            val old = store.loadMeasurements()
            val merged = WatchImport.mergeBodyFat(old, bodyFat(context))
            fatCount = merged.count { it.bodyFatPct != null } - old.count { it.bodyFatPct != null }
            if (fatCount > 0) store.saveMeasurements(merged)
        }
        return SyncResult(runCount, weightCount, fatCount)
    }
}
