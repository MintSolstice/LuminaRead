package com.luminaread.app.core.sync

import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.data.prefs.BackdropTextureStyle
import com.luminaread.app.data.prefs.ChineseConvertMode
import com.luminaread.app.data.prefs.ColumnMode
import com.luminaread.app.data.prefs.CornerRadiusStyle
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.MotionStyle
import com.luminaread.app.data.prefs.PageTurnEffect
import com.luminaread.app.data.prefs.PaperTextureType
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.ReadingMode
import com.luminaread.app.data.prefs.ShelfDensity
import com.luminaread.app.data.prefs.StatusBarMode
import com.luminaread.app.data.prefs.TapZoneScheme
import kotlinx.serialization.Serializable
import java.io.File
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

enum class SyncProviderType(val label: String, val subtitle: String) {
    NONE("未启用", "仅本地使用或手动备份"),
    BAIDU_NETDISK("百度网盘", "一键授权，专属目录安全同步"),
    WEBDAV("WebDAV", "坚果云 / Alist / Nextcloud / NAS");

    companion object {
        fun parse(raw: String): SyncProviderType =
            entries.firstOrNull { it.name == raw } ?: NONE
    }
}

enum class WebDavPreset(
    val label: String,
    val defaultUrl: String,
    val guideSteps: List<String>
) {
    JIANGUOYUN(
        label = "坚果云",
        defaultUrl = "https://dav.jianguoyun.com/dav/",
        guideSteps = listOf(
            "打开坚果云电脑客户端 → 左下角「设置」→「第三方应用管理」",
            "添加应用（名称填 LuminaRead）并点击「生成密码」",
            "用户名填坚果云注册邮箱，密码填刚刚生成的「应用密码」"
        )
    ),
    ALIST(
        label = "Alist / OpenList",
        defaultUrl = "https://你的域名/dav/",
        guideSteps = listOf(
            "在 Alist 后台确认用户已开启 WebDAV 读取与写入权限",
            "服务器地址填写 `http(s)://地址:端口/dav/`",
            "用户名与密码填写你的 Alist 登录凭据"
        )
    ),
    NEXTCLOUD(
        label = "Nextcloud / NAS",
        defaultUrl = "https://你的域名/remote.php/dav/files/用户名/",
        guideSteps = listOf(
            "在 Nextcloud 左下角设置复制 WebDAV 完整地址",
            "群晖/飞牛等 NAS 填入 `http(s)://内网IP:5005/`",
            "建议使用单独生成的「应用密码」以保障安全"
        )
    ),
    CUSTOM(
        label = "自定义",
        defaultUrl = "",
        guideSteps = listOf(
            "填写支持标准 WebDAV (PROPFIND/MKCOL/GET/PUT) 的地址",
            "建议启用 HTTPS 并确保账号具备目标目录读写权限",
            "填写完成后点击下方「测试连接」验证连通性"
        )
    );

    companion object {
        fun parse(raw: String): WebDavPreset =
            entries.firstOrNull { it.name == raw } ?: JIANGUOYUN
    }
}

object SyncEntityTypes {
    const val BOOK = "BOOK"
    const val BOOKMARK = "BOOKMARK"
    const val HIGHLIGHT = "HIGHLIGHT"
    const val SOURCE = "SOURCE"
    const val AI_MESSAGE = "AI_MESSAGE"
}

/**
 * 跨设备确定性书籍指纹匹配器。
 * 不依赖本机随机 bookId 或绝对文件路径，保证手机/平板各自导入同一本书也能精准对齐进度与批注。
 */
object BookFingerprintMatcher {
    private val TITLE_NOISE_SUFFIX_RE = Regex(
        """(?:[\(\[（【]\s*(?:精校版?|校对版?|无删减版?|完整版?|修正版?|全本|完结|全集|实体版?|txt|epub|漫画)\s*[\)\]）】]|(?:精校版|无删减|全本|完结版|修正版|\btxt\b|\bepub\b))$""",
        RegexOption.IGNORE_CASE
    )
    private val AUTHOR_NOISE_RE = Regex(
        """^(?:作者|原著|编著|主编|撰文|著|文|绘)\s*[:：/·\-\s]*|(?:\s*(?:著|编著|原著|作品|出品))$"""
    )

