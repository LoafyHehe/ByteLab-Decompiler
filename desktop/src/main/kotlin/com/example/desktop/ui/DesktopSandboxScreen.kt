package com.example.desktop.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.sandbox.DynamicSandboxTraceResult
import com.example.core.sandbox.SandboxAuditEvent
import com.example.core.sandbox.SandboxConfig
import com.example.core.sandbox.SandboxEventStatus
import com.example.core.sandbox.SandboxInspectionResult
import com.example.core.sandbox.SandboxLimitations
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DesktopSandboxScreen(
    config: SandboxConfig,
    auditLog: List<SandboxAuditEvent>,
    lastInspection: SandboxInspectionResult?,
    lastDynamicTrace: DynamicSandboxTraceResult?,
    onBack: () -> Unit,
    onUpdateConfig: (SandboxConfig) -> Unit,
    onInspectActiveSample: () -> Unit,
    onRunDisposableTrace: () -> Unit,
    onClearAuditLog: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showConsentDialog by remember { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    if (showConsentDialog) {
        AlertDialog(
            onDismissRequest = { showConsentDialog = false },
            icon = { Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = SignalAmber) },
            title = { Text("Authorize Disposable Dry-Trace?") },
            text = {
                Text(
                    "Dry-trace inspects suspicious invocation behavior with network disabled and strict byte/timeout caps, without executing native binaries or APKs. On Desktop, true dynamic execution of live malware requires an external VM.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                Button(onClick = {
                    showConsentDialog = false
                    onUpdateConfig(config.copy(dynamicAnalysisAuthorized = true))
                }) { Text("Authorize") }
            },
            dismissButton = {
                TextButton(onClick = { showConsentDialog = false }) { Text("Cancel") }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        CxTopBar(
            title = "Isolated Security Sandbox",
            onBack = onBack,
            actions = {
                IconButton(onClick = onClearAuditLog) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear sandbox audit log", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item(key = "sb_banner") {
                Surface(
                    modifier = Modifier.widthIn(max = 960.dp).fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, ProvenanceEmerald.copy(alpha = 0.45f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                modifier = Modifier.size(44.dp).clip(CircleShape).background(ProvenanceEmerald.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = ProvenanceEmerald)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Untrusted-By-Default Static Confinement", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    text = "Imported APKs, DLL/EXEs, IPA & scripts are parsed strictly as read-only bytes and never executed.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricPill("Max Entry", "${config.maxSingleEntryMb} MB", Modifier.weight(1f))
                            MetricPill("Zip Limit", "${config.maxArchiveEntries} entries", Modifier.weight(1f))
                            MetricPill("Ratio Cap", "${config.maxCompressionRatio}x", Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onInspectActiveSample, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(" Re-Inspect Active File", maxLines = 1)
                            }
                            Button(onClick = onRunDisposableTrace, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(if (config.dynamicAnalysisAuthorized) " Run Dry-Trace" else " Dry-Trace (Locked)", maxLines = 1)
                            }
                        }
                    }
                }
            }

            item(key = "sb_policy") {
                Surface(
                    modifier = Modifier.widthIn(max = 960.dp).fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Sandbox Policy Controls", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        DesktopSandboxSwitchRow(
                            title = "Strict Resource & Zip-Bomb Limits",
                            subtitle = "Block >${config.maxSingleEntryMb}MB entries, >${config.maxCompressionRatio}x compression ratios & ../ path traversal",
                            checked = config.strictResourceLimits,
                            onCheckedChange = { onUpdateConfig(config.copy(strictResourceLimits = it)) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        DesktopSandboxSwitchRow(
                            title = "Authorize Disposable Dry-Trace",
                            subtitle = "Explicit user opt-in required before running bounded behavioral dry-trace probes",
                            checked = config.dynamicAnalysisAuthorized,
                            onCheckedChange = { enable ->
                                if (enable) showConsentDialog = true
                                else onUpdateConfig(config.copy(dynamicAnalysisAuthorized = false))
                            }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        DesktopSandboxSwitchRow(
                            title = "Block Network in Dynamic Trace",
                            subtitle = "Enforce zero-network policy during behavioral dry-trace probes",
                            checked = config.dynamicBlockNetwork,
                            onCheckedChange = { onUpdateConfig(config.copy(dynamicBlockNetwork = it)) }
                        )
                    }
                }
            }

            lastInspection?.let { insp ->
                item(key = "sb_last_insp") {
                    Surface(
                        modifier = Modifier.widthIn(max = 960.dp).fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Latest Container Inspection", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("${insp.fileName} • Format: ${insp.headerFormat} • ${insp.durationMs} ms • Malformed=${insp.isMalformed}", style = MaterialTheme.typography.bodySmall)
                            if (insp.blockedOperations.isNotEmpty()) {
                                Text("Blocked: ${insp.blockedOperations.joinToString("; ")}", style = MaterialTheme.typography.labelSmall, color = AlertRose)
                            }
                        }
                    }
                }
            }

            lastDynamicTrace?.let { trace ->
                item(key = "sb_last_trace") {
                    Surface(
                        modifier = Modifier.widthIn(max = 960.dp).fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Latest Disposable Dry-Trace", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            Text("Sample: ${trace.fileName} • NetBlocked=${trace.networkBlocked} • ${trace.durationMs} ms", style = MaterialTheme.typography.labelSmall)
                            trace.observedBehaviorEvents.forEach { ev ->
                                Text("• $ev", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            item(key = "sb_limits") {
                Surface(
                    modifier = Modifier.widthIn(max = 960.dp).fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = ProvenanceEmerald, modifier = Modifier.size(18.dp))
                            Text("What ByteLab Protects", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        SandboxLimitations.protectedBoundaries.forEach { line ->
                            Text("• $line", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Info, contentDescription = null, tint = SignalAmber, modifier = Modifier.size(18.dp))
                            Text("Realistic Platform & Desktop Boundaries", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        SandboxLimitations.realisticLimitations.forEach { line ->
                            Text("• $line", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            item(key = "sb_audit_hdr") {
                Row(modifier = Modifier.widthIn(max = 960.dp).fillMaxWidth()) {
                    Text("Sandbox Audit Trail (${auditLog.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            }

            items(auditLog, key = { it.id }) { ev ->
                val color = when (ev.status) {
                    SandboxEventStatus.ISOLATED, SandboxEventStatus.ALLOWED -> ProvenanceEmerald
                    SandboxEventStatus.BLOCKED, SandboxEventStatus.TERMINATED -> AlertRose
                }
                Surface(
                    modifier = Modifier.widthIn(max = 960.dp).fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(if (ev.status == SandboxEventStatus.BLOCKED) Icons.Rounded.Block else Icons.Rounded.CheckCircle, contentDescription = null, tint = color)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${ev.operation} • ${ev.targetName}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            Text("${ev.status.label} at ${fmt.format(Date(ev.timestampMs))} — ${ev.detail}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopSandboxSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
