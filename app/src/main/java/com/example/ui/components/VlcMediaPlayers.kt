package com.example.ui.components

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Hexagon
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.sp
import com.example.core.engine.DeviceFileEntry
import com.example.core.engine.DeviceFileTools
import com.example.core.engine.MediaSignatureDetector
import com.example.core.engine.OggTheoraSoftwareDecoder
import com.example.ui.theme.CxTileOrange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File
import java.util.Locale
import kotlin.math.roundToLong

private val DEFAULT_VLC_ARGS = arrayListOf(
    "--no-drop-late-frames",
    "--no-skip-frames",
    "--file-caching=300",
    "--avcodec-hw=any"
)

/**
 * Full native in-app LibVLC video player for `.ogv` (Ogg Theora), `.ogm`, and any video format
 * whose codec isn't provided by Android's built-in hardware MediaCodec/ExoPlayer pipeline.
 */
@Composable
fun VlcVideoPlayerView(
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
    var fillScreen by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember(uri) { mutableStateOf(true) }
    var positionMs by remember(uri) { mutableLongStateOf(0L) }
    var durationMs by remember(uri) { mutableLongStateOf(0L) }
    var isSeeking by remember { mutableStateOf(false) }
    var errorText by remember(uri) { mutableStateOf<String?>(null) }

    // #10 Built-In Ogg/Theora Software Frame Decoder state
    var theoraTimeline by remember(uri) { mutableStateOf<OggTheoraSoftwareDecoder.OggTheoraTimeline?>(null) }
    var softwareFrameMode by remember(uri) { mutableStateOf(false) }
    var swPlaying by remember(uri) { mutableStateOf(true) }
    var swFrameIndex by remember(uri) { mutableIntStateOf(0) }
    var swFrameBitmap by remember(uri) { mutableStateOf<ImageBitmap?>(null) }

    val vlcBundle = remember(context) {
        runCatching {
            val libVlc = LibVLC(context.applicationContext, DEFAULT_VLC_ARGS)
            val player = MediaPlayer(libVlc)
            libVlc to player
        }.getOrNull()
    }
    val libVlc = vlcBundle?.first
    val mediaPlayer = vlcBundle?.second

    DisposableEffect(mediaPlayer, lifecycleOwner) {
        if (mediaPlayer == null) {
            errorText = "Embedded LibVLC engine could not initialize on this device."
            isBuffering = false
            return@DisposableEffect onDispose {}
        }
        val listener = MediaPlayer.EventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Playing -> {
                    isPlaying = true
                    isBuffering = false
                    errorText = null
                }
                MediaPlayer.Event.Paused -> {
                    isPlaying = false
                    isBuffering = false
                }
                MediaPlayer.Event.Stopped -> {
                    isPlaying = false
                }
                MediaPlayer.Event.EndReached -> {
                    isPlaying = false
                    if (durationMs > 0L) positionMs = durationMs
                }
                MediaPlayer.Event.Buffering -> {
                    isBuffering = event.buffering < 99f && !isPlaying
                }
                MediaPlayer.Event.LengthChanged -> {
                    if (event.lengthChanged > 0L) durationMs = event.lengthChanged
                }
                MediaPlayer.Event.EncounteredError -> {
                    isBuffering = false
                    isPlaying = false
                    errorText = "LibVLC could not decode ${entry.name}."
                }
                else -> Unit
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && mediaPlayer.isPlaying) {
                mediaPlayer.pause()
            }
        }
        mediaPlayer.setEventListener(listener)
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching {
                mediaPlayer.setEventListener(null)
                mediaPlayer.stop()
                mediaPlayer.detachViews()
                mediaPlayer.release()
                libVlc?.release()
            }
        }
    }

    LaunchedEffect(uri, mediaPlayer, libVlc) {
        if (mediaPlayer == null || libVlc == null) return@LaunchedEffect
        errorText = null
        isBuffering = true
        positionMs = 0L
        durationMs = 0L
        runCatching {
            val media = if (uri.scheme == "file" && uri.path != null) {
                Media(libVlc, uri.path!!)
            } else {
                Media(libVlc, uri)
            }
            media.setHWDecoderEnabled(true, false)
            mediaPlayer.media = media
            media.release()
            mediaPlayer.rate = speed
            mediaPlayer.volume = if (muted) 0 else 100
            mediaPlayer.play()
        }.onFailure { err ->
            isBuffering = false
            errorText = err.localizedMessage ?: "Unable to start playback."
        }
    }

    LaunchedEffect(speed, mediaPlayer) {
        runCatching { mediaPlayer?.rate = speed }
    }
    LaunchedEffect(muted, mediaPlayer) {
        runCatching { mediaPlayer?.volume = if (muted) 0 else 100 }
    }
    LaunchedEffect(fillScreen, mediaPlayer) {
        runCatching {
            mediaPlayer?.videoScale = if (fillScreen) {
                MediaPlayer.ScaleType.SURFACE_FILL
            } else {
                MediaPlayer.ScaleType.SURFACE_BEST_FIT
            }
        }
    }

    // Pre-decode Ogg/Theora timeline on background thread for instant software frame fallback & frame-stepping
    LaunchedEffect(uri) {
        val timeline = withContext(Dispatchers.IO) {
            val file = if (uri.scheme == "file" && uri.path != null) {
                File(uri.path!!)
            } else {
                val out = File(context.cacheDir, "ogv_sw_${uri.toString().hashCode()}.ogv")
                if (!out.exists() || out.length() == 0L) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { inp ->
                            out.outputStream().use { dest -> inp.copyTo(dest) }
                        }
                    }
                }
                out
            }
            if (file.exists() && file.length() >= 28L) {
                runCatching { OggTheoraSoftwareDecoder.decodeVideoTimeline(file) }.getOrNull()
            } else null
        }
        theoraTimeline = timeline
        if (timeline != null && timeline.frames.isNotEmpty() && (mediaPlayer == null || errorText != null)) {
            softwareFrameMode = true
            isBuffering = false
            if (timeline.durationMs > 0L) durationMs = timeline.durationMs
        }
    }

    // Auto-switch to Software Frame Decoder whenever LibVLC cannot play the stream
    LaunchedEffect(errorText, theoraTimeline) {
        val tl = theoraTimeline
        if (errorText != null && tl != null && tl.frames.isNotEmpty()) {
            softwareFrameMode = true
            isBuffering = false
            if (tl.durationMs > 0L) durationMs = tl.durationMs
        }
    }

    LaunchedEffect(softwareFrameMode, swPlaying, speed, theoraTimeline) {
        val tl = theoraTimeline ?: return@LaunchedEffect
        if (!softwareFrameMode || tl.frames.isEmpty()) return@LaunchedEffect
        if (tl.durationMs > 0L) durationMs = tl.durationMs
        while (softwareFrameMode) {
            val curFrame = tl.frames.getOrNull(swFrameIndex)
            if (curFrame != null) {
                positionMs = curFrame.timestampMs
            }
            if (swPlaying) {
                val stepMs = ((1000.0 / tl.effectiveFps) / speed.coerceAtLeast(0.25f)).roundToLong().coerceIn(16L, 250L)
                delay(stepMs)
                swFrameIndex = if (swFrameIndex + 1 < tl.frames.size) swFrameIndex + 1 else 0
            } else {
                delay(120L)
            }
        }
    }

    LaunchedEffect(softwareFrameMode, swFrameIndex, theoraTimeline) {
        val tl = theoraTimeline
        if (softwareFrameMode && tl != null && tl.frames.isNotEmpty()) {
            val idx = swFrameIndex.coerceIn(0, tl.frames.lastIndex)
            val bmp = withContext(Dispatchers.Default) {
                OggTheoraSoftwareDecoder.renderFrameBitmap(tl, idx)
            }
            swFrameBitmap = bmp.asImageBitmap()
        }
    }

    LaunchedEffect(mediaPlayer, isSeeking, softwareFrameMode) {
        while (mediaPlayer != null && !softwareFrameMode) {
            if (!isSeeking) {
                val len = runCatching { mediaPlayer.length }.getOrDefault(0L)
                val t = runCatching { mediaPlayer.time }.getOrDefault(0L)
                if (len > 0L) durationMs = len
                if (t >= 0L) positionMs = t
                isPlaying = runCatching { mediaPlayer.isPlaying }.getOrDefault(isPlaying)
            }
            delay(200L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("vlc_video_player_root")
    ) {
        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.78f))
                .padding(top = statusTop + 6.dp, bottom = 6.dp, start = 6.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("media_viewer_back_button")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.name,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val sub = buildList {
                    add(signature?.displayName ?: "OGV / Theora Video")
                    signature?.oggInfo?.let { ogg ->
                        if (ogg.width > 0 && ogg.height > 0) add("${ogg.width}×${ogg.height}")
                        if (ogg.fps > 0.0) add(String.format(Locale.US, "%.1f fps", ogg.fps))
                    } ?: theoraTimeline?.header?.let { h ->
                        if (h.pictureWidth > 0 && h.pictureHeight > 0) add("${h.pictureWidth}×${h.pictureHeight}")
                        if (h.fps > 0.0) add(String.format(Locale.US, "%.1f fps", h.fps))
                    }
                    add(if (softwareFrameMode) "SW Frame Decoder" else "LibVLC")
                }.joinToString(" • ")
                Text(
                    text = sub,
                    color = Color(0xFF7DD3FC),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onInfo) {
                Icon(Icons.Rounded.Info, contentDescription = "File details", tint = Color.White)
            }
            IconButton(onClick = onShare) {
                Icon(Icons.Rounded.Share, contentDescription = "Share", tint = Color.White)
            }
            IconButton(onClick = onOpenExternal) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Open externally", tint = Color.White)
            }
        }

        // Video surface (Software Theora Frame Decoder or native LibVLC surface)
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (softwareFrameMode && theoraTimeline != null) {
                val tl = theoraTimeline!!
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(tl) {
                            detectTapGestures(onTap = { swPlaying = !swPlaying })
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = swFrameBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = "Software Theora decoded frame ${swFrameIndex + 1}",
                            contentScale = if (fillScreen) ContentScale.Crop else ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().testTag("ogv_software_frame_image")
                        )
                    } else {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color.Black.copy(alpha = 0.72f),
                        modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
                    ) {
                        val kfBadge = if (tl.frames.getOrNull(swFrameIndex)?.isKeyframe == true) "KEYFRAME" else "INTER"
                        Text(
                            text = "SW Theora • F${swFrameIndex + 1}/${tl.frames.size.coerceAtLeast(1)} • $kfBadge",
                            color = Color(0xFF86EFAC),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            } else {
                if (mediaPlayer != null) {
                    AndroidView(
                        factory = { ctx ->
                            VLCVideoLayout(ctx).apply {
                                layoutParams = FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                runCatching {
                                    mediaPlayer.attachViews(this, null, false, false)
                                }
                            }
                        },
                        onRelease = {
                            runCatching { mediaPlayer.detachViews() }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                if (isBuffering && errorText == null) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                errorText?.let { err ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.Black.copy(alpha = 0.88f),
                        border = BorderStroke(1.dp, Color(0xFFFF8A80).copy(alpha = 0.5f)),
                        modifier = Modifier.align(Alignment.Center).padding(20.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(err, color = Color.White, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (theoraTimeline != null && theoraTimeline!!.frames.isNotEmpty()) {
                                    Button(onClick = { softwareFrameMode = true }) { Text("SW Frame Player") }
                                }
                                TextButton(onClick = onToggleHexPanel) { Text("Inspect Hex") }
                                TextButton(onClick = onOpenExternal) { Text("External") }
                            }
                        }
                    }
                }
            }
        }

        // Transport bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0E141A))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Slider(
                value = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f,
                onValueChange = { frac ->
                    isSeeking = true
                    if (softwareFrameMode && theoraTimeline != null && theoraTimeline!!.frames.isNotEmpty()) {
                        swFrameIndex = (frac * (theoraTimeline!!.frames.size - 1)).toInt()
                            .coerceIn(0, theoraTimeline!!.frames.lastIndex)
                        positionMs = theoraTimeline!!.frames[swFrameIndex].timestampMs
                    } else if (durationMs > 0L) {
                        positionMs = (frac * durationMs).toLong()
                    }
                },
                onValueChangeFinished = {
                    if (!softwareFrameMode) {
                        runCatching {
                            if (durationMs > 0L) mediaPlayer?.time = positionMs
                        }
                    }
                    isSeeking = false
                },
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                ),
                modifier = Modifier.fillMaxWidth().testTag("vlc_seek_slider")
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = DeviceFileTools.formatDurationMs(positionMs),
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = DeviceFileTools.formatDurationMs(durationMs),
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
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
                IconButton(onClick = {
                    if (softwareFrameMode && theoraTimeline != null && theoraTimeline!!.frames.isNotEmpty()) {
                        swPlaying = false
                        swFrameIndex = (swFrameIndex - 1).coerceAtLeast(0)
                    } else {
                        runCatching {
                            val target = (positionMs - 10_000L).coerceAtLeast(0L)
                            mediaPlayer?.time = target
                            positionMs = target
                        }
                    }
                }) {
                    Icon(Icons.Rounded.Replay10, contentDescription = "Back 10 seconds or previous frame", tint = Color.White)
                }
                val activePlaying = if (softwareFrameMode) swPlaying else isPlaying
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .bounceClick {
                            if (softwareFrameMode) {
                                swPlaying = !swPlaying
                            } else {
                                runCatching {
                                    if (mediaPlayer == null) return@bounceClick
                                    if (mediaPlayer.isPlaying) {
                                        mediaPlayer.pause()
                                        isPlaying = false
                                    } else {
                                        mediaPlayer.play()
                                        isPlaying = true
                                    }
                                }
                            }
                        }
                        .testTag("vlc_play_pause_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (activePlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (activePlaying) "Pause" else "Play",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
                IconButton(onClick = {
                    if (softwareFrameMode && theoraTimeline != null && theoraTimeline!!.frames.isNotEmpty()) {
                        swPlaying = false
                        swFrameIndex = (swFrameIndex + 1).coerceAtMost(theoraTimeline!!.frames.lastIndex)
                    } else {
                        runCatching {
                            val target = positionMs + 10_000L
                            val clamped = if (durationMs > 0L) target.coerceAtMost(durationMs) else target
                            mediaPlayer?.time = clamped
                            positionMs = clamped
                        }
                    }
                }) {
                    Icon(Icons.Rounded.Forward10, contentDescription = "Forward 10 seconds or next frame", tint = Color.White)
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

        // Bottom utility bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0E141A))
                .padding(top = 2.dp, bottom = navBottom + 6.dp, start = 8.dp, end = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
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
            IconButton(onClick = { fillScreen = !fillScreen }) {
                Icon(
                    Icons.Rounded.AspectRatio,
                    contentDescription = "Toggle fit or fill",
                    tint = if (fillScreen) MaterialTheme.colorScheme.primary else Color.White
                )
            }
            if (theoraTimeline != null && theoraTimeline!!.frames.isNotEmpty()) {
                IconButton(
                    onClick = { softwareFrameMode = !softwareFrameMode },
                    modifier = Modifier.testTag("video_sw_mode_toggle")
                ) {
                    Icon(
                        Icons.Rounded.Memory,
                        contentDescription = "Toggle software Theora frame decoder",
                        tint = if (softwareFrameMode) MaterialTheme.colorScheme.primary else Color.White
                    )
                }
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
        }
    }
}

/**
 * Lightweight headless LibVLC audio controller used automatically as a fallback whenever
 * ExoPlayer cannot decode an audio stream (such as certain Godot-exported Ogg/Vorbis/Opus files).
 */
class VlcAudioFallbackController(context: Context) {
    private val appContext = context.applicationContext
    private var libVlc: LibVLC? = null
    private var player: MediaPlayer? = null

    fun play(
        uri: Uri,
        speed: Float,
        muted: Boolean,
        onPlayingChanged: (Boolean) -> Unit,
        onLengthChanged: (Long) -> Unit,
        onEnded: () -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        return runCatching {
            val vlc = libVlc ?: LibVLC(appContext, arrayListOf("--file-caching=300")).also { libVlc = it }
            val mp = player ?: MediaPlayer(vlc).also { player = it }
            mp.setEventListener { ev ->
                when (ev.type) {
                    MediaPlayer.Event.Playing -> onPlayingChanged(true)
                    MediaPlayer.Event.Paused, MediaPlayer.Event.Stopped -> onPlayingChanged(false)
                    MediaPlayer.Event.LengthChanged -> if (ev.lengthChanged > 0L) onLengthChanged(ev.lengthChanged)
                    MediaPlayer.Event.EndReached -> {
                        onPlayingChanged(false)
                        onEnded()
                    }
                    MediaPlayer.Event.EncounteredError -> {
                        onPlayingChanged(false)
                        onError("Neither ExoPlayer nor LibVLC could decode this audio file.")
                    }
                    else -> Unit
                }
            }
            val media = if (uri.scheme == "file" && uri.path != null) {
                Media(vlc, uri.path!!)
            } else {
                Media(vlc, uri)
            }
            mp.media = media
            media.release()
            mp.rate = speed
            mp.volume = if (muted) 0 else 100
            mp.play()
            true
        }.getOrElse { err ->
            onError(err.localizedMessage ?: "LibVLC audio fallback unavailable.")
            false
        }
    }

    fun isPlaying(): Boolean = runCatching { player?.isPlaying == true }.getOrDefault(false)
    fun currentPositionMs(): Long = runCatching { player?.time ?: 0L }.getOrDefault(0L)
    fun durationMs(): Long = runCatching { player?.length ?: 0L }.getOrDefault(0L)
    fun pause() { runCatching { player?.pause() } }
    fun resume() { runCatching { player?.play() } }
    fun seekTo(ms: Long) { runCatching { player?.time = ms.coerceAtLeast(0L) } }
    fun setSpeed(speed: Float) { runCatching { player?.rate = speed } }
    fun setMuted(muted: Boolean) { runCatching { player?.volume = if (muted) 0 else 100 } }

    fun release() {
        runCatching {
            player?.setEventListener(null)
            player?.stop()
            player?.release()
            libVlc?.release()
        }
        player = null
        libVlc = null
    }
}

/**
 * Helpful status view when a user opens a standalone Godot `.import` descriptor text file
 * whose referenced companion asset (`.ctex`, `.stex`, `.oggvorbisstr`, or source media)
 * is not present in the same folder or archive.
 */
@Composable
fun MissingImportCompanionCard(
    entry: DeviceFileEntry,
    signature: MediaSignatureDetector.DetectedSignature,
    hexDump: String,
    showHexPanel: Boolean,
    onToggleHexPanel: () -> Unit,
    onBack: () -> Unit,
    onInfo: () -> Unit,
    onShare: () -> Unit,
    onOpenExternal: () -> Unit
) {
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val desc = signature.godotImport

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0F14))
            .testTag("missing_import_companion_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.78f))
                .padding(top = statusTop + 6.dp, bottom = 6.dp, start = 6.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(entry.name, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Godot .import Descriptor", color = Color(0xFF7DD3FC), style = MaterialTheme.typography.labelSmall)
            }
            IconButton(onClick = onInfo) {
                Icon(Icons.Rounded.Info, contentDescription = "Info", tint = Color.White)
            }
            IconButton(onClick = onShare) {
                Icon(Icons.Rounded.Share, contentDescription = "Share", tint = Color.White)
            }
            IconButton(onClick = onOpenExternal) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Open externally", tint = Color.White)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF141C25),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Description, contentDescription = null, tint = Color(0xFF7DD3FC))
                        Text("This file is a .import text pointer", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    }
                    Text(
                        "ByteLab checked this folder and its .godot/imported/ / .import/ directories (and archive entries), but the actual media file it points to isn't stored alongside it. Open the full game folder or APK/ZIP so ByteLab can pull the real image, audio, or video automatically.",
                        color = Color.LightGray,
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (desc != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        desc.importer?.let { Text("Importer: $it", color = Color(0xFF93C5FD), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace) }
                        desc.type?.let { Text("Type: $it", color = Color(0xFF93C5FD), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace) }
                        desc.sourceFile?.let { Text("Source: $it", color = Color(0xFFFDE68A), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace) }
                        desc.importedPath?.let { Text("Imported asset: $it", color = Color(0xFF86EFAC), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace) }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onToggleHexPanel) { Text(if (showHexPanel) "Hide Hex" else "Inspect Hex") }
                        Button(onClick = onOpenExternal) { Text("Open Raw Text") }
                    }
                }
            }

            if (showHexPanel) {
                Spacer(modifier = Modifier.height(12.dp))
                HexSignatureInspectorPanel(
                    signature = signature,
                    hexDump = hexDump,
                    modifier = Modifier.fillMaxWidth().height(200.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(navBottom))
    }
}

/**
 * Helper used to copy a Godot `.import` companion or unwrapped media payload into a clean cache
 * file with the REAL detected extension (`.png`, `.webp`, `.jpg`, `.ogg`, `.wav`, `.ogv`).
 */
fun unwrapMediaToCacheFile(
    sourceFile: File,
    sig: MediaSignatureDetector.DetectedSignature,
    cacheDir: File
): File {
    val ext = sig.suggestedExtension.ifBlank { MediaSignatureDetector.effectiveExtension(sourceFile.name) }.ifBlank { "bin" }
    val outDir = File(cacheDir, "unwrapped_media").apply { mkdirs() }
    val key = "${sourceFile.absolutePath.hashCode()}_${sourceFile.length()}_${sig.embeddedPayloadOffset}"
    val dest = File(outDir, "media_${key}.$ext")
    if (dest.exists() && dest.length() > 0L) return dest

    if (sig.embeddedPayloadOffset > 0) {
        if (MediaSignatureDetector.copyPayloadFromOffset(sourceFile, sig.embeddedPayloadOffset.toLong(), dest)) {
            return dest
        }
    }
    // If file is wrapped in `.import` or missing real extension, copy to a temp file carrying the real extension
    if (MediaSignatureDetector.isImportFile(sourceFile.name) ||
        !sourceFile.name.lowercase(Locale.US).endsWith(".$ext")
    ) {
        if (MediaSignatureDetector.copyPayloadFromOffset(sourceFile, 0L, dest)) {
            return dest
        }
    }
    return sourceFile
}
