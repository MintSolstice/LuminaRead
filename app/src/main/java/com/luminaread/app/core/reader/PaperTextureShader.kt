package com.luminaread.app.core.reader

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Shader
import android.util.LruCache
import com.luminaread.app.data.prefs.PaperTextureType
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * 纸感肌理纹理与暗黑模式插图柔化滤镜辅助器。
 * 纹理通过轻量可平铺 256×256 Bitmap + BitmapShader 缓存，确保 120Hz 翻页零每帧分配。
 */
object PaperTextureHelper {

    private const val TILE_SIZE = 256

    private data class TextureKey(val type: PaperTextureType, val isDark: Boolean)

    private val shaderCache = object : LruCache<TextureKey, BitmapShader>(10) {}
    private val bitmapCache = object : LruCache<TextureKey, Bitmap>(10) {}

    private val texturePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isFilterBitmap = true
    }

    private val darkSoftenColorFilter: ColorFilter by lazy {
        val matrix = ColorMatrix().apply {
            val scale = 0.72f
            set(
                floatArrayOf(
                    scale, 0f, 0f, 0f, 12f,
                    0f, scale * 0.98f, 0f, 0f, 10f,
                    0f, 0f, scale * 0.93f, 0f, 8f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        }
        val desat = ColorMatrix().apply { setSaturation(0.84f) }
        matrix.postConcat(desat)
        ColorMatrixColorFilter(matrix)
    }

    fun drawPaperTexture(
        canvas: Canvas,
        width: Int,
        height: Int,
        textureType: PaperTextureType,
        strength: Float,
        isDark: Boolean
    ) {
        if (textureType == PaperTextureType.NONE || strength <= 0.005f || width <= 0 || height <= 0) {
            return
        }
        val clamped = strength.coerceIn(0f, 1f)
        val key = TextureKey(textureType, isDark)
        val shader = shaderCache.get(key) ?: generateTileBitmap(textureType, isDark).let { bmp ->
            bitmapCache.put(key, bmp)
            BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).also {
                shaderCache.put(key, it)
            }
        }
        synchronized(texturePaint) {
            texturePaint.shader = shader
            // 线性映射至浅色 0..225 / 深色 0..175，低非零强度清晰可辨、高强度克制高级
            val maxAlpha = if (isDark) 175f else 225f
            texturePaint.alpha = (maxAlpha * clamped).toInt().coerceIn(0, 225)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), texturePaint)
            texturePaint.shader = null
        }
    }

    fun imageColorFilter(isDarkTheme: Boolean, softenInDark: Boolean): ColorFilter? {
        return if (isDarkTheme && softenInDark) darkSoftenColorFilter else null
    }

    private fun generateTileBitmap(type: PaperTextureType, isDark: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.TRANSPARENT)
        val rng = Random(type.ordinal * 9973 + if (isDark) 31 else 7)

        when (type) {
            PaperTextureType.RICE_PAPER -> {
                // 宣纸纤维：温润纸浆微斑 + 多尺度半透明长短纤维丝 + 微妙横帘纹（tile alpha 48..135）
                val laidPaint = Paint().apply {
                    strokeWidth = 1f
                }
                for (y in 0 until TILE_SIZE step 6) {
                    val alpha = 48 + rng.nextInt(18)
                    laidPaint.color = if (isDark) {
                        Color.argb(alpha / 2, 232, 224, 205)
                    } else {
                        Color.argb(alpha, 168, 146, 114)
                    }
                    canvas.drawLine(0f, y.toFloat(), TILE_SIZE.toFloat(), y.toFloat(), laidPaint)
                }

                val pulpPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                for (i in 0 until 140) {
                    val cx = rng.nextFloat() * TILE_SIZE
                    val cy = rng.nextFloat() * TILE_SIZE
                    val r = 4f + rng.nextFloat() * 14f
                    val alpha = 48 + rng.nextInt(32)
                    pulpPaint.color = if (isDark) {
                        if (i % 2 == 0) Color.argb(alpha / 2, 235, 226, 206) else Color.argb(alpha / 2, 12, 10, 8)
                    } else {
                        if (i % 2 == 0) Color.argb(alpha, 255, 250, 236) else Color.argb(alpha, 158, 134, 98)
                    }
                    canvas.drawCircle(cx, cy, r, pulpPaint)
                }

                val fiberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                }
                for (i in 0 until 260) {
                    val x = rng.nextFloat() * TILE_SIZE
                    val y = rng.nextFloat() * TILE_SIZE
                    val isLong = i % 5 == 0
                    val len = if (isLong) 16f + rng.nextFloat() * 28f else 5f + rng.nextFloat() * 14f
                    val angle = rng.nextFloat() * Math.PI.toFloat() * 2f
                    val dx = cos(angle) * len
                    val dy = sin(angle) * len
                    val alpha = 64 + rng.nextInt(72) // 64..135
                    fiberPaint.strokeWidth = if (isLong) 1.35f else 0.85f
                    fiberPaint.color = if (isDark) {
                        if (i % 3 == 0) Color.argb(alpha, 236, 228, 208) else Color.argb(alpha, 180, 168, 146)
                    } else {
                        if (i % 3 == 0) Color.argb(alpha, 255, 252, 244) else Color.argb(alpha, 136, 112, 78)
                    }
                    canvas.drawLine(x, y, x + dx, y + dy, fiberPaint)
                }
            }

            PaperTextureType.COTTON -> {
                // 柔棉纸：柔和云雾凹凸纸浆斑块 + 细腻棉绒点阵（tile alpha 36..105）
                val cloudPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                for (i in 0 until 180) {
                    val cx = rng.nextFloat() * TILE_SIZE
                    val cy = rng.nextFloat() * TILE_SIZE
                    val r = 10f + rng.nextFloat() * 32f
                    val alpha = 36 + rng.nextInt(38) // 36..73
                    cloudPaint.color = if (isDark) {
                        if (i % 2 == 0) Color.argb(alpha, 236, 232, 224) else Color.argb(alpha, 8, 8, 10)
                    } else {
                        if (i % 2 == 0) Color.argb(alpha, 255, 254, 250) else Color.argb(alpha, 142, 126, 106)
                    }
                    canvas.drawCircle(cx, cy, r, cloudPaint)
                }
                val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                for (i in 0 until 3200) {
                    val alpha = 42 + rng.nextInt(64) // 42..105
                    val bright = i % 2 == 0
                    dotPaint.color = if (isDark) {
                        if (bright) Color.argb(alpha, 228, 222, 212) else Color.argb(alpha, 10, 10, 12)
                    } else {
                        if (bright) Color.argb(alpha, 255, 253, 248) else Color.argb(alpha, 132, 114, 92)
                    }
                    canvas.drawPoint(rng.nextFloat() * TILE_SIZE, rng.nextFloat() * TILE_SIZE, dotPaint)
                }
            }

            PaperTextureType.NEWSPRINT -> {
                // 新闻纸：清晰均匀高频印刷颗粒与纸浆点（tile alpha 45..125）
                val pixels = IntArray(TILE_SIZE * TILE_SIZE)
                for (i in pixels.indices) {
                    val n = rng.nextFloat()
                    pixels[i] = when {
                        n < 0.30f -> {
                            val a = 45 + rng.nextInt(81) // 45..125
                            if (isDark) Color.argb(a, 0, 0, 0)
                            else Color.argb(a, 92, 82, 68)
                        }
                        n > 0.72f -> {
                            val a = 45 + rng.nextInt(65) // 45..109
                            if (isDark) Color.argb(a, 225, 220, 208)
                            else Color.argb(a, 255, 250, 236)
                        }
                        else -> Color.TRANSPARENT
                    }
                }
                bmp.setPixels(pixels, 0, TILE_SIZE, 0, 0, TILE_SIZE, TILE_SIZE)

                // 少量微小深色纸浆杂点提升印刷纸真实度
                val speckPaint = Paint()
                for (i in 0 until 260) {
                    val a = 70 + rng.nextInt(56)
                    speckPaint.color = if (isDark) Color.argb(a, 210, 204, 192) else Color.argb(a, 82, 72, 58)
                    val x = rng.nextFloat() * TILE_SIZE
                    val y = rng.nextFloat() * TILE_SIZE
                    canvas.drawRect(x, y, x + 1.5f, y + 1.5f, speckPaint)
                }
            }

            PaperTextureType.LINEN -> {
                // 亚麻布纹：精致立体经纬交叉织纹（tile alpha 45..130）
                val weftPaint = Paint().apply { strokeWidth = 1.4f }
                val warpPaint = Paint().apply { strokeWidth = 1.2f }
                val step = 4
                for (y in 0 until TILE_SIZE step step) {
                    val a = 45 + rng.nextInt(56) // 45..100
                    weftPaint.color = if (isDark) {
                        Color.argb(a, 230, 224, 210)
                    } else {
                        Color.argb(a, 126, 108, 84)
                    }
                    canvas.drawLine(0f, y.toFloat(), TILE_SIZE.toFloat(), y.toFloat(), weftPaint)
                }
                for (x in 0 until TILE_SIZE step step) {
                    val a = 48 + rng.nextInt(56) // 48..103
                    warpPaint.color = if (isDark) {
                        Color.argb(a, 0, 0, 0)
                    } else {
                        Color.argb(a, 148, 128, 102)
                    }
                    canvas.drawLine(x.toFloat(), 0f, x.toFloat(), TILE_SIZE.toFloat(), warpPaint)
                }
                // 交叉高光点营造立体布纹肌理
                val nodePaint = Paint()
                for (y in 0 until TILE_SIZE step step * 2) {
                    for (x in 0 until TILE_SIZE step step * 2) {
                        val shift = if ((y / (step * 2)) % 2 == 0) 0 else step
                        val a = 55 + rng.nextInt(76) // 55..130
                        nodePaint.color = if (isDark) {
                            Color.argb(a, 240, 234, 220)
                        } else {
                            Color.argb(a, 255, 250, 238)
                        }
                        canvas.drawRect(
                            (x + shift).toFloat(),
                            y.toFloat(),
                            (x + shift + 2).toFloat(),
                            (y + 2).toFloat(),
                            nodePaint
                        )
                    }
                }
            }

            PaperTextureType.NONE -> Unit
        }
        return bmp
    }

    fun clearCache() {
        shaderCache.evictAll()
        bitmapCache.evictAll()
    }
}
