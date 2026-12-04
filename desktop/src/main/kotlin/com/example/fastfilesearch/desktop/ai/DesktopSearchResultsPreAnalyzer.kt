package com.example.fastfilesearch.desktop.ai

import com.example.fastfilesearch.desktop.model.SearchResult
import com.example.fastfilesearch.desktop.parser.DesktopFileParserDispatcher
import com.example.fastfilesearch.desktop.ui.DesktopTableCellHelper
import com.example.fastfilesearch.desktop.util.ArabicNormalizer
import java.util.IdentityHashMap
import kotlin.math.ceil

data class DesktopFileTypeStat(
    val categoryLabel: String,
    val fileCount: Int,
    val recordCount: Int
)

data class DesktopFileRecordStat(
    val fileUri: String,
    val fileName: String,
    val typeLabel: String,
    val recordCount: Int
)

data class DesktopCitationOccurrence(
    val fileUri: String,
    val fileName: String,
    val sheetName: String?,
    val rowNumber: Int,
    val rawValue: String
)

data class DesktopDuplicateGroup(
    val normalizedSignature: String,
    val displaySample: String,
    val occurrences: List<DesktopCitationOccurrence>
) {
    val distinctFileCount: Int
        get() = occurrences.map { it.fileUri.ifBlank { it.fileName } }.distinct().size
}

data class DesktopEntityDiscrepancy(
    val entityDisplay: String,
    val fieldLabel: String,
    val distinctValues: List<String>,
    val occurrences: List<DesktopCitationOccurrence>
)

data class DesktopRecurringEntityStat(
    val entityDisplay: String,
    val count: Int,
    val fileCount: Int
)

data class DesktopCleanedCompactRecord(
    val citationId: Int,
    val resultId: Long,
    val fileUri: String,
    val fileName: String,
    val sheetName: String?,
    val rowNumber: Int,
    val contextTitle: String,
    val citationTag: String,
    val isTabular: Boolean,
    val fields: List<Pair<String, String>>,
    val compactLine: String,
    val score: Int
)

data class DesktopExactUiStatistics(
    val totalRecords: Int,
    val totalFiles: Int,
    val totalSheetsOrTables: Int,
    val fileTypeStats: List<DesktopFileTypeStat>,
    val perFileStats: List<DesktopFileRecordStat>,
    val duplicateRecordsCount: Int,
    val crossFileDuplicates: List<DesktopDuplicateGroup>,
    val discrepanciesCount: Int,
    val entityDiscrepancies: List<DesktopEntityDiscrepancy>,
    val topRecurringEntities: List<DesktopRecurringEntityStat>,
    val analyzedRecordsCount: Int,
    val analysisScopeSummary: String
)

data class DesktopLlmContextPayload(
    val query: String,
    val selectedRecords: List<DesktopCleanedCompactRecord>,
    val contextText: String,
    val citationMap: Map<Int, DesktopCitationTarget>,
    val estimatedTokens: Int,
    val totalCleanedColumnsDropped: Int
)

data class DesktopPreAnalysisReport(
    val query: String,
    val uiStats: DesktopExactUiStatistics,
    val llmPayload: DesktopLlmContextPayload
)

object DesktopSearchResultsPreAnalyzer {

    const val MAX_SELECTED_RECORDS = 20
    const val MAX_PACKED_CONTEXT_TOKENS = 2800
    private const val MAX_SNIPPET_CHARS = 240
    private const val MAX_FIELD_VALUE_CHARS = 90
    private val WHITESPACE_REGEX = "\\s+".toRegex()
    private val NUMBER_TOKEN_REGEX = "\\d+(?:[.,]\\d+)?".toRegex()
    private val SLASH_REGEX = "[/\\\\]+".toRegex()

    private val ENTITY_HEADER_KEYWORDS = listOf(
        "الاسم", "اسم", "الموظف", "موظف", "العميل", "عميل", "المورد", "مورد",
        "الطالب", "طالب", "المريض", "مريض", "الشركة", "شركة", "الجهة", "جهة",
        "الكيان", "كيان", "المنتج", "منتج", "العنوان", "الرقم الوظيفي", "رقم الهوية",
        "الهوية", "الكود", "كود", "name", "employee", "client", "customer",
        "vendor", "student", "company", "entity", "title", "code", "id"
    )

