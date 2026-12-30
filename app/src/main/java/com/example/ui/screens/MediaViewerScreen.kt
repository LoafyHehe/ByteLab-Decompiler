package com.example.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Hexagon
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.core.engine.DeviceFileBrowser
import com.example.core.engine.DeviceFileEntry
import com.example.core.engine.DeviceFileTools
import com.example.core.engine.MediaSignatureDetector
import com.example.ui.components.AudioWaveformAndLoopBar
import com.example.ui.components.HexSignatureInspectorPanel
import com.example.ui.components.MissingImportCompanionCard
import com.example.ui.components.SpriteSheetSlicerDialog
import com.example.ui.components.VlcAudioFallbackController
import com.example.ui.components.VlcVideoPlayerView
import com.example.ui.components.bounceClick
import com.example.ui.components.formatBytes
import com.example.ui.components.unwrapMediaToCacheFile
import com.example.ui.theme.CxSkyBottom
import com.example.ui.theme.CxSkyTop
import com.example.ui.theme.CxTileOrange
import com.example.ui.theme.CxTileTeal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class MediaViewerKind {
    IMAGE,
    AUDIO,
    VIDEO
}

private data class AudioMetadataInfo(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val bitrateKbps: Int = 0,
    val art: ImageBitmap? = null
)

private data class QuadResolution(
    val uri: Uri,
    val sig: MediaSignatureDetector.DetectedSignature,
    val hex: String,
    val kind: MediaViewerKind,
    val missingCompanion: Boolean
)

/**
 * Built-in CX-style Image Viewer, Music/Audio Player, and Video Player powered by
 * Coil and Media3 ExoPlayer. Supports local files, content URIs, and media inside ZIP archives.
 */
