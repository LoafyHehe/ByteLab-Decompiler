package com.example.core.engine

import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.example.core.nativecore.NativeBridge
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.RandomAccessFile
import java.lang.ref.SoftReference
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Low-memory DEX binary header reader & incremental single-pass class/member/string indexer.
 * Avoids duplicating DEX byte arrays and holds at most a SoftReference for interactive tab switching.
 */
class DexBinaryParser {

    @Volatile
    private var lastLoadedDex: SoftReference<Pair<String, DexBackedDexFile>>? = null

    fun releaseCachedDex() {
        lastLoadedDex = null
    }

    /**
     * Reads only the 112-byte DEX header directly from disk without allocating bytecode arrays.
     */
    fun readHeader(dexFile: File): DexHeaderInfo? {
        if (!dexFile.exists() || dexFile.length() < 112L) return null
        // Validate via Rust native DEX header parser when packaged
        if (NativeBridge.isAvailable) {
            val nativeJson = NativeBridge.inspectDexHeaderJson(dexFile.absolutePath)
            if (nativeJson != null) {
                val parsed = runCatching {
                    val obj = Json.parseToJsonElement(nativeJson).jsonObject
                    val valid = obj["valid"]?.jsonPrimitive?.booleanOrNull == true
                    if (!valid) return null // Reject malformed DEX before dexlib2 runs
                    DexHeaderInfo(
                        version = obj["version"]?.jsonPrimitive?.content ?: "unknown",
                        fileSize = obj["file_size"]?.jsonPrimitive?.intOrNull ?: return@runCatching null,
                        headerSize = 112,
                        isLittleEndian = true,
                        stringCount = obj["string_ids_size"]?.jsonPrimitive?.intOrNull ?: 0,
                        typeCount = obj["type_ids_size"]?.jsonPrimitive?.intOrNull ?: 0,
                        protoCount = obj["proto_ids_size"]?.jsonPrimitive?.intOrNull ?: 0,
                        fieldCount = obj["field_ids_size"]?.jsonPrimitive?.intOrNull ?: 0,
                        methodCount = obj["method_ids_size"]?.jsonPrimitive?.intOrNull ?: 0,
                        classCount = obj["class_defs_size"]?.jsonPrimitive?.intOrNull ?: 0
                    )
                }.getOrNull()
                if (parsed != null) return parsed
            }
        }
        return runCatching {
            val header = ByteArray(112)
            RandomAccessFile(dexFile, "r").use { raf ->
                raf.readFully(header)
            }
            val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val magic = String(header, 0, 8, Charsets.US_ASCII)
            if (!magic.startsWith("dex\n")) return null
            val version = magic.substring(4, 7)
            buf.position(32)
            val fileSize = buf.int
            val headerSize = buf.int
            val endianTag = buf.int
            if (fileSize < 112 || fileSize.toLong() > dexFile.length()) return null
            buf.position(56)
            val stringIdsSize = buf.int
            buf.int // stringIdsOff
            val typeIdsSize = buf.int
            buf.int // typeIdsOff
            val protoIdsSize = buf.int
            buf.int // protoIdsOff
            val fieldIdsSize = buf.int
            buf.int // fieldIdsOff
            val methodIdsSize = buf.int
            buf.int // methodIdsOff
            val classDefsSize = buf.int

            DexHeaderInfo(
                version = version,
                fileSize = fileSize,
                headerSize = headerSize,
                isLittleEndian = endianTag == 0x12345678,
                stringCount = stringIdsSize,
                typeCount = typeIdsSize,
                protoCount = protoIdsSize,
                fieldCount = fieldIdsSize,
                methodCount = methodIdsSize,
                classCount = classDefsSize
            )
        }.getOrNull()
    }

