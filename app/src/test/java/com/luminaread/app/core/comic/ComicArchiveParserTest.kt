package com.luminaread.app.core.comic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComicArchiveParserTest {

    @Test
    fun `natural order comparator sorts chapter and page numbers naturally`() {
        val raw = listOf("第10话", "第2话", "第1话", "page_12.jpg", "page_2.jpg", "page_1.jpg")
        val sorted = raw.sortedWith(ComicArchiveParser.naturalOrderComparator)
        assertEquals(
            listOf("page_1.jpg", "page_2.jpg", "page_12.jpg", "第1话", "第2话", "第10话"),
            sorted
        )
    }

    @Test
    fun `extractComicImageUrls parses img lazy attrs plain urls and skips placeholders`() {
        val html = """
            <div>
              <img data-original="https://img.example.com/ch1/001.jpg" src="/loading.gif" />
              <img data-src="//img.example.com/ch1/002.webp" />
              <img src="/ch1/003.png" />
              <img src="data:image/gif;base64,R0lGODlhAQABAIAAAP///wAAACH5BAEAAAAALAAAAAABAAEAAAICRAEAOw==" />
            </div>
        """.trimIndent()
        val urls = ComicArchiveParser.extractComicImageUrls(html, "https://comic.example.com/read/1")
        assertEquals(
            listOf(
                "https://img.example.com/ch1/001.jpg",
                "https://img.example.com/ch1/002.webp",
                "https://comic.example.com/ch1/003.png"
            ),
            urls
        )

        val plainLines = """
            https://cdn.example.com/a/1.jpg,{"Referer":"https://comic.example.com"}
            https://cdn.example.com/a/2.png
        """.trimIndent()
        val plainUrls = ComicArchiveParser.extractComicImageUrls(plainLines, "https://comic.example.com")
        assertEquals(
            listOf("https://cdn.example.com/a/1.jpg", "https://cdn.example.com/a/2.png"),
            plainUrls
        )
    }

    @Test
    fun `groupIntoSpreads keeps wide spreads solo and pairs portrait pages on tablets`() {
        val pages = listOf(
            ComicPageImage(0, "p0.jpg", width = 800, height = 1200),
            ComicPageImage(1, "p1.jpg", width = 800, height = 1200),
            ComicPageImage(2, "p2_wide.jpg", width = 1600, height = 1000),
            ComicPageImage(3, "p3.jpg", width = 800, height = 1200),
            ComicPageImage(4, "p4.jpg", width = 800, height = 1200)
        )

        val tabletSpreads = ComicArchiveParser.groupIntoSpreads(pages, isWideLandscape = true, doublePageEnabled = true)
        assertEquals(3, tabletSpreads.size)
        assertTrue(tabletSpreads[0].isDouble)
        assertEquals(0, tabletSpreads[0].primaryPage.index)
        assertEquals(1, tabletSpreads[0].secondaryPage?.index)
        assertFalse(tabletSpreads[1].isDouble)
        assertEquals(2, tabletSpreads[1].primaryPage.index)
        assertTrue(tabletSpreads[2].isDouble)
        assertEquals(3, tabletSpreads[2].primaryPage.index)
        assertEquals(4, tabletSpreads[2].secondaryPage?.index)

        val phoneSpreads = ComicArchiveParser.groupIntoSpreads(pages, isWideLandscape = false, doublePageEnabled = true)
        assertEquals(5, phoneSpreads.size)
        assertTrue(phoneSpreads.all { !it.isDouble })
    }

    @Test
    fun `comic archive extension detector recognizes cbz and zip only`() {
        assertTrue(ComicArchiveParser.isComicFileName("海贼王.cbz"))
        assertTrue(ComicArchiveParser.isComicFileName("one_piece.ZIP"))
        assertFalse(ComicArchiveParser.isComicFileName("剑来.epub"))
        assertFalse(ComicArchiveParser.isComicFileName("novel.txt"))
    }
}
