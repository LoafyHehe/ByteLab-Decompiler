package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.engine.PackageDiffEngine
import com.example.ui.components.CxTopBar
import com.example.ui.components.formatBytes
import com.example.ui.theme.AlertRose
import com.example.ui.theme.LocalCodeFontChoice
import com.example.ui.theme.ProvenanceEmerald
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.resolveCodeFontFamily

@Composable
fun DiffAndPackageScreen(
    leftTitle: String,
    rightTitle: String,
    leftText: String,
    rightText: String,
    sideBySideResult: PackageDiffEngine.SideBySideDiffResult?,
    packageReport: PackageDiffEngine.PackageDiffReport?,
    isDiffRunning: Boolean,
    hasActiveProject: Boolean,
    onUpdateInputs: (String, String, String, String) -> Unit,
    onPickLeftArchive: () -> Unit,
    onPickRightArchive: () -> Unit,
    onInspectEntryDiff: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }
    var tabIndex by remember { mutableIntStateOf(0) }
    var showEditInputs by remember { mutableStateOf(leftText.isBlank() || rightText.isBlank()) }
    val codeFont = resolveCodeFontFamily(LocalCodeFontChoice.current)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("diff_package_screen")
    ) {
        CxTopBar(
            title = "Split & Package Diff",
            onBack = onBack
        )

        TabRow(selectedTabIndex = tabIndex) {
            Tab(
                selected = tabIndex == 0,
                onClick = { tabIndex = 0 },
                text = { Text("Side-by-Side Diff") },
                modifier = Modifier.testTag("diff_tab_split")
            )
            Tab(
                selected = tabIndex == 1,
                onClick = { tabIndex = 1 },
                text = { Text("APK / ZIP Diff") },
                modifier = Modifier.testTag("diff_tab_package")
            )
        }

        if (isDiffRunning) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (tabIndex == 0) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "split_controls") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = sideBySideResult?.let {
                                "+${it.addedLines}  -${it.removedLines}  ~${it.modifiedLines}  =${it.equalLines}"
                            } ?: "Paste code or tap 'Diff' inside Code Inspector",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        OutlinedButton(
                            onClick = { showEditInputs = !showEditInputs },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text(if (showEditInputs) "Hide Editors" else "Edit Inputs")
                        }
                    }
                }

                if (showEditInputs) {
                    item(key = "split_editors") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = leftText,
                                onValueChange = { onUpdateInputs(leftTitle, it, rightTitle, rightText) },
                                label = { Text("Left ($leftTitle)") },
                                minLines = 4,
                                maxLines = 8,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = rightText,
                                onValueChange = { onUpdateInputs(leftTitle, leftText, rightTitle, it) },
                                label = { Text("Right ($rightTitle)") },
                                minLines = 4,
                                maxLines = 8,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    onUpdateInputs(leftTitle, leftText, rightTitle, rightText)
                                    showEditInputs = false
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                Icon(Icons.Rounded.CompareArrows, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Compute Side-by-Side Diff")
                            }
                        }
                    }
                }

                val rows = sideBySideResult?.rows.orEmpty()
                if (rows.isNotEmpty()) {
                    item(key = "split_headers") {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(leftTitle, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(rightTitle, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    items(rows) { row ->
                        val bg = when (row.kind) {
                            PackageDiffEngine.DiffLineKind.ADDED -> ProvenanceEmerald.copy(alpha = 0.14f)
                            PackageDiffEngine.DiffLineKind.REMOVED -> AlertRose.copy(alpha = 0.14f)
                            PackageDiffEngine.DiffLineKind.MODIFIED -> SignalAmber.copy(alpha = 0.14f)
                            PackageDiffEngine.DiffLineKind.EQUAL -> Color.Transparent
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(bg)
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "${row.leftLineNum?.toString()?.padStart(3) ?: "   "} ${row.leftText}",
                                fontFamily = codeFont,
                                fontSize = 11.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${row.rightLineNum?.toString()?.padStart(3) ?: "   "} ${row.rightText}",
                                fontFamily = codeFont,
                                fontSize = 11.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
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
                item(key = "pkg_diff_actions") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Compare Two Package Versions (APK / AAB / IPA / ZIP)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = onPickLeftArchive,
                                    modifier = Modifier.weight(1f).height(48.dp)
                                ) {
                                    Icon(Icons.Rounded.UploadFile, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (hasActiveProject) "Baseline / Pick" else "Pick v1", maxLines = 1)
                                }
                                Button(
                                    onClick = onPickRightArchive,
                                    modifier = Modifier.weight(1f).height(48.dp)
                                ) {
                                    Icon(Icons.Rounded.Difference, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Pick v2 & Diff", maxLines = 1)
                                }
                            }
                        }
                    }
                }

                if (packageReport != null) {
                    item(key = "pkg_diff_summary") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("${packageReport.leftName} -> ${packageReport.rightName}", fontWeight = FontWeight.Bold)
                                Text(
                                    "Sizes: ${formatBytes(packageReport.leftSizeBytes)} -> ${formatBytes(packageReport.rightSizeBytes)}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    "+${packageReport.addedEntries.size} added • -${packageReport.removedEntries.size} removed • ${packageReport.modifiedEntries.size} modified • ${packageReport.unchangedCount} unchanged",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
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
                    }

                    val combined = (packageReport.modifiedEntries + packageReport.addedEntries + packageReport.removedEntries).take(250)
                    items(combined, key = { "${it.status.name}:${it.path}" }) { item ->
                        val tint = when (item.status) {
                            PackageDiffEngine.ArchiveEntryDiffStatus.ADDED -> ProvenanceEmerald
                            PackageDiffEngine.ArchiveEntryDiffStatus.REMOVED -> AlertRose
                            PackageDiffEngine.ArchiveEntryDiffStatus.MODIFIED -> SignalAmber
                            PackageDiffEngine.ArchiveEntryDiffStatus.UNCHANGED -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onInspectEntryDiff(item.path)
                                    tabIndex = 0
                                    showEditInputs = false
                                },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(item.status.name, style = MaterialTheme.typography.labelSmall, color = tint, fontWeight = FontWeight.Bold)
                                Text(item.path, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = "${if (item.deltaBytes >= 0) "+" else ""}${item.deltaBytes} B",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tint
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
