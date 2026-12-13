package dev.fitwrapped

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JTextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// Accent per card (one hue per chart).
val Green = Color(0xFF39D353)
val Orange = Color(0xFFFF8A3D)
val Blue = Color(0xFF4CB2FF)
val Pink = Color(0xFFFF5C8A)
val Violet = Color(0xFFA98BFF)
val Yellow = Color(0xFFFFD43B)
val Teal = Color(0xFF2EE6C5)

private fun bg(top: Long, bottom: Long) = Brush.verticalGradient(listOf(Color(top), Color(bottom)))

class CardSpec(val id: String, val content: @Composable () -> Unit)

private val dayFmt = DateTimeFormatter.ofPattern("EEE, d MMM")
private fun LocalDate.pretty() = format(dayFmt)

// ---------- Building blocks ----------

@Composable
fun CardFrame(background: Brush, label: String, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(background)) {
        Column(Modifier.fillMaxSize().padding(start = 26.dp, end = 26.dp, top = 34.dp, bottom = 40.dp), content = content)
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 26.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LogoMark(14.dp)
                Spacer(Modifier.width(6.dp))
                Text("FitWrapped", color = InkDim, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Text(label, color = InkDim, fontSize = 11.sp)
        }
    }
}

@Composable
fun Kicker(text: String) =
    Text(text.uppercase(), color = InkDim, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)

@Composable
fun Headline(text: String, size: TextUnit = 30.sp) =
    Text(text, color = Ink, fontSize = size, fontWeight = FontWeight.Black, lineHeight = size * 1.08)

@Composable
fun Hero(text: String, color: Color = Ink, size: TextUnit = 64.sp) =
    Text(text, color = color, fontSize = size, fontWeight = FontWeight.Black, lineHeight = size, letterSpacing = (-1).sp)

@Composable
fun Body(text: String, color: Color = InkDim) =
    Text(text, color = color, fontSize = 15.sp, lineHeight = 21.sp)

@Composable
fun Gap(h: Int) = Spacer(Modifier.height(h.dp))

/** A stat with a small coloured marker (identity) and text in text inks. */
@Composable
fun StatRow(label: String, value: String, accent: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(accent))
        Spacer(Modifier.width(10.dp))
        Text(label, color = InkDim, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Text(value, color = Ink, fontSize = 19.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun RowScope.Tile(label: String, value: String, sub: String? = null) {
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Color(0x14FFFFFF)).padding(12.dp)
    ) {
        Text(label, color = InkDim, fontSize = 12.sp, lineHeight = 15.sp)
        Gap(4)
        Text(value, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Black)
        if (sub != null) Text(sub, color = InkDim, fontSize = 11.sp)
    }
}

@Composable
fun Tiles(vararg tiles: Triple<String, String, String?>) {
    tiles.toList().chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            pair.forEach { (l, v, s) -> Tile(l, v, s) }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun GridLegend() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("No data", color = InkDim, fontSize = 11.sp)
        Spacer(Modifier.width(4.dp))
        Box(Modifier.size(11.dp).clip(RoundedCornerShape(2.dp)).background(GridEmpty))
        Spacer(Modifier.width(14.dp))
        Text("Less", color = InkDim, fontSize = 11.sp)
        Spacer(Modifier.width(4.dp))
        GridRamp.forEach {
            Box(Modifier.padding(end = 2.dp).size(11.dp).clip(RoundedCornerShape(2.dp)).background(it))
        }
        Spacer(Modifier.width(4.dp))
        Text("More", color = InkDim, fontSize = 11.sp)
    }
}

private fun pct(x: Double) = "${(x * 100).roundToInt()}%"
private fun km(x: Double) = if (x >= 100) fmtInt(x.roundToLong()) + " km" else "%.1f km".format(x)
private fun Double.roundToLong() = kotlin.math.round(this).toLong()

// ---------- The deck ----------

