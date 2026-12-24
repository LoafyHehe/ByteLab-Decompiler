package com.example.ui.screens

import android.annotation.SuppressLint
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AlertRose
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.ProvenanceEmerald

private data class ConsoleLogLine(
    val level: String,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis()
)

/**
 * Android Code Execution Console.
 * Executes ONLY user-confirmed JavaScript inside an isolated sandboxed WebView
 * (no file access, no content access, no network origins). Native compilers
 * (Python, Node, Java, Rust, C/C++, PowerShell) run on ByteLab Desktop.
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CodeConsoleScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var code by remember {
        mutableStateOf(
            "console.log('ByteLab isolated JS sandbox');\n" +
                "const sum = [10, 20, 30].reduce((a, b) => a + b, 0);\n" +
                "console.info('Result:', sum);"
        )
    }
    var showConfirm by remember { mutableStateOf(false) }
    var lastElapsedMs by remember { mutableLongStateOf(0L) }
    var statusText by remember { mutableStateOf("Ready (isolated sandbox)") }
    val logs = remember { mutableStateListOf<ConsoleLogLine>() }

    val webView = remember(context) {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.domStorageEnabled = false
            settings.databaseEnabled = false
            settings.blockNetworkLoads = true
            settings.javaScriptCanOpenWindowsAutomatically = false
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                    consoleMessage?.let { cm ->
                        val lvl = when (cm.messageLevel()) {
                            ConsoleMessage.MessageLevel.ERROR -> "ERROR"
                            ConsoleMessage.MessageLevel.WARNING -> "WARN"
                            ConsoleMessage.MessageLevel.LOG -> "LOG"
                            ConsoleMessage.MessageLevel.DEBUG -> "DEBUG"
                            else -> "INFO"
                        }
                        logs.add(ConsoleLogLine(lvl, cm.message()))
                    }
                    return true
                }
            }
            loadDataWithBaseURL("about:blank", "<html><body></body></html>", "text/html", "UTF-8", null)
        }
    }

    DisposableEffect(webView) {
        onDispose {
            runCatching {
                webView.stopLoading()
                webView.destroy()
            }
        }
    }

    fun executeApprovedJs() {
        val started = System.nanoTime()
        statusText = "Running…"
        val wrapped = """
            (function() {
              try {
                const __res = (function() {
                  $code
                })();
                if (__res !== undefined) { console.log("=>", String(__res)); }
                return "EXIT:0";
              } catch (e) {
                console.error((e && e.stack) ? e.stack : String(e));
                return "EXIT:1";
              }
            })();
        """.trimIndent()
        webView.evaluateJavascript(wrapped) { exitResult ->
            val elapsed = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(1L)
            lastElapsedMs = elapsed
            val exitCode = if (exitResult?.contains("EXIT:0") == true) 0 else 1
            statusText = "Exit $exitCode • ${elapsed}ms"
            logs.add(ConsoleLogLine("SYS", "Process finished with exit code $exitCode in ${elapsed}ms"))
        }
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            icon = { Icon(Icons.Rounded.Security, contentDescription = null, tint = SignalAmber) },
            title = { Text("Confirm Sandboxed Execution") },
            text = {
                Text(
                    "Run this JavaScript snippet inside ByteLab's isolated WebView sandbox? File access, DOM storage, and network requests are disabled."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirm = false
                        executeApprovedJs()
                    },
                    modifier = Modifier.testTag("console_confirm_run_button")
                ) { Text("Run Snippet") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) { Text("Cancel") }
            }
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Code Execution Console", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(statusText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("console_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            logs.clear()
                            webView.loadDataWithBaseURL("about:blank", "<html><body></body></html>", "text/html", "UTF-8", null)
                            statusText = "Sandbox reset"
                        },
                        modifier = Modifier.testTag("console_reset_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Reset sandbox")
                    }
                    IconButton(onClick = { logs.clear() }, modifier = Modifier.testTag("console_clear_button")) {
                        Icon(Icons.Rounded.ClearAll, contentDescription = "Clear output")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(
                        "Android runs user-approved JavaScript only (no file/network access). Native compilers (Python, Node, Java, Rust, C/C++, PowerShell) require ByteLab Desktop.",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }

            OutlinedTextField(
                value = code,
                onValueChange = { code = it },
                label = { Text("JavaScript (Isolated WebView Sandbox)") },
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                minLines = 6,
                maxLines = 12,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("console_code_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (lastElapsedMs > 0) "Last run: ${lastElapsedMs}ms" else "No execution yet",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { logs.clear() }) { Text("Clear Logs") }
                    Button(
                        onClick = { showConfirm = true },
                        modifier = Modifier.testTag("console_run_button")
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Run")
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
                if (logs.isEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(16.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            "Console output will appear here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(logs) { line ->
                            val color = when (line.level) {
                                "ERROR" -> AlertRose
                                "WARN" -> SignalAmber
                                "SYS" -> ProvenanceEmerald
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                            Text(
                                text = "[${line.level}] ${line.text}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = color
                            )
                        }
                    }
                }
            }
        }
    }
}
