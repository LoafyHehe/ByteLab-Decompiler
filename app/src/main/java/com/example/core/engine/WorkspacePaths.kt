package com.example.core.engine

import java.io.File

/**
 * Small container providing workspace directory paths for ByteLab's app-private storage.
 */
object WorkspacePaths {
    fun workspacesDir(baseFilesDir: File): File =
        File(baseFilesDir, "bytelab_workspaces").apply { mkdirs() }

    fun spillCacheDir(cacheDir: File): File =
        File(cacheDir, "bytelab_spill").apply { mkdirs() }

    fun tempDexDir(baseFilesDir: File, projectId: String): File =
        File(File(workspacesDir(baseFilesDir), projectId), "dex_cache").apply { mkdirs() }
}