fun buildCards(s: WrappedStats, placeName: String?): List<CardSpec> {
    val m = s.more
    val label = s.range.label
    val cards = mutableListOf<CardSpec>()

    cards += CardSpec("cover") {
        CardFrame(bg(0xFF1A1037, 0xFF07060F), label) {
            Gap(60)
            LogoMark(64.dp)
            Gap(28)
            Kicker("Your FitWrapped")
            Gap(8)
            Hero(label, Violet, 58.sp)
            Gap(16)
            Headline("Every step you took, unwrapped.", 26.sp)
            Gap(20)
            Body("${s.range.start.pretty()} – ${s.range.endExclusive.minusDays(1).pretty()}")
            if (s.historyLimited) {
                val first = s.days.firstOrNull { it.hasData }?.date
                Gap(14)
                Body("Health Connect only shared data from ${first?.pretty() ?: "the last 30 days"} on this phone, so this covers ${s.trackedDays} days.", Orange)
            }
            Spacer(Modifier.weight(1f))
            Body("Tap to begin →", Ink)
        }
    }

    cards += CardSpec("totals") {
        CardFrame(bg(0xFF0B2A1A, 0xFF07110C), label) {
            Kicker("This year you took")
            Gap(6)
            Hero(fmtInt(countUp(s.totalSteps)), Green, if (s.totalSteps >= 10_000_000) 52.sp else 60.sp)
            Text("steps", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Gap(26)
            StatRow("Days with Fit data", "${s.trackedDays} / ${s.totalDays}", Green)
            if (s.totalDistanceKm > 0) StatRow("Distance covered", km(s.totalDistanceKm), Green)
            if (s.walkCount > 0) {
                StatRow("Recorded walks", fmtInt(s.walkCount.toLong()), Green)
                StatRow("Time on recorded walks", fmtDuration(s.walkMinutes), Green)
            }
            if (s.movingMinutes > 0) StatRow("Time on your feet (est.)", fmtDuration(s.movingMinutes), Green)
            m.totalKcal?.let { StatRow("Calories burned", fmtInt(it.roundToLong()) + " kcal", Green) }
        }
    }

    if (s.totalDistanceKm > 0) cards += CardSpec("distance") {
        CardFrame(bg(0xFF0A2340, 0xFF050B14), label) {
            Kicker("You covered")
            Gap(6)
            Hero(fmtInt(countUp(s.totalDistanceKm).roundToLong()), Blue, 76.sp)
            Text("kilometres", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Gap(30)
            Headline("That's about…", 22.sp)
            Gap(10)
            StatRow("Marathons", "%.1f".format(s.totalDistanceKm / 42.195), Blue)
            StatRow("Of the way around Earth", "%.1f%%".format(s.totalDistanceKm / 40_075 * 100), Blue)
            StatRow("Laps of a 400 m track", fmtInt((s.totalDistanceKm / 0.4).roundToLong()), Blue)
            StatRow("Average per tracked day", "%.2f km".format(s.avgDistanceKm), Blue)
        }
    }

    cards += CardSpec("averages") {
        CardFrame(bg(0xFF2B1A05, 0xFF120A02), label) {
            Kicker("On a typical day")
            Gap(6)
            Hero(fmtInt(countUp(s.avgSteps)), Orange)
            Text("steps on average", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Gap(4)
            Body("Your median day was ${fmtInt(m.medianSteps)} steps — half your days were above it.")
            Gap(18)
            Tiles(
                Triple("On your feet / day", if (s.avgMovingMinutes > 0) fmtDuration(s.avgMovingMinutes) else "—", "estimated"),
                Triple("Distance / day", "%.1f km".format(s.avgDistanceKm), null),
                Triple("Average walk", if (s.walkCount > 0) fmtDuration(s.avgWalkMinutes) else "—", if (s.walkCount > 0) "%.1f km".format(s.avgWalkKm) else null),
                Triple("Walking pace", s.paceMinPerKm?.let { fmtPace(it) } ?: "—", s.paceMinPerKm?.let { "%.1f km/h".format(60 / it) }),
                Triple("Cadence", s.cadence?.let { "${it.roundToInt()} spm" } ?: "—", "steps per minute"),
                Triple("Calories / day", m.avgKcal?.let { fmtInt(it.roundToLong()) } ?: "—", if (m.avgKcal != null) "kcal" else null),
            )
        }
    }

    cards += CardSpec("records") {
        CardFrame(bg(0xFF3A0A22, 0xFF12040B), label) {
            Kicker("Highs and lows")
            Gap(10)
            s.bestDay?.let { b ->
                Body("Your biggest day")
                Hero(fmtInt(countUp(b.steps)), Pink, 54.sp)
                Text(
                    "${b.date.pretty()} · ${"%.1f".format(b.steps.toDouble() / s.avgSteps.coerceAtLeast(1))}× your average",
                    color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                )
            }
            Gap(20)
            s.bestWeekStart?.let {
                StatRow("Best 7 days (from ${it.pretty()})", fmtInt(s.bestWeekSteps), Pink)
            }
            s.quietestDay?.let { StatRow("Quietest day · ${it.date.pretty()}", fmtInt(it.steps), Pink) }
            StatRow("Days over ${fmtCompact(s.goalSteps)}", "${s.goalDays} (${pct(m.goalHitRate)})", Pink)
            StatRow("Longest ${fmtCompact(s.goalSteps)} streak", "${s.longestGoalStreak} days", Pink)
            StatRow("Longest tracked streak", "${s.longestTrackedStreak} days", Pink)
            if (m.comebackWeek != null && m.comebackTo > m.comebackFrom) {
                Gap(10)
                Body("Comeback of the year: week of ${m.comebackWeek.pretty()}, from ${fmtInt(m.comebackFrom)} to ${fmtInt(m.comebackTo)} steps a day.")
            }
        }
    }

    cards += CardSpec("calendar") {
        CardFrame(bg(0xFF0D1117, 0xFF05080C), label) {
            Kicker("Every single day")
            Gap(4)
            Headline("${s.trackedDays} days with data, ${s.goalDays} over ${fmtCompact(s.goalSteps)}", 22.sp)
            Gap(14)
            MonthCalendars(s.days)
            Gap(8)
            GridLegend()
        }
    }

    cards += CardSpec("months") {
        val ms = s.months
        val peak = ms.maxByOrNull { it.avgSteps }
        val slump = ms.filter { it.trackedDays > 0 }.minByOrNull { it.avgSteps }
        CardFrame(bg(0xFF102B2A, 0xFF051010), label) {
            Kicker("Month by month")
            Gap(4)
            peak?.let { Headline("${it.month.month.getDisplayName(JTextStyle.FULL, Locale.getDefault())} was your month", 26.sp) }
            Gap(4)
            Body("Average steps per tracked day. Hold a bar for details.")
            Gap(16)
            BarChart(
                values = ms.map { it.avgSteps.toDouble() },
                labels = ms.map { it.month.month.getDisplayName(JTextStyle.NARROW, Locale.getDefault()) },
                color = Teal,
                format = { fmtInt(it.toLong()) },
                height = 260.dp,
                caption = { i ->
                    val x = ms[i]
                    "${x.month.month.getDisplayName(JTextStyle.SHORT, Locale.getDefault())}: ${fmtInt(x.avgSteps)}/day · ${x.trackedDays} days tracked"
                },
            )
            Gap(16)
            if (peak != null && slump != null && slump != peak) {
                Body("${slump.month.month.getDisplayName(JTextStyle.FULL, Locale.getDefault())} was the quietest at ${fmtInt(slump.avgSteps)}/day — ${pct(1 - slump.avgSteps.toDouble() / peak.avgSteps.coerceAtLeast(1))} below your peak.")
            }
        }
    }

    cards += CardSpec("trend") {
        val change = if (s.firstHalfAvg > 0) (s.secondHalfAvg - s.firstHalfAvg).toDouble() / s.firstHalfAvg else 0.0
        CardFrame(bg(0xFF1F1240, 0xFF0A0616), label) {
            Kicker("The shape of your year")
            Gap(4)
            Headline(
                when {
                    change > 0.05 -> "You got ${pct(change)} more active"
                    change < -0.05 -> "You slowed down by ${pct(abs(change))}"
                    else -> "Steady all year"
                }, 26.sp,
            )
            Gap(4)
            Body("Second half vs first half: ${fmtInt(s.secondHalfAvg)} vs ${fmtInt(s.firstHalfAvg)} steps per tracked day.")
            Gap(18)
            Text("30-day rolling average", color = InkDim, fontSize = 12.sp)
            TrendLine(m.rolling30, Violet, height = 250.dp)
            if (m.paceFirstHalf != null && m.paceSecondHalf != null) {
                Gap(12)
                val diff = m.paceSecondHalf - m.paceFirstHalf
                Body(
                    when {
                        diff < -0.1 -> "Your walking pace went from ${fmtPace(m.paceFirstHalf)} to ${fmtPace(m.paceSecondHalf)} — you got faster."
                        diff > 0.1 -> "Your walking pace eased from ${fmtPace(m.paceFirstHalf)} to ${fmtPace(m.paceSecondHalf)} — a more relaxed stride."
                        else -> "Your walking pace held steady at about ${fmtPace(m.paceSecondHalf)} all year."
                    }
                )
            }
        }
    }

    cards += CardSpec("hours") {
        CardFrame(bg(0xFF2E2205, 0xFF100B02), label) {
            Kicker("Your 24 hours")
            Gap(4)
            Headline("${s.rhythm}. You peak at ${fmtHour(s.peakHour)}.", 26.sp)
            Gap(4)
            Body("Share of all your steps by hour of day.")
            Gap(16)
            val total = s.stepsByHour.sum().coerceAtLeast(1).toDouble()
            BarChart(
                values = s.stepsByHour.map { it / total },
                labels = (0 until 24).map { fmtHour(it) },
                color = Yellow,
                format = { pct(it) },
                height = 240.dp,
                showLabel = { it % 6 == 0 },
                caption = { h -> "${fmtHour(h)}–${fmtHour((h + 1) % 24)}: ${pct(s.stepsByHour[h] / total)} of your steps" },
            )
            Gap(18)
            val morning = (5..11).sumOf { s.stepsByHour[it] } / total
            val evening = (17..22).sumOf { s.stepsByHour[it] } / total
            Tiles(
                Triple("Mornings (5–12)", pct(morning), null),
                Triple("Evenings (5–11 PM)", pct(evening), null),
            )
        }
    }

    cards += CardSpec("week") {
        val wd = DayOfWeek.entries
        val best = wd.maxBy { s.weekdayAvg[it] ?: 0 }
        val worst = wd.minBy { s.weekdayAvg[it] ?: 0 }
        CardFrame(bg(0xFF0A1F3A, 0xFF040A14), label) {
            Kicker("Your week")
            Gap(4)
            Headline("${best.getDisplayName(JTextStyle.FULL, Locale.getDefault())}s are your day", 26.sp)
            Gap(4)
            Body("${worst.getDisplayName(JTextStyle.FULL, Locale.getDefault())}s are the quietest. Weekdays ${fmtInt(m.weekdayAvg)} vs weekends ${fmtInt(m.weekendAvg)} steps.")
            Gap(14)
            BarChart(
                values = wd.map { (s.weekdayAvg[it] ?: 0).toDouble() },
                labels = wd.map { it.getDisplayName(JTextStyle.SHORT, Locale.getDefault()) },
                color = Blue,
                format = { fmtInt(it.toLong()) + "/day" },
                height = 150.dp,
            )
            Gap(16)
            Text("When you move, by day and hour", color = InkDim, fontSize = 12.sp)
            Gap(6)
            WeekHourHeatmap(m.stepsByWeekdayHour, Blue)
        }
    }

    cards += CardSpec("typical") {
        CardFrame(bg(0xFF0E2B12, 0xFF051007), label) {
            Kicker("How your days stack up")
            Gap(4)
            Headline("Consistency score: ${m.consistency}/100", 26.sp)
            Gap(4)
            Body(
                when {
                    m.consistency >= 65 -> "Your days are remarkably alike."
                    m.consistency >= 40 -> "Some big days, some quiet ones — a healthy mix."
                    else -> "Feast or famine: your days swing a lot."
                }
            )
            Gap(16)
            val dist = m.stepsDistribution
            BarChart(
                values = dist.map { it.second.toDouble() },
                labels = dist.map { it.first },
                color = Green,
                format = { "${it.toInt()} days" },
                height = 230.dp,
                caption = { i -> "${dist[i].first} steps: ${dist[i].second} days" },
            )
            Gap(16)
            m.stickiness?.let {
                Body("Momentum: after a ${fmtCompact(s.goalSteps)} day, you hit it again the next day ${pct(it)} of the time (vs ${pct(m.baselineGoalRate)} on any day).", Ink)
            }
        }
    }

    if (s.walkCount > 0) cards += CardSpec("walks") {
        val buckets = s.walkDurationBuckets
        CardFrame(bg(0xFF35140A, 0xFF120603), label) {
            Kicker("Your walks")
            Gap(4)
            Headline("${s.walkCount} walks, ${fmtDuration(s.walkMinutes)} in total", 26.sp)
            Gap(4)
            Body("How long each walk lasted (minutes).")
            Gap(12)
            BarChart(
                values = buckets.map { it.second.toDouble() },
                labels = buckets.map { it.first },
                color = Orange,
                format = { "${it.toInt()} walks" },
                height = 190.dp,
                caption = { i -> "${buckets[i].first} min: ${buckets[i].second} walks" },
            )
            Gap(10)
            s.longestWalk?.let {
                StatRow("Longest · ${it.start.atZone(java.time.ZoneId.systemDefault()).toLocalDate().pretty()}", fmtDuration(it.minutes), Orange)
            }
            m.farthestWalk?.let { StatRow("Farthest", km(it.distanceM / 1000), Orange) }
            m.fastestWalk?.let { StatRow("Fastest pace", fmtPace(it.minutes / (it.distanceM / 1000)), Orange) }
            m.walkStepShare?.let { StatRow("Steps from recorded walks", pct(it), Orange) }
        }
    }

    s.hotspot?.let { h ->
        cards += CardSpec("hub") {
            CardFrame(bg(0xFF07121F, 0xFF020509), label) {
                Kicker("Your walking hub")
                Gap(4)
                Headline(placeName ?: "Your favourite 5 km", 26.sp)
                Gap(4)
                Body("${h.walksInArea} of your ${h.walksWithRoutes} mapped walks happened within ${h.radiusKm.toInt()} km of here. Brighter = walked more often.")
                Gap(12)
                RouteHeatmap(h, Orange)
                Gap(10)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Tile("Places explored", fmtInt(m.explorerCells.toLong()), "1 km squares")
                    Tile("Farthest from hub", m.farthestFromHubKm?.let { km(it) } ?: "—")
                }
            }
        }
    }

    cards += CardSpec("summary") {
        CardFrame(bg(0xFF1A1037, 0xFF07060F), label) {
            Kicker("Your $label Wrapped")
            Gap(6)
            Hero(m.persona.name, Violet, 40.sp)
            Gap(4)
            Body(m.persona.blurb, Ink)
            Gap(18)
            YearStrip(s.days)
            Gap(18)
            Tiles(
                Triple("Steps", fmtCompact(s.totalSteps), null),
                Triple("Distance", km(s.totalDistanceKm), null),
                Triple("Avg / day", fmtInt(s.avgSteps), null),
                Triple("Best day", s.bestDay?.let { fmtInt(it.steps) } ?: "—", s.bestDay?.date?.pretty()),
                Triple("Top month", s.months.maxByOrNull { it.avgSteps }?.month?.month?.getDisplayName(JTextStyle.FULL, Locale.getDefault()) ?: "—", null),
                Triple("Peak hour", fmtHour(s.peakHour), s.rhythm),
            )
            Spacer(Modifier.weight(1f))
            Text("Made on-device with FitWrapped", color = InkDim, fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
    }
    return cards
}
