package com.example

import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableExceptionHandler
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.ImmutableTryBlock
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableArrayPayload
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11n
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction23x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction31t
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutablePackedSwitchPayload
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableSparseSwitchPayload
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableSwitchElement
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference
import com.example.core.engine.ArchiveEntryMeta
import com.example.core.engine.AxmlDecoder
import com.example.core.engine.BackendType
import com.example.core.engine.DeobfuscationEngine
import com.example.core.engine.FrameworkDetectionResult
import com.example.core.engine.NodeKind
import com.example.core.engine.ProjectStructureReconstructor
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ReferenceCorpusManager
import com.example.core.engine.SourceMetadataAnalyzer
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import com.example.core.engine.StreamingProjectExporter
import com.example.core.engine.backends.FastJavaDecompiler
import com.example.core.engine.backends.HermesBytecodeParser
import com.example.core.engine.backends.ReactNativeBackend
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class BundleAndObfuscationDecompilerTest {

    @Test
    fun hermesBytecodeParserDecodesSmallOverflowUtf16StringsAndLiftsPseudoJs() {
        val hbc = buildSyntheticHermesHbc()
        assertTrue(HermesBytecodeParser.isHermesBytecode(hbc))

        val parsed = HermesBytecodeParser.parse(hbc)
        assertTrue("Expected valid HBC parse", parsed.isValidHbc)
        assertTrue("Expected exact table parse", parsed.tableParsedCleanly)
        assertEquals(89, parsed.version)
        assertEquals(4L, parsed.stringCount)
        assertEquals(1L, parsed.overflowStringCount)
        assertTrue("Expected UTF-8 function name 'fetchToken'", parsed.strings.contains("fetchToken"))
        assertTrue("Expected API endpoint string", parsed.strings.contains("https://api.example.com/v1/login"))
        assertTrue("Expected UTF-16LE string", parsed.strings.contains("Héllo"))
        val longStr = parsed.strings.getOrNull(3).orEmpty()
        assertTrue("Expected overflow string length >= 260, got ${longStr.length}", longStr.length >= 260)
        assertTrue("Expected identifier list to contain 'fetchToken'", parsed.identifiers.contains("fetchToken"))
        assertEquals(1, parsed.functions.size)
        assertEquals("fetchToken", parsed.functions.first().name)

        val decompiled = HermesBytecodeParser.decompile("assets/index.android.bundle", hbc, hbc.size.toLong())
        assertTrue(decompiled.contains("function fetchToken("))
        assertTrue(decompiled.contains("https://api.example.com/v1/login"))
        assertTrue(decompiled.contains("return \"https://api.example.com/v1/login\";"))
        assertTrue(decompiled.contains("EXTRACTED ENDPOINTS, KEYS & URI STRINGS"))

        // Verify ReactNativeBackend reads standalone .hbc file end-to-end
        val tmpDir = Files.createTempDirectory("bytelab_hbc_test").toFile()
        try {
            val hbcFile = File(tmpDir, "index.android.hbc").apply { writeBytes(hbc) }
            val node = ReconstructedNode(
                projectId = "p_hbc",
                virtualPath = "App Source (JS)/index.android.hbc",
                rawArchivePath = "index.android.hbc",
                displayName = "index.android.hbc",
                parentPath = "App Source (JS)",
                kind = NodeKind.JS_BUNDLE,
                provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                recommendedBackend = BackendType.REACT_NATIVE,
                sizeBytes = hbc.size.toLong(),
                confidence = 0.86f,
                isFrameworkGenerated = false
            )
            val backend = ReactNativeBackend(StreamingArchiveReader())
            val output = runBlocking { backend.reconstruct(hbcFile, tmpDir, node, null) }
            assertEquals(SourceProvenance.DECOMPILED_REPRESENTATION, output.provenance)
            assertTrue(output.content.contains("function fetchToken("))
            assertTrue(output.content.contains("Héllo"))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun reactNativeBackendDecompilesStandaloneObfuscatedBundleBeyond256KbAndNestedSplitApk() {
        val tmpDir = Files.createTempDirectory("bytelab_bundle_test").toFile()
        try {
            val paddingLines = buildString {
                repeat(10000) { idx ->
                    append("var _0xabc$idx=\"payload_$idx\";")
                }
            }
            val bundleJs = """__d(function(g,r,i,a,m,e,d){var _0x1a2b="\x68\x74\x74\x70\x73\x3a\x2f\x2fexample.org/auth";$paddingLines var tailMarker="END_OF_LARGE_BUNDLE";});"""
            assertTrue("Test bundle should exceed 256 KB", bundleJs.length > 260_000)

            val standaloneFile = File(tmpDir, "app.bundle").apply { writeText(bundleJs, Charsets.UTF_8) }
            val backend = ReactNativeBackend(StreamingArchiveReader())
            val standaloneNode = ReconstructedNode(
                projectId = "p_js",
                virtualPath = "App Source (JS)/app.bundle",
                rawArchivePath = "app.bundle",
                displayName = "app.bundle",
                parentPath = "App Source (JS)",
                kind = NodeKind.JS_BUNDLE,
                provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                recommendedBackend = BackendType.REACT_NATIVE,
                sizeBytes = standaloneFile.length(),
                confidence = 0.86f,
                isFrameworkGenerated = false
            )
            val standaloneOut = runBlocking { backend.reconstruct(standaloneFile, tmpDir, standaloneNode, null) }
            assertTrue("Should unescape \\x68\\x74\\x74\\x70 to https://", standaloneOut.content.contains("https://example.org/auth"))
            assertTrue("Should annotate Metro module header", standaloneOut.content.contains("// === Metro Module #1 ==="))
            assertTrue("Should keep content beyond 256 KB cap", standaloneOut.content.contains("END_OF_LARGE_BUNDLE"))
            assertTrue("Should mark obfuscated JS", standaloneOut.content.contains("OBFUSCATED"))

            // Build nested split-APK archive (.apks) containing base.apk!/assets/index.android.bundle
            val baseApk = File(tmpDir, "base.apk")
            ZipOutputStream(baseApk.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("assets/index.android.bundle"))
                zos.write("""__d(function(g,r,i,a,m,e,d){console.log("\x6f\x6b\x5f\x73\x70\x6c\x69\x74");});""".toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("assets/icon.bin"))
                zos.write(byteArrayOf(1, 2, 3, 4, 5))
                zos.closeEntry()
            }
            val splitApks = File(tmpDir, "split.apks")
            ZipOutputStream(splitApks.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("base.apk"))
                zos.write(baseApk.readBytes())
                zos.closeEntry()
            }

            val nestedBundleNode = standaloneNode.copy(
                virtualPath = "App Source (JS)/index.android.bundle",
                rawArchivePath = "base.apk!/assets/index.android.bundle",
                displayName = "index.android.bundle",
                sizeBytes = 90L
            )
            val nestedOut = runBlocking { backend.reconstruct(splitApks, tmpDir, nestedBundleNode, null) }
            assertTrue("Should decode nested split-APK JS bundle", nestedOut.content.contains("ok_split"))
            assertTrue(nestedOut.content.contains("// === Metro Module #1 ==="))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun axmlDecoderHandlesAabProtobufXmlAndStructureMapsAabAndSplitPaths() {
        val protoManifest = buildSyntheticProtoXmlManifest(
            pkg = "com.example.aabapp",
            versionName = "1.2.3",
            permission = "android.permission.INTERNET"
        )
        val xml = AxmlDecoder.decode(protoManifest)
        assertTrue("Expected <?xml header:\n$xml", xml.startsWith("<?xml version=\"1.0\" encoding=\"utf-8\"?>"))
        assertTrue("Expected package attr:\n$xml", xml.contains("package=\"com.example.aabapp\""))
        assertTrue("Expected android:name permission:\n$xml", xml.contains("android:name=\"android.permission.INTERNET\""))
        val info = AxmlDecoder.extractManifestSummary(xml)
        assertEquals("com.example.aabapp", info.packageName)
        assertEquals("1.2.3", info.versionName)
        assertTrue(info.permissions.contains("android.permission.INTERNET"))

        val entries = listOf(
            ArchiveEntryMeta("base/manifest/AndroidManifest.xml", 100, 100, 0, 0, false),
            ArchiveEntryMeta("base/res/layout/main.xml", 50, 50, 0, 0, false),
            ArchiveEntryMeta("base/assets/config.json", 40, 40, 0, 0, false),
            ArchiveEntryMeta("base/assets/model.bin", 64, 64, 0, 0, false),
            ArchiveEntryMeta("base.apk!/AndroidManifest.xml", 100, 100, 0, 0, false),
            ArchiveEntryMeta("base.apk!/assets/index.android.bundle", 200, 200, 0, 0, false),
            ArchiveEntryMeta("base.apk!/lib/arm64-v8a/libnative.so", 300, 300, 0, 0, false),
            ArchiveEntryMeta("base.apk!/res/xml/net.xml", 30, 30, 0, 0, false)
        )
        val signals = SourceMetadataAnalyzer().summarizeArchive(entries)
        assertTrue(signals.hasManifest)
        assertTrue(signals.hasReactNative)
        assertTrue(signals.jsBundles.any { it.path.endsWith("index.android.bundle") })

        val nodes = ProjectStructureReconstructor(ReferenceCorpusManager()).reconstruct(
            projectId = "p_aab",
            entries = entries,
            dexClasses = emptyList(),
            signals = signals,
            framework = FrameworkDetectionResult(
                primaryFramework = "Android App Bundle (AAB)",
                detectedFrameworks = listOf("Android App Bundle (AAB)"),
                confidenceByFramework = mapOf("Android App Bundle (AAB)" to 0.96f),
                evidence = emptyList()
            )
        )
        val paths = nodes.map { it.virtualPath }.toSet()
        assertTrue("Expected base/AndroidManifest.xml in $paths", "base/AndroidManifest.xml" in paths)
        assertTrue("Expected Resources/layout/main.xml in $paths", "Resources/layout/main.xml" in paths)
        assertTrue("Expected Embedded Source/base/assets/config.json in $paths", "Embedded Source/base/assets/config.json" in paths)
        assertTrue("Expected Assets/model.bin in $paths", "Assets/model.bin" in paths)
        assertTrue("Expected base.apk/AndroidManifest.xml in $paths", "base.apk/AndroidManifest.xml" in paths)
        assertTrue("Expected App Source (JS)/index.android.bundle in $paths", "App Source (JS)/index.android.bundle" in paths)
        assertTrue("Expected Native Libraries/arm64-v8a/libnative.so in $paths", "Native Libraries/arm64-v8a/libnative.so" in paths)
    }

    @Test
    fun fastJavaDecompilerLiftsSwitchesFillArrayDataTryCatchAndLongMethods() {
        val secretBytes = "KEY!".toByteArray(Charsets.US_ASCII).map { it as Number }
        val instrs = ArrayList<com.android.tools.smali.dexlib2.iface.instruction.Instruction>()

        // new-array v0, v1, [B (size in r1)
        instrs += ImmutableInstruction11n(Opcode.CONST_4, 1, 4)
        instrs += ImmutableInstruction22c(Opcode.NEW_ARRAY, 0, 1, ImmutableTypeReference("[B"))
        // fill-array-data v0 -> payload after return (offset calculated below)
        val fillIdx = instrs.size
        instrs += ImmutableInstruction31t(Opcode.FILL_ARRAY_DATA, 0, 0)
        // packed-switch v1 -> payload after array payload
        val packedIdx = instrs.size
        instrs += ImmutableInstruction31t(Opcode.PACKED_SWITCH, 1, 0)
        // sparse-switch v1 -> payload after packed payload
        val sparseIdx = instrs.size
        instrs += ImmutableInstruction31t(Opcode.SPARSE_SWITCH, 1, 0)
        // Generate > 240 opcodes so we verify method body is NOT truncated at 220 lines
        repeat(240) {
            instrs += ImmutableInstruction23x(Opcode.ADD_INT, 2, 2, 1)
        }
        instrs += ImmutableInstruction11x(Opcode.RETURN, 2)

        val arrayPayloadIdx = instrs.size
        instrs += ImmutableArrayPayload(1, secretBytes)
        val packedPayloadIdx = instrs.size
        instrs += ImmutablePackedSwitchPayload(listOf(ImmutableSwitchElement(1, 2), ImmutableSwitchElement(2, 4)))
        val sparsePayloadIdx = instrs.size
        instrs += ImmutableSparseSwitchPayload(listOf(ImmutableSwitchElement(42, 2), ImmutableSwitchElement(99, 4)))

        // Recompute offsets
        val offsets = IntArray(instrs.size)
        var cursor = 0
        for (i in instrs.indices) {
            offsets[i] = cursor
            cursor += instrs[i].codeUnits
        }
        instrs[fillIdx] = ImmutableInstruction31t(Opcode.FILL_ARRAY_DATA, 0, offsets[arrayPayloadIdx] - offsets[fillIdx])
        instrs[packedIdx] = ImmutableInstruction31t(Opcode.PACKED_SWITCH, 1, offsets[packedPayloadIdx] - offsets[packedIdx])
        instrs[sparseIdx] = ImmutableInstruction31t(Opcode.SPARSE_SWITCH, 1, offsets[sparsePayloadIdx] - offsets[sparseIdx])

        val tryBlocks = listOf(
            ImmutableTryBlock(
                0,
                offsets[packedIdx],
                listOf(ImmutableExceptionHandler("Ljava/lang/Exception;", offsets[sparseIdx]))
            )
        )
        val method = ImmutableMethod(
            "Lcom/obf/Crypto;",
            "decodeKey",
            listOf(ImmutableMethodParameter("I", emptySet(), "mode")),
            "I",
            0x9,
            emptySet(),
            emptySet(),
            ImmutableMethodImplementation(4, instrs, tryBlocks, emptyList())
        )
        val classDef = ImmutableClassDef(
            "Lcom/obf/Crypto;",
            0x11,
            "Ljava/lang/Object;",
            emptyList(),
            "Crypto.java",
            emptySet(),
            emptyList(),
            listOf(method)
        )

        val java = FastJavaDecompiler.decompileClass(classDef, "com.obf.Crypto")
        assertTrue("Expected fill-array-data bytes & ASCII hint:\n$java", java.contains("ascii: \"KEY!\""))
        assertTrue("Expected packed-switch case 1:\n$java", java.contains("case 1:"))
        assertTrue("Expected sparse-switch case 42:\n$java", java.contains("case 42:"))
        assertTrue("Expected try/catch annotations:\n$java", java.contains("// try (") && java.contains("Exception"))
        assertFalse("Should not truncate a 240-opcode method:\n$java", java.contains("additional opcodes)"))
    }

    @Test
    fun exporterDeduplicatesCaseCollisionsExportsNestedSplitAssetsAndPrioritizesBundles() = runBlocking {
        val tmpDir = Files.createTempDirectory("bytelab_exp_case_test").toFile()
        try {
            val baseApk = File(tmpDir, "base.apk")
            val rawAssetBytes = byteArrayOf(0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte())
            ZipOutputStream(baseApk.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("assets/secret.bin"))
                zos.write(rawAssetBytes)
                zos.closeEntry()
            }
            val splitApks = File(tmpDir, "bundle.apks")
            ZipOutputStream(splitApks.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("base.apk"))
                zos.write(baseApk.readBytes())
                zos.closeEntry()
            }

            val nodes = listOf(
                ReconstructedNode("p", "App Source/p/a.java", null, "a.java", "App Source/p", NodeKind.DEX_CLASS, SourceProvenance.DECOMPILED_REPRESENTATION, BackendType.JAVA, 10, 0.8f, false),
                ReconstructedNode("p", "App Source/p/A.java", null, "A.java", "App Source/p", NodeKind.DEX_CLASS, SourceProvenance.DECOMPILED_REPRESENTATION, BackendType.JAVA, 10, 0.8f, false),
                ReconstructedNode("p", "App Source (JS)/index.android.bundle", "base.apk!/assets/index.android.bundle", "index.android.bundle", "App Source (JS)", NodeKind.JS_BUNDLE, SourceProvenance.DECOMPILED_REPRESENTATION, BackendType.REACT_NATIVE, 200, 0.86f, false),
                ReconstructedNode("p", "Assets/secret.bin", "base.apk!/assets/secret.bin", "secret.bin", "Assets", NodeKind.ASSET, SourceProvenance.ORIGINAL_SOURCE, BackendType.RAW_INFO, rawAssetBytes.size.toLong(), 1f, false),
                ReconstructedNode("p", "Assets/filler.png", null, "filler.png", "Assets", NodeKind.ASSET, SourceProvenance.RECONSTRUCTED_METADATA, BackendType.RAW_INFO, 50, 0.5f, false)
            )

            // Prioritize check: JS_BUNDLE must come ahead of generic non-original ASSET
            val ordered = StreamingProjectExporter.prioritizeExportNodes(nodes, """{"packageName":"com.example"}""")
            val bundlePos = ordered.indexOfFirst { it.kind == NodeKind.JS_BUNDLE }
            val fillerPos = ordered.indexOfFirst { it.displayName == "filler.png" }
            assertTrue("Expected JS_BUNDLE ($bundlePos) ahead of filler asset ($fillerPos)", bundlePos in 0 until fillerPos)

            val baos = ByteArrayOutputStream()
            val summary = StreamingProjectExporter(StreamingArchiveReader()).exportProjectZip(
                sourceFile = splitApks,
                projectName = "SplitTest",
                nodes = nodes,
                metadataJson = """{"packageName":"com.example"}""",
                outputStream = baos,
                renderNodeContent = { n ->
                    ReconstructionOutput(
                        backend = n.recommendedBackend,
                        title = n.displayName,
                        virtualPath = n.virtualPath,
                        content = "// content for ${n.displayName}",
                        provenance = n.provenance,
                        confidence = 0.85f
                    )
                },
                onProgress = { _, _, _ -> }
            )
            assertEquals(7, summary.exportedFiles)

            val zipMap = LinkedHashMap<String, ByteArray>()
            ZipInputStream(baos.toByteArray().inputStream()).use { zis ->
                while (true) {
                    val e = zis.nextEntry ?: break
                    zipMap[e.name] = zis.readBytes()
                    zis.closeEntry()
                }
            }
            assertTrue("Expected nested raw split asset exact bytes", zipMap["Assets/secret.bin"]?.contentEquals(rawAssetBytes) == true)
            val lowerNames = zipMap.keys.map { it.lowercase() }
            assertEquals("Expected zero case-insensitive collisions in ZIP: ${zipMap.keys}", lowerNames.size, lowerNames.toSet().size)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun deobfuscationEngineDetectsJsHexVarsAndAnnotatesEncodedLiterals() {
        val b64 = Base64.getEncoder().encodeToString("https://secret.example.com/key".toByteArray(Charsets.UTF_8))
        val js = """
            function _0x1f2a(_0x3b4c) {
                var api = "$b64";
                var path = "\x2f\x61\x70\x69\x2f\x76\x31";
                return fetch(api + path);
            }
        """.trimIndent()
        val report = DeobfuscationEngine.analyzeAndSuggestRenames(js, "bundle.js")
        assertTrue("Expected _0x symbols counted", report.obfuscatedTokenCount >= 2)
        assertTrue("Expected inline Base64 decode comment:\n${report.rewrittenPreview}", report.rewrittenPreview.contains("decoded: \"https://secret.example.com/key\""))
        assertTrue("Expected inline \\x escape decode comment:\n${report.rewrittenPreview}", report.rewrittenPreview.contains("decoded: \"/api/v1\""))
    }

    private fun buildSyntheticHermesHbc(): ByteArray {
        val strings = listOf(
            "fetchToken",
            "https://api.example.com/v1/login",
            "Héllo",
            "X".repeat(260)
        )
        val storage = ByteArrayOutputStream()
        val smallTable = ByteBuffer.allocate(strings.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        val overflowTable = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        var ovIdx = 0

        for ((idx, s) in strings.withIndex()) {
            val isUtf16 = idx == 2
            val off = storage.size()
            val raw = if (isUtf16) s.toByteArray(Charsets.UTF_16LE) else s.toByteArray(Charsets.UTF_8)
            storage.write(raw)
            val charLen = s.length
            if (charLen >= 0xFF) {
                overflowTable.putInt(off)
                overflowTable.putInt(charLen)
                val packed = (0xFF shl 24) or ((ovIdx and 0x007FFFFF) shl 1) or (if (isUtf16) 1 else 0)
                smallTable.putInt(packed)
                ovIdx++
            } else {
                val packed = (charLen shl 24) or ((off and 0x007FFFFF) shl 1) or (if (isUtf16) 1 else 0)
                smallTable.putInt(packed)
            }
        }
        val storageBytes = storage.toByteArray()

        // Function header (16B) + stringKind (4B) + identHash (4B) + smallString (16B) + overflow (8B) + storage + code
        val funcHdrOff = 128
        val stringKindOff = funcHdrOff + 16
        val identHashOff = stringKindOff + 4
        val smallStrOff = identHashOff + 4
        val overflowStrOff = smallStrOff + smallTable.capacity()
        val storageOff = overflowStrOff + overflowTable.capacity()
        val codeOff = ((storageOff + storageBytes.size) + 3) and -4
        // Bytecode: LoadConstString r0, str[1] (112, 0, 1, 0) ; Ret r0 (92, 0)
        val bytecode = byteArrayOf(112, 0, 1, 0, 92, 0)
        val total = codeOff + bytecode.size

        val raw = ByteArray(total)
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        // Magic C6 1F BC 03 C1 03 19 1F
        val magic = byteArrayOf(0xC6.toByte(), 0x1F, 0xBC.toByte(), 0x03, 0xC1.toByte(), 0x03, 0x19, 0x1F)
        System.arraycopy(magic, 0, raw, 0, 8)
        buf.putInt(8, 89) // HBC version
        buf.putInt(32, total) // fileLength
        buf.putInt(36, 0) // globalCodeIndex
        buf.putInt(40, 1) // functionCount
        buf.putInt(44, 1) // stringKindCount
        buf.putInt(48, 1) // identifierCount
        buf.putInt(52, strings.size) // stringCount
        buf.putInt(56, 1) // overflowStringCount
        buf.putInt(60, storageBytes.size) // stringStorageSize

        // SmallFuncHeader for fn#0: offset=codeOff, paramCount=1, size=6, nameIdx=0 ("fetchToken")
        buf.putInt(funcHdrOff + 0, (1 shl 25) or (codeOff and 0x01FFFFFF))
        buf.putInt(funcHdrOff + 4, (0 shl 15) or bytecode.size)
        buf.putInt(funcHdrOff + 8, (4 shl 25))
        buf.putInt(funcHdrOff + 12, 0)

        // StringKind: kind=1 (identifier), runLen=1
        buf.putInt(stringKindOff, (1 shl 31) or 1)
        // IdentHash placeholder
        buf.putInt(identHashOff, 0x12345678)

        System.arraycopy(smallTable.array(), 0, raw, smallStrOff, smallTable.capacity())
        System.arraycopy(overflowTable.array(), 0, raw, overflowStrOff, overflowTable.capacity())
        System.arraycopy(storageBytes, 0, raw, storageOff, storageBytes.size)
        System.arraycopy(bytecode, 0, raw, codeOff, bytecode.size)
        return raw
    }

    private fun buildSyntheticProtoXmlManifest(pkg: String, versionName: String, permission: String): ByteArray {
        fun varint(v: Int): ByteArray {
            val out = ByteArrayOutputStream()
            var cur = v
            while ((cur and -128) != 0) {
                out.write((cur and 0x7F) or 0x80)
                cur = cur ushr 7
            }
            out.write(cur)
            return out.toByteArray()
        }
        fun fieldBytes(fieldNum: Int, payload: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(varint((fieldNum shl 3) or 2))
            out.write(varint(payload.size))
            out.write(payload)
            return out.toByteArray()
        }
        fun fieldStr(fieldNum: Int, s: String): ByteArray = fieldBytes(fieldNum, s.toByteArray(Charsets.UTF_8))
        fun concat(vararg parts: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            parts.forEach { out.write(it) }
            return out.toByteArray()
        }

        val nsDecl = concat(fieldStr(1, "android"), fieldStr(2, "http://schemas.android.com/apk/res/android"))
        val pkgAttr = concat(fieldStr(2, "package"), fieldStr(3, pkg))
        val verAttr = concat(
            fieldStr(1, "http://schemas.android.com/apk/res/android"),
            fieldStr(2, "versionName"),
            fieldStr(3, versionName)
        )
        val permAttr = concat(
            fieldStr(1, "http://schemas.android.com/apk/res/android"),
            fieldStr(2, "name"),
            fieldStr(3, permission)
        )
        val usesPermElem = concat(fieldStr(3, "uses-permission"), fieldBytes(4, permAttr))
        val usesPermNode = fieldBytes(1, usesPermElem)
        val manifestElem = concat(
            fieldBytes(1, nsDecl),
            fieldStr(3, "manifest"),
            fieldBytes(4, pkgAttr),
            fieldBytes(4, verAttr),
            fieldBytes(5, usesPermNode)
        )
        return fieldBytes(1, manifestElem)
    }
}
