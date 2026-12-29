package com.luminaread.app.core.reader

import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.BackgroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.SubscriptSpan
import android.text.style.SuperscriptSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import android.util.LruCache
import com.luminaread.app.core.model.BlockAlign
import com.luminaread.app.core.model.ChapterBlock
import com.luminaread.app.core.model.ChapterContent
import com.luminaread.app.core.model.FootnotePreview
import com.luminaread.app.core.model.PageColumn
import com.luminaread.app.core.model.PageElement
import com.luminaread.app.core.model.PageModel
import com.luminaread.app.core.model.SpanType
import com.luminaread.app.core.model.StyledSpan
import com.luminaread.app.core.model.TextSelectionRange
import com.luminaread.app.data.prefs.ColumnMode
import com.luminaread.app.data.prefs.ReaderConfig
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class LayoutSpec(
    val widthPx: Int,
    val heightPx: Int,
    val density: Float,
    val scaledDensity: Float,
    val config: ReaderConfig,
    val typeface: Typeface?,
    val useDoubleColumn: Boolean,
    val textColor: Int,
    val secondaryColor: Int,
    val accentColor: Int,
    val backgroundColor: Int
) {
    val bodyTextSizePx: Float get() = config.fontSizeSp * scaledDensity
    val marginTopPx: Float get() = config.marginTopDp * density
    val marginBottomPx: Float get() = config.marginBottomDp * density
    val marginHorizontalPx: Float get() = config.marginHorizontalDp * density
    val columnGapPx: Float get() = config.columnGapDp * density
    val headerReservePx: Float get() = if (config.showHeader) 28f * density else 0f
    val footerReservePx: Float get() = if (config.showFooter) 28f * density else 0f

    val effectiveDoubleColumn: Boolean
        get() {
            if (!useDoubleColumn && config.columnMode != ColumnMode.DOUBLE) return false
            if (config.columnMode == ColumnMode.SINGLE) return false
            val availableWidth = widthPx - marginHorizontalPx * 2f - columnGapPx
            val perColDp = (availableWidth / 2f) / max(density, 0.5f)
            return perColDp >= MIN_SINGLE_COLUMN_WIDTH_DP
        }

    val columnWidthPx: Int
        get() {
            val contentW = (widthPx - marginHorizontalPx * 2f).coerceAtLeast(60f * density)
            return if (effectiveDoubleColumn) {
                ((contentW - columnGapPx) / 2f).roundToInt().coerceAtLeast(100)
            } else {
                contentW.roundToInt().coerceAtLeast(100)
            }
        }

    val contentTopPx: Float get() = marginTopPx + headerReservePx
    val contentHeightPx: Int
        get() = (heightPx - marginTopPx - marginBottomPx - headerReservePx - footerReservePx)
            .roundToInt()
            .coerceAtLeast(100)

    fun cacheKeySignature(): String = buildString {
        append(widthPx).append('x').append(heightPx)
        append('|').append(config.fontId).append('|').append(config.fontSizeSp)
        append('|').append(config.fontWeight).append('|').append(config.lineHeightMultiplier)
        append('|').append(config.paragraphSpacingEm).append('|').append(config.letterSpacingEm)
        append('|').append(config.firstLineIndentEm).append('|').append(config.marginTopDp)
        append('|').append(config.marginBottomDp).append('|').append(config.marginHorizontalDp)
        append('|').append(config.columnGapDp).append('|').append(config.justifyText)
        append('|').append(effectiveDoubleColumn).append('|').append(config.showHeader)
        append('|').append(config.showFooter)
        append('|').append(config.textPurifyEnabled).append('|').append(config.smartTypesettingEnabled)
        append('|').append(config.textLayoutPreset.name)
        append('|').append(config.chineseMicroTypographyEnabled)
        append('|').append(config.chapterTitleStyle.name)
    }

    companion object {
        const val MIN_SINGLE_COLUMN_WIDTH_DP = 240f
    }
}

/**
 * 纯原生 StaticLayout 分页排版引擎，带 3 章 LRU 缓存与二分字符锚定。
 */
class PageLayoutEngine {

    private data class CacheKey(
        val bookId: String,
        val chapterIndex: Int,
        val specSignature: String,
        val contentHash: Int
    )

    // v3.3.0 扩容至 24 章轻量排版坐标 LRU 缓存（不含位图，24 章仅 ~2MB），跳目录/切书回看/连翻彻底 0 重排
    private val chapterCache = object : LruCache<CacheKey, List<PageModel>>(24) {}

    fun clearCache() {
        chapterCache.evictAll()
    }

    fun layoutChapter(
        chapter: ChapterContent,
        spec: LayoutSpec,
        imageAspectResolver: (String) -> Float = { 1.4f },
        bookId: String = ""
    ): List<PageModel> {
        var contentHash = chapter.title.hashCode()
        contentHash = 31 * contentHash + chapter.plainText.hashCode()
        contentHash = 31 * contentHash + chapter.blocks.size
        for (block in chapter.blocks) {
            if (block is ChapterBlock.ImageBlock) {
                contentHash = 31 * contentHash + (block.resolvedPath ?: block.src).hashCode()
            }
        }
        val key = CacheKey(bookId, chapter.chapterIndex, spec.cacheKeySignature(), contentHash)
        chapterCache.get(key)?.let { return it }

        val pages = paginateWithStaticLayout(chapter, spec, imageAspectResolver)
        chapterCache.put(key, pages)
        return pages
    }

