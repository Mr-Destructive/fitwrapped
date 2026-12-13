package dev.fitwrapped

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class DayValue(val date: LocalDate, val steps: Long)

data class MonthStat(val month: YearMonth, val trackedDays: Int, val totalSteps: Long) {
    val avgSteps: Long get() = if (trackedDays == 0) 0 else totalSteps / trackedDays
}

data class Hotspot(
    val center: GeoPoint,
    val radiusKm: Double,
    val walksInArea: Int,
    val walksWithRoutes: Int,
    /** Routes clipped to the area, for drawing. */
    val routes: List<List<GeoPoint>>,
)

data class WrappedStats(
    val range: DateRange,
    // Totals
    val totalSteps: Long,
    val trackedDays: Int,
    val totalDays: Int,
    val totalDistanceKm: Double,
    val walkCount: Int,
    val walkMinutes: Double,
    val movingMinutes: Double,
    // Averages (per tracked day)
    val avgSteps: Long,
    val avgMovingMinutes: Double,
    val avgDistanceKm: Double,
    val avgWalkMinutes: Double,
    val avgWalkKm: Double,
    val paceMinPerKm: Double?,
    val cadence: Double?,
    // Records
    val bestDay: DayValue?,
    val quietestDay: DayValue?,
    val bestWeekStart: LocalDate?,
    val bestWeekSteps: Long,
    val goalSteps: Long,
    val goalDays: Int,
    val longestGoalStreak: Int,
    val longestTrackedStreak: Int,
    // Shapes
    val days: List<DayStat>,
    val months: List<MonthStat>,
    val weekdayAvg: Map<DayOfWeek, Long>,
    val stepsByHour: LongArray,
    val peakHour: Int,
    val rhythm: String,
    val walks: List<Session>,
    val walkDurationBuckets: List<Pair<String, Int>>,
    val longestWalk: Session?,
    val firstHalfAvg: Long,
    val secondHalfAvg: Long,
    val hotspot: Hotspot?,
    val sources: Set<String>,
    val more: Insights,
    val historyLimited: Boolean = false,
)

