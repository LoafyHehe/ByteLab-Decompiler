package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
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

internal data class SnowTapBurst(
    val center: Offset,
    val createdAtMs: Long
)

/**
 * Shared state for #16 interactive snow deflection and tap sparkle bursts.
 * Attach [observeSnowInteractions] to the parent container wrapping screen content
 * so touch observation runs in the Initial pass without ever intercepting or blocking
 * clicks/scrolls on children underneath [ChristmasSnowOverlay].
 */
class SnowInteractionState {
    internal val bursts = mutableStateListOf<SnowTapBurst>()
    internal var activePointer by mutableStateOf<Offset?>(null)
    internal var clockMs by mutableLongStateOf(System.currentTimeMillis())

    val activeBurstCount: Int
        get() = bursts.size

    internal fun onPress(position: Offset) {
        activePointer = position
        val now = System.currentTimeMillis()
        clockMs = now
        bursts.add(SnowTapBurst(position, now))
        if (bursts.size > 8) bursts.removeAt(0)
    }

    internal fun onMove(position: Offset) {
        activePointer = position
    }

    internal fun onRelease() {
        activePointer = null
    }

    internal fun pruneExpired(nowMs: Long = System.currentTimeMillis()) {
        clockMs = nowMs
        bursts.removeAll { nowMs - it.createdAtMs > 620L }
    }
}

@Composable
fun rememberSnowInteractionState(): SnowInteractionState = remember { SnowInteractionState() }

/**
 * Observes press/move/release events in [PointerEventPass.Initial] without consuming them.
 * Must be placed on an ancestor container (never on a sibling overlay drawn on top of content)
 * so all buttons, cards, and scroll views receive normal pointer input.
 */
fun Modifier.observeSnowInteractions(
    state: SnowInteractionState,
    enabled: Boolean,
    hapticFeedback: HapticFeedback? = null,
    hapticEnabled: Boolean = false
): Modifier {
    if (!enabled) return this
    return this.pointerInput(state, enabled, hapticFeedback, hapticEnabled) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pos = event.changes.firstOrNull()?.position
                when (event.type) {
                    PointerEventType.Press -> {
                        if (pos != null) {
                            state.onPress(pos)
                            if (hapticEnabled) {
                                hapticFeedback?.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    }
                    PointerEventType.Move -> {
                        if (pos != null) state.onMove(pos)
                    }
                    PointerEventType.Release, PointerEventType.Exit -> {
                        state.onRelease()
                    }
                }
            }
        }
    }
}

/**
 * Full-screen falling snowfall overlay inspired by the user's ByteLab holiday sketches.
 * Purely visual (no pointerInput modifier) so it can never block touches intended for
 * buttons or scrollable lists below. Pass [interactionState] wired via
 * [observeSnowInteractions] on the parent container for #16 tap sparkles & deflection.
 */
