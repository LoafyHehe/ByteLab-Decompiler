package com.example.desktop

import com.example.core.engine.VmArchitecture
import com.example.core.engine.VmNetworkMode
import com.example.core.engine.VmProfile
import com.example.core.engine.VmProfileStore
import com.example.core.engine.VmRuntimeStatus
import com.example.core.engine.VmSnapshotInfo
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Real QEMU virtualization manager for ByteLab Desktop.
 * Detects host QEMU binaries (`qemu-system-x86_64`, `qemu-system-aarch64`, `qemu-img`)
 * and hardware acceleration (`whpx`, `kvm`, `hvf`, `tcg`). Never simulates fake OS boots.
 */
object DesktopQemuManager {

    data class QemuHostCapabilities(
        val qemuX86Path: String?,
        val qemuArmPath: String?,
        val qemuImgPath: String?,
        val accelerationBackend: String,
        val versionSummary: String?
    ) {
        val isReady: Boolean get() = qemuImgPath != null && (qemuX86Path != null || qemuArmPath != null)
    }

    private val isWindows = System.getProperty("os.name").orEmpty().contains("win", ignoreCase = true)
    private val runningProcesses = ConcurrentHashMap<String, Process>()
    private val vmDir = File(System.getProperty("user.home"), ".bytelab/vms").apply { mkdirs() }
    val store = VmProfileStore(File(vmDir, "profiles.json"))

    fun detectHost(): QemuHostCapabilities {
        val x86 = findBinary("qemu-system-x86_64")
        val arm = findBinary("qemu-system-aarch64")
        val img = findBinary("qemu-img")
        val os = System.getProperty("os.name").orEmpty().lowercase()
        val accel = when {
            os.contains("win") -> "whpx (fallback: tcg)"
            os.contains("mac") -> "hvf (fallback: tcg)"
            File("/dev/kvm").exists() -> "kvm"
            else -> "tcg (software emulation)"
        }
        val ver = (x86 ?: arm)?.let { bin ->
            runCatching {
                val p = ProcessBuilder(bin, "--version").redirectErrorStream(true).start()
                if (p.waitFor(2, TimeUnit.SECONDS)) p.inputStream.bufferedReader().readLine()?.take(90) else null
            }.getOrNull()
        }
        return QemuHostCapabilities(x86, arm, img, accel, ver)
    }

    fun isRunning(vmId: String): Boolean = runningProcesses[vmId]?.isAlive == true

    fun createDiskIfNeeded(profile: VmProfile, caps: QemuHostCapabilities): Result<VmProfile> {
        val existingPath = profile.diskPath?.let { File(it) }
        if (existingPath != null && existingPath.exists()) return Result.success(profile)
        val qemuImg = caps.qemuImgPath
            ?: return Result.failure(IllegalStateException("qemu-img not found. Install QEMU and ensure it is in PATH."))
        val diskFile = File(vmDir, "${profile.id}.qcow2")
        return runCatching {
            val proc = ProcessBuilder(qemuImg, "create", "-f", "qcow2", diskFile.absolutePath, "${profile.diskSizeGb}G")
                .redirectErrorStream(true)
                .start()
            val output = proc.inputStream.bufferedReader().readText()
            if (!proc.waitFor(15, TimeUnit.SECONDS) || proc.exitValue() != 0) {
                error("qemu-img failed: ${output.take(300)}")
            }
            profile.copy(diskPath = diskFile.absolutePath)
        }
    }

