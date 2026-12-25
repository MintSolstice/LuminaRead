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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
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
 * 全局统一高对比 Apple / 琉璃液态玻璃开关：
 * - 关闭态在浅色纸面与深色/OLED 主题下均有清晰轨道对比度与白玻璃珠圆钮；
 * - 开启态采用透光琉璃渐变轨 + 顶弧亮光 + 0.85dp 菲涅尔内亮边 + 同色微晕；
 * - 遇到雪白等高亮度强调色（lum > 0.72f）自动切换为深墨曜石玻璃珠，杜绝白球撞白轨；
 * - PURE_PAPER 去高光/彩影留清脆实色，eInkFastMode 零阴影零渐变零动画；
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
    val showGlaze = !config.eInkFastMode && config.glassMode != GlassMode.PURE_PAPER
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
            Color.White.copy(alpha = 0.22f)
        } else {
            ReaderThemes.blendColor(palette.surfaceVariant, palette.textPrimary, 0.19f)
        }
    }

    val checkedTrackBrush = remember(palette.accent, showGlaze) {
        if (!showGlaze) {
            SolidColor(palette.accent)
        } else {
            Brush.verticalGradient(
                0f to lerp(palette.accent, Color.White, 0.20f).copy(alpha = 0.82f),
                1f to palette.accent.copy(alpha = 0.92f)
            )
        }
    }

    val topArcSheenBrush = remember(checked, showGlaze) {
        if (!showGlaze) {
            null
        } else {
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (checked) 0.34f else 0.14f),
                0.44f to Color.Transparent,
                1f to Color.Black.copy(alpha = if (checked) 0.05f else 0.03f)
            )
        }
    }

    val trackBorderBrush = remember(checked, palette.accent, palette.textPrimary, palette.isDark, showGlaze, isLightAccent) {
        when {
            !showGlaze -> SolidColor(
                when {
                    checked && isLightAccent -> Color.Black.copy(alpha = 0.24f)
                    checked -> lerp(palette.accent, Color.Black, 0.14f)
                    palette.isDark -> Color.White.copy(alpha = 0.20f)
                    else -> palette.textPrimary.copy(alpha = 0.18f)
                }
            )
            checked -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (isLightAccent) 0.90f else 0.48f),
                1f to if (isLightAccent) Color.Black.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.18f)
            )
            palette.isDark -> SolidColor(Color.White.copy(alpha = 0.18f))
            else -> SolidColor(palette.textPrimary.copy(alpha = 0.14f))
        }
    }

    val useObsidianThumb = checked && isLightAccent
    val thumbBrush = remember(useObsidianThumb, palette.isDark, showGlaze) {
        when {
            !showGlaze -> SolidColor(
                when {
                    useObsidianThumb -> Color(0xFF1C1C1E)
                    palette.isDark -> Color(0xFFF3F4F6)
                    else -> Color.White
                }
            )
            useObsidianThumb -> Brush.verticalGradient(
                0f to Color(0xFF2C2C30),
                1f to Color(0xFF161618)
            )
            else -> Brush.verticalGradient(
                0f to Color.White,
                1f to Color(0xFFECEEF2)
            )
        }
    }
    val thumbSpecularBrush = remember(useObsidianThumb, showGlaze) {
        if (!showGlaze) {
            null
        } else {
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (useObsidianThumb) 0.22f else 0.65f),
                0.5f to Color.Transparent
            )
        }
    }
    val thumbBorderColor = remember(useObsidianThumb, palette.isDark) {
        when {
            useObsidianThumb -> Color.White.copy(alpha = 0.22f)
            palette.isDark -> Color.White.copy(alpha = 0.28f)
            else -> Color.Black.copy(alpha = 0.11f)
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
    // 按压微透光学反馈（120Hz 零重组直读于 graphicsLayer）
    val thumbAlphaState = animateFloatAsState(
        targetValue = if (enabled && isPressed && showGlaze && !isInstant) 0.84f else 1f,
        animationSpec = LuminaMotion.alphaSpec(if (isPressed) 70 else 140, config),
        label = "lumina_switch_thumb_alpha"
    )
    // 平滑彩晕投影高度（animateDpAsState + graphicsLayer 直读，0 重组）
    val trackGlowElevationState = animateDpAsState(
        targetValue = if (showGlaze && checked) 4.dp else 0.dp,
        animationSpec = if (isInstant) snap() else LuminaMotion.spatialSpring(config, dampingFluid = 0.84f, stiffnessBase = 400f),
        label = "lumina_switch_glow_elev"
    )
    val trackGlowColor = palette.accent.copy(alpha = 0.36f)
    val recessedShadowAlpha = if (palette.isDark) 0.28f else 0.14f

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
                .graphicsLayer {
                    val elevPx = trackGlowElevationState.value.toPx()
                    if (elevPx > 0.1f) {
                        shadowElevation = elevPx
                        shape = capsuleShape
                        clip = false
                        ambientShadowColor = trackGlowColor
                        spotShadowColor = trackGlowColor
                    }
                }
                .clip(capsuleShape)
                .background(uncheckedTrack),
            contentAlignment = Alignment.CenterStart
        ) {
            // 开启态透光琉璃渐变轨（graphicsLayer 直读进度，120Hz 零重组淡入淡出）
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = checkedProgressState.value }
                    .background(checkedTrackBrush)
            )
            if (topArcSheenBrush != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(topArcSheenBrush)
                )
            }
            // 轨道顶部 2.dp 微内凹暗影（drawWithCache 零每帧分配）
            if (showGlaze) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val shadowH = 2.dp.toPx()
                            val innerShadowBrush = Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = recessedShadowAlpha),
                                1f to Color.Transparent,
                                startY = 0f,
                                endY = shadowH
                            )
                            onDrawBehind {
                                drawRect(
                                    brush = innerShadowBrush,
                                    topLeft = Offset.Zero,
                                    size = Size(size.width, shadowH)
                                )
                            }
                        }
                )
            }
            // 轨道内亮边
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(0.85.dp, trackBorderBrush, capsuleShape)
            )
            // 玻璃珠圆钮：按压微透 + 顶部偏心径向高光 + 底部反光弧
            Box(
                modifier = Modifier
                    .padding(innerPad)
                    .offset { IntOffset(thumbOffsetState.value.roundToPx(), 0) }
                    .size(width = thumbWidthState.value, height = baseThumbSize)
                    .graphicsLayer {
                        alpha = thumbAlphaState.value
                        if (showGlaze) {
                            shadowElevation = 2.6.dp.toPx()
                            shape = capsuleShape
                            clip = false
                            ambientShadowColor = Color.Black.copy(alpha = 0.24f)
                            spotShadowColor = Color.Black.copy(alpha = 0.30f)
                        }
                    }
                    .clip(capsuleShape)
                    .background(thumbBrush)
                    .then(if (thumbSpecularBrush != null) Modifier.background(thumbSpecularBrush) else Modifier)
                    .then(
                        if (showGlaze) {
                            Modifier.drawWithCache {
                                val radialCenter = Offset(size.width * 0.40f, size.height * 0.24f)
                                val radialRadius = (size.maxDimension * 0.62f).coerceAtLeast(1f)
                                val topRadialBrush = Brush.radialGradient(
                                    0f to Color.White.copy(alpha = if (useObsidianThumb) 0.34f else 0.78f),
                                    0.55f to Color.White.copy(alpha = if (useObsidianThumb) 0.08f else 0.22f),
                                    1f to Color.Transparent,
                                    center = radialCenter,
                                    radius = radialRadius
                                )
                                val arcInset = 1.6.dp.toPx()
                                val arcStroke = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round)
                                val bottomBounceColor = if (useObsidianThumb) {
                                    Color.White.copy(alpha = 0.24f)
                                } else {
                                    Color.White.copy(alpha = 0.85f)
                                }
                                onDrawBehind {
                                    drawRect(brush = topRadialBrush)
                                    val arcW = (size.width - arcInset * 2f).coerceAtLeast(1f)
                                    val arcH = (size.height - arcInset * 2f).coerceAtLeast(1f)
                                    drawArc(
                                        color = bottomBounceColor,
                                        startAngle = 24f,
                                        sweepAngle = 132f,
                                        useCenter = false,
                                        topLeft = Offset(arcInset, arcInset),
                                        size = Size(arcW, arcH),
                                        style = arcStroke
                                    )
                                }
                            }
                        } else {
                            Modifier
                        }
                    )
                    .border(0.6.dp, thumbBorderColor, capsuleShape)
            )
        }
    }
}
