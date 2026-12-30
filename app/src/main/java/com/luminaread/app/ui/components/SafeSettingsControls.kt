package com.luminaread.app.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.luminaread.app.data.prefs.ControlSurfaceStyle
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.readableAccentOnGlass
import com.luminaread.app.ui.theme.LocalReaderPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun snapSliderValueToStep(raw: Float, start: Float, end: Float, step: Float): Float {
    val clamped = raw.coerceIn(start, end)
    if (step <= 0f) return clamped
    val steps = ((clamped - start) / step).roundToInt()
    return (start + steps * step).coerceIn(start, end)
}

internal fun computeSliderStepFraction(value: Float, start: Float, end: Float): Float {
    val span = (end - start).coerceAtLeast(0.0001f)
    return ((value.coerceIn(start, end) - start) / span).coerceIn(0f, 1f)
}

internal fun computeSliderThumbCenterX(widthPx: Float, fraction: Float, thumbRadiusPx: Float): Float {
    val safeWidth = widthPx.coerceAtLeast(1f)
    val safeR = thumbRadiusPx.coerceIn(0f, safeWidth * 0.5f)
    val usableSpan = (safeWidth - safeR * 2f).coerceAtLeast(0f)
    return safeR + usableSpan * fraction.coerceIn(0f, 1f)
}

internal fun computeSliderFractionFromTouchX(touchX: Float, widthPx: Float, thumbRadiusPx: Float): Float {
    val safeWidth = widthPx.coerceAtLeast(1f)
    val safeR = thumbRadiusPx.coerceIn(0f, safeWidth * 0.45f)
    val usableSpan = (safeWidth - safeR * 2f).coerceAtLeast(1f)
    return ((touchX - safeR) / usableSpan).coerceIn(0f, 1f)
}

/**
 * 滚动冷却防误触守卫：滚动中以及惯性停止后的 150ms 内拦截点击，避免划动/刹停时误触开关或主题。
 */
@Composable
fun rememberScrollSettledGuard(listState: LazyListState): () -> Boolean {
    var isSettled by remember(listState) { mutableStateOf(true) }
    val scrolling = listState.isScrollInProgress
    LaunchedEffect(scrolling) {
        if (scrolling) {
            isSettled = false
        } else {
            delay(150L)
            isSettled = true
        }
    }
    val currentScrolling by rememberUpdatedState(scrolling)
    val currentSettled by rememberUpdatedState(isSettled)
    return remember { { !currentScrolling && currentSettled } }
}

/**
 * 滚动安全 + 松手落盘 + 精确步进防误触滑条：
 * - 单一稳定 draftValue State 实例 + 非拖拽态 LaunchedEffect 同步，彻底根治第二次拖拽失效的孤儿 State 缺陷；
 * - 只有明确水平拖动（|dx| > |dy| * 1.35）才会接管手势，竖向滚动完全让给容器滚动；
 * - 同层 Canvas 统一绘制圆角轨道、填充轨与圆珠拇指，保证 0%..100% 端点与圆珠圆心严丝合缝；
 * - 两侧提供绝对居中的「− / +」双流派微高光圆形步进钮，支持轻点单步与长按连发微调。
 */
