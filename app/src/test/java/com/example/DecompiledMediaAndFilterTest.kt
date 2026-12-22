package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.core.engine.BackendType
import com.example.core.engine.ExplorerOrganizer
import com.example.core.engine.ExplorerSortMode
import com.example.core.engine.FileDateFilter
import com.example.core.engine.FileSizeFilter
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.SourceProvenance
import com.example.data.ProjectEntity
import com.example.ui.screens.CodeInspectorScreen
import com.example.ui.screens.ExplorerScreen
import com.example.ui.theme.ByteLabTheme
import com.example.ui.viewmodel.ExplorerFilter
import com.example.ui.viewmodel.InspectorState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DecompiledMediaAndFilterTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleProject(): ProjectEntity = ProjectEntity(
        projectId = "proj_test_1",
        displayName = "SampleApp.apk",
        packageName = "com.example.sample",
        versionName = "1.0",
        workspacePath = "/tmp/sample.apk",
        sha256 = "abc123",
        fileSizeBytes = 1024_000L,
        primaryLanguage = "Kotlin",
        primaryFramework = "Android Native",
        detectedFrameworksCsv = "Android Native",
        dexCount = 1,
        classCount = 10,
        kotlinClassCount = 6,
        composeClassCount = 2,
        entryCount = 20,
        assetCount = 5,
        nativeLibCount = 1,
        originalCount = 4,
        decompiledCount = 10,
        metadataCount = 4,
        generatedCount = 2,
        overallConfidence = 0.85f,
        metadataJson = "{}",
        analyzedAtMs = 1_700_000_000_000L
    )

    private fun folderNode(name: String, parent: String = "App Source"): ReconstructedNode =
        ReconstructedNode(
            projectId = "proj_test_1",
            virtualPath = if (parent.isEmpty()) name else "$parent/$name",
            rawArchivePath = null,
            displayName = name,
            parentPath = parent,
            kind = NodeKind.FOLDER,
            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
            recommendedBackend = BackendType.RAW_INFO,
            sizeBytes = 0L,
            confidence = 0.7f,
            isFrameworkGenerated = false,
            summary = "1 item"
        )

    private fun fileNode(
        name: String,
        parent: String = "res/drawable",
        sizeBytes: Long = 12_000L,
        kind: NodeKind = NodeKind.ASSET,
        rawPath: String? = "$parent/$name"
    ): ReconstructedNode = ReconstructedNode(
        projectId = "proj_test_1",
        virtualPath = if (parent.isEmpty()) name else "$parent/$name",
        rawArchivePath = rawPath,
        displayName = name,
        parentPath = parent,
        kind = kind,
        provenance = SourceProvenance.ORIGINAL_SOURCE,
        recommendedBackend = BackendType.RAW_INFO,
        sizeBytes = sizeBytes,
        confidence = 0.9f,
        isFrameworkGenerated = false
    )

    @Test
    fun obfuscatedNameDetection_flagsR8AndPreservesReadableNames() {
        assertTrue(ExplorerOrganizer.isObfuscatedPackageName("aD"))
        assertTrue(ExplorerOrganizer.isObfuscatedPackageName("aB"))
        assertTrue(ExplorerOrganizer.isObfuscatedPackageName("nJ"))
        assertTrue(ExplorerOrganizer.isObfuscatedPackageName("a"))
        assertTrue(ExplorerOrganizer.isObfuscatedPackageName("p0"))
        assertTrue(ExplorerOrganizer.isObfuscatedPackageName("C0012a"))
        assertTrue(ExplorerOrganizer.isObfuscatedClassName("aD.java"))
        assertTrue(ExplorerOrganizer.isObfuscatedClassName("AbstractC0123b.java"))

        assertFalse(ExplorerOrganizer.isObfuscatedPackageName("com"))
        assertFalse(ExplorerOrganizer.isObfuscatedPackageName("androidx"))
        assertFalse(ExplorerOrganizer.isObfuscatedPackageName("kotlin"))
        assertFalse(ExplorerOrganizer.isObfuscatedPackageName("res"))
        assertFalse(ExplorerOrganizer.isObfuscatedPackageName("lib"))
        assertFalse(ExplorerOrganizer.isObfuscatedPackageName("ui"))
        assertFalse(ExplorerOrganizer.isObfuscatedPackageName("io"))
        assertFalse(ExplorerOrganizer.isObfuscatedPackageName("drawable-hdpi"))
        assertFalse(ExplorerOrganizer.isObfuscatedPackageName("values-en"))
        assertFalse(ExplorerOrganizer.isObfuscatedClassName("MainActivity.kt.meta"))
    }

    @Test
    fun organizeNodes_groupsObfuscatedFoldersAndExpandsOnDrillDown() {
        val nodes = listOf(
            folderNode("com"),
            folderNode("androidx"),
            folderNode("aD"),
            folderNode("aB"),
            folderNode("nJ"),
            fileNode("MainActivity.kt.meta", parent = "App Source", sizeBytes = 4096L, kind = NodeKind.DEX_CLASS)
        )

        val grouped = ExplorerOrganizer.organizeNodes(
            nodes = nodes,
            projectId = "proj_test_1",
            currentFolderPath = "App Source",
            groupObfuscated = true
        )
        assertEquals(3, grouped.obfuscatedFolderCount)
        assertNotNull(grouped.obfuscatedGroupVirtualPath)
        assertTrue(grouped.visibleNodes.any { it.displayName == "Obfuscated Packages (3)" })
        assertTrue(grouped.visibleNodes.any { it.displayName == "androidx" })
        assertTrue(grouped.visibleNodes.any { it.displayName == "com" })
        assertFalse(grouped.visibleNodes.any { it.displayName == "aD" })

        val expanded = ExplorerOrganizer.organizeNodes(
            nodes = nodes,
            projectId = "proj_test_1",
            currentFolderPath = "App Source",
            groupObfuscated = true,
            viewingObfuscatedGroup = true
        )
        assertEquals(listOf("aB", "aD", "nJ"), expanded.visibleNodes.map { it.displayName })
    }

    @Test
    fun organizeNodes_filtersBySizeDateAndSortsAccurately() {
        val now = 1_750_000_000_000L
        val dayMs = 24L * 60L * 60L * 1000L
        val smallRecent = fileNode("icon.png", sizeBytes = 2_000L)
        val mediumWeek = fileNode("banner.jpg", sizeBytes = 100_000L)
        val largeOld = fileNode("video.mp4", sizeBytes = 2_000_000L)
        val noTimestamp = fileNode("mystery.bin", sizeBytes = 50_000L)
        val timestamps = mapOf(
            smallRecent.rawArchivePath!! to now - 2_000L,
            mediumWeek.rawArchivePath!! to now - 3 * dayMs,
            largeOld.rawArchivePath!! to now - 45 * dayMs
        )
        val all = listOf(smallRecent, mediumWeek, largeOld, noTimestamp, folderNode("misc"))

        // Size filter excludes folders and non-matching sizes
        val mediumOnly = ExplorerOrganizer.organizeNodes(
            nodes = all,
            projectId = "proj_test_1",
            currentFolderPath = "",
            sizeFilter = FileSizeFilter.MEDIUM_10KB_500KB,
            entryTimestampsMs = timestamps,
            nowMs = now
        )
        assertEquals(listOf("banner.jpg", "mystery.bin"), mediumOnly.visibleNodes.map { it.displayName })

        // Date filter excludes old and missing timestamps honestly
        val last7Days = ExplorerOrganizer.organizeNodes(
            nodes = all,
            projectId = "proj_test_1",
            currentFolderPath = "",
            dateFilter = FileDateFilter.LAST_7_DAYS,
            entryTimestampsMs = timestamps,
            nowMs = now
        )
        assertEquals(listOf("banner.jpg", "icon.png"), last7Days.visibleNodes.map { it.displayName })

        // Flat files + size descending
        val bySizeDesc = ExplorerOrganizer.organizeNodes(
            nodes = all,
            projectId = "proj_test_1",
            currentFolderPath = "",
            sortMode = ExplorerSortMode.SIZE_DESC,
            flatFilesMode = true,
            entryTimestampsMs = timestamps,
            nowMs = now
        )
        assertEquals(listOf("video.mp4", "banner.jpg", "mystery.bin", "icon.png"), bySizeDesc.visibleNodes.map { it.displayName })

        // Date newest first
        val byDateDesc = ExplorerOrganizer.organizeNodes(
            nodes = all,
            projectId = "proj_test_1",
            currentFolderPath = "",
            sortMode = ExplorerSortMode.DATE_DESC,
            flatFilesMode = true,
            entryTimestampsMs = timestamps,
            nowMs = now
        )
        assertEquals(listOf("icon.png", "banner.jpg", "video.mp4", "mystery.bin"), byDateDesc.visibleNodes.map { it.displayName })
    }

    @Test
    fun extractArchiveEntryToCache_extractsPngAndReadsTimestamps() {
        val tempRoot = Files.createTempDirectory("bytelab_media_test").toFile()
        try {
            val zipFile = File(tempRoot, "sample.apk")
            val pngBytes = byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
            )
            val entryTime = 1_720_000_000_000L
            ZipOutputStream(zipFile.outputStream()).use { zos ->
                val e = ZipEntry("res/drawable/logo.png").apply { time = entryTime }
                zos.putNextEntry(e)
                zos.write(pngBytes)
                zos.closeEntry()
            }

            val tsMap = ExplorerOrganizer.readZipEntryTimestamps(zipFile)
            assertTrue(tsMap.containsKey("res/drawable/logo.png"))

            val cacheDir = File(tempRoot, "cache")
            val extracted = ExplorerOrganizer.extractArchiveEntryToCache(
                cacheDir = cacheDir,
                projectId = "proj1",
                archiveFile = zipFile,
                rawArchivePath = "res/drawable/logo.png",
                displayName = "logo.png"
            )
            assertNotNull(extracted)
            assertTrue(extracted!!.exists())
            assertEquals(pngBytes.size.toLong(), extracted.length())
            assertTrue(extracted.readBytes().contentEquals(pngBytes))
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun nodeClassification_identifiesImagesAudioVideoAndCode() {
        assertTrue(ExplorerOrganizer.isImageNode(fileNode("ic_launcher.png")))
        assertTrue(ExplorerOrganizer.isImageNode(fileNode("photo.webp")))
        assertTrue(ExplorerOrganizer.isAudioNode(fileNode("click.mp3")))
        assertTrue(ExplorerOrganizer.isVideoNode(fileNode("intro.mp4")))
        assertTrue(ExplorerOrganizer.isMediaNode(fileNode("intro.mp4")))
        assertFalse(ExplorerOrganizer.isMediaNode(fileNode("ic_launcher.png")))
        assertTrue(ExplorerOrganizer.isCodeNode(fileNode("Main.java", kind = NodeKind.DEX_CLASS)))
    }

    @Test
    fun explorerScreen_groupsObfuscatedFoldersAndOpensSortFilterSheet() {
        val nodes = listOf(
            folderNode("com"),
            folderNode("aD"),
            folderNode("aB"),
            folderNode("nJ")
        )
        var groupEnabled = true

        composeRule.setContent {
            ByteLabTheme {
                ExplorerScreen(
                    activeProject = sampleProject(),
                    currentFolderPath = "App Source",
                    activeFilter = ExplorerFilter.ALL,
                    nodes = nodes,
                    isLoading = false,
                    isExporting = false,
                    exportProgressText = "",
                    fileSizeUnit = "AUTO",
                    groupObfuscated = groupEnabled,
                    onFilterSelected = {},
                    onFolderClick = {},
                    onNavigateUp = { false },
                    onBackHome = {},
                    onFileClick = {},
                    onExportZipClick = {},
                    onOpenSearch = {},
                    onOpenSettings = {},
                    onOpenCorpusMemory = {},
                    onGroupObfuscatedChanged = { groupEnabled = it }
                )
            }
        }

        composeRule.onNodeWithTag("node_row_obfuscated_group").assertIsDisplayed()
        composeRule.onNodeWithText("Obfuscated Packages (3)").assertIsDisplayed()
        composeRule.onNodeWithTag("explorer_sort_filter_button").performClick()
        composeRule.onNodeWithTag("explorer_filter_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("explorer_size_medium_10kb_500kb").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("explorer_date_last_7_days").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("explorer_switch_flat_files").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun codeInspectorScreen_rendersImageToggleAndCodeReadabilityTools() {
        val tempFile = Files.createTempFile("bytelab_preview", ".png").toFile()
        tempFile.writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        try {
            val imgNode = fileNode("logo.png", sizeBytes = tempFile.length())
            val output = ReconstructionOutput(
                backend = BackendType.RAW_INFO,
                title = "logo.png",
                virtualPath = imgNode.virtualPath,
                content = "89 50 4E 47 0D 0A 1A 0A",
                provenance = SourceProvenance.ORIGINAL_SOURCE,
                confidence = 1f
            )
            composeRule.setContent {
                ByteLabTheme {
                    CodeInspectorScreen(
                        state = InspectorState(
                            isLoading = false,
                            node = imgNode,
                            output = output,
                            activeBackend = BackendType.RAW_INFO,
                            extractedMediaFile = tempFile,
                            isImagePreview = true,
                            imageWidthPx = 64,
                            imageHeightPx = 64
                        ),
                        onSelectBackend = {},
                        onBack = {},
                        onCopiedMessage = {}
                    )
                }
            }

            composeRule.onNodeWithTag("inspector_mode_image").assertIsDisplayed()
            composeRule.onNodeWithTag("inspector_mode_hex").assertIsDisplayed()
            composeRule.onNodeWithTag("inspector_checkerboard_toggle").assertIsDisplayed()
            composeRule.onNodeWithTag("inspector_rotate_button").assertIsDisplayed()

            // Switch to Raw / Hex to verify readability toolbar and find bar
            composeRule.onNodeWithTag("inspector_mode_hex").performClick()
            composeRule.onNodeWithTag("inspector_wrap_toggle").assertIsDisplayed()
            composeRule.onNodeWithTag("inspector_font_plus").performClick()
            composeRule.onNodeWithTag("inspector_find_toggle").performClick()
            composeRule.onNodeWithTag("inspector_find_input").performTextInput("89 50")
            composeRule.onNodeWithText("1/1").assertIsDisplayed()
        } finally {
            tempFile.delete()
        }
    }
}
