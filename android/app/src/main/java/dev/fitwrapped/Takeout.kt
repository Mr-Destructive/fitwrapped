package dev.fitwrapped

import androidx.health.connect.client.records.ExerciseSessionRecord
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.util.zip.ZipInputStream

/**
 * Google Fit history imported from a Google Takeout zip. Parsed entirely on the phone.
 *
 * Takeout layout (English account language):
 *   Takeout/Fit/Daily activity metrics/Daily activity metrics.csv   one row per day
 *   Takeout/Fit/Daily activity metrics/2024-03-01.csv               15-minute slots for that day
 *   Takeout/Fit/Activities/<start>_<duration>_<Type>.tcx            each workout, with GPS track
 * Older exports call the summary file "Daily Summaries.csv". "All Data/" (raw JSON) is skipped.
 */
data class TakeoutDay(
    val steps: Long,
    val distanceM: Double,
    val kcal: Double,
    /** Walking + running minutes Google Fit recorded, or move minutes. 0 if unknown. */
    val activeMinutes: Double,
    /** 96 quarter-hour step counts in local time, or null if no per-day file. */
    val quarters: LongArray?,
)

data class TakeoutData(
    val days: Map<LocalDate, TakeoutDay>,
    val sessions: List<Session>,
) {
    val firstDay: LocalDate? get() = days.filterValues { it.steps > 0 }.keys.minOrNull()
    val lastDay: LocalDate? get() = days.filterValues { it.steps > 0 }.keys.maxOrNull()
    val dayCount: Int get() = days.count { it.value.steps > 0 }
}

class TakeoutFormatException(message: String) : Exception(message)

private val DAY_FILE = Regex("""(\d{4}-\d{2}-\d{2})\.csv$""")

/** Streams the zip once; never holds the whole archive in memory. */
fun parseTakeoutZip(input: InputStream, onProgress: (String) -> Unit = {}): TakeoutData {
    val summary = HashMap<LocalDate, TakeoutDay>()
    val quarters = HashMap<LocalDate, LongArray>()
    val perDayTotals = HashMap<LocalDate, TakeoutDay>()
    val sessions = mutableListOf<Session>()
    var sawFit = false

    ZipInputStream(input.buffered(1 shl 16)).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            val name = entry.name
            if (entry.isDirectory || "/All Data/" in name) continue
            val lower = name.lowercase()
            when {
                lower.endsWith(".tcx") -> {
                    sawFit = true
                    parseTcx(zip.readBytes().decodeToString(), name)?.let { sessions += it }
                    if (sessions.size % 50 == 0) onProgress("Reading walks… ${sessions.size}")
                }
                lower.endsWith(".csv") && "/fit/" in lower -> {
                    sawFit = true
                    val text = zip.readBytes().decodeToString()
                    val dayMatch = DAY_FILE.find(name)
                    if (dayMatch != null) {
                        val date = LocalDate.parse(dayMatch.groupValues[1])
                        parseDayCsv(text)?.let { (q, total) -> quarters[date] = q; perDayTotals[date] = total }
                        if (perDayTotals.size % 60 == 0) onProgress("Reading ${date.year}…")
                    } else {
                        parseSummaryCsv(text)?.let { summary.putAll(it) }
                    }
                }
            }
        }
    }
    if (!sawFit) throw TakeoutFormatException("This zip has no Google Fit data. In Takeout, make sure \"Fit\" is selected.")
    if (summary.isEmpty() && perDayTotals.isEmpty() && sessions.isEmpty()) {
        throw TakeoutFormatException(
            "Couldn't read the Fit files. If your Google account isn't in English, switch it to English and export again."
        )
    }

    // Prefer the summary row; fill gaps from per-day files; attach quarter-hour detail.
    val days = HashMap<LocalDate, TakeoutDay>()
    for (d in summary.keys + perDayTotals.keys) {
        val base = summary[d] ?: perDayTotals[d]!!
        days[d] = base.copy(quarters = quarters[d])
    }
    // Steps per walk from the quarter-hour slots.
    val zone = java.time.ZoneId.systemDefault()
    val withSteps = sessions.map { s ->
        val q = days[s.start.atZone(zone).toLocalDate()]?.quarters
        if (q == null || s.steps > 0) s else s.copy(steps = stepsInWindow(q, s, zone))
    }
    return TakeoutData(days, withSteps.sortedBy { it.start })
}

private fun stepsInWindow(q: LongArray, s: Session, zone: java.time.ZoneId): Long {
    val start = s.start.atZone(zone)
    val end = s.end.atZone(zone)
    val startMin = start.hour * 60 + start.minute
    val endMin = if (end.toLocalDate() == start.toLocalDate()) end.hour * 60 + end.minute else 24 * 60
    var total = 0.0
    for (i in 0 until 96) {
        val a = i * 15; val b = a + 15
        val overlap = (minOf(b, endMin) - maxOf(a, startMin)).coerceAtLeast(0)
        total += q[i] * overlap / 15.0
    }
    return total.toLong()
}

// ---------- CSV ----------

private fun splitCsvLine(line: String): List<String> {
    if ('"' !in line) return line.split(',')
    val out = mutableListOf<String>()
    val sb = StringBuilder()
    var quoted = false
    for (c in line) when {
        c == '"' -> quoted = !quoted
        c == ',' && !quoted -> { out += sb.toString(); sb.clear() }
        else -> sb.append(c)
    }
    out += sb.toString()
    return out
}

