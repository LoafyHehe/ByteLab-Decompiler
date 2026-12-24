package com.example.core.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Pure-JVM Virtual Machine configuration, snapshot, and validation models
 * shared between ByteLab Desktop (real QEMU execution) and Android (profile management
 * with honest OS hypervisor restriction notice).
 */
@Serializable
enum class VmArchitecture(val label: String, val qemuBinary: String) {
    X86_64("x86_64 (64-bit PC)", "qemu-system-x86_64"),
    AARCH64("ARM64 (aarch64)", "qemu-system-aarch64")
}

@Serializable
enum class VmNetworkMode(val label: String, val description: String) {
    NONE("Disconnected", "No virtual NIC attached (safest for untrusted samples)."),
    ISOLATED_USER("Isolated NAT", "User-mode NAT with restrict=on (blocks external internet)."),
    USER_NAT("User NAT", "Standard QEMU user-mode NAT allowing outbound connections.")
}

@Serializable
enum class VmRuntimeStatus(val label: String) {
    STOPPED("Stopped"),
    STARTING("Starting"),
    RUNNING("Running"),
    PAUSED("Paused"),
    ERROR("Error"),
    UNSUPPORTED_HOST("Host Restricted")
}

@Serializable
data class VmSnapshotInfo(
    val id: String,
    val name: String,
    val createdAtMs: Long,
    val sizeLabel: String = ""
)

@Serializable
data class VmProfile(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String,
    val arch: VmArchitecture = VmArchitecture.X86_64,
    val cpuCores: Int = 2,
    val memoryMb: Int = 2048,
    val diskSizeGb: Int = 16,
    val diskPath: String? = null,
    val isoPath: String? = null,
    val networkMode: VmNetworkMode = VmNetworkMode.ISOLATED_USER,
    val status: VmRuntimeStatus = VmRuntimeStatus.STOPPED,
    val lastError: String? = null,
    val snapshots: List<VmSnapshotInfo> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis()
)

object VmProfileValidator {
    const val MIN_CORES = 1
    const val MAX_CORES = 16
    const val MIN_RAM_MB = 256
    const val MAX_RAM_MB = 32768
    const val MIN_DISK_GB = 2
    const val MAX_DISK_GB = 256

    fun validate(profile: VmProfile): String? {
        if (profile.name.isBlank()) return "VM name cannot be empty."
        if (profile.cpuCores !in MIN_CORES..MAX_CORES) return "CPU cores must be between $MIN_CORES and $MAX_CORES."
        if (profile.memoryMb !in MIN_RAM_MB..MAX_RAM_MB) return "RAM must be between $MIN_RAM_MB MB and $MAX_RAM_MB MB."
        if (profile.diskSizeGb !in MIN_DISK_GB..MAX_DISK_GB) return "Disk size must be between $MIN_DISK_GB GB and $MAX_DISK_GB GB."
        return null
    }
}

class VmProfileStore(private val storeFile: File) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    fun loadAll(): List<VmProfile> {
        if (!storeFile.exists() || !storeFile.isFile) return emptyList()
        return runCatching {
            json.decodeFromString<List<VmProfile>>(storeFile.readText(Charsets.UTF_8))
        }.getOrDefault(emptyList())
    }

    fun saveAll(profiles: List<VmProfile>) {
        storeFile.parentFile?.mkdirs()
        storeFile.writeText(json.encodeToString(profiles), Charsets.UTF_8)
    }
}
