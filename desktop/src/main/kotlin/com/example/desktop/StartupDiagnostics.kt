package com.example.desktop
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant

object StartupDiagnostics {
    private val logFile: File
        get() = File(
            System.getenv("APPDATA")
                ?: System.getProperty("user.home", "."),
            "ByteLab/logs/startup.log"
        )

    fun install() {
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            record("UNCAUGHT EXCEPTION on thread: ${thread.name}", error)
            previousHandler?.uncaughtException(thread, error)
        }

        record("ByteLab startup handler installed.")
    }

    fun record(message: String, error: Throwable? = null) {
        runCatching {
            logFile.parentFile?.mkdirs()

            val details = if (error != null) {
                StringWriter().also { writer ->
                    error.printStackTrace(PrintWriter(writer))
                }.toString()
            } else {
                ""
            }

            logFile.appendText(
                "\n[${
                    Instant.now()
                }] $message\n$details\n",
                Charsets.UTF_8
            )
        }
    }
}
