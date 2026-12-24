package com.luminaread.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.luminaread.app.data.prefs.ReaderConfig
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

@Immutable
data class AccentPreset(
    val id: String,
    val name: String,
    val hex: String,
    val color: Color? // null = 跟随主题默认
)

@Immutable
data class ReaderThemePalette(
    val id: String,
    val name: String,
    val description: String,
    val background: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val divider: Color,
    val isDark: Boolean,
    val accentGlowColor: Color = accent,
    val secondaryGlowColor: Color = accent
)

object ReaderThemes {
    const val CUSTOM_THEME_ID = "custom"
    const val THEME_DEFAULT_ACCENT_ID = "theme_default"

    /**
     * 13 项精选全局强调色：跟随主题 + 12 套东方与现代低饱和配色。
     */
    val AccentPresets: List<AccentPreset> = listOf(
        AccentPreset(THEME_DEFAULT_ACCENT_ID, "跟随主题", "", null),
        AccentPreset("pure_black", "墨黑", "#1C1C1E", Color(0xFF1C1C1E)),
        AccentPreset("pure_white", "雪白", "#F5F5F7", Color(0xFFF5F5F7)),
        AccentPreset("graphite", "石墨灰", "#5A5E66", Color(0xFF5A5E66)),
        AccentPreset("songyan", "松烟青", "#3E6B5E", Color(0xFF3E6B5E)),
        AccentPreset("wulan", "雾岚蓝", "#4B67B4", Color(0xFF4B67B4)),
        AccentPreset("amber", "琥珀茶", "#9A6332", Color(0xFF9A6332)),
        AccentPreset("sakura", "樱绯粉", "#B85A72", Color(0xFFB85A72)),
        AccentPreset("dusk", "暮烟紫", "#6E5A9E", Color(0xFF6E5A9E)),
        AccentPreset("moss", "青苔绿", "#4E7A44", Color(0xFF4E7A44)),
        AccentPreset("vermilion", "朱砂红", "#B34B3E", Color(0xFFB34B3E)),
        AccentPreset("moon", "月光银", "#64748B", Color(0xFF64748B)),
        AccentPreset("indigo", "深海靛", "#3949AB", Color(0xFF3949AB)),
        AccentPreset("peach", "蜜桃橘", "#C46E45", Color(0xFFC46E45)),
        AccentPreset("aurora", "极光青", "#2A7F8A", Color(0xFF2A7F8A)),
        AccentPreset("obsidian_gold", "曜石金", "#9E7E3E", Color(0xFF9E7E3E))
    )

    val FrostWhite = ReaderThemePalette(
        id = "frost_white",
        name = "霜白",
        description = "Readest 纯净纸白",
        background = Color(0xFFFAF9F6),
        surface = Color(0xFFFFFFFF),
        surfaceVariant = Color(0xFFF1EFEA),
        textPrimary = Color(0xFF1F2328),
        textSecondary = Color(0xFF6B7076),
        accent = Color(0xFF3E6B5E),
        divider = Color(0xFFE7E3DA),
        isDark = false
    )

    val WarmPaper = ReaderThemePalette(
        id = "warm_paper",
        name = "暖纸",
        description = "柔暖日光书页",
        background = Color(0xFFF5EFE2),
        surface = Color(0xFFFBF7EE),
        surfaceVariant = Color(0xFFEBE2CE),
        textPrimary = Color(0xFF2E261E),
        textSecondary = Color(0xFF7B6F60),
        accent = Color(0xFF8C5B32),
        divider = Color(0xFFDDD2BC),
        isDark = false
    )

    val Parchment = ReaderThemePalette(
        id = "parchment",
        name = "羊皮卷",
        description = "古典温润纸韵",
        background = Color(0xFFECE2C9),
        surface = Color(0xFFF3EBDA),
        surfaceVariant = Color(0xFFE1D4B5),
        textPrimary = Color(0xFF362A1B),
        textSecondary = Color(0xFF76644B),
        accent = Color(0xFF7C4D27),
        divider = Color(0xFFD1C2A0),
        isDark = false
    )

