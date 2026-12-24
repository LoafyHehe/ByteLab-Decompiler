package com.example.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.engine.PromptCompactor
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

@Composable
fun DesktopPromptCompactorScreen(
    onBack: () -> Unit,
    onToast: (String) -> Unit
) {
    var input by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(PromptCompactor.CompactionMode.BALANCED) }
    var result by remember { mutableStateOf<PromptCompactor.CompactionResult?>(null) }
    var tab by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Prompt Compactor", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "Deterministic local compaction on Desktop (Gemini cloud compaction via Firebase AI Logic is available on Android).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(onClick = onBack) { Text("Back") }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                PromptCompactor.CompactionMode.BALANCED,
                PromptCompactor.CompactionMode.TECHNICAL_STRICT
            ).forEach { m ->
                FilterChip(
                    selected = mode == m,
                    onClick = { mode = m },
                    label = { Text(m.label) }
                )
            }
        }

        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            label = { Text("Original prompt, documentation, or context") },
            minLines = 7,
            maxLines = 15,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Est. input: ${PromptCompactor.estimateTokens(input)} tokens (${input.length} chars)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { input = ""; result = null }) { Text("Clear") }
                Button(onClick = {
                    if (input.isBlank()) {
                        onToast("Enter prompt text first.")
                    } else {
                        result = PromptCompactor.compact(input, mode)
                    }
                }) { Text("Compact Prompt") }
            }
        }

        result?.let { res ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Original: ${res.originalTokens} tok  →  Compacted: ${res.compactedTokens} tok  •  Saved: ${res.tokensSaved} tok (${"%.1f".format(res.reductionPercent)}%)  •  Invariants: ${res.preservedCount}/${res.totalInvariantCount}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Button(onClick = {
                        runCatching {
                            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(res.compactedText), null)
                            onToast("Compacted prompt copied to clipboard")
                        }
                    }) { Text("Copy") }
                }
            }

            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Compacted") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Original") })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Diff") })
                Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("Checks") })
            }

            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    when (tab) {
                        0 -> Text(res.compactedText, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                        1 -> Text(res.originalText, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                        2 -> res.diffLines.forEach { d ->
                            val (prefix, col) = when (d.type) {
                                PromptCompactor.CompactionDiffLine.DiffType.ADDED -> "+ " to Color(0xFF10B981)
                                PromptCompactor.CompactionDiffLine.DiffType.REMOVED -> "- " to Color(0xFFEF4444)
                                PromptCompactor.CompactionDiffLine.DiffType.KEPT -> "  " to MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Text("$prefix${d.text}", color = col, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                        }
                        3 -> {
                            res.appliedActions.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                            Spacer(Modifier.height(4.dp))
                            res.invariants.forEach { inv ->
                                val mark = if (inv.preserved) "[OK]" else "[MISSING]"
                                Text("$mark ${inv.category}: ${inv.token}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
