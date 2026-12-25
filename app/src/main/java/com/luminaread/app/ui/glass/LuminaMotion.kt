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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.luminaread.app.data.prefs.MotionStyle
import com.luminaread.app.data.prefs.ReaderConfig
import kotlinx.coroutines.delay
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
    const val STANDARD_MS = 240
    const val COLLAPSE_MS = 280
    const val EMPHASIZED_MS = 340
    const val STAGGER_MS = 30
    const val STAGGER_LIMIT = 8
    val RISE_DP: Dp = 8.dp

    val StandardEasing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)
    val EmphasizedEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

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

    fun tweenSpec(baseMs: Int, config: ReaderConfig): FiniteAnimationSpec<Float> {
        val ms = durationMs(baseMs, config)
        return if (ms <= 0) snap() else tween(durationMillis = ms, easing = StandardEasing)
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

    /** IntOffset 位移弹性（用于侧栏/抽屉滑入滑出） */
    fun intOffsetSpring(config: ReaderConfig): FiniteAnimationSpec<IntOffset> =
        spatialSpring(config, dampingFluid = 0.82f, stiffnessBase = 360f)

    /** IntSize 展开收起弹性（用于折叠卡片与条件项） */
    fun intSizeSpring(config: ReaderConfig): FiniteAnimationSpec<IntSize> =
        spatialSpring(config, dampingFluid = 0.82f, stiffnessBase = 380f)

    /** 临界阻尼 IntOffset 弹性（dampingRatio = 1.0f，专用于贴边顶/底控制栏入场，杜绝过冲露缝） */
    fun criticallyDampedOffsetSpring(config: ReaderConfig): FiniteAnimationSpec<IntOffset> {
        if (isMotionDisabled(config)) return snap()
        val scale = config.motionSpeedScale.coerceIn(0.6f, 1.4f)
        return spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 400f * scale
        )
    }

    /** 顶/底控制栏入场：贴边位移走临界阻尼 1.0f 弹簧杜绝过冲露缝，透明度走 StandardEasing tween */
    fun chromeBarEnter(fromTop: Boolean, config: ReaderConfig): EnterTransition {
        if (isMotionDisabled(config)) return EnterTransition.None
        return slideInVertically(
            animationSpec = criticallyDampedOffsetSpring(config),
            initialOffsetY = { if (fromTop) -it else it }
        ) + fadeIn(animationSpec = alphaSpec(QUICK_MS, config))
    }

    /** 顶/底控制栏退场：位移与透明度均走克制缓动，不回弹 */
    fun chromeBarExit(toTop: Boolean, config: ReaderConfig): ExitTransition {
        if (isMotionDisabled(config)) return ExitTransition.None
        val slideMs = durationMs(QUICK_MS, config)
        val slideSpec: FiniteAnimationSpec<IntOffset> =
            if (slideMs <= 0) snap() else tween(durationMillis = slideMs, easing = StandardEasing)
        return slideOutVertically(
            animationSpec = slideSpec,
            targetOffsetY = { if (toTop) -it else it }
        ) + fadeOut(animationSpec = alphaSpec(130, config))
    }

    /** 轻浮层/胶囊入场：缩放走弹簧，透明度走 140ms tween */
    fun pillEnter(config: ReaderConfig): EnterTransition {
        if (isMotionDisabled(config)) return EnterTransition.None
        return scaleIn(
            initialScale = 0.92f,
            animationSpec = transformSpring(config, dampingFluid = 0.76f, stiffness = 460f)
        ) + fadeIn(animationSpec = alphaSpec(140, config))
    }

    /** 轻浮层/胶囊退场：缩放与透明度均走 140ms tween */
    fun pillExit(config: ReaderConfig): ExitTransition {
        if (isMotionDisabled(config)) return ExitTransition.None
        return scaleOut(
            targetScale = 0.92f,
            animationSpec = tweenSpec(140, config)
        ) + fadeOut(animationSpec = alphaSpec(140, config))
    }

    /** 双层抽屉底层遮罩淡入 */
    fun scrimEnter(config: ReaderConfig): EnterTransition {
        if (isMotionDisabled(config)) return EnterTransition.None
        return fadeIn(animationSpec = alphaSpec(QUICK_MS, config))
    }

    /** 双层抽屉底层遮罩淡出 */
    fun scrimExit(config: ReaderConfig): ExitTransition {
        if (isMotionDisabled(config)) return ExitTransition.None
        return fadeOut(animationSpec = alphaSpec(QUICK_MS, config))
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

    /** 双层抽屉面板滑出：`toEnd = true` 向右侧滑出，`false` 向底部滑出（退场严禁回弹） */
    fun sheetSlideExit(toEnd: Boolean = false, config: ReaderConfig): ExitTransition {
        if (isMotionDisabled(config)) return ExitTransition.None
        val ms = durationMs(QUICK_MS, config)
        val spec: FiniteAnimationSpec<IntOffset> =
            if (ms <= 0) snap() else tween(durationMillis = ms, easing = StandardEasing)
        return if (toEnd) {
            slideOutHorizontally(animationSpec = spec) { it }
        } else {
            slideOutVertically(animationSpec = spec) { it }
        }
    }
}