    val BambooGreen = ReaderThemePalette(
        id = "bamboo_green",
        name = "竹青护眼",
        description = "清润松烟竹纸",
        background = Color(0xFFE3ECDF),
        surface = Color(0xFFEDF3EA),
        surfaceVariant = Color(0xFFD4E2CE),
        textPrimary = Color(0xFF223026),
        textSecondary = Color(0xFF5A6E5E),
        accent = Color(0xFF2F6F4E),
        divider = Color(0xFFC2D3BC),
        isDark = false
    )

    val MorandiGray = ReaderThemePalette(
        id = "morandi_gray",
        name = "莫兰迪雾灰",
        description = "克制低饱和雾纸",
        background = Color(0xFFE6E5E1),
        surface = Color(0xFFEFEEEC),
        surfaceVariant = Color(0xFFD8D6D0),
        textPrimary = Color(0xFF2B2D30),
        textSecondary = Color(0xFF6B6D70),
        accent = Color(0xFF5B6B7C),
        divider = Color(0xFFC9C7C1),
        isDark = false
    )

    val QuietNightBlue = ReaderThemePalette(
        id = "quiet_night_blue",
        name = "静谧夜蓝",
        description = "深夜护眼墨蓝",
        background = Color(0xFF15202B),
        surface = Color(0xFF1C2938),
        surfaceVariant = Color(0xFF243447),
        textPrimary = Color(0xFFD3DCE6),
        textSecondary = Color(0xFF8395A7),
        accent = Color(0xFF6EA8FE),
        divider = Color(0xFF2B3E52),
        isDark = true
    )

    val DeepCharcoal = ReaderThemePalette(
        id = "deep_charcoal",
        name = "深空炭灰",
        description = "柔和暗房阅读",
        background = Color(0xFF1E1F22),
        surface = Color(0xFF26282C),
        surfaceVariant = Color(0xFF303338),
        textPrimary = Color(0xFFD6D3CD),
        textSecondary = Color(0xFF93908A),
        accent = Color(0xFFD29B6B),
        divider = Color(0xFF383B40),
        isDark = true
    )

    val OledBlack = ReaderThemePalette(
        id = "oled_black",
        name = "OLED 纯黑",
        description = "极致省电纯墨夜读",
        background = Color(0xFF000000),
        surface = Color(0xFF0E0F11),
        surfaceVariant = Color(0xFF191B1F),
        textPrimary = Color(0xFFBFBDBA),
        textSecondary = Color(0xFF757370),
        accent = Color(0xFFC9986B),
        divider = Color(0xFF222429),
        isDark = true
    )

    val MistCyan = ReaderThemePalette(
        id = "mist_cyan",
        name = "天青霁雪",
        description = "清冷天青雪色",
        background = Color(0xFFEAF0F2),
        surface = Color(0xFFF4F8F9),
        surfaceVariant = Color(0xFFDCE7EB),
        textPrimary = Color(0xFF1E2C35),
        textSecondary = Color(0xFF5C717E),
        accent = Color(0xFF35728A),
        divider = Color(0xFFCAD8DF),
        isDark = false
    )

    val SakuraCream = ReaderThemePalette(
        id = "sakura_cream",
        name = "樱茶素笺",
        description = "柔粉温润素笺",
        background = Color(0xFFF7EFEF),
        surface = Color(0xFFFCF7F7),
        surfaceVariant = Color(0xFFEDE0E1),
        textPrimary = Color(0xFF342528),
        textSecondary = Color(0xFF7D656A),
        accent = Color(0xFFA8586B),
        divider = Color(0xFFDECED0),
        isDark = false
    )

    val ForestNight = ReaderThemePalette(
        id = "forest_night",
        name = "松烟墨夜",
        description = "幽林护眼暗绿",
        background = Color(0xFF131E1A),
        surface = Color(0xFF1A2924),
        surfaceVariant = Color(0xFF223630),
        textPrimary = Color(0xFFCFE0D8),
        textSecondary = Color(0xFF809A8E),
        accent = Color(0xFF5FB48D),
        divider = Color(0xFF2B423B),
        isDark = true
    )

