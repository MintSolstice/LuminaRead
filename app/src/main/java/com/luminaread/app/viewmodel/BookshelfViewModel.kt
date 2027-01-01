package com.luminaread.app.viewmodel

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.core.model.ChapterBlock
import com.luminaread.app.core.model.ParsedBook
import com.luminaread.app.core.source.PurifiedWebArticle
import com.luminaread.app.core.source.WebArticlePurifier
import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.data.db.ChapterCacheEntity
import com.luminaread.app.data.prefs.ShelfBadgeLevel
import com.luminaread.app.data.prefs.ShelfBoardMaterial
import com.luminaread.app.data.prefs.ShelfDensity
import com.luminaread.app.data.prefs.ShelfHeroStyle
import com.luminaread.app.data.prefs.ShelfLayoutStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class BookshelfViewModel(
    private val appContext: Context,
    private val services: AppServices
) : ViewModel() {

    private val bookDao = services.container.database.bookDao()

    private val _selectedFilter = MutableStateFlow(ShelfFilter.ALL)
    private val _selectedGroup = MutableStateFlow<String?>(null)
    private val _selectedSort = MutableStateFlow(ShelfSort.RECENT)
    private val _searchQuery = MutableStateFlow("")
    private val _isImporting = MutableStateFlow(false)
    private val _importStatusText = MutableStateFlow<String?>(null)
    private val _toastMessage = MutableStateFlow<String?>(null)
    private val _lastImportError = MutableStateFlow<Pair<String, String>?>(null)
    private val _refreshProgress = MutableStateFlow(Triple(false, 0, 0))
    private var refreshUpdatesJob: kotlinx.coroutines.Job? = null
    private val _isPurifyingWebUrl = MutableStateFlow(false)
    private val chapterCacheDao = services.container.database.chapterCacheDao()
    private val webJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val persistedLayoutStyleFlow = services.container.readerPreferences.globalConfigFlow
        .map { it.shelfLayoutStyle }
        .distinctUntilChanged()

    init {
        viewModelScope.launch {
            val snapshot = services.container.readerPreferences.getSnapshot().globalConfig
            val savedSort = runCatching {
                ShelfSort.valueOf(snapshot.shelfSortMode)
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
        persistedLayoutStyleFlow
    ) { filter, group, sort, query, _ ->
        ShelfCriteria(
            filter = filter,
            group = group,
            sort = sort,
            query = query,
            isGridView = true
        )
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

        // 当用户删空/移空当前筛选分组时自动回退至全部，彻底消除「假空书架」卡死
        val effectiveGroup = criteria.group?.takeIf { it in groups }
        if (criteria.group != null && effectiveGroup == null) {
            _selectedGroup.value = null
        }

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
                ShelfFilter.ONLINE -> book.originType == BookOriginType.ONLINE.name ||
                    book.originType == BookOriginType.ONLINE_COMIC.name ||
                    book.originType == BookOriginType.WEB_ARTICLE.name
                ShelfFilter.COMIC -> isComic
            }
            val matchGroup = effectiveGroup == null || book.groupName == effectiveGroup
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
            selectedGroup = effectiveGroup,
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
    }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = BookshelfUiState()
    )

    val recentPreviewBooks: StateFlow<List<BookEntity>> = bookDao.observeRecentPreviews(12)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    fun promotePreviewToShelf(bookId: String, title: String) {
        viewModelScope.launch(Dispatchers.IO) {
            bookDao.setInShelf(bookId, true)
            _toastMessage.value = "已将《$title》加入书架"
        }
    }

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
            withContext(Dispatchers.IO) {
                val allBooks = bookDao.getAll()
                val isSubset = orderedBookIds.size < allBooks.size
                val orderMap = if (isSubset) {
                    // 子筛选/分组态拖拽：只互换当前子集原本占用的槽位顺序，绝不破坏其他分组书籍的全局排位
                    val sortedAll = allBooks.sortedWith(
                        compareBy<BookEntity> { if (it.customOrder > 0) it.customOrder else Int.MAX_VALUE }
                            .thenByDescending { it.lastReadAt }
                            .thenByDescending { it.addedAt }
                    )
                    val subsetSet = orderedBookIds.toHashSet()
                    val slots = sortedAll.mapIndexedNotNull { idx, b ->
                        if (b.bookId in subsetSet) idx + 1 else null
                    }
                    if (slots.size == orderedBookIds.size) {
                        orderedBookIds.mapIndexed { i, id -> id to slots[i] }.toMap()
                    } else {
                        orderedBookIds.mapIndexed { idx, id -> id to (idx + 1) }.toMap()
                    }
                } else {
                    orderedBookIds.mapIndexed { idx, id -> id to (idx + 1) }.toMap()
                }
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
                    services.globalDownloadManager.cancelBook(book.bookId)
                    val syncKey = book.syncKey.ifBlank {
                        com.luminaread.app.core.sync.BookFingerprintMatcher.computeForBook(book)
                    }
                    services.syncEngine.recordDeletionTombstone(
                        com.luminaread.app.core.sync.SyncEntityTypes.BOOK,
                        syncKey
                    )
                    cleanupBookArtifacts(book)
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

    private suspend fun cleanupBookArtifacts(book: BookEntity) {
        services.epubParser.deleteBookFiles(book.bookId)
        com.luminaread.app.core.storage.BookStorageCleaner.purgeBookFiles(
            context = appContext,
            bookId = book.bookId,
            coverPath = book.coverPath,
            syncKey = book.syncKey
        )
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun clearAllFilters() {
        _selectedFilter.value = ShelfFilter.ALL
        _selectedGroup.value = null
        _searchQuery.value = ""
    }

    fun toggleViewMode() {
        viewModelScope.launch {
            services.container.readerPreferences.updateGlobalConfig { current ->
                val entries = ShelfLayoutStyle.entries
                val nextIdx = (entries.indexOf(current.shelfLayoutStyle).coerceAtLeast(0) + 1) % entries.size
                current.copy(shelfLayoutStyle = entries[nextIdx])
            }
        }
    }

    fun setShelfLayoutStyle(style: ShelfLayoutStyle) {
        viewModelScope.launch {
            services.container.readerPreferences.updateGlobalConfig {
                it.copy(shelfLayoutStyle = style)
            }
        }
    }

    fun setShelfDensity(density: ShelfDensity) {
        viewModelScope.launch {
            services.container.readerPreferences.updateGlobalConfig {
                it.copy(shelfDensity = density)
            }
        }
    }

    fun setShelfBoardMaterial(material: ShelfBoardMaterial) {
        viewModelScope.launch {
            services.container.readerPreferences.updateGlobalConfig {
                it.copy(shelfBoardMaterial = material)
            }
        }
    }

    fun setShelfBadgeLevel(level: ShelfBadgeLevel) {
        viewModelScope.launch {
            services.container.readerPreferences.updateGlobalConfig {
                it.copy(shelfBadgeLevel = level)
            }
        }
    }

    fun setShelfHeroStyle(style: ShelfHeroStyle) {
        viewModelScope.launch {
            services.container.readerPreferences.updateGlobalConfig {
                it.copy(shelfHeroStyle = style)
            }
        }
    }

    fun setAmbientShelfCanvas(enabled: Boolean) {
        viewModelScope.launch {
            services.container.readerPreferences.updateGlobalConfig {
                it.copy(ambientShelfCanvas = enabled)
            }
        }
    }

    fun setShowHeroBanner(enabled: Boolean) {
        viewModelScope.launch {
            services.container.readerPreferences.updateGlobalConfig {
                it.copy(showHeroBanner = enabled)
            }
        }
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
                val extractedTextEntry = if (fileName?.endsWith(".zip", ignoreCase = true) == true) {
                    withContext(Dispatchers.IO) { sniffTextBookInsideZip(appContext, uri) }
                } else null
                if (extractedTextEntry != null) {
                    val (extractedFile, extractedName) = extractedTextEntry
                    val textRes = withContext(Dispatchers.IO) {
                        try {
                            services.epubParser.importLocalBook(Uri.fromFile(extractedFile).toString(), extractedName)
                        } finally {
                            runCatching { extractedFile.delete() }
                        }
                    }
                    textRes.onSuccess { parsed ->
                        persistParsedBook(parsed, uri.toString())
                        _toastMessage.value = "已从压缩包导入《${parsed.title}》"
                        if (openAfterImport) onOpened(parsed.bookId)
                    }.onFailure { err ->
                        _lastImportError.value = "压缩包导入失败" to (err.message ?: "无法解析内含文本")
                    }
                    _isImporting.value = false
                    _importStatusText.value = null
                    return@launch
                }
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
                _toastMessage.value = "文件夹中未找到 EPUB、TXT 或 CBZ 漫画书籍"
                return@launch
            }
            var successCount = 0
            files.forEachIndexed { idx, (fileUri, fileName) ->
                _importStatusText.value = "正在导入 (${idx + 1}/${files.size})：$fileName"
                if (com.luminaread.app.core.comic.ComicArchiveParser.isComicFileName(fileName)) {
                    val comicRes = com.luminaread.app.core.comic.ComicArchiveParser.importComicArchive(
                        appContext, fileUri, fileName
                    )
                    comicRes.onSuccess { entity ->
                        withContext(Dispatchers.IO) { bookDao.upsert(entity) }
                        successCount++
                    }
                } else {
                    val result = withContext(Dispatchers.IO) {
                        services.epubParser.importLocalBook(fileUri.toString(), fileName)
                    }
                    result.onSuccess { parsed ->
                        persistParsedBook(parsed, fileUri.toString())
                        successCount++
                    }
                }
            }
            _isImporting.value = false
            _importStatusText.value = null
            val limitHint = if (files.size >= 1000) "（已达单次 1000 本上限，其余文件可分目录再扫）" else ""
            _toastMessage.value = "扫描完成，成功导入 $successCount / ${files.size} 本书籍$limitHint"
        }
    }

    private suspend fun persistParsedBook(parsed: ParsedBook, sourceUri: String) {
        val existing = bookDao.getById(parsed.bookId)
        if (existing != null) {
            // 重导同名本地书时清理旧解析章节缓存，并将当前章索引安全钳制到新目录范围防越界
            chapterCacheDao.deleteForBook(parsed.bookId)
        }
        val maxChIdx = (parsed.spine.size - 1).coerceAtLeast(0)
        val entity = existing?.copy(
            title = parsed.title.ifBlank { existing.title },
            author = parsed.author.ifBlank { existing.author },
            coverPath = parsed.coverPath ?: existing.coverPath,
            rootDir = parsed.rootDir,
            chapterCount = parsed.spine.size,
            currentChapterIndex = existing.currentChapterIndex.coerceIn(0, maxChIdx),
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
                services.globalDownloadManager.cancelBook(book.bookId)
                val syncKey = book.syncKey.ifBlank {
                    com.luminaread.app.core.sync.BookFingerprintMatcher.computeForBook(book)
                }
                services.syncEngine.recordDeletionTombstone(
                    com.luminaread.app.core.sync.SyncEntityTypes.BOOK,
                    syncKey
                )
                cleanupBookArtifacts(book)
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
                    if (dest.length() > 100L) {
                        // 清理该书历史自定义封面图，防止 covers 目录孤儿图片堆积
                        dir.listFiles()?.filter { it.name.startsWith("${book.bookId}_") && it.absolutePath != dest.absolutePath }
                            ?.forEach { runCatching { it.delete() } }
                        dest.absolutePath
                    } else {
                        runCatching { dest.delete() }
                        null
                    }
                }.getOrNull()
            }
            if (savedPath != null) {
                com.luminaread.app.ui.theme.CoverPaletteExtractor.invalidateCover(book.coverPath)
                com.luminaread.app.ui.theme.CoverPaletteExtractor.invalidateCover(savedPath)
                bookDao.update(book.copy(coverPath = savedPath, updatedAt = System.currentTimeMillis()))
                _toastMessage.value = "已更换高清封面"
            } else {
                _toastMessage.value = "封面更换失败"
            }
        }
    }

    fun resetBookCover(book: BookEntity) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val coversDir = File(appContext.filesDir, "covers")
                if (coversDir.isDirectory) {
                    coversDir.listFiles()?.filter { it.name.startsWith("${book.bookId}_") }
                        ?.forEach { runCatching { it.delete() } }
                }
            }
            com.luminaread.app.ui.theme.CoverPaletteExtractor.invalidateCover(book.coverPath)
            bookDao.update(book.copy(coverPath = null, updatedAt = System.currentTimeMillis()))
            _toastMessage.value = "已恢复默认装帧"
        }
    }

    /** v3.3.0 书架强迫症打磨：自由修改任意书籍书名与作者（兼容本地 TXT 乱文件名与在线书修正）。 */
    fun updateBookMetadata(book: BookEntity, newTitle: String, newAuthor: String) {
        val cleanTitle = newTitle.trim()
        if (cleanTitle.isEmpty()) {
            _toastMessage.value = "书名不能为空"
            return
        }
        val cleanAuthor = newAuthor.trim()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                bookDao.update(
                    book.copy(
                        title = cleanTitle,
                        author = cleanAuthor,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
            _toastMessage.value = "已更新《$cleanTitle》"
        }
    }

    /**
     * 书架在线小说/漫画一键批量刷新追更（4 并发）：
     * 检测到新章节时更新 chapterCount 与 unreadNewChapters 小红点（打开该书自动清零）。
     */
    fun cancelRefreshOnlineUpdates() {
        val job = refreshUpdatesJob ?: return
        job.cancel()
        refreshUpdatesJob = null
        _refreshProgress.value = Triple(false, 0, 0)
        _toastMessage.value = "已停止检查更新"
    }

    fun refreshOnlineBooksUpdates() {
        if (_refreshProgress.value.first) return
        refreshUpdatesJob = viewModelScope.launch {
            val onlineBooks = withContext(Dispatchers.IO) { bookDao.getOnlineBooks() }
            if (onlineBooks.isEmpty()) {
                _toastMessage.value = "书架上暂无在线书籍或漫画"
                refreshUpdatesJob = null
                return@launch
            }
            _refreshProgress.value = Triple(true, 0, onlineBooks.size)
            val semaphore = kotlinx.coroutines.sync.Semaphore(4)
            val doneCounter = java.util.concurrent.atomic.AtomicInteger(0)
            val updatedBooksCount = java.util.concurrent.atomic.AtomicInteger(0)
            val totalNewChapters = java.util.concurrent.atomic.AtomicInteger(0)
            val failedBooksCount = java.util.concurrent.atomic.AtomicInteger(0)
            val now = System.currentTimeMillis()
            try {
                withContext(Dispatchers.IO) {
                    kotlinx.coroutines.coroutineScope {
                        onlineBooks.map { book ->
                            launch(Dispatchers.IO) {
                                semaphore.acquire()
                                try {
                                    // 单本 12 秒熔断超时，防止死源/超多页目录拖死整批追更
                                    val res = kotlinx.coroutines.withTimeoutOrNull(12_000L) {
                                        services.onlineBookService.checkOnlineBookLatestChapters(book)
                                    }
                                    if (res == null || res.isFailure) {
                                        failedBooksCount.incrementAndGet()
                                    } else {
                                        val chapters = res.getOrDefault(emptyList())
                                        val newCount = chapters.size
                                        val delta = (newCount - book.chapterCount).coerceAtLeast(0)
                                        // 原子累加未读新增章节数，防止追更期间用户进书清零的小红点被旧快照复活
                                        bookDao.incrementOnlineUpdateInfo(
                                            bookId = book.bookId,
                                            chapterCount = maxOf(book.chapterCount, newCount),
                                            delta = delta,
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
                val failed = failedBooksCount.get()
                _toastMessage.value = when {
                    booksUpd > 0 && failed > 0 ->
                        "追更完成：$booksUpd 本有更新（+$chUpd 章），$failed 本检查失败"
                    booksUpd > 0 ->
                        "追更完成：$booksUpd 本有更新（共 +$chUpd 章）"
                    failed > 0 ->
                        "追更完成：${onlineBooks.size - failed} 本已最新，$failed 本源超时或失效"
                    else ->
                        "追更完成：全部 ${onlineBooks.size} 本均已最新"
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                _refreshProgress.value = Triple(false, 0, 0)
                throw ce
            } finally {
                refreshUpdatesJob = null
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
        val existingBook = bookDao.getById(bookId)
        bookDao.upsert(
            existingBook?.copy(
                title = article.title.ifBlank { existingBook.title },
                author = article.siteName.ifBlank { existingBook.author },
                chapterCount = chapters.size,
                totalCharCount = article.plainText.length.toLong(),
                currentChapterIndex = targetChapter.index,
                lastReadAt = now,
                updatedAt = now
            ) ?: BookEntity(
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
        while (queue.isNotEmpty() && visitedDirs < 128 && results.size < 1000) {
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
                            if (lower.endsWith(".epub") ||
                                lower.endsWith(".txt") ||
                                lower.endsWith(".cbz") ||
                                lower.endsWith(".zip") ||
                                mime == "application/epub+zip"
                            ) {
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

    /**
     * 轻量嗅探 `.zip` 压缩包内容：若不含图片但内含 `.epub` 或 `.txt`，自动提取出来交给文本解析器导入，
     * 避免小说 ZIP 压缩包被漫画解析器误报“不包含图片”。
     */
    private fun sniffTextBookInsideZip(context: Context, uri: Uri): Pair<File, String>? = runCatching {
        var hasImages = false
        var candidateTextName: String? = null
        context.contentResolver.openInputStream(uri)?.use { raw ->
            java.util.zip.ZipInputStream(raw).use { zis ->
                var entry = zis.nextEntry
                var count = 0
                while (entry != null && count < 300) {
                    count++
                    if (!entry.isDirectory) {
                        val name = entry.name.substringAfterLast('/')
                        val lower = name.lowercase()
                        if (com.luminaread.app.core.comic.ComicArchiveParser.isImageName(lower)) {
                            hasImages = true
                            break
                        }
                        if (candidateTextName == null && (lower.endsWith(".epub") || lower.endsWith(".txt"))) {
                            candidateTextName = entry.name
                        }
                    }
                    entry = zis.nextEntry
                }
            }
        }
        if (hasImages || candidateTextName == null) return@runCatching null
        val targetEntry = candidateTextName!!
        val cleanName = targetEntry.substringAfterLast('/').ifBlank { "book.txt" }
        val tmpOut = File(context.cacheDir, "zip_extract_${System.currentTimeMillis()}_$cleanName")
        context.contentResolver.openInputStream(uri)?.use { raw ->
            java.util.zip.ZipInputStream(raw).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (entry.name == targetEntry) {
                        tmpOut.outputStream().use { out -> zis.copyTo(out) }
                        break
                    }
                    entry = zis.nextEntry
                }
            }
        }
        if (tmpOut.isFile && tmpOut.length() > 0L) tmpOut to cleanName else {
            runCatching { tmpOut.delete() }
            null
        }
    }.getOrNull()
}
