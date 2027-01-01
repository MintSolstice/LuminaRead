package com.luminaread.app.core.sync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.room.withTransaction
import com.luminaread.app.BuildConfig
import com.luminaread.app.core.comic.ComicArchiveParser
import com.luminaread.app.core.epub.EpubParser
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import com.luminaread.app.data.db.AiChatMessageEntity
import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.data.db.BookSourceEntity
import com.luminaread.app.data.db.BookmarkEntity
import com.luminaread.app.data.db.HighlightEntity
import com.luminaread.app.data.db.LuminaDatabase
import com.luminaread.app.data.db.ReadingSessionEntity
import com.luminaread.app.data.db.SourceSubscriptionEntity
import com.luminaread.app.data.db.SyncTombstoneEntity
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.ReaderPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs

/**
 * LuminaRead 统一多端同步引擎：
 * - 支持百度网盘专属目录与标准 WebDAV 两种可插拔驱动；
 * - 支持 7 项独立开关（书籍本体默认关闭、按需下载）；
 * - 进度跨度 >=1 章且正在阅读该书时不强行跳页，返回 [SyncConflict] 供阅读页温和提示；
 * - 书签 / 划线 / 阅读会话 / AI 记录走双向并集 + 墓碑合并，避免多端互相覆盖或删后复活；
 * - 绝不上传 AI / TTS API Key 或网盘凭证。
 */
