package dev.fitwrapped

import android.os.Build
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.reflect.KClass

private const val MONTHS_TO_SCAN = 24L

private data class Probe(val label: String, val type: KClass<out Record>)

private val PROBES = listOf(
    Probe("Steps", StepsRecord::class),
    Probe("Distance", DistanceRecord::class),
    Probe("Exercise", ExerciseSessionRecord::class),
    Probe("Calories", TotalCaloriesBurnedRecord::class),
    Probe("HeartRate", HeartRateRecord::class),
    Probe("Sleep", SleepSessionRecord::class),
)

/**
 * Builds a plain-text coverage report: which data exists in Health Connect,
 * how far back it goes, which apps wrote it, and per-month day coverage.
 * Contains no raw records, only counts and totals.
 */
suspend fun runProbe(client: HealthConnectClient, onProgress: (String) -> Unit): String {
    val sb = StringBuilder()
    val zone = ZoneId.systemDefault()
    val now = Instant.now()
    val granted = client.permissionController.getGrantedPermissions()

    sb.appendLine("FitWrapped data check")
    sb.appendLine("Generated: ${LocalDate.now()}")
    sb.appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")

    val historyFeature = client.features.getFeatureStatus(
        HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY
    ) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
    sb.appendLine("History feature available: $historyFeature")
    sb.appendLine("History permission granted: ${HISTORY_PERMISSION in granted}")
    sb.appendLine()

    // 1. Earliest / latest record per type, and who wrote it.
    sb.appendLine("== Data types ==")
    val farPast = LocalDate.of(2010, 1, 1).atStartOfDay(zone).toInstant()
    for (p in PROBES) {
        if (HealthPermission.getReadPermission(p.type) !in granted) {
            sb.appendLine("${p.label.padEnd(10)} not granted")
            continue
        }
        onProgress("Checking ${p.label}…")
        try {
            val range = TimeRangeFilter.between(farPast, now)
            val first = client.readRecords(
                ReadRecordsRequest(p.type, range, ascendingOrder = true, pageSize = 1)
            ).records.firstOrNull()
            val last = client.readRecords(
                ReadRecordsRequest(p.type, range, ascendingOrder = false, pageSize = 1)
            ).records.firstOrNull()
            if (first == null) {
                sb.appendLine("${p.label.padEnd(10)} no data")
            } else {
                sb.appendLine(
                    "${p.label.padEnd(10)} ${recordDate(first, zone)} → ${recordDate(last!!, zone)}" +
                        "  (earliest from ${first.metadata.dataOrigin.packageName})"
                )
            }
        } catch (e: Exception) {
            sb.appendLine("${p.label.padEnd(10)} error: ${e.javaClass.simpleName}: ${e.message}")
        }
    }
    sb.appendLine()

    // 2. Month-by-month coverage using daily aggregates (deduplicated by Health Connect).
    val metrics = buildSet<AggregateMetric<*>> {
        add(StepsRecord.COUNT_TOTAL)
        if (HealthPermission.getReadPermission(DistanceRecord::class) in granted) add(DistanceRecord.DISTANCE_TOTAL)
        if (HealthPermission.getReadPermission(ExerciseSessionRecord::class) in granted) add(ExerciseSessionRecord.EXERCISE_DURATION_TOTAL)
    }
    sb.appendLine("== Monthly coverage (last $MONTHS_TO_SCAN months) ==")
    sb.appendLine("month    agg_days  raw_days  steps        km      exercise_min  sources")
    val thisMonth = YearMonth.now()
    val allSources = sortedSetOf<String>()
    var totalDaysWithSteps = 0
    var totalRawDays = 0
    var totalDays = 0
    for (i in MONTHS_TO_SCAN - 1 downTo 0) {
        val ym = thisMonth.minusMonths(i)
        onProgress("Scanning $ym…")
        val start = ym.atDay(1).atStartOfDay()
        val end = if (i == 0L) LocalDate.now().plusDays(1).atStartOfDay() else ym.plusMonths(1).atDay(1).atStartOfDay()
        try {
            val days = client.aggregateGroupByPeriod(
                AggregateGroupByPeriodRequest(
                    metrics = metrics,
                    timeRangeFilter = TimeRangeFilter.between(start, end),
                    timeRangeSlicer = Period.ofDays(1),
                )
            )
            val rawDays = runCatching {
                val set = HashSet<LocalDate>()
                var token: String? = null
                do {
                    val resp = client.readRecords(
                        ReadRecordsRequest(StepsRecord::class, TimeRangeFilter.between(start, end), pageSize = 5000, pageToken = token)
                    )
                    resp.records.forEach { if (it.count > 0) set += it.startTime.atZone(zone).toLocalDate() }
                    token = resp.pageToken
                } while (!token.isNullOrEmpty())
                set.size
            }.getOrDefault(-1)
            var daysWithSteps = 0
            var steps = 0L
            var meters = 0.0
            var exercise = Duration.ZERO
            val sources = sortedSetOf<String>()
            for (d in days) {
                val s = d.result[StepsRecord.COUNT_TOTAL] ?: 0L
                if (s > 0) daysWithSteps++
                steps += s
                d.result[DistanceRecord.DISTANCE_TOTAL]?.let { meters += it.inMeters }
                d.result[ExerciseSessionRecord.EXERCISE_DURATION_TOTAL]?.let { exercise += it }
                d.result.dataOrigins.forEach { sources += shortPkg(it.packageName) }
            }
            val dayCount = Duration.between(start, end).toDays().toInt()
            totalDaysWithSteps += daysWithSteps
            if (rawDays > 0) totalRawDays += rawDays
            totalDays += dayCount
            allSources += sources
            sb.appendLine(
                "%-8s %3d/%-3d   %3d       %-12d %-7.1f %-13d %s".format(
                    ym.format(DateTimeFormatter.ofPattern("yyyy-MM")),
                    daysWithSteps, dayCount, rawDays, steps, meters / 1000, exercise.toMinutes(),
                    sources.joinToString(",")
                )
            )
        } catch (e: Exception) {
            sb.appendLine("$ym error: ${e.javaClass.simpleName}: ${e.message}")
        }
    }
    sb.appendLine()
    sb.appendLine("== Summary ==")
    sb.appendLine("Days with steps: $totalRawDays raw, $totalDaysWithSteps via aggregate, of $totalDays")
    sb.appendLine("All sources: ${allSources.joinToString(", ").ifEmpty { "none" }}")
    return sb.toString()
}

