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
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encodeToString
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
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
    EDGE_ONLY,
    ALL_NEXT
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
enum class ControlSurfaceStyle(val label: String) {
    FLOATING_WHITE("清透水滴"),
    TINTED_GLAZE("沁彩宝石")
}

@Serializable
enum class GlassLightFieldTier(val label: String, val multiplier: Float) {
    SOFT("柔和", 0.68f),
    STANDARD("标准", 1.0f),
    VIVID("璀璨", 1.38f)
}

@Serializable
enum class BackdropTextureStyle(val label: String, val desc: String) {
    PURE("纯净", "零底纹主题本色"),
    SKY_GRAIN("天光纸纹", "天光斜洗与细腻纸纹"),
    OPTICAL_DOTS("光学点阵", "清透匀净微点阵"),
    DIFFUSED_MIST("弥散光雾", "温凉双色柔雾极光")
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

@Serializable(with = ShelfLayoutStyleSerializer::class)
enum class ShelfLayoutStyle(val label: String, val desc: String) {
    CLASSIC_GRID("精装宫格", "纸页厚边与接触影，信息均衡清晰"),
    SHELF_BOARD("层板书柜", "实木纹理或双折射玻璃台面承托"),
    GALLERY_PURE("极简纯享", "画廊海报大片与微光底影，零文字"),
    SPINE_LIBRARY("书脊典藏", "烫金题签布纹书脊，抽拉互动书房")
}

/**
 * 安全反序列化器：老版本持久化值（如已精简的 `EDITORIAL_LIST` 或未知名称）自动无损回退至 [ShelfLayoutStyle.CLASSIC_GRID]。
 */
object ShelfLayoutStyleSerializer : KSerializer<ShelfLayoutStyle> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("ShelfLayoutStyle", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: ShelfLayoutStyle) {
        encoder.encodeString(value.name)
    }

    override fun deserialize(decoder: Decoder): ShelfLayoutStyle {
        val raw = runCatching { decoder.decodeString() }.getOrDefault("")
        return ShelfLayoutStyle.entries.firstOrNull { it.name == raw } ?: ShelfLayoutStyle.CLASSIC_GRID
    }
}

@Serializable
enum class ShelfBoardMaterial(val label: String) {
    WARM_WOOD("温润木纹"),
    FROSTED_GLASS("磨砂玻璃")
}

@Serializable
enum class ShelfBadgeLevel(val label: String, val desc: String) {
    CLEAN("纯净", "零普通角标，仅保留置顶图钉与追更红点"),
    COMPACT("精简", "仅展示云端、离线与漫画等关键状态"),
    FULL("完整", "展示离线章节、网页与完结等完整状态")
}

@Serializable
enum class ShelfHeroStyle(val label: String, val desc: String) {
    COMPACT_ISLAND("紧凑续读岛", "轻盈单行玻璃条，留出更多书架视野"),
    STUDY_HERO("沉浸大书房", "大号精装封面与流光，横滑切换最近三本")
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
    MINIMAL_MAGAZINE("留白文艺", "左对齐精致眉标 + 大方主标题 + 极简短细线"),
    COMPACT_NOVEL("利落简排", "精致章号微徽标 + 紧凑清晰主标题，省空间又耐看")
}

@androidx.compose.runtime.Immutable
@Serializable
data class CustomFontEntry(
    val id: String,
    val name: String,
    val filePath: String
)

/**
 * 单个液态玻璃风格预设的独立参数快照（支持清透水晶 / 均衡磨砂 / 轻磨砂 / 纯纸面各自独立记忆）。
 */
@androidx.compose.runtime.Immutable
@Serializable
data class GlassStylePresetParams(
    val opacity: Float,
    val blurDp: Float,
    val lensEnabled: Boolean,
    val lensStrength: Float,
    val ambientGlowEnabled: Boolean = false,
    val ambientGlowStrength: Float = 0f
)

/**
 * 四套官方液态玻璃预设原厂配方与独立记忆存取引擎（纯 JVM 可测，Room 0 迁移）。
 * - 「清透水晶」参照 Apple iOS 26 Liquid Glass：8% 不透明度 + 5dp 轻盈水波模糊 + 100% 透镜折射（GPU ~2.5ms，满血 120Hz）；
 * - 「均衡磨砂」参照 Apple systemThinMaterial：42% 不透明度 + 12dp 柔雾模糊 + 72% 透镜折射（120Hz 甜点）；
 * - 「轻磨砂」零实时模糊柔和半透，极速省电；
 * - 「纯纸面」100% 实体纸面零干扰。
 */
