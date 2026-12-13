package dev.fitwrapped

import androidx.health.connect.client.records.ExerciseSessionRecord
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * Synthetic year used to preview the cards without Health Connect data.
 * Its label always says "Demo data" so a shared image can't be mistaken for real data.
 */
fun demoYearData(year: Int = LocalDate.now().year): YearData {
    val rnd = Random(42)
    val zone = ZoneId.systemDefault()
    val start = LocalDate.of(year, 1, 1)
    val end = LocalDate.of(year + 1, 1, 1)
    val range = DateRange("Demo data", start, end)
    val days = generateSequence(start) { it.plusDays(1) }.takeWhile { it < end }.map { d ->
        val tracked = rnd.nextDouble() > 0.06
        val season = 1 + 0.25 * sin((d.dayOfYear / 365.0) * 2 * PI - 1.2)
        val weekend = if (d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY) 1.3 else 1.0
        val trend = 0.85 + 0.3 * d.dayOfYear / 365.0
        val steps = if (!tracked) 0L else max(300.0, 7200 * season * weekend * trend * (0.55 + rnd.nextDouble() * 0.9)).toLong()
        DayStat(d, steps, steps * 0.74, 1900 + steps * 0.04, tracked)
    }.toList()

    val hourShape = doubleArrayOf(0.2, 0.1, 0.05, 0.05, 0.1, 0.6, 2.5, 5.0, 6.5, 5.5, 4.5, 4.8, 5.5, 4.2, 3.8, 4.0, 4.8, 6.5, 8.5, 7.0, 4.5, 2.5, 1.2, 0.5)
    val total = days.sumOf { it.steps }
    val stepsByHour = LongArray(24) { (hourShape[it] / hourShape.sum() * total).toLong() }
    val byWeekdayHour = Array(7) { d -> LongArray(24) { h -> (stepsByHour[h] / 7 * (if (d >= 5) (if (h in 9..12) 1.8 else 0.8) else 1.0)).toLong() } }

    val hub = GeoPoint(18.5362, 73.8930)
    val sessions = mutableListOf<Session>()
    for (d in days) {
        if (rnd.nextDouble() > 0.42) continue
        val minutes = (8 + rnd.nextDouble() * 70).toLong()
        val hour = if (rnd.nextBoolean()) 7 else 18
        val s = d.date.atTime(hour, rnd.nextInt(60)).atZone(zone).toInstant()
        val dist = minutes * (80 + rnd.nextDouble() * 20)
        val origin = GeoPoint(hub.lat + rnd.nextDouble(-0.02, 0.02), hub.lon + rnd.nextDouble(-0.02, 0.02))
        val heading = rnd.nextDouble(0.0, 2 * PI)
        val pts = (0..60).map { i ->
            val t = i / 60.0
            val loop = sin(t * PI) * dist / 2 / 111_000
            GeoPoint(origin.lat + loop * cos(heading + t * 2), origin.lon + loop * sin(heading + t * 2))
        }
        sessions += Session(s, s.plusSeconds(minutes * 60), ExerciseSessionRecord.EXERCISE_TYPE_WALKING, null, (minutes * 105), dist, pts)
    }
    return YearData(
        range = range,
        zone = zone,
        days = days,
        stepsByHour = stepsByHour,
        stepsByWeekdayHour = byWeekdayHour,
        hasCalories = true,
        sessions = sessions,
        movingMinutesByDay = days.filter { it.hasData }.associate { it.date to it.steps / 105.0 },
        routeAccess = RouteAccess.GRANTED,
        sessionsNeedingRouteConsent = 0,
        sources = setOf("Demo"),
    )
}
