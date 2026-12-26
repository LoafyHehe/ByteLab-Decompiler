package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.engine.MediaSignatureDetector
import com.example.core.engine.ScanProfilerSnapshot
import com.example.core.engine.SpriteSheetSlicer
import com.example.ui.theme.AlertRose
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ProvenanceEmerald
import com.example.ui.theme.SignalAmber
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * Floating live scan speed & memory profiler overlay (#21).
 */
@Composable
fun LiveScanProfilerOverlay(
    snapshot: ScanProfilerSnapshot,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        shadowElevation = 6.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("scan_profiler_overlay")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    Text(
                        text = if (snapshot.isActive) "Live Profiler • ${snapshot.phaseLabel}" else "Profiler • ${snapshot.phaseLabel}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close profiler", modifier = Modifier.size(18.dp))
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                ProfilerStat("Speed", String.format(Locale.US, "%.2f MB/s", snapshot.throughputMbPerSec))
                ProfilerStat("Files", "${snapshot.filesProcessed}")
                ProfilerStat("Cache", "${snapshot.cacheHitRatePct}%")
                ProfilerStat("Time", "${snapshot.elapsedMs} ms")
            }
            val heapFrac = if (snapshot.jvmMaxMb > 0L) (snapshot.jvmUsedMb.toFloat() / snapshot.jvmMaxMb.toFloat()).coerceIn(0f, 1f) else 0f
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Memory, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(14.dp))
                LinearProgressIndicator(
                    progress = { heapFrac },
                    modifier = Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(4.dp))
                )
                Text(
                    "${snapshot.jvmUsedMb}/${snapshot.jvmMaxMb} MB",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ProfilerStat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Hex magic-byte verification card + optional side-by-side raw hex dump (#6 + .import + .ogv).
 */
@Composable
fun HexSignatureInspectorPanel(
    signature: MediaSignatureDetector.DetectedSignature,
    hexDump: String,
    modifier: Modifier = Modifier
) {
    val badgeColor = when {
        signature.extensionMismatch -> AlertRose
        signature.isHeaderConfirmed -> ProvenanceEmerald
        else -> SignalAmber
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF0E1117).copy(alpha = 0.96f),
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.55f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("hex_signature_panel")
    ) {
        Column(
            modifier = Modifier
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (signature.extensionMismatch) Icons.Rounded.WarningAmber else Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = badgeColor,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = signature.displayName,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "Magic: ${signature.magicHex}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = ElectricCyan
                    )
                }
            }

            if (signature.isImportWrapped) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = ElectricCyan.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = "Wrapped .import file detected → real extension .${signature.effectiveExtension.ifBlank { "?" }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = ElectricCyan,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            signature.mismatchNote?.let { note ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = AlertRose.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = note,
                        style = MaterialTheme.typography.labelSmall,
                        color = AlertRose,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }

            signature.oggInfo?.let { ogg ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color.White.copy(alpha = 0.08f)
                ) {
                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Ogg Container • ${ogg.codec}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                        val details = buildList {
                            if (ogg.width > 0 && ogg.height > 0) add("${ogg.width}×${ogg.height}")
                            if (ogg.fps > 0.0) add(String.format(Locale.US, "%.2f fps", ogg.fps))
                            if (ogg.sampleRate > 0) add("${ogg.sampleRate} Hz")
                            if (ogg.channels > 0) add("${ogg.channels} ch")
                            add("${ogg.pageCount} pages")
                        }.joinToString(" • ")
                        Text(details, style = MaterialTheme.typography.labelSmall, color = Color.LightGray)
                    }
                }
            }

            signature.godotImport?.let { gi ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color.White.copy(alpha = 0.07f)
                ) {
                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Godot Import Metadata", style = MaterialTheme.typography.labelMedium, color = Color.White, fontWeight = FontWeight.SemiBold)
                        gi.importer?.let { Text("Importer: $it", style = MaterialTheme.typography.labelSmall, color = Color.LightGray) }
                        gi.sourceFile?.let { Text("Source: $it", style = MaterialTheme.typography.labelSmall, color = Color.LightGray) }
                        gi.importedPath?.let { Text("Target: $it", style = MaterialTheme.typography.labelSmall, color = ElectricCyan) }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.45f))
                    .horizontalScroll(rememberScrollState())
                    .padding(8.dp)
            ) {
                Text(
                    text = hexDump,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = Color(0xFFD1D5DB)
                )
            }
        }
    }
}

