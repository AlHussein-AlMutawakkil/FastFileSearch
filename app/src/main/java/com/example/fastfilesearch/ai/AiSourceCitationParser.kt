package com.example.fastfilesearch.ai

import com.example.fastfilesearch.model.SearchResult
import com.example.fastfilesearch.util.ArabicNormalizer

data class CitationTarget(
    val fileUri: String,
    val fileName: String,
    val sheetName: String?,
    val rowNumber: Int,
    val resultId: Long,
    val exactRowMatch: Boolean
) {
    val displayTag: String
        get() = "[$fileName • صف $rowNumber]"
}

sealed interface AiTextSegment {
    data class PlainText(val text: String) : AiTextSegment
    data class CitationChip(
        val rawText: String,
        val fileNameQuery: String,
        val rowNumber: Int?,
        val target: CitationTarget?,
        val citationId: Int? = null
    ) : AiTextSegment
}

/**
 * Parses inline source citations from AI-generated markdown:
 * - Silent numbered citations `[#1]`, `[#2]`, `[#1, #2]` resolved deterministically via [citationMap]
 * - Legacy `[اسم الملف • صف X]` citations resolved against [SearchResult] entries for backward compatibility
 */
object AiSourceCitationParser {

    private val SILENT_CITATION_REGEX = Regex(
        """\[\s*#\s*[0-9\u0660-\u0669\u06F0-\u06F9]+(?:\s*[,،]\s*#?\s*[0-9\u0660-\u0669\u06F0-\u06F9]+)*\s*\]"""
    )

    private val DIGIT_RUN_REGEX = Regex("""[0-9\u0660-\u0669\u06F0-\u06F9]+""")

    // Matches `[filename • صف 12]`, `[filename - صف ١٢]`, `[filename | سطر 3]`, etc.
    private val LEGACY_CITATION_REGEX = Regex(
        """\[([^\]\n•|\-,،#]+?)\s*[•|\-,،]\s*(?:الصف|صفحة|فقرة|سطر|صف|row|line|page)?\s*:?\s*([0-9\u0660-\u0669\u06F0-\u06F9]+)\]""",
        RegexOption.IGNORE_CASE
    )

    private data class MatchedCitation(
        val range: IntRange,
        val isSilent: Boolean,
        val matchResult: MatchResult
    )

