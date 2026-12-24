package com.luminaread.app.core.reader

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.luminaread.app.core.model.BlockAlign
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
    EDITORIAL("极简出版", "大留白暖纸底 · 经典衬线书摘"),
    XUAN_PAPER("宣纸书韵", "古典纸纹内框 · 朱砂拾页小印"),
    MORANDI_ATMOSPHERE("莫兰迪氛围", "封面柔光渐层 · 居中磨砂白卡"),
    MIDNIGHT_GOLD("深邃夜读", "炭蓝夜幕底色 · 暖金细线落款")
}

data class QuotePosterInput(
    val quoteText: String,
    val bookTitle: String,
    val author: String = "",
    val chapterTitle: String = "",
    val noteText: String = "",
    val coverPathOrUrl: String? = null,
    val showDate: Boolean = true,
    val showNote: Boolean = true
)

/**
 * 100% 零 WebView 原生高清金句书摘海报渲染与导出引擎：
 * - 使用 [ChineseTypesetter] 出版级微排印绘制金句正文（含标点挤压、避头尾、盘古间距与真两端对齐）；
 * - 支持 4 套截然不同的出版/艺术模板，输出 1080px 宽自适应高度高清 PNG。
 */
object QuotePosterGenerator {
    private const val POSTER_WIDTH = 1080

    suspend fun renderPosterBitmap(
        input: QuotePosterInput,
        style: QuotePosterStyle,
        typeface: Typeface? = null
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
        val outerPad = if (isAtmosphere) 86f else 92f
        val innerPad = if (isAtmosphere) 72f else 0f
        val contentWidth = (POSTER_WIDTH - (outerPad + innerPad) * 2f).roundToInt()

        val baseTypeface = typeface ?: Typeface.SERIF
        val quoteTextSize = when {
            cleanQuote.length <= 45 -> 44f
            cleanQuote.length <= 120 -> 38f
            cleanQuote.length <= 240 -> 34f
            else -> 31f
        }

        val (bgColor, cardColor, textColor, secondaryColor, accentColor) = resolveStylePalette(style, mood)

        val quotePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.typeface = baseTypeface
            textSize = quoteTextSize
            color = textColor
        }
        val quoteLayout = ChineseTypesetter.layoutWithPaint(
            text = cleanQuote,
            paint = quotePaint,
            widthPx = contentWidth,
            lineSpacingMult = 1.68f,
            align = BlockAlign.JUSTIFY,
            indentPx = 0f,
            justify = cleanQuote.length > 24
        )

