package com.example.core.engine

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale
import java.util.zip.GZIPInputStream

/**
 * Pure-JVM Deobfuscation & Multi-Layer String Decryptor Engine (#13).
 * Infers semantic rename suggestions for R8/ProGuard/ConfuserEx identifiers and
 * decrypts repeating-key XOR, Caesar/ROT-N, nested Base64, hex, and GZIP payloads.
 */
object DeobfuscationEngine {

    data class RenameSuggestion(
        val obfuscatedName: String,
        val suggestedName: String,
        val kind: String,
        val reason: String,
        val confidence: Float
    )

    data class DeobfuscationReport(
        val originalClassName: String,
        val obfuscatedTokenCount: Int,
        val suggestions: List<RenameSuggestion>,
        val rewrittenPreview: String
    )

    data class MultiLayerDecryptCandidate(
        val method: String,
        val keyHint: String,
        val plaintext: String,
        val score: Int
    )

    private val OBFUSCATED_IDENT = Regex("""\b(_0x[0-9a-fA-F]{3,}|[a-z]{1,2}|[A-Z]\d{2,4}|f\d+[a-zA-Z0-9]{0,4}|[a-z]\d{1,3})\b""")
    private val METHOD_DECL = Regex("""(?:public|private|protected|internal|fun|static|\s)+([A-Za-z0-9_<>$]+)\s*\([^)]*\)""")
    private val QUOTED_LITERAL_REGEX = Regex(""""([A-Za-z0-9+/=]{12,}|(?:[0-9a-fA-F]{2}){6,})"|"([^"\\]*\\(?:x[0-9a-fA-F]{2}|u[0-9a-fA-F]{4})[^"]*)"""")

    /**
     * Inspects decompiled Java/Kotlin/C#/Smali/JS source and builds semantic rename suggestions
     * plus an annotated preview with inferred identifier names and decoded strings applied.
     */
    fun analyzeAndSuggestRenames(code: String, className: String = "ObfuscatedClass"): DeobfuscationReport {
        if (code.isBlank()) {
            return DeobfuscationReport(className, 0, emptyList(), "")
        }
        val sample = if (code.length > 400_000) code.substring(0, 400_000) else code
        val suggestions = LinkedHashMap<String, RenameSuggestion>()

        // 1. Class-level semantic inference from superclass, interfaces, and string literals
        val simpleClass = className.substringAfterLast('.').substringBefore('$')
        if (ExplorerOrganizer.isObfuscatedClassName(simpleClass)) {
            val inferredClass = inferClassPurpose(sample)
            if (inferredClass != null) {
                suggestions[simpleClass] = RenameSuggestion(
                    obfuscatedName = simpleClass,
                    suggestedName = inferredClass.first,
                    kind = "Class",
                    reason = inferredClass.second,
                    confidence = 0.86f
                )
            }
        }

        // 2. Method-level inference from body API usage / string literals
        val lines = sample.lines()
        for (i in lines.indices) {
            val line = lines[i].trim()
            val m = METHOD_DECL.find(line) ?: continue
            val mName = m.groupValues[1]
            if (mName.length > 3 && !Regex("""^(?:_0x[0-9a-fA-F]+|[A-Za-z]\d+)$""").matches(mName)) continue
            if (mName in setOf("if", "for", "while", "get", "set", "run", "add", "put", "map", "log", "to", "of", "on")) continue

            val block = lines.subList(i, minOf(lines.size, i + 18)).joinToString("\n")
            val inferred = inferMethodPurpose(block, mName)
            if (inferred != null && !suggestions.containsKey(mName)) {
                suggestions[mName] = RenameSuggestion(
                    obfuscatedName = mName,
                    suggestedName = inferred.first,
                    kind = "Method",
                    reason = inferred.second,
                    confidence = 0.78f
                )
            }
        }

        // 3. Field / variable frequency scan for remaining short or _0x JS symbols
        val obfTokens = OBFUSCATED_IDENT.findAll(sample).map { it.value }.toSet()
        val lower = sample.lowercase(Locale.US)
        if ("retrofit" in lower || "okhttp" in lower || "fetch(" in lower || "xmlhttprequest" in lower) {
            obfTokens.firstOrNull { !suggestions.containsKey(it) && (it.length <= 2 || it.startsWith("_0x")) && it !in listOf("i", "j", "k", "id", "io") }?.let { tok ->
                suggestions[tok] = RenameSuggestion(tok, "apiClient", "Field/Var", "Co-occurs with HTTP/Network calls", 0.68f)
            }
        }
        if ("cipher" in lower || "secretkeyspec" in lower || "cryptojs" in lower) {
            obfTokens.firstOrNull { !suggestions.containsKey(it) && (it.length <= 2 || it.startsWith("_0x")) && it !in listOf("i", "j", "k", "iv") }?.let { tok ->
                suggestions[tok] = RenameSuggestion(tok, "cryptoHelper", "Field/Var", "Co-occurs with crypto / Cipher", 0.70f)
            }
        }

        var rewritten = sample.take(400_000)
        for ((obf, sug) in suggestions) {
            rewritten = rewritten.replace(Regex("""\b${Regex.escape(obf)}\b"""), "${sug.suggestedName} /*$obf*/")
        }
        rewritten = annotateDecodedStringLiterals(rewritten)

        val header = buildString {
            appendLine("// ByteLab Heuristic Deobfuscator (#13) — $className")
            appendLine("// Suggested ${suggestions.size} semantic rename(s) across ${obfTokens.size} short/obfuscated symbols")
            suggestions.values.take(20).forEach { s ->
                appendLine("//   ${s.kind}: ${s.obfuscatedName} -> ${s.suggestedName} (${(s.confidence * 100).toInt()}%, ${s.reason})")
            }
            appendLine()
        }

        return DeobfuscationReport(
            originalClassName = className,
            obfuscatedTokenCount = obfTokens.size,
            suggestions = suggestions.values.toList(),
            rewrittenPreview = header + rewritten
        )
    }

    private fun annotateDecodedStringLiterals(code: String): String {
        var count = 0
        return QUOTED_LITERAL_REGEX.replace(code) { m ->
            if (count >= 120) return@replace m.value
            val b64OrHex = m.groupValues[1]
            val jsEsc = m.groupValues[2]
            val decoded = when {
                b64OrHex.isNotEmpty() -> {
                    val hexBytes = decodeHexOrNull(b64OrHex)
                    val candidateBytes = hexBytes ?: runCatching {
                        if (b64OrHex.length % 4 == 0 || b64OrHex.endsWith("=")) {
                            Base64.getDecoder().decode(b64OrHex)
                        } else null
                    }.getOrNull()
                    if (candidateBytes != null && candidateBytes.size >= 4 && readabilityScore(candidateBytes) > 0) {
                        String(candidateBytes, StandardCharsets.UTF_8).replace("*/", "* /")
                    } else null
                }
                jsEsc.isNotEmpty() -> unescapeSimpleJs(jsEsc).takeIf { it != jsEsc && it.length >= 2 }
                else -> null
            }
            if (decoded != null) {
                count++
                "${m.value} /* decoded: \"$decoded\" */"
            } else {
                m.value
            }
        }
    }

    private fun unescapeSimpleJs(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            if (s[i] == '\\' && i + 3 < s.length && s[i + 1] == 'x') {
                val code = s.substring(i + 2, i + 4).toIntOrNull(16)
                if (code != null && code in 32..126) {
                    sb.append(code.toChar())
                    i += 4
                    continue
                }
            } else if (s[i] == '\\' && i + 5 < s.length && s[i + 1] == 'u') {
                val code = s.substring(i + 2, i + 6).toIntOrNull(16)
                if (code != null && code in 32..0xD7FF) {
                    sb.append(code.toChar())
                    i += 6
                    continue
                }
            }
            sb.append(s[i])
            i++
        }
        return sb.toString()
    }