@Composable
fun SafeSettingsSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    formatValue: (Float) -> String,
    canInteract: () -> Boolean = { true },
    onValuePreview: ((Float) -> Unit)? = null,
    onValueCommit: (Float) -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val haptic = LocalHapticFeedback.current

    // 单一稳定 MutableFloatState 实例，绝不用 remember(value) 重建以免 pointerInput 闭包捕获孤儿 State
    var draftValue by remember { mutableFloatStateOf(value.coerceIn(range.start, range.endInclusive)) }
    var isDragging by remember { mutableStateOf(false) }
    var trackWidthPx by remember { mutableIntStateOf(1) }

    val latestRange by rememberUpdatedState(range)
    val latestStep by rememberUpdatedState(step)
    val latestTrackWidthPx by rememberUpdatedState(trackWidthPx)
    val latestCanInteract by rememberUpdatedState(canInteract)
    val latestHapticsEnabled by rememberUpdatedState(config.hapticsEnabled)
    val currentPreview by rememberUpdatedState(onValuePreview)
    val currentCommit by rememberUpdatedState(onValueCommit)

    LaunchedEffect(value, range.start, range.endInclusive, isDragging) {
        if (!isDragging) {
            draftValue = value.coerceIn(range.start, range.endInclusive)
        }
    }

    val fraction = computeSliderStepFraction(draftValue, range.start, range.endInclusive)
    val showGlaze = !config.eInkFastMode && config.glassMode != GlassMode.PURE_PAPER
    val isLightAccent = palette.accent.luminance() > 0.65f
    val labelAccentColor = remember(palette.accent, palette.isDark, palette.textPrimary) {
        readableAccentOnGlass(palette.accent, palette.isDark, palette.textPrimary)
    }
    val labelScaleState = animateFloatAsState(
        targetValue = if (isDragging) 1.07f else 1f,
        animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.76f, stiffnessBase = 520f),
        label = "slider_value_scale"
    )
    val thumbSizeState = animateDpAsState(
        targetValue = if (isDragging) 20.dp else 16.dp,
        animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.72f, stiffnessBase = 460f),
        label = "slider_thumb_size"
    )
    val haloRadiusState = animateDpAsState(
        targetValue = if (isDragging && showGlaze) 15.dp else 0.dp,
        animationSpec = LuminaMotion.spatialSpring(config, dampingFluid = 0.80f, stiffnessBase = 420f),
        label = "slider_halo_radius"
    )

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
            Text(
                text = formatValue(draftValue),
                style = MaterialTheme.typography.labelLarge,
                color = labelAccentColor,
                fontWeight = if (isDragging) FontWeight.Bold else FontWeight.Medium,
                modifier = Modifier.graphicsLayer {
                    val s = labelScaleState.value
                    scaleX = s
                    scaleY = s
                }
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SliderStepButton(
                isIncrement = false,
                contentDescription = "减少",
                accent = palette.accent,
                iconTint = palette.textPrimary,
                surfaceColor = palette.surfaceVariant,
                dividerColor = palette.divider,
                isDark = palette.isDark,
                showGlaze = showGlaze,
                surfaceStyle = config.controlSurfaceStyle,
                hapticsEnabled = config.hapticsEnabled,
                canInteract = canInteract,
                onStep = {
                    val r = latestRange
                    val next = snapSliderValueToStep(draftValue - latestStep, r.start, r.endInclusive, latestStep)
                    if (abs(next - draftValue) > 0.0001f) {
                        draftValue = next
                        currentPreview?.invoke(next)
                        currentCommit(next)
                        true
                    } else {
                        false
                    }
                }
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(30.dp)
                    .onSizeChanged { trackWidthPx = it.width.coerceAtLeast(1) }
                    .pointerInput(touchSlop) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var lockedHorizontal = false
                            var totalDx = 0f
                            var lastX = down.position.x
                            val rAtDown = latestRange
                            val stepAtDown = latestStep
                            val startValue = draftValue.coerceIn(rAtDown.start, rAtDown.endInclusive)
                            var lastTickVal = snapSliderValueToStep(startValue, rAtDown.start, rAtDown.endInclusive, stepAtDown)

                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        if (lockedHorizontal) {
                                            val r = latestRange
                                            val finalVal = snapSliderValueToStep(draftValue, r.start, r.endInclusive, latestStep)
                                            draftValue = finalVal
                                            currentPreview?.invoke(finalVal)
                                            isDragging = false
                                            currentCommit(finalVal)
                                        }
                                        break
                                    }
                                    val dx = change.position.x - lastX
                                    val dy = change.position.y - down.position.y
                                    lastX = change.position.x
                                    totalDx += dx

                                    if (!lockedHorizontal) {
                                        if (abs(dy) > touchSlop && abs(dy) > abs(totalDx) * 0.85f) {
                                            break
                                        }
                                        if (abs(totalDx) > touchSlop && abs(totalDx) > abs(dy) * 1.35f) {
                                            lockedHorizontal = true
                                            isDragging = true
                                        }
                                    }

                                    if (lockedHorizontal) {
                                        change.consume()
                                        val r = latestRange
                                        val span = (r.endInclusive - r.start).coerceAtLeast(0.0001f)
                                        val thumbRPx = 8.dp.toPx()
                                        val usableWidth = (latestTrackWidthPx.toFloat() - thumbRPx * 2f).coerceAtLeast(1f)
                                        val deltaRatio = totalDx / usableWidth
                                        val previewVal = (startValue + deltaRatio * span).coerceIn(r.start, r.endInclusive)
                                        draftValue = previewVal
                                        currentPreview?.invoke(previewVal)
                                        val tickVal = snapSliderValueToStep(previewVal, r.start, r.endInclusive, latestStep)
                                        if (latestStep > 0f && abs(tickVal - lastTickVal) > latestStep * 0.25f) {
                                            lastTickVal = tickVal
                                            if (latestHapticsEnabled) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }
                                    }
                                }
                            } finally {
                                if (isDragging) isDragging = false
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                val accent = palette.accent
                val isDark = palette.isDark
                val trackBgColor = palette.divider.copy(alpha = 0.7f)
                val surfaceStyle = config.controlSurfaceStyle
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(30.dp)
                        .drawWithCache {
                            val trackHPx = 5.dp.toPx()
                            val trackCorner = CornerRadius(trackHPx * 0.5f, trackHPx * 0.5f)
                            val haloBrush = Brush.radialGradient(
                                0f to accent.copy(alpha = 0.22f),
                                0.6f to accent.copy(alpha = 0.08f),
                                1f to Color.Transparent,
                                center = Offset.Zero,
                                radius = 1f
                            )
                            val shadowMaxAlpha = if (isDark) 0.26f else 0.14f
                            val softShadowBrush = Brush.radialGradient(
                                0f to Color.Black.copy(alpha = shadowMaxAlpha),
                                0.62f to Color.Black.copy(alpha = shadowMaxAlpha * 0.34f),
                                1f to Color.Transparent,
                                center = Offset.Zero,
                                radius = 1f
                            )
                            val crystalFill = buildLiquidThumbFillBrush(accent, isDark, surfaceStyle)
                            val crystalBorder = buildLiquidThumbBorderBrush(accent, isDark, surfaceStyle)
                            val lightStroke = Stroke(width = 0.9.dp.toPx())
                            val glassRimStrokeWidth = 0.95.dp.toPx()
                            val innerRingStrokeWidth = 0.65.dp.toPx()
                            val innerInsetPx = 2.dp.toPx()
                            val shadowOffsetYPx = 0.20.dp.toPx()

                            onDrawBehind {
                                val rPx = thumbSizeState.value.toPx() * 0.5f
                                val cx = computeSliderThumbCenterX(size.width, fraction, rPx)
                                val cy = size.height * 0.5f
                                val trackTop = cy - trackHPx * 0.5f
                                drawRoundRect(
                                    color = trackBgColor,
                                    topLeft = Offset(0f, trackTop),
                                    size = Size(size.width, trackHPx),
                                    cornerRadius = trackCorner
                                )
                                if (fraction > 0.001f && cx > 0.5f) {
                                    drawRoundRect(
                                        color = accent,
                                        topLeft = Offset(0f, trackTop),
                                        size = Size(cx.coerceAtMost(size.width), trackHPx),
                                        cornerRadius = trackCorner
                                    )
                                }
                                val haloR = haloRadiusState.value.toPx()
                                if (haloR > 0.5f) {
                                    withTransform({
                                        translate(left = cx, top = cy)
                                        scale(scaleX = haloR, scaleY = haloR, pivot = Offset.Zero)
                                    }) {
                                        drawCircle(brush = haloBrush, radius = 1f, center = Offset.Zero)
                                    }
                                }
                                if (showGlaze) {
                                    val shadowR = rPx * 1.34f
                                    withTransform({
                                        translate(left = cx, top = cy + shadowOffsetYPx)
                                        scale(scaleX = shadowR, scaleY = shadowR, pivot = Offset.Zero)
                                    }) {
                                        drawCircle(brush = softShadowBrush, radius = 1f, center = Offset.Zero)
                                    }
                                }
                                drawLiquidSliderThumb(
                                    cx = cx,
                                    cy = cy,
                                    rPx = rPx,
                                    accent = accent,
                                    isDark = isDark,
                                    isLightAccent = isLightAccent,
                                    showGlaze = showGlaze,
                                    enabled = true,
                                    isDragging = isDragging,
                                    fillBrush = crystalFill,
                                    borderBrush = crystalBorder,
                                    lightStroke = lightStroke,
                                    glassRimStrokeWidth = glassRimStrokeWidth,
                                    innerRingStrokeWidth = innerRingStrokeWidth,
                                    innerInsetPx = innerInsetPx
                                )
                            }
                        }
                )
            }

            SliderStepButton(
                isIncrement = true,
                contentDescription = "增加",
                accent = palette.accent,
                iconTint = palette.textPrimary,
                surfaceColor = palette.surfaceVariant,
                dividerColor = palette.divider,
                isDark = palette.isDark,
                showGlaze = showGlaze,
                surfaceStyle = config.controlSurfaceStyle,
                hapticsEnabled = config.hapticsEnabled,
                canInteract = canInteract,
                onStep = {
                    val r = latestRange
                    val next = snapSliderValueToStep(draftValue + latestStep, r.start, r.endInclusive, latestStep)
                    if (abs(next - draftValue) > 0.0001f) {
                        draftValue = next
                        currentPreview?.invoke(next)
                        currentCommit(next)
                        true
                    } else {
                        false
                    }
                }
            )
        }
    }
}

