package com.example.fastfilesearch.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fastfilesearch.ai.AiSourceCitationParser
import com.example.fastfilesearch.ai.AiTextSegment
import com.example.fastfilesearch.ai.CitationTarget
import com.example.fastfilesearch.model.SearchResult
import com.example.fastfilesearch.ui.designsystem.AppDesignTokens
import com.example.fastfilesearch.ui.designsystem.LocalAppColors

/**
 * Strips internal LLM reasoning tags (<thought>...</thought>, <think>...</think>)
 * both when closed and when still open/streaming mid-generation.
 */
object AiMarkdownSanitizer {

    private val CLOSED_THOUGHT_REGEX = Regex(
        """<thought(?:\s[^>]*)?>[\s\S]*?</thought\s*>""",
        RegexOption.IGNORE_CASE
    )
    private val CLOSED_THINK_REGEX = Regex(
        """<think(?:\s[^>]*)?>[\s\S]*?</think\s*>""",
        RegexOption.IGNORE_CASE
    )
    private val OPEN_THOUGHT_REGEX = Regex(
        """<thought(?:\s[^>]*)?>[\s\S]*$""",
        RegexOption.IGNORE_CASE
    )
    private val OPEN_THINK_REGEX = Regex(
        """<think(?:\s[^>]*)?>[\s\S]*$""",
        RegexOption.IGNORE_CASE
    )
    private val STRAY_CLOSING_TAG_REGEX = Regex(
        """</(?:thought|think)\s*>""",
        RegexOption.IGNORE_CASE
    )
    private val STRAY_CITATION_REGEX = Regex(
        """\[+[\s#]*\d+(?:[\s,،;]+#?\s*\d+)*\s*\]+"""
    )
    private val STRAY_FILE_ROW_TAG_REGEX = Regex(
        """\[[^\]\n]+•\s*صف\s*\d+\]"""
    )
    private val TRAILING_PARTIAL_CITATION_REGEX = Regex(
        """\[#\s*\d*$"""
    )
    private val EXCESS_NEWLINES_REGEX = Regex("""\n{3,}""")

    private val STREAMING_TAG_PREFIXES = listOf(
        "<thought",
        "<think",
        "</thought",
        "</think"
    )

    fun sanitizeForDisplay(rawText: String): String {
        if (rawText.isEmpty()) return ""

        var cleaned = rawText.replace("\r\n", "\n").replace('\r', '\n')
        cleaned = CLOSED_THOUGHT_REGEX.replace(cleaned, "")
        cleaned = CLOSED_THINK_REGEX.replace(cleaned, "")
        cleaned = OPEN_THOUGHT_REGEX.replace(cleaned, "")
        cleaned = OPEN_THINK_REGEX.replace(cleaned, "")
        cleaned = STRAY_CLOSING_TAG_REGEX.replace(cleaned, "")
        cleaned = stripTrailingPartialTagPrefix(cleaned)
        cleaned = STRAY_CITATION_REGEX.replace(cleaned, "")
        cleaned = STRAY_FILE_ROW_TAG_REGEX.replace(cleaned, "")
        cleaned = TRAILING_PARTIAL_CITATION_REGEX.replace(cleaned, "")
        cleaned = cleaned.replace(" .", ".").replace(" ،", "،").replace(" ,", ",")
        while (cleaned.contains("  ")) {
            cleaned = cleaned.replace("  ", " ")
        }
        cleaned = EXCESS_NEWLINES_REGEX.replace(cleaned, "\n\n")
        return cleaned.trim()
    }

    private fun stripTrailingPartialTagPrefix(text: String): String {
        val lastLt = text.lastIndexOf('<')
        if (lastLt < 0) return text
        val tail = text.substring(lastLt)
        if (tail.length < 2 || tail.contains('>') || tail.contains('\n')) return text
        val lowerTail = tail.lowercase()
        val isPartialTag = STREAMING_TAG_PREFIXES.any { prefix ->
            prefix.startsWith(lowerTail)
        }
        return if (isPartialTag) text.substring(0, lastLt) else text
    }
}

sealed interface MarkdownInline {
    data class Text(val text: String) : MarkdownInline
    data class Bold(val children: List<MarkdownInline>) : MarkdownInline
    data class Italic(val children: List<MarkdownInline>) : MarkdownInline
    data class Code(val code: String) : MarkdownInline
}

data class MarkdownListItem(
    val indentLevel: Int = 0,
    val inlines: List<MarkdownInline>,
    val rawText: String
)

data class MarkdownOrderedItem(
    val number: Int,
    val indentLevel: Int = 0,
    val inlines: List<MarkdownInline>,
    val rawText: String
)

sealed interface MarkdownBlock {
    val rawText: String

