package com.luminaread.app.ui.components

import android.graphics.BitmapFactory
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.allowRgb565
import coil3.size.Precision
import com.luminaread.app.ui.glass.LocalLuminaConfig
import java.io.File
import kotlin.math.abs

private data class CoverPalette(
    val start: Color,
    val end: Color,
    val ink: Color,
    val accent: Color
)

private val PaperCoverPalettes = listOf(
    CoverPalette(Color(0xFF42544D), Color(0xFF2B3833), Color(0xFFF0EDE5), Color(0xFFA7BFA8)),
    CoverPalette(Color(0xFF684C3D), Color(0xFF463228), Color(0xFFF4EDE2), Color(0xFFD5B191)),
    CoverPalette(Color(0xFF3E4C63), Color(0xFF273142), Color(0xFFECEFF4), Color(0xFF9FB4D1)),
    CoverPalette(Color(0xFF6D5847), Color(0xFF4B3B2E), Color(0xFFF5EFE3), Color(0xFFD4BE9E)),
    CoverPalette(Color(0xFF564B5E), Color(0xFF39303F), Color(0xFFF0ECF3), Color(0xFFC1AFCF)),
    CoverPalette(Color(0xFF4E5E53), Color(0xFF313D35), Color(0xFFEEF2EC), Color(0xFFB1C7B6)),
    CoverPalette(Color(0xFF6B3E3E), Color(0xFF482828), Color(0xFFF5EBEB), Color(0xFFD4A3A3)),
    CoverPalette(Color(0xFF46555E), Color(0xFF2C373E), Color(0xFFEDF1F4), Color(0xFFA2BAC7))
)

/**
 * LuminaRead 精致书封组件：
 * - 真实封面走 Coil 异步渲染；
 * - 智慧低清封面拯救：本地图宽 < 280px 且开启 smartCoverFraming 时，采用放大模糊氛围底 + 居中清晰圆角相框；
 * - 无封面时生成东方低饱和纸墨排版书封（极简 LR 印记）。
 */
private val COVER_SPINE_SHEEN_BRUSH = Brush.horizontalGradient(
    0f to Color.Black.copy(alpha = 0.16f),
    0.06f to Color.White.copy(alpha = 0.08f),
    0.12f to Color.Transparent,
    1f to Color.Black.copy(alpha = 0.04f)
)

private val lowResCoverCache = ConcurrentHashMap<String, Boolean>()
private val localCoverStateCache = ConcurrentHashMap<String, CoverModelState>()

private data class CoverModelState(
    val model: Any? = null,
    val isLowResLocal: Boolean = false
)

@Composable
fun BookCoverView(
    title: String,
    author: String,
    coverPathOrUrl: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 9.dp,
    elevation: Dp = 3.dp,
    badge: String? = null,
    progress: Float = 0f,
    referer: String? = null,
    decodeWidthPx: Int = 320,
    decodeHeightPx: Int = 448
) {
    val context = LocalContext.current
    val config = LocalLuminaConfig.current
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val resolvedRemote = remember(coverPathOrUrl, referer) {
        com.luminaread.app.core.source.CoverUrlResolver.resolve(coverPathOrUrl, referer)
    }
    val initialRemoteModel = remember(context, resolvedRemote, decodeWidthPx, decodeHeightPx) {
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
                .allowRgb565(true)
                .httpHeaders(headersBuilder.build())
                .build()
        } else {
            null
        }
    }
    val initialLocalCached = remember(coverPathOrUrl, resolvedRemote) {
        if (!coverPathOrUrl.isNullOrBlank() && resolvedRemote == null) {
            localCoverStateCache[coverPathOrUrl]
        } else {
            null
        }
    }
    val modelInfo by produceState(
        initialValue = initialLocalCached ?: CoverModelState(model = initialRemoteModel, isLowResLocal = false),
        key1 = coverPathOrUrl,
        key2 = referer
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
                    val cacheKey = "${file.absolutePath}_${file.lastModified()}"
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
                        .allowRgb565(true)
                        .memoryCacheKey(cacheKey)
                        .diskCacheKey(cacheKey)
                        .build()
                    CoverModelState(model = req, isLowResLocal = isLowRes).also { st ->
                        if (localCoverStateCache.size > 512) localCoverStateCache.clear()
                        localCoverStateCache[coverPathOrUrl] = st
                    }
                }
            }
            value = resolved
        }
    }
    val model = modelInfo.model
    val isLowResLocal = modelInfo.isLowResLocal && config.smartCoverFraming && !config.eInkFastMode
    val effectiveElevation = if (config.eInkFastMode) 0.dp else elevation

    Box(
        modifier = modifier
            .aspectRatio(0.70f)
            .let { mod -> if (effectiveElevation > 0.dp) mod.shadow(elevation = effectiveElevation, shape = shape, clip = false) else mod }
            .clip(shape)
    ) {
        when {
            model != null && isLowResLocal -> {
                // 智慧低清封面相框：模糊放大氛围底 + 居中精致圆角原图
                Box(modifier = Modifier.fillMaxSize()) {
                    val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Modifier.blur(18.dp, edgeTreatment = BlurredEdgeTreatment.Rectangle)
                    } else {
                        Modifier
                    }
                    AsyncImage(
                        model = model,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(blurMod)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.22f))
                    )
                    AsyncImage(
                        model = model,
                        contentDescription = title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(10.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .border(0.75.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                    )
                }
            }

            model != null -> {
                var coverLoaded by remember(model) { mutableStateOf(false) }
                Box(modifier = Modifier.fillMaxSize()) {
                    if (!coverLoaded) {
                        FallbackPaperCover(title = title, author = author)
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

            else -> FallbackPaperCover(title = title, author = author)
        }

        // 书脊微阴影质感（复用文件级静态 Brush，滚动零分配）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(COVER_SPINE_SHEEN_BRUSH)
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .border(0.5.dp, Color.White.copy(alpha = 0.22f), shape)
        )

        if (!badge.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(5.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color.Black.copy(alpha = 0.54f))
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

        // 底部贴合 2dp 细进度条
        if (progress > 0.005f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(Color.Black.copy(alpha = 0.28f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .height(2.dp)
                        .background(Color.White.copy(alpha = 0.90f))
                )
            }
        }
    }
}

@Composable
private fun FallbackPaperCover(
    title: String,
    author: String
) {
    val palette = remember(title) {
        PaperCoverPalettes[abs(title.hashCode()) % PaperCoverPalettes.size]
    }
    val bgBrush = remember(palette) {
        Brush.linearGradient(listOf(palette.start, palette.end))
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBrush)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawLine(
                color = palette.accent.copy(alpha = 0.25f),
                start = Offset(size.width * 0.14f, size.height * 0.09f),
                end = Offset(size.width * 0.86f, size.height * 0.09f),
                strokeWidth = 1.5f
            )
            drawLine(
                color = palette.accent.copy(alpha = 0.22f),
                start = Offset(size.width * 0.14f, size.height * 0.90f),
                end = Offset(size.width * 0.86f, size.height * 0.90f),
                strokeWidth = 1.5f
            )
            drawCircle(
                color = palette.accent.copy(alpha = 0.09f),
                radius = size.minDimension * 0.36f,
                center = Offset(size.width * 0.82f, size.height * 0.82f)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .border(0.75.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.5.dp)
            ) {
                Text(
                    text = "LR",
                    color = palette.accent,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp
                )
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = title.ifBlank { "未命名" },
                    color = palette.ink,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                if (author.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = author,
                        color = palette.ink.copy(alpha = 0.72f),
                        fontSize = 9.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