object GlassPresetProfiles {
    const val PRESET_CRYSTAL = "crystal"
    const val PRESET_BALANCED = "balanced"
    const val PRESET_LITE = "lite"
    const val PRESET_PAPER = "paper"

    private val codec = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun defaultParamsFor(presetId: String): GlassStylePresetParams = when (presetId) {
        PRESET_CRYSTAL -> GlassStylePresetParams(
            opacity = 0.08f,
            blurDp = 5f,
            lensEnabled = true,
            lensStrength = 1.0f,
            ambientGlowEnabled = false,
            ambientGlowStrength = 0f
        )
        PRESET_BALANCED -> GlassStylePresetParams(
            opacity = 0.42f,
            blurDp = 12f,
            lensEnabled = true,
            lensStrength = 0.72f,
            ambientGlowEnabled = false,
            ambientGlowStrength = 0f
        )
        PRESET_LITE -> GlassStylePresetParams(
            opacity = 0.54f,
            blurDp = 12f,
            lensEnabled = false,
            lensStrength = 0.72f,
            ambientGlowEnabled = false,
            ambientGlowStrength = 0f
        )
        else -> GlassStylePresetParams(
            opacity = 0.90f,
            blurDp = 0f,
            lensEnabled = false,
            lensStrength = 0.72f,
            ambientGlowEnabled = false,
            ambientGlowStrength = 0f
        )
    }

    fun glassModeFor(presetId: String): GlassMode = when (presetId) {
        PRESET_CRYSTAL, PRESET_BALANCED -> GlassMode.LIQUID_BLUR
        PRESET_LITE -> GlassMode.FROSTED_LITE
        else -> GlassMode.PURE_PAPER
    }

    fun labelFor(presetId: String): String = when (presetId) {
        PRESET_CRYSTAL -> "清透水晶"
        PRESET_BALANCED -> "均衡磨砂"
        PRESET_LITE -> "轻磨砂"
        else -> "纯纸面"
    }

    /**
     * 解析当前生效的预设 ID：优先尊重显式记录的 `activeGlassPresetId`（防止用户在均衡磨砂里调低透明度时乱跳预设），
     * 并兼容旧版本尚未写入该字段的 DataStore 配置。
     */
    fun resolveActivePresetId(config: ReaderConfig): String {
        val explicit = config.activeGlassPresetId.trim()
        return when (config.glassMode) {
            GlassMode.PURE_PAPER -> PRESET_PAPER
            GlassMode.FROSTED_LITE -> PRESET_LITE
            GlassMode.LIQUID_BLUR -> when (explicit) {
                PRESET_CRYSTAL, PRESET_BALANCED -> explicit
                else -> if (config.glassOpacity <= 0.30f) PRESET_CRYSTAL else PRESET_BALANCED
            }
        }
    }

    fun decodeProfiles(rawJson: String): Map<String, GlassStylePresetParams> {
        if (rawJson.isBlank()) return emptyMap()
        return runCatching {
            codec.decodeFromString<Map<String, GlassStylePresetParams>>(rawJson)
        }.getOrDefault(emptyMap())
    }

    fun encodeProfiles(map: Map<String, GlassStylePresetParams>): String {
        if (map.isEmpty()) return ""
        return runCatching { codec.encodeToString(map) }.getOrDefault("")
    }

    private fun snapshotOf(config: ReaderConfig): GlassStylePresetParams = GlassStylePresetParams(
        opacity = config.glassOpacity.coerceIn(0.06f, 0.90f),
        blurDp = config.glassBlurDp.coerceIn(4f, 32f),
        lensEnabled = config.glassLensEnabled,
        lensStrength = config.glassLensStrength.coerceIn(0.3f, 1.6f),
        ambientGlowEnabled = config.ambientGlowEnabled,
        ambientGlowStrength = config.ambientGlowStrength.coerceIn(0f, 1f)
    )

