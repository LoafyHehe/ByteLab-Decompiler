package com.example.core.security

import java.util.Locale

/**
 * Performs lightweight intra-file static taint & contextual data-flow analysis.
 *
 * Design principles:
 * 1. Never flag an API call (e.g. Discord webhook, HttpClient, ClipboardManager) solely by keyword.
 * 2. Track sensitive data sources through variable assignments, transforms (Base64/AES/Zip), and sanitizers
 *    down to network, storage, or command execution sinks.
 * 3. Distinguish ordinary diagnostics/crash telemetry from unauthorized credential, cookie, token,
 *    keystroke, or private-file harvesting.
 */
object ContextualDataFlowAnalyzer {

    private enum class TaintKind(val label: String) {
        CREDENTIALS("Passwords / Saved Logins / DPAPI"),
        COOKIES_TOKENS("Browser Cookies / Auth Tokens"),
        KEYSTROKES("Keystrokes / Accessibility Input"),
        CLIPBOARD("Clipboard Contents"),
        PRIVATE_FILES("Private User Files / SSH / Cloud Keys"),
        DEVICE_PII("SMS / Contacts / Location PII"),
        BENIGN_TELEMETRY("Crash Trace / App Diagnostic Telemetry")
    }

    private data class TaintedVar(
        val kinds: MutableSet<TaintKind> = LinkedHashSet(),
        val sourceLine: Int,
        val sourceSnippet: String,
        val transforms: MutableList<String> = ArrayList(),
        var hasSanitizer: Boolean = false,
        var hasUserConsentHint: Boolean = false
    )

    private val assignRegex = Regex("""(?:(?:val|var|let|const|final|static|string|byte\[\]|var)\s+)*([A-Za-z_][A-Za-z0-9_]{1,40})\s*=\s*(.+)""")

    private val credentialSourceTokens = listOf(
        "login data", "cryptunprotectdata", "protecteddata.unprotect", "os_crypt", "encrypted_key",
        "logins.json", "password_value", "getpassword", "savedpassword", "credentials", "passwd"
    )
    private val cookieTokenSourceTokens = listOf(
        "local state", "cookies", "local storage\\leveldb", "leveldb", "discordcanary", "discordptb",
        "dqw4w9wgxcq", "tdata", "auth_token", "sessiontoken", "refresh_token", "bearer ", "cookiejar"
    )
    private val keyloggerSourceTokens = listOf(
        "setwindowshookex", "wh_keyboard_ll", "getasynckeystate", "getkeystate",
        "type_view_text_changed", "onkeyevent", "onkeydown", "inputmethodservice"
    )
    private val clipboardSourceTokens = listOf(
        "getprimaryclip", "addprimaryclipchangedlistener", "clipboard.gettext", "clipboardmanager"
    )
    private val privateFileSourceTokens = listOf(
        ".ssh/id_rsa", ".aws/credentials", ".kube/config", "wallet.dat", "metamask",
        "specialfolder.desktop", "specialfolder.mydocuments", "searchfiles(", "directory.getfiles"
    )
    private val piiSourceTokens = listOf(
        "content://sms", "telephony.sms", "calllog.calls", "contactscontract", "getlastknownlocation"
    )

    private val benignTelemetryTokens = listOf(
        "stacktrace", "uncaughtexceptionhandler", "crashreport", "crash_report", "crashlog",
        "exception", "throwable", "appversion", "errormessage", "bugreport", "diagnostic",
        "healthcheck", "telemetry", "feedback", "changelog", "statusupdate"
    )
    private val sanitizerTokens = listOf("redact", "mask", "anonymize", "sanitize", "stripsecrets")
    private val consentTokens = listOf("userconsent", "askuser", "confirm", "dialog", "optin", "userapproved", "feedbackdialog")

    private val webhookSinkTokens = listOf(
        "discord.com/api/webhooks", "discordapp.com/api/webhooks", "api.telegram.org/bot", "slack.com/services/"
    )
    private val networkSinkTokens = listOf(
        "httpclient", "postasync", "uploadfile", "uploaddata", "httpurlconnection", "okhttpclient",
        "webclient", "retrofit", "smtpclient", "ftpwebrequest", "senddocument", "urlopen", "requests.post"
    )
    private val commandSinkTokens = listOf(
        "processbuilder", "runtime.getruntime().exec", "process.start", "shellexecute",
        "cmd.exe", "powershell", "/bin/sh", "-encodedcommand", "createprocess"
    )
    private val dynamicLoaderSinkTokens = listOf(
        "dexclassloader", "inmemorydexclassloader", "assembly.load", "virtualallocex", "writeprocessmemory", "createremotethread"
    )
    private val persistenceSinkTokens = listOf(
        "currentversion\\run", "currentversion\\\\run", "schtasks", "registertaskdefinition",
        "boot_completed", "setcomponentenabledsetting", "component_enabled_state_disabled"
    )

