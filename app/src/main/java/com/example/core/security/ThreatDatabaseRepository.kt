package com.example.core.security

import android.content.Context
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.util.Collections

/**
 * Abstraction for streaming threat database modules without holding entire files in memory.
 */
interface ThreatModuleSource {
    fun listModules(): List<Pair<String, Boolean>> // moduleFile to isCustom
    fun openModule(moduleFile: String, isCustom: Boolean): InputStream?
}

class AndroidAssetThreatModuleSource(
    private val context: Context,
    private val customDir: File = File(context.filesDir, "threat_database_custom")
) : ThreatModuleSource {

    override fun listModules(): List<Pair<String, Boolean>> {
        val out = ArrayList<Pair<String, Boolean>>()
        val assetFiles = runCatching {
            context.assets.list("threat_database")?.toList().orEmpty()
        }.getOrDefault(emptyList())
        assetFiles
            .filter { it.endsWith(".txt", ignoreCase = true) && !it.equals("manifest.txt", ignoreCase = true) }
            .sorted()
            .forEach { out.add(it to false) }

        if (customDir.exists() && customDir.isDirectory) {
            customDir.listFiles { f -> f.isFile && f.name.endsWith(".txt", ignoreCase = true) }
                ?.sortedBy { it.name }
                ?.forEach { out.add(it.name to true) }
        }
        return out
    }

    override fun openModule(moduleFile: String, isCustom: Boolean): InputStream? {
        val safeName = File(moduleFile).name
        if (safeName != moduleFile || safeName.contains("..")) return null
        return if (isCustom) {
            val f = File(customDir, safeName)
            if (f.exists() && f.isFile) f.inputStream() else null
        } else {
            runCatching { context.assets.open("threat_database/$safeName") }.getOrNull()
        }
    }
}

class DirectoryThreatModuleSource(
    private val dir: File
) : ThreatModuleSource {
    override fun listModules(): List<Pair<String, Boolean>> {
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        return dir.listFiles { f ->
            f.isFile && f.name.endsWith(".txt", ignoreCase = true) && !f.name.equals("manifest.txt", ignoreCase = true)
        }?.sortedBy { it.name }?.map { it.name to false }.orEmpty()
    }

    override fun openModule(moduleFile: String, isCustom: Boolean): InputStream? {
        val safeName = File(moduleFile).name
        if (safeName != moduleFile || safeName.contains("..")) return null
        val f = File(dir, safeName)
        return if (f.exists() && f.isFile) f.inputStream() else null
    }
}

/**
 * Memory-efficient indexed & streaming reader for ByteLab's modular threat database.
 * - Index build streams one line at a time and retains only compact metadata + keyword pointers + line bounds.
 * - Full rule bodies, examples, and remediation guidance are loaded lazily on demand and bounded via LRU cache.
 */
