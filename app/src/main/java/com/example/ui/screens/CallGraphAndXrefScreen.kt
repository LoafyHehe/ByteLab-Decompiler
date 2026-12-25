package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.engine.CrossRefAndCallGraphAnalyzer
import com.example.ui.components.CxTopBar
import com.example.ui.theme.LocalCodeFontChoice
import com.example.ui.theme.resolveCodeFontFamily

@Composable
fun CallGraphAndXrefScreen(
    activeProjectName: String?,
    callGraph: CrossRefAndCallGraphAnalyzer.CallGraphResult?,
    nativeXref: CrossRefAndCallGraphAnalyzer.NativeXrefReport?,
    isLoading: Boolean,
    onLoadCallGraph: () -> Unit,
    onLoadNativeXref: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }
    var tabIndex by remember { mutableIntStateOf(0) }
    var selectedNodeId by remember(callGraph) { mutableStateOf(callGraph?.nodes?.firstOrNull()?.id) }
    var filterQuery by remember { mutableStateOf("") }
    val codeFont = resolveCodeFontFamily(LocalCodeFontChoice.current)

    LaunchedEffect(activeProjectName) {
        if (activeProjectName != null && callGraph == null && !isLoading) {
            onLoadCallGraph()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("call_graph_xref_screen")
    ) {
        CxTopBar(
            title = "Call Graph & Native Xref",
            onBack = onBack
        )

        TabRow(selectedTabIndex = tabIndex) {
            Tab(
                selected = tabIndex == 0,
                onClick = { tabIndex = 0 },
                text = { Text("Call Graph") },
                modifier = Modifier.testTag("cg_tab_graph")
            )
            Tab(
                selected = tabIndex == 1,
                onClick = {
                    tabIndex = 1
                    if (nativeXref == null && !isLoading) onLoadNativeXref()
                },
                text = { Text("Native Xrefs") },
                modifier = Modifier.testTag("cg_tab_xref")
            )
        }

        if (isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (tabIndex == 0) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "cg_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(activeProjectName ?: "No active project", fontWeight = FontWeight.Bold)
                            Text(
                                callGraph?.summaryNote ?: "Build method & function caller/callee graph",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(onClick = onLoadCallGraph, modifier = Modifier.height(48.dp)) {
                            Icon(Icons.Rounded.AccountTree, contentDescription = null)
                            Spacer(Modifier.padding(3.dp))
                            Text("Analyze")
                        }
                    }
                }

                if (callGraph != null) {
                    val currentId = selectedNodeId
                    if (currentId != null) {
                        val callers = callGraph.callersOf(currentId)
                        val callees = callGraph.calleesOf(currentId)
                        item(key = "cg_focus") {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Focused Symbol", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    Text(currentId, fontFamily = codeFont, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                    Text("Incoming Callers (${callers.size}):", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                    callers.take(6).forEach { e ->
                                        Text(
                                            "<- ${e.callerId} (${e.count}x)",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = codeFont,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { selectedNodeId = e.callerId }
                                                .padding(vertical = 3.dp)
                                        )
                                    }
                                    Text("Outgoing Callees (${callees.size}):", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                    callees.take(8).forEach { e ->
                                        Text(
                                            "-> ${e.calleeId} (${e.count}x)",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = codeFont,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { selectedNodeId = e.calleeId }
                                                .padding(vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item(key = "cg_filter") {
                        OutlinedTextField(
                            value = filterQuery,
                            onValueChange = { filterQuery = it },
                            placeholder = { Text("Filter method or class…") },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    val nodes = callGraph.nodes.filter {
                        filterQuery.isBlank() || it.id.contains(filterQuery, ignoreCase = true)
                    }.take(160)
                    items(nodes, key = { it.id }) { node ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedNodeId = node.id },
                            shape = RoundedCornerShape(12.dp),
                            color = if (node.id == selectedNodeId) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            }
                        ) {
                            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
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
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "xref_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(nativeXref?.targetName ?: activeProjectName ?: "Native Binary Xrefs", fontWeight = FontWeight.Bold)
                            Text(
                                nativeXref?.summaryNote ?: "Analyze ELF (.so), Windows PE (.dll/.exe), or Mach-O imports, exports & string references",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(onClick = onLoadNativeXref, modifier = Modifier.height(48.dp)) {
                            Icon(Icons.Rounded.Memory, contentDescription = null)
                            Spacer(Modifier.padding(3.dp))
                            Text("Scan")
                        }
                    }
                }

                if (nativeXref != null) {
                    if (nativeXref.exportedSymbols.isNotEmpty() || nativeXref.importedSymbols.isNotEmpty()) {
                        item(key = "xref_symbols") {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Format: ${nativeXref.binaryFormat}", fontWeight = FontWeight.Bold)
                                    Text("Exports (${nativeXref.exportedSymbols.size}): ${nativeXref.exportedSymbols.take(8).joinToString(", ")}", style = MaterialTheme.typography.labelSmall, fontFamily = codeFont)
                                    Text("Imports (${nativeXref.importedSymbols.size}): ${nativeXref.importedSymbols.take(8).joinToString(", ")}", style = MaterialTheme.typography.labelSmall, fontFamily = codeFont)
                                }
                            }
                        }
                    }
                    items(nativeXref.stringXrefs.take(200)) { sx ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text(sx.offsetHex, style = MaterialTheme.typography.labelSmall, fontFamily = codeFont, color = MaterialTheme.colorScheme.primary)
                                    Text(sx.sectionOrRegion, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(sx.value, style = MaterialTheme.typography.bodySmall, fontFamily = codeFont)
                                if (sx.referencedBySymbols.isNotEmpty()) {
                                    Text("Refs: ${sx.referencedBySymbols.joinToString(", ")}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
