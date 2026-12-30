package com.luminaread.app.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.allowRgb565
import coil3.request.crossfade
import coil3.size.Precision
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.theme.LocalReaderPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.ln

private data class CoverPalette(
    val start: Color,
    val end: Color,
    val ink: Color,
    val accent: Color,
    val band: Color
)

/** 深色主题典藏精装布纹色板（沉稳低饱和，高可读性） */
private val DarkPaperCoverPalettes = listOf(
    CoverPalette(Color(0xFF42544D), Color(0xFF2B3833), Color(0xFFF0EDE5), Color(0xFFA7BFA8), Color(0xFF23302B)),
    CoverPalette(Color(0xFF684C3D), Color(0xFF463228), Color(0xFFF4EDE2), Color(0xFFD5B191), Color(0xFF39271F)),
    CoverPalette(Color(0xFF3E4C63), Color(0xFF273142), Color(0xFFECEFF4), Color(0xFF9FB4D1), Color(0xFF1F2836)),
    CoverPalette(Color(0xFF6D5847), Color(0xFF4B3B2E), Color(0xFFF5EFE3), Color(0xFFD4BE9E), Color(0xFF3D3025)),
    CoverPalette(Color(0xFF564B5E), Color(0xFF39303F), Color(0xFFF0ECF3), Color(0xFFC1AFCF), Color(0xFF2E2633)),
    CoverPalette(Color(0xFF4E5E53), Color(0xFF313D35), Color(0xFFEEF2EC), Color(0xFFB1C7B6), Color(0xFF27312A)),
    CoverPalette(Color(0xFF6B3E3E), Color(0xFF482828), Color(0xFFF5EBEB), Color(0xFFD4A3A3), Color(0xFF3A1F1F)),
    CoverPalette(Color(0xFF46555E), Color(0xFF2C373E), Color(0xFFEDF1F4), Color(0xFFA2BAC7), Color(0xFF232C32))
)

/** 浅色主题宣纸 / 米白布纹色板（温润出版纸感，克制优雅） */
private val LightPaperCoverPalettes = listOf(
    CoverPalette(Color(0xFFF5F0E4), Color(0xFFEAE1CF), Color(0xFF2E2720), Color(0xFF8C5A3C), Color(0xFFDFD3BE)),
    CoverPalette(Color(0xFFECF1EE), Color(0xFFDCE5DF), Color(0xFF24332C), Color(0xFF476F5C), Color(0xFFCFDCD4)),
    CoverPalette(Color(0xFFEEF1F5), Color(0xFFDEE5EE), Color(0xFF222E3D), Color(0xFF4A6587), Color(0xFFD1DCE8)),
    CoverPalette(Color(0xFFF4ECEA), Color(0xFFE8DAD6), Color(0xFF382625), Color(0xFF94514C), Color(0xFFDFCCC7)),
    CoverPalette(Color(0xFFF1EEF5), Color(0xFFE3DDEA), Color(0xFF2F2838), Color(0xFF6B5982), Color(0xFFD6CEE0)),
    CoverPalette(Color(0xFFF3EFE6), Color(0xFFE6DEC9), Color(0xFF322B1E), Color(0xFF7D6740), Color(0xFFDACFB6)),
    CoverPalette(Color(0xFFEDF3F3), Color(0xFFDCE7E7), Color(0xFF203335), Color(0xFF3F7075), Color(0xFFCEDDDD)),
    CoverPalette(Color(0xFFF2EFEA), Color(0xFFE5DFD5), Color(0xFF2B2926), Color(0xFF6A6257), Color(0xFFD9D1C5))
)

/**
 * 缺省纸墨出版封面 4 大版式（按书名确定性分发）。
 */
enum class FallbackCoverLayout {
    /** 竖排古籍题签 */
    CLASSICAL_VERTICAL_LABEL,

    /** 腰封色带 */
    OBI_BAND,

    /** 现代居中衬线 */
    MODERN_CENTERED_SERIF,

    /** 首字水印 */
    MONOGRAM_WATERMARK
}

/**
 * 纯函数：根据书名确定性分发缺省出版封面版式。
 */
fun resolveFallbackCoverLayout(title: String): FallbackCoverLayout {
    val entries = FallbackCoverLayout.entries
    val hash = abs(title.trim().hashCode())
    return entries[hash % entries.size]
}

/**
 * 纯函数：按章节数平滑映射右侧纸页厚度（`2.5dp..4.5dp`）。
 */
