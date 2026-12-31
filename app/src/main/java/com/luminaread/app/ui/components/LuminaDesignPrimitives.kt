package com.luminaread.app.ui.components

import android.os.SystemClock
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
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.GlassPresetProfiles
import com.luminaread.app.ui.glass.ControlTrackStyle
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.glass.luminaTierShape
import com.luminaread.app.ui.glass.resolveControlTrackStyle
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes

/**
 * 专为 `GlassTier.SHEET` / `GlassTier.CARD` / 弹窗内部打造的苹果轻透次级卡片：
 * - 严禁嵌套 `GlassSurface`，杜绝多重模糊套娃与 Backdrop 成环；
 * - 支持 [selected] 柔和选中态：淡雅强调色微底 + 细腻半透微边，彻底告别生硬纯黑线框；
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
    selected: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val cornerDp = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle)
    val resolvedShape = shape ?: remember(cornerDp) { luminaShape(cornerDp) }
    val isGlassStyle = !config.eInkFastMode && config.glassMode != GlassMode.PURE_PAPER
    val activePresetId = remember(config.glassMode, config.activeGlassPresetId, config.glassOpacity) {
        GlassPresetProfiles.resolveActivePresetId(config)
    }
    val isCrystalPreset = isGlassStyle && activePresetId == GlassPresetProfiles.PRESET_CRYSTAL
    val isLitePreset = isGlassStyle && activePresetId == GlassPresetProfiles.PRESET_LITE

    val resolvedBg = containerColor ?: when {
        selected -> palette.accent.copy(alpha = if (palette.isDark) 0.14f else 0.075f)
        isCrystalPreset -> if (palette.isDark) Color.White.copy(alpha = 0.075f) else Color.White.copy(alpha = 0.44f)
        isLitePreset -> if (palette.isDark) Color.White.copy(alpha = 0.09f) else Color.White.copy(alpha = 0.62f)
        isGlassStyle -> palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.44f else 0.56f)
        palette.isDark -> androidx.compose.ui.graphics.lerp(palette.surface, Color.White, 0.045f)
        else -> androidx.compose.ui.graphics.lerp(palette.surface, Color(0xFF2B2620), 0.032f)
    }

    val resolvedBorderBrush = remember(borderColor, selected, isGlassStyle, isCrystalPreset, isLitePreset, palette.isDark, palette.divider, palette.accent) {
        when {
            borderColor != null -> SolidColor(borderColor)
            selected -> SolidColor(palette.accent.copy(alpha = if (palette.isDark) 0.34f else 0.24f))
            !isGlassStyle -> SolidColor(
                if (palette.isDark) Color.White.copy(alpha = 0.085f)
                else Color(0xFF2B2620).copy(alpha = 0.08f)
            )
            isCrystalPreset && palette.isDark -> Brush.verticalGradient(
                0f to Color(0xFFEAF2FF).copy(alpha = 0.22f),
                0.45f to Color.White.copy(alpha = 0.09f),
                1f to Color.White.copy(alpha = 0.05f)
            )
            isCrystalPreset -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.90f),
                0.45f to Color.White.copy(alpha = 0.40f),
                1f to Color(0xFF0F172A).copy(alpha = 0.08f)
            )
            isLitePreset && palette.isDark -> Brush.verticalGradient(
                0f to Color(0xFFEAF2FF).copy(alpha = 0.18f),
                0.45f to Color.White.copy(alpha = 0.08f),
                1f to Color.White.copy(alpha = 0.045f)
            )
            isLitePreset -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.88f),
                0.45f to Color.White.copy(alpha = 0.36f),
                1f to Color(0xFF0F172A).copy(alpha = 0.065f)
            )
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
            .border(if (selected) 0.85.dp else 0.5.dp, resolvedBorderBrush, resolvedShape)
            .then(clickMod)
            .padding(contentPadding),
        content = content
    )
}

/**
 * 苹果圆润细进度条（彻底消灭 Material 3 `LinearProgressIndicator` 末端蚂蚁黑点与断层缺口，
 * 且在绘制阶段直接读取 [progress] 实现 120Hz 零重组更新）。
 */
@Composable
fun LuminaProgressBar(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = LocalReaderPalette.current.accent,
    trackColor: Color = LocalReaderPalette.current.divider.copy(alpha = 0.55f)
) {
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 4.dp)
            .clip(CircleShape)
            .drawBehind {
                drawRect(color = trackColor)
                val fraction = progress().coerceIn(0f, 1f)
                if (fraction > 0.001f && size.width > 0f && size.height > 0f) {
                    val barWidth = (size.width * fraction).coerceAtLeast(size.height.coerceAtMost(size.width))
                    drawRoundRect(
                        color = color,
                        size = Size(barWidth, size.height),
                        cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
                    )
                }
            }
    )
}

