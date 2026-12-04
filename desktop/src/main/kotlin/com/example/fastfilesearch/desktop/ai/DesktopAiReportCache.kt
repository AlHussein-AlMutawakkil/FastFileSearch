package com.example.fastfilesearch.desktop.ai

import com.example.fastfilesearch.desktop.model.SearchFilter
import com.example.fastfilesearch.desktop.model.SearchResult
import com.example.fastfilesearch.desktop.util.ArabicNormalizer
import java.security.MessageDigest

data class DesktopAiReportCacheKey(
    val normalizedQuery: String,
    val filterSignature: String,
    val resultsFingerprint: String,
    val reportStyle: DesktopAiReportStyle,
    val modelIdentifier: String,
    val instructionsPresetId: String = DesktopAiInstructionPreset.DEFAULT_PRESET_ID
)

data class DesktopCachedAiReportEntry(
    val reportText: String,
    val backendUsed: DesktopAiBackendType?,
    val hardwareLabel: String? = null,
    val createdAtMs: Long = System.currentTimeMillis()
)

class DesktopAiReportCache(private val maxEntries: Int = 20) {

    private val entries = object : LinkedHashMap<DesktopAiReportCacheKey, DesktopCachedAiReportEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<DesktopAiReportCacheKey, DesktopCachedAiReportEntry>?): Boolean {
            return size > maxEntries
        }
    }

    @Synchronized
    fun get(key: DesktopAiReportCacheKey): DesktopCachedAiReportEntry? = entries[key]

    @Synchronized
    fun put(key: DesktopAiReportCacheKey, entry: DesktopCachedAiReportEntry) {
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
            reportStyle: DesktopAiReportStyle,
            modelIdentifier: String,
            instructionsPresetId: String = DesktopAiInstructionPreset.DEFAULT_PRESET_ID
        ): DesktopAiReportCacheKey {
            return DesktopAiReportCacheKey(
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
