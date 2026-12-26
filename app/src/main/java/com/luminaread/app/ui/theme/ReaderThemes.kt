package com.luminaread.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.MotionStyle
import com.luminaread.app.data.prefs.PaperTextureType
import com.luminaread.app.data.prefs.ReaderConfig
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

enum class AccentCategory(val label: String) {
    DYNAMIC("智能动态"),
    MONOCHROME("极简黑白"),
    ORIENTAL("东方雅色"),
    NATURE("自然森系"),
    MORANDI("莫兰迪雾"),
    JEWEL("琉璃宝石")
}

enum class ThemeCategory(val label: String) {
    DAY_PAPER("日间纸韵"),
    EYE_CARE("护眼柔光"),
    MONOCHROME("极简黑白"),
    NIGHT_DARK("暗夜深邃")
}

@Immutable
data class AccentPreset(
    val id: String,
    val name: String,
    val category: AccentCategory,
    val lightColor: Color,
    val darkColor: Color,
    val glowColor: Color
) {
    /** 兼容旧调用：默认返回日间强调色 */
    val color: Color get() = lightColor

    /** 兼容旧调用：返回日间色 Hex */
    val hex: String get() = ReaderThemes.colorToHex(lightColor)

    /** 双轨取色：暗夜与日间各自独立调校，杜绝混白洗灰 */
    fun colorFor(isDark: Boolean): Color = if (isDark) darkColor else lightColor
}

/**
 * 6 大美学分类 × 22 枚 Apple 级双轨强调色库。
 * 每枚色值均独立调校日间/暗夜双轨：霜白 CR >= 5.0、深空炭灰 CR >= 6.0、OLED 纯黑 CR >= 7.6。
 */
object AccentPresets {
    const val THEME_DEFAULT_ID = "theme_default"
    const val COVER_DYNAMIC_ID = "cover_dynamic"

