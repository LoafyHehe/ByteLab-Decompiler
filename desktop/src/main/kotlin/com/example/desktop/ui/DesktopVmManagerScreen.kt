package com.example.desktop.ui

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import com.example.core.engine.VmArchitecture
import com.example.core.engine.VmNetworkMode
import com.example.core.engine.VmProfile
import com.example.core.engine.VmProfileValidator
import com.example.core.engine.VmRuntimeStatus
import com.example.desktop.DesktopQemuManager

@Composable
fun DesktopVmManagerScreen(
    onBack: () -> Unit,
    onToast: (String) -> Unit
) {
    val caps = remember { DesktopQemuManager.detectHost() }
    var profiles by remember { mutableStateOf(DesktopQemuManager.store.loadAll()) }
    var showCreate by remember { mutableStateOf(false) }

    fun persist(next: List<VmProfile>) {
        profiles = next
        DesktopQemuManager.store.saveAll(next)
    }

    if (showCreate) {
        var name by remember { mutableStateOf("ByteLab-VM") }
        var arch by remember { mutableStateOf(VmArchitecture.X86_64) }
        var cores by remember { mutableIntStateOf(2) }
        var ramMb by remember { mutableIntStateOf(2048) }
        var diskGb by remember { mutableIntStateOf(16) }
        var isoPath by remember { mutableStateOf("") }
        var net by remember { mutableStateOf(VmNetworkMode.ISOLATED_USER) }

        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Create Virtual Machine") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VmArchitecture.entries.forEach { a ->
                            FilterChip(selected = arch == a, onClick = { arch = a }, label = { Text(a.name) })
                        }
                    }
                    Text("CPU Cores: $cores")
                    Slider(value = cores.toFloat(), onValueChange = { cores = it.toInt() }, valueRange = 1f..8f, steps = 6)
                    Text("RAM: $ramMb MB")
                    Slider(value = ramMb.toFloat(), onValueChange = { ramMb = (it.toInt() / 256) * 256 }, valueRange = 512f..16384f)
                    Text("Disk: $diskGb GB (qcow2)")
                    Slider(value = diskGb.toFloat(), onValueChange = { diskGb = it.toInt() }, valueRange = 4f..128f)
                    OutlinedTextField(value = isoPath, onValueChange = { isoPath = it }, label = { Text("ISO Path (optional)") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        VmNetworkMode.entries.forEach { nm ->
                            FilterChip(selected = net == nm, onClick = { net = nm }, label = { Text(nm.label) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val p = VmProfile(
                        name = name.trim(),
                        arch = arch,
                        cpuCores = cores,
                        memoryMb = ramMb,
                        diskSizeGb = diskGb,
                        isoPath = isoPath.trim().ifBlank { null },
                        networkMode = net
                    )
                    val err = VmProfileValidator.validate(p)
                    if (err != null) onToast(err) else {
                        persist(profiles + p)
                        showCreate = false
                    }
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } }
        )
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Virtual Machine Manager (QEMU)", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    if (caps.isReady) "QEMU ready • Accel: ${caps.accelerationBackend}"
                    else "QEMU not detected in PATH or Program Files (install qemu-system-x86_64 & qemu-img).",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (caps.isReady) Color(0xFF10B981) else Color(0xFFF59E0B)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { showCreate = true }) { Text("New VM") }
                OutlinedButton(onClick = onBack) { Text("Back") }
            }
        }

        if (!caps.isReady) {
            Surface(
                color = Color(0xFFF59E0B).copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "ByteLab uses real QEMU virtualization and never simulates fake guest operating systems. Install QEMU for Windows/Linux/macOS to boot VMs and manage qcow2 snapshots.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(profiles, key = { it.id }) { vm ->
                val running = DesktopQemuManager.isRunning(vm.id)
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("${vm.name}  [${if (running) "RUNNING" else vm.status.label}]", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${vm.arch.label} • ${vm.cpuCores} vCPU • ${vm.memoryMb} MB • ${vm.diskSizeGb} GB • ${vm.networkMode.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (vm.snapshots.isNotEmpty()) {
                                Text("Snapshots: ${vm.snapshots.joinToString { it.name }}", style = MaterialTheme.typography.labelSmall)
                            }
                            vm.lastError?.let {
                                Text(it, style = MaterialTheme.typography.labelSmall, color = Color(0xFFEF4444))
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        if (running) {
                            Button(
                                onClick = {
                                    DesktopQemuManager.stopVm(vm.id)
                                    persist(profiles.map { if (it.id == vm.id) it.copy(status = VmRuntimeStatus.STOPPED) else it })
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444))
                            ) { Text("Stop") }
                        } else {
                            Button(onClick = {
                                val res = DesktopQemuManager.startVm(vm, caps) { code ->
                                    persist(profiles.map {
                                        if (it.id == vm.id) it.copy(status = if (code == 0) VmRuntimeStatus.STOPPED else VmRuntimeStatus.ERROR) else it
                                    })
                                }
                                res.onSuccess { updated ->
                                    persist(profiles.map { if (it.id == vm.id) updated else it })
                                }.onFailure { err ->
                                    onToast(err.message ?: "Failed to start VM")
                                    persist(profiles.map { if (it.id == vm.id) it.copy(status = VmRuntimeStatus.ERROR, lastError = err.message) else it })
                                }
                            }) { Text("Start") }
                        }
                        Spacer(Modifier.width(6.dp))
                        OutlinedButton(onClick = {
                            val res = DesktopQemuManager.createSnapshot(vm, "snap_${vm.snapshots.size + 1}", caps)
                            res.onSuccess { updated ->
                                persist(profiles.map { if (it.id == vm.id) updated else it })
                                onToast("Snapshot created")
                            }.onFailure { err -> onToast(err.message ?: "Snapshot failed") }
                        }) { Text("Snapshot") }
                        Spacer(Modifier.width(6.dp))
                        OutlinedButton(onClick = {
                            DesktopQemuManager.deleteVmFiles(vm)
                            persist(profiles.filterNot { it.id == vm.id })
                        }) { Text("Delete") }
                    }
                }
            }
        }
    }
}