@Composable
fun MediaViewerScreen(
    entry: DeviceFileEntry,
    playlist: List<DeviceFileEntry>,
    fileSizeUnit: String,
    onBack: () -> Unit,
    onSelectItem: (DeviceFileEntry) -> Unit,
    onShare: (DeviceFileEntry) -> Unit,
    onOpenExternal: (DeviceFileEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val initialKind = remember(entry.name) {
        when {
            DeviceFileTools.isImageFile(entry.name) -> MediaViewerKind.IMAGE
            DeviceFileTools.isVideoFile(entry.name) -> MediaViewerKind.VIDEO
            else -> MediaViewerKind.AUDIO
        }
    }

    var resolvedUri by remember(entry.id) { mutableStateOf<Uri?>(null) }
    var resolvedKind by remember(entry.id) { mutableStateOf(initialKind) }
    var detectedSig by remember(entry.id) { mutableStateOf<MediaSignatureDetector.DetectedSignature?>(null) }
    var hexDumpText by remember(entry.id) { mutableStateOf("") }
    var missingImportCompanion by remember(entry.id) { mutableStateOf(false) }
    var showHexPanel by remember { mutableStateOf(false) }
    var resolving by remember(entry.id) { mutableStateOf(true) }
    var showInfo by remember { mutableStateOf(false) }

    LaunchedEffect(entry.id) {
        resolving = true
        missingImportCompanion = false
        val outcome = withContext(Dispatchers.IO) {
            val baseUri = DeviceFileTools.resolvePlayableUri(context, entry, context.cacheDir)
                ?: return@withContext null

            var finalUri = baseUri
            var sig: MediaSignatureDetector.DetectedSignature
            var hexBytes: ByteArray
            var isMissingCompanion = false

            if (baseUri.scheme == "file" && baseUri.path != null) {
                var activeFile = File(baseUri.path!!)
                sig = MediaSignatureDetector.detectFile(activeFile)

                if (sig.formatId == "godot_import") {
                    val archivePath = entry.archiveInternalPath
                    val zipPath = entry.localPath
                    val importText = if (activeFile.length() in 1L..65_536L) {
                        runCatching { activeFile.readText(StandardCharsets.UTF_8) }.getOrNull().orEmpty()
                    } else ""
                    val previewDir = File(context.cacheDir, "zip_media_preview").apply { mkdirs() }
                    val companion: File? = if (archivePath != null && zipPath != null) {
                        val zipFile = File(zipPath)
                        val compZipPath = MediaSignatureDetector.resolveGodotImportCompanionInZip(
                            zipFile = zipFile,
                            archiveInternalPath = archivePath,
                            importText = importText
                        )
                        if (compZipPath != null) {
                            val safeName = compZipPath.substringAfterLast('/').replace(Regex("""[^A-Za-z0-9._-]"""), "_")
                            val compOut = File(previewDir, "${zipFile.name.hashCode()}_${compZipPath.hashCode()}_$safeName")
                            val ready = (compOut.exists() && compOut.length() > 0L) ||
                                DeviceFileBrowser(context).extractSingleZipEntry(zipFile, compZipPath, compOut)
                            if (ready) compOut else null
                        } else {
                            com.example.core.engine.GodotAndUnityParser.extractGodotImportCompanionFromArchivePck(
                                zipFile = zipFile,
                                importFileName = entry.name,
                                importText = importText,
                                cacheOutDir = previewDir
                            )
                        }
                    } else {
                        MediaSignatureDetector.resolveCompanionFile(activeFile)
                            ?: com.example.core.engine.GodotAndUnityParser.extractGodotImportCompanionFromNearbyLocalPck(
                                importFile = activeFile,
                                importText = importText,
                                cacheOutDir = previewDir
                            )
                    }

                    if (companion != null && companion.exists()) {
                        val compSig = MediaSignatureDetector.detectFile(companion)
                        sig = compSig.copy(isImportWrapped = true, godotImport = sig.godotImport)
                        activeFile = companion
                    } else {
                        isMissingCompanion = true
                    }
                }

                hexBytes = runCatching {
                    activeFile.inputStream().use { it.readNBytes(65_536) }
                }.getOrNull() ?: ByteArray(0)

                if (!isMissingCompanion) {
                    val unwrapped = unwrapMediaToCacheFile(activeFile, sig, context.cacheDir)
                    if (unwrapped.absolutePath != activeFile.absolutePath && sig.embeddedPayloadOffset > 0) {
                        val unwrappedSig = MediaSignatureDetector.detectFile(unwrapped)
                        sig = unwrappedSig.copy(
                            displayName = sig.displayName,
                            isImportWrapped = sig.isImportWrapped,
                            godotImport = sig.godotImport,
                            embeddedPayloadOffset = sig.embeddedPayloadOffset
                        )
                    }
                    finalUri = Uri.fromFile(unwrapped)
                } else {
                    finalUri = Uri.fromFile(activeFile)
                }
            } else {
                // SAF / content:// URI path
                val rawBytes = runCatching {
                    context.contentResolver.openInputStream(baseUri)?.use { it.readNBytes(65_536) }
                }.getOrNull() ?: ByteArray(0)
                hexBytes = rawBytes
                sig = MediaSignatureDetector.detectBytes(
                    rawBytes,
                    entry.name,
                    entry.sizeBytes.coerceAtLeast(rawBytes.size.toLong())
                )
                if (sig.formatId == "godot_import") {
                    isMissingCompanion = true
                } else {
                    val effExt = MediaSignatureDetector.effectiveExtension(entry.name)
                    val shouldMaterialize = sig.embeddedPayloadOffset > 0 ||
                        sig.formatId == "ogv" ||
                        sig.formatId == "godot_ogv" ||
                        sig.suggestedExtension == "ogv" ||
                        effExt in setOf("ogv", "ogm") ||
                        MediaSignatureDetector.isImportFile(entry.name)
                    if (shouldMaterialize) {
                        val ext = sig.suggestedExtension.ifBlank { effExt }.ifBlank { "bin" }
                        val outDir = File(context.cacheDir, "unwrapped_media").apply { mkdirs() }
                        val dest = File(outDir, "saf_${baseUri.toString().hashCode()}_${entry.sizeBytes}_${sig.embeddedPayloadOffset}.$ext")
                        val ready = (dest.exists() && dest.length() > 0L) || runCatching {
                            context.contentResolver.openInputStream(baseUri)?.use { input ->
                                if (sig.embeddedPayloadOffset > 0) {
                                    var remaining = sig.embeddedPayloadOffset.toLong()
                                    while (remaining > 0L) {
                                        val skipped = input.skip(remaining)
                                        if (skipped <= 0L) {
                                            if (input.read() < 0) break
                                            remaining -= 1L
                                        } else {
                                            remaining -= skipped
                                        }
                                    }
                                }
                                dest.outputStream().use { out -> input.copyTo(out) }
                            }
                            dest.exists() && dest.length() > 0L
                        }.getOrDefault(false)
                        if (ready) {
                            val fileSig = MediaSignatureDetector.detectFile(dest)
                            sig = fileSig.copy(
                                displayName = if (sig.embeddedPayloadOffset > 0) sig.displayName else fileSig.displayName,
                                isImportWrapped = sig.isImportWrapped,
                                godotImport = sig.godotImport,
                                embeddedPayloadOffset = sig.embeddedPayloadOffset
                            )
                            finalUri = Uri.fromFile(dest)
                        }
                    }
                }
            }

            val hex = MediaSignatureDetector.formatHexDump(hexBytes, bytesPerRow = 8, maxBytes = 512)
            val realKind = when (sig.category) {
                MediaSignatureDetector.MediaCategory.IMAGE -> MediaViewerKind.IMAGE
                MediaSignatureDetector.MediaCategory.VIDEO -> MediaViewerKind.VIDEO
                MediaSignatureDetector.MediaCategory.AUDIO -> MediaViewerKind.AUDIO
                else -> initialKind
            }
            QuadResolution(finalUri, sig, hex, realKind, isMissingCompanion)
        }
        if (outcome != null) {
            resolvedUri = outcome.uri
            detectedSig = outcome.sig
            hexDumpText = outcome.hex
            resolvedKind = outcome.kind
            missingImportCompanion = outcome.missingCompanion
        } else {
            resolvedUri = null
            missingImportCompanion = false
        }
        resolving = false
    }

    val currentIndex = remember(playlist, entry.id) {
        playlist.indexOfFirst { it.id == entry.id }.coerceAtLeast(0)
    }
    val canPrev = playlist.size > 1 && currentIndex > 0
    val canNext = playlist.size > 1 && currentIndex < playlist.lastIndex

    // Always restore portrait orientation when leaving the media viewer
    DisposableEffect(Unit) {
        onDispose {
            (context as? Activity)?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    BackHandler { onBack() }

    if (showInfo) {
        MediaInfoDialog(
            entry = entry,
            resolvedUri = resolvedUri,
            fileSizeUnit = fileSizeUnit,
            onDismiss = { showInfo = false }
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0A0F14))
            .testTag("media_viewer_root")
    ) {
        when {
            resolving -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Text(
                        text = "Inspecting hex header & loading ${entry.name}…",
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            resolvedUri == null -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Unable to open ${entry.name}",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = onBack) { Text("Back") }
                        Button(onClick = { onOpenExternal(entry) }) { Text("Open With…") }
                    }
                }
            }
            missingImportCompanion && detectedSig != null -> {
                MissingImportCompanionCard(
                    entry = entry,
                    signature = detectedSig!!,
                    hexDump = hexDumpText,
                    showHexPanel = showHexPanel,
                    onToggleHexPanel = { showHexPanel = !showHexPanel },
                    onBack = onBack,
                    onInfo = { showInfo = true },
                    onShare = { onShare(entry) },
                    onOpenExternal = { onOpenExternal(entry) }
                )
            }
            resolvedKind == MediaViewerKind.IMAGE -> {
                BuiltInImageViewer(
                    entry = entry,
                    uri = resolvedUri!!,
                    positionLabel = if (playlist.size > 1) "${currentIndex + 1} / ${playlist.size}" else null,
                    signature = detectedSig,
                    hexDump = hexDumpText,
                    showHexPanel = showHexPanel,
                    onToggleHexPanel = { showHexPanel = !showHexPanel },
                    canPrev = canPrev,
                    canNext = canNext,
                    onPrev = { if (canPrev) onSelectItem(playlist[currentIndex - 1]) },
                    onNext = { if (canNext) onSelectItem(playlist[currentIndex + 1]) },
                    onBack = onBack,
                    onInfo = { showInfo = true },
                    onShare = { onShare(entry) },
                    onOpenExternal = { onOpenExternal(entry) }
                )
            }
            resolvedKind == MediaViewerKind.AUDIO -> {
                BuiltInAudioPlayer(
                    entry = entry,
                    uri = resolvedUri!!,
                    playlist = playlist,
                    currentIndex = currentIndex,
                    fileSizeUnit = fileSizeUnit,
                    signature = detectedSig,
                    hexDump = hexDumpText,
                    showHexPanel = showHexPanel,
                    onToggleHexPanel = { showHexPanel = !showHexPanel },
                    onBack = onBack,
                    onSelectItem = onSelectItem,
                    onInfo = { showInfo = true },
                    onShare = { onShare(entry) },
                    onOpenExternal = { onOpenExternal(entry) }
                )
            }
            resolvedKind == MediaViewerKind.VIDEO -> {
                val isOgvLike = detectedSig?.formatId == "ogv" ||
                    detectedSig?.formatId == "godot_ogv" ||
                    detectedSig?.suggestedExtension == "ogv" ||
                    MediaSignatureDetector.effectiveExtension(entry.name) in setOf("ogv", "ogm")
                if (isOgvLike) {
                    VlcVideoPlayerView(
                        entry = entry,
                        uri = resolvedUri!!,
                        signature = detectedSig,
                        hexDump = hexDumpText,
                        showHexPanel = showHexPanel,
                        onToggleHexPanel = { showHexPanel = !showHexPanel },
                        canPrev = canPrev,
                        canNext = canNext,
                        onPrev = { if (canPrev) onSelectItem(playlist[currentIndex - 1]) },
                        onNext = { if (canNext) onSelectItem(playlist[currentIndex + 1]) },
                        onBack = onBack,
                        onInfo = { showInfo = true },
                        onShare = { onShare(entry) },
                        onOpenExternal = { onOpenExternal(entry) }
                    )
                } else {
                    BuiltInVideoPlayer(
                        entry = entry,
                        uri = resolvedUri!!,
                        signature = detectedSig,
                        hexDump = hexDumpText,
                        showHexPanel = showHexPanel,
                        onToggleHexPanel = { showHexPanel = !showHexPanel },
                        canPrev = canPrev,
                        canNext = canNext,
                        onPrev = { if (canPrev) onSelectItem(playlist[currentIndex - 1]) },
                        onNext = { if (canNext) onSelectItem(playlist[currentIndex + 1]) },
                        onBack = onBack,
                        onInfo = { showInfo = true },
                        onShare = { onShare(entry) },
                        onOpenExternal = { onOpenExternal(entry) }
                    )
                }
            }
        }
    }
}