/**
 * 统一条件展开/收起容器：
 * 位移走弹簧、透明度走标准缓动（严禁弹簧喂给 alpha），完全遵循 motionStyle、eInkFastMode 与 speedScale。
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
        expandVertically(
            animationSpec = LuminaMotion.spatialSpring(config, dampingFluid = 0.88f, stiffnessBase = 420f),
            expandFrom = Alignment.Top
        ) + fadeIn(animationSpec = LuminaMotion.alphaSpec(170, config))
    }
    val exit = if (disabled) {
        ExitTransition.None
    } else {
        val collapseMs = LuminaMotion.durationMs(210, config)
        shrinkVertically(
            animationSpec = if (collapseMs <= 0) {
                snap()
            } else {
                tween(durationMillis = collapseMs, easing = LuminaMotion.StandardEasing)
            },
            shrinkTowards = Alignment.Top
        ) + fadeOut(animationSpec = LuminaMotion.alphaSpec(130, config))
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
 * 选中瞬态微弹（1.0f -> 1.10f -> 1.0f），仅操作 graphicsLayer scale，零重组开销。
 */
fun Modifier.luminaSelectionPop(selected: Boolean): Modifier = composed {
    val config = LocalLuminaConfig.current
    val motionDisabled = LuminaMotion.isMotionDisabled(config)
    val scale = remember { Animatable(1f) }
    var wasSelected by remember { mutableStateOf(selected) }

    LaunchedEffect(selected, motionDisabled) {
        if (motionDisabled) {
            scale.snapTo(1f)
        } else if (selected && !wasSelected) {
            scale.snapTo(1f)
            val popMs = LuminaMotion.durationMs(95, config)
            if (popMs > 0) {
                scale.animateTo(
                    targetValue = 1.10f,
                    animationSpec = tween(
                        durationMillis = popMs,
                        easing = LuminaMotion.StandardEasing
                    )
                )
                scale.animateTo(
                    targetValue = 1f,
                    animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.68f, stiffnessBase = 480f)
                )
            }
        }
        wasSelected = selected
    }

    this.graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

/**
 * 统一按压回弹 + 可选轻触感反馈修饰符（缩放 `0.97f`）。
 */
