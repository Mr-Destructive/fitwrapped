package dev.fitwrapped

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseRouteResult
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.request.AggregateGroupByDurationRequest
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import kotlin.reflect.KClass

/** Platform permission (Android 15+) that lets us read routes written by other apps. */
const val READ_ROUTES_PERMISSION = "android.permission.health.READ_EXERCISE_ROUTES"
const val HISTORY_PERMISSION = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY

val STEPS_PERMISSION = HealthPermission.getReadPermission(StepsRecord::class)
val DISTANCE_PERMISSION = HealthPermission.getReadPermission(DistanceRecord::class)
val EXERCISE_PERMISSION = HealthPermission.getReadPermission(ExerciseSessionRecord::class)
val CALORIES_PERMISSION = HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class)

/** Everything the app asks for. Only steps is required; the rest unlock extra cards. */
val ALL_PERMISSIONS: Set<String> = setOf(
    STEPS_PERMISSION,
    DISTANCE_PERMISSION,
    EXERCISE_PERMISSION,
    CALORIES_PERMISSION,
    HISTORY_PERMISSION,
    READ_ROUTES_PERMISSION,
)

data class DateRange(val label: String, val start: LocalDate, val endExclusive: LocalDate) {
    val days: Int get() = Duration.between(start.atStartOfDay(), endExclusive.atStartOfDay()).toDays().toInt()
}

data class DayStat(val date: LocalDate, val steps: Long, val distanceM: Double, val kcal: Double, val hasData: Boolean)

data class GeoPoint(val lat: Double, val lon: Double)

data class Session(
    val start: Instant,
    val end: Instant,
    val type: Int,
    val title: String?,
    val steps: Long,
    val distanceM: Double,
    val route: List<GeoPoint>,
) {
    val minutes: Double get() = Duration.between(start, end).seconds / 60.0
    val isWalkLike: Boolean
        get() = type in WALK_TYPES
}

val WALK_TYPES = setOf(
    ExerciseSessionRecord.EXERCISE_TYPE_WALKING,
    ExerciseSessionRecord.EXERCISE_TYPE_HIKING,
    ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
    ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL,
)

enum class RouteAccess { GRANTED, NOT_GRANTED }

data class YearData(
    val range: DateRange,
    val zone: ZoneId,
    val days: List<DayStat>,
    /** Steps summed by local hour of day (0–23) over the range. */
    val stepsByHour: LongArray,
    /** Steps by [weekday 0=Mon..6=Sun][hour]. */
    val stepsByWeekdayHour: Array<LongArray>,
    val hasCalories: Boolean,
    val sessions: List<Session>,
    /** Estimated minutes on your feet per day, from raw step records. Empty if unavailable. */
    val movingMinutesByDay: Map<LocalDate, Double>,
    val routeAccess: RouteAccess,
    val sessionsNeedingRouteConsent: Int,
    val sources: Set<String>,
    /** True when only ~30 days before first access are readable. */
    val historyLimited: Boolean = false,
)

/** Loads one range of data from Health Connect. All processing stays on the device. */
class HealthRepository(private val client: HealthConnectClient) {

    suspend fun grantedPermissions(): Set<String> = client.permissionController.getGrantedPermissions()

