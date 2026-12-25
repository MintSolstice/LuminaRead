package com.luminaread.app.core.reader

import com.luminaread.app.core.model.TocItem
import com.luminaread.app.data.db.BookmarkEntity
import com.luminaread.app.data.db.HighlightEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingEtaCalculatorTest {

    @Test
    fun emptyChapterAndClampedReadingSpeedBoundaries() {
        // 空章返回空文案，避免界面展示无意义 ETA
        val empty = ReadingEtaCalculator.calculateChapterEta(
            chapterTotalChars = 0,
            currentCharOffset = 0,
            charsPerMinute = null
        )
        assertEquals(0, empty.remainingChars)
        assertEquals(0, empty.remainingMinutes)
        assertEquals(ReadingEtaCalculator.DEFAULT_CHARS_PER_MINUTE, empty.effectiveCharsPerMinute)
        assertEquals("", empty.displayText)

        // 读速上下界钳制 [150..1200]
        assertEquals(150, ReadingEtaCalculator.resolveReadingSpeed(40))
        assertEquals(1200, ReadingEtaCalculator.resolveReadingSpeed(5000))
        assertEquals(420, ReadingEtaCalculator.resolveReadingSpeed(null))
        assertEquals(420, ReadingEtaCalculator.resolveReadingSpeed(0))
        assertEquals(520, ReadingEtaCalculator.resolveReadingSpeed(520))
    }

    @Test
    fun chapterEtaFormattingForNormalLastPageAndLongChapter() {
        // 420 字/分下剩 1680 字 => 本章剩约 4 分钟
        val mid = ReadingEtaCalculator.calculateChapterEta(
            chapterTotalChars = 3000,
            currentCharOffset = 1320,
            charsPerMinute = 420
        )
        assertEquals(1680, mid.remainingChars)
        assertEquals(4, mid.remainingMinutes)
        assertEquals("本章剩约 4 分钟", mid.displayText)

        // 剩余不足 1 分钟 => 本章剩 < 1 分钟
        val nearEnd = ReadingEtaCalculator.calculateChapterEta(
            chapterTotalChars = 3000,
            currentCharOffset = 2850,
            charsPerMinute = 420
        )
        assertEquals(150, nearEnd.remainingChars)
        assertEquals(0, nearEnd.remainingMinutes)
        assertEquals("本章剩 < 1 分钟", nearEnd.displayText)

        // 末页保护（即使偏移在本页起始且余约 1.1 分钟，也展示 < 1 分钟避免焦虑）
        val lastPage = ReadingEtaCalculator.calculateChapterEta(
            chapterTotalChars = 2000,
            currentCharOffset = 1550,
            charsPerMinute = 420,
            currentPageIndex = 9,
            totalPagesInChapter = 10
        )
        assertEquals("本章剩 < 1 分钟", lastPage.displayText)

        // 偏移越界超过本章总字数时安全归零
        val overflow = ReadingEtaCalculator.calculateChapterEta(
            chapterTotalChars = 1000,
            currentCharOffset = 1500,
            charsPerMinute = 420
        )
        assertEquals(0, overflow.remainingChars)
        assertEquals("本章剩 < 1 分钟", overflow.displayText)

        // 超过 1 小时格式化
        val longCh = ReadingEtaCalculator.calculateChapterEta(
            chapterTotalChars = 36_000,
            currentCharOffset = 0,
            charsPerMinute = 400
        )
        assertEquals(90, longCh.remainingMinutes)
        assertEquals("本章剩约 1 小时 30 分", longCh.displayText)
    }

    @Test
    fun chapterAnnotationCountsAggregationAndTocFiltering() {
        val bookmarks = listOf(
            BookmarkEntity(id = 1, bookId = "b1", chapterIndex = 1, chapterTitle = "Ch2", charOffset = 10, snippet = "a"),
            BookmarkEntity(id = 2, bookId = "b1", chapterIndex = 1, chapterTitle = "Ch2", charOffset = 90, snippet = "b"),
            BookmarkEntity(id = 3, bookId = "b1", chapterIndex = 4, chapterTitle = "Ch5", charOffset = 20, snippet = "c")
        )
        val highlights = listOf(
            HighlightEntity(id = 1, bookId = "b1", chapterIndex = 1, chapterTitle = "Ch2", startOffset = 5, endOffset = 15, selectedText = "x", note = "n1"),
            HighlightEntity(id = 2, bookId = "b1", chapterIndex = 2, chapterTitle = "Ch3", startOffset = 20, endOffset = 40, selectedText = "y", note = "")
        )

        val counts = ReadingEtaCalculator.buildChapterAnnotationCounts(bookmarks, highlights)
        assertEquals(3, counts.size)
        assertEquals(2, counts[1]?.bookmarkCount)
        assertEquals(1, counts[1]?.highlightCount)
        assertEquals(3, counts[1]?.totalCount)
        assertEquals(0, counts[2]?.bookmarkCount)
        assertEquals(1, counts[2]?.highlightCount)
        assertEquals(1, counts[4]?.bookmarkCount)
        assertNull(counts[0])
        assertNull(counts[3])

        // 嵌套多级目录树按「仅看有笔记章节」过滤
        val toc = listOf(
            TocItem(
                title = "第一卷",
                href = "v1",
                chapterIndex = 0,
                children = listOf(
                    TocItem(title = "第一章", href = "c0", chapterIndex = 0),
                    TocItem(title = "第二章", href = "c1", chapterIndex = 1),
                    TocItem(title = "第三章", href = "c2", chapterIndex = 2)
                )
            ),
            TocItem(
                title = "第二卷（无笔记）",
                href = "v2",
                chapterIndex = 3,
                children = listOf(
                    TocItem(title = "第四章", href = "c3", chapterIndex = 3)
                )
            ),
            TocItem(title = "第五章", href = "c4", chapterIndex = 4)
        )

        val filtered = ReadingEtaCalculator.filterTocByAnnotations(toc, counts)
        assertEquals(2, filtered.size)
        assertEquals("第一卷", filtered[0].title)
        assertEquals(listOf(1, 2), filtered[0].children.map { it.chapterIndex })
        assertEquals("第五章", filtered[1].title)
        assertEquals(4, filtered[1].chapterIndex)

        // 空笔记映射过滤结果为空
        assertTrue(ReadingEtaCalculator.filterTocByAnnotations(toc, emptyMap()).isEmpty())
    }
}
