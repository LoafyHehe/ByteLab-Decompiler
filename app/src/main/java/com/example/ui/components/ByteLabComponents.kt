package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.engine.MemorySnapshot
import com.example.core.engine.MemoryTier
import com.example.core.engine.SourceProvenance
import com.example.ui.theme.AlertRose
import com.example.ui.theme.AlertRoseContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElectricCyanContainer
import com.example.ui.theme.KotlinViolet
import com.example.ui.theme.KotlinVioletContainer
import com.example.ui.theme.ProvenanceEmerald
import com.example.ui.theme.ProvenanceEmeraldContainer
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalAmberContainer

@Composable
fun provenanceAccent(provenance: SourceProvenance): Pair<Color, Color> = when (provenance) {
    SourceProvenance.ORIGINAL_SOURCE -> ProvenanceEmerald to ProvenanceEmeraldContainer
    SourceProvenance.DECOMPILED_REPRESENTATION -> SignalAmber to SignalAmberContainer
    SourceProvenance.RECONSTRUCTED_METADATA -> ElectricCyan to ElectricCyanContainer
    SourceProvenance.GENERATED_APPROXIMATION -> AlertRose to AlertRoseContainer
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
        color = bg.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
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
                fontWeight = FontWeight.Bold,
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
    val color = when {
        label.contains("Compose", ignoreCase = true) -> KotlinViolet
        label.contains("Kotlin", ignoreCase = true) -> ElectricCyan
        label.contains("Flutter", ignoreCase = true) -> Color(0xFF38BDF8)
        label.contains("Unity", ignoreCase = true) -> SignalAmber
        label.contains("Godot", ignoreCase = true) -> ProvenanceEmerald
        label.contains("React", ignoreCase = true) -> Color(0xFF60A5FA)
        else -> MaterialTheme.colorScheme.secondary
    }
    val container = when {
        label.contains("Compose", ignoreCase = true) -> KotlinVioletContainer
        label.contains("Kotlin", ignoreCase = true) -> ElectricCyanContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = container,
        border = BorderStroke(1.dp, color.copy(alpha = 0.4f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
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
        Column(modifier = Modifier.padding(12.dp)) {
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
                    text = "${snapshot.jvmUsedMb} / ${snapshot.jvmMaxMb} MB heap • ${snapshot.maxConcurrency}x job",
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
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "PSS: ${"%.1f".format(snapshot.totalPssMb)} MB (nat ${"%.1f".format(snapshot.nativePssMb)} / dal ${"%.1f".format(snapshot.dalvikPssMb)})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "LRU: ${snapshot.cacheUsedKb}/${snapshot.cacheLimitKb} KB (${snapshot.cacheHits}H/${snapshot.cacheMisses}M)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Sys avail: ${snapshot.systemAvailableMb} MB / ${snapshot.systemTotalMb} MB",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                maxLines = 1
            )
        }
    }
}

@Composable
fun MetricPill(
    label: String,
    value: String,
    accent: Color = ElectricCyan,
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
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
        trailing?.invoke()
    }
}

fun formatBytes(bytes: Long): String = when {
    bytes <= 0L -> "—"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
}
