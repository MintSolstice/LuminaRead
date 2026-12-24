package com.luminaread.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.readerPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "lumina_reader_prefs"
)

@Serializable
enum class PaperTextureType {
    NONE,
    NEWSPRINT,
    COTTON,
    RICE_PAPER,
    LINEN
}

@Serializable
enum class ColumnMode {
    AUTO,
    SINGLE,
    DOUBLE
}

@Serializable
enum class ReadingMode {
    PAGINATED,
    SCROLLED
}

@Serializable
enum class PageTurnEffect {
    CURL,
    COVER,
    SLIDE,
    FADE,
    NONE
}

@Serializable
enum class TapZoneScheme {
    STANDARD_THREE_COL,
    LEFT_HAND,
    RIGHT_HAND,
    EDGE_ONLY
}

@Serializable
enum class StatusBarMode {
    HIDE_IN_READER,
    ALWAYS_HIDE,
    ALWAYS_SHOW
}

@Serializable
enum class GlassMode {
    LIQUID_BLUR,
    FROSTED_LITE,
    PURE_PAPER
}

@Serializable
enum class CornerRadiusStyle {
    SOFT,
    STANDARD,
    SHARP
}

@Serializable
enum class MotionStyle {
    OFF,
    STANDARD,
    FLUID
}

@Serializable
enum class ShelfDensity {
    COMPACT,
    COMFORTABLE,
    SPACIOUS
}

@Serializable
enum class ChineseConvertMode {
    NONE,
    TO_SIMPLIFIED,
    TO_TRADITIONAL
}

@Serializable
enum class TtsEngineType {
    EDGE_NEURAL,
    SYSTEM_LOCAL,
    CUSTOM_HTTP
}

@Serializable
enum class TextLayoutPreset(val label: String, val desc: String) {
    AUTO("智能适配", "自动判断网文/出版/轻小说/诗词并匹配最佳分段排版"),
    WEB_NOVEL("网文爽读", "修复残句硬断行、拆开粘连对话、去除重复章名"),
    PUBLISHED("出版文学", "尊重原书段落结构与留白，仅做清洗与标点规范"),
    LIGHT_NOVEL("轻小说", "保留短句对话节奏与留白，适度呼吸感"),
    POETRY_SCRIPT("诗词 / 剧本", "严格保留每行原始换行与对齐，关闭强行缩进")
}

@Serializable
enum class TapZoneAction(val label: String) {
    NEXT_PAGE("下一页"),
    PREV_PAGE("上一页"),
    TOGGLE_MENU("呼出菜单"),
    TOGGLE_BOOKMARK("添加书签"),
    TOGGLE_DARK("切换日夜"),
    TOGGLE_AUTO_READ("自动阅读"),
    TOGGLE_TTS("朗读听书"),
    NONE("无操作")
}

@Serializable
enum class AutoReadMode(val label: String) {
    CONTINUOUS_SCROLL("平滑滚屏"),
    CURTAIN_SWEEP("卷帘推进"),
    TIMED_FLIP("定时翻页")
}

@Serializable
enum class ChapterTitleStyle(val label: String, val desc: String) {
    CLASSIC_BOOK("经典书卷", "眉标章号 + 居中大字标题 + 对称书卷细线"),
    MINIMAL_MAGAZINE("极简杂志", "强调色竖标 + 左对齐现代报刊大标题"),
    COMPACT_NOVEL("紧凑网文", "简洁左对齐加粗标题，省空间直入正文")
}

@Serializable
data class CustomFontEntry(
    val id: String,
    val name: String,
    val filePath: String
)

/**
 * 阅读器完整排版与外观配置（Readest 风格）。
 * 全局默认值与单书覆盖层合并后的最终生效配置。
 */