    /**
     * 切换玻璃材质预设：先保存当前预设的参数快照，再恢复目标预设此前保存的参数（若未改过则用原厂默认）。
     */
    fun switchPreset(config: ReaderConfig, targetPresetId: String): ReaderConfig {
        val normalizedTarget = when (targetPresetId) {
            PRESET_CRYSTAL, PRESET_BALANCED, PRESET_LITE, PRESET_PAPER -> targetPresetId
            else -> PRESET_CRYSTAL
        }
        val currentId = resolveActivePresetId(config)
        val profiles = decodeProfiles(config.glassPresetProfilesJson).toMutableMap()
        profiles[currentId] = snapshotOf(config)

        val targetParams = profiles[normalizedTarget] ?: defaultParamsFor(normalizedTarget)
        val targetMode = glassModeFor(normalizedTarget)
        return config.copy(
            glassMode = targetMode,
            activeGlassPresetId = normalizedTarget,
            glassOpacity = targetParams.opacity.coerceIn(0.06f, 0.90f),
            glassBlurDp = if (targetMode == GlassMode.LIQUID_BLUR) targetParams.blurDp.coerceIn(4f, 32f) else config.glassBlurDp,
            glassLensEnabled = if (targetMode == GlassMode.LIQUID_BLUR) targetParams.lensEnabled else config.glassLensEnabled,
            glassLensStrength = if (targetMode == GlassMode.LIQUID_BLUR) targetParams.lensStrength.coerceIn(0.3f, 1.6f) else config.glassLensStrength,
            ambientGlowEnabled = targetParams.ambientGlowEnabled,
            ambientGlowStrength = targetParams.ambientGlowStrength.coerceIn(0f, 1f),
            glassPresetProfilesJson = encodeProfiles(profiles)
        )
    }

    /**
     * 在当前预设下微调滑块或开关时调用：同步写入当前预设独立存档，且绝不改变 `activeGlassPresetId`。
     */
    fun updateActivePresetParams(
        config: ReaderConfig,
        transform: (ReaderConfig) -> ReaderConfig
    ): ReaderConfig {
        val activeId = resolveActivePresetId(config)
        val updated = transform(config).copy(activeGlassPresetId = activeId)
        val profiles = decodeProfiles(updated.glassPresetProfilesJson).toMutableMap()
        profiles[activeId] = snapshotOf(updated)
        return updated.copy(glassPresetProfilesJson = encodeProfiles(profiles))
    }

    /**
     * 将当前激活的预设一键恢复至原厂官方默认参数，不影响其他 3 套预设的已存自定义参数。
     */
    fun resetActivePresetToDefault(config: ReaderConfig): ReaderConfig {
        val activeId = resolveActivePresetId(config)
        val defaults = defaultParamsFor(activeId)
        val profiles = decodeProfiles(config.glassPresetProfilesJson).toMutableMap()
        profiles.remove(activeId)
        val mode = glassModeFor(activeId)
        return config.copy(
            glassMode = mode,
            activeGlassPresetId = activeId,
            glassOpacity = defaults.opacity,
            glassBlurDp = if (mode == GlassMode.LIQUID_BLUR) defaults.blurDp else config.glassBlurDp,
            glassLensEnabled = if (mode == GlassMode.LIQUID_BLUR) defaults.lensEnabled else config.glassLensEnabled,
            glassLensStrength = if (mode == GlassMode.LIQUID_BLUR) defaults.lensStrength else config.glassLensStrength,
            ambientGlowEnabled = defaults.ambientGlowEnabled,
            ambientGlowStrength = defaults.ambientGlowStrength,
            glassPresetProfilesJson = encodeProfiles(profiles)
        )
    }

    /**
     * 判断当前预设是否偏离原厂官方默认参数（供设置页「恢复默认」按钮高亮判定）。
     */
    fun isActivePresetModified(config: ReaderConfig): Boolean {
        val activeId = resolveActivePresetId(config)
        val def = defaultParamsFor(activeId)
        val glowChanged = config.ambientGlowEnabled != def.ambientGlowEnabled ||
            (config.ambientGlowEnabled && kotlin.math.abs(config.ambientGlowStrength - def.ambientGlowStrength) >= 0.015f)
        return when (activeId) {
            PRESET_PAPER -> glowChanged
            PRESET_LITE -> kotlin.math.abs(config.glassOpacity - def.opacity) >= 0.015f || glowChanged
            else -> kotlin.math.abs(config.glassOpacity - def.opacity) >= 0.015f ||
                kotlin.math.abs(config.glassBlurDp - def.blurDp) >= 0.5f ||
                config.glassLensEnabled != def.lensEnabled ||
                (config.glassLensEnabled && kotlin.math.abs(config.glassLensStrength - def.lensStrength) >= 0.04f) ||
                glowChanged
        }
    }
}

/**
 * 阅读器完整排版与外观配置（Readest 风格）。
 * 全局默认值与单书覆盖层合并后的最终生效配置。
 */