    val RoastCocoa = ReaderThemePalette(
        id = "roast_cocoa",
        name = "深焙可可",
        description = "醇厚暖棕夜读",
        background = Color(0xFF1F1A17),
        surface = Color(0xFF29221E),
        surfaceVariant = Color(0xFF352C26),
        textPrimary = Color(0xFFDDD2C6),
        textSecondary = Color(0xFF9B8E82),
        accent = Color(0xFFD89C5A),
        divider = Color(0xFF423730),
        isDark = true
    )

    val PureWhiteMono = ReaderThemePalette(
        id = "pure_white_mono",
        name = "纯白墨黑",
        description = "极简纯白黑字",
        background = Color(0xFFFFFFFF),
        surface = Color(0xFFF7F7F8),
        surfaceVariant = Color(0xFFECECEE),
        textPrimary = Color(0xFF111111),
        textSecondary = Color(0xFF5F6368),
        accent = Color(0xFF1C1C1E),
        divider = Color(0xFFE0E0E4),
        isDark = false
    )

    val MistMono = ReaderThemePalette(
        id = "mist_mono",
        name = "素灰纸墨",
        description = "柔和黑白素灰",
        background = Color(0xFFF1F1F2),
        surface = Color(0xFFF9F9FA),
        surfaceVariant = Color(0xFFE4E4E7),
        textPrimary = Color(0xFF18181B),
        textSecondary = Color(0xFF63636A),
        accent = Color(0xFF3A3A3C),
        divider = Color(0xFFD4D4D8),
        isDark = false
    )

    val PureBlackMono = ReaderThemePalette(
        id = "pure_black_mono",
        name = "极夜纯白",
        description = "纯黑底极简白字",
        background = Color(0xFF000000),
        surface = Color(0xFF121214),
        surfaceVariant = Color(0xFF1E1E22),
        textPrimary = Color(0xFFF2F2F2),
        textSecondary = Color(0xFF9A9AA0),
        accent = Color(0xFFF5F5F7),
        divider = Color(0xFF2A2A2E),
        isDark = true
    )

    val Presets: List<ReaderThemePalette> = listOf(
        FrostWhite,
        PureWhiteMono,
        MistMono,
        WarmPaper,
        Parchment,
        BambooGreen,
        MistCyan,
        SakuraCream,
        MorandiGray,
        QuietNightBlue,
        ForestNight,
        RoastCocoa,
        DeepCharcoal,
        OledBlack,
        PureBlackMono
    )

    val HighlightColors: List<Pair<String, String>> = listOf(
        "暖黄" to "#F5D76E",
        "竹青" to "#8FC9A3",
        "雾蓝" to "#8FB8DE",
        "浅玫" to "#E6A5A5"
    )

    fun byId(id: String): ReaderThemePalette = Presets.firstOrNull { it.id == id } ?: Parchment

    fun accentPresetById(id: String): AccentPreset =
        AccentPresets.firstOrNull { it.id == id } ?: AccentPresets.first()

