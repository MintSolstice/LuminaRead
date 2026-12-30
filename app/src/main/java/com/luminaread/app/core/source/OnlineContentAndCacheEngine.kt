package com.luminaread.app.core.source

import com.luminaread.app.core.comic.ComicArchiveParser
import com.luminaread.app.core.comic.ComicPageImage
import com.luminaread.app.core.model.BookSourceRule
import com.luminaread.app.core.model.ChapterBlock
import com.luminaread.app.core.model.OnlineBookDetail
import com.luminaread.app.core.model.OnlineBookItem
import com.luminaread.app.core.model.OnlineChapterItem
import com.luminaread.app.core.model.ParsedBook
import com.luminaread.app.core.model.SelfHealChapterResult
import com.luminaread.app.data.db.BookBackupSourceEntity
import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.data.db.ChapterCacheEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 详情与目录抓取、备用源自愈换源、正文/漫画抓取、离线缓存与 EPUB 导出内部引擎。
 * 由 [OnlineBookService] 门面统一暴露公开 API。
 */
internal class OnlineContentAndCacheEngine(
    private val service: OnlineBookService
) {
    suspend fun saveBackupSources(
        bookId: String,
        candidates: List<OnlineBookItem>,
        primarySourceUrl: String,
        maxCount: Int = OnlineBookService.MAX_BACKUP_SOURCES_PER_BOOK
    ): Int = withContext(Dispatchers.IO) {
        val dao = service.bookBackupSourceDao ?: return@withContext 0
        val filtered = candidates
            .filter { it.sourceUrl.isNotBlank() && it.bookUrl.isNotBlank() && it.sourceUrl != primarySourceUrl }
            .distinctBy { it.sourceUrl to it.bookUrl }
        if (filtered.isEmpty()) return@withContext 0
        val speedMap = service.bookSourceDao.getAllSummaries().associateBy({ it.bookSourceUrl }, { it.respondTime })
        val now = System.currentTimeMillis()
        val entries = filtered
            .sortedBy { speedMap[it.sourceUrl] ?: 180_000L }
            .take(maxCount)
            .mapIndexed { idx, item ->
                BookBackupSourceEntity(
                    bookId = bookId,
                    sourceUrl = item.sourceUrl,
                    sourceName = item.sourceName.ifBlank { "备用源" },
                    bookUrl = item.bookUrl,
                    latestChapter = item.latestChapter,
                    chapterCount = 0,
                    respondTime = speedMap[item.sourceUrl] ?: 180_000L,
                    priority = maxCount - idx,
                    lastSyncedAt = now
                )
            }
        dao.upsertAll(entries)
        entries.size
    }

    suspend fun discoverAndSaveBackupSources(
        bookId: String,
        title: String,
        author: String,
        primarySourceUrl: String,
        mediaType: Int = 0
    ): Int = withContext(Dispatchers.IO) {
        val dao = service.bookBackupSourceDao ?: return@withContext 0
        if (dao.countForBook(bookId) >= 2) return@withContext 0
        val discovered = mutableListOf<OnlineBookItem>()
        withTimeoutOrNull(8_000L) {
            service.searchAlternativeSourcesForBook(title, author, mediaType).collect { list ->
                val filtered = list.filter { it.sourceUrl != primarySourceUrl }
                    .distinctBy { it.sourceUrl }
                if (filtered.size > discovered.size) {
                    discovered.clear()
                    discovered.addAll(filtered)
                }
                if (discovered.size >= 4) {
                    throw kotlinx.coroutines.CancellationException("collected_enough_backups")
                }
            }
        }
        saveBackupSources(bookId, discovered, primarySourceUrl)
    }

    private suspend fun getBackupChaptersCached(
        backup: BookBackupSourceEntity,
        mediaType: Int = 0
    ): List<OnlineChapterItem> {
        val now = System.currentTimeMillis()
        service.backupTocCache[backup.bookUrl]?.let { (ts, cached) ->
            if (now - ts in 0..OnlineBookService.BACKUP_TOC_CACHE_TTL_MS && cached.isNotEmpty()) return cached
        }
        val item = OnlineBookItem(
            sourceUrl = backup.sourceUrl,
            sourceName = backup.sourceName,
            bookUrl = backup.bookUrl,
            name = "",
            bookSourceType = mediaType
        )
        val detail = withTimeoutOrNull(OnlineBookService.TOC_VERIFY_TIMEOUT_MS) {
            getBookDetail(item).getOrNull()
        } ?: return emptyList()
        val chapters = detail.chapters.filterNot { it.isVolume }
        if (chapters.isNotEmpty()) {
            service.backupTocCache[backup.bookUrl] = now to chapters
        }
        return chapters
    }

    /**
     * 多源无感自愈正文拉取：
     * 1. 若章节本身已带 overrideSourceUrl（断更续接章），直接用对应备源抓取；
     * 2. 否则先读缓存/主源并经 ChapterQualityChecker 体检；
     * 3. 失败或体检不通过（缺字/短章/防盗占位/乱码）时，静默从本书绑定的备用源按速度依次对齐补全并回写缓存。
     */
    suspend fun getChapterContentSelfHealing(
        bookId: String,
        book: OnlineBookItem,
        chapter: OnlineChapterItem,
        checkAntiTheft: Boolean = true
    ): Result<SelfHealChapterResult> = withContext(Dispatchers.IO) {
        val effectiveBook = if (!chapter.overrideSourceUrl.isNullOrBlank() && !chapter.overrideBookUrl.isNullOrBlank()) {
            book.copy(
                sourceUrl = chapter.overrideSourceUrl,
                sourceName = chapter.overrideSourceName ?: book.sourceName,
                bookUrl = chapter.overrideBookUrl
            )
        } else {
            book
        }

        fun isContentAcceptable(text: String): Boolean {
            if (text.isBlank()) return false
            if (!ChapterQualityChecker.evaluate(chapter.title, text).isHealthy) return false
            if (checkAntiTheft && com.luminaread.app.core.reader.TextPurifierAndFormatter.detectAntiTheftOrCorrupted(text) != null) {
                return false
            }
            return true
        }

        val dbCached = runCatching { service.chapterCacheDao.getChapter(bookId, chapter.index) }.getOrNull()
        if (dbCached != null && isContentAcceptable(dbCached.plainText)) {
            return@withContext Result.success(SelfHealChapterResult(content = dbCached.plainText))
        }

        val primaryResult = runCatching {
            val source = service.resolveSource(effectiveBook.sourceUrl)
                ?: throw IllegalStateException("未找到对应书源：${effectiveBook.sourceName}")
            fetchChapterLive(source, chapter)
        }
        val primaryText = primaryResult.getOrNull().orEmpty()
        if (isContentAcceptable(primaryText)) {
            persistChapterCacheIfBookExists(bookId, chapter, primaryText)
            return@withContext Result.success(
                SelfHealChapterResult(
                    content = primaryText,
                    healedFromSourceName = chapter.overrideSourceName
                )
            )
        }

        // 主源拉取失败或命中防盗章/乱码体检不通过：按速度依次尝试备用源无感自愈
        val backups = service.bookBackupSourceDao?.getForBook(bookId).orEmpty()
            .filter { it.sourceUrl != effectiveBook.sourceUrl }
            .take(4)
        for (backup in backups) {
            val backupChapters = runCatching { getBackupChaptersCached(backup, effectiveBook.bookSourceType) }.getOrDefault(emptyList())
            if (backupChapters.isEmpty()) continue
            val matchedIdx = OnlineBookService.matchChapterIndex(chapter.title, chapter.index, backupChapters)
            val matchedCh = backupChapters.getOrNull(matchedIdx) ?: continue
            val backupSource = service.resolveSource(backup.sourceUrl) ?: continue
            val healedText = withTimeoutOrNull(OnlineBookService.CHAPTER_TIMEOUT_MS) {
                runCatching { fetchChapterLive(backupSource, matchedCh) }.getOrNull()
            }.orEmpty()
            if (isContentAcceptable(healedText)) {
                persistChapterCacheIfBookExists(bookId, chapter, healedText)
                return@withContext Result.success(
                    SelfHealChapterResult(
                        content = healedText,
                        healedFromSourceName = backup.sourceName
                    )
                )
            }
        }

        // 备源均失败时，如主源仍有文本（例如作者短公告），温和降级返回避免白屏
        if (primaryText.isNotBlank()) {
            persistChapterCacheIfBookExists(bookId, chapter, primaryText)
            return@withContext Result.success(SelfHealChapterResult(content = primaryText))
        }
        if (dbCached != null && dbCached.plainText.isNotBlank()) {
            return@withContext Result.success(SelfHealChapterResult(content = dbCached.plainText))
        }
        Result.failure(primaryResult.exceptionOrNull() ?: IllegalStateException("本章抓取失败且暂无可用备用源"))
    }

    /**
     * 断更自动续接：检查前 2 条高速备源，若其最新目录超出主源末尾，自动拼接带 overrideSource 的后续章节。
     */
    suspend fun mergeExtendedChaptersFromBackups(
        bookId: String,
        primaryChapters: List<OnlineChapterItem>
    ): List<OnlineChapterItem> = withContext(Dispatchers.IO) {
        if (primaryChapters.isEmpty()) return@withContext primaryChapters
        val backups = service.bookBackupSourceDao?.getForBook(bookId).orEmpty().take(2)
        if (backups.isEmpty()) return@withContext primaryChapters
        val lastPrimary = primaryChapters.lastOrNull { !it.isVolume } ?: return@withContext primaryChapters

        val bestExtension = coroutineScope {
            backups.map { backup ->
                async(Dispatchers.IO) {
                    val bChapters = withTimeoutOrNull(4_000L) {
                        runCatching { getBackupChaptersCached(backup, 0) }.getOrDefault(emptyList())
                    }.orEmpty()
                    if (bChapters.size <= primaryChapters.count { !it.isVolume }) return@async emptyList<OnlineChapterItem>()
                    val matchIdx = OnlineBookService.matchChapterIndex(lastPrimary.title, primaryChapters.lastIndex, bChapters)
                    val matchTitleNorm = OnlineBookService.normalizeChapterTitle(bChapters.getOrNull(matchIdx)?.title.orEmpty())
                    val lastTitleNorm = OnlineBookService.normalizeChapterTitle(lastPrimary.title)
                    val reliableMatch = matchTitleNorm.isNotEmpty() && lastTitleNorm.isNotEmpty() &&
                        (matchTitleNorm == lastTitleNorm || matchTitleNorm.contains(lastTitleNorm) || lastTitleNorm.contains(matchTitleNorm))
                    if (!reliableMatch) return@async emptyList<OnlineChapterItem>()
                    val extras = bChapters.drop(matchIdx + 1)
                    if (extras.isEmpty()) return@async emptyList<OnlineChapterItem>()
                    extras.mapIndexed { offset, ch ->
                        ch.copy(
                            index = primaryChapters.size + offset,
                            overrideSourceUrl = backup.sourceUrl,
                            overrideSourceName = backup.sourceName,
                            overrideBookUrl = backup.bookUrl
                        )
                    }
                }
            }.awaitAll()
        }.maxByOrNull { it.size }.orEmpty()

        if (bestExtension.isEmpty()) primaryChapters else primaryChapters + bestExtension
    }

    /**
     * 零书源纯 HTTP 网页净化抓取（100% 零 WebView）。
     */
    suspend fun purifyWebArticle(rawUrl: String): Result<PurifiedWebArticle> = withContext(Dispatchers.IO) {
        val cleanUrl = WebArticlePurifier.extractFirstHttpUrl(rawUrl)
            ?: return@withContext Result.failure(IllegalArgumentException("未识别到有效的 http/https 链接"))
        runCatching {
            val req = Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", OnlineBookService.DEFAULT_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .get()
                .build()
            val html = service.sourceClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("网页请求失败（HTTP ${resp.code}）")
                }
                val bytes = resp.body.bytes()
                OnlineBookService.decodeResponseBytes(bytes, resp.header("Content-Type"), null)
            }
            val article = WebArticlePurifier.purifyPage(html, cleanUrl)
            if (article.plainText.isBlank()) {
                throw IllegalStateException("未能从该页面提取到正文（可能为纯动态渲染页）")
            }
            article
        }
    }

    /**
     * 书架在线书单本追更检查：拉取最新目录并尝试合并备源断更续接章。
     */
    suspend fun checkOnlineBookLatestChapters(book: BookEntity): Result<List<OnlineChapterItem>> =
        withContext(Dispatchers.IO) {
            val sUrl = book.sourceUrl?.takeIf { it.isNotBlank() }
                ?: return@withContext Result.failure(IllegalStateException("缺少书源地址"))
            val bUrl = book.onlineBookUrl?.takeIf { it.isNotBlank() }
                ?: return@withContext Result.failure(IllegalStateException("缺少书籍地址"))
            val isComic = book.originType == com.luminaread.app.core.model.BookOriginType.ONLINE_COMIC.name
            val item = OnlineBookItem(
                sourceUrl = sUrl,
                sourceName = "在线书源",
                bookUrl = bUrl,
                name = book.title,
                author = book.author,
                bookSourceType = if (isComic) 2 else 0
            )
            getBookDetail(item).map { detail ->
                if (isComic) detail.chapters else mergeExtendedChaptersFromBackups(book.bookId, detail.chapters)
            }
        }

    suspend fun getBookDetail(book: OnlineBookItem): Result<OnlineBookDetail> =
        withContext(Dispatchers.IO) {
            runCatching {
                val source = service.resolveSource(book.sourceUrl)
                    ?: throw IllegalStateException("未找到对应书源：${book.sourceName}")
                val sessionJsBridge = service.buildJsBridge(source)
                getBookDetailInternal(book, source, sessionJsBridge)
            }
        }

    internal suspend fun getBookDetailInternal(
        book: OnlineBookItem,
        source: BookSourceRule,
        sessionJsBridge: RhinoJsBridge,
        maxTocPages: Int = OnlineBookService.MAX_TOC_PAGES,
        httpClient: OkHttpClient = service.sourceClient
    ): OnlineBookDetail {
        val bookBridge = RhinoJsBridge.JsBookBridge(
            name = book.name,
            author = book.author,
            bookUrl = book.bookUrl,
            tocUrl = book.tocUrl ?: book.bookUrl,
            coverUrl = book.coverUrl.orEmpty(),
            intro = book.intro.orEmpty(),
            origin = source.bookSourceUrl,
            originName = source.bookSourceName,
            type = source.bookSourceType
        )
        val infoHtml = service.fetchTextSuspend(book.bookUrl, source, httpClient = httpClient)
            ?: throw IllegalStateException("获取书籍详情页失败")

        val infoRule = source.ruleBookInfo
        val infoAnalyzer = RuleAnalyzer(
            content = infoHtml,
            baseUrl = book.bookUrl,
            source = source,
            jsBridge = sessionJsBridge,
            httpFetcher = { url -> service.fetchText(url, source).orEmpty() },
            prePage = book.bookUrl,
            book = bookBridge
        )

        val infoInitResult: Any? = if (!infoRule?.init.isNullOrBlank()) {
            val initVal = infoAnalyzer.getElements(infoRule.init).firstOrNull()
            initVal
        } else {
            null
        }
        val infoScope: Any = infoInitResult ?: infoHtml
        val scopedAnalyzer = RuleAnalyzer(
            content = infoScope,
            baseUrl = book.bookUrl,
            source = source,
            jsBridge = sessionJsBridge,
            httpFetcher = { url -> service.fetchText(url, source).orEmpty() },
            prePage = book.bookUrl,
            book = bookBridge
        )

        // 封面一致性方案 A：列表/榜单已带有效 http(s) 封面时直接保留，防止详情页换图或抓错广告图；仅缺图时用详情页封面兜底
        val existingValidCover = book.coverUrl?.trim()?.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        }
        val cleanCover = if (existingValidCover != null) {
            existingValidCover
        } else {
            val rawCover = scopedAnalyzer.getString(infoRule?.coverUrl, isUrl = true)
            OnlineBookService.extractInlineUrlHeaders(rawCover, source.bookSourceUrl).first.ifBlank { null }
        }

        val rawIntro = scopedAnalyzer.getString(infoRule?.intro).ifBlank { book.intro.orEmpty() }
        val cleanIntro = OnlineBookService.cleanIntroText(rawIntro).ifBlank { null }
        val rawTocUrl = scopedAnalyzer.getString(infoRule?.tocUrl, isUrl = true)
            .ifBlank { book.tocUrl ?: book.bookUrl }

        val updatedItem = book.copy(
            name = scopedAnalyzer.getString(infoRule?.name).ifBlank { book.name },
            author = service.cleanAuthor(scopedAnalyzer.getString(infoRule?.author)).ifBlank { book.author },
            intro = cleanIntro,
            kind = OnlineBookService.cleanIntroText(scopedAnalyzer.getString(infoRule?.kind)).ifBlank { book.kind.orEmpty() }.ifBlank { null },
            latestChapter = scopedAnalyzer.getString(infoRule?.lastChapter)
                .ifBlank { book.latestChapter.orEmpty() }
                .ifBlank { null },
            coverUrl = cleanCover,
            wordCount = scopedAnalyzer.getString(infoRule?.wordCount)
                .ifBlank { book.wordCount.orEmpty() }
                .ifBlank { null },
            tocUrl = rawTocUrl
        )
        bookBridge.name = updatedItem.name
        bookBridge.author = updatedItem.author
        bookBridge.coverUrl = updatedItem.coverUrl.orEmpty()
        bookBridge.intro = updatedItem.intro.orEmpty()
        bookBridge.tocUrl = rawTocUrl

        // 若 tocUrl 与 bookUrl 相同且 info.init 产出了新的 JSON/节点内容，则直接传递给目录解析
        val tocCachedContent: Any = if (
            rawTocUrl.substringBefore(",{").trim() == book.bookUrl.substringBefore(",{").trim() &&
            infoInitResult != null &&
            (infoInitResult is Map<*, *> || (infoInitResult is String && infoInitResult.trimStart().startsWith("{")))
        ) {
            infoInitResult
        } else {
            infoHtml
        }
        val (tocDisplayUrl, _) = OnlineBookService.extractInlineUrlHeaders(rawTocUrl, source.bookSourceUrl)
        val tocFetchResult = fetchAllTocChapters(
            source = source,
            tocStartUrl = rawTocUrl,
            cachedInfoHtml = infoHtml,
            cachedTocContent = tocCachedContent,
            infoUrl = book.bookUrl,
            jsBridge = sessionJsBridge,
            bookBridge = bookBridge,
            maxPages = maxTocPages,
            httpClient = httpClient
        )

        val reqWebView = LegadoSourceParser.requiresWebView(source)
        var finalChapters = tocFetchResult.chapters
        var isHeuristic = false
        var diagnosticReason: String? = null

        if (finalChapters.isEmpty()) {
            val tocPageHtml = tocFetchResult.firstPageHtml.ifBlank { infoHtml }
            val heuristic = OnlineBookService.extractHeuristicTocChapters(
                html = tocPageHtml,
                baseUrl = tocFetchResult.firstPageUrl.ifBlank { tocDisplayUrl },
                bookUrl = book.bookUrl
            )
            if (heuristic.isNotEmpty()) {
                finalChapters = heuristic
                isHeuristic = true
                diagnosticReason = "原书源规则提取为 0 章，已通过同域名章节集群智能兜底提取 ${heuristic.size} 章"
            } else {
                diagnosticReason = when {
                    reqWebView -> "该书源依赖 WebView（纯引擎暂不支持），请换其他源"
                    !sessionJsBridge.lastError.isNullOrBlank() -> "JS 执行异常：${sessionJsBridge.lastError}"
                    else -> "未解析出目录（可能源站改版、老源规则过时或需登录）"
                }
            }
        }

        return OnlineBookDetail(
            item = updatedItem,
            tocUrl = tocDisplayUrl.ifBlank { rawTocUrl },
            chapters = finalChapters,
            isHeuristicToc = isHeuristic,
            diagnosticReason = diagnosticReason,
            tocIncomplete = tocFetchResult.hasMorePages
        )
    }

    suspend fun getChapterContent(
        book: OnlineBookItem,
        chapter: OnlineChapterItem
    ): Result<String> = withContext(Dispatchers.IO) {
        val bookId = service.computeOnlineBookId(book)
        val memKey = "$bookId:${chapter.index}:${chapter.url}"

        service.memoryChapterCache[memKey]?.let { cached ->
            if (cached.isNotBlank()) return@withContext Result.success(cached)
        }

        val dbCached = runCatching { service.chapterCacheDao.getChapter(bookId, chapter.index) }.getOrNull()
        if (dbCached != null && dbCached.plainText.isNotBlank()) {
            service.memoryChapterCache[memKey] = dbCached.plainText
            return@withContext Result.success(dbCached.plainText)
        }

        runCatching {
            val source = service.resolveSource(book.sourceUrl)
                ?: throw IllegalStateException("未找到对应书源：${book.sourceName}")
            val finalContent = fetchChapterLive(source, chapter)
            service.memoryChapterCache[memKey] = finalContent
            persistChapterCacheIfBookExists(bookId, chapter, finalContent)
            finalContent
        }
    }

    /**
     * 原地离线缓存指定章节至 Room `chapter_cache`（零重书，严格校验落盘成功，支持强制重下与失败章节回传）。
     */
    suspend fun cacheOnlineChaptersToDb(
        bookId: String,
        book: OnlineBookItem,
        chapters: List<OnlineChapterItem>,
        forceOverwrite: Boolean = false,
        onProgress: (current: Int, total: Int, title: String) -> Unit
    ): Result<OnlineBookService.OfflineCacheBatchResult> = withContext(Dispatchers.IO) {
        runCatching {
            val source = service.resolveSource(book.sourceUrl)
                ?: throw IllegalStateException("未找到对应书源：${book.sourceName}")
            val realChapters = chapters.filterNot { it.isVolume }
            val total = realChapters.size
            val semaphore = Semaphore(OnlineBookService.DOWNLOAD_CONCURRENCY)
            val completed = AtomicInteger(0)
            val newlySaved = AtomicInteger(0)
            val skippedExisting = AtomicInteger(0)
            val failedList = java.util.Collections.synchronizedList(mutableListOf<OnlineChapterItem>())

            coroutineScope {
                realChapters.map { ch ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val existing = if (forceOverwrite) null else service.chapterCacheDao.getChapter(bookId, ch.index)
                            if (existing != null && existing.plainText.length >= 60) {
                                skippedExisting.incrementAndGet()
                            } else {
                                val text = fetchChapterWithRetry(source, ch)
                                if (text.isNotBlank()) {
                                    service.memoryChapterCache["$bookId:${ch.index}:${ch.url}"] = text
                                    val persisted = persistChapterCacheIfBookExists(bookId, ch, text)
                                    if (persisted) {
                                        newlySaved.incrementAndGet()
                                    } else {
                                        failedList.add(ch)
                                    }
                                } else {
                                    failedList.add(ch)
                                }
                            }
                            val done = completed.incrementAndGet()
                            onProgress(done, total, ch.title)
                        }
                    }
                }.awaitAll()
            }
            val totalInDb = runCatching { service.chapterCacheDao.countForBook(bookId) }.getOrDefault(newlySaved.get() + skippedExisting.get())
            OnlineBookService.OfflineCacheBatchResult(
                newlySaved = newlySaved.get(),
                skippedExisting = skippedExisting.get(),
                failedChapters = failedList.sortedBy { it.index },
                totalCachedInDb = totalInDb
            )
        }
    }

    suspend fun downloadBookAsEpub(
        book: OnlineBookItem,
        selectedChapters: List<OnlineChapterItem>?,
        onProgress: (current: Int, total: Int, title: String) -> Unit
    ): Result<ParsedBook> = withContext(Dispatchers.IO) {
        runCatching {
            val source = service.resolveSource(book.sourceUrl)
                ?: throw IllegalStateException("未找到对应书源：${book.sourceName}")

            val chaptersToFetch = if (!selectedChapters.isNullOrEmpty()) {
                selectedChapters.filterNot { it.isVolume }
            } else {
                val detail = getBookDetail(book).getOrThrow()
                detail.chapters.filterNot { it.isVolume }
            }
            if (chaptersToFetch.isEmpty()) {
                throw IllegalStateException("目录为空，无法打包")
            }

            val bookId = service.computeOnlineBookId(book)
            val total = chaptersToFetch.size
            val semaphore = Semaphore(OnlineBookService.DOWNLOAD_CONCURRENCY)
            val completedCounter = AtomicInteger(0)

            val fetchedPairs = coroutineScope {
                chaptersToFetch.mapIndexed { orderIdx, chapter ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val memKey = "$bookId:${chapter.index}:${chapter.url}"
                            val text = service.memoryChapterCache[memKey]?.takeIf { it.isNotBlank() }
                                ?: fetchChapterWithRetry(source, chapter)
                            if (text.isNotBlank()) {
                                service.memoryChapterCache[memKey] = text
                            }
                            val done = completedCounter.incrementAndGet()
                            onProgress(done, total, chapter.title)
                            Triple(orderIdx, chapter, text)
                        }
                    }
                }.awaitAll()
            }
                .sortedBy { it.first }
                .filter { it.third.isNotBlank() }
                .map { it.second to it.third }

            if (fetchedPairs.isEmpty()) {
                throw IllegalStateException("所有章节抓取失败，请检查书源连通性")
            }

            val coverBytes = book.coverUrl?.takeIf { it.isNotBlank() }?.let { coverUrl ->
                runCatching { service.fetchBytesSuspend(coverUrl, source) }.getOrNull()
            }

            service.epubPackager.packageOnlineBook(
                book = book,
                chapters = fetchedPairs,
                coverBytes = coverBytes,
                outputFile = null
            ).getOrThrow()
        }
    }

    /**
     * 拉取 Legado `bookSourceType == 2` 在线漫画单话的全部图片链接与防盗链请求头。
     */
    suspend fun fetchComicChapterPages(
        sourceUrl: String,
        chapterUrl: String
    ): Result<List<ComicPageImage>> = withContext(Dispatchers.IO) {
        runCatching {
            val source = service.resolveSource(sourceUrl)
                ?: throw IllegalStateException("未找到对应漫画书源")
            val jsBridge = service.buildJsBridge(source)
            fetchComicChapterPagesInternal(
                source = source,
                chapter = OnlineChapterItem(index = 0, title = "", url = chapterUrl),
                jsBridge = jsBridge
            )
        }
    }

    internal suspend fun fetchComicChapterPagesInternal(
        source: BookSourceRule,
        chapter: OnlineChapterItem,
        jsBridge: RhinoJsBridge,
        maxPages: Int = 50,
        httpClient: OkHttpClient = service.sourceClient
    ): List<ComicPageImage> {
        val contentRule = source.ruleContent
            ?: throw IllegalStateException("漫画书源缺少正文图片规则")

        val baseHeaders = buildMap {
            put("User-Agent", OnlineBookService.DEFAULT_USER_AGENT)
            put("Referer", source.bookSourceUrl.substringBefore('#').trimEnd('/') + "/")
            service.parseHeaderMap(source.header).forEach { (k, v) -> put(k, v) }
        }
        val chapterBridge = RhinoJsBridge.JsChapterBridge(
            title = chapter.title,
            url = chapter.url,
            index = chapter.index,
            isVolume = chapter.isVolume,
            isVip = chapter.isVip,
            isPay = chapter.isPay
        )

        val visited = LinkedHashSet<String>()
        val collectedUrls = LinkedHashSet<String>()
        var nextUrl: String? = chapter.url
        var pageGuard = 0

        while (!nextUrl.isNullOrBlank() && visited.add(nextUrl) && pageGuard < maxPages) {
            pageGuard++
            val pageHtml = service.fetchTextSuspend(nextUrl, source, httpClient = httpClient) ?: break
            val (cleanPageBase, pageInlineHeaders) = OnlineBookService.extractInlineUrlHeaders(nextUrl, source.bookSourceUrl)
            val analyzer = RuleAnalyzer(
                content = pageHtml,
                baseUrl = cleanPageBase.ifBlank { nextUrl },
                source = source,
                jsBridge = jsBridge,
                httpFetcher = { url -> service.fetchText(url, source).orEmpty() },
                chapter = chapterBridge
            )
            val rawChunk = analyzer.getString(contentRule.content)
            val urls = ComicArchiveParser.extractComicImageRawEntries(rawChunk, cleanPageBase.ifBlank { nextUrl })
            for (u in urls) {
                if (pageInlineHeaders.isNotEmpty() && !u.contains(",{") && !u.contains("@Header:", true)) {
                    collectedUrls.add("$u,{\"headers\":${RhinoJsBridge.mapToJson(pageInlineHeaders)}}")
                } else {
                    collectedUrls.add(u)
                }
            }

            val candidateNext = contentRule.nextContentUrl?.let { rule ->
                analyzer.getString(rule, isUrl = true)
            }?.takeIf { it.isNotBlank() && it != nextUrl && it !in visited }
            nextUrl = candidateNext
        }

        if (collectedUrls.isEmpty()) {
            val reason = when {
                LegadoSourceParser.requiresWebView(source) -> "该漫画话需 WebView 动态渲染（纯引擎不支持）"
                !jsBridge.lastError.isNullOrBlank() -> "JS 执行异常：${jsBridge.lastError}"
                else -> "未提取到漫画图片，请尝试切换书源"
            }
            throw IllegalStateException(reason)
        }

        return collectedUrls.mapIndexed { idx, rawUrl ->
            val (cleanUrl, inlineHeaders) = OnlineBookService.extractInlineUrlHeaders(rawUrl, source.bookSourceUrl)
            val mergedHeaders = if (inlineHeaders.isEmpty()) baseHeaders else (baseHeaders + inlineHeaders)
            ComicPageImage(
                index = idx,
                uriOrUrl = cleanUrl,
                headers = mergedHeaders
            )
        }
    }

    /**
     * 离线缓存指定在线漫画话的全部图片（统一使用 `%04d.img` 命名并写 `_complete.json`，彻底杜绝与批量缓存混用翻两遍）。
     */
    suspend fun cacheComicChapterImages(
        bookDir: File,
        chapterIndex: Int,
        pages: List<ComicPageImage>,
        forceOverwrite: Boolean = false,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val cacheDir = File(bookDir, "comic_cache/ch_$chapterIndex").apply { mkdirs() }
            // 清理遗留的旧命名 p_*.jpg 等，避免双份图片重复翻页
            GlobalDownloadManager.cleanupLegacyComicPageFiles(cacheDir)
            val dlClient = service.sourceClient.newBuilder()
                .callTimeout(0, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            var okCount = 0
            pages.forEachIndexed { idx, page ->
                if (!page.uriOrUrl.startsWith("http")) {
                    okCount++
                    onProgress(idx + 1, pages.size)
                    return@forEachIndexed
                }
                val target = File(cacheDir, String.format(java.util.Locale.US, "%04d.img", idx))
                if (forceOverwrite || !target.isFile || target.length() < 128L) {
                    val req = Request.Builder().url(page.uriOrUrl).apply {
                        page.headers.forEach { (k, v) -> header(k, v) }
                    }.get().build()
                    runCatching {
                        dlClient.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) {
                                val bytes = resp.body.bytes()
                                if (bytes.size >= 128) target.writeBytes(bytes)
                            }
                        }
                    }
                }
                if (target.isFile && target.length() >= 128L) okCount++
                onProgress(idx + 1, pages.size)
            }
            GlobalDownloadManager.writeComicCacheManifest(cacheDir, expectedPages = pages.size, savedPages = okCount)
            okCount
        }
    }

    private suspend fun fetchChapterWithRetry(source: BookSourceRule, chapter: OnlineChapterItem): String {
        val first = withTimeoutOrNull(OnlineBookService.CHAPTER_TIMEOUT_MS) {
            runCatching { fetchChapterLive(source, chapter) }.getOrNull()
        }
        if (!first.isNullOrBlank()) return first
        delay(380L)
        return withTimeoutOrNull(OnlineBookService.CHAPTER_TIMEOUT_MS) {
            runCatching { fetchChapterLive(source, chapter) }.getOrNull()
        }.orEmpty()
    }

    internal data class ChapterLiveResult(
        val text: String,
        val hasMorePages: Boolean = false
    )

    internal suspend fun fetchChapterLive(
        source: BookSourceRule,
        chapter: OnlineChapterItem,
        jsBridge: RhinoJsBridge = service.buildJsBridge(source),
        maxPages: Int = OnlineBookService.MAX_CHAPTER_PAGES,
        httpClient: OkHttpClient = service.sourceClient
    ): String = fetchChapterLiveResult(source, chapter, jsBridge, maxPages, httpClient).text

    internal suspend fun fetchChapterLiveResult(
        source: BookSourceRule,
        chapter: OnlineChapterItem,
        jsBridge: RhinoJsBridge = service.buildJsBridge(source),
        maxPages: Int = OnlineBookService.MAX_CHAPTER_PAGES,
        httpClient: OkHttpClient = service.sourceClient
    ): ChapterLiveResult {
        val contentRule = source.ruleContent
            ?: throw IllegalStateException("书源缺少正文解析规则")
        val chapterBridge = RhinoJsBridge.JsChapterBridge(
            title = chapter.title,
            url = chapter.url,
            index = chapter.index,
            isVolume = chapter.isVolume,
            isVip = chapter.isVip,
            isPay = chapter.isPay
        )

        val visitedUrls = LinkedHashSet<String>()
        val combinedParts = mutableListOf<String>()
        var lastPageHtml = ""
        var lastPageBaseUrl = chapter.url
        var nextUrl: String? = chapter.url
        var pageGuard = 0

        while (!nextUrl.isNullOrBlank() && visitedUrls.add(nextUrl) && pageGuard < maxPages) {
            pageGuard++
            val pageHtml = service.fetchTextSuspend(nextUrl, source, httpClient = httpClient) ?: break
            val (cleanBase, _) = OnlineBookService.extractInlineUrlHeaders(nextUrl, source.bookSourceUrl)
            lastPageHtml = pageHtml
            lastPageBaseUrl = cleanBase.ifBlank { nextUrl }
            val analyzer = RuleAnalyzer(
                content = pageHtml,
                baseUrl = lastPageBaseUrl,
                source = source,
                jsBridge = jsBridge,
                httpFetcher = { url -> service.fetchText(url, source).orEmpty() },
                chapter = chapterBridge
            )
            val rawChunk = analyzer.getString(contentRule.content)
            val cleaned = service.normalizeChapterText(rawChunk, contentRule.replaceRegex)
            if (cleaned.isNotBlank()) combinedParts.add(cleaned)

            val candidateNext = contentRule.nextContentUrl?.let { rule ->
                analyzer.getString(rule, isUrl = true)
            }?.takeIf { it.isNotBlank() && it != nextUrl && it !in visitedUrls }
            nextUrl = candidateNext
        }
        val hasMorePages = !nextUrl.isNullOrBlank() && pageGuard >= maxPages

        var finalContent = combinedParts.joinToString("\n\n").trim()
        // 规则提取为空或未通过质量体检时，自动用通用文本密度提取兜底（零 WebView）
        if ((finalContent.isEmpty() || !ChapterQualityChecker.evaluate(chapter.title, finalContent).isHealthy) &&
            lastPageHtml.length >= 400 &&
            !LegadoSourceParser.requiresWebView(source)
        ) {
            val densityExtracted = service.normalizeChapterText(
                WebArticlePurifier.extractBodyText(lastPageHtml, lastPageBaseUrl),
                contentRule.replaceRegex
            )
            if (densityExtracted.isNotBlank() && ChapterQualityChecker.evaluate(chapter.title, densityExtracted).isHealthy) {
                finalContent = densityExtracted
            }
        }
        if (finalContent.isEmpty()) {
            val reason = when {
                LegadoSourceParser.requiresWebView(source) -> "正文需 WebView（纯引擎不支持）"
                !jsBridge.lastError.isNullOrBlank() -> "JS异常：${jsBridge.lastError}"
                else -> "正文提取为空"
            }
            throw IllegalStateException(reason)
        }
        return ChapterLiveResult(text = finalContent, hasMorePages = hasMorePages)
    }

    private data class TocFetchResult(
        val chapters: List<OnlineChapterItem>,
        val firstPageHtml: String,
        val firstPageUrl: String,
        val hasMorePages: Boolean = false
    )

    private suspend fun fetchAllTocChapters(
        source: BookSourceRule,
        tocStartUrl: String,
        cachedInfoHtml: String,
        cachedTocContent: Any = cachedInfoHtml,
        infoUrl: String,
        jsBridge: RhinoJsBridge = service.buildJsBridge(source),
        bookBridge: RhinoJsBridge.JsBookBridge? = null,
        maxPages: Int = OnlineBookService.MAX_TOC_PAGES,
        httpClient: OkHttpClient = service.sourceClient
    ): TocFetchResult {
        val tocRule = source.ruleToc ?: return TocFetchResult(emptyList(), cachedInfoHtml, infoUrl)
        val listRule = tocRule.chapterList ?: return TocFetchResult(emptyList(), cachedInfoHtml, infoUrl)

        val visited = LinkedHashSet<String>()
        val chapters = mutableListOf<OnlineChapterItem>()
        val seenUrls = HashSet<String>()
        var currentUrl: String? = tocStartUrl
        var pageGuard = 0
        var firstPageHtml = cachedInfoHtml
        var firstPageUrl = infoUrl

        val normInfoUrl = infoUrl.substringBefore(",{").trim()

        while (!currentUrl.isNullOrBlank() && visited.add(currentUrl) && pageGuard < maxPages) {
            pageGuard++
            val normCurrent = currentUrl.substringBefore(",{").trim()
            val pageContent: Any = if (pageGuard == 1 && normCurrent == normInfoUrl && !currentUrl.contains(",{")) {
                cachedTocContent
            } else {
                val fetched = service.fetchTextSuspend(currentUrl, source, httpClient = httpClient) ?: break
                if (pageGuard == 1) {
                    firstPageHtml = fetched
                    firstPageUrl = normCurrent.ifBlank { currentUrl }
                }
                fetched
            }
            if (pageGuard == 1 && pageContent is String) {
                firstPageHtml = pageContent
                firstPageUrl = normCurrent.ifBlank { currentUrl }
            }

            // 执行目录前置脚本 preUpdateJs（修复含预处理的书源）
            var effectiveContent: Any = pageContent
            if (!tocRule.preUpdateJs.isNullOrBlank()) {
                val preRes = jsBridge.eval(
                    script = tocRule.preUpdateJs,
                    result = effectiveContent,
                    baseUrl = normCurrent.ifBlank { currentUrl },
                    source = source,
                    prePage = infoUrl,
                    book = bookBridge
                ).getOrNull()
                if (preRes != null && preRes.toString().isNotBlank()) {
                    effectiveContent = preRes
                }
            }

            val analyzer = RuleAnalyzer(
                content = effectiveContent,
                baseUrl = normCurrent.ifBlank { currentUrl },
                source = source,
                jsBridge = jsBridge,
                httpFetcher = { url -> service.fetchText(url, source).orEmpty() },
                prePage = infoUrl,
                book = bookBridge
            )
            val elements = analyzer.getElements(listRule)
            for (el in elements) {
                val rowAnalyzer = RuleAnalyzer(
                    content = el,
                    baseUrl = normCurrent.ifBlank { currentUrl },
                    source = source,
                    jsBridge = jsBridge,
                    httpFetcher = { url -> service.fetchText(url, source).orEmpty() },
                    prePage = infoUrl,
                    book = bookBridge
                )
                var title = rowAnalyzer.getString(tocRule.chapterName)
                val url = rowAnalyzer.getString(tocRule.chapterUrl, isUrl = true)
                val isVolume = !tocRule.isVolume.isNullOrBlank() &&
                    rowAnalyzer.getString(tocRule.isVolume).equals("true", ignoreCase = true)
                val isVip = !tocRule.isVip.isNullOrBlank() &&
                    rowAnalyzer.getString(tocRule.isVip).isNotBlank() &&
                    !rowAnalyzer.getString(tocRule.isVip).equals("false", ignoreCase = true) &&
                    rowAnalyzer.getString(tocRule.isVip) != "0"
                val isPay = !tocRule.isPay.isNullOrBlank() &&
                    rowAnalyzer.getString(tocRule.isPay).isNotBlank() &&
                    !rowAnalyzer.getString(tocRule.isPay).equals("false", ignoreCase = true) &&
                    rowAnalyzer.getString(tocRule.isPay) != "0"
                val updateInfo = rowAnalyzer.getString(tocRule.updateTime).ifBlank { null }

                if (title.isBlank()) continue
                if (!isVolume && (url.isBlank() || !seenUrls.add(url))) continue

                if (!tocRule.formatJs.isNullOrBlank()) {
                    val chBridge = RhinoJsBridge.JsChapterBridge(
                        title = title,
                        url = url,
                        index = chapters.size,
                        isVolume = isVolume,
                        isVip = isVip,
                        isPay = isPay
                    )
                    val formatted = jsBridge.eval(
                        script = tocRule.formatJs,
                        result = title,
                        baseUrl = normCurrent.ifBlank { currentUrl },
                        source = source,
                        prePage = infoUrl,
                        book = bookBridge,
                        chapter = chBridge,
                        extraVars = mapOf("title" to title, "index" to chapters.size)
                    ).getOrNull()?.toString()?.trim()
                    if (!formatted.isNullOrBlank()) title = formatted
                }

                chapters.add(
                    OnlineChapterItem(
                        index = chapters.size,
                        title = title,
                        url = url,
                        isVolume = isVolume,
                        isVip = isVip,
                        isPay = isPay,
                        updateInfo = updateInfo
                    )
                )
            }

            currentUrl = tocRule.nextTocUrl?.let { rule ->
                analyzer.getString(rule, isUrl = true)
            }?.takeIf { it.isNotBlank() && it !in visited }
        }
        val hasMorePages = !currentUrl.isNullOrBlank() && pageGuard >= maxPages
        return TocFetchResult(chapters, firstPageHtml, firstPageUrl, hasMorePages)
    }

    private suspend fun persistChapterCacheIfBookExists(
        bookId: String,
        chapter: OnlineChapterItem,
        plainText: String
    ): Boolean {
        val blocks = plainText.split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { ChapterBlock.Paragraph(text = it) }
        val blocksJson = runCatching { service.json.encodeToString<List<ChapterBlock>>(blocks) }.getOrDefault("[]")
        val entity = ChapterCacheEntity(
            bookId = bookId,
            chapterIndex = chapter.index,
            title = chapter.title,
            blocksJson = blocksJson,
            plainText = plainText,
            charCount = plainText.length
        )
        return runCatching {
            service.chapterCacheDao.upsert(entity)
            true
        }.getOrDefault(false)
    }
}
