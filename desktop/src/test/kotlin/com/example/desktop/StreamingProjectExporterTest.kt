package com.example.desktop

import com.example.core.engine.BackendType
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import com.example.core.engine.StreamingProjectExporter
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingProjectExporterTest {

    private fun node(
        virtualPath: String,
        kind: NodeKind = NodeKind.DEX_CLASS,
        provenance: SourceProvenance = SourceProvenance.DECOMPILED_REPRESENTATION,
        backend: BackendType = BackendType.JAVA,
        isFramework: Boolean = false
    ): ReconstructedNode = ReconstructedNode(
        projectId = "cx",
        virtualPath = virtualPath,
        rawArchivePath = "classes.dex",
        displayName = virtualPath.substringAfterLast('/'),
        parentPath = virtualPath.substringBeforeLast('/', ""),
        kind = kind,
        provenance = provenance,
        recommendedBackend = backend,
        sizeBytes = 512L,
        confidence = 0.85f,
        isFrameworkGenerated = isFramework
    )

    @Test
    fun resolveExportPathNeverLeavesSmaliInsideJavaOrKotlinFiles() {
        val smaliOutput = ReconstructionOutput(
            backend = BackendType.SMALI,
            title = "MainActivity.smali",
            virtualPath = "App Source/com/example/MainActivity.java",
            content = "# ByteLab SmaliBackend — Dalvik bytecode disassembly (baksmali 3.0.10)\n.class public LMainActivity;",
            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
            confidence = 0.96f
        )
        assertEquals(
            "App Source/com/example/MainActivity.smali",
            StreamingProjectExporter.resolveExportPath("App Source/com/example/MainActivity.java", smaliOutput)
        )
        assertEquals(
            "App Source/com/example/MainKt.smali",
            StreamingProjectExporter.resolveExportPath("App Source/com/example/MainKt.kt.meta", smaliOutput)
        )

        // Even if backend tag is wrongly JAVA, Smali header still forces .smali extension
        val mislabeledSmali = smaliOutput.copy(backend = BackendType.JAVA)
        assertEquals(
            "App Source/ax/a/a.smali",
            StreamingProjectExporter.resolveExportPath("App Source/ax/a/a.java", mislabeledSmali)
        )

        // Normal Java output keeps .java extension
        val javaOutput = smaliOutput.copy(
            backend = BackendType.JAVA,
            title = "MainActivity.java",
            content = "// ByteLab JavaBackend\npublic class MainActivity {}"
        )
        assertEquals(
            "App Source/com/example/MainActivity.java",
            StreamingProjectExporter.resolveExportPath("App Source/com/example/MainActivity.java", javaOutput)
        )
    }

    @Test
    fun exportPrioritizesAppPackageOverObfuscatedShortPackagesAndReportsTruncation() = runBlocking {
        val exporter = StreamingProjectExporter(StreamingArchiveReader())
        val meta = """{"packageName":"com.alphainventor.filemanager","versionName":"2.8.3"}"""
        val nodes = listOf(
            node("App Source/ax/a/a.java"),
            node("App Source/ax/a/b.java"),
            node("Libraries & Framework/androidx/core/ViewCompat.java", isFramework = true),
            node("App Source/com/alphainventor/filemanager/MainActivity.java"),
            node("App Source/org/apache/commons/IOUtils.java"),
            node("res/values/strings.xml", kind = NodeKind.RESOURCE_XML, provenance = SourceProvenance.ORIGINAL_SOURCE, backend = BackendType.RAW_INFO),
            node("AndroidManifest.xml", kind = NodeKind.MANIFEST, provenance = SourceProvenance.DECOMPILED_REPRESENTATION, backend = BackendType.RAW_INFO)
        )

        val baos = ByteArrayOutputStream()
        val summary = exporter.exportProjectZip(
            sourceFile = File("nonexistent.apk"),
            projectName = "CX Test",
            nodes = nodes,
            metadataJson = meta,
            outputStream = baos,
            renderNodeContent = { n ->
                when (n.virtualPath) {
                    "App Source/ax/a/a.java" -> ReconstructionOutput(
                        backend = BackendType.SMALI,
                        title = "a.smali",
                        virtualPath = n.virtualPath,
                        content = "# ByteLab SmaliBackend — Dalvik bytecode disassembly\n.class Lax/a/a;",
                        provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                        confidence = 0.9f
                    )
                    else -> ReconstructionOutput(
                        backend = n.recommendedBackend,
                        title = n.displayName,
                        virtualPath = n.virtualPath,
                        content = "// Decompiled ${n.displayName}",
                        provenance = n.provenance,
                        confidence = 0.85f
                    )
                }
            },
            onProgress = { _, _, _ -> },
            maxEntries = 4
        )

        assertTrue(summary.wasTruncated)
        assertEquals(7, summary.totalCandidates)
        assertEquals(6, summary.exportedFiles) // 2 metadata + 4 prioritized entries

        val entries = LinkedHashMap<String, String>()
        ZipInputStream(baos.toByteArray().inputStream()).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                entries[e.name] = zis.readBytes().toString(Charsets.UTF_8)
                zis.closeEntry()
            }
        }

        // Manifest, original resource, app package, and named package beat ax/a/* and androidx/*
        assertNotNull(entries["AndroidManifest.xml"])
        assertNotNull(entries["res/values/strings.xml"])
        assertNotNull(entries["App Source/com/alphainventor/filemanager/MainActivity.java"])
        assertNotNull(entries["App Source/org/apache/commons/IOUtils.java"])
        assertNull(entries["App Source/ax/a/a.java"])
        assertNull(entries["Libraries & Framework/androidx/core/ViewCompat.java"])

        val report = entries["BYTELAB_RECONSTRUCTION_REPORT.md"].orEmpty()
        assertTrue(report.contains("Exported **4** of **7**"))
        assertTrue(report.contains("prioritized ahead of obfuscated short packages"))

        // Second pass with full cap verifies Smali output is rewritten to .smali
        val fullBaos = ByteArrayOutputStream()
        val fullSummary = exporter.exportProjectZip(
            sourceFile = File("nonexistent.apk"),
            projectName = "CX Full",
            nodes = nodes,
            metadataJson = meta,
            outputStream = fullBaos,
            renderNodeContent = { n ->
                if (n.virtualPath == "App Source/ax/a/a.java") {
                    ReconstructionOutput(
                        backend = BackendType.SMALI,
                        title = "a.smali",
                        virtualPath = n.virtualPath,
                        content = "# ByteLab SmaliBackend — Dalvik bytecode disassembly\n.class Lax/a/a;",
                        provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                        confidence = 0.9f
                    )
                } else {
                    ReconstructionOutput(
                        backend = n.recommendedBackend,
                        title = n.displayName,
                        virtualPath = n.virtualPath,
                        content = "// Decompiled ${n.displayName}",
                        provenance = n.provenance,
                        confidence = 0.85f
                    )
                }
            },
            onProgress = { _, _, _ -> },
            maxEntries = 100
        )
        assertFalse(fullSummary.wasTruncated)

        val fullEntries = HashSet<String>()
        ZipInputStream(fullBaos.toByteArray().inputStream()).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                fullEntries.add(e.name)
                zis.closeEntry()
            }
        }
        assertTrue("App Source/ax/a/a.smali" in fullEntries)
        assertFalse("App Source/ax/a/a.java" in fullEntries)
    }
}
