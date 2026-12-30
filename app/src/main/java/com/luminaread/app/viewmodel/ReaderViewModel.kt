package com.luminaread.app.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.luminaread.app.core.ai.AiContextScope
import com.luminaread.app.core.ai.AiProfileCodec
import com.luminaread.app.core.ai.AiQuickAction
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.core.model.ChapterBlock
import com.luminaread.app.core.model.ChapterContent
import com.luminaread.app.core.model.ChapterMeta
import com.luminaread.app.core.model.InBookSearchHit
import com.luminaread.app.core.model.OnlineBookItem
import com.luminaread.app.core.model.PageModel
import com.luminaread.app.core.model.ParsedBook
import com.luminaread.app.core.model.TextSelectionRange
import com.luminaread.app.core.reader.ChineseConverter
import com.luminaread.app.core.reader.LayoutSpec
import com.luminaread.app.core.reader.PageLayoutEngine
import com.luminaread.app.core.source.OnlineBookService
import com.luminaread.app.data.db.AiChatMessageEntity
import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.data.db.BookmarkEntity
import com.luminaread.app.data.db.ChapterCacheEntity
import com.luminaread.app.data.db.HighlightEntity
import com.luminaread.app.data.prefs.BookReaderOverrides
import com.luminaread.app.data.prefs.CustomFontEntry
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.theme.FontCatalog
import com.luminaread.app.ui.theme.ReaderThemes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import androidx.compose.ui.graphics.toArgb
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop

class ReaderViewModel(
    private val appContext: Context,
    private val services: AppServices
) : ViewModel() {

    private val bookDao = services.container.database.bookDao()
    private val bookmarkDao = services.container.database.bookmarkDao()
    private val highlightDao = services.container.database.highlightDao()
    private val chapterCacheDao = services.container.database.chapterCacheDao()
    private val bookSourceDao = services.container.database.bookSourceDao()
    private val readerPrefs = services.container.readerPreferences
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _uiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    private val aiDelegate = ReaderAiDelegate(
        scope = viewModelScope,
        services = services,
        _uiState = _uiState,
        currentPageProvider = { currentPage },
        chapterCacheProvider = { idx -> chapterCache[idx] },
        fetchChapterContentProvider = { idx -> fetchChapterContent(idx) }
    )

    val aiStreamingTextFlow: StateFlow<String>
        get() = aiDelegate.aiStreamingTextFlow
    val aiStreamingReasoningFlow: StateFlow<String>
        get() = aiDelegate.aiStreamingReasoningFlow
    val aiActiveToolStatusFlow: StateFlow<String?>
        get() = aiDelegate.aiActiveToolStatusFlow

    private val chapterCache = linkedMapOf<Int, ChapterContent>()
    private val imageAspectCache = ConcurrentHashMap<String, Float>()
    private var currentViewport = ReaderViewport()
    private var lastPageEnteredAtMs: Long = 0L
    private var lastScrollCountedChapter: Int = -1
    private var lastScrollCountedOffset: Int = 0
    private var lastScrollCountedAtMs: Long = 0L

    private val imageAspectResolver: (String) -> Float = { path ->
        imageAspectCache[path] ?: run {
            val aspect = runCatching {
                val file = File(path).takeIf { it.exists() } ?: services.epubParser.resolveBookImageFile(_uiState.value.bookId, path)
                if (file != null && file.exists()) {
                    val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeFile(file.absolutePath, opts)
                    if (opts.outWidth > 0 && opts.outHeight > 0) {
                        opts.outWidth.toFloat() / opts.outHeight.toFloat()
                    } else 0.75f
                } else 0.75f
            }.getOrDefault(0.75f)
            if (imageAspectCache.size >= 512) {
                imageAspectCache.clear()
            }
            imageAspectCache[path] = aspect
            aspect
        }
    }
    private var layoutDebounceJob: Job? = null
    private var loadChapterJob: Job? = null
    private var prefetchJob: Job? = null
    private var timerTickerJob: Job? = null
    private var prefsObserveJob: Job? = null
    private var dbObserveJob: Job? = null
    private var searchJob: Job? = null
    private var lastSavedProgressMs = 0L

    // 稳定阅读记忆点与代次校验：防止改设置、横竖屏旋转、或旧异步任务将页面踢回旧章节
    @Volatile
    private var readingAnchorCharOffset: Int = 0
    @Volatile
    private var chapterLoadGeneration: Long = 0L

    private var activeBookId: String? = null
    private var activeOnlineItem: OnlineBookItem? = null
    private var dynamicCoverAccent: androidx.compose.ui.graphics.Color? = null

    val currentPage: PageModel?
        get() {
            val s = _uiState.value
            return s.pages.getOrNull(s.currentPageIndex)
        }

    val prevPage: PageModel?
        get() {
            val s = _uiState.value
            return if (s.currentPageIndex > 0) {
                s.pages.getOrNull(s.currentPageIndex - 1)
            } else {
                s.prevChapterLastPage
            }
        }

    val nextPage: PageModel?
        get() {
            val s = _uiState.value
            return if (s.currentPageIndex < s.pages.lastIndex) {
                s.pages.getOrNull(s.currentPageIndex + 1)
            } else {
                s.nextChapterFirstPage
            }
        }

    fun openBook(bookId: String) {
        if (activeBookId == bookId && _uiState.value.parsedBook != null && !_uiState.value.isLoading) {
            return
        }
        activeBookId = bookId
        activeOnlineItem = null
        dynamicCoverAccent = null
        chapterLoadGeneration++
        loadChapterJob?.cancel()
        layoutDebounceJob?.cancel()
        prefetchJob?.cancel()
        aiDelegate.resetForNewBook()
        chapterCache.clear()
        imageAspectCache.clear()
        readingAnchorCharOffset = 0
        lastPageEnteredAtMs = System.currentTimeMillis()
        lastScrollCountedChapter = -1
        lastScrollCountedOffset = 0
        lastScrollCountedAtMs = System.currentTimeMillis()
        services.readingTimerController.onBookOpened(bookId)
        services.syncEngine.onEnterReadingSession(bookId)
        startTimerLoop()

        val initialEffective = _uiState.value.prefsState.effectiveConfig(bookId)
        _uiState.value = ReaderUiState(
            bookId = bookId,
            isLoading = true,
            prefsState = _uiState.value.prefsState,
            effectiveConfig = initialEffective,
            aiContextScope = AiProfileCodec.parseContextScope(initialEffective.aiDefaultContextScope)
        )

        observePreferences(bookId)
        observeBookAnnotations(bookId)

        viewModelScope.launch {
            val entity = withContext(Dispatchers.IO) { bookDao.getById(bookId) }
            if (entity == null) {
                _uiState.update { it.copy(isLoading = false, errorMessage = "书籍记录不存在") }
                return@launch
            }
            readingAnchorCharOffset = entity.currentCharOffset.coerceAtLeast(0)
            withContext(Dispatchers.IO) {
                bookDao.touchLastRead(bookId)
                if (entity.unreadNewChapters > 0) {
                    bookDao.clearUnreadNewChapters(bookId)
                }
            }
            _uiState.update {
                it.copy(
                    bookEntity = entity.copy(unreadNewChapters = 0),
                    currentChapterIndex = entity.currentChapterIndex,
                    currentCharOffset = entity.currentCharOffset,
                    overallProgress = entity.overallProgress
                )
            }

            when {
                entity.originType == BookOriginType.ONLINE.name -> {
                    loadOnlineBook(entity)
                }
                entity.originType == BookOriginType.WEB_ARTICLE.name -> {
                    loadWebArticleBook(entity)
                }
                else -> {
                    loadLocalBook(entity)
                }
            }
        }
    }

    private suspend fun loadLocalBook(entity: BookEntity) {
        val result = withContext(Dispatchers.IO) {
            services.epubParser.loadBookMetadata(entity.bookId)
        }
        result.onSuccess { parsed ->
            val safeChapterIdx = entity.currentChapterIndex.coerceIn(0, (parsed.spine.size - 1).coerceAtLeast(0))
            _uiState.update {
                it.copy(
                    parsedBook = parsed,
                    currentChapterIndex = safeChapterIdx,
                    errorMessage = null
                )
            }
            loadChapter(safeChapterIdx, entity.currentCharOffset, isInitial = true)
        }.onFailure { err ->
            _uiState.update {
                it.copy(
                    isLoading = false,
                    errorMessage = "打开书籍失败：${err.message ?: "请尝试重新导入"}"
                )
            }
        }
    }

    private suspend fun loadOnlineBook(entity: BookEntity) {
        val sourceEntity = withContext(Dispatchers.IO) {
            entity.sourceUrl?.let { bookSourceDao.getByUrl(it) }
        }
        val onlineItem = OnlineBookItem(
            sourceUrl = entity.sourceUrl.orEmpty(),
            sourceName = sourceEntity?.bookSourceName ?: "在线书源",
            bookUrl = entity.onlineBookUrl.orEmpty(),
            name = entity.title,
            author = entity.author,
            intro = entity.description,
            coverUrl = entity.coverPath
        )
        activeOnlineItem = onlineItem

        val cachedSummaries = withContext(Dispatchers.IO) {
            chapterCacheDao.getCachedSummaries(entity.bookId)
        }

        // Offline-First 离线优先秒开：只要本机已缓存章节，0ms 立即开读，后台静默刷新最新目录（弱网/断网静默吞错，绝不误报“无网络”）
        if (cachedSummaries.isNotEmpty()) {
            val offlineSpine = cachedSummaries.map { s ->
                ChapterMeta(
                    index = s.chapterIndex,
                    id = "ch_${s.chapterIndex}",
                    title = s.title,
                    href = "",
                    filePath = "",
                    charCount = s.charCount
                )
            }
            val offlineParsed = ParsedBook(
                bookId = entity.bookId,
                title = entity.title,
                author = entity.author,
                description = entity.description,
                coverPath = entity.coverPath,
                rootDir = entity.rootDir,
                spine = offlineSpine,
                totalCharCount = entity.totalCharCount,
                originType = BookOriginType.ONLINE
            )
            val targetTitle = entity.lastChapterTitle.trim()
            val safeOfflineChapter = run {
                val exactByIdx = cachedSummaries.firstOrNull { it.chapterIndex == entity.currentChapterIndex }
                if (exactByIdx != null) {
                    if (targetTitle.isNotBlank() &&
                        OnlineBookService.normalizeChapterTitle(exactByIdx.title) != OnlineBookService.normalizeChapterTitle(targetTitle)
                    ) {
                        val titleMatched = cachedSummaries.firstOrNull {
                            OnlineBookService.normalizeChapterTitle(it.title) == OnlineBookService.normalizeChapterTitle(targetTitle)
                        }
                        titleMatched?.chapterIndex ?: exactByIdx.chapterIndex
                    } else {
                        exactByIdx.chapterIndex
                    }
                } else {
                    cachedSummaries.minByOrNull { kotlin.math.abs(it.chapterIndex - entity.currentChapterIndex) }?.chapterIndex
                        ?: cachedSummaries.first().chapterIndex
                }
            }
            val startOffset = if (safeOfflineChapter == entity.currentChapterIndex) entity.currentCharOffset else 0
            _uiState.update {
                it.copy(
                    bookEntity = entity,
                    parsedBook = offlineParsed,
                    currentChapterIndex = safeOfflineChapter,
                    errorMessage = null
                )
            }
            loadChapter(safeOfflineChapter, startOffset, isInitial = true)

            // 后台静默同步最新在线目录、高清封面与断更续接章节（失败静默，绝不向已缓存读者弹“网络不可用”）
            val currentBookId = entity.bookId
            if (onlineItem.sourceUrl.isNotBlank() && onlineItem.bookUrl.isNotBlank()) {
                viewModelScope.launch(Dispatchers.IO) {
                    val detail = services.onlineBookService.getBookDetail(onlineItem).getOrNull()
                        ?: return@launch
                    if (activeBookId != currentBookId || detail.chapters.isEmpty()) return@launch

                    var refreshedEntity = _uiState.value.bookEntity ?: entity
                    val resolvedCover = refreshedEntity.coverPath?.takeIf { it.isNotBlank() }
                        ?: detail.item.coverUrl?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                    if (resolvedCover != refreshedEntity.coverPath && !resolvedCover.isNullOrBlank()) {
                        refreshedEntity = refreshedEntity.copy(coverPath = resolvedCover)
                        runCatching { bookDao.updateCoverPath(refreshedEntity.bookId, resolvedCover) }
                    }

                    val fullSpine = detail.chapters.map { ch ->
                        ChapterMeta(
                            index = ch.index,
                            id = "ch_${ch.index}",
                            title = ch.title,
                            href = ch.url,
                            filePath = ch.url,
                            charCount = 0
                        )
                    }
                    _uiState.update { st ->
                        if (st.bookId != currentBookId) return@update st
                        st.copy(
                            bookEntity = refreshedEntity,
                            parsedBook = st.parsedBook?.copy(
                                description = refreshedEntity.description.ifBlank { detail.item.intro.orEmpty() },
                                coverPath = refreshedEntity.coverPath,
                                spine = fullSpine
                            ),
                            onlineChapters = detail.chapters
                        )
                    }

                    // 后台续接断更章节 & 自动补充备用源
                    runCatching {
                        services.onlineBookService.discoverAndSaveBackupSources(
                            bookId = currentBookId,
                            title = refreshedEntity.title,
                            author = refreshedEntity.author,
                            primarySourceUrl = refreshedEntity.sourceUrl.orEmpty(),
                            mediaType = 0
                        )
                    }
                    val extended = runCatching {
                        services.onlineBookService.mergeExtendedChaptersFromBackups(currentBookId, detail.chapters)
                    }.getOrDefault(detail.chapters)
                    if (extended.size > detail.chapters.size && activeBookId == currentBookId) {
                        val extendedSpine = extended.map { ch ->
                            ChapterMeta(
                                index = ch.index,
                                id = "ch_${ch.index}",
                                title = ch.title,
                                href = ch.url,
                                filePath = ch.url,
                                charCount = 0
                            )
                        }
                        _uiState.update { st ->
                            if (st.bookId != currentBookId) return@update st
                            st.copy(
                                parsedBook = st.parsedBook?.copy(spine = extendedSpine),
                                onlineChapters = extended
                            )
                        }
                    }
                }
            }
            return
        }

        var workingEntity = entity
        var detailResult = if (onlineItem.sourceUrl.isNotBlank() && onlineItem.bookUrl.isNotBlank()) {
            withContext(Dispatchers.IO) {
                services.onlineBookService.getBookDetail(onlineItem)
            }
        } else {
            Result.failure(IllegalStateException("同步书源信息缺失"))
        }

        // 若原书源缺失/失效且无离线缓存，自动尝试从本机已启用书源静默搜同书无缝兜底续读
        if (detailResult.isFailure) {
            val healed = tryAutoHealOnlineSource(entity)
            if (healed != null) {
                workingEntity = healed.first
                activeOnlineItem = healed.second.item
                detailResult = Result.success(healed.second)
            }
        }

        detailResult.onSuccess { detail ->
            // 若原书缺封面而书源详情带有高清封面，自动补写入库并同步上云
            val resolvedCover = workingEntity.coverPath?.takeIf { it.isNotBlank() }
                ?: detail.item.coverUrl?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            if (resolvedCover != workingEntity.coverPath && !resolvedCover.isNullOrBlank()) {
                workingEntity = workingEntity.copy(coverPath = resolvedCover)
                withContext(Dispatchers.IO) {
                    bookDao.updateCoverPath(workingEntity.bookId, resolvedCover)
                }
            }

            val spine = detail.chapters.map { ch ->
                ChapterMeta(
                    index = ch.index,
                    id = "ch_${ch.index}",
                    title = ch.title,
                    href = ch.url,
                    filePath = ch.url,
                    charCount = 0
                )
            }
            val parsed = ParsedBook(
                bookId = workingEntity.bookId,
                title = workingEntity.title,
                author = workingEntity.author,
                description = workingEntity.description.ifBlank { detail.item.intro.orEmpty() },
                coverPath = workingEntity.coverPath,
                rootDir = workingEntity.rootDir,
                spine = spine,
                totalCharCount = workingEntity.totalCharCount,
                originType = BookOriginType.ONLINE
            )
            var safeChapter = workingEntity.currentChapterIndex.coerceIn(0, (spine.size - 1).coerceAtLeast(0))
            var startOffset = workingEntity.currentCharOffset
            var crossSourceHint: String? = null
            // 跨设备/跨书源续读精准对齐：若记录了远端章节标题且当前源同下标章名不匹配，按章名/章号自动对齐
            val targetTitle = workingEntity.lastChapterTitle.trim()
            if (targetTitle.isNotBlank() && detail.chapters.isNotEmpty()) {
                val atIdxTitle = detail.chapters.getOrNull(safeChapter)?.title.orEmpty()
                val sameTitle = atIdxTitle.isNotBlank() &&
                    OnlineBookService.normalizeChapterTitle(atIdxTitle) == OnlineBookService.normalizeChapterTitle(targetTitle)
                if (!sameTitle) {
                    val matched = OnlineBookService.matchChapterIndex(targetTitle, safeChapter, detail.chapters)
                    if (matched != safeChapter) {
                        safeChapter = matched
                        startOffset = 0
                        crossSourceHint = "已自动对齐至「${detail.chapters[matched].title}」"
                    }
                }
            }
            _uiState.update {
                it.copy(
                    bookEntity = workingEntity,
                    parsedBook = parsed,
                    onlineChapters = detail.chapters,
                    currentChapterIndex = safeChapter,
                    errorMessage = null,
                    toastMessage = crossSourceHint ?: it.toastMessage
                )
            }
            loadChapter(safeChapter, startOffset, isInitial = true)

            // 后台无感续接断更章节 & 自动补充备用源（绝不阻塞当前阅读首帧）
            val currentBookId = workingEntity.bookId
            viewModelScope.launch(Dispatchers.IO) {
                runCatching {
                    services.onlineBookService.discoverAndSaveBackupSources(
                        bookId = currentBookId,
                        title = workingEntity.title,
                        author = workingEntity.author,
                        primarySourceUrl = workingEntity.sourceUrl.orEmpty(),
                        mediaType = 0
                    )
                }
                val extended = runCatching {
                    services.onlineBookService.mergeExtendedChaptersFromBackups(currentBookId, detail.chapters)
                }.getOrDefault(detail.chapters)
                if (extended.size > detail.chapters.size && activeBookId == currentBookId) {
                    val extendedSpine = extended.map { ch ->
                        ChapterMeta(
                            index = ch.index,
                            id = "ch_${ch.index}",
                            title = ch.title,
                            href = ch.url,
                            filePath = ch.url,
                            charCount = 0
                        )
                    }
                    _uiState.update { st ->
                        st.copy(
                            parsedBook = st.parsedBook?.copy(spine = extendedSpine),
                            onlineChapters = extended
                        )
                    }
                }
            }
        }.onFailure { err ->
            _uiState.update {
                it.copy(
                    isLoading = false,
                    errorMessage = "在线目录加载失败：${err.message ?: "请检查书源或点击一键换源"}"
                )
            }
        }
    }

    /**
     * 跨设备同步过来的在线书若原书源在本机缺失或失效，静默从本机已启用书源搜同书自动衔接（6 秒限时）。
     */
    private suspend fun tryAutoHealOnlineSource(
        entity: BookEntity
    ): Pair<BookEntity, com.luminaread.app.core.model.OnlineBookDetail>? = withContext(Dispatchers.IO) {
        val candidates = mutableListOf<OnlineBookItem>()
        kotlinx.coroutines.withTimeoutOrNull(6000L) {
            services.onlineBookService.searchAlternativeSourcesForBook(entity.title, entity.author, mediaType = 0)
                .collect { list ->
                    candidates.clear()
                    candidates.addAll(list)
                    if (list.size >= 3) throw kotlinx.coroutines.CancellationException("enough")
                }
        }
        val tried = candidates.filter { it.sourceUrl != entity.sourceUrl }.take(3)
        for (cand in tried) {
            val det = services.onlineBookService.getBookDetail(cand).getOrNull()
            if (det != null && det.chapters.isNotEmpty()) {
                val alignedIdx = OnlineBookService.matchChapterIndex(
                    entity.lastChapterTitle,
                    entity.currentChapterIndex,
                    det.chapters
                )
                val updated = entity.copy(
                    sourceUrl = cand.sourceUrl,
                    onlineBookUrl = cand.bookUrl,
                    coverPath = entity.coverPath?.takeIf { it.isNotBlank() } ?: det.item.coverUrl ?: cand.coverUrl,
                    chapterCount = det.chapters.size,
                    cachedChapterCount = 0,
                    currentChapterIndex = alignedIdx,
                    lastChapterTitle = det.chapters.getOrNull(alignedIdx)?.title.orEmpty().ifBlank { entity.lastChapterTitle },
                    updatedAt = entity.updatedAt
                )
                bookDao.upsert(updated)
                return@withContext updated to det
            }
        }
        null
    }

    fun acceptRemoteSyncProgress(
        remoteChapterIndex: Int,
        remoteCharOffset: Int,
        remoteChapterTitle: String
    ) {
        val state = _uiState.value
        val onlineChs = state.onlineChapters
        if (remoteChapterTitle.isNotBlank() && onlineChs.isNotEmpty()) {
            val alignedIdx = OnlineBookService.matchChapterIndex(remoteChapterTitle, remoteChapterIndex, onlineChs)
            val targetOffset = if (alignedIdx == remoteChapterIndex) remoteCharOffset else 0
            loadChapter(alignedIdx, targetOffset)
        } else {
            loadChapter(remoteChapterIndex, remoteCharOffset)
        }
    }

    /**
     * 撤销云同步自动跳转：立即恢复原章节与字符偏移、落库标脏并快速推送到云端，防止下一次同步再弹回去。
     */
    fun restoreFromSyncUndo(
        previousChapterIndex: Int,
        previousCharOffset: Int,
        previousChapterTitle: String
    ) {
        if (previousChapterIndex < 0) return
        val state = _uiState.value
        val onlineChs = state.onlineChapters
        val targetIdx = if (previousChapterTitle.isNotBlank() && onlineChs.isNotEmpty()) {
            OnlineBookService.matchChapterIndex(previousChapterTitle, previousChapterIndex, onlineChs)
        } else {
            previousChapterIndex
        }
        val targetOffset = if (targetIdx == previousChapterIndex) previousCharOffset.coerceAtLeast(0) else 0
        loadChapter(targetIdx, targetOffset)
        saveProgressNow(force = true)
        services.syncEngine.markProgressDirty(state.bookId)
        services.syncEngine.pushImmediateOnExit(delayMs = 150L, force = true)
    }

    private fun observePreferences(bookId: String) {
        prefsObserveJob?.cancel()
        prefsObserveJob = viewModelScope.launch {
            readerPrefs.stateFlow.collect { prefState ->
                val effective = prefState.effectiveConfig(bookId)
                val prev = _uiState.value.effectiveConfig
                val needsRelayout = prev.fontId != effective.fontId ||
                    prev.fontSizeSp != effective.fontSizeSp ||
                    prev.fontWeight != effective.fontWeight ||
                    prev.lineHeightMultiplier != effective.lineHeightMultiplier ||
                    prev.paragraphSpacingEm != effective.paragraphSpacingEm ||
                    prev.letterSpacingEm != effective.letterSpacingEm ||
                    prev.firstLineIndentEm != effective.firstLineIndentEm ||
                    prev.marginTopDp != effective.marginTopDp ||
                    prev.marginBottomDp != effective.marginBottomDp ||
                    prev.marginHorizontalDp != effective.marginHorizontalDp ||
                    prev.columnGapDp != effective.columnGapDp ||
                    prev.justifyText != effective.justifyText ||
                    prev.columnMode != effective.columnMode ||
                    prev.showHeader != effective.showHeader ||
                    prev.showFooter != effective.showFooter ||
                    prev.chineseConvertMode != effective.chineseConvertMode ||
                    prev.textPurifyEnabled != effective.textPurifyEnabled ||
                    prev.smartTypesettingEnabled != effective.smartTypesettingEnabled ||
                    prev.textLayoutPreset != effective.textLayoutPreset ||
                    prev.chapterTitleStyle != effective.chapterTitleStyle

                val contentReprocessNeeded = prev.chineseConvertMode != effective.chineseConvertMode ||
                    prev.textPurifyEnabled != effective.textPurifyEnabled ||
                    prev.smartTypesettingEnabled != effective.smartTypesettingEnabled ||
                    prev.textLayoutPreset != effective.textLayoutPreset
                if (contentReprocessNeeded) {
                    chapterCache.clear()
                }

                _uiState.update {
                    val refreshedSpec = if (!needsRelayout && prev != effective && it.activeLayoutSpec != null) {
                        buildLayoutSpecFromConfig(effective, prefState.customFonts)
                    } else {
                        it.activeLayoutSpec
                    }
                    it.copy(
                        prefsState = prefState,
                        effectiveConfig = effective,
                        activeLayoutSpec = refreshedSpec,
                        hasBookOverride = prefState.hasBookOverride(bookId)
                    )
                }
                if (needsRelayout && _uiState.value.currentChapterContent != null) {
                    if (contentReprocessNeeded) {
                        val curIdx = _uiState.value.currentChapterIndex
                        val anchor = readingAnchorCharOffset
                        loadChapter(curIdx, targetCharOffset = anchor, isInitial = false)
                    } else {
                        scheduleRelayout(readingAnchorCharOffset, debounceMs = 85L)
                    }
                }
            }
        }
    }

    private fun observeBookAnnotations(bookId: String) {
        dbObserveJob?.cancel()
        dbObserveJob = viewModelScope.launch {
            launch {
                bookmarkDao.observeForBook(bookId).collect { list ->
                    _uiState.update { it.copy(bookmarks = list) }
                }
            }
            launch {
                highlightDao.observeForBook(bookId).collect { list ->
                    _uiState.update { it.copy(highlights = list) }
                }
            }
            launch {
                bookDao.observeRecent(20)
                    .flowOn(Dispatchers.IO)
                    .distinctUntilChanged { old, new ->
                        old.size == new.size && old.indices.all { idx ->
                            val a = old[idx]
                            val b = new[idx]
                            a.bookId == b.bookId &&
                                a.title == b.title &&
                                a.author == b.author &&
                                a.coverPath == b.coverPath &&
                                (a.overallProgress * 100f).toInt() == (b.overallProgress * 100f).toInt()
                        }
                    }
                    .collect { list ->
                        _uiState.update { it.copy(recentBooks = list) }
                    }
            }
            launch {
                chapterCacheDao.observeCachedIndices(bookId)
                    .flowOn(Dispatchers.IO)
                    .conflate()
                    .collect { indices ->
                        val set = indices.toSet()
                        _uiState.update { it.copy(cachedChapterIndices = set) }
                    }
            }
            // 监听净化规则库变更（在阅读器内开关/增删改/导入规则后 200ms 防抖原地热刷新当前章节）
            launch {
                var ruleReloadJob: Job? = null
                services.replaceRuleRepository.observeAll()
                    .drop(1)
                    .flowOn(Dispatchers.IO)
                    .collect {
                        if (!_uiState.value.effectiveConfig.textPurifyEnabled) return@collect
                        ruleReloadJob?.cancel()
                        ruleReloadJob = launch {
                            delay(200L)
                            chapterCache.clear()
                            services.pageLayoutEngine.clearCache()
                            val curState = _uiState.value
                            if (curState.parsedBook != null && activeBookId == bookId) {
                                loadChapter(curState.currentChapterIndex, readingAnchorCharOffset)
                            }
                        }
                    }
            }
        }
        aiDelegate.observeForBook(bookId)
    }

    private fun startTimerLoop() {
        timerTickerJob?.cancel()
        timerTickerJob = viewModelScope.launch {
            while (isActive) {
                delay(5000L)
                services.readingTimerController.tick()
            }
        }
    }

    fun onForegroundChanged(isForeground: Boolean) {
        services.readingTimerController.onForegroundChanged(isForeground)
        if (!isForeground) {
            // 切后台或退出阅读页立即停掉 5s 轮询协程，彻底根治后台 cached 态空转唤醒耗电
            timerTickerJob?.cancel()
            timerTickerJob = null
            saveProgressNow(force = true)
        } else if (activeBookId != null && (timerTickerJob == null || timerTickerJob?.isActive != true)) {
            startTimerLoop()
        }
    }

    fun onUserInteraction() {
        services.readingTimerController.onInteraction()
    }

    fun onViewportChanged(viewport: ReaderViewport) {
        if (viewport.widthPx <= 0 || viewport.heightPx <= 0) return
        val oldW = currentViewport.widthPx
        val oldH = currentViewport.heightPx
        val isInstantResize = oldW > 0 &&
            (kotlin.math.abs(viewport.widthPx - oldW) > 40 || kotlin.math.abs(viewport.heightPx - oldH) > 40)
        val changed = viewport.widthPx != oldW ||
            viewport.heightPx != oldH ||
            viewport.useDoubleColumn != currentViewport.useDoubleColumn ||
            kotlin.math.abs(viewport.effectiveMarginHorizontalDp - currentViewport.effectiveMarginHorizontalDp) > 0.5f
        val wasEmpty = oldW <= 0
        currentViewport = viewport
        if (changed && _uiState.value.currentChapterContent != null) {
            // 旋转屏与 AI 分屏开合均走 0ms 立即重排消除闪白空窗；始终锚定当前稳定记忆点 readingAnchorCharOffset
            scheduleRelayout(
                targetCharOffset = readingAnchorCharOffset,
                debounceMs = if (wasEmpty || isInstantResize) 0L else 120L
            )
        }
    }

    fun loadChapter(
        chapterIndex: Int,
        targetCharOffset: Int = 0,
        goToLastPage: Boolean = false,
        isInitial: Boolean = false,
        searchHighlightQuery: String? = null
    ) {
        val parsed = _uiState.value.parsedBook ?: return
        if (parsed.spine.isEmpty()) {
            _uiState.update { it.copy(isLoading = false, errorMessage = "该书籍暂无可阅读章节") }
            return
        }
        val safeIdx = if (parsed.spine.any { it.index == chapterIndex }) {
            chapterIndex
        } else {
            parsed.spine.minByOrNull { kotlin.math.abs(it.index - chapterIndex) }?.index
                ?: chapterIndex.coerceIn(0, parsed.spine.lastIndex)
        }
        loadChapterJob?.cancel()
        layoutDebounceJob?.cancel()
        prefetchJob?.cancel()
        val gen = ++chapterLoadGeneration
        loadChapterJob = viewModelScope.launch {
            if (isInitial) {
                _uiState.update { it.copy(isLoading = true) }
            }
            val content = fetchChapterContent(safeIdx, notifyOnHeal = true)
            if (gen != chapterLoadGeneration) return@launch
            if (content == null) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        toastMessage = "第 ${safeIdx + 1} 章加载失败"
                    )
                }
                return@launch
            }
            val rawClamped = targetCharOffset.coerceIn(0, content.charCount.coerceAtLeast(0))
            // 全书搜索命中跳章时，因净化/繁简转换可能导致原偏移微移，按展示正文二次对齐到距离最近的一次真实命中
            val clampedOffset = if (!searchHighlightQuery.isNullOrBlank()) {
                val q = searchHighlightQuery.trim()
                var bestOffset = rawClamped
                var bestDist = Int.MAX_VALUE
                var idx = content.plainText.indexOf(q, ignoreCase = true)
                while (idx >= 0) {
                    val d = kotlin.math.abs(idx - rawClamped)
                    if (d < bestDist) {
                        bestDist = d
                        bestOffset = idx
                    }
                    idx = content.plainText.indexOf(q, idx + q.length.coerceAtLeast(1), ignoreCase = true)
                }
                bestOffset.coerceIn(0, content.charCount.coerceAtLeast(0))
            } else {
                rawClamped
            }
            readingAnchorCharOffset = clampedOffset
            _uiState.update { state ->
                val isContiguousForward = state.loadedScrollChapters.isNotEmpty() &&
                    content.chapterIndex == (state.loadedScrollChapters.last().chapterIndex + 1)
                val updatedScroll = when {
                    state.loadedScrollChapters.any { it.chapterIndex == content.chapterIndex } ->
                        state.loadedScrollChapters.map { if (it.chapterIndex == content.chapterIndex) content else it }
                    isContiguousForward ->
                        (state.loadedScrollChapters + content).takeLast(6)
                    else ->
                        listOf(content)
                }
                state.copy(
                    currentChapterIndex = safeIdx,
                    currentCharOffset = clampedOffset,
                    currentChapterContent = content,
                    loadedScrollChapters = updatedScroll,
                    scrollJumpNonce = state.scrollJumpNonce + 1L,
                    isLoading = false,
                    errorMessage = null
                )
            }
            relayoutImmediate(
                chapter = content,
                targetCharOffset = clampedOffset,
                goToLastPage = goToLastPage,
                expectedGeneration = gen
            )
            if (gen == chapterLoadGeneration) {
                saveProgressNow(force = true)
                prefetchNeighbors(safeIdx, expectedGeneration = gen)
            }
        }
    }

    fun appendNextScrollChapter() {
        val state = _uiState.value
        val parsed = state.parsedBook ?: return
        val maxLoaded = state.loadedScrollChapters.maxOfOrNull { it.chapterIndex } ?: state.currentChapterIndex
        val nextIdx = maxLoaded + 1
        if (nextIdx > parsed.spine.lastIndex) {
            val ent = state.bookEntity
            if (ent?.originType == BookOriginType.WEB_ARTICLE.name) {
                viewModelScope.launch {
                    val appended = appendNextWebArticleChapterIfAvailable(ent)
                    if (appended) {
                        val updatedMax = _uiState.value.parsedBook?.spine?.lastIndex ?: return@launch
                        val content = fetchChapterContent(updatedMax) ?: return@launch
                        _uiState.update { s ->
                            if (s.loadedScrollChapters.any { it.chapterIndex == content.chapterIndex }) s
                            else s.copy(loadedScrollChapters = (s.loadedScrollChapters + content).sortedBy { it.chapterIndex })
                        }
                    }
                }
            }
            return
        }
        viewModelScope.launch {
            val content = fetchChapterContent(nextIdx) ?: return@launch
            _uiState.update { s ->
                if (s.loadedScrollChapters.any { it.chapterIndex == content.chapterIndex }) s
                else s.copy(loadedScrollChapters = (s.loadedScrollChapters + content).sortedBy { it.chapterIndex })
            }
        }
    }

    private suspend fun loadWebArticleBook(entity: BookEntity) {
        val metaFile = File(entity.rootDir, "web_chapters.json")
        val metas = withContext(Dispatchers.IO) {
            runCatching {
                if (metaFile.isFile) {
                    json.decodeFromString<List<WebArticleChapterMeta>>(metaFile.readText(Charsets.UTF_8))
                } else {
                    emptyList()
                }
            }.getOrDefault(emptyList())
        }
        val spine = metas.map { m ->
            ChapterMeta(
                index = m.index,
                id = "web_${m.index}",
                title = m.title,
                href = m.url,
                filePath = m.url,
                charCount = 0
            )
        }
        if (spine.isEmpty()) {
            _uiState.update { it.copy(isLoading = false, errorMessage = "网页章节数据为空，请重新净化导入") }
            return
        }
        val parsed = ParsedBook(
            bookId = entity.bookId,
            title = entity.title,
            author = entity.author,
            description = entity.description,
            rootDir = entity.rootDir,
            spine = spine,
            totalCharCount = entity.totalCharCount,
            originType = BookOriginType.WEB_ARTICLE
        )
        val safeChapter = entity.currentChapterIndex.coerceIn(0, spine.lastIndex)
        _uiState.update {
            it.copy(
                parsedBook = parsed,
                currentChapterIndex = safeChapter,
                errorMessage = null
            )
        }
        loadChapter(safeChapter, entity.currentCharOffset, isInitial = true)
    }

    private suspend fun appendNextWebArticleChapterIfAvailable(entity: BookEntity): Boolean {
        val metaFile = File(entity.rootDir, "web_chapters.json")
        val metas = withContext(Dispatchers.IO) {
            runCatching {
                if (metaFile.isFile) {
                    json.decodeFromString<List<WebArticleChapterMeta>>(metaFile.readText(Charsets.UTF_8))
                } else emptyList()
            }.getOrDefault(emptyList())
        }
        val last = metas.lastOrNull() ?: return false
        val nextUrl = last.nextUrl?.takeIf { it.isNotBlank() } ?: return false
        if (metas.any { it.url == nextUrl }) return false
        _uiState.update { it.copy(toastMessage = "正在净化下一章…") }
        val res = withContext(Dispatchers.IO) {
            services.onlineBookService.purifyWebArticle(nextUrl)
        }
        val article = res.getOrNull() ?: run {
            _uiState.update { it.copy(toastMessage = "未检测到可继续净化的下一章") }
            return false
        }
        val newIdx = metas.size
        val updatedMetas = metas + WebArticleChapterMeta(
            index = newIdx,
            title = article.title,
            url = article.url,
            prevUrl = article.prevUrl ?: last.url,
            nextUrl = article.nextUrl,
            tocUrl = article.tocUrl ?: last.tocUrl
        )
        withContext(Dispatchers.IO) {
            metaFile.writeText(json.encodeToString(updatedMetas), Charsets.UTF_8)
            val (blocks, syncedPlain) = textToBlocksWithHeading(article.plainText, article.title)
            chapterCacheDao.upsert(
                ChapterCacheEntity(
                    bookId = entity.bookId,
                    chapterIndex = newIdx,
                    title = article.title,
                    blocksJson = json.encodeToString(blocks),
                    plainText = syncedPlain,
                    charCount = syncedPlain.length
                )
            )
            bookDao.updateOnlineUpdateInfo(
                bookId = entity.bookId,
                chapterCount = updatedMetas.size,
                unreadNewChapters = 0,
                lastCheckedAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
        }
        val updatedSpine = updatedMetas.map { m ->
            ChapterMeta(
                index = m.index,
                id = "web_${m.index}",
                title = m.title,
                href = m.url,
                filePath = m.url,
                charCount = 0
            )
        }
        _uiState.update { st ->
            st.copy(parsedBook = st.parsedBook?.copy(spine = updatedSpine))
        }
        loadChapter(newIdx, targetCharOffset = 0)
        return true
    }

    private suspend fun fetchChapterContent(chapterIndex: Int, notifyOnHeal: Boolean = false): ChapterContent? {
        chapterCache[chapterIndex]?.let { return it }
        val bookId = _uiState.value.bookId
        val entity = _uiState.value.bookEntity ?: return null

        var healedFromName: String? = null
        val cfg = _uiState.value.effectiveConfig
        val rules = withContext(Dispatchers.IO) {
            if (cfg.textPurifyEnabled) services.replaceRuleRepository.getEnabledRules() else emptyList()
        }
        val content = withContext(Dispatchers.IO) {
            val rawContent: ChapterContent? = when (entity.originType) {
                BookOriginType.ONLINE.name -> {
                    val cached = chapterCacheDao.getChapter(bookId, chapterIndex)
                    val onlineItem = activeOnlineItem
                    val onlineCh = _uiState.value.onlineChapters.firstOrNull { it.index == chapterIndex }
                    if (onlineItem != null && onlineCh != null) {
                        val healedRes = services.onlineBookService.getChapterContentSelfHealing(
                            bookId = bookId,
                            book = onlineItem,
                            chapter = onlineCh,
                            checkAntiTheft = cfg.antiTheftAutoHealEnabled
                        ).getOrNull()
                        if (healedRes != null && healedRes.content.isNotBlank()) {
                            healedFromName = healedRes.healedFromSourceName
                            val (blocks, syncedPlain) = textToBlocksWithHeading(healedRes.content, onlineCh.title)
                            ChapterContent(
                                chapterIndex = chapterIndex,
                                title = onlineCh.title,
                                blocks = blocks,
                                plainText = syncedPlain,
                                charCount = syncedPlain.length
                            )
                        } else if (cached != null && cached.plainText.isNotBlank()) {
                            val decodedBlocks = runCatching {
                                json.decodeFromString<List<ChapterBlock>>(cached.blocksJson)
                            }.getOrNull()
                            val (blocks, syncedPlain) = if (decodedBlocks != null && decodedBlocks.firstOrNull() is ChapterBlock.Heading) {
                                decodedBlocks to cached.plainText
                            } else {
                                textToBlocksWithHeading(cached.plainText, cached.title)
                            }
                            ChapterContent(
                                chapterIndex = chapterIndex,
                                title = cached.title,
                                blocks = blocks,
                                plainText = syncedPlain,
                                charCount = syncedPlain.length
                            )
                        } else null
                    } else if (cached != null && cached.plainText.isNotBlank()) {
                        val decodedBlocks = runCatching {
                            json.decodeFromString<List<ChapterBlock>>(cached.blocksJson)
                        }.getOrNull()
                        val (blocks, syncedPlain) = if (decodedBlocks != null && decodedBlocks.firstOrNull() is ChapterBlock.Heading) {
                            decodedBlocks to cached.plainText
                        } else {
                            textToBlocksWithHeading(cached.plainText, cached.title)
                        }
                        ChapterContent(
                            chapterIndex = chapterIndex,
                            title = cached.title,
                            blocks = blocks,
                            plainText = syncedPlain,
                            charCount = syncedPlain.length
                        )
                    } else null
                }
                BookOriginType.WEB_ARTICLE.name -> {
                    val cached = chapterCacheDao.getChapter(bookId, chapterIndex)
                    if (cached != null && cached.plainText.isNotBlank()) {
                        val decodedBlocks = runCatching {
                            json.decodeFromString<List<ChapterBlock>>(cached.blocksJson)
                        }.getOrNull()
                        val (blocks, syncedPlain) = if (decodedBlocks != null && decodedBlocks.firstOrNull() is ChapterBlock.Heading) {
                            decodedBlocks to cached.plainText
                        } else {
                            textToBlocksWithHeading(cached.plainText, cached.title)
                        }
                        ChapterContent(
                            chapterIndex = chapterIndex,
                            title = cached.title,
                            blocks = blocks,
                            plainText = syncedPlain,
                            charCount = syncedPlain.length
                        )
                    } else {
                        val metaFile = File(entity.rootDir, "web_chapters.json")
                        val meta = runCatching {
                            json.decodeFromString<List<WebArticleChapterMeta>>(metaFile.readText(Charsets.UTF_8))
                        }.getOrDefault(emptyList()).firstOrNull { it.index == chapterIndex } ?: return@withContext null
                        val article = services.onlineBookService.purifyWebArticle(meta.url).getOrNull() ?: return@withContext null
                        val (blocks, syncedPlain) = textToBlocksWithHeading(article.plainText, meta.title)
                        chapterCacheDao.upsert(
                            ChapterCacheEntity(
                                bookId = bookId,
                                chapterIndex = chapterIndex,
                                title = meta.title,
                                blocksJson = json.encodeToString(blocks),
                                plainText = syncedPlain,
                                charCount = syncedPlain.length
                            )
                        )
                        ChapterContent(
                            chapterIndex = chapterIndex,
                            title = meta.title,
                            blocks = blocks,
                            plainText = syncedPlain,
                            charCount = syncedPlain.length
                        )
                    }
                }
                else -> services.epubParser.parseChapter(bookId, chapterIndex).getOrNull()
            }
            if (rawContent == null) return@withContext null
            applyPurifyAndFormatting(
                raw = rawContent,
                entity = entity,
                cfg = cfg,
                rules = rules
            )
        }
        if (notifyOnHeal && !healedFromName.isNullOrBlank()) {
            _uiState.update { it.copy(toastMessage = "已从「$healedFromName」自动修复本章") }
        }
        if (content != null) {
            chapterCache[chapterIndex] = content
            while (chapterCache.size > 16) {
                val oldestKey = chapterCache.keys.firstOrNull() ?: break
                chapterCache.remove(oldestKey)
            }
        }
        return content
    }

    private fun applyPurifyAndFormatting(
        raw: ChapterContent,
        entity: BookEntity,
        cfg: ReaderConfig,
        rules: List<com.luminaread.app.data.db.ReplaceRuleEntity>
    ): ChapterContent {
        if (!cfg.textPurifyEnabled && !cfg.smartTypesettingEnabled) return raw
        val isOnline = entity.originType == BookOriginType.ONLINE.name || entity.originType == BookOriginType.WEB_ARTICLE.name
        val hasRichMediaBlocks = raw.blocks.any {
            it is ChapterBlock.ImageBlock || it is ChapterBlock.CodeBlock || it is ChapterBlock.FootnoteBlock || it is ChapterBlock.BlockQuote
        }
        // 带插图/代码块/引用的富文本 EPUB：保留原排版结构，仅对段落做净化规则与温和重排，绝不破坏插图
        if (!isOnline && hasRichMediaBlocks) {
            val activeRules = if (cfg.textPurifyEnabled) {
                rules.filter { it.isEnabled && com.luminaread.app.core.reader.TextPurifierAndFormatter.ruleMatchesBook(it, entity.bookId, entity.title) }
            } else emptyList()
            val updatedBlocks = raw.blocks.mapNotNull { block ->
                when (block) {
                    is ChapterBlock.Paragraph -> {
                        var t = block.text
                        for (r in activeRules) {
                            if (r.scopeContent) t = com.luminaread.app.core.reader.TextPurifierAndFormatter.applySingleRule(t, r)
                        }
                        val trimmed = t.trim()
                        if (trimmed.isEmpty()) null else block.copy(text = trimmed)
                    }
                    else -> block
                }
            }
            val plain = updatedBlocks.mapNotNull {
                when (it) {
                    is ChapterBlock.Heading -> it.text
                    is ChapterBlock.Paragraph -> it.text
                    is ChapterBlock.BlockQuote -> it.text
                    is ChapterBlock.ListItem -> it.text
                    is ChapterBlock.CodeBlock -> it.code
                    else -> null
                }
            }.joinToString("\n")
            return raw.copy(blocks = updatedBlocks, plainText = plain, charCount = plain.length)
        }

        val res = com.luminaread.app.core.reader.TextPurifierAndFormatter.purifyAndFormat(
            rawTitle = raw.title,
            rawText = raw.plainText,
            bookId = entity.bookId,
            bookTitle = entity.title,
            rules = rules,
            purifyEnabled = cfg.textPurifyEnabled,
            smartTypesettingEnabled = cfg.smartTypesettingEnabled,
            preset = cfg.textLayoutPreset,
            isOnline = isOnline
        )
        val (formattedBlocks, syncedPlain) = textToBlocksWithHeading(res.text, res.title)
        return raw.copy(
            title = res.title,
            blocks = formattedBlocks,
            plainText = syncedPlain,
            charCount = syncedPlain.length
        )
    }

    /**
     * 将纯文本转为排版块并在首块稳定注入 `ChapterBlock.Heading(level = 1)`，
     * 使在线书、网页文章与净化后的 TXT/EPUB 均可 100% 展现「3 档章节开头主标题风格」；
     * 同时自动去除正文首行与章名完全重复的冗余标题行，并同步生成对齐的 plainText。
     */
    private fun textToBlocksWithHeading(text: String, chapterTitle: String): Pair<List<ChapterBlock>, String> {
        val cleanTitle = chapterTitle.trim()
        val lines = text.lines()
            .map { it.trim().trim('\u3000') }
            .filter { it.isNotEmpty() }
            .toMutableList()
        if (cleanTitle.isNotEmpty() && lines.isNotEmpty()) {
            val normTitle = cleanTitle.replace(Regex("[\\s\\u3000:：\\-—·•\"“”'‘’《》【】()（）]"), "")
            val normFirst = lines[0].replace(Regex("[\\s\\u3000:：\\-—·•\"“”'‘’《》【】()（）]"), "")
            if (normTitle.isNotEmpty() && (normFirst == normTitle || (normFirst.length <= normTitle.length + 4 && normFirst.contains(normTitle)))) {
                lines.removeAt(0)
            }
        }
        val blocks = ArrayList<ChapterBlock>(lines.size + 1)
        val plain = StringBuilder()
        if (cleanTitle.isNotEmpty()) {
            blocks.add(ChapterBlock.Heading(level = 1, text = cleanTitle))
            plain.append(cleanTitle)
        }
        lines.forEachIndexed { idx, line ->
            blocks.add(
                ChapterBlock.Paragraph(
                    text = line,
                    isFirstInSection = idx == 0
                )
            )
            if (plain.isNotEmpty()) plain.append('\n')
            plain.append(line)
        }
        return blocks to plain.toString()
    }

    private fun scheduleRelayout(targetCharOffset: Int, debounceMs: Long) {
        layoutDebounceJob?.cancel()
        val gen = chapterLoadGeneration
        val expectedChapterIdx = _uiState.value.currentChapterIndex
        layoutDebounceJob = viewModelScope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            if (gen != chapterLoadGeneration || _uiState.value.currentChapterIndex != expectedChapterIdx) return@launch
            val content = _uiState.value.currentChapterContent ?: return@launch
            relayoutImmediate(content, targetCharOffset, goToLastPage = false, expectedGeneration = gen)
            // 滑块连续调节期间延迟 220ms 再静默预排前后邻居章，避免拖动每格重复抢占 CPU 拖慢当前章 120Hz 响应
            delay(220L)
            if (gen == chapterLoadGeneration && _uiState.value.currentChapterIndex == content.chapterIndex) {
                prefetchNeighbors(content.chapterIndex, expectedGeneration = gen)
            }
        }
    }

    private suspend fun relayoutImmediate(
        chapter: ChapterContent,
        targetCharOffset: Int,
        goToLastPage: Boolean,
        expectedGeneration: Long = chapterLoadGeneration
    ) {
        if (currentViewport.widthPx <= 0 || currentViewport.heightPx <= 0) return
        if (expectedGeneration != chapterLoadGeneration || _uiState.value.currentChapterIndex != chapter.chapterIndex) return
        val currentBookId = _uiState.value.bookId
        _uiState.update { it.copy(isPaginating = true) }

        val spec = buildLayoutSpec()
        val convertMode = spec.config.chineseConvertMode
        val displayChapter = withContext(Dispatchers.Default) {
            ChineseConverter.convertChapter(chapter, convertMode)
        }
        val pages = withContext(Dispatchers.Default) {
            services.pageLayoutEngine.layoutChapter(displayChapter, spec, imageAspectResolver, bookId = currentBookId)
        }
        if (expectedGeneration != chapterLoadGeneration || _uiState.value.currentChapterIndex != chapter.chapterIndex) return
        val targetPageIdx = if (goToLastPage) {
            pages.lastIndex.coerceAtLeast(0)
        } else {
            services.pageLayoutEngine.findPageIndexForCharOffset(pages, targetCharOffset)
        }
        val activePage = pages.getOrNull(targetPageIdx)
        val newCharOffset = activePage?.startCharOffset ?: targetCharOffset
        if (goToLastPage) {
            readingAnchorCharOffset = newCharOffset
        }
        val progress = computeOverallProgress(chapter.chapterIndex, newCharOffset, displayChapter.charCount)

        _uiState.update {
            if (expectedGeneration != chapterLoadGeneration || it.currentChapterIndex != chapter.chapterIndex) {
                it
            } else {
                it.copy(
                    pages = pages,
                    activeLayoutSpec = spec,
                    currentChapterContent = displayChapter,
                    currentPageIndex = targetPageIdx,
                    currentCharOffset = newCharOffset,
                    overallProgress = progress,
                    isPaginating = false
                )
            }
        }
        saveProgressNow(force = false)
    }

    fun quickAddPurifyRule(
        pattern: String,
        replacement: String = "",
        scopeToCurrentBook: Boolean = true,
        isRegex: Boolean = false
    ) {
        val cleanPattern = pattern.trim()
        if (cleanPattern.isEmpty()) return
        val state = _uiState.value
        val curBookTitle = state.bookEntity?.title.orEmpty().trim()
        val curChapterIdx = state.currentChapterIndex
        val anchorOffset = state.currentCharOffset
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val ruleName = if (replacement.isBlank()) {
                    "快捷屏蔽：${cleanPattern.take(14)}"
                } else {
                    "快捷替换：${cleanPattern.take(8)}→${replacement.take(8)}"
                }
                services.replaceRuleRepository.upsert(
                    com.luminaread.app.data.db.ReplaceRuleEntity(
                        name = ruleName,
                        groupName = "划词快捷净化",
                        pattern = cleanPattern,
                        replacement = replacement,
                        isRegex = isRegex,
                        scope = if (scopeToCurrentBook && curBookTitle.isNotBlank()) curBookTitle else "",
                        scopeTitle = false,
                        scopeContent = true,
                        isEnabled = true,
                        isBuiltIn = false
                    )
                )
            }
            if (!state.effectiveConfig.textPurifyEnabled) {
                services.container.readerPreferences.updateGlobalConfig { it.copy(textPurifyEnabled = true) }
            }
            chapterCache.clear()
            services.pageLayoutEngine.clearCache()
            loadChapter(
                chapterIndex = curChapterIdx,
                targetCharOffset = anchorOffset,
                isInitial = false
            )
        }
    }

    fun jumpToPageForCharOffset(charOffset: Int) {
        val state = _uiState.value
        if (state.effectiveConfig.readingMode == com.luminaread.app.data.prefs.ReadingMode.SCROLLED) {
            if (kotlin.math.abs(charOffset - state.currentCharOffset) >= 20) {
                readingAnchorCharOffset = charOffset.coerceAtLeast(0)
                _uiState.update {
                    it.copy(
                        currentCharOffset = charOffset.coerceAtLeast(0),
                        overallProgress = computeOverallProgress(
                            state.currentChapterIndex,
                            charOffset.coerceAtLeast(0),
                            state.currentChapterContent?.charCount ?: 1
                        ),
                        scrollJumpNonce = it.scrollJumpNonce + 1
                    )
                }
            }
            return
        }
        if (state.pages.isEmpty()) return
        val targetIdx = services.pageLayoutEngine.findPageIndexForCharOffset(state.pages, charOffset)
        if (targetIdx != state.currentPageIndex) {
            val page = state.pages[targetIdx]
            readingAnchorCharOffset = page.startCharOffset
            _uiState.update {
                it.copy(
                    currentPageIndex = targetIdx,
                    currentCharOffset = page.startCharOffset,
                    overallProgress = computeOverallProgress(state.currentChapterIndex, page.startCharOffset, state.currentChapterContent?.charCount ?: 1)
                )
            }
        }
    }

    /**
     * 支持 EPUB 单文件多节 `#anchor` 的目录精准跳转：
     * 当目录项带有 `#anchor` 或指向同一章子节时，自动在目标章节正文中定位子节标题偏移，告别固定跳回章节开头 0。
     */
    fun jumpToTocItem(item: com.luminaread.app.core.model.TocItem) {
        val targetCh = item.chapterIndex
        val anchor = item.anchor?.trim().orEmpty()
        val tocTitle = item.title.trim()
        if (anchor.isEmpty() && tocTitle.isEmpty()) {
            loadChapter(targetCh, 0)
            return
        }
        viewModelScope.launch {
            val chContent = fetchChapterContent(targetCh)
            val resolvedOffset = if (chContent != null && (anchor.isNotEmpty() || tocTitle.length >= 2)) {
                resolveTocAnchorCharOffset(chContent, anchor, tocTitle)
            } else 0
            loadChapter(targetCh, resolvedOffset)
        }
    }

    private fun resolveTocAnchorCharOffset(content: ChapterContent, anchor: String, title: String): Int {
        val plain = content.plainText
        if (plain.isBlank()) return 0
        val cleanTitle = title.replace(Regex("\\s+"), "").trim()
        if (cleanTitle.length >= 2) {
            var offset = 0
            for (block in content.blocks) {
                val blockText = when (block) {
                    is ChapterBlock.Heading -> block.text
                    is ChapterBlock.Paragraph -> block.text
                    is ChapterBlock.BlockQuote -> block.text
                    is ChapterBlock.ListItem -> "${block.marker} ${block.text}"
                    is ChapterBlock.CodeBlock -> block.code
                    else -> ""
                }
                val cleanBlock = blockText.replace(Regex("\\s+"), "")
                if (block is ChapterBlock.Heading && cleanBlock.contains(cleanTitle, ignoreCase = true)) {
                    return offset
                }
                if (cleanBlock.startsWith(cleanTitle, ignoreCase = true)) {
                    return offset
                }
                val advance = when (block) {
                    is ChapterBlock.Paragraph -> block.text.length + 1
                    is ChapterBlock.Heading -> block.text.length + 1
                    is ChapterBlock.BlockQuote -> block.text.length + 1
                    is ChapterBlock.ListItem -> block.marker.length + 1 + block.text.length + 1
                    is ChapterBlock.CodeBlock -> block.code.length + 1
                    else -> 0
                }
                offset += advance
            }
            val directIdx = plain.indexOf(title, ignoreCase = true)
            if (directIdx > 0) return directIdx
        }
        if (anchor.isNotBlank()) {
            val directAnchor = plain.indexOf(anchor, ignoreCase = true)
            if (directAnchor > 0) return directAnchor
        }
        return 0
    }

    private fun prefetchNeighbors(
        chapterIndex: Int,
        expectedGeneration: Long = chapterLoadGeneration
    ) {
        val parsed = _uiState.value.parsedBook ?: return
        if (currentViewport.widthPx <= 0 || currentViewport.heightPx <= 0) return
        val currentBookId = _uiState.value.bookId
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch {
            val spec = buildLayoutSpec()
            val prevIdx = chapterIndex - 1
            val nextIdx = chapterIndex + 1

            // 99% 阅读方向为向后翻章：优先预取并预排下一章，立即供跨章零卡顿上屏
            val nextFirst = if (nextIdx <= parsed.spine.lastIndex) {
                fetchChapterContent(nextIdx)?.let { ch ->
                    withContext(Dispatchers.Default) {
                        val disp = ChineseConverter.convertChapter(ch, spec.config.chineseConvertMode)
                        services.pageLayoutEngine.layoutChapter(disp, spec, imageAspectResolver, bookId = currentBookId).firstOrNull()
                    }
                }
            } else null

            if (expectedGeneration != chapterLoadGeneration || _uiState.value.currentChapterIndex != chapterIndex) return@launch
            if (nextFirst != null) {
                _uiState.update { it.copy(nextChapterFirstPage = nextFirst) }
            }

            val prevLast = if (prevIdx >= 0) {
                fetchChapterContent(prevIdx)?.let { ch ->
                    withContext(Dispatchers.Default) {
                        val disp = ChineseConverter.convertChapter(ch, spec.config.chineseConvertMode)
                        services.pageLayoutEngine.layoutChapter(disp, spec, imageAspectResolver, bookId = currentBookId).lastOrNull()
                    }
                }
            } else null

            if (expectedGeneration == chapterLoadGeneration && _uiState.value.currentChapterIndex == chapterIndex) {
                _uiState.update {
                    it.copy(prevChapterLastPage = prevLast, nextChapterFirstPage = nextFirst)
                }
            }

            // v3.3.0 静默预取并预排后第 2 章进入 24 章排版缓存，连续快翻跨章零等待
            val nextNextIdx = chapterIndex + 2
            if (nextNextIdx <= parsed.spine.lastIndex &&
                expectedGeneration == chapterLoadGeneration &&
                _uiState.value.currentChapterIndex == chapterIndex
            ) {
                fetchChapterContent(nextNextIdx)?.let { ch ->
                    withContext(Dispatchers.Default) {
                        val disp = ChineseConverter.convertChapter(ch, spec.config.chineseConvertMode)
                        services.pageLayoutEngine.layoutChapter(disp, spec, imageAspectResolver, bookId = currentBookId)
                    }
                }
            }
        }
    }

    fun buildLayoutSpec(): LayoutSpec {
        val state = _uiState.value
        return buildLayoutSpecFromConfig(state.effectiveConfig, state.prefsState.customFonts)
    }

    fun updateDynamicCoverAccent(color: androidx.compose.ui.graphics.Color?) {
        if (dynamicCoverAccent == color) return
        dynamicCoverAccent = color
        val state = _uiState.value
        if (state.activeLayoutSpec != null) {
            val refreshed = buildLayoutSpecFromConfig(state.effectiveConfig, state.prefsState.customFonts)
            _uiState.update { it.copy(activeLayoutSpec = refreshed) }
        }
    }

    private fun buildLayoutSpecFromConfig(
        baseConfig: ReaderConfig,
        customFonts: List<CustomFontEntry>
    ): LayoutSpec {
        val adjustedConfig = baseConfig.copy(
            marginHorizontalDp = currentViewport.effectiveMarginHorizontalDp
        )
        val palette = ReaderThemes.resolve(adjustedConfig, dynamicCoverAccent = dynamicCoverAccent)
        val typeface = FontCatalog.resolveTypeface(
            context = appContext,
            fontId = adjustedConfig.fontId,
            customFonts = customFonts,
            weight = adjustedConfig.fontWeight
        )
        return LayoutSpec(
            widthPx = currentViewport.widthPx.coerceAtLeast(100),
            heightPx = currentViewport.heightPx.coerceAtLeast(100),
            density = currentViewport.density,
            scaledDensity = currentViewport.scaledDensity,
            config = adjustedConfig,
            typeface = typeface,
            useDoubleColumn = currentViewport.useDoubleColumn,
            textColor = palette.textPrimary.toArgb(),
            secondaryColor = palette.textSecondary.toArgb(),
            accentColor = palette.accent.toArgb(),
            backgroundColor = palette.background.toArgb()
        )
    }

    fun goToNextPage(isTtsPlaying: Boolean = false) {
        onUserInteraction()
        clearSelection()
        val state = _uiState.value
        val nowMs = System.currentTimeMillis()
        // 纯文字平均读速统计：仅正向翻页、上一页停留 ≥2s 且非听书态计入读字数
        if (!isTtsPlaying && lastPageEnteredAtMs > 0L && nowMs - lastPageEnteredAtMs >= 2000L) {
            val prevPage = state.pages.getOrNull(state.currentPageIndex)
            val chars = prevPage?.let { (it.endCharOffset - it.startCharOffset).coerceIn(0, 1500) } ?: 0
            if (chars >= 80) {
                services.readingTimerController.recordPageTurn(chars, nowMs)
            }
        }
        lastPageEnteredAtMs = nowMs
        if (state.currentPageIndex < state.pages.lastIndex) {
            val newIdx = state.currentPageIndex + 1
            val page = state.pages[newIdx]
            readingAnchorCharOffset = page.startCharOffset
            val progress = computeOverallProgress(
                state.currentChapterIndex,
                page.startCharOffset,
                state.currentChapterContent?.charCount ?: 1
            )
            _uiState.update {
                it.copy(
                    currentPageIndex = newIdx,
                    currentCharOffset = page.startCharOffset,
                    overallProgress = progress
                )
            }
            saveProgressNow(force = false)
        } else {
            val spine = state.parsedBook?.spine ?: return
            val spinePos = spine.indexOfFirst { it.index == state.currentChapterIndex }
            val nextChapterIdx = when {
                spinePos >= 0 && spinePos < spine.lastIndex -> spine[spinePos + 1].index
                spinePos < 0 && state.currentChapterIndex < spine.lastIndex -> state.currentChapterIndex + 1
                else -> null
            }
            if (nextChapterIdx != null) {
                loadChapter(nextChapterIdx, targetCharOffset = 0)
            } else if (state.bookEntity?.originType == BookOriginType.WEB_ARTICLE.name) {
                val ent = state.bookEntity
                viewModelScope.launch {
                    val appended = appendNextWebArticleChapterIfAvailable(ent)
                    if (!appended) {
                        _uiState.update { it.copy(toastMessage = "已经是最后一页了") }
                    }
                }
            } else {
                _uiState.update { it.copy(toastMessage = "已经是最后一页了") }
            }
        }
    }

    fun goToPrevPage() {
        onUserInteraction()
        clearSelection()
        val state = _uiState.value
        if (state.currentPageIndex > 0) {
            val newIdx = state.currentPageIndex - 1
            val page = state.pages[newIdx]
            readingAnchorCharOffset = page.startCharOffset
            val progress = computeOverallProgress(
                state.currentChapterIndex,
                page.startCharOffset,
                state.currentChapterContent?.charCount ?: 1
            )
            _uiState.update {
                it.copy(
                    currentPageIndex = newIdx,
                    currentCharOffset = page.startCharOffset,
                    overallProgress = progress
                )
            }
            saveProgressNow(force = false)
        } else {
            val spine = state.parsedBook?.spine
            val spinePos = spine?.indexOfFirst { it.index == state.currentChapterIndex } ?: -1
            val prevChapterIdx = when {
                spine != null && spinePos > 0 -> spine[spinePos - 1].index
                spine != null && spinePos < 0 && state.currentChapterIndex > 0 -> state.currentChapterIndex - 1
                else -> null
            }
            if (prevChapterIdx != null) {
                loadChapter(prevChapterIdx, targetCharOffset = 0, goToLastPage = true)
            } else {
                _uiState.update { it.copy(toastMessage = "已经是第一页了") }
            }
        }
    }

    fun seekToOverallProgress(progress: Float) {
        onUserInteraction()
        val parsed = _uiState.value.parsedBook ?: return
        if (parsed.spine.isEmpty()) return
        val clamped = progress.coerceIn(0f, 1f)
        val targetChapter = kotlin.math.round(clamped * parsed.spine.lastIndex).toInt().coerceIn(0, parsed.spine.lastIndex)
        if (targetChapter != _uiState.value.currentChapterIndex) {
            loadChapter(targetChapter, targetCharOffset = 0)
        } else {
            val pages = _uiState.value.pages
            val chLen = _uiState.value.currentChapterContent?.charCount ?: 0
            val chapterFrac = ((clamped * parsed.spine.size) - targetChapter).coerceIn(0f, 1f)
            if (pages.isNotEmpty()) {
                val targetPage = kotlin.math.round(chapterFrac * pages.lastIndex).toInt().coerceIn(0, pages.lastIndex)
                val p = pages[targetPage]
                readingAnchorCharOffset = p.startCharOffset
                _uiState.update {
                    it.copy(
                        currentPageIndex = targetPage,
                        currentCharOffset = p.startCharOffset,
                        overallProgress = clamped,
                        scrollJumpNonce = it.scrollJumpNonce + 1
                    )
                }
                saveProgressNow(force = true)
            } else if (chLen > 0) {
                val targetOffset = kotlin.math.round(chapterFrac * chLen).toInt().coerceIn(0, (chLen - 1).coerceAtLeast(0))
                readingAnchorCharOffset = targetOffset
                _uiState.update {
                    it.copy(
                        currentCharOffset = targetOffset,
                        overallProgress = clamped,
                        scrollJumpNonce = it.scrollJumpNonce + 1
                    )
                }
                saveProgressNow(force = true)
            }
        }
    }

    fun onScrollPositionChanged(chapterIndex: Int, charOffset: Int, isTtsPlaying: Boolean = false) {
        val state = _uiState.value
        val chChanged = chapterIndex != state.currentChapterIndex
        val nowMs = System.currentTimeMillis()
        if (!isTtsPlaying && !chChanged && lastScrollCountedChapter == chapterIndex) {
            val delta = charOffset - lastScrollCountedOffset
            if (delta in 80..1500 && nowMs - lastScrollCountedAtMs >= 2000L) {
                services.readingTimerController.recordPageTurn(delta, nowMs)
                lastScrollCountedOffset = charOffset
                lastScrollCountedAtMs = nowMs
            } else if (delta < 0) {
                lastScrollCountedOffset = charOffset
            }
        } else {
            lastScrollCountedChapter = chapterIndex
            lastScrollCountedOffset = charOffset
            lastScrollCountedAtMs = nowMs
        }
        readingAnchorCharOffset = charOffset.coerceAtLeast(0)
        val matchedChapter = state.loadedScrollChapters.firstOrNull { it.chapterIndex == chapterIndex }
        val chLen = matchedChapter?.charCount ?: state.currentChapterContent?.charCount ?: 1
        val progress = computeOverallProgress(chapterIndex, charOffset, chLen)
        _uiState.update {
            it.copy(
                currentChapterIndex = chapterIndex,
                currentChapterContent = if (chChanged && matchedChapter != null) matchedChapter else it.currentChapterContent,
                currentCharOffset = charOffset,
                overallProgress = progress
            )
        }
        saveProgressNow(force = chChanged)
    }

    private fun computeOverallProgress(chapterIdx: Int, charOffset: Int, chapterCharCount: Int): Float {
        val totalChapters = _uiState.value.parsedBook?.spine?.size?.coerceAtLeast(1) ?: 1
        val chFrac = if (chapterCharCount > 0) (charOffset.toFloat() / chapterCharCount).coerceIn(0f, 1f) else 0f
        return ((chapterIdx + chFrac) / totalChapters).coerceIn(0f, 1f)
    }

    fun promoteCurrentBookToShelf() {
        val id = _uiState.value.bookId
        val cur = _uiState.value.bookEntity ?: return
        if (cur.isInShelf) return
        viewModelScope.launch(Dispatchers.IO) {
            bookDao.setInShelf(id, true)
            _uiState.update { st ->
                st.copy(
                    bookEntity = st.bookEntity?.copy(isInShelf = true),
                    toastMessage = "已将《${cur.title}》加入书架"
                )
            }
        }
    }

    fun saveProgressNow(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastSavedProgressMs < 2000L) return
        lastSavedProgressMs = now
        val state = _uiState.value
        if (state.bookId.isBlank()) return
        val curTitle = state.currentChapterContent?.title?.takeIf { it.isNotBlank() }
            ?: state.parsedBook?.spine?.firstOrNull { it.index == state.currentChapterIndex }?.title.orEmpty()
        val ent = state.bookEntity
        val progressChanged = ent == null ||
            ent.currentChapterIndex != state.currentChapterIndex ||
            kotlin.math.abs(ent.currentCharOffset - state.currentCharOffset) >= 24 ||
            kotlin.math.abs(ent.overallProgress - state.overallProgress) >= 0.001f
        if (!progressChanged && !force) return
        if (progressChanged) {
            services.syncEngine.markProgressDirty(state.bookId)
            _uiState.update { st ->
                st.copy(
                    bookEntity = st.bookEntity?.copy(
                        currentChapterIndex = state.currentChapterIndex,
                        currentCharOffset = state.currentCharOffset,
                        overallProgress = state.overallProgress,
                        lastChapterTitle = curTitle.ifBlank { st.bookEntity.lastChapterTitle }
                    )
                )
            }
        }
        val targetBookId = state.bookId
        val targetChapterIndex = state.currentChapterIndex
        val targetCharOffset = state.currentCharOffset
        val targetOverallProgress = state.overallProgress
        // 仅当真实产生进度变化时才写库推进 updatedAt，彻底杜绝进书未翻页就刷新 updatedAt 覆盖另一设备进度
        if (!progressChanged) return
        services.appIoScope.launch(NonCancellable) {
            runCatching {
                bookDao.updateProgress(
                    bookId = targetBookId,
                    chapterIndex = targetChapterIndex,
                    charOffset = targetCharOffset,
                    overallProgress = targetOverallProgress,
                    readAt = now,
                    chapterTitle = curTitle
                )
            }
        }
    }

    // ==================== 偏好设置（全局 / 单书覆盖） ====================

    fun setSettingsScope(scope: SettingsScope) {
        _uiState.update { it.copy(settingsScope = scope) }
    }

    fun updateConfig(
        transformGlobal: (ReaderConfig) -> ReaderConfig,
        transformOverride: (BookReaderOverrides) -> BookReaderOverrides
    ) {
        val state = _uiState.value
        val bookId = state.bookId
        viewModelScope.launch {
            if (state.settingsScope == SettingsScope.BOOK && bookId.isNotBlank()) {
                readerPrefs.updateBookOverrides(bookId, transformOverride)
            } else {
                readerPrefs.updateGlobalConfig(transformGlobal)
            }
        }
    }

    fun updateGlobalConfig(transform: (ReaderConfig) -> ReaderConfig) {
        viewModelScope.launch {
            readerPrefs.updateGlobalConfig(transform)
        }
    }

    fun clearBookOverrides() {
        val bookId = _uiState.value.bookId
        if (bookId.isBlank()) return
        viewModelScope.launch {
            readerPrefs.clearBookOverrides(bookId)
            _uiState.update { it.copy(toastMessage = "已恢复使用全局默认排版") }
        }
    }

    fun updateBookAccentPreset(presetId: String?) {
        val bookId = _uiState.value.bookId
        if (bookId.isBlank()) return
        viewModelScope.launch {
            readerPrefs.updateBookOverrides(bookId) { ov ->
                if (presetId == null) {
                    ov.copy(accentPresetId = null, customAccentColorHex = null)
                } else {
                    ov.copy(accentPresetId = presetId, customAccentColorHex = null)
                }
            }
        }
    }

    fun toggleDarkMode() = toggleDarkQuickly()

    fun toggleDarkQuickly() {
        val state = _uiState.value
        val current = state.effectiveConfig
        val isDark = ReaderThemes.resolve(current, dynamicCoverAccent = dynamicCoverAccent).isDark
        val bookId = state.bookId
        val bookOverride = state.prefsState.bookOverrides[bookId]
        val hasBookThemeOverride = bookOverride != null &&
            (bookOverride.themeId != null || bookOverride.customBgColorHex != null)

        val targetThemeId = if (isDark) current.lastLightThemeId else current.lastDarkThemeId
        val targetBgHex = if (isDark) current.lastLightCustomBgHex else current.lastDarkCustomBgHex
        val targetTextHex = if (isDark) current.lastLightCustomTextHex else current.lastDarkCustomTextHex
        val targetAccentHex = if (isDark) current.lastLightCustomAccentHex else current.lastDarkCustomAccentHex

        viewModelScope.launch {
            readerPrefs.updateGlobalConfig { global ->
                if (isDark) {
                    val nextAccentPresetId = if (global.separateDayNightAccent) {
                        global.lightAccentPresetId
                    } else {
                        global.accentPresetId
                    }
                    global.copy(
                        lastDarkThemeId = current.themeId,
                        lastDarkCustomBgHex = current.customBgColorHex,
                        lastDarkCustomTextHex = current.customTextColorHex,
                        lastDarkCustomAccentHex = current.customAccentColorHex,
                        darkAccentPresetId = if (global.separateDayNightAccent) {
                            global.darkAccentPresetId.ifBlank { global.accentPresetId }
                        } else {
                            global.darkAccentPresetId
                        },
                        accentPresetId = nextAccentPresetId,
                        themeId = targetThemeId,
                        customBgColorHex = targetBgHex,
                        customTextColorHex = targetTextHex,
                        customAccentColorHex = targetAccentHex
                    )
                } else {
                    val nextAccentPresetId = if (global.separateDayNightAccent) {
                        global.darkAccentPresetId
                    } else {
                        global.accentPresetId
                    }
                    global.copy(
                        lastLightThemeId = current.themeId,
                        lastLightCustomBgHex = current.customBgColorHex,
                        lastLightCustomTextHex = current.customTextColorHex,
                        lastLightCustomAccentHex = current.customAccentColorHex,
                        lightAccentPresetId = if (global.separateDayNightAccent) {
                            global.lightAccentPresetId.ifBlank { global.accentPresetId }
                        } else {
                            global.lightAccentPresetId
                        },
                        accentPresetId = nextAccentPresetId,
                        themeId = targetThemeId,
                        customBgColorHex = targetBgHex,
                        customTextColorHex = targetTextHex,
                        customAccentColorHex = targetAccentHex
                    )
                }
            }
            if (hasBookThemeOverride && bookId.isNotBlank()) {
                readerPrefs.updateBookOverrides(bookId) { ov ->
                    ov.copy(
                        themeId = targetThemeId,
                        customBgColorHex = targetBgHex,
                        customTextColorHex = targetTextHex,
                        customAccentColorHex = targetAccentHex
                    )
                }
            }
        }
    }

    fun importCustomFont(uri: Uri) {
        viewModelScope.launch {
            val result = FontCatalog.importFontFromUri(appContext, uri)
            result.onSuccess { entry ->
                readerPrefs.addCustomFont(entry)
                updateConfig(
                    transformGlobal = { it.copy(fontId = entry.id) },
                    transformOverride = { it.copy(fontId = entry.id) }
                )
                _uiState.update { it.copy(toastMessage = "已导入并应用字体「${entry.name}」") }
            }.onFailure { err ->
                _uiState.update { it.copy(toastMessage = "字体导入失败：${err.message}") }
            }
        }
    }

    fun removeCustomFont(entry: CustomFontEntry) {
        viewModelScope.launch {
            readerPrefs.removeCustomFont(entry.id)
            FontCatalog.deleteCustomFontFile(entry)
            if (_uiState.value.effectiveConfig.fontId == entry.id) {
                updateConfig(
                    transformGlobal = { it.copy(fontId = FontCatalog.SYSTEM_SERIF_ID) },
                    transformOverride = { it.copy(fontId = FontCatalog.SYSTEM_SERIF_ID) }
                )
            }
            _uiState.update { it.copy(toastMessage = "已移除字体「${entry.name}」") }
        }
    }

    // ==================== 书签 / 高亮 / 批注 / 搜书 ====================

    fun toggleBookmarkAtCurrentPage() {
        val state = _uiState.value
        val existing = state.bookmarks.firstOrNull {
            it.chapterIndex == state.currentChapterIndex &&
                kotlin.math.abs(it.charOffset - state.currentCharOffset) < 60
        }
        viewModelScope.launch {
            if (existing != null) {
                deleteBookmark(existing.id)
                _uiState.update { it.copy(toastMessage = "已移除当前页书签") }
            } else {
                val chapter = state.currentChapterContent
                val snippet = chapter?.plainText
                    ?.drop(state.currentCharOffset.coerceIn(0, (chapter.plainText.length - 1).coerceAtLeast(0)))
                    ?.take(48)
                    ?.replace('\n', ' ')
                    ?.trim()
                    .orEmpty()
                bookmarkDao.insert(
                    BookmarkEntity(
                        bookId = state.bookId,
                        chapterIndex = state.currentChapterIndex,
                        chapterTitle = chapter?.title ?: "第 ${state.currentChapterIndex + 1} 章",
                        charOffset = state.currentCharOffset,
                        snippet = snippet.ifBlank { "书签位置" }
                    )
                )
                _uiState.update { it.copy(toastMessage = "已添加书签") }
            }
        }
    }

    fun deleteBookmark(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val bm = bookmarkDao.getById(id)
            if (bm != null) {
                val book = bookDao.getById(bm.bookId)
                val syncKey = book?.syncKey?.takeIf { it.isNotBlank() }
                    ?: book?.let { com.luminaread.app.core.sync.BookFingerprintMatcher.computeForBook(it) }
                if (!syncKey.isNullOrBlank()) {
                    val entityKey = com.luminaread.app.core.sync.BookFingerprintMatcher.bookmarkKey(
                        syncKey, bm.chapterIndex, bm.charOffset, bm.snippet
                    )
                    services.syncEngine.recordDeletionTombstone(
                        com.luminaread.app.core.sync.SyncEntityTypes.BOOKMARK,
                        entityKey
                    )
                }
            }
            bookmarkDao.deleteById(id)
        }
    }

    fun addHighlight(
        range: TextSelectionRange,
        colorHex: String,
        note: String = "",
        style: String? = null
    ) {
        val state = _uiState.value
        val resolvedStyle = style?.takeIf { it.isNotBlank() } ?: state.effectiveConfig.lastHighlightStyle.ifBlank { "HIGHLIGHT" }
        val chTitle = state.currentChapterContent?.title ?: "第 ${range.chapterIndex + 1} 章"
        viewModelScope.launch {
            highlightDao.insert(
                HighlightEntity(
                    bookId = state.bookId,
                    chapterIndex = range.chapterIndex,
                    chapterTitle = chTitle,
                    startOffset = range.startOffset,
                    endOffset = range.endOffset,
                    selectedText = range.selectedText,
                    note = note.trim(),
                    colorHex = colorHex,
                    style = resolvedStyle
                )
            )
            readerPrefs.updateGlobalConfig {
                it.copy(lastHighlightColorHex = colorHex, lastHighlightStyle = resolvedStyle)
            }
            _uiState.update { it.copy(toastMessage = if (note.isNotBlank()) "已保存批注" else "已添加高亮") }
        }
    }

    /**
     * 触控笔直划松手即落笔高亮：按用户上次记忆的颜色与样式自动落库，
     * 同时保持选区并进入「高亮直编浮条」模式，方便随手改色、切换直线/波浪、写笔记或撤销删除。
     */
    fun commitStylusDirectHighlight(
        range: TextSelectionRange,
        anchorX: Float,
        anchorY: Float,
        boundsBox: com.luminaread.app.core.reader.SelectionBoundsBox? = null
    ) {
        onUserInteraction()
        val state = _uiState.value
        val colorHex = state.effectiveConfig.lastHighlightColorHex.ifBlank { ReaderThemes.HighlightColors.first().second }
        val style = state.effectiveConfig.lastHighlightStyle.ifBlank { "HIGHLIGHT" }
        val chTitle = state.currentChapterContent?.title ?: "第 ${range.chapterIndex + 1} 章"
        val resolvedBounds = boundsBox ?: computeCurrentSelectionBounds(range)
        _uiState.update {
            it.copy(
                selectionRange = range,
                selectionAnchorX = anchorX,
                selectionAnchorY = anchorY,
                selectionBoundsBox = resolvedBounds,
                editingHighlightId = null,
                showDictPopup = false,
                dictResult = null,
                dictError = null
            )
        }
        viewModelScope.launch {
            val insertedId = highlightDao.insert(
                HighlightEntity(
                    bookId = state.bookId,
                    chapterIndex = range.chapterIndex,
                    chapterTitle = chTitle,
                    startOffset = range.startOffset,
                    endOffset = range.endOffset,
                    selectedText = range.selectedText,
                    note = "",
                    colorHex = colorHex,
                    style = style
                )
            )
            _uiState.update { cur ->
                if (cur.selectionRange == range) cur.copy(editingHighlightId = insertedId) else cur
            }
        }
    }

    /**
     * 轻点正文中的已有高亮：立即选中该条高亮并弹出编辑浮条（支持一键改色、切样式、编辑批注、删除）。
     */
    fun selectExistingHighlight(
        highlight: HighlightEntity,
        anchorX: Float,
        anchorY: Float,
        boundsBox: com.luminaread.app.core.reader.SelectionBoundsBox? = null
    ) {
        onUserInteraction()
        val range = TextSelectionRange(
            chapterIndex = highlight.chapterIndex,
            startOffset = highlight.startOffset,
            endOffset = highlight.endOffset,
            selectedText = highlight.selectedText
        )
        val resolvedBounds = boundsBox ?: computeCurrentSelectionBounds(range)
        _uiState.update {
            it.copy(
                selectionRange = range,
                selectionAnchorX = anchorX,
                selectionAnchorY = anchorY,
                selectionBoundsBox = resolvedBounds,
                editingHighlightId = highlight.id,
                showDictPopup = false,
                dictResult = null,
                dictError = null
            )
        }
    }

    /**
     * 就地更新正在编辑的高亮颜色、样式（荧光/直线/波浪）与可选批注，并刷新用户上次偏好记忆。
     */
    fun updateEditingHighlight(
        highlightId: Long,
        colorHex: String,
        style: String,
        noteOverride: String? = null
    ) {
        viewModelScope.launch {
            val existing = withContext(Dispatchers.IO) { highlightDao.getById(highlightId) } ?: return@launch
            val finalNote = noteOverride?.trim() ?: existing.note
            highlightDao.updateAnnotation(
                id = highlightId,
                note = finalNote,
                colorHex = colorHex,
                style = style
            )
            readerPrefs.updateGlobalConfig {
                it.copy(lastHighlightColorHex = colorHex, lastHighlightStyle = style)
            }
            if (noteOverride != null) {
                _uiState.update { it.copy(toastMessage = "已更新批注") }
            }
        }
    }

    /**
     * 触控笔橡皮擦 / 按住笔侧键划过正文时，命中已有高亮立即擦除。
     */
    fun eraseHighlightAtOffset(chapterIndex: Int, charOffset: Int): Boolean {
        val hit = com.luminaread.app.core.reader.SelectionAndStylusPolicy.findHighlightAtOffset(
            highlights = _uiState.value.highlights.filter { it.chapterIndex == chapterIndex },
            charOffset = charOffset,
            startOf = { it.startOffset },
            endOf = { it.endOffset }
        ) ?: return false
        deleteHighlight(hit.id)
        if (_uiState.value.editingHighlightId == hit.id) {
            clearSelection()
        }
        return true
    }

    private fun computeCurrentSelectionBounds(range: TextSelectionRange): com.luminaread.app.core.reader.SelectionBoundsBox? {
        val page = currentPage ?: return null
        val spec = _uiState.value.activeLayoutSpec ?: return null
        if (page.chapterIndex != range.chapterIndex) return null
        return services.pageLayoutEngine.computeSelectionGeometry(page, range, spec).boundsBox
    }

    fun deleteHighlight(id: Long) {
        // 0ms 乐观剔除内存态，彻底消除删除延迟与触控笔橡皮擦 120Hz 重复删库风暴
        _uiState.update { st ->
            st.copy(
                highlights = st.highlights.filterNot { it.id == id },
                editingHighlightId = if (st.editingHighlightId == id) null else st.editingHighlightId
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val hl = highlightDao.getById(id)
            if (hl != null) {
                val book = bookDao.getById(hl.bookId)
                val syncKey = book?.syncKey?.takeIf { it.isNotBlank() }
                    ?: book?.let { com.luminaread.app.core.sync.BookFingerprintMatcher.computeForBook(it) }
                if (!syncKey.isNullOrBlank()) {
                    val entityKey = com.luminaread.app.core.sync.BookFingerprintMatcher.highlightKey(
                        syncKey, hl.chapterIndex, hl.startOffset, hl.endOffset, hl.selectedText
                    )
                    services.syncEngine.recordDeletionTombstone(
                        com.luminaread.app.core.sync.SyncEntityTypes.HIGHLIGHT,
                        entityKey
                    )
                }
            }
            highlightDao.deleteById(id)
        }
    }

    fun searchInBook(query: String) {
        val trimmed = query.trim()
        searchJob?.cancel()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(searchHits = emptyList(), isSearchingInBook = false) }
            return
        }
        val state = _uiState.value
        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(isSearchingInBook = true) }
            val hits = withContext(Dispatchers.IO) {
                if (state.bookEntity?.originType == BookOriginType.ONLINE.name) {
                    chapterCacheDao.getChaptersForBook(state.bookId).flatMap { ch ->
                        val found = mutableListOf<InBookSearchHit>()
                        var idx = ch.plainText.indexOf(trimmed, ignoreCase = true)
                        while (idx >= 0 && found.size < 30) {
                            val start = (idx - 16).coerceAtLeast(0)
                            val end = (idx + trimmed.length + 24).coerceAtMost(ch.plainText.length)
                            found.add(
                                InBookSearchHit(
                                    chapterIndex = ch.chapterIndex,
                                    chapterTitle = ch.title,
                                    charOffset = idx,
                                    matchLength = trimmed.length,
                                    snippet = ch.plainText.substring(start, end).replace('\n', ' ')
                                )
                            )
                            idx = ch.plainText.indexOf(trimmed, idx + trimmed.length, ignoreCase = true)
                        }
                        found
                    }
                } else {
                    services.epubParser.searchInBook(state.bookId, trimmed, 100)
                }
            }
            _uiState.update { it.copy(searchHits = hits, isSearchingInBook = false) }
        }
    }

    // ==================== 划词与离线词典 ====================

    fun onLongPressWordOnPage(x: Float, y: Float, page: PageModel) {
        onUserInteraction()
        val spec = _uiState.value.activeLayoutSpec ?: buildLayoutSpec()
        val hit = services.pageLayoutEngine.hitTestWord(page, x, y, spec) ?: return
        val bounds = services.pageLayoutEngine.computeSelectionGeometry(page, hit, spec).boundsBox
        _uiState.update {
            it.copy(
                selectionRange = hit,
                selectionAnchorX = x,
                selectionAnchorY = y,
                selectionBoundsBox = bounds,
                editingHighlightId = null,
                showDictPopup = false,
                dictResult = null,
                dictError = null
            )
        }
    }

    fun selectTextManually(
        range: TextSelectionRange,
        anchorX: Float,
        anchorY: Float,
        boundsBox: com.luminaread.app.core.reader.SelectionBoundsBox? = null
    ) {
        onUserInteraction()
        val resolvedBounds = boundsBox ?: computeCurrentSelectionBounds(range)
        _uiState.update {
            it.copy(
                selectionRange = range,
                selectionAnchorX = anchorX,
                selectionAnchorY = anchorY,
                selectionBoundsBox = resolvedBounds,
                editingHighlightId = null,
                showDictPopup = false,
                dictResult = null,
                dictError = null
            )
        }
    }

    fun updateSelectionOffsets(
        startOffset: Int,
        endOffset: Int,
        anchorX: Float,
        anchorY: Float,
        boundsBox: com.luminaread.app.core.reader.SelectionBoundsBox? = null,
        preserveEditingHighlight: Boolean = false
    ) {
        onUserInteraction()
        val ch = _uiState.value.currentChapterContent ?: return
        val range = PageLayoutEngine.buildSelectionRange(ch.chapterIndex, ch.plainText, startOffset, endOffset) ?: return
        val resolvedBounds = boundsBox ?: computeCurrentSelectionBounds(range)
        val activeEditId = if (preserveEditingHighlight) _uiState.value.editingHighlightId else null
        _uiState.update {
            it.copy(
                selectionRange = range,
                selectionAnchorX = anchorX,
                selectionAnchorY = anchorY,
                selectionBoundsBox = resolvedBounds,
                editingHighlightId = activeEditId,
                showDictPopup = false,
                dictResult = null,
                dictError = null
            )
        }
        // 拖动期间仅乐观刷新内存态，避免 120Hz 跨字时连续高频写 SQLite；松手后由 commitEditingHighlightRangeIfNeeded 一次性落库
        if (activeEditId != null) {
            _uiState.update { st ->
                st.copy(
                    highlights = st.highlights.map { hl ->
                        if (hl.id == activeEditId) {
                            hl.copy(
                                startOffset = range.startOffset,
                                endOffset = range.endOffset,
                                selectedText = range.selectedText
                            )
                        } else {
                            hl
                        }
                    }
                )
            }
        }
    }

    /**
     * 拖动手柄松手时一次性把微调后的高亮区间持久化落库。
     */
    fun commitEditingHighlightRangeIfNeeded() {
        val state = _uiState.value
        val activeEditId = state.editingHighlightId ?: return
        val range = state.selectionRange ?: return
        viewModelScope.launch(Dispatchers.IO) {
            highlightDao.updateRange(
                id = activeEditId,
                startOffset = range.startOffset,
                endOffset = range.endOffset,
                selectedText = range.selectedText
            )
        }
    }

    fun expandSelectionToSentence() {
        val ch = _uiState.value.currentChapterContent ?: return
        val sel = _uiState.value.selectionRange ?: return
        val (s, e) = PageLayoutEngine.expandToSentenceRange(ch.plainText, sel.startOffset, sel.endOffset)
        val range = PageLayoutEngine.buildSelectionRange(ch.chapterIndex, ch.plainText, s, e) ?: return
        val resolvedBounds = computeCurrentSelectionBounds(range)
        _uiState.update {
            it.copy(
                selectionRange = range,
                selectionBoundsBox = resolvedBounds ?: it.selectionBoundsBox,
                editingHighlightId = null,
                showDictPopup = false
            )
        }
    }

    fun expandSelectionToParagraph() {
        val ch = _uiState.value.currentChapterContent ?: return
        val sel = _uiState.value.selectionRange ?: return
        val (s, e) = PageLayoutEngine.expandToParagraphRange(ch.plainText, sel.startOffset, sel.endOffset)
        val range = PageLayoutEngine.buildSelectionRange(ch.chapterIndex, ch.plainText, s, e) ?: return
        val resolvedBounds = computeCurrentSelectionBounds(range)
        _uiState.update {
            it.copy(
                selectionRange = range,
                selectionBoundsBox = resolvedBounds ?: it.selectionBoundsBox,
                editingHighlightId = null,
                showDictPopup = false
            )
        }
    }

    fun lookupSelectionInDict() {
        val word = _uiState.value.selectionRange?.selectedText?.trim() ?: return
        if (word.isEmpty()) return
        _uiState.update { it.copy(showDictPopup = true, isLookingUpDict = true, dictError = null, dictResult = null) }
        viewModelScope.launch {
            val ready = withContext(Dispatchers.IO) { services.offlineDictManager.ensureReady() }
            if (ready.isFailure) {
                _uiState.update {
                    it.copy(
                        isLookingUpDict = false,
                        dictError = "离线词典初始化失败：${ready.exceptionOrNull()?.message ?: "未知错误"}"
                    )
                }
                return@launch
            }
            val result = withContext(Dispatchers.IO) {
                services.offlineDictManager.lookup(word)
            }
            _uiState.update {
                it.copy(
                    isLookingUpDict = false,
                    dictResult = result,
                    dictError = if (result == null) "未在离线词库中找到「$word」" else null
                )
            }
        }
    }

    fun saveDictResultAsNote() {
        val state = _uiState.value
        val range = state.selectionRange ?: return
        val res = state.dictResult ?: return
        val noteText = buildString {
            append(res.word)
            if (!res.phoneticUs.isNullOrBlank()) append(" [/${res.phoneticUs}/]")
            if (res.translation.isNotBlank()) append("\n").append(res.translation)
            if (res.definition.isNotBlank()) append("\n").append(res.definition)
        }
        addHighlight(range, ReaderThemes.HighlightColors.first().second, noteText)
    }

    fun clearSelection() {
        _uiState.update {
            it.copy(
                selectionRange = null,
                selectionBoundsBox = null,
                editingHighlightId = null,
                showDictPopup = false,
                dictResult = null,
                dictError = null,
                isLookingUpDict = false
            )
        }
    }

    /**
     * 在线小说一键换源：拉取新源目录 → 智能按章节名/章节号对齐 → 补齐封面、清理旧缓存并无缝加载目标章。
     */
    suspend fun switchOnlineSource(candidate: OnlineBookItem): Result<String> {
        val entity = _uiState.value.bookEntity ?: return Result.failure(IllegalStateException("当前书籍未就绪"))
        val curChTitle = _uiState.value.currentChapterContent?.title?.takeIf { it.isNotBlank() }
            ?: _uiState.value.parsedBook?.spine?.firstOrNull { it.index == _uiState.value.currentChapterIndex }?.title?.takeIf { it.isNotBlank() }
            ?: entity.lastChapterTitle
        val curChIdx = _uiState.value.currentChapterIndex
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        return try {
            val detail = withContext(Dispatchers.IO) {
                services.onlineBookService.getBookDetail(candidate).getOrThrow()
            }
            if (detail.chapters.isEmpty()) error("新书源目录为空")
            val targetIdx = OnlineBookService.matchChapterIndex(curChTitle, curChIdx, detail.chapters)
            val targetTitle = detail.chapters.getOrNull(targetIdx)?.title.orEmpty()
            val resolvedCover = entity.coverPath?.takeIf { it.isNotBlank() }
                ?: detail.item.coverUrl?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                ?: candidate.coverUrl?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            val updatedEntity = entity.copy(
                sourceUrl = candidate.sourceUrl,
                onlineBookUrl = candidate.bookUrl,
                coverPath = resolvedCover,
                description = entity.description.ifBlank { detail.item.intro.orEmpty() },
                chapterCount = detail.chapters.size,
                cachedChapterCount = 0,
                currentChapterIndex = targetIdx,
                lastChapterTitle = targetTitle.ifBlank { entity.lastChapterTitle },
                updatedAt = System.currentTimeMillis()
            )
            withContext(Dispatchers.IO) {
                chapterCacheDao.deleteForBook(entity.bookId)
                bookDao.upsert(updatedEntity)
            }
            chapterCache.clear()
            activeOnlineItem = detail.item
            val newSpine = detail.chapters.map { ch ->
                com.luminaread.app.core.model.ChapterMeta(
                    index = ch.index,
                    id = "ch_${ch.index}",
                    title = ch.title,
                    href = ch.url,
                    filePath = ch.url
                )
            }
            val newToc = detail.chapters.map { ch ->
                com.luminaread.app.core.model.TocItem(
                    title = ch.title,
                    href = ch.url,
                    chapterIndex = ch.index
                )
            }
            val updatedParsed = _uiState.value.parsedBook?.copy(
                coverPath = resolvedCover,
                spine = newSpine,
                toc = newToc
            ) ?: com.luminaread.app.core.model.ParsedBook(
                bookId = entity.bookId,
                title = entity.title,
                author = entity.author,
                coverPath = resolvedCover,
                rootDir = entity.rootDir,
                spine = newSpine,
                toc = newToc,
                originType = BookOriginType.ONLINE
            )
            _uiState.update {
                it.copy(
                    bookEntity = updatedEntity,
                    parsedBook = updatedParsed,
                    onlineChapters = detail.chapters,
                    isLoading = false,
                    errorMessage = null,
                    toastMessage = "已切换至「${candidate.sourceName}」，对齐至第 ${targetIdx + 1} 章"
                )
            }
            loadChapter(targetIdx, 0, isInitial = true)
            services.syncEngine.scheduleDebouncedPush()
            Result.success("已切换至「${candidate.sourceName}」")
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    errorMessage = if (it.parsedBook == null) "换源失败：${t.message ?: "请尝试其他书源"}" else it.errorMessage
                )
            }
            Result.failure(t)
        }
    }

    fun consumeToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun resolveImageFile(href: String): File? {
        val bookId = _uiState.value.bookId
        if (bookId.isBlank()) return null
        return services.epubParser.resolveBookImageFile(bookId, href)
    }

    // ==================== AI 伴读与划词解析（v1.5.0） ====================

    // ==================== AI 伴读与划词解析（委托给 ReaderAiDelegate） ====================

    fun setAiPendingQuote(range: TextSelectionRange?) = aiDelegate.setAiPendingQuote(range)

    fun clearAiPendingQuote() = aiDelegate.clearAiPendingQuote()

    fun setAiContextScope(scope: AiContextScope) = aiDelegate.setAiContextScope(scope)

    fun toggleAiAllowSpoilerTools() = aiDelegate.toggleAiAllowSpoilerTools()

    fun clearAiError() = aiDelegate.clearAiError()

    fun refreshAiContextEstimate() = aiDelegate.refreshAiContextEstimate()

    fun startNewAiTopic() = aiDelegate.startNewAiTopic()

    fun stopAiStreaming() = aiDelegate.stopAiStreaming()

    fun sendAiMessage(userInput: String, quickAction: AiQuickAction? = null) =
        aiDelegate.sendAiMessage(userInput, quickAction)

    fun retryLastAiMessage() = aiDelegate.retryLastAiMessage()

    fun summarizeReadChapters(maxBatchChapters: Int = 15) =
        aiDelegate.summarizeReadChapters(maxBatchChapters)

    fun stopAiSummarizing() = aiDelegate.stopAiSummarizing()

    fun saveManualBookMemory(
        id: Long?,
        kind: String,
        title: String,
        content: String,
        fromChapter: Int,
        toChapter: Int
    ) = aiDelegate.saveManualBookMemory(id, kind, title, content, fromChapter, toChapter)

    fun deleteBookMemory(id: Long) = aiDelegate.deleteBookMemory(id)

    fun clearBookMemories() = aiDelegate.clearBookMemories()

    fun saveAiReplyAsNote(message: AiChatMessageEntity) = aiDelegate.saveAiReplyAsNote(message)

    fun deleteAiMessage(id: Long) = aiDelegate.deleteAiMessage(id)

    fun clearBookAiHistory() = aiDelegate.clearBookAiHistory()


    override fun onCleared() {
        saveProgressNow(force = true)
        services.syncEngine.pushImmediateOnExit()
        // onForegroundChanged(false) flushes safely on ReadingTimerController's own SupervisorJob scope
        services.readingTimerController.onForegroundChanged(false)
        layoutDebounceJob?.cancel()
        timerTickerJob?.cancel()
        prefsObserveJob?.cancel()
        dbObserveJob?.cancel()
        searchJob?.cancel()
        aiDelegate.cancelAll()
        super.onCleared()
    }
}
