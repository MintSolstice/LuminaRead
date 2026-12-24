package com.luminaread.app.core.model

import kotlinx.serialization.Serializable

@Serializable
data class PageModel(
    val pageIndex: Int,
    val chapterIndex: Int,
    val chapterTitle: String,
    val startCharOffset: Int,
    val endCharOffset: Int,
    val columns: List<PageColumn>,
    val isDualColumn: Boolean = columns.size > 1,
    val progressInChapter: Float = 0f,
    val progressInBook: Float = 0f,
    val footnotePreviews: List<FootnotePreview> = emptyList()
)

@Serializable
data class PageColumn(
    val columnIndex: Int,
    val elements: List<PageElement>,
    val widthPx: Int,
    val heightPx: Int
)

@Serializable
sealed interface PageElement {
    val blockIndex: Int
    val topPx: Float
    val heightPx: Float

    @Serializable
    data class TextRun(
        override val blockIndex: Int,
        val text: String,
        val spans: List<StyledSpan> = emptyList(),
        override val topPx: Float,
        override val heightPx: Float,
        val charOffsetInChapter: Int,
        val isHeading: Boolean = false,
        val headingLevel: Int = 0,
        val isQuote: Boolean = false,
        val isCode: Boolean = false,
        val align: BlockAlign = BlockAlign.JUSTIFY,
        val indentPx: Float = 0f,
        val fontSizeScale: Float = 1f,
        val isContinuedAtEnd: Boolean = false,
        val isChapterOpeningHeading: Boolean = false
    ) : PageElement

    @Serializable
    data class ImageElement(
        override val blockIndex: Int,
        val path: String,
        val alt: String? = null,
        val caption: String? = null,
        override val topPx: Float,
        val widthPx: Float,
        override val heightPx: Float,
        val isCover: Boolean = false
    ) : PageElement

    @Serializable
    data class DividerElement(
        override val blockIndex: Int,
        override val topPx: Float,
        override val heightPx: Float,
        val style: String = "line"
    ) : PageElement

    @Serializable
    data class SpacerElement(
        override val blockIndex: Int = -1,
        override val topPx: Float,
        override val heightPx: Float
    ) : PageElement
}

@Serializable
data class FootnotePreview(
    val id: String,
    val label: String,
    val text: String
)

@Serializable
data class TextSelectionRange(
    val chapterIndex: Int,
    val startOffset: Int,
    val endOffset: Int,
    val selectedText: String
)

@Serializable
data class ReadingPosition(
    val bookId: String,
    val chapterIndex: Int,
    val charOffset: Int,
    val overallProgress: Float,
    val updatedAt: Long = System.currentTimeMillis()
)
