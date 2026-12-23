package com.example.core.engine

import android.util.LruCache
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

/**
 * Bounded LRU cache system with byte-weighted eviction and optional disk spill cache.
 * No unlimited in-memory collections are permitted anywhere in the engine.
 */
class CacheManager(
    private val spillDir: File? = null
) {
    private val hits = AtomicLong(0L)
    private val misses = AtomicLong(0L)
    private val spillWrites = java.util.concurrent.atomic.AtomicInteger(0)
    private val baseCodeLimitKb = 8 * 1024       // 8 MB cap for decompiled source views
    private val baseMetaLimitKb = 3 * 1024       // 3 MB cap for archive/resource metadata
    private val baseNodeLimitKb = 1 * 1024       // 1 MB cap for frequently accessed nodes

    @Volatile
    private var activeMultiplier: Float = 1.0f

    private val codeCache = object : LruCache<String, String>(baseCodeLimitKb) {
        override fun sizeOf(key: String, value: String): Int =
            ((value.length * 2) / 1024).coerceAtLeast(1)
    }

    private val metadataCache = object : LruCache<String, String>(baseMetaLimitKb) {
        override fun sizeOf(key: String, value: String): Int =
            ((value.length * 2) / 1024).coerceAtLeast(1)
    }

    private val nodeCache = object : LruCache<String, ReconstructedNode>(baseNodeLimitKb) {
        override fun sizeOf(key: String, value: ReconstructedNode): Int = 2
    }

    init {
        spillDir?.mkdirs()
    }

    fun getCode(key: String): String? {
        codeCache.get(key)?.let {
            hits.incrementAndGet()
            return it
        }
        // Attempt bounded disk-spill read (ignore oversized > 1.5 MB entries)
        val file = spillFileFor(key)
        if (file == null || !file.exists() || file.length() > MAX_DISK_SPILL_BYTES) {
            misses.incrementAndGet()
            return null
        }
        return runCatching {
            val text = file.readText(Charsets.UTF_8)
            codeCache.put(key, text)
            hits.incrementAndGet()
            text
        }.getOrElse {
            misses.incrementAndGet()
            null
        }
    }

    fun putCode(key: String, content: String) {
        val approxKb = (content.length * 2) / 1024
        if (approxKb <= 1536) {
            codeCache.put(key, content)
        }
        // Spill larger outputs to disk cache (with directory quota cap)
        val file = spillFileFor(key)
        if (file != null && content.length <= MAX_DISK_SPILL_BYTES) {
            runCatching {
                if (spillWrites.incrementAndGet() % 32 == 0) {
                    enforceSpillQuota()
                }
                file.writeText(content, Charsets.UTF_8)
            }
        }
    }

    fun getMetadata(key: String): String? = metadataCache.get(key)

    fun putMetadata(key: String, value: String) {
        metadataCache.put(key, value)
    }

    fun getNode(key: String): ReconstructedNode? = nodeCache.get(key)

    fun putNode(key: String, node: ReconstructedNode) {
        nodeCache.put(key, node)
    }

    fun adjustBudgetForMultiplier(multiplier: Float) {
        val clamped = multiplier.coerceIn(0.05f, 1.0f)
        if (clamped == activeMultiplier) return
        activeMultiplier = clamped
        val codeTarget = (baseCodeLimitKb * clamped).toInt().coerceAtLeast(256)
        val metaTarget = (baseMetaLimitKb * clamped).toInt().coerceAtLeast(128)
        val nodeTarget = (baseNodeLimitKb * clamped).toInt().coerceAtLeast(64)
        codeCache.trimToSize(codeTarget)
        metadataCache.trimToSize(metaTarget)
        nodeCache.trimToSize(nodeTarget)
    }

    fun trimToFraction(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        codeCache.trimToSize((codeCache.size() * clamped).toInt())
        metadataCache.trimToSize((metadataCache.size() * clamped).toInt())
        nodeCache.trimToSize((nodeCache.size() * clamped).toInt())
    }

    fun clearAll() {
        codeCache.evictAll()
        metadataCache.evictAll()
        nodeCache.evictAll()
        spillDir?.listFiles()?.forEach { runCatching { it.delete() } }
    }

    fun totalUsedKb(): Int = codeCache.size() + metadataCache.size() + nodeCache.size()

    fun hitsCount(): Long = hits.get()

    fun missesCount(): Long = misses.get()

    fun totalLimitKb(): Int =
        ((baseCodeLimitKb + baseMetaLimitKb + baseNodeLimitKb) * activeMultiplier)
            .toInt()
            .coerceAtLeast(512)

    fun spillSizeKb(): Long {
        val files = spillDir?.listFiles() ?: return 0L
        return files.sumOf { it.length() } / 1024L
    }

    private fun spillFileFor(key: String): File? {
        val dir = spillDir ?: return null
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
            .take(12)
            .joinToString("") { "%02x".format(it) }
        return File(dir, "$digest.cache")
    }

    private fun enforceSpillQuota() {
        val dir = spillDir ?: return
        val files = dir.listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_TOTAL_SPILL_DIR_BYTES) return
        files.sortedBy { it.lastModified() }.forEach { f ->
            if (total <= MAX_TOTAL_SPILL_DIR_BYTES / 2) return
            total -= f.length()
            runCatching { f.delete() }
        }
    }

    companion object {
        private const val MAX_DISK_SPILL_BYTES = 1_500_000L
        private const val MAX_TOTAL_SPILL_DIR_BYTES = 24L * 1024L * 1024L
    }
}