@Serializable
data class ReaderConfig(
    // 主题与色彩
    val themeId: String = "frost_white",
    val customBgColorHex: String? = null,
    val customTextColorHex: String? = null,
    val customAccentColorHex: String? = null,
    val paperTexture: PaperTextureType = PaperTextureType.RICE_PAPER,
    val paperTextureIntensity: Float = 0.38f,
    val customBackgroundUri: String? = null,
    val softenImagesInDarkMode: Boolean = true,

    // 字体与排印
    val fontId: String = "system_serif",
    val fontSizeSp: Float = 18.5f,
    val fontWeight: Int = 400,
    val lineHeightMultiplier: Float = 1.68f,
    val paragraphSpacingEm: Float = 0.65f,
    val letterSpacingEm: Float = 0.02f,
    val firstLineIndentEm: Float = 2.0f,
    val marginTopDp: Float = 36f,
    val marginBottomDp: Float = 36f,
    val marginHorizontalDp: Float = 44f,
    val columnGapDp: Float = 48f,
    val justifyText: Boolean = true,

    // 布局与阅读交互
    val columnMode: ColumnMode = ColumnMode.AUTO,
    val readingMode: ReadingMode = ReadingMode.PAGINATED,
    val pageTurnEffect: PageTurnEffect = PageTurnEffect.CURL,
    val showHeader: Boolean = true,
    val showFooter: Boolean = true,
    val showClock: Boolean = true,
    val showBattery: Boolean = true,
    val showChapterTitle: Boolean = true,
    val showProgress: Boolean = true,
    val volumeKeyTurnPage: Boolean = true,
    val tapZoneScheme: TapZoneScheme = TapZoneScheme.STANDARD_THREE_COL,
    val brightnessOverride: Float? = null,
    val keepScreenOn: Boolean = true,

    // v0.2.0 全量视觉 / 液态玻璃 / 动效 / 沉浸 DIY 偏好（向后兼容旧 DataStore JSON）
    val accentPresetId: String = "theme_default",
    val statusBarMode: StatusBarMode = StatusBarMode.HIDE_IN_READER,
    val extendIntoCutout: Boolean = true,
    val glassMode: GlassMode = GlassMode.LIQUID_BLUR,
    val glassBlurDp: Float = 22f,
    val glassOpacity: Float = 0.52f,
    val ambientGlowEnabled: Boolean = true,
    val ambientGlowStrength: Float = 0.78f,
    val appWallpaperUri: String? = null,
    val appWallpaperBlurDp: Float = 12f,
    val cornerRadiusStyle: CornerRadiusStyle = CornerRadiusStyle.SOFT,
    val motionStyle: MotionStyle = MotionStyle.FLUID,
    val motionSpeedScale: Float = 1.0f,
    val pressScaleEnabled: Boolean = true,
    val staggerAnimationEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val shelfDensity: ShelfDensity = ShelfDensity.COMFORTABLE,

    // v0.3.0 创新功能与体验开关（向后兼容旧 DataStore JSON）
    val showHeroBanner: Boolean = true,
    val smartCoverFraming: Boolean = true,
    val focusGuideEnabled: Boolean = false,
    val autoReadSpeedWpm: Int = 360,

    // v0.4.0 AGSL 折射玻璃 / 繁简转换 / 多引擎 TTS 朗读偏好（向后兼容旧 DataStore JSON）
    val glassLensEnabled: Boolean = true,
    val glassLensStrength: Float = 1.0f,
    val chineseConvertMode: ChineseConvertMode = ChineseConvertMode.NONE,
    val ttsEngineType: TtsEngineType = TtsEngineType.EDGE_NEURAL,
    val ttsEdgeVoice: String = "zh-CN-YunxiNeural",
    val ttsSpeechRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val ttsSystemEnginePkg: String = "",
    val ttsSystemVoiceName: String = "",
    val ttsCustomProfilesJson: String = "[]",
    val ttsActiveCustomProfileId: String = "",

    // v1.1.0 多角色有声剧场与点字跳读（向后兼容旧 DataStore JSON）
    val ttsMultiRoleEnabled: Boolean = false,
    val ttsRolePresetId: String = "theater_classic",
    val ttsNarrationVoice: String = "zh-CN-YunyangNeural",
    val ttsMaleVoice: String = "zh-CN-YunxiNeural",
    val ttsFemaleVoice: String = "zh-CN-XiaoxiaoNeural",
    val ttsTapToJumpEnabled: Boolean = true,

    // v1.4.0 免费微软神经高清、连贯合成与多角色声线微调（向后兼容旧 DataStore JSON）
    val ttsEdgeHighQuality: Boolean = true,
    val ttsEdgeContextBatching: Boolean = true,
    val ttsDialogueRateDelta: Float = 0.05f,
    val ttsDialoguePitchDelta: Float = 0.03f,

    // v1.5.0 BYOK AI 伴读与省 Token 上下文偏好（向后兼容旧 DataStore JSON）
    val aiProfilesJson: String = "[]",
    val aiActiveProfileId: String = "",
    val aiPersona: String = "WARM_FRIEND",
    val aiCustomSystemPrompt: String = "",
    val aiDefaultContextScope: String = "AGENT_BOOK",
    val aiLocalRecallEnabled: Boolean = true,
    val aiMaxHistoryTurns: Int = 6,

    // v1.6.1 自定义 AI 伴读形象（昵称 + 本地头像）
    val aiCompanionName: String = "Lumina",
    val aiCompanionAvatarPath: String? = null,

    // v1.7.0 AI 伴读全端现代手势尺寸记忆
    val aiPhoneDetent: String = "HALF",
    val aiTabletWidthDp: Float = 396f,

    // v1.7.0 多端云同步配置（百度网盘 / WebDAV）与 7 项独立开关
    val syncProvider: String = "NONE",
    val syncAutoEnabled: Boolean = true,
    val syncLastAt: Long = 0L,
    val syncLastSummary: String = "",
    val webDavPreset: String = "JIANGUOYUN",
    val webDavUrl: String = "https://dav.jianguoyun.com/dav/",
    val webDavUsername: String = "",
    val webDavPassword: String = "",
    val webDavRemoteDir: String = "LuminaRead",
    val baiduAccessToken: String = "",
    val baiduTokenExpiresAt: Long = 0L,
    val baiduUserName: String = "",
    val baiduCustomAppKey: String = "",
    val syncProgressEnabled: Boolean = true,
    val syncAnnotationsEnabled: Boolean = true,
    val syncStatsEnabled: Boolean = true,
    val syncSourcesEnabled: Boolean = true,
    val syncAppearanceEnabled: Boolean = true,
    val syncBookFilesEnabled: Boolean = false,
    val syncAiHistoryEnabled: Boolean = false,

    // v1.7.0 应用内新版检测（GitHub Releases）
    val updateLastCheckedAt: Long = 0L,
    val updateIgnoredVersion: String = "",
    val updateUseMirrorFallback: Boolean = true,

    // v1.19.0 试读模式：默认在线阅读不自动污染书架，可随时切换回自动入架
    val autoAddOnlineBookToShelf: Boolean = false,

    // v1.8.0 原生漫画阅读偏好（向后兼容旧 DataStore JSON）
    val comicReadingMode: String = "WEBTOON",
    val comicDoublePageOnTablet: Boolean = true,
    val comicNightDimAlpha: Float = 0f,
    val comicKeepScreenOn: Boolean = true,

    // v1.9.0 在线搜书历史（最近 12 条，向后兼容旧 DataStore JSON）
    val searchHistoryJson: String = "[]",

    // v1.6.0 每日阅读目标（分钟，向后兼容旧 DataStore JSON）
    val dailyReadingGoalMinutes: Int = 30,

    // v0.5.0 日/夜间主题记忆（向后兼容旧 DataStore JSON）
    val lastLightThemeId: String = "frost_white",
    val lastDarkThemeId: String = "quiet_night_blue",
    val lastLightCustomBgHex: String? = null,
    val lastLightCustomTextHex: String? = null,
    val lastLightCustomAccentHex: String? = null,
    val lastDarkCustomBgHex: String? = null,
    val lastDarkCustomTextHex: String? = null,
    val lastDarkCustomAccentHex: String? = null,

    // v2.0.0 内容净化 / 智能分段排版 / 书架自定义排序 / 自动阅读 / 9宫格触控 / 极速墨水屏
    val textPurifyEnabled: Boolean = true,
    val smartTypesettingEnabled: Boolean = true,
    val textLayoutPreset: TextLayoutPreset = TextLayoutPreset.AUTO,
    val antiTheftAutoHealEnabled: Boolean = true,
    val useCustomTapGrid: Boolean = false,
    val customTapGridJson: String = "",
    val autoReadMode: AutoReadMode = AutoReadMode.CURTAIN_SWEEP,
    val autoReadSpeedCpm: Int = 520,
    val eInkFastMode: Boolean = false,
    val shelfSortMode: String = "RECENT",

    // v3.0.0 出版级中文微排印 / 3档章节扉页 / 沉浸大书房 / 无损护眼暖光 / 本地DSP白噪音
    val chineseMicroTypographyEnabled: Boolean = true,
    val chapterTitleStyle: ChapterTitleStyle = ChapterTitleStyle.CLASSIC_BOOK,
    val eyeCareWarmth: Float = 0f,
    val eyeCareNightOnly: Boolean = false,
    val shelfStudyHeroEnabled: Boolean = true,
    val ambientSoundVolumesJson: String = "{}",
    val ambientDuckWithTts: Boolean = true
)

