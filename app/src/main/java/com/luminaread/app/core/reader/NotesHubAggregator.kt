package com.luminaread.app.core.reader

import com.luminaread.app.data.db.HighlightEntity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class NoteHubEntry(
    val highlight: HighlightEntity,
    val bookTitle: String,
    val bookAuthor: String = "",
    val coverPath: String? = null
)

data class NoteHubFilter(
    val query: String = "",
    val bookId: String? = null,
    val colorHex: String? = null,
    val onlyWithNote: Boolean = false
)

data class NoteHubBookGroup(
    val bookId: String,
    val bookTitle: String,
    val bookAuthor: String,
    val entries: List<NoteHubEntry>
)

data class NoteHubBookFacet(
    val bookId: String,
    val bookTitle: String,
    val count: Int,
    val latestCreatedAt: Long
)

data class NoteHubFilterResult(
    val entries: List<NoteHubEntry>,
    val groupedByBook: List<NoteHubBookGroup>,
    val totalCount: Int,
    val withNoteCount: Int,
    val bookCount: Int
)

/**
 * 纯 Kotlin 跨书笔记与金句聚合、检索、分组及多书 Markdown 合集导出引擎。
 * 兼容 Obsidian / Notion 直接粘贴与备份。
 */
object NotesHubAggregator {

    private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

    fun normalizeColorHex(hex: String?): String? {
        val cleaned = hex?.trim().orEmpty()
        if (cleaned.isEmpty()) return null
        val withHash = if (cleaned.startsWith("#")) cleaned else "#$cleaned"
        return withHash.uppercase(Locale.US)
    }

    fun extractBookFacets(entries: List<NoteHubEntry>): List<NoteHubBookFacet> {
        if (entries.isEmpty()) return emptyList()
        return entries
            .groupBy { it.highlight.bookId }
            .map { (bookId, list) ->
                val title = list.firstNotNullOfOrNull { it.bookTitle.trim().takeIf(String::isNotEmpty) }
                    ?: "未命名书籍"
                NoteHubBookFacet(
                    bookId = bookId,
                    bookTitle = title,
                    count = list.size,
                    latestCreatedAt = list.maxOf { it.highlight.createdAt }
                )
            }
            .sortedWith(
                compareByDescending<NoteHubBookFacet> { it.count }
                    .thenByDescending { it.latestCreatedAt }
                    .thenBy { it.bookTitle }
            )
    }

    fun extractColorFacets(entries: List<NoteHubEntry>): List<String> {
        if (entries.isEmpty()) return emptyList()
        val seen = LinkedHashSet<String>()
        entries.forEach { entry ->
            normalizeColorHex(entry.highlight.colorHex)?.let { seen.add(it) }
        }
        return seen.toList()
    }

    fun filterAndGroup(
        entries: List<NoteHubEntry>,
        filter: NoteHubFilter = NoteHubFilter()
    ): NoteHubFilterResult {
        if (entries.isEmpty()) {
            return NoteHubFilterResult(
                entries = emptyList(),
                groupedByBook = emptyList(),
                totalCount = 0,
                withNoteCount = 0,
                bookCount = 0
            )
        }

        val targetBookId = filter.bookId?.trim()?.takeIf { it.isNotEmpty() }
        val targetColor = normalizeColorHex(filter.colorHex)
        val tokens = filter.query
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .map { it.lowercase(Locale.ROOT) }

        val filtered = entries
            .asSequence()
            .filter { entry ->
                val hl = entry.highlight
                if (targetBookId != null && hl.bookId != targetBookId) return@filter false
                if (filter.onlyWithNote && hl.note.isBlank()) return@filter false
                if (targetColor != null && normalizeColorHex(hl.colorHex) != targetColor) return@filter false
                if (tokens.isNotEmpty()) {
                    val textLower = hl.selectedText.lowercase(Locale.ROOT)
                    val noteLower = hl.note.lowercase(Locale.ROOT)
                    val titleLower = entry.bookTitle.lowercase(Locale.ROOT)
                    val authorLower = entry.bookAuthor.lowercase(Locale.ROOT)
                    val chapterLower = hl.chapterTitle.lowercase(Locale.ROOT)
                    val allMatched = tokens.all { token ->
                        textLower.contains(token) ||
                            noteLower.contains(token) ||
                            titleLower.contains(token) ||
                            authorLower.contains(token) ||
                            chapterLower.contains(token)
                    }
                    if (!allMatched) return@filter false
                }
                true
            }
            .sortedWith(
                compareByDescending<NoteHubEntry> { it.highlight.createdAt }
                    .thenByDescending { it.highlight.id }
            )
            .toList()

        val grouped = filtered
            .groupBy { it.highlight.bookId }
            .map { (bookId, list) ->
                val title = list.firstNotNullOfOrNull { it.bookTitle.trim().takeIf(String::isNotEmpty) }
                    ?: "未命名书籍"
                val author = list.firstNotNullOfOrNull { it.bookAuthor.trim().takeIf(String::isNotEmpty) }
                    .orEmpty()
                NoteHubBookGroup(
                    bookId = bookId,
                    bookTitle = title,
                    bookAuthor = author,
                    entries = list
                )
            }

        return NoteHubFilterResult(
            entries = filtered,
            groupedByBook = grouped,
            totalCount = filtered.size,
            withNoteCount = filtered.count { it.highlight.note.isNotBlank() },
            bookCount = grouped.size
        )
    }