/**
 * Apple 级主操作胶囊按钮：
 * - 自动按 [containerColor] 计算 WCAG 高对比文字色（`ReaderThemes.contrastTextOn`）；
 * - 禁用态清晰低对比不隐身，按下接入 [luminaPressable] 绝无直角灰方框。
 */
@Composable
fun LuminaPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = LocalReaderPalette.current.accent,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
    content: @Composable RowScope.() -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val shape = remember(config.cornerRadiusStyle) {
        luminaTierShape(GlassTier.PILL, config.cornerRadiusStyle)
    }
    val isGlassStyle = !config.eInkFastMode && config.glassMode != GlassMode.PURE_PAPER

    val bgColor = if (enabled) {
        containerColor
    } else {
        if (palette.isDark) Color.White.copy(alpha = 0.09f) else Color(0xFF0F172A).copy(alpha = 0.08f)
    }
    val fgColor = if (enabled) {
        ReaderThemes.contrastTextOn(containerColor)
    } else {
        palette.textSecondary.copy(alpha = 0.52f)
    }
    val borderBrush = remember(enabled, isGlassStyle, palette.isDark, palette.divider) {
        when {
            !enabled -> SolidColor(palette.divider.copy(alpha = 0.35f))
            !isGlassStyle -> SolidColor(Color.Transparent)
            else -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (palette.isDark) 0.16f else 0.20f),
                0.4f to Color.Transparent,
                1f to Color.Black.copy(alpha = 0.06f)
            )
        }
    }

    Row(
        modifier = modifier
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(bgColor, shape)
            .border(0.5.dp, borderBrush, shape)
            .luminaPressable(enabled = enabled, pressedScale = 0.96f, onClick = onClick)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides fgColor) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, color = fgColor)) {
                content()
            }
        }
    }
}

/**
 * Apple 级次级柔底胶囊按钮：
 * - 统一浅灰/深炭柔底胶囊 + 清晰高对比主字色；
 * - 禁用态使用 `textSecondary.copy(alpha = 0.45f)` 彻底杜绝灰底白字隐身；
 * - 按下接入 [luminaPressable] 绝无直角灰方框。
 */
@Composable
fun LuminaSecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
    content: @Composable RowScope.() -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val shape = remember(config.cornerRadiusStyle) {
        luminaTierShape(GlassTier.PILL, config.cornerRadiusStyle)
    }

    val trackStyle = remember(
        enabled,
        config.glassMode,
        config.activeGlassPresetId,
        config.glassOpacity,
        config.eInkFastMode,
        palette.isDark,
        palette.surface,
        palette.surfaceVariant,
        palette.divider
    ) {
        if (!enabled) {
            ControlTrackStyle(
                containerBrush = SolidColor(if (palette.isDark) Color.White.copy(alpha = 0.05f) else Color(0xFF0F172A).copy(alpha = 0.045f)),
                borderBrush = SolidColor(palette.divider.copy(alpha = 0.28f)),
                borderWidth = 0.5.dp
            )
        } else {
            resolveControlTrackStyle(
                config = config,
                isDark = palette.isDark,
                surfaceColor = palette.surface,
                surfaceVariantColor = palette.surfaceVariant,
                dividerColor = palette.divider
            )
        }
    }
    val fgColor = if (enabled) palette.textPrimary else palette.textSecondary.copy(alpha = 0.45f)

    Row(
        modifier = modifier
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(trackStyle.containerBrush, shape)
            .border(trackStyle.borderWidth, trackStyle.borderBrush, shape)
            .luminaPressable(enabled = enabled, pressedScale = 0.96f, onClick = onClick)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides fgColor) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium, color = fgColor)) {
                content()
            }
        }
    }
}

/**
 * 纯函数策略：判定 [LuminaTextField] 在收到外部重组 `externalValue` 时是否应覆写当前本地编辑态。
 * 彻底根治绑定异步 DataStore Flow 时因落盘延迟回流旧快照导致的「每打一字光标前跳/吞字」问题。
 */
internal object LuminaTextFieldSyncPolicy {
    const val STALE_ECHO_WINDOW_MS = 450L