    data class Heading(
        val level: Int,
        val inlines: List<MarkdownInline>,
        override val rawText: String
    ) : MarkdownBlock

    data class Paragraph(
        val inlines: List<MarkdownInline>,
        override val rawText: String
    ) : MarkdownBlock

    data class BulletList(
        val items: List<MarkdownListItem>,
        override val rawText: String
    ) : MarkdownBlock

    data class OrderedList(
        val items: List<MarkdownOrderedItem>,
        override val rawText: String
    ) : MarkdownBlock

    data class Table(
        val headers: List<List<MarkdownInline>>,
        val rows: List<List<List<MarkdownInline>>>,
        override val rawText: String
    ) : MarkdownBlock

    data class Blockquote(
        val inlines: List<MarkdownInline>,
        override val rawText: String
    ) : MarkdownBlock

    data object HorizontalRule : MarkdownBlock {
        override val rawText: String = "---"
    }
}

/**
 * Pure Kotlin streaming-safe Markdown parser supporting headings, inline formatting,
 * RTL bulleted & numbered lists, Markdown tables (including partial streaming rows),
 * blockquotes, and horizontal rules.
 */
object AiMarkdownParser {

    private val HEADING_REGEX = Regex("""^\s*(#{1,6})\s*(.*)$""")
    private val HORIZONTAL_RULE_REGEX = Regex("""^\s*([-*_])(?:\s*\1){2,}\s*$""")
    private val TABLE_SEPARATOR_REGEX = Regex(
        """^\s*\|?\s*:?-{1,}:?\s*(?:\|\s*:?-{0,}:?\s*)*\|?\s*$"""
    )
    private val BULLET_REGEX = Regex("""^([ \t]*)([-*•])\s+(.*)$""")
    private val EMPTY_BULLET_REGEX = Regex("""^([ \t]*)([-*•])\s*$""")
    private val ORDERED_REGEX = Regex("""^([ \t]*)([0-9\u0660-\u0669\u06F0-\u06F9]+)[.)]\s+(.*)$""")
    private val EMPTY_ORDERED_REGEX = Regex("""^([ \t]*)([0-9\u0660-\u0669\u06F0-\u06F9]+)[.)]\s*$""")
    private val BLOCKQUOTE_REGEX = Regex("""^\s*>\s?(.*)$""")

