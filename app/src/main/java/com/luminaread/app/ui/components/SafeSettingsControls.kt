package com.luminaread.app.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import com.luminaread.app.data.prefs.ControlSurfaceStyle
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.readableAccentOnGlass
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.luminaread.app.ui.theme.LocalReaderPalette
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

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
 * - 拖拽时仅更新本地 draftValue（零 DataStore 写入、零全树重组）；
 * - 只有明确水平拖动（|dx| > |dy| * 1.35）才会接管手势，竖向滚动完全让给容器滚动；
 * - 禁止点击轨道瞬移，两侧提供 − / + 步进按钮用于精确调节。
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
    val touchSlop = LocalViewConfiguration.current.touchSlop
    var draftValue by remember(value) { mutableFloatStateOf(value.coerceIn(range.start, range.endInclusive)) }
    var isDragging by remember { mutableStateOf(false) }
    var trackWidthPx by remember { mutableIntStateOf(1) }
    val currentPreview by rememberUpdatedState(onValuePreview)
    val currentCommit by rememberUpdatedState(onValueCommit)

    val span = (range.endInclusive - range.start).coerceAtLeast(0.0001f)
    fun snapToStep(raw: Float): Float {
        val clamped = raw.coerceIn(range.start, range.endInclusive)
        if (step <= 0f) return clamped
        val steps = ((clamped - range.start) / step).roundToInt()
        return (range.start + steps * step).coerceIn(range.start, range.endInclusive)
    }

    val fraction = ((draftValue - range.start) / span).coerceIn(0f, 1f)
    val config = LocalLuminaConfig.current
    val showGlaze = !config.eInkFastMode && config.glassMode != GlassMode.PURE_PAPER
    val isLightAccent = palette.accent.luminance() > 0.65f
    val labelAccentColor = remember(palette.accent, palette.isDark, palette.textPrimary) {
        readableAccentOnGlass(palette.accent, palette.isDark, palette.textPrimary)
    }
    val capsuleShape = remember { luminaCapsuleShape() }
    val stepButtonBorderColor = remember(showGlaze, palette.isDark, palette.divider) {
        when {
            !showGlaze -> palette.divider
            palette.isDark -> Color.White.copy(alpha = 0.14f)
            else -> Color(0xFF0F172A).copy(alpha = 0.05f)
        }
    }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
            Text(
                text = formatValue(draftValue),
                style = MaterialTheme.typography.labelLarge,
                color = labelAccentColor,
                fontWeight = if (isDragging) FontWeight.Bold else FontWeight.Medium
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(capsuleShape)
                    .background(palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.72f else 0.78f))
                    .border(0.5.dp, stepButtonBorderColor, capsuleShape)
                    .luminaPressable(pressedScale = 0.88f) {
                        if (!canInteract()) return@luminaPressable
                        val next = snapToStep(draftValue - step)
                        draftValue = next
                        currentPreview?.invoke(next)
                        currentCommit(next)
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.Remove, contentDescription = "减少", tint = palette.textPrimary, modifier = Modifier.size(16.dp))
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(30.dp)
                    .onSizeChanged { trackWidthPx = it.width.coerceAtLeast(1) }
                    .pointerInput(range, step, touchSlop) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var lockedHorizontal = false
                            var totalDx = 0f
                            var totalDy = 0f
                            var lastX = down.position.x
                            val startValue = draftValue

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    if (lockedHorizontal) {
                                        isDragging = false
                                        val finalVal = snapToStep(draftValue)
                                        draftValue = finalVal
                                        currentPreview?.invoke(finalVal)
                                        currentCommit(finalVal)
                                    }
                                    break
                                }
                                val dx = change.position.x - lastX
                                val dy = change.position.y - down.position.y
                                lastX = change.position.x
                                totalDx += dx
                                totalDy = dy

                                if (!lockedHorizontal) {
                                    if (abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx) * 0.85f) {
                                        break
                                    }
                                    if (abs(totalDx) > touchSlop && abs(totalDx) > abs(totalDy) * 1.35f) {
                                        lockedHorizontal = true
                                        isDragging = true
                                    }
                                }

                                if (lockedHorizontal) {
                                    change.consume()
                                    val deltaRatio = totalDx / trackWidthPx.toFloat()
                                    val previewVal = (startValue + deltaRatio * span).coerceIn(range.start, range.endInclusive)
                                    draftValue = previewVal
                                    currentPreview?.invoke(previewVal)
                                }
                            }
                            if (isDragging) isDragging = false
                        }
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(capsuleShape)
                        .background(palette.divider.copy(alpha = 0.7f))
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(5.dp)
                        .clip(capsuleShape)
                        .background(palette.accent)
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
                val accent = palette.accent
                val isDark = palette.isDark
                val surfaceStyle = config.controlSurfaceStyle
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                        .drawWithCache {
                            val haloBrush = Brush.radialGradient(
                                0f to accent.copy(alpha = 0.22f),
                                0.6f to accent.copy(alpha = 0.08f),
                                1f to Color.Transparent,
                                center = Offset.Zero,
                                radius = 1f
                            )
                            val shadowMaxAlpha = if (isDark) 0.28f else 0.16f
                            val softShadowBrush = Brush.radialGradient(
                                0f to Color.Black.copy(alpha = shadowMaxAlpha),
                                0.62f to Color.Black.copy(alpha = shadowMaxAlpha * 0.36f),
                                1f to Color.Transparent,
                                center = Offset.Zero,
                                radius = 1f
                            )
                            val crystalFill = buildLiquidThumbFillBrush(accent, isDark, surfaceStyle)
                            val crystalBorder = buildLiquidThumbBorderBrush(accent, isDark, surfaceStyle)
                            val lightStroke = Stroke(width = 0.9.dp.toPx())
                            val glassRimStroke = Stroke(width = 0.95.dp.toPx())
                            val innerInsetPx = 2.dp.toPx()
                            val shadowOffsetYPx = 1.dp.toPx()

                            onDrawBehind {
                                val rPx = thumbSizeState.value.toPx() / 2f
                                val cx = (size.width * fraction).coerceIn(rPx, (size.width - rPx).coerceAtLeast(rPx))
                                val cy = size.height / 2f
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
                                    val shadowR = rPx * 1.38f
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
                                    glassRimStroke = glassRimStroke,
                                    innerInsetPx = innerInsetPx
                                )
                            }
                        }
                )
            }

            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(capsuleShape)
                    .background(palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.72f else 0.78f))
                    .border(0.5.dp, stepButtonBorderColor, capsuleShape)
                    .luminaPressable(pressedScale = 0.88f) {
                        if (!canInteract()) return@luminaPressable
                        val next = snapToStep(draftValue + step)
                        draftValue = next
                        currentPreview?.invoke(next)
                        currentCommit(next)
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "增加", tint = palette.textPrimary, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/**
 * 苹果级纤细液态玻璃风滑块（替代粗大黑竖线的原生 Material 3 Slider）：
 * - 5dp 纤细圆角轨道（支持可选渐变色轨道如护眼暖光色带）+ 弹簧呼吸白芯圆拇指；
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
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    val clampedValue = value.coerceIn(valueRange.start, valueRange.endInclusive)
    val fraction = ((clampedValue - valueRange.start) / span).coerceIn(0f, 1f)

    var isDragging by remember { mutableStateOf(false) }
    var trackWidthPx by remember { mutableIntStateOf(1) }
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)
    val latestRange by rememberUpdatedState(valueRange)

    val showGlaze = !config.eInkFastMode && config.glassMode != GlassMode.PURE_PAPER
    val isLightAccent = accentColor.luminance() > 0.65f
    val capsuleShape = remember { luminaCapsuleShape() }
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
            .pointerInput(enabled, valueRange) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val r = latestRange
                    val s = (r.endInclusive - r.start).coerceAtLeast(0.0001f)
                    fun emitAtX(x: Float) {
                        val f = (x / trackWidthPx.toFloat()).coerceIn(0f, 1f)
                        latestOnChange((r.start + f * s).coerceIn(r.start, r.endInclusive))
                    }
                    isDragging = true
                    down.consume()
                    emitAtX(down.position.x)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            break
                        }
                        change.consume()
                        emitAtX(change.position.x)
                    }
                    isDragging = false
                    latestOnFinished?.invoke()
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        if (trackGradient != null && trackGradient.size >= 2) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(capsuleShape)
                    .background(Brush.horizontalGradient(trackGradient))
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.5.dp)
                    .clip(capsuleShape)
                    .background(palette.divider.copy(alpha = if (palette.isDark) 0.55f else 0.72f))
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(4.5.dp)
                    .clip(capsuleShape)
                    .background(accentColor.copy(alpha = if (enabled) 0.92f else 0.45f))
            )
        }

        val isDark = palette.isDark
        val surfaceStyle = config.controlSurfaceStyle
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .drawWithCache {
                    val haloBrush = Brush.radialGradient(
                        0f to accentColor.copy(alpha = 0.22f),
                        0.6f to accentColor.copy(alpha = 0.08f),
                        1f to Color.Transparent,
                        center = Offset.Zero,
                        radius = 1f
                    )
                    val shadowMaxAlpha = if (isDark) 0.28f else 0.16f
                    val softShadowBrush = Brush.radialGradient(
                        0f to Color.Black.copy(alpha = shadowMaxAlpha),
                        0.62f to Color.Black.copy(alpha = shadowMaxAlpha * 0.36f),
                        1f to Color.Transparent,
                        center = Offset.Zero,
                        radius = 1f
                    )
                    val crystalFill = buildLiquidThumbFillBrush(accentColor, isDark, surfaceStyle)
                    val crystalBorder = buildLiquidThumbBorderBrush(accentColor, isDark, surfaceStyle)
                    val lightStroke = Stroke(width = 0.9.dp.toPx())
                    val glassRimStroke = Stroke(width = 0.95.dp.toPx())
                    val innerInsetPx = 2.dp.toPx()
                    val shadowOffsetYPx = 1.dp.toPx()

                    onDrawBehind {
                        val rPx = thumbSizeState.value.toPx() / 2f
                        val cx = (size.width * fraction).coerceIn(rPx, (size.width - rPx).coerceAtLeast(rPx))
                        val cy = size.height / 2f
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
                            val shadowR = rPx * 1.38f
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
                            glassRimStroke = glassRimStroke,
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
            0.00f to Color(0xFFF2F8FF).copy(alpha = 0.62f),
            0.46f to Color.White.copy(alpha = 0.24f),
            1.00f to lerp(Color.White, accent, 0.36f).copy(alpha = 0.42f),
            startY = -1f,
            endY = 1f
        )
    } else {
        Brush.verticalGradient(
            0.00f to Color.White.copy(alpha = 0.96f),
            0.46f to Color.White.copy(alpha = 0.62f),
            1.00f to lerp(Color.White, accent, 0.24f).copy(alpha = 0.80f),
            startY = -1f,
            endY = 1f
        )
    }
    ControlSurfaceStyle.TINTED_GLAZE -> Brush.verticalGradient(
        0.00f to lerp(accent, Color.White, if (isDark) 0.48f else 0.44f).copy(alpha = 0.92f),
        0.48f to accent.copy(alpha = 0.80f),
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
            0.52f to Color.White.copy(alpha = 0.18f),
            1.00f to accent.copy(alpha = 0.46f),
            startY = -1f,
            endY = 1f
        )
    } else {
        Brush.verticalGradient(
            0.00f to Color.White.copy(alpha = 0.98f),
            0.48f to Color(0xFF0F172A).copy(alpha = 0.11f),
            1.00f to lerp(Color(0xFF0F172A), accent, 0.35f).copy(alpha = 0.26f),
            startY = -1f,
            endY = 1f
        )
    }
    ControlSurfaceStyle.TINTED_GLAZE -> Brush.verticalGradient(
        0.00f to Color.White.copy(alpha = if (isDark) 0.72f else 0.88f),
        0.52f to lerp(accent, Color.White, 0.30f).copy(alpha = 0.42f),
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
    glassRimStroke: Stroke,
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
                radius = rPx,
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

    // 零离屏 FBO 双流派晶润水滴拇指：用单位圆变换复用预缓存 Brush，120Hz 拖拽 0 堆分配
    val alphaMult = if (enabled) (if (isDragging) 0.94f else 1f) else 0.52f
    withTransform({
        translate(left = cx, top = cy)
        scale(scaleX = rPx, scaleY = rPx, pivot = Offset.Zero)
    }) {
        drawCircle(brush = fillBrush, radius = 1f, center = Offset.Zero, alpha = alphaMult)
    }
    // 细腻折射外轮廓与底缘微光弧
    withTransform({
        translate(left = cx, top = cy)
        scale(scaleX = (rPx - 0.5f).coerceAtLeast(1f), scaleY = (rPx - 0.5f).coerceAtLeast(1f), pivot = Offset.Zero)
    }) {
        drawCircle(
            brush = borderBrush,
            radius = 1f,
            center = Offset.Zero,
            style = Stroke(width = glassRimStroke.width / (rPx - 0.5f).coerceAtLeast(1f)),
            alpha = alphaMult
        )
    }
    // 左上镜面高光星点
    val specR = (rPx * 0.28f).coerceAtLeast(1.3f)
    drawCircle(
        color = Color.White.copy(alpha = (if (isDragging) 0.95f else 0.78f) * alphaMult),
        radius = specR,
        center = Offset(cx - rPx * 0.28f, cy - rPx * 0.30f)
    )
    // 底部极轻强调色内折射聚光（按住放大时微亮）
    if (isDragging) {
        drawCircle(
            color = accent.copy(alpha = if (isDark) 0.36f else 0.22f),
            radius = (rPx * 0.40f).coerceAtLeast(1.6f),
            center = Offset(cx + rPx * 0.14f, cy + rPx * 0.30f)
        )
    }
}
