package com.luminaread.app.ui.glass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Shader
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
import androidx.compose.ui.draw.drawBehind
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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.colorControls
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import com.luminaread.app.data.prefs.BackdropTextureStyle
import com.luminaread.app.data.prefs.ControlSurfaceStyle
import com.luminaread.app.data.prefs.CornerRadiusStyle
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.GlassPresetProfiles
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
 * 四级「适中 · 错落 · 分层级」光学角色权重（告别满屏平权过满，也绝不一刀切砍成无光）：
 * - `CHROME`：悬浮主角（顶栏/底栏/弹窗）100% 满血直斜泛光与锋利边缘流光；
 * - `HERO`：页面唯一焦点卡（续读卡/今日阅读目标/当前状态总览）76% 精致吸睛；
 * - `CARD`：常规内容卡（设置入口/笔记/图表/书源）52% 温润通透、不抢文字；
 * - `TILE`：紧凑小宫格（2x2 指标卡/次级小卡）36% 轻盈琉璃，保留淡淡斜光与清晰折角亮边。
 */
enum class GlassOpticalRole(
    val sweepScale: Float,
    val rimScale: Float,
    val whitePeakScale: Float
) {
    CHROME(sweepScale = 1.00f, rimScale = 1.00f, whitePeakScale = 1.00f),
    HERO(sweepScale = 0.78f, rimScale = 0.88f, whitePeakScale = 0.84f),
    CARD(sweepScale = 0.56f, rimScale = 0.72f, whitePeakScale = 0.62f),
    TILE(sweepScale = 0.40f, rimScale = 0.58f, whitePeakScale = 0.48f)
}

internal fun resolveDefaultOpticalRole(tier: GlassTier): GlassOpticalRole = when (tier) {
    GlassTier.CHROME, GlassTier.SHEET -> GlassOpticalRole.CHROME
    GlassTier.CARD -> GlassOpticalRole.CARD
    GlassTier.PILL -> GlassOpticalRole.TILE
}

/**
 * 贴边玻璃容器的停靠边：
 * 底层仍使用四角等圆角 `RoundedCornerShape(r)`（100% 走 Skia 硬件 RRect 快路径，0 `SW Path Mask`），
 * 仅在贴边一侧外伸一个圆角半径并用纯 GPU `clipRect` 裁齐屏幕边缘，视觉完全贴边直切、其余三边阴影完整溢出。
 */
enum class GlassDockedEdge {
    TOP,
    BOTTOM,
    START,
    END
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
            val dx = (origin.x - myPos.x).roundToInt().toFloat()
            val dy = (origin.y - myPos.y).roundToInt().toFloat()
            withTransform({
                translate(left = dx, top = dy)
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
 * 全站统一底部悬浮导航栏安全避让高度（手机端自动叠加底栏与手势条高度，平板侧栏为 24.dp）。
 */
val LocalBottomBarClearance = compositionLocalOf { 24.dp }

/**
 * AGSL 液态玻璃 2.0 光学管线执行计划：
 * - `pureFrostOnText == true`：强制关闭 `vibrancy` 与 `lens`（100% 消除黑白正文抖动），保留定制菲涅尔亮边与纯净静态高斯模糊；
 * - `pureFrostOnText == false`：完整启用去灰活力调色，并严格按 `config.glassLensEnabled` 开关透镜折射与镜面高光；
 * - 按 [GlassTier] 拉开光学模糊矩阵：`PILL (0.65x)` < `CHROME (1.0x)` < `SHEET (1.25x)`。
 */
@androidx.compose.runtime.Immutable
data class GlassOpticalPlan(
    val enableVibrancy: Boolean,
    val enableLens: Boolean,
    val enableHighlight: Boolean,
    val effectiveBlurDp: Float
)

/**
 * 悬浮顶栏滚动自适应光学增量（严格遵循用户当前预设，静息态 0 强行覆写）：
 * - 清透水晶：静息 0 叠加（原汁原味 4~5dp / 6~8%），内容滚至顶栏下时平滑轻抬至 +4dp / +16%，仍一眼清透水晶；
 * - 均衡磨砂：静息 0 叠加（原汁原味 12~14dp / 42%），滚动仅轻稳 +2dp / +6%；
 * - 轻磨砂：滚动轻稳 +8%；
 * - 纯纸面 / 墨水屏：恒为 0。
 */
@androidx.compose.runtime.Immutable
data class FloatingHeaderOptics(
    val extraBlurDp: Float,
    val extraTintAlpha: Float
)

internal fun resolveFloatingHeaderOptics(
    config: ReaderConfig,
    isDark: Boolean,
    scrollOverlap: Float
): FloatingHeaderOptics {
    val overlap = scrollOverlap.coerceIn(0f, 1f)
    if (config.eInkFastMode || config.glassMode == GlassMode.PURE_PAPER || overlap <= 0.001f) {
        return FloatingHeaderOptics(extraBlurDp = 0f, extraTintAlpha = 0f)
    }
    return when (GlassPresetProfiles.resolveActivePresetId(config)) {
        GlassPresetProfiles.PRESET_CRYSTAL -> FloatingHeaderOptics(
            extraBlurDp = 4.0f * overlap,
            extraTintAlpha = (if (isDark) 0.16f else 0.16f) * overlap
        )
        GlassPresetProfiles.PRESET_BALANCED -> FloatingHeaderOptics(
            extraBlurDp = 2.0f * overlap,
            extraTintAlpha = (if (isDark) 0.05f else 0.06f) * overlap
        )
        GlassPresetProfiles.PRESET_LITE -> FloatingHeaderOptics(
            extraBlurDp = 0f,
            extraTintAlpha = (if (isDark) 0.07f else 0.08f) * overlap
        )
        else -> FloatingHeaderOptics(extraBlurDp = 0f, extraTintAlpha = 0f)
    }
}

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
            enableHighlight = false,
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
 * 液态玻璃 2.2 分层通透 Tint 透明度映射（解耦悬浮条与正文/卡片可读性）：
 * - 非阅读器悬浮 `CHROME`（底栏/侧栏/预览条）：解锁 `0.06f..0.90f` 完整清透水晶动态范围（6% 可真透苹果液态玻璃）；
 * - 阅读器 `PureFrost` 顶底栏与 `SHEET` / `CARD` 严格隔离高可读下限，不随底栏拉低而透字抖动。
 */
internal fun resolveAgslTintAlpha(
    tier: GlassTier,
    isDark: Boolean,
    pureFrostOnText: Boolean,
    config: ReaderConfig
): Float {
    val baseOpacity = config.glassOpacity.coerceIn(0.06f, 0.90f)
    val t = ((baseOpacity - 0.06f) / 0.84f).coerceIn(0f, 1f)
    val raw = if (pureFrostOnText) {
        when (tier) {
            GlassTier.CHROME -> (if (isDark) 0.34f else 0.32f) + 0.38f * t
            GlassTier.SHEET -> (if (isDark) 0.40f else 0.38f) + 0.38f * t
            GlassTier.PILL -> (if (isDark) 0.30f else 0.28f) + 0.36f * t
            GlassTier.CARD -> (if (isDark) 0.42f else 0.40f) + 0.36f * t
        }
    } else {
        when (tier) {
            GlassTier.CHROME -> (if (isDark) 0.08f else 0.06f) + 0.54f * t
            GlassTier.SHEET -> (if (isDark) 0.32f else 0.25f) + 0.41f * t
            GlassTier.PILL -> (if (isDark) 0.22f else 0.21f) + 0.38f * t
            GlassTier.CARD -> (if (isDark) 0.56f else 0.64f) + 0.32f * t
        }
    }
    return if (config.glassMode == GlassMode.LIQUID_BLUR && (pureFrostOnText || tier == GlassTier.SHEET) && config.glassBlurDp < 10f) {
        val lowBlurRatio = ((10f - config.glassBlurDp) / 6f).coerceIn(0f, 1f)
        val gentleFloor = (if (tier == GlassTier.PILL) 0.34f else 0.36f) + 0.14f * lowBlurRatio
        maxOf(raw, gentleFloor).coerceIn(0.06f, 0.92f)
    } else {
        raw.coerceIn(0.06f, 0.92f)
    }
}

/**
 * 按明暗主题、层级与阅读器 PureFrost 模式定制菲涅尔高光（零离屏 blurRadius 开销）。
 */
internal fun resolveGlassHighlight(
    tier: GlassTier,
    isDark: Boolean,
    pureFrostOnText: Boolean,
    lightAngle: Float = 45f
): Highlight {
    if (pureFrostOnText) {
        return if (isDark) {
            Highlight(
                width = 0.5.dp,
                blurRadius = 0.dp,
                alpha = 0.12f,
                style = HighlightStyle.Default(
                    color = Color.White.copy(alpha = 0.12f),
                    blendMode = BlendMode.SrcOver,
                    angle = 90f,
                    falloff = 1.4f
                )
            )
        } else {
            Highlight(
                width = 0.75.dp,
                blurRadius = 0.dp,
                alpha = 0.86f,
                style = HighlightStyle.Default(
                    color = Color.White.copy(alpha = 0.86f),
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
                GlassTier.PILL -> 0.65.dp
                GlassTier.CHROME -> 0.80.dp
                GlassTier.SHEET -> 0.75.dp
                GlassTier.CARD -> 0.60.dp
            },
            blurRadius = 0.dp,
            alpha = when (tier) {
                GlassTier.CHROME -> 0.62f
                GlassTier.PILL -> 0.52f
                GlassTier.SHEET -> 0.50f
                GlassTier.CARD -> 0.42f
            },
            style = HighlightStyle.Default(
                color = Color(0xFFEAF2FF).copy(alpha = 0.58f),
                blendMode = BlendMode.Plus,
                angle = lightAngle,
                falloff = 1.15f
            )
        )
    } else {
        Highlight(
            width = when (tier) {
                GlassTier.PILL -> 0.75.dp
                GlassTier.CHROME -> 0.90.dp
                GlassTier.SHEET -> 0.85.dp
                GlassTier.CARD -> 0.65.dp
            },
            blurRadius = 0.dp,
            alpha = when (tier) {
                GlassTier.CHROME -> 0.95f
                GlassTier.PILL -> 0.84f
                GlassTier.SHEET -> 0.86f
                GlassTier.CARD -> 0.72f
            },
            style = HighlightStyle.Default(
                color = Color.White.copy(alpha = 0.95f),
                blendMode = BlendMode.SrcOver,
                angle = lightAngle,
                falloff = 1.18f
            )
        )
    }
}

/**
 * 全站主卡片（`GlassTier.CARD`）零离屏开销四档材质通透度映射：
 * - 「清透水晶」：浅色 `0.54f..0.76f`（原生 8% 约 `0.55f`）/ 深色 `0.40f..0.64f`，自然透出底层氛围光晕或壁纸；
 * - 「均衡磨砂」：浅色 `0.74f..0.90f`（原生 42% 约 `0.81f`）/ 深色 `0.62f..0.80f`，温润柔雾苹果质感；
 * - 「轻磨砂」：浅色 `0.64f..0.88f` / 深色 `0.54f..0.78f`；
 * - 「纯纸面」/ 墨水屏：`1.0f` 纯净实体纸面。
 */
internal fun resolveCardSurfaceAlpha(
    config: ReaderConfig,
    isDark: Boolean
): Float {
    if (config.eInkFastMode || config.glassMode == GlassMode.PURE_PAPER) return 1f
    val baseOpacity = config.glassOpacity.coerceIn(0.06f, 0.90f)
    val t = ((baseOpacity - 0.06f) / 0.84f).coerceIn(0f, 1f)
    return when (GlassPresetProfiles.resolveActivePresetId(config)) {
        GlassPresetProfiles.PRESET_CRYSTAL -> if (isDark) 0.38f + 0.26f * t else 0.48f + 0.26f * t
        GlassPresetProfiles.PRESET_BALANCED -> if (isDark) 0.62f + 0.18f * t else 0.76f + 0.14f * t
        GlassPresetProfiles.PRESET_LITE -> if (isDark) 0.50f + 0.22f * t else 0.56f + 0.24f * t
        else -> 1f
    }.coerceIn(0.36f, 1f)
}

/**
 * 三档玻璃预设对应的内容卡片空间转角聚光梯度强度（彻底解放「均衡磨砂」「轻磨砂」的立体水晶棱光）：
 * - 清透水晶：1.00f 满血璀璨水晶；
 * - 均衡磨砂：0.78f 温润饱满丝光折射；
 * - 轻磨砂：0.56f 轻盈微光；
 * - 纯纸面 / 墨水屏：0f 纯净无光。
 */
internal fun resolveCardOpticalGlintIntensity(config: ReaderConfig): Float {
    if (config.eInkFastMode || config.glassMode == GlassMode.PURE_PAPER) return 0f
    val base = when (GlassPresetProfiles.resolveActivePresetId(config)) {
        GlassPresetProfiles.PRESET_CRYSTAL -> 1.00f
        GlassPresetProfiles.PRESET_BALANCED -> 0.78f
        GlassPresetProfiles.PRESET_LITE -> 0.56f
        else -> 0f
    }
    return (base * resolveEffectiveLightFieldMultiplier(config)).coerceIn(0f, 1.85f)
}

/**
 * 综合光场档位（柔和/标准/璀璨）与用户连续强度滑块的最终倍率。
 */
internal fun resolveEffectiveLightFieldMultiplier(config: ReaderConfig): Float {
    if (config.eInkFastMode || config.glassMode == GlassMode.PURE_PAPER) return 0f
    return (config.glassLightFieldTier.multiplier * config.glassLightIntensity.coerceIn(0.40f, 1.65f))
        .coerceIn(0.25f, 1.95f)
}

/**
 * 「沁彩宝石」光学提亮去灰引擎：
 * 对偏暗/低明度强调色做 HSL 提纯增明，确保叠在浅纸/暖纸上呈现出晶莹通透的宝石果冻彩光，
 * 彻底告别过去深棕/深绿半透明平铺发灰发闷的观感。
 */
/**
 * 「沁彩宝石」纯 Kotlin 零分配光学提亮去灰引擎（不依赖 Android ColorUtils，真机与 JVM 单测 100% 行为一致）：
 * 对偏暗/低明度强调色做 HSL 提纯增明，确保叠在浅纸/暖纸上呈现出晶莹通透的宝石果冻彩光，
 * 彻底告别过去深棕/深绿半透明平铺发灰发闷的观感。
 */
internal fun opticallyBrightenGemAccent(accent: Color, isDark: Boolean): Color {
    val r = accent.red
    val g = accent.green
    val b = accent.blue
    val maxC = maxOf(r, g, b)
    val minC = minOf(r, g, b)
    val delta = maxC - minC
    var l = (maxC + minC) * 0.5f
    var s = if (delta <= 0.0001f) {
        0f
    } else {
        delta / (1f - abs(2f * l - 1f)).coerceAtLeast(0.0001f)
    }
    val h = when {
        delta <= 0.0001f -> 0f
        maxC == r -> 60f * (((g - b) / delta) % 6f)
        maxC == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }

    if (s < 0.08f) {
        l = if (isDark) l.coerceIn(0.58f, 0.86f) else l.coerceIn(0.36f, 0.52f)
    } else if (isDark) {
        // v3.3.1 去荧光光学釉色提纯：收敛过高数码饱和度，呈现清润宝石光泽
        s = (s * 0.96f).coerceIn(0.40f, 0.78f)
        l = l.coerceIn(0.62f, 0.76f)
    } else {
        s = (s * 0.94f).coerceIn(0.36f, 0.72f)
        l = l.coerceIn(0.50f, 0.64f)
    }

    val c = (1f - abs(2f * l - 1f)) * s
    val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
    val m = l - c * 0.5f
    val (r1, g1, b1) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(
        red = (r1 + m).coerceIn(0f, 1f),
        green = (g1 + m).coerceIn(0f, 1f),
        blue = (b1 + m).coerceIn(0f, 1f),
        alpha = 1f
    )
}

/**
 * 弹窗 / 下拉菜单 / Toast 高遮盖纯净材质不透明度（根治壁纸/正文/封面之上透字叠影）：
 * - 浅色锁定 0.97f~0.985f，深色锁定 0.96f~0.98f；
 * - 纯纸面 / 墨水屏回退 1.0f。
 */
internal fun resolveOverlayGlassAlpha(
    config: ReaderConfig,
    isDark: Boolean
): Float {
    if (config.eInkFastMode || config.glassMode == GlassMode.PURE_PAPER) return 1f
    val t = ((config.glassOpacity.coerceIn(0.06f, 0.90f) - 0.06f) / 0.84f).coerceIn(0f, 1f)
    return if (isDark) {
        0.96f + 0.02f * t
    } else {
        0.97f + 0.015f * t
    }
}

/**
 * 统一 Apple 双流派与强调色光学渲染令牌（v3.2.2）：
 * - 彻底去除 2010 年代“上半白下半黑”塑料反光渐变；
 * - 全站分段器、选中胶囊、悬浮导航滑块统一联动 [ControlSurfaceStyle]（留白浮片 / 轻彩琉璃），
 *   并内置 WCAG >= 4.5 对比度保护与极端同极性强调色兜底。
 */
@Immutable
data class AccentGlazeStyle(
    val fillBrush: Brush,
    val specularBrush: Brush,
    val borderBrush: Brush,
    val contentColor: Color,
    val shadowElevation: Dp,
    val ambientShadowColor: Color,
    val spotShadowColor: Color
)

/**
 * 四档玻璃材质感知轨道 / 搜索框 / 轻量胶囊底衬样式（纯 GPU 零额外离屏 FBO，满血 120Hz）：
 * 供 `GlassSegmentedControl`、`GlassSlidingPillRow`、`LuminaSingleLineSearchBar`、`LuminaTextField` 与顶栏胶囊统一消费。
 */
@Immutable
data class ControlTrackStyle(
    val containerBrush: Brush,
    val borderBrush: Brush,
    val borderWidth: Dp
)

fun resolveControlTrackStyle(
    config: ReaderConfig,
    isDark: Boolean,
    surfaceColor: Color,
    surfaceVariantColor: Color,
    dividerColor: Color,
    focused: Boolean = false,
    accentColor: Color = Color.Unspecified,
    insideContainer: Boolean = false
): ControlTrackStyle {
    val flatSurface = config.eInkFastMode || config.glassMode == GlassMode.PURE_PAPER
    val hasFocusAccent = focused && accentColor != Color.Unspecified
    if (flatSurface) {
        val fill = if (isDark) {
            Color.White.copy(alpha = if (focused) 0.16f else 0.12f)
        } else {
            Color(0xFF0F172A).copy(alpha = if (focused) 0.06f else 0.095f)
        }
        val border = when {
            hasFocusAccent -> accentColor
            isDark -> Color.White.copy(alpha = 0.18f)
            else -> Color(0xFF0F172A).copy(alpha = 0.15f)
        }
        return ControlTrackStyle(
            containerBrush = SolidColor(fill),
            borderBrush = SolidColor(border),
            borderWidth = if (focused) 1.15.dp else 0.6.dp
        )
    }

    // 浅色玻璃大卡片内部凹槽：采用通透雕琢微暗内凹玻璃槽，告别发闷死灰与「白卡套白槽」
    if (insideContainer && !isDark) {
        val activePresetId = GlassPresetProfiles.resolveActivePresetId(config)
        val topAlpha = when {
            focused -> 0.045f
            activePresetId == GlassPresetProfiles.PRESET_CRYSTAL -> 0.072f
            activePresetId == GlassPresetProfiles.PRESET_BALANCED -> 0.068f
            else -> 0.064f
        }
        val botAlpha = when {
            focused -> 0.032f
            activePresetId == GlassPresetProfiles.PRESET_CRYSTAL -> 0.046f
            else -> 0.050f
        }
        val container = Brush.verticalGradient(
            0f to Color(0xFF0F172A).copy(alpha = topAlpha),
            1f to Color(0xFF0F172A).copy(alpha = botAlpha)
        )
        val border = if (hasFocusAccent) {
            SolidColor(accentColor)
        } else {
            Brush.verticalGradient(
                0f to Color(0xFF0F172A).copy(alpha = 0.055f),
                0.55f to Color(0xFF0F172A).copy(alpha = 0.02f),
                1f to Color.White.copy(alpha = 0.64f)
            )
        }
        return ControlTrackStyle(container, border, if (focused) 1.15.dp else 0.55.dp)
    }

    val activePresetId = GlassPresetProfiles.resolveActivePresetId(config)
    return when (activePresetId) {
        GlassPresetProfiles.PRESET_CRYSTAL -> {
            if (isDark) {
                val container = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = if (focused) 0.145f else 0.095f),
                    1f to Color.White.copy(alpha = if (focused) 0.09f else 0.055f)
                )
                val border = if (hasFocusAccent) {
                    SolidColor(accentColor)
                } else {
                    Brush.verticalGradient(
                        0f to Color(0xFFEAF2FF).copy(alpha = 0.26f),
                        0.5f to Color.White.copy(alpha = 0.09f),
                        1f to Color.White.copy(alpha = 0.05f)
                    )
                }
                ControlTrackStyle(container, border, if (focused) 1.15.dp else 0.7.dp)
            } else {
                val topAlpha = if (focused) 0.72f else 0.42f
                val botAlpha = if (focused) 0.64f else 0.29f
                val container = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = topAlpha),
                    1f to lerp(Color.White, surfaceColor, 0.22f).copy(alpha = botAlpha)
                )
                val border = if (hasFocusAccent) {
                    SolidColor(accentColor)
                } else {
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.92f),
                        0.52f to Color.White.copy(alpha = 0.40f),
                        1f to Color(0xFF0F172A).copy(alpha = 0.11f)
                    )
                }
                ControlTrackStyle(container, border, if (focused) 1.15.dp else 0.75.dp)
            }
        }

        GlassPresetProfiles.PRESET_BALANCED -> {
            if (isDark) {
                val container = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = if (focused) 0.16f else 0.115f),
                    1f to Color.White.copy(alpha = if (focused) 0.11f else 0.08f)
                )
                val border = if (hasFocusAccent) {
                    SolidColor(accentColor)
                } else {
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.20f),
                        1f to Color.White.copy(alpha = 0.07f)
                    )
                }
                ControlTrackStyle(container, border, if (focused) 1.15.dp else 0.65.dp)
            } else {
                val container = Brush.verticalGradient(
                    0f to lerp(surfaceColor, Color.White, 0.36f).copy(alpha = if (focused) 0.84f else 0.62f),
                    1f to lerp(surfaceVariantColor, Color.White, 0.14f).copy(alpha = if (focused) 0.78f else 0.52f)
                )
                val border = if (hasFocusAccent) {
                    SolidColor(accentColor)
                } else {
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.78f),
                        0.5f to dividerColor.copy(alpha = 0.42f),
                        1f to Color(0xFF0F172A).copy(alpha = 0.09f)
                    )
                }
                ControlTrackStyle(container, border, if (focused) 1.15.dp else 0.65.dp)
            }
        }

        else -> {
            val fill = if (isDark) {
                Color.White.copy(alpha = if (focused) 0.14f else 0.10f)
            } else {
                surfaceVariantColor.copy(alpha = if (focused) 0.78f else 0.56f)
            }
            val border = when {
                hasFocusAccent -> accentColor
                isDark -> Color.White.copy(alpha = 0.13f)
                else -> dividerColor.copy(alpha = 0.66f)
            }
            ControlTrackStyle(SolidColor(fill), SolidColor(border), if (focused) 1.15.dp else 0.6.dp)
        }
    }
}

object AccentGlazeTokens {

    /**
     * 饱和态高对比自动反色文字：
     * 亮色强调色（含雪白，lum > 0.56f）自动切深墨黑，其余切纯净亮白。
     */
    fun saturatedContentColor(accent: Color): Color {
        return if (accent.luminance() > 0.56f) Color(0xFF18181B) else Color(0xFFFDFDFD)
    }

    /**
     * 计算柔和浅底/轻彩琉璃底面上的高对比强调色前景色（确保 WCAG >= 4.5:1）。
     */
    internal fun highContrastAccentOn(
        accent: Color,
        estimatedBg: Color,
        isDark: Boolean,
        textPrimary: Color
    ): Color {
        val lum = accent.luminance()
        val isLightAccent = lum > 0.72f
        val isDarkAccent = lum < 0.08f
        return if (isDark) {
            when {
                isDarkAccent -> Color(0xFFF5F7FA)
                isLightAccent -> Color.White
                ReaderThemes.contrastRatio(accent, estimatedBg) >= 4.5f -> accent
                else -> {
                    val lifted = lerp(accent, Color.White, 0.24f)
                    if (ReaderThemes.contrastRatio(lifted, estimatedBg) >= 4.5f) {
                        lifted
                    } else {
                        val liftedMore = lerp(accent, Color.White, 0.45f)
                        if (ReaderThemes.contrastRatio(liftedMore, estimatedBg) >= 4.5f) liftedMore else Color.White
                    }
                }
            }
        } else {
            when {
                isLightAccent -> if (ReaderThemes.contrastRatio(textPrimary, estimatedBg) >= 4.5f) textPrimary else Color(0xFF18181B)
                ReaderThemes.contrastRatio(accent, estimatedBg) >= 4.5f -> accent
                else -> {
                    val deepened = lerp(accent, Color.Black, 0.18f)
                    if (ReaderThemes.contrastRatio(deepened, estimatedBg) >= 4.5f) {
                        deepened
                    } else {
                        val deepenedMore = lerp(accent, Color.Black, 0.36f)
                        when {
                            ReaderThemes.contrastRatio(deepenedMore, estimatedBg) >= 4.5f -> deepenedMore
                            ReaderThemes.contrastRatio(textPrimary, estimatedBg) >= 4.5f -> textPrimary
                            else -> Color(0xFF18181B)
                        }
                    }
                }
            }
        }
    }

