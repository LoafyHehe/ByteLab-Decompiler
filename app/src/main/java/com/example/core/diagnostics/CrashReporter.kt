package com.example.core.diagnostics

import android.content.Context
import android.os.Build
import com.example.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Zero-permission on-device crash recorder so users without ADB/USB debugging
 * can view and copy the exact exception and stack trace on the next launch.
 */
object CrashReporter {
    private const val CRASH_FILE_NAME = "last_crash.txt"
    private const val MAX_REPORT_CHARS = 8_000

    @Volatile
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        val appContext = context.applicationContext
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val report = formatReport(
                    threadName = thread.name,
                    throwable = throwable,
                    appVersion = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    deviceInfo = "${Build.MANUFACTURER} ${Build.MODEL} (API ${Build.VERSION.SDK_INT})"
                )
                crashFile(appContext).writeText(report, Charsets.UTF_8)
            }
            previousHandler?.uncaughtException(thread, throwable)
        }
        installed = true
    }

    fun readLastCrash(context: Context): String? = runCatching {
        val file = crashFile(context)
        if (!file.exists() || !file.canRead()) return@runCatching null
        file.readText(Charsets.UTF_8).trim().takeIf { it.isNotEmpty() }
    }.getOrNull()

    fun clearLastCrash(context: Context) {
        runCatching {
            val file = crashFile(context)
            if (file.exists()) file.delete()
        }
    }

    internal fun saveReport(context: Context, report: String) {
        runCatching {
            crashFile(context).writeText(report.take(MAX_REPORT_CHARS), Charsets.UTF_8)
        }
    }

    internal fun formatReport(
        threadName: String,
        throwable: Throwable,
        appVersion: String,
        deviceInfo: String,
        timestampMs: Long = System.currentTimeMillis()
    ): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(Date(timestampMs))
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val full = buildString {
            appendLine("ByteLab Crash Report")
            appendLine("Time    : $stamp")
            appendLine("Version : $appVersion")
            appendLine("Device  : $deviceInfo")
            appendLine("Thread  : $threadName")
            appendLine("Error   : ${throwable.javaClass.name}: ${throwable.message.orEmpty()}")
            appendLine()
            append(sw.toString())
        }
        return if (full.length > MAX_REPORT_CHARS) {
            full.take(MAX_REPORT_CHARS) + "\n…(truncated)"
        } else {
            full
        }
    }

    private fun crashFile(context: Context): File =
        File(context.applicationContext.filesDir, CRASH_FILE_NAME)
}
