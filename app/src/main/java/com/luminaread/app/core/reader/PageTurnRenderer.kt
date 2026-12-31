package com.luminaread.app.core.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.StaticLayout
import android.util.LruCache
import com.luminaread.app.core.model.BlockAlign
import com.luminaread.app.core.model.PageElement
import com.luminaread.app.core.model.PageModel
import com.luminaread.app.core.model.TextSelectionRange
import com.luminaread.app.data.prefs.PageTurnEffect
import com.luminaread.app.data.prefs.PaperTextureType
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class PageHighlightOverlay(
    val startOffset: Int,
    val endOffset: Int,
    val colorInt: Int,
    val style: String = "HIGHLIGHT" // HIGHLIGHT / UNDERLINE / WAVY
)

/**
 * 单个 PageModel 离线 Bitmap 高效渲染器。
 * - 自动按尺寸复用离线 Bitmap，分屏拖拽尺寸变化时安全重建；
 * - 内置插图采样缓存，防止大图 OOM；
 * - 静态页不包含中缝折痕阴影（双栏中缝由 [PageTurnRenderer] 动态绘制，单栏干净无折痕）；
 * - 页脚时间按分钟级缓存，避免重复格式化分配。
 */
class PageCanvasRenderer(
    private val imageFileResolver: (String) -> File? = { path -> File(path).takeIf { it.exists() } },
    private val bookId: String = ""
) {
    private val imageCache = object : LruCache<String, Bitmap>(12) {
        override fun sizeOf(key: String, value: Bitmap): Int = 1
    }

    private val timeFormatter = SimpleDateFormat("HH:mm", Locale.getDefault())
    private var lastFormattedMinute: Long = -1L
    private var lastFormattedTime: String = ""

    private val decorPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val selectionRect = RectF()
    private val batteryRect = RectF()
    private val wavyPath = Path()
    private val imgDstRect = RectF()
    private val srcRect = Rect()

    private var reusableBgBitmap: Bitmap? = null
    private var reusableBgUri: String? = null

    fun setCustomBackgroundBitmap(uri: String?, bitmap: Bitmap?) {
        reusableBgUri = uri
        reusableBgBitmap = bitmap
    }

    fun clearImageCache() {
        imageCache.evictAll()
    }

    private fun getCachedTimeString(): String {
        val minute = System.currentTimeMillis() / 60_000L
        if (minute != lastFormattedMinute) {
            lastFormattedMinute = minute
            lastFormattedTime = timeFormatter.format(Date(minute * 60_000L))
        }
        return lastFormattedTime
    }

    fun renderPageInto(
        target: Bitmap?,
        page: PageModel,
        spec: LayoutSpec,
        bookTitle: String = "",
        batteryPercent: Int? = null,
        overallProgress: Float = -1f,
        totalPagesInChapter: Int = 1,
        highlights: List<PageHighlightOverlay> = emptyList(),
        selection: TextSelectionRange? = null,
        ttsHighlightRange: IntRange? = null
    ): Bitmap {
        val w = max(1, spec.widthPx)
        val h = max(1, spec.heightPx)
        val bitmap = if (target != null && !target.isRecycled && target.width == w && target.height == h) {
            target
        } else {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        }
        val canvas = Canvas(bitmap)
        drawPage(
            canvas = canvas,
            page = page,
            spec = spec,
            bookTitle = bookTitle,
            batteryPercent = batteryPercent,
            overallProgress = overallProgress,
            totalPagesInChapter = totalPagesInChapter,
            highlights = highlights,
            selection = selection,
            ttsHighlightRange = ttsHighlightRange
        )
        return bitmap
    }

    fun drawPage(
        canvas: Canvas,
        page: PageModel,
        spec: LayoutSpec,
        bookTitle: String = "",
        batteryPercent: Int? = null,
        overallProgress: Float = -1f,
        totalPagesInChapter: Int = 1,
        highlights: List<PageHighlightOverlay> = emptyList(),
        selection: TextSelectionRange? = null,
        ttsHighlightRange: IntRange? = null
    ) {
        val w = spec.widthPx
        val h = spec.heightPx
        val isDark = isDarkColor(spec.backgroundColor)

        // 1. 背景色
        canvas.drawColor(spec.backgroundColor)

        // 2. 可选自定义背景图（低饱和/铺满）
        reusableBgBitmap?.takeIf { !it.isRecycled }?.let { bgBmp ->
            drawCenterCrop(canvas, bgBmp, w, h, alpha = if (isDark) 70 else 155)
        }

        // 3. 纸感肌理纹理（缓存 Shader，零每帧分配）
        PaperTextureHelper.drawPaperTexture(
            canvas = canvas,
            width = w,
            height = h,
            textureType = spec.config.paperTexture,
            strength = spec.config.paperTextureIntensity,
            isDark = isDark
        )

        // 4. 页眉与页脚（双栏中缝微阴影由 PageTurnRenderer 动态叠加，避免烤进翻动纸面）
        if (spec.config.showHeader) {
            drawHeader(canvas, spec, bookTitle, page.chapterTitle, isDark)
        }
        if (spec.config.showFooter) {
            drawFooter(canvas, spec, page, totalPagesInChapter, batteryPercent, overallProgress, isDark)
        }

        // 5. 正文栏绘制
        val colWidth = spec.columnWidthPx.toFloat()
        val colGap = spec.columnGapPx
        val contentTop = spec.contentTopPx
        val bodyTextSize = spec.bodyTextSizePx

        page.columns.forEachIndexed { colIdx, col ->
            val colLeft = spec.marginHorizontalPx + if (colIdx == 1) (colWidth + colGap) else 0f

            for (el in col.elements) {
                val top = contentTop + el.topPx
                when (el) {
                    is PageElement.SpacerElement -> Unit

                    is PageElement.DividerElement -> {
                        val centerY = top + el.heightPx * 0.5f
                        decorPaint.color = withAlpha(spec.secondaryColor, 95)
                        decorPaint.strokeWidth = max(1f, 0.8f * spec.density)
                        decorPaint.style = Paint.Style.STROKE
                        val inset = col.widthPx * 0.2f
                        canvas.drawLine(colLeft + inset, centerY, colLeft + col.widthPx - inset, centerY, decorPaint)
                    }

                    is PageElement.ImageElement -> {
                        drawImageElement(canvas, el, colLeft, top, col.widthPx.toFloat(), spec, isDark)
                    }

                    is PageElement.TextRun -> {
                        drawTextRun(
                            canvas = canvas,
                            run = el,
                            colLeft = colLeft,
                            top = top,
                            colWidth = col.widthPx,
                            spec = spec,
                            bodyTextSize = bodyTextSize,
                            highlights = highlights,
                            selection = selection,
                            ttsHighlightRange = ttsHighlightRange
                        )
                    }
                }
            }
        }

        // 6. 若本页存在脚注引用，底部轻量展示分隔预览
        if (page.footnotePreviews.isNotEmpty()) {
            drawFootnotePreviews(canvas, page, spec)
        }
    }

    private fun drawHeader(
        canvas: Canvas,
        spec: LayoutSpec,
        bookTitle: String,
        chapterTitle: String,
        isDark: Boolean
    ) {
        val text = if (spec.config.showChapterTitle && chapterTitle.isNotBlank()) {
            chapterTitle
        } else {
            bookTitle
        }
        if (text.isBlank()) return
        metaPaint.textSize = 11.5f * spec.scaledDensity
        metaPaint.color = withAlpha(spec.secondaryColor, if (isDark) 165 else 150)
        metaPaint.typeface = spec.typeface ?: Typeface.SERIF
        val baseline = spec.marginTopPx + 14f * spec.density
        val maxW = (spec.widthPx - spec.marginHorizontalPx * 2f).coerceAtLeast(80f)
        val clipped = ellipsize(text, metaPaint, maxW)
        canvas.drawText(clipped, spec.marginHorizontalPx, baseline, metaPaint)
    }

    private fun drawFooter(
        canvas: Canvas,
        spec: LayoutSpec,
        page: PageModel,
        totalPagesInChapter: Int,
        batteryPercent: Int?,
        overallProgress: Float,
        isDark: Boolean
    ) {
        val d = spec.density
        metaPaint.textSize = 11f * spec.scaledDensity
        metaPaint.color = withAlpha(spec.secondaryColor, 158)
        metaPaint.typeface = Typeface.SANS_SERIF
        metaPaint.fontFeatureSettings = "tnum"
        val baseline = spec.heightPx - spec.marginBottomPx - 8f * d
        val leftX = spec.marginHorizontalPx
        val rightX = spec.widthPx - spec.marginHorizontalPx

        var cursorX = leftX
        if (spec.config.showClock) {
            val timeStr = getCachedTimeString()
            canvas.drawText(timeStr, cursorX, baseline, metaPaint)
            cursorX += metaPaint.measureText(timeStr) + 9f * d
        }
        if (spec.config.showBattery && batteryPercent != null) {
            val clampedPct = batteryPercent.coerceIn(0, 100)
            cursorX = drawVectorBattery(
                canvas = canvas,
                startX = cursorX,
                baseline = baseline,
                percent = clampedPct,
                secondaryColor = spec.secondaryColor,
                isDark = isDark,
                density = d
            )
            cursorX += 4f * d
            val pctText = "$clampedPct%"
            if (clampedPct <= 20) {
                metaPaint.color = if (isDark) Color.argb(215, 232, 122, 122) else Color.argb(215, 194, 62, 62)
            }
            canvas.drawText(pctText, cursorX, baseline, metaPaint)
            metaPaint.color = withAlpha(spec.secondaryColor, 158)
        }

        // v3.3.0 页脚右侧自由组合：页码进度 / 本章剩余页数 / 全书总进度
        val rightParts = ArrayList<String>(3)
        if (spec.config.showProgress) {
            val pct = (page.progressInChapter * 100f).roundToInt().coerceIn(0, 100)
            rightParts.add("${page.pageIndex + 1}/$totalPagesInChapter")
            if (!spec.config.showOverallBookProgress) {
                rightParts.add("$pct%")
            }
        }
        if (spec.config.showRemainingChapterPages) {
            val remain = (totalPagesInChapter - (page.pageIndex + 1)).coerceAtLeast(0)
            rightParts.add(if (remain == 0) "本章末页" else "余${remain}页")
        }
        if (spec.config.showOverallBookProgress && overallProgress >= 0f) {
            val bookPct = String.format(java.util.Locale.US, "%.1f%%", (overallProgress * 100f).coerceIn(0f, 100f))
            rightParts.add("全书$bookPct")
        }
        if (rightParts.isNotEmpty()) {
            val rightText = rightParts.joinToString(" · ")
            val tw = metaPaint.measureText(rightText)
            canvas.drawText(rightText, rightX - tw, baseline, metaPaint)
        }
        metaPaint.fontFeatureSettings = null
    }

    /**
     * 极细 1dp 矢量电池轮廓图标（带比例填充与低电量柔和提示，零位图分配）。
     * 返回图标右边缘 X 坐标。
     */
    private fun drawVectorBattery(
        canvas: Canvas,
        startX: Float,
        baseline: Float,
        percent: Int,
        secondaryColor: Int,
        isDark: Boolean,
        density: Float
    ): Float {
        val bodyW = 18f * density
        val bodyH = 9.2f * density
        val capW = 1.6f * density
        val capH = 4.2f * density
        val capGap = 1f * density
        val strokeW = max(1f, 1f * density)
        val radius = 2.1f * density

        val fm = metaPaint.fontMetrics
        val textCenterY = baseline + (fm.ascent + fm.descent) * 0.5f
        val top = textCenterY - bodyH * 0.5f
        val bottom = top + bodyH
        val isLow = percent <= 20

        val outlineColor = if (isLow) {
            if (isDark) Color.argb(210, 232, 122, 122) else Color.argb(205, 194, 62, 62)
        } else {
            withAlpha(secondaryColor, 162)
        }
        val fillColor = if (isLow) {
            if (isDark) Color.argb(220, 238, 126, 126) else Color.argb(210, 202, 66, 66)
        } else {
            withAlpha(secondaryColor, 178)
        }

        // 外框 1dp 极细描边
        decorPaint.style = Paint.Style.STROKE
        decorPaint.strokeWidth = strokeW
        decorPaint.color = outlineColor
        batteryRect.set(startX, top, startX + bodyW, bottom)
        canvas.drawRoundRect(batteryRect, radius, radius, decorPaint)

        // 右侧正极小帽
        decorPaint.style = Paint.Style.FILL
        val capLeft = startX + bodyW + capGap
        val capTop = textCenterY - capH * 0.5f
        batteryRect.set(capLeft, capTop, capLeft + capW, capTop + capH)
        canvas.drawRoundRect(batteryRect, capW * 0.5f, capW * 0.5f, decorPaint)

        // 内部按比例填充
        val inset = 1.7f * density
        val innerMaxW = (bodyW - inset * 2f).coerceAtLeast(1f)
        val fillW = (innerMaxW * (percent / 100f)).coerceAtLeast(if (percent > 0) 1.5f * density else 0f)
        if (fillW > 0f) {
            decorPaint.color = fillColor
            batteryRect.set(
                startX + inset,
                top + inset,
                startX + inset + fillW,
                bottom - inset
            )
            canvas.drawRoundRect(batteryRect, 1f * density, 1f * density, decorPaint)
        }
        return capLeft + capW
    }

    private fun drawTextRun(
        canvas: Canvas,
        run: PageElement.TextRun,
        colLeft: Float,
        top: Float,
        colWidth: Int,
        spec: LayoutSpec,
        bodyTextSize: Float,
        highlights: List<PageHighlightOverlay>,
        selection: TextSelectionRange?,
        ttsHighlightRange: IntRange?
    ) {
        val textSize = bodyTextSize * run.fontSizeScale
        val paint = PageLayoutEngine.buildTextPaint(spec, textSize, run.isHeading, run.isCode)
        val lineSpacing = when {
            run.isHeading -> 1.32f
            run.isCode -> 1.38f
            run.isQuote -> spec.config.lineHeightMultiplier * 0.96f
            else -> spec.config.lineHeightMultiplier
        }

        var drawLeft = colLeft
        var layoutWidth = colWidth
        if (run.isQuote) {
            val barPad = 14f * spec.density
            decorPaint.style = Paint.Style.FILL
            decorPaint.color = withAlpha(spec.accentColor, 155)
            canvas.drawRoundRect(
                colLeft + 1f * spec.density,
                top + 2f * spec.density,
                colLeft + 3.8f * spec.density,
                top + run.heightPx - 2f * spec.density,
                2f * spec.density,
                2f * spec.density,
                decorPaint
            )
            drawLeft += barPad
            layoutWidth = (colWidth - barPad.roundToInt()).coerceAtLeast(80)
            paint.color = withAlpha(spec.textColor, 215)
        } else if (run.isCode) {
            val pad = 10f * spec.density
            decorPaint.style = Paint.Style.FILL
            decorPaint.color = withAlpha(spec.secondaryColor, 28)
            canvas.drawRoundRect(
                colLeft,
                top,
                colLeft + colWidth,
                top + run.heightPx,
                8f * spec.density,
                8f * spec.density,
                decorPaint
            )
            drawLeft += pad
            layoutWidth = (colWidth - (pad * 2).roundToInt()).coerceAtLeast(60)
        }

        // 章节开头主标题：按 3 档精修艺术风格渲染（经典书卷 / 留白文艺 / 利落简排）
        if (run.isChapterOpeningHeading) {
            drawChapterOpeningHeading(
                canvas = canvas,
                run = run,
                colLeft = colLeft,
                top = top,
                colWidth = colWidth,
                spec = spec,
                bodyTextSize = bodyTextSize,
                titlePaint = paint
            )
            return
        }

        val useMicro = spec.config.chineseMicroTypographyEnabled && !run.isHeading && !run.isCode
        val isPoetry = spec.config.textLayoutPreset == com.luminaread.app.data.prefs.TextLayoutPreset.POETRY_SCRIPT
        val wantJustify = spec.config.justifyText && run.align == BlockAlign.JUSTIFY && !run.isHeading && !run.isCode && !isPoetry

        canvas.save()
        canvas.translate(drawLeft, if (run.isCode) top + 7f * spec.density else top)

        val runStart = run.charOffsetInChapter
        val runEnd = runStart + run.text.length

        if (useMicro) {
            val mLayout = ChineseTypesetter.layoutWithPaint(
                text = run.text,
                paint = paint,
                widthPx = layoutWidth,
                lineSpacingMult = lineSpacing,
                align = run.align,
                indentPx = run.indentPx,
                justify = wantJustify,
                forceJustifyLastLine = run.isContinuedAtEnd
            )
            for (hl in highlights) {
                if (hl.endOffset <= runStart || hl.startOffset >= runEnd) continue
                val localS = (max(hl.startOffset, runStart) - runStart).coerceIn(0, run.text.length)
                val localE = (min(hl.endOffset, runEnd) - runStart).coerceIn(localS, run.text.length)
                if (localE > localS) {
                    drawMicroRangeOverlay(canvas, mLayout, localS, localE, hl.colorInt, hl.style, spec.density)
                }
            }
            if (selection != null && selection.endOffset > runStart && selection.startOffset < runEnd) {
                val localS = (max(selection.startOffset, runStart) - runStart).coerceIn(0, run.text.length)
                val localE = (min(selection.endOffset, runEnd) - runStart).coerceIn(localS, run.text.length)
                if (localE > localS) {
                    drawMicroRangeOverlay(
                        canvas,
                        mLayout,
                        localS,
                        localE,
                        withAlpha(spec.accentColor, 95),
                        "HIGHLIGHT",
                        spec.density
                    )
                }
            }
            if (ttsHighlightRange != null && !ttsHighlightRange.isEmpty()) {
                val ttsStart = ttsHighlightRange.first
                val ttsEnd = ttsHighlightRange.last + 1
                if (ttsEnd > runStart && ttsStart < runEnd) {
                    val localS = (max(ttsStart, runStart) - runStart).coerceIn(0, run.text.length)
                    val localE = (min(ttsEnd, runEnd) - runStart).coerceIn(localS, run.text.length)
                    if (localE > localS) {
                        drawMicroRangeOverlay(canvas, mLayout, localS, localE, withAlpha(spec.accentColor, 48), "HIGHLIGHT", spec.density)
                        drawMicroRangeOverlay(canvas, mLayout, localS, localE, withAlpha(spec.accentColor, 185), "UNDERLINE", spec.density)
                    }
                }
            }
            ChineseTypesetter.drawLayout(
                canvas = canvas,
                layout = mLayout,
                basePaint = paint,
                spans = run.spans,
                accentColor = spec.accentColor
            )
            canvas.restore()
            return
        }

        val layout = PageLayoutEngine.buildStaticLayout(
            text = run.text,
            spans = run.spans,
            paint = paint,
            width = layoutWidth,
            lineSpacingMult = lineSpacing,
            align = run.align,
            indentPx = run.indentPx,
            justify = wantJustify,
            accentColor = spec.accentColor
        )

        for (hl in highlights) {
            if (hl.endOffset <= runStart || hl.startOffset >= runEnd) continue
            val localS = (max(hl.startOffset, runStart) - runStart).coerceIn(0, run.text.length)
            val localE = (min(hl.endOffset, runEnd) - runStart).coerceIn(localS, run.text.length)
            if (localE > localS) {
                drawRangeOverlay(canvas, layout, localS, localE, hl.colorInt, hl.style, spec.density)
            }
        }

        if (selection != null && selection.endOffset > runStart && selection.startOffset < runEnd) {
            val localS = (max(selection.startOffset, runStart) - runStart).coerceIn(0, run.text.length)
            val localE = (min(selection.endOffset, runEnd) - runStart).coerceIn(localS, run.text.length)
            if (localE > localS) {
                drawRangeOverlay(
                    canvas,
                    layout,
                    localS,
                    localE,
                    withAlpha(spec.accentColor, 95),
                    "HIGHLIGHT",
                    spec.density
                )
            }
        }

        // TTS 当前朗读句实时柔光底纹 + 强调色底线
        if (ttsHighlightRange != null && !ttsHighlightRange.isEmpty()) {
            val ttsStart = ttsHighlightRange.first
            val ttsEnd = ttsHighlightRange.last + 1
            if (ttsEnd > runStart && ttsStart < runEnd) {
                val localS = (max(ttsStart, runStart) - runStart).coerceIn(0, run.text.length)
                val localE = (min(ttsEnd, runEnd) - runStart).coerceIn(localS, run.text.length)
                if (localE > localS) {
                    drawRangeOverlay(
                        canvas,
                        layout,
                        localS,
                        localE,
                        withAlpha(spec.accentColor, 48),
                        "HIGHLIGHT",
                        spec.density
                    )
                    drawRangeOverlay(
                        canvas,
                        layout,
                        localS,
                        localE,
                        withAlpha(spec.accentColor, 185),
                        "UNDERLINE",
                        spec.density
                    )
                }
            }
        }

        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawChapterOpeningHeading(
        canvas: Canvas,
        run: PageElement.TextRun,
        colLeft: Float,
        top: Float,
        colWidth: Int,
        spec: LayoutSpec,
        bodyTextSize: Float,
        titlePaint: android.text.TextPaint
    ) {
        val style = spec.config.chapterTitleStyle
        val d = spec.density
        if (style == com.luminaread.app.data.prefs.ChapterTitleStyle.CLASSIC_BOOK) {
            val (prefix, bodyTitle) = ChineseTypesetter.splitChapterHeading(run.text)
            val cx = colLeft + colWidth * 0.5f

            // 出版级卷首留白 + 极细 0.5dp 极淡眉线
            val topRuleY = top + 5f * d
            val topRuleSpan = min(colWidth * 0.28f, 84f * d)
            decorPaint.style = Paint.Style.STROKE
            decorPaint.strokeWidth = max(0.8f, 0.5f * d)
            decorPaint.color = withAlpha(spec.secondaryColor, 54)
            canvas.drawLine(cx - topRuleSpan * 0.5f, topRuleY, cx + topRuleSpan * 0.5f, topRuleY, decorPaint)

            var y = top + 14f * d
            if (prefix != null) {
                val prefixPaint = android.text.TextPaint(titlePaint).apply {
                    textSize = bodyTextSize * 0.78f
                    color = withAlpha(spec.accentColor, 215)
                    letterSpacing = 0.16f
                    isFakeBoldText = false
                }
                val pw = prefixPaint.measureText(prefix)
                val fm = prefixPaint.fontMetrics
                canvas.drawText(prefix, cx - pw * 0.5f, y - fm.ascent, prefixPaint)
                y += bodyTextSize * 1.12f + 5f * d
            }
            val innerW = (colWidth * 0.92f).roundToInt().coerceAtLeast(80)
            val titleLayout = PageLayoutEngine.buildStaticLayout(
                text = bodyTitle.ifBlank { run.text },
                spans = emptyList(),
                paint = titlePaint,
                width = innerW,
                lineSpacingMult = 1.28f,
                align = BlockAlign.CENTER,
                indentPx = 0f,
                justify = false
            )
            canvas.save()
            canvas.translate(colLeft + (colWidth - innerW) * 0.5f, y)
            titleLayout.draw(canvas)
            canvas.restore()

            // 对称书卷细线 + 中央精致墨菱装饰
            val ornamentY = y + titleLayout.height.toFloat() + 10f * d
            val lineSpan = min(colWidth * 0.24f, 68f * d)
            val gap = 9f * d
            decorPaint.style = Paint.Style.STROKE
            decorPaint.strokeWidth = max(1f, 0.85f * d)
            decorPaint.color = withAlpha(spec.secondaryColor, 92)
            canvas.drawLine(cx - gap - lineSpan, ornamentY, cx - gap, ornamentY, decorPaint)
            canvas.drawLine(cx + gap, ornamentY, cx + gap + lineSpan, ornamentY, decorPaint)

            decorPaint.style = Paint.Style.FILL
            decorPaint.color = withAlpha(spec.accentColor, 175)
            val r = 2.6f * d
            canvas.save()
            canvas.translate(cx, ornamentY)
            canvas.rotate(45f)
            canvas.drawRect(-r, -r, r, r, decorPaint)
            canvas.restore()
        } else if (style == com.luminaread.app.data.prefs.ChapterTitleStyle.MINIMAL_MAGAZINE) {
            // 留白文艺：左对齐精致眉标 + 大方清晰主标题 + 左侧极简短细线
            val (prefix, bodyTitle) = ChineseTypesetter.splitChapterHeading(run.text)
            var y = top + 12f * d
            if (prefix != null) {
                val prefixPaint = android.text.TextPaint(titlePaint).apply {
                    textSize = bodyTextSize * 0.74f
                    color = withAlpha(spec.accentColor, 205)
                    letterSpacing = 0.14f
                    isFakeBoldText = false
                }
                val fm = prefixPaint.fontMetrics
                canvas.drawText(prefix, colLeft, y - fm.ascent, prefixPaint)
                y += bodyTextSize * 1.05f + 7f * d
            }
            val titleLayout = PageLayoutEngine.buildStaticLayout(
                text = bodyTitle.ifBlank { run.text },
                spans = emptyList(),
                paint = titlePaint,
                width = colWidth,
                lineSpacingMult = 1.28f,
                align = BlockAlign.START,
                indentPx = 0f,
                justify = false
            )
            canvas.save()
            canvas.translate(colLeft, y)
            titleLayout.draw(canvas)
            canvas.restore()

            val lineY = y + titleLayout.height.toFloat() + 11f * d
            val shortLen = min(colWidth * 0.22f, 44f * d)
            decorPaint.style = Paint.Style.FILL
            decorPaint.color = withAlpha(spec.accentColor, 185)
            canvas.drawRoundRect(
                colLeft,
                lineY - 1.1f * d,
                colLeft + shortLen,
                lineY + 1.1f * d,
                1.1f * d,
                1.1f * d,
                decorPaint
            )
        } else {
            // COMPACT_NOVEL（利落简排）：精致章号圆角微徽标 + 紧凑清晰主标题
            val (prefix, bodyTitle) = ChineseTypesetter.splitChapterHeading(run.text)
            var y = top + 4f * d
            if (prefix != null) {
                val pillPaint = android.text.TextPaint(titlePaint).apply {
                    textSize = bodyTextSize * 0.68f
                    color = withAlpha(spec.accentColor, 230)
                    letterSpacing = 0.06f
                    isFakeBoldText = true
                }
                val textW = pillPaint.measureText(prefix)
                val fm = pillPaint.fontMetrics
                val textH = fm.descent - fm.ascent
                val padH = 8f * d
                val padV = 3f * d
                val pillW = textW + padH * 2f
                val pillH = textH + padV * 2f
                val radius = pillH * 0.5f

                decorPaint.style = Paint.Style.FILL
                decorPaint.color = withAlpha(spec.accentColor, 28)
                canvas.drawRoundRect(colLeft, y, colLeft + pillW, y + pillH, radius, radius, decorPaint)

                decorPaint.style = Paint.Style.STROKE
                decorPaint.strokeWidth = max(1f, 0.7f * d)
                decorPaint.color = withAlpha(spec.accentColor, 85)
                canvas.drawRoundRect(colLeft, y, colLeft + pillW, y + pillH, radius, radius, decorPaint)

                canvas.drawText(prefix, colLeft + padH, y + padV - fm.ascent, pillPaint)
                y += bodyTextSize * 1.12f + 8f * d
            }
            val titleLayout = PageLayoutEngine.buildStaticLayout(
                text = bodyTitle.ifBlank { run.text },
                spans = emptyList(),
                paint = titlePaint,
                width = colWidth,
                lineSpacingMult = 1.26f,
                align = BlockAlign.START,
                indentPx = 0f,
                justify = false
            )
            canvas.save()
            canvas.translate(colLeft, y)
            titleLayout.draw(canvas)
            canvas.restore()
        }
    }

    private fun drawMicroRangeOverlay(
        canvas: Canvas,
        layout: ChineseTypesetter.MicroTypesetLayout,
        start: Int,
        end: Int,
        colorInt: Int,
        style: String,
        density: Float
    ) {
        if (layout.lines.isEmpty()) return
        val startLine = layout.getLineForOffset(start)
        val endLine = layout.getLineForOffset(max(start, end - 1))

        for (line in startLine..endLine) {
            val lineS = if (line == startLine) start else layout.getLineStart(line)
            val lineE = if (line == endLine) end else layout.getLineEnd(line)
            val x1 = layout.getPrimaryHorizontal(lineS)
            val x2 = if (line == endLine && lineE < layout.getLineEnd(line)) {
                layout.getPrimaryHorizontal(lineE)
            } else {
                layout.getLineRight(line)
            }
            val left = min(x1, x2)
            val right = max(x1, x2).coerceAtLeast(left + 4f)
            val glyphTop = layout.getLineGlyphTop(line)
            val glyphBottom = layout.getLineGlyphBottom(line)
            val lineBottom = layout.getLineBottom(line)
            drawStyledOverlaySegment(canvas, left, right, glyphTop, glyphBottom, lineBottom, colorInt, style, density)
        }
    }

    private fun drawRangeOverlay(
        canvas: Canvas,
        layout: StaticLayout,
        start: Int,
        end: Int,
        colorInt: Int,
        style: String,
        density: Float
    ) {
        val startLine = layout.getLineForOffset(start)
        val endLine = layout.getLineForOffset(max(start, end - 1))
        val fm = layout.paint.fontMetrics

        for (line in startLine..endLine) {
            val lineS = if (line == startLine) start else layout.getLineStart(line)
            val lineE = if (line == endLine) end else layout.getLineEnd(line)
            val x1 = layout.getPrimaryHorizontal(lineS)
            val x2 = if (line == endLine && lineE < layout.getLineEnd(line)) {
                layout.getPrimaryHorizontal(lineE)
            } else {
                layout.getLineRight(line)
            }
            val left = min(x1, x2)
            val right = max(x1, x2).coerceAtLeast(left + 4f)
            val lineTop = layout.getLineTop(line).toFloat()
            val lineBottom = layout.getLineBottom(line).toFloat()
            val baseline = layout.getLineBaseline(line).toFloat()
            val glyphTop = (baseline + fm.ascent).coerceAtLeast(lineTop)
            val glyphBottom = (baseline + fm.descent).coerceIn(glyphTop + 2f, lineBottom)
            drawStyledOverlaySegment(canvas, left, right, glyphTop, glyphBottom, lineBottom, colorInt, style, density)
        }
    }

    /**
     * 统一绘制单行标注叠层（严格锚定真实字身边界 [glyphTop, glyphBottom]，与行间距解耦）：
     * - `WAVY`：平滑二次贝塞尔正弦波浪线（紧贴字底下方 1.5dp，绝不悬空掉到下一行）；
     * - `UNDERLINE`：圆头出版级细下划线（紧贴字底下方 1.4dp）；
     * - `HIGHLIGHT`：水彩笔轻柔压边（围绕字身居中覆盖 ~72% 高度，无论行距多大都不偏下）。
     */
    private fun drawStyledOverlaySegment(
        canvas: Canvas,
        left: Float,
        right: Float,
        glyphTop: Float,
        glyphBottom: Float,
        lineBottom: Float,
        colorInt: Int,
        style: String,
        density: Float
    ) {
        when {
            style.equals("WAVY", ignoreCase = true) -> {
                val baseY = EditorialOverlayGeometry.computeUnderlineY(glyphBottom, lineBottom, density, isWavy = true)
                val segments = EditorialOverlayGeometry.buildWavyQuadSegments(left, right, baseY, density)
                if (segments.isEmpty()) return
                wavyPath.reset()
                wavyPath.moveTo(left, baseY)
                for (seg in segments) {
                    wavyPath.quadTo(seg.ctrlX, seg.ctrlY, seg.endX, seg.endY)
                }
                highlightPaint.style = Paint.Style.STROKE
                highlightPaint.strokeCap = Paint.Cap.ROUND
                highlightPaint.strokeJoin = Paint.Join.ROUND
                highlightPaint.strokeWidth = max(1.35f, 1.5f * density)
                highlightPaint.color = colorInt
                canvas.drawPath(wavyPath, highlightPaint)
            }

            style.equals("UNDERLINE", ignoreCase = true) -> {
                val y = EditorialOverlayGeometry.computeUnderlineY(glyphBottom, lineBottom, density, isWavy = false)
                highlightPaint.style = Paint.Style.STROKE
                highlightPaint.strokeCap = Paint.Cap.ROUND
                highlightPaint.strokeWidth = max(1.5f, 1.75f * density)
                highlightPaint.color = colorInt
                canvas.drawLine(left, y, right, y, highlightPaint)
            }

            else -> {
                val (barTop, barBottom) = EditorialOverlayGeometry.computeWatercolorBounds(glyphTop, glyphBottom, density)
                val barHeight = (barBottom - barTop).coerceAtLeast(2f)
                val radius = min(4.5f * density, barHeight * 0.30f)
                val padX = 1.1f * density

                // 外层柔水彩泛晕
                highlightPaint.style = Paint.Style.FILL
                val baseAlpha = Color.alpha(colorInt)
                highlightPaint.color = withAlpha(colorInt, (baseAlpha * 0.72f).roundToInt().coerceIn(18, 255))
                selectionRect.set(left - padX, barTop, right + padX, barBottom)
                canvas.drawRoundRect(selectionRect, radius, radius, highlightPaint)

                // 内层字身水彩压边（微缩 1.2dp 柔边叠色，呈现真实水彩笔触层次）
                val edgeInsetY = min(1.2f * density, barHeight * 0.14f)
                highlightPaint.color = withAlpha(colorInt, (baseAlpha * 0.56f).roundToInt().coerceIn(16, 255))
                selectionRect.set(left, barTop + edgeInsetY, right, barBottom - edgeInsetY)
                canvas.drawRoundRect(selectionRect, radius * 0.85f, radius * 0.85f, highlightPaint)
            }
        }
    }

    private fun drawImageElement(
        canvas: Canvas,
        el: PageElement.ImageElement,
        colLeft: Float,
        top: Float,
        colWidth: Float,
        spec: LayoutSpec,
        isDark: Boolean
    ) {
        val captionReserve = if (!el.caption.isNullOrBlank()) spec.bodyTextSizePx * 1.8f else 0f
        val imgH = (el.heightPx - captionReserve).coerceAtLeast(24f)
        val left = colLeft + (colWidth - el.widthPx) * 0.5f
        imgDstRect.set(left, top, left + el.widthPx, top + imgH)

        val bmp = loadImageBitmap(el.path)
        if (bmp != null && !bmp.isRecycled && bmp.width > 0 && bmp.height > 0) {
            val bw = bmp.width.toFloat()
            val bh = bmp.height.toFloat()
            val boxW = el.widthPx.coerceAtLeast(1f)
            val boxH = imgH.coerceAtLeast(1f)
            val scale = min(boxW / bw, boxH / bh)
            val fitW = bw * scale
            val fitH = bh * scale
            val fitLeft = colLeft + (colWidth - fitW) * 0.5f
            val fitTop = top + (boxH - fitH) * 0.5f
            imgDstRect.set(fitLeft, fitTop, fitLeft + fitW, fitTop + fitH)
            imgPaint.colorFilter = PaperTextureHelper.imageColorFilter(isDark, spec.config.softenImagesInDarkMode)
            canvas.drawBitmap(bmp, null, imgDstRect, imgPaint)
            imgPaint.colorFilter = null
        } else {
            decorPaint.style = Paint.Style.FILL
            decorPaint.color = withAlpha(spec.secondaryColor, 26)
            canvas.drawRoundRect(imgDstRect, 8f * spec.density, 8f * spec.density, decorPaint)
        }

        if (!el.caption.isNullOrBlank()) {
            metaPaint.textSize = 12f * spec.scaledDensity
            metaPaint.color = withAlpha(spec.secondaryColor, 185)
            val tw = metaPaint.measureText(el.caption)
            val cx = colLeft + (colWidth - tw) * 0.5f
            canvas.drawText(el.caption, cx, imgDstRect.bottom + spec.bodyTextSizePx * 1.15f, metaPaint)
        }
    }

    private fun drawFootnotePreviews(canvas: Canvas, page: PageModel, spec: LayoutSpec) {
        val previews = page.footnotePreviews
        if (previews.isEmpty()) return
        metaPaint.textSize = 10.5f * spec.scaledDensity
        metaPaint.color = withAlpha(spec.secondaryColor, 195)
        val maxW = spec.widthPx - spec.marginHorizontalPx * 2f
        val lineStep = 14f * spec.density
        val visible = previews.take(2)
        val baseY = spec.heightPx - spec.marginBottomPx - spec.footerReservePx - 14f * spec.density
        visible.forEachIndexed { idx, preview ->
            val y = baseY - (visible.lastIndex - idx) * lineStep
            val suffix = if (idx == visible.lastIndex && previews.size > 2) " (+${previews.size - 2} 注释，轻点查看)" else ""
            val line = ellipsize("[${preview.label}] ${preview.text}$suffix", metaPaint, maxW)
            canvas.drawText(line, spec.marginHorizontalPx, y, metaPaint)
        }
    }

    private fun loadImageBitmap(path: String): Bitmap? {
        val cacheKey = "$bookId::$path"
        imageCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }
        val file = imageFileResolver(path) ?: return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            val maxDim = 1440
            while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)?.also { imageCache.put(cacheKey, it) }
        }.getOrNull()
    }

    private fun drawCenterCrop(canvas: Canvas, bitmap: Bitmap, targetW: Int, targetH: Int, alpha: Int) {
        val bw = bitmap.width
        val bh = bitmap.height
        if (bw <= 0 || bh <= 0) return
        val scale = max(targetW.toFloat() / bw, targetH.toFloat() / bh)
        val cropW = (targetW / scale).roundToInt()
        val cropH = (targetH / scale).roundToInt()
        val left = (bw - cropW) / 2
        val top = (bh - cropH) / 2
        srcRect.set(left, top, left + cropW, top + cropH)
        imgDstRect.set(0f, 0f, targetW.toFloat(), targetH.toFloat())
        imgPaint.alpha = alpha
        canvas.drawBitmap(bitmap, srcRect, imgDstRect, imgPaint)
        imgPaint.alpha = 255
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, max(1, end)) + "…"
    }

    companion object {
        fun isDarkColor(color: Int): Boolean {
            val lum = (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0
            return lum < 0.45
        }

        fun withAlpha(color: Int, alpha: Int): Int {
            return Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
        }
    }
}

