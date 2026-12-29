package com.example

import com.example.core.nativecore.NativeBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Exercises all 7 real Rust/JNI operations against compiled libbytelab_core.so.
 *
 * - In CI (with -Pbytelab.requireNativeJni=true and host libbytelab_core.so on java.library.path),
 *   failing to load libbytelab_core.so FAILS this test suite loudly.
 * - In Rust-less environments, Assume skips these tests honestly rather than faking a pass.
 */
class NativeBridgeJniTest {

    private companion object {
        const val TEST_SENTINEL_MARKER = "BYTELAB_SENTINEL_V1::7c9e2b4a8f10d63e5a9b1c4f8e2d7a05b3c6e9f1a4d8b2c7"
    }

    @get:Rule
    val temp = TemporaryFolder()

    @Before
    fun requireOrSkipNative() {
        NativeBridge.clearTelemetry()
        val requireNative = System.getProperty("bytelab.requireNativeJni") == "true"
        if (requireNative) {
            assertTrue(
                "libbytelab_core.so MUST load when bytelab.requireNativeJni=true",
                NativeBridge.isAvailable
            )
        } else {
            assumeTrue(
                "Skipping real JNI tests: libbytelab_core.so is not compiled in this environment.",
                NativeBridge.isAvailable
            )
        }
    }

    @Test
    fun `native diagnostics returns bytelab_core metadata`() {
        val json = NativeBridge.diagnosticsJson()
        assertNotNull(json)
        assertTrue(json!!.contains("bytelab_core"))
        assertTrue(NativeBridge.executedNativeOperations().contains("diagnostics"))
    }

    @Test
    fun `native sentinel scan detects marker and passes clean archive`() {
        val hit = temp.newFile("hit.apk")
        ZipOutputStream(hit.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("classes2.dex"))
            zos.write(("abc" + TEST_SENTINEL_MARKER + "xyz").toByteArray(Charsets.US_ASCII))
            zos.closeEntry()
        }
        assertEquals(true, NativeBridge.scanFileForSentinel(hit.absolutePath, TEST_SENTINEL_MARKER))