    private val transformTokens = listOf(
        "tobase64" to "Base64 Encode",
        "base64" to "Base64 Transform",
        "xor" to "XOR Transform",
        "aes" to "AES Transform",
        "encrypt" to "Encryption",
        "decrypt" to "Decryption",
        "zip" to "Archive Compression",
        "json" to "JSON Serialization",
        "sqlite" to "SQLite Extraction",
        "substring" to "String Slicing",
        "append" to "Buffer Accumulation"
    )

    fun analyzeFileContent(
        filePath: String,
        content: String,
        threatDb: ThreatDatabaseRepository,
        sensitivity: ScanSensitivity,
        findingPrefix: String = "ctx"
    ): List<ThreatFinding> {
        if (content.isBlank()) return emptyList()
        val findings = ArrayList<ThreatFinding>()
        val lines = content.lineSequence().take(4000).toList()
        val taintedVars = LinkedHashMap<String, TaintedVar>(64)

        val fileGlobalSources = LinkedHashSet<TaintKind>()
        val fileBenignHints = LinkedHashSet<String>()
        var fileHasConsent = false
        var fileHasSanitizer = false

        // Track whole-file benign indicators & sensitive sources
        for ((idx, rawLine) in lines.withIndex()) {
            val lineNum = idx + 1
            val lower = rawLine.lowercase(Locale.ROOT)
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("//") || trimmed.startsWith("#")) continue

            val detectedSources = detectSources(lower)
            fileGlobalSources.addAll(detectedSources)

            val hasBenign = benignTelemetryTokens.any { lower.contains(it) }
            if (hasBenign) {
                benignTelemetryTokens.filter { lower.contains(it) }.take(2).forEach { fileBenignHints.add(it) }
            }
            if (consentTokens.any { lower.contains(it) }) fileHasConsent = true
            if (sanitizerTokens.any { lower.contains(it) }) fileHasSanitizer = true

            // Track assignment propagation: LHS = RHS
            val assignMatch = assignRegex.find(trimmed)
            if (assignMatch != null) {
                val lhs = assignMatch.groupValues[1]
                val rhs = assignMatch.groupValues[2]
                val rhsLower = rhs.lowercase(Locale.ROOT)

                val combinedKinds = LinkedHashSet<TaintKind>(detectedSources)
                if (hasBenign && detectedSources.isEmpty()) {
                    combinedKinds.add(TaintKind.BENIGN_TELEMETRY)
                }
                val transforms = LinkedHashSet<String>()
                var inheritedSanitizer = sanitizerTokens.any { rhsLower.contains(it) }
                var inheritedConsent = consentTokens.any { rhsLower.contains(it) }

                for ((varName, tv) in taintedVars) {
                    if (containsIdentifier(rhs, varName)) {
                        combinedKinds.addAll(tv.kinds)
                        transforms.addAll(tv.transforms)
                        if (tv.hasSanitizer) inheritedSanitizer = true
                        if (tv.hasUserConsentHint) inheritedConsent = true
                    }
                }
                for ((tok, label) in transformTokens) {
                    if (rhsLower.contains(tok)) transforms.add(label)
                }

                if (combinedKinds.isNotEmpty()) {
                    taintedVars[lhs] = TaintedVar(
                        kinds = combinedKinds,
                        sourceLine = lineNum,
                        sourceSnippet = trimmed.take(160),
                        transforms = transforms.toMutableList(),
                        hasSanitizer = inheritedSanitizer,
                        hasUserConsentHint = inheritedConsent
                    )
                }
            }

            // Evaluate sinks on current line
            val isWebhookSink = webhookSinkTokens.any { lower.contains(it) }
            val isNetworkSink = isWebhookSink || networkSinkTokens.any { lower.contains(it) }
            val isCommandSink = commandSinkTokens.any { lower.contains(it) }
            val isLoaderSink = dynamicLoaderSinkTokens.any { lower.contains(it) }
            val isPersistSink = persistenceSinkTokens.any { lower.contains(it) }

            if (!isNetworkSink && !isCommandSink && !isLoaderSink && !isPersistSink) continue

            // Find what tainted variables or nearby context flow into this sink
            val flowingVars = taintedVars.entries.filter { (varName, _) ->
                containsIdentifier(trimmed, varName)
            }
            val nearbyWindowLower = buildNearbyContext(lines, idx, radius = 6).lowercase(Locale.ROOT)
            val nearbySources = detectSources(nearbyWindowLower)
            val nearbyBenign = benignTelemetryTokens.any { nearbyWindowLower.contains(it) } ||
                flowingVars.any { TaintKind.BENIGN_TELEMETRY in it.value.kinds }

            val flowingSensitiveKinds = LinkedHashSet<TaintKind>()
            val transformChain = LinkedHashSet<String>()
            var earliestSourceSnippet = trimmed.take(140)
            var sinkHasSanitizer = fileHasSanitizer || sanitizerTokens.any { nearbyWindowLower.contains(it) }
            var sinkHasConsent = fileHasConsent || consentTokens.any { nearbyWindowLower.contains(it) }

            for ((_, tv) in flowingVars) {
                tv.kinds.filter { it != TaintKind.BENIGN_TELEMETRY }.forEach { flowingSensitiveKinds.add(it) }
                transformChain.addAll(tv.transforms)
                earliestSourceSnippet = tv.sourceSnippet
                if (tv.hasSanitizer) sinkHasSanitizer = true
                if (tv.hasUserConsentHint) sinkHasConsent = true
            }
            flowingSensitiveKinds.addAll(nearbySources)
            for ((tok, label) in transformTokens) {
                if (nearbyWindowLower.contains(tok)) transformChain.add(label)
            }

            val ruleMatches = threatDb.findMatchingSummariesForText("$nearbyWindowLower $lower", maxMatches = 4)
            val matchedIds = ruleMatches.map { it.id }

            // Contextual Classification Decision
            if (isWebhookSink || isNetworkSink) {
                val sinkLabel = if (isWebhookSink) "Discord / Telegram / Chat Webhook" else "Outbound HTTP / Socket Sink"
                val maliciousKinds = flowingSensitiveKinds.filter { it != TaintKind.BENIGN_TELEMETRY }

                if (maliciousKinds.isNotEmpty()) {
                    // Sensitive data directly traced to exfiltration sink!
                    val isCredentialOrToken = TaintKind.CREDENTIALS in maliciousKinds || TaintKind.COOKIES_TOKENS in maliciousKinds
                    val isKeylogger = TaintKind.KEYSTROKES in maliciousKinds
                    val isClipboard = TaintKind.CLIPBOARD in maliciousKinds
                    val category = when {
                        isCredentialOrToken -> ThreatCategory.CREDENTIAL_STEALER
                        isKeylogger -> ThreatCategory.KEYLOGGER
                        isClipboard -> ThreatCategory.CLIPBOARD_HARVESTER
                        else -> ThreatCategory.DATA_EXFILTRATION
                    }
                    var confidence = if (isWebhookSink) 86 else 78
                    if (flowingVars.isNotEmpty()) confidence += 7
                    if (transformChain.isNotEmpty()) confidence += 4
                    if (maliciousKinds.size >= 2) confidence += 4
                    if (sinkHasConsent) confidence -= 15
                    if (sinkHasSanitizer) confidence -= 10
                    confidence = confidence.coerceIn(45, 98)

                    val severity = when {
                        confidence >= 85 && (isCredentialOrToken || isKeylogger || isWebhookSink) -> ThreatSeverity.CRITICAL
                        confidence >= 65 -> ThreatSeverity.HIGH
                        else -> ThreatSeverity.MEDIUM
                    }
                    val disposition = if (confidence >= 80 && !sinkHasConsent) {
                        ThreatDisposition.CONFIRMED_MALICIOUS
                    } else {
                        ThreatDisposition.SUSPICIOUS_BEHAVIOR
                    }

                    val sourceDesc = maliciousKinds.joinToString(" + ") { it.label }
                    findings.add(
                        ThreatFinding(
                            id = "${findingPrefix}_net_$lineNum",
                            classification = category,
                            disposition = disposition,
                            severity = severity,
                            confidencePct = confidence,
                            confidenceLevel = ConfidenceLevel.fromPercent(confidence),
                            title = "${category.label} via $sinkLabel",
                            affectedFile = filePath,
                            lineNumber = lineNum,
                            codeExcerpt = trimmed.take(200),
                            explanation = "Sensitive data ($sourceDesc) is collected and traced through ${transformChain.ifEmpty { listOf("direct payload assembly") }.joinToString(" -> ")} into $sinkLabel.",
                            whySuspicious = "Sensitive user credentials, tokens, or private data originate locally without explicit user-approved diagnostic context and flow directly to an external transmission endpoint.",
                            supportingIndicators = buildList {
                                add("Source: $sourceDesc ($earliestSourceSnippet)")
                                if (transformChain.isNotEmpty()) add("Transforms: ${transformChain.joinToString(", ")}")
                                add("Sink: $sinkLabel")
                                if (!sinkHasConsent) add("No explicit user consent flow detected nearby")
                            },
                            legitimateExplanations = listOf(
                                "User-initiated encrypted vault export or developer security audit tool (only if explicitly authorized by the device owner)."
                            ),
                            recommendedAction = "Do not execute outside an isolated disposable sandbox; verify destination ownership and inspect all credential access paths.",
                            matchedRuleIds = matchedIds.ifEmpty { listOf("EXFIL-001", "CRED-001") },
                            dataFlowTrace = DataFlowTrace(
                                sourceLabel = earliestSourceSnippet,
                                sourceKind = sourceDesc,
                                transformSteps = transformChain.toList(),
                                sinkLabel = trimmed.take(120),
                                sinkKind = sinkLabel,
                                userAuthorizedHint = sinkHasConsent,
                                benignContextNotes = emptyList()
                            )
                        )
                    )
                } else if (isWebhookSink && (nearbyBenign || fileBenignHints.isNotEmpty()) && fileGlobalSources.isEmpty()) {
                    // Explicitly recognize benign Discord webhook crash/telemetry logging!
                    findings.add(
                        ThreatFinding(
                            id = "${findingPrefix}_benign_$lineNum",
                            classification = ThreatCategory.BENIGN_CONTEXT_NOTE,
                            disposition = ThreatDisposition.BENIGN_CONTEXT,
                            severity = ThreatSeverity.INFO,
                            confidencePct = 12,
                            confidenceLevel = ConfidenceLevel.LOW,
                            title = "Benign Webhook Diagnostic / Crash Logging",
                            affectedFile = filePath,
                            lineNumber = lineNum,
                            codeExcerpt = trimmed.take(200),
                            explanation = "Outbound webhook communication appears to carry ordinary diagnostic or crash telemetry (${fileBenignHints.ifEmpty { listOf("exception/telemetry") }.joinToString(", ")}) with no sensitive credential, cookie, token, or file-harvesting sources traced.",
                            whySuspicious = "Webhook URLs are dual-use and commonly misused by infostealers, so ByteLab inspected upstream data sources before classifying.",
                            supportingIndicators = listOf(
                                "Webhook sink present without credential/token/keylogger data sources",
                                "Benign telemetry markers: ${fileBenignHints.ifEmpty { listOf("diagnostic metadata") }.joinToString(", ")}"
                            ),
                            legitimateExplanations = listOf(
                                "Standard application crash reporting, version update telemetry, or user-submitted bug feedback."
                            ),
                            recommendedAction = "No malware action required; verify telemetry payload remains free of PII and tokens.",
                            matchedRuleIds = matchedIds.ifEmpty { listOf("BEH-002") },
                            dataFlowTrace = DataFlowTrace(
                                sourceLabel = fileBenignHints.firstOrNull() ?: "Diagnostic / crash metadata",
                                sourceKind = TaintKind.BENIGN_TELEMETRY.label,
                                transformSteps = transformChain.toList(),
                                sinkLabel = trimmed.take(120),
                                sinkKind = sinkLabel,
                                userAuthorizedHint = sinkHasConsent,
                                benignContextNotes = listOf("No sensitive credential/cookie/keystroke source linked to this sink.")
                            )
                        )
                    )
                } else if (isWebhookSink && fileGlobalSources.isNotEmpty()) {
                    // Webhook in same file as sensitive sources, even without direct intra-line variable link
                    val sourceDesc = fileGlobalSources.joinToString(" + ") { it.label }
                    val confidence = if (sinkHasConsent) 52 else 74
                    findings.add(
                        ThreatFinding(
                            id = "${findingPrefix}_corr_$lineNum",
                            classification = ThreatCategory.DATA_EXFILTRATION,
                            disposition = ThreatDisposition.SUSPICIOUS_BEHAVIOR,
                            severity = if (confidence >= 65) ThreatSeverity.HIGH else ThreatSeverity.MEDIUM,
                            confidencePct = confidence,
                            confidenceLevel = ConfidenceLevel.fromPercent(confidence),
                            title = "Co-located Sensitive Harvesting & Webhook Sink",
                            affectedFile = filePath,
                            lineNumber = lineNum,
                            codeExcerpt = trimmed.take(200),
                            explanation = "File both accesses sensitive resources ($sourceDesc) and invokes an external webhook endpoint.",
                            whySuspicious = "Sensitive data access in the same module as a chat webhook commonly indicates staged harvesting even when routed through helper classes.",
                            supportingIndicators = listOf("File-level sources: $sourceDesc", "Webhook sink at line $lineNum"),
                            legitimateExplanations = listOf("Separated crash logger within an admin tool; verify whether sensitive objects are serialized into the webhook payload."),
                            recommendedAction = "Trace helper methods in $filePath to confirm sensitive data is never passed into the webhook payload.",
                            matchedRuleIds = matchedIds.ifEmpty { listOf("EXFIL-001") },
                            dataFlowTrace = DataFlowTrace(
                                sourceLabel = sourceDesc,
                                sourceKind = sourceDesc,
                                transformSteps = transformChain.toList(),
                                sinkLabel = trimmed.take(120),
                                sinkKind = sinkLabel,
                                userAuthorizedHint = sinkHasConsent
                            )
                        )
                    )
                }
            }

            if (isCommandSink) {
                val hasRemoteInput = flowingVars.any { (_, tv) ->
                    tv.kinds.isNotEmpty() || nearbyWindowLower.contains("socket") || nearbyWindowLower.contains("tcpclient") || nearbyWindowLower.contains("http")
                } || nearbyWindowLower.contains("redirectstandardinput") || nearbyWindowLower.contains("encodedcommand") || nearbyWindowLower.contains("windowstyle.hidden")

                val confidence = when {
                    hasRemoteInput && (nearbyWindowLower.contains("socket") || nearbyWindowLower.contains("tcp") || nearbyWindowLower.contains("encodedcommand")) -> 90
                    hasRemoteInput -> 72
                    else -> 36
                }
                if (confidence >= sensitivity.thresholdPct) {
                    findings.add(
                        ThreatFinding(
                            id = "${findingPrefix}_cmd_$lineNum",
                            classification = if (hasRemoteInput) ThreatCategory.RAT else ThreatCategory.REMOTE_COMMAND_EXEC,
                            disposition = if (confidence >= 85) ThreatDisposition.CONFIRMED_MALICIOUS else if (confidence >= 55) ThreatDisposition.SUSPICIOUS_BEHAVIOR else ThreatDisposition.INCONCLUSIVE,
                            severity = when {
                                confidence >= 85 -> ThreatSeverity.CRITICAL
                                confidence >= 65 -> ThreatSeverity.HIGH
                                else -> ThreatSeverity.LOW
                            },
                            confidencePct = confidence,
                            confidenceLevel = ConfidenceLevel.fromPercent(confidence),
                            title = if (hasRemoteInput) "Remote / Hidden Command Shell Execution" else "Local OS Process Execution",
                            affectedFile = filePath,
                            lineNumber = lineNum,
                            codeExcerpt = trimmed.take(200),
                            explanation = if (hasRemoteInput) {
                                "Spawns a system shell or hidden interpreter linked to remote network streams or encoded/hidden execution flags."
                            } else {
                                "Invokes an OS process directly; no remote socket redirection observed in immediate local scope."
                            },
                            whySuspicious = "Arbitrary command execution is frequently used by RATs and staged droppers when fed remote input or hidden flags.",
                            supportingIndicators = listOfNotNull(
                                "Command API on line $lineNum",
                                if (nearbyWindowLower.contains("socket") || nearbyWindowLower.contains("tcp")) "Network stream in surrounding block" else null,
                                if (nearbyWindowLower.contains("hidden") || nearbyWindowLower.contains("encodedcommand")) "Hidden / encoded shell invocation flag" else null
                            ),
                            legitimateExplanations = listOf(
                                "Developer CLI wrapper, local archive tool, or system diagnostic utility executing fixed static commands."
                            ),
                            recommendedAction = "Inspect how command arguments are constructed; verify no untrusted network data reaches the command string.",
                            matchedRuleIds = matchedIds.ifEmpty { listOf("RAT-001", "OBF-002") }
                        )
                    )
                }
            }

            if (isLoaderSink) {
                val decodedOrRemote = nearbyWindowLower.contains("http") || nearbyWindowLower.contains("xor") ||
                    nearbyWindowLower.contains("base64") || nearbyWindowLower.contains("decrypt") ||
                    nearbyWindowLower.contains("virtualallocex") || nearbyWindowLower.contains("writeprocessmemory")
                val confidence = if (decodedOrRemote) 84 else 42
                if (confidence >= sensitivity.thresholdPct) {
                    findings.add(
                        ThreatFinding(
                            id = "${findingPrefix}_ldr_$lineNum",
                            classification = ThreatCategory.TROJAN_BACKDOOR,
                            disposition = if (confidence >= 80) ThreatDisposition.CONFIRMED_MALICIOUS else ThreatDisposition.INCONCLUSIVE,
                            severity = if (confidence >= 80) ThreatSeverity.CRITICAL else ThreatSeverity.MEDIUM,
                            confidencePct = confidence,
                            confidenceLevel = ConfidenceLevel.fromPercent(confidence),
                            title = if (decodedOrRemote) "Staged Reflective / Dynamic Payload Loader" else "Dynamic Code / Assembly Loader",
                            affectedFile = filePath,
                            lineNumber = lineNum,
                            codeExcerpt = trimmed.take(200),
                            explanation = "Loads executable code or injects memory dynamically at runtime via $trimmed.",
                            whySuspicious = "Dynamic loaders paired with decryption or remote fetch bypass static signature scanning and sandbox validation.",
                            supportingIndicators = listOfNotNull(
                                "Dynamic load sink at line $lineNum",
                                if (decodedOrRemote) "Correlated with decryption, encoding, or remote fetch" else null
                            ),
                            legitimateExplanations = listOf(
                                "Plugin host architecture, enterprise module loader, or game mod / debugger tool."
                            ),
                            recommendedAction = "Inspect the byte buffer origin before trusting or executing the binary.",
                            matchedRuleIds = matchedIds.ifEmpty { listOf("TROJ-001", "API-001") }
                        )
                    )
                }
            }

            if (isPersistSink) {
                val stealthPaired = nearbyWindowLower.contains("disabled") || nearbyWindowLower.contains("appdata") ||
                    nearbyWindowLower.contains("hidden") || fileGlobalSources.isNotEmpty()
                val confidence = if (stealthPaired) 76 else 40
                if (confidence >= sensitivity.thresholdPct) {
                    findings.add(
                        ThreatFinding(
                            id = "${findingPrefix}_pers_$lineNum",
                            classification = ThreatCategory.PERSISTENCE,
                            disposition = if (confidence >= 65) ThreatDisposition.SUSPICIOUS_BEHAVIOR else ThreatDisposition.INCONCLUSIVE,
                            severity = if (confidence >= 65) ThreatSeverity.HIGH else ThreatSeverity.LOW,
                            confidencePct = confidence,
                            confidenceLevel = ConfidenceLevel.fromPercent(confidence),
                            title = "Persistence / Startup Auto-Launch Hook",
                            affectedFile = filePath,
                            lineNumber = lineNum,
                            codeExcerpt = trimmed.take(200),
                            explanation = "Registers auto-start behavior via Windows Run keys, Scheduled Tasks, or Android boot/component manipulation.",
                            whySuspicious = "Persistence combined with hidden UI state or credential access keeps malware active across reboots.",
                            supportingIndicators = listOfNotNull(
                                "Persistence mechanism at line $lineNum",
                                if (stealthPaired) "Combined with stealth or sensitive data access" else null
                            ),
                            legitimateExplanations = listOf(
                                "Standard alarm/sync service, cloud drive client, or optional 'Launch at startup' setting."
                            ),
                            recommendedAction = "Verify whether startup registration is user-configurable and transparently disclosed.",
                            matchedRuleIds = matchedIds.ifEmpty { listOf("PERS-001", "PERS-002") }
                        )
                    )
                }
            }
        }

