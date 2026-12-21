package com.luminaread.app.core.reader

import com.github.liuyueyi.quick.transfer.ChineseUtils
import com.luminaread.app.core.model.ChapterBlock
import com.luminaread.app.core.model.ChapterContent
import com.luminaread.app.data.prefs.ChineseConvertMode

/**
 * 繁简中文转换辅助器（基于 `quick-chinese-transfer`）。
 * 当模式为 [ChineseConvertMode.NONE] 时零开销直返原引用。
 */
object ChineseConverter {

    fun convert(text: String, mode: ChineseConvertMode): String {
        if (mode == ChineseConvertMode.NONE || text.isEmpty()) return text
        return runCatching {
            when (mode) {
                ChineseConvertMode.NONE -> text
                ChineseConvertMode.TO_SIMPLIFIED -> ChineseUtils.t2s(text)
                ChineseConvertMode.TO_TRADITIONAL -> ChineseUtils.s2t(text)
            }
        }.getOrDefault(text)
    }

    fun convertChapter(chapter: ChapterContent, mode: ChineseConvertMode): ChapterContent {
        if (mode == ChineseConvertMode.NONE) return chapter
        val convertedBlocks = chapter.blocks.map { block ->
            when (block) {
                is ChapterBlock.Paragraph -> block.copy(text = convert(block.text, mode))
                is ChapterBlock.Heading -> block.copy(text = convert(block.text, mode))
                is ChapterBlock.BlockQuote -> block.copy(
                    text = convert(block.text, mode),
                    attribution = block.attribution?.let { convert(it, mode) }
                )
                is ChapterBlock.ListItem -> block.copy(text = convert(block.text, mode))
                is ChapterBlock.FootnoteBlock -> block.copy(text = convert(block.text, mode))
                is ChapterBlock.ImageBlock -> block.copy(
                    alt = block.alt?.let { convert(it, mode) },
                    caption = block.caption?.let { convert(it, mode) }
                )
                is ChapterBlock.CodeBlock -> block
                is ChapterBlock.Divider -> block
            }
        }
        val convertedPlain = convert(chapter.plainText, mode)
        return chapter.copy(
            title = convert(chapter.title, mode),
            blocks = convertedBlocks,
            plainText = convertedPlain,
            charCount = convertedPlain.length
        )
    }
}