/**
 * 5 种纯原生 120Hz 零每帧分配翻页动效合成渲染器（v2.1.0 全面重构）：
 * - 全程使用预分配单位 `LinearGradient` + `Shader.setLocalMatrix(shaderMatrix)`，翻页动画期间 **0 Shader / 0 数组分配**；
 * - [PageTurnEffect.CURL]：
 *   - 双栏模式：8 段细分软纸弧面网格（`setPolyToPoly` 连续无缝切片，0 `clipPath`）绕书脊 180° 柔性翻页 + 柱面动态受光；
 *   - 单栏模式：指尖跟随斜角贝塞尔卷页 + 沿任意角度折线精确轴对称背面透字 + 4 层 density 自适应光学阴影；
 * - [PageTurnEffect.COVER]：下层页 3% 视差 + 景深软暗遮罩 + density 自适应多阶边缘立体投影；
 * - [PageTurnEffect.SLIDE]：精致 8dp 页缝柔暗过渡带，彻底消除相邻两页文字粘连；
 * - [PageTurnEffect.FADE]：非对称错峰微缩放清透过渡，根治半程双影重字。
 */
class PageTurnRenderer {

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val backTintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val creasePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val spinePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val foldPath = Path()
    private val backPath = Path()
    private val reflectMatrix = Matrix()
    private val flipMatrix = Matrix()
    private val shaderMatrix = Matrix()
    private val srcPoly = FloatArray(8)
    private val dstPoly = FloatArray(8)