    private fun paginateWithStaticLayout(
        chapter: ChapterContent,
        spec: LayoutSpec,
        imageAspectResolver: (String) -> Float
    ): List<PageModel> {
        val colWidth = spec.columnWidthPx
        val colHeight = spec.contentHeightPx.toFloat()
        val dualCol = spec.effectiveDoubleColumn

        val footnoteMap = chapter.blocks
            .filterIsInstance<ChapterBlock.FootnoteBlock>()
            .associateBy { it.id }

        val columns = mutableListOf<PageColumn>()
        var currentElements = mutableListOf<PageElement>()
        var cursorY = 0f

        fun flushColumn() {
            if (currentElements.isNotEmpty() || columns.isEmpty()) {
                columns.add(
                    PageColumn(
                        columnIndex = columns.size,
                        elements = currentElements.toList(),
                        widthPx = colWidth,
                        heightPx = colHeight.roundToInt()
                    )
                )
            }
            currentElements = mutableListOf()
            cursorY = 0f
        }

        val bodyTextSize = spec.bodyTextSizePx
        val paragraphGap = bodyTextSize * spec.config.paragraphSpacingEm
        val headingGapBefore = bodyTextSize * 0.9f
        val headingGapAfter = bodyTextSize * 0.55f
        val basePaint = buildTextPaint(spec, bodyTextSize, isHeading = false, isCode = false)

        // 按 block 累加在 chapter.plainText 中的起始字符偏移
        var plainOffsetCursor = 0
        val nonFootnoteBlockCount = chapter.blocks.count { it !is ChapterBlock.FootnoteBlock }

        chapter.blocks.forEachIndexed { blockIdx, block ->
            when (block) {
                is ChapterBlock.FootnoteBlock -> Unit // 脚注不在正文流中直接占位，作为底部预览

                is ChapterBlock.Divider -> {
                    val dividerHeight = max(24f * spec.density, bodyTextSize * 1.4f)
                    if (cursorY > 0f && cursorY + dividerHeight > colHeight) {
                        flushColumn()
                    }
                    currentElements.add(
                        PageElement.DividerElement(
                            blockIndex = blockIdx,
                            topPx = cursorY,
                            heightPx = dividerHeight,
                            style = block.style
                        )
                    )
                    cursorY += dividerHeight + paragraphGap * 0.5f
                    plainOffsetCursor += 1
                }

                is ChapterBlock.ImageBlock -> {
                    val path = block.resolvedPath ?: block.src
                    val aspect = block.aspectRatio?.takeIf { it > 0.05f && it < 20f }
                        ?: imageAspectResolver(path).takeIf { it > 0.05f && it < 20f }
                        ?: 0.75f
                    val isSingleImagePage = block.isCover || nonFootnoteBlockCount == 1
                    val isDecorativeStrip = aspect > 3.5f && !isSingleImagePage

                    val captionExtra = if (!block.caption.isNullOrBlank()) bodyTextSize * 1.8f else 0f
                    val maxW = colWidth.toFloat() * (if (isSingleImagePage) 0.94f else 0.92f)
                    val maxH = when {
                        isDecorativeStrip -> min(colHeight * 0.14f, 64f * spec.density)
                        isSingleImagePage -> (colHeight * 0.92f - captionExtra).coerceAtLeast(80f)
                        else -> (colHeight * 0.72f - captionExtra).coerceAtLeast(60f)
                    }

                    // 标准 FitCenter 等比缩放，严禁压扁变形
                    var drawW = maxW
                    var drawH = drawW / aspect
                    if (drawH > maxH) {
                        drawH = maxH
                        drawW = drawH * aspect
                    }
                    if (drawW > maxW) {
                        drawW = maxW
                        drawH = drawW / aspect
                    }

                    val totalH = drawH + captionExtra
                    if (cursorY > 0f && cursorY + totalH > colHeight) {
                        flushColumn()
                    }
                    val placeTop = if (isSingleImagePage && cursorY == 0f && totalH < colHeight) {
                        (colHeight - totalH) * 0.5f
                    } else {
                        cursorY
                    }
                    currentElements.add(
                        PageElement.ImageElement(
                            blockIndex = blockIdx,
                            path = path,
                            alt = block.alt,
                            caption = block.caption,
                            topPx = placeTop,
                            widthPx = drawW,
                            heightPx = totalH,
                            isCover = isSingleImagePage
                        )
                    )
                    cursorY = placeTop + totalH + (if (isSingleImagePage) 0f else paragraphGap)
                }

                is ChapterBlock.Heading -> {
                    val isOpening = block.level == 1 && blockIdx == 0
                    val titleStyle = spec.config.chapterTitleStyle
                    val scale = when {
                        isOpening && titleStyle == com.luminaread.app.data.prefs.ChapterTitleStyle.CLASSIC_BOOK -> 1.46f
                        isOpening && titleStyle == com.luminaread.app.data.prefs.ChapterTitleStyle.MINIMAL_MAGAZINE -> 1.42f
                        isOpening && titleStyle == com.luminaread.app.data.prefs.ChapterTitleStyle.COMPACT_NOVEL -> 1.28f
                        block.level == 1 -> 1.42f
                        block.level == 2 -> 1.24f
                        block.level == 3 -> 1.12f
                        else -> 1.05f
                    }
                    val hPaint = buildTextPaint(spec, bodyTextSize * scale, isHeading = true, isCode = false)
                    val blockH: Float
                    val effectiveAlign: BlockAlign
                    val effectiveGapAfter: Float

                    if (isOpening && titleStyle == com.luminaread.app.data.prefs.ChapterTitleStyle.CLASSIC_BOOK) {
                        val (prefix, bodyTitle) = ChineseTypesetter.splitChapterHeading(block.text)
                        val titleLayout = buildStaticLayout(
                            text = bodyTitle.ifBlank { block.text },
                            spans = emptyList(),
                            paint = hPaint,
                            width = (colWidth * 0.92f).roundToInt().coerceAtLeast(80),
                            lineSpacingMult = 1.28f,
                            align = BlockAlign.CENTER,
                            indentPx = 0f,
                            justify = false
                        )
                        val topBreath = 10f * spec.density
                        val prefixReserve = if (prefix != null) bodyTextSize * 1.15f + 6f * spec.density else 0f
                        val ornamentReserve = 20f * spec.density
                        blockH = topBreath + prefixReserve + titleLayout.height.toFloat() + ornamentReserve
                        effectiveAlign = BlockAlign.CENTER
                        effectiveGapAfter = bodyTextSize * 0.85f
                    } else if (isOpening && titleStyle == com.luminaread.app.data.prefs.ChapterTitleStyle.MINIMAL_MAGAZINE) {
                        // 留白文艺：顶部柔和留白 + 左对齐精致章号眉标 + 大方主标题 + 底部极简短细线
                        val (prefix, bodyTitle) = ChineseTypesetter.splitChapterHeading(block.text)
                        val titleLayout = buildStaticLayout(
                            text = bodyTitle.ifBlank { block.text },
                            spans = emptyList(),
                            paint = hPaint,
                            width = colWidth,
                            lineSpacingMult = 1.28f,
                            align = BlockAlign.START,
                            indentPx = 0f,
                            justify = false
                        )
                        val topBreath = 12f * spec.density
                        val prefixReserve = if (prefix != null) bodyTextSize * 1.05f + 7f * spec.density else 0f
                        val underlineReserve = 16f * spec.density
                        blockH = topBreath + prefixReserve + titleLayout.height.toFloat() + underlineReserve
                        effectiveAlign = BlockAlign.START
                        effectiveGapAfter = bodyTextSize * 0.82f
                    } else if (isOpening && titleStyle == com.luminaread.app.data.prefs.ChapterTitleStyle.COMPACT_NOVEL) {
                        // 利落简排：精致章号圆角微徽标 + 紧凑清晰主标题
                        val (prefix, bodyTitle) = ChineseTypesetter.splitChapterHeading(block.text)
                        val titleLayout = buildStaticLayout(
                            text = bodyTitle.ifBlank { block.text },
                            spans = emptyList(),
                            paint = hPaint,
                            width = colWidth,
                            lineSpacingMult = 1.26f,
                            align = BlockAlign.START,
                            indentPx = 0f,
                            justify = false
                        )
                        val pillReserve = if (prefix != null) bodyTextSize * 1.12f + 8f * spec.density else 0f
                        blockH = 4f * spec.density + pillReserve + titleLayout.height.toFloat() + 6f * spec.density
                        effectiveAlign = BlockAlign.START
                        effectiveGapAfter = bodyTextSize * 0.62f
                    } else {
                        val layout = buildStaticLayout(
                            text = block.text,
                            spans = block.spans,
                            paint = hPaint,
                            width = colWidth,
                            lineSpacingMult = 1.32f,
                            align = BlockAlign.START,
                            indentPx = 0f,
                            justify = false
                        )
                        blockH = layout.height.toFloat()
                        effectiveAlign = BlockAlign.START
                        effectiveGapAfter = headingGapAfter
                    }

                    val topSpace = if (cursorY > 0f) headingGapBefore else 0f
                    if (cursorY > 0f && cursorY + topSpace + blockH > colHeight) {
                        flushColumn()
                    }
                    val placeTop = if (cursorY > 0f) cursorY + topSpace else 0f
                    currentElements.add(
                        PageElement.TextRun(
                            blockIndex = blockIdx,
                            text = block.text,
                            spans = block.spans,
                            topPx = placeTop,
                            heightPx = blockH,
                            charOffsetInChapter = plainOffsetCursor,
                            isHeading = true,
                            headingLevel = block.level,
                            align = effectiveAlign,
                            indentPx = 0f,
                            fontSizeScale = scale,
                            isChapterOpeningHeading = isOpening
                        )
                    )
                    cursorY = placeTop + blockH + effectiveGapAfter
                    plainOffsetCursor += block.text.length + 1
                }

                is ChapterBlock.CodeBlock -> {
                    val codeScale = 0.86f
                    val cPaint = buildTextPaint(spec, bodyTextSize * codeScale, isHeading = false, isCode = true)
                    val padH = 12f * spec.density
                    val layout = buildStaticLayout(
                        text = block.code,
                        spans = emptyList(),
                        paint = cPaint,
                        width = (colWidth - (padH * 2).roundToInt()).coerceAtLeast(60),
                        lineSpacingMult = 1.38f,
                        align = BlockAlign.START,
                        indentPx = 0f,
                        justify = false
                    )
                    val totalH = layout.height.toFloat() + padH * 1.4f
                    if (cursorY > 0f && cursorY + totalH > colHeight) {
                        flushColumn()
                    }
                    currentElements.add(
                        PageElement.TextRun(
                            blockIndex = blockIdx,
                            text = block.code,
                            spans = emptyList(),
                            topPx = cursorY,
                            heightPx = totalH,
                            charOffsetInChapter = plainOffsetCursor,
                            isCode = true,
                            align = BlockAlign.START,
                            indentPx = 0f,
                            fontSizeScale = codeScale
                        )
                    )
                    cursorY += totalH + paragraphGap
                    plainOffsetCursor += block.code.length + 1
                }

                is ChapterBlock.BlockQuote -> {
                    val quoteScale = 0.96f
                    val qPaint = buildTextPaint(spec, bodyTextSize * quoteScale, isHeading = false, isCode = false)
                    val quoteIndent = 14f * spec.density
                    val innerWidth = (colWidth - quoteIndent.roundToInt()).coerceAtLeast(80)
                    if (spec.config.chineseMicroTypographyEnabled) {
                        val mLayout = ChineseTypesetter.layoutWithPaint(
                            text = block.text,
                            paint = qPaint,
                            widthPx = innerWidth,
                            lineSpacingMult = spec.config.lineHeightMultiplier * 0.96f,
                            align = BlockAlign.JUSTIFY,
                            indentPx = 0f,
                            justify = spec.config.justifyText
                        )
                        paginateMicroLayout(
                            blockIdx = blockIdx,
                            fullText = block.text,
                            fullSpans = block.spans,
                            layout = mLayout,
                            baseCharOffset = plainOffsetCursor,
                            isQuote = true,
                            align = BlockAlign.JUSTIFY,
                            firstLineIndentPx = 0f,
                            fontSizeScale = quoteScale,
                            colHeight = colHeight,
                            paragraphGap = paragraphGap,
                            getCursorY = { cursorY },
                            setCursorY = { cursorY = it },
                            addElement = { currentElements.add(it) },
                            flushColumn = ::flushColumn
                        )
                    } else {
                        val layout = buildStaticLayout(
                            text = block.text,
                            spans = block.spans,
                            paint = qPaint,
                            width = innerWidth,
                            lineSpacingMult = spec.config.lineHeightMultiplier * 0.96f,
                            align = BlockAlign.JUSTIFY,
                            indentPx = 0f,
                            justify = spec.config.justifyText
                        )
                        paginateTextLayout(
                            blockIdx = blockIdx,
                            fullText = block.text,
                            fullSpans = block.spans,
                            layout = layout,
                            baseCharOffset = plainOffsetCursor,
                            isQuote = true,
                            align = BlockAlign.JUSTIFY,
                            firstLineIndentPx = 0f,
                            fontSizeScale = quoteScale,
                            colHeight = colHeight,
                            paragraphGap = paragraphGap,
                            getCursorY = { cursorY },
                            setCursorY = { cursorY = it },
                            addElement = { currentElements.add(it) },
                            flushColumn = ::flushColumn
                        )
                    }
                    plainOffsetCursor += block.text.length + 1
                }

                is ChapterBlock.ListItem -> {
                    val combined = "${block.marker} ${block.text}"
                    val shift = block.marker.length + 1
                    val shiftedSpans = block.spans.map {
                        it.copy(start = it.start + shift, end = it.end + shift)
                    }
                    val layout = buildStaticLayout(
                        text = combined,
                        spans = shiftedSpans,
                        paint = basePaint,
                        width = colWidth,
                        lineSpacingMult = spec.config.lineHeightMultiplier,
                        align = BlockAlign.START,
                        indentPx = 0f,
                        justify = false
                    )
                    paginateTextLayout(
                        blockIdx = blockIdx,
                        fullText = combined,
                        fullSpans = shiftedSpans,
                        layout = layout,
                        baseCharOffset = plainOffsetCursor,
                        isQuote = false,
                        align = BlockAlign.START,
                        firstLineIndentPx = 0f,
                        fontSizeScale = 1f,
                        colHeight = colHeight,
                        paragraphGap = paragraphGap * 0.5f,
                        getCursorY = { cursorY },
                        setCursorY = { cursorY = it },
                        addElement = { currentElements.add(it) },
                        flushColumn = ::flushColumn
                    )
                    plainOffsetCursor += combined.length + 1
                }

                is ChapterBlock.Paragraph -> {
                    val isPoetry = spec.config.textLayoutPreset == com.luminaread.app.data.prefs.TextLayoutPreset.POETRY_SCRIPT
                    val indentEm = when {
                        isPoetry -> 0f
                        block.indentEm != null -> block.indentEm
                        else -> spec.config.firstLineIndentEm
                    }
                    val indentPx = if (block.align == BlockAlign.CENTER || block.align == BlockAlign.END) {
                        0f
                    } else {
                        bodyTextSize * indentEm.coerceAtLeast(0f)
                    }
                    val effectiveGap = when (spec.config.textLayoutPreset) {
                        com.luminaread.app.data.prefs.TextLayoutPreset.POETRY_SCRIPT -> paragraphGap * 0.45f
                        com.luminaread.app.data.prefs.TextLayoutPreset.LIGHT_NOVEL -> paragraphGap * 1.15f
                        else -> paragraphGap
                    }
                    val wantJustify = spec.config.justifyText && block.align == BlockAlign.JUSTIFY && !isPoetry
                    if (spec.config.chineseMicroTypographyEnabled) {
                        val mLayout = ChineseTypesetter.layoutWithPaint(
                            text = block.text,
                            paint = basePaint,
                            widthPx = colWidth,
                            lineSpacingMult = spec.config.lineHeightMultiplier,
                            align = block.align,
                            indentPx = indentPx,
                            justify = wantJustify
                        )
                        paginateMicroLayout(
                            blockIdx = blockIdx,
                            fullText = block.text,
                            fullSpans = block.spans,
                            layout = mLayout,
                            baseCharOffset = plainOffsetCursor,
                            isQuote = false,
                            align = block.align,
                            firstLineIndentPx = indentPx,
                            fontSizeScale = 1f,
                            colHeight = colHeight,
                            paragraphGap = effectiveGap,
                            getCursorY = { cursorY },
                            setCursorY = { cursorY = it },
                            addElement = { currentElements.add(it) },
                            flushColumn = ::flushColumn
                        )
                    } else {
                        val layout = buildStaticLayout(
                            text = block.text,
                            spans = block.spans,
                            paint = basePaint,
                            width = colWidth,
                            lineSpacingMult = spec.config.lineHeightMultiplier,
                            align = block.align,
                            indentPx = indentPx,
                            justify = wantJustify
                        )
                        paginateTextLayout(
                            blockIdx = blockIdx,
                            fullText = block.text,
                            fullSpans = block.spans,
                            layout = layout,
                            baseCharOffset = plainOffsetCursor,
                            isQuote = false,
                            align = block.align,
                            firstLineIndentPx = indentPx,
                            fontSizeScale = 1f,
                            colHeight = colHeight,
                            paragraphGap = effectiveGap,
                            getCursorY = { cursorY },
                            setCursorY = { cursorY = it },
                            addElement = { currentElements.add(it) },
                            flushColumn = ::flushColumn
                        )
                    }
                    plainOffsetCursor += block.text.length + 1
                }
            }
        }

        if (currentElements.isNotEmpty() || columns.isEmpty()) {
            flushColumn()
        }

        // 将栏组合成 PageModel（双栏时每页 2 栏）
        val colsPerPage = if (dualCol) 2 else 1
        val grouped = columns.chunked(colsPerPage)
        val totalPages = grouped.size.coerceAtLeast(1)

        return grouped.mapIndexed { pageIdx, pageCols ->
            val textRuns = pageCols.flatMap { it.elements }.filterIsInstance<PageElement.TextRun>()
            val startOff = textRuns.minOfOrNull { it.charOffsetInChapter } ?: 0
            val endOff = textRuns.maxOfOrNull { it.charOffsetInChapter + it.text.length } ?: startOff
            val fnPreviews = collectFootnotePreviews(textRuns, footnoteMap)
            PageModel(
                pageIndex = pageIdx,
                chapterIndex = chapter.chapterIndex,
                chapterTitle = chapter.title,
                startCharOffset = startOff,
                endCharOffset = endOff,
                columns = pageCols.mapIndexed { idx, col -> col.copy(columnIndex = idx) },
                isDualColumn = dualCol,
                progressInChapter = (pageIdx + 1).toFloat() / totalPages.toFloat(),
                progressInBook = 0f,
                footnotePreviews = fnPreviews
            )
        }
    }

