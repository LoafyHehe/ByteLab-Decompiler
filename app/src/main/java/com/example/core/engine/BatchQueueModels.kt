package com.example.core.engine

import java.io.File

enum class BatchJobStatus(val label: String) {
    QUEUED("Queued"),
    RUNNING("Analyzing"),
    COMPLETED("Done"),
    FAILED("Failed")
}

data class BatchQueueItem(
    val id: String,
    val displayName: String,
    val filePath: String? = null,
    val uriString: String? = null,
    val status: BatchJobStatus = BatchJobStatus.QUEUED,
    val progress: Float = 0f,
    val stageNote: String = "Waiting in queue…",
    val resultProjectId: String? = null,
    val errorMessage: String? = null
) {
    fun localFileOrNull(): File? = filePath?.let { File(it) }?.takeIf { it.exists() }
}