    fun parse(markdownText: String): List<MarkdownBlock> {
        if (markdownText.isBlank()) return emptyList()

        val lines = markdownText.replace("\r\n", "\n").replace('\r', '\n').lines()
        val blocks = ArrayList<MarkdownBlock>()
        var index = 0

        while (index < lines.size) {
            val line = lines[index]
            val trimmed = line.trim()

            if (trimmed.isEmpty()) {
                index++
                continue
            }

            // 1. Markdown Table (header + separator, or single streaming header row starting with '|')
            if (isTableStart(lines, index)) {
                val (tableBlock, nextIndex) = parseTable(lines, index)
                if (tableBlock != null) {
                    blocks.add(tableBlock)
                }
                index = nextIndex
                continue
            }

            // 2. Heading (#, ##, ###)
            val headingMatch = HEADING_REGEX.matchEntire(line)
            if (headingMatch != null) {
                val level = headingMatch.groupValues[1].length.coerceIn(1, 6)
                val title = headingMatch.groupValues[2].trim().trimEnd('#').trim()
                if (title.isNotEmpty()) {
                    blocks.add(
                        MarkdownBlock.Heading(
                            level = level,
                            inlines = parseInlines(title),
                            rawText = title
                        )
                    )
                }
                index++
                continue
            }

            // 3. Horizontal rule (---, ***, ___)
            if (HORIZONTAL_RULE_REGEX.matches(trimmed)) {
                blocks.add(MarkdownBlock.HorizontalRule)
                index++
                continue
            }

            // 4. Blockquote (>)
            if (BLOCKQUOTE_REGEX.matches(line)) {
                val quoteLines = ArrayList<String>()
                while (index < lines.size) {
                    val match = BLOCKQUOTE_REGEX.matchEntire(lines[index]) ?: break
                    quoteLines.add(match.groupValues[1].trimEnd())
                    index++
                }
                val combined = quoteLines.joinToString("\n").trim()
                if (combined.isNotEmpty()) {
                    blocks.add(
                        MarkdownBlock.Blockquote(
                            inlines = parseInlines(combined),
                            rawText = combined
                        )
                    )
                }
                continue
            }

            // 5. Bulleted list (-, *, •)
            if (BULLET_REGEX.matches(line) || EMPTY_BULLET_REGEX.matches(line)) {
                val items = ArrayList<MarkdownListItem>()
                val rawLines = ArrayList<String>()
                while (index < lines.size) {
                    val cur = lines[index]
                    val match = BULLET_REGEX.matchEntire(cur)
                    if (match != null) {
                        val indent = computeIndentLevel(match.groupValues[1])
                        val content = match.groupValues[3].trim()
                        if (content.isNotEmpty()) {
                            items.add(
                                MarkdownListItem(
                                    indentLevel = indent,
                                    inlines = parseInlines(content),
                                    rawText = content
                                )
                            )
                            rawLines.add(content)
                        }
                        index++
                    } else if (EMPTY_BULLET_REGEX.matches(cur)) {
                        // Streaming marker without content yet: consume safely without emitting empty bullet
                        index++
                    } else {
                        break
                    }
                }
                if (items.isNotEmpty()) {
                    blocks.add(
                        MarkdownBlock.BulletList(
                            items = items,
                            rawText = rawLines.joinToString("\n")
                        )
                    )
                }
                continue
            }

            // 6. Ordered list (1., 2.)
            if (ORDERED_REGEX.matches(line) || EMPTY_ORDERED_REGEX.matches(line)) {
                val items = ArrayList<MarkdownOrderedItem>()
                val rawLines = ArrayList<String>()
                while (index < lines.size) {
                    val cur = lines[index]
                    val match = ORDERED_REGEX.matchEntire(cur)
                    if (match != null) {
                        val indent = computeIndentLevel(match.groupValues[1])
                        val num = AiSourceCitationParser.normalizeDigits(match.groupValues[2]).toIntOrNull() ?: 1
                        val content = match.groupValues[3].trim()
                        if (content.isNotEmpty()) {
                            items.add(
                                MarkdownOrderedItem(
                                    number = num,
                                    indentLevel = indent,
                                    inlines = parseInlines(content),
                                    rawText = content
                                )
                            )
                            rawLines.add(content)
                        }
                        index++
                    } else if (EMPTY_ORDERED_REGEX.matches(cur)) {
                        index++
                    } else {
                        break
                    }
                }
                if (items.isNotEmpty()) {
                    blocks.add(
                        MarkdownBlock.OrderedList(
                            items = items,
                            rawText = rawLines.joinToString("\n")
                        )
                    )
                }
                continue
            }

            // 7. Paragraph (consume until blank line or next block syntax)
            val paragraphLines = ArrayList<String>()
            while (index < lines.size) {
                val cur = lines[index]
                val curTrimmed = cur.trim()
                if (curTrimmed.isEmpty() ||
                    HEADING_REGEX.matches(cur) ||
                    HORIZONTAL_RULE_REGEX.matches(curTrimmed) ||
                    BLOCKQUOTE_REGEX.matches(cur) ||
                    BULLET_REGEX.matches(cur) ||
                    EMPTY_BULLET_REGEX.matches(cur) ||
                    ORDERED_REGEX.matches(cur) ||
                    EMPTY_ORDERED_REGEX.matches(cur) ||
                    isTableStart(lines, index)
                ) {
                    break
                }
                paragraphLines.add(curTrimmed)
                index++
            }
            val joined = paragraphLines.joinToString("\n").trim()
            if (joined.isNotEmpty()) {
                blocks.add(
                    MarkdownBlock.Paragraph(
                        inlines = parseInlines(joined),
                        rawText = joined
                    )
                )
            }
        }

        return blocks
    }

