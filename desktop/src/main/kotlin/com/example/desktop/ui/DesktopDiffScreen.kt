package com.example.desktop.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.UploadFile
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.engine.PackageDiffEngine

@Composable
fun DesktopDiffScreen(
    leftTitle: String,
    rightTitle: String,
    leftText: String,
    rightText: String,
    sideBySideResult: PackageDiffEngine.SideBySideDiffResult?,
    packageReport: PackageDiffEngine.PackageDiffReport?,
    isDiffRunning: Boolean,
    hasActiveBundle: Boolean,
    onUpdateInputs: (String, String, String, String) -> Unit,
    onPickLeftArchive: () -> Unit,
    onPickRightArchive: () -> Unit,
    onInspectEntryDiff: (String) -> Unit,
    onBack: () -> Unit
) {
    var tabIndex by remember { mutableIntStateOf(0) }
    var showEditInputs by remember { mutableStateOf(leftText.isBlank() || rightText.isBlank()) }
    val codeFont = resolveDesktopCodeFontFamily(LocalDesktopCodeFontChoice.current)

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
                Text("Split-Screen & Package Diff", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "Compare decompiled code side-by-side or diff two APK, IPA, or ZIP builds.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(onClick = onBack) { Text("Back") }
        }

        TabRow(selectedTabIndex = tabIndex) {
            Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("Side-by-Side Diff") })
            Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("APK / Package Diff") })
        }

        if (isDiffRunning) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (tabIndex == 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = sideBySideResult?.let {
                        "+${it.addedLines} added • -${it.removedLines} removed • ~${it.modifiedLines} modified • =${it.equalLines} unchanged"
                    } ?: "Paste text or use 'Diff' in the Code Inspector",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                OutlinedButton(onClick = { showEditInputs = !showEditInputs }) {
                    Text(if (showEditInputs) "Hide Editors" else "Edit Inputs")
                }
            }

            if (showEditInputs) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = leftText,
                        onValueChange = { onUpdateInputs(leftTitle, it, rightTitle, rightText) },
                        label = { Text("Left ($leftTitle)") },
                        minLines = 6,
                        maxLines = 10,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = rightText,
                        onValueChange = { onUpdateInputs(leftTitle, leftText, rightTitle, it) },
                        label = { Text("Right ($rightTitle)") },
                        minLines = 6,
                        maxLines = 10,
                        modifier = Modifier.weight(1f)
                    )
                }
                Button(onClick = {
                    onUpdateInputs(leftTitle, leftText, rightTitle, rightText)
                    showEditInputs = false
                }) {
                    Icon(Icons.Rounded.CompareArrows, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Compute Side-by-Side Diff")
                }
            }

            val rows = sideBySideResult?.rows.orEmpty()
            if (rows.isNotEmpty()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(leftTitle, modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                    Text(rightTitle, modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                }
                LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(rows) { row ->
                        val bg = when (row.kind) {
                            PackageDiffEngine.DiffLineKind.ADDED -> ProvenanceEmerald.copy(alpha = 0.14f)
                            PackageDiffEngine.DiffLineKind.REMOVED -> AlertRose.copy(alpha = 0.14f)
                            PackageDiffEngine.DiffLineKind.MODIFIED -> SignalAmber.copy(alpha = 0.14f)
                            PackageDiffEngine.DiffLineKind.EQUAL -> Color.Transparent
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().background(bg).padding(horizontal = 6.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "${row.leftLineNum?.toString()?.padStart(4) ?: "    "}  ${row.leftText}",
                                fontFamily = codeFont,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${row.rightLineNum?.toString()?.padStart(4) ?: "    "}  ${row.rightText}",
                                fontFamily = codeFont,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        } else {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (hasActiveBundle) "Pick a baseline (or use active project) and a target build to compare:" else "Pick two APK / IPA / ZIP builds to compare:",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(onClick = onPickLeftArchive) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Pick v1")
                    }
                    Button(onClick = onPickRightArchive) {
                        Icon(Icons.Rounded.Difference, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Pick v2 & Diff")
                    }
                }
            }

            if (packageReport != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${packageReport.leftName} -> ${packageReport.rightName}", fontWeight = FontWeight.Bold)
                        Text("Size: ${formatBytes(packageReport.leftSizeBytes)} -> ${formatBytes(packageReport.rightSizeBytes)}", style = MaterialTheme.typography.bodySmall)
                        Text(
                            "+${packageReport.addedEntries.size} added • -${packageReport.removedEntries.size} removed • ${packageReport.modifiedEntries.size} modified • ${packageReport.unchangedCount} unchanged",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelMedium
                        )
                        if (packageReport.addedPermissions.isNotEmpty()) {
                            Text(
                                "New Permissions: ${packageReport.addedPermissions.joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = AlertRose,
                                modifier = Modifier.horizontalScroll(rememberScrollState())
                            )
                        }
                        if (packageReport.removedPermissions.isNotEmpty()) {
                            Text(
                                "Removed Permissions: ${packageReport.removedPermissions.joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = ProvenanceEmerald
                            )
                        }
                    }
                }

                val combined = (packageReport.modifiedEntries + packageReport.addedEntries + packageReport.removedEntries).take(300)
                LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(combined, key = { "${it.status.name}:${it.path}" }) { item ->
                        val tint = when (item.status) {
                            PackageDiffEngine.ArchiveEntryDiffStatus.ADDED -> ProvenanceEmerald
                            PackageDiffEngine.ArchiveEntryDiffStatus.REMOVED -> AlertRose
                            PackageDiffEngine.ArchiveEntryDiffStatus.MODIFIED -> SignalAmber
                            PackageDiffEngine.ArchiveEntryDiffStatus.UNCHANGED -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth().clickable {
                                onInspectEntryDiff(item.path)
                                tabIndex = 0
                                showEditInputs = false
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(item.status.name, style = MaterialTheme.typography.labelSmall, color = tint, fontWeight = FontWeight.Bold)
                                Text(item.path, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${if (item.deltaBytes >= 0) "+" else ""}${item.deltaBytes} B", style = MaterialTheme.typography.labelSmall, color = tint)
                            }
                        }
                    }
                }
            }
        }
    }
}