    val all: List<AccentPreset> = listOf(
        // 智能动态 (2)
        AccentPreset(
            id = THEME_DEFAULT_ID,
            name = "跟随主题",
            category = AccentCategory.DYNAMIC,
            lightColor = Color(0xFF2F6658),
            darkColor = Color(0xFF6BC7AE),
            glowColor = Color(0xFF4A9984)
        ),
        AccentPreset(
            id = COVER_DYNAMIC_ID,
            name = "随书流光",
            category = AccentCategory.DYNAMIC,
            lightColor = Color(0xFF2F6658),
            darkColor = Color(0xFF6BC7AE),
            glowColor = Color(0xFF4A9984)
        ),

        // 极简黑白 (3)
        AccentPreset(
            id = "ink_mono",
            name = "砚墨/霜雪",
            category = AccentCategory.MONOCHROME,
            lightColor = Color(0xFF1C1C1E),
            darkColor = Color(0xFFF2F2F7),
            glowColor = Color(0xFF8E8E93)
        ),
        AccentPreset(
            id = "titanium",
            name = "钛金灰",
            category = AccentCategory.MONOCHROME,
            lightColor = Color(0xFF52565E),
            darkColor = Color(0xFFA8AEB8),
            glowColor = Color(0xFF7E848E)
        ),
        AccentPreset(
            id = "warm_stone",
            name = "暖岩灰",
            category = AccentCategory.MONOCHROME,
            lightColor = Color(0xFF645E58),
            darkColor = Color(0xFFB8B0A6),
            glowColor = Color(0xFF8E867D)
        ),

        // 东方雅色 (5)
        AccentPreset(
            id = "songyan",
            name = "松烟青",
            category = AccentCategory.ORIENTAL,
            lightColor = Color(0xFF2F6658),
            darkColor = Color(0xFF6BC7AE),
            glowColor = Color(0xFF4BA38B)
        ),
        AccentPreset(
            id = "ru_celadon",
            name = "汝窑天青",
            category = AccentCategory.ORIENTAL,
            lightColor = Color(0xFF2B697A),
            darkColor = Color(0xFF6EC4DB),
            glowColor = Color(0xFF4B9CB0)
        ),
        AccentPreset(
            id = "cinnabar",
            name = "朱砂印",
            category = AccentCategory.ORIENTAL,
            lightColor = Color(0xFFB33F34),
            darkColor = Color(0xFFF07A6E),
            glowColor = Color(0xFFD45D51)
        ),
        AccentPreset(
            id = "amber_tea",
            name = "琥珀茶",
            category = AccentCategory.ORIENTAL,
            lightColor = Color(0xFF8F5624),
            darkColor = Color(0xFFE5A35E),
            glowColor = Color(0xFFBE7D41)
        ),
        AccentPreset(
            id = "obsidian_gold",
            name = "赤金琉璃",
            category = AccentCategory.ORIENTAL,
            lightColor = Color(0xFF8A6518),
            darkColor = Color(0xFFE5BD63),
            glowColor = Color(0xFFBA923C)
        ),

        // 自然森系 (4)
        AccentPreset(
            id = "moss_green",
            name = "青苔森绿",
            category = AccentCategory.NATURE,
            lightColor = Color(0xFF3B6E3A),
            darkColor = Color(0xFF7CC979),
            glowColor = Color(0xFF5AA058)
        ),
        AccentPreset(
            id = "sage_leaf",
            name = "鼠尾草绿",
            category = AccentCategory.NATURE,
            lightColor = Color(0xFF4A6B53),
            darkColor = Color(0xFF8CC29B),
            glowColor = Color(0xFF6A9776)
        ),
        AccentPreset(
            id = "terracotta",
            name = "陶土暖橘",
            category = AccentCategory.NATURE,
            lightColor = Color(0xFFB04E2B),
            darkColor = Color(0xFFF08E65),
            glowColor = Color(0xFFD46E47)
        ),
        AccentPreset(
            id = "deep_ocean",
            name = "沧海蓝",
            category = AccentCategory.NATURE,
            lightColor = Color(0xFF245B8A),
            darkColor = Color(0xFF6AB0EB),
            glowColor = Color(0xFF4586BD)
        ),

        // 莫兰迪雾 (4)
        AccentPreset(
            id = "mist_slate",
            name = "雾凇灰蓝",
            category = AccentCategory.MORANDI,
            lightColor = Color(0xFF4B617A),
            darkColor = Color(0xFF93AFCF),
            glowColor = Color(0xFF6E87A4)
        ),
        AccentPreset(
            id = "rose_ash",
            name = "烟灰玫瑰",
            category = AccentCategory.MORANDI,
            lightColor = Color(0xFF9E4F64),
            darkColor = Color(0xFFE391A6),
            glowColor = Color(0xFFC27086)
        ),
        AccentPreset(
            id = "wisteria_mist",
            name = "暮烟紫藤",
            category = AccentCategory.MORANDI,
            lightColor = Color(0xFF64518E),
            darkColor = Color(0xFFAE99DB),
            glowColor = Color(0xFF8874B6)
        ),
        AccentPreset(
            id = "oat_mocha",
            name = "燕麦摩卡",
            category = AccentCategory.MORANDI,
            lightColor = Color(0xFF785A46),
            darkColor = Color(0xFFC9A58D),
            glowColor = Color(0xFFA27F68)
        ),

        // 琉璃宝石 (4)
        AccentPreset(
            id = "sapphire",
            name = "琉璃湛蓝",
            category = AccentCategory.JEWEL,
            lightColor = Color(0xFF1D56C9),
            darkColor = Color(0xFF649BFF),
            glowColor = Color(0xFF4179E8)
        ),
        AccentPreset(
            id = "emerald",
            name = "翡翠碧绿",
            category = AccentCategory.JEWEL,
            lightColor = Color(0xFF0D7359),
            darkColor = Color(0xFF3ED4AC),
            glowColor = Color(0xFF24A885)
        ),
        AccentPreset(
            id = "amethyst",
            name = "电光紫晶",
            category = AccentCategory.JEWEL,
            lightColor = Color(0xFF6D3CC9),
            darkColor = Color(0xFFB185FF),
            glowColor = Color(0xFF9062E8)
        ),
        AccentPreset(
            id = "ruby_berry",
            name = "石榴绯红",
            category = AccentCategory.JEWEL,
            lightColor = Color(0xFFBF2C58),
            darkColor = Color(0xFFFF709A),
            glowColor = Color(0xFFE24E7A)
        )
    )

    private val byIdMap: Map<String, AccentPreset> = all.associateBy { it.id }

    /** 老版本单轨强调色 ID 全量平滑迁移映射表 */
    private val legacyIdMigration: Map<String, String> = mapOf(
        "pure_black" to "ink_mono",
        "pure_white" to "ink_mono",
        "ink_black" to "ink_mono",
        "snow_white" to "ink_mono",
        "graphite" to "titanium",
        "graphite_gray" to "titanium",
        "wulan" to "deep_ocean",
        "mist_blue" to "mist_slate",
        "moon" to "mist_slate",
        "moonlight_silver" to "mist_slate",
        "amber" to "amber_tea",
        "amber_brown" to "amber_tea",
        "sakura" to "rose_ash",
        "sakura_pink" to "rose_ash",
        "dusk" to "wisteria_mist",
        "dusk_purple" to "wisteria_mist",
        "moss" to "moss_green",
        "jade_green" to "emerald",
        "vermilion" to "cinnabar",
        "vermilion_red" to "cinnabar",
        "indigo" to "sapphire",
        "deep_indigo" to "sapphire",
        "peach" to "terracotta",
        "peach_orange" to "terracotta",
        "aurora" to "ru_celadon",
        "aurora_cyan" to "ru_celadon"
    )

