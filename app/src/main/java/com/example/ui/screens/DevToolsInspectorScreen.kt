package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.engine.WebInspectorAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Android Developer Console / Static Application Inspector.
 * Inspects HTML/DOM outline, CSS rules, JS/TS imports/functions/listeners, and storage hints
 * from the active project archive (Tauri, Electron, APK/ZIP). Clearly notes that live CDP
 * remote debugging ports, breakpoints, and network capture are Desktop-only.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevToolsInspectorScreen(
    activeProjectName: String?,
    activeProjectPath: String?,
    onBack: () -> Unit,
    onOpenCodeConsole: () -> Unit,
    modifier: Modifier = Modifier
) {
    var tab by remember { mutableIntStateOf(0) }
    var report by remember { mutableStateOf<WebInspectorAnalyzer.StaticInspectionReport?>(null) }

    LaunchedEffect(activeProjectPath) {
        if (activeProjectPath.isNullOrBlank()) {
            report = null
            return@LaunchedEffect
        }
        report = withContext(Dispatchers.IO) {
            WebInspectorAnalyzer.inspectArchive(File(activeProjectPath))
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("DevTools Inspector", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            activeProjectName ?: "No active archive selected",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("devtools_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onOpenCodeConsole, modifier = Modifier.testTag("devtools_open_console_button")) {
                        Icon(Icons.Rounded.Code, contentDescription = "Open JS console")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(
                        "Static archive inspector. Live Chromium/WebView2 CDP debugging (DOM mutations, network capture, breakpoints) requires ByteLab Desktop.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            SecondaryTabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Elements") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Sources") })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Styles") })
                Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("Storage") })
            }

            val cur = report
            if (cur == null) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Import a Tauri, Electron, or Web/ZIP archive first", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "ByteLab will parse DOM trees, CSS custom properties, JS/TS imports & event handlers, and storage keys.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when (tab) {
                        0 -> {
                            if (cur.domNodes.isEmpty()) {
                                item { EmptyInspectorRow("No HTML DOM entries found in ${cur.sourceName}.") }
                            } else {
                                items(cur.domNodes) { node ->
                                    Text(
                                        text = "  ".repeat(node.depth) + node.excerpt,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                        1 -> {
                            if (cur.scripts.isEmpty()) {
                                item { EmptyInspectorRow("No JS/TS source files found in ${cur.sourceName}.") }
                            } else {
                                items(cur.scripts) { s ->
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(s.path, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                "${s.sizeBytes} B • ${s.functions.size} functions • ${s.imports.size} imports" +
                                                    if (s.hasSourceMap) " • .map found" else "",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            if (s.eventListeners.isNotEmpty()) {
                                                Text(
                                                    "Events: ${s.eventListeners.joinToString()}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = FontFamily.Monospace
                                                )
                                            }
                                            if (s.imports.isNotEmpty()) {
                                                Text(
                                                    "Imports: ${s.imports.take(6).joinToString()}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = FontFamily.Monospace
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        2 -> {
                            if (cur.styles.isEmpty()) {
                                item { EmptyInspectorRow("No CSS/SCSS stylesheets found in ${cur.sourceName}.") }
                            } else {
                                items(cur.styles) { st ->
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(st.path, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                            Text("${st.selectorCount} rule block(s) • ${st.sizeBytes} B", style = MaterialTheme.typography.labelSmall)
                                            if (st.customProperties.isNotEmpty()) {
                                                Text(
                                                    "CSS Vars: ${st.customProperties.take(10).joinToString(", ")}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = FontFamily.Monospace
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        3 -> {
                            if (cur.cspHeaderHint != null) {
                                item {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            "CSP: ${cur.cspHeaderHint}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }
                            }
                            if (cur.storageHints.isEmpty()) {
                                item { EmptyInspectorRow("No localStorage/sessionStorage/IndexedDB references detected.") }
                            } else {
                                items(cur.storageHints) { h ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.padding(vertical = 2.dp)
                                    ) {
                                        Icon(Icons.Rounded.Storage, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Text(
                                            text = "${h.api}${h.keyHint?.let { "[\"$it\"]" } ?: ""}  •  ${h.filePath}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace
                                        )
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

@Composable
private fun EmptyInspectorRow(message: String) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 20.dp)
    )
}
