package com.luminaread.app.core.source

import android.content.Context
import com.luminaread.app.core.comic.ComicArchiveParser
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.core.model.OnlineBookDetail
import com.luminaread.app.core.model.OnlineBookItem
import com.luminaread.app.core.model.OnlineChapterItem
import com.luminaread.app.data.db.BookDao
import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.data.db.ChapterCacheDao
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class QueuedDownloadSummary(
    val id: String,
    val bookId: String?,
    val title: String,
    val modeLabel: String
)

data class GlobalDownloadState(
    val isDownloading: Boolean = false,
    val modeLabel: String = "",
    val bookKey: String? = null,
    val bookId: String? = null,
    val bookTitle: String = "",
    val current: Int = 0,
    val total: Int = 0,
    val chapterTitle: String = "",
    val queuedCount: Int = 0,
    val queuedItems: List<QueuedDownloadSummary> = emptyList(),
    val completedBookId: String? = null,
    val completedBookKey: String? = null,
    val completedBookTitle: String? = null,
    val completedSummary: String? = null,
    val failedChapterCount: Int = 0,
    val canRetryFailed: Boolean = false,
    val errorMessage: String? = null
)

enum class OfflineCacheScope(val label: String) {
    NEXT_50("后 50 章"),
    UNREAD("全部未读章节"),
    ALL("整本书全部章节")
}

private sealed class DownloadQueueTask {
    abstract val taskId: String
    abstract val bookId: String?
    abstract val title: String
    abstract val modeLabel: String
    abstract val onMessage: ((String) -> Unit)?

    data class EpubPackageTask(
        override val taskId: String,
        val detail: OnlineBookDetail,
        override val onMessage: ((String) -> Unit)?
    ) : DownloadQueueTask() {
        override val bookId: String? = null
        override val title: String = detail.item.name
        override val modeLabel: String = "打包 EPUB"
    }

    data class OfflineCacheTask(
        override val taskId: String,
        val book: BookEntity,
        val cacheScope: OfflineCacheScope,
        val forceOverwrite: Boolean = false,
        val explicitChapters: List<OnlineChapterItem>? = null,
        override val onMessage: ((String) -> Unit)?
    ) : DownloadQueueTask() {
        override val bookId: String = book.bookId
        override val title: String = book.title
        override val modeLabel: String = when {
            book.originType == BookOriginType.ONLINE_COMIC.name -> "缓存漫画"
            explicitChapters != null -> "重试失败章"
            forceOverwrite -> "强制重下"
            else -> "离线缓存"
        }
    }
}

private data class FailedRetryPayload(
    val book: BookEntity,
    val chapters: List<OnlineChapterItem>
)

/**
 * 全局多任务离线下载与缓存队列管理器（v2.0.0 全面升级）：
 * - 支持多本书排队依次执行 + 前台通知栏保活（锁屏/切后台不被杀）；
 * - 离线缓存自动将试读书收入书架 (`isInShelf = true`) 并实时回写 `cachedChapterCount`，立刻在「本地·离线」可见；
 * - 严格落盘校验（绝不假阳性跳过或吞错），区分「新下载 / 已存在 / 失败可重试」，支持「强制重新下载」；
 * - 支持失败章节一键重试与在线漫画完整话数缓存计数回写。
 */
