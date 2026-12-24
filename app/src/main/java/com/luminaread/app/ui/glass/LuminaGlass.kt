package com.luminaread.app.ui.glass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import kotlinx.coroutines.launch
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.DpOffset
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import com.luminaread.app.data.prefs.CornerRadiusStyle
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.MotionStyle
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 四层真·液态玻璃架构（LuminaRead v0.4.0）：
 * - API 33+ 且 `LIQUID_BLUR && glassLensEnabled && backdrop != null` 时，`CHROME / SHEET / PILL`
 *   执行 **AGSL 光学管线：`vibrancy()` → `blur()` → `lens()` + `Highlight.Default` 菲涅尔亮边**；
 * - 其余环境优雅回退 `Haze` / 轻磨砂 / 纯净纸面；
 * - `CARD` 保持轻量半透高质感磨砂，确保 120Hz 滚动丝滑零掉帧。
 */
enum class GlassTier {
    CHROME,
    SHEET,
    CARD,
    PILL
}

/**
 * 零抖动阅读器静态页快照 AGSL Backdrop：
 * - 直接复刻 PageTurnCanvas 已渲染好的当前页 Bitmap 到玻璃组件对应屏幕坐标，
 * - 底层正文画布永远无需挂载/卸载 `Modifier.layerBackdrop`，彻底根治拉起/收起菜单时的 1px 亚像素抖动与 FBO 切换闪烁，
 * - 同时 100% 保留真·AGSL 实时高斯模糊与镜面高光的液态玻璃质感！
 */
class PageSnapshotBackdrop(
    private val bitmapProvider: () -> Bitmap?,
    private val versionProvider: () -> Int,
    private val originProvider: () -> Offset,
    private val fallbackColorProvider: () -> Color,
    private val warmthOverlayProvider: () -> Color = { Color.Transparent }
) : Backdrop {
    override val isCoordinatesDependent: Boolean = true

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit)?
    ) {
        // 读取版本号建立 Snapshot 观察关系，保证切换主题/纸纹/翻页时玻璃底板同帧刷新
        @Suppress("UNUSED_VARIABLE")
        val ver = versionProvider()
        drawRect(fallbackColorProvider())
        val bmp = bitmapProvider()
        if (bmp != null && !bmp.isRecycled && coordinates != null && coordinates.isAttached) {
            val myPos = coordinates.positionInWindow()
            val origin = originProvider()
            withTransform({
                translate(left = origin.x - myPos.x, top = origin.y - myPos.y)
            }) {
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawBitmap(bmp, 0f, 0f, null)
                }
            }
        }
        val warmth = warmthOverlayProvider()
        if (warmth.alpha > 0.001f) {
            drawRect(warmth)
        }
    }
}

val LocalLuminaBackdrop = staticCompositionLocalOf<Backdrop?> { null }
val LocalLuminaHazeState = staticCompositionLocalOf<HazeState?> { null }
val LocalLuminaConfig = staticCompositionLocalOf { ReaderConfig() }
/**
 * 当覆盖在黑白高对比正文上方（如阅读器菜单）时启用：
 * 保留 AGSL 实时背景模糊与苹果级镜面高光，屏蔽会在黑白文字上引发强调色水波/频闪抖动的 `vibrancy` 与 `lens` 折射。
 */
val LocalGlassPureFrostMode = staticCompositionLocalOf { false }

fun glassCornerRadius(tier: GlassTier, style: CornerRadiusStyle): Dp {
    return when (style) {
        CornerRadiusStyle.SOFT -> when (tier) {
            GlassTier.CHROME -> 28.dp
            GlassTier.SHEET -> 26.dp
            GlassTier.CARD -> 18.dp
            GlassTier.PILL -> 999.dp
        }
        CornerRadiusStyle.STANDARD -> when (tier) {
            GlassTier.CHROME -> 18.dp
            GlassTier.SHEET -> 18.dp
            GlassTier.CARD -> 12.dp
            GlassTier.PILL -> 999.dp
        }
        CornerRadiusStyle.SHARP -> when (tier) {
            GlassTier.CHROME -> 12.dp
            GlassTier.SHEET -> 12.dp
            GlassTier.CARD -> 8.dp
            GlassTier.PILL -> 10.dp
        }
    }
}

fun cardCornerDp(style: CornerRadiusStyle): Dp = glassCornerRadius(GlassTier.CARD, style)