    // 标准化单位 Shader 模板（0..1），单帧不同绘制通道各持独立实例，杜绝同帧多次 setLocalMatrix 触发 SkShader 状态冲突与分配
    private val unitShadowShader = createUnitShadowShader()
    private val unitSpineLeftShader = createUnitShadowShader()
    private val unitSpineRightShader = createUnitShadowShader()
    private val unitCastShadowShader = createUnitShadowShader()

    private fun createUnitShadowShader(): LinearGradient = LinearGradient(
        0f, 0f, 1f, 0f,
        intArrayOf(
            Color.argb(255, 0, 0, 0),
            Color.argb(122, 0, 0, 0),
            Color.argb(38, 0, 0, 0),
            Color.TRANSPARENT
        ),
        floatArrayOf(0f, 0.28f, 0.65f, 1f),
        Shader.TileMode.CLAMP
    )

    private val unitGutterShader = LinearGradient(
        0f, 0f, 1f, 0f,
        intArrayOf(
            Color.TRANSPARENT,
            Color.argb(175, 0, 0, 0),
            Color.argb(175, 0, 0, 0),
            Color.TRANSPARENT
        ),
        floatArrayOf(0f, 0.44f, 0.56f, 1f),
        Shader.TileMode.CLAMP
    )

    // 纸背卷筒曲面光照（左缘暗槽 -> 拱顶高光脊 -> 折线柔影），分别预分配深/浅色两套
    private val unitCylinderLightShader = LinearGradient(
        0f, 0f, 1f, 0f,
        intArrayOf(
            Color.argb(58, 0, 0, 0),
            Color.argb(16, 0, 0, 0),
            Color.argb(72, 255, 255, 255),
            Color.argb(22, 255, 255, 255),
            Color.argb(66, 0, 0, 0)
        ),
        floatArrayOf(0f, 0.14f, 0.36f, 0.72f, 1f),
        Shader.TileMode.CLAMP
    )