    /**
     * Single-pass DEX indexer: scans classes, collects framework marker strings, AND extracts
     * app-code method/field/URL-string hints without reading the DEX file a second time.
     */
    fun indexDexFile(
        dexFile: File,
        dexEntryName: String,
        maxClasses: Int = MAX_CLASSES_PER_DEX,
        batchSize: Int = 250,
        maxMemberHints: Int = 600,
        onClassBatch: (List<DexClassSummary>) -> Unit,
        onStringSample: (List<String>) -> Unit = {},
        onMemberHints: (List<MemberSymbolHint>) -> Unit = {}
    ): DexIndexSummary {
        val header = readHeader(dexFile)
            ?: return DexIndexSummary(
                dexEntryName = dexEntryName,
                version = "unknown",
                fileSizeBytes = dexFile.length().toInt().coerceAtLeast(0),
                stringCount = 0,
                typeCount = 0,
                protoCount = 0,
                fieldCount = 0,
                methodCount = 0,
                classCount = 0,
                kotlinAnnotatedCount = 0,
                composeClassCount = 0
            )

        var kotlinCount = 0
        var composeCount = 0
        val batch = ArrayList<DexClassSummary>(batchSize)
        val signalStrings = LinkedHashSet<String>()
        val memberHints = ArrayList<MemberSymbolHint>(minOf(maxMemberHints, 256))
        val seenStrings = HashSet<String>()

        runCatching {
            val dexBacked = DexFileFactory.loadDexFile(dexFile, Opcodes.getDefault())

            var scanned = 0
            for (classDef in dexBacked.classes) {
                if (scanned >= maxClasses) break
                val summary = summarizeClass(classDef, dexEntryName)
                if (summary.hasKotlinMetadata) kotlinCount++
                if (summary.isComposeGenerated) composeCount++
                batch.add(summary)
                if (batch.size >= batchSize) {
                    onClassBatch(batch.toList())
                    batch.clear()
                }
                if (signalStrings.size < 160 && isSignalDescriptor(summary.descriptor)) {
                    signalStrings.add(summary.descriptor)
                }

                // Collect searchable methods, fields, and meaningful string literals from app classes in the same pass
                if (!summary.isFrameworkCode && memberHints.size < maxMemberHints) {
                    var mAdded = 0
                    for (m in classDef.methods) {
                        if (memberHints.size >= maxMemberHints) break
                        if (mAdded < 6 && m.name != "<init>" && m.name != "<clinit>" && !m.name.startsWith("access$")) {
                            memberHints.add(
                                MemberSymbolHint(
                                    name = m.name,
                                    ownerBinaryName = summary.binaryName,
                                    ownerSimpleName = summary.simpleName,
                                    dexEntryName = dexEntryName,
                                    kind = "METHOD"
                                )
                            )
                            mAdded++
                        }
                        val impl = m.implementation
                        if (impl != null && memberHints.size < maxMemberHints) {
                            var sAdded = 0
                            for (instr in impl.instructions) {
                                if (sAdded >= 3 || memberHints.size >= maxMemberHints) break
                                if (instr.opcode == Opcode.CONST_STRING || instr.opcode == Opcode.CONST_STRING_JUMBO) {
                                    val literal = ((instr as? ReferenceInstruction)?.reference as? StringReference)?.string
                                    if (!literal.isNullOrBlank() && isInterestingSearchString(literal) && seenStrings.add(literal)) {
                                        memberHints.add(
                                            MemberSymbolHint(
                                                name = literal.take(100),
                                                ownerBinaryName = summary.binaryName,
                                                ownerSimpleName = summary.simpleName,
                                                dexEntryName = dexEntryName,
                                                kind = "STRING"
                                            )
                                        )
                                        sAdded++
                                    }
                                }
                            }
                        }
                    }
                    var fAdded = 0
                    for (f in classDef.fields) {
                        if (fAdded >= 3 || memberHints.size >= maxMemberHints) break
                        if (f.name.startsWith("$")) continue
                        memberHints.add(
                            MemberSymbolHint(
                                name = f.name,
                                ownerBinaryName = summary.binaryName,
                                ownerSimpleName = summary.simpleName,
                                dexEntryName = dexEntryName,
                                kind = "FIELD"
                            )
                        )
                        fAdded++
                    }
                }
                scanned++
            }
            // Collect framework/language marker strings without holding all strings in RAM
            val stringSection = dexBacked.stringSection
            val step = (stringSection.size / 600).coerceAtLeast(1)
            var idx = 0
            while (idx < stringSection.size && signalStrings.size < 220) {
                val s = stringSection[idx]
                if (isFrameworkMarkerString(s)) {
                    signalStrings.add(s.take(120))
                }
                idx += step
            }
        }

        if (batch.isNotEmpty()) {
            onClassBatch(batch.toList())
            batch.clear()
        }
        if (signalStrings.isNotEmpty()) {
            onStringSample(signalStrings.toList())
        }
        if (memberHints.isNotEmpty()) {
            onMemberHints(memberHints)
        }

        return DexIndexSummary(
            dexEntryName = dexEntryName,
            version = header.version,
            fileSizeBytes = header.fileSize,
            stringCount = header.stringCount,
            typeCount = header.typeCount,
            protoCount = header.protoCount,
            fieldCount = header.fieldCount,
            methodCount = header.methodCount,
            classCount = header.classCount,
            kotlinAnnotatedCount = kotlinCount,
            composeClassCount = composeCount
        )
    }

