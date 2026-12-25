package com.example.desktop.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.engine.BackendType
import com.example.core.engine.ExplorerOrganizer
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO

data class DesktopInspectorState(
    val node: ReconstructedNode? = null,
    val output: ReconstructionOutput? = null,
    val activeBackend: BackendType? = null,
    val isLoading: Boolean = false,
    val error: String? = null,
    val extractedMediaFile: File? = null,
    val isImagePreview: Boolean = false,
    val imageWidthPx: Int = 0,
    val imageHeightPx: Int = 0
)

@Composable
fun DesktopInspectorPane(
    state: DesktopInspectorState,
    onSelectBackend: (BackendType) -> Unit,
    onSaveOutputAs: (ReconstructionOutput) -> Unit,
    onStatusMessage: (String) -> Unit,
    editorSettings: DesktopCodeEditorSettings = DesktopCodeEditorSettings(),
    openTabs: List<DesktopInspectorState> = emptyList(),
    onSelectTab: (String) -> Unit = {},
    onCloseTab: (String) -> Unit = {},
    zenMode: Boolean? = null,
    onZenModeChanged: ((Boolean) -> Unit)? = null,
    onBackMobile: (() -> Unit)? = null,
    onCompareInDiff: ((title: String, content: String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var localZenMode by remember { mutableStateOf(false) }
    val effectiveZen = zenMode ?: localZenMode
    fun updateZen(next: Boolean) {
        if (onZenModeChanged != null) onZenModeChanged(next) else localZenMode = next
    }
    val dark = LocalIsDarkTheme.current
    val codeFontFamily = remember(editorSettings.fontChoice) { resolveDesktopCodeFontFamily(editorSettings.fontChoice) }
    val output = state.output
    val hasImageFile = state.extractedMediaFile != null && state.extractedMediaFile.exists()

    var showImageView by remember(state.node?.virtualPath, hasImageFile, state.isImagePreview) {
        mutableStateOf(hasImageFile && state.isImagePreview)
    }
    var wordWrap by remember(editorSettings.wordWrap) { mutableStateOf(editorSettings.wordWrap) }
    var fontSizeSp by remember(editorSettings.fontSizeSp) { mutableFloatStateOf(editorSettings.fontSizeSp.toFloat()) }
    var findOpen by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var activeMatchIndex by remember { mutableIntStateOf(0) }
    var explainDialogText by remember(state.node?.virtualPath) { mutableStateOf<String?>(null) }

    val tabSpaces = remember(editorSettings.tabSize) {
        " ".repeat(editorSettings.tabSize.coerceIn(1, 8))
    }
    val lines = remember(output?.content, tabSpaces) {
        output?.content?.lines()?.take(MAX_RENDERED_LINES)?.map { line ->
            if ('\t' in line) line.replace("\t", tabSpaces) else line
        }.orEmpty()
    }
    val matchingLineIndices = remember(lines, findQuery) {
        val q = findQuery.trim()
        if (q.isEmpty()) emptyList()
        else lines.mapIndexedNotNull { idx, line -> if (line.contains(q, ignoreCase = true)) idx else null }
    }
    LaunchedEffect(findQuery) { activeMatchIndex = 0 }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val hScroll = rememberScrollState()

    val isObfuscatedNode = remember(state.node?.displayName, hasImageFile) {
        val n = state.node
        n != null && !hasImageFile && ExplorerOrganizer.isObfuscatedClassName(n.displayName)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            AnimatedVisibility(visible = !effectiveZen) {
                CxTopBar(
                    title = output?.title ?: state.node?.displayName ?: "Code & Binary Inspector",
                    onBack = onBackMobile,
                    titleContent = {
                Column {
                    Text(
                        text = output?.title ?: state.node?.displayName ?: "Code & Binary Inspector",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = state.node?.virtualPath ?: "Select any class, DLL/EXE, resource, or image on the left",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            actions = {
                if (hasImageFile) {
                    val mediaFile = state.extractedMediaFile!!
                    IconButton(onClick = {
                        runCatching {
                            if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(mediaFile)
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Open externally", modifier = Modifier.size(19.dp))
                    }
                }
                if (!showImageView) {
                    IconButton(
                        enabled = output != null,
                        onClick = {
                            val out = output ?: return@IconButton
                            explainDialogText = buildDesktopStructuralExplanation(out)
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "Explain & summarize structure",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    if (onCompareInDiff != null) {
                        IconButton(
                            enabled = output != null,
                            onClick = {
                                val out = output ?: return@IconButton
                                onCompareInDiff(out.title, out.content)
                            }
                        ) {
                            Icon(Icons.Rounded.CompareArrows, contentDescription = "Compare in Diff", modifier = Modifier.size(19.dp))
                        }
                    }
                    IconButton(
                        enabled = output != null,
                        onClick = {
                            findOpen = !findOpen
                            if (!findOpen) findQuery = ""
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Find in file",
                            tint = if (findOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(
                        enabled = output != null,
                        onClick = {
                            val txt = output?.content ?: return@IconButton
                            runCatching {
                                Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(txt), null)
                                onStatusMessage("Copied ${output.title} to clipboard.")
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy code", modifier = Modifier.size(19.dp))
                    }
                    IconButton(
                        enabled = output != null,
                        onClick = { output?.let { onSaveOutputAs(it) } }
                    ) {
                        Icon(Icons.Rounded.SaveAlt, contentDescription = "Save As", modifier = Modifier.size(19.dp))
                    }
                }
                IconButton(
                    enabled = output != null || hasImageFile,
                    onClick = { updateZen(true) }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Fullscreen,
                        contentDescription = "Focus Zen Mode",
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
                )
            }

            // #13 Multi-Tab Open Files Bar
            AnimatedVisibility(visible = !effectiveZen && openTabs.isNotEmpty()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        openTabs.forEach { tab ->
                            val node = tab.node ?: return@forEach
                            val isActive = state.node?.virtualPath == node.virtualPath
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isActive) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onSelectTab(node.virtualPath) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = node.displayName,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .clickable { onCloseTab(node.virtualPath) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Close ${node.displayName}",
                                            tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }

        explainDialogText?.let { summary ->
            AlertDialog(
                onDismissRequest = { explainDialogText = null },
                icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                title = { Text("Structural Explain & Deobfuscation Clues") },
                text = {
                    Column(
                        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(summary, style = MaterialTheme.typography.bodySmall)
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val snippet = output?.content?.take(6000).orEmpty()
                            val prompt = "Explain and suggest readable renames for ${output?.title}:\n\n$snippet"
                            runCatching {
                                Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(prompt), null)
                                onStatusMessage("Copied AI review prompt to clipboard.")
                            }
                        }
                    ) { Text("Copy AI Prompt") }
                },
                dismissButton = {
                    TextButton(onClick = { explainDialogText = null }) { Text("Close") }
                }
            )
        }

        if (state.node == null && !state.isLoading && state.error == null) {
            Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Code,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = "Select any file in the Explorer pane to inspect",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Native PE DLL/EXE files automatically run ByteLab's multi-obfuscator C++ Deobfuscator; switch between C / C++ (Deobf) and Raw / ASM (PE) anytime.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            return@Column
        }

        AnimatedVisibility(visible = !effectiveZen && hasImageFile) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = showImageView,
                        onClick = { showImageView = true },
                        leadingIcon = { Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Image", style = MaterialTheme.typography.labelMedium) }
                    )
                    FilterChip(
                        selected = !showImageView,
                        onClick = { showImageView = false },
                        leadingIcon = { Icon(Icons.Rounded.Code, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Raw / Hex", style = MaterialTheme.typography.labelMedium) }
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    val dims = if (state.imageWidthPx > 0 && state.imageHeightPx > 0) "${state.imageWidthPx}×${state.imageHeightPx} px • " else ""
                    Text(
                        text = "$dims${formatBytes(state.extractedMediaFile!!.length())}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }

        val backends = output?.availableBackends.orEmpty()
        AnimatedVisibility(visible = !effectiveZen && !showImageView && backends.size > 1) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    backends.forEach { backend ->
                        val (interaction, scale) = rememberBounceInteraction(0.93f)
                        FilterChip(
                            selected = backend == state.activeBackend,
                            onClick = { onSelectBackend(backend) },
                            interactionSource = interaction,
                            label = { Text(backend.displayName, style = MaterialTheme.typography.labelMedium) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale }
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }

        AnimatedVisibility(visible = !effectiveZen && !showImageView && output != null) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { wordWrap = !wordWrap }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.WrapText,
                            contentDescription = "Toggle word wrap",
                            tint = if (wordWrap) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = { fontSizeSp = (fontSizeSp - 1f).coerceAtLeast(9f) }) {
                        Icon(Icons.Rounded.Remove, contentDescription = "Decrease font size", modifier = Modifier.size(18.dp))
                    }
                    Text("${fontSizeSp.toInt()}sp", style = MaterialTheme.typography.labelSmall)
                    IconButton(onClick = { fontSizeSp = (fontSizeSp + 1f).coerceAtMost(22f) }) {
                        Icon(Icons.Rounded.Add, contentDescription = "Increase font size", modifier = Modifier.size(18.dp))
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = "${lines.size} lines${if (wordWrap) " • wrap" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            AnimatedVisibility(visible = findOpen) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    OutlinedTextField(
                        value = findQuery,
                        onValueChange = { findQuery = it },
                        placeholder = { Text("Find in file…", style = MaterialTheme.typography.bodySmall) },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        textStyle = MaterialTheme.typography.bodySmall,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    if (findQuery.isNotBlank()) {
                        Text(
                            text = if (matchingLineIndices.isEmpty()) "0" else "${activeMatchIndex + 1}/${matchingLineIndices.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (matchingLineIndices.isEmpty()) AlertRose else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    }
                    IconButton(
                        enabled = matchingLineIndices.isNotEmpty(),
                        onClick = {
                            val next = if (activeMatchIndex <= 0) matchingLineIndices.lastIndex else activeMatchIndex - 1
                            activeMatchIndex = next
                            scope.launch { listState.animateScrollToItem(matchingLineIndices[next]) }
                        }
                    ) { Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Previous match") }
                    IconButton(
                        enabled = matchingLineIndices.isNotEmpty(),
                        onClick = {
                            val next = (activeMatchIndex + 1) % matchingLineIndices.size
                            activeMatchIndex = next
                            scope.launch { listState.animateScrollToItem(matchingLineIndices[next]) }
                        }
                    ) { Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Next match") }
                    IconButton(onClick = { findOpen = false; findQuery = "" }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close find")
                    }
                }
            }
            }
        }

        AnimatedVisibility(visible = !effectiveZen && !showImageView && isObfuscatedNode) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                shape = RoundedCornerShape(8.dp),
                color = SignalAmber.copy(alpha = if (dark) 0.2f else 0.14f),
                border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Info, contentDescription = null, tint = SignalAmber, modifier = Modifier.size(16.dp))
                    Text(
                        text = "Short R8/ProGuard name. Check string literals or Smali backend for call-site clues.",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }

        AnimatedVisibility(visible = !effectiveZen && !showImageView && output != null) {
            if (output != null) {
                val (fg, bg) = provenanceAccent(output.provenance)
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = bg.copy(alpha = if (dark) 0.45f else 0.7f),
                    border = BorderStroke(1.dp, fg.copy(alpha = 0.35f))
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ProvenanceBadge(output.provenance)
                            Text(
                                text = "${(output.confidence * 100).toInt()}% • ${output.durationMs}ms • +${output.peakDeltaKb}KB",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (output.metadataNotes.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = output.metadataNotes.joinToString(" "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f)
                            )
                        }
                        if (output.isFallbackStub) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = AlertRose.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, AlertRose.copy(alpha = 0.45f))
                            ) {
                                Text(
                                    text = "STRUCTURAL FALLBACK — FULL DECOMPILATION UNAVAILABLE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AlertRose,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        AnimatedContent(
            targetState = Triple(state.isLoading, state.error != null, showImageView),
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
            label = "desktop_inspector_body",
            modifier = Modifier.fillMaxSize()
        ) { (loading, hasErr, imageMode) ->
            when {
                loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = if (imageMode) "Extracting image…" else "Running ${state.activeBackend?.displayName ?: "decompiler"}…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                hasErr -> {
                    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(state.error.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    }
                }
                imageMode && state.extractedMediaFile != null -> {
                DesktopImagePreviewer(
                    imageFile = state.extractedMediaFile,
                    displayName = state.node?.displayName ?: state.extractedMediaFile.name,
                    widthPx = state.imageWidthPx,
                    heightPx = state.imageHeightPx,
                    dark = dark
                )
            }
            output != null -> {
                val isSmali = output.backend == BackendType.SMALI
                val q = findQuery.trim()
                val activeLine = matchingLineIndices.getOrNull(activeMatchIndex)
                val codeMod = if (wordWrap) {
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
                } else {
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).horizontalScroll(hScroll)
                }
                LazyColumn(
                    state = listState,
                    modifier = codeMod,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    itemsIndexed(lines, key = { idx, _ -> idx }) { idx, rawLine ->
                        val styled = remember(rawLine, isSmali, dark, q, editorSettings.syntaxHighlighting) {
                            val base = if (editorSettings.syntaxHighlighting) {
                                DesktopSyntaxHighlighter.highlightLine(rawLine, isSmali, darkTheme = dark)
                            } else {
                                AnnotatedString(rawLine)
                            }
                            if (q.isEmpty()) base else applyFindHighlight(base, rawLine, q)
                        }
                        Row(
                            modifier = Modifier
                                .then(if (wordWrap) Modifier.fillMaxWidth() else Modifier)
                                .background(
                                    if (activeLine == idx && editorSettings.highlightCurrentLine) {
                                        SignalAmber.copy(alpha = 0.22f)
                                    } else {
                                        Color.Transparent
                                    }
                                )
                                .padding(vertical = 1.dp)
                        ) {
                            if (editorSettings.showLineNumbers) {
                                Text(
                                    text = (idx + 1).toString().padStart(4, ' '),
                                    fontFamily = codeFontFamily,
                                    fontSize = (fontSizeSp - 1f).coerceAtLeast(8.5f).sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.width(40.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(
                                text = styled,
                                fontFamily = codeFontFamily,
                                fontSize = fontSizeSp.sp,
                                lineHeight = (fontSizeSp * editorSettings.lineSpacingMultiplier.coerceIn(1.1f, 1.8f)).sp,
                                color = DesktopSyntaxHighlighter.defaultLineColor(dark),
                                softWrap = wordWrap
                            )
                        }
                    }
                }
            }
        }
        }
        }

        AnimatedVisibility(
            visible = effectiveZen,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(140)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 12.dp, end = 12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .clickable { updateZen(false) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FullscreenExit,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Exit Focus",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopImagePreviewer(
    imageFile: File,
    displayName: String,
    widthPx: Int,
    heightPx: Int,
    dark: Boolean
) {
    val bitmap: ImageBitmap? = remember(imageFile.absolutePath) {
        runCatching { ImageIO.read(imageFile)?.toComposeImageBitmap() }.getOrNull()
    }
    var scale by remember(imageFile.absolutePath) { mutableFloatStateOf(1f) }
    var rotationDeg by remember(imageFile.absolutePath) { mutableFloatStateOf(0f) }
    var showCheckerboard by remember { mutableStateOf(true) }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .background(if (dark) Color(0xFF1A1C22) else Color(0xFFECEFF3))
                .pointerInput(imageFile.absolutePath) {
                    detectTapGestures(
                        onDoubleTap = { scale = if (scale > 1.2f) 1f else 2.2f }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            if (showCheckerboard) {
                val c1 = if (dark) Color(0xFF23262E) else Color(0xFFFFFFFF)
                val c2 = if (dark) Color(0xFF2E323C) else Color(0xFFE1E5EB)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val tile = 14.dp.toPx()
                    val cols = (size.width / tile).toInt() + 1
                    val rows = (size.height / tile).toInt() + 1
                    for (r in 0..rows) {
                        for (c in 0..cols) {
                            drawRect(
                                color = if ((r + c) % 2 == 0) c1 else c2,
                                topLeft = Offset(c * tile, r * tile),
                                size = Size(tile, tile)
                            )
                        }
                    }
                }
            }
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            rotationZ = rotationDeg
                        }
                )
            } else {
                Text("Unable to decode image preview", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${displayName.substringAfterLast('.').uppercase(Locale.US)} ${if (widthPx > 0) "• ${widthPx}×${heightPx}" else ""} • Zoom ${(scale * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Row {
                        IconButton(onClick = { scale = (scale - 0.25f).coerceAtLeast(0.5f) }) {
                            Icon(Icons.Rounded.ZoomOut, contentDescription = "Zoom out")
                        }
                        IconButton(onClick = { scale = (scale + 0.25f).coerceAtMost(6f) }) {
                            Icon(Icons.Rounded.ZoomIn, contentDescription = "Zoom in")
                        }
                        IconButton(onClick = { showCheckerboard = !showCheckerboard }) {
                            Icon(Icons.Rounded.GridOn, contentDescription = "Toggle grid", tint = if (showCheckerboard) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { rotationDeg = (rotationDeg + 90f) % 360f }) {
                            Icon(Icons.Rounded.RotateRight, contentDescription = "Rotate 90")
                        }
                        IconButton(onClick = { scale = 1f; rotationDeg = 0f }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Reset")
                        }
                    }
                }
            }
        }
    }
}

private fun applyFindHighlight(base: AnnotatedString, raw: String, query: String): AnnotatedString {
    val lowerRaw = raw.lowercase(Locale.US)
    val lowerQ = query.lowercase(Locale.US)
    if (!lowerRaw.contains(lowerQ)) return base
    return buildAnnotatedString {
        append(base)
        var start = 0
        while (start < lowerRaw.length) {
            val idx = lowerRaw.indexOf(lowerQ, start)
            if (idx < 0) break
            addStyle(
                style = SpanStyle(
                    background = Color(0xFFFFD54F),
                    color = Color(0xFF1A1C1E),
                    fontWeight = FontWeight.Bold
                ),
                start = idx,
                end = idx + lowerQ.length
            )
            start = idx + lowerQ.length
        }
    }
}

private fun buildDesktopStructuralExplanation(out: ReconstructionOutput): String {
    val lines = out.content.lines()
    val methods = lines.filter {
        val t = it.trim()
        t.startsWith("fun ") || t.startsWith("public ") || t.startsWith("private ") ||
            t.startsWith("protected ") || t.startsWith("internal ") || t.startsWith("(func ")
    }.take(16)
    val urlsOrIps = Regex("""https?://[^\s"']+|\b\d{1,3}(?:\.\d{1,3}){3}\b""").findAll(out.content)
        .map { it.value }.distinct().take(8).toList()
    val shortNames = Regex("""\b([a-z]{1,2}|[oO0]{3,})\b""").findAll(out.content)
        .map { it.value }.distinct().take(10).toList()

    return buildString {
        appendLine("Artifact: ${out.title}")
        appendLine("Backend: ${out.backend.displayName} (${lines.size} lines, ${(out.confidence * 100).toInt()}% confidence)")
        appendLine()
        appendLine("Detected Signatures (${methods.size}):")
        if (methods.isEmpty()) appendLine("• No top-level function headers matched.")
        else methods.forEach { appendLine("• ${it.trim().take(90)}") }
        if (urlsOrIps.isNotEmpty()) {
            appendLine()
            appendLine("Embedded Endpoints / IPs:")
            urlsOrIps.forEach { appendLine("• $it") }
        }
        if (shortNames.isNotEmpty()) {
            appendLine()
            appendLine("Short / Obfuscated Identifiers Spotted:")
            appendLine("• ${shortNames.joinToString(", ")}")
        }
        appendLine()
        appendLine("Tip: Click 'Copy AI Prompt' to paste this unit into an LLM for deep semantic renaming.")
    }
}

private const val MAX_RENDERED_LINES = 2500