    fun exportMultiBookMarkdown(
        entries: List<NoteHubEntry>,
        exportedAtMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val formattedNow = Instant.ofEpochMilli(exportedAtMs).atZone(zoneId).format(dateFormatter)
        val grouped = entries
            .sortedWith(
                compareByDescending<NoteHubEntry> { it.highlight.createdAt }
                    .thenByDescending { it.highlight.id }
            )
            .groupBy { it.highlight.bookId }
        val notesCount = entries.count { it.highlight.note.isNotBlank() }

        val sb = StringBuilder()
        sb.appendLine("---")
        sb.appendLine("title: \"LuminaRead 全书笔记与金句合集\"")
        sb.appendLine("exported_at: \"$formattedNow\"")
        sb.appendLine("books_count: ${grouped.size}")
        sb.appendLine("highlights_count: ${entries.size}")
        sb.appendLine("notes_count: $notesCount")
        sb.appendLine("tags: [LuminaRead, 读书笔记, 金句摘录]")
        sb.appendLine("---")
        sb.appendLine()
        sb.appendLine("# LuminaRead 全书笔记与金句合集")
        sb.appendLine()
        sb.appendLine("- 导出时间：$formattedNow")
        sb.appendLine("- 涵盖书籍：${grouped.size} 本 · 书摘金句：${entries.size} 条 · 含批注：$notesCount 条")
        sb.appendLine()

        if (entries.isEmpty()) {
            sb.appendLine("> 暂无可导出的书摘与批注。")
            return sb.toString().trimEnd() + "\n"
        }

        grouped.values.forEach { bookEntries ->
            val bookTitle = bookEntries.firstNotNullOfOrNull { it.bookTitle.trim().takeIf(String::isNotEmpty) }
                ?: "未命名书籍"
            val bookAuthor = bookEntries.firstNotNullOfOrNull { it.bookAuthor.trim().takeIf(String::isNotEmpty) }
                .orEmpty()

            sb.appendLine("## 《$bookTitle》")
            sb.appendLine()
            if (bookAuthor.isNotEmpty()) {
                sb.appendLine("- 作者：$bookAuthor")
            }
            sb.appendLine("- 收录：${bookEntries.size} 条")
            sb.appendLine()

            val orderedInBook = bookEntries.sortedWith(
                compareBy<NoteHubEntry> { it.highlight.chapterIndex }
                    .thenBy { it.highlight.startOffset }
                    .thenBy { it.highlight.createdAt }
            )
            val chapters = orderedInBook.groupBy { it.highlight.chapterIndex }
            chapters.values.forEach { chapterEntries ->
                val firstHl = chapterEntries.first().highlight
                val chapterTitle = firstHl.chapterTitle.trim()
                    .ifBlank { "第 ${firstHl.chapterIndex + 1} 章" }
                sb.appendLine("### $chapterTitle")
                sb.appendLine()
                chapterEntries.forEach { entry ->
                    val hl = entry.highlight
                    val quoteLines = hl.selectedText.trim().lines()
                    if (quoteLines.isNotEmpty() && quoteLines.any { it.isNotBlank() }) {
                        quoteLines.forEach { line ->
                            sb.appendLine("> $line")
                        }
                    }
                    val note = hl.note.trim()
                    if (note.isNotEmpty()) {
                        sb.appendLine()
                        sb.appendLine("**批注**：$note")
                    }
                    val createdStr = Instant.ofEpochMilli(hl.createdAt).atZone(zoneId).format(dateFormatter)
                    sb.appendLine()
                    sb.appendLine("*记录于 $createdStr*")
                    sb.appendLine()
                    sb.appendLine("---")
                    sb.appendLine()
                }
            }
        }

        return sb.toString().trimEnd() + "\n"
    }

    fun formatSingleEntryShareText(entry: NoteHubEntry): String {
        val hl = entry.highlight
        val title = entry.bookTitle.trim().ifBlank { "未命名书籍" }
        val chapter = hl.chapterTitle.trim().ifBlank { "第 ${hl.chapterIndex + 1} 章" }
        return buildString {
            append("“")
            append(hl.selectedText.trim())
            append("”")
            val note = hl.note.trim()
            if (note.isNotEmpty()) {
                append("\n\n批注：")
                append(note)
            }
            append("\n——《")
            append(title)
            append("》")
            if (entry.bookAuthor.isNotBlank()) {
                append(" · ")
                append(entry.bookAuthor.trim())
            }
            append(" · ")
            append(chapter)
        }
    }
}
