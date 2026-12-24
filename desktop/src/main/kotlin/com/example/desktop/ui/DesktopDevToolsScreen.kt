package com.example.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.engine.WebInspectorAnalyzer
import com.example.desktop.DesktopCdpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun DesktopDevToolsScreen(
    activeProjectPath: String?,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val cdp = remember { DesktopCdpClient() }
    var portText by remember { mutableStateOf("9222") }
    var targets by remember { mutableStateOf<List<DesktopCdpClient.CdpTarget>>(emptyList()) }
    var status by remember { mutableStateOf("Disconnected (static archive inspection available)") }
    var jsExpr by remember { mutableStateOf("document.title") }
    var tab by remember { mutableIntStateOf(0) }
    val events = remember { mutableStateListOf<DesktopCdpClient.CdpEvent>() }
    var staticReport by remember { mutableStateOf<WebInspectorAnalyzer.StaticInspectionReport?>(null) }

    DisposableEffect(Unit) {
        onDispose { cdp.disconnect() }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Developer Console & CDP Inspector", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedButton(onClick = {
                cdp.disconnect()
                onBack()
            }) { Text("Back") }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = portText,
                onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                label = { Text("CDP Port") },
                singleLine = true,
                modifier = Modifier.width(120.dp)
            )
            Button(onClick = {
                val port = portText.toIntOrNull() ?: 9222
                status = "Probing 127.0.0.1:$port…"
                scope.launch {
                    val res = withContext(Dispatchers.IO) { cdp.listTargets("127.0.0.1", port) }
                    res.onSuccess { list ->
                        targets = list
                        status = if (list.isEmpty()) "No debuggable targets found on port $port."
                        else "Found ${list.size} CDP target(s)."
                    }.onFailure { err ->
                        targets = emptyList()
                        status = "No CDP endpoint: ${err.message}"
                    }
                }
            }) { Text("Discover Targets") }
            if (cdp.isConnected) {
                OutlinedButton(onClick = {
                    cdp.disconnect()
                    status = "Disconnected"
                }) { Text("Disconnect") }
            }
            if (!activeProjectPath.isNullOrBlank()) {
                OutlinedButton(onClick = {
                    scope.launch {
                        staticReport = withContext(Dispatchers.IO) {
                            WebInspectorAnalyzer.inspectArchive(File(activeProjectPath))
                        }
                        status = "Loaded static inspection for ${File(activeProjectPath).name}"
                    }
                }) { Text("Inspect Active Archive") }
            }
        }

        if (targets.isNotEmpty() && !cdp.isConnected) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    targets.forEach { t ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(t.title, style = MaterialTheme.typography.labelLarge)
                                Text(t.url, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Button(onClick = {
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        cdp.connect(
                                            wsUrl = t.webSocketDebuggerUrl,
                                            onEvent = { ev -> events.add(0, ev) },
                                            onClosed = { msg -> status = msg }
                                        )
                                    }
                                    status = res.fold(
                                        onSuccess = { "Connected to ${t.title}" },
                                        onFailure = { "Connect failed: ${it.message}" }
                                    )
                                }
                            }) { Text("Attach") }
                        }
                    }
                }
            }
        }

        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Live Console & Network") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Static DOM & Sources") })
        }

        when (tab) {
            0 -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = jsExpr,
                        onValueChange = { jsExpr = it },
                        label = { Text("Evaluate JS Expression (CDP Runtime.evaluate)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = cdp.isConnected,
                        onClick = {
                            scope.launch {
                                val res = withContext(Dispatchers.IO) { cdp.evaluateExpression(jsExpr) }
                                res.onSuccess { v ->
                                    events.add(0, DesktopCdpClient.CdpEvent("eval", "=> $v"))
                                }.onFailure { err ->
                                    events.add(0, DesktopCdpClient.CdpEvent("error", "ERR: ${err.message}"))
                                }
                            }
                        }
                    ) { Text("Eval") }
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(events.take(250)) { ev ->
                        val col = when {
                            ev.method.contains("Network") -> Color(0xFF3B82F6)
                            ev.method == "error" -> Color(0xFFEF4444)
                            ev.method == "eval" -> Color(0xFF10B981)
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        Text("${ev.method}: ${ev.summary}", color = col, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            1 -> {
                val rep = staticReport
                if (rep == null) {
                    Text(
                        "Click \"Inspect Active Archive\" to parse HTML/DOM, CSS, JS/TS, and storage references from a Tauri/Electron/ZIP archive.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(rep.domNodes) { node ->
                            Text("  ".repeat(node.depth) + node.excerpt, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                        }
                        items(rep.scripts) { s ->
                            Text("JS: ${s.path} (${s.functions.size} fn, ${s.imports.size} imports)", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                        }
                        items(rep.styles) { st ->
                            Text("CSS: ${st.path} (${st.selectorCount} rules)", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}
