package com.example.desktop

import java.io.BufferedWriter
import java.io.File
import java.io.OutputStreamWriter
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Real host runtime detector and isolated process executor for ByteLab Desktop.
 * Supports multi-session execution with interactive stdin, stdout/stderr streaming,
 * timeouts, output byte caps, exit codes, elapsed timing, and explicit termination.
 */
object DesktopCodeRunner {

    data class RuntimeToolchain(
        val id: String,
        val displayName: String,
        val extension: String,
        val binary: String,
        val versionLine: String?,
        val available: Boolean,
        val isCompiled: Boolean
    )

    data class ConsoleEntry(
        val stream: String, // STDOUT, STDERR, SYS, STDIN
        val text: String,
        val timestampMs: Long = System.currentTimeMillis()
    )

    data class ExecutionSession(
        val id: String,
        val runtimeId: String,
        val tempDir: File,
        val process: Process,
        val stdinWriter: BufferedWriter,
        val startedAtMs: Long,
        val running: AtomicBoolean = AtomicBoolean(true)
    )

    private val isWindows = System.getProperty("os.name").orEmpty().contains("win", ignoreCase = true)
    private val activeSessions = ConcurrentHashMap<String, ExecutionSession>()
    private const val MAX_OUTPUT_CHARS = 120_000

    fun detectToolchains(): List<RuntimeToolchain> {
        val candidates = listOf(
            Triple("python", "Python", "py") to listOf("python3", "python"),
            Triple("node", "Node.js (JavaScript)", "js") to listOf("node"),
            Triple("java", "Java (JDK)", "java") to listOf("javac"),
            Triple("rust", "Rust (rustc)", "rs") to listOf("rustc"),
            Triple("c", "C (gcc)", "c") to listOf("gcc"),
            Triple("cpp", "C++ (g++)", "cpp") to listOf("g++"),
            Triple("shell", if (isWindows) "PowerShell" else "Bash", if (isWindows) "ps1" else "sh") to
                if (isWindows) listOf("powershell", "pwsh") else listOf("bash", "sh")
        )
        return candidates.map { (meta, binaries) ->
            val (id, name, ext) = meta
            var foundBin: String? = null
            var foundVer: String? = null
            for (b in binaries) {
                val ver = probeVersion(b)
                if (ver != null) {
                    foundBin = b
                    foundVer = ver
                    break
                }
            }
            RuntimeToolchain(
                id = id,
                displayName = name,
                extension = ext,
                binary = foundBin ?: binaries.first(),
                versionLine = foundVer,
                available = foundBin != null,
                isCompiled = id in setOf("java", "rust", "c", "cpp")
            )
        }
    }

    private fun probeVersion(binary: String): String? {
        return runCatching {
            val flag = when (binary) {
                "powershell", "pwsh" -> "-NoProfile"
                else -> "--version"
            }
            val cmd = if (binary == "powershell" || binary == "pwsh") {
                listOf(binary, flag, "-Command", "\$PSVersionTable.PSVersion.ToString()")
            } else {
                listOf(binary, flag)
            }
            val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val finished = proc.waitFor(2, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return null
            }
            if (proc.exitValue() != 0) return null
            proc.inputStream.bufferedReader().readLine()?.trim()?.take(80)
        }.getOrNull()
    }