fun agslLiquidGlassAvailable(backdrop: Backdrop?, config: ReaderConfig): Boolean =
    !config.eInkFastMode &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        backdrop != null &&
        config.glassMode == GlassMode.LIQUID_BLUR

/**
 * 全应用共享背景氛围底板（高色温层次光晕 + 斜向柔光，给玻璃提供真正可折射的丰富色彩）。
 */
@Composable
fun LuminaBackdrop(
    modifier: Modifier = Modifier,
    config: ReaderConfig = LocalLuminaConfig.current,
    content: @Composable BoxScope.() -> Unit = {}
) {
    val context = LocalContext.current
    val palette = LocalReaderPalette.current
    var wallpaperBitmap by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(config.appWallpaperUri) {
        val uri = config.appWallpaperUri
        wallpaperBitmap = if (uri.isNullOrBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) { decodeSampledWallpaper(context, uri) }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        val diagStart = if (palette.isDark) {
            palette.surface.copy(alpha = 0.45f)
        } else {
            Color.White.copy(alpha = 0.42f)
        }
        val diagEnd = if (palette.isDark) {
            Color.Black.copy(alpha = 0.30f)
        } else {
            palette.surfaceVariant.copy(alpha = 0.56f)
        }
        val diagBrush = remember(diagStart, diagEnd) {
            Brush.linearGradient(
                0f to diagStart,
                0.48f to Color.Transparent,
                1f to diagEnd
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(diagBrush)
        )

        if (config.ambientGlowEnabled && config.ambientGlowStrength > 0.01f) {
            val s = config.ambientGlowStrength.coerceIn(0f, 1f)
            // 拉开真实可见跨度：0% 接近无光晕，100% 氛围光晕层次清晰
            val mainAlpha = if (palette.isDark) 0.06f + 0.52f * s else 0.04f + 0.48f * s
            val subAlpha = if (palette.isDark) 0.05f + 0.44f * s else 0.03f + 0.40f * s
            val accentGlow = palette.accentGlowColor
            val secondaryGlow = palette.secondaryGlowColor
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val rTop = size.maxDimension * 0.60f
                        val topCenter = Offset(size.width * 0.88f, size.height * 0.09f)
                        val topBrush = Brush.radialGradient(
                            colors = listOf(
                                accentGlow.copy(alpha = mainAlpha),
                                accentGlow.copy(alpha = mainAlpha * 0.36f),
                                Color.Transparent
                            ),
                            center = topCenter,
                            radius = rTop
                        )
                        val rBottom = size.maxDimension * 0.58f
                        val bottomCenter = Offset(size.width * 0.10f, size.height * 0.88f)
                        val bottomBrush = Brush.radialGradient(
                            colors = listOf(
                                secondaryGlow.copy(alpha = subAlpha),
                                secondaryGlow.copy(alpha = subAlpha * 0.34f),
                                Color.Transparent
                            ),
                            center = bottomCenter,
                            radius = rBottom
                        )
                        onDrawBehind {
                            drawCircle(brush = topBrush, radius = rTop, center = topCenter)
                            drawCircle(brush = bottomBrush, radius = rBottom, center = bottomCenter)
                        }
                    }
            )
        }

        val bmp = wallpaperBitmap
        if (bmp != null) {
            val imageBitmap = remember(bmp) { bmp.asImageBitmap() }
            val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && config.appWallpaperBlurDp > 0.5f) {
                Modifier.blur(config.appWallpaperBlurDp.dp, edgeTreatment = BlurredEdgeTreatment.Rectangle)
            } else {
                Modifier
            }
            Image(
                bitmap = imageBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = if (palette.isDark) 0.38f else 0.34f,
                modifier = Modifier
                    .fillMaxSize()
                    .then(blurModifier)
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.background.copy(alpha = if (palette.isDark) 0.36f else 0.30f))
            )
        }

        content()
    }
}

/**
 * 统一真·AGSL 折射透镜液态玻璃容器。
 * - 当 `tintOverride != null && tintOverride.alpha < 0.99f` 时，严格保留其自身颜色与透明度绝不覆写！
 */
