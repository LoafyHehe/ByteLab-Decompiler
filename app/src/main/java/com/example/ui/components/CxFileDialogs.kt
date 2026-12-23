package com.example.ui.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.engine.ApkQuickInfo
import com.example.core.engine.BatchRenameCase
import com.example.core.engine.BatchRenameConfig
import com.example.core.engine.BatchRenamePreviewItem
import com.example.core.engine.DeviceFileEntry
import com.example.core.engine.DeviceFileTools
import com.example.core.engine.FileChecksumResult
import com.example.core.engine.FolderSummary
import com.example.ui.theme.AlertRose
import com.example.ui.theme.ProvenanceEmerald
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * CX File Explorer-inspired Properties Dialog:
 * - Basic file metadata
 * - Async recursive folder summary (total bytes, file & subfolder counts)
 * - Async APK archive metadata (package ID, version, SDK levels, permissions)
 * - Streaming CRC32 / MD5 / SHA-1 / SHA-256 checksum calculator with copy & paste-to-verify matcher
 */
@Composable
fun DevicePropertiesDialog(
    entry: DeviceFileEntry,
    fileSizeUnit: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val modStr = remember(entry.lastModifiedMs) {
        if (entry.lastModifiedMs > 0L) {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(entry.lastModifiedMs))
        } else "—"
    }

    var folderSummary by remember(entry.id) { mutableStateOf<FolderSummary?>(null) }
    var apkInfo by remember(entry.id) { mutableStateOf<ApkQuickInfo?>(null) }
    var checksums by remember(entry.id) { mutableStateOf<FileChecksumResult?>(null) }
    var checksumError by remember(entry.id) { mutableStateOf<String?>(null) }
    var isHashing by remember(entry.id) { mutableStateOf(false) }
    var verifyInput by remember(entry.id) { mutableStateOf("") }
    var copiedLabel by remember(entry.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(entry.id) {
        if (entry.isDirectory && entry.localPath != null) {
            folderSummary = withContext(Dispatchers.IO) {
                DeviceFileTools.summarizeFolder(File(entry.localPath))
            }
        } else if (entry.extension.equals("apk", ignoreCase = true) && entry.localPath != null) {
            apkInfo = withContext(Dispatchers.IO) {
                DeviceFileTools.readApkQuickInfo(context, entry)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Properties") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Type: ${if (entry.isDirectory) "Folder" else DeviceFileTools.mimeTypeFor(entry.name)}",
                    style = MaterialTheme.typography.bodySmall
                )
                if (!entry.isDirectory) {
                    Text(
                        text = "Size: ${formatBytes(entry.sizeBytes, fileSizeUnit)} (${entry.sizeBytes} bytes)",
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    val sum = folderSummary
                    if (sum == null) {
                        Text("Calculating folder contents…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        val truncMark = if (sum.truncated) "+" else ""
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Rounded.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Column {
                                    Text(
                                        text = "Contains: ${sum.fileCount}$truncMark files, ${sum.folderCount}$truncMark folders",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = "Total size: ${formatBytes(sum.totalBytes, fileSizeUnit)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
                Text("Modified: $modStr", style = MaterialTheme.typography.bodySmall)
                Text(
                    text = "Path: ${entry.localPath ?: entry.documentUri?.toString() ?: "—"}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                apkInfo?.let { apk ->
                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth().testTag("properties_apk_card")
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.Android, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Text("APK Package Info", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            }
                            if (!apk.appLabel.isNullOrBlank()) {
                                Text("App Name: ${apk.appLabel}", style = MaterialTheme.typography.bodySmall)
                            }
                            Text("Package: ${apk.packageName}", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                            Text("Version: ${apk.versionName ?: "—"} (code ${apk.versionCode})", style = MaterialTheme.typography.bodySmall)
                            Text("SDK: min ${apk.minSdk} • target ${apk.targetSdk} • ${apk.permissionsCount} permissions", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                if (!entry.isDirectory) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.Fingerprint, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Text("Checksums", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        }
                        if (checksums == null && !isHashing) {
                            OutlinedButton(
                                onClick = {
                                    isHashing = true
                                    checksumError = null
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            DeviceFileTools.computeChecksums(context, entry)
                                        }
                                        res.onSuccess { checksums = it }
                                            .onFailure { checksumError = it.message ?: "Unable to hash file." }
                                        isHashing = false
                                    }
                                },
                                modifier = Modifier.height(48.dp).testTag("device_properties_compute_checksums")
                            ) {
                                Text("Compute")
                            }
                        }
                    }

                    if (isHashing) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("Hashing file…", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    checksumError?.let { err ->
                        Text(err, style = MaterialTheme.typography.bodySmall, color = AlertRose)
                    }

                    checksums?.let { hashes ->
                        val hashRows = listOf(
                            "CRC32" to hashes.crc32,
                            "MD5" to hashes.md5,
                            "SHA-1" to hashes.sha1,
                            "SHA-256" to hashes.sha256
                        )
                        hashRows.forEach { (algo, digest) ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(algo, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                        Text(
                                            text = digest,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(digest))
                                            copiedLabel = algo
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentCopy,
                                            contentDescription = "Copy $algo",
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                        if (copiedLabel != null) {
                            Text("Copied $copiedLabel to clipboard.", style = MaterialTheme.typography.labelSmall, color = ProvenanceEmerald)
                        }

                        OutlinedTextField(
                            value = verifyInput,
                            onValueChange = { verifyInput = it },
                            label = { Text("Compare expected hash") },
                            placeholder = { Text("Paste MD5, SHA-1, SHA-256, or CRC32") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.fillMaxWidth().testTag("device_checksum_verify_input")
                        )

                        val trimmedExpected = verifyInput.trim().lowercase(Locale.US)
                        if (trimmedExpected.isNotEmpty()) {
                            val matchedAlgo = hashRows.firstOrNull { it.second.equals(trimmedExpected, ignoreCase = true) }?.first
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.testTag("device_checksum_verify_result")
                            ) {
                                Icon(
                                    imageVector = if (matchedAlgo != null) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = if (matchedAlgo != null) ProvenanceEmerald else AlertRose,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (matchedAlgo != null) "Matches $matchedAlgo checksum" else "Checksum mismatch",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (matchedAlgo != null) ProvenanceEmerald else AlertRose,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

/**
 * CX File Explorer-inspired Batch Rename dialog with Find & Replace, Prefix/Suffix,
 * Sequential Numbering, Case transform, and live collision-checked preview.
 */
@Composable
fun BatchRenameDialog(
    entries: List<DeviceFileEntry>,
    onDismiss: () -> Unit,
    onApply: (List<BatchRenamePreviewItem>) -> Unit
) {
    var findText by remember { mutableStateOf("") }
    var replaceText by remember { mutableStateOf("") }
    var prefix by remember { mutableStateOf("") }
    var suffix by remember { mutableStateOf("") }
    var numberBase by remember { mutableStateOf("") }
    var caseMode by remember { mutableStateOf(BatchRenameCase.KEEP) }

    val config = remember(findText, replaceText, prefix, suffix, numberBase, caseMode) {
        BatchRenameConfig(
            findText = findText,
            replaceText = replaceText,
            prefix = prefix,
            suffix = suffix,
            numberPatternBase = numberBase,
            caseMode = caseMode
        )
    }
    val previews = remember(entries, config) {
        DeviceFileTools.previewBatchRename(entries, config)
    }
    val actionableCount = previews.count { it.changed && !it.conflict }
    val conflictCount = previews.count { it.conflict }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Batch Rename (${entries.size})") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = prefix,
                        onValueChange = { prefix = it },
                        label = { Text("Prefix") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("batch_rename_prefix_input")
                    )
                    OutlinedTextField(
                        value = suffix,
                        onValueChange = { suffix = it },
                        label = { Text("Suffix") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("batch_rename_suffix_input")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = findText,
                        onValueChange = { findText = it },
                        label = { Text("Find") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("batch_rename_find_input")
                    )
                    OutlinedTextField(
                        value = replaceText,
                        onValueChange = { replaceText = it },
                        label = { Text("Replace") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("batch_rename_replace_input")
                    )
                }
                OutlinedTextField(
                    value = numberBase,
                    onValueChange = { numberBase = it },
                    label = { Text("Numbered pattern base (optional)") },
                    placeholder = { Text("e.g. Track → Track_01, Track_02") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("batch_rename_number_input")
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BatchRenameCase.entries.forEach { mode ->
                        FilterChip(
                            selected = caseMode == mode,
                            onClick = { caseMode = mode },
                            label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }
                HorizontalDivider()
                Text(
                    text = if (conflictCount > 0) {
                        "Preview ($actionableCount ready, $conflictCount conflict(s) skipped)"
                    } else {
                        "Preview ($actionableCount change(s))"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (conflictCount > 0) AlertRose else MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
                previews.take(25).forEach { item ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (item.conflict) AlertRose.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                            Text(
                                text = item.entry.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "→ ${item.newName}" + if (item.conflict) " (conflict)" else "",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (item.changed) FontWeight.SemiBold else FontWeight.Normal,
                                color = when {
                                    item.conflict -> AlertRose
                                    item.changed -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onApply(previews) },
                enabled = actionableCount > 0,
                modifier = Modifier.height(48.dp).testTag("device_batch_rename_confirm")
            ) {
                Text("Rename ($actionableCount)")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/**
 * CX File Explorer-inspired Inline Text Viewer & Editor Dialog:
 * displays line/char stats, Copy button, and allows editing & saving writable text/code files.
 */
@Composable
fun InlineTextEditorDialog(
    title: String,
    initialContent: String,
    isEditable: Boolean,
    entry: DeviceFileEntry?,
    onDismiss: () -> Unit,
    onSave: ((DeviceFileEntry, String) -> Unit)?
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var draft by remember(title, initialContent) { mutableStateOf(initialContent) }
    var copiedNotice by remember(title) { mutableStateOf(false) }
    val isDirty = isEditable && entry != null && onSave != null && draft != initialContent
    val lineCount = remember(draft) { if (draft.isEmpty()) 0 else draft.count { it == '\n' } + 1 }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title + if (isDirty) " •" else "",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$lineCount lines • ${draft.length} chars • " + if (isEditable && onSave != null) "Editable" else "Read-only",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(draft))
                        copiedNotice = true
                    }
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy text")
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (copiedNotice) {
                    Text("Copied to clipboard.", style = MaterialTheme.typography.labelSmall, color = ProvenanceEmerald)
                }
                if (isEditable && entry != null && onSave != null) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 200.dp, max = 360.dp)
                            .testTag("device_editor_textfield")
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = draft,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (isEditable && entry != null && onSave != null) {
                Button(
                    onClick = { onSave(entry, draft) },
                    enabled = isDirty,
                    modifier = Modifier.height(48.dp).testTag("device_editor_save_button")
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save")
                }
            } else {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
        dismissButton = {
            if (isEditable && entry != null && onSave != null) {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}
