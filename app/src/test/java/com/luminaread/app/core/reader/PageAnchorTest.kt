package com.luminaread.app.core.reader

import com.luminaread.app.core.model.ChapterBlock
import com.luminaread.app.core.model.ChapterContent
import com.luminaread.app.core.model.PageElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageAnchorTest {

    @Test
    fun charOffsetAnchorsSameSentenceAcrossTabletSplitScreenWidths() {
        val anchorSentence = "这是用于跨分屏宽度重排锚定验证的独特句子星河入梦。"
        val fillerParagraph = "微风拂过湖面，泛起层层涟漪，远山如黛，云雾缭绕在青峰之间，书页在指尖轻盈翻动。"
        val blocks = mutableListOf<ChapterBlock>()
        val plain = StringBuilder()

        blocks.add(ChapterBlock.Heading(1, "第三章 静夜听雨"))
        plain.append("第三章 静夜听雨\n")

        repeat(18) {
            blocks.add(ChapterBlock.Paragraph(fillerParagraph))
            plain.append(fillerParagraph).append('\n')
        }
        val anchorOffset = plain.length
        blocks.add(ChapterBlock.Paragraph(anchorSentence))
        plain.append(anchorSentence).append('\n')

        repeat(24) {
            blocks.add(ChapterBlock.Paragraph(fillerParagraph))
            plain.append(fillerParagraph).append('\n')
        }

        val chapter = ChapterContent(
            chapterIndex = 2,
            title = "第三章 静夜听雨",
            blocks = blocks,
            plainText = plain.toString().trimEnd('\n')
        )

        // 1. 1000dp 全屏双栏
        val pages1000 = PageLayoutEngine.paginateBlocksPure(
            chapter = chapter,
            viewportWidthDp = 1000f,
            viewportHeightDp = 640f,
            preferDoubleColumn = true
        )
        assertTrue("1000dp 宽屏应启用双栏", pages1000.first().isDualColumn)

        // 2. 450dp 对半分屏（单栏净宽 < 240dp，应自动回退单栏）
        val pages450 = PageLayoutEngine.paginateBlocksPure(
            chapter = chapter,
            viewportWidthDp = 450f,
            viewportHeightDp = 640f,
            preferDoubleColumn = true
        )
        assertFalse("450dp 分屏应安全回退单栏", pages450.first().isDualColumn)

        // 3. 320dp 窄分屏
        val pages320 = PageLayoutEngine.paginateBlocksPure(
            chapter = chapter,
            viewportWidthDp = 320f,
            viewportHeightDp = 640f,
            preferDoubleColumn = true
        )
        assertFalse("320dp 窄分屏应为单栏", pages320.first().isDualColumn)
        assertTrue(pages320.size > pages450.size)
        assertTrue(pages450.size >= pages1000.size)

        // 验证三档宽度下，二分锚定始终精准命中包含同一句关键锚点的页
        val testSnippet = "星河入梦"
        listOf(
            "1000dp" to pages1000,
            "450dp" to pages450,
            "320dp" to pages320
        ).forEach { (label, pages) ->
            val targetIdx = PageLayoutEngine.findPageIndexForCharOffsetPure(pages, anchorOffset + 6)
            val page = pages[targetIdx]
            assertEquals("[$label] 不应跳章", 2, page.chapterIndex)
            val combinedText = page.columns
                .flatMap { it.elements }
                .filterIsInstance<PageElement.TextRun>()
                .joinToString("") { it.text }
            assertTrue("[$label] 锚定页 index=$targetIdx (${page.startCharOffset}..${page.endCharOffset}) 应包含锚定句关键词，实际文本长度=${combinedText.length}",
                combinedText.contains(testSnippet) || (anchorOffset in page.startCharOffset..page.endCharOffset)
            )
        }

        // 边界验证：0 与超大偏移不应越界
        assertEquals(0, PageLayoutEngine.findPageIndexForCharOffsetPure(pages450, 0))
        assertEquals(pages450.lastIndex, PageLayoutEngine.findPageIndexForCharOffsetPure(pages450, 999_999))
    }

    @Test
    fun expandToSentenceAndParagraphHandlesChineseEnglishAndBoundaries() {
        val sample = "　　第一句在这里。第二句包含“引文”！第三句?\n第二段开头在这里，还没有结束。"
        val midIdx = sample.indexOf("包含")
        val (sentS, sentE) = PageLayoutEngine.expandToSentenceRange(sample, midIdx, midIdx + 2)
        assertEquals("第二句包含“引文”！", sample.substring(sentS, sentE))

        val (paraS, paraE) = PageLayoutEngine.expandToParagraphRange(sample, midIdx, midIdx + 2)
        assertEquals("第一句在这里。第二句包含“引文”！第三句?", sample.substring(paraS, paraE))

        val engStart = sample.indexOf("第二段")
        val (p2S, p2E) = PageLayoutEngine.expandToParagraphRange(sample, engStart + 1, engStart + 3)
        assertEquals("第二段开头在这里，还没有结束。", sample.substring(p2S, p2E))

        val built = PageLayoutEngine.buildSelectionRange(3, sample, p2E, p2S)
        assertEquals(p2S, built?.startOffset)
        assertEquals(p2E, built?.endOffset)
    }
}
