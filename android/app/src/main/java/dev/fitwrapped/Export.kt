package dev.fitwrapped

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Base64
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.format.TextStyle as JTextStyle
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import kotlin.math.roundToInt

const val WEB_VIEWER_URL = "https://mr-destructive.github.io/fitwrapped/"

/** An export style: a fixed design size and what to draw. */
class Flavour(val id: String, val name: String, val w: Dp, val h: Dp, val content: @Composable () -> Unit)

private fun story(id: String, name: String, c: @Composable () -> Unit) = Flavour(id, name, 360.dp, 640.dp, c)
private fun square(id: String, name: String, c: @Composable () -> Unit) = Flavour(id, name, 360.dp, 360.dp, c)

fun exportFlavours(s: WrappedStats, current: CardSpec, summary: CardSpec): List<Flavour> {
    val label = s.range.label
    val m = s.more
    return listOf(
        story("card", "This card") { current.content() },
        story("summary", "Summary") { summary.content() },
        story("calendar", "Calendar") {
            CardFrame(Brush.verticalGradient(listOf(Color(0xFF0D1117), Color(0xFF05080C))), label) {
                Kicker("$label in squares")
                Gap(6)
                Hero(fmtCompact(s.totalSteps), Green, 54.sp)
                Text("steps across ${s.trackedDays} days", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Gap(22)
                MonthCalendars(s.days)
            }
        },
        square("numbers", "Numbers") {
            SquareFrame(Color(0xFF1A1037), Color(0xFF07060F), label) {
                Text(m.persona.name, color = Violet, fontSize = 26.sp, fontWeight = FontWeight.Black)
                Gap(12)
                Tiles(
                    Triple("Steps", fmtCompact(s.totalSteps), null),
                    Triple("Distance", "${fmtInt(s.totalDistanceKm.roundToInt().toLong())} km", null),
                    Triple("Per day", fmtInt(s.avgSteps), null),
                    Triple("Best day", s.bestDay?.let { fmtInt(it.steps) } ?: "—", null),
                )
            }
        },
        square("strip", "Year strip") {
            SquareFrame(Color(0xFF0D1117), Color(0xFF05080C), label) {
                Hero(fmtCompact(s.totalSteps), Green, 46.sp)
                Text("steps in $label", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Gap(18)
                YearStrip(s.days)
                Gap(16)
                Text("${s.goalDays} days over ${fmtCompact(s.goalSteps)} · longest streak ${s.longestGoalStreak}", color = InkDim, fontSize = 13.sp)
            }
        },
        square("rhythm", "Rhythm") {
            SquareFrame(Color(0xFF2E2205), Color(0xFF100B02), label) {
                Text("${s.rhythm}, peaking at ${fmtHour(s.peakHour)}", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Black, lineHeight = 25.sp)
                Gap(10)
                val total = s.stepsByHour.sum().coerceAtLeast(1).toDouble()
                BarChart(
                    values = s.stepsByHour.map { it / total },
                    labels = (0 until 24).map { fmtHour(it) },
                    color = Yellow,
                    format = { "${(it * 100).roundToInt()}%" },
                    height = 150.dp,
                    showLabel = { it % 6 == 0 },
                    caption = { "" },
                )
            }
        },
    )
}

@Composable
private fun SquareFrame(top: Color, bottom: Color, label: String, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(top, bottom)))) {
        Column(Modifier.fillMaxSize().padding(24.dp)) {
            Wordmark(22.dp, 14.sp)
            Gap(18)
            content()
        }
        Text(label, color = InkDim, fontSize = 11.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp))
    }
}

