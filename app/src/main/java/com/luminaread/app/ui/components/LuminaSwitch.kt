package com.luminaread.app.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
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
    val pressedThumbWidth = if (enabled && isPressed && !isInstant) 25.dp else baseThumbSize
    val capsuleShape = remember { luminaCapsuleShape() }

    val thumbWidthState = animateDpAsState(
        targetValue = pressedThumbWidth,
        animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.78f, stiffnessBase = 520f),
        label = "lumina_switch_thumb_w"
    )
    val targetOffset = if (checked) {
        trackWidth - innerPad * 2 - pressedThumbWidth
    } else {
        0.dp
    }
    val thumbOffsetState = animateDpAsState(
        targetValue = targetOffset,
        animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.76f, stiffnessBase = 480f),
        label = "lumina_switch_offset"
    )

    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .semantics {
                toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
            }
            .clip(capsuleShape)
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
            // 开启态纯净强调色轨道（graphicsLayer 直读进度，120Hz 零重组淡入淡出）
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = checkedProgressState.value }
                    .background(palette.accent)
            )
            // 纯净胶囊圆钮（按压丝滑微拉长 + 极轻柔羽化阴影）
            Box(
                modifier = Modifier
                    .padding(innerPad)
                    .offset { IntOffset(thumbOffsetState.value.roundToPx(), 0) }
                    .size(width = thumbWidthState.value, height = baseThumbSize)
                    .graphicsLayer {
                        if (showElevation) {
                            shadowElevation = 1.8.dp.toPx()
                            shape = capsuleShape
                            clip = false
                            ambientShadowColor = Color.Black.copy(alpha = 0.14f)
                            spotShadowColor = Color.Black.copy(alpha = 0.18f)
                        }
                    }
                    .clip(capsuleShape)
                    .background(thumbColor)
            )
        }
    }
}
