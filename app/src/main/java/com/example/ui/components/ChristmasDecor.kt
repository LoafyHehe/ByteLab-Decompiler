package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class SnowflakeParticle(
    val xFraction: Float,
    val yOffset: Float,
    val radiusDp: Float,
    val speedMultiplier: Float,
    val swayAmplitudeDp: Float,
    val swayPhase: Float,
    val alpha: Float
)

/**
 * Full-screen falling snowfall overlay inspired by the user's ByteLab holiday sketches.
 * Non-interactive (purely visual Canvas overlay).
 */
@Composable
fun ChristmasSnowOverlay(
    enabled: Boolean,
    darkTheme: Boolean,
    modifier: Modifier = Modifier,
    flakeCount: Int = 58
) {
    if (!enabled) return
    val particles = remember(flakeCount) {
        List(flakeCount) { i ->
            val h1 = ((i * 73 + 19) % 1000) / 1000f
            val h2 = ((i * 197 + 41) % 1000) / 1000f
            val h3 = ((i * 313 + 7) % 1000) / 1000f
            val h4 = ((i * 449 + 83) % 1000) / 1000f
            SnowflakeParticle(
                xFraction = h1,
                yOffset = h2,
                radiusDp = 1.6f + h3 * 3.1f,
                speedMultiplier = 0.65f + h4 * 0.9f,
                swayAmplitudeDp = 6f + h3 * 12f,
                swayPhase = h1 * 6.28f,
                alpha = if (darkTheme) (0.55f + h4 * 0.40f) else (0.72f + h4 * 0.28f)
            )
        }
    }

    val transition = rememberInfiniteTransition(label = "christmas_snow")
    val tick by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "snow_tick"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val flakeColor = if (darkTheme) Color.White else Color(0xFFF8FBFF)
        val shadowTint = Color(0xFF94A3B8).copy(alpha = if (darkTheme) 0f else 0.30f)

        for (p in particles) {
            val yFrac = (p.yOffset + tick * p.speedMultiplier) % 1f
            val sway = sin((yFrac * 2f * PI + p.swayPhase).toDouble()).toFloat() * p.swayAmplitudeDp.dp.toPx()
            val x = (p.xFraction * w + sway).coerceIn(0f, w)
            val y = yFrac * (h + 24f) - 12f
            val r = p.radiusDp.dp.toPx()
            if (shadowTint.alpha > 0f) {
                drawCircle(color = shadowTint, radius = r + 0.7f, center = Offset(x, y + 0.8f))
            }
            drawCircle(
                color = flakeColor.copy(alpha = p.alpha),
                radius = r,
                center = Offset(x, y)
            )
        }
    }
}

/**
 * Fluffy organic snow drift resting on top of Hero cards, floating docks, or circular FABs,
 * matching the user's hand-drawn UI overlay.
 */
@Composable
fun SnowCapOverlay(
    modifier: Modifier = Modifier,
    height: Dp = 20.dp,
    cornerLift: Dp = 10.dp,
    circleMode: Boolean = false
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val shadowPath = Path()
        val snowPath = Path()

        if (circleMode) {
            val capY = h * 0.72f
            snowPath.moveTo(w * 0.14f, capY)
            snowPath.cubicTo(w * 0.18f, h * 0.12f, w * 0.82f, h * 0.12f, w * 0.86f, capY)
            snowPath.cubicTo(w * 0.74f, h * 0.96f, w * 0.62f, h * 0.62f, w * 0.50f, h * 0.88f)
            snowPath.cubicTo(w * 0.36f, h * 0.60f, w * 0.24f, h * 0.94f, w * 0.14f, capY)
            snowPath.close()
        } else {
            val liftPx = cornerLift.toPx().coerceAtMost(w * 0.15f)
            val basePeak = h * 0.56f
            // Top contour hugging the rounded top edge of the card/dock
            snowPath.moveTo(liftPx * 0.35f, h * 0.48f)
            snowPath.cubicTo(
                liftPx, -h * 0.05f,
                w * 0.24f, 0f,
                w * 0.50f, 0f
            )
            snowPath.cubicTo(
                w * 0.76f, 0f,
                w - liftPx, -h * 0.05f,
                w - liftPx * 0.35f, h * 0.48f
            )
            // Scalloped fluffy bottom drifts hanging down
            val bumps = 7
            val step = (w - liftPx * 0.7f) / bumps
            for (i in bumps - 1 downTo 0) {
                val xRight = liftPx * 0.35f + (i + 1) * step
                val xLeft = liftPx * 0.35f + i * step
                val midX = (xLeft + xRight) * 0.5f
                val sag = if (i % 2 == 0) h * 0.96f else basePeak + h * 0.22f
                snowPath.quadraticBezierTo(midX, sag, xLeft, basePeak + (if (i % 3 == 0) 3.dp.toPx() else 0f))
            }
            snowPath.close()
        }

        // Cool soft ice shadow underneath the snow drift
        shadowPath.addPath(snowPath, Offset(0f, 2.dp.toPx()))
        drawPath(
            path = shadowPath,
            color = Color(0xFF94A3B8).copy(alpha = 0.28f)
        )
        drawPath(
            path = snowPath,
            brush = Brush.verticalGradient(
                colors = listOf(Color.White, Color(0xFFF1F5F9))
            )
        )
    }
}

