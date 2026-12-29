package com.luminaread.app.core.epub

import com.luminaread.app.core.model.BlockAlign
import com.luminaread.app.core.model.ChapterBlock
import com.luminaread.app.core.model.ChapterContent
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

data class TxtChapterSlice(
    val index: Int,
    val title: String,
    val content: String
)

object TxtParser {

    private val CHAPTER_HEADING_REGEX = Regex(
        pattern = """^\s*(?:""" +
            """第[0-9零一二三四五六七八九十百千万两〇]+[章节回卷部篇集幕话](?:[\s：:、.·\-—].*)?""" +
            """|Chapter\s+\d+(?:[\s：:.\-—].*)?""" +
            """|(?:序章|序幕|序言|楔子|引子|前言|内容简介|简介|导读|番外|尾声|后记|终章|外传|附录)(?:[\s：:、.·\-—].*)?""" +
            """)\s*$""",
        option = RegexOption.IGNORE_CASE
    )

    private const val MAX_HEADING_LENGTH = 50
    private const val FALLBACK_CHUNK_SIZE = 8000
    private const val DEFAULT_TITLE = "正文"

    fun detectCharset(bytes: ByteArray): Charset {
        if (bytes.isEmpty()) return Charsets.UTF_8

        // 1. BOM 探测
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return Charsets.UTF_8
        }
        if (bytes.size >= 2) {
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
                return Charsets.UTF_16LE
            }
            if (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
                return Charsets.UTF_16BE
            }
        }

        // 2. 先做无 BOM UTF-16 启发式探测（0x00 在 UTF-8 中合法，若后置会把无 BOM UTF-16 误判为满屏 NUL 乱码）
        var evenNulls = 0
        var oddNulls = 0
        var leWsNulls = 0
        var beWsNulls = 0
        val checkLen = minOf(bytes.size, 4096)
        val pairEnd = checkLen - (checkLen % 2)
        var i = 0
        while (i < pairEnd) {
            val b0 = bytes[i].toInt() and 0xFF
            val b1 = bytes[i + 1].toInt() and 0xFF
            if (b0 == 0) {
                evenNulls++
                if (b1 == 0x09 || b1 == 0x0A || b1 == 0x0D || b1 == 0x20) beWsNulls++
            }
            if (b1 == 0) {
                oddNulls++
                if (b0 == 0x09 || b0 == 0x0A || b0 == 0x0D || b0 == 0x20) leWsNulls++
            }
            i += 2
        }
        if (checkLen >= 20) {
            val threshold = checkLen / 8
            if (oddNulls > threshold && evenNulls < oddNulls / 4) return Charsets.UTF_16LE
            if (evenNulls > threshold && oddNulls < evenNulls / 4) return Charsets.UTF_16BE
            // 纯中文无 BOM UTF-16 仅在空白/换行处稳定出现单侧 (ws, 0x00) 或 (0x00, ws)，且不受 U+4E00("一") 零低字节干扰
            if (bytes.size % 2 == 0) {
                if (leWsNulls >= 2 && beWsNulls == 0 && oddNulls > evenNulls) return Charsets.UTF_16LE
                if (beWsNulls >= 2 && leWsNulls == 0 && evenNulls > oddNulls) return Charsets.UTF_16BE
            }
        }

        // 3. 采样前 64KB 进行严格 UTF-8 解码校验（同时拒绝异常 NUL 字节）
        val sampleLen = minOf(bytes.size, 65536)
        val trimmedLen = trimUtf8Tail(bytes, sampleLen)
        if ((evenNulls + oddNulls) <= checkLen / 16 && isValidUtf8(bytes, trimmedLen)) {
            return Charsets.UTF_8
        }

        // 4. 中文 TXT 常见编码兜底：GB18030（超集，兼容 GBK 与 GB2312）
        return runCatching { Charset.forName("GB18030") }.getOrDefault(Charsets.UTF_8)
    }

    private fun trimUtf8Tail(bytes: ByteArray, length: Int): Int {
        if (length >= bytes.size) return length
        var end = length
        var back = 0
        while (end > 0 && back < 4 && (bytes[end - 1].toInt() and 0xC0) == 0x80) {
            end--
            back++
        }
        if (end > 0 && (bytes[end - 1].toInt() and 0x80) != 0) {
            val lead = bytes[end - 1].toInt() and 0xFF
            val expected = when {
                (lead and 0xE0) == 0xC0 -> 2
                (lead and 0xF0) == 0xE0 -> 3
                (lead and 0xF8) == 0xF0 -> 4
                else -> 1
            }
            if (length - (end - 1) < expected) {
                return end - 1
            }
        }
        return length
    }

    private fun isValidUtf8(bytes: ByteArray, length: Int): Boolean {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes, 0, length))
            true
        } catch (_: CharacterCodingException) {
            false
        }
    }

    fun decodeBytes(bytes: ByteArray): Pair<String, Charset> {
        val charset = detectCharset(bytes)
        var offset = 0
        if (charset == Charsets.UTF_8 && bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        ) {
            offset = 3
        } else if ((charset == Charsets.UTF_16LE || charset == Charsets.UTF_16BE) && bytes.size >= 2) {
            val b0 = bytes[0]
            val b1 = bytes[1]
            if ((b0 == 0xFF.toByte() && b1 == 0xFE.toByte()) ||
                (b0 == 0xFE.toByte() && b1 == 0xFF.toByte())
            ) {
                offset = 2
            }
        }
        val text = String(bytes, offset, bytes.size - offset, charset)
            .replace("\r\n", "\n")
            .replace("\r", "\n")
        return text to charset
    }

    fun decodeFile(file: File): Pair<String, Charset> = decodeBytes(file.readBytes())

    fun splitChapters(rawText: String, fallbackChunkSize: Int = FALLBACK_CHUNK_SIZE): List<TxtChapterSlice> {
        val normalized = rawText.replace("\r\n", "\n").replace("\r", "\n").trim()
        if (normalized.isEmpty()) {
            return listOf(TxtChapterSlice(index = 0, title = DEFAULT_TITLE, content = ""))
        }

        val lines = normalized.split('\n')
        val headingIndices = mutableListOf<Int>()
        for (i in lines.indices) {
            val candidate = lines[i].trim()
            if (isChapterHeading(candidate)) {
                headingIndices.add(i)
            }
        }

        if (headingIndices.isEmpty()) {
            return splitBySize(normalized, fallbackChunkSize)
        }

        val rawSlices = mutableListOf<TxtChapterSlice>()
        // 检查首个标题前是否有实质前言/简介内容
        val firstHeadingLine = headingIndices.first()
        if (firstHeadingLine > 0) {
            val preface = lines.subList(0, firstHeadingLine).joinToString("\n").trim()
            if (preface.length >= 20) {
                rawSlices.add(
                    TxtChapterSlice(
                        index = rawSlices.size,
                        title = "前言",
                        content = preface
                    )
                )
            }
        }

        for (i in headingIndices.indices) {
            val startLine = headingIndices[i]
            val endLine = if (i + 1 < headingIndices.size) headingIndices[i + 1] else lines.size
            val title = lines[startLine].trim()
            val body = if (startLine + 1 < endLine) {
                lines.subList(startLine + 1, endLine).joinToString("\n").trim()
            } else {
                ""
            }
            rawSlices.add(
                TxtChapterSlice(
                    index = rawSlices.size,
                    title = title,
                    content = body
                )
            )
        }

        // 过滤 TXT 头部目录页导致的连续空章（保留真正有正文的章节，若全空则兜底保留）
        val nonEmptySlices = rawSlices.filter { it.content.isNotBlank() }
        val cleanedSlices = if (nonEmptySlices.isNotEmpty()) nonEmptySlices else rawSlices

        // 任意单章超过 50,000 字时按自然段二次拆分，防止巨型单章分页卡顿
        val maxSingleChapterLen = maxOf(50_000, fallbackChunkSize * 3)
        val slices = mutableListOf<TxtChapterSlice>()
        for (sl in cleanedSlices) {
            if (sl.content.length > maxSingleChapterLen) {
                val subParts = splitBySize(sl.content, fallbackChunkSize)
                subParts.forEachIndexed { subIdx, part ->
                    slices.add(
                        TxtChapterSlice(
                            index = slices.size,
                            title = if (subParts.size == 1) sl.title else "${sl.title} (${subIdx + 1}/${subParts.size})",
                            content = part.content
                        )
                    )
                }
            } else {
                slices.add(sl.copy(index = slices.size))
            }
        }

        if (slices.size == 1 && slices[0].content.length > fallbackChunkSize * 3) {
            return splitBySize(normalized, fallbackChunkSize)
        }
        return slices
    }

    fun isChapterHeading(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_HEADING_LENGTH) return false
        if (trimmed.endsWith("。") || trimmed.endsWith("，") || trimmed.endsWith("！") ||
            trimmed.endsWith("？") || trimmed.endsWith("；") || trimmed.endsWith("”") ||
            trimmed.endsWith("\"")
        ) {
            return false
        }
        return CHAPTER_HEADING_REGEX.matches(trimmed)
    }

    private fun splitBySize(text: String, chunkSize: Int): List<TxtChapterSlice> {
        if (text.length <= chunkSize) {
            return listOf(TxtChapterSlice(0, DEFAULT_TITLE, text))
        }
        val slices = mutableListOf<TxtChapterSlice>()
        val paragraphs = text.split('\n')
        val buffer = StringBuilder()
        var partIndex = 1
        for (line in paragraphs) {
            if (buffer.length + line.length + 1 > chunkSize && buffer.isNotEmpty()) {
                slices.add(
                    TxtChapterSlice(
                        index = slices.size,
                        title = "第${partIndex}部分",
                        content = buffer.toString().trim()
                    )
                )
                buffer.setLength(0)
                partIndex++
            }
            if (line.length > chunkSize) {
                if (buffer.isNotEmpty()) {
                    slices.add(
                        TxtChapterSlice(
                            index = slices.size,
                            title = "第${partIndex}部分",
                            content = buffer.toString().trim()
                        )
                    )
                    buffer.setLength(0)
                    partIndex++
                }
                var offset = 0
                while (offset < line.length) {
                    val end = minOf(offset + chunkSize, line.length)
                    slices.add(
                        TxtChapterSlice(
                            index = slices.size,
                            title = "第${partIndex}部分",
                            content = line.substring(offset, end).trim()
                        )
                    )
                    partIndex++
                    offset = end
                }
            } else {
                buffer.append(line).append('\n')
            }
        }
        if (buffer.isNotBlank()) {
            slices.add(
                TxtChapterSlice(
                    index = slices.size,
                    title = "第${partIndex}部分",
                    content = buffer.toString().trim()
                )
            )
        }
        return slices
    }

    fun toChapterContent(chapterIndex: Int, title: String, body: String): ChapterContent {
        val blocks = mutableListOf<ChapterBlock>()
        val plain = StringBuilder()

        val cleanTitle = title.trim()
        if (cleanTitle.isNotEmpty()) {
            blocks.add(ChapterBlock.Heading(level = 1, text = cleanTitle))
            plain.append(cleanTitle).append('\n')
        }

        val lines = body.replace("\r\n", "\n").replace("\r", "\n").split('\n')
        var firstParagraphAfterHeading = true
        for (rawLine in lines) {
            val trimmed = rawLine.trim().trimStart('\u3000')
            if (trimmed.isEmpty()) continue
            if (isDividerLine(trimmed)) {
                blocks.add(ChapterBlock.Divider(style = "line"))
                plain.append('\n')
                firstParagraphAfterHeading = true
                continue
            }
            blocks.add(
                ChapterBlock.Paragraph(
                    text = trimmed,
                    align = BlockAlign.JUSTIFY,
                    isFirstInSection = firstParagraphAfterHeading
                )
            )
            plain.append(trimmed).append('\n')
            firstParagraphAfterHeading = false
        }

        val plainText = plain.toString().trimEnd('\n')
        return ChapterContent(
            chapterIndex = chapterIndex,
            title = cleanTitle.ifEmpty { "第${chapterIndex + 1}章" },
            blocks = blocks,
            plainText = plainText,
            charCount = plainText.length
        )
    }

    private fun isDividerLine(line: String): Boolean {
        if (line.length < 3) return false
        return line.all { it == '-' || it == '*' || it == '=' || it == '—' || it == '·' || it == ' ' }
    }
}
