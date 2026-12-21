package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.engine.BackendType
import com.example.ui.components.CxTopBar
import com.example.ui.components.ProvenanceBadge
import com.example.ui.components.SyntaxHighlighter
import com.example.ui.components.provenanceAccent
import com.example.ui.components.rememberBounceInteraction
import com.example.ui.theme.AlertRose
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.viewmodel.InspectorState

@Composable
fun CodeInspectorScreen(
    state: InspectorState,
    onSelectBackend: (BackendType) -> Unit,
    onBack: () -> Unit,
    onCopiedMessage: (String) -> Unit,
    onReleaseDecompiler: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }
    DisposableEffect(Unit) {
        onDispose { onReleaseDecompiler() }
    }
    val context = LocalContext.current
    val dark = LocalIsDarkTheme.current
    val output = state.output
    val lines = remember(output?.content) {
        output?.content?.lines()?.take(MAX_RENDERED_LINES).orEmpty()
    }
    val hScroll = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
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
                IconButton(
                    enabled = output != null,
                    onClick = {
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
        )

        val backends = output?.availableBackends.orEmpty()
        if (backends.size > 1) {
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
                        onClick = { onSelectBackend(backend) },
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

        AnimatedContent(
            targetState = Triple(state.isLoading, state.error != null, output?.backend),
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
            label = "inspector_body",
            modifier = Modifier.fillMaxSize()
        ) { (loading, hasErr, _) ->
            when {
                loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Running ${state.activeBackend?.displayName ?: "backend"} lazily…",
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
                output != null -> {
                    val isSmali = output.backend == BackendType.SMALI
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface)
                            .horizontalScroll(hScroll),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        itemsIndexed(lines, key = { idx, _ -> idx }) { idx, rawLine ->
                            val styled = remember(rawLine, isSmali, dark) {
                                SyntaxHighlighter.highlightLine(rawLine, isSmali, darkTheme = dark)
                            }
                            Row(modifier = Modifier.padding(vertical = 1.dp)) {
                                Text(
                                    text = (idx + 1).toString().padStart(4, ' '),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.width(38.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = styled,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    color = SyntaxHighlighter.defaultLineColor(dark),
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val MAX_RENDERED_LINES = 2500