/**
 * 滑条两侧圆形「− / +」步进钮：
 * - 绝对正圆 `CircleShape`（30dp）+ `Canvas` 像素级数学居中笔画，杜绝矢量图标视口视觉偏心；
 * - 双流派微高光渐变边与按压微缩放反馈，与分段控件及晶润圆珠质感完全统一；
 * - 支持轻点单步与长按 340ms 后 75ms/次连续微调（松手/移出/取消立即停止）。
 */
@Composable
private fun SliderStepButton(
    isIncrement: Boolean,
    contentDescription: String,
    accent: Color,
    iconTint: Color,
    surfaceColor: Color,
    dividerColor: Color,
    isDark: Boolean,
    showGlaze: Boolean,
    surfaceStyle: ControlSurfaceStyle,
    hapticsEnabled: Boolean,
    canInteract: () -> Boolean,
    onStep: () -> Boolean
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val latestCanInteract by rememberUpdatedState(canInteract)
    val latestOnStep by rememberUpdatedState(onStep)
    val latestHapticsEnabled by rememberUpdatedState(hapticsEnabled)
    var isPressed by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (isPressed) 0.88f else 1f,
        animationSpec = LuminaMotion.detentSpring(LocalLuminaConfig.current, dampingFluid = 0.72f, stiffnessBase = 560f),
        label = "slider_step_btn_scale"
    )
    val fillBrush = remember(showGlaze, isDark, surfaceStyle, accent, surfaceColor, isPressed) {
        if (!showGlaze) {
            Brush.verticalGradient(listOf(surfaceColor, surfaceColor))
        } else {
            when (surfaceStyle) {
                ControlSurfaceStyle.FLOATING_WHITE -> if (isDark) {
                    val base = if (isPressed) 0.20f else 0.14f
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = base + 0.06f),
                            Color.White.copy(alpha = base * 0.72f)
                        )
                    )
                } else {
                    val topA = if (isPressed) 0.96f else 0.88f
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = topA),
                            lerp(surfaceColor, Color.White, 0.45f).copy(alpha = 0.72f)
                        )
                    )
                }
                ControlSurfaceStyle.TINTED_GLAZE -> {
                    val tintA = if (isDark) (if (isPressed) 0.28f else 0.18f) else (if (isPressed) 0.20f else 0.12f)
                    Brush.verticalGradient(
                        listOf(
                            lerp(accent, Color.White, 0.32f).copy(alpha = tintA + 0.06f),
                            accent.copy(alpha = tintA * 0.82f)
                        )
                    )
                }
            }
        }
    }
    val borderBrush = remember(showGlaze, isDark, surfaceStyle, accent, dividerColor) {
        if (!showGlaze) {
            Brush.verticalGradient(listOf(dividerColor, dividerColor))
        } else {
            when (surfaceStyle) {
                ControlSurfaceStyle.FLOATING_WHITE -> if (isDark) {
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.28f),
                            Color.White.copy(alpha = 0.08f)
                        )
                    )
                } else {
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.92f),
                            Color(0xFF0F172A).copy(alpha = 0.12f)
                        )
                    )
                }
                ControlSurfaceStyle.TINTED_GLAZE -> Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = if (isDark) 0.40f else 0.72f),
                        accent.copy(alpha = if (isDark) 0.38f else 0.26f)
                    )
                )
            }
        }
    }

    Box(
        modifier = Modifier
            .size(30.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .background(fillBrush, CircleShape)
            .border(0.65.dp, borderBrush, CircleShape)
            .semantics {
                role = Role.Button
                this.contentDescription = contentDescription
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = true)
                    if (!latestCanInteract()) {
                        waitForUpOrCancellation()
                        return@awaitEachGesture
                    }
                    isPressed = true
                    var repeated = false
                    val repeatJob = scope.launch {
                        delay(340L)
                        while (isActive) {
                            val changed = latestOnStep()
                            repeated = true
                            if (changed && latestHapticsEnabled) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            if (!changed) break
                            delay(75L)
                        }
                    }
                    val up = waitForUpOrCancellation()
                    repeatJob.cancel()
                    isPressed = false
                    if (up != null && !repeated) {
                        val changed = latestOnStep()
                        if (changed && latestHapticsEnabled) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(11.dp)) {
            val strokePx = 1.65.dp.toPx()
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f
            drawLine(
                color = iconTint,
                start = Offset(0f, cy),
                end = Offset(size.width, cy),
                strokeWidth = strokePx,
                cap = StrokeCap.Round
            )
            if (isIncrement) {
                drawLine(
                    color = iconTint,
                    start = Offset(cx, 0f),
                    end = Offset(cx, size.height),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

/**
 * 苹果级纤细液态玻璃风滑块（替代粗大黑竖线的原生 Material 3 Slider）：
 * - 5dp 纤细圆角轨道（支持可选渐变色轨道如护眼暖光色带）+ 弹簧呼吸晶润圆珠；
 * - 同层 Canvas 统一绘制轨道与圆珠，保证端点与圆珠圆心严格对齐；
 * - 支持轻触轨道直接定位与 120Hz 顺滑跟手拖拽，提供 `onValueChangeFinished` 回调便于延迟提交/隐藏预览泡。
 */
@Composable
fun LuminaThinSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    enabled: Boolean = true,
    accentColor: Color = LocalReaderPalette.current.accent,
    trackGradient: List<Color>? = null,
    onValueChangeFinished: (() -> Unit)? = null
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val fraction = computeSliderStepFraction(value, valueRange.start, valueRange.endInclusive)

    var isDragging by remember { mutableStateOf(false) }
    var trackWidthPx by remember { mutableIntStateOf(1) }
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)
    val latestRange by rememberUpdatedState(valueRange)
    val latestTrackWidthPx by rememberUpdatedState(trackWidthPx)

    val showGlaze = !config.eInkFastMode && config.glassMode != GlassMode.PURE_PAPER
    val isLightAccent = accentColor.luminance() > 0.65f
    val thumbSizeState = animateDpAsState(
        targetValue = if (isDragging) 20.dp else 15.dp,
        animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.72f, stiffnessBase = 480f),
        label = "thin_slider_thumb"
    )
    val haloRadiusState = animateDpAsState(
        targetValue = if (isDragging && showGlaze) 14.dp else 0.dp,
        animationSpec = LuminaMotion.spatialSpring(config, dampingFluid = 0.80f, stiffnessBase = 440f),
        label = "thin_slider_halo"
    )

    Box(
        modifier = modifier
            .height(30.dp)
            .onSizeChanged { trackWidthPx = it.width.coerceAtLeast(1) }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    fun emitAtX(x: Float) {
                        val r = latestRange
                        val s = (r.endInclusive - r.start).coerceAtLeast(0.0001f)
                        val thumbRPx = 7.5.dp.toPx()
                        val f = computeSliderFractionFromTouchX(x, latestTrackWidthPx.toFloat(), thumbRPx)
                        latestOnChange((r.start + f * s).coerceIn(r.start, r.endInclusive))
                    }
                    isDragging = true
                    down.consume()
                    emitAtX(down.position.x)
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                break
                            }
                            change.consume()
                            emitAtX(change.position.x)
                        }
                    } finally {
                        isDragging = false
                        latestOnFinished?.invoke()
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val isDark = palette.isDark
        val surfaceStyle = config.controlSurfaceStyle
        val trackBgColor = palette.divider.copy(alpha = if (isDark) 0.55f else 0.72f)
        val activeTrackColor = accentColor.copy(alpha = if (enabled) 0.92f else 0.45f)
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .drawWithCache {
                    val trackHPx = if (trackGradient != null && trackGradient.size >= 2) 5.dp.toPx() else 4.5.dp.toPx()
                    val trackCorner = CornerRadius(trackHPx * 0.5f, trackHPx * 0.5f)
                    val gradientBrush = if (trackGradient != null && trackGradient.size >= 2) {
                        Brush.horizontalGradient(trackGradient)
                    } else {
                        null
                    }
                    val haloBrush = Brush.radialGradient(
                        0f to accentColor.copy(alpha = 0.22f),
                        0.6f to accentColor.copy(alpha = 0.08f),
                        1f to Color.Transparent,
                        center = Offset.Zero,
                        radius = 1f
                    )
                    val shadowMaxAlpha = if (isDark) 0.26f else 0.14f
                    val softShadowBrush = Brush.radialGradient(
                        0f to Color.Black.copy(alpha = shadowMaxAlpha),
                        0.62f to Color.Black.copy(alpha = shadowMaxAlpha * 0.34f),
                        1f to Color.Transparent,
                        center = Offset.Zero,
                        radius = 1f
                    )
                    val crystalFill = buildLiquidThumbFillBrush(accentColor, isDark, surfaceStyle)
                    val crystalBorder = buildLiquidThumbBorderBrush(accentColor, isDark, surfaceStyle)
                    val lightStroke = Stroke(width = 0.9.dp.toPx())
                    val glassRimStrokeWidth = 0.95.dp.toPx()
                    val innerRingStrokeWidth = 0.65.dp.toPx()
                    val innerInsetPx = 2.dp.toPx()
                    val shadowOffsetYPx = 0.20.dp.toPx()

                    onDrawBehind {
                        val rPx = thumbSizeState.value.toPx() * 0.5f
                        val cx = computeSliderThumbCenterX(size.width, fraction, rPx)
                        val cy = size.height * 0.5f
                        val trackTop = cy - trackHPx * 0.5f
                        if (gradientBrush != null) {
                            drawRoundRect(
                                brush = gradientBrush,
                                topLeft = Offset(0f, trackTop),
                                size = Size(size.width, trackHPx),
                                cornerRadius = trackCorner
                            )
                        } else {
                            drawRoundRect(
                                color = trackBgColor,
                                topLeft = Offset(0f, trackTop),
                                size = Size(size.width, trackHPx),
                                cornerRadius = trackCorner
                            )
                            if (fraction > 0.001f && cx > 0.5f) {
                                drawRoundRect(
                                    color = activeTrackColor,
                                    topLeft = Offset(0f, trackTop),
                                    size = Size(cx.coerceAtMost(size.width), trackHPx),
                                    cornerRadius = trackCorner
                                )
                            }
                        }
                        val haloR = haloRadiusState.value.toPx()
                        if (haloR > 0.5f && enabled) {
                            withTransform({
                                translate(left = cx, top = cy)
                                scale(scaleX = haloR, scaleY = haloR, pivot = Offset.Zero)
                            }) {
                                drawCircle(brush = haloBrush, radius = 1f, center = Offset.Zero)
                            }
                        }
                        if (showGlaze && enabled) {
                            val shadowR = rPx * 1.34f
                            withTransform({
                                translate(left = cx, top = cy + shadowOffsetYPx)
                                scale(scaleX = shadowR, scaleY = shadowR, pivot = Offset.Zero)
                            }) {
                                drawCircle(brush = softShadowBrush, radius = 1f, center = Offset.Zero)
                            }
                        }
                        drawLiquidSliderThumb(
                            cx = cx,
                            cy = cy,
                            rPx = rPx,
                            accent = accentColor,
                            isDark = isDark,
                            isLightAccent = isLightAccent,
                            showGlaze = showGlaze,
                            enabled = enabled,
                            isDragging = isDragging,
                            fillBrush = crystalFill,
                            borderBrush = crystalBorder,
                            lightStroke = lightStroke,
                            glassRimStrokeWidth = glassRimStrokeWidth,
                            innerRingStrokeWidth = innerRingStrokeWidth,
                            innerInsetPx = innerInsetPx
                        )
                    }
                }
        )
    }
}

