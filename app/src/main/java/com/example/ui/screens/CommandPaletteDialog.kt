package com.example.ui.screens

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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.ProjectEntity

data class CommandPaletteEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: String,
    val icon: ImageVector = Icons.Rounded.Bolt,
    val onTrigger: () -> Unit
)

@Composable
fun CommandPaletteDialog(
    projects: List<ProjectEntity>,
    pinnedProjectIds: Set<String>,
    recentFiles: List<String>,
    toolActions: List<CommandPaletteEntry>,
    onSelectProject: (String) -> Unit,
    onOpenSymbolSearch: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }

    val allEntries = remember(projects, pinnedProjectIds, recentFiles, toolActions) {
        val list = ArrayList<CommandPaletteEntry>()
        projects.filter { it.projectId in pinnedProjectIds }.forEach { proj ->
            list.add(
                CommandPaletteEntry(
                    id = "pin_${proj.projectId}",
                    title = proj.displayName,
                    subtitle = "Pinned Workspace • ${proj.primaryFramework}",
                    category = "Pinned",
                    icon = Icons.Rounded.PushPin,
                    onTrigger = {
                        onDismiss()
                        onSelectProject(proj.projectId)
                    }
                )
            )
        }
        list.addAll(toolActions)
        projects.filterNot { it.projectId in pinnedProjectIds }.take(8).forEach { proj ->
            list.add(
                CommandPaletteEntry(
                    id = "proj_${proj.projectId}",
                    title = proj.displayName,
                    subtitle = "${proj.primaryFramework} • ${proj.classCount} classes",
                    category = "Workspace",
                    icon = Icons.Rounded.Folder,
                    onTrigger = {
                        onDismiss()
                        onSelectProject(proj.projectId)
                    }
                )
            )
        }
        recentFiles.take(6).forEachIndexed { index, path ->
            list.add(
                CommandPaletteEntry(
                    id = "recent_$index",
                    title = path.substringBefore(" ("),
                    subtitle = path,
                    category = "Recent",
                    icon = Icons.Rounded.History,
                    onTrigger = {
                        onDismiss()
                        onOpenSymbolSearch(path.substringBefore(" (").substringBefore('.'))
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

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 580.dp)
                .testTag("command_palette_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Quick Command Palette",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close command palette")
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Jump to tool, workspace, recent file, or symbol…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("command_palette_input")
                )
                Spacer(modifier = Modifier.height(10.dp))
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (query.trim().length >= 2) {
                        item(key = "search_symbols_shortcut") {
                            CommandPaletteRow(
                                entry = CommandPaletteEntry(
                                    id = "search_sym",
                                    title = "Search symbols for \"${query.trim()}\"",
                                    subtitle = "Search active project classes, methods & strings",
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
                        CommandPaletteRow(entry = entry)
                    }
                }
            }
        }
    }
}

@Composable
private fun CommandPaletteRow(entry: CommandPaletteEntry) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { entry.onTrigger() },
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = entry.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = entry.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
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