        val clean = temp.newFile("clean.apk")
        ZipOutputStream(clean.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write("ordinary app".toByteArray(Charsets.US_ASCII))
            zos.closeEntry()
        }
        assertEquals(false, NativeBridge.scanFileForSentinel(clean.absolutePath, TEST_SENTINEL_MARKER))
        assertTrue(NativeBridge.executedNativeOperations().contains("sentinel"))
    }

    @Test
    fun `native sha256 matches NIST vector for abc and handles missing files safely`() {
        val abc = temp.newFile("abc.txt").apply { writeBytes("abc".toByteArray(Charsets.US_ASCII)) }
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            NativeBridge.sha256File(abc.absolutePath)
        )
        assertNull(NativeBridge.sha256File(abc.absolutePath + ".missing"))
        assertTrue(NativeBridge.executedNativeOperations().contains("sha256"))
    }

    @Test
    fun `native archive inspection lists safe entries and rejects malformed input`() {
        val apk = temp.newFile("sample.apk")
        ZipOutputStream(apk.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write(ByteArray(16))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("../evil.sh"))
            zos.write(ByteArray(4))
            zos.closeEntry()
        }
        val okJson = NativeBridge.inspectArchiveEntriesJson(apk.absolutePath)
        assertNotNull(okJson)
        assertTrue(okJson!!.contains("\"ok\":true"))
        assertTrue(okJson.contains("classes.dex"))
        assertFalse(okJson.contains("evil.sh"))

        val bad = temp.newFile("bad.apk").apply { writeText("not a zip") }
        val badJson = NativeBridge.inspectArchiveEntriesJson(bad.absolutePath)
        assertNotNull(badJson)
        assertTrue(badJson!!.contains("\"ok\":false"))
        assertTrue(NativeBridge.executedNativeOperations().contains("archive"))
    }

    @Test
    fun `native dex axml and arsc header inspectors validate good and malformed inputs`() {
        val goodDex = temp.newFile("good.dex")
        val dexBuf = ByteBuffer.allocate(112).order(ByteOrder.LITTLE_ENDIAN)
        dexBuf.put("dex\n039\u0000".toByteArray(Charsets.US_ASCII))
        dexBuf.position(32)
        dexBuf.putInt(112)
        dexBuf.putInt(112)
        dexBuf.putInt(0x12345678)
        goodDex.writeBytes(dexBuf.array())
        assertTrue(NativeBridge.inspectDexHeaderJson(goodDex.absolutePath)!!.contains("\"valid\":true"))

        val badDex = temp.newFile("bad.dex").apply { writeBytes("bad".toByteArray()) }
        assertTrue(NativeBridge.inspectDexHeaderJson(badDex.absolutePath)!!.contains("\"valid\":false"))

        val axml = ByteBuffer.allocate(36).order(ByteOrder.LITTLE_ENDIAN)
        axml.putShort(0, 0x0003); axml.putShort(2, 8); axml.putInt(4, 36)
        axml.putShort(8, 0x0001); axml.putShort(10, 28); axml.putInt(12, 28)
        assertTrue(NativeBridge.inspectAxmlHeaderJson(axml.array())!!.contains("\"is_axml\":true"))
        assertTrue(NativeBridge.inspectAxmlHeaderJson(ByteArray(4))!!.contains("\"is_axml\":false"))

        val arsc = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
        arsc.putShort(0, 0x0002); arsc.putShort(2, 12); arsc.putInt(4, 12); arsc.putInt(8, 1)
        assertTrue(NativeBridge.inspectArscHeaderJson(arsc.array())!!.contains("\"is_arsc\":true"))
        assertTrue(NativeBridge.inspectArscHeaderJson(ByteArray(4))!!.contains("\"is_arsc\":false"))

        val ops = NativeBridge.executedNativeOperations()
        assertTrue(ops.containsAll(setOf("dex_header", "axml_header", "arsc_header")))
    }

    @Test
    fun `native entropy triage and pattern scan inspect binaries and archives`() {
        val zeros = temp.newFile("zeros.bin").apply { writeBytes(ByteArray(2048)) }
        val entropyJson = NativeBridge.analyzeEntropyJson(zeros.absolutePath)
        assertNotNull(entropyJson)
        assertTrue(entropyJson!!.contains("\"ok\":true"))
        assertTrue(entropyJson.contains("\"shannon_entropy\":0.0"))

        val elf = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
        elf.put(0, 0x7f); elf.put(1, 'E'.code.toByte()); elf.put(2, 'L'.code.toByte()); elf.put(3, 'F'.code.toByte())
        elf.put(4, 2); elf.put(5, 1)
        elf.putShort(16, 3); elf.putShort(18, 183)
        val elfFile = temp.newFile("libsample.so").apply { writeBytes(elf.array()) }
        val triageJson = NativeBridge.triageBinaryJson(elfFile.absolutePath)
        assertNotNull(triageJson)
        assertTrue(triageJson!!.contains("\"format\":\"elf\""))
        assertTrue(triageJson.contains("\"arch\":\"arm64\""))

        val apk = temp.newFile("scan.apk")
        ZipOutputStream(apk.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write("payload SetWindowsHookEx test".toByteArray(Charsets.US_ASCII))
            zos.closeEntry()
        }
        val scanJson = NativeBridge.scanPatternsJson(apk.absolutePath, listOf("setwindowshookex", "absent_marker"))
        assertNotNull(scanJson)
        assertTrue(scanJson!!.contains("\"ok\":true"))
        assertTrue(scanJson.contains("\"total_matches\":1"))

        val ops = NativeBridge.executedNativeOperations()
        assertTrue(ops.containsAll(setOf("entropy", "triage", "pattern_scan")))
    }

    @Test
    fun `native godot pck gdc res media and strings engines execute end to end`() {
        fun buildPckV2(entries: List<Pair<String, ByteArray>>): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            fun u32(v: Int) = out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
            fun u64(v: Long) = out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array())
            out.write("GDPC".toByteArray(Charsets.US_ASCII))
            u32(2); u32(4); u32(3); u32(0); u32(0)
            val basePos = out.size()
            u64(0L)
            out.write(ByteArray(64))
            u32(entries.size)
            var rel = 0L
            for ((path, data) in entries) {
                val pb = path.toByteArray(Charsets.UTF_8)
                val pad = (pb.size + 3) and 3.inv()
                u32(pad); out.write(pb)
                if (pad > pb.size) out.write(ByteArray(pad - pb.size))
                u64(rel); u64(data.size.toLong())
                out.write(ByteArray(16) { 0x11 })
                u32(0)
                rel += data.size.toLong()
            }
            val base = out.size().toLong()
            for ((_, data) in entries) out.write(data)
            val arr = out.toByteArray()
            ByteBuffer.wrap(arr, basePos, 8).order(ByteOrder.LITTLE_ENDIAN).putLong(base)
            return arr
        }

        val gdcBytes = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .put("GDSC".toByteArray(Charsets.US_ASCII))
            .putInt(101)
            .putInt(1024)
            .array() + "\u0000save_manager\u0000unlock_chapter\u0000res://scenes/main.tscn\u0000"
            .toByteArray(Charsets.US_ASCII)
        val pckFile = temp.newFile("demo.pck").apply {
            writeBytes(buildPckV2(listOf("res://scripts/save_manager.gdc" to gdcBytes)))
        }
        val pckJson = NativeBridge.inspectGodotPckJson(pckFile.absolutePath, 100)
        assertNotNull(pckJson)
        assertTrue(pckJson!!.contains("\"ok\":true"))
        assertTrue(pckJson.contains("\"gdc_count\":1"))

        val singleOut = java.io.File(temp.root, "single_save_manager.gdc")
        assertEquals(
            true,
            NativeBridge.extractGodotPckEntry(pckFile.absolutePath, "res://scripts/save_manager.gdc", singleOut.absolutePath)
        )
        assertTrue(singleOut.exists() && singleOut.length() == gdcBytes.size.toLong())

        val batchDir = temp.newFolder("pck_batch")
        val batchJson = NativeBridge.extractGodotPckBatchJson(pckFile.absolutePath, batchDir.absolutePath, "scripts/", 10)
        assertNotNull(batchJson)
        assertTrue(batchJson!!.contains("\"extracted_count\":1"))

        val gdcJson = NativeBridge.inspectGodotGdcJson(singleOut.absolutePath)
        assertNotNull(gdcJson)
        assertTrue(gdcJson!!.contains("\"is_godot4\":true"))
        assertTrue(gdcJson.contains("unlock_chapter"))

        val rsrc = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            .put("RSRC".toByteArray(Charsets.US_ASCII))
            .putInt(0).putInt(0).putInt(4).putInt(3).putInt(5)
            .array() + byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0)
        val resFile = temp.newFile("icon.ctex").apply { writeBytes(rsrc) }
        val resJson = NativeBridge.inspectGodotResJson(resFile.absolutePath)
        assertNotNull(resJson)
        assertTrue(resJson!!.contains("\"ok\":true"))
        assertTrue(resJson.contains("\"format_id\":\"png\""))

        val mediaJson = NativeBridge.detectMediaSignatureJson(resFile.absolutePath)
        assertNotNull(mediaJson)
        assertTrue(mediaJson!!.contains("\"format_id\":\"godot_png\""))

        val strFile = temp.newFile("endpoints.bin").apply {
            writeBytes("hdr\u0000https://discord.com/api/webhooks/1/2\u0000res://scripts/save_manager.gdc\u000045.33.32.156\u0000".toByteArray(Charsets.US_ASCII))
        }
        val strJson = NativeBridge.extractStringsAndEndpointsJson(strFile.absolutePath, 50)
        assertNotNull(strJson)
        assertTrue(strJson!!.contains("WEBHOOK"))
        assertTrue(strJson.contains("PUBLIC_IP"))
        assertTrue(strJson.contains("save_manager.gdc"))

        val ecfgOut = java.io.ByteArrayOutputStream()
        fun ecfgU32(v: Int) = ecfgOut.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        ecfgOut.write("ECFG".toByteArray(Charsets.US_ASCII))
        ecfgU32(1)
        val k = "application/config/name".toByteArray(Charsets.UTF_8)
        ecfgU32(k.size); ecfgOut.write(k)
        val vStr = "Demo".toByteArray(Charsets.UTF_8)
        ecfgU32(8 + vStr.size)
        ecfgU32(4); ecfgU32(vStr.size); ecfgOut.write(vStr)
        val ecfgFile = temp.newFile("project.binary").apply { writeBytes(ecfgOut.toByteArray()) }
        val cfgJson = NativeBridge.decodeGodotProjectBinaryJson(ecfgFile.absolutePath)
        assertNotNull(cfgJson)
        assertTrue(cfgJson!!.contains("\"ok\":true"))
        assertTrue(cfgJson.contains("Demo"))

        val ops = NativeBridge.executedNativeOperations()
        assertTrue(
            ops.containsAll(
                setOf(
                    "godot_pck", "godot_extract", "godot_extract_batch",
                    "godot_gdc", "godot_res", "media_sig", "strings", "godot_project_binary"
                )
            )
        )
    }

    @Test
    fun `native fast zip export batch media game catalog pyc and diff engines execute end to end`() {
        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0)
        val leftApk = temp.newFile("left_fast.apk")
        ZipOutputStream(leftApk.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("res/hero.png.import"))
            zos.write(pngBytes)
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("assets/data.txt"))
            zos.write("v1".toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        val rightApk = temp.newFile("right_fast.apk")
        ZipOutputStream(rightApk.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("res/hero.png.import"))
            zos.write(pngBytes)
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("assets/data.txt"))
            zos.write("v2_updated".toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("assets/new_file.txt"))
            zos.write("hello".toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        val listJson = NativeBridge.inspectArchiveEntriesLimitJson(rightApk.absolutePath, 1000)
        assertNotNull(listJson)
        assertTrue(listJson!!.contains("\"ok\":true"))
        assertTrue(listJson.contains("\"entry_count\":3"))

        val mediaOut = temp.newFolder("native_media")
        val batchJson = NativeBridge.batchExtractMediaJson(leftApk.absolutePath, mediaOut.absolutePath, "IMAGES", 50)
        assertNotNull(batchJson)
        assertTrue(batchJson!!.contains("\"extracted_count\":1"))

        val extraTxt = temp.newFile("extra_readme.md").apply { writeText("# Exported") }
        val outZip = java.io.File(temp.root, "fast_out.zip")
        val escapedExtra = extraTxt.absolutePath.replace("\\", "\\\\")
        val manifest = """{"raw_copies":[{"src":"res/hero.png.import","dst":"Assets/hero.png"}],"extra_files":[{"dst":"README.md","file_path":"$escapedExtra"}]}"""
        val exportJson = NativeBridge.exportZipRawCopyJson(leftApk.absolutePath, outZip.absolutePath, manifest)
        assertNotNull(exportJson)
        assertTrue(exportJson!!.contains("\"raw_copied_count\":1"))
        assertTrue(exportJson.contains("\"extra_written_count\":1"))
        assertTrue(outZip.exists() && outZip.length() > 0L)

        val catalogJson = NativeBridge.catalogGameAssetsJson(leftApk.absolutePath, 500)
        assertNotNull(catalogJson)
        assertTrue(catalogJson!!.contains("\"texture_count\":1"))

        val pycHdr = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(3495).put(0x0D).put(0x0A).putInt(0).putInt(0).putInt(0).array()
        val pycFile = temp.newFile("sample.pyc").apply { writeBytes(pycHdr) }
        val pycJson = NativeBridge.inspectPythonPycJson(pycFile.absolutePath)
        assertNotNull(pycJson)
        assertTrue(pycJson!!.contains("Python 3.11"))

        val diffJson = NativeBridge.diffArchivesJson(leftApk.absolutePath, rightApk.absolutePath)
        assertNotNull(diffJson)
        assertTrue(diffJson!!.contains("\"unchanged_count\":1"))

        val ops = NativeBridge.executedNativeOperations()
        assertTrue(
            ops.containsAll(
                setOf("archive_limit", "batch_extract", "export_raw_copy", "game_assets", "python_pyc", "archive_diff")
            )
        )
    }
}