fun computeStats(data: YearData, goal: Long = 10_000): WrappedStats {
    val tracked = data.days.filter { it.hasData }
    val trackedCount = tracked.size
    val totalSteps = tracked.sumOf { it.steps }
    val totalDistanceKm = tracked.sumOf { it.distanceM } / 1000.0

    val walks = data.sessions.filter { it.isWalkLike }
    val walkMinutes = walks.sumOf { it.minutes }
    val moving = data.movingMinutesByDay.values.sum()

    // Pace and cadence only from walks long enough to be meaningful.
    val pacedWalks = walks.filter { it.distanceM >= 300 && it.minutes >= 5 }
    val pace = if (pacedWalks.isEmpty()) null
    else pacedWalks.sumOf { it.minutes } / (pacedWalks.sumOf { it.distanceM } / 1000.0)
    val cadenceWalks = walks.filter { it.steps > 100 && it.minutes >= 5 }
    val cadence = if (cadenceWalks.isEmpty()) null
    else cadenceWalks.sumOf { it.steps }.toDouble() / cadenceWalks.sumOf { it.minutes }

    val best = tracked.maxByOrNull { it.steps }?.let { DayValue(it.date, it.steps) }
    // Ignore near-empty days (phone left at home, partial sync) for the "quietest" day.
    val quiet = tracked.filter { it.steps >= 500 }.minByOrNull { it.steps }?.let { DayValue(it.date, it.steps) }

    // Best rolling 7-day window.
    var bestWeekSum = 0L
    var bestWeekStart: LocalDate? = null
    var window = 0L
    data.days.forEachIndexed { i, d ->
        window += d.steps
        if (i >= 7) window -= data.days[i - 7].steps
        if (i >= 6 && window > bestWeekSum) {
            bestWeekSum = window
            bestWeekStart = data.days[i - 6].date
        }
    }

    val months = data.days.groupBy { YearMonth.from(it.date) }.map { (ym, ds) ->
        val t = ds.filter { it.hasData }
        MonthStat(ym, t.size, t.sumOf { it.steps })
    }.sortedBy { it.month }

    val weekdayAvg = DayOfWeek.entries.associateWith { dow ->
        val t = tracked.filter { it.date.dayOfWeek == dow }
        if (t.isEmpty()) 0L else t.sumOf { it.steps } / t.size
    }

    val peakHour = data.stepsByHour.indices.maxByOrNull { data.stepsByHour[it] } ?: 0
    val hourTotal = data.stepsByHour.sum().coerceAtLeast(1)
    val morning = (5..11).sumOf { data.stepsByHour[it] }.toDouble() / hourTotal
    val evening = (17..22).sumOf { data.stepsByHour[it] }.toDouble() / hourTotal
    val night = ((23..23) + (0..4)).sumOf { data.stepsByHour[it] }.toDouble() / hourTotal
    val rhythm = when {
        night > 0.12 -> "Night owl"
        morning > evening * 1.3 -> "Early bird"
        evening > morning * 1.3 -> "Evening stroller"
        else -> "All-day mover"
    }

    val edges = listOf(0.0, 10.0, 20.0, 30.0, 45.0, 60.0, 90.0, Double.MAX_VALUE)
    val names = listOf("<10", "10–20", "20–30", "30–45", "45–60", "60–90", "90+")
    val buckets = names.mapIndexed { i, label ->
        label to walks.count { it.minutes >= edges[i] && it.minutes < edges[i + 1] }
    }

    val half = data.days.size / 2
    fun avgOf(ds: List<DayStat>): Long {
        val t = ds.filter { it.hasData }
        return if (t.isEmpty()) 0 else t.sumOf { it.steps } / t.size
    }

    return WrappedStats(
        range = data.range,
        totalSteps = totalSteps,
        trackedDays = trackedCount,
        totalDays = data.days.size,
        totalDistanceKm = totalDistanceKm,
        walkCount = walks.size,
        walkMinutes = walkMinutes,
        movingMinutes = moving,
        avgSteps = if (trackedCount == 0) 0 else totalSteps / trackedCount,
        avgMovingMinutes = if (trackedCount == 0) 0.0 else moving / trackedCount,
        avgDistanceKm = if (trackedCount == 0) 0.0 else totalDistanceKm / trackedCount,
        avgWalkMinutes = if (walks.isEmpty()) 0.0 else walkMinutes / walks.size,
        avgWalkKm = if (walks.isEmpty()) 0.0 else walks.sumOf { it.distanceM } / 1000.0 / walks.size,
        paceMinPerKm = pace,
        cadence = cadence,
        bestDay = best,
        quietestDay = quiet,
        bestWeekStart = bestWeekStart,
        bestWeekSteps = bestWeekSum,
        goalSteps = goal,
        goalDays = tracked.count { it.steps >= goal },
        longestGoalStreak = longestStreak(data.days) { it.steps >= goal },
        longestTrackedStreak = longestStreak(data.days) { it.hasData },
        days = data.days,
        months = months,
        weekdayAvg = weekdayAvg,
        stepsByHour = data.stepsByHour,
        peakHour = peakHour,
        rhythm = rhythm,
        walks = walks,
        walkDurationBuckets = buckets,
        longestWalk = walks.maxByOrNull { it.minutes },
        firstHalfAvg = avgOf(data.days.take(half)),
        secondHalfAvg = avgOf(data.days.drop(half)),
        hotspot = findHotspot(walks),
        sources = data.sources,
        more = computeInsights(data, tracked, walks, pacedWalks, goal, totalSteps),
        historyLimited = data.historyLimited,
    )
}

private inline fun longestStreak(days: List<DayStat>, ok: (DayStat) -> Boolean): Int {
    var best = 0
    var cur = 0
    for (d in days) {
        cur = if (ok(d)) cur + 1 else 0
        if (cur > best) best = cur
    }
    return best
}

/**
 * Finds the 5 km area with the most walks. Each walk counts once (by its route's midpoint),
 * so one long walk can't outweigh many short ones.
 */
fun findHotspot(walks: List<Session>, radiusKm: Double = 5.0): Hotspot? {
    val withRoutes = walks.filter { it.route.size >= 2 }
    if (withRoutes.isEmpty()) return null
    val centers = withRoutes.map { w ->
        GeoPoint(w.route.sumOf { it.lat } / w.route.size, w.route.sumOf { it.lon } / w.route.size)
    }
    // Candidate centres: every walk's centre. Pick the one with the most neighbours within radius.
    var bestIdx = 0
    var bestCount = -1
    for (i in centers.indices) {
        val c = centers.count { haversineKm(centers[i], it) <= radiusKm }
        if (c > bestCount) { bestCount = c; bestIdx = i }
    }
    // Re-centre on the mean of that cluster.
    val cluster = centers.filter { haversineKm(centers[bestIdx], it) <= radiusKm }
    val center = GeoPoint(cluster.sumOf { it.lat } / cluster.size, cluster.sumOf { it.lon } / cluster.size)
    val routes = withRoutes.map { w -> w.route.filter { haversineKm(center, it) <= radiusKm * 1.05 } }
        .filter { it.size >= 2 }
    val inArea = centers.count { haversineKm(center, it) <= radiusKm }
    return Hotspot(center, radiusKm, inArea, withRoutes.size, routes)
}

