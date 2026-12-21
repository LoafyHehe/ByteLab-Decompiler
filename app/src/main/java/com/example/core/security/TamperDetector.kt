package com.example.core.security

import android.content.Context

/**
 * Evaluates evidence-based tampering indicators across package identity, signing history,
 * core packaged resources, and runtime signals without making unsupported claims.
 */
class TamperDetector(
    private val expectedPackageName: String = "com.aistudio.bytelab.kqrmzx"
) {
    data class TamperReport(
        val suspiciousSignals: List<String>,
        val severity: Severity
    )

    enum class Severity { NONE, LOW, HIGH }

    fun evaluate(
        context: Context,
        integrity: IntegrityChecker.IntegrityReport,
        debug: DebugDetector.DebugEvidence
    ): TamperReport {
        val signals = ArrayList<String>()

        if (context.packageName != expectedPackageName &&
            context.packageName != "com.example"
        ) {
            signals.add("Unexpected package name '${context.packageName}' (expected '$expectedPackageName').")
        }

        if (integrity.signatureReport.matchesExpectedRelease == false) {
            signals.add("Signing certificate does not match expected release pin.")
        }

        if (!integrity.corpusAssetPresent) {
            signals.add("Packaged reference corpus asset is missing or inaccessible.")
        }

        if (!integrity.sentinelAssetPresent) {
            signals.add("Packaged self-decompilation sentinel marker asset is missing.")
        }

        if (debug.hasInstrumentationLibs) {
            signals.add("Dynamic instrumentation library indicator present in /proc/self/maps.")
        }

        if (!debug.isDebuggableFlag && (debug.isDebuggerAttached || debug.tracerPid > 0)) {
            signals.add("Debugger/tracer attached to a non-debuggable build.")
        }

        val severity = when {
            integrity.signatureReport.matchesExpectedRelease == false ||
                (!debug.isDebuggableFlag && debug.hasInstrumentationLibs) ||
                (!integrity.corpusAssetPresent && !integrity.sentinelAssetPresent) -> Severity.HIGH
            signals.isNotEmpty() -> Severity.LOW
            else -> Severity.NONE
        }

        return TamperReport(suspiciousSignals = signals, severity = severity)
    }
}
