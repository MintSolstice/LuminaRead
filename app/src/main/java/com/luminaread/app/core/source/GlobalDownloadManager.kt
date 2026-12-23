package com.luminaread.app.core.source

import android.content.Context
import com.luminaread.app.core.comic.ComicArchiveParser
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.core.model.OnlineBookDetail
import com.luminaread.app.core.model.OnlineBookItem
import com.luminaread.app.core.model.OnlineChapterItem
import com.luminaread.app.data.db.BookDao
import com.luminaread.app.data.db.BookEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class GlobalDownloadState(
    val isDownloading: Boolean = false,
    val modeLabel: String = "",
    val bookKey: String? = null,
    val bookId: String? = null,
    val bookTitle: String = "",
    val current: Int = 0,
    val total: Int = 0,
    val chapterTitle: String = "",
    val completedBookId: String? = null,
    val completedBookTitle: String? = null,
    val completedSummary: String? = null,
    val errorMessage: String? = null
)

enum class OfflineCacheScope(val label: String) {
    NEXT_50("后 50 章"),
    UNREAD("全部未读章节"),
    ALL("整本书全部章节")
}

/**
 * 全局下载与离线缓存管理器（挂载于 AppServices 单例）：
 * - 关闭书源详情弹窗或切换 Tab 后任务仍在后台稳定运行；
 * - 优先提供「原地离线缓存（不产生同名重复书，保留进度/书签/AI聊天）」；
 * - 打包 EPUB 时自动继承书架已有对应在线书的阅读进度。
 */