fun haversineKm(a: GeoPoint, b: GeoPoint): Double {
    val r = 6371.0
    val dLat = Math.toRadians(b.lat - a.lat)
    val dLon = Math.toRadians(b.lon - a.lon)
    val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
    return 2 * r * asin(sqrt(h))
}

// ---- Formatting helpers ----

fun fmtInt(n: Long): String = "%,d".format(n)

fun fmtCompact(n: Long): String = when {
    n >= 1_000_000 -> "%.2fM".format(n / 1_000_000.0)
    n >= 10_000 && n % 1000 == 0L -> "${n / 1000}K"
    n >= 10_000 -> "%.1fK".format(n / 1_000.0)
    else -> fmtInt(n)
}

fun fmtDuration(minutes: Double): String {
    val total = minutes.roundToInt()
    val h = total / 60
    val m = total % 60
    return when {
        h >= 100 -> "${fmtInt(h.toLong())}h"
        h > 0 -> "${h}h ${m}m"
        else -> "${m}m"
    }
}

fun fmtPace(minPerKm: Double): String {
    val secs = (minPerKm * 60).roundToInt()
    return "%d:%02d /km".format(secs / 60, secs % 60)
}

fun fmtHour(h: Int): String = when {
    h == 0 -> "12 AM"
    h < 12 -> "$h AM"
    h == 12 -> "12 PM"
    else -> "${h - 12} PM"
}


// ---- Deeper insights ----

data class Persona(val name: String, val blurb: String)

data class Insights(
    val totalKcal: Double?,
    val avgKcal: Double?,
    val goalHitRate: Double,
    val weekdayAvg: Long,
    val weekendAvg: Long,
    val medianSteps: Long,
    /** 0–100: how similar your days are to each other (100 = identical every day). */
    val consistency: Int,
    val stepsDistribution: List<Pair<String, Int>>,
    /** 30-day rolling average of steps per tracked day. NaN where no data. */
    val rolling30: List<Pair<LocalDate, Double>>,
    /** Chance of hitting the goal the day after hitting it, vs any day. */
    val stickiness: Double?,
    val baselineGoalRate: Double,
    val comebackWeek: LocalDate?,
    val comebackFrom: Long,
    val comebackTo: Long,
    /** Share of all steps that came from recorded walks. */
    val walkStepShare: Double?,
    val fastestWalk: Session?,
    val farthestWalk: Session?,
    val paceFirstHalf: Double?,
    val paceSecondHalf: Double?,
    /** Distinct ~1 km squares your recorded routes passed through. */
    val explorerCells: Int,
    val farthestFromHubKm: Double?,
    val stepsByWeekdayHour: Array<LongArray>,
    val persona: Persona,
)

private fun paceOf(ws: List<Session>): Double? =
    if (ws.isEmpty()) null else ws.sumOf { it.minutes } / (ws.sumOf { it.distanceM } / 1000.0)

