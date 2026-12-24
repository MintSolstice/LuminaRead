package com.luminaread.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.luminaread.app.data.prefs.MotionStyle
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes

/**
 * 全局统一高对比 Apple / 液态玻璃质感开关：
 * - 关闭态在浅色纸面与深色/OLED 主题下均有清晰轨道对比度与立体纯白圆钮，彻底消除 M3 默认浅紫灰“隐身”问题；
 * - 开启态自动依据强调色亮度反色圆钮（如“雪白”强调色自动配深墨圆钮，杜绝白球撞白轨）；
 * - 120Hz 零重组位移（State<Dp> + layout-phase IntOffset），按压微拉伸弹性手感；
 * - 严格遵守 MotionStyle.OFF / eInkFastMode（自动瞬切）与触感反馈开关。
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
    val colorSpec = if (isInstant) {
        snap<Color>()
    } else {
        tween<Color>(
            durationMillis = LuminaMotion.durationMs(170, config).coerceAtLeast(1),
            easing = LuminaMotion.StandardEasing
        )
    }

    val uncheckedTrack = remember(palette.surfaceVariant, palette.textPrimary, palette.isDark) {
        if (palette.isDark) {
            Color.White.copy(alpha = 0.22f)
        } else {
            ReaderThemes.blendColor(palette.surfaceVariant, palette.textPrimary, 0.19f)
        }
    }
    val trackBorder = remember(checked, palette.accent, palette.textPrimary, palette.isDark) {
        when {
            checked -> if (palette.accent.luminance() > 0.72f) {
                Color.Black.copy(alpha = 0.16f)
            } else {
                Color.White.copy(alpha = 0.22f)
            }
            palette.isDark -> Color.White.copy(alpha = 0.16f)
            else -> palette.textPrimary.copy(alpha = 0.14f)
        }
    }
    val targetThumbColor = remember(checked, palette.accent, palette.isDark) {
        if (checked) {
            if (palette.accent.luminance() > 0.72f) Color(0xFF1C1C1E) else Color.White
        } else {
            if (palette.isDark) Color(0xFFF3F4F6) else Color.White
        }
    }

    val trackColor by animateColorAsState(
        targetValue = if (checked) palette.accent else uncheckedTrack,
        animationSpec = colorSpec,
        label = "lumina_switch_track"
    )
    val thumbColor by animateColorAsState(
        targetValue = targetThumbColor,
        animationSpec = colorSpec,
        label = "lumina_switch_thumb"
    )

    val trackWidth = 48.dp
    val trackHeight = 28.dp
    val innerPad = 3.dp
    val baseThumbSize = 22.dp
    val pressedThumbWidth = if (enabled && isPressed && !isInstant) 25.dp else baseThumbSize

    val thumbWidthState = animateDpAsState(
        targetValue = pressedThumbWidth,
        animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.76f, stiffnessBase = 520f),
        label = "lumina_switch_thumb_w"
    )
    val targetOffset = if (checked) {
        trackWidth - innerPad * 2 - pressedThumbWidth
    } else {
        0.dp
    }
    val thumbOffsetState = animateDpAsState(
        targetValue = targetOffset,
        animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.74f, stiffnessBase = 480f),
        label = "lumina_switch_offset"
    )

    val trackSheenBrush = remember(checked, config.eInkFastMode) {
        if (!config.eInkFastMode) {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (checked) 0.14f else 0.08f),
                    Color.Transparent,
                    Color.Black.copy(alpha = if (checked) 0.06f else 0.04f)
                )
            )
        } else {
            null
        }
    }

    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .semantics {
                toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
            }
            .clip(CircleShape)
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
                .clip(CircleShape)
                .background(trackColor)
                .then(if (trackSheenBrush != null) Modifier.background(trackSheenBrush) else Modifier)
                .border(0.85.dp, trackBorder, CircleShape)
                .padding(innerPad),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(thumbOffsetState.value.roundToPx(), 0) }
                    .size(width = thumbWidthState.value, height = baseThumbSize)
                    .shadow(
                        elevation = if (config.eInkFastMode) 0.dp else 2.2.dp,
                        shape = CircleShape,
                        ambientColor = Color.Black.copy(alpha = 0.24f),
                        spotColor = Color.Black.copy(alpha = 0.30f)
                    )
                    .clip(CircleShape)
                    .background(thumbColor)
                    .border(
                        width = 0.5.dp,
                        color = if (palette.isDark) Color.White.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.10f),
                        shape = CircleShape
                    )
            )
        }
    }
}