    fun normalizeText(raw: String): String {
        val nfkc = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        return nfkc
            .lowercase(Locale.ROOT)
            .replace(Regex("[\\s\\p{Punct}《》【】（）()·—_\\-]+"), "")
            .trim()
    }

    fun cleanTitleForMatch(raw: String): String {
        var s = Normalizer.normalize(raw, Normalizer.Form.NFKC).trim()
        repeat(3) {
            val next = s.replace(TITLE_NOISE_SUFFIX_RE, "").trim()
            if (next == s || next.isBlank()) return@repeat
            s = next
        }
        return normalizeText(s)
    }

    fun cleanAuthorForMatch(raw: String): String {
        val nfkc = Normalizer.normalize(raw, Normalizer.Form.NFKC).trim()
        val cleaned = nfkc.replace(AUTHOR_NOISE_RE, "").trim()
        val norm = normalizeText(cleaned)
        return if (norm in setOf("未知", "佚名", "unknown", "无")) "" else norm
    }

    fun isComicOrigin(originType: String?): Boolean =
        originType == "LOCAL_COMIC" || originType == "ONLINE_COMIC"

    fun isOnlineOrigin(originType: String?, onlineBookUrl: String? = null): Boolean =
        originType == "ONLINE" || originType == "ONLINE_BOOK" || originType == "ONLINE_COMIC" ||
            !onlineBookUrl.isNullOrBlank()

    fun titleAuthorKey(title: String, author: String): String {
        val normTitle = normalizeText(title)
        val normAuthor = normalizeText(author)
        return "$normTitle|$normAuthor"
    }

    fun cleanedTitleAuthorKey(title: String, author: String): String {
        val t = cleanTitleForMatch(title)
        val a = cleanAuthorForMatch(author)
        return "$t|$a"
    }

    /**
     * 三级确定性跨设备核对（兼容不同书源、本地/在线混读与空作者书源，严格隔离小说与漫画）：
     * - L1：syncKey 精确命中；
     * - L2：去噪后的 `cleanTitle|cleanAuthor` 精确命中（支持同一本书在不同书源、甚至本地与在线之间无缝核对）；
     * - L3：单边空作者安全匹配（仅当一方作者缺失且同类媒体中清洗书名唯一命中时配对，杜绝重复建书）。
     */
    fun findBestLocalMatch(
        remoteSyncKey: String,
        remoteTitle: String,
        remoteAuthor: String,
        remoteOriginType: String,
        localBooks: List<BookEntity>
    ): BookEntity? {
        if (localBooks.isEmpty()) return null
        val remoteComic = isComicOrigin(remoteOriginType)
        val sameMedia = localBooks.filter { isComicOrigin(it.originType) == remoteComic }
        if (sameMedia.isEmpty()) return null

        // L1: syncKey 精确匹配
        if (remoteSyncKey.isNotBlank()) {
            sameMedia.firstOrNull { it.syncKey == remoteSyncKey }?.let { return it }
        }

        // L2: 规范化书名 + 作者匹配（包含原始 titleAuthorKey 与去噪 cleanedTitleAuthorKey）
        val rawKey = titleAuthorKey(remoteTitle, remoteAuthor)
        sameMedia.firstOrNull { titleAuthorKey(it.title, it.author) == rawKey }?.let { return it }

        val remoteCleanTitle = cleanTitleForMatch(remoteTitle)
        if (remoteCleanTitle.isEmpty()) return null
        val remoteCleanAuthor = cleanAuthorForMatch(remoteAuthor)
        if (remoteCleanAuthor.isNotEmpty()) {
            sameMedia.firstOrNull {
                cleanTitleForMatch(it.title) == remoteCleanTitle &&
                    cleanAuthorForMatch(it.author) == remoteCleanAuthor
            }?.let { return it }
        }

        // L3: 单边或双边空作者时，若清洗书名在本机同类书籍中唯一命中，则安全核对为同一本书
        val sameTitleCandidates = sameMedia.filter { cleanTitleForMatch(it.title) == remoteCleanTitle }
        if (sameTitleCandidates.size == 1) {
            val only = sameTitleCandidates.first()
            val localCleanAuthor = cleanAuthorForMatch(only.author)
            if (remoteCleanAuthor.isEmpty() || localCleanAuthor.isEmpty() ||
                remoteCleanAuthor.contains(localCleanAuthor) || localCleanAuthor.contains(remoteCleanAuthor)
            ) {
                return only
            }
        }
        return null
    }