        // Fallback correlation if file implements a standalone keylogger or clipboard hijacker without an inline sink
        if (findings.none { it.disposition != ThreatDisposition.BENIGN_CONTEXT }) {
            if (TaintKind.KEYSTROKES in fileGlobalSources && fileGlobalSources.size >= 1) {
                val hasWindowCorrelation = content.lowercase(Locale.ROOT).let {
                    it.contains("getforegroundwindow") || it.contains("toUnicode".lowercase(Locale.ROOT)) || it.contains("password")
                }
                val conf = if (hasWindowCorrelation) 72 else 48
                if (conf >= sensitivity.thresholdPct) {
                    findings.add(
                        ThreatFinding(
                            id = "${findingPrefix}_key_corr",
                            classification = ThreatCategory.KEYLOGGER,
                            disposition = if (conf >= 65) ThreatDisposition.SUSPICIOUS_BEHAVIOR else ThreatDisposition.INCONCLUSIVE,
                            severity = if (conf >= 65) ThreatSeverity.HIGH else ThreatSeverity.MEDIUM,
                            confidencePct = conf,
                            confidenceLevel = ConfidenceLevel.fromPercent(conf),
                            title = "Keyboard Input Hook / Keystroke Polling Routine",
                            affectedFile = filePath,
                            lineNumber = 1,
                            codeExcerpt = lines.firstOrNull { l -> keyloggerSourceTokens.any { l.lowercase(Locale.ROOT).contains(it) } }?.trim()?.take(180) ?: "",
                            explanation = "Uses low-level keyboard hooks or polling APIs capable of capturing user input across application boundaries.",
                            whySuspicious = "Monitoring keyboard state outside normal UI event handlers is characteristic of keyloggers.",
                            supportingIndicators = listOf("Keylogger API pattern detected in $filePath"),
                            legitimateExplanations = listOf("Game input controller, global hotkey utility, or accessibility keyboard."),
                            recommendedAction = "Check downstream handlers for captured keys and verify no password fields or network sinks are attached.",
                            matchedRuleIds = listOf("KEY-001", "KEY-002")
                        )
                    )
                }
            }
        }

