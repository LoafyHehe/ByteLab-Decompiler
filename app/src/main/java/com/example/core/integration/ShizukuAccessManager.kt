package com.example.core.integration

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import rikka.shizuku.Shizuku

/**
 * Optional Shizuku UserService integration for read-only artifact inspection on authorized devices.
 * Distinguishes installed, running, permission granted, privileged service connected, and SAF fallback.
 * Never requires root or Shizuku — SAF and PackageManager remain primary zero-permission paths.
 */
class ShizukuAccessManager(private val context: Context?) {

    enum class Status(val label: String) {
        NOT_INSTALLED("Not installed • SAF active"),
        INSTALLED_NOT_RUNNING("Installed (not running)"),
        RUNNING_PERMISSION_REQUIRED("Running (permission needed)"),
        PERMISSION_GRANTED_DISCONNECTED("Granted (service disconnected)"),
        SERVICE_CONNECTED("Privileged service connected"),
        FALLBACK_SAF("SAF fallback active")
    }

    data class AccessSnapshot(
        val status: Status,
        val isShizukuInstalled: Boolean,
        val isBinderRunning: Boolean,
        val isPermissionGranted: Boolean,
        val isServiceConnected: Boolean,
        val isSafFallbackActive: Boolean
    )

    data class ShizukuFileStat(
        val path: String,
        val exists: Boolean,
        val isFile: Boolean,
        val isDirectory: Boolean,
        val canRead: Boolean,
        val sizeBytes: Long,
        val lastModifiedMs: Long
    )

    private val _status = MutableStateFlow(Status.FALLBACK_SAF)
    val status: StateFlow<Status> = _status.asStateFlow()

    private val _snapshot = MutableStateFlow(
        AccessSnapshot(
            status = Status.FALLBACK_SAF,
            isShizukuInstalled = false,
            isBinderRunning = false,
            isPermissionGranted = false,
            isServiceConnected = false,
            isSafFallbackActive = true
        )
    )
    val snapshot: StateFlow<AccessSnapshot> = _snapshot.asStateFlow()

    @Volatile
    private var fileService: IByteLabFileService? = null

    @Volatile
    private var serviceBound = false

    private var registered = false

    private val userServiceArgs: Shizuku.UserServiceArgs? by lazy {
        val ctx = context ?: return@lazy null
        Shizuku.UserServiceArgs(
            ComponentName(ctx.packageName, ByteLabShizukuUserService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("file_service")
            .debuggable(BuildConfig.DEBUG)
            .version(1)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            fileService = if (service != null && service.isBinderAlive) {
                IByteLabFileService.Stub.asInterface(service)
            } else {
                null
            }
            serviceBound = fileService != null
            refreshStatus()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            fileService = null
            serviceBound = false
            refreshStatus()
        }
    }

    private val binderListener = Shizuku.OnBinderReceivedListener {
        val current = refreshStatus()
        if (current == Status.PERMISSION_GRANTED_DISCONNECTED) {
            bindUserService()
        }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        fileService = null
        serviceBound = false
        refreshStatus()
    }

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        if (grantResult == PackageManager.PERMISSION_GRANTED) {
            refreshStatus()
            bindUserService()
        } else {
            unbindUserService()
            publish(
                installed = isShizukuPackageInstalled(),
                binderAlive = isBinderAliveSafe(),
                preV11 = isPreV11Safe(),
                permissionGranted = false,
                connected = false
            )
        }
    }

