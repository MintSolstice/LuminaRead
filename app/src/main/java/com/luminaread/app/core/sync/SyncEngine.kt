package com.luminaread.app.core.sync

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.room.withTransaction
import com.luminaread.app.BuildConfig
import com.luminaread.app.core.epub.EpubParser
import com.luminaread.app.data.db.AiChatMessageEntity
import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.data.db.BookSourceEntity
import com.luminaread.app.data.db.BookmarkEntity
import com.luminaread.app.data.db.HighlightEntity
import com.luminaread.app.data.db.LuminaDatabase
import com.luminaread.app.data.db.ReadingSessionEntity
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
    private val onStatsMutated: () -> Unit = {}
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
     * 退出阅读页或切后台时调用，3 秒防抖后静默同步一次；翻页绝不调用以防 429 限频。
     */
    fun scheduleDebouncedPush() {
        debouncedPushJob?.cancel()
        debouncedPushJob = bgScope.launch {
            delay(3000L)
            val config = prefs.getSnapshot().globalConfig
            if (config.syncAutoEnabled && SyncProviderType.parse(config.syncProvider) != SyncProviderType.NONE) {
                syncNow(activeBookId = null, silent = true)
            }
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
            val statsNotes = mutableListOf<String>()

            // 1. 拉取并合并 manifest（含墓碑）
            val remoteManifest = driver.readBytes(FILE_MANIFEST)?.let {
                runCatching { json.decodeFromString<SyncManifest>(it.toString(Charsets.UTF_8)) }.getOrNull()
            }
            val mergedTombstones = mergeTombstones(remoteManifest?.tombstones.orEmpty())
            val tombstoneMap = mergedTombstones.associateBy { "${it.entityType}:${it.entityKey}" }

            // 2. 进度同步
            if (config.syncProgressEnabled) {
                _state.value = _state.value.copy(statusText = "同步阅读进度…")
                val remoteBooks = driver.readBytes(FILE_BOOKS)?.let {
                    runCatching { json.decodeFromString<BooksProgressBundle>(it.toString(Charsets.UTF_8)) }.getOrNull()
                }
                val (mergedBooks, conflict) = mergeBooksAndProgress(
                    remote = remoteBooks?.books.orEmpty(),
                    tombstones = tombstoneMap,
                    activeBookId = activeBookId,
                    allowCloudPlaceholders = config.syncBookFilesEnabled
                )
                if (conflict != null) {
                    _state.value = _state.value.copy(activeConflict = conflict)
                }
                val finalBooks = if (config.syncBookFilesEnabled) {
                    _state.value = _state.value.copy(statusText = "同步书库文件索引…")
                    uploadMissingBookFilesIfNeeded(driver, mergedBooks)
                } else {
                    mergedBooks
                }
                driver.writeBytes(
                    FILE_BOOKS,
                    json.encodeToString(BooksProgressBundle(updatedAt = now, books = finalBooks))
                        .toByteArray(Charsets.UTF_8)
                )
                statsNotes += "进度 ${finalBooks.size} 本"
            }

            // 3. 书签与划线批注
            if (config.syncAnnotationsEnabled) {
                _state.value = _state.value.copy(statusText = "同步书签与笔记…")
                val remoteAnn = driver.readBytes(FILE_ANNOTATIONS)?.let {
                    runCatching { json.decodeFromString<AnnotationBundle>(it.toString(Charsets.UTF_8)) }.getOrNull()
                }
                val mergedAnn = mergeAnnotations(remoteAnn, tombstoneMap, now)
                driver.writeBytes(FILE_ANNOTATIONS, json.encodeToString(mergedAnn).toByteArray(Charsets.UTF_8))
                statsNotes += "笔记 ${mergedAnn.highlights.size} / 书签 ${mergedAnn.bookmarks.size}"
            }

            // 4. 阅读时长统计
            if (config.syncStatsEnabled) {
                _state.value = _state.value.copy(statusText = "同步阅读统计…")
                val remoteStats = driver.readBytes(FILE_STATS)?.let {
                    runCatching { json.decodeFromString<StatsBundle>(it.toString(Charsets.UTF_8)) }.getOrNull()
                }
                val mergedStats = mergeStats(remoteStats, now)
                driver.writeBytes(FILE_STATS, json.encodeToString(mergedStats).toByteArray(Charsets.UTF_8))
                statsNotes += "记录 ${mergedStats.sessions.size} 条"
            }

            // 5. 书源列表
            if (config.syncSourcesEnabled) {
                _state.value = _state.value.copy(statusText = "同步书源…")
                val remoteSources = driver.readBytes(FILE_SOURCES)?.let {
                    runCatching { json.decodeFromString<SourcesBundle>(it.toString(Charsets.UTF_8)) }.getOrNull()
                }
                val mergedSources = mergeSources(remoteSources, tombstoneMap, now)
                driver.writeBytes(FILE_SOURCES, json.encodeToString(mergedSources).toByteArray(Charsets.UTF_8))
                statsNotes += "书源 ${mergedSources.sources.size}"
            }

            // 6. 外观排版设置（严格脱敏，不含 API Key 与密码；基于真实 appearanceUpdatedAt 精准双向合并）
            if (config.syncAppearanceEnabled) {
                _state.value = _state.value.copy(statusText = "同步外观设置…")
                val remoteApp = driver.readBytes(FILE_APPEARANCE)?.let {
                    runCatching { json.decodeFromString<SyncedAppearance>(it.toString(Charsets.UTF_8)) }.getOrNull()
                }
                val latestGlobal = prefs.getSnapshot().globalConfig
                val localStamp = latestGlobal.appearanceUpdatedAt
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
                driver.writeBytes(FILE_APPEARANCE, json.encodeToString(outApp).toByteArray(Charsets.UTF_8))
                statsNotes += "外观"
            }

            // 7. AI 伴读聊天记录（默认关闭）
            if (config.syncAiHistoryEnabled) {
                _state.value = _state.value.copy(statusText = "同步伴读记录…")
                val remoteAi = driver.readBytes(FILE_AI_HISTORY)?.let {
                    runCatching { json.decodeFromString<AiHistoryBundle>(it.toString(Charsets.UTF_8)) }.getOrNull()
                }
                val mergedAi = mergeAiHistory(remoteAi, tombstoneMap, now)
                driver.writeBytes(FILE_AI_HISTORY, json.encodeToString(mergedAi).toByteArray(Charsets.UTF_8))
                statsNotes += "伴读 ${mergedAi.messages.size} 条"
            }

            // 8. 回写最新 manifest
            val outManifest = SyncManifest(
                schemaVersion = 1,
                appVersion = BuildConfig.VERSION_NAME,
                updatedAt = now,
                deviceName = "${Build.BRAND} ${Build.MODEL}".trim(),
                tombstones = mergedTombstones
            )
            driver.writeBytes(FILE_MANIFEST, json.encodeToString(outManifest).toByteArray(Charsets.UTF_8))

            val summary = "已同步：${statsNotes.joinToString(" · ")}"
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
                val parsed = epubParser.importLocalBook(
                    sourceUri = Uri.fromFile(tmpFile).toString(),
                    originalFileName = fileName
                ).getOrThrow()

                val entity = BookEntity(
                    bookId = parsed.bookId,
                    title = parsed.title.ifBlank { book.title },
                    author = parsed.author.ifBlank { book.author },
                    language = parsed.language,
                    description = parsed.description,
                    publisher = parsed.publisher,
                    isbn = parsed.isbn,
                    coverPath = parsed.coverPath,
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
                    syncKey = book.syncKey
                )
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
                books = database.bookDao().getAll().map { it.toSyncedRecord(null, 0L) }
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

                val skippedLocalBooks = archive.books?.let { bundle ->
                    val beforeIds = database.bookDao().getAll().map { it.syncKey }.toSet()
                    mergeBooksAndProgress(bundle.books, tombstoneMap, activeBookId = null, allowCloudPlaceholders = false)
                    val afterIds = database.bookDao().getAll().map { it.syncKey }.toSet()
                    bundle.books.count { b ->
                        b.originType != "ONLINE" && b.syncKey !in beforeIds && b.syncKey !in afterIds
                    }
                } ?: 0
                archive.annotations?.let { mergeAnnotations(it, tombstoneMap, now) }
                archive.stats?.let { mergeStats(it, now) }
                archive.sources?.let { mergeSources(it, tombstoneMap, now) }
                archive.appearance?.let { app ->
                    prefs.updateGlobalConfig {
                        app.applyTo(it).copy(appearanceUpdatedAt = app.updatedAt.takeIf { ts -> ts > 0L } ?: now)
                    }
                }
                archive.aiHistory?.let { mergeAiHistory(it, tombstoneMap, now) }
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

    private suspend fun mergeBooksAndProgress(
        remote: List<SyncedBookRecord>,
        tombstones: Map<String, SyncedTombstone>,
        activeBookId: String?,
        allowCloudPlaceholders: Boolean
    ): Pair<List<SyncedBookRecord>, SyncConflict?> {
        val bookDao = database.bookDao()
        val localBooks = bookDao.getAll().map {
            if (it.syncKey.isBlank()) it.copy(syncKey = BookFingerprintMatcher.computeForBook(it)) else it
        }
        val bySyncKey = localBooks.associateBy { it.syncKey }.toMutableMap()
        val byTitleAuthor = localBooks.associateBy { BookFingerprintMatcher.titleAuthorKey(it.title, it.author) }
        val mergedMap = linkedMapOf<String, SyncedBookRecord>()

        for (local in localBooks) {
            val tomb = tombstones["${SyncEntityTypes.BOOK}:${local.syncKey}"]
            if (tomb != null && tomb.deletedAt > local.updatedAt) {
                // 另一台设备已删除该书（非当前正在阅读中）→ 同步清理本机记录防删不同步
                if (activeBookId == null || activeBookId != local.bookId) {
                    runCatching { bookDao.deleteById(local.bookId) }
                }
                continue
            }
            mergedMap[local.syncKey] = local.toSyncedRecord(null, 0L)
        }

        var conflict: SyncConflict? = null
        for (r in remote) {
            val tomb = tombstones["${SyncEntityTypes.BOOK}:${r.syncKey}"]
            if (tomb != null && tomb.deletedAt >= r.updatedAt) continue

            val localMatch = bySyncKey[r.syncKey]
                ?: byTitleAuthor[BookFingerprintMatcher.titleAuthorKey(r.title, r.author)]

            if (localMatch != null) {
                val mergedReadSec = maxOf(localMatch.totalReadSeconds, r.totalReadSeconds)
                val remoteIsNewer = r.updatedAt > localMatch.updatedAt
                val chapterGap = abs(r.currentChapterIndex - localMatch.currentChapterIndex)
                val isCurrentlyReadingThis = activeBookId != null && activeBookId == localMatch.bookId

                if (remoteIsNewer && isCurrentlyReadingThis && chapterGap >= 1) {
                    // 正在阅读且章节跨度 >=1 章：温和提示，不强行跳页
                    conflict = SyncConflict(
                        bookId = localMatch.bookId,
                        syncKey = localMatch.syncKey,
                        remoteChapterIndex = r.currentChapterIndex,
                        remoteCharOffset = r.currentCharOffset,
                        remoteOverallProgress = r.overallProgress,
                        remoteUpdatedAt = r.updatedAt
                    )
                    mergedMap[localMatch.syncKey] = r.copy(
                        syncKey = localMatch.syncKey,
                        totalReadSeconds = mergedReadSec
                    )
                } else if (remoteIsNewer) {
                    bookDao.upsert(
                        localMatch.copy(
                            currentChapterIndex = r.currentChapterIndex,
                            currentCharOffset = r.currentCharOffset,
                            overallProgress = r.overallProgress,
                            totalReadSeconds = mergedReadSec,
                            isFinished = localMatch.isFinished || r.isFinished,
                            isPinned = r.isPinned,
                            groupName = r.groupName,
                            lastReadAt = maxOf(localMatch.lastReadAt, r.lastReadAt),
                            updatedAt = r.updatedAt,
                            syncKey = localMatch.syncKey
                        )
                    )
                    mergedMap[localMatch.syncKey] = r.copy(
                        syncKey = localMatch.syncKey,
                        totalReadSeconds = mergedReadSec,
                        remoteFileName = r.remoteFileName ?: mergedMap[localMatch.syncKey]?.remoteFileName,
                        remoteFileSize = if (r.remoteFileSize > 0L) r.remoteFileSize else (mergedMap[localMatch.syncKey]?.remoteFileSize ?: 0L)
                    )
                } else {
                    if (mergedReadSec > localMatch.totalReadSeconds) {
                        bookDao.upsert(localMatch.copy(totalReadSeconds = mergedReadSec))
                    }
                    mergedMap[localMatch.syncKey] = localMatch.toSyncedRecord(
                        remoteFileName = r.remoteFileName,
                        remoteFileSize = r.remoteFileSize
                    ).copy(totalReadSeconds = mergedReadSec)
                }
            } else {
                // 本机尚未导入该书
                val isOnline = r.originType == "ONLINE" || !r.onlineBookUrl.isNullOrBlank()
                if (isOnline && !r.onlineBookUrl.isNullOrBlank()) {
                    bookDao.upsert(
                        BookEntity(
                            bookId = "online_${r.syncKey.removePrefix("online:")}",
                            title = r.title,
                            author = r.author,
                            rootDir = "",
                            originType = "ONLINE",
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
                            syncKey = r.syncKey
                        )
                    )
                } else if (allowCloudPlaceholders && !r.remoteFileName.isNullOrBlank()) {
                    bookDao.upsert(
                        BookEntity(
                            bookId = "cloud_${r.syncKey.removePrefix("local:")}",
                            title = r.title,
                            author = r.author,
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
                            syncKey = r.syncKey
                        )
                    )
                }
                mergedMap[r.syncKey] = r
            }
        }
        return mergedMap.values.toList() to conflict
    }

    private suspend fun uploadMissingBookFilesIfNeeded(
        driver: CloudStorageDriver,
        books: List<SyncedBookRecord>
    ): List<SyncedBookRecord> {
        val localBySync = database.bookDao().getAll().associateBy { it.syncKey }
        val existingRemote = runCatching { driver.list(DIR_BOOKS) }.getOrDefault(emptyList())
            .filter { !it.isDir }
            .associateBy { it.name }

        return books.map { record ->
            if (record.originType == "ONLINE" || record.originType == ORIGIN_CLOUD_PENDING) return@map record
            val local = localBySync[record.syncKey] ?: return@map record
            val origFile = findLocalBookBinary(local) ?: return@map record
            val ext = origFile.extension.lowercase().ifBlank { "epub" }
            val safeName = "${record.syncKey.replace(':', '_')}.$ext"
            var uploadedOk = existingRemote.containsKey(safeName)
            if (!uploadedOk) {
                uploadedOk = runCatching {
                    driver.writeBytes("$DIR_BOOKS/$safeName", origFile.readBytes())
                    true
                }.getOrDefault(false)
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
        if (dir.isFile && (dir.name.endsWith(".epub", true) || dir.name.endsWith(".txt", true))) return dir
        if (!dir.isDirectory) return null
        return dir.listFiles()?.firstOrNull {
            it.isFile && (it.name.endsWith(".epub", true) || it.name.endsWith(".txt", true))
        }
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
        now: Long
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
                if (!bmMap.containsKey(rb.entityKey)) {
                    bmMap[rb.entityKey] = rb
                    val localBook = booksBySync[rb.bookSyncKey]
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
                val existing = hlMap[rh.entityKey]
                val localBook = booksBySync[rh.bookSyncKey]
                if (existing == null) {
                    hlMap[rh.entityKey] = rh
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
                    hlMap[rh.entityKey] = rh
                    if (localBook != null) {
                        val match = hlDao.getForBook(localBook.bookId).firstOrNull {
                            BookFingerprintMatcher.highlightKey(
                                rh.bookSyncKey,
                                it.chapterIndex,
                                it.startOffset,
                                it.endOffset,
                                it.selectedText
                            ) == rh.entityKey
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

    private suspend fun mergeStats(remote: StatsBundle?, now: Long): StatsBundle {
        val goal = prefs.getSnapshot().globalConfig.dailyReadingGoalMinutes
        val local = buildLocalStatsBundle(now, goal)
        val map = local.sessions.associateBy { it.entityKey }.toMutableMap()
        val booksBySync = database.bookDao().getAll().associateBy { it.syncKey }
        val dao = database.readingSessionDao()

        var insertedAny = false
        if (remote != null) {
            for (rs in remote.sessions) {
                if (!map.containsKey(rs.entityKey)) {
                    map[rs.entityKey] = rs
                    val localBook = booksBySync[rs.bookSyncKey]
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
        return SourcesBundle(updatedAt = now, sources = list)
    }

    private suspend fun mergeSources(
        remote: SourcesBundle?,
        tombstones: Map<String, SyncedTombstone>,
        now: Long
    ): SourcesBundle {
        val dao = database.bookSourceDao()
        val map = buildLocalSourcesBundle(now).sources.associateBy { it.bookSourceUrl }.toMutableMap()
        val toUpsert = mutableListOf<BookSourceEntity>()

        if (remote != null) {
            for (rs in remote.sources) {
                val tomb = tombstones["${SyncEntityTypes.SOURCE}:${rs.bookSourceUrl}"]
                if (tomb != null && tomb.deletedAt >= rs.lastUpdateTime) continue
                val existing = map[rs.bookSourceUrl]
                if (existing == null || rs.lastUpdateTime > existing.lastUpdateTime) {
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
        if (toUpsert.isNotEmpty()) {
            toUpsert.chunked(200).forEach { chunk ->
                dao.upsertAll(chunk)
            }
        }
        return SourcesBundle(
            updatedAt = now,
            sources = map.values.filter { tombstones["${SyncEntityTypes.SOURCE}:${it.bookSourceUrl}"] == null }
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
        now: Long
    ): AiHistoryBundle {
        val booksBySync = database.bookDao().getAll().associateBy { it.syncKey }
        val dao = database.aiChatDao()
        val map = buildLocalAiHistoryBundle(now).messages.associateBy { it.entityKey }.toMutableMap()

        if (remote != null) {
            for (rm in remote.messages) {
                val tomb = tombstones["${SyncEntityTypes.AI_MESSAGE}:${rm.entityKey}"]
                if (tomb != null && tomb.deletedAt >= rm.createdAt) continue
                if (!map.containsKey(rm.entityKey)) {
                    map[rm.entityKey] = rm
                    val localBook = booksBySync[rm.bookSyncKey]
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

    private fun BookEntity.toSyncedRecord(remoteFileName: String?, remoteFileSize: Long): SyncedBookRecord =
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
            remoteFileSize = remoteFileSize
        )

    companion object {
        const val ORIGIN_CLOUD_PENDING = "CLOUD_PENDING"
        const val FILE_MANIFEST = "manifest.json"
        const val FILE_BOOKS = "books_progress.json"
        const val FILE_ANNOTATIONS = "annotations.json"
        const val FILE_STATS = "stats.json"
        const val FILE_SOURCES = "sources.json"
        const val FILE_APPEARANCE = "appearance.json"
        const val FILE_AI_HISTORY = "ai_history.json"
        const val DIR_BOOKS = "books"
    }
}
