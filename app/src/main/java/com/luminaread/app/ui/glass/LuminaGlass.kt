package com.luminaread.app.ui.glass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import kotlinx.coroutines.launch
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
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
import com.kyant.backdrop.effects.colorControls
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.Shadow
import com.kyant.capsule.ContinuousCapsule
import com.kyant.capsule.ContinuousRoundedRectangle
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
import kotlin.math.abs
import kotlin.math.roundToInt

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

/**
 * 标记当前是否已处于 `GlassTier.CHROME` / `GlassTier.SHEET` 玻璃容器内部：
 * 内部嵌套的 `GlassTier.PILL` 跳过 0.86–0.90 死实底兜底，改走轻薄透光玻璃配方。
 */
val LocalInsideGlassContainer = compositionLocalOf { false }

/**
 * AGSL 液态玻璃 2.0 光学管线执行计划：
 * - `pureFrostOnText == true`：强制关闭 `vibrancy` 与 `lens`（100% 消除黑白正文抖动），保留定制菲涅尔亮边与纯净静态高斯模糊；
 * - `pureFrostOnText == false`：完整启用去灰活力调色，并严格按 `config.glassLensEnabled` 开关透镜折射与镜面高光；
 * - 按 [GlassTier] 拉开光学模糊矩阵：`PILL (0.65x)` < `CHROME (1.0x)` < `SHEET (1.25x)`。
 */
data class GlassOpticalPlan(
    val enableVibrancy: Boolean,
    val enableLens: Boolean,
    val enableHighlight: Boolean,
    val effectiveBlurDp: Float
)

internal fun tierBlurMultiplier(tier: GlassTier): Float = when (tier) {
    GlassTier.PILL -> 0.65f
    GlassTier.CHROME -> 1.0f
    GlassTier.SHEET -> 1.25f
    GlassTier.CARD -> 1.0f
}

internal fun resolveGlassOpticalPlan(
    config: ReaderConfig,
    pureFrostOnText: Boolean,
    tier: GlassTier = GlassTier.CHROME
): GlassOpticalPlan {
    val mult = tierBlurMultiplier(tier)
    if (pureFrostOnText) {
        val baseBlur = maxOf(config.glassBlurDp, 8f).coerceIn(4f, 32f)
        val tierBlur = if (tier == GlassTier.CHROME) baseBlur else (baseBlur * mult).coerceIn(4f, 36f)
        return GlassOpticalPlan(
            enableVibrancy = false,
            enableLens = false,
            enableHighlight = true,
            effectiveBlurDp = tierBlur
        )
    }
    val baseBlur = config.glassBlurDp.coerceIn(4f, 32f)
    val tierBlur = if (tier == GlassTier.CHROME) baseBlur else (baseBlur * mult).coerceIn(4f, 36f)
    return GlassOpticalPlan(
        enableVibrancy = true,
        enableLens = config.glassLensEnabled,
        enableHighlight = config.glassLensEnabled,
        effectiveBlurDp = tierBlur
    )
}

/**
 * 液态玻璃 2.0 去灰提透 Tint 透明度映射：
 * - 非阅读器 AGSL 默认档（glassOpacity ≈ 0.52f）：CHROME 0.28~0.34 / SHEET 0.36~0.44 / PILL 0.22~0.30；
 * - 阅读器 PureFrost 保持清透低雾冷霜底，既保正文对比又透出静态高斯模糊。
 */
internal fun resolveAgslTintAlpha(
    tier: GlassTier,
    isDark: Boolean,
    pureFrostOnText: Boolean,
    config: ReaderConfig
): Float {
    val baseOpacity = config.glassOpacity.coerceIn(0.18f, 0.90f)
    val t = ((baseOpacity - 0.18f) / 0.72f).coerceIn(0f, 1f)
    val raw = if (pureFrostOnText) {
        when (tier) {
            GlassTier.CHROME -> (if (isDark) 0.24f else 0.22f) + 0.46f * t
            GlassTier.SHEET -> (if (isDark) 0.30f else 0.28f) + 0.48f * t
            GlassTier.PILL -> (if (isDark) 0.20f else 0.18f) + 0.44f * t
            GlassTier.CARD -> (if (isDark) 0.30f else 0.28f) + 0.50f * t
        }
    } else {
        when (tier) {
            GlassTier.CHROME -> (if (isDark) 0.15f else 0.12f) + 0.38f * t
            GlassTier.SHEET -> (if (isDark) 0.22f else 0.20f) + (if (isDark) 0.42f else 0.40f) * t
            GlassTier.PILL -> (if (isDark) 0.10f else 0.08f) + (if (isDark) 0.36f else 0.34f) * t
            GlassTier.CARD -> (if (isDark) 0.30f else 0.28f) + 0.64f * t
        }
    }
    return if (config.glassMode == GlassMode.LIQUID_BLUR && tier != GlassTier.CARD && config.glassBlurDp < 10f) {
        val lowBlurRatio = ((10f - config.glassBlurDp) / 6f).coerceIn(0f, 1f)
        val gentleFloor = (if (tier == GlassTier.PILL) 0.24f else 0.22f) + 0.14f * lowBlurRatio
        maxOf(raw, gentleFloor).coerceIn(0.08f, 0.92f)
    } else {
        raw.coerceIn(0.08f, 0.92f)
    }
}

/**
 * 按明暗主题、层级与阅读器 PureFrost 模式定制菲涅尔高光（彻底取代 Highlight.Default 硬编码）。
 */