@OptIn(dev.chrisbanes.haze.ExperimentalHazeApi::class)
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    tier: GlassTier = GlassTier.CARD,
    shape: Shape? = null,
    backdrop: Backdrop? = LocalLuminaBackdrop.current,
    hazeState: HazeState? = LocalLuminaHazeState.current,
    config: ReaderConfig = LocalLuminaConfig.current,
    tintOverride: Color? = null,
    baseColorOverride: Color? = null,
    borderColorOverride: Color? = null,
    elevation: Dp? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalReaderPalette.current
    val cornerRadius = glassCornerRadius(tier, config.cornerRadiusStyle)
    val effectiveShape = shape ?: remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val baseOpacity = config.glassOpacity.coerceIn(0.18f, 0.90f)

    // 真实宽动态范围光学映射（18%..90% -> 清透水晶到柔润磨砂），确保滑动不透明度与模糊半径各自独立、连续可见
    val t = ((baseOpacity - 0.18f) / 0.72f).coerceIn(0f, 1f)
    val rawAlpha = when (config.glassMode) {
        GlassMode.PURE_PAPER -> 1f
        GlassMode.FROSTED_LITE -> when (tier) {
            GlassTier.CHROME -> 0.44f + 0.50f * t
            GlassTier.SHEET -> 0.52f + 0.44f * t
            GlassTier.CARD -> 0.48f + 0.46f * t
            GlassTier.PILL -> 0.50f + 0.44f * t
        }
        GlassMode.LIQUID_BLUR -> when (tier) {
            GlassTier.CHROME -> (if (palette.isDark) 0.18f else 0.16f) + 0.72f * t
            GlassTier.SHEET -> (if (palette.isDark) 0.24f else 0.22f) + 0.68f * t
            GlassTier.CARD -> (if (palette.isDark) 0.30f else 0.28f) + 0.64f * t
            GlassTier.PILL -> (if (palette.isDark) 0.22f else 0.20f) + 0.68f * t
        }
    }
    // 温和防重影底线：仅在极低模糊（< 10dp）且极低不透明度时轻度抬底（至多 +0.16），绝不吞掉不透明度与低模糊滑块变化
    val computedAlpha = if (config.glassMode == GlassMode.LIQUID_BLUR && tier != GlassTier.CARD && config.glassBlurDp < 10f) {
        val lowBlurRatio = ((10f - config.glassBlurDp) / 6f).coerceIn(0f, 1f)
        val gentleFloor = (if (tier == GlassTier.PILL) 0.32f else 0.26f) + 0.16f * lowBlurRatio
        maxOf(rawAlpha, gentleFloor).coerceIn(0.16f, 0.96f)
    } else {
        rawAlpha.coerceIn(0.16f, 1f)
    }

    val hasExplicitTranslucentTint = tintOverride != null && tintOverride.alpha < 0.99f
    val isSolidTint = tintOverride != null && tintOverride.alpha >= 0.99f
    val baseFillColor = baseColorOverride ?: palette.surface
    val surfaceColor = when {
        hasExplicitTranslucentTint -> tintOverride
        isSolidTint -> tintOverride
        else -> baseFillColor.copy(alpha = computedAlpha)
    }

    val useAgslLens = !isSolidTint &&
        tier != GlassTier.CARD &&
        agslLiquidGlassAvailable(backdrop, config)

    val useHazeFallback = !useAgslLens &&
        tintOverride == null &&
        config.glassMode == GlassMode.LIQUID_BLUR &&
        (tier == GlassTier.CHROME || tier == GlassTier.SHEET) &&
        hazeState != null

    // 安全可读性兜底：当既无 AGSL 真模糊也无 Haze 模糊时，不能使用给真模糊准备的低 alpha（0.20~0.40）裸奔，
    // 否则会像透明空心框一样与底层文字叠字；自动抬升为温润高可读柔雾底色，保留质感同时 0 叠字。
    val effectiveNoBlurAlpha = when (tier) {
        GlassTier.CHROME -> maxOf(computedAlpha, if (palette.isDark) 0.90f else 0.92f)
        GlassTier.SHEET -> maxOf(computedAlpha, if (palette.isDark) 0.92f else 0.94f)
        GlassTier.PILL -> maxOf(computedAlpha, if (palette.isDark) 0.86f else 0.90f)
        GlassTier.CARD -> maxOf(computedAlpha, if (palette.isDark) 0.72f else 0.80f)
    }.coerceIn(0.16f, 1f)

    val resolvedFallbackSurfaceColor = when {
        hasExplicitTranslucentTint -> tintOverride
        isSolidTint -> tintOverride
        useHazeFallback -> surfaceColor
        else -> baseFillColor.copy(alpha = effectiveNoBlurAlpha)
    }

    val outerBorder = borderColorOverride ?: remember(config.glassMode, palette.isDark, palette.divider, tier) {
        when {
            config.glassMode == GlassMode.PURE_PAPER -> palette.divider
            palette.isDark -> Color.White.copy(alpha = if (tier == GlassTier.CHROME || tier == GlassTier.SHEET) 0.18f else 0.10f)
            else -> Color.White.copy(alpha = 0.60f)
        }
    }

    val shadowColor = remember(palette.isDark) {
        if (palette.isDark) Color.Black.copy(alpha = 0.34f)
        else Color(0xFF1F2328).copy(alpha = 0.09f)
    }

    if (useAgslLens && backdrop != null) {
        val pureFrostOnText = LocalGlassPureFrostMode.current
        val blurRadius = config.glassBlurDp.coerceIn(4f, 32f).dp
        val strength = config.glassLensStrength.coerceIn(0.25f, 1.60f)
        val lensOn = config.glassLensEnabled && !pureFrostOnText
        val refractHeight = (if (tier == GlassTier.SHEET) 16f else 14f) * strength
        val refractAmount = (if (tier == GlassTier.SHEET) 28f else 26f) * strength
        val glassShadowRadius = elevation ?: if (tier == GlassTier.SHEET) 16.dp else 12.dp
        val crystalFactor = (1f - t).coerceIn(0f, 1f)
        val sheenTopAlpha = if (palette.isDark) {
            (0.06f + 0.08f * crystalFactor + (if (lensOn) 0.05f * (strength / 1.6f) else 0f)).coerceIn(0.04f, 0.20f)
        } else {
            (0.14f + 0.16f * crystalFactor + (if (lensOn) 0.10f * (strength / 1.6f) else 0f)).coerceIn(0.10f, 0.42f)
        }
        val sheenBrush = remember(palette.isDark, sheenTopAlpha) {
            Brush.linearGradient(
                0f to Color.White.copy(alpha = sheenTopAlpha),
                0.42f to Color.Transparent,
                1f to Color.White.copy(alpha = sheenTopAlpha * 0.24f)
            )
        }

        Box(
            modifier = modifier
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { effectiveShape },
                    effects = {
                        if (!pureFrostOnText) {
                            vibrancy()
                        }
                        blur(blurRadius.toPx())
                        if (lensOn && size.minDimension > 2f) {
                            val clampedH = minOf(refractHeight.dp.toPx(), size.minDimension * 0.46f)
                            val clampedA = minOf(refractAmount.dp.toPx(), size.minDimension * 0.72f)
                            lens(clampedH, clampedA)
                        }
                    },
                    highlight = { if (lensOn) Highlight.Default else null },
                    shadow = {
                        if (glassShadowRadius > 0.dp) {
                            Shadow(radius = glassShadowRadius, color = shadowColor)
                        } else {
                            null
                        }
                    },
                    onDrawSurface = {
                        drawRect(surfaceColor)
                        if (tintOverride == null) {
                            drawRect(sheenBrush)
                        }
                    }
                )
                .then(
                    if (borderColorOverride != null) {
                        Modifier.border(0.75.dp, borderColorOverride, effectiveShape)
                    } else if (!lensOn) {
                        Modifier.border(0.5.dp, outerBorder, effectiveShape)
                    } else {
                        Modifier
                    }
                )
        ) {
            // 嵌套玻璃护栏：屏蔽祖先 backdrop/hazeState，防止内部嵌套 GlassPill/GlassSegmentedControl 套娃或成环
            CompositionLocalProvider(
                LocalLuminaBackdrop provides null,
                LocalLuminaHazeState provides null
            ) {
                content()
            }
        }
        return
    }

    val resolvedElevation = elevation ?: when (config.glassMode) {
        GlassMode.PURE_PAPER -> if (tier == GlassTier.SHEET) 6.dp else 1.dp
        else -> when (tier) {
            GlassTier.CHROME -> if (palette.isDark) 10.dp else 8.dp
            GlassTier.SHEET -> 14.dp
            GlassTier.CARD -> if (palette.isDark) 2.dp else 3.dp
            GlassTier.PILL -> 0.dp
        }
    }

    val fillModifier = if (useHazeFallback) {
        val style = remember(palette.surface, computedAlpha, config.glassBlurDp) {
            HazeStyle(
                backgroundColor = palette.surface.copy(alpha = 0.90f),
                tint = HazeTint(palette.surface.copy(alpha = computedAlpha)),
                blurRadius = config.glassBlurDp.coerceIn(6f, 32f).dp,
                noiseFactor = 0.04f
            )
        }
        Modifier.hazeEffect(state = requireNotNull(hazeState), style = style) {
            inputScale = HazeInputScale.Auto
            blurredEdgeTreatment = BlurredEdgeTreatment(effectiveShape)
        }
    } else {
        Modifier.background(resolvedFallbackSurfaceColor, effectiveShape)
    }

    val fallbackSheenBrush = remember(palette.isDark) {
        val sheenAlpha = if (palette.isDark) 0.08f else 0.22f
        Brush.linearGradient(
            0f to Color.White.copy(alpha = sheenAlpha),
            0.38f to Color.Transparent,
            1f to Color.White.copy(alpha = sheenAlpha * 0.18f)
        )
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = resolvedElevation,
                shape = effectiveShape,
                ambientColor = shadowColor,
                spotColor = shadowColor,
                clip = false
            )
            .clip(effectiveShape)
            .then(fillModifier)
            .border(0.5.dp, outerBorder, effectiveShape)
            .drawWithContent {
                drawContent()
                if (config.glassMode != GlassMode.PURE_PAPER && tintOverride == null) {
                    val topRimAlpha = if (palette.isDark) {
                        if (tier == GlassTier.CHROME || tier == GlassTier.SHEET) 0.22f else 0.12f
                    } else {
                        if (tier == GlassTier.CHROME || tier == GlassTier.SHEET) 0.72f else 0.48f
                    }
                    drawLine(
                        color = Color.White.copy(alpha = topRimAlpha),
                        start = Offset(0f, 1.2f),
                        end = Offset(size.width, 1.2f),
                        strokeWidth = 1.6f
                    )
                    drawRect(brush = fallbackSheenBrush)
                }
            },
    ) {
        if (useHazeFallback || tier == GlassTier.CHROME || tier == GlassTier.SHEET) {
            CompositionLocalProvider(
                LocalLuminaBackdrop provides null,
                LocalLuminaHazeState provides null
            ) {
                content()
            }
        } else {
            content()
        }
    }
}

