package dev.fitwrapped

import android.content.Context
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Keeps imported Takeout history in the app's private storage (gzip'd TSV), so the
 * import happens once. Never leaves the phone; deleted with the app or via "Remove".
 */
object TakeoutStore {
    private fun file(ctx: Context) = File(ctx.filesDir, "takeout-history.tsv.gz")

    @Volatile private var cached: TakeoutData? = null

    fun exists(ctx: Context) = file(ctx).exists()

    fun load(ctx: Context): TakeoutData? {
        cached?.let { return it }
        val f = file(ctx)
        if (!f.exists()) return null
        return runCatching { GZIPInputStream(f.inputStream()).bufferedReader().use { decode(it.readLines()) } }
            .getOrNull()?.also { cached = it }
    }

    fun save(ctx: Context, data: TakeoutData) {
        val tmp = File(ctx.filesDir, "takeout-history.tmp")
        GZIPOutputStream(tmp.outputStream()).bufferedWriter().use { w -> encode(data).forEach { w.write(it); w.write("\n") } }
        tmp.renameTo(file(ctx))
        cached = data
    }

    fun clear(ctx: Context) {
        file(ctx).delete()
        cached = null
    }

    internal fun encode(d: TakeoutData): Sequence<String> = sequence {
        yield("v1")
        for ((date, t) in d.days.toSortedMap()) {
            yield(listOf("D", date, t.steps, t.distanceM, t.kcal, t.activeMinutes, t.quarters?.joinToString(",") ?: "").joinToString("\t"))
        }
        for (s in d.sessions) {
            val route = s.route.joinToString(";") { "%.5f,%.5f".format(java.util.Locale.ROOT, it.lat, it.lon) }
            yield(listOf("S", s.start.toEpochMilli(), s.end.toEpochMilli(), s.type, s.steps, s.distanceM, route).joinToString("\t"))
        }
    }

    internal fun decode(lines: List<String>): TakeoutData {
        val days = HashMap<LocalDate, TakeoutDay>()
        val sessions = mutableListOf<Session>()
        for (line in lines.drop(1)) {
            val p = line.split('\t')
            when (p[0]) {
                "D" -> days[LocalDate.parse(p[1])] = TakeoutDay(
                    p[2].toLong(), p[3].toDouble(), p[4].toDouble(), p[5].toDouble(),
                    p.getOrNull(6)?.takeIf { it.isNotEmpty() }?.split(',')?.map { it.toLong() }?.toLongArray(),
                )
                "S" -> sessions += Session(
                    Instant.ofEpochMilli(p[1].toLong()), Instant.ofEpochMilli(p[2].toLong()), p[3].toInt(), null,
                    p[4].toLong(), p[5].toDouble(),
                    p.getOrNull(6)?.takeIf { it.isNotEmpty() }?.split(';')?.map {
                        val (a, b) = it.split(','); GeoPoint(a.toDouble(), b.toDouble())
                    } ?: emptyList(),
                )
            }
        }
        return TakeoutData(days, sessions)
    }
}
