package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.FolderZip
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.engine.BatchAssetExtractor
import com.example.core.engine.BatchJobStatus
import com.example.core.engine.BatchQueueItem
import com.example.core.engine.GameAssetInspector
import com.example.ui.components.CxTopBar
import com.example.ui.components.formatBytes
import com.example.ui.theme.AlertRose
import com.example.ui.theme.ProvenanceEmerald

@Composable
fun GameAndBatchScreen(
    initialTab: Int = 0,
    activeProjectName: String?,
    assetCatalog: GameAssetInspector.GameAssetCatalog?,
    isInspectingAssets: Boolean,
    batchQueue: List<BatchQueueItem>,
    isBatchRunning: Boolean,
    onScanAssets: () -> Unit,
    onEnqueueMultipleFiles: () -> Unit,
    onClearCompletedBatch: () -> Unit,
    onOpenBatchResult: (String) -> Unit,
    onBack: () -> Unit,
    onBatchExtractAssets: ((BatchAssetExtractor.ExtractFilter) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }
    var tabIndex by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }

    LaunchedEffect(activeProjectName, tabIndex) {
        if (tabIndex == 0 && activeProjectName != null && assetCatalog == null && !isInspectingAssets) {
            onScanAssets()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("game_batch_screen")
    ) {
        CxTopBar(
            title = "Game Assets & Batch Queue",
            onBack = onBack
        )

        TabRow(selectedTabIndex = tabIndex) {
            Tab(
                selected = tabIndex == 0,
                onClick = { tabIndex = 0 },
                text = { Text("Game Asset Browser") },
                modifier = Modifier.testTag("tab_game_assets")
            )
            Tab(
                selected = tabIndex == 1,
                onClick = { tabIndex = 1 },
                text = { Text("Batch Queue (${batchQueue.size})") },
                modifier = Modifier.testTag("tab_batch_queue")
            )
        }

        if (isInspectingAssets || isBatchRunning) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (tabIndex == 0) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "game_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(assetCatalog?.engineLabel ?: activeProjectName ?: "Game Asset Browser", fontWeight = FontWeight.Bold)
                            Text(
                                if (assetCatalog != null) {
                                    "${assetCatalog.textureCount} textures • ${assetCatalog.audioCount} audio • ${assetCatalog.shaderCount} shaders • ${assetCatalog.bundleCount} bundles"
                                } else {
                                    "Inspect UnityFS, IL2CPP metadata, Godot .pck, textures, audio & shaders"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(onClick = onScanAssets, modifier = Modifier.height(48.dp)) {
                            Icon(Icons.Rounded.SportsEsports, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Scan")
                        }
                    }
                }
                if (onBatchExtractAssets != null && activeProjectName != null) {
                    item(key = "batch_asset_extractor") {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth().testTag("batch_asset_extractor_card")
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Rounded.FolderZip, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text("One-Tap Asset Extractor (Hex Verified)", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(onClick = { onBatchExtractAssets(BatchAssetExtractor.ExtractFilter.ALL_MEDIA) }, modifier = Modifier.weight(1f).height(48.dp).testTag("extract_all_media_btn")) {
                                        Text("All", maxLines = 1)
                                    }
                                    OutlinedButton(onClick = { onBatchExtractAssets(BatchAssetExtractor.ExtractFilter.IMAGES) }, modifier = Modifier.weight(1f).height(48.dp).testTag("extract_images_btn")) {
                                        Text("Images", maxLines = 1)
                                    }
                                    OutlinedButton(onClick = { onBatchExtractAssets(BatchAssetExtractor.ExtractFilter.AUDIO) }, modifier = Modifier.weight(1f).height(48.dp).testTag("extract_audio_btn")) {
                                        Text("Audio", maxLines = 1)
                                    }
                                    OutlinedButton(onClick = { onBatchExtractAssets(BatchAssetExtractor.ExtractFilter.VIDEOS) }, modifier = Modifier.weight(1f).height(48.dp).testTag("extract_videos_btn")) {
                                        Text("Video", maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
                items(assetCatalog?.entries.orEmpty(), key = { it.archivePath }) { asset ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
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
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "batch_controls") {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onEnqueueMultipleFiles,
                            modifier = Modifier.weight(1f).height(48.dp).testTag("batch_add_files_btn")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Add Files to Queue")
                        }
                        OutlinedButton(
                            onClick = onClearCompletedBatch,
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(Icons.Rounded.CleaningServices, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Clear Done")
                        }
                    }
                }

                if (batchQueue.isEmpty()) {
                    item(key = "batch_empty") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Queue multiple APK, IPA, DLL, EXE, WASM, or ZIP files to process them sequentially without overwhelming RAM.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(batchQueue, key = { it.id }) { item ->
                        val tint = when (item.status) {
                            BatchJobStatus.COMPLETED -> ProvenanceEmerald
                            BatchJobStatus.FAILED -> AlertRose
                            BatchJobStatus.RUNNING -> MaterialTheme.colorScheme.primary
                            BatchJobStatus.QUEUED -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(item.displayName, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(item.status.label, style = MaterialTheme.typography.labelSmall, color = tint, fontWeight = FontWeight.Bold)
                                }
                                LinearProgressIndicator(
                                    progress = { item.progress.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = item.errorMessage ?: item.stageNote,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (item.resultProjectId != null) {
                                        OutlinedButton(
                                            onClick = { onOpenBatchResult(item.resultProjectId) },
                                            modifier = Modifier.height(48.dp)
                                        ) {
                                            Text("Open")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