@androidx.compose.runtime.Immutable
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
    val showRemainingChapterPages: Boolean = false,
    val showOverallBookProgress: Boolean = false,
    val volumeKeyTurnPage: Boolean = true,
    val tapZoneScheme: TapZoneScheme = TapZoneScheme.STANDARD_THREE_COL,
    val brightnessOverride: Float? = null,
    val keepScreenOn: Boolean = true,

    // v0.2.0 全量视觉 / 液态玻璃 / 动效 / 沉浸 DIY 偏好（向后兼容旧 DataStore JSON）
    val accentPresetId: String = "theme_default",
    val statusBarMode: StatusBarMode = StatusBarMode.HIDE_IN_READER,
    val extendIntoCutout: Boolean = true,
    val glassMode: GlassMode = GlassMode.LIQUID_BLUR,
    val glassBlurDp: Float = 5f,
    val glassOpacity: Float = 0.08f,
    val ambientGlowEnabled: Boolean = false,
    val ambientGlowStrength: Float = 0f,
    val pureBackgroundMigratedV329: Boolean = false,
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
    val smartCoverFraming: Boolean = false,
    val focusGuideEnabled: Boolean = false,
    val autoReadSpeedWpm: Int = 360,

    // v0.4.0 AGSL 折射玻璃 / 繁简转换 / 多引擎 TTS 朗读偏好（向后兼容旧 DataStore JSON）
    val glassLensEnabled: Boolean = true,
    val glassLensStrength: Float = 1.0f,
    // v3.2.9 玻璃边缘手持微倾流动高光（低频重力传感器驱动，息屏/纯看书自动零耗电停用）
    val glassTiltHighlightEnabled: Boolean = true,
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
    val syncDeviceId: String = "",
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
    val ambientDuckWithTts: Boolean = true,

    // v3.3.0 双轨强调色与日/夜独立强调色偏好（向后兼容旧 DataStore JSON，不修改 Room schema）
    val separateDayNightAccent: Boolean = false,
    val lightAccentPresetId: String = "theme_default",
    val darkAccentPresetId: String = "theme_default",

    // v3.2.15 书架 4 套核心陈列样式 / 层板材质 / 角标降噪 / Hero 形态 / 动态氛围背景（纯 DataStore 持久化，安全兼容旧配置）
    val shelfLayoutStyle: ShelfLayoutStyle = ShelfLayoutStyle.CLASSIC_GRID,
    val shelfBoardMaterial: ShelfBoardMaterial = ShelfBoardMaterial.WARM_WOOD,
    val shelfBadgeLevel: ShelfBadgeLevel = ShelfBadgeLevel.COMPACT,
    val shelfHeroStyle: ShelfHeroStyle = ShelfHeroStyle.COMPACT_ISLAND,
    val ambientShelfCanvas: Boolean = false,

    // v3.2.2 Apple 双流派控件表面风格（留白浮片 / 轻彩琉璃，纯 DataStore 持久化，向后兼容旧 JSON）
    val controlSurfaceStyle: ControlSurfaceStyle = ControlSurfaceStyle.FLOATING_WHITE,

    // v3.2.5 四套玻璃预设显式 ID、独立参数存档与新版本通知栏推送开关（纯 DataStore 持久化，向后兼容旧 JSON）
    val activeGlassPresetId: String = GlassPresetProfiles.PRESET_CRYSTAL,
    val glassPresetProfilesJson: String = "",
    val updatePushNotificationEnabled: Boolean = true,

    // v3.2.9 物理空间光场四重进阶可调参数（纯 DataStore 持久化，0 额外 FBO，向后兼容旧 JSON）
    val glassLightFieldTier: GlassLightFieldTier = GlassLightFieldTier.STANDARD,
    val glassLightIntensity: Float = 1.0f,
    val glassPrismDispersion: Float = 0.90f,
    val glassInnerCausticStrength: Float = 0.85f,
    val glassScrollParallaxStrength: Float = 1.0f,
    val glassTouchSpecularEnabled: Boolean = true,
    val glassAccentRimTintStrength: Float = 0.55f,

    // v3.2.11 四档初始背景质感（纯 DataStore 持久化，仅作用于主壳 LuminaBackdrop，阅读器正文零干扰）
    val backdropTextureStyle: BackdropTextureStyle = BackdropTextureStyle.DIFFUSED_MIST,
    val backdropTextureStrength: Float = 0.72f,
    // v3.3.1 全背景质感联动强调色天光微染强度（0% 纯净原色 ~ 100% 浓郁氛围，默认 45% 清透舒心）
    val accentBackdropTintStrength: Float = 0.45f,

    // v3.5.0 每次打开自动检测新版、平板触控笔双通道适配与上次高亮样式记忆（纯 DataStore 持久化，0 Room 迁移）
    val updateAutoCheckOnLaunch: Boolean = true,
    val stylusDirectHighlightEnabled: Boolean = true,
    val stylusHoverPreviewEnabled: Boolean = true,
    val stylusSideKeyTurnPage: Boolean = true,
    val lastHighlightColorHex: String = "#F6D365",
    val lastHighlightStyle: String = "HIGHLIGHT",
    // v3.7.0 外观配置真实变更时间戳（自动维护，供多端外观同步精准判断新旧，防旧设备覆盖新外观）
    val appearanceUpdatedAt: Long = 0L
)