class GlobalDownloadManager(
    private val appContext: Context,
    private val bookDao: BookDao,
    private val onlineBookServiceProvider: () -> OnlineBookService
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null

    private val _state = MutableStateFlow(GlobalDownloadState())
    val state: StateFlow<GlobalDownloadState> = _state.asStateFlow()

    fun clearCompleted() {
        _state.update {
            if (it.isDownloading) it else GlobalDownloadState()
        }
    }

    fun cancel() {
        activeJob?.cancel()
        activeJob = null
        _state.value = GlobalDownloadState()
    }

    /**
     * 在线小说打包导出 EPUB（并自动继承同源在线书阅读进度，避免用户丢进度）。
     */
    fun startEpubDownload(detail: OnlineBookDetail, onMessage: ((String) -> Unit)? = null) {
        if (_state.value.isDownloading) {
            onMessage?.invoke("当前已有下载任务在进行中")
            return
        }
        val item = detail.item
        val bookKey = "${item.sourceUrl}::${item.bookUrl}"
        activeJob = scope.launch {
            _state.value = GlobalDownloadState(
                isDownloading = true,
                modeLabel = "打包 EPUB",
                bookKey = bookKey,
                bookTitle = item.name,
                current = 0,
                total = detail.chapters.size,
                chapterTitle = "正在连接书源准备抓取..."
            )
            onMessage?.invoke("已转入后台打包《${item.name}》")
            val result = try {
                onlineBookServiceProvider().downloadBookAsEpub(
                    book = item,
                    selectedChapters = detail.chapters.ifEmpty { null },
                    onProgress = { cur, total, title ->
                        _state.update {
                            it.copy(current = cur, total = total, chapterTitle = title)
                        }
                    }
                )
            } catch (e: CancellationException) {
                throw e
            }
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
                    addedAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis()
                )
                bookDao.upsert(entity)
                _state.value = GlobalDownloadState(
                    completedBookId = parsed.bookId,
                    completedBookTitle = entity.title,
                    completedSummary = "已打包 EPUB（${parsed.spine.size} 章）"
                )
                onMessage?.invoke("《${entity.title}》EPUB 打包完成")
            }.onFailure { err ->
                _state.value = GlobalDownloadState(errorMessage = err.message ?: "打包失败")
                onMessage?.invoke("打包失败：${err.message ?: "请检查书源"}")
            }
        }
    }

    /**
     * 原地离线缓存已入架/试读的在线小说章节（零重书，保留进度、书签与 AI 对话）。
     */
    fun startOfflineCacheForBook(
        book: BookEntity,
        cacheScope: OfflineCacheScope,
        onMessage: ((String) -> Unit)? = null
    ) {
        if (_state.value.isDownloading) {
            onMessage?.invoke("当前已有下载任务在进行中")
            return
        }
        val sourceUrl = book.sourceUrl
        val onlineUrl = book.onlineBookUrl
        if (sourceUrl.isNullOrBlank() || onlineUrl.isNullOrBlank()) {
            onMessage?.invoke("该书不是在线书，无需离线缓存")
            return
        }
        if (book.originType == BookOriginType.ONLINE_COMIC.name) {
            startOfflineCacheForComic(book, cacheScope, onMessage)
            return
        }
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
        activeJob = scope.launch {
            _state.value = GlobalDownloadState(
                isDownloading = true,
                modeLabel = "离线缓存",
                bookKey = "$sourceUrl::$onlineUrl",
                bookId = book.bookId,
                bookTitle = book.title,
                chapterTitle = "正在拉取最新目录..."
            )
            val svc = onlineBookServiceProvider()
            val detail = svc.getBookDetail(onlineItem).getOrElse { err ->
                _state.value = GlobalDownloadState(errorMessage = err.message ?: "拉取目录失败")
                onMessage?.invoke("离线缓存失败：${err.message ?: "拉取目录失败"}")
                return@launch
            }
            val realChapters = detail.chapters.filterNot { it.isVolume }
            val startIdx = book.currentChapterIndex.coerceIn(0, (realChapters.size - 1).coerceAtLeast(0))
            val selected = when (cacheScope) {
                OfflineCacheScope.NEXT_50 -> realChapters.drop(startIdx).take(50)
                OfflineCacheScope.UNREAD -> realChapters.drop(startIdx)
                OfflineCacheScope.ALL -> realChapters
            }
            if (selected.isEmpty()) {
                _state.value = GlobalDownloadState()
                onMessage?.invoke("没有需要缓存的新章节")
                return@launch
            }
            onMessage?.invoke("开始缓存《${book.title}》共 ${selected.size} 章")
            val res = svc.cacheOnlineChaptersToDb(
                bookId = book.bookId,
                book = detail.item,
                chapters = selected,
                onProgress = { cur, total, title ->
                    _state.update {
                        it.copy(current = cur, total = total, chapterTitle = title)
                    }
                }
            )
            res.onSuccess { cachedCount ->
                _state.value = GlobalDownloadState(
                    completedBookId = book.bookId,
                    completedBookTitle = book.title,
                    completedSummary = "已离线缓存 $cachedCount / ${selected.size} 章"
                )
                onMessage?.invoke("《${book.title}》已缓存 $cachedCount 章，断网可读")
            }.onFailure { err ->
                _state.value = GlobalDownloadState(errorMessage = err.message ?: "缓存失败")
                onMessage?.invoke("离线缓存失败：${err.message ?: "请检查网络"}")
            }
        }
    }

    private fun startOfflineCacheForComic(
        book: BookEntity,
        cacheScope: OfflineCacheScope,
        onMessage: ((String) -> Unit)?
    ) {
        val sourceUrl = book.sourceUrl ?: return
        activeJob = scope.launch {
            val manifest = ComicArchiveParser.loadManifest(appContext, book.bookId)
            val chapters = manifest?.chapters.orEmpty()
            if (chapters.isEmpty()) {
                onMessage?.invoke("未找到漫画章节清单")
                return@launch
            }
            val startIdx = book.currentChapterIndex.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
            val selected = when (cacheScope) {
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
                chapterTitle = "准备缓存漫画图片..."
            )
            val svc = onlineBookServiceProvider()
            var okCount = 0
            selected.forEachIndexed { idx, ch ->
                val url = ch.onlineChapterUrl
                if (!url.isNullOrBlank()) {
                    _state.update { it.copy(current = idx, chapterTitle = ch.title) }
                    val imgs = svc.fetchComicChapterPages(sourceUrl, url).getOrNull().orEmpty()
                    if (imgs.isNotEmpty()) {
                        val chDir = java.io.File(appContext.filesDir, "books/${book.bookId}/comic_cache/ch_${ch.index}").apply { mkdirs() }
                        val client = svc.getSharedHttpClient()
                        imgs.forEachIndexed { pageIdx, pageImg ->
                            val outFile = java.io.File(chDir, String.format(java.util.Locale.US, "%04d.img", pageIdx))
                            if (!outFile.isFile || outFile.length() < 128L) {
                                runCatching {
                                    val req = okhttp3.Request.Builder().url(pageImg.uriOrUrl).apply {
                                        pageImg.headers.forEach { (k, v) -> header(k, v) }
                                    }.get().build()
                                    client.newCall(req).execute().use { resp ->
                                        if (resp.isSuccessful) {
                                            outFile.writeBytes(resp.body.bytes())
                                        }
                                    }
                                }
                            }
                        }
                        okCount++
                    }
                }
                _state.update { it.copy(current = idx + 1) }
            }
            _state.value = GlobalDownloadState(
                completedBookId = book.bookId,
                completedBookTitle = book.title,
                completedSummary = "已离线缓存 $okCount / ${selected.size} 话"
            )
            onMessage?.invoke("《${book.title}》已缓存 $okCount 话")
        }
    }

    /**
     * 在线书籍从书架打包 EPUB（复用 OnlineBookService）。
     */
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
}