    fun computeForBook(book: BookEntity): String {
        if (book.syncKey.isNotBlank()) return book.syncKey
        val isOnline = isOnlineOrigin(book.originType, book.onlineBookUrl)
        val isComic = isComicOrigin(book.originType)
        val normTitle = normalizeText(book.title)
        val normAuthor = normalizeText(book.author)
        return when {
            isOnline && isComic -> "online_comic:" + sha256Short("$normTitle|$normAuthor")
            isOnline -> "online:" + sha256Short("$normTitle|$normAuthor")
            else -> {
                val fileSize = resolveLocalContentSize(book)
                val prefix = if (isComic) "local_comic:" else "local:"
                if (fileSize > 0L) {
                    prefix + sha256Short("$normTitle|$normAuthor|$fileSize")
                } else {
                    prefix + sha256Short("$normTitle|$normAuthor|${book.chapterCount}|${book.totalCharCount}")
                }
            }
        }
    }

    fun computeLocalFingerprint(title: String, author: String, fileSizeBytes: Long): String {
        val normTitle = normalizeText(title)
        val normAuthor = normalizeText(author)
        return "local:" + sha256Short("$normTitle|$normAuthor|$fileSizeBytes")
    }

    fun computeOnlineFingerprint(title: String, author: String): String {
        val normTitle = normalizeText(title)
        val normAuthor = normalizeText(author)
        return "online:" + sha256Short("$normTitle|$normAuthor")
    }

    fun bookmarkKey(bookSyncKey: String, chapterIndex: Int, charOffset: Int, snippet: String): String =
        sha256Short("$bookSyncKey|$chapterIndex|$charOffset|${normalizeText(snippet).take(32)}")

    fun highlightKey(
        bookSyncKey: String,
        chapterIndex: Int,
        startOffset: Int,
        endOffset: Int,
        selectedText: String
    ): String = sha256Short("$bookSyncKey|$chapterIndex|$startOffset|$endOffset|${normalizeText(selectedText).take(40)}")

    fun sessionKey(bookSyncKey: String, startedAt: Long, durationSeconds: Int): String =
        sha256Short("$bookSyncKey|$startedAt|$durationSeconds")

    fun aiMessageKey(bookSyncKey: String, topicId: Long, role: String, createdAt: Long, content: String): String =
        sha256Short("$bookSyncKey|$topicId|$role|$createdAt|${content.take(40)}")

    private fun resolveLocalContentSize(book: BookEntity): Long {
        if (book.rootDir.isBlank()) return 0L
        val dir = File(book.rootDir)
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        val orig = dir.listFiles()?.firstOrNull {
            it.isFile && (
                it.name.endsWith(".epub", true) ||
                    it.name.endsWith(".txt", true) ||
                    it.name.endsWith(".cbz", true)
                )
        }
        return orig?.length() ?: 0L
    }

    fun sha256Short(input: String, hexLength: Int = 24): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format(Locale.US, "%02x", b))
        }
        return sb.toString().take(hexLength)
    }
}

@Serializable
data class SyncManifest(
    val schemaVersion: Int = 1,
    val appVersion: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val deviceName: String = "",
    val deviceId: String = "",
    val booksUpdatedAt: Long = 0L,
    val sourcesUpdatedAt: Long = 0L,
    val annotationsUpdatedAt: Long = 0L,
    val statsUpdatedAt: Long = 0L,
    val appearanceUpdatedAt: Long = 0L,
    val aiHistoryUpdatedAt: Long = 0L,
    val tombstones: List<SyncedTombstone> = emptyList()
)

@Serializable
data class SyncedTombstone(
    val entityType: String,
    val entityKey: String,
    val deletedAt: Long
)