internal fun resolveGlassHighlight(
    tier: GlassTier,
    isDark: Boolean,
    pureFrostOnText: Boolean
): Highlight {
    if (pureFrostOnText) {
        return if (isDark) {
            // 深色 / OLED 阅读器：45° 冷白内亮边
            Highlight(
                width = when (tier) {
                    GlassTier.PILL -> 0.70.dp
                    GlassTier.SHEET -> 0.75.dp
                    else -> 0.80.dp
                },
                blurRadius = 0.40.dp,
                alpha = when (tier) {
                    GlassTier.SHEET -> 0.56f
                    GlassTier.PILL -> 0.62f
                    else -> 0.60f
                },
                style = HighlightStyle.Default(
                    color = Color(0xFFE6F0FF).copy(alpha = 0.58f),
                    blendMode = BlendMode.Plus,
                    angle = 45f,
                    falloff = 1.2f
                )
            )
        } else {
            // 浅色阅读器：内侧 0.75.dp 纯白顶亮边，干净通透
            Highlight(
                width = 0.75.dp,
                blurRadius = 0.35.dp,
                alpha = 0.92f,
                style = HighlightStyle.Default(
                    color = Color.White.copy(alpha = 0.92f),
                    blendMode = BlendMode.SrcOver,
                    angle = 90f,
                    falloff = 1.35f
                )
            )
        }
    }

    return if (isDark) {
        Highlight(
            width = when (tier) {
                GlassTier.PILL -> 0.70.dp
                GlassTier.CHROME -> 0.82.dp
                GlassTier.SHEET -> 0.75.dp
                GlassTier.CARD -> 0.65.dp
            },
            blurRadius = 0.42.dp,
            alpha = when (tier) {
                GlassTier.CHROME -> 0.66f
                GlassTier.PILL -> 0.60f
                GlassTier.SHEET -> 0.54f
                GlassTier.CARD -> 0.48f
            },
            style = HighlightStyle.Default(
                color = Color(0xFFEAF2FF).copy(alpha = 0.60f),
                blendMode = BlendMode.Plus,
                angle = 45f,
                falloff = 1.15f
            )
        )
    } else {
        Highlight(
            width = when (tier) {
                GlassTier.PILL -> 0.75.dp
                GlassTier.CHROME -> 0.85.dp
                GlassTier.SHEET -> 0.80.dp
                GlassTier.CARD -> 0.70.dp
            },
            blurRadius = 0.40.dp,
            alpha = when (tier) {
                GlassTier.CHROME -> 0.90f
                GlassTier.PILL -> 0.86f
                GlassTier.SHEET -> 0.82f
                GlassTier.CARD -> 0.76f
            },
            style = HighlightStyle.Default(
                color = Color.White.copy(alpha = 0.88f),
                blendMode = BlendMode.SrcOver,
                angle = 45f,
                falloff = 1.25f
            )
        )
    }
}

/**
 * 弹窗 / 下拉菜单 / Toast 玻璃通透度（联动 glassOpacity，锁定高可读 0.78~0.86 区间；纯纸面/墨水屏回退 1.0）。
 */
internal fun resolveOverlayGlassAlpha(
    config: ReaderConfig,
    isDark: Boolean
): Float {
    if (config.eInkFastMode || config.glassMode == GlassMode.PURE_PAPER) return 1f
    val t = ((config.glassOpacity.coerceIn(0.18f, 0.90f) - 0.18f) / 0.72f).coerceIn(0f, 1f)
    return if (isDark) {
        0.78f + 0.08f * t
    } else {
        0.80f + 0.06f * t
    }
}

/**
 * 统一「通透强调色琉璃（Accent Glaze）」渲染令牌：
 * 让全站滑块、分段器、选中胶囊与导航指示器一眼联动 12+ 种强调色，同时具备水润玻璃折射质感与自动高对比文字保护。
 */
data class AccentGlazeStyle(
    val fillBrush: Brush,
    val specularBrush: Brush,
    val borderBrush: Brush,
    val contentColor: Color,
    val shadowElevation: Dp,
    val ambientShadowColor: Color,
    val spotShadowColor: Color
)

object AccentGlazeTokens {

    /**
     * 饱和琉璃态高对比自动反色文字：
     * 亮色强调色（含雪白，lum > 0.56f）自动切深墨黑，其余切纯净亮白。
     */
    fun saturatedContentColor(accent: Color): Color {
        return if (accent.luminance() > 0.56f) Color(0xFF18181B) else Color(0xFFFDFDFD)
    }

