package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.engine.ArchiveEntryMeta
import com.example.core.engine.BackendType
import com.example.core.engine.CacheManager
import com.example.core.engine.DexIndexSummary
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.SourceProvenance
import com.example.core.engine.SourceReconstructionEngine
import com.example.core.engine.StreamingArchiveReader
import com.example.core.engine.StreamingProjectExporter
import com.example.core.engine.backends.GodotBackend
import com.example.core.engine.backends.NativeCppBackend
import com.example.core.engine.backends.ReactNativeBackend
import com.example.core.engine.backends.UnityBackend
import com.example.core.security.DebugDetector
import com.example.core.security.IntegrityChecker
import com.example.core.security.SecurityManager
import com.example.core.security.SentinelGuard
import com.example.core.security.SignatureVerifier
import com.example.core.security.TamperDetector
import com.example.data.ByteLabDatabase
import com.example.data.ByteLabRepository
import com.example.data.SymbolEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ByteLabExtendedTest {

    private lateinit var tempDir: File
    private lateinit var db: ByteLabDatabase
    private lateinit var repo: ByteLabRepository

    @Before
    fun setup() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        tempDir = File(ctx.cacheDir, "bytelab_ext_test_${System.nanoTime()}").apply { mkdirs() }
        db = Room.inMemoryDatabaseBuilder(ctx, ByteLabDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = ByteLabRepository(db.byteLabDao())
    }

    @After
    fun teardown() {
        db.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `sentinel guard detects marker in raw file across chunk boundary`() {
        val f = File(tempDir, "split.bin")
        val prefix = ByteArray(64 * 1024 - 10) { 'X'.code.toByte() }
        val marker = SentinelGuard.SENTINEL_MARKER.toByteArray(Charsets.US_ASCII)
        val suffix = ByteArray(1024) { 'Z'.code.toByte() }
        f.writeBytes(prefix + marker + suffix)

        val res = SentinelGuard.scanFile(f)
        assertTrue("Expected sentinel to be detected across 64KB chunk boundary", res.detected)
        assertEquals("Sorry, ByteLab cannot decompile itself.", SentinelGuard.REFUSAL_MESSAGE)
    }

    @Test
    fun `sentinel guard detects marker inside multidex APK classes2 dex`() {
        val apk = File(tempDir, "multidex_self.apk")
        ZipOutputStream(apk.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write("clean primary dex".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("classes2.dex"))
            zos.write(("payload " + SentinelGuard.SENTINEL_MARKER + " tail").toByteArray())
            zos.closeEntry()
        }
        val res = SentinelGuard.scanFile(apk)
        assertTrue(res.detected)
        assertEquals("classes2.dex", res.matchedLocation)

        val cleanApk = File(tempDir, "clean.apk")
        ZipOutputStream(cleanApk.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write("ordinary app dex bytes".toByteArray())
            zos.closeEntry()
        }
        assertFalse(SentinelGuard.scanFile(cleanApk).detected)
    }

    @Test
    fun `security modules produce structured report without crashing on Robolectric`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val mgr = SecurityManager(context = ctx)
        val report = mgr.refresh(force = true)
        assertNotNull(report.level)
        assertTrue(report.reasons.isNotEmpty())
        assertTrue(report.disclaimer.contains("defense-in-depth"))

        val dbg = DebugDetector().inspect(ctx)
        assertNotNull(dbg)
        val sig = SignatureVerifier().verifyInstalledApp(ctx)
        assertNotNull(sig)
        val integrity = IntegrityChecker(SignatureVerifier()).check(ctx)
        assertNotNull(integrity)
        val tamper = TamperDetector().evaluate(ctx, integrity, dbg)
        assertNotNull(tamper.severity)
    }

    @Test
    fun `structured ELF64 parser decodes shstrtab dynsym and dynamic DT_NEEDED`() {
        // Construct minimal valid ELF64 with .shstrtab, .dynstr, .dynsym, .dynamic
        val shstrtab = "\u0000.shstrtab\u0000.dynstr\u0000.dynsym\u0000.dynamic\u0000".toByteArray(Charsets.US_ASCII)
        val dynstr = "\u0000libsample.so\u0000liblog.so\u0000JNI_OnLoad\u0000__android_log_print\u0000".toByteArray(Charsets.US_ASCII)
        val offShstr = 128
        val offDynstr = 200
        val offDynsym = 300
        val offDynamic = 420
        val offShdrs = 520

        val totalSize = offShdrs + 5 * 64
        val buf = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        // ELF header
        buf.put(0, 0x7F.toByte())
        buf.put(1, 'E'.code.toByte())
        buf.put(2, 'L'.code.toByte())
        buf.put(3, 'F'.code.toByte())
        buf.put(4, 2.toByte()) // ELF64
        buf.put(5, 1.toByte()) // LE
        buf.putShort(16, 3.toShort())   // ET_DYN
        buf.putShort(18, 183.toShort()) // EM_AARCH64
        buf.putLong(40, offShdrs.toLong()) // e_shoff
        buf.putShort(58, 64.toShort())  // e_shentsize
        buf.putShort(60, 5.toShort())   // e_shnum
        buf.putShort(62, 1.toShort())   // e_shstrndx

        // Copy .shstrtab & .dynstr
        buf.position(offShstr); buf.put(shstrtab)
        buf.position(offDynstr); buf.put(dynstr)

        // .dynsym: 3 entries (NULL, JNI_OnLoad defined/exported, __android_log_print undefined/imported)
        val jniNameOff = dynstr.decodeToString().indexOf("JNI_OnLoad")
        val logPrintOff = dynstr.decodeToString().indexOf("__android_log_print")
        val sym1 = offDynsym + 24
        buf.putInt(sym1, jniNameOff)
        buf.put(sym1 + 4, 0x12.toByte()) // STB_GLOBAL | STT_FUNC
        buf.putShort(sym1 + 6, 4.toShort()) // shndx != 0 -> exported
        val sym2 = offDynsym + 48
        buf.putInt(sym2, logPrintOff)
        buf.put(sym2 + 4, 0x12.toByte())
        buf.putShort(sym2 + 6, 0.toShort()) // SHN_UNDEF -> imported

        // .dynamic: DT_NEEDED (liblog.so), DT_SONAME (libsample.so), DT_NULL
        val libLogOff = dynstr.decodeToString().indexOf("liblog.so")
        val sonameOff = dynstr.decodeToString().indexOf("libsample.so")
        buf.putLong(offDynamic, 1L); buf.putLong(offDynamic + 8, libLogOff.toLong())
        buf.putLong(offDynamic + 16, 14L); buf.putLong(offDynamic + 24, sonameOff.toLong())
        buf.putLong(offDynamic + 32, 0L); buf.putLong(offDynamic + 40, 0L)

        fun writeShdr(idx: Int, nameOff: Int, type: Int, offset: Long, size: Long, link: Int, entsize: Long) {
            val b = offShdrs + idx * 64
            buf.putInt(b, nameOff)
            buf.putInt(b + 4, type)
            buf.putLong(b + 24, offset)
            buf.putLong(b + 32, size)
            buf.putInt(b + 40, link)
            buf.putLong(b + 56, entsize)
        }
        val shstrStr = shstrtab.decodeToString()
        writeShdr(1, shstrStr.indexOf(".shstrtab"), 3, offShstr.toLong(), shstrtab.size.toLong(), 0, 0)
        writeShdr(2, shstrStr.indexOf(".dynstr"), 3, offDynstr.toLong(), dynstr.size.toLong(), 0, 0)
        writeShdr(3, shstrStr.indexOf(".dynsym"), 11, offDynsym.toLong(), 72L, 2, 24)
        writeShdr(4, shstrStr.indexOf(".dynamic"), 6, offDynamic.toLong(), 48L, 2, 16)

        val info = NativeCppBackend(StreamingArchiveReader()).inspectElf(buf.array())
        assertNotNull(info)
        assertTrue(info!!.isStructuredParse)
        assertEquals("arm64-v8a", info.abiName)
        assertEquals("libsample.so", info.soname)
        assertTrue(info.neededLibraries.contains("liblog.so"))
        assertTrue(info.exportedSymbols.contains("JNI_OnLoad"))
        assertTrue(info.importedSymbols.contains("__android_log_print"))
        assertTrue(info.jniEntrypoints.contains("JNI_OnLoad"))
    }

    @Test
    fun `unity IL2CPP metadata and Mono BSJB DLL parsers extract structured details`() {
        val unity = UnityBackend(StreamingArchiveReader(), NativeCppBackend(StreamingArchiveReader()))

        // IL2CPP global-metadata.dat
        val il2cpp = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN)
        il2cpp.putInt(0, UnityBackend.IL2CPP_METADATA_MAGIC)
        il2cpp.putInt(4, 29)
        il2cpp.putInt(24, 200) // stringOff
        il2cpp.putInt(28, 40)  // stringSize
        val sampleName = "PlayerController\u0000GameManager\u0000".toByteArray(Charsets.US_ASCII)
        System.arraycopy(sampleName, 0, il2cpp.array(), 200, sampleName.size)
        val ilReport = unity.inspectIl2CppMetadata("global-metadata.dat", il2cpp.array())
        assertTrue(ilReport.contains("Magic Valid : true"))
        assertTrue(ilReport.contains("Format Ver  : 29"))
        assertTrue(ilReport.contains("PlayerController"))

        // Mono PE/CLI DLL with BSJB header
        val dll = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN)
        dll.put(0, 'M'.code.toByte()); dll.put(1, 'Z'.code.toByte())
        dll.putInt(0x3C, 64)
        dll.put(64, 'P'.code.toByte()); dll.put(65, 'E'.code.toByte())
        dll.putShort(64 + 6, 3)   // sections
        dll.putShort(64 + 20, 96) // optHdrSize
        dll.putShort(64 + 24, 0x10B) // PE32
        val bsjb = 160
        dll.put(bsjb, 'B'.code.toByte()); dll.put(bsjb + 1, 'S'.code.toByte())
        dll.put(bsjb + 2, 'J'.code.toByte()); dll.put(bsjb + 3, 'B'.code.toByte())
        val ver = "v4.0.30319\u0000\u0000".toByteArray(Charsets.US_ASCII)
        dll.putInt(bsjb + 12, ver.size)
        System.arraycopy(ver, 0, dll.array(), bsjb + 16, ver.size)
        val monoReport = unity.inspectManagedAssembly("Assembly-CSharp.dll", dll.array(), 256L)
        assertTrue(monoReport.contains("Valid PE\\0\\0"))
        assertTrue(monoReport.contains("v4.0.30319"))
    }

    @Test
    fun `react native Hermes HBC header and minified Metro detector work cleanly`() {
        val rn = ReactNativeBackend(StreamingArchiveReader())
        val buf = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN)
        val magic = byteArrayOf(0xC6.toByte(), 0x1F, 0xBC.toByte(), 0x03, 0xC1.toByte(), 0x03, 0x19, 0x1F)
        buf.put(magic)
        buf.putInt(8, 96)    // HBC version
        buf.putInt(32, 128)  // file length
        buf.putInt(40, 42)   // function count
        buf.putInt(52, 120)  // string count
        val sample = "HomeScreenBundle".toByteArray(Charsets.US_ASCII)
        System.arraycopy(sample, 0, buf.array(), 90, sample.size)

        assertTrue(rn.isHermesBytecode(buf.array()))
        val report = rn.parseHermesHeader("assets/index.android.bundle", buf.array(), 128L)
        assertTrue(report.contains("HBC Version           : 96"))
        assertTrue(report.contains("Function Count        : 42"))
        assertTrue(report.contains("HomeScreenBundle"))
        assertTrue(rn.detectMinified("__d(function(g,r,i,a,m,e,d){m.exports=1});"))
    }

    @Test
    fun `godot GDPC v2 PCK parser separates readable and compiled entries and rejects bad counts`() {
        val godot = GodotBackend(StreamingArchiveReader())
        val p1 = "res://scripts/player.gd\u0000".toByteArray(Charsets.UTF_8)
        val p2 = "res://scripts/enemy.gdc\u0000".toByteArray(Charsets.UTF_8)
        val size = 20 + 12 + 64 + 4 + (4 + p1.size + 32) + (4 + p2.size + 32)
        val buf = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("GDPC".toByteArray(Charsets.US_ASCII))
        buf.putInt(2) // pack format v2
        buf.putInt(4); buf.putInt(3); buf.putInt(0) // Godot 4.3.0
        buf.putInt(0); buf.putLong(512L) // flags, fileBase
        buf.position(20 + 12 + 64)
        buf.putInt(2) // 2 entries
        buf.putInt(p1.size); buf.put(p1); buf.putLong(0L); buf.putLong(120L); buf.put(ByteArray(16))
        buf.putInt(p2.size); buf.put(p2); buf.putLong(120L); buf.putLong(240L); buf.put(ByteArray(16))

        val out = godot.parsePckHeader("assets/game.pck", buf.array(), size.toLong())
        assertTrue(out.contains("Godot Version : 4.3.0"))
        assertTrue(out.contains("[SRC] res://scripts/player.gd"))
        assertTrue(out.contains("[BIN] res://scripts/enemy.gdc"))

        // Malformed huge file count safely rejected
        val bad = ByteBuffer.allocate(120).order(ByteOrder.LITTLE_ENDIAN)
        bad.put("GDPC".toByteArray(Charsets.US_ASCII))
        bad.putInt(2); bad.putInt(4); bad.putInt(0); bad.putInt(0)
        bad.position(20 + 12 + 64); bad.putInt(Int.MAX_VALUE)
        val badOut = godot.parsePckHeader("bad.pck", bad.array(), 120L)
        assertTrue(badOut.contains("rejected out-of-bounds count"))
    }

    @Test
    fun `room FTS4 indexes methods fields and native symbols and deletes cleanly`() = runTest {
        val fakeBundle = SourceReconstructionEngine.AnalysisBundle(
            projectId = "proj_fts",
            displayName = "TestApp.apk",
            packageName = "com.demo.app",
            versionName = "1.0",
            workspacePath = File(tempDir, "TestApp.apk").absolutePath,
            sha256 = "abc123",
            fileSizeBytes = 1000L,
            primaryLanguage = "Kotlin",
            primaryFramework = "Android",
            detectedFrameworks = listOf("Android"),
            dexSummaries = listOf(DexIndexSummary("classes.dex", "039", 100, 10, 5, 2, 1, 3, 1, 1, 0)),
            dexClasses = emptyList(),
            nodes = listOf(
                ReconstructedNode(
                    "proj_fts",
                    "lib/arm64-v8a/libcore.so",
                    "lib/arm64-v8a/libcore.so",
                    "libcore.so",
                    "lib/arm64-v8a",
                    NodeKind.NATIVE_LIB,
                    SourceProvenance.GENERATED_APPROXIMATION,
                    BackendType.NATIVE_CPP,
                    500L,
                    0.8f,
                    false
                )
            ),
            confidence = com.example.core.engine.ConfidenceReport(0.8f, 0.8f, 0.8f, 0.8f, 0.8f, 0.8f, emptyList()),
            metadataJson = "{}",
            entryCount = 1,
            assetCount = 0,
            nativeLibCount = 1,
            manifestSummary = null,
            benchmark = com.example.core.engine.BenchmarkResult(
                timestampMs = 0L,
                idleHeapMb = 1.0,
                archiveInspectionDeltaMb = 0.1,
                dexIndexingDeltaMb = 0.1,
                classDecompilationDeltaMb = 0.1,
                nativeInspectionDeltaMb = 0.0,
                exportStreamDeltaMb = 0.1,
                totalPssMb = 0.0,
                postOperationRecoveredMb = 0.0,
                durationMs = 5L,
                notes = ""
            )
        )
        val extras = listOf(
            SymbolEntity(projectId = "proj_fts", name = "computeChecksum", qualifiedName = "com.demo.app.HashUtil.computeChecksum", symbolKind = "METHOD", virtualPath = "", dexEntryName = "classes.dex", provenance = "DECOMPILED_REPRESENTATION", tags = "method HashUtil"),
            SymbolEntity(projectId = "proj_fts", name = "JNI_OnLoad", qualifiedName = "libcore.so::JNI_OnLoad", symbolKind = "NATIVE_SYM", virtualPath = "lib/arm64-v8a/libcore.so", dexEntryName = "lib/arm64-v8a/libcore.so", provenance = "GENERATED_APPROXIMATION", tags = "native elf")
        )
        repo.persistAnalysis(fakeBundle, extras)
        assertTrue(repo.countSymbols("proj_fts") >= 3)

        val (methodHits, _) = repo.searchSymbols("proj_fts", "compute", "METHOD")
        assertEquals(1, methodHits.size)
        assertEquals("computeChecksum", methodHits.first().name)

        val (nativeHits, _) = repo.searchSymbols("proj_fts", "JNI_On", "NATIVE_SYM")
        assertEquals(1, nativeHits.size)

        // Malicious FTS syntax safely sanitized
        val (safeHits, _) = repo.searchSymbols("proj_fts", "OR \"\" *** ; DROP TABLE symbols;", null)
        assertNotNull(safeHits)

        repo.deleteProjectAndFiles("proj_fts", tempDir)
        assertEquals(0, repo.countSymbols("proj_fts"))
    }

    @Test
    fun `cache tracks hit and miss counters and streaming exporter produces valid zip`() = runTest {
        val cache = CacheManager(spillDir = null)
        assertEquals(0, cache.hitsCount())
        assertEquals(0, cache.missesCount())
        cache.getCode("missing")
        assertEquals(1, cache.missesCount())
        cache.putCode("present", "class Sample {}")
        assertEquals("class Sample {}", cache.getCode("present"))
        assertEquals(1, cache.hitsCount())

        val src = File(tempDir, "sample.bin").apply { writeText("stub") }
        val baos = ByteArrayOutputStream()
        val exporter = StreamingProjectExporter(StreamingArchiveReader())
        val node = ReconstructedNode("p", "app/Main.kt.meta", "classes.dex", "Main.kt.meta", "app", NodeKind.DEX_CLASS, SourceProvenance.RECONSTRUCTED_METADATA, BackendType.KOTLIN, 10L, 0.9f, false)
        val summary = exporter.exportProjectZip(
            sourceFile = src,
            projectName = "Sample",
            nodes = listOf(node),
            metadataJson = "{\"ok\":true}",
            outputStream = baos,
            renderNodeContent = {
                com.example.core.engine.ReconstructionOutput(BackendType.KOTLIN, "Main.kt.meta", "app/Main.kt.meta", "class Main", SourceProvenance.RECONSTRUCTED_METADATA, 0.9f)
            },
            onProgress = { _, _, _ -> }
        )
        assertTrue(summary.exportedFiles >= 2)
        val exportedNames = ArrayList<String>()
        ZipInputStream(baos.toByteArray().inputStream()).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                exportedNames.add(e.name)
            }
        }
        assertTrue(exportedNames.any { it.contains("Main.kt.meta") })
    }
}
