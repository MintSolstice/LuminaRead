package com.luminaread.app.core.reader

import com.luminaread.app.data.db.BookmarkEntity
import com.luminaread.app.data.db.HighlightEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class NotesMarkdownExporterTest {

    @Test
    fun `exportBookNotesToMarkdown outputs Obsidian frontmatter, grouped chapters, notes, and bookmarks`() {
        val ts = Instant.parse("2026-12-21T06:00:00Z").toEpochMilli()
        val highlights = listOf(
            HighlightEntity(
                id = 1L,
                bookId = "b1",
                chapterIndex = 2,
                chapterTitle = "第三章 惊蛰",
                startOffset = 100,
                endOffset = 120,
                selectedText = "天地不仁，以万物为刍狗。",
                note = "AI 伴读：这句在后续伏笔里呼应了主角的道心选择。"
            ),
            HighlightEntity(
                id = 2L,
                bookId = "b1",
                chapterIndex = 0,
                chapterTitle = "第一章 泥瓶巷",
                startOffset = 20,
                endOffset = 32,
                selectedText = "少年抬头望天。\n雨落了下来。",
                note = ""
            )
        )
        val bookmarks = listOf(
            BookmarkEntity(
                id = 10L,
                bookId = "b1",
                chapterIndex = 5,
                chapterTitle = "第六章 远行",
                charOffset = 420,
                snippet = "背起竹箱走出小镇"
            )
        )

        val md = NotesMarkdownExporter.exportBookNotesToMarkdown(
            bookTitle = "剑来",
            author = "烽火戏诸侯",
            highlights = highlights,
            bookmarks = bookmarks,
            exportedAtMs = ts,
            zoneId = ZoneOffset.UTC
        )

        assertTrue(md.startsWith("---\n"))
        assertTrue(md.contains("title: \"剑来\""))
        assertTrue(md.contains("author: \"烽火戏诸侯\""))
        assertTrue(md.contains("highlights_count: 2"))
        assertTrue(md.contains("bookmarks_count: 1"))
        // Sorted by chapterIndex ascending: chapter 0 before chapter 2
        val idxCh1 = md.indexOf("## 第一章 泥瓶巷")
        val idxCh3 = md.indexOf("## 第三章 惊蛰")
        assertTrue(idxCh1 in 0 until idxCh3)
        assertTrue(md.contains("> 少年抬头望天。\n> 雨落了下来。"))
        assertTrue(md.contains("AI 伴读：这句在后续伏笔里呼应了主角的道心选择。"))
        assertTrue(md.contains("## 书签"))
        assertTrue(md.contains("**第六章 远行**：背起竹箱走出小镇"))
    }

    @Test
    fun `sanitizeFileName removes illegal filesystem characters`() {
        assertEquals("剑来_番外-笔记.md", NotesMarkdownExporter.sanitizeFileName("剑来/番外:*?\"<>|"))
        assertEquals("LuminaRead-笔记.md", NotesMarkdownExporter.sanitizeFileName("   "))
    }
}