@Composable
fun ChristmasSnowOverlay(
    enabled: Boolean,
    darkTheme: Boolean,
    modifier: Modifier = Modifier,
    flakeCount: Int = 58,
    interactionState: SnowInteractionState? = null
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

    val state = interactionState ?: rememberSnowInteractionState()

    LaunchedEffect(state, state.bursts.size) {
        while (state.bursts.isNotEmpty()) {
            state.pruneExpired(System.currentTimeMillis())
            if (state.bursts.isEmpty()) break
            delay(16L)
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
        val pushRadiusPx = 88.dp.toPx()

        for (p in particles) {
            val yFrac = (p.yOffset + tick * p.speedMultiplier) % 1f
            val sway = sin((yFrac * 2f * PI + p.swayPhase).toDouble()).toFloat() * p.swayAmplitudeDp.dp.toPx()
            var x = (p.xFraction * w + sway).coerceIn(0f, w)
            var y = yFrac * (h + 24f) - 12f

            // #16 Interactive deflection near recent tap/drag or active bursts
            val ptr = state.activePointer ?: state.bursts.lastOrNull()?.center
            if (ptr != null) {
                val dx = x - ptr.x
                val dy = y - ptr.y
                val dist = hypot(dx, dy)
                if (dist in 1f..pushRadiusPx) {
                    val push = ((pushRadiusPx - dist) / pushRadiusPx) * 20.dp.toPx()
                    x = (x + (dx / dist) * push).coerceIn(0f, w)
                    y = (y + (dy / dist) * push * 0.6f).coerceIn(0f, h)
                }
            }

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

        // #16 Tap Sparkle Bursts
        val now = state.clockMs
        for (burst in state.bursts) {
            val progress = ((now - burst.createdAtMs) / 600f).coerceIn(0f, 1f)
            val fade = (1f - progress)
            val ringRadius = (10.dp.toPx() + 36.dp.toPx() * progress)
            drawCircle(
                color = Color(0xFFBAE6FD).copy(alpha = fade * 0.50f),
                radius = ringRadius,
                center = burst.center,
                style = Stroke(width = 1.6.dp.toPx())
            )
            for (k in 0 until 8) {
                val angle = Math.toRadians(k * 45.0 + progress * 25.0)
                val dist = 6.dp.toPx() + 32.dp.toPx() * progress
                val sx = burst.center.x + (dist * cos(angle)).toFloat()
                val sy = burst.center.y + (dist * sin(angle)).toFloat()
                val sparkColor = if (k % 2 == 0) Color.White else Color(0xFF7DD3FC)
                drawCircle(
                    color = sparkColor.copy(alpha = fade * 0.92f),
                    radius = (2.6.dp.toPx() * fade).coerceAtLeast(0.8f),
                    center = Offset(sx, sy)
                )
            }
        }
    }
}

/**
 * Fluffy organic snow drift resting on top of Hero cards, floating docks, or circular FABs,
 * enhanced with frost sparkles (#16) along the accumulated snow ridge.
 */
@Composable
fun SnowCapOverlay(
    modifier: Modifier = Modifier,
    height: Dp = 20.dp,
    cornerLift: Dp = 10.dp,
    circleMode: Boolean = false
) {
    val sparklePulse by rememberInfiniteTransition(label = "snowcap_glint").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glint"
    )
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
            snowPath.moveTo(liftPx * 0.35f, h * 0.48f)
            snowPath.cubicTo(liftPx, -h * 0.05f, w * 0.24f, 0f, w * 0.50f, 0f)
            snowPath.cubicTo(w * 0.76f, 0f, w - liftPx, -h * 0.05f, w - liftPx * 0.35f, h * 0.48f)
            val bumps = 7
            val step = (w - liftPx * 0.7f) / bumps
            for (i in bumps - 1 downTo 0) {
                val xRight = liftPx * 0.35f + (i + 1) * step
                val xLeft = liftPx * 0.35f + i * step
                val midX = (xLeft + xRight) * 0.5f
                val sag = if (i % 2 == 0) h * 0.96f else basePeak + h * 0.22f
                snowPath.quadraticTo(midX, sag, xLeft, basePeak + (if (i % 3 == 0) 3.dp.toPx() else 0f))
            }
            snowPath.close()
        }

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

        // Subtle ice crystal glints along accumulated drift crest
        val glintCount = if (circleMode) 2 else 5
        for (g in 0 until glintCount) {
            val gx = w * (0.18f + (g + 0.5f) * (0.64f / glintCount))
            val gy = h * (0.28f + (g % 2) * 0.14f)
            val alpha = 0.25f + 0.65f * kotlin.math.abs(sin((sparklePulse + g * 0.29f) * PI)).toFloat()
            drawCircle(
                color = Color(0xFFBAE6FD).copy(alpha = alpha),
                radius = 1.6.dp.toPx(),
                center = Offset(gx, gy)
            )
        }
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
                quadraticTo((x0 + x1) * 0.5f, h * 0.65f, x1, 4.dp.toPx())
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
                size = Size(3.2.dp.toPx(), 2.5.dp.toPx())
            )
            drawRoundRect(
                color = rawColor.copy(alpha = 0.65f + glowAlpha * 0.35f),
                topLeft = Offset(x - 2.6.dp.toPx(), y + 0.8.dp.toPx()),
                size = Size(5.2.dp.toPx(), 6.8.dp.toPx()),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            )
        }
    }
}

/**
 * Crisp drawn 6-point snowflake accent icon for seasonal badges.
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

/**
 * #17 Animated Candy-Cane Progress Bar for analysis & downloads while Christmas mode is active.
 */
@Composable
fun FestiveCandyCaneProgressBar(
    progress: Float?,
    modifier: Modifier = Modifier,
    height: Dp = 8.dp
) {
    val shift by rememberInfiniteTransition(label = "candy_cane").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "candy_shift"
    )
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(50))
            .background(trackColor)
    ) {
        val fillFrac = (progress ?: 0.45f).coerceIn(0.05f, 1f)
        val offsetFrac = if (progress == null) (shift * 0.55f) else 0f
        Canvas(
            modifier = Modifier
                .fillMaxSize()
        ) {
            val barW = size.width * fillFrac
            val startX = if (progress == null) (size.width - barW) * (shift) else 0f
            val stripeW = 10.dp.toPx()
            val step = stripeW * 2f
            val scrollPx = shift * step
            // Clip to filled region manually via bar bounds
            val endX = (startX + barW).coerceAtMost(size.width)
            drawRoundRect(
                color = Color(0xFFD91418),
                topLeft = Offset(startX, 0f),
                size = Size((endX - startX).coerceAtLeast(0f), size.height),
                cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
            )
            var sx = startX - step + scrollPx
            while (sx < endX + size.height) {
                val p = Path().apply {
                    val x0 = sx.coerceIn(startX, endX)
                    val x1 = (sx + stripeW * 0.65f).coerceIn(startX, endX)
                    val x2 = (sx + stripeW * 0.65f - size.height * 0.55f).coerceIn(startX, endX)
                    val x3 = (sx - size.height * 0.55f).coerceIn(startX, endX)
                    moveTo(x0, 0f)
                    lineTo(x1, 0f)
                    lineTo(x2, size.height)
                    lineTo(x3, size.height)
                    close()
                }
                drawPath(p, color = Color.White.copy(alpha = 0.92f))
                sx += step
            }
        }
        val _unused = offsetFrac
    }
}

/**
 * #17 Frosted-glass festive status / risk pill badge shown during the holiday season.
 */
@Composable
fun FestiveRiskBadge(
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = accentColor.copy(alpha = 0.24f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.55f)),
        modifier = if (onClick != null) modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick) else modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            DrawnSnowflakeIcon(tint = Color.White, size = 10.dp)
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