        val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.typeface = Typeface.SANS_SERIF
            textSize = 27f
            color = secondaryColor
        }
        val noteLayout = if (cleanNote.isNotEmpty()) {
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

        val topSectionH = if (isAtmosphere) 160f else 190f
        val noteSectionH = if (noteLayout != null) noteLayout.heightPx + 82f else 0f
        val footerSectionH = 220f
        val bottomPad = if (isAtmosphere) 110f else 96f
        val totalHeight = (outerPad + topSectionH + quoteLayout.heightPx + noteSectionH + footerSectionH + bottomPad)
            .roundToInt()
            .coerceIn(1080, 2600)

        val bmp = Bitmap.createBitmap(POSTER_WIDTH, totalHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        drawBackground(canvas, POSTER_WIDTH.toFloat(), totalHeight.toFloat(), style, bgColor, cardColor, accentColor, mood)

        val contentLeft = outerPad + innerPad
        var cursorY = outerPad + (if (isAtmosphere) 74f else 68f)

        // 顶部大型艺术引号或眉标
        val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = Typeface.SERIF
            textSize = 112f
            color = withAlpha(accentColor, if (style == QuotePosterStyle.MIDNIGHT_GOLD) 140 else 86)
        }
        canvas.drawText("“", contentLeft - 14f, cursorY + 62f, markPaint)

        if (style == QuotePosterStyle.XUAN_PAPER) {
            // 右上角朱砂小印章「拾页」
            drawVermilionSeal(canvas, POSTER_WIDTH - outerPad - 64f, outerPad + 40f, 56f)
        }

        cursorY += if (isAtmosphere) 86f else 112f

        // 出版级微排印金句正文
        canvas.save()
        canvas.translate(contentLeft, cursorY)
        ChineseTypesetter.drawLayout(
            canvas = canvas,
            layout = quoteLayout,
            basePaint = quotePaint,
            spans = emptyList(),
            accentColor = accentColor
        )
        canvas.restore()
        cursorY += quoteLayout.heightPx + 46f

        // 可选个人批注卡
        if (noteLayout != null) {
            val noteBoxTop = cursorY
            val noteBoxH = noteLayout.heightPx + 42f
            val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = withAlpha(accentColor, if (style == QuotePosterStyle.MIDNIGHT_GOLD) 26 else 18)
            }
            canvas.drawRoundRect(
                RectF(contentLeft, noteBoxTop, contentLeft + contentWidth, noteBoxTop + noteBoxH),
                18f,
                18f,
                boxPaint
            )
            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = withAlpha(accentColor, 170)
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
                accentColor = accentColor
            )
            canvas.restore()
            cursorY += noteBoxH + 40f
        }

        // 底部分隔细线 + 书籍落款 + 缩略书封（氛围模板）
        val footerY = max(cursorY + 20f, totalHeight - bottomPad - 170f)
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = withAlpha(secondaryColor, 64)
            strokeWidth = 1.6f
        }
        canvas.drawLine(contentLeft, footerY, contentLeft + contentWidth, footerY, dividerPaint)

        val metaTop = footerY + 42f
        val thumbBmp = loadLocalThumb(input.coverPathOrUrl)
        var metaLeft = contentLeft
        if (thumbBmp != null) {
            val tw = 74f
            val th = 102f
            val dst = RectF(contentLeft, metaTop - 6f, contentLeft + tw, metaTop - 6f + th)
            val clipPath = android.graphics.Path().apply { addRoundRect(dst, 10f, 10f, android.graphics.Path.Direction.CW) }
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
            color = textColor
        }
        val bookLabel = "《${input.bookTitle.ifBlank { "未命名书籍" }.take(22)}》"
        canvas.drawText(bookLabel, metaLeft, metaTop + 26f, titlePaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.typeface = Typeface.SANS_SERIF
            textSize = 23f
            color = secondaryColor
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
            color = withAlpha(secondaryColor, 175)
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
        bgColor: Int,
        cardColor: Int,
        accentColor: Int,
        mood: MorandiCoverMood
    ) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        when (style) {
            QuotePosterStyle.EDITORIAL -> {
                bgPaint.color = bgColor
                canvas.drawRect(0f, 0f, w, h, bgPaint)
            }
            QuotePosterStyle.XUAN_PAPER -> {
                bgPaint.shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(0xFFF6F0E3.toInt(), 0xFFEDE4D1.toInt()),
                    null,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                // 极轻古典双线内框
                val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    color = 0x337A6548
                    strokeWidth = 2f
                }
                canvas.drawRect(44f, 44f, w - 44f, h - 44f, framePaint)
                framePaint.strokeWidth = 1f
                framePaint.color = 0x227A6548
                canvas.drawRect(54f, 54f, w - 54f, h - 54f, framePaint)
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

                // 居中磨砂白卡 + 轻柔扩散阴影
                val cardRect = RectF(76f, 86f, w - 76f, h - 86f)
                val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = cardColor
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
                        withAlpha(accentColor, 42),
                        0x00000000,
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(0f, 0f, w, h, goldGlow)
                val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    color = withAlpha(accentColor, 68)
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

    private fun loadLocalThumb(coverPathOrUrl: String?): Bitmap? {
        if (coverPathOrUrl.isNullOrBlank() || coverPathOrUrl.startsWith("http", true)) return null
        val f = File(coverPathOrUrl.removePrefix("file://"))
        if (!f.isFile) return null
        return runCatching {
            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
            BitmapFactory.decodeFile(f.absolutePath, opts)
        }.getOrNull()
    }

    private data class PosterPalette(
        val bg: Int,
        val card: Int,
        val text: Int,
        val secondary: Int,
        val accent: Int
    )

    private fun resolveStylePalette(style: QuotePosterStyle, mood: MorandiCoverMood): PosterPalette = when (style) {
        QuotePosterStyle.EDITORIAL -> PosterPalette(
            bg = 0xFFFAF8F4.toInt(),
            card = 0xFFFAF8F4.toInt(),
            text = 0xFF1F2329.toInt(),
            secondary = 0xFF6B7280.toInt(),
            accent = 0xFF3A6EA5.toInt()
        )
        QuotePosterStyle.XUAN_PAPER -> PosterPalette(
            bg = 0xFFF4ECDC.toInt(),
            card = 0xFFF4ECDC.toInt(),
            text = 0xFF2C2318.toInt(),
            secondary = 0xFF7B6953.toInt(),
            accent = 0xFFA84237.toInt()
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
            // 清理超过 8 张旧临时海报，防止缓存堆积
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