@Serializable
data class SyncedBookRecord(
    val syncKey: String,
    val title: String,
    val author: String = "",
    val originType: String = "LOCAL_EPUB",
    val sourceUrl: String? = null,
    val onlineBookUrl: String? = null,
    val groupName: String = "默认书架",
    val chapterCount: Int = 0,
    val totalCharCount: Long = 0L,
    val currentChapterIndex: Int = 0,
    val currentCharOffset: Int = 0,
    val overallProgress: Float = 0f,
    val totalReadSeconds: Long = 0L,
    val isFinished: Boolean = false,
    val isPinned: Boolean = false,
    val addedAt: Long = 0L,
    val lastReadAt: Long = 0L,
    val updatedAt: Long = 0L,
    val remoteFileName: String? = null,
    val remoteFileSize: Long = 0L,
    val coverUrl: String? = null,
    val remoteCoverName: String? = null,
    val description: String = "",
    val currentChapterTitle: String = "",
    val lastDeviceId: String = "",
    val lastDeviceName: String = ""
)

@Serializable
data class BooksProgressBundle(
    val updatedAt: Long = 0L,
    val books: List<SyncedBookRecord> = emptyList()
)

@Serializable
data class SyncedBookmark(
    val entityKey: String,
    val bookSyncKey: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val charOffset: Int,
    val snippet: String,
    val createdAt: Long
)

@Serializable
data class SyncedHighlight(
    val entityKey: String,
    val bookSyncKey: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val startOffset: Int,
    val endOffset: Int,
    val selectedText: String,
    val note: String = "",
    val colorHex: String = "#F6D365",
    val style: String = "HIGHLIGHT",
    val createdAt: Long,
    val updatedAt: Long
)

@Serializable
data class AnnotationBundle(
    val updatedAt: Long = 0L,
    val bookmarks: List<SyncedBookmark> = emptyList(),
    val highlights: List<SyncedHighlight> = emptyList()
)

@Serializable
data class SyncedSession(
    val entityKey: String,
    val bookSyncKey: String,
    val dateEpochDay: Long,
    val startedAt: Long,
    val endedAt: Long,
    val durationSeconds: Int,
    val charsRead: Int = 0,
    val pagesTurned: Int = 0
)

@Serializable
data class StatsBundle(
    val updatedAt: Long = 0L,
    val dailyReadingGoalMinutes: Int = 30,
    val sessions: List<SyncedSession> = emptyList()
)

@Serializable
data class SyncedSource(
    val bookSourceUrl: String,
    val bookSourceName: String,
    val bookSourceGroup: String? = null,
    val bookSourceType: Int = 0,
    val enabled: Boolean = true,
    val enabledExplore: Boolean = true,
    val customOrder: Int = 0,
    val weight: Int = 0,
    val respondTime: Long = 180000L,
    val ruleJson: String,
    val lastUpdateTime: Long = 0L
)

@Serializable
data class SyncedSourceSubscription(
    val url: String,
    val name: String,
    val autoSync: Boolean = true,
    val createdAt: Long = 0L
)

@Serializable
data class SourcesBundle(
    val updatedAt: Long = 0L,
    val sources: List<SyncedSource> = emptyList(),
    val subscriptions: List<SyncedSourceSubscription> = emptyList()
)

/**
 * 严格白名单脱敏的外观与排版配置：
 * 绝不包含 AI API Key、自定义 TTS Key、WebDAV 密码、百度 Token 或本机文件绝对路径。
 */
