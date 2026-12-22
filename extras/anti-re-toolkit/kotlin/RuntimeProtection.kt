package com.example.core.security

import android.content.Context
import java.util.concurrent.atomic.AtomicLong

/**
 * Coordinates lightweight runtime integrity checks with cooldown throttling so ByteLab
 * never wastes CPU or battery running continuous background polling.
 */
class RuntimeProtection(
    private val integrityChecker: IntegrityChecker,
    private val debugDetector: DebugDetector,
    private val tamperDetector: TamperDetector,
    private val minCheckIntervalMs: Long = 30_000L
) {
    private val lastCheckTimestampMs = AtomicLong(0L)

    @Volatile
    private var lastSnapshot: RuntimeCheckSnapshot? = null

    data class RuntimeCheckSnapshot(
        val checkedAtMs: Long,
        val integrity: IntegrityChecker.IntegrityReport,
        val debug: DebugDetector.DebugEvidence,
        val tamper: TamperDetector.TamperReport
    )

    fun runCheck(context: Context, force: Boolean = false): RuntimeCheckSnapshot {
        val now = System.currentTimeMillis()
        val cached = lastSnapshot
        if (!force && cached != null && (now - lastCheckTimestampMs.get()) < minCheckIntervalMs) {
            return cached
        }
        val integrity = integrityChecker.check(context)
        val debug = debugDetector.inspect(context)
        val tamper = tamperDetector.evaluate(context, integrity, debug)
        val snapshot = RuntimeCheckSnapshot(now, integrity, debug, tamper)
        lastSnapshot = snapshot
        lastCheckTimestampMs.set(now)
        return snapshot
    }

    /**
     * Masks sensitive diagnostic snippets (e.g., full absolute paths or tokens) before logging/UI display.
     */
    fun redactPath(path: String): String {
        return path.replace(Regex("""/data/user/\d+/[^/]+"""), "<app-data>")
            .replace(Regex("""/data/data/[^/]+"""), "<app-data>")
    }
}
