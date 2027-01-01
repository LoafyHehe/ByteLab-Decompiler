package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11n
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.writer.io.FileDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import com.example.core.editor.CodeSyntaxTheme
import com.example.core.engine.DeobfuscationEngine
import com.example.core.engine.DiagnosticBundleExporter
import com.example.core.engine.ElfDisassembler
import com.example.core.engine.GodotAndUnityParser
import com.example.core.engine.Il2CppMetadataRestorer
import com.example.core.engine.OggTheoraSoftwareDecoder
import com.example.core.engine.PythonBytecodeParser
import com.example.core.engine.SmaliDexPatcher
import com.example.core.security.PermissionPrivacyXRay
import com.example.ui.components.SyntaxHighlighter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NewEnginesAndSecurityTest {

    private lateinit var ctx: Context
    private lateinit var tempDir: File

    @Before
    fun setup() {
        ctx = ApplicationProvider.getApplicationContext()
        tempDir = File(ctx.cacheDir, "bytelab_new_engines_test_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun teardown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `arm64 elf64 text section disassembles mov add ret instructions`() {
        // Code: MOVZ X0, #42 (0xD2800540), ADD X0, X0, #1 (0x91000400), RET (0xD65F03C0)
        val textCode = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0xD2800540.toInt())
            putInt(0x91000400.toInt())
            putInt(0xD65F03C0.toInt())
        }.array()

        val shstrtab = "\u0000.shstrtab\u0000.text\u0000".toByteArray(StandardCharsets.US_ASCII)
        val textOff = 64
        val shstrOff = textOff + textCode.size
        val shoff = (shstrOff + shstrtab.size + 7) and 7.inv()
        val totalSize = shoff + 3 * 64

        val elf = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        // ELF64 header
        elf.put(byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2, 1, 1, 0))
        elf.position(16)
        elf.putShort(3) // ET_DYN
        elf.putShort(183) // EM_AARCH64
        elf.putInt(1)
        elf.putLong(0x1000L) // e_entry
        elf.putLong(0L) // e_phoff
        elf.putLong(shoff.toLong())
        elf.putInt(0)
        elf.putShort(64) // e_ehsize
        elf.putShort(0) // e_phentsize
        elf.putShort(0)
        elf.putShort(64) // e_shentsize
        elf.putShort(3) // e_shnum
        elf.putShort(2) // e_shstrndx

        elf.position(textOff)
        elf.put(textCode)
        elf.position(shstrOff)
        elf.put(shstrtab)

        // Section 0: NULL
        // Section 1: .text (nameOff = 11)
        elf.position(shoff + 64)
        elf.putInt(11) // sh_name -> ".text"
        elf.putInt(1) // SHT_PROGBITS
        elf.putLong(6) // SHF_ALLOC | SHF_EXECINSTR
        elf.putLong(0x4000L)
        elf.putLong(textOff.toLong())
        elf.putLong(textCode.size.toLong())
        // Section 2: .shstrtab (nameOff = 1)
        elf.position(shoff + 128)
        elf.putInt(1)
        elf.putInt(3) // SHT_STRTAB
        elf.putLong(0L)
        elf.putLong(0L)
        elf.putLong(shstrOff.toLong())
        elf.putLong(shstrtab.size.toLong())

        val report = ElfDisassembler.disassembleBytes(elf.array(), 64)
        assertTrue(report.ok)
        assertTrue(report.arch.contains("ARM64"))
        assertEquals(3, report.instructionCount)
        assertTrue(report.listing.contains("mov", ignoreCase = true) || report.instructions.any { it.mnemonic.contains("mov", true) })
        assertTrue(report.instructions.any { it.mnemonic.equals("ret", ignoreCase = true) })
    }

    @Test
    fun `godot gdc decoder rsrc decoder and pck import companion extractor work end to end`() {
        // 1. GDSC v3 bytecode with identifier + autoload hint
        val gdcOut = ByteArrayOutputStream()
        val hdr = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("GDSC".toByteArray(StandardCharsets.US_ASCII))
            putInt(13) // v3 bytecode format
            putInt(1) // 1 ident
            putInt(0) // 0 consts
            putInt(0) // 0 lines
            putInt(0) // 0 tokens
        }.array()
        gdcOut.write(hdr)
        val identName = "SaveManager\u0000".toByteArray(StandardCharsets.UTF_8)
        gdcOut.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(identName.size).array())
        gdcOut.write(identName)

        val gdcReport = GodotAndUnityParser.inspectGdcBytes(gdcOut.toByteArray(), "save_manager.gdc")
        assertEquals("GDSC", gdcReport.magic)
        assertTrue(gdcReport.identifiers.contains("SaveManager"))
        assertTrue(gdcReport.reconstructedStub.contains("ByteLab GDScript Bytecode Disassembler"))

        // 2. RSRC binary resource to text
        val rsrc = ByteArrayOutputStream()
        rsrc.write("RSRC".toByteArray(StandardCharsets.US_ASCII))
        rsrc.write(ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0) // bigEndian
            putInt(0) // useReal64
            putInt(4) // major
            putInt(2) // minor
            putInt(5) // formatVer
        }.array())
        val typeStr = "Theme\u0000".toByteArray(StandardCharsets.UTF_8)
        rsrc.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(typeStr.size).array())
        rsrc.write(typeStr)
        // Skip header tail (8 + 12 + 44 = 64 bytes)
        rsrc.write(ByteArray(64))
        // stringTableCount = 1 ("MainThemeFont")
        rsrc.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(1).array())
        val st0 = "MainThemeFont\u0000".toByteArray(StandardCharsets.UTF_8)
        rsrc.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(st0.size).array())
        rsrc.write(st0)
        // extCount = 1 ("FontFile", "res://assets/font.ttf") + 8-byte UID
        rsrc.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(1).array())
        val extType = "FontFile\u0000".toByteArray(StandardCharsets.UTF_8)
        val extPath = "res://assets/font.ttf\u0000".toByteArray(StandardCharsets.UTF_8)
        rsrc.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(extType.size).array())
        rsrc.write(extType)
        rsrc.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(extPath.size).array())
        rsrc.write(extPath)
        rsrc.write(ByteArray(8))

        val decoded = GodotAndUnityParser.decodeGodotBinaryResToText(rsrc.toByteArray(), "MainTheme.tres.res")
        assertTrue(decoded.ok)
        assertEquals("Theme", decoded.resourceType)
        assertTrue(decoded.textOutput.contains("res://assets/font.ttf"))

        // 3. Godot PCK with .ctex companion resolved via .import file
        val pckFile = File(tempDir, "test_game.pck")
        val ctexPayload = byteArrayOf('G'.code.toByte(), 'S'.code.toByte(), 'T'.code.toByte(), '2'.code.toByte(), 1, 2, 3, 4)
        val entryPath = "res://.godot/imported/hero.png-abc123.ctex".toByteArray(StandardCharsets.UTF_8)
        val paddedPathLen = (entryPath.size + 3) and 3.inv()
        val headerSize = 12 + 4 * 4 + 16 * 4 // magic + versions + reserved(16 ints) = 92
        val dirEntrySize = 4 + paddedPathLen + 8 + 8 + 16 // len + path + offset + size + md5 = 36 + paddedPathLen
        val dataOffset = headerSize + 4 + dirEntrySize
        val pckBuf = ByteBuffer.allocate(dataOffset + ctexPayload.size).order(ByteOrder.LITTLE_ENDIAN)
        pckBuf.put("GDPC".toByteArray(StandardCharsets.US_ASCII))
        pckBuf.putInt(1) // packVer
        pckBuf.putInt(4) // godot major
        pckBuf.putInt(2) // minor
        pckBuf.putInt(0) // patch
        for (i in 0 until 16) pckBuf.putInt(0)
        pckBuf.putInt(1) // fileCount
        pckBuf.putInt(paddedPathLen)
        pckBuf.put(entryPath)
        pckBuf.put(ByteArray(paddedPathLen - entryPath.size))
        pckBuf.putLong(dataOffset.toLong())
        pckBuf.putLong(ctexPayload.size.toLong())
        pckBuf.put(ByteArray(16))
        pckBuf.put(ctexPayload)
        pckFile.writeBytes(pckBuf.array())

        val importText = """
            [remap]
            importer="texture"
            type="CompressedTexture2D"
            path="res://.godot/imported/hero.png-abc123.ctex"
        """.trimIndent()
        val companion = GodotAndUnityParser.extractGodotImportCompanionFromPck(
            pckFile = pckFile,
            importFileName = "hero.png.import",
            importText = importText,
            cacheOutDir = File(tempDir, "companion_cache")
        )
        assertNotNull(companion)
        assertTrue(companion!!.exists())
        assertEquals(ctexPayload.size.toLong(), companion.length())
    }

    @Test
    fun `il2cpp global metadata restorer reconstructs csharp types and methods`() {
        // Minimal Il2CppGlobalMetadataHeader (pair table up to pair 12 -> 8 + 13*8 = 112 bytes; pad to 256)
        val strings = "Assembly-CSharp\u0000PlayerController\u0000Game.Core\u0000UpdateHealth\u0000".toByteArray(StandardCharsets.UTF_8)
        val headerSize = 256
        val stringOff = headerSize
        val imagesOff = stringOff + strings.size // pair 12: 40 bytes (1 image)
        val typesOff = imagesOff + 40            // pair 10: 88 bytes (1 typeDef)
        val methodsOff = typesOff + 88           // pair 2: 32 bytes (1 methodDef)
        val total = methodsOff + 32

        val bb = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(Il2CppMetadataRestorer.IL2CPP_METADATA_MAGIC)
        bb.putInt(29) // Unity IL2CPP v29

        fun setPair(idx: Int, off: Int, size: Int) {
            bb.putInt(8 + idx * 8, off)
            bb.putInt(8 + idx * 8 + 4, size)
        }
        setPair(2, stringOff, strings.size) // string table
        setPair(5, methodsOff, 32)          // methodDefinitions
        setPair(19, typesOff, 88)           // typeDefinitions
        setPair(20, imagesOff, 40)          // images

        bb.position(stringOff)
        bb.put(strings)

        // ImageDef (nameIndex = 0 -> "Assembly-CSharp", typeStart = 0, typeCount = 1 at off + 8, +12)
        bb.putInt(imagesOff, 0)
        bb.putInt(imagesOff + 8, 0)
        bb.putInt(imagesOff + 12, 1)

        // TypeDefinition ("PlayerController" = idx 16, "Game.Core" = idx 33, methodStart=0 @ +24, methodCount=1 @ +64)
        bb.putInt(typesOff + 0, 16)
        bb.putInt(typesOff + 4, 33)
        bb.putInt(typesOff + 24, 0)          // methodStart
        bb.putInt(typesOff + 44, 0x00100001) // flags
        bb.putShort(typesOff + 64, 1)        // methodCount

        // MethodDefinition ("UpdateHealth" = idx 43, token @ +20, flags @ +24, paramCount @ +30)
        bb.putInt(methodsOff + 0, 43)
        bb.putInt(methodsOff + 20, 0x06000001)
        bb.putShort(methodsOff + 24, 0x0086)
        bb.putShort(methodsOff + 30, 1)

        val report = Il2CppMetadataRestorer.restore(bb.array(), "global-metadata.dat")
        assertTrue(report.ok)
        assertEquals(29, report.version)
        assertEquals(1, report.typeCount)
        assertTrue(report.dumpCsText.contains("PlayerController"))
        assertTrue(report.dumpCsText.contains("UpdateHealth"))
    }

    @Test
    fun `smali dex patcher rewrites const-string and forces boolean return`() {
        val rawDex = File(tempDir, "sample.dex")
        val opcodes = Opcodes.getDefault()
        val impl = MutableMethodImplementation(2)
        impl.addInstruction(BuilderInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("https://original.example.com/api")))
        impl.addInstruction(BuilderInstruction11n(Opcode.CONST_4, 1, 0))
        impl.addInstruction(BuilderInstruction11x(Opcode.RETURN, 1))
        val method = ImmutableMethod(
            "Lcom/demo/AuthCheck;",
            "isLicensed",
            emptyList(),
            "Z",
            0x0001, // public
            null,
            null,
            impl
        )
        val cls: ClassDef = ImmutableClassDef(
            "Lcom/demo/AuthCheck;",
            0x0001,
            "Ljava/lang/Object;",
            null,
            null,
            null,
            null,
            listOf(method)
        )
        val pool = DexPool(opcodes)
        pool.internClass(cls)
        pool.writeTo(FileDataStore(rawDex))

        val patchedStrDex = File(tempDir, "patched_str.dex")
        val strRes = SmaliDexPatcher.patchDexFile(
            rawDex,
            patchedStrDex,
            SmaliDexPatcher.SmaliPatchSpec(
                classDescriptor = "com.demo.AuthCheck",
                methodName = "isLicensed",
                action = SmaliDexPatcher.PatchAction.REPLACE_STRING,
                matchText = "original.example.com",
                replacementText = "localhost.localdomain"
            )
        )
        assertTrue(strRes.ok)
        assertEquals(1, strRes.patchedInstructions)

        val reloadedStr = DexFileFactory.loadDexFile(patchedStrDex, opcodes)
        val reloadedInsns = reloadedStr.classes.first().methods.first().implementation!!.instructions.toList()
        assertEquals(
            "https://localhost.localdomain/api",
            ((reloadedInsns.first() as ReferenceInstruction).reference as StringReference).string
        )

        val forcedTrueDex = File(tempDir, "patched_bool.dex")
        val boolRes = SmaliDexPatcher.patchDexFile(
            patchedStrDex,
            forcedTrueDex,
            SmaliDexPatcher.SmaliPatchSpec(
                classDescriptor = "Lcom/demo/AuthCheck;",
                methodName = "isLicensed",
                action = SmaliDexPatcher.PatchAction.FORCE_RETURN_TRUE
            )
        )
        assertTrue(boolRes.ok)
        val reloadedBool = DexFileFactory.loadDexFile(forcedTrueDex, opcodes)
        val boolInsns = reloadedBool.classes.first().methods.first().implementation!!.instructions.toList()
        assertEquals(2, boolInsns.size)
        assertEquals(Opcode.CONST_4, boolInsns[0].opcode)
        assertEquals(Opcode.RETURN, boolInsns[1].opcode)
    }

    @Test
    fun `ogg theora software decoder parses ogv header packets and renders frame bitmap`() {
        val ogvFile = File(tempDir, "action03.ogv")
        val out = ByteArrayOutputStream()

        fun buildOggPage(serial: Int, pageSeq: Int, granule: Long, headerType: Int, packet: ByteArray): ByteArray {
            val lSize = packet.size
            assertTrue(lSize < 255)
            val page = ByteBuffer.allocate(28 + lSize).order(ByteOrder.LITTLE_ENDIAN)
            page.put("OggS".toByteArray(StandardCharsets.US_ASCII))
            page.put(0.toByte()) // version
            page.put(headerType.toByte())
            page.putLong(granule)
            page.putInt(serial)
            page.putInt(pageSeq)
            page.putInt(0) // crc unused by software parser
            page.put(1.toByte()) // 1 segment
            page.put(lSize.toByte())
            page.put(packet)
            return page.array()
        }

        // Theora identification header (42 bytes): 0x80 + "theora" + ver(3,2,1) + fmbw/fmbh + picw/pich + fps 32/1
        val ident = ByteBuffer.allocate(42).order(ByteOrder.BIG_ENDIAN).apply {
            put(0x80.toByte())
            put("theora".toByteArray(StandardCharsets.US_ASCII))
            put(3.toByte()); put(2.toByte()); put(1.toByte())
            putShort(45) // 45*16 = 720
            putShort(80) // 80*16 = 1280
            // 24-bit picw=720, pich=1280, picx=0, picy=0
            put(0.toByte()); putShort(720)
            put(0.toByte()); putShort(1280)
            put(0.toByte()); put(0.toByte())
            putInt(32) // fpsNum
            putInt(1)  // fpsDen
            // aspect numerator (24-bit) + denominator (24-bit) = 6 bytes
            put(0.toByte()); putShort(1)
            put(0.toByte()); putShort(1)
            put(0.toByte()) // colorspace
            put(0.toByte()); putShort(0) // bitrate (24-bit)
            putShort(0x00B0.toShort()) // qual/kfgshift/pf (16-bit)
        }.array()
        out.write(buildOggPage(0x11223344, 0, 0L, 0x02, ident))

        val videoData = ByteArray(64) { i -> ((i * 17) and 0x7F).toByte() } // bit7=0 -> keyframe
        out.write(buildOggPage(0x11223344, 1, 1L, 0x00, videoData))
        ogvFile.writeBytes(out.toByteArray())

        val timeline = OggTheoraSoftwareDecoder.decodeVideoTimeline(ogvFile)
        assertNotNull(timeline.header)
        assertEquals(720, timeline.effectiveWidth)
        assertEquals(1280, timeline.effectiveHeight)
        assertEquals(32.0, timeline.effectiveFps, 0.1)
        assertTrue(timeline.frames.isNotEmpty())
        val bmp = OggTheoraSoftwareDecoder.renderFrameBitmap(timeline, 0)
        assertEquals(540, bmp.width)
        assertTrue(OggTheoraSoftwareDecoder.formatContainerReport(timeline).contains("Theora"))
    }

    @Test
    fun `deobfuscation engine renames symbols and decrypts xor base64 rot13 strings`() {
        val sample = """
            public class a extends ViewModel {
                private OkHttpClient b;
                public String c() {
                    return Base64.decode("aHR0cHM6Ly9hcGkuZXhhbXBsZS5jb20=");
                }
            }
        """.trimIndent()
        val report = DeobfuscationEngine.analyzeAndSuggestRenames(sample, "com.test.a")
        assertTrue(report.suggestions.any { it.obfuscatedName == "a" && it.suggestedName == "DeobfViewModel" })
        assertTrue(report.suggestions.any { it.obfuscatedName == "c" && it.suggestedName == "decodeBase64Payload" })
        assertTrue(report.rewrittenPreview.contains("DeobfViewModel"))

        // Nested Base64 -> Base64("https://api.example.com/auth")
        val innerB64 = Base64.getEncoder().encodeToString("https://api.example.com/auth".toByteArray(StandardCharsets.UTF_8))
        val outerB64 = Base64.getEncoder().encodeToString(innerB64.toByteArray(StandardCharsets.UTF_8))
        val b64Hits = DeobfuscationEngine.decryptMultiLayer(outerB64)
        assertTrue(b64Hits.any { it.plaintext.contains("https://api.example.com/auth") })

        // ROT13 of "https://api.example.com/token" -> "uggcf://ncv.rknzcyr.pbz/gbxra"
        val rotHits = DeobfuscationEngine.decryptMultiLayer("uggcf://ncv.rknzcyr.pbz/gbxra")
        assertTrue(rotHits.any { it.method == "ROT13" && it.plaintext.contains("https://api.example.com/token") })

        // Custom XOR with key "KEY"
        val plain = "secret_token_data"
        val key = "KEY".toByteArray(StandardCharsets.US_ASCII)
        val xoredHex = plain.toByteArray(StandardCharsets.UTF_8).mapIndexed { i, b ->
            String.format("%02x", (b.toInt() xor key[i % key.size].toInt()) and 0xFF)
        }.joinToString("")
        val xorHits = DeobfuscationEngine.decryptMultiLayer(xoredHex, customXorKey = "KEY")
        assertTrue(xorHits.any { it.plaintext == plain })
    }

    @Test
    fun `permission privacy xray correlates permissions to classes and detects tracking sdks`() {
        val report = PermissionPrivacyXRay.analyzeFromCorpus(
            targetName = "SampleApp.apk",
            declaredPermissions = listOf(
                "android.permission.ACCESS_FINE_LOCATION",
                "android.permission.CAMERA",
                "android.permission.RECORD_AUDIO"
            ),
            sourceUnits = mapOf(
                "com/demo/GpsTracker.java" to "FusedLocationProviderClient client; client.requestLocationUpdates(); com.google.firebase.analytics.FirebaseAnalytics",
                "com/demo/AdsHelper.java" to "com.google.android.gms.ads.MobileAds"
            )
        )
        assertEquals(3, report.declaredPermissionsCount)
        assertTrue(report.privacyRiskScore > 20)
        val locMapping = report.permissions.first { it.shortName == "ACCESS_FINE_LOCATION" }
        assertTrue(locMapping.matchedClasses.any { it.contains("GpsTracker") })
        assertTrue(report.detectedSdks.any { it.name.contains("Firebase Analytics") })
        assertTrue(report.detectedSdks.any { it.name.contains("AdMob") })
    }

    @Test
    fun `python 3_14 pyc magic syntax themes and diagnostic zip export work`() {
        val (verLabel, verPair) = PythonBytecodeParser.detectVersionFromMagic(3605)
        assertEquals("Python 3.14", verLabel)
        assertEquals(3 to 14, verPair)

        val dracula = SyntaxHighlighter.paletteFor(CodeSyntaxTheme.DRACULA)
        val nord = SyntaxHighlighter.paletteFor(CodeSyntaxTheme.NORD)
        assertTrue(dracula.background != null && dracula.background != nord.background)

        val zipOut = File(tempDir, "diag_bundle.zip")
        DiagnosticBundleExporter.exportDiagnosticZip(
            outFile = zipOut,
            input = DiagnosticBundleExporter.DiagnosticSnapshotInput(
                nativeCoreLoaded = false,
                activeProjectName = "TestApp.apk",
                activeScanRisk = "LOW (0 findings)",
                privacyGrade = "Grade B (22/100)",
                updateStatusSummary = "Up-to-date (v0.0.4)",
                updateHistoryLines = listOf("v0.0.4 | Up to Date | verified=true"),
                crashLogText = "Sample crash trace"
            ),
            context = ctx
        )
        assertTrue(zipOut.exists())
        ZipFile(zipOut).use { zf ->
            val names = zf.entries().asSequence().map { it.name }.toSet()
            assertTrue(names.containsAll(listOf("diagnostics_manifest.json", "device_and_runtime.txt", "security_and_updates.txt", "crash_log.txt")))
            val manifestJson = zf.getInputStream(zf.getEntry("diagnostics_manifest.json")).readBytes().decodeToString()
            assertTrue(manifestJson.contains("TestApp.apk"))
        }
    }
}
