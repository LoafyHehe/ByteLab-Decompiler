package com.example.core.engine

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Debug
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Adaptive resource coordinator targeting ~2 GB available RAM operating envelopes.
 * Controls concurrent expensive work, tracks Android trim callbacks, and scales cache limits.
 */
class ResourceManager(
    private val context: Context?,
    private val cacheManager: CacheManager
) {
    private val _memoryState = MutableStateFlow(captureSnapshot())
    val memoryState: StateFlow<MemorySnapshot> = _memoryState.asStateFlow()

    // Conservative initial concurrency for ~2 GB target envelope
    private val activeConcurrencyLimit = AtomicInteger(1)
    @Volatile
    private var expensiveOperationSemaphore = Semaphore(1)

    @Volatile
    private var lastTrimLevel: Int = 0

    // Callback invoked on memory pressure to close idle archive handles / decoded assets
    var onPressureReleaseHandles: (() -> Unit)? = null

    fun refreshMemoryState(): MemorySnapshot {
        val snapshot = captureSnapshot()
        applyTier(snapshot.tier)
        _memoryState.value = snapshot
        return snapshot
    }

    fun captureSnapshot(): MemorySnapshot {
        val runtime = Runtime.getRuntime()
        val jvmMaxMb = (runtime.maxMemory() / BYTES_PER_MB).coerceAtLeast(64L)
        val jvmTotalMb = runtime.totalMemory() / BYTES_PER_MB
        val jvmFreeRawMb = runtime.freeMemory() / BYTES_PER_MB
        val jvmUsedMb = (jvmTotalMb - jvmFreeRawMb).coerceAtLeast(1L)
        val jvmFreeMb = (jvmMaxMb - jvmUsedMb).coerceAtLeast(0L)

        var sysAvailMb = jvmFreeMb + 512L
        var sysTotalMb = 2048L
        var isLowMem = false

        context?.let { ctx ->
            runCatching {
                val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                if (am != null) {
                    val info = ActivityManager.MemoryInfo()
                    am.getMemoryInfo(info)
                    sysAvailMb = info.availMem / BYTES_PER_MB
                    sysTotalMb = (info.totalMem / BYTES_PER_MB).coerceAtLeast(512L)
                    isLowMem = info.lowMemory
                }
            }
        }

        val heapRatio = jvmUsedMb.toFloat() / jvmMaxMb.toFloat()
        val tier = when {
            isLowMem || heapRatio >= 0.80f || sysAvailMb < 256L ||
                lastTrimLevel >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> MemoryTier.CRITICAL
            heapRatio >= 0.58f || sysAvailMb < 600L || sysTotalMb <= 2300L ||
                lastTrimLevel >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE -> MemoryTier.CONSTRAINED
            else -> MemoryTier.NORMAL
        }

        var totalPssMb = 0L
        var nativePssMb = 0L
        var dalvikPssMb = 0L
        runCatching {
            val dbg = Debug.MemoryInfo()
            Debug.getMemoryInfo(dbg)
            totalPssMb = (dbg.totalPss / 1024L).toLong()
            nativePssMb = (dbg.nativePss / 1024L).toLong()
            dalvikPssMb = (dbg.dalvikPss / 1024L).toLong()
        }

        return MemorySnapshot(
            jvmUsedMb = jvmUsedMb,
            jvmMaxMb = jvmMaxMb,
            jvmFreeMb = jvmFreeMb,
            systemAvailableMb = sysAvailMb,
            systemTotalMb = sysTotalMb,
            isLowMemory = isLowMem,
            tier = tier,
            maxConcurrency = tier.maxConcurrency,
            cacheUsedKb = cacheManager.totalUsedKb(),
            cacheLimitKb = cacheManager.totalLimitKb(),
            lastTrimLevel = lastTrimLevel,
            totalPssMb = totalPssMb,
            nativePssMb = nativePssMb,
            dalvikPssMb = dalvikPssMb,
            cacheHits = cacheManager.hitsCount(),
            cacheMisses = cacheManager.missesCount()
        )
    }

    private fun applyTier(tier: MemoryTier) {
        val targetConcurrency = tier.maxConcurrency
        if (activeConcurrencyLimit.get() != targetConcurrency) {
            activeConcurrencyLimit.set(targetConcurrency)
            expensiveOperationSemaphore = Semaphore(targetConcurrency)
        }
        cacheManager.adjustBudgetForMultiplier(tier.cacheMultiplier)
    }

    /**
     * Serializes or limits heavy operations (DEX indexing, JADX decompilation, streaming export).
     */
    suspend fun <T> withExpensiveOperationPermit(block: suspend () -> T): T {
        refreshMemoryState()
        return expensiveOperationSemaphore.withPermit {
            try {
                block()
            } finally {
                refreshMemoryState()
            }
        }
    }

    /**
     * Responds to ComponentCallbacks2.onTrimMemory without killing active user work.
     */
    @Suppress("DEPRECATION")
    fun onTrimMemory(level: Int) {
        lastTrimLevel = level
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE ||
                level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                cacheManager.trimToFraction(0.05f)
                onPressureReleaseHandles?.invoke()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                cacheManager.trimToFraction(0.25f)
                onPressureReleaseHandles?.invoke()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
                level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE -> {
                cacheManager.trimToFraction(0.50f)
            }
        }
        refreshMemoryState()
    }

    fun onLowMemory() {
        lastTrimLevel = ComponentCallbacks2.TRIM_MEMORY_COMPLETE
        cacheManager.clearAll()
        onPressureReleaseHandles?.invoke()
        refreshMemoryState()
    }

    fun clearPressureFlag() {
        lastTrimLevel = 0
        refreshMemoryState()
    }

    companion object {
        private const val BYTES_PER_MB = 1024L * 1024L

        fun measureUsedHeapKb(): Long {
            val rt = Runtime.getRuntime()
            return ((rt.totalMemory() - rt.freeMemory()) / 1024L).coerceAtLeast(0L)
        }

        fun measureTotalPssMb(): Double {
            return runCatching {
                val dbg = Debug.MemoryInfo()
                Debug.getMemoryInfo(dbg)
                dbg.totalPss / 1024.0
            }.getOrDefault(0.0)
        }

        val componentTargets = listOf(
            "Idle application overhead" to "50–100 MB",
            "Ordinary archive inspection" to "20–80 MB add.",
            "DEX indexing (streaming)" to "30–100 MB add.",
            "Individual class decompilation" to "50–150 MB add.",
            "Full project ZIP export" to "Bounded stream",
            "UI & viewer LRU caches" to "Max 12 MB cap"
        )
    }
}
