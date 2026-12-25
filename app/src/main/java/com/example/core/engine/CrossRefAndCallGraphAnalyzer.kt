package com.example.core.engine

import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.zip.ZipFile

/**
 * Pure-JVM analyzer for:
 * 1) Interactive Call Graph (Feature #12) across DEX bytecode and source archives
 * 2) Native Symbol & String Cross-Referencer (Feature #8) across ELF (.so), PE (.dll/.exe), and Mach-O
 */
object CrossRefAndCallGraphAnalyzer {

    data class CallGraphNode(
        val id: String,
        val label: String,
        val packageOrOwner: String,
        val incomingCount: Int,
        val outgoingCount: Int
    )

    data class CallGraphEdge(
        val callerId: String,
        val calleeId: String,
        val count: Int = 1
    )

    data class CallGraphResult(
        val nodes: List<CallGraphNode>,
        val edges: List<CallGraphEdge>,
        val summaryNote: String
    ) {
        fun callersOf(nodeId: String): List<CallGraphEdge> = edges.filter { it.calleeId == nodeId }
        fun calleesOf(nodeId: String): List<CallGraphEdge> = edges.filter { it.callerId == nodeId }
    }

    data class NativeStringXref(
        val value: String,
        val offsetHex: String,
        val sectionOrRegion: String,
        val referencedBySymbols: List<String>
    )

    data class NativeXrefReport(
        val targetName: String,
        val binaryFormat: String,
        val importedSymbols: List<String>,
        val exportedSymbols: List<String>,
        val stringXrefs: List<NativeStringXref>,
        val summaryNote: String
    )

    fun buildCallGraphFromArchive(archiveFile: File, maxDexFiles: Int = 4, maxEdges: Int = 1800): CallGraphResult {
        if (!archiveFile.exists()) {
            return CallGraphResult(emptyList(), emptyList(), "Archive file not found.")
        }
        val edgeCounts = LinkedHashMap<Pair<String, String>, Int>()
        val nodeOwners = LinkedHashMap<String, String>()
        val isZip = StreamingArchiveReader().isZipArchive(archiveFile)

        if (isZip) {
            runCatching {
                ZipFile(archiveFile).use { zf ->
                    val dexEntries = zf.entries().asSequence()
                        .filter { !it.isDirectory && it.name.endsWith(".dex", ignoreCase = true) }
                        .take(maxDexFiles)
                        .toList()

                    for (entry in dexEntries) {
                        val tmp = File.createTempFile("bl_cg_", ".dex")
                        try {
                            zf.getInputStream(entry).use { input ->
                                tmp.outputStream().use { out -> input.copyTo(out) }
                            }
                            val dex = DexFileFactory.loadDexFile(tmp, Opcodes.getDefault())
                            for (cls in dex.classes) {
                                val clsName = descriptorToReadable(cls.type)
                                if (isFrameworkClass(clsName)) continue
                                for (method in cls.methods) {
                                    val callerId = "$clsName.${method.name}"
                                    nodeOwners[callerId] = clsName
                                    val impl = method.implementation ?: continue
                                    for (insn in impl.instructions) {
                                        if (edgeCounts.size >= maxEdges) break
                                        val refInsn = insn as? ReferenceInstruction ?: continue
                                        val mRef = refInsn.reference as? MethodReference ?: continue
                                        val targetClass = descriptorToReadable(mRef.definingClass)
                                        if (targetClass.startsWith("java.lang.Object") || targetClass.startsWith("kotlin.jvm.internal")) continue
                                        val calleeId = "$targetClass.${mRef.name}"
                                        nodeOwners[calleeId] = targetClass
                                        val key = callerId to calleeId
                                        edgeCounts[key] = (edgeCounts[key] ?: 0) + 1
                                    }
                                    if (edgeCounts.size >= maxEdges) break
                                }
                                if (edgeCounts.size >= maxEdges) break
                            }
                        } finally {
                            tmp.delete()
                        }
                    }

                    // Fallback: scan plain text / JS / TS / Kotlin / Python / C files if no DEX found
                    if (edgeCounts.isEmpty()) {
                        scanTextCallEdges(zf, edgeCounts, nodeOwners, maxEdges)
                    }
                }
            }
        }

        val incoming = HashMap<String, Int>()
        val outgoing = HashMap<String, Int>()
        val edges = edgeCounts.entries.map { (pair, cnt) ->
            outgoing[pair.first] = (outgoing[pair.first] ?: 0) + 1
            incoming[pair.second] = (incoming[pair.second] ?: 0) + 1
            CallGraphEdge(callerId = pair.first, calleeId = pair.second, count = cnt)
        }
        val nodes = nodeOwners.keys.map { id ->
            val shortLabel = id.substringAfterLast('.')
            val owner = nodeOwners[id].orEmpty()
            CallGraphNode(
                id = id,
                label = shortLabel,
                packageOrOwner = owner,
                incomingCount = incoming[id] ?: 0,
                outgoingCount = outgoing[id] ?: 0
            )
        }.sortedByDescending { it.incomingCount + it.outgoingCount }

        return CallGraphResult(
            nodes = nodes,
            edges = edges,
            summaryNote = "Indexed ${nodes.size} method/function nodes and ${edges.size} call edges."
        )
    }