    /**
     * Loads a single [ClassDef] lazily by descriptor from an extracted DEX file, reusing
     * a single-slot SoftReference so tab switches don't re-read large DEX files unnecessarily.
     */
    fun findSingleClass(dexFile: File, targetDescriptor: String): ClassDef? {
        if (!dexFile.exists() || dexFile.length() > MAX_DEX_FILE_BYTES) return null
        return runCatching {
            val path = dexFile.absolutePath
            val cached = lastLoadedDex?.get()
            val dexBacked = if (cached != null && cached.first == path) {
                cached.second
            } else {
                val loaded = DexFileFactory.loadDexFile(dexFile, Opcodes.getDefault())
                lastLoadedDex = SoftReference(path to loaded)
                loaded
            }
            dexBacked.classes.firstOrNull { it.type == targetDescriptor }
        }.getOrNull()
    }

    /**
     * Scans a DEX shard in a single O(N) pass and invokes [onMatch] for every class whose
     * descriptor is present in [targetDescriptors]. Eliminates O(N^2) repeated linear scans
     * and avoids repeatedly reloading multi-DEX files during bulk source streaming.
     */
    fun forEachMatchingClass(
        dexFile: File,
        targetDescriptors: Set<String>,
        onMatch: (ClassDef) -> Unit
    ): Int {
        if (targetDescriptors.isEmpty() || !dexFile.exists() || dexFile.length() > MAX_DEX_FILE_BYTES) return 0
        var matched = 0
        runCatching {
            val dexBacked = DexFileFactory.loadDexFile(dexFile, Opcodes.getDefault())
            for (classDef in dexBacked.classes) {
                if (classDef.type in targetDescriptors) {
                    onMatch(classDef)
                    matched++
                    if (matched >= targetDescriptors.size) break
                }
            }
        }
        return matched
    }

    /**
     * Extracts bounded method and field symbol hints from non-framework classes for FTS4 indexing.
     */
    fun extractMemberSymbols(
        dexFile: File,
        dexEntryName: String,
        maxTotal: Int = 500,
        maxPerClass: Int = 6
    ): List<MemberSymbolHint> {
        if (!dexFile.exists() || dexFile.length() > MAX_DEX_FILE_BYTES) return emptyList()
        val out = ArrayList<MemberSymbolHint>(minOf(maxTotal, 256))
        runCatching {
            val dexBacked = DexFileFactory.loadDexFile(dexFile, Opcodes.getDefault())
            for (classDef in dexBacked.classes) {
                if (out.size >= maxTotal) break
                val binaryName = descriptorToBinaryName(classDef.type)
                val pkg = binaryName.substringBeforeLast('.', "(default)")
                if (isFrameworkPackage(pkg)) continue
                val simpleClass = binaryName.substringAfterLast('.')
                var added = 0
                for (m in classDef.methods) {
                    if (added >= maxPerClass || out.size >= maxTotal) break
                    if (m.name == "<init>" || m.name == "<clinit>" || m.name.startsWith("access$")) continue
                    out.add(
                        MemberSymbolHint(
                            name = m.name,
                            ownerBinaryName = binaryName,
                            ownerSimpleName = simpleClass,
                            dexEntryName = dexEntryName,
                            kind = "METHOD"
                        )
                    )
                    added++
                }
                var fAdded = 0
                for (f in classDef.fields) {
                    if (fAdded >= maxPerClass / 2 || out.size >= maxTotal) break
                    if (f.name.startsWith("$")) continue
                    out.add(
                        MemberSymbolHint(
                            name = f.name,
                            ownerBinaryName = binaryName,
                            ownerSimpleName = simpleClass,
                            dexEntryName = dexEntryName,
                            kind = "FIELD"
                        )
                    )
                    fAdded++
                }
            }
        }
        return out
    }

    private fun isInterestingSearchString(s: String): Boolean {
        if (s.length !in 5..140) return false
        return s.startsWith("http://") ||
            s.startsWith("https://") ||
            s.startsWith("content://") ||
            s.contains("/api/") ||
            s.contains("SELECT ", ignoreCase = true) ||
            s.contains("INSERT ", ignoreCase = true) ||
            s.contains("Bearer ") ||
            s.contains("SharedPreferences", ignoreCase = true) ||
            (s.contains(".") && !s.contains(' ') && s.count { it == '.' } >= 2)
    }

