package com.luminaread.app.core.reader

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.LruCache
import com.luminaread.app.data.prefs.PaperTextureType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * 高级实体纸感肌理引擎（512×512 周期无缝平铺 BitmapShader）：
 * - 全程采用周期无缝多频 Value fBm 连续纸浆起伏 + 微米级柔弧纤维 + 连续正弦细织纹；
 * - 零硬圆斑、零电视雪花噪点、零平铺接缝；
 * - 一次性生成并缓存至 LruCache，确保 120Hz 翻页与滚动零每帧内存分配。
 */
object PaperTextureHelper {

    private const val TILE_SIZE = 512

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
            // 细腻克制映射：浅色最高 195，深色最高 140，保证满强度依然温润干净不脏字
            val maxAlpha = if (isDark) 140f else 195f
            texturePaint.alpha = (maxAlpha * clamped).toInt().coerceIn(0, 210)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), texturePaint)
            texturePaint.shader = null
        }
    }

    fun imageColorFilter(isDarkTheme: Boolean, softenInDark: Boolean): ColorFilter? {
        return if (isDarkTheme && softenInDark) darkSoftenColorFilter else null
    }

    /**
     * 周期无缝平滑噪声表（确保 512×512 边缘 100% 首尾相连无接缝）。
     */
    private class SeamlessNoiseGrid(private val period: Int, seed: Int) {
        private val table = FloatArray(period * period)

        init {
            val rng = Random(seed)
            for (i in table.indices) {
                table[i] = rng.nextFloat() * 2f - 1f
            }
        }

        fun sample(x: Float, y: Float): Float {
            val fx = x * period / TILE_SIZE.toFloat()
            val fy = y * period / TILE_SIZE.toFloat()
            val x0 = fx.toInt().mod(period)
            val y0 = fy.toInt().mod(period)
            val x1 = (x0 + 1) % period
            val y1 = (y0 + 1) % period
            val tx = smoothstep(fx - fx.toInt())
            val ty = smoothstep(fy - fy.toInt())

            val v00 = table[y0 * period + x0]
            val v10 = table[y0 * period + x1]
            val v01 = table[y1 * period + x0]
            val v11 = table[y1 * period + x1]

            val nx0 = v00 + (v10 - v00) * tx
            val nx1 = v01 + (v11 - v01) * tx
            return nx0 + (nx1 - nx0) * ty
        }

        private fun smoothstep(t: Float): Float = t * t * (3f - 2f * t)
    }

    private fun generateTileBitmap(type: PaperTextureType, isDark: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(TILE_SIZE * TILE_SIZE)
        val baseSeed = type.ordinal * 104729 + if (isDark) 97 else 13
        val rng = Random(baseSeed)

        when (type) {
            PaperTextureType.RICE_PAPER -> {
                // 细腻手工宣纸：多层无缝柔和云雾纸浆 + 若隐若现的自然横帘韵律 + 极细微弯植物纤维丝
                val gLow = SeamlessNoiseGrid(8, baseSeed + 1)
                val gMid = SeamlessNoiseGrid(24, baseSeed + 2)
                val gFine = SeamlessNoiseGrid(96, baseSeed + 3)
                val twoPi = (2.0 * PI).toFloat()

                for (y in 0 until TILE_SIZE) {
                    val yf = y.toFloat()
                    // 极柔和自然横帘起伏（周期 16px，绝非硬黑线）
                    val laidWave = sin(yf / 16f * twoPi) * 0.14f
                    for (x in 0 until TILE_SIZE) {
                        val xf = x.toFloat()
                        val fbm = gLow.sample(xf, yf) * 0.52f +
                            gMid.sample(xf, yf) * 0.30f +
                            gFine.sample(xf, yf) * 0.18f +
                            laidWave
                        pixels[y * TILE_SIZE + x] = shadeSignedTone(
                            value = fbm,
                            maxAlpha = if (isDark) 34 else 42,
                            isDark = isDark,
                            lightR = 255, lightG = 251, lightB = 240,
                            darkR = 148, darkG = 128, darkB = 98
                        )
                    }
                }
                bmp.setPixels(pixels, 0, TILE_SIZE, 0, 0, TILE_SIZE, TILE_SIZE)

                // 叠加稀疏柔和的微弯植物纤维丝（双向环绕平铺，绝不在边缘截断）
                val canvas = Canvas(bmp)
                val fiberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                }
                val path = Path()
                for (i in 0 until 130) {
                    val x0 = rng.nextFloat() * TILE_SIZE
                    val y0 = rng.nextFloat() * TILE_SIZE
                    val len = 10f + rng.nextFloat() * 24f
                    val angle = rng.nextFloat() * twoPi
                    val bend = (rng.nextFloat() - 0.5f) * 6f
                    val x2 = x0 + cos(angle) * len
                    val y2 = y0 + sin(angle) * len
                    val cx = (x0 + x2) * 0.5f - sin(angle) * bend
                    val cy = (y0 + y2) * 0.5f + cos(angle) * bend
                    val isBright = i % 3 == 0
                    val a = if (isDark) (14 + rng.nextInt(18)) else (18 + rng.nextInt(24))
                    fiberPaint.strokeWidth = 0.55f + rng.nextFloat() * 0.45f
                    fiberPaint.color = if (isDark) {
                        if (isBright) Color.argb(a, 236, 228, 212) else Color.argb(a, 152, 140, 120)
                    } else {
                        if (isBright) Color.argb(a, 255, 253, 246) else Color.argb(a, 134, 114, 86)
                    }
                    // 环绕绘制确保跨越 512 边界也完全无缝
                    for (ox in -1..1) {
                        for (oy in -1..1) {
                            val sx = x0 + ox * TILE_SIZE
                            val sy = y0 + oy * TILE_SIZE
                            val ex = x2 + ox * TILE_SIZE
                            val ey = y2 + oy * TILE_SIZE
                            if (maxOf(sx, ex) < -2f || minOf(sx, ex) > TILE_SIZE + 2f ||
                                maxOf(sy, ey) < -2f || minOf(sy, ey) > TILE_SIZE + 2f
                            ) continue
                            path.reset()
                            path.moveTo(sx, sy)
                            path.quadTo(cx + ox * TILE_SIZE, cy + oy * TILE_SIZE, ex, ey)
                            canvas.drawPath(path, fiberPaint)
                        }
                    }
                }
            }

            PaperTextureType.COTTON -> {
                // 进口柔棉纸（精装道林纯质纸感）：极细腻云绒渐变 + 丝滑微米级哑光颗粒，零硬圆斑
                val gCloud = SeamlessNoiseGrid(6, baseSeed + 11)
                val gVelvet = SeamlessNoiseGrid(32, baseSeed + 12)
                val gGrain = SeamlessNoiseGrid(128, baseSeed + 13)
                val gMicro = SeamlessNoiseGrid(256, baseSeed + 14)

                for (y in 0 until TILE_SIZE) {
                    val yf = y.toFloat()
                    for (x in 0 until TILE_SIZE) {
                        val xf = x.toFloat()
                        val v = gCloud.sample(xf, yf) * 0.34f +
                            gVelvet.sample(xf, yf) * 0.28f +
                            gGrain.sample(xf, yf) * 0.24f +
                            gMicro.sample(xf, yf) * 0.14f
                        pixels[y * TILE_SIZE + x] = shadeSignedTone(
                            value = v,
                            maxAlpha = if (isDark) 32 else 40,
                            isDark = isDark,
                            lightR = 255, lightG = 254, lightB = 250,
                            darkR = 136, darkG = 126, darkB = 112
                        )
                    }
                }
                bmp.setPixels(pixels, 0, TILE_SIZE, 0, 0, TILE_SIZE, TILE_SIZE)
            }

            PaperTextureType.NEWSPRINT -> {
                // 复古轻型书纸（实体平装印刷纸感）：柔化双频细腻纸浆颗粒 + 极微弱温润老化斑韵，告别刺眼雪花
                val gTone = SeamlessNoiseGrid(12, baseSeed + 21)
                val gPulp = SeamlessNoiseGrid(64, baseSeed + 22)
                val gFine = SeamlessNoiseGrid(192, baseSeed + 23)

                for (y in 0 until TILE_SIZE) {
                    val yf = y.toFloat()
                    for (x in 0 until TILE_SIZE) {
                        val xf = x.toFloat()
                        val microJitter = (rng.nextFloat() - 0.5f) * 0.22f
                        val v = gTone.sample(xf, yf) * 0.28f +
                            gPulp.sample(xf, yf) * 0.34f +
                            gFine.sample(xf, yf) * 0.26f +
                            microJitter
                        pixels[y * TILE_SIZE + x] = shadeSignedTone(
                            value = v,
                            maxAlpha = if (isDark) 36 else 48,
                            isDark = isDark,
                            lightR = 252, lightG = 247, lightB = 234,
                            darkR = 112, darkG = 100, darkB = 82
                        )
                    }
                }
                bmp.setPixels(pixels, 0, TILE_SIZE, 0, 0, TILE_SIZE, TILE_SIZE)

                // 极克制的微米级柔和纸浆微点（绝非粗黑块）
                val canvas = Canvas(bmp)
                val speckPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                for (i in 0 until 95) {
                    val a = if (isDark) (14 + rng.nextInt(16)) else (18 + rng.nextInt(22))
                    speckPaint.color = if (isDark) Color.argb(a, 198, 190, 174) else Color.argb(a, 108, 96, 78)
                    val cx = rng.nextFloat() * TILE_SIZE
                    val cy = rng.nextFloat() * TILE_SIZE
                    val r = 0.65f + rng.nextFloat() * 0.75f
                    canvas.drawCircle(cx, cy, r, speckPaint)
                }
            }

            PaperTextureType.LINEN -> {
                // 精装细亚麻 / 冷压水彩纹：连续正弦波平滑经纬起伏 + 柔和纤维调制，彻底摒弃生硬网格线
                val gDrift = SeamlessNoiseGrid(16, baseSeed + 31)
                val gFine = SeamlessNoiseGrid(128, baseSeed + 32)
                val freq = (2.0 * PI / 8.0).toFloat() // 8px 细腻周期，512 恰好整除 64 周期，完美无缝

                for (y in 0 until TILE_SIZE) {
                    val yf = y.toFloat()
                    val sinY = sin(yf * freq)
                    val cosY = cos(yf * freq * 0.5f)
                    for (x in 0 until TILE_SIZE) {
                        val xf = x.toFloat()
                        val sinX = sin(xf * freq)
                        val cosX = cos(xf * freq * 0.5f)
                        // 交错编织压纹函数：平滑立体起伏而非尖锐网格
                        val weave = (sinX * 0.42f + sinY * 0.42f + (cosX * cosY) * 0.36f)
                        val organic = gDrift.sample(xf, yf) * 0.25f + gFine.sample(xf, yf) * 0.18f
                        val v = weave * 0.68f + organic * 0.32f
                        pixels[y * TILE_SIZE + x] = shadeSignedTone(
                            value = v,
                            maxAlpha = if (isDark) 34 else 44,
                            isDark = isDark,
                            lightR = 255, lightG = 252, lightB = 244,
                            darkR = 132, darkG = 118, darkB = 98
                        )
                    }
                }
                bmp.setPixels(pixels, 0, TILE_SIZE, 0, 0, TILE_SIZE, TILE_SIZE)
            }

            PaperTextureType.NONE -> Unit
        }
        return bmp
    }

    private fun shadeSignedTone(
        value: Float,
        maxAlpha: Int,
        isDark: Boolean,
        lightR: Int,
        lightG: Int,
        lightB: Int,
        darkR: Int,
        darkG: Int,
        darkB: Int
    ): Int {
        val clamped = value.coerceIn(-1f, 1f)
        val mag = kotlin.math.abs(clamped)
        if (mag < 0.03f) return Color.TRANSPARENT
        val a = (mag * maxAlpha).toInt().coerceIn(0, 255)
        return if (clamped >= 0f) {
            if (isDark) Color.argb(a, lightR, lightG, lightB)
            else Color.argb((a * 0.85f).toInt(), lightR, lightG, lightB)
        } else {
            if (isDark) Color.argb(a, 8, 8, 10)
            else Color.argb(a, darkR, darkG, darkB)
        }
    }

    fun clearCache() {
        shaderCache.evictAll()
        bitmapCache.evictAll()
    }
}
