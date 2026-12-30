package com.luminaread.app.viewmodel

import android.content.Context
import com.luminaread.app.AppContainer
import com.luminaread.app.LuminaApp
import com.luminaread.app.core.ai.OpenAiCompatibleClient
import com.luminaread.app.core.audio.AmbientSoundEngine
import com.luminaread.app.core.epub.EpubPackager
import com.luminaread.app.core.epub.EpubParser
import com.luminaread.app.core.reader.PageLayoutEngine
import com.luminaread.app.core.reader.ReplaceRuleRepository
import com.luminaread.app.core.source.ExploreFeedCacheStore
import com.luminaread.app.core.source.GlobalDownloadManager
import com.luminaread.app.core.source.MainstreamBookstoreService
import com.luminaread.app.core.source.MainstreamRankService
import com.luminaread.app.core.source.OnlineBookService
import java.io.File
import com.luminaread.app.core.stats.ReadingFocusTimer
import com.luminaread.app.core.stats.ReadingTimerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.luminaread.app.core.sync.BaiduNetdiskAuthManager
import com.luminaread.app.core.sync.SyncEngine
import com.luminaread.app.core.tts.TtsPlaybackManager
import com.luminaread.app.core.update.AppUpdateManager
import com.luminaread.app.data.dict.OfflineDictManager

/**
 * UI 层统一懒加载服务定位器。
 * 严格隔离：仅在用户进入书源页或打开在线书时才首次实例化 [onlineBookService]，
 * 确保本地启动与本地阅读路径零 Rhino JS 引擎初始化、零离线词典解压开销。
 */