class SyncEngine(
    private val appContext: Context,
    private val okHttpClient: OkHttpClient,
    private val database: LuminaDatabase,
    private val prefs: ReaderPreferences,
    private val epubParser: EpubParser,
    private val onStatsMutated: () -> Unit = {},
    private val onSourcesMutated: () -> Unit = {}
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val mutex = Mutex()
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var debouncedPushJob: Job? = null

    private val _state = MutableStateFlow(SyncUiState())
    val state: StateFlow<SyncUiState> = _state.asStateFlow()

    /** 当刚进入阅读页尚未在本机翻页、后台拉取发现另一设备有更新进度时，直接通知阅读器无感跟进跳转。 */
    private val _autoAppliedSync = MutableStateFlow<SyncConflict?>(null)
    val autoAppliedSync: StateFlow<SyncConflict?> = _autoAppliedSync.asStateFlow()

    private val progressDirty = AtomicBoolean(false)
    private val sessionNavigatedBookIds = ConcurrentHashMap.newKeySet<String>()
    /** 在书架静默同步自动跳进新章节后暂存的撤销提示（bookId -> (hint, recordedAtMs)），进书时立即弹出「返回原章节」。 */
    private val pendingAutoJumpHints = ConcurrentHashMap<String, Pair<SyncConflict, Long>>()
    private val stampPrefs by lazy {
        appContext.getSharedPreferences("lumina_sync_module_stamps", Context.MODE_PRIVATE)
    }

    private fun currentAccountKey(config: com.luminaread.app.data.prefs.ReaderConfig): String =
        "${config.syncProvider}|${config.webDavUrl.trim()}|${config.webDavUsername.trim()}"

    private fun readModuleStamp(accountKey: String, key: String): Long {
        if (stampPrefs.getString("account_key", "") != accountKey) return -1L
        return stampPrefs.getLong(key, -1L)
    }

    private fun saveModuleStamps(
        accountKey: String,
        sourcesStamp: Long,
        sourcesCount: Int,
        booksStamp: Long,
        booksCount: Int,
        annotationsStamp: Long,
        annotationsCount: Int,
        statsStamp: Long,
        statsCount: Int,
        appearanceStamp: Long,
        aiHistoryStamp: Long,
        aiCount: Int
    ) {
        stampPrefs.edit()
            .putString("account_key", accountKey)
            .putLong("sources_stamp", sourcesStamp)
            .putLong("sources_count", sourcesCount.toLong())
            .putLong("books_stamp", booksStamp)
            .putLong("books_count", booksCount.toLong())
            .putLong("annotations_stamp", annotationsStamp)
            .putLong("annotations_count", annotationsCount.toLong())
            .putLong("stats_stamp", statsStamp)
            .putLong("stats_count", statsCount.toLong())
            .putLong("appearance_stamp", appearanceStamp)
            .putLong("ai_stamp", aiHistoryStamp)
            .putLong("ai_count", aiCount.toLong())
            .apply()
    }

    private suspend fun resolveLocalDeviceId(): String {
        val existing = prefs.getSnapshot().globalConfig.syncDeviceId.trim()
        if (existing.isNotEmpty()) return existing
        val generated = java.util.UUID.randomUUID().toString()
        runCatching {
            prefs.updateGlobalConfig { cur ->
                if (cur.syncDeviceId.isNotBlank()) cur else cur.copy(syncDeviceId = generated)
            }
        }
        return prefs.getSnapshot().globalConfig.syncDeviceId.trim().ifBlank { generated }
    }

    private fun resolveLocalDeviceName(): String {
        val brand = Build.BRAND.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        return when {
            model.startsWith(brand, ignoreCase = true) -> model
            brand.isNotEmpty() && model.isNotEmpty() -> "$brand $model"
            else -> (brand + model).ifBlank { "本机" }
        }
    }

    fun consumePendingAutoJumpHint(bookId: String): SyncConflict? {
        if (bookId.isBlank()) return null
        val entry = pendingAutoJumpHints.remove(bookId) ?: return null
        val now = System.currentTimeMillis()
        return if (now - entry.second <= 10L * 60_000L) entry.first else null
    }

    fun clearAutoAppliedSync() {
        _autoAppliedSync.value = null
    }

    /** 进入某本书阅读会话时调用：清除本轮翻页标记，允许首次后台拉取到的更新进度无感自动跳转。 */
    fun onEnterReadingSession(bookId: String) {
        if (bookId.isBlank()) return
        sessionNavigatedBookIds.remove(bookId)
        if (_autoAppliedSync.value?.bookId == bookId) {
            _autoAppliedSync.value = null
        }
    }

    /** 用户在当前阅读会话中真实翻页/滚动/跳章时调用：之后拉到远端差异改走温和提示条，不强打断阅读。 */
    fun markUserNavigatedInSession(bookId: String) {
        if (bookId.isNotBlank()) {
            sessionNavigatedBookIds.add(bookId)
        }
    }

    /** 进度或书架发生真实变更时标记脏态，退页/切后台立即极速推送。 */
    fun markProgressDirty(bookId: String = "") {
        progressDirty.set(true)
        if (bookId.isNotBlank()) {
            sessionNavigatedBookIds.add(bookId)
        }
    }

    fun hasUserNavigatedInSession(bookId: String): Boolean = sessionNavigatedBookIds.contains(bookId)

    fun createDriver(config: ReaderConfig): CloudStorageDriver? =
        when (SyncProviderType.parse(config.syncProvider)) {
            SyncProviderType.NONE -> null
            SyncProviderType.WEBDAV -> {
                if (config.webDavUrl.isBlank()) null
                else WebDavStorageDriver(
                    baseOkHttpClient = okHttpClient,
                    serverUrl = config.webDavUrl,
                    username = config.webDavUsername,
                    password = config.webDavPassword,
                    remoteDir = config.webDavRemoteDir.ifBlank { "LuminaRead" }
                )
            }
            SyncProviderType.BAIDU_NETDISK -> {
                if (config.baiduAccessToken.isBlank()) null
                else BaiduNetdiskDriver(
                    baseOkHttpClient = okHttpClient,
                    accessToken = config.baiduAccessToken,
                    tokenExpiresAt = config.baiduTokenExpiresAt
                )
            }
        }

    fun clearActiveConflict() {
        _state.value = _state.value.copy(activeConflict = null)
    }

    suspend fun testConnection(config: ReaderConfig): Result<String> {
        val driver = createDriver(config)
            ?: return Result.failure(IllegalStateException("请先选择并配置云端同步方式"))
        return driver.testConnection()
    }

    /**
     * 退出阅读页或切后台时调用，极速推送（默认 250ms 等本地落库完成即刻走快速进度通道发出，仅 2~4 次请求，避免 429 与丢进度）。
     * 若本轮没有任何进度变更（仅点开看看），可跳过无效写网盘或由 force 强制执行。
     */
    fun pushImmediateOnExit(delayMs: Long = 250L, force: Boolean = false) {
        if (!force && !progressDirty.get()) return
        debouncedPushJob?.cancel()
        debouncedPushJob = bgScope.launch {
            if (delayMs > 0L) delay(delayMs)
            val config = prefs.getSnapshot().globalConfig
            if (config.syncAutoEnabled && SyncProviderType.parse(config.syncProvider) != SyncProviderType.NONE) {
                val res = syncProgressFast(activeBookId = null, silent = true, forceWrite = force)
                if (res.isSuccess) {
                    progressDirty.set(false)
                }
            }
        }
    }

    /**
     * 兼容旧入口：3 秒防抖后静默同步一次；翻页绝不调用以防 429 限频。
     */
    fun scheduleDebouncedPush() {
        debouncedPushJob?.cancel()
        debouncedPushJob = bgScope.launch {
            delay(3000L)
            val config = prefs.getSnapshot().globalConfig
            if (config.syncAutoEnabled && SyncProviderType.parse(config.syncProvider) != SyncProviderType.NONE) {
                val res = syncProgressFast(activeBookId = null, silent = true)
                if (res.isSuccess) {
                    progressDirty.set(false)
                }
            }
        }
    }

    /**
     * 轻量阅读进度快速通道（仅读写 `manifest.json` + `books_progress.json`，2~4 次 HTTP 请求）：
     * - 进书、切回前台阅读、退出阅读页时优先走此通道，提速 4~6 倍并彻底规避坚果云/WebDAV 429 限频；
     * - 若拉取合并后云端与本地完全一致且本机无脏进度，直接 0 次 PUT 返回。
     */
    suspend fun syncProgressFast(
        activeBookId: String? = null,
        silent: Boolean = true,
        forceWrite: Boolean = false
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!mutex.tryLock()) {
            return@withContext Result.success("正在同步中…")
        }
        try {
            val config = prefs.getSnapshot().globalConfig
            if (!config.syncProgressEnabled) {
                return@withContext Result.success("阅读进度同步未开启")
            }
            val driver = createDriver(config)
                ?: return@withContext Result.failure(IllegalStateException("尚未配置云同步账号"))

            _state.value = _state.value.copy(
                isSyncing = true,
                statusText = if (silent) "快速同步阅读进度…" else "正在同步阅读进度…",
                lastError = null
            )

            driver.ensureDir("")
            ensureAllBookSyncKeys()

            val now = System.currentTimeMillis()
            val localDeviceId = resolveLocalDeviceId()
            val localDeviceName = resolveLocalDeviceName()

            val remoteManifest = driver.readBytes(FILE_MANIFEST)?.let {
                runCatching { json.decodeFromString<SyncManifest>(it.toString(Charsets.UTF_8)) }.getOrNull()
            }
            val mergedTombstones = mergeTombstones(remoteManifest?.tombstones.orEmpty())
            val tombstoneMap = mergedTombstones.associateBy { "${it.entityType}:${it.entityKey}" }

            val remoteBooks = driver.readBytes(FILE_BOOKS)?.let {
                runCatching { json.decodeFromString<BooksProgressBundle>(it.toString(Charsets.UTF_8)) }.getOrNull()
            }
            val mergeOut = mergeBooksAndProgress(
                remote = remoteBooks?.books.orEmpty(),
                tombstones = tombstoneMap,
                activeBookId = activeBookId,
                allowCloudPlaceholders = config.syncBookFilesEnabled,
                localDeviceId = localDeviceId,
                localDeviceName = localDeviceName
            )
            if (mergeOut.conflict != null) {
                _state.value = _state.value.copy(activeConflict = mergeOut.conflict)
            }
            if (mergeOut.autoApplied != null) {
                _autoAppliedSync.value = mergeOut.autoApplied
            }

            val remoteNormalized = remoteBooks?.books.orEmpty().sortedBy { it.syncKey }
            val mergedNormalized = mergeOut.mergedBooks.sortedBy { it.syncKey }
            val remoteBooksChanged = remoteBooks == null || remoteNormalized != mergedNormalized
            val tombstonesChanged = remoteManifest == null ||
                mergedTombstones.sortedBy { "${it.entityType}:${it.entityKey}" } !=
                remoteManifest.tombstones.sortedBy { "${it.entityType}:${it.entityKey}" }

            if (forceWrite || progressDirty.get() || remoteBooksChanged) {
                driver.writeBytes(
                    FILE_BOOKS,
                    json.encodeToString(BooksProgressBundle(updatedAt = now, books = mergeOut.mergedBooks))
                        .toByteArray(Charsets.UTF_8)
                )
                val outManifest = (remoteManifest ?: SyncManifest()).copy(
                    schemaVersion = 1,
                    appVersion = BuildConfig.VERSION_NAME,
                    updatedAt = now,
                    deviceName = localDeviceName,
                    deviceId = localDeviceId,
                    booksUpdatedAt = now,
                    tombstones = mergedTombstones
                )
                driver.writeBytes(FILE_MANIFEST, json.encodeToString(outManifest).toByteArray(Charsets.UTF_8))
                progressDirty.set(false)
            } else if (tombstonesChanged) {
                val outManifest = (remoteManifest ?: SyncManifest()).copy(
                    schemaVersion = 1,
                    appVersion = BuildConfig.VERSION_NAME,
                    updatedAt = now,
                    deviceName = localDeviceName,
                    deviceId = localDeviceId,
                    tombstones = mergedTombstones
                )
                driver.writeBytes(FILE_MANIFEST, json.encodeToString(outManifest).toByteArray(Charsets.UTF_8))
            }

            val summary = "已同步进度 ${mergeOut.mergedBooks.size} 本"
            prefs.updateGlobalConfig {
                it.copy(syncLastAt = now, syncLastSummary = summary)
            }
            _state.value = _state.value.copy(
                isSyncing = false,
                statusText = summary,
                lastSyncedAt = now,
                lastError = null
            )
            Result.success(summary)
        } catch (t: Throwable) {
            val msg = t.message ?: "同步失败，请检查网络或账号状态"
            _state.value = _state.value.copy(
                isSyncing = false,
                statusText = "",
                lastError = msg
            )
            Result.failure(t)
        } finally {
            mutex.unlock()
        }
    }

    suspend fun syncNow(
        activeBookId: String? = null,
        silent: Boolean = false
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!mutex.tryLock()) {
            return@withContext Result.success("正在同步中…")
        }
        try {
            val config = prefs.getSnapshot().globalConfig
            val driver = createDriver(config)
                ?: return@withContext Result.failure(IllegalStateException("尚未配置云同步账号"))

            _state.value = _state.value.copy(
                isSyncing = true,
                statusText = if (silent) "静默同步中…" else "正在连接${driver.providerName}…",
                lastError = null
            )

            driver.ensureDir("")
            ensureAllBookSyncKeys()

            val now = System.currentTimeMillis()
            val localDeviceId = resolveLocalDeviceId()
            val localDeviceName = resolveLocalDeviceName()
            val statsNotes = mutableListOf<String>()

            // 1. 拉取并合并 manifest（含墓碑与模块级时间戳）
            val remoteManifest = driver.readBytes(FILE_MANIFEST)?.let {
                runCatching { json.decodeFromString<SyncManifest>(it.toString(Charsets.UTF_8)) }.getOrNull()
            }
            val mergedTombstones = mergeTombstones(remoteManifest?.tombstones.orEmpty())
            val tombstoneMap = mergedTombstones.associateBy { "${it.entityType}:${it.entityKey}" }
            val accountKey = currentAccountKey(config)
            val hasNewLocalTombstones = remoteManifest == null ||
                mergedTombstones.size != remoteManifest.tombstones.size

            var anyModuleWritten = false
            var sourcesStamp = remoteManifest?.sourcesUpdatedAt ?: 0L
            var booksStamp = remoteManifest?.booksUpdatedAt ?: 0L
            var annotationsStamp = remoteManifest?.annotationsUpdatedAt ?: 0L
            var statsStamp = remoteManifest?.statsUpdatedAt ?: 0L
            var appearanceStamp = remoteManifest?.appearanceUpdatedAt ?: 0L
            var aiHistoryStamp = remoteManifest?.aiHistoryUpdatedAt ?: 0L

            var finalSourcesCount = database.bookSourceDao().getAllSummaries().size
            val localBooksSnapshot = database.bookDao().getAll()
            var finalBooksCount = localBooksSnapshot.size
            val maxLocalBookUpdatedAt = localBooksSnapshot.maxOfOrNull { it.updatedAt } ?: 0L
            var finalAnnotationsCount = database.bookmarkDao().getAll().size + database.highlightDao().getAll().size
            var finalStatsCount = database.readingSessionDao().getAll().size
            var finalAiCount = database.aiChatDao().getAll().size

            // 2. 优先同步书源与订阅列表（静默同步支持模块时间戳短路，零改动 0 请求跳过 MB 级书源拉取）
            if (config.syncSourcesEnabled) {
                val lastSourcesStamp = readModuleStamp(accountKey, "sources_stamp")
                val lastSourcesCount = readModuleStamp(accountKey, "sources_count").toInt()
                val skipSources = shouldSkipModuleDownload(
                    silent = silent,
                    remoteStamp = sourcesStamp,
                    lastSyncedStamp = lastSourcesStamp,
                    localDirty = hasNewLocalTombstones || finalSourcesCount != lastSourcesCount
                )
                if (skipSources) {
                    statsNotes += "书源无变动"
                } else {
                    _state.value = _state.value.copy(statusText = "同步书源与订阅…")
                    val remoteSources = driver.readBytes(FILE_SOURCES)?.let {
                        runCatching { json.decodeFromString<SourcesBundle>(it.toString(Charsets.UTF_8)) }.getOrNull()
                    }
                    val mergedSources = mergeSources(remoteSources, tombstoneMap, now)
                    finalSourcesCount = mergedSources.sources.size
                    val sourcesChanged = remoteSources == null ||
                        remoteSources.sources.sortedBy { it.bookSourceUrl } != mergedSources.sources.sortedBy { it.bookSourceUrl } ||
                        remoteSources.subscriptions.sortedBy { it.url } != mergedSources.subscriptions.sortedBy { it.url }
                    if (sourcesChanged) {
                        driver.writeBytes(FILE_SOURCES, json.encodeToString(mergedSources).toByteArray(Charsets.UTF_8))
                        sourcesStamp = now
                        anyModuleWritten = true
                    }
                    statsNotes += "书源 ${mergedSources.sources.size}"
                }
            }

            // 3. 书籍进度、跨书源衔接与双轨封面同步
            var syncKeyAliases: Map<String, String> = emptyMap()
            if (config.syncProgressEnabled) {
                val lastBooksStamp = readModuleStamp(accountKey, "books_stamp")
                val lastBooksCount = readModuleStamp(accountKey, "books_count").toInt()
                val localBooksDirty = progressDirty.get() ||
                    hasNewLocalTombstones ||
                    finalBooksCount != lastBooksCount ||
                    maxLocalBookUpdatedAt > lastBooksStamp
                val skipBooks = shouldSkipModuleDownload(
                    silent = silent,
                    remoteStamp = booksStamp,
                    lastSyncedStamp = lastBooksStamp,
                    localDirty = localBooksDirty
                )
                if (skipBooks) {
                    statsNotes += "进度无变动"
                } else {
                    _state.value = _state.value.copy(statusText = "同步阅读进度与书架…")
                    val remoteBooks = driver.readBytes(FILE_BOOKS)?.let {
                        runCatching { json.decodeFromString<BooksProgressBundle>(it.toString(Charsets.UTF_8)) }.getOrNull()
                    }
                    val mergeOut = mergeBooksAndProgress(
                        remote = remoteBooks?.books.orEmpty(),
                        tombstones = tombstoneMap,
                        activeBookId = activeBookId,
                        allowCloudPlaceholders = config.syncBookFilesEnabled,
                        localDeviceId = localDeviceId,
                        localDeviceName = localDeviceName
                    )
                    syncKeyAliases = mergeOut.syncKeyAliases
                    if (mergeOut.conflict != null) {
                        _state.value = _state.value.copy(activeConflict = mergeOut.conflict)
                    }
                    if (mergeOut.autoApplied != null) {
                        _autoAppliedSync.value = mergeOut.autoApplied
                    }
                    _state.value = _state.value.copy(statusText = "同步书籍封面…")
                    val booksWithCovers = syncCoversIfNeeded(driver, mergeOut.mergedBooks)
                    val finalBooks = if (config.syncBookFilesEnabled) {
                        _state.value = _state.value.copy(statusText = "同步书库文件索引…")
                        uploadMissingBookFilesIfNeeded(driver, booksWithCovers)
                    } else {
                        booksWithCovers
                    }
                    finalBooksCount = database.bookDao().getAll().size
                    val booksChanged = remoteBooks == null ||
                        remoteBooks.books.sortedBy { it.syncKey } != finalBooks.sortedBy { it.syncKey }
                    if (booksChanged || progressDirty.get()) {
                        driver.writeBytes(
                            FILE_BOOKS,
                            json.encodeToString(BooksProgressBundle(updatedAt = now, books = finalBooks))
                                .toByteArray(Charsets.UTF_8)
                        )
                        booksStamp = now
                        anyModuleWritten = true
                        progressDirty.set(false)
                    }
                    statsNotes += "进度 ${finalBooks.size} 本"
                }
            }

            // 4. 书签与划线批注（时间戳短路 + 透传 syncKeyAliases）
            if (config.syncAnnotationsEnabled) {
                val lastAnnStamp = readModuleStamp(accountKey, "annotations_stamp")
                val lastAnnCount = readModuleStamp(accountKey, "annotations_count").toInt()
                val skipAnn = shouldSkipModuleDownload(
                    silent = silent,
                    remoteStamp = annotationsStamp,
                    lastSyncedStamp = lastAnnStamp,
                    localDirty = hasNewLocalTombstones || finalAnnotationsCount != lastAnnCount || syncKeyAliases.isNotEmpty()
                )
                if (!skipAnn) {
                    _state.value = _state.value.copy(statusText = "同步书签与笔记…")
                    val remoteAnn = driver.readBytes(FILE_ANNOTATIONS)?.let {
                        runCatching { json.decodeFromString<AnnotationBundle>(it.toString(Charsets.UTF_8)) }.getOrNull()
                    }
                    val mergedAnn = mergeAnnotations(remoteAnn, tombstoneMap, now, syncKeyAliases)
                    finalAnnotationsCount = mergedAnn.bookmarks.size + mergedAnn.highlights.size
                    val annChanged = remoteAnn == null ||
                        remoteAnn.bookmarks.sortedBy { it.entityKey } != mergedAnn.bookmarks.sortedBy { it.entityKey } ||
                        remoteAnn.highlights.sortedBy { it.entityKey } != mergedAnn.highlights.sortedBy { it.entityKey }
                    if (annChanged) {
                        driver.writeBytes(FILE_ANNOTATIONS, json.encodeToString(mergedAnn).toByteArray(Charsets.UTF_8))
                        annotationsStamp = now
                        anyModuleWritten = true
                    }
                    statsNotes += "笔记 ${mergedAnn.highlights.size} / 书签 ${mergedAnn.bookmarks.size}"
                }
            }

            // 5. 阅读时长统计（时间戳短路，无变化 0 请求跳过）
            if (config.syncStatsEnabled) {
                val lastStatsStamp = readModuleStamp(accountKey, "stats_stamp")
                val lastStatsCount = readModuleStamp(accountKey, "stats_count").toInt()
                val skipStats = shouldSkipModuleDownload(
                    silent = silent,
                    remoteStamp = statsStamp,
                    lastSyncedStamp = lastStatsStamp,
                    localDirty = finalStatsCount != lastStatsCount || syncKeyAliases.isNotEmpty()
                )
                if (!skipStats) {
                    _state.value = _state.value.copy(statusText = "同步阅读统计…")
                    val remoteStats = driver.readBytes(FILE_STATS)?.let {
                        runCatching { json.decodeFromString<StatsBundle>(it.toString(Charsets.UTF_8)) }.getOrNull()
                    }
                    val mergedStats = mergeStats(remoteStats, now, syncKeyAliases)
                    finalStatsCount = mergedStats.sessions.size
                    val statsChanged = remoteStats == null ||
                        remoteStats.sessions.sortedBy { it.entityKey } != mergedStats.sessions.sortedBy { it.entityKey }
                    if (statsChanged) {
                        driver.writeBytes(FILE_STATS, json.encodeToString(mergedStats).toByteArray(Charsets.UTF_8))
                        statsStamp = now
                        anyModuleWritten = true
                    }
                    statsNotes += "记录 ${mergedStats.sessions.size} 条"
                }
            }

            // 6. 外观排版设置（严格脱敏 + 时间戳短路）
            if (config.syncAppearanceEnabled) {
                val latestGlobal = prefs.getSnapshot().globalConfig
                val localStamp = latestGlobal.appearanceUpdatedAt
                val lastAppStamp = readModuleStamp(accountKey, "appearance_stamp")
                val skipApp = shouldSkipModuleDownload(
                    silent = silent,
                    remoteStamp = appearanceStamp,
                    lastSyncedStamp = lastAppStamp,
                    localDirty = localStamp > lastAppStamp
                )
                if (!skipApp) {
                    _state.value = _state.value.copy(statusText = "同步外观设置…")
                    val remoteApp = driver.readBytes(FILE_APPEARANCE)?.let {
                        runCatching { json.decodeFromString<SyncedAppearance>(it.toString(Charsets.UTF_8)) }.getOrNull()
                    }
                    val localApp = SyncedAppearance.fromConfig(
                        latestGlobal,
                        updatedAt = if (localStamp > 0L) localStamp else now
                    )
                    val outApp = if (remoteApp != null && remoteApp.updatedAt > localStamp) {
                        prefs.updateGlobalConfig { cur ->
                            remoteApp.applyTo(cur).copy(appearanceUpdatedAt = remoteApp.updatedAt)
                        }
                        remoteApp
                    } else {
                        if (localStamp == 0L) {
                            prefs.updateGlobalConfig { it.copy(appearanceUpdatedAt = localApp.updatedAt) }
                        }
                        localApp
                    }
                    if (remoteApp == null || remoteApp != outApp) {
                        driver.writeBytes(FILE_APPEARANCE, json.encodeToString(outApp).toByteArray(Charsets.UTF_8))
                        appearanceStamp = now
                        anyModuleWritten = true
                    }
                    statsNotes += "外观"
                }
            }

            // 7. AI 伴读聊天记录（默认关闭 + 时间戳短路）
            if (config.syncAiHistoryEnabled) {
                val lastAiStamp = readModuleStamp(accountKey, "ai_stamp")
                val lastAiCount = readModuleStamp(accountKey, "ai_count").toInt()
                val skipAi = shouldSkipModuleDownload(
                    silent = silent,
                    remoteStamp = aiHistoryStamp,
                    lastSyncedStamp = lastAiStamp,
                    localDirty = hasNewLocalTombstones || finalAiCount != lastAiCount || syncKeyAliases.isNotEmpty()
                )
                if (!skipAi) {
                    _state.value = _state.value.copy(statusText = "同步伴读记录…")
                    val remoteAi = driver.readBytes(FILE_AI_HISTORY)?.let {
                        runCatching { json.decodeFromString<AiHistoryBundle>(it.toString(Charsets.UTF_8)) }.getOrNull()
                    }
                    val mergedAi = mergeAiHistory(remoteAi, tombstoneMap, now, syncKeyAliases)
                    finalAiCount = mergedAi.messages.size
                    val aiChanged = remoteAi == null ||
                        remoteAi.messages.sortedBy { it.entityKey } != mergedAi.messages.sortedBy { it.entityKey }
                    if (aiChanged) {
                        driver.writeBytes(FILE_AI_HISTORY, json.encodeToString(mergedAi).toByteArray(Charsets.UTF_8))
                        aiHistoryStamp = now
                        anyModuleWritten = true
                    }
                    statsNotes += "伴读 ${mergedAi.messages.size} 条"
                }
            }

            // 8. 仅当存在模块改动或墓碑变化时回写 manifest
            val tombstonesChanged = remoteManifest == null ||
                mergedTombstones.sortedBy { "${it.entityType}:${it.entityKey}" } !=
                remoteManifest.tombstones.sortedBy { "${it.entityType}:${it.entityKey}" }
            if (anyModuleWritten || tombstonesChanged) {
                val outManifest = SyncManifest(
                    schemaVersion = 1,
                    appVersion = BuildConfig.VERSION_NAME,
                    updatedAt = now,
                    deviceName = localDeviceName,
                    deviceId = localDeviceId,
                    booksUpdatedAt = booksStamp,
                    sourcesUpdatedAt = sourcesStamp,
                    annotationsUpdatedAt = annotationsStamp,
                    statsUpdatedAt = statsStamp,
                    appearanceUpdatedAt = appearanceStamp,
                    aiHistoryUpdatedAt = aiHistoryStamp,
                    tombstones = mergedTombstones
                )
                driver.writeBytes(FILE_MANIFEST, json.encodeToString(outManifest).toByteArray(Charsets.UTF_8))
            }

            saveModuleStamps(
                accountKey = accountKey,
                sourcesStamp = sourcesStamp,
                sourcesCount = finalSourcesCount,
                booksStamp = booksStamp,
                booksCount = finalBooksCount,
                annotationsStamp = annotationsStamp,
                annotationsCount = finalAnnotationsCount,
                statsStamp = statsStamp,
                statsCount = finalStatsCount,
                appearanceStamp = appearanceStamp,
                aiHistoryStamp = aiHistoryStamp,
                aiCount = finalAiCount
            )

            val summary = if (statsNotes.isEmpty()) "已是最新" else "已同步：${statsNotes.joinToString(" · ")}"
            prefs.updateGlobalConfig {
                it.copy(syncLastAt = now, syncLastSummary = summary)
            }
            _state.value = _state.value.copy(
                isSyncing = false,
                statusText = summary,
                lastSyncedAt = now,
                lastError = null
            )
            Result.success(summary)
        } catch (t: Throwable) {
            val msg = t.message ?: "同步失败，请检查网络或账号状态"
            _state.value = _state.value.copy(
                isSyncing = false,
                statusText = "",
                lastError = msg
            )
            Result.failure(t)
        } finally {
            mutex.unlock()
        }
    }

    /**
     * 按需下载书架上的云端书籍占位项并调用本地解析器导入打开。
     */
    suspend fun downloadCloudBook(book: BookEntity): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getSnapshot().globalConfig
            val driver = createDriver(config)
                ?: throw IllegalStateException("请先在设置中连接云同步账号")
            val remotePath = book.sourceUri?.removePrefix("cloud://")
                ?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("云端文件路径缺失")
            val fileName = remotePath.substringAfterLast('/')
            val bytes = driver.readBytes(remotePath)
                ?: throw IllegalStateException("云端未找到该书籍文件：$fileName")

            val tmpFile = File(appContext.cacheDir, "cloud_import/$fileName").apply {
                parentFile?.mkdirs()
                writeBytes(bytes)
            }
            try {
                val entity = if (fileName.endsWith(".cbz", ignoreCase = true) ||
                    book.originType == "LOCAL_COMIC"
                ) {
                    val importedComic = ComicArchiveParser.importComicArchive(
                        context = appContext,
                        sourceUri = Uri.fromFile(tmpFile),
                        originalFileName = fileName
                    ).getOrThrow()
                    importedComic.copy(
                        title = importedComic.title.ifBlank { book.title },
                        author = importedComic.author.ifBlank { book.author },
                        description = book.description.ifBlank { importedComic.description },
                        coverPath = importedComic.coverPath ?: book.coverPath,
                        sourceUri = null,
                        groupName = book.groupName,
                        currentChapterIndex = book.currentChapterIndex.coerceIn(0, (importedComic.chapterCount - 1).coerceAtLeast(0)),
                        currentCharOffset = book.currentCharOffset,
                        overallProgress = book.overallProgress,
                        totalReadSeconds = book.totalReadSeconds,
                        isFinished = book.isFinished,
                        isPinned = book.isPinned,
                        addedAt = book.addedAt,
                        lastReadAt = book.lastReadAt,
                        updatedAt = System.currentTimeMillis(),
                        syncKey = book.syncKey,
                        lastChapterTitle = book.lastChapterTitle
                    )
                } else {
                    val parsed = epubParser.importLocalBook(
                        sourceUri = Uri.fromFile(tmpFile).toString(),
                        originalFileName = fileName
                    ).getOrThrow()

                    BookEntity(
                        bookId = parsed.bookId,
                        title = parsed.title.ifBlank { book.title },
                        author = parsed.author.ifBlank { book.author },
                        language = parsed.language,
                        description = parsed.description.ifBlank { book.description },
                        publisher = parsed.publisher,
                        isbn = parsed.isbn,
                        coverPath = parsed.coverPath ?: book.coverPath,
                        rootDir = parsed.rootDir,
                        sourceUri = null,
                        originType = parsed.originType.name,
                        groupName = book.groupName,
                        chapterCount = parsed.spine.size,
                        totalCharCount = parsed.totalCharCount,
                        currentChapterIndex = book.currentChapterIndex,
                        currentCharOffset = book.currentCharOffset,
                        overallProgress = book.overallProgress,
                        totalReadSeconds = book.totalReadSeconds,
                        isFinished = book.isFinished,
                        isPinned = book.isPinned,
                        addedAt = book.addedAt,
                        lastReadAt = book.lastReadAt,
                        updatedAt = System.currentTimeMillis(),
                        syncKey = book.syncKey,
                        lastChapterTitle = book.lastChapterTitle
                    )
                }
                // 原子事务迁移子表（书签/划线/阅读记录/AI对话/记忆），避免 deleteById 外键 CASCADE 清空全部云同步数据
                database.withTransaction {
                    database.bookDao().upsert(entity)
                    if (entity.bookId != book.bookId) {
                        database.bookmarkDao().migrateBookId(book.bookId, entity.bookId)
                        database.highlightDao().migrateBookId(book.bookId, entity.bookId)
                        database.readingSessionDao().migrateBookId(book.bookId, entity.bookId)
                        database.aiChatDao().migrateBookId(book.bookId, entity.bookId)
                        database.bookAiMemoryDao().migrateBookId(book.bookId, entity.bookId)
                        database.bookDao().deleteById(book.bookId)
                    }
                }
                onStatsMutated()
                entity.bookId
            } finally {
                tmpFile.delete()
            }
        }
    }

    suspend fun exportLocalBackupZip(): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            ensureAllBookSyncKeys()
            val config = prefs.getSnapshot().globalConfig
            val now = System.currentTimeMillis()
            val tombstones = database.syncTombstoneDao().getAll().map {
                SyncedTombstone(it.entityType, it.entityKey, it.deletedAt)
            }
            val manifest = SyncManifest(
                schemaVersion = 1,
                appVersion = BuildConfig.VERSION_NAME,
                updatedAt = now,
                deviceName = "${Build.BRAND} ${Build.MODEL}".trim(),
                tombstones = tombstones
            )
            val booksBundle = BooksProgressBundle(
                updatedAt = now,
                books = database.bookDao().getAll().map { it.toSyncedRecord(null, 0L, resolveChapterTitleForSync(it)) }
            )
            val annBundle = buildLocalAnnotationBundle(now)
            val statsBundle = buildLocalStatsBundle(now, config.dailyReadingGoalMinutes)
            val sourcesBundle = buildLocalSourcesBundle(now)
            val appearance = SyncedAppearance.fromConfig(config, now)
            val aiBundle = buildLocalAiHistoryBundle(now)
            val replaceRulesBundle = ReplaceRulesBundle(
                updatedAt = now,
                rules = database.replaceRuleDao().getAll().map { r ->
                    SyncedReplaceRule(
                        name = r.name,
                        groupName = r.groupName,
                        pattern = r.pattern,
                        replacement = r.replacement,
                        isRegex = r.isRegex,
                        scope = r.scope,
                        excludeScope = r.excludeScope,
                        scopeTitle = r.scopeTitle,
                        scopeContent = r.scopeContent,
                        isEnabled = r.isEnabled,
                        isBuiltIn = r.isBuiltIn,
                        updatedAt = r.updatedAt
                    )
                }
            )

            LocalBackupZipCodec.encode(
                LocalBackupArchive(
                    manifest = manifest,
                    books = booksBundle,
                    annotations = annBundle,
                    stats = statsBundle,
                    sources = sourcesBundle,
                    appearance = appearance,
                    aiHistory = aiBundle,
                    replaceRules = replaceRulesBundle
                )
            )
        }
    }

    suspend fun importLocalBackupZip(zipBytes: ByteArray): Result<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                ensureAllBookSyncKeys()
                val archive = LocalBackupZipCodec.decode(zipBytes)
                val tombstoneMap = mergeTombstones(archive.manifest.tombstones)
                    .associateBy { "${it.entityType}:${it.entityKey}" }
                val now = System.currentTimeMillis()

                archive.sources?.let { mergeSources(it, tombstoneMap, now) }
                var aliases: Map<String, String> = emptyMap()
                val skippedLocalBooks = archive.books?.let { bundle ->
                    val beforeIds = database.bookDao().getAll().map { it.syncKey }.toSet()
                    val mergeOut = mergeBooksAndProgress(bundle.books, tombstoneMap, activeBookId = null, allowCloudPlaceholders = false)
                    aliases = mergeOut.syncKeyAliases
                    val afterIds = database.bookDao().getAll().map { it.syncKey }.toSet()
                    bundle.books.count { b ->
                        !BookFingerprintMatcher.isOnlineOrigin(b.originType, b.onlineBookUrl) &&
                            b.syncKey !in beforeIds &&
                            b.syncKey !in afterIds &&
                            b.syncKey !in aliases
                    }
                } ?: 0
                archive.annotations?.let { mergeAnnotations(it, tombstoneMap, now, aliases) }
                archive.stats?.let { mergeStats(it, now, aliases) }
                archive.appearance?.let { app ->
                    prefs.updateGlobalConfig {
                        app.applyTo(it).copy(appearanceUpdatedAt = app.updatedAt.takeIf { ts -> ts > 0L } ?: now)
                    }
                }
                archive.aiHistory?.let { mergeAiHistory(it, tombstoneMap, now, aliases) }
                archive.replaceRules?.let { bundle ->
                    if (bundle.rules.isNotEmpty()) {
                        val existing = database.replaceRuleDao().getAll()
                        val byNamePattern = existing.associateBy { "${it.name}::${it.pattern}" }
                        val toUpsert = bundle.rules.map { sr ->
                            val old = byNamePattern["${sr.name}::${sr.pattern}"]
                            com.luminaread.app.data.db.ReplaceRuleEntity(
                                id = old?.id ?: 0L,
                                name = sr.name,
                                groupName = sr.groupName,
                                pattern = sr.pattern,
                                replacement = sr.replacement,
                                isRegex = sr.isRegex,
                                scope = sr.scope,
                                excludeScope = sr.excludeScope,
                                scopeTitle = sr.scopeTitle,
                                scopeContent = sr.scopeContent,
                                isEnabled = sr.isEnabled,
                                isBuiltIn = sr.isBuiltIn,
                                updatedAt = sr.updatedAt.takeIf { it > 0L } ?: now
                            )
                        }
                        database.replaceRuleDao().upsertAll(toUpsert)
                    }
                }

                val msg = if (skippedLocalBooks > 0) {
                    "已恢复备份数据（另有 $skippedLocalBooks 本未导入原文件的本地书待导入后自动匹配）"
                } else {
                    "已从备份无损恢复外观、书架、笔记、书源与净化规则"
                }
                _state.value = _state.value.copy(statusText = msg, lastSyncedAt = now, lastError = null)
                msg
            }
        }
    }

    suspend fun recordDeletionTombstone(entityType: String, entityKey: String) {
        if (entityKey.isBlank()) return
        database.syncTombstoneDao().upsert(
            SyncTombstoneEntity(
                entityType = entityType,
                entityKey = entityKey,
                deletedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun recordDeletionTombstonesBatch(entityType: String, entityKeys: Collection<String>) {
        if (entityKeys.isEmpty()) return
        val now = System.currentTimeMillis()
        val entities = entityKeys
            .asSequence()
            .filter { it.isNotBlank() }
            .distinct()
            .map { key -> SyncTombstoneEntity(entityType = entityType, entityKey = key, deletedAt = now) }
            .toList()
        entities.chunked(400).forEach { chunk ->
            database.syncTombstoneDao().upsertAll(chunk)
        }
    }

    private suspend fun ensureAllBookSyncKeys() {
        val books = database.bookDao().getAll()
        for (book in books) {
            if (book.syncKey.isBlank()) {
                val key = BookFingerprintMatcher.computeForBook(book)
                database.bookDao().updateSyncKey(book.bookId, key)
            }
        }
    }

    private suspend fun mergeTombstones(remote: List<SyncedTombstone>): List<SyncedTombstone> {
        val dao = database.syncTombstoneDao()
        val cutoff = System.currentTimeMillis() - 90L * 86_400_000L
        dao.deleteOlderThan(cutoff)

        val local = dao.getAll().associateBy { "${it.entityType}:${it.entityKey}" }.toMutableMap()
        val toInsert = mutableListOf<SyncTombstoneEntity>()
        for (r in remote) {
            if (r.deletedAt < cutoff) continue
            val k = "${r.entityType}:${r.entityKey}"
            val existing = local[k]
            if (existing == null || r.deletedAt > existing.deletedAt) {
                val entity = SyncTombstoneEntity(r.entityType, r.entityKey, r.deletedAt)
                local[k] = entity
                toInsert.add(entity)
            }
        }
        if (toInsert.isNotEmpty()) dao.upsertAll(toInsert)
        return local.values.map { SyncedTombstone(it.entityType, it.entityKey, it.deletedAt) }
    }

    private data class BookMergeOutcome(
        val mergedBooks: List<SyncedBookRecord>,
        val conflict: SyncConflict?,
        val autoApplied: SyncConflict?,
        val syncKeyAliases: Map<String, String>
    )

    private suspend fun resolveChapterTitleForSync(book: BookEntity): String {
        if (book.lastChapterTitle.isNotBlank()) return book.lastChapterTitle
        return runCatching {
            database.chapterCacheDao().getChapter(book.bookId, book.currentChapterIndex)?.title.orEmpty()
        }.getOrDefault("")
    }

    private fun hasUsableLocalCover(coverPath: String?): Boolean {
        if (coverPath.isNullOrBlank()) return false
        if (coverPath.startsWith("http://", true) || coverPath.startsWith("https://", true)) return true
        return File(coverPath).let { it.isFile && it.length() > 64L }
    }

    private suspend fun mergeBooksAndProgress(
        remote: List<SyncedBookRecord>,
        tombstones: Map<String, SyncedTombstone>,
        activeBookId: String?,
        allowCloudPlaceholders: Boolean,
        localDeviceId: String = "",
        localDeviceName: String = ""
    ): BookMergeOutcome {
        val bookDao = database.bookDao()
        val enabledSourceUrls = database.bookSourceDao().getAllSummaries()
            .filter { it.enabled }
            .map { it.bookSourceUrl }
            .toSet()
        val localBooks = bookDao.getAll().map {
            if (it.syncKey.isBlank()) it.copy(syncKey = BookFingerprintMatcher.computeForBook(it)) else it
        }
        val aliveLocalBooks = mutableListOf<BookEntity>()
        val mergedMap = linkedMapOf<String, SyncedBookRecord>()
        val syncKeyAliases = mutableMapOf<String, String>()

        for (local in localBooks) {
            val tomb = tombstones["${SyncEntityTypes.BOOK}:${local.syncKey}"]
            if (tomb != null && tomb.deletedAt > local.updatedAt) {
                if (activeBookId == null || activeBookId != local.bookId) {
                    runCatching {
                        com.luminaread.app.core.storage.BookStorageCleaner.purgeBookFiles(
                            context = appContext,
                            bookId = local.bookId,
                            coverPath = local.coverPath,
                            syncKey = local.syncKey
                        )
                    }
                    runCatching { bookDao.deleteById(local.bookId) }
                }
                continue
            }
            aliveLocalBooks.add(local)
            val chTitle = resolveChapterTitleForSync(local)
            mergedMap[local.syncKey] = local.toSyncedRecord(
                remoteFileName = null,
                remoteFileSize = 0L,
                chapterTitle = chTitle,
                deviceId = localDeviceId,
                deviceName = localDeviceName
            )
        }

        var conflict: SyncConflict? = null
        var autoApplied: SyncConflict? = null
        for (r in remote) {
            val tomb = tombstones["${SyncEntityTypes.BOOK}:${r.syncKey}"]
            if (tomb != null && tomb.deletedAt >= r.updatedAt) continue

            val localMatch = BookFingerprintMatcher.findBestLocalMatch(
                remoteSyncKey = r.syncKey,
                remoteTitle = r.title,
                remoteAuthor = r.author,
                remoteOriginType = r.originType,
                localBooks = aliveLocalBooks
            )

            if (localMatch != null) {
                if (r.syncKey != localMatch.syncKey) {
                    syncKeyAliases[r.syncKey] = localMatch.syncKey
                }
                val mergedReadSec = maxOf(localMatch.totalReadSeconds, r.totalReadSeconds)
                val chapterGap = abs(r.currentChapterIndex - localMatch.currentChapterIndex)
                val offsetGap = abs(r.currentCharOffset - localMatch.currentCharOffset)
                val isComicBook = BookFingerprintMatcher.isComicOrigin(localMatch.originType)
                val hasMeaningfulProgressDiff = chapterGap >= 1 ||
                    (isComicBook && offsetGap >= 1) ||
                    (!isComicBook && offsetGap >= 180)
                val isCurrentlyReadingThis = activeBookId != null && activeBookId == localMatch.bookId
                val userAlreadyNavigated = isCurrentlyReadingThis && hasUserNavigatedInSession(localMatch.bookId)
                val remoteIsFromOtherDevice = r.lastDeviceId.isNotBlank() &&
                    localDeviceId.isNotBlank() &&
                    r.lastDeviceId != localDeviceId
                val adoptRemoteProgress = shouldAdoptRemoteProgress(
                    localUpdatedAt = localMatch.updatedAt,
                    remoteUpdatedAt = r.updatedAt,
                    localChapterIndex = localMatch.currentChapterIndex,
                    remoteChapterIndex = r.currentChapterIndex,
                    localCharOffset = localMatch.currentCharOffset,
                    remoteCharOffset = r.currentCharOffset,
                    isOtherDevice = remoteIsFromOtherDevice,
                    userAlreadyNavigatedInSession = userAlreadyNavigated
                )

                // 封面/作者/简介温和补全：本机缺失（或本地文件失效）时自动接纳远端网络封面与信息
                val patchedCover = if (hasUsableLocalCover(localMatch.coverPath)) {
                    localMatch.coverPath
                } else {
                    r.coverUrl?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                        ?: localMatch.coverPath
                }
                val patchedAuthor = localMatch.author.ifBlank { r.author }
                val patchedDesc = localMatch.description.ifBlank { r.description }

                // 跨书源智能保留策略：
                // - 本机已有有效且启用中的书源 -> 保留本机书源不强制覆盖，靠 currentChapterTitle 实现跨书源精准续读；
                // - 本机书源缺失/已停用且远端源在本机可用 -> 自动无感切换至远端可用源并清理旧章缓存。
                val localIsOnline = BookFingerprintMatcher.isOnlineOrigin(localMatch.originType, localMatch.onlineBookUrl)
                val localSourceHealthy = !localMatch.sourceUrl.isNullOrBlank() && localMatch.sourceUrl in enabledSourceUrls
                val remoteSourceHealthy = !r.sourceUrl.isNullOrBlank() && !r.onlineBookUrl.isNullOrBlank() && r.sourceUrl in enabledSourceUrls
                val adoptRemoteSource = localIsOnline && !localSourceHealthy && remoteSourceHealthy &&
                    (r.sourceUrl != localMatch.sourceUrl || r.onlineBookUrl != localMatch.onlineBookUrl)

                val effectiveSourceUrl = if (adoptRemoteSource) r.sourceUrl else localMatch.sourceUrl
                val effectiveOnlineUrl = if (adoptRemoteSource) r.onlineBookUrl else localMatch.onlineBookUrl
                val effectiveChapterCount = if (adoptRemoteSource && r.chapterCount > 0) r.chapterCount else localMatch.chapterCount
                val effectiveCachedCount = if (adoptRemoteSource) 0 else localMatch.cachedChapterCount

                if (adoptRemoteSource) {
                    runCatching { database.chapterCacheDao().deleteForBook(localMatch.bookId) }
                }

                val mergedRemoteCoverName = r.remoteCoverName ?: mergedMap[localMatch.syncKey]?.remoteCoverName
                val mergedCoverUrl = patchedCover?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                    ?: r.coverUrl
                    ?: mergedMap[localMatch.syncKey]?.coverUrl

                if (adoptRemoteProgress) {
                    val effectiveChapterTitle = r.currentChapterTitle.ifBlank { localMatch.lastChapterTitle }
                    val prevChapterTitle = resolveChapterTitleForSync(localMatch)
                    val adoptedUpdatedAt = maxOf(r.updatedAt, localMatch.updatedAt)
                    val promptInsteadOfForceJump = shouldPromptConflictInsteadOfAutoJump(
                        isCurrentlyReadingThis = isCurrentlyReadingThis,
                        userAlreadyNavigatedInSession = userAlreadyNavigated,
                        hasMeaningfulProgressDiff = hasMeaningfulProgressDiff
                    )
                    if (promptInsteadOfForceJump) {
                        // 用户正在本机翻页阅读时绝不强行打断跳页：弹出温和确认条，由用户自主决定是否切去远端进度
                        conflict = SyncConflict(
                            bookId = localMatch.bookId,
                            syncKey = localMatch.syncKey,
                            remoteChapterIndex = r.currentChapterIndex,
                            remoteCharOffset = r.currentCharOffset,
                            remoteOverallProgress = r.overallProgress,
                            remoteUpdatedAt = adoptedUpdatedAt,
                            remoteChapterTitle = effectiveChapterTitle,
                            isSameChapter = chapterGap == 0,
                            isComic = isComicBook,
                            remoteDeviceName = r.lastDeviceName,
                            previousChapterIndex = localMatch.currentChapterIndex,
                            previousCharOffset = localMatch.currentCharOffset,
                            previousChapterTitle = prevChapterTitle,
                            previousOverallProgress = localMatch.overallProgress
                        )
                    } else {
                        bookDao.upsert(
                            localMatch.copy(
                                author = patchedAuthor,
                                description = patchedDesc,
                                coverPath = patchedCover,
                                sourceUrl = effectiveSourceUrl,
                                onlineBookUrl = effectiveOnlineUrl,
                                chapterCount = effectiveChapterCount,
                                cachedChapterCount = effectiveCachedCount,
                                currentChapterIndex = r.currentChapterIndex,
                                currentCharOffset = r.currentCharOffset,
                                overallProgress = r.overallProgress,
                                totalReadSeconds = mergedReadSec,
                                isFinished = localMatch.isFinished || r.isFinished,
                                isPinned = r.isPinned,
                                groupName = r.groupName,
                                lastReadAt = maxOf(localMatch.lastReadAt, r.lastReadAt),
                                updatedAt = adoptedUpdatedAt,
                                syncKey = localMatch.syncKey,
                                lastChapterTitle = effectiveChapterTitle
                            )
                        )
                        if (hasMeaningfulProgressDiff) {
                            val jumpInfo = SyncConflict(
                                bookId = localMatch.bookId,
                                syncKey = localMatch.syncKey,
                                remoteChapterIndex = r.currentChapterIndex,
                                remoteCharOffset = r.currentCharOffset,
                                remoteOverallProgress = r.overallProgress,
                                remoteUpdatedAt = adoptedUpdatedAt,
                                remoteChapterTitle = effectiveChapterTitle,
                                isSameChapter = chapterGap == 0,
                                isComic = isComicBook,
                                remoteDeviceName = r.lastDeviceName,
                                previousChapterIndex = localMatch.currentChapterIndex,
                                previousCharOffset = localMatch.currentCharOffset,
                                previousChapterTitle = prevChapterTitle,
                                previousOverallProgress = localMatch.overallProgress
                            )
                            if (isCurrentlyReadingThis) {
                                autoApplied = jumpInfo
                            } else {
                                // 书架阶段先同步完远端进度：暂存撤销提示，进书瞬间仍能看到「已同步自某设备 · 返回原章节」
                                pendingAutoJumpHints[localMatch.bookId] = jumpInfo to System.currentTimeMillis()
                            }
                        }
                        mergedMap[localMatch.syncKey] = r.copy(
                            syncKey = localMatch.syncKey,
                            author = patchedAuthor,
                            description = patchedDesc,
                            coverUrl = mergedCoverUrl,
                            remoteCoverName = mergedRemoteCoverName,
                            currentChapterTitle = effectiveChapterTitle,
                            totalReadSeconds = mergedReadSec,
                            updatedAt = adoptedUpdatedAt,
                            remoteFileName = r.remoteFileName ?: mergedMap[localMatch.syncKey]?.remoteFileName,
                            remoteFileSize = if (r.remoteFileSize > 0L) r.remoteFileSize else (mergedMap[localMatch.syncKey]?.remoteFileSize ?: 0L)
                        )
                    }
                } else {
                    val needPatchLocal = mergedReadSec > localMatch.totalReadSeconds ||
                        patchedCover != localMatch.coverPath ||
                        patchedAuthor != localMatch.author ||
                        patchedDesc != localMatch.description ||
                        adoptRemoteSource ||
                        (localMatch.lastChapterTitle.isBlank() && r.currentChapterTitle.isNotBlank())
                    val updatedLocal = localMatch.copy(
                        author = patchedAuthor,
                        description = patchedDesc,
                        coverPath = patchedCover,
                        sourceUrl = effectiveSourceUrl,
                        onlineBookUrl = effectiveOnlineUrl,
                        chapterCount = effectiveChapterCount,
                        cachedChapterCount = effectiveCachedCount,
                        totalReadSeconds = mergedReadSec,
                        lastChapterTitle = localMatch.lastChapterTitle.ifBlank { r.currentChapterTitle }
                    )
                    if (needPatchLocal) {
                        bookDao.upsert(updatedLocal)
                    }
                    val chTitle = resolveChapterTitleForSync(updatedLocal)
                    val sameProgress = updatedLocal.currentChapterIndex == r.currentChapterIndex &&
                        updatedLocal.currentCharOffset == r.currentCharOffset &&
                        updatedLocal.updatedAt == r.updatedAt
                    mergedMap[localMatch.syncKey] = updatedLocal.toSyncedRecord(
                        remoteFileName = r.remoteFileName,
                        remoteFileSize = r.remoteFileSize,
                        chapterTitle = chTitle,
                        deviceId = if (sameProgress && r.lastDeviceId.isNotBlank()) r.lastDeviceId else localDeviceId,
                        deviceName = if (sameProgress && r.lastDeviceName.isNotBlank()) r.lastDeviceName else localDeviceName
                    ).copy(
                        coverUrl = mergedCoverUrl,
                        remoteCoverName = mergedRemoteCoverName,
                        totalReadSeconds = mergedReadSec
                    )
                }
            } else {
                // 本机尚未导入该书
                val isOnline = BookFingerprintMatcher.isOnlineOrigin(r.originType, r.onlineBookUrl)
                val isComic = BookFingerprintMatcher.isComicOrigin(r.originType)
                val validCoverUrl = r.coverUrl?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                if (isOnline && !r.onlineBookUrl.isNullOrBlank()) {
                    val normalizedOrigin = if (isComic) "ONLINE_COMIC" else "ONLINE"
                    val cleanKeyPart = r.syncKey.substringAfter(':').ifBlank { BookFingerprintMatcher.sha256Short(r.title) }
                    val newBookId = if (isComic) "comic_online_$cleanKeyPart" else "online_$cleanKeyPart"
                    val created = BookEntity(
                        bookId = newBookId,
                        title = r.title,
                        author = r.author,
                        description = r.description,
                        coverPath = validCoverUrl,
                        rootDir = "",
                        originType = normalizedOrigin,
                        sourceUrl = r.sourceUrl,
                        onlineBookUrl = r.onlineBookUrl,
                        groupName = r.groupName,
                        chapterCount = r.chapterCount,
                        totalCharCount = r.totalCharCount,
                        currentChapterIndex = r.currentChapterIndex,
                        currentCharOffset = r.currentCharOffset,
                        overallProgress = r.overallProgress,
                        totalReadSeconds = r.totalReadSeconds,
                        isFinished = r.isFinished,
                        isPinned = r.isPinned,
                        addedAt = r.addedAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
                        lastReadAt = r.lastReadAt,
                        updatedAt = r.updatedAt,
                        syncKey = r.syncKey,
                        lastChapterTitle = r.currentChapterTitle
                    )
                    bookDao.upsert(created)
                    aliveLocalBooks.add(created)
                } else if (allowCloudPlaceholders && !r.remoteFileName.isNullOrBlank()) {
                    val cleanKeyPart = r.syncKey.substringAfter(':').ifBlank { BookFingerprintMatcher.sha256Short(r.title) }
                    val created = BookEntity(
                        bookId = "cloud_$cleanKeyPart",
                        title = r.title,
                        author = r.author,
                        description = r.description,
                        coverPath = validCoverUrl,
                        rootDir = "",
                        sourceUri = "cloud://$DIR_BOOKS/${r.remoteFileName}",
                        originType = ORIGIN_CLOUD_PENDING,
                        groupName = r.groupName,
                        chapterCount = r.chapterCount,
                        totalCharCount = r.totalCharCount,
                        currentChapterIndex = r.currentChapterIndex,
                        currentCharOffset = r.currentCharOffset,
                        overallProgress = r.overallProgress,
                        totalReadSeconds = r.totalReadSeconds,
                        isFinished = r.isFinished,
                        isPinned = r.isPinned,
                        addedAt = r.addedAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
                        lastReadAt = r.lastReadAt,
                        updatedAt = r.updatedAt,
                        syncKey = r.syncKey,
                        lastChapterTitle = r.currentChapterTitle
                    )
                    bookDao.upsert(created)
                    aliveLocalBooks.add(created)
                }
                mergedMap[r.syncKey] = r
            }
        }
        return BookMergeOutcome(
            mergedBooks = mergedMap.values.toList(),
            conflict = conflict,
            autoApplied = autoApplied,
            syncKeyAliases = syncKeyAliases
        )
    }

    /**
     * 双轨封面同步（轻量化 JPEG 缩略图 ≤ 420px，每张仅约 25-60KB）：
     * - 上传：将本机私有封面文件（EPUB 解压封面 / 相册自选高清封面 / 本地漫画封面）上传至云端 `covers/`；
     * - 下载：本机缺失封面（或本地路径已失效）时，优先用云端 `covers/` 缩略图落盘至 `filesDir/synced_covers/`，或用 `coverUrl` 直连。
     */
    private suspend fun syncCoversIfNeeded(
        driver: CloudStorageDriver,
        books: List<SyncedBookRecord>
    ): List<SyncedBookRecord> {
        if (books.isEmpty()) return books
        val bookDao = database.bookDao()
        val localBySync = bookDao.getAll().associateBy { it.syncKey }
        val existingRemoteCovers = runCatching { driver.list(DIR_COVERS) }.getOrDefault(emptyList())
            .filter { !it.isDir }
            .associateBy { it.name }
        val syncedCoverDir = File(appContext.filesDir, "synced_covers").apply { mkdirs() }
        var ensuredCoverDir = existingRemoteCovers.isNotEmpty()

        return books.map { record ->
            val local = localBySync[record.syncKey] ?: return@map record
            val localCover = local.coverPath
            val isLocalFileCover = !localCover.isNullOrBlank() &&
                !localCover.startsWith("http://", true) &&
                !localCover.startsWith("https://", true)
            val localCoverFile = if (isLocalFileCover) File(localCover!!) else null

            // 情况 A：本机有真实私有封面文件 → 上传轻量化 JPEG 供其他设备还原（如云端尚不存在）
            if (localCoverFile != null && localCoverFile.isFile && localCoverFile.length() > 64L) {
                val safeCoverName = "${record.syncKey.replace(':', '_')}.jpg"
                var uploaded = existingRemoteCovers.containsKey(safeCoverName)
                if (!uploaded) {
                    val jpegBytes = compressCoverForCloud(localCoverFile)
                    if (jpegBytes != null && jpegBytes.isNotEmpty()) {
                        if (!ensuredCoverDir) {
                            runCatching { driver.ensureDir(DIR_COVERS) }
                            ensuredCoverDir = true
                        }
                        uploaded = runCatching {
                            driver.writeBytes("$DIR_COVERS/$safeCoverName", jpegBytes)
                            true
                        }.getOrDefault(false)
                    }
                }
                if (uploaded) {
                    return@map record.copy(remoteCoverName = safeCoverName)
                }
                return@map record
            }

            // 情况 B：本机缺失封面（或本地路径文件已失效） → 从云端拉取缩略图或回填网络封面 URL
            if (!hasUsableLocalCover(localCover)) {
                val remoteName = record.remoteCoverName?.takeIf { it.isNotBlank() }
                if (remoteName != null) {
                    val targetFile = File(syncedCoverDir, remoteName)
                    val ok = if (targetFile.isFile && targetFile.length() > 64L) {
                        true
                    } else {
                        runCatching {
                            val bytes = driver.readBytes("$DIR_COVERS/$remoteName")
                            if (bytes != null && bytes.size > 64) {
                                targetFile.writeBytes(bytes)
                                true
                            } else false
                        }.getOrDefault(false)
                    }
                    if (ok) {
                        bookDao.updateCoverPath(local.bookId, targetFile.absolutePath)
                        return@map record
                    }
                }
                val validUrl = record.coverUrl?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                if (validUrl != null) {
                    bookDao.updateCoverPath(local.bookId, validUrl)
                }
            }
            record
        }
    }

    private fun compressCoverForCloud(file: File): ByteArray? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        var sample = 1
        while (bounds.outWidth / sample > 480 || bounds.outHeight / sample > 640) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return@runCatching null
        try {
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
            out.toByteArray()
        } finally {
            bmp.recycle()
        }
    }.getOrNull()

    private suspend fun uploadMissingBookFilesIfNeeded(
        driver: CloudStorageDriver,
        books: List<SyncedBookRecord>
    ): List<SyncedBookRecord> {
        val localBySync = database.bookDao().getAll().associateBy { it.syncKey }
        val existingRemote = runCatching { driver.list(DIR_BOOKS) }.getOrDefault(emptyList())
            .filter { !it.isDir }
            .associateBy { it.name }

        return books.map { record ->
            if (BookFingerprintMatcher.isOnlineOrigin(record.originType, record.onlineBookUrl) ||
                record.originType == ORIGIN_CLOUD_PENDING
            ) return@map record
            val local = localBySync[record.syncKey] ?: return@map record
            val origFile = findLocalBookBinary(local) ?: return@map record
            if (origFile.length() !in 1L..MAX_SYNC_BOOK_FILE_BYTES) return@map record
            val ext = origFile.extension.lowercase().ifBlank { "epub" }
            val safeName = "${record.syncKey.replace(':', '_')}.$ext"
            var uploadedOk = existingRemote.containsKey(safeName)
            if (!uploadedOk) {
                uploadedOk = runCatching {
                    driver.ensureDir(DIR_BOOKS)
                    driver.writeBytes("$DIR_BOOKS/$safeName", origFile.readBytes())
                    true
                }.getOrDefault(false)
            }
            if (origFile.parentFile?.name == "sync_repack") {
                runCatching { origFile.delete() }
            }
            // 仅当远端已确认存在或本次上传成功时才写入云端索引，彻底杜绝写假索引致其他端 404
            if (uploadedOk) {
                record.copy(remoteFileName = safeName, remoteFileSize = origFile.length())
            } else {
                record
            }
        }
    }

    private fun findLocalBookBinary(book: BookEntity): File? {
        if (book.rootDir.isBlank()) return null
        val dir = File(book.rootDir)
        if (dir.isFile && (
                dir.name.endsWith(".epub", true) ||
                    dir.name.endsWith(".txt", true) ||
                    dir.name.endsWith(".cbz", true)
                )
        ) return dir
        if (!dir.isDirectory) return null
        val preferred = listOf("source.epub", "source.txt", "source.cbz")
            .map { File(dir, it) }
            .firstOrNull { it.isFile && it.length() > 0L }
        if (preferred != null) return preferred
        val direct = dir.listFiles()?.firstOrNull {
            it.isFile && it.length() > 0L && (
                it.name.endsWith(".epub", true) ||
                    it.name.endsWith(".txt", true) ||
                    it.name.endsWith(".cbz", true)
                )
        }
        if (direct != null) return direct
        // 兼容旧版本导入未留 source.txt 的本地 TXT：从拆分章节目录临时重拼上传
        if (book.originType == "LOCAL_TXT") {
            val chDir = File(dir, "chapters")
            val chFiles = chDir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".txt", true) }
                ?.sortedBy { it.name }
                .orEmpty()
            if (chFiles.isNotEmpty()) {
                val repackDir = File(appContext.cacheDir, "sync_repack").apply { mkdirs() }
                val out = File(repackDir, "${book.bookId}.txt")
                runCatching {
                    out.bufferedWriter(Charsets.UTF_8).use { writer ->
                        chFiles.forEachIndexed { idx, f ->
                            if (idx > 0) writer.write("\n\n")
                            writer.write(f.readText(Charsets.UTF_8))
                        }
                    }
                }.onSuccess {
                    if (out.isFile && out.length() in 1L..MAX_SYNC_BOOK_FILE_BYTES) return out
                }
            }
        }
        return null
    }

    private suspend fun buildLocalAnnotationBundle(now: Long): AnnotationBundle {
        val books = database.bookDao().getAll().associateBy { it.bookId }
        val bookmarks = database.bookmarkDao().getAll().mapNotNull { bm ->
            val syncKey = books[bm.bookId]?.syncKey?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            SyncedBookmark(
                entityKey = BookFingerprintMatcher.bookmarkKey(syncKey, bm.chapterIndex, bm.charOffset, bm.snippet),
                bookSyncKey = syncKey,
                chapterIndex = bm.chapterIndex,
                chapterTitle = bm.chapterTitle,
                charOffset = bm.charOffset,
                snippet = bm.snippet,
                createdAt = bm.createdAt
            )
        }
        val highlights = database.highlightDao().getAll().mapNotNull { hl ->
            val syncKey = books[hl.bookId]?.syncKey?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            SyncedHighlight(
                entityKey = BookFingerprintMatcher.highlightKey(syncKey, hl.chapterIndex, hl.startOffset, hl.endOffset, hl.selectedText),
                bookSyncKey = syncKey,
                chapterIndex = hl.chapterIndex,
                chapterTitle = hl.chapterTitle,
                startOffset = hl.startOffset,
                endOffset = hl.endOffset,
                selectedText = hl.selectedText,
                note = hl.note,
                colorHex = hl.colorHex,
                style = hl.style,
                createdAt = hl.createdAt,
                updatedAt = hl.updatedAt
            )
        }
        return AnnotationBundle(updatedAt = now, bookmarks = bookmarks, highlights = highlights)
    }

    private suspend fun mergeAnnotations(
        remote: AnnotationBundle?,
        tombstones: Map<String, SyncedTombstone>,
        now: Long,
        syncKeyAliases: Map<String, String> = emptyMap()
    ): AnnotationBundle {
        val booksBySync = database.bookDao().getAll().associateBy { it.syncKey }
        val localBundle = buildLocalAnnotationBundle(now)

        val bmMap = localBundle.bookmarks.associateBy { it.entityKey }.toMutableMap()
        val hlMap = localBundle.highlights.associateBy { it.entityKey }.toMutableMap()

        val bmDao = database.bookmarkDao()
        val hlDao = database.highlightDao()

        if (remote != null) {
            for (rb in remote.bookmarks) {
                val tomb = tombstones["${SyncEntityTypes.BOOKMARK}:${rb.entityKey}"]
                if (tomb != null && tomb.deletedAt >= rb.createdAt) continue
                val resolvedSyncKey = syncKeyAliases[rb.bookSyncKey] ?: rb.bookSyncKey
                val localBook = booksBySync[resolvedSyncKey]
                val effectiveKey = if (resolvedSyncKey == rb.bookSyncKey) rb.entityKey else {
                    BookFingerprintMatcher.bookmarkKey(resolvedSyncKey, rb.chapterIndex, rb.charOffset, rb.snippet)
                }
                if (!bmMap.containsKey(rb.entityKey) && !bmMap.containsKey(effectiveKey)) {
                    bmMap[effectiveKey] = rb.copy(entityKey = effectiveKey, bookSyncKey = resolvedSyncKey)
                    if (localBook != null) {
                        bmDao.insert(
                            BookmarkEntity(
                                bookId = localBook.bookId,
                                chapterIndex = rb.chapterIndex,
                                chapterTitle = rb.chapterTitle,
                                charOffset = rb.charOffset,
                                snippet = rb.snippet,
                                createdAt = rb.createdAt
                            )
                        )
                    }
                }
            }
            for (rh in remote.highlights) {
                val tomb = tombstones["${SyncEntityTypes.HIGHLIGHT}:${rh.entityKey}"]
                if (tomb != null && tomb.deletedAt >= rh.updatedAt) continue
                val resolvedSyncKey = syncKeyAliases[rh.bookSyncKey] ?: rh.bookSyncKey
                val effectiveKey = if (resolvedSyncKey == rh.bookSyncKey) rh.entityKey else {
                    BookFingerprintMatcher.highlightKey(resolvedSyncKey, rh.chapterIndex, rh.startOffset, rh.endOffset, rh.selectedText)
                }
                val existing = hlMap[effectiveKey] ?: hlMap[rh.entityKey]
                val localBook = booksBySync[resolvedSyncKey]
                if (existing == null) {
                    hlMap[effectiveKey] = rh.copy(entityKey = effectiveKey, bookSyncKey = resolvedSyncKey)
                    if (localBook != null) {
                        hlDao.insert(
                            HighlightEntity(
                                bookId = localBook.bookId,
                                chapterIndex = rh.chapterIndex,
                                chapterTitle = rh.chapterTitle,
                                startOffset = rh.startOffset,
                                endOffset = rh.endOffset,
                                selectedText = rh.selectedText,
                                note = rh.note,
                                colorHex = rh.colorHex,
                                style = rh.style,
                                createdAt = rh.createdAt,
                                updatedAt = rh.updatedAt
                            )
                        )
                    }
                } else if (rh.updatedAt > existing.updatedAt) {
                    hlMap[existing.entityKey] = rh.copy(entityKey = existing.entityKey, bookSyncKey = resolvedSyncKey)
                    if (localBook != null) {
                        val match = hlDao.getForBook(localBook.bookId).firstOrNull {
                            BookFingerprintMatcher.highlightKey(
                                resolvedSyncKey,
                                it.chapterIndex,
                                it.startOffset,
                                it.endOffset,
                                it.selectedText
                            ) == existing.entityKey
                        }
                        if (match != null) {
                            hlDao.updateAnnotation(match.id, rh.note, rh.colorHex, rh.style, rh.updatedAt)
                        }
                    }
                }
            }
        }
        return AnnotationBundle(
            updatedAt = now,
            bookmarks = bmMap.values.filter { tombstones["${SyncEntityTypes.BOOKMARK}:${it.entityKey}"] == null },
            highlights = hlMap.values.filter { tombstones["${SyncEntityTypes.HIGHLIGHT}:${it.entityKey}"] == null }
        )
    }

    private suspend fun buildLocalStatsBundle(now: Long, goalMinutes: Int): StatsBundle {
        val books = database.bookDao().getAll().associateBy { it.bookId }
        val sessions = database.readingSessionDao().getAll().mapNotNull { s ->
            val syncKey = books[s.bookId]?.syncKey?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            SyncedSession(
                entityKey = BookFingerprintMatcher.sessionKey(syncKey, s.startedAt, s.durationSeconds),
                bookSyncKey = syncKey,
                dateEpochDay = s.dateEpochDay,
                startedAt = s.startedAt,
                endedAt = s.endedAt,
                durationSeconds = s.durationSeconds,
                charsRead = s.charsRead,
                pagesTurned = s.pagesTurned
            )
        }
        return StatsBundle(updatedAt = now, dailyReadingGoalMinutes = goalMinutes, sessions = sessions)
    }

    private suspend fun mergeStats(
        remote: StatsBundle?,
        now: Long,
        syncKeyAliases: Map<String, String> = emptyMap()
    ): StatsBundle {
        val goal = prefs.getSnapshot().globalConfig.dailyReadingGoalMinutes
        val local = buildLocalStatsBundle(now, goal)
        val map = local.sessions.associateBy { it.entityKey }.toMutableMap()
        val booksBySync = database.bookDao().getAll().associateBy { it.syncKey }
        val dao = database.readingSessionDao()

        var insertedAny = false
        if (remote != null) {
            for (rs in remote.sessions) {
                val resolvedSyncKey = syncKeyAliases[rs.bookSyncKey] ?: rs.bookSyncKey
                val effectiveKey = if (resolvedSyncKey == rs.bookSyncKey) rs.entityKey else {
                    BookFingerprintMatcher.sessionKey(resolvedSyncKey, rs.startedAt, rs.durationSeconds)
                }
                if (!map.containsKey(rs.entityKey) && !map.containsKey(effectiveKey)) {
                    map[effectiveKey] = rs.copy(entityKey = effectiveKey, bookSyncKey = resolvedSyncKey)
                    val localBook = booksBySync[resolvedSyncKey]
                    if (localBook != null) {
                        dao.insert(
                            ReadingSessionEntity(
                                bookId = localBook.bookId,
                                dateEpochDay = rs.dateEpochDay,
                                startedAt = rs.startedAt,
                                endedAt = rs.endedAt,
                                durationSeconds = rs.durationSeconds,
                                charsRead = rs.charsRead,
                                pagesTurned = rs.pagesTurned
                            )
                        )
                        insertedAny = true
                    }
                }
            }
        }
        if (insertedAny) {
            onStatsMutated()
        }
        return StatsBundle(updatedAt = now, dailyReadingGoalMinutes = goal, sessions = map.values.toList())
    }

    private suspend fun buildLocalSourcesBundle(now: Long): SourcesBundle {
        val dao = database.bookSourceDao()
        val list = mutableListOf<SyncedSource>()
        var offset = 0
        val pageSize = 200
        while (true) {
            val chunk = dao.getAllChunked(pageSize, offset)
            if (chunk.isEmpty()) break
            for (it in chunk) {
                list.add(
                    SyncedSource(
                        bookSourceUrl = it.bookSourceUrl,
                        bookSourceName = it.bookSourceName,
                        bookSourceGroup = it.bookSourceGroup,
                        bookSourceType = it.bookSourceType,
                        enabled = it.enabled,
                        enabledExplore = it.enabledExplore,
                        customOrder = it.customOrder,
                        weight = it.weight,
                        respondTime = it.respondTime,
                        ruleJson = it.ruleJson,
                        lastUpdateTime = it.lastUpdateTime
                    )
                )
            }
            if (chunk.size < pageSize) break
            offset += chunk.size
        }
        val subs = database.sourceSubscriptionDao().getAll().map { s ->
            SyncedSourceSubscription(
                url = s.url,
                name = s.name,
                autoSync = s.autoSync,
                createdAt = s.createdAt
            )
        }
        return SourcesBundle(updatedAt = now, sources = list, subscriptions = subs)
    }

    private suspend fun mergeSources(
        remote: SourcesBundle?,
        tombstones: Map<String, SyncedTombstone>,
        now: Long
    ): SourcesBundle {
        val dao = database.bookSourceDao()
        val subDao = database.sourceSubscriptionDao()
        val localBundle = buildLocalSourcesBundle(now)
        val map = localBundle.sources.associateBy { it.bookSourceUrl }.toMutableMap()
        val toUpsert = mutableListOf<BookSourceEntity>()
        val toDeleteUrls = mutableListOf<String>()

        // 先对本机已有书源应用远端有效删除墓碑（另一台设备删掉的失效源本机同步清理）
        for (localSrc in localBundle.sources) {
            val tomb = tombstones["${SyncEntityTypes.SOURCE}:${localSrc.bookSourceUrl}"]
            if (tomb != null && tomb.deletedAt > localSrc.lastUpdateTime) {
                map.remove(localSrc.bookSourceUrl)
                toDeleteUrls.add(localSrc.bookSourceUrl)
            }
        }

        if (remote != null) {
            for (rs in remote.sources) {
                val tomb = tombstones["${SyncEntityTypes.SOURCE}:${rs.bookSourceUrl}"]
                if (tomb != null && tomb.deletedAt >= rs.lastUpdateTime) continue
                val existing = map[rs.bookSourceUrl]
                val shouldAdopt = existing == null ||
                    rs.lastUpdateTime > existing.lastUpdateTime ||
                    (rs.lastUpdateTime == existing.lastUpdateTime && rs.ruleJson.length > existing.ruleJson.length)
                if (shouldAdopt) {
                    map[rs.bookSourceUrl] = rs
                    toUpsert.add(
                        BookSourceEntity(
                            bookSourceUrl = rs.bookSourceUrl,
                            bookSourceName = rs.bookSourceName,
                            bookSourceGroup = rs.bookSourceGroup,
                            bookSourceType = rs.bookSourceType,
                            enabled = rs.enabled,
                            enabledExplore = rs.enabledExplore,
                            customOrder = rs.customOrder,
                            weight = rs.weight,
                            respondTime = rs.respondTime,
                            ruleJson = rs.ruleJson,
                            lastUpdateTime = rs.lastUpdateTime
                        )
                    )
                }
            }
        }
        if (toDeleteUrls.isNotEmpty()) {
            toDeleteUrls.chunked(400).forEach { chunk ->
                dao.deleteByUrls(chunk)
            }
        }
        if (toUpsert.isNotEmpty()) {
            toUpsert.chunked(200).forEach { chunk ->
                dao.upsertAll(chunk)
            }
        }
        if (toDeleteUrls.isNotEmpty() || toUpsert.isNotEmpty()) {
            onSourcesMutated()
        }

        // 同步合并书源订阅 URL 列表
        val subMap = localBundle.subscriptions.associateBy { it.url }.toMutableMap()
        if (remote != null) {
            for (rSub in remote.subscriptions) {
                if (rSub.url.isNotBlank() && !subMap.containsKey(rSub.url)) {
                    subMap[rSub.url] = rSub
                    subDao.upsert(
                        SourceSubscriptionEntity(
                            url = rSub.url,
                            name = rSub.name,
                            autoSync = rSub.autoSync,
                            createdAt = rSub.createdAt.takeIf { it > 0L } ?: now
                        )
                    )
                }
            }
        }

        return SourcesBundle(
            updatedAt = now,
            sources = map.values.filter { tombstones["${SyncEntityTypes.SOURCE}:${it.bookSourceUrl}"] == null },
            subscriptions = subMap.values.toList()
        )
    }

    private suspend fun buildLocalAiHistoryBundle(now: Long): AiHistoryBundle {
        val books = database.bookDao().getAll().associateBy { it.bookId }
        val messages = database.aiChatDao().getAll().mapNotNull { m ->
            val syncKey = books[m.bookId]?.syncKey?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            SyncedAiMessage(
                entityKey = BookFingerprintMatcher.aiMessageKey(syncKey, m.topicId, m.role, m.createdAt, m.content),
                bookSyncKey = syncKey,
                topicId = m.topicId,
                role = m.role,
                content = m.content,
                reasoning = m.reasoning,
                quoteText = m.quoteText,
                chapterIndex = m.chapterIndex,
                chapterTitle = m.chapterTitle,
                charOffset = m.charOffset,
                modelLabel = m.modelLabel,
                createdAt = m.createdAt
            )
        }
        return AiHistoryBundle(updatedAt = now, messages = messages)
    }

    private suspend fun mergeAiHistory(
        remote: AiHistoryBundle?,
        tombstones: Map<String, SyncedTombstone>,
        now: Long,
        syncKeyAliases: Map<String, String> = emptyMap()
    ): AiHistoryBundle {
        val booksBySync = database.bookDao().getAll().associateBy { it.syncKey }
        val dao = database.aiChatDao()
        val map = buildLocalAiHistoryBundle(now).messages.associateBy { it.entityKey }.toMutableMap()

        if (remote != null) {
            for (rm in remote.messages) {
                val tomb = tombstones["${SyncEntityTypes.AI_MESSAGE}:${rm.entityKey}"]
                if (tomb != null && tomb.deletedAt >= rm.createdAt) continue
                val resolvedSyncKey = syncKeyAliases[rm.bookSyncKey] ?: rm.bookSyncKey
                val effectiveKey = if (resolvedSyncKey == rm.bookSyncKey) rm.entityKey else {
                    BookFingerprintMatcher.aiMessageKey(resolvedSyncKey, rm.topicId, rm.role, rm.createdAt, rm.content)
                }
                if (!map.containsKey(rm.entityKey) && !map.containsKey(effectiveKey)) {
                    map[effectiveKey] = rm.copy(entityKey = effectiveKey, bookSyncKey = resolvedSyncKey)
                    val localBook = booksBySync[resolvedSyncKey]
                    if (localBook != null) {
                        dao.insert(
                            AiChatMessageEntity(
                                bookId = localBook.bookId,
                                topicId = rm.topicId,
                                role = rm.role,
                                content = rm.content,
                                reasoning = rm.reasoning,
                                quoteText = rm.quoteText,
                                chapterIndex = rm.chapterIndex,
                                chapterTitle = rm.chapterTitle,
                                charOffset = rm.charOffset,
                                modelLabel = rm.modelLabel,
                                createdAt = rm.createdAt
                            )
                        )
                    }
                }
            }
        }
        return AiHistoryBundle(
            updatedAt = now,
            messages = map.values.filter { tombstones["${SyncEntityTypes.AI_MESSAGE}:${it.entityKey}"] == null }
        )
    }

    private fun BookEntity.toSyncedRecord(
        remoteFileName: String?,
        remoteFileSize: Long,
        chapterTitle: String = lastChapterTitle,
        deviceId: String = "",
        deviceName: String = ""
    ): SyncedBookRecord =
        SyncedBookRecord(
            syncKey = syncKey.ifBlank { BookFingerprintMatcher.computeForBook(this) },
            title = title,
            author = author,
            originType = originType,
            sourceUrl = sourceUrl,
            onlineBookUrl = onlineBookUrl,
            groupName = groupName,
            chapterCount = chapterCount,
            totalCharCount = totalCharCount,
            currentChapterIndex = currentChapterIndex,
            currentCharOffset = currentCharOffset,
            overallProgress = overallProgress,
            totalReadSeconds = totalReadSeconds,
            isFinished = isFinished,
            isPinned = isPinned,
            addedAt = addedAt,
            lastReadAt = lastReadAt,
            updatedAt = updatedAt,
            remoteFileName = remoteFileName,
            remoteFileSize = remoteFileSize,
            coverUrl = coverPath?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) },
            remoteCoverName = null,
            description = description,
            currentChapterTitle = chapterTitle,
            lastDeviceId = deviceId,
            lastDeviceName = deviceName
        )

    companion object {
        /** 跨设备时钟偏差容差（3 分钟）：避免手机与平板时钟差几十秒导致拒绝接纳另一设备更靠前章节。 */
        const val CROSS_DEVICE_CLOCK_SKEW_MS = 180_000L

        fun shouldSkipModuleDownload(
            silent: Boolean,
            remoteStamp: Long,
            lastSyncedStamp: Long,
            localDirty: Boolean
        ): Boolean = silent && !localDirty && remoteStamp > 0L && lastSyncedStamp == remoteStamp

        /**
         * 正在本机翻页阅读时若远端有显著进度差，弹出温和确认条而非强行打断跳页。
         */
        fun shouldPromptConflictInsteadOfAutoJump(
            isCurrentlyReadingThis: Boolean,
            userAlreadyNavigatedInSession: Boolean,
            hasMeaningfulProgressDiff: Boolean
        ): Boolean = isCurrentlyReadingThis && userAlreadyNavigatedInSession && hasMeaningfulProgressDiff

        /**
         * 纯 JVM 可测试的跨设备进度接纳判定：
         * 1. 远端 updatedAt 严格更新 -> 接纳；
         * 2. 来自另一台设备、在 3 分钟时钟偏差窗口内、且远端章节/偏移严格靠前且本机本轮尚未翻页 -> 接纳。
         */
        fun shouldAdoptRemoteProgress(
            localUpdatedAt: Long,
            remoteUpdatedAt: Long,
            localChapterIndex: Int,
            remoteChapterIndex: Int,
            localCharOffset: Int,
            remoteCharOffset: Int,
            isOtherDevice: Boolean,
            userAlreadyNavigatedInSession: Boolean
        ): Boolean {
            if (remoteUpdatedAt > localUpdatedAt) return true
            if (isOtherDevice && !userAlreadyNavigatedInSession &&
                remoteUpdatedAt > 0L &&
                (localUpdatedAt - remoteUpdatedAt) in 0L..CROSS_DEVICE_CLOCK_SKEW_MS
            ) {
                if (remoteChapterIndex > localChapterIndex) return true
                if (remoteChapterIndex == localChapterIndex && remoteCharOffset > localCharOffset + 180) return true
            }
            return false
        }

        const val ORIGIN_CLOUD_PENDING = "CLOUD_PENDING"
        const val FILE_MANIFEST = "manifest.json"
        const val FILE_BOOKS = "books_progress.json"
        const val FILE_ANNOTATIONS = "annotations.json"
        const val FILE_STATS = "stats.json"
        const val FILE_SOURCES = "sources.json"
        const val FILE_APPEARANCE = "appearance.json"
        const val FILE_AI_HISTORY = "ai_history.json"
        const val DIR_BOOKS = "books"
        const val DIR_COVERS = "covers"
        const val MAX_SYNC_BOOK_FILE_BYTES = 60L * 1024L * 1024L
    }
}