    fun startVm(
        profile: VmProfile,
        caps: QemuHostCapabilities,
        onExit: (Int) -> Unit = {}
    ): Result<VmProfile> {
        if (isRunning(profile.id)) return Result.success(profile.copy(status = VmRuntimeStatus.RUNNING))
        val bin = when (profile.arch) {
            VmArchitecture.X86_64 -> caps.qemuX86Path
            VmArchitecture.AARCH64 -> caps.qemuArmPath
        } ?: return Result.failure(
            IllegalStateException("${profile.arch.qemuBinary} not found. Install QEMU on your computer to run VMs.")
        )

        val prepared = if (!profile.isoPath.isNullOrBlank() || profile.diskPath != null) {
            createDiskIfNeeded(profile, caps).getOrElse { return Result.failure(it) }
        } else {
            createDiskIfNeeded(profile, caps).getOrElse { return Result.failure(it) }
        }

        val cmd = ArrayList<String>()
        cmd.add(bin)
        cmd.addAll(listOf("-name", prepared.name))
        cmd.addAll(listOf("-smp", prepared.cpuCores.toString()))
        cmd.addAll(listOf("-m", prepared.memoryMb.toString()))
        val os = System.getProperty("os.name").orEmpty().lowercase()
        when {
            os.contains("win") -> cmd.addAll(listOf("-accel", "whpx", "-accel", "tcg"))
            os.contains("mac") -> cmd.addAll(listOf("-accel", "hvf", "-accel", "tcg"))
            File("/dev/kvm").exists() -> cmd.addAll(listOf("-accel", "kvm", "-accel", "tcg"))
            else -> cmd.addAll(listOf("-accel", "tcg"))
        }
        prepared.diskPath?.let { disk ->
            cmd.addAll(listOf("-drive", "file=$disk,format=qcow2,if=virtio"))
        }
        prepared.isoPath?.takeIf { it.isNotBlank() && File(it).exists() }?.let { iso ->
            cmd.addAll(listOf("-cdrom", iso, "-boot", "order=dc"))
        }
        when (prepared.networkMode) {
            VmNetworkMode.NONE -> cmd.addAll(listOf("-nic", "none"))
            VmNetworkMode.ISOLATED_USER -> cmd.addAll(listOf("-netdev", "user,id=net0,restrict=on", "-device", "virtio-net-pci,netdev=net0"))
            VmNetworkMode.USER_NAT -> cmd.addAll(listOf("-netdev", "user,id=net0", "-device", "virtio-net-pci,netdev=net0"))
        }

        return runCatching {
            val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
            runningProcesses[prepared.id] = proc
            Thread {
                val exit = runCatching { proc.waitFor() }.getOrDefault(-1)
                runningProcesses.remove(prepared.id)
                onExit(exit)
            }.apply { isDaemon = true; start() }
            prepared.copy(status = VmRuntimeStatus.RUNNING, lastError = null)
        }
    }

    fun stopVm(vmId: String) {
        runningProcesses.remove(vmId)?.let { proc ->
            runCatching { proc.destroy() }
            if (!proc.waitFor(3, TimeUnit.SECONDS)) {
                runCatching { proc.destroyForcibly() }
            }
        }
    }

    fun createSnapshot(profile: VmProfile, snapshotName: String, caps: QemuHostCapabilities): Result<VmProfile> {
        val qemuImg = caps.qemuImgPath
            ?: return Result.failure(IllegalStateException("qemu-img not installed."))
        val disk = profile.diskPath?.takeIf { File(it).exists() }
            ?: return Result.failure(IllegalStateException("No virtual disk exists yet for ${profile.name}."))
        val safeName = snapshotName.replace(Regex("""[^A-Za-z0-9._-]"""), "_").ifBlank { "snap_${System.currentTimeMillis()}" }
        return runCatching {
            val proc = ProcessBuilder(qemuImg, "snapshot", "-c", safeName, disk).redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader().readText()
            if (!proc.waitFor(15, TimeUnit.SECONDS) || proc.exitValue() != 0) {
                error("Snapshot failed: ${out.take(240)}")
            }
            val snap = VmSnapshotInfo(id = UUID.randomUUID().toString().take(8), name = safeName, createdAtMs = System.currentTimeMillis())
            profile.copy(snapshots = profile.snapshots + snap)
        }
    }

    fun deleteVmFiles(profile: VmProfile) {
        stopVm(profile.id)
        profile.diskPath?.let { runCatching { File(it).delete() } }
    }

    private fun findBinary(name: String): String? {
        val execName = if (isWindows && !name.endsWith(".exe")) "$name.exe" else name
        val pathEnv = System.getenv("PATH").orEmpty()
        for (dir in pathEnv.split(File.pathSeparator)) {
            if (dir.isBlank()) continue
            val candidate = File(dir, execName)
            if (candidate.exists() && candidate.isFile) return candidate.absolutePath
        }
        if (isWindows) {
            val fallbacks = listOf(
                File("C:\\Program Files\\qemu\\$execName"),
                File("C:\\Program Files (x86)\\qemu\\$execName")
            )
            fallbacks.firstOrNull { it.exists() }?.let { return it.absolutePath }
        }
        return null
    }
}