    fun parseInlines(text: String): List<MarkdownInline> {
        if (text.isEmpty()) return emptyList()
        val result = ArrayList<MarkdownInline>()
        val buffer = StringBuilder()
        var i = 0

        fun flushPlainText() {
            if (buffer.isNotEmpty()) {
                val str = buffer.toString()
                val last = result.lastOrNull()
                if (last is MarkdownInline.Text) {
                    result[result.lastIndex] = MarkdownInline.Text(last.text + str)
                } else {
                    result.add(MarkdownInline.Text(str))
                }
                buffer.setLength(0)
            }
        }

        while (i < text.length) {
            val ch = text[i]

            // Backslash escape for markdown delimiters
            if (ch == '\\' && i + 1 < text.length && text[i + 1] in charArrayOf('*', '`', '|', '\\', '#')) {
                buffer.append(text[i + 1])
                i += 2
                continue
            }

            // Inline code (`...` or unclosed streaming `... bounded to current line)
            if (ch == '`') {
                val lineEnd = text.indexOf('\n', startIndex = i + 1).let { if (it < 0) text.length else it }
                val closeIdx = text.indexOf('`', startIndex = i + 1).takeIf { it in (i + 1) until lineEnd } ?: -1
                if (closeIdx > i) {
                    val codeContent = text.substring(i + 1, closeIdx)
                    if (codeContent.isNotEmpty()) {
                        flushPlainText()
                        result.add(MarkdownInline.Code(codeContent))
                    }
                    i = closeIdx + 1
                    continue
                } else {
                    val tail = text.substring(i + 1, lineEnd)
                    if (tail.isNotBlank()) {
                        flushPlainText()
                        result.add(MarkdownInline.Code(tail))
                    }
                    i = lineEnd
                    continue
                }
            }

            // Bold (**...** or unclosed streaming **... bounded to current line)
            if (ch == '*' && i + 1 < text.length && text[i + 1] == '*') {
                val lineEnd = text.indexOf('\n', startIndex = i + 2).let { if (it < 0) text.length else it }
                val closeIdx = findClosingDoubleAsterisk(text, i + 2, lineEnd)
                if (closeIdx >= 0) {
                    val inner = text.substring(i + 2, closeIdx)
                    if (inner.isNotEmpty()) {
                        flushPlainText()
                        result.add(MarkdownInline.Bold(parseInlines(inner)))
                    }
                    i = closeIdx + 2
                    continue
                } else {
                    val tail = text.substring(i + 2, lineEnd)
                    if (tail.isNotBlank()) {
                        flushPlainText()
                        result.add(MarkdownInline.Bold(parseInlines(tail)))
                    }
                    i = lineEnd
                    continue
                }
            }

            // Italic (*...* or unclosed streaming *... bounded to current line)
            if (ch == '*') {
                val nextChar = text.getOrNull(i + 1)
                if (nextChar == null) {
                    // Trailing dangling '*' mid-stream -> suppress
                    i++
                    continue
                }
                if (!nextChar.isWhitespace()) {
                    val lineEnd = text.indexOf('\n', startIndex = i + 1).let { if (it < 0) text.length else it }
                    val closeIdx = findClosingSingleAsterisk(text, i + 1, lineEnd)
                    if (closeIdx >= 0) {
                        val inner = text.substring(i + 1, closeIdx)
                        if (inner.isNotEmpty()) {
                            flushPlainText()
                            result.add(MarkdownInline.Italic(parseInlines(inner)))
                        }
                        i = closeIdx + 1
                        continue
                    } else {
                        val tail = text.substring(i + 1, lineEnd)
                        if (tail.isNotBlank()) {
                            flushPlainText()
                            result.add(MarkdownInline.Italic(parseInlines(tail)))
                        }
                        i = lineEnd
                        continue
                    }
                }
            }

            buffer.append(ch)
            i++
        }

        flushPlainText()
        return result
    }

    private fun findClosingDoubleAsterisk(text: String, startIndex: Int, limitIndex: Int): Int {
        var idx = startIndex
        while (idx + 1 < limitIndex) {
            if (text[idx] == '\\') {
                idx += 2
                continue
            }
            if (text[idx] == '*' && text[idx + 1] == '*') {
                return idx
            }
            idx++
        }
        return -1
    }

    private fun findClosingSingleAsterisk(text: String, startIndex: Int, limitIndex: Int): Int {
        var idx = startIndex
        while (idx < limitIndex) {
            if (text[idx] == '\\') {
                idx += 2
                continue
            }
            if (text[idx] == '*') {
                val isDouble = idx + 1 < limitIndex && text[idx + 1] == '*'
                if (!isDouble && idx > startIndex && !text[idx - 1].isWhitespace()) {
                    return idx
                }
            }
            idx++
        }
        return -1
    }

    private fun computeIndentLevel(whitespace: String): Int {
        var spaces = 0
        for (c in whitespace) {
            spaces += if (c == '\t') 2 else 1
        }
        return (spaces / 2).coerceIn(0, 4)
    }

    private fun isTableStart(lines: List<String>, index: Int): Boolean {
        val current = lines[index].trim()
        if (!current.contains('|')) return false
        val next = lines.getOrNull(index + 1)?.trim()
        if (next != null && next.contains('-') && TABLE_SEPARATOR_REGEX.matches(next)) {
            return splitTableRow(current).isNotEmpty()
        }
        // Handle streaming table where only the first header line `| A | B |` has arrived so far
        if (index == lines.lastIndex && current.startsWith('|') && current.count { it == '|' } >= 2) {
            return splitTableRow(current).isNotEmpty()
        }
        return false
    }