    private fun paginateTextLayout(
        blockIdx: Int,
        fullText: String,
        fullSpans: List<StyledSpan>,
        layout: StaticLayout,
        baseCharOffset: Int,
        isQuote: Boolean,
        align: BlockAlign,
        firstLineIndentPx: Float,
        fontSizeScale: Float,
        colHeight: Float,
        paragraphGap: Float,
        getCursorY: () -> Float,
        setCursorY: (Float) -> Unit,
        addElement: (PageElement) -> Unit,
        flushColumn: () -> Unit
    ) {
        val lineCount = layout.lineCount
        if (lineCount == 0) return

        var startLine = 0
        while (startLine < lineCount) {
            var cursorY = getCursorY()
            val remaining = colHeight - cursorY
            val firstLineH = (layout.getLineBottom(startLine) - layout.getLineTop(startLine)).toFloat()

            // 当前栏剩余高度连一行都放不下，换栏
            if (cursorY > 0f && remaining < firstLineH) {
                flushColumn()
                cursorY = 0f
            }

            val avail = (colHeight - cursorY).coerceAtLeast(firstLineH)
            val startLineTop = layout.getLineTop(startLine)
            var endLine = startLine
            while (endLine < lineCount) {
                val sliceH = (layout.getLineBottom(endLine) - startLineTop).toFloat()
                if (sliceH > avail && endLine > startLine) break
                endLine++
            }
            val lastIncludedLine = endLine - 1
            val sliceHeight = (layout.getLineBottom(lastIncludedLine) - startLineTop).toFloat()
            val startChar = layout.getLineStart(startLine).coerceIn(0, fullText.length)
            val endChar = layout.getLineEnd(lastIncludedLine).coerceIn(startChar, fullText.length)
            val sliceText = fullText.substring(startChar, endChar)
            val sliceSpans = sliceSpans(fullSpans, startChar, endChar)

            addElement(
                PageElement.TextRun(
                    blockIndex = blockIdx,
                    text = sliceText,
                    spans = sliceSpans,
                    topPx = cursorY,
                    heightPx = sliceHeight,
                    charOffsetInChapter = baseCharOffset + startChar,
                    isQuote = isQuote,
                    align = align,
                    indentPx = if (startLine == 0) firstLineIndentPx else 0f,
                    fontSizeScale = fontSizeScale,
                    isContinuedAtEnd = endLine < lineCount
                )
            )
            cursorY += sliceHeight
            if (endLine >= lineCount) {
                setCursorY(cursorY + paragraphGap)
            } else {
                flushColumn()
            }
            startLine = endLine
        }
    }