    /**
     * 饱和强调态（主动作按钮/强高亮徽标）：
     * 彻底清除老式塑料白顶反光，仅留极纯净哑光（≤3% 极微纵深）+ 0.5dp 极淡顶丝。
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
                        Color.Black.copy(alpha = 0.18f)
                    } else {
                        lerp(accent, Color.Black, 0.12f)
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
                0f to Color(0xFF232326),
                1f to Color(0xFF1A1A1D)
            )
            !isDark && isLightAccent -> Brush.verticalGradient(
                0f to Color(0xFFFFFFFF),
                1f to Color(0xFFF6F6F9)
            )
            isDark && isLightAccent -> Brush.verticalGradient(
                0f to Color(0xFFF7F7FA),
                1f to Color(0xFFEEEFF3)
            )
            else -> Brush.verticalGradient(
                0f to lerp(accent, Color.White, 0.03f),
                1f to lerp(accent, Color.Black, 0.03f)
            )
        }

        val borderBrush = Brush.verticalGradient(
            0f to Color.White.copy(
                alpha = when {
                    isLightAccent -> 0.55f
                    isDark -> 0.16f
                    else -> 0.20f
                }
            ),
            0.35f to Color.Transparent,
            1f to if (isLightAccent) {
                Color(0xFF0F172A).copy(alpha = 0.08f)
            } else {
                Color.Black.copy(alpha = 0.06f)
            }
        )

        return AccentGlazeStyle(
            fillBrush = fillBrush,
            specularBrush = SolidColor(Color.Transparent),
            borderBrush = borderBrush,
            contentColor = contentColor,
            shadowElevation = 1.dp,
            ambientShadowColor = accent.copy(alpha = if (isDark) 0.14f else 0.10f),
            spotShadowColor = accent.copy(alpha = if (isDark) 0.16f else 0.10f)
        )
    }

    /**
     * 分段选择器滑块双流派令牌（`GlassSegmentedControl`）：
     * - `FLOATING_WHITE`（清透水滴）：无色高透水晶凝珠（极透水润中段 + 顶缘镜面高光弧 + 底部冷折射轮廓，文字以高对比强调色点亮）；
     * - `TINTED_GLAZE`（沁彩宝石）：光学提亮去灰的晶莹宝石琉璃（清透宝石内芯 + 内部柔和彩光辉晕 + 晶亮高光棱边）。
     */
    fun segmentedThumb(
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
        val flatSurface = config.eInkFastMode || config.glassMode == GlassMode.PURE_PAPER

        if (config.controlSurfaceStyle == ControlSurfaceStyle.FLOATING_WHITE) {
            if (flatSurface) {
                val fillColor = if (isDark) {
                    lerp(baseSurface, Color.White, 0.11f)
                } else {
                    lerp(Color.White, baseSurface, 0.06f)
                }
                val contentColor = highContrastAccentOn(accent, fillColor, isDark, textPrimary)
                val flatBorder = if (isDark) Color.White.copy(alpha = 0.14f) else Color(0xFF2B2620).copy(alpha = 0.11f)
                return AccentGlazeStyle(
                    fillBrush = SolidColor(fillColor),
                    specularBrush = SolidColor(Color.Transparent),
                    borderBrush = SolidColor(flatBorder),
                    contentColor = contentColor,
                    shadowElevation = 0.dp,
                    ambientShadowColor = Color.Transparent,
                    spotShadowColor = Color.Transparent
                )
            }
            val isCrystal = GlassPresetProfiles.resolveActivePresetId(config) == GlassPresetProfiles.PRESET_CRYSTAL
            if (!isDark) {
                // v3.2.9 清透水滴滑块：告别不透明白块，通透水润凝珠 + 锐利镜面顶弧 + 强调色高对比点亮文字
                val fillBrush = if (isCrystal) {
                    Brush.verticalGradient(
                        0.00f to Color.White.copy(alpha = 0.46f),
                        0.38f to Color.White.copy(alpha = 0.13f),
                        0.76f to Color.White.copy(alpha = 0.22f),
                        1.00f to lerp(Color.White, accent, 0.06f).copy(alpha = 0.36f)
                    )
                } else {
                    Brush.verticalGradient(
                        0.00f to Color.White.copy(alpha = 0.62f),
                        0.46f to Color.White.copy(alpha = 0.28f),
                        1.00f to lerp(Color.White, accent, 0.045f).copy(alpha = 0.44f)
                    )
                }
                val specularBrush = Brush.verticalGradient(
                    0.00f to Color.White.copy(alpha = if (isCrystal) 0.78f else 0.60f),
                    0.22f to Color.White.copy(alpha = if (isCrystal) 0.18f else 0.11f),
                    0.46f to Color.Transparent,
                    0.82f to Color.Transparent,
                    1.00f to Color(0xFF0F172A).copy(alpha = if (isCrystal) 0.085f else 0.06f)
                )
                val borderBrush = Brush.verticalGradient(
                    0.00f to Color.White.copy(alpha = 0.98f),
                    0.36f to Color.White.copy(alpha = if (isCrystal) 0.44f else 0.36f),
                    0.74f to Color(0xFF0F172A).copy(alpha = 0.08f),
                    1.00f to Color(0xFF0F172A).copy(alpha = 0.17f)
                )
                val estimatedBg = lerp(baseSurface, Color.White, if (isCrystal) 0.30f else 0.44f)
                val contentColor = highContrastAccentOn(accent, estimatedBg, isDark = false, textPrimary = textPrimary)
                return AccentGlazeStyle(
                    fillBrush = fillBrush,
                    specularBrush = specularBrush,
                    borderBrush = borderBrush,
                    contentColor = contentColor,
                    shadowElevation = 0.dp,
                    ambientShadowColor = Color.Transparent,
                    spotShadowColor = Color.Transparent
                )
            } else {
                val fillBrush = Brush.verticalGradient(
                    0.00f to Color(0xFFF2F8FF).copy(alpha = if (isCrystal) 0.18f else 0.21f),
                    0.48f to Color.White.copy(alpha = if (isCrystal) 0.055f else 0.09f),
                    1.00f to lerp(Color.White, accent, 0.10f).copy(alpha = if (isCrystal) 0.12f else 0.15f)
                )
                val specularBrush = Brush.verticalGradient(
                    0.00f to Color(0xFFEAF4FF).copy(alpha = if (isCrystal) 0.28f else 0.22f),
                    0.30f to Color.Transparent,
                    0.82f to Color.Transparent,
                    1.00f to Color.Black.copy(alpha = 0.16f)
                )
                val borderBrush = Brush.verticalGradient(
                    0.00f to Color(0xFFEAF4FF).copy(alpha = 0.44f),
                    0.44f to Color.White.copy(alpha = 0.11f),
                    1.00f to Color.Black.copy(alpha = 0.24f)
                )
                val estimatedBg = lerp(baseSurface, Color.White, 0.16f)
                val contentColor = highContrastAccentOn(accent, estimatedBg, isDark = true, textPrimary = textPrimary)
                return AccentGlazeStyle(
                    fillBrush = fillBrush,
                    specularBrush = specularBrush,
                    borderBrush = borderBrush,
                    contentColor = contentColor,
                    shadowElevation = 0.dp,
                    ambientShadowColor = Color.Transparent,
                    spotShadowColor = Color.Transparent
                )
            }
        }

        // v3.3.1 沁彩宝石「水润焦散琉璃」重塑：极清透水润中芯 + 顶部锐利镜面弧光 + 底部/边缘凝结宝石彩光焦散，彻底告别塑料膜感
        val gem = opticallyBrightenGemAccent(accent, isDark)
        val bodyTopColor = when {
            isDark && isDarkAccent -> Color.White.copy(alpha = 0.20f)
            !isDark && isLightAccent -> Color(0xFF1F2328).copy(alpha = 0.12f)
            isDark -> lerp(gem, Color.White, 0.36f).copy(alpha = 0.27f)
            else -> lerp(Color.White, gem, 0.24f).copy(alpha = 0.36f)
        }
        val bodyMidColor = when {
            isDark && isDarkAccent -> Color.White.copy(alpha = 0.08f)
            !isDark && isLightAccent -> Color(0xFF1F2328).copy(alpha = 0.06f)
            isDark -> gem.copy(alpha = 0.085f)
            else -> gem.copy(alpha = 0.065f)
        }
        val bodyBottomColor = when {
            isDark && isDarkAccent -> Color.White.copy(alpha = 0.16f)
            !isDark && isLightAccent -> Color(0xFF1F2328).copy(alpha = 0.11f)
            isDark -> lerp(gem, Color.White, 0.16f).copy(alpha = 0.24f)
            else -> lerp(gem, Color.White, 0.12f).copy(alpha = 0.20f)
        }
        val estimatedBg = if (isDark) {
            lerp(baseSurface, gem, 0.34f)
        } else {
            lerp(baseSurface, accent, 0.26f)
        }
        val contentColor = highContrastAccentOn(accent, estimatedBg, isDark, textPrimary)
        val fillBrush = if (flatSurface) {
            SolidColor(bodyMidColor)
        } else {
            Brush.verticalGradient(
                0.00f to bodyTopColor,
                0.42f to bodyMidColor,
                1.00f to bodyBottomColor
            )
        }
        val specularBrush = if (flatSurface) {
            SolidColor(Color.Transparent)
        } else {
            Brush.verticalGradient(
                0.00f to Color.White.copy(alpha = if (isDark) 0.32f else 0.68f),
                0.22f to Color.White.copy(alpha = if (isDark) 0.07f else 0.16f),
                0.48f to Color.Transparent,
                0.74f to Color.Transparent,
                1.00f to gem.copy(alpha = if (isDark) 0.26f else 0.22f)
            )
        }
        val borderBrush = when {
            flatSurface && isDark && isDarkAccent -> SolidColor(Color.White.copy(alpha = 0.24f))
            flatSurface && !isDark && isLightAccent -> SolidColor(Color(0xFF1F2328).copy(alpha = 0.20f))
            flatSurface -> SolidColor(accent.copy(alpha = if (isDark) 0.34f else 0.26f))
            isDark && isDarkAccent -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.40f),
                0.48f to Color.White.copy(alpha = 0.10f),
                1f to Color.White.copy(alpha = 0.22f)
            )
            !isDark && isLightAccent -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.78f),
                0.50f to Color(0xFF1F2328).copy(alpha = 0.10f),
                1f to Color(0xFF1F2328).copy(alpha = 0.20f)
            )
            else -> Brush.verticalGradient(
                0.00f to lerp(gem, Color.White, if (isDark) 0.62f else 0.82f).copy(alpha = if (isDark) 0.62f else 0.92f),
                0.46f to gem.copy(alpha = if (isDark) 0.16f else 0.14f),
                1.00f to gem.copy(alpha = if (isDark) 0.42f else 0.34f)
            )
        }
        return AccentGlazeStyle(
            fillBrush = fillBrush,
            specularBrush = specularBrush,
            borderBrush = borderBrush,
            contentColor = contentColor,
            shadowElevation = 0.dp,
            ambientShadowColor = Color.Transparent,
            spotShadowColor = Color.Transparent
        )
    }

    /**
     * 选中胶囊双流派令牌（`GlassPill` / `GlassSlidingPillRow`）：
     * - `FLOATING_WHITE`（清透水滴）：高透水晶水滴胶囊 + 高对比强调色加粗字；
     * - `TINTED_GLAZE`（沁彩宝石）：光学提亮通透宝石琉璃 + 晶亮高光棱 + 清晰强调色字。
     */
    fun selectedPill(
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
        val flatSurface = config.eInkFastMode || config.glassMode == GlassMode.PURE_PAPER

        if (config.controlSurfaceStyle == ControlSurfaceStyle.FLOATING_WHITE) {
            if (flatSurface) {
                val flatFill = if (isDark) {
                    lerp(baseSurface, accent, 0.18f)
                } else {
                    lerp(baseSurface, accent, 0.10f)
                }
                val contentColor = highContrastAccentOn(accent, flatFill, isDark = isDark, textPrimary = textPrimary)
                val flatBorder = if (isDark) accent.copy(alpha = 0.30f) else accent.copy(alpha = 0.22f)
                return AccentGlazeStyle(
                    fillBrush = SolidColor(flatFill),
                    specularBrush = SolidColor(Color.Transparent),
                    borderBrush = SolidColor(flatBorder),
                    contentColor = contentColor,
                    shadowElevation = 0.dp,
                    ambientShadowColor = Color.Transparent,
                    spotShadowColor = Color.Transparent
                )
            }
            val isCrystal = GlassPresetProfiles.resolveActivePresetId(config) == GlassPresetProfiles.PRESET_CRYSTAL
            if (!isDark) {
                val fillBrush = if (isCrystal) {
                    Brush.verticalGradient(
                        0.00f to Color.White.copy(alpha = 0.44f),
                        0.42f to Color.White.copy(alpha = 0.14f),
                        1.00f to lerp(Color.White, accent, 0.07f).copy(alpha = 0.34f)
                    )
                } else {
                    Brush.verticalGradient(
                        0.00f to Color.White.copy(alpha = 0.58f),
                        0.48f to Color.White.copy(alpha = 0.26f),
                        1.00f to lerp(Color.White, accent, 0.055f).copy(alpha = 0.42f)
                    )
                }
                val specularBrush = Brush.verticalGradient(
                    0.00f to Color.White.copy(alpha = if (isCrystal) 0.68f else 0.50f),
                    0.28f to Color.White.copy(alpha = if (isCrystal) 0.14f else 0.08f),
                    0.50f to Color.Transparent
                )
                val estimatedBg = lerp(baseSurface, Color.White, if (isCrystal) 0.28f else 0.42f)
                val contentColor = highContrastAccentOn(accent, estimatedBg, isDark = false, textPrimary = textPrimary)
                val borderBrush = Brush.verticalGradient(
                    0.00f to Color.White.copy(alpha = 0.98f),
                    0.42f to Color.White.copy(alpha = if (isCrystal) 0.38f else 0.30f),
                    1.00f to Color(0xFF0F172A).copy(alpha = 0.145f)
                )
                return AccentGlazeStyle(
                    fillBrush = fillBrush,
                    specularBrush = specularBrush,
                    borderBrush = borderBrush,
                    contentColor = contentColor,
                    shadowElevation = 1.5.dp,
                    ambientShadowColor = Color(0xFF0F172A).copy(alpha = 0.07f),
                    spotShadowColor = Color(0xFF0F172A).copy(alpha = 0.11f)
                )
            }
            val fillBrush = Brush.verticalGradient(
                0.00f to Color(0xFFF2F8FF).copy(alpha = if (isCrystal) 0.17f else 0.20f),
                0.48f to Color.White.copy(alpha = if (isCrystal) 0.055f else 0.09f),
                1.00f to lerp(Color.White, accent, 0.10f).copy(alpha = if (isCrystal) 0.12f else 0.15f)
            )
            val specularBrush = Brush.verticalGradient(
                0.00f to Color(0xFFEAF4FF).copy(alpha = if (isCrystal) 0.28f else 0.20f),
                0.34f to Color.Transparent
            )
            val estimatedBg = lerp(baseSurface, Color.White, 0.16f)
            val contentColor = highContrastAccentOn(accent, estimatedBg, isDark = true, textPrimary = textPrimary)
            val borderBrush = Brush.verticalGradient(
                0.00f to Color(0xFFEAF4FF).copy(alpha = 0.40f),
                0.46f to Color.White.copy(alpha = 0.10f),
                1.00f to Color.Black.copy(alpha = 0.18f)
            )
            return AccentGlazeStyle(
                fillBrush = fillBrush,
                specularBrush = specularBrush,
                borderBrush = borderBrush,
                contentColor = contentColor,
                shadowElevation = 1.5.dp,
                ambientShadowColor = Color.Black.copy(alpha = 0.22f),
                spotShadowColor = Color.Black.copy(alpha = 0.28f)
            )
        }

        // TINTED_GLAZE（v3.3.1 水润焦散琉璃胶囊）：清透水润中芯 + 顶部锐利镜弧 + 底部宝石焦散内辉光
        val gem = opticallyBrightenGemAccent(accent, isDark)
        val bodyTop = when {
            isDark && isDarkAccent -> Color.White.copy(alpha = 0.20f)
            !isDark && isLightAccent -> Color(0xFF1F2328).copy(alpha = 0.12f)
            isDark -> lerp(gem, Color.White, 0.36f).copy(alpha = 0.27f)
            else -> lerp(Color.White, gem, 0.24f).copy(alpha = 0.36f)
        }
        val bodyMid = when {
            isDark && isDarkAccent -> Color.White.copy(alpha = 0.08f)
            !isDark && isLightAccent -> Color(0xFF1F2328).copy(alpha = 0.06f)
            isDark -> gem.copy(alpha = 0.085f)
            else -> gem.copy(alpha = 0.065f)
        }
        val bodyBot = when {
            isDark && isDarkAccent -> Color.White.copy(alpha = 0.16f)
            !isDark && isLightAccent -> Color(0xFF1F2328).copy(alpha = 0.11f)
            isDark -> lerp(gem, Color.White, 0.16f).copy(alpha = 0.24f)
            else -> lerp(gem, Color.White, 0.12f).copy(alpha = 0.20f)
        }
        val estimatedBg = if (isDark) {
            lerp(baseSurface, gem, 0.34f)
        } else {
            lerp(baseSurface, accent, 0.26f)
        }
        val contentColor = highContrastAccentOn(accent, estimatedBg, isDark, textPrimary)
        val fillBrush = if (flatSurface) {
            SolidColor(bodyMid)
        } else {
            Brush.verticalGradient(0f to bodyTop, 0.42f to bodyMid, 1f to bodyBot)
        }
        val specularBrush = if (flatSurface) {
            SolidColor(Color.Transparent)
        } else {
            Brush.verticalGradient(
                0.00f to Color.White.copy(alpha = if (isDark) 0.32f else 0.68f),
                0.24f to Color.White.copy(alpha = if (isDark) 0.07f else 0.16f),
                0.48f to Color.Transparent,
                0.74f to Color.Transparent,
                1.00f to gem.copy(alpha = if (isDark) 0.26f else 0.22f)
            )
        }
        val borderBrush = when {
            flatSurface && isDark && isDarkAccent -> SolidColor(Color.White.copy(alpha = 0.24f))
            flatSurface && !isDark && isLightAccent -> SolidColor(Color(0xFF1F2328).copy(alpha = 0.18f))
            flatSurface -> SolidColor(accent.copy(alpha = if (isDark) 0.36f else 0.30f))
            isDark && isDarkAccent -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.40f),
                0.50f to Color.White.copy(alpha = 0.10f),
                1f to Color.White.copy(alpha = 0.22f)
            )
            !isDark && isLightAccent -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.78f),
                0.50f to Color(0xFF1F2328).copy(alpha = 0.10f),
                1f to Color(0xFF1F2328).copy(alpha = 0.20f)
            )
            else -> Brush.verticalGradient(
                0.00f to lerp(gem, Color.White, if (isDark) 0.62f else 0.82f).copy(alpha = if (isDark) 0.62f else 0.92f),
                0.46f to gem.copy(alpha = if (isDark) 0.16f else 0.14f),
                1.00f to gem.copy(alpha = if (isDark) 0.42f else 0.34f)
            )
        }
        return AccentGlazeStyle(
            fillBrush = fillBrush,
            specularBrush = specularBrush,
            borderBrush = borderBrush,
            contentColor = contentColor,
            shadowElevation = if (flatSurface) 0.dp else 1.5.dp,
            ambientShadowColor = gem.copy(alpha = if (isDark) 0.18f else 0.14f),
            spotShadowColor = gem.copy(alpha = if (isDark) 0.24f else 0.18f)
        )
    }

    /**
     * 底部悬浮导航栏、平板侧栏与设置分类大滑块双流派令牌（WCAG >= 4.5 对比度保护）：
     * - `FLOATING_WHITE`（清透水滴）：高透水晶水滴 + 强调色激活图标/文字；
     * - `TINTED_GLAZE`（沁彩宝石）：光学提亮通透宝石水滴 + 晶亮棱边 + 强调色激活图标。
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
        val flatSurface = config.eInkFastMode || config.glassMode == GlassMode.PURE_PAPER

        if (config.controlSurfaceStyle == ControlSurfaceStyle.FLOATING_WHITE) {
            if (flatSurface) {
                // 纯纸面导航胶囊：告别突兀白方块与生硬黑框，改用温润出版纸墨淡色胶囊 + 极细强调色压边
                val flatFill = if (isDark) {
                    lerp(baseSurface, accent, 0.20f)
                } else {
                    lerp(lerp(baseSurface, Color.White, 0.45f), accent, 0.11f)
                }
                val contentColor = highContrastAccentOn(accent, flatFill, isDark = isDark, textPrimary = textPrimary)
                val flatBorder = if (isDark) accent.copy(alpha = 0.28f) else accent.copy(alpha = 0.18f)
                return AccentGlazeStyle(
                    fillBrush = SolidColor(flatFill),
                    specularBrush = SolidColor(Color.Transparent),
                    borderBrush = SolidColor(flatBorder),
                    contentColor = contentColor,
                    shadowElevation = 0.dp,
                    ambientShadowColor = Color.Transparent,
                    spotShadowColor = Color.Transparent
                )
            }
            val isCrystal = GlassPresetProfiles.resolveActivePresetId(config) == GlassPresetProfiles.PRESET_CRYSTAL
            if (!isDark) {
                val fillBrush = if (isCrystal) {
                    Brush.verticalGradient(
                        0.00f to Color.White.copy(alpha = 0.42f),
                        0.42f to Color.White.copy(alpha = 0.12f),
                        1.00f to lerp(Color.White, accent, 0.06f).copy(alpha = 0.32f)
                    )
                } else {
                    Brush.verticalGradient(
                        0.00f to Color.White.copy(alpha = 0.56f),
                        0.48f to Color.White.copy(alpha = 0.24f),
                        1.00f to lerp(Color.White, accent, 0.05f).copy(alpha = 0.40f)
                    )
                }
                val specularBrush = Brush.verticalGradient(
                    0.00f to Color.White.copy(alpha = if (isCrystal) 0.66f else 0.48f),
                    0.28f to Color.White.copy(alpha = if (isCrystal) 0.14f else 0.08f),
                    0.50f to Color.Transparent
                )
                val estimatedBg = lerp(baseSurface, Color.White, if (isCrystal) 0.26f else 0.40f)
                val contentColor = highContrastAccentOn(accent, estimatedBg, isDark = false, textPrimary = textPrimary)
                val borderBrush = Brush.verticalGradient(
                    0.00f to Color.White.copy(alpha = 0.98f),
                    0.42f to Color.White.copy(alpha = if (isCrystal) 0.36f else 0.28f),
                    1.00f to Color(0xFF0F172A).copy(alpha = 0.135f)
                )
                return AccentGlazeStyle(
                    fillBrush = fillBrush,
                    specularBrush = specularBrush,
                    borderBrush = borderBrush,
                    contentColor = contentColor,
                    shadowElevation = 1.5.dp,
                    ambientShadowColor = Color(0xFF0F172A).copy(alpha = 0.07f),
                    spotShadowColor = Color(0xFF0F172A).copy(alpha = 0.10f)
                )
            } else {
                val fillBrush = Brush.verticalGradient(
                    0.00f to Color(0xFFF2F8FF).copy(alpha = if (isCrystal) 0.16f else 0.19f),
                    0.48f to Color.White.copy(alpha = if (isCrystal) 0.05f else 0.085f),
                    1.00f to lerp(Color.White, accent, 0.10f).copy(alpha = if (isCrystal) 0.11f else 0.14f)
                )
                val specularBrush = Brush.verticalGradient(
                    0.00f to Color(0xFFEAF4FF).copy(alpha = if (isCrystal) 0.26f else 0.19f),
                    0.34f to Color.Transparent
                )
                val estimatedBg = lerp(baseSurface, Color.White, 0.16f)
                val contentColor = highContrastAccentOn(accent, estimatedBg, isDark = true, textPrimary = textPrimary)
                val borderBrush = Brush.verticalGradient(
                    0.00f to Color(0xFFEAF4FF).copy(alpha = 0.38f),
                    0.46f to Color.White.copy(alpha = 0.09f),
                    1.00f to Color.Transparent
                )
                return AccentGlazeStyle(
                    fillBrush = fillBrush,
                    specularBrush = specularBrush,
                    borderBrush = borderBrush,
                    contentColor = contentColor,
                    shadowElevation = 0.dp,
                    ambientShadowColor = Color.Transparent,
                    spotShadowColor = Color.Transparent
                )
            }
        }

        // TINTED_GLAZE（v3.3.1 水润焦散琉璃导航水滴）：通透中芯 + 底部宝石焦散聚光 + 顶部镜面弧光
        val gem = opticallyBrightenGemAccent(accent, isDark)
        val bodyTop = when {
            isDark && isDarkAccent -> Color.White.copy(alpha = 0.18f)
            !isDark && isLightAccent -> Color(0xFF1F2328).copy(alpha = 0.11f)
            isDark -> lerp(gem, Color.White, 0.36f).copy(alpha = 0.24f)
            else -> lerp(Color.White, gem, 0.22f).copy(alpha = 0.34f)
        }
        val bodyMid = when {
            isDark && isDarkAccent -> Color.White.copy(alpha = 0.07f)
            !isDark && isLightAccent -> Color(0xFF1F2328).copy(alpha = 0.055f)
            isDark -> gem.copy(alpha = 0.075f)
            else -> gem.copy(alpha = 0.06f)
        }
        val bodyBot = when {
            isDark && isDarkAccent -> Color.White.copy(alpha = 0.15f)
            !isDark && isLightAccent -> Color(0xFF1F2328).copy(alpha = 0.10f)
            isDark -> lerp(gem, Color.White, 0.16f).copy(alpha = 0.22f)
            else -> lerp(gem, Color.White, 0.12f).copy(alpha = 0.185f)
        }
        val estimatedBg = if (isDark) {
            lerp(baseSurface, gem, 0.34f)
        } else {
            lerp(baseSurface, accent, 0.26f)
        }
        val contentColor = highContrastAccentOn(accent, estimatedBg, isDark, textPrimary)

        if (flatSurface) {
            val flatBorder = when {
                isDark && isDarkAccent -> Color.White.copy(alpha = 0.24f)
                !isDark && isLightAccent -> Color(0xFF1F2328).copy(alpha = 0.20f)
                else -> accent.copy(alpha = if (isDark) 0.34f else 0.26f)
            }
            return AccentGlazeStyle(
                fillBrush = SolidColor(bodyMid),
                specularBrush = SolidColor(Color.Transparent),
                borderBrush = SolidColor(flatBorder),
                contentColor = contentColor,
                shadowElevation = 0.dp,
                ambientShadowColor = Color.Transparent,
                spotShadowColor = Color.Transparent
            )
        }

        val fillBrush = Brush.verticalGradient(0f to bodyTop, 0.42f to bodyMid, 1f to bodyBot)
        val specularBrush = Brush.verticalGradient(
            0.00f to Color.White.copy(alpha = if (isDark) 0.30f else 0.64f),
            0.24f to Color.White.copy(alpha = if (isDark) 0.06f else 0.14f),
            0.48f to Color.Transparent,
            0.74f to Color.Transparent,
            1.00f to gem.copy(alpha = if (isDark) 0.24f else 0.20f)
        )
        val borderBrush = when {
            isDark && isDarkAccent -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.36f),
                0.50f to Color.White.copy(alpha = 0.08f),
                1f to Color.Transparent
            )
            !isDark && isLightAccent -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.74f),
                0.50f to Color(0xFF1F2328).copy(alpha = 0.10f),
                1f to Color(0xFF1F2328).copy(alpha = 0.18f)
            )
            else -> Brush.verticalGradient(
                0.00f to lerp(gem, Color.White, if (isDark) 0.56f else 0.76f).copy(alpha = if (isDark) 0.58f else 0.84f),
                0.46f to gem.copy(alpha = if (isDark) 0.18f else 0.16f),
                1.00f to gem.copy(alpha = if (isDark) 0.40f else 0.34f)
            )
        }
        val shadowTint = when {
            isDark && isDarkAccent -> Color.White.copy(alpha = 0.08f)
            !isDark && isLightAccent -> Color(0xFF0F172A).copy(alpha = 0.05f)
            else -> gem.copy(alpha = if (isDark) 0.18f else 0.13f)
        }

        return AccentGlazeStyle(
            fillBrush = fillBrush,
            specularBrush = specularBrush,
            borderBrush = borderBrush,
            contentColor = contentColor,
            shadowElevation = 1.5.dp,
            ambientShadowColor = shadowTint,
            spotShadowColor = shadowTint
        )
    }
}

/**
 * 硬件加速 RRect 圆角体系（Outline.Rounded 快路径）：
 * 使用 Compose 原生 RoundedCornerShape / CircleShape，彻底避免 Outline.Generic 的 CPU 边框位图与 Stencil 分配，
 * 保障 120Hz 零掉帧与极低显存占用。
 */
