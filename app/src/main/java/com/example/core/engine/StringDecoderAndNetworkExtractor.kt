package com.example.core.engine

import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale

/**
 * Pure-JVM Auto String Decoder (#14) and Hardcoded URL / IP / Webhook Extractor (#17).
 */
object StringDecoderAndNetworkExtractor {

    enum class EncodingKind(val label: String) {
        BASE64("Base64"),
        HEX("Hex"),
        URL_ENCODED("URL-Encoded"),
        UNICODE_ESCAPE("Unicode Escape"),
        XOR_SINGLE_BYTE("XOR (1-byte)")
    }

    data class DecodedStringCandidate(
        val encoded: String,
        val decoded: String,
        val kind: EncodingKind,
        val keyHint: String? = null
    )

    enum class EndpointKind(val label: String, val isHighRisk: Boolean = false) {
        WEBHOOK("Webhook", true),
        URL("URL", false),
        WEBSOCKET("WebSocket", false),
        PUBLIC_IP("Public IP", false),
        PRIVATE_IP("Private / Local IP", false),
        EMAIL("Email", false),
        TOKEN_HINT("API Key / Token", true)
    }

    data class ExtractedEndpoint(
        val value: String,
        val kind: EndpointKind,
        val sourceFile: String? = null,
        val context: String? = null
    )

    private val BASE64_REGEX = Regex("""(?<![A-Za-z0-9+/])[A-Za-z0-9+/]{12,}={0,2}(?![A-Za-z0-9+/=])""")
    private val HEX_REGEX = Regex("""(?<![A-Fa-f0-9])(?:[A-Fa-f0-9]{2}){6,64}(?![A-Fa-f0-9])""")
    private val URL_ENC_REGEX = Regex("""(?:%[0-9A-Fa-f]{2}){3,}""")
    private val UNICODE_ESC_REGEX = Regex("""(?:\\u[0-9A-Fa-f]{4}){2,}""")

    private val URL_REGEX = Regex("""https?://[A-Za-z0-9\-._~:/?#\[\]@!$&'()*+,;=%]{4,240}""")
    private val WS_REGEX = Regex("""wss?://[A-Za-z0-9\-._~:/?#\[\]@!$&'()*+,;=%]{4,200}""")
    private val IP_REGEX = Regex("""\b(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(?:25[0-5]|2[0-4]\d|1?\d?\d)\b""")
    private val EMAIL_REGEX = Regex("""\b[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,12}\b""")
    private val TOKEN_REGEX = Regex("""\b(?:AIza[0-9A-Za-z\-_]{24,}|ghp_[0-9A-Za-z]{20,}|sk-[0-9A-Za-z]{20,}|xox[baprs]-[0-9A-Za-z\-]{16,})\b""")

    /**
     * Automatically detects & decodes Base64, Hex ASCII, URL-encoded, and Unicode-escaped strings.
     */
    fun detectAndDecodeStrings(text: String, maxResults: Int = 60): List<DecodedStringCandidate> {
        if (text.isBlank()) return emptyList()
        val sample = if (text.length > 200_000) text.substring(0, 200_000) else text
        val results = ArrayList<DecodedStringCandidate>()
        val seen = HashSet<String>()

        fun push(encoded: String, decoded: String, kind: EncodingKind, hint: String? = null) {
            val clean = decoded.trim()
            if (clean.length < 3 || clean == encoded || !seen.add("$kind:$encoded")) return
            results.add(DecodedStringCandidate(encoded.take(120), clean.take(200), kind, hint))
        }

        // 1. Base64
        for (m in BASE64_REGEX.findAll(sample)) {
            if (results.size >= maxResults) break
            val token = m.value
            if (token.length % 4 != 0) continue
            val decodedBytes = runCatching { Base64.getDecoder().decode(token) }.getOrNull() ?: continue
            if (isHighConfidenceText(decodedBytes)) {
                push(token, String(decodedBytes, StandardCharsets.UTF_8), EncodingKind.BASE64)
            }
        }

        // 2. Hex-encoded ASCII
        for (m in HEX_REGEX.findAll(sample)) {
            if (results.size >= maxResults) break
            val token = m.value
            if (token.length % 2 != 0) continue
            val bytes = decodeHexOrNull(token) ?: continue
            if (isHighConfidenceText(bytes)) {
                push(token, String(bytes, StandardCharsets.UTF_8), EncodingKind.HEX)
            }
        }

        // 3. URL-encoded sequences
        for (m in URL_ENC_REGEX.findAll(sample)) {
            if (results.size >= maxResults) break
            val token = m.value
            val decoded = runCatching { URLDecoder.decode(token, "UTF-8") }.getOrNull() ?: continue
            if (decoded.any { it.isLetterOrDigit() }) {
                push(token, decoded, EncodingKind.URL_ENCODED)
            }
        }

        // 4. Unicode escapes (\uXXXX)
        for (m in UNICODE_ESC_REGEX.findAll(sample)) {
            if (results.size >= maxResults) break
            val token = m.value
            val decoded = decodeUnicodeEscapes(token)
            if (decoded.isNotBlank()) {
                push(token, decoded, EncodingKind.UNICODE_ESCAPE)
            }
        }

        return results
    }

