package com.luminaread.app.core.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * 高级实体纸感肌理与书架实木纹理引擎（预烘培 768×768 无缝 WebP 优先 + 程序化无缝兜底）：
 * - 运行期优先毫秒级解码包内预烘培高清无缝 WebP（0 CPU 像素循环计算、真实纤维与织纹细节）；
 * - 同步为书架实木层板提供 `512×128` 北美白橡/黑胡桃无缝纹理；
 * - 一次性解码并缓存至 LruCache，退后台 `onTrimMemory` 统一回收，确保 120Hz 翻页与滚动零每帧分配。
 */
object PaperTextureHelper {

    private const val TILE_SIZE = 512

    private data class TextureKey(val type: PaperTextureType, val isDark: Boolean)

    @Volatile
    private var appContext: Context? = null

    private val shaderCache = object : LruCache<TextureKey, BitmapShader>(10) {}
    private val bitmapCache = object : LruCache<TextureKey, Bitmap>(10) {}
    private val woodShaderCache = object : LruCache<Boolean, BitmapShader>(2) {}
    private val woodBitmapCache = object : LruCache<Boolean, Bitmap>(2) {}

    fun initAssets(context: Context) {
        appContext = context.applicationContext
    }

    /** 后台空闲静默预解码当前选中纸纹进入缓存，消除点书进阅读器首帧解码抖动。 */
    fun warmUpPaperTexture(textureType: PaperTextureType, isDark: Boolean) {
        if (textureType == PaperTextureType.NONE) return
        val key = TextureKey(textureType, isDark)
        if (shaderCache.get(key) != null) return
        val ctx = appContext ?: return
        val baked = assetPathForPaper(textureType, isDark)?.let { decodeAssetBitmap(ctx, it) } ?: return
        bitmapCache.put(key, baked)
        shaderCache.put(key, BitmapShader(baked, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT))
    }

    internal fun assetPathForPaper(type: PaperTextureType, isDark: Boolean): String? {
        val name = when (type) {
            PaperTextureType.RICE_PAPER -> "rice_paper"
            PaperTextureType.COTTON -> "cotton"
            PaperTextureType.NEWSPRINT -> "newsprint"
            PaperTextureType.LINEN -> "linen"
            PaperTextureType.NONE -> return null
        }
        val mode = if (isDark) "dark" else "light"
        return "textures/paper_${name}_${mode}.webp"
    }

