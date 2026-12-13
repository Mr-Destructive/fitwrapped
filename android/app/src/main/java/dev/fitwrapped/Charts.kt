package dev.fitwrapped

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle as JTextStyle
import java.util.Locale
import kotlin.math.cos

// Text inks (never the series colour) and recessive chart ink.
val Ink = Color(0xFFF5F7FB)
val InkDim = Color(0xFFAEB6C8)
val Rule = Color(0x33FFFFFF)

// GitHub-style sequential green ramp for dark surfaces: empty, then 4 levels.
val GridEmpty = Color(0x1FFFFFFF)
val GridRamp = listOf(Color(0xFF0E4429), Color(0xFF006D32), Color(0xFF26A641), Color(0xFF39D353))

private val axisStyle = TextStyle(color = InkDim, fontSize = 10.sp)
private val valueStyle = TextStyle(color = Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)

/**
 * Single-series bar chart. The [highlight] bar is drawn in full colour, the rest dimmed.
 * Press and hold a bar to show its value in the caption line.
 */
@Composable
fun BarChart(
    values: List<Double>,
    labels: List<String>,
    color: Color,
    format: (Double) -> String,
    modifier: Modifier = Modifier,
    height: Dp = 180.dp,
    highlight: Int? = values.indices.maxByOrNull { values[it] },
    showLabel: (Int) -> Boolean = { true },
    caption: (Int) -> String = { "${labels[it]}: ${format(values[it])}" },
) {
    var selected by remember(values) { mutableStateOf<Int?>(null) }
    val tm = rememberTextMeasurer()
    val reveal = LocalReveal.current
    val focus = selected ?: highlight
    Column(modifier) {
        Text(
            focus?.let { caption(it) } ?: " ",
            color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        )
        Canvas(
            Modifier.fillMaxWidth().height(height).pointerInput(values) {
                // Press and hold to inspect (drag to scrub). Plain taps fall through to story navigation.
                fun pick(x: Float) {
                    val slot = size.width / values.size.coerceAtLeast(1)
                    selected = (x / slot).toInt().coerceIn(0, values.lastIndex)
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val released = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation() }
                    if (released == null) {
                        pick(down.position.x)
                        while (true) {
                            val ev = awaitPointerEvent()
                            ev.changes.forEach { it.consume() }
                            val c = ev.changes.firstOrNull() ?: break
                            if (!c.pressed) break
                            pick(c.position.x)
                        }
                    }
                }
            }
        ) {
            if (values.isEmpty()) return@Canvas
            val labelH = 16.dp.toPx()
            val plotH = size.height - labelH
            val max = values.max().coerceAtLeast(1e-9)
            val slot = size.width / values.size
            val gap = 2.dp.toPx()
            val barW = (slot - gap).coerceAtLeast(1f)
            drawLine(Rule, Offset(0f, plotH), Offset(size.width, plotH), 1.dp.toPx())
            values.forEachIndexed { i, v ->
                val h = (v / max * (plotH - 4.dp.toPx())).toFloat() * reveal
                val x = i * slot + gap / 2
                if (h > 0f) roundedTopBar(x, plotH, barW, h, if (i == focus) color else color.copy(alpha = 0.42f))
                if (showLabel(i)) {
                    val l = tm.measure(labels[i], axisStyle)
                    drawText(l, topLeft = Offset(x + barW / 2 - l.size.width / 2, plotH + 3.dp.toPx()))
                }
            }
        }
    }
}

private fun DrawScope.roundedTopBar(x: Float, baseline: Float, w: Float, h: Float, c: Color) {
    val r = minOf(4.dp.toPx(), w / 2, h)
    val path = Path().apply {
        moveTo(x, baseline)
        lineTo(x, baseline - h + r)
        quadraticTo(x, baseline - h, x + r, baseline - h)
        lineTo(x + w - r, baseline - h)
        quadraticTo(x + w, baseline - h, x + w, baseline - h + r)
        lineTo(x + w, baseline)
        close()
    }
    drawPath(path, c)
}

