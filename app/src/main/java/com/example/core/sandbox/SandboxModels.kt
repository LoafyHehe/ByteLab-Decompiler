package com.example.core.sandbox

import kotlinx.serialization.Serializable

@Serializable
data class SandboxConfig(
    val defaultStaticOnly: Boolean = true,
    val useIsolatedProcess: Boolean = true,
    val strictResourceLimits: Boolean = true,
    val maxArchiveEntries: Int = 25000,
    val maxSingleEntryMb: Int = 64,
    val maxCompressionRatio: Int = 80,
    val dynamicAnalysisAuthorized: Boolean = false,
    val dynamicBlockNetwork: Boolean = true,
    val dynamicTimeoutMs: Long = 3000L,
    val dynamicMaxMemoryMb: Int = 64,
    val securityNotificationsEnabled: Boolean = true
)

@Serializable
enum class SandboxEventStatus(val label: String) {
    ISOLATED("Isolated"),
    ALLOWED("Allowed"),
    BLOCKED("Blocked"),
    TERMINATED("Terminated")
}

@Serializable
data class SandboxAuditEvent(
    val id: String,
    val timestampMs: Long,
    val operation: String,
    val targetName: String,
    val status: SandboxEventStatus,
    val processIsolated: Boolean,
    val detail: String
)

@Serializable
data class SandboxInspectionResult(
    val fileName: String,
    val fileSizeBytes: Long,
    val ranInIsolatedProcess: Boolean,
    val sandboxPid: Int,
    val sandboxUid: Int,
    val headerFormat: String,
    val isMalformed: Boolean,
    val pathTraversalAttempts: List<String> = emptyList(),
    val zipBombSuspects: List<String> = emptyList(),
    val blockedOperations: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val durationMs: Long = 0L
)

@Serializable
data class DynamicSandboxTraceResult(
    val fileName: String,
    val authorizedByUser: Boolean,
    val ranInIsolatedProcess: Boolean,
    val networkBlocked: Boolean,
    val blockedCapabilities: List<String>,
    val observedBehaviorEvents: List<String>,
    val terminatedEarly: Boolean,
    val terminationReason: String? = null,
    val durationMs: Long = 0L
)

object SandboxLimitations {
    val protectedBoundaries = listOf(
        "Untrusted files are analyzed as read-only byte streams via ParcelFileDescriptor; imported APKs, EXEs, DLLs, DEX, and SO libraries are never executed directly.",
        "When android:isolatedProcess=\"true\" is active, archive header validation and dry tracing run in a separate OS UID with zero Android permissions and no access to ByteLab's private database or credentials.",
        "Path traversal (../) entries, malformed binary headers, oversized entries, and extreme compression-ratio (zip bomb) entries are detected and aborted before extraction.",
        "If a malformed input triggers a parser crash inside the isolated process, ByteLab's main application process remains intact."
    )

    val realisticLimitations = listOf(
        "Android's isolatedProcess is an unprivileged Binder process, not a hardware VM or kernel syscall hypervisor; it cannot safely execute arbitrary third-party native ARM/x86 binaries or standalone APKs dynamically.",
        "Full dynamic execution of untrusted Android APKs or Windows executables requires a dedicated external emulator or disposable VM outside the host OS.",
        "Static analysis can identify obfuscation, API chains, and malformed containers, but heavily packed or encrypted runtime-only payloads may remain inconclusive without external VM detonation."
    )
}
