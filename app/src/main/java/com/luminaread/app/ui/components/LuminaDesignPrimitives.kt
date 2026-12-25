package com.luminaread.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.theme.LocalReaderPalette

/**
 * 专为 `GlassTier.SHEET` / `GlassTier.CARD` / 弹窗内部打造的苹果轻透次级卡片：
 * - 严禁嵌套 `GlassSurface`，杜绝多重模糊套娃与 Backdrop 成环；
 * - 使用半透 `surfaceVariant` 底色 + 0.5dp 顶部微高光渐隐描边；
 * - 圆角自动联动全局 [com.luminaread.app.data.prefs.CornerRadiusStyle]。
 */
@Composable
fun LuminaSubCard(
    modifier: Modifier = Modifier,
    shape: Shape? = null,
    containerColor: Color? = null,
    borderColor: Color? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val cornerDp = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle)
    val resolvedShape = shape ?: remember(cornerDp) { luminaShape(cornerDp) }
    val isGlassStyle = !config.eInkFastMode && config.glassMode != GlassMode.PURE_PAPER

    val resolvedBg = containerColor ?: if (isGlassStyle) {
        palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.42f else 0.54f)
    } else {
        palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.72f else 0.78f)
    }

    val resolvedBorderBrush = remember(borderColor, isGlassStyle, palette.isDark, palette.divider) {
        when {
            borderColor != null -> SolidColor(borderColor)
            !isGlassStyle -> SolidColor(palette.divider.copy(alpha = 0.75f))
            palette.isDark -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.14f),
                0.35f to palette.divider.copy(alpha = 0.48f),
                1f to palette.divider.copy(alpha = 0.28f)
            )
            else -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.78f),
                0.35f to palette.divider.copy(alpha = 0.46f),
                1f to palette.divider.copy(alpha = 0.62f)
            )
        }
    }

    val clickMod = if (onClick != null) {
        Modifier.luminaPressable(pressedScale = 0.985f, onClick = onClick)
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .clip(resolvedShape)
            .background(resolvedBg, resolvedShape)
            .border(0.5.dp, resolvedBorderBrush, resolvedShape)
            .then(clickMod)
            .padding(contentPadding),
        content = content
    )
}

/**
 * 苹果极简风玻璃凹槽输入框（替代生硬 Material 3 `OutlinedTextField`）：
 * - 动态跟随全局圆角风格 [luminaShape]；
 * - 柔和内凹底色，聚焦时平滑亮起 `palette.accent` 细描边；
 * - 统一主文字、占位符与光标色彩，兼顾纯纸面/墨水屏对比度。
 */
@Composable
fun LuminaTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String = "",
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    enabled: Boolean = true,
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    shape: Shape? = null
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val cornerDp = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle).coerceAtMost(14.dp)
    val resolvedShape = shape ?: remember(cornerDp) { luminaShape(cornerDp) }
    val isGlassStyle = !config.eInkFastMode && config.glassMode != GlassMode.PURE_PAPER

    val targetContainer = when {
        !enabled -> palette.surfaceVariant.copy(alpha = 0.30f)
        !isGlassStyle -> if (isFocused) palette.surface else palette.surfaceVariant.copy(alpha = 0.65f)
        isFocused -> if (palette.isDark) palette.background.copy(alpha = 0.62f) else palette.surface.copy(alpha = 0.86f)
        else -> if (palette.isDark) palette.background.copy(alpha = 0.42f) else palette.surfaceVariant.copy(alpha = 0.54f)
    }
    val targetBorder = when {
        !enabled -> palette.divider.copy(alpha = 0.45f)
        isFocused -> palette.accent
        else -> palette.divider.copy(alpha = if (palette.isDark) 0.65f else 0.78f)
    }

    val containerColor by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = LuminaMotion.colorSpec(LuminaMotion.QUICK_MS, config),
        label = "lumina_tf_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = targetBorder,
        animationSpec = LuminaMotion.colorSpec(LuminaMotion.QUICK_MS, config),
        label = "lumina_tf_border"
    )

    val effectiveMinLines = if (singleLine) 1 else minLines.coerceAtLeast(1)
    val effectiveMaxLines = if (singleLine) 1 else maxLines.coerceAtLeast(effectiveMinLines)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = if (isFocused) palette.accent else palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 2.dp)
            )
        }

        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = singleLine,
            minLines = effectiveMinLines,
            maxLines = effectiveMaxLines,
            textStyle = textStyle.copy(
                color = if (enabled) palette.textPrimary else palette.textSecondary
            ),
            cursorBrush = SolidColor(palette.accent),
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            interactionSource = interactionSource,
            decorationBox = { innerTextField ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = if (singleLine) 42.dp else 44.dp)
                        .clip(resolvedShape)
                        .background(containerColor, resolvedShape)
                        .border(
                            width = if (isFocused) 1.15.dp else 0.65.dp,
                            color = borderColor,
                            shape = resolvedShape
                        )
                        .padding(
                            start = if (leadingIcon != null) 10.dp else 12.dp,
                            end = if (trailingIcon != null) 6.dp else 12.dp,
                            top = if (singleLine) 8.dp else 10.dp,
                            bottom = if (singleLine) 8.dp else 10.dp
                        ),
                    verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (leadingIcon != null) {
                        Box(contentAlignment = Alignment.Center) {
                            leadingIcon()
                        }
                    }
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart
                    ) {
                        if (value.isEmpty() && placeholder.isNotEmpty()) {
                            Text(
                                text = placeholder,
                                style = textStyle,
                                color = palette.textSecondary.copy(alpha = 0.72f),
                                maxLines = if (singleLine) 1 else 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        innerTextField()
                    }
                    if (trailingIcon != null) {
                        Box(contentAlignment = Alignment.Center) {
                            trailingIcon()
                        }
                    }
                }
            }
        )
    }
}
