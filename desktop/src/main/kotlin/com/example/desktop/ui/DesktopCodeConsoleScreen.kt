package com.example.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.desktop.DesktopCodeRunner

@Composable
fun DesktopCodeConsoleScreen(
    onBack: () -> Unit
) {
    val toolchains = remember { DesktopCodeRunner.detectToolchains() }
    var selected by remember {
        mutableStateOf(toolchains.firstOrNull { it.available } ?: toolchains.first())
    }
    var code by remember(selected.id) {
        mutableStateOf(defaultSnippetFor(selected.id))
    }
    var stdinInput by remember { mutableStateOf("") }
    var activeSession by remember { mutableStateOf<DesktopCodeRunner.ExecutionSession?>(null) }
    var showConfirm by remember { mutableStateOf(false) }
    var statusLine by remember { mutableStateOf("Idle") }
    val logs = remember { mutableStateListOf<DesktopCodeRunner.ConsoleEntry>() }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("Confirm Code Execution") },
            text = {
                Text("Execute this ${selected.displayName} snippet in an isolated temporary directory on your host computer? Never run untrusted code without reviewing it.")
            },
            confirmButton = {
                Button(onClick = {
                    showConfirm = false
                    statusLine = "Running ${selected.displayName}…"
                    val session = DesktopCodeRunner.startSession(
                        toolchain = selected,
                        sourceCode = code,
                        timeoutSeconds = 30L,
                        onOutput = { entry -> logs.add(entry) },
                        onComplete = { exitCode, elapsedMs ->
                            activeSession = null
                            statusLine = "Exit $exitCode • ${elapsedMs}ms"
                        }
                    )
                    activeSession = session
                }) { Text("Run Now") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) { Text("Cancel") }
            }
        )
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Code Execution Console", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Real host runtimes • Status: $statusLine", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedButton(onClick = {
                activeSession?.let { DesktopCodeRunner.killSession(it.id) }
                onBack()
            }) { Text("Back") }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            toolchains.forEach { tc ->
                FilterChip(
                    selected = selected.id == tc.id,
                    onClick = { selected = tc },
                    label = { Text(if (tc.available) tc.displayName else "${tc.displayName} (missing)") }
                )
            }
        }

        selected.versionLine?.let {
            Text("Detected: $it", style = MaterialTheme.typography.labelSmall, color = Color(0xFF10B981))
        }

        OutlinedTextField(
            value = code,
            onValueChange = { code = it },
            label = { Text("Source Code (${selected.displayName})") },
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            minLines = 7,
            maxLines = 14,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = { showConfirm = true },
                enabled = selected.available && activeSession == null
            ) { Text("Run") }
            if (activeSession != null) {
                Button(
                    onClick = {
                        activeSession?.let { DesktopCodeRunner.killSession(it.id) }
                        activeSession = null
                        statusLine = "Killed by user"
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444))
                ) { Text("Kill") }
            }
            OutlinedButton(onClick = { logs.clear() }) { Text("Clear Output") }
            Spacer(Modifier.weight(1f))
            if (activeSession != null) {
                OutlinedTextField(
                    value = stdinInput,
                    onValueChange = { stdinInput = it },
                    placeholder = { Text("stdin…") },
                    singleLine = true,
                    modifier = Modifier.width(220.dp)
                )
                OutlinedButton(onClick = {
                    val s = activeSession ?: return@OutlinedButton
                    DesktopCodeRunner.sendStdin(s.id, stdinInput) { logs.add(it) }
                    stdinInput = ""
                }) { Text("Send") }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(logs) { entry ->
                    val col = when (entry.stream) {
                        "STDERR" -> Color(0xFFEF4444)
                        "SYS" -> Color(0xFF10B981)
                        "STDIN" -> Color(0xFF3B82F6)
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                    Text("[${entry.stream}] ${entry.text}", color = col, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

private fun defaultSnippetFor(id: String): String = when (id) {
    "python" -> "print('Hello from ByteLab Desktop Python')\nprint(sum(range(1, 11)))"
    "node" -> "console.log('Hello from ByteLab Desktop Node');\nconsole.log([1,2,3,4].reduce((a,b)=>a+b,0));"
    "java" -> "public class Main {\n  public static void main(String[] args) {\n    System.out.println(\"Hello from ByteLab Desktop Java\");\n  }\n}"
    "rust" -> "fn main() {\n    println!(\"Hello from ByteLab Desktop Rust\");\n}"
    "c" -> "#include <stdio.h>\nint main() { printf(\"Hello from ByteLab Desktop C\\n\"); return 0; }"
    "cpp" -> "#include <iostream>\nint main() { std::cout << \"Hello from ByteLab Desktop C++\\n\"; return 0; }"
    else -> "Write-Output 'Hello from ByteLab Desktop Shell'"
}