    private fun parseTable(lines: List<String>, startIndex: Int): Pair<MarkdownBlock.Table?, Int> {
        val headerLine = lines[startIndex].trim()
        val rawHeaders = splitTableRow(headerLine)
        if (rawHeaders.isEmpty()) {
            return Pair(null, startIndex + 1)
        }

        var idx = startIndex + 1
        // Consume separator line if present
        if (idx < lines.size && TABLE_SEPARATOR_REGEX.matches(lines[idx].trim()) && lines[idx].contains('-')) {
            idx++
        }

        val rawRows = ArrayList<List<String>>()
        while (idx < lines.size) {
            val rowLine = lines[idx].trim()
            if (rowLine.isEmpty() || !rowLine.contains('|')) break
            if (HEADING_REGEX.matches(rowLine) || HORIZONTAL_RULE_REGEX.matches(rowLine)) break
            if (TABLE_SEPARATOR_REGEX.matches(rowLine) && rowLine.contains('-')) {
                idx++
                continue
            }
            val cells = splitTableRow(rowLine)
            if (cells.isNotEmpty()) {
                rawRows.add(cells)
            }
            idx++
        }

        val columnCount = maxOf(rawHeaders.size, rawRows.maxOfOrNull { it.size } ?: 0)
        val normalizedHeaders = (0 until columnCount).map { col ->
            parseInlines(rawHeaders.getOrElse(col) { "" })
        }
        val normalizedRows = rawRows.map { rowCells ->
            (0 until columnCount).map { col ->
                parseInlines(rowCells.getOrElse(col) { "" })
            }
        }
        val rawText = lines.subList(startIndex, idx).joinToString("\n")
        return Pair(
            MarkdownBlock.Table(
                headers = normalizedHeaders,
                rows = normalizedRows,
                rawText = rawText
            ),
            idx
        )
    }

    private fun splitTableRow(line: String): List<String> {
        var trimmed = line.trim()
        if (trimmed.startsWith('|')) trimmed = trimmed.substring(1)
        if (trimmed.endsWith('|') && !trimmed.endsWith("\\|")) {
            trimmed = trimmed.dropLast(1)
        }
        if (trimmed.isEmpty()) return emptyList()

        val cells = ArrayList<String>()
        val current = StringBuilder()
        var i = 0
        while (i < trimmed.length) {
            if (trimmed[i] == '\\' && i + 1 < trimmed.length && trimmed[i + 1] == '|') {
                current.append('|')
                i += 2
                continue
            }
            if (trimmed[i] == '|') {
                cells.add(current.toString().trim())
                current.setLength(0)
            } else {
                current.append(trimmed[i])
            }
            i++
        }
        cells.add(current.toString().trim())
        return cells
    }
}

private data class MarkdownReportSection(
    val title: String,
    val titleInlines: List<MarkdownInline>,
    val blocks: List<MarkdownBlock>,
    val combinedRawText: String
)

@Composable
fun RtlMarkdownReportView(
    rawText: String,
    modifier: Modifier = Modifier,
    displayedResults: List<SearchResult> = emptyList(),
    onNavigateToCitation: (CitationTarget) -> Unit = {},
    citationMap: Map<Int, CitationTarget> = emptyMap(),
    showSourcesSummaryCard: Boolean = false
) {
    val sanitizedText = remember(rawText) {
        AiMarkdownSanitizer.sanitizeForDisplay(rawText)
    }

    if (sanitizedText.isBlank()) return

    val blocks = remember(sanitizedText) {
        AiMarkdownParser.parse(sanitizedText)
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        SelectionContainer {
            Column(
                modifier = modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                blocks.forEach { block ->
                    MarkdownBlockView(
                        block = block,
                        displayedResults = displayedResults,
                        citationMap = citationMap,
                        onNavigateToCitation = onNavigateToCitation
                    )
                }
            }
        }
    }
}