/**
 * 极简高对比玻璃胶囊：
 * 选中态先将强调色与主题纸面融合为淡雅基准色（baseColorOverride），再严格遵守当前玻璃模式与低模糊防透字遮罩：
 * - 纯纸面下为 100% 不透明淡染纸底，彻底消除透出底层正文的叠字现象；
 * - 液态玻璃 / 轻磨砂下保持优雅通透与文字清晰可读。
 */
@Composable
fun GlassPill(
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = LocalLuminaBackdrop.current,
    config: ReaderConfig = LocalLuminaConfig.current,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalReaderPalette.current
    val shape = RoundedCornerShape(glassCornerRadius(GlassTier.PILL, config.cornerRadiusStyle))
    val selectedBase = remember(palette.surface, palette.accent, palette.isDark) {
        lerp(palette.surface, palette.accent, if (palette.isDark) 0.24f else 0.15f)
    }
    GlassSurface(
        modifier = modifier,
        tier = GlassTier.PILL,
        shape = shape,
        backdrop = backdrop,
        config = config,
        baseColorOverride = if (selected) selectedBase else null,
        borderColorOverride = if (selected) palette.accent.copy(alpha = 0.58f) else null,
        elevation = 0.dp,
        content = content
    )
}

/**
 * 带物理弹簧滑动高亮滑块的真·液态玻璃分段选择器。
 */
