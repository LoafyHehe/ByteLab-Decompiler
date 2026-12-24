package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.engine.MemorySnapshot
import com.example.core.engine.MemoryTier
import com.example.core.engine.SourceProvenance
import com.example.core.updater.GitHubReleaseInfo
import com.example.core.updater.UpdateCheckState
import com.example.ui.theme.AlertRose
import com.example.ui.theme.AlertRoseContainer
import com.example.ui.theme.CxFolderYellow
import com.example.ui.theme.CxIndigo
import com.example.ui.theme.CxIndigoSoft
import com.example.ui.theme.CxTileCobalt
import com.example.ui.theme.CxTileCrimson
import com.example.ui.theme.CxTilePurple
import com.example.ui.theme.CxTileTeal
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElectricCyanContainer
import com.example.ui.theme.KotlinViolet
import com.example.ui.theme.KotlinVioletContainer
import com.example.ui.theme.LightAmberContainer
import com.example.ui.theme.LightEmeraldContainer
import com.example.ui.theme.LightRoseContainer
import com.example.ui.theme.LightSkyContainer
import com.example.ui.theme.LightVioletContainer
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.ProvenanceEmerald
import com.example.ui.theme.ProvenanceEmeraldContainer
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalAmberContainer

/**
 * Tactile shrink-on-press and spring-bounce-on-release modifier for interactive tiles, cards, and rows.
 */
fun Modifier.bounceClick(
    enabled: Boolean = true,
    pressedScale: Float = 0.93f,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "bounce_click_scale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            enabled = enabled,
            onClick = onClick
        )
}

/**
 * Provides a shared [MutableInteractionSource] and spring-animated scale for Material buttons/chips.
 */
@Composable
fun rememberBounceInteraction(pressedScale: Float = 0.94f): Pair<MutableInteractionSource, Float> {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "bounce_interaction_scale"
    )
    return interactionSource to scale
}

@Composable
fun provenanceAccent(provenance: SourceProvenance): Pair<Color, Color> {
    val dark = LocalIsDarkTheme.current
    return when (provenance) {
        SourceProvenance.ORIGINAL_SOURCE ->
            ProvenanceEmerald to if (dark) ProvenanceEmeraldContainer else LightEmeraldContainer
        SourceProvenance.DECOMPILED_REPRESENTATION ->
            SignalAmber to if (dark) SignalAmberContainer else LightAmberContainer
        SourceProvenance.RECONSTRUCTED_METADATA ->
            ElectricCyan to if (dark) ElectricCyanContainer else LightSkyContainer
        SourceProvenance.GENERATED_APPROXIMATION ->
            AlertRose to if (dark) AlertRoseContainer else LightRoseContainer
    }
}

/**
 * CX-style translucent layered wave transition separating the cyan hero header from white content.
 */
