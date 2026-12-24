package com.example.desktop

import com.example.desktop.ui.DESKTOP_APP_VERSION
import kotlinx.coroutines.Dispatchers
import java.awt.BorderLayout
import java.awt.Desktop
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import java.util.Locale
import javax.swing.JButton
import javax.swing.JLabel
import javax.swing.JOptionPane
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JTextArea
import javax.swing.SwingUtilities

/**
 * Fail-safe desktop startup diagnostics and crash logger.
 *
 * Writes non-sensitive runtime metadata, initialization milestones, native library status,
 * and uncaught exceptions (including AWT/EDT and background threads) to:
 * - Windows: `%APPDATA%\ByteLab\logs\startup.log`
 * - Linux/macOS: `~/.bytelab/logs/startup.log`
 *
 * No logging operation is ever allowed to throw back into application code.
 * Note: JVM-level native crashes or launcher failures before `main()` runs cannot be caught here;
 * use `ByteLab-Console.exe` or HotSpot `hs_err_pid*.log` for those cases.
 */
object StartupDiagnostics {
    private const val MAX_LOG_BYTES = 2L * 1024L * 1024L
    private const val MAX_STACK_CHARS = 16_000
    private val KNOWN_FLAGS = setOf("--gpu", "--verbose", "--smoke-test")

    private val writeLock = Any()

    @Volatile
    private var verboseConsole: Boolean = false

    @Volatile
    private var installed: Boolean = false

    @Volatile
    private var cleanShutdownMarked: Boolean = false

    @Volatile
    private var windowMarkedVisible: Boolean = false

    @Volatile
    private var shutdownHookRegistered: Boolean = false

    @Volatile
    internal var logFileOverride: File? = null

    fun getLogFile(): File {
        logFileOverride?.let { return it }
        val appData = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
        return if (appData != null) {
            File(appData, "ByteLab/logs/startup.log")
        } else {
            File(System.getProperty("user.home", "."), ".bytelab/logs/startup.log")
        }
    }

    /**
     * Backwards-compatible entry point. Prefer [install]`(args)` when CLI args are available.
     */
    fun install() {
        install(emptyArray())
    }

    fun install(args: Array<String>) {
        if (args.contains("--verbose")) {
            verboseConsole = true
        }
        cleanShutdownMarked = false
        windowMarkedVisible = false

        runCatching {
            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                logError("uncaught:${thread.name}", "Uncaught exception on thread '${thread.name}'", error)
                if (isFatalStartupThread(thread) && !cleanShutdownMarked) {
                    showFatalErrorDialog("thread:${thread.name}", error)
                }
                previousHandler?.uncaughtException(thread, error)
            }
        }

        if (!shutdownHookRegistered) {
            runCatching {
                Runtime.getRuntime().addShutdownHook(
                    Thread(
                        {
                            if (cleanShutdownMarked) {
                                logInfo("shutdown", "ByteLab exited cleanly (windowVisible=$windowMarkedVisible).")
                            } else {
                                logWarn(
                                    "shutdown",
                                    "ByteLab process exiting without clean shutdown marker (windowVisible=$windowMarkedVisible)."
                                )
                            }
                        },
                        "ByteLab-ShutdownLog"
                    )
                )
                shutdownHookRegistered = true
            }
        }