    private fun scanTextCallEdges(
        zf: ZipFile,
        edgeCounts: MutableMap<Pair<String, String>, Int>,
        nodeOwners: MutableMap<String, String>,
        maxEdges: Int
    ) {
        val fnDeclRegex = Regex("""(?:fun|function|def|fn)\s+([A-Za-z_][A-Za-z0-9_]{1,48})\s*\(""")
        val callRegex = Regex("""\b([A-Za-z_][A-Za-z0-9_]{2,48})\s*\(""")
        val skipCalls = setOf("if", "for", "while", "when", "switch", "catch", "return", "typeof", "sizeof")

        val textEntries = zf.entries().asSequence()
            .filter {
                !it.isDirectory && it.size in 1..256_000 &&
                    it.name.substringAfterLast('.', "").lowercase() in setOf("kt", "java", "js", "ts", "tsx", "py", "rs", "c", "cpp", "cs", "go")
            }
            .take(60)
            .toList()

        for (entry in textEntries) {
            if (edgeCounts.size >= maxEdges) break
            val content = zf.getInputStream(entry).use { String(it.readNBytes(128 * 1024), StandardCharsets.UTF_8) }
            val fileLabel = entry.name.substringAfterLast('/')
            var currentFn = "$fileLabel.<top>"
            nodeOwners[currentFn] = entry.name
            for (line in content.lineSequence()) {
                val decl = fnDeclRegex.find(line)?.groupValues?.get(1)
                if (decl != null) {
                    currentFn = "$fileLabel.$decl"
                    nodeOwners[currentFn] = entry.name
                    continue
                }
                for (m in callRegex.findAll(line)) {
                    val callee = m.groupValues[1]
                    if (callee in skipCalls) continue
                    val calleeId = callee
                    nodeOwners.putIfAbsent(calleeId, "symbol")
                    val key = currentFn to calleeId
                    edgeCounts[key] = (edgeCounts[key] ?: 0) + 1
                    if (edgeCounts.size >= maxEdges) return
                }
            }
        }
    }