@Composable
private fun BuiltInImageViewer(
    entry: DeviceFileEntry,
    uri: Uri,
    positionLabel: String?,
    signature: MediaSignatureDetector.DetectedSignature?,
    hexDump: String,
    showHexPanel: Boolean,
    onToggleHexPanel: () -> Unit,
    canPrev: Boolean,
    canNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onBack: () -> Unit,
    onInfo: () -> Unit,
    onShare: () -> Unit,
    onOpenExternal: () -> Unit
) {
    val context = LocalContext.current
    var scale by remember(uri) { mutableFloatStateOf(1f) }
    var offsetX by remember(uri) { mutableFloatStateOf(0f) }
    var offsetY by remember(uri) { mutableFloatStateOf(0f) }
    var rotation by remember(uri) { mutableFloatStateOf(0f) }
    var chromeVisible by remember { mutableStateOf(true) }
    var slicerBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var imageDecodeFailed by remember(uri) { mutableStateOf(false) }

    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    slicerBitmap?.let { bmp ->
        SpriteSheetSlicerDialog(
            sourceName = entry.name,
            bitmap = bmp,
            imageBitmap = remember(bmp) { bmp.asImageBitmap() },
            outputDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "sliced_sprites"),
            onExportComplete = { _, _ -> },
            onDismiss = { slicerBitmap = null }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(uri) {
                detectTapGestures(
                    onTap = { chromeVisible = !chromeVisible },
                    onDoubleTap = {
                        if (scale > 1.1f) {
                            scale = 1f; offsetX = 0f; offsetY = 0f
                        } else {
                            scale = 2.5f
                        }
                    }
                )
            }
            .pointerInput(uri) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(1f, 5f)
                    scale = newScale
                    if (newScale > 1.02f) {
                        offsetX += pan.x
                        offsetY += pan.y
                    } else {
                        offsetX = 0f
                        offsetY = 0f
                    }
                }
            }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                AsyncImage(
                    model = uri,
                    contentDescription = entry.name,
                    contentScale = ContentScale.Fit,
                    onSuccess = { imageDecodeFailed = false },
                    onError = { imageDecodeFailed = true },
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offsetX
                            translationY = offsetY
                            rotationZ = rotation
                        }
                        .testTag("image_viewer_canvas")
                )
                if (imageDecodeFailed) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFF141C25).copy(alpha = 0.94f),
                        border = BorderStroke(1.dp, Color(0xFFFF8A80).copy(alpha = 0.45f)),
                        modifier = Modifier.align(Alignment.Center).padding(20.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Could not decode image bytes",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = signature?.displayName?.let {
                                    "Detected as $it, but Android's bitmap decoder rejected the stream. Inspect the hex header or open externally."
                                } ?: "The file may be a compressed engine texture or damaged image. Inspect the hex header or open externally.",
                                color = Color.LightGray,
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = onToggleHexPanel) { Text("Inspect Hex") }
                                Button(onClick = onOpenExternal) { Text("Open External") }
                            }
                        }
                    }
                }
            }
            if (showHexPanel && signature != null) {
                HexSignatureInspectorPanel(
                    signature = signature,
                    hexDump = hexDump,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(230.dp)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            val subtitle = buildString {
                append(signature?.displayName ?: positionLabel ?: entry.subtitleHint)
                if (signature?.extensionMismatch == true) append(" • ⚠ Mismatch")
            }
            ViewerTopBar(
                title = entry.name,
                subtitle = subtitle,
                statusTop = statusTop,
                onBack = onBack,
                onInfo = onInfo,
                onShare = onShare,
                onOpenExternal = onOpenExternal
            )
        }

        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(top = 6.dp, bottom = navBottom + 6.dp, start = 8.dp, end = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onPrev, enabled = canPrev) {
                    Icon(
                        Icons.Rounded.SkipPrevious,
                        contentDescription = "Previous image",
                        tint = if (canPrev) Color.White else Color.White.copy(alpha = 0.35f)
                    )
                }
                IconButton(onClick = { rotation = (rotation + 90f) % 360f }) {
                    Icon(
                        Icons.AutoMirrored.Rounded.RotateRight,
                        contentDescription = "Rotate 90 degrees",
                        tint = Color.White
                    )
                }
                IconButton(
                    onClick = onToggleHexPanel,
                    modifier = Modifier.testTag("media_hex_toggle")
                ) {
                    Icon(
                        Icons.Rounded.Hexagon,
                        contentDescription = "Toggle hex signature panel",
                        tint = if (showHexPanel) MaterialTheme.colorScheme.primary else Color.White
                    )
                }
                IconButton(
                    onClick = {
                        runCatching {
                            context.contentResolver.openInputStream(uri)?.use { stream ->
                                BitmapFactory.decodeStream(stream)
                            }
                        }.getOrNull()?.let { slicerBitmap = it }
                    },
                    modifier = Modifier.testTag("image_sprite_slicer_button")
                ) {
                    Icon(
                        Icons.Rounded.GridOn,
                        contentDescription = "Open sprite sheet slicer",
                        tint = Color.White
                    )
                }
                TextButton(onClick = { scale = 1f; offsetX = 0f; offsetY = 0f; rotation = 0f }) {
                    Text(
                        text = "${(scale * 100).toInt()}%",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                IconButton(onClick = onNext, enabled = canNext) {
                    Icon(
                        Icons.Rounded.SkipNext,
                        contentDescription = "Next image",
                        tint = if (canNext) Color.White else Color.White.copy(alpha = 0.35f)
                    )
                }
            }
        }
    }
}

