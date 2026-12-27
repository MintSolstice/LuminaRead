package com.luminaread.app.ui.glass

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.luminaread.app.data.prefs.MotionStyle
import com.luminaread.app.data.prefs.ReaderConfig
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 标记当前子树是否处于主导航激活 Tab（保活非激活 Tab 为 false），
 * 所有 Tab 内 `BackHandler` 必须同时门控 `LocalIsActiveTab.current`，根治跨 Tab 返回键劫持。
 */
val LocalIsActiveTab = compositionLocalOf { true }

/**
 * 对齐 dsh-Go (`motion.dart`) 的克制动效预算与曲线体系：
 * - 回弹弹簧（dampingRatio = 0.72f~0.78f）**只允许喂给位移与缩放**，严禁喂给透明度；
 * - 统一受 [ReaderConfig.motionStyle]、[ReaderConfig.eInkFastMode] 与 [ReaderConfig.motionSpeedScale] 控制；
 * - [isMotionDisabled] 为 true 时全部时长归零、返回 `snap()` / `EnterTransition.None` / `ExitTransition.None` 无动画瞬切。
 */
object LuminaMotion {
    const val PRESS_MS = 90
    const val GLASS_IN_MS = 120
    const val QUICK_MS = 160
    const val TAB_FADE_MS = 150
    const val TAB_INDICATOR_MS = 190
    val TAB_RISE_DP: Dp = 8.dp
    const val SETTINGS_HEADER_MS = 180
    const val SETTINGS_SUBPAGE_MS = 200
    const val MAIN_TAB_SLIDE_STIFFNESS = 640f
    const val MAIN_TAB_SLIDE_DAMPING = 0.96f
    const val MAIN_TAB_VISIBILITY_THRESHOLD = 0.002f
    const val MAIN_TAB_SOFT_FADE_DEPTH = 0.14f
    const val STANDARD_MS = 240
    const val COLLAPSE_MS = 280
    const val EMPHASIZED_MS = 340
    const val STAGGER_MS = 30
    const val STAGGER_LIMIT = 8
    val RISE_DP: Dp = 8.dp

