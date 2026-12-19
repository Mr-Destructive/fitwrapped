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

    suspend fun load(range: DateRange, takeout: TakeoutData?, onProgress: (String) -> Unit): YearData {
        val zone = ZoneId.systemDefault()
        val granted = grantedPermissions()
        val hasDistance = DISTANCE_PERMISSION in granted
        val hasExercise = EXERCISE_PERMISSION in granted
        val hasCalories = CALORIES_PERMISSION in granted

        val rangeFilter = TimeRangeFilter.between(
            range.start.atStartOfDay(zone).toInstant(),
            range.endExclusive.atStartOfDay(zone).toInstant(),
        )
        val sources = sortedSetOf<String>()

        // 1. Raw records. These are the source of truth: Health Connect's aggregate API can
        //    silently leave out data (e.g. apps missing from its priority list), so we never rely on it alone.
        //    When several apps recorded the same day (phone + watch), use the app with the most steps that day.
        onProgress("Reading your steps…")
        val rawSteps = runCatching { readAll(StepsRecord::class, rangeFilter) }.getOrDefault(emptyList())
        val stepsByDayOrigin = HashMap<LocalDate, HashMap<String, Long>>()
        for (r in rawSteps) {
            val d = r.startTime.atZone(zone).toLocalDate()
            val m = stepsByDayOrigin.getOrPut(d) { HashMap() }
            m[r.metadata.dataOrigin.packageName] = (m[r.metadata.dataOrigin.packageName] ?: 0L) + r.count
        }
        val dayOrigin = stepsByDayOrigin.mapValues { (_, m) -> m.maxBy { it.value }.key }
        dayOrigin.values.toSet().forEach { sources += appName(it) }
        val steps = rawSteps.filter { it.metadata.dataOrigin.packageName == dayOrigin[it.startTime.atZone(zone).toLocalDate()] }

        val rawDistance = if (hasDistance) {
            onProgress("Measuring distances…")
            runCatching { readAll(DistanceRecord::class, rangeFilter) }.getOrDefault(emptyList())
        } else emptyList()
        val distByDayOrigin = HashMap<LocalDate, HashMap<String, Double>>()
        for (r in rawDistance) {
            val d = r.startTime.atZone(zone).toLocalDate()
            val m = distByDayOrigin.getOrPut(d) { HashMap() }
            m[r.metadata.dataOrigin.packageName] = (m[r.metadata.dataOrigin.packageName] ?: 0.0) + r.distance.inMeters
        }
        val distOrigin = distByDayOrigin.mapValues { (_, m) -> m.maxBy { it.value }.key }
        val distances = rawDistance.filter { it.metadata.dataOrigin.packageName == distOrigin[it.startTime.atZone(zone).toLocalDate()] }

        // 2. Aggregates as a second opinion (and for calories). Per day we keep whichever is larger.
        val dailyMetrics = buildSet<AggregateMetric<*>> {
            add(StepsRecord.COUNT_TOTAL)
            if (hasDistance) add(DistanceRecord.DISTANCE_TOTAL)
            if (hasCalories) add(TotalCaloriesBurnedRecord.ENERGY_TOTAL)
        }
        val agg = HashMap<LocalDate, Triple<Long, Double, Double>>()
        for ((from, to) in monthChunks(range)) {
            onProgress("Reading ${from.month.name.lowercase().replaceFirstChar { it.uppercase() }} ${from.year}…")
            val groups = runCatching {
                client.aggregateGroupByPeriod(
                    AggregateGroupByPeriodRequest(
                        metrics = dailyMetrics,
                        timeRangeFilter = TimeRangeFilter.between(from.atStartOfDay(), to.atStartOfDay()),
                        timeRangeSlicer = Period.ofDays(1),
                    )
                )
            }.getOrDefault(emptyList())
            for (g in groups) {
                g.result.dataOrigins.forEach { sources += appName(it.packageName) }
                agg[g.startTime.toLocalDate()] = Triple(
                    g.result[StepsRecord.COUNT_TOTAL] ?: 0L,
                    g.result[DistanceRecord.DISTANCE_TOTAL]?.inMeters ?: 0.0,
                    g.result[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories ?: 0.0,
                )
            }
        }
        val days = generateSequence(range.start) { it.plusDays(1) }
            .takeWhile { it < range.endExclusive }
            .map { d ->
                val a = agg[d]
                val rawS = stepsByDayOrigin[d]?.get(dayOrigin[d]) ?: 0L
                val rawD = distByDayOrigin[d]?.get(distOrigin[d]) ?: 0.0
                val st = maxOf(rawS, a?.first ?: 0L)
                DayStat(d, st, maxOf(rawD, a?.second ?: 0.0), a?.third ?: 0.0, hasData = st > 0)
            }
            .toList()

        // 3. Steps by hour of day, from the same per-day records.
        onProgress("Finding your daily rhythm…")
        val hcHourByDay = HashMap<LocalDate, LongArray>()
        for (r in steps) {
            val t = r.startTime.atZone(zone)
            hcHourByDay.getOrPut(t.toLocalDate()) { LongArray(24) }[t.hour] += r.count
        }

        onProgress("Counting time on your feet…")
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

        // 5. Google Fit history imported from Takeout. Per day, keep whichever source saw more steps,
        //    so the overlap with Health Connect is never double-counted.
        val fromTakeout = HashSet<LocalDate>()
        val mergedDays = days.map { hc ->
            val t = takeout?.days?.get(hc.date)
            if (t != null && t.steps > hc.steps) {
                fromTakeout += hc.date
                DayStat(hc.date, t.steps, maxOf(hc.distanceM, t.distanceM), maxOf(hc.kcal, t.kcal), hasData = true)
            } else hc
        }
        if (fromTakeout.isNotEmpty()) sources += "Google Fit history (Takeout)"
        val stepsByHour = LongArray(24)
        val byWeekdayHour = Array(7) { LongArray(24) }
        for (d in mergedDays) {
            val q = takeout?.days?.get(d.date)?.quarters
            val hours = if (d.date in fromTakeout) q?.let { LongArray(24) { h -> q[h * 4] + q[h * 4 + 1] + q[h * 4 + 2] + q[h * 4 + 3] } }
            else hcHourByDay[d.date]
            hours?.forEachIndexed { h, v ->
                stepsByHour[h] += v
                byWeekdayHour[d.date.dayOfWeek.value - 1][h] += v
            }
        }
        for (d in fromTakeout) {
            val t = takeout!!.days.getValue(d)
            moving[d] = if (t.activeMinutes > 0) t.activeMinutes else t.steps / 100.0
        }
        takeout?.sessions?.let { ts ->
            val from = range.start.atStartOfDay(zone).toInstant()
            val to = range.endExclusive.atStartOfDay(zone).toInstant()
            val hcStarts = sessions.map { it.start }
            sessions += ts.filter { s ->
                s.start >= from && s.start < to && hcStarts.none { Duration.between(it, s.start).abs().toMinutes() < 3 }
            }
        }
        val firstImported = takeout?.firstDay

        return YearData(
            range = range,
            zone = zone,
            days = mergedDays,
            stepsByHour = stepsByHour,
            stepsByWeekdayHour = byWeekdayHour,
            hasCalories = hasCalories,
            sessions = sessions.sortedBy { it.start },
            movingMinutesByDay = moving,
            routeAccess = if (READ_ROUTES_PERMISSION in granted) RouteAccess.GRANTED else RouteAccess.NOT_GRANTED,
            sessionsNeedingRouteConsent = consentNeeded,
            sources = sources,
            historyLimited = HISTORY_PERMISSION !in granted && (firstImported == null || firstImported > range.start),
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
