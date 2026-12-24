package com.example.core.engine

import kotlinx.serialization.Serializable
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Pure-JVM deterministic Prompt Compaction engine shared across Android and Desktop.
 *
 * Reduces redundant wording, repeated instructions, filler phrasing, and duplicate paragraphs
 * while preserving fenced code blocks, file paths, function/symbol identifiers, URLs,
 * numeric constraints, and critical MUST/NEVER directives.
 */
object PromptCompactor {

    @Serializable
    enum class CompactionMode(val label: String, val description: String) {
        TECHNICAL_STRICT(
            label = "Strict Technical",
            description = "Conservative cleanup: preserves every constraint, bullet, code block, and subtle requirement."
        ),
        BALANCED(
            label = "Balanced",
            description = "Deduplicates repeated sentences, strips filler prose, and restructures into compact sections."
        ),
        GEMINI_SEMANTIC(
            label = "Gemini Semantic",
            description = "AI-assisted compaction via Firebase Gemini (Android) with invariant preservation verification."
        )
    }

    @Serializable
    data class InvariantCheck(
        val token: String,
        val category: String,
        val preserved: Boolean
    )

    @Serializable
    data class CompactionDiffLine(
        val type: DiffType,
        val text: String
    ) {
        @Serializable
        enum class DiffType { KEPT, REMOVED, ADDED }
    }

    @Serializable
    data class CompactionResult(
        val originalText: String,
        val compactedText: String,
        val originalTokens: Int,
        val compactedTokens: Int,
        val tokensSaved: Int,
        val reductionPercent: Float,
        val modeLabel: String,
        val invariants: List<InvariantCheck>,
        val preservedCount: Int,
        val totalInvariantCount: Int,
        val removedDuplicateLines: Int,
        val appliedActions: List<String>,
        val diffLines: List<CompactionDiffLine>
    )

    private val FILLER_PREFIXES = listOf(
        Regex("""^(?:basically|actually|honestly|frankly|clearly|obviously|please note that|note that|it is important to note that|keep in mind that|as a reminder|just to be clear|in order to clarify|simply put|in other words),?\s+""", RegexOption.IGNORE_CASE),
        Regex("""^(?:i would like you to|could you please|can you please|please make sure to|please be sure to|be sure to|make sure you|you should make sure to|try to remember to)\s+""", RegexOption.IGNORE_CASE),
        Regex("""^(?:thank you (?:so much |very much )?(?:for|in advance)[^.!?\n]*[.!?]?\s*)""", RegexOption.IGNORE_CASE),
        Regex("""^(?:hello|hi|hey)(?:\s+there|\s+assistant|\s+team)?[,!.\s]+""", RegexOption.IGNORE_CASE)
    )

    private val FILLER_PHRASES = listOf(
        Regex("""\bin order to\b""", RegexOption.IGNORE_CASE) to "to",
        Regex("""\bdue to the fact that\b""", RegexOption.IGNORE_CASE) to "because",
        Regex("""\bat this point in time\b""", RegexOption.IGNORE_CASE) to "now",
        Regex("""\bfor the purpose of\b""", RegexOption.IGNORE_CASE) to "for",
        Regex("""\bin the event that\b""", RegexOption.IGNORE_CASE) to "if",
        Regex("""\bwith regard to\b""", RegexOption.IGNORE_CASE) to "re:",
        Regex("""\bwith respect to\b""", RegexOption.IGNORE_CASE) to "re:",
        Regex("""\bmake sure that you\b""", RegexOption.IGNORE_CASE) to "ensure",
        Regex("""\bmake sure to\b""", RegexOption.IGNORE_CASE) to "ensure",
        Regex("""\bit is necessary to\b""", RegexOption.IGNORE_CASE) to "must",
        Regex("""\bis required to\b""", RegexOption.IGNORE_CASE) to "must",
        Regex("""\byou are not allowed to\b""", RegexOption.IGNORE_CASE) to "NEVER",
        Regex("""\bdo not under any circumstances\b""", RegexOption.IGNORE_CASE) to "NEVER",
        Regex("""\ba large number of\b""", RegexOption.IGNORE_CASE) to "many",
        Regex("""\bin a timely manner\b""", RegexOption.IGNORE_CASE) to "promptly",
        Regex("""\bprior to\b""", RegexOption.IGNORE_CASE) to "before",
        Regex("""\bsubsequent to\b""", RegexOption.IGNORE_CASE) to "after",
        Regex("""\butilize\b""", RegexOption.IGNORE_CASE) to "use",
        Regex("""\badditional\b""", RegexOption.IGNORE_CASE) to "extra"
    )