        return findings.distinctBy { "${it.classification}:${it.affectedFile}:${it.lineNumber}" }
    }

    private fun detectSources(lower: String): Set<TaintKind> {
        val out = LinkedHashSet<TaintKind>()
        if (credentialSourceTokens.any { lower.contains(it) }) out.add(TaintKind.CREDENTIALS)
        if (cookieTokenSourceTokens.any { lower.contains(it) }) out.add(TaintKind.COOKIES_TOKENS)
        if (keyloggerSourceTokens.any { lower.contains(it) }) out.add(TaintKind.KEYSTROKES)
        if (clipboardSourceTokens.any { lower.contains(it) }) out.add(TaintKind.CLIPBOARD)
        if (privateFileSourceTokens.any { lower.contains(it) }) out.add(TaintKind.PRIVATE_FILES)
        if (piiSourceTokens.any { lower.contains(it) }) out.add(TaintKind.DEVICE_PII)
        return out
    }

    private fun buildNearbyContext(lines: List<String>, centerIdx: Int, radius: Int): String {
        val from = (centerIdx - radius).coerceAtLeast(0)
        val to = (centerIdx + radius).coerceAtMost(lines.lastIndex)
        return buildString {
            for (i in from..to) {
                append(lines[i]).append('\n')
            }
        }
    }

    private fun containsIdentifier(line: String, identifier: String): Boolean {
        if (identifier.length < 2 || !line.contains(identifier)) return false
        var idx = line.indexOf(identifier)
        while (idx >= 0) {
            val leftOk = idx == 0 || !line[idx - 1].isLetterOrDigit() && line[idx - 1] != '_'
            val end = idx + identifier.length
            val rightOk = end >= line.length || !line[end].isLetterOrDigit() && line[end] != '_'
            if (leftOk && rightOk) return true
            idx = line.indexOf(identifier, startIndex = idx + 1)
        }
        return false
    }
}
