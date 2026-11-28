package com.example.fastfilesearch

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.fastfilesearch.model.FileSegment
import com.example.fastfilesearch.model.IndexedFileRecord
import com.example.fastfilesearch.parser.DocxParser
import com.example.fastfilesearch.parser.FileParserDispatcher
import com.example.fastfilesearch.parser.TextFileParser
import com.example.fastfilesearch.ui.ColumnSortOrder
import com.example.fastfilesearch.ui.ColumnTextFilter
import com.example.fastfilesearch.ui.FileTypeHelper
import com.example.fastfilesearch.ui.TableCellHelper
import com.example.fastfilesearch.ui.TableDimensions
import com.example.fastfilesearch.ui.TableLayoutCalculator
import com.example.fastfilesearch.ui.TableSortFilterHelper
import com.example.fastfilesearch.ui.TableSortFilterState
import com.example.fastfilesearch.ui.TextFilterOperator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

class MobileTableAndParserParityTest {

    @Test
    fun testDocSupportInDispatcherAndHelpers() {
        assertTrue(FileParserDispatcher.isSupportedFile("contract_2003.doc"))
        assertTrue(FileParserDispatcher.isSupportedFile("contract_2024.docx"))
        assertTrue(TableCellHelper.isDocumentType("contract_2003.doc"))
        assertTrue(TableCellHelper.isDocumentType("contract_2024.docx"))
        assertTrue(TableCellHelper.isDocumentType("manual.pdf"))
        assertFalse(TableCellHelper.isDocumentType("data.csv"))
        assertEquals("Word (DOC)", FileTypeHelper.getVisual("report.doc").typeName)

        // Corrupt/non-OLE .doc stream must fail safely without throwing
        val collected = mutableListOf<FileSegment>()
        DocxParser.parseLegacyDoc(
            inputStream = ByteArrayInputStream("not a valid ole doc".toByteArray()),
            fileUri = "content://doc/1",
            fileName = "broken.doc"
        ) { collected.add(it) }
        assertTrue(collected.isEmpty())
    }

    @Test
    fun testWindows1256AndUtf16TextParsing() {
        val arabicLine1 = "تقرير المبيعات السنوي"
        val arabicLine2 = "شركة النور للتجارة"
        val win1256 = Charset.forName("windows-1256")
        val rawWinBytes = "$arabicLine1\r\n$arabicLine2\r\n".toByteArray(win1256)

        assertEquals(win1256, TextFileParser.detectCharsetFromBytes(rawWinBytes, rawWinBytes.size))

        val winSegments = mutableListOf<FileSegment>()
        TextFileParser.parse(
            inputStream = ByteArrayInputStream(rawWinBytes),
            fileUri = "content://txt/win1256",
            fileName = "arabic_ansi.txt"
        ) { winSegments.add(it) }

        assertEquals(2, winSegments.size)
        assertEquals(arabicLine1, winSegments[0].content)
        assertEquals("سطر 1", winSegments[0].location)
        assertEquals(arabicLine2, winSegments[1].content)

        // UTF-16LE with BOM
        val utf16Text = "بيانات محفظة\nالفرع الرئيسي"
        val bom = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
        val utf16Bytes = bom + utf16Text.toByteArray(StandardCharsets.UTF_16LE)
        val utf16Segments = mutableListOf<FileSegment>()
        TextFileParser.parse(
            inputStream = ByteArrayInputStream(utf16Bytes),
            fileUri = "content://txt/utf16",
            fileName = "unicode.log"
        ) { utf16Segments.add(it) }
        assertEquals(2, utf16Segments.size)
        assertEquals("بيانات محفظة", utf16Segments[0].content)
    }

    @Test
    fun testTabularCsvParsingWithWindows1256AndHeaders() {
        val csvContent = "\uFEFFالاسم;\"المبلغ, بالريال\";الملاحظات\nأحمد علي;1500;دفعة أولى\nسارة خالد;2500;مكتمل"
        val bytes = csvContent.toByteArray(StandardCharsets.UTF_8)

        var capturedSheet = ""
        var capturedHeaders = emptyList<String>()
        val segments = mutableListOf<FileSegment>()

        TextFileParser.parse(
            inputStream = ByteArrayInputStream(bytes),
            fileUri = "content://csv/1",
            fileName = "sales.csv",
            onHeaderFound = { sheet, headers ->
                capturedSheet = sheet
                capturedHeaders = headers
            }
        ) { segments.add(it) }

        assertEquals("ورقة 1", capturedSheet)
        assertEquals(listOf("الاسم", "المبلغ, بالريال", "الملاحظات"), capturedHeaders)
        assertEquals(3, segments.size)
        assertEquals("ورقة: ورقة 1، صف: 2", segments[1].location)
        assertEquals("أحمد علي\t1500\tدفعة أولى", segments[1].content)
        assertTrue(TableCellHelper.isTabular("sales.csv", segments[1].content))
        assertEquals(listOf("أحمد علي", "1500", "دفعة أولى"), TableCellHelper.splitIntoCells(segments[1].content))

        // Windows-1256 CSV also supported
        val win1256 = Charset.forName("windows-1256")
        val winCsv = "العميل,الرصيد\nخالد,300".toByteArray(win1256)
        var winHeaders = emptyList<String>()
        val winSegs = mutableListOf<FileSegment>()
        TextFileParser.parse(
            inputStream = ByteArrayInputStream(winCsv),
            fileUri = "content://csv/2",
            fileName = "ansi.csv",
            onHeaderFound = { _, h -> winHeaders = h }
        ) { winSegs.add(it) }
        assertEquals(listOf("العميل", "الرصيد"), winHeaders)
        assertEquals("خالد\t300", winSegs[1].content)
    }