@Serializable
data class SyncedAppearance(
    val updatedAt: Long = 0L,
    val themeId: String = "frost_white",
    val customBgColorHex: String? = null,
    val customTextColorHex: String? = null,
    val customAccentColorHex: String? = null,
    val paperTexture: PaperTextureType = PaperTextureType.RICE_PAPER,
    val paperTextureIntensity: Float = 0.38f,
    val softenImagesInDarkMode: Boolean = true,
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
    val keepScreenOn: Boolean = true,
    val accentPresetId: String = "theme_default",
    val separateDayNightAccent: Boolean = false,
    val lightAccentPresetId: String = "theme_default",
    val darkAccentPresetId: String = "theme_default",
    val statusBarMode: StatusBarMode = StatusBarMode.HIDE_IN_READER,
    val extendIntoCutout: Boolean = true,
    val focusGuideEnabled: Boolean = false,
    val autoReadSpeedWpm: Int = 360,
    val comicReadingMode: String = "WEBTOON",
    val comicDoublePageOnTablet: Boolean = true,
    val comicNightDimAlpha: Float = 0f,
    val comicKeepScreenOn: Boolean = true,
    val eyeCareWarmth: Float = 0f,
    val eyeCareNightOnly: Boolean = false,
    val shelfStudyHeroEnabled: Boolean = true,
    val useCustomTapGrid: Boolean = false,
    val customTapGridJson: String = "",
    val glassMode: GlassMode = GlassMode.LIQUID_BLUR,
    val glassBlurDp: Float = 18f,
    val glassOpacity: Float = 0.56f,
    val activeGlassPresetId: String = "crystal",
    val controlSurfaceStyle: com.luminaread.app.data.prefs.ControlSurfaceStyle = com.luminaread.app.data.prefs.ControlSurfaceStyle.FLOATING_WHITE,
    val glassLightFieldTier: com.luminaread.app.data.prefs.GlassLightFieldTier = com.luminaread.app.data.prefs.GlassLightFieldTier.STANDARD,
    val glassLightIntensity: Float = 1.0f,
    val glassPrismDispersion: Float = 0.90f,
    val glassInnerCausticStrength: Float = 0.85f,
    val glassAccentRimTintStrength: Float = 0.55f,
    val glassScrollParallaxStrength: Float = 0.72f,
    val glassTiltHighlightEnabled: Boolean = true,
    val glassTouchSpecularEnabled: Boolean = true,
    val ambientGlowEnabled: Boolean = false,
    val ambientGlowStrength: Float = 0.45f,
    val backdropTextureStyle: BackdropTextureStyle = BackdropTextureStyle.DIFFUSED_MIST,
    val backdropTextureStrength: Float = 0.72f,
    val accentBackdropTintStrength: Float = 0.45f,
    val cornerRadiusStyle: CornerRadiusStyle = CornerRadiusStyle.SOFT,
    val motionStyle: MotionStyle = MotionStyle.FLUID,
    val motionSpeedScale: Float = 1.0f,
    val pressScaleEnabled: Boolean = true,
    val staggerAnimationEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val shelfDensity: ShelfDensity = ShelfDensity.COMFORTABLE,
    val shelfLayoutStyle: com.luminaread.app.data.prefs.ShelfLayoutStyle = com.luminaread.app.data.prefs.ShelfLayoutStyle.CLASSIC_GRID,
    val shelfHeroStyle: com.luminaread.app.data.prefs.ShelfHeroStyle = com.luminaread.app.data.prefs.ShelfHeroStyle.COMPACT_ISLAND,
    val shelfBoardMaterial: com.luminaread.app.data.prefs.ShelfBoardMaterial = com.luminaread.app.data.prefs.ShelfBoardMaterial.FROSTED_GLASS,
    val shelfBadgeLevel: com.luminaread.app.data.prefs.ShelfBadgeLevel = com.luminaread.app.data.prefs.ShelfBadgeLevel.COMPACT,
    val ambientShelfCanvas: Boolean = true,
    val showHeroBanner: Boolean = true,
    val smartCoverFraming: Boolean = false,
    val glassLensEnabled: Boolean = true,
    val glassLensStrength: Float = 1.0f,
    val chineseConvertMode: ChineseConvertMode = ChineseConvertMode.NONE,
    val textPurifyEnabled: Boolean = true,
    val smartTypesettingEnabled: Boolean = true,
    val chineseMicroTypographyEnabled: Boolean = true,
    val textLayoutPreset: com.luminaread.app.data.prefs.TextLayoutPreset = com.luminaread.app.data.prefs.TextLayoutPreset.AUTO,
    val chapterTitleStyle: com.luminaread.app.data.prefs.ChapterTitleStyle = com.luminaread.app.data.prefs.ChapterTitleStyle.CLASSIC_BOOK,
    val dailyReadingGoalMinutes: Int = 30,
    val lastLightThemeId: String = "frost_white",
    val lastDarkThemeId: String = "quiet_night_blue"
) {
    companion object {
        fun fromConfig(config: ReaderConfig, updatedAt: Long = System.currentTimeMillis()): SyncedAppearance =
            SyncedAppearance(
                updatedAt = updatedAt,
                themeId = config.themeId,
                customBgColorHex = config.customBgColorHex,
                customTextColorHex = config.customTextColorHex,
                customAccentColorHex = config.customAccentColorHex,
                paperTexture = config.paperTexture,
                paperTextureIntensity = config.paperTextureIntensity,
                softenImagesInDarkMode = config.softenImagesInDarkMode,
                fontId = config.fontId,
                fontSizeSp = config.fontSizeSp,
                fontWeight = config.fontWeight,
                lineHeightMultiplier = config.lineHeightMultiplier,
                paragraphSpacingEm = config.paragraphSpacingEm,
                letterSpacingEm = config.letterSpacingEm,
                firstLineIndentEm = config.firstLineIndentEm,
                marginTopDp = config.marginTopDp,
                marginBottomDp = config.marginBottomDp,
                marginHorizontalDp = config.marginHorizontalDp,
                columnGapDp = config.columnGapDp,
                justifyText = config.justifyText,
                columnMode = config.columnMode,
                readingMode = config.readingMode,
                pageTurnEffect = config.pageTurnEffect,
                showHeader = config.showHeader,
                showFooter = config.showFooter,
                showClock = config.showClock,
                showBattery = config.showBattery,
                showChapterTitle = config.showChapterTitle,
                showProgress = config.showProgress,
                showRemainingChapterPages = config.showRemainingChapterPages,
                showOverallBookProgress = config.showOverallBookProgress,
                volumeKeyTurnPage = config.volumeKeyTurnPage,
                tapZoneScheme = config.tapZoneScheme,
                keepScreenOn = config.keepScreenOn,
                accentPresetId = config.accentPresetId,
                separateDayNightAccent = config.separateDayNightAccent,
                lightAccentPresetId = config.lightAccentPresetId,
                darkAccentPresetId = config.darkAccentPresetId,
                statusBarMode = config.statusBarMode,
                extendIntoCutout = config.extendIntoCutout,
                focusGuideEnabled = config.focusGuideEnabled,
                autoReadSpeedWpm = config.autoReadSpeedWpm,
                comicReadingMode = config.comicReadingMode,
                comicDoublePageOnTablet = config.comicDoublePageOnTablet,
                comicNightDimAlpha = config.comicNightDimAlpha,
                comicKeepScreenOn = config.comicKeepScreenOn,
                eyeCareWarmth = config.eyeCareWarmth,
                eyeCareNightOnly = config.eyeCareNightOnly,
                shelfStudyHeroEnabled = config.shelfStudyHeroEnabled,
                useCustomTapGrid = config.useCustomTapGrid,
                customTapGridJson = config.customTapGridJson,
                glassMode = config.glassMode,
                glassBlurDp = config.glassBlurDp,
                glassOpacity = config.glassOpacity,
                activeGlassPresetId = config.activeGlassPresetId,
                controlSurfaceStyle = config.controlSurfaceStyle,
                glassLightFieldTier = config.glassLightFieldTier,
                glassLightIntensity = config.glassLightIntensity,
                glassPrismDispersion = config.glassPrismDispersion,
                glassInnerCausticStrength = config.glassInnerCausticStrength,
                glassAccentRimTintStrength = config.glassAccentRimTintStrength,
                glassScrollParallaxStrength = config.glassScrollParallaxStrength,
                glassTiltHighlightEnabled = config.glassTiltHighlightEnabled,
                glassTouchSpecularEnabled = config.glassTouchSpecularEnabled,
                ambientGlowEnabled = config.ambientGlowEnabled,
                ambientGlowStrength = config.ambientGlowStrength,
                backdropTextureStyle = config.backdropTextureStyle,
                backdropTextureStrength = config.backdropTextureStrength,
                accentBackdropTintStrength = config.accentBackdropTintStrength,
                cornerRadiusStyle = config.cornerRadiusStyle,
                motionStyle = config.motionStyle,
                motionSpeedScale = config.motionSpeedScale,
                pressScaleEnabled = config.pressScaleEnabled,
                staggerAnimationEnabled = config.staggerAnimationEnabled,
                hapticsEnabled = config.hapticsEnabled,
                shelfDensity = config.shelfDensity,
                shelfLayoutStyle = config.shelfLayoutStyle,
                shelfHeroStyle = config.shelfHeroStyle,
                shelfBoardMaterial = config.shelfBoardMaterial,
                shelfBadgeLevel = config.shelfBadgeLevel,
                ambientShelfCanvas = config.ambientShelfCanvas,
                showHeroBanner = config.showHeroBanner,
                smartCoverFraming = config.smartCoverFraming,
                glassLensEnabled = config.glassLensEnabled,
                glassLensStrength = config.glassLensStrength,
                chineseConvertMode = config.chineseConvertMode,
                textPurifyEnabled = config.textPurifyEnabled,
                smartTypesettingEnabled = config.smartTypesettingEnabled,
                chineseMicroTypographyEnabled = config.chineseMicroTypographyEnabled,
                textLayoutPreset = config.textLayoutPreset,
                chapterTitleStyle = config.chapterTitleStyle,
                dailyReadingGoalMinutes = config.dailyReadingGoalMinutes,
                lastLightThemeId = config.lastLightThemeId,
                lastDarkThemeId = config.lastDarkThemeId
            )
    }

    fun applyTo(base: ReaderConfig): ReaderConfig = base.copy(
        themeId = themeId,
        customBgColorHex = customBgColorHex,
        customTextColorHex = customTextColorHex,
        customAccentColorHex = customAccentColorHex,
        paperTexture = paperTexture,
        paperTextureIntensity = paperTextureIntensity,
        softenImagesInDarkMode = softenImagesInDarkMode,
        fontId = fontId,
        fontSizeSp = fontSizeSp,
        fontWeight = fontWeight,
        lineHeightMultiplier = lineHeightMultiplier,
        paragraphSpacingEm = paragraphSpacingEm,
        letterSpacingEm = letterSpacingEm,
        firstLineIndentEm = firstLineIndentEm,
        marginTopDp = marginTopDp,
        marginBottomDp = marginBottomDp,
        marginHorizontalDp = marginHorizontalDp,
        columnGapDp = columnGapDp,
        justifyText = justifyText,
        columnMode = columnMode,
        readingMode = readingMode,
        pageTurnEffect = pageTurnEffect,
        showHeader = showHeader,
        showFooter = showFooter,
        showClock = showClock,
        showBattery = showBattery,
        showChapterTitle = showChapterTitle,
        showProgress = showProgress,
        showRemainingChapterPages = showRemainingChapterPages,
        showOverallBookProgress = showOverallBookProgress,
        volumeKeyTurnPage = volumeKeyTurnPage,
        tapZoneScheme = tapZoneScheme,
        keepScreenOn = keepScreenOn,
        accentPresetId = accentPresetId,
        separateDayNightAccent = separateDayNightAccent,
        lightAccentPresetId = lightAccentPresetId,
        darkAccentPresetId = darkAccentPresetId,
        statusBarMode = statusBarMode,
        extendIntoCutout = extendIntoCutout,
        focusGuideEnabled = focusGuideEnabled,
        autoReadSpeedWpm = autoReadSpeedWpm,
        comicReadingMode = comicReadingMode,
        comicDoublePageOnTablet = comicDoublePageOnTablet,
        comicNightDimAlpha = comicNightDimAlpha,
        comicKeepScreenOn = comicKeepScreenOn,
        eyeCareWarmth = eyeCareWarmth,
        eyeCareNightOnly = eyeCareNightOnly,
        shelfStudyHeroEnabled = shelfStudyHeroEnabled,
        useCustomTapGrid = useCustomTapGrid,
        customTapGridJson = customTapGridJson,
        glassMode = glassMode,
        glassBlurDp = glassBlurDp,
        glassOpacity = glassOpacity,
        activeGlassPresetId = if (activeGlassPresetId == "crystal_clear" || activeGlassPresetId.isBlank()) "crystal" else activeGlassPresetId,
        controlSurfaceStyle = controlSurfaceStyle,
        glassLightFieldTier = glassLightFieldTier,
        glassLightIntensity = glassLightIntensity,
        glassPrismDispersion = glassPrismDispersion,
        glassInnerCausticStrength = glassInnerCausticStrength,
        glassAccentRimTintStrength = glassAccentRimTintStrength,
        glassScrollParallaxStrength = glassScrollParallaxStrength,
        glassTiltHighlightEnabled = glassTiltHighlightEnabled,
        glassTouchSpecularEnabled = glassTouchSpecularEnabled,
        ambientGlowEnabled = ambientGlowEnabled,
        ambientGlowStrength = ambientGlowStrength,
        backdropTextureStyle = backdropTextureStyle,
        backdropTextureStrength = backdropTextureStrength,
        accentBackdropTintStrength = accentBackdropTintStrength,
        cornerRadiusStyle = cornerRadiusStyle,
        motionStyle = motionStyle,
        motionSpeedScale = motionSpeedScale,
        pressScaleEnabled = pressScaleEnabled,
        staggerAnimationEnabled = staggerAnimationEnabled,
        hapticsEnabled = hapticsEnabled,
        shelfDensity = shelfDensity,
        shelfLayoutStyle = shelfLayoutStyle,
        shelfHeroStyle = shelfHeroStyle,
        shelfBoardMaterial = shelfBoardMaterial,
        shelfBadgeLevel = shelfBadgeLevel,
        ambientShelfCanvas = ambientShelfCanvas,
        showHeroBanner = showHeroBanner,
        smartCoverFraming = smartCoverFraming,
        glassLensEnabled = glassLensEnabled,
        glassLensStrength = glassLensStrength,
        chineseConvertMode = chineseConvertMode,
        textPurifyEnabled = textPurifyEnabled,
        smartTypesettingEnabled = smartTypesettingEnabled,
        chineseMicroTypographyEnabled = chineseMicroTypographyEnabled,
        textLayoutPreset = textLayoutPreset,
        chapterTitleStyle = chapterTitleStyle,
        dailyReadingGoalMinutes = dailyReadingGoalMinutes,
        lastLightThemeId = lastLightThemeId,
        lastDarkThemeId = lastDarkThemeId
    )
}