    private fun paginateMicroLayout(
        blockIdx: Int,
        fullText: String,
        fullSpans: List<StyledSpan>,
        layout: ChineseTypesetter.MicroTypesetLayout,
        baseCharOffset: Int,
        isQuote: Boolean,
        align: BlockAlign,
        firstLineIndentPx: Float,
        fontSizeScale: Float,
        colHeight: Float,
        paragraphGap: Float,
        getCursorY: () -> Float,
        setCursorY: (Float) -> Unit,
        addElement: (PageElement) -> Unit,
        flushColumn: () -> Unit
    ) {
        val lineCount = layout.lineCount
        if (lineCount == 0) return

        var startLine = 0
        while (startLine < lineCount) {
            var cursorY = getCursorY()
            val remaining = colHeight - cursorY
            val firstLineH = (layout.getLineBottom(startLine) - layout.getLineTop(startLine)).coerceAtLeast(1f)

            if (cursorY > 0f && remaining < firstLineH) {
                flushColumn()
                cursorY = 0f
            }

            val avail = (colHeight - cursorY).coerceAtLeast(firstLineH)
            val startLineTop = layout.getLineTop(startLine)
            var endLine = startLine
            while (endLine < lineCount) {
                val sliceH = layout.getLineBottom(endLine) - startLineTop
                if (sliceH > avail && endLine > startLine) break
                endLine++
            }
            val lastIncludedLine = endLine - 1
            val sliceHeight = layout.getLineBottom(lastIncludedLine) - startLineTop
            val startChar = layout.getLineStart(startLine).coerceIn(0, fullText.length)
            val endChar = layout.getLineEnd(lastIncludedLine).coerceIn(startChar, fullText.length)
            val sliceText = fullText.substring(startChar, endChar)
            val sliceSpans = sliceSpans(fullSpans, startChar, endChar)
            val continued = endLine < lineCount && !layout.lines[lastIncludedLine].isParagraphEnd

            addElement(
                PageElement.TextRun(
                    blockIndex = blockIdx,
                    text = sliceText,
                    spans = sliceSpans,
                    topPx = cursorY,
                    heightPx = sliceHeight,
                    charOffsetInChapter = baseCharOffset + startChar,
                    isQuote = isQuote,
                    align = align,
                    indentPx = if (startLine == 0) firstLineIndentPx else 0f,
                    fontSizeScale = fontSizeScale,
                    isContinuedAtEnd = continued
                )
            )
            cursorY += sliceHeight
            if (endLine >= lineCount) {
                setCursorY(cursorY + paragraphGap)
            } else {
                flushColumn()
            }
            startLine = endLine
        }
    }

