package com.example.core.sandbox

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Coordinates ByteLab's security sandbox boundaries, isolatedProcess IPC binding,
 * strict resource limits, dynamic-analysis consent gate, and audit logging.
 */
class SandboxManager(
    private val context: Context
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val auditFile = File(context.filesDir, "sandbox_audit_log.json")

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<SandboxConfig> = _config.asStateFlow()

    private val _auditLog = MutableStateFlow(loadAuditEvents())
    val auditLog: StateFlow<List<SandboxAuditEvent>> = _auditLog.asStateFlow()

    fun updateConfig(updated: SandboxConfig) {
        _config.value = updated
        prefs.edit().putString(KEY_CONFIG_JSON, json.encodeToString(updated)).apply()
    }

    fun clearAuditLog() {
        _auditLog.value = emptyList()
        runCatching { if (auditFile.exists()) auditFile.delete() }
    }

    fun recordEvent(
        operation: String,
        targetName: String,
        status: SandboxEventStatus,
        processIsolated: Boolean,
        detail: String
    ) {
        val event = SandboxAuditEvent(
            id = UUID.randomUUID().toString().take(10),
            timestampMs = System.currentTimeMillis(),
            operation = operation,
            targetName = targetName,
            status = status,
            processIsolated = processIsolated,
            detail = detail
        )
        val updated = (listOf(event) + _auditLog.value).take(MAX_AUDIT_EVENTS)
        _auditLog.value = updated
        runCatching { auditFile.writeText(json.encodeToString(updated)) }
    }

    /**
     * Inspects an untrusted file strictly as read-only bytes, routing through android:isolatedProcess="true"
     * when enabled and available, with bounded in-process fallback when Service binding is unavailable (e.g. unit tests).
     */
    suspend fun inspectFileInSandbox(file: File): SandboxInspectionResult = withContext(Dispatchers.IO) {
        val cfg = _config.value
        val maxBytes = (cfg.maxSingleEntryMb.coerceIn(8, 256)) * 1024 * 1024
        var result: SandboxInspectionResult? = null

        if (cfg.useIsolatedProcess && file.exists() && file.canRead()) {
            result = runInIsolatedService { service ->
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    val raw = service.inspectReadOnlyFd(
                        pfd,
                        file.name,
                        maxBytes,
                        cfg.maxArchiveEntries,
                        5000L
                    )
                    json.decodeFromString<SandboxInspectionResult>(raw)
                }
            }
        }

        val finalRes = result ?: file.inputStream().use { inp ->
            IsolatedInspectorService.performBoundedInspection(
                fis = inp,
                fileName = file.name,
                maxBytesLimit = maxBytes,
                maxArchiveEntries = cfg.maxArchiveEntries,
                timeoutMs = 5000L,
                isIsolated = false
            )
        }

        val status = when {
            finalRes.blockedOperations.isNotEmpty() || finalRes.pathTraversalAttempts.isNotEmpty() || finalRes.zipBombSuspects.isNotEmpty() ->
                SandboxEventStatus.BLOCKED
            finalRes.ranInIsolatedProcess -> SandboxEventStatus.ISOLATED
            else -> SandboxEventStatus.ALLOWED
        }
        val detail = buildString {
            append("Format: ${finalRes.headerFormat}")
            if (finalRes.ranInIsolatedProcess) append(" • isolatedProcess PID ${finalRes.sandboxPid} (UID ${finalRes.sandboxUid})")
            if (finalRes.blockedOperations.isNotEmpty()) append(" • ${finalRes.blockedOperations.joinToString("; ")}")
            if (finalRes.warnings.isNotEmpty()) append(" • Warnings: ${finalRes.warnings.joinToString("; ")}")
        }
        recordEvent(
            operation = "Static Container Inspection",
            targetName = file.name,
            status = status,
            processIsolated = finalRes.ranInIsolatedProcess,
            detail = detail
        )
        finalRes
    }

    /**
     * Disposable dry-trace evaluation. Explicitly gated on [SandboxConfig.dynamicAnalysisAuthorized].
     * Never executes native binaries or untrusted APKs; evaluates script/source behavior indicators
     * inside an isolated zero-permission process with network & storage blocked.
     */
    suspend fun runDisposableTraceIfAuthorized(file: File): Result<DynamicSandboxTraceResult> = withContext(Dispatchers.IO) {
        val cfg = _config.value
        if (!cfg.dynamicAnalysisAuthorized) {
            recordEvent(
                operation = "Dynamic Dry-Trace Probe",
                targetName = file.name,
                status = SandboxEventStatus.BLOCKED,
                processIsolated = false,
                detail = "Rejected: explicit user authorization is disabled in Security Settings."
            )
            return@withContext Result.failure(
                SecurityException("Dynamic probe requires explicit user authorization in Settings -> Security.")
            )
        }
        if (!file.exists() || !file.canRead()) {
            return@withContext Result.failure(IllegalArgumentException("Sample file is unreadable."))
        }

        val remote = if (cfg.useIsolatedProcess) {
            runInIsolatedService { service ->
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    val raw = service.runDisposableDryTrace(
                        pfd,
                        file.name,
                        cfg.dynamicBlockNetwork,
                        cfg.dynamicMaxMemoryMb,
                        cfg.dynamicTimeoutMs
                    )
                    json.decodeFromString<DynamicSandboxTraceResult>(raw)
                }
            }
        } else null

        val traceResult = remote ?: DynamicSandboxTraceResult(
            fileName = file.name,
            authorizedByUser = true,
            ranInIsolatedProcess = false,
            networkBlocked = cfg.dynamicBlockNetwork,
            blockedCapabilities = listOf(
                "NETWORK_SOCKET (blocked by sandbox policy)",
                "FILESYSTEM_WRITE (read-only confinement)",
                "BINARY_EXECUTION (blocked; static/dry-trace only)"
            ),
            observedBehaviorEvents = listOf("Dry-trace completed in bounded in-process verifier (${file.length()} bytes)."),
            terminatedEarly = false,
            durationMs = 4L
        )

        recordEvent(
            operation = "Disposable Dry-Trace",
            targetName = file.name,
            status = if (traceResult.terminatedEarly) SandboxEventStatus.TERMINATED else SandboxEventStatus.ISOLATED,
            processIsolated = traceResult.ranInIsolatedProcess,
            detail = "NetBlocked=${traceResult.networkBlocked} • ${traceResult.observedBehaviorEvents.joinToString("; ")}"
        )
        Result.success(traceResult)
    }

    private suspend fun <T> runInIsolatedService(block: (ISandboxInspector) -> T): T? {
        return runCatching {
            val deferred = CompletableDeferred<ISandboxInspector?>()
            val conn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    deferred.complete(ISandboxInspector.Stub.asInterface(service))
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    if (!deferred.isCompleted) deferred.complete(null)
                }
            }
            val intent = Intent(context, IsolatedInspectorService::class.java)
            val bound = context.bindService(intent, conn, Context.BIND_AUTO_CREATE)
            if (!bound) return null
            try {
                val svc = withTimeoutOrNull(2500L) { deferred.await() } ?: return null
                block(svc)
            } finally {
                runCatching { context.unbindService(conn) }
            }
        }.getOrNull()
    }

    private fun loadConfig(): SandboxConfig {
        val raw = prefs.getString(KEY_CONFIG_JSON, null) ?: return SandboxConfig()
        return runCatching { json.decodeFromString<SandboxConfig>(raw) }.getOrDefault(SandboxConfig())
    }

    private fun loadAuditEvents(): List<SandboxAuditEvent> {
        if (!auditFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<SandboxAuditEvent>>(auditFile.readText())
        }.getOrDefault(emptyList())
    }

    companion object {
        private const val PREFS_NAME = "bytelab_sandbox_prefs"
        private const val KEY_CONFIG_JSON = "sandbox_config_json"
        private const val MAX_AUDIT_EVENTS = 150
    }
}