@Composable
fun ExportScreen(stats: WrappedStats, current: CardSpec, summary: CardSpec, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(0) }
    val flavours = remember(stats, current) { exportFlavours(stats, current, summary) }
    val pager = rememberPagerState { flavours.size }
    val layers = remember { mutableStateMapOf<Int, GraphicsLayer>() }
    var busy by remember { mutableStateOf(false) }

    suspend fun bitmap(): Bitmap? = layers[pager.currentPage]?.toImageBitmap()?.asAndroidBitmap()

    Column(Modifier.fillMaxSize().background(Color(0xFF0A0A12)).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClose) { Text("Close", color = InkDim) }
            Spacer(Modifier.weight(1f))
            Text("Share", color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(64.dp))
        }
        Segmented(listOf("Image", "Web link"), tab) { tab = it }

        if (tab == 0) {
            HorizontalPager(
                pager,
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 40.dp),
                pageSpacing = 16.dp,
                beyondViewportPageCount = 1,
                flingBehavior = PagerDefaults.flingBehavior(pager),
            ) { page ->
                val f = flavours[page]
                BoxWithConstraints(Modifier.fillMaxSize().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                    val scale = minOf(maxWidth / f.w, maxHeight / f.h)
                    val layer = rememberGraphicsLayer()
                    layers[page] = layer
                    Box(
                        Modifier.requiredSize(f.w, f.h)
                            .graphicsLayer { scaleX = scale; scaleY = scale }
                            .clip(RoundedCornerShape(16.dp))
                            .drawWithContent {
                                layer.record { this@drawWithContent.drawContent() }
                                drawLayer(layer)
                            }
                    ) { f.content() }
                }
            }
            // Style chips
            val chipScroll = androidx.compose.foundation.rememberScrollState()
            androidx.compose.runtime.LaunchedEffect(pager.currentPage) {
                chipScroll.animateScrollTo((chipScroll.maxValue * pager.currentPage / (flavours.size - 1).coerceAtLeast(1)))
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(chipScroll).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                flavours.forEachIndexed { i, f ->
                    val on = i == pager.currentPage
                    Text(
                        f.name,
                        color = if (on) Color.Black else InkDim,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.padding(3.dp).clip(RoundedCornerShape(50))
                            .background(if (on) Ink else Color(0x1FFFFFFF))
                            .clickable { scope.launch { pager.animateScrollToPage(i) } }
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (Build.VERSION.SDK_INT >= 29) OutlinedButton(
                    enabled = !busy, modifier = Modifier.weight(1f).height(50.dp),
                    onClick = {
                        busy = true
                        scope.launch {
                            val ok = bitmap()?.let { saveToGallery(context, it, flavours[pager.currentPage].id) } ?: false
                            Toast.makeText(context, if (ok) "Saved to Pictures/FitWrapped" else "Couldn't save", Toast.LENGTH_SHORT).show()
                            busy = false
                        }
                    },
                ) { Text("Save", color = Ink) }
                Button(
                    enabled = !busy, modifier = Modifier.weight(1f).height(50.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Color.Black),
                    onClick = {
                        busy = true
                        scope.launch {
                            bitmap()?.let { shareImage(context, it, flavours[pager.currentPage].id) }
                            busy = false
                        }
                    },
                ) { Text("Share image", fontWeight = FontWeight.Bold) }
            }
        } else {
            WebLinkTab(stats)
        }
    }
}

@Composable
private fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()
            .clip(RoundedCornerShape(12.dp)).background(Color(0x1AFFFFFF)).padding(3.dp)
    ) {
        options.forEachIndexed { i, o ->
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                    .background(if (i == selected) Color(0x33FFFFFF) else Color.Transparent)
                    .clickable { onSelect(i) }.padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) { Text(o, color = if (i == selected) Ink else InkDim, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.WebLinkTab(stats: WrappedStats) {
    val context = LocalContext.current
    val link = remember(stats) { WEB_VIEWER_URL + "#" + encodePayload(stats) }
    Column(
        Modifier.weight(1f).fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Headline("Your Wrapped as a web page", 24.sp)
        Body("Anyone with the link can open your Wrapped in a browser — no app needed.")
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0x14FFFFFF)).padding(14.dp)
        ) {
            Text("How it stays private", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Gap(6)
            Body("Your stats are packed into the link itself, after the #. Browsers never send that part to any server, so nothing is uploaded or stored. Routes and locations are left out.")
        }
        Text(
            link, color = InkDim, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0x0FFFFFFF)).padding(12.dp),
        )
        Text("${link.length} characters", color = InkDim, fontSize = 11.sp)
    }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(modifier = Modifier.weight(1f).height(50.dp), onClick = {
                val cm = context.getSystemService(ClipboardManager::class.java)
                cm.setPrimaryClip(ClipData.newPlainText("FitWrapped link", link))
                if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
            }) { Text("Copy", color = Ink) }
            OutlinedButton(modifier = Modifier.weight(1f).height(50.dp), onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
                    .onFailure { Toast.makeText(context, "No browser found", Toast.LENGTH_SHORT).show() }
            }) { Text("Open", color = Ink) }
        }
        Button(
            modifier = Modifier.fillMaxWidth().height(50.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Color.Black),
            onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, "My ${stats.range.label} FitWrapped: $link")
                context.startActivity(Intent.createChooser(send, "Share link"))
            },
        ) { Text("Share link", fontWeight = FontWeight.Bold) }
    }
}