private fun buildLiquidThumbFillBrush(
    accent: Color,
    isDark: Boolean,
    style: ControlSurfaceStyle
): Brush = when (style) {
    ControlSurfaceStyle.FLOATING_WHITE -> if (isDark) {
        Brush.verticalGradient(
            0.00f to Color(0xFFF2F8FF).copy(alpha = 0.66f),
            0.48f to Color.White.copy(alpha = 0.28f),
            1.00f to lerp(Color.White, accent, 0.34f).copy(alpha = 0.44f),
            startY = -1f,
            endY = 1f
        )
    } else {
        Brush.verticalGradient(
            0.00f to Color.White.copy(alpha = 0.96f),
            0.48f to Color.White.copy(alpha = 0.72f),
            1.00f to lerp(Color.White, accent, 0.20f).copy(alpha = 0.84f),
            startY = -1f,
            endY = 1f
        )
    }
    ControlSurfaceStyle.TINTED_GLAZE -> Brush.verticalGradient(
        0.00f to lerp(accent, Color.White, if (isDark) 0.48f else 0.44f).copy(alpha = 0.92f),
        0.48f to accent.copy(alpha = 0.82f),
        1.00f to lerp(accent, Color.White, 0.14f).copy(alpha = 0.94f),
        startY = -1f,
        endY = 1f
    )
}

