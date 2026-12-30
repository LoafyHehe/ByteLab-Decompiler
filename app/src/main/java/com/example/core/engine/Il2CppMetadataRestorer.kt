package com.example.core.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import kotlin.math.min

/**
 * Pure-JVM Unity IL2CPP `global-metadata.dat` + `libil2cpp.so` type restorer (#7).
 * Parses Unity metadata headers (magic 0xFAB11BAF), string pool, images, typeDefinitions,
 * methods, fields, and properties, cross-referencing native ELF symbols for RVA hints.
 */
object Il2CppMetadataRestorer {

    const val IL2CPP_METADATA_MAGIC = -89056337 // 0xFAB11BAF LE

    data class RestoredMethod(
        val name: String,
        val flags: Int,
        val paramCount: Int,
        val token: Int,
        val rvaHex: String? = null
    )

    data class RestoredField(
        val name: String,
        val token: Int,
        val typeIndex: Int
    )

    data class RestoredType(
        val typeIndex: Int,
        val namespace: String,
        val name: String,
        val flags: Int,
        val fields: List<RestoredField>,
        val methods: List<RestoredMethod>
    )

    data class Il2CppRestoreReport(
        val ok: Boolean,
        val version: Int,
        val imageNames: List<String>,
        val typeCount: Int,
        val methodCount: Int,
        val fieldCount: Int,
        val restoredTypes: List<RestoredType>,
        val matchedNativeSymbols: Int,
        val dumpCsText: String,
        val error: String? = null
    )

