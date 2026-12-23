package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.core.engine.ClipboardOp
import com.example.core.engine.DeviceDirectoryListing
import com.example.core.engine.DeviceFileBrowser
import com.example.core.engine.DeviceFileEntry
import com.example.core.engine.DeviceFileTools
import com.example.core.engine.FileClipboard
import com.example.core.engine.LibrarySection
import com.example.core.engine.StorageAnalysisReport
import com.example.core.engine.StorageCategoryStat
import com.example.ui.screens.DeviceFileExplorerScreen
import com.example.ui.screens.StorageAnalyzerScreen
import com.example.ui.theme.ByteLabTheme
import com.example.ui.viewmodel.DeviceBrowseMode
import com.example.ui.viewmodel.DeviceBrowserUiState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CxFileExplorerUpgradeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var ctx: Context
    private lateinit var tempDir: File

    @Before
    fun setup() {
        ctx = ApplicationProvider.getApplicationContext()
        tempDir = File(ctx.cacheDir, "bytelab_cx_upgrade_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun teardown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun mediaClassificationMimeTypesAndDurationsAreAccurate() {
        assertTrue(DeviceFileTools.isAudioFile("track.mp3"))
        assertTrue(DeviceFileTools.isAudioFile("song.FLAC"))
        assertTrue(DeviceFileTools.isVideoFile("clip.mp4"))
        assertTrue(DeviceFileTools.isVideoFile("movie.mkv"))
        assertTrue(DeviceFileTools.isImageFile("photo.jpg"))
        assertTrue(DeviceFileTools.isImageFile("icon.webp"))
        assertFalse(DeviceFileTools.isMediaFile("app.apk"))

        assertEquals("audio/mpeg", DeviceFileTools.mimeTypeFor("track.mp3"))
        assertEquals("video/mp4", DeviceFileTools.mimeTypeFor("clip.mp4"))
        assertEquals("image/png", DeviceFileTools.mimeTypeFor("shot.png"))
        assertEquals("3:05", DeviceFileTools.formatDurationMs(185_000L))
        assertEquals("1:02:03", DeviceFileTools.formatDurationMs(3_723_000L))
    }

    @Test
    fun copyMoveCompressAndBookmarksWorkEndToEnd() {
        val srcDir = File(tempDir, "src").apply { mkdirs() }
        val dstDir = File(tempDir, "dst").apply { mkdirs() }
        val mp3 = File(srcDir, "beat.mp3").apply { writeBytes(byteArrayOf(0x49, 0x44, 0x33, 3, 0, 0, 0)) }
        val txt = File(srcDir, "notes.txt").apply { writeText("hello cx explorer") }

        val copied = DeviceFileTools.copyLocalRecursive(mp3, dstDir).getOrThrow()
        assertTrue(copied.exists())
        assertEquals(mp3.readBytes().size, copied.readBytes().size)

        // Second copy must not overwrite; gets " (1)" suffix
        val copied2 = DeviceFileTools.copyLocalRecursive(mp3, dstDir).getOrThrow()
        assertTrue(copied2.name.contains("(1)"))

        // Move txt into dstDir
        val moved = DeviceFileTools.moveLocalEntry(txt, dstDir).getOrThrow()
        assertTrue(moved.exists())
        assertFalse(txt.exists())

        // Compress into ZIP
        val entries = listOf(
            DeviceFileEntry("1", copied.name, false, copied.length(), 0L, "mp3", localPath = copied.absolutePath),
            DeviceFileEntry("2", moved.name, false, moved.length(), 0L, "txt", localPath = moved.absolutePath)
        )
        val outZip = File(tempDir, "bundle.zip")
        val count = DeviceFileTools.compressEntriesToZip(ctx, entries, outZip).getOrThrow()
        assertEquals(2, count)
        ZipFile(outZip).use { zf ->
            assertNotNull(zf.getEntry(copied.name))
            assertNotNull(zf.getEntry(moved.name))
        }

        // Bookmarks toggle
        val browser = DeviceFileBrowser(ctx)
        assertTrue(browser.toggleBookmark(dstDir.absolutePath, "Destination"))
        assertTrue(browser.loadBookmarks().any { it.path == dstDir.absolutePath })
        assertFalse(browser.toggleBookmark(dstDir.absolutePath, "Destination"))
        assertFalse(browser.loadBookmarks().any { it.path == dstDir.absolutePath })
    }

    @Test
    fun readPreviewDoesNotDumpHexForMediaFiles() {
        val browser = DeviceFileBrowser(ctx)
        val fakeMp3 = File(tempDir, "song.mp3").apply { writeBytes(ByteArray(128) { 0 }) }
        val entry = DeviceFileEntry(
            id = "file:${fakeMp3.absolutePath}",
            name = "song.mp3",
            isDirectory = false,
            sizeBytes = fakeMp3.length(),
            lastModifiedMs = fakeMp3.lastModified(),
            extension = "mp3",
            localPath = fakeMp3.absolutePath
        )
        val preview = browser.readPreview(entry).getOrThrow()
        assertTrue(preview.contains("built-in player", ignoreCase = true))
        assertFalse(preview.contains("0000: 00 00"))
    }

    @Test
    fun tappingMp3RoutesToBuiltInMediaViewerAndPasteBarWorks() {
        var openedMediaName = ""
        var pasted = false
        var openedLibrary: LibrarySection? = null

        val mp3Entry = DeviceFileEntry(
            id = "file:/tmp/demo.mp3",
            name = "demo.mp3",
            isDirectory = false,
            sizeBytes = 4_200_000L,
            lastModifiedMs = 1_700_000_000_000L,
            extension = "mp3",
            localPath = "/tmp/demo.mp3",
            subtitleHint = "3:22"
        )
        val uiState = DeviceBrowserUiState(
            mode = DeviceBrowseMode.LOCAL_DIR,
            listing = DeviceDirectoryListing(
                title = "Music",
                pathLabel = "/storage/emulated/0/Music",
                breadcrumbs = listOf("Internal" to "/storage/emulated/0", "Music" to "/storage/emulated/0/Music"),
                entries = listOf(mp3Entry)
            ),
            hasAllFilesAccess = true,
            clipboard = FileClipboard(entries = listOf(mp3Entry), operation = ClipboardOp.COPY)
        )

        composeRule.setContent {
            ByteLabTheme {
                DeviceFileExplorerScreen(
                    state = uiState,
                    fileSizeUnit = "AUTO",
                    onBackHome = {},
                    onNavigateUp = { false },
                    onOpenInternalRoot = {},
                    onOpenDownloads = {},
                    onOpenDocuments = {},
                    onOpenWorkspaces = {},
                    onOpenMountedTree = {},
                    onUnmountTree = {},
                    onMountFolderRequest = {},
                    onOpenSystemPicker = {},
                    onBreadcrumbClick = {},
                    onEntryClick = {},
                    onInspectEntry = {},
                    onPreviewEntry = {},
                    onDismissPreview = {},
                    onCategorySelected = {},
                    onSortSelected = {},
                    onSearchQueryChanged = {},
                    onCreateFolder = {},
                    onRenameEntry = { _, _ -> },
                    onDeleteEntry = {},
                    onRefresh = {},
                    onOpenMediaEntry = { openedMediaName = it.name },
                    onOpenLibrarySection = { openedLibrary = it },
                    onPasteHere = { pasted = true }
                )
            }
        }

        composeRule.onNodeWithTag("device_entry_demo.mp3").performClick()
        assertEquals("demo.mp3", openedMediaName)

        composeRule.onNodeWithTag("device_clipboard_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("device_paste_button").performClick()
        assertTrue(pasted)

        composeRule.onNodeWithTag("place_library_images").performClick()
        assertEquals(LibrarySection.IMAGES, openedLibrary)
    }

    @Test
    fun storageAnalyzerScreenRendersCategoriesAndCleanAction() {
        var cleaned = false
        val report = StorageAnalysisReport(
            totalBytes = 128_000_000_000L,
            usedBytes = 64_000_000_000L,
            freeBytes = 64_000_000_000L,
            categories = listOf(
                StorageCategoryStat("Videos", 12_000_000_000L, 42, "rose"),
                StorageCategoryStat("Images", 4_500_000_000L, 310, "teal"),
                StorageCategoryStat("Audio", 800_000_000L, 65, "orange")
            ),
            cacheBytes = 250_000_000L,
            workspaceBytes = 40_000_000L,
            hasAllFilesAccess = true
        )

        composeRule.setContent {
            ByteLabTheme {
                StorageAnalyzerScreen(
                    report = report,
                    isLoading = false,
                    fileSizeUnit = "AUTO",
                    onBack = {},
                    onRefresh = {},
                    onGrantAllFilesAccess = {},
                    onOpenLibrary = {},
                    onOpenFile = {},
                    onCleanCache = { cleaned = true }
                )
            }
        }

        composeRule.onNodeWithText("Internal Storage").assertIsDisplayed()
        composeRule.onNodeWithText("Videos (42)").assertIsDisplayed()
        composeRule.onNodeWithTag("analyze_clean_cache_button").performClick()
        assertTrue(cleaned)
    }

    @Test
    fun tempAndDuplicateDetectionVerifiesContentBeforeGrouping() {
        assertTrue(DeviceFileTools.isTempOrJunkFile("download.tmp"))
        assertTrue(DeviceFileTools.isTempOrJunkFile("notes.bak"))
        assertTrue(DeviceFileTools.isTempOrJunkFile("session.log"))
        assertTrue(DeviceFileTools.isTempOrJunkFile("partial.crdownload"))
        assertTrue(DeviceFileTools.isTempOrJunkFile("Thumbs.db"))
        assertFalse(DeviceFileTools.isTempOrJunkFile("MainActivity.kt"))
        assertFalse(DeviceFileTools.isTempOrJunkFile("photo.jpg"))

        val dirA = File(tempDir, "a").apply { mkdirs() }
        val dirB = File(tempDir, "b").apply { mkdirs() }
        val dirC = File(tempDir, "c").apply { mkdirs() }

        val payload = ByteArray(80_000) { (it % 251).toByte() }
        val differentPayload = ByteArray(80_000) { ((it + 7) % 251).toByte() }

        val dup1 = File(dirA, "archive.zip").apply { writeBytes(payload) }
        val dup2 = File(dirB, "archive.zip").apply { writeBytes(payload) }
        val sameNameDifferentBytes = File(dirC, "archive.zip").apply { writeBytes(differentPayload) }

        val entries = listOf(dup1, dup2, sameNameDifferentBytes).map {
            DeviceFileEntry(
                id = "file:${it.absolutePath}",
                name = it.name,
                isDirectory = false,
                sizeBytes = it.length(),
                lastModifiedMs = it.lastModified(),
                extension = "zip",
                localPath = it.absolutePath
            )
        }

        val groups = DeviceFileTools.findDuplicateGroups(entries)
        assertEquals(1, groups.size)
        assertEquals(2, groups.first().files.size)
        assertEquals(80_000L, groups.first().reclaimableBytes)
    }

    @Test
    fun storageAnalyzerRendersTempAndDuplicateSections() {
        val tempEntry = DeviceFileEntry(
            id = "file:/tmp/cache.tmp",
            name = "cache.tmp",
            isDirectory = false,
            sizeBytes = 2_048_000L,
            lastModifiedMs = 0L,
            extension = "tmp",
            localPath = "/tmp/cache.tmp",
            subtitleHint = "Download"
        )
        val dupA = tempEntry.copy(id = "file:/a/video.mp4", name = "video.mp4", extension = "mp4", localPath = "/a/video.mp4", sizeBytes = 4_000_000L)
        val dupB = dupA.copy(id = "file:/b/video.mp4", localPath = "/b/video.mp4")

        val report = StorageAnalysisReport(
            totalBytes = 64_000_000_000L,
            usedBytes = 32_000_000_000L,
            freeBytes = 32_000_000_000L,
            tempFiles = listOf(tempEntry),
            duplicateGroups = listOf(
                com.example.core.engine.DuplicateFileGroup("video.mp4", 4_000_000L, listOf(dupA, dupB))
            ),
            hasAllFilesAccess = true
        )

        composeRule.setContent {
            ByteLabTheme {
                StorageAnalyzerScreen(
                    report = report,
                    isLoading = false,
                    fileSizeUnit = "AUTO",
                    onBack = {},
                    onRefresh = {},
                    onGrantAllFilesAccess = {},
                    onOpenLibrary = {},
                    onOpenFile = {},
                    onCleanCache = {}
                )
            }
        }

        composeRule.onNodeWithText("Temporary & Junk Files (1)").assertIsDisplayed()
        composeRule.onNodeWithTag("storage_temp_cache.tmp").assertIsDisplayed()
        composeRule.onNodeWithTag("storage_analyzer_list")
            .performScrollToNode(hasTestTag("storage_dup_video.mp4"))
        composeRule.onNodeWithText("Duplicate Files (1 group)").assertIsDisplayed()
        composeRule.onNodeWithTag("storage_dup_video.mp4").assertIsDisplayed()
    }
}
