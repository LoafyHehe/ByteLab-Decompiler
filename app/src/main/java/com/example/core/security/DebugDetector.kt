package com.example.core.security

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Debug
import java.io.File

/**
 * Inspects runtime debugging and instrumentation indicators.
 * Treats single indicators as informational evidence rather than definitive tampering proof
 * to avoid false positives on legitimate developer devices.
 */
class DebugDetector {
    data class DebugEvidence(
        val isDebuggableFlag: Boolean,
        val isDebuggerAttached: Boolean,
        val tracerPid: Int,
        val hasInstrumentationLibs: Boolean,
        val evidenceNotes: List<String>
    ) {
        val indicatorCount: Int
            get() = listOf(isDebuggableFlag, isDebuggerAttached, tracerPid > 0, hasInstrumentationLibs).count { it }
    }

    fun inspect(context: Context): DebugEvidence {
        val isDebuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val debuggerAttached = Debug.isDebuggerConnected() || Debug.waitingForDebugger()
        val tracerPid = readTracerPid()
        val instrumentation = checkMapsForInstrumentation()
        val notes = ArrayList<String>()

        if (isDebuggable) notes.add("Application carries FLAG_DEBUGGABLE (expected for debug builds).")
        if (debuggerAttached) notes.add("Managed debugger is currently attached.")
        if (tracerPid > 0) notes.add("Process TracerPid=$tracerPid detected in /proc/self/status.")
        if (instrumentation) notes.add("Instrumentation library pattern observed in process memory maps.")

        return DebugEvidence(
            isDebuggableFlag = isDebuggable,
            isDebuggerAttached = debuggerAttached,
            tracerPid = tracerPid,
            hasInstrumentationLibs = instrumentation,
            evidenceNotes = notes
        )
    }

    private fun readTracerPid(): Int {
        return runCatching {
            val status = File("/proc/self/status")
            if (!status.exists() || !status.canRead()) return 0
            status.useLines { lines ->
                val hit = lines.firstOrNull { it.startsWith("TracerPid:") } ?: return@useLines 0
                hit.substringAfter("TracerPid:").trim().toIntOrNull() ?: 0
            }
        }.getOrDefault(0)
    }

    private fun checkMapsForInstrumentation(): Boolean {
        val markers = listOf("frida-agent", "frida-gadget", "xposedbridge", "substrate")
        return runCatching {
            val maps = File("/proc/self/maps")
            if (!maps.exists() || !maps.canRead()) return false
            var count = 0
            maps.useLines { lines ->
                lines.any { line ->
                    count++
                    if (count > 2000) return@useLines false
                    val lower = line.lowercase()
                    markers.any { lower.contains(it) }
                }
            }
        }.getOrDefault(false)
    }
}
