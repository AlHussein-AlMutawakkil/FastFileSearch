package com.example.fastfilesearch.ai

import com.example.fastfilesearch.model.SearchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchResultsPreAnalyzerTest {

    @Test
    fun testExactStatsAndFileTypeDistributionAcrossFormats() {
        val results = listOf(
            SearchResult(
                id = 1,
                fileUri = "uri://excel1",
                fileName = "رواتب.xlsx",
                location = "ورقة: بيانات، صف: 2",
                snippet = "أحمد\t5000\tالمالية",
                query = "أحمد",
                sheetName = "بيانات",
                rowNumber = 2,
                columnHeaders = listOf("الاسم", "الراتب", "القسم")
            ),
            SearchResult(
                id = 2,
                fileUri = "uri://excel1",
                fileName = "رواتب.xlsx",
                location = "ورقة: بيانات، صف: 5",
                snippet = "أحمد علي\t6200\tالمالية",
                query = "أحمد",
                sheetName = "بيانات",
                rowNumber = 5,
                columnHeaders = listOf("الاسم", "الراتب", "القسم")
            ),
            SearchResult(
                id = 3,
                fileUri = "uri://access1",
                fileName = "الموظفين.accdb",
                location = "جدول: Staff، صف: 10",
                snippet = "أحمد\t5000\tالرياض",
                query = "أحمد",
                sheetName = "Staff",
                rowNumber = 10,
                columnHeaders = listOf("الاسم", "الراتب", "المدينة")
            ),
            SearchResult(
                id = 4,
                fileUri = "uri://word1",
                fileName = "محضر.docx",
                location = "فقرة 7",
                snippet = "تمت الموافقة على صرف مكافأة للموظف أحمد.",
                query = "أحمد",
                rowNumber = 7
            ),
            SearchResult(
                id = 5,
                fileUri = "uri://pdf1",
                fileName = "تقرير.pdf",
                location = "صفحة 3",
                snippet = "ورد اسم أحمد في صفحة الاعتماد النهائي.",
                query = "أحمد",
                rowNumber = 3
            ),
            SearchResult(
                id = 6,
                fileUri = "uri://txt1",
                fileName = "ملاحظات.txt",
                location = "سطر: 14",
                snippet = "ملاحظة: متابعة ملف أحمد لاحقاً",
                query = "أحمد",
                rowNumber = 14
            )
        )

        val report = SearchResultsPreAnalyzer.analyze("أحمد", results)
        val stats = report.uiStats

        assertEquals(6, stats.totalRecords)
        assertEquals(5, stats.totalFiles)
        assertEquals(2, stats.totalSheetsOrTables) // "بيانات" and "Staff"
        assertEquals(6, stats.analyzedRecordsCount)
        assertTrue(stats.analysisScopeSummary.contains("6"))

        val byCategory = stats.fileTypeStats.associateBy { it.categoryLabel }
        assertEquals(1, byCategory["Excel"]?.fileCount)
        assertEquals(2, byCategory["Excel"]?.recordCount)
        assertEquals(1, byCategory["Access"]?.fileCount)
        assertEquals(1, byCategory["Word"]?.fileCount)
        assertEquals(1, byCategory["PDF"]?.fileCount)
        assertEquals(1, byCategory["TXT"]?.fileCount)

        // Top recurring entities/values across all results
        assertTrue(stats.topRecurringEntities.any { it.entityDisplay == "أحمد" && it.count == 2 })
        assertTrue(stats.topRecurringEntities.any { it.entityDisplay == "المالية" && it.count == 2 })
    }

    @Test
    fun testEmptyAndDuplicateColumnsAreRemoved() {
        val headers = listOf("الاسم", "ملاحظات فارغة", "الراتب", "الراتب", "عمود إضافي فارغ")
        val results = listOf(
            SearchResult(
                id = 1,
                fileUri = "uri://sheet1",
                fileName = "جدول.xlsx",
                location = "ورقة: 1، صف: 2",
                snippet = "خالد\t\t4500\t4500\t",
                query = "خالد",
                sheetName = "ورقة 1",
                rowNumber = 2,
                columnHeaders = headers
            ),
            SearchResult(
                id = 2,
                fileUri = "uri://sheet1",
                fileName = "جدول.xlsx",
                location = "ورقة: 1، صف: 3",
                snippet = "خالد سعيد\t\t4800\t4800\t",
                query = "خالد",
                sheetName = "ورقة 1",
                rowNumber = 3,
                columnHeaders = headers
            )
        )

        val report = SearchResultsPreAnalyzer.analyze("خالد", results)
        val payload = report.llmPayload

        // 2 completely empty columns + 1 duplicate "الراتب" column = 3 dropped columns
        assertEquals(3, payload.totalCleanedColumnsDropped)
        assertEquals(2, payload.selectedRecords.size)
        val firstFields = payload.selectedRecords.first().fields
        assertEquals(listOf("الاسم" to "خالد", "الراتب" to "4500"), firstFields)
        assertFalse(payload.contextText.contains("ملاحظات فارغة"))
        assertFalse(payload.contextText.contains("عمود إضافي فارغ"))
    }

    @Test
    fun testDetectsCrossFileDuplicatesAndLiteralDiscrepancies() {
        val results = listOf(
            // File A: "أحمد محمد" has salary 5000 and exact duplicate row in File C
            SearchResult(
                id = 1,
                fileUri = "uri://jan",
                fileName = "رواتب_يناير.xlsx",
                location = "ورقة: الرواتب، صف: 4",
                snippet = "أحمد محمد\t5000\tالمالية",
                query = "أحمد",
                sheetName = "الرواتب",
                rowNumber = 4,
                columnHeaders = listOf("الاسم", "الراتب", "القسم")
            ),
            // File B: normalized same entity ("احمد محمد" without hamza) with different literal salary 5500 & different spelling
            SearchResult(
                id = 2,
                fileUri = "uri://feb",
                fileName = "رواتب_فبراير.xlsx",
                location = "ورقة: الرواتب، صف: 6",
                snippet = "احمد محمد\t5500\tالمالية",
                query = "أحمد",
                sheetName = "الرواتب",
                rowNumber = 6,
                columnHeaders = listOf("الاسم", "الراتب", "القسم")
            ),
            // File C: exact duplicate of File A row
            SearchResult(
                id = 3,
                fileUri = "uri://backup",
                fileName = "نسخة_احتياطية.xlsx",
                location = "ورقة: الرواتب، صف: 9",
                snippet = "أحمد محمد\t5000\tالمالية",
                query = "أحمد",
                sheetName = "الرواتب",
                rowNumber = 9,
                columnHeaders = listOf("الاسم", "الراتب", "القسم")
            )
        )

        val report = SearchResultsPreAnalyzer.analyze("أحمد", results)
        val stats = report.uiStats

        assertEquals(1, stats.duplicateRecordsCount)
        assertTrue("Expected cross-file duplicate detection", stats.crossFileDuplicates.isNotEmpty())
        assertTrue(stats.crossFileDuplicates.any { it.distinctFileCount >= 2 })

        // Should detect literal spelling difference ("أحمد محمد" vs "احمد محمد") AND salary difference ("5000" vs "5500")
        assertTrue(stats.discrepanciesCount >= 2)
        assertTrue(
            "Expected salary discrepancy between 5000 and 5500",
            stats.entityDiscrepancies.any {
                it.fieldLabel == "الراتب" &&
                    it.distinctValues.containsAll(listOf("5000", "5500"))
            }
        )
        assertTrue(
            "Expected literal name spelling discrepancy",
            stats.entityDiscrepancies.any {
                it.fieldLabel == "الاسم / الكيان" &&
                    it.distinctValues.containsAll(listOf("أحمد محمد", "احمد محمد"))
            }
        )
    }

    @Test
    fun testLlmPayloadIsolatesStatsPathsExtensionsAndBuildsSilentCitationMap() {
        val results = listOf(
            SearchResult(
                id = 11L,
                fileUri = "content://com.android.externalstorage/docs/2025/late.xlsx",
                fileName = "folder/sub/كشف المتأخرين.xlsx",
                location = "ورقة: 2025، صف: 8",
                snippet = "سالم الحربي\t4500\tمتأخر",
                query = "سالم",
                sheetName = "2025",
                rowNumber = 8,
                columnHeaders = listOf("الاسم", "المبلغ", "الحالة")
            ),
            SearchResult(
                id = 12L,
                fileUri = "content://com.android.externalstorage/docs/contracts.accdb",
                fileName = "C:\\data\\عقود_الموردين.accdb",
                location = "جدول: الموردون، صف: 3",
                snippet = "سالم الحربي\tمكتمل",
                query = "سالم",
                sheetName = "الموردون",
                rowNumber = 3,
                columnHeaders = listOf("الاسم", "الحالة")
            ),
            SearchResult(
                id = 13L,
                fileUri = "content://docs/regions.csv",
                fileName = "بيانات_المناطق.csv",
                location = "سطر: 2",
                snippet = "سالم الحربي,جدة,معتمد",
                query = "سالم",
                rowNumber = 2,
                columnHeaders = listOf("الاسم", "المدينة", "الاعتماد")
            ),
            SearchResult(
                id = 14L,
                fileUri = "content://docs/notes.txt",
                fileName = "ملاحظات_المراجعة.txt",
                location = "سطر: 5",
                snippet = "مراجعة حساب سالم الحربي في جدة.",
                query = "سالم",
                rowNumber = 5
            )
        )

        val report = SearchResultsPreAnalyzer.analyze("سالم", results)
        val payload = report.llmPayload
        val text = payload.contextText

        // Must format each row with سياق البيانات: <clean title> | ... WITHOUT [#N]
        assertTrue(text.contains("سياق البيانات: كشف المتأخرين — ورقة 2025 | الاسم: سالم الحربي | المبلغ: 4500 | الحالة: متأخر"))
        assertTrue(text.contains("سياق البيانات: عقود_الموردين — جدول الموردون | الاسم: سالم الحربي | الحالة: مكتمل"))
        assertTrue(text.contains("سياق البيانات: بيانات_المناطق | الاسم: سالم الحربي | المدينة: جدة | الاعتماد: معتمد"))
        assertTrue(text.contains("سياق البيانات: ملاحظات_المراجعة | النص: مراجعة حساب سالم الحربي في جدة."))
        assertFalse(text.contains("[#1]"))
        assertFalse(text.contains("[#2]"))
        assertFalse(text.contains("[#3]"))
        assertFalse(text.contains("[#4]"))

        // Zero stats, counts, folder slashes, or file extensions allowed in llmPayload.contextText
        val forbiddenTokens = listOf(
            "إحصاءات", "إجمالي السجلات", "إجمالي الملفات", "التوزيع حسب", "فروقات حرفية",
            ".xlsx", ".accdb", ".docx", ".pdf", ".txt", ".csv",
            "folder/sub", "C:\\data", "content://", "/"
        )
        for (forbidden in forbiddenTokens) {
            assertFalse("llmPayload.contextText must not contain '$forbidden'", text.contains(forbidden))
        }

        // Citation map maps 1-based silent IDs directly to original records
        assertEquals(4, payload.citationMap.size)
        val target1 = payload.citationMap[1]
        assertNotNull(target1)
        assertEquals(11L, target1?.resultId)
        assertEquals("content://com.android.externalstorage/docs/2025/late.xlsx", target1?.fileUri)
        assertEquals("folder/sub/كشف المتأخرين.xlsx", target1?.fileName)
        assertEquals("2025", target1?.sheetName)
        assertEquals(8, target1?.rowNumber)

        val target2 = payload.citationMap[2]
        assertEquals(12L, target2?.resultId)
        assertEquals("الموردون", target2?.sheetName)
        assertEquals(3, target2?.rowNumber)
    }

    @Test
    fun testCompactContextRespectsRecordCapAndSafeTokenCeilingAndPromptContract() {
        val hugeSnippetText = "بيانات تفصيلية مطولة جداً تحتوي على كلمة البحث الرياض وتفاصيل مالية وإدارية متعددة ".repeat(8)
        val manyResults = (1..90).map { i ->
            SearchResult(
                id = i.toLong(),
                fileUri = "uri://file_${i % 6}",
                fileName = "ملف_${i % 6}.xlsx",
                location = "ورقة: البيانات، صف: $i",
                snippet = "سجل رقم $i\tالرياض\t$hugeSnippetText",
                query = "الرياض",
                sheetName = "البيانات",
                rowNumber = i,
                columnHeaders = listOf("الرقم", "المدينة", "التفاصيل")
            )
        }

        val report = SearchResultsPreAnalyzer.analyze("الرياض", manyResults)

        assertEquals(90, report.uiStats.totalRecords)
        assertEquals(6, report.uiStats.totalFiles)
        assertEquals(1, report.uiStats.totalSheetsOrTables)
        assertEquals(
            "إحصاء كامل لـ 90 سجلاً • تحليل سياقي لأهم ${report.uiStats.analyzedRecordsCount} سجلاً",
            report.uiStats.analysisScopeSummary
        )
        assertTrue(
            "Selected records (${report.llmPayload.selectedRecords.size}) must not exceed 20",
            report.llmPayload.selectedRecords.size <= 20
        )
        assertTrue(
            "Estimated tokens (${report.llmPayload.estimatedTokens}) must remain <= 3000",
            report.llmPayload.estimatedTokens <= 3000
        )
        assertTrue(report.llmPayload.selectedRecords.isNotEmpty())
        assertEquals(report.llmPayload.selectedRecords.size, report.llmPayload.citationMap.size)
        assertFalse(report.llmPayload.contextText.contains(".xlsx"))

        // Verify AiPromptBuilder forbids boilerplate headings and citations [#N]
        val systemPrompt = AiPromptBuilder.buildSystemPrompt(AiReportStyle.CONCISE)
        assertFalse(systemPrompt.contains("## تعريف الموضوع وطبيعة البيانات"))
        assertFalse(systemPrompt.contains("## الصورة الكاملة والمعلومات الجوهرية"))
        assertFalse(systemPrompt.contains("## الاستنباطات والأنماط الملحوظة"))
        assertTrue(systemPrompt.contains("منع التكرار منعاً باتاً"))
        assertTrue(systemPrompt.contains("حظر العناوين القالبية"))

        val userPrompt = AiPromptBuilder.buildUserPrompt(report.llmPayload, AiReportStyle.CONCISE)
        assertFalse(userPrompt.contains("[#1]"))
        assertFalse(userPrompt.contains("90 سجلاً"))
    }

    @Test
    fun testKotlinLevelDeduplicationSuppressesExactDuplicateRowsBeforeSendingToLlm() {
        val headers = listOf("الاسم", "الراتب", "القسم")
        val results = listOf(
            SearchResult(
                id = 1L,
                fileUri = "uri://file1",
                fileName = "رواتب_الفرع_الأول.xlsx",
                location = "ورقة: 1، صف: 2",
                snippet = "فيصل الغامدي\t8000\tالمبيعات",
                query = "فيصل",
                sheetName = "ورقة 1",
                rowNumber = 2,
                columnHeaders = headers
            ),
            // Exact same row copied in another file/backup
            SearchResult(
                id = 2L,
                fileUri = "uri://file2",
                fileName = "نسخة_احتياطية.xlsx",
                location = "ورقة: 1، صف: 5",
                snippet = "فيصل الغامدي\t8000\tالمبيعات",
                query = "فيصل",
                sheetName = "ورقة 1",
                rowNumber = 5,
                columnHeaders = headers
            ),
            // Distinct row
            SearchResult(
                id = 3L,
                fileUri = "uri://file3",
                fileName = "رواتب_الفرع_الثاني.xlsx",
                location = "ورقة: 1، صف: 9",
                snippet = "فيصل الغامدي\t9500\tالإدارة",
                query = "فيصل",
                sheetName = "ورقة 1",
                rowNumber = 9,
                columnHeaders = headers
            )
        )

        val report = SearchResultsPreAnalyzer.analyze("فيصل", results)
        // UiStats accurately counts all 3 results
        assertEquals(3, report.uiStats.totalRecords)
        assertEquals(1, report.uiStats.duplicateRecordsCount)

        // But LlmPayload must deduplicate exact row duplicate so LLM only receives the 2 unique rows!
        assertEquals(2, report.llmPayload.selectedRecords.size)
        val context = report.llmPayload.contextText
        assertEquals(1, "الراتب: 8000".toRegex().findAll(context).count())
        assertEquals(1, "الراتب: 9500".toRegex().findAll(context).count())
        assertFalse(context.contains("[#1]"))
    }
}
