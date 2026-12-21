package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Rule
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.engine.BenchmarkResult
import com.example.core.engine.CorpusValidationReport
import com.example.core.engine.MemorySnapshot
import com.example.core.engine.ReferenceCorpusManager
import com.example.core.engine.ResourceManager
import com.example.data.ProjectEntity
import com.example.ui.components.FrameworkBadge
import com.example.ui.components.MemoryGaugeStrip
import com.example.ui.components.SectionHeader
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ProvenanceEmerald
import com.example.ui.theme.SignalAmber

@Composable
fun CorpusMemoryScreen(
    activeProject: ProjectEntity?,
    memorySnapshot: MemorySnapshot,
    corpusIndex: ReferenceCorpusManager.ReferenceCorpusIndex,
    validationReport: CorpusValidationReport?,
    benchmarkResult: BenchmarkResult?,
    onValidateClick: () -> Unit,
    onRunBenchmarkClick: () -> Unit,
    onClearCachesClick: () -> Unit,
    onSimulateTrimClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Adaptive Memory Envelope Section
        item(key = "mem_hdr") {
            SectionHeader(title = stringResource(R.string.memory_budget_title), icon = Icons.Rounded.Memory)
        }

        item(key = "mem_gauge") {
            MemoryGaugeStrip(memorySnapshot)
        }

        item(key = "mem_actions") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onRunBenchmarkClick,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("run_benchmark_button"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Benchmark", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onSimulateTrimClick,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("simulate_trim_button"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(stringResource(R.string.action_trim_memory), maxLines = 1)
                }
                OutlinedButton(
                    onClick = onClearCachesClick,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("clear_caches_button"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }
        }

        // Measured Benchmark Results (live telemetry — never fabricated)
        if (benchmarkResult != null) {
            item(key = "bench_card") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Measured Memory Snapshot (${benchmarkResult.durationMs} ms)",
                            style = MaterialTheme.typography.titleSmall,
                            color = ElectricCyan
                        )
                        BenchmarkRow("Baseline heap", "%.2f MB".format(benchmarkResult.idleHeapMb))
                        BenchmarkRow("Archive inspection delta", "+%.2f MB".format(benchmarkResult.archiveInspectionDeltaMb))
                        BenchmarkRow("DEX indexing delta", "+%.2f MB".format(benchmarkResult.dexIndexingDeltaMb))
                        BenchmarkRow("Native inspection delta", "+%.2f MB".format(benchmarkResult.nativeInspectionDeltaMb))
                        BenchmarkRow("Class decompile delta", "+%.2f MB".format(benchmarkResult.classDecompilationDeltaMb))
                        BenchmarkRow("Streaming export delta", "+%.2f MB".format(benchmarkResult.exportStreamDeltaMb))
                        BenchmarkRow("Total process PSS", "%.2f MB".format(benchmarkResult.totalPssMb))
                        BenchmarkRow("Recovered post-op", "%.2f MB".format(benchmarkResult.postOperationRecoveredMb))
                        BenchmarkRow(
                            "Rust native core",
                            if (com.example.core.nativecore.NativeBridge.isAvailable) "Loaded (libbytelab_core.so)" else "Not packaged — Kotlin fallback"
                        )
                        val executedOps = com.example.core.nativecore.NativeBridge.executedNativeOperations()
                        BenchmarkRow(
                            "Native ops run",
                            if (executedOps.isEmpty()) "0 (Kotlin fallback used)" else executedOps.sorted().joinToString(", ")
                        )
                        Text(
                            text = benchmarkResult.notes,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
        }

        // Engineering Target Table
        item(key = "targets") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = "Engineering Targets (Not Guarantees)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    ResourceManager.componentTargets.forEach { (comp, target) ->
                        BenchmarkRow(comp, target)
                    }
                }
            }
        }

        // Corpus Validation Section
        item(key = "val_hdr") {
            Spacer(modifier = Modifier.height(4.dp))
            SectionHeader(
                title = "Reconstruction Validator",
                icon = Icons.Rounded.Rule,
                trailing = {
                    OutlinedButton(
                        onClick = onValidateClick,
                        enabled = activeProject != null,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("validate_corpus_button"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Validate", maxLines = 1)
                    }
                }
            )
        }

        if (validationReport != null) {
            item(key = "val_report") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, ProvenanceEmerald.copy(alpha = 0.45f))
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Template: ${validationReport.matchedTemplateId}",
                                style = MaterialTheme.typography.titleSmall,
                                color = ProvenanceEmerald
                            )
                            Text(
                                text = "${(validationReport.overallScore * 100).toInt()}%",
                                style = MaterialTheme.typography.titleSmall,
                                color = ProvenanceEmerald,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        AccuracyBar("Package hierarchy", validationReport.packageHierarchyAccuracy)
                        AccuracyBar("Class identification", validationReport.classIdentificationAccuracy)
                        AccuracyBar("Resource mapping", validationReport.resourceIdentificationAccuracy)
                        AccuracyBar("Asset extraction", validationReport.assetExtractionAccuracy)
                        AccuracyBar("Framework match", validationReport.frameworkIdentificationAccuracy)
                        AccuracyBar("Folder structure", validationReport.folderStructureAccuracy)
                        Text(
                            text = "Matched: ${validationReport.matchedSignals.size} • Missing: ${validationReport.missingSignals.size} • Corpus v${validationReport.corpusVersion}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Reference Corpus Browser
        item(key = "corpus_hdr") {
            Spacer(modifier = Modifier.height(4.dp))
            SectionHeader(
                title = "${stringResource(R.string.corpus_title)} v${corpusIndex.corpusVersion}",
                icon = Icons.Rounded.Storage,
                trailing = {
                    Text(
                        text = "${corpusIndex.templates.size} fixtures",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            )
        }

        items(corpusIndex.templates, key = { it.id }) { template ->
            val statusColor = when {
                template.compileStatus.contains("Compiled", ignoreCase = true) &&
                    !template.compileStatus.contains("Not", ignoreCase = true) -> ProvenanceEmerald
                else -> SignalAmber
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = template.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        FrameworkBadge(template.language)
                    }
                    Text(
                        text = "CI Status: ${template.compileStatus}",
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor
                    )
                    Text(
                        text = template.provenanceExpectation,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Dirs: ${template.expectedDirectories.joinToString(", ")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = ElectricCyan.copy(alpha = 0.85f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Backend Capabilities Summary
        item(key = "backends_hdr") {
            Spacer(modifier = Modifier.height(4.dp))
            SectionHeader(title = stringResource(R.string.backends_title), icon = Icons.Rounded.Science)
        }

        items(corpusIndex.backendCapabilities, key = { it.backendId }) { cap ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(cap.displayName, style = MaterialTheme.typography.titleSmall, color = ElectricCyan)
                        Text(cap.recoveryFidelity, style = MaterialTheme.typography.labelSmall, color = SignalAmber)
                    }
                    Text(cap.primaryRole, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(cap.limitations, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun BenchmarkRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun AccuracyBar(label: String, score: Float) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("${(score * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
        }
        LinearProgressIndicator(
            progress = { score.coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp)),
            color = if (score >= 0.8f) ProvenanceEmerald else SignalAmber,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
        )
    }
}