fun luminaShape(radius: Dp): Shape =
    if (radius >= 900.dp) CircleShape else RoundedCornerShape(radius)

fun luminaShape(topStart: Dp, topEnd: Dp, bottomEnd: Dp, bottomStart: Dp): Shape =
    RoundedCornerShape(
        topStart = topStart,
        topEnd = topEnd,
        bottomEnd = bottomEnd,
        bottomStart = bottomStart
    )

fun luminaCapsuleShape(): Shape = CircleShape

fun luminaTierShape(tier: GlassTier, style: CornerRadiusStyle): Shape {
    if (tier == GlassTier.PILL && style != CornerRadiusStyle.SHARP) {
        return CircleShape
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
 * 离线预烘焙 512×512 天光纸纹 WebP 全局缓存（0 主线程像素循环，退后台自动释放）。
 */
private val backdropSkyGrainCache = android.util.LruCache<Boolean, Bitmap>(2)

/**
 * 轻量预烘焙柔光外影缓存（0.5x 降采样，最多 8 张 LRU，总内存 < 2 MB）：
 * 替代每帧离屏全分辨率模糊 Shadow RT 与生硬单色 Modifier.shadow，
 * 绘制阶段仅 1 次极轻硬件 drawImage，0 额外 FBO、0 每帧模糊耗时，手机与平板悬浮玻璃同步通透立体。
 */
internal object CachedGlassOuterShadow {
    private data class ShadowEntry(
        val image: androidx.compose.ui.graphics.ImageBitmap,
        val padPx: Float
    )

    private val cache = android.util.LruCache<String, ShadowEntry>(8)

    fun draw(
        scope: DrawScope,
        cornerRadiusPx: Float,
        shadowRadiusPx: Float,
        shadowColor: Color,
        isDark: Boolean,
        yOffsetPx: Float
    ) {
        val w = scope.size.width
        val h = scope.size.height
        if (w < 8f || h < 8f || shadowRadiusPx < 1f) return
        val wQ = (kotlin.math.round(w / 16f).toInt() * 16).coerceIn(16, 4096)
        val hQ = (kotlin.math.round(h / 16f).toInt() * 16).coerceIn(16, 4096)
        val rQ = (kotlin.math.round(cornerRadiusPx / 4f).toInt() * 4).coerceAtLeast(0)
        val blurQ = (kotlin.math.round(shadowRadiusPx / 2f).toInt() * 2).coerceIn(4, 96)
        val alphaBoost = if (isDark) 1.15f else 1.28f
        val tintedColor = shadowColor.copy(alpha = (shadowColor.alpha * alphaBoost).coerceIn(0.04f, 0.55f))
        val colorArgb = tintedColor.toArgb()
        val key = "$wQ:$hQ:$rQ:$blurQ:$colorArgb"

        val entry = cache.get(key) ?: run {
            val scale = 0.5f
            val padPx = (blurQ * 1.65f).coerceAtLeast(8f)
            val bmpW = kotlin.math.ceil((wQ + padPx * 2f) * scale).toInt().coerceIn(8, 2048)
            val bmpH = kotlin.math.ceil((hQ + padPx * 2f) * scale).toInt().coerceIn(8, 2048)
            val bmp = runCatching {
                Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            }.getOrNull() ?: return
            val nativeCanvas = android.graphics.Canvas(bmp)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                style = android.graphics.Paint.Style.FILL
                color = colorArgb
                maskFilter = android.graphics.BlurMaskFilter(
                    (blurQ * scale * 0.92f).coerceAtLeast(1.5f),
                    android.graphics.BlurMaskFilter.Blur.NORMAL
                )
            }
            val left = padPx * scale
            val top = padPx * scale
            val rect = android.graphics.RectF(left, top, left + wQ * scale, top + hQ * scale)
            val scaledR = (rQ * scale).coerceAtMost(minOf(rect.width(), rect.height()) * 0.5f)
            nativeCanvas.drawRoundRect(rect, scaledR, scaledR, paint)
            ShadowEntry(bmp.asImageBitmap(), padPx).also { cache.put(key, it) }
        }

        val pad = entry.padPx
        val dstLeft = kotlin.math.round(-pad).toInt()
        val dstTop = kotlin.math.round(-pad + yOffsetPx).toInt()
        val dstW = kotlin.math.round(w + pad * 2f).toInt().coerceAtLeast(1)
        val dstH = kotlin.math.round(h + pad * 2f).toInt().coerceAtLeast(1)
        scope.drawImage(
            image = entry.image,
            dstOffset = androidx.compose.ui.unit.IntOffset(dstLeft, dstTop),
            dstSize = androidx.compose.ui.unit.IntSize(dstW, dstH)
        )
    }
}

private fun DrawScope.drawCachedGlassOuterShadow(
    cornerRadiusPx: Float,
    shadowRadiusPx: Float,
    shadowColor: Color,
    isDark: Boolean,
    yOffsetPx: Float
) {
    CachedGlassOuterShadow.draw(
        scope = this,
        cornerRadiusPx = cornerRadiusPx,
        shadowRadiusPx = shadowRadiusPx,
        shadowColor = shadowColor,
        isDark = isDark,
        yOffsetPx = yOffsetPx
    )
}

internal fun clearBackdropSkyGrainCache() {
    backdropSkyGrainCache.evictAll()
}

private fun resolveBackdropPaperGrainBitmap(context: android.content.Context, isDark: Boolean): Bitmap {
    backdropSkyGrainCache.get(isDark)?.takeIf { !it.isRecycled }?.let { return it }
    val assetPath = if (isDark) "textures/backdrop_sky_grain_dark.webp" else "textures/backdrop_sky_grain_light.webp"
    val baked = runCatching {
        context.assets.open(assetPath).use { stream ->
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
            }
            BitmapFactory.decodeStream(stream, null, opts)
        }
    }.getOrNull()
    val result = baked ?: createBackdropPaperGrainBitmap(isDark)
    backdropSkyGrainCache.put(isDark, result)
    return result
}

/**
 * 程序化兜底单色光学纸噪 tile（192×192，离线资产异常时回退）：
 * 必须创建可变 Bitmap 并通过 setPixels 填充后才能交给 Canvas 绘纤维；
 * 同时对跨界短纤维做 3×3 周期性回绕，消除平铺接缝。
 */
private fun createBackdropPaperGrainBitmap(isDark: Boolean): Bitmap {
    val size = 192
    val pixels = IntArray(size * size)
    var seed = 0x5F3759DF
    for (i in pixels.indices) {
        seed = seed xor (seed shl 13)
        seed = seed xor (seed ushr 17)
        seed = seed xor (seed shl 5)
        val rnd = (seed ushr 24) and 0xFF
        val alpha = if (isDark) {
            if (rnd > 128) (12 + ((rnd - 128) * 0.24f).toInt()).coerceIn(0, 44) else 0
        } else {
            if (rnd > 122) (14 + ((rnd - 122) * 0.26f).toInt()).coerceIn(0, 48) else 0
        }
        pixels[i] = if (isDark) {
            (alpha shl 24) or 0x00F4F8FF
        } else {
            (alpha shl 24) or 0x002B241D
        }
    }
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    bmp.setPixels(pixels, 0, size, 0, 0, size, size)
    // 叠加细腻随机短纸纤维（单次缓存位图生成，运行时 0 额外 CPU/FBO 开销）
    val canvas = android.graphics.Canvas(bmp)
    val fiberPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeCap = android.graphics.Paint.Cap.ROUND
        strokeWidth = 0.85f
    }
    val sizeF = size.toFloat()
    for (f in 0 until 72) {
        seed = seed xor (seed shl 13)
        seed = seed xor (seed ushr 17)
        seed = seed xor (seed shl 5)
        val x = (((seed ushr 16) and 0xFFFF) % size).toFloat()
        seed = seed xor (seed shl 13)
        seed = seed xor (seed ushr 17)
        seed = seed xor (seed shl 5)
        val y = (((seed ushr 16) and 0xFFFF) % size).toFloat()
        val len = 6f + ((seed and 0x0F).toFloat() * 0.9f)
        val ang = ((seed ushr 4) and 0xFF) / 255f * (Math.PI.toFloat() * 2f)
        val dx = kotlin.math.cos(ang) * len
        val dy = kotlin.math.sin(ang) * len
        fiberPaint.color = if (isDark) {
            android.graphics.Color.argb(26, 232, 240, 252)
        } else {
            android.graphics.Color.argb(28, 72, 58, 44)
        }
        val ex = x + dx
        val ey = y + dy
        for (ox in -1..1) {
            for (oy in -1..1) {
                val sx = x + ox * sizeF
                val sy = y + oy * sizeF
                val tx = ex + ox * sizeF
                val ty = ey + oy * sizeF
                if (maxOf(sx, tx) < -1.5f || minOf(sx, tx) > sizeF + 1.5f ||
                    maxOf(sy, ty) < -1.5f || minOf(sy, ty) > sizeF + 1.5f
                ) continue
                canvas.drawLine(sx, sy, tx, ty, fiberPaint)
            }
        }
    }
    return bmp
}

/**
 * 精工光学微点阵 tile（单一居中微圆点，BitmapShader 平铺全屏仅 1 次 GPU drawRect）。
 */
private fun createBackdropOpticalDotBitmap(isDark: Boolean, tilePx: Int, dotRadiusPx: Float): Bitmap {
    val bmp = Bitmap.createBitmap(tilePx, tilePx, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.FILL
        color = if (isDark) {
            android.graphics.Color.argb(76, 224, 238, 255)
        } else {
            android.graphics.Color.argb(72, 25, 42, 68)
        }
    }
    val c = tilePx * 0.5f
    canvas.drawCircle(c, c, dotRadiusPx, paint)
    return bmp
}

/**
 * 全应用共享背景氛围底板（纯净 / 天光纸纹 / 光学点阵 / 弥散光雾，全走 drawWithCache 零额外 FBO）。
 * @param topAccentDampProvider 零重组顶部强调色天光柔融系数（`0f..1f`），当书架开启封面动态氛围时自动让位柔融防叠加过曝。
 */