fun computeBookPageThicknessDp(chapterCount: Int): Float {
    if (chapterCount <= 0) return 2.5f
    val normalized = (ln(chapterCount.toFloat() + 1f) / ln(1001f)).coerceIn(0f, 1f)
    return (2.5f + normalized * 2.0f).coerceIn(2.5f, 4.5f)
}

private val lowResCoverCache = ConcurrentHashMap<String, Boolean>()
private val localCoverStateCache = ConcurrentHashMap<String, CoverModelState>()

private data class CoverModelState(
    val model: Any? = null,
    val isLowResLocal: Boolean = false
)

/**
 * LuminaRead Apple Books 级精装书封组件：
 * - 零外突白纸条贴片，封面完整铺满 0.70 黄金书封比例；
 * - Apple Books 质感三件套：
 *   1) 柔和双层环境投影 + 贴底接触影，把书轻轻托离纸面；
 *   2) 封面内部 0.5dp 极淡通透内描边（亮 Black 7% / 暗 White 10%），专治白底书封融进背景；
 *   3) `showHardcover` 开启时，仅在封面最左侧内部压一条克制 1px 书脊折痕暗线 + 紧邻 1px 受光丝线；
 * - 即使用户开启 `smartCoverFraming`，也绝不缩成大相框，仅施以极克制 3% 中性画册微边铺满；
 * - 无封面时生成 4 版式高级出版缺省封面（浅色宣纸/米白布纹与暗夜典藏双色板，小图自动藏装饰）。
 */
