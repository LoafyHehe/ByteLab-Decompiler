package com.example.desktop.ui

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.SourceProvenance
import com.example.core.engine.SourceReconstructionEngine

private data class DesktopSearchHit(
    val id: String,
    val name: String,
    val qualifiedName: String,
    val symbolKind: String,
    val virtualPath: String,
    val provenance: SourceProvenance
)

private val searchKindOptions = listOf(
    null to "All",
    "CLASS" to "Classes",
    "METHOD" to "Methods",
    "NATIVE" to "Native / PE",
    "RESOURCE" to "Resources",
    "ASSET" to "Assets"
)

@Composable
fun DesktopSearchScreen(
    bundle: SourceReconstructionEngine.AnalysisBundle?,
    initialQuery: String,
    onBack: () -> Unit,
    onOpenNode: (ReconstructedNode) -> Unit,
    modifier: Modifier = Modifier
) {
    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    var activeKind by remember { mutableStateOf<String?>(null) }

    val nodeByPath = remember(bundle?.projectId) {
        bundle?.nodes?.associateBy { it.virtualPath }.orEmpty()
    }

    val allHits = remember(bundle?.projectId) {
        if (bundle == null) return@remember emptyList()
        val out = ArrayList<DesktopSearchHit>(bundle.dexClasses.size + bundle.platformSymbols.size + bundle.nodes.size)
        bundle.dexClasses.forEach { cls ->
            val vPath = bundle.nodes.firstOrNull {
                it.rawArchivePath == cls.dexEntryName && it.displayName.startsWith(cls.simpleName)
            }?.virtualPath ?: "src/${cls.packageName.replace('.', '/')}/${cls.simpleName}.java"
            out += DesktopSearchHit(
                id = "cls:${cls.descriptor}",
                name = cls.simpleName,
                qualifiedName = "${cls.packageName}.${cls.simpleName}",
                symbolKind = "CLASS",
                virtualPath = vPath,
                provenance = SourceProvenance.DECOMPILED_REPRESENTATION
            )
        }
        bundle.memberHints.take(1200).forEachIndexed { idx, m ->
            val vPath = bundle.nodes.firstOrNull {
                it.rawArchivePath == m.dexEntryName &&
                    (it.displayName.startsWith(m.ownerSimpleName) || it.virtualPath.endsWith("${m.ownerBinaryName}.java"))
            }?.virtualPath ?: "src/${m.ownerBinaryName}.java"
            out += DesktopSearchHit(
                id = "mem:$idx:${m.name}",
                name = m.name,
                qualifiedName = "${m.ownerBinaryName}.${m.name}",
                symbolKind = if (m.kind == "METHOD") "METHOD" else "CLASS",
                virtualPath = vPath,
                provenance = SourceProvenance.DECOMPILED_REPRESENTATION
            )
        }
        bundle.platformSymbols.forEachIndexed { idx, s ->
            out += DesktopSearchHit(
                id = "plat:$idx:${s.name}",
                name = s.name,
                qualifiedName = s.qualifiedName,
                symbolKind = if (s.kind.contains("METHOD", true) || s.kind.contains("FUNC", true)) "METHOD" else "NATIVE",
                virtualPath = s.virtualPath,
                provenance = s.provenance
            )
        }
        bundle.nodes.filter { it.kind != NodeKind.FOLDER }.forEach { n ->
            val sk = when (n.kind) {
                NodeKind.RESOURCE_XML, NodeKind.RESOURCE_TABLE, NodeKind.MANIFEST, NodeKind.PLIST -> "RESOURCE"
                NodeKind.NATIVE_LIB, NodeKind.PE_NATIVE, NodeKind.CPP_UNIT, NodeKind.CPP_HEADER, NodeKind.GO_PACKAGE, NodeKind.RUST_CRATE, NodeKind.IOS_BINARY -> "NATIVE"
                NodeKind.ASSET -> "ASSET"
                else -> "CLASS"
            }
            out += DesktopSearchHit(
                id = "node:${n.virtualPath}",
                name = n.displayName,
                qualifiedName = n.virtualPath,
                symbolKind = sk,
                virtualPath = n.virtualPath,
                provenance = n.provenance
            )
        }
        out
    }

    val results = remember(allHits, query, activeKind) {
        val q = query.trim()
        allHits.asSequence()
            .filter { hit -> activeKind == null || hit.symbolKind == activeKind }
            .filter { hit ->
                q.isEmpty() ||
                    hit.name.contains(q, ignoreCase = true) ||
                    hit.qualifiedName.contains(q, ignoreCase = true) ||
                    hit.virtualPath.contains(q, ignoreCase = true)
            }
            .take(350)
            .toList()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        CxTopBar(
            title = "Symbol Search",
            onBack = onBack,
            titleContent = {
                Column {
                    Text(
                        text = "Symbol & File Search",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = bundle?.displayName ?: "No workspace selected",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        )

        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                enabled = bundle != null,
                placeholder = { Text("Search classes, C++ functions, strings, native symbols, resources…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Clear, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                searchKindOptions.forEach { (kind, label) ->
                    FilterChip(
                        selected = activeKind == kind,
                        onClick = { activeKind = kind },
                        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        if (bundle == null) {
            Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f), modifier = Modifier.size(44.dp))
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Analyze an APK, DLL, EXE, IPA, or ZIP workspace first to search symbols and files.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
            return
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "${results.size} match(es) displayed",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "${allHits.size} total indexed symbols",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            items(results, key = { it.id }) { hit ->
                val targetNode = nodeByPath[hit.virtualPath]
                    ?: bundle.nodes.firstOrNull { it.kind != NodeKind.FOLDER && (it.virtualPath == hit.virtualPath || it.displayName == hit.name) }
                    ?: bundle.nodes.firstOrNull { it.kind != NodeKind.FOLDER }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .bounceClick(pressedScale = 0.98f) {
                            if (targetNode != null) onOpenNode(targetNode)
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = hit.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = hit.symbolKind,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Text(
                                text = hit.qualifiedName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            ProvenanceBadge(hit.provenance)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}
