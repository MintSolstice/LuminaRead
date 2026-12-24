package com.luminaread.app.viewmodel

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.luminaread.app.core.ai.AiBookDataSource
import com.luminaread.app.core.ai.AiBookToolbox
import com.luminaread.app.core.ai.AiContextBuilder
import com.luminaread.app.core.ai.AiContextScope
import com.luminaread.app.core.ai.AiProfileCodec
import com.luminaread.app.core.ai.AiQuickAction
import com.luminaread.app.core.ai.AiRequestMessage
import com.luminaread.app.core.ai.AiToolCallAccumulator
import com.luminaread.app.core.ai.AiToolTraceCodec
import com.luminaread.app.core.ai.AiToolTraceItem
import com.luminaread.app.core.ai.BookMemoryKind
import com.luminaread.app.core.ai.OpenAiCompatibleClient
import com.luminaread.app.core.ai.RecallSnippet
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.core.model.BookSourceRule
import com.luminaread.app.core.model.BookSourceSummary
import com.luminaread.app.core.model.ChapterBlock
import com.luminaread.app.core.model.ChapterContent
import com.luminaread.app.core.model.ChapterMeta
import com.luminaread.app.core.model.DictLookupResult
import com.luminaread.app.core.model.InBookSearchHit
import com.luminaread.app.core.model.OnlineBookDetail
import com.luminaread.app.core.model.OnlineBookItem
import com.luminaread.app.core.model.OnlineChapterItem
import com.luminaread.app.core.model.PageElement
import com.luminaread.app.core.model.PageModel
import com.luminaread.app.core.model.ParsedBook
import com.luminaread.app.core.model.ReadingStatsSummary
import com.luminaread.app.core.model.TextSelectionRange
import com.luminaread.app.core.reader.ChineseConverter
import com.luminaread.app.core.reader.LayoutSpec
import com.luminaread.app.core.reader.PageLayoutEngine
import com.luminaread.app.core.source.CachedExploreCategory
import com.luminaread.app.core.source.CachedExplorePayload
import com.luminaread.app.core.source.ExploreCategory
import com.luminaread.app.core.source.ExploreCategoryNormalizer
import com.luminaread.app.core.source.MainstreamBookstoreService
import com.luminaread.app.core.source.MainstreamRankBook
import com.luminaread.app.core.source.MainstreamRankService
import com.luminaread.app.core.source.OnlineBookService
import com.luminaread.app.core.source.VerifiedSourceCandidate
import com.luminaread.app.core.source.VerifiedSourceMatchSnapshot
import com.luminaread.app.core.source.PurifiedWebArticle
import com.luminaread.app.core.source.SniffedSourceLink
import com.luminaread.app.core.source.SourceImportOutcome
import com.luminaread.app.core.source.StandardExploreChannel
import com.luminaread.app.core.source.StandardPrimaryGroup
import com.luminaread.app.core.source.WebArticlePurifier
import com.luminaread.app.core.source.toEntity
import com.luminaread.app.core.source.toRule
import com.luminaread.app.core.source.toSummary
import com.luminaread.app.data.db.AiChatMessageEntity
import com.luminaread.app.data.db.BookAiMemoryEntity
import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.data.db.BookmarkEntity
import com.luminaread.app.data.db.ChapterCacheEntity
import com.luminaread.app.data.db.HighlightEntity
import com.luminaread.app.data.db.SourceSubscriptionEntity
import com.luminaread.app.data.prefs.BookReaderOverrides
import com.luminaread.app.data.prefs.CustomFontEntry
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.ReaderPreferencesState
import com.luminaread.app.ui.theme.FontCatalog
import com.luminaread.app.ui.theme.ReaderThemes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import androidx.compose.ui.graphics.toArgb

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

class BookshelfViewModel(
    private val appContext: Context,
    private val services: AppServices
) : ViewModel() {

    private val bookDao = services.container.database.bookDao()

    private val _selectedFilter = MutableStateFlow(ShelfFilter.ALL)
    private val _selectedGroup = MutableStateFlow<String?>(null)
    private val _selectedSort = MutableStateFlow(ShelfSort.RECENT)
    private val _searchQuery = MutableStateFlow("")
    private val _isGridView = MutableStateFlow(true)
    private val _isImporting = MutableStateFlow(false)
    private val _importStatusText = MutableStateFlow<String?>(null)
    private val _toastMessage = MutableStateFlow<String?>(null)
    private val _lastImportError = MutableStateFlow<Pair<String, String>?>(null)
    private val _refreshProgress = MutableStateFlow(Triple(false, 0, 0))
    private val _isPurifyingWebUrl = MutableStateFlow(false)
    private val chapterCacheDao = services.container.database.chapterCacheDao()
    private val webJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    init {
        viewModelScope.launch {
            val savedSort = runCatching {
                ShelfSort.valueOf(services.container.readerPreferences.getSnapshot().globalConfig.shelfSortMode)
            }.getOrDefault(ShelfSort.RECENT)
            _selectedSort.value = savedSort
        }
    }

    private data class ShelfCriteria(
        val filter: ShelfFilter,
        val group: String?,
        val sort: ShelfSort,
        val query: String,
        val isGridView: Boolean
    )

    private val criteriaFlow = combine(
        _selectedFilter,
        _selectedGroup,
        _selectedSort,
        _searchQuery,
        _isGridView
    ) { filter, group, sort, query, isGrid ->
        ShelfCriteria(filter, group, sort, query, isGrid)
    }

    val uiState: StateFlow<BookshelfUiState> = combine(
        bookDao.observeAll(),
        criteriaFlow,
        combine(_isImporting, _importStatusText, _isPurifyingWebUrl) { imp, txt, pur -> Triple(imp, txt, pur) },
        _refreshProgress,
        combine(_toastMessage, _lastImportError) { t, e -> t to e }
    ) { books, criteria, importTriple, refreshTriple, toastAndErr ->
        val importing = importTriple.first
        val importText = importTriple.second
        val purifyingWeb = importTriple.third
        val hasOnline = books.any {
            it.originType == BookOriginType.ONLINE.name || it.originType == BookOriginType.ONLINE_COMIC.name
        }
        val toast = toastAndErr.first
        val importErr = toastAndErr.second
        val groups = books.map { it.groupName }
            .filter { it.isNotBlank() && it != "默认书架" }
            .distinct()
            .sorted()

        val hero = books.filter { it.lastReadAt > 0L }.maxByOrNull { it.lastReadAt }
            ?: books.firstOrNull()

        val q = criteria.query.trim().lowercase()
        val filtered = books.filter { book ->
            val isComic = book.originType == BookOriginType.LOCAL_COMIC.name ||
                book.originType == BookOriginType.ONLINE_COMIC.name
            val isPureLocal = book.originType == BookOriginType.LOCAL_EPUB.name ||
                book.originType == BookOriginType.LOCAL_TXT.name ||
                book.originType == BookOriginType.LOCAL_COMIC.name
            val isOfflineCachedOnline = (book.originType == BookOriginType.ONLINE.name ||
                book.originType == BookOriginType.ONLINE_COMIC.name) && book.cachedChapterCount > 0
            val matchFilter = when (criteria.filter) {
                ShelfFilter.ALL -> true
                ShelfFilter.LOCAL -> isPureLocal || isOfflineCachedOnline
                ShelfFilter.ONLINE -> book.originType == BookOriginType.ONLINE.name || book.originType == BookOriginType.WEB_ARTICLE.name
                ShelfFilter.COMIC -> isComic
            }
            val matchGroup = criteria.group == null || book.groupName == criteria.group
            val matchQuery = q.isEmpty() ||
                book.title.lowercase().contains(q) ||
                book.author.lowercase().contains(q)
            matchFilter && matchGroup && matchQuery
        }.let { list ->
            val pinnedComparator = compareByDescending<BookEntity> { it.isPinned }
            when (criteria.sort) {
                ShelfSort.RECENT -> list.sortedWith(
                    pinnedComparator.thenByDescending { it.lastReadAt }.thenByDescending { it.addedAt }
                )
                ShelfSort.CUSTOM -> list.sortedWith(
                    pinnedComparator
                        .thenBy { if (it.customOrder > 0) it.customOrder else Int.MAX_VALUE }
                        .thenByDescending { it.lastReadAt }
                        .thenByDescending { it.addedAt }
                )
                ShelfSort.TITLE -> list.sortedWith(
                    pinnedComparator.thenBy { it.title.lowercase() }
                )
                ShelfSort.PROGRESS -> list.sortedWith(
                    pinnedComparator.thenByDescending { it.overallProgress }.thenByDescending { it.lastReadAt }
                )
            }
        }

        BookshelfUiState(
            allBooks = books,
            filteredBooks = filtered,
            recentHeroBook = hero,
            customGroups = groups,
            selectedFilter = criteria.filter,
            selectedGroup = criteria.group,
            selectedSort = criteria.sort,
            searchQuery = criteria.query,
            isGridView = criteria.isGridView,
            isImporting = importing,
            importStatusText = importText,
            toastMessage = toast,
            lastImportErrorTitle = importErr?.first,
            lastImportErrorDetail = importErr?.second,
            isRefreshingUpdates = refreshTriple.first,
            refreshDone = refreshTriple.second,
            refreshTotal = refreshTriple.third,
            hasOnlineBooks = hasOnline,
            isPurifyingWebUrl = purifyingWeb
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = BookshelfUiState()
    )

    fun setFilter(filter: ShelfFilter) {
        _selectedFilter.value = filter
        _selectedGroup.value = null
    }

    fun setGroup(group: String?) {
        _selectedGroup.value = group
        if (group != null) _selectedFilter.value = ShelfFilter.ALL
    }

    fun setSort(sort: ShelfSort) {
        _selectedSort.value = sort
        viewModelScope.launch {
            services.container.readerPreferences.updateGlobalConfig {
                it.copy(shelfSortMode = sort.name)
            }
        }
    }

    fun saveCustomBookOrder(orderedBookIds: List<String>) {
        if (orderedBookIds.isEmpty()) return
        _selectedSort.value = ShelfSort.CUSTOM
        viewModelScope.launch {
            val orderMap = orderedBookIds.mapIndexed { idx, id -> id to (idx + 1) }.toMap()
            withContext(Dispatchers.IO) {
                bookDao.updateCustomOrdersBatch(orderMap)
            }
            services.container.readerPreferences.updateGlobalConfig {
                it.copy(shelfSortMode = ShelfSort.CUSTOM.name)
            }
        }
    }

    fun batchMoveGroup(bookIds: Set<String>, groupName: String) {
        val clean = groupName.trim().ifEmpty { "默认书架" }
        if (bookIds.isEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                bookDao.updateGroupBatch(bookIds.toList(), clean)
            }
            _toastMessage.value = "已将 ${bookIds.size} 本书移至「$clean」"
        }
    }

    fun batchTogglePin(books: List<BookEntity>, pin: Boolean) {
        if (books.isEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                bookDao.setPinnedBatch(books.map { it.bookId }, pin)
            }
            _toastMessage.value = if (pin) "已置顶 ${books.size} 本书" else "已取消置顶 ${books.size} 本书"
        }
    }

    fun batchDeleteBooks(books: List<BookEntity>) {
        if (books.isEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                books.forEach { book ->
                    val syncKey = book.syncKey.ifBlank {
                        com.luminaread.app.core.sync.BookFingerprintMatcher.computeForBook(book)
                    }
                    services.syncEngine.recordDeletionTombstone(
                        com.luminaread.app.core.sync.SyncEntityTypes.BOOK,
                        syncKey
                    )
                    cleanupBookArtifacts(book.bookId)
                    bookDao.deleteById(book.bookId)
                }
            }
            _toastMessage.value = "已移除 ${books.size} 本书"
        }
    }

    fun exportBookToPublicDownloads(book: BookEntity, asTxt: Boolean) {
        viewModelScope.launch {
            _toastMessage.value = "正在导出《${book.title}》..."
            val cfg = services.container.readerPreferences.getSnapshot().effectiveConfig(book.bookId)
            val rules = withContext(Dispatchers.IO) { services.replaceRuleRepository.getEnabledRules() }
            val res = com.luminaread.app.core.source.PublicBookExporter.exportBookToDownloads(
                context = appContext,
                book = book,
                asTxt = asTxt,
                chapterCacheDao = chapterCacheDao,
                epubParser = services.epubParser,
                rules = rules,
                purifyEnabled = cfg.textPurifyEnabled,
                smartTypesetting = cfg.smartTypesettingEnabled,
                preset = cfg.textLayoutPreset
            )
            res.fold(
                onSuccess = { saved -> _toastMessage.value = "已导出至：$saved" },
                onFailure = { err -> _toastMessage.value = "导出失败：${err.message}" }
            )
        }
    }

    private suspend fun cleanupBookArtifacts(bookId: String) {
        services.epubParser.deleteBookFiles(bookId)
        val epubsDir = File(appContext.filesDir, "epubs")
        if (epubsDir.isDirectory) {
            epubsDir.listFiles()?.filter { it.name.contains(bookId) }?.forEach { it.delete() }
        }
        val coversDir = File(appContext.filesDir, "covers")
        if (coversDir.isDirectory) {
            coversDir.listFiles()?.filter { it.name.startsWith("${bookId}_") }?.forEach { it.delete() }
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun toggleViewMode() {
        _isGridView.update { !it }
    }

    fun consumeToast() {
        _toastMessage.value = null
    }

    fun dismissImportError() {
        _lastImportError.value = null
    }

    fun importSingleUri(
        uri: Uri,
        openAfterImport: Boolean = false,
        onOpened: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            _isImporting.value = true
            _importStatusText.value = "正在解析导入书籍..."
            val fileName = queryUriFileName(appContext, uri)
            if (com.luminaread.app.core.comic.ComicArchiveParser.isComicFileName(fileName)) {
                _importStatusText.value = "正在导入漫画压缩包..."
                val comicRes = com.luminaread.app.core.comic.ComicArchiveParser.importComicArchive(
                    appContext, uri, fileName
                )
                comicRes.onSuccess { entity ->
                    withContext(Dispatchers.IO) { bookDao.upsert(entity) }
                    _toastMessage.value = "已导入漫画《${entity.title}》（${entity.chapterCount} 话）"
                    if (openAfterImport) onOpened(entity.bookId)
                }.onFailure { err ->
                    _lastImportError.value = "漫画导入失败" to (err.message ?: "压缩包损坏或不含图片")
                }
                _isImporting.value = false
                _importStatusText.value = null
                return@launch
            }
            val result = withContext(Dispatchers.IO) {
                services.epubParser.importLocalBook(uri.toString(), fileName)
            }
            result.onSuccess { parsed ->
                persistParsedBook(parsed, uri.toString())
                _toastMessage.value = "已导入《${parsed.title}》"
                if (openAfterImport) {
                    onOpened(parsed.bookId)
                }
            }.onFailure { err ->
                runCatching { android.util.Log.e("LuminaImport", "导入失败 file=$fileName uri=$uri", err) }
                val summary = err.message?.takeIf { it.isNotBlank() } ?: "文件格式不支持或已损坏"
                val detail = buildString {
                    appendLine("文件名：${fileName ?: "未知"}")
                    appendLine("URI：$uri")
                    appendLine("错误原因：$summary")
                    appendLine("异常类型：${err::class.java.simpleName}")
                    val trace = err.stackTraceToString().take(800)
                    if (trace.isNotBlank()) {
                        appendLine()
                        append(trace)
                    }
                }
                _toastMessage.value = "导入失败：$summary"
                _lastImportError.value = "导入失败：${fileName ?: "书籍"}" to detail
            }
            _isImporting.value = false
            _importStatusText.value = null
        }
    }

    fun importFolderTree(treeUri: Uri) {
        viewModelScope.launch {
            _isImporting.value = true
            _importStatusText.value = "正在扫描文件夹..."
            val files = withContext(Dispatchers.IO) {
                collectBookUrisFromTree(appContext, treeUri)
            }
            if (files.isEmpty()) {
                _isImporting.value = false
                _importStatusText.value = null
                _toastMessage.value = "文件夹中未找到 EPUB 或 TXT 书籍"
                return@launch
            }
            var successCount = 0
            files.forEachIndexed { idx, (fileUri, fileName) ->
                _importStatusText.value = "正在导入 (${idx + 1}/${files.size})：$fileName"
                val result = withContext(Dispatchers.IO) {
                    services.epubParser.importLocalBook(fileUri.toString(), fileName)
                }
                result.onSuccess { parsed ->
                    persistParsedBook(parsed, fileUri.toString())
                    successCount++
                }
            }
            _isImporting.value = false
            _importStatusText.value = null
            _toastMessage.value = "扫描完成，成功导入 $successCount / ${files.size} 本书籍"
        }
    }

    private suspend fun persistParsedBook(parsed: ParsedBook, sourceUri: String) {
        val existing = bookDao.getById(parsed.bookId)
        val entity = existing?.copy(
            title = parsed.title.ifBlank { existing.title },
            author = parsed.author.ifBlank { existing.author },
            coverPath = parsed.coverPath ?: existing.coverPath,
            rootDir = parsed.rootDir,
            chapterCount = parsed.spine.size,
            totalCharCount = parsed.totalCharCount,
            updatedAt = System.currentTimeMillis()
        ) ?: BookEntity(
            bookId = parsed.bookId,
            title = parsed.title.ifBlank { "未命名书籍" },
            author = parsed.author,
            language = parsed.language,
            description = parsed.description,
            publisher = parsed.publisher,
            isbn = parsed.isbn,
            coverPath = parsed.coverPath,
            rootDir = parsed.rootDir,
            sourceUri = sourceUri,
            originType = parsed.originType.name,
            chapterCount = parsed.spine.size,
            totalCharCount = parsed.totalCharCount,
            addedAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
        bookDao.upsert(entity)
    }

    fun togglePin(book: BookEntity) {
        viewModelScope.launch {
            bookDao.setPinned(book.bookId, !book.isPinned)
            _toastMessage.value = if (!book.isPinned) "已置顶《${book.title}》" else "已取消置顶"
        }
    }

    fun toggleFinished(book: BookEntity) {
        viewModelScope.launch {
            bookDao.setFinished(book.bookId, !book.isFinished)
            _toastMessage.value = if (!book.isFinished) "已标记为读完" else "已标记为在读"
        }
    }

    fun updateBookGroup(book: BookEntity, groupName: String) {
        viewModelScope.launch {
            val trimmed = groupName.trim().ifBlank { "默认书架" }
            bookDao.updateGroup(book.bookId, trimmed)
            _toastMessage.value = "已移至分组「$trimmed」"
        }
    }

    fun importComicFolder(treeUri: Uri) {
        viewModelScope.launch {
            _isImporting.value = true
            _importStatusText.value = "正在扫描漫画图片文件夹..."
            val res = com.luminaread.app.core.comic.ComicArchiveParser.importComicFolder(appContext, treeUri)
            res.onSuccess { entity ->
                withContext(Dispatchers.IO) { bookDao.upsert(entity) }
                _toastMessage.value = "已导入漫画《${entity.title}》（${entity.chapterCount} 话）"
            }.onFailure { err ->
                _lastImportError.value = "漫画文件夹导入失败" to (err.message ?: "未找到可用图片")
            }
            _isImporting.value = false
            _importStatusText.value = null
        }
    }

    fun deleteBook(book: BookEntity) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val syncKey = book.syncKey.ifBlank {
                    com.luminaread.app.core.sync.BookFingerprintMatcher.computeForBook(book)
                }
                services.syncEngine.recordDeletionTombstone(
                    com.luminaread.app.core.sync.SyncEntityTypes.BOOK,
                    syncKey
                )
                cleanupBookArtifacts(book.bookId)
                bookDao.deleteById(book.bookId)
            }
            _toastMessage.value = "已删除《${book.title}》"
        }
    }

    fun replaceBookCover(book: BookEntity, imageUri: Uri) {
        viewModelScope.launch {
            val savedPath = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(appContext.filesDir, "covers").apply { mkdirs() }
                    val dest = File(dir, "${book.bookId}_${System.currentTimeMillis()}.jpg")
                    appContext.contentResolver.openInputStream(imageUri)?.use { input ->
                        dest.outputStream().use { output -> input.copyTo(output) }
                    } ?: return@runCatching null
                    dest.takeIf { it.length() > 100L }?.absolutePath
                }.getOrNull()
            }
            if (savedPath != null) {
                bookDao.update(book.copy(coverPath = savedPath, updatedAt = System.currentTimeMillis()))
                _toastMessage.value = "已更换封面"
            } else {
                _toastMessage.value = "封面更换失败"
            }
        }
    }

    fun resetBookCover(book: BookEntity) {
        viewModelScope.launch {
            bookDao.update(book.copy(coverPath = null, updatedAt = System.currentTimeMillis()))
            _toastMessage.value = "已恢复默认装帧"
        }
    }

    /**
     * 书架在线小说/漫画一键批量刷新追更（4 并发）：
     * 检测到新章节时更新 chapterCount 与 unreadNewChapters 小红点（打开该书自动清零）。
     */
    fun refreshOnlineBooksUpdates() {
        if (_refreshProgress.value.first) return
        viewModelScope.launch {
            val onlineBooks = withContext(Dispatchers.IO) { bookDao.getOnlineBooks() }
            if (onlineBooks.isEmpty()) {
                _toastMessage.value = "书架上暂无在线书籍或漫画"
                return@launch
            }
            _refreshProgress.value = Triple(true, 0, onlineBooks.size)
            val semaphore = kotlinx.coroutines.sync.Semaphore(4)
            val doneCounter = java.util.concurrent.atomic.AtomicInteger(0)
            val updatedBooksCount = java.util.concurrent.atomic.AtomicInteger(0)
            val totalNewChapters = java.util.concurrent.atomic.AtomicInteger(0)
            val now = System.currentTimeMillis()
            withContext(Dispatchers.IO) {
                kotlinx.coroutines.coroutineScope {
                    onlineBooks.map { book ->
                        launch(Dispatchers.IO) {
                            semaphore.acquire()
                            try {
                                val res = services.onlineBookService.checkOnlineBookLatestChapters(book)
                                res.onSuccess { chapters ->
                                    val newCount = chapters.size
                                    val delta = (newCount - book.chapterCount).coerceAtLeast(0)
                                    val totalUnread = book.unreadNewChapters + delta
                                    bookDao.updateOnlineUpdateInfo(
                                        bookId = book.bookId,
                                        chapterCount = maxOf(book.chapterCount, newCount),
                                        unreadNewChapters = totalUnread,
                                        lastCheckedAt = now,
                                        updatedAt = if (delta > 0) now else book.updatedAt
                                    )
                                    if (delta > 0) {
                                        updatedBooksCount.incrementAndGet()
                                        totalNewChapters.addAndGet(delta)
                                        if (book.originType == BookOriginType.ONLINE_COMIC.name) {
                                            val comicChapters = chapters.mapIndexed { idx, ch ->
                                                com.luminaread.app.core.comic.ComicLocalChapter(
                                                    index = idx,
                                                    title = ch.title,
                                                    onlineChapterUrl = ch.url
                                                )
                                            }
                                            com.luminaread.app.core.comic.ComicArchiveParser.saveManifest(
                                                appContext,
                                                com.luminaread.app.core.comic.ComicManifest(
                                                    bookId = book.bookId,
                                                    title = book.title,
                                                    author = book.author,
                                                    coverPath = book.coverPath,
                                                    sourceUrl = book.sourceUrl,
                                                    chapters = comicChapters
                                                )
                                            )
                                        }
                                    }
                                }
                            } finally {
                                semaphore.release()
                                _refreshProgress.value = Triple(true, doneCounter.incrementAndGet(), onlineBooks.size)
                            }
                        }
                    }.forEach { it.join() }
                }
            }
            _refreshProgress.value = Triple(false, onlineBooks.size, onlineBooks.size)
            val booksUpd = updatedBooksCount.get()
            val chUpd = totalNewChapters.get()
            _toastMessage.value = if (booksUpd > 0) {
                "追更完成：$booksUpd 本有更新（共 +$chUpd 章）"
            } else {
                "追更完成：全部 ${onlineBooks.size} 本均已最新"
            }
        }
    }

    /**
     * 零书源纯 HTTP 网址净化阅读：
     * 自动提取文本中首个 URL、净化正文并存为 WEB_ARTICLE 书籍后回调打开阅读器。
     */
    fun openWebArticleUrl(rawInput: String, onReady: (String) -> Unit) {
        if (_isPurifyingWebUrl.value) return
        val cleanUrl = WebArticlePurifier.extractFirstHttpUrl(rawInput)
        if (cleanUrl == null) {
            _toastMessage.value = "未识别到有效的 http/https 链接"
            return
        }
        viewModelScope.launch {
            _isPurifyingWebUrl.value = true
            _toastMessage.value = "正在净化网页正文…"
            val res = withContext(Dispatchers.IO) {
                services.onlineBookService.purifyWebArticle(cleanUrl)
            }
            _isPurifyingWebUrl.value = false
            res.fold(
                onSuccess = { article ->
                    val bookId = withContext(Dispatchers.IO) {
                        saveWebArticleBook(article)
                    }
                    _toastMessage.value = "已净化《${article.title.take(18)}》"
                    onReady(bookId)
                },
                onFailure = { err ->
                    _toastMessage.value = err.message ?: "网页净化失败"
                }
            )
        }
    }

    private suspend fun saveWebArticleBook(article: PurifiedWebArticle): String {
        val digest = java.security.MessageDigest.getInstance("SHA-1")
            .digest(article.url.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(16)
        val bookId = "web_$digest"
        val bookDir = File(appContext.filesDir, "books/$bookId").apply { mkdirs() }
        val metaFile = File(bookDir, "web_chapters.json")
        val existingMeta = runCatching {
            if (metaFile.isFile) webJson.decodeFromString<List<WebArticleChapterMeta>>(metaFile.readText(Charsets.UTF_8))
            else emptyList()
        }.getOrDefault(emptyList())

        val chapters = if (existingMeta.any { it.url == article.url }) {
            existingMeta
        } else {
            val idx = existingMeta.size
            existingMeta + WebArticleChapterMeta(
                index = idx,
                title = article.title,
                url = article.url,
                prevUrl = article.prevUrl,
                nextUrl = article.nextUrl,
                tocUrl = article.tocUrl
            )
        }
        val targetChapter = chapters.first { it.url == article.url }
        metaFile.writeText(webJson.encodeToString(chapters), Charsets.UTF_8)

        val blocks = article.paragraphs.mapIndexed { idx, p ->
            ChapterBlock.Paragraph(text = p, isFirstInSection = idx == 0)
        }
        chapterCacheDao.upsert(
            ChapterCacheEntity(
                bookId = bookId,
                chapterIndex = targetChapter.index,
                title = targetChapter.title,
                blocksJson = webJson.encodeToString(blocks),
                plainText = article.plainText,
                charCount = article.plainText.length
            )
        )
        val now = System.currentTimeMillis()
        bookDao.upsert(
            BookEntity(
                bookId = bookId,
                title = article.title,
                author = article.siteName.ifBlank { "网页阅读" },
                description = "来自网页净化阅读：${article.url}",
                rootDir = bookDir.absolutePath,
                originType = BookOriginType.WEB_ARTICLE.name,
                onlineBookUrl = article.url,
                groupName = "默认书架",
                chapterCount = chapters.size,
                totalCharCount = article.plainText.length.toLong(),
                currentChapterIndex = targetChapter.index,
                addedAt = now,
                lastReadAt = now,
                updatedAt = now
            )
        )
        return bookId
    }

    private fun collectBookUrisFromTree(context: Context, treeUri: Uri): List<Pair<Uri, String>> {
        val results = mutableListOf<Pair<Uri, String>>()
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val queue = ArrayDeque<String>()
        queue.add(rootDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        var visitedDirs = 0
        while (queue.isNotEmpty() && visitedDirs < 64 && results.size < 200) {
            val dirDocId = queue.removeFirst()
            visitedDirs++
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirDocId)
            runCatching {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    while (cursor.moveToNext()) {
                        val docId = if (idCol >= 0) cursor.getString(idCol) ?: continue else continue
                        val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "" else ""
                        val mime = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "" else ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            queue.add(docId)
                        } else {
                            val lower = name.lowercase()
                            if (lower.endsWith(".epub") || lower.endsWith(".txt") || mime == "application/epub+zip") {
                                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                                results.add(docUri to name)
                            }
                        }
                    }
                }
            }
        }
        return results
    }
}