    fun resolveFileTypeCategory(fileName: String): String {
        return when (DesktopFileParserDispatcher.getExtension(fileName)) {
            "xlsx", "xls" -> "Excel"
            "mdb", "accdb" -> "Access"
            "docx", "doc" -> "Word"
            "pdf" -> "PDF"
            "csv" -> "CSV"
            "txt", "log" -> "TXT"
            "json" -> "JSON"
            "md" -> "Markdown"
            else -> DesktopFileParserDispatcher.getExtension(fileName).uppercase().ifEmpty { "أخرى" }
        }
    }

    fun resolveDisplayRowNumber(result: SearchResult, fallbackIndexInFile: Int): Int {
        result.rowNumber?.takeIf { it > 0 }?.let { return it }
        val extracted = DesktopTableCellHelper.extractSheetAndRow(result.location).second.toIntOrNull()
        if (extracted != null && extracted > 0) return extracted
        return fallbackIndexInFile + 1
    }

    fun extractCleanFileTitle(fileName: String): String {
        val base = fileName.substringAfterLast('/').substringAfterLast('\\').trim()
        val lastDot = base.lastIndexOf('.')
        val withoutExt = if (lastDot > 0 && lastDot < base.length - 1) {
            val ext = base.substring(lastDot + 1)
            if (ext.length in 1..8 && ext.all { it.isLetterOrDigit() }) {
                base.substring(0, lastDot)
            } else {
                base
            }
        } else {
            base
        }
        return withoutExt
            .replace(SLASH_REGEX, " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
            .ifBlank { "سجل بيانات" }
    }

    fun buildCleanContextTitle(
        fileName: String,
        sheetName: String?,
        location: String,
        isTabular: Boolean
    ): String {
        val cleanFile = extractCleanFileTitle(fileName)
        val rawSheet = sheetName?.trim()?.takeIf { it.isNotBlank() } ?: extractExplicitSheetName(location)
        if (rawSheet.isNullOrBlank()) return cleanFile

        val cleanSheet = rawSheet
            .replace(SLASH_REGEX, " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
        if (cleanSheet.isBlank() || cleanSheet.equals(cleanFile, ignoreCase = true)) {
            return cleanFile
        }

        val formattedSheet = when {
            cleanSheet.startsWith("ورقة") ||
                cleanSheet.startsWith("جدول") ||
                cleanSheet.startsWith("Sheet", ignoreCase = true) -> cleanSheet
            location.contains("جدول:") -> "جدول $cleanSheet"
            location.contains("ورقة:") || isTabular -> "ورقة $cleanSheet"
            else -> cleanSheet
        }
        return "$cleanFile — $formattedSheet"
    }

    fun estimateTokens(text: String): Int {
        if (text.isEmpty()) return 0
        var weighted = 0.0
        for (ch in text) {
            weighted += when {
                ch.isWhitespace() -> 0.25
                ch.code < 128 -> 0.35
                else -> 0.65
            }
        }
        return ceil(weighted).toInt().coerceAtLeast(1)
    }

    fun analyze(
        query: String,
        results: List<SearchResult>,
        maxRecords: Int = MAX_SELECTED_RECORDS,
        maxContextTokens: Int = MAX_PACKED_CONTEXT_TOKENS
    ): DesktopPreAnalysisReport {
        if (results.isEmpty()) {
            return DesktopPreAnalysisReport(
                query = query,
                uiStats = DesktopExactUiStatistics(
                    totalRecords = 0,
                    totalFiles = 0,
                    totalSheetsOrTables = 0,
                    fileTypeStats = emptyList(),
                    perFileStats = emptyList(),
                    duplicateRecordsCount = 0,
                    crossFileDuplicates = emptyList(),
                    discrepanciesCount = 0,
                    entityDiscrepancies = emptyList(),
                    topRecurringEntities = emptyList(),
                    analyzedRecordsCount = 0,
                    analysisScopeSummary = "لا توجد نتائج مطابقة للتحليل"
                ),
                llmPayload = DesktopLlmContextPayload(
                    query = query,
                    selectedRecords = emptyList(),
                    contextText = "",
                    citationMap = emptyMap(),
                    estimatedTokens = 0,
                    totalCleanedColumnsDropped = 0
                )
            )
        }

        val resultsByFile = results.groupBy { it.fileUri.ifBlank { it.fileName } }
        val perFileStats = resultsByFile.map { (fileKey, fileRows) ->
            val fileName = fileRows.firstOrNull()?.fileName.orEmpty()
            DesktopFileRecordStat(
                fileUri = fileKey,
                fileName = fileName,
                typeLabel = resolveFileTypeCategory(fileName),
                recordCount = fileRows.size
            )
        }.sortedByDescending { it.recordCount }

        val fileTypeStats = perFileStats
            .groupBy { it.typeLabel }
            .map { (category, files) ->
                DesktopFileTypeStat(
                    categoryLabel = category,
                    fileCount = files.size,
                    recordCount = files.sumOf { it.recordCount }
                )
            }
            .sortedByDescending { it.recordCount }

        val cleanedEntries = ArrayList<InternalCleanedEntry>(results.size)
        var droppedColumnsCount = 0

        val perFileCounter = HashMap<String, Int>()
        val indexedResults = results.map { res ->
            val fileKey = res.fileUri.ifBlank { res.fileName }
            val idxInFile = perFileCounter[fileKey] ?: 0
            perFileCounter[fileKey] = idxInFile + 1
            val displayRow = resolveDisplayRowNumber(res, idxInFile)
            val isTabular = !DesktopTableCellHelper.isDocumentType(res.fileName) &&
                DesktopTableCellHelper.isTabular(res.fileName, res.snippet)
            val explicitSheet = res.sheetName?.trim()?.takeIf { it.isNotBlank() }
                ?: extractExplicitSheetName(res.location)
            val groupingSheet = if (isTabular) {
                explicitSheet ?: DesktopTableCellHelper.extractSheetAndRow(res.location).first
            } else {
                explicitSheet
            }
            IndexedEntryMeta(
                result = res,
                fileKey = fileKey,
                displayRow = displayRow,
                isTabular = isTabular,
                explicitSheetName = explicitSheet,
                groupingSheetName = groupingSheet
            )
        }

        val totalSheetsOrTables = indexedResults
            .mapNotNull { it.explicitSheetName }
            .distinct()
            .size

        val tabularGroups = indexedResults
            .filter { it.isTabular }
            .groupBy { Pair(it.fileKey, it.groupingSheetName ?: "ورقة 1") }

        val cleanedTabularByIdentity = IdentityHashMap<SearchResult, InternalCleanedEntry>()
        for ((_, sheetEntries) in tabularGroups) {
            val rawHeaders = sheetEntries
                .firstOrNull { it.result.columnHeaders.isNotEmpty() }
                ?.result?.columnHeaders
                ?: emptyList()
            val parsedRows = sheetEntries.map { DesktopTableCellHelper.splitIntoCells(it.result.snippet) }
            val maxCols = maxOf(
                rawHeaders.size,
                parsedRows.maxOfOrNull { it.size } ?: 0
            )
            if (maxCols == 0) continue

            val keptIndices = ArrayList<Int>(maxCols)
            val seenColumnSignatures = ArrayList<Pair<String, List<String>>>()

            for (colIdx in 0 until maxCols) {
                val colValues = parsedRows.map { row -> row.getOrNull(colIdx)?.trim().orEmpty() }
                if (colValues.all { it.isEmpty() }) {
                    droppedColumnsCount++
                    continue
                }

                val headerRaw = rawHeaders.getOrNull(colIdx)?.trim().orEmpty()
                val normHeader = ArabicNormalizer.normalize(headerRaw)
                val normValues = colValues.map { ArabicNormalizer.normalize(it).replace(WHITESPACE_REGEX, " ").trim() }

                val isDuplicateCol = seenColumnSignatures.any { (prevNormHeader, prevNormValues) ->
                    prevNormValues == normValues &&
                        (normHeader == prevNormHeader || normHeader.isBlank() || prevNormHeader.isBlank())
                }
                if (isDuplicateCol) {
                    droppedColumnsCount++
                } else {
                    keptIndices.add(colIdx)
                    seenColumnSignatures.add(Pair(normHeader, normValues))
                }
            }

            sheetEntries.forEachIndexed { rowIdx, meta ->
                val res = meta.result
                val cells = parsedRows[rowIdx]
                val fields = ArrayList<Pair<String, String>>(keptIndices.size)
                val positionalHeaders = ArrayList<Boolean>(keptIndices.size)

                for (colIdx in keptIndices) {
                    val value = cells.getOrNull(colIdx)?.trim().orEmpty()
                    if (value.isNotEmpty()) {
                        val header = rawHeaders.getOrNull(colIdx)?.trim().orEmpty()
                        val hasCustomHeader = header.isNotEmpty()
                        val label = if (hasCustomHeader) header else "عمود ${colIdx + 1}"
                        fields.add(Pair(label, value))
                        positionalHeaders.add(!hasCustomHeader)
                    }
                }

                val contextTitle = buildCleanContextTitle(
                    fileName = res.fileName,
                    sheetName = meta.explicitSheetName,
                    location = res.location,
                    isTabular = true
                )
                val bodyText = if (fields.isNotEmpty()) {
                    fields.joinToString(" | ") { (k, v) -> "$k: ${truncateText(v, MAX_FIELD_VALUE_CHARS)}" }
                } else {
                    "النص: ${truncateText(res.snippet.replace(WHITESPACE_REGEX, " ").trim(), MAX_SNIPPET_CHARS)}"
                }

                cleanedTabularByIdentity[res] = InternalCleanedEntry(
                    result = res,
                    fileKey = meta.fileKey,
                    sheetName = meta.explicitSheetName,
                    displayRow = meta.displayRow,
                    isTabular = true,
                    fields = fields,
                    isGenericHeader = positionalHeaders,
                    contextTitle = contextTitle,
                    bodyWithoutId = "سياق البيانات: $contextTitle | $bodyText"
                )
            }
        }

        for (meta in indexedResults) {
            val res = meta.result
            val existing = cleanedTabularByIdentity[res]
            if (existing != null) {
                cleanedEntries.add(existing)
            } else {
                val cleanSnippet = res.snippet.replace(WHITESPACE_REGEX, " ").trim()
                val contextTitle = buildCleanContextTitle(
                    fileName = res.fileName,
                    sheetName = meta.explicitSheetName,
                    location = res.location,
                    isTabular = false
                )
                cleanedEntries.add(
                    InternalCleanedEntry(
                        result = res,
                        fileKey = meta.fileKey,
                        sheetName = meta.explicitSheetName,
                        displayRow = meta.displayRow,
                        isTabular = false,
                        fields = emptyList(),
                        isGenericHeader = emptyList(),
                        contextTitle = contextTitle,
                        bodyWithoutId = "سياق البيانات: $contextTitle | النص: ${truncateText(cleanSnippet, MAX_SNIPPET_CHARS)}"
                    )
                )
            }
        }

        val allDuplicates = detectDuplicates(cleanedEntries)
        val allDiscrepancies = detectEntityDiscrepancies(query, cleanedEntries)
        val topRecurringEntities = computeTopRecurringEntities(query, cleanedEntries)

        val duplicateRecordKeys = allDuplicates
            .flatMap { it.occurrences }
            .map { Triple(it.fileUri, it.fileName, it.rowNumber) }
            .toSet()

        val discrepancyRecordKeys = allDiscrepancies
            .flatMap { it.occurrences }
            .map { Triple(it.fileUri, it.fileName, it.rowNumber) }
            .toSet()

        val normQuery = ArabicNormalizer.normalize(query).trim()
        val queryTokens = normQuery.split(WHITESPACE_REGEX).filter { it.isNotBlank() }
        val rawTokens = query.trim().split(WHITESPACE_REGEX).filter { it.isNotBlank() }

        val scoredCandidates = cleanedEntries.map { entry ->
            val recKey = Triple(entry.fileKey, entry.result.fileName, entry.displayRow)
            var score = if (entry.isTabular) 5 else 2
            if (recKey in discrepancyRecordKeys) score += 60
            if (recKey in duplicateRecordKeys) score += 25

            val rawText = entry.result.snippet
            val normText = ArabicNormalizer.normalize(rawText)
            for (rt in rawTokens) {
                if (rawText.contains(rt)) score += 12
            }
            for (qt in queryTokens) {
                if (normText.contains(qt)) score += 8
            }

            Pair(entry, score)
        }

        val fileBuckets = scoredCandidates
            .groupBy { it.first.fileKey }
            .values
            .map { bucket -> bucket.sortedByDescending { it.second }.toMutableList() }
            .sortedByDescending { it.firstOrNull()?.second ?: 0 }

        val candidateEntries = ArrayList<Pair<InternalCleanedEntry, Int>>(maxRecords.coerceAtMost(scoredCandidates.size))
        while (candidateEntries.size < maxRecords) {
            var addedInPass = false
            for (bucket in fileBuckets) {
                if (bucket.isNotEmpty()) {
                    candidateEntries.add(bucket.removeAt(0))
                    addedInPass = true
                    if (candidateEntries.size >= maxRecords) break
                }
            }
            if (!addedInPass) break
        }

        val finalSelected = ArrayList<DesktopCleanedCompactRecord>(candidateEntries.size)
        val citationMap = LinkedHashMap<Int, DesktopCitationTarget>(candidateEntries.size)
        val contextBuilder = StringBuilder()
        val cleanQuery = query.trim()
        if (cleanQuery.isNotEmpty()) {
            contextBuilder.append("موضوع البحث: ").append(cleanQuery).append("\n\n")
        }
        contextBuilder.append("السجلات المتاحة للتحليل:\n")

        val seenRowContentSignatures = HashSet<String>()
        var currentTokens = estimateTokens(contextBuilder.toString())

        for ((entry, score) in candidateEntries) {
            val contentSignature = computeRowContentSignature(entry)
            if (!seenRowContentSignatures.add(contentSignature)) continue

            val citationId = finalSelected.size + 1
            val citationTag = "[#$citationId]"
            val fullLine = entry.bodyWithoutId
            val lineWithNewline = "$fullLine\n"
            val lineTokens = estimateTokens(lineWithNewline)

            if (finalSelected.isNotEmpty() && currentTokens + lineTokens > maxContextTokens) {
                break
            }

            val finalCompactLine: String
            if (finalSelected.isEmpty() && currentTokens + lineTokens > maxContextTokens) {
                val remainingTokens = (maxContextTokens - currentTokens).coerceAtLeast(80)
                val maxChars = (remainingTokens * 1.5).toInt().coerceAtLeast(80)
                finalCompactLine = truncateText(fullLine, maxChars)
                contextBuilder.append(finalCompactLine).append('\n')
                currentTokens = estimateTokens(contextBuilder.toString())
            } else {
                finalCompactLine = fullLine
                contextBuilder.append(lineWithNewline)
                currentTokens += lineTokens
            }

            finalSelected.add(
                DesktopCleanedCompactRecord(
                    citationId = citationId,
                    resultId = entry.result.id,
                    fileUri = entry.result.fileUri,
                    fileName = entry.result.fileName,
                    sheetName = entry.sheetName,
                    rowNumber = entry.displayRow,
                    contextTitle = entry.contextTitle,
                    citationTag = citationTag,
                    isTabular = entry.isTabular,
                    fields = entry.fields,
                    compactLine = finalCompactLine,
                    score = score
                )
            )
            citationMap[citationId] = DesktopCitationTarget(
                fileUri = entry.result.fileUri,
                fileName = entry.result.fileName,
                sheetName = entry.sheetName,
                rowNumber = entry.displayRow,
                resultId = entry.result.id,
                exactRowMatch = true
            )
            if (currentTokens >= maxContextTokens) break
        }

        val contextText = contextBuilder.toString().trim()
        val analyzedCount = finalSelected.size
        val scopeSummary = if (analyzedCount < results.size) {
            "إحصاء كامل لـ ${results.size} سجلاً • تحليل سياقي لأهم $analyzedCount سجلاً"
        } else {
            "إحصاء كامل لـ ${results.size} سجلاً • تحليل سياقي لجميع السجلات ($analyzedCount)"
        }

        return DesktopPreAnalysisReport(
            query = query,
            uiStats = DesktopExactUiStatistics(
                totalRecords = results.size,
                totalFiles = perFileStats.size,
                totalSheetsOrTables = totalSheetsOrTables,
                fileTypeStats = fileTypeStats,
                perFileStats = perFileStats,
                duplicateRecordsCount = allDuplicates.size,
                crossFileDuplicates = allDuplicates.take(10),
                discrepanciesCount = allDiscrepancies.size,
                entityDiscrepancies = allDiscrepancies.take(12),
                topRecurringEntities = topRecurringEntities,
                analyzedRecordsCount = analyzedCount,
                analysisScopeSummary = scopeSummary
            ),
            llmPayload = DesktopLlmContextPayload(
                query = query,
                selectedRecords = finalSelected,
                contextText = contextText,
                citationMap = citationMap,
                estimatedTokens = estimateTokens(contextText),
                totalCleanedColumnsDropped = droppedColumnsCount
            )
        )
    }

    private fun computeRowContentSignature(entry: InternalCleanedEntry): String {
        return if (entry.fields.isNotEmpty()) {
            entry.fields.joinToString("||") { (k, v) ->
                "${ArabicNormalizer.normalize(k).trim()}=${ArabicNormalizer.normalize(v).trim()}"
            }
        } else {
            ArabicNormalizer.normalize(entry.result.snippet)
                .replace(WHITESPACE_REGEX, " ")
                .trim()
        }
    }

    private fun extractExplicitSheetName(location: String): String? {
        if (location.contains("ورقة:")) {
            return location.substringAfter("ورقة:").substringBefore("،").trim().takeIf { it.isNotBlank() }
        }
        if (location.contains("جدول:")) {
            return location.substringAfter("جدول:").substringBefore("،").trim().takeIf { it.isNotBlank() }
        }
        return null
    }

    private fun detectDuplicates(entries: List<InternalCleanedEntry>): List<DesktopDuplicateGroup> {
        val buckets = LinkedHashMap<String, MutableList<Pair<String, DesktopCitationOccurrence>>>()
        for (entry in entries) {
            val rawSample: String
            val normSig: String
            if (entry.isTabular && entry.fields.isNotEmpty()) {
                rawSample = entry.fields.joinToString(" | ") { "${it.first}: ${it.second}" }
                normSig = entry.fields.joinToString("|") { (k, v) ->
                    "${ArabicNormalizer.normalize(k)}=${ArabicNormalizer.normalize(v).replace(WHITESPACE_REGEX, " ").trim()}"
                }
            } else {
                rawSample = entry.result.snippet.replace(WHITESPACE_REGEX, " ").trim()
                normSig = ArabicNormalizer.normalize(rawSample).replace(WHITESPACE_REGEX, " ").trim()
            }
            if (normSig.isBlank()) continue
            val occ = DesktopCitationOccurrence(
                fileUri = entry.result.fileUri,
                fileName = entry.result.fileName,
                sheetName = entry.sheetName,
                rowNumber = entry.displayRow,
                rawValue = rawSample
            )
            buckets.getOrPut(normSig) { mutableListOf() }.add(Pair(rawSample, occ))
        }

        return buckets.entries
            .mapNotNull { (sig, list) ->
                val unique = list.distinctBy {
                    Triple(it.second.fileUri.ifBlank { it.second.fileName }, it.second.sheetName, it.second.rowNumber)
                }
                if (unique.size < 2) return@mapNotNull null
                DesktopDuplicateGroup(
                    normalizedSignature = sig,
                    displaySample = truncateText(unique.first().first, 140),
                    occurrences = unique.map { it.second }
                )
            }
            .sortedWith(
                compareByDescending<DesktopDuplicateGroup> { it.distinctFileCount }
                    .thenByDescending { it.occurrences.size }
            )
    }

    private fun detectEntityDiscrepancies(
        query: String,
        entries: List<InternalCleanedEntry>
    ): List<DesktopEntityDiscrepancy> {
        val normQuery = ArabicNormalizer.normalize(query).trim()
        val discrepancies = ArrayList<DesktopEntityDiscrepancy>()

        data class TabularRowEntity(
            val entry: InternalCleanedEntry,
            val entityKey: String,
            val entityRaw: String
        )

        val entityRows = ArrayList<TabularRowEntity>()
        for (entry in entries) {
            if (!entry.isTabular || entry.fields.isEmpty()) continue
            val entityField = pickEntityField(entry.fields, normQuery) ?: continue
            val entityRaw = entityField.second.trim()
            val entityKey = ArabicNormalizer.normalize(entityRaw).replace(WHITESPACE_REGEX, " ").trim()
            if (entityKey.length < 2) continue
            entityRows.add(TabularRowEntity(entry, entityKey, entityRaw))
        }

        val byEntity = entityRows.groupBy { it.entityKey }
        for ((_, groupRows) in byEntity) {
            val distinctFiles = groupRows.map { it.entry.fileKey }.distinct()
            if (distinctFiles.size < 2) continue

            val entityDisplay = groupRows.first().entityRaw
            val distinctRawNames = groupRows.map { it.entityRaw }.distinct()
            if (distinctRawNames.size >= 2) {
                discrepancies.add(
                    DesktopEntityDiscrepancy(
                        entityDisplay = entityDisplay,
                        fieldLabel = "الاسم / الكيان",
                        distinctValues = distinctRawNames,
                        occurrences = groupRows.map {
                            DesktopCitationOccurrence(
                                fileUri = it.entry.result.fileUri,
                                fileName = it.entry.result.fileName,
                                sheetName = it.entry.sheetName,
                                rowNumber = it.entry.displayRow,
                                rawValue = it.entityRaw
                            )
                        }
                    )
                )
            }

            val fieldBuckets = LinkedHashMap<String, MutableList<Pair<String, DesktopCitationOccurrence>>>()
            val displayLabels = HashMap<String, String>()

            for (row in groupRows) {
                row.entry.fields.forEachIndexed { idx, (header, rawVal) ->
                    val normVal = ArabicNormalizer.normalize(rawVal).replace(WHITESPACE_REGEX, " ").trim()
                    if (normVal == row.entityKey) return@forEachIndexed

                    val isGeneric = row.entry.isGenericHeader.getOrElse(idx) { false }
                    val fieldKey = if (isGeneric) "pos_$idx" else "hdr_${ArabicNormalizer.normalize(header)}"
                    displayLabels.putIfAbsent(fieldKey, header)
                    fieldBuckets.getOrPut(fieldKey) { mutableListOf() }.add(
                        Pair(
                            rawVal.trim(),
                            DesktopCitationOccurrence(
                                fileUri = row.entry.result.fileUri,
                                fileName = row.entry.result.fileName,
                                sheetName = row.entry.sheetName,
                                rowNumber = row.entry.displayRow,
                                rawValue = rawVal.trim()
                            )
                        )
                    )
                }
            }

            for ((fieldKey, valuesList) in fieldBuckets) {
                val distinctFileCount = valuesList.map { it.second.fileUri.ifBlank { it.second.fileName } }.distinct().size
                if (distinctFileCount < 2) continue
                val distinctRawValues = valuesList.map { it.first }.distinct()
                if (distinctRawValues.size >= 2) {
                    discrepancies.add(
                        DesktopEntityDiscrepancy(
                            entityDisplay = entityDisplay,
                            fieldLabel = displayLabels[fieldKey] ?: "قيمة",
                            distinctValues = distinctRawValues,
                            occurrences = valuesList.map { it.second }
                        )
                    )
                }
            }
        }

        if (normQuery.length >= 2) {
            val docEntries = entries.filter { !it.isTabular }
            val docDistinctFiles = docEntries.map { it.fileKey }.distinct()
            if (docDistinctFiles.size >= 2) {
                val numberOccurrences = ArrayList<Pair<String, DesktopCitationOccurrence>>()
                for (doc in docEntries) {
                    val normText = ArabicNormalizer.normalize(doc.result.snippet)
                    if (!normText.contains(normQuery)) continue
                    val nums = NUMBER_TOKEN_REGEX.findAll(doc.result.snippet).map { it.value }.toList()
                    if (nums.isNotEmpty()) {
                        val valLabel = nums.joinToString("، ")
                        numberOccurrences.add(
                            Pair(
                                valLabel,
                                DesktopCitationOccurrence(
                                    fileUri = doc.result.fileUri,
                                    fileName = doc.result.fileName,
                                    sheetName = doc.sheetName,
                                    rowNumber = doc.displayRow,
                                    rawValue = valLabel
                                )
                            )
                        )
                    }
                }
                val docNumFiles = numberOccurrences.map { it.second.fileUri.ifBlank { it.second.fileName } }.distinct()
                val distinctNumGroups = numberOccurrences.map { it.first }.distinct()
                if (docNumFiles.size >= 2 && distinctNumGroups.size >= 2) {
                    discrepancies.add(
                        DesktopEntityDiscrepancy(
                            entityDisplay = query.trim(),
                            fieldLabel = "أرقام ومبالغ مرتبطة في المستندات",
                            distinctValues = distinctNumGroups,
                            occurrences = numberOccurrences.map { it.second }
                        )
                    )
                }
            }
        }

        return discrepancies
    }

    private fun computeTopRecurringEntities(
        query: String,
        entries: List<InternalCleanedEntry>
    ): List<DesktopRecurringEntityStat> {
        val normQuery = ArabicNormalizer.normalize(query).trim()
        data class Accumulator(
            val displayCounts: MutableMap<String, Int> = LinkedHashMap(),
            var totalCount: Int = 0,
            val fileKeys: MutableSet<String> = HashSet(),
            var fromEntityColumn: Boolean = false
        )

        val countsByNorm = LinkedHashMap<String, Accumulator>()
        for (entry in entries) {
            if (!entry.isTabular || entry.fields.isEmpty()) continue
            val entityField = pickEntityField(entry.fields, normQuery)
            val entityNorm = entityField?.second?.let {
                ArabicNormalizer.normalize(it).replace(WHITESPACE_REGEX, " ").trim()
            }

            val seenInRow = HashSet<String>()
            for ((_, rawVal) in entry.fields) {
                val trimmed = rawVal.replace(WHITESPACE_REGEX, " ").trim()
                if (trimmed.length < 2 || trimmed.length > 80) continue
                val normVal = ArabicNormalizer.normalize(trimmed).replace(WHITESPACE_REGEX, " ").trim()
                if (normVal.length < 2 || !seenInRow.add(normVal)) continue

                val acc = countsByNorm.getOrPut(normVal) { Accumulator() }
                acc.totalCount++
                acc.fileKeys.add(entry.fileKey)
                acc.displayCounts[trimmed] = (acc.displayCounts[trimmed] ?: 0) + 1
                if (normVal == entityNorm) {
                    acc.fromEntityColumn = true
                }
            }
        }

        return countsByNorm.entries
            .filter { it.value.totalCount >= 2 }
            .sortedWith(
                compareByDescending<Map.Entry<String, Accumulator>> { it.value.totalCount }
                    .thenByDescending { it.value.fromEntityColumn }
                    .thenByDescending { it.value.fileKeys.size }
            )
            .take(6)
            .map { (_, acc) ->
                val bestDisplay = acc.displayCounts.maxByOrNull { it.value }?.key ?: ""
                DesktopRecurringEntityStat(
                    entityDisplay = bestDisplay,
                    count = acc.totalCount,
                    fileCount = acc.fileKeys.size
                )
            }
    }

    private fun pickEntityField(
        fields: List<Pair<String, String>>,
        normQuery: String
    ): Pair<String, String>? {
        if (fields.isEmpty()) return null

        fields.firstOrNull { (header, value) ->
            val normHeader = ArabicNormalizer.normalize(header)
            value.isNotBlank() && ENTITY_HEADER_KEYWORDS.any { kw ->
                normHeader.contains(ArabicNormalizer.normalize(kw))
            }
        }?.let { return it }

        if (normQuery.isNotBlank()) {
            fields.firstOrNull { (_, value) ->
                val normVal = ArabicNormalizer.normalize(value)
                normVal.contains(normQuery) && value.any { it.isLetter() }
            }?.let { return it }
        }

        return fields.firstOrNull { (_, value) -> value.any { it.isLetter() } } ?: fields.firstOrNull()
    }

    private fun truncateText(text: String, maxChars: Int): String {
        val clean = text.replace('\n', ' ').replace('\r', ' ').trim()
        return if (clean.length <= maxChars) clean else clean.take(maxChars - 1) + "…"
    }

    private class IndexedEntryMeta(
        val result: SearchResult,
        val fileKey: String,
        val displayRow: Int,
        val isTabular: Boolean,
        val explicitSheetName: String?,
        val groupingSheetName: String?
    )

    private class InternalCleanedEntry(
        val result: SearchResult,
        val fileKey: String,
        val sheetName: String?,
        val displayRow: Int,
        val isTabular: Boolean,
        val fields: List<Pair<String, String>>,
        val isGenericHeader: List<Boolean>,
        val contextTitle: String,
        val bodyWithoutId: String
    )
}
