package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.engine.VmArchitecture
import com.example.core.engine.VmNetworkMode
import com.example.core.engine.VmProfile
import com.example.core.engine.VmProfileStore
import com.example.core.engine.VmProfileValidator
import com.example.core.engine.VmRuntimeStatus
import com.example.ui.theme.SignalAmber
import java.io.File

/**
 * Android Virtual Machine Profile Manager.
 *
 * Strictly honest about host capabilities: unrooted Android devices do not expose
 * hardware KVM/hypervisor execution to standard apps, so VM boot/snapshot execution
 * runs via QEMU on ByteLab Desktop. This screen manages reusable VM profile configs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VmManagerScreen(
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val store = remember(context) {
        VmProfileStore(File(context.filesDir, "vm_profiles.json"))
    }
    var profiles by remember { mutableStateOf(store.loadAll()) }
    var showCreateDialog by remember { mutableStateOf(false) }

    fun persist(next: List<VmProfile>) {
        profiles = next
        store.saveAll(next)
    }

    if (showCreateDialog) {
        var vmName by remember { mutableStateOf("Sandbox-Lab") }
        var arch by remember { mutableStateOf(VmArchitecture.X86_64) }
        var cores by remember { mutableIntStateOf(2) }
        var ramMb by remember { mutableIntStateOf(2048) }
        var diskGb by remember { mutableIntStateOf(16) }
        var netMode by remember { mutableStateOf(VmNetworkMode.ISOLATED_USER) }
        var isoPath by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("New VM Profile") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = vmName,
                        onValueChange = { vmName = it },
                        label = { Text("VM Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("vm_name_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VmArchitecture.entries.forEach { a ->
                            FilterChip(
                                selected = arch == a,
                                onClick = { arch = a },
                                label = { Text(a.name) }
                            )
                        }
                    }
                    Text("CPU Cores: $cores", style = MaterialTheme.typography.labelMedium)
                    Slider(value = cores.toFloat(), onValueChange = { cores = it.toInt() }, valueRange = 1f..8f, steps = 6)
                    Text("Memory: $ramMb MB", style = MaterialTheme.typography.labelMedium)
                    Slider(value = ramMb.toFloat(), onValueChange = { ramMb = (it.toInt() / 256) * 256 }, valueRange = 512f..8192f)
                    Text("Disk: $diskGb GB", style = MaterialTheme.typography.labelMedium)
                    Slider(value = diskGb.toFloat(), onValueChange = { diskGb = it.toInt() }, valueRange = 4f..128f)
                    OutlinedTextField(
                        value = isoPath,
                        onValueChange = { isoPath = it },
                        label = { Text("ISO Path (optional, used on Desktop)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        VmNetworkMode.entries.forEach { nm ->
                            FilterChip(
                                selected = netMode == nm,
                                onClick = { netMode = nm },
                                label = { Text(nm.label.substringBefore(' ')) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val candidate = VmProfile(
                            name = vmName.trim(),
                            arch = arch,
                            cpuCores = cores,
                            memoryMb = ramMb,
                            diskSizeGb = diskGb,
                            isoPath = isoPath.trim().ifBlank { null },
                            networkMode = netMode,
                            status = VmRuntimeStatus.UNSUPPORTED_HOST
                        )
                        val err = VmProfileValidator.validate(candidate)
                        if (err != null) {
                            onMessage(err)
                        } else {
                            persist(profiles + candidate)
                            showCreateDialog = false
                            onMessage("VM profile saved")
                        }
                    },
                    modifier = Modifier.testTag("vm_save_button")
                ) { Text("Save Profile") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") }
            }
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Virtual Machines", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("QEMU profiles & host capability", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("vm_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateDialog = true },
                modifier = Modifier.testTag("vm_create_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Create VM profile")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Surface(
                    color = SignalAmber.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = SignalAmber)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Android Host Restriction", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Unrooted Android blocks KVM/hardware virtualization for standard apps. ByteLab never simulates fake OS boots. You can define and manage VM profiles here; full QEMU boot, snapshots, and ISO mounting run on ByteLab Desktop (Windows/Linux/macOS).",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }

            if (profiles.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.Computer, contentDescription = null, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("No VM profiles yet", style = MaterialTheme.typography.titleSmall)
                        Text("Tap + to save a CPU/RAM/disk/network profile for Desktop QEMU.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                items(profiles, key = { it.id }) { vm ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Computer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(vm.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${vm.arch.label} • ${vm.cpuCores} vCPU • ${vm.memoryMb} MB • ${vm.diskSizeGb} GB",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    "Network: ${vm.networkMode.label} • Boot requires Desktop QEMU",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SignalAmber
                                )
                            }
                            IconButton(onClick = { persist(profiles.filterNot { it.id == vm.id }) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete VM profile")
                            }
                        }
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(72.dp)) }
        }
    }
}