    private val PATH_REGEX = Regex("""(?:[A-Za-z]:\\|\.?\.?/|~/)?(?:[A-Za-z0-9_.-]+/)+[A-Za-z0-9_.-]+\.[A-Za-z0-9]{1,10}|(?:[A-Za-z0-9_-]+\.(?:kt|java|rs|py|js|ts|tsx|jsx|json|xml|yml|yaml|toml|gradle|kts|cs|cpp|c|h|hpp|go|md|sql|sh))""")
    private val IDENT_FUNC_REGEX = Regex("""\b[A-Za-z_][A-Za-z0-9_]*\([^()\n]{0,40}\)""")
    private val BACKTICK_REGEX = Regex("""`([^`\n]{2,64})`""")
    private val URL_REGEX = Regex("""https?://[^\s)\]>]+""")
    private val NUMERIC_LIMIT_REGEX = Regex("""\b\d+(?:\.\d+)?\s*(?:ms|s|sec|min|h|KB|MB|GB|TB|bytes|px|dp|sp|%|tokens?|chars?|lines?|retries?|attempts?|fps|Hz)\b""", RegexOption.IGNORE_CASE)

    /**
     * Heuristic token estimate calibrated for mixed prose + code prompts
     * (~4 chars per token for English prose, denser for punctuation/identifiers).
     */
    fun estimateTokens(text: String): Int {
        if (text.isBlank()) return 0
        val trimmed = text.trim()
        val charEstimate = ceil(trimmed.length / 4.0).toInt()
        val words = trimmed.split(Regex("""\s+""")).count { it.isNotEmpty() }
        val symbols = trimmed.count { it in "{}[]()<>=:;,.!?/\\|`\"'" }
        val structuralEstimate = (words * 1.18 + symbols * 0.35).roundToInt()
        return maxOf(1, ((charEstimate + structuralEstimate) / 2.0).roundToInt())
    }

    /**
     * Extracts critical technical tokens that must not be dropped during compaction.
     */
    fun extractInvariants(text: String, maxItems: Int = 48): List<Pair<String, String>> {
        val result = LinkedHashMap<String, String>()
        BACKTICK_REGEX.findAll(text).forEach { m ->
            val v = m.groupValues[1].trim()
            if (v.length in 2..60 && !v.contains('\n')) result.putIfAbsent(v, "Identifier/Code")
        }
        PATH_REGEX.findAll(text).forEach { m ->
            val v = m.value.trimEnd('.', ',', ':', ';')
            if (v.length >= 4 && !v.startsWith("http")) result.putIfAbsent(v, "File Path")
        }
        URL_REGEX.findAll(text).forEach { m ->
            result.putIfAbsent(m.value.trimEnd('.', ',', ')'), "URL")
        }
        IDENT_FUNC_REGEX.findAll(text).forEach { m ->
            val v = m.value.trim()
            if (!v.startsWith("http") && v.length in 3..48 && v[0].isLetter()) {
                result.putIfAbsent(v, "Function")
            }
        }
        NUMERIC_LIMIT_REGEX.findAll(text).forEach { m ->
            result.putIfAbsent(m.value.trim(), "Constraint")
        }
        return result.entries.take(maxItems).map { it.key to it.value }
    }