/** A line with gaps where values are NaN; marks and labels the peak. */
@Composable
fun TrendLine(
    points: List<Pair<LocalDate, Double>>,
    color: Color,
    modifier: Modifier = Modifier,
    height: Dp = 170.dp,
) {
    val tm = rememberTextMeasurer()
    val reveal = LocalReveal.current
    Canvas(modifier.fillMaxWidth().height(height)) {
        val valid = points.filter { !it.second.isNaN() }
        if (valid.size < 2) return@Canvas
        val labelH = 16.dp.toPx()
        val topPad = 18.dp.toPx()
        val plotH = size.height - labelH - topPad
        val max = valid.maxOf { it.second }
        val min = 0.0
        fun x(i: Int) = i * size.width / (points.size - 1).coerceAtLeast(1)
        fun y(v: Double) = (topPad + plotH - (v - min) / (max - min).coerceAtLeast(1.0) * plotH).toFloat()
        drawLine(Rule, Offset(0f, topPad + plotH), Offset(size.width, topPad + plotH), 1.dp.toPx())
        val path = Path()
        var pen = false
        val shown = (points.size * reveal).toInt()
        points.forEachIndexed { i, (_, v) ->
            if (i > shown) return@forEachIndexed
            if (v.isNaN()) { pen = false; return@forEachIndexed }
            if (pen) path.lineTo(x(i), y(v)) else path.moveTo(x(i), y(v))
            pen = true
        }
        drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val peakIdx = points.indices.filter { !points[it].second.isNaN() }.maxBy { points[it].second }
        val px = x(peakIdx); val py = y(points[peakIdx].second)
        if (reveal >= 0.999f) drawCircle(Color(0xFF0B0F1A), 6.dp.toPx(), Offset(px, py))
        if (reveal >= 0.999f) drawCircle(color, 4.dp.toPx(), Offset(px, py))
        val l = tm.measure("${fmtInt(points[peakIdx].second.toLong())}/day", valueStyle)
        if (reveal >= 0.999f) drawText(l, topLeft = Offset((px - l.size.width / 2).coerceIn(0f, size.width - l.size.width), py - l.size.height - 6.dp.toPx()))
        // Month ticks
        var lastMonth = -1
        points.forEachIndexed { i, (d, _) ->
            if (d.dayOfMonth == 1 || i == 0) {
                if (d.monthValue == lastMonth) return@forEachIndexed
                lastMonth = d.monthValue
                val t = tm.measure(d.month.getDisplayName(JTextStyle.NARROW, Locale.getDefault()), axisStyle)
                drawText(t, topLeft = Offset((x(i)).coerceAtMost(size.width - t.size.width), topPad + plotH + 3.dp.toPx()))
            }
        }
    }
}

/** Level 0 = no data, 1–4 by quartile of tracked days. */
fun levelFor(steps: Long, hasData: Boolean, q: LongArray): Int = when {
    !hasData -> 0
    steps <= q[0] -> 1
    steps <= q[1] -> 2
    steps <= q[2] -> 3
    else -> 4
}

fun quartiles(days: List<DayStat>): LongArray {
    val s = days.filter { it.hasData }.map { it.steps }.sorted()
    if (s.isEmpty()) return longArrayOf(0, 0, 0)
    return longArrayOf(s[s.size / 4], s[s.size / 2], s[(s.size * 3) / 4])
}

fun levelColor(level: Int) = if (level == 0) GridEmpty else GridRamp[level - 1]

/** Twelve mini month calendars, one square per day, GitHub colours. */
@Composable
fun MonthCalendars(days: List<DayStat>, modifier: Modifier = Modifier, columns: Int = 3) {
    val tm = rememberTextMeasurer()
    val q = remember(days) { quartiles(days) }
    val byMonth = remember(days) { days.groupBy { YearMonth.from(it.date) }.toSortedMap() }
    val rows = (byMonth.size + columns - 1) / columns
    val reveal = LocalReveal.current
    val total = days.size.coerceAtLeast(1)
    Canvas(modifier.fillMaxWidth().aspectRatio(columns / (rows * 0.98f))) {
        val cellGap = 2.dp.toPx()
        val blockW = size.width / columns
        val blockH = size.height / rows
        val labelH = 14.dp.toPx()
        val cell = minOf((blockW - 10.dp.toPx()) / 7f, (blockH - labelH - 6.dp.toPx()) / 6f)
        byMonth.entries.forEachIndexed { mi, (ym, ds) ->
            val ox = (mi % columns) * blockW
            val oy = (mi / columns) * blockH
            val name = tm.measure(ym.month.getDisplayName(JTextStyle.SHORT, Locale.getDefault()), axisStyle)
            drawText(name, topLeft = Offset(ox, oy))
            val firstDow = ym.atDay(1).dayOfWeek.value - 1 // Monday = 0
            for (d in ds) {
                if (java.time.temporal.ChronoUnit.DAYS.between(days.first().date, d.date).toFloat() / total > reveal * 1.05f) continue
                val idx = firstDow + d.date.dayOfMonth - 1
                val col = idx % 7; val row = idx / 7
                drawRoundRect(
                    levelColor(levelFor(d.steps, d.hasData, q)),
                    topLeft = Offset(ox + col * cell, oy + labelH + row * cell),
                    size = Size(cell - cellGap, cell - cellGap),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                )
            }
        }
    }
}

