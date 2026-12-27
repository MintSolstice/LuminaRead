package com.luminaread.app.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.MotionStyle
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes

/**
 * 极简克制的苹果风胶囊开关（零多余反光/内凹/彩晕绘制层）：
 * - 纯净双态轨道 + 按压丝滑微拉长圆钮 + 极轻羽化阴影；
 * - 遇到雪白等高亮度强调色（lum > 0.72f）自动切换为深墨圆钮，杜绝白球撞白轨；
 * - 120Hz 零重组位移与透明度切换（State 直读于 layout / graphicsLayer 阶段）。
 */
@Composable
fun LuminaSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val isInstant = config.eInkFastMode || config.motionStyle == MotionStyle.OFF
    val showElevation = !config.eInkFastMode && config.glassMode != GlassMode.PURE_PAPER
    val isLightAccent = palette.accent.luminance() > 0.72f

    val progressSpec = if (isInstant) {
        snap<Float>()
    } else {
        tween<Float>(
            durationMillis = LuminaMotion.durationMs(170, config).coerceAtLeast(1),
            easing = LuminaMotion.StandardEasing
        )
    }
    val checkedProgressState = animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = progressSpec,
        label = "lumina_switch_progress"
    )

    val uncheckedTrack = remember(palette.surfaceVariant, palette.textPrimary, palette.isDark) {
        if (palette.isDark) {
            Color.White.copy(alpha = 0.20f)
        } else {
            ReaderThemes.blendColor(palette.surfaceVariant, palette.textPrimary, 0.16f)
        }
    }

    val trackBorderColor = remember(checked, palette.isDark, isLightAccent) {
        when {
            checked && isLightAccent -> Color(0xFF0F172A).copy(alpha = 0.14f)
            checked -> Color.Transparent
            palette.isDark -> Color.White.copy(alpha = 0.12f)
            else -> Color(0xFF0F172A).copy(alpha = 0.05f)
        }
    }

    val useObsidianThumb = checked && isLightAccent
    val thumbColor = remember(useObsidianThumb, palette.isDark) {
        when {
            useObsidianThumb -> Color(0xFF1C1C1E)
            palette.isDark -> Color(0xFFF4F4F6)
            else -> Color.White
        }
    }

    val trackWidth = 48.dp
    val trackHeight = 28.dp
    val innerPad = 3.dp
    val baseThumbSize = 22.dp
    val density = LocalDensity.current
    val latestChecked by rememberUpdatedState(checked)
    val latestOnCheckedChange by rememberUpdatedState(onCheckedChange)
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(if (checked) 1f else 0f) }
    val activeGesture = enabled && (isPressed || isDragging) && !isInstant
    val pressedThumbWidth = if (activeGesture) 26.dp else baseThumbSize
    val capsuleShape = remember { luminaCapsuleShape() }

    val thumbWidthState = animateDpAsState(
        targetValue = pressedThumbWidth,
        animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.74f, stiffnessBase = 520f),
        label = "lumina_switch_thumb_w"
    )
    val maxTravelDp = (trackWidth - innerPad * 2 - pressedThumbWidth).coerceAtLeast(0.dp)
    val targetOffset = if (isDragging) {
        maxTravelDp * dragFraction.coerceIn(0f, 1f)
    } else if (checked) {
        maxTravelDp
    } else {
        0.dp
    }
    val thumbOffsetState = animateDpAsState(
        targetValue = targetOffset,
        animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.74f, stiffnessBase = 500f),
        label = "lumina_switch_offset"
    )
    val thumbSpecularBrush = remember(useObsidianThumb, activeGesture) {
        if (useObsidianThumb) {
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (activeGesture) 0.24f else 0.14f),
                0.45f to Color.Transparent
            )
        } else {
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (activeGesture) 0.92f else 0.60f),
                0.55f to Color.White.copy(alpha = if (activeGesture) 0.26f else 0.08f),
                1f to Color.Transparent
            )
        }
    }
    val thumbRimColor = remember(useObsidianThumb, activeGesture) {
        when {
            useObsidianThumb -> Color.White.copy(alpha = if (activeGesture) 0.26f else 0.14f)
            activeGesture -> Color.White.copy(alpha = 0.96f)
            else -> Color.White.copy(alpha = 0.65f)
        }
    }
    val effectiveThumbColor = if (showElevation && activeGesture && !useObsidianThumb) {
        thumbColor.copy(alpha = 0.78f)
    } else {
        thumbColor
    }

    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .semantics {
                toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
            }
            .clip(capsuleShape)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                val travelPx = with(density) { (trackWidth - innerPad * 2 - baseThumbSize).toPx().coerceAtLeast(1f) }
                detectHorizontalDragGestures(
                    onDragStart = {
                        isDragging = true
                        dragFraction = if (latestChecked) 1f else 0f
                    },
                    onDragEnd = {
                        val targetState = dragFraction >= 0.5f
                        isDragging = false
                        if (targetState != latestChecked) {
                            if (config.hapticsEnabled) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            latestOnCheckedChange(targetState)
                        }
                    },
                    onDragCancel = {
                        isDragging = false
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        dragFraction = (dragFraction + dragAmount / travelPx).coerceIn(0f, 1f)
                    }
                )
            }
            .clickable(
                enabled = enabled,
                role = Role.Switch,
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    if (config.hapticsEnabled) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    onCheckedChange(!checked)
                }
            )
            .padding(vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(trackWidth)
                .height(trackHeight)
                .clip(capsuleShape)
                .background(uncheckedTrack)
                .then(
                    if (trackBorderColor.alpha > 0f) {
                        Modifier.border(0.5.dp, trackBorderColor, capsuleShape)
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.CenterStart
        ) {
            // 开启态纯净强调色轨道（graphicsLayer 直读进度，支持拖拽实时渐变，120Hz 零重组）
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = if (isDragging) dragFraction.coerceIn(0f, 1f) else checkedProgressState.value
                    }
                    .background(palette.accent)
            )
            // iOS 26 液态晶珠圆钮（按压/拖拽丝滑拉长 + 通透晶光弧面 + 柔羽化影；尺寸与位移全在 layout 阶段读取，0 重组）
            Box(
                modifier = Modifier
                    .padding(innerPad)
                    .offset { IntOffset(thumbOffsetState.value.roundToPx(), 0) }
                    .layout { measurable, _ ->
                        val wPx = thumbWidthState.value.roundToPx().coerceAtLeast(1)
                        val hPx = baseThumbSize.roundToPx().coerceAtLeast(1)
                        val placeable = measurable.measure(Constraints.fixed(wPx, hPx))
                        layout(wPx, hPx) {
                            placeable.placeRelative(0, 0)
                        }
                    }
                    .graphicsLayer {
                        if (showElevation) {
                            shadowElevation = (if (activeGesture) 3.2.dp else 1.8.dp).toPx()
                            shape = capsuleShape
                            clip = false
                            ambientShadowColor = Color.Black.copy(alpha = 0.14f)
                            spotShadowColor = Color.Black.copy(alpha = 0.18f)
                        }
                    }
                    .clip(capsuleShape)
                    .background(effectiveThumbColor, capsuleShape)
                    .then(
                        if (showElevation) {
                            Modifier
                                .background(thumbSpecularBrush, capsuleShape)
                                .border(0.65.dp, thumbRimColor, capsuleShape)
                        } else {
                            Modifier
                        }
                    )
            )
        }
    }
}
