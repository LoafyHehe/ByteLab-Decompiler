package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.Warning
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.nativecore.BloodBenchmarkResult
import com.example.core.nativecore.BloodBridge
import com.example.ui.theme.CxTileCrimson
import com.example.ui.theme.ProvenanceEmerald
import com.example.ui.theme.SignalAmber
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun BloodBenchmarkCard(
    cardColor: androidx.compose.ui.graphics.Color,
    border: BorderStroke,
    dark: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val available = remember { BloodBridge.isAvailable }
    var isRunning by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<BloodBenchmarkResult?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val badgeColor = if (available) ProvenanceEmerald else SignalAmber
    val badgeBg = badgeColor.copy(alpha = if (dark) 0.22f else 0.14f)
    val iconTint = if (available) CxTileCrimson else SignalAmber
    val iconBg = iconTint.copy(alpha = if (dark) 0.22f else 0.13f)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("blood_benchmark_card"),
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
                        .background(iconBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Speed,
                        contentDescription = stringResource(R.string.blood_bench_title),
                        tint = iconTint,
                        modifier = Modifier.size(if (compact) 20.dp else 22.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.blood_bench_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.blood_bench_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = badgeBg
                ) {
                    Text(
                        text = if (available) {
                            stringResource(R.string.blood_bench_status_loaded)
                        } else {
                            stringResource(R.string.blood_bench_status_missing)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeColor,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            if (!available) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = SignalAmber.copy(alpha = if (dark) 0.14f else 0.10f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = SignalAmber,
                            modifier = Modifier.size(16.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.blood_bench_missing_note),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            BloodBridge.lastError?.let { err ->
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = result != null) {
                result?.let { r ->
                    val throughput = if (r.elapsedMs > 0.0) {
                        (r.iterations.toDouble() / 1_000_000.0) / (r.elapsedMs / 1000.0)
                    } else {
                        0.0
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ProvenanceEmerald.copy(alpha = if (dark) 0.14f else 0.10f),
                        border = BorderStroke(1.dp, ProvenanceEmerald.copy(alpha = 0.30f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("blood_benchmark_result")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = String.format(Locale.US, "%.2f ms", r.elapsedMs),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = ProvenanceEmerald
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (r.checksumMatchesReference) {
                                        Icon(
                                            imageVector = Icons.Rounded.VerifiedUser,
                                            contentDescription = "Checksum matches reference",
                                            tint = ProvenanceEmerald,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                    Text(
                                        text = String.format(Locale.US, "%.1f M iters/s", throughput),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                BloodStatPair(label = "Checksum", value = r.checksum.toString())
                                BloodStatPair(label = "Hits", value = r.hits.toString())
                                BloodStatPair(label = "Sample", value = r.sampleLabel)
                                BloodStatPair(label = "ABI", value = "v${r.abiVersion}")
                            }
                        }
                    }
                }
            }

            errorMessage?.let { err ->
                Text(
                    text = "${stringResource(R.string.blood_bench_error_prefix)} $err",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Button(
                onClick = {
                    if (isRunning) return@Button
                    errorMessage = null
                    isRunning = true
                    scope.launch {
                        val bench = withContext(Dispatchers.Default) {
                            BloodBridge.runScanBenchmark(BloodBridge.DEFAULT_ITERATIONS)
                        }
                        if (bench != null) {
                            result = bench
                        } else {
                            errorMessage = BloodBridge.lastError ?: "Unknown JNI error"
                        }
                        isRunning = false
                    }
                },
                enabled = available && !isRunning,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("run_blood_benchmark_button")
            ) {
                if (isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.blood_bench_running))
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Speed,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.blood_bench_run_button))
                }
            }
        }
    }
}

@Composable
private fun BloodStatPair(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
