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
import com.luminaread.app.core.stats.ReadingTimerController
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
            bookExists = { id -> container.database.bookDao().exists(id) }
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

    // 严格懒加载：仅在用户开启沉浸白噪音时才初始化（0 音频文件、零后台驻留）
    val ambientSoundEngine: AmbientSoundEngine by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AmbientSoundEngine()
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
            epubParser = epubParser
        )
    }

    val appUpdateManager: AppUpdateManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AppUpdateManager(appContext, container.okHttpClient)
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