    fun normalizeDigits(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            when (ch) {
                in '\u0660'..'\u0669' -> sb.append(('0'.code + (ch.code - '\u0660'.code)).toChar())
                in '\u06F0'..'\u06F9' -> sb.append(('0'.code + (ch.code - '\u06F0'.code)).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun parseSegments(
        text: String,
        citationMap: Map<Int, CitationTarget>
    ): List<AiTextSegment> = parseSegments(text, emptyList(), citationMap)

    fun parseSegments(
        text: String,
        results: List<SearchResult>,
        citationMap: Map<Int, CitationTarget> = emptyMap()
    ): List<AiTextSegment> {
        if (text.isEmpty()) return emptyList()

        val allMatches = ArrayList<MatchedCitation>()
        for (m in SILENT_CITATION_REGEX.findAll(text)) {
            allMatches.add(MatchedCitation(m.range, isSilent = true, matchResult = m))
        }
        for (m in LEGACY_CITATION_REGEX.findAll(text)) {
            allMatches.add(MatchedCitation(m.range, isSilent = false, matchResult = m))
        }
        allMatches.sortBy { it.range.first }

        val segments = ArrayList<AiTextSegment>()
        var lastIndex = 0

        for (matched in allMatches) {
            if (matched.range.first < lastIndex) continue
            if (matched.range.first > lastIndex) {
                segments.add(AiTextSegment.PlainText(text.substring(lastIndex, matched.range.first)))
            }

            if (matched.isSilent) {
                val ids = DIGIT_RUN_REGEX.findAll(matched.matchResult.value)
                    .mapNotNull { normalizeDigits(it.value).toIntOrNull() }
                    .toList()
                if (ids.size <= 1) {
                    val cid = ids.firstOrNull()
                    val target = cid?.let { resolveSilentCitation(it, citationMap) }
                    segments.add(
                        AiTextSegment.CitationChip(
                            rawText = matched.matchResult.value,
                            fileNameQuery = cid?.let { "#$it" } ?: matched.matchResult.value,
                            rowNumber = target?.rowNumber,
                            target = target,
                            citationId = cid
                        )
                    )
                } else {
                    ids.forEachIndexed { idx, cid ->
                        if (idx > 0) {
                            segments.add(AiTextSegment.PlainText(" "))
                        }
                        val target = resolveSilentCitation(cid, citationMap)
                        segments.add(
                            AiTextSegment.CitationChip(
                                rawText = "[#$cid]",
                                fileNameQuery = "#$cid",
                                rowNumber = target?.rowNumber,
                                target = target,
                                citationId = cid
                            )
                        )
                    }
                }
            } else {
                val fileQuery = matched.matchResult.groupValues[1].trim()
                val rowNum = normalizeDigits(matched.matchResult.groupValues[2].trim()).toIntOrNull()
                val target = resolveCitation(fileQuery, rowNum, results)
                segments.add(
                    AiTextSegment.CitationChip(
                        rawText = matched.matchResult.value,
                        fileNameQuery = fileQuery,
                        rowNumber = rowNum,
                        target = target,
                        citationId = null
                    )
                )
            }

            lastIndex = matched.range.last + 1
        }

        if (lastIndex < text.length) {
            segments.add(AiTextSegment.PlainText(text.substring(lastIndex)))
        }
        return segments
    }

    fun extractVerifiedCitations(
        text: String,
        citationMap: Map<Int, CitationTarget>
    ): List<CitationTarget> = extractVerifiedCitations(text, emptyList(), citationMap)

    fun extractVerifiedCitations(
        text: String,
        results: List<SearchResult>,
        citationMap: Map<Int, CitationTarget> = emptyMap()
    ): List<CitationTarget> {
        if (text.isBlank() || (results.isEmpty() && citationMap.isEmpty())) return emptyList()
        val seen = LinkedHashSet<Triple<String, String?, Int>>()
        val targets = ArrayList<CitationTarget>()

        for (segment in parseSegments(text, results, citationMap)) {
            if (segment is AiTextSegment.CitationChip && segment.target != null) {
                val t = segment.target
                val key = Triple(t.fileUri.ifBlank { t.fileName }, t.sheetName, t.rowNumber)
                if (seen.add(key)) {
                    targets.add(t)
                }
            }
        }
        return targets
    }

    fun resolveSilentCitation(
        citationId: Int,
        citationMap: Map<Int, CitationTarget>
    ): CitationTarget? = citationMap[citationId]

    fun resolveCitation(
        fileNameQuery: String,
        rowNumber: Int?,
        results: List<SearchResult>
    ): CitationTarget? {
        if (fileNameQuery.isBlank() || results.isEmpty()) return null

        val cleanQuery = fileNameQuery.trim()
        val normQuery = ArabicNormalizer.normalize(cleanQuery)
        val normQueryWithoutExt = normQuery.substringBeforeLast('.', normQuery)

        val perFileCounts = HashMap<String, Int>()
        val indexed = results.map { res ->
            val fileKey = res.fileUri.ifBlank { res.fileName }
            val idxInFile = perFileCounts[fileKey] ?: 0
            perFileCounts[fileKey] = idxInFile + 1
            val resolvedRow = SearchResultsPreAnalyzer.resolveDisplayRowNumber(res, idxInFile)
            Pair(res, resolvedRow)
        }

        // 1. Exact fileName match (case-insensitive / Arabic-normalized)
        var fileCandidates = indexed.filter { (res, _) ->
            res.fileName.equals(cleanQuery, ignoreCase = true) ||
                ArabicNormalizer.normalize(res.fileName) == normQuery
        }

        // 2. Match without extension (if LLM dropped `.xlsx` / `.pdf`)
        if (fileCandidates.isEmpty()) {
            fileCandidates = indexed.filter { (res, _) ->
                val baseName = ArabicNormalizer.normalize(res.fileName.substringBeforeLast('.'))
                baseName.isNotEmpty() && baseName == normQueryWithoutExt
            }
        }

        // 3. Partial contains fallback when unambiguous (single file matches)
        if (fileCandidates.isEmpty() && normQuery.length >= 3) {
            val partial = indexed.filter { (res, _) ->
                val normFile = ArabicNormalizer.normalize(res.fileName)
                normFile.contains(normQuery) || normQuery.contains(normFile.substringBeforeLast('.'))
            }
            val distinctFiles = partial.map { it.first.fileUri.ifBlank { it.first.fileName } }.distinct()
            if (distinctFiles.size == 1) {
                fileCandidates = partial
            }
        }

        if (fileCandidates.isEmpty()) return null

        if (rowNumber != null) {
            val exactRow = fileCandidates.firstOrNull { (_, row) -> row == rowNumber }
            if (exactRow != null) {
                val res = exactRow.first
                return CitationTarget(
                    fileUri = res.fileUri,
                    fileName = res.fileName,
                    sheetName = res.sheetName,
                    rowNumber = exactRow.second,
                    resultId = res.id,
                    exactRowMatch = true
                )
            }
        }

        val fallback = fileCandidates.first()
        return CitationTarget(
            fileUri = fallback.first.fileUri,
            fileName = fallback.first.fileName,
            sheetName = fallback.first.sheetName,
            rowNumber = fallback.second,
            resultId = fallback.first.id,
            exactRowMatch = false
        )
    }
}
