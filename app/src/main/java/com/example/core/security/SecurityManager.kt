package com.example.core.security

import android.content.Context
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
        val disclaimer: String = "Client-side integrity checks provide defense-in-depth and are not unbypassable."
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
            reasons.add("All packaged assets and signature checks passed.")
        }

        val report = SecurityReport(
            level = level,
            isDebugBuild = snap.integrity.signatureReport.isDebugBuild,
            nativeCoreLoaded = snap.integrity.nativeCoreLoaded,
            certDigests = snap.integrity.signatureReport.certSha256Digests,
            reasons = reasons.distinct(),
            checkedAtMs = snap.checkedAtMs
        )
        _securityState.value = report
        return report
    }
}