    private fun collectFootnotePreviews(
        runs: List<PageElement.TextRun>,
        footnoteMap: Map<String, ChapterBlock.FootnoteBlock>
    ): List<FootnotePreview> {
        if (footnoteMap.isEmpty()) return emptyList()
        val seen = linkedSetOf<String>()
        val result = mutableListOf<FootnotePreview>()
        for (run in runs) {
            for (span in run.spans) {
                if (span.type == SpanType.FOOTNOTE_REF) {
                    val targetId = span.payload?.substringAfter('#')?.trim().orEmpty()
                    val fn = footnoteMap[targetId]
                    if (fn != null && seen.add(fn.id)) {
                        result.add(FootnotePreview(id = fn.id, label = fn.label, text = fn.text))
                    }
                }
            }
        }
        return result
    }

    /**
     * 二分定位给定字符偏移所在的页码（分屏拖拽重排后精准锚定同一句）。
     */
    fun findPageIndexForCharOffset(pages: List<PageModel>, charOffset: Int): Int {
        return findPageIndexForCharOffsetPure(pages, charOffset)
    }

    /**
     * 精确字/词命中测试，供长按划词高亮与离线查词使用。
     */
    fun hitTestWord(page: PageModel, x: Float, y: Float, spec: LayoutSpec): TextSelectionRange? {
        val localY = y - spec.contentTopPx
        if (localY < 0f || localY > spec.contentHeightPx) return null

        val colWidth = spec.columnWidthPx.toFloat()
        val colGap = spec.columnGapPx
        val relX = x - spec.marginHorizontalPx

        val targetColIdx = if (page.isDualColumn && page.columns.size >= 2) {
            if (relX < colWidth + colGap * 0.5f) 0 else 1
        } else 0
        val col = page.columns.getOrNull(targetColIdx) ?: return null
        val colLocalX = if (targetColIdx == 1) (relX - colWidth - colGap).coerceAtLeast(0f) else relX.coerceAtLeast(0f)

        val hitRun = col.elements
            .filterIsInstance<PageElement.TextRun>()
            .firstOrNull { localY >= it.topPx && localY <= it.topPx + it.heightPx + 8f * spec.density }
            ?: return null

        if (hitRun.text.isEmpty()) return null

        val rawIdx = if (shouldUseMicroTypeset(hitRun, spec)) {
            val mLayout = buildMicroRunLayout(hitRun, col.widthPx, spec)
            val lineY = (localY - hitRun.topPx).coerceIn(0f, max(0f, mLayout.heightPx - 1f))
            val line = mLayout.getLineForVertical(lineY)
            val adjX = if (hitRun.isQuote) (colLocalX - 14f * spec.density).coerceAtLeast(0f) else colLocalX
            mLayout.getOffsetForHorizontal(line, adjX).coerceIn(0, hitRun.text.length - 1)
        } else {
            val layout = buildRunLayout(hitRun, col.widthPx, spec)
            val topShift = if (hitRun.isCode) 7f * spec.density else 0f
            val leftShift = when {
                hitRun.isQuote -> 14f * spec.density
                hitRun.isCode -> 10f * spec.density
                else -> 0f
            }
            val lineY = (localY - hitRun.topPx - topShift).coerceIn(0f, max(0f, layout.height - 1f))
            val line = layout.getLineForVertical(lineY.roundToInt())
            layout.getOffsetForHorizontal(line, (colLocalX - leftShift).coerceAtLeast(0f)).coerceIn(0, hitRun.text.length - 1)
        }

        val (start, end) = expandWordBoundary(hitRun.text, rawIdx)
        val selected = hitRun.text.substring(start, end).trim()
        if (selected.isEmpty()) return null

        return TextSelectionRange(
            chapterIndex = page.chapterIndex,
            startOffset = hitRun.charOffsetInChapter + start,
            endOffset = hitRun.charOffsetInChapter + end,
            selectedText = selected
        )
    }

    /**
     * 精确字符偏移命中测试（用于长按跨行拖选与拖动首尾水滴手柄）。
     */
    fun hitTestCharOffset(page: PageModel, x: Float, y: Float, spec: LayoutSpec): Int? {
        val localY = (y - spec.contentTopPx).coerceIn(0f, spec.contentHeightPx.toFloat().coerceAtLeast(1f))
        val colWidth = spec.columnWidthPx.toFloat()
        val colGap = spec.columnGapPx
        val relX = x - spec.marginHorizontalPx

        val targetColIdx = if (page.isDualColumn && page.columns.size >= 2) {
            if (relX < colWidth + colGap * 0.5f) 0 else 1
        } else 0
        val col = page.columns.getOrNull(targetColIdx) ?: return null
        val textRuns = col.elements.filterIsInstance<PageElement.TextRun>().filter { it.text.isNotEmpty() }
        if (textRuns.isEmpty()) return null

        val colLocalX = (if (targetColIdx == 1) relX - colWidth - colGap else relX)
            .coerceIn(0f, col.widthPx.toFloat().coerceAtLeast(1f))

        // 若手指落在段间距内，吸附到纵向最近的文本块
        val hitRun = textRuns.firstOrNull { localY >= it.topPx && localY <= it.topPx + it.heightPx }
            ?: textRuns.minByOrNull { run ->
                when {
                    localY < run.topPx -> run.topPx - localY
                    localY > run.topPx + run.heightPx -> localY - (run.topPx + run.heightPx)
                    else -> 0f
                }
            }
            ?: return null

        val rawIdx = if (shouldUseMicroTypeset(hitRun, spec)) {
            val mLayout = buildMicroRunLayout(hitRun, col.widthPx, spec)
            val lineY = (localY - hitRun.topPx).coerceIn(0f, max(0f, mLayout.heightPx - 1f))
            val line = mLayout.getLineForVertical(lineY)
            val adjX = if (hitRun.isQuote) (colLocalX - 14f * spec.density).coerceAtLeast(0f) else colLocalX
            mLayout.getOffsetForHorizontal(line, adjX).coerceIn(0, hitRun.text.length)
        } else {
            val layout = buildRunLayout(hitRun, col.widthPx, spec)
            val topShift = if (hitRun.isCode) 7f * spec.density else 0f
            val leftShift = when {
                hitRun.isQuote -> 14f * spec.density
                hitRun.isCode -> 10f * spec.density
                else -> 0f
            }
            val lineY = (localY - hitRun.topPx - topShift).coerceIn(0f, max(0f, layout.height - 1f))
            val line = layout.getLineForVertical(lineY.roundToInt())
            layout.getOffsetForHorizontal(line, (colLocalX - leftShift).coerceAtLeast(0f)).coerceIn(0, hitRun.text.length)
        }
        return hitRun.charOffsetInChapter + rawIdx
    }