// ========================= 阅读器 ViewModel =========================

enum class SettingsScope {
    GLOBAL,
    BOOK
}

data class ReaderViewport(
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val density: Float = 1f,
    val scaledDensity: Float = 1f,
    val effectiveMarginHorizontalDp: Float = 36f,
    val useDoubleColumn: Boolean = false
)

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

    // 划词 & 离线词典
    val selectionRange: TextSelectionRange? = null,
    val selectionAnchorX: Float = 0f,
    val selectionAnchorY: Float = 0f,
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

class ReaderViewModel(
    private val appContext: Context,
    private val services: AppServices
) : ViewModel() {

    private val bookDao = services.container.database.bookDao()
    private val bookmarkDao = services.container.database.bookmarkDao()
    private val highlightDao = services.container.database.highlightDao()
    private val chapterCacheDao = services.container.database.chapterCacheDao()
    private val bookSourceDao = services.container.database.bookSourceDao()
    private val aiChatDao = services.container.database.aiChatDao()
    private val bookAiMemoryDao = services.container.database.bookAiMemoryDao()
    private val readerPrefs = services.container.readerPreferences
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _uiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    private val chapterCache = linkedMapOf<Int, ChapterContent>()
    private val imageAspectCache = mutableMapOf<String, Float>()
    private var currentViewport = ReaderViewport()
    private var lastPageEnteredAtMs: Long = 0L
    private var lastScrollCountedChapter: Int = -1
    private var lastScrollCountedOffset: Int = 0
    private var lastScrollCountedAtMs: Long = 0L

    private val imageAspectResolver: (String) -> Float = { path ->
        imageAspectCache.getOrPut(path) {
            runCatching {
                val file = File(path).takeIf { it.exists() } ?: services.epubParser.resolveBookImageFile(_uiState.value.bookId, path)
                if (file != null && file.exists()) {
                    val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeFile(file.absolutePath, opts)
                    if (opts.outWidth > 0 && opts.outHeight > 0) {
                        opts.outWidth.toFloat() / opts.outHeight.toFloat()
                    } else 0.75f
                } else 0.75f
            }.getOrDefault(0.75f)
        }
    }
    private var layoutDebounceJob: Job? = null
    private var loadChapterJob: Job? = null
    private var prefetchJob: Job? = null
    private var timerTickerJob: Job? = null
    private var prefsObserveJob: Job? = null
    private var dbObserveJob: Job? = null
    private var searchJob: Job? = null
    private var aiStreamJob: Job? = null
    private var aiObserveJob: Job? = null
    private var aiMemoryObserveJob: Job? = null
    private var aiSummaryJob: Job? = null
    private var aiTopicInitializedForBook: String? = null
    private var lastSavedProgressMs = 0L

    // 稳定阅读记忆点与代次校验：防止改设置、横竖屏旋转、或旧异步任务将页面踢回旧章节
    @Volatile
    private var readingAnchorCharOffset: Int = 0
    @Volatile
    private var chapterLoadGeneration: Long = 0L

    private var activeBookId: String? = null
    private var activeOnlineItem: OnlineBookItem? = null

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
        chapterLoadGeneration++
        loadChapterJob?.cancel()
        layoutDebounceJob?.cancel()
        prefetchJob?.cancel()
        aiStreamJob?.cancel()
        aiObserveJob?.cancel()
        aiMemoryObserveJob?.cancel()
        aiSummaryJob?.cancel()
        aiTopicInitializedForBook = null
        chapterCache.clear()
        imageAspectCache.clear()
        readingAnchorCharOffset = 0
        lastPageEnteredAtMs = System.currentTimeMillis()
        lastScrollCountedChapter = -1
        lastScrollCountedOffset = 0
        lastScrollCountedAtMs = System.currentTimeMillis()
        services.readingTimerController.onBookOpened(bookId)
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
                entity.originType == BookOriginType.ONLINE.name && !entity.onlineBookUrl.isNullOrBlank() -> {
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

        val detailResult = withContext(Dispatchers.IO) {
            services.onlineBookService.getBookDetail(onlineItem)
        }

        detailResult.onSuccess { detail ->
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
                bookId = entity.bookId,
                title = entity.title,
                author = entity.author,
                description = entity.description,
                coverPath = entity.coverPath,
                rootDir = entity.rootDir,
                spine = spine,
                totalCharCount = entity.totalCharCount,
                originType = BookOriginType.ONLINE
            )
            val safeChapter = entity.currentChapterIndex.coerceIn(0, (spine.size - 1).coerceAtLeast(0))
            _uiState.update {
                it.copy(
                    parsedBook = parsed,
                    onlineChapters = detail.chapters,
                    currentChapterIndex = safeChapter,
                    errorMessage = null
                )
            }
            loadChapter(safeChapter, entity.currentCharOffset, isInitial = true)

            // 后台无感续接断更章节 & 自动补充备用源（绝不阻塞当前阅读首帧）
            val currentBookId = entity.bookId
            viewModelScope.launch(Dispatchers.IO) {
                runCatching {
                    services.onlineBookService.discoverAndSaveBackupSources(
                        bookId = currentBookId,
                        title = entity.title,
                        author = entity.author,
                        primarySourceUrl = entity.sourceUrl.orEmpty(),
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
            if (cachedSummaries.isNotEmpty()) {
                val spine = cachedSummaries.map { s ->
                    ChapterMeta(
                        index = s.chapterIndex,
                        id = "ch_${s.chapterIndex}",
                        title = s.title,
                        href = "",
                        filePath = "",
                        charCount = s.charCount
                    )
                }
                val parsed = ParsedBook(
                    bookId = entity.bookId,
                    title = entity.title,
                    author = entity.author,
                    coverPath = entity.coverPath,
                    rootDir = entity.rootDir,
                    spine = spine,
                    originType = BookOriginType.ONLINE
                )
                // 精准对齐真实 chapterIndex，彻底修复局部缓存断网下标越界错章
                val safeChapter = cachedSummaries.firstOrNull { it.chapterIndex == entity.currentChapterIndex }?.chapterIndex
                    ?: cachedSummaries.minByOrNull { kotlin.math.abs(it.chapterIndex - entity.currentChapterIndex) }?.chapterIndex
                    ?: cachedSummaries.first().chapterIndex
                _uiState.update {
                    it.copy(
                        parsedBook = parsed,
                        currentChapterIndex = safeChapter,
                        toastMessage = "网络不可用，已切换为离线缓存章节（共 ${cachedSummaries.size} 章）"
                    )
                }
                loadChapter(safeChapter, entity.currentCharOffset, isInitial = true)
            } else {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "在线目录加载失败：${err.message ?: "请检查书源或网络"}"
                    )
                }
            }
        }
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
                    prev.textLayoutPreset != effective.textLayoutPreset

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
                        scheduleRelayout(readingAnchorCharOffset, debounceMs = 60L)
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
                bookDao.observeRecent(20).collect { list ->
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
        }
        aiObserveJob?.cancel()
        aiObserveJob = viewModelScope.launch {
            aiChatDao.observeForBook(bookId).collect { list ->
                _uiState.update { cur ->
                    val nextTopic = if (aiTopicInitializedForBook != bookId) {
                        aiTopicInitializedForBook = bookId
                        list.maxOfOrNull { it.topicId } ?: 1L
                    } else {
                        cur.aiCurrentTopicId
                    }
                    cur.copy(
                        aiMessages = list,
                        aiCurrentTopicId = nextTopic
                    )
                }
            }
        }
        aiMemoryObserveJob?.cancel()
        aiMemoryObserveJob = viewModelScope.launch {
            bookAiMemoryDao.observeForBook(bookId)
                .flowOn(Dispatchers.IO)
                .conflate()
                .collect { memories ->
                    _uiState.update { it.copy(aiBookMemories = memories) }
                }
        }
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
        isInitial: Boolean = false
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
            val clampedOffset = targetCharOffset.coerceIn(0, content.charCount.coerceAtLeast(0))
            readingAnchorCharOffset = clampedOffset
            _uiState.update { state ->
                val updatedScroll = if (state.loadedScrollChapters.any { it.chapterIndex == content.chapterIndex }) {
                    state.loadedScrollChapters
                } else {
                    (state.loadedScrollChapters + content).sortedBy { it.chapterIndex }.takeLast(6)
                }
                state.copy(
                    currentChapterIndex = safeIdx,
                    currentCharOffset = clampedOffset,
                    currentChapterContent = content,
                    loadedScrollChapters = updatedScroll,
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
        if (nextIdx > parsed.spine.lastIndex) return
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
            while (chapterCache.size > 5) {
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

    fun jumpToPageForCharOffset(charOffset: Int) {
        val state = _uiState.value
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
        }
    }

    fun buildLayoutSpec(): LayoutSpec {
        val state = _uiState.value
        return buildLayoutSpecFromConfig(state.effectiveConfig, state.prefsState.customFonts)
    }

    private fun buildLayoutSpecFromConfig(
        baseConfig: ReaderConfig,
        customFonts: List<CustomFontEntry>
    ): LayoutSpec {
        val adjustedConfig = baseConfig.copy(
            marginHorizontalDp = currentViewport.effectiveMarginHorizontalDp
        )
        val palette = ReaderThemes.resolve(adjustedConfig)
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
        val targetChapter = (clamped * parsed.spine.lastIndex).toInt().coerceIn(0, parsed.spine.lastIndex)
        if (targetChapter != _uiState.value.currentChapterIndex) {
            loadChapter(targetChapter, targetCharOffset = 0)
        } else {
            val pages = _uiState.value.pages
            if (pages.isNotEmpty()) {
                val chapterFrac = (clamped * parsed.spine.size) - targetChapter
                val targetPage = (chapterFrac * pages.lastIndex).toInt().coerceIn(0, pages.lastIndex)
                val p = pages[targetPage]
                readingAnchorCharOffset = p.startCharOffset
                _uiState.update {
                    it.copy(
                        currentPageIndex = targetPage,
                        currentCharOffset = p.startCharOffset,
                        overallProgress = clamped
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
        val chLen = state.loadedScrollChapters.firstOrNull { it.chapterIndex == chapterIndex }?.charCount ?: 1
        val progress = computeOverallProgress(chapterIndex, charOffset, chLen)
        _uiState.update {
            it.copy(
                currentChapterIndex = chapterIndex,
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
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                bookDao.updateProgress(
                    bookId = state.bookId,
                    chapterIndex = state.currentChapterIndex,
                    charOffset = state.currentCharOffset,
                    overallProgress = state.overallProgress,
                    readAt = now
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

    fun toggleDarkQuickly() {
        val state = _uiState.value
        val current = state.effectiveConfig
        val isDark = ReaderThemes.resolve(current).isDark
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
                    global.copy(
                        lastDarkThemeId = current.themeId,
                        lastDarkCustomBgHex = current.customBgColorHex,
                        lastDarkCustomTextHex = current.customTextColorHex,
                        lastDarkCustomAccentHex = current.customAccentColorHex,
                        themeId = targetThemeId,
                        customBgColorHex = targetBgHex,
                        customTextColorHex = targetTextHex,
                        customAccentColorHex = targetAccentHex
                    )
                } else {
                    global.copy(
                        lastLightThemeId = current.themeId,
                        lastLightCustomBgHex = current.customBgColorHex,
                        lastLightCustomTextHex = current.customTextColorHex,
                        lastLightCustomAccentHex = current.customAccentColorHex,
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
                bookmarkDao.deleteById(existing.id)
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
        note: String = ""
    ) {
        val state = _uiState.value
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
                    colorHex = colorHex
                )
            )
            _uiState.update { it.copy(toastMessage = if (note.isNotBlank()) "已保存批注" else "已添加高亮") }
        }
    }

    fun deleteHighlight(id: Long) {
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
        val spec = buildLayoutSpec()
        val hit = services.pageLayoutEngine.hitTestWord(page, x, y, spec) ?: return
        _uiState.update {
            it.copy(
                selectionRange = hit,
                selectionAnchorX = x,
                selectionAnchorY = y,
                showDictPopup = false,
                dictResult = null,
                dictError = null
            )
        }
    }

    fun selectTextManually(range: TextSelectionRange, anchorX: Float, anchorY: Float) {
        onUserInteraction()
        _uiState.update {
            it.copy(
                selectionRange = range,
                selectionAnchorX = anchorX,
                selectionAnchorY = anchorY,
                showDictPopup = false,
                dictResult = null,
                dictError = null
            )
        }
    }

    fun updateSelectionOffsets(startOffset: Int, endOffset: Int, anchorX: Float, anchorY: Float) {
        onUserInteraction()
        val ch = _uiState.value.currentChapterContent ?: return
        val range = PageLayoutEngine.buildSelectionRange(ch.chapterIndex, ch.plainText, startOffset, endOffset) ?: return
        _uiState.update {
            it.copy(
                selectionRange = range,
                selectionAnchorX = anchorX,
                selectionAnchorY = anchorY,
                showDictPopup = false,
                dictResult = null,
                dictError = null
            )
        }
    }

    fun expandSelectionToSentence() {
        val ch = _uiState.value.currentChapterContent ?: return
        val sel = _uiState.value.selectionRange ?: return
        val (s, e) = PageLayoutEngine.expandToSentenceRange(ch.plainText, sel.startOffset, sel.endOffset)
        val range = PageLayoutEngine.buildSelectionRange(ch.chapterIndex, ch.plainText, s, e) ?: return
        _uiState.update { it.copy(selectionRange = range, showDictPopup = false) }
    }

    fun expandSelectionToParagraph() {
        val ch = _uiState.value.currentChapterContent ?: return
        val sel = _uiState.value.selectionRange ?: return
        val (s, e) = PageLayoutEngine.expandToParagraphRange(ch.plainText, sel.startOffset, sel.endOffset)
        val range = PageLayoutEngine.buildSelectionRange(ch.chapterIndex, ch.plainText, s, e) ?: return
        _uiState.update { it.copy(selectionRange = range, showDictPopup = false) }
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
                showDictPopup = false,
                dictResult = null,
                dictError = null,
                isLookingUpDict = false
            )
        }
    }

    /**
     * 在线小说一键换源：拉取新源目录 → 智能按章节名/章节号对齐 → 清理旧缓存并无缝加载目标章。
     */
    suspend fun switchOnlineSource(candidate: OnlineBookItem): Result<String> {
        val entity = _uiState.value.bookEntity ?: return Result.failure(IllegalStateException("当前书籍未就绪"))
        val curChTitle = _uiState.value.currentChapterContent?.title.orEmpty()
        val curChIdx = _uiState.value.currentChapterIndex
        return runCatching {
            val detail = withContext(Dispatchers.IO) {
                services.onlineBookService.getBookDetail(candidate).getOrThrow()
            }
            if (detail.chapters.isEmpty()) error("新书源目录为空")
            val targetIdx = OnlineBookService.matchChapterIndex(curChTitle, curChIdx, detail.chapters)
            val updatedEntity = entity.copy(
                sourceUrl = candidate.sourceUrl,
                onlineBookUrl = candidate.bookUrl,
                chapterCount = detail.chapters.size,
                currentChapterIndex = targetIdx,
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
                spine = newSpine,
                toc = newToc
            ) ?: com.luminaread.app.core.model.ParsedBook(
                bookId = entity.bookId,
                title = entity.title,
                author = entity.author,
                coverPath = entity.coverPath,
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
                    toastMessage = "已切换至「${candidate.sourceName}」，对齐至第 ${targetIdx + 1} 章"
                )
            }
            loadChapter(targetIdx, 0)
            "已切换至「${candidate.sourceName}」"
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

    fun setAiPendingQuote(range: TextSelectionRange?) {
        _uiState.update { it.copy(aiPendingQuote = range, aiError = null) }
        refreshAiContextEstimate()
    }

    fun clearAiPendingQuote() {
        _uiState.update { it.copy(aiPendingQuote = null) }
        refreshAiContextEstimate()
    }

    fun setAiContextScope(scope: AiContextScope) {
        _uiState.update { it.copy(aiContextScope = scope) }
        refreshAiContextEstimate()
    }

    fun toggleAiAllowSpoilerTools() {
        val next = !_uiState.value.aiAllowSpoilerTools
        _uiState.update {
            it.copy(
                aiAllowSpoilerTools = next,
                toastMessage = if (next) {
                    "已解锁全书检索（允许 AI 查阅未读章节）"
                } else {
                    "已恢复严格防剧透（仅检索到当前已读进度）"
                }
            )
        }
    }

    fun clearAiError() {
        _uiState.update { it.copy(aiError = null) }
    }

    fun refreshAiContextEstimate() {
        val state = _uiState.value
        val ch = state.currentChapterContent
        val pageTextLen = currentPage?.let { extractPagePlainText(it).length } ?: 0
        val readLen = (state.currentCharOffset + pageTextLen)
            .coerceIn(0, ch?.plainText?.length ?: 0)
            .let { if (it > 0) it else ch?.plainText?.length ?: 0 }
        val cfg = state.effectiveConfig
        val historyChars = state.aiMessages
            .filter { it.topicId == state.aiCurrentTopicId }
            .takeLast(cfg.aiMaxHistoryTurns.coerceIn(1, 16) * 2)
            .sumOf { it.content.length }
        val estimate = AiContextBuilder.estimatePromptChars(
            scope = state.aiContextScope,
            currentPageLen = pageTextLen,
            currentChapterReadLen = readLen,
            pendingQuoteLen = state.aiPendingQuote?.selectedText?.length ?: 0,
            historyChars = historyChars
        )
        _uiState.update { it.copy(aiEstimatedContextChars = estimate) }
    }

    fun startNewAiTopic() {
        stopAiStreaming()
        val state = _uiState.value
        val nextTopic = (state.aiMessages.maxOfOrNull { it.topicId } ?: state.aiCurrentTopicId) + 1L
        _uiState.update {
            it.copy(
                aiCurrentTopicId = nextTopic,
                aiError = null,
                aiLastRecallCount = 0,
                toastMessage = "已开启新话题，不再携带旧对话上下文"
            )
        }
        refreshAiContextEstimate()
    }

    fun stopAiStreaming() {
        val activeJob = aiStreamJob
        aiStreamJob = null
        val partialContent = _uiState.value.aiStreamingContent
        val partialReasoning = _uiState.value.aiStreamingReasoning
        val partialTraces = _uiState.value.aiStreamingToolTraces
        val state = _uiState.value
        activeJob?.cancel()
        if (state.aiIsStreaming && partialContent.isNotBlank()) {
            val activeProfile = AiProfileCodec.resolveActiveProfile(
                AiProfileCodec.decodeProfiles(state.effectiveConfig.aiProfilesJson),
                state.effectiveConfig.aiActiveProfileId
            )
            viewModelScope.launch(Dispatchers.IO) {
                aiChatDao.insert(
                    AiChatMessageEntity(
                        bookId = state.bookId,
                        topicId = state.aiCurrentTopicId,
                        role = "assistant",
                        content = partialContent.trim(),
                        reasoning = partialReasoning.trim(),
                        chapterIndex = state.currentChapterIndex,
                        chapterTitle = state.currentChapterContent?.title.orEmpty(),
                        charOffset = state.currentCharOffset,
                        modelLabel = activeProfile?.model.orEmpty(),
                        toolTraceJson = AiToolTraceCodec.encode(partialTraces)
                    )
                )
            }
        }
        _uiState.update {
            it.copy(
                aiIsStreaming = false,
                aiStreamingContent = "",
                aiStreamingReasoning = "",
                aiStreamingPhase = "",
                aiStreamingToolTraces = emptyList()
            )
        }
    }

    fun sendAiMessage(userInput: String, quickAction: AiQuickAction? = null) {
        val trimmedInput = userInput.trim().ifBlank { quickAction?.promptTemplate.orEmpty() }
        if (trimmedInput.isEmpty()) return

        val state = _uiState.value
        if (state.aiIsStreaming) return

        val cfg = state.effectiveConfig
        val profiles = AiProfileCodec.decodeProfiles(cfg.aiProfilesJson)
        val profile = AiProfileCodec.resolveActiveProfile(profiles, cfg.aiActiveProfileId)
        if (profile == null) {
            _uiState.update { it.copy(aiError = "尚未配置 AI 模型与 API Key，请点击右上角「配置」添加") }
            return
        }
        if (profile.baseUrl.isBlank() || profile.model.isBlank()) {
            _uiState.update { it.copy(aiError = "当前方案缺少 Base URL 或模型名称，请检查配置") }
            return
        }
        if (profile.apiKey.isBlank() && !AiProfileCodec.isLocalEndpoint(profile.baseUrl)) {
            _uiState.update { it.copy(aiError = "当前方案未填写 API Key，请先在配置中补全") }
            return
        }

        val quoteRange = state.aiPendingQuote
        val quoteText = quoteRange?.selectedText.orEmpty().trim()
        val bookId = state.bookId
        val topicId = state.aiCurrentTopicId
        val chIndex = state.currentChapterIndex
        val chContent = state.currentChapterContent
        val chTitle = chContent?.title ?: "第 ${chIndex + 1} 章"
        val charOffset = quoteRange?.startOffset ?: state.currentCharOffset
        val scope = state.aiContextScope
        val allowSpoiler = state.aiAllowSpoilerTools
        val persona = AiProfileCodec.parsePersona(cfg.aiPersona)
        val pageText = currentPage?.let { extractPagePlainText(it) }.orEmpty()
        val isOnlineOrWeb = state.bookEntity?.originType == BookOriginType.ONLINE.name ||
            state.bookEntity?.originType == BookOriginType.WEB_ARTICLE.name
        val useAgentTools = scope == AiContextScope.AGENT_BOOK

        _uiState.update {
            it.copy(
                aiPendingQuote = null,
                aiError = null,
                aiIsStreaming = true,
                aiStreamingContent = "",
                aiStreamingReasoning = "",
                aiStreamingPhase = if (useAgentTools) "分析问题并准备检索…" else "",
                aiStreamingToolTraces = emptyList()
            )
        }

        aiStreamJob = viewModelScope.launch {
            val contentBuf = StringBuilder()
            val reasoningBuf = StringBuilder()
            val collectedTraces = mutableListOf<AiToolTraceItem>()
            var lastUiEmitMs = 0L
            try {
                // 1. Snapshot prior history before inserting the new user message
                val priorHistory = withContext(Dispatchers.IO) {
                    aiChatDao.getForTopic(bookId, topicId).map { msg ->
                        AiRequestMessage(
                            role = if (msg.role == "assistant") "assistant" else "user",
                            content = if (msg.role == "user" && msg.quoteText.isNotBlank()) {
                                "我选中了这段原文：\n「${msg.quoteText.take(600)}」\n\n我的问题：${msg.content}"
                            } else {
                                msg.content
                            }
                        )
                    }
                }

                // 2. Persist user message immediately so the UI shows it right away
                withContext(Dispatchers.IO) {
                    aiChatDao.insert(
                        AiChatMessageEntity(
                            bookId = bookId,
                            topicId = topicId,
                            role = "user",
                            content = trimmedInput,
                            quoteText = quoteText,
                            chapterIndex = chIndex,
                            chapterTitle = chTitle,
                            charOffset = charOffset,
                            modelLabel = profile.name.ifBlank { profile.model }
                        )
                    )
                }

                // 3. Build context + book memory digest + toolbox data source
                val chText = chContent?.plainText.orEmpty()
                val readEndOffset = (charOffset + pageText.length).coerceIn(0, chText.length)
                    .let { if (it > 0) it else chText.length }

                val dataSource = createAiBookDataSource(
                    state = state,
                    readEndOffset = readEndOffset,
                    allowSpoiler = allowSpoiler
                )
                val cachedCount = withContext(Dispatchers.IO) { dataSource.getCachedChapterIndices().size }
                val memoryDigest = withContext(Dispatchers.IO) {
                    buildBookMemoryDigest(
                        memories = bookAiMemoryDao.getForBook(bookId),
                        maxChapterIndex = chIndex,
                        allowSpoiler = allowSpoiler,
                        maxChars = if (useAgentTools) 1400 else 800
                    )
                }

                val scopedContext = withContext(Dispatchers.IO) {
                    if (quoteRange != null && chText.isNotBlank()) {
                        AiContextBuilder.buildSelectionSnippet(
                            chapterText = chText,
                            startOffset = quoteRange.startOffset,
                            endOffset = quoteRange.endOffset
                        )
                    } else {
                        val prevChapters = if (scope == AiContextScope.RECENT_3_CHAPTERS && chIndex > 0) {
                            buildList {
                                val fromIdx = (chIndex - 2).coerceAtLeast(0)
                                for (idx in fromIdx until chIndex) {
                                    val prevCh = fetchChapterContent(idx)
                                    if (prevCh != null && prevCh.plainText.isNotBlank()) {
                                        add(prevCh.title to prevCh.plainText)
                                    }
                                }
                            }
                        } else {
                            emptyList()
                        }
                        AiContextBuilder.buildScopedReadingContext(
                            scope = scope,
                            currentPageText = pageText,
                            currentChapterText = chText,
                            readEndOffset = readEndOffset,
                            previousChapters = prevChapters
                        )
                    }
                }

                val recalls = withContext(Dispatchers.IO) {
                    if (!useAgentTools && cfg.aiLocalRecallEnabled) {
                        val keywords = AiContextBuilder.extractRecallKeywords(trimmedInput, quoteText)
                        searchLocalRecallSnippets(
                            bookId = bookId,
                            isOnline = isOnlineOrWeb,
                            keywords = keywords,
                            maxChapterIndex = chIndex
                        )
                    } else {
                        emptyList()
                    }
                }

                fun buildInitialRequest(useFallbackProtocol: Boolean) = AiContextBuilder.buildChatMessages(
                    bookTitle = state.bookEntity?.title.orEmpty(),
                    author = state.bookEntity?.author.orEmpty(),
                    chapterTitle = chTitle,
                    persona = persona,
                    customSystemPrompt = cfg.aiCustomSystemPrompt,
                    scopedContext = scopedContext,
                    quoteText = quoteText,
                    historyMessages = priorHistory,
                    maxHistoryTurns = cfg.aiMaxHistoryTurns,
                    userQuestion = trimmedInput,
                    recallSnippets = recalls,
                    bookMemoryDigest = memoryDigest,
                    agentToolInstruction = if (useAgentTools) {
                        AiBookToolbox.buildAgentToolInstruction(
                            allowSpoiler = allowSpoiler,
                            currentChapterNumber = chIndex + 1,
                            totalChapters = dataSource.totalChapters.coerceAtLeast(chIndex + 1),
                            cachedCount = cachedCount,
                            isOnlineBook = isOnlineOrWeb,
                            usePromptFallbackProtocol = useFallbackProtocol
                        )
                    } else {
                        ""
                    }
                )

                val initialBuilt = buildInitialRequest(useFallbackProtocol = false)
                _uiState.update {
                    it.copy(
                        aiLastRecallCount = initialBuilt.recallCount,
                        aiEstimatedContextChars = initialBuilt.estimatedContextChars
                    )
                }

                // 4. Execute either single-shot streaming or multi-round Agentic Tool Loop
                if (!useAgentTools) {
                    services.aiClient.streamChat(profile, initialBuilt.messages).collect { delta ->
                        if (delta.reasoningDelta.isNotEmpty()) reasoningBuf.append(delta.reasoningDelta)
                        if (delta.contentDelta.isNotEmpty()) contentBuf.append(delta.contentDelta)
                        val now = System.currentTimeMillis()
                        if (now - lastUiEmitMs >= 40L) {
                            lastUiEmitMs = now
                            _uiState.update {
                                it.copy(
                                    aiStreamingContent = contentBuf.toString(),
                                    aiStreamingReasoning = reasoningBuf.toString()
                                )
                            }
                        }
                    }
                } else {
                    val toolbox = AiBookToolbox(dataSource)
                    val openAiTools = AiBookToolbox.buildOpenAiToolsJson()
                    var useFallbackProtocol = false
                    val conversation = initialBuilt.messages.toMutableList()

                    var round = 0
                    while (round < AiBookToolbox.MAX_AGENT_ROUNDS) {
                        round++
                        val roundContent = StringBuilder()
                        val roundReasoning = StringBuilder()
                        val toolAcc = AiToolCallAccumulator()

                        _uiState.update {
                            it.copy(
                                aiStreamingPhase = if (round == 1) "思考是否需要检索前文…" else "整理检索结果中…"
                            )
                        }

                        var needFallbackRetry = false
                        try {
                            services.aiClient.streamChat(
                                profile = profile,
                                messages = conversation,
                                tools = if (useFallbackProtocol) null else openAiTools
                            ).collect { delta ->
                                if (delta.reasoningDelta.isNotEmpty()) {
                                    roundReasoning.append(delta.reasoningDelta)
                                    reasoningBuf.append(delta.reasoningDelta)
                                }
                                if (delta.toolCallDeltas.isNotEmpty()) {
                                    toolAcc.append(delta.toolCallDeltas)
                                }
                                if (delta.contentDelta.isNotEmpty()) {
                                    roundContent.append(delta.contentDelta)
                                }
                                val now = System.currentTimeMillis()
                                if (now - lastUiEmitMs >= 40L) {
                                    lastUiEmitMs = now
                                    val rawRound = roundContent.toString()
                                    val hideTag = useFallbackProtocol && rawRound.contains("<tool_call", ignoreCase = true)
                                    val visibleContent = when {
                                        toolAcc.hasToolCalls() -> ""
                                        hideTag -> rawRound.substringBefore("<tool_call").trim()
                                        else -> rawRound
                                    }
                                    val livePhase = when {
                                        toolAcc.hasToolCalls() || hideTag -> "准备调用全书检索工具…"
                                        visibleContent.isNotEmpty() -> ""
                                        else -> _uiState.value.aiStreamingPhase
                                    }
                                    _uiState.update {
                                        it.copy(
                                            aiStreamingContent = visibleContent,
                                            aiStreamingReasoning = reasoningBuf.toString(),
                                            aiStreamingPhase = livePhase
                                        )
                                    }
                                }
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (t: Throwable) {
                            if (!useFallbackProtocol && round == 1 &&
                                OpenAiCompatibleClient.isUnsupportedToolsError(t.message.orEmpty())
                            ) {
                                useFallbackProtocol = true
                                needFallbackRetry = true
                                conversation.clear()
                                conversation.addAll(buildInitialRequest(useFallbackProtocol = true).messages)
                                collectedTraces.add(
                                    AiToolTraceItem(
                                        toolName = "protocol_fallback",
                                        summary = "模型不支持原生工具，已自动切换兼容检索协议"
                                    )
                                )
                                _uiState.update {
                                    it.copy(
                                        aiStreamingToolTraces = collectedTraces.toList(),
                                        aiStreamingPhase = "切换兼容检索模式重试…"
                                    )
                                }
                            } else {
                                throw t
                            }
                        }

                        if (needFallbackRetry) {
                            round--
                            continue
                        }

                        val rawText = roundContent.toString()
                        val calls = if (!useFallbackProtocol) {
                            toolAcc.buildCalls()
                        } else {
                            AiBookToolbox.parsePromptFallbackToolCalls(rawText)
                        }

                        if (calls.isEmpty()) {
                            contentBuf.clear()
                            contentBuf.append(
                                if (useFallbackProtocol) AiBookToolbox.stripFallbackToolCallTags(rawText) else rawText
                            )
                            break
                        }

                        // Record assistant tool-call turn and execute each requested local tool
                        if (!useFallbackProtocol) {
                            conversation.add(
                                AiRequestMessage(
                                    role = "assistant",
                                    content = rawText.trim(),
                                    toolCalls = calls
                                )
                            )
                        } else {
                            conversation.add(AiRequestMessage(role = "assistant", content = rawText.trim()))
                        }

                        val fallbackResultPack = StringBuilder()
                        for (call in calls) {
                            _uiState.update {
                                it.copy(
                                    aiStreamingContent = "",
                                    aiStreamingPhase = "正在${AiBookToolbox.displayToolName(call.name)}…"
                                )
                            }
                            val res = withContext(Dispatchers.IO) { toolbox.execute(call) }
                            collectedTraces.add(res.trace)
                            _uiState.update {
                                it.copy(aiStreamingToolTraces = collectedTraces.toList())
                            }
                            if (!useFallbackProtocol) {
                                conversation.add(
                                    AiRequestMessage(
                                        role = "tool",
                                        content = res.outputText,
                                        toolCallId = call.id,
                                        toolName = call.name
                                    )
                                )
                            } else {
                                fallbackResultPack.append("<tool_result name=\"").append(call.name).append("\">\n")
                                    .append(res.outputText).append("\n</tool_result>\n\n")
                            }
                        }
                        if (useFallbackProtocol) {
                            conversation.add(
                                AiRequestMessage(
                                    role = "user",
                                    content = fallbackResultPack.toString().trim() +
                                        "\n\n请基于以上工具检索结果回答我刚才的问题；如信息仍不足可继续输出 <tool_call>。"
                                )
                            )
                        }

                        // Safety cap reached: force one final answer without tools
                        if (round >= AiBookToolbox.MAX_AGENT_ROUNDS) {
                            _uiState.update { it.copy(aiStreamingPhase = "检索轮次已达上限，正在汇总回答…") }
                            conversation.add(
                                AiRequestMessage(
                                    role = "user",
                                    content = "检索步骤已达到上限，请直接根据目前查到的全部资料给我清晰回答。"
                                )
                            )
                            val finalBuf = StringBuilder()
                            services.aiClient.streamChat(profile, conversation, tools = null).collect { delta ->
                                if (delta.reasoningDelta.isNotEmpty()) reasoningBuf.append(delta.reasoningDelta)
                                if (delta.contentDelta.isNotEmpty()) finalBuf.append(delta.contentDelta)
                                val now = System.currentTimeMillis()
                                if (now - lastUiEmitMs >= 40L) {
                                    lastUiEmitMs = now
                                    _uiState.update {
                                        it.copy(
                                            aiStreamingContent = finalBuf.toString(),
                                            aiStreamingReasoning = reasoningBuf.toString(),
                                            aiStreamingPhase = ""
                                        )
                                    }
                                }
                            }
                            contentBuf.clear()
                            contentBuf.append(finalBuf.toString())
                        }
                    }
                }

                val finalContent = contentBuf.toString().trim()
                val finalReasoning = reasoningBuf.toString().trim()
                val traceJson = AiToolTraceCodec.encode(collectedTraces)
                if (finalContent.isNotEmpty() || finalReasoning.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        aiChatDao.insert(
                            AiChatMessageEntity(
                                bookId = bookId,
                                topicId = topicId,
                                role = "assistant",
                                content = finalContent.ifEmpty { "（模型未返回正文，可展开思考过程查看）" },
                                reasoning = finalReasoning,
                                quoteText = quoteText,
                                chapterIndex = chIndex,
                                chapterTitle = chTitle,
                                charOffset = charOffset,
                                modelLabel = profile.model,
                                toolTraceJson = traceJson
                            )
                        )
                    }
                } else {
                    _uiState.update { it.copy(aiError = "模型返回为空，请检查模型名或重试") }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val partial = contentBuf.toString().trim()
                if (partial.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        aiChatDao.insert(
                            AiChatMessageEntity(
                                bookId = bookId,
                                topicId = topicId,
                                role = "assistant",
                                content = partial,
                                reasoning = reasoningBuf.toString().trim(),
                                quoteText = quoteText,
                                chapterIndex = chIndex,
                                chapterTitle = chTitle,
                                charOffset = charOffset,
                                modelLabel = profile.model,
                                toolTraceJson = AiToolTraceCodec.encode(collectedTraces)
                            )
                        )
                    }
                }
                _uiState.update {
                    it.copy(aiError = "AI 回复中断：${t.message ?: "网络异常"}")
                }
            } finally {
                _uiState.update {
                    it.copy(
                        aiIsStreaming = false,
                        aiStreamingContent = "",
                        aiStreamingReasoning = "",
                        aiStreamingPhase = "",
                        aiStreamingToolTraces = emptyList()
                    )
                }
            }
        }
    }

    private fun createAiBookDataSource(
        state: ReaderUiState,
        readEndOffset: Int,
        allowSpoiler: Boolean
    ): AiBookDataSource {
        val bookId = state.bookId
        val entity = state.bookEntity
        val isOnlineOrWeb = entity?.originType == BookOriginType.ONLINE.name ||
            entity?.originType == BookOriginType.WEB_ARTICLE.name
        val total = maxOf(
            state.onlineChapters.size,
            state.parsedBook?.spine?.size ?: 0,
            entity?.chapterCount ?: 0,
            state.currentChapterIndex + 1
        )
        return object : AiBookDataSource {
            override val bookId: String = bookId
            override val bookTitle: String = entity?.title.orEmpty()
            override val author: String = entity?.author.orEmpty()
            override val totalChapters: Int = total
            override val currentChapterIndex: Int = state.currentChapterIndex
            override val currentReadOffset: Int = readEndOffset
            override val isOnlineBook: Boolean = isOnlineOrWeb
            override val allowSpoiler: Boolean = allowSpoiler

            override suspend fun getChapterTitles(): List<Pair<Int, String>> {
                if (state.onlineChapters.isNotEmpty()) {
                    return state.onlineChapters.map { it.index to it.title }
                }
                val spine = state.parsedBook?.spine
                if (!spine.isNullOrEmpty()) {
                    return spine.map { it.index to it.title }
                }
                return chapterCacheDao.getCachedSummaries(bookId).map { it.chapterIndex to it.title }
            }

            override suspend fun getCachedChapterIndices(): Set<Int> {
                return if (!isOnlineOrWeb) {
                    (0 until total).toSet()
                } else {
                    chapterCacheDao.getCachedIndices(bookId).toSet()
                }
            }

            override suspend fun readChapterPlainText(chapterIndex: Int): String? {
                if (chapterIndex == state.currentChapterIndex && !state.currentChapterContent?.plainText.isNullOrBlank()) {
                    return state.currentChapterContent?.plainText
                }
                chapterCache[chapterIndex]?.plainText?.takeIf { it.isNotBlank() }?.let { return it }
                return if (isOnlineOrWeb) {
                    // 仅读本地 Room 离线缓存，绝不阻塞去外网抓取
                    chapterCacheDao.getChapter(bookId, chapterIndex)?.plainText?.takeIf { it.isNotBlank() }
                } else {
                    services.epubParser.parseChapter(bookId, chapterIndex).getOrNull()?.plainText?.takeIf { it.isNotBlank() }
                }
            }

            override suspend fun searchCachedChapters(
                query: String,
                fromChapter: Int,
                toChapter: Int,
                maxHits: Int
            ): List<InBookSearchHit> {
                val trimmed = query.trim()
                if (trimmed.isEmpty() || maxHits <= 0) return emptyList()
                val hits = mutableListOf<InBookSearchHit>()
                if (isOnlineOrWeb) {
                    val likePattern = "%" + escapeSqlLike(trimmed) + "%"
                    val slices = chapterCacheDao.searchTextSlices(
                        bookId = bookId,
                        fromChapter = fromChapter,
                        toChapter = toChapter,
                        likePattern = likePattern,
                        limit = (maxHits * 2).coerceAtMost(40)
                    )
                    for (slice in slices) {
                        if (hits.size >= maxHits) break
                        extractHitsFromChapterText(
                            chapterIndex = slice.chapterIndex,
                            chapterTitle = slice.title,
                            text = slice.plainText,
                            query = trimmed,
                            maxPerChapter = 2,
                            remainingBudget = maxHits - hits.size,
                            out = hits
                        )
                    }
                } else {
                    val spine = state.parsedBook?.spine.orEmpty()
                    for (meta in spine) {
                        if (hits.size >= maxHits) break
                        if (meta.index !in fromChapter..toChapter) continue
                        val text = readChapterPlainText(meta.index) ?: continue
                        extractHitsFromChapterText(
                            chapterIndex = meta.index,
                            chapterTitle = meta.title,
                            text = text,
                            query = trimmed,
                            maxPerChapter = 2,
                            remainingBudget = maxHits - hits.size,
                            out = hits
                        )
                    }
                }
                return hits
            }

            override suspend fun getUserHighlights(): List<HighlightEntity> =
                highlightDao.getForBook(bookId)

            override suspend fun getUserBookmarks(): List<BookmarkEntity> =
                bookmarkDao.getForBook(bookId)

            override suspend fun getMemories(): List<BookAiMemoryEntity> =
                bookAiMemoryDao.getForBook(bookId)

            override suspend fun upsertMemory(
                kind: String,
                title: String,
                fromChapter: Int,
                toChapter: Int,
                content: String
            ) {
                val normKind = BookMemoryKind.normalize(kind)
                val existing = if (normKind == BookMemoryKind.ARCHIVE) {
                    bookAiMemoryDao.getByKind(bookId, BookMemoryKind.ARCHIVE).firstOrNull()
                } else {
                    bookAiMemoryDao.findByKindAndTitle(bookId, normKind, title)
                }
                bookAiMemoryDao.upsert(
                    BookAiMemoryEntity(
                        id = existing?.id ?: 0L,
                        bookId = bookId,
                        kind = normKind,
                        title = if (normKind == BookMemoryKind.ARCHIVE) "全书核心档案" else title,
                        fromChapter = if (normKind == BookMemoryKind.ARCHIVE) 0 else fromChapter,
                        toChapter = maxOf(existing?.toChapter ?: 0, toChapter),
                        content = content,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    private fun extractHitsFromChapterText(
        chapterIndex: Int,
        chapterTitle: String,
        text: String,
        query: String,
        maxPerChapter: Int,
        remainingBudget: Int,
        out: MutableList<InBookSearchHit>
    ) {
        if (text.isBlank() || remainingBudget <= 0) return
        val lowerText = text.lowercase()
        val lowerQuery = query.lowercase()
        var from = 0
        var added = 0
        while (added < maxPerChapter && added < remainingBudget) {
            val idx = lowerText.indexOf(lowerQuery, from)
            if (idx < 0) break
            val start = (idx - 90).coerceAtLeast(0)
            val end = (idx + query.length + 130).coerceAtMost(text.length)
            out.add(
                InBookSearchHit(
                    chapterIndex = chapterIndex,
                    chapterTitle = chapterTitle,
                    charOffset = idx,
                    matchLength = query.length,
                    snippet = text.substring(start, end)
                )
            )
            added++
            from = idx + query.length
        }
    }

    private fun escapeSqlLike(raw: String): String =
        raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    private fun buildBookMemoryDigest(
        memories: List<BookAiMemoryEntity>,
        maxChapterIndex: Int,
        allowSpoiler: Boolean,
        maxChars: Int
    ): String {
        if (memories.isEmpty()) return ""
        val visible = memories.filter { m ->
            allowSpoiler || m.kind == BookMemoryKind.ARCHIVE || m.toChapter <= maxChapterIndex
        }
        if (visible.isEmpty()) return ""

        val sb = StringBuilder()
        val archive = visible.firstOrNull { it.kind == BookMemoryKind.ARCHIVE }
        if (archive != null) {
            sb.append("【全书核心档案（至第").append(archive.toChapter + 1).append("章）】\n")
            sb.append(archive.content.trim().take(900)).append("\n")
        }
        val notes = visible.filter { it.kind == BookMemoryKind.NOTE }.take(4)
        if (notes.isNotEmpty() && sb.length < maxChars - 140) {
            sb.append("\n【近期随手线索】\n")
            notes.forEach { n ->
                val line = "- ${n.title}：${n.content.replace(Regex("\\s+"), " ").trim().take(120)}\n"
                if (sb.length + line.length <= maxChars) sb.append(line)
            }
        }
        val summaries = visible.filter { it.kind == BookMemoryKind.SUMMARY }
        if (summaries.isNotEmpty() && sb.length < maxChars - 120) {
            val coveredMax = summaries.maxOf { it.toChapter } + 1
            sb.append("\n（另有 ").append(summaries.size).append(" 段前文梗概覆盖至第 ")
                .append(coveredMax).append(" 章，需要细节时可调用 read_book_memory 查看）")
        }
        return sb.toString().trim().take(maxChars)
    }

    /**
     * 手动触发：将尚未总结的已读本地章节按批（默认最多15章）压缩为「分段梗概」并增量融合进「全书核心档案」。
     * 绝不在后台静默触发，由用户自主掌控 API 消耗。
     */
    fun summarizeReadChapters(maxBatchChapters: Int = 15) {
        val state = _uiState.value
        if (state.aiIsSummarizing) return

        val cfg = state.effectiveConfig
        val profiles = AiProfileCodec.decodeProfiles(cfg.aiProfilesJson)
        val profile = AiProfileCodec.resolveActiveProfile(profiles, cfg.aiActiveProfileId)
        if (profile == null || profile.baseUrl.isBlank() || profile.model.isBlank()) {
            _uiState.update { it.copy(aiError = "请先配置 AI 模型后再生成前文总结") }
            return
        }
        if (profile.apiKey.isBlank() && !AiProfileCodec.isLocalEndpoint(profile.baseUrl)) {
            _uiState.update { it.copy(aiError = "当前方案未填写 API Key，请先在配置中补全") }
            return
        }

        val bookId = state.bookId
        val maxReadIdx = state.currentChapterIndex.coerceAtLeast(0)
        val isOnlineOrWeb = state.bookEntity?.originType == BookOriginType.ONLINE.name ||
            state.bookEntity?.originType == BookOriginType.WEB_ARTICLE.name

        _uiState.update {
            it.copy(
                aiIsSummarizing = true,
                aiSummaryProgressText = "正在扫描已读章节…",
                aiError = null
            )
        }

        aiSummaryJob = viewModelScope.launch {
            try {
                val existingMemories = withContext(Dispatchers.IO) { bookAiMemoryDao.getForBook(bookId) }
                val existingArchive = existingMemories.firstOrNull { it.kind == BookMemoryKind.ARCHIVE }
                val coveredRanges = existingMemories
                    .filter { it.kind == BookMemoryKind.SUMMARY }
                    .map { it.fromChapter..it.toChapter }

                fun isCovered(idx: Int): Boolean = coveredRanges.any { idx in it }

                val chaptersToProcess = withContext(Dispatchers.IO) {
                    val result = mutableListOf<Triple<Int, String, String>>()
                    if (isOnlineOrWeb) {
                        val cachedSlices = chapterCacheDao.getTextSlicesInRange(bookId, 0, maxReadIdx)
                        for (s in cachedSlices) {
                            if (isCovered(s.chapterIndex)) continue
                            if (s.plainText.isBlank()) continue
                            result.add(Triple(s.chapterIndex, s.title, s.plainText))
                            if (result.size >= maxBatchChapters) break
                        }
                    } else {
                        val spine = state.parsedBook?.spine.orEmpty()
                        for (meta in spine) {
                            if (meta.index > maxReadIdx) break
                            if (isCovered(meta.index)) continue
                            val text = services.epubParser.parseChapter(bookId, meta.index)
                                .getOrNull()?.plainText.orEmpty()
                            if (text.isBlank()) continue
                            result.add(Triple(meta.index, meta.title, text))
                            if (result.size >= maxBatchChapters) break
                        }
                    }
                    result
                }

                if (chaptersToProcess.isEmpty()) {
                    val hint = if (isOnlineOrWeb) {
                        "第 1–${maxReadIdx + 1} 章里所有已缓存章节均已总结（未缓存章节请先离线缓存）"
                    } else {
                        "已读的第 1–${maxReadIdx + 1} 章均已完成前文总结"
                    }
                    _uiState.update { it.copy(toastMessage = hint) }
                    return@launch
                }

                val fromIdx = chaptersToProcess.first().first
                val toIdx = chaptersToProcess.last().first
                _uiState.update {
                    it.copy(
                        aiSummaryProgressText = "正在总结第 ${fromIdx + 1}–${toIdx + 1} 章（共 ${chaptersToProcess.size} 章）…"
                    )
                }

                val messages = AiBookToolbox.buildBatchSummaryMessages(
                    bookTitle = state.bookEntity?.title.orEmpty(),
                    author = state.bookEntity?.author.orEmpty(),
                    existingArchive = existingArchive?.content.orEmpty(),
                    chapters = chaptersToProcess
                )

                val outputBuf = StringBuilder()
                services.aiClient.streamChat(
                    profile = profile,
                    messages = messages,
                    tools = null,
                    maxTokensOverride = maxOf(profile.maxTokens, 2000).coerceAtMost(4096)
                ).collect { delta ->
                    if (delta.contentDelta.isNotEmpty()) outputBuf.append(delta.contentDelta)
                }

                val rawOutput = outputBuf.toString().trim()
                if (rawOutput.isEmpty()) {
                    _uiState.update { it.copy(aiError = "总结返回为空，请稍后重试") }
                    return@launch
                }

                val draft = AiBookToolbox.parseBatchSummaryResponse(
                    raw = rawOutput,
                    fromChapter1 = fromIdx + 1,
                    toChapter1 = toIdx + 1,
                    existingArchive = existingArchive?.content.orEmpty()
                )

                withContext(Dispatchers.IO) {
                    val existingSeg = bookAiMemoryDao.findByKindAndTitle(
                        bookId = bookId,
                        kind = BookMemoryKind.SUMMARY,
                        title = draft.segmentTitle
                    )
                    bookAiMemoryDao.upsert(
                        BookAiMemoryEntity(
                            id = existingSeg?.id ?: 0L,
                            bookId = bookId,
                            kind = BookMemoryKind.SUMMARY,
                            title = draft.segmentTitle,
                            fromChapter = fromIdx,
                            toChapter = toIdx,
                            content = draft.segmentSummary,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    bookAiMemoryDao.upsert(
                        BookAiMemoryEntity(
                            id = existingArchive?.id ?: 0L,
                            bookId = bookId,
                            kind = BookMemoryKind.ARCHIVE,
                            title = "全书核心档案",
                            fromChapter = 0,
                            toChapter = maxOf(existingArchive?.toChapter ?: 0, toIdx),
                            content = draft.updatedArchive,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }

                _uiState.update {
                    it.copy(toastMessage = "已完成第 ${fromIdx + 1}–${toIdx + 1} 章总结并更新全书档案")
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.update { it.copy(aiError = "总结前文失败：${t.message ?: "网络异常"}") }
            } finally {
                _uiState.update {
                    it.copy(
                        aiIsSummarizing = false,
                        aiSummaryProgressText = ""
                    )
                }
            }
        }
    }

    fun stopAiSummarizing() {
        aiSummaryJob?.cancel()
        aiSummaryJob = null
        _uiState.update {
            it.copy(
                aiIsSummarizing = false,
                aiSummaryProgressText = "",
                toastMessage = "已停止前文总结"
            )
        }
    }

    fun saveManualBookMemory(
        id: Long?,
        kind: String,
        title: String,
        content: String,
        fromChapter: Int,
        toChapter: Int
    ) {
        val state = _uiState.value
        val cleanTitle = title.trim()
        val cleanContent = content.trim()
        if (state.bookId.isBlank() || cleanTitle.isEmpty() || cleanContent.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val normKind = BookMemoryKind.normalize(kind)
            bookAiMemoryDao.upsert(
                BookAiMemoryEntity(
                    id = id ?: 0L,
                    bookId = state.bookId,
                    kind = normKind,
                    title = cleanTitle.take(48),
                    fromChapter = fromChapter.coerceAtLeast(0),
                    toChapter = toChapter.coerceAtLeast(fromChapter.coerceAtLeast(0)),
                    content = cleanContent.take(2400),
                    updatedAt = System.currentTimeMillis()
                )
            )
            _uiState.update { it.copy(toastMessage = "已保存本书档案") }
        }
    }

    fun deleteBookMemory(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            bookAiMemoryDao.deleteById(id)
        }
    }

    fun clearBookMemories() {
        val bookId = _uiState.value.bookId
        if (bookId.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            bookAiMemoryDao.deleteForBook(bookId)
        }
        _uiState.update { it.copy(toastMessage = "已清空本书 AI 档案与前文总结") }
    }

    private suspend fun searchLocalRecallSnippets(
        bookId: String,
        isOnline: Boolean,
        keywords: List<String>,
        maxChapterIndex: Int
    ): List<RecallSnippet> {
        if (keywords.isEmpty()) return emptyList()
        val picked = mutableListOf<RecallSnippet>()
        val seenKeys = mutableSetOf<String>()

        for (kw in keywords) {
            if (picked.size >= AiContextBuilder.MAX_RECALL_SNIPPETS) break
            val hits = if (isOnline) {
                chapterCacheDao.getChaptersForBook(bookId)
                    .filter { it.chapterIndex <= maxChapterIndex }
                    .flatMap { ch ->
                        val found = mutableListOf<InBookSearchHit>()
                        val idx = ch.plainText.indexOf(kw, ignoreCase = true)
                        if (idx >= 0) {
                            val start = (idx - 42).coerceAtLeast(0)
                            val end = (idx + kw.length + 80).coerceAtMost(ch.plainText.length)
                            found.add(
                                InBookSearchHit(
                                    chapterIndex = ch.chapterIndex,
                                    chapterTitle = ch.title,
                                    charOffset = idx,
                                    matchLength = kw.length,
                                    snippet = ch.plainText.substring(start, end)
                                )
                            )
                        }
                        found
                    }
            } else {
                services.epubParser.searchInBook(bookId, kw, 24)
                    .filter { it.chapterIndex <= maxChapterIndex }
            }

            if (hits.isEmpty()) continue
            // Pick earliest hit first (usually introduces the character/clue), then latest if distinct
            val candidates = if (hits.size == 1) listOf(hits.first()) else listOf(hits.first(), hits.last())
            for (h in candidates) {
                if (picked.size >= AiContextBuilder.MAX_RECALL_SNIPPETS) break
                val dedupKey = "${h.chapterIndex}:${h.charOffset / 40}"
                if (seenKeys.add(dedupKey)) {
                    picked.add(
                        RecallSnippet(
                            chapterIndex = h.chapterIndex,
                            chapterTitle = h.chapterTitle,
                            snippet = AiContextBuilder.formatRecallSnippet(h.snippet)
                        )
                    )
                }
            }
        }
        return picked
    }

    private fun extractPagePlainText(page: PageModel): String {
        val sb = StringBuilder()
        page.columns.forEach { col ->
            col.elements.forEach { el ->
                if (el is PageElement.TextRun) {
                    val t = el.text.trim()
                    if (t.isNotEmpty()) sb.append(t).append('\n')
                }
            }
        }
        return sb.toString().trim()
    }

    fun saveAiReplyAsNote(message: AiChatMessageEntity) {
        val state = _uiState.value
        val snippet = message.quoteText.trim().ifBlank { "AI 伴读笔记" }
        val chLen = state.currentChapterContent?.plainText?.length ?: 0
        val safeStart = message.charOffset.coerceIn(0, chLen.coerceAtLeast(0))
        val safeEnd = (safeStart + snippet.length).coerceIn(safeStart, maxOf(safeStart, chLen))
        viewModelScope.launch {
            highlightDao.insert(
                HighlightEntity(
                    bookId = state.bookId,
                    chapterIndex = message.chapterIndex,
                    chapterTitle = message.chapterTitle.ifBlank { "第 ${message.chapterIndex + 1} 章" },
                    startOffset = safeStart,
                    endOffset = safeEnd,
                    selectedText = snippet.take(160),
                    note = message.content,
                    colorHex = ReaderThemes.HighlightColors.getOrElse(1) { ReaderThemes.HighlightColors.first() }.second
                )
            )
            _uiState.update { it.copy(toastMessage = "已转存为本书笔记") }
        }
    }

    fun deleteAiMessage(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            aiChatDao.deleteById(id)
        }
    }

    fun clearBookAiHistory() {
        stopAiStreaming()
        val bookId = _uiState.value.bookId
        if (bookId.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            aiChatDao.deleteForBook(bookId)
        }
        _uiState.update {
            it.copy(
                aiCurrentTopicId = 1L,
                aiError = null,
                aiLastRecallCount = 0,
                toastMessage = "已清空本书 AI 对话"
            )
        }
    }

    override fun onCleared() {
        saveProgressNow(force = true)
        // onForegroundChanged(false) flushes safely on ReadingTimerController's own SupervisorJob scope
        services.readingTimerController.onForegroundChanged(false)
        layoutDebounceJob?.cancel()
        timerTickerJob?.cancel()
        prefsObserveJob?.cancel()
        dbObserveJob?.cancel()
        searchJob?.cancel()
        aiStreamJob?.cancel()
        aiObserveJob?.cancel()
        aiMemoryObserveJob?.cancel()
        aiSummaryJob?.cancel()
        super.onCleared()
    }
}

// ========================= 统计 ViewModel =========================

data class StatsUiState(
    val summary: ReadingStatsSummary = ReadingStatsSummary(),
    val bookProgressMap: Map<String, BookEntity> = emptyMap(),
    val dailyGoalMinutes: Int = 30,
    val isLoading: Boolean = true
)

class StatsViewModel(
    private val services: AppServices
) : ViewModel() {

    private val bookDao = services.container.database.bookDao()
    private val readerPrefs = services.container.readerPreferences
    private val _uiState = MutableStateFlow(StatsUiState())
    val uiState: StateFlow<StatsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            readerPrefs.globalConfigFlow.collect { cfg ->
                _uiState.update { it.copy(dailyGoalMinutes = cfg.dailyReadingGoalMinutes.coerceIn(5, 360)) }
            }
        }
    }

    fun updateDailyGoalMinutes(minutes: Int) {
        val safe = minutes.coerceIn(5, 360)
        viewModelScope.launch {
            readerPrefs.updateGlobalConfig { it.copy(dailyReadingGoalMinutes = safe) }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val result = withContext(Dispatchers.IO) {
                services.readingTimerController.flush()
                val books = bookDao.getTopReadBooks(50)
                val titleMap = books.associate { it.bookId to it.title }
                val authorMap = books.associate { it.bookId to it.author }
                val coverMap = books.associate { it.bookId to it.coverPath }
                val progressMap = books.associate { it.bookId to it.overallProgress }
                val summary = services.readingTimerController.getStatsSummary(
                    bookTitles = titleMap,
                    bookAuthors = authorMap,
                    bookCovers = coverMap,
                    bookProgress = progressMap
                )
                val bookMap = books.associateBy { it.bookId }
                summary to bookMap
            }
            _uiState.update {
                it.copy(
                    summary = result.first,
                    bookProgressMap = result.second,
                    isLoading = false
                )
            }
        }
    }
}

// ========================= 在线书源 ViewModel =========================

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

class SourceViewModel(
    private val appContext: Context,
    private val services: AppServices
) : ViewModel() {

    private val bookSourceDao = services.container.database.bookSourceDao()
    private val bookDao = services.container.database.bookDao()
    private val subscriptionDao = services.container.database.sourceSubscriptionDao()

    private val _uiState = MutableStateFlow(SourceUiState())
    val uiState: StateFlow<SourceUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null
    private var exploreJob: Job? = null
    private var rankJob: Job? = null
    private var bookstoreJob: Job? = null
    private var metaSearchJob: Job? = null
    private var rankMatchJob: Job? = null
    private var detailJob: Job? = null
    private var batchTestJob: Job? = null
    private var downloadJob: Job? = null
    private var diagnosticJob: Job? = null
    private var didAutoLoadExplore = false

    init {
        val initStore = services.mainstreamBookstoreService.defaultPlatform(0)
        val initTab = initStore.allTabs.first()
        loadBookstoreFirstPage(
            platformId = initStore.id,
            tabId = initTab.id,
            isRank = initTab.isRank,
            regionId = initStore.regions.firstOrNull()?.id.orEmpty(),
            statusId = initStore.statuses.firstOrNull()?.id.orEmpty(),
            sortId = initStore.sorts.firstOrNull()?.id.orEmpty(),
            forceRefresh = false
        )
        viewModelScope.launch {
            var isFirstEmission = true
            bookSourceDao.observeAllSummaries()
                .map { rows -> rows.map { it.toSummary() } }
                .flowOn(Dispatchers.IO)
                .conflate()
                .collect { summaries ->
                    _uiState.update { state ->
                        state.copy(sources = summaries)
                    }
                    if (!didAutoLoadExplore && summaries.any { it.enabled }) {
                        didAutoLoadExplore = true
                        loadExploreFeed(forceRefresh = false)
                    }
                    if (isFirstEmission) {
                        isFirstEmission = false
                    } else {
                        delay(120L)
                    }
                }
        }
        viewModelScope.launch {
            subscriptionDao.observeAll().collect { subs ->
                _uiState.update { it.copy(subscriptions = subs) }
            }
        }
        viewModelScope.launch {
            services.globalDownloadManager.state.collect { g ->
                _uiState.update {
                    it.copy(
                        downloadState = DownloadTaskState(
                            isDownloading = g.isDownloading,
                            bookKey = g.bookKey ?: g.completedBookKey,
                            bookTitle = g.bookTitle,
                            current = g.current,
                            total = g.total,
                            chapterTitle = g.chapterTitle,
                            completedBookId = g.completedBookId,
                            completedBookTitle = g.completedBookTitle
                        )
                    )
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                bootstrapPreloadedSourcesIfPresent()
            }
            runCatching {
                services.onlineBookService.syncAllSubscriptions(onlyDueAutoSync = true)
            }
        }
        viewModelScope.launch {
            services.container.readerPreferences.globalConfigFlow.collect { cfg ->
                val history = runCatching {
                    Json.decodeFromString<List<String>>(cfg.searchHistoryJson)
                }.getOrDefault(emptyList())
                _uiState.update { it.copy(searchHistory = history) }
            }
        }
    }

    fun selectGroup(group: String?) {
        _uiState.update { it.copy(selectedGroup = group) }
    }

    fun setManageSearchQuery(query: String) {
        _uiState.update { it.copy(manageSearchQuery = query) }
    }

    private fun handlePostImportSwitch(
        totalCount: Int,
        comicCount: Int,
        prefix: String,
        skippedEncryptedCount: Int = 0
    ) {
        val currentMedia = _uiState.value.sourceMediaType
        val allComic = totalCount > 0 && comicCount == totalCount
        val allNovel = totalCount > 0 && comicCount == 0
        val comicNote = when {
            comicCount > 0 && comicCount < totalCount -> "（小说 ${totalCount - comicCount} / 漫画 $comicCount）"
            allComic -> "（漫画源）"
            else -> ""
        }
        val encNote = if (skippedEncryptedCount > 0) "，已过滤 $skippedEncryptedCount 条异次元加密源" else ""
        if (allComic && currentMedia != 2) {
            _uiState.update {
                it.copy(
                    isImportingUrl = false,
                    toastMessage = "$prefix $totalCount 个漫画源$encNote，已自动切换至漫画频道"
                )
            }
            setSourceMediaType(2)
        } else if (allNovel && currentMedia == 2) {
            _uiState.update {
                it.copy(
                    isImportingUrl = false,
                    toastMessage = "$prefix $totalCount 个小说源$encNote，可切回小说频道查看"
                )
            }
            loadExploreFeed(forceRefresh = true)
        } else {
            _uiState.update {
                it.copy(
                    isImportingUrl = false,
                    toastMessage = "$prefix $totalCount 个书源$comicNote$encNote"
                )
            }
            loadExploreFeed(forceRefresh = true)
        }
    }

    fun importSourcesFromJson(json: String) {
        if (json.isBlank()) {
            _uiState.update { it.copy(toastMessage = "内容为空，请粘贴或选择有效的书源 JSON") }
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                services.onlineBookService.importSourcesFromJsonWithStats(json)
            }
            result.onSuccess { imported ->
                handlePostImportSwitch(
                    totalCount = imported.totalCount,
                    comicCount = imported.comicCount,
                    prefix = "成功导入",
                    skippedEncryptedCount = imported.skippedEncryptedCount
                )
            }.onFailure { err ->
                _uiState.update { it.copy(toastMessage = "导入失败：${err.message ?: "JSON 格式有误"}") }
            }
        }
    }

    fun importSourcesFromUrl(url: String) {
        val trimmed = url.trim()
        val lower = trimmed.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://") &&
            !lower.startsWith("yuedu://") && !lower.startsWith("legado://")
        ) {
            _uiState.update { it.copy(toastMessage = "请输入 http(s)://、yuedu:// 或 legado:// 链接") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingUrl = true, toastMessage = "正在通过国内镜像智能拉取...") }
            val result = withContext(Dispatchers.IO) {
                services.onlineBookService.importSourcesFromUrlSmart(trimmed)
            }
            result.onSuccess { outcome ->
                when (outcome) {
                    is SourceImportOutcome.Imported -> {
                        withContext(Dispatchers.IO) {
                            services.onlineBookService.upsertSubscription(
                                url = trimmed,
                                importedCount = outcome.totalCount,
                                addedCount = outcome.addedCount,
                                error = null,
                                syncedNow = true
                            )
                        }
                        handlePostImportSwitch(
                            totalCount = outcome.totalCount,
                            comicCount = outcome.comicCount,
                            prefix = if (outcome.updatedCount > 0) {
                                "新增 ${outcome.addedCount} / 更新 ${outcome.updatedCount} 条，共"
                            } else {
                                "成功导入"
                            },
                            skippedEncryptedCount = outcome.skippedEncryptedCount
                        )
                    }
                    is SourceImportOutcome.DiscoveredLinks -> {
                        _uiState.update {
                            it.copy(
                                isImportingUrl = false,
                                discoveredPageTitle = outcome.pageTitle,
                                discoveredLinks = outcome.links,
                                toastMessage = "已从网页嗅探到 ${outcome.links.size} 条书源订阅，请勾选导入"
                            )
                        }
                    }
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isImportingUrl = false,
                        toastMessage = err.message ?: "订阅拉取失败，请检查网络或地址"
                    )
                }
            }
        }
    }

    fun syncSubscription(url: String) {
        if (_uiState.value.isSyncingSubscriptions) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncingSubscriptions = true, toastMessage = "正在同步订阅…") }
            val res = withContext(Dispatchers.IO) { services.onlineBookService.syncSubscription(url) }
            _uiState.update { st ->
                st.copy(
                    isSyncingSubscriptions = false,
                    toastMessage = res.fold(
                        onSuccess = { imp -> "同步成功：新增 ${imp.addedCount}，更新 ${imp.updatedCount}（保留原有停用开关）" },
                        onFailure = { err -> "同步失败：${err.message ?: "请检查网络"}" }
                    )
                )
            }
        }
    }

    fun syncAllSubscriptions() {
        if (_uiState.value.isSyncingSubscriptions) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncingSubscriptions = true, toastMessage = "正在同步全部订阅…") }
            val (okCount, added) = withContext(Dispatchers.IO) {
                services.onlineBookService.syncAllSubscriptions(onlyDueAutoSync = false)
            }
            _uiState.update { st ->
                st.copy(
                    isSyncingSubscriptions = false,
                    toastMessage = "同步完成：成功 $okCount 条，新增 $added 个书源"
                )
            }
        }
    }

    fun toggleSubscriptionAutoSync(url: String, autoSync: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            subscriptionDao.setAutoSync(url, autoSync)
        }
    }

    fun deleteSubscription(url: String) {
        viewModelScope.launch(Dispatchers.IO) {
            subscriptionDao.deleteByUrl(url)
        }
        _uiState.update { it.copy(toastMessage = "已移除订阅记录（已导入的书源保留）") }
    }

    fun dismissDiscoveredLinks() {
        _uiState.update { it.copy(discoveredLinks = emptyList(), discoveredPageTitle = "") }
    }

    fun importSelectedDiscoveredLinks(urls: List<String>) {
        if (urls.isEmpty()) return
        dismissDiscoveredLinks()
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingUrl = true, toastMessage = "正在批量导入 ${urls.size} 条订阅...") }
            var total = 0
            var totalComic = 0
            var totalSkippedEnc = 0
            var okLinks = 0
            for (u in urls) {
                val res = withContext(Dispatchers.IO) {
                    services.onlineBookService.importSourcesFromUrlSmart(u)
                }
                val outcome = res.getOrNull()
                if (outcome is SourceImportOutcome.Imported) {
                    total += outcome.totalCount
                    totalComic += outcome.comicCount
                    totalSkippedEnc += outcome.skippedEncryptedCount
                    okLinks++
                }
            }
            if (okLinks > 0) {
                handlePostImportSwitch(
                    totalCount = total,
                    comicCount = totalComic,
                    prefix = "已导入（成功 $okLinks/${urls.size} 条）",
                    skippedEncryptedCount = totalSkippedEnc
                )
            } else {
                _uiState.update {
                    it.copy(
                        isImportingUrl = false,
                        toastMessage = "所选链接均未返回有效明文 JSON，请换一条试试"
                    )
                }
            }
        }
    }

    fun toggleSourceType(source: BookSourceSummary) {
        val next = if (source.bookSourceType == 2) 0 else 2
        viewModelScope.launch(Dispatchers.IO) {
            services.onlineBookService.setSourceType(source.bookSourceUrl, next)
        }
        _uiState.update {
            it.copy(toastMessage = "已将「${source.bookSourceName}」切换为${if (next == 2) "漫画源" else "小说源"}")
        }
    }

    fun setExactMatchOnly(enabled: Boolean) {
        _uiState.update { it.copy(exactMatchOnly = enabled) }
    }

    fun setSearchSourceGroup(group: String?) {
        _uiState.update { it.copy(searchSourceGroup = group) }
    }

    fun clearSearchHistory() {
        viewModelScope.launch {
            services.container.readerPreferences.updateGlobalConfig {
                it.copy(searchHistoryJson = "[]")
            }
        }
    }

    private fun recordSearchHistory(keyword: String) {
        val clean = keyword.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            services.container.readerPreferences.updateGlobalConfig { cfg ->
                val list = runCatching {
                    Json.decodeFromString<MutableList<String>>(cfg.searchHistoryJson)
                }.getOrDefault(mutableListOf())
                list.removeAll { it.equals(clean, ignoreCase = true) }
                list.add(0, clean)
                val trimmed = list.take(12)
                cfg.copy(searchHistoryJson = Json.encodeToString(trimmed))
            }
        }
    }

    fun importSourcesFromFileUri(uri: Uri) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
            }
            if (text.isNullOrBlank()) {
                _uiState.update { it.copy(toastMessage = "无法读取所选 JSON 文件") }
            } else {
                importSourcesFromJson(text)
            }
        }
    }

    fun toggleSourceEnabled(source: BookSourceSummary) {
        viewModelScope.launch(Dispatchers.IO) {
            bookSourceDao.setEnabled(source.bookSourceUrl, !source.enabled)
        }
    }

    fun deleteSource(source: BookSourceSummary) {
        viewModelScope.launch(Dispatchers.IO) {
            services.syncEngine.recordDeletionTombstone(
                com.luminaread.app.core.sync.SyncEntityTypes.SOURCE,
                source.bookSourceUrl
            )
            services.onlineBookService.deleteSourcesByUrls(listOf(source.bookSourceUrl))
        }
        _uiState.update { it.copy(toastMessage = "已删除书源「${source.bookSourceName}」") }
    }

    fun testSource(source: BookSourceSummary, keyword: String? = null) {
        val url = source.bookSourceUrl
        _uiState.update { it.copy(testingUrls = it.testingUrls + url) }
        viewModelScope.launch {
            val start = System.currentTimeMillis()
            val result = withContext(Dispatchers.IO) {
                services.onlineBookService.testSourceByUrl(url, keyword)
            }
            val elapsed = System.currentTimeMillis() - start
            val label = result.fold(
                onSuccess = { list -> "可用 · ${list.size} 条 · ${elapsed}ms" },
                onFailure = { err -> "失败 · ${err.message?.take(20) ?: "超时"}" }
            )
            val failed = result.isFailure || result.getOrNull().isNullOrEmpty()
            _uiState.update {
                it.copy(
                    testingUrls = it.testingUrls - url,
                    testResults = it.testResults + (url to label),
                    failedSourceUrls = if (failed) it.failedSourceUrls + url else it.failedSourceUrls - url
                )
            }
        }
    }

    fun batchTestAllEnabledSources(keyword: String? = null, verifyToc: Boolean = false) {
        if (_uiState.value.isBatchTesting) {
            batchTestJob?.cancel()
            _uiState.update { it.copy(isBatchTesting = false, toastMessage = "已停止批量测速") }
            return
        }
        val mediaType = _uiState.value.sourceMediaType
        val effectiveKeyword = keyword?.takeIf { it.isNotBlank() }
            ?: if (mediaType == 2) "海贼" else "凡人"
        val targetUrls = _uiState.value.sources
            .filter { it.enabled && it.bookSourceType == mediaType }
            .map { it.bookSourceUrl }
        if (targetUrls.isEmpty()) {
            _uiState.update {
                it.copy(toastMessage = if (mediaType == 2) "当前没有已启用的漫画源" else "当前没有已启用的小说源")
            }
            return
        }
        batchTestJob?.cancel()
        _uiState.update {
            it.copy(
                isBatchTesting = true,
                batchTestDone = 0,
                batchTestTotal = targetUrls.size,
                failedSourceUrls = emptySet()
            )
        }
        val localResults = _uiState.value.testResults.toMutableMap()
        val localFailed = mutableSetOf<String>()
        var lastEmitMs = 0L
        batchTestJob = viewModelScope.launch {
            try {
                services.onlineBookService.batchTestSourceUrls(targetUrls, effectiveKeyword, verifyToc = verifyToc).collect { upd ->
                    localResults[upd.sourceUrl] = upd.label
                    if (upd.success) localFailed.remove(upd.sourceUrl) else localFailed.add(upd.sourceUrl)
                    val now = System.currentTimeMillis()
                    if (upd.doneCount == upd.totalCount || now - lastEmitMs >= 150L) {
                        lastEmitMs = now
                        val resultsSnap = HashMap(localResults)
                        val failedSnap = HashSet(localFailed)
                        _uiState.update { st ->
                            st.copy(
                                batchTestDone = upd.doneCount,
                                batchTestTotal = upd.totalCount,
                                testResults = resultsSnap,
                                failedSourceUrls = failedSnap
                            )
                        }
                    }
                }
                val failCount = localFailed.size
                val mediaLabel = if (mediaType == 2) "漫画源" else "小说源"
                val modeLabel = if (verifyToc) "深度体检" else "测速"
                _uiState.update {
                    it.copy(
                        isBatchTesting = false,
                        toastMessage = "${mediaLabel}${modeLabel}完成：可用 ${targetUrls.size - failCount} 个，失效 $failCount 个"
                    )
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    fun retestDisabledSources() {
        if (_uiState.value.isBatchTesting) {
            batchTestJob?.cancel()
            _uiState.update { it.copy(isBatchTesting = false, toastMessage = "已停止复测") }
            return
        }
        val mediaType = _uiState.value.sourceMediaType
        val effectiveKeyword = if (mediaType == 2) "海贼" else "凡人"
        val targetUrls = _uiState.value.sources
            .filter { !it.enabled && it.bookSourceType == mediaType }
            .map { it.bookSourceUrl }
        if (targetUrls.isEmpty()) {
            _uiState.update { it.copy(toastMessage = "当前没有可复测的已停用源") }
            return
        }
        batchTestJob?.cancel()
        val revived = mutableListOf<String>()
        val localResults = _uiState.value.testResults.toMutableMap()
        val localFailed = _uiState.value.failedSourceUrls.toMutableSet()
        var lastEmitMs = 0L
        _uiState.update {
            it.copy(
                isBatchTesting = true,
                batchTestDone = 0,
                batchTestTotal = targetUrls.size
            )
        }
        batchTestJob = viewModelScope.launch {
            try {
                services.onlineBookService.batchTestSourceUrls(targetUrls, effectiveKeyword, verifyToc = false).collect { upd ->
                    if (upd.success) {
                        revived.add(upd.sourceUrl)
                        localFailed.remove(upd.sourceUrl)
                    }
                    localResults[upd.sourceUrl] = upd.label
                    val now = System.currentTimeMillis()
                    if (upd.doneCount == upd.totalCount || now - lastEmitMs >= 150L) {
                        lastEmitMs = now
                        val resultsSnap = HashMap(localResults)
                        val failedSnap = HashSet(localFailed)
                        _uiState.update { st ->
                            st.copy(
                                batchTestDone = upd.doneCount,
                                batchTestTotal = upd.totalCount,
                                testResults = resultsSnap,
                                failedSourceUrls = failedSnap
                            )
                        }
                    }
                }
                if (revived.isNotEmpty()) {
                    services.onlineBookService.setSourcesEnabledByUrls(revived, true)
                }
                _uiState.update {
                    it.copy(
                        isBatchTesting = false,
                        toastMessage = if (revived.isNotEmpty()) {
                            "复测完成：已复活并启用 ${revived.size} 个书源"
                        } else {
                            "复测完成：暂无已停用源恢复可用"
                        }
                    )
                }
                if (revived.isNotEmpty()) loadExploreFeed(forceRefresh = true)
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    fun runSourceDiagnostic(source: BookSourceSummary) {
        diagnosticJob?.cancel()
        _uiState.update {
            it.copy(
                diagnosingSource = source,
                diagnosticReport = null,
                isDiagnosing = true
            )
        }
        diagnosticJob = viewModelScope.launch {
            val report = services.onlineBookService.diagnoseSourceByUrl(source.bookSourceUrl)
            _uiState.update {
                it.copy(
                    diagnosticReport = report,
                    isDiagnosing = false
                )
            }
        }
    }

    fun dismissSourceDiagnostic() {
        diagnosticJob?.cancel()
        diagnosticJob = null
        _uiState.update {
            it.copy(
                diagnosingSource = null,
                diagnosticReport = null,
                isDiagnosing = false
            )
        }
    }

    fun cleanEncryptedSources() {
        viewModelScope.launch {
            val removedUrls = withContext(Dispatchers.IO) {
                val urls = services.onlineBookService.deleteEncryptedSources()
                services.syncEngine.recordDeletionTombstonesBatch(
                    com.luminaread.app.core.sync.SyncEntityTypes.SOURCE,
                    urls
                )
                urls
            }
            _uiState.update {
                it.copy(
                    toastMessage = if (removedUrls.isNotEmpty()) {
                        "已清理 ${removedUrls.size} 条异次元加密不兼容源"
                    } else {
                        "库中未发现异次元加密源"
                    }
                )
            }
        }
    }

    fun reclassifyAllSources() {
        viewModelScope.launch {
            val fixed = withContext(Dispatchers.IO) {
                services.onlineBookService.reclassifyStoredSources()
            }
            _uiState.update {
                it.copy(
                    toastMessage = if (fixed > 0) {
                        "已智能纠正 $fixed 个误分类书源"
                    } else {
                        "所有书源分类已准确，无需调整"
                    }
                )
            }
            if (fixed > 0) loadExploreFeed(forceRefresh = true)
        }
    }

    fun setFilteredSourcesEnabled(urls: List<String>, enabled: Boolean) {
        if (urls.isEmpty()) return
        viewModelScope.launch {
            services.onlineBookService.setSourcesEnabledByUrls(urls, enabled)
            _uiState.update {
                it.copy(toastMessage = if (enabled) "已启用 ${urls.size} 个源" else "已停用 ${urls.size} 个源")
            }
        }
    }

    fun deleteFilteredSources(urls: List<String>) {
        if (urls.isEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                services.syncEngine.recordDeletionTombstonesBatch(
                    com.luminaread.app.core.sync.SyncEntityTypes.SOURCE,
                    urls
                )
                services.onlineBookService.deleteSourcesByUrls(urls)
            }
            _uiState.update { it.copy(selectedGroup = null, toastMessage = "已删除 ${urls.size} 个源") }
        }
    }

    fun disableFailedSources() {
        val urls = _uiState.value.failedSourceUrls
        if (urls.isEmpty()) return
        viewModelScope.launch {
            services.onlineBookService.disableSourcesByUrls(urls)
            _uiState.update {
                it.copy(
                    failedSourceUrls = emptySet(),
                    toastMessage = "已停用 ${urls.size} 个失效书源，下次搜书将飞快"
                )
            }
        }
    }

    fun setSourceMediaType(mediaType: Int) {
        if (_uiState.value.sourceMediaType == mediaType) return
        exploreJob?.cancel()
        searchJob?.cancel()
        rankJob?.cancel()
        bookstoreJob?.cancel()
        metaSearchJob?.cancel()
        rankMatchJob?.cancel()
        detailJob?.cancel()
        val defaultStore = services.mainstreamBookstoreService.defaultPlatform(mediaType)
        val defaultTab = defaultStore.allTabs.first()
        val defaultStoreRegion = defaultStore.regions.firstOrNull()?.id.orEmpty()
        val defaultStoreStatus = defaultStore.statuses.firstOrNull()?.id.orEmpty()
        val defaultStoreSort = defaultStore.sorts.firstOrNull()?.id.orEmpty()
        _uiState.update {
            it.copy(
                sourceMediaType = mediaType,
                selectedGroup = null,
                manageSearchQuery = "",
                searchSourceGroup = null,
                failedSourceUrls = emptySet(),
                selectedBookstorePlatformId = defaultStore.id,
                selectedBookstoreCategoryId = defaultTab.id,
                selectedBookstoreTabIsRank = defaultTab.isRank,
                selectedBookstoreRegionId = defaultStoreRegion,
                selectedBookstoreStatusId = defaultStoreStatus,
                selectedBookstoreSortId = defaultStoreSort,
                bookstoreBooks = emptyList(),
                bookstorePage = 1,
                bookstoreHasMore = false,
                isLoadingBookstore = false,
                isLoadingMoreBookstore = false,
                bookstoreError = null,
                metaSearchResults = emptyList(),
                isMetaSearching = false,
                metaSearchHasQueried = false,
                matchingRankBook = null,
                rankMatchSnapshot = null,
                isMatchingRankBook = false,
                exploreBooks = emptyList(),
                exploreCategories = emptyList(),
                standardChannels = emptyList(),
                explorePrimaryGroups = emptyList(),
                selectedPrimaryGroupId = EXPLORE_ALL_KEY,
                selectedSubChannelId = null,
                selectedExploreCategoryKey = EXPLORE_ALL_KEY,
                activeExploreSourceNames = emptyList(),
                searchResults = emptyList(),
                isSearching = false,
                selectedBookDetail = null
            )
        }
        if (_uiState.value.exploreFeedMode == 0) {
            loadBookstoreFirstPage(
                platformId = defaultStore.id,
                tabId = defaultTab.id,
                isRank = defaultTab.isRank,
                regionId = defaultStoreRegion,
                statusId = defaultStoreStatus,
                sortId = defaultStoreSort,
                forceRefresh = false
            )
        } else {
            loadExploreFeed(forceRefresh = true, page = 1)
        }
    }

    fun setExploreFeedMode(mode: Int) {
        if (_uiState.value.exploreFeedMode == mode) return
        _uiState.update { it.copy(exploreFeedMode = mode) }
        when (mode) {
            0 -> if (_uiState.value.bookstoreBooks.isEmpty()) {
                val st = _uiState.value
                loadBookstoreFirstPage(
                    platformId = st.selectedBookstorePlatformId,
                    tabId = st.selectedBookstoreCategoryId,
                    isRank = st.selectedBookstoreTabIsRank,
                    regionId = st.selectedBookstoreRegionId,
                    statusId = st.selectedBookstoreStatusId,
                    sortId = st.selectedBookstoreSortId,
                    forceRefresh = false
                )
            }
            1 -> if (_uiState.value.exploreBooks.isEmpty()) {
                loadExploreFeed(forceRefresh = false, page = 1)
            }
        }
    }

    /**
     * 可选离线书源包首次静默引导：
     * - 开源仓库默认不含 assets/preloaded_sources.json，此处零开销静默跳过；
     * - 若打包为家庭/离线专属版时放入了该文件，首次启动自动导入并记录标志位，不重复执行。
     */
    private suspend fun bootstrapPreloadedSourcesIfPresent() {
        val prefs = appContext.getSharedPreferences("lumina_bootstrap", Context.MODE_PRIVATE)
        if (prefs.getBoolean("preloaded_sources_v1_done", false)) return
        val jsonText = runCatching {
            appContext.assets.open("preloaded_sources.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull() ?: return
        if (jsonText.isBlank()) return
        val res = services.onlineBookService.importSourcesFromJsonWithStats(jsonText)
        if (res.isSuccess) {
            prefs.edit().putBoolean("preloaded_sources_v1_done", true).apply()
        }
    }

    fun setMetaSearchMode(mode: Int) {
        if (_uiState.value.metaSearchMode == mode) return
        _uiState.update { it.copy(metaSearchMode = mode) }
        val kw = _uiState.value.searchKeyword.trim()
        if (kw.isNotEmpty()) {
            if (mode == 0 && _uiState.value.metaSearchResults.isEmpty() && !_uiState.value.isMetaSearching) {
                searchMainstreamCatalog()
            } else if (mode == 1 && _uiState.value.searchResults.isEmpty() && !_uiState.value.isSearching) {
                searchBooks()
            }
        }
    }

    fun searchMainstreamCatalog() {
        val kw = _uiState.value.searchKeyword.trim()
        if (kw.isEmpty()) return
        metaSearchJob?.cancel()
        val mediaType = _uiState.value.sourceMediaType
        val newHistory = (listOf(kw) + _uiState.value.searchHistory.filterNot { it == kw }).take(12)
        _uiState.update {
            it.copy(
                metaSearchMode = 0,
                isMetaSearching = true,
                metaSearchHasQueried = true,
                metaSearchResults = emptyList(),
                searchHistory = newHistory
            )
        }
        metaSearchJob = viewModelScope.launch {
            try {
                services.mainstreamBookstoreService.searchMainstreamCatalogFlow(kw, mediaType).collect { results ->
                    _uiState.update { cur ->
                        if (cur.searchKeyword.trim() == kw && cur.sourceMediaType == mediaType) {
                            cur.copy(metaSearchResults = results)
                        } else cur
                    }
                }
            } finally {
                _uiState.update { cur ->
                    if (cur.searchKeyword.trim() == kw && cur.sourceMediaType == mediaType) {
                        cur.copy(isMetaSearching = false)
                    } else cur
                }
            }
        }
    }

    fun selectBookstorePlatform(platformId: String) {
        val platforms = services.mainstreamBookstoreService.platformsForMedia(_uiState.value.sourceMediaType)
        val platform = platforms.firstOrNull { it.id == platformId } ?: return
        val firstTab = platform.allTabs.firstOrNull() ?: return
        val regionId = platform.regions.firstOrNull()?.id.orEmpty()
        val statusId = platform.statuses.firstOrNull()?.id.orEmpty()
        val sortId = platform.sorts.firstOrNull()?.id.orEmpty()
        loadBookstoreFirstPage(platform.id, firstTab.id, firstTab.isRank, regionId, statusId, sortId, forceRefresh = false)
    }

    fun selectUnifiedMallTab(tabId: String, isRank: Boolean) {
        val st = _uiState.value
        if (st.selectedBookstoreCategoryId == tabId && st.selectedBookstoreTabIsRank == isRank && st.bookstoreBooks.isNotEmpty()) return
        loadBookstoreFirstPage(
            platformId = st.selectedBookstorePlatformId,
            tabId = tabId,
            isRank = isRank,
            regionId = st.selectedBookstoreRegionId,
            statusId = st.selectedBookstoreStatusId,
            sortId = st.selectedBookstoreSortId,
            forceRefresh = false
        )
    }

    fun selectBookstoreRegion(regionId: String) {
        val st = _uiState.value
        if (st.selectedBookstoreRegionId == regionId && st.bookstoreBooks.isNotEmpty()) return
        loadBookstoreFirstPage(
            platformId = st.selectedBookstorePlatformId,
            tabId = st.selectedBookstoreCategoryId,
            isRank = st.selectedBookstoreTabIsRank,
            regionId = regionId,
            statusId = st.selectedBookstoreStatusId,
            sortId = st.selectedBookstoreSortId,
            forceRefresh = false
        )
    }

    fun selectBookstoreStatus(statusId: String) {
        val st = _uiState.value
        if (st.selectedBookstoreStatusId == statusId && st.bookstoreBooks.isNotEmpty()) return
        loadBookstoreFirstPage(
            platformId = st.selectedBookstorePlatformId,
            tabId = st.selectedBookstoreCategoryId,
            isRank = st.selectedBookstoreTabIsRank,
            regionId = st.selectedBookstoreRegionId,
            statusId = statusId,
            sortId = st.selectedBookstoreSortId,
            forceRefresh = false
        )
    }

    fun selectBookstoreSort(sortId: String) {
        val st = _uiState.value
        if (st.selectedBookstoreSortId == sortId && st.bookstoreBooks.isNotEmpty()) return
        loadBookstoreFirstPage(
            platformId = st.selectedBookstorePlatformId,
            tabId = st.selectedBookstoreCategoryId,
            isRank = st.selectedBookstoreTabIsRank,
            regionId = st.selectedBookstoreRegionId,
            statusId = st.selectedBookstoreStatusId,
            sortId = sortId,
            forceRefresh = false
        )
    }

    fun refreshBookstore() {
        val st = _uiState.value
        loadBookstoreFirstPage(
            platformId = st.selectedBookstorePlatformId,
            tabId = st.selectedBookstoreCategoryId,
            isRank = st.selectedBookstoreTabIsRank,
            regionId = st.selectedBookstoreRegionId,
            statusId = st.selectedBookstoreStatusId,
            sortId = st.selectedBookstoreSortId,
            forceRefresh = true
        )
    }

    private fun loadBookstoreFirstPage(
        platformId: String,
        tabId: String,
        isRank: Boolean,
        regionId: String,
        statusId: String,
        sortId: String,
        forceRefresh: Boolean
    ) {
        bookstoreJob?.cancel()
        _uiState.update {
            it.copy(
                selectedBookstorePlatformId = platformId,
                selectedBookstoreCategoryId = tabId,
                selectedBookstoreTabIsRank = isRank,
                selectedBookstoreRegionId = regionId,
                selectedBookstoreStatusId = statusId,
                selectedBookstoreSortId = sortId,
                bookstoreBooks = emptyList(),
                bookstorePage = 1,
                bookstoreHasMore = false,
                isLoadingBookstore = true,
                isLoadingMoreBookstore = false,
                bookstoreError = null
            )
        }
        bookstoreJob = viewModelScope.launch {
            val res = services.mainstreamBookstoreService.fetchUnifiedTabPage(
                platformId = platformId,
                tabId = tabId,
                isRank = isRank,
                regionId = regionId,
                statusId = statusId,
                sortId = sortId,
                page = 1,
                forceRefresh = forceRefresh
            )
            res.onSuccess { pageResult ->
                _uiState.update { st ->
                    if (st.selectedBookstorePlatformId == platformId &&
                        st.selectedBookstoreCategoryId == tabId &&
                        st.selectedBookstoreTabIsRank == isRank &&
                        st.selectedBookstoreRegionId == regionId &&
                        st.selectedBookstoreStatusId == statusId &&
                        st.selectedBookstoreSortId == sortId
                    ) {
                        st.copy(
                            bookstoreBooks = pageResult.books,
                            bookstorePage = 1,
                            bookstoreHasMore = pageResult.hasMore,
                            isLoadingBookstore = false,
                            bookstoreError = null
                        )
                    } else st
                }
            }.onFailure { err ->
                _uiState.update { st ->
                    if (st.selectedBookstorePlatformId == platformId &&
                        st.selectedBookstoreCategoryId == tabId
                    ) {
                        st.copy(
                            isLoadingBookstore = false,
                            bookstoreError = err.message ?: "书城加载失败，请重试"
                        )
                    } else st
                }
            }
        }
    }

    fun loadMoreBookstorePage() {
        val st = _uiState.value
        if (st.selectedBookstoreTabIsRank || st.isLoadingBookstore || st.isLoadingMoreBookstore || !st.bookstoreHasMore) return
        val nextPage = st.bookstorePage + 1
        val platformId = st.selectedBookstorePlatformId
        val tabId = st.selectedBookstoreCategoryId
        val regionId = st.selectedBookstoreRegionId
        val statusId = st.selectedBookstoreStatusId
        val sortId = st.selectedBookstoreSortId
        _uiState.update { it.copy(isLoadingMoreBookstore = true) }
        bookstoreJob = viewModelScope.launch {
            val res = services.mainstreamBookstoreService.fetchUnifiedTabPage(
                platformId = platformId,
                tabId = tabId,
                isRank = false,
                regionId = regionId,
                statusId = statusId,
                sortId = sortId,
                page = nextPage,
                forceRefresh = false
            )
            res.onSuccess { pageResult ->
                _uiState.update { cur ->
                    if (cur.selectedBookstorePlatformId == platformId &&
                        cur.selectedBookstoreCategoryId == tabId &&
                        !cur.selectedBookstoreTabIsRank &&
                        cur.selectedBookstoreRegionId == regionId &&
                        cur.selectedBookstoreStatusId == statusId &&
                        cur.selectedBookstoreSortId == sortId
                    ) {
                        val existingTitles = cur.bookstoreBooks.map { it.title }.toHashSet()
                        val fresh = pageResult.books.filter { existingTitles.add(it.title) }
                        cur.copy(
                            bookstoreBooks = cur.bookstoreBooks + fresh,
                            bookstorePage = nextPage,
                            bookstoreHasMore = pageResult.hasMore && fresh.isNotEmpty(),
                            isLoadingMoreBookstore = false
                        )
                    } else cur
                }
            }.onFailure { err ->
                _uiState.update { cur ->
                    cur.copy(
                        isLoadingMoreBookstore = false,
                        toastMessage = "加载第 $nextPage 页失败：${err.message ?: "网络波动"}"
                    )
                }
            }
        }
    }

    fun selectRankPlatform(platformId: String) {
        val platforms = services.mainstreamRankService.platformsForMedia(_uiState.value.sourceMediaType)
        val platform = platforms.firstOrNull { it.id == platformId } ?: return
        val firstBoard = platform.subBoards.firstOrNull() ?: return
        if (_uiState.value.selectedRankPlatformId == platform.id &&
            _uiState.value.selectedRankBoardId == firstBoard.id &&
            _uiState.value.mainstreamRankBooks.isNotEmpty()
        ) return
        loadMainstreamRank(platform.id, firstBoard.id, forceRefresh = false)
    }

    fun selectRankSubBoard(boardId: String) {
        val platformId = _uiState.value.selectedRankPlatformId
        if (_uiState.value.selectedRankBoardId == boardId && _uiState.value.mainstreamRankBooks.isNotEmpty()) return
        loadMainstreamRank(platformId, boardId, forceRefresh = false)
    }

    fun refreshMainstreamRank() {
        loadMainstreamRank(_uiState.value.selectedRankPlatformId, _uiState.value.selectedRankBoardId, forceRefresh = true)
    }

    private fun loadMainstreamRank(platformId: String, boardId: String, forceRefresh: Boolean) {
        rankJob?.cancel()
        val cached = if (!forceRefresh) services.mainstreamRankService.peekCached(platformId, boardId) else null
        _uiState.update {
            it.copy(
                selectedRankPlatformId = platformId,
                selectedRankBoardId = boardId,
                mainstreamRankBooks = cached ?: emptyList(),
                isLoadingMainstreamRank = cached == null,
                mainstreamRankError = null
            )
        }
        rankJob = viewModelScope.launch {
            val result = services.mainstreamRankService.fetchRankBooks(platformId, boardId, forceRefresh)
            result.onSuccess { books ->
                _uiState.update { st ->
                    if (st.selectedRankPlatformId == platformId && st.selectedRankBoardId == boardId) {
                        st.copy(
                            mainstreamRankBooks = books,
                            isLoadingMainstreamRank = false,
                            mainstreamRankError = null
                        )
                    } else st
                }
            }.onFailure { err ->
                _uiState.update { st ->
                    if (st.selectedRankPlatformId == platformId && st.selectedRankBoardId == boardId) {
                        st.copy(
                            isLoadingMainstreamRank = false,
                            mainstreamRankError = err.message ?: "榜单加载失败，请稍后重试或切回我的书源发现"
                        )
                    } else st
                }
            }
        }
    }

    fun openRankBookMatcher(book: MainstreamRankBook) {
        rankMatchJob?.cancel()
        _uiState.update {
            it.copy(
                matchingRankBook = book,
                rankMatchSnapshot = null,
                isMatchingRankBook = true
            )
        }
        runRankBookMatcher(book = book, targetGreenCount = 6, resumeOffset = 0, existing = emptyList())
    }

    fun resumeRankBookMatcher() {
        val book = _uiState.value.matchingRankBook ?: return
        val snap = _uiState.value.rankMatchSnapshot ?: return
        if (!snap.hasMoreSources || _uiState.value.isMatchingRankBook) return
        val nextQuota = snap.verifiedCount + 6
        _uiState.update { it.copy(isMatchingRankBook = true) }
        runRankBookMatcher(
            book = book,
            targetGreenCount = nextQuota,
            resumeOffset = snap.nextResumeOffset,
            existing = snap.candidates
        )
    }

    private fun runRankBookMatcher(
        book: MainstreamRankBook,
        targetGreenCount: Int,
        resumeOffset: Int,
        existing: List<VerifiedSourceCandidate>
    ) {
        rankMatchJob?.cancel()
        rankMatchJob = viewModelScope.launch {
            try {
                services.onlineBookService.findVerifiedSourcesForRankBook(
                    target = book,
                    targetGreenCount = targetGreenCount,
                    resumeOffset = resumeOffset,
                    existingCandidates = existing
                ).collect { snap ->
                    _uiState.update { st ->
                        if (st.matchingRankBook == book) {
                            st.copy(
                                rankMatchSnapshot = snap,
                                isMatchingRankBook = !snap.isComplete
                            )
                        } else st
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isMatchingRankBook = false,
                        toastMessage = "验货找源失败：${e.message ?: "请检查网络"}"
                    )
                }
            }
        }
    }

    fun dismissRankBookMatcher() {
        rankMatchJob?.cancel()
        rankMatchJob = null
        _uiState.update {
            it.copy(
                matchingRankBook = null,
                rankMatchSnapshot = null,
                isMatchingRankBook = false
            )
        }
    }

    fun openPrefetchedBookDetail(detail: OnlineBookDetail) {
        detailJob?.cancel()
        // 顺手把同轮验货出的其他绿源挂入 alternateSources，加入书架时直接复用、免去重复后台搜源耗电
        val verifiedSiblings = _uiState.value.rankMatchSnapshot?.candidates
            .orEmpty()
            .filter {
                it.status == com.luminaread.app.core.source.VerifiedSourceStatus.VERIFIED &&
                    !(it.item.sourceUrl == detail.item.sourceUrl && it.item.bookUrl == detail.item.bookUrl)
            }
            .map { it.item.copy(alternateSources = emptyList()) }
        val mergedAlts = (detail.item.alternateSources + verifiedSiblings)
            .distinctBy { it.sourceUrl to it.bookUrl }
        val enrichedDetail = detail.copy(item = detail.item.copy(alternateSources = mergedAlts))
        // 保留 matchingRankBook 与 rankMatchSnapshot，退出详情页时自动回到已验货书源列表，无需重新扫描
        _uiState.update { it.copy(isLoadingDetail = false, selectedBookDetail = enrichedDetail) }

        // 若该详情来自极速验货（仅抓取多页目录第 1 页），后台静默补全完整目录，丝滑无缝升级
        if (enrichedDetail.tocIncomplete) {
            detailJob = viewModelScope.launch {
                val full = services.onlineBookService.getBookDetail(enrichedDetail.item).getOrNull() ?: return@launch
                if (full.chapters.size > enrichedDetail.chapters.size) {
                    val upgraded = full.copy(
                        item = enrichedDetail.item.copy(tocUrl = full.item.tocUrl ?: enrichedDetail.item.tocUrl),
                        tocIncomplete = false
                    )
                    _uiState.update { cur ->
                        val active = cur.selectedBookDetail
                        if (active != null &&
                            active.item.sourceUrl == upgraded.item.sourceUrl &&
                            active.item.bookUrl == upgraded.item.bookUrl
                        ) {
                            cur.copy(selectedBookDetail = upgraded)
                        } else cur
                    }
                }
            }
        }
    }

    fun loadExploreFeed(forceRefresh: Boolean = false, page: Int = 1) {
        if (!forceRefresh && _uiState.value.exploreBooks.isNotEmpty() && page == 1) return
        val mediaType = _uiState.value.sourceMediaType
        val enabledCount = _uiState.value.sources.count { it.enabled && it.bookSourceType == mediaType }
        if (enabledCount == 0) {
            _uiState.update {
                it.copy(
                    exploreBooks = emptyList(),
                    exploreCategories = emptyList(),
                    standardChannels = emptyList(),
                    explorePrimaryGroups = emptyList(),
                    selectedPrimaryGroupId = EXPLORE_ALL_KEY,
                    selectedSubChannelId = null,
                    isLoadingExplore = false
                )
            }
            return
        }
        val cacheKey = "explore|$mediaType|$EXPLORE_ALL_KEY|$page"
        val cacheLookup = if (!forceRefresh) {
            services.onlineBookService.exploreCacheStore?.read(cacheKey)
        } else null
        if (cacheLookup != null) {
            val cachedCats = cacheLookup.payload.categories.map { it.toModel() }
            val cachedGroups = ExploreCategoryNormalizer.buildPrimaryGroups(cachedCats, mediaType)
            val cachedChannels = cachedGroups.flatMap { it.subChannels }
            _uiState.update {
                it.copy(
                    exploreBooks = cacheLookup.payload.books,
                    exploreCategories = cachedCats,
                    explorePrimaryGroups = cachedGroups,
                    standardChannels = cachedChannels,
                    activeExploreSourceNames = cacheLookup.payload.activeSourceNames,
                    selectedExploreCategoryKey = EXPLORE_ALL_KEY,
                    selectedPrimaryGroupId = EXPLORE_ALL_KEY,
                    selectedSubChannelId = null,
                    explorePage = page,
                    exploreFromCache = true,
                    isLoadingExplore = !cacheLookup.isFresh
                )
            }
            if (cacheLookup.isFresh && cacheLookup.payload.books.isNotEmpty()) {
                return
            }
        }

        exploreJob?.cancel()
        if (cacheLookup == null) {
            _uiState.update {
                it.copy(
                    isLoadingExplore = true,
                    exploreFromCache = false,
                    selectedExploreCategoryKey = EXPLORE_ALL_KEY,
                    selectedPrimaryGroupId = EXPLORE_ALL_KEY,
                    selectedSubChannelId = null,
                    explorePage = page,
                    exploreBooks = if (page == 1) emptyList() else it.exploreBooks
                )
            }
        }
        exploreJob = viewModelScope.launch {
            var latestBooks = emptyList<OnlineBookItem>()
            var latestCats = emptyList<ExploreCategory>()
            var latestSources = emptyList<String>()
            try {
                services.onlineBookService.loadCuratedExploreFeed(page = page, bookSourceType = mediaType).collect { res ->
                    val primaryGroups = ExploreCategoryNormalizer.buildPrimaryGroups(res.categories, mediaType)
                    val stdChannels = primaryGroups.flatMap { it.subChannels }
                    if (res.books.isNotEmpty()) latestBooks = res.books
                    if (res.categories.isNotEmpty()) latestCats = res.categories
                    if (res.activeSourceNames.isNotEmpty()) latestSources = res.activeSourceNames
                    _uiState.update { st ->
                        st.copy(
                            exploreBooks = if (res.books.isNotEmpty() || (page == 1 && cacheLookup == null)) res.books else st.exploreBooks,
                            exploreCategories = if (res.categories.isNotEmpty() || res.books.isEmpty()) res.categories else st.exploreCategories,
                            explorePrimaryGroups = if (primaryGroups.isNotEmpty() || res.categories.isEmpty()) primaryGroups else st.explorePrimaryGroups,
                            standardChannels = if (stdChannels.isNotEmpty() || res.categories.isEmpty()) stdChannels else st.standardChannels,
                            activeExploreSourceNames = if (res.activeSourceNames.isNotEmpty()) res.activeSourceNames else st.activeExploreSourceNames,
                            exploreFromCache = if (res.books.isNotEmpty()) false else st.exploreFromCache
                        )
                    }
                }
                if (latestBooks.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        services.onlineBookService.exploreCacheStore?.write(
                            cacheKey,
                            CachedExplorePayload(
                                savedAtMs = System.currentTimeMillis(),
                                books = latestBooks,
                                categories = latestCats.map { CachedExploreCategory(it.title, it.urlTemplate, it.sourceUrl, it.sourceName) },
                                activeSourceNames = latestSources
                            )
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _uiState.update { it.copy(isLoadingExplore = false) }
            }
        }
    }

    fun selectPrimaryGroup(groupId: String) {
        if (groupId == EXPLORE_ALL_KEY) {
            loadExploreFeed(forceRefresh = true, page = 1)
            return
        }
        val group = _uiState.value.explorePrimaryGroups.firstOrNull { it.id == groupId } ?: return
        val currentSub = _uiState.value.selectedSubChannelId
        val targetSub = group.subChannels.firstOrNull { it.id == currentSub } ?: group.subChannels.firstOrNull()
        _uiState.update {
            it.copy(
                selectedPrimaryGroupId = group.id,
                selectedSubChannelId = targetSub?.id
            )
        }
        if (targetSub != null) {
            selectExploreCategory(targetSub.id, page = 1)
        }
    }

    fun selectExploreCategory(categoryKey: String, page: Int = 1) {
        if (categoryKey == EXPLORE_ALL_KEY) {
            loadExploreFeed(forceRefresh = true, page = page)
            return
        }
        val stdChannel = _uiState.value.standardChannels.firstOrNull { it.id == categoryKey }
        if (stdChannel != null) {
            val mediaType = _uiState.value.sourceMediaType
            val chCacheKey = "std|$mediaType|${stdChannel.id}|$page"
            val chCached = services.onlineBookService.exploreCacheStore?.read(chCacheKey)
            exploreJob?.cancel()
            _uiState.update {
                it.copy(
                    selectedExploreCategoryKey = categoryKey,
                    selectedPrimaryGroupId = stdChannel.primaryGroupId.ifBlank { it.selectedPrimaryGroupId },
                    selectedSubChannelId = stdChannel.id,
                    isLoadingExplore = chCached == null || !chCached.isFresh,
                    explorePage = page,
                    exploreFromCache = chCached != null,
                    exploreBooks = chCached?.payload?.books ?: emptyList()
                )
            }
            if (chCached != null && chCached.isFresh && chCached.payload.books.isNotEmpty()) {
                return
            }
            exploreJob = viewModelScope.launch {
                val books = try {
                    withContext(Dispatchers.IO) {
                        services.onlineBookService.fetchStandardChannelBooks(stdChannel, page)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
                val srcNames = stdChannel.categories.take(3).map { c -> c.sourceName }.distinct()
                if (books.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        services.onlineBookService.exploreCacheStore?.write(
                            chCacheKey,
                            CachedExplorePayload(
                                savedAtMs = System.currentTimeMillis(),
                                books = books,
                                activeSourceNames = srcNames
                            )
                        )
                    }
                }
                _uiState.update {
                    it.copy(
                        isLoadingExplore = false,
                        exploreBooks = if (books.isNotEmpty()) books else it.exploreBooks,
                        exploreFromCache = if (books.isNotEmpty()) false else it.exploreFromCache,
                        activeExploreSourceNames = srcNames,
                        toastMessage = if (books.isEmpty() && it.exploreBooks.isEmpty()) "「${stdChannel.title}」暂无数据，可换一批或切按源浏览" else null
                    )
                }
            }
            return
        }
        val cat = _uiState.value.exploreCategories.firstOrNull { it.key == categoryKey } ?: return
        exploreJob?.cancel()
        _uiState.update {
            it.copy(
                selectedExploreCategoryKey = categoryKey,
                isLoadingExplore = true,
                explorePage = page,
                exploreBooks = emptyList()
            )
        }
        exploreJob = viewModelScope.launch {
            val books = try {
                withContext(Dispatchers.IO) {
                    services.onlineBookService.fetchExploreBooks(cat, page)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            _uiState.update {
                it.copy(
                    isLoadingExplore = false,
                    exploreBooks = books,
                    activeExploreSourceNames = listOf(cat.sourceName),
                    toastMessage = if (books.isEmpty()) "该榜单暂无数据，可切换其他分类" else null
                )
            }
        }
    }

    fun refreshExploreNextBatch() {
        val nextPage = (_uiState.value.explorePage % 5) + 1
        selectExploreCategory(_uiState.value.selectedExploreCategoryKey, page = nextPage)
    }

    fun setSearchKeyword(keyword: String) {
        _uiState.update { it.copy(searchKeyword = keyword) }
    }

    fun stopSearch() {
        searchJob?.cancel()
        searchJob = null
        _uiState.update { it.copy(isSearching = false) }
    }

    fun setSelectedSourceTab(tab: Int) {
        val safe = tab.coerceIn(0, 2)
        if (_uiState.value.selectedSourceTab != safe) {
            _uiState.update { it.copy(selectedSourceTab = safe) }
        }
    }

    fun setMallScrolledDown(scrolled: Boolean) {
        if (_uiState.value.mallScrolledDown != scrolled) {
            _uiState.update { it.copy(mallScrolledDown = scrolled) }
        }
    }

    fun saveDirectSearchScroll(index: Int, offset: Int) {
        _uiState.update {
            if (it.directSearchScrollIndex == index && it.directSearchScrollOffset == offset) it
            else it.copy(directSearchScrollIndex = index, directSearchScrollOffset = offset)
        }
    }

    fun saveMallScroll(index: Int, offset: Int) {
        _uiState.update {
            if (it.mallScrollIndex == index && it.mallScrollOffset == offset) it
            else it.copy(mallScrollIndex = index, mallScrollOffset = offset)
        }
    }

    fun searchBooks(forceRefresh: Boolean = true) {
        val keyword = _uiState.value.searchKeyword.trim()
        if (keyword.isEmpty()) return
        recordSearchHistory(keyword)
        searchJob?.cancel()
        val mediaType = _uiState.value.sourceMediaType
        val exactOnly = _uiState.value.exactMatchOnly
        val group = _uiState.value.searchSourceGroup
        val matchingCount = _uiState.value.sources.count {
            it.enabled && it.bookSourceType == mediaType &&
                (group.isNullOrBlank() || it.bookSourceGroup?.contains(group, ignoreCase = true) == true)
        }
        val enabledTotal = matchingCount
        _uiState.update {
            it.copy(
                searchSessionId = it.searchSessionId + 1L,
                isSearching = true,
                searchResults = emptyList(),
                searchFinishedSources = 0,
                searchTotalSources = enabledTotal,
                searchMatchedSources = 0
            )
        }
        searchJob = viewModelScope.launch {
            try {
                services.onlineBookService.searchBooksStreaming(
                    keyword = keyword,
                    bookSourceType = mediaType,
                    exactMatchOnly = exactOnly,
                    sourceGroup = group,
                    forceRefresh = forceRefresh
                ).collect { snapshot ->
                    _uiState.update {
                        it.copy(
                            searchResults = snapshot.books,
                            searchFinishedSources = snapshot.finishedSources,
                            searchTotalSources = snapshot.totalSources,
                            searchMatchedSources = snapshot.matchedSources
                        )
                    }
                }
                _uiState.update { st ->
                    st.copy(
                        isSearching = false,
                        toastMessage = if (st.searchResults.isEmpty()) "未搜到相关书籍，可尝试一键测速停用失效源" else null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSearching = false,
                        toastMessage = "搜书出错：${e.message ?: "请检查网络"}"
                    )
                }
            }
        }
    }

    fun openBookDetail(item: OnlineBookItem) {
        detailJob?.cancel()
        _uiState.update { it.copy(isLoadingDetail = true, selectedBookDetail = OnlineBookDetail(item)) }
        detailJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                services.onlineBookService.getBookDetail(item)
            }
            result.onSuccess { detail ->
                _uiState.update { it.copy(isLoadingDetail = false, selectedBookDetail = detail) }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingDetail = false,
                        toastMessage = "获取详情失败：${err.message ?: "请重试"}"
                    )
                }
            }
        }
    }

    fun dismissBookDetail() {
        detailJob?.cancel()
        detailJob = null
        _uiState.update { it.copy(selectedBookDetail = null, isLoadingDetail = false) }
    }

    fun addOnlineBookToShelf(
        detail: OnlineBookDetail,
        openReader: ((String) -> Unit)? = null,
        startChapterIndex: Int = 0
    ) {
        val item = detail.item
        val bookId = stableOnlineBookId(item)
        val isComic = item.bookSourceType == 2
        val safeChapterIdx = if (detail.chapters.isNotEmpty()) {
            startChapterIndex.coerceIn(0, detail.chapters.lastIndex)
        } else {
            0
        }
        viewModelScope.launch {
            val existingBook = withContext(Dispatchers.IO) { bookDao.getById(bookId) }
            val autoAdd = services.container.readerPreferences.getSnapshot().globalConfig.autoAddOnlineBookToShelf
            val shouldBeInShelf = openReader == null || existingBook?.isInShelf == true || autoAdd
            val bookDir = File(appContext.filesDir, "books/$bookId").apply { mkdirs() }
            val entity = BookEntity(
                bookId = bookId,
                title = item.name,
                author = item.author,
                description = item.intro.orEmpty(),
                coverPath = item.coverUrl,
                rootDir = bookDir.absolutePath,
                originType = if (isComic) BookOriginType.ONLINE_COMIC.name else BookOriginType.ONLINE.name,
                sourceUrl = item.sourceUrl,
                onlineBookUrl = item.bookUrl,
                groupName = existingBook?.groupName ?: "默认书架",
                chapterCount = detail.chapters.size,
                currentChapterIndex = if (startChapterIndex > 0) safeChapterIdx else (existingBook?.currentChapterIndex ?: safeChapterIdx),
                currentCharOffset = if (startChapterIndex > 0) 0 else (existingBook?.currentCharOffset ?: 0),
                overallProgress = existingBook?.overallProgress ?: 0f,
                totalReadSeconds = existingBook?.totalReadSeconds ?: 0L,
                isFinished = existingBook?.isFinished ?: false,
                isPinned = existingBook?.isPinned ?: false,
                addedAt = existingBook?.addedAt ?: System.currentTimeMillis(),
                lastReadAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                syncKey = existingBook?.syncKey.orEmpty(),
                isInShelf = shouldBeInShelf
            )
            withContext(Dispatchers.IO) {
                if (isComic) {
                    val comicChapters = detail.chapters.mapIndexed { idx, ch ->
                        com.luminaread.app.core.comic.ComicLocalChapter(
                            index = idx,
                            title = ch.title,
                            onlineChapterUrl = ch.url
                        )
                    }
                    com.luminaread.app.core.comic.ComicArchiveParser.saveManifest(
                        appContext,
                        com.luminaread.app.core.comic.ComicManifest(
                            bookId = bookId,
                            title = item.name,
                            author = item.author,
                            coverPath = item.coverUrl,
                            sourceUrl = item.sourceUrl,
                            chapters = comicChapters
                        )
                    )
                }
                bookDao.upsert(entity)
                if (item.alternateSources.isNotEmpty()) {
                    services.onlineBookService.saveBackupSources(
                        bookId = bookId,
                        candidates = item.alternateSources,
                        primarySourceUrl = item.sourceUrl
                    )
                }
            }
            if (!isComic && item.alternateSources.size < 3) {
                viewModelScope.launch(Dispatchers.IO) {
                    runCatching {
                        services.onlineBookService.discoverAndSaveBackupSources(
                            bookId = bookId,
                            title = item.name,
                            author = item.author,
                            primarySourceUrl = item.sourceUrl,
                            mediaType = 0
                        )
                    }
                }
            }
            if (detail.tocIncomplete) {
                viewModelScope.launch(Dispatchers.IO) {
                    runCatching {
                        val full = services.onlineBookService.getBookDetail(item).getOrNull() ?: return@runCatching
                        if (full.chapters.size > detail.chapters.size) {
                            if (isComic) {
                                val comicChapters = full.chapters.mapIndexed { idx, ch ->
                                    com.luminaread.app.core.comic.ComicLocalChapter(
                                        index = idx,
                                        title = ch.title,
                                        onlineChapterUrl = ch.url
                                    )
                                }
                                com.luminaread.app.core.comic.ComicArchiveParser.saveManifest(
                                    appContext,
                                    com.luminaread.app.core.comic.ComicManifest(
                                        bookId = bookId,
                                        title = item.name,
                                        author = item.author,
                                        coverPath = item.coverUrl,
                                        sourceUrl = item.sourceUrl,
                                        chapters = comicChapters
                                    )
                                )
                            }
                            bookDao.updateOnlineUpdateInfo(
                                bookId = bookId,
                                chapterCount = full.chapters.size,
                                unreadNewChapters = 0,
                                lastCheckedAt = System.currentTimeMillis(),
                                updatedAt = System.currentTimeMillis()
                            )
                        }
                    }
                }
            }
            val msg = when {
                openReader == null -> "已加入书架《${item.name}》"
                !shouldBeInShelf -> "已进入试读模式（暂不加入书架）"
                isComic -> "已加入书架，正在打开漫画"
                else -> "已加入书架，正在打开在线阅读"
            }
            _uiState.update { it.copy(toastMessage = msg) }
            openReader?.invoke(bookId)
        }
    }

    fun cancelDownload() {
        services.globalDownloadManager.cancel()
        _uiState.update { it.copy(toastMessage = "已取消下载任务") }
    }

    fun downloadAsEpub(detail: OnlineBookDetail) {
        services.globalDownloadManager.startEpubDownload(detail) { msg ->
            _uiState.update { it.copy(toastMessage = msg) }
        }
    }

    fun clearCompletedDownload() {
        services.globalDownloadManager.clearCompleted()
    }

    fun consumeToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    private fun stableOnlineBookId(item: OnlineBookItem): String {
        val raw = "${item.sourceUrl}::${item.bookUrl}"
        val digest = MessageDigest.getInstance("SHA-1").digest(raw.toByteArray(Charsets.UTF_8))
        return "online_" + digest.take(8).joinToString("") { "%02x".format(it) }
    }
}

@kotlinx.serialization.Serializable
data class WebArticleChapterMeta(
    val index: Int,
    val title: String,
    val url: String,
    val prevUrl: String? = null,
    val nextUrl: String? = null,
    val tocUrl: String? = null
)

private fun queryUriFileName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
}