    fun register() {
        if (registered) return
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionListener)
            registered = true
            val next = refreshStatus()
            if (next == Status.PERMISSION_GRANTED_DISCONNECTED) {
                bindUserService()
            }
        }.onFailure {
            publish(
                installed = isShizukuPackageInstalled(),
                binderAlive = false,
                preV11 = false,
                permissionGranted = false,
                connected = false
            )
        }
    }

    fun unregister() {
        unbindUserService()
        if (!registered) return
        runCatching {
            Shizuku.removeBinderReceivedListener(binderListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(permissionListener)
            registered = false
        }
    }

    fun refreshStatus(): Status {
        val installed = isShizukuPackageInstalled()
        val binderAlive = isBinderAliveSafe()
        val preV11 = if (binderAlive) isPreV11Safe() else false
        val granted = if (binderAlive && !preV11) isPermissionGrantedSafe() else false
        val connected = granted && serviceBound && (fileService?.asBinder()?.isBinderAlive == true)
        if (!granted && serviceBound) {
            unbindUserService()
        }
        return publish(installed, binderAlive, preV11, granted, connected)
    }

    fun requestPermission(requestCode: Int = REQUEST_CODE_SHIZUKU): Boolean {
        val st = refreshStatus()
        if (st == Status.PERMISSION_GRANTED_DISCONNECTED) {
            return bindUserService()
        }
        if (st != Status.RUNNING_PERMISSION_REQUIRED) return false
        return runCatching {
            Shizuku.requestPermission(requestCode)
            true
        }.getOrDefault(false)
    }

    fun bindUserService(): Boolean {
        val args = userServiceArgs ?: return false
        if (!isBinderAliveSafe() || isPreV11Safe() || !isPermissionGrantedSafe()) {
            refreshStatus()
            return false
        }
        if (serviceBound && fileService?.asBinder()?.isBinderAlive == true) {
            refreshStatus()
            return true
        }
        return runCatching {
            Shizuku.bindUserService(args, serviceConnection)
            true
        }.getOrElse {
            fileService = null
            serviceBound = false
            refreshStatus()
            false
        }
    }

    fun unbindUserService() {
        val args = userServiceArgs
        val wasConnected = serviceBound || fileService != null
        fileService = null
        serviceBound = false
        if (wasConnected && args != null && isBinderAliveSafe()) {
            runCatching { Shizuku.unbindUserService(args, serviceConnection, true) }
        }
        if (wasConnected) refreshStatus()
    }

    suspend fun statFile(path: String): ShizukuFileStat? = withContext(Dispatchers.IO) {
        val svc = activeServiceOrNull() ?: return@withContext null
        val raw = runCatching { svc.getFileStatJson(path) }.getOrNull() ?: return@withContext null
        runCatching {
            val obj = JSONObject(raw)
            if (!obj.optBoolean("ok", false)) return@runCatching null
            ShizukuFileStat(
                path = obj.optString("path", path),
                exists = obj.optBoolean("exists", false),
                isFile = obj.optBoolean("isFile", false),
                isDirectory = obj.optBoolean("isDirectory", false),
                canRead = obj.optBoolean("canRead", false),
                sizeBytes = obj.optLong("sizeBytes", 0L),
                lastModifiedMs = obj.optLong("lastModifiedMs", 0L)
            )
        }.getOrNull()
    }

    suspend fun readFileChunk(path: String, offset: Long, maxBytes: Int): ByteArray? =
        withContext(Dispatchers.IO) {
            val svc = activeServiceOrNull() ?: return@withContext null
            runCatching { svc.readFileChunk(path, offset, maxBytes) }.getOrNull()
        }

    /**
     * Opens a read-only ParcelFileDescriptor via the bound Shizuku UserService.
     * Caller MUST close the returned descriptor via `.use { ... }`.
     */
    suspend fun openReadOnlyFd(path: String): ParcelFileDescriptor? = withContext(Dispatchers.IO) {
        val svc = activeServiceOrNull() ?: return@withContext null
        runCatching { svc.openReadOnlyFd(path) }.getOrNull()
    }

    fun activeAccessSummary(): String = when (_status.value) {
        Status.SERVICE_CONNECTED -> "Shizuku privileged file service connected (SAF fallback ready)"
        Status.PERMISSION_GRANTED_DISCONNECTED -> "Shizuku authorized — connecting file service or use SAF"
        Status.RUNNING_PERMISSION_REQUIRED -> "Shizuku running — tap to authorize or continue with SAF"
        Status.INSTALLED_NOT_RUNNING -> "Shizuku installed but not running — using SAF & PackageManager"
        Status.NOT_INSTALLED -> "Shizuku not installed — using zero-permission SAF & PackageManager"
        Status.FALLBACK_SAF -> "Using zero-permission SAF & PackageManager fallback"
    }

    private fun activeServiceOrNull(): IByteLabFileService? {
        val svc = fileService ?: return null
        if (!runCatching { svc.asBinder().isBinderAlive }.getOrDefault(false)) {
            fileService = null
            serviceBound = false
            refreshStatus()
            return null
        }
        return svc
    }

    private fun publish(
        installed: Boolean,
        binderAlive: Boolean,
        preV11: Boolean,
        permissionGranted: Boolean,
        connected: Boolean
    ): Status {
        val st = computeStatus(installed, binderAlive, preV11, permissionGranted, connected)
        _status.value = st
        _snapshot.value = AccessSnapshot(
            status = st,
            isShizukuInstalled = installed,
            isBinderRunning = binderAlive && !preV11,
            isPermissionGranted = permissionGranted,
            isServiceConnected = connected,
            isSafFallbackActive = st != Status.SERVICE_CONNECTED
        )
        return st
    }

    private fun isShizukuPackageInstalled(): Boolean {
        val ctx = context ?: return false
        return runCatching {
            ctx.packageManager.getPackageInfo(SHIZUKU_PACKAGE_NAME, 0)
            true
        }.getOrDefault(false)
    }

    private fun isBinderAliveSafe(): Boolean =
        runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    private fun isPreV11Safe(): Boolean =
        runCatching { Shizuku.isPreV11() }.getOrDefault(false)

    private fun isPermissionGrantedSafe(): Boolean =
        runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }
            .getOrDefault(false)

    companion object {
        const val REQUEST_CODE_SHIZUKU = 4201
        const val SHIZUKU_PACKAGE_NAME = "moe.shizuku.privileged.api"

        /**
         * Pure lifecycle resolver for deterministic testing across all Shizuku states.
         */
        fun computeStatus(
            installed: Boolean,
            binderAlive: Boolean,
            preV11: Boolean,
            permissionGranted: Boolean,
            serviceConnected: Boolean
        ): Status = when {
            !installed && !binderAlive -> Status.NOT_INSTALLED
            !binderAlive || preV11 -> Status.INSTALLED_NOT_RUNNING
            !permissionGranted -> Status.RUNNING_PERMISSION_REQUIRED
            !serviceConnected -> Status.PERMISSION_GRANTED_DISCONNECTED
            else -> Status.SERVICE_CONNECTED
        }
    }
}