    /**
     * Tries single-byte XOR keys (1..255) on a hex string or raw text snippet and returns top readable decodings.
     */
    fun bruteForceSingleByteXor(inputHexOrText: String, maxResults: Int = 8): List<DecodedStringCandidate> {
        val trimmed = inputHexOrText.trim().replace(" ", "")
        val bytes = decodeHexOrNull(trimmed) ?: inputHexOrText.toByteArray(StandardCharsets.ISO_8859_1)
        if (bytes.isEmpty()) return emptyList()

        val ranked = ArrayList<Pair<Int, DecodedStringCandidate>>()
        for (key in 1..255) {
            val out = ByteArray(bytes.size) { i -> (bytes[i].toInt() xor key).toByte() }
            val score = englishReadabilityScore(out)
            if (score > 0) {
                ranked.add(
                    score to DecodedStringCandidate(
                        encoded = inputHexOrText.take(80),
                        decoded = String(out, StandardCharsets.UTF_8),
                        kind = EncodingKind.XOR_SINGLE_BYTE,
                        keyHint = String.format(Locale.US, "0x%02X", key)
                    )
                )
            }
        }
        return ranked.sortedByDescending { it.first }.take(maxResults).map { it.second }
    }

    /**
     * Extracts URLs, Discord/Slack/Telegram webhooks, WebSockets, IPs, emails, and token hints.
     */
    fun extractEndpoints(
        text: String,
        sourceFile: String? = null,
        maxResults: Int = 200
    ): List<ExtractedEndpoint> {
        if (text.isBlank()) return emptyList()
        val sample = if (text.length > 400_000) text.substring(0, 400_000) else text
        val seen = HashSet<String>()
        val results = ArrayList<ExtractedEndpoint>()

        fun addUnique(value: String, kind: EndpointKind) {
            val clean = value.trim().trimEnd('.', ',', ';', ')', ']', '"', '\'')
            if (clean.length < 4 || !seen.add("${kind.name}:$clean")) return
            if (results.size < maxResults) {
                results.add(ExtractedEndpoint(clean, kind, sourceFile))
            }
        }

        // URLs & Webhooks
        for (m in URL_REGEX.findAll(sample)) {
            val url = m.value
            val lower = url.lowercase(Locale.US)
            val isWebhook = lower.contains("discord.com/api/webhooks") ||
                lower.contains("discordapp.com/api/webhooks") ||
                lower.contains("hooks.slack.com") ||
                lower.contains("api.telegram.org/bot") ||
                lower.contains("/webhook")
            addUnique(url, if (isWebhook) EndpointKind.WEBHOOK else EndpointKind.URL)
        }

        // WebSockets
        for (m in WS_REGEX.findAll(sample)) {
            addUnique(m.value, EndpointKind.WEBSOCKET)
        }

        // IPv4 addresses
        for (m in IP_REGEX.findAll(sample)) {
            val ip = m.value
            if (ip == "0.0.0.0" || ip.startsWith("255.")) continue
            val isPrivate = ip.startsWith("10.") ||
                ip.startsWith("127.") ||
                ip.startsWith("192.168.") ||
                ip.startsWith("169.254.") ||
                Regex("""^172\.(1[6-9]|2\d|3[01])\.""").containsMatchIn(ip)
            addUnique(ip, if (isPrivate) EndpointKind.PRIVATE_IP else EndpointKind.PUBLIC_IP)
        }

        // Emails
        for (m in EMAIL_REGEX.findAll(sample)) {
            val e = m.value
            if (!e.endsWith(".png") && !e.endsWith(".jpg") && !e.endsWith(".webp")) {
                addUnique(e, EndpointKind.EMAIL)
            }
        }

        // Token hints
        for (m in TOKEN_REGEX.findAll(sample)) {
            addUnique(m.value, EndpointKind.TOKEN_HINT)
        }

        return results.sortedBy { if (it.kind.isHighRisk) 0 else 1 }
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

    private fun decodeUnicodeEscapes(token: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < token.length) {
            if (i + 6 <= token.length && token[i] == '\\' && token[i + 1] == 'u') {
                val code = token.substring(i + 2, i + 6).toIntOrNull(16)
                if (code != null) {
                    sb.append(code.toChar())
                    i += 6
                    continue
                }
            }
            sb.append(token[i])
            i++
        }
        return sb.toString()
    }

    private fun isHighConfidenceText(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        var printable = 0
        var alphaNum = 0
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c in 32..126 || c == 9 || c == 10 || c == 13) printable++
            else return false
            if (c.toChar().isLetterOrDigit()) alphaNum++
        }
        return printable == bytes.size && alphaNum >= bytes.size / 2
    }

    private fun englishReadabilityScore(bytes: ByteArray): Int {
        var score = 0
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            when {
                c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code -> score += 3
                c == ' '.code -> score += 4
                c in '0'.code..'9'.code -> score += 2
                c in listOf('.'.code, '/'.code, ':'.code, '-'.code, '_'.code, '='.code, '?'.code, '&'.code) -> score += 1
                c in 32..126 -> score += 0
                else -> return -1
            }
        }
        return if (score >= bytes.size * 2) score else -1
    }
}
