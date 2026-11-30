package com.example.fastfilesearch.ai

import com.example.fastfilesearch.model.SearchFilter
import com.example.fastfilesearch.model.SearchResult
import com.example.fastfilesearch.util.ArabicNormalizer
import java.security.MessageDigest

enum class AiReportStyle(val displayNameArabic: String) {
    CONCISE("مختصر"),
    DETAILED("تفصيلي")
}

data class AiReportCacheKey(
    val normalizedQuery: String,
    val filterSignature: String,
    val resultsFingerprint: String,
    val reportStyle: AiReportStyle,
    val modelIdentifier: String,
    val instructionsPresetId: String = AiInstructionPreset.DEFAULT_PRESET_ID
)

data class CachedAiReportEntry(
    val reportText: String,
    val backendUsed: AiBackendType?,
    val fallbackNote: String?,
    val createdAtMs: Long = System.currentTimeMillis()
)

/**
 * Thread-safe in-memory LRU cache binding generated AI reports to
 * (search query + active filters + displayed results fingerprint + report style + model ID).
 */
class AiReportCache(private val maxEntries: Int = 20) {

    private val entries = object : LinkedHashMap<AiReportCacheKey, CachedAiReportEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<AiReportCacheKey, CachedAiReportEntry>?): Boolean {
            return size > maxEntries
        }
    }

    @Synchronized
    fun get(key: AiReportCacheKey): CachedAiReportEntry? = entries[key]

    @Synchronized
    fun put(key: AiReportCacheKey, entry: CachedAiReportEntry) {
        entries[key] = entry
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }

    @Synchronized
    fun size(): Int = entries.size

    companion object {
        fun buildKey(
            query: String,
            searchFilter: SearchFilter,
            tableFilterSignature: String,
            results: List<SearchResult>,
            reportStyle: AiReportStyle,
            modelIdentifier: String,
            instructionsPresetId: String = AiInstructionPreset.DEFAULT_PRESET_ID
        ): AiReportCacheKey {
            return AiReportCacheKey(
                normalizedQuery = ArabicNormalizer.normalize(query).trim(),
                filterSignature = buildFilterSignature(searchFilter, tableFilterSignature),
                resultsFingerprint = buildResultsFingerprint(results),
                reportStyle = reportStyle,
                modelIdentifier = modelIdentifier,
                instructionsPresetId = instructionsPresetId
            )
        }

        fun buildFilterSignature(
            filter: SearchFilter,
            tableFilterSignature: String = ""
        ): String {
            return buildString {
                append("m=").append(filter.method.name)
                append("|d=").append(filter.ignoreDiacritics)
                append("|ext=").append(filter.selectedExtensions.sorted().joinToString(","))
                append("|uri=").append(filter.selectedFileUris.sorted().joinToString(","))
                append("|ws=").append(filter.selectedWorkspaceIds.sorted().joinToString(","))
                if (tableFilterSignature.isNotBlank()) {
                    append("|tbl=").append(tableFilterSignature)
                }
            }
        }

        fun buildResultsFingerprint(results: List<SearchResult>): String {
            if (results.isEmpty()) return "empty"
            val digest = MessageDigest.getInstance("SHA-256")
            for (res in results) {
                val line = "${res.id}|${res.fileUri}|${res.fileName}|${res.location}|${res.rowNumber}|${res.snippet}\n"
                digest.update(line.toByteArray(Charsets.UTF_8))
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
