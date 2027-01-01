package com.example.core.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.min

/**
 * Pure-JVM Unity IL2CPP `global-metadata.dat` + `libil2cpp.so` type restorer.
 *
 * Supports Unity IL2CPP v24 through v31+:
 * - Parses header tables (magic 0xFAB11BAF), string pool, string literals, images/assemblies,
 *   typeDefinitions, fields, methods, properties, and parameter names.
 * - Auto-detects v27–v31 88-byte TypeDefinition layout (`flags@+28`, `fieldStart@+32`,
 *   `methodStart@+36`, `methodCount@+64`, `propertyCount@+66`, `fieldCount@+68`) as well as
 *   legacy v24–v26 layouts and compact synthetic test fixtures.
 * - Maps every type to its exact assembly (`Assembly-CSharp.dll`, etc.), cross-references
 *   `libil2cpp.so` ELF symbols for RVA hints, and categorizes movement/gameplay scripts first.
 */
object Il2CppMetadataRestorer {

    const val IL2CPP_METADATA_MAGIC = -89056337 // 0xFAB11BAF LE

    data class RestoredMethod(
        val name: String,
        val flags: Int,
        val paramCount: Int,
        val token: Int,
        val rvaHex: String? = null,
        val params: List<String> = emptyList(),
        val returnTypeHint: String = "void"
    )

    data class RestoredField(
        val name: String,
        val token: Int,
        val typeIndex: Int,
        val typeName: String = "object"
    )

    data class RestoredType(
        val typeIndex: Int,
        val namespace: String,
        val name: String,
        val flags: Int,
        val fields: List<RestoredField>,
        val methods: List<RestoredMethod>,
        val properties: List<String> = emptyList(),
        val assemblyName: String = "",
        val parentHint: String = ""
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
        val stringLiterals: List<String> = emptyList(),
        val error: String? = null
    )

    private data class ImageRange(
        val name: String,
        val typeStart: Int,
        val typeCount: Int
    )

    private data class CacheKey(
        val metadataPath: String,
        val length: Int,
        val hashSample: Int,
        val hasNative: Boolean
    )

    private val reportCacheLock = Any()
    private var cachedKey: CacheKey? = null
    private var cachedReport: Il2CppRestoreReport? = null

    fun clearCache() {
        synchronized(reportCacheLock) {
            cachedKey = null
            cachedReport = null
        }
    }

    fun restoreCached(
        metadataBytes: ByteArray,
        metadataPath: String = "global-metadata.dat",
        nativeElfBytes: ByteArray? = null,
        maxTypesInDump: Int = 600,
        maxRestoredTypes: Int = 8_000
    ): Il2CppRestoreReport {
        val sampleHash = sampleBytesHash(metadataBytes)
        val key = CacheKey(metadataPath, metadataBytes.size, sampleHash, nativeElfBytes != null)
        synchronized(reportCacheLock) {
            if (cachedKey == key && cachedReport != null && (cachedReport!!.restoredTypes.size >= min(cachedReport!!.typeCount, maxRestoredTypes))) {
                return cachedReport!!
            }
        }
        val report = restore(
            metadataBytes = metadataBytes,
            metadataPath = metadataPath,
            nativeElfBytes = nativeElfBytes,
            maxTypesInDump = maxTypesInDump,
            maxRestoredTypes = maxRestoredTypes
        )
        if (report.ok) {
            synchronized(reportCacheLock) {
                cachedKey = key
                cachedReport = report
            }
        }
        return report
    }

    private fun sampleBytesHash(bytes: ByteArray): Int {
        var h = bytes.size
        val step = (bytes.size / 64).coerceAtLeast(1)
        var i = 0
        while (i < bytes.size) {
            h = 31 * h + bytes[i]
            i += step
        }
        return h
    }

