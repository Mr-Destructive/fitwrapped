package dev.fitwrapped

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val BrandStart = Color(0xFF7C5CFF)
val BrandEnd = Color(0xFFFF5C8A)

/** The app mark: a "W" drawn as a walking route on a gradient tile. Same geometry as the launcher icon. */
@Composable
fun LogoMark(size: Dp = 40.dp, tile: Boolean = true) {
    Canvas(Modifier.size(size)) {
        val s = this.size.width / 108f
        if (tile) {
            drawRoundRect(
                Brush.linearGradient(listOf(BrandStart, BrandEnd), Offset.Zero, Offset(this.size.width, this.size.height)),
                cornerRadius = CornerRadius(this.size.width * 0.28f),
            )
        }
        // Scale the 108-unit icon so the 66-unit safe zone fills the tile.
        val k = s * 108f / 66f
        val o = -21f * k
        fun p(x: Float, y: Float) = Offset(o + x * k, o + y * k)
        val path = Path().apply {
            p(33f, 42f).let { moveTo(it.x, it.y) }
            listOf(42.5f to 68f, 54f to 47f, 65.5f to 68f, 75f to 42f).forEach { (x, y) -> p(x, y).let { lineTo(it.x, it.y) } }
        }
        drawPath(path, Color.White, style = Stroke(7f * k, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(Color.White, 5.5f * k, p(33f, 42f))
        drawCircle(Color.White, 6f * k, p(75f, 36f), style = Stroke(3.2f * k))
    }
}

@Composable
fun Wordmark(logo: Dp = 28.dp, text: TextUnit = 18.sp) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        LogoMark(logo)
        Spacer(Modifier.width(10.dp))
        Text("FitWrapped", color = Ink, fontSize = text, fontWeight = FontWeight.Black, letterSpacing = (-0.3).sp)
    }
}

/**
 * 0→1 as a card comes into view. Numbers count up and charts grow with it.
 * Exports render with reveal = 1.
 */
val LocalReveal = compositionLocalOf { 1f }

@Composable
fun Reveal(active: Boolean, content: @Composable () -> Unit) {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (active) anim.animateTo(1f, tween(1100, easing = FastOutSlowInEasing))
    }
    CompositionLocalProvider(LocalReveal provides anim.value) { content() }
}

/** Ease a number in with the card's reveal. */
@Composable
fun countUp(value: Long): Long = (value * LocalReveal.current).toLong()

@Composable
fun countUp(value: Double): Double = value * LocalReveal.current
