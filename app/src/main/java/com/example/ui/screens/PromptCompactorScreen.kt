package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.engine.PromptCompactor
import com.example.ui.theme.AlertRose
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.ProvenanceEmerald
import com.example.ui.viewmodel.AiWorkspaceViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PromptCompactorScreen(
    viewModel: AiWorkspaceViewModel,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val input by viewModel.promptInput.collectAsStateWithLifecycle()
    val mode by viewModel.compactionMode.collectAsStateWithLifecycle()
    val state by viewModel.compactionState.collectAsStateWithLifecycle()
    var resultTab by remember { mutableIntStateOf(0) }

    val exportText = (state as? AiWorkspaceViewModel.CompactionUiState.Ready)?.result?.compactedText.orEmpty()
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null && exportText.isNotEmpty()) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(exportText.toByteArray(Charsets.UTF_8))
                }
                onMessage("Compacted prompt exported")
            }.onFailure { err ->
                onMessage("Export failed: ${err.message ?: err::class.simpleName}")
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Prompt Compactor", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Reduce token cost while preserving instructions",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("compactor_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Mode selector
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PromptCompactor.CompactionMode.entries.forEach { m ->
                    FilterChip(
                        selected = mode == m,
                        onClick = { viewModel.selectCompactionMode(m) },
                        label = { Text(m.label) },
                        leadingIcon = if (m == PromptCompactor.CompactionMode.GEMINI_SEMANTIC) {
                            { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp)) }
                        } else null,
                        modifier = Modifier.testTag("compactor_mode_${m.name.lowercase()}")
                    )
                }
            }
            Text(
                text = mode.description,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = input,
                onValueChange = { viewModel.updatePromptInput(it) },
                label = { Text("Original prompt, docs, or context") },
                placeholder = { Text("Paste lengthy instructions, requirements, or technical context...") },
                minLines = 6,
                maxLines = 14,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("compactor_input_field")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val estTokens = remember(input) { PromptCompactor.estimateTokens(input) }
                Text(
                    text = "Est. input: $estTokens tokens (${input.length} chars)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (input.isNotEmpty()) {
                        TextButton(onClick = { viewModel.updatePromptInput("") }) {
                            Text("Clear")
                        }
                    }
                    Button(
                        onClick = { viewModel.runCompaction() },
                        modifier = Modifier.testTag("compactor_run_button")
                    ) {
                        Icon(Icons.Rounded.Compress, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Compact")
                    }
                }
            }

            when (val cur = state) {
                is AiWorkspaceViewModel.CompactionUiState.Idle -> Unit
                is AiWorkspaceViewModel.CompactionUiState.Streaming -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Streaming Gemini compaction…", style = MaterialTheme.typography.labelLarge)
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            if (cur.partialText.isNotBlank()) {
                                Text(
                                    text = cur.partialText,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            TextButton(onClick = { viewModel.cancelCompaction() }) {
                                Text("Cancel")
                            }
                        }
                    }
                }
                is AiWorkspaceViewModel.CompactionUiState.Error -> {
                    Surface(
                        color = AlertRose.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.Warning, contentDescription = null, tint = AlertRose)
                            Text(cur.message, style = MaterialTheme.typography.bodySmall, color = AlertRose)
                        }
                    }
                }
                is AiWorkspaceViewModel.CompactionUiState.Ready -> {
                    val res = cur.result
                    val pctLabel = "%.1f%%".format(res.reductionPercent)
                    val allKept = res.preservedCount == res.totalInvariantCount
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Compaction Metrics", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Surface(
                                    color = ProvenanceEmerald.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(
                                        text = "-$pctLabel (${res.tokensSaved} tok saved)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ProvenanceEmerald,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                MetricPill("Original", "${res.originalTokens} tok", Modifier.weight(1f))
                                MetricPill("Compacted", "${res.compactedTokens} tok", Modifier.weight(1f))
                                MetricPill(
                                    "Invariants",
                                    "${res.preservedCount}/${res.totalInvariantCount}",
                                    Modifier.weight(1f)
                                )
                            }
                            if (!allKept) {
                                Surface(
                                    color = SignalAmber.copy(alpha = 0.15f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Review before using: ${res.totalInvariantCount - res.preservedCount} technical token(s) did not appear verbatim in the compacted output.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SignalAmber,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("Compacted Prompt", res.compactedText))
                                        onMessage("Compacted prompt copied")
                                    },
                                    modifier = Modifier.testTag("compactor_copy_button")
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Copy")
                                }
                                OutlinedButton(
                                    onClick = { exportLauncher.launch("compacted_prompt.txt") },
                                    modifier = Modifier.testTag("compactor_export_button")
                                ) {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Export")
                                }
                            }
                        }
                    }

                    SecondaryTabRow(selectedTabIndex = resultTab) {
                        Tab(selected = resultTab == 0, onClick = { resultTab = 0 }, text = { Text("Compacted") })
                        Tab(selected = resultTab == 1, onClick = { resultTab = 1 }, text = { Text("Original") })
                        Tab(selected = resultTab == 2, onClick = { resultTab = 2 }, text = { Text("Diff") })
                        Tab(selected = resultTab == 3, onClick = { resultTab = 3 }, text = { Text("Checks") })
                    }

                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            when (resultTab) {
                                0 -> Text(
                                    text = res.compactedText,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace
                                )
                                1 -> Text(
                                    text = res.originalText,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace
                                )
                                2 -> {
                                    res.diffLines.forEach { d ->
                                        val (prefix, color) = when (d.type) {
                                            PromptCompactor.CompactionDiffLine.DiffType.ADDED -> "+ " to ProvenanceEmerald
                                            PromptCompactor.CompactionDiffLine.DiffType.REMOVED -> "- " to AlertRose
                                            PromptCompactor.CompactionDiffLine.DiffType.KEPT -> "  " to MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                        Text(
                                            text = "$prefix${d.text}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = color
                                        )
                                    }
                                }
                                3 -> {
                                    res.appliedActions.forEach { a ->
                                        Text("• $a", style = MaterialTheme.typography.bodySmall)
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    if (res.invariants.isEmpty()) {
                                        Text(
                                            "No specialized technical tokens (paths, code blocks, URLs, numeric limits) detected.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        res.invariants.forEach { inv ->
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (inv.preserved) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                                                    contentDescription = null,
                                                    tint = if (inv.preserved) ProvenanceEmerald else AlertRose,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Text(
                                                    text = "[${inv.category}] ${inv.token}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = FontFamily.Monospace
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricPill(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