@Composable
fun <T> GlassSegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp
) {
    if (options.isEmpty()) return
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val selectedIndex = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    val outerCorner = remember(config.cornerRadiusStyle) { glassCornerRadius(GlassTier.PILL, config.cornerRadiusStyle) }
    val outerShape = remember(outerCorner) { RoundedCornerShape(outerCorner) }
    val innerShape = remember(outerCorner) { RoundedCornerShape((outerCorner - 3.dp).coerceAtLeast(7.dp)) }

    GlassSurface(
        tier = GlassTier.PILL,
        shape = outerShape,
        elevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp)
        ) {
            val segmentWidth = maxWidth / options.size
            val offsetXState = animateDpAsState(
                targetValue = segmentWidth * selectedIndex,
                animationSpec = LuminaMotion.detentSpring(config),
                label = "glass_seg_slide"
            )
            val specularBrush = remember(palette.isDark) {
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = if (palette.isDark) 0.24f else 0.34f),
                    0.45f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.08f)
                )
            }

            val isPureDarkAccent = !palette.isDark &&
                (palette.accent.red * 0.299f + palette.accent.green * 0.587f + palette.accent.blue * 0.114f) < 0.28f
            val indicatorFill = when {
                isPureDarkAccent -> Color.White.copy(alpha = 0.94f)
                palette.isDark -> lerp(palette.surface, palette.accent, 0.34f).copy(alpha = 0.92f)
                else -> palette.accent.copy(alpha = 0.92f)
            }
            val indicatorBorder = when {
                isPureDarkAccent -> palette.divider.copy(alpha = 0.75f)
                palette.isDark -> Color.White.copy(alpha = 0.22f)
                else -> Color.White.copy(alpha = 0.36f)
            }
            val selectedTextColor = when {
                isPureDarkAccent -> palette.textPrimary
                palette.isDark -> Color.White
                else -> ReaderThemes.contrastTextOn(palette.accent)
            }

            Box(
                modifier = Modifier
                    .offset { IntOffset(offsetXState.value.roundToPx(), 0) }
                    .width(segmentWidth)
                    .fillMaxHeight()
                    .shadow(
                        elevation = if (isPureDarkAccent) 3.dp else 1.5.dp,
                        shape = innerShape,
                        ambientColor = Color.Black.copy(alpha = 0.12f),
                        spotColor = Color.Black.copy(alpha = 0.14f)
                    )
                    .clip(innerShape)
                    .background(indicatorFill)
                    .background(specularBrush)
                    .border(0.6.dp, indicatorBorder, innerShape)
            )

            Row(modifier = Modifier.fillMaxSize()) {
                options.forEach { (value, label) ->
                    val isSelected = value == selected
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) selectedTextColor else palette.textSecondary,
                        animationSpec = tween(LuminaMotion.durationMs(140, config), easing = LuminaMotion.StandardEasing),
                        label = "seg_text_color"
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(innerShape)
                            .luminaPressable(pressedScale = 0.96f) { onSelect(value) }
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = if (options.size >= 4) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = textColor,
                            softWrap = false,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * 不定宽可滚动 Q 弹液态滑块标签条（纯 Box 伸缩滑行，内部严禁嵌套 GlassSurface 防止套娃/成环）。
 */
@Composable
fun <T> GlassSlidingPillRow(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    itemHorizontalPadding: Dp = 13.dp,
    itemVerticalPadding: Dp = 7.dp,
    itemSpacing: Dp = 6.dp
) {
    if (options.isEmpty()) return
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val density = LocalDensity.current
    val scrollState = rememberScrollState()
    val canScrollStart by remember(scrollState) { derivedStateOf { scrollState.value > 2 } }
    val canScrollEnd by remember(scrollState) {
        derivedStateOf { scrollState.maxValue > 0 && scrollState.value < scrollState.maxValue - 2 }
    }
    val pillShape = remember(config.cornerRadiusStyle) {
        RoundedCornerShape(glassCornerRadius(GlassTier.PILL, config.cornerRadiusStyle))
    }

    val itemBounds = remember { mutableStateMapOf<Int, Pair<Dp, Dp>>() } // index -> (xDp, widthDp)
    var rowHeightDp by remember { mutableStateOf(0.dp) }
    val rawSelectedIdx = options.indexOfFirst { it.first == selected }
    val targetBounds = if (rawSelectedIdx >= 0) itemBounds[rawSelectedIdx] else null

    val springSpec = LuminaMotion.detentSpring<Dp>(config)
    val animXState = animateDpAsState(
        targetValue = targetBounds?.first ?: 0.dp,
        animationSpec = springSpec,
        label = "sliding_pill_x"
    )
    val animWState = animateDpAsState(
        targetValue = targetBounds?.second ?: 0.dp,
        animationSpec = springSpec,
        label = "sliding_pill_w"
    )
    val pillSheenBrush = remember(palette.isDark) {
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (palette.isDark) 0.14f else 0.34f),
            0.55f to Color.Transparent
        )
    }

    val edgeFadeModifier = if (canScrollStart || canScrollEnd) {
        val fadeWidthPx = with(density) { 18.dp.toPx() }
        Modifier
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithContent {
                drawContent()
                val w = size.width
                if (w > 4f) {
                    val startFrac = if (canScrollStart) (fadeWidthPx / w).coerceIn(0.02f, 0.25f) else 0f
                    val endFrac = if (canScrollEnd) (1f - fadeWidthPx / w).coerceIn(0.75f, 0.98f) else 1f
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0f to if (canScrollStart) Color.Transparent else Color.Black,
                            startFrac to Color.Black,
                            endFrac to Color.Black,
                            1f to if (canScrollEnd) Color.Transparent else Color.Black
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
            }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .then(edgeFadeModifier)
            .horizontalScroll(scrollState)
    ) {
        Box(modifier = Modifier.padding(vertical = 2.dp)) {
            if (targetBounds != null && animWState.value > 0.dp) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset(animXState.value.roundToPx(), 0) }
                        .width(animWState.value)
                        .height(if (rowHeightDp > 0.dp) rowHeightDp else (itemVerticalPadding * 2) + 18.dp)
                        .clip(pillShape)
                        .background(palette.accent.copy(alpha = 0.16f))
                        .background(pillSheenBrush)
                        .border(0.75.dp, palette.accent.copy(alpha = 0.56f), pillShape)
                )
            }
            Row(
                modifier = Modifier.onGloballyPositioned { coords ->
                    val hDp = with(density) { coords.size.height.toDp() }
                    if (hDp > 0.dp && rowHeightDp != hDp) {
                        rowHeightDp = hDp
                    }
                },
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(itemSpacing),
                verticalAlignment = Alignment.CenterVertically
            ) {
                options.forEachIndexed { idx, (value, label) ->
                    val isSelected = value == selected
                    val pillTextColor by animateColorAsState(
                        targetValue = if (isSelected) palette.accent else palette.textPrimary,
                        animationSpec = tween(LuminaMotion.durationMs(140, config), easing = LuminaMotion.StandardEasing),
                        label = "sliding_pill_text_color"
                    )
                    Box(
                        modifier = Modifier
                            .onGloballyPositioned { coords ->
                                val xDp = with(density) { coords.positionInParent().x.toDp() }
                                val wDp = with(density) { coords.size.width.toDp() }
                                val prev = itemBounds[idx]
                                if (prev == null || prev.first != xDp || prev.second != wDp) {
                                    itemBounds[idx] = xDp to wDp
                                }
                            }
                            .clip(pillShape)
                            .border(
                                width = if (targetBounds == null && isSelected) 0.75.dp else 0.5.dp,
                                color = if (targetBounds == null && isSelected) palette.accent.copy(alpha = 0.56f) else palette.divider.copy(alpha = 0.45f),
                                shape = pillShape
                            )
                            .background(
                                if (targetBounds == null && isSelected) palette.accent.copy(alpha = 0.16f) else palette.surface.copy(alpha = if (palette.isDark) 0.34f else 0.44f),
                                pillShape
                            )
                            .luminaPressable(pressedScale = 0.96f) { onSelect(value) }
                            .padding(horizontal = itemHorizontalPadding, vertical = itemVerticalPadding),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = pillTextColor,
                            softWrap = false,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

private fun decodeSampledWallpaper(context: Context, uriStr: String): Bitmap? {
    return runCatching {
        val uri = Uri.parse(uriStr)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        var sample = 1
        while (bounds.outWidth / sample > 1280 || bounds.outHeight / sample > 1280) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        }
    }.getOrNull()
}

// ==================== 统一二级菜单与弹窗设计体系（v1.6.1） ====================

@Composable
fun LuminaDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 6.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val shape = RoundedCornerShape(glassCornerRadius(GlassTier.SHEET, config.cornerRadiusStyle).coerceAtMost(20.dp))
    val borderColor = if (palette.isDark) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.85f)
    val bgColor = palette.surface.copy(alpha = if (palette.isDark) 0.96f else 0.98f)

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        offset = offset,
        shape = shape,
        containerColor = bgColor,
        tonalElevation = 0.dp,
        shadowElevation = 14.dp,
        border = BorderStroke(0.75.dp, borderColor),
        modifier = modifier.padding(vertical = 2.dp),
        content = content
    )
}