    fun analyzeNativeCrossReferences(
        binaryBytes: ByteArray,
        targetName: String,
        elfInspection: ElfInspection? = null
    ): NativeXrefReport {
        val format = when {
            binaryBytes.size >= 4 && binaryBytes[0] == 0x7F.toByte() && binaryBytes[1] == 'E'.code.toByte() -> "ELF"
            binaryBytes.size >= 2 && binaryBytes[0] == 'M'.code.toByte() && binaryBytes[1] == 'Z'.code.toByte() -> "Windows PE"
            binaryBytes.size >= 4 && (
                (binaryBytes[0] == 0xCF.toByte() && binaryBytes[1] == 0xFA.toByte()) ||
                    (binaryBytes[0] == 0xFE.toByte() && binaryBytes[1] == 0xED.toByte())
                ) -> "Mach-O"
            else -> "Binary"
        }

        val imported = ArrayList<String>()
        val exported = ArrayList<String>()
        if (elfInspection != null) {
            imported.addAll(elfInspection.importedSymbols.take(250))
            exported.addAll(elfInspection.exportedSymbols.take(250))
        }

        // Extract high-signal ASCII strings with file offsets and correlate with nearby symbols/APIs
        val stringsWithOffsets = extractAsciiStringsWithOffsets(binaryBytes, minLength = 5, maxStrings = 350)
        val xrefs = ArrayList<NativeStringXref>(stringsWithOffsets.size)
        val symbolPool = (exported + imported + elfInspection?.jniEntrypoints.orEmpty()).distinct()

        for ((offset, value) in stringsWithOffsets) {
            val lower = value.lowercase()
            val linked = symbolPool.filter { sym ->
                val token = sym.substringAfterLast('_').substringAfterLast(':').lowercase()
                token.length >= 4 && (lower.contains(token) || value.contains(sym, ignoreCase = true))
            }.take(6)

            val region = when {
                elfInspection != null && elfInspection.sections.isNotEmpty() -> {
                    when {
                        value.startsWith("Java_") -> ".text / JNI"
                        value.contains("http") || value.contains("/") -> ".rodata"
                        else -> ".rodata / .data"
                    }
                }
                format == "Windows PE" -> ".rdata / .text"
                else -> "section"
            }

            // Also detect Win32/POSIX/JNI symbol names embedded directly
            if (imported.size < 250 && (value.endsWith(".dll", ignoreCase = true) || value.endsWith(".so", ignoreCase = true) ||
                    value.startsWith("Java_") || value.startsWith("Create") || value.startsWith("RegOpen") || value.startsWith("WSAS"))) {
                if (value !in imported) imported.add(value)
            }

            xrefs.add(
                NativeStringXref(
                    value = value,
                    offsetHex = String.format("0x%06X", offset),
                    sectionOrRegion = region,
                    referencedBySymbols = linked
                )
            )
        }

        return NativeXrefReport(
            targetName = targetName,
            binaryFormat = format,
            importedSymbols = imported.distinct().take(250),
            exportedSymbols = exported.distinct().take(250),
            stringXrefs = xrefs,
            summaryNote = "Scanned ${binaryBytes.size} bytes ($format): ${imported.size} imports, ${exported.size} exports, ${xrefs.size} indexed strings."
        )
    }

    private fun extractAsciiStringsWithOffsets(bytes: ByteArray, minLength: Int, maxStrings: Int): List<Pair<Int, String>> {
        val out = ArrayList<Pair<Int, String>>()
        val sb = StringBuilder()
        var startOffset = -1
        for (i in bytes.indices) {
            val c = bytes[i].toInt() and 0xFF
            if (c in 32..126) {
                if (startOffset < 0) startOffset = i
                sb.append(c.toChar())
            } else {
                if (sb.length >= minLength) {
                    val str = sb.toString().trim()
                    if (str.length >= minLength && str.any { it.isLetter() }) {
                        out.add(startOffset to str.take(180))
                        if (out.size >= maxStrings) return out
                    }
                }
                sb.clear()
                startOffset = -1
            }
        }
        if (sb.length >= minLength && out.size < maxStrings) {
            val str = sb.toString().trim()
            if (str.length >= minLength && str.any { it.isLetter() }) {
                out.add(startOffset to str.take(180))
            }
        }
        return out
    }

    private fun descriptorToReadable(desc: String): String {
        val trimmed = desc.trim()
        return if (trimmed.startsWith("L") && trimmed.endsWith(";")) {
            trimmed.substring(1, trimmed.length - 1).replace('/', '.')
        } else trimmed
    }

    private fun isFrameworkClass(name: String): Boolean =
        name.startsWith("androidx.") ||
            name.startsWith("android.") ||
            name.startsWith("java.") ||
            name.startsWith("javax.") ||
            name.startsWith("kotlin.") ||
            name.startsWith("kotlinx.") ||
            name.startsWith("com.google.android.material.")
}
