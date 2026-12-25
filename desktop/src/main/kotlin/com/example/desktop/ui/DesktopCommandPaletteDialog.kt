package com.example.desktop.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

data class DesktopCommandPaletteAction(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: String,
    val icon: ImageVector = Icons.Rounded.Bolt,
    val onTrigger: () -> Unit
)

@Composable
fun DesktopCommandPaletteDialog(
    recentProjects: List<RecentDesktopProject>,
    pinnedProjectIds: Set<String>,
    recentFiles: List<String>,
    toolActions: List<DesktopCommandPaletteAction>,
    onSelectProject: (RecentDesktopProject) -> Unit,
    onOpenSymbolSearch: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }

    val allEntries = remember(recentProjects, pinnedProjectIds, recentFiles, toolActions) {
        val list = ArrayList<DesktopCommandPaletteAction>()
        recentProjects.filter { it.projectId in pinnedProjectIds }.forEach { proj ->
            list.add(
                DesktopCommandPaletteAction(
                    id = "pin_${proj.projectId}",
                    title = proj.displayName,
                    subtitle = "Pinned Workspace • ${proj.primaryFramework}",
                    category = "Pinned",
                    icon = Icons.Rounded.PushPin,
                    onTrigger = {
                        onDismiss()
                        onSelectProject(proj)
                    }
                )
            )
        }
        list.addAll(toolActions)
        recentProjects.filterNot { it.projectId in pinnedProjectIds }.take(8).forEach { proj ->
            list.add(
                DesktopCommandPaletteAction(
                    id = "proj_${proj.projectId}",
                    title = proj.displayName,
                    subtitle = "${proj.primaryFramework} • ${proj.classCount} items",
                    category = "Workspace",
                    icon = Icons.Rounded.Folder,
                    onTrigger = {
                        onDismiss()
                        onSelectProject(proj)
                    }
                )
            )
        }
        recentFiles.take(6).forEachIndexed { idx, label ->
            list.add(
                DesktopCommandPaletteAction(
                    id = "recent_$idx",
                    title = label.substringBefore(" ("),
                    subtitle = label,
                    category = "Recent File",
                    icon = Icons.Rounded.History,
                    onTrigger = {
                        onDismiss()
                        onOpenSymbolSearch(label.substringBefore(" (").substringBefore('.'))
                    }
                )
            )
        }
        list
    }

    val filtered = remember(allEntries, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) allEntries
        else allEntries.filter {
            it.title.lowercase().contains(q) ||
                it.subtitle.lowercase().contains(q) ||
                it.category.lowercase().contains(q)
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Command Palette", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Ctrl+K / Ctrl+P to toggle • Esc to close", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Jump to tool, workspace, recent file, or search symbol…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (query.trim().length >= 2) {
                        item(key = "sym_jump") {
                            DesktopPaletteRow(
                                entry = DesktopCommandPaletteAction(
                                    id = "sym_jump",
                                    title = "Search symbols for \"${query.trim()}\"",
                                    subtitle = "Search active workspace classes, methods, and strings",
                                    category = "Symbol Search",
                                    icon = Icons.Rounded.Search,
                                    onTrigger = {
                                        val q = query.trim()
                                        onDismiss()
                                        onOpenSymbolSearch(q)
                                    }
                                )
                            )
                        }
                    }
                    items(filtered, key = { it.id }) { entry ->
                        DesktopPaletteRow(entry = entry)
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopPaletteRow(entry: DesktopCommandPaletteAction) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { entry.onTrigger() },
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(entry.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(entry.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(entry.subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
            ) {
                Text(
                    text = entry.category,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}
