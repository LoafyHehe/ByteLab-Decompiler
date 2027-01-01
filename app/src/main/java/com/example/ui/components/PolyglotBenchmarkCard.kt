package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.nativecore.FastCppBridge
import com.example.core.nativecore.NativeBridge
import com.example.core.nativecore.NativeScanBenchResult
import com.example.core.nativecore.ZigBridge
import com.example.ui.theme.CxTileAmber
import com.example.ui.theme.CxTileCobalt
import com.example.ui.theme.CxTileEmerald
import com.example.ui.theme.CxTileOrange
import com.example.ui.theme.ProvenanceEmerald
import com.example.ui.theme.SignalAmber
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class PolyglotBenchRow(
    val label: String,
    val tint: Color,
    val result: NativeScanBenchResult
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PolyglotBenchmarkCard(
    cardColor: Color,
    border: BorderStroke,
    dark: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val rustOk = remember { NativeBridge.isAvailable }
    val cppOk = remember { FastCppBridge.isAvailable }
    val zigOk = remember { ZigBridge.isAvailable }
    var isRunning by remember { mutableStateOf(false) }
    var rows by remember { mutableStateOf<List<PolyglotBenchRow>>(emptyList()) }

    val nativeCount = (if (rustOk) 1 else 0) + (if (cppOk) 1 else 0) + (if (zigOk) 1 else 0)
    val badgeColor = if (nativeCount > 0) ProvenanceEmerald else SignalAmber
    val iconTint = if (nativeCount > 0) CxTileCobalt else SignalAmber

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("polyglot_benchmark_card"),
        shape = RoundedCornerShape(22.dp),
        color = cardColor,
        shadowElevation = if (dark) 0.dp else 2.dp,
        border = border
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (compact) 12.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(if (compact) 38.dp else 44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(iconTint.copy(alpha = if (dark) 0.22f else 0.13f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Speed,
                        contentDescription = stringResource(R.string.polyglot_bench_title),
                        tint = iconTint,
                        modifier = Modifier.size(if (compact) 20.dp else 22.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.polyglot_bench_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.polyglot_bench_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = badgeColor.copy(alpha = if (dark) 0.22f else 0.14f)
                ) {
                    Text(
                        text = if (nativeCount > 0) "$nativeCount/3 native" else stringResource(R.string.polyglot_bench_fallback),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeColor,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                EngineStatusChip("Rust Core", rustOk, CxTileOrange, dark)
                EngineStatusChip("C++20 SIMD", cppOk, CxTileCobalt, dark)
                EngineStatusChip("Zig Kernel", zigOk, CxTileAmber, dark)
                EngineStatusChip("Kotlin JVM", true, CxTileEmerald, dark)
            }

            AnimatedVisibility(visible = rows.isNotEmpty()) {
                val jvmMs = rows.firstOrNull { it.label.startsWith("Kotlin") }?.result?.elapsedMs ?: 0.0
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    rows.forEach { row ->
                        val throughput = if (row.result.elapsedMs > 0.0) {
                            (row.result.iterations.toDouble() / 1_000_000.0) / (row.result.elapsedMs / 1000.0)
                        } else 0.0
                        val speedupText = if (jvmMs > 0.0 && row.result.elapsedMs > 0.0 && !row.label.startsWith("Kotlin")) {
                            String.format(Locale.US, " (%.1fx)", jvmMs / row.result.elapsedMs)
                        } else ""
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = row.tint.copy(alpha = if (dark) 0.14f else 0.09f),
                            border = BorderStroke(1.dp, row.tint.copy(alpha = 0.28f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    if (row.result.checksumMatchesReference) {
                                        Icon(
                                            imageVector = Icons.Rounded.VerifiedUser,
                                            contentDescription = "Verified checksum",
                                            tint = ProvenanceEmerald,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    Text(
                                        text = row.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "%.2f ms • %.0f M/s%s",
                                        row.result.elapsedMs,
                                        throughput,
                                        speedupText
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = row.tint
                                )
                            }
                        }
                    }
                }
            }

            Button(
                onClick = {
                    if (isRunning) return@Button
                    isRunning = true
                    scope.launch {
                        val measured = withContext(Dispatchers.Default) {
                            buildList {
                                NativeBridge.runScanBenchmark(16_000_000L)?.let {
                                    add(PolyglotBenchRow("Rust Core", CxTileOrange, it))
                                }
                                FastCppBridge.runScanBenchmark(16_000_000L)?.let {
                                    val simdLabel = if (it.simd == "neon") "C++20 NEON" else "C++20"
                                    add(PolyglotBenchRow(simdLabel, CxTileCobalt, it))
                                }
                                ZigBridge.runScanBenchmark(16_000_000L)?.let {
                                    add(PolyglotBenchRow("Zig Kernel", CxTileAmber, it))
                                }
                                add(PolyglotBenchRow("Kotlin JVM", CxTileEmerald, runKotlinScanBench(16_000_000L)))
                            }.sortedBy { it.result.elapsedMs }
                        }
                        rows = measured
                        isRunning = false
                    }
                },
                enabled = !isRunning,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("run_polyglot_benchmark_button")
            ) {
                if (isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.polyglot_bench_running))
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Speed,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.polyglot_bench_run_button))
                }
            }
        }
    }
}