private fun buildLiquidThumbBorderBrush(
    accent: Color,
    isDark: Boolean,
    style: ControlSurfaceStyle
): Brush = when (style) {
    ControlSurfaceStyle.FLOATING_WHITE -> if (isDark) {
        Brush.verticalGradient(
            0.00f to Color(0xFFEAF4FF).copy(alpha = 0.72f),
            0.50f to Color.White.copy(alpha = 0.34f),
            1.00f to accent.copy(alpha = 0.54f),
            startY = -1f,
            endY = 1f
        )
    } else {
        // 浅色白底全 360° 清晰均匀柔环（避免顶部纯白融进背景导致圆珠视觉下沉偏心）
        Brush.verticalGradient(
            0.00f to lerp(Color(0xFF0F172A), accent, 0.35f).copy(alpha = 0.22f),
            0.50f to lerp(Color(0xFF0F172A), accent, 0.42f).copy(alpha = 0.24f),
            1.00f to lerp(Color(0xFF0F172A), accent, 0.38f).copy(alpha = 0.28f),
            startY = -1f,
            endY = 1f
        )
    }
    ControlSurfaceStyle.TINTED_GLAZE -> Brush.verticalGradient(
        0.00f to Color.White.copy(alpha = if (isDark) 0.72f else 0.88f),
        0.50f to lerp(accent, Color.White, 0.30f).copy(alpha = 0.42f),
        1.00f to accent.copy(alpha = 0.60f),
        startY = -1f,
        endY = 1f
    )
}

