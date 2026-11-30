package com.example.fastfilesearch.ai

import com.example.fastfilesearch.model.SearchResult
import com.example.fastfilesearch.ui.components.AiMarkdownParser
import com.example.fastfilesearch.ui.components.AiMarkdownSanitizer
import com.example.fastfilesearch.ui.components.MarkdownBlock
import com.example.fastfilesearch.ui.components.MarkdownInline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiMarkdownRendererTest {

    private val sampleResults = listOf(
        SearchResult(
            id = 101L,
            fileUri = "content://docs/salaries.xlsx",
            fileName = "رواتب_2026.xlsx",
            location = "ورقة: الرواتب، صف: 12",
            snippet = "أحمد علي\t7500",
            query = "أحمد",
            sheetName = "الرواتب",
            rowNumber = 12,
            columnHeaders = listOf("الاسم", "الراتب")
        ),
        SearchResult(
            id = 102L,
            fileUri = "content://docs/report.pdf",
            fileName = "التقرير السنوي.pdf",
            location = "صفحة 4",
            snippet = "ملخص تقييم أحمد علي",
            query = "أحمد",
            rowNumber = 4
        )
    )

    @Test
    fun testSanitizerStripsClosedAndOpenStreamingThoughtAndThinkTags() {
        val closedThought = """
            <thought>
            خطوة داخلية: يجب التحقق من البيانات أولاً.
            </thought>
            ## تعريف الموضوع وطبيعة البيانات
            البيانات تتعلق بسجلات الموظفين.
        """.trimIndent()
        val sanitizedClosed = AiMarkdownSanitizer.sanitizeForDisplay(closedThought)
        assertTrue(!sanitizedClosed.contains("خطوة داخلية"))
        assertTrue(!sanitizedClosed.contains("<thought>"))
        assertTrue(sanitizedClosed.startsWith("## تعريف الموضوع وطبيعة البيانات"))

        val closedThink = "<think>internal chain of thought</think>\n\n**النتيجة** جاهزة."
        assertEquals("**النتيجة** جاهزة.", AiMarkdownSanitizer.sanitizeForDisplay(closedThink))

        // Unclosed <thought> still streaming mid-generation
        val openStreamingThought = "<thought>جاري التفكير الآن ولم يُغلق الوسم بعد..."
        assertEquals("", AiMarkdownSanitizer.sanitizeForDisplay(openStreamingThought))

        // Mixed valid output followed by unclosed <think> mid-stream
        val partialWithOpenThink = "## الملخص\nبيانات صحيحة [#1]\n<think>تفكير داخلي مستمر..."
        assertEquals(
            "## الملخص\nبيانات صحيحة",
            AiMarkdownSanitizer.sanitizeForDisplay(partialWithOpenThink)
        )

        // Partial opening tag prefix at end of stream
        assertEquals("نص عادي", AiMarkdownSanitizer.sanitizeForDisplay("نص عادي<tho"))
        // Legitimate comparison operator should remain untouched
        assertEquals("5 < 10", AiMarkdownSanitizer.sanitizeForDisplay("5 < 10"))

        // Stray citation patterns and legacy tags are cleanly stripped from streaming/completed text
        val textWithCitations = "تم اعتماد الترقية [#1] والمكافأة [#1، #2، #4] وملف قديم [رواتب.xlsx • صف 12]."
        val cleanedCitations = AiMarkdownSanitizer.sanitizeForDisplay(textWithCitations)
        assertFalse(cleanedCitations.contains("[#1]"))
        assertFalse(cleanedCitations.contains("#2"))
        assertFalse(cleanedCitations.contains("رواتب.xlsx"))
        assertEquals("تم اعتماد الترقية والمكافأة وملف قديم.", cleanedCitations.replace("  ", " "))

        // Streaming partial citation bracket at end of stream is cleaned
        assertEquals("جارٍ التوليد", AiMarkdownSanitizer.sanitizeForDisplay("جارٍ التوليد [#"))
        assertEquals("جارٍ التوليد", AiMarkdownSanitizer.sanitizeForDisplay("جارٍ التوليد [#3"))
    }

    @Test
    fun testParserHandlesHeadingsInlineFormattingListsTablesBlockquotesAndRules() {
        val markdown = """
            # عنوان رئيسي
            ## تعريف الموضوع وطبيعة البيانات
            ### تفاصيل فرعية

            نص يحتوي على **خط عريض** و *خط مائل* ورقم `7500` ومعادلة 5 * 3 = 15.

            - البند الأول
              * بند متداخل
            • البند الثالث

            1. الخطوة الأولى
            2. الخطوة الثانية

            > ملاحظة مهمة حول البيانات

            ---

            | الاسم | الراتب | المرجع |
            | --- | --- | --- |
            | أحمد | `7500` | [#1] |
            | خالد | **8200** | [#2] |
        """.trimIndent()

        val blocks = AiMarkdownParser.parse(markdown)

        val headings = blocks.filterIsInstance<MarkdownBlock.Heading>()
        assertEquals(3, headings.size)
        assertEquals(1, headings[0].level)
        assertEquals(2, headings[1].level)
        assertEquals(3, headings[2].level)
        assertEquals("تعريف الموضوع وطبيعة البيانات", headings[1].rawText)

        val paragraph = blocks.filterIsInstance<MarkdownBlock.Paragraph>().first()
        assertTrue(paragraph.inlines.any { it is MarkdownInline.Bold })
        assertTrue(paragraph.inlines.any { it is MarkdownInline.Italic })
        assertTrue(paragraph.inlines.any { it is MarkdownInline.Code && it.code == "7500" })
        // Ensure `5 * 3 = 15` stayed plain text rather than italic
        assertTrue(
            paragraph.inlines.filterIsInstance<MarkdownInline.Text>()
                .any { it.text.contains("5 * 3 = 15") }
        )

        val bulletList = blocks.filterIsInstance<MarkdownBlock.BulletList>().first()
        assertEquals(3, bulletList.items.size)
        assertEquals(0, bulletList.items[0].indentLevel)
        assertEquals(1, bulletList.items[1].indentLevel)
        assertEquals(0, bulletList.items[2].indentLevel)

        val orderedList = blocks.filterIsInstance<MarkdownBlock.OrderedList>().first()
        assertEquals(2, orderedList.items.size)
        assertEquals(1, orderedList.items[0].number)
        assertEquals(2, orderedList.items[1].number)

        val quote = blocks.filterIsInstance<MarkdownBlock.Blockquote>().first()
        assertEquals("ملاحظة مهمة حول البيانات", quote.rawText)

        assertTrue(blocks.any { it is MarkdownBlock.HorizontalRule })

        val table = blocks.filterIsInstance<MarkdownBlock.Table>().first()
        assertEquals(3, table.headers.size)
        assertEquals(2, table.rows.size)
        assertTrue(table.rows[0][1].any { it is MarkdownInline.Code && it.code == "7500" })
        assertTrue(table.rows[1][1].any { it is MarkdownInline.Bold })
    }

    @Test
    fun testParserHandlesPartialAndUnclosedStreamingMarkdownSafely() {
        val streamingMarkdown = """
            ## الصورة الكاملة
            تم رصد **قيمة غير مكتملة
            و رقم `450
            و *تأكيد مائل
            - 
            1. 
            | العمود الأول | العمود الثاني |
            | --- | --- |
            | قيمة أولى | 123
        """.trimIndent()

        val blocks = AiMarkdownParser.parse(streamingMarkdown)
        assertTrue(blocks.isNotEmpty())

        val paragraph = blocks.filterIsInstance<MarkdownBlock.Paragraph>().first()
        assertTrue(paragraph.inlines.any { it is MarkdownInline.Bold })
        assertTrue(paragraph.inlines.any { it is MarkdownInline.Code })
        assertTrue(paragraph.inlines.any { it is MarkdownInline.Italic })

        // Empty streaming bullet/ordered markers must not emit empty items
        assertTrue(blocks.filterIsInstance<MarkdownBlock.BulletList>().isEmpty())
        assertTrue(blocks.filterIsInstance<MarkdownBlock.OrderedList>().isEmpty())

        // Partial streaming table row without trailing '|' still parses safely with equal column count
        val table = blocks.filterIsInstance<MarkdownBlock.Table>().first()
        assertEquals(2, table.headers.size)
        assertEquals(1, table.rows.size)
        assertEquals(2, table.rows[0].size)

        // Single streaming table header line before separator arrives
        val singleHeaderTable = AiMarkdownParser.parse("| الاسم | الحالة |")
        assertEquals(1, singleHeaderTable.size)
        assertTrue(singleHeaderTable[0] is MarkdownBlock.Table)
    }

    @Test
    fun testCitationResolverHandlesSilentIdsAndLegacyCitations() {
        val citationMap = mapOf(
            1 to CitationTarget(
                fileUri = "content://docs/salaries.xlsx",
                fileName = "رواتب_2026.xlsx",
                sheetName = "الرواتب",
                rowNumber = 12,
                resultId = 101L,
                exactRowMatch = true
            ),
            2 to CitationTarget(
                fileUri = "content://docs/report.pdf",
                fileName = "التقرير السنوي.pdf",
                sheetName = null,
                rowNumber = 4,
                resultId = 102L,
                exactRowMatch = true
            )
        )

        val text = "الراتب 7500 [#1] وذكر أيضاً في [#٢]، ومرجع غير موجود [#99]، ومجمع [#1, #2]، وقديم [رواتب_2026.xlsx • صف 12]."
        val segments = AiSourceCitationParser.parseSegments(
            text = text,
            results = sampleResults,
            citationMap = citationMap
        )
        val chips = segments.filterIsInstance<AiTextSegment.CitationChip>()
        assertEquals(6, chips.size)

        assertNotNull(chips[0].target)
        assertEquals(1, chips[0].citationId)
        assertEquals("content://docs/salaries.xlsx", chips[0].target?.fileUri)
        assertEquals(12, chips[0].target?.rowNumber)

        assertNotNull(chips[1].target)
        assertEquals(2, chips[1].citationId)
        assertEquals("content://docs/report.pdf", chips[1].target?.fileUri)
        assertEquals(4, chips[1].target?.rowNumber)

        // Hallucinated silent citation #99 must not resolve
        assertNull(chips[2].target)

        // Combined [#1, #2] splits into two valid chips
        assertEquals(1, chips[3].citationId)
        assertNotNull(chips[3].target)
        assertEquals(2, chips[4].citationId)
        assertNotNull(chips[4].target)

        // Legacy citation continues to resolve
        assertNotNull(chips[5].target)
        assertEquals(101L, chips[5].target?.resultId)

        // Deduplicated list contains the 2 unique citations
        val verified = AiSourceCitationParser.extractVerifiedCitations(
            text = text,
            results = sampleResults,
            citationMap = citationMap
        )
        assertEquals(2, verified.size)
    }
}
