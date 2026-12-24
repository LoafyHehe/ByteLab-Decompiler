package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.rounded.Shield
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.sandbox.DynamicSandboxTraceResult
import com.example.core.sandbox.SandboxAuditEvent
import com.example.core.sandbox.SandboxConfig
import com.example.core.sandbox.SandboxEventStatus
import com.example.core.sandbox.SandboxInspectionResult
import com.example.core.sandbox.SandboxLimitations
import com.example.ui.components.CxTopBar
import com.example.ui.components.MetricPill
import com.example.ui.theme.AlertRose
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ProvenanceEmerald
import com.example.ui.theme.SignalAmber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SandboxSecurityScreen(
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
    BackHandler { onBack() }

    var showDynamicConsentDialog by remember { mutableStateOf(false) }

    if (showDynamicConsentDialog) {
        AlertDialog(
            onDismissRequest = { showDynamicConsentDialog = false },
            icon = { Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = SignalAmber) },
            title = { Text("Authorize Disposable Dry-Trace?") },
            text = {
                Text(
                    "Enabling disposable tracing allows ByteLab to run read-only behavioral tracing inside an isolatedProcess Binder service with network access blocked and strict time/memory caps. Native binaries and arbitrary APKs are never executed directly, and Android's app sandbox is not a full hypervisor.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDynamicConsentDialog = false
                        onUpdateConfig(config.copy(dynamicAnalysisAuthorized = true))
                    }
                ) {
                    Text("Authorize")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDynamicConsentDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        CxTopBar(
            title = "Isolated Security Sandbox",
            onBack = onBack,
            actions = {
                IconButton(
                    onClick = onClearAuditLog,
                    modifier = Modifier.testTag("sandbox_clear_audit_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteSweep,
                        contentDescription = "Clear sandbox audit log",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "isolation_banner") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sandbox_status_card"),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, ProvenanceEmerald.copy(alpha = 0.45f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(ProvenanceEmerald.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = ProvenanceEmerald)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Untrusted-by-Default Static Sandbox",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (config.useIsolatedProcess) {
                                        "android:isolatedProcess=\"true\" + Read-Only FD stream"
                                    } else {
                                        "In-process bounded read-only parser"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ProvenanceEmerald
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MetricPill("Max Entry", "${config.maxSingleEntryMb} MB", modifier = Modifier.weight(1f))
                            MetricPill("Max Entries", "${config.maxArchiveEntries}", modifier = Modifier.weight(1f))
                            MetricPill("Zip Ratio", "${config.maxCompressionRatio}x", modifier = Modifier.weight(1f))
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onInspectActiveSample,
                                modifier = Modifier.weight(1f).height(48.dp).testTag("sandbox_inspect_button")
                            ) {
                                Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Verify Container")
                            }
                            Button(
                                onClick = onRunDisposableTrace,
                                modifier = Modifier.weight(1f).height(48.dp).testTag("sandbox_trace_button")
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Dry-Trace Probe")
                            }
                        }
                    }
                }
            }

            item(key = "sandbox_controls") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Sandbox Policy Controls", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        SandboxSwitchRow(
                            title = "Use Isolated Process Service",
                            subtitle = "Parse untrusted headers in zero-permission android:isolatedProcess=\"true\"",
                            checked = config.useIsolatedProcess,
                            onCheckedChange = { onUpdateConfig(config.copy(useIsolatedProcess = it)) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        SandboxSwitchRow(
                            title = "Strict Resource & Zip-Bomb Limits",
                            subtitle = "Reject >${config.maxSingleEntryMb}MB entries, >${config.maxCompressionRatio}x ratios & ../ paths",
                            checked = config.strictResourceLimits,
                            onCheckedChange = { onUpdateConfig(config.copy(strictResourceLimits = it)) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        SandboxSwitchRow(
                            title = "Authorize Disposable Dry-Trace",
                            subtitle = "Explicit user opt-in required before running behavioral dry-trace probes",
                            checked = config.dynamicAnalysisAuthorized,
                            onCheckedChange = { enable ->
                                if (enable) showDynamicConsentDialog = true
                                else onUpdateConfig(config.copy(dynamicAnalysisAuthorized = false))
                            }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        SandboxSwitchRow(
                            title = "Block Network in Dynamic Trace",
                            subtitle = "Deny sockets & outbound network I/O by default during probes",
                            checked = config.dynamicBlockNetwork,
                            onCheckedChange = { onUpdateConfig(config.copy(dynamicBlockNetwork = it)) }
                        )
                    }
                }
            }

            lastInspection?.let { insp ->
                item(key = "last_inspection") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Latest Container Inspection", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                text = "${insp.fileName} • Format: ${insp.headerFormat} • Isolated=${insp.ranInIsolatedProcess} (PID ${insp.sandboxPid})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (insp.blockedOperations.isNotEmpty()) {
                                Text(
                                    text = "Blocked: ${insp.blockedOperations.joinToString("; ")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AlertRose
                                )
                            }
                        }
                    }
                }
            }

            lastDynamicTrace?.let { trace ->
                item(key = "last_trace") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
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

            item(key = "protected_vs_limits") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = ProvenanceEmerald, modifier = Modifier.size(18.dp))
                            Text("What ByteLab's Sandbox Protects", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        SandboxLimitations.protectedBoundaries.forEach { line ->
                            Text("• $line", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Info, contentDescription = null, tint = SignalAmber, modifier = Modifier.size(18.dp))
                            Text("Realistic OS Limitations", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        SandboxLimitations.realisticLimitations.forEach { line ->
                            Text("• $line", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            item(key = "audit_header") {
                Text(
                    text = "Sandbox Audit Trail (${auditLog.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (auditLog.isEmpty()) {
                item(key = "audit_empty") {
                    Text(
                        text = "No sandbox events recorded yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(auditLog, key = { it.id }) { event ->
                    val statusColor = when (event.status) {
                        SandboxEventStatus.ISOLATED -> ProvenanceEmerald
                        SandboxEventStatus.ALLOWED -> ElectricCyan
                        SandboxEventStatus.BLOCKED, SandboxEventStatus.TERMINATED -> AlertRose
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(statusColor))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${event.operation} • ${event.targetName}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = event.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = timeFmt.format(Date(event.timestampMs)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SandboxSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
