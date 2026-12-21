package com.luminaread.app.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class BookOriginType {
    LOCAL_EPUB,
    LOCAL_TXT,
    ONLINE,
    LOCAL_COMIC,
    ONLINE_COMIC,
    WEB_ARTICLE
}

@Serializable
data class ParsedBook(
    val bookId: String,
    val title: String,
    val author: String = "",
    val language: String = "zh",
    val description: String = "",
    val publisher: String = "",
    val isbn: String = "",
    val coverPath: String? = null,
    val rootDir: String,
    val spine: List<ChapterMeta> = emptyList(),
    val toc: List<TocItem> = emptyList(),
    val totalCharCount: Long = 0L,
    val isVerticalDefault: Boolean = false,
    val originType: BookOriginType = BookOriginType.LOCAL_EPUB
)

@Serializable
data class ChapterMeta(
    val index: Int,
    val id: String,
    val title: String,
    val href: String,
    val filePath: String,
    val charCount: Int = 0,
    val wordCount: Int = 0,
    val mediaType: String = "application/xhtml+xml",
    val level: Int = 0
)

@Serializable
data class TocItem(
    val title: String,
    val href: String,
    val chapterIndex: Int,
    val anchor: String? = null,
    val level: Int = 0,
    val children: List<TocItem> = emptyList()
)

@Serializable
data class ChapterContent(
    val chapterIndex: Int,
    val title: String,
    val blocks: List<ChapterBlock>,
    val plainText: String,
    val charCount: Int = plainText.length
)

@Serializable
enum class BlockAlign {
    START,
    CENTER,
    END,
    JUSTIFY
}

@Serializable
enum class SpanType {
    BOLD,
    ITALIC,
    UNDERLINE,
    STRIKETHROUGH,
    SUPERSCRIPT,
    SUBSCRIPT,
    CODE,
    LINK,
    FOOTNOTE_REF,
    RUBY,
    COLOR,
    SMALL_CAPS,
    HIGHLIGHT,
    EMPHASIS_DOT
}

@Serializable
data class StyledSpan(
    val start: Int,
    val end: Int,
    val type: SpanType,
    val payload: String? = null
)

@Serializable
sealed interface ChapterBlock {
    @Serializable
    data class Paragraph(
        val text: String,
        val spans: List<StyledSpan> = emptyList(),
        val align: BlockAlign = BlockAlign.JUSTIFY,
        val isFirstInSection: Boolean = false,
        val indentEm: Float? = null,
        val marginTopEm: Float = 0f,
        val marginBottomEm: Float = 0f,
        val cssClass: String? = null
    ) : ChapterBlock

    @Serializable
    data class Heading(
        val level: Int,
        val text: String,
        val spans: List<StyledSpan> = emptyList(),
        val anchorId: String? = null
    ) : ChapterBlock

    @Serializable
    data class ImageBlock(
        val src: String,
        val resolvedPath: String? = null,
        val alt: String? = null,
        val caption: String? = null,
        val aspectRatio: Float? = null,
        val isFullBleed: Boolean = false,
        val isCover: Boolean = false
    ) : ChapterBlock

    @Serializable
    data class BlockQuote(
        val text: String,
        val spans: List<StyledSpan> = emptyList(),
        val attribution: String? = null
    ) : ChapterBlock

    @Serializable
    data class CodeBlock(
        val code: String,
        val language: String? = null
    ) : ChapterBlock

    @Serializable
    data class Divider(
        val style: String = "line"
    ) : ChapterBlock

    @Serializable
    data class ListItem(
        val marker: String,
        val text: String,
        val spans: List<StyledSpan> = emptyList(),
        val depth: Int = 0
    ) : ChapterBlock

    @Serializable
    data class FootnoteBlock(
        val id: String,
        val label: String,
        val text: String,
        val spans: List<StyledSpan> = emptyList()
    ) : ChapterBlock
}
