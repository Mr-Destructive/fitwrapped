package dev.fitwrapped

import android.content.Context
import android.location.Geocoder
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.absoluteValue

/** Every card is laid out at this size, then scaled to fit. Exported images keep this shape. */
val CARD_W = 360.dp
val CARD_H = 640.dp

@Composable
fun WrappedScreen(stats: WrappedStats, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var placeName by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(stats.hotspot) {
        stats.hotspot?.let { placeName = reverseGeocode(context, it.center) }
    }
    val cards = remember(stats, placeName) { buildCards(stats, placeName) }
    val pager = rememberPagerState { cards.size }
    var exporting by remember { mutableStateOf(false) }

    if (exporting) {
        BackHandler { exporting = false }
        ExportScreen(stats, cards[pager.currentPage], cards.last()) { exporting = false }
        return
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF050509)).safeDrawingPadding()) {
        // Story progress
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            cards.indices.forEach { i ->
                val target = if (i <= pager.currentPage) 1f else 0f
                val fill by animateFloatAsState(target, tween(300), label = "seg")
                Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(Color(0x33FFFFFF))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(fill).background(Ink))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Wordmark(22.dp, 15.sp)
            Spacer(Modifier.width(8.dp))
            Text(stats.range.label, color = InkDim, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("Done", color = InkDim) }
        }

        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), beyondViewportPageCount = 1) { page ->
            BoxWithConstraints(
                Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)
                    // Stories-style taps: left third goes back, the rest goes forward.
                    .pointerInput(Unit) {
                        detectTapGestures { o ->
                            scope.launch {
                                val next = if (o.x < size.width / 3) page - 1 else page + 1
                                if (next in cards.indices) pager.animateScrollToPage(next)
                            }
                        }
                    }
                    .graphicsLayer {
                        // Subtle depth while swiping.
                        val offset = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue
                        val f = 1f - offset.coerceIn(0f, 1f)
                        scaleX = lerp(0.92f, 1f, f); scaleY = scaleX
                        alpha = lerp(0.5f, 1f, f)
                    },
                contentAlignment = Alignment.Center,
            ) {
                val scale = minOf(maxWidth / CARD_W, maxHeight / CARD_H)
                Box(
                    Modifier.requiredSize(CARD_W, CARD_H)
                        .graphicsLayer { scaleX = scale; scaleY = scale }
                        .clip(RoundedCornerShape(20.dp))
                ) {
                    Reveal(active = pager.currentPage == page) { cards[page].content() }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("${pager.currentPage + 1} / ${cards.size}", color = InkDim, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            Button(
                onClick = { exporting = true },
                colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Color.Black),
                modifier = Modifier.height(46.dp),
            ) { Text("Share", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

/** Neighbourhood name for the hub. Uses the system geocoder; returns null if offline or unknown. */
private suspend fun reverseGeocode(context: Context, p: GeoPoint): String? = runCatching {
    if (!Geocoder.isPresent()) return null
    val geocoder = Geocoder(context)
    val address = if (Build.VERSION.SDK_INT >= 33) {
        suspendCancellableCoroutine { cont ->
            geocoder.getFromLocation(p.lat, p.lon, 1, object : Geocoder.GeocodeListener {
                override fun onGeocode(addresses: MutableList<android.location.Address>) { cont.resume(addresses.firstOrNull()) }
                override fun onError(errorMessage: String?) { cont.resume(null) }
            })
        }
    } else withContext(Dispatchers.IO) {
        @Suppress("DEPRECATION")
        geocoder.getFromLocation(p.lat, p.lon, 1)?.firstOrNull()
    }
    listOfNotNull(address?.subLocality, address?.locality).distinct().joinToString(", ").ifEmpty { null }
}.getOrNull()