    /**
     * Performs deterministic, accuracy-first compaction locally on any JVM platform.
     */
    fun compact(
        input: String,
        mode: CompactionMode = CompactionMode.BALANCED
    ): CompactionResult {
        val normalizedInput = input.replace("\r\n", "\n").trim()
        if (normalizedInput.isBlank()) {
            return CompactionResult(
                originalText = "",
                compactedText = "",
                originalTokens = 0,
                compactedTokens = 0,
                tokensSaved = 0,
                reductionPercent = 0f,
                modeLabel = mode.label,
                invariants = emptyList(),
                preservedCount = 0,
                totalInvariantCount = 0,
                removedDuplicateLines = 0,
                appliedActions = emptyList(),
                diffLines = emptyList()
            )
        }

        val effectiveMode = if (mode == CompactionMode.GEMINI_SEMANTIC) CompactionMode.BALANCED else mode
        val actions = ArrayList<String>()
        var duplicateCount = 0
        var tightenedPhrases = 0

        // Separate fenced code blocks verbatim so code is never mangled.
        val codeBlocks = ArrayList<String>()
        val placeholderPrefix = "@@BYTELAB_CODE_BLOCK_"
        val codeRegex = Regex("""```[\s\S]*?```""")
        val withoutCode = codeRegex.replace(normalizedInput) { match ->
            val idx = codeBlocks.size
            codeBlocks.add(match.value)
            "$placeholderPrefix$idx@@"
        }
        if (codeBlocks.isNotEmpty()) {
            actions.add("Protected ${codeBlocks.size} fenced code block(s) verbatim")
        }

        val seenSignatures = HashSet<String>()
        val headings = ArrayList<String>()
        val requirements = ArrayList<String>()
        val constraints = ArrayList<String>()
        val generalLines = ArrayList<String>()

        var currentHeading: String? = null
        val rawLines = withoutCode.split('\n')

        for (rawLine in rawLines) {
            val trimmed = rawLine.trim().replace(Regex("""[ \t]{2,}"""), " ")
            if (trimmed.isEmpty()) continue

            if (trimmed.startsWith(placeholderPrefix)) {
                generalLines.add(trimmed)
                continue
            }

            // Keep Markdown headings compactly
            if (trimmed.startsWith("#")) {
                val h = trimmed.replace(Regex("""^#+\s*"""), "").trim()
                val sig = signatureOf(h)
                if (sig.isNotEmpty() && seenSignatures.add("h:$sig")) {
                    currentHeading = h
                    headings.add(h)
                    generalLines.add("## $h")
                } else {
                    duplicateCount++
                }
                continue
            }

            val isBullet = trimmed.startsWith("- ") || trimmed.startsWith("* ") ||
                Regex("""^\d+[.)]\s+""").containsMatchIn(trimmed)
            val body = trimmed
                .removePrefix("- ")
                .removePrefix("* ")
                .replace(Regex("""^\d+[.)]\s+"""), "")
                .trim()

            // Split long prose paragraphs into sentences for duplicate detection (Balanced mode only)
            val segments = if (!isBullet && effectiveMode == CompactionMode.BALANCED && body.length > 180) {
                splitSentencesPreservingTokens(body)
            } else {
                listOf(body)
            }

            for (seg in segments) {
                val cleanedSeg = if (effectiveMode == CompactionMode.BALANCED) {
                    val (t, changed) = tightenWording(seg)
                    if (changed) tightenedPhrases++
                    t
                } else {
                    seg.replace(Regex("""[ \t]+"""), " ").trim()
                }
                if (cleanedSeg.isBlank()) continue

                val sig = signatureOf(cleanedSeg)
                val containsCriticalInvariant = PATH_REGEX.containsMatchIn(cleanedSeg) ||
                    BACKTICK_REGEX.containsMatchIn(cleanedSeg) ||
                    URL_REGEX.containsMatchIn(cleanedSeg) ||
                    IDENT_FUNC_REGEX.containsMatchIn(cleanedSeg)

                if (sig.length >= 12 && !seenSignatures.add(sig)) {
                    duplicateCount++
                    continue
                }
                // Check high word-overlap near-duplicates only for non-invariant prose in Balanced mode
                if (effectiveMode == CompactionMode.BALANCED && !containsCriticalInvariant && sig.length >= 30) {
                    val existing = seenSignatures.firstOrNull { old ->
                        old.length >= 30 && jaccardSimilarity(old, sig) >= 0.86
                    }
                    if (existing != null && existing != sig) {
                        duplicateCount++
                        continue
                    }
                }

                val isConstraint = Regex("""\b(must not|never|do not|don't|prohibited|forbidden|cannot|no fake|no mock|without)\b""", RegexOption.IGNORE_CASE)
                    .containsMatchIn(cleanedSeg)
                val isRequirement = Regex("""\b(must|required|require|ensure|preserve|always|critical|priority)\b""", RegexOption.IGNORE_CASE)
                    .containsMatchIn(cleanedSeg)

                val formatted = if (isBullet) "- $cleanedSeg" else cleanedSeg
                when {
                    effectiveMode == CompactionMode.BALANCED && isConstraint && currentHeading == null ->
                        constraints.add("- $cleanedSeg")
                    effectiveMode == CompactionMode.BALANCED && isRequirement && currentHeading == null ->
                        requirements.add("- $cleanedSeg")
                    else -> generalLines.add(formatted)
                }
            }
        }

        val assembled = buildString {
            if (requirements.isNotEmpty()) {
                appendLine("## Core Requirements")
                requirements.forEach { appendLine(it) }
                appendLine()
            }
            if (constraints.isNotEmpty()) {
                appendLine("## Hard Constraints")
                constraints.forEach { appendLine(it) }
                appendLine()
            }
            generalLines.forEach { appendLine(it) }
        }.trim()

        // Restore protected code blocks verbatim
        var restored = assembled
        codeBlocks.forEachIndexed { idx, block ->
            restored = restored.replace("$placeholderPrefix$idx@@", block)
        }

        if (duplicateCount > 0) actions.add("Removed $duplicateCount duplicate/redundant line(s)")
        if (tightenedPhrases > 0) actions.add("Tightened filler phrasing in $tightenedPhrases segment(s)")
        if (requirements.isNotEmpty() || constraints.isNotEmpty()) {
            actions.add("Reorganized priority requirements and constraints into structured sections")
        }
        if (actions.isEmpty()) {
            actions.add("Normalized whitespace and verified instruction invariants")
        }

        val result = buildResult(
            original = normalizedInput,
            compacted = restored,
            modeLabel = mode.label,
            removedDuplicateLines = duplicateCount,
            appliedActions = actions
        )

        // Safety gate: never return a worse result if compaction accidentally inflated tokens
        return if (result.compactedTokens > result.originalTokens && codeBlocks.isEmpty()) {
            buildResult(
                original = normalizedInput,
                compacted = normalizedInput,
                modeLabel = "${mode.label} (kept original — already concise)",
                removedDuplicateLines = 0,
                appliedActions = listOf("Input is already concise; preserved verbatim to avoid losing fidelity.")
            )
        } else {
            result
        }
    }

