package dev.fitwrapped

import androidx.health.connect.client.records.ExerciseSessionRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class StatsTest {
    private val start = LocalDate.of(2026, 1, 1)

    private fun data(steps: List<Long?>, sessions: List<Session> = emptyList()): YearData {
        val days = steps.mapIndexed { i, s -> DayStat(start.plusDays(i.toLong()), s ?: 0, (s ?: 0) * 0.75, 0.0, s != null) }
        return YearData(
            range = DateRange("test", start, start.plusDays(steps.size.toLong())),
            zone = ZoneOffset.UTC,
            days = days,
            stepsByHour = LongArray(24).also { it[8] = 100; it[18] = 300 },
            stepsByWeekdayHour = Array(7) { LongArray(24) },
            hasCalories = false,
            sessions = sessions,
            movingMinutesByDay = emptyMap(),
            routeAccess = RouteAccess.NOT_GRANTED,
            sessionsNeedingRouteConsent = 0,
            sources = emptySet(),
        )
    }

    @Test fun `days without data are not counted as zero-step days`() {
        val s = computeStats(data(listOf(10_000, null, 6_000, null)))
        assertEquals(2, s.trackedDays)
        assertEquals(8_000, s.avgSteps)
        assertEquals(16_000, s.totalSteps)
    }

    @Test fun `streaks break on missing and low days`() {
        val s = computeStats(data(listOf(12_000, 11_000, 3_000, 10_500, 10_000, 10_001, null, 15_000)))
        assertEquals(3, s.longestGoalStreak)
        assertEquals(6, s.longestTrackedStreak)
    }

    @Test fun `best week is the highest rolling seven days`() {
        val steps = List(14) { i -> if (i in 5..11) 20_000L else 1_000L }
        val s = computeStats(data(steps))
        assertEquals(start.plusDays(5), s.bestWeekStart)
        assertEquals(140_000, s.bestWeekSteps)
    }

    @Test fun `quietest day ignores near-empty days`() {
        val s = computeStats(data(listOf(120, 4_000, 9_000)))
        assertEquals(4_000, s.quietestDay!!.steps)
    }

    @Test fun `walks are bucketed by duration and paced`() {
        fun walk(day: Long, minutes: Long, meters: Double): Session {
            val t = start.plusDays(day).atTime(7, 0).toInstant(ZoneOffset.UTC)
            return Session(t, t.plusSeconds(minutes * 60), ExerciseSessionRecord.EXERCISE_TYPE_WALKING, null, minutes * 100, meters, emptyList())
        }
        val s = computeStats(data(listOf(8_000, 8_000, 8_000), listOf(walk(0, 5, 400.0), walk(1, 25, 2_500.0), walk(2, 95, 9_000.0))))
        assertEquals(3, s.walkCount)
        assertEquals(listOf(1, 0, 1, 0, 0, 0, 1), s.walkDurationBuckets.map { it.second })
        // (5 + 25 + 95) min over 11.9 km
        assertEquals(125 / 11.9, s.paceMinPerKm!!, 0.01)
        assertNull(s.hotspot)
    }

    @Test fun `hotspot picks the densest cluster`() {
        fun walkAt(lat: Double, lon: Double): Session {
            val t = start.atTime(7, 0).toInstant(ZoneOffset.UTC)
            return Session(t, t.plusSeconds(1800), ExerciseSessionRecord.EXERCISE_TYPE_WALKING, null, 3000, 2000.0,
                listOf(GeoPoint(lat, lon), GeoPoint(lat + 0.001, lon + 0.001)))
        }
        val near = List(4) { walkAt(18.53 + it * 0.002, 73.89) }
        val far = listOf(walkAt(19.07, 72.87))
        val h = findHotspot(near + far)
        assertNotNull(h)
        assertEquals(4, h!!.walksInArea)
        assertEquals(18.53, h.center.lat, 0.01)
    }
}