private fun computeInsights(
    data: YearData,
    tracked: List<DayStat>,
    walks: List<Session>,
    paced: List<Session>,
    goal: Long,
    totalSteps: Long,
): Insights {
    val n = tracked.size
    val mean = if (n == 0) 0.0 else tracked.sumOf { it.steps }.toDouble() / n
    val sd = if (n < 2) 0.0 else sqrt(tracked.sumOf { (it.steps - mean).pow(2) } / (n - 1))
    val cv = if (mean > 0) sd / mean else 1.0
    val sorted = tracked.map { it.steps }.sorted()
    val median = if (sorted.isEmpty()) 0L else sorted[sorted.size / 2]

    val weekend = tracked.filter { it.date.dayOfWeek == DayOfWeek.SATURDAY || it.date.dayOfWeek == DayOfWeek.SUNDAY }
    val weekday = tracked - weekend.toSet()
    fun avg(ds: List<DayStat>) = if (ds.isEmpty()) 0L else ds.sumOf { it.steps } / ds.size

    val distBuckets = listOf(
        "<2K" to (0L until 2_000L), "2–5K" to (2_000L until 5_000L), "5–7.5K" to (5_000L until 7_500L),
        "7.5–10K" to (7_500L until 10_000L), "10–15K" to (10_000L until 15_000L), "15K+" to (15_000L until Long.MAX_VALUE),
    ).map { (l, r) -> l to tracked.count { it.steps in r } }

    val rolling = data.days.indices.map { i ->
        val win = data.days.subList(maxOf(0, i - 29), i + 1).filter { it.hasData }
        data.days[i].date to (if (win.size < 5) Double.NaN else win.sumOf { it.steps }.toDouble() / win.size)
    }

    // Stickiness: P(goal on day d+1 | goal on day d), only over consecutive tracked pairs.
    var hitAfterHit = 0
    var hits = 0
    for (i in 0 until data.days.size - 1) {
        val a = data.days[i]; val b = data.days[i + 1]
        if (a.hasData && b.hasData && a.steps >= goal) {
            hits++
            if (b.steps >= goal) hitAfterHit++
        }
    }
    val baseline = if (n == 0) 0.0 else tracked.count { it.steps >= goal }.toDouble() / n

    // Comeback: biggest jump in weekly average between consecutive weeks (Mon–Sun).
    val weeks = data.days.groupBy { it.date.minusDays((it.date.dayOfWeek.value - 1).toLong()) }
        .mapValues { (_, ds) -> ds.filter { it.hasData } }
        .filterValues { it.size >= 4 }
        .mapValues { (_, ds) -> ds.sumOf { it.steps } / ds.size }
        .toSortedMap()
    var cbWeek: LocalDate? = null; var cbFrom = 0L; var cbTo = 0L
    val keys = weeks.keys.toList()
    for (i in 1 until keys.size) {
        if (keys[i] != keys[i - 1].plusWeeks(1)) continue
        val from = weeks.getValue(keys[i - 1]); val to = weeks.getValue(keys[i])
        if (to - from > cbTo - cbFrom) { cbWeek = keys[i]; cbFrom = from; cbTo = to }
    }

    val walkSteps = walks.sumOf { it.steps }
    val half = data.range.start.plusDays(data.days.size / 2L)
    val zone = data.zone

    val hub = findHotspot(walks)
    val cells = walks.flatMap { w ->
        w.route.map { p -> (p.lat / 0.009).toInt() to (p.lon * cos(Math.toRadians(p.lat)) / 0.009).toInt() }
    }.toSet().size
    val farthest = hub?.let { h ->
        walks.flatMap { it.route }.maxOfOrNull { haversineKm(h.center, it) }
    }

    val kcalTotal = if (data.hasCalories) tracked.sumOf { it.kcal } else null
    val wdAvg = avg(weekday); val weAvg = avg(weekend)
    val consistency = ((1 - cv.coerceIn(0.0, 1.0)) * 100).roundToInt()
    val walkShare = if (walks.isEmpty() || totalSteps == 0L) null else walkSteps.toDouble() / totalSteps
    val night = ((23..23) + (0..4)).sumOf { data.stepsByHour[it] }.toDouble() / data.stepsByHour.sum().coerceAtLeast(1)

    val persona = when {
        mean >= 12_000 -> Persona("The Trailblazer", "You out-walk most people, most days.")
        consistency >= 65 -> Persona("The Metronome", "Rain or shine, your days look remarkably alike.")
        weAvg > wdAvg * 1.25 -> Persona("The Weekend Warrior", "Weekdays are for rest. Weekends are for miles.")
        wdAvg > weAvg * 1.25 -> Persona("The Commuter", "Your steps follow the work week.")
        walkShare != null && walkShare > 0.35 -> Persona("The Deliberate Walker", "You don't just move — you go for walks.")
        night > 0.12 -> Persona("The Night Owl", "The city is yours after dark.")
        else -> Persona("The Wanderer", "No fixed pattern — you move when the mood strikes.")
    }

    return Insights(
        totalKcal = kcalTotal,
        avgKcal = kcalTotal?.let { if (n == 0) 0.0 else it / n },
        goalHitRate = baseline,
        weekdayAvg = wdAvg,
        weekendAvg = weAvg,
        medianSteps = median,
        consistency = consistency,
        stepsDistribution = distBuckets,
        rolling30 = rolling,
        stickiness = if (hits >= 5) hitAfterHit.toDouble() / hits else null,
        baselineGoalRate = baseline,
        comebackWeek = cbWeek,
        comebackFrom = cbFrom,
        comebackTo = cbTo,
        walkStepShare = walkShare,
        fastestWalk = paced.minByOrNull { it.minutes / (it.distanceM / 1000.0) },
        farthestWalk = walks.filter { it.distanceM > 0 }.maxByOrNull { it.distanceM },
        paceFirstHalf = paceOf(paced.filter { it.start.atZone(zone).toLocalDate() < half }.takeIf { it.size >= 3 } ?: emptyList()),
        paceSecondHalf = paceOf(paced.filter { it.start.atZone(zone).toLocalDate() >= half }.takeIf { it.size >= 3 } ?: emptyList()),
        explorerCells = cells,
        farthestFromHubKm = farthest,
        stepsByWeekdayHour = data.stepsByWeekdayHour,
        persona = persona,
    )
}
