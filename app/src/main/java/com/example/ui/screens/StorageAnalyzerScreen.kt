package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.engine.DeviceFileEntry
import com.example.core.engine.LibrarySection
import com.example.core.engine.StorageAnalysisReport
import com.example.ui.components.CxTopBar
import com.example.ui.components.bounceClick
import com.example.ui.components.formatBytes
import com.example.ui.theme.AlertRose
import com.example.ui.theme.CxTileAmber
import com.example.ui.theme.CxTileCobalt
import com.example.ui.theme.CxTileIndigo
import com.example.ui.theme.CxTileOrange
import com.example.ui.theme.CxTileSlate
import com.example.ui.theme.CxTileTeal
import com.example.ui.theme.SignalAmber

/**
 * CX File Explorer-style Storage Analyzer screen:
 * real device storage totals, category breakdown bars, large files list (>5 MB),
 * and one-tap ByteLab cache cleanup.
 */
@Composable
fun StorageAnalyzerScreen(
    report: StorageAnalysisReport,
    isLoading: Boolean,
    fileSizeUnit: String,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onGrantAllFilesAccess: () -> Unit,
    onOpenLibrary: (LibrarySection) -> Unit,
    onOpenFile: (DeviceFileEntry) -> Unit,
    onCleanCache: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("storage_analyzer_root")
    ) {
        CxTopBar(
            title = "Storage Analyzer",
            onBack = onBack,
            actions = {
                IconButton(onClick = onRefresh, modifier = Modifier.testTag("analyze_refresh_button")) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Rescan storage", tint = MaterialTheme.colorScheme.onSurface)
                }
            }
        )

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator()
                    Text("Analyzing files & storage…", style = MaterialTheme.typography.bodyMedium)
                }
            }
            return@Column
        }

        val usedFraction = if (report.totalBytes > 0L) {
            (report.usedBytes.toFloat() / report.totalBytes.toFloat()).coerceIn(0f, 1f)
        } else 0f

        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("storage_analyzer_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!report.hasAllFilesAccess) {
                item(key = "access_banner") {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SignalAmber.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.Security, contentDescription = null, tint = SignalAmber, modifier = Modifier.size(18.dp))
                                Text(
                                    text = "Enable All Files Access for full analysis",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = "Without All Files Access, Android hides most non-app files in Downloads, Documents, and media folders.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(onClick = onGrantAllFilesAccess, modifier = Modifier.height(48.dp)) {
                                Text("Grant All Files Access")
                            }
                        }
                    }
                }
            }

            item(key = "summary_card") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Internal Storage",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${(usedFraction * 100).toInt()}% used",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        LinearProgressIndicator(
                            progress = { usedFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(6.dp)),
                            color = if (usedFraction > 0.88f) AlertRose else MaterialTheme.colorScheme.primary
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                text = "Used: ${formatBytes(report.usedBytes, fileSizeUnit)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Free: ${formatBytes(report.freeBytes, fileSizeUnit)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item(key = "cache_card") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(CxTileTeal.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.CleaningServices, contentDescription = null, tint = CxTileTeal)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("ByteLab Cache & Temp", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Cache: ${formatBytes(report.cacheBytes, fileSizeUnit)} • Workspaces: ${formatBytes(report.workspaceBytes, fileSizeUnit)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(
                            onClick = onCleanCache,
                            modifier = Modifier.height(48.dp).testTag("analyze_clean_cache_button")
                        ) {
                            Text("Clean")
                        }
                    }
                }
            }

            item(key = "cat_header") {
                Text(
                    text = "Categories",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            val totalScanned = report.categories.sumOf { it.bytes }.coerceAtLeast(1L)
            items(report.categories, key = { it.label }) { stat ->
                val (icon, tint, section) = categoryMeta(stat.colorKey)
                val frac = (stat.bytes.toFloat() / totalScanned.toFloat()).coerceIn(0f, 1f)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .bounceClick(pressedScale = 0.97f) {
                            if (section != null) onOpenLibrary(section)
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(tint.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${stat.label} (${stat.fileCount})",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = formatBytes(stat.bytes, fileSizeUnit),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            LinearProgressIndicator(
                                progress = { frac },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = tint,
                                trackColor = tint.copy(alpha = 0.15f)
                            )
                        }
                    }
                }
            }

            if (report.tempFiles.isNotEmpty()) {
                val tempTotal = report.tempFiles.sumOf { it.sizeBytes }
                item(key = "temp_header") {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = null,
                                tint = SignalAmber,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Temporary & Junk Files (${report.tempFiles.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = formatBytes(tempTotal, fileSizeUnit),
                            style = MaterialTheme.typography.labelMedium,
                            color = SignalAmber,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                items(report.tempFiles, key = { "temp_${it.id}" }) { file ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .bounceClick(pressedScale = 0.97f) { onOpenFile(file) }
                            .testTag("storage_temp_${file.name}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = null,
                                tint = SignalAmber,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = file.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = file.subtitleHint ?: file.extension.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                            Text(
                                text = formatBytes(file.sizeBytes, fileSizeUnit),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }

            if (report.duplicateGroups.isNotEmpty()) {
                val reclaimable = report.duplicateGroups.sumOf { it.reclaimableBytes }
                item(key = "dup_header") {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FileCopy,
                                contentDescription = null,
                                tint = CxTileIndigo,
                                modifier = Modifier.size(18.dp)
                            )
                            val groupLabel = if (report.duplicateGroups.size == 1) "1 group" else "${report.duplicateGroups.size} groups"
                            Text(
                                text = "Duplicate Files ($groupLabel)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = "${formatBytes(reclaimable, fileSizeUnit)} extra",
                            style = MaterialTheme.typography.labelMedium,
                            color = CxTileIndigo,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                items(report.duplicateGroups, key = { "dup_${it.label}_${it.sizeBytes}" }) { group ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("storage_dup_${group.label}")
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${group.label} (${group.files.size}×)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "${formatBytes(group.reclaimableBytes, fileSizeUnit)} extra",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AlertRose,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            group.files.forEach { f ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .bounceClick(pressedScale = 0.98f) { onOpenFile(f) }
                                        .padding(vertical = 8.dp, horizontal = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FolderOpen,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = f.localPath ?: f.subtitleHint ?: f.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = formatBytes(f.sizeBytes, fileSizeUnit),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (report.tempFiles.isNotEmpty()) {
                val tempTotal = report.tempFiles.sumOf { it.sizeBytes }
                item(key = "temp_header") {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = null,
                                tint = SignalAmber,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Temporary & Junk Files (${report.tempFiles.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = formatBytes(tempTotal, fileSizeUnit),
                            style = MaterialTheme.typography.labelMedium,
                            color = SignalAmber,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                items(report.tempFiles, key = { "temp_${it.id}" }) { file ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .bounceClick(pressedScale = 0.97f) { onOpenFile(file) }
                            .testTag("storage_temp_${file.name}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = null,
                                tint = SignalAmber,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = file.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = file.subtitleHint ?: file.extension.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                            Text(
                                text = formatBytes(file.sizeBytes, fileSizeUnit),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }

            if (report.duplicateGroups.isNotEmpty()) {
                val reclaimable = report.duplicateGroups.sumOf { it.reclaimableBytes }
                item(key = "dup_header") {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FileCopy,
                                contentDescription = null,
                                tint = CxTileIndigo,
                                modifier = Modifier.size(18.dp)
                            )
                            val groupLabel = if (report.duplicateGroups.size == 1) "1 group" else "${report.duplicateGroups.size} groups"
                            Text(
                                text = "Duplicate Files ($groupLabel)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = "${formatBytes(reclaimable, fileSizeUnit)} extra",
                            style = MaterialTheme.typography.labelMedium,
                            color = CxTileIndigo,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                items(report.duplicateGroups, key = { "dup_${it.label}_${it.sizeBytes}" }) { group ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("storage_dup_${group.label}")
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${group.label} (${group.files.size}×)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "${formatBytes(group.reclaimableBytes, fileSizeUnit)} extra",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AlertRose,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            group.files.forEach { f ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .bounceClick(pressedScale = 0.98f) { onOpenFile(f) }
                                        .padding(vertical = 8.dp, horizontal = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FolderOpen,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = f.localPath ?: f.subtitleHint ?: f.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = formatBytes(f.sizeBytes, fileSizeUnit),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (report.largeFiles.isNotEmpty()) {
                item(key = "large_header") {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Large Files (≥ 5 MB)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                items(report.largeFiles, key = { it.id }) { file ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .bounceClick(pressedScale = 0.97f) { onOpenFile(file) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = file.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = file.subtitleHint ?: file.extension.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                            Text(
                                text = formatBytes(file.sizeBytes, fileSizeUnit),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = AlertRose
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
}

private fun categoryMeta(key: String): Triple<ImageVector, Color, LibrarySection?> = when (key) {
    "rose" -> Triple(Icons.Rounded.Videocam, AlertRose, LibrarySection.VIDEOS)
    "teal" -> Triple(Icons.Rounded.Image, CxTileTeal, LibrarySection.IMAGES)
    "orange" -> Triple(Icons.Rounded.AudioFile, CxTileOrange, LibrarySection.AUDIO)
    "amber" -> Triple(Icons.Rounded.Android, CxTileAmber, LibrarySection.APKS)
    "indigo" -> Triple(Icons.Rounded.Archive, CxTileIndigo, null)
    "cobalt" -> Triple(Icons.Rounded.Description, CxTileCobalt, LibrarySection.DOCUMENTS)
    else -> Triple(Icons.Rounded.FolderOpen, CxTileSlate, LibrarySection.RECENT)
}