private fun groupBlocksIntoSections(blocks: List<MarkdownBlock>): List<MarkdownReportSection> {
    if (blocks.isEmpty()) return emptyList()

    val sections = ArrayList<MarkdownReportSection>()
    var currentTitle = ""
    var currentTitleInlines: List<MarkdownInline> = emptyList()
    val currentBlocks = ArrayList<MarkdownBlock>()
    val rawBuilder = StringBuilder()

    fun flushSection() {
        if (currentTitle.isNotBlank() || currentBlocks.isNotEmpty()) {
            sections.add(
                MarkdownReportSection(
                    title = currentTitle,
                    titleInlines = currentTitleInlines,
                    blocks = currentBlocks.toList(),
                    combinedRawText = rawBuilder.toString().trim()
                )
            )
            currentTitle = ""
            currentTitleInlines = emptyList()
            currentBlocks.clear()
            rawBuilder.setLength(0)
        }
    }

    for (block in blocks) {
        if (block is MarkdownBlock.Heading && block.level <= 2) {
            flushSection()
            currentTitle = block.rawText
            currentTitleInlines = block.inlines
            rawBuilder.append(block.rawText).append('\n')
        } else {
            currentBlocks.add(block)
            if (block.rawText.isNotBlank()) {
                rawBuilder.append(block.rawText).append('\n')
            }
        }
    }
    flushSection()
    return sections
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MarkdownSectionCard(
    section: MarkdownReportSection,
    displayedResults: List<SearchResult>,
    citationMap: Map<Int, CitationTarget>,
    citationIdLookup: Map<Triple<String, String?, Int>, Int>,
    onNavigateToCitation: (CitationTarget) -> Unit
) {
    val colors = LocalAppColors.current
    val verifiedCitations = remember(section.combinedRawText, displayedResults, citationMap) {
        AiSourceCitationParser.extractVerifiedCitations(
            text = section.combinedRawText,
            results = displayedResults,
            citationMap = citationMap
        )
    }

    val sectionIcon = remember(section.title) {
        when {
            section.title.contains("تعريف") || section.title.contains("ملخص") -> Icons.Default.AutoAwesome
            section.title.contains("صورة") || section.title.contains("بيانات") || section.title.contains("معلومات") -> Icons.Outlined.Analytics
            section.title.contains("استنباط") || section.title.contains("تكرار") || section.title.contains("فروقات") -> Icons.AutoMirrored.Outlined.CompareArrows
            section.title.contains("مصادر") -> Icons.Outlined.FolderOpen
            else -> Icons.Outlined.Description
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppDesignTokens.CardCornerRadius))
            .background(colors.cardBackground)
            .border(
                AppDesignTokens.DividerThickness,
                colors.divider,
                RoundedCornerShape(AppDesignTokens.CardCornerRadius)
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (section.title.isNotBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = sectionIcon,
                    contentDescription = null,
                    tint = colors.textPrimary,
                    modifier = Modifier.size(19.dp)
                )
                Text(
                    text = buildInlineAnnotatedString(
                        inlines = section.titleInlines,
                        displayedResults = displayedResults,
                        citationMap = citationMap,
                        codeBackground = colors.subCardBackground,
                        linkTextColor = colors.textPrimary,
                        linkBgColor = colors.subCardBackground,
                        onNavigateToCitation = onNavigateToCitation
                    ),
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
            }
            HorizontalDivider(color = colors.divider, thickness = AppDesignTokens.DividerThickness)
        }

        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                section.blocks.forEach { block ->
                    MarkdownBlockView(
                        block = block,
                        displayedResults = displayedResults,
                        citationMap = citationMap,
                        onNavigateToCitation = onNavigateToCitation
                    )
                }
            }
        }

        if (verifiedCitations.isNotEmpty()) {
            HorizontalDivider(color = colors.divider, thickness = AppDesignTokens.DividerThickness)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                verifiedCitations.forEach { target ->
                    MarkdownCitationChip(
                        label = formatCitationChipLabel(target, citationIdLookup),
                        onClick = { onNavigateToCitation(target) }
                    )
                }
            }
        }
    }
}