    private val unitCylinderDarkShader = LinearGradient(
        0f, 0f, 1f, 0f,
        intArrayOf(
            Color.argb(104, 0, 0, 0),
            Color.argb(28, 0, 0, 0),
            Color.argb(46, 255, 255, 255),
            Color.argb(18, 255, 255, 255),
            Color.argb(118, 0, 0, 0)
        ),
        floatArrayOf(0f, 0.14f, 0.36f, 0.72f, 1f),
        Shader.TileMode.CLAMP
    )

    private val spineStops = floatArrayOf(0f, 0.46f, 0.54f, 1f)
    private val focusStops = FloatArray(6)
    private val focusColors = IntArray(6)

    // 缓存动态双栏书脊阴影 Shader 与聚光灯渐变 Shader（静止帧零分配）
    private var cachedSpineShader: LinearGradient? = null
    private var cachedSpineWidth: Float = -1f
    private var cachedSpineIsDark: Boolean = false
    private var cachedSpineDensity: Float = -1f
    private var cachedFocusShader: LinearGradient? = null
    private var cachedFocusHeight: Float = -1f
    private var cachedFocusCenter: Float = -1f
    private var cachedFocusIsDark: Boolean = false

    companion object {
        private const val DUAL_CURVE_STRIPS = 8

        /**
         * 仅在双栏对开且选择「仿真翻页」时绘制拟物书脊中缝阴影；
         * 覆盖/平移/淡入/无动画模式下保持干净纸面，避免生硬阴影破坏视觉一致性。
         */
        internal fun shouldDrawDualColumnSpineShadow(
            isDualColumn: Boolean,
            effect: PageTurnEffect
        ): Boolean = isDualColumn && effect == PageTurnEffect.CURL

        /**
         * 双栏仿真翻页（CURL）单条带纯硬件矩形裁剪范围计算：
         * 严格把第 i 个弧面条带锁死在自身 [stripLeft, stripRight] 并钳制于当前半屏 [clipLeft, clipRight]，
         * 彻底根治 `drawBitmap(bitmap, flipMatrix)` 未按条带裁剪导致左半页文字倒灌串台至书脊右侧的 Bug。
         */
        internal fun computeDualCurveStripClipBounds(
            x0: Float,
            padX1: Float,
            clipLeft: Float,
            clipRight: Float
        ): Pair<Float, Float> {
            val left = min(x0, padX1).coerceIn(clipLeft, clipRight)
            val right = max(x0, padX1).coerceIn(clipLeft, clipRight)
            return left to right
        }

        /**
         * 双栏仿真翻页（CURL）跨 90° 中线 $C^1$ 连续阴影权重：
         * - `halfPageWeight = |sin(2πp)|`：0°→0、45°→1、**90° 中线精确归零**、135°→1、180°→0，
         *   彻底消除翻越中缝瞬间左右半屏暗度从 100% 跳变到另一侧的闪屏 Bug；
         * - `centerSpineWeight = sin(πp)`：独立控制中缝竖页对称脊影，90° 竖起瞬间自然无缝接力，不受 `halfSpan < 2f` 提前返回丢帧影响。
         */
        internal fun computeDualFlipShadowWeights(progress: Float): Pair<Float, Float> {
            val p = progress.coerceIn(0f, 1f)
            val halfPageWeight = abs(sin(p * 2.0 * PI)).toFloat()
            val centerSpineWeight = sin(p * PI).toFloat()
            return halfPageWeight to centerSpineWeight
        }

        /**
         * 双栏仿真翻页按当前半页投影宽度自适应细分条带数：
         * 在 90° 中线附近半页极窄时自动降段，避免 8 条 1~2px 亚像素透视梯形互相重叠闪烁。
         */
        internal fun computeDualCurveStripCount(halfSpanPx: Float): Int = when {
            halfSpanPx < 10f -> 1
            halfSpanPx < 24f -> 2
            halfSpanPx < 56f -> 4
            else -> DUAL_CURVE_STRIPS
        }

        /**
         * 单栏拟真 3D 整页书脊翻页按当前可见页宽自适应细分条带数（最多 10 段柔滑弧面，极窄时平滑降段防透视抖动）。
         */
        internal fun computeSingleBookStripCount(pageSpanPx: Float): Int = when {
            pageSpanPx < 14f -> 1
            pageSpanPx < 36f -> 3
            pageSpanPx < 84f -> 6
            else -> 10
        }

        /**
         * 单栏拟真 3D 整页书脊翻页纯几何度量（供渲染与 JVM 单元测试共享，保障起止零跳变与无窄纸带伪影）。
         */
        internal data class SingleBookFlipMetrics(
            val effectiveProgress: Float,
            val openFraction: Float,
            val pageSpanPx: Float,
            val bellWeight: Float,
            val maxArchLiftPx: Float,
            val stripCount: Int
        )

        internal fun computeSingleBookFlipMetrics(
            progress: Float,
            isForward: Boolean,
            width: Float,
            height: Float
        ): SingleBookFlipMetrics {
            val t = (if (isForward) progress else (1f - progress)).coerceIn(0f, 1f)
            val openFrac = cos(t * PI * 0.5).toFloat().coerceIn(0f, 1f)
            val pageSpan = (width * openFrac).coerceIn(0f, width.coerceAtLeast(0f))
            val bell = sin(t * PI).toFloat().coerceIn(0f, 1f)
            val archSmooth = bell * bell * (3f - 2f * bell)
            val maxArchLift = (height.coerceAtLeast(0f) * 0.032f) * archSmooth
            return SingleBookFlipMetrics(
                effectiveProgress = t,
                openFraction = openFrac,
                pageSpanPx = pageSpan,
                bellWeight = bell,
                maxArchLiftPx = maxArchLift,
                stripCount = computeSingleBookStripCount(pageSpan)
            )
        }

        /**
         * 仅在双栏仿真翻页（CURL）下于左右外页口绘制 3 层极淡纸页叠线；
         * 单栏及非 CURL 翻页模式严守纯纸洁净红线，绝不出现多余线条。
         */
        internal fun shouldDrawDualColumnForeEdgeLines(
            isDualColumn: Boolean,
            effect: PageTurnEffect
        ): Boolean = isDualColumn && effect == PageTurnEffect.CURL

        /**
         * 单栏仿真翻页背面油墨微透联动策略：
         * - 复古新闻纸（NEWSPRINT）在 100% 不透明实心纸背上叠加极微（~6%）反面油墨印痕；
         * - 宣纸 / 棉纸 / 亚麻 / 纯色纸面保持 100% 纯净实心厚纸背（零透字、零背面位图重绘开销）。
         */
        internal fun shouldDrawCurlBackBleedThrough(paperTexture: PaperTextureType): Boolean =
            paperTexture == PaperTextureType.NEWSPRINT

        /**
         * 计算 100% 不透明（alpha = 255）的实体书纸背底色，彻底根治半透明“塑料膜透视”现象：
         * - 浅色纸面：微暖加深 ~4.5% 还原真实厚书纸背面；
         * - 深色/OLED 纸面：微柔提亮 ~5% 保证暗黑背景下翻起纸张立体可见。
         */
        internal fun resolveRealPaperBackColor(paperColor: Int, isDark: Boolean): Int {
            val r = (paperColor ushr 16) and 0xFF
            val g = (paperColor ushr 8) and 0xFF
            val b = paperColor and 0xFF
            val outR: Int
            val outG: Int
            val outB: Int
            if (isDark) {
                outR = (r + ((255 - r) * 0.055f)).roundToInt().coerceIn(14, 255)
                outG = (g + ((255 - g) * 0.055f)).roundToInt().coerceIn(14, 255)
                outB = (b + ((255 - b) * 0.055f)).roundToInt().coerceIn(16, 255)
            } else {
                outR = (r * 0.958f).roundToInt().coerceIn(0, 255)
                outG = (g * 0.952f).roundToInt().coerceIn(0, 255)
                outB = (b * 0.938f).roundToInt().coerceIn(0, 255)
            }
            return (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
        }
    }

    private fun applyUnitLinearGradient(
        paint: Paint,
        shader: LinearGradient,
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        alpha: Int = 255
    ): Boolean {
        val dx = x1 - x0
        val dy = y1 - y0
        val len = kotlin.math.hypot(dx, dy)
        if (len < 0.5f || alpha <= 0) return false
        val angleDeg = (atan2(dy, dx) * (180.0 / PI)).toFloat()
        shaderMatrix.reset()
        shaderMatrix.setScale(len, 1f)
        shaderMatrix.postRotate(angleDeg)
        shaderMatrix.postTranslate(x0, y0)
        shader.setLocalMatrix(shaderMatrix)
        paint.shader = shader
        paint.alpha = alpha.coerceIn(0, 255)
        return true
    }

    fun drawTransition(
        canvas: Canvas,
        width: Float,
        height: Float,
        currentBitmap: Bitmap?,
        targetBitmap: Bitmap?,
        effect: PageTurnEffect,
        progress: Float,
        isForward: Boolean,
        touchY: Float,
        paperColor: Int,
        paperTexture: PaperTextureType = PaperTextureType.RICE_PAPER,
        isDualColumn: Boolean = false,
        density: Float = 2f
    ) {
        val p = progress.coerceIn(0f, 1f)
        if (currentBitmap == null || currentBitmap.isRecycled) return
        val isDark = PageCanvasRenderer.isDarkColor(paperColor)

        val showDualSpineShadow = shouldDrawDualColumnSpineShadow(isDualColumn, effect)
        val showDualForeEdge = shouldDrawDualColumnForeEdgeLines(isDualColumn, effect)
        if (p <= 0.001f || targetBitmap == null || targetBitmap.isRecycled) {
            bitmapPaint.alpha = 255
            canvas.drawBitmap(currentBitmap, 0f, 0f, bitmapPaint)
            if (showDualSpineShadow) {
                drawDynamicSpineShadow(canvas, width, height, isDark, density)
            }
            if (showDualForeEdge) {
                drawDualColumnForeEdgeLines(canvas, width, height, isDark, density)
            }
            return
        }
        if (p >= 0.999f || effect == PageTurnEffect.NONE) {
            bitmapPaint.alpha = 255
            canvas.drawBitmap(targetBitmap, 0f, 0f, bitmapPaint)
            if (showDualSpineShadow) {
                drawDynamicSpineShadow(canvas, width, height, isDark, density)
            }
            if (showDualForeEdge) {
                drawDualColumnForeEdgeLines(canvas, width, height, isDark, density)
            }
            return
        }

        when (effect) {
            PageTurnEffect.NONE -> {
                bitmapPaint.alpha = 255
                canvas.drawBitmap(targetBitmap, 0f, 0f, bitmapPaint)
            }
            PageTurnEffect.FADE -> drawFade(canvas, width, height, currentBitmap, targetBitmap, p, paperColor)
            PageTurnEffect.SLIDE -> drawSlide(canvas, width, height, currentBitmap, targetBitmap, p, isForward, isDark, density)
            PageTurnEffect.COVER -> drawCover(canvas, width, height, currentBitmap, targetBitmap, p, isForward, isDark, density)
            PageTurnEffect.CURL -> {
                if (isDualColumn) {
                    drawDualColumnBookFlip(
                        canvas = canvas,
                        width = width,
                        height = height,
                        currentBitmap = currentBitmap,
                        targetBitmap = targetBitmap,
                        progress = p,
                        isForward = isForward,
                        rawTouchY = touchY,
                        isDark = isDark,
                        density = density
                    )
                } else {
                    drawSingleColumnCurl(
                        canvas = canvas,
                        width = width,
                        height = height,
                        currentBitmap = currentBitmap,
                        targetBitmap = targetBitmap,
                        progress = p,
                        isForward = isForward,
                        rawTouchY = touchY,
                        paperColor = paperColor,
                        paperTexture = paperTexture,
                        isDark = isDark,
                        density = density
                    )
                }
            }
        }

        if (showDualSpineShadow) {
            drawDynamicSpineShadow(canvas, width, height, isDark, density)
        }
        if (showDualForeEdge) {
            drawDualColumnForeEdgeLines(canvas, width, height, isDark, density)
        }
    }

    /**
     * 双栏仿真精装书外页口 3 层极淡纸页叠线（仅 CURL + 双栏生效，零分配）。
     */
    private fun drawDualColumnForeEdgeLines(
        canvas: Canvas,
        width: Float,
        height: Float,
        isDark: Boolean,
        density: Float
    ) {
        if (width <= 16f * density || height <= 16f * density) return
        val insetY = 4f * density
        val strokeW = max(0.8f, 0.6f * density)
        overlayPaint.shader = null
        overlayPaint.style = Paint.Style.STROKE
        overlayPaint.strokeWidth = strokeW

        val rgb = if (isDark) 235 else 68
        val alphas = if (isDark) intArrayOf(38, 24, 14) else intArrayOf(34, 22, 13)
        val offsetsDp = floatArrayOf(1.6f, 3.8f, 6.0f)

        for (i in offsetsDp.indices) {
            val dx = offsetsDp[i] * density
            overlayPaint.color = Color.argb(alphas[i], rgb, rgb, rgb)
            canvas.drawLine(dx, insetY, dx, height - insetY, overlayPaint)
            canvas.drawLine(width - dx, insetY, width - dx, height - insetY, overlayPaint)
        }
        overlayPaint.style = Paint.Style.FILL
    }

    private fun drawDynamicSpineShadow(
        canvas: Canvas,
        width: Float,
        height: Float,
        isDark: Boolean,
        density: Float
    ) {
        val midX = width * 0.5f
        val halfSpread = 22f * density
        if (cachedSpineShader == null ||
            cachedSpineWidth != width ||
            cachedSpineIsDark != isDark ||
            cachedSpineDensity != density
        ) {
            val maxAlpha = if (isDark) 58 else 26
            cachedSpineShader = LinearGradient(
                midX - halfSpread, 0f,
                midX + halfSpread, 0f,
                intArrayOf(
                    Color.TRANSPARENT,
                    Color.argb(maxAlpha, 0, 0, 0),
                    Color.argb((maxAlpha * 0.35f).toInt(), 0, 0, 0),
                    Color.TRANSPARENT
                ),
                spineStops,
                Shader.TileMode.CLAMP
            )
            cachedSpineWidth = width
            cachedSpineIsDark = isDark
            cachedSpineDensity = density
        }
        spinePaint.shader = cachedSpineShader
        canvas.drawRect(midX - halfSpread, 0f, midX + halfSpread, height, spinePaint)
        spinePaint.shader = null
    }

    /**
     * 双栏实体书 180° 中缝轴线 3D 弧面翻页（8 段细分软纸弯曲，零 clipPath，零每帧分配）：
     * - 纸张在翻越书脊中线时自然呈现柔和拱起弧度与柱面动态受光，告别硬直“铁门合页”感。
     */
    private fun drawDualColumnBookFlip(
        canvas: Canvas,
        width: Float,
        height: Float,
        currentBitmap: Bitmap,
        targetBitmap: Bitmap,
        progress: Float,
        isForward: Boolean,
        rawTouchY: Float,
        isDark: Boolean,
        density: Float
    ) {
        val midX = width * 0.5f
        val safeY = if (rawTouchY > 0f) rawTouchY.coerceIn(height * 0.10f, height * 0.90f) else height * 0.56f
        val yBias = ((safeY / height) - 0.5f) * 2f

        val theta = progress * PI
        val sinT = sin(theta).toFloat()
        val cosT = cos(theta).toFloat()
        val (halfPageWeight, centerSpineWeight) = computeDualFlipShadowWeights(progress)

        bitmapPaint.alpha = 255
        if (isForward) {
            canvas.save()
            canvas.clipRect(0f, 0f, midX, height)
            canvas.drawBitmap(currentBitmap, 0f, 0f, bitmapPaint)
            canvas.restore()

            canvas.save()
            canvas.clipRect(midX, 0f, width, height)
            canvas.drawBitmap(targetBitmap, 0f, 0f, bitmapPaint)
            canvas.restore()

            drawDualFlipContinuousCenterShadow(
                canvas = canvas,
                midX = midX,
                width = width,
                height = height,
                centerSpineWeight = centerSpineWeight,
                isDark = isDark,
                density = density
            )

            if (progress < 0.5f) {
                drawCurvedHalfPage(
                    canvas = canvas,
                    bitmap = currentBitmap,
                    isRightHalf = true,
                    midX = midX,
                    width = width,
                    height = height,
                    cosT = cosT,
                    sinT = sinT,
                    halfPageShadowWeight = halfPageWeight,
                    yBias = yBias,
                    isDark = isDark,
                    density = density
                )
            } else {
                drawCurvedHalfPage(
                    canvas = canvas,
                    bitmap = targetBitmap,
                    isRightHalf = false,
                    midX = midX,
                    width = width,
                    height = height,
                    cosT = -cosT, // cosT < 0 -> 取正映射到左半屏宽度 [0..midX]
                    sinT = sinT,
                    halfPageShadowWeight = halfPageWeight,
                    yBias = yBias,
                    isDark = isDark,
                    density = density
                )
            }
        } else {
            canvas.save()
            canvas.clipRect(0f, 0f, midX, height)
            canvas.drawBitmap(targetBitmap, 0f, 0f, bitmapPaint)
            canvas.restore()

            canvas.save()
            canvas.clipRect(midX, 0f, width, height)
            canvas.drawBitmap(currentBitmap, 0f, 0f, bitmapPaint)
            canvas.restore()

            drawDualFlipContinuousCenterShadow(
                canvas = canvas,
                midX = midX,
                width = width,
                height = height,
                centerSpineWeight = centerSpineWeight,
                isDark = isDark,
                density = density
            )

            if (progress < 0.5f) {
                drawCurvedHalfPage(
                    canvas = canvas,
                    bitmap = currentBitmap,
                    isRightHalf = false,
                    midX = midX,
                    width = width,
                    height = height,
                    cosT = cosT,
                    sinT = sinT,
                    halfPageShadowWeight = halfPageWeight,
                    yBias = yBias,
                    isDark = isDark,
                    density = density
                )
            } else {
                drawCurvedHalfPage(
                    canvas = canvas,
                    bitmap = targetBitmap,
                    isRightHalf = true,
                    midX = midX,
                    width = width,
                    height = height,
                    cosT = -cosT,
                    sinT = sinT,
                    halfPageShadowWeight = halfPageWeight,
                    yBias = yBias,
                    isDark = isDark,
                    density = density
                )
            }
        }
    }

    /**
     * 独立于半页切片的中缝连续对称柔影（零每帧分配）：
     * 在纸张翻过 90° 中线、半页宽度趋近 0 时无缝接管书脊阴影，彻底消除白帧与左右暗度瞬间跳变闪烁。
     */
    private fun drawDualFlipContinuousCenterShadow(
        canvas: Canvas,
        midX: Float,
        width: Float,
        height: Float,
        centerSpineWeight: Float,
        isDark: Boolean,
        density: Float
    ) {
        if (centerSpineWeight <= 0.01f) return
        val band = min(midX, (26f * density) * (0.45f + 0.55f * centerSpineWeight))
        val spineAlpha = ((if (isDark) 76f else 44f) * centerSpineWeight).toInt().coerceIn(0, 96)
        if (spineAlpha <= 0 || band <= 1f) return

        val leftEnd = (midX - band).coerceAtLeast(0f)
        if (applyUnitLinearGradient(shadowPaint, unitSpineLeftShader, midX, 0f, leftEnd, 0f, spineAlpha)) {
            canvas.drawRect(leftEnd, 0f, midX, height, shadowPaint)
        }
        val rightEnd = (midX + band).coerceAtMost(width)
        if (applyUnitLinearGradient(shadowPaint, unitSpineRightShader, midX, 0f, rightEnd, 0f, spineAlpha)) {
            canvas.drawRect(midX, 0f, rightEnd, height, shadowPaint)
        }
        shadowPaint.shader = null
        shadowPaint.alpha = 255
    }

    /**
     * 8 段连续弧面切片绘制软纸翻页半页（cosT ∈ [0..1] 表示展开比例，0=贴近书脊竖起，1=完全平铺）。
     */
    private fun drawCurvedHalfPage(
        canvas: Canvas,
        bitmap: Bitmap,
        isRightHalf: Boolean,
        midX: Float,
        width: Float,
        height: Float,
        cosT: Float,
        sinT: Float,
        halfPageShadowWeight: Float,
        yBias: Float,
        isDark: Boolean,
        density: Float
    ) {
        val openFrac = cosT.coerceIn(0.002f, 1f)
        val halfSpan = midX * openFrac
        if (halfSpan < 1.2f) return

        val dir = if (isRightHalf) 1f else -1f
        val clipLeft = if (isRightHalf) midX else 0f
        val clipRight = if (isRightHalf) width else midX
        val outerEdgeX = midX + dir * halfSpan

        // 1. 下层书页环境遮蔽 + 页缘柔影（按 halfPageShadowWeight = |sin(2θ)| 驱动，在 90° 中线平滑归零绝不闪烁）
        val aoAlpha = ((if (isDark) 34f else 18f) * halfPageShadowWeight).toInt().coerceIn(0, 44)
        if (aoAlpha > 0) {
            overlayPaint.shader = null
            overlayPaint.style = Paint.Style.FILL
            overlayPaint.color = Color.argb(aoAlpha, 0, 0, 0)
            if (isRightHalf) {
                canvas.drawRect(outerEdgeX, 0f, clipRight, height, overlayPaint)
            } else {
                canvas.drawRect(clipLeft, 0f, outerEdgeX, height, overlayPaint)
            }
        }

        val castBand = min(midX, (42f * density) * (0.35f + 0.65f * halfPageShadowWeight))
        val castAlpha = ((if (isDark) 118f else 72f) * halfPageShadowWeight).toInt().coerceIn(0, 136)
        val castEnd = (outerEdgeX + dir * castBand).coerceIn(clipLeft, clipRight)
        if (castAlpha > 0 && applyUnitLinearGradient(shadowPaint, unitCastShadowShader, outerEdgeX, 0f, castEnd, 0f, castAlpha)) {
            canvas.drawRect(min(outerEdgeX, castEnd), 0f, max(outerEdgeX, castEnd), height, shadowPaint)
            shadowPaint.shader = null
            shadowPaint.alpha = 255
        }

        // 2. 自适应软纸弧面切片（预分配 srcPoly/dstPoly，零 clipPath；90° 中线附近平滑收拱并降段杜绝透视闪烁）
        val archSmooth = halfPageShadowWeight * halfPageShadowWeight * (3f - 2f * halfPageShadowWeight)
        val maxArchLift = height * 0.040f * archSmooth
        val topFactor = 1f - yBias * 0.34f
        val botFactor = 1f + yBias * 0.34f
        val srcBase = if (isRightHalf) midX else 0f
        val stripCount = computeDualCurveStripCount(halfSpan)
        val overlap = if (stripCount > 1) 0.75f else 0f

        canvas.save()
        canvas.clipRect(clipLeft, 0f, clipRight, height)

        for (i in 0 until stripCount) {
            val u0 = i.toFloat() / stripCount
            val u1 = (i + 1).toFloat() / stripCount

            // 柔性悬臂弯曲：在 90° 中线平滑归零避免窄条带反转或叠影
            val bendScale = 0.075f * archSmooth * (1f - openFrac)
            val bend0 = sin(u0 * PI * 0.88).toFloat() * bendScale
            val bend1 = sin(u1 * PI * 0.88).toFloat() * bendScale
            val x0 = midX + dir * (halfSpan * (u0 + bend0).coerceIn(0f, 1f))
            val x1 = midX + dir * (halfSpan * (u1 + bend1).coerceIn(0f, 1f))

            val arch0 = sin(u0 * PI * 0.82).toFloat() * maxArchLift + u0 * maxArchLift * 0.38f
            val arch1 = sin(u1 * PI * 0.82).toFloat() * maxArchLift + u1 * maxArchLift * 0.38f

            val topY0 = -arch0 * 0.42f * topFactor
            val botY0 = height + arch0 * 0.42f * botFactor
            val topY1 = -arch1 * 0.42f * topFactor
            val botY1 = height + arch1 * 0.42f * botFactor

            // 映射源半页对应条带（左半页从书脊 midX 向左对应 u: 0->1）
            val s0 = if (isRightHalf) srcBase + midX * u0 else midX * (1f - u0)
            val s1 = if (isRightHalf) srcBase + midX * u1 else midX * (1f - u1)

            val padX1 = if (i < stripCount - 1) x1 + dir * overlap else x1

            if (isRightHalf) {
                srcPoly[0] = s0; srcPoly[1] = 0f
                srcPoly[2] = s1; srcPoly[3] = 0f
                srcPoly[4] = s1; srcPoly[5] = height
                srcPoly[6] = s0; srcPoly[7] = height

                dstPoly[0] = x0; dstPoly[1] = topY0
                dstPoly[2] = padX1; dstPoly[3] = topY1
                dstPoly[4] = padX1; dstPoly[5] = botY1
                dstPoly[6] = x0; dstPoly[7] = botY0
            } else {
                srcPoly[0] = s1; srcPoly[1] = 0f
                srcPoly[2] = s0; srcPoly[3] = 0f
                srcPoly[4] = s0; srcPoly[5] = height
                srcPoly[6] = s1; srcPoly[7] = height

                dstPoly[0] = padX1; dstPoly[1] = topY1
                dstPoly[2] = x0; dstPoly[3] = topY0
                dstPoly[4] = x0; dstPoly[5] = botY0
                dstPoly[6] = padX1; dstPoly[7] = botY1
            }

            val (stripClipLeft, stripClipRight) = computeDualCurveStripClipBounds(
                x0 = x0,
                padX1 = padX1,
                clipLeft = clipLeft,
                clipRight = clipRight
            )
            if (stripClipRight - stripClipLeft > 0.25f) {
                flipMatrix.reset()
                if (flipMatrix.setPolyToPoly(srcPoly, 0, dstPoly, 0, 4)) {
                    // 每条带独立纯硬件矩形裁剪（SW Path Mask = 0），彻底阻断跨中缝倒灌左页文字与相邻条带重影
                    canvas.save()
                    canvas.clipRect(stripClipLeft, 0f, stripClipRight, height)
                    canvas.drawBitmap(bitmap, flipMatrix, bitmapPaint)
                    canvas.restore()
                }
            }
        }

        // 3. 弧面真纸亚光光照（同步按 halfPageShadowWeight 平滑归零于中线，收敛塑料高光，呈现平板双栏真书手感）
        val pageLeft = min(midX, outerEdgeX)
        val pageRight = max(midX, outerEdgeX)
        val cylShader = if (isDark) unitCylinderDarkShader else unitCylinderLightShader
        val cylAlpha = (halfPageShadowWeight * 112f).toInt().coerceIn(0, 120)
        val gStartX = if (isRightHalf) pageLeft else pageRight
        val gEndX = if (isRightHalf) pageRight else pageLeft
        creasePaint.style = Paint.Style.FILL
        if (applyUnitLinearGradient(creasePaint, cylShader, gStartX, 0f, gEndX, 0f, cylAlpha)) {
            canvas.drawRect(pageLeft, 0f, pageRight, height, creasePaint)
            creasePaint.shader = null
            creasePaint.alpha = 255
        }
        canvas.restore()
    }

    /**
     * 专注护眼聚光带：上下柔和暗化，中间约 24% 高亮清晰阅读窗。
     */
    fun drawFocusGuide(
        canvas: Canvas,
        width: Float,
        height: Float,
        centerYFraction: Float,
        isDark: Boolean
    ) {
        if (width <= 0f || height <= 0f) return
        val center = centerYFraction.coerceIn(0.15f, 0.85f)
        val halfBand = 0.12f
        val feather = 0.08f
        val dimColor = if (isDark) Color.argb(145, 0, 0, 0) else Color.argb(88, 22, 18, 12)
        val clear = Color.TRANSPARENT

        val s0 = (center - halfBand - feather).coerceIn(0f, 1f)
        val s1 = (center - halfBand).coerceIn(s0, 1f)
        val s2 = (center + halfBand).coerceIn(s1, 1f)
        val s3 = (center + halfBand + feather).coerceIn(s2, 1f)

        if (cachedFocusShader == null ||
            cachedFocusHeight != height ||
            cachedFocusCenter != center ||
            cachedFocusIsDark != isDark
        ) {
            focusColors[0] = dimColor
            focusColors[1] = dimColor
            focusColors[2] = clear
            focusColors[3] = clear
            focusColors[4] = dimColor
            focusColors[5] = dimColor

            focusStops[0] = 0f
            focusStops[1] = s0
            focusStops[2] = s1
            focusStops[3] = s2
            focusStops[4] = s3
            focusStops[5] = 1f

            cachedFocusShader = LinearGradient(
                0f, 0f, 0f, height,
                focusColors,
                focusStops,
                Shader.TileMode.CLAMP
            )
            cachedFocusHeight = height
            cachedFocusCenter = center
            cachedFocusIsDark = isDark
        }
        overlayPaint.shader = cachedFocusShader
        canvas.drawRect(0f, 0f, width, height, overlayPaint)
        overlayPaint.shader = null
    }

    /**
     * 自动阅读进度细线：底部 2dp 柔和强调色细条。
     */
    fun drawAutoReadProgress(
        canvas: Canvas,
        width: Float,
        height: Float,
        progress: Float,
        accentColor: Int,
        density: Float
    ) {
        val p = progress.coerceIn(0f, 1f)
        if (width <= 0f || height <= 0f) return
        val barH = max(2f, 2f * density)
        val top = height - barH
        overlayPaint.shader = null
        overlayPaint.style = Paint.Style.FILL
        overlayPaint.color = PageCanvasRenderer.withAlpha(accentColor, 48)
        canvas.drawRect(0f, top, width, height, overlayPaint)
        overlayPaint.color = PageCanvasRenderer.withAlpha(accentColor, 200)
        canvas.drawRect(0f, top, width * p, height, overlayPaint)
    }

    /**
     * 清透非对称淡入淡出：前 45% 旧页微收束柔出，后 62% 新页轻盈浮现，根治半程“双影重字”。
     */
    private fun drawFade(
        canvas: Canvas,
        width: Float,
        height: Float,
        curr: Bitmap,
        target: Bitmap,
        p: Float,
        paperColor: Int
    ) {
        canvas.drawColor(paperColor)
        val cx = width * 0.5f
        val cy = height * 0.5f

        val outAlpha = (1f - smoothStep(0f, 0.48f, p)).coerceIn(0f, 1f)
        if (outAlpha > 0.005f) {
            val outScale = 1f - 0.014f * (1f - outAlpha)
            canvas.save()
            canvas.scale(outScale, outScale, cx, cy)
            bitmapPaint.alpha = (outAlpha * 255f).roundToInt().coerceIn(0, 255)
            canvas.drawBitmap(curr, 0f, 0f, bitmapPaint)
            canvas.restore()
        }

        val inAlpha = smoothStep(0.36f, 1f, p).coerceIn(0f, 1f)
        if (inAlpha > 0.005f) {
            val inScale = 0.988f + 0.012f * inAlpha
            canvas.save()
            canvas.scale(inScale, inScale, cx, cy)
            bitmapPaint.alpha = (inAlpha * 255f).roundToInt().coerceIn(0, 255)
            canvas.drawBitmap(target, 0f, 0f, bitmapPaint)
            canvas.restore()
        }
        bitmapPaint.alpha = 255
    }

    /**
     * 平移翻页：加入精致 8dp 页缝柔暗过渡带，彻底消除相邻两页文字紧贴造成的视觉粘连。
     */
    private fun drawSlide(
        canvas: Canvas,
        width: Float,
        height: Float,
        curr: Bitmap,
        target: Bitmap,
        p: Float,
        isForward: Boolean,
        isDark: Boolean,
        density: Float
    ) {
        bitmapPaint.alpha = 255
        val dir = if (isForward) -1f else 1f
        val offset = width * p * dir
        canvas.drawBitmap(curr, offset, 0f, bitmapPaint)
        canvas.drawBitmap(target, offset - width * dir, 0f, bitmapPaint)

        val seamX = if (isForward) width + offset else offset
        val halfGutter = 6f * density
        val gutterAlpha = ((if (isDark) 105f else 56f) * sin(p * PI).toFloat()).toInt().coerceIn(0, 120)
        if (applyUnitLinearGradient(
                shadowPaint,
                unitGutterShader,
                seamX - halfGutter,
                0f,
                seamX + halfGutter,
                0f,
                gutterAlpha
            )
        ) {
            canvas.drawRect(
                (seamX - halfGutter).coerceAtLeast(0f),
                0f,
                (seamX + halfGutter).coerceAtMost(width),
                height,
                shadowPaint
            )
            shadowPaint.shader = null
            shadowPaint.alpha = 255
        }
    }

    /**
     * 极简稳眼覆盖翻页（v2.2.0）：
     * - 下层书页 100% 钉死在 (0, 0) 原地纹丝不动（零视差弹跳、零暗闪），快翻 10 页/秒文字依然稳如泰山；
     * - 上层页顺滑抽走，仅在页缘保留一道柔克制书页边影（0 Shader 分配）。
     */
    private fun drawCover(
        canvas: Canvas,
        width: Float,
        height: Float,
        curr: Bitmap,
        target: Bitmap,
        p: Float,
        isForward: Boolean,
        isDark: Boolean,
        density: Float
    ) {
        bitmapPaint.alpha = 255
        val shadowW = 22f * density

        if (isForward) {
            // 下层页：原地静止零位移、零暗化闪烁
            canvas.drawBitmap(target, 0f, 0f, bitmapPaint)

            val edgeX = width * (1f - p)
            canvas.save()
            canvas.translate(-width * p, 0f)
            canvas.drawBitmap(curr, 0f, 0f, bitmapPaint)
            canvas.restore()

            val shadowAlpha = ((if (isDark) 116f else 78f) * (1f - p * 0.45f)).toInt().coerceIn(0, 130)
            val rightEnd = min(width, edgeX + shadowW)
            if (applyUnitLinearGradient(shadowPaint, unitShadowShader, edgeX, 0f, edgeX + shadowW, 0f, shadowAlpha)) {
                canvas.drawRect(edgeX, 0f, rightEnd, height, shadowPaint)
                shadowPaint.shader = null
                shadowPaint.alpha = 255
            }
        } else {
            // 下层页：原地静止零位移、零暗化闪烁
            canvas.drawBitmap(curr, 0f, 0f, bitmapPaint)

            val edgeX = width * p
            canvas.save()
            canvas.translate(-width * (1f - p), 0f)
            canvas.drawBitmap(target, 0f, 0f, bitmapPaint)
            canvas.restore()

            val shadowAlpha = ((if (isDark) 116f else 78f) * (1f - (1f - p) * 0.45f)).toInt().coerceIn(0, 130)
            val rightEnd = min(width, edgeX + shadowW)
            if (applyUnitLinearGradient(shadowPaint, unitShadowShader, edgeX, 0f, edgeX + shadowW, 0f, shadowAlpha)) {
                canvas.drawRect(edgeX, 0f, rightEnd, height, shadowPaint)
                shadowPaint.shader = null
                shadowPaint.alpha = 255
            }
        }
    }

    /**
     * 单栏/竖屏实体厚纸贝塞尔 3D 卷页（零每帧 Shader 分配）：
     * - 纸背采用 100% 不透明（alpha = 255）实体书纸底色，彻底根治半透明“塑料膜透视”正字问题；
     * - 随纸感材质自动联动：宣纸/棉纸/亚麻/纯色呈现纯净实心厚纸背（省去整屏镜像位图绘制，帧率更高）；
     *   仅复古新闻纸（NEWSPRINT）在实心纸背上叠加 ~6% 极淡精确轴对称反面油墨印痕；
     * - 4 层 density 自适应立体阴影与柱面高光脊。
     */
    /**
     * v3.9.3 单栏拟真 3D 整页书脊翻页（0 分配、纯硬件 clipRect、120Hz 满帧）：
     * - 彻底摒弃“窄竖纸带卷筒”，整张书页以左侧书脊（x = 0）为转轴自然轻弯掀起、弧面透视收窄并平滑翻离；
     * - 复用预分配 srcPoly / dstPoly / flipMatrix 与零分配单位渐变 Shader，与平板双栏物理翻书手感一脉相承；
     * - 4 层克制真纸光学：下层页微环境遮蔽 + 页口渐进投射柔影 + 弧面亚光漫反射 + 左侧装订微影与页口细切边。
     */
    private fun drawSingleColumnCurl(
        canvas: Canvas,
        width: Float,
        height: Float,
        currentBitmap: Bitmap,
        targetBitmap: Bitmap,
        progress: Float,
        isForward: Boolean,
        rawTouchY: Float,
        paperColor: Int,
        paperTexture: PaperTextureType,
        isDark: Boolean,
        density: Float
    ) {
        @Suppress("UNUSED_VARIABLE")
        val unusedPaperColor = paperColor
        @Suppress("UNUSED_VARIABLE")
        val unusedPaperTexture = paperTexture

        val turningBmp = if (isForward) currentBitmap else targetBitmap
        val underBmp = if (isForward) targetBitmap else currentBitmap
        val metrics = computeSingleBookFlipMetrics(
            progress = progress,
            isForward = isForward,
            width = width,
            height = height
        )
        val openFrac = metrics.openFraction
        val pageSpan = metrics.pageSpanPx
        val bell = metrics.bellWeight

        // 0. 铺满底层目标页
        bitmapPaint.alpha = 255
        canvas.drawBitmap(underBmp, 0f, 0f, bitmapPaint)

        if (pageSpan < 1.2f) return
        if (openFrac >= 0.9995f) {
            canvas.drawBitmap(turningBmp, 0f, 0f, bitmapPaint)
            return
        }

        val safeY = if (rawTouchY > 0f) rawTouchY.coerceIn(height * 0.08f, height * 0.92f) else height * 0.62f
        val yBias = ((safeY / height) - 0.5f) * 2f // -1 顶部 .. +1 底部

        // 1. 下层页环境压暗遮蔽 + 右页口柔和投射影（随翻页自然滑过，起止点平滑归零）
        val aoAlpha = ((if (isDark) 28f else 14f) * bell).toInt().coerceIn(0, 34)
        if (aoAlpha > 0 && pageSpan < width) {
            overlayPaint.shader = null
            overlayPaint.style = Paint.Style.FILL
            overlayPaint.color = Color.argb(aoAlpha, 0, 0, 0)
            canvas.drawRect(pageSpan, 0f, width, height, overlayPaint)
        }

        val castBand = min(width - pageSpan, (38f * density) * (0.34f + 0.66f * bell))
        val castAlpha = ((if (isDark) 110f else 68f) * bell).toInt().coerceIn(0, 124)
        if (castBand > 1f && castAlpha > 0 &&
            applyUnitLinearGradient(shadowPaint, unitCastShadowShader, pageSpan, 0f, pageSpan + castBand, 0f, castAlpha)
        ) {
            canvas.drawRect(pageSpan, 0f, (pageSpan + castBand).coerceAtMost(width), height, shadowPaint)
            shadowPaint.shader = null
            shadowPaint.alpha = 255
        }

        // 2. 自适应软纸弧面切片：整张书页以左侧书脊（x = 0）为轴自然轻弯掀起并透视收窄（0 SW Path Mask）
        val archSmooth = bell * bell * (3f - 2f * bell)
        val maxArchLift = metrics.maxArchLiftPx
        val topFactor = 1f - yBias * 0.30f
        val botFactor = 1f + yBias * 0.30f
        val stripCount = metrics.stripCount
        val overlap = if (stripCount > 1) 0.75f else 0f
        val bendScale = 0.055f * archSmooth * (1f - openFrac)

        canvas.save()
        canvas.clipRect(0f, 0f, width, height)

        var prevX = 0f
        for (i in 0 until stripCount) {
            val u0 = i.toFloat() / stripCount
            val u1 = (i + 1).toFloat() / stripCount

            val bend0 = sin(u0 * PI * 0.88).toFloat() * bendScale
            val bend1 = sin(u1 * PI * 0.88).toFloat() * bendScale
            val x0 = if (i == 0) 0f else prevX
            val rawX1 = (pageSpan * (u1 + bend1).coerceIn(0f, 1f)).coerceAtLeast(x0 + 0.25f)
            val x1 = if (i == stripCount - 1) pageSpan else min(pageSpan, rawX1)
            prevX = x1

            val arch0 = sin(u0 * PI * 0.82).toFloat() * maxArchLift + u0 * maxArchLift * 0.32f
            val arch1 = sin(u1 * PI * 0.82).toFloat() * maxArchLift + u1 * maxArchLift * 0.32f

            val topY0 = -arch0 * 0.44f * topFactor
            val botY0 = height + arch0 * 0.44f * botFactor
            val topY1 = -arch1 * 0.44f * topFactor
            val botY1 = height + arch1 * 0.44f * botFactor

            val s0 = width * u0
            val s1 = width * u1
            val padX1 = if (i < stripCount - 1) min(pageSpan, x1 + overlap) else x1

            srcPoly[0] = s0; srcPoly[1] = 0f
            srcPoly[2] = s1; srcPoly[3] = 0f
            srcPoly[4] = s1; srcPoly[5] = height
            srcPoly[6] = s0; srcPoly[7] = height

            dstPoly[0] = x0; dstPoly[1] = topY0
            dstPoly[2] = padX1; dstPoly[3] = topY1
            dstPoly[4] = padX1; dstPoly[5] = botY1
            dstPoly[6] = x0; dstPoly[7] = botY0

            val stripLeft = x0.coerceIn(0f, pageSpan)
            val stripRight = padX1.coerceIn(stripLeft, pageSpan)
            if (stripRight - stripLeft > 0.25f) {
                flipMatrix.reset()
                if (flipMatrix.setPolyToPoly(srcPoly, 0, dstPoly, 0, 4)) {
                    canvas.save()
                    canvas.clipRect(stripLeft, 0f, stripRight, height)
                    canvas.drawBitmap(turningBmp, flipMatrix, bitmapPaint)
                    canvas.restore()
                }
            }
        }

        // 3. 弧面真纸亚光光照（克制漫反射立体感，绝不出现发塑料光的粗纸筒）
        val cylShader = if (isDark) unitCylinderDarkShader else unitCylinderLightShader
        val cylAlpha = (bell * 76f).toInt().coerceIn(0, 82)
        creasePaint.style = Paint.Style.FILL
        if (cylAlpha > 0 && applyUnitLinearGradient(creasePaint, cylShader, 0f, 0f, pageSpan, 0f, cylAlpha)) {
            canvas.drawRect(0f, 0f, pageSpan, height, creasePaint)
            creasePaint.shader = null
            creasePaint.alpha = 255
        }

        // 4. 左侧书脊装订微折影 + 右侧实体页口极细切边（彻底无透明膜与错位白线）
        val spineBand = min(pageSpan * 0.35f, 12f * density)
        val spineAlpha = ((if (isDark) 52f else 28f) * bell).toInt().coerceIn(0, 56)
        if (spineBand > 1f && spineAlpha > 0 &&
            applyUnitLinearGradient(shadowPaint, unitShadowShader, 0f, 0f, spineBand, 0f, spineAlpha)
        ) {
            canvas.drawRect(0f, 0f, spineBand, height, shadowPaint)
            shadowPaint.shader = null
            shadowPaint.alpha = 255
        }

        val edgeAlpha = ((if (isDark) 38f else 42f) * bell).toInt().coerceIn(0, 46)
        if (edgeAlpha > 0) {
            creasePaint.style = Paint.Style.STROKE
            creasePaint.strokeWidth = max(0.8f, 0.75f * density)
            creasePaint.color = if (isDark) {
                Color.argb(edgeAlpha, 255, 255, 255)
            } else {
                Color.argb(edgeAlpha, 34, 30, 26)
            }
            val edgeX = (pageSpan - creasePaint.strokeWidth * 0.5f).coerceIn(0f, width)
            canvas.drawLine(edgeX, 0f, edgeX, height, creasePaint)
            creasePaint.style = Paint.Style.FILL
        }

        canvas.restore()
    }

    private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}

/**
 * 正文标注叠层（波浪线 + 水彩柔边荧光）纯几何计算契约，支持 JVM 单元测试精确校验。
 */
internal data class WavyQuadSegment(
    val ctrlX: Float,
    val ctrlY: Float,
    val endX: Float,
    val endY: Float
)

internal object EditorialOverlayGeometry {
    private const val WATERCOLOR_HEIGHT_RATIO = 0.72f