/**
 * Interactive Audio Waveform Visualizer & A–B Loop Marker bar (#9).
 */
@Composable
fun AudioWaveformAndLoopBar(
    amplitudes: List<Float>,
    positionMs: Long,
    durationMs: Long,
    loopStartMs: Long?,
    loopEndMs: Long?,
    onSeekTo: (Long) -> Unit,
    onSetLoopA: () -> Unit,
    onSetLoopB: () -> Unit,
    onClearLoop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val safeDuration = durationMs.coerceAtLeast(1L)
    val playFrac = (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    val aFrac = loopStartMs?.let { (it.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f) }
    val bFrac = loopEndMs?.let { (it.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f) }
    val primary = MaterialTheme.colorScheme.primary

    Column(modifier = modifier.fillMaxWidth().testTag("audio_waveform_bar"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White.copy(alpha = 0.08f))
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(52.dp)) {
                val bars = if (amplitudes.isEmpty()) List(48) { 0.25f + (it % 5) * 0.14f } else amplitudes
                val step = size.width / bars.size.coerceAtLeast(1)
                val barW = (step * 0.62f).coerceAtLeast(2f)

                if (aFrac != null && bFrac != null && bFrac > aFrac) {
                    drawRect(
                        color = SignalAmber.copy(alpha = 0.22f),
                        topLeft = Offset(size.width * aFrac, 0f),
                        size = Size(size.width * (bFrac - aFrac), size.height)
                    )
                }

                bars.forEachIndexed { i, amp ->
                    val frac = i.toFloat() / bars.size.coerceAtLeast(1).toFloat()
                    val h = (amp.coerceIn(0.08f, 1f) * size.height)
                    val x = i * step + (step - barW) / 2f
                    val y = (size.height - h) / 2f
                    drawRect(
                        color = if (frac <= playFrac) primary else Color.White.copy(alpha = 0.34f),
                        topLeft = Offset(x, y),
                        size = Size(barW, h)
                    )
                }

                // Playhead line
                drawLine(
                    color = Color.White,
                    start = Offset(size.width * playFrac, 0f),
                    end = Offset(size.width * playFrac, size.height),
                    strokeWidth = 2.dp.toPx()
                )
                aFrac?.let { af ->
                    drawLine(SignalAmber, Offset(size.width * af, 0f), Offset(size.width * af, size.height), strokeWidth = 2.5.dp.toPx())
                }
                bFrac?.let { bf ->
                    drawLine(ElectricCyan, Offset(size.width * bf, 0f), Offset(size.width * bf, size.height), strokeWidth = 2.5.dp.toPx())
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onSetLoopA,
                modifier = Modifier.weight(1f).height(48.dp).testTag("loop_a_button")
            ) {
                Text(if (loopStartMs != null) "A: ${loopStartMs / 1000}s" else "Set A", maxLines = 1)
            }
            OutlinedButton(
                onClick = onSetLoopB,
                modifier = Modifier.weight(1f).height(48.dp).testTag("loop_b_button")
            ) {
                Text(if (loopEndMs != null) "B: ${loopEndMs / 1000}s" else "Set B", maxLines = 1)
            }
            if (loopStartMs != null || loopEndMs != null) {
                TextButton(
                    onClick = onClearLoop,
                    modifier = Modifier.height(48.dp).testTag("loop_clear_button")
                ) {
                    Text("Clear")
                }
            }
        }
    }
}

