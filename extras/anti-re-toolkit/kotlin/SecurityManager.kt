package com.example.core.security

import android.content.Context
import com.example.core.nativecore.NativeBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Coordinates SignatureVerifier, IntegrityChecker, DebugDetector, TamperDetector, and RuntimeProtection.
 * Exposes NORMAL / WARNING / CRITICAL states with diagnostic evidence without blocking legitimate APK inspection.
 */
class SecurityManager(
    private val context: Context? = null,
    expectedReleaseCertSha256: Set<String> = emptySet()
) {
    val signatureVerifier = SignatureVerifier(expectedReleaseCertSha256)
    val integrityChecker = IntegrityChecker(signatureVerifier)
    val debugDetector = DebugDetector()
    val tamperDetector = TamperDetector()
    val runtimeProtection = RuntimeProtection(integrityChecker, debugDetector, tamperDetector)

    enum class SecurityLevel(val label: String) {
        NORMAL("NORMAL"),
        WARNING("WARNING"),
        CRITICAL("CRITICAL")
    }

    data class SecurityReport(
        val level: SecurityLevel,
        val isDebugBuild: Boolean,
        val nativeCoreLoaded: Boolean,
        val certDigests: List<String>,
        val reasons: List<String>,
        val checkedAtMs: Long,
        val disclaimer: String = "Client-side checks are defense-in-depth only. The packaged asset manifest ships inside the same APK and detects accidental modification, not full repackaging where hashes and assets are modified together.",
        val pinStatus: SignatureVerifier.PinStatus = SignatureVerifier.PinStatus.DEBUG_UNPINNED,
        val manifestVerifiedCount: Int = 0,
        val manifestTotalCount: Int = 0,
        val nativeLibAbiStatus: IntegrityChecker.NativeLibAbiStatus = IntegrityChecker.NativeLibAbiStatus.OPTIONAL_UNAVAILABLE,
        val executedNativeOps: Set<String> = emptySet(),
        val assetHashSummary: String = "Pending (same-APK manifest)",
        val releaseCertSummary: String = "Pending",
        val nativeLibSummary: String = "Pending",
        val runtimeIndicatorSummary: String = "Pending"
    )

    private val _securityState = MutableStateFlow(
        SecurityReport(
            level = SecurityLevel.NORMAL,
            isDebugBuild = true,
            nativeCoreLoaded = false,
            certDigests = emptyList(),
            reasons = listOf("Initial check pending."),
            checkedAtMs = 0L
        )
    )
    val securityState: StateFlow<SecurityReport> = _securityState.asStateFlow()

    fun refresh(force: Boolean = false): SecurityReport {
        val ctx = context ?: return _securityState.value
        val snap = runtimeProtection.runCheck(ctx, force = force)
        val reasons = ArrayList<String>()
        reasons.addAll(snap.tamper.suspiciousSignals)
        reasons.addAll(snap.integrity.issues)
        reasons.addAll(snap.debug.evidenceNotes)

        val level = when {
            snap.tamper.severity == TamperDetector.Severity.HIGH -> SecurityLevel.CRITICAL
            snap.tamper.severity == TamperDetector.Severity.LOW -> SecurityLevel.WARNING
            snap.debug.isDebuggerAttached && !snap.debug.isDebuggableFlag -> SecurityLevel.WARNING
            else -> SecurityLevel.NORMAL
        }

        if (reasons.isEmpty()) {
            reasons.add("All packaged checks passed (no independent server attestation).")
        }

        val manifestTotal = snap.integrity.manifestAssetResults.size
        val manifestVerified = snap.integrity.manifestAssetResults.count {
            it.status == IntegrityChecker.AssetStatus.VERIFIED
        }
        val assetSummary = if (!snap.integrity.manifestPresent) {
            "Manifest missing (cannot check packaged assets)"
        } else {
            "$manifestVerified/$manifestTotal matched (same-APK manifest; accidental-edit detection)"
        }
        val certSummary = snap.integrity.signatureReport.pinStatus.label
        val nativeSummary = "${snap.integrity.nativeLibAbiStatus.label} (${if (snap.integrity.nativeCoreLoaded) "JNI loaded" else "Kotlin fallback"})"
        val runtimeSummary = buildString {
            append(if (snap.debug.isDebuggableFlag) "Debuggable" else "Non-debuggable")
            if (snap.debug.isDebuggerAttached) append(" • Debugger attached")
            if (snap.debug.tracerPid > 0) append(" • Tracer PID ${snap.debug.tracerPid}")
            if (snap.debug.hasInstrumentationLibs) append(" • Instrumentation lib seen")
        }

        val report = SecurityReport(
            level = level,
            isDebugBuild = snap.integrity.signatureReport.isDebugBuild,
            nativeCoreLoaded = snap.integrity.nativeCoreLoaded,
            certDigests = snap.integrity.signatureReport.certSha256Digests,
            reasons = reasons.distinct(),
            checkedAtMs = snap.checkedAtMs,
            pinStatus = snap.integrity.signatureReport.pinStatus,
            manifestVerifiedCount = manifestVerified,
            manifestTotalCount = manifestTotal,
            nativeLibAbiStatus = snap.integrity.nativeLibAbiStatus,
            executedNativeOps = NativeBridge.executedNativeOperations(),
            assetHashSummary = assetSummary,
            releaseCertSummary = certSummary,
            nativeLibSummary = nativeSummary,
            runtimeIndicatorSummary = runtimeSummary
        )
        _securityState.value = report
        return report
    }
}
