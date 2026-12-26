package com.example.core.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Live scan speed & memory profiler telemetry (#21).
 */
data class ScanProfilerSnapshot(
    val isActive: Boolean = false,
    val phaseLabel: String = "Idle",
    val bytesProcessed: Long = 0L,
    val filesProcessed: Int = 0,
    val throughputMbPerSec: Double = 0.0,
    val cacheHits: Int = 0,
    val cacheMisses: Int = 0,
    val elapsedMs: Long = 0L,
    val jvmUsedMb: Long = 0L,
    val jvmMaxMb: Long = 0L
) {
    val cacheHitRatePct: Int
        get() {
            val total = cacheHits + cacheMisses
            return if (total <= 0) 0 else ((cacheHits * 100) / total).coerceIn(0, 100)
        }
}

class LiveScanProfiler {
    private val startedAtMs = AtomicLong(0L)
    private val bytesCount = AtomicLong(0L)
    private val filesCount = AtomicInteger(0)
    private val hits = AtomicInteger(0)
    private val misses = AtomicInteger(0)
    @Volatile private var active = false
    @Volatile private var phase = "Idle"

    fun start(phaseLabel: String) {
        startedAtMs.set(System.currentTimeMillis())
        bytesCount.set(0L)
        filesCount.set(0)
        hits.set(0)
        misses.set(0)
        phase = phaseLabel
        active = true
    }

    fun updatePhase(phaseLabel: String) {
        phase = phaseLabel
    }

    fun recordBytes(bytes: Long, files: Int = 0) {
        if (bytes > 0L) bytesCount.addAndGet(bytes)
        if (files > 0) filesCount.addAndGet(files)
    }

    fun recordCacheHit() {
        hits.incrementAndGet()
    }

    fun recordCacheMiss() {
        misses.incrementAndGet()
    }

    fun finish() {
        active = false
        phase = "Done"
    }

    fun snapshot(): ScanProfilerSnapshot {
        val elapsed = if (startedAtMs.get() > 0L) (System.currentTimeMillis() - startedAtMs.get()).coerceAtLeast(1L) else 0L
        val bytes = bytesCount.get()
        val mbPerSec = if (elapsed > 0L && bytes > 0L) {
            (bytes.toDouble() / (1024.0 * 1024.0)) / (elapsed.toDouble() / 1000.0)
        } else {
            0.0
        }
        val rt = Runtime.getRuntime()
        val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)
        val maxMb = rt.maxMemory() / (1024L * 1024L)
        return ScanProfilerSnapshot(
            isActive = active,
            phaseLabel = phase,
            bytesProcessed = bytes,
            filesProcessed = filesCount.get(),
            throughputMbPerSec = mbPerSec,
            cacheHits = hits.get(),
            cacheMisses = misses.get(),
            elapsedMs = elapsed,
            jvmUsedMb = usedMb,
            jvmMaxMb = maxMb
        )
    }
}

/**
 * Crash-safe scan checkpoint persistence so interrupted large scans can automatically resume (#22).
 */
@Serializable
data class ScanCheckpoint(
    val checkpointId: String,
    val displayName: String,
    val filePath: String,
    val projectId: String? = null,
    val totalSizeBytes: Long = 0L,
    val completedEntries: Int = 0,
    val totalEntries: Int = 0,
    val progressFraction: Float = 0f,
    val lastPhase: String = "Queued",
    val savedAtMs: Long = System.currentTimeMillis()
)

class ScanCheckpointStore(private val storageFile: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }

    fun save(checkpoint: ScanCheckpoint) {
        runCatching {
            storageFile.parentFile?.mkdirs()
            val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tmp.writeText(json.encodeToString(checkpoint))
            if (!tmp.renameTo(storageFile)) {
                storageFile.writeText(json.encodeToString(checkpoint))
                tmp.delete()
            }
        }
    }

    fun loadPending(): ScanCheckpoint? {
        if (!storageFile.exists()) return null
        return runCatching {
            val cp = json.decodeFromString<ScanCheckpoint>(storageFile.readText())
            if (cp.filePath.isNotBlank() && File(cp.filePath).exists()) cp else null
        }.getOrNull()
    }

    fun clear() {
        runCatching {
            if (storageFile.exists()) storageFile.delete()
        }
    }
}