    /**
     * 解析最终生效色板：
     * - 主题背景/文字优先取 customBg / customText；
     * - 强调色按 customAccentColorHex -> accentPresetId（非 theme_default） -> 主题自带 accent；
     * - 深色主题下若强调色对比度低于 4.5:1，则自动提亮以保证阅读清晰度；
     * - 同步生成右上主光晕与左下邻近色副光晕供 LuminaBackdrop 使用。
     */
    fun resolve(config: ReaderConfig): ReaderThemePalette {
        val base = byId(config.themeId)
        val customBg = parseHexColor(config.customBgColorHex)
        val customText = parseHexColor(config.customTextColorHex)
        val customAccent = parseHexColor(config.customAccentColorHex)
        val presetAccent = if (config.accentPresetId != THEME_DEFAULT_ACCENT_ID) {
            AccentPresets.firstOrNull { it.id == config.accentPresetId }?.color
        } else {
            null
        }

        val bg = customBg ?: base.background
        val isDark = bg.luminance() < 0.42f
        val text = customText ?: if (isDark && base.isDark) base.textPrimary
        else if (isDark) Color(0xFFD6D3CD)
        else if (!base.isDark && customBg == null) base.textPrimary
        else Color(0xFF2A2621)

        val rawAccent = customAccent ?: presetAccent ?: base.accent
        val accent = ensureContrast(rawAccent, bg, isDark, minRatio = 4.5f)

        val surface = if (customBg != null || config.themeId == CUSTOM_THEME_ID) {
            if (isDark) blendColor(bg, Color.White, 0.06f) else blendColor(bg, Color.White, 0.48f)
        } else {
            base.surface
        }
        val surfaceVariant = if (customBg != null || config.themeId == CUSTOM_THEME_ID) {
            if (isDark) blendColor(bg, Color.White, 0.12f) else blendColor(bg, Color.Black, 0.055f)
        } else {
            base.surfaceVariant
        }
        val textSecondary = if (customBg != null || customText != null || config.themeId == CUSTOM_THEME_ID) {
            if (isDark) blendColor(text, bg, 0.36f) else blendColor(text, bg, 0.42f)
        } else {
            base.textSecondary
        }
        val divider = if (customBg != null || config.themeId == CUSTOM_THEME_ID) {
            if (isDark) blendColor(bg, Color.White, 0.14f) else blendColor(bg, Color.Black, 0.10f)
        } else {
            base.divider
        }

        val primaryGlow = accent
        val secondaryGlow = shiftHue(accent, deltaHue = 34f, satScale = 0.85f, valScale = if (isDark) 0.92f else 1.04f)

        return ReaderThemePalette(
            id = if (config.themeId == CUSTOM_THEME_ID) CUSTOM_THEME_ID else base.id,
            name = if (config.themeId == CUSTOM_THEME_ID) "自定义" else base.name,
            description = if (config.themeId == CUSTOM_THEME_ID) "专属调色纸面" else base.description,
            background = bg,
            surface = surface,
            surfaceVariant = surfaceVariant,
            textPrimary = text,
            textSecondary = textSecondary,
            accent = accent,
            divider = divider,
            isDark = isDark,
            accentGlowColor = primaryGlow,
            secondaryGlowColor = secondaryGlow
        )
    }

    /** 自动微调强调色亮度以保证深色/浅色底上的可读对比度 */
    private fun ensureContrast(color: Color, background: Color, isDarkBg: Boolean, minRatio: Float): Color {
        var current = color
        if (contrastRatio(current, background) >= minRatio) return current
        val target = if (isDarkBg) Color(0xFFF3F6FA) else Color(0xFF1A1917)
        for (i in 1..10) {
            val candidate = blendColor(color, target, i * 0.08f)
            current = candidate
            if (contrastRatio(candidate, background) >= minRatio) break
        }
        return current
    }