    /**
     * Launches user-approved code in a freshly created temporary workspace directory.
     * Streams stdout/stderr callbacks on daemon threads and enforces a wall-clock timeout.
     */
    fun startSession(
        toolchain: RuntimeToolchain,
        sourceCode: String,
        timeoutSeconds: Long = 30L,
        onOutput: (ConsoleEntry) -> Unit,
        onComplete: (exitCode: Int, elapsedMs: Long) -> Unit
    ): ExecutionSession? {
        if (!toolchain.available) {
            onOutput(ConsoleEntry("STDERR", "${toolchain.displayName} is not installed or not in PATH."))
            onComplete(-1, 0L)
            return null
        }

        val sessionId = UUID.randomUUID().toString().take(8)
        val tempDir = Files.createTempDirectory("bytelab_run_$sessionId").toFile()
        val sourceFile = when (toolchain.id) {
            "java" -> File(tempDir, "Main.java")
            else -> File(tempDir, "snippet.${toolchain.extension}")
        }
        sourceFile.writeText(sourceCode, Charsets.UTF_8)

        val startedMs = System.currentTimeMillis()
        val command: List<String> = when (toolchain.id) {
            "python" -> listOf(toolchain.binary, "-u", sourceFile.absolutePath)
            "node" -> listOf(toolchain.binary, sourceFile.absolutePath)
            "shell" -> if (isWindows) {
                listOf(toolchain.binary, "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", sourceFile.absolutePath)
            } else {
                listOf(toolchain.binary, sourceFile.absolutePath)
            }
            "java" -> {
                val compileRes = runCompileStep(listOf("javac", sourceFile.absolutePath), tempDir, onOutput)
                if (compileRes != 0) {
                    val elapsed = System.currentTimeMillis() - startedMs
                    tempDir.deleteRecursively()
                    onComplete(compileRes, elapsed)
                    return null
                }
                listOf("java", "-cp", tempDir.absolutePath, "Main")
            }
            "rust" -> {
                val outBin = File(tempDir, if (isWindows) "snippet.exe" else "snippet")
                val compileRes = runCompileStep(listOf(toolchain.binary, sourceFile.absolutePath, "-o", outBin.absolutePath), tempDir, onOutput)
                if (compileRes != 0) {
                    val elapsed = System.currentTimeMillis() - startedMs
                    tempDir.deleteRecursively()
                    onComplete(compileRes, elapsed)
                    return null
                }
                listOf(outBin.absolutePath)
            }
            "c", "cpp" -> {
                val outBin = File(tempDir, if (isWindows) "snippet.exe" else "snippet")
                val compileRes = runCompileStep(listOf(toolchain.binary, sourceFile.absolutePath, "-o", outBin.absolutePath), tempDir, onOutput)
                if (compileRes != 0) {
                    val elapsed = System.currentTimeMillis() - startedMs
                    tempDir.deleteRecursively()
                    onComplete(compileRes, elapsed)
                    return null
                }
                listOf(outBin.absolutePath)
            }
            else -> {
                onOutput(ConsoleEntry("STDERR", "Unsupported runtime: ${toolchain.id}"))
                tempDir.deleteRecursively()
                onComplete(-1, 0L)
                return null
            }
        }

        val pb = ProcessBuilder(command).directory(tempDir)
        val process = runCatching { pb.start() }.getOrElse { err ->
            onOutput(ConsoleEntry("STDERR", "Failed to start process: ${err.message ?: err::class.simpleName}"))
            tempDir.deleteRecursively()
            onComplete(-1, System.currentTimeMillis() - startedMs)
            return null
        }

        val writer = BufferedWriter(OutputStreamWriter(process.outputStream, Charsets.UTF_8))
        val session = ExecutionSession(
            id = sessionId,
            runtimeId = toolchain.id,
            tempDir = tempDir,
            process = process,
            stdinWriter = writer,
            startedAtMs = startedMs
        )
        activeSessions[sessionId] = session
        onOutput(ConsoleEntry("SYS", "Session $sessionId started (${toolchain.displayName})"))

        var emittedChars = 0
        val lock = Any()
        fun emitCapped(stream: String, line: String) {
            synchronized(lock) {
                if (emittedChars >= MAX_OUTPUT_CHARS) return
                emittedChars += line.length
                if (emittedChars >= MAX_OUTPUT_CHARS) {
                    onOutput(ConsoleEntry("SYS", "Output truncated at $MAX_OUTPUT_CHARS chars."))
                } else {
                    onOutput(ConsoleEntry(stream, line))
                }
            }
        }

        val outThread = Thread {
            runCatching {
                process.inputStream.bufferedReader().forEachLine { emitCapped("STDOUT", it) }
            }
        }.apply { isDaemon = true; start() }

        val errThread = Thread {
            runCatching {
                process.errorStream.bufferedReader().forEachLine { emitCapped("STDERR", it) }
            }
        }.apply { isDaemon = true; start() }

        Thread {
            val finished = process.waitFor(timeoutSeconds.coerceIn(1L, 300L), TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                emitCapped("SYS", "Process terminated after ${timeoutSeconds}s timeout.")
            }
            runCatching { outThread.join(1000) }
            runCatching { errThread.join(1000) }
            session.running.set(false)
            activeSessions.remove(sessionId)
            val exitCode = if (finished) runCatching { process.exitValue() }.getOrDefault(-1) else -2
            val elapsed = System.currentTimeMillis() - startedMs
            runCatching { tempDir.deleteRecursively() }
            onOutput(ConsoleEntry("SYS", "Session $sessionId exited with code $exitCode (${elapsed}ms)"))
            onComplete(exitCode, elapsed)
        }.apply { isDaemon = true; start() }

        return session
    }

    fun sendStdin(sessionId: String, line: String, onOutput: (ConsoleEntry) -> Unit) {
        val session = activeSessions[sessionId] ?: return
        if (!session.running.get()) return
        runCatching {
            session.stdinWriter.write(line)
            session.stdinWriter.newLine()
            session.stdinWriter.flush()
            onOutput(ConsoleEntry("STDIN", "> $line"))
        }.onFailure { err ->
            onOutput(ConsoleEntry("STDERR", "stdin error: ${err.message}"))
        }
    }

    fun killSession(sessionId: String) {
        val session = activeSessions.remove(sessionId) ?: return
        session.running.set(false)
        runCatching { session.process.destroyForcibly() }
        runCatching { session.tempDir.deleteRecursively() }
    }

    private fun runCompileStep(cmd: List<String>, dir: File, onOutput: (ConsoleEntry) -> Unit): Int {
        onOutput(ConsoleEntry("SYS", "Compiling: ${cmd.joinToString(" ")}"))
        val proc = runCatching {
            ProcessBuilder(cmd).directory(dir).redirectErrorStream(true).start()
        }.getOrElse { err ->
            onOutput(ConsoleEntry("STDERR", "Compiler launch failed: ${err.message}"))
            return -1
        }
        val output = proc.inputStream.bufferedReader().readText()
        val done = proc.waitFor(30, TimeUnit.SECONDS)
        if (!done) {
            proc.destroyForcibly()
            onOutput(ConsoleEntry("STDERR", "Compiler timed out after 30s."))
            return -2
        }
        if (output.isNotBlank()) {
            output.lines().take(60).forEach { line ->
                onOutput(ConsoleEntry(if (proc.exitValue() == 0) "STDOUT" else "STDERR", line))
            }
        }
        return proc.exitValue()
    }
}