    /**
     * 计算选区在当前页面上的所有行高亮矩形与首尾水滴手柄锚点（屏幕坐标）。
     */
    fun computeSelectionGeometry(
        page: PageModel,
        selection: TextSelectionRange,
        spec: LayoutSpec
    ): SelectionGeometry {
        if (selection.chapterIndex != page.chapterIndex || selection.endOffset <= selection.startOffset) {
            return SelectionGeometry(emptyList(), null, null)
        }
        val rects = mutableListOf<RectF>()
        val colWidth = spec.columnWidthPx.toFloat()
        val colGap = spec.columnGapPx
        val contentTop = spec.contentTopPx

        page.columns.forEachIndexed { colIdx, col ->
            val colLeft = spec.marginHorizontalPx + if (colIdx == 1) colWidth + colGap else 0f
            for (run in col.elements) {
                if (run !is PageElement.TextRun || run.text.isEmpty()) continue
                val runStart = run.charOffsetInChapter
                val runEnd = runStart + run.text.length
                if (selection.endOffset <= runStart || selection.startOffset >= runEnd) continue

                val localS = (max(selection.startOffset, runStart) - runStart).coerceIn(0, run.text.length)
                val localE = (min(selection.endOffset, runEnd) - runStart).coerceIn(localS, run.text.length)
                if (localE <= localS) continue

                val drawLeft = if (run.isQuote) colLeft + 14f * spec.density
                else if (run.isCode) colLeft + 10f * spec.density
                else colLeft
                val drawTop = contentTop + if (run.isCode) run.topPx + 7f * spec.density else run.topPx
                if (shouldUseMicroTypeset(run, spec)) {
                    val mLayout = buildMicroRunLayout(run, col.widthPx, spec)
                    val startLine = mLayout.getLineForOffset(localS)
                    val endLine = mLayout.getLineForOffset(max(localS, localE - 1))
                    for (line in startLine..endLine) {
                        val lineS = if (line == startLine) localS else mLayout.getLineStart(line)
                        val lineE = if (line == endLine) localE else mLayout.getLineEnd(line)
                        val x1 = mLayout.getPrimaryHorizontal(lineS)
                        val x2 = if (line == endLine && lineE < mLayout.getLineEnd(line)) {
                            mLayout.getPrimaryHorizontal(lineE)
                        } else {
                            mLayout.getLineRight(line)
                        }
                        val left = drawLeft + min(x1, x2)
                        val right = drawLeft + max(x1, x2).coerceAtLeast(min(x1, x2) + 4f)
                        val glyphTop = drawTop + mLayout.getLineGlyphTop(line)
                        val glyphBottom = drawTop + mLayout.getLineGlyphBottom(line)
                        val lineBottom = drawTop + mLayout.getLineBottom(line)
                        val (tightTop, tightBottom) = EditorialOverlayGeometry.computeSelectionBounds(
                            glyphTop = glyphTop,
                            glyphBottom = glyphBottom,
                            lineBottom = lineBottom,
                            density = spec.density
                        )
                        rects.add(RectF(left, tightTop, right, tightBottom))
                    }
                } else {
                    val layout = buildRunLayout(run, col.widthPx, spec)
                    val startLine = layout.getLineForOffset(localS)
                    val endLine = layout.getLineForOffset(max(localS, localE - 1))
                    val fm = layout.paint.fontMetrics
                    for (line in startLine..endLine) {
                        val lineS = if (line == startLine) localS else layout.getLineStart(line)
                        val lineE = if (line == endLine) localE else layout.getLineEnd(line)
                        val x1 = layout.getPrimaryHorizontal(lineS)
                        val x2 = if (line == endLine && lineE < layout.getLineEnd(line)) {
                            layout.getPrimaryHorizontal(lineE)
                        } else {
                            layout.getLineRight(line)
                        }
                        val left = drawLeft + min(x1, x2)
                        val right = drawLeft + max(x1, x2).coerceAtLeast(min(x1, x2) + 4f)
                        val lineTop = drawTop + layout.getLineTop(line).toFloat()
                        val lineBottom = drawTop + layout.getLineBottom(line).toFloat()
                        val baseline = drawTop + layout.getLineBaseline(line).toFloat()
                        val glyphTop = (baseline + fm.ascent).coerceAtLeast(lineTop)
                        val glyphBottom = (baseline + fm.descent).coerceIn(glyphTop + 2f, lineBottom)
                        val (tightTop, tightBottom) = EditorialOverlayGeometry.computeSelectionBounds(
                            glyphTop = glyphTop,
                            glyphBottom = glyphBottom,
                            lineBottom = lineBottom,
                            density = spec.density
                        )
                        rects.add(RectF(left, tightTop, right, tightBottom))
                    }
                }
            }
        }
        val first = rects.firstOrNull()
        val last = rects.lastOrNull()
        val boundsBox = SelectionAndStylusPolicy.aggregateSelectionBounds(
            rects = rects,
            singleColumnWidthThresholdPx = if (page.isDualColumn) colWidth else 0f
        )
        return SelectionGeometry(
            rects = rects,
            startHandle = first?.let { PointF(it.left, it.bottom) },
            endHandle = last?.let { PointF(it.right, it.bottom) },
            startTopHandle = first?.let { PointF(it.left, it.top) },
            boundsBox = boundsBox
        )
    }

    private fun buildRunLayout(run: PageElement.TextRun, colWidthPx: Int, spec: LayoutSpec): StaticLayout {
        val paint = buildTextPaint(
            spec = spec,
            textSizePx = spec.bodyTextSizePx * run.fontSizeScale,
            isHeading = run.isHeading,
            isCode = run.isCode
        )
        val layoutWidth = if (run.isQuote) {
            (colWidthPx - (14f * spec.density).roundToInt()).coerceAtLeast(80)
        } else if (run.isCode) {
            (colWidthPx - (20f * spec.density).roundToInt()).coerceAtLeast(80)
        } else {
            colWidthPx
        }
        return buildStaticLayout(
            text = run.text,
            spans = run.spans,
            paint = paint,
            width = layoutWidth,
            lineSpacingMult = if (run.isHeading) 1.32f else spec.config.lineHeightMultiplier,
            align = run.align,
            indentPx = run.indentPx,
            justify = spec.config.justifyText && run.align == BlockAlign.JUSTIFY && !run.isHeading && !run.isCode
        )
    }

    private fun shouldUseMicroTypeset(run: PageElement.TextRun, spec: LayoutSpec): Boolean =
        spec.config.chineseMicroTypographyEnabled && !run.isHeading && !run.isCode

    private fun buildMicroRunLayout(
        run: PageElement.TextRun,
        colWidthPx: Int,
        spec: LayoutSpec
    ): ChineseTypesetter.MicroTypesetLayout {
        val paint = buildTextPaint(
            spec = spec,
            textSizePx = spec.bodyTextSizePx * run.fontSizeScale,
            isHeading = false,
            isCode = false
        )
        val layoutWidth = if (run.isQuote) {
            (colWidthPx - (14f * spec.density).roundToInt()).coerceAtLeast(80)
        } else {
            colWidthPx
        }
        val lineSpacing = if (run.isQuote) spec.config.lineHeightMultiplier * 0.96f else spec.config.lineHeightMultiplier
        val isPoetry = spec.config.textLayoutPreset == com.luminaread.app.data.prefs.TextLayoutPreset.POETRY_SCRIPT
        return ChineseTypesetter.layoutWithPaint(
            text = run.text,
            paint = paint,
            widthPx = layoutWidth,
            lineSpacingMult = lineSpacing,
            align = run.align,
            indentPx = run.indentPx,
            justify = spec.config.justifyText && run.align == BlockAlign.JUSTIFY && !isPoetry,
            forceJustifyLastLine = run.isContinuedAtEnd
        )
    }