/**
 * Interactive Sprite Sheet Slicer dialog (#8): previews grid overlay and saves sliced PNG frames.
 */
@Composable
fun SpriteSheetSlicerDialog(
    sourceName: String,
    bitmap: Bitmap,
    imageBitmap: ImageBitmap,
    outputDir: File,
    onExportComplete: (Int, File) -> Unit,
    onDismiss: () -> Unit
) {
    var rows by remember { mutableIntStateOf(2) }
    var cols by remember { mutableIntStateOf(2) }
    var marginPx by remember { mutableIntStateOf(0) }
    var spacingPx by remember { mutableIntStateOf(0) }
    var statusText by remember { mutableStateOf<String?>(null) }

    val frames = remember(bitmap.width, bitmap.height, rows, cols, marginPx, spacingPx) {
        SpriteSheetSlicer.computeFrames(bitmap.width, bitmap.height, rows, cols, marginPx, spacingPx)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.GridOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Sprite Sheet Slicer")
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "${bitmap.width}×${bitmap.height} px • ${frames.size} frames (${frames.firstOrNull()?.width ?: 0}×${frames.firstOrNull()?.height ?: 0} px each)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF141821))
                ) {
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = sourceName,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxWidth().height(190.dp)
                    )
                    Canvas(modifier = Modifier.fillMaxWidth().height(190.dp)) {
                        val sx = size.width / bitmap.width.coerceAtLeast(1).toFloat()
                        val sy = size.height / bitmap.height.coerceAtLeast(1).toFloat()
                        for (f in frames) {
                            drawRect(
                                color = Color(0xFF38BDF8),
                                topLeft = Offset(f.x * sx, f.y * sy),
                                size = Size(f.width * sx, f.height * sy),
                                style = Stroke(width = 1.5.dp.toPx())
                            )
                        }
                    }
                }

                StepperRow("Rows", rows, onDec = { if (rows > 1) rows-- }, onInc = { if (rows < 16) rows++ })
                StepperRow("Columns", cols, onDec = { if (cols > 1) cols-- }, onInc = { if (cols < 16) cols++ })
                StepperRow("Margin (px)", marginPx, onDec = { if (marginPx > 0) marginPx-- }, onInc = { if (marginPx < 64) marginPx += 2 })
                StepperRow("Spacing (px)", spacingPx, onDec = { if (spacingPx > 0) spacingPx-- }, onInc = { if (spacingPx < 64) spacingPx += 2 })

                statusText?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = ProvenanceEmerald)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val base = MediaSignatureDetector.stripImportSuffix(sourceName).substringBeforeLast('.').ifBlank { "sprite" }
                    val targetDir = File(outputDir, "${base}_sliced_${rows}x${cols}")
                    targetDir.mkdirs()
                    var saved = 0
                    for (f in frames) {
                        runCatching {
                            val sub = Bitmap.createBitmap(bitmap, f.x, f.y, f.width, f.height)
                            val outFile = File(targetDir, String.format(Locale.US, "%s_%02d.png", base, f.index))
                            FileOutputStream(outFile).use { fos ->
                                sub.compress(Bitmap.CompressFormat.PNG, 100, fos)
                            }
                            if (sub !== bitmap) sub.recycle()
                            saved++
                        }
                    }
                    statusText = "Saved $saved frames to ${targetDir.name}/"
                    onExportComplete(saved, targetDir)
                },
                modifier = Modifier.testTag("slice_export_button")
            ) {
                Text("Slice ${frames.size} PNGs")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun StepperRow(label: String, value: Int, onDec: () -> Unit, onInc: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(onClick = onDec) { Icon(Icons.Rounded.Remove, contentDescription = "Decrease $label") }
            Text("$value", fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, modifier = Modifier.width(28.dp))
            IconButton(onClick = onInc) { Icon(Icons.Rounded.Add, contentDescription = "Increase $label") }
        }
    }
}