    fun shouldAcceptExternalValue(
        externalValue: String,
        localText: String,
        lastObservedExternal: String,
        recentEmittedValues: Collection<String>,
        isFocused: Boolean,
        elapsedSinceLocalEditMs: Long
    ): Boolean {
        if (externalValue == localText) return false
        if (!isFocused) return true
        // 聚焦输入期间，如果外部回流的仍是修改前旧值、刚发出的中间态快照、或仅被外部 .trim() 剥去首尾空白的同一文本，
        // 说明异步写入尚未追平或发生了空白裁剪回弹，禁止倒流覆写光标
        val withinEchoWindow = elapsedSinceLocalEditMs in 0L..STALE_ECHO_WINDOW_MS
        if (withinEchoWindow && (
                externalValue == lastObservedExternal ||
                    externalValue in recentEmittedValues ||
                    externalValue == localText.trim()
                )
        ) {
            return false
        }
        return true
    }
}

/**
 * 苹果极简风玻璃凹槽输入框（替代生硬 Material 3 `OutlinedTextField`）：
 * - 动态跟随全局圆角风格 [luminaShape]；
 * - 内置本地即时 `TextFieldValue` 光标保活与异步回流防护，打字永不跳光标、不打断中文拼音 IME；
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

    val syncTracker = remember {
        object {
            var lastObservedExternal: String = value
            var lastLocalEditUptimeMs: Long = -10_000L
            val recentEmitted = ArrayDeque<String>(12)
        }
    }
    var textFieldValueState by remember {
        mutableStateOf(TextFieldValue(text = value, selection = TextRange(value.length)))
    }

    val nowUptime = SystemClock.uptimeMillis()
    val elapsedSinceEdit = nowUptime - syncTracker.lastLocalEditUptimeMs
    if (value == textFieldValueState.text) {
        syncTracker.lastObservedExternal = value
    } else if (LuminaTextFieldSyncPolicy.shouldAcceptExternalValue(
            externalValue = value,
            localText = textFieldValueState.text,
            lastObservedExternal = syncTracker.lastObservedExternal,
            recentEmittedValues = syncTracker.recentEmitted,
            isFocused = isFocused,
            elapsedSinceLocalEditMs = elapsedSinceEdit
        )
    ) {
        val clampedCursor = textFieldValueState.selection.end.coerceIn(0, value.length)
        val nextSelection = if (isFocused) TextRange(clampedCursor) else TextRange(value.length)
        textFieldValueState = TextFieldValue(text = value, selection = nextSelection)
        syncTracker.lastObservedExternal = value
        syncTracker.recentEmitted.clear()
    }

    val cornerDp = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle).coerceAtMost(14.dp)
    val resolvedShape = shape ?: remember(cornerDp) { luminaShape(cornerDp) }
    val trackStyle = remember(
        enabled,
        isFocused,
        config.glassMode,
        config.activeGlassPresetId,
        config.glassOpacity,
        config.eInkFastMode,
        palette.isDark,
        palette.surface,
        palette.surfaceVariant,
        palette.divider,
        palette.accent
    ) {
        if (!enabled) {
            ControlTrackStyle(
                containerBrush = SolidColor(palette.surfaceVariant.copy(alpha = 0.30f)),
                borderBrush = SolidColor(palette.divider.copy(alpha = 0.45f)),
                borderWidth = 0.6.dp
            )
        } else {
            resolveControlTrackStyle(
                config = config,
                isDark = palette.isDark,
                surfaceColor = palette.surface,
                surfaceVariantColor = palette.surfaceVariant,
                dividerColor = palette.divider,
                focused = isFocused,
                accentColor = palette.accent
            )
        }
    }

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
            value = textFieldValueState,
            onValueChange = { nextTfv ->
                val prevText = textFieldValueState.text
                textFieldValueState = nextTfv
                if (nextTfv.text != prevText) {
                    syncTracker.lastLocalEditUptimeMs = SystemClock.uptimeMillis()
                    if (syncTracker.recentEmitted.size >= 12) {
                        syncTracker.recentEmitted.removeFirst()
                    }
                    syncTracker.recentEmitted.addLast(nextTfv.text)
                    onValueChange(nextTfv.text)
                }
            },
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
                        .background(trackStyle.containerBrush, resolvedShape)
                        .border(
                            width = trackStyle.borderWidth,
                            brush = trackStyle.borderBrush,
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
                        if (textFieldValueState.text.isEmpty() && placeholder.isNotEmpty()) {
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