class GlobalDownloadManager(
    private val appContext: Context,
    private val bookDao: BookDao,
    private val chapterCacheDao: ChapterCacheDao,
    private val onlineBookServiceProvider: () -> OnlineBookService
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queueLock = Any()
    private val pendingQueue = ArrayDeque<DownloadQueueTask>()
    private var workerJob: Job? = null
    private var activeTask: DownloadQueueTask? = null
    private var lastFailedRetry: FailedRetryPayload? = null

    private val _state = MutableStateFlow(GlobalDownloadState())
    val state: StateFlow<GlobalDownloadState> = _state.asStateFlow()

    init {
        DownloadForegroundService.bindCancelCallback { cancelAll() }
    }

    fun clearCompleted() {
        lastFailedRetry = null
        _state.update {
            if (it.isDownloading) it else GlobalDownloadState()
        }
    }

    fun cancel() {
        cancelAll()
    }

    /**
     * 删书时立即取消该书正在进行或排队中的下载任务，杜绝删后继续写入孤儿缓存文件。
     */
    fun cancelBook(bookId: String) {
        if (bookId.isBlank()) return
        var cancelCurrent = false
        val remaining = synchronized(queueLock) {
            pendingQueue.removeAll { it.bookId == bookId }
            if (activeTask?.bookId == bookId) {
                cancelCurrent = true
                activeTask = null
            }
            snapshotQueueLocked()
        }
        if (lastFailedRetry?.book?.bookId == bookId) {
            lastFailedRetry = null
        }
        if (cancelCurrent) {
            workerJob?.cancel()
            workerJob = null
            if (remaining.isEmpty()) {
                DownloadForegroundService.stop(appContext)
                _state.value = GlobalDownloadState()
            } else {
                _state.value = GlobalDownloadState(queuedCount = remaining.size, queuedItems = remaining)
                ensureWorkerRunning()
            }
        } else {
            _state.update { it.copy(queuedCount = remaining.size, queuedItems = remaining) }
        }
    }

    fun cancelAll() {
        synchronized(queueLock) {
            pendingQueue.clear()
            activeTask = null
        }
        workerJob?.cancel()
        workerJob = null
        lastFailedRetry = null
        DownloadForegroundService.stop(appContext)
        _state.value = GlobalDownloadState()
    }

    fun removeQueuedTask(taskId: String) {
        val snapshot = synchronized(queueLock) {
            pendingQueue.removeAll { it.taskId == taskId }
            snapshotQueueLocked()
        }
        _state.update {
            it.copy(queuedCount = snapshot.size, queuedItems = snapshot)
        }
    }

    fun startEpubDownload(detail: OnlineBookDetail, onMessage: ((String) -> Unit)? = null) {
        val item = detail.item
        val taskId = "epub::${item.sourceUrl}::${item.bookUrl}"
        enqueueTask(
            DownloadQueueTask.EpubPackageTask(
                taskId = taskId,
                detail = detail,
                onMessage = onMessage
            )
        )
    }

    fun startOfflineCacheForBook(
        book: BookEntity,
        cacheScope: OfflineCacheScope,
        forceOverwrite: Boolean = false,
        onMessage: ((String) -> Unit)? = null
    ) {
        val sourceUrl = book.sourceUrl
        val onlineUrl = book.onlineBookUrl
        if (sourceUrl.isNullOrBlank() || (book.originType != BookOriginType.ONLINE_COMIC.name && onlineUrl.isNullOrBlank())) {
            onMessage?.invoke("《${book.title}》已是本地书籍，无需离线缓存")
            return
        }
        val taskId = "cache::${book.bookId}::${cacheScope.name}::$forceOverwrite"
        enqueueTask(
            DownloadQueueTask.OfflineCacheTask(
                taskId = taskId,
                book = book,
                cacheScope = cacheScope,
                forceOverwrite = forceOverwrite,
                onMessage = onMessage
            )
        )
    }

    fun enqueueBatchOfflineCache(
        books: List<BookEntity>,
        cacheScope: OfflineCacheScope = OfflineCacheScope.ALL,
        onMessage: ((String) -> Unit)? = null
    ) {
        val targets = books.filter {
            it.originType == BookOriginType.ONLINE.name || it.originType == BookOriginType.ONLINE_COMIC.name
        }
        if (targets.isEmpty()) {
            onMessage?.invoke("选中的书籍均为本地书，无需离线缓存")
            return
        }
        targets.forEach { book ->
            startOfflineCacheForBook(book, cacheScope, forceOverwrite = false, onMessage = null)
        }
        onMessage?.invoke("已将 ${targets.size} 本在线书加入离线缓存队列")
    }

    fun retryFailedChapters(onMessage: ((String) -> Unit)? = null) {
        val payload = lastFailedRetry ?: run {
            onMessage?.invoke("当前没有可重试的失败章节")
            return
        }
        lastFailedRetry = null
        enqueueTask(
            DownloadQueueTask.OfflineCacheTask(
                taskId = "retry::${payload.book.bookId}::${System.currentTimeMillis()}",
                book = payload.book,
                cacheScope = OfflineCacheScope.ALL,
                forceOverwrite = true,
                explicitChapters = payload.chapters,
                onMessage = onMessage
            )
        )
    }

    fun startEpubDownloadForShelfBook(book: BookEntity, onMessage: ((String) -> Unit)? = null) {
        val sourceUrl = book.sourceUrl ?: return
        val onlineUrl = book.onlineBookUrl ?: return
        val item = OnlineBookItem(
            sourceUrl = sourceUrl,
            sourceName = "",
            bookUrl = onlineUrl,
            name = book.title,
            author = book.author,
            intro = book.description,
            coverUrl = book.coverPath,
            bookSourceType = 0
        )
        startEpubDownload(OnlineBookDetail(item = item), onMessage = onMessage)
    }

    private fun enqueueTask(task: DownloadQueueTask) {
        var addedToBack = false
        val queueSnapshot = synchronized(queueLock) {
            val dupActive = activeTask?.taskId == task.taskId
            val dupQueued = pendingQueue.any { it.taskId == task.taskId }
            if (dupActive || dupQueued) {
                task.onMessage?.invoke("《${task.title}》已在下载队列中")
                return
            }
            if (activeTask != null) {
                addedToBack = true
            }
            pendingQueue.addLast(task)
            snapshotQueueLocked()
        }
        if (addedToBack) {
            _state.update { it.copy(queuedCount = queueSnapshot.size, queuedItems = queueSnapshot) }
            task.onMessage?.invoke("已加入下载队列：《${task.title}》（排队 ${queueSnapshot.size}）")
        }
        ensureWorkerRunning()
    }

    private fun snapshotQueueLocked(): List<QueuedDownloadSummary> =
        pendingQueue.map { QueuedDownloadSummary(it.taskId, it.bookId, it.title, it.modeLabel) }

    private fun ensureWorkerRunning() {
        synchronized(queueLock) {
            if (workerJob?.isActive == true) return
            workerJob = scope.launch {
                try {
                    while (true) {
                        val next: DownloadQueueTask
                        val remaining: List<QueuedDownloadSummary>
                        synchronized(queueLock) {
                            val polled = pendingQueue.removeFirstOrNull()
                            if (polled == null) {
                                activeTask = null
                                break
                            }
                            activeTask = polled
                            next = polled
                            remaining = snapshotQueueLocked()
                        }
                        executeTask(next, remaining)
                    }
                } catch (e: CancellationException) {
                    throw e
                } finally {
                    synchronized(queueLock) { activeTask = null }
                    DownloadForegroundService.stop(appContext)
                }
            }
        }
    }

    private suspend fun executeTask(
        task: DownloadQueueTask,
        remainingQueue: List<QueuedDownloadSummary>
    ) {
        when (task) {
            is DownloadQueueTask.EpubPackageTask -> runEpubTask(task, remainingQueue)
            is DownloadQueueTask.OfflineCacheTask -> {
                if (task.book.originType == BookOriginType.ONLINE_COMIC.name) {
                    runComicCacheTask(task, remainingQueue)
                } else {
                    runNovelCacheTask(task, remainingQueue)
                }
            }
        }
    }

    private suspend fun runEpubTask(
        task: DownloadQueueTask.EpubPackageTask,
        remainingQueue: List<QueuedDownloadSummary>
    ) {
        val detail = task.detail
        val item = detail.item
        val bookKey = "${item.sourceUrl}::${item.bookUrl}"
        _state.value = GlobalDownloadState(
            isDownloading = true,
            modeLabel = task.modeLabel,
            bookKey = bookKey,
            bookTitle = item.name,
            current = 0,
            total = detail.chapters.size,
            chapterTitle = "正在连接书源准备抓取...",
            queuedCount = remainingQueue.size,
            queuedItems = remainingQueue
        )
        DownloadForegroundService.updateProgress(
            appContext,
            title = "打包 EPUB · ${item.name}",
            content = "正在连接书源...",
            current = 0,
            total = detail.chapters.size,
            force = true
        )
        task.onMessage?.invoke("已开始后台打包《${item.name}》")

        val result = onlineBookServiceProvider().downloadBookAsEpub(
            book = item,
            selectedChapters = detail.chapters.ifEmpty { null },
            onProgress = { cur, total, title ->
                _state.update {
                    it.copy(current = cur, total = total, chapterTitle = title)
                }
                DownloadForegroundService.updateProgress(
                    appContext,
                    title = "打包 EPUB · ${item.name}",
                    content = "$cur/$total · $title",
                    current = cur,
                    total = total
                )
            }
        )
        val latestQueue = synchronized(queueLock) { snapshotQueueLocked() }
        result.onSuccess { parsed ->
            val existingOnline = runCatching {
                bookDao.findByOnlineUrl(item.bookUrl, BookOriginType.ONLINE.name)
            }.getOrNull()
            val entity = BookEntity(
                bookId = parsed.bookId,
                title = parsed.title.ifBlank { item.name },
                author = parsed.author.ifBlank { item.author },
                description = parsed.description.ifBlank { item.intro.orEmpty() },
                coverPath = parsed.coverPath,
                rootDir = parsed.rootDir,
                originType = BookOriginType.LOCAL_EPUB.name,
                sourceUrl = item.sourceUrl,
                onlineBookUrl = item.bookUrl,
                chapterCount = parsed.spine.size,
                totalCharCount = parsed.totalCharCount,
                currentChapterIndex = existingOnline?.currentChapterIndex?.coerceIn(0, (parsed.spine.size - 1).coerceAtLeast(0)) ?: 0,
                currentCharOffset = existingOnline?.currentCharOffset ?: 0,
                overallProgress = existingOnline?.overallProgress ?: 0f,
                isInShelf = true,
                cachedChapterCount = parsed.spine.size,
                addedAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            bookDao.upsert(entity)
            _state.value = GlobalDownloadState(
                isDownloading = false,
                bookKey = bookKey,
                queuedCount = latestQueue.size,
                queuedItems = latestQueue,
                completedBookId = parsed.bookId,
                completedBookKey = bookKey,
                completedBookTitle = entity.title,
                completedSummary = "已打包为本地 EPUB（${parsed.spine.size} 章），已加入「本地·离线」"
            )
            task.onMessage?.invoke("《${entity.title}》已打包为本地 EPUB，可在「本地·离线」查看")
        }.onFailure { err ->
            _state.value = GlobalDownloadState(
                queuedCount = latestQueue.size,
                queuedItems = latestQueue,
                errorMessage = err.message ?: "打包失败"
            )
            task.onMessage?.invoke("打包失败：${err.message ?: "请检查书源"}")
        }
    }

    private suspend fun runNovelCacheTask(
        task: DownloadQueueTask.OfflineCacheTask,
        remainingQueue: List<QueuedDownloadSummary>
    ) {
        val book = task.book
        val sourceUrl = book.sourceUrl.orEmpty()
        val onlineUrl = book.onlineBookUrl.orEmpty()
        val bookKey = "$sourceUrl::$onlineUrl"

        // 只要用户主动离线缓存，确保该书自动收入书架，绝不出现“下了却在书架找不到”
        if (!book.isInShelf) {
            runCatching { bookDao.setInShelf(book.bookId, true) }
        }

        _state.value = GlobalDownloadState(
            isDownloading = true,
            modeLabel = task.modeLabel,
            bookKey = bookKey,
            bookId = book.bookId,
            bookTitle = book.title,
            chapterTitle = "正在拉取最新目录...",
            queuedCount = remainingQueue.size,
            queuedItems = remainingQueue
        )
        DownloadForegroundService.updateProgress(
            appContext,
            title = "${task.modeLabel} · ${book.title}",
            content = "正在拉取最新目录...",
            current = 0,
            total = 0,
            force = true
        )

        val onlineItem = OnlineBookItem(
            sourceUrl = sourceUrl,
            sourceName = "",
            bookUrl = onlineUrl,
            name = book.title,
            author = book.author,
            intro = book.description,
            coverUrl = book.coverPath,
            bookSourceType = 0
        )
        val svc = onlineBookServiceProvider()
        val selected: List<OnlineChapterItem>
        val effectiveOnlineItem: OnlineBookItem

        if (!task.explicitChapters.isNullOrEmpty()) {
            selected = task.explicitChapters
            effectiveOnlineItem = onlineItem
        } else {
            val detail = svc.getBookDetail(onlineItem).getOrElse { err ->
                val latestQueue = synchronized(queueLock) { snapshotQueueLocked() }
                _state.value = GlobalDownloadState(
                    queuedCount = latestQueue.size,
                    queuedItems = latestQueue,
                    errorMessage = err.message ?: "拉取目录失败"
                )
                task.onMessage?.invoke("离线缓存失败：${err.message ?: "拉取目录失败"}")
                return
            }
            effectiveOnlineItem = detail.item
            val realChapters = detail.chapters.filterNot { it.isVolume }
            if (realChapters.size > book.chapterCount) {
                runCatching {
                    bookDao.updateOnlineUpdateInfo(
                        bookId = book.bookId,
                        chapterCount = realChapters.size,
                        unreadNewChapters = 0,
                        lastCheckedAt = System.currentTimeMillis(),
                        updatedAt = System.currentTimeMillis()
                    )
                }
            }
            val startIdx = book.currentChapterIndex.coerceIn(0, (realChapters.size - 1).coerceAtLeast(0))
            selected = when (task.cacheScope) {
                OfflineCacheScope.NEXT_50 -> realChapters.drop(startIdx).take(50)
                OfflineCacheScope.UNREAD -> realChapters.drop(startIdx)
                OfflineCacheScope.ALL -> realChapters
            }
        }

        if (selected.isEmpty()) {
            val latestQueue = synchronized(queueLock) { snapshotQueueLocked() }
            _state.value = GlobalDownloadState(queuedCount = latestQueue.size, queuedItems = latestQueue)
            task.onMessage?.invoke("没有需要缓存的新章节")
            return
        }

        _state.update { it.copy(total = selected.size, chapterTitle = "准备抓取 ${selected.size} 章...") }
        task.onMessage?.invoke("开始${task.modeLabel}《${book.title}》共 ${selected.size} 章")

        val res = svc.cacheOnlineChaptersToDb(
            bookId = book.bookId,
            book = effectiveOnlineItem,
            chapters = selected,
            forceOverwrite = task.forceOverwrite,
            onProgress = { cur, total, title ->
                _state.update { it.copy(current = cur, total = total, chapterTitle = title) }
                DownloadForegroundService.updateProgress(
                    appContext,
                    title = "${task.modeLabel} · ${book.title}",
                    content = "$cur/$total · $title",
                    current = cur,
                    total = total
                )
            }
        )
        val latestQueue = synchronized(queueLock) { snapshotQueueLocked() }
        res.onSuccess { batch ->
            val realDbCount = runCatching { chapterCacheDao.countForBook(book.bookId) }
                .getOrDefault(batch.totalCachedInDb)
            runCatching { bookDao.updateCachedChapterCount(book.bookId, realDbCount) }

            val failedCount = batch.failedChapters.size
            if (failedCount > 0) {
                lastFailedRetry = FailedRetryPayload(book = book.copy(isInShelf = true, cachedChapterCount = realDbCount), chapters = batch.failedChapters)
            } else {
                lastFailedRetry = null
            }

            val summary = when {
                batch.newlySaved == 0 && batch.skippedExisting > 0 && failedCount == 0 ->
                    "《${book.title}》目标 ${selected.size} 章已离线（全书已缓存 $realDbCount 章，已在「本地·离线」可见）"
                failedCount > 0 ->
                    "《${book.title}》新增 ${batch.newlySaved} 章 · 跳过 ${batch.skippedExisting} 章 · 失败 $failedCount 章（总缓存 $realDbCount 章）"
                else ->
                    "《${book.title}》已新增缓存 ${batch.newlySaved} 章（共离线 $realDbCount 章），已在「本地·离线」可见"
            }
            _state.value = GlobalDownloadState(
                isDownloading = false,
                bookKey = bookKey,
                queuedCount = latestQueue.size,
                queuedItems = latestQueue,
                completedBookId = book.bookId,
                completedBookKey = bookKey,
                completedBookTitle = book.title,
                completedSummary = summary,
                failedChapterCount = failedCount,
                canRetryFailed = failedCount > 0
            )
            task.onMessage?.invoke(summary)
        }.onFailure { err ->
            val realDbCount = runCatching { chapterCacheDao.countForBook(book.bookId) }.getOrDefault(book.cachedChapterCount)
            runCatching { bookDao.updateCachedChapterCount(book.bookId, realDbCount) }
            _state.value = GlobalDownloadState(
                queuedCount = latestQueue.size,
                queuedItems = latestQueue,
                errorMessage = err.message ?: "缓存失败"
            )
            task.onMessage?.invoke("离线缓存失败：${err.message ?: "请检查网络或书源"}")
        }
    }

    private suspend fun runComicCacheTask(
        task: DownloadQueueTask.OfflineCacheTask,
        remainingQueue: List<QueuedDownloadSummary>
    ) {
        val book = task.book
        val sourceUrl = book.sourceUrl ?: return
        if (!book.isInShelf) {
            runCatching { bookDao.setInShelf(book.bookId, true) }
        }
        val manifest = ComicArchiveParser.loadManifest(appContext, book.bookId)
        val chapters = manifest?.chapters.orEmpty()
        if (chapters.isEmpty()) {
            task.onMessage?.invoke("未找到漫画章节清单")
            return
        }
        val startIdx = book.currentChapterIndex.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
        val selected = when (task.cacheScope) {
            OfflineCacheScope.NEXT_50 -> chapters.drop(startIdx).take(10)
            OfflineCacheScope.UNREAD -> chapters.drop(startIdx)
            OfflineCacheScope.ALL -> chapters
        }
        _state.value = GlobalDownloadState(
            isDownloading = true,
            modeLabel = "缓存漫画",
            bookId = book.bookId,
            bookTitle = book.title,
            total = selected.size,
            chapterTitle = "准备缓存漫画图片...",
            queuedCount = remainingQueue.size,
            queuedItems = remainingQueue
        )
        DownloadForegroundService.updateProgress(
            appContext,
            title = "缓存漫画 · ${book.title}",
            content = "准备缓存 ${selected.size} 话...",
            current = 0,
            total = selected.size,
            force = true
        )
        val svc = onlineBookServiceProvider()
        val dlClient = svc.getSharedHttpClient().newBuilder()
            .callTimeout(0, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        var okCount = 0
        var failCount = 0
        selected.forEachIndexed { idx, ch ->
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (!runCatching { bookDao.exists(book.bookId) }.getOrDefault(false)) {
                throw CancellationException("书籍已从书架移除，停止缓存")
            }
            val url = ch.onlineChapterUrl
            if (!url.isNullOrBlank()) {
                _state.update { it.copy(current = idx, chapterTitle = ch.title) }
                DownloadForegroundService.updateProgress(
                    appContext,
                    title = "缓存漫画 · ${book.title}",
                    content = "${idx + 1}/${selected.size} · ${ch.title}",
                    current = idx,
                    total = selected.size
                )
                val imgs = svc.fetchComicChapterPages(sourceUrl, url).getOrNull().orEmpty()
                if (imgs.isNotEmpty()) {
                    val chDir = File(appContext.filesDir, "books/${book.bookId}/comic_cache/ch_${ch.index}").apply { mkdirs() }
                    cleanupLegacyComicPageFiles(chDir)
                    var savedPages = 0
                    imgs.forEachIndexed { pageIdx, pageImg ->
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        val outFile = File(chDir, String.format(java.util.Locale.US, "%04d.img", pageIdx))
                        if (!task.forceOverwrite && outFile.isFile && outFile.length() >= 128L) {
                            savedPages++
                        } else {
                            try {
                                val req = okhttp3.Request.Builder().url(pageImg.uriOrUrl).apply {
                                    pageImg.headers.forEach { (k, v) -> header(k, v) }
                                }.get().build()
                                val call = dlClient.newCall(req)
                                val cancelHandle = kotlinx.coroutines.currentCoroutineContext()[Job]?.invokeOnCompletion { err ->
                                    if (err != null) call.cancel()
                                }
                                try {
                                    call.execute().use { resp ->
                                        if (resp.isSuccessful) {
                                            val bytes = resp.body.bytes()
                                            if (bytes.size >= 128) {
                                                outFile.writeBytes(bytes)
                                                savedPages++
                                            }
                                        }
                                    }
                                } finally {
                                    cancelHandle?.dispose()
                                }
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (_: Throwable) {
                                // 单张图失败记为漏页，不中断整话其余图片
                            }
                        }
                    }
                    writeComicCacheManifest(chDir, expectedPages = imgs.size, savedPages = savedPages)
                    if (savedPages >= imgs.size) okCount++ else failCount++
                } else {
                    failCount++
                }
            }
            _state.update { it.copy(current = idx + 1) }
        }
        val totalCachedChapters = countCachedComicChapters(appContext, book.bookId)
        runCatching { bookDao.updateCachedChapterCount(book.bookId, totalCachedChapters) }

        val latestQueue = synchronized(queueLock) { snapshotQueueLocked() }
        val summary = if (failCount > 0) {
            "《${book.title}》本次缓存 $okCount 话（失败 $failCount 话，共离线 $totalCachedChapters 话）"
        } else {
            "《${book.title}》已离线 $totalCachedChapters / ${chapters.size} 话，可在「本地·离线」查看"
        }
        _state.value = GlobalDownloadState(
            isDownloading = false,
            queuedCount = latestQueue.size,
            queuedItems = latestQueue,
            completedBookId = book.bookId,
            completedBookTitle = book.title,
            completedSummary = summary,
            failedChapterCount = failCount
        )
        task.onMessage?.invoke(summary)
    }

    companion object {
        const val COMIC_CACHE_COMPLETE_FILE = "_complete.json"
        private val CANONICAL_COMIC_PAGE_REGEX = Regex("""^\d{4}\.img$""")
        private val LEGACY_COMIC_PAGE_REGEX = Regex("""^p_\d+\.(jpg|jpeg|png|webp|gif)$""", RegexOption.IGNORE_CASE)

        data class ComicCacheInspection(
            val filesByIndex: Map<Int, File>,
            val isComplete: Boolean,
            val expectedPages: Int
        )

        fun cleanupLegacyComicPageFiles(chDir: File) {
            if (!chDir.isDirectory) return
            chDir.listFiles()?.forEach { f ->
                if (f.isFile && LEGACY_COMIC_PAGE_REGEX.matches(f.name)) {
                    runCatching { f.delete() }
                }
            }
        }

        fun writeComicCacheManifest(chDir: File, expectedPages: Int, savedPages: Int) {
            val completeFile = File(chDir, COMIC_CACHE_COMPLETE_FILE)
            if (expectedPages > 0 && savedPages >= expectedPages) {
                runCatching {
                    completeFile.writeText(
                        """{"expectedPages":$expectedPages,"savedPages":$savedPages,"completedAt":${System.currentTimeMillis()}}""",
                        Charsets.UTF_8
                    )
                }
            } else {
                runCatching { if (completeFile.exists()) completeFile.delete() }
            }
        }

        /**
         * 统一漫画缓存目录解析器（防 `p_0.jpg` 与 `0000.img` 混读翻两遍 + 校验 `_complete.json` 完整性）。
         */
        fun inspectComicChapterCache(chDir: File): ComicCacheInspection {
            if (!chDir.isDirectory) return ComicCacheInspection(emptyMap(), isComplete = false, expectedPages = 0)
            val allFiles = chDir.listFiles()?.filter { it.isFile && it.length() >= 128L }.orEmpty()
            val canonical = allFiles.filter { CANONICAL_COMIC_PAGE_REGEX.matches(it.name) }
            val chosen = if (canonical.isNotEmpty()) {
                canonical.associateBy { it.name.substringBefore('.').toIntOrNull() ?: 0 }
            } else {
                allFiles.filter { LEGACY_COMIC_PAGE_REGEX.matches(it.name) }
                    .associateBy { it.name.removePrefix("p_").substringBefore('.').toIntOrNull() ?: 0 }
            }
            val completeFile = File(chDir, COMIC_CACHE_COMPLETE_FILE)
            val expectedFromManifest = if (completeFile.isFile) {
                runCatching {
                    Regex(""""expectedPages"\s*:\s*(\d+)""")
                        .find(completeFile.readText(Charsets.UTF_8))
                        ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                }.getOrDefault(0)
            } else 0
            val complete = expectedFromManifest > 0 && chosen.size >= expectedFromManifest
            return ComicCacheInspection(
                filesByIndex = chosen.toSortedMap(),
                isComplete = complete,
                expectedPages = expectedFromManifest
            )
        }

        fun countCachedComicChapters(context: Context, bookId: String): Int {
            val cacheRoot = File(context.filesDir, "books/$bookId/comic_cache")
            if (!cacheRoot.isDirectory) return 0
            return cacheRoot.listFiles()?.count { dir ->
                dir.isDirectory && dir.name.startsWith("ch_") &&
                    inspectComicChapterCache(dir).filesByIndex.isNotEmpty()
            } ?: 0
        }

        fun getCachedComicChapterIndices(context: Context, bookId: String): Set<Int> {
            val cacheRoot = File(context.filesDir, "books/$bookId/comic_cache")
            if (!cacheRoot.isDirectory) return emptySet()
            return cacheRoot.listFiles().orEmpty()
                .filter { dir ->
                    dir.isDirectory && dir.name.startsWith("ch_") &&
                        inspectComicChapterCache(dir).filesByIndex.isNotEmpty()
                }
                .mapNotNull { it.name.removePrefix("ch_").toIntOrNull() }
                .toSet()
        }
    }
}
