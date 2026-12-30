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
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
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
import com.example.core.engine.ApkRepackSigner
import com.example.core.engine.ProjectToolsEngine
import com.example.core.engine.SmaliDexPatcher
import com.example.ui.components.CxTopBar
import com.example.ui.theme.AlertRose
import com.example.ui.theme.LocalCodeFontChoice
import com.example.ui.theme.ProvenanceEmerald
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.resolveCodeFontFamily

@Composable
fun ProjectToolsAndRepackScreen(
    initialTab: Int = 0,
    activeProjectName: String?,
    isRunningTool: Boolean,
    regexReport: ProjectToolsEngine.RegexSearchReport?,
    dependencyGroups: List<ProjectToolsEngine.DependencyGroup>,
    extractedIndicators: List<ProjectToolsEngine.ExtractedIndicator>,
    repackResult: ApkRepackSigner.RepackResult?,
    isRepacking: Boolean,
    onRunRegexSearch: (pattern: String, replacement: String, ignoreCase: Boolean) -> Unit,
    onLoadDependencies: () -> Unit,
    onExtractEndpoints: () -> Unit,
    onRunRepackSign: (patchPath: String?, patchContent: String?) -> Unit,
    onRunSmaliDexPatch: (
        classDescriptor: String,
        methodName: String,
        action: SmaliDexPatcher.PatchAction,
        matchText: String,
        replacementText: String
    ) -> Unit = { _, _, _, _, _ -> },
    onExportSignedApk: (suggestedFileName: String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }
    var tabIndex by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 3)) }
    val codeFont = resolveCodeFontFamily(LocalCodeFontChoice.current)

    var regexPattern by remember { mutableStateOf("https?://") }
    var regexReplace by remember { mutableStateOf("https://redacted.local/") }
    var regexIgnoreCase by remember { mutableStateOf(true) }

    var patchEntryPath by remember { mutableStateOf("assets/bytelab_patch.txt") }
    var patchEntryBody by remember { mutableStateOf("patched_by=ByteLab_0.0.2") }

    LaunchedEffect(tabIndex, activeProjectName) {
        if (activeProjectName != null) {
            if (tabIndex == 1 && dependencyGroups.isEmpty()) onLoadDependencies()
            if (tabIndex == 2 && extractedIndicators.isEmpty()) onExtractEndpoints()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("project_tools_screen")
    ) {
        CxTopBar(
            title = "Project Tools & APK Signer",
            onBack = onBack
        )

        ScrollableTabRow(selectedTabIndex = tabIndex, edgePadding = 8.dp) {
            Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("Regex Find/Replace") })
            Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("Dependencies") })
            Tab(selected = tabIndex == 2, onClick = { tabIndex = 2 }, text = { Text("Endpoints & Secrets") })
            Tab(selected = tabIndex == 3, onClick = { tabIndex = 3 }, text = { Text("APK Repack & Sign") })
        }

        if (isRunningTool || isRepacking) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        when (tabIndex) {
            0 -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "regex_form") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = regexPattern,
                            onValueChange = { regexPattern = it },
                            label = { Text("Regex Pattern") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = regexReplace,
                            onValueChange = { regexReplace = it },
                            label = { Text("Replacement Preview") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Checkbox(checked = regexIgnoreCase, onCheckedChange = { regexIgnoreCase = it })
                            Text("Ignore case", modifier = Modifier.weight(1f))
                            Button(
                                onClick = { onRunRegexSearch(regexPattern, regexReplace, regexIgnoreCase) },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.Rounded.FindReplace, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Search")
                            }
                        }
                    }
                }
                if (regexReport != null) {
                    item(key = "regex_stats") {
                        Text(
                            text = regexReport.errorMessage ?: "Matched ${regexReport.totalMatches} line(s) across ${regexReport.filesMatched} file(s)",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (regexReport.errorMessage != null) AlertRose else MaterialTheme.colorScheme.primary
                        )
                    }
                    items(regexReport.matches) { m ->
                        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("${m.filePath}:${m.lineNumber}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Text("- ${m.lineText}", fontFamily = codeFont, style = MaterialTheme.typography.bodySmall, color = AlertRose)
                                Text("+ ${m.previewReplacedLine}", fontFamily = codeFont, style = MaterialTheme.typography.bodySmall, color = ProvenanceEmerald)
                            }
                        }
                    }
                }
            }

            1 -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "deps_header") {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(activeProjectName ?: "Dependency Tree", fontWeight = FontWeight.Bold)
                        OutlinedButton(onClick = onLoadDependencies, modifier = Modifier.height(48.dp)) {
                            Icon(Icons.Rounded.Hub, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Refresh")
                        }
                    }
                }
                items(dependencyGroups, key = { it.category }) { group ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("${group.category} (${group.items.size})", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            group.items.take(40).forEach { node ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(node.name, style = MaterialTheme.typography.bodySmall, fontFamily = codeFont, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(node.versionOrDetail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            2 -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "endpoints_header") {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("${extractedIndicators.size} endpoint(s) & key indicator(s)", fontWeight = FontWeight.Bold)
                        Button(onClick = onExtractEndpoints, modifier = Modifier.height(48.dp)) {
                            Icon(Icons.Rounded.VpnKey, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Extract")
                        }
                    }
                }
                items(extractedIndicators) { ind ->
                    val tint = when (ind.kind) {
                        ProjectToolsEngine.FindingKind.SECRET_KEY, ProjectToolsEngine.FindingKind.WEBHOOK -> AlertRose
                        ProjectToolsEngine.FindingKind.IP_ADDRESS -> SignalAmber
                        ProjectToolsEngine.FindingKind.ENDPOINT_URL -> MaterialTheme.colorScheme.primary
                    }
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(ind.kind.label, style = MaterialTheme.typography.labelSmall, color = tint, fontWeight = FontWeight.Bold)
                                Text(ind.riskNote, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(ind.value, fontFamily = codeFont, style = MaterialTheme.typography.bodySmall)
                            Text("Source: ${ind.sourceLocation}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "repack_card") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Repack Active APK/ZIP & Sign with RSA-2048 Debug Cert", fontWeight = FontWeight.Bold)
                            Text(
                                "Strips existing signatures, optionally patches an entry, and signs v1 JAR manifest + BYTELAB.SF + BYTELAB.RSA.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedTextField(
                                value = patchEntryPath,
                                onValueChange = { patchEntryPath = it },
                                label = { Text("Optional Patch Entry Path") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = patchEntryBody,
                                onValueChange = { patchEntryBody = it },
                                label = { Text("Patch Content") },
                                minLines = 3,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { onRunRepackSign(patchEntryPath.takeIf { it.isNotBlank() }, patchEntryBody) },
                                enabled = !isRepacking,
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) {
                                Icon(Icons.Rounded.Build, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Repack & Debug-Sign")
                            }
                        }
                    }
                }
                item(key = "dex_patch_card") {
                    var targetClass by remember { mutableStateOf("com.example.BuildConfig") }
                    var targetMethod by remember { mutableStateOf("") }
                    var matchStr by remember { mutableStateOf("") }
                    var replaceStr by remember { mutableStateOf("") }
                    var selectedAction by remember { mutableStateOf(SmaliDexPatcher.PatchAction.FORCE_RETURN_TRUE) }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Smali / DEX Bytecode Patcher & Auto-Signer", fontWeight = FontWeight.Bold)
                            Text(
                                "Modifies classes*.dex instructions via dexlib2 (force boolean/void return, replace const-string, or NOP invoke calls) and debug-signs the APK.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedTextField(
                                value = targetClass,
                                onValueChange = { targetClass = it },
                                label = { Text("Class (e.g. com.app.Auth or Lcom/app/Auth;)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("dex_patch_class_input")
                            )
                            OutlinedTextField(
                                value = targetMethod,
                                onValueChange = { targetMethod = it },
                                label = { Text("Method Name (optional for string/NOP)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("dex_patch_method_input")
                            )
                            androidx.compose.foundation.layout.FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                SmaliDexPatcher.PatchAction.entries.forEach { act ->
                                    androidx.compose.material3.FilterChip(
                                        selected = selectedAction == act,
                                        onClick = { selectedAction = act },
                                        label = { Text(act.label, style = MaterialTheme.typography.labelSmall) }
                                    )
                                }
                            }
                            if (selectedAction == SmaliDexPatcher.PatchAction.REPLACE_STRING ||
                                selectedAction == SmaliDexPatcher.PatchAction.NOP_INVOKE
                            ) {
                                OutlinedTextField(
                                    value = matchStr,
                                    onValueChange = { matchStr = it },
                                    label = {
                                        Text(
                                            if (selectedAction == SmaliDexPatcher.PatchAction.NOP_INVOKE)
                                                "Invoke signature substring (e.g. isRooted)"
                                            else "Match const-string substring"
                                        )
                                    },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (selectedAction == SmaliDexPatcher.PatchAction.REPLACE_STRING) {
                                OutlinedTextField(
                                    value = replaceStr,
                                    onValueChange = { replaceStr = it },
                                    label = { Text("Replacement String") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Button(
                                onClick = {
                                    onRunSmaliDexPatch(
                                        targetClass,
                                        targetMethod,
                                        selectedAction,
                                        matchStr,
                                        replaceStr
                                    )
                                },
                                enabled = !isRepacking && targetClass.isNotBlank(),
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("dex_patch_apply_button")
                            ) {
                                Icon(Icons.Rounded.Build, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Patch DEX & Debug-Sign APK")
                            }
                        }
                    }
                }
                if (repackResult != null) {
                    item(key = "repack_result") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = ProvenanceEmerald.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, ProvenanceEmerald.copy(alpha = 0.45f))
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Signed APK Ready: ${repackResult.outputFile.name}", fontWeight = FontWeight.Bold, color = ProvenanceEmerald)
                                Text("Entries: ${repackResult.entryCount} • Elapsed: ${repackResult.elapsedMs} ms", style = MaterialTheme.typography.bodySmall)
                                Text("Cert SHA-256: ${repackResult.certSha256}", style = MaterialTheme.typography.labelSmall, fontFamily = codeFont)
                                Button(
                                    onClick = { onExportSignedApk(repackResult.outputFile.name) },
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    Icon(Icons.Rounded.Download, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Export Signed APK")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
