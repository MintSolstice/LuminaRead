package com.luminaread.app.core.reader

import com.luminaread.app.data.db.BookmarkEntity
import com.luminaread.app.data.db.HighlightEntity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Pure-Kotlin Obsidian-friendly Markdown exporter for highlights, notes, saved AI analyses, and bookmarks.
 */
object NotesMarkdownExporter {
    private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun exportBookNotesToMarkdown(
        bookTitle: String,
        author: String,
        highlights: List<HighlightEntity>,
        bookmarks: List<BookmarkEntity>,
        exportedAtMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val cleanTitle = bookTitle.trim().ifBlank { "未命名书籍" }
        val cleanAuthor = author.trim().ifBlank { "未知" }
        val formattedTime = Instant.ofEpochMilli(exportedAtMs).atZone(zoneId).format(dateFormatter)

        val sb = StringBuilder()
        sb.appendLine("---")
        sb.appendLine("title: \"${escapeYaml(cleanTitle)}\"")
        sb.appendLine("author: \"${escapeYaml(cleanAuthor)}\"")
        sb.appendLine("exported_at: \"$formattedTime\"")
        sb.appendLine("highlights_count: ${highlights.size}")
        sb.appendLine("bookmarks_count: ${bookmarks.size}")
        sb.appendLine("tags: [LuminaRead, 读书笔记]")
        sb.appendLine("---")
        sb.appendLine()
        sb.appendLine("# 《$cleanTitle》读书笔记")
        sb.appendLine()
        sb.appendLine("- 作者：$cleanAuthor")
        sb.appendLine("- 导出时间：$formattedTime")
        sb.appendLine("- 批注高亮：${highlights.size} 条 · 书签：${bookmarks.size} 个")
        sb.appendLine()

        if (highlights.isNotEmpty()) {
            val grouped = highlights
                .sortedWith(compareBy<HighlightEntity> { it.chapterIndex }.thenBy { it.startOffset })
                .groupBy { it.chapterIndex }

            grouped.values.forEach { chapterItems ->
                val chTitle = chapterItems.first().chapterTitle.trim()
                    .ifBlank { "第 ${chapterItems.first().chapterIndex + 1} 章" }
                sb.appendLine("## $chTitle")
                sb.appendLine()
                chapterItems.forEach { hl ->
                    val quoteLines = hl.selectedText.trim().lines()
                    if (quoteLines.isNotEmpty()) {
                        quoteLines.forEach { line ->
                            sb.appendLine("> $line")
                        }
                    }
                    val note = hl.note.trim()
                    if (note.isNotEmpty()) {
                        sb.appendLine()
                        sb.appendLine(note)
                    }
                    sb.appendLine()
                    sb.appendLine("---")
                    sb.appendLine()
                }
            }
        }

        if (bookmarks.isNotEmpty()) {
            sb.appendLine("## 书签")
            sb.appendLine()
            bookmarks
                .sortedWith(compareBy<BookmarkEntity> { it.chapterIndex }.thenBy { it.charOffset })
                .forEach { bm ->
                    val chTitle = bm.chapterTitle.trim().ifBlank { "第 ${bm.chapterIndex + 1} 章" }
                    val snippet = bm.snippet.replace('\n', ' ').trim()
                    sb.appendLine("- **$chTitle**：$snippet")
                }
            sb.appendLine()
        }

        return sb.toString().trimEnd() + "\n"
    }

    fun sanitizeFileName(bookTitle: String): String {
        val cleaned = bookTitle.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), "_")
            .trim('_', ' ', '.')
            .ifBlank { "LuminaRead" }
            .take(48)
        return "$cleaned-笔记.md"
    }

    private fun escapeYaml(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")
}
