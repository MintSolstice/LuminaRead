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
            drawFooter(canvas, spec, page, totalPagesInChapter, batteryPercent)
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
        batteryPercent: Int?
    ) {
        metaPaint.textSize = 11f * spec.scaledDensity
        metaPaint.color = withAlpha(spec.secondaryColor, 155)
        metaPaint.typeface = Typeface.SANS_SERIF
        val baseline = spec.heightPx - spec.marginBottomPx - 8f * spec.density
        val leftX = spec.marginHorizontalPx
        val rightX = spec.widthPx - spec.marginHorizontalPx

        val leftText = when {
            spec.config.showClock && spec.config.showBattery && batteryPercent != null ->
                "${getCachedTimeString()}  $batteryPercent%"
            spec.config.showClock -> getCachedTimeString()
            spec.config.showBattery && batteryPercent != null -> "$batteryPercent%"
            else -> ""
        }
        if (leftText.isNotEmpty()) {
            canvas.drawText(leftText, leftX, baseline, metaPaint)
        }

        if (spec.config.showProgress) {
            val pct = (page.progressInChapter * 100f).roundToInt().coerceIn(0, 100)
            val rightText = "${page.pageIndex + 1}/$totalPagesInChapter  ·  $pct%"
            val tw = metaPaint.measureText(rightText)
            canvas.drawText(rightText, rightX - tw, baseline, metaPaint)
        }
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

        val layout = PageLayoutEngine.buildStaticLayout(
            text = run.text,
            spans = run.spans,
            paint = paint,
            width = layoutWidth,
            lineSpacingMult = lineSpacing,
            align = run.align,
            indentPx = run.indentPx,
            justify = spec.config.justifyText && run.align == BlockAlign.JUSTIFY && !run.isHeading && !run.isCode,
            accentColor = spec.accentColor
        )

        canvas.save()
        canvas.translate(drawLeft, if (run.isCode) top + 7f * spec.density else top)

        val runStart = run.charOffsetInChapter
        val runEnd = runStart + run.text.length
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
        highlightPaint.color = colorInt

        for (line in startLine..endLine) {
            val lineS = if (line == startLine) start else layout.getLineStart(line)
            val lineE = if (line == endLine) end else layout.getLineEnd(line)
            val x1 = layout.getPrimaryHorizontal(lineS)
            val x2 = if (line == endLine) layout.getPrimaryHorizontal(lineE) else layout.getLineRight(line)
            val left = min(x1, x2)
            val right = max(x1, x2).coerceAtLeast(left + 4f)
            val top = layout.getLineTop(line).toFloat()
            val bottom = layout.getLineBottom(line).toFloat()

            if (style.equals("UNDERLINE", ignoreCase = true)) {
                highlightPaint.style = Paint.Style.STROKE
                highlightPaint.strokeWidth = max(1.5f, 1.8f * density)
                canvas.drawLine(left, bottom - 2f * density, right, bottom - 2f * density, highlightPaint)
            } else {
                highlightPaint.style = Paint.Style.FILL
                selectionRect.set(left, top + 1f * density, right, bottom - 1f * density)
                canvas.drawRoundRect(selectionRect, 3f * density, 3f * density, highlightPaint)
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
        val preview = page.footnotePreviews.firstOrNull() ?: return
        val y = spec.heightPx - spec.marginBottomPx - spec.footerReservePx - 16f * spec.density
        metaPaint.textSize = 10.5f * spec.scaledDensity
        metaPaint.color = withAlpha(spec.secondaryColor, 180)
        val line = ellipsize("[${preview.label}] ${preview.text}", metaPaint, spec.widthPx - spec.marginHorizontalPx * 2f)
        canvas.drawText(line, spec.marginHorizontalPx, y, metaPaint)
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
 * 5 种纯原生 120Hz 翻页动效合成渲染器（零每帧数组/Shader 分配）：
 * - [PageTurnEffect.CURL]：
 *   - 双栏模式：以屏幕中线 `midX = width * 0.5f` 为书脊轴线进行实体书 180° 折页翻转（`clipRect` + `Matrix.setPolyToPoly`）；
 *   - 单栏模式：动态贝塞尔折角 + 背面镜像透字 + 局部受影窄带三层投影；
 * - [PageTurnEffect.COVER] / [PageTurnEffect.SLIDE] / [PageTurnEffect.FADE] / [PageTurnEffect.NONE]。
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
    private val srcPoly = FloatArray(8)
    private val dstPoly = FloatArray(8)

    // 预分配渐变颜色与 stops 数组，消除每帧 GC
    private val curlShadowColors = IntArray(3)
    private val curlShadowStops = floatArrayOf(0f, 0.42f, 1f)
    private val creaseStops = floatArrayOf(0f, 0.26f, 0.72f, 1f)
    private val creaseColorsDark = intArrayOf(
        Color.argb(68, 0, 0, 0),
        Color.argb(30, 255, 255, 255),
        Color.argb(16, 255, 255, 255),
        Color.argb(88, 0, 0, 0)
    )
    private val creaseColorsLight = intArrayOf(
        Color.argb(34, 0, 0, 0),
        Color.argb(48, 255, 255, 255),
        Color.argb(24, 255, 255, 255),
        Color.argb(50, 0, 0, 0)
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
        /**
         * 仅在双栏对开且选择「仿真翻页」时绘制拟物书脊中缝阴影；
         * 覆盖/平移/淡入/无动画模式下保持干净纸面，避免生硬阴影破坏视觉一致性。
         */
        internal fun shouldDrawDualColumnSpineShadow(
            isDualColumn: Boolean,
            effect: PageTurnEffect
        ): Boolean = isDualColumn && effect == PageTurnEffect.CURL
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
        isDualColumn: Boolean = false,
        density: Float = 2f
    ) {
        val p = progress.coerceIn(0f, 1f)
        if (currentBitmap == null || currentBitmap.isRecycled) return
        val isDark = PageCanvasRenderer.isDarkColor(paperColor)

        val showDualSpineShadow = shouldDrawDualColumnSpineShadow(isDualColumn, effect)
        if (p <= 0.001f || targetBitmap == null || targetBitmap.isRecycled) {
            bitmapPaint.alpha = 255
            canvas.drawBitmap(currentBitmap, 0f, 0f, bitmapPaint)
            if (showDualSpineShadow) {
                drawDynamicSpineShadow(canvas, width, height, isDark, density)
            }
            return
        }
        if (p >= 0.999f || effect == PageTurnEffect.NONE) {
            bitmapPaint.alpha = 255
            canvas.drawBitmap(targetBitmap, 0f, 0f, bitmapPaint)
            if (showDualSpineShadow) {
                drawDynamicSpineShadow(canvas, width, height, isDark, density)
            }
            return
        }

        when (effect) {
            PageTurnEffect.NONE -> {
                bitmapPaint.alpha = 255
                canvas.drawBitmap(targetBitmap, 0f, 0f, bitmapPaint)
            }
            PageTurnEffect.FADE -> drawFade(canvas, currentBitmap, targetBitmap, p)
            PageTurnEffect.SLIDE -> drawSlide(canvas, width, currentBitmap, targetBitmap, p, isForward)
            PageTurnEffect.COVER -> drawCover(canvas, width, height, currentBitmap, targetBitmap, p, isForward)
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
                        isDark = isDark
                    )
                }
            }
        }

        if (showDualSpineShadow) {
            drawDynamicSpineShadow(canvas, width, height, isDark, density)
        }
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
     * 双栏实体书 180° 中缝轴线 3D 翻页：
     * - 全程使用 `clipRect`（零非矩形 `clipPath`），配合预分配 `srcPoly/dstPoly` + `Matrix.setPolyToPoly`；
     * - 前翻：底左=current左、底右=target右；前半程 current 右半页收向中线，后半程 target 左半页从中线展开；
     * - 后翻：完全镜像对称。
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
        val safeY = if (rawTouchY > 0f) rawTouchY.coerceIn(height * 0.12f, height * 0.88f) else height * 0.55f
        val yBias = ((safeY / height) - 0.5f) * 2f // -1 顶部 .. +1 底部

        bitmapPaint.alpha = 255
        if (isForward) {
            // 底层左半屏 = current 左半页
            canvas.save()
            canvas.clipRect(0f, 0f, midX, height)
            canvas.drawBitmap(currentBitmap, 0f, 0f, bitmapPaint)
            canvas.restore()

            // 底层右半屏 = target 右半页
            canvas.save()
            canvas.clipRect(midX, 0f, width, height)
            canvas.drawBitmap(targetBitmap, 0f, 0f, bitmapPaint)
            canvas.restore()

            val theta = progress * PI
            val sinT = sin(theta).toFloat()
            val cosT = cos(theta).toFloat()
            val maxSkewY = height * 0.048f * sinT
            val topLift = maxSkewY * (1f - yBias * 0.35f)
            val botLift = maxSkewY * (1f + yBias * 0.35f)

            if (progress < 0.5f) {
                // 前半程：current 右半页绕中缝收起
                val rightEdgeX = midX + midX * cosT
                drawHalfPagePerspective(
                    canvas = canvas,
                    bitmap = currentBitmap,
                    srcLeft = midX,
                    srcRight = width,
                    srcHeight = height,
                    dstLeftTopX = midX,
                    dstLeftTopY = 0f,
                    dstRightTopX = rightEdgeX,
                    dstRightTopY = -topLift * 0.45f,
                    dstRightBotX = rightEdgeX,
                    dstRightBotY = height + botLift * 0.45f,
                    dstLeftBotX = midX,
                    dstLeftBotY = height,
                    isShadowOnRight = true,
                    clipLeft = midX,
                    clipRight = width,
                    height = height,
                    sinT = sinT,
                    isDark = isDark,
                    density = density
                )
            } else {
                // 后半程：target 左半页从中缝展开铺平至左半屏
                val leftEdgeX = midX + midX * cosT // cosT 为负，范围 [midX -> 0]
                drawHalfPagePerspective(
                    canvas = canvas,
                    bitmap = targetBitmap,
                    srcLeft = 0f,
                    srcRight = midX,
                    srcHeight = height,
                    dstLeftTopX = leftEdgeX,
                    dstLeftTopY = -topLift * 0.45f,
                    dstRightTopX = midX,
                    dstRightTopY = 0f,
                    dstRightBotX = midX,
                    dstRightBotY = height,
                    dstLeftBotX = leftEdgeX,
                    dstLeftBotY = height + botLift * 0.45f,
                    isShadowOnRight = false,
                    clipLeft = 0f,
                    clipRight = midX,
                    height = height,
                    sinT = sinT,
                    isDark = isDark,
                    density = density
                )
            }
        } else {
            // 后翻镜像对称：底左=target 左半页，底右=current 右半页
            canvas.save()
            canvas.clipRect(0f, 0f, midX, height)
            canvas.drawBitmap(targetBitmap, 0f, 0f, bitmapPaint)
            canvas.restore()

            canvas.save()
            canvas.clipRect(midX, 0f, width, height)
            canvas.drawBitmap(currentBitmap, 0f, 0f, bitmapPaint)
            canvas.restore()

            val theta = progress * PI
            val sinT = sin(theta).toFloat()
            val cosT = cos(theta).toFloat()
            val maxSkewY = height * 0.048f * sinT
            val topLift = maxSkewY * (1f - yBias * 0.35f)
            val botLift = maxSkewY * (1f + yBias * 0.35f)

            if (progress < 0.5f) {
                // 前半程：current 左半页绕中缝收起
                val leftEdgeX = midX - midX * cosT
                drawHalfPagePerspective(
                    canvas = canvas,
                    bitmap = currentBitmap,
                    srcLeft = 0f,
                    srcRight = midX,
                    srcHeight = height,
                    dstLeftTopX = leftEdgeX,
                    dstLeftTopY = -topLift * 0.45f,
                    dstRightTopX = midX,
                    dstRightTopY = 0f,
                    dstRightBotX = midX,
                    dstRightBotY = height,
                    dstLeftBotX = leftEdgeX,
                    dstLeftBotY = height + botLift * 0.45f,
                    isShadowOnRight = false,
                    clipLeft = 0f,
                    clipRight = midX,
                    height = height,
                    sinT = sinT,
                    isDark = isDark,
                    density = density
                )
            } else {
                // 后半程：target 右半页从中缝展开铺平至右半屏
                val rightEdgeX = midX - midX * cosT // cosT 为负，范围 [midX -> width]
                drawHalfPagePerspective(
                    canvas = canvas,
                    bitmap = targetBitmap,
                    srcLeft = midX,
                    srcRight = width,
                    srcHeight = height,
                    dstLeftTopX = midX,
                    dstLeftTopY = 0f,
                    dstRightTopX = rightEdgeX,
                    dstRightTopY = -topLift * 0.45f,
                    dstRightBotX = rightEdgeX,
                    dstRightBotY = height + botLift * 0.45f,
                    dstLeftBotX = midX,
                    dstLeftBotY = height,
                    isShadowOnRight = true,
                    clipLeft = midX,
                    clipRight = width,
                    height = height,
                    sinT = sinT,
                    isDark = isDark,
                    density = density
                )
            }
        }
    }

    private fun drawHalfPagePerspective(
        canvas: Canvas,
        bitmap: Bitmap,
        srcLeft: Float,
        srcRight: Float,
        srcHeight: Float,
        dstLeftTopX: Float,
        dstLeftTopY: Float,
        dstRightTopX: Float,
        dstRightTopY: Float,
        dstRightBotX: Float,
        dstRightBotY: Float,
        dstLeftBotX: Float,
        dstLeftBotY: Float,
        isShadowOnRight: Boolean,
        clipLeft: Float,
        clipRight: Float,
        height: Float,
        sinT: Float,
        isDark: Boolean,
        density: Float
    ) {
        val dstSpan = abs(dstRightTopX - dstLeftTopX)
        if (dstSpan < 2f) return

        // 受影半屏局部窄带投射底层压影
        val castBand = min(clipRight - clipLeft, (54f * density) * (0.35f + 0.65f * sinT))
        val castAlpha = ((if (isDark) 130f else 82f) * sinT).toInt().coerceIn(0, 150)
        val edgeX = if (isShadowOnRight) dstRightTopX else dstLeftTopX
        val castStart = edgeX
        val castEnd = if (isShadowOnRight) (edgeX + castBand).coerceAtMost(clipRight) else (edgeX - castBand).coerceAtLeast(clipLeft)
        if (abs(castEnd - castStart) > 1f) {
            shadowPaint.shader = LinearGradient(
                castStart, 0f, castEnd, 0f,
                Color.argb(castAlpha, 0, 0, 0),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(min(castStart, castEnd), 0f, max(castStart, castEnd), height, shadowPaint)
            shadowPaint.shader = null
        }

        // 用预分配 poly 数组 + setPolyToPoly 绘制透视翻折半页
        srcPoly[0] = srcLeft; srcPoly[1] = 0f
        srcPoly[2] = srcRight; srcPoly[3] = 0f
        srcPoly[4] = srcRight; srcPoly[5] = srcHeight
        srcPoly[6] = srcLeft; srcPoly[7] = srcHeight

        dstPoly[0] = dstLeftTopX; dstPoly[1] = dstLeftTopY
        dstPoly[2] = dstRightTopX; dstPoly[3] = dstRightTopY
        dstPoly[4] = dstRightBotX; dstPoly[5] = dstRightBotY
        dstPoly[6] = dstLeftBotX; dstPoly[7] = dstLeftBotY

        flipMatrix.reset()
        flipMatrix.setPolyToPoly(srcPoly, 0, dstPoly, 0, 4)

        canvas.save()
        canvas.clipRect(clipLeft, 0f, clipRight, height)
        canvas.drawBitmap(bitmap, flipMatrix, bitmapPaint)

        // 局部纸面弯曲光照与微暗影
        val pageLeft = min(dstLeftTopX, dstRightTopX)
        val pageRight = max(dstLeftTopX, dstRightTopX)
        val lightAlpha = (36f * sinT).toInt().coerceIn(0, 48)
        val bendDark = ((if (isDark) 96f else 52f) * sinT).toInt().coerceIn(0, 110)
        creasePaint.style = Paint.Style.FILL
        creasePaint.shader = LinearGradient(
            if (isShadowOnRight) pageLeft else pageRight, 0f,
            if (isShadowOnRight) pageRight else pageLeft, 0f,
            if (isDark) {
                creaseColorsDark
            } else {
                curlShadowColors[0] = Color.argb(bendDark, 0, 0, 0)
                curlShadowColors[1] = Color.argb(lightAlpha, 255, 255, 255)
                curlShadowColors[2] = Color.argb((bendDark * 0.45f).toInt(), 0, 0, 0)
                curlShadowColors
            },
            if (isDark) creaseStops else curlShadowStops,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(pageLeft, 0f, pageRight, height, creasePaint)
        creasePaint.shader = null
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

    private fun drawFade(canvas: Canvas, curr: Bitmap, target: Bitmap, p: Float) {
        bitmapPaint.alpha = 255
        canvas.drawBitmap(curr, 0f, 0f, bitmapPaint)
        bitmapPaint.alpha = (p * 255f).roundToInt().coerceIn(0, 255)
        canvas.drawBitmap(target, 0f, 0f, bitmapPaint)
        bitmapPaint.alpha = 255
    }

    private fun drawSlide(canvas: Canvas, width: Float, curr: Bitmap, target: Bitmap, p: Float, isForward: Boolean) {
        bitmapPaint.alpha = 255
        val dir = if (isForward) -1f else 1f
        val offset = width * p * dir
        canvas.drawBitmap(curr, offset, 0f, bitmapPaint)
        canvas.drawBitmap(target, offset - width * dir, 0f, bitmapPaint)
    }

    private fun drawCover(
        canvas: Canvas,
        width: Float,
        height: Float,
        curr: Bitmap,
        target: Bitmap,
        p: Float,
        isForward: Boolean
    ) {
        bitmapPaint.alpha = 255
        if (isForward) {
            canvas.drawBitmap(target, 0f, 0f, bitmapPaint)
            val edgeX = width * (1f - p)
            canvas.save()
            canvas.translate(-width * p, 0f)
            canvas.drawBitmap(curr, 0f, 0f, bitmapPaint)
            canvas.restore()

            val shadowW = 36f
            shadowPaint.shader = LinearGradient(
                edgeX, 0f, edgeX + shadowW, 0f,
                Color.argb((110 * (1f - p * 0.4f)).toInt(), 0, 0, 0),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(edgeX, 0f, min(width, edgeX + shadowW), height, shadowPaint)
            shadowPaint.shader = null
        } else {
            canvas.drawBitmap(curr, 0f, 0f, bitmapPaint)
            val edgeX = width * p
            canvas.save()
            canvas.translate(-width * (1f - p), 0f)
            canvas.drawBitmap(target, 0f, 0f, bitmapPaint)
            canvas.restore()

            val shadowW = 36f
            shadowPaint.shader = LinearGradient(
                edgeX, 0f, edgeX + shadowW, 0f,
                Color.argb((110 * (1f - p * 0.4f)).toInt(), 0, 0, 0),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(edgeX, 0f, min(width, edgeX + shadowW), height, shadowPaint)
            shadowPaint.shader = null
        }
    }

    /**
     * 单栏/竖屏拟真贝塞尔 3D 卷页：
     * 阴影 drawRect 收缩至折痕附近实际受影矩形边界（避免全屏 fill），预分配渐变数组减少 GC。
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
        isDark: Boolean
    ) {
        val turningBmp = if (isForward) currentBitmap else targetBitmap
        val underBmp = if (isForward) targetBitmap else currentBitmap
        val t = (if (isForward) progress else (1f - progress)).coerceIn(0f, 1f)

        bitmapPaint.alpha = 255
        canvas.drawBitmap(underBmp, 0f, 0f, bitmapPaint)

        val safeY = if (rawTouchY > 0f) rawTouchY.coerceIn(height * 0.08f, height * 0.92f) else height * 0.72f
        val verticalBias = ((safeY / height) - 0.5f) * 2f
        val env = smoothStep(0f, 0.16f, t) * smoothStep(0f, 0.12f, 1f - t)
        val bell = sin(t * PI).toFloat()

        val baseFoldX = width * (1f - t * 1.12f)
        val maxTilt = width * 0.24f
        val tilt = maxTilt * verticalBias * bell * (0.35f + 0.65f * env)

        val topFoldX = (baseFoldX - tilt).coerceIn(-width * 0.25f, width + width * 0.04f)
        val botFoldX = (baseFoldX + tilt).coerceIn(-width * 0.25f, width + width * 0.04f)

        val bend = (20f + 38f * bell) * env
        val midFoldX = (topFoldX + botFoldX) * 0.5f

        foldPath.reset()
        foldPath.moveTo(0f, 0f)
        foldPath.lineTo(topFoldX, 0f)
        foldPath.quadTo(midFoldX + bend * 0.35f, height * 0.5f, botFoldX, height)
        foldPath.lineTo(0f, height)
        foldPath.close()

        // 第一层阴影：仅绘制折痕外侧实际受影矩形边界
        val shadowAlphaBase = (118f * (0.2f + 0.8f * bell)).toInt().coerceIn(0, 140)
        val shadowAngle = atan2(height, botFoldX - topFoldX)
        val nx = sin(shadowAngle)
        val ny = -cos(shadowAngle)
        val shadowWidth = 78f * (0.35f + 0.65f * env)
        val sMidY = height * 0.5f

        curlShadowColors[0] = Color.argb(shadowAlphaBase, 0, 0, 0)
        curlShadowColors[1] = Color.argb((shadowAlphaBase * 0.35f).toInt(), 0, 0, 0)
        curlShadowColors[2] = Color.TRANSPARENT

        val shadowMinX = (min(topFoldX, botFoldX) - 4f).coerceIn(0f, width)
        val shadowMaxX = (max(topFoldX, botFoldX) + bend * 0.4f + shadowWidth + 8f).coerceIn(0f, width)
        if (shadowMaxX > shadowMinX) {
            shadowPaint.shader = LinearGradient(
                midFoldX, sMidY,
                midFoldX + nx * shadowWidth, sMidY + ny * shadowWidth,
                curlShadowColors,
                curlShadowStops,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(shadowMinX, 0f, shadowMaxX, height, shadowPaint)
            shadowPaint.shader = null
        }

        // 未卷走的前页正面
        canvas.save()
        canvas.clipPath(foldPath)
        canvas.drawBitmap(turningBmp, 0f, 0f, bitmapPaint)
        canvas.restore()

        val rawAvailable = (width - min(topFoldX, botFoldX)).coerceAtLeast(0f)
        val flapWidth = min(width * 0.34f, rawAvailable * 0.92f) * (0.38f + 0.62f * bell)
        if (flapWidth < 2f) return

        val backTopX = (topFoldX - flapWidth * 0.90f).coerceAtLeast(-flapWidth)
        val backBotX = (botFoldX - flapWidth * 0.96f).coerceAtLeast(-flapWidth)
        val midBackX = (backTopX + backBotX) * 0.5f

        backPath.reset()
        backPath.moveTo(topFoldX, 0f)
        backPath.quadTo(midFoldX + bend * 0.35f, height * 0.5f, botFoldX, height)
        backPath.lineTo(backBotX, height)
        backPath.quadTo(midBackX + bend * 0.16f, height * 0.5f, backTopX, 0f)
        backPath.close()

        // 第二层阴影：收缩至纸背左缘实际受影窄带
        val backShadowW = 38f * env.coerceAtLeast(0.2f)
        val bsMinX = (min(backTopX, backBotX) - backShadowW - 8f).coerceIn(0f, width)
        val bsMaxX = (max(backTopX, backBotX) + bend * 0.2f + 4f).coerceIn(0f, width)
        if (bsMaxX > bsMinX) {
            shadowPaint.shader = LinearGradient(
                midBackX, sMidY,
                midBackX - nx * backShadowW, sMidY - ny * backShadowW,
                Color.argb((86f * bell).toInt(), 0, 0, 0),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
            canvas.save()
            canvas.clipPath(foldPath)
            canvas.drawRect(bsMinX, 0f, bsMaxX, height, shadowPaint)
            canvas.restore()
            shadowPaint.shader = null
        }

        // 第三层：纸背镜像低透明度透字 + 纸色蒙层 + 柱面高光
        canvas.save()
        canvas.clipPath(backPath)

        reflectMatrix.reset()
        reflectMatrix.setScale(-1f, 1f, midFoldX, sMidY)
        bitmapPaint.alpha = 50
        canvas.drawBitmap(turningBmp, reflectMatrix, bitmapPaint)
        bitmapPaint.alpha = 255

        backTintPaint.color = PageCanvasRenderer.withAlpha(paperColor, if (isDark) 212 else 224)
        canvas.drawPath(backPath, backTintPaint)

        creasePaint.style = Paint.Style.FILL
        creasePaint.shader = LinearGradient(
            midBackX, sMidY,
            midFoldX, sMidY,
            if (isDark) creaseColorsDark else creaseColorsLight,
            creaseStops,
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(backPath, creasePaint)
        creasePaint.shader = null
        canvas.restore()

        creasePaint.style = Paint.Style.STROKE
        creasePaint.strokeWidth = 1.4f
        creasePaint.color = Color.argb((if (isDark) 58 else 86).let { (it * (0.25f + 0.75f * env)).toInt() }, 255, 255, 255)
        canvas.drawLine(backTopX, 0f, backBotX, height, creasePaint)
        creasePaint.style = Paint.Style.FILL
    }

    private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