    fun byCategory(category: AccentCategory): List<AccentPreset> =
        all.filter { it.category == category }

    fun findById(id: String): AccentPreset? {
        byIdMap[id]?.let { return it }
        val migrated = legacyIdMigration[id] ?: return null
        return byIdMap[migrated]
    }

    internal fun canonicalId(id: String): String =
        when {
            byIdMap.containsKey(id) -> id
            legacyIdMigration.containsKey(id) -> legacyIdMigration.getValue(id)
            else -> id
        }
}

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
    val secondaryGlowColor: Color = accent,
    val category: ThemeCategory = ThemeCategory.DAY_PAPER,
    val isEInkRecommended: Boolean = false
)

@Immutable
data class AtelierStylePreset(
    val id: String,
    val name: String,
    val subtitle: String,
    val previewBg: Color,
    val previewSurface: Color,
    val previewText: Color,
    val previewAccent: Color,
    val applyTo: (ReaderConfig) -> ReaderConfig
)

object AtelierStylePresets {
    val all: List<AtelierStylePreset> = listOf(
        AtelierStylePreset(
            id = "celadon_glow",
            name = "青瓷微光",
            subtitle = "霜白纸韵 · 松烟青 · 液态玻璃",
            previewBg = Color(0xFFFAF9F6),
            previewSurface = Color(0xFFFFFFFF),
            previewText = Color(0xFF1F2328),
            previewAccent = Color(0xFF2F6658),
            applyTo = { cfg ->
                cfg.copy(
                    themeId = ReaderThemes.FrostWhite.id,
                    accentPresetId = "songyan",
                    separateDayNightAccent = false,
                    customBgColorHex = null,
                    customTextColorHex = null,
                    customAccentColorHex = null,
                    glassMode = GlassMode.LIQUID_BLUR,
                    activeGlassPresetId = com.luminaread.app.data.prefs.GlassPresetProfiles.PRESET_CRYSTAL,
                    paperTexture = PaperTextureType.RICE_PAPER,
                    eInkFastMode = false,
                    ambientGlowEnabled = true,
                    motionStyle = MotionStyle.FLUID,
                    lastLightThemeId = ReaderThemes.FrostWhite.id,
                    lastLightCustomBgHex = null,
                    lastLightCustomTextHex = null,
                    lastLightCustomAccentHex = null
                )
            }
        ),
        AtelierStylePreset(
            id = "parchment_study",
            name = "羊皮书房",
            subtitle = "古典羊皮 · 琥珀茶 · 棉纸肌理",
            previewBg = Color(0xFFECE2C9),
            previewSurface = Color(0xFFF3EBDA),
            previewText = Color(0xFF362A1B),
            previewAccent = Color(0xFF8F5624),
            applyTo = { cfg ->
                cfg.copy(
                    themeId = ReaderThemes.Parchment.id,
                    accentPresetId = "amber_tea",
                    separateDayNightAccent = false,
                    customBgColorHex = null,
                    customTextColorHex = null,
                    customAccentColorHex = null,
                    glassMode = GlassMode.LIQUID_BLUR,
                    activeGlassPresetId = com.luminaread.app.data.prefs.GlassPresetProfiles.PRESET_CRYSTAL,
                    paperTexture = PaperTextureType.COTTON,
                    eInkFastMode = false,
                    ambientGlowEnabled = true,
                    motionStyle = MotionStyle.FLUID,
                    lastLightThemeId = ReaderThemes.Parchment.id,
                    lastLightCustomBgHex = null,
                    lastLightCustomTextHex = null,
                    lastLightCustomAccentHex = null
                )
            }
        ),
        AtelierStylePreset(
            id = "obsidian_night",
            name = "暗夜曜石",
            subtitle = "OLED 纯黑 · 赤金琉璃 · 静谧暗房",
            previewBg = Color(0xFF000000),
            previewSurface = Color(0xFF0E0F11),
            previewText = Color(0xFFBFBDBA),
            previewAccent = Color(0xFFE5BD63),
            applyTo = { cfg ->
                cfg.copy(
                    themeId = ReaderThemes.OledBlack.id,
                    accentPresetId = "obsidian_gold",
                    separateDayNightAccent = false,
                    customBgColorHex = null,
                    customTextColorHex = null,
                    customAccentColorHex = null,
                    glassMode = GlassMode.LIQUID_BLUR,
                    activeGlassPresetId = com.luminaread.app.data.prefs.GlassPresetProfiles.PRESET_CRYSTAL,
                    paperTexture = PaperTextureType.NONE,
                    eInkFastMode = false,
                    ambientGlowEnabled = true,
                    motionStyle = MotionStyle.FLUID,
                    lastDarkThemeId = ReaderThemes.OledBlack.id,
                    lastDarkCustomBgHex = null,
                    lastDarkCustomTextHex = null,
                    lastDarkCustomAccentHex = null
                )
            }
        ),
        AtelierStylePreset(
            id = "minimal_glass",
            name = "极简白玻",
            subtitle = "纯白墨黑 · 砚墨霜雪 · 轻磨砂",
            previewBg = Color(0xFFFFFFFF),
            previewSurface = Color(0xFFF7F7F8),
            previewText = Color(0xFF111111),
            previewAccent = Color(0xFF1C1C1E),
            applyTo = { cfg ->
                cfg.copy(
                    themeId = ReaderThemes.PureWhiteMono.id,
                    accentPresetId = "ink_mono",
                    separateDayNightAccent = false,
                    customBgColorHex = null,
                    customTextColorHex = null,
                    customAccentColorHex = null,
                    glassMode = GlassMode.FROSTED_LITE,
                    activeGlassPresetId = com.luminaread.app.data.prefs.GlassPresetProfiles.PRESET_LITE,
                    paperTexture = PaperTextureType.NONE,
                    eInkFastMode = false,
                    ambientGlowEnabled = false,
                    motionStyle = MotionStyle.STANDARD,
                    lastLightThemeId = ReaderThemes.PureWhiteMono.id,
                    lastLightCustomBgHex = null,
                    lastLightCustomTextHex = null,
                    lastLightCustomAccentHex = null
                )
            }
        ),
        AtelierStylePreset(
            id = "eink_zen",
            name = "极速墨韵",
            subtitle = "素灰纸墨 · 纯纸降级 · 零动效省电",
            previewBg = Color(0xFFF1F1F2),
            previewSurface = Color(0xFFF9F9FA),
            previewText = Color(0xFF18181B),
            previewAccent = Color(0xFF1C1C1E),
            applyTo = { cfg ->
                cfg.copy(
                    themeId = ReaderThemes.MistMono.id,
                    accentPresetId = "ink_mono",
                    separateDayNightAccent = false,
                    customBgColorHex = null,
                    customTextColorHex = null,
                    customAccentColorHex = null,
                    glassMode = GlassMode.PURE_PAPER,
                    activeGlassPresetId = com.luminaread.app.data.prefs.GlassPresetProfiles.PRESET_PAPER,
                    paperTexture = PaperTextureType.NONE,
                    eInkFastMode = true,
                    ambientGlowEnabled = false,
                    motionStyle = MotionStyle.OFF,
                    lastLightThemeId = ReaderThemes.MistMono.id,
                    lastLightCustomBgHex = null,
                    lastLightCustomTextHex = null,
                    lastLightCustomAccentHex = null
                )
            }
        )
    )
}