    fun restore(
        metadataBytes: ByteArray,
        metadataPath: String = "global-metadata.dat",
        nativeElfBytes: ByteArray? = null,
        maxTypesInDump: Int = 500,
        maxRestoredTypes: Int = 8_000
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
                dumpCsText = "// Invalid IL2CPP metadata magic 0x${Integer.toHexString(sanity).uppercase(Locale.US)} (expected 0xFAB11BAF). Metadata may be encrypted or obfuscated.",
                error = "Invalid 0xFAB11BAF magic"
            )
        }

        fun tbl(pairIndex: Int): Pair<Int, Int> {
            val base = 8 + pairIndex * 8
            if (base + 8 > metadataBytes.size) return 0 to 0
            val off = buf.getInt(base).toLong() and 0xFFFFFFFFL
            val sz = buf.getInt(base + 4).toLong() and 0xFFFFFFFFL
            if (off > Int.MAX_VALUE || sz > Int.MAX_VALUE) return 0 to 0
            return off.toInt() to sz.toInt()
        }

        val (strLitOff, strLitSize) = tbl(0)        // +8:  Il2CppStringLiteral[] (len, dataIndex)
        val (strLitDataOff, strLitDataSize) = tbl(1)// +16: string literal UTF-8 blob
        val (stringOff, stringSize) = tbl(2)        // +24: UTF-8 string pool
        val (propsOff, propsSize) = tbl(4)          // +40: PropertyDefinition[]
        val (methodsOff, methodsSize) = tbl(5)      // +48: MethodDefinition[]
        val (paramsOff, paramsSize) = tbl(7)        // +64: ParameterDefinition[] (v24+: events=3, props=4, methods=5, defaultVals=6, fieldDef=7... probe below!)
        val (fieldsOff, fieldsSize) = tbl(11)       // +96: FieldDefinition[]
        val (typesOff, typesSize) = tbl(19)         // +160: TypeDefinition[]
        val (imagesOff, imagesSize) = tbl(20)       // +168: ImageDefinition[]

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
                nativeRvaBySymbol[symName] = "0x" + java.lang.Long.toHexString(addr).uppercase(Locale.US)
            }
        }

        // Extract string literals (URLs, tags, animator params, layer names, save keys)
        val stringLiterals = extractStringLiterals(
            bytes = metadataBytes,
            buf = buf,
            litOff = strLitOff,
            litSize = strLitSize,
            dataOff = strLitDataOff,
            dataSize = strLitDataSize,
            limit = 600
        )

        // Parse ImageDefinitions + type ranges so every class knows its assembly name
        val imageRanges = ArrayList<ImageRange>()
        val imageNames = ArrayList<String>()
        if (imagesOff > 0 && imagesSize > 0 && imagesOff + imagesSize <= metadataBytes.size) {
            val imageStride = detectImageStride(buf, imagesOff, imagesSize, ::isValidStringIdx, ::readMetaString)
            if (imageStride > 0) {
                val count = min(imagesSize / imageStride, 512)
                for (i in 0 until count) {
                    val base = imagesOff + i * imageStride
                    val nameIdx = buf.getInt(base)
                    val imgName = readMetaString(nameIdx)
                    if (imgName.isNotBlank()) {
                        imageNames.add(imgName)
                        val tStart = buf.getInt(base + 8)
                        val tCount = buf.getInt(base + 12)
                        if (tStart >= 0 && tCount in 1..200_000) {
                            imageRanges.add(ImageRange(imgName, tStart, tCount))
                        }
                    }
                }
            }
        }

        fun findAssemblyForType(typeIdx: Int): String {
            for (r in imageRanges) {
                if (typeIdx >= r.typeStart && typeIdx < r.typeStart + r.typeCount) return r.name
            }
            return ""
        }

        // Parse ParameterDefinitions (probe pair 8 or pair 7 depending on Unity version)
        // Standard v24-v31: pair 0=stringLiteral, 1=stringLiteralData, 2=string, 3=events,
        // 4=properties, 5=methods, 6=parameterDefaultValues, 7=fieldDefaultValues,
        // 8=fieldAndParameterDefaultValueData, 9=fieldMarshaledSizes, 10=parameters!
        val (paramTblOff, paramTblSize) = tbl(10).takeIf { it.first > 0 && it.second > 0 && it.first + it.second <= metadataBytes.size }
            ?: paramsOff to paramsSize
        val paramNames = ArrayList<String>()
        if (paramTblOff > 0 && paramTblSize >= 12 && paramTblOff + paramTblSize <= metadataBytes.size && paramTblSize % 12 == 0) {
            val count = min(paramTblSize / 12, 120_000)
            var validSample = 0
            val sampleN = min(count, 10)
            for (i in 0 until sampleN) {
                val nIdx = buf.getInt(paramTblOff + i * 12)
                if (isValidStringIdx(nIdx) && readMetaString(nIdx).isNotBlank()) validSample++
            }
            if (validSample >= min(sampleN, 3)) {
                for (i in 0 until count) {
                    val nIdx = buf.getInt(paramTblOff + i * 12)
                    paramNames.add(readMetaString(nIdx))
                }
            }
        }

        // Parse PropertyDefinitions (stride 16 or 20: nameIndex(0), get(4), set(8), attrs(12), token(16))
        val propertyNames = ArrayList<String>()
        if (propsOff > 0 && propsSize >= 16 && propsOff + propsSize <= metadataBytes.size) {
            val pStride = listOf(20, 16, 24).firstOrNull { st ->
                propsSize % st == 0 && run {
                    val checks = min(propsSize / st, 6)
                    var ok = 0
                    for (i in 0 until checks) {
                        val ni = buf.getInt(propsOff + i * st)
                        if (isValidStringIdx(ni) && readMetaString(ni).isNotBlank()) ok++
                    }
                    ok >= min(checks, 3)
                }
            } ?: 0
            if (pStride > 0) {
                val count = min(propsSize / pStride, 60_000)
                for (i in 0 until count) {
                    propertyNames.add(readMetaString(buf.getInt(propsOff + i * pStride)))
                }
            }
        }

        // Parse FieldDefinitions (12 bytes: nameIndex(i32), typeIndex(i32), token(u32))
        val parsedFields = ArrayList<RestoredField>()
        val fieldStride = if (fieldsOff > 0 && fieldsSize > 0 && fieldsOff + fieldsSize <= metadataBytes.size && fieldsSize % 12 == 0) 12 else 0
        if (fieldStride > 0) {
            val count = min(fieldsSize / fieldStride, 120_000)
            for (i in 0 until count) {
                val off = fieldsOff + i * fieldStride
                val nameIdx = buf.getInt(off)
                val typeIdx = buf.getInt(off + 4)
                val token = buf.getInt(off + 8)
                val fname = readMetaString(nameIdx)
                parsedFields.add(RestoredField(fname.ifBlank { "field_$i" }, token, typeIdx, "var"))
            }
        }

        // Parse MethodDefinitions (auto-detect stride 32/36/28/24/40 & v31 returnParameterToken layout)
        data class RawMethod(
            val name: String,
            val paramStart: Int,
            val paramCount: Int,
            val token: Int,
            val flags: Int
        )
        val rawMethods = ArrayList<RawMethod>()
        val methodStride = detectMethodStride(buf, methodsOff, methodsSize, metadataBytes.size, ::isValidStringIdx, ::readMetaString)
        if (methodStride > 0 && methodsOff > 0 && methodsOff + methodsSize <= metadataBytes.size) {
            val count = min(methodsSize / methodStride, 140_000)
            // v31 has 36B with returnParameterToken@12, parameterStart@16, token@24, flags@28, paramCount@34
            val isV31MethodLayout = methodStride == 36 && version >= 31
            val isV27MethodLayout = methodStride == 32 && version >= 27
            for (i in 0 until count) {
                val off = methodsOff + i * methodStride
                val nameIdx = buf.getInt(off)
                val mname = readMetaString(nameIdx).ifBlank { "Method_$i" }
                val paramStart = when {
                    isV31MethodLayout -> buf.getInt(off + 16)
                    methodStride >= 24 -> buf.getInt(off + 12)
                    else -> -1
                }
                val token = when {
                    isV31MethodLayout -> buf.getInt(off + 24)
                    isV27MethodLayout -> buf.getInt(off + 20)
                    methodStride >= 24 -> buf.getInt(off + methodStride - 12)
                    else -> 0
                }
                val flags = when {
                    isV31MethodLayout -> buf.getShort(off + 28).toInt() and 0xFFFF
                    isV27MethodLayout -> buf.getShort(off + 24).toInt() and 0xFFFF
                    methodStride >= 20 -> buf.getShort(off + methodStride - 8).toInt() and 0xFFFF
                    else -> 0
                }
                val paramCount = if (methodStride >= 20) {
                    (buf.getShort(off + methodStride - 2).toInt() and 0xFFFF).coerceAtMost(32)
                } else 0
                rawMethods.add(RawMethod(mname, paramStart, paramCount, token, flags))
            }
        }

        // Parse TypeDefinitions (auto-detect stride and exact field/method offset layout!)
        val restoredTypes = ArrayList<RestoredType>()
        var totalTypes = 0
        var matchedNativeCount = 0
        val typeStride = detectTypeStride(buf, typesOff, typesSize, metadataBytes.size, ::isValidStringIdx, ::readMetaString)
        val typeLayout = if (typeStride > 0) {
            detectTypeLayout(buf, typesOff, typesSize, typeStride, parsedFields.size, rawMethods.size, propertyNames.size)
        } else null

        if (typeStride > 0 && typeLayout != null && typesOff > 0 && typesOff + typesSize <= metadataBytes.size) {
            totalTypes = typesSize / typeStride
            val scanCap = min(totalTypes, maxRestoredTypes)
            for (i in 0 until scanCap) {
                val off = typesOff + i * typeStride
                val nameIdx = buf.getInt(off)
                val nsIdx = buf.getInt(off + 4)
                val name = readMetaString(nameIdx)
                if (name.isBlank() || name == "<Module>") continue
                val ns = readMetaString(nsIdx)

                val flags = buf.getInt(off + typeLayout.flagsOffset)
                val fieldStart = if (typeLayout.fieldStartOffset >= 0) {
                    buf.getInt(off + typeLayout.fieldStartOffset).takeIf { it in 0 until parsedFields.size } ?: -1
                } else -1
                val methodStart = if (typeLayout.methodStartOffset >= 0) {
                    buf.getInt(off + typeLayout.methodStartOffset).takeIf { it in 0 until rawMethods.size } ?: -1
                } else -1
                val propStart = if (typeLayout.propStartOffset >= 0) {
                    buf.getInt(off + typeLayout.propStartOffset).takeIf { it in 0 until propertyNames.size } ?: -1
                } else -1

                val methodCount = (buf.getShort(off + typeLayout.methodCountOffset).toInt() and 0xFFFF).coerceIn(0, 512)
                val propCount = if (typeLayout.propCountOffset >= 0) {
                    (buf.getShort(off + typeLayout.propCountOffset).toInt() and 0xFFFF).coerceIn(0, 256)
                } else 0
                val fieldCount = if (typeLayout.fieldCountOffset >= 0) {
                    (buf.getShort(off + typeLayout.fieldCountOffset).toInt() and 0xFFFF).coerceIn(0, 512)
                } else 0

                val typeFields = if (fieldStart >= 0 && fieldCount > 0) {
                    parsedFields.subList(fieldStart, min(parsedFields.size, fieldStart + fieldCount))
                } else emptyList()

                val typeProps = if (propStart >= 0 && propCount > 0) {
                    propertyNames.subList(propStart, min(propertyNames.size, propStart + propCount))
                        .filter { it.isNotBlank() }
                } else emptyList()

                val typeMethods = if (methodStart >= 0 && methodCount > 0) {
                    rawMethods.subList(methodStart, min(rawMethods.size, methodStart + methodCount)).map { rm ->
                        val symKey1 = "${name}_${rm.name}"
                        val symKey2 = "$name$$${rm.name}"
                        val rva = nativeRvaBySymbol[symKey1]
                            ?: nativeRvaBySymbol[symKey2]
                        if (rva != null) matchedNativeCount++

                        val pList = if (paramNames.isNotEmpty() && rm.paramStart in 0 until paramNames.size && rm.paramCount > 0) {
                            paramNames.subList(rm.paramStart, min(paramNames.size, rm.paramStart + rm.paramCount))
                                .mapIndexed { idx, pn -> pn.ifBlank { "arg$idx" } }
                        } else emptyList()

                        RestoredMethod(
                            name = rm.name,
                            flags = rm.flags,
                            paramCount = rm.paramCount,
                            token = rm.token,
                            rvaHex = rva,
                            params = pList
                        )
                    }
                } else emptyList()

                val asmName = findAssemblyForType(i)
                restoredTypes.add(
                    RestoredType(
                        typeIndex = i,
                        namespace = ns,
                        name = name,
                        flags = flags,
                        fields = typeFields,
                        methods = typeMethods,
                        properties = typeProps,
                        assemblyName = asmName
                    )
                )
            }
        }

        // Fallback string-table scan if metadata slice was smaller than typeDefinitionsOffset
        val fallbackIdents = if (restoredTypes.isEmpty() && strTableValid) {
            val end = min(metadataBytes.size, stringOff + stringSize)
            extractNullStrings(metadataBytes, stringOff, end, 250)
        } else emptyList()

        val prioritized = restoredTypes.sortedBy { t ->
            UnityScriptOrganizer.classifyType(
                namespace = t.namespace,
                name = t.name,
                assemblyName = t.assemblyName,
                methodNames = t.methods.map { it.name },
                fieldNames = t.fields.map { it.name }
            ).priority
        }
        val categoryCounts = restoredTypes.groupingBy { t ->
            UnityScriptOrganizer.classifyType(t.namespace, t.name, t.assemblyName, t.methods.map { it.name }, t.fields.map { it.name })
        }.eachCount()

        val dumpCs = buildString {
            appendLine("// ==========================================================================")
            appendLine("// ByteLab Unity IL2CPP Type Restorer (dump.cs)")
            appendLine("// Metadata Path   : $metadataPath (${metadataBytes.size} bytes inspected)")
            appendLine("// Format Version  : $version (Magic 0xFAB11BAF verified)")
            appendLine("// Assemblies/Imgs : ${imageNames.size} ${if (imageNames.isNotEmpty()) "(${imageNames.take(8).joinToString()})" else ""}")
            appendLine("// Parsed Counts   : Types=$totalTypes (indexed ${restoredTypes.size}) | Methods=${rawMethods.size} | Fields=${parsedFields.size}")
            if (nativeElfBytes != null) {
                appendLine("// Native Symbols  : Matched $matchedNativeCount RVA cross-references from libil2cpp.so")
            }
            if (typeLayout != null) {
                appendLine("// Struct Layout   : ${typeLayout.label} (stride=$typeStride)")
            }
            appendLine("// Provenance      : Reconstructed metadata types & method signatures; native machine code bodies are stripped.")
            appendLine("// ==========================================================================")
            appendLine()

            if (categoryCounts.isNotEmpty()) {
                appendLine("// Organized Script Breakdown:")
                UnityScriptOrganizer.ScriptCategory.entries.forEach { cat ->
                    val c = categoryCounts[cat] ?: 0
                    if (c > 0) appendLine("//   [${cat.folderName}] : $c classes")
                }
                appendLine()
            }

            if (imageNames.isNotEmpty()) {
                appendLine("// Loaded Images (${imageNames.size}):")
                imageNames.take(40).forEachIndexed { idx, img -> appendLine("//   [$idx] $img") }
                appendLine()
            }

            if (prioritized.isNotEmpty()) {
                for (t in prioritized.take(maxTypesInDump)) {
                    val cat = UnityScriptOrganizer.classifyType(
                        t.namespace, t.name, t.assemblyName,
                        t.methods.map { it.name }, t.fields.map { it.name }
                    )
                    val nsLabel = t.namespace.ifBlank { "<global>" }
                    val asmLabel = t.assemblyName.ifBlank { "Assembly-CSharp" }
                    appendLine("// [${cat.folderName}] Assembly: $asmLabel | Namespace: $nsLabel (TypeDefIndex: ${t.typeIndex})")
                    val isInterface = (t.flags and 0x00000020) != 0
                    val kindWord = if (isInterface) "interface" else "class"
                    val vis = if ((t.flags and 0x00000007) == 1) "public" else "internal"
                    appendLine("$vis $kindWord ${t.name}")
                    appendLine("{")
                    if (t.fields.isNotEmpty()) {
                        appendLine("    // Fields (${t.fields.size})")
                        for (f in t.fields.take(36)) {
                            appendLine("    private ${f.typeName.ifBlank { "object" }} ${f.name}; // TypeIdx: ${f.typeIndex}, Token: 0x${Integer.toHexString(f.token).uppercase(Locale.US)}")
                        }
                    }
                    if (t.properties.isNotEmpty()) {
                        appendLine("    // Properties (${t.properties.size})")
                        for (p in t.properties.take(24)) {
                            appendLine("    public object $p { get; set; }")
                        }
                    }
                    if (t.methods.isNotEmpty()) {
                        appendLine("    // Methods (${t.methods.size})")
                        for (m in t.methods.take(48)) {
                            val rvaNote = m.rvaHex?.let { " | RVA: $it" } ?: ""
                            appendLine("    // Token: 0x${Integer.toHexString(m.token).uppercase(Locale.US)}$rvaNote")
                            val params = if (m.params.isNotEmpty()) {
                                m.params.mapIndexed { pIdx, pn -> "object ${pn.ifBlank { "arg$pIdx" }}" }.joinToString(", ")
                            } else {
                                (0 until m.paramCount).joinToString(", ") { p -> "object arg$p" }
                            }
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

            if (stringLiterals.isNotEmpty()) {
                val interesting = stringLiterals.filter { s ->
                    s.startsWith("http://") || s.startsWith("https://") ||
                        s.contains("player", true) || s.contains("speed", true) ||
                        s.contains("room", true) || s.contains("level", true) ||
                        s.contains("tag", true) || s.contains("api", true) ||
                        s.contains("lobby", true) || s.contains("key", true)
                }.distinct().take(80)
                if (interesting.isNotEmpty()) {
                    appendLine("// ==========================================================================")
                    appendLine("// INTERESTING STRING LITERALS (${interesting.size})")
                    appendLine("// ==========================================================================")
                    interesting.forEach { appendLine("//   \"${it.replace("\n", "\\n").take(140)}\"") }
                }
            }
        }

        return Il2CppRestoreReport(
            ok = true,
            version = version,
            imageNames = imageNames,
            typeCount = totalTypes,
            methodCount = rawMethods.size,
            fieldCount = parsedFields.size,
            restoredTypes = restoredTypes,
            matchedNativeSymbols = matchedNativeCount,
            dumpCsText = dumpCs,
            stringLiterals = stringLiterals
        )
    }

    private data class TypeStructLayout(
        val label: String,
        val flagsOffset: Int,
        val fieldStartOffset: Int,
        val methodStartOffset: Int,
        val propStartOffset: Int,
        val methodCountOffset: Int,
        val propCountOffset: Int,
        val fieldCountOffset: Int
    )

    private fun detectTypeLayout(
        buf: ByteBuffer,
        typesOff: Int,
        typesSize: Int,
        stride: Int,
        totalFields: Int,
        totalMethods: Int,
        totalProps: Int
    ): TypeStructLayout {
        val candidates = listOf(
            // Real Unity v27–v31+ (88B): flags@28, fieldStart@32, methodStart@36, eventStart@40, propStart@44, counts@64/66/68, token@84
            TypeStructLayout("IL2CPP v27–v31", flagsOffset = 28, fieldStartOffset = 32, methodStartOffset = 36, propStartOffset = 44, methodCountOffset = 64, propCountOffset = 66, fieldCountOffset = 68),
            // Real Unity v24.2–v26 (92/100B): flags@40, fieldStart@44, methodStart@48, propStart@56, counts@76/78/80
            TypeStructLayout("IL2CPP v24–v26", flagsOffset = 40, fieldStartOffset = 44, methodStartOffset = 48, propStartOffset = 56, methodCountOffset = 76, propCountOffset = 78, fieldCountOffset = 80),
            // Legacy/synthetic compact fixture layout: methodStart@24, fieldStart@28, flags@44, methodCount@64, fieldCount@68
            TypeStructLayout("Compact/Legacy", flagsOffset = 44, fieldStartOffset = 28, methodStartOffset = 24, propStartOffset = -1, methodCountOffset = 64, propCountOffset = -1, fieldCountOffset = 68)
        )

        val typeCount = typesSize / stride
        val checks = min(typeCount, 32)
        var best = candidates.last()
        var bestScore = -1

        for (cand in candidates) {
            if (cand.methodCountOffset + 2 > stride || cand.flagsOffset + 4 > stride) continue
            if (cand.fieldCountOffset >= 0 && cand.fieldCountOffset + 2 > stride) continue
            var score = 0
            for (i in 0 until checks) {
                val off = typesOff + i * stride
                val mCount = buf.getShort(off + cand.methodCountOffset).toInt() and 0xFFFF
                val fCount = if (cand.fieldCountOffset >= 0) buf.getShort(off + cand.fieldCountOffset).toInt() and 0xFFFF else 0
                val mStart = buf.getInt(off + cand.methodStartOffset)
                val fStart = buf.getInt(off + cand.fieldStartOffset)
                val flags = buf.getInt(off + cand.flagsOffset)
                if (mCount in 0..512 && fCount in 0..512) score++
                if (totalMethods > 0 && mCount > 0 && mStart in 0 until totalMethods && mStart + mCount <= totalMethods) score += 3
                if (totalFields > 0 && fCount > 0 && fStart in 0 until totalFields && fStart + fCount <= totalFields) score += 3
                if (totalProps > 0 && cand.propStartOffset >= 0 && cand.propCountOffset >= 0) {
                    val pCount = buf.getShort(off + cand.propCountOffset).toInt() and 0xFFFF
                    val pStart = buf.getInt(off + cand.propStartOffset)
                    if (pCount > 0 && pStart in 0 until totalProps && pStart + pCount <= totalProps) score += 1
                }
                // Valid TypeAttributes flags only use standard CLR bits
                if ((flags and 0xFFE00000.toInt()) == 0) score++
                // In v27-v31 token sits at +84 with table id 0x02 (TypeDef)
                if (cand.label == "IL2CPP v27–v31" && stride >= 88) {
                    val tok = buf.getInt(off + 84)
                    if ((tok ushr 24) == 0x02) score += 4
                }
            }
            if (score > bestScore) {
                bestScore = score
                best = cand
            }
        }
        return best
    }

    private fun extractStringLiterals(
        bytes: ByteArray,
        buf: ByteBuffer,
        litOff: Int,
        litSize: Int,
        dataOff: Int,
        dataSize: Int,
        limit: Int
    ): List<String> {
        if (litOff <= 0 || litSize < 8 || dataOff <= 0 || dataSize <= 0) return emptyList()
        if (litOff + litSize > bytes.size || dataOff + dataSize > bytes.size) return emptyList()
        val count = min(litSize / 8, limit * 4)
        val out = LinkedHashSet<String>()
        for (i in 0 until count) {
            if (out.size >= limit) break
            val len = buf.getInt(litOff + i * 8)
            val idx = buf.getInt(litOff + i * 8 + 4)
            if (len in 3..200 && idx >= 0 && idx + len <= dataSize) {
                val s = String(bytes, dataOff + idx, len, StandardCharsets.UTF_8)
                if (s.any { it.isLetter() } && s.none { it.code < 0x09 || (it.code in 0x0E..0x1F) }) {
                    out.add(s)
                }
            }
        }
        return out.toList()
    }

    private fun detectImageStride(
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
                val s = readStr(idx)
                if (isValidIdx(idx) && (s.contains('.') || s.contains("Assembly") || s.length >= 3)) good++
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
        for (stride in listOf(32, 36, 28, 24, 40)) {
            if (size < stride || size % stride != 0) continue
            val checks = min(size / stride, 10)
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
            val checks = min(size / stride, 10)
            var validPairs = 0
            for (i in 0 until checks) {
                val nameIdx = buf.getInt(off + i * stride)
                val nsIdx = buf.getInt(off + i * stride + 4)
                if (isValidIdx(nameIdx) && isValidStringOrEmpty(nsIdx, isValidIdx) && readStr(nameIdx).isNotBlank()) {
                    validPairs++
                }
            }
            if (validPairs >= min(checks, 4)) return stride
        }
        return 0
    }

    private fun isValidStringOrEmpty(idx: Int, isValidIdx: (Int) -> Boolean): Boolean =
        idx == 0 || isValidIdx(idx)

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