@Composable
private fun MarkdownBlockView(
    block: MarkdownBlock,
    displayedResults: List<SearchResult>,
    citationMap: Map<Int, CitationTarget>,
    onNavigateToCitation: (CitationTarget) -> Unit
) {
    val colors = LocalAppColors.current

    when (block) {
        is MarkdownBlock.Heading -> {
            val fontSize = when (block.level) {
                1 -> 17.sp
                2 -> 15.5.sp
                else -> 14.5.sp
            }
            Text(
                text = buildInlineAnnotatedString(
                    inlines = block.inlines,
                    displayedResults = displayedResults,
                    citationMap = citationMap,
                    codeBackground = colors.subCardBackground,
                    linkTextColor = colors.textPrimary,
                    linkBgColor = colors.subCardBackground,
                    onNavigateToCitation = onNavigateToCitation
                ),
                fontSize = fontSize,
                fontWeight = FontWeight.Bold,
                lineHeight = 22.sp,
                color = colors.textPrimary,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        is MarkdownBlock.Paragraph -> {
            Text(
                text = buildInlineAnnotatedString(
                    inlines = block.inlines,
                    displayedResults = displayedResults,
                    citationMap = citationMap,
                    codeBackground = colors.subCardBackground,
                    linkTextColor = colors.textPrimary,
                    linkBgColor = colors.subCardBackground,
                    onNavigateToCitation = onNavigateToCitation
                ),
                fontSize = 14.sp,
                lineHeight = 22.sp,
                color = colors.textPrimary
            )
        }

        is MarkdownBlock.BulletList -> {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                block.items.forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (item.indentLevel * 14).dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = if (item.indentLevel > 0) "◦" else "•",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(top = 1.dp)
                        )
                        Text(
                            text = buildInlineAnnotatedString(
                                inlines = item.inlines,
                                displayedResults = displayedResults,
                                citationMap = citationMap,
                                codeBackground = colors.subCardBackground,
                                linkTextColor = colors.textPrimary,
                                linkBgColor = colors.subCardBackground,
                                onNavigateToCitation = onNavigateToCitation
                            ),
                            fontSize = 14.sp,
                            lineHeight = 22.sp,
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        is MarkdownBlock.OrderedList -> {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                block.items.forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (item.indentLevel * 14).dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "${item.number}.",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(top = 1.dp)
                        )
                        Text(
                            text = buildInlineAnnotatedString(
                                inlines = item.inlines,
                                displayedResults = displayedResults,
                                citationMap = citationMap,
                                codeBackground = colors.subCardBackground,
                                linkTextColor = colors.textPrimary,
                                linkBgColor = colors.subCardBackground,
                                onNavigateToCitation = onNavigateToCitation
                            ),
                            fontSize = 14.sp,
                            lineHeight = 22.sp,
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        is MarkdownBlock.Blockquote -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.subCardBackground)
            ) {
                Box(
                    modifier = Modifier
                        .width(3.5.dp)
                        .fillMaxHeight()
                        .background(colors.controlActiveBackground)
                )
                Text(
                    text = buildInlineAnnotatedString(
                        inlines = block.inlines,
                        displayedResults = displayedResults,
                        citationMap = citationMap,
                        codeBackground = colors.cardBackground,
                        linkTextColor = colors.textPrimary,
                        linkBgColor = colors.cardBackground,
                        onNavigateToCitation = onNavigateToCitation
                    ),
                    fontSize = 13.5.sp,
                    lineHeight = 21.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }
        }

        is MarkdownBlock.HorizontalRule -> {
            HorizontalDivider(
                color = colors.divider,
                thickness = AppDesignTokens.DividerThickness,
                modifier = Modifier.padding(vertical = 4.dp)
            )
        }

        is MarkdownBlock.Table -> {
            MarkdownTableView(
                table = block,
                displayedResults = displayedResults,
                citationMap = citationMap,
                onNavigateToCitation = onNavigateToCitation
            )
        }
    }
}

@Composable
private fun MarkdownTableView(
    table: MarkdownBlock.Table,
    displayedResults: List<SearchResult>,
    citationMap: Map<Int, CitationTarget>,
    onNavigateToCitation: (CitationTarget) -> Unit
) {
    val colors = LocalAppColors.current
    val horizontalScroll = rememberScrollState()
    val colWidths = remember(table) {
        table.headers.indices.map { col ->
            val headerLen = estimateInlinesPlainLength(table.headers[col])
            val maxRowLen = table.rows.maxOfOrNull { row ->
                estimateInlinesPlainLength(row.getOrElse(col) { emptyList() })
            } ?: 0
            val maxChars = maxOf(headerLen, maxRowLen)
            (maxChars * 7.5f + 28f).dp.coerceIn(96.dp, 210.dp)
        }
    }
    val totalTableWidth = remember(colWidths) {
        colWidths.fold(0.dp) { acc, w -> acc + w }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(AppDesignTokens.DividerThickness, colors.divider, RoundedCornerShape(12.dp))
            .horizontalScroll(horizontalScroll)
    ) {
        Column(modifier = Modifier.width(totalTableWidth)) {
            // Header Row
            Row(
                modifier = Modifier
                    .width(totalTableWidth)
                    .background(colors.subCardBackground)
            ) {
                table.headers.forEachIndexed { colIndex, headerInlines ->
                    Box(
                        modifier = Modifier
                            .width(colWidths[colIndex])
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = buildInlineAnnotatedString(
                                inlines = headerInlines,
                                displayedResults = displayedResults,
                                citationMap = citationMap,
                                codeBackground = colors.cardBackground,
                                linkTextColor = colors.textPrimary,
                                linkBgColor = colors.cardBackground,
                                onNavigateToCitation = onNavigateToCitation
                            ),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                    }
                }
            }

            table.rows.forEachIndexed { rowIdx, rowCells ->
                HorizontalDivider(
                    color = colors.divider,
                    thickness = AppDesignTokens.DividerThickness,
                    modifier = Modifier.width(totalTableWidth)
                )
                Row(
                    modifier = Modifier
                        .width(totalTableWidth)
                        .background(if (rowIdx % 2 == 1) colors.subCardBackground.copy(alpha = 0.45f) else colors.cardBackground)
                ) {
                    rowCells.forEachIndexed { colIndex, cellInlines ->
                        Box(
                            modifier = Modifier
                                .width(colWidths.getOrElse(colIndex) { 120.dp })
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = buildInlineAnnotatedString(
                                    inlines = cellInlines,
                                    displayedResults = displayedResults,
                                    citationMap = citationMap,
                                    codeBackground = colors.subCardBackground,
                                    linkTextColor = colors.textPrimary,
                                    linkBgColor = colors.subCardBackground,
                                    onNavigateToCitation = onNavigateToCitation
                                ),
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                color = colors.textPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun estimateInlinesPlainLength(inlines: List<MarkdownInline>): Int {
    var total = 0
    for (node in inlines) {
        total += when (node) {
            is MarkdownInline.Text -> node.text.length
            is MarkdownInline.Code -> node.code.length + 2
            is MarkdownInline.Bold -> estimateInlinesPlainLength(node.children)
            is MarkdownInline.Italic -> estimateInlinesPlainLength(node.children)
        }
    }
    return total
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MarkdownInteractiveSourcesCard(
    citations: List<CitationTarget>,
    citationIdLookup: Map<Triple<String, String?, Int>, Int>,
    onNavigateToCitation: (CitationTarget) -> Unit
) {
    val colors = LocalAppColors.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppDesignTokens.CardCornerRadius))
            .background(colors.cardBackground)
            .border(
                AppDesignTokens.DividerThickness,
                colors.divider,
                RoundedCornerShape(AppDesignTokens.CardCornerRadius)
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.FolderOpen,
                contentDescription = null,
                tint = colors.textPrimary,
                modifier = Modifier.size(19.dp)
            )
            Text(
                text = "المصادر التفاعلية",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
        }

        HorizontalDivider(color = colors.divider, thickness = AppDesignTokens.DividerThickness)

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            citations.forEach { target ->
                MarkdownCitationChip(
                    label = formatCitationChipLabel(target, citationIdLookup),
                    onClick = { onNavigateToCitation(target) }
                )
            }
        }
    }
}

private fun formatCitationChipLabel(
    target: CitationTarget,
    citationIdLookup: Map<Triple<String, String?, Int>, Int>
): String {
    val key = Triple(target.fileUri.ifBlank { target.fileName }, target.sheetName, target.rowNumber)
    val idPrefix = citationIdLookup[key]?.let { "#$it • " } ?: ""
    return "$idPrefix${target.fileName} • صف ${target.rowNumber}"
}

@Composable
internal fun MarkdownCitationChip(
    label: String,
    onClick: () -> Unit
) {
    val colors = LocalAppColors.current
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(colors.subCardBackground)
            .border(AppDesignTokens.DividerThickness, colors.divider, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
            contentDescription = null,
            tint = colors.textPrimary,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun buildInlineAnnotatedString(
    inlines: List<MarkdownInline>,
    displayedResults: List<SearchResult>,
    citationMap: Map<Int, CitationTarget>,
    codeBackground: Color,
    linkTextColor: Color,
    linkBgColor: Color,
    onNavigateToCitation: (CitationTarget) -> Unit
): AnnotatedString {
    if (inlines.isEmpty()) return AnnotatedString("")

    return buildAnnotatedString {
        inlines.forEach { node ->
            appendMarkdownInline(
                node = node,
                displayedResults = displayedResults,
                citationMap = citationMap,
                codeBackground = codeBackground,
                linkTextColor = linkTextColor,
                linkBgColor = linkBgColor,
                onNavigateToCitation = onNavigateToCitation
            )
        }
    }
}

private fun AnnotatedString.Builder.appendMarkdownInline(
    node: MarkdownInline,
    displayedResults: List<SearchResult>,
    citationMap: Map<Int, CitationTarget>,
    codeBackground: Color,
    linkTextColor: Color,
    linkBgColor: Color,
    onNavigateToCitation: (CitationTarget) -> Unit
) {
    when (node) {
        is MarkdownInline.Text -> {
            val segments = AiSourceCitationParser.parseSegments(
                text = node.text,
                results = displayedResults,
                citationMap = citationMap
            )
            segments.forEach { segment ->
                when (segment) {
                    is AiTextSegment.PlainText -> append(segment.text)
                    is AiTextSegment.CitationChip -> {
                        // Suppress inline citation badges like [#1], [#2]
                    }
                }
            }
        }

        is MarkdownInline.Bold -> {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                node.children.forEach { child ->
                    appendMarkdownInline(
                        node = child,
                        displayedResults = displayedResults,
                        citationMap = citationMap,
                        codeBackground = codeBackground,
                        linkTextColor = linkTextColor,
                        linkBgColor = linkBgColor,
                        onNavigateToCitation = onNavigateToCitation
                    )
                }
            }
        }

        is MarkdownInline.Italic -> {
            withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                node.children.forEach { child ->
                    appendMarkdownInline(
                        node = child,
                        displayedResults = displayedResults,
                        citationMap = citationMap,
                        codeBackground = codeBackground,
                        linkTextColor = linkTextColor,
                        linkBgColor = linkBgColor,
                        onNavigateToCitation = onNavigateToCitation
                    )
                }
            }
        }

        is MarkdownInline.Code -> {
            withStyle(
                SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    background = codeBackground
                )
            ) {
                append(" ${node.code} ")
            }
        }
    }
}