    suspend fun load(range: DateRange, onProgress: (String) -> Unit): YearData {
        val zone = ZoneId.systemDefault()
        val granted = grantedPermissions()
        val hasDistance = DISTANCE_PERMISSION in granted
        val hasExercise = EXERCISE_PERMISSION in granted
        val hasCalories = CALORIES_PERMISSION in granted

        // 1. Daily totals, one request per month (Health Connect dedupes across apps).
        val dailyMetrics = buildSet<AggregateMetric<*>> {
            add(StepsRecord.COUNT_TOTAL)
            if (hasDistance) add(DistanceRecord.DISTANCE_TOTAL)
            if (hasCalories) add(TotalCaloriesBurnedRecord.ENERGY_TOTAL)
        }
        val byDate = HashMap<LocalDate, DayStat>()
        val sources = sortedSetOf<String>()
        for ((from, to) in monthChunks(range)) {
            onProgress("Reading ${from.month.name.lowercase().replaceFirstChar { it.uppercase() }} ${from.year}…")
            val groups = client.aggregateGroupByPeriod(
                AggregateGroupByPeriodRequest(
                    metrics = dailyMetrics,
                    timeRangeFilter = TimeRangeFilter.between(from.atStartOfDay(), to.atStartOfDay()),
                    timeRangeSlicer = Period.ofDays(1),
                )
            )
            for (g in groups) {
                val steps = g.result[StepsRecord.COUNT_TOTAL] ?: 0L
                val dist = g.result[DistanceRecord.DISTANCE_TOTAL]?.inMeters ?: 0.0
                val kcal = g.result[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories ?: 0.0
                g.result.dataOrigins.forEach { sources += appName(it.packageName) }
                val date = g.startTime.toLocalDate()
                byDate[date] = DayStat(date, steps, dist, kcal, hasData = steps > 0)
            }
        }
        val days = generateSequence(range.start) { it.plusDays(1) }
            .takeWhile { it < range.endExclusive }
            .map { byDate[it] ?: DayStat(it, 0, 0.0, 0.0, false) }
            .toList()

        // 2. Steps by hour of day.
        onProgress("Finding your daily rhythm…")
        val stepsByHour = LongArray(24)
        val byWeekdayHour = Array(7) { LongArray(24) }
        for ((from, to) in monthChunks(range)) {
            val groups = client.aggregateGroupByDuration(
                AggregateGroupByDurationRequest(
                    metrics = setOf(StepsRecord.COUNT_TOTAL),
                    timeRangeFilter = TimeRangeFilter.between(
                        from.atStartOfDay(zone).toInstant(), to.atStartOfDay(zone).toInstant()
                    ),
                    timeRangeSlicer = Duration.ofHours(1),
                )
            )
            for (g in groups) {
                val steps = g.result[StepsRecord.COUNT_TOTAL] ?: continue
                val t = g.startTime.atZone(zone)
                stepsByHour[t.hour] += steps
                byWeekdayHour[t.dayOfWeek.value - 1][t.hour] += steps
            }
        }

        val rangeFilter = TimeRangeFilter.between(
            range.start.atStartOfDay(zone).toInstant(),
            range.endExclusive.atStartOfDay(zone).toInstant(),
        )

        // 3. Raw step + distance records from the main source: on-your-feet time and per-walk totals.
        onProgress("Counting time on your feet…")
        val rawSteps = runCatching { readAll(StepsRecord::class, rangeFilter) }.getOrDefault(emptyList())
        val mainStepSource = rawSteps.groupBy { it.metadata.dataOrigin.packageName }
            .maxByOrNull { (_, recs) -> recs.sumOf { it.count } }?.key
        val steps = rawSteps.filter { it.metadata.dataOrigin.packageName == mainStepSource }
        val rawDistance = if (hasDistance) {
            onProgress("Measuring distances…")
            runCatching { readAll(DistanceRecord::class, rangeFilter) }.getOrDefault(emptyList())
        } else emptyList()
        val mainDistSource = rawDistance.groupBy { it.metadata.dataOrigin.packageName }
            .maxByOrNull { (_, recs) -> recs.sumOf { it.distance.inMeters } }?.key
        val distances = rawDistance.filter { it.metadata.dataOrigin.packageName == mainDistSource }

        val moving = HashMap<LocalDate, Double>()
        for (r in steps) {
            if (r.count <= 0) continue
            val minutes = Duration.between(r.startTime, r.endTime).seconds / 60.0
            // Long records (e.g. 15-min buckets) overstate time; assume ~100 steps/min walking.
            val est = if (minutes <= 2.0) minutes else minOf(minutes, r.count / 100.0)
            val d = r.startTime.atZone(zone).toLocalDate()
            moving[d] = (moving[d] ?: 0.0) + est
        }

        // 4. Exercise sessions (walks, runs, hikes…) with routes when allowed.
        val sessions = mutableListOf<Session>()
        var consentNeeded = 0
        if (hasExercise) {
            onProgress("Collecting your walks…")
            val records = runCatching { readAll(ExerciseSessionRecord::class, rangeFilter) }.getOrDefault(emptyList())
            for (s in records) {
                val route = when (val r = s.exerciseRouteResult) {
                    is ExerciseRouteResult.Data -> downsample(r.exerciseRoute.route.map { GeoPoint(it.latitude, it.longitude) })
                    is ExerciseRouteResult.ConsentRequired -> { consentNeeded++; emptyList() }
                    else -> emptyList()
                }
                sessions += Session(
                    start = s.startTime,
                    end = s.endTime,
                    type = s.exerciseType,
                    title = s.title,
                    steps = overlapSum(steps, s.startTime, s.endTime) { it.count.toDouble() }.toLong(),
                    distanceM = overlapSum(distances, s.startTime, s.endTime) { it.distance.inMeters },
                    route = route,
                )
            }
        }

        return YearData(
            range = range,
            zone = zone,
            days = days,
            stepsByHour = stepsByHour,
            stepsByWeekdayHour = byWeekdayHour,
            hasCalories = hasCalories,
            sessions = sessions.sortedBy { it.start },
            movingMinutesByDay = moving,
            routeAccess = if (READ_ROUTES_PERMISSION in granted) RouteAccess.GRANTED else RouteAccess.NOT_GRANTED,
            sessionsNeedingRouteConsent = consentNeeded,
            sources = sources,
            historyLimited = HISTORY_PERMISSION !in granted,
        )
    }

    private suspend fun <T : Record> readAll(type: KClass<T>, filter: TimeRangeFilter): List<T> {
        val out = mutableListOf<T>()
        var token: String? = null
        do {
            val resp = client.readRecords(
                ReadRecordsRequest(type, filter, ascendingOrder = true, pageSize = 5000, pageToken = token)
            )
            out += resp.records
            token = resp.pageToken
        } while (!token.isNullOrEmpty())
        return out
    }
}

private fun monthChunks(range: DateRange): List<Pair<LocalDate, LocalDate>> {
    val out = mutableListOf<Pair<LocalDate, LocalDate>>()
    var from = range.start
    while (from < range.endExclusive) {
        val next = minOf(from.withDayOfMonth(1).plusMonths(1), range.endExclusive)
        out += from to next
        from = next
    }
    return out
}

/** Sum a value over interval records, prorated by how much each overlaps [start, end). */
private inline fun <T : Record> overlapSum(
    records: List<T>, start: Instant, end: Instant, value: (T) -> Double,
): Double {
    var sum = 0.0
    for (r in records) {
        val (rs, re) = interval(r) ?: continue
        if (re <= start || rs >= end) continue
        val total = Duration.between(rs, re).toMillis().coerceAtLeast(1)
        val overlap = Duration.between(maxOf(rs, start), minOf(re, end)).toMillis()
        sum += value(r) * overlap / total
    }
    return sum
}

private fun interval(r: Record): Pair<Instant, Instant>? = when (r) {
    is StepsRecord -> r.startTime to r.endTime
    is DistanceRecord -> r.startTime to r.endTime
    else -> null
}

/** Keep routes light: at most ~300 points per walk. */
private fun downsample(points: List<GeoPoint>): List<GeoPoint> {
    if (points.size <= 300) return points
    val step = points.size / 300.0
    return List(300) { points[(it * step).toInt()] }
}

fun appName(pkg: String): String = when (pkg) {
    "com.google.android.apps.fitness" -> "Google Fit"
    "com.google.android.apps.healthdata", "android" -> "Health Connect"
    "com.sec.android.app.shealth" -> "Samsung Health"
    "com.fitbit.FitbitMobile", "com.google.android.apps.fitbit" -> "Fitbit"
    "com.xiaomi.wearable", "com.mi.health" -> "Mi Fitness"
    "com.huami.watch.hmwatchmanager" -> "Zepp"
    "com.garmin.android.apps.connectmobile" -> "Garmin"
    "com.strava" -> "Strava"
    "com.ouraring.oura" -> "Oura"
    "com.google.android.wearable.healthservices" -> "Pixel Watch"
    else -> pkg
}