// ---------- Image output ----------

suspend fun shareImage(context: Context, bmp: Bitmap, name: String) {
    val file = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        File(dir, "fitwrapped-$name.png").also { f ->
            f.outputStream().use { bmp.copy(Bitmap.Config.ARGB_8888, false).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uri)
    context.startActivity(Intent.createChooser(send, "Share your Wrapped"))
}

private suspend fun saveToGallery(context: Context, bmp: Bitmap, name: String): Boolean = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT < 29) return@withContext false
    runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "fitwrapped-$name-${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/FitWrapped")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
        context.contentResolver.openOutputStream(uri)!!.use {
            bmp.copy(Bitmap.Config.ARGB_8888, false).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        true
    }.getOrDefault(false)
}

// ---------- Web link payload ----------

/**
 * Compact JSON of aggregates only (no routes, no locations), raw-deflated and base64url'd.
 * Decoded by docs/index.html. Bump "v" if the shape changes.
 */
fun encodePayload(s: WrappedStats): String {
    val m = s.more
    fun arr(xs: Iterable<Any?>) = JSONArray().apply { xs.forEach { put(it ?: JSONObject.NULL) } }
    fun r1(x: Double) = (x * 10).roundToInt() / 10.0
    val o = JSONObject().apply {
        put("v", 1)
        put("l", s.range.label)
        put("s", s.range.start.toString())
        put("d", arr(s.days.map { if (it.hasData) it.steps else -1 }))
        put("h", arr(s.stepsByHour.toList()))
        put("w", arr(java.time.DayOfWeek.entries.map { s.weekdayAvg[it] ?: 0 }))
        put("m", arr(s.months.map { arr(listOf(it.month.month.getDisplayName(JTextStyle.SHORT, Locale.ENGLISH), it.trackedDays, it.avgSteps)) }))
        put("k", arr(s.walkDurationBuckets.map { it.second }))
        put("x", arr(m.stepsDistribution.map { it.second }))
        put("t", JSONObject().apply {
            put("steps", s.totalSteps); put("km", r1(s.totalDistanceKm)); put("tracked", s.trackedDays); put("days", s.totalDays)
            put("walks", s.walkCount); put("walkMin", s.walkMinutes.roundToInt()); put("moveMin", s.movingMinutes.roundToInt())
            m.totalKcal?.let { put("kcal", it.roundToInt()) }
            put("avg", s.avgSteps); put("med", m.medianSteps); put("avgKm", r1(s.avgDistanceKm))
            s.paceMinPerKm?.let { put("pace", r1(it)) }; s.cadence?.let { put("cad", it.roundToInt()) }
            put("avgWalk", s.avgWalkMinutes.roundToInt())
            s.bestDay?.let { put("best", arr(listOf(it.date.toString(), it.steps))) }
            s.quietestDay?.let { put("quiet", arr(listOf(it.date.toString(), it.steps))) }
            s.bestWeekStart?.let { put("bestWeek", arr(listOf(it.toString(), s.bestWeekSteps))) }
            put("goal", s.goalSteps); put("goalDays", s.goalDays); put("goalStreak", s.longestGoalStreak); put("trackStreak", s.longestTrackedStreak)
            put("cons", m.consistency); put("persona", m.persona.name); put("blurb", m.persona.blurb)
            put("rhythm", s.rhythm); put("peakHour", s.peakHour); put("h1", s.firstHalfAvg); put("h2", s.secondHalfAvg)
            put("wdAvg", m.weekdayAvg); put("weAvg", m.weekendAvg)
            m.stickiness?.let { put("stick", r1(it * 100)) }; put("base", r1(m.baselineGoalRate * 100))
        })
    }
    val bytes = o.toString().toByteArray()
    val out = ByteArrayOutputStream()
    DeflaterOutputStream(out, Deflater(Deflater.BEST_COMPRESSION, true)).use { it.write(bytes) }
    return Base64.encodeToString(out.toByteArray(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
}