@Composable
private fun EngineStatusChip(label: String, loaded: Boolean, tint: Color, dark: Boolean) {
    val activeColor = if (loaded) tint else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    Surface(
        shape = RoundedCornerShape(50),
        color = activeColor.copy(alpha = if (dark) 0.18f else 0.10f),
        border = BorderStroke(0.8.dp, activeColor.copy(alpha = 0.35f))
    ) {
        Text(
            text = if (loaded) "$label • On" else "$label • Off",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = activeColor,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        )
    }
}

private fun runKotlinScanBench(iterations: Long): NativeScanBenchResult {
    val t0 = System.nanoTime()
    var state = 0x1AB00004L
    var checksum = 0L
    var hits = 0L
    var b0 = 0
    var b1 = 0
    var b2 = 0
    var b3 = 0
    var i = 0L
    while (i < iterations) {
        state = ((state * 1664525L) + 1013904223L) and 0xFFFFFFFFL
        val byteVal = ((state ushr 16) and 0xFFL).toInt()
        b0 = b1
        b1 = b2
        b2 = b3
        b3 = byteVal
        checksum = (checksum + byteVal) and 0xFFFFFFFFL
        if (classifyMagicJvm(b0, b1, b2, b3) != 0) hits++
        i++
    }
    val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
    return NativeScanBenchResult(
        engine = "kotlin_jvm",
        abiVersion = 1,
        iterations = iterations,
        checksum = checksum,
        hits = hits,
        sampleCode = 6,
        elapsedMs = elapsedMs
    )
}

private fun classifyMagicJvm(b0: Int, b1: Int, b2: Int, b3: Int): Int {
    if (b0 == 0x64 && b1 == 0x65 && b2 == 0x78 && b3 == 0x0A) return 1
    if (b0 == 0x7F && b1 == 0x45 && b2 == 0x4C && b3 == 0x46) return 2
    if (b0 == 0x4D && b1 == 0x5A) return 3
    if (b0 == 0xCF && b1 == 0xFA && b2 == 0xED && b3 == 0xFE) return 4
    if (b0 == 0x50 && b1 == 0x4B && b2 == 0x03 && b3 == 0x04) return 5
    if (b0 == 0x47 && b1 == 0x44 && b2 == 0x50 && b3 == 0x43) return 6
    if (b0 == 0x47 && b1 == 0x44 && b2 == 0x53 && b3 == 0x43) return 7
    if (b0 == 0x52 && b1 == 0x53 && b2 == 0x52 && b3 == 0x43) return 8
    if (b0 == 0x47 && b1 == 0x53 && b2 == 0x54 && b3 == 0x32) return 9
    if (b0 == 0x00 && b1 == 0x61 && b2 == 0x73 && b3 == 0x6D) return 10
    if (b0 == 0x1B && b1 == 0x4C && b2 == 0x75 && b3 == 0x61) return 11
    if (b0 == 0x43 && b1 == 0x57 && b2 == 0x53) return 12
    if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) return 13
    if (b0 == 0x4F && b1 == 0x67 && b2 == 0x67 && b3 == 0x53) return 14
    return 0
}