    data class SelectionGeometry(
        val rects: List<RectF>,
        val startHandle: PointF?,
        val endHandle: PointF?,
        val startTopHandle: PointF? = null,
        val boundsBox: SelectionBoundsBox? = null
    )

    private fun expandWordBoundary(text: String, index: Int): Pair<Int, Int> {
        val ch = text[index]
        // 英文单词：向两侧扩展字母/数字/连字符
        if (ch.isLetterOrDigit() && ch.code < 128) {
            var s = index
            var e = index + 1
            while (s > 0 && (text[s - 1].isLetterOrDigit() && text[s - 1].code < 128 || text[s - 1] == '-' || text[s - 1] == '\'')) s--
            while (e < text.length && (text[e].isLetterOrDigit() && text[e].code < 128 || text[e] == '-' || text[e] == '\'')) e++
            return s to e
        }
        // 中文：默认选中 2 字词语（或单字兜底），跳过标点
        if (ch.isWhitespace() || isPunctuation(ch)) {
            return index to min(text.length, index + 1)
        }
        val end = min(text.length, if (index + 2 <= text.length && !isPunctuation(text[index + 1])) index + 2 else index + 1)
        return index to end
    }

    private fun isPunctuation(ch: Char): Boolean {
        return ch in "，。！？；：、“”‘’（）《》【】—…,.!?;:\"'()[]{}<>"
    }

    companion object {
        private const val SENTENCE_END_CHARS = "。！？!?…"

        /**
         * 纯函数：根据章内任意字符偏移构建安全选区范围（自动排序、裁剪边界）。
         */
        fun buildSelectionRange(
            chapterIndex: Int,
            fullText: String,
            rawStart: Int,
            rawEnd: Int
        ): TextSelectionRange? {
            if (fullText.isEmpty()) return null
            val s = min(rawStart, rawEnd).coerceIn(0, fullText.length)
            val e = max(rawStart, rawEnd).coerceIn(s, fullText.length)
            if (e <= s) return null
            val text = fullText.substring(s, e)
            if (text.isBlank()) return null
            return TextSelectionRange(
                chapterIndex = chapterIndex,
                startOffset = s,
                endOffset = e,
                selectedText = text
            )
        }

        /**
         * 纯函数：将选区扩展至完整句子（按中文/英文句末标点与换行界定）。
         */
        fun expandToSentenceRange(fullText: String, startOffset: Int, endOffset: Int): Pair<Int, Int> {
            if (fullText.isEmpty()) return 0 to 0
            var s = startOffset.coerceIn(0, fullText.length - 1)
            var e = endOffset.coerceIn(s + 1, fullText.length)
            while (s > 0) {
                val prev = fullText[s - 1]
                if (prev == '\n' || prev in SENTENCE_END_CHARS) break
                s--
            }
            while (s < e && (fullText[s].isWhitespace() || fullText[s] == '\u3000')) s++
            while (e < fullText.length) {
                val ch = fullText[e]
                if (ch == '\n') break
                e++
                if (ch in SENTENCE_END_CHARS) {
                    // 连带纳入紧跟的右引号
                    while (e < fullText.length && fullText[e] in "”’」』\"") e++
                    break
                }
            }
            while (e > s && fullText[e - 1].isWhitespace()) e--
            return s to e
        }

        /**
         * 纯函数：将选区扩展至完整段落（按换行符界定）。
         */
        fun expandToParagraphRange(fullText: String, startOffset: Int, endOffset: Int): Pair<Int, Int> {
            if (fullText.isEmpty()) return 0 to 0
            var s = startOffset.coerceIn(0, fullText.length - 1)
            var e = endOffset.coerceIn(s + 1, fullText.length)
            while (s > 0 && fullText[s - 1] != '\n') s--
            while (e < fullText.length && fullText[e] != '\n') e++
            while (s < e && (fullText[s].isWhitespace() || fullText[s] == '\u3000')) s++
            while (e > s && fullText[e - 1].isWhitespace()) e--
            return s to e
        }

        fun expandWordBoundaryPure(text: String, index: Int): Pair<Int, Int> {
            if (text.isEmpty()) return 0 to 0
            val idx = index.coerceIn(0, text.lastIndex)
            val ch = text[idx]
            if (ch.isLetterOrDigit() && ch.code < 128) {
                var s = idx
                var e = idx + 1
                while (s > 0 && (text[s - 1].isLetterOrDigit() && text[s - 1].code < 128 || text[s - 1] == '-' || text[s - 1] == '\'')) s--
                while (e < text.length && (text[e].isLetterOrDigit() && text[e].code < 128 || text[e] == '-' || text[e] == '\'')) e++
                return s to e
            }
            if (ch.isWhitespace() || ch in "，。！？；：、“”‘’（）《》【】—…,.!?;:\"'()[]{}<>") {
                return idx to min(text.length, idx + 1)
            }
            val end = min(text.length, if (idx + 2 <= text.length && text[idx + 1] !in "，。！？；：、“”‘’（）《》【】—…,.!?;:\"'()[]{}<>") idx + 2 else idx + 1)
            return idx to end
        }

        fun buildTextPaint(
            spec: LayoutSpec,
            textSizePx: Float,
            isHeading: Boolean,
            isCode: Boolean
        ): TextPaint {
            val baseTypeface = when {
                isCode -> Typeface.MONOSPACE
                spec.typeface != null -> spec.typeface
                else -> Typeface.SERIF
            }
            val weight = if (isHeading) max(600, spec.config.fontWeight) else spec.config.fontWeight
            val resolvedTypeface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && weight != 400 && !isCode) {
                Typeface.create(baseTypeface, weight.coerceIn(100, 900), false)
            } else if (isHeading) {
                Typeface.create(baseTypeface, Typeface.BOLD)
            } else {
                baseTypeface
            }

            return TextPaint(TextPaint.ANTI_ALIAS_FLAG or TextPaint.SUBPIXEL_TEXT_FLAG).apply {
                textSize = textSizePx
                color = if (isHeading) spec.textColor else spec.textColor
                typeface = resolvedTypeface
                if (!isCode && spec.config.letterSpacingEm != 0f) {
                    letterSpacing = spec.config.letterSpacingEm
                }
            }
        }