@Composable
fun LuminaDropdownItem(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    selected: Boolean = false,
    leadingIcon: ImageVector? = null,
    destructive: Boolean = false,
    enabled: Boolean = true
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val itemShape = RoundedCornerShape(glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle).coerceAtMost(12.dp))
    val fgColor by animateColorAsState(
        targetValue = when {
            !enabled -> palette.textSecondary.copy(alpha = 0.5f)
            destructive -> Color(0xFFC75252)
            selected -> palette.accent
            else -> palette.textPrimary
        },
        animationSpec = tween(LuminaMotion.durationMs(120, config), easing = LuminaMotion.StandardEasing),
        label = "dropdown_item_fg"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .clip(itemShape)
            .background(if (selected) palette.accent.copy(alpha = if (palette.isDark) 0.18f else 0.12f) else Color.Transparent)
            .luminaPressable(enabled = enabled, pressedScale = 0.98f, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = if (selected) palette.accent else fgColor.copy(alpha = 0.85f),
                modifier = Modifier.size(18.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = fgColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (selected) {
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
fun LuminaAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val shape = RoundedCornerShape(glassCornerRadius(GlassTier.SHEET, config.cornerRadiusStyle).coerceAtMost(24.dp))
    val borderColor = if (palette.isDark) Color.White.copy(alpha = 0.18f) else palette.divider.copy(alpha = 0.78f)
    val animateEnter = !config.eInkFastMode && config.motionStyle != com.luminaread.app.data.prefs.MotionStyle.OFF
    val enterScale = remember { Animatable(if (animateEnter) 0.93f else 1f) }
    val enterAlpha = remember { Animatable(if (animateEnter) 0f else 1f) }

    LaunchedEffect(Unit) {
        if (animateEnter) {
            launch { enterScale.animateTo(1f, LuminaMotion.transformSpring(config, dampingFluid = 0.78f, stiffness = 460f)) }
            launch { enterAlpha.animateTo(1f, LuminaMotion.alphaSpec(LuminaMotion.QUICK_MS, config)) }
        }
    }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
        title = title,
        text = text,
        shape = shape,
        containerColor = palette.surface.copy(alpha = if (palette.isDark) 0.96f else 0.98f),
        titleContentColor = palette.textPrimary,
        textContentColor = palette.textSecondary,
        tonalElevation = 0.dp,
        modifier = modifier
            .graphicsLayer {
                val s = enterScale.value
                scaleX = s
                scaleY = s
                alpha = enterAlpha.value
            }
            .border(0.75.dp, borderColor, shape)
    )
}

@Composable
fun LuminaDialogCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val shape = RoundedCornerShape(glassCornerRadius(GlassTier.SHEET, config.cornerRadiusStyle).coerceAtMost(24.dp))
    val borderColor = if (palette.isDark) Color.White.copy(alpha = 0.18f) else palette.divider.copy(alpha = 0.80f)
    val animateEnter = !config.eInkFastMode && config.motionStyle != com.luminaread.app.data.prefs.MotionStyle.OFF
    val enterScale = remember { Animatable(if (animateEnter) 0.93f else 1f) }
    val enterAlpha = remember { Animatable(if (animateEnter) 0f else 1f) }

    LaunchedEffect(Unit) {
        if (animateEnter) {
            launch { enterScale.animateTo(1f, LuminaMotion.transformSpring(config, dampingFluid = 0.78f, stiffness = 460f)) }
            launch { enterAlpha.animateTo(1f, LuminaMotion.alphaSpec(LuminaMotion.QUICK_MS, config)) }
        }
    }

    Surface(
        modifier = modifier.graphicsLayer {
            val s = enterScale.value
            scaleX = s
            scaleY = s
            alpha = enterAlpha.value
        },
        shape = shape,
        color = palette.surface.copy(alpha = if (palette.isDark) 0.97f else 0.99f),
        tonalElevation = 0.dp,
        shadowElevation = 16.dp,
        border = BorderStroke(0.75.dp, borderColor),
        content = content
    )
}