    /**
     * 饱和琉璃态：用于分段器滑块、可滚动胶囊条、选中 `GlassPill` 与局部作用域滑块。
     */
    fun saturated(
        accent: Color,
        isDark: Boolean,
        config: ReaderConfig
    ): AccentGlazeStyle {
        val lum = accent.luminance()
        val isLightAccent = lum > 0.72f
        val isDarkAccent = lum < 0.08f
        val contentColor = saturatedContentColor(accent)

        if (config.eInkFastMode) {
            return AccentGlazeStyle(
                fillBrush = SolidColor(accent),
                specularBrush = SolidColor(Color.Transparent),
                borderBrush = SolidColor(
                    if (isLightAccent) Color(0xFF18181B).copy(alpha = 0.45f) else accent
                ),
                contentColor = contentColor,
                shadowElevation = 0.dp,
                ambientShadowColor = Color.Transparent,
                spotShadowColor = Color.Transparent
            )
        }

        if (config.glassMode == GlassMode.PURE_PAPER) {
            return AccentGlazeStyle(
                fillBrush = SolidColor(accent),
                specularBrush = SolidColor(Color.Transparent),
                borderBrush = SolidColor(
                    if (isLightAccent) {
                        Color.Black.copy(alpha = 0.20f)
                    } else {
                        lerp(accent, Color.Black, 0.16f)
                    }
                ),
                contentColor = contentColor,
                shadowElevation = 0.dp,
                ambientShadowColor = Color.Transparent,
                spotShadowColor = Color.Transparent
            )
        }

        val fillBrush = when {
            !isDark && isDarkAccent -> Brush.verticalGradient(
                0f to Color(0xFF3A3A3E).copy(alpha = 0.82f),
                0.5f to Color(0xFF1C1C1E).copy(alpha = 0.88f),
                1f to Color(0xFF141416).copy(alpha = 0.92f)
            )
            !isDark && isLightAccent -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.92f),
                0.5f to Color(0xFFEEEEF2).copy(alpha = 0.88f),
                1f to Color(0xFFE2E2E8).copy(alpha = 0.92f)
            )
            !isDark -> Brush.verticalGradient(
                0f to lerp(accent, Color.White, 0.22f).copy(alpha = 0.78f),
                0.48f to accent.copy(alpha = 0.84f),
                1f to lerp(accent, Color.Black, 0.08f).copy(alpha = 0.88f)
            )
            isLightAccent -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.88f),
                0.5f to Color(0xFFEBEBF0).copy(alpha = 0.76f),
                1f to Color.White.copy(alpha = 0.84f)
            )
            else -> Brush.verticalGradient(
                0f to lerp(accent, Color.White, 0.28f).copy(alpha = 0.72f),
                0.5f to accent.copy(alpha = 0.62f),
                1f to lerp(accent, Color.White, 0.08f).copy(alpha = 0.76f)
            )
        }

        val specularBrush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (isDark) 0.34f else 0.44f),
            0.42f to Color.White.copy(alpha = if (isDark) 0.06f else 0.10f),
            0.55f to Color.Transparent,
            1f to Color.White.copy(alpha = if (isDark) 0.14f else 0.16f)
        )

        val borderBrush = Brush.verticalGradient(
            0f to Color.White.copy(
                alpha = when {
                    isLightAccent -> 0.95f
                    isDark -> 0.52f
                    else -> 0.68f
                }
            ),
            0.55f to lerp(accent, Color.White, 0.40f).copy(alpha = 0.36f),
            1f to if (isLightAccent) {
                Color.Black.copy(alpha = 0.18f)
            } else {
                lerp(accent, Color.Black, 0.20f).copy(alpha = 0.32f)
            }
        )

        return AccentGlazeStyle(
            fillBrush = fillBrush,
            specularBrush = specularBrush,
            borderBrush = borderBrush,
            contentColor = contentColor,
            shadowElevation = 4.dp,
            ambientShadowColor = accent.copy(alpha = if (isDark) 0.45f else 0.36f),
            spotShadowColor = accent.copy(alpha = if (isDark) 0.50f else 0.28f)
        )
    }

    /**
     * 轻盈琉璃态：用于底部导航栏、平板侧栏与设置分类大滑块，内置 WCAG >= 4.5 对比度保护，
     * 并补全「浅底浅强调色」与「深底深强调色」双端可见性兜底。
     */
    fun navigation(
        accent: Color,
        textPrimary: Color,
        isDark: Boolean,
        config: ReaderConfig,
        surfaceColor: Color? = null
    ): AccentGlazeStyle {
        val lum = accent.luminance()
        val isLightAccent = lum > 0.72f
        val isDarkAccent = lum < 0.08f
        val baseSurface = surfaceColor ?: if (isDark) Color(0xFF181B20) else Color(0xFFF6F5F2)

        val contentColor = if (isDark) {
            if (isLightAccent || isDarkAccent) {
                Color.White
            } else {
                val estimatedBg = lerp(baseSurface, accent, 0.30f)
                val boosted = lerp(accent, Color.White, 0.22f)
                if (ReaderThemes.contrastRatio(boosted, estimatedBg) >= 4.5f) {
                    boosted
                } else {
                    Color.White
                }
            }
        } else {
            val estimatedBg = if (isLightAccent) {
                lerp(baseSurface, Color(0xFF1F2328), 0.12f)
            } else {
                lerp(baseSurface, accent, 0.28f)
            }
            val deepened = lerp(accent, Color.Black, 0.15f)
            when {
                !isLightAccent && ReaderThemes.contrastRatio(deepened, estimatedBg) >= 4.5f -> deepened
                ReaderThemes.contrastRatio(textPrimary, estimatedBg) >= 4.5f -> textPrimary
                else -> Color(0xFF18181B)
            }
        }

        if (config.eInkFastMode) {
            val fallbackFill = when {
                isDark && isDarkAccent -> Color.White.copy(alpha = 0.20f)
                !isDark && isLightAccent -> Color(0xFF1F2328).copy(alpha = 0.12f)
                else -> accent.copy(alpha = if (isDark) 0.28f else 0.18f)
            }
            val fallbackBorder = when {
                isDark -> Color.White.copy(alpha = 0.45f)
                isLightAccent -> Color(0xFF1F2328).copy(alpha = 0.35f)
                else -> accent.copy(alpha = 0.55f)
            }
            return AccentGlazeStyle(
                fillBrush = SolidColor(fallbackFill),
                specularBrush = SolidColor(Color.Transparent),
                borderBrush = SolidColor(fallbackBorder),
                contentColor = contentColor,
                shadowElevation = 0.dp,
                ambientShadowColor = Color.Transparent,
                spotShadowColor = Color.Transparent
            )
        }

        if (config.glassMode == GlassMode.PURE_PAPER) {
            val paperFill = when {
                isDark && isDarkAccent -> Color.White.copy(alpha = 0.16f)
                !isDark && isLightAccent -> Color(0xFF1F2328).copy(alpha = 0.10f)
                else -> accent.copy(alpha = if (isDark) 0.26f else 0.16f)
            }
            val paperBorder = when {
                isDark && isDarkAccent -> Color.White.copy(alpha = 0.32f)
                !isDark && isLightAccent -> Color(0xFF1F2328).copy(alpha = 0.22f)
                else -> accent.copy(alpha = if (isDark) 0.42f else 0.36f)
            }
            return AccentGlazeStyle(
                fillBrush = SolidColor(paperFill),
                specularBrush = SolidColor(Color.Transparent),
                borderBrush = SolidColor(paperBorder),
                contentColor = contentColor,
                shadowElevation = 0.dp,
                ambientShadowColor = Color.Transparent,
                spotShadowColor = Color.Transparent
            )
        }

        val fillBrush = when {
            isDark && isLightAccent -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.30f),
                0.5f to Color.White.copy(alpha = 0.22f),
                1f to Color.White.copy(alpha = 0.26f)
            )
            isDark && isDarkAccent -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.20f),
                0.5f to Color.White.copy(alpha = 0.12f),
                1f to Color.White.copy(alpha = 0.16f)
            )
            !isDark && isLightAccent -> Brush.verticalGradient(
                0f to Color(0xFF1F2328).copy(alpha = 0.12f),
                0.5f to Color(0xFF1F2328).copy(alpha = 0.08f),
                1f to Color(0xFF1F2328).copy(alpha = 0.11f)
            )
            isDark -> Brush.verticalGradient(
                0f to lerp(accent, Color.White, 0.20f).copy(alpha = 0.36f),
                0.5f to accent.copy(alpha = 0.26f),
                1f to accent.copy(alpha = 0.34f)
            )
            else -> Brush.verticalGradient(
                0f to lerp(accent, Color.White, 0.34f).copy(alpha = 0.32f),
                0.5f to accent.copy(alpha = 0.24f),
                1f to accent.copy(alpha = 0.30f)
            )
        }

        val specularBrush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (isDark) 0.24f else 0.50f),
            0.55f to Color.Transparent
        )

        val borderBrush = when {
            isDark && isDarkAccent -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.42f),
                1f to Color.White.copy(alpha = 0.18f)
            )
            !isDark && isLightAccent -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.90f),
                1f to Color.Black.copy(alpha = 0.18f)
            )
            else -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (isDark) 0.46f else 0.88f),
                1f to accent.copy(alpha = if (isDark) 0.58f else 0.50f)
            )
        }

        val shadowTint = when {
            isDark && isDarkAccent -> Color.White.copy(alpha = 0.14f)
            !isDark && isLightAccent -> Color.Black.copy(alpha = 0.10f)
            else -> accent.copy(alpha = if (isDark) 0.24f else 0.16f)
        }

        return AccentGlazeStyle(
            fillBrush = fillBrush,
            specularBrush = specularBrush,
            borderBrush = borderBrush,
            contentColor = contentColor,
            shadowElevation = 2.dp,
            ambientShadowColor = shadowTint,
            spotShadowColor = if (!isDark && isLightAccent) Color.Black.copy(alpha = 0.08f) else accent.copy(alpha = if (isDark) 0.28f else 0.12f)
        )
    }
}