    val StandardEasing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)
    val EmphasizedEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

    /** 退场位移专用曲线（起手柔和带出、尾段从容收束，根治原缓出曲线前 30ms 断崖消失的「傻快」感） */
    val ExitEasing = CubicBezierEasing(0.32f, 0.0f, 0.18f, 1.0f)

    /** 退场透明度专用曲线（透明度在中后段柔和散去，确保人眼清晰看见菜单滑离边缘） */
    val ExitFadeEasing = CubicBezierEasing(0.40f, 0.0f, 0.60f, 1.0f)

    fun isMotionDisabled(config: ReaderConfig): Boolean =
        config.eInkFastMode || config.motionStyle == MotionStyle.OFF

    fun durationMs(baseMs: Int, config: ReaderConfig): Int {
        if (baseMs <= 0 || isMotionDisabled(config)) return 0
        val scale = config.motionSpeedScale.coerceIn(0.6f, 1.4f)
        return (baseMs / scale).roundToInt().coerceAtLeast(0)
    }

    /** 位移 / 缩放用弹性规格（仅限 transform 属性） */
    fun transformSpring(config: ReaderConfig, dampingFluid: Float = 0.75f, stiffness: Float = Spring.StiffnessMediumLow): FiniteAnimationSpec<Float> {
        if (isMotionDisabled(config)) return snap()
        return when (config.motionStyle) {
            MotionStyle.OFF -> snap()
            MotionStyle.STANDARD -> spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = stiffness * config.motionSpeedScale.coerceIn(0.6f, 1.4f)
            )
            MotionStyle.FLUID -> spring(
                dampingRatio = dampingFluid.coerceIn(0.72f, 0.80f),
                stiffness = stiffness * config.motionSpeedScale.coerceIn(0.6f, 1.4f)
            )
        }
    }

    /** 透明度专用规格（绝不使用回弹弹簧） */
    fun alphaSpec(baseMs: Int, config: ReaderConfig): FiniteAnimationSpec<Float> {
        val ms = durationMs(baseMs, config)
        return if (ms <= 0) snap() else tween(durationMillis = ms, easing = StandardEasing)
    }

    /** 退场透明度专用规格（柔和淡出，不前 30ms 断崖隐身） */
    fun exitAlphaSpec(baseMs: Int, config: ReaderConfig): FiniteAnimationSpec<Float> {
        val ms = durationMs(baseMs, config)
        return if (ms <= 0) snap() else tween(durationMillis = ms, easing = ExitFadeEasing)
    }

    fun tweenSpec(baseMs: Int, config: ReaderConfig): FiniteAnimationSpec<Float> {
        val ms = durationMs(baseMs, config)
        return if (ms <= 0) snap() else tween(durationMillis = ms, easing = StandardEasing)
    }

    fun exitTweenSpec(baseMs: Int, config: ReaderConfig): FiniteAnimationSpec<Float> {
        val ms = durationMs(baseMs, config)
        return if (ms <= 0) snap() else tween(durationMillis = ms, easing = ExitEasing)
    }

    /** 颜色过渡专用规格（绝不使用弹簧，禁用动效或时长归零时返回 snap） */
    fun colorSpec(baseMs: Int = QUICK_MS, config: ReaderConfig): FiniteAnimationSpec<Color> {
        val ms = durationMs(baseMs, config)
        return if (ms <= 0) snap() else tween(durationMillis = ms, easing = StandardEasing)
    }

    /** 空间位移通用弹性规格（对齐 Apple / DSH Go 流体阻尼，严禁用于 alpha） */
    fun <T> spatialSpring(
        config: ReaderConfig,
        dampingFluid: Float = 0.78f,
        stiffnessBase: Float = 380f
    ): FiniteAnimationSpec<T> {
        if (isMotionDisabled(config)) return snap()
        val scale = config.motionSpeedScale.coerceIn(0.6f, 1.4f)
        return when (config.motionStyle) {
            MotionStyle.OFF -> snap()
            MotionStyle.STANDARD -> spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = 460f * scale
            )
            MotionStyle.FLUID -> spring(
                dampingRatio = dampingFluid.coerceIn(0.72f, 0.85f),
                stiffness = stiffnessBase * scale
            )
        }
    }

    /** 滑块 / 分段卡点弹性规格（略带 Q 弹回响，适合滑块指示器与开关圆点） */
    fun <T> detentSpring(
        config: ReaderConfig,
        dampingFluid: Float = 0.72f,
        stiffnessBase: Float = 420f
    ): FiniteAnimationSpec<T> {
        if (isMotionDisabled(config)) return snap()
        val scale = config.motionSpeedScale.coerceIn(0.6f, 1.4f)
        return when (config.motionStyle) {
            MotionStyle.OFF -> snap()
            MotionStyle.STANDARD -> spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = 480f * scale
            )
            MotionStyle.FLUID -> spring(
                dampingRatio = dampingFluid.coerceIn(0.68f, 0.82f),
                stiffness = stiffnessBase * scale
            )
        }
    }

    /** 手感 A 主页面 / 二级页流体临界阻尼弹簧（丝滑连贯、柔顺收尾、0 多余回弹，120Hz 满帧） */
    fun fluidPageSpring(
        config: ReaderConfig,
        stiffnessBase: Float = 430f,
        dampingRatio: Float = 0.95f,
        visibilityThreshold: Float? = null
    ): FiniteAnimationSpec<Float> {
        if (isMotionDisabled(config)) return snap()
        val scale = config.motionSpeedScale.coerceIn(0.6f, 1.4f)
        return spring(
            dampingRatio = dampingRatio,
            stiffness = stiffnessBase * scale,
            visibilityThreshold = visibilityThreshold
        )
    }

    /** 手感 A 抽屉 / 弹窗临界柔和弹簧（优雅展开、无生硬抖动） */
    fun <T> fluidSheetSpring(
        config: ReaderConfig,
        stiffnessBase: Float = 400f
    ): FiniteAnimationSpec<T> {
        if (isMotionDisabled(config)) return snap()
        val scale = config.motionSpeedScale.coerceIn(0.6f, 1.4f)
        return spring(
            dampingRatio = 0.93f,
            stiffness = stiffnessBase * scale
        )
    }

    /** IntOffset 位移弹性（手感 A：临界柔和顺滑，用于侧栏/抽屉滑入滑出） */
    fun intOffsetSpring(config: ReaderConfig): FiniteAnimationSpec<IntOffset> =
        fluidSheetSpring(config, stiffnessBase = 390f)

    /** IntSize 展开收起弹性（手感 A：无过冲柔和舒展，用于折叠卡片与条件项） */
    fun intSizeSpring(config: ReaderConfig): FiniteAnimationSpec<IntSize> =
        fluidSheetSpring(config, stiffnessBase = 420f)

    /** 主 Tab 瞬切微浮显：新页 150ms 快淡入 + 8dp 轻柔落位（旧页干净消失零重影） */
    fun tabFadeInSpec(config: ReaderConfig): FiniteAnimationSpec<Float> {
        val ms = durationMs(TAB_FADE_MS, config)
        return if (ms <= 0) snap() else tween(durationMillis = ms, easing = StandardEasing)
    }

    /** 主 Tab 轻柔落位位移规格（与快淡入同步收敛） */
    fun tabRiseSpec(config: ReaderConfig): FiniteAnimationSpec<Float> {
        val ms = durationMs(TAB_FADE_MS, config)
        return if (ms <= 0) snap() else tween(durationMillis = ms, easing = StandardEasing)
    }

    /** 主 Tab 底栏/侧栏胶囊点击滑移规格 */
    fun tabIndicatorSpec(config: ReaderConfig): FiniteAnimationSpec<Float> {
        val ms = durationMs(TAB_INDICATOR_MS, config)
        return if (ms <= 0) snap() else tween(durationMillis = ms, easing = StandardEasing)
    }

    /** 设置页二级顶栏单层利落收起/展开高度规格（消除双重高度动画叠加拖尾） */
    fun settingsHeaderSizeSpec(config: ReaderConfig): FiniteAnimationSpec<IntSize> {
        val ms = durationMs(SETTINGS_HEADER_MS, config)
        return if (ms <= 0) snap() else tween(durationMillis = ms, easing = StandardEasing)
    }

    /** 设置页二级导航推入/返回位移规格（手感 A：柔顺丝滑连贯） */
    fun settingsSubPageSlideSpec(config: ReaderConfig): FiniteAnimationSpec<IntOffset> {
        if (isMotionDisabled(config)) return snap()
        val scale = config.motionSpeedScale.coerceIn(0.6f, 1.4f)
        return spring(
            dampingRatio = 0.94f,
            stiffness = 460f * scale
        )
    }

    /** 临界阻尼 IntOffset 弹性（dampingRatio = 1.0f，专用于贴边顶/底控制栏入场，杜绝过冲露缝） */
    fun criticallyDampedOffsetSpring(config: ReaderConfig): FiniteAnimationSpec<IntOffset> {
        if (isMotionDisabled(config)) return snap()
        val scale = config.motionSpeedScale.coerceIn(0.6f, 1.4f)
        return spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 400f * scale
        )
    }

    /** 顶/底控制栏入场：确定性 240ms StandardEasing，柔和落位且零亚像素拖尾抖动 */
    fun chromeBarEnter(fromTop: Boolean, config: ReaderConfig): EnterTransition {
        if (isMotionDisabled(config)) return EnterTransition.None
        val slideMs = durationMs(240, config)
        val slideSpec: FiniteAnimationSpec<IntOffset> =
            if (slideMs <= 0) snap() else tween(durationMillis = slideMs, easing = StandardEasing)
        return slideInVertically(
            animationSpec = slideSpec,
            initialOffsetY = { if (fromTop) -it else it }
        ) + fadeIn(animationSpec = alphaSpec(180, config))
    }

    /** 顶/底控制栏退场：Apple Books 级从容滑出 + 中后段柔缓淡出，快而不傻快 */
    fun chromeBarExit(toTop: Boolean, config: ReaderConfig): ExitTransition {
        if (isMotionDisabled(config)) return ExitTransition.None
        val slideMs = durationMs(235, config)
        val slideSpec: FiniteAnimationSpec<IntOffset> =
            if (slideMs <= 0) snap() else tween(durationMillis = slideMs, easing = ExitEasing)
        return slideOutVertically(
            animationSpec = slideSpec,
            targetOffsetY = { if (toTop) -it else it }
        ) + fadeOut(animationSpec = exitAlphaSpec(200, config))
    }

    /** 轻浮层/胶囊入场：缩放走弹簧，透明度走 160ms tween */
    fun pillEnter(config: ReaderConfig): EnterTransition {
        if (isMotionDisabled(config)) return EnterTransition.None
        return scaleIn(
            initialScale = 0.92f,
            animationSpec = transformSpring(config, dampingFluid = 0.76f, stiffness = 460f)
        ) + fadeIn(animationSpec = alphaSpec(160, config))
    }

    /** 轻浮层/胶囊退场：柔和缩放与中后段淡出，不瞬闪消失 */
    fun pillExit(config: ReaderConfig): ExitTransition {
        if (isMotionDisabled(config)) return ExitTransition.None
        return scaleOut(
            targetScale = 0.93f,
            animationSpec = exitTweenSpec(195, config)
        ) + fadeOut(animationSpec = exitAlphaSpec(180, config))
    }

    /** 双层抽屉底层遮罩淡入 */
    fun scrimEnter(config: ReaderConfig): EnterTransition {
        if (isMotionDisabled(config)) return EnterTransition.None
        return fadeIn(animationSpec = alphaSpec(200, config))
    }

    /** 双层抽屉底层遮罩淡出 */
    fun scrimExit(config: ReaderConfig): ExitTransition {
        if (isMotionDisabled(config)) return ExitTransition.None
        return fadeOut(animationSpec = exitAlphaSpec(230, config))
    }

    /** 双层抽屉面板滑入：`fromEnd = true` 从右侧滑入（大屏侧栏），`false` 从底部滑入（手机底抽屉） */
    fun sheetSlideEnter(fromEnd: Boolean = false, config: ReaderConfig): EnterTransition {
        if (isMotionDisabled(config)) return EnterTransition.None
        val spec = intOffsetSpring(config)
        return if (fromEnd) {
            slideInHorizontally(animationSpec = spec) { it }
        } else {
            slideInVertically(animationSpec = spec) { it }
        }
    }

    /** 双层抽屉面板滑出：`toEnd = true` 向右侧滑出，`false` 向底部滑出（退场走 ExitEasing + 轻柔淡出） */
    fun sheetSlideExit(toEnd: Boolean = false, config: ReaderConfig): ExitTransition {
        if (isMotionDisabled(config)) return ExitTransition.None
        val ms = durationMs(260, config)
        val spec: FiniteAnimationSpec<IntOffset> =
            if (ms <= 0) snap() else tween(durationMillis = ms, easing = ExitEasing)
        return if (toEnd) {
            slideOutHorizontally(animationSpec = spec) { it } + fadeOut(animationSpec = exitAlphaSpec(210, config))
        } else {
            slideOutVertically(animationSpec = spec) { it } + fadeOut(animationSpec = exitAlphaSpec(210, config))
        }
    }
}