class AppServices(
    private val appContext: Context,
    val container: AppContainer
) {
    // 应用级持久 IO 作用域：用于阅读进度退页可靠落库、云同步即时推送与后台跨章续播，绝不随页面 ViewModel 销毁而取消
    val appIoScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val epubParser: EpubParser by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        EpubParser(appContext)
    }

    val epubPackager: EpubPackager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        EpubPackager(appContext)
    }

    val pageLayoutEngine: PageLayoutEngine by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        PageLayoutEngine()
    }

    val replaceRuleRepository: ReplaceRuleRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ReplaceRuleRepository(container.database.replaceRuleDao())
    }

    val readingTimerController: ReadingTimerController by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ReadingTimerController(
            sessionDao = container.database.readingSessionDao(),
            clockMs = System::currentTimeMillis,
            bookExists = { id -> container.database.bookDao().exists(id) },
            onSessionPersisted = { bookId, deltaSec, endedAt ->
                container.database.bookDao().addReadSeconds(bookId, deltaSec, endedAt)
            }
        )
    }

    val globalDownloadManager: GlobalDownloadManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        GlobalDownloadManager(
            appContext = appContext,
            bookDao = container.database.bookDao(),
            chapterCacheDao = container.database.chapterCacheDao(),
            onlineBookServiceProvider = { onlineBookService }
        )
    }

    val offlineDictManager: OfflineDictManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        OfflineDictManager(appContext)
    }

    // 严格懒加载：仅在用户点击听书或打开 TTS 设置时才初始化
    val ttsManager: TtsPlaybackManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        TtsPlaybackManager(appContext, container.okHttpClient)
    }

    /**
     * 应用级持久跨章听书引擎：
     * 即使退出 ReaderScreen 回到书架或锁屏，仍在 [appIoScope] 中无缝续读下一章并落盘进度。
     */
    fun startTtsWithAppContinuation(
        bookId: String,
        bookTitle: String,
        chapterIndex: Int,
        chapterTitle: String,
        plainText: String,
        startCharOffset: Int,
        config: com.luminaread.app.data.prefs.ReaderConfig,
        startSentenceIndex: Int? = null,
        onChapterAdvancedInReader: ((nextChapterIndex: Int) -> Unit)? = null,
        onMessage: ((String) -> Unit)? = null
    ) {
        fun buildAppNextCallback(curChapterIndex: Int): () -> Unit = {
            appIoScope.launch {
                val db = container.database
                val book = runCatching { db.bookDao().getById(bookId) }.getOrNull()
                if (book == null) {
                    ttsManager.pause()
                    return@launch
                }
                val nextIdx = curChapterIndex + 1
                val totalChapters = book.chapterCount.coerceAtLeast(1)
                if (nextIdx >= totalChapters) {
                    ttsManager.pause()
                    onMessage?.invoke("已朗读至全书末尾")
                    return@launch
                }

                // 加载下一章纯文本（本地书走 EpubParser，在线书优先查本地缓存，缺失则联网拉取并缓存）
                var nextTitle = "第 ${nextIdx + 1} 章"
                var nextPlain = ""
                val isOnline = book.originType == com.luminaread.app.core.model.BookOriginType.ONLINE.name ||
                    book.originType == com.luminaread.app.core.model.BookOriginType.WEB_ARTICLE.name
                if (isOnline) {
                    val cached = runCatching { db.chapterCacheDao().getChapter(bookId, nextIdx) }.getOrNull()
                    if (cached != null && cached.plainText.isNotBlank()) {
                        nextTitle = cached.title.ifBlank { nextTitle }
                        nextPlain = cached.plainText
                    } else if (book.originType == com.luminaread.app.core.model.BookOriginType.ONLINE.name &&
                        !book.sourceUrl.isNullOrBlank() && !book.onlineBookUrl.isNullOrBlank()
                    ) {
                        val onlineItem = com.luminaread.app.core.model.OnlineBookItem(
                            sourceUrl = book.sourceUrl,
                            sourceName = "在线书源",
                            bookUrl = book.onlineBookUrl,
                            name = book.title,
                            author = book.author,
                            coverUrl = book.coverPath
                        )
                        val detail = runCatching {
                            onlineBookService.getBookDetail(onlineItem).getOrNull()
                        }.getOrNull()
                        val chItem = detail?.chapters?.getOrNull(nextIdx)
                        if (chItem != null) {
                            nextTitle = chItem.title.ifBlank { nextTitle }
                            val fetched = runCatching {
                                onlineBookService.getChapterContent(onlineItem, chItem).getOrNull()
                            }.getOrNull()
                            if (!fetched.isNullOrBlank()) {
                                nextPlain = fetched
                            }
                        }
                    }
                } else {
                    val parsed = runCatching { epubParser.parseChapter(bookId, nextIdx).getOrNull() }.getOrNull()
                    if (parsed != null && parsed.plainText.isNotBlank()) {
                        nextTitle = parsed.title.ifBlank { nextTitle }
                        nextPlain = parsed.plainText
                    }
                }

                if (nextPlain.isBlank()) {
                    ttsManager.pause()
                    onMessage?.invoke("下一章加载失败，听书已暂停")
                    return@launch
                }

                val overall = (nextIdx.toFloat() / totalChapters.toFloat()).coerceIn(0f, 1f)
                runCatching {
                    db.bookDao().updateProgress(
                        bookId = bookId,
                        chapterIndex = nextIdx,
                        charOffset = 0,
                        overallProgress = overall,
                        chapterTitle = nextTitle
                    )
                    syncEngine.markProgressDirty(bookId)
                }
                runCatching { onChapterAdvancedInReader?.invoke(nextIdx) }

                val latestCfg = container.readerPreferences.getSnapshot().effectiveConfig(bookId)
                ttsManager.startReading(
                    bookId = bookId,
                    bookTitle = book.title.ifBlank { bookTitle },
                    chapterIndex = nextIdx,
                    chapterTitle = nextTitle,
                    plainText = nextPlain,
                    startCharOffset = 0,
                    config = latestCfg,
                    onRequestNextChapter = buildAppNextCallback(nextIdx)
                )
            }
        }

        ttsManager.startReading(
            bookId = bookId,
            bookTitle = bookTitle,
            chapterIndex = chapterIndex,
            chapterTitle = chapterTitle,
            plainText = plainText,
            startCharOffset = startCharOffset,
            config = config,
            onRequestNextChapter = buildAppNextCallback(chapterIndex),
            startSentenceIndex = startSentenceIndex
        )
    }

    // 严格懒加载：仅在用户开启沉浸白噪音时才初始化（预打包真实立体声无缝 OGG 流式混音 + 实时 DSP 兜底）
    val ambientSoundEngine: AmbientSoundEngine by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AmbientSoundEngine(appContext)
    }

    private val focusAmbientScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var focusAmbientFadeJob: Job? = null

    // 严格懒加载：阅读专注番茄钟 + 20-20-20 护眼闭环（与沉浸声景无缝联动，独立调制淡出因子绝不篡改用户音量）
    val readingFocusTimer: ReadingFocusTimer by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ReadingFocusTimer(
            onStartLinkedAmbient = {
                focusAmbientFadeJob?.cancel()
                focusAmbientFadeJob = null
                ambientSoundEngine.setFocusFadeFactor(1.0f)
                if (!ambientSoundEngine.state.value.isPlaying) {
                    ambientSoundEngine.togglePlayPause()
                }
            },
            onFadeOutLinkedAmbient = {
                if (!ambientSoundEngine.state.value.isPlaying) return@ReadingFocusTimer
                focusAmbientFadeJob?.cancel()
                focusAmbientFadeJob = focusAmbientScope.launch {
                    val steps = 6
                    for (i in 1..steps) {
                        if (!isActive || !ambientSoundEngine.state.value.isPlaying) break
                        val factor = 1f - (i.toFloat() / steps.toFloat())
                        ambientSoundEngine.setFocusFadeFactor(factor.coerceAtLeast(0.05f))
                        delay(280L)
                    }
                    if (isActive && ambientSoundEngine.state.value.isPlaying) {
                        ambientSoundEngine.stop()
                    }
                    ambientSoundEngine.setFocusFadeFactor(1.0f)
                }
            }
        )
    }

    // 严格懒加载：仅在用户打开 AI 伴读或测试模型连通性时初始化
    val aiClient: OpenAiCompatibleClient by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        OpenAiCompatibleClient(container.okHttpClient)
    }

    // 严格懒加载：仅云同步与备份页面/自动同步任务访问
    val baiduAuthManager: BaiduNetdiskAuthManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        BaiduNetdiskAuthManager(
            appContext = appContext,
            baseOkHttpClient = container.okHttpClient,
            prefs = container.readerPreferences
        )
    }

    val syncEngine: SyncEngine by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        SyncEngine(
            appContext = appContext,
            okHttpClient = container.okHttpClient,
            database = container.database,
            prefs = container.readerPreferences,
            epubParser = epubParser,
            onStatsMutated = { readingTimerController.notifyExternalMutation() },
            onSourcesMutated = { onlineBookService.clearAllSourceRuleCache() }
        )
    }

    val appUpdateManager: AppUpdateManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AppUpdateManager(appContext, container.okHttpClient)
    }

    val cloudFontDownloadManager: com.luminaread.app.ui.theme.CloudFontDownloadManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.luminaread.app.ui.theme.CloudFontDownloadManager(appContext, container.okHttpClient)
    }

    val mainstreamRankService: MainstreamRankService by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        MainstreamRankService(container.okHttpClient)
    }

    val mainstreamBookstoreService: MainstreamBookstoreService by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        MainstreamBookstoreService(container.okHttpClient, mainstreamRankService)
    }

    // 严格懒加载：仅书源/在线书页面访问此属性
    val onlineBookService: OnlineBookService by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        OnlineBookService(
            okHttpClient = container.okHttpClient,
            bookSourceDao = container.database.bookSourceDao(),
            chapterCacheDao = container.database.chapterCacheDao(),
            epubPackager = epubPackager,
            bookBackupSourceDao = container.database.bookBackupSourceDao(),
            sourceSubscriptionDao = container.database.sourceSubscriptionDao(),
            exploreCacheStore = ExploreFeedCacheStore(File(appContext.cacheDir, "explore_feed_cache"))
        )
    }

    companion object {
        @Volatile
        private var instance: AppServices? = null

        fun get(context: Context): AppServices {
            val existing = instance
            if (existing != null) return existing
            return synchronized(this) {
                instance ?: run {
                    val app = context.applicationContext as LuminaApp
                    AppServices(app, app.container).also { instance = it }
                }
            }
        }
    }
}