    /**
     * Multi-layer string decryptor supporting custom repeating XOR keys (ASCII or hex),
     * automatic repeating-key XOR breaking (key lengths 2..6), Caesar/ROT1..ROT25 shifts,
     * nested Base64, and GZIP-Base64 payloads.
     */
    fun decryptMultiLayer(input: String, customXorKey: String = ""): List<MultiLayerDecryptCandidate> {
        val raw = input.trim()
        if (raw.isEmpty()) return emptyList()
        val results = ArrayList<MultiLayerDecryptCandidate>()

        val hexBytes = decodeHexOrNull(raw.replace(" ", ""))
        val b64Bytes = runCatching {
            val padded = if (raw.length % 4 == 0) raw else raw + "=".repeat(4 - (raw.length % 4))
            Base64.getDecoder().decode(padded)
        }.getOrNull()
        val inputBytes = hexBytes ?: b64Bytes ?: raw.toByteArray(StandardCharsets.ISO_8859_1)

        // 1. Nested Base64 / GZIP-Base64 unpack
        if (b64Bytes != null && b64Bytes.isNotEmpty()) {
            // GZIP magic 1F 8B
            if (b64Bytes.size >= 4 && (b64Bytes[0].toInt() and 0xFF) == 0x1F && (b64Bytes[1].toInt() and 0xFF) == 0x8B) {
                runCatching {
                    val gunzipped = GZIPInputStream(ByteArrayInputStream(b64Bytes)).use { it.readBytes() }
                    val txt = String(gunzipped, StandardCharsets.UTF_8)
                    val score = readabilityScore(gunzipped)
                    if (txt.isNotBlank()) {
                        results.add(MultiLayerDecryptCandidate("GZIP(Base64)", "gzip", txt.take(300), maxOf(score, 80)))
                    }
                }
            }
            val b64Text = String(b64Bytes, StandardCharsets.UTF_8).trim()
            val innerScore = readabilityScore(b64Bytes)
            if (innerScore > 0) {
                results.add(MultiLayerDecryptCandidate("Base64", "utf-8", b64Text.take(300), innerScore))
                // Try a second Base64 peel
                runCatching {
                    val twice = Base64.getDecoder().decode(b64Text)
                    val s2 = readabilityScore(twice)
                    if (s2 > 0) {
                        results.add(MultiLayerDecryptCandidate("Base64 x2 (Nested)", "2-pass", String(twice, StandardCharsets.UTF_8).take(300), s2 + 25))
                    }
                }
            }
        }

        // 2. Explicit custom repeating-key XOR
        if (customXorKey.isNotBlank()) {
            val keyBytes = decodeHexOrNull(customXorKey.trim().replace(" ", ""))
                ?: customXorKey.toByteArray(StandardCharsets.UTF_8)
            if (keyBytes.isNotEmpty()) {
                val out = ByteArray(inputBytes.size) { i ->
                    (inputBytes[i].toInt() xor keyBytes[i % keyBytes.size].toInt()).toByte()
                }
                val score = readabilityScore(out).coerceAtLeast(10)
                results.add(
                    MultiLayerDecryptCandidate(
                        method = "Repeating-Key XOR",
                        keyHint = customXorKey,
                        plaintext = String(out, StandardCharsets.UTF_8).take(300),
                        score = score + 20
                    )
                )
            }
        }

        // 3. Single-byte XOR brute-force + auto repeating-key length 2..4 recovery
        for (key in 1..255) {
            val out = ByteArray(inputBytes.size) { i -> (inputBytes[i].toInt() xor key).toByte() }
            val sc = readabilityScore(out)
            if (sc > 0) {
                results.add(
                    MultiLayerDecryptCandidate(
                        method = "1-Byte XOR",
                        keyHint = String.format(Locale.US, "0x%02X ('%s')", key, if (key in 33..126) key.toChar().toString() else "."),
                        plaintext = String(out, StandardCharsets.UTF_8).take(300),
                        score = sc
                    )
                )
            }
        }

        if (inputBytes.size >= 8) {
            for (keyLen in 2..4) {
                val recoveredKey = ByteArray(keyLen)
                var validAllSlices = true
                for (kPos in 0 until keyLen) {
                    val slice = inputBytes.filterIndexed { idx, _ -> idx % keyLen == kPos }.toByteArray()
                    var bestK = -1
                    var bestScore = -1
                    for (cand in 1..255) {
                        val dec = ByteArray(slice.size) { j -> (slice[j].toInt() xor cand).toByte() }
                        val s = readabilityScore(dec)
                        if (s > bestScore) {
                            bestScore = s
                            bestK = cand
                        }
                    }
                    if (bestK < 0) {
                        validAllSlices = false
                        break
                    }
                    recoveredKey[kPos] = bestK.toByte()
                }
                if (validAllSlices) {
                    val out = ByteArray(inputBytes.size) { i ->
                        (inputBytes[i].toInt() xor recoveredKey[i % keyLen].toInt()).toByte()
                    }
                    val totalScore = readabilityScore(out)
                    if (totalScore > 0) {
                        val keyAscii = recoveredKey.joinToString("") { b ->
                            val v = b.toInt() and 0xFF
                            if (v in 33..126) v.toChar().toString() else "\\x%02X".format(v)
                        }
                        results.add(
                            MultiLayerDecryptCandidate(
                                method = "Auto Repeating XOR ($keyLen-byte)",
                                keyHint = keyAscii,
                                plaintext = String(out, StandardCharsets.UTF_8).take(300),
                                score = totalScore
                            )
                        )
                    }
                }
            }
        }

        // 4. Caesar / ROT shifts (including ROT13)
        if (raw.any { it in 'a'..'z' || it in 'A'..'Z' }) {
            for (shift in listOf(13, 1, 3, 5, 7, 19, 23, 25)) {
                val rotated = buildString(raw.length) {
                    for (ch in raw) {
                        when (ch) {
                            in 'a'..'z' -> append(('a'.code + (ch.code - 'a'.code + shift) % 26).toChar())
                            in 'A'..'Z' -> append(('A'.code + (ch.code - 'A'.code + shift) % 26).toChar())
                            else -> append(ch)
                        }
                    }
                }
                val sc = englishTokenBonus(rotated)
                if (sc >= 12 && rotated != raw) {
                    val readScore = readabilityScore(rotated.toByteArray(StandardCharsets.UTF_8)).coerceAtLeast(0)
                    results.add(
                        MultiLayerDecryptCandidate(
                            method = if (shift == 13) "ROT13" else "Caesar ROT+$shift",
                            keyHint = "+$shift",
                            plaintext = rotated.take(300),
                            score = sc + readScore
                        )
                    )
                }
            }
        }

        return results
            .distinctBy { it.plaintext }
            .sortedByDescending { it.score }
            .take(12)
    }

