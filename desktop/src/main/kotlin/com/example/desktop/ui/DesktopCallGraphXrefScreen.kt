package com.example.desktop.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.engine.CrossRefAndCallGraphAnalyzer

@Composable
fun DesktopCallGraphXrefScreen(
    activeProjectName: String?,
    callGraph: CrossRefAndCallGraphAnalyzer.CallGraphResult?,
    nativeXref: CrossRefAndCallGraphAnalyzer.NativeXrefReport?,
    isLoading: Boolean,
    onLoadCallGraph: () -> Unit,
    onLoadNativeXref: () -> Unit,
    onBack: () -> Unit
) {
    var tabIndex by remember { mutableIntStateOf(0) }
    var selectedNodeId by remember(callGraph) { mutableStateOf(callGraph?.nodes?.firstOrNull()?.id) }
    var filterQuery by remember { mutableStateOf("") }
    val codeFont = resolveDesktopCodeFontFamily(LocalDesktopCodeFontChoice.current)

    LaunchedEffect(activeProjectName) {
        if (activeProjectName != null && callGraph == null && !isLoading) {
            onLoadCallGraph()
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
                Text("Call Graph & Native Cross-References", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    callGraph?.summaryNote ?: activeProjectName ?: "Analyze caller/callee edges & ELF/PE/Mach-O string xrefs",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { if (tabIndex == 0) onLoadCallGraph() else onLoadNativeXref() }) {
                    Icon(if (tabIndex == 0) Icons.Rounded.AccountTree else Icons.Rounded.Memory, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (tabIndex == 0) "Analyze Call Graph" else "Scan Native Xrefs")
                }
                OutlinedButton(onClick = onBack) { Text("Back") }
            }
        }

        TabRow(selectedTabIndex = tabIndex) {
            Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("Call Graph") })
            Tab(selected = tabIndex == 1, onClick = {
                tabIndex = 1
                if (nativeXref == null && !isLoading) onLoadNativeXref()
            }, text = { Text("Native Cross-References") })
        }

        if (isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (tabIndex == 0) {
            Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(modifier = Modifier.weight(0.5f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = filterQuery,
                        onValueChange = { filterQuery = it },
                        placeholder = { Text("Filter method or class…") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val nodes = callGraph?.nodes.orEmpty().filter {
                        filterQuery.isBlank() || it.id.contains(filterQuery, ignoreCase = true)
                    }.take(200)
                    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(nodes, key = { it.id }) { node ->
                            Surface(
                                modifier = Modifier.fillMaxWidth().clickable { selectedNodeId = node.id },
                                shape = RoundedCornerShape(10.dp),
                                color = if (node.id == selectedNodeId) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
                            ) {
                                Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(node.label, fontFamily = codeFont, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(node.packageOrOwner, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text("${node.incomingCount} in • ${node.outgoingCount} out", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
                Surface(
                    modifier = Modifier.weight(0.5f).fillMaxHeight(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    val focus = selectedNodeId
                    if (callGraph != null && focus != null) {
                        val callers = callGraph.callersOf(focus)
                        val callees = callGraph.calleesOf(focus)
                        LazyColumn(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                Text("Focused Symbol", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Text(focus, fontFamily = codeFont, fontWeight = FontWeight.Bold)
                            }
                            item { Text("Incoming Callers (${callers.size})", fontWeight = FontWeight.SemiBold) }
                            items(callers.take(40)) { e ->
                                Text("<- ${e.callerId} (${e.count}x)", fontFamily = codeFont, style = MaterialTheme.typography.bodySmall, modifier = Modifier.clickable { selectedNodeId = e.callerId }.padding(vertical = 2.dp))
                            }
                            item { Text("Outgoing Callees (${callees.size})", fontWeight = FontWeight.SemiBold) }
                            items(callees.take(40)) { e ->
                                Text("-> ${e.calleeId} (${e.count}x)", fontFamily = codeFont, style = MaterialTheme.typography.bodySmall, modifier = Modifier.clickable { selectedNodeId = e.calleeId }.padding(vertical = 2.dp))
                            }
                        }
                    } else {
                        Column(modifier = Modifier.padding(20.dp)) {
                            Text("Select a node to inspect incoming callers and outgoing callees.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (nativeXref != null) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("${nativeXref.targetName} • ${nativeXref.binaryFormat}", fontWeight = FontWeight.Bold)
                                Text(nativeXref.summaryNote, style = MaterialTheme.typography.bodySmall)
                                Text("Exports (${nativeXref.exportedSymbols.size}): ${nativeXref.exportedSymbols.take(12).joinToString(", ")}", fontFamily = codeFont, style = MaterialTheme.typography.labelSmall)
                                Text("Imports (${nativeXref.importedSymbols.size}): ${nativeXref.importedSymbols.take(12).joinToString(", ")}", fontFamily = codeFont, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    items(nativeXref.stringXrefs.take(250)) { sx ->
                        Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(sx.offsetHex, fontFamily = codeFont, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    Text(sx.sectionOrRegion, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(sx.value, fontFamily = codeFont, style = MaterialTheme.typography.bodySmall)
                                if (sx.referencedBySymbols.isNotEmpty()) {
                                    Text("Refs: ${sx.referencedBySymbols.joinToString(", ")}", style = MaterialTheme.typography.labelSmall, color = ProvenanceEmerald)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