fun Modifier.luminaPressable(
    enabled: Boolean = true,
    pressedScale: Float = 0.97f,
    onClick: () -> Unit
): Modifier = composed {
    val config = LocalLuminaConfig.current
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val targetScale = if (enabled && config.pressScaleEnabled && !LuminaMotion.isMotionDisabled(config) && isPressed) {
        pressedScale
    } else {
        1f
    }
    // 保持 State<Float> 在 graphicsLayer / draw 渲染阶段直读：点击动效全程 0 重组，120Hz 极度丝滑
    val scaleState = animateFloatAsState(
        targetValue = targetScale,
        animationSpec = if (isPressed) {
            LuminaMotion.tweenSpec(65, config)
        } else {
            LuminaMotion.transformSpring(config, dampingFluid = 0.76f, stiffness = 460f)
        },
        label = "lumina_press_scale"
    )
    // 极轻按压光学增亮兜底（关闭缩放动效或触控玻璃按键时仍有细腻反馈，墨水屏跳过）
    val pressGlowState = animateFloatAsState(
        targetValue = if (enabled && isPressed && !config.eInkFastMode) 1f else 0f,
        animationSpec = LuminaMotion.alphaSpec(if (isPressed) 60 else 130, config),
        label = "lumina_press_glow"
    )
    val glowMaxAlpha = if (config.pressScaleEnabled) 0.07f else 0.11f

    this
        .graphicsLayer {
            val s = scaleState.value
            scaleX = s
            scaleY = s
        }
        .drawWithContent {
            drawContent()
            val g = pressGlowState.value
            if (g > 0.005f) {
                drawRect(Color.White.copy(alpha = glowMaxAlpha * g))
            }
        }
        .clickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = null,
            onClick = {
                if (config.hapticsEnabled) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onClick()
            }
        )
}

/**
 * 支持长按的统一按压回弹 + 轻触感修饰符（用于书架封面卡片）。
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.luminaCombinedPressable(
    enabled: Boolean = true,
    pressedScale: Float = 0.97f,
    onClick: () -> Unit,
    onLongClick: () -> Unit
): Modifier = composed {
    val config = LocalLuminaConfig.current
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val targetScale = if (enabled && config.pressScaleEnabled && !LuminaMotion.isMotionDisabled(config) && isPressed) {
        pressedScale
    } else {
        1f
    }
    val scaleState = animateFloatAsState(
        targetValue = targetScale,
        animationSpec = if (isPressed) {
            LuminaMotion.tweenSpec(65, config)
        } else {
            LuminaMotion.transformSpring(config, dampingFluid = 0.76f, stiffness = 460f)
        },
        label = "lumina_combined_press_scale"
    )

    this
        .graphicsLayer {
            val s = scaleState.value
            scaleX = s
            scaleY = s
        }
        .combinedClickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = null,
            onClick = {
                if (config.hapticsEnabled) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onClick()
            },
            onLongClick = {
                if (config.hapticsEnabled) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
                onLongClick()
            }
        )
}

/**
 * 首显错落上浮入场（仅 8dp + fadeIn，透明度绝不使用回弹弹簧；全程 graphicsLayer 0 重组）。
 */
fun Modifier.staggeredEntrance(
    index: Int,
    riseDp: Dp = LuminaMotion.RISE_DP
): Modifier = composed {
    val config = LocalLuminaConfig.current
    val density = LocalDensity.current
    val enabled = config.staggerAnimationEnabled && !LuminaMotion.isMotionDisabled(config)

    var visible by remember { mutableStateOf(!enabled) }
    LaunchedEffect(enabled) {
        if (!enabled) {
            visible = true
            return@LaunchedEffect
        }
        val cappedIndex = index.coerceIn(0, LuminaMotion.STAGGER_LIMIT)
        val delayMs = LuminaMotion.durationMs(cappedIndex * LuminaMotion.STAGGER_MS, config).toLong()
        if (delayMs > 0L) delay(delayMs)
        visible = true
    }

    val alphaState = animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = LuminaMotion.alphaSpec(LuminaMotion.STANDARD_MS, config),
        label = "lumina_stagger_alpha"
    )
    val risePx = with(density) { riseDp.toPx() }
    val offsetYState = animateFloatAsState(
        targetValue = if (visible) 0f else risePx,
        animationSpec = LuminaMotion.transformSpring(config, dampingFluid = 0.80f, stiffness = Spring.StiffnessMediumLow),
        label = "lumina_stagger_rise"
    )

    this.graphicsLayer {
        alpha = alphaState.value
        translationY = offsetYState.value
    }
}