    private fun inferClassPurpose(code: String): Pair<String, String>? {
        val low = code.lowercase(Locale.US)
        return when {
            "viewmodel" in low -> "DeobfViewModel" to "Extends AndroidX ViewModel"
            "recyclerview.adapter" in low || "onbindviewholder" in low -> "DeobfListAdapter" to "Implements RecyclerView Adapter/ViewHolder"
            "okhttp" in low || "retrofit" in low || "httpurlconnection" in low -> "NetworkApiService" to "Performs HTTP/Retrofit network calls"
            "sqliteopenhelper" in low || "roomdatabase" in low || "sqlitedatabase" in low -> "LocalDatabaseHelper" to "Manages SQLite/Room persistence"
            "cipher" in low || "secretkeyspec" in low || "messagedigest" in low -> "CryptoManager" to "Uses javax.crypto / MessageDigest"
            "sharedpreferences" in low -> "PrefsStorageHelper" to "Reads/writes SharedPreferences"
            "locationmanager" in low || "fusedlocation" in low -> "LocationTracker" to "Queries device location APIs"
            "webview" in low -> "WebViewBridge" to "Configures WebView / JS interface"
            "broadcastreceiver" in low || "onreceive(" in low -> "SystemEventReceiver" to "Extends BroadcastReceiver"
            "activity" in low && "oncreate(" in low -> "AppScreenActivity" to "Extends Android Activity"
            else -> null
        }
    }

