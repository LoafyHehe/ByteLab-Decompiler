package com.example.core.security

import android.content.Context

/**
 * Evaluates evidence-based tampering indicators across package identity, signing history,
 * packaged integrity manifest hashes, and runtime signals without making unsupported claims.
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

        when (integrity.signatureReport.pinStatus) {
            SignatureVerifier.PinStatus.RELEASE_PIN_MISMATCH ->
                signals.add("Signing certificate does not match expected release pin.")
            SignatureVerifier.PinStatus.RELEASE_PIN_NOT_CONFIGURED ->
                signals.add(SignatureVerifier.PinStatus.RELEASE_PIN_NOT_CONFIGURED.label)
            SignatureVerifier.PinStatus.RELEASE_PIN_VERIFIED,
            SignatureVerifier.PinStatus.DEBUG_UNPINNED -> Unit
        }

        if (!integrity.corpusAssetPresent) {
            signals.add("Packaged reference corpus asset is missing or inaccessible.")
        }

        if (!integrity.sentinelAssetPresent) {
            signals.add("Packaged self-decompilation sentinel marker asset is missing.")
        }

        val failedAssets = integrity.manifestAssetResults.filter {
            it.status != IntegrityChecker.AssetStatus.VERIFIED
        }
        failedAssets.forEach { fail ->
            signals.add("Asset ${fail.status.name.lowercase()}: assets/${fail.assetPath}")
        }

        if (integrity.nativeLibAbiStatus == IntegrityChecker.NativeLibAbiStatus.MISSING_FOR_RUNNING_ABI) {
            signals.add("Packaged Rust native library missing for running ABI.")
        }

        if (debug.hasInstrumentationLibs) {
            signals.add("Dynamic instrumentation library indicator present in /proc/self/maps.")
        }

        if (!debug.isDebuggableFlag && (debug.isDebuggerAttached || debug.tracerPid > 0)) {
            signals.add("Debugger/tracer attached to a non-debuggable build.")
        }

        val severity = when {
            integrity.signatureReport.pinStatus == SignatureVerifier.PinStatus.RELEASE_PIN_MISMATCH ||
                failedAssets.isNotEmpty() ||
                (!debug.isDebuggableFlag && debug.hasInstrumentationLibs) ||
                (!integrity.corpusAssetPresent && !integrity.sentinelAssetPresent) -> Severity.HIGH
            signals.isNotEmpty() -> Severity.LOW
            else -> Severity.NONE
        }

        return TamperReport(suspiciousSignals = signals, severity = severity)
    }
}
