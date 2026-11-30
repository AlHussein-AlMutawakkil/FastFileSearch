package com.example.fastfilesearch.ai

import com.example.fastfilesearch.model.SearchFilter
import com.example.fastfilesearch.model.SearchMethod
import com.example.fastfilesearch.model.SearchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiReportCacheAndCitationTest {

    private val sampleResults = listOf(
        SearchResult(
            id = 101L,
            fileUri = "content://docs/salaries.xlsx",
            fileName = "رواتب_2026.xlsx",
            location = "ورقة: الرواتب، صف: 12",
            snippet = "إبراهيم علي\t7500",
            query = "إبراهيم",
            sheetName = "الرواتب",
            rowNumber = 12,
            columnHeaders = listOf("الاسم", "الراتب")
        ),
        SearchResult(
            id = 102L,
            fileUri = "content://docs/report.pdf",
            fileName = "التقرير السنوي.pdf",
            location = "صفحة 4",
            snippet = "تقرير أداء الموظف إبراهيم علي",
            query = "إبراهيم",
            rowNumber = 4
        )
    )

    @Test
    fun testCacheHitAndImmediateInvalidationOnQueryFilterOrStyleChange() {
        val cache = AiReportCache()
        val baseFilter = SearchFilter(method = SearchMethod.CONTAINS)

        val key1 = AiReportCache.buildKey(
            query = "إبراهيم",
            searchFilter = baseFilter,
            tableFilterSignature = "",
            results = sampleResults,
            reportStyle = AiReportStyle.CONCISE,
            modelIdentifier = "gemma4.litertlm:1000"
        )
        cache.put(
            key1,
            CachedAiReportEntry(
                reportText = "## تعريف الموضوع وطبيعة البيانات\nتقرير مخزن",
                backendUsed = AiBackendType.GPU,
                fallbackNote = null
            )
        )

        // Exact same inputs -> immediate hit
        val keySame = AiReportCache.buildKey(
            query = "إبراهيم",
            searchFilter = baseFilter,
            tableFilterSignature = "",
            results = sampleResults,
            reportStyle = AiReportStyle.CONCISE,
            modelIdentifier = "gemma4.litertlm:1000"
        )
        assertNotNull(cache.get(keySame))
        assertEquals("## تعريف الموضوع وطبيعة البيانات\nتقرير مخزن", cache.get(keySame)?.reportText)

        // Query changed -> miss
        val keyDifferentQuery = AiReportCache.buildKey(
            query = "محمد",
            searchFilter = baseFilter,
            tableFilterSignature = "",
            results = sampleResults,
            reportStyle = AiReportStyle.CONCISE,
            modelIdentifier = "gemma4.litertlm:1000"
        )
        assertNull(cache.get(keyDifferentQuery))

        // SearchFilter changed (method or extension or diacritics or file URI) -> miss
        val keyDifferentMethod = AiReportCache.buildKey(
            query = "إبراهيم",
            searchFilter = baseFilter.copy(method = SearchMethod.EXACT_PHRASE),
            tableFilterSignature = "",
            results = sampleResults,
            reportStyle = AiReportStyle.CONCISE,
            modelIdentifier = "gemma4.litertlm:1000"
        )
        assertNull(cache.get(keyDifferentMethod))

        val keyDifferentExtFilter = AiReportCache.buildKey(
            query = "إبراهيم",
            searchFilter = baseFilter.copy(selectedExtensions = setOf("xlsx")),
            tableFilterSignature = "",
            results = sampleResults,
            reportStyle = AiReportStyle.CONCISE,
            modelIdentifier = "gemma4.litertlm:1000"
        )
        assertNull(cache.get(keyDifferentExtFilter))

        // In-table column filter changed -> miss
        val keyDifferentTableFilter = AiReportCache.buildKey(
            query = "إبراهيم",
            searchFilter = baseFilter,
            tableFilterSignature = "sheet1[0:ASC]",
            results = sampleResults,
            reportStyle = AiReportStyle.CONCISE,
            modelIdentifier = "gemma4.litertlm:1000"
        )
        assertNull(cache.get(keyDifferentTableFilter))

        // Results fingerprint changed -> miss
        val modifiedResults = sampleResults.take(1)
        val keyDifferentResults = AiReportCache.buildKey(
            query = "إبراهيم",
            searchFilter = baseFilter,
            tableFilterSignature = "",
            results = modifiedResults,
            reportStyle = AiReportStyle.CONCISE,
            modelIdentifier = "gemma4.litertlm:1000"
        )
        assertNull(cache.get(keyDifferentResults))
        assertNotEquals(key1.resultsFingerprint, keyDifferentResults.resultsFingerprint)

        // Report style changed -> miss
        val keyDetailed = AiReportCache.buildKey(
            query = "إبراهيم",
            searchFilter = baseFilter,
            tableFilterSignature = "",
            results = sampleResults,
            reportStyle = AiReportStyle.DETAILED,
            modelIdentifier = "gemma4.litertlm:1000"
        )
        assertNull(cache.get(keyDetailed))
    }

    @Test
    fun testSilentCitationParserResolvesViaCitationMapAndIgnoresUnknownIds() {
        val preAnalysis = SearchResultsPreAnalyzer.analyze("إبراهيم", sampleResults)
        val citationMap = preAnalysis.llmPayload.citationMap

        val aiOutput = """
            ## الصورة الكاملة والمعلومات الجوهرية
            الراتب المسجل للموظف هو 7500 [#1]، كما ورد تقييم الأداء في السجل الثاني [#٢].
            ويوجد تطابق إضافي بين السجلين [#1, #2]، مع مرجع وهمي [#99].
        """.trimIndent()

        val segments = AiSourceCitationParser.parseSegments(aiOutput, sampleResults, citationMap)
        val chips = segments.filterIsInstance<AiTextSegment.CitationChip>()
        assertEquals(5, chips.size)

        // 1. [#1] resolves via citationMap to row 12 of رواتب_2026.xlsx
        val chip1 = chips[0]
        assertEquals(1, chip1.citationId)
        assertNotNull(chip1.target)
        assertEquals("content://docs/salaries.xlsx", chip1.target?.fileUri)
        assertEquals("الرواتب", chip1.target?.sheetName)
        assertEquals(12, chip1.target?.rowNumber)
        assertEquals(101L, chip1.target?.resultId)

        // 2. [#٢] (Arabic-Indic digit) resolves via citationMap to التقرير السنوي.pdf row 4
        val chip2 = chips[1]
        assertEquals(2, chip2.citationId)
        assertNotNull(chip2.target)
        assertEquals("content://docs/report.pdf", chip2.target?.fileUri)
        assertEquals(4, chip2.target?.rowNumber)
        assertEquals(102L, chip2.target?.resultId)

        // 3. Multi-ID bracket [#1, #2] expands to both chips
        assertEquals(1, chips[2].citationId)
        assertEquals(2, chips[3].citationId)

        // 4. Hallucinated silent ID [#99] must NOT resolve
        val hallucinatedChip = chips[4]
        assertEquals(99, hallucinatedChip.citationId)
        assertNull(hallucinatedChip.target)

        // Deduplicated verified citations should only contain the 2 real targets
        val verified = AiSourceCitationParser.extractVerifiedCitations(aiOutput, citationMap)
        assertEquals(2, verified.size)
        assertEquals(101L, AiSourceCitationParser.resolveSilentCitation(1, citationMap)?.resultId)
        assertNull(AiSourceCitationParser.resolveSilentCitation(99, citationMap))
    }

    @Test
    fun testSourceCitationParserResolvesLegacyCitationsAndIgnoresHallucinations() {
        val aiOutput = """
            ## ملخص سريع
            الراتب المسجل هو 7500 [رواتب_2026.xlsx • صف 12]، وذكر في التقرير [التقرير السنوي.pdf • صف ٤].
            كما ورد مرجع وهمي [ملف_غير_موجود.xlsx • صف 99].
        """.trimIndent()

        val segments = AiSourceCitationParser.parseSegments(aiOutput, sampleResults)
        val chips = segments.filterIsInstance<AiTextSegment.CitationChip>()
        assertEquals(3, chips.size)

        // 1. Exact Excel citation
        val chip1 = chips[0]
        assertNotNull(chip1.target)
        assertEquals("content://docs/salaries.xlsx", chip1.target?.fileUri)
        assertEquals("الرواتب", chip1.target?.sheetName)
        assertEquals(12, chip1.target?.rowNumber)
        assertEquals(101L, chip1.target?.resultId)
        assertTrue(chip1.target?.exactRowMatch == true)

        // 2. Arabic-Indic digits PDF citation
        val chip2 = chips[1]
        assertNotNull(chip2.target)
        assertEquals("content://docs/report.pdf", chip2.target?.fileUri)
        assertEquals(4, chip2.target?.rowNumber)
        assertEquals(102L, chip2.target?.resultId)
        assertTrue(chip2.target?.exactRowMatch == true)

        // 3. Hallucinated filename must NOT resolve to any record
        val chip3 = chips[2]
        assertNull(chip3.target)

        // Deduplicated verified list only returns the 2 real citations
        val verified = AiSourceCitationParser.extractVerifiedCitations(aiOutput, sampleResults)
        assertEquals(2, verified.size)
    }

    @Test
    fun testSourceCitationParserMatchesWithoutExtension() {
        val text = "التفاصيل في [رواتب_2026 • صف 12]"
        val verified = AiSourceCitationParser.extractVerifiedCitations(text, sampleResults)
        assertEquals(1, verified.size)
        assertEquals("content://docs/salaries.xlsx", verified.first().fileUri)
        assertEquals(12, verified.first().rowNumber)
    }
}
