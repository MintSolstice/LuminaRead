package com.luminaread.app.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import coil3.SingletonImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

/**
 * 书籍封面氛围双色与高保真满溢色（用于 Apple Music × Apple Books 级续读色彩满溢与莫兰迪金句书摘海报）：
 * - `primaryGlow / secondaryGlow`：柔和克制的低饱和氛围色；
 * - `bleedPrimary / bleedSecondary`：保留封面真实色彩张力的通透溢彩色，在纯白霜白与暗夜玻璃卡上均惊艳不洗白。
 */
data class MorandiCoverMood(
    val primaryGlowArgb: Int,
    val secondaryGlowArgb: Int,
    val accentArgb: Int,
    val bleedPrimaryArgb: Int = primaryGlowArgb,
    val bleedSecondaryArgb: Int = secondaryGlowArgb
) {
    val primaryGlow: Color get() = Color(primaryGlowArgb)
    val secondaryGlow: Color get() = Color(secondaryGlowArgb)
    val accent: Color get() = Color(accentArgb)
    val bleedPrimary: Color get() = Color(bleedPrimaryArgb)
    val bleedSecondary: Color get() = Color(bleedSecondaryArgb)
}

/**
 * 极速低开销封面主色提取器：
 * - 支持本地封面文件、content:// URI 与 Coil 3 DiskCache/网络缓存的 http(s) 在线封面；
 * - 后台 `Dispatchers.IO` 降采样到 ~24×32（<2ms），避开极暗/极白/纯灰噪点按视觉显著度加权投票；
 * - 有界内存缓存（LruCache 128 条）避免重复解码；
 * - 提供 `adjustCoverAccentForTheme` 纯算法调制，使「随书流光」在日/夜主题下均保饱和且高可读。
 */
object CoverPaletteExtractor {
    private const val DISK_PREFS_NAME = "lumina_cover_palette_cache_v1"
    private const val DISK_KEY_PREFIX = "v1|"
    private const val MAX_DISK_ENTRIES = 160

    private val moodCache = object : LruCache<String, MorandiCoverMood>(128) {}
    private val rawAccentCache = object : LruCache<String, Int>(128) {}

    @Volatile
    private var diskPrefs: android.content.SharedPreferences? = null

    private val FALLBACK_HUES = floatArrayOf(28f, 152f, 208f, 342f, 44f, 186f, 265f)

    /**
     * 应用冷启初始化：将轻量化持久化封面主色表（每本书仅存 1 个 Int ARGB）同步装入内存，
     * 使书架首帧续读卡溢光与「随书流光」0ms 直出真实封面色，彻底告别冷启闪色。
     */
    fun initDiskCache(context: Context) {
        if (diskPrefs != null) return
        val prefs = context.applicationContext.getSharedPreferences(DISK_PREFS_NAME, Context.MODE_PRIVATE)
        diskPrefs = prefs
        runCatching {
            val all = prefs.all
            for ((k, v) in all) {
                if (k.startsWith(DISK_KEY_PREFIX) && v is Int) {
                    rawAccentCache.put(k, v)
                }
            }
        }
    }

    /** 换封面/编辑书籍封面后立即精准失效旧色缓存，绝不串色。 */
    fun invalidateCover(coverPathOrUrl: String?) {
        val raw = coverPathOrUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return
        rawAccentCache.remove(raw)
        val diskKey = buildDiskKey(raw)
        rawAccentCache.remove(diskKey)
        moodCache.evictAll()
        diskPrefs?.edit()?.remove(diskKey)?.apply()
    }

    private fun buildDiskKey(coverPathOrUrl: String): String {
        val trimmed = coverPathOrUrl.trim()
        if (trimmed.startsWith("http://", true) ||
            trimmed.startsWith("https://", true) ||
            trimmed.startsWith("content://", true)
        ) {
            return "$DISK_KEY_PREFIX$trimmed"
        }
        val file = File(trimmed.removePrefix("file://"))
        val mtime = if (file.isFile) file.lastModified() else 0L
        return "$DISK_KEY_PREFIX$trimmed#$mtime"
    }

    private fun persistDiskAccent(diskKey: String, argb: Int) {
        val prefs = diskPrefs ?: return
        runCatching {
            val editor = prefs.edit()
            if (prefs.all.size >= MAX_DISK_ENTRIES) {
                editor.clear()
            }
            editor.putInt(diskKey, argb).apply()
        }
    }

