package com.luminaread.app.core.reader

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.TextPaint
import androidx.core.content.FileProvider
import coil3.SingletonImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.luminaread.app.core.model.BlockAlign
import com.luminaread.app.data.prefs.PaperTextureType
import com.luminaread.app.ui.theme.CoverPaletteExtractor
import com.luminaread.app.ui.theme.MorandiCoverMood
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

enum class QuotePosterStyle(val label: String, val desc: String) {
    EDITORIAL("极简出版", "棉纸留白底 · 经典衬线书摘"),
    XUAN_PAPER("宣纸书韵", "实体宣纸纹 · 朱砂拾页小印"),
    MAGAZINE_FOLD("杂志折页", "精装画报折痕 · 左侧编目色栏"),
    POLAROID_CARD("拍立得留白", "暖调相纸画框 · 经典宽底落款"),
    MORANDI_ATMOSPHERE("莫兰迪氛围", "封面柔光渐层 · 居中磨砂白卡"),
    MIDNIGHT_GOLD("深邃夜读", "炭蓝夜幕底色 · 暖金细线落款")
}

enum class QuotePosterFontScale(val label: String, val multiplier: Float) {
    SMALL("小", 0.88f),
    MEDIUM("中", 1.0f),
    LARGE("大", 1.16f)
}

enum class QuotePosterAspectRatio(val label: String, val widthToHeight: Float?) {
    CARD_3_4("3:4 卡片", 3f / 4f),
    STORY_9_16("9:16 长图", 9f / 16f),
    AUTO("自适应", null)
}

data class QuotePosterInput(
    val quoteText: String,
    val bookTitle: String,
    val author: String = "",
    val chapterTitle: String = "",
    val noteText: String = "",
    val coverPathOrUrl: String? = null,
    val showDate: Boolean = true,
    val showNote: Boolean = true,
    val showCover: Boolean = true,
    val fontScale: QuotePosterFontScale = QuotePosterFontScale.MEDIUM,
    val aspectRatio: QuotePosterAspectRatio = QuotePosterAspectRatio.CARD_3_4
)

/**
 * 100% 零 WebView 原生高清金句书摘海报工坊 2.0：
 * - 使用 [ChineseTypesetter] 出版级微排印绘制金句正文（含标点挤压、避头尾、盘古间距与真两端对齐）；
 * - `XUAN_PAPER` / `EDITORIAL` / `MAGAZINE_FOLD` 叠入实体宣纸与棉纸 [PaperTextureHelper] 肌理；
 * - 接入 Coil 3 DiskCache，支持本地书封与网文远程书封高清绘制；
 * - 支持 6 套出版/杂志/拍立得模板、3 档字号与 3:4 / 9:16 / 自适应画幅比例。
 */
object QuotePosterGenerator {
    const val POSTER_WIDTH = 1080
    const val DEFAULT_EDITORIAL_ACCENT = 0xFF3A6EA5.toInt()

    /**
     * 计算最终海报画布尺寸（纯函数契约，便于单测校验 3:4 / 9:16 / 自适应与长文防截断）。
     */
    internal fun resolvePosterDimensions(
        widthPx: Int = POSTER_WIDTH,
        contentHeightPx: Int,
        aspectRatio: QuotePosterAspectRatio
    ): Pair<Int, Int> {
        val safeW = widthPx.coerceAtLeast(360)
        val safeContentH = contentHeightPx.coerceAtLeast(safeW)
        val targetH = when (aspectRatio) {
            QuotePosterAspectRatio.AUTO -> safeContentH.coerceIn(safeW, 2600)
            QuotePosterAspectRatio.CARD_3_4 -> {
                val minRatioH = (safeW / (3f / 4f)).roundToInt() // 1080 -> 1440
                max(minRatioH, safeContentH).coerceAtMost(2600)
            }
            QuotePosterAspectRatio.STORY_9_16 -> {
                val minRatioH = (safeW / (9f / 16f)).roundToInt() // 1080 -> 1920
                max(minRatioH, safeContentH).coerceAtMost(2800)
            }
        }
        return safeW to targetH
    }