    /**
     * 实时选字高亮框纵向边界（严格围绕真实字身 [glyphTop, glyphBottom] 视觉居中，完全与行间距解耦）：
     * - 汉字字形在 FontMetrics (ascent..descent) 中视觉中心略高于几何中点约 2%，微校正后上下留白对称；
     * - 无论行距是 1.2x、1.7x 还是 2.4x，无论是否段落末行，选字框均像素级居中包裹文字，绝不偏下。
     */
    fun computeSelectionBounds(
        glyphTop: Float,
        glyphBottom: Float,
        lineBottom: Float,
        density: Float
    ): Pair<Float, Float> {
        val safeGlyphBottom = max(glyphTop + 2f, glyphBottom)
        val glyphH = safeGlyphBottom - glyphTop
        val pad = min(1.4f * density, glyphH * 0.06f)
        // 补偿中文字体底部 descender 留白，使视觉中线严格对齐汉字几何中心
        val opticalShiftUp = glyphH * 0.025f
        val top = glyphTop - pad - opticalShiftUp
        val bottom = (safeGlyphBottom + pad - opticalShiftUp).coerceAtMost(max(safeGlyphBottom, lineBottom - 0.5f * density))
        return top to max(top + 2f, bottom)
    }

    /**
     * 水彩笔柔和荧光条纵向边界：基于真实字身 [glyphTop, glyphBottom] 覆盖约 72% 高度，竖直居中紧贴字心，不随行距下坠。
     */
    fun computeWatercolorBounds(
        glyphTop: Float,
        glyphBottom: Float,
        density: Float
    ): Pair<Float, Float> {
        val safeBottom = max(glyphTop + 2f, glyphBottom)
        val glyphH = safeBottom - glyphTop
        val barH = (glyphH * WATERCOLOR_HEIGHT_RATIO).coerceAtLeast(min(glyphH, max(2f, 2f * density)))
        val spare = (glyphH - barH).coerceAtLeast(0f)
        // 46% 偏上微校补偿 descender，让荧光带严格居中抱住汉字字身
        val top = glyphTop + spare * 0.46f
        val bottom = (top + barH).coerceAtMost(safeBottom)
        return top to bottom
    }

