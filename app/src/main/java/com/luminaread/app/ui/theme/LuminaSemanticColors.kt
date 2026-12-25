package com.luminaread.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color

/**
 * Apple 低饱和高对比双轨语义色体系：
 * - 浅色模式：沉稳克制，确保在霜白/暖纸/羊皮卷上满足 WCAG AA 对比度；
 * - 深色模式：清亮柔和不刺眼，确保在夜蓝/炭灰/OLED 纯黑上清晰易读。
 */
@Immutable
data class LuminaSemanticColors(
    val success: Color,
    val warning: Color,
    val danger: Color,
    val info: Color
)

private val LightSemanticColors = LuminaSemanticColors(
    success = Color(0xFF247A4B),
    warning = Color(0xFFB26A00),
    danger = Color(0xFFC63A3A),
    info = Color(0xFF2563A8)
)

private val DarkSemanticColors = LuminaSemanticColors(
    success = Color(0xFF57C785),
    warning = Color(0xFFF2B44F),
    danger = Color(0xFFF27474),
    info = Color(0xFF6BA8F2)
)

fun semanticColorsFor(isDark: Boolean): LuminaSemanticColors =
    if (isDark) DarkSemanticColors else LightSemanticColors

@Composable
fun rememberSemanticColors(
    palette: ReaderThemePalette = LocalReaderPalette.current
): LuminaSemanticColors = remember(palette.isDark) {
    semanticColorsFor(palette.isDark)
}