private fun recordDate(r: Record, zone: ZoneId): LocalDate {
    val instant = when (r) {
        is StepsRecord -> r.startTime
        is DistanceRecord -> r.startTime
        is ExerciseSessionRecord -> r.startTime
        is TotalCaloriesBurnedRecord -> r.startTime
        is HeartRateRecord -> r.startTime
        is SleepSessionRecord -> r.startTime
        else -> r.metadata.lastModifiedTime
    }
    return instant.atZone(zone).toLocalDate()
}

/** Friendly names for common writer apps; anything else keeps its package name. */
private fun shortPkg(pkg: String): String = when (pkg) {
    "com.google.android.apps.fitness" -> "GoogleFit"
    "com.google.android.apps.healthdata" -> "HealthConnect"
    "com.sec.android.app.shealth" -> "SamsungHealth"
    "com.fitbit.FitbitMobile" -> "Fitbit"
    "com.google.android.apps.fitbit" -> "Fitbit"
    "com.xiaomi.wearable", "com.mi.health" -> "MiFitness"
    "com.huami.watch.hmwatchmanager" -> "Zepp"
    "com.garmin.android.apps.connectmobile" -> "Garmin"
    "com.strava" -> "Strava"
    "com.ouraring.oura" -> "Oura"
    "com.whoop.android" -> "Whoop"
    "com.google.android.wearable.healthservices" -> "PixelWatch"
    else -> pkg
}