    /** 供冷启首帧同步零阻塞读取已持久化的封面主色。 */
    fun peekCachedMood(bookId: String, coverPathOrUrl: String?, isDark: Boolean): MorandiCoverMood? {
        val cacheKey = "$bookId|${coverPathOrUrl.orEmpty()}|$isDark"
        moodCache.get(cacheKey)?.let { return it }
        val raw = coverPathOrUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val diskKey = buildDiskKey(raw)
        val argb = rawAccentCache.get(diskKey) ?: rawAccentCache.get(raw) ?: return null
        return toMorandiMood(argb, isDark).also { moodCache.put(cacheKey, it) }
    }

    suspend fun extractMood(
        bookId: String,
        title: String,
        coverPathOrUrl: String?,
        isDark: Boolean
    ): MorandiCoverMood {
        val cacheKey = "$bookId|${coverPathOrUrl.orEmpty()}|$isDark"
        moodCache.get(cacheKey)?.let { return it }
        peekCachedMood(bookId, coverPathOrUrl, isDark)?.let { return it }

        val computed = withContext(Dispatchers.IO) {
            val dominantArgb = extractDominantFromLocalFile(coverPathOrUrl)?.also { argb ->
                if (!coverPathOrUrl.isNullOrBlank()) {
                    val dk = buildDiskKey(coverPathOrUrl)
                    rawAccentCache.put(dk, argb)
                    persistDiskAccent(dk, argb)
                }
            } ?: deterministicSeedArgb(title.ifBlank { bookId })
            toMorandiMood(dominantArgb, isDark)
        }
        moodCache.put(cacheKey, computed)
        return computed
    }

    /**
     * 全站/在线书「随书流光」动态强调色提取：
     * 1. 优先命中内存+持久化精准缓存（按路径+文件修改时间精准隔离，0ms 直出）；
     * 2. 本地文件与 content:// 路径直接降采样解码；
     * 3. http/https 在线封面优先读取 Coil 3 DiskCache 落盘文件（零网络开销），未命中时通过 Coil 3 轻量拉取缩略图。
     */
    suspend fun extractAccentFromCover(context: Context, coverPath: String?): Color? {
        val key = coverPath?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val diskKey = buildDiskKey(key)
        rawAccentCache.get(diskKey)?.let { cachedArgb ->
            return Color(cachedArgb)
        }
        rawAccentCache.get(key)?.let { cachedArgb ->
            return Color(cachedArgb)
        }

        val argb = withContext(Dispatchers.IO) {
            when {
                key.startsWith("http://", ignoreCase = true) ||
                    key.startsWith("https://", ignoreCase = true) -> {
                    extractDominantFromRemoteCover(context, key)
                }
                key.startsWith("content://", ignoreCase = true) -> {
                    extractDominantFromContentUri(context, key)
                }
                else -> {
                    extractDominantFromLocalFile(key)
                }
            }
        } ?: return null

        rawAccentCache.put(key, argb)
        rawAccentCache.put(diskKey, argb)
        persistDiskAccent(diskKey, argb)
        return Color(argb)
    }

    /**
     * 纯算法函数（JVM 可直接单测）：将封面原始主色调制成适合日间/暗夜阅读器 UI 的优雅强调色。
     * - 锁住封面原色相 H；
     * - 约束饱和度避开刺眼荧光或死灰；
     * - 按明暗主题分别锚定明度并校验最低 5.0:1 对比度。
     */
    fun adjustCoverAccentForTheme(raw: Color, isDark: Boolean): Color {
        val (h, s, l) = ReaderThemes.rgbToHsl(raw)
        val tunedSat = if (s < 0.08f) {
            s.coerceIn(0f, 0.08f)
        } else if (isDark) {
            s.coerceIn(0.38f, 0.70f)
        } else {
            s.coerceIn(0.32f, 0.66f)
        }
        val tunedLum = if (isDark) {
            l.coerceIn(0.62f, 0.76f)
        } else {
            l.coerceIn(0.28f, 0.40f)
        }
        val candidate = ReaderThemes.hslToColor(h, tunedSat, tunedLum, alpha = 1f)
        val referenceBg = if (isDark) ReaderThemes.DeepCharcoal.background else ReaderThemes.FrostWhite.background
        return ReaderThemes.ensureContrast(candidate, referenceBg, isDarkBg = isDark, minRatio = 5.0)
    }

