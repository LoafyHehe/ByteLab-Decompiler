package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.data.ProjectEntity
import com.example.ui.components.FrameworkBadge
import com.example.ui.components.ProvenanceBadge
import com.example.ui.components.formatBytes
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.KotlinViolet
import com.example.ui.theme.ProvenanceEmerald
import com.example.ui.theme.SignalAmber
import com.example.ui.viewmodel.ExplorerFilter

@Composable
fun ExplorerScreen(
    activeProject: ProjectEntity?,
    currentFolderPath: String,
    activeFilter: ExplorerFilter,
    nodes: List<ReconstructedNode>,
    isLoading: Boolean,
    isExporting: Boolean,
    exportProgressText: String,
    onFilterSelected: (ExplorerFilter) -> Unit,
    onFolderClick: (String) -> Unit,
    onNavigateUp: () -> Boolean,
    onFileClick: (ReconstructedNode) -> Unit,
    onExportZipClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(enabled = currentFolderPath.isNotEmpty() && activeFilter == ExplorerFilter.ALL) {
        onNavigateUp()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(10.dp))

        if (activeProject == null) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Folder,
                        contentDescription = null,
                        tint = ElectricCyan.copy(alpha = 0.7f),
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.empty_explorer_tip),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            return
        }

        // Workspace header + streaming ZIP export button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = activeProject.displayName,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FrameworkBadge(activeProject.primaryFramework)
                    Text(
                        text = "${activeProject.classCount} cls • ${activeProject.nativeLibCount} .so",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            OutlinedButton(
                onClick = onExportZipClick,
                enabled = !isExporting,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("export_zip_button"),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Rounded.Archive, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Export", maxLines = 1)
            }
        }

        if (isExporting) {
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                text = exportProgressText,
                style = MaterialTheme.typography.labelSmall,
                color = ElectricCyan,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Filter Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ExplorerFilter.entries.forEach { filter ->
                FilterChip(
                    selected = activeFilter == filter,
                    onClick = { onFilterSelected(filter) },
                    label = { Text(filter.label, style = MaterialTheme.typography.labelMedium) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = ElectricCyan
                    ),
                    modifier = Modifier.testTag("explorer_filter_${filter.name.lowercase()}")
                )
            }
        }

        // Breadcrumb bar
        if (activeFilter == ExplorerFilter.ALL) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (currentFolderPath.isNotEmpty()) {
                    IconButton(
                        onClick = { onNavigateUp() },
                        modifier = Modifier.testTag("explorer_up_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Navigate up",
                            tint = ElectricCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Text(
                    text = if (currentFolderPath.isEmpty()) "/ (reconstructed root)" else "/$currentFolderPath",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (isLoading) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp))
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(nodes, key = { it.virtualPath }) { node ->
                    ExplorerNodeRow(
                        node = node,
                        onClick = {
                            if (node.kind == NodeKind.FOLDER) onFolderClick(node.virtualPath)
                            else onFileClick(node)
                        }
                    )
                }
                if (nodes.isEmpty()) {
                    item(key = "empty_filter") {
                        Text(
                            text = "No entries match this filter.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExplorerNodeRow(
    node: ReconstructedNode,
    onClick: () -> Unit
) {
    val icon = when (node.kind) {
        NodeKind.FOLDER -> Icons.Rounded.Folder
        NodeKind.DEX_CLASS -> Icons.Rounded.Code
        NodeKind.MANIFEST, NodeKind.RESOURCE_XML -> Icons.Rounded.Description
        NodeKind.NATIVE_LIB -> Icons.Rounded.Memory
        NodeKind.GRADLE_META, NodeKind.UNITY_META -> Icons.Rounded.DataObject
        NodeKind.RESOURCE_TABLE -> Icons.Rounded.Security
        else -> Icons.AutoMirrored.Rounded.InsertDriveFile
    }
    val tint = when (node.kind) {
        NodeKind.FOLDER -> SignalAmber
        NodeKind.DEX_CLASS -> if (node.summary.contains("@Metadata")) KotlinViolet else ElectricCyan
        NodeKind.NATIVE_LIB -> MaterialTheme.colorScheme.error
        NodeKind.SCRIPT_SOURCE, NodeKind.ASSET -> ProvenanceEmerald
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("node_row_${node.displayName}")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = node.kind.label,
                tint = tint,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (node.kind != NodeKind.FOLDER) {
                        ProvenanceBadge(node.provenance)
                        Text(
                            text = formatBytes(node.sizeBytes),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "Directory",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (node.summary.isNotBlank() && node.kind != NodeKind.FOLDER) {
                    Text(
                        text = node.summary,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }
    }
}