    fun restore(
        metadataBytes: ByteArray,
        metadataPath: String = "global-metadata.dat",
        nativeElfBytes: ByteArray? = null,
        maxTypesInDump: Int = 250
    ): Il2CppRestoreReport {
        if (metadataBytes.size < 256) {
            return Il2CppRestoreReport(
                ok = false,
                version = 0,
                imageNames = emptyList(),
                typeCount = 0,
                methodCount = 0,
                fieldCount = 0,
                restoredTypes = emptyList(),
                matchedNativeSymbols = 0,
                dumpCsText = "// Malformed or truncated global-metadata.dat ($metadataPath: ${metadataBytes.size} bytes)",
                error = "Truncated global-metadata.dat"
            )
        }

        val buf = ByteBuffer.wrap(metadataBytes).order(ByteOrder.LITTLE_ENDIAN)
        val sanity = buf.getInt(0)
        val version = buf.getInt(4)
        if (sanity != IL2CPP_METADATA_MAGIC) {
            return Il2CppRestoreReport(
                ok = false,
                version = version,
                imageNames = emptyList(),
                typeCount = 0,
                methodCount = 0,
                fieldCount = 0,
                restoredTypes = emptyList(),
                matchedNativeSymbols = 0,
                dumpCsText = "// Invalid IL2CPP metadata magic 0x${Integer.toHexString(sanity).uppercase()} (expected 0xFAB11BAF). Metadata may be encrypted.",
                error = "Invalid 0xFAB11BAF magic"
            )
        }

        // Standard Il2CppGlobalMetadataHeader offset/size table layout (each pair is 8 bytes starting at offset 8)
        fun tbl(pairIndex: Int): Pair<Int, Int> {
            val base = 8 + pairIndex * 8
            if (base + 8 > metadataBytes.size) return 0 to 0
            val off = buf.getInt(base).toLong() and 0xFFFFFFFFL
            val sz = buf.getInt(base + 4).toLong() and 0xFFFFFFFFL
            if (off > Int.MAX_VALUE || sz > Int.MAX_VALUE) return 0 to 0
            return off.toInt() to sz.toInt()
        }

        val (stringOff, stringSize) = tbl(2)      // +24: UTF-8 string pool
        val (methodsOff, methodsSize) = tbl(5)    // +48: MethodDefinition[]
        val (fieldsOff, fieldsSize) = tbl(11)     // +96: FieldDefinition[]
        val (typesOff, typesSize) = tbl(19)       // +160: TypeDefinition[]
        val (imagesOff, imagesSize) = tbl(20)     // +168: ImageDefinition[]

        val strTableValid = stringOff > 0 && stringSize > 0 &&
            stringOff + stringSize <= metadataBytes.size

        fun readMetaString(idx: Int): String {
            if (!strTableValid || idx < 0 || idx >= stringSize) return ""
            val absStart = stringOff + idx
            var end = absStart
            val maxEnd = min(metadataBytes.size, stringOff + stringSize)
            while (end < maxEnd && metadataBytes[end] != 0.toByte() && end - absStart < 192) {
                end++
            }
            if (end <= absStart) return ""
            return String(metadataBytes, absStart, end - absStart, StandardCharsets.UTF_8)
        }

        fun isValidStringIdx(idx: Int): Boolean {
            if (!strTableValid || idx < 0 || idx >= stringSize) return false
            if (idx == 0) return true
            return metadataBytes[stringOff + idx - 1] == 0.toByte()
        }

        // Cross-reference libil2cpp.so ELF symbol names -> RVA hex when available
        val nativeRvaBySymbol = HashMap<String, String>()
        if (nativeElfBytes != null && nativeElfBytes.size >= 64) {
            val elfSyms = ElfDisassembler.extractElfSymbols(nativeElfBytes)
            for ((addr, symName) in elfSyms) {
                nativeRvaBySymbol[symName] = "0x" + java.lang.Long.toHexString(addr).uppercase()
            }
        }

        // Parse ImageDefinitions (auto-detect stride across Unity v24..v31)
        val imageNames = mutableListOf<String>()
        if (imagesOff > 0 && imagesSize > 0 && imagesOff + imagesSize <= metadataBytes.size) {
            val imageStride = detectImageStride(metadataBytes, buf, imagesOff, imagesSize, ::isValidStringIdx, ::readMetaString)
            if (imageStride > 0) {
                val count = min(imagesSize / imageStride, 512)
                for (i in 0 until count) {
                    val nameIdx = buf.getInt(imagesOff + i * imageStride)
                    val imgName = readMetaString(nameIdx)
                    if (imgName.isNotBlank()) imageNames.add(imgName)
                }
            }
        }

        // Parse FieldDefinitions (standard 12 bytes: nameIndex(i32), typeIndex(i32), token(u32))
        val parsedFields = ArrayList<RestoredField>()
        val fieldStride = if (fieldsOff > 0 && fieldsSize > 0 && fieldsOff + fieldsSize <= metadataBytes.size) 12 else 0
        if (fieldStride > 0) {
            val count = min(fieldsSize / fieldStride, 50_000)
            for (i in 0 until count) {
                val off = fieldsOff + i * fieldStride
                val nameIdx = buf.getInt(off)
                val typeIdx = buf.getInt(off + 4)
                val token = buf.getInt(off + 8)
                val fname = readMetaString(nameIdx)
                parsedFields.add(RestoredField(fname.ifBlank { "field_$i" }, token, typeIdx))
            }
        }

        // Parse MethodDefinitions (detect stride: 32, 28, 36, or 24 bytes across Unity versions)
        val parsedMethods = ArrayList<RestoredMethod>()
        val methodStride = detectMethodStride(buf, methodsOff, methodsSize, metadataBytes.size, ::isValidStringIdx, ::readMetaString)
        if (methodStride > 0 && methodsOff > 0 && methodsOff + methodsSize <= metadataBytes.size) {
            val count = min(methodsSize / methodStride, 80_000)
            for (i in 0 until count) {
                val off = methodsOff + i * methodStride
                val nameIdx = buf.getInt(off)
                val mname = readMetaString(nameIdx).ifBlank { "Method_$i" }
                val token = if (methodStride >= 24) buf.getInt(off + methodStride - 12) else 0
                val flags = if (methodStride >= 20) buf.getShort(off + methodStride - 8).toInt() and 0xFFFF else 0
                val paramCount = if (methodStride >= 20) buf.getShort(off + methodStride - 2).toInt() and 0xFFFF else 0
                parsedMethods.add(
                    RestoredMethod(
                        name = mname,
                        flags = flags,
                        paramCount = paramCount.coerceAtMost(32),
                        token = token
                    )
                )
            }
        }

        // Parse TypeDefinitions (detect stride: 88, 92, 96, 100, 104 bytes across Unity v24..v31)
        val restoredTypes = ArrayList<RestoredType>()
        var totalTypes = 0
        var matchedNativeCount = 0
        val typeStride = detectTypeStride(buf, typesOff, typesSize, metadataBytes.size, ::isValidStringIdx, ::readMetaString)
        if (typeStride > 0 && typesOff > 0 && typesOff + typesSize <= metadataBytes.size) {
            totalTypes = typesSize / typeStride
            val dumpCap = min(totalTypes, maxTypesInDump)
            for (i in 0 until dumpCap) {
                val off = typesOff + i * typeStride
                val nameIdx = buf.getInt(off)
                val nsIdx = buf.getInt(off + 4)
                val name = readMetaString(nameIdx)
                if (name.isBlank()) continue
                val ns = readMetaString(nsIdx)

                // Find fieldStart/methodStart/count heuristically inside TypeDefinition struct
                val (fieldStart, fieldCount, methodStart, methodCount, flags) =
                    extractTypeRanges(buf, off, typeStride, parsedFields.size, parsedMethods.size)

                val typeFields = if (fieldStart in 0 until parsedFields.size && fieldCount in 1..256) {
                    parsedFields.subList(fieldStart, min(parsedFields.size, fieldStart + fieldCount))
                } else emptyList()

                val typeMethods = if (methodStart in 0 until parsedMethods.size && methodCount in 1..256) {
                    parsedMethods.subList(methodStart, min(parsedMethods.size, methodStart + methodCount)).map { m ->
                        val symKey1 = "${name}_${m.name}"
                        val symKey2 = "$name$$${m.name}"
                        val rva = nativeRvaBySymbol[symKey1]
                            ?: nativeRvaBySymbol[symKey2]
                            ?: nativeRvaBySymbol.entries.firstOrNull { (k, _) ->
                                k.contains(name) && k.contains(m.name)
                            }?.value
                        if (rva != null) matchedNativeCount++
                        m.copy(rvaHex = rva)
                    }
                } else emptyList()

                restoredTypes.add(
                    RestoredType(
                        typeIndex = i,
                        namespace = ns,
                        name = name,
                        flags = flags,
                        fields = typeFields,
                        methods = typeMethods
                    )
                )
            }
        }

        // Fallback string-table scan if metadata slice was smaller than typeDefinitionsOffset
        val fallbackIdents = if (restoredTypes.isEmpty() && strTableValid) {
            val end = min(metadataBytes.size, stringOff + stringSize)
            extractNullStrings(metadataBytes, stringOff, end, 120)
        } else emptyList()

        val dumpCs = buildString {
            appendLine("// ByteLab Unity IL2CPP Type Restorer (dump.cs)")
            appendLine("// Metadata Path   : $metadataPath (${metadataBytes.size} bytes inspected)")
            appendLine("// Format Version  : $version (Magic 0xFAB11BAF verified)")
            appendLine("// Assemblies/Imgs : ${imageNames.size} ${if (imageNames.isNotEmpty()) "(${imageNames.take(8).joinToString()})" else ""}")
            appendLine("// Parsed Counts   : Types=$totalTypes | Methods=${parsedMethods.size} | Fields=${parsedFields.size}")
            if (nativeElfBytes != null) {
                appendLine("// Native Symbols  : Matched $matchedNativeCount RVA cross-references from libil2cpp.so")
            }
            appendLine("// Provenance      : Reconstructed metadata types & method signatures; native machine code bodies are stripped.")
            appendLine()

            if (imageNames.isNotEmpty()) {
                appendLine("// Loaded Images:")
                imageNames.take(32).forEachIndexed { idx, img -> appendLine("//   [$idx] $img") }
                appendLine()
            }

            if (restoredTypes.isNotEmpty()) {
                // Prioritize user/game types first (Assembly-CSharp / non-System) while keeping standard types visible
                val prioritized = restoredTypes.sortedBy { t ->
                    val ns = t.namespace
                    if (ns.startsWith("System") || ns.startsWith("UnityEngine") || ns.startsWith("Mono")) 1 else 0
                }
                for (t in prioritized.take(maxTypesInDump)) {
                    val nsLabel = t.namespace.ifBlank { "<global>" }
                    appendLine("// Namespace: $nsLabel (TypeDefIndex: ${t.typeIndex})")
                    val isInterface = (t.flags and 0x00000020) != 0
                    val kindWord = if (isInterface) "interface" else "class"
                    val vis = if ((t.flags and 0x00000007) == 1) "public" else "internal"
                    appendLine("$vis $kindWord ${t.name}")
                    appendLine("{")
                    if (t.fields.isNotEmpty()) {
                        appendLine("    // Fields (${t.fields.size})")
                        for (f in t.fields.take(32)) {
                            appendLine("    private object ${f.name}; // TypeIdx: ${f.typeIndex}, Token: 0x${Integer.toHexString(f.token).uppercase()}")
                        }
                    }
                    if (t.methods.isNotEmpty()) {
                        appendLine("    // Methods (${t.methods.size})")
                        for (m in t.methods.take(40)) {
                            val rvaNote = m.rvaHex?.let { " | RVA: $it" } ?: ""
                            appendLine("    // Token: 0x${Integer.toHexString(m.token).uppercase()}$rvaNote")
                            val params = (0 until m.paramCount).joinToString(", ") { p -> "object arg$p" }
                            appendLine("    public void ${m.name}($params) { }")
                        }
                    }
                    appendLine("}")
                    appendLine()
                }
            } else {
                appendLine("// TypeDefinitions table lies beyond the bounded metadata read slice (${metadataBytes.size} B).")
                appendLine("// Inspecting String Pool Symbols (${fallbackIdents.size} sampled):")
                fallbackIdents.forEach { appendLine("//   $it") }
            }
        }

        return Il2CppRestoreReport(
            ok = true,
            version = version,
            imageNames = imageNames,
            typeCount = totalTypes,
            methodCount = parsedMethods.size,
            fieldCount = parsedFields.size,
            restoredTypes = restoredTypes,
            matchedNativeSymbols = matchedNativeCount,
            dumpCsText = dumpCs
        )
    }

