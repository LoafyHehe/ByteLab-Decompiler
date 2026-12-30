package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Build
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
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VerticalSplit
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.core.editor.CodeEditorSettings
import com.example.core.editor.CodeSyntaxTheme
import com.example.core.engine.BackendType
import com.example.core.engine.DeobfuscationEngine
import com.example.core.engine.DeviceFileBrowser
import com.example.core.engine.DeviceFileEntry
import com.example.core.engine.DeviceFileTools
import com.example.core.engine.ExplorerOrganizer
import com.example.core.engine.GodotAndUnityParser
import com.example.core.engine.SmaliDexPatcher
import com.example.core.engine.StringDecoderAndNetworkExtractor
import com.example.ui.components.CxTopBar
import com.example.ui.components.ProvenanceBadge
import com.example.ui.components.SyntaxHighlighter
import com.example.ui.components.formatBytes
import com.example.ui.components.provenanceAccent
import com.example.ui.components.rememberBounceInteraction
import com.example.ui.theme.AlertRose
import com.example.ui.theme.LocalCodeFontChoice
import com.example.ui.theme.LocalHapticEnabled
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.resolveCodeFontFamily
import com.example.ui.viewmodel.InspectorState
import com.example.ui.viewmodel.InspectorTabItem
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

@Composable
fun CodeInspectorScreen(
    state: InspectorState,
    onSelectBackend: (BackendType) -> Unit,
    onBack: () -> Unit,
    onCopiedMessage: (String) -> Unit,
    onReleaseDecompiler: () -> Unit = {},
    openTabs: List<InspectorTabItem> = emptyList(),
    onSelectTab: (String) -> Unit = {},
    onCloseTab: (String) -> Unit = {},
    aiExplainText: String? = null,
    aiExplainLoading: Boolean = false,
    aiExplainError: String? = null,
    onTriggerAiExplain: ((fileName: String, backendName: String, code: String) -> Unit)? = null,
    onDismissAiExplain: () -> Unit = {},
    onCompareInDiff: ((title: String, code: String) -> Unit)? = null,
    onSmaliPatchAndSign: ((classDesc: String, methodName: String, action: SmaliDexPatcher.PatchAction, matchText: String, replaceText: String) -> Unit)? = null,
    editorSettings: CodeEditorSettings = CodeEditorSettings(),
    onUpdateSyntaxTheme: ((CodeSyntaxTheme) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var zenMode by remember { mutableStateOf(false) }
    BackHandler {
        if (zenMode) zenMode = false else onBack()
    }
    DisposableEffect(Unit) {
        onDispose { onReleaseDecompiler() }
    }
    val context = LocalContext.current
    val dark = LocalIsDarkTheme.current
    val hapticsEnabled = LocalHapticEnabled.current
    val haptic = LocalHapticFeedback.current
    fun tickHaptic() {
        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    val codeFontChoice = LocalCodeFontChoice.current
    val codeFontFamily = remember(codeFontChoice) { resolveCodeFontFamily(codeFontChoice) }
    val output = state.output
    val hasImageFile = state.extractedMediaFile != null && state.extractedMediaFile.exists()

    var showImageView by remember(state.node?.virtualPath, hasImageFile, state.isImagePreview) {
        mutableStateOf(hasImageFile && state.isImagePreview)
    }
    var wordWrap by remember { mutableStateOf(false) }
    var fontSizeSp by remember(editorSettings.fontSizeSp) { mutableFloatStateOf(editorSettings.fontSizeSp.toFloat()) }
    var localSyntaxTheme by remember(editorSettings.syntaxTheme) { mutableStateOf(editorSettings.syntaxTheme) }
    var findOpen by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var activeMatchIndex by remember { mutableIntStateOf(0) }
    var splitViewEnabled by remember { mutableStateOf(false) }
    var splitTabIndex by remember(openTabs.size) { mutableIntStateOf(if (openTabs.size > 1) 1 else 0) }
    var showStringDecoder by remember { mutableStateOf(false) }
    var xorInputText by remember { mutableStateOf("") }
    var xorCustomKey by remember { mutableStateOf("") }
    var showDeobfPreview by remember(output?.title) { mutableStateOf(false) }
    var showSmaliPatchDialog by remember(output?.title) { mutableStateOf(false) }
    var showGodotTree by remember(output?.title) { mutableStateOf(false) }

    val activeDisplayContent = remember(output?.content, output?.title, showDeobfPreview) {
        val raw = output?.content.orEmpty()
        if (showDeobfPreview && raw.isNotBlank()) {
            DeobfuscationEngine.analyzeAndSuggestRenames(raw, output?.title ?: "Class").rewrittenPreview
        } else {
            raw
        }
    }

    val lines = remember(activeDisplayContent) {
        activeDisplayContent.lines().take(MAX_RENDERED_LINES)
    }
    val matchingLineIndices = remember(lines, findQuery) {
        val q = findQuery.trim()
        if (q.isEmpty()) emptyList()
        else lines.mapIndexedNotNull { idx, line ->
            if (line.contains(q, ignoreCase = true)) idx else null
        }
    }
    LaunchedEffect(findQuery) {
        activeMatchIndex = 0
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val hScroll = rememberScrollState()

    val isObfuscatedNode = remember(state.node?.displayName) {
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
            AnimatedVisibility(visible = !zenMode) {
                CxTopBar(
                    title = output?.title ?: state.node?.displayName ?: "Inspector",
                    onBack = onBack,
                    titleContent = {
                Column {
                    Text(
                        text = output?.title ?: state.node?.displayName ?: "Inspector",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = state.node?.virtualPath.orEmpty(),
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
                    IconButton(
                        onClick = {
                            val entry = tempEntryFor(mediaFile, state.node?.displayName ?: mediaFile.name)
                            val intent = DeviceFileTools.createShareIntent(context, listOf(entry))
                            if (intent != null) {
                                runCatching { context.startActivity(Intent.createChooser(intent, "Share image")) }
                            }
                        },
                        modifier = Modifier.testTag("inspector_share_media_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Share image",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            val entry = tempEntryFor(mediaFile, state.node?.displayName ?: mediaFile.name)
                            val intent = DeviceFileTools.createOpenWithIntent(context, entry)
                            if (intent != null) {
                                runCatching { context.startActivity(Intent.createChooser(intent, "Open with")) }
                            }
                        },
                        modifier = Modifier.testTag("inspector_open_external_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = "Open externally",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                if (!showImageView) {
                    if (onTriggerAiExplain != null) {
                        IconButton(
                            enabled = output != null,
                            onClick = {
                                val out = output ?: return@IconButton
                                onTriggerAiExplain(out.title, out.backend.displayName, out.content)
                            },
                            modifier = Modifier.testTag("inspector_ai_explain_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = "Explain and deobfuscate with AI",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    if (onCompareInDiff != null) {
                        IconButton(
                            enabled = output != null,
                            onClick = {
                                val out = output ?: return@IconButton
                                onCompareInDiff(out.title, out.content)
                            },
                            modifier = Modifier.testTag("inspector_diff_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CompareArrows,
                                contentDescription = "Compare in Diff Viewer",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    if (openTabs.size > 1) {
                        IconButton(
                            onClick = {
                                tickHaptic()
                                splitViewEnabled = !splitViewEnabled
                            },
                            modifier = Modifier.testTag("inspector_split_toggle")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerticalSplit,
                                contentDescription = "Toggle split-screen dual viewer",
                                tint = if (splitViewEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    IconButton(
                        enabled = output != null,
                        onClick = {
                            tickHaptic()
                            showStringDecoder = true
                        },
                        modifier = Modifier.testTag("inspector_string_decoder_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Translate,
                            contentDescription = "Auto string decoder (Base64/Hex/XOR/URL)",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        enabled = output != null,
                        onClick = {
                            tickHaptic()
                            findOpen = !findOpen
                            if (!findOpen) findQuery = ""
                        },
                        modifier = Modifier.testTag("inspector_find_toggle")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Find in file",
                            tint = if (findOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        enabled = output != null,
                        onClick = {
                            tickHaptic()
                            val txt = output?.content ?: return@IconButton
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText(output.title, txt))
                            onCopiedMessage(context.getString(R.string.code_copied))
                        },
                        modifier = Modifier.testTag("copy_code_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = stringResource(R.string.action_copy_code),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                IconButton(
                    enabled = output != null || hasImageFile,
                    onClick = {
                        tickHaptic()
                        zenMode = true
                    },
                    modifier = Modifier.testTag("inspector_zen_toggle")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Fullscreen,
                        contentDescription = "Focus Zen Mode",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
                )
            }

            // #13 Multi-Tab Open Files Bar
            AnimatedVisibility(visible = !zenMode && openTabs.isNotEmpty()) {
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
                        openTabs.forEachIndexed { idx, tab ->
                            val isActive = state.node?.virtualPath == tab.node.virtualPath
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isActive) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        tickHaptic()
                                        onSelectTab(tab.node.virtualPath)
                                    }
                                    .testTag("inspector_tab_$idx")
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = tab.node.displayName,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Box(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .size(22.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable {
                                                tickHaptic()
                                                onCloseTab(tab.node.virtualPath)
                                            }
                                            .testTag("inspector_tab_close_$idx"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Close ${tab.node.displayName}",
                                            tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }

        if (aiExplainLoading || aiExplainText != null || aiExplainError != null) {
            AlertDialog(
                onDismissRequest = onDismissAiExplain,
                icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                title = { Text("AI Explain & Deobfuscate") },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (aiExplainLoading && aiExplainText.isNullOrBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                Text("Analyzing code & symbols…", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        aiExplainError?.let { err ->
                            Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                        aiExplainText?.takeIf { it.isNotBlank() }?.let { explanation ->
                            Text(explanation, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                confirmButton = {
                    if (!aiExplainText.isNullOrBlank()) {
                        TextButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("ByteLab AI Analysis", aiExplainText))
                                onCopiedMessage("AI analysis copied")
                            }
                        ) { Text("Copy") }
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissAiExplain) { Text("Close") }
                }
            )
        }

        // Image / Raw Hex mode switcher when viewing an extracted image asset
        AnimatedVisibility(visible = !zenMode && hasImageFile) {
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
                        onClick = { tickHaptic(); showImageView = true },
                        leadingIcon = {
                            Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("Image", style = MaterialTheme.typography.labelMedium) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.testTag("inspector_mode_image")
                    )
                    FilterChip(
                        selected = !showImageView,
                        onClick = { tickHaptic(); showImageView = false },
                        leadingIcon = {
                            Icon(Icons.Rounded.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("Raw / Hex", style = MaterialTheme.typography.labelMedium) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.testTag("inspector_mode_hex")
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    val dims = if (state.imageWidthPx > 0 && state.imageHeightPx > 0) {
                        "${state.imageWidthPx}×${state.imageHeightPx} px • "
                    } else ""
                    Text(
                        text = "$dims${formatBytes(state.extractedMediaFile!!.length(), "AUTO")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }

        val backends = output?.availableBackends.orEmpty()
        AnimatedVisibility(visible = !zenMode && !showImageView && backends.size > 1) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    backends.forEach { backend ->
                        val (chipInteraction, chipScale) = rememberBounceInteraction(0.92f)
                        FilterChip(
                            selected = backend == state.activeBackend,
                            onClick = {
                                tickHaptic()
                                onSelectBackend(backend)
                            },
                            interactionSource = chipInteraction,
                            label = { Text(backend.displayName, style = MaterialTheme.typography.labelMedium) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .graphicsLayer { scaleX = chipScale; scaleY = chipScale }
                                .testTag("backend_chip_${backend.id}")
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }

        AnimatedVisibility(visible = !zenMode && !showImageView && output != null) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Compact code readability bar: Wrap toggle + Font Size +/- + line count
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            tickHaptic()
                            wordWrap = !wordWrap
                        },
                        modifier = Modifier.testTag("inspector_wrap_toggle")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.WrapText,
                            contentDescription = "Toggle word wrap",
                            tint = if (wordWrap) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                IconButton(
                    onClick = { fontSizeSp = (fontSizeSp - 1f).coerceAtLeast(9f) },
                    modifier = Modifier.testTag("inspector_font_minus")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = "Decrease font size",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = "${fontSizeSp.toInt()}sp",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
                IconButton(
                    onClick = { fontSizeSp = (fontSizeSp + 1f).coerceAtMost(20f) },
                    modifier = Modifier.testTag("inspector_font_plus")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Increase font size",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                if (output?.backend == BackendType.SMALI && onSmaliPatchAndSign != null) {
                    FilterChip(
                        selected = showSmaliPatchDialog,
                        onClick = { tickHaptic(); showSmaliPatchDialog = true },
                        leadingIcon = { Icon(Icons.Rounded.Build, contentDescription = null, modifier = Modifier.size(14.dp)) },
                        label = { Text("Patch DEX", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.padding(end = 4.dp).testTag("inspector_patch_dex_button")
                    )
                }
                FilterChip(
                    selected = localSyntaxTheme != CodeSyntaxTheme.BYTELAB_DEFAULT,
                    onClick = {
                        tickHaptic()
                        val entries = CodeSyntaxTheme.entries
                        val next = entries[(entries.indexOf(localSyntaxTheme) + 1) % entries.size]
                        localSyntaxTheme = next
                        onUpdateSyntaxTheme?.invoke(next)
                    },
                    label = { Text(localSyntaxTheme.displayName, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.padding(end = 4.dp).testTag("inspector_syntax_theme_cycle")
                )
                FilterChip(
                    selected = showDeobfPreview,
                    onClick = { tickHaptic(); showDeobfPreview = !showDeobfPreview },
                    leadingIcon = { Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(14.dp)) },
                    label = { Text("Deobf", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.padding(end = 4.dp).testTag("inspector_deobf_toggle")
                )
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
                        modifier = Modifier
                            .weight(1f)
                            .testTag("inspector_find_input")
                    )
                    if (findQuery.isNotBlank()) {
                        Text(
                            text = if (matchingLineIndices.isEmpty()) "0" else "${activeMatchIndex + 1}/${matchingLineIndices.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (matchingLineIndices.isEmpty()) AlertRose else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                    IconButton(
                        enabled = matchingLineIndices.isNotEmpty(),
                        onClick = {
                            val next = if (activeMatchIndex <= 0) matchingLineIndices.lastIndex else activeMatchIndex - 1
                            activeMatchIndex = next
                            scope.launch { listState.animateScrollToItem(matchingLineIndices[next]) }
                        }
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Previous match")
                    }
                    IconButton(
                        enabled = matchingLineIndices.isNotEmpty(),
                        onClick = {
                            val next = (activeMatchIndex + 1) % matchingLineIndices.size
                            activeMatchIndex = next
                            scope.launch { listState.animateScrollToItem(matchingLineIndices[next]) }
                        }
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Next match")
                    }
                    IconButton(onClick = { findOpen = false; findQuery = "" }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close search")
                    }
                }
            }
            }
        }

        AnimatedVisibility(visible = !zenMode && !showImageView && isObfuscatedNode) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                shape = RoundedCornerShape(8.dp),
                color = SignalAmber.copy(alpha = if (dark) 0.2f else 0.14f),
                border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = SignalAmber,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Obfuscated name (R8/ProGuard). Original identifier was shortened during build — enable Wrap or inspect strings/Smali for clues.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        AnimatedVisibility(visible = !zenMode && !showImageView && output != null) {
            if (output != null) {
                val (fg, bg) = provenanceAccent(output.provenance)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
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
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f)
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
                        output.truncationNote?.let { note ->
                            Text(
                                text = note,
                                style = MaterialTheme.typography.labelSmall,
                                color = fg,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                }
            }
        }

        AnimatedContent(
            targetState = Triple(state.isLoading, state.error != null, showImageView),
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
            label = "inspector_body",
            modifier = Modifier.fillMaxSize()
        ) { (loading, hasErr, imageMode) ->
            when {
                loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = if (imageMode) "Extracting image preview…" else "Running ${state.activeBackend?.displayName ?: "backend"} lazily…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                hasErr -> {
                    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = state.error.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                imageMode && state.extractedMediaFile != null -> {
                    DecompiledImageViewer(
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
                    val highlightedMatchLine = matchingLineIndices.getOrNull(activeMatchIndex)
                    val isGodotText = remember(output.title, output.content) {
                        val lower = output.title.lowercase()
                        lower.endsWith(".tscn") || lower.endsWith(".tres") || output.content.trimStart().startsWith("[gd_scene") || output.content.trimStart().startsWith("[gd_resource")
                    }
                    if (showSmaliPatchDialog && onSmaliPatchAndSign != null) {
                        val defaultClass = remember(state.node?.displayName, output.content) {
                            Regex("""\.class\s+.*?(L[^;\s]+;)""").find(output.content)?.groupValues?.getOrNull(1)
                                ?: state.node?.displayName?.removeSuffix(".smali").orEmpty()
                        }
                        var pClass by remember(defaultClass) { mutableStateOf(defaultClass) }
                        var pMethod by remember { mutableStateOf("") }
                        var pAction by remember { mutableStateOf(SmaliDexPatcher.PatchAction.FORCE_RETURN_TRUE) }
                        var pMatch by remember { mutableStateOf("") }
                        var pReplace by remember { mutableStateOf("") }
                        AlertDialog(
                            onDismissRequest = { showSmaliPatchDialog = false },
                            title = { Text("Inline Smali DEX Patcher") },
                            text = {
                                Column(
                                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = pClass,
                                        onValueChange = { pClass = it },
                                        label = { Text("Target Class Descriptor") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = pMethod,
                                        onValueChange = { pMethod = it },
                                        label = { Text("Method Name (optional)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    androidx.compose.foundation.layout.FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        SmaliDexPatcher.PatchAction.entries.forEach { act ->
                                            FilterChip(
                                                selected = pAction == act,
                                                onClick = { pAction = act },
                                                label = { Text(act.label, style = MaterialTheme.typography.labelSmall) }
                                            )
                                        }
                                    }
                                    if (pAction == SmaliDexPatcher.PatchAction.REPLACE_STRING ||
                                        pAction == SmaliDexPatcher.PatchAction.NOP_INVOKE
                                    ) {
                                        OutlinedTextField(
                                            value = pMatch,
                                            onValueChange = { pMatch = it },
                                            label = { Text("Match substring") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    if (pAction == SmaliDexPatcher.PatchAction.REPLACE_STRING) {
                                        OutlinedTextField(
                                            value = pReplace,
                                            onValueChange = { pReplace = it },
                                            label = { Text("Replacement string") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(
                                    enabled = pClass.isNotBlank(),
                                    onClick = {
                                        showSmaliPatchDialog = false
                                        onSmaliPatchAndSign(pClass, pMethod, pAction, pMatch, pReplace)
                                    }
                                ) { Text("Patch & Sign APK") }
                            },
                            dismissButton = {
                                TextButton(onClick = { showSmaliPatchDialog = false }) { Text("Cancel") }
                            }
                        )
                    }
                    if (showStringDecoder) {
                        val decodedCandidates = remember(output.content) {
                            StringDecoderAndNetworkExtractor.detectAndDecodeStrings(output.content, maxResults = 40)
                        }
                        val multiDecryptResults = remember(xorInputText, xorCustomKey) {
                            if (xorInputText.length >= 2) {
                                DeobfuscationEngine.decryptMultiLayer(xorInputText, xorCustomKey)
                            } else emptyList()
                        }
                        AlertDialog(
                            onDismissRequest = { showStringDecoder = false },
                            title = { Text("String Decryptor & Deobfuscator") },
                            text = {
                                Column(
                                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        "${decodedCandidates.size} encoded candidates detected (Base64, Hex, URL, Unicode).",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    OutlinedTextField(
                                        value = xorInputText,
                                        onValueChange = { xorInputText = it },
                                        label = { Text("Ciphertext (Hex, Base64, ROT, XOR)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth().testTag("xor_decoder_input")
                                    )
                                    OutlinedTextField(
                                        value = xorCustomKey,
                                        onValueChange = { xorCustomKey = it },
                                        label = { Text("Optional repeating XOR key (ASCII or hex)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth().testTag("xor_custom_key_input")
                                    )
                                    if (multiDecryptResults.isNotEmpty()) {
                                        Text("Decrypted Candidates", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                        multiDecryptResults.forEach { dec ->
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(modifier = Modifier.padding(8.dp)) {
                                                    Text("${dec.method} • Key ${dec.keyHint}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                                    Text(dec.plaintext, fontFamily = codeFontFamily, fontSize = 11.sp)
                                                }
                                            }
                                        }
                                    }
                                    decodedCandidates.take(25).forEach { cand ->
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(modifier = Modifier.padding(8.dp)) {
                                                Text(cand.kind.label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                                Text(cand.encoded, fontFamily = codeFontFamily, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                Text(cand.decoded, fontFamily = codeFontFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface)
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { showStringDecoder = false }) { Text("Close") }
                            }
                        )
                    }
                    val secondaryTab = remember(openTabs, splitTabIndex, state.node?.virtualPath) {
                        openTabs.getOrNull(splitTabIndex.coerceIn(0, (openTabs.size - 1).coerceAtLeast(0)))
                            ?: openTabs.firstOrNull { it.node.virtualPath != state.node?.virtualPath }
                    }
                    val syntaxPalette = remember(localSyntaxTheme, dark) {
                        SyntaxHighlighter.paletteFor(localSyntaxTheme, dark)
                    }
                    val canvasBg = syntaxPalette.background ?: MaterialTheme.colorScheme.surface
                    val defaultTextCol = syntaxPalette.defaultText ?: SyntaxHighlighter.defaultLineColor(dark)
                    val pinchZoomModifier = Modifier.pointerInput(Unit) {
                        detectTransformGestures { _, _, zoom, _ ->
                            if (zoom != 1f) {
                                fontSizeSp = (fontSizeSp * zoom).coerceIn(9f, 24f)
                            }
                        }
                    }
                    val codeModifier = if (wordWrap) {
                        Modifier
                            .fillMaxSize()
                            .background(canvasBg)
                            .then(pinchZoomModifier)
                    } else {
                        Modifier
                            .fillMaxSize()
                            .background(canvasBg)
                            .then(pinchZoomModifier)
                            .horizontalScroll(hScroll)
                    }
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (isGodotText) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilterChip(
                                    selected = showGodotTree,
                                    onClick = { showGodotTree = !showGodotTree },
                                    label = { Text(if (showGodotTree) "Godot Scene Tree" else "Show Godot Tree") },
                                    modifier = Modifier.testTag("godot_tree_toggle")
                                )
                            }
                        }
                        if (isGodotText && showGodotTree) {
                            val formattedTree = remember(output.content) {
                                GodotAndUnityParser.formatGodotResourcePreview(output.content)
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = formattedTree,
                                    fontFamily = codeFontFamily,
                                    fontSize = 11.sp,
                                    modifier = Modifier
                                        .padding(10.dp)
                                        .horizontalScroll(rememberScrollState())
                                )
                            }
                        }
                        if (splitViewEnabled && secondaryTab != null) {
                            Row(modifier = Modifier.fillMaxSize().testTag("inspector_split_container")) {
                                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                                    LazyColumn(
                                        state = listState,
                                        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                    ) {
                                        itemsIndexed(lines, key = { idx, _ -> idx }) { idx, rawLine ->
                                            Row(modifier = Modifier.fillMaxWidth()) {
                                                Text("${idx + 1}", fontFamily = codeFontFamily, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f), modifier = Modifier.width(26.dp))
                                                Text(rawLine, fontFamily = codeFontFamily, fontSize = (fontSizeSp - 1.5f).coerceAtLeast(8.5f).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                                Box(modifier = Modifier.width(1.dp).fillMaxSize().background(MaterialTheme.colorScheme.outline))
                                Column(modifier = Modifier.weight(1f).fillMaxSize()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 6.dp, vertical = 2.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            secondaryTab.output?.title ?: secondaryTab.node.displayName,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (openTabs.size > 1) {
                                            TextButton(onClick = { splitTabIndex = (splitTabIndex + 1) % openTabs.size }) {
                                                Text("Next", style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                    val rightContent = secondaryTab.output?.content.orEmpty()
                                    val rightLines = remember(rightContent) { rightContent.lines().take(MAX_RENDERED_LINES) }
                                    LazyColumn(
                                        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                    ) {
                                        itemsIndexed(rightLines, key = { idx, _ -> idx }) { idx, rawLine ->
                                            Row(modifier = Modifier.fillMaxWidth()) {
                                                Text("${idx + 1}", fontFamily = codeFontFamily, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f), modifier = Modifier.width(26.dp))
                                                Text(rawLine, fontFamily = codeFontFamily, fontSize = (fontSizeSp - 1.5f).coerceAtLeast(8.5f).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                    LazyColumn(
                        state = listState,
                        modifier = codeModifier,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        itemsIndexed(lines, key = { idx, _ -> idx }) { idx, rawLine ->
                            val styled = remember(rawLine, isSmali, dark, q, localSyntaxTheme) {
                                val base = SyntaxHighlighter.highlightLine(
                                    line = rawLine,
                                    isSmali = isSmali,
                                    darkTheme = dark,
                                    syntaxTheme = localSyntaxTheme
                                )
                                if (q.isEmpty()) base else applyFindHighlight(base, rawLine, q)
                            }
                            val isActiveLine = highlightedMatchLine == idx
                            Row(
                                modifier = Modifier
                                    .then(if (wordWrap) Modifier.fillMaxWidth() else Modifier)
                                    .background(
                                        if (isActiveLine) SignalAmber.copy(alpha = 0.22f)
                                        else Color.Transparent
                                    )
                                    .padding(vertical = 1.dp)
                            ) {
                                Text(
                                    text = (idx + 1).toString().padStart(4, ' '),
                                    fontFamily = codeFontFamily,
                                    fontSize = (fontSizeSp - 1f).coerceAtLeast(8.5f).sp,
                                    color = defaultTextCol.copy(alpha = 0.48f),
                                    modifier = Modifier.width(38.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = styled,
                                    fontFamily = codeFontFamily,
                                    fontSize = fontSizeSp.sp,
                                    lineHeight = (fontSizeSp * 1.42f).sp,
                                    color = defaultTextCol,
                                    softWrap = wordWrap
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

        AnimatedVisibility(
            visible = zenMode,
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
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(20.dp))
                    .clickable {
                        tickHaptic()
                        zenMode = false
                    }
                    .testTag("inspector_exit_zen_button")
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
private fun DecompiledImageViewer(
    imageFile: File,
    displayName: String,
    widthPx: Int,
    heightPx: Int,
    dark: Boolean
) {
    val context = LocalContext.current
    var scale by remember(imageFile.absolutePath) { mutableFloatStateOf(1f) }
    var offset by remember(imageFile.absolutePath) { mutableStateOf(Offset.Zero) }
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
                        onDoubleTap = {
                            if (scale > 1.2f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.5f
                            }
                        }
                    )
                }
                .pointerInput(imageFile.absolutePath) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(0.5f, 8f)
                        scale = nextScale
                        offset = if (nextScale <= 1f) Offset.Zero else offset + pan
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (showCheckerboard) {
                TransparencyCheckerboard(
                    dark = dark,
                    modifier = Modifier.fillMaxSize()
                )
            }
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(imageFile)
                    .crossfade(true)
                    .build(),
                contentDescription = displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                        rotationZ = rotationDeg
                    }
                    .testTag("inspector_rendered_image")
            )
        }

        // Bottom controls bar for image inspection
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayName.substringAfterLast('.').uppercase(Locale.US) +
                                if (widthPx > 0 && heightPx > 0) " • ${widthPx}×${heightPx}" else "",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Zoom ${(scale * 100).toInt()}% • Double-tap or pinch",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { showCheckerboard = !showCheckerboard },
                            modifier = Modifier.testTag("inspector_checkerboard_toggle")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GridOn,
                                contentDescription = "Toggle transparency grid",
                                tint = if (showCheckerboard) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { rotationDeg = (rotationDeg + 90f) % 360f },
                            modifier = Modifier.testTag("inspector_rotate_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RotateRight,
                                contentDescription = "Rotate 90 degrees",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(
                            onClick = {
                                scale = 1f
                                offset = Offset.Zero
                                rotationDeg = 0f
                            },
                            modifier = Modifier.testTag("inspector_reset_image_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Reset image view",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TransparencyCheckerboard(
    dark: Boolean,
    modifier: Modifier = Modifier
) {
    val c1 = if (dark) Color(0xFF23262E) else Color(0xFFFFFFFF)
    val c2 = if (dark) Color(0xFF2E323C) else Color(0xFFE1E5EB)
    Canvas(modifier = modifier) {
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

private fun tempEntryFor(file: File, displayName: String): DeviceFileEntry {
    val ext = displayName.substringAfterLast('.', file.extension).lowercase(Locale.US)
    return DeviceFileEntry(
        id = "inspector:${file.absolutePath}",
        name = displayName,
        isDirectory = false,
        sizeBytes = file.length(),
        lastModifiedMs = file.lastModified(),
        extension = ext,
        localPath = file.absolutePath,
        category = DeviceFileBrowser.classifyCategory(displayName, ext)
    )
}

private const val MAX_RENDERED_LINES = 2500
