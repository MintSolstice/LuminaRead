package com.luminaread.app.ui.glass

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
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
 * 对齐 dsh-Go (`motion.dart`) 的克制动效预算与曲线体系：
 * - 回弹弹簧（dampingRatio = 0.72f~0.78f）**只允许喂给位移与缩放**，严禁喂给透明度；
 * - 统一受 [ReaderConfig.motionStyle] 与 [ReaderConfig.motionSpeedScale] 控制；
 * - `MotionStyle.OFF` 时全部时长归零，无动画瞬切。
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

    fun durationMs(baseMs: Int, config: ReaderConfig): Int {
        if (config.eInkFastMode || config.motionStyle == MotionStyle.OFF) return 0
        val scale = config.motionSpeedScale.coerceIn(0.6f, 1.4f)
        return (baseMs / scale).roundToInt().coerceAtLeast(0)
    }

    /** 位移 / 缩放用弹性规格（仅限 transform 属性） */
    fun transformSpring(config: ReaderConfig, dampingFluid: Float = 0.75f, stiffness: Float = Spring.StiffnessMediumLow): FiniteAnimationSpec<Float> {
        if (config.eInkFastMode) return snap()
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

    /** 空间位移通用弹性规格（对齐 Apple / DSH Go 流体阻尼，严禁用于 alpha） */
    fun <T> spatialSpring(
        config: ReaderConfig,
        dampingFluid: Float = 0.78f,
        stiffnessBase: Float = 380f
    ): FiniteAnimationSpec<T> {
        if (config.eInkFastMode) return snap()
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
        if (config.eInkFastMode) return snap()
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
}

/**
 * 统一条件展开/收起容器：
 * 位移走弹簧、透明度走标准缓动（严禁弹簧喂给 alpha），完全遵循 motionStyle 与 speedScale。
 */
@Composable
fun LuminaAnimatedExpand(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable AnimatedVisibilityScope.() -> Unit
) {
    val config = LocalLuminaConfig.current
    val expandMs = LuminaMotion.durationMs(240, config)
    val collapseMs = LuminaMotion.durationMs(210, config)
    val fadeInMs = LuminaMotion.durationMs(170, config)
    val fadeOutMs = LuminaMotion.durationMs(130, config)
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = expandVertically(
            animationSpec = if (expandMs <= 0) {
                snap()
            } else {
                LuminaMotion.spatialSpring(config, dampingFluid = 0.88f, stiffnessBase = 420f)
            },
            expandFrom = Alignment.Top
        ) + fadeIn(animationSpec = if (fadeInMs <= 0) snap() else tween(durationMillis = fadeInMs, easing = LuminaMotion.StandardEasing)),
        exit = shrinkVertically(
            animationSpec = if (collapseMs <= 0) {
                snap()
            } else {
                tween(durationMillis = collapseMs, easing = LuminaMotion.StandardEasing)
            },
            shrinkTowards = Alignment.Top
        ) + fadeOut(animationSpec = if (fadeOutMs <= 0) snap() else tween(durationMillis = fadeOutMs, easing = LuminaMotion.StandardEasing)),
        content = content
    )
}

/**
 * 选中瞬态微弹（1.0f -> 1.10f -> 1.0f），仅操作 graphicsLayer scale，零重组开销。
 */
fun Modifier.luminaSelectionPop(selected: Boolean): Modifier = composed {
    val config = LocalLuminaConfig.current
    val scale = remember { Animatable(1f) }
    var wasSelected by remember { mutableStateOf(selected) }

    LaunchedEffect(selected, config.motionStyle) {
        if (selected && !wasSelected && config.motionStyle != MotionStyle.OFF) {
            scale.snapTo(1f)
            scale.animateTo(
                targetValue = 1.10f,
                animationSpec = tween(
                    durationMillis = LuminaMotion.durationMs(95, config).coerceAtLeast(1),
                    easing = LuminaMotion.StandardEasing
                )
            )
            scale.animateTo(
                targetValue = 1f,
                animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.68f, stiffnessBase = 480f)
            )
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

    val targetScale = if (enabled && config.pressScaleEnabled && config.motionStyle != MotionStyle.OFF && isPressed) {
        pressedScale
    } else {
        1f
    }
    // 保持 State<Float> 在 graphicsLayer 渲染阶段直读：点击动效全程 0 重组，120Hz 极度丝滑
    val scaleState = animateFloatAsState(
        targetValue = targetScale,
        animationSpec = if (isPressed) {
            LuminaMotion.tweenSpec(65, config)
        } else {
            LuminaMotion.transformSpring(config, dampingFluid = 0.76f, stiffness = 460f)
        },
        label = "lumina_press_scale"
    )

    this
        .graphicsLayer {
            val s = scaleState.value
            scaleX = s
            scaleY = s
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

    val targetScale = if (enabled && config.pressScaleEnabled && config.motionStyle != MotionStyle.OFF && isPressed) {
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
    val enabled = config.staggerAnimationEnabled && config.motionStyle != MotionStyle.OFF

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