    @OptIn(ExperimentalCoilApi::class)
    private suspend fun extractDominantFromRemoteCover(context: Context, url: String): Int? {
        val appCtx = context.applicationContext
        val imageLoader = runCatching { SingletonImageLoader.get(appCtx) }.getOrNull() ?: return null

        // 1. 优先命中 Coil 3 DiskCache（零网络请求、极速直读落盘文件）
        val fromDiskCache = runCatching {
            val snapshot = imageLoader.diskCache?.openSnapshot(url)
            if (snapshot != null) {
                snapshot.use { snap ->
                    decodeSampledAndExtract(snap.data.toFile())
                }
            } else {
                null
            }
        }.getOrNull()
        if (fromDiskCache != null) return fromDiskCache

        // 2. 磁盘缓存未命中时，走 Coil 3 轻量 64×96 缩略图加载（复用全局防盗链拦截器并自动落盘）
        return runCatching {
            val request = ImageRequest.Builder(appCtx)
                .data(url)
                .size(64, 96)
                .allowHardware(false)
                .build()
            val result = imageLoader.execute(request)
            if (result is SuccessResult) {
                val bmp = result.image.toBitmap(width = 48, height = 64)
                sampleDominantColorFromPixels(bmp)
            } else {
                null
            }
        }.getOrNull()
    }

    private fun extractDominantFromContentUri(context: Context, uriStr: String): Int? {
        return runCatching {
            val uri = Uri.parse(uriStr)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            var sample = 1
            while (bounds.outWidth / sample > 48 && bounds.outHeight / sample > 64) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val bmp = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return@runCatching null
            try {
                sampleDominantColorFromPixels(bmp)
            } finally {
                if (!bmp.isRecycled) bmp.recycle()
            }
        }.getOrNull()
    }

    private fun extractDominantFromLocalFile(coverPathOrUrl: String?): Int? {
        if (coverPathOrUrl.isNullOrBlank()) return null
        if (coverPathOrUrl.startsWith("http://", true) || coverPathOrUrl.startsWith("https://", true)) {
            return null
        }
        val path = coverPathOrUrl.removePrefix("file://")
        return decodeSampledAndExtract(File(path))
    }