object ReaderThemes {
    const val CUSTOM_THEME_ID = "custom"
    const val THEME_DEFAULT_ACCENT_ID = com.luminaread.app.ui.theme.AccentPresets.THEME_DEFAULT_ID

    /** 兼容引用：代理至顶层 6 大分类 × 22 枚双轨强调色库 */
    val AccentPresets: List<AccentPreset>
        get() = com.luminaread.app.ui.theme.AccentPresets.all

    // ==================== 1. 日间纸韵 (4 套) ====================

    val FrostWhite = ReaderThemePalette(
        id = "frost_white",
        name = "霜白",
        description = "Readest 纯净纸白",
        background = Color(0xFFFAF9F6),
        surface = Color(0xFFFFFFFF),
        surfaceVariant = Color(0xFFF1EFEA),
        textPrimary = Color(0xFF1F2328),
        textSecondary = Color(0xFF63686E),
        accent = Color(0xFF2F6658),
        divider = Color(0xFFE7E3DA),
        isDark = false,
        category = ThemeCategory.DAY_PAPER
    )

    val WarmPaper = ReaderThemePalette(
        id = "warm_paper",
        name = "暖纸",
        description = "柔暖日光书页",
        background = Color(0xFFF5EFE2),
        surface = Color(0xFFFBF7EE),
        surfaceVariant = Color(0xFFEBE2CE),
        textPrimary = Color(0xFF2E261E),
        textSecondary = Color(0xFF675C4E),
        accent = Color(0xFF855329),
        divider = Color(0xFFDDD2BC),
        isDark = false,
        category = ThemeCategory.DAY_PAPER
    )

