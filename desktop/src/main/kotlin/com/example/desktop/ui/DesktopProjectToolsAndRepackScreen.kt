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
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import com.example.core.engine.ApkRepackSigner
import com.example.core.engine.ProjectToolsEngine

@Composable
fun DesktopProjectToolsAndRepackScreen(
    initialTab: Int = 0,
    activeProjectName: String?,
    isRunningTool: Boolean,
    regexReport: ProjectToolsEngine.RegexSearchReport?,
    dependencyGroups: List<ProjectToolsEngine.DependencyGroup>,
    extractedIndicators: List<ProjectToolsEngine.ExtractedIndicator>,
    repackResult: ApkRepackSigner.RepackResult?,
    isRepacking: Boolean,
    onRunRegexSearch: (String, String, Boolean) -> Unit,
    onLoadDependencies: () -> Unit,
    onExtractEndpoints: () -> Unit,
    onRunRepackSign: (String?, String?) -> Unit,
    onExportSignedApk: () -> Unit,
    onBack: () -> Unit
) {
    var tabIndex by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 3)) }
    val codeFont = resolveDesktopCodeFontFamily(LocalDesktopCodeFontChoice.current)

    var regexPattern by remember { mutableStateOf("https?://") }
    var regexReplace by remember { mutableStateOf("https://redacted.local/") }
    var regexIgnoreCase by remember { mutableStateOf(true) }

    var patchPath by remember { mutableStateOf("assets/bytelab_patch.txt") }
    var patchContent by remember { mutableStateOf("patched_by=ByteLab_0.0.2") }

    LaunchedEffect(tabIndex, activeProjectName) {
        if (activeProjectName != null) {
            if (tabIndex == 1 && dependencyGroups.isEmpty()) onLoadDependencies()
            if (tabIndex == 2 && extractedIndicators.isEmpty()) onExtractEndpoints()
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
                Text("Project Tools & APK Debug Signer", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(activeProjectName ?: "Open a project to search regex, dependencies, endpoints, or repack", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedButton(onClick = onBack) { Text("Back") }
        }

        TabRow(selectedTabIndex = tabIndex) {
            Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("Regex Find/Replace") })
            Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("Dependency Tree") })
            Tab(selected = tabIndex == 2, onClick = { tabIndex = 2 }, text = { Text("Endpoints & Secrets") })
            Tab(selected = tabIndex == 3, onClick = { tabIndex = 3 }, text = { Text("APK Repack & Sign") })
        }

        if (isRunningTool || isRepacking) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        when (tabIndex) {
            0 -> {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = regexPattern, onValueChange = { regexPattern = it }, label = { Text("Regex Pattern") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = regexReplace, onValueChange = { regexReplace = it }, label = { Text("Replacement Preview") }, singleLine = true, modifier = Modifier.weight(1f))
                    Checkbox(checked = regexIgnoreCase, onCheckedChange = { regexIgnoreCase = it })
                    Text("Ignore case")
                    Button(onClick = { onRunRegexSearch(regexPattern, regexReplace, regexIgnoreCase) }) {
                        Icon(Icons.Rounded.FindReplace, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Search")
                    }
                }
                regexReport?.let { rep ->
                    Text(
                        text = rep.errorMessage ?: "Matched ${rep.totalMatches} line(s) across ${rep.filesMatched} file(s)",
                        color = if (rep.errorMessage != null) AlertRose else MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelMedium
                    )
                    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(rep.matches) { m ->
                            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                                Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("${m.filePath}:${m.lineNumber}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    Text("- ${m.lineText}", fontFamily = codeFont, style = MaterialTheme.typography.bodySmall, color = AlertRose)
                                    Text("+ ${m.previewReplacedLine}", fontFamily = codeFont, style = MaterialTheme.typography.bodySmall, color = ProvenanceEmerald)
                                }
                            }
                        }
                    }
                }
            }
            1 -> {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("${dependencyGroups.size} dependency group(s)", fontWeight = FontWeight.SemiBold)
                    OutlinedButton(onClick = onLoadDependencies) {
                        Icon(Icons.Rounded.Hub, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Refresh")
                    }
                }
                LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(dependencyGroups, key = { it.category }) { grp ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("${grp.category} (${grp.items.size})", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                grp.items.take(40).forEach { node ->
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(node.name, fontFamily = codeFont, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(node.versionOrDetail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            2 -> {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("${extractedIndicators.size} endpoint(s) & secret indicator(s)", fontWeight = FontWeight.SemiBold)
                    Button(onClick = onExtractEndpoints) {
                        Icon(Icons.Rounded.VpnKey, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Extract")
                    }
                }
                LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(extractedIndicators) { ind ->
                        val tint = when (ind.kind) {
                            ProjectToolsEngine.FindingKind.SECRET_KEY, ProjectToolsEngine.FindingKind.WEBHOOK -> AlertRose
                            ProjectToolsEngine.FindingKind.IP_ADDRESS -> SignalAmber
                            ProjectToolsEngine.FindingKind.ENDPOINT_URL -> MaterialTheme.colorScheme.primary
                        }
                        Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(ind.kind.label, style = MaterialTheme.typography.labelSmall, color = tint, fontWeight = FontWeight.Bold)
                                    Text(ind.riskNote, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(ind.value, fontFamily = codeFont, style = MaterialTheme.typography.bodySmall)
                                Text("Source: ${ind.sourceLocation}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            else -> {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Repack Active APK/ZIP & Sign with RSA-2048 PKCS#7 Debug Cert", fontWeight = FontWeight.Bold)
                        OutlinedTextField(value = patchPath, onValueChange = { patchPath = it }, label = { Text("Optional Patch Entry Path") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = patchContent, onValueChange = { patchContent = it }, label = { Text("Patch Content") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                        Button(onClick = { onRunRepackSign(patchPath.takeIf { it.isNotBlank() }, patchContent) }, enabled = !isRepacking) {
                            Icon(Icons.Rounded.Build, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Repack & Debug-Sign")
                        }
                    }
                }
                if (repackResult != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ProvenanceEmerald.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, ProvenanceEmerald.copy(alpha = 0.45f))
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Signed APK Ready: ${repackResult.outputFile.name}", fontWeight = FontWeight.Bold, color = ProvenanceEmerald)
                            Text("Entries: ${repackResult.entryCount} • Elapsed: ${repackResult.elapsedMs} ms", style = MaterialTheme.typography.bodySmall)
                            Text("Cert SHA-256: ${repackResult.certSha256}", fontFamily = codeFont, style = MaterialTheme.typography.labelSmall)
                            Button(onClick = onExportSignedApk) {
                                Icon(Icons.Rounded.Download, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Save Signed APK As…")
                            }
                        }
                    }
                }
            }
        }
    }
}