@Composable
fun LuminaBackdrop(
    modifier: Modifier = Modifier,
    config: ReaderConfig = LocalLuminaConfig.current,
    topAccentDampProvider: () -> Float = { 1f },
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
        // v3.2.11 四档可选零分配背景质感 + v3.9.3 材质严格联动：
        // - 纯纸面（PURE_PAPER）：彻底收起冷蓝玻璃弥散光雾与点阵，保持温润出版纸底（仅选天光纸纹时保留克制宣纸纤纹）；
        // - 轻磨砂（FROSTED_LITE）：背景光雾柔和收敛至 0.62x，衬托清爽空气磨砂绝不发灰；
        // - 仅作用于主壳 LuminaBackdrop，阅读器正文区 100% 保持纯净护眼零纹理干扰。
        val isPurePaperBackdrop = config.glassMode == GlassMode.PURE_PAPER
        val liteBackdropScale = if (config.glassMode == GlassMode.FROSTED_LITE) 0.62f else 1f
        val texStyle = config.backdropTextureStyle
        val texStrength = config.backdropTextureStrength.coerceIn(0f, 1f)
        if (!config.eInkFastMode && isPurePaperBackdrop) {
            if (texStyle == BackdropTextureStyle.SKY_GRAIN && texStrength > 0.01f) {
                val isDark = palette.isDark
                val grainBitmap = remember(context, isDark) { resolveBackdropPaperGrainBitmap(context, isDark) }
                val grainAlpha = ((if (isDark) 0.34f else 0.42f) * texStrength).coerceIn(0f, 0.50f)
                Spacer(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val grainPaint = android.graphics.Paint().apply {
                                isFilterBitmap = false
                                shader = BitmapShader(grainBitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                                alpha = (grainAlpha * 255f).toInt().coerceIn(0, 255)
                            }
                            onDrawBehind {
                                drawIntoCanvas { canvas ->
                                    canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, grainPaint)
                                }
                            }
                        }
                )
            } else {
                // 纯纸面极轻微纸张明暗呼吸（无冷蓝雾、无炫光，温润耐看）
                val isDark = palette.isDark
                val topWarm = if (isDark) Color.White.copy(alpha = 0.025f) else Color.White.copy(alpha = 0.24f)
                val botShade = if (isDark) Color.Black.copy(alpha = 0.08f) else Color(0xFF2B2620).copy(alpha = 0.022f)
                Spacer(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val paperBreath = Brush.verticalGradient(
                                0.00f to topWarm,
                                0.32f to Color.Transparent,
                                0.78f to Color.Transparent,
                                1.00f to botShade
                            )
                            onDrawBehind {
                                drawRect(brush = paperBreath)
                            }
                        }
                )
            }
        } else if (!config.eInkFastMode && texStyle != BackdropTextureStyle.PURE && texStrength > 0.01f) {
            when (texStyle) {
                BackdropTextureStyle.DIFFUSED_MIST -> {
                    val isDark = palette.isDark
                    val gem = opticallyBrightenGemAccent(palette.accent, isDark)
                    // v3.3.1 强调色色温主导的温凉双色清透极光柔雾（告别固定紫蓝套模板，与液态玻璃折射深度共生）
                    val warmBall = if (isDark) {
                        lerp(gem, Color(0xFF4B7AD0), 0.38f)
                    } else {
                        lerp(Color(0xFFFFDFC4), gem, 0.34f)
                    }
                    val coolBall = if (isDark) {
                        lerp(gem, Color(0xFF5D8EC4), 0.34f)
                    } else {
                        lerp(Color(0xFFC4E4FF), gem, 0.40f)
                    }
                    val midSheen = if (isDark) {
                        lerp(gem, Color(0xFFB7D6FF), 0.42f)
                    } else {
                        lerp(Color(0xFFE6EEF8), gem, 0.32f)
                    }
                    val warmAlpha = (if (isDark) 0.36f else 0.58f) * texStrength * liteBackdropScale
                    val coolAlpha = (if (isDark) 0.34f else 0.60f) * texStrength * liteBackdropScale
                    val sheenAlpha = (if (isDark) 0.20f else 0.36f) * texStrength * liteBackdropScale
                    val topWash = if (isDark) Color(0xFFE6F0FA) else Color.White
                    val topWashAlpha = (if (isDark) 0.08f else 0.18f) * texStrength * liteBackdropScale
                    Spacer(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithCache {
                                val w = size.width.coerceAtLeast(1f)
                                val h = size.height.coerceAtLeast(1f)
                                val maxDim = size.maxDimension.coerceAtLeast(1f)
                                val warmBrush = Brush.radialGradient(
                                    0.00f to warmBall.copy(alpha = warmAlpha),
                                    0.46f to warmBall.copy(alpha = warmAlpha * 0.52f),
                                    1.00f to Color.Transparent,
                                    center = Offset(w * 0.14f, h * 0.16f),
                                    radius = maxDim * 0.72f
                                )
                                val coolBrush = Brush.radialGradient(
                                    0.00f to coolBall.copy(alpha = coolAlpha),
                                    0.48f to coolBall.copy(alpha = coolAlpha * 0.48f),
                                    1.00f to Color.Transparent,
                                    center = Offset(w * 0.88f, h * 0.74f),
                                    radius = maxDim * 0.74f
                                )
                                val midBrush = Brush.radialGradient(
                                    0.00f to midSheen.copy(alpha = sheenAlpha),
                                    0.54f to midSheen.copy(alpha = sheenAlpha * 0.36f),
                                    1.00f to Color.Transparent,
                                    center = Offset(w * 0.82f, h * 0.24f),
                                    radius = maxDim * 0.52f
                                )
                                val topBrush = Brush.verticalGradient(
                                    0.00f to topWash.copy(alpha = topWashAlpha),
                                    0.30f to Color.Transparent,
                                    1.00f to Color.Transparent
                                )
                                onDrawBehind {
                                    drawRect(brush = warmBrush)
                                    drawRect(brush = coolBrush)
                                    drawRect(brush = midBrush)
                                    drawRect(brush = topBrush)
                                }
                            }
                    )
                }

                BackdropTextureStyle.SKY_GRAIN -> {
                    val isDark = palette.isDark
                    val grainBitmap = remember(context, isDark) { resolveBackdropPaperGrainBitmap(context, isDark) }
                    val topTint = if (isDark) Color(0xFFDCE8F8) else Color(0xFFFFF0D8)
                    val bottomTint = if (isDark) Color.Black else Color(0xFF8C7E6D)
                    val topAlpha = (if (isDark) 0.22f else 0.32f) * texStrength
                    val bottomAlpha = (if (isDark) 0.26f else 0.16f) * texStrength
                    val grainAlpha = ((if (isDark) 0.82f else 0.86f) * texStrength).coerceIn(0f, 1f)
                    Spacer(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithCache {
                                val skyBrush = Brush.linearGradient(
                                    0.00f to topTint.copy(alpha = topAlpha),
                                    0.46f to Color.Transparent,
                                    1.00f to bottomTint.copy(alpha = bottomAlpha),
                                    start = Offset.Zero,
                                    end = Offset(size.width, size.height)
                                )
                                val grainPaint = android.graphics.Paint().apply {
                                    isFilterBitmap = false
                                    shader = BitmapShader(grainBitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                                    alpha = (grainAlpha * 255f).toInt().coerceIn(0, 255)
                                }
                                onDrawBehind {
                                    drawRect(brush = skyBrush)
                                    drawIntoCanvas { canvas ->
                                        canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, grainPaint)
                                    }
                                }
                            }
                    )
                }

                BackdropTextureStyle.OPTICAL_DOTS -> {
                    val isDark = palette.isDark
                    val density = LocalDensity.current
                    val tilePx = remember(density.density) { with(density) { 18.dp.toPx() }.toInt().coerceIn(26, 88) }
                    val dotRadiusPx = remember(density.density) { with(density) { 1.25.dp.toPx() }.coerceAtLeast(1.4f) }
                    val dotBitmap = remember(isDark, tilePx, dotRadiusPx) {
                        createBackdropOpticalDotBitmap(isDark, tilePx, dotRadiusPx)
                    }
                    val topTint = if (isDark) Color(0xFFEAF2FA) else Color(0xFFE5EFFA)
                    val topAlpha = (if (isDark) 0.14f else 0.28f) * texStrength
                    val dotsAlpha = ((if (isDark) 0.78f else 0.82f) * texStrength).coerceIn(0f, 1f)
                    Spacer(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithCache {
                                val skyBrush = Brush.verticalGradient(
                                    0.00f to topTint.copy(alpha = topAlpha),
                                    0.44f to Color.Transparent,
                                    1.00f to Color.Transparent
                                )
                                val dotPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                    shader = BitmapShader(dotBitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                                    alpha = (dotsAlpha * 255f).toInt().coerceIn(0, 255)
                                }
                                onDrawBehind {
                                    drawRect(brush = skyBrush)
                                    drawIntoCanvas { canvas ->
                                        canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, dotPaint)
                                    }
                                }
                            }
                    )
                }

                BackdropTextureStyle.PURE -> Unit
            }
        } else if (config.ambientGlowEnabled && config.ambientGlowStrength > 0.01f) {
            val s = config.ambientGlowStrength.coerceIn(0f, 1f)
            val topAlpha = (if (palette.isDark) 0.08f else 0.07f) * s
            val bottomAlpha = (if (palette.isDark) 0.06f else 0.035f) * s
            val topTint = if (palette.isDark) Color(0xFFEAF0F8) else Color.White
            val bottomTint = if (palette.isDark) Color.Black else Color(0xFF0F172A)
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val subtlePaperLight = Brush.verticalGradient(
                            0f to topTint.copy(alpha = topAlpha),
                            0.36f to Color.Transparent,
                            0.76f to Color.Transparent,
                            1f to bottomTint.copy(alpha = bottomAlpha)
                        )
                        onDrawBehind {
                            drawRect(brush = subtlePaperLight)
                        }
                    }
            )
        }

        // v3.3.1 全背景质感联动「强调色天光微染」：
        // 纯纸面模式自动关闭玻璃冷雾天光，轻磨砂温和收敛至 0.62x，确保三类材质气质纯粹统一。
        val accentBackdropStrength = config.accentBackdropTintStrength.coerceIn(0f, 1f)
        if (!config.eInkFastMode && !isPurePaperBackdrop && accentBackdropStrength > 0.01f) {
            val isDark = palette.isDark
            val accent = palette.accent
            val maxC = maxOf(accent.red, accent.green, accent.blue)
            val minC = minOf(accent.red, accent.green, accent.blue)
            val chroma = maxC - minC
            val isNeutralAccent = chroma < 0.07f
            val gem = if (isNeutralAccent) {
                if (isDark) Color(0xFF93A6BE) else Color(0xFF94A3B8)
            } else {
                opticallyBrightenGemAccent(accent, isDark)
            }
            val topColor = if (isDark) {
                lerp(gem, Color(0xFFD8EAFF), 0.14f)
            } else {
                lerp(gem, Color.White, 0.22f)
            }
            val cornerColor = if (isDark) {
                lerp(gem, Color(0xFF88B4E0), 0.24f)
            } else {
                lerp(gem, Color(0xFFFFF5E8), 0.30f)
            }
            val neutralScale = if (isNeutralAccent) 0.42f else 1f
            val topPeak = (if (isDark) 0.23f else 0.165f) * accentBackdropStrength * neutralScale * liteBackdropScale
            val cornerPeak = (if (isDark) 0.14f else 0.10f) * accentBackdropStrength * neutralScale * liteBackdropScale
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val w = size.width.coerceAtLeast(1f)
                        val h = size.height.coerceAtLeast(1f)
                        val maxDim = size.maxDimension.coerceAtLeast(1f)
                        val topSkyWash = Brush.radialGradient(
                            0.00f to topColor.copy(alpha = topPeak),
                            0.44f to topColor.copy(alpha = topPeak * 0.46f),
                            0.82f to topColor.copy(alpha = topPeak * 0.10f),
                            1.00f to Color.Transparent,
                            center = Offset(w * 0.24f, h * 0.06f),
                            radius = maxDim * 0.78f
                        )
                        val bottomEchoWash = Brush.radialGradient(
                            0.00f to cornerColor.copy(alpha = cornerPeak),
                            0.48f to cornerColor.copy(alpha = cornerPeak * 0.40f),
                            1.00f to Color.Transparent,
                            center = Offset(w * 0.86f, h * 0.90f),
                            radius = maxDim * 0.64f
                        )
                        onDrawBehind {
                            val topDamp = topAccentDampProvider().coerceIn(0f, 1f)
                            if (topDamp > 0.01f) {
                                drawRect(brush = topSkyWash, alpha = topDamp)
                            }
                            drawRect(brush = bottomEchoWash, alpha = 0.85f + 0.15f * topDamp)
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
    opticalRole: GlassOpticalRole? = null,
    shape: Shape? = null,
    dockedEdge: GlassDockedEdge? = null,
    backdrop: Backdrop? = LocalLuminaBackdrop.current,
    hazeState: HazeState? = LocalLuminaHazeState.current,
    config: ReaderConfig = LocalLuminaConfig.current,
    tintOverride: Color? = null,
    baseColorOverride: Color? = null,
    borderColorOverride: Color? = null,
    elevation: Dp? = null,
    minBackdropBlurDp: Dp = 0.dp,
    minTintAlpha: Float = 0f,
    scrollAdaptive: Boolean = false,
    scrollOverlapProvider: (() -> Float)? = null,
    preferDepthEffect: Boolean = false,
    useSoftOuterShadow: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    if (dockedEdge != null) {
        val dockCorner = glassCornerRadius(tier, config.cornerRadiusStyle).coerceAtMost(22.dp)
        val uniformShape = remember(dockCorner) { luminaShape(dockCorner) }
        val dockPadding = when (dockedEdge) {
            GlassDockedEdge.TOP -> Modifier.padding(top = dockCorner)
            GlassDockedEdge.BOTTOM -> Modifier.padding(bottom = dockCorner)
            GlassDockedEdge.START -> Modifier.padding(start = dockCorner)
            GlassDockedEdge.END -> Modifier.padding(end = dockCorner)
        }
        Box(
            modifier = modifier.drawWithContent {
                val bleed = 72.dp.toPx()
                val l = if (dockedEdge == GlassDockedEdge.START) 0f else -bleed
                val t = if (dockedEdge == GlassDockedEdge.TOP) 0f else -bleed
                val r = if (dockedEdge == GlassDockedEdge.END) size.width else size.width + bleed
                val b = if (dockedEdge == GlassDockedEdge.BOTTOM) size.height else size.height + bleed
                clipRect(left = l, top = t, right = r, bottom = b) {
                    this@drawWithContent.drawContent()
                }
            },
            propagateMinConstraints = true
        ) {
            GlassSurface(
                modifier = Modifier.layout { measurable, constraints ->
                    val extraPx = dockCorner.roundToPx()
                    val isVertical = dockedEdge == GlassDockedEdge.TOP || dockedEdge == GlassDockedEdge.BOTTOM
                    val childConstraints = if (isVertical) {
                        constraints.copy(
                            minHeight = (constraints.minHeight + extraPx).coerceAtLeast(0),
                            maxHeight = if (constraints.hasBoundedHeight) {
                                constraints.maxHeight + extraPx
                            } else {
                                Constraints.Infinity
                            }
                        )
                    } else {
                        constraints.copy(
                            minWidth = (constraints.minWidth + extraPx).coerceAtLeast(0),
                            maxWidth = if (constraints.hasBoundedWidth) {
                                constraints.maxWidth + extraPx
                            } else {
                                Constraints.Infinity
                            }
                        )
                    }
                    val placeable = measurable.measure(childConstraints)
                    val outW = if (isVertical) placeable.width else (placeable.width - extraPx).coerceAtLeast(0)
                    val outH = if (isVertical) (placeable.height - extraPx).coerceAtLeast(0) else placeable.height
                    layout(outW, outH) {
                        when (dockedEdge) {
                            GlassDockedEdge.TOP -> placeable.placeRelative(0, -extraPx)
                            GlassDockedEdge.BOTTOM -> placeable.placeRelative(0, 0)
                            GlassDockedEdge.START -> placeable.placeRelative(-extraPx, 0)
                            GlassDockedEdge.END -> placeable.placeRelative(0, 0)
                        }
                    }
                },
                tier = tier,
                opticalRole = opticalRole,
                shape = uniformShape,
                dockedEdge = null,
                backdrop = backdrop,
                hazeState = hazeState,
                config = config,
                tintOverride = tintOverride,
                baseColorOverride = baseColorOverride,
                borderColorOverride = borderColorOverride,
                elevation = elevation,
                minBackdropBlurDp = minBackdropBlurDp,
                minTintAlpha = minTintAlpha,
                scrollAdaptive = scrollAdaptive,
                scrollOverlapProvider = scrollOverlapProvider,
                preferDepthEffect = preferDepthEffect,
                useSoftOuterShadow = useSoftOuterShadow
            ) {
                Box(
                    modifier = dockPadding,
                    propagateMinConstraints = true,
                    content = content
                )
            }
        }
        return
    }
    val effectiveOpticalRole = opticalRole ?: resolveDefaultOpticalRole(tier)
    val palette = LocalReaderPalette.current
    val isActiveTab = LocalIsActiveTab.current
    val effectiveShape = shape ?: remember(tier, config.cornerRadiusStyle) {
        luminaTierShape(tier, config.cornerRadiusStyle)
    }
    val baseOpacity = config.glassOpacity.coerceIn(0.06f, 0.90f)
    val pureFrostOnText = LocalGlassPureFrostMode.current

    // 真实宽动态范围光学映射（6%..90% -> 真·清透水晶到柔润磨砂），确保滑动不透明度与模糊半径各自独立、连续可见
    val t = ((baseOpacity - 0.06f) / 0.84f).coerceIn(0f, 1f)
    val rawAlpha = when (config.glassMode) {
        GlassMode.PURE_PAPER -> 1f
        GlassMode.FROSTED_LITE -> when (tier) {
            GlassTier.CHROME -> 0.48f + 0.32f * t
            GlassTier.SHEET -> 0.56f + 0.30f * t
            GlassTier.CARD -> resolveCardSurfaceAlpha(config, palette.isDark)
            GlassTier.PILL -> 0.42f + 0.34f * t
        }
        GlassMode.LIQUID_BLUR -> resolveAgslTintAlpha(
            tier = tier,
            isDark = palette.isDark,
            pureFrostOnText = pureFrostOnText,
            config = config
        )
    }
    val computedAlpha = maxOf(rawAlpha, minTintAlpha).coerceIn(0.06f, 1f)

    val hasExplicitTranslucentTint = tintOverride != null && tintOverride.alpha < 0.99f
    val isSolidTint = tintOverride != null && tintOverride.alpha >= 0.99f
    val baseFillColor = when {
        baseColorOverride != null -> baseColorOverride
        config.glassMode == GlassMode.PURE_PAPER && !config.eInkFastMode -> when (tier) {
            // 出版物精装纸阶：顶底栏/弹窗亮半阶、卡片温润分层、胶囊微凹纸槽
            GlassTier.CHROME, GlassTier.SHEET -> if (palette.isDark) {
                lerp(palette.surface, Color.White, 0.055f)
            } else {
                lerp(palette.surface, Color.White, 0.56f)
            }
            GlassTier.CARD -> if (palette.isDark) {
                lerp(palette.surface, Color.White, 0.035f)
            } else {
                lerp(palette.surface, Color.White, 0.34f)
            }
            GlassTier.PILL -> if (palette.isDark) {
                lerp(palette.surface, Color.White, 0.07f)
            } else {
                lerp(palette.surface, Color(0xFF2B2620), 0.042f)
            }
        }
        config.glassMode == GlassMode.FROSTED_LITE && !config.eInkFastMode -> if (palette.isDark) {
            lerp(palette.surface, Color(0xFF1D2430), 0.35f)
        } else {
            // 轻磨砂浅色提亮去灰，呈现空气雾面质感
            lerp(palette.surface, Color.White, 0.58f)
        }
        else -> palette.surface
    }
    val surfaceColor = when {
        hasExplicitTranslucentTint -> tintOverride
        isSolidTint -> tintOverride
        else -> baseFillColor.copy(alpha = computedAlpha)
    }

    // 仅真正悬浮在滚动内容之上的 CHROME / SHEET 走 AGSL；CARD 与 PILL 彻底分层零 Scratch RenderTarget
    val useAgslLens = !isSolidTint &&
        (tier == GlassTier.CHROME || tier == GlassTier.SHEET) &&
        agslLiquidGlassAvailable(backdrop, config)

    val useHazeFallback = !useAgslLens &&
        tintOverride == null &&
        config.glassMode == GlassMode.LIQUID_BLUR &&
        (tier == GlassTier.CHROME || tier == GlassTier.SHEET) &&
        hazeState != null

    val insideGlassContainer = LocalInsideGlassContainer.current
    // CARD 同样向下提供容器护栏，杜绝卡片内部再嵌套 GlassSurface/Haze/Backdrop
    val providesInsideGlass = tier == GlassTier.CHROME || tier == GlassTier.SHEET || tier == GlassTier.CARD

    // 分层光学与纸面可读性配置：
    // - CHROME/SHEET 无模糊时抬升防叠字；
    // - PILL 脱离 AGSL 走轻量通透磨砂（容器内保持清透分层，外层保可读）；
    // - CARD 回调干净纸面分层（浅色 0.86~0.92 / 深色 0.76~0.84），彻底告别半透发灰。
    val effectiveNoBlurAlpha = when (tier) {
        GlassTier.CHROME -> when {
            config.glassMode == GlassMode.PURE_PAPER || config.eInkFastMode -> 1f
            config.glassMode == GlassMode.FROSTED_LITE -> computedAlpha.coerceIn(0.48f, 0.90f)
            else -> maxOf(computedAlpha, if (palette.isDark) 0.90f else 0.92f)
        }
        GlassTier.SHEET -> when {
            config.glassMode == GlassMode.PURE_PAPER || config.eInkFastMode -> 1f
            config.glassMode == GlassMode.FROSTED_LITE -> computedAlpha.coerceIn(0.56f, 0.92f)
            else -> if (palette.isDark) 0.90f else 0.93f
        }
        GlassTier.PILL -> when {
            config.glassMode == GlassMode.PURE_PAPER -> 1f
            insideGlassContainer -> if (palette.isDark) 0.28f + 0.26f * t else 0.42f + 0.28f * t
            config.glassMode == GlassMode.FROSTED_LITE -> computedAlpha.coerceIn(0.42f, 0.84f)
            else -> maxOf(computedAlpha, if (palette.isDark) 0.72f else 0.80f)
        }
        GlassTier.CARD -> resolveCardSurfaceAlpha(config, palette.isDark)
    }.coerceIn(0.20f, 1f)

    val resolvedFallbackSurfaceColor = when {
        hasExplicitTranslucentTint -> tintOverride
        isSolidTint -> tintOverride
        useHazeFallback -> surfaceColor
        else -> baseFillColor.copy(alpha = effectiveNoBlurAlpha)
    }

    val opticalPlan = resolveGlassOpticalPlan(config, pureFrostOnText, tier)
    val outerBorder = borderColorOverride ?: remember(config.glassMode, config.eInkFastMode, palette.isDark, palette.divider, tier, pureFrostOnText) {
        when {
            config.eInkFastMode -> palette.divider
            config.glassMode == GlassMode.PURE_PAPER -> if (palette.isDark) {
                Color.White.copy(alpha = if (tier == GlassTier.CHROME || tier == GlassTier.SHEET) 0.11f else 0.08f)
            } else {
                Color(0xFF2B2620).copy(alpha = if (tier == GlassTier.CHROME || tier == GlassTier.SHEET) 0.095f else 0.075f)
            }
            palette.isDark && pureFrostOnText -> Color.White.copy(alpha = 0.12f)
            palette.isDark -> Color.White.copy(alpha = if (tier == GlassTier.CHROME || tier == GlassTier.SHEET) 0.20f else 0.14f)
            pureFrostOnText -> Color.White.copy(alpha = if (tier == GlassTier.PILL) 0.82f else 0.74f)
            else -> Color.White.copy(alpha = 0.68f)
        }
    }

    val shadowColor = remember(palette.isDark, pureFrostOnText, tier, config.glassMode) {
        when {
            config.glassMode == GlassMode.PURE_PAPER -> if (palette.isDark) {
                Color.Black.copy(alpha = if (tier == GlassTier.SHEET) 0.34f else 0.22f)
            } else {
                Color(0xFF2B2620).copy(alpha = if (tier == GlassTier.SHEET) 0.085f else 0.055f)
            }
            palette.isDark -> Color.Black.copy(alpha = if (pureFrostOnText) 0.40f else if (tier == GlassTier.CARD) 0.22f else 0.30f)
            pureFrostOnText -> Color(0xFF0F172A).copy(alpha = if (tier == GlassTier.PILL) 0.10f else 0.08f)
            tier == GlassTier.CARD -> Color(0xFF0F172A).copy(alpha = 0.055f)
            else -> Color(0xFF0F172A).copy(alpha = if (tier == GlassTier.CHROME) 0.082f else 0.075f)
        }
    }

    val effectiveScrollOverlapProvider: (() -> Float)? = if (scrollAdaptive) {
        scrollOverlapProvider ?: LocalFloatingHeaderScrollOverlap.current
    } else {
        scrollOverlapProvider
    }

    if (useAgslLens && backdrop != null) {
        val blurRadius = maxOf(opticalPlan.effectiveBlurDp.dp, minBackdropBlurDp)
        val strength = config.glassLensStrength.coerceIn(0.25f, 1.60f)
        val refractHeight = (if (tier == GlassTier.SHEET) 16f else if (tier == GlassTier.PILL) 12f else 15f) * strength
        val refractAmount = (if (tier == GlassTier.SHEET) 28f else if (tier == GlassTier.PILL) 22f else 28f) * strength
        val glassShadowRadius = elevation ?: when (tier) {
            GlassTier.SHEET -> 10.dp
            GlassTier.CHROME -> if (palette.isDark) 11.dp else 9.5.dp
            GlassTier.PILL -> 5.dp
            GlassTier.CARD -> 4.dp
        }
        // 双极薄水晶曲面微光泽：浅色顶部捉天光 + 中部清透 + 底部微冷折射收边，在纯白底上也呈现立体曲面玻璃厚度
        val sheenBrush = remember(palette.isDark, pureFrostOnText) {
            if (palette.isDark) {
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.055f),
                    0.34f to Color.Transparent
                )
            } else if (pureFrostOnText) {
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.05f),
                    0.34f to Color.Transparent
                )
            } else {
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.22f),
                    0.30f to Color.Transparent,
                    0.82f to Color.Transparent,
                    1f to Color(0xFF0F172A).copy(alpha = 0.032f)
                )
            }
        }
        // 深色/OLED 阅读器 PureFrost 顶缘极微强调色环境反光（0.05f）
        val pureFrostDarkAccentRim = remember(pureFrostOnText, palette.isDark, palette.accent) {
            if (pureFrostOnText && palette.isDark) {
                Brush.verticalGradient(
                    0f to palette.accent.copy(alpha = 0.05f),
                    0.26f to Color.Transparent
                )
            } else {
                null
            }
        }
        val tiltAngleProvider = LocalGlassLightAngle.current
        val swipeShiftProvider = LocalGlassSwipeShift.current
        val breathShiftProvider = LocalGlassBreathShift.current
        val highlightFrozenProvider = LocalGlassHighlightFrozen.current
        val lastHighlightAngleRef = remember { floatArrayOf(GOLDEN_STATIC_LIGHT_ANGLE) }
        val lastQuantizedExtraBlurRef = remember { floatArrayOf(0f) }
        val lightFieldMultiplier = resolveEffectiveLightFieldMultiplier(config)
        val useTiltSpecular = isActiveTab && !pureFrostOnText && lightFieldMultiplier > 0.01f && !LuminaMotion.isMotionDisabled(config)
        val agslSpatialAnchor = remember { SpatialWindowAnchor() }
        val agslGlintCache = remember { SpatialGlintDrawCache() }
        val agslSweepCache = remember { SpatialSweepDrawCache() }
        val agslHostView = LocalView.current
        val agslTabRootHolder = LocalTabRootCoordinates.current
        val staticHighlight = remember(tier, palette.isDark, pureFrostOnText) {
            resolveGlassHighlight(tier = tier, isDark = palette.isDark, pureFrostOnText = pureFrostOnText, lightAngle = 45f)
        }
        // 阅读器正上方保持静态冷霜水晶质感；非阅读器浅色去浊收白（0.12f），避免低不透明度仍发奶白
        val effectiveAgslSurfaceColor = when {
            isSolidTint || hasExplicitTranslucentTint -> surfaceColor
            pureFrostOnText && !palette.isDark && baseColorOverride == null ->
                lerp(baseFillColor, Color.White, 0.45f).copy(alpha = computedAlpha)
            !pureFrostOnText && !palette.isDark && baseColorOverride == null ->
                lerp(baseFillColor, Color.White, 0.12f).copy(alpha = computedAlpha)
            else -> surfaceColor
        }
        val lightCrystalContactBorder = remember {
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.90f),
                0.48f to Color(0xFF0F172A).copy(alpha = 0.065f),
                1f to Color(0xFF0F172A).copy(alpha = 0.125f)
            )
        }
        // PureFrost 零离屏成本精细顶亮边；暗夜阅读器压柔至 White 0.12f 0.5dp 自然融入暗夜纸面
        val noHighlightRimBrush = remember(palette.isDark, pureFrostOnText) {
            if (palette.isDark && pureFrostOnText) {
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.12f),
                    0.50f to Color.White.copy(alpha = 0.07f),
                    1f to Color.White.copy(alpha = 0.12f)
                )
            } else if (palette.isDark) {
                Brush.verticalGradient(
                    0f to Color(0xFFE6F0FF).copy(alpha = 0.20f),
                    0.55f to Color.White.copy(alpha = 0.10f),
                    1f to Color.White.copy(alpha = 0.06f)
                )
            } else {
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.88f),
                    0.55f to Color.White.copy(alpha = 0.36f),
                    1f to Color(0xFF0F172A).copy(alpha = 0.045f)
                )
            }
        }
        val agslBorderModifier = when {
            borderColorOverride != null -> Modifier.border(0.75.dp, borderColorOverride, effectiveShape)
            !opticalPlan.enableHighlight -> Modifier.border(
                width = if (pureFrostOnText && !palette.isDark) 0.75.dp else 0.5.dp,
                brush = noHighlightRimBrush,
                shape = effectiveShape
            )
            !palette.isDark -> Modifier.border(0.70.dp, lightCrystalContactBorder, effectiveShape)
            else -> Modifier
        }
        val tierCornerRadiusDp = glassCornerRadius(tier, config.cornerRadiusStyle)
        val usePrebakedSoftShadow = glassShadowRadius > 0.dp && (tier == GlassTier.CHROME || tier == GlassTier.SHEET || useSoftOuterShadow)

        // 用 key(effectiveShape) 确保切换柔和/标准/利落微圆角时同步重建 AGSL drawBackdrop 裁剪与 Outline，彻底根治四角露月牙错位。
        // v3.6.0 治本解耦：将 120Hz 水光呼吸与因果流光层从 drawBackdrop 节点剥离为独立兄弟 Spacer，
        // 彻底斩断 breathShift 每帧绑架底层 blur + lens 重算的 30fps GPU 死循环（0 视觉缩水、待机重模糊清零）。
        // v3.9.2 选项四视觉增强：预烘焙 0.5x 柔光外影缓存（零离屏 FBO、零每帧模糊）+ 360° 实时 SDF 玻璃内壁厚光 + 紧致底栏局部 depthEffect。
        key(effectiveShape) {
            Box(
                propagateMinConstraints = true,
                modifier = modifier
                    .onGloballyPositioned { coords ->
                        if (isActiveTab) {
                            agslSpatialAnchor.update(
                                coords,
                                agslHostView.width.toFloat(),
                                agslHostView.height.toFloat(),
                                notifyScrollParallax = config.glassScrollParallaxStrength > 0.01f,
                                tabRootCoordinates = agslTabRootHolder?.coordinates
                            )
                        }
                    }
                    .then(
                        if (usePrebakedSoftShadow) {
                            Modifier.drawBehind {
                                val cornerPx = if (tierCornerRadiusDp >= 900.dp) {
                                    size.minDimension * 0.5f
                                } else {
                                    tierCornerRadiusDp.toPx().coerceAtMost(size.minDimension * 0.5f)
                                }
                                drawCachedGlassOuterShadow(
                                    cornerRadiusPx = cornerPx,
                                    shadowRadiusPx = glassShadowRadius.toPx(),
                                    shadowColor = shadowColor,
                                    isDark = palette.isDark,
                                    yOffsetPx = (glassShadowRadius.toPx() * 0.28f).coerceAtLeast(1.5.dp.toPx())
                                )
                            }
                        } else if (glassShadowRadius > 0.dp) {
                            Modifier.shadow(
                                elevation = glassShadowRadius,
                                shape = effectiveShape,
                                clip = false,
                                ambientColor = shadowColor,
                                spotColor = shadowColor
                            )
                        } else {
                            Modifier
                        }
                    )
                    .then(agslBorderModifier)
            ) {
                // Layer 1：底层纯光学折射与模糊层（完全不订阅 breathShift，避免多余 graphicsLayer 造成 Scratch RT 暴涨）
                Spacer(
                    modifier = Modifier
                        .matchParentSize()
                        .drawBackdrop(
                            backdrop = backdrop,
                            shape = { effectiveShape },
                            effects = {
                                val scrollOptics = if (effectiveScrollOverlapProvider != null && !pureFrostOnText) {
                                    resolveFloatingHeaderOptics(config, palette.isDark, effectiveScrollOverlapProvider.invoke())
                                } else {
                                    FloatingHeaderOptics(0f, 0f)
                                }
                                val surfaceAreaPx = size.width * size.height
                                val viewportAreaPx = (agslHostView.width.toFloat() * agslHostView.height.toFloat())
                                    .coerceAtLeast(surfaceAreaPx)
                                val adaptiveBudget = resolveAdaptiveGlassBudget(
                                    surfaceAreaPx = surfaceAreaPx,
                                    viewportAreaPx = viewportAreaPx,
                                    tier = tier
                                )
                                // 保持 effects 节点拓扑恒定：绝不在滑屏启停帧动态增删 colorControls / lens，彻底消除 RenderEffect 重建顿挫
                                if (opticalPlan.enableVibrancy) {
                                    // 克制苹果光学调色（饱和度收至 1.10~1.16，通透不艳俗；PureFrost 严禁调用）
                                    if (palette.isDark) {
                                        colorControls(brightness = -0.02f, contrast = 1.04f, saturation = 1.15f)
                                    } else {
                                        colorControls(brightness = 0.015f, contrast = 0.99f, saturation = 1.14f)
                                    }
                                }
                                // 滚动期将 extraBlurDp 按 2dp 步进量化（最多 3 个缓存档），按真实玻璃面积自适配平滑收紧超大模糊核上限
                                val quantizedExtraBlur = if (highlightFrozenProvider()) {
                                    lastQuantizedExtraBlurRef[0]
                                } else {
                                    (kotlin.math.round(scrollOptics.extraBlurDp / 2f) * 2f).also {
                                        lastQuantizedExtraBlurRef[0] = it
                                    }
                                }
                                val dynamicBlurDp = (blurRadius.value + quantizedExtraBlur)
                                    .coerceIn(4f, adaptiveBudget.blurCapDp)
                                blur(dynamicBlurDp.dp.toPx())
                                if (opticalPlan.enableLens && size.minDimension > 2f) {
                                    val cornerCapPx = if (tierCornerRadiusDp >= 900.dp) {
                                        size.minDimension * 0.5f
                                    } else {
                                        tierCornerRadiusDp.toPx()
                                    }
                                    val clampedH = minOf(
                                        refractHeight.dp.toPx(),
                                        size.minDimension * 0.42f,
                                        (cornerCapPx * 0.85f).coerceAtLeast(2f)
                                    )
                                    val clampedA = minOf(refractAmount.dp.toPx(), size.minDimension * 0.64f)
                                    val effectiveDepthEffect = adaptiveBudget.allowDepthEffect ||
                                        (preferDepthEffect && tier == GlassTier.CHROME && surfaceAreaPx <= 260_000f)
                                    lens(
                                        refractionHeight = clampedH,
                                        refractionAmount = clampedA,
                                        depthEffect = effectiveDepthEffect
                                    )
                                }
                            },
                            highlight = {
                                if (!opticalPlan.enableHighlight) {
                                    null
                                } else if (useTiltSpecular) {
                                    val quantized = if (highlightFrozenProvider()) {
                                        lastHighlightAngleRef[0]
                                    } else {
                                        agslSpatialAnchor.observeDrawTick()
                                        val baseDeg = if (config.glassTiltHighlightEnabled) tiltAngleProvider() else GOLDEN_STATIC_LIGHT_ANGLE
                                        val spatialDeg = computeSpatialGlassLightAngle(
                                            globalLightAngleDeg = baseDeg,
                                            centerX = agslSpatialAnchor.centerX,
                                            centerY = agslSpatialAnchor.centerY,
                                            viewportWidthPx = agslSpatialAnchor.viewportWidth,
                                            viewportHeightPx = agslSpatialAnchor.viewportHeight,
                                            parallaxStrength = config.glassScrollParallaxStrength
                                        )
                                        // 对 backdrop.Highlight 光角做 8° 量化，大幅削减离屏 512x256 RT 抖动与 draw command 耗时
                                        quantizeLightAngleBucket(spatialDeg, stepDeg = 8).toFloat().also {
                                            lastHighlightAngleRef[0] = it
                                        }
                                    }
                                    resolveGlassHighlight(
                                        tier = tier,
                                        isDark = palette.isDark,
                                        pureFrostOnText = false,
                                        lightAngle = quantized
                                    )
                                } else {
                                    staticHighlight
                                }
                            },
                            shadow = { null },
                            innerShadow = { null },
                            onDrawSurface = {
                                val scrollOptics = if (effectiveScrollOverlapProvider != null && !pureFrostOnText && !isSolidTint && !hasExplicitTranslucentTint) {
                                    resolveFloatingHeaderOptics(config, palette.isDark, effectiveScrollOverlapProvider.invoke())
                                } else {
                                    FloatingHeaderOptics(0f, 0f)
                                }
                                val finalSurfaceColor = if (scrollOptics.extraTintAlpha > 0.001f) {
                                    effectiveAgslSurfaceColor.copy(
                                        alpha = (effectiveAgslSurfaceColor.alpha + scrollOptics.extraTintAlpha).coerceIn(0.06f, 0.92f)
                                    )
                                } else {
                                    effectiveAgslSurfaceColor
                                }
                                drawRect(finalSurfaceColor)
                                if (tintOverride == null) {
                                    drawRect(sheenBrush)
                                }
                                if (pureFrostDarkAccentRim != null && tintOverride == null) {
                                    drawRect(pureFrostDarkAccentRim)
                                }
                            }
                        )
                )

                // Layer 2：独立流光/呼吸叠加层（挂独立轻量 graphicsLayer DisplayList 隔离，0 额外离屏 FBO 且不脏染 Layer 1）
                if (tintOverride == null && useTiltSpecular && (tier == GlassTier.CHROME || tier == GlassTier.SHEET)) {
                    Spacer(
                        modifier = Modifier
                            .matchParentSize()
                            .graphicsLayer {}
                            .clip(effectiveShape)
                            .drawBehind {
                                agslSpatialAnchor.observeDrawTick()
                                val globalAngle = if (config.glassTiltHighlightEnabled) tiltAngleProvider() else GOLDEN_STATIC_LIGHT_ANGLE
                                val localAngle = computeSpatialGlassLightAngle(
                                    globalLightAngleDeg = globalAngle,
                                    centerX = agslSpatialAnchor.centerX,
                                    centerY = agslSpatialAnchor.centerY,
                                    viewportWidthPx = agslSpatialAnchor.viewportWidth,
                                    viewportHeightPx = agslSpatialAnchor.viewportHeight,
                                    parallaxStrength = config.glassScrollParallaxStrength
                                )
                                val phaseShift = computeSpatialPhaseShift(
                                    centerX = agslSpatialAnchor.centerX,
                                    centerY = agslSpatialAnchor.centerY,
                                    viewportWidthPx = agslSpatialAnchor.viewportWidth,
                                    viewportHeightPx = agslSpatialAnchor.viewportHeight,
                                    parallaxStrength = config.glassScrollParallaxStrength
                                )
                                val swipeShift = swipeShiftProvider()
                                val breathShift = breathShiftProvider()
                                val localDrift = phaseShift * 0.28f
                                val worldBeams = computeWorldBeamField(
                                    globalAngleDeg = globalAngle,
                                    swipeShift = swipeShift,
                                    breathShift = breathShift,
                                    localRefractionDrift = localDrift
                                )
                                val (coupledSweepCenter, coupledBoost) = if (agslSpatialAnchor.isValid) {
                                    computeCardWorldBeamCoupling(
                                        originX = agslSpatialAnchor.originX,
                                        centerY = agslSpatialAnchor.centerY,
                                        cardWidthPx = size.width,
                                        viewportWidthPx = agslSpatialAnchor.viewportWidth,
                                        viewportHeightPx = agslSpatialAnchor.viewportHeight,
                                        field = worldBeams
                                    )
                                } else {
                                    computeCausalSweepCenter(localAngle, phaseShift, swipeShift + breathShift) to 1.0f
                                }
                                val tierMult = (if (tier == GlassTier.CHROME) 1.0f else 0.78f) * lightFieldMultiplier
                                val isTopHalf = agslSpatialAnchor.isValid && agslSpatialAnchor.centerY < agslSpatialAnchor.viewportHeight * 0.5f
                                drawLiquidTiltSpecularSweep(
                                    angleDeg = localAngle,
                                    isDark = palette.isDark,
                                    intensity = (0.98f * tierMult).coerceAtMost(1.60f),
                                    includeThinFilmRim = opticalPlan.enableLens,
                                    spatialPhaseShift = phaseShift,
                                    swipeShift = swipeShift + breathShift,
                                    accentColor = palette.accent,
                                    prismDispersion = config.glassPrismDispersion,
                                    accentRimTintStrength = config.glassAccentRimTintStrength,
                                    mirrorSign = if (isTopHalf) -1f else 1f,
                                    showSparkle = true,
                                    whitePeakScale = effectiveOpticalRole.whitePeakScale,
                                    worldAnchor = agslSpatialAnchor.takeIf { it.isValid },
                                    worldBeams = worldBeams,
                                    cache = agslSweepCache
                                )
                                val cornerPx = if (tierCornerRadiusDp >= 900.dp) {
                                    size.minDimension * 0.5f
                                } else {
                                    tierCornerRadiusDp.toPx().coerceAtMost(size.minDimension * 0.5f)
                                }
                                drawLiquidSpatialCornerGlint(
                                    cornerRadiusPx = cornerPx,
                                    angleDeg = localAngle,
                                    isDark = palette.isDark,
                                    intensity = tierMult.coerceAtMost(1.75f),
                                    includeAmbientCurvatureSheen = false,
                                    accentColor = palette.accent,
                                    prismDispersion = config.glassPrismDispersion,
                                    innerCausticStrength = config.glassInnerCausticStrength,
                                    accentRimTintStrength = config.glassAccentRimTintStrength,
                                    sweepCenter = coupledSweepCenter,
                                    sweepBoost = coupledBoost,
                                    cache = agslGlintCache
                                )
                            }
                    )
                }

                // Layer 3：锐利内容层（按 effectiveShape 硬件圆角裁切，根治底栏凹槽背景/抽屉滚动内容冲出圆角露出直角方块；
                // 外层 Box 保持不裁切以保留 Layer 1 外投影，外层 propagateMinConstraints=true 确保本层与外层严格同尺寸）
                Box(
                    modifier = Modifier.clip(effectiveShape)
                ) {
                    CompositionLocalProvider(
                        LocalLuminaBackdrop provides null,
                        LocalLuminaHazeState provides null,
                        LocalInsideGlassContainer provides (insideGlassContainer || providesInsideGlass)
                    ) {
                        content()
                    }
                }
            }
        }
        return
    }

    val resolvedElevation = elevation ?: when {
        config.eInkFastMode -> 0.dp
        config.glassMode == GlassMode.PURE_PAPER -> if (tier == GlassTier.SHEET) 6.dp else 1.dp
        else -> when (tier) {
            GlassTier.CHROME -> if (palette.isDark) 10.dp else 8.dp
            GlassTier.SHEET -> 14.dp
            GlassTier.CARD -> if (palette.isDark) 1.5.dp else 2.dp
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

    val activePresetId = remember(config.glassMode, config.activeGlassPresetId, config.glassOpacity) {
        GlassPresetProfiles.resolveActivePresetId(config)
    }
    val isCrystalCard = activePresetId == GlassPresetProfiles.PRESET_CRYSTAL
    val isFrostedLite = config.glassMode == GlassMode.FROSTED_LITE

    val fallbackTopGlowBrush = remember(palette.isDark, tier, isCrystalCard, isFrostedLite) {
        val topRimAlpha = if (palette.isDark) {
            when (tier) {
                GlassTier.CHROME, GlassTier.SHEET -> if (isFrostedLite) 0.13f else 0.10f
                GlassTier.CARD -> if (isCrystalCard || isFrostedLite) 0.08f else 0.04f
                GlassTier.PILL -> 0.06f
            }
        } else {
            when (tier) {
                GlassTier.CHROME, GlassTier.SHEET -> if (isFrostedLite) 0.38f else 0.24f
                GlassTier.CARD -> if (isCrystalCard || isFrostedLite) 0.28f else 0.14f
                GlassTier.PILL -> if (isFrostedLite) 0.26f else 0.18f
            }
        }
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = topRimAlpha),
            if ((isCrystalCard || isFrostedLite) && tier != GlassTier.PILL) 0.30f to Color.Transparent else 0.18f to Color.Transparent
        )
    }

    val fallbackBorderBrush = remember(outerBorder, config.glassMode, palette.isDark, borderColorOverride, tier, pureFrostOnText, isCrystalCard, isFrostedLite) {
        when {
            borderColorOverride != null || config.glassMode == GlassMode.PURE_PAPER -> SolidColor(outerBorder)
            isFrostedLite -> if (palette.isDark) {
                Brush.verticalGradient(
                    0f to Color(0xFFEAF2FF).copy(alpha = if (tier == GlassTier.CHROME || tier == GlassTier.SHEET) 0.24f else 0.18f),
                    0.48f to Color.White.copy(alpha = 0.09f),
                    1f to Color.White.copy(alpha = 0.055f)
                )
            } else {
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.94f),
                    0.48f to Color.White.copy(alpha = 0.44f),
                    1f to Color(0xFF0F172A).copy(alpha = if (tier == GlassTier.CHROME || tier == GlassTier.SHEET) 0.085f else 0.065f)
                )
            }
            tier == GlassTier.CARD && isCrystalCard -> if (palette.isDark) {
                Brush.verticalGradient(
                    0f to Color(0xFFEAF2FF).copy(alpha = 0.26f),
                    0.45f to Color.White.copy(alpha = 0.10f),
                    1f to Color.White.copy(alpha = 0.06f)
                )
            } else {
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.92f),
                    0.50f to Color.White.copy(alpha = 0.45f),
                    1f to Color(0xFF0F172A).copy(alpha = 0.075f)
                )
            }
            tier == GlassTier.CARD -> if (palette.isDark) {
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.14f),
                    0.55f to Color.White.copy(alpha = 0.08f),
                    1f to Color.White.copy(alpha = 0.05f)
                )
            } else {
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.72f),
                    0.55f to Color(0xFF0F172A).copy(alpha = 0.04f),
                    1f to Color(0xFF0F172A).copy(alpha = 0.06f)
                )
            }
            palette.isDark && pureFrostOnText -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.12f),
                0.50f to Color.White.copy(alpha = 0.07f),
                1f to Color.White.copy(alpha = 0.12f)
            )
            palette.isDark -> Brush.verticalGradient(
                0f to outerBorder,
                0.55f to outerBorder.copy(alpha = outerBorder.alpha * 0.50f),
                1f to outerBorder.copy(alpha = outerBorder.alpha * 0.28f)
            )
            else -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.86f),
                0.55f to Color(0xFF0F172A).copy(alpha = 0.025f),
                1f to Color(0xFF0F172A).copy(alpha = 0.045f)
            )
        }
    }
    val fallbackBorderWidth = when {
        config.glassMode == GlassMode.PURE_PAPER -> if (tier == GlassTier.CHROME || tier == GlassTier.SHEET) 0.70.dp else 0.60.dp
        isFrostedLite -> if (tier == GlassTier.CHROME || tier == GlassTier.SHEET) 0.80.dp else 0.70.dp
        tier == GlassTier.CARD && isCrystalCard -> 0.75.dp
        tier == GlassTier.CARD || (palette.isDark && pureFrostOnText) -> 0.5.dp
        else -> 0.6.dp
    }

    val fallbackTiltAngleProvider = LocalGlassLightAngle.current
    val fallbackHighlightFrozenProvider = LocalGlassHighlightFrozen.current
    val cardGlintIntensity = remember(
        config.eInkFastMode,
        config.glassMode,
        config.activeGlassPresetId,
        config.glassOpacity,
        config.glassLightFieldTier,
        config.glassLightIntensity
    ) {
        resolveCardOpticalGlintIntensity(config)
    }
    val useCardSpatialGlint = cardGlintIntensity > 0.01f &&
        tintOverride == null &&
        !pureFrostOnText &&
        tier == GlassTier.CARD &&
        !LuminaMotion.isMotionDisabled(config)
    val cardSpatialAnchor = remember { SpatialWindowAnchor() }
    val cardGlintCache = remember { SpatialGlintDrawCache() }
    val cardSweepCache = remember { SpatialSweepDrawCache() }
    val cardHostView = LocalView.current
    val cardTabRootHolder = LocalTabRootCoordinates.current

    val fallbackSoftShadowRadius = when {
        config.eInkFastMode -> 0.dp
        config.glassMode == GlassMode.PURE_PAPER -> when {
            tier == GlassTier.SHEET -> elevation ?: if (palette.isDark) 10.dp else 8.dp
            tier == GlassTier.CHROME || useSoftOuterShadow -> elevation ?: if (palette.isDark) 8.dp else 6.dp
            else -> 0.dp
        }
        useSoftOuterShadow || (isFrostedLite && (tier == GlassTier.CHROME || tier == GlassTier.SHEET)) ->
            elevation ?: if (palette.isDark) 11.dp else 9.5.dp
        else -> 0.dp
    }
    val fallbackCornerRadiusDp = glassCornerRadius(tier, config.cornerRadiusStyle)

    // v3.3.0 彻底消除光效糊字：全部斜光束与边缘因果流光严格绘制在 drawContent() 之前，
    // 100% 保留天窗 2~3 道错落光质感，同时让卡片文字与图标像丝印般锐利浮于最表层；
    // v3.4.1 接入 Tab 归位基准坐标锚点（cardTabRootHolder）：滑屏推拉全程卡片相对坐标恒定不变，
    // 首次滑入第 0 帧即命中世界天窗 2~3 道错落彩光，彻底消灭退化居中白光与落停跳光，且 0 脏染 mainBackdrop。
    Box(
        modifier = modifier
            .onGloballyPositioned { coords ->
                val rootCoords = cardTabRootHolder?.coordinates
                val canUpdate = useCardSpatialGlint && (
                    rootCoords != null || !fallbackHighlightFrozenProvider() || !cardSpatialAnchor.isValid
                )
                if (canUpdate) {
                    cardSpatialAnchor.update(
                        coords,
                        cardHostView.width.toFloat(),
                        cardHostView.height.toFloat(),
                        notifyScrollParallax = config.glassScrollParallaxStrength > 0.01f,
                        tabRootCoordinates = rootCoords
                    )
                }
            }
            .then(
                if (fallbackSoftShadowRadius > 0.dp) {
                    Modifier.drawBehind {
                        val cornerPx = if (fallbackCornerRadiusDp >= 900.dp) {
                            size.minDimension * 0.5f
                        } else {
                            fallbackCornerRadiusDp.toPx().coerceAtMost(size.minDimension * 0.5f)
                        }
                        drawCachedGlassOuterShadow(
                            cornerRadiusPx = cornerPx,
                            shadowRadiusPx = fallbackSoftShadowRadius.toPx(),
                            shadowColor = shadowColor,
                            isDark = palette.isDark,
                            yOffsetPx = (fallbackSoftShadowRadius.toPx() * 0.28f).coerceAtLeast(1.5.dp.toPx())
                        )
                    }
                } else {
                    Modifier.shadow(
                        elevation = resolvedElevation,
                        shape = effectiveShape,
                        ambientColor = shadowColor,
                        spotColor = shadowColor,
                        clip = false
                    )
                }
            )
            .clip(effectiveShape)
            .then(fillModifier)
            .drawWithContent {
                if (!config.eInkFastMode && config.glassMode != GlassMode.PURE_PAPER && tintOverride == null) {
                    drawRect(brush = fallbackTopGlowBrush)
                }
                if (useCardSpatialGlint) {
                    cardSpatialAnchor.observeDrawTick()
                    val rawAngle = if (config.glassTiltHighlightEnabled && !LuminaMotion.isMotionDisabled(config)) {
                        fallbackTiltAngleProvider()
                    } else {
                        GOLDEN_STATIC_LIGHT_ANGLE
                    }
                    val cardViewportArea = (cardHostView.width.toFloat() * cardHostView.height.toFloat()).coerceAtLeast(1f)
                    val cardTiltStep = resolveAdaptiveGlassBudget(
                        surfaceAreaPx = size.width * size.height,
                        viewportAreaPx = cardViewportArea,
                        tier = GlassTier.CARD
                    ).cardTiltQuantizeDeg
                    val baseAngle = if (cardTiltStep > 0.2f) {
                        kotlin.math.round(rawAngle / cardTiltStep) * cardTiltStep
                    } else {
                        rawAngle
                    }
                    val localAngle = computeSpatialGlassLightAngle(
                        globalLightAngleDeg = baseAngle,
                        centerX = cardSpatialAnchor.centerX,
                        centerY = cardSpatialAnchor.centerY,
                        viewportWidthPx = cardSpatialAnchor.viewportWidth,
                        viewportHeightPx = cardSpatialAnchor.viewportHeight,
                        parallaxStrength = config.glassScrollParallaxStrength
                    )
                    val cardCornerPx = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle)
                        .toPx()
                        .coerceAtMost(size.minDimension * 0.5f)
                    val cardStaggerShift = computeCardOpticalStaggerShift(
                        centerX = cardSpatialAnchor.centerX,
                        centerY = cardSpatialAnchor.centerY,
                        viewportWidthPx = cardSpatialAnchor.viewportWidth,
                        viewportHeightPx = cardSpatialAnchor.viewportHeight,
                        parallaxStrength = config.glassScrollParallaxStrength
                    )
                    // 方案 C：整屏天窗 2~3 道全局空间光束 + 卡缝极轻厚玻璃折射微漂移 + 角色分级柔和衰减
                    val cardWorldBeams = computeWorldBeamField(
                        globalAngleDeg = baseAngle,
                        swipeShift = 0f,
                        breathShift = 0f,
                        localRefractionDrift = cardStaggerShift * 0.065f
                    )
                    val (cardCoupledCenter, cardCoupledBoost) = if (cardSpatialAnchor.isValid) {
                        computeCardWorldBeamCoupling(
                            originX = cardSpatialAnchor.originX,
                            centerY = cardSpatialAnchor.centerY,
                            cardWidthPx = size.width,
                            viewportWidthPx = cardSpatialAnchor.viewportWidth,
                            viewportHeightPx = cardSpatialAnchor.viewportHeight,
                            field = cardWorldBeams
                        )
                    } else {
                        computeCausalSweepCenter(localAngle, cardStaggerShift, 0f) to 0.85f
                    }
                    val roleSweepIntensity = (cardGlintIntensity * effectiveOpticalRole.sweepScale).coerceIn(0f, 1.55f)
                    val roleRimIntensity = (cardGlintIntensity * effectiveOpticalRole.rimScale).coerceIn(0f, 1.65f)
                    drawLiquidTiltSpecularSweep(
                        angleDeg = localAngle,
                        isDark = palette.isDark,
                        intensity = roleSweepIntensity,
                        includeThinFilmRim = false,
                        spatialPhaseShift = cardStaggerShift,
                        swipeShift = 0f,
                        accentColor = palette.accent,
                        prismDispersion = config.glassPrismDispersion,
                        accentRimTintStrength = config.glassAccentRimTintStrength,
                        whitePeakScale = effectiveOpticalRole.whitePeakScale,
                        worldAnchor = cardSpatialAnchor.takeIf { it.isValid },
                        worldBeams = cardWorldBeams,
                        cache = cardSweepCache
                    )
                    drawLiquidSpatialCornerGlint(
                        cornerRadiusPx = cardCornerPx,
                        angleDeg = localAngle,
                        isDark = palette.isDark,
                        intensity = roleRimIntensity,
                        includeAmbientCurvatureSheen = false,
                        accentColor = palette.accent,
                        prismDispersion = config.glassPrismDispersion,
                        innerCausticStrength = config.glassInnerCausticStrength,
                        accentRimTintStrength = config.glassAccentRimTintStrength,
                        sweepCenter = cardCoupledCenter,
                        sweepBoost = cardCoupledBoost * effectiveOpticalRole.rimScale,
                        cache = cardGlintCache
                    )
                }
                drawContent()
            }
            .border(fallbackBorderWidth, fallbackBorderBrush, effectiveShape),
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
 * 将高光入射角按步进（默认 2°）量化，视觉平滑无察觉差异的同时将旋转期渐变 Brush 重建频次减半。
 */
