package com.example.desktop

import android.content.Context
import com.example.core.engine.BackendType
import com.example.core.engine.CacheManager
import com.example.core.engine.ExplorerOrganizer
import com.example.core.engine.ExplorerSortMode
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReferenceCorpusManager
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceProvenance
import com.example.core.engine.SourceReconstructionEngine
import com.example.core.engine.WorkspacePaths
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO

class DesktopEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun desktopContextAndEngineAnalyzeZipWithPythonAndImage() = runTest {
        val dataDir = tempFolder.newFolder("app_data")
        val ctx = Context(dataDir)
        val cacheManager = CacheManager(WorkspacePaths.spillCacheDir(ctx.cacheDir))
        val resourceManager = ResourceManager(ctx, cacheManager)
        val corpusManager = ReferenceCorpusManager(ctx)
        val engine = SourceReconstructionEngine(
            context = ctx,
            cacheManager = cacheManager,
            resourceManager = resourceManager,
            corpusManager = corpusManager
        )

        val corpus = corpusManager.loadCorpusIfNeeded()
        assertTrue("Reference corpus should load cleanly on desktop", corpus.fingerprints.isNotEmpty())

        // Create a sample ZIP containing Python code, JSON asset, and a valid 4x4 PNG image
        val sampleArchive = tempFolder.newFile("sample_desktop_bundle.zip")
        val imgBytes = ByteArrayOutputStream().use { baos ->
            val img = BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB)
            ImageIO.write(img, "png", baos)
            baos.toByteArray()
        }
        ZipOutputStream(sampleArchive.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("scripts/main.py"))
            zos.write("def greet(name):\n    return f'Hello {name}'\n".toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("assets/icon.png"))
            zos.write(imgBytes)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("assets/config.json"))
            zos.write("""{"app":"ByteLabTest","version":1}""".toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        val projectDir = File(WorkspacePaths.workspacesDir(ctx.filesDir), "test_proj").apply { mkdirs() }
        val bundle = engine.analyzeLocalFile(
            projectId = "test_proj",
            displayName = sampleArchive.name,
            localFile = sampleArchive,
            projectDir = projectDir
        )

        assertTrue("Should produce tree nodes", bundle.nodes.isNotEmpty())
        val pyNode = bundle.nodes.firstOrNull { it.displayName == "main.py" }
        assertNotNull("Expected main.py node", pyNode)

        val out = engine.backendManager.reconstructNode(
            workspaceArchive = sampleArchive,
            tempDexDir = File(projectDir, "dex_cache"),
            node = pyNode!!,
            classSummary = null,
            requestedBackend = null,
            projectMetaJson = bundle.metadataJson
        )
        assertTrue("Python output should contain source function", out.content.contains("def greet"))
        assertEquals(SourceProvenance.ORIGINAL_SOURCE, out.provenance)

        val imgNode = bundle.nodes.firstOrNull { it.displayName == "icon.png" }
        assertNotNull("Expected icon.png node", imgNode)
        assertTrue("ExplorerOrganizer should classify icon.png as image", ExplorerOrganizer.isImageNode(imgNode!!))

        val extractedImg = ExplorerOrganizer.extractArchiveEntryToCache(
            cacheDir = ctx.cacheDir,
            projectId = bundle.projectId,
            archiveFile = sampleArchive,
            rawArchivePath = imgNode.rawArchivePath!!,
            displayName = imgNode.displayName
        )
        assertNotNull("Extracted image cache file should exist", extractedImg)
        assertNotNull("Extracted PNG should decode cleanly", ImageIO.read(extractedImg!!))

        val exportZip = tempFolder.newFile("exported_project.zip")
        val summary = exportZip.outputStream().use { os ->
            engine.exporter.exportProjectZip(
                sourceFile = sampleArchive,
                projectName = bundle.displayName,
                nodes = bundle.nodes,
                metadataJson = bundle.metadataJson,
                outputStream = os,
                renderNodeContent = { n ->
                    engine.backendManager.reconstructNode(
                        workspaceArchive = sampleArchive,
                        tempDexDir = File(projectDir, "dex_cache"),
                        node = n,
                        classSummary = null,
                        requestedBackend = null,
                        projectMetaJson = bundle.metadataJson
                    )
                },
                onProgress = { _, _, _ -> }
            )
        }
        assertTrue("Export should include files", summary.exportedFiles >= 3)
        ZipFile(exportZip).use { zf ->
            assertNotNull(zf.getEntry("BYTELAB_RECONSTRUCTION_REPORT.md"))
            assertNotNull(zf.getEntry("bytelab_metadata.json"))
        }
    }

    @Test
    fun explorerOrganizerGroupsObfuscatedFoldersOnDesktop() {
        val nodes = listOf("aD", "aB", "nJ", "utils").map { name ->
            ReconstructedNode(
                projectId = "p1",
                virtualPath = "App Source/$name",
                rawArchivePath = null,
                displayName = name,
                parentPath = "App Source",
                kind = NodeKind.FOLDER,
                provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                recommendedBackend = BackendType.RAW_INFO,
                sizeBytes = 100L,
                confidence = 0.8f,
                isFrameworkGenerated = false
            )
        }

        val result = ExplorerOrganizer.organizeNodes(
            nodes = nodes,
            projectId = "p1",
            currentFolderPath = "App Source",
            sortMode = ExplorerSortMode.NAME_ASC,
            groupObfuscated = true
        )

        assertEquals(3, result.obfuscatedFolderCount)
        assertTrue(result.visibleNodes.any { it.displayName == "utils" })
        assertTrue(result.visibleNodes.any { ExplorerOrganizer.isObfuscatedGroupVirtualPath(it.virtualPath) })
    }
}
