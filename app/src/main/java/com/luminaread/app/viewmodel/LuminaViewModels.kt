package com.luminaread.app.viewmodel

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.luminaread.app.core.ai.AiContextScope
import com.luminaread.app.core.ai.AiToolTraceItem
import com.luminaread.app.core.model.BookSourceSummary
import com.luminaread.app.core.model.ChapterContent
import com.luminaread.app.core.model.DictLookupResult
import com.luminaread.app.core.model.InBookSearchHit
import com.luminaread.app.core.model.OnlineBookDetail
import com.luminaread.app.core.model.OnlineBookItem
import com.luminaread.app.core.model.OnlineChapterItem
import com.luminaread.app.core.model.PageModel
import com.luminaread.app.core.model.ParsedBook
import com.luminaread.app.core.model.ReadingStatsSummary
import com.luminaread.app.core.model.TextSelectionRange
import com.luminaread.app.core.reader.LayoutSpec
import com.luminaread.app.core.source.ExploreCategory
import com.luminaread.app.core.source.MainstreamBookstoreService
import com.luminaread.app.core.source.MainstreamRankBook
import com.luminaread.app.core.source.MainstreamRankService
import com.luminaread.app.core.source.VerifiedSourceMatchSnapshot
import com.luminaread.app.core.source.SniffedSourceLink
import com.luminaread.app.core.source.StandardExploreChannel
import com.luminaread.app.core.source.StandardPrimaryGroup
import com.luminaread.app.data.db.AiChatMessageEntity
import com.luminaread.app.data.db.BookAiMemoryEntity
import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.data.db.BookmarkEntity
import com.luminaread.app.data.db.HighlightEntity
import com.luminaread.app.data.db.SourceSubscriptionEntity
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.ReaderPreferencesState

// ========================= 通用 Factory =========================