/**
 * Twinkling holiday string lights garland with red, emerald, amber gold, and frost cyan bulbs.
 */
@Composable
fun HolidayLightsGarland(
    enabled: Boolean,
    modifier: Modifier = Modifier,
    bulbCount: Int = 9
) {
    if (!enabled) return
    val transition = rememberInfiniteTransition(label = "holiday_lights")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "lights_pulse"
    )

    val bulbColors = remember {
        listOf(
            Color(0xFFEF4444), // Red
            Color(0xFF10B981), // Pine Emerald
            Color(0xFFFBBF24), // Warm Gold
            Color(0xFF38BDF8)  // Ice Blue
        )
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(24.dp)
    ) {
        val w = size.width
        val h = size.height
        val wirePath = Path().apply {
            moveTo(10.dp.toPx(), 4.dp.toPx())
            val segW = (w - 20.dp.toPx()) / 3f
            for (s in 0 until 3) {
                val x0 = 10.dp.toPx() + s * segW
                val x1 = x0 + segW
                quadraticBezierTo((x0 + x1) * 0.5f, h * 0.65f, x1, 4.dp.toPx())
            }
        }
        drawPath(
            path = wirePath,
            color = Color(0xFF14532D).copy(alpha = 0.72f),
            style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
        )

        val step = (w - 28.dp.toPx()) / (bulbCount - 1).coerceAtLeast(1)
        for (i in 0 until bulbCount) {
            val x = 14.dp.toPx() + i * step
            val phaseOffset = (i % 3) * 0.33f
            val sag = sin(((i.toFloat() / (bulbCount - 1).coerceAtLeast(1)) * 3.0 * PI)).toFloat()
            val y = 5.dp.toPx() + kotlin.math.abs(sag) * 7.dp.toPx()
            val rawColor = bulbColors[i % bulbColors.size]
            val glowAlpha = 0.35f + 0.65f * kotlin.math.abs(sin(((pulse + phaseOffset) * PI))).toFloat()

            drawCircle(
                color = rawColor.copy(alpha = glowAlpha * 0.35f),
                radius = 7.5.dp.toPx(),
                center = Offset(x, y + 3.dp.toPx())
            )
            drawRect(
                color = Color(0xFF1E293B),
                topLeft = Offset(x - 1.6.dp.toPx(), y - 1.5.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(3.2.dp.toPx(), 2.5.dp.toPx())
            )
            drawRoundRect(
                color = rawColor.copy(alpha = 0.65f + glowAlpha * 0.35f),
                topLeft = Offset(x - 2.6.dp.toPx(), y + 0.8.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(5.2.dp.toPx(), 6.8.dp.toPx()),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            )
        }
    }
}

/**
 * Crisp drawn 6-point snowflake + holly berry accent icon for seasonal badges.
 */
@Composable
fun DrawnSnowflakeIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val r = this.size.minDimension * 0.44f
        val stroke = 1.4.dp.toPx()
        for (k in 0 until 6) {
            val rad = Math.toRadians(k * 60.0)
            val ex = cx + (r * cos(rad)).toFloat()
            val ey = cy + (r * sin(rad)).toFloat()
            drawLine(tint, Offset(cx, cy), Offset(ex, ey), strokeWidth = stroke, cap = StrokeCap.Round)
        }
    }
}