@Composable
private fun BuiltInAudioPlayer(
    entry: DeviceFileEntry,
    uri: Uri,
    playlist: List<DeviceFileEntry>,
    currentIndex: Int,
    fileSizeUnit: String,
    signature: MediaSignatureDetector.DetectedSignature?,
    hexDump: String,
    showHexPanel: Boolean,
    onToggleHexPanel: () -> Unit,
    onBack: () -> Unit,
    onSelectItem: (DeviceFileEntry) -> Unit,
    onInfo: () -> Unit,
    onShare: () -> Unit,
    onOpenExternal: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var metadata by remember(uri) { mutableStateOf(AudioMetadataInfo()) }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isSeeking by remember { mutableStateOf(false) }
    var repeatOne by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(1f) }
    var errorText by remember(uri) { mutableStateOf<String?>(null) }
    var usingVlcFallback by remember(uri) { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var loopStartMs by remember(uri) { mutableStateOf<Long?>(null) }
    var loopEndMs by remember(uri) { mutableStateOf<Long?>(null) }
    var waveformBars by remember(uri) { mutableStateOf<List<Float>>(emptyList()) }

    val canPrev = playlist.size > 1 && currentIndex > 0
    val canNext = playlist.size > 1 && currentIndex < playlist.lastIndex

    LaunchedEffect(uri) {
        metadata = withContext(Dispatchers.IO) {
            readAudioMetadata(context, uri)
        }
        waveformBars = withContext(Dispatchers.IO) {
            runCatching {
                val stream = if (uri.scheme == "file" && uri.path != null) {
                    File(uri.path!!).inputStream()
                } else {
                    context.contentResolver.openInputStream(uri)
                }
                val bytes = stream?.use { it.readNBytes(120_000) } ?: ByteArray(0)
                if (bytes.isEmpty()) emptyList() else {
                    val buckets = 48
                    val step = (bytes.size / buckets).coerceAtLeast(1)
                    List(buckets) { i ->
                        var sum = 0L
                        val start = i * step
                        val end = (start + step).coerceAtMost(bytes.size)
                        for (j in start until end) sum += kotlin.math.abs(bytes[j].toInt())
                        ((sum.toFloat() / (end - start).coerceAtLeast(1)) / 90f).coerceIn(0.10f, 1f)
                    }
                }
            }.getOrDefault(emptyList())
        }
    }

    val player = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }
    val vlcFallback = remember(context) { VlcAudioFallbackController(context) }

    fun seekActive(targetMs: Long) {
        val clamped = targetMs.coerceAtLeast(0L)
        if (usingVlcFallback) {
            vlcFallback.seekTo(clamped)
            positionMs = clamped
        } else {
            player.seekTo(clamped)
        }
    }

    fun currentActivePosition(): Long =
        if (usingVlcFallback) vlcFallback.currentPositionMs() else player.currentPosition.coerceAtLeast(0L)

    DisposableEffect(player, vlcFallback, lifecycleOwner) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                if (!usingVlcFallback) isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (usingVlcFallback) return
                if (playbackState == Player.STATE_READY) {
                    durationMs = player.duration.coerceAtLeast(0L)
                }
                if (playbackState == Player.STATE_ENDED && !repeatOne && canNext) {
                    onSelectItem(playlist[currentIndex + 1])
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (usingVlcFallback) return
                usingVlcFallback = true
                errorText = null
                runCatching { player.stop() }
                val started = vlcFallback.play(
                    uri = uri,
                    speed = speed,
                    muted = muted,
                    onPlayingChanged = { playing -> isPlaying = playing },
                    onLengthChanged = { len -> if (len > 0L) durationMs = len },
                    onEnded = {
                        if (repeatOne) {
                            vlcFallback.seekTo(0L)
                            vlcFallback.resume()
                        } else if (canNext) {
                            onSelectItem(playlist[currentIndex + 1])
                        }
                    },
                    onError = { msg -> errorText = msg }
                )
                if (!started) {
                    errorText = error.localizedMessage ?: "Unsupported audio format."
                }
            }
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                player.pause()
                vlcFallback.pause()
            }
        }
        player.addListener(listener)
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            player.removeListener(listener)
            player.release()
            vlcFallback.release()
        }
    }

    LaunchedEffect(uri) {
        errorText = null
        usingVlcFallback = false
        vlcFallback.pause()
        positionMs = 0L
        durationMs = 0L
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        player.playWhenReady = true
    }

    LaunchedEffect(repeatOne) {
        player.repeatMode = if (repeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    LaunchedEffect(speed, usingVlcFallback) {
        player.setPlaybackSpeed(speed)
        if (usingVlcFallback) vlcFallback.setSpeed(speed)
    }

    LaunchedEffect(muted, usingVlcFallback) {
        player.volume = if (muted) 0f else 1f
        if (usingVlcFallback) vlcFallback.setMuted(muted)
    }

    LaunchedEffect(player, vlcFallback, usingVlcFallback, isPlaying, isSeeking, loopStartMs, loopEndMs) {
        while (true) {
            if (!isSeeking) {
                val cur = if (usingVlcFallback) vlcFallback.currentPositionMs() else player.currentPosition.coerceAtLeast(0L)
                positionMs = cur
                val dur = if (usingVlcFallback) vlcFallback.durationMs() else player.duration
                if (durationMs <= 0L && dur > 0L) {
                    durationMs = dur
                }
                if (usingVlcFallback) {
                    isPlaying = vlcFallback.isPlaying()
                }
                val a = loopStartMs
                val b = loopEndMs
                if (a != null && b != null && b > a + 200L && cur >= b) {
                    seekActive(a)
                }
            }
            delay(200L)
        }
    }

    if (showQueue) {
        AlertDialog(
            onDismissRequest = { showQueue = false },
            title = { Text("Playlist (${playlist.size} tracks)") },
            text = {
                LazyColumn(modifier = Modifier.height(300.dp)) {
                    itemsIndexed(playlist) { idx, track ->
                        val active = idx == currentIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent)
                                .clickable {
                                    showQueue = false
                                    onSelectItem(track)
                                }
                                .padding(horizontal = 10.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (active) Icons.Rounded.PlayArrow else Icons.Rounded.AudioFile,
                                contentDescription = null,
                                tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                )
                                Text(
                                    text = formatBytes(track.sizeBytes, fileSizeUnit),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQueue = false }) { Text("Close") }
            }
        )
    }

    val pulseTransition = rememberInfiniteTransition(label = "audio_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isPlaying) 1.05f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0E2A38), Color(0xFF0B161E), Color(0xFF080D12))
                )
            )
            .testTag("audio_player_root")
    ) {
        ViewerTopBar(
            title = "Now Playing",
            subtitle = buildString {
                if (playlist.size > 1) append("Track ${currentIndex + 1} of ${playlist.size}")
                else append(MediaSignatureDetector.effectiveExtension(entry.name).uppercase(Locale.US))
                if (usingVlcFallback) append(" • LibVLC")
            },
            statusTop = statusTop,
            onBack = onBack,
            onInfo = onInfo,
            onShare = onShare,
            onOpenExternal = onOpenExternal
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                shadowElevation = 18.dp,
                color = Color(0xFF143547),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                modifier = Modifier
                    .size(224.dp)
                    .scale(pulseScale)
            ) {
                val art = metadata.art
                if (art != null) {
                    Image(
                        bitmap = art,
                        contentDescription = "Album art",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, CxTileOrange))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AudioFile,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(86.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(26.dp))

            Text(
                text = metadata.title?.takeIf { it.isNotBlank() } ?: entry.name,
                color = Color.White,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            val sub = listOfNotNull(
                metadata.artist?.takeIf { it.isNotBlank() },
                metadata.album?.takeIf { it.isNotBlank() },
                if (metadata.bitrateKbps > 0) "${metadata.bitrateKbps} kbps" else null
            ).joinToString(" • ").ifBlank {
                "${entry.extension.uppercase(Locale.US)} • ${formatBytes(entry.sizeBytes, fileSizeUnit)}"
            }
            Text(
                text = sub,
                color = Color.White.copy(alpha = 0.72f),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            errorText?.let { err ->
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = err,
                    color = Color(0xFFFF8A80),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center
                )
            }
        }

        // Controls panel
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, bottom = navBottom + 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Slider(
                value = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f,
                onValueChange = { frac ->
                    isSeeking = true
                    positionMs = (frac * durationMs).toLong()
                },
                onValueChangeFinished = {
                    seekActive(positionMs)
                    isSeeking = false
                },
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                ),
                modifier = Modifier.fillMaxWidth().testTag("audio_seek_slider")
            )
            AudioWaveformAndLoopBar(
                amplitudes = waveformBars,
                positionMs = positionMs,
                durationMs = durationMs,
                loopStartMs = loopStartMs,
                loopEndMs = loopEndMs,
                onSeekTo = { seekActive(it) },
                onSetLoopA = { loopStartMs = positionMs },
                onSetLoopB = {
                    val b = positionMs
                    if (loopStartMs == null) loopStartMs = 0L
                    if (b > (loopStartMs ?: 0L)) loopEndMs = b
                },
                onClearLoop = { loopStartMs = null; loopEndMs = null }
            )
            if (showHexPanel && signature != null) {
                HexSignatureInspectorPanel(
                    signature = signature,
                    hexDump = hexDump,
                    modifier = Modifier.fillMaxWidth().height(170.dp)
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = DeviceFileTools.formatDurationMs(positionMs),
                    color = Color.White.copy(alpha = 0.75f),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = DeviceFileTools.formatDurationMs(durationMs),
                    color = Color.White.copy(alpha = 0.75f),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { if (canPrev) onSelectItem(playlist[currentIndex - 1]) }, enabled = canPrev) {
                    Icon(
                        Icons.Rounded.SkipPrevious,
                        contentDescription = "Previous track",
                        tint = if (canPrev) Color.White else Color.White.copy(alpha = 0.3f),
                        modifier = Modifier.size(30.dp)
                    )
                }
                IconButton(onClick = { seekActive(currentActivePosition() - 10_000L) }) {
                    Icon(
                        Icons.Rounded.Replay10,
                        contentDescription = "Back 10 seconds",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(66.dp)
                        .clip(CircleShape)
                        .bounceClick(pressedScale = 0.90f) {
                            if (usingVlcFallback) {
                                if (vlcFallback.isPlaying()) vlcFallback.pause() else vlcFallback.resume()
                            } else {
                                if (player.isPlaying) player.pause() else player.play()
                            }
                        }
                        .testTag("audio_play_pause_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color.White,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
                IconButton(onClick = {
                    val target = currentActivePosition() + 10_000L
                    seekActive(if (durationMs > 0L) target.coerceAtMost(durationMs) else target)
                }) {
                    Icon(
                        Icons.Rounded.Forward10,
                        contentDescription = "Forward 10 seconds",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
                IconButton(onClick = { if (canNext) onSelectItem(playlist[currentIndex + 1]) }, enabled = canNext) {
                    Icon(
                        Icons.Rounded.SkipNext,
                        contentDescription = "Next track",
                        tint = if (canNext) Color.White else Color.White.copy(alpha = 0.3f),
                        modifier = Modifier.size(30.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { repeatOne = !repeatOne }) {
                    Icon(
                        imageVector = if (repeatOne) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        contentDescription = "Toggle repeat",
                        tint = if (repeatOne) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.7f)
                    )
                }
                TextButton(onClick = {
                    speed = when (speed) {
                        1f -> 1.25f
                        1.25f -> 1.5f
                        1.5f -> 2f
                        2f -> 0.5f
                        else -> 1f
                    }
                }) {
                    Text(
                        text = "${speed}x",
                        color = if (speed != 1f) MaterialTheme.colorScheme.primary else Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                IconButton(onClick = { muted = !muted }) {
                    Icon(
                        imageVector = if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = "Toggle mute",
                        tint = if (muted) CxTileOrange else Color.White.copy(alpha = 0.7f)
                    )
                }
                IconButton(onClick = onToggleHexPanel, modifier = Modifier.testTag("audio_hex_toggle")) {
                    Icon(
                        imageVector = Icons.Rounded.Hexagon,
                        contentDescription = "Toggle hex signature panel",
                        tint = if (showHexPanel) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.75f)
                    )
                }
                IconButton(onClick = { showQueue = true }, enabled = playlist.size > 1) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = "Playlist queue",
                        tint = if (playlist.size > 1) Color.White else Color.White.copy(alpha = 0.3f)
                    )
                }
            }
        }
    }
}

@Composable
private fun BuiltInVideoPlayer(
    entry: DeviceFileEntry,
    uri: Uri,
    signature: MediaSignatureDetector.DetectedSignature?,
    hexDump: String,
    showHexPanel: Boolean,
    onToggleHexPanel: () -> Unit,
    canPrev: Boolean,
    canNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onBack: () -> Unit,
    onInfo: () -> Unit,
    onShare: () -> Unit,
    onOpenExternal: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var speed by remember { mutableFloatStateOf(1f) }
    var muted by remember { mutableStateOf(false) }
    var landscape by remember { mutableStateOf(false) }
    var resizeZoom by remember { mutableStateOf(false) }
    var useVlcFallback by remember(uri) { mutableStateOf(false) }

    if (useVlcFallback) {
        VlcVideoPlayerView(
            entry = entry,
            uri = uri,
            signature = signature,
            hexDump = hexDump,
            showHexPanel = showHexPanel,
            onToggleHexPanel = onToggleHexPanel,
            canPrev = canPrev,
            canNext = canNext,
            onPrev = onPrev,
            onNext = onNext,
            onBack = onBack,
            onInfo = onInfo,
            onShare = onShare,
            onOpenExternal = onOpenExternal
        )
        return
    }

    val player = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    DisposableEffect(player, lifecycleOwner) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                useVlcFallback = true
            }
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                player.pause()
            }
        }
        player.addListener(listener)
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(uri) {
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        player.playWhenReady = true
    }
    LaunchedEffect(speed) { player.setPlaybackSpeed(speed) }
    LaunchedEffect(muted) { player.volume = if (muted) 0f else 1f }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("video_player_root")
    ) {
        ViewerTopBar(
            title = entry.name,
            subtitle = signature?.displayName ?: entry.subtitleHint,
            statusTop = statusTop,
            onBack = onBack,
            onInfo = onInfo,
            onShare = onShare,
            onOpenExternal = onOpenExternal
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = true
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                },
                update = { view ->
                    view.player = player
                    view.resizeMode = if (resizeZoom) {
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    } else {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (showHexPanel && signature != null) {
            HexSignatureInspectorPanel(
                signature = signature,
                hexDump = hexDump,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0E141A))
                .padding(top = 6.dp, bottom = navBottom + 6.dp, start = 8.dp, end = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onPrev, enabled = canPrev) {
                Icon(
                    Icons.Rounded.SkipPrevious,
                    contentDescription = "Previous video",
                    tint = if (canPrev) Color.White else Color.White.copy(alpha = 0.3f)
                )
            }
            TextButton(onClick = {
                speed = when (speed) {
                    1f -> 1.25f
                    1.25f -> 1.5f
                    1.5f -> 2f
                    2f -> 0.5f
                    else -> 1f
                }
            }) {
                Text("${speed}x", color = if (speed != 1f) MaterialTheme.colorScheme.primary else Color.White)
            }
            IconButton(onClick = { muted = !muted }) {
                Icon(
                    if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = "Mute toggle",
                    tint = if (muted) CxTileOrange else Color.White
                )
            }
            IconButton(onClick = { resizeZoom = !resizeZoom }) {
                Icon(
                    Icons.Rounded.AspectRatio,
                    contentDescription = "Toggle fit or fill",
                    tint = if (resizeZoom) MaterialTheme.colorScheme.primary else Color.White
                )
            }
            IconButton(onClick = onToggleHexPanel, modifier = Modifier.testTag("video_hex_toggle")) {
                Icon(
                    Icons.Rounded.Hexagon,
                    contentDescription = "Toggle hex signature panel",
                    tint = if (showHexPanel) MaterialTheme.colorScheme.primary else Color.White
                )
            }
            IconButton(onClick = {
                landscape = !landscape
                (context as? Activity)?.requestedOrientation = if (landscape) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
            }) {
                Icon(
                    Icons.Rounded.ScreenRotation,
                    contentDescription = "Rotate screen",
                    tint = if (landscape) MaterialTheme.colorScheme.primary else Color.White
                )
            }
            IconButton(onClick = onNext, enabled = canNext) {
                Icon(
                    Icons.Rounded.SkipNext,
                    contentDescription = "Next video",
                    tint = if (canNext) Color.White else Color.White.copy(alpha = 0.3f)
                )
            }
        }
    }
}

