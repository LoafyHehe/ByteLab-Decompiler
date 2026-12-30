package com.example.core.engine

import android.content.Context
import android.os.Build
import com.example.BuildConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Generates a one-tap shareable diagnostic ZIP bundle (#20) containing runtime metrics,
 * Rust native bridge status, update verification history, security scan summary, and crash log.
 */
object DiagnosticBundleExporter {

    @Serializable
    data class DiagnosticManifest(
        val generatedAtIso: String,
        val appVersion: String,
        val versionCode: Int,
        val buildType: String,
        val nativeCoreLoaded: Boolean,
        val deviceModel: String,
        val androidRelease: String,
        val sdkInt: Int,
        val supportedAbis: List<String>,
        val heapUsedMb: Long,
        val heapMaxMb: Long,
        val activeProjectName: String?,
        val activeScanRisk: String?,
        val updateStatusSummary: String
    )

    data class DiagnosticSnapshotInput(
        val nativeCoreLoaded: Boolean,
        val nativeAbiInfo: String = "",
        val activeProjectName: String? = null,
        val activeProjectPath: String? = null,
        val activeScanRisk: String? = null,
        val privacyGrade: String? = null,
        val updateStatusSummary: String = "Up-to-date",
        val updateHistoryLines: List<String> = emptyList(),
        val crashLogText: String? = null,
        val extraNotes: List<String> = emptyList()
    )

    private val prettyJson = Json { prettyPrint = true; encodeDefaults = true }

    fun exportDiagnosticZip(
        outFile: File,
        input: DiagnosticSnapshotInput,
        context: Context? = null
    ): File {
        outFile.parentFile?.mkdirs()
        val runtime = Runtime.getRuntime()
        val heapUsedMb = ((runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)).coerceAtLeast(0L)
        val heapMaxMb = (runtime.maxMemory() / (1024L * 1024L)).coerceAtLeast(1L)
        val isoTime = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(Date())

        val manifest = DiagnosticManifest(
            generatedAtIso = isoTime,
            appVersion = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            buildType = if (BuildConfig.DEBUG) "debug" else "release",
            nativeCoreLoaded = input.nativeCoreLoaded,
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            androidRelease = Build.VERSION.RELEASE ?: "unknown",
            sdkInt = Build.VERSION.SDK_INT,
            supportedAbis = Build.SUPPORTED_ABIS?.toList().orEmpty(),
            heapUsedMb = heapUsedMb,
            heapMaxMb = heapMaxMb,
            activeProjectName = input.activeProjectName,
            activeScanRisk = input.activeScanRisk,
            updateStatusSummary = input.updateStatusSummary
        )

        val runtimeReport = buildString {
            appendLine("=== ByteLab Diagnostic Snapshot ===")
            appendLine("Generated: $isoTime")
            appendLine("Version: ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE}, ${if (BuildConfig.DEBUG) "debug" else "release"})")
            appendLine("Package: ${context?.packageName ?: BuildConfig.APPLICATION_ID}")
            appendLine("Device: ${manifest.deviceModel} • Android ${manifest.androidRelease} (API ${manifest.sdkInt})")
            appendLine("ABIs: ${manifest.supportedAbis.joinToString(", ").ifBlank { "JVM" }}")
            appendLine("JVM Heap: ${heapUsedMb} MB / ${heapMaxMb} MB max")
            appendLine("Rust Native Core: ${if (input.nativeCoreLoaded) "LOADED (${input.nativeAbiInfo})" else "Kotlin fallback"}")
            input.activeProjectName?.let { appendLine("Active Project: $it (${input.activeProjectPath.orEmpty()})") }
            if (input.extraNotes.isNotEmpty()) {
                appendLine()
                appendLine("--- Additional Telemetry ---")
                input.extraNotes.forEach { appendLine("• $it") }
            }
        }

        val securityAndUpdateReport = buildString {
            appendLine("=== Security & Update Verification ===")
            appendLine("Latest Threat Scan: ${input.activeScanRisk ?: "None"}")
            appendLine("Privacy X-Ray Grade: ${input.privacyGrade ?: "N/A"}")
            appendLine("GitHub Release Verification: ${input.updateStatusSummary}")
            if (input.updateHistoryLines.isNotEmpty()) {
                appendLine()
                appendLine("--- Update History ---")
                input.updateHistoryLines.forEach { appendLine(it) }
            }
        }

        val crashBody = input.crashLogText?.takeIf { it.isNotBlank() }
            ?: "No uncaught crashes recorded in local CrashReporter storage."

        ZipOutputStream(outFile.outputStream().buffered()).use { zos ->
            writeZipEntry(zos, "diagnostics_manifest.json", prettyJson.encodeToString(manifest))
            writeZipEntry(zos, "device_and_runtime.txt", runtimeReport)
            writeZipEntry(zos, "security_and_updates.txt", securityAndUpdateReport)
            writeZipEntry(zos, "crash_log.txt", crashBody)
        }
        return outFile
    }

    private fun writeZipEntry(zos: ZipOutputStream, name: String, content: String) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(content.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }
}