    private fun inferMethodPurpose(block: String, original: String): Pair<String, String>? {
        val low = block.lowercase(Locale.US)
        return when {
            "cipher.getinstance" in low || "dofinal(" in low -> "decryptOrEncryptPayload" to "Calls Cipher.doFinal"
            "messagedigest" in low -> "computeHash" to "Computes MessageDigest hash"
            "base64" in low && "decode" in low -> "decodeBase64Payload" to "Decodes Base64 buffer"
            "httpurlconnection" in low || ".newcall(" in low -> "executeHttpRequest" to "Executes HTTP request"
            "getsharedpreferences" in low -> "loadSavedSettings" to "Accesses SharedPreferences"
            "isdebuggerconnected" in low || "su" in low && "exec(" in low -> "checkAntiTamperOrRoot" to "Performs debugger/root check"
            "getdeviceid" in low || "android_id" in low -> "collectDeviceIdentifier" to "Queries device identifier"
            "\"http" in low -> "buildEndpointUrl" to "Constructs HTTP URL literal"
            else -> if (original.length == 1 && block.contains("return ")) "getValue_$original" to "Returns computed property" else null
        }
    }

    private fun decodeHexOrNull(hex: String): ByteArray? {
        if (hex.length < 2 || hex.length % 2 != 0) return null
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val hi = hex[i * 2].digitToIntOrNull(16) ?: return null
            val lo = hex[i * 2 + 1].digitToIntOrNull(16) ?: return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun readabilityScore(bytes: ByteArray): Int {
        if (bytes.isEmpty()) return -1
        var score = 0
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            when {
                c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code -> score += 3
                c == ' '.code -> score += 4
                c in '0'.code..'9'.code -> score += 2
                c in listOf('.'.code, '/'.code, ':'.code, '-'.code, '_'.code, '='.code, '?'.code, '&'.code) -> score += 1
                c in 32..126 || c == 10 || c == 13 || c == 9 -> score += 0
                else -> return -1
            }
        }
        return if (score >= bytes.size * 2) score else -1
    }

    private fun englishTokenBonus(text: String): Int {
        val low = text.lowercase(Locale.US)
        val common = listOf("http", "api", "token", "key", "auth", "user", "pass", "flag", "secret", "data", "json", "com.", "the ", "and ")
        var bonus = 0
        for (w in common) {
            if (low.contains(w)) bonus += 15
        }
        return bonus
    }
}