/**
 * 统一条件展开/收起容器：
 * 展开走 StandardEasing 柔缓舒展，收起走 ExitEasing + ExitFadeEasing 优雅收拢，
 * 完全遵循 motionStyle、eInkFastMode 与 speedScale。
 */
@Composable
fun LuminaAnimatedExpand(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable AnimatedVisibilityScope.() -> Unit
) {
    val config = LocalLuminaConfig.current
    val disabled = LuminaMotion.isMotionDisabled(config)
    val enter = if (disabled) {
        EnterTransition.None
    } else {
        val expandMs = LuminaMotion.durationMs(255, config)
        expandVertically(
            animationSpec = if (expandMs <= 0) {
                snap()
            } else {
                tween(durationMillis = expandMs, easing = LuminaMotion.StandardEasing)
            },
            expandFrom = Alignment.Top
        ) + fadeIn(animationSpec = LuminaMotion.alphaSpec(185, config))
    }
    val exit = if (disabled) {
        ExitTransition.None
    } else {
        val collapseMs = LuminaMotion.durationMs(220, config)
        shrinkVertically(
            animationSpec = if (collapseMs <= 0) {
                snap()
            } else {
                tween(durationMillis = collapseMs, easing = LuminaMotion.ExitEasing)
            },
            shrinkTowards = Alignment.Top
        ) + fadeOut(animationSpec = LuminaMotion.exitAlphaSpec(175, config))
    }
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = enter,
        exit = exit,
        content = content
    )
}