/**
 * Apple G2 超椭圆连续曲率圆角体系（共享接口契约）：
 * 基于 `io.github.kyant0:capsule` 提供平滑无折点的连续曲率圆角与胶囊形状。
 */
fun luminaShape(radius: Dp): Shape =
    if (radius >= 900.dp) ContinuousCapsule else ContinuousRoundedRectangle(radius)

fun luminaShape(topStart: Dp, topEnd: Dp, bottomEnd: Dp, bottomStart: Dp): Shape =
    ContinuousRoundedRectangle(
        topStart = topStart,
        topEnd = topEnd,
        bottomEnd = bottomEnd,
        bottomStart = bottomStart
    )

fun luminaCapsuleShape(): Shape = ContinuousCapsule

fun luminaTierShape(tier: GlassTier, style: CornerRadiusStyle): Shape {
    if (tier == GlassTier.PILL && style != CornerRadiusStyle.SHARP) {
        return ContinuousCapsule
    }
    return luminaShape(glassCornerRadius(tier, style))
}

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
                alpha = if (palette.isDark) 0.56f else 0.48f,
                modifier = Modifier
                    .fillMaxSize()
                    .then(blurModifier)
            )
            // 柔和径向暗角替代双层死灰蒙版：中心保通透色彩供玻璃折射，边缘收敛护航文字对比
            val vignetteColor = palette.background
            val isDarkVignette = palette.isDark
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val center = Offset(size.width * 0.5f, size.height * 0.46f)
                        val radius = size.maxDimension * 0.78f
                        val vignetteBrush = Brush.radialGradient(
                            0f to vignetteColor.copy(alpha = if (isDarkVignette) 0.14f else 0.10f),
                            0.58f to vignetteColor.copy(alpha = if (isDarkVignette) 0.28f else 0.20f),
                            1f to vignetteColor.copy(alpha = if (isDarkVignette) 0.54f else 0.42f),
                            center = center,
                            radius = radius.coerceAtLeast(1f)
                        )
                        onDrawBehind {
                            drawRect(brush = vignetteBrush)
                        }
                    }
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
    val effectiveShape = shape ?: remember(tier, config.cornerRadiusStyle) {
        luminaTierShape(tier, config.cornerRadiusStyle)
    }
    val baseOpacity = config.glassOpacity.coerceIn(0.18f, 0.90f)
    val pureFrostOnText = LocalGlassPureFrostMode.current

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
        GlassMode.LIQUID_BLUR -> resolveAgslTintAlpha(
            tier = tier,
            isDark = palette.isDark,
            pureFrostOnText = pureFrostOnText,
            config = config
        )
    }
    val computedAlpha = rawAlpha.coerceIn(0.08f, 1f)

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

    val insideGlassContainer = LocalInsideGlassContainer.current
    // CARD 同样向下提供容器护栏，杜绝卡片内部再嵌套 GlassSurface/Haze/Backdrop
    val providesInsideGlass = tier == GlassTier.CHROME || tier == GlassTier.SHEET || tier == GlassTier.CARD

    // 安全可读性兜底：
    // - CHROME/SHEET 无模糊时抬升防叠字；
    // - 嵌套在 CHROME/SHEET/CARD 内的 PILL 跳过 0.86–0.90 死实底，走轻薄透光配方；
    // - CARD 底层为无正文干扰的 LuminaBackdrop，放宽映射至 0.42..0.86（深）/ 0.46..0.90（浅），仅 PURE_PAPER 锁 1.0。
    val effectiveNoBlurAlpha = when (tier) {
        GlassTier.CHROME -> maxOf(computedAlpha, if (palette.isDark) 0.90f else 0.92f)
        GlassTier.SHEET -> maxOf(computedAlpha, if (palette.isDark) 0.92f else 0.94f)
        GlassTier.PILL -> when {
            config.glassMode == GlassMode.PURE_PAPER -> 1f
            insideGlassContainer -> if (palette.isDark) 0.20f + 0.30f * t else 0.32f + 0.34f * t
            else -> maxOf(computedAlpha, if (palette.isDark) 0.86f else 0.90f)
        }
        GlassTier.CARD -> if (config.glassMode == GlassMode.PURE_PAPER) {
            1f
        } else {
            if (palette.isDark) 0.42f + 0.44f * t else 0.46f + 0.44f * t
        }
    }.coerceIn(0.16f, 1f)

    val resolvedFallbackSurfaceColor = when {
        hasExplicitTranslucentTint -> tintOverride
        isSolidTint -> tintOverride
        useHazeFallback -> surfaceColor
        else -> baseFillColor.copy(alpha = effectiveNoBlurAlpha)
    }

    val opticalPlan = resolveGlassOpticalPlan(config, pureFrostOnText, tier)
    val outerBorder = borderColorOverride ?: remember(config.glassMode, palette.isDark, palette.divider, tier, pureFrostOnText) {
        when {
            config.glassMode == GlassMode.PURE_PAPER -> palette.divider
            palette.isDark -> Color.White.copy(alpha = if (tier == GlassTier.CHROME || tier == GlassTier.SHEET) 0.22f else 0.15f)
            pureFrostOnText -> Color.White.copy(alpha = if (tier == GlassTier.PILL) 0.82f else 0.74f)
            else -> Color.White.copy(alpha = 0.68f)
        }
    }

    val shadowColor = remember(palette.isDark, pureFrostOnText, tier) {
        when {
            palette.isDark -> Color.Black.copy(alpha = if (pureFrostOnText) 0.44f else 0.36f)
            pureFrostOnText -> Color(0xFF0F172A).copy(alpha = if (tier == GlassTier.PILL) 0.13f else 0.11f)
            else -> Color(0xFF0F172A).copy(alpha = if (tier == GlassTier.CHROME) 0.11f else 0.09f)
        }
    }

    if (useAgslLens && backdrop != null) {
        val blurRadius = opticalPlan.effectiveBlurDp.dp
        val strength = config.glassLensStrength.coerceIn(0.25f, 1.60f)
        val refractHeight = (if (tier == GlassTier.SHEET) 16f else if (tier == GlassTier.PILL) 12f else 14f) * strength
        val refractAmount = (if (tier == GlassTier.SHEET) 28f else if (tier == GlassTier.PILL) 22f else 26f) * strength
        val glassShadowRadius = elevation ?: when (tier) {
            GlassTier.SHEET -> if (pureFrostOnText) 18.dp else 18.dp
            GlassTier.CHROME -> if (pureFrostOnText) 15.dp else 15.dp
            GlassTier.PILL -> if (pureFrostOnText) 8.dp else 6.dp
            GlassTier.CARD -> 4.dp
        }
        val crystalFactor = (1f - t).coerceIn(0f, 1f)
        val sheenTopAlpha = if (palette.isDark) {
            (0.05f + 0.07f * crystalFactor + (if (opticalPlan.enableHighlight) 0.04f * (strength / 1.6f) else 0f)).coerceIn(0.04f, 0.20f)
        } else {
            (0.14f + 0.16f * crystalFactor + (if (opticalPlan.enableHighlight) 0.08f * (strength / 1.6f) else 0f)).coerceIn(0.12f, 0.38f)
        }
        val sheenBrush = remember(palette.isDark, sheenTopAlpha) {
            Brush.linearGradient(
                0f to Color.White.copy(alpha = sheenTopAlpha),
                0.45f to Color.Transparent,
                1f to Color.White.copy(alpha = sheenTopAlpha * 0.24f)
            )
        }
        // 深色/OLED 阅读器 PureFrost 顶缘极微强调色环境反光（0.06f）
        val pureFrostDarkAccentRim = remember(pureFrostOnText, palette.isDark, palette.accent) {
            if (pureFrostOnText && palette.isDark) {
                Brush.verticalGradient(
                    0f to palette.accent.copy(alpha = 0.06f),
                    0.28f to Color.Transparent
                )
            } else {
                null
            }
        }
        val customHighlight = remember(tier, palette.isDark, pureFrostOnText) {
            resolveGlassHighlight(tier = tier, isDark = palette.isDark, pureFrostOnText = pureFrostOnText)
        }
        // 阅读器正上方保持静态冷霜水晶质感；浅色去浊提纯，深色压实不泛灰
        val effectiveAgslSurfaceColor = when {
            isSolidTint || hasExplicitTranslucentTint -> surfaceColor
            pureFrostOnText && !palette.isDark && baseColorOverride == null ->
                lerp(baseFillColor, Color.White, 0.50f).copy(alpha = computedAlpha)
            !pureFrostOnText && !palette.isDark && baseColorOverride == null ->
                lerp(baseFillColor, Color.White, 0.32f).copy(alpha = computedAlpha)
            else -> surfaceColor
        }
        // 浅色玻璃补 0.5.dp 极淡深外廓防白撞白；彻底删除 PureFrost 下重复的 0.6.dp 灰白脏边
        val agslBorderModifier = when {
            borderColorOverride != null -> Modifier.border(0.85.dp, borderColorOverride, effectiveShape)
            !opticalPlan.enableHighlight -> Modifier.border(
                width = if (pureFrostOnText) 0.75.dp else 0.5.dp,
                color = outerBorder,
                shape = effectiveShape
            )
            !palette.isDark -> Modifier.border(0.5.dp, Color.Black.copy(alpha = 0.08f), effectiveShape)
            else -> Modifier
        }

        Box(
            modifier = modifier
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { effectiveShape },
                    effects = {
                        if (opticalPlan.enableVibrancy) {
                            // 液态玻璃 2.0 精细色彩调谐（仅非阅读器启用，PureFrost 严禁调用）：去灰提透保可读
                            if (palette.isDark) {
                                colorControls(brightness = -0.04f, contrast = 1.06f, saturation = 1.38f)
                            } else {
                                colorControls(brightness = 0.05f, contrast = 0.94f, saturation = 1.30f)
                            }
                        }
                        blur(blurRadius.toPx())
                        if (opticalPlan.enableLens && size.minDimension > 2f) {
                            val clampedH = minOf(refractHeight.dp.toPx(), size.minDimension * 0.42f)
                            val clampedA = minOf(refractAmount.dp.toPx(), size.minDimension * 0.64f)
                            lens(clampedH, clampedA)
                        }
                    },
                    highlight = { if (opticalPlan.enableHighlight) customHighlight else null },
                    shadow = {
                        if (glassShadowRadius > 0.dp) {
                            Shadow(radius = glassShadowRadius, color = shadowColor)
                        } else {
                            null
                        }
                    },
                    onDrawSurface = {
                        drawRect(effectiveAgslSurfaceColor)
                        if (tintOverride == null) {
                            drawRect(sheenBrush)
                        }
                        if (pureFrostDarkAccentRim != null && tintOverride == null) {
                            drawRect(pureFrostDarkAccentRim)
                        }
                    }
                )
                .then(agslBorderModifier)
        ) {
            // 嵌套玻璃护栏：屏蔽祖先 backdrop/hazeState，防止内部嵌套套娃或成环；CHROME/SHEET/CARD 向下透传容器标记
            CompositionLocalProvider(
                LocalLuminaBackdrop provides null,
                LocalLuminaHazeState provides null,
                LocalInsideGlassContainer provides (insideGlassContainer || providesInsideGlass)
            ) {
                content()
            }
        }
        return
    }

    val resolvedElevation = elevation ?: when {
        config.eInkFastMode -> 0.dp
        config.glassMode == GlassMode.PURE_PAPER -> if (tier == GlassTier.SHEET) 6.dp else 1.dp
        else -> when (tier) {
            GlassTier.CHROME -> if (palette.isDark) 12.dp else 10.dp
            GlassTier.SHEET -> 16.dp
            GlassTier.CARD -> if (palette.isDark) 2.dp else 3.dp
            GlassTier.PILL -> 0.dp
        }
    }

    val fillModifier = if (useHazeFallback) {
        val hazeBlurDp = (config.glassBlurDp.coerceIn(6f, 32f) * tierBlurMultiplier(tier)).coerceIn(6f, 36f)
        val style = remember(palette.surface, computedAlpha, hazeBlurDp, palette.isDark) {
            HazeStyle(
                backgroundColor = palette.surface.copy(alpha = 0.90f),
                tint = HazeTint(palette.surface.copy(alpha = computedAlpha)),
                blurRadius = hazeBlurDp.dp,
                noiseFactor = if (palette.isDark) 0.03f else 0.015f
            )
        }
        Modifier.hazeEffect(state = requireNotNull(hazeState), style = style) {
            inputScale = HazeInputScale.Auto
            blurredEdgeTreatment = BlurredEdgeTreatment(effectiveShape)
        }
    } else {
        Modifier.background(resolvedFallbackSurfaceColor, effectiveShape)
    }

    val fallbackTopGlowBrush = remember(palette.isDark, tier) {
        val topRimAlpha = if (palette.isDark) {
            if (tier == GlassTier.CHROME || tier == GlassTier.SHEET) 0.14f else 0.08f
        } else {
            if (tier == GlassTier.CHROME || tier == GlassTier.SHEET) 0.36f else 0.24f
        }
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = topRimAlpha),
            0.14f to Color.White.copy(alpha = topRimAlpha * 0.20f),
            0.30f to Color.Transparent
        )
    }

    val fallbackSheenBrush = remember(palette.isDark) {
        val sheenAlpha = if (palette.isDark) 0.06f else 0.14f
        Brush.linearGradient(
            0f to Color.White.copy(alpha = sheenAlpha),
            0.38f to Color.Transparent,
            1f to Color.White.copy(alpha = sheenAlpha * 0.16f)
        )
    }

    val fallbackBorderBrush = remember(outerBorder, config.glassMode, palette.isDark, borderColorOverride) {
        if (borderColorOverride != null || config.glassMode == GlassMode.PURE_PAPER) {
            SolidColor(outerBorder)
        } else if (palette.isDark) {
            Brush.verticalGradient(
                0f to outerBorder,
                0.55f to outerBorder.copy(alpha = outerBorder.alpha * 0.55f),
                1f to outerBorder.copy(alpha = outerBorder.alpha * 0.30f)
            )
        } else {
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.88f),
                0.55f to Color.Black.copy(alpha = 0.06f),
                1f to Color.Black.copy(alpha = 0.10f)
            )
        }
    }

    // 根治 Fallback 白雾盖字：高光与斜光全部在 drawContent() 之前绘制，顶层仅极细 Stroke 描边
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
            .drawWithContent {
                if (!config.eInkFastMode && config.glassMode != GlassMode.PURE_PAPER && tintOverride == null) {
                    drawRect(brush = fallbackTopGlowBrush)
                    drawRect(brush = fallbackSheenBrush)
                }
                drawContent()
            }
            .border(0.6.dp, fallbackBorderBrush, effectiveShape),
    ) {
        if (useHazeFallback || providesInsideGlass || tier == GlassTier.PILL) {
            CompositionLocalProvider(
                LocalLuminaBackdrop provides null,
                LocalLuminaHazeState provides null,
                LocalInsideGlassContainer provides (insideGlassContainer || providesInsideGlass)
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
/**
 * 在清透玻璃表面上安全联动强调色作为文字/高亮前景色：
 * 若用户所选强调色在当前明暗底面对比度足够则直接使用（联动感强），否则自动回退高对比主文字色。
 */
internal fun readableAccentOnGlass(
    accent: Color,
    isDark: Boolean,
    fallbackText: Color
): Color {
    val lum = accent.luminance()
    return if (isDark) {
        if (lum >= 0.18f) lerp(accent, Color.White, 0.16f) else Color.White
    } else {
        if (lum <= 0.46f) accent else fallbackText
    }
}

@Composable
fun GlassPill(
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = LocalLuminaBackdrop.current,
    config: ReaderConfig = LocalLuminaConfig.current,
    elevation: Dp? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalReaderPalette.current
    val pureFrostOnText = LocalGlassPureFrostMode.current
    val shape = remember(config.cornerRadiusStyle) {
        luminaTierShape(GlassTier.PILL, config.cornerRadiusStyle)
    }

    if (selected) {
        val glaze = remember(palette.accent, palette.isDark, config.glassMode, config.eInkFastMode) {
            AccentGlazeTokens.saturated(palette.accent, palette.isDark, config)
        }
        val resolvedElevation = if (config.eInkFastMode || config.glassMode == GlassMode.PURE_PAPER) {
            0.dp
        } else {
            elevation ?: glaze.shadowElevation
        }
        Box(
            modifier = modifier
                .shadow(
                    elevation = resolvedElevation,
                    shape = shape,
                    clip = false,
                    ambientColor = glaze.ambientShadowColor,
                    spotColor = glaze.spotShadowColor
                )
                .clip(shape)
                .background(glaze.fillBrush)
                .background(glaze.specularBrush)
                .border(0.85.dp, glaze.borderBrush, shape),
            contentAlignment = Alignment.Center
        ) {
            CompositionLocalProvider(
                LocalLuminaBackdrop provides null,
                LocalLuminaHazeState provides null,
                LocalContentColor provides glaze.contentColor
            ) {
                content()
            }
        }
        return
    }

    GlassSurface(
        modifier = modifier,
        tier = GlassTier.PILL,
        shape = shape,
        backdrop = backdrop,
        config = config,
        elevation = elevation ?: if (pureFrostOnText) 8.dp else 0.dp,
        content = content
    )
}

/**
 * 带物理弹簧滑动高亮滑块的真·液态玻璃分段选择器（强调色饱和琉璃态）。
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
    val outerShape = remember(config.cornerRadiusStyle) { luminaTierShape(GlassTier.PILL, config.cornerRadiusStyle) }
    val innerShape = remember(config.cornerRadiusStyle, outerCorner) {
        if (config.cornerRadiusStyle != CornerRadiusStyle.SHARP) {
            luminaCapsuleShape()
        } else {
            luminaShape((outerCorner - 3.dp).coerceAtLeast(7.dp))
        }
    }
    val glaze = remember(palette.accent, palette.isDark, config.glassMode, config.eInkFastMode) {
        AccentGlazeTokens.saturated(palette.accent, palette.isDark, config)
    }
    val colorDur = LuminaMotion.durationMs(140, config)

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
                .background(
                    if (palette.isDark) Color.White.copy(alpha = 0.045f)
                    else Color.Black.copy(alpha = 0.036f)
                )
                .padding(3.dp)
        ) {
            val segmentWidth = maxWidth / options.size
            val targetOffsetX = segmentWidth * selectedIndex
            val offsetXState = animateDpAsState(
                targetValue = targetOffsetX,
                animationSpec = LuminaMotion.detentSpring(config),
                label = "glass_seg_slide"
            )
            val motionDisabled = LuminaMotion.isMotionDisabled(config)

            Box(
                modifier = Modifier
                    .offset { IntOffset(offsetXState.value.roundToPx(), 0) }
                    .width(segmentWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        if (!motionDisabled && size.width > 1f) {
                            val deltaPx = abs(offsetXState.value.toPx() - targetOffsetX.toPx())
                            if (deltaPx > 0.5f) {
                                val stretch = (deltaPx / (size.width * 1.4f)).coerceIn(0f, 1f)
                                scaleX = 1f + 0.07f * stretch
                                scaleY = 1f - 0.035f * stretch
                            }
                        }
                    }
                    .shadow(
                        elevation = glaze.shadowElevation,
                        shape = innerShape,
                        clip = false,
                        ambientColor = glaze.ambientShadowColor,
                        spotColor = glaze.spotShadowColor
                    )
                    .clip(innerShape)
                    .background(glaze.fillBrush)
                    .background(glaze.specularBrush)
                    .border(0.85.dp, glaze.borderBrush, innerShape)
            )

            Row(modifier = Modifier.fillMaxSize()) {
                options.forEach { (value, label) ->
                    val isSelected = value == selected
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) glaze.contentColor else palette.textSecondary,
                        animationSpec = if (colorDur <= 0) snap() else tween(colorDur, easing = LuminaMotion.StandardEasing),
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
        luminaTierShape(GlassTier.PILL, config.cornerRadiusStyle)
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
    val glaze = remember(palette.accent, palette.isDark, config.glassMode, config.eInkFastMode) {
        AccentGlazeTokens.saturated(palette.accent, palette.isDark, config)
    }
    val colorDur = LuminaMotion.durationMs(140, config)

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
        Box(modifier = Modifier.padding(vertical = 3.dp)) {
            if (targetBounds != null && animWState.value > 0.dp) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset(animXState.value.roundToPx(), 0) }
                        .width(animWState.value)
                        .height(if (rowHeightDp > 0.dp) rowHeightDp else (itemVerticalPadding * 2) + 18.dp)
                        .shadow(
                            elevation = glaze.shadowElevation,
                            shape = pillShape,
                            clip = false,
                            ambientColor = glaze.ambientShadowColor,
                            spotColor = glaze.spotShadowColor
                        )
                        .clip(pillShape)
                        .background(glaze.fillBrush)
                        .background(glaze.specularBrush)
                        .border(0.85.dp, glaze.borderBrush, pillShape)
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
                        targetValue = if (isSelected) glaze.contentColor else palette.textPrimary,
                        animationSpec = if (colorDur <= 0) snap() else tween(colorDur, easing = LuminaMotion.StandardEasing),
                        label = "sliding_pill_text_color"
                    )
                    val fallbackSelected = targetBounds == null && isSelected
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
                            .then(
                                if (fallbackSelected) {
                                    Modifier
                                        .background(glaze.fillBrush, pillShape)
                                        .background(glaze.specularBrush, pillShape)
                                        .border(0.85.dp, glaze.borderBrush, pillShape)
                                } else {
                                    Modifier
                                        .background(
                                            if (isSelected) Color.Transparent else palette.surface.copy(alpha = if (palette.isDark) 0.34f else 0.44f),
                                            pillShape
                                        )
                                        .border(
                                            width = 0.5.dp,
                                            color = if (isSelected) Color.Transparent else palette.divider.copy(alpha = 0.45f),
                                            shape = pillShape
                                        )
                                }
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

// ==================== 统一二级菜单与弹窗设计体系（v3.2 液态玻璃 2.0） ====================

/**
 * Android 12+ 弹窗/菜单窗口原生背景模糊（安全兜底：版本校验 + 系统跨窗模糊能力校验 + 异常保护）。
 */
@Composable
private fun ApplyWindowBackgroundBlur(
    enabled: Boolean,
    blurDp: Float
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val view = LocalView.current
    val density = LocalDensity.current
    val blurPx = remember(blurDp, density) {
        with(density) { blurDp.coerceIn(10f, 36f).dp.toPx().roundToInt() }
    }
    DisposableEffect(view, enabled, blurPx) {
        val dialogWindow = (view.parent as? DialogWindowProvider)?.window
        var applied = false
        if (dialogWindow != null) {
            runCatching {
                val crossBlurSupported = dialogWindow.windowManager.isCrossWindowBlurEnabled
                if (enabled && crossBlurSupported) {
                    dialogWindow.setBackgroundBlurRadius(blurPx)
                    applied = true
                } else {
                    dialogWindow.setBackgroundBlurRadius(0)
                }
            }
        }
        onDispose {
            if (applied && dialogWindow != null) {
                runCatching {
                    dialogWindow.setBackgroundBlurRadius(0)
                }
            }
        }
    }
}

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
    val isGlassStyle = !config.eInkFastMode && config.glassMode != GlassMode.PURE_PAPER
    val shape = remember(config.cornerRadiusStyle) {
        luminaShape(glassCornerRadius(GlassTier.SHEET, config.cornerRadiusStyle).coerceAtMost(20.dp))
    }
    val borderBrush = remember(palette.isDark, palette.divider, isGlassStyle) {
        if (!isGlassStyle) {
            SolidColor(palette.divider)
        } else if (palette.isDark) {
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.28f),
                0.5f to Color.White.copy(alpha = 0.14f),
                1f to Color.White.copy(alpha = 0.08f)
            )
        } else {
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.94f),
                0.5f to Color.Black.copy(alpha = 0.08f),
                1f to Color.Black.copy(alpha = 0.12f)
            )
        }
    }
    val topSheenBrush = remember(palette.isDark, isGlassStyle) {
        if (!isGlassStyle) {
            null
        } else {
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (palette.isDark) 0.10f else 0.36f),
                0.28f to Color.Transparent
            )
        }
    }
    val bgAlpha = resolveOverlayGlassAlpha(config, palette.isDark)
    val bgColor = palette.surface.copy(alpha = bgAlpha)

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        offset = offset,
        shape = shape,
        containerColor = bgColor,
        tonalElevation = 0.dp,
        shadowElevation = if (config.eInkFastMode) 0.dp else 14.dp,
        border = BorderStroke(0.75.dp, borderBrush),
        modifier = modifier
            .then(if (topSheenBrush != null) Modifier.background(topSheenBrush, shape) else Modifier)
            .padding(vertical = 2.dp)
    ) {
        ApplyWindowBackgroundBlur(
            enabled = isGlassStyle && config.glassMode == GlassMode.LIQUID_BLUR,
            blurDp = config.glassBlurDp
        )
        content()
    }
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
    val itemShape = remember(config.cornerRadiusStyle) {
        luminaShape(glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle).coerceAtMost(12.dp))
    }
    val safeAccent = remember(palette.accent, palette.isDark, palette.textPrimary) {
        readableAccentOnGlass(palette.accent, palette.isDark, palette.textPrimary)
    }
    val colorDur = LuminaMotion.durationMs(120, config)
    val fgColor by animateColorAsState(
        targetValue = when {
            !enabled -> palette.textSecondary.copy(alpha = 0.5f)
            destructive -> Color(0xFFC75252)
            selected -> safeAccent
            else -> palette.textPrimary
        },
        animationSpec = if (colorDur <= 0) snap() else tween(colorDur, easing = LuminaMotion.StandardEasing),
        label = "dropdown_item_fg"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .clip(itemShape)
            .background(if (selected) palette.accent.copy(alpha = if (palette.isDark) 0.20f else 0.13f) else Color.Transparent)
            .luminaPressable(enabled = enabled, pressedScale = 0.98f, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = if (selected) safeAccent else fgColor.copy(alpha = 0.85f),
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
                tint = safeAccent,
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
    val isGlassStyle = !config.eInkFastMode && config.glassMode != GlassMode.PURE_PAPER
    val dialogCorner = remember(config.cornerRadiusStyle) {
        glassCornerRadius(GlassTier.SHEET, config.cornerRadiusStyle).coerceAtMost(24.dp)
    }
    val shape = remember(dialogCorner) { luminaShape(dialogCorner) }
    val borderBrush = remember(palette.isDark, palette.divider, isGlassStyle) {
        if (!isGlassStyle) {
            SolidColor(palette.divider)
        } else if (palette.isDark) {
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.28f),
                0.45f to Color.White.copy(alpha = 0.14f),
                1f to Color.White.copy(alpha = 0.08f)
            )
        } else {
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.94f),
                0.45f to Color.Black.copy(alpha = 0.08f),
                1f to Color.Black.copy(alpha = 0.12f)
            )
        }
    }
    val topSheenBrush = remember(palette.isDark, isGlassStyle) {
        if (!isGlassStyle) {
            null
        } else {
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (palette.isDark) 0.10f else 0.34f),
                0.24f to Color.Transparent
            )
        }
    }
    val bgAlpha = resolveOverlayGlassAlpha(config, palette.isDark)
    val dialogBgColor = palette.surface.copy(alpha = bgAlpha)
    val shadowColor = remember(palette.isDark) {
        if (palette.isDark) Color.Black.copy(alpha = 0.45f) else Color(0xFF0F172A).copy(alpha = 0.14f)
    }
    val animateEnter = !config.eInkFastMode && config.motionStyle != MotionStyle.OFF
    val enterScale = remember { Animatable(if (animateEnter) 0.93f else 1f) }
    val enterAlpha = remember { Animatable(if (animateEnter) 0f else 1f) }

    LaunchedEffect(Unit) {
        if (animateEnter) {
            launch { enterScale.animateTo(1f, LuminaMotion.transformSpring(config, dampingFluid = 0.78f, stiffness = 460f)) }
            launch { enterAlpha.animateTo(1f, LuminaMotion.alphaSpec(LuminaMotion.QUICK_MS, config)) }
        }
    }

    // 根治弹窗白雾盖字：透明 containerColor + 在 drawContent() 之前铺底色与顶缘高光，顶层仅保留极细 Stroke 描边
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            ApplyWindowBackgroundBlur(
                enabled = isGlassStyle && config.glassMode == GlassMode.LIQUID_BLUR,
                blurDp = config.glassBlurDp
            )
            confirmButton()
        },
        dismissButton = dismissButton,
        title = title,
        text = text,
        shape = shape,
        containerColor = Color.Transparent,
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
            .shadow(
                elevation = if (config.eInkFastMode) 0.dp else 18.dp,
                shape = shape,
                clip = false,
                ambientColor = shadowColor,
                spotColor = shadowColor
            )
            .clip(shape)
            .background(dialogBgColor)
            .then(if (topSheenBrush != null) Modifier.background(topSheenBrush) else Modifier)
            .border(0.8.dp, borderBrush, shape)
    )
}