internal fun quantizeLightAngleBucket(angleDeg: Float, stepDeg: Int = 2): Int {
    val safeStep = stepDeg.coerceAtLeast(1)
    return kotlin.math.round(angleDeg / safeStep.toFloat()).toInt() * safeStep
}

/**
 * 因果联动光源水平中心纯函数（斜光幕与边缘锐棱共用同一光学锚点 `[0.08..0.92]`）：
 * 以 45° 黄金角为中点、视觉静息落位 0.53f（避开左侧标题/图标区，顶栏/卡片/底栏整屏居中贯穿），
 * 随晃动、空间视差与切 Tab 滑屏速度同频横扫全宽。
 */
internal fun computeCausalSweepCenter(
    angleDeg: Float,
    spatialPhaseShift: Float = 0f,
    swipeShift: Float = 0f
): Float {
    val shift = (((angleDeg - GOLDEN_STATIC_LIGHT_ANGLE) / 55f) + spatialPhaseShift + swipeShift).coerceIn(-1.05f, 1.05f)
    return (0.53f + shift * 0.38f).coerceIn(0.08f, 0.92f)
}

/**
 * 预烘培 256x2 物理薄膜干涉光谱 1D LUT 解析器（`assets/textures/optical_thin_film_lut.png`）：
 * - 启动期一次性读取物理光学色标并缓存至内存（0 每帧分配、0 额外着色器采样器兼容风险）；
 * - 浅色模式自动映射加深提纯的珠宝级镀膜光谱（深冰晴蓝 -> 深鸢尾蓝紫 -> 琥珀琉璃金），
 *   在不扩宽光带的前提下显著增强浅色玻璃表面的对比度与通透质感。
 */
internal data class ThinFilmColors(
    val cool: Color,
    val mid: Color,
    val warm: Color,
    val secondary: Color,
    val caustic: Color
)

internal object ThinFilmLutPalette {
    private val defaultLight = ThinFilmColors(
        cool = Color(0xFF247FFF),
        mid = Color(0xFF6E54F0),
        warm = Color(0xFFE4812E),
        secondary = Color(0xFF9EC7FF),
        caustic = Color(0xFF3B93FF)
    )
    private val defaultDark = ThinFilmColors(
        cool = Color(0xFF64BFFF),
        mid = Color(0xFFB395FF),
        warm = Color(0xFFFFBB7E),
        secondary = Color(0xFFCDE6FF),
        caustic = Color(0xFF8CCBFF)
    )

    @Volatile
    private var bakedLight: ThinFilmColors = defaultLight

    @Volatile
    private var bakedDark: ThinFilmColors = defaultDark

    @Volatile
    private var loaded: Boolean = false

    fun resolve(isDark: Boolean): ThinFilmColors = if (isDark) bakedDark else bakedLight

    fun loadFromAssets(context: android.content.Context) {
        if (loaded) return
        loaded = true
        runCatching {
            context.assets.open("textures/optical_thin_film_lut.png").use { stream ->
                val bmp = android.graphics.BitmapFactory.decodeStream(stream) ?: return@use
                try {
                    if (bmp.width >= 256 && bmp.height >= 2) {
                        bakedLight = ThinFilmColors(
                            cool = Color(bmp.getPixel(56, 0)),
                            mid = Color(bmp.getPixel(118, 0)),
                            warm = Color(bmp.getPixel(208, 0)),
                            secondary = lerp(Color(bmp.getPixel(48, 0)), Color.White, 0.36f),
                            caustic = Color(bmp.getPixel(36, 0))
                        )
                        bakedDark = ThinFilmColors(
                            cool = Color(bmp.getPixel(56, 1)),
                            mid = Color(bmp.getPixel(118, 1)),
                            warm = Color(bmp.getPixel(208, 1)),
                            secondary = lerp(Color(bmp.getPixel(48, 1)), Color.White, 0.34f),
                            caustic = Color(bmp.getPixel(36, 1))
                        )
                    }
                } finally {
                    bmp.recycle()
                }
            }
        }
    }
}

/**
 * AGSL 圆角矩形 SDF 物理法线菲涅尔玻璃倒角流光着色器（API 33+，全进程共享单份预编译实例）：
 * - 基于解析 sdRoundRect 距离场与精确连续法线 dot(normal, lightDir)，任意宽高比卡片转角都均匀丝滑；
 * - 因果联动光束命中因子 `beamHit`：斜光幕扫过哪条边，哪条边的刀锋锐棱、微棱镜色散与焦散同步亮起；
 * - 四层严格预乘 Alpha Porter-Duff 合成：浅色外冷倒角边 + 宽软菲涅尔晕光 + 0.88dp 刀锋锐白主棱与微棱镜色散 + 内壁焦散细弧。
 */
internal const val LIQUID_GLINT_AGSL_SHADER: String = """
uniform float2 uResolution;
uniform float uCornerRadius;
uniform float uDensity;
uniform float2 uLightDir;
uniform float uIntensity;
uniform float uPrism;
uniform float uCaustic;
uniform float uIsDark;
uniform float uSweepCenter;
uniform float uSweepWidth;
uniform float uSweepBoost;
uniform half4 uCoolColor;
uniform half4 uMidColor;
uniform half4 uWarmColor;
uniform half4 uSecondaryColor;
uniform half4 uCausticOppColor;

half4 compositeOver(half4 dst, half3 srcRgb, float srcA) {
    half a = half(clamp(srcA, 0.0, 1.0));
    half invA = half(1.0) - a;
    return half4(dst.rgb * invA + srcRgb * a, dst.a * invA + a);
}

half4 main(float2 fragCoord) {
    float2 halfSize = uResolution * 0.5;
    float r = clamp(uCornerRadius, 0.0, min(halfSize.x, halfSize.y));
    float2 p = fragCoord - halfSize;
    float2 q = abs(p) - halfSize + float2(r, r);
    float dist = length(max(q, float2(0.0, 0.0))) + min(max(q.x, q.y), 0.0) - r;
    float d = -dist;
    if (d < -0.5) {
        return half4(0.0, 0.0, 0.0, 0.0);
    }

    float density = max(uDensity, 0.75);
    float dp = d / density;
    float edgeAA = smoothstep(-0.35, 0.75, d) * (1.0 - smoothstep(7.2, 9.2, dp));
    if (edgeAA <= 0.001) {
        return half4(0.0, 0.0, 0.0, 0.0);
    }

    // 因果单一主光刃联动：光丝掠过边缘处颜色加深锋芒亮起（绝不扩宽，保持精致刀锋边）
    float beamShift = (uSweepCenter - 0.50);
    float beamSpan = max(uResolution.x * max(uSweepWidth * 0.62, 0.09), 26.0);
    float beamCoord = (fragCoord.x - uResolution.x * (0.50 + beamShift * 0.80)) + (fragCoord.y - uResolution.y * 0.5) * 0.48;
    float tBeam = beamCoord / beamSpan;
    float beamHit = clamp(exp(-tBeam * tBeam * 2.8), 0.0, 1.0) * clamp(uSweepBoost, 0.0, 1.5);
    float bladeGain = 1.0 + 0.52 * beamHit;
    float prismGain = 1.0 + 0.56 * beamHit;
    float causticGain = 1.0 + 0.46 * beamHit;

    // 解析连续法线 + 轻微穹面方向调制（长边也能自然流光呼吸）
    float2 sgn = float2(p.x >= 0.0 ? 1.0 : -1.0, p.y >= 0.0 ? 1.0 : -1.0);
    float2 n;
    if (q.x > 0.0 && q.y > 0.0) {
        n = (q / max(length(q), 1e-4)) * sgn;
    } else if (q.x > q.y) {
        n = float2(sgn.x, 0.0);
    } else {
        n = float2(0.0, sgn.y);
    }
    float2 radialDir = p / max(length(p), 1e-4);
    float2 mixN = mix(n, radialDir, 0.22);
    float2 optN = mixN / max(length(mixN), 1e-4);

    float2 tanDir = float2(-uLightDir.y, uLightDir.x);
    float ndotl = dot(optN, uLightDir);
    float tang = dot(optN, tanDir);

    float primary = pow(max(clamp(ndotl, 0.0, 1.0), 1e-4), 2.4);
    float secondary = pow(max(clamp(-ndotl, 0.0, 1.0), 1e-4), 2.3) * 0.62;
    float prismEnv = (pow(max(clamp(ndotl, 0.0, 1.0), 1e-4), 1.12) + 0.42 * beamHit) * uPrism * prismGain;
    float coolW = clamp(pow(max(clamp(-tang, 0.0, 1.0), 1e-4), 1.18) * prismEnv, 0.0, 1.0);
    float warmW = clamp(pow(max(clamp(tang, 0.0, 1.0), 1e-4), 1.18) * prismEnv, 0.0, 1.0);
    float midBand = exp(-tang * tang * 5.2) * prismEnv * 0.88;
    float midW = clamp(midBand, 0.0, 1.0);

    bool isDark = uIsDark > 0.5;
    half4 outCol = half4(0.0, 0.0, 0.0, 0.0);

    // 层 1：浅色外冷折射倒角厚度边（加深青靛冷墨微轮廓，绝不扩宽，立体托起白底透明玻璃切角）
    if (!isDark) {
        float tBevel = (dp - 0.50) / 0.66;
        float bevelBand = exp(-tBevel * tBevel);
        float bevelShade = clamp(0.24 + clamp(-ndotl, 0.0, 1.0) * 0.76 + 0.24 * beamHit, 0.0, 1.25);
        float bevelA = bevelBand * bevelShade * min(0.38 * uIntensity, 0.44);
        outCol = compositeOver(outCol, half3(0.038, 0.075, 0.185), bevelA);
    }

    // 层 2：紧凑菲涅尔折射晕光（收紧衰减宽度不外溢，通过加深冷冰蓝→鸢尾紫→琥珀金提纯显色）
    float haloDecay = exp(-dp / 1.95) * smoothstep(0.0, 0.78, dp);
    float haloSpec = (0.36 * primary + 0.24 * secondary + 0.44 * (coolW + warmW) + 0.34 * midW + 0.36 * beamHit) * uIntensity;
    float haloA = clamp(haloDecay * haloSpec * (isDark ? 0.62 : 0.76), 0.0, isDark ? 0.40 : 0.54);
    half3 haloRgb = isDark ? half3(0.88, 0.94, 1.0) : half3(0.95, 0.97, 1.0);
    haloRgb = mix(haloRgb, uCoolColor.rgb, half(clamp(coolW * 0.78, 0.0, 0.88)));
    haloRgb = mix(haloRgb, uMidColor.rgb, half(clamp(midW * 0.68, 0.0, 0.80)));
    haloRgb = mix(haloRgb, uWarmColor.rgb, half(clamp(warmW * 0.72, 0.0, 0.84)));
    outCol = compositeOver(outCol, haloRgb, haloA);

    // 层 3：0.86dp 刀锋锐棱主线（略收锋不发粗）+ 加深薄膜虹彩色散（浅色压住白盖色，让流动棱彩清晰可见）
    float tBlade = (dp - 0.86) / 0.50;
    float bladeBand = exp(-tBlade * tBlade);
    half3 baseRgb = isDark ? half3(1.0, 1.0, 1.0) : half3(0.038, 0.075, 0.185);
    float baseA = (isDark ? 0.095 : 0.145) * uIntensity;
    half3 peakRgb = isDark ? half3(0.965, 0.980, 1.0) : half3(1.0, 1.0, 1.0);
    float coolPeak = (isDark ? 0.82 : 0.96) * uIntensity * prismGain;
    float midPeak = (isDark ? 0.64 : 0.78) * uIntensity * prismGain;
    float warmPeak = (isDark ? 0.74 : 0.90) * uIntensity * prismGain;
    float secPeak = (isDark ? 0.64 : 0.84) * uIntensity;
    float whitePeak = clamp((isDark ? 0.94 : 0.96) * uIntensity * bladeGain, 0.0, 1.0);

    half3 bladeRgb = baseRgb;
    float bladeA = baseA;
    float cw = clamp(coolW * 0.98, 0.0, 1.0);
    bladeRgb = mix(bladeRgb, uCoolColor.rgb, half(cw));
    bladeA = mix(bladeA, clamp(coolW * coolPeak, 0.0, 0.98), cw);

    float mw = clamp(midW * 0.82, 0.0, 1.0);
    bladeRgb = mix(bladeRgb, uMidColor.rgb, half(mw));
    bladeA = mix(bladeA, clamp(midW * midPeak, 0.0, 0.92), mw);

    float ww = clamp(warmW * 0.94, 0.0, 1.0);
    bladeRgb = mix(bladeRgb, uWarmColor.rgb, half(ww));
    bladeA = mix(bladeA, clamp(warmW * warmPeak, 0.0, 0.95), ww);

    float sw = clamp(secondary * 0.88, 0.0, 1.0);
    bladeRgb = mix(bladeRgb, uSecondaryColor.rgb, half(sw));
    bladeA = mix(bladeA, clamp(secondary * secPeak, 0.0, 0.88), sw);

    float pw = clamp(primary * (isDark ? 0.90 : 0.66) + beamHit * (isDark ? 0.56 : 0.42), 0.0, isDark ? 0.96 : 0.76);
    bladeRgb = mix(bladeRgb, peakRgb, half(pw));
    bladeA = mix(bladeA, whitePeak, pw);

    outCol = compositeOver(outCol, bladeRgb, bladeBand * bladeA);

    // 层 4：内壁二次全反射焦散细弧（2.7dp 紧凑内缩 + 浅色加深天青显色，不再在亮底隐身）
    if (uCaustic > 0.02) {
        float tCaustic = (dp - 2.7) / 0.58;
        float cBand = exp(-tCaustic * tCaustic);
        float cPrimary = pow(max(clamp(ndotl, 0.0, 1.0), 1e-4), 3.0) * 0.52;
        float cOpp = pow(max(clamp(-ndotl, 0.0, 1.0), 1e-4), 2.1) * 0.92;
        float cA = clamp((cPrimary + cOpp + beamHit * 0.42) * uCaustic * causticGain * uIntensity * (isDark ? 0.54 : 0.78), 0.0, isDark ? 0.68 : 0.86);
        float oppMix = clamp(cOpp / (cPrimary + cOpp + 0.0001) + (isDark ? 0.0 : 0.35), 0.0, 1.0);
        half3 cPrimRgb = isDark ? half3(0.918, 0.957, 1.0) : uCoolColor.rgb;
        half3 cRgb = mix(cPrimRgb, uCausticOppColor.rgb, half(oppMix));
        outCol = compositeOver(outCol, cRgb, cBand * cA);
    }

    // 层 5：360° 实时 SDF 玻璃内壁立体厚光深层（dp = 1.6..8.4dp，零额外 RT、零噪点，向光侧柔亮折光 + 背光侧极轻冷青折影）
    float depthBand = smoothstep(1.1, 3.0, dp) * exp(-max(dp - 2.4, 0.0) / 2.65);
    if (depthBand > 0.005) {
        float litInner = pow(max(clamp(ndotl, 0.0, 1.0), 1e-4), 1.45) + 0.28 * beamHit;
        float shadeInner = pow(max(clamp(-ndotl, 0.0, 1.0), 1e-4), 1.55);
        float litA = clamp(depthBand * litInner * uIntensity * (isDark ? 0.145 : 0.24), 0.0, isDark ? 0.18 : 0.28);
        half3 litRgb = isDark ? half3(0.90, 0.95, 1.0) : half3(1.0, 1.0, 1.0);
        outCol = compositeOver(outCol, litRgb, litA);

        float shadeA = clamp(depthBand * shadeInner * uIntensity * (isDark ? 0.13 : 0.095), 0.0, isDark ? 0.17 : 0.125);
        half3 shadeRgb = isDark ? half3(0.015, 0.025, 0.055) : half3(0.055, 0.11, 0.24);
        outCol = compositeOver(outCol, shadeRgb, shadeA);
    }

    // 纯物理 360° 液态水银连续倒角流光（去除人工硬角点，依靠解析 SDF 法线与内焦散自然流转）
    return outCol * half(edgeAA);
}
"""