    /**
     * Wraps an externally generated compaction (e.g., from Firebase Gemini) with invariant checks,
     * token statistics, and line diff computation.
     */
    fun evaluateExternalCompaction(
        original: String,
        compacted: String,
        modeLabel: String,
        actions: List<String> = listOf("Semantic compaction via Gemini AI Logic")
    ): CompactionResult = buildResult(
        original = original.replace("\r\n", "\n").trim(),
        compacted = compacted.replace("\r\n", "\n").trim(),
        modeLabel = modeLabel,
        removedDuplicateLines = (original.lines().count { it.isNotBlank() } - compacted.lines().count { it.isNotBlank() }).coerceAtLeast(0),
        appliedActions = actions
    )

    private fun buildResult(
        original: String,
        compacted: String,
        modeLabel: String,
        removedDuplicateLines: Int,
        appliedActions: List<String>
    ): CompactionResult {
        val origTokens = estimateTokens(original)
        val compTokens = estimateTokens(compacted)
        val saved = (origTokens - compTokens).coerceAtLeast(0)
        val pct = if (origTokens > 0) ((origTokens - compTokens).toFloat() / origTokens.toFloat()) * 100f else 0f

        val invariantsRaw = extractInvariants(original)
        val compactedLower = compacted.lowercase()
        val checks = invariantsRaw.map { (tok, cat) ->
            InvariantCheck(
                token = tok,
                category = cat,
                preserved = compactedLower.contains(tok.lowercase())
            )
        }

        return CompactionResult(
            originalText = original,
            compactedText = compacted,
            originalTokens = origTokens,
            compactedTokens = compTokens,
            tokensSaved = saved,
            reductionPercent = pct.coerceIn(0f, 100f),
            modeLabel = modeLabel,
            invariants = checks,
            preservedCount = checks.count { it.preserved },
            totalInvariantCount = checks.size,
            removedDuplicateLines = removedDuplicateLines,
            appliedActions = appliedActions,
            diffLines = computeSimpleDiff(original, compacted)
        )
    }