@Composable
fun LuminaDialogCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val isGlassStyle = !config.eInkFastMode && config.glassMode != GlassMode.PURE_PAPER
    val shape = remember(config.cornerRadiusStyle) {
        luminaShape(glassCornerRadius(GlassTier.SHEET, config.cornerRadiusStyle).coerceAtMost(24.dp))
    }
    val borderBrush = remember(palette.isDark, palette.divider, isGlassStyle) {
        if (!isGlassStyle) {
            SolidColor(palette.divider)
        } else if (palette.isDark) {
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.28f),
                0.45f to Color.White.copy(alpha = 0.14f),
                1f to Color.White.copy(alpha = 0.08f)
            )
        } else {
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.94f),
                0.45f to Color.Black.copy(alpha = 0.08f),
                1f to Color.Black.copy(alpha = 0.12f)
            )
        }
    }
    val topSheenBrush = remember(palette.isDark, isGlassStyle) {
        if (!isGlassStyle) {
            null
        } else {
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (palette.isDark) 0.10f else 0.34f),
                0.24f to Color.Transparent
            )
        }
    }
    val bgAlpha = resolveOverlayGlassAlpha(config, palette.isDark)
    val animateEnter = !config.eInkFastMode && config.motionStyle != MotionStyle.OFF
    val enterScale = remember { Animatable(if (animateEnter) 0.93f else 1f) }
    val enterAlpha = remember { Animatable(if (animateEnter) 0f else 1f) }

    LaunchedEffect(Unit) {
        if (animateEnter) {
            launch { enterScale.animateTo(1f, LuminaMotion.transformSpring(config, dampingFluid = 0.78f, stiffness = 460f)) }
            launch { enterAlpha.animateTo(1f, LuminaMotion.alphaSpec(LuminaMotion.QUICK_MS, config)) }
        }
    }

    ApplyWindowBackgroundBlur(
        enabled = isGlassStyle && config.glassMode == GlassMode.LIQUID_BLUR,
        blurDp = config.glassBlurDp
    )

    Surface(
        modifier = modifier
            .graphicsLayer {
                val s = enterScale.value
                scaleX = s
                scaleY = s
                alpha = enterAlpha.value
            },
        shape = shape,
        color = palette.surface.copy(alpha = bgAlpha),
        tonalElevation = 0.dp,
        shadowElevation = if (config.eInkFastMode) 0.dp else 16.dp,
        border = BorderStroke(0.8.dp, borderBrush)
    ) {
        Box(
            modifier = if (topSheenBrush != null) {
                Modifier.background(topSheenBrush)
            } else {
                Modifier
            }
        ) {
            content()
        }
    }
}