/**
 * Apple iOS 26 / visionOS 级 3D 枕形液态玻璃曲面菲涅尔流光着色器（API 33+，全进程共享单份预编译实例）：
 * - 彻底摒弃人工几何贴纸，通过解析圆角矩形 3D 拱边法线 `N(nx, ny, nz)` 计算真实物理光学：
 *   1. 双峰丝绸曲面镜面掠光（主宽柔天光流 + 轻盈错位次折射波，绝无圆胖点光晕或生硬线条）；
 *   2. 3D 枕形拱边内菲涅尔折射光泽（0~11dp 边缘拱起自然亮起，背光侧浅底冷墨暗缘托出透明水晶厚重感）；
 *   3. 镜头镀膜级连续薄膜干涉光谱（天青冰蓝 → 珍珠亮白 → 淡薰衣草紫 → 暖香槟金随视角丝滑流彩）；
 *   4. 顶缘玻璃切工晶棱高光丝，与 360° 倒角流光无缝呼应。
 */
internal const val LIQUID_SWEEP_AGSL_SHADER: String = """
uniform float2 uResolution;
uniform float uDensity;
uniform float uSweepCenter;
uniform float uSweepWidth;
uniform float uIntensity;
uniform float uPrism;
uniform float uIsDark;
uniform float uThinFilm;
uniform float uMirrorSign;
uniform float uShowSparkle;
uniform float uWhiteScale;
uniform float uWorldMode;
uniform float2 uCardOrigin;
uniform float2 uViewportSize;
uniform float3 uBeamCenters;
uniform half4 uCoolColor;
uniform half4 uMidColor;
uniform half4 uWarmColor;

half4 compositeOver(half4 dst, half3 srcRgb, float srcA) {
    half a = half(clamp(srcA, 0.0, 1.0));
    half invA = half(1.0) - a;
    return half4(dst.rgb * invA + srcRgb * a, dst.a * invA + a);
}

half4 evalSingleBeam(
    half4 dst,
    float x,
    float weight,
    float verticalEnv,
    float topBand,
    bool isDark
) {
    float effInt = uIntensity * weight;
    if (effInt <= 0.005 || abs(x) > 3.2) {
        return dst;
    }
    half4 outCol = dst;

    // 1. 加深紧贴直斜光束的青靛冷墨折射暗边（反衬浅色白底上的锐利银白光芯，范围紧凑绝不发灰）
    float tShadeL = (x + 0.66) / 0.48;
    float tShadeR = (x - 0.78) / 0.46;
    float shadeBand = (exp(-tShadeL * tShadeL) + exp(-tShadeR * tShadeR) * 0.56) * (isDark ? 0.115 : 0.125) * effInt;
    half3 shadeRgb = isDark ? half3(0.0, 0.0, 0.0) : half3(0.038, 0.075, 0.185);
    outCol = compositeOver(outCol, shadeRgb, clamp(shadeBand, 0.0, 0.19));

    // 2. 紧贴直斜光束的加深珠宝三段薄膜微棱镜泛彩（深冰晴蓝 → 鸢尾蓝紫 → 琥珀琉璃金，紧凑不糊背景）
    float tCool = (x + 0.30) / 0.36;
    float coolA = exp(-tCool * tCool * 1.45) * uPrism * (isDark ? 0.24 : 0.28) * effInt;
    outCol = compositeOver(outCol, uCoolColor.rgb, clamp(coolA, 0.0, 0.38));

    float tMid = (x - 0.01) / 0.34;
    float midA = exp(-tMid * tMid * 1.65) * uPrism * (isDark ? 0.15 : 0.19) * effInt;
    outCol = compositeOver(outCol, uMidColor.rgb, clamp(midA, 0.0, 0.26));

    float tWarm = (x - 0.30) / 0.38;
    float warmA = exp(-tWarm * tWarm * 1.45) * uPrism * (isDark ? 0.20 : 0.24) * effInt;
    outCol = compositeOver(outCol, uWarmColor.rgb, clamp(warmA, 0.0, 0.34));

    // 3. 笔直锋利的亮银主泛光束（收紧光芯，清透感 75%+ 不变，按层级温和调节白脊力度护航文字清晰）
    float beamCore = exp(-x * x * 7.4);
    float beamWing = exp(-x * x * 2.15) * 0.38;
    float specA = clamp((beamCore + beamWing) * verticalEnv * (isDark ? 0.36 : 0.62) * effInt * uWhiteScale, 0.0, isDark ? 0.48 : 0.80);
    half3 specRgb = isDark ? half3(0.965, 0.985, 1.0) : half3(1.0, 1.0, 1.0);
    outCol = compositeOver(outCol, specRgb, specA);

    // 4. 顶缘同频随动三段薄膜晶棱亮丝（加深彩度、锋利收窄）
    if (uThinFilm > 0.5 && topBand > 0.005) {
        float rimEnv = exp(-x * x * 1.95);
        float rimPeak = rimEnv * topBand * (isDark ? 0.64 : 0.88) * effInt;
        half3 prismRim = mix(uCoolColor.rgb, uMidColor.rgb, half(clamp((x + 0.42) * 1.25, 0.0, 1.0)));
        prismRim = mix(prismRim, uWarmColor.rgb, half(clamp((x + 0.10) * 1.20, 0.0, 1.0) * clamp(uPrism, 0.0, 1.0)));
        half3 rimRgb = mix(prismRim, half3(1.0, 1.0, 1.0), half(exp(-x * x * 6.0) * (isDark ? 0.84 : 0.72)));
        outCol = compositeOver(outCol, rimRgb, clamp(rimPeak, 0.0, 0.94));
    }

    return outCol;
}

half4 main(float2 fragCoord) {
    float w = max(uResolution.x, 1.0);
    float h = max(uResolution.y, 1.0);
    float d = max(uDensity, 0.75);
    float v = fragCoord.y / h;
    bool isDark = uIsDark > 0.5;
    float verticalEnv = 0.86 + 0.14 * (1.0 - smoothstep(0.0, 0.95, abs(v - 0.5) * 2.0));
    float topBand = (uThinFilm > 0.5) ? (1.0 - smoothstep(1.0, 2.5, fragCoord.y / d)) : 0.0;
    half4 outCol = half4(0.0, 0.0, 0.0, 0.0);

    if (uWorldMode > 0.5) {
        // 方案 C：屏幕级天窗 2~3 道错落全局空间斜光（主光 1.00 + 错落副光 0.78 + 边缘极轻伴光 0.50）
        float vpW = max(uViewportSize.x, w);
        float vpH = max(uViewportSize.y, h);
        float2 wp = uCardOrigin + fragCoord;
        float worldCoord = wp.x + (wp.y - vpH * 0.5) * 0.44;

        float span1 = max(vpW * 0.105, 92.0 * d);
        float span2 = max(vpW * 0.084, 74.0 * d);
        float span3 = max(vpW * 0.072, 64.0 * d);

        float x1 = (worldCoord - vpW * uBeamCenters.x) / span1;
        float x2 = (worldCoord - vpW * uBeamCenters.y) / span2;
        float x3 = (worldCoord - vpW * uBeamCenters.z) / span3;

        outCol = evalSingleBeam(outCol, x1, 1.00, verticalEnv, topBand, isDark);
        outCol = evalSingleBeam(outCol, x2, 0.78, verticalEnv, topBand, isDark);
        outCol = evalSingleBeam(outCol, x3, 0.50, verticalEnv, topBand, isDark);
        return outCol;
    }

    // 局部单束经典模式（保留给分段小滑块/独立胶囊内部自带流光）
    float skew = (v - 0.5) * h * 0.48;
    float distPx = (fragCoord.x - w * uSweepCenter) + skew;
    float spanPx = max(w * max(uSweepWidth * 0.68, 0.13), h * 0.40);
    float x = distPx / spanPx;
    return evalSingleBeam(outCol, x, 1.0, verticalEnv, topBand, isDark);
}
"""

/**
 * 将 API 33+ RuntimeShader 调用隔离在独立 RequiresApi 对象中，防止低版本 Android 类验证异常。
 * 全进程仅懒加载编译 1 份边缘流光着色器 + 1 份因果斜光幕着色器（彻底消除每卡新建 Shader 的编译掉帧与内存膨胀）。
 * 注意：Android 13+ RecordingCanvas 在 drawRoundRect/drawRect 录制时立即拷贝 uniform 快照为不可变 SkShader，卡片间 0 串色。
 */
@androidx.annotation.RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object AgslGlassGlintRenderer {
    @Volatile
    private var sharedGlintShader: android.graphics.RuntimeShader? = null
    @Volatile
    private var sharedSweepShader: android.graphics.RuntimeShader? = null
    @Volatile
    private var disabled: Boolean = false

    private val glintPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
    }
    private val sweepPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.FILL
    }
    private val rectF = android.graphics.RectF()

    fun warmup() {
        if (disabled) return
        runCatching {
            if (sharedGlintShader == null) {
                sharedGlintShader = android.graphics.RuntimeShader(LIQUID_GLINT_AGSL_SHADER)
            }
            if (sharedSweepShader == null) {
                sharedSweepShader = android.graphics.RuntimeShader(LIQUID_SWEEP_AGSL_SHADER)
            }
        }.onFailure {
            disabled = true
            sharedGlintShader = null
            sharedSweepShader = null
        }
    }

    fun drawGlint(
        drawScope: DrawScope,
        w: Float,
        h: Float,
        cornerRadiusPx: Float,
        density: Float,
        bandPx: Float,
        litCos: Float,
        litSin: Float,
        intensity: Float,
        prism: Float,
        caustic: Float,
        isDark: Boolean,
        sweepCenter: Float,
        sweepWidth: Float,
        sweepBoost: Float,
        coolColor: Color,
        midColor: Color,
        warmColor: Color,
        secondaryColor: Color,
        causticOppColor: Color
    ): Boolean {
        if (disabled) return false
        return runCatching {
            val shader = sharedGlintShader ?: android.graphics.RuntimeShader(LIQUID_GLINT_AGSL_SHADER).also {
                sharedGlintShader = it
            }
            shader.setFloatUniform("uResolution", w, h)
            shader.setFloatUniform("uCornerRadius", cornerRadiusPx)
            shader.setFloatUniform("uDensity", density)
            shader.setFloatUniform("uLightDir", litCos, litSin)
            shader.setFloatUniform("uIntensity", intensity)
            shader.setFloatUniform("uPrism", prism)
            shader.setFloatUniform("uCaustic", caustic)
            shader.setFloatUniform("uIsDark", if (isDark) 1f else 0f)
            shader.setFloatUniform("uSweepCenter", sweepCenter)
            shader.setFloatUniform("uSweepWidth", sweepWidth)
            shader.setFloatUniform("uSweepBoost", sweepBoost)
            shader.setFloatUniform("uCoolColor", coolColor.red, coolColor.green, coolColor.blue, 1f)
            shader.setFloatUniform("uMidColor", midColor.red, midColor.green, midColor.blue, 1f)
            shader.setFloatUniform("uWarmColor", warmColor.red, warmColor.green, warmColor.blue, 1f)
            shader.setFloatUniform("uSecondaryColor", secondaryColor.red, secondaryColor.green, secondaryColor.blue, 1f)
            shader.setFloatUniform("uCausticOppColor", causticOppColor.red, causticOppColor.green, causticOppColor.blue, 1f)

            val halfBand = bandPx * 0.5f
            val r = (cornerRadiusPx - halfBand).coerceAtLeast(0f)
            rectF.set(halfBand, halfBand, (w - halfBand).coerceAtLeast(halfBand + 1f), (h - halfBand).coerceAtLeast(halfBand + 1f))
            glintPaint.strokeWidth = bandPx
            glintPaint.shader = null
            glintPaint.shader = shader
            drawScope.drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRoundRect(rectF, r, r, glintPaint)
            }
            true
        }.getOrElse {
            disabled = true
            sharedGlintShader = null
            false
        }
    }

    fun drawSweep(
        drawScope: DrawScope,
        w: Float,
        h: Float,
        density: Float,
        sweepCenter: Float,
        sweepWidth: Float,
        intensity: Float,
        prism: Float,
        isDark: Boolean,
        includeThinFilm: Boolean,
        mirrorSign: Float,
        showSparkle: Boolean,
        whiteScale: Float,
        worldMode: Boolean,
        cardOriginX: Float,
        cardOriginY: Float,
        viewportW: Float,
        viewportH: Float,
        beam1: Float,
        beam2: Float,
        beam3: Float,
        coolColor: Color,
        midColor: Color,
        warmColor: Color
    ): Boolean {
        if (disabled) return false
        return runCatching {
            val shader = sharedSweepShader ?: android.graphics.RuntimeShader(LIQUID_SWEEP_AGSL_SHADER).also {
                sharedSweepShader = it
            }
            shader.setFloatUniform("uResolution", w, h)
            shader.setFloatUniform("uDensity", density)
            shader.setFloatUniform("uSweepCenter", sweepCenter)
            shader.setFloatUniform("uSweepWidth", sweepWidth)
            shader.setFloatUniform("uIntensity", intensity)
            shader.setFloatUniform("uPrism", prism)
            shader.setFloatUniform("uIsDark", if (isDark) 1f else 0f)
            shader.setFloatUniform("uThinFilm", if (includeThinFilm) 1f else 0f)
            shader.setFloatUniform("uMirrorSign", if (mirrorSign >= 0f) 1f else -1f)
            shader.setFloatUniform("uShowSparkle", if (showSparkle) 1f else 0f)
            shader.setFloatUniform("uWhiteScale", whiteScale.coerceIn(0.2f, 1.2f))
            shader.setFloatUniform("uWorldMode", if (worldMode) 1f else 0f)
            shader.setFloatUniform("uCardOrigin", cardOriginX, cardOriginY)
            shader.setFloatUniform("uViewportSize", viewportW.coerceAtLeast(1f), viewportH.coerceAtLeast(1f))
            shader.setFloatUniform("uBeamCenters", beam1, beam2, beam3)
            shader.setFloatUniform("uCoolColor", coolColor.red, coolColor.green, coolColor.blue, 1f)
            shader.setFloatUniform("uMidColor", midColor.red, midColor.green, midColor.blue, 1f)
            shader.setFloatUniform("uWarmColor", warmColor.red, warmColor.green, warmColor.blue, 1f)

            rectF.set(0f, 0f, w, h)
            sweepPaint.shader = null
            sweepPaint.shader = shader
            drawScope.drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRect(rectF, sweepPaint)
            }
            true
        }.getOrElse {
            disabled = true
            sharedSweepShader = null
            false
        }
    }
}

/**
 * 进程启动尾帧调用：提前编译共享 AGSL 边缘流光与因果斜光幕着色器，消除首次打开设置子页的编译掉帧。
 */
internal fun warmupSharedGlassShaders() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        AgslGlassGlintRenderer.warmup()
    }
}

/**
 * 椭圆比例校准参数（API < 33 回退路径使用）：按卡片 w:h 拉伸 SweepGradient，避免宽扁卡片拐角高光拉扁/停滞。
 */
internal fun computeEllipseSweepScale(w: Float, h: Float): Pair<Float, Float> {
    val safeW = w.coerceAtLeast(1f)
    val safeH = h.coerceAtLeast(1f)
    val minDim = minOf(safeW, safeH)
    return (safeW / minDim) to (safeH / minDim)
}

/**
 * 物理空间转角光场零每帧分配缓存（单张卡片复用一份实例）：
 * - API 33+ 主路径复用单份 AGSL RuntimeShader 与 ShaderBrush，仅更新 uniform float（0 堆分配）；
 * - API < 33 回退路径保持 37 节点纯连续 lerp 光谱并支持椭圆宽高比校准。
 */
internal class SpatialGlintDrawCache {
    private var lastW: Float = -1f
    private var lastH: Float = -1f
    private var lastAngleBucket: Int = Int.MIN_VALUE
    private var lastIsDark: Boolean = false
    private var lastIntensityBucket: Int = Int.MIN_VALUE
    private var lastPrismBucket: Int = Int.MIN_VALUE
    private var lastCausticBucket: Int = Int.MIN_VALUE
    private var lastAccentRimBucket: Int = Int.MIN_VALUE
    private var lastAccentArgb: Int = 0
    private var lastAmbient: Boolean = false

    // 椭圆比例校准缓存（API < 33 回退路径，避免每次创建新 IntArray / FloatArray）
    private var nativeGlintColors: IntArray? = null
    private var nativeCausticColors: IntArray? = null
    private var nativePositions: FloatArray? = null
    private var nativeMatrix: android.graphics.Matrix? = null
    private var ellipseGlintBrush: ShaderBrush? = null
    private var ellipseCausticBrush: ShaderBrush? = null
    private var lastNativeSyncVersion: Int = -1
    private var cacheSyncVersion: Int = 0

    val primaryStops: Array<Pair<Float, Color>> = Array(37) { 0f to Color.Transparent }
    val causticStops: Array<Pair<Float, Color>> = Array(37) { 0f to Color.Transparent }

    var ambientBrush: Brush? = null
    var bevelBrush: Brush? = null
    var glintBrush: Brush? = null
    var causticBrush: Brush? = null

    // 轻量共享 AGSL 环境柔光缓存（API 33+ 仅在维度/角度/主题变化时重建 radialGradient）
    fun updateAmbientOnly(
        w: Float,
        h: Float,
        angleDeg: Float,
        isDark: Boolean,
        intensity: Float,
        accentColor: Color,
        accentRimTintStrength: Float,
        builder: () -> Brush
    ) {
        val angleBucket = quantizeLightAngleBucket(angleDeg, stepDeg = 2)
        val intensityBucket = kotlin.math.round(intensity * 100f).toInt()
        val rimBucket = kotlin.math.round(accentRimTintStrength * 100f).toInt()
        val accentArgb = accentColor.toArgb()
        if (ambientBrush != null &&
            w == lastW && h == lastH &&
            angleBucket == lastAngleBucket &&
            isDark == lastIsDark &&
            intensityBucket == lastIntensityBucket &&
            rimBucket == lastAccentRimBucket &&
            accentArgb == lastAccentArgb &&
            lastAmbient
        ) {
            return
        }
        lastW = w
        lastH = h
        lastAngleBucket = angleBucket
        lastIsDark = isDark
        lastIntensityBucket = intensityBucket
        lastAccentRimBucket = rimBucket
        lastAccentArgb = accentArgb
        lastAmbient = true
        ambientBrush = builder()
    }

    /**
     * API < 33 椭圆宽高比校准渐变构建（仅 Android 运行期调用，不污染 JVM 单测）。
     */
    fun getEllipticalFallbackBrushes(w: Float, h: Float, hasCaustic: Boolean): Pair<Brush?, Brush?> {
        if (lastNativeSyncVersion == cacheSyncVersion && ellipseGlintBrush != null) {
            return ellipseGlintBrush to (if (hasCaustic) ellipseCausticBrush else null)
        }
        val count = primaryStops.size
        val gColors = nativeGlintColors ?: IntArray(count).also { nativeGlintColors = it }
        val cColors = nativeCausticColors ?: IntArray(count).also { nativeCausticColors = it }
        val pos = nativePositions ?: FloatArray(count).also { nativePositions = it }
        val mat = nativeMatrix ?: android.graphics.Matrix().also { nativeMatrix = it }

        for (i in 0 until count) {
            pos[i] = primaryStops[i].first
            gColors[i] = primaryStops[i].second.toArgb()
            cColors[i] = causticStops[i].second.toArgb()
        }
        val cx = w * 0.5f
        val cy = h * 0.5f
        val (sx, sy) = computeEllipseSweepScale(w, h)
        mat.reset()
        mat.postTranslate(-cx, -cy)
        mat.postScale(sx, sy)
        mat.postTranslate(cx, cy)

        val gShader = android.graphics.SweepGradient(cx, cy, gColors, pos).apply {
            setLocalMatrix(mat)
        }
        ellipseGlintBrush = ShaderBrush(gShader)
        ellipseCausticBrush = if (hasCaustic) {
            val cShader = android.graphics.SweepGradient(cx, cy, cColors, pos).apply {
                setLocalMatrix(mat)
            }
            ShaderBrush(cShader)
        } else {
            null
        }
        lastNativeSyncVersion = cacheSyncVersion
        return ellipseGlintBrush to (if (hasCaustic) ellipseCausticBrush else null)
    }