@Composable
fun CxHeaderWave(
    surfaceColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxWidth().height(34.dp)) {
        val w = size.width
        val h = size.height

        // Subtle back translucent wave
        val backPath = Path().apply {
            moveTo(0f, h * 0.55f)
            cubicTo(w * 0.25f, h * 0.05f, w * 0.60f, h * 0.95f, w, h * 0.22f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(backPath, color = surfaceColor.copy(alpha = 0.55f))

        // Mid translucent wave
        val midPath = Path().apply {
            moveTo(0f, h * 0.80f)
            cubicTo(w * 0.28f, h * 0.35f, w * 0.68f, h * 1.02f, w, h * 0.08f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(midPath, color = surfaceColor.copy(alpha = 0.72f))

        // Solid foreground wave merging into the tab strip
        val frontPath = Path().apply {
            moveTo(0f, h * 0.86f)
            cubicTo(w * 0.30f, h * 0.45f, w * 0.72f, h * 1.05f, w, h * 0.20f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(frontPath, color = surfaceColor)
    }
}

/**
 * CX-style thin circular progress donut used inside the cyan hero header.
 */
@Composable
fun CxStorageRing(
    fraction: Float,
    centerHeadline: String,
    centerTitle: String,
    centerSubtitle: String,
    modifier: Modifier = Modifier,
    ringSize: Dp = 148.dp,
    strokeWidth: Dp = 4.dp
) {
    val clamped = fraction.coerceIn(0f, 1f)
    val animatedFraction by animateFloatAsState(
        targetValue = clamped,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessLow),
        label = "ring_progress"
    )
    Box(
        modifier = modifier.size(ringSize),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = strokeWidth.toPx()
            val inset = strokePx / 2f + 2f
            val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
            val topLeft = Offset(inset, inset)
            // Soft outer ring track
            drawArc(
                color = Color.White.copy(alpha = 0.38f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx * 0.9f, cap = StrokeCap.Round)
            )
            // Crisp white progress arc starting at top (12 o'clock)
            drawArc(
                color = Color.White,
                startAngle = -90f,
                sweepAngle = animatedFraction * 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 16.dp)
        ) {
            Text(
                text = centerHeadline,
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Text(
                text = centerTitle,
                color = Color.White.copy(alpha = 0.95f),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = centerSubtitle,
                color = Color.White.copy(alpha = 0.88f),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * Iconic CX File Explorer circular colored action tile for the 3-column home grid.
 */
@Composable
fun CxCircleActionTile(
    label: String,
    icon: ImageVector,
    circleColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .bounceClick(pressedScale = 0.90f, onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(circleColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(28.dp)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * Iconic CX warm golden-yellow flat rounded folder glyph with an optional tiny white center icon.
 */
@Composable
fun CxFolderIcon(
    modifier: Modifier = Modifier,
    glyph: ImageVector? = null,
    folderColor: Color = CxFolderYellow,
    iconSize: Dp = 42.dp
) {
    Box(
        modifier = modifier.size(iconSize),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val tabTop = h * 0.14f
            val bodyTop = h * 0.25f
            val bodyBottom = h * 0.88f
            val radius = w * 0.08f

            // Folder back tab
            val tabPath = Path().apply {
                moveTo(w * 0.06f, bodyTop + radius)
                lineTo(w * 0.06f, tabTop + radius)
                quadraticTo(w * 0.06f, tabTop, w * 0.06f + radius, tabTop)
                lineTo(w * 0.36f, tabTop)
                lineTo(w * 0.45f, bodyTop)
                lineTo(w * 0.94f - radius, bodyTop)
                quadraticTo(w * 0.94f, bodyTop, w * 0.94f, bodyTop + radius)
                lineTo(w * 0.94f, bodyTop + h * 0.1f)
                lineTo(w * 0.06f, bodyTop + h * 0.1f)
                close()
            }
            drawPath(tabPath, color = folderColor.copy(alpha = 0.92f))

            // Folder front body
            drawRoundRect(
                color = folderColor,
                topLeft = Offset(w * 0.06f, bodyTop),
                size = Size(w * 0.88f, bodyBottom - bodyTop),
                cornerRadius = CornerRadius(radius, radius)
            )
        }
        if (glyph != null) {
            Icon(
                imageVector = glyph,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier
                    .padding(top = iconSize * 0.13f)
                    .size(iconSize * 0.42f)
            )
        }
    }
}

/**
 * CX-style crisp flat top bar used on secondary screens (Explorer, Search, Settings, Corpus).
 */
@Composable
fun CxTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    titleContent: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Column(modifier = modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("cx_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Box(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                if (titleContent != null) {
                    titleContent()
                } else {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            actions()
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    }
}

@Composable
fun ProvenanceBadge(
    provenance: SourceProvenance,
    modifier: Modifier = Modifier
) {
    val (fg, bg) = provenanceAccent(provenance)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = bg,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(fg)
            )
            Text(
                text = provenance.shortLabel,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
fun FrameworkBadge(
    label: String,
    modifier: Modifier = Modifier
) {
    val dark = LocalIsDarkTheme.current
    val color = when {
        label.contains("Compose", ignoreCase = true) -> if (dark) KotlinViolet else CxTilePurple
        label.contains("Kotlin", ignoreCase = true) -> CxIndigo
        label.contains("Flutter", ignoreCase = true) -> Color(0xFF0284C7)
        label.contains("Unity", ignoreCase = true) -> SignalAmber
        label.contains("Godot", ignoreCase = true) -> CxTileTeal
        label.contains("React", ignoreCase = true) -> CxTileCobalt
        label.contains("Native", ignoreCase = true) -> CxTileCrimson
        else -> MaterialTheme.colorScheme.primary
    }
    val container = when {
        dark -> MaterialTheme.colorScheme.surfaceContainerHighest
        label.contains("Compose", ignoreCase = true) -> LightVioletContainer
        label.contains("Kotlin", ignoreCase = true) -> CxIndigoSoft
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = container,
        border = BorderStroke(1.dp, color.copy(alpha = 0.3f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun MemoryGaugeStrip(
    snapshot: MemorySnapshot,
    modifier: Modifier = Modifier
) {
    val tierColor = when (snapshot.tier) {
        MemoryTier.NORMAL -> ProvenanceEmerald
        MemoryTier.CONSTRAINED -> SignalAmber
        MemoryTier.CRITICAL -> AlertRose
    }
    val fraction = (snapshot.jvmUsedMb.toFloat() / snapshot.jvmMaxMb.toFloat()).coerceIn(0.02f, 1f)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(tierColor)
                    )
                    Text(
                        text = snapshot.tier.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = tierColor,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "${snapshot.jvmUsedMb} / ${snapshot.jvmMaxMb} MB heap • ${snapshot.maxConcurrency}x",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = tierColor,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "PSS: ${snapshot.totalPssMb} MB (native ${snapshot.nativePssMb} / dalvik ${snapshot.dalvikPssMb})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "LRU: ${snapshot.cacheUsedKb}/${snapshot.cacheLimitKb} KB • System free: ${snapshot.systemAvailableMb}/${snapshot.systemTotalMb} MB",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun MetricPill(
    label: String,
    value: String,
    accent: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = accent,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        trailing?.invoke()
    }
}

fun formatBytes(bytes: Long, preferredUnit: String = "AUTO"): String {
    if (bytes <= 0L) return "—"
    return when (preferredUnit.uppercase()) {
        "KB" -> "%.1f KB".format(bytes / 1024.0)
        "MB" -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
        else -> when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
            else -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
        }
    }
}

/**
 * Branded ByteLab square logo mark using the refreshed v0.0.1 logo drawable.
 */
@Composable
fun ByteLabLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    cornerRadius: Dp = 10.dp
) {
    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(cornerRadius),
        color = Color(0xFF080706),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
    ) {
        Image(
            painter = painterResource(id = R.drawable.bytelab_logo_v2),
            contentDescription = stringResource(R.string.app_name),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}

/**
 * Non-blocking GitHub Release update notification banner + interactive changelog & verified download controls.
 */
@Composable
fun UpdateAvailableBanner(
    state: UpdateCheckState,
    onDownloadAndVerify: (GitHubReleaseInfo) -> Unit,
    onCancelDownload: () -> Unit,
    onDismiss: (String) -> Unit,
    onOpenReleasePage: (GitHubReleaseInfo) -> Unit,
    onExportVerifiedApk: (String, GitHubReleaseInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    var changelogTarget by remember { mutableStateOf<GitHubReleaseInfo?>(null) }

    changelogTarget?.let { rel ->
        ReleaseChangelogDialog(
            release = rel,
            onDismiss = { changelogTarget = null },
            onDownload = {
                changelogTarget = null
                onDownloadAndVerify(rel)
            },
            onOpenBrowser = {
                changelogTarget = null
                onOpenReleasePage(rel)
            }
        )
    }

    when (state) {
        is UpdateCheckState.UpdateAvailable -> {
            if (!state.isNewerThanDismissed) return
            val rel = state.release
            Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .testTag("update_available_banner"),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = "Update available",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Update ${rel.tagName} Available",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = rel.title.ifBlank { "New ByteLab release on GitHub" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { onDismiss(rel.tagName) },
                            modifier = Modifier.testTag("update_banner_dismiss")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss update notice",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { changelogTarget = rel },
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text("Changelog")
                        }
                        Button(
                            onClick = {
                                if (rel.apkAsset != null) onDownloadAndVerify(rel)
                                else onOpenReleasePage(rel)
                            },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("update_banner_download")
                        ) {
                            Icon(
                                imageVector = if (rel.apkAsset != null) Icons.Rounded.Download else Icons.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (rel.apkAsset != null) "Verify APK" else "GitHub")
                        }
                    }
                }
            }
        }
        is UpdateCheckState.Downloading -> {
            Surface(
                modifier = modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Downloading ${state.release.tagName} (${(state.fraction * 100).toInt()}%)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        TextButton(onClick = onCancelDownload) { Text("Cancel") }
                    }
                    LinearProgressIndicator(
                        progress = { state.fraction.coerceIn(0.02f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
                    )
                    Text(
                        text = "${formatBytes(state.bytesDownloaded)} / ${formatBytes(state.totalBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        is UpdateCheckState.Verifying -> {
            Surface(
                modifier = modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Verifying SHA-256 & APK signing certificate…",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(5.dp))
                }
            }
        }
        is UpdateCheckState.VerifiedReady -> {
            Surface(
                modifier = modifier.fillMaxWidth().testTag("update_verified_ready_card"),
                shape = RoundedCornerShape(16.dp),
                color = ProvenanceEmerald.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, ProvenanceEmerald.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = ProvenanceEmerald)
                        Text(
                            text = "${state.release.tagName} Verified (SHA-256 & Signature OK)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = ProvenanceEmerald
                        )
                    }
                    Text(
                        text = "Package ${state.verification.apkPackageName} • Code ${state.verification.apkVersionCode}. Save the verified APK or open the release page to apply the update.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { onExportVerifiedApk(state.stagedFilePath, state.release) },
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Save APK")
                        }
                        Button(
                            onClick = { onOpenReleasePage(state.release) },
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Open Release")
                        }
                    }
                }
            }
        }
        is UpdateCheckState.VerificationRejected -> {
            Surface(
                modifier = modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Update Rejected for Security",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            text = state.verification.failureReason ?: "Verification check failed.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
        }
        else -> Unit
    }
}

@Composable
fun ReleaseChangelogDialog(
    release: GitHubReleaseInfo,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    onOpenBrowser: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = {
            Text(
                text = "ByteLab ${release.tagName}",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (release.title.isNotBlank()) {
                    Text(
                        text = release.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (release.expectedSha256 != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            text = "SHA-256: ${release.expectedSha256.take(24)}…",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            color = ProvenanceEmerald
                        )
                    }
                }
                Text(
                    text = release.changelogBody.ifBlank { "No release notes provided in GitHub release body." },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(onClick = if (release.apkAsset != null) onDownload else onOpenBrowser) {
                Text(if (release.apkAsset != null) "Download & Verify" else "Open Release")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