    data class MemberSymbolHint(
        val name: String,
        val ownerBinaryName: String,
        val ownerSimpleName: String,
        val dexEntryName: String,
        val kind: String // METHOD, FIELD, or STRING
    )

    private fun summarizeClass(classDef: ClassDef, dexEntryName: String): DexClassSummary {
        val descriptor = classDef.type
        val binaryName = descriptorToBinaryName(descriptor)
        val lastDot = binaryName.lastIndexOf('.')
        val pkg = if (lastDot > 0) binaryName.substring(0, lastDot) else "(default)"
        val simple = if (lastDot > 0) binaryName.substring(lastDot + 1) else binaryName

        var hasKotlinMeta = false
        var hasComposeMarker = false
        for (ann in classDef.annotations) {
            if (ann.type == "Lkotlin/Metadata;") hasKotlinMeta = true
            if (ann.type.contains("StabilityInferred") ||
                ann.type.contains("Composable") ||
                ann.type.contains("FunctionKeyMeta")
            ) {
                hasComposeMarker = true
            }
        }
        if (!hasComposeMarker) {
            hasComposeMarker = simple.contains("ComposableSingletons") ||
                classDef.methods.any { m ->
                    m.annotations.any { it.type == "Landroidx/compose/runtime/Composable;" }
                }
        }

        val isFramework = isFrameworkPackage(pkg)

        return DexClassSummary(
            descriptor = descriptor,
            binaryName = binaryName,
            packageName = pkg,
            simpleName = simple,
            dexEntryName = dexEntryName,
            accessFlags = classDef.accessFlags,
            superDescriptor = classDef.superclass,
            interfaceCount = classDef.interfaces.size,
            fieldCount = classDef.fields.count(),
            methodCount = classDef.methods.count(),
            hasKotlinMetadata = hasKotlinMeta,
            isComposeGenerated = hasComposeMarker,
            isFrameworkCode = isFramework
        )
    }

    private fun isSignalDescriptor(desc: String): Boolean {
        return desc.startsWith("Landroidx/compose/") ||
            desc.startsWith("Lkotlin/") ||
            desc.startsWith("Lio/flutter/") ||
            desc.startsWith("Lcom/facebook/react/") ||
            desc.startsWith("Lcom/unity3d/") ||
            desc.startsWith("Lorg/godotengine/")
    }

    private fun isFrameworkMarkerString(s: String): Boolean {
        return s.contains("kotlin.Metadata") ||
            s.contains("androidx.compose") ||
            s.contains("io.flutter") ||
            s.contains("com.facebook.react") ||
            s.contains("com.unity3d") ||
            s.contains("godotengine") ||
            s.contains("Hermes") ||
            s.contains("il2cpp") ||
            s.contains("libapp.so")
    }

    data class DexHeaderInfo(
        val version: String,
        val fileSize: Int,
        val headerSize: Int,
        val isLittleEndian: Boolean,
        val stringCount: Int,
        val typeCount: Int,
        val protoCount: Int,
        val fieldCount: Int,
        val methodCount: Int,
        val classCount: Int
    )

    companion object {
        const val MAX_CLASSES_PER_DEX = 15_000
        const val MAX_DEX_FILE_BYTES = 48L * 1024L * 1024L

        fun descriptorToBinaryName(descriptor: String): String {
            return descriptor.removePrefix("L").removeSuffix(";").replace('/', '.')
        }

        fun binaryNameToDescriptor(binaryName: String): String {
            return "L${binaryName.replace('.', '/')};"
        }

        fun isFrameworkPackage(pkg: String): Boolean {
            return pkg == "androidx" || pkg.startsWith("androidx.") ||
                pkg == "android" || pkg.startsWith("android.") ||
                pkg == "kotlin" || pkg.startsWith("kotlin.") ||
                pkg == "kotlinx" || pkg.startsWith("kotlinx.") ||
                pkg.startsWith("java.") ||
                pkg.startsWith("javax.") ||
                pkg.startsWith("com.google.") ||
                pkg.startsWith("org.intellij.") ||
                pkg.startsWith("org.jetbrains.") ||
                pkg.startsWith("org.slf4j.") ||
                pkg.startsWith("io.flutter.") ||
                pkg.startsWith("com.facebook.react.") ||
                pkg.startsWith("com.unity3d.") ||
                pkg == "org.godotengine" || pkg.startsWith("org.godotengine.") ||
                pkg == "com.godot" || pkg.startsWith("com.godot.") ||
                pkg.startsWith("jadx.") ||
                pkg.startsWith("com.android.tools.smali.")
        }
    }
}
