package com.luminaread.app.core.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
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
import kotlin.math.sqrt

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
    private val backContentPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val backTintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val creasePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val spinePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    // 预分配纸背柔墨 ColorMatrixFilter（零每帧分配）：去饱和淡墨质感，对齐微信读书/番茄小说真实背面透字
    private val backContentLightFilter = ColorMatrixColorFilter(
        ColorMatrix().apply { setSaturation(0.28f) }
    )
    private val backContentDarkFilter = ColorMatrixColorFilter(
        ColorMatrix().apply { setSaturation(0.22f) }
    )

    private val curlAreaPath = Path()
    private val underAreaPath = Path()
    private val reflectMatrix = Matrix()
    private val shaderMatrix = Matrix()
    private val dualSrcRect = Rect()
    private val dualDstRect = RectF()
    private val reusableCurlPts = MutableBezierCurlPoints()
    private val reusableCylinderParams = MutableCylinderCurlParams()
    private val agslCylinderRenderer: AgslCylinderPageCurlRenderer? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { AgslCylinderPageCurlRenderer() }.getOrNull()
        } else {
            null
        }

    // 标准化单位 Shader 模板（0..1），单帧不同绘制通道各持独立实例，杜绝同帧多次 setLocalMatrix 触发 SkShader 状态冲突与分配
    private val unitShadowShader = createUnitShadowShader()
    private val unitSpineLeftShader = createUnitShadowShader()
    private val unitSpineRightShader = createUnitShadowShader()
    private val unitCastShadowShader = createUnitSoftCastShadowShader()
    private val unitBackDropShadowShader = createUnitShadowShader()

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

    // 5 阶指数平滑羽化投射影：贴折脊柔实、外缘极柔淡出，呈现微信读书/Apple Books 丝绒书页景深
    private fun createUnitSoftCastShadowShader(): LinearGradient = LinearGradient(
        0f, 0f, 1f, 0f,
        intArrayOf(
            Color.argb(255, 0, 0, 0),
            Color.argb(158, 0, 0, 0),
            Color.argb(74, 0, 0, 0),
            Color.argb(20, 0, 0, 0),
            Color.TRANSPARENT
        ),
        floatArrayOf(0f, 0.18f, 0.42f, 0.72f, 1f),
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

    // 纸背真纸哑光卷弧受光（折脊内凹影 -> 拱顶柔漫反射 -> 自然微暗收边，零塑料油光）
    private val unitBackCurlLightShader = LinearGradient(
        0f, 0f, 1f, 0f,
        intArrayOf(
            Color.argb(66, 20, 16, 12),
            Color.argb(22, 20, 16, 12),
            Color.argb(36, 255, 252, 246),
            Color.argb(8, 255, 252, 246),
            Color.argb(16, 24, 20, 16),
            Color.argb(34, 24, 20, 16)
        ),
        floatArrayOf(0f, 0.11f, 0.28f, 0.58f, 0.86f, 1f),
        Shader.TileMode.CLAMP
    )

    private val unitBackCurlDarkShader = LinearGradient(
        0f, 0f, 1f, 0f,
        intArrayOf(
            Color.argb(118, 0, 0, 0),
            Color.argb(38, 0, 0, 0),
            Color.argb(26, 255, 255, 255),
            Color.argb(6, 255, 255, 255),
            Color.argb(22, 0, 0, 0),
            Color.argb(56, 0, 0, 0)
        ),
        floatArrayOf(0f, 0.12f, 0.30f, 0.62f, 0.86f, 1f),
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
         * v3.10.0 零分配 2D 四点二次贝塞尔曲线掀角几何容器（单栏 + 平板双栏同源求解）：
         * - 局部坐标系 `[0..W] x [0..H]`，装订边在 `x = 0`，自由页口在 `x = W`；
         * - 标准四点弯弧：`c -> quadTo(e, b) -> a -> k -> quadTo(h, j)`，`d`/`i` 为双弧真实切点中点。
         */
        internal class MutableBezierCurlPoints {
            var ax = 0f; var ay = 0f
            var fx = 0f; var fy = 0f
            var ex = 0f; var ey = 0f
            var hx = 0f; var hy = 0f
            var cx = 0f; var cy = 0f
            var jx = 0f; var jy = 0f
            var bx = 0f; var by = 0f
            var kx = 0f; var ky = 0f
            var dx = 0f; var dy = 0f
            var ix = 0f; var iy = 0f
            var bell = 0f
            var fromTop = false
            var isVerticalRoll = false
        }

        internal data class BezierCurlSnapshot(
            val ax: Float,
            val ay: Float,
            val ex: Float,
            val ey: Float,
            val hx: Float,
            val hy: Float,
            val cx: Float,
            val cy: Float,
            val jx: Float,
            val jy: Float,
            val bx: Float,
            val by: Float,
            val kx: Float,
            val ky: Float,
            val dx: Float,
            val dy: Float,
            val ix: Float,
            val iy: Float,
            val bell: Float,
            val fromTop: Boolean
        )

        private fun lineIntersectionX(
            x1: Float, y1: Float, x2: Float, y2: Float,
            x3: Float, y3: Float, x4: Float, y4: Float,
            fallback: Float
        ): Float {
            val denom = (x1 - x2) * (y3 - y4) - (y1 - y2) * (x3 - x4)
            if (abs(denom) < 1e-3f) return fallback
            val det1 = x1 * y2 - y1 * x2
            val det2 = x3 * y4 - y3 * x4
            return ((det1 * (x3 - x4) - (x1 - x2) * det2) / denom).let {
                if (it.isFinite()) it else fallback
            }
        }

        private fun lineIntersectionY(
            x1: Float, y1: Float, x2: Float, y2: Float,
            x3: Float, y3: Float, x4: Float, y4: Float,
            fallback: Float
        ): Float {
            val denom = (x1 - x2) * (y3 - y4) - (y1 - y2) * (x3 - x4)
            if (abs(denom) < 1e-3f) return fallback
            val det1 = x1 * y2 - y1 * x2
            val det2 = x3 * y4 - y3 * x4
            return ((det1 * (y3 - y4) - (y1 - y2) * det2) / denom).let {
                if (it.isFinite()) it else fallback
            }
        }

        private fun evalSmoothStep(edge0: Float, edge1: Float, x: Float): Float {
            if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
            val u = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
            return u * u * (3f - 2f * u)
        }

        /**
         * v3.10.1 微信读书/番茄小说级单栏 2D 四点二次贝塞尔曲线求解器（零堆分配、恒定无奇异点、支持真 2D 跟手与平滑松手）：
         * - 自动/点击模式 (`dragBlend == 0`)：宽幅舒展低弧大曲面（靠中段平缓宽卷、靠四角灵动掀角），告别尖三角与窄卷筒；
         * - 主动拖拽模式 (`dragBlend > 0`)：真 2D 跟随手指纵坐标，中段横划自动柔化舒展，左装订边自带防撕页软约束；
         * - 松手过渡期间 `dragBlend` 由 `1 -> 0` 平滑衰减，零坐标突跳、严格上下对称。
         */
        /**
         * 构造严格无缝互补的 `Path0`（翻起+纸背）与 `Path1`（下层露出区）：
         * - 绝对/近垂直平卷（`isVerticalRoll == true`）：精确矩形三分区，与微斜角 0.0px 无缝衔接；
         * - 常规弯弧：当顶部弯弧控制点落在安全视口盒 `[-3H, 4H]` 内时，使用精确二次贝塞尔曲线 `quadTo(h, j)`；
         * - 极端近竖直折角：沿 `a->k` 与 `d->i` 解析射线精准截断至安全顶界，屏幕上 `[0, H]` 误差 0.000px，杜绝 Skia 溢出闪帧。
         */
        private fun buildSeamlessCurlPaths(
            curlPath: Path,
            underPath: Path,
            sheetHeight: Float,
            fromTop: Boolean,
            isVerticalRoll: Boolean,
            ax: Float, ay: Float,
            fx: Float, fy: Float,
            ex: Float, ey: Float,
            hx: Float, hy: Float,
            cx: Float, cy: Float,
            jx: Float, jy: Float,
            bx: Float, by: Float,
            kx: Float, ky: Float,
            dxPt: Float, dyPt: Float,
            ixPt: Float, iyPt: Float
        ) {
            if (isVerticalRoll) {
                val curlLeft = min(ax, fx)
                val curlRight = max(ax, fx)
                val underLeft = min(dxPt, fx)
                val underRight = max(dxPt, fx)

                curlPath.reset()
                curlPath.addRect(curlLeft, 0f, curlRight, sheetHeight, Path.Direction.CW)

                underPath.reset()
                underPath.addRect(underLeft, 0f, underRight, sheetHeight, Path.Direction.CW)
                return
            }

            val minSafeY = -sheetHeight * 3f
            val maxSafeY = sheetHeight * 4f
            val topArcOutOfBounds = hy < minSafeY || hy > maxSafeY || jy < minSafeY || jy > maxSafeY ||
                ky < minSafeY || ky > maxSafeY || iyPt < minSafeY || iyPt > maxSafeY

            if (!topArcOutOfBounds) {
                curlPath.reset()
                curlPath.moveTo(cx, cy)
                curlPath.quadTo(ex, ey, bx, by)
                curlPath.lineTo(ax, ay)
                curlPath.lineTo(kx, ky)
                curlPath.quadTo(hx, hy, jx, jy)
                curlPath.lineTo(fx, fy)
                curlPath.close()

                underPath.reset()
                underPath.moveTo(cx, cy)
                underPath.lineTo(dxPt, dyPt)
                underPath.lineTo(ixPt, iyPt)
                underPath.lineTo(jx, jy)
                underPath.lineTo(fx, fy)
                underPath.close()
                return
            }

            // 解析截断至 3 倍屏高安全界：屏幕可见区 [0, sheetHeight] 内射线斜率与位置 100% 精确
            val yLimit = if (fromTop) maxSafeY else minSafeY
            fun projectXAtY(x0: Float, y0: Float, x1: Float, y1: Float): Float {
                val dy = y1 - y0
                if (abs(dy) < 1e-3f) return x0
                val frac = (yLimit - y0) / dy
                return (x0 + (x1 - x0) * frac).let { if (it.isFinite()) it else x0 }
            }

            val kTopX = projectXAtY(ax, ay, kx, ky)
            val iTopX = projectXAtY(dxPt, dyPt, ixPt, iyPt)

            curlPath.reset()
            curlPath.moveTo(cx, cy)
            curlPath.quadTo(ex, ey, bx, by)
            curlPath.lineTo(ax, ay)
            curlPath.lineTo(kTopX, yLimit)
            curlPath.lineTo(fx, yLimit)
            curlPath.lineTo(fx, fy)
            curlPath.close()

            underPath.reset()
            underPath.moveTo(cx, cy)
            underPath.lineTo(dxPt, dyPt)
            underPath.lineTo(iTopX, yLimit)
            underPath.lineTo(fx, yLimit)
            underPath.lineTo(fx, fy)
            underPath.close()
        }

        /**
         * 将标准右下坐标系下的 `(ax, dyFromCorner)` 与卷弧系数 `armFactor` 统一求成四点二次贝塞尔几何点；
         * 当 `dyFromCorner <= 1.2f` 时无缝切入绝对垂直平卷解析解（零除零、零大坐标误差，穿过屏幕中线 0px 跳变）。
         */
        private fun finalizeCornerGeometry(
            w: Float,
            h: Float,
            ax: Float,
            dyFromCorner: Float,
            armFactor: Float,
            bell: Float,
            fromTop: Boolean,
            minSpineX: Float,
            out: MutableBezierCurlPoints
        ) {
            val fx = w
            val fy = h
            fun mapY(v: Float): Float = if (fromTop) h - v else v

            if (dyFromCorner <= 1.2f) {
                val ex = ((ax + fx) * 0.5f).coerceIn(minSpineX, fx - 0.25f)
                val safeArm = if (minSpineX > 0f) {
                    min(armFactor, ((ex - minSpineX) / (fx - ex).coerceAtLeast(1f)) * 0.92f).coerceIn(0f, armFactor)
                } else {
                    armFactor
                }
                val cx = ex - (fx - ex) * safeArm
                val dxPt = (cx + ex) * 0.5f
                val farY = 0f

                out.ax = ax; out.ay = mapY(fy)
                out.fx = fx; out.fy = mapY(fy)
                out.ex = ex; out.ey = mapY(fy)
                out.hx = ex; out.hy = mapY(farY)
                out.cx = cx; out.cy = mapY(fy)
                out.jx = cx; out.jy = mapY(farY)
                out.bx = cx; out.by = mapY(fy)
                out.kx = ax; out.ky = mapY(farY)
                out.dx = dxPt; out.dy = mapY(fy)
                out.ix = dxPt; out.iy = mapY(farY)
                out.bell = bell
                out.fromTop = fromTop
                out.isVerticalRoll = true
                return
            }

            val ay = fy - dyFromCorner
            val gx = (ax + fx) * 0.5f
            val gy = (ay + fy) * 0.5f
            val dxCorner = (fx - gx).coerceAtLeast(0.5f)
            val dyCorner = (fy - gy).coerceAtLeast(0.6f)

            val rawEx = gx - (dyCorner * dyCorner) / dxCorner
            val ex = if (minSpineX > 0f) rawEx.coerceIn(minSpineX, fx - 0.25f) else rawEx
            val ey = fy
            val hx = fx
            val hy = gy - (dxCorner * dxCorner) / dyCorner

            val safeArm = if (minSpineX > 0f) {
                min(armFactor, ((ex - minSpineX) / (fx - ex).coerceAtLeast(1f)) * 0.92f).coerceIn(0f, armFactor)
            } else {
                armFactor
            }

            val cx = ex - (fx - ex) * safeArm
            val cy = fy
            val jx = fx
            val jy = hy - (fy - hy) * safeArm

            val bx: Float
            val by: Float
            val kx: Float
            val ky: Float
            val dxPt: Float
            val dyPt: Float
            val ixPt: Float
            val iyPt: Float
            if (safeArm < 0.004f) {
                bx = ex; by = ey
                kx = hx; ky = hy
                dxPt = ex; dyPt = ey
                ixPt = hx; iyPt = hy
            } else {
                bx = lineIntersectionX(ax, ay, ex, ey, cx, cy, jx, jy, (ax + ex) * 0.5f)
                by = lineIntersectionY(ax, ay, ex, ey, cx, cy, jx, jy, (ay + ey) * 0.5f)
                kx = lineIntersectionX(ax, ay, hx, hy, cx, cy, jx, jy, (ax + hx) * 0.5f)
                ky = lineIntersectionY(ax, ay, hx, hy, cx, cy, jx, jy, (ay + hy) * 0.5f)
                dxPt = (cx + 2f * ex + bx) * 0.25f
                dyPt = (cy + 2f * ey + by) * 0.25f
                ixPt = (jx + 2f * hx + kx) * 0.25f
                iyPt = (jy + 2f * hy + ky) * 0.25f
            }

            out.ax = ax; out.ay = mapY(ay)
            out.fx = fx; out.fy = mapY(fy)
            out.ex = ex; out.ey = mapY(ey)
            out.hx = hx; out.hy = mapY(hy)
            out.cx = cx; out.cy = mapY(cy)
            out.jx = jx; out.jy = mapY(jy)
            out.bx = bx; out.by = mapY(by)
            out.kx = kx; out.ky = mapY(ky)
            out.dx = dxPt; out.dy = mapY(dyPt)
            out.ix = ixPt; out.iy = mapY(iyPt)
            out.bell = bell
            out.fromTop = fromTop
            out.isVerticalRoll = false
        }

        /**
         * v3.10.2 微信读书/番茄小说级「三区联动 + 真 2D 指尖直驱」单栏仿真曲线求解器：
         * - 上角区（`y < 34%`）：从右上角自然掀角，拖拽时纸角 1:1 紧跟手指上下左右摆动；
         * - 下角区（`y > 66%`）：从右下角自然掀角，与上角区严格镜像对称；
         * - 中段平卷区（`34% <= y <= 66%`）：贯穿整页的宽幅柔卷翻页（不再莫名翘右下角！），
         *   拖动途中手指偏上/偏下时无缝长出斜卷倾角，穿过中线 `50%` 绝对零跳变；
         * - 左装订边配备实体圆弧防撕页约束，松手期 `dragBlend` 从 `1->0` 零跳变平滑收尾。
         */
        internal fun solveBezierCurlPoints(
            t: Float,
            width: Float,
            height: Float,
            rawTouchY: Float,
            out: MutableBezierCurlPoints,
            dragBlend: Float = 0f,
            rawTouchX: Float = -1f,
            rawTouchDownX: Float = -1f,
            rawTouchDownY: Float = -1f,
            isBackwardDrag: Boolean = false
        ) {
            val p = t.coerceIn(0.0005f, 0.9995f)
            val w = width.coerceAtLeast(1f)
            val h = height.coerceAtLeast(1f)
            val bell = sin(p * PI).toFloat().coerceIn(0f, 1f)
            val blend = dragBlend.coerceIn(0f, 1f)

            // 1. 三区触点性格判定（点击/起手落点锚定区域，中段拖动随手指偏离无缝过渡至上下掀角）
            val anchorY = when {
                rawTouchDownY > 0f -> rawTouchDownY
                rawTouchY > 0f -> rawTouchY
                else -> h * 0.78f
            }
            val liveY = if (rawTouchY > 0f) rawTouchY else anchorY
            val anchorFrac = (anchorY / h).coerceIn(0.02f, 0.98f)
            val liveFrac = (liveY / h).coerceIn(0.02f, 0.98f)

            val isTopZone = anchorFrac < 0.34f
            val isBottomZone = anchorFrac > 0.66f
            val isCenterZone = !isTopZone && !isBottomZone

            val centerDelta = liveFrac - 0.5f // 负=偏上，正=偏下
            val fromTop = when {
                isTopZone -> true
                isBottomZone -> false
                else -> centerDelta < 0f
            }

            // 2. 自由角横坐标 ax：自动模式走舒展弧轨；主动拖拽按指尖真实位置 1:1 贴合跟手（零起手瞬移、零半屏发飘）
            val autoDxFromCorner = (w * p * 1.92f).coerceAtLeast(1.5f)
            val autoAx = w - autoDxFromCorner
            val ax = if (blend > 0.001f && rawTouchX >= 0f) {
                val dragAx = if (!isBackwardDrag) {
                    val downX = if (rawTouchDownX > 0f) rawTouchDownX.coerceIn(w * 0.12f, w) else w
                    val fingerDragDx = (downX - rawTouchX).coerceAtLeast(0f)
                    // 从右缘起手时 gain ≈ 1.0（纸角 1:1 咬死指尖），从屏幕中偏左起手时适度增益保证轻快翻过
                    val gain = (w / downX.coerceAtLeast(w * 0.38f)).coerceIn(1.02f, 1.80f)
                    val pushExtra = if (rawTouchX < w * 0.18f) ((w * 0.18f - rawTouchX) * 1.6f) else 0f
                    (w - (fingerDragDx * gain + pushExtra)).coerceIn(-w * 0.92f, w - 1.5f)
                } else {
                    // 向右拉回上一页：纸页从左边缘紧跟手指平滑向右铺开
                    val downX = if (rawTouchDownX > 0f) rawTouchDownX.coerceIn(0f, w * 0.88f) else 0f
                    val rightDist = (rawTouchX - downX).coerceAtLeast(0f)
                    val span = (w - downX).coerceAtLeast(w * 0.38f)
                    val frac = (rightDist / span).coerceIn(0f, 1.15f)
                    val targetDragAx = (-w * 0.42f + frac * w * 1.42f).coerceIn(-w * 0.92f, w - 1.5f)
                    val onset = evalSmoothStep(0f, max(36f, w * 0.06f), rightDist)
                    autoAx + (targetDragAx - autoAx) * onset
                }
                autoAx + (dragAx - autoAx) * blend
            } else {
                autoAx
            }
            val dxFromCorner = (w - ax).coerceAtLeast(1.5f)

            // 3. 自由角纵坐标抬起量 dyFromCorner：三区无缝联动
            val localAnchorY = if (fromTop) anchorY else (h - anchorY)
            val localLiveY = if (fromTop) liveY else (h - liveY)
            val distFromCornerNorm = (localAnchorY / (h * 0.5f)).coerceIn(0.08f, 1f)

            val autoDy = if (isCenterZone) {
                // 中段点击翻页：贯穿整页的舒展平卷微弧（屏幕正中几乎垂直，越靠 34%/66% 边界越带优雅微倾）
                val absOffset = abs(anchorFrac - 0.5f) // 0..0.16
                val tiltFrac = (absOffset / 0.16f).coerceIn(0f, 1f)
                val targetCenterLift = h * (0.004f + 0.056f * tiltFrac * tiltFrac) * (0.25f + 0.75f * bell)
                min(dxFromCorner * 0.32f, targetCenterLift).coerceIn(0.4f, h * 0.12f)
            } else {
                // 上/下角点击翻页：从对应角优雅掀弧，起手贴角零突跳
                val archRatio = 0.152f - 0.068f * distFromCornerNorm
                val targetLift = h * archRatio * (0.20f + 0.80f * bell)
                val minTailLift = min(dxFromCorner * 0.42f, max(16f, h * 0.032f))
                min(dxFromCorner * 0.56f, max(minTailLift, targetLift)).coerceIn(1.2f, h * 0.44f)
            }

            var dyFromCorner = autoDy
            if (blend > 0.001f && rawTouchY > 0f) {
                val dragDy = if (isCenterZone) {
                    val absDelta = abs(centerDelta)
                    // 屏幕中段 36%..64% 保持贯穿全页平卷（正中 50% 处平滑趋近 0 -> 穿过中线绝对 0 跳变！）
                    val gentleRollDy = h * 0.024f * ((absDelta / 0.14f).coerceIn(0f, 1f)).let { it * it } * (0.4f + 0.6f * bell)
                    val cornerPull = evalSmoothStep(0.14f, 0.34f, absDelta)
                    val cornerTarget = localLiveY.coerceIn(1.2f, h * 0.48f)
                    val onsetSmooth = evalSmoothStep(0f, max(32f, w * 0.06f), dxFromCorner)
                    val combined = (gentleRollDy + (cornerTarget - gentleRollDy) * cornerPull) * onsetSmooth
                    min(dxFromCorner * 0.68f, combined).coerceIn(0.4f, h * 0.48f)
                } else {
                    // 上/下角区主动拖拽：纸角真正 1:1 紧跟手指上下提拉摆动！
                    val rawFingerLift = localLiveY.coerceIn(1.2f, h * 0.62f)
                    val onsetSmooth = evalSmoothStep(0f, max(38f, w * 0.075f), dxFromCorner)
                    val target = autoDy * (1f - onsetSmooth) + rawFingerLift * onsetSmooth
                    val minTail = min(dxFromCorner * 0.38f, max(12f, h * 0.022f))
                    min(dxFromCorner * 0.78f, max(minTail, target)).coerceIn(1.2f, h * 0.62f)
                }
                dyFromCorner = autoDy + (dragDy - autoDy) * blend
            }

            // 4. 拖拽中左装订边实体圆弧防撕页约束：ax > -0.25W 且拖拽中保证 cx >= 0，不把左装订角撕裂穿帮
            if (blend > 0.05f && ax > -w * 0.25f && dyFromCorner > 1.2f) {
                val safeGx = (ax + w) * 0.5f
                val safeDx = (w - safeGx).coerceAtLeast(1f)
                val maxDrop = (safeGx - w * 0.336f) * safeDx
                if (maxDrop > 4f) {
                    val maxSafeDyFromCorner = (2f * sqrt(maxDrop)).coerceAtLeast(1.2f)
                    if (dyFromCorner > maxSafeDyFromCorner) {
                        val clampStrength = blend * (1f - evalSmoothStep(0.62f, 0.78f, p))
                        dyFromCorner = dyFromCorner * (1f - clampStrength) + maxSafeDyFromCorner * clampStrength
                    }
                }
            }

            finalizeCornerGeometry(
                w = w,
                h = h,
                ax = ax,
                dyFromCorner = dyFromCorner,
                armFactor = 0.5f,
                bell = bell,
                fromTop = fromTop,
                minSpineX = -Float.MAX_VALUE,
                out = out
            )
        }

        /**
         * v3.10.2 平板双栏「三区联动 + 真 2D 跨书脊整页连续曲线」求解器：
         * - 无论点/拖右上角、右中段还是右下角（以及向后翻左半页的左上/左中/左下），纸页全部 100% 联动真实触点；
         * - 拖拽时自由角横跨全屏直跟手指过中缝，左/右半屏交界处保持书脊锁定 `ex > midX` & `cx >= midX`，
         *   落平瞬间折线精准收敛为中缝 `x = midX`、双重反射收敛为单位矩阵 0px 重合。
         */
        internal fun solveDualSpreadCurlPoints(
            t: Float,
            width: Float,
            height: Float,
            rawTouchY: Float,
            out: MutableBezierCurlPoints,
            dragBlend: Float = 0f,
            rawTouchX: Float = -1f,
            rawTouchDownX: Float = -1f,
            rawTouchDownY: Float = -1f,
            mirrorHorizontal: Boolean = false
        ) {
            val p = t.coerceIn(0.0005f, 0.9995f)
            val w = width.coerceAtLeast(2f)
            val h = height.coerceAtLeast(2f)
            val midX = w * 0.5f
            val bell = sin(p * PI).toFloat().coerceIn(0f, 1f)
            val blend = dragBlend.coerceIn(0f, 1f)

            val anchorY = when {
                rawTouchDownY > 0f -> rawTouchDownY
                rawTouchY > 0f -> rawTouchY
                else -> h * 0.78f
            }
            val liveY = if (rawTouchY > 0f) rawTouchY else anchorY
            val anchorFrac = (anchorY / h).coerceIn(0.02f, 0.98f)
            val liveFrac = (liveY / h).coerceIn(0.02f, 0.98f)

            val isTopZone = anchorFrac < 0.34f
            val isBottomZone = anchorFrac > 0.66f
            val isCenterZone = !isTopZone && !isBottomZone

            val centerDelta = liveFrac - 0.5f
            val fromTop = when {
                isTopZone -> true
                isBottomZone -> false
                else -> centerDelta < 0f
            }

            // 自由角横坐标 ax：标准化至「右外角 W -> 左外角 0」坐标系，拖拽时紧跟手指跨越中缝
            val autoAx = w * (1f - p)
            val ax = if (blend > 0.001f && rawTouchX >= 0f) {
                val localX = if (mirrorHorizontal) (w - rawTouchX) else rawTouchX
                val localDownX = if (rawTouchDownX > 0f) {
                    if (mirrorHorizontal) (w - rawTouchDownX) else rawTouchDownX
                } else w
                val dragDx = (localDownX - localX).coerceAtLeast(0f)
                val gain = (w / localDownX.coerceAtLeast(w * 0.45f)).coerceIn(1.0f, 1.45f)
                val dragAx = (w - dragDx * gain).coerceIn(w * 0.001f, w - 1f)
                autoAx + (dragAx - autoAx) * blend
            } else {
                autoAx
            }
            val effectiveP = (1f - ax / w).coerceIn(0.0005f, 0.9995f)
            val effectiveBell = sin(effectiveP * PI).toFloat().coerceIn(0f, 1f)
            val dxFromCorner = (w - ax).coerceAtLeast(1f)

            val localAnchorY = if (fromTop) anchorY else (h - anchorY)
            val localLiveY = if (fromTop) liveY else (h - liveY)
            val distFromCornerNorm = (localAnchorY / (h * 0.5f)).coerceIn(0.08f, 1f)

            val autoLift = if (isCenterZone) {
                val absOffset = abs(anchorFrac - 0.5f)
                val tiltFrac = (absOffset / 0.16f).coerceIn(0f, 1f)
                h * (0.004f + 0.048f * tiltFrac * tiltFrac) * effectiveBell
            } else {
                val archRatio = 0.145f - 0.060f * distFromCornerNorm
                h * archRatio * effectiveBell
            }

            val targetLift = if (blend > 0.001f && rawTouchY > 0f) {
                val dragLift = if (isCenterZone) {
                    val absDelta = abs(centerDelta)
                    val gentleRoll = h * 0.022f * ((absDelta / 0.14f).coerceIn(0f, 1f)).let { it * it } * effectiveBell
                    val cornerPull = evalSmoothStep(0.14f, 0.34f, absDelta)
                    val cornerTarget = localLiveY.coerceIn(0.8f, h * 0.42f) * (0.35f + 0.65f * effectiveBell)
                    gentleRoll + (cornerTarget - gentleRoll) * cornerPull
                } else {
                    val onsetSmooth = evalSmoothStep(0f, max(36f, w * 0.06f), dxFromCorner)
                    val fingerTarget = localLiveY.coerceIn(0.8f, h * 0.42f) * (0.35f + 0.65f * effectiveBell)
                    autoLift * (1f - onsetSmooth) + fingerTarget * onsetSmooth
                }
                autoLift + (dragLift - autoLift) * blend
            } else {
                autoLift
            }

            // 数学铁律：保证 ex 严格 > midX 且落平时精确收敛至 midX（折线收敛为书脊垂线）
            val maxSafeDyLift = 0.80f * w * sqrt(effectiveP * (1f - effectiveP))
            val dyFromCorner = min(targetLift, min(dxFromCorner * 0.54f, maxSafeDyLift)).coerceIn(0.4f, h * 0.40f)

            finalizeCornerGeometry(
                w = w,
                h = h,
                ax = ax,
                dyFromCorner = dyFromCorner,
                armFactor = 0.44f * effectiveBell,
                bell = effectiveBell,
                fromTop = fromTop,
                minSpineX = midX + 0.25f,
                out = out
            )
        }

        internal fun computeBezierCurlSnapshot(
            t: Float,
            width: Float,
            height: Float,
            rawTouchY: Float,
            dragBlend: Float = 0f,
            rawTouchX: Float = -1f,
            rawTouchDownX: Float = -1f,
            rawTouchDownY: Float = -1f,
            isBackwardDrag: Boolean = false
        ): BezierCurlSnapshot {
            val tmp = MutableBezierCurlPoints()
            solveBezierCurlPoints(
                t = t,
                width = width,
                height = height,
                rawTouchY = rawTouchY,
                out = tmp,
                dragBlend = dragBlend,
                rawTouchX = rawTouchX,
                rawTouchDownX = rawTouchDownX,
                rawTouchDownY = rawTouchDownY,
                isBackwardDrag = isBackwardDrag
            )
            return BezierCurlSnapshot(
                ax = tmp.ax, ay = tmp.ay,
                ex = tmp.ex, ey = tmp.ey,
                hx = tmp.hx, hy = tmp.hy,
                cx = tmp.cx, cy = tmp.cy,
                jx = tmp.jx, jy = tmp.jy,
                bx = tmp.bx, by = tmp.by,
                kx = tmp.kx, ky = tmp.ky,
                dx = tmp.dx, dy = tmp.dy,
                ix = tmp.ix, iy = tmp.iy,
                bell = tmp.bell,
                fromTop = tmp.fromTop
            )
        }

        internal fun computeDualSpreadCurlSnapshot(
            t: Float,
            width: Float,
            height: Float,
            rawTouchY: Float,
            dragBlend: Float = 0f,
            rawTouchX: Float = -1f,
            rawTouchDownX: Float = -1f,
            rawTouchDownY: Float = -1f,
            mirrorHorizontal: Boolean = false
        ): BezierCurlSnapshot {
            val tmp = MutableBezierCurlPoints()
            solveDualSpreadCurlPoints(
                t = t,
                width = width,
                height = height,
                rawTouchY = rawTouchY,
                out = tmp,
                dragBlend = dragBlend,
                rawTouchX = rawTouchX,
                rawTouchDownX = rawTouchDownX,
                rawTouchDownY = rawTouchDownY,
                mirrorHorizontal = mirrorHorizontal
            )
            return BezierCurlSnapshot(
                ax = tmp.ax, ay = tmp.ay,
                ex = tmp.ex, ey = tmp.ey,
                hx = tmp.hx, hy = tmp.hy,
                cx = tmp.cx, cy = tmp.cy,
                jx = tmp.jx, jy = tmp.jy,
                bx = tmp.bx, by = tmp.by,
                kx = tmp.kx, ky = tmp.ky,
                dx = tmp.dx, dy = tmp.dy,
                ix = tmp.ix, iy = tmp.iy,
                bell = tmp.bell,
                fromTop = tmp.fromTop
            )
        }

        /**
         * 单栏拟真 3D 整页书脊翻页纯几何度量（保留供历史单测兼容校验）。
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
         * 单栏仿真翻页背面油墨微透联动策略（历史兼容契约）：
         * - 复古新闻纸（NEWSPRINT）在 100% 不透明实心纸背上采用更明显的反面油墨印痕；
         * - 其余纸感采用克制雅致的微信读书级柔和透墨。
         */
        internal fun shouldDrawCurlBackBleedThrough(paperTexture: PaperTextureType): Boolean =
            paperTexture == PaperTextureType.NEWSPRINT

        /**
         * v3.10.1 微信读书/番茄小说级单栏纸背镜像文字柔墨透明度（0..255）：
         * 全纸感均在不透明厚纸背上渲染柔和反字（告别光秃秃纯色三角），新闻纸微强、深色模式克制降噪。
         */
        internal fun resolveCurlBackTextAlpha(paperTexture: PaperTextureType, isDark: Boolean): Int = when {
            paperTexture == PaperTextureType.NEWSPRINT && isDark -> 54
            paperTexture == PaperTextureType.NEWSPRINT -> 68
            isDark -> 40
            else -> 52
        }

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
        density: Float = 2f,
        touchX: Float = -1f,
        dragBlend: Float = 0f,
        touchDownX: Float = -1f,
        touchDownY: Float = -1f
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
                        rawTouchX = touchX,
                        rawTouchY = touchY,
                        rawTouchDownX = touchDownX,
                        rawTouchDownY = touchDownY,
                        dragBlend = dragBlend,
                        paperColor = paperColor,
                        paperTexture = paperTexture,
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
                        rawTouchX = touchX,
                        rawTouchY = touchY,
                        rawTouchDownX = touchDownX,
                        rawTouchDownY = touchDownY,
                        dragBlend = dragBlend,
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
     * v3.10.1 平板双栏「整页跨书脊连续 2D 贝塞尔曲线翻页」（Apple Books / 微信读书 iPad 级，0 每帧分配）：
     * - 彻底消除 50% 中缝硬切拼接！整张书页从右外角连续平滑跨过书脊落平到左外角（或向后镜像对称）；
     * - 翻动中的纸背采用「双重反射定理」实时渲染下一页的对面半页（`Reflect(line e-h) * Reflect(x = midX)`），
     *   在 `p -> 1` 落平瞬间自动收敛为单位矩阵，与目标半页 0.0px 无缝重合、零跳变、零卡通黑框！
     */
    private fun drawDualColumnBookFlip(
        canvas: Canvas,
        width: Float,
        height: Float,
        currentBitmap: Bitmap,
        targetBitmap: Bitmap,
        progress: Float,
        isForward: Boolean,
        rawTouchX: Float,
        rawTouchY: Float,
        rawTouchDownX: Float,
        rawTouchDownY: Float,
        dragBlend: Float,
        paperColor: Int,
        paperTexture: PaperTextureType,
        isDark: Boolean,
        density: Float
    ) {
        val midX = width * 0.5f
        val p = progress.coerceIn(0f, 1f)
        val (_, centerSpineWeight) = computeDualFlipShadowWeights(p)
        bitmapPaint.alpha = 255

        // Android 13+（API 33+）优先走真 3D 虚拟圆柱卷页 GPU AGSL Shader（1 次 DrawCall，Apple Books iPad 级立体翻书）
        val cylinderGpu = agslCylinderRenderer
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && cylinderGpu != null) {
            CylinderCurlSolver.solveDualColumn(
                progress = p,
                isForward = isForward,
                width = width,
                height = height,
                rawTouchX = rawTouchX,
                rawTouchY = rawTouchY,
                rawTouchDownX = rawTouchDownX,
                rawTouchDownY = rawTouchDownY,
                dragBlend = dragBlend,
                out = reusableCylinderParams
            )
            cylinderGpu.draw(
                canvas = canvas,
                width = width,
                height = height,
                frontBitmap = currentBitmap,
                underBitmap = targetBitmap,
                params = reusableCylinderParams,
                paperBackColor = resolveRealPaperBackColor(paperColor, isDark),
                backTextAlpha = resolveCurlBackTextAlpha(paperTexture, isDark),
                isDark = isDark,
                density = density
            )
            drawDualFlipContinuousCenterShadow(
                canvas = canvas,
                midX = midX,
                width = width,
                height = height,
                centerSpineWeight = centerSpineWeight,
                isDark = isDark,
                density = density
            )
            return
        }

        val mirrorHorizontal = !isForward
        val pts = reusableCurlPts
        solveDualSpreadCurlPoints(
            t = p,
            width = width,
            height = height,
            rawTouchY = rawTouchY,
            out = pts,
            dragBlend = dragBlend,
            rawTouchX = rawTouchX,
            rawTouchDownX = rawTouchDownX,
            rawTouchDownY = rawTouchDownY,
            mirrorHorizontal = mirrorHorizontal
        )

        fun mx(x: Float): Float = if (mirrorHorizontal) width - x else x

        val ax = mx(pts.ax); val ay = pts.ay
        val fx = mx(pts.fx); val fy = pts.fy
        val ex = mx(pts.ex); val ey = pts.ey
        val hx = mx(pts.hx); val hy = pts.hy
        val cx = mx(pts.cx); val cy = pts.cy
        val jx = mx(pts.jx); val jy = pts.jy
        val bx = mx(pts.bx); val by = pts.by
        val kx = mx(pts.kx); val ky = pts.ky
        val dxPt = mx(pts.dx); val dyPt = pts.dy
        val ixPt = mx(pts.ix); val iyPt = pts.iy
        val bell = pts.bell
        val env = smoothStep(0f, 0.06f, p) * smoothStep(0f, 0.06f, 1f - p)

        // 构造严格无缝互补的 Path0（翻起区）与 Path1（下层露出区，含垂直平卷解析矩形与极端折角安全截断）
        buildSeamlessCurlPaths(
            curlPath = curlAreaPath,
            underPath = underAreaPath,
            sheetHeight = height,
            fromTop = pts.fromTop,
            isVerticalRoll = pts.isVerticalRoll,
            ax = ax, ay = ay,
            fx = fx, fy = fy,
            ex = ex, ey = ey,
            hx = hx, hy = hy,
            cx = cx, cy = cy,
            jx = jx, jy = jy,
            bx = bx, by = by,
            kx = kx, ky = ky,
            dxPt = dxPt, dyPt = dyPt,
            ixPt = ixPt, iyPt = iyPt
        )

        // 垂直于折线 e->h 且指向自由书角 f（下层新页侧）的单位法向量
        val foldDx = hx - ex
        val foldDy = hy - ey
        val foldLen = kotlin.math.hypot(foldDx, foldDy).coerceAtLeast(1f)
        var nx = -foldDy / foldLen
        var ny = foldDx / foldLen
        if ((fx - ex) * nx + (fy - ey) * ny < 0f) {
            nx = -nx
            ny = -ny
        }
        val midScreenY = height * 0.5f
        val ridgeDy = iyPt - dyPt
        val ridgeT = if (abs(ridgeDy) > 1f) ((midScreenY - dyPt) / ridgeDy).coerceIn(0f, 1f) else 0.5f
        val ridgeAnchorX = dxPt + (ixPt - dxPt) * ridgeT
        val ridgeAnchorY = dyPt + ridgeDy * ridgeT

        val activeHalfLeft = if (isForward) midX else 0f
        val activeHalfRight = if (isForward) width else midX
        val staticHalfLeft = if (isForward) 0f else midX
        val staticHalfRight = if (isForward) midX else width

        // 1. 静态基底：静止侧保留当前旧半页，掀开侧预先铺好目标新半页
        canvas.save()
        canvas.clipRect(staticHalfLeft, 0f, staticHalfRight, height)
        canvas.drawBitmap(currentBitmap, 0f, 0f, bitmapPaint)
        canvas.restore()

        canvas.save()
        canvas.clipRect(activeHalfLeft, 0f, activeHalfRight, height)
        canvas.drawBitmap(targetBitmap, 0f, 0f, bitmapPaint)
        canvas.restore()

        // 2. 掀开侧下层露出新半页的柔和指数投射影（activeHalf ∩ Path0 ∩ Path1）
        val underShadowW = (38f * density) * (0.34f + 0.66f * bell)
        val underShadowAlpha = ((if (isDark) 132f else 84f) * (0.20f + 0.80f * bell) * env).toInt().coerceIn(0, 140)
        if (underShadowAlpha > 0) {
            canvas.save()
            canvas.clipRect(activeHalfLeft, 0f, activeHalfRight, height)
            canvas.clipPath(curlAreaPath)
            canvas.clipPath(underAreaPath)
            if (applyUnitLinearGradient(
                    shadowPaint,
                    unitCastShadowShader,
                    ridgeAnchorX,
                    ridgeAnchorY,
                    ridgeAnchorX + nx * underShadowW,
                    ridgeAnchorY + ny * underShadowW,
                    underShadowAlpha
                )
            ) {
                canvas.drawRect(activeHalfLeft, 0f, activeHalfRight, height, shadowPaint)
                shadowPaint.shader = null
                shadowPaint.alpha = 255
            }
            canvas.restore()
        }

        // 3. 未翻起的旧半页正面（activeHalf \ Path0）+ 弯弧外沿轻柔接触影
        canvas.save()
        canvas.clipRect(activeHalfLeft, 0f, activeHalfRight, height)
        canvas.clipOutPath(curlAreaPath)
        canvas.drawBitmap(currentBitmap, 0f, 0f, bitmapPaint)

        val frontShadowW = (if (pts.isVerticalRoll) 22f else 18f) * density * (0.28f + 0.72f * bell)
        val frontShadowAlpha = ((if (isDark) 82f else 44f) * bell * env).toInt().coerceIn(0, 92)
        if (frontShadowAlpha > 0) {
            val baseAnchorX: Float
            val baseAnchorY: Float
            if (pts.isVerticalRoll) {
                baseAnchorX = ax
                baseAnchorY = midScreenY
            } else {
                val baseDy = jy - cy
                val baseT = if (abs(baseDy) > 1f) ((midScreenY - cy) / baseDy).coerceIn(0f, 1f) else 0.5f
                baseAnchorX = cx + (jx - cx) * baseT
                baseAnchorY = cy + baseDy * baseT
            }
            if (applyUnitLinearGradient(
                    shadowPaint,
                    unitShadowShader,
                    baseAnchorX,
                    baseAnchorY,
                    baseAnchorX - nx * frontShadowW,
                    baseAnchorY - ny * frontShadowW,
                    frontShadowAlpha
                )
            ) {
                canvas.drawRect(activeHalfLeft, 0f, activeHalfRight, height, shadowPaint)
                shadowPaint.shader = null
                shadowPaint.alpha = 255
            }
        }
        canvas.restore()

        // 4. 翻过中缝的纸背边缘在旧对页上投下的柔和浮空落影（staticHalf \ Path0）
        val crossDropWeight = smoothStep(0.36f, 0.68f, p) * (1f - smoothStep(0.86f, 1f, p))
        val crossDropAlpha = ((if (isDark) 86f else 48f) * crossDropWeight).toInt().coerceIn(0, 96)
        if (crossDropAlpha > 0) {
            val edgeDx = kx - ax
            val edgeDy = ky - ay
            val edgeLen = kotlin.math.hypot(edgeDx, edgeDy).coerceAtLeast(1f)
            var enx = -edgeDy / edgeLen
            var eny = edgeDx / edgeLen
            // 指向纸背外部（远离折脊）
            if ((ax - ridgeAnchorX) * enx + (ay - ridgeAnchorY) * eny < 0f) {
                enx = -enx
                eny = -eny
            }
            val edgeT = if (abs(edgeDy) > 1f) ((midScreenY - ay) / edgeDy).coerceIn(0f, 1f) else 0.5f
            val edgeAnchorX = ax + edgeDx * edgeT
            val edgeAnchorY = ay + edgeDy * edgeT
            val dropW = (24f * density) * (0.45f + 0.55f * crossDropWeight)
            canvas.save()
            canvas.clipRect(staticHalfLeft, 0f, staticHalfRight, height)
            canvas.clipOutPath(curlAreaPath)
            if (applyUnitLinearGradient(
                    shadowPaint,
                    unitBackDropShadowShader,
                    edgeAnchorX,
                    edgeAnchorY,
                    edgeAnchorX + enx * dropW,
                    edgeAnchorY + eny * dropW,
                    crossDropAlpha
                )
            ) {
                canvas.drawRect(staticHalfLeft, 0f, staticHalfRight, height, shadowPaint)
                shadowPaint.shader = null
                shadowPaint.alpha = 255
            }
            canvas.restore()
        }

        // 5. 翻动中的弯曲纸背（全屏精确 Path0 \ Path1，零月牙漏缝、零黑边描边）
        canvas.save()
        canvas.clipPath(curlAreaPath)
        canvas.clipOutPath(underAreaPath)

        // 5a. 实心纸背底色兜底（避免边缘抗锯齿漏色）
        backTintPaint.style = Paint.Style.FILL
        backTintPaint.color = resolveRealPaperBackColor(paperColor, isDark)
        canvas.drawRect(0f, 0f, width, height, backTintPaint)

        // 5b. 双重反射精确渲染下一页对面半页：Reflect(line e-h) * Reflect(x = midX)
        val foldAngleDeg = (atan2(foldDy, foldDx) * (180.0 / PI)).toFloat()
        reflectMatrix.reset()
        reflectMatrix.setScale(-1f, 1f)
        reflectMatrix.postTranslate(width, 0f)
        reflectMatrix.postTranslate(-ex, -ey)
        reflectMatrix.postRotate(-foldAngleDeg)
        reflectMatrix.postScale(1f, -1f)
        reflectMatrix.postRotate(foldAngleDeg)
        reflectMatrix.postTranslate(ex, ey)

        val bmpW = targetBitmap.width
        val bmpH = targetBitmap.height
        val midBmpX = bmpW / 2
        if (isForward) {
            dualSrcRect.set(0, 0, midBmpX, bmpH)
            dualDstRect.set(0f, 0f, midX, height)
        } else {
            dualSrcRect.set(midBmpX, 0, bmpW, bmpH)
            dualDstRect.set(midX, 0f, width, height)
        }
        canvas.save()
        canvas.concat(reflectMatrix)
        canvas.drawBitmap(targetBitmap, dualSrcRect, dualDstRect, bitmapPaint)
        canvas.restore()

        // 5c. 纸背哑光卷弧受光（随 bell 呼吸缩放，落平瞬间精确归 0 与静止页零色差）
        val projDist = ((ax - ridgeAnchorX) * (-nx) + (ay - ridgeAnchorY) * (-ny)).coerceAtLeast(18f * density)
        val curlShader = if (isDark) unitBackCurlDarkShader else unitBackCurlLightShader
        val curlAlpha = ((if (isDark) 138f else 118f) * bell * env).toInt().coerceIn(0, 152)
        creasePaint.style = Paint.Style.FILL
        if (curlAlpha > 0 && applyUnitLinearGradient(
                creasePaint,
                curlShader,
                ridgeAnchorX,
                ridgeAnchorY,
                ridgeAnchorX - nx * projDist,
                ridgeAnchorY - ny * projDist,
                curlAlpha
            )
        ) {
            canvas.drawRect(0f, 0f, width, height, creasePaint)
            creasePaint.shader = null
            creasePaint.alpha = 255
        }
        canvas.restore()

        // 6. 中缝连续立体柔影
        drawDualFlipContinuousCenterShadow(
            canvas = canvas,
            midX = midX,
            width = width,
            height = height,
            centerSpineWeight = centerSpineWeight,
            isDark = isDark,
            density = density
        )
    }

    /**
     * 独立于半页切片的中缝连续对称柔影（零每帧分配）：
     * 在纸张翻越书脊中线时自然加深立体脊影，彻底消除闪烁与断层。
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
     * v3.10.1 微信读书 / 番茄小说级 2D 贝塞尔曲线单页仿真渲染器（零每帧分配、120Hz 满帧）：
     * - 采用 `Path0` (`curlAreaPath`) 与 `Path1` (`underAreaPath`) 严格无缝三分区裁剪：
     *   1) 前页：`Screen \ Path0` + 沿弯弧外沿柔影；
     *   2) 下层新页：`Path0 ∩ Path1` + 沿公切折脊 `d-i` 5 阶指数丝绒投射影；
     *   3) 弯曲纸背：`Path0 \ Path1`（精确贝塞尔弧边，彻底消灭折线切弦月牙漏缝与卡通黑框！）
     *      内含不透明厚纸底色 + 全材质柔和轴对称背面镜像文字 + 哑光真纸卷弧受光。
     */
    private fun drawBezierSheetCurl(
        canvas: Canvas,
        sheetWidth: Float,
        sheetHeight: Float,
        frontBitmap: Bitmap,
        underBitmap: Bitmap,
        bitmapOffsetX: Float,
        localT: Float,
        rawTouchX: Float,
        rawTouchY: Float,
        rawTouchDownX: Float,
        rawTouchDownY: Float,
        dragBlend: Float,
        isBackwardDrag: Boolean,
        paperColor: Int,
        paperTexture: PaperTextureType,
        isDark: Boolean,
        density: Float,
        mirrorHorizontal: Boolean
    ) {
        val t = localT.coerceIn(0f, 1f)
        bitmapPaint.alpha = 255
        if (t <= 0.001f) {
            canvas.drawBitmap(frontBitmap, bitmapOffsetX, 0f, bitmapPaint)
            return
        }
        if (t >= 0.999f) {
            canvas.drawBitmap(underBitmap, bitmapOffsetX, 0f, bitmapPaint)
            return
        }

        val pts = reusableCurlPts
        solveBezierCurlPoints(
            t = t,
            width = sheetWidth,
            height = sheetHeight,
            rawTouchY = rawTouchY,
            out = pts,
            dragBlend = dragBlend,
            rawTouchX = rawTouchX,
            rawTouchDownX = rawTouchDownX,
            rawTouchDownY = rawTouchDownY,
            isBackwardDrag = isBackwardDrag
        )

        fun mx(x: Float): Float = if (mirrorHorizontal) sheetWidth - x else x

        val ax = mx(pts.ax); val ay = pts.ay
        val fx = mx(pts.fx); val fy = pts.fy
        val ex = mx(pts.ex); val ey = pts.ey
        val hx = mx(pts.hx); val hy = pts.hy
        val cx = mx(pts.cx); val cy = pts.cy
        val jx = mx(pts.jx); val jy = pts.jy
        val bx = mx(pts.bx); val by = pts.by
        val kx = mx(pts.kx); val ky = pts.ky
        val dxPt = mx(pts.dx); val dyPt = pts.dy
        val ixPt = mx(pts.ix); val iyPt = pts.iy
        val bell = pts.bell
        val env = smoothStep(0f, 0.06f, t) * smoothStep(0f, 0.06f, 1f - t)

        // 严格互补三分区 Path0（已掀开+纸背）与 Path1（下层露出区，含垂直平卷与极端折角安全截断）
        buildSeamlessCurlPaths(
            curlPath = curlAreaPath,
            underPath = underAreaPath,
            sheetHeight = sheetHeight,
            fromTop = pts.fromTop,
            isVerticalRoll = pts.isVerticalRoll,
            ax = ax, ay = ay,
            fx = fx, fy = fy,
            ex = ex, ey = ey,
            hx = hx, hy = hy,
            cx = cx, cy = cy,
            jx = jx, jy = jy,
            bx = bx, by = by,
            kx = kx, ky = ky,
            dxPt = dxPt, dyPt = dyPt,
            ixPt = ixPt, iyPt = iyPt
        )

        // 垂直于折线 e->h 且指向自由书角 f（下层新页侧）的单位法向量
        val foldDx = hx - ex
        val foldDy = hy - ey
        val foldLen = kotlin.math.hypot(foldDx, foldDy).coerceAtLeast(1f)
        var nx = -foldDy / foldLen
        var ny = foldDx / foldLen
        if ((fx - ex) * nx + (fy - ey) * ny < 0f) {
            nx = -nx
            ny = -ny
        }
        val midScreenY = sheetHeight * 0.5f
        val ridgeDy = iyPt - dyPt
        val ridgeT = if (abs(ridgeDy) > 1f) ((midScreenY - dyPt) / ridgeDy).coerceIn(0f, 1f) else 0.5f
        val ridgeAnchorX = dxPt + (ixPt - dxPt) * ridgeT
        val ridgeAnchorY = dyPt + ridgeDy * ridgeT

        // 1. 底层目标页 + 沿折脊 d-i 投射到下层页的 5 阶指数丝绒柔影（Path0 ∩ Path1）
        canvas.drawBitmap(underBitmap, bitmapOffsetX, 0f, bitmapPaint)

        val underShadowW = (38f * density) * (0.34f + 0.66f * bell)
        val underShadowAlpha = ((if (isDark) 136f else 86f) * (0.22f + 0.78f * bell) * env).toInt().coerceIn(0, 144)
        if (underShadowAlpha > 0) {
            canvas.save()
            canvas.clipPath(curlAreaPath)
            canvas.clipPath(underAreaPath)
            if (applyUnitLinearGradient(
                    shadowPaint,
                    unitCastShadowShader,
                    ridgeAnchorX,
                    ridgeAnchorY,
                    ridgeAnchorX + nx * underShadowW,
                    ridgeAnchorY + ny * underShadowW,
                    underShadowAlpha
                )
            ) {
                canvas.drawRect(0f, 0f, sheetWidth, sheetHeight, shadowPaint)
                shadowPaint.shader = null
                shadowPaint.alpha = 255
            }
            canvas.restore()
        }

        // 2. 未翻起的前页正面（Screen \ Path0）+ 翻起纸角在前页上留下的微弱外沿浮影
        canvas.save()
        canvas.clipOutPath(curlAreaPath)
        canvas.drawBitmap(frontBitmap, bitmapOffsetX, 0f, bitmapPaint)

        // 2b. 翻起纸角/卷边在前页上留下的微弱外沿浮影（平卷模式紧贴自由边 ax 向左洒影）
        val frontShadowW = (if (pts.isVerticalRoll) 22f else 18f) * density * (0.30f + 0.70f * bell)
        val frontShadowAlpha = ((if (isDark) 84f else 46f) * bell * env).toInt().coerceIn(0, 94)
        if (frontShadowAlpha > 0) {
            val baseAnchorX: Float
            val baseAnchorY: Float
            if (pts.isVerticalRoll) {
                baseAnchorX = ax
                baseAnchorY = midScreenY
            } else {
                val baseDy = jy - cy
                val baseT = if (abs(baseDy) > 1f) ((midScreenY - cy) / baseDy).coerceIn(0f, 1f) else 0.5f
                baseAnchorX = cx + (jx - cx) * baseT
                baseAnchorY = cy + baseDy * baseT
            }
            if (applyUnitLinearGradient(
                    shadowPaint,
                    unitShadowShader,
                    baseAnchorX,
                    baseAnchorY,
                    baseAnchorX - nx * frontShadowW,
                    baseAnchorY - ny * frontShadowW,
                    frontShadowAlpha
                )
            ) {
                canvas.drawRect(0f, 0f, sheetWidth, sheetHeight, shadowPaint)
                shadowPaint.shader = null
                shadowPaint.alpha = 255
            }
        }
        canvas.restore()

        // 3. 翻起弯曲的厚纸背面（精确 Path0 \ Path1：丝滑贝塞尔弧缘，0 漏缝、0 卡通黑边）
        canvas.save()
        canvas.clipPath(curlAreaPath)
        canvas.clipOutPath(underAreaPath)

        // 3a. 100% 不透明实体厚纸底色
        backTintPaint.style = Paint.Style.FILL
        backTintPaint.color = resolveRealPaperBackColor(paperColor, isDark)
        canvas.drawRect(0f, 0f, sheetWidth, sheetHeight, backTintPaint)

        // 3b. 微信读书/番茄小说级柔和轴对称背面镜像文字（去饱和淡墨 Filter，全纸感真实透墨不发脏）
        val foldAngleDeg = (atan2(foldDy, foldDx) * (180.0 / PI)).toFloat()
        reflectMatrix.reset()
        reflectMatrix.postTranslate(bitmapOffsetX - ex, -ey)
        reflectMatrix.postRotate(-foldAngleDeg)
        reflectMatrix.postScale(1f, -1f)
        reflectMatrix.postRotate(foldAngleDeg)
        reflectMatrix.postTranslate(ex, ey)
        backContentPaint.colorFilter = if (isDark) backContentDarkFilter else backContentLightFilter
        backContentPaint.alpha = resolveCurlBackTextAlpha(paperTexture, isDark)
        canvas.drawBitmap(frontBitmap, reflectMatrix, backContentPaint)

        // 3c. 沿折脊法线到书角 a 的哑光真纸卷弧受光（折脊内凹微影 -> 拱顶柔漫反射 -> 纸角柔和收边）
        val projDist = ((ax - ridgeAnchorX) * (-nx) + (ay - ridgeAnchorY) * (-ny)).coerceAtLeast(16f * density)
        val curlShader = if (isDark) unitBackCurlDarkShader else unitBackCurlLightShader
        val curlAlpha = ((if (isDark) 142f else 124f) * (0.38f + 0.62f * bell) * env).toInt().coerceIn(0, 156)
        creasePaint.style = Paint.Style.FILL
        if (curlAlpha > 0 && applyUnitLinearGradient(
                creasePaint,
                curlShader,
                ridgeAnchorX,
                ridgeAnchorY,
                ridgeAnchorX - nx * projDist,
                ridgeAnchorY - ny * projDist,
                curlAlpha
            )
        ) {
            canvas.drawRect(0f, 0f, sheetWidth, sheetHeight, creasePaint)
            creasePaint.shader = null
            creasePaint.alpha = 255
        }
        canvas.restore()
    }

    /**
     * v3.10.2 单栏微信读书/番茄级「三区联动 + 真 2D 指尖直驱」曲线仿真翻页（0 分配 120Hz 满帧）。
     */
    private fun drawSingleColumnCurl(
        canvas: Canvas,
        width: Float,
        height: Float,
        currentBitmap: Bitmap,
        targetBitmap: Bitmap,
        progress: Float,
        isForward: Boolean,
        rawTouchX: Float,
        rawTouchY: Float,
        rawTouchDownX: Float,
        rawTouchDownY: Float,
        dragBlend: Float,
        paperColor: Int,
        paperTexture: PaperTextureType,
        isDark: Boolean,
        density: Float
    ) {
        val turningBmp = if (isForward) currentBitmap else targetBitmap
        val underBmp = if (isForward) targetBitmap else currentBitmap
        val t = (if (isForward) progress else (1f - progress)).coerceIn(0f, 1f)

        // Android 13+（API 33+）优先走真 3D 虚拟圆柱卷页 GPU AGSL Shader（支持全屏任意位置滑动、正中真3D平卷、四角斜卷，1 次 DrawCall 满帧 120Hz）
        val cylinderGpu = agslCylinderRenderer
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && cylinderGpu != null) {
            CylinderCurlSolver.solveSingleColumn(
                t = t,
                width = width,
                height = height,
                rawTouchX = rawTouchX,
                rawTouchY = rawTouchY,
                rawTouchDownX = rawTouchDownX,
                rawTouchDownY = rawTouchDownY,
                dragBlend = dragBlend,
                isBackwardDrag = !isForward,
                out = reusableCylinderParams
            )
            cylinderGpu.draw(
                canvas = canvas,
                width = width,
                height = height,
                frontBitmap = turningBmp,
                underBitmap = underBmp,
                params = reusableCylinderParams,
                paperBackColor = resolveRealPaperBackColor(paperColor, isDark),
                backTextAlpha = resolveCurlBackTextAlpha(paperTexture, isDark),
                isDark = isDark,
                density = density
            )
            return
        }

        drawBezierSheetCurl(
            canvas = canvas,
            sheetWidth = width,
            sheetHeight = height,
            frontBitmap = turningBmp,
            underBitmap = underBmp,
            bitmapOffsetX = 0f,
            localT = t,
            rawTouchX = rawTouchX,
            rawTouchY = rawTouchY,
            rawTouchDownX = rawTouchDownX,
            rawTouchDownY = rawTouchDownY,
            dragBlend = dragBlend,
            isBackwardDrag = !isForward,
            paperColor = paperColor,
            paperTexture = paperTexture,
            isDark = isDark,
            density = density,
            mirrorHorizontal = false
        )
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