    fun getWoodPlankShader(isDark: Boolean): BitmapShader? {
        woodShaderCache.get(isDark)?.let { return it }
        val ctx = appContext ?: return null
        val path = if (isDark) "textures/wood_plank_dark.webp" else "textures/wood_plank_light.webp"
        val bmp = decodeAssetBitmap(ctx, path) ?: return null
        woodBitmapCache.put(isDark, bmp)
        return BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.CLAMP).also {
            woodShaderCache.put(isDark, it)
        }
    }

    private fun decodeAssetBitmap(context: Context, assetPath: String): Bitmap? = runCatching {
        context.assets.open(assetPath).use { stream ->
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
            }
            BitmapFactory.decodeStream(stream, null, opts)
        }
    }.getOrNull()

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
        val shader = shaderCache.get(key) ?: run {
            val baked = appContext?.let { ctx ->
                assetPathForPaper(textureType, isDark)?.let { decodeAssetBitmap(ctx, it) }
            }
            val bmp = baked ?: generateTileBitmap(textureType, isDark)
            bitmapCache.put(key, bmp)
            BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).also {
                shaderCache.put(key, it)
            }
        }
        synchronized(texturePaint) {
            texturePaint.shader = shader
            // 感知非线性映射：默认 35%-45% 即清晰可辨四种纸感差异，高强度依然温润不脏字
            val perceptual = clamped.toDouble().pow(0.82).toFloat()
            val maxAlpha = if (isDark) 175f else 235f
            texturePaint.alpha = (maxAlpha * perceptual).toInt().coerceIn(0, 240)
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
                // 手工宣纸：温润云雾纸浆 + 清晰柔美竹帘横纹（12px 周期） + 自然长丝植物纤维
                val gLow = SeamlessNoiseGrid(6, baseSeed + 1)
                val gMid = SeamlessNoiseGrid(20, baseSeed + 2)
                val gFine = SeamlessNoiseGrid(64, baseSeed + 3)
                val twoPi = (2.0 * PI).toFloat()

                for (y in 0 until TILE_SIZE) {
                    val yf = y.toFloat()
                    // 宣纸标志性竹帘横韵：周期 12px 柔和连续波纹 + 宽幅丝帘呼吸感
                    val laidFine = sin(yf / 12f * twoPi) * 0.28f
                    val laidBand = sin(yf / 64f * twoPi) * 0.10f
                    for (x in 0 until TILE_SIZE) {
                        val xf = x.toFloat()
                        val cloud = gLow.sample(xf, yf) * 0.44f +
                            gMid.sample(xf, yf) * 0.26f +
                            gFine.sample(xf, yf) * 0.14f
                        val fbm = cloud + laidFine + laidBand
                        pixels[y * TILE_SIZE + x] = shadeSignedTone(
                            value = fbm,
                            maxAlpha = if (isDark) 78 else 102,
                            isDark = isDark,
                            lightR = 255, lightG = 250, lightB = 236,
                            darkR = 138, darkG = 114, darkB = 82
                        )
                    }
                }
                bmp.setPixels(pixels, 0, TILE_SIZE, 0, 0, TILE_SIZE, TILE_SIZE)

                // 宣纸标志性柔和微弯植物纤维丝（双向无缝环绕，丝感清晰优雅）
                val canvas = Canvas(bmp)
                val fiberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                }
                val path = Path()
                for (i in 0 until 240) {
                    val x0 = rng.nextFloat() * TILE_SIZE
                    val y0 = rng.nextFloat() * TILE_SIZE
                    val len = 14f + rng.nextFloat() * 34f
                    val angle = rng.nextFloat() * twoPi
                    val bend = (rng.nextFloat() - 0.5f) * 9f
                    val x2 = x0 + cos(angle) * len
                    val y2 = y0 + sin(angle) * len
                    val cx = (x0 + x2) * 0.5f - sin(angle) * bend
                    val cy = (y0 + y2) * 0.5f + cos(angle) * bend
                    val isBright = i % 3 == 0
                    val a = if (isDark) (26 + rng.nextInt(32)) else (36 + rng.nextInt(46))
                    fiberPaint.strokeWidth = 0.65f + rng.nextFloat() * 0.65f
                    fiberPaint.color = if (isDark) {
                        if (isBright) Color.argb(a, 240, 232, 214) else Color.argb(a, 150, 134, 108)
                    } else {
                        if (isBright) Color.argb(a, 255, 253, 246) else Color.argb(a, 118, 94, 62)
                    }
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
                // 进口柔棉纸（高克重水彩/道林棉浆纸）：各向同性厚实柔绒浅凹起伏，零线条、零斑点、温润哑光
                val gCloud = SeamlessNoiseGrid(8, baseSeed + 11)
                val gDimple = SeamlessNoiseGrid(44, baseSeed + 12)
                val gTooth = SeamlessNoiseGrid(96, baseSeed + 13)
                val gVelvet = SeamlessNoiseGrid(192, baseSeed + 14)

                for (y in 0 until TILE_SIZE) {
                    val yf = y.toFloat()
                    for (x in 0 until TILE_SIZE) {
                        val xf = x.toFloat()
                        val raw = gCloud.sample(xf, yf) * 0.24f +
                            gDimple.sample(xf, yf) * 0.36f +
                            gTooth.sample(xf, yf) * 0.28f +
                            gVelvet.sample(xf, yf) * 0.12f
                        // 轻微柔化浮雕斜率，呈现棉纸细腻蓬松纸齿
                        val v = (raw * 1.45f).coerceIn(-1f, 1f)
                        pixels[y * TILE_SIZE + x] = shadeSignedTone(
                            value = v,
                            maxAlpha = if (isDark) 84 else 110,
                            isDark = isDark,
                            lightR = 255, lightG = 254, lightB = 249,
                            darkR = 122, darkG = 112, darkB = 98
                        )
                    }
                }
                bmp.setPixels(pixels, 0, TILE_SIZE, 0, 0, TILE_SIZE, TILE_SIZE)
            }

            PaperTextureType.NEWSPRINT -> {
                // 复古新闻纸 / 平装轻型书纸：干爽高频机械木浆细颗粒 + 温润怀旧浅斑 + 细碎再生木浆微点
                val gAge = SeamlessNoiseGrid(10, baseSeed + 21)
                val gPulp = SeamlessNoiseGrid(80, baseSeed + 22)
                val gGrain = SeamlessNoiseGrid(224, baseSeed + 23)

                for (y in 0 until TILE_SIZE) {
                    val yf = y.toFloat()
                    for (x in 0 until TILE_SIZE) {
                        val xf = x.toFloat()
                        val micro = (rng.nextFloat() - 0.5f) * 0.42f
                        val v = gAge.sample(xf, yf) * 0.22f +
                            gPulp.sample(xf, yf) * 0.26f +
                            gGrain.sample(xf, yf) * 0.34f +
                            micro
                        pixels[y * TILE_SIZE + x] = shadeSignedTone(
                            value = (v * 1.35f).coerceIn(-1f, 1f),
                            maxAlpha = if (isDark) 90 else 118,
                            isDark = isDark,
                            lightR = 248, lightG = 242, lightB = 226,
                            darkR = 96, darkG = 86, darkB = 72
                        )
                    }
                }
                bmp.setPixels(pixels, 0, TILE_SIZE, 0, 0, TILE_SIZE, TILE_SIZE)

                // 复古再生木浆细微墨点与短木屑纤维（明显区分于棉纸的纯净）
                val canvas = Canvas(bmp)
                val speckPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                for (i in 0 until 320) {
                    val a = if (isDark) (28 + rng.nextInt(36)) else (36 + rng.nextInt(48))
                    speckPaint.color = if (isDark) Color.argb(a, 198, 190, 174) else Color.argb(a, 86, 76, 62)
                    val cx = rng.nextFloat() * TILE_SIZE
                    val cy = rng.nextFloat() * TILE_SIZE
                    if (i % 3 == 0) {
                        // 极短木浆微丝
                        speckPaint.style = Paint.Style.STROKE
                        speckPaint.strokeWidth = 0.7f + rng.nextFloat() * 0.5f
                        val ang = rng.nextFloat() * (2f * PI.toFloat())
                        val len = 2.5f + rng.nextFloat() * 4.5f
                        canvas.drawLine(cx, cy, cx + cos(ang) * len, cy + sin(ang) * len, speckPaint)
                    } else {
                        speckPaint.style = Paint.Style.FILL
                        val r = 0.65f + rng.nextFloat() * 0.85f
                        canvas.drawCircle(cx, cy, r, speckPaint)
                    }
                }
            }

            PaperTextureType.LINEN -> {
                // 精装细亚麻织纹：一眼可辨的立体经纬交错压纹（10px 编织周期 + 经纬高低错落 + 自然有机起伏）
                val gDrift = SeamlessNoiseGrid(12, baseSeed + 31)
                val gFine = SeamlessNoiseGrid(96, baseSeed + 32)
                val freq = (2.0 * PI / 10.24).toFloat() // 512 / 10.24 = 50 完整周期，100% 首尾无缝

                for (y in 0 until TILE_SIZE) {
                    val yf = y.toFloat()
                    val sinY = sin(yf * freq)
                    val cosY = cos(yf * freq * 0.5f)
                    for (x in 0 until TILE_SIZE) {
                        val xf = x.toFloat()
                        val sinX = sin(xf * freq)
                        val cosX = cos(xf * freq * 0.5f)
                        // 经线与纬线立体交错（正交纹脊 + 编织错位浮雕）
                        val warpWeft = sinX * 0.48f + sinY * 0.48f
                        val basket = (cosX * cosY) * 0.46f
                        val organic = gDrift.sample(xf, yf) * 0.16f + gFine.sample(xf, yf) * 0.10f
                        val v = ((warpWeft * 0.58f + basket * 0.42f) * 1.15f + organic).coerceIn(-1f, 1f)
                        pixels[y * TILE_SIZE + x] = shadeSignedTone(
                            value = v,
                            maxAlpha = if (isDark) 92 else 122,
                            isDark = isDark,
                            lightR = 255, lightG = 253, lightB = 246,
                            darkR = 112, darkG = 98, darkB = 80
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
        woodShaderCache.evictAll()
        woodBitmapCache.evictAll()
    }
}