class ThreatDatabaseRepository(
    private val source: ThreatModuleSource,
    maxCachedDetails: Int = 24
) {
    private val lock = Any()
    private var indexedModules: List<ThreatDatabaseModuleStats> = emptyList()
    private var indexedSummaries: List<ThreatDatabaseEntrySummary> = emptyList()
    private var summaryById: Map<String, ThreatDatabaseEntrySummary> = emptyMap()
    private var customModuleFlags: Map<String, Boolean> = emptyMap()
    private var keywordIndex: Map<String, List<ThreatDatabaseEntrySummary>> = emptyMap()

    private val detailCache: MutableMap<String, ThreatDatabaseEntryDetail> = Collections.synchronizedMap(
        object : LinkedHashMap<String, ThreatDatabaseEntryDetail>(maxCachedDetails, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ThreatDatabaseEntryDetail>?): Boolean {
                return size > maxCachedDetails
            }
        }
    )

    fun ensureIndexed(forceRebuild: Boolean = false): List<ThreatDatabaseEntrySummary> {
        synchronized(lock) {
            if (!forceRebuild && indexedSummaries.isNotEmpty()) {
                return indexedSummaries
            }
        }
        val modules = source.listModules()
        val statsList = ArrayList<ThreatDatabaseModuleStats>(modules.size)
        val summaries = ArrayList<ThreatDatabaseEntrySummary>(64)
        val kwMap = HashMap<String, MutableList<ThreatDatabaseEntrySummary>>(128)
        val customMap = HashMap<String, Boolean>(modules.size)

        for ((moduleFile, isCustom) in modules) {
            customMap[moduleFile] = isCustom
            var moduleCount = 0
            source.openModule(moduleFile, isCustom)?.use { stream ->
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 8192).use { reader ->
                    var lineNum = 0
                    var inEntry = false
                    var startLine = 0
                    var id = ""
                    var title = ""
                    var category = ""
                    var severity = "MEDIUM"
                    var keywords = emptyList<String>()

                    var line = reader.readLine()
                    while (line != null) {
                        lineNum++
                        val trimmed = line.trim()
                        when {
                            trimmed == "[ENTRY]" -> {
                                inEntry = true
                                startLine = lineNum
                                id = ""
                                title = ""
                                category = ""
                                severity = "MEDIUM"
                                keywords = emptyList()
                            }
                            trimmed == "[/ENTRY]" && inEntry -> {
                                if (id.isNotBlank() && title.isNotBlank()) {
                                    val summary = ThreatDatabaseEntrySummary(
                                        id = id,
                                        moduleFile = moduleFile,
                                        title = title,
                                        category = category,
                                        defaultSeverity = severity,
                                        keywords = keywords,
                                        lineStart = startLine,
                                        lineEnd = lineNum
                                    )
                                    summaries.add(summary)
                                    moduleCount++
                                    for (kw in keywords) {
                                        val norm = kw.lowercase()
                                        if (norm.length >= 2) {
                                            kwMap.getOrPut(norm) { ArrayList(2) }.add(summary)
                                        }
                                    }
                                }
                                inEntry = false
                            }
                            inEntry -> {
                                when {
                                    trimmed.startsWith("ID=") -> id = trimmed.removePrefix("ID=").trim()
                                    trimmed.startsWith("TITLE=") -> title = trimmed.removePrefix("TITLE=").trim()
                                    trimmed.startsWith("CATEGORY=") -> category = trimmed.removePrefix("CATEGORY=").trim()
                                    trimmed.startsWith("DEFAULT_SEVERITY=") -> severity = trimmed.removePrefix("DEFAULT_SEVERITY=").trim()
                                    trimmed.startsWith("KEYWORDS=") -> {
                                        keywords = trimmed.removePrefix("KEYWORDS=")
                                            .split(',')
                                            .map { it.trim() }
                                            .filter { it.isNotEmpty() }
                                    }
                                }
                            }
                        }
                        line = reader.readLine()
                    }
                }
            }
            statsList.add(ThreatDatabaseModuleStats(moduleFile, moduleCount, isCustom))
        }

        val byId = summaries.associateBy { it.id }
        synchronized(lock) {
            indexedModules = statsList
            indexedSummaries = summaries
            summaryById = byId
            customModuleFlags = customMap
            keywordIndex = kwMap
        }
        return summaries
    }

    fun getModuleStats(): List<ThreatDatabaseModuleStats> {
        ensureIndexed()
        return synchronized(lock) { indexedModules }
    }

    fun getIndexedSummaries(): List<ThreatDatabaseEntrySummary> = ensureIndexed()

    fun findMatchingSummariesForText(textLower: String, maxMatches: Int = 12): List<ThreatDatabaseEntrySummary> {
        ensureIndexed()
        val kwSnapshot = synchronized(lock) { keywordIndex }
        if (kwSnapshot.isEmpty() || textLower.isBlank()) return emptyList()
        val scoreById = HashMap<String, Int>()
        val summaryMap = HashMap<String, ThreatDatabaseEntrySummary>()
        for ((kw, list) in kwSnapshot) {
            if (textLower.contains(kw)) {
                for (summary in list) {
                    summaryMap[summary.id] = summary
                    scoreById[summary.id] = (scoreById[summary.id] ?: 0) + 1
                }
            }
        }
        return summaryMap.values
            .sortedByDescending { scoreById[it.id] ?: 0 }
            .take(maxMatches)
    }

    fun findSummaryById(id: String): ThreatDatabaseEntrySummary? {
        ensureIndexed()
        return synchronized(lock) { summaryById[id] }
    }

    /**
     * Streams only the target [lineStart..lineEnd] block from disk/asset without loading sibling entries.
     */
    fun loadEntryDetail(summary: ThreatDatabaseEntrySummary): ThreatDatabaseEntryDetail? {
        detailCache[summary.id]?.let { return it }
        val isCustom = synchronized(lock) { customModuleFlags[summary.moduleFile] ?: false }
        var description = ""
        var indicators = ""
        var maliciousExample = ""
        var benignExample = ""
        var legitimate = ""
        var recommendation = ""

        source.openModule(summary.moduleFile, isCustom)?.use { stream ->
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 4096).use { reader ->
                var lineNum = 0
                var line = reader.readLine()
                while (line != null) {
                    lineNum++
                    if (lineNum > summary.lineEnd) break
                    if (lineNum in summary.lineStart..summary.lineEnd) {
                        val t = line.trim()
                        when {
                            t.startsWith("DESCRIPTION=") -> description = t.removePrefix("DESCRIPTION=").trim()
                            t.startsWith("INDICATORS=") -> indicators = t.removePrefix("INDICATORS=").trim()
                            t.startsWith("MALICIOUS_EXAMPLE=") -> maliciousExample = t.removePrefix("MALICIOUS_EXAMPLE=").trim()
                            t.startsWith("BENIGN_EXAMPLE=") -> benignExample = t.removePrefix("BENIGN_EXAMPLE=").trim()
                            t.startsWith("LEGITIMATE_EXPLANATIONS=") -> legitimate = t.removePrefix("LEGITIMATE_EXPLANATIONS=").trim()
                            t.startsWith("RECOMMENDATION=") -> recommendation = t.removePrefix("RECOMMENDATION=").trim()
                        }
                    }
                    line = reader.readLine()
                }
            }
        } ?: return null

        val detail = ThreatDatabaseEntryDetail(
            summary = summary,
            description = description,
            indicators = indicators,
            maliciousExample = maliciousExample,
            benignExample = benignExample,
            legitimateExplanations = legitimate,
            recommendation = recommendation
        )
        detailCache[summary.id] = detail
        return detail
    }

    fun releaseCache() {
        detailCache.clear()
    }
}