    @Test
    fun testColumnSortNumericArabicAndValueFiltering() {
        val rows = listOf(
            listOf("باسم", "100", "الرياض"),
            listOf("أحمد", "20", "جدة"),
            listOf("ياسر", "", "الرياض"),
            listOf("سالم", "٥", "الدمام")
        )

        // Ascending numeric sort on col 1: Arabic-Indic 5 < 20 < 100, blanks ALWAYS last
        val ascState = TableSortFilterState().withSort(1, ColumnSortOrder.ASCENDING)
        val ascSorted = TableSortFilterHelper.applyFilterAndSortRows(rows, ascState)
        assertEquals(listOf("٥", "20", "100", ""), ascSorted.map { it[1] })

        // Descending numeric sort on col 1: 100 > 20 > 5, blanks STILL last
        val descState = TableSortFilterState().withSort(1, ColumnSortOrder.DESCENDING)
        val descSorted = TableSortFilterHelper.applyFilterAndSortRows(rows, descState)
        assertEquals(listOf("100", "20", "٥", ""), descSorted.map { it[1] })

        // Unique values extraction & checkbox filtering
        val uniqueCities = TableSortFilterHelper.extractUniqueColumnValues(rows, 2)
        assertEquals(listOf("الدمام", "الرياض", "جدة"), uniqueCities)

        val filteredByCity = TableSortFilterState()
            .withColumnFilter(2, setOf("الرياض"), uniqueCities.toSet())
            .withTextFilter(0, ColumnTextFilter(TextFilterOperator.STARTS_WITH, "ي"))
        val finalRows = TableSortFilterHelper.applyFilterAndSortRows(rows, filteredByCity)
        assertEquals(1, finalRows.size)
        assertEquals("ياسر", finalRows[0][0])
    }

    @Test
    fun testColumnResizeRtlAndCustomWidthMerge() {
        // RTL: dragging left (-50.dp) widens the column; dragging right (+30.dp) narrows it
        val widenedRtl = TableLayoutCalculator.applyColumnResizeDelta(
            currentWidth = 120.dp,
            dragDeltaDp = (-50).dp,
            isRtl = true
        )
        assertEquals(170.dp, widenedRtl)

        val narrowedRtl = TableLayoutCalculator.applyColumnResizeDelta(
            currentWidth = 120.dp,
            dragDeltaDp = 30.dp,
            isRtl = true
        )
        assertEquals(90.dp, narrowedRtl)

        // LTR: dragging right (+40.dp) widens
        val widenedLtr = TableLayoutCalculator.applyColumnResizeDelta(
            currentWidth = 120.dp,
            dragDeltaDp = 40.dp,
            isRtl = false
        )
        assertEquals(160.dp, widenedLtr)

        // Clamping min/max
        assertEquals(
            TableLayoutCalculator.MIN_RESIZE_COL_WIDTH,
            TableLayoutCalculator.applyColumnResizeDelta(60.dp, 200.dp, isRtl = true)
        )
        assertEquals(
            TableLayoutCalculator.MAX_RESIZE_COL_WIDTH,
            TableLayoutCalculator.applyColumnResizeDelta(850.dp, (-200).dp, isRtl = true)
        )

        val base = TableDimensions(
            rowNumWidth = 40.dp,
            columnWidths = listOf(100.dp, 120.dp),
            totalTableWidth = 260.dp
        )
        val merged = TableLayoutCalculator.applyCustomColumnWidths(base, mapOf(1 to 210.dp))
        assertEquals(listOf(100.dp, 210.dp), merged.columnWidths)
        assertEquals(350.dp, merged.totalTableWidth)
    }

    @Test
    fun testComputeAvailableFileTypeGroupsShowsOnlyExistingTypes() {
        val files = listOf(
            IndexedFileRecord(uri = "u1", workspaceId = "ws1", fileName = "a.xlsx", mimeType = null, size = 10, lastModified = 1, indexedAt = 1),
            IndexedFileRecord(uri = "u2", workspaceId = "ws1", fileName = "b.csv", mimeType = null, size = 10, lastModified = 1, indexedAt = 1),
            IndexedFileRecord(uri = "u3", workspaceId = "ws2", fileName = "c.doc", mimeType = null, size = 10, lastModified = 1, indexedAt = 1)
        )

        val allGroups = FileTypeHelper.computeAvailableFileTypeGroups(
            indexedFiles = files,
            activeWorkspaceId = null,
            selectedWorkspaceIds = emptySet()
        )
        assertEquals(listOf("excel", "word", "csv"), allGroups.map { it.group.id })
        assertEquals(listOf(1, 1, 1), allGroups.map { it.count })

        // Scoped to ws1: only excel and csv exist (word excluded!)
        val ws1Groups = FileTypeHelper.computeAvailableFileTypeGroups(
            indexedFiles = files,
            activeWorkspaceId = "ws1",
            selectedWorkspaceIds = emptySet()
        )
        assertEquals(listOf("excel", "csv"), ws1Groups.map { it.group.id })

        // Keep selected filter visible even if count in scoped workspace is 0
        val ws1WithActivePdfFilter = FileTypeHelper.computeAvailableFileTypeGroups(
            indexedFiles = files,
            activeWorkspaceId = "ws1",
            selectedWorkspaceIds = emptySet(),
            selectedExtensions = setOf("pdf")
        )
        assertEquals(listOf("excel", "pdf", "csv"), ws1WithActivePdfFilter.map { it.group.id })
        assertEquals(0, ws1WithActivePdfFilter.first { it.group.id == "pdf" }.count)
    }
}
