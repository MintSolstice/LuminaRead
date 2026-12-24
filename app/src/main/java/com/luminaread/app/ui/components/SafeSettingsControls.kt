package com.luminaread.app.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.luminaPressable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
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

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
            Text(
                text = formatValue(draftValue),
                style = MaterialTheme.typography.labelLarge,
                color = palette.accent,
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
                    .clip(CircleShape)
                    .background(palette.surfaceVariant.copy(alpha = 0.72f))
                    .border(0.5.dp, palette.divider, CircleShape)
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
                        .clip(CircleShape)
                        .background(palette.divider.copy(alpha = 0.7f))
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(palette.accent)
                )
                val config = LocalLuminaConfig.current
                val thumbSize by animateDpAsState(
                    targetValue = if (isDragging) 21.dp else 16.dp,
                    animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.70f, stiffnessBase = 460f),
                    label = "slider_thumb_size"
                )
                val haloRadius by animateDpAsState(
                    targetValue = if (isDragging) 14.dp else 0.dp,
                    animationSpec = LuminaMotion.spatialSpring(config, dampingFluid = 0.78f, stiffnessBase = 420f),
                    label = "slider_halo_radius"
                )
                Canvas(modifier = Modifier.fillMaxWidth().height(28.dp)) {
                    val cx = (size.width * fraction).coerceIn(thumbSize.toPx() / 2f, size.width - thumbSize.toPx() / 2f)
                    if (haloRadius.toPx() > 0.5f) {
                        drawCircle(
                            color = palette.accent.copy(alpha = 0.22f),
                            radius = haloRadius.toPx(),
                            center = Offset(cx, size.height / 2f)
                        )
                    }
                    drawCircle(
                        color = palette.accent,
                        radius = thumbSize.toPx() / 2f,
                        center = Offset(cx, size.height / 2f)
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.90f),
                        radius = (thumbSize.toPx() / 2f) - 2.dp.toPx(),
                        center = Offset(cx, size.height / 2f)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(palette.surfaceVariant.copy(alpha = 0.72f))
                    .border(0.5.dp, palette.divider, CircleShape)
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

    val thumbSize by animateDpAsState(
        targetValue = if (isDragging) 20.dp else 15.dp,
        animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.72f, stiffnessBase = 480f),
        label = "thin_slider_thumb"
    )
    val haloRadius by animateDpAsState(
        targetValue = if (isDragging) 13.dp else 0.dp,
        animationSpec = LuminaMotion.spatialSpring(config, dampingFluid = 0.78f, stiffnessBase = 440f),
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
                    .clip(CircleShape)
                    .background(androidx.compose.ui.graphics.Brush.horizontalGradient(trackGradient))
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.5.dp)
                    .clip(CircleShape)
                    .background(palette.divider.copy(alpha = if (palette.isDark) 0.55f else 0.72f))
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(4.5.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = if (enabled) 0.92f else 0.45f))
            )
        }

        Canvas(modifier = Modifier.fillMaxWidth().height(28.dp)) {
            val rPx = thumbSize.toPx() / 2f
            val cx = (size.width * fraction).coerceIn(rPx, (size.width - rPx).coerceAtLeast(rPx))
            val cy = size.height / 2f
            if (haloRadius.toPx() > 0.5f) {
                drawCircle(
                    color = accentColor.copy(alpha = 0.22f),
                    radius = haloRadius.toPx(),
                    center = Offset(cx, cy)
                )
            }
            // 柔和外投影圈
            drawCircle(
                color = Color.Black.copy(alpha = if (palette.isDark) 0.32f else 0.14f),
                radius = rPx + 1.dp.toPx(),
                center = Offset(cx, cy + 0.8.dp.toPx())
            )
            drawCircle(
                color = accentColor.copy(alpha = if (enabled) 1f else 0.5f),
                radius = rPx,
                center = Offset(cx, cy)
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.95f),
                radius = (rPx - 2.dp.toPx()).coerceAtLeast(2f),
                center = Offset(cx, cy)
            )
        }
    }
}