/**
 * 选中瞬态微弹（1.0f -> 1.10f -> 1.0f），持久化 `Modifier.Node` 零 `composed` 作用域分配与零重组。
 */
fun Modifier.luminaSelectionPop(selected: Boolean): Modifier =
    this then SelectionPopElement(selected)

private data class SelectionPopElement(
    val selected: Boolean
) : ModifierNodeElement<SelectionPopNode>() {
    override fun create(): SelectionPopNode = SelectionPopNode(selected)
    override fun update(node: SelectionPopNode) {
        node.updateSelection(selected)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "luminaSelectionPop"
        properties["selected"] = selected
    }
}

private class SelectionPopNode(
    initialSelected: Boolean
) : Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode {
    private var wasSelected: Boolean = initialSelected
    private val scaleAnim = Animatable(1f)
    private var popJob: Job? = null

    fun updateSelection(selected: Boolean) {
        if (!isAttached) {
            wasSelected = selected
            return
        }
        val config = currentValueOf(LocalLuminaConfig)
        val motionDisabled = LuminaMotion.isMotionDisabled(config)
        if (motionDisabled) {
            if (scaleAnim.value != 1f) {
                popJob?.cancel()
                popJob = coroutineScope.launch { scaleAnim.snapTo(1f) }
            }
        } else if (selected && !wasSelected) {
            popJob?.cancel()
            popJob = coroutineScope.launch {
                scaleAnim.snapTo(1f)
                val popMs = LuminaMotion.durationMs(95, config)
                if (popMs > 0) {
                    scaleAnim.animateTo(
                        targetValue = 1.10f,
                        animationSpec = tween(durationMillis = popMs, easing = LuminaMotion.StandardEasing)
                    )
                    scaleAnim.animateTo(
                        targetValue = 1f,
                        animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.68f, stiffnessBase = 480f)
                    )
                }
            }
        }
        wasSelected = selected
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            val s = scaleAnim.value
            if (kotlin.math.abs(s - 1f) <= 0.001f) {
                // 静息态零离屏层：释放所有选中胶囊/按钮的常驻 RenderLayer
                placeable.placeRelative(0, 0)
            } else {
                placeable.placeWithLayer(0, 0) {
                    scaleX = s
                    scaleY = s
                }
            }
        }
    }
}