    private fun detectImageStride(
        bytes: ByteArray,
        buf: ByteBuffer,
        off: Int,
        size: Int,
        isValidIdx: (Int) -> Boolean,
        readStr: (Int) -> String
    ): Int {
        for (stride in listOf(40, 44, 36, 32)) {
            if (size < stride || size % stride != 0) continue
            val checks = min(size / stride, 6)
            var good = 0
            for (i in 0 until checks) {
                val idx = buf.getInt(off + i * stride)
                if (isValidIdx(idx) && readStr(idx).contains('.')) good++
            }
            if (good >= min(checks, 2)) return stride
        }
        return if (size >= 40) 40 else 0
    }

    private fun detectMethodStride(
        buf: ByteBuffer,
        off: Int,
        size: Int,
        totalBytes: Int,
        isValidIdx: (Int) -> Boolean,
        readStr: (Int) -> String
    ): Int {
        if (off <= 0 || size <= 0 || off + size > totalBytes) return 0
        for (stride in listOf(32, 28, 36, 24, 40)) {
            if (size < stride || size % stride != 0) continue
            val checks = min(size / stride, 8)
            var validNames = 0
            for (i in 0 until checks) {
                val nameIdx = buf.getInt(off + i * stride)
                if (isValidIdx(nameIdx) && readStr(nameIdx).isNotBlank()) validNames++
            }
            if (validNames >= min(checks, 4)) return stride
        }
        return 0
    }