/**
 * 按 bookId 覆盖的局部配置层：null 表示继承全局 [ReaderConfig]。
 */
@androidx.compose.runtime.Immutable
@Serializable
data class BookReaderOverrides(
    val themeId: String? = null,
    val customBgColorHex: String? = null,
    val customTextColorHex: String? = null,
    val customAccentColorHex: String? = null,
    val accentPresetId: String? = null,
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
    val showRemainingChapterPages: Boolean? = null,
    val showOverallBookProgress: Boolean? = null,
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
    fun applyTo(base: ReaderConfig): ReaderConfig {
        val resolvedCustomAccent = when {
            customAccentColorHex != null -> customAccentColorHex
            accentPresetId != null -> null
            else -> base.customAccentColorHex
        }
        return base.copy(
            themeId = themeId ?: base.themeId,
            customBgColorHex = customBgColorHex ?: base.customBgColorHex,
            customTextColorHex = customTextColorHex ?: base.customTextColorHex,
            customAccentColorHex = resolvedCustomAccent,
            accentPresetId = accentPresetId ?: base.accentPresetId,
            lightAccentPresetId = accentPresetId ?: base.lightAccentPresetId,
            darkAccentPresetId = accentPresetId ?: base.darkAccentPresetId,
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
        showRemainingChapterPages = showRemainingChapterPages ?: base.showRemainingChapterPages,
        showOverallBookProgress = showOverallBookProgress ?: base.showOverallBookProgress,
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
}

@androidx.compose.runtime.Immutable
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

    companion object {
        /**
         * v3.2.9 一次性纯净本色背景迁移：
         * 将旧版默认开启的蓝/黄背景染色光晕收敛为关闭（含已保存预设快照），
         * 迁移后若用户主动开启微光则永久尊重用户选择。
         */
        internal fun normalizeV329PureBackground(raw: ReaderConfig): ReaderConfig {
            if (raw.pureBackgroundMigratedV329) return raw
            val existingProfiles = GlassPresetProfiles.decodeProfiles(raw.glassPresetProfilesJson)
            val cleanedProfilesJson = if (existingProfiles.isEmpty()) {
                raw.glassPresetProfilesJson
            } else {
                val cleaned = existingProfiles.mapValues { (_, p) ->
                    p.copy(ambientGlowEnabled = false, ambientGlowStrength = 0f)
                }
                GlassPresetProfiles.encodeProfiles(cleaned)
            }
            return raw.copy(
                ambientGlowEnabled = false,
                ambientGlowStrength = 0f,
                glassPresetProfilesJson = cleanedProfilesJson,
                pureBackgroundMigratedV329 = true
            )
        }
    }

    val stateFlow: Flow<ReaderPreferencesState> = context.readerPrefsDataStore.data.map { prefs ->
        val globalConfig = prefs[keyGlobalConfig]?.let {
            runCatching { json.decodeFromString<ReaderConfig>(it) }.getOrNull()
        }?.let { normalizeV329PureBackground(it) } ?: ReaderConfig(pureBackgroundMigratedV329 = true)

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
            }?.let { normalizeV329PureBackground(it) } ?: ReaderConfig(pureBackgroundMigratedV329 = true)
            val rawUpdated = transform(current).copy(pureBackgroundMigratedV329 = true)
            val appearanceChanged = rawUpdated.appearanceUpdatedAt == current.appearanceUpdatedAt &&
                com.luminaread.app.core.sync.SyncedAppearance.fromConfig(current, updatedAt = 0L) !=
                com.luminaread.app.core.sync.SyncedAppearance.fromConfig(rawUpdated, updatedAt = 0L)
            val updated = if (appearanceChanged) {
                rawUpdated.copy(appearanceUpdatedAt = System.currentTimeMillis())
            } else {
                rawUpdated
            }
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