/**
 * 按 bookId 覆盖的局部配置层：null 表示继承全局 [ReaderConfig]。
 */
@Serializable
data class BookReaderOverrides(
    val themeId: String? = null,
    val customBgColorHex: String? = null,
    val customTextColorHex: String? = null,
    val customAccentColorHex: String? = null,
    val paperTexture: PaperTextureType? = null,
    val paperTextureIntensity: Float? = null,
    val customBackgroundUri: String? = null,
    val softenImagesInDarkMode: Boolean? = null,

    val fontId: String? = null,
    val fontSizeSp: Float? = null,
    val fontWeight: Int? = null,
    val lineHeightMultiplier: Float? = null,
    val paragraphSpacingEm: Float? = null,
    val letterSpacingEm: Float? = null,
    val firstLineIndentEm: Float? = null,
    val marginTopDp: Float? = null,
    val marginBottomDp: Float? = null,
    val marginHorizontalDp: Float? = null,
    val columnGapDp: Float? = null,
    val justifyText: Boolean? = null,

    val columnMode: ColumnMode? = null,
    val readingMode: ReadingMode? = null,
    val pageTurnEffect: PageTurnEffect? = null,
    val showHeader: Boolean? = null,
    val showFooter: Boolean? = null,
    val showClock: Boolean? = null,
    val showBattery: Boolean? = null,
    val showChapterTitle: Boolean? = null,
    val showProgress: Boolean? = null,
    val volumeKeyTurnPage: Boolean? = null,
    val tapZoneScheme: TapZoneScheme? = null,
    val brightnessOverride: Float? = null,
    val keepScreenOn: Boolean? = null,
    val textPurifyEnabled: Boolean? = null,
    val textLayoutPreset: TextLayoutPreset? = null,
    val chineseMicroTypographyEnabled: Boolean? = null,
    val chapterTitleStyle: ChapterTitleStyle? = null,
    val eyeCareWarmth: Float? = null
) {
    fun applyTo(base: ReaderConfig): ReaderConfig = base.copy(
        themeId = themeId ?: base.themeId,
        customBgColorHex = customBgColorHex ?: base.customBgColorHex,
        customTextColorHex = customTextColorHex ?: base.customTextColorHex,
        customAccentColorHex = customAccentColorHex ?: base.customAccentColorHex,
        paperTexture = paperTexture ?: base.paperTexture,
        paperTextureIntensity = paperTextureIntensity ?: base.paperTextureIntensity,
        customBackgroundUri = customBackgroundUri ?: base.customBackgroundUri,
        softenImagesInDarkMode = softenImagesInDarkMode ?: base.softenImagesInDarkMode,
        fontId = fontId ?: base.fontId,
        fontSizeSp = fontSizeSp ?: base.fontSizeSp,
        fontWeight = fontWeight ?: base.fontWeight,
        lineHeightMultiplier = lineHeightMultiplier ?: base.lineHeightMultiplier,
        paragraphSpacingEm = paragraphSpacingEm ?: base.paragraphSpacingEm,
        letterSpacingEm = letterSpacingEm ?: base.letterSpacingEm,
        firstLineIndentEm = firstLineIndentEm ?: base.firstLineIndentEm,
        marginTopDp = marginTopDp ?: base.marginTopDp,
        marginBottomDp = marginBottomDp ?: base.marginBottomDp,
        marginHorizontalDp = marginHorizontalDp ?: base.marginHorizontalDp,
        columnGapDp = columnGapDp ?: base.columnGapDp,
        justifyText = justifyText ?: base.justifyText,
        columnMode = columnMode ?: base.columnMode,
        readingMode = readingMode ?: base.readingMode,
        pageTurnEffect = pageTurnEffect ?: base.pageTurnEffect,
        showHeader = showHeader ?: base.showHeader,
        showFooter = showFooter ?: base.showFooter,
        showClock = showClock ?: base.showClock,
        showBattery = showBattery ?: base.showBattery,
        showChapterTitle = showChapterTitle ?: base.showChapterTitle,
        showProgress = showProgress ?: base.showProgress,
        volumeKeyTurnPage = volumeKeyTurnPage ?: base.volumeKeyTurnPage,
        tapZoneScheme = tapZoneScheme ?: base.tapZoneScheme,
        brightnessOverride = brightnessOverride ?: base.brightnessOverride,
        keepScreenOn = keepScreenOn ?: base.keepScreenOn,
        textPurifyEnabled = textPurifyEnabled ?: base.textPurifyEnabled,
        textLayoutPreset = textLayoutPreset ?: base.textLayoutPreset,
        chineseMicroTypographyEnabled = chineseMicroTypographyEnabled ?: base.chineseMicroTypographyEnabled,
        chapterTitleStyle = chapterTitleStyle ?: base.chapterTitleStyle,
        eyeCareWarmth = eyeCareWarmth ?: base.eyeCareWarmth
    )
}