private fun DrawScope.drawLiquidSliderThumb(
    cx: Float,
    cy: Float,
    rPx: Float,
    accent: Color,
    isDark: Boolean,
    isLightAccent: Boolean,
    showGlaze: Boolean,
    enabled: Boolean,
    isDragging: Boolean,
    fillBrush: Brush,
    borderBrush: Brush,
    lightStroke: Stroke,
    glassRimStrokeWidth: Float,
    innerRingStrokeWidth: Float,
    innerInsetPx: Float
) {
    if (!showGlaze || isLightAccent) {
        drawCircle(
            color = accent.copy(alpha = if (enabled) 1f else 0.50f),
            radius = rPx,
            center = Offset(cx, cy)
        )
        if (isLightAccent) {
            drawCircle(
                color = Color(0xFF18181B).copy(alpha = (if (isDark) 0.42f else 0.48f) * (if (enabled) 1f else 0.55f)),
                radius = (rPx - lightStroke.width * 0.5f).coerceAtLeast(1f),
                center = Offset(cx, cy),
                style = lightStroke
            )
        }
        drawCircle(
            color = (if (isLightAccent) Color(0xFF27272A) else Color.White).copy(alpha = if (enabled) 1f else 0.55f),
            radius = (rPx - innerInsetPx).coerceAtLeast(2f),
            center = Offset(cx, cy)
        )
        return
    }

    // 零离屏 FBO 双流派晶润水滴拇指：严格以 (cx, cy) 同心绘制 + 对称内环，小尺寸下视觉圆心零偏移
    val alphaMult = if (enabled) (if (isDragging) 0.96f else 1f) else 0.52f
    withTransform({
        translate(left = cx, top = cy)
        scale(scaleX = rPx, scaleY = rPx, pivot = Offset.Zero)
    }) {
        drawCircle(brush = fillBrush, radius = 1f, center = Offset.Zero, alpha = alphaMult)
    }
    // 精确半描边宽内缩外轮廓，确保圆心与轨道、阴影完全重合
    val rimR = (rPx - glassRimStrokeWidth * 0.5f).coerceAtLeast(1f)
    withTransform({
        translate(left = cx, top = cy)
        scale(scaleX = rimR, scaleY = rimR, pivot = Offset.Zero)
    }) {
        drawCircle(
            brush = borderBrush,
            radius = 1f,
            center = Offset.Zero,
            style = Stroke(width = glassRimStrokeWidth / rimR),
            alpha = alphaMult
        )
    }
    // 极轻对称同心晶面内环（稳住视觉重心，严格以 (cx, cy) 同心绘制，彻底去除左上偏移白点）
    val innerRingR = (rimR - 1.35.dp.toPx()).coerceAtLeast(1f)
    drawCircle(
        color = Color.White.copy(alpha = (if (isDark) 0.28f else 0.62f) * alphaMult),
        radius = innerRingR,
        center = Offset(cx, cy),
        style = Stroke(width = innerRingStrokeWidth)
    )
    // 严格居中强调色凝珠核（静息轻盈定心，拖动时略微放大增强精准对齐反馈）
    val coreR = (rPx * (if (isDragging) 0.34f else 0.22f)).coerceAtLeast(1.4f)
    drawCircle(
        color = accent.copy(alpha = (if (isDark) (if (isDragging) 0.46f else 0.32f) else (if (isDragging) 0.36f else 0.24f)) * alphaMult),
        radius = coreR,
        center = Offset(cx, cy)
    )
}