class LuminaViewModelFactory(
    private val context: Context
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val services = AppServices.get(context)
        return when {
            modelClass.isAssignableFrom(BookshelfViewModel::class.java) ->
                BookshelfViewModel(context.applicationContext, services) as T
            modelClass.isAssignableFrom(ReaderViewModel::class.java) ->
                ReaderViewModel(context.applicationContext, services) as T
            modelClass.isAssignableFrom(StatsViewModel::class.java) ->
                StatsViewModel(services) as T
            modelClass.isAssignableFrom(SourceViewModel::class.java) ->
                SourceViewModel(context.applicationContext, services) as T
            else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}

// ========================= 书架 ViewModel =========================

enum class ShelfFilter(val label: String) {
    ALL("全部"),
    LOCAL("本地·离线"),
    ONLINE("在线书"),
    COMIC("漫画")
}

enum class ShelfSort(val label: String) {
    RECENT("最近阅读"),
    CUSTOM("自定义排位"),
    TITLE("书名排序"),
    PROGRESS("阅读进度")
}

@Immutable
data class BookshelfUiState(
    val allBooks: List<BookEntity> = emptyList(),
    val filteredBooks: List<BookEntity> = emptyList(),
    val recentHeroBook: BookEntity? = null,
    val customGroups: List<String> = emptyList(),
    val selectedFilter: ShelfFilter = ShelfFilter.ALL,
    val selectedGroup: String? = null,
    val selectedSort: ShelfSort = ShelfSort.RECENT,
    val searchQuery: String = "",
    val isGridView: Boolean = true,
    val isImporting: Boolean = false,
    val importStatusText: String? = null,
    val toastMessage: String? = null,
    val lastImportErrorTitle: String? = null,
    val lastImportErrorDetail: String? = null,
    val isRefreshingUpdates: Boolean = false,
    val refreshDone: Int = 0,
    val refreshTotal: Int = 0,
    val hasOnlineBooks: Boolean = false,
    val isPurifyingWebUrl: Boolean = false
)

// ========================= 阅读器 ViewModel =========================

enum class SettingsScope {
    GLOBAL,
    BOOK
}

@Immutable
data class ReaderViewport(
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val density: Float = 1f,
    val scaledDensity: Float = 1f,
    val effectiveMarginHorizontalDp: Float = 36f,
    val useDoubleColumn: Boolean = false
)

@Immutable
data class ReaderUiState(
    val bookId: String = "",
    val bookEntity: BookEntity? = null,
    val parsedBook: ParsedBook? = null,
    val onlineChapters: List<OnlineChapterItem> = emptyList(),
    val cachedChapterIndices: Set<Int> = emptySet(),
    val currentChapterIndex: Int = 0,
    val currentCharOffset: Int = 0,
    val currentChapterContent: ChapterContent? = null,
    val loadedScrollChapters: List<ChapterContent> = emptyList(),
    val scrollJumpNonce: Long = 0L,
    val pages: List<PageModel> = emptyList(),
    val activeLayoutSpec: LayoutSpec? = null,
    val recentBooks: List<BookEntity> = emptyList(),
    val prevChapterLastPage: PageModel? = null,
    val nextChapterFirstPage: PageModel? = null,
    val currentPageIndex: Int = 0,
    val overallProgress: Float = 0f,
    val isLoading: Boolean = true,
    val isPaginating: Boolean = false,
    val errorMessage: String? = null,
    val toastMessage: String? = null,

    // 配置与覆盖
    val prefsState: ReaderPreferencesState = ReaderPreferencesState(),
    val effectiveConfig: ReaderConfig = ReaderConfig(),
    val settingsScope: SettingsScope = SettingsScope.GLOBAL,
    val hasBookOverride: Boolean = false,

    // 交互态
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val highlights: List<HighlightEntity> = emptyList(),
    val searchHits: List<InBookSearchHit> = emptyList(),
    val isSearchingInBook: Boolean = false,

    // 划词 & 离线词典 & 已有高亮直编（v3.5.0）
    val selectionRange: TextSelectionRange? = null,
    val selectionAnchorX: Float = 0f,
    val selectionAnchorY: Float = 0f,
    val selectionBoundsBox: com.luminaread.app.core.reader.SelectionBoundsBox? = null,
    val editingHighlightId: Long? = null,
    val dictResult: DictLookupResult? = null,
    val isLookingUpDict: Boolean = false,
    val dictError: String? = null,
    val showDictPopup: Boolean = false,

    // AI 伴读与划词解析（v1.5.0 → v2.4.0 Agentic 检索与本书档案）
    val aiMessages: List<AiChatMessageEntity> = emptyList(),
    val aiCurrentTopicId: Long = 1L,
    val aiContextScope: AiContextScope = AiContextScope.AGENT_BOOK,
    val aiAllowSpoilerTools: Boolean = false,
    val aiIsStreaming: Boolean = false,
    val aiStreamingContent: String = "",
    val aiStreamingReasoning: String = "",
    val aiStreamingPhase: String = "",
    val aiStreamingToolTraces: List<AiToolTraceItem> = emptyList(),
    val aiBookMemories: List<BookAiMemoryEntity> = emptyList(),
    val aiIsSummarizing: Boolean = false,
    val aiSummaryProgressText: String = "",
    val aiError: String? = null,
    val aiPendingQuote: TextSelectionRange? = null,
    val aiLastRecallCount: Int = 0,
    val aiEstimatedContextChars: Int = 0
)

// ========================= 统计 ViewModel =========================

@Immutable
data class StatsUiState(
    val summary: ReadingStatsSummary = ReadingStatsSummary(),
    val bookProgressMap: Map<String, BookEntity> = emptyMap(),
    val dailyGoalMinutes: Int = 30,
    val weekMinutes: Int = 0,
    val last30Days: List<com.luminaread.app.core.model.DailyReadingStat> = emptyList(),
    val last112Days: List<com.luminaread.app.core.model.DailyReadingStat> = emptyList(),
    val totalNotesCount: Int = 0,
    val withNoteCount: Int = 0,
    val rhythmBuckets: List<com.luminaread.app.ui.stats.RhythmBucket> = emptyList(),
    val hasLoadedOnce: Boolean = false,
    val isLoading: Boolean = true
)


// ========================= 在线书源 ViewModel =========================

@Immutable
data class DownloadTaskState(
    val isDownloading: Boolean = false,
    val bookKey: String? = null,
    val bookTitle: String = "",
    val current: Int = 0,
    val total: Int = 0,
    val chapterTitle: String = "",
    val completedBookId: String? = null,
    val completedBookTitle: String? = null
)

@Immutable
data class SourceUiState(
    val sources: List<BookSourceSummary> = emptyList(),
    val sourceMediaType: Int = 0, // 0=小说, 2=漫画
    val selectedGroup: String? = null,
    val testingUrls: Set<String> = emptySet(),
    val testResults: Map<String, String> = emptyMap(),
    val isBatchTesting: Boolean = false,
    val batchTestDone: Int = 0,
    val batchTestTotal: Int = 0,
    val failedSourceUrls: Set<String> = emptySet(),

    // 界面子页与滚动位置持久化（切去阅读页或其它 Tab 后原位恢复）
    val selectedSourceTab: Int = 0, // 0=精选书城, 1=搜书结果页, 2=书源管理页
    val mallScrolledDown: Boolean = false,
    val directSearchScrollIndex: Int = 0,
    val directSearchScrollOffset: Int = 0,
    val mallScrollIndex: Int = 0,
    val mallScrollOffset: Int = 0,

    // 流式搜索
    val searchKeyword: String = "",
    val searchSessionId: Long = 0L,
    val isSearching: Boolean = false,
    val searchResults: List<OnlineBookItem> = emptyList(),
    val searchFinishedSources: Int = 0,
    val searchTotalSources: Int = 0,
    val searchMatchedSources: Int = 0,

    // 番茄风「发现推荐」 + 主流标准频道归并
    val exploreBooks: List<OnlineBookItem> = emptyList(),
    val exploreCategories: List<ExploreCategory> = emptyList(),
    val standardChannels: List<StandardExploreChannel> = emptyList(),
    val explorePrimaryGroups: List<StandardPrimaryGroup> = emptyList(),
    val selectedPrimaryGroupId: String = EXPLORE_ALL_KEY,
    val selectedSubChannelId: String? = null,
    val selectedExploreCategoryKey: String = EXPLORE_ALL_KEY,
    val activeExploreSourceNames: List<String> = emptyList(),
    val isLoadingExplore: Boolean = false,
    val explorePage: Int = 1,

    // 管理页实时筛选
    val manageSearchQuery: String = "",

    // 精准搜书 / 分组搜书 / 搜索历史
    val exactMatchOnly: Boolean = false,
    val searchSourceGroup: String? = null,
    val searchHistory: List<String> = emptyList(),

    // 智能导入嗅探结果（粘贴导航网页时弹出勾选导入）
    val discoveredPageTitle: String = "",
    val discoveredLinks: List<SniffedSourceLink> = emptyList(),
    val isImportingUrl: Boolean = false,

    // 发现模式：0 = 精选书城（大厂热榜 + 全分类无限书库合一），1 = 我的书源
    val exploreFeedMode: Int = 0,
    val selectedRankPlatformId: String = MainstreamRankService.PLATFORM_QIDIAN,
    val selectedRankBoardId: String = "hotsales",
    val mainstreamRankBooks: List<MainstreamRankBook> = emptyList(),
    val isLoadingMainstreamRank: Boolean = false,
    val mainstreamRankError: String? = null,
    // 统一大厂书城状态（热榜 + 全分类无限分页合一）
    val selectedBookstorePlatformId: String = MainstreamBookstoreService.MALL_WEREAD,
    val selectedBookstoreCategoryId: String = "general_novel_rising",
    val selectedBookstoreTabIsRank: Boolean = true,
    val selectedBookstoreRegionId: String = "",
    val selectedBookstoreStatusId: String = "",
    val selectedBookstoreSortId: String = "",
    val bookstoreBooks: List<MainstreamRankBook> = emptyList(),
    val bookstorePage: Int = 1,
    val bookstoreHasMore: Boolean = false,
    val isLoadingBookstore: Boolean = false,
    val isLoadingMoreBookstore: Boolean = false,
    val bookstoreError: String? = null,
    // 大厂目录并发秒搜状态（0 = 大厂目录秒搜，1 = 我的书源直搜）
    val metaSearchMode: Int = 0,
    val metaSearchResults: List<MainstreamRankBook> = emptyList(),
    val isMetaSearching: Boolean = false,
    val metaSearchHasQueried: Boolean = false,
    // 主流榜单 / 书城 / 大厂搜索作品点击后的流式三维对齐 & 真可看验货状态
    val matchingRankBook: MainstreamRankBook? = null,
    val rankMatchSnapshot: VerifiedSourceMatchSnapshot? = null,
    val isMatchingRankBook: Boolean = false,

    val selectedBookDetail: OnlineBookDetail? = null,
    val isLoadingDetail: Boolean = false,
    val downloadState: DownloadTaskState = DownloadTaskState(),
    val diagnosingSource: BookSourceSummary? = null,
    val diagnosticReport: com.luminaread.app.core.model.SourceDiagnosticReport? = null,
    val isDiagnosing: Boolean = false,
    val subscriptions: List<SourceSubscriptionEntity> = emptyList(),
    val isSyncingSubscriptions: Boolean = false,
    val exploreFromCache: Boolean = false,
    val toastMessage: String? = null
)

const val EXPLORE_ALL_KEY = "ALL"

data class WebArticleChapterMeta(
    val index: Int,
    val title: String,
    val url: String,
    val prevUrl: String? = null,
    val nextUrl: String? = null,
    val tocUrl: String? = null
)

internal fun queryUriFileName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
}