@Serializable
data class ReaderPreferencesState(
    val globalConfig: ReaderConfig = ReaderConfig(),
    val customFonts: List<CustomFontEntry> = emptyList(),
    val bookOverrides: Map<String, BookReaderOverrides> = emptyMap()
) {
    fun effectiveConfig(bookId: String?): ReaderConfig {
        if (bookId.isNullOrBlank()) return globalConfig
        val overrides = bookOverrides[bookId] ?: return globalConfig
        return overrides.applyTo(globalConfig)
    }

    fun hasBookOverride(bookId: String): Boolean = bookOverrides.containsKey(bookId)
}

class ReaderPreferences(private val context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    private val keyGlobalConfig = stringPreferencesKey("global_config_json")
    private val keyCustomFonts = stringPreferencesKey("custom_fonts_json")
    private val keyBookOverrides = stringPreferencesKey("book_overrides_json")

    val stateFlow: Flow<ReaderPreferencesState> = context.readerPrefsDataStore.data.map { prefs ->
        val globalConfig = prefs[keyGlobalConfig]?.let {
            runCatching { json.decodeFromString<ReaderConfig>(it) }.getOrNull()
        } ?: ReaderConfig()

        val customFonts = prefs[keyCustomFonts]?.let {
            runCatching { json.decodeFromString<List<CustomFontEntry>>(it) }.getOrNull()
        } ?: emptyList()

        val overrides = prefs[keyBookOverrides]?.let {
            runCatching { json.decodeFromString<Map<String, BookReaderOverrides>>(it) }.getOrNull()
        } ?: emptyMap()

        ReaderPreferencesState(
            globalConfig = globalConfig,
            customFonts = customFonts,
            bookOverrides = overrides
        )
    }

    val globalConfigFlow: Flow<ReaderConfig> = stateFlow.map { it.globalConfig }

    val customFontsFlow: Flow<List<CustomFontEntry>> = stateFlow.map { it.customFonts }

    fun observeEffectiveConfig(bookId: String?): Flow<ReaderConfig> =
        stateFlow.map { it.effectiveConfig(bookId) }

    suspend fun getSnapshot(): ReaderPreferencesState = stateFlow.first()

    suspend fun updateGlobalConfig(transform: (ReaderConfig) -> ReaderConfig) {
        context.readerPrefsDataStore.edit { prefs ->
            val current = prefs[keyGlobalConfig]?.let {
                runCatching { json.decodeFromString<ReaderConfig>(it) }.getOrNull()
            } ?: ReaderConfig()
            val updated = transform(current)
            prefs[keyGlobalConfig] = json.encodeToString(updated)
        }
    }

    suspend fun updateBookOverrides(
        bookId: String,
        transform: (BookReaderOverrides) -> BookReaderOverrides
    ) {
        context.readerPrefsDataStore.edit { prefs ->
            val map = prefs[keyBookOverrides]?.let {
                runCatching { json.decodeFromString<MutableMap<String, BookReaderOverrides>>(it) }.getOrNull()
            } ?: mutableMapOf()
            val current = map[bookId] ?: BookReaderOverrides()
            map[bookId] = transform(current)
            prefs[keyBookOverrides] = json.encodeToString<Map<String, BookReaderOverrides>>(map)
        }
    }

    suspend fun clearBookOverrides(bookId: String) {
        context.readerPrefsDataStore.edit { prefs ->
            val map = prefs[keyBookOverrides]?.let {
                runCatching { json.decodeFromString<MutableMap<String, BookReaderOverrides>>(it) }.getOrNull()
            } ?: return@edit
            if (map.remove(bookId) != null) {
                prefs[keyBookOverrides] = json.encodeToString<Map<String, BookReaderOverrides>>(map)
            }
        }
    }

    suspend fun addCustomFont(entry: CustomFontEntry) {
        context.readerPrefsDataStore.edit { prefs ->
            val list = prefs[keyCustomFonts]?.let {
                runCatching { json.decodeFromString<MutableList<CustomFontEntry>>(it) }.getOrNull()
            } ?: mutableListOf()
            list.removeAll { it.id == entry.id || it.filePath == entry.filePath }
            list.add(entry)
            prefs[keyCustomFonts] = json.encodeToString<List<CustomFontEntry>>(list)
        }
    }

    suspend fun removeCustomFont(fontId: String) {
        context.readerPrefsDataStore.edit { prefs ->
            val list = prefs[keyCustomFonts]?.let {
                runCatching { json.decodeFromString<MutableList<CustomFontEntry>>(it) }.getOrNull()
            } ?: return@edit
            if (list.removeAll { it.id == fontId }) {
                prefs[keyCustomFonts] = json.encodeToString<List<CustomFontEntry>>(list)
            }
        }
    }
}
