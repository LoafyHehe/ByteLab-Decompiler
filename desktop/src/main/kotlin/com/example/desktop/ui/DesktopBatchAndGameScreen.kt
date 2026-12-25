package com.example.desktop.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.engine.BatchJobStatus
import com.example.core.engine.BatchQueueItem
import com.example.core.engine.GameAssetInspector

@Composable
fun DesktopBatchAndGameScreen(
    initialTab: Int = 0,
    activeProjectName: String?,
    assetCatalog: GameAssetInspector.GameAssetCatalog?,
    isInspectingAssets: Boolean,
    batchQueue: List<BatchQueueItem>,
    isBatchRunning: Boolean,
    onScanAssets: () -> Unit,
    onEnqueueFiles: () -> Unit,
    onClearCompletedBatch: () -> Unit,
    onOpenBatchResult: (String) -> Unit,
    onBack: () -> Unit
) {
    var tabIndex by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }

    LaunchedEffect(activeProjectName, tabIndex) {
        if (tabIndex == 0 && activeProjectName != null && assetCatalog == null && !isInspectingAssets) {
            onScanAssets()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Game Asset Browser & Batch Queue", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "Inspect UnityFS, IL2CPP metadata & Godot .pck bundles, or queue multiple binaries sequentially.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(onClick = onBack) { Text("Back") }
        }

        TabRow(selectedTabIndex = tabIndex) {
            Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("Game Asset Browser") })
            Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("Batch Decompile Queue (${batchQueue.size})") })
        }

        if (isInspectingAssets || isBatchRunning) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (tabIndex == 0) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (assetCatalog != null) {
                        "${assetCatalog.engineLabel}: ${assetCatalog.textureCount} textures • ${assetCatalog.audioCount} audio • ${assetCatalog.shaderCount} shaders • ${assetCatalog.bundleCount} bundles"
                    } else {
                        activeProjectName ?: "Open a game APK/IPA/ZIP first"
                    },
                    fontWeight = FontWeight.SemiBold
                )
                Button(onClick = onScanAssets) {
                    Icon(Icons.Rounded.SportsEsports, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Scan Assets")
                }
            }
            LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(assetCatalog?.entries.orEmpty(), key = { it.archivePath }) { asset ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(asset.displayName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${asset.kind.label} • ${asset.previewDetail}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Text(asset.archivePath, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(formatBytes(asset.sizeBytes), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onEnqueueFiles) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Queue Multiple Files")
                }
                OutlinedButton(onClick = onClearCompletedBatch) {
                    Icon(Icons.Rounded.CleaningServices, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Clear Done")
                }
            }
            LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(batchQueue, key = { it.id }) { item ->
                    val tint = when (item.status) {
                        BatchJobStatus.COMPLETED -> ProvenanceEmerald
                        BatchJobStatus.FAILED -> AlertRose
                        BatchJobStatus.RUNNING -> MaterialTheme.colorScheme.primary
                        BatchJobStatus.QUEUED -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(item.displayName, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(item.status.label, style = MaterialTheme.typography.labelSmall, color = tint, fontWeight = FontWeight.Bold)
                            }
                            LinearProgressIndicator(progress = { item.progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(item.errorMessage ?: item.stageNote, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                                if (item.resultProjectId != null) {
                                    OutlinedButton(onClick = { onOpenBatchResult(item.resultProjectId) }) { Text("Open") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
