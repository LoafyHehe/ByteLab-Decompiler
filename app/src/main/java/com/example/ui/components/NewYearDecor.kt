package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

private data class ConfettiFlake(
    val xFraction: Float,
    val yOffset: Float,
    val widthDp: Float,
    val heightDp: Float,
    val speed: Float,
    val swayDp: Float,
    val phase: Float,
    val spinDeg: Float,
    val color: Color,
    val alpha: Float,
    val isCircle: Boolean
)

/**
 * Subtle New Year gold & champagne confetti overlay (#1).
 * Purely visual (zero pointerInput) so touches and clicks pass straight through.
 */
@Composable
fun NewYearConfettiOverlay(
    enabled: Boolean,
    darkTheme: Boolean,
    modifier: Modifier = Modifier,
    count: Int = 34
) {
    if (!enabled) return
    val particles = remember(count, darkTheme) {
        val palette = if (darkTheme) {
            listOf(
                Color(0xFFFDE68A),
                Color(0xFFF59E0B),
                Color(0xFFFEF3C7),
                Color(0xFFE5E7EB),
                Color(0xFFD4AF37)
            )
        } else {
            listOf(
                Color(0xFFD97706),
                Color(0xFFF59E0B),
                Color(0xFFB45309),
                Color(0xFF9CA3AF),
                Color(0xFFCA8A04)
            )
        }
        List(count) { i ->
            val h1 = ((i * 79 + 13) % 1000) / 1000f
            val h2 = ((i * 191 + 37) % 1000) / 1000f
            val h3 = ((i * 307 + 11) % 1000) / 1000f
            val h4 = ((i * 463 + 71) % 1000) / 1000f
            ConfettiFlake(
                xFraction = h1,
                yOffset = h2,
                widthDp = 2.5f + h3 * 3.8f,
                heightDp = 1.6f + h4 * 2.2f,
                speed = 0.45f + h4 * 0.55f,
                swayDp = 8f + h3 * 14f,
                phase = h1 * 6.28f,
                spinDeg = h3 * 360f,
                color = palette[i % palette.size],
                alpha = if (darkTheme) (0.35f + h4 * 0.35f) else (0.32f + h4 * 0.30f),
                isCircle = (i % 3 == 0)
            )
        }
    }

    val tick by rememberInfiniteTransition(label = "new_year_confetti").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 15_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ny_tick"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        for (p in particles) {
            val yf = (p.yOffset + tick * p.speed) % 1f
            val sway = sin((yf * 2f * PI + p.phase).toDouble()).toFloat() * p.swayDp.dp.toPx()
            val x = (p.xFraction * w + sway).coerceIn(0f, w)
            val y = yf * (h + 24f) - 12f
            val col = p.color.copy(alpha = p.alpha)
            if (p.isCircle) {
                drawCircle(color = col, radius = (p.widthDp * 0.45f).dp.toPx(), center = Offset(x, y))
            } else {
                val deg = p.spinDeg + tick * 360f * p.speed
                rotate(degrees = deg, pivot = Offset(x, y)) {
                    drawRect(
                        color = col,
                        topLeft = Offset(x - p.widthDp.dp.toPx() / 2f, y - p.heightDp.dp.toPx() / 2f),
                        size = Size(p.widthDp.dp.toPx(), p.heightDp.dp.toPx())
                    )
                }
            }
        }
    }
}