private class Columns(header: List<String>) {
    private val idx = header.mapIndexed { i, h -> h.trim().trimStart('﻿').lowercase() to i }.toMap()
    fun find(vararg names: String): Int? = names.firstNotNullOfOrNull { idx[it.lowercase()] }
}

private fun num(row: List<String>, i: Int?): Double = i?.let { row.getOrNull(it)?.trim()?.toDoubleOrNull() } ?: 0.0

private fun rowDay(row: List<String>, c: Columns, steps: Int?): TakeoutDay {
    val walkMs = num(row, c.find("Walking duration (ms)")) + num(row, c.find("Running duration (ms)"))
    val moveMin = num(row, c.find("Move Minutes count", "Active minutes"))
    return TakeoutDay(
        steps = num(row, steps).toLong(),
        distanceM = num(row, c.find("Distance (m)")),
        kcal = num(row, c.find("Calories (kcal)")),
        activeMinutes = if (walkMs > 0) walkMs / 60_000 else moveMin,
        quarters = null,
    )
}

/** "Daily activity metrics.csv" / "Daily Summaries.csv": Date,…,Step count,… */
internal fun parseSummaryCsv(text: String): Map<LocalDate, TakeoutDay>? {
    val lines = text.lineSequence().filter { it.isNotBlank() }.toList()
    if (lines.size < 2) return null
    val c = Columns(splitCsvLine(lines[0]))
    val date = c.find("Date") ?: return null
    val steps = c.find("Step count") ?: return null
    val out = HashMap<LocalDate, TakeoutDay>()
    for (line in lines.drop(1)) {
        val row = splitCsvLine(line)
        val d = row.getOrNull(date)?.trim()?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: continue
        out[d] = rowDay(row, c, steps)
    }
    return out
}

/** "2024-03-01.csv": Start time,End time,…,Step count,… in 15-minute rows like "07:15:00.000+05:30". */
internal fun parseDayCsv(text: String): Pair<LongArray, TakeoutDay>? {
    val lines = text.lineSequence().filter { it.isNotBlank() }.toList()
    if (lines.size < 2) return null
    val c = Columns(splitCsvLine(lines[0]))
    val start = c.find("Start time") ?: return null
    val steps = c.find("Step count") ?: return null
    val q = LongArray(96)
    var dist = 0.0; var kcal = 0.0; var active = 0.0
    for (line in lines.drop(1)) {
        val row = splitCsvLine(line)
        val t = row.getOrNull(start)?.trim() ?: continue
        val h = t.substring(0, 2).toIntOrNull() ?: continue
        val m = t.substring(3, 5).toIntOrNull() ?: continue
        val slot = (h * 4 + m / 15).coerceIn(0, 95)
        val r = rowDay(row, c, steps)
        q[slot] += r.steps
        dist += r.distanceM; kcal += r.kcal; active += r.activeMinutes
    }
    return q to TakeoutDay(q.sum(), dist, kcal, active, null)
}

// ---------- TCX ----------

private val SPORT = Regex("""<Activity\s+Sport="([^"]*)"""")
private val LAP = Regex("""<Lap\s+StartTime="([^"]+)"""")
private val TOTAL_TIME = Regex("""<TotalTimeSeconds>([\d.]+)</TotalTimeSeconds>""")
private val LAP_DIST = Regex("""</TotalTimeSeconds>\s*<DistanceMeters>([\d.]+)</DistanceMeters>""")
private val POSITION = Regex(
    """<LatitudeDegrees>(-?[\d.]+)</LatitudeDegrees>\s*<LongitudeDegrees>(-?[\d.]+)</LongitudeDegrees>"""
)

/** Fit writes the activity type into the file name, e.g. "…_PT32M10S_Walking.tcx". */
internal fun parseTcx(xml: String, fileName: String): Session? {
    val laps = LAP.findAll(xml).map { it.groupValues[1] }.toList()
    if (laps.isEmpty()) return null
    val start = runCatching { Instant.parse(laps.first()) }.getOrNull() ?: return null
    val seconds = TOTAL_TIME.findAll(xml).sumOf { it.groupValues[1].toDouble() }
    if (seconds <= 0) return null
    val dist = LAP_DIST.findAll(xml).sumOf { it.groupValues[1].toDouble() }
    val name = fileName.substringAfterLast('/').lowercase()
    val sport = SPORT.find(xml)?.groupValues?.get(1)?.lowercase().orEmpty()
    val type = when {
        "walk" in name -> ExerciseSessionRecord.EXERCISE_TYPE_WALKING
        "hik" in name -> ExerciseSessionRecord.EXERCISE_TYPE_HIKING
        "treadmill" in name -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL
        "run" in name || sport == "running" -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
        "bik" in name || "cycl" in name || sport == "biking" -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING
        else -> ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
    }
    val points = POSITION.findAll(xml).map { GeoPoint(it.groupValues[1].toDouble(), it.groupValues[2].toDouble()) }.toList()
    val route = if (points.size <= 300) points else List(300) { points[(it * points.size / 300.0).toInt()] }
    return Session(start, start.plusMillis((seconds * 1000).toLong()), type, null, 0, dist, route)
}