@Composable
fun BookCoverView(
    title: String,
    author: String,
    coverPathOrUrl: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 8.dp,
    elevation: Dp = 3.dp,
    badge: String? = null,
    progress: Float = 0f,
    referer: String? = null,
    decodeWidthPx: Int = 320,
    decodeHeightPx: Int = 448,
    hardcoverDepth: Boolean = true,
    showPageEdgeThickness: Boolean = false,
    ambientTintColor: Color? = null,
    chapterCount: Int = 0
) {
    val context = LocalContext.current
    val config = LocalLuminaConfig.current
    val palette = LocalReaderPalette.current
    // 统一使用硬件等圆角 RRect（100% 走 Skia GPU 快路径，彻底消除 16 个 CPU SW Path Mask），精装书脊折痕由左侧高光压痕层表现
    val shape = remember(cornerRadius) { luminaShape(cornerRadius) }
    val resolvedRemote = remember(coverPathOrUrl, referer) {
        com.luminaread.app.core.source.CoverUrlResolver.resolve(coverPathOrUrl, referer)
    }
    val useHighBitDepth = decodeWidthPx >= 360
    val coverCrossfadeMs = if (config.eInkFastMode) 0 else 160
    val initialRemoteModel = remember(context, resolvedRemote, decodeWidthPx, decodeHeightPx, useHighBitDepth, coverCrossfadeMs) {
        if (resolvedRemote != null) {
            val headersBuilder = NetworkHeaders.Builder()
                .set("User-Agent", resolvedRemote.userAgent)
                .set("Accept", com.luminaread.app.core.source.CoverUrlResolver.DEFAULT_IMAGE_ACCEPT)
            if (!resolvedRemote.referer.isNullOrBlank()) {
                headersBuilder.set("Referer", resolvedRemote.referer)
            }
            resolvedRemote.extraHeaders.forEach { (k, v) -> headersBuilder.set(k, v) }
            ImageRequest.Builder(context)
                .data(resolvedRemote.url)
                .size(decodeWidthPx, decodeHeightPx)
                .precision(Precision.INEXACT)
                .allowRgb565(!useHighBitDepth)
                .crossfade(coverCrossfadeMs)
                .httpHeaders(headersBuilder.build())
                .build()
        } else {
            null
        }
    }
    val localCacheKey = remember(coverPathOrUrl, decodeWidthPx, useHighBitDepth) {
        coverPathOrUrl?.let { "$it#$decodeWidthPx#$useHighBitDepth" }
    }
    val initialLocalCached = remember(localCacheKey, resolvedRemote) {
        if (!localCacheKey.isNullOrBlank() && resolvedRemote == null) {
            localCoverStateCache[localCacheKey]
        } else {
            null
        }
    }
    val modelInfo by produceState(
        initialValue = initialLocalCached ?: CoverModelState(model = initialRemoteModel, isLowResLocal = false),
        key1 = coverPathOrUrl,
        key2 = referer,
        key3 = decodeWidthPx
    ) {
        if (coverPathOrUrl.isNullOrBlank()) {
            value = CoverModelState()
        } else if (resolvedRemote != null) {
            value = CoverModelState(model = initialRemoteModel, isLowResLocal = false)
        } else if (initialLocalCached != null) {
            value = initialLocalCached
        } else {
            val resolved = withContext(Dispatchers.IO) {
                val file = File(coverPathOrUrl)
                if (!file.exists()) {
                    CoverModelState()
                } else {
                    val cacheKey = "${file.absolutePath}_${file.lastModified()}_${decodeWidthPx}"
                    if (lowResCoverCache.size > 512) lowResCoverCache.clear()
                    val isLowRes = lowResCoverCache.getOrPut(cacheKey) {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        runCatching { BitmapFactory.decodeFile(file.absolutePath, bounds) }
                        bounds.outWidth in 1..279
                    }
                    val req = ImageRequest.Builder(context)
                        .data(file)
                        .size(decodeWidthPx, decodeHeightPx)
                        .precision(Precision.INEXACT)
                        .allowRgb565(!useHighBitDepth)
                        .crossfade(coverCrossfadeMs)
                        .memoryCacheKey(cacheKey)
                        .diskCacheKey(cacheKey)
                        .build()
                    CoverModelState(model = req, isLowResLocal = isLowRes).also { st ->
                        if (localCoverStateCache.size > 512) localCoverStateCache.clear()
                        localCacheKey?.let { localCoverStateCache[it] = st }
                    }
                }
            }
            value = resolved
        }
    }
    val model = modelInfo.model
    val isLowResLocal = modelInfo.isLowResLocal && config.smartCoverFraming && !config.eInkFastMode
    val effectiveElevation = if (config.eInkFastMode) 0.dp else elevation
    val showHardcover = hardcoverDepth && !config.eInkFastMode
    val showPageEdge = showPageEdgeThickness && !config.eInkFastMode
    val pageEdgeDp = remember(chapterCount) { computeBookPageThicknessDp(chapterCount).dp }
    val isDark = palette.isDark
    val progressHighlightColor = remember(palette.accent, palette.isDark) {
        lerp(palette.accent, Color.White, if (palette.isDark) 0.24f else 0.34f)
    }

    Box(
        modifier = modifier
            .aspectRatio(0.70f)
            .let { mod ->
                // 第 0 层（画廊模式专用）：低饱和封面主色自适应微光底影，赋予极简纯享墙浮空画册气质
                if (effectiveElevation > 0.dp && ambientTintColor != null) {
                    mod.drawWithCache {
                        val glowH = 12.dp.toPx()
                        val glowTop = size.height - 4.dp.toPx()
                        val glowInset = 4.dp.toPx()
                        val glowColor = ambientTintColor.copy(alpha = if (isDark) 0.34f else 0.24f)
                        val glowBrush = Brush.verticalGradient(
                            colors = listOf(glowColor, Color.Transparent),
                            startY = glowTop,
                            endY = glowTop + glowH
                        )
                        onDrawBehind {
                            drawRoundRect(
                                brush = glowBrush,
                                topLeft = Offset(glowInset, glowTop),
                                size = Size((size.width - glowInset * 2f).coerceAtLeast(4f), glowH),
                                cornerRadius = CornerRadius(glowH * 0.5f, glowH * 0.5f)
                            )
                        }
                    }
                } else {
                    mod
                }
            }
            .let { mod ->
                // 精装宫格 / 层板书柜专用：右侧淡暖宣纸页口厚边（随章节数 2.5~4.5dp 动态变化）
                if (showPageEdge) {
                    mod.drawWithCache {
                        val edgeW = pageEdgeDp.toPx()
                        val edgeTop = 2.dp.toPx()
                        val edgeBottom = size.height - 1.5.dp.toPx()
                        val edgeH = (edgeBottom - edgeTop).coerceAtLeast(6f)
                        val cr = cornerRadius.toPx().coerceAtMost(edgeW * 1.4f)
                        val paperBase = if (isDark) Color(0xFF4A4640) else Color(0xFFF3EEE3)
                        val paperDeep = if (isDark) Color(0xFF2B2824) else Color(0xFFD9D0C0)
                        val edgeBrush = Brush.horizontalGradient(
                            0.0f to paperDeep,
                            0.38f to paperBase,
                            0.82f to paperBase,
                            1.0f to paperDeep,
                            startX = size.width - edgeW,
                            endX = size.width + edgeW * 0.65f
                        )
                        val lineColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color(0xFF5D5346).copy(alpha = 0.14f)
                        onDrawBehind {
                            drawRoundRect(
                                brush = edgeBrush,
                                topLeft = Offset(size.width - edgeW * 0.65f, edgeTop),
                                size = Size(edgeW * 1.25f, edgeH),
                                cornerRadius = CornerRadius(cr, cr)
                            )
                            drawLine(
                                color = lineColor,
                                start = Offset(size.width + edgeW * 0.10f, edgeTop + 3.dp.toPx()),
                                end = Offset(size.width + edgeW * 0.10f, edgeBottom - 3.dp.toPx()),
                                strokeWidth = 0.7f
                            )
                            drawLine(
                                color = lineColor,
                                start = Offset(size.width + edgeW * 0.36f, edgeTop + 4.dp.toPx()),
                                end = Offset(size.width + edgeW * 0.36f, edgeBottom - 4.dp.toPx()),
                                strokeWidth = 0.7f
                            )
                        }
                    }
                } else {
                    mod
                }
            }
            .let { mod ->
                // 第 1 层影：柔和底部接触影，把书轻轻托离纸面（零外突白纸条）
                if (effectiveElevation > 0.dp) {
                    mod.drawWithCache {
                        val contactH = 5.5.dp.toPx()
                        val contactTop = size.height - 1.5.dp.toPx()
                        val insetX = 3.dp.toPx()
                        val contactBrush = Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = if (isDark) 0.32f else 0.11f),
                                Color.Black.copy(alpha = if (isDark) 0.11f else 0.035f),
                                Color.Transparent
                            ),
                            startY = contactTop,
                            endY = contactTop + contactH
                        )
                        onDrawBehind {
                            drawRoundRect(
                                brush = contactBrush,
                                topLeft = Offset(insetX, contactTop),
                                size = Size((size.width - insetX * 2f).coerceAtLeast(4f), contactH),
                                cornerRadius = CornerRadius(contactH * 0.5f, contactH * 0.5f)
                            )
                        }
                    }
                } else {
                    mod
                }
            }
            .let { mod ->
                // 第 2 层影：柔和广域环境投影
                if (effectiveElevation > 0.dp) {
                    mod.shadow(
                        elevation = effectiveElevation + if (showHardcover) 2.dp else 0.dp,
                        shape = shape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = if (isDark) 0.42f else 0.14f),
                        spotColor = Color.Black.copy(alpha = if (isDark) 0.48f else 0.18f)
                    )
                } else {
                    mod
                }
            }
            .clip(shape)
            .border(
                width = 0.5.dp,
                color = if (isDark) Color.White.copy(alpha = 0.12f) else Color(0xFF0F172A).copy(alpha = 0.08f),
                shape = shape
            )
    ) {
        when {
            model != null && isLowResLocal -> {
                // 即使用户手动开启 smartCoverFraming，也绝不缩进粉/褐大相框：仅留极克制 3% 中性画册微边铺满
                val galleryFrameBg = if (isDark) Color(0xFF23272E) else Color(0xFFF6F4EF)
                val innerShape = remember(cornerRadius) {
                    luminaShape((cornerRadius - 2.dp).coerceAtLeast(3.dp))
                }
                var coverLoaded by remember(model) { mutableStateOf(false) }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(galleryFrameBg)
                        .padding(3.dp)
                        .clip(innerShape)
                ) {
                    if (!coverLoaded) {
                        FallbackPaperCover(title = title, author = author, isDark = isDark)
                    }
                    AsyncImage(
                        model = model,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        onSuccess = { coverLoaded = true },
                        onError = { coverLoaded = false },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            model != null -> {
                var coverLoaded by remember(model) { mutableStateOf(false) }
                Box(modifier = Modifier.fillMaxSize()) {
                    if (!coverLoaded) {
                        FallbackPaperCover(title = title, author = author, isDark = isDark)
                    }
                    AsyncImage(
                        model = model,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        onSuccess = { coverLoaded = true },
                        onError = { coverLoaded = false },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            else -> FallbackPaperCover(title = title, author = author, isDark = isDark)
        }

        // Apple Books 极克制书脊折痕：仅在封面最左侧内部压 1px 暗折痕 + 紧邻 1px 受光丝线（完全融在封面内）
        if (showHardcover) {
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val creaseX = (size.width * 0.044f).coerceIn(2.5.dp.toPx(), 5.5.dp.toPx())
                        val spineShadowBrush = Brush.horizontalGradient(
                            0.0f to Color.Black.copy(alpha = if (isDark) 0.14f else 0.07f),
                            1.0f to Color.Transparent,
                            startX = 0f,
                            endX = creaseX
                        )
                        val creaseDark = Color.Black.copy(alpha = if (isDark) 0.28f else 0.16f)
                        val creaseLight = Color.White.copy(alpha = if (isDark) 0.14f else 0.28f)
                        onDrawBehind {
                            drawRect(
                                brush = spineShadowBrush,
                                topLeft = Offset.Zero,
                                size = Size(creaseX, size.height)
                            )
                            drawLine(
                                color = creaseDark,
                                start = Offset(creaseX, 0f),
                                end = Offset(creaseX, size.height),
                                strokeWidth = 1f
                            )
                            drawLine(
                                color = creaseLight,
                                start = Offset(creaseX + 1f, 0f),
                                end = Offset(creaseX + 1f, size.height),
                                strokeWidth = 1f
                            )
                        }
                    }
            )
        }

        // 0.5dp 极淡通透内描边（亮 Black 7% / 暗 White 10%），专治白底书封融进背景
        Box(
            modifier = Modifier
                .fillMaxSize()
                .border(
                    0.5.dp,
                    if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.07f),
                    shape
                )
        )

        if (!badge.isNullOrBlank()) {
            val badgeShape = remember { luminaShape(5.dp) }
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(5.dp)
                    .clip(badgeShape)
                    .background(Color.Black.copy(alpha = 0.52f))
                    .padding(horizontal = 5.dp, vertical = 1.5.dp)
            ) {
                Text(
                    text = badge,
                    color = Color.White,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // 底部贴合 2dp 细进度条（联动当前强调色）
        if (progress > 0.005f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(Color.Black.copy(alpha = 0.24f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .height(2.dp)
                        .background(progressHighlightColor.copy(alpha = 0.94f))
                )
            }
        }
    }
}

@Composable
private fun FallbackPaperCover(
    title: String,
    author: String,
    isDark: Boolean
) {
    val coverPalette = remember(title, isDark) {
        val list = if (isDark) DarkPaperCoverPalettes else LightPaperCoverPalettes
        list[abs(title.hashCode()) % list.size]
    }
    val layoutStyle = remember(title) { resolveFallbackCoverLayout(title) }
    val bgBrush = remember(coverPalette) {
        Brush.linearGradient(listOf(coverPalette.start, coverPalette.end))
    }
    val displayTitle = title.ifBlank { "未命名" }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBrush)
    ) {
        val widthDp = maxWidth
        val isMini = widthDp < 64.dp
        val scale = ((widthDp.value - 64f) / 76f).coerceIn(0f, 1f)
        val titleSizeSp = if (isMini) 9.5f else (11.5f + scale * 4.0f)
        val authorSizeSp = if (isMini) 7.5f else (8.5f + scale * 2.0f)
        val lrShape = remember { luminaShape(3.5.dp) }

        if (isMini) {
            // 小于 64dp 自动隐藏 "LR" 与装饰线，仅留干净居中的衬线书名
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 5.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = displayTitle,
                    color = coverPalette.ink,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = titleSizeSp.sp,
                    lineHeight = (titleSizeSp * 1.25f).sp,
                    style = TextStyle(lineBreak = LineBreak.Heading),
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            return@BoxWithConstraints
        }

        when (layoutStyle) {
            FallbackCoverLayout.CLASSICAL_VERTICAL_LABEL -> {
                // 版式 1：竖排古籍题签
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val spineX = size.width * 0.13f
                    drawLine(
                        color = coverPalette.accent.copy(alpha = 0.26f),
                        start = Offset(spineX, size.height * 0.06f),
                        end = Offset(spineX, size.height * 0.94f),
                        strokeWidth = 1.1f
                    )
                    // 古籍线装针脚微饰
                    for (i in 1..4) {
                        val y = size.height * (0.18f * i + 0.04f)
                        drawLine(
                            color = coverPalette.accent.copy(alpha = 0.24f),
                            start = Offset(0f, y),
                            end = Offset(spineX, y),
                            strokeWidth = 1.0f
                        )
                    }
                }
                val verticalChars = remember(displayTitle) {
                    displayTitle.take(7).toCharArray().joinToString("\n")
                }
                val verticalLabelShape = remember { luminaShape(3.dp) }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 12.dp, end = 12.dp)
                        .width((24f + scale * 12f).dp)
                        .clip(verticalLabelShape)
                        .background(
                            if (isDark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.56f)
                        )
                        .border(0.8.dp, coverPalette.accent.copy(alpha = 0.50f), verticalLabelShape)
                        .padding(vertical = 7.dp, horizontal = 3.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = verticalChars,
                        color = coverPalette.ink,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = (titleSizeSp * 0.88f).sp,
                        lineHeight = (titleSizeSp * 1.08f).sp,
                        textAlign = TextAlign.Center
                    )
                }
                if (author.isNotBlank()) {
                    Text(
                        text = author,
                        color = coverPalette.ink.copy(alpha = 0.68f),
                        fontFamily = FontFamily.Serif,
                        fontSize = authorSizeSp.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 16.dp, end = 12.dp, bottom = 12.dp)
                    )
                }
            }

            FallbackCoverLayout.OBI_BAND -> {
                // 版式 2：腰封色带
                Column(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.56f)
                            .padding(horizontal = 10.dp, vertical = 10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .border(0.75.dp, coverPalette.accent.copy(alpha = 0.48f), lrShape)
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = "LR",
                                color = coverPalette.accent,
                                fontSize = 7.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.8.sp
                            )
                        }
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawCircle(
                                color = coverPalette.accent.copy(alpha = 0.14f),
                                radius = size.minDimension * 0.34f,
                                center = Offset(size.width * 0.78f, size.height * 0.60f)
                            )
                        }
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.44f)
                            .background(coverPalette.band)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = displayTitle,
                            color = coverPalette.ink,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = titleSizeSp.sp,
                            lineHeight = (titleSizeSp * 1.28f).sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (author.isNotBlank()) {
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = author,
                                color = coverPalette.ink.copy(alpha = 0.70f),
                                fontSize = authorSizeSp.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            FallbackCoverLayout.MODERN_CENTERED_SERIF -> {
                // 版式 3：现代居中衬线（优雅对称出版框）
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val pad = size.width * 0.09f
                    drawRoundRect(
                        color = coverPalette.accent.copy(alpha = 0.30f),
                        topLeft = Offset(pad, pad),
                        size = Size(size.width - pad * 2f, size.height - pad * 2f),
                        cornerRadius = CornerRadius(4f, 4f),
                        style = Stroke(width = 1.0f)
                    )
                    drawLine(
                        color = coverPalette.accent.copy(alpha = 0.34f),
                        start = Offset(size.width * 0.34f, size.height * 0.24f),
                        end = Offset(size.width * 0.66f, size.height * 0.24f),
                        strokeWidth = 1.2f
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "LUMINA",
                        color = coverPalette.accent.copy(alpha = 0.85f),
                        fontSize = 7.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.6.sp
                    )
                    Text(
                        text = displayTitle,
                        color = coverPalette.ink,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = titleSizeSp.sp,
                        lineHeight = (titleSizeSp * 1.32f).sp,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (author.isNotBlank()) {
                        Text(
                            text = author,
                            color = coverPalette.ink.copy(alpha = 0.68f),
                            fontSize = authorSizeSp.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                }
            }

            FallbackCoverLayout.MONOGRAM_WATERMARK -> {
                // 版式 4：首字水印
                val initialChar = displayTitle.firstOrNull()?.toString().orEmpty()
                Box(modifier = Modifier.fillMaxSize()) {
                    if (initialChar.isNotBlank()) {
                        Text(
                            text = initialChar,
                            color = coverPalette.accent.copy(alpha = if (isDark) 0.13f else 0.16f),
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            fontSize = (46f + scale * 26f).sp,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 6.dp, bottom = 2.dp)
                        )
                    }
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawLine(
                            color = coverPalette.accent.copy(alpha = 0.34f),
                            start = Offset(size.width * 0.12f, size.height * 0.11f),
                            end = Offset(size.width * 0.88f, size.height * 0.11f),
                            strokeWidth = 1.3f
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            modifier = Modifier
                                .border(0.75.dp, coverPalette.accent.copy(alpha = 0.45f), lrShape)
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = "LR",
                                color = coverPalette.accent,
                                fontSize = 7.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.8.sp
                            )
                        }
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = displayTitle,
                                color = coverPalette.ink,
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = titleSizeSp.sp,
                                lineHeight = (titleSizeSp * 1.30f).sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (author.isNotBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = author,
                                    color = coverPalette.ink.copy(alpha = 0.72f),
                                    fontSize = authorSizeSp.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