@Serializable
data class SyncedAiMessage(
    val entityKey: String,
    val bookSyncKey: String,
    val topicId: Long,
    val role: String,
    val content: String,
    val reasoning: String = "",
    val quoteText: String = "",
    val chapterIndex: Int = 0,
    val chapterTitle: String = "",
    val charOffset: Int = 0,
    val modelLabel: String = "",
    val createdAt: Long
)

@Serializable
data class SyncedReplaceRule(
    val name: String,
    val groupName: String = "通用",
    val pattern: String,
    val replacement: String = "",
    val isRegex: Boolean = true,
    val scope: String = "",
    val excludeScope: String = "",
    val scopeTitle: Boolean = false,
    val scopeContent: Boolean = true,
    val isEnabled: Boolean = true,
    val isBuiltIn: Boolean = false,
    val updatedAt: Long = 0L
)

@Serializable
data class ReplaceRulesBundle(
    val updatedAt: Long = 0L,
    val rules: List<SyncedReplaceRule> = emptyList()
)

@Serializable
data class AiHistoryBundle(
    val updatedAt: Long = 0L,
    val messages: List<SyncedAiMessage> = emptyList()
)

data class SyncConflict(
    val bookId: String,
    val syncKey: String,
    val remoteChapterIndex: Int,
    val remoteCharOffset: Int,
    val remoteOverallProgress: Float,
    val remoteUpdatedAt: Long,
    val remoteChapterTitle: String = "",
    val isSameChapter: Boolean = false,
    val isComic: Boolean = false,
    val remoteDeviceName: String = "",
    val previousChapterIndex: Int = -1,
    val previousCharOffset: Int = 0,
    val previousChapterTitle: String = "",
    val previousOverallProgress: Float = 0f
)

data class SyncUiState(
    val isSyncing: Boolean = false,
    val statusText: String = "",
    val lastSyncedAt: Long = 0L,
    val lastError: String? = null,
    val activeConflict: SyncConflict? = null
)

data class CloudRemoteEntry(
    val name: String,
    val relativePath: String,
    val isDir: Boolean,
    val sizeBytes: Long = 0L,
    val modifiedAt: Long = 0L,
    val remoteId: Long = 0L
)