        val wasInstalled = installed
        installed = true
        logStartupBanner(args, reinstalled = wasInstalled)
    }

    /**
     * Ensures the global uncaught exception handler remains active after AWT/Compose initialization.
     */
    fun ensureExceptionHandlerAttached() {
        runCatching {
            val current = Thread.getDefaultUncaughtExceptionHandler()
            if (current == null || !current.javaClass.name.startsWith("com.example.desktop.StartupDiagnostics")) {
                val previous = current
                Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                    logError("uncaught:${thread.name}", "Uncaught exception on thread '${thread.name}'", error)
                    previous?.uncaughtException(thread, error)
                }
            }
        }
    }

    fun logInfo(stage: String, message: String) {
        writeEntry("INFO", stage, message, null)
    }

    fun logWarn(stage: String, message: String, error: Throwable? = null) {
        writeEntry("WARN", stage, message, error)
    }

    fun logError(stage: String, message: String, error: Throwable? = null) {
        writeEntry("ERROR", stage, message, error)
    }

    /**
     * Backwards-compatible log method.
     */
    fun record(message: String, error: Throwable? = null) {
        if (error != null) {
            logError("general", message, error)
        } else {
            logInfo("general", message)
        }
    }

    fun logNativeBridgeStatus(available: Boolean, lastError: String?) {
        if (available) {
            logInfo("native_core", "bytelab_core native library loaded successfully.")
        } else {
            logWarn(
                "native_core",
                "bytelab_core native library unavailable; falling back to pure Kotlin engine. Detail: ${lastError ?: "none"}"
            )
        }
    }

    fun logMainDispatcherStatus(): String {
        val desc = runCatching {
            val main = Dispatchers.Main
            "$main (${main.javaClass.name})"
        }.getOrElse { ex -> "UNAVAILABLE (${ex.javaClass.simpleName}: ${ex.message})" }
        if (desc.contains("missing", ignoreCase = true) || desc.startsWith("UNAVAILABLE")) {
            logError(
                "dispatchers",
                "Dispatchers.Main is NOT available ($desc). Ensure kotlinx-coroutines-swing is packaged!"
            )
        } else {
            logInfo("dispatchers", "Dispatchers.Main resolved to: $desc")
        }
        return desc
    }

    fun logWindowVisible() {
        windowMarkedVisible = true
        logInfo("ui", "Main ByteLab window created and visible.")
    }

    fun markCleanShutdown() {
        cleanShutdownMarked = true
        logInfo("shutdown", "Clean shutdown requested.")
    }

    internal fun sanitizeArgs(args: Array<String>): List<String> {
        return args.map { arg ->
            when {
                arg in KNOWN_FLAGS -> arg
                arg.startsWith("--") -> arg.substringBefore('=') + if (arg.contains('=')) "=<redacted>" else ""
                else -> {
                    val fileName = runCatching { File(arg).name }.getOrDefault("")
                    val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    if (ext.isNotBlank() && ext.length <= 12) "<file:.$ext>" else "<file>"
                }
            }
        }
    }

    fun showFatalErrorDialog(stage: String, error: Throwable) {
        runCatching {
            if (GraphicsEnvironment.isHeadless()) return@runCatching
            val logPath = getLogFile().absolutePath
            val summary = "${error.javaClass.name}: ${error.message ?: "(no message)"}"
            val stackText = formatThrowable(error).take(3500)

            val showBlock = Runnable {
                runCatching {
                    val panel = JPanel(BorderLayout(8, 8))
                    panel.add(
                        JLabel(
                            "<html><b>ByteLab encountered a fatal error during startup ($stage).</b><br/>" +
                                "Log file: <code>${escapeHtml(logPath)}</code></html>"
                        ),
                        BorderLayout.NORTH
                    )
                    val textArea = JTextArea("$summary\n\n$stackText").apply {
                        isEditable = false
                        lineWrap = true
                        wrapStyleWord = true
                        caretPosition = 0
                    }
                    val scrollPane = JScrollPane(textArea).apply {
                        preferredSize = Dimension(560, 260)
                    }
                    panel.add(scrollPane, BorderLayout.CENTER)

                    val openLogsBtn = JButton("Open Logs Folder").apply {
                        addActionListener {
                            runCatching {
                                val dir = getLogFile().parentFile
                                if (dir != null && dir.exists() && Desktop.isDesktopSupported()) {
                                    Desktop.getDesktop().open(dir)
                                }
                            }
                        }
                    }
                    panel.add(openLogsBtn, BorderLayout.SOUTH)

                    JOptionPane.showMessageDialog(
                        null,
                        panel,
                        "ByteLab Startup Error",
                        JOptionPane.ERROR_MESSAGE
                    )
                }
            }

            if (SwingUtilities.isEventDispatchThread()) {
                showBlock.run()
            } else {
                SwingUtilities.invokeAndWait(showBlock)
            }
        }
    }

    private fun logStartupBanner(args: Array<String>, reinstalled: Boolean) {
        val rt = Runtime.getRuntime()
        val maxMb = rt.maxMemory() / (1024L * 1024L)
        val totalMb = rt.totalMemory() / (1024L * 1024L)
        val sanitized = sanitizeArgs(args)
        val banner = buildString {
            appendLine("=== ByteLab Startup Session (v$DESKTOP_APP_VERSION)${if (reinstalled) " [reinstalled]" else ""} ===")
            appendLine("Java      : ${System.getProperty("java.version", "?")} (${System.getProperty("java.vendor", "?")})")
            appendLine("VM        : ${System.getProperty("java.vm.name", "?")} ${System.getProperty("java.vm.version", "?")}")
            appendLine("OS        : ${System.getProperty("os.name", "?")} ${System.getProperty("os.version", "?")} (${System.getProperty("os.arch", "?")})")
            appendLine("Heap      : used/total=${totalMb}MB max=${maxMb}MB")
            appendLine("SkikoAPI  : ${System.getProperty("skiko.renderApi", "<unset>")}")
            appendLine("Java2D    : d3d=${System.getProperty("sun.java2d.d3d", "<unset>")} noddraw=${System.getProperty("sun.java2d.noddraw", "<unset>")}")
            appendLine("Encoding  : ${System.getProperty("file.encoding", "<unset>")}")
            appendLine("Args      : ${if (sanitized.isEmpty()) "(none)" else sanitized.joinToString(" ")}")
            appendLine("LogFile   : ${getLogFile().absolutePath}")
            append("LibPathSet: ${!System.getProperty("java.library.path").isNullOrBlank()}")
        }
        writeEntry("INFO", "startup", banner, null)
    }

    private fun writeEntry(level: String, stage: String, message: String, error: Throwable?) {
        val line = buildString {
            append('[')
            append(Instant.now())
            append("] [")
            append(level)
            append("] [")
            append(stage)
            append("] ")
            append(message)
            if (error != null) {
                append('\n')
                append(formatThrowable(error))
            }
            append('\n')
        }

        if (verboseConsole) {
            runCatching {
                if (level == "ERROR" || level == "WARN") {
                    System.err.print(line)
                    System.err.flush()
                } else {
                    System.out.print(line)
                    System.out.flush()
                }
            }
        }

        synchronized(writeLock) {
            runCatching {
                val target = getLogFile()
                val parent = target.parentFile
                if (parent != null && !parent.exists()) {
                    parent.mkdirs()
                }
                rotateIfNeeded(target)
                target.appendText(line, Charsets.UTF_8)
            }
        }
    }

    private fun rotateIfNeeded(target: File) {
        if (!target.exists() || target.length() < MAX_LOG_BYTES) return
        val backup = File(target.parentFile, "${target.name}.1")
        if (backup.exists()) backup.delete()
        target.renameTo(backup)
    }

    private fun formatThrowable(error: Throwable): String {
        val sw = StringWriter()
        error.printStackTrace(PrintWriter(sw))
        val text = sw.toString()
        return if (text.length > MAX_STACK_CHARS) {
            text.take(MAX_STACK_CHARS) + "\n... (stack trace truncated)"
        } else {
            text
        }
    }

    private fun isFatalStartupThread(thread: Thread): Boolean {
        val name = thread.name.lowercase(Locale.ROOT)
        return name == "main" || name.startsWith("awt-eventqueue")
    }

    private fun escapeHtml(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    internal fun resetForTesting() {
        installed = false
        verboseConsole = false
        cleanShutdownMarked = false
        windowMarkedVisible = false
        logFileOverride = null
    }
}