    private fun detectTypeStride(
        buf: ByteBuffer,
        off: Int,
        size: Int,
        totalBytes: Int,
        isValidIdx: (Int) -> Boolean,
        readStr: (Int) -> String
    ): Int {
        if (off <= 0 || size <= 0 || off + size > totalBytes) return 0
        for (stride in listOf(88, 92, 96, 100, 104, 84)) {
            if (size < stride || size % stride != 0) continue
            val checks = min(size / stride, 8)
            var validPairs = 0
            for (i in 0 until checks) {
                val nameIdx = buf.getInt(off + i * stride)
                val nsIdx = buf.getInt(off + i * stride + 4)
                if (isValidIdx(nameIdx) && isValidIdx(nsIdx) && readStr(nameIdx).isNotBlank()) {
                    validPairs++
                }
            }
            if (validPairs >= min(checks, 4)) return stride
        }
        return 0
    }

    private data class TypeMemberRanges(
        val fieldStart: Int,
        val fieldCount: Int,
        val methodStart: Int,
        val methodCount: Int,
        val flags: Int
    )

    private fun extractTypeRanges(
        buf: ByteBuffer,
        off: Int,
        stride: Int,
        totalFields: Int,
        totalMethods: Int
    ): TypeMemberRanges {
        // Common TypeDefinition layout (v24-v29):
        // +24/+28: methodStart(i32), fieldStart(i32), ... flags at +44/+48, ushort counts near end
        val flags = if (stride >= 52) buf.getInt(off + 44) else 0
        val methodStart = if (stride >= 40) buf.getInt(off + 24).takeIf { it in 0 until totalMethods } ?: -1 else -1
        val fieldStart = if (stride >= 40) buf.getInt(off + 28).takeIf { it in 0 until totalFields } ?: -1 else -1
        // Near +64..+72 sit u16 counts (method_count, property_count, field_count, event_count)
        var methodCount = 0
        var fieldCount = 0
        if (stride >= 80) {
            val c1 = buf.getShort(off + 64).toInt() and 0xFFFF
            val c2 = buf.getShort(off + 68).toInt() and 0xFFFF
            if (c1 in 0..512) methodCount = c1
            if (c2 in 0..512) fieldCount = c2
        }
        return TypeMemberRanges(fieldStart, fieldCount, methodStart, methodCount, flags)
    }

    private fun extractNullStrings(bytes: ByteArray, start: Int, end: Int, limit: Int): List<String> {
        val out = ArrayList<String>()
        var i = start
        while (i < end && out.size < limit) {
            if (bytes[i] == 0.toByte()) {
                i++
                continue
            }
            val s = i
            var ok = true
            while (i < end && bytes[i] != 0.toByte() && i - s < 120) {
                val c = bytes[i].toInt() and 0xFF
                if (c !in 32..126) ok = false
                i++
            }
            if (ok && i - s >= 3) {
                out.add(String(bytes, s, i - s, StandardCharsets.US_ASCII))
            }
            i++
        }
        return out
    }
}
