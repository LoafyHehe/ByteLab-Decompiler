package com.example.core.integration

import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku

/**
 * Optional Shizuku integration layer for enhanced APK access on authorized devices.
 * ByteLab never requires Shizuku or root — SAF document picker and PackageManager
 * remain primary zero-permission fallbacks at all times.
 */
class ShizukuAccessManager(private val context: Context?) {

    enum class Status(val label: String) {
        UNAVAILABLE("Not installed / inactive"),
        PERMISSION_REQUIRED("Available (permission needed)"),
        GRANTED("Authorized"),
        FALLBACK_SAF("SAF / PackageManager fallback")
    }

    private val _status = MutableStateFlow(Status.FALLBACK_SAF)
    val status: StateFlow<Status> = _status.asStateFlow()

    private val binderListener = Shizuku.OnBinderReceivedListener { refreshStatus() }
    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        _status.value = Status.UNAVAILABLE
    }
    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        _status.value = if (grantResult == PackageManager.PERMISSION_GRANTED) {
            Status.GRANTED
        } else {
            Status.FALLBACK_SAF
        }
    }

    private var registered = false

    fun register() {
        if (registered) return
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionListener)
            registered = true
            refreshStatus()
        }.onFailure {
            _status.value = Status.FALLBACK_SAF
        }
    }

    fun unregister() {
        if (!registered) return
        runCatching {
            Shizuku.removeBinderReceivedListener(binderListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(permissionListener)
            registered = false
        }
    }

    fun refreshStatus(): Status {
        val next = runCatching {
            if (!Shizuku.pingBinder()) {
                Status.UNAVAILABLE
            } else if (Shizuku.isPreV11()) {
                Status.UNAVAILABLE
            } else if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                Status.GRANTED
            } else {
                Status.PERMISSION_REQUIRED
            }
        }.getOrDefault(Status.FALLBACK_SAF)
        _status.value = next
        return next
    }

    fun requestPermission(requestCode: Int = REQUEST_CODE_SHIZUKU): Boolean {
        return runCatching {
            if (Shizuku.pingBinder() && Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                Shizuku.requestPermission(requestCode)
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }

    fun activeAccessSummary(): String = when (_status.value) {
        Status.GRANTED -> "Shizuku active (plus SAF fallback)"
        Status.PERMISSION_REQUIRED -> "Shizuku ready — tap to authorize or continue with SAF"
        Status.UNAVAILABLE -> "Shizuku inactive — using SAF & PackageManager"
        Status.FALLBACK_SAF -> "Using zero-permission SAF & PackageManager"
    }

    companion object {
        const val REQUEST_CODE_SHIZUKU = 4201
    }
}