    suspend fun renderPosterBitmap(
        input: QuotePosterInput,
        style: QuotePosterStyle,
        typeface: Typeface? = null,
        context: Context? = null,
        accentColor: Int? = null
    ): Bitmap = withContext(Dispatchers.Default) {
        val cleanQuote = input.quoteText.trim().take(480).ifEmpty { "阅读是一座随身携带的避难所。" }
        val cleanNote = if (input.showNote) input.noteText.trim().take(180) else ""
        val mood = CoverPaletteExtractor.extractMood(
            bookId = input.bookTitle,
            title = input.bookTitle,
            coverPathOrUrl = input.coverPathOrUrl,
            isDark = style == QuotePosterStyle.MIDNIGHT_GOLD
        )

        val isAtmosphere = style == QuotePosterStyle.MORANDI_ATMOSPHERE
        val isPolaroid = style == QuotePosterStyle.POLAROID_CARD
        val isMagazine = style == QuotePosterStyle.MAGAZINE_FOLD

        val outerPad = when {
            isPolaroid -> 84f
            isAtmosphere -> 86f
            else -> 92f
        }
        val innerPad = when {
            isPolaroid -> 68f
            isAtmosphere -> 72f
            else -> 0f
        }
        val leftExtra = if (isMagazine) 34f else 0f
        val contentLeft = outerPad + innerPad + leftExtra
        val contentWidth = (POSTER_WIDTH - contentLeft - (outerPad + innerPad)).roundToInt().coerceAtLeast(320)

        val baseTypeface = typeface ?: Typeface.SERIF
        val baseSize = when {
            cleanQuote.length <= 45 -> 44f
            cleanQuote.length <= 120 -> 38f
            cleanQuote.length <= 240 -> 34f
            else -> 31f
        }
        val quoteTextSize = (baseSize * input.fontScale.multiplier).coerceIn(25f, 56f)

        val palette = resolveStylePalette(style, mood, accentColor)

        val maxAllowedH = if (input.aspectRatio == QuotePosterAspectRatio.STORY_9_16) 2800 else 2600
        val topSectionH = when {
            isPolaroid -> 165f
            isMagazine -> 205f
            isAtmosphere -> 160f
            else -> 190f
        }
        val footerSectionH = if (isPolaroid) 256f else 220f
        val bottomPad = when {
            isPolaroid -> 108f
            isAtmosphere -> 110f
            else -> 96f
        }

        // 若长金句 + 批注在大字号下超过画布上限，自动平滑降档字号重排，保证底部书封与落款 100% 完整不裁切
        var curQuoteSize = quoteTextSize
        var curNoteSize = (26f * input.fontScale.multiplier).coerceIn(22f, 32f)
        val quotePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.typeface = baseTypeface
            textSize = curQuoteSize
            color = palette.text
        }
        val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.typeface = Typeface.SANS_SERIF
            textSize = curNoteSize
            color = palette.secondary
        }
        lateinit var quoteLayout: ChineseTypesetter.MicroTypesetLayout
        var noteLayout: ChineseTypesetter.MicroTypesetLayout? = null
        var estimatedContentH = 0
        for (attempt in 0 until 6) {
            quotePaint.textSize = curQuoteSize
            notePaint.textSize = curNoteSize
            quoteLayout = ChineseTypesetter.layoutWithPaint(
                text = cleanQuote,
                paint = quotePaint,
                widthPx = contentWidth,
                lineSpacingMult = 1.68f,
                align = BlockAlign.JUSTIFY,
                indentPx = 0f,
                justify = cleanQuote.length > 24
            )
            noteLayout = if (cleanNote.isNotEmpty()) {
                ChineseTypesetter.layoutWithPaint(
                    text = cleanNote,
                    paint = notePaint,
                    widthPx = (contentWidth - 52).coerceAtLeast(200),
                    lineSpacingMult = 1.52f,
                    align = BlockAlign.START,
                    indentPx = 0f,
                    justify = false
                )
            } else null
            val noteSectionH = if (noteLayout != null) noteLayout.heightPx + 82f else 0f
            estimatedContentH = (outerPad + topSectionH + quoteLayout.heightPx + noteSectionH + footerSectionH + bottomPad)
                .roundToInt()
            if (estimatedContentH <= maxAllowedH || curQuoteSize <= 21f) break
            curQuoteSize = (curQuoteSize * 0.88f).coerceAtLeast(21f)
            curNoteSize = (curNoteSize * 0.90f).coerceAtLeast(18f)
        }

        val (finalW, totalHeight) = resolvePosterDimensions(
            widthPx = POSTER_WIDTH,
            contentHeightPx = estimatedContentH,
            aspectRatio = input.aspectRatio
        )

        // 当选定 3:4 或 9:16 且正文较短时，将富余高度按黄金比例分配至上方呼吸留白
        val extraVerticalSpace = (totalHeight - estimatedContentH).coerceAtLeast(0).toFloat()
        val topBreathShift = extraVerticalSpace * if (isPolaroid) 0.34f else 0.40f

        val bmp = Bitmap.createBitmap(finalW, totalHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val polaroidFooterTop = if (isPolaroid) totalHeight - bottomPad - 216f else 0f
        drawBackground(
            canvas = canvas,
            w = finalW.toFloat(),
            h = totalHeight.toFloat(),
            style = style,
            palette = palette,
            mood = mood,
            polaroidPhotoBottom = polaroidFooterTop - 22f
        )

        var cursorY = outerPad + (if (isAtmosphere || isPolaroid) 72f else 68f) + topBreathShift

        if (isMagazine) {
            // 杂志折页顶部期号眉标与细装饰线
            val issuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.typeface = Typeface.SANS_SERIF
                textSize = 21f
                letterSpacing = 0.24f
                color = withAlpha(palette.accent, 210)
            }
            canvas.drawText("LUMINA · READING ISSUE", contentLeft, outerPad + 30f, issuePaint)
            val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(palette.accent, 115)
                strokeWidth = 2f
            }
            canvas.drawLine(contentLeft, outerPad + 48f, contentLeft + 92f, outerPad + 48f, rulePaint)
            cursorY = max(cursorY, outerPad + 100f + topBreathShift * 0.7f)
        }

        // 顶部艺术引号
        val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = Typeface.SERIF
            textSize = if (isPolaroid) 98f else 112f
            color = withAlpha(palette.accent, if (style == QuotePosterStyle.MIDNIGHT_GOLD) 142 else 92)
        }
        canvas.drawText("“", contentLeft - 12f, cursorY + 58f, markPaint)

        if (style == QuotePosterStyle.XUAN_PAPER) {
            drawVermilionSeal(canvas, finalW - outerPad - 64f, outerPad + 40f, 56f)
        }

        cursorY += if (isAtmosphere || isPolaroid) 84f else 108f

        // 出版级微排印金句正文
        canvas.save()
        canvas.translate(contentLeft, cursorY)
        ChineseTypesetter.drawLayout(
            canvas = canvas,
            layout = quoteLayout,
            basePaint = quotePaint,
            spans = emptyList(),
            accentColor = palette.accent
        )
        canvas.restore()
        cursorY += quoteLayout.heightPx + 44f

        // 可选个人批注卡
        if (noteLayout != null) {
            val noteBoxTop = cursorY
            val noteBoxH = noteLayout.heightPx + 42f
            val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(palette.accent, if (style == QuotePosterStyle.MIDNIGHT_GOLD) 28 else 18)
            }
            canvas.drawRoundRect(
                RectF(contentLeft, noteBoxTop, contentLeft + contentWidth, noteBoxTop + noteBoxH),
                18f,
                18f,
                boxPaint
            )
            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(palette.accent, 175)
            }
            canvas.drawRoundRect(
                RectF(contentLeft + 16f, noteBoxTop + 18f, contentLeft + 22f, noteBoxTop + noteBoxH - 18f),
                3f,
                3f,
                barPaint
            )
            canvas.save()
            canvas.translate(contentLeft + 38f, noteBoxTop + 21f)
            ChineseTypesetter.drawLayout(
                canvas = canvas,
                layout = noteLayout,
                basePaint = notePaint,
                spans = emptyList(),
                accentColor = palette.accent
            )
            canvas.restore()
            cursorY += noteBoxH + 38f
        }

        // 底部分隔细线 + 书籍落款 + 缩略书封（同时支持本地和 Coil 3 网文缓存封面）
        val footerY = if (isPolaroid) {
            max(cursorY + 24f, polaroidFooterTop)
        } else {
            max(cursorY + 20f, totalHeight - bottomPad - 170f)
        }

        if (!isPolaroid) {
            val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(palette.secondary, 64)
                strokeWidth = 1.6f
            }
            canvas.drawLine(contentLeft, footerY, contentLeft + contentWidth, footerY, dividerPaint)
        }

        val metaTop = footerY + (if (isPolaroid) 28f else 42f)
        val thumbBmp = if (input.showCover) loadCoverThumb(context, input.coverPathOrUrl) else null
        var metaLeft = contentLeft
        if (thumbBmp != null) {
            val tw = 76f
            val th = 104f
            val dst = RectF(contentLeft, metaTop - 6f, contentLeft + tw, metaTop - 6f + th)
            // 书封柔影衬底
            val coverShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(palette.card, 255)
                setShadowLayer(16f, 0f, 6f, 0x33000000)
            }
            canvas.drawRoundRect(dst, 10f, 10f, coverShadow)

            val clipPath = Path().apply { addRoundRect(dst, 10f, 10f, Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawBitmap(thumbBmp, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
            canvas.restore()
            thumbBmp.recycle()
            metaLeft += tw + 26f
        }

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.typeface = Typeface.create(baseTypeface, Typeface.BOLD)
            textSize = 31f
            color = if (isPolaroid) 0xFF23262D.toInt() else palette.text
        }
        val bookLabel = "《${input.bookTitle.ifBlank { "未命名书籍" }.take(22)}》"
        canvas.drawText(bookLabel, metaLeft, metaTop + 26f, titlePaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.typeface = Typeface.SANS_SERIF
            textSize = 23f
            color = if (isPolaroid) 0xFF6B7280.toInt() else palette.secondary
        }
        val subLine = buildString {
            if (input.author.isNotBlank()) append(input.author.take(18))
            if (input.chapterTitle.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(input.chapterTitle.take(20))
            }
        }.ifBlank { "摘自 LuminaRead" }
        canvas.drawText(subLine, metaLeft, metaTop + 64f, subPaint)

        val brandRight = contentLeft + contentWidth
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = Typeface.SERIF
            textSize = 21f
            color = withAlpha(if (isPolaroid) 0xFF6B7280.toInt() else palette.secondary, 178)
            textAlign = Paint.Align.RIGHT
        }
        val dateStr = if (input.showDate) {
            SimpleDateFormat("yyyy.MM.dd", Locale.US).format(Date())
        } else {
            ""
        }
        val footTag = if (dateStr.isNotEmpty()) "LuminaRead · $dateStr" else "LuminaRead"
        canvas.drawText(footTag, brandRight, metaTop + 98f, brandPaint)

        bmp
    }

    private fun drawBackground(
        canvas: Canvas,
        w: Float,
        h: Float,
        style: QuotePosterStyle,
        palette: PosterPalette,
        mood: MorandiCoverMood,
        polaroidPhotoBottom: Float
    ) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        when (style) {
            QuotePosterStyle.EDITORIAL -> {
                bgPaint.color = palette.bg
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                // 叠入实体棉纸细微肌理，告别塑料纯平底色
                PaperTextureHelper.drawPaperTexture(
                    canvas = canvas,
                    width = w.roundToInt(),
                    height = h.roundToInt(),
                    textureType = PaperTextureType.COTTON,
                    strength = 0.30f,
                    isDark = false
                )
                // 顶部极细出版级强调色饰条
                val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = withAlpha(palette.accent, 195)
                }
                canvas.drawRect(92f, 52f, 168f, 58f, bar)
            }

            QuotePosterStyle.XUAN_PAPER -> {
                bgPaint.shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(0xFFF6F0E3.toInt(), 0xFFEDE4D1.toInt()),
                    null,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                // 复用已有 PaperTextureHelper 叠入实体手工宣纸竹帘纤维纸纹
                PaperTextureHelper.drawPaperTexture(
                    canvas = canvas,
                    width = w.roundToInt(),
                    height = h.roundToInt(),
                    textureType = PaperTextureType.RICE_PAPER,
                    strength = 0.44f,
                    isDark = false
                )
                // 古典双线内框
                val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    color = 0x387A6548
                    strokeWidth = 2f
                }
                canvas.drawRect(44f, 44f, w - 44f, h - 44f, framePaint)
                framePaint.strokeWidth = 1f
                framePaint.color = 0x247A6548
                canvas.drawRect(54f, 54f, w - 54f, h - 54f, framePaint)
            }

            QuotePosterStyle.MAGAZINE_FOLD -> {
                bgPaint.shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(0xFFF9F6F0.toInt(), 0xFFF2EDE3.toInt()),
                    null,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                PaperTextureHelper.drawPaperTexture(
                    canvas = canvas,
                    width = w.roundToInt(),
                    height = h.roundToInt(),
                    textureType = PaperTextureType.COTTON,
                    strength = 0.34f,
                    isDark = false
                )
                // 左侧编目色栏
                val stripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, 0f, 0f, h,
                        intArrayOf(palette.accent, withAlpha(palette.accent, 210)),
                        null,
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(0f, 0f, 26f, h, stripPaint)

                // 精装杂志中央纸页微折痕光影（极轻克制）
                val foldX = w * 0.50f
                val foldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        foldX - 38f, 0f, foldX + 38f, 0f,
                        intArrayOf(
                            Color.TRANSPARENT,
                            0x14000000,
                            0x1EFFFFFF,
                            Color.TRANSPARENT
                        ),
                        floatArrayOf(0f, 0.48f, 0.54f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(foldX - 38f, 0f, foldX + 38f, h, foldPaint)

                // 外圈细线装帧边框
                val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    color = withAlpha(palette.secondary, 48)
                    strokeWidth = 1.5f
                }
                canvas.drawRect(56f, 44f, w - 44f, h - 44f, rim)
            }

            QuotePosterStyle.POLAROID_CARD -> {
                // 暖灰氛围外底
                bgPaint.shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(0xFFE7E2D9.toInt(), 0xFFD9D2C7.toInt()),
                    null,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                val ambientGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        w * 0.25f, h * 0.18f, w * 0.8f,
                        withAlpha(mood.accentArgb, 52),
                        0x00000000,
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(0f, 0f, w, h, ambientGlow)

                // 经典实体拍立得白卡主体 + 柔和悬浮投影
                val frameRect = RectF(66f, 72f, w - 66f, h - 72f)
                val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFFCFBF8.toInt()
                    setShadowLayer(44f, 0f, 18f, 0x301B1E26)
                }
                canvas.drawRoundRect(frameRect, 20f, 20f, cardPaint)

                // 上部相纸内容窗（低饱和暖调纸底 + 细腻棉纸纹，底部留出宽阔白色落款区）
                val windowBottom = polaroidPhotoBottom.coerceIn(frameRect.top + 380f, frameRect.bottom - 180f)
                val photoRect = RectF(frameRect.left + 44f, frameRect.top + 48f, frameRect.right - 44f, windowBottom)
                val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        photoRect.left, photoRect.top, photoRect.right, photoRect.bottom,
                        intArrayOf(0xFFF6F2EA.toInt(), 0xFFEEE8DC.toInt()),
                        null,
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRoundRect(photoRect, 12f, 12f, photoPaint)

                canvas.save()
                val photoClip = Path().apply { addRoundRect(photoRect, 12f, 12f, Path.Direction.CW) }
                canvas.clipPath(photoClip)
                PaperTextureHelper.drawPaperTexture(
                    canvas = canvas,
                    width = w.roundToInt(),
                    height = h.roundToInt(),
                    textureType = PaperTextureType.COTTON,
                    strength = 0.28f,
                    isDark = false
                )
                canvas.restore()

                val photoBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    color = 0x1A3B352D
                    strokeWidth = 1.4f
                }
                canvas.drawRoundRect(photoRect, 12f, 12f, photoBorder)
            }

            QuotePosterStyle.MORANDI_ATMOSPHERE -> {
                bgPaint.shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(mood.primaryGlowArgb, mood.secondaryGlowArgb),
                    null,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        w * 0.22f, h * 0.16f, w * 0.72f,
                        withAlpha(mood.accentArgb, 70),
                        0x00000000,
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(0f, 0f, w, h, glow)

                val cardRect = RectF(76f, 86f, w - 76f, h - 86f)
                val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = palette.card
                    setShadowLayer(42f, 0f, 18f, 0x241B2230)
                }
                canvas.drawRoundRect(cardRect, 40f, 40f, shadowPaint)
                val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    color = 0x99FFFFFF.toInt()
                    strokeWidth = 2f
                }
                canvas.drawRoundRect(cardRect, 40f, 40f, rim)
            }

            QuotePosterStyle.MIDNIGHT_GOLD -> {
                bgPaint.shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(0xFF141923.toInt(), 0xFF0E121A.toInt()),
                    null,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                val goldGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        w * 0.85f, h * 0.14f, w * 0.65f,
                        withAlpha(palette.accent, 42),
                        0x00000000,
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(0f, 0f, w, h, goldGlow)
                val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    color = withAlpha(palette.accent, 68)
                    strokeWidth = 1.6f
                }
                canvas.drawRoundRect(RectF(48f, 48f, w - 48f, h - 48f), 26f, 26f, frame)
            }
        }
    }

    private fun drawVermilionSeal(canvas: Canvas, left: Float, top: Float, size: Float) {
        val sealPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFB83B33.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(RectF(left, top, left + size, top + size), 8f, 8f, sealPaint)
        val txtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF7EFE1.toInt()
            typeface = Typeface.SERIF
            textSize = size * 0.38f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("拾", left + size * 0.5f, top + size * 0.44f, txtPaint)
        canvas.drawText("页", left + size * 0.5f, top + size * 0.84f, txtPaint)
    }

    /**
     * 加载书封缩略图：
     * 1. 本地文件 / `file://` 直接按需采样解码；
     * 2. `content://` 走 ContentResolver 安全解码；
     * 3. `http://` / `https://` 优先命中 Coil 3 DiskCache（零网络延时），未命中时回退轻量 Coil 3 缩略图请求。
     */
    @OptIn(ExperimentalCoilApi::class)
    private suspend fun loadCoverThumb(context: Context?, coverPathOrUrl: String?): Bitmap? {
        if (coverPathOrUrl.isNullOrBlank()) return null

        // 1. 网络封面：接入 Coil 3 DiskCache（优先磁盘缓存，零多余流量）
        if (coverPathOrUrl.startsWith("http://", ignoreCase = true) ||
            coverPathOrUrl.startsWith("https://", ignoreCase = true)
        ) {
            val appCtx = context?.applicationContext ?: return null
            val imageLoader = runCatching { SingletonImageLoader.get(appCtx) }.getOrNull() ?: return null
            val fromDisk = withContext(Dispatchers.IO) {
                runCatching {
                    val snapshot = imageLoader.diskCache?.openSnapshot(coverPathOrUrl)
                    snapshot?.use { snap -> decodeSampledFile(snap.data.toFile(), maxDim = 320) }
                }.getOrNull()
            }
            if (fromDisk != null) return fromDisk

            return withContext(Dispatchers.IO) {
                runCatching {
                    val req = ImageRequest.Builder(appCtx)
                        .data(coverPathOrUrl)
                        .size(240, 320)
                        .allowHardware(false)
                        .build()
                    val result = imageLoader.execute(req)
                    if (result is SuccessResult) {
                        result.image.toBitmap(width = 240, height = 320)
                            .copy(Bitmap.Config.ARGB_8888, false)
                    } else {
                        null
                    }
                }.getOrNull()
            }
        }

        // 2. Content URI
        if (coverPathOrUrl.startsWith("content://", ignoreCase = true)) {
            val appCtx = context?.applicationContext ?: return null
            return withContext(Dispatchers.IO) {
                runCatching {
                    val uri = Uri.parse(coverPathOrUrl)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    appCtx.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, bounds)
                    }
                    var sample = 1
                    while (bounds.outWidth / sample > 320 || bounds.outHeight / sample > 320) {
                        sample *= 2
                    }
                    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                    appCtx.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, opts)
                    }
                }.getOrNull()
            }
        }

        // 3. 本地文件
        val f = File(coverPathOrUrl.removePrefix("file://"))
        if (!f.isFile) return null
        return withContext(Dispatchers.IO) { decodeSampledFile(f, maxDim = 320) }
    }

    private fun decodeSampledFile(file: File, maxDim: Int): Bitmap? {
        if (!file.isFile) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sample = 1
            while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }.getOrNull()
    }

    private data class PosterPalette(
        val bg: Int,
        val card: Int,
        val text: Int,
        val secondary: Int,
        val accent: Int
    )

    /**
     * 浅纸模板强调色护航：避免用户全局选纯白/极浅强调色时在暖纸海报上隐身。
     */
    private fun sanitizeLightPaperAccent(accentColor: Int?, fallback: Int): Int {
        val candidate = accentColor ?: return fallback
        val lum = (0.299 * Color.red(candidate) + 0.587 * Color.green(candidate) + 0.114 * Color.blue(candidate)) / 255.0
        return if (lum > 0.72) fallback else (candidate or 0xFF000000.toInt())
    }

    private fun resolveStylePalette(
        style: QuotePosterStyle,
        mood: MorandiCoverMood,
        accentColor: Int?
    ): PosterPalette {
        val safeEditorialAccent = sanitizeLightPaperAccent(accentColor, DEFAULT_EDITORIAL_ACCENT)
        return when (style) {
            QuotePosterStyle.EDITORIAL -> PosterPalette(
                bg = 0xFFFAF8F4.toInt(),
                card = 0xFFFAF8F4.toInt(),
                text = 0xFF1F2329.toInt(),
                secondary = 0xFF6B7280.toInt(),
                accent = safeEditorialAccent
            )
            QuotePosterStyle.XUAN_PAPER -> PosterPalette(
                bg = 0xFFF4ECDC.toInt(),
                card = 0xFFF4ECDC.toInt(),
                text = 0xFF2C2318.toInt(),
                secondary = 0xFF7B6953.toInt(),
                accent = 0xFFA84237.toInt()
            )
            QuotePosterStyle.MAGAZINE_FOLD -> PosterPalette(
                bg = 0xFFF6F2EA.toInt(),
                card = 0xFFF6F2EA.toInt(),
                text = 0xFF1E2229.toInt(),
                secondary = 0xFF666C76.toInt(),
                accent = safeEditorialAccent
            )
            QuotePosterStyle.POLAROID_CARD -> PosterPalette(
                bg = 0xFFE3DDD3.toInt(),
                card = 0xFFFCFBF8.toInt(),
                text = 0xFF23262D.toInt(),
                secondary = 0xFF6C727F.toInt(),
                accent = sanitizeLightPaperAccent(accentColor ?: mood.accentArgb, 0xFF7A634A.toInt())
            )
            QuotePosterStyle.MORANDI_ATMOSPHERE -> PosterPalette(
                bg = mood.primaryGlowArgb,
                card = 0xF5FFFFFF.toInt(),
                text = 0xFF1D222B.toInt(),
                secondary = 0xFF667085.toInt(),
                accent = mood.accentArgb
            )
            QuotePosterStyle.MIDNIGHT_GOLD -> PosterPalette(
                bg = 0xFF121721.toInt(),
                card = 0xFF121721.toInt(),
                text = 0xFFEBE4D6.toInt(),
                secondary = 0xFF9AA3B2.toInt(),
                accent = 0xFFD4A863.toInt()
            )
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    suspend fun savePosterToGallery(
        context: Context,
        bitmap: Bitmap,
        bookTitle: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = bookTitle.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").take(20).ifBlank { "book" }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "LuminaRead_${safeName}_$stamp.png"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/LuminaRead")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("无法创建相册图片条目")
                resolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                } ?: error("无法写入相册输出流")
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "Pictures/LuminaRead/$fileName"
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "LuminaRead"
                )
                if (!dir.exists()) dir.mkdirs()
                val outFile = File(dir, fileName)
                FileOutputStream(outFile).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                outFile.absolutePath
            }
        }
    }

    suspend fun sharePoster(
        context: Context,
        bitmap: Bitmap,
        bookTitle: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "quote_posters")
            if (!dir.exists()) dir.mkdirs()
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(8)?.forEach { it.delete() }
            val file = File(dir, "poster_${System.currentTimeMillis()}.png")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, "摘自《$bookTitle》")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "分享书摘海报").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            withContext(Dispatchers.Main) {
                context.startActivity(chooser)
            }
        }
    }
}