    val Parchment = ReaderThemePalette(
        id = "parchment",
        name = "羊皮卷",
        description = "古典温润纸韵",
        background = Color(0xFFECE2C9),
        surface = Color(0xFFF3EBDA),
        surfaceVariant = Color(0xFFE1D4B5),
        textPrimary = Color(0xFF362A1B),
        textSecondary = Color(0xFF62513A),
        accent = Color(0xFF784922),
        divider = Color(0xFFD1C2A0),
        isDark = false,
        category = ThemeCategory.DAY_PAPER
    )

    val SakuraCream = ReaderThemePalette(
        id = "sakura_cream",
        name = "樱茶素笺",
        description = "柔粉温润素笺",
        background = Color(0xFFF7EFEF),
        surface = Color(0xFFFCF7F7),
        surfaceVariant = Color(0xFFEDE0E1),
        textPrimary = Color(0xFF342528),
        textSecondary = Color(0xFF6D555A),
        accent = Color(0xFF9E4A5E),
        divider = Color(0xFFDECED0),
        isDark = false,
        category = ThemeCategory.DAY_PAPER
    )

    // ==================== 2. 护眼柔光 (4 套) ====================

    val BambooGreen = ReaderThemePalette(
        id = "bamboo_green",
        name = "竹青护眼",
        description = "清润松烟竹纸",
        background = Color(0xFFE3ECDF),
        surface = Color(0xFFEDF3EA),
        surfaceVariant = Color(0xFFD4E2CE),
        textPrimary = Color(0xFF223026),
        textSecondary = Color(0xFF4D6151),
        accent = Color(0xFF2B6949),
        divider = Color(0xFFC2D3BC),
        isDark = false,
        category = ThemeCategory.EYE_CARE
    )

    val MistCyan = ReaderThemePalette(
        id = "mist_cyan",
        name = "天青霁雪",
        description = "清冷天青雪色",
        background = Color(0xFFEAF0F2),
        surface = Color(0xFFF4F8F9),
        surfaceVariant = Color(0xFFDCE7EB),
        textPrimary = Color(0xFF1E2C35),
        textSecondary = Color(0xFF4D6270),
        accent = Color(0xFF2B697A),
        divider = Color(0xFFCAD8DF),
        isDark = false,
        category = ThemeCategory.EYE_CARE
    )

    val AutumnWheat = ReaderThemePalette(
        id = "autumn_wheat",
        name = "秋叶麦黄",
        description = "丰润秋麦护眼纸",
        background = Color(0xFFF4EAD5),
        surface = Color(0xFFFAF3E3),
        surfaceVariant = Color(0xFFE8DAC0),
        textPrimary = Color(0xFF33281A),
        textSecondary = Color(0xFF695740),
        accent = Color(0xFF8A5828),
        divider = Color(0xFFD8C7A8),
        isDark = false,
        category = ThemeCategory.EYE_CARE
    )

    val MorandiGray = ReaderThemePalette(
        id = "morandi_gray",
        name = "莫兰迪雾灰",
        description = "克制低饱和雾纸",
        background = Color(0xFFE6E5E1),
        surface = Color(0xFFEFEEEC),
        surfaceVariant = Color(0xFFD8D6D0),
        textPrimary = Color(0xFF2B2D30),
        textSecondary = Color(0xFF56585C),
        accent = Color(0xFF4B5E73),
        divider = Color(0xFFC9C7C1),
        isDark = false,
        category = ThemeCategory.EYE_CARE
    )