/**
 * 统一按压回弹 + 轻触感反馈修饰符（持久化 `Modifier.Node` 架构：0 `composed` 分配、0 重组、原生兼容列表滚动）。
 */
fun Modifier.luminaPressable(
    enabled: Boolean = true,
    pressedScale: Float = 0.97f,
    onClick: () -> Unit
): Modifier = this then LuminaPressableElement(
    enabled = enabled,
    pressedScale = pressedScale,
    onClick = onClick,
    onLongClick = null
)

/**
 * 支持长按的统一按压回弹 + 轻触感修饰符（用于书架封面卡片，持久化 `Modifier.Node` 架构）。
 */
fun Modifier.luminaCombinedPressable(
    enabled: Boolean = true,
    pressedScale: Float = 0.97f,
    onClick: () -> Unit,
    onLongClick: () -> Unit
): Modifier = this then LuminaPressableElement(
    enabled = enabled,
    pressedScale = pressedScale,
    onClick = onClick,
    onLongClick = onLongClick
)

private data class LuminaPressableElement(
    val enabled: Boolean,
    val pressedScale: Float,
    val onClick: () -> Unit,
    val onLongClick: (() -> Unit)?
) : ModifierNodeElement<LuminaPressableNode>() {
    override fun create(): LuminaPressableNode = LuminaPressableNode(
        enabled = enabled,
        pressedScale = pressedScale,
        onClick = onClick,
        onLongClick = onLongClick
    )

    override fun update(node: LuminaPressableNode) {
        node.updateParams(enabled, pressedScale, onClick, onLongClick)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = if (onLongClick == null) "luminaPressable" else "luminaCombinedPressable"
        properties["enabled"] = enabled
        properties["pressedScale"] = pressedScale
    }
}