    private fun decodeSampledAndExtract(file: File): Int? {
        if (!file.isFile || file.length() <= 0L) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            var sample = 1
            while (bounds.outWidth / sample > 48 && bounds.outHeight / sample > 64) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return@runCatching null
            try {
                sampleDominantColorFromPixels(bmp)
            } finally {
                if (!bmp.isRecycled) bmp.recycle()
            }
        }.getOrNull()
    }

    private fun sampleDominantColorFromPixels(bmp: Bitmap): Int? {
        val w = bmp.width
        val h = bmp.height
        if (w <= 0 || h <= 0) return null
        val stepX = (w / 16).coerceAtLeast(1)
        val stepY = (h / 20).coerceAtLeast(1)

        val hsv = FloatArray(3)
        // 18 个色相桶（每 20° 一桶），按饱和度与中间明度加权投票，天然忽略大面积白纸与黑字
        val bucketWeight = FloatArray(18)
        val bucketR = FloatArray(18)
        val bucketG = FloatArray(18)
        val bucketB = FloatArray(18)

        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val px = bmp.getPixel(x, y)
                AndroidColor.colorToHSV(px, hsv)
                val sat = hsv[1]
                val v = hsv[2]
                if (sat >= 0.14f && v in 0.16f..0.94f) {
                    val b = ((hsv[0] / 20f).toInt()).coerceIn(0, 17)
                    val weight = sat * (1f - abs(v - 0.56f))
                    bucketWeight[b] += weight
                    bucketR[b] += AndroidColor.red(px) * weight
                    bucketG[b] += AndroidColor.green(px) * weight
                    bucketB[b] += AndroidColor.blue(px) * weight
                }
                x += stepX
            }
            y += stepY
        }

        var best = -1
        var bestW = 0f
        for (i in 0 until 18) {
            if (bucketWeight[i] > bestW) {
                bestW = bucketWeight[i]
                best = i
            }
        }
        if (best < 0 || bestW <= 0.05f) return null
        val r = (bucketR[best] / bestW).toInt().coerceIn(0, 255)
        val g = (bucketG[best] / bestW).toInt().coerceIn(0, 255)
        val b = (bucketB[best] / bestW).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * 纯算法函数（JVM 可直接单测）：将任意 RGB 主色调制成高雅莫兰迪氛围色 + 续读区通透色彩满溢双色。
     * - 浅色满溢色保留真实水彩彩度（S 0.36..0.64, V 0.72..0.88），告别洗白成几乎透明的旧算法；
     * - 深色满溢色保留深邃宝石彩度（S 0.48..0.76, V 0.40..0.58），打造暗夜剧院级封面溢光。
     */
    fun toMorandiMood(seedArgb: Int, isDark: Boolean): MorandiCoverMood {
        val r = ((seedArgb ushr 16) and 0xFF) / 255f
        val g = ((seedArgb ushr 8) and 0xFF) / 255f
        val b = (seedArgb and 0xFF) / 255f
        val (h, s, _) = rgbToHsvPure(r, g, b)
        val hue2 = (h + 32f) % 360f
        val hueComplementSoft = (h + 52f) % 360f

        return if (isDark) {
            val primary = hsvToArgbPure(h, (s * 0.55f).coerceIn(0.24f, 0.42f), 0.27f)
            val secondary = hsvToArgbPure(hue2, (s * 0.48f).coerceIn(0.18f, 0.34f), 0.20f)
            val accent = hsvToArgbPure(h, (s * 0.65f).coerceIn(0.32f, 0.56f), 0.78f)
            val bleedPrimary = hsvToArgbPure(h, (s * 0.85f).coerceIn(0.46f, 0.74f), 0.52f)
            val bleedSecondary = hsvToArgbPure(hueComplementSoft, (s * 0.72f).coerceIn(0.36f, 0.62f), 0.44f)
            MorandiCoverMood(primary, secondary, accent, bleedPrimary, bleedSecondary)
        } else {
            val primary = hsvToArgbPure(h, (s * 0.40f).coerceIn(0.14f, 0.28f), 0.93f)
            val secondary = hsvToArgbPure(hue2, (s * 0.34f).coerceIn(0.10f, 0.22f), 0.96f)
            val accent = hsvToArgbPure(h, (s * 0.68f).coerceIn(0.34f, 0.58f), 0.52f)
            val bleedPrimary = hsvToArgbPure(h, (s * 0.78f).coerceIn(0.38f, 0.66f), 0.82f)
            val bleedSecondary = hsvToArgbPure(hueComplementSoft, (s * 0.66f).coerceIn(0.30f, 0.56f), 0.86f)
            MorandiCoverMood(primary, secondary, accent, bleedPrimary, bleedSecondary)
        }
    }

    internal fun deterministicSeedArgb(key: String): Int {
        val hash = abs(key.hashCode())
        val hue = FALLBACK_HUES[hash % FALLBACK_HUES.size]
        return hsvToArgbPure(hue, 0.42f, 0.65f)
    }

    internal fun rgbToHsvPure(r: Float, g: Float, b: Float): Triple<Float, Float, Float> {
        val maxC = maxOf(r, g, b)
        val minC = minOf(r, g, b)
        val delta = maxC - minC
        val h = when {
            delta < 1e-5f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }
        val s = if (maxC < 1e-5f) 0f else delta / maxC
        return Triple(h, s, maxC)
    }

    internal fun hsvToArgbPure(h: Float, s: Float, v: Float): Int {
        val hue = ((h % 360f) + 360f) % 360f
        val sat = s.coerceIn(0f, 1f)
        val valC = v.coerceIn(0f, 1f)
        val c = valC * sat
        val x = c * (1f - abs(((hue / 60f) % 2f) - 1f))
        val m = valC - c
        val (rp, gp, bp) = when {
            hue < 60f -> Triple(c, x, 0f)
            hue < 120f -> Triple(x, c, 0f)
            hue < 180f -> Triple(0f, c, x)
            hue < 240f -> Triple(0f, x, c)
            hue < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val r = ((rp + m) * 255f).toInt().coerceIn(0, 255)
        val g = ((gp + m) * 255f).toInt().coerceIn(0, 255)
        val b = ((bp + m) * 255f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