    /**
     * 下划线 / 波浪线基准 Y 坐标：紧贴真实字身下方 1.4dp~1.7dp，同时不超过整行底界（防止压到下一行字头）。
     */
    fun computeUnderlineY(
        glyphBottom: Float,
        lineBottom: Float,
        density: Float,
        isWavy: Boolean
    ): Float {
        val offset = (if (isWavy) 1.7f else 1.4f) * density
        val maxSafeY = max(glyphBottom, lineBottom - (if (isWavy) 2.2f else 1.2f) * density)
        return min(glyphBottom + offset, maxSafeY)
    }

    /**
     * 生成平滑二次贝塞尔正弦波浪线控制段：
     * - 交替上下波峰，末端按实际剩余长度比例平滑收束至 [right]，不越界、不断裂。
     */
    fun buildWavyQuadSegments(
        left: Float,
        right: Float,
        baselineY: Float,
        density: Float
    ): List<WavyQuadSegment> {
        val span = right - left
        if (span <= 0.5f) return emptyList()
        val safeDensity = density.coerceAtLeast(0.5f)
        val halfPeriod = max(4f, 4.2f * safeDensity)
        val amplitude = max(1.35f, 1.55f * safeDensity)
        val result = ArrayList<WavyQuadSegment>(((span / halfPeriod).toInt() + 2).coerceAtLeast(2))
        var cursorX = left
        var sign = 1f
        while (cursorX < right - 0.25f) {
            val nextX = min(right, cursorX + halfPeriod)
            val segW = nextX - cursorX
            val frac = (segW / halfPeriod).coerceIn(0.25f, 1f)
            val ctrlX = cursorX + segW * 0.5f
            val ctrlY = baselineY + sign * amplitude * frac
            result.add(WavyQuadSegment(ctrlX = ctrlX, ctrlY = ctrlY, endX = nextX, endY = baselineY))
            cursorX = nextX
            sign = -sign
        }
        return result
    }
}