@Composable
private fun ViewerTopBar(
    title: String,
    subtitle: String?,
    statusTop: androidx.compose.ui.unit.Dp,
    onBack: () -> Unit,
    onInfo: () -> Unit,
    onShare: () -> Unit,
    onOpenExternal: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(top = statusTop, start = 4.dp, end = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("media_back_button")) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(onClick = onInfo) {
            Icon(Icons.Rounded.Info, contentDescription = "Details", tint = Color.White)
        }
        IconButton(onClick = onShare) {
            Icon(Icons.Rounded.Share, contentDescription = "Share", tint = Color.White)
        }
        IconButton(onClick = onOpenExternal) {
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Open with external app", tint = Color.White)
        }
    }
}

@Composable
private fun MediaInfoDialog(
    entry: DeviceFileEntry,
    resolvedUri: Uri?,
    fileSizeUnit: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var dims by remember(resolvedUri) { mutableStateOf<String?>(null) }

    LaunchedEffect(resolvedUri) {
        if (resolvedUri != null && DeviceFileTools.isImageFile(entry.name)) {
            dims = withContext(Dispatchers.IO) {
                runCatching {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(resolvedUri)?.use {
                        BitmapFactory.decodeStream(it, null, opts)
                    } ?: if (resolvedUri.scheme == "file") {
                        BitmapFactory.decodeFile(resolvedUri.path, opts)
                    } else null
                    if (opts.outWidth > 0 && opts.outHeight > 0) "${opts.outWidth} × ${opts.outHeight} px" else null
                }.getOrNull()
            }
        }
    }

    val modDate = remember(entry.lastModifiedMs) {
        if (entry.lastModifiedMs > 0L) {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(entry.lastModifiedMs))
        } else "—"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("File Properties") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Name: ${entry.name}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                Text("Type: ${DeviceFileTools.mimeTypeFor(entry.name)}", style = MaterialTheme.typography.bodySmall)
                Text("Size: ${formatBytes(entry.sizeBytes, fileSizeUnit)}", style = MaterialTheme.typography.bodySmall)
                if (dims != null) {
                    Text("Dimensions: $dims", style = MaterialTheme.typography.bodySmall)
                }
                Text("Modified: $modDate", style = MaterialTheme.typography.bodySmall)
                Text(
                    text = "Path: ${entry.localPath ?: entry.documentUri?.toString() ?: "—"}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Close") }
        }
    )
}

private fun readAudioMetadata(context: android.content.Context, uri: Uri): AudioMetadataInfo {
    val mmr = MediaMetadataRetriever()
    return runCatching {
        if (uri.scheme == "file" && uri.path != null) {
            mmr.setDataSource(File(uri.path!!).absolutePath)
        } else {
            mmr.setDataSource(context, uri)
        }
        val artBytes = mmr.embeddedPicture
        val artBmp = if (artBytes != null && artBytes.isNotEmpty()) {
            BitmapFactory.decodeByteArray(artBytes, 0, artBytes.size)?.asImageBitmap()
        } else null
        val bitrate = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()?.div(1000) ?: 0
        AudioMetadataInfo(
            title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE),
            artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST),
            album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM),
            bitrateKbps = bitrate,
            art = artBmp
        )
    }.getOrDefault(AudioMetadataInfo()).also {
        runCatching { mmr.release() }
    }
}