private class LuminaPressableNode(
    var enabled: Boolean,
    var pressedScale: Float,
    var onClick: () -> Unit,
    var onLongClick: (() -> Unit)?
) : DelegatingNode(), LayoutModifierNode, SemanticsModifierNode, CompositionLocalConsumerModifierNode {
    private val pressAnim = Animatable(0f)
    private var pressJob: Job? = null

    private val pointerInputNode = delegate(
        SuspendingPointerInputModifierNode {
            detectTapGestures(
                onPress = {
                    if (!enabled) return@detectTapGestures
                    animatePress(true)
                    try {
                        tryAwaitRelease()
                    } finally {
                        animatePress(false)
                    }
                },
                onLongPress = if (onLongClick != null) {
                    {
                        if (enabled) {
                            val config = currentValueOf(LocalLuminaConfig)
                            if (config.hapticsEnabled) {
                                currentValueOf(LocalHapticFeedback).performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                            onLongClick?.invoke()
                        }
                    }
                } else {
                    null
                },
                onTap = {
                    if (enabled) {
                        val config = currentValueOf(LocalLuminaConfig)
                        if (config.hapticsEnabled) {
                            currentValueOf(LocalHapticFeedback).performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        onClick()
                    }
                }
            )
        }
    )

    fun updateParams(
        enabled: Boolean,
        pressedScale: Float,
        onClick: () -> Unit,
        onLongClick: (() -> Unit)?
    ) {
        val hadLong = this.onLongClick != null
        val hasLong = onLongClick != null
        this.enabled = enabled
        this.pressedScale = pressedScale
        this.onClick = onClick
        this.onLongClick = onLongClick
        if (hadLong != hasLong) {
            pointerInputNode.resetPointerInputHandler()
        }
        if (!enabled && pressAnim.value > 0f && isAttached) {
            animatePress(false)
        }
    }

    private fun animatePress(pressed: Boolean) {
        if (!isAttached) return
        val config = currentValueOf(LocalLuminaConfig)
        val useScale = enabled && config.pressScaleEnabled && !LuminaMotion.isMotionDisabled(config)
        val useAlphaFallback = enabled && !useScale && !config.eInkFastMode && onLongClick == null
        if (!useScale && !useAlphaFallback) {
            if (pressAnim.value != 0f) {
                pressJob?.cancel()
                pressJob = coroutineScope.launch { pressAnim.snapTo(0f) }
            }
            return
        }
        pressJob?.cancel()
        pressJob = coroutineScope.launch {
            val target = if (pressed) 1f else 0f
            val spec = if (pressed) {
                LuminaMotion.tweenSpec(65, config)
            } else if (useScale) {
                LuminaMotion.transformSpring(config, dampingFluid = 0.76f, stiffness = 460f)
            } else {
                LuminaMotion.alphaSpec(120, config)
            }
            pressAnim.animateTo(target, spec)
        }
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        if (!enabled) {
            disabled()
        }
        onClick(label = null) {
            if (enabled) {
                onClick()
                true
            } else {
                false
            }
        }
        val longHandler = onLongClick
        if (longHandler != null) {
            onLongClick(label = null) {
                if (enabled) {
                    longHandler()
                    true
                } else {
                    false
                }
            }
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            val p = pressAnim.value
            if (p <= 0.001f) {
                // 静息态零离屏层：释放全屏几十上百个按钮/卡片的永久 RenderLayer
                placeable.placeRelative(0, 0)
            } else {
                placeable.placeWithLayer(0, 0) {
                    val config = currentValueOf(LocalLuminaConfig)
                    val useScale = enabled && config.pressScaleEnabled && !LuminaMotion.isMotionDisabled(config)
                    if (useScale) {
                        val s = 1f - (1f - pressedScale) * p
                        scaleX = s
                        scaleY = s
                    } else if (enabled && !config.eInkFastMode && onLongClick == null) {
                        alpha = 1f - 0.14f * p.coerceIn(0f, 1f)
                    }
                }
            }
        }
    }
}

/**
 * 首显错落上浮入场（仅 8dp + fadeIn，持久化 `Modifier.Node` 零 `composed` 分配与零重组）。
 */
fun Modifier.staggeredEntrance(
    index: Int,
    riseDp: Dp = LuminaMotion.RISE_DP
): Modifier = this then StaggeredEntranceElement(index = index, riseDp = riseDp)

private data class StaggeredEntranceElement(
    val index: Int,
    val riseDp: Dp
) : ModifierNodeElement<StaggeredEntranceNode>() {
    override fun create(): StaggeredEntranceNode = StaggeredEntranceNode(index, riseDp)
    override fun update(node: StaggeredEntranceNode) {
        node.index = index
        node.riseDp = riseDp
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "staggeredEntrance"
        properties["index"] = index
        properties["riseDp"] = riseDp
    }
}

private class StaggeredEntranceNode(
    var index: Int,
    var riseDp: Dp
) : Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode {
    private val alphaAnim = Animatable(1f)
    private val offsetYAnim = Animatable(0f)
    private var isAnimating by mutableStateOf(false)
    private var hasAnimated = false
    private var entranceJob: Job? = null

    override fun onAttach() {
        if (hasAnimated) return
        hasAnimated = true
        val config = currentValueOf(LocalLuminaConfig)
        val enabled = config.staggerAnimationEnabled && !LuminaMotion.isMotionDisabled(config)
        if (!enabled) return
        val density = currentValueOf(LocalDensity)
        val risePx = with(density) { riseDp.toPx() }
        entranceJob?.cancel()
        isAnimating = true
        entranceJob = coroutineScope.launch {
            try {
                alphaAnim.snapTo(0f)
                offsetYAnim.snapTo(risePx)
                val cappedIndex = index.coerceIn(0, LuminaMotion.STAGGER_LIMIT)
                val delayMs = LuminaMotion.durationMs(cappedIndex * LuminaMotion.STAGGER_MS, config).toLong()
                if (delayMs > 0L) delay(delayMs)
                val alphaJob = launch {
                    alphaAnim.animateTo(1f, LuminaMotion.alphaSpec(LuminaMotion.STANDARD_MS, config))
                }
                val offsetJob = launch {
                    offsetYAnim.animateTo(
                        0f,
                        LuminaMotion.transformSpring(config, dampingFluid = 0.80f, stiffness = Spring.StiffnessMediumLow)
                    )
                }
                alphaJob.join()
                offsetJob.join()
            } finally {
                isAnimating = false
            }
        }
    }

    override fun onReset() {
        hasAnimated = false
        isAnimating = false
        entranceJob?.cancel()
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            if (!isAnimating) {
                // 入场完成后立刻释放 RenderNode 离屏层，根治每张卡片永久占用离屏缓冲
                placeable.placeRelative(0, 0)
            } else {
                placeable.placeWithLayer(0, 0) {
                    alpha = alphaAnim.value
                    translationY = offsetYAnim.value
                }
            }
        }
    }
}
