package com.luminaread.app.core.reader

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.luminaread.app.data.prefs.PaperTextureType
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 纯原生高清金句书摘卡生成器（1080px 宽，自适应高度，无 WebView 依赖）。
 */
object QuoteCardGenerator {

    fun renderQuoteCard(
        quote: String,
        bookTitle: String,
        author: String,
        bgColor: Int,
        surfaceColor: Int,
        textColor: Int,
        secondaryColor: Int,
        accentColor: Int,
        isDark: Boolean,
        typeface: Typeface? = null,
        widthPx: Int = 1080
    ): Bitmap {
        val safeW = widthPx.coerceIn(720, 2160)
        val scale = safeW / 1080f
        val outerPad = 84f * scale
        val cardPadH = 88f * scale
        val cardPadTop = 96f * scale
        val cardPadBottom = 86f * scale
        val cardWidth = safeW - outerPad * 2f
        val innerTextW = (cardWidth - cardPadH * 2f).roundToInt().coerceAtLeast(240)

        val cleanQuote = quote.trim().ifEmpty { "阅读是一座随身携带的避难所。" }
        val resolvedTypeface = typeface ?: Typeface.SERIF

        val quotePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = textColor
            textSize = 46f * scale
            this.typeface = resolvedTypeface
            letterSpacing = 0.03f
        }
        val quoteLayout = StaticLayout.Builder.obtain(cleanQuote, 0, cleanQuote.length, quotePaint, innerTextW)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.72f)
            .setIncludePad(false)
            .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
            .build()

        val quoteMarkH = 92f * scale
        val dividerSpaceTop = 64f * scale
        val dividerSpaceBottom = 40f * scale
        val metaHeight = if (author.isNotBlank()) 108f * scale else 64f * scale
        val cardHeight = cardPadTop + quoteMarkH + quoteLayout.height + dividerSpaceTop + dividerSpaceBottom + metaHeight + cardPadBottom
        val footerAreaH = 88f * scale
        val totalHeight = max((safeW * 1.25f).roundToInt(), (outerPad + cardHeight + footerAreaH + outerPad * 0.4f).roundToInt())

        val bitmap = Bitmap.createBitmap(safeW, totalHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // 1. 柔和底色渐变
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, safeW.toFloat(), totalHeight.toFloat(),
                bgColor,
                shiftColor(bgColor, if (isDark) 1.08f else 0.94f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, safeW.toFloat(), totalHeight.toFloat(), bgPaint)

        // 2. 双大气氛围光晕
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                safeW * 0.86f, totalHeight * 0.14f, safeW * 0.62f,
                PageCanvasRenderer.withAlpha(accentColor, if (isDark) 54 else 38),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, safeW.toFloat(), totalHeight.toFloat(), glowPaint)

        glowPaint.shader = RadialGradient(
            safeW * 0.12f, totalHeight * 0.86f, safeW * 0.56f,
            PageCanvasRenderer.withAlpha(accentColor, if (isDark) 36 else 26),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, safeW.toFloat(), totalHeight.toFloat(), glowPaint)
        glowPaint.shader = null

        // 3. 细腻纸感肌理
        PaperTextureHelper.drawPaperTexture(
            canvas = canvas,
            width = safeW,
            height = totalHeight,
            textureType = PaperTextureType.RICE_PAPER,
            strength = 0.28f,
            isDark = isDark
        )

        // 4. 居中优雅书摘内卡片
        val cardTop = (totalHeight - footerAreaH - cardHeight) * 0.5f + 16f * scale
        val cardRect = RectF(outerPad, cardTop, safeW - outerPad, cardTop + cardHeight)
        val radius = 36f * scale

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.TRANSPARENT
            setShadowLayer(42f * scale, 0f, 18f * scale, Color.argb(if (isDark) 90 else 28, 0, 0, 0))
        }
        canvas.drawRoundRect(cardRect, radius, radius, shadowPaint)

        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = PageCanvasRenderer.withAlpha(surfaceColor, if (isDark) 232 else 242)
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(cardRect, radius, radius, cardPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = PageCanvasRenderer.withAlpha(if (isDark) Color.WHITE else accentColor, if (isDark) 28 else 36)
            style = Paint.Style.STROKE
            strokeWidth = max(1f, 1.5f * scale)
        }
        canvas.drawRoundRect(cardRect, radius, radius, borderPaint)

        // 5. 大号装饰引号
        val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = PageCanvasRenderer.withAlpha(accentColor, if (isDark) 170 else 135)
            textSize = 132f * scale
            this.typeface = Typeface.SERIF
        }
        val contentX = cardRect.left + cardPadH
        canvas.drawText("“", contentX - 10f * scale, cardRect.top + cardPadTop + 72f * scale, markPaint)

        // 6. 正文金句
        val quoteTop = cardRect.top + cardPadTop + quoteMarkH
        canvas.save()
        canvas.translate(contentX, quoteTop)
        quoteLayout.draw(canvas)
        canvas.restore()

        // 7. 分割短线
        val divY = quoteTop + quoteLayout.height + dividerSpaceTop
        val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = PageCanvasRenderer.withAlpha(accentColor, if (isDark) 140 else 120)
            strokeWidth = 3f * scale
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(contentX, divY, contentX + 68f * scale, divY, divPaint)

        // 8. 书名与作者
        val metaY = divY + dividerSpaceBottom + 32f * scale
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = 31f * scale
            this.typeface = Typeface.create(resolvedTypeface, Typeface.BOLD)
        }
        val bookLabel = bookTitle.trim().ifEmpty { "读书札记" }.let {
            if (it.startsWith("《")) it else "《$it》"
        }
        canvas.drawText(bookLabel, contentX, metaY, titlePaint)

        if (author.isNotBlank()) {
            val authorPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = secondaryColor
                textSize = 25f * scale
                this.typeface = Typeface.SANS_SERIF
            }
            canvas.drawText(author.trim(), contentX, metaY + 46f * scale, authorPaint)
        }

        // 9. 右下角极简 LuminaRead 水印
        val wmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = PageCanvasRenderer.withAlpha(secondaryColor, 140)
            textSize = 24f * scale
            this.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            letterSpacing = 0.08f
        }
        val wmText = "LuminaRead"
        val wmW = wmPaint.measureText(wmText)
        canvas.drawText(wmText, safeW - outerPad - wmW, totalHeight - outerPad * 0.65f, wmPaint)

        return bitmap
    }

    fun saveToGallery(
        context: Context,
        bitmap: Bitmap,
        fileName: String = "LuminaRead_quote_${System.currentTimeMillis()}.png"
    ): Result<Uri> = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/LuminaRead")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("无法创建相册图片条目")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                        throw IllegalStateException("PNG 压缩保存失败")
                    }
                } ?: throw IllegalStateException("无法打开相册输出流")
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } catch (e: Throwable) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "LuminaRead"
            ).also { it.mkdirs() }
            val file = File(dir, fileName)
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            @Suppress("DEPRECATION")
            context.sendBroadcast(Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, Uri.fromFile(file)))
            Uri.fromFile(file)
        }
    }

    fun saveTempForShare(context: Context, bitmap: Bitmap): File {
        val dir = File(context.cacheDir, "quotes").also { it.mkdirs() }
        val file = File(dir, "LuminaRead_share_${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return file
    }

    private fun shiftColor(color: Int, factor: Float): Int {
        val r = (Color.red(color) * factor).roundToInt().coerceIn(0, 255)
        val g = (Color.green(color) * factor).roundToInt().coerceIn(0, 255)
        val b = (Color.blue(color) * factor).roundToInt().coerceIn(0, 255)
        return Color.argb(Color.alpha(color), r, g, b)
    }
}
