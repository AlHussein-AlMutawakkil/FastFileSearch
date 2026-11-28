package com.example.fastfilesearch.parser

import com.example.fastfilesearch.model.FileSegment
import com.example.fastfilesearch.util.ArabicNormalizer
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

object TextFileParser {

    private const val CHARSET_SAMPLE_LIMIT = 65_536

    private val WINDOWS_1256: Charset = try {
        Charset.forName("windows-1256")
    } catch (_: Throwable) {
        StandardCharsets.ISO_8859_1
    }

    /**
     * Detects text encoding (UTF-8 with/without BOM, UTF-16LE/BE, or Windows-1256 Arabic fallback)
     * from raw sample bytes.
     */
    fun detectCharsetFromBytes(buffer: ByteArray, readCount: Int): Charset {
        if (readCount <= 0) return StandardCharsets.UTF_8

        if (readCount >= 3 &&
            buffer[0] == 0xEF.toByte() &&
            buffer[1] == 0xBB.toByte() &&
            buffer[2] == 0xBF.toByte()
        ) {
            return StandardCharsets.UTF_8
        }
        if (readCount >= 2 && buffer[0] == 0xFF.toByte() && buffer[1] == 0xFE.toByte()) {
            return StandardCharsets.UTF_16LE
        }
        if (readCount >= 2 && buffer[0] == 0xFE.toByte() && buffer[1] == 0xFF.toByte()) {
            return StandardCharsets.UTF_16BE
        }

        return try {
            val decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(buffer, 0, readCount))
            StandardCharsets.UTF_8
        } catch (_: Exception) {
            WINDOWS_1256
        }
    }

    private fun detectCharsetAndReset(buffered: BufferedInputStream): Charset {
        buffered.mark(CHARSET_SAMPLE_LIMIT + 64)
        val buffer = ByteArray(CHARSET_SAMPLE_LIMIT)
        var totalRead = 0
        while (totalRead < CHARSET_SAMPLE_LIMIT) {
            val read = buffered.read(buffer, totalRead, CHARSET_SAMPLE_LIMIT - totalRead)
            if (read <= 0) break
            totalRead += read
        }
        buffered.reset()
        return detectCharsetFromBytes(buffer, totalRead)
    }

    /**
     * Extracts text from plain text files (TXT, CSV, JSON, MD, LOG) with automatic charset detection
     * (UTF-8 / UTF-16 / Windows-1256) and tabular CSV column/header parsing.
     */
    fun parse(
        inputStream: InputStream,
        fileUri: String,
        fileName: String,
        onHeaderFound: (sheetName: String, headers: List<String>) -> Unit = { _, _ -> },
        onSegmentFound: (FileSegment) -> Unit
    ) {
        val buffered = BufferedInputStream(inputStream, CHARSET_SAMPLE_LIMIT * 2)
        val charset = detectCharsetAndReset(buffered)
        val ext = FileParserDispatcher.getExtension(fileName)

        BufferedReader(InputStreamReader(buffered, charset)).useLines { lines ->
            if (ext == "csv") {
                var delimiter: Char? = null
                var headerCaptured = false
                lines.forEachIndexed { index, rawLine ->
                    val cleanLine = (if (index == 0) rawLine.removePrefix("\uFEFF") else rawLine).trim()
                    if (cleanLine.isEmpty()) return@forEachIndexed

                    if (delimiter == null) {
                        delimiter = detectCsvDelimiter(cleanLine)
                    }
                    val sep = delimiter ?: ','
                    val cells = splitCsvLine(cleanLine, sep)
                    if (!headerCaptured) {
                        headerCaptured = true
                        onHeaderFound("ورقة 1", cells)
                    }

                    val tabJoined = cells.joinToString("\t")
                    val normalized = ArabicNormalizer.normalize(tabJoined)
                    if (normalized.isNotEmpty()) {
                        onSegmentFound(
                            FileSegment(
                                fileUri = fileUri,
                                fileName = fileName,
                                location = "ورقة: ورقة 1، صف: ${index + 1}",
                                content = tabJoined,
                                normalizedContent = normalized
                            )
                        )
                    }
                }
            } else {
                lines.forEachIndexed { index, rawLine ->
                    val cleanLine = (if (index == 0) rawLine.removePrefix("\uFEFF") else rawLine).trim()
                    if (cleanLine.isNotEmpty()) {
                        val normalized = ArabicNormalizer.normalize(cleanLine)
                        if (normalized.isNotEmpty()) {
                            onSegmentFound(
                                FileSegment(
                                    fileUri = fileUri,
                                    fileName = fileName,
                                    location = "سطر ${index + 1}",
                                    content = cleanLine,
                                    normalizedContent = normalized
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    internal fun detectCsvDelimiter(sampleLine: String): Char {
        val commaCount = sampleLine.count { it == ',' }
        val semiCount = sampleLine.count { it == ';' }
        val tabCount = sampleLine.count { it == '\t' }
        return when {
            tabCount >= semiCount && tabCount > commaCount -> '\t'
            semiCount > commaCount -> ';'
            else -> ','
        }
    }

    internal fun splitCsvLine(line: String, delimiter: Char): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == delimiter && !inQuotes -> {
                    result.add(current.toString().trim())
                    current.setLength(0)
                }
                else -> current.append(ch)
            }
            i++
        }
        result.add(current.toString().trim())
        return result
    }
}