    fun ensureUpdated(
        w: Float,
        h: Float,
        angleDeg: Float,
        isDark: Boolean,
        intensity: Float,
        includeAmbientCurvatureSheen: Boolean,
        accentColor: Color,
        prismDispersion: Float,
        innerCausticStrength: Float,
        accentRimTintStrength: Float
    ) {
        val angleBucket = quantizeLightAngleBucket(angleDeg, stepDeg = 2)
        val intensityBucket = kotlin.math.round(intensity * 100f).toInt()
        val prismBucket = kotlin.math.round(prismDispersion * 100f).toInt()
        val causticBucket = kotlin.math.round(innerCausticStrength * 100f).toInt()
        val accentRimBucket = kotlin.math.round(accentRimTintStrength * 100f).toInt()
        val accentArgb = accentColor.toArgb()

        if (w == lastW && h == lastH &&
            angleBucket == lastAngleBucket &&
            isDark == lastIsDark &&
            intensityBucket == lastIntensityBucket &&
            prismBucket == lastPrismBucket &&
            causticBucket == lastCausticBucket &&
            accentRimBucket == lastAccentRimBucket &&
            accentArgb == lastAccentArgb &&
            includeAmbientCurvatureSheen == lastAmbient &&
            glintBrush != null
        ) {
            return
        }

        lastW = w
        lastH = h
        lastAngleBucket = angleBucket
        lastIsDark = isDark
        lastIntensityBucket = intensityBucket
        lastPrismBucket = prismBucket
        lastCausticBucket = causticBucket
        lastAccentRimBucket = accentRimBucket
        lastAccentArgb = accentArgb
        lastAmbient = includeAmbientCurvatureSheen

        val cx = w * 0.5f
        val cy = h * 0.5f
        val litDirRad = Math.toRadians((angleBucket + 180).toDouble())
        val litCos = cos(litDirRad).toFloat()
        val litSin = sin(litDirRad).toFloat()
        val prism = prismDispersion.coerceIn(0f, 1.5f)
        val accentRim = accentRimTintStrength.coerceIn(0f, 1f)
        val caustic = innerCausticStrength.coerceIn(0f, 1.5f)
        val gemAccent = if (accentRim > 0.02f) opticallyBrightenGemAccent(accentColor, isDark) else accentColor
        val accentLum = accentColor.luminance()
        val effectiveAccentRim = if (accentLum < 0.06f || accentLum > 0.90f) accentRim * 0.25f else accentRim

        // 层 1：受光角柔和曲面天光（浅色叠轻棱彩微tint，避免纯白叠白隐形）
        ambientBrush = if (includeAmbientCurvatureSheen) {
            val glowCenter = Offset(x = cx + litCos * w * 0.44f, y = cy + litSin * h * 0.44f)
            val glowRadius = (minOf(w, h) * 0.90f).coerceIn(64f, 280f)
            val glowPeak = (if (isDark) 0.14f else 0.28f) * intensity
            val prismTint = if (effectiveAccentRim > 0.05f) {
                lerp(if (isDark) Color(0xFFC2E0FF) else Color(0xFFDCEEFF), gemAccent, effectiveAccentRim * 0.30f)
            } else {
                if (isDark) Color(0xFFC2E0FF) else Color(0xFFDCEEFF)
            }
            Brush.radialGradient(
                0.00f to Color.White.copy(alpha = glowPeak.coerceAtMost(0.36f)),
                0.40f to prismTint.copy(alpha = (glowPeak * 0.50f).coerceAtMost(0.18f)),
                1.00f to Color.Transparent,
                center = glowCenter,
                radius = glowRadius
            )
        } else {
            null
        }

        // 层 2：浅色外冷折射倒角厚度边（托起棱彩晶边，白卡也一眼通透立体）
        bevelBrush = if (!isDark) {
            val reachX = w * 0.55f
            val reachY = h * 0.55f
            Brush.linearGradient(
                0.00f to Color(0xFF0F172A).copy(alpha = (0.032f * intensity).coerceIn(0f, 0.06f)),
                0.42f to Color(0xFF0F172A).copy(alpha = (0.092f * intensity).coerceIn(0f, 0.14f)),
                0.80f to Color(0xFF0F172A).copy(alpha = (0.190f * intensity).coerceIn(0f, 0.25f)),
                1.00f to Color(0xFF0F172A).copy(alpha = (0.245f * intensity).coerceIn(0f, 0.31f)),
                start = Offset(cx + litCos * reachX, cy + litSin * reachY),
                end = Offset(cx - litCos * reachX, cy - litSin * reachY)
            )
        } else {
            null
        }

        // 层 3：360° 零硬阈值连续融合双极转角聚光 + 强调色温润棱彩光谱联动
        val coolColor = if (!isDark) {
            lerp(Color(0xFF7EC8FF), gemAccent, effectiveAccentRim * 0.48f)
        } else {
            lerp(Color(0xFF82CAFF), gemAccent, effectiveAccentRim * 0.52f)
        }
        val warmColor = if (!isDark) {
            lerp(Color(0xFFFFD0A6), gemAccent, effectiveAccentRim * 0.34f)
        } else {
            lerp(Color(0xFFFFD2AA), gemAccent, effectiveAccentRim * 0.38f)
        }
        val secondaryTint = if (effectiveAccentRim > 0.04f) {
            lerp(if (isDark) Color(0xFFCDE6FF) else Color(0xFFE6F2FF), lerp(gemAccent, Color.White, 0.40f), effectiveAccentRim * 0.56f)
        } else {
            if (isDark) Color(0xFFCDE6FF) else Color(0xFFE6F2FF)
        }
        val baseRimColor = if (!isDark) {
            Color(0xFF0F172A).copy(alpha = (0.095f * intensity).coerceIn(0f, 0.14f))
        } else {
            Color.White.copy(alpha = (0.09f * intensity).coerceIn(0f, 0.15f))
        }
        val peakWhiteBase = if (!isDark) Color.White else Color(0xFFF4F9FF)

        val steps = 36
        for (idx in 0..steps) {
            val t = idx.toFloat() / steps.toFloat()
            val thetaRad = t * (2.0 * Math.PI)
            val delta = thetaRad - litDirRad
            val cosDelta = cos(delta).toFloat()
            val sinDelta = sin(delta).toFloat()

            val primary = cosDelta.coerceAtLeast(0f).pow(2.8f)
            val secondary = (-cosDelta).coerceAtLeast(0f).pow(2.6f) * 0.62f
            val prismEnv = cosDelta.coerceAtLeast(0f).pow(1.25f) * prism
            val coolW = ((-sinDelta).coerceAtLeast(0f).pow(1.35f) * prismEnv).coerceIn(0f, 1f)
            val warmW = (sinDelta.coerceAtLeast(0f).pow(1.35f) * prismEnv).coerceIn(0f, 1f)

            val coolPeak = ((if (!isDark) 0.78f else 0.64f) * intensity).coerceIn(0f, 0.90f)
            val warmPeak = ((if (!isDark) 0.68f else 0.56f) * intensity).coerceIn(0f, 0.84f)
            val secPeak = ((if (!isDark) 0.72f else 0.52f) * intensity).coerceIn(0f, 0.82f)
            val whitePeak = ((if (!isDark) 0.98f else 0.86f) * intensity).coerceIn(0f, 1f)

            var blended = baseRimColor
            blended = lerp(blended, coolColor.copy(alpha = (coolW * coolPeak).coerceIn(0f, 0.92f)), (coolW * 0.92f).coerceIn(0f, 1f))
            blended = lerp(blended, warmColor.copy(alpha = (warmW * warmPeak).coerceIn(0f, 0.86f)), (warmW * 0.88f).coerceIn(0f, 1f))
            blended = lerp(blended, secondaryTint.copy(alpha = (secondary * secPeak).coerceIn(0f, 0.80f)), (secondary * 0.85f).coerceIn(0f, 1f))
            blended = lerp(blended, peakWhiteBase.copy(alpha = whitePeak), primary.coerceIn(0f, 1f))
            primaryStops[idx] = t to blended

            // 层 4：内侧焦散回光（无硬截断，全周连续柔和衰减）
            if (caustic > 0.02f) {
                val innerPrimary = cosDelta.coerceAtLeast(0f).pow(3.6f) * 0.48f
                val innerOpposite = (-cosDelta).coerceAtLeast(0f).pow(2.4f) * 0.84f
                val causticAlpha = ((innerPrimary + innerOpposite) * caustic * intensity * (if (isDark) 0.46f else 0.64f))
                    .coerceIn(0f, if (isDark) 0.58f else 0.78f)
                val oppBlend = (innerOpposite / (innerPrimary + innerOpposite + 0.0001f)).coerceIn(0f, 1f)
                val primaryCausticColor = if (isDark) Color(0xFFEAF4FF) else Color.White
                val oppCausticColor = lerp(if (isDark) Color(0xFFC4E4FF) else Color(0xFFEAF5FF), gemAccent, effectiveAccentRim * 0.42f)
                val causticTint = lerp(primaryCausticColor, oppCausticColor, oppBlend)
                causticStops[idx] = t to causticTint.copy(alpha = causticAlpha)
            } else {
                causticStops[idx] = t to Color.Transparent
            }
        }

        glintBrush = Brush.sweepGradient(colorStops = primaryStops, center = Offset(cx, cy))
        causticBrush = if (caustic > 0.02f) {
            Brush.sweepGradient(colorStops = causticStops, center = Offset(cx, cy))
        } else {
            null
        }
        cacheSyncVersion += 1
    }
}

/**
 * 悬浮玻璃镜面流光带与顶棱薄膜折射零分配缓存（1° 量化步进复用渐变 Brush，静息/微动 0 堆分配）。
 */
internal class SpatialSweepDrawCache {
    private var lastW: Float = -1f
    private var lastH: Float = -1f
    private var lastAngleBucket: Int = Int.MIN_VALUE
    private var lastPhaseBucket: Int = Int.MIN_VALUE
    private var lastIsDark: Boolean = false
    private var lastIntensityBucket: Int = Int.MIN_VALUE
    private var lastThinFilm: Boolean = false
    private var lastPrismBucket: Int = Int.MIN_VALUE
    private var lastAccentRimBucket: Int = Int.MIN_VALUE
    private var lastAccentArgb: Int = 0

    var sweepBrush: Brush? = null
    var rimBrush: Brush? = null

    fun ensureUpdated(
        w: Float,
        h: Float,
        angleDeg: Float,
        isDark: Boolean,
        intensity: Float,
        includeThinFilmRim: Boolean,
        spatialPhaseShift: Float,
        accentColor: Color,
        prismDispersion: Float,
        accentRimTintStrength: Float
    ) {
        val angleBucket = quantizeLightAngleBucket(angleDeg, stepDeg = 2)
        val phaseBucket = kotlin.math.round(spatialPhaseShift * 100f).toInt()
        val intensityBucket = kotlin.math.round(intensity * 100f).toInt()
        val prismBucket = kotlin.math.round(prismDispersion * 100f).toInt()
        val accentRimBucket = kotlin.math.round(accentRimTintStrength * 100f).toInt()
        val accentArgb = accentColor.toArgb()

        if (w == lastW && h == lastH &&
            angleBucket == lastAngleBucket &&
            phaseBucket == lastPhaseBucket &&
            isDark == lastIsDark &&
            intensityBucket == lastIntensityBucket &&
            includeThinFilmRim == lastThinFilm &&
            prismBucket == lastPrismBucket &&
            accentRimBucket == lastAccentRimBucket &&
            accentArgb == lastAccentArgb &&
            sweepBrush != null
        ) {
            return
        }

        lastW = w
        lastH = h
        lastAngleBucket = angleBucket
        lastPhaseBucket = phaseBucket
        lastIsDark = isDark
        lastIntensityBucket = intensityBucket
        lastThinFilm = includeThinFilmRim
        lastPrismBucket = prismBucket
        lastAccentRimBucket = accentRimBucket
        lastAccentArgb = accentArgb

        // v3.2.11 以 45° 为中心基准，晃动时整屏同频平滑横移 ±38%（平放 40° 顶栏约 0.43w、中卡 0.47w、底栏 0.50w）
        val shift = (((angleBucket - 45f) / 55f) + spatialPhaseShift).coerceIn(-1.0f, 1.0f)
        val bandHalfW = (w * 0.25f).coerceIn(h * 0.52f, (w * 0.46f).coerceAtLeast(h * 0.52f))
        val cx = w * (0.50f + shift * 0.38f)
        val skewX = h * 0.46f
        val prism = prismDispersion.coerceIn(0f, 1.5f)
        val accentFactor = if (accentColor.luminance() in 0.06f..0.90f) accentRimTintStrength.coerceIn(0f, 1f) else 0f
        val gem = if (accentFactor > 0.02f) opticallyBrightenGemAccent(accentColor, isDark) else accentColor

        sweepBrush = if (!isDark) {
            val darkRimAlpha = (0.056f * intensity).coerceIn(0f, 0.082f)
            val peakWhiteAlpha = (0.56f * intensity).coerceIn(0f, 0.74f)
            val coolPrismAlpha = (0.115f * intensity * prism).coerceIn(0f, 0.19f)
            val warmPrismAlpha = (0.088f * intensity * prism).coerceIn(0f, 0.15f)
            val coolCol = lerp(Color(0xFFB4DCFF), gem, accentFactor * 0.38f)
            val warmCol = lerp(Color(0xFFFFDFC0), gem, accentFactor * 0.26f)
            Brush.linearGradient(
                0.00f to Color.Transparent,
                0.19f to Color(0xFF0F172A).copy(alpha = darkRimAlpha * 0.48f),
                0.31f to Color(0xFF0F172A).copy(alpha = darkRimAlpha),
                0.41f to coolCol.copy(alpha = coolPrismAlpha),
                0.50f to Color.White.copy(alpha = peakWhiteAlpha),
                0.61f to warmCol.copy(alpha = warmPrismAlpha),
                0.76f to Color(0xFF0F172A).copy(alpha = darkRimAlpha * 0.44f),
                1.00f to Color.Transparent,
                start = Offset(cx - bandHalfW - skewX * 0.5f, 0f),
                end = Offset(cx + bandHalfW + skewX * 0.5f, h)
            )
        } else {
            val peakAlpha = (0.24f * intensity).coerceIn(0f, 0.34f)
            val coolPrismAlpha = (0.13f * intensity * prism).coerceIn(0f, 0.20f)
            val coolCol = lerp(Color(0xFFA2D6FF), gem, accentFactor * 0.42f)
            val warmCol = lerp(Color(0xFFFFDFC2), gem, accentFactor * 0.30f)
            Brush.linearGradient(
                0.00f to Color.Transparent,
                0.22f to Color.Black.copy(alpha = (0.09f * intensity).coerceIn(0f, 0.13f)),
                0.38f to coolCol.copy(alpha = coolPrismAlpha),
                0.50f to Color(0xFFF5FAFF).copy(alpha = peakAlpha),
                0.64f to warmCol.copy(alpha = coolPrismAlpha * 0.68f),
                0.80f to Color.Black.copy(alpha = (0.06f * intensity).coerceIn(0f, 0.10f)),
                1.00f to Color.Transparent,
                start = Offset(cx - bandHalfW - skewX * 0.5f, 0f),
                end = Offset(cx + bandHalfW + skewX * 0.5f, h)
            )
        }

        rimBrush = if (includeThinFilmRim) {
            val rimSpan = (w * 0.46f).coerceAtLeast(52f)
            val rimAlpha = ((if (isDark) 0.32f else 0.44f) * intensity).coerceIn(0f, 0.62f)
            val coolIridescent = lerp(if (isDark) Color(0xFFAAD9FF) else Color(0xFF8CC4FF), gem, accentFactor * 0.34f)
            val warmIridescent = lerp(if (isDark) Color(0xFFFFD4B0) else Color(0xFFFFC999), gem, accentFactor * 0.24f)
            Brush.horizontalGradient(
                0.00f to Color.Transparent,
                0.20f to coolIridescent.copy(alpha = (rimAlpha * 0.68f * prism).coerceAtMost(0.68f)),
                0.50f to Color.White.copy(alpha = (rimAlpha * 1.65f).coerceAtMost(0.88f)),
                0.80f to warmIridescent.copy(alpha = (rimAlpha * 0.60f * prism).coerceAtMost(0.62f)),
                1.00f to Color.Transparent,
                startX = cx - rimSpan,
                endX = cx + rimSpan
            )
        } else {
            null
        }
    }
}

/**
 * Apple WWDC25 级无色液态玻璃三元明暗镜面流光带 + 棱镜薄折射顶棱（纯 DrawScope 渲染阶段执行，0 重组、0 离屏 FBO）：
 * 支持按用户设置独立调节棱镜色散强度与强调色微光渗透度，经由 [SpatialSweepDrawCache] 实现静息 0 分配。
 */
internal fun DrawScope.drawLiquidTiltSpecularSweep(
    angleDeg: Float,
    isDark: Boolean,
    intensity: Float = 1f,
    includeThinFilmRim: Boolean = false,
    spatialPhaseShift: Float = 0f,
    swipeShift: Float = 0f,
    accentColor: Color = Color(0xFF0066DB),
    prismDispersion: Float = 0.90f,
    accentRimTintStrength: Float = 0.55f,
    mirrorSign: Float = 1f,
    showSparkle: Boolean = false,
    whitePeakScale: Float = 1f,
    worldAnchor: SpatialWindowAnchor? = null,
    worldBeams: WorldBeamField? = null,
    cache: SpatialSweepDrawCache? = null
) {
    val w = size.width
    val h = size.height
    if (w <= 2f || h <= 2f || intensity <= 0.01f) return

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val prism = prismDispersion.coerceIn(0f, 1.5f)
        val accentFactor = if (accentColor.luminance() in 0.06f..0.90f) accentRimTintStrength.coerceIn(0f, 1f) else 0f
        val gem = if (accentFactor > 0.02f) opticallyBrightenGemAccent(accentColor, isDark) else accentColor
        val lut = ThinFilmLutPalette.resolve(isDark)
        val coolCol = lerp(lut.cool, gem, accentFactor * 0.36f)
        val midCol = lerp(lut.mid, gem, accentFactor * 0.30f)
        val warmCol = lerp(lut.warm, gem, accentFactor * 0.22f)
        val sweepCenter = computeCausalSweepCenter(angleDeg, spatialPhaseShift, swipeShift)
        val useWorld = worldAnchor != null && worldAnchor.isValid && worldBeams != null
        val ok = AgslGlassGlintRenderer.drawSweep(
            drawScope = this,
            w = w,
            h = h,
            density = density,
            sweepCenter = sweepCenter,
            sweepWidth = 0.245f,
            intensity = intensity,
            prism = prism,
            isDark = isDark,
            includeThinFilm = includeThinFilmRim,
            mirrorSign = mirrorSign,
            showSparkle = showSparkle,
            whiteScale = whitePeakScale,
            worldMode = useWorld,
            cardOriginX = worldAnchor?.originX ?: 0f,
            cardOriginY = worldAnchor?.originY ?: 0f,
            viewportW = worldAnchor?.viewportWidth ?: w,
            viewportH = worldAnchor?.viewportHeight ?: h,
            beam1 = worldBeams?.beam1 ?: 0.33f,
            beam2 = worldBeams?.beam2 ?: 0.77f,
            beam3 = worldBeams?.beam3 ?: -0.11f,
            coolColor = coolCol,
            midColor = midCol,
            warmColor = warmCol
        )
        if (ok) return
    }

    val activeCache = cache ?: SpatialSweepDrawCache()
    activeCache.ensureUpdated(
        w = w,
        h = h,
        angleDeg = angleDeg,
        isDark = isDark,
        intensity = intensity,
        includeThinFilmRim = includeThinFilmRim,
        spatialPhaseShift = spatialPhaseShift + swipeShift,
        accentColor = accentColor,
        prismDispersion = prismDispersion,
        accentRimTintStrength = accentRimTintStrength
    )
    activeCache.sweepBrush?.let { drawRect(brush = it) }
    activeCache.rimBrush?.let { rim ->
        val rimH = 2.6.dp.toPx().coerceAtMost(h * 0.18f)
        drawRect(
            brush = rim,
            topLeft = Offset.Zero,
            size = androidx.compose.ui.geometry.Size(w, rimH)
        )
    }
}

/**
 * Apple iOS 26 / visionOS 四层物理玻璃倒角流光渲染器：
 * - API 33+ 主路径：全进程共享单份 AGSL 圆角矩形 SDF 真实法线菲涅尔 + 光束因果联动增亮（单 Pass 窄边 Stroke）；
 * - API < 33 回退路径：椭圆比例校准 37 节点连续光谱 + 刀锋锐棱/柔晕/内壁焦散三层薄边；
 * - 全路径零每帧堆分配，稳跑 120Hz。
 */
internal fun DrawScope.drawLiquidSpatialCornerGlint(
    cornerRadiusPx: Float,
    angleDeg: Float,
    isDark: Boolean,
    intensity: Float = 1f,
    includeAmbientCurvatureSheen: Boolean = false,
    accentColor: Color = Color(0xFF0066DB),
    prismDispersion: Float = 0.90f,
    innerCausticStrength: Float = 0.85f,
    accentRimTintStrength: Float = 0.55f,
    sweepCenter: Float = computeCausalSweepCenter(angleDeg),
    sweepBoost: Float = 0.85f,
    cache: SpatialGlintDrawCache? = null
) {
    val w = size.width
    val h = size.height
    if (w <= 6f || h <= 6f || intensity <= 0.01f) return

    val activeCache = cache ?: SpatialGlintDrawCache()

    // API 33+ 主路径：共享单份 AGSL SDF 真实法线菲涅尔 + 光束因果联动（卡片内部 0 ALU）
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val litDirRad = Math.toRadians((angleDeg + 180f).toDouble())
        val litCos = cos(litDirRad).toFloat()
        val litSin = sin(litDirRad).toFloat()
        val prism = prismDispersion.coerceIn(0f, 1.5f)
        val accentRim = accentRimTintStrength.coerceIn(0f, 1f)
        val caustic = innerCausticStrength.coerceIn(0f, 1.5f)
        val gemAccent = if (accentRim > 0.02f) opticallyBrightenGemAccent(accentColor, isDark) else accentColor
        val accentLum = accentColor.luminance()
        val effectiveAccentRim = if (accentLum < 0.06f || accentLum > 0.90f) accentRim * 0.25f else accentRim

        val lut = ThinFilmLutPalette.resolve(isDark)
        val coolColor = lerp(lut.cool, gemAccent, effectiveAccentRim * 0.40f)
        val midColor = lerp(lut.mid, gemAccent, effectiveAccentRim * 0.34f)
        val warmColor = lerp(lut.warm, gemAccent, effectiveAccentRim * 0.26f)
        val secondaryTint = if (effectiveAccentRim > 0.04f) {
            lerp(lut.secondary, lerp(gemAccent, Color.White, 0.34f), effectiveAccentRim * 0.54f)
        } else {
            lut.secondary
        }
        val causticOppColor = lerp(lut.caustic, gemAccent, effectiveAccentRim * 0.46f)

        if (includeAmbientCurvatureSheen) {
            val cx = w * 0.5f
            val cy = h * 0.5f
            val glowCenter = Offset(x = cx + litCos * w * 0.44f, y = cy + litSin * h * 0.44f)
            val glowRadius = (minOf(w, h) * 0.90f).coerceIn(64f, 280f)
            val glowPeak = (if (isDark) 0.14f else 0.28f) * intensity
            val prismTint = if (effectiveAccentRim > 0.05f) {
                lerp(if (isDark) Color(0xFFC2E0FF) else Color(0xFFDCEEFF), gemAccent, effectiveAccentRim * 0.30f)
            } else {
                if (isDark) Color(0xFFC2E0FF) else Color(0xFFDCEEFF)
            }
            activeCache.updateAmbientOnly(w, h, angleDeg, isDark, intensity, accentColor, effectiveAccentRim) {
                Brush.radialGradient(
                    0.00f to Color.White.copy(alpha = glowPeak.coerceAtMost(0.36f)),
                    0.40f to prismTint.copy(alpha = (glowPeak * 0.50f).coerceAtMost(0.18f)),
                    1.00f to Color.Transparent,
                    center = glowCenter,
                    radius = glowRadius
                )
            }
            activeCache.ambientBrush?.let { drawRect(brush = it) }
        }

        val bandPx = 9.2.dp.toPx().coerceAtMost(minOf(w, h) * 0.48f)
        val ok = AgslGlassGlintRenderer.drawGlint(
            drawScope = this,
            w = w,
            h = h,
            cornerRadiusPx = cornerRadiusPx,
            density = density,
            bandPx = bandPx,
            litCos = litCos,
            litSin = litSin,
            intensity = intensity,
            prism = prism,
            caustic = caustic,
            isDark = isDark,
            sweepCenter = sweepCenter,
            sweepWidth = 0.245f,
            sweepBoost = sweepBoost,
            coolColor = coolColor,
            midColor = midColor,
            warmColor = warmColor,
            secondaryColor = secondaryTint,
            causticOppColor = causticOppColor
        )
        if (ok) return
    }

    // API < 33 / 异常驱动无缝回退：方案 B（椭圆比例校准 + 刀锋锐棱/柔晕/焦散三层薄边）
    activeCache.ensureUpdated(
        w = w,
        h = h,
        angleDeg = angleDeg,
        isDark = isDark,
        intensity = intensity,
        includeAmbientCurvatureSheen = includeAmbientCurvatureSheen,
        accentColor = accentColor,
        prismDispersion = prismDispersion,
        innerCausticStrength = innerCausticStrength,
        accentRimTintStrength = accentRimTintStrength
    )
    val (ellipticalGlint, ellipticalCaustic) = activeCache.getEllipticalFallbackBrushes(
        w = w,
        h = h,
        hasCaustic = activeCache.causticBrush != null
    )
    val primaryGlintBrush = ellipticalGlint ?: activeCache.glintBrush
    val innerCausticBrush = ellipticalCaustic ?: activeCache.causticBrush

    // 层 1：仅用于内容卡片的受光角极轻环境曲率微光
    activeCache.ambientBrush?.let { drawRect(brush = it) }

    val outerStrokePx = 1.10.dp.toPx()
    val haloStrokePx = 2.85.dp.toPx()
    val bladeStrokePx = 0.95.dp.toPx()

    // 层 2：浅色双层切边外冷折射厚度边
    activeCache.bevelBrush?.let { bevel ->
        val halfOuter = outerStrokePx * 0.5f
        drawRoundRect(
            brush = bevel,
            topLeft = Offset(halfOuter, halfOuter),
            size = androidx.compose.ui.geometry.Size(
                (w - outerStrokePx).coerceAtLeast(1f),
                (h - outerStrokePx).coerceAtLeast(1f)
            ),
            cornerRadius = CornerRadius(
                (cornerRadiusPx - halfOuter).coerceAtLeast(0f),
                (cornerRadiusPx - halfOuter).coerceAtLeast(0f)
            ),
            style = Stroke(width = outerStrokePx)
        )
    }

    // 层 3a：低透宽软菲涅尔柔晕（去除生硬彩线描边感）
    val haloInset = (if (!isDark) outerStrokePx * 0.6f else 0f) + haloStrokePx * 0.5f
    primaryGlintBrush?.let { glint ->
        drawRoundRect(
            brush = glint,
            topLeft = Offset(haloInset, haloInset),
            size = androidx.compose.ui.geometry.Size(
                (w - haloInset * 2f).coerceAtLeast(1f),
                (h - haloInset * 2f).coerceAtLeast(1f)
            ),
            cornerRadius = CornerRadius(
                (cornerRadiusPx - haloInset).coerceAtLeast(0f),
                (cornerRadiusPx - haloInset).coerceAtLeast(0f)
            ),
            alpha = if (isDark) 0.24f else 0.28f,
            style = Stroke(width = haloStrokePx)
        )
    }

    // 层 3b：0.95dp 刀锋锐主棱线（椭圆校准连续双极聚光 + 三段微棱镜光谱色散）
    val bladeInset = if (!isDark) outerStrokePx * 0.72f + bladeStrokePx * 0.5f else bladeStrokePx * 0.5f
    primaryGlintBrush?.let { glint ->
        drawRoundRect(
            brush = glint,
            topLeft = Offset(bladeInset, bladeInset),
            size = androidx.compose.ui.geometry.Size(
                (w - bladeInset * 2f).coerceAtLeast(1f),
                (h - bladeInset * 2f).coerceAtLeast(1f)
            ),
            cornerRadius = CornerRadius(
                (cornerRadiusPx - bladeInset).coerceAtLeast(0f),
                (cornerRadiusPx - bladeInset).coerceAtLeast(0f)
            ),
            style = Stroke(width = bladeStrokePx)
        )
    }

    // 层 4：0.75dp 内侧焦散回光（玻璃内壁二次全反射细光边）
    innerCausticBrush?.let { caustic ->
        val causticStrokePx = 0.75.dp.toPx()
        val causticInset = bladeInset + 2.15.dp.toPx()
        if (w > causticInset * 2f + 4f && h > causticInset * 2f + 4f) {
            drawRoundRect(
                brush = caustic,
                topLeft = Offset(causticInset, causticInset),
                size = androidx.compose.ui.geometry.Size(
                    (w - causticInset * 2f).coerceAtLeast(1f),
                    (h - causticInset * 2f).coerceAtLeast(1f)
                ),
                cornerRadius = CornerRadius(
                    (cornerRadiusPx - causticInset).coerceAtLeast(0f),
                    (cornerRadiusPx - causticInset).coerceAtLeast(0f)
                ),
                style = Stroke(width = causticStrokePx)
            )
        }
    }
}