        fun buildStaticLayout(
            text: String,
            spans: List<StyledSpan>,
            paint: TextPaint,
            width: Int,
            lineSpacingMult: Float,
            align: BlockAlign,
            indentPx: Float,
            justify: Boolean,
            accentColor: Int = 0xFF3A6EA5.toInt(),
            highlightBgColor: Int = 0x44F6D365
        ): StaticLayout {
            val ssb = SpannableStringBuilder(text)
            if (indentPx > 0.5f && text.isNotEmpty()) {
                ssb.setSpan(
                    LeadingMarginSpan.Standard(indentPx.roundToInt(), 0),
                    0,
                    min(1, text.length),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            for (span in spans) {
                val start = span.start.coerceIn(0, ssb.length)
                val end = span.end.coerceIn(start, ssb.length)
                if (end <= start) continue
                when (span.type) {
                    SpanType.BOLD -> ssb.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    SpanType.ITALIC -> ssb.setSpan(StyleSpan(Typeface.ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    SpanType.UNDERLINE -> ssb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    SpanType.STRIKETHROUGH -> ssb.setSpan(StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    SpanType.SUPERSCRIPT -> {
                        ssb.setSpan(SuperscriptSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        ssb.setSpan(RelativeSizeSpan(0.75f), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    SpanType.SUBSCRIPT -> {
                        ssb.setSpan(SubscriptSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        ssb.setSpan(RelativeSizeSpan(0.75f), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    SpanType.CODE -> ssb.setSpan(TypefaceSpan("monospace"), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    SpanType.FOOTNOTE_REF -> {
                        ssb.setSpan(SuperscriptSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        ssb.setSpan(RelativeSizeSpan(0.72f), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    SpanType.HIGHLIGHT -> ssb.setSpan(BackgroundColorSpan(highlightBgColor), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    SpanType.LINK -> ssb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    else -> Unit
                }
            }

            val alignment = when (align) {
                BlockAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
                BlockAlign.END -> Layout.Alignment.ALIGN_OPPOSITE
                else -> Layout.Alignment.ALIGN_NORMAL
            }

            val builder = StaticLayout.Builder.obtain(ssb, 0, ssb.length, paint, width.coerceAtLeast(16))
                .setAlignment(alignment)
                .setLineSpacing(0f, lineSpacingMult)
                .setIncludePad(false)
                .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL)

            if (justify && align == BlockAlign.JUSTIFY) {
                builder.setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD)
            }
            return builder.build()
        }

        private fun sliceSpans(spans: List<StyledSpan>, sliceStart: Int, sliceEnd: Int): List<StyledSpan> {
            if (spans.isEmpty()) return emptyList()
            val result = mutableListOf<StyledSpan>()
            for (span in spans) {
                if (span.end <= sliceStart || span.start >= sliceEnd) continue
                val s = max(span.start, sliceStart) - sliceStart
                val e = min(span.end, sliceEnd) - sliceStart
                if (e > s) {
                    result.add(span.copy(start = s, end = e))
                }
            }
            return result
        }

        /**
         * 二分定位字符偏移所在页（纯 JVM 可测，无 Android 依赖）。
         */
        fun findPageIndexForCharOffsetPure(pages: List<PageModel>, charOffset: Int): Int {
            if (pages.isEmpty()) return 0
            val clampedOffset = charOffset.coerceAtLeast(0)
            var low = 0
            var high = pages.lastIndex
            var best = 0
            while (low <= high) {
                val mid = (low + high) ushr 1
                val page = pages[mid]
                when {
                    clampedOffset < page.startCharOffset -> high = mid - 1
                    clampedOffset >= page.endCharOffset -> {
                        best = mid
                        low = mid + 1
                    }
                    else -> return mid
                }
            }
            return best.coerceIn(0, pages.lastIndex)
        }

        /**
         * 纯 JVM 可测的等宽分页器：供 `PageAnchorTest` 在无 Robolectric 环境验证
         * 1000dp 双栏 / 450dp 对半分屏 / 320dp 窄分屏重排锚定准确性。
         */
        fun paginateBlocksPure(
            chapter: ChapterContent,
            viewportWidthDp: Float,
            viewportHeightDp: Float,
            marginHorizontalDp: Float = 32f,
            marginVerticalDp: Float = 48f,
            columnGapDp: Float = 36f,
            fontSizeSp: Float = 18f,
            lineHeightMultiplier: Float = 1.65f,
            preferDoubleColumn: Boolean = true
        ): List<PageModel> {
            val contentWidthDp = (viewportWidthDp - marginHorizontalDp * 2f).coerceAtLeast(120f)
            val useDual = preferDoubleColumn && ((contentWidthDp - columnGapDp) / 2f >= LayoutSpec.MIN_SINGLE_COLUMN_WIDTH_DP)
            val colWidthDp = if (useDual) (contentWidthDp - columnGapDp) / 2f else contentWidthDp
            val colHeightDp = (viewportHeightDp - marginVerticalDp * 2f).coerceAtLeast(160f)

            val charsPerLine = max(6, (colWidthDp / fontSizeSp).toInt())
            val lineHeightDp = fontSizeSp * lineHeightMultiplier
            val linesPerCol = max(4, (colHeightDp / lineHeightDp).toInt())

            val columns = mutableListOf<PageColumn>()
            var currentElements = mutableListOf<PageElement>()
            var usedLines = 0
            var offsetCursor = 0

            fun flushCol() {
                if (currentElements.isNotEmpty() || columns.isEmpty()) {
                    columns.add(
                        PageColumn(
                            columnIndex = columns.size,
                            elements = currentElements.toList(),
                            widthPx = colWidthDp.roundToInt(),
                            heightPx = colHeightDp.roundToInt()
                        )
                    )
                }
                currentElements = mutableListOf()
                usedLines = 0
            }

            chapter.blocks.forEachIndexed { blockIdx, block ->
                val text = when (block) {
                    is ChapterBlock.Paragraph -> block.text
                    is ChapterBlock.Heading -> block.text
                    is ChapterBlock.BlockQuote -> block.text
                    is ChapterBlock.ListItem -> "${block.marker} ${block.text}"
                    is ChapterBlock.CodeBlock -> block.code
                    else -> ""
                }
                if (text.isEmpty()) return@forEachIndexed
                var pos = 0
                while (pos < text.length) {
                    val remainingLines = linesPerCol - usedLines
                    if (remainingLines <= 0) {
                        flushCol()
                        continue
                    }
                    val maxChars = remainingLines * charsPerLine
                    val takeEnd = min(text.length, pos + maxChars)
                    val slice = text.substring(pos, takeEnd)
                    val usedNow = ceil(slice.length.toFloat() / charsPerLine.toFloat()).toInt().coerceAtLeast(1)
                    currentElements.add(
                        PageElement.TextRun(
                            blockIndex = blockIdx,
                            text = slice,
                            topPx = usedLines * lineHeightDp,
                            heightPx = usedNow * lineHeightDp,
                            charOffsetInChapter = offsetCursor + pos
                        )
                    )
                    usedLines += usedNow
                    pos = takeEnd
                    if (pos < text.length) {
                        flushCol()
                    }
                }
                offsetCursor += text.length + 1
            }

            if (currentElements.isNotEmpty() || columns.isEmpty()) {
                flushCol()
            }

            val perPage = if (useDual) 2 else 1
            val grouped = columns.chunked(perPage)
            val total = grouped.size.coerceAtLeast(1)
            return grouped.mapIndexed { pageIdx, cols ->
                val runs = cols.flatMap { it.elements }.filterIsInstance<PageElement.TextRun>()
                val startOff = runs.minOfOrNull { it.charOffsetInChapter } ?: 0
                val endOff = runs.maxOfOrNull { it.charOffsetInChapter + it.text.length } ?: startOff
                PageModel(
                    pageIndex = pageIdx,
                    chapterIndex = chapter.chapterIndex,
                    chapterTitle = chapter.title,
                    startCharOffset = startOff,
                    endCharOffset = endOff,
                    columns = cols.mapIndexed { i, c -> c.copy(columnIndex = i) },
                    isDualColumn = useDual,
                    progressInChapter = (pageIdx + 1).toFloat() / total.toFloat()
                )
            }
        }
    }
}
