package com.luminaread.app.core.reader

import com.luminaread.app.data.db.HighlightEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class NotesHubAggregatorTest {

    private val t1 = Instant.parse("2026-12-20T08:00:00Z").toEpochMilli()
    private val t2 = Instant.parse("2026-12-21T09:30:00Z").toEpochMilli()
    private val t3 = Instant.parse("2026-12-22T14:15:00Z").toEpochMilli()
    private val t4 = Instant.parse("2026-12-23T21:45:00Z").toEpochMilli()

    private fun sampleEntries(): List<NoteHubEntry> = listOf(
        NoteHubEntry(
            highlight = HighlightEntity(
                id = 1L,
                bookId = "book_jianlai",
                chapterIndex = 4,
                chapterTitle = "第五章 远游",
                startOffset = 220,
                endOffset = 250,
                selectedText = "遇事不决，可问春风。",
                note = "AI 伴读：这一句为后文少年问道埋下心境伏笔。",
                colorHex = "#F5D76E",
                createdAt = t2,
                updatedAt = t2
            ),
            bookTitle = "剑来",
            bookAuthor = "烽火戏诸侯"
        ),
        NoteHubEntry(
            highlight = HighlightEntity(
                id = 2L,
                bookId = "book_jianlai",
                chapterIndex = 0,
                chapterTitle = "第一章 惊蛰",
                startOffset = 30,
                endOffset = 60,
                selectedText = "泥瓶巷少年抬头望天。\n细雨无声。",
                note = "",
                colorHex = "#8FC9A3",
                createdAt = t4,
                updatedAt = t4
            ),
            bookTitle = "剑来",
            bookAuthor = "烽火戏诸侯"
        ),
        NoteHubEntry(
            highlight = HighlightEntity(
                id = 3L,
                bookId = "book_santi",
                chapterIndex = 2,
                chapterTitle = "第三章 射手与农场主",
                startOffset = 88,
                endOffset = 124,
                selectedText = "给岁月以文明，而不是给文明以岁月。",
                note = "大刘最经典的文明观金句，呼应黑暗森林法则。",
                colorHex = "#8fb8de",
                createdAt = t3,
                updatedAt = t3
            ),
            bookTitle = "三体",
            bookAuthor = "刘慈欣"
        ),
        NoteHubEntry(
            highlight = HighlightEntity(
                id = 4L,
                bookId = "book_dune",
                chapterIndex = 1,
                chapterTitle = "Chapter 2 Arrakis",
                startOffset = 15,
                endOffset = 52,
                selectedText = "Fear is the mind-killer.",
                note = "Litany against fear",
                colorHex = "#E6A5A5",
                createdAt = t1,
                updatedAt = t1
            ),
            bookTitle = "Dune",
            bookAuthor = "Frank Herbert"
        )
    )

    @Test
    fun `filterAndGroup handles empty list safely`() {
        val res = NotesHubAggregator.filterAndGroup(emptyList(), NoteHubFilter(query = "春风"))
        assertTrue(res.entries.isEmpty())
        assertTrue(res.groupedByBook.isEmpty())
        assertEquals(0, res.totalCount)
        assertEquals(0, res.withNoteCount)
        assertEquals(0, res.bookCount)
        assertTrue(NotesHubAggregator.extractBookFacets(emptyList()).isEmpty())
        assertTrue(NotesHubAggregator.extractColorFacets(emptyList()).isEmpty())
    }

    @Test
    fun `filterAndGroup sorts timeline descending and matches quote, note, book title, author, and multi-token queries`() {
        val entries = sampleEntries()

        // Default no filter -> sorted by createdAt DESC: id 2 (t4), id 3 (t3), id 1 (t2), id 4 (t1)
        val all = NotesHubAggregator.filterAndGroup(entries)
        assertEquals(listOf(2L, 3L, 1L, 4L), all.entries.map { it.highlight.id })
        assertEquals(4, all.totalCount)
        assertEquals(3, all.withNoteCount)
        assertEquals(3, all.bookCount)

        // Match by selectedText
        val byQuote = NotesHubAggregator.filterAndGroup(entries, NoteHubFilter(query = "春风"))
        assertEquals(listOf(1L), byQuote.entries.map { it.highlight.id })

        // Match by note content
        val byNote = NotesHubAggregator.filterAndGroup(entries, NoteHubFilter(query = "黑暗森林"))
        assertEquals(listOf(3L), byNote.entries.map { it.highlight.id })

        // Match by book title
        val byBookTitle = NotesHubAggregator.filterAndGroup(entries, NoteHubFilter(query = "剑来"))
        assertEquals(listOf(2L, 1L), byBookTitle.entries.map { it.highlight.id })

        // Match by author (case-insensitive)
        val byAuthor = NotesHubAggregator.filterAndGroup(entries, NoteHubFilter(query = "frank herbert"))
        assertEquals(listOf(4L), byAuthor.entries.map { it.highlight.id })

        // Multi-token cross-field query (book title + note keyword)
        val multiToken = NotesHubAggregator.filterAndGroup(entries, NoteHubFilter(query = "剑来 伏笔"))
        assertEquals(listOf(1L), multiToken.entries.map { it.highlight.id })
    }

    @Test
    fun `filterAndGroup supports combined bookId, colorHex normalization, and onlyWithNote filters`() {
        val entries = sampleEntries()

        // Book + onlyWithNote
        val jianlaiWithNote = NotesHubAggregator.filterAndGroup(
            entries,
            NoteHubFilter(bookId = "book_jianlai", onlyWithNote = true)
        )
        assertEquals(listOf(1L), jianlaiWithNote.entries.map { it.highlight.id })
        assertEquals(1, jianlaiWithNote.withNoteCount)

        // Color normalization: lowercase / missing '#' should match #8fb8de
        val blueNoHash = NotesHubAggregator.filterAndGroup(
            entries,
            NoteHubFilter(colorHex = "8FB8DE")
        )
        assertEquals(listOf(3L), blueNoHash.entries.map { it.highlight.id })

        // Combined all filters -> match
        val comboHit = NotesHubAggregator.filterAndGroup(
            entries,
            NoteHubFilter(
                query = "文明",
                bookId = "book_santi",
                colorHex = "#8FB8DE",
                onlyWithNote = true
            )
        )
        assertEquals(listOf(3L), comboHit.entries.map { it.highlight.id })

        // Combined conflict -> empty
        val comboMiss = NotesHubAggregator.filterAndGroup(
            entries,
            NoteHubFilter(
                query = "春风",
                bookId = "book_santi",
                onlyWithNote = true
            )
        )
        assertTrue(comboMiss.entries.isEmpty())
        assertEquals(0, comboMiss.bookCount)
    }

    @Test
    fun `extractBookFacets orders books by highlight count descending`() {
        val facets = NotesHubAggregator.extractBookFacets(sampleEntries())
        assertEquals(3, facets.size)
        assertEquals("book_jianlai", facets[0].bookId)
        assertEquals(2, facets[0].count)
        assertEquals("book_santi", facets[1].bookId)
        assertEquals("book_dune", facets[2].bookId)
    }

    @Test
    fun `exportMultiBookMarkdown outputs Obsidian and Notion compatible multi-book structure`() {
        val exportedAt = Instant.parse("2026-12-24T12:00:00Z").toEpochMilli()
        val md = NotesHubAggregator.exportMultiBookMarkdown(
            entries = sampleEntries(),
            exportedAtMs = exportedAt,
            zoneId = ZoneOffset.UTC
        )

        assertTrue(md.startsWith("---\n"))
        assertTrue(md.contains("books_count: 3"))
        assertTrue(md.contains("highlights_count: 4"))
        assertTrue(md.contains("notes_count: 3"))
        assertTrue(md.contains("exported_at: \"2026-12-24 12:00\""))
        assertTrue(md.contains("# LuminaRead 全书笔记与金句合集"))
        assertTrue(md.contains("## 《剑来》"))
        assertTrue(md.contains("## 《三体》"))
        assertTrue(md.contains("## 《Dune》"))

        // Within 《剑来》, chapter 0 (第一章 惊蛰) must appear before chapter 4 (第五章 远游)
        val ch1Idx = md.indexOf("### 第一章 惊蛰")
        val ch5Idx = md.indexOf("### 第五章 远游")
        assertTrue("Expected ch1 ($ch1Idx) before ch5 ($ch5Idx)", ch1Idx in 0 until ch5Idx)

        // Multiline blockquote & note & timestamp checks
        assertTrue(md.contains("> 泥瓶巷少年抬头望天。\n> 细雨无声。"))
        assertTrue(md.contains("**批注**：AI 伴读：这一句为后文少年问道埋下心境伏笔。"))
        assertTrue(md.contains("*记录于 2026-12-21 09:30*"))
        assertTrue(md.endsWith("\n"))
    }

    @Test
    fun `exportMultiBookMarkdown handles empty list gracefully`() {
        val exportedAt = Instant.parse("2026-12-24T12:00:00Z").toEpochMilli()
        val md = NotesHubAggregator.exportMultiBookMarkdown(
            entries = emptyList(),
            exportedAtMs = exportedAt,
            zoneId = ZoneOffset.UTC
        )
        assertTrue(md.contains("books_count: 0"))
        assertTrue(md.contains("highlights_count: 0"))
        assertTrue(md.contains("暂无可导出的书摘与批注"))
    }

    @Test
    fun `formatSingleEntryShareText includes quote, optional note, book title, author, and chapter`() {
        val entries = sampleEntries()
        val withNote = NotesHubAggregator.formatSingleEntryShareText(entries[0])
        assertTrue(withNote.contains("“遇事不决，可问春风。”"))
        assertTrue(withNote.contains("批注：AI 伴读：这一句为后文少年问道埋下心境伏笔。"))
        assertTrue(withNote.contains("——《剑来》 · 烽火戏诸侯 · 第五章 远游"))

        val withoutNote = NotesHubAggregator.formatSingleEntryShareText(entries[1])
        assertTrue(withoutNote.contains("“泥瓶巷少年抬头望天。\n细雨无声。”"))
        assertTrue(!withoutNote.contains("批注："))
    }
}