    fun contrastRatio(a: Color, b: Color): Float {
        val l1 = a.luminance()
        val l2 = b.luminance()
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    private fun shiftHue(color: Color, deltaHue: Float, satScale: Float = 1f, valScale: Float = 1f): Color {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(color.toArgb(), hsv)
        hsv[0] = (hsv[0] + deltaHue + 360f) % 360f
        hsv[1] = (hsv[1] * satScale).coerceIn(0f, 1f)
        hsv[2] = (hsv[2] * valScale).coerceIn(0f, 1f)
        return Color(android.graphics.Color.HSVToColor(hsv))
    }

    fun parseHexColor(hex: String?): Color? {
        if (hex.isNullOrBlank()) return null
        val cleaned = hex.trim().removePrefix("#")
        return runCatching {
            when (cleaned.length) {
                6 -> Color(android.graphics.Color.parseColor("#FF$cleaned"))
                8 -> Color(android.graphics.Color.parseColor("#$cleaned"))
                else -> null
            }
        }.getOrNull()
    }

    fun colorToHex(color: Color): String {
        val rgb = color.toArgb() and 0xFFFFFF
        return String.format(Locale.US, "#%06X", rgb)
    }

    fun blendColor(from: Color, to: Color, fraction: Float): Color {
        val f = fraction.coerceIn(0f, 1f)
        return Color(
            red = from.red + (to.red - from.red) * f,
            green = from.green + (to.green - from.green) * f,
            blue = from.blue + (to.blue - from.blue) * f,
            alpha = from.alpha + (to.alpha - from.alpha) * f
        )
    }

    fun contrastTextOn(background: Color): Color =
        if (background.luminance() > 0.52f) Color(0xFF1F1D1A) else Color(0xFFF7F5F0)
}

val LocalReaderPalette = staticCompositionLocalOf { ReaderThemes.Parchment }

private fun buildColorScheme(palette: ReaderThemePalette): ColorScheme {
    val onAccent = ReaderThemes.contrastTextOn(palette.accent)
    val accentContainer = if (palette.isDark) {
        ReaderThemes.blendColor(palette.surface, palette.accent, 0.24f)
    } else {
        ReaderThemes.blendColor(palette.surface, palette.accent, 0.14f)
    }

    val surfaceLow = if (palette.isDark) {
        ReaderThemes.blendColor(palette.background, palette.surface, 0.65f)
    } else {
        ReaderThemes.blendColor(palette.surface, palette.background, 0.35f)
    }
    val surfaceHigh = if (palette.isDark) {
        ReaderThemes.blendColor(palette.surface, Color.White, 0.08f)
    } else {
        ReaderThemes.blendColor(palette.surface, palette.surfaceVariant, 0.72f)
    }
    val surfaceHighest = if (palette.isDark) {
        ReaderThemes.blendColor(palette.surfaceVariant, Color.White, 0.12f)
    } else {
        ReaderThemes.blendColor(palette.surfaceVariant, palette.textPrimary, 0.08f)
    }
    val crispOutline = if (palette.isDark) {
        ReaderThemes.blendColor(palette.divider, palette.textSecondary, 0.45f)
    } else {
        ReaderThemes.blendColor(palette.divider, palette.textSecondary, 0.42f)
    }

    return if (palette.isDark) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = onAccent,
            primaryContainer = accentContainer,
            onPrimaryContainer = palette.textPrimary,
            secondary = palette.textSecondary,
            onSecondary = palette.background,
            secondaryContainer = palette.surfaceVariant,
            onSecondaryContainer = palette.textPrimary,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceVariant,
            onSurfaceVariant = palette.textSecondary,
            surfaceContainerLowest = palette.background,
            surfaceContainerLow = surfaceLow,
            surfaceContainer = palette.surface,
            surfaceContainerHigh = surfaceHigh,
            surfaceContainerHighest = surfaceHighest,
            outline = crispOutline,
            outlineVariant = palette.divider.copy(alpha = 0.65f)
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = onAccent,
            primaryContainer = accentContainer,
            onPrimaryContainer = palette.textPrimary,
            secondary = palette.textSecondary,
            onSecondary = palette.surface,
            secondaryContainer = palette.surfaceVariant,
            onSecondaryContainer = palette.textPrimary,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceVariant,
            onSurfaceVariant = palette.textSecondary,
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = surfaceLow,
            surfaceContainer = palette.surface,
            surfaceContainerHigh = surfaceHigh,
            surfaceContainerHighest = surfaceHighest,
            outline = crispOutline,
            outlineVariant = palette.divider.copy(alpha = 0.65f)
        )
    }
}

private val LuminaTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 25.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 21.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.5.sp,
        lineHeight = 15.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 10.5.sp,
        lineHeight = 14.sp
    )
)

@Composable
fun LuminaTheme(
    palette: ReaderThemePalette = ReaderThemes.Parchment,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalReaderPalette provides palette) {
        MaterialTheme(
            colorScheme = buildColorScheme(palette),
            typography = LuminaTypography,
            content = content
        )
    }
}
