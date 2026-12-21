package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.engine.ArchiveEntryMeta
import com.example.core.engine.BackendType
import com.example.core.engine.CacheManager
import com.example.core.engine.DexIndexSummary
import com.example.core.engine.FrameworkDetector
import com.example.core.engine.LanguageDetector
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReferenceCorpusManager
import com.example.core.engine.SourceMetadataAnalyzer
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import com.example.core.engine.backends.NativeCppBackend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ByteLabEngineTest {

    @Test
    fun `app name matches ByteLab`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("ByteLab", context.getString(R.string.app_name))
    }

    @Test
    fun `archive path sanitizer blocks traversal and null bytes`() {
        val reader = StreamingArchiveReader()
        assertNull(reader.sanitizeZipPath("../../etc/passwd"))
        assertNull(reader.sanitizeZipPath("foo/bar\u0000.dex"))
        assertEquals("classes.dex", reader.sanitizeZipPath("/classes.dex"))
        assertEquals("res/values/strings.xml", reader.sanitizeZipPath("res\\values\\strings.xml"))
    }

    @Test
    fun `cache manager enforces bounded trim and eviction`() {
        val cache = CacheManager(spillDir = null)
        val payload = "A".repeat(4096)
        repeat(10) { idx -> cache.putCode("key_$idx", payload) }
        val before = cache.totalUsedKb()
        assertTrue(before > 0)
        cache.trimToFraction(0.2f)
        assertTrue(cache.totalUsedKb() < before)
        cache.clearAll()
        assertEquals(0, cache.totalUsedKb())
    }

    @Test
    fun `elf parser detects ARM64 shared library with JNI_OnLoad`() {
        val buf = ByteArray(256)
        buf[0] = 0x7F
        buf[1] = 'E'.code.toByte()
        buf[2] = 'L'.code.toByte()
        buf[3] = 'F'.code.toByte()
        buf[4] = 2 // ELF64
        buf[5] = 1 // Little endian
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
        bb.putShort(16, 3)   // ET_DYN
        bb.putShort(18, 183) // EM_AARCH64
        val symBytes = "liblog.so\u0000JNI_OnLoad\u0000Java_com_test_Bridge_init\u0000.text\u0000".toByteArray(Charsets.US_ASCII)
        System.arraycopy(symBytes, 0, buf, 80, symBytes.size)

        val backend = NativeCppBackend(StreamingArchiveReader())
        val info = backend.inspectElf(buf)
        assertNotNull(info)
        assertEquals("ARM64 (AArch64)", info?.architecture)
        assertEquals("ELF64", info?.elfClass)
        assertTrue(info?.neededLibraries?.contains("liblog.so") == true)
        assertTrue(info?.jniEntrypoints?.contains("JNI_OnLoad") == true)
    }

    @Test
    fun `framework detector distinguishes Unity IL2CPP from Mono and detects Compose`() {
        val corpus = ReferenceCorpusManager(null)
        val meta = SourceMetadataAnalyzer()
        val fw = FrameworkDetector(corpus)

        val il2CppEntries = listOf(
            ArchiveEntryMeta("lib/arm64-v8a/libil2cpp.so", 10, 20, 0, 8, false),
            ArchiveEntryMeta("assets/bin/Data/Managed/Metadata/global-metadata.dat", 10, 20, 0, 8, false)
        )
        val il2CppRes = fw.detect(meta.summarizeArchive(il2CppEntries), emptyList(), emptyList())
        assertEquals("Unity (IL2CPP)", il2CppRes.primaryFramework)
        assertEquals(true, il2CppRes.isIl2Cpp)

        val monoEntries = listOf(
            ArchiveEntryMeta("lib/arm64-v8a/libmonobdwgc-2.0.so", 10, 20, 0, 8, false),
            ArchiveEntryMeta("assets/bin/Data/Managed/Assembly-CSharp.dll", 10, 20, 0, 8, false)
        )
        val monoRes = fw.detect(meta.summarizeArchive(monoEntries), emptyList(), emptyList())
        assertEquals("Unity (Mono)", monoRes.primaryFramework)
        assertEquals(false, monoRes.isIl2Cpp)

        val composeSummary = listOf(DexIndexSummary("classes.dex", "039", 1000, 100, 50, 20, 10, 40, 25, 22, 12))
        val composeRes = fw.detect(meta.summarizeArchive(listOf(ArchiveEntryMeta("AndroidManifest.xml", 10, 20, 0, 8, false))), composeSummary, listOf("androidx/compose/runtime/Composable"))
        assertEquals("Jetpack Compose", composeRes.primaryFramework)
    }

    @Test
    fun `language detector identifies Flutter Dart AOT and React Native Hermes`() {
        val meta = SourceMetadataAnalyzer()
        val lang = LanguageDetector()

        val flutterEntries = listOf(
            ArchiveEntryMeta("lib/arm64-v8a/libflutter.so", 10, 20, 0, 8, false),
            ArchiveEntryMeta("lib/arm64-v8a/libapp.so", 10, 20, 0, 8, false)
        )
        val flutterLang = lang.detect(meta.summarizeArchive(flutterEntries), emptyList(), emptyList())
        assertEquals("Dart (AOT)", flutterLang.primaryLanguage)

        val rnEntries = listOf(
            ArchiveEntryMeta("lib/arm64-v8a/libhermes.so", 10, 20, 0, 8, false),
            ArchiveEntryMeta("assets/index.android.bundle", 10, 20, 0, 8, false)
        )
        val rnLang = lang.detect(meta.summarizeArchive(rnEntries), emptyList(), emptyList())
        assertEquals("JavaScript / TypeScript", rnLang.primaryLanguage)
    }

    @Test
    fun `reference corpus loads bundled index and validates project`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mgr = ReferenceCorpusManager(context)
        val index = mgr.loadCorpusIfNeeded()
        assertEquals(8, index.templates.size)
        assertTrue(index.backendCapabilities.size >= 8)

        val sampleNodes = listOf(
            ReconstructedNode("p1", "app/src/main/AndroidManifest.xml", "AndroidManifest.xml", "AndroidManifest.xml", "app/src/main", NodeKind.MANIFEST, SourceProvenance.DECOMPILED_REPRESENTATION, BackendType.RAW_INFO, 120L, 0.9f, false),
            ReconstructedNode("p1", "app/src/main/kotlin_reconstructed/com/a/Main.kt.meta", "classes.dex", "Main.kt.meta", "app/src/main/kotlin_reconstructed/com/a", NodeKind.DEX_CLASS, SourceProvenance.RECONSTRUCTED_METADATA, BackendType.KOTLIN, 500L, 0.85f, false),
            ReconstructedNode("p1", "app/src/main/res/values/strings.xml", "res/values/strings.xml", "strings.xml", "app/src/main/res/values", NodeKind.RESOURCE_XML, SourceProvenance.DECOMPILED_REPRESENTATION, BackendType.RAW_INFO, 200L, 0.88f, false)
        )
        val report = mgr.validateProject("p1", "Jetpack Compose", sampleNodes, dexClassCount = 12)
        assertEquals("jetpack-compose", report.matchedTemplateId)
        assertTrue(report.overallScore > 0.7f)
    }
}
