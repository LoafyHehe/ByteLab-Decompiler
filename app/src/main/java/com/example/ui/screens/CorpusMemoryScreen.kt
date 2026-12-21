package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Rule
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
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
import com.example.core.nativecore.NativeBridge
import com.example.data.ProjectEntity
import com.example.ui.components.CxTopBar
import com.example.ui.components.FrameworkBadge
import com.example.ui.components.MemoryGaugeStrip
import com.example.ui.components.SectionHeader
import com.example.ui.components.rememberBounceInteraction
import com.example.ui.theme.ProvenanceEmerald
import com.example.ui.theme.SignalAmber

@Composable
fun CorpusMemoryScreen(
    activeProject: ProjectEntity?,
    memorySnapshot: MemorySnapshot,
    corpusIndex: ReferenceCorpusManager.ReferenceCorpusIndex,
    validationReport: CorpusValidationReport?,
    benchmarkResult: BenchmarkResult?,
    onBack: () -> Unit,
    onValidateClick: () -> Unit,
    onRunBenchmarkClick: () -> Unit,
    onClearCachesClick: () -> Unit,
    onSimulateTrimClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        CxTopBar(title = "Memory & Corpus", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            item(key = "mem_section") {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SectionHeader(title = stringResource(R.string.memory_budget_title), icon = Icons.Rounded.Memory)
                    MemoryGaugeStrip(memorySnapshot)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val (benchSrc, benchScale) = rememberBounceInteraction(0.93f)
                        val (trimSrc, trimScale) = rememberBounceInteraction(0.93f)
                        val (clearSrc, clearScale) = rememberBounceInteraction(0.92f)
                        Button(
                            onClick = onRunBenchmarkClick,
                            interactionSource = benchSrc,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .graphicsLayer { scaleX = benchScale; scaleY = benchScale }
                                .testTag("run_benchmark_button"),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Benchmark", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onSimulateTrimClick,
                            interactionSource = trimSrc,
                            modifier = Modifier
                                .height(48.dp)
                                .graphicsLayer { scaleX = trimScale; scaleY = trimScale }
                                .testTag("simulate_trim_button"),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(stringResource(R.string.action_trim_memory), maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onClearCachesClick,
                            interactionSource = clearSrc,
                            modifier = Modifier
                                .height(48.dp)
                                .graphicsLayer { scaleX = clearScale; scaleY = clearScale }
                                .testTag("clear_caches_button"),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(Icons.Rounded.CleaningServices, contentDescription = "Clear cache", modifier = Modifier.size(18.dp))
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }

            if (benchmarkResult != null) {
                item(key = "bench_card") {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = "Measured Memory Snapshot (${benchmarkResult.durationMs} ms)",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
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
                            if (NativeBridge.isAvailable) "Loaded (libbytelab_core.so)" else "Not packaged — Kotlin fallback"
                        )
                        val executedOps = NativeBridge.executedNativeOperations()
                        BenchmarkRow(
                            "Native ops run",
                            if (executedOps.isEmpty()) "0 (Kotlin fallback used)" else executedOps.sorted().joinToString(", ")
                        )
                        Text(
                            text = benchmarkResult.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                }
            }

            item(key = "targets") {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "Engineering Targets (Not Guarantees)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    ResourceManager.componentTargets.forEach { (comp, target) ->
                        BenchmarkRow(comp, target)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }

            item(key = "val_hdr") {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SectionHeader(
                        title = "Reconstruction Validator",
                        icon = Icons.Rounded.Rule,
                        trailing = {
                            val (valSrc, valScale) = rememberBounceInteraction(0.93f)
                            OutlinedButton(
                                onClick = onValidateClick,
                                enabled = activeProject != null,
                                interactionSource = valSrc,
                                modifier = Modifier
                                    .height(48.dp)
                                    .graphicsLayer { scaleX = valScale; scaleY = valScale }
                                    .testTag("validate_corpus_button"),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("Validate", maxLines = 1)
                            }
                        }
                    )
                    if (validationReport != null) {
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
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }

            item(key = "corpus_hdr") {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    SectionHeader(
                        title = "${stringResource(R.string.corpus_title)} v${corpusIndex.corpusVersion}",
                        icon = Icons.Rounded.Storage,
                        trailing = {
                            Text(
                                text = "${corpusIndex.templates.size} fixtures",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    )
                }
            }

            items(corpusIndex.templates, key = { it.id }) { template ->
                val statusColor = if (
                    template.compileStatus.contains("Compiled", ignoreCase = true) &&
                    !template.compileStatus.contains("Not", ignoreCase = true)
                ) ProvenanceEmerald else SignalAmber
                Column(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = template.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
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
                            color = statusColor,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = template.provenanceExpectation,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Dirs: ${template.expectedDirectories.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }

            item(key = "backends_hdr") {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    SectionHeader(title = stringResource(R.string.backends_title), icon = Icons.Rounded.Science)
                }
            }

            items(corpusIndex.backendCapabilities, key = { it.backendId }) { cap ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(cap.displayName, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            Text(cap.recoveryFidelity, style = MaterialTheme.typography.labelSmall, color = SignalAmber, fontWeight = FontWeight.Medium)
                        }
                        Text(cap.primaryRole, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                        Text(cap.limitations, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun AccuracyBar(label: String, score: Float) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("${(score * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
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