    // ==================== 3. 极简黑白 (3 套) ====================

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
        isDark = false,
        category = ThemeCategory.MONOCHROME,
        isEInkRecommended = true
    )

    val MistMono = ReaderThemePalette(
        id = "mist_mono",
        name = "素灰纸墨",
        description = "柔和黑白素灰",
        background = Color(0xFFF1F1F2),
        surface = Color(0xFFF9F9FA),
        surfaceVariant = Color(0xFFE4E4E7),
        textPrimary = Color(0xFF18181B),
        textSecondary = Color(0xFF5C5C63),
        accent = Color(0xFF3A3A3C),
        divider = Color(0xFFD4D4D8),
        isDark = false,
        category = ThemeCategory.MONOCHROME,
        isEInkRecommended = true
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
        isDark = true,
        category = ThemeCategory.MONOCHROME,
        isEInkRecommended = true
    )

    // ==================== 4. 暗夜深邃 (5 套) ====================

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
        isDark = true,
        category = ThemeCategory.NIGHT_DARK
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
        isDark = true,
        category = ThemeCategory.NIGHT_DARK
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
        isDark = true,
        category = ThemeCategory.NIGHT_DARK
    )

    val DeepCharcoal = ReaderThemePalette(
        id = "deep_charcoal",
        name = "深空炭灰",
        description = "柔和暗房阅读",
        background = Color(0xFF1E1F22),
        surface = Color(0xFF26282C),
        surfaceVariant = Color(0xFF303338),
        textPrimary = Color(0xFFD6D3CD),
        textSecondary = Color(0xFF95928C),
        accent = Color(0xFFD29B6B),
        divider = Color(0xFF383B40),
        isDark = true,
        category = ThemeCategory.NIGHT_DARK
    )

    val OledBlack = ReaderThemePalette(
        id = "oled_black",
        name = "OLED 纯黑",
        description = "极致省电纯墨夜读",
        background = Color(0xFF000000),
        surface = Color(0xFF0E0F11),
        surfaceVariant = Color(0xFF191B1F),
        textPrimary = Color(0xFFBFBDBA),
        textSecondary = Color(0xFF928F8B),
        accent = Color(0xFFD9A777),
        divider = Color(0xFF222429),
        isDark = true,
        category = ThemeCategory.NIGHT_DARK
    )

    /** 4 大类 × 16 套完整纸张主题 */
    val Presets: List<ReaderThemePalette> = listOf(
        // 日间纸韵
        FrostWhite,
        WarmPaper,
        Parchment,
        SakuraCream,
        // 护眼柔光
        BambooGreen,
        MistCyan,
        AutumnWheat,
        MorandiGray,
        // 极简黑白
        PureWhiteMono,
        MistMono,
        PureBlackMono,
        // 暗夜深邃
        QuietNightBlue,
        ForestNight,
        RoastCocoa,
        DeepCharcoal,
        OledBlack
    )

    /** 6 枚语义高亮色（重点 / 摘录 / 考据 / 金句 / 灵感 / 批注） */
    val HighlightColors: List<Pair<String, String>> = listOf(
        "暖黄" to "#F5D76E",
        "竹青" to "#8FC9A3",
        "雾蓝" to "#8FB8DE",
        "浅玫" to "#E6A5A5",
        "紫藤" to "#B7A0E0",
        "暖灰" to "#BDB5AB"
    )

    fun byId(id: String): ReaderThemePalette = Presets.firstOrNull { it.id == id } ?: FrostWhite

    fun byCategory(category: ThemeCategory): List<ReaderThemePalette> =
        Presets.filter { it.category == category }

    fun accentPresetById(id: String): AccentPreset =
        com.luminaread.app.ui.theme.AccentPresets.findById(id)
            ?: com.luminaread.app.ui.theme.AccentPresets.all.first()

    /**
     * 深浅双轨高亮底色：
     * - 浅色模式保持通透水彩感（alpha ~0.38f）；
     * - 暗夜模式压低明度与 alpha 至 0.28f，彻底根治 OLED 糊字与刺眼溢光。
     */
    fun highlightFillFor(colorHex: String, isDark: Boolean): Color {
        val base = parseHexColor(colorHex) ?: Color(0xFFF5D76E)
        if (!isDark) {
            return base.copy(alpha = 0.38f)
        }
        val (h, s, l) = rgbToHsl(base)
        val darkSat = if (s < 0.08f) s else s.coerceIn(0.28f, 0.58f)
        val darkLum = l.coerceIn(0.32f, 0.44f)
        return hslToColor(h, darkSat, darkLum, alpha = 0.28f)
    }

    /**
     * 深浅双轨高亮描边/下划线色（用于波浪线、下划线与笔记条标记）。
     */
    fun highlightStrokeFor(colorHex: String, isDark: Boolean): Color {
        val base = parseHexColor(colorHex) ?: Color(0xFFF5D76E)
        val (h, s, l) = rgbToHsl(base)
        return if (isDark) {
            val darkSat = if (s < 0.08f) s else s.coerceIn(0.35f, 0.68f)
            val darkLum = l.coerceIn(0.58f, 0.70f)
            hslToColor(h, darkSat, darkLum, alpha = 0.84f)
        } else {
            val lightSat = if (s < 0.08f) s else s.coerceIn(0.42f, 0.78f)
            val lightLum = l.coerceIn(0.40f, 0.54f)
            hslToColor(h, lightSat, lightLum, alpha = 0.88f)
        }
    }

    /**
     * 解析最终生效色板：
     * - 纸张背景/文字优先取 customBg / customText，并与自定义强调色完全解耦（任意预设纸张可叠加自定义强调色）；
     * - 强调色按 customAccentColorHex -> 日/夜独立或统一 accentPresetId（含 cover_dynamic 随书流光 / theme_default） -> 主题自带 accent；
     * - 使用 HSL 保饱和度仅调 L 轴算法保证最低 4.5:1 对比度；已达标的双轨预设色 0 变形直出。
     */
    fun resolve(config: ReaderConfig, dynamicCoverAccent: Color? = null): ReaderThemePalette {
        val base = byId(config.themeId)
        val customBg = parseHexColor(config.customBgColorHex)
        val customText = parseHexColor(config.customTextColorHex)
        val customAccent = parseHexColor(config.customAccentColorHex)

        val bg = customBg ?: base.background
        val isDark = relativeLuminance(bg) < 0.42
        val text = customText ?: if (isDark && base.isDark) base.textPrimary
        else if (isDark) Color(0xFFD6D3CD)
        else if (!base.isDark && customBg == null) base.textPrimary
        else Color(0xFF2A2621)

        val effectivePresetIdRaw = if (config.separateDayNightAccent) {
            if (isDark) config.darkAccentPresetId else config.lightAccentPresetId
        } else {
            config.accentPresetId
        }
        val effectivePresetId = com.luminaread.app.ui.theme.AccentPresets.canonicalId(effectivePresetIdRaw)
        val matchedPreset = com.luminaread.app.ui.theme.AccentPresets.findById(effectivePresetId)

        val rawAccent: Color = when {
            customAccent != null -> customAccent
            effectivePresetId == com.luminaread.app.ui.theme.AccentPresets.COVER_DYNAMIC_ID -> {
                if (dynamicCoverAccent != null) {
                    CoverPaletteExtractor.adjustCoverAccentForTheme(dynamicCoverAccent, isDark)
                } else {
                    matchedPreset?.colorFor(isDark) ?: base.accent
                }
            }
            effectivePresetId == com.luminaread.app.ui.theme.AccentPresets.THEME_DEFAULT_ID -> base.accent
            matchedPreset != null -> matchedPreset.colorFor(isDark)
            else -> base.accent
        }

        val accent = ensureContrast(rawAccent, bg, isDark, minRatio = 4.5)

        val isCustomPaper = customBg != null || config.themeId == CUSTOM_THEME_ID
        val surface = if (isCustomPaper) {
            if (isDark) blendColor(bg, Color.White, 0.06f) else blendColor(bg, Color.White, 0.48f)
        } else {
            base.surface
        }
        val surfaceVariant = if (isCustomPaper) {
            if (isDark) blendColor(bg, Color.White, 0.12f) else blendColor(bg, Color.Black, 0.055f)
        } else {
            base.surfaceVariant
        }
        val textSecondary = if (isCustomPaper || customText != null) {
            if (isDark) blendColor(text, bg, 0.34f) else blendColor(text, bg, 0.40f)
        } else {
            base.textSecondary
        }
        val divider = if (isCustomPaper) {
            if (isDark) blendColor(bg, Color.White, 0.14f) else blendColor(bg, Color.Black, 0.10f)
        } else {
            base.divider
        }

        val primaryGlow = when {
            customAccent != null -> accent
            effectivePresetId == com.luminaread.app.ui.theme.AccentPresets.COVER_DYNAMIC_ID && dynamicCoverAccent != null -> accent
            matchedPreset != null &&
                effectivePresetId != com.luminaread.app.ui.theme.AccentPresets.THEME_DEFAULT_ID &&
                effectivePresetId != com.luminaread.app.ui.theme.AccentPresets.COVER_DYNAMIC_ID -> matchedPreset.glowColor
            else -> accent
        }
        val secondaryGlow = shiftHue(
            primaryGlow,
            deltaHue = 34f,
            satScale = 0.85f,
            lumScale = if (isDark) 0.94f else 1.04f
        )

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
            secondaryGlowColor = secondaryGlow,
            category = base.category,
            isEInkRecommended = if (isCustomPaper) false else base.isEInkRecommended
        )
    }

    /**
     * HSL 保饱和度对比度保护：
     * - 已达标色值 0 变形直接返回；
     * - 未达标时锁定色相 H 与饱和度 S，仅沿 L 轴二分搜索最小位移，彻底杜绝线性混白洗灰。
     */
    internal fun ensureContrast(
        color: Color,
        background: Color,
        isDarkBg: Boolean,
        minRatio: Double
    ): Color {
        if (contrastRatio(color, background) >= minRatio) return color
        val (h, s, l) = rgbToHsl(color)

        // 若背景极暗需要提亮，则在 [l, 0.96] 二分找满足对比度的最小 L；
        // 若背景较亮需要压暗，则在 [0.06, l] 二分找满足对比度的最大 L。
        if (isDarkBg) {
            val maxBound = hslToColor(h, s, 0.96f, color.alpha)
            if (contrastRatio(maxBound, background) >= minRatio) {
                var lo = l
                var hi = 0.96f
                var best = maxBound
                repeat(16) {
                    val mid = (lo + hi) * 0.5f
                    val candidate = hslToColor(h, s, mid, color.alpha)
                    if (contrastRatio(candidate, background) >= minRatio) {
                        best = candidate
                        hi = mid
                    } else {
                        lo = mid
                    }
                }
                return best
            }
            // 极端高饱和或极亮暗底兜底：趋近柔和亮白
            return hslToColor(h, (s * 0.35f).coerceAtMost(0.25f), 0.96f, color.alpha)
        } else {
            val minBound = hslToColor(h, s, 0.06f, color.alpha)
            if (contrastRatio(minBound, background) >= minRatio) {
                var lo = 0.06f
                var hi = l
                var best = minBound
                repeat(16) {
                    val mid = (lo + hi) * 0.5f
                    val candidate = hslToColor(h, s, mid, color.alpha)
                    if (contrastRatio(candidate, background) >= minRatio) {
                        best = candidate
                        lo = mid
                    } else {
                        hi = mid
                    }
                }
                return best
            }
            return hslToColor(h, (s * 0.35f).coerceAtMost(0.25f), 0.08f, color.alpha)
        }
    }

    /** 标准 WCAG 2.1 双精度 sRGB 对比度计算（纯 Kotlin，JVM 单测可直接精确校验） */
    fun contrastRatio(fg: Color, bg: Color): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    internal fun relativeLuminance(color: Color): Double {
        fun channel(v: Float): Double {
            val c = v.toDouble().coerceIn(0.0, 1.0)
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    }

    internal fun rgbToHsl(color: Color): Triple<Float, Float, Float> {
        val r = color.red.coerceIn(0f, 1f)
        val g = color.green.coerceIn(0f, 1f)
        val b = color.blue.coerceIn(0f, 1f)
        val maxC = maxOf(r, g, b)
        val minC = minOf(r, g, b)
        val delta = maxC - minC
        val l = (maxC + minC) * 0.5f
        val s = if (delta < 1e-5f) {
            0f
        } else {
            val denom = 1f - abs(2f * l - 1f)
            if (denom < 1e-5f) 0f else (delta / denom).coerceIn(0f, 1f)
        }
        val h = when {
            delta < 1e-5f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }
        return Triple(h, s, l)
    }

    internal fun hslToColor(h: Float, s: Float, l: Float, alpha: Float = 1f): Color {
        val hue = ((h % 360f) + 360f) % 360f
        val sat = s.coerceIn(0f, 1f)
        val lum = l.coerceIn(0f, 1f)
        val c = (1f - abs(2f * lum - 1f)) * sat
        val x = c * (1f - abs(((hue / 60f) % 2f) - 1f))
        val m = lum - c * 0.5f
        val (rp, gp, bp) = when {
            hue < 60f -> Triple(c, x, 0f)
            hue < 120f -> Triple(x, c, 0f)
            hue < 180f -> Triple(0f, c, x)
            hue < 240f -> Triple(0f, x, c)
            hue < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return Color(
            red = (rp + m).coerceIn(0f, 1f),
            green = (gp + m).coerceIn(0f, 1f),
            blue = (bp + m).coerceIn(0f, 1f),
            alpha = alpha.coerceIn(0f, 1f)
        )
    }

    private fun shiftHue(color: Color, deltaHue: Float, satScale: Float = 1f, lumScale: Float = 1f): Color {
        val (h, s, l) = rgbToHsl(color)
        val nextH = (h + deltaHue + 360f) % 360f
        val nextS = (s * satScale).coerceIn(0f, 1f)
        val nextL = (l * lumScale).coerceIn(0.08f, 0.92f)
        return hslToColor(nextH, nextS, nextL, color.alpha)
    }

    fun parseHexColor(hex: String?): Color? {
        if (hex.isNullOrBlank()) return null
        val cleaned = hex.trim().removePrefix("#")
        return runCatching {
            when (cleaned.length) {
                6 -> {
                    val rgb = cleaned.toLong(16)
                    Color((0xFF000000L or rgb).toInt())
                }
                8 -> {
                    val argb = cleaned.toLong(16)
                    Color(argb.toInt())
                }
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
        if (relativeLuminance(background) > 0.52) Color(0xFF1F1D1A) else Color(0xFFF7F5F0)
}

val LocalReaderPalette = staticCompositionLocalOf { ReaderThemes.FrostWhite }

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
    palette: ReaderThemePalette = ReaderThemes.FrostWhite,
    content: @Composable () -> Unit
) {
    val colorScheme = remember(palette) { buildColorScheme(palette) }
    CompositionLocalProvider(LocalReaderPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = LuminaTypography,
            content = content
        )
    }
}