/**
 * 兼容入口：统一委托至物理双极转角聚光 + 双层水晶切边渲染器。
 */
internal fun DrawScope.drawLiquidTiltRimStroke(
    cornerRadiusPx: Float,
    angleDeg: Float,
    isDark: Boolean,
    intensity: Float = 1f
) {
    drawLiquidSpatialCornerGlint(
        cornerRadiusPx = cornerRadiusPx,
        angleDeg = angleDeg,
        isDark = isDark,
        intensity = intensity,
        includeAmbientCurvatureSheen = false
    )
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
    fallbackText: Color = if (isDark) Color(0xFFF5F7FA) else Color(0xFF18181B)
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
        val pillGlaze = remember(
            palette.accent,
            palette.textPrimary,
            palette.surface,
            palette.isDark,
            config.glassMode,
            config.activeGlassPresetId,
            config.glassOpacity,
            config.eInkFastMode,
            config.controlSurfaceStyle
        ) {
            AccentGlazeTokens.selectedPill(
                accent = palette.accent,
                textPrimary = palette.textPrimary,
                isDark = palette.isDark,
                config = config,
                surfaceColor = palette.surface
            )
        }
        val resolvedElevation = if (config.eInkFastMode || config.glassMode == GlassMode.PURE_PAPER) {
            0.dp
        } else {
            elevation ?: pillGlaze.shadowElevation
        }
        Box(
            modifier = modifier
                .then(
                    if (resolvedElevation > 0.dp) {
                        Modifier.shadow(
                            elevation = resolvedElevation,
                            shape = shape,
                            clip = false,
                            ambientColor = pillGlaze.ambientShadowColor,
                            spotColor = pillGlaze.spotShadowColor
                        )
                    } else {
                        Modifier
                    }
                )
                .clip(shape)
                .background(pillGlaze.fillBrush, shape)
                .background(pillGlaze.specularBrush, shape)
                .border(0.65.dp, pillGlaze.borderBrush, shape),
            contentAlignment = Alignment.Center
        ) {
            CompositionLocalProvider(
                LocalLuminaBackdrop provides null,
                LocalLuminaHazeState provides null,
                LocalContentColor provides pillGlaze.contentColor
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
    val glaze = remember(
        palette.accent,
        palette.textPrimary,
        palette.surface,
        palette.isDark,
        config.glassMode,
        config.activeGlassPresetId,
        config.glassOpacity,
        config.eInkFastMode,
        config.controlSurfaceStyle
    ) {
        AccentGlazeTokens.segmentedThumb(
            accent = palette.accent,
            textPrimary = palette.textPrimary,
            isDark = palette.isDark,
            config = config,
            surfaceColor = palette.surface
        )
    }
    val colorDur = LuminaMotion.durationMs(140, config)
    val insideContainer = LocalInsideGlassContainer.current
    val trackStyle = remember(
        config.glassMode,
        config.activeGlassPresetId,
        config.glassOpacity,
        config.eInkFastMode,
        palette.isDark,
        palette.surface,
        palette.surfaceVariant,
        palette.divider,
        insideContainer
    ) {
        resolveControlTrackStyle(
            config = config,
            isDark = palette.isDark,
            surfaceColor = palette.surface,
            surfaceVariantColor = palette.surfaceVariant,
            dividerColor = palette.divider,
            insideContainer = insideContainer
        )
    }

    val density = LocalDensity.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val segScope = androidx.compose.runtime.rememberCoroutineScope()
    val tiltAngleProvider = LocalGlassLightAngle.current
    val motionDisabled = LuminaMotion.isMotionDisabled(config)
    // 局部自包含 Backdrop 绝不采样阅读器正文，因此阅读菜单内的分段滑块也完整呈现清透水滴/沁彩宝石光学质感（静息 0 FBO）
    val useLiquidGlint = !config.eInkFastMode && config.glassMode != GlassMode.PURE_PAPER
    val enableSegLens = !config.eInkFastMode &&
        !motionDisabled &&
        config.glassMode == GlassMode.LIQUID_BLUR &&
        config.glassLensEnabled &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    var innerWidthPx by remember { mutableIntStateOf(0) }
    val segmentWidthPx = if (innerWidthPx > 0) innerWidthPx.toFloat() / options.size else 0f
    val segmentWidthDp = if (segmentWidthPx > 0f) with(density) { segmentWidthPx.toDp() } else 0.dp
    val dragSlopPx = with(density) { 4.dp.toPx() }

    val currentOptions by androidx.compose.runtime.rememberUpdatedState(options)
    val currentSelectedIndex by androidx.compose.runtime.rememberUpdatedState(selectedIndex)
    val currentOnSelect by androidx.compose.runtime.rememberUpdatedState(onSelect)
    val currentSegWidthPx by androidx.compose.runtime.rememberUpdatedState(segmentWidthPx)

    // 统一无冲突点击+拖拽纯非快照追踪器（0 高频重组）：实时追踪手指停留格子，彻底根治滑块拖动松手未选中的 Bug
    val dragTracker = remember {
        object {
            var startX = 0f
            var currentX = 0f
            var downSlot = 0
            var liveSlot = 0
            var didDragMove = false
        }
    }
    val segGlintCache = remember { SpatialGlintDrawCache() }
    val segSweepCache = remember { SpatialSweepDrawCache() }
    val segLightFieldMult = resolveEffectiveLightFieldMultiplier(config)

    val dragAnim = remember(segScope, options.size) {
        DampedDragAnimation(
            animationScope = segScope,
            initialValue = selectedIndex.toFloat(),
            valueRange = 0f..(options.size - 1).coerceAtLeast(0).toFloat(),
            visibilityThreshold = 0.002f,
            initialScale = 1f,
            pressedScale = 1.07f,
            onDragStarted = { downPos ->
                dragTracker.startX = downPos.x
                dragTracker.currentX = downPos.x
                dragTracker.didDragMove = false
                val sw = currentSegWidthPx
                val opts = currentOptions
                val hitSlot = if (sw > 1f && opts.isNotEmpty()) {
                    (downPos.x / sw).toInt().coerceIn(0, opts.lastIndex)
                } else {
                    currentSelectedIndex
                }
                dragTracker.downSlot = hitSlot
                dragTracker.liveSlot = hitSlot
            },
            onDragStopped = {
                val opts = currentOptions
                if (opts.isNotEmpty()) {
                    val targetIdx = if (dragTracker.didDragMove) {
                        val sw = currentSegWidthPx
                        if (sw > 1f) {
                            (dragTracker.currentX / sw).toInt().coerceIn(0, opts.lastIndex)
                        } else {
                            dragTracker.liveSlot.coerceIn(0, opts.lastIndex)
                        }
                    } else {
                        dragTracker.downSlot.coerceIn(0, opts.lastIndex)
                    }
                    dragTracker.didDragMove = false
                    if (targetIdx != currentSelectedIndex) {
                        if (config.hapticsEnabled) {
                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                        }
                        currentOnSelect(opts[targetIdx].first)
                    }
                    animateToValue(targetIdx.toFloat(), animatePressBloom = false)
                }
            },
            onDrag = { _, dragAmount ->
                val sw = currentSegWidthPx
                val opts = currentOptions
                val maxIdx = (opts.size - 1).coerceAtLeast(0).toFloat()
                if (sw > 1f && opts.isNotEmpty()) {
                    dragTracker.currentX += dragAmount.x
                    if (!dragTracker.didDragMove && (abs(dragTracker.currentX - dragTracker.startX) >= dragSlopPx || abs(dragAmount.x) >= dragSlopPx * 0.65f)) {
                        dragTracker.didDragMove = true
                    }
                    if (dragTracker.didDragMove) {
                        val fingerSlot = ((dragTracker.currentX / sw) - 0.5f).coerceIn(0f, maxIdx)
                        val nextLiveSlot = (dragTracker.currentX / sw).toInt().coerceIn(0, opts.lastIndex)
                        if (nextLiveSlot != dragTracker.liveSlot) {
                            dragTracker.liveSlot = nextLiveSlot
                            if (config.hapticsEnabled) {
                                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                            }
                        }
                        updateValue(fingerSlot)
                    }
                }
            }
        )
    }

    LaunchedEffect(selectedIndex, motionDisabled, options.size) {
        if (dragAnim.isUserDragging) return@LaunchedEffect
        val clamped = selectedIndex.coerceIn(0, (options.size - 1).coerceAtLeast(0)).toFloat()
        if (motionDisabled) {
            dragAnim.snapToValue(clamped)
        } else {
            dragAnim.animateToValue(clamped, animatePressBloom = false)
        }
    }

    // 局部自包含 Backdrop（仅在按压/拖动期间挂载，绝不引用外部 backdrop，100% 零成环风险且全站通用）
    val segTrackBackdrop = rememberLayerBackdrop()
    val isSegLensActive by remember(dragAnim, enableSegLens) {
        derivedStateOf { enableSegLens && dragAnim.pressProgress > 0.015f }
    }
    val innerCornerRadiusDp = if (config.cornerRadiusStyle != CornerRadiusStyle.SHARP) {
        999.dp
    } else {
        (outerCorner - 3.dp).coerceAtLeast(7.dp)
    }
    val isDarkTheme = palette.isDark

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        // Layer 1：滑槽 + 静息态晶凝滑块 + 选项文字（按压启用透镜时录制为局部 segTrackBackdrop，静息 0 FBO）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (isSegLensActive) Modifier.layerBackdrop(segTrackBackdrop) else Modifier)
                .clip(outerShape)
                .background(trackStyle.containerBrush, outerShape)
                .border(trackStyle.borderWidth, trackStyle.borderBrush, outerShape)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(3.dp)
                    .onSizeChanged { sz ->
                        if (sz.width > 0 && sz.width != innerWidthPx) {
                            innerWidthPx = sz.width
                        }
                    }
            ) {
                if (segmentWidthDp > 0.dp) {
                    Box(
                        modifier = Modifier
                            .graphicsLayer {
                                translationX = dragAnim.value * segmentWidthPx
                                // 按压激活真·水滴透镜时静息滑块柔和交棒，避免双层叠白；非透镜路径保持跟手形变
                                alpha = if (enableSegLens) (1f - dragAnim.pressProgress).coerceIn(0f, 1f) else 1f
                                if (!motionDisabled) {
                                    val v = (dragAnim.velocity / 11f).coerceIn(-0.16f, 0.16f)
                                    scaleX = dragAnim.scaleX / (1f - (v * 0.60f).coerceIn(-0.12f, 0.12f))
                                    scaleY = dragAnim.scaleY * (1f - (v * 0.24f).coerceIn(-0.07f, 0.07f))
                                }
                            }
                            .width(segmentWidthDp)
                            .fillMaxHeight()
                            .clip(innerShape)
                            .background(glaze.fillBrush, innerShape)
                            .background(glaze.specularBrush, innerShape)
                            .then(
                                if (useLiquidGlint) {
                                    Modifier.drawWithContent {
                                        drawContent()
                                        val baseDeg = if (config.glassTiltHighlightEnabled && !motionDisabled) {
                                            tiltAngleProvider()
                                        } else {
                                            GOLDEN_STATIC_LIGHT_ANGLE
                                        }
                                        val velocityTilt = (dragAnim.velocity * 4.5f).coerceIn(-35f, 35f)
                                        val liveDeg = (baseDeg + velocityTilt).coerceIn(-45f, 135f)
                                        drawLiquidTiltSpecularSweep(
                                            angleDeg = liveDeg,
                                            isDark = isDarkTheme,
                                            intensity = (0.86f * segLightFieldMult).coerceAtMost(1.45f),
                                            includeThinFilmRim = true,
                                            accentColor = palette.accent,
                                            prismDispersion = config.glassPrismDispersion,
                                            accentRimTintStrength = config.glassAccentRimTintStrength,
                                            cache = segSweepCache
                                        )
                                        val cPx = if (innerCornerRadiusDp >= 900.dp) {
                                            size.minDimension * 0.5f
                                        } else {
                                            innerCornerRadiusDp.toPx().coerceAtMost(size.minDimension * 0.5f)
                                        }
                                        drawLiquidSpatialCornerGlint(
                                            cornerRadiusPx = cPx,
                                            angleDeg = liveDeg,
                                            isDark = isDarkTheme,
                                            intensity = (0.86f * segLightFieldMult).coerceAtMost(1.50f),
                                            includeAmbientCurvatureSheen = false,
                                            accentColor = palette.accent,
                                            prismDispersion = config.glassPrismDispersion,
                                            innerCausticStrength = config.glassInnerCausticStrength,
                                            accentRimTintStrength = config.glassAccentRimTintStrength,
                                            cache = segGlintCache
                                        )
                                    }
                                } else {
                                    Modifier
                                }
                            )
                            .border(0.85.dp, glaze.borderBrush, innerShape)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxSize()
                ) {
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

        // Layer 2（按需真·AGSL 色散水滴透镜，Layer 1 兄弟层绝不成环）：按住/拖拽瞬间唤醒真实折射文字与棱镜色散，松手 0 FBO 卸载
        if (isSegLensActive && segmentWidthDp > 0.dp) {
            val isTintedStyle = config.controlSurfaceStyle == ControlSurfaceStyle.TINTED_GLAZE
            val lensTint = if (isTintedStyle) {
                palette.accent.copy(alpha = if (isDarkTheme) 0.16f else 0.13f)
            } else {
                Color.White.copy(alpha = if (isDarkTheme) 0.08f else 0.18f)
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(3.dp)
            ) {
                Box(
                    modifier = Modifier
                        .graphicsLayer {
                            translationX = dragAnim.value * segmentWidthPx
                        }
                        .width(segmentWidthDp)
                        .fillMaxHeight()
                        .drawBackdrop(
                            backdrop = segTrackBackdrop,
                            shape = { innerShape },
                            effects = {
                                val p = dragAnim.pressProgress
                                if (p > 0.015f) {
                                    lens(
                                        refractionHeight = 8.dp.toPx() * p,
                                        refractionAmount = 13.dp.toPx() * p,
                                        chromaticAberration = true
                                    )
                                }
                            },
                            highlight = {
                                val p = dragAnim.pressProgress
                                if (p > 0.015f) {
                                    Highlight.Default.copy(alpha = p * (if (isDarkTheme) 0.72f else 0.92f))
                                } else {
                                    null
                                }
                            },
                            shadow = {
                                val p = dragAnim.pressProgress
                                if (p > 0.015f) {
                                    // 恒定阴影半径 + 仅动画 alpha，复用单一 Skia 阴影缓存，彻底杜绝按压期新建数十个 {256x128} 离屏 RT
                                    Shadow(
                                        radius = 2.5.dp,
                                        color = if (isDarkTheme) Color.Black.copy(alpha = 0.22f * p) else Color(0xFF0F172A).copy(alpha = 0.08f * p)
                                    )
                                } else {
                                    null
                                }
                            },
                            innerShadow = {
                                val p = dragAnim.pressProgress
                                if (p > 0.015f) {
                                    InnerShadow(
                                        radius = 5.dp,
                                        color = if (isDarkTheme) Color.White.copy(alpha = 0.22f) else Color(0xFF0F172A).copy(alpha = 0.09f),
                                        alpha = p
                                    )
                                } else {
                                    null
                                }
                            },
                            layerBlock = {
                                val p = dragAnim.pressProgress
                                alpha = p
                                scaleX = dragAnim.scaleX
                                scaleY = dragAnim.scaleY
                                val v = (dragAnim.velocity / 10f).coerceIn(-0.20f, 0.20f)
                                scaleX /= 1f - (v * 0.68f).coerceIn(-0.16f, 0.16f)
                                scaleY *= 1f - (v * 0.24f).coerceIn(-0.08f, 0.08f)
                            },
                            onDrawSurface = {
                                val p = dragAnim.pressProgress
                                if (p > 0.015f) {
                                    drawRect(lensTint.copy(alpha = lensTint.alpha * p))
                                    val baseDeg = if (config.glassTiltHighlightEnabled) tiltAngleProvider() else GOLDEN_STATIC_LIGHT_ANGLE
                                    val velocityTilt = (dragAnim.velocity * 5f).coerceIn(-35f, 35f)
                                    drawLiquidTiltSpecularSweep(
                                        angleDeg = (baseDeg + velocityTilt).coerceIn(-45f, 135f),
                                        isDark = isDarkTheme,
                                        intensity = 0.68f * p,
                                        includeThinFilmRim = true,
                                        whitePeakScale = 0.52f
                                    )
                                }
                            }
                        )
                )
            }
        }

        // Layer 3：全宽统一手势采集层（零冲突支持轻点切换与按住跟手拖动）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp)
                .then(
                    if (!motionDisabled && options.size > 1) {
                        dragAnim.dragModifier(
                            consumeHorizontalDrag = true,
                            allowVerticalPassThrough = true,
                            onGestureCancel = {
                                val opts = currentOptions
                                if (dragTracker.didDragMove && opts.isNotEmpty()) {
                                    val sw = currentSegWidthPx
                                    val fallbackIdx = if (sw > 1f) {
                                        (dragTracker.currentX / sw).toInt().coerceIn(0, opts.lastIndex)
                                    } else {
                                        dragTracker.liveSlot.coerceIn(0, opts.lastIndex)
                                    }
                                    dragTracker.didDragMove = false
                                    if (fallbackIdx != currentSelectedIndex) {
                                        if (config.hapticsEnabled) {
                                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                        }
                                        currentOnSelect(opts[fallbackIdx].first)
                                    }
                                    dragAnim.animateToValue(fallbackIdx.toFloat(), animatePressBloom = false)
                                } else {
                                    dragTracker.didDragMove = false
                                    dragAnim.animateToValue(currentSelectedIndex.toFloat(), animatePressBloom = false)
                                }
                            }
                        )
                    } else {
                        Modifier.pointerInput(options, selected, segmentWidthPx) {
                            inspectDragGestures(
                                onDragEnd = { up ->
                                    if (segmentWidthPx > 1f && options.isNotEmpty()) {
                                        val idx = (up.position.x / segmentWidthPx).toInt().coerceIn(0, options.lastIndex)
                                        val target = options[idx].first
                                        if (target != selected) {
                                            if (config.hapticsEnabled) {
                                                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                            }
                                            onSelect(target)
                                        }
                                    }
                                }
                            ) { _, _ -> }
                        }
                    }
                )
        )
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
    val glaze = remember(
        palette.accent,
        palette.textPrimary,
        palette.surface,
        palette.isDark,
        config.glassMode,
        config.activeGlassPresetId,
        config.glassOpacity,
        config.eInkFastMode,
        config.controlSurfaceStyle
    ) {
        AccentGlazeTokens.selectedPill(
            accent = palette.accent,
            textPrimary = palette.textPrimary,
            isDark = palette.isDark,
            config = config,
            surfaceColor = palette.surface
        )
    }
    val colorDur = LuminaMotion.durationMs(140, config)

    val edgeFadeModifier = if (canScrollStart || canScrollEnd) {
        val fadeWidthPx = with(density) { 18.dp.toPx() }
        Modifier
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithCache {
                val w = size.width
                val fadeBrush = if (w > 4f) {
                    val startFrac = if (canScrollStart) (fadeWidthPx / w).coerceIn(0.02f, 0.25f) else 0f
                    val endFrac = if (canScrollEnd) (1f - fadeWidthPx / w).coerceIn(0.75f, 0.98f) else 1f
                    Brush.horizontalGradient(
                        0f to if (canScrollStart) Color.Transparent else Color.Black,
                        startFrac to Color.Black,
                        endFrac to Color.Black,
                        1f to if (canScrollEnd) Color.Transparent else Color.Black
                    )
                } else {
                    null
                }
                onDrawWithContent {
                    drawContent()
                    if (fadeBrush != null) {
                        drawRect(brush = fadeBrush, blendMode = BlendMode.DstIn)
                    }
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
                        .clip(pillShape)
                        .background(glaze.fillBrush, pillShape)
                        .background(glaze.specularBrush, pillShape)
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
                val insideContainer = LocalInsideGlassContainer.current
                val unselectedTrack = remember(
                    config.glassMode,
                    config.activeGlassPresetId,
                    config.glassOpacity,
                    config.eInkFastMode,
                    palette.isDark,
                    palette.surface,
                    palette.surfaceVariant,
                    palette.divider,
                    insideContainer
                ) {
                    resolveControlTrackStyle(
                        config = config,
                        isDark = palette.isDark,
                        surfaceColor = palette.surface,
                        surfaceVariantColor = palette.surfaceVariant,
                        dividerColor = palette.divider,
                        insideContainer = insideContainer
                    )
                }
                options.forEachIndexed { idx, (value, label) ->
                    val isSelected = value == selected
                    val pillTextColor by animateColorAsState(
                        targetValue = if (isSelected) glaze.contentColor else palette.textSecondary,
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
                                } else if (isSelected) {
                                    Modifier.background(Color.Transparent, pillShape)
                                } else {
                                    Modifier
                                        .background(unselectedTrack.containerBrush, pillShape)
                                        .border(unselectedTrack.borderWidth, unselectedTrack.borderBrush, pillShape)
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
            SolidColor(Color.White.copy(alpha = 0.11f))
        } else {
            SolidColor(Color(0xFF0F172A).copy(alpha = 0.07f))
        }
    }
    val bgAlpha = resolveOverlayGlassAlpha(config, palette.isDark)
    val baseOverlayColor = remember(palette.surface, palette.isDark, isGlassStyle) {
        if (!isGlassStyle) {
            palette.surface
        } else if (palette.isDark) {
            lerp(palette.surface, Color(0xFF1A1D22), 0.35f)
        } else {
            lerp(palette.surface, Color(0xFFFCFBF8), 0.35f)
        }
    }
    val bgColor = baseOverlayColor.copy(alpha = bgAlpha)

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        offset = offset,
        shape = shape,
        containerColor = bgColor,
        tonalElevation = 0.dp,
        shadowElevation = if (config.eInkFastMode) 0.dp else 18.dp,
        border = BorderStroke(0.5.dp, borderBrush),
        modifier = modifier.padding(vertical = 2.dp)
    ) {
        ApplyWindowBackgroundBlur(
            // 高不透明度弹窗/菜单底面已接近实色，跳过 SurfaceFlinger 动态跨窗模糊以避免弹出首帧顿挫
            enabled = isGlassStyle && config.glassMode == GlassMode.LIQUID_BLUR && bgAlpha < 0.88f,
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
            .background(if (selected) palette.accent.copy(alpha = if (palette.isDark) 0.10f else 0.07f) else Color.Transparent)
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
            SolidColor(Color.White.copy(alpha = 0.11f))
        } else {
            SolidColor(Color(0xFF0F172A).copy(alpha = 0.07f))
        }
    }
    val bgAlpha = resolveOverlayGlassAlpha(config, palette.isDark)
    val baseOverlayColor = remember(palette.surface, palette.isDark, isGlassStyle) {
        if (!isGlassStyle) {
            palette.surface
        } else if (palette.isDark) {
            lerp(palette.surface, Color(0xFF1A1D22), 0.35f)
        } else {
            lerp(palette.surface, Color(0xFFFCFBF8), 0.35f)
        }
    }
    val dialogBgColor = baseOverlayColor.copy(alpha = bgAlpha)
    val shadowColor = remember(palette.isDark) {
        if (palette.isDark) Color.Black.copy(alpha = 0.48f) else Color(0xFF0F172A).copy(alpha = 0.14f)
    }
    val animateEnter = !config.eInkFastMode && config.motionStyle != MotionStyle.OFF
    val enterScale = remember { Animatable(if (animateEnter) 0.93f else 1f) }
    val enterAlpha = remember { Animatable(if (animateEnter) 0f else 1f) }

    LaunchedEffect(Unit) {
        if (animateEnter) {
            launch { enterScale.animateTo(1f, LuminaMotion.fluidSheetSpring(config, stiffnessBase = 440f)) }
            launch { enterAlpha.animateTo(1f, LuminaMotion.alphaSpec(LuminaMotion.QUICK_MS, config)) }
        }
    }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            ApplyWindowBackgroundBlur(
                enabled = isGlassStyle && config.glassMode == GlassMode.LIQUID_BLUR && bgAlpha < 0.88f,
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
                elevation = if (config.eInkFastMode) 0.dp else 20.dp,
                shape = shape,
                clip = false,
                ambientColor = shadowColor,
                spotColor = shadowColor
            )
            .clip(shape)
            .background(dialogBgColor)
            .border(0.5.dp, borderBrush, shape)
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
            SolidColor(Color.White.copy(alpha = 0.11f))
        } else {
            SolidColor(Color(0xFF0F172A).copy(alpha = 0.07f))
        }
    }
    val bgAlpha = resolveOverlayGlassAlpha(config, palette.isDark)
    val baseOverlayColor = remember(palette.surface, palette.isDark, isGlassStyle) {
        if (!isGlassStyle) {
            palette.surface
        } else if (palette.isDark) {
            lerp(palette.surface, Color(0xFF1A1D22), 0.35f)
        } else {
            lerp(palette.surface, Color(0xFFFCFBF8), 0.35f)
        }
    }
    val animateEnter = !config.eInkFastMode && config.motionStyle != MotionStyle.OFF
    val enterScale = remember { Animatable(if (animateEnter) 0.93f else 1f) }
    val enterAlpha = remember { Animatable(if (animateEnter) 0f else 1f) }

    LaunchedEffect(Unit) {
        if (animateEnter) {
            launch { enterScale.animateTo(1f, LuminaMotion.fluidSheetSpring(config, stiffnessBase = 440f)) }
            launch { enterAlpha.animateTo(1f, LuminaMotion.alphaSpec(LuminaMotion.QUICK_MS, config)) }
        }
    }

    ApplyWindowBackgroundBlur(
        enabled = isGlassStyle && config.glassMode == GlassMode.LIQUID_BLUR && bgAlpha < 0.88f,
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
        color = baseOverlayColor.copy(alpha = bgAlpha),
        tonalElevation = 0.dp,
        shadowElevation = if (config.eInkFastMode) 0.dp else 18.dp,
        border = BorderStroke(0.5.dp, borderBrush)
    ) {
        content()
    }
}