    private fun tightenWording(line: String): Pair<String, Boolean> {
        var s = line.trim()
        val before = s
        repeat(6) {
            var strippedAny = false
            for (regex in FILLER_PREFIXES) {
                val next = regex.replaceFirst(s, "")
                if (next != s) {
                    s = next.trimStart()
                    strippedAny = true
                }
            }
            if (!strippedAny) return@repeat
        }
        for ((pattern, replacement) in FILLER_PHRASES) {
            s = pattern.replace(s, replacement)
        }
        s = s.replace(Regex("""\s+([,.;:])"""), "$1")
            .replace(Regex("""[ \t]{2,}"""), " ")
            .trim()
        if (s.isNotEmpty() && s[0].isLowerCase() && before.isNotEmpty() && before[0].isUpperCase()) {
            s = s.replaceFirstChar { it.uppercaseChar() }
        }
        return s to (s != before)
    }

    private fun splitSentencesPreservingTokens(text: String): List<String> {
        val out = ArrayList<String>()
        val parts = text.split(Regex("""(?<=[.!?])\s+(?=[A-Z0-9`#\-])"""))
        for (p in parts) {
            val t = p.trim()
            if (t.isNotEmpty()) out.add(t)
        }
        return if (out.isEmpty()) listOf(text) else out
    }

    private fun signatureOf(text: String): String =
        text.lowercase()
            .replace(Regex("""[^a-z0-9_./:-]+"""), " ")
            .trim()

    private fun jaccardSimilarity(a: String, b: String): Double {
        val setA = a.split(' ').filter { it.length > 2 }.toSet()
        val setB = b.split(' ').filter { it.length > 2 }.toSet()
        if (setA.isEmpty() || setB.isEmpty()) return 0.0
        val inter = setA.intersect(setB).size.toDouble()
        val union = setA.union(setB).size.toDouble()
        return if (union == 0.0) 0.0 else inter / union
    }

    private fun computeSimpleDiff(original: String, compacted: String, maxLines: Int = 120): List<CompactionDiffLine> {
        val origLines = original.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val compLines = compacted.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val origSet = origLines.toSet()
        val compSet = compLines.toSet()
        val out = ArrayList<CompactionDiffLine>()

        for (l in origLines) {
            if (out.size >= maxLines) break
            if (compSet.contains(l)) {
                out.add(CompactionDiffLine(CompactionDiffLine.DiffType.KEPT, l))
            } else {
                out.add(CompactionDiffLine(CompactionDiffLine.DiffType.REMOVED, l))
            }
        }
        for (l in compLines) {
            if (out.size >= maxLines) break
            if (!origSet.contains(l)) {
                out.add(CompactionDiffLine(CompactionDiffLine.DiffType.ADDED, l))
            }
        }
        return out
    }
}