/** Classic GitHub strip: weeks as columns, Monday→Sunday rows. */
@Composable
fun YearStrip(days: List<DayStat>, modifier: Modifier = Modifier) {
    val q = remember(days) { quartiles(days) }
    val weeks = ((days.firstOrNull()?.date?.dayOfWeek?.value ?: 1) - 1 + days.size + 6) / 7
    val reveal = LocalReveal.current
    Canvas(modifier.fillMaxWidth().aspectRatio(weeks / 7f)) {
        val cell = size.width / weeks
        val gap = (cell * 0.18f).coerceAtLeast(1f)
        val offset = (days.firstOrNull()?.date?.dayOfWeek?.value ?: 1) - 1
        days.forEachIndexed { i, d ->
            if (i.toFloat() / days.size > reveal * 1.05f) return@forEachIndexed
            val idx = offset + i
            drawRoundRect(
                levelColor(levelFor(d.steps, d.hasData, q)),
                topLeft = Offset((idx / 7) * cell, (idx % 7) * cell),
                size = Size(cell - gap, cell - gap),
                cornerRadius = CornerRadius(cell * 0.2f),
            )
        }
    }
}

/** 7 × 24 grid of steps by weekday and hour; single hue, alpha by magnitude. */
@Composable
fun WeekHourHeatmap(matrix: Array<LongArray>, color: Color, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer()
    val max = remember(matrix) { matrix.maxOf { it.max() }.coerceAtLeast(1) }
    val reveal = LocalReveal.current
    Canvas(modifier.fillMaxWidth().aspectRatio(24f / 9f)) {
        val labelW = 16.dp.toPx()
        val labelH = 14.dp.toPx()
        val cell = minOf((size.width - labelW) / 24f, (size.height - labelH) / 7f)
        val gap = 2.dp.toPx()
        val names = DayOfWeek.entries.map { it.getDisplayName(JTextStyle.NARROW, Locale.getDefault()) }
        for (d in 0 until 7) {
            val t = tm.measure(names[d], axisStyle)
            drawText(t, topLeft = Offset(0f, d * cell + (cell - t.size.height) / 2))
            for (h in 0 until 24) {
                val v = matrix[d][h].toFloat() / max * reveal
                drawRoundRect(
                    if (v <= 0f) GridEmpty else color.copy(alpha = 0.12f + 0.88f * v),
                    topLeft = Offset(labelW + h * cell, d * cell),
                    size = Size(cell - gap, cell - gap),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                )
            }
        }
        for (h in listOf(0, 6, 12, 18)) {
            val t = tm.measure(fmtHour(h), axisStyle)
            drawText(t, topLeft = Offset(labelW + h * cell, 7 * cell + 2.dp.toPx()))
        }
    }
}

/**
 * Offline "glow" heatmap of routes inside the hotspot radius: where lines overlap,
 * they add up and get brighter. No map tiles, so nothing is fetched from the internet.
 */
@Composable
fun RouteHeatmap(hotspot: Hotspot, color: Color, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer()
    val reveal = LocalReveal.current
    Canvas(modifier.fillMaxWidth().aspectRatio(1f)) {
        val c = hotspot.center
        val kmPerLon = 111.32 * cos(Math.toRadians(c.lat))
        val scale = size.minDimension / 2f / hotspot.radiusKm.toFloat()
        val mid = Offset(size.width / 2, size.height / 2)
        fun p(g: GeoPoint) = Offset(
            mid.x + ((g.lon - c.lon) * kmPerLon).toFloat() * scale,
            mid.y - ((g.lat - c.lat) * 110.57).toFloat() * scale,
        )
        drawCircle(
            Brush.radialGradient(listOf(color.copy(alpha = 0.10f), Color.Transparent), mid, size.minDimension / 2),
            size.minDimension / 2, mid,
        )
        // Rings every km, recessive.
        for (km in 1..hotspot.radiusKm.toInt()) {
            drawCircle(Rule.copy(alpha = if (km == hotspot.radiusKm.toInt()) 0.5f else 0.12f), km * scale, mid,
                style = Stroke(1.dp.toPx(), pathEffect = if (km == hotspot.radiusKm.toInt()) PathEffect.dashPathEffect(floatArrayOf(8f, 8f)) else null))
        }
        // Glow pass (additive), then crisp pass.
        for (route in hotspot.routes.take((hotspot.routes.size * reveal).toInt())) {
            val path = Path().apply {
                route.forEachIndexed { i, g -> val o = p(g); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }
            }
            drawPath(path, color.copy(alpha = 0.10f), style = Stroke(7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = BlendMode.Plus)
            drawPath(path, color.copy(alpha = 0.55f), style = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = BlendMode.Plus)
        }
        // 1 km scale bar.
        val barY = size.height - 10.dp.toPx()
        drawLine(Ink, Offset(8.dp.toPx(), barY), Offset(8.dp.toPx() + scale, barY), 2.dp.toPx())
        val t = tm.measure("1 km", axisStyle)
        drawText(t, topLeft = Offset(8.dp.toPx(), barY - t.size.height - 2.dp.toPx()))
        val r = tm.measure("${hotspot.radiusKm.toInt()} km", axisStyle)
        drawText(r, topLeft = Offset(mid.x - r.size.width / 2, mid.y - hotspot.radiusKm.toFloat() * scale + 2.dp.toPx()))
    }
}

