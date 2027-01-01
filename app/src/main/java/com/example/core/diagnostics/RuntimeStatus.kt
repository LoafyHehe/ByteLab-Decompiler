package com.example.core.diagnostics

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import com.example.core.nativecore.FastCppBridge
import com.example.core.nativecore.NativeBridge
import com.example.core.nativecore.ZigBridge

data class RuntimeStatusReport(
    val isDebugBuild: Boolean = false,
    val nativeCoreLoaded: Boolean = false,
    val cppFastLoaded: Boolean = false,
    val zigKernelLoaded: Boolean = false,
    val executedNativeOps: Set<String> = emptySet(),
    val supportedAbis: List<String> = emptyList(),
    val packageName: String = "",
    val checkedAtMs: Long = 0L
)

/**
 * Lightweight runtime diagnostics for ByteLab's open-source build.
 * Replaces active anti-RE / self-decompilation blocking (archived in extras/anti-re-toolkit/).
 */
object RuntimeStatus {
    fun snapshot(context: Context): RuntimeStatusReport {
        val isDebug = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (NativeBridge.isAvailable) {
            runCatching { NativeBridge.diagnosticsJson() }
        }
        return RuntimeStatusReport(
            isDebugBuild = isDebug,
            nativeCoreLoaded = NativeBridge.isAvailable,
            cppFastLoaded = FastCppBridge.isAvailable,
            zigKernelLoaded = ZigBridge.isAvailable,
            executedNativeOps = NativeBridge.executedNativeOperations(),
            supportedAbis = Build.SUPPORTED_ABIS?.toList().orEmpty(),
            packageName = context.packageName,
            checkedAtMs = System.currentTimeMillis()
        )
    }
}
