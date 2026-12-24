package com.luminaread.app.core.source

import com.luminaread.app.core.comic.ComicArchiveParser
import com.luminaread.app.core.comic.ComicPageImage
import com.luminaread.app.core.model.BookSourceRule
import com.luminaread.app.core.model.ChapterBlock
import com.luminaread.app.core.model.EpubPackagerApi
import com.luminaread.app.core.model.OnlineBookDetail
import com.luminaread.app.core.model.OnlineBookItem
import com.luminaread.app.core.model.OnlineBookServiceApi
import com.luminaread.app.core.model.OnlineChapterItem
import com.luminaread.app.core.model.ParsedBook
import com.luminaread.app.core.model.SelfHealChapterResult
import com.luminaread.app.core.model.SourceDiagStatus
import com.luminaread.app.core.model.SourceDiagStep
import com.luminaread.app.core.model.SourceDiagnosticReport
import com.luminaread.app.data.db.BookBackupSourceDao
import com.luminaread.app.data.db.BookBackupSourceEntity
import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.data.db.BookSourceDao
import com.luminaread.app.data.db.BookSourceSummaryRow
import com.luminaread.app.data.db.ChapterCacheDao
import com.luminaread.app.data.db.ChapterCacheEntity
import com.luminaread.app.data.db.SourceSubscriptionDao
import com.luminaread.app.data.db.SourceSubscriptionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import org.jsoup.Jsoup
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

data class SearchProgressSnapshot(
    val books: List<OnlineBookItem>,
    val finishedSources: Int,
    val totalSources: Int,
    val matchedSources: Int
)

data class ExploreCategory(
    val title: String,
    val urlTemplate: String,
    val sourceUrl: String,
    val sourceName: String
) {
    val key: String get() = "$sourceUrl::$title::$urlTemplate"
}

data class ExploreFeedResult(
    val books: List<OnlineBookItem>,
    val categories: List<ExploreCategory>,
    val activeSourceNames: List<String>
)

data class BatchTestUpdate(
    val sourceUrl: String,
    val success: Boolean,
    val label: String,
    val doneCount: Int,
    val totalCount: Int
)

enum class VerifiedSourceStatus {
    VERIFYING,
    VERIFIED,
    FAILED
}

data class VerifiedSourceCandidate(
    val item: OnlineBookItem,
    val matchReason: String,
    val matchScore: Int,
    val status: VerifiedSourceStatus,
    val chapterCount: Int = 0,
    val elapsedMs: Long = 0L,
    val previewSample: String? = null,
    val failReason: String? = null,
    val prefetchedDetail: OnlineBookDetail? = null
)

data class VerifiedSourceMatchSnapshot(
    val candidates: List<VerifiedSourceCandidate>,
    val scannedSources: Int,
    val totalSources: Int,
    val verifiedCount: Int,
    val pausedByQuota: Boolean,
    val nextResumeOffset: Int,
    val hasMoreSources: Boolean,
    val isComplete: Boolean
)

/**
 * Isolated Legado-compatible online book source engine (Tier B).
 *
 * v0.7.0 upgrades:
 * - Cancellable async OkHttp (`enqueue` + `invokeOnCancellation`) eliminates thread stalls.
 * - Streaming concurrent search (`searchBooksStreaming`) surfaces fastest good sources in <1s.
 * - Fast 10-concurrency EPUB download skips per-chapter DB round-trips and caches source once.
 * - Reliable-source curated Explore feed (`loadCuratedExploreFeed`) parses Legado `exploreUrl`
 *   in both JSON array and `title::url` formats.
 * - Parallel batch source health test (`batchTestSources`).
 */
class OnlineBookService(
    private val okHttpClient: OkHttpClient,
    private val bookSourceDao: BookSourceDao,
    private val chapterCacheDao: ChapterCacheDao,
    private val epubPackager: EpubPackagerApi,
    private val bookBackupSourceDao: BookBackupSourceDao? = null,
    private val sourceSubscriptionDao: SourceSubscriptionDao? = null,
    val exploreCacheStore: ExploreFeedCacheStore? = null
) : OnlineBookServiceApi {

    private val memoryChapterCache: MutableMap<String, String> =
        Collections.synchronizedMap(object : LinkedHashMap<String, String>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
                size > MAX_MEMORY_CHAPTERS
        })

    // 专属书源 CookieJar 与 HTTP 客户端：search -> detail -> toc -> content 全链路共享 Cookie，绝不污染其他模块
    val sourceCookieJar: SourceCookieJar = SourceCookieJar()
    private val sourceClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .cookieJar(sourceCookieJar)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
    // 搜书专用极速短超时客户端：死源 2.5s 连接快速淘汰，绝不拖累 36 并发搜索吞吐与电量
    private val searchClient: OkHttpClient by lazy {
        sourceClient.newBuilder()
            .connectTimeout(2500, java.util.concurrent.TimeUnit.MILLISECONDS)
            .readTimeout(3500, java.util.concurrent.TimeUnit.MILLISECONDS)
            .writeTimeout(3500, java.util.concurrent.TimeUnit.MILLISECONDS)
            .callTimeout(4500, java.util.concurrent.TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }
    // 验货专用短超时客户端：详情+目录第1页+首章验货独立控制，避免慢源卡死协程
    private val verifyClient: OkHttpClient by lazy {
        sourceClient.newBuilder()
            .connectTimeout(3000, java.util.concurrent.TimeUnit.MILLISECONDS)
            .readTimeout(5000, java.util.concurrent.TimeUnit.MILLISECONDS)
            .writeTimeout(5000, java.util.concurrent.TimeUnit.MILLISECONDS)
            .callTimeout(7000, java.util.concurrent.TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }
    private val sourceCacheStore = ConcurrentHashMap<String, ConcurrentHashMap<String, String>>()
    private val dynamicExploreCache = ConcurrentHashMap<String, List<ExploreCategory>>()
    private val backupTocCache = ConcurrentHashMap<String, Pair<Long, List<OnlineChapterItem>>>()
    // 会话级自学习表：本轮实测故障带 3 分钟冷却自动解封（绝不因 VPN 抖动永久误关好源）
    private val goldSourceUrls = ConcurrentHashMap<String, Long>()
    private val sessionNetworkFails = ConcurrentHashMap<String, Pair<Int, Long>>()
    private val directSearchCacheLock = Any()
    private val directSearchCache = object : LinkedHashMap<String, Pair<Long, SearchProgressSnapshot>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, SearchProgressSnapshot>>?): Boolean =
            size > MAX_DIRECT_SEARCH_CACHE
    }
    private val verifiedMatchCacheLock = Any()

    internal fun isSessionCircuitOpen(url: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val entry = sessionNetworkFails[url] ?: return false
        if (entry.first < SESSION_CIRCUIT_BREAKER_THRESHOLD) return false
        if (nowMs - entry.second > SESSION_CIRCUIT_COOLDOWN_MS) {
            sessionNetworkFails.remove(url)
            return false
        }
        return true
    }

    internal fun recordSessionNetworkFail(url: String, nowMs: Long = System.currentTimeMillis()) {
        sessionNetworkFails.compute(url) { _, prev ->
            val count = if (prev != null && nowMs - prev.second <= SESSION_CIRCUIT_COOLDOWN_MS) prev.first + 1 else 1
            count to nowMs
        }
    }

    internal fun clearSessionCircuitBreaker() {
        sessionNetworkFails.clear()
    }

    private suspend fun flushHealthScores(pending: ConcurrentHashMap<String, Int>, force: Boolean = false) {
        if (pending.isEmpty()) return
        if (!force && pending.size < RESPOND_TIME_FLUSH_BATCH) return
        val snapshot = HashMap<String, Int>(pending.size)
        val it = pending.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            snapshot[e.key] = e.value
            it.remove()
        }
        if (snapshot.isNotEmpty()) {
            runCatching { bookSourceDao.adjustHealthScoresBatch(snapshot) }
        }
    }

    fun getSharedHttpClient(): OkHttpClient = sourceClient
    private val verifiedMatchCache = object : LinkedHashMap<String, Pair<Long, VerifiedSourceMatchSnapshot>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, VerifiedSourceMatchSnapshot>>?): Boolean =
            size > MAX_VERIFIED_MATCH_CACHE
    }
    private val ruleCacheLock = Any()
    private val sourceRuleCache = object : LinkedHashMap<String, Pair<Long, BookSourceRule>>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, BookSourceRule>>?): Boolean =
            size > MAX_RULE_CACHE_SIZE
    }

    private fun evictRuleCache(urls: Collection<String>) {
        if (urls.isEmpty()) return
        synchronized(ruleCacheLock) {
            urls.forEach { sourceRuleCache.remove(it) }
        }
    }

    private fun evictRuleCache(url: String) {
        synchronized(ruleCacheLock) {
            sourceRuleCache.remove(url)
        }
    }

    private suspend fun flushRespondTimes(pending: ConcurrentHashMap<String, Long>, force: Boolean = false) {
        if (pending.isEmpty()) return
        if (!force && pending.size < RESPOND_TIME_FLUSH_BATCH) return
        val snapshot = HashMap<String, Long>(pending.size)
        val iterator = pending.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            snapshot[entry.key] = entry.value
            iterator.remove()
        }
        if (snapshot.isNotEmpty()) {
            runCatching { bookSourceDao.updateRespondTimesBatch(snapshot) }
        }
    }

    private val json = LegadoSourceParser.json

    private fun sharedCacheFor(sourceUrl: String): ConcurrentHashMap<String, String> =
        sourceCacheStore.computeIfAbsent(sourceUrl) { ConcurrentHashMap() }

    private fun buildJsBridge(
        source: BookSourceRule,
        logger: (String) -> Unit = {}
    ): RhinoJsBridge = RhinoJsBridge(
        httpFetcher = { url -> fetchText(url, source).orEmpty() },
        httpPoster = { url, body, headersJson -> postText(url, body, headersJson, source).orEmpty() },
        logger = logger,
        httpExecutor = { url, method, body, headers -> executeJsHttp(url, method, body, headers, source) },
        cookieJar = sourceCookieJar,
        sharedCache = sharedCacheFor(source.bookSourceUrl)
    )

    private fun executeJsHttp(
        url: String,
        method: String,
        body: String?,
        headers: Map<String, String>?,
        source: BookSourceRule
    ): RhinoJsBridge.JsStrResponse {
        val (cleanUrl, inlineHeaders) = extractInlineUrlHeaders(url, source.bookSourceUrl)
        val (noCharsetUrl, inlineCharset) = stripInlineCharset(cleanUrl)
        val resolved = RuleAnalyzer.resolveUrl(noCharsetUrl, source.bookSourceUrl)
        if (resolved.isBlank() || (!resolved.startsWith("http://", true) && !resolved.startsWith("https://", true))) {
            return RhinoJsBridge.JsStrResponse(url = resolved, code = 0, bodyText = "")
        }
        val sourceHeaders = parseHeaderMap(source.header)
        val mergedHeaders = sourceHeaders + inlineHeaders + (headers ?: emptyMap())
        val builder = Request.Builder().url(resolved)
        builder.header("User-Agent", DEFAULT_USER_AGENT)
        mergedHeaders.forEach { (k, v) -> builder.header(k, v) }

        val upperMethod = method.uppercase()
        if (upperMethod == "POST") {
            val bodyStr = body.orEmpty()
            val contentType = mergedHeaders.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value
                ?: if (bodyStr.trimStart().startsWith("{")) "application/json; charset=UTF-8"
                else "application/x-www-form-urlencoded; charset=UTF-8"
            builder.post(bodyStr.toRequestBody(contentType.toMediaType()))
        } else if (upperMethod == "HEAD") {
            builder.head()
        } else {
            builder.get()
        }

        return runCatching {
            sourceClient.newCall(builder.build()).execute().use { resp ->
                val respHeaders = LinkedHashMap<String, String>()
                resp.headers.forEach { (k, v) -> respHeaders[k] = v }
                val text = if (upperMethod == "HEAD") {
                    ""
                } else {
                    decodeResponseBytes(resp.body.bytes(), resp.header("Content-Type"), inlineCharset)
                }
                RhinoJsBridge.JsStrResponse(
                    url = resp.request.url.toString(),
                    code = resp.code,
                    bodyText = text,
                    headerMap = respHeaders
                )
            }
        }.getOrElse {
            RhinoJsBridge.JsStrResponse(url = resolved, code = 0, bodyText = "")
        }
    }

    suspend fun importSourcesFromUrl(url: String): Result<Int> = withContext(Dispatchers.IO) {
        importSourcesFromUrlSmart(url).mapCatching { outcome ->
            when (outcome) {
                is SourceImportOutcome.Imported -> outcome.totalCount
                is SourceImportOutcome.DiscoveredLinks ->
                    throw IllegalStateException("该地址是导航网页，请在智能导入弹窗中勾选订阅链接")
            }
        }
    }

    // 专用订阅拉取客户端：5s 握手快切，15s 无新字节才判卡死，callTimeout=0 绝不中途硬杀断流
    private val importClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .build()
    }

    /**
     * 全能智能导入：解码 yuedu:// / legado:// 协议、多路国内镜像自动切换（零中途断流）、
     * 默认自动过滤不可解密的异次元 `:_H` 加密源，并在粘贴 HTML 导航页时自动嗅探订阅链接。
     */
    suspend fun importSourcesFromUrlSmart(rawUrl: String): Result<SourceImportOutcome> = withContext(Dispatchers.IO) {
        val unwrapped = SmartSourceImporter.unwrapImportUrl(rawUrl)
        if (unwrapped.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("订阅链接不能为空"))
        }
        val candidates = SmartSourceImporter.buildMirrorFallbackUrls(unwrapped)
        runCatching {
            var fallbackDiscovered: SourceImportOutcome.DiscoveredLinks? = null
            var lastError: String? = null
            for (url in candidates) {
                val host = runCatching { URI(url).host }.getOrNull()
                val fetched = fetchImportTextSuspend(url)
                if (fetched.isNullOrBlank()) {
                    lastError = "节点 $host 连接超时或无响应"
                    continue
                }

                // 1. 尝试解析 Legado / 异次元书源 JSON（默认自动跳过 :_H 私有加密源）
                val report = LegadoSourceParser.parseSourcesDetailed(fetched, skipEncrypted = true)
                if (report.usable.isNotEmpty() || report.skippedEncryptedCount > 0) {
                    if (report.usable.isNotEmpty()) {
                        val (addedCount, updatedCount) = upsertSourcesPreservingEnabled(report.usable)
                        val comicCount = report.usable.count { it.bookSourceType == 2 }
                        return@runCatching SourceImportOutcome.Imported(
                            totalCount = report.usable.size,
                            comicCount = comicCount,
                            skippedEncryptedCount = report.skippedEncryptedCount,
                            usedMirrorHost = host,
                            addedCount = addedCount,
                            updatedCount = updatedCount
                        )
                    } else {
                        throw IllegalStateException("该订阅包含 ${report.skippedEncryptedCount} 条异次元私有加密源（:_H），当前无法解密")
                    }
                }

                // 2. 如果是网页，暂存嗅探出的订阅链接（优先继续试其他镜像节点，全部非 JSON 时再返回）
                if (SmartSourceImporter.isLikelyHtml(fetched)) {
                    val (pageTitle, links) = SmartSourceImporter.sniffSubscriptionLinksFromHtml(fetched, url)
                    if (links.isNotEmpty() && fallbackDiscovered == null) {
                        fallbackDiscovered = SourceImportOutcome.DiscoveredLinks(pageTitle, links)
                    } else {
                        lastError = "节点 $host 返回了错误网页而非 JSON"
                    }
                } else {
                    lastError = "节点 $host 返回内容不是有效书源 JSON"
                }
            }

            if (fallbackDiscovered != null) {
                return@runCatching fallbackDiscovered
            }
            throw IllegalStateException(
                "拉取失败（已尝试 ${candidates.size} 条国内镜像线路）${if (!lastError.isNullOrBlank()) "：$lastError" else ""}"
            )
        }
    }

    private suspend fun fetchImportTextSuspend(url: String): String? = suspendCancellableCoroutine { cont ->
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DEFAULT_USER_AGENT)
            .get()
            .build()
        val call = importClient.newCall(req)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resume(null)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    if (!resp.isSuccessful) {
                        if (cont.isActive) cont.resume(null)
                        return
                    }
                    val text = runCatching {
                        val bytes = resp.body.bytes()
                        decodeResponseBytes(bytes, resp.header("Content-Type"), null)
                    }.getOrNull()
                    if (cont.isActive) cont.resume(text)
                }
            }
        })
    }

    override suspend fun importSourcesFromJson(json: String): Result<Int> = withContext(Dispatchers.IO) {
        importSourcesFromJsonWithStats(json).map { it.totalCount }
    }

    suspend fun importSourcesFromJsonWithStats(json: String): Result<SourceImportOutcome.Imported> =
        withContext(Dispatchers.IO) {
            runCatching {
                val report = LegadoSourceParser.parseSourcesDetailed(json, skipEncrypted = true)
                if (report.usable.isEmpty()) {
                    if (report.skippedEncryptedCount > 0) {
                        throw IllegalArgumentException("共 ${report.skippedEncryptedCount} 条均为异次元加密源（:_H），无法解密导入")
                    }
                    throw IllegalArgumentException("未解析到有效书源（请确认是 Legado JSON 格式）")
                }
                val (addedCount, updatedCount) = upsertSourcesPreservingEnabled(report.usable)
                val comicCount = report.usable.count { it.bookSourceType == 2 }
                SourceImportOutcome.Imported(
                    totalCount = report.usable.size,
                    comicCount = comicCount,
                    skippedEncryptedCount = report.skippedEncryptedCount,
                    addedCount = addedCount,
                    updatedCount = updatedCount
                )
            }
        }

    /**
     * 增量写入书源：保留已存在源的手动启停开关（绝不把用户停用的失效源又重新打开）。
     * 返回 Pair(新增数, 更新数)。
     */
    private suspend fun upsertSourcesPreservingEnabled(rules: List<BookSourceRule>): Pair<Int, Int> {
        val existingMap = bookSourceDao.getAllSummaries()
            .associateBy { it.bookSourceUrl }
        var added = 0
        var updated = 0
        val updatedUrls = ArrayList<String>(rules.size)
        rules.chunked(UPSERT_CHUNK_SIZE).forEach { chunk ->
            val entities = chunk.map { rule ->
                val prev = existingMap[rule.bookSourceUrl]
                if (prev == null) {
                    added++
                    rule.toEntity()
                } else {
                    updated++
                    rule.copy(
                        enabled = prev.enabled,
                        respondTime = prev.respondTime
                    ).toEntity()
                }
            }
            bookSourceDao.upsertAll(entities)
            entities.forEach { updatedUrls.add(it.bookSourceUrl) }
        }
        evictRuleCache(updatedUrls)
        return added to updated
    }

    suspend fun upsertSubscription(
        url: String,
        name: String? = null,
        importedCount: Int = 0,
        addedCount: Int = 0,
        error: String? = null,
        syncedNow: Boolean = true
    ) = withContext(Dispatchers.IO) {
        val dao = sourceSubscriptionDao ?: return@withContext
        val cleanUrl = SmartSourceImporter.unwrapImportUrl(url).ifBlank { url.trim() }
        if (cleanUrl.isBlank()) return@withContext
        val existing = dao.getByUrl(cleanUrl)
        val defaultName = name?.takeIf { it.isNotBlank() }
            ?: existing?.name?.takeIf { it.isNotBlank() }
            ?: runCatching {
                val uri = URI(cleanUrl)
                val seg = uri.path?.substringAfterLast('/')?.takeIf { it.isNotBlank() && it.length <= 28 }
                seg ?: uri.host.orEmpty()
            }.getOrDefault("书源订阅").ifBlank { "书源订阅" }
        dao.upsert(
            SourceSubscriptionEntity(
                url = cleanUrl,
                name = defaultName,
                autoSync = existing?.autoSync ?: true,
                lastSyncedAt = if (syncedNow) System.currentTimeMillis() else (existing?.lastSyncedAt ?: 0L),
                lastImportedCount = if (error == null && importedCount > 0) importedCount else (existing?.lastImportedCount ?: 0),
                lastAddedCount = if (error == null && syncedNow) addedCount else (existing?.lastAddedCount ?: 0),
                lastError = error,
                createdAt = existing?.createdAt ?: System.currentTimeMillis()
            )
        )
    }

    suspend fun syncSubscription(url: String): Result<SourceImportOutcome.Imported> = withContext(Dispatchers.IO) {
        val result = importSourcesFromUrlSmart(url)
        result.fold(
            onSuccess = { outcome ->
                when (outcome) {
                    is SourceImportOutcome.Imported -> {
                        upsertSubscription(
                            url = url,
                            importedCount = outcome.totalCount,
                            addedCount = outcome.addedCount,
                            error = null,
                            syncedNow = true
                        )
                        Result.success(outcome)
                    }
                    is SourceImportOutcome.DiscoveredLinks -> {
                        val msg = "该地址是导航网页，请手动勾选具体 JSON 订阅"
                        upsertSubscription(url = url, error = msg, syncedNow = true)
                        Result.failure(IllegalStateException(msg))
                    }
                }
            },
            onFailure = { err ->
                upsertSubscription(
                    url = url,
                    error = err.message ?: "同步失败",
                    syncedNow = true
                )
                Result.failure(err)
            }
        )
    }

    suspend fun syncAllSubscriptions(
        onlyDueAutoSync: Boolean = false,
        cooldownMs: Long = SUBSCRIPTION_AUTO_SYNC_COOLDOWN_MS
    ): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val dao = sourceSubscriptionDao ?: return@withContext (0 to 0)
        val now = System.currentTimeMillis()
        val targets = if (onlyDueAutoSync) {
            dao.getAutoSyncEnabled().filter { now - it.lastSyncedAt >= cooldownMs }
        } else {
            dao.getAll()
        }
        var okCount = 0
        var totalAdded = 0
        for (sub in targets) {
            val res = syncSubscription(sub.url)
            res.onSuccess { imported ->
                okCount++
                totalAdded += imported.addedCount
            }
        }
        okCount to totalAdded
    }

    suspend fun saveBackupSources(
        bookId: String,
        candidates: List<OnlineBookItem>,
        primarySourceUrl: String,
        maxCount: Int = MAX_BACKUP_SOURCES_PER_BOOK
    ): Int = withContext(Dispatchers.IO) {
        val dao = bookBackupSourceDao ?: return@withContext 0
        val filtered = candidates
            .filter { it.sourceUrl.isNotBlank() && it.bookUrl.isNotBlank() && it.sourceUrl != primarySourceUrl }
            .distinctBy { it.sourceUrl to it.bookUrl }
        if (filtered.isEmpty()) return@withContext 0
        val speedMap = bookSourceDao.getAllSummaries().associateBy({ it.bookSourceUrl }, { it.respondTime })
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
        val dao = bookBackupSourceDao ?: return@withContext 0
        if (dao.countForBook(bookId) >= 2) return@withContext 0
        val discovered = mutableListOf<OnlineBookItem>()
        withTimeoutOrNull(8_000L) {
            searchAlternativeSourcesForBook(title, author, mediaType).collect { list ->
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
        backupTocCache[backup.bookUrl]?.let { (ts, cached) ->
            if (now - ts in 0..BACKUP_TOC_CACHE_TTL_MS && cached.isNotEmpty()) return cached
        }
        val item = OnlineBookItem(
            sourceUrl = backup.sourceUrl,
            sourceName = backup.sourceName,
            bookUrl = backup.bookUrl,
            name = "",
            bookSourceType = mediaType
        )
        val detail = withTimeoutOrNull(TOC_VERIFY_TIMEOUT_MS) {
            getBookDetail(item).getOrNull()
        } ?: return emptyList()
        val chapters = detail.chapters.filterNot { it.isVolume }
        if (chapters.isNotEmpty()) {
            backupTocCache[backup.bookUrl] = now to chapters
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

        val dbCached = runCatching { chapterCacheDao.getChapter(bookId, chapter.index) }.getOrNull()
        if (dbCached != null && isContentAcceptable(dbCached.plainText)) {
            return@withContext Result.success(SelfHealChapterResult(content = dbCached.plainText))
        }

        val primaryResult = runCatching {
            val source = resolveSource(effectiveBook.sourceUrl)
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
        val backups = bookBackupSourceDao?.getForBook(bookId).orEmpty()
            .filter { it.sourceUrl != effectiveBook.sourceUrl }
            .take(4)
        for (backup in backups) {
            val backupChapters = runCatching { getBackupChaptersCached(backup, effectiveBook.bookSourceType) }.getOrDefault(emptyList())
            if (backupChapters.isEmpty()) continue
            val matchedIdx = matchChapterIndex(chapter.title, chapter.index, backupChapters)
            val matchedCh = backupChapters.getOrNull(matchedIdx) ?: continue
            val backupSource = resolveSource(backup.sourceUrl) ?: continue
            val healedText = withTimeoutOrNull(CHAPTER_TIMEOUT_MS) {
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
        val backups = bookBackupSourceDao?.getForBook(bookId).orEmpty().take(2)
        if (backups.isEmpty()) return@withContext primaryChapters
        val lastPrimary = primaryChapters.lastOrNull { !it.isVolume } ?: return@withContext primaryChapters

        val bestExtension = coroutineScope {
            backups.map { backup ->
                async(Dispatchers.IO) {
                    val bChapters = withTimeoutOrNull(4_000L) {
                        runCatching { getBackupChaptersCached(backup, 0) }.getOrDefault(emptyList())
                    }.orEmpty()
                    if (bChapters.size <= primaryChapters.count { !it.isVolume }) return@async emptyList<OnlineChapterItem>()
                    val matchIdx = matchChapterIndex(lastPrimary.title, primaryChapters.lastIndex, bChapters)
                    val matchTitleNorm = normalizeChapterTitle(bChapters.getOrNull(matchIdx)?.title.orEmpty())
                    val lastTitleNorm = normalizeChapterTitle(lastPrimary.title)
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
                .header("User-Agent", DEFAULT_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .get()
                .build()
            val html = sourceClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("网页请求失败（HTTP ${resp.code}）")
                }
                val bytes = resp.body.bytes()
                decodeResponseBytes(bytes, resp.header("Content-Type"), null)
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

    suspend fun setSourceType(url: String, type: Int) = withContext(Dispatchers.IO) {
        bookSourceDao.setSourceType(url, type)
        evictRuleCache(url)
    }

    override suspend fun getEnabledSources(): List<BookSourceRule> = withContext(Dispatchers.IO) {
        bookSourceDao.getEnabled().map { it.toRule() }
    }

    suspend fun disableSourcesByUrls(urls: Collection<String>) = withContext(Dispatchers.IO) {
        if (urls.isEmpty()) return@withContext
        val list = urls.toList()
        list.chunked(SQLITE_IN_CHUNK_SIZE).forEach { chunk ->
            bookSourceDao.disableByUrls(chunk)
        }
        evictRuleCache(list)
    }

    suspend fun setSourcesEnabledByUrls(urls: Collection<String>, enabled: Boolean) = withContext(Dispatchers.IO) {
        if (urls.isEmpty()) return@withContext
        val list = urls.toList()
        list.chunked(SQLITE_IN_CHUNK_SIZE).forEach { chunk ->
            bookSourceDao.setEnabledByUrls(chunk, enabled)
        }
        evictRuleCache(list)
    }

    suspend fun deleteSourcesByUrls(urls: Collection<String>) = withContext(Dispatchers.IO) {
        if (urls.isEmpty()) return@withContext
        val list = urls.toList()
        list.chunked(SQLITE_IN_CHUNK_SIZE).forEach { chunk ->
            bookSourceDao.deleteByUrls(chunk)
        }
        evictRuleCache(list)
    }

    /**
     * 对已入库的全部旧书源重新跑一遍 Legado 3.0 + 异次元/2.0 智能识别归类，
     * 修正误标入小说区的漫画源（分页读取防止超大书源包触发 CursorWindow OOM）。
     */
    suspend fun reclassifyStoredSources(): Int = withContext(Dispatchers.IO) {
        var fixedCount = 0
        var offset = 0
        while (true) {
            val chunk = bookSourceDao.getAllChunked(DB_PAGE_SIZE, offset)
            if (chunk.isEmpty()) break
            for (entity in chunk) {
                val rule = entity.toRule()
                val newType = LegadoSourceParser.reclassifyRule(rule)
                if (newType != entity.bookSourceType) {
                    bookSourceDao.setSourceType(entity.bookSourceUrl, newType)
                    evictRuleCache(entity.bookSourceUrl)
                    fixedCount++
                }
            }
            if (chunk.size < DB_PAGE_SIZE) break
            offset += chunk.size
        }
        fixedCount
    }

    suspend fun deleteEncryptedSources(): List<String> = withContext(Dispatchers.IO) {
        val encryptedUrls = mutableListOf<String>()
        var offset = 0
        while (true) {
            val chunk = bookSourceDao.getAllChunked(DB_PAGE_SIZE, offset)
            if (chunk.isEmpty()) break
            for (entity in chunk) {
                if (LegadoSourceParser.isEncryptedYiciyuanSource(entity.toRule())) {
                    encryptedUrls.add(entity.bookSourceUrl)
                }
            }
            if (chunk.size < DB_PAGE_SIZE) break
            offset += chunk.size
        }
        if (encryptedUrls.isNotEmpty()) {
            encryptedUrls.chunked(SQLITE_IN_CHUNK_SIZE).forEach { chunk ->
                bookSourceDao.deleteByUrls(chunk)
            }
            evictRuleCache(encryptedUrls)
        }
        encryptedUrls
    }

    suspend fun testSourceByUrl(
        sourceUrl: String,
        keyword: String? = null,
        verifyToc: Boolean = false
    ): Result<List<OnlineBookItem>> = withContext(Dispatchers.IO) {
        val source = resolveSource(sourceUrl)
            ?: return@withContext Result.failure(IllegalStateException("书源不存在或已被删除"))
        val effectiveKeyword = keyword?.takeIf { it.isNotBlank() }
            ?: source.ruleSearch?.checkKeyWord?.takeIf { it.isNotBlank() }
            ?: if (source.bookSourceType == 2) "海贼" else "凡人"
        testSource(source, effectiveKeyword, verifyToc)
    }

    suspend fun diagnoseSourceByUrl(
        sourceUrl: String,
        keyword: String? = null
    ): SourceDiagnosticReport = withContext(Dispatchers.IO) {
        val source = resolveSource(sourceUrl)
            ?: return@withContext SourceDiagnosticReport(
                sourceName = sourceUrl,
                sourceUrl = sourceUrl,
                mediaType = 0,
                requiresWebView = false,
                steps = listOf(
                    SourceDiagStep("规则加载", SourceDiagStatus.FAIL, 0L, "书源不存在或已被删除", "请刷新书源列表后重试")
                ),
                conclusion = "未找到该书源规则"
            )
        diagnoseSource(source, keyword)
    }

    suspend fun testSource(
        source: BookSourceRule,
        keyword: String = "凡人",
        verifyToc: Boolean = false
    ): Result<List<OnlineBookItem>> = withContext(Dispatchers.IO) {
        if (LegadoSourceParser.isEncryptedYiciyuanSource(source)) {
            runCatching { bookSourceDao.updateRespondTime(source.bookSourceUrl, FAILED_RESPOND_TIME_MS) }
            return@withContext Result.failure(IllegalStateException("异次元加密源（:_H）不兼容"))
        }
        val startMs = System.currentTimeMillis()
        val reqWebView = LegadoSourceParser.requiresWebView(source)
        runCatching {
            val results = withTimeoutOrNull(TEST_SOURCE_TIMEOUT_MS) {
                searchSingleSource(source, keyword, page = 1)
            } ?: throw IllegalStateException("超时")
            if (results.isEmpty() && reqWebView) {
                throw IllegalStateException("需WebView（纯引擎暂不支持）")
            }
            if (verifyToc && results.isNotEmpty()) {
                val detail = withTimeoutOrNull(TOC_VERIFY_TIMEOUT_MS) {
                    getBookDetail(results.first()).getOrNull()
                }
                if (detail == null || detail.chapters.isEmpty()) {
                    throw IllegalStateException(detail?.diagnosticReason?.take(22) ?: "规则过时(0章)")
                }
            }
            val cost = if (results.isNotEmpty()) {
                (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            } else {
                FAILED_RESPOND_TIME_MS
            }
            runCatching { bookSourceDao.updateRespondTime(source.bookSourceUrl, cost) }
            results
        }.onFailure {
            runCatching { bookSourceDao.updateRespondTime(source.bookSourceUrl, FAILED_RESPOND_TIME_MS) }
        }
    }

    /**
     * 单源四步体检：依次运行 搜索 → 详情 → 目录 → 正文/图片，返回透明诊断报告。
     */
    suspend fun diagnoseSource(
        source: BookSourceRule,
        keyword: String? = null
    ): SourceDiagnosticReport = withContext(Dispatchers.IO) {
        val effectiveKeyword = keyword?.takeIf { it.isNotBlank() }
            ?: source.ruleSearch?.checkKeyWord?.takeIf { it.isNotBlank() }
            ?: if (source.bookSourceType == 2) "海贼" else "凡人"
        val reqWebView = LegadoSourceParser.requiresWebView(source)
        val steps = mutableListOf<SourceDiagStep>()
        val jsLogs = Collections.synchronizedList(mutableListOf<String>())

        if (LegadoSourceParser.isEncryptedYiciyuanSource(source)) {
            return@withContext SourceDiagnosticReport(
                sourceName = source.bookSourceName,
                sourceUrl = source.bookSourceUrl,
                mediaType = source.bookSourceType,
                requiresWebView = reqWebView,
                steps = listOf(
                    SourceDiagStep("规则校验", SourceDiagStatus.FAIL, 0L, "异次元私有加密源（:_H）", "第三方阅读器无法解密，建议停用或删除")
                ),
                conclusion = "该书源使用异次元私有加密，无法在本软件运行"
            )
        }

        // Step 1: 搜索
        val jsBridge = buildJsBridge(source) { msg ->
            if (jsLogs.size < 6) jsLogs.add(msg.take(120))
        }
        val t1 = System.currentTimeMillis()
        val searchRes = withTimeoutOrNull(TEST_SOURCE_TIMEOUT_MS + 2_000L) {
            runCatching { searchSingleSource(source, effectiveKeyword, page = 1, jsBridge = jsBridge) }
        }
        val e1 = (System.currentTimeMillis() - t1).coerceAtLeast(1L)
        val searchHits = searchRes?.getOrNull().orEmpty()
        val firstBook = searchHits.firstOrNull()
        val searchErr = jsBridge.lastError ?: searchRes?.exceptionOrNull()?.message

        if (firstBook == null) {
            val (status, summary, detail) = when {
                searchRes == null -> Triple(SourceDiagStatus.FAIL, "搜索超时", "超过 ${(TEST_SOURCE_TIMEOUT_MS + 2000L) / 1000}s 未响应，可能是源站失效或网络受限")
                searchErr != null -> Triple(SourceDiagStatus.FAIL, "JS/规则异常", searchErr)
                reqWebView -> Triple(SourceDiagStatus.FAIL, "不兼容 · 需WebView", "该书源依赖 WebView 动态渲染/过反爬，纯引擎无法抓取")
                else -> Triple(SourceDiagStatus.FAIL, "搜索无结果（关键词：$effectiveKeyword）", "可能站源改版、接口失效或需登录/Cookie")
            }
            steps.add(SourceDiagStep("1. 搜索", status, e1, summary, detail))
            steps.add(SourceDiagStep("2. 详情", SourceDiagStatus.SKIPPED, 0L, "前序失败已跳过"))
            steps.add(SourceDiagStep("3. 目录", SourceDiagStatus.SKIPPED, 0L, "前序失败已跳过"))
            steps.add(SourceDiagStep("4. 正文/图片", SourceDiagStatus.SKIPPED, 0L, "前序失败已跳过"))
            return@withContext SourceDiagnosticReport(
                sourceName = source.bookSourceName,
                sourceUrl = source.bookSourceUrl,
                mediaType = source.bookSourceType,
                requiresWebView = reqWebView,
                steps = steps,
                conclusion = if (reqWebView) "该源依赖 WebView，建议停用并换用纯 HTTP 书源" else "搜索阶段失败：$summary"
            )
        }
        steps.add(SourceDiagStep("1. 搜索", SourceDiagStatus.PASS, e1, "命中 ${searchHits.size} 本（首本：《${firstBook.name}》）"))

        // Step 2 & 3: 详情与目录
        jsBridge.clearLastError()
        val t2 = System.currentTimeMillis()
        val detailRes = withTimeoutOrNull(TOC_VERIFY_TIMEOUT_MS + 3_000L) {
            runCatching { getBookDetailInternal(firstBook, source, jsBridge) }
        }
        val e2 = (System.currentTimeMillis() - t2).coerceAtLeast(1L)
        val detail = detailRes?.getOrNull()
        val detailErr = jsBridge.lastError ?: detailRes?.exceptionOrNull()?.message

        if (detail == null) {
            val summary = if (detailRes == null) "详情页超时" else "详情请求失败"
            steps.add(SourceDiagStep("2. 详情", SourceDiagStatus.FAIL, e2, summary, detailErr))
            steps.add(SourceDiagStep("3. 目录", SourceDiagStatus.SKIPPED, 0L, "前序失败已跳过"))
            steps.add(SourceDiagStep("4. 正文/图片", SourceDiagStatus.SKIPPED, 0L, "前序失败已跳过"))
            return@withContext SourceDiagnosticReport(
                sourceName = source.bookSourceName,
                sourceUrl = source.bookSourceUrl,
                mediaType = source.bookSourceType,
                requiresWebView = reqWebView,
                steps = steps,
                conclusion = "详情阶段失败：$summary"
            )
        }
        steps.add(SourceDiagStep("2. 详情", SourceDiagStatus.PASS, e2, "获取成功（${detail.item.name}）", detail.tocUrl))

        val usableChapters = detail.chapters.filterNot { it.isVolume }
        if (usableChapters.isEmpty()) {
            val reason = detail.diagnosticReason
                ?: detailErr?.let { "JS异常：$it" }
                ?: if (reqWebView) "需WebView（纯引擎暂不支持）" else "规则过时(0章)"
            steps.add(
                SourceDiagStep(
                    "3. 目录",
                    SourceDiagStatus.FAIL,
                    0L,
                    "解析出 0 章",
                    buildString {
                        append(reason)
                        if (jsLogs.isNotEmpty()) append("\n日志：${jsLogs.joinToString(" | ")}")
                    }
                )
            )
            steps.add(SourceDiagStep("4. 正文/图片", SourceDiagStatus.SKIPPED, 0L, "无可用章节已跳过"))
            return@withContext SourceDiagnosticReport(
                sourceName = source.bookSourceName,
                sourceUrl = source.bookSourceUrl,
                mediaType = source.bookSourceType,
                requiresWebView = reqWebView,
                steps = steps,
                conclusion = "目录解析为 0 章：$reason"
            )
        } else if (detail.isHeuristicToc) {
            steps.add(
                SourceDiagStep(
                    "3. 目录",
                    SourceDiagStatus.WARN,
                    0L,
                    "智能兜底提取 ${usableChapters.size} 章",
                    detail.diagnosticReason ?: "原书源规则 0 章，已自动救回"
                )
            )
        } else {
            steps.add(SourceDiagStep("3. 目录", SourceDiagStatus.PASS, 0L, "共 ${usableChapters.size} 章（首章：${usableChapters.first().title}）"))
        }

        // Step 4: 正文 / 漫画图片
        val sampleChapter = usableChapters.first()
        jsBridge.clearLastError()
        val t4 = System.currentTimeMillis()
        if (source.bookSourceType == 2) {
            val comicRes = withTimeoutOrNull(CHAPTER_TIMEOUT_MS + 2_000L) {
                runCatching { fetchComicChapterPagesInternal(source, sampleChapter, jsBridge) }
            }
            val e4 = (System.currentTimeMillis() - t4).coerceAtLeast(1L)
            val pages = comicRes?.getOrNull().orEmpty()
            val cErr = jsBridge.lastError ?: comicRes?.exceptionOrNull()?.message
            if (pages.isNotEmpty()) {
                val hasReferer = pages.first().headers.keys.any { it.equals("Referer", true) }
                steps.add(
                    SourceDiagStep(
                        "4. 漫画图片",
                        SourceDiagStatus.PASS,
                        e4,
                        "提取到 ${pages.size} 张图${if (hasReferer) "（已带防盗链头）" else ""}",
                        pages.first().uriOrUrl.take(120)
                    )
                )
            } else {
                steps.add(
                    SourceDiagStep(
                        "4. 漫画图片",
                        SourceDiagStatus.FAIL,
                        e4,
                        if (comicRes == null) "图片提取超时" else "提取出 0 张图片",
                        cErr ?: if (reqWebView) "该漫画话正文需 WebView 动态解密" else "请检查防盗链或 ruleContent"
                    )
                )
            }
        } else {
            val textRes = withTimeoutOrNull(CHAPTER_TIMEOUT_MS + 2_000L) {
                runCatching { fetchChapterLive(source, sampleChapter, jsBridge) }
            }
            val e4 = (System.currentTimeMillis() - t4).coerceAtLeast(1L)
            val content = textRes?.getOrNull().orEmpty()
            val cErr = jsBridge.lastError ?: textRes?.exceptionOrNull()?.message
            if (content.isNotBlank()) {
                steps.add(
                    SourceDiagStep(
                        "4. 正文",
                        SourceDiagStatus.PASS,
                        e4,
                        "成功（${content.length} 字）",
                        content.take(80).replace("\n", " ")
                    )
                )
            } else {
                steps.add(
                    SourceDiagStep(
                        "4. 正文",
                        SourceDiagStatus.FAIL,
                        e4,
                        if (textRes == null) "正文提取超时" else "提取为空",
                        cErr ?: if (reqWebView) "该章节正文需 WebView 解密" else "可能是 VIP 章节或规则失效"
                    )
                )
            }
        }

        val lastStep = steps.last()
        val conclusion = when {
            lastStep.status == SourceDiagStatus.PASS && detail.isHeuristicToc -> "可用（目录依赖智能兜底，建议留意后续换源）"
            lastStep.status == SourceDiagStatus.PASS -> "全部通过，该书源健康可用"
            else -> "前序正常，但「${lastStep.stepName}」失败：${lastStep.summary}"
        }
        SourceDiagnosticReport(
            sourceName = source.bookSourceName,
            sourceUrl = source.bookSourceUrl,
            mediaType = source.bookSourceType,
            requiresWebView = reqWebView,
            steps = steps,
            conclusion = conclusion
        )
    }

    fun batchTestSourceUrls(
        sourceUrls: List<String>,
        keyword: String = "凡人",
        verifyToc: Boolean = false
    ): Flow<BatchTestUpdate> = channelFlow {
        if (sourceUrls.isEmpty()) return@channelFlow
        val total = sourceUrls.size
        val workerCount = (if (verifyToc) 8 else BATCH_TEST_CONCURRENCY).coerceAtMost(total)
        val cursor = AtomicInteger(0)
        val done = AtomicInteger(0)
        val pendingTimes = ConcurrentHashMap<String, Long>()

        try {
            coroutineScope {
                repeat(workerCount) {
                    launch(Dispatchers.IO) {
                        while (true) {
                            val idx = cursor.getAndIncrement()
                            if (idx >= total) break
                            val url = sourceUrls[idx]
                            val source = resolveSource(url)
                            if (source == null) {
                                val count = done.incrementAndGet()
                                trySend(
                                    BatchTestUpdate(
                                        sourceUrl = url,
                                        success = false,
                                        label = "失败 · 规则不存在",
                                        doneCount = count,
                                        totalCount = total
                                    )
                                )
                                continue
                            }
                            val update = testSingleSourceForBatch(
                                source = source,
                                keyword = keyword,
                                verifyToc = verifyToc,
                                done = done,
                                total = total,
                                pendingTimes = pendingTimes
                            )
                            flushRespondTimes(pendingTimes)
                            trySend(update)
                        }
                    }
                }
            }
        } finally {
            flushRespondTimes(pendingTimes, force = true)
        }
    }

    fun batchTestSources(
        sources: List<BookSourceRule>,
        keyword: String = "凡人",
        verifyToc: Boolean = false
    ): Flow<BatchTestUpdate> = channelFlow {
        if (sources.isEmpty()) return@channelFlow
        val total = sources.size
        val workerCount = (if (verifyToc) 8 else BATCH_TEST_CONCURRENCY).coerceAtMost(total)
        val cursor = AtomicInteger(0)
        val done = AtomicInteger(0)
        val pendingTimes = ConcurrentHashMap<String, Long>()

        try {
            coroutineScope {
                repeat(workerCount) {
                    launch(Dispatchers.IO) {
                        while (true) {
                            val idx = cursor.getAndIncrement()
                            if (idx >= total) break
                            val update = testSingleSourceForBatch(
                                source = sources[idx],
                                keyword = keyword,
                                verifyToc = verifyToc,
                                done = done,
                                total = total,
                                pendingTimes = pendingTimes
                            )
                            flushRespondTimes(pendingTimes)
                            trySend(update)
                        }
                    }
                }
            }
        } finally {
            flushRespondTimes(pendingTimes, force = true)
        }
    }

    private suspend fun testSingleSourceForBatch(
        source: BookSourceRule,
        keyword: String,
        verifyToc: Boolean,
        done: AtomicInteger,
        total: Int,
        pendingTimes: ConcurrentHashMap<String, Long>
    ): BatchTestUpdate {
        if (LegadoSourceParser.isEncryptedYiciyuanSource(source)) {
            pendingTimes[source.bookSourceUrl] = FAILED_RESPOND_TIME_MS
            return BatchTestUpdate(
                sourceUrl = source.bookSourceUrl,
                success = false,
                label = "不兼容 · 异次元加密源",
                doneCount = done.incrementAndGet(),
                totalCount = total
            )
        }

        val reqWebView = LegadoSourceParser.requiresWebView(source)
        val t0 = System.currentTimeMillis()
        val jsBridge = buildJsBridge(source)
        val res = withTimeoutOrNull(TEST_SOURCE_TIMEOUT_MS) {
            runCatching { searchSingleSource(source, keyword, page = 1, jsBridge = jsBridge) }
        }
        val hits = res?.getOrNull()
        var tocChapters = -1
        var tocHeuristic = false
        var tocFailedMsg: String? = null

        if (verifyToc && !hits.isNullOrEmpty()) {
            var tocErrorReason: String? = null
            val detail = withTimeoutOrNull(TOC_VERIFY_TIMEOUT_MS) {
                runCatching {
                    getBookDetailInternal(hits.first(), source, jsBridge)
                }.onFailure { err ->
                    if (err is kotlinx.coroutines.CancellationException) throw err
                    tocErrorReason = err.message?.take(28) ?: "详情页请求失败"
                }.getOrNull()
            }
            if (detail == null) {
                tocFailedMsg = tocErrorReason ?: "目录超时"
            } else if (detail.chapters.isEmpty()) {
                tocFailedMsg = when {
                    reqWebView -> "需WebView"
                    !jsBridge.lastError.isNullOrBlank() -> "JS异常"
                    else -> "规则过时(0章)"
                }
            } else {
                tocChapters = detail.chapters.size
                tocHeuristic = detail.isHeuristicToc
            }
        }

        val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
        val ok = !hits.isNullOrEmpty() && tocFailedMsg == null
        pendingTimes[source.bookSourceUrl] = if (ok) elapsed else FAILED_RESPOND_TIME_MS
        val label = when {
            res == null -> "失败 · 超时"
            res.isFailure -> "失败 · ${res.exceptionOrNull()?.message?.take(18) ?: "异常"}"
            hits.isNullOrEmpty() && reqWebView -> "不兼容 · 需WebView"
            hits.isNullOrEmpty() && !jsBridge.lastError.isNullOrBlank() -> "失败 · JS异常"
            hits.isNullOrEmpty() -> "无结果 · ${elapsed}ms"
            tocFailedMsg == "需WebView" -> "不兼容 · 需WebView"
            tocFailedMsg != null -> "失败 · $tocFailedMsg"
            verifyToc && tocChapters > 0 && tocHeuristic -> "可用 · ${tocChapters}章(兜底) · ${elapsed}ms"
            verifyToc && tocChapters > 0 -> "可用 · ${tocChapters}章 · ${elapsed}ms"
            else -> "可用 · ${hits.size} 条 · ${elapsed}ms"
        }
        return BatchTestUpdate(
            sourceUrl = source.bookSourceUrl,
            success = ok,
            label = label,
            doneCount = done.incrementAndGet(),
            totalCount = total
        )
    }

    /**
     * Streaming concurrent search: uses lightweight summary rows, bounded worker pool,
     * lazy rule resolution, batched respondTime flushes, and throttled UI emissions.
     */
    fun searchBooksStreaming(
        keyword: String,
        sourceUrls: List<String>? = null,
        page: Int = 1,
        bookSourceType: Int = 0,
        exactMatchOnly: Boolean = false,
        sourceGroup: String? = null,
        forceRefresh: Boolean = false
    ): Flow<SearchProgressSnapshot> = channelFlow {
        val kw = keyword.trim()
        if (kw.isEmpty()) {
            trySend(SearchProgressSnapshot(emptyList(), 0, 0, 0))
            return@channelFlow
        }

        val cacheKey = "$bookSourceType|${sourceGroup.orEmpty()}|$exactMatchOnly|$page|${kw.lowercase()}"
        if (sourceUrls.isNullOrEmpty() && !forceRefresh) {
            val cached = synchronized(directSearchCacheLock) {
                directSearchCache[cacheKey]?.takeIf { System.currentTimeMillis() - it.first <= DIRECT_SEARCH_CACHE_TTL_MS }?.second
            }
            if (cached != null) {
                trySend(cached)
                return@channelFlow
            }
        }
        if (forceRefresh) clearSessionCircuitBreaker()

        // 解析「书名 作者」空格组合查询：主词发给书源接口，副词用于本地精准过滤与置顶加权
        val (requestKw, filterTokens) = parseCompositeSearchQuery(kw)
        val summaries = if (sourceUrls.isNullOrEmpty()) {
            bookSourceDao.getEnabledSummariesByType(bookSourceType).filter { src ->
                sourceGroup.isNullOrBlank() || src.bookSourceGroup?.contains(sourceGroup, ignoreCase = true) == true
            }
        } else {
            val allowed = sourceUrls.toSet()
            bookSourceDao.getAllSummaries().filter { it.enabled && it.bookSourceUrl in allowed }
        }
        // 持久健康分统一排序（全量不漏源）：非WebView -> 健康分(金牌≥5/正常/异常<0) -> 纯规则优先于重JS -> 实测速度 -> 权重 -> 顺序
        val targets = summaries.sortedWith(
            compareBy(
                { if (it.requiresWebViewFlag != 0) 1 else 0 },
                { src ->
                    when {
                        goldSourceUrls.containsKey(src.bookSourceUrl) || src.healthScore >= 5 -> 0
                        src.healthScore >= 0 -> 1
                        else -> 2
                    }
                },
                { if (it.usesJsFlag != 0) 1 else 0 },
                { src ->
                    when {
                        src.respondTime in 1L..15_000L -> 0
                        src.respondTime < 900_000L -> 1
                        else -> 2
                    }
                },
                { src -> if (src.respondTime in 1L..15_000L) src.respondTime else 0L },
                { -it.healthScore },
                { -it.weight },
                { it.customOrder }
            )
        )
        val total = targets.size
        if (total == 0) {
            trySend(SearchProgressSnapshot(emptyList(), 0, 0, 0))
            return@channelFlow
        }

        val workerCount = SEARCH_CONCURRENCY.coerceAtMost(total)
        val cursor = AtomicInteger(0)
        val finished = AtomicInteger(0)
        val matched = AtomicInteger(0)
        val lowerKw = kw.lowercase()
        val pendingTimes = ConcurrentHashMap<String, Long>()
        val pendingHealth = ConcurrentHashMap<String, Int>()
        val prefetchedRules = ConcurrentHashMap<String, BookSourceRule>()
        val resultChannel = Channel<Pair<BookSourceRule, List<OnlineBookItem>>>(Channel.UNLIMITED)

        // 先缓存优先预热首批 80 条书源规则到内存，热命中直接 0ms 零 SQLite I/O
        resolveSourcesBatchBySummaries(targets.take(80)).forEach { prefetchedRules[it.bookSourceUrl] = it }

        val producerJob = launch(Dispatchers.IO) {
            // 后台按批继续预热后续书源规则
            val prefetchJob = if (targets.size > 80) {
                launch(Dispatchers.IO) {
                    targets.drop(80).chunked(60).forEach { chunk ->
                        resolveSourcesBatchBySummaries(chunk).forEach {
                            prefetchedRules[it.bookSourceUrl] = it
                        }
                    }
                }
            } else null
            try {
                coroutineScope {
                    repeat(workerCount) {
                        launch(Dispatchers.IO) {
                            while (true) {
                                val idx = cursor.getAndIncrement()
                                if (idx >= total) break
                                val summary = targets[idx]
                                if (isSessionCircuitOpen(summary.bookSourceUrl)) {
                                    resultChannel.trySend(
                                        BookSourceRule(summary.bookSourceUrl, summary.bookSourceName) to emptyList()
                                    )
                                    continue
                                }
                                val source = prefetchedRules.remove(summary.bookSourceUrl)
                                    ?: resolveSource(summary.bookSourceUrl)
                                if (source == null) {
                                    resultChannel.trySend(
                                        BookSourceRule(summary.bookSourceUrl, summary.bookSourceName) to emptyList()
                                    )
                                    continue
                                }
                                val t0 = System.currentTimeMillis()
                                val hitResult = withTimeoutOrNull(SINGLE_SOURCE_TIMEOUT_MS) {
                                    runCatching {
                                        searchSingleSource(
                                            source = source,
                                            keyword = requestKw,
                                            page = page,
                                            httpClient = searchClient,
                                            maxBodyBytes = SEARCH_MAX_BODY_BYTES
                                        )
                                    }
                                }
                                val hits = hitResult?.getOrNull()
                                if (hits != null && hits.isNotEmpty()) {
                                    sessionNetworkFails.remove(source.bookSourceUrl)
                                    val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                                    pendingTimes[source.bookSourceUrl] = elapsed
                                    pendingHealth[source.bookSourceUrl] = (pendingHealth[source.bookSourceUrl] ?: 0) + 1
                                    matched.incrementAndGet()
                                    resultChannel.trySend(source to hits)
                                } else {
                                    if (hitResult == null || hitResult.isFailure) {
                                        pendingTimes[source.bookSourceUrl] = FAILED_RESPOND_TIME_MS
                                        pendingHealth[source.bookSourceUrl] = (pendingHealth[source.bookSourceUrl] ?: 0) - 2
                                        recordSessionNetworkFail(source.bookSourceUrl)
                                    } else {
                                        sessionNetworkFails.remove(source.bookSourceUrl)
                                    }
                                    resultChannel.trySend(source to emptyList())
                                }
                                flushRespondTimes(pendingTimes)
                                flushHealthScores(pendingHealth)
                            }
                        }
                    }
                }
            } finally {
                prefetchJob?.cancel()
                flushRespondTimes(pendingTimes, force = true)
                flushHealthScores(pendingHealth, force = true)
                resultChannel.close()
            }
        }

        // 同书多源折叠：主卡选最佳源，其余匹配源保留在 alternateSources；若借用封面同步记录真实 coverReferer
        val deduped = LinkedHashMap<String, Pair<BookSourceRule, OnlineBookItem>>()
        var lastEmitMs = 0L
        var emittedAnyResult = false
        for ((source, hits) in resultChannel) {
            var changed = false
            for (item in hits) {
                if (exactMatchOnly) {
                    val matchesExact = if (filterTokens.size >= 2) {
                        val combined = "${item.name} ${item.author}".lowercase()
                        filterTokens.all { combined.contains(it) }
                    } else {
                        item.name.contains(requestKw, ignoreCase = true) ||
                            item.author.contains(requestKw, ignoreCase = true)
                    }
                    if (!matchesExact) continue
                }
                val key = "${item.name.trim().lowercase()}|${item.author.trim().lowercase()}"
                val existing = deduped[key]
                if (existing == null) {
                    deduped[key] = source to item.copy(alternateSources = emptyList())
                    changed = true
                } else {
                    val oldPrimary = existing.second
                    val allAlts = (oldPrimary.alternateSources + oldPrimary.copy(alternateSources = emptyList()) + item)
                        .distinctBy { it.sourceUrl to it.bookUrl }
                    if (isBetterSource(source, existing.first)) {
                        val useOwnCover = !item.coverUrl.isNullOrBlank()
                        val merged = item.copy(
                            coverUrl = if (useOwnCover) item.coverUrl else oldPrimary.coverUrl,
                            coverReferer = if (useOwnCover) item.coverReferer else (oldPrimary.coverReferer ?: oldPrimary.sourceUrl),
                            intro = item.intro ?: oldPrimary.intro,
                            alternateSources = allAlts.filterNot { it.sourceUrl == item.sourceUrl && it.bookUrl == item.bookUrl }
                        )
                        deduped[key] = source to merged
                    } else {
                        val keepOldCover = !oldPrimary.coverUrl.isNullOrBlank()
                        val merged = oldPrimary.copy(
                            coverUrl = if (keepOldCover) oldPrimary.coverUrl else item.coverUrl,
                            coverReferer = if (keepOldCover) oldPrimary.coverReferer else (item.coverReferer ?: item.sourceUrl),
                            intro = oldPrimary.intro ?: item.intro,
                            alternateSources = allAlts.filterNot { it.sourceUrl == oldPrimary.sourceUrl && it.bookUrl == oldPrimary.bookUrl }
                        )
                        deduped[key] = existing.first to merged
                    }
                    changed = true
                }
            }
            val doneCount = finished.incrementAndGet()
            val now = System.currentTimeMillis()
            val isFirstHit = changed && !emittedAnyResult && deduped.isNotEmpty()
            if (isFirstHit || doneCount == total || (now - lastEmitMs >= STREAM_EMIT_INTERVAL_MS && (changed || doneCount % 5 == 0))) {
                lastEmitMs = now
                if (deduped.isNotEmpty()) emittedAnyResult = true
                val sorted = sortSearchResults(deduped.values, requestKw, lowerKw, filterTokens)
                trySend(
                    SearchProgressSnapshot(
                        books = sorted,
                        finishedSources = doneCount,
                        totalSources = total,
                        matchedSources = matched.get()
                    )
                )
            }
        }
        producerJob.join()
        if (sourceUrls.isNullOrEmpty() && deduped.isNotEmpty()) {
            val finalSnap = SearchProgressSnapshot(
                books = sortSearchResults(deduped.values, requestKw, lowerKw, filterTokens),
                finishedSources = finished.get(),
                totalSources = total,
                matchedSources = matched.get()
            )
            synchronized(directSearchCacheLock) {
                directSearchCache[cacheKey] = System.currentTimeMillis() to finalSnap
            }
        }
    }

    /**
     * 主流风向榜 → 本地全源流式三维对齐 + 真可看验货引擎（小说 & 漫画双轨通用）：
     * - 第 1 级：32 并发全源海选，自动剥离副标题并过 BookMatchScorer 过滤同名不同书；
     * - 第 2 级：6 并发后台验货协程，实测目录章节数 > 0 且首章正文≥80字 / 漫画首话出图≥1张，
     *   同时预热目录与首章缓存供点击「立即阅读」秒开；
     * - 凑齐 targetGreenCount 条绿源自动暂停省电省流，支持从 nextResumeOffset 继续深挖。
     */
    fun findVerifiedSourcesForRankBook(
        target: MainstreamRankBook,
        targetGreenCount: Int = 6,
        resumeOffset: Int = 0,
        existingCandidates: List<VerifiedSourceCandidate> = emptyList(),
        forceRefresh: Boolean = false
    ): Flow<VerifiedSourceMatchSnapshot> = channelFlow {
        val rawTitle = target.title.trim()
        val coreTitle = BookMatchScorer.stripSubtitle(rawTitle)
        val searchKw = if (coreTitle.length >= 2) coreTitle else rawTitle
        if (searchKw.isEmpty()) {
            trySend(VerifiedSourceMatchSnapshot(existingCandidates, 0, 0, 0, false, 0, false, true))
            return@channelFlow
        }

        val matchCacheKey = "${target.mediaType}|${BookMatchScorer.normalizeTitle(searchKw)}|${BookMatchScorer.normalizeAuthors(target.author).joinToString(",")}"
        if (resumeOffset == 0 && existingCandidates.isEmpty() && !forceRefresh) {
            val cachedSnap = synchronized(verifiedMatchCacheLock) {
                val entry = verifiedMatchCache[matchCacheKey]
                if (entry != null && System.currentTimeMillis() - entry.first <= VERIFIED_MATCH_CACHE_TTL_MS && entry.second.verifiedCount > 0) {
                    entry.second
                } else {
                    null
                }
            }
            if (cachedSnap != null) {
                trySend(cachedSnap)
                return@channelFlow
            }
        }

        val allEnabled = bookSourceDao.getEnabledSummariesByType(target.mediaType)
            .sortedWith(
                compareBy(
                    { if (it.requiresWebViewFlag != 0) 1 else 0 },
                    { src ->
                        when {
                            goldSourceUrls.containsKey(src.bookSourceUrl) || src.healthScore >= 5 -> 0
                            src.healthScore >= 0 -> 1
                            else -> 2
                        }
                    },
                    { if (it.usesJsFlag != 0) 1 else 0 },
                    { src ->
                        when {
                            src.respondTime in 1L..15_000L -> 0
                            src.respondTime < 900_000L -> 1
                            else -> 2
                        }
                    },
                    { src -> if (src.respondTime in 1L..15_000L) src.respondTime else 0L },
                    { -it.healthScore },
                    { -it.weight },
                    { it.customOrder }
                )
            )
        val total = allEnabled.size
        val startOffset = resumeOffset.coerceIn(0, total)
        if (total == 0 || startOffset >= total) {
            val greenCnt = existingCandidates.count { it.status == VerifiedSourceStatus.VERIFIED }
            trySend(VerifiedSourceMatchSnapshot(existingCandidates, total, total, greenCnt, false, total, false, true))
            return@channelFlow
        }

        val remaining = allEnabled.subList(startOffset, total)
        val candidateMap = ConcurrentHashMap<String, VerifiedSourceCandidate>()
        existingCandidates.forEach { c -> candidateMap["${c.item.sourceUrl}::${c.item.bookUrl}"] = c }
        val greenCount = AtomicInteger(existingCandidates.count { it.status == VerifiedSourceStatus.VERIFIED })
        val scanned = AtomicInteger(startOffset)
        val quotaReached = java.util.concurrent.atomic.AtomicBoolean(false)
        val cursor = AtomicInteger(0)
        val pendingTimes = ConcurrentHashMap<String, Long>()
        val pendingHealth = ConcurrentHashMap<String, Int>()
        val prefetchedRules = ConcurrentHashMap<String, BookSourceRule>()
        val verifyChannel = Channel<Triple<BookSourceRule, OnlineBookItem, BookMatchScorer.MatchScore>>(Channel.UNLIMITED)
        val updateSignal = Channel<Unit>(Channel.CONFLATED)
        val searchJobRef = java.util.concurrent.atomic.AtomicReference<Job?>(null)
        val verifyJobRef = java.util.concurrent.atomic.AtomicReference<Job?>(null)

        resolveSourcesBatchBySummaries(remaining.take(80)).forEach {
            prefetchedRules[it.bookSourceUrl] = it
        }

        fun buildSnapshot(isComplete: Boolean): VerifiedSourceMatchSnapshot {
            val ordered = candidateMap.values
                .filterNot { isComplete && it.status == VerifiedSourceStatus.VERIFYING }
                .sortedWith(
                    compareBy<VerifiedSourceCandidate>(
                        {
                            when (it.status) {
                                VerifiedSourceStatus.VERIFIED -> 0
                                VerifiedSourceStatus.VERIFYING -> 1
                                VerifiedSourceStatus.FAILED -> 2
                            }
                        },
                        { -it.matchScore },
                        { if (it.elapsedMs > 0L) it.elapsedMs else Long.MAX_VALUE }
                    )
                )
            val scannedNow = scanned.get().coerceAtMost(total)
            val nextOff = (startOffset + cursor.get()).coerceAtMost(total)
            val paused = quotaReached.get() && nextOff < total
            return VerifiedSourceMatchSnapshot(
                candidates = ordered,
                scannedSources = scannedNow,
                totalSources = total,
                verifiedCount = greenCount.get(),
                pausedByQuota = paused,
                nextResumeOffset = nextOff,
                hasMoreSources = nextOff < total,
                isComplete = isComplete
            )
        }

        val emitterJob = launch {
            var lastEmit = 0L
            for (u in updateSignal) {
                val now = System.currentTimeMillis()
                if (now - lastEmit >= 120L) {
                    lastEmit = now
                    trySend(buildSnapshot(isComplete = false))
                }
            }
        }

        val verifyWorkersJob = launch(Dispatchers.IO) {
            coroutineScope {
                repeat(VERIFY_CONCURRENCY) {
                    launch(Dispatchers.IO) {
                        for ((source, item, score) in verifyChannel) {
                            if (quotaReached.get() || greenCount.get() >= targetGreenCount) {
                                quotaReached.set(true)
                                break
                            }
                            val key = "${item.sourceUrl}::${item.bookUrl}"
                            val t0 = System.currentTimeMillis()
                            val verified = withTimeoutOrNull(VERIFY_SOURCE_TIMEOUT_MS) {
                                runCatching {
                                    val jsBridge = buildJsBridge(source)
                                    // 极速验货：目录仅抓第 1 页（多页目录标记 tocIncomplete，点击进入详情后再静默补全，兼顾秒出与完整目录）
                                    val detail = getBookDetailInternal(
                                        book = item,
                                        source = source,
                                        sessionJsBridge = jsBridge,
                                        maxTocPages = 1,
                                        httpClient = verifyClient
                                    )
                                    val realChapters = detail.chapters.filterNot { it.isVolume }
                                    if (realChapters.isEmpty()) {
                                        throw IllegalStateException(detail.diagnosticReason ?: "目录为空（0章）")
                                    }
                                    val firstCh = realChapters.first()
                                    val sampleInfo: String
                                    if (target.mediaType == 2) {
                                        val imgs = fetchComicChapterPagesInternal(
                                            source = source,
                                            chapter = firstCh,
                                            jsBridge = jsBridge,
                                            maxPages = 1,
                                            httpClient = verifyClient
                                        )
                                        if (imgs.isEmpty()) throw IllegalStateException("首话未提取到漫画图片")
                                        sampleInfo = "首话实测 ${imgs.size} 张图"
                                    } else {
                                        val chRes = fetchChapterLiveResult(
                                            source = source,
                                            chapter = firstCh,
                                            jsBridge = jsBridge,
                                            maxPages = 1,
                                            httpClient = verifyClient
                                        )
                                        val body = chRes.text
                                        val quality = ChapterQualityChecker.evaluate(firstCh.title, body)
                                        if (body.length < 80 || !quality.isHealthy) {
                                            throw IllegalStateException("首章正文异常或疑似防盗占位")
                                        }
                                        // 冲突防护：仅当首章无分页续页时才写入阅读正文缓存，避免半章缓存污染阅读页
                                        if (!chRes.hasMorePages) {
                                            val bookId = computeOnlineBookId(detail.item)
                                            memoryChapterCache["$bookId:${firstCh.index}:${firstCh.url}"] = body
                                        }
                                        sampleInfo = "首章实测 ${body.length} 字可正常阅读"
                                    }
                                    // 沿用大厂榜单干净作者、高清封面与简介（方案 A），避免野源错抓导航栏污染作者字段
                                    val enrichedItem = detail.item.copy(
                                        author = target.author.takeIf { it.isNotBlank() } ?: detail.item.author,
                                        coverUrl = target.coverUrl?.takeIf { it.startsWith("http") } ?: detail.item.coverUrl,
                                        intro = target.intro?.takeIf { it.isNotBlank() } ?: detail.item.intro
                                    )
                                    val enrichedDetail = detail.copy(item = enrichedItem)
                                    val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                                    VerifiedSourceCandidate(
                                        item = enrichedItem,
                                        matchReason = score.reason,
                                        matchScore = score.totalScore,
                                        status = VerifiedSourceStatus.VERIFIED,
                                        chapterCount = realChapters.size,
                                        elapsedMs = elapsed,
                                        previewSample = sampleInfo,
                                        prefetchedDetail = enrichedDetail
                                    )
                                }
                            }
                            val resultCandidate = verified?.getOrNull() ?: VerifiedSourceCandidate(
                                item = item,
                                matchReason = score.reason,
                                matchScore = score.totalScore,
                                status = VerifiedSourceStatus.FAILED,
                                elapsedMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                                failReason = verified?.exceptionOrNull()?.message ?: "验货超时"
                            )
                            candidateMap[key] = resultCandidate
                            if (resultCandidate.status == VerifiedSourceStatus.VERIFIED) {
                                goldSourceUrls[source.bookSourceUrl] = System.currentTimeMillis()
                                sessionNetworkFails.remove(source.bookSourceUrl)
                                pendingHealth[source.bookSourceUrl] = (pendingHealth[source.bookSourceUrl] ?: 0) + 5
                                val nowGreen = greenCount.incrementAndGet()
                                updateSignal.trySend(Unit)
                                if (nowGreen >= targetGreenCount && quotaReached.compareAndSet(false, true)) {
                                    // 凑够绿源即刻硬刹：立即取消剩余在途搜索与验货 HTTP 请求，零空转省电省流量
                                    searchJobRef.get()?.cancel()
                                    verifyChannel.close()
                                    verifyJobRef.get()?.cancel()
                                    break
                                }
                            } else {
                                pendingHealth[source.bookSourceUrl] = (pendingHealth[source.bookSourceUrl] ?: 0) - 2
                                updateSignal.trySend(Unit)
                            }
                        }
                    }
                }
            }
        }
        verifyJobRef.set(verifyWorkersJob)

        val searchProducerJob = launch(Dispatchers.IO) {
            val prefetchJob = if (remaining.size > 80) {
                launch(Dispatchers.IO) {
                    remaining.drop(80).chunked(60).forEach { chunk ->
                        if (quotaReached.get()) return@forEach
                        resolveSourcesBatchBySummaries(chunk).forEach {
                            prefetchedRules[it.bookSourceUrl] = it
                        }
                    }
                }
            } else null
            try {
                coroutineScope {
                    repeat(SEARCH_CONCURRENCY.coerceAtMost(remaining.size)) {
                        launch(Dispatchers.IO) {
                            while (!quotaReached.get()) {
                                val idx = cursor.getAndIncrement()
                                if (idx >= remaining.size) break
                                val summary = remaining[idx]
                                if (isSessionCircuitOpen(summary.bookSourceUrl)) {
                                    val done = scanned.incrementAndGet()
                                    if (done % 8 == 0) updateSignal.trySend(Unit)
                                    continue
                                }
                                val source = prefetchedRules.remove(summary.bookSourceUrl)
                                    ?: resolveSource(summary.bookSourceUrl)
                                if (source != null) {
                                    val t0 = System.currentTimeMillis()
                                    val hitRes = withTimeoutOrNull(SINGLE_SOURCE_TIMEOUT_MS) {
                                        runCatching {
                                            searchSingleSource(
                                                source = source,
                                                keyword = searchKw,
                                                page = 1,
                                                httpClient = searchClient,
                                                maxBodyBytes = SEARCH_MAX_BODY_BYTES,
                                                titleFilter = { name -> BookMatchScorer.isLooseTitleCandidate(target.title, name) }
                                            )
                                        }
                                    }
                                    val hits = hitRes?.getOrNull()
                                    if (!hits.isNullOrEmpty()) {
                                        sessionNetworkFails.remove(source.bookSourceUrl)
                                        pendingTimes[source.bookSourceUrl] = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                                        pendingHealth[source.bookSourceUrl] = (pendingHealth[source.bookSourceUrl] ?: 0) + 1
                                        val bestMatch = hits
                                            .map { it to BookMatchScorer.score(target.title, target.author, target.intro, it) }
                                            .filter { it.second.accepted }
                                            .maxByOrNull { it.second.totalScore }
                                        if (bestMatch != null && !quotaReached.get()) {
                                            val (matchedItem, score) = bestMatch
                                            val key = "${matchedItem.sourceUrl}::${matchedItem.bookUrl}"
                                            if (!candidateMap.containsKey(key)) {
                                                candidateMap[key] = VerifiedSourceCandidate(
                                                    item = matchedItem,
                                                    matchReason = score.reason,
                                                    matchScore = score.totalScore,
                                                    status = VerifiedSourceStatus.VERIFYING
                                                )
                                                verifyChannel.trySend(Triple(source, matchedItem, score))
                                                updateSignal.trySend(Unit)
                                            }
                                        }
                                    } else if (hitRes == null || hitRes.isFailure) {
                                        pendingTimes[source.bookSourceUrl] = FAILED_RESPOND_TIME_MS
                                        pendingHealth[source.bookSourceUrl] = (pendingHealth[source.bookSourceUrl] ?: 0) - 2
                                        recordSessionNetworkFail(source.bookSourceUrl)
                                    } else {
                                        sessionNetworkFails.remove(source.bookSourceUrl)
                                    }
                                    flushRespondTimes(pendingTimes)
                                    flushHealthScores(pendingHealth)
                                }
                                val done = scanned.incrementAndGet()
                                if (done % 4 == 0) updateSignal.trySend(Unit)
                            }
                        }
                    }
                }
            } finally {
                prefetchJob?.cancel()
                flushRespondTimes(pendingTimes, force = true)
                flushHealthScores(pendingHealth, force = true)
                verifyChannel.close()
            }
        }
        searchJobRef.set(searchProducerJob)

        searchProducerJob.join()
        verifyWorkersJob.join()
        updateSignal.close()
        emitterJob.join()
        val finalSnapshot = buildSnapshot(isComplete = true)
        if (finalSnapshot.verifiedCount > 0) {
            synchronized(verifiedMatchCacheLock) {
                verifiedMatchCache[matchCacheKey] = System.currentTimeMillis() to finalSnapshot
            }
        }
        trySend(finalSnapshot)
    }

    /**
     * 并发检索同书其他可用备选书源（供阅读页小说/漫画一键换源使用）。
     */
    fun searchAlternativeSourcesForBook(
        title: String,
        author: String,
        mediaType: Int
    ): Flow<List<OnlineBookItem>> = channelFlow {
        val cleanTitle = title.trim()
        val normTitle = cleanTitle.lowercase()
        val normAuthor = author.trim().lowercase()
        val collected = mutableListOf<OnlineBookItem>()
        searchBooksStreaming(
            keyword = cleanTitle,
            bookSourceType = mediaType,
            exactMatchOnly = false
        ).collect { snap ->
            val flattened = mutableListOf<OnlineBookItem>()
            for (primary in snap.books) {
                val matchTitle = primary.name.trim().lowercase()
                val titleOk = matchTitle == normTitle || matchTitle.contains(normTitle) || normTitle.contains(matchTitle)
                if (!titleOk) continue
                val authorOk = normAuthor.isBlank() || primary.author.isBlank() ||
                    primary.author.trim().lowercase().contains(normAuthor) ||
                    normAuthor.contains(primary.author.trim().lowercase())
                if (!authorOk) continue
                flattened.add(primary.copy(alternateSources = emptyList()))
                flattened.addAll(primary.alternateSources)
            }
            val distinct = flattened.distinctBy { it.sourceUrl to it.bookUrl }
            if (distinct.size != collected.size) {
                collected.clear()
                collected.addAll(distinct)
                trySend(collected.toList())
            }
        }
    }

    /**
     * 主流标准频道并发拉取：按源响应速度排序取不同书源并发（首轮 4 个，若全空自动回退再试 4 个）。
     */
    suspend fun fetchStandardChannelBooks(
        channel: StandardExploreChannel,
        page: Int = 1
    ): List<OnlineBookItem> = withContext(Dispatchers.IO) {
        val allCats = channel.categories.distinctBy { it.sourceUrl }
        if (allCats.isEmpty()) return@withContext emptyList()
        val sourceSpeedMap = bookSourceDao.getAllSummaries().associateBy({ it.bookSourceUrl }, { it.respondTime })
        val sortedCats = allCats.sortedBy { cat ->
            val rt = sourceSpeedMap[cat.sourceUrl] ?: 180_000L
            when {
                rt in 1L..20_000L -> rt
                rt < 900_000L -> 100_000L + rt
                else -> 999_999L
            }
        }

        suspend fun fetchBatch(batch: List<ExploreCategory>): List<OnlineBookItem> {
            val buckets = mutableListOf<List<OnlineBookItem>>()
            coroutineScope {
                val jobs = batch.map { cat ->
                    async(Dispatchers.IO) {
                        withTimeoutOrNull(EXPLORE_TIMEOUT_MS) {
                            runCatching {
                                val src = resolveSource(cat.sourceUrl) ?: return@runCatching emptyList()
                                fetchExploreBooksInternal(src, cat.urlTemplate, page).take(14)
                            }.getOrDefault(emptyList())
                        }.orEmpty()
                    }
                }
                jobs.forEach { deferred ->
                    val list = deferred.await()
                    if (list.isNotEmpty()) buckets.add(list)
                }
            }
            return interleaveAndDedup(buckets)
        }

        val firstWave = sortedCats.take(4)
        val firstResult = fetchBatch(firstWave)
        if (firstResult.isNotEmpty()) return@withContext firstResult

        val secondWave = sortedCats.drop(4).take(4)
        if (secondWave.isNotEmpty()) fetchBatch(secondWave) else emptyList()
    }

    override suspend fun searchBooks(
        keyword: String,
        sourceUrls: List<String>?,
        page: Int
    ): List<OnlineBookItem> = withContext(Dispatchers.IO) {
        var latest: List<OnlineBookItem> = emptyList()
        searchBooksStreaming(keyword, sourceUrls, page).collect { snapshot ->
            latest = snapshot.books
        }
        latest
    }

    /**
     * Streams curated recommendations by probing candidate novel sources concurrently,
     * keeping only verified-working sources and emitting both books and their live categories.
     */
    fun loadCuratedExploreFeed(
        page: Int = 1,
        maxSources: Int = 8,
        bookSourceType: Int = 0
    ): Flow<ExploreFeedResult> = channelFlow {
        // 先用轻量摘要排序并截断，非 WebView 源优先，杜绝对 4,000+ 源启动前全量跑 Rhino JS
        val summaryCandidates = bookSourceDao.getEnabledSummariesByType(bookSourceType)
            .filter { it.enabledExplore }
            .sortedWith(
                compareBy(
                    { if (it.requiresWebViewFlag != 0) 1 else 0 },
                    { src ->
                        when {
                            src.respondTime in 1L..20_000L -> 0
                            src.respondTime < 900_000L -> 1
                            else -> 2
                        }
                    },
                    { src -> if (src.respondTime in 1L..20_000L) src.respondTime else 0L },
                    { -it.weight },
                    { it.customOrder }
                )
            )
            .take(MAX_EXPLORE_PROBE_SOURCES * 2)
        if (summaryCandidates.isEmpty()) {
            trySend(ExploreFeedResult(emptyList(), emptyList(), emptyList()))
            return@channelFlow
        }

        val loadedRules = resolveSourcesBatch(summaryCandidates.map { it.bookSourceUrl })
        val ruleByUrl = loadedRules.associateBy { it.bookSourceUrl }
        val orderedCandidates = summaryCandidates
            .mapNotNull { ruleByUrl[it.bookSourceUrl] }
            .filter { src ->
                !src.exploreUrl.isNullOrBlank() &&
                    (src.ruleExplore?.bookList?.isNotBlank() == true || src.ruleSearch?.bookList?.isNotBlank() == true)
            }
            .sortedWith(
                compareBy<BookSourceRule>(
                    { src ->
                        when {
                            src.respondTime in 1L..20_000L -> 0
                            src.respondTime < 900_000L -> 1
                            else -> 2
                        }
                    },
                    { src -> if (src.respondTime in 1L..20_000L) src.respondTime else 0L },
                    { src -> if (src.loginUrl.isNullOrBlank()) 0 else 1 },
                    { src ->
                        val listRule = src.ruleExplore?.bookList?.takeIf { it.isNotBlank() } ?: src.ruleSearch?.bookList.orEmpty()
                        if (listRule.contains("<js>") || listRule.contains("@js:")) 1 else 0
                    },
                    { -it.weight },
                    { it.customOrder }
                )
            )
            .take(MAX_EXPLORE_PROBE_SOURCES)

        val ordered = orderedCandidates.mapNotNull { src ->
            val cats = parseExploreCategories(src, jsBridgeFactory = { buildJsBridge(src) })
            if (cats.isEmpty()) null else src to cats
        }
        if (ordered.isEmpty()) {
            trySend(ExploreFeedResult(emptyList(), emptyList(), emptyList()))
            return@channelFlow
        }

        // 解除分类截断：先聚合全部候选源分类（单源最多 50 条，总池最多 400 条），让一级/二级菜单瞬时显现
        val allPooledCategories = ordered
            .flatMap { (_, cats) -> cats.take(MAX_CATEGORIES_PER_SOURCE) }
            .distinctBy { it.sourceUrl to it.urlTemplate }
            .take(MAX_TOTAL_EXPLORE_CATEGORIES)
        trySend(ExploreFeedResult(emptyList(), allPooledCategories, emptyList()))

        val workerCount = EXPLORE_PROBE_CONCURRENCY.coerceAtMost(ordered.size)
        val cursor = AtomicInteger(0)
        val workingCount = AtomicInteger(0)
        val pendingTimes = ConcurrentHashMap<String, Long>()
        val ch = Channel<Triple<BookSourceRule, List<ExploreCategory>, List<OnlineBookItem>>>(Channel.UNLIMITED)

        val loader = launch(Dispatchers.IO) {
            try {
                coroutineScope {
                    repeat(workerCount) {
                        launch(Dispatchers.IO) {
                            while (workingCount.get() < maxSources) {
                                val idx = cursor.getAndIncrement()
                                if (idx >= ordered.size) break
                                val (src, cats) = ordered[idx]
                                val bestCat = pickBestRankCategory(cats)
                                val t0 = System.currentTimeMillis()
                                val list = withTimeoutOrNull(EXPLORE_TIMEOUT_MS) {
                                    runCatching { fetchExploreBooksInternal(src, bestCat.urlTemplate, page).take(12) }.getOrNull()
                                }
                                if (!list.isNullOrEmpty()) {
                                    val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                                    pendingTimes[src.bookSourceUrl] = elapsed
                                    workingCount.incrementAndGet()
                                    ch.trySend(Triple(src, cats.take(MAX_CATEGORIES_PER_SOURCE), list))
                                } else {
                                    pendingTimes[src.bookSourceUrl] = FAILED_RESPOND_TIME_MS
                                }
                                flushRespondTimes(pendingTimes)
                            }
                        }
                    }
                }
            } finally {
                flushRespondTimes(pendingTimes, force = true)
                ch.close()
            }
        }

        val perSourceBuckets = mutableListOf<List<OnlineBookItem>>()
        val verifiedCategories = mutableListOf<ExploreCategory>()
        val verifiedSourceNames = mutableListOf<String>()
        var emittedAny = false

        for ((src, cats, batch) in ch) {
            perSourceBuckets.add(batch)
            verifiedCategories.addAll(cats)
            if (src.bookSourceName !in verifiedSourceNames) {
                verifiedSourceNames.add(src.bookSourceName)
            }
            // 将已探活高速源的分类排在前面，其余候选池分类保留供二级菜单完整展示
            val mergedCats = (verifiedCategories + allPooledCategories)
                .distinctBy { it.sourceUrl to it.urlTemplate }
                .take(MAX_TOTAL_EXPLORE_CATEGORIES)
            val interleaved = interleaveAndDedup(perSourceBuckets)
            emittedAny = true
            trySend(ExploreFeedResult(interleaved, mergedCats, verifiedSourceNames.toList()))
        }
        loader.join()

        if (!emittedAny) {
            trySend(ExploreFeedResult(emptyList(), allPooledCategories, emptyList()))
        }
    }

    suspend fun fetchExploreBooks(
        category: ExploreCategory,
        page: Int = 1
    ): List<OnlineBookItem> = withContext(Dispatchers.IO) {
        val source = resolveSource(category.sourceUrl) ?: return@withContext emptyList()
        withTimeoutOrNull(EXPLORE_TIMEOUT_MS) {
            runCatching { fetchExploreBooksInternal(source, category.urlTemplate, page) }.getOrDefault(emptyList())
        } ?: emptyList()
    }

    override suspend fun getBookDetail(book: OnlineBookItem): Result<OnlineBookDetail> =
        withContext(Dispatchers.IO) {
            runCatching {
                val source = resolveSource(book.sourceUrl)
                    ?: throw IllegalStateException("未找到对应书源：${book.sourceName}")
                val sessionJsBridge = buildJsBridge(source)
                getBookDetailInternal(book, source, sessionJsBridge)
            }
        }

    private suspend fun getBookDetailInternal(
        book: OnlineBookItem,
        source: BookSourceRule,
        sessionJsBridge: RhinoJsBridge,
        maxTocPages: Int = MAX_TOC_PAGES,
        httpClient: OkHttpClient = sourceClient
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
        val infoHtml = fetchTextSuspend(book.bookUrl, source, httpClient = httpClient)
            ?: throw IllegalStateException("获取书籍详情页失败")

        val infoRule = source.ruleBookInfo
        val infoAnalyzer = RuleAnalyzer(
            content = infoHtml,
            baseUrl = book.bookUrl,
            source = source,
            jsBridge = sessionJsBridge,
            httpFetcher = { url -> fetchText(url, source).orEmpty() },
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
            httpFetcher = { url -> fetchText(url, source).orEmpty() },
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
            extractInlineUrlHeaders(rawCover, source.bookSourceUrl).first.ifBlank { null }
        }

        val rawIntro = scopedAnalyzer.getString(infoRule?.intro).ifBlank { book.intro.orEmpty() }
        val cleanIntro = cleanIntroText(rawIntro).ifBlank { null }
        val rawTocUrl = scopedAnalyzer.getString(infoRule?.tocUrl, isUrl = true)
            .ifBlank { book.tocUrl ?: book.bookUrl }

        val updatedItem = book.copy(
            name = scopedAnalyzer.getString(infoRule?.name).ifBlank { book.name },
            author = cleanAuthor(scopedAnalyzer.getString(infoRule?.author)).ifBlank { book.author },
            intro = cleanIntro,
            kind = cleanIntroText(scopedAnalyzer.getString(infoRule?.kind)).ifBlank { book.kind.orEmpty() }.ifBlank { null },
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
        val (tocDisplayUrl, _) = extractInlineUrlHeaders(rawTocUrl, source.bookSourceUrl)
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
            val heuristic = extractHeuristicTocChapters(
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

    override suspend fun getChapterContent(
        book: OnlineBookItem,
        chapter: OnlineChapterItem
    ): Result<String> = withContext(Dispatchers.IO) {
        val bookId = computeOnlineBookId(book)
        val memKey = "$bookId:${chapter.index}:${chapter.url}"

        memoryChapterCache[memKey]?.let { cached ->
            if (cached.isNotBlank()) return@withContext Result.success(cached)
        }

        val dbCached = runCatching { chapterCacheDao.getChapter(bookId, chapter.index) }.getOrNull()
        if (dbCached != null && dbCached.plainText.isNotBlank()) {
            memoryChapterCache[memKey] = dbCached.plainText
            return@withContext Result.success(dbCached.plainText)
        }

        runCatching {
            val source = resolveSource(book.sourceUrl)
                ?: throw IllegalStateException("未找到对应书源：${book.sourceName}")
            val finalContent = fetchChapterLive(source, chapter)
            memoryChapterCache[memKey] = finalContent
            persistChapterCacheIfBookExists(bookId, chapter, finalContent)
            finalContent
        }
    }

    /**
     * High-throughput EPUB downloader:
     * - Resolves BookSourceRule once (instead of per-chapter SQLite query).
     * - Runs 10 cancellable concurrent async HTTP calls with 1 transient retry.
     * - Skips per-chapter Room ChapterCache JSON writes (final artifact is local EPUB).
     */
    data class OfflineCacheBatchResult(
        val newlySaved: Int,
        val skippedExisting: Int,
        val failedChapters: List<OnlineChapterItem>,
        val totalCachedInDb: Int
    ) {
        val effectiveAvailable: Int get() = newlySaved + skippedExisting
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
    ): Result<OfflineCacheBatchResult> = withContext(Dispatchers.IO) {
        runCatching {
            val source = resolveSource(book.sourceUrl)
                ?: throw IllegalStateException("未找到对应书源：${book.sourceName}")
            val realChapters = chapters.filterNot { it.isVolume }
            val total = realChapters.size
            val semaphore = Semaphore(DOWNLOAD_CONCURRENCY)
            val completed = AtomicInteger(0)
            val newlySaved = AtomicInteger(0)
            val skippedExisting = AtomicInteger(0)
            val failedList = java.util.Collections.synchronizedList(mutableListOf<OnlineChapterItem>())

            coroutineScope {
                realChapters.map { ch ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val existing = if (forceOverwrite) null else chapterCacheDao.getChapter(bookId, ch.index)
                            if (existing != null && existing.plainText.length >= 60) {
                                skippedExisting.incrementAndGet()
                            } else {
                                val text = fetchChapterWithRetry(source, ch)
                                if (text.isNotBlank()) {
                                    memoryChapterCache["$bookId:${ch.index}:${ch.url}"] = text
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
            val totalInDb = runCatching { chapterCacheDao.countForBook(bookId) }.getOrDefault(newlySaved.get() + skippedExisting.get())
            OfflineCacheBatchResult(
                newlySaved = newlySaved.get(),
                skippedExisting = skippedExisting.get(),
                failedChapters = failedList.sortedBy { it.index },
                totalCachedInDb = totalInDb
            )
        }
    }

    override suspend fun downloadBookAsEpub(
        book: OnlineBookItem,
        selectedChapters: List<OnlineChapterItem>?,
        onProgress: (current: Int, total: Int, title: String) -> Unit
    ): Result<ParsedBook> = withContext(Dispatchers.IO) {
        runCatching {
            val source = resolveSource(book.sourceUrl)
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

            val bookId = computeOnlineBookId(book)
            val total = chaptersToFetch.size
            val semaphore = Semaphore(DOWNLOAD_CONCURRENCY)
            val completedCounter = AtomicInteger(0)

            val fetchedPairs = coroutineScope {
                chaptersToFetch.mapIndexed { orderIdx, chapter ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val memKey = "$bookId:${chapter.index}:${chapter.url}"
                            val text = memoryChapterCache[memKey]?.takeIf { it.isNotBlank() }
                                ?: fetchChapterWithRetry(source, chapter)
                            if (text.isNotBlank()) {
                                memoryChapterCache[memKey] = text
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
                runCatching { fetchBytesSuspend(coverUrl, source) }.getOrNull()
            }

            epubPackager.packageOnlineBook(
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
            val source = resolveSource(sourceUrl)
                ?: throw IllegalStateException("未找到对应漫画书源")
            val jsBridge = buildJsBridge(source)
            fetchComicChapterPagesInternal(
                source = source,
                chapter = OnlineChapterItem(index = 0, title = "", url = chapterUrl),
                jsBridge = jsBridge
            )
        }
    }

    private suspend fun fetchComicChapterPagesInternal(
        source: BookSourceRule,
        chapter: OnlineChapterItem,
        jsBridge: RhinoJsBridge,
        maxPages: Int = 50,
        httpClient: OkHttpClient = sourceClient
    ): List<ComicPageImage> {
        val contentRule = source.ruleContent
            ?: throw IllegalStateException("漫画书源缺少正文图片规则")

        val baseHeaders = buildMap {
            put("User-Agent", DEFAULT_USER_AGENT)
            put("Referer", source.bookSourceUrl.substringBefore('#').trimEnd('/') + "/")
            parseHeaderMap(source.header).forEach { (k, v) -> put(k, v) }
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
            val pageHtml = fetchTextSuspend(nextUrl, source, httpClient = httpClient) ?: break
            val (cleanPageBase, pageInlineHeaders) = extractInlineUrlHeaders(nextUrl, source.bookSourceUrl)
            val analyzer = RuleAnalyzer(
                content = pageHtml,
                baseUrl = cleanPageBase.ifBlank { nextUrl },
                source = source,
                jsBridge = jsBridge,
                httpFetcher = { url -> fetchText(url, source).orEmpty() },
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
            val (cleanUrl, inlineHeaders) = extractInlineUrlHeaders(rawUrl, source.bookSourceUrl)
            val mergedHeaders = if (inlineHeaders.isEmpty()) baseHeaders else (baseHeaders + inlineHeaders)
            ComicPageImage(
                index = idx,
                uriOrUrl = cleanUrl,
                headers = mergedHeaders
            )
        }
    }

    /**
     * 离线缓存指定在线漫画话的全部图片（使用 callTimeout=0 的克隆客户端）。
     */
    suspend fun cacheComicChapterImages(
        bookDir: File,
        chapterIndex: Int,
        pages: List<ComicPageImage>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val cacheDir = File(bookDir, "comic_cache/ch_$chapterIndex").apply { mkdirs() }
            val dlClient = sourceClient.newBuilder()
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
                val ext = page.uriOrUrl.substringBefore('?').substringAfterLast('.', "jpg")
                    .lowercase().takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif") } ?: "jpg"
                val target = File(cacheDir, "p_$idx.$ext")
                if (!target.isFile || target.length() < 128L) {
                    val req = Request.Builder().url(page.uriOrUrl).apply {
                        page.headers.forEach { (k, v) -> header(k, v) }
                    }.get().build()
                    runCatching {
                        dlClient.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) {
                                target.writeBytes(resp.body.bytes())
                            }
                        }
                    }
                }
                if (target.isFile && target.length() >= 128L) okCount++
                onProgress(idx + 1, pages.size)
            }
            okCount
        }
    }

    private suspend fun fetchChapterWithRetry(source: BookSourceRule, chapter: OnlineChapterItem): String {
        val first = withTimeoutOrNull(CHAPTER_TIMEOUT_MS) {
            runCatching { fetchChapterLive(source, chapter) }.getOrNull()
        }
        if (!first.isNullOrBlank()) return first
        delay(380L)
        return withTimeoutOrNull(CHAPTER_TIMEOUT_MS) {
            runCatching { fetchChapterLive(source, chapter) }.getOrNull()
        }.orEmpty()
    }

    private data class ChapterLiveResult(
        val text: String,
        val hasMorePages: Boolean = false
    )

    private suspend fun fetchChapterLive(
        source: BookSourceRule,
        chapter: OnlineChapterItem,
        jsBridge: RhinoJsBridge = buildJsBridge(source),
        maxPages: Int = MAX_CHAPTER_PAGES,
        httpClient: OkHttpClient = sourceClient
    ): String = fetchChapterLiveResult(source, chapter, jsBridge, maxPages, httpClient).text

    private suspend fun fetchChapterLiveResult(
        source: BookSourceRule,
        chapter: OnlineChapterItem,
        jsBridge: RhinoJsBridge = buildJsBridge(source),
        maxPages: Int = MAX_CHAPTER_PAGES,
        httpClient: OkHttpClient = sourceClient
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
            val pageHtml = fetchTextSuspend(nextUrl, source, httpClient = httpClient) ?: break
            val (cleanBase, _) = extractInlineUrlHeaders(nextUrl, source.bookSourceUrl)
            lastPageHtml = pageHtml
            lastPageBaseUrl = cleanBase.ifBlank { nextUrl }
            val analyzer = RuleAnalyzer(
                content = pageHtml,
                baseUrl = lastPageBaseUrl,
                source = source,
                jsBridge = jsBridge,
                httpFetcher = { url -> fetchText(url, source).orEmpty() },
                chapter = chapterBridge
            )
            val rawChunk = analyzer.getString(contentRule.content)
            val cleaned = normalizeChapterText(rawChunk, contentRule.replaceRegex)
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
            val densityExtracted = normalizeChapterText(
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

    private suspend fun searchSingleSource(
        source: BookSourceRule,
        keyword: String,
        page: Int,
        jsBridge: RhinoJsBridge = buildJsBridge(source),
        httpClient: OkHttpClient = sourceClient,
        maxBodyBytes: Int = 0,
        titleFilter: ((String) -> Boolean)? = null
    ): List<OnlineBookItem> {
        val searchUrlTemplate = source.searchUrl?.trim().orEmpty()
        val searchRule = source.ruleSearch ?: return emptyList()
        if (searchUrlTemplate.isEmpty() || searchRule.bookList.isNullOrBlank()) return emptyList()

        val resolvedTemplate = resolveDynamicUrlTemplate(searchUrlTemplate, keyword, page, source, jsBridge)
            ?: return emptyList()
        val response = executeTemplatedRequestSuspend(
            template = resolvedTemplate,
            keyword = keyword,
            page = page,
            source = source,
            httpClient = httpClient,
            maxBodyBytes = maxBodyBytes
        ) ?: return emptyList()

        return parseBookListFromResponse(
            body = response.body,
            finalUrl = response.finalUrl,
            source = source,
            listRule = searchRule.bookList,
            nameRule = searchRule.name,
            authorRule = searchRule.author,
            kindRule = searchRule.kind,
            lastChapterRule = searchRule.lastChapter,
            introRule = searchRule.intro,
            bookUrlRule = searchRule.bookUrl,
            coverUrlRule = searchRule.coverUrl,
            wordCountRule = searchRule.wordCount,
            jsBridge = jsBridge,
            titleFilter = titleFilter
        )
    }

    private suspend fun fetchExploreBooksInternal(
        source: BookSourceRule,
        urlTemplate: String,
        page: Int,
        jsBridge: RhinoJsBridge = buildJsBridge(source)
    ): List<OnlineBookItem> {
        val exRule = source.ruleExplore
        val sRule = source.ruleSearch
        val listRule = exRule?.bookList?.takeIf { it.isNotBlank() } ?: sRule?.bookList ?: return emptyList()

        val resolvedTemplate = resolveDynamicUrlTemplate(urlTemplate, "", page, source, jsBridge)
            ?: return emptyList()
        val response = executeTemplatedRequestSuspend(resolvedTemplate, keyword = "", page = page, source = source)
            ?: return emptyList()

        return parseBookListFromResponse(
            body = response.body,
            finalUrl = response.finalUrl,
            source = source,
            listRule = listRule,
            nameRule = exRule?.name?.takeIf { it.isNotBlank() } ?: sRule?.name,
            authorRule = exRule?.author?.takeIf { it.isNotBlank() } ?: sRule?.author,
            kindRule = exRule?.kind?.takeIf { it.isNotBlank() } ?: sRule?.kind,
            lastChapterRule = exRule?.lastChapter?.takeIf { it.isNotBlank() } ?: sRule?.lastChapter,
            introRule = exRule?.intro?.takeIf { it.isNotBlank() } ?: sRule?.intro,
            bookUrlRule = exRule?.bookUrl?.takeIf { it.isNotBlank() } ?: sRule?.bookUrl,
            coverUrlRule = exRule?.coverUrl?.takeIf { it.isNotBlank() } ?: sRule?.coverUrl,
            wordCountRule = exRule?.wordCount?.takeIf { it.isNotBlank() } ?: sRule?.wordCount,
            jsBridge = jsBridge
        )
    }

    private fun resolveDynamicUrlTemplate(
        template: String,
        keyword: String,
        page: Int,
        source: BookSourceRule,
        jsBridge: RhinoJsBridge
    ): String? {
        var current = template.trim()
        if (current.isEmpty()) return null
        val lower = current.lowercase()
        // 1. 完整 @js: / <js> 动态生成 searchUrl / exploreUrl
        if (lower.startsWith("@js:") || lower.startsWith("<js>")) {
            val analyzer = RuleAnalyzer(
                content = "",
                baseUrl = source.bookSourceUrl,
                source = source,
                jsBridge = jsBridge,
                httpFetcher = { url -> fetchText(url, source).orEmpty() }
            )
            // 先注入 key / page 变量再执行脚本
            val code = if (lower.startsWith("@js:")) {
                current.substring(4)
            } else {
                val endIdx = current.indexOf("</js>", ignoreCase = true)
                if (endIdx > 4) current.substring(4, endIdx) else current.substring(4)
            }
            val evaluated = jsBridge.eval(
                script = code,
                result = "",
                baseUrl = source.bookSourceUrl,
                source = source,
                ruleAnalyzer = analyzer,
                extraVars = mapOf("key" to keyword, "page" to page)
            ).getOrNull()?.toString()?.trim().orEmpty()
            return evaluated.takeIf { it.isNotBlank() }
        }
        // 2. 模板中包含除 {{key}}/{{page}}/{{page-1}} 外的 JS 表达式（如 {{ho}}、{{source.key}}、{{cookie.removeCookie(...)}}）
        if (current.contains("{{") && current.contains("}}")) {
            val hasCustomTemplate = INLINE_TEMPLATE_ANY_RE.findAll(current).any { m ->
                val inner = m.groupValues[1].trim()
                inner != "key" && inner != "page" && inner != "page - 1" && inner != "page-1"
            }
            if (hasCustomTemplate) {
                current = INLINE_TEMPLATE_ANY_RE.replace(current) { m ->
                    val inner = m.groupValues[1].trim()
                    when (inner) {
                        "key", "page", "page - 1", "page-1" -> m.value
                        "baseUrl" -> source.bookSourceUrl
                        else -> {
                            jsBridge.eval(
                                script = inner,
                                result = "",
                                baseUrl = source.bookSourceUrl,
                                source = source,
                                extraVars = mapOf("key" to keyword, "page" to page)
                            ).getOrNull()?.toString()?.trim().orEmpty()
                        }
                    }
                }
            }
        }
        return current.takeIf { it.isNotBlank() }
    }

    private fun parseBookListFromResponse(
        body: String,
        finalUrl: String,
        source: BookSourceRule,
        listRule: String,
        nameRule: String?,
        authorRule: String?,
        kindRule: String?,
        lastChapterRule: String?,
        introRule: String?,
        bookUrlRule: String?,
        coverUrlRule: String?,
        wordCountRule: String?,
        jsBridge: RhinoJsBridge = buildJsBridge(source),
        titleFilter: ((String) -> Boolean)? = null
    ): List<OnlineBookItem> {
        val analyzer = RuleAnalyzer(
            content = body,
            baseUrl = finalUrl,
            source = source,
            jsBridge = jsBridge,
            httpFetcher = { url -> fetchText(url, source).orEmpty() }
        )
        val elements = analyzer.getElements(listRule)
        val out = mutableListOf<OnlineBookItem>()
        for (el in elements) {
            val itemAnalyzer = RuleAnalyzer(
                content = el,
                baseUrl = finalUrl,
                source = source,
                jsBridge = jsBridge,
                httpFetcher = { url -> fetchText(url, source).orEmpty() }
            )
            val name = itemAnalyzer.getString(nameRule)
            if (name.isBlank()) continue
            // 书名初筛短路：定向找书时跳过完全无关结果行，省去其余 7 字段 Jsoup/正则解析开销
            if (titleFilter != null && !titleFilter(name)) continue
            val bookUrl = itemAnalyzer.getString(bookUrlRule, isUrl = true)
            if (bookUrl.isBlank()) continue
            val rawCover = itemAnalyzer.getString(coverUrlRule, isUrl = true)
            out.add(
                OnlineBookItem(
                    sourceUrl = source.bookSourceUrl,
                    sourceName = source.bookSourceName,
                    bookUrl = bookUrl,
                    name = name,
                    author = cleanAuthor(itemAnalyzer.getString(authorRule)),
                    kind = itemAnalyzer.getString(kindRule).ifBlank { null },
                    latestChapter = itemAnalyzer.getString(lastChapterRule).ifBlank { null },
                    intro = cleanIntroText(itemAnalyzer.getString(introRule)).ifBlank { null },
                    coverUrl = extractInlineUrlHeaders(rawCover, source.bookSourceUrl).first.ifBlank { null },
                    wordCount = itemAnalyzer.getString(wordCountRule).ifBlank { null },
                    bookSourceType = source.bookSourceType
                )
            )
        }
        return out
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
        jsBridge: RhinoJsBridge = buildJsBridge(source),
        bookBridge: RhinoJsBridge.JsBookBridge? = null,
        maxPages: Int = MAX_TOC_PAGES,
        httpClient: OkHttpClient = sourceClient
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
                val fetched = fetchTextSuspend(currentUrl, source, httpClient = httpClient) ?: break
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
                httpFetcher = { url -> fetchText(url, source).orEmpty() },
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
                    httpFetcher = { url -> fetchText(url, source).orEmpty() },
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

    private suspend fun resolveSource(sourceUrl: String): BookSourceRule? {
        val entity = bookSourceDao.getByUrl(sourceUrl) ?: run {
            evictRuleCache(sourceUrl)
            return null
        }
        synchronized(ruleCacheLock) {
            val cached = sourceRuleCache[sourceUrl]
            if (cached != null && cached.first == entity.lastUpdateTime) {
                return cached.second.copy(
                    bookSourceName = entity.bookSourceName,
                    bookSourceGroup = entity.bookSourceGroup,
                    bookSourceType = entity.bookSourceType,
                    enabled = entity.enabled,
                    enabledExplore = entity.enabledExplore,
                    customOrder = entity.customOrder,
                    weight = entity.weight,
                    respondTime = entity.respondTime,
                    lastUpdateTime = entity.lastUpdateTime
                )
            }
        }
        val decoded = entity.toRule()
        synchronized(ruleCacheLock) {
            sourceRuleCache[sourceUrl] = entity.lastUpdateTime to decoded
        }
        return decoded
    }

    /**
     * 缓存优先批量解析书源规则：先比对内存 LRU 缓存中的 lastUpdateTime（0ms 零 SQLite I/O），
     * 仅对真正未命中缓存的书源查一次 SQLite，显著降低 600+ 源高频搜书时的磁盘与 JSON 解码耗电。
     */
    private suspend fun resolveSourcesBatchBySummaries(summaries: List<BookSourceSummaryRow>): List<BookSourceRule> {
        if (summaries.isEmpty()) return emptyList()
        val results = ArrayList<BookSourceRule>(summaries.size)
        val missedUrls = ArrayList<String>()
        synchronized(ruleCacheLock) {
            for (s in summaries) {
                val cached = sourceRuleCache[s.bookSourceUrl]
                if (cached != null && cached.first == s.lastUpdateTime) {
                    results.add(
                        cached.second.copy(
                            bookSourceName = s.bookSourceName,
                            bookSourceGroup = s.bookSourceGroup,
                            bookSourceType = s.bookSourceType,
                            enabled = s.enabled,
                            enabledExplore = s.enabledExplore,
                            customOrder = s.customOrder,
                            weight = s.weight,
                            respondTime = s.respondTime,
                            lastUpdateTime = s.lastUpdateTime
                        )
                    )
                } else {
                    missedUrls.add(s.bookSourceUrl)
                }
            }
        }
        if (missedUrls.isNotEmpty()) {
            results.addAll(resolveSourcesBatch(missedUrls))
        }
        return results
    }

    private suspend fun resolveSourcesBatch(sourceUrls: List<String>): List<BookSourceRule> {
        if (sourceUrls.isEmpty()) return emptyList()
        val results = ArrayList<BookSourceRule>(sourceUrls.size)
        sourceUrls.distinct().chunked(SQLITE_IN_CHUNK_SIZE).forEach { chunk ->
            val entities = bookSourceDao.getByUrls(chunk)
            for (entity in entities) {
                val cached = synchronized(ruleCacheLock) { sourceRuleCache[entity.bookSourceUrl] }
                val rule = if (cached != null && cached.first == entity.lastUpdateTime) {
                    cached.second.copy(
                        bookSourceName = entity.bookSourceName,
                        bookSourceGroup = entity.bookSourceGroup,
                        bookSourceType = entity.bookSourceType,
                        enabled = entity.enabled,
                        enabledExplore = entity.enabledExplore,
                        customOrder = entity.customOrder,
                        weight = entity.weight,
                        respondTime = entity.respondTime,
                        lastUpdateTime = entity.lastUpdateTime
                    )
                } else {
                    entity.toRule().also { decoded ->
                        synchronized(ruleCacheLock) {
                            sourceRuleCache[entity.bookSourceUrl] = entity.lastUpdateTime to decoded
                        }
                    }
                }
                results.add(rule)
            }
        }
        return results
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
        val blocksJson = runCatching { json.encodeToString<List<ChapterBlock>>(blocks) }.getOrDefault("[]")
        val entity = ChapterCacheEntity(
            bookId = bookId,
            chapterIndex = chapter.index,
            title = chapter.title,
            blocksJson = blocksJson,
            plainText = plainText,
            charCount = plainText.length
        )
        return runCatching {
            chapterCacheDao.upsert(entity)
            true
        }.getOrDefault(false)
    }

    private fun buildTemplatedRequest(
        template: String,
        keyword: String,
        page: Int,
        source: BookSourceRule?
    ): Pair<Request, String?>? {
        // 剥离异次元 / Legado 2.0 常见后缀：@Header:{Referer:host} 与 @char=gbk
        val (noHeaderTemplate, inlineHeaders) = stripInlineHeaders(template, source?.bookSourceUrl)
        val (cleanTemplate, inlineCharset) = stripInlineCharset(noHeaderTemplate)

        val commaIdx = cleanTemplate.indexOf(",{")
        var rawUrlPart = if (commaIdx > 0) cleanTemplate.substring(0, commaIdx).trim() else cleanTemplate.trim()
        val optionsJson = if (commaIdx > 0) cleanTemplate.substring(commaIdx + 1).trim() else null

        val options = parseUrlOptions(optionsJson)
        val explicitCharset = options?.get("charset")?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotBlank() }
            ?: inlineCharset
        val requestCharset = runCatching { resolveCharset(explicitCharset ?: "UTF-8") }.getOrDefault(StandardCharsets.UTF_8)
        val encodedKey = URLEncoder.encode(keyword, requestCharset.name())

        // 兼容 Legado 2.0 POST 表单写法：https://example.com/search@key=searchKey&page=searchPage
        var legacyPostBody: String? = null
        if (optionsJson == null) {
            val atIdx = rawUrlPart.indexOf('@')
            if (atIdx > 0) {
                val tail = rawUrlPart.substring(atIdx + 1).trim()
                if (tail.contains('=') && !tail.startsWith("js:", true) && !tail.startsWith("http", true)) {
                    rawUrlPart = rawUrlPart.substring(0, atIdx).trim()
                    legacyPostBody = tail
                }
            }
        }

        val resolvedUrl = RuleAnalyzer.resolveUrl(
            applyUrlPlaceholders(rawUrlPart, encodedKey, page),
            source?.bookSourceUrl
        )
        if (resolvedUrl.isBlank() || (!resolvedUrl.startsWith("http://", true) && !resolvedUrl.startsWith("https://", true))) {
            return null
        }

        val method = when {
            legacyPostBody != null -> "POST"
            else -> options?.get("method")?.jsonPrimitive?.content?.uppercase() ?: "GET"
        }
        val bodyTemplate = legacyPostBody ?: options?.get("body")?.jsonPrimitive?.content
        val extraHeaders = parseHeaderMap(options?.get("headers")?.toString()).mapValues { (_, v) ->
            v.replace("{{baseUrl}}", source?.bookSourceUrl.orEmpty())
                .replace("{{source.key}}", source?.bookSourceUrl.orEmpty())
                .replace("{{host}}", source?.bookSourceUrl.orEmpty())
        } + inlineHeaders
        val sourceHeaders = parseHeaderMap(source?.header)

        val requestBuilder = Request.Builder().url(resolvedUrl)
        requestBuilder.header("User-Agent", DEFAULT_USER_AGENT)
        sourceHeaders.forEach { (k, v) -> requestBuilder.header(k, v) }
        extraHeaders.forEach { (k, v) -> requestBuilder.header(k, v) }

        if (method == "POST") {
            val rawBody = bodyTemplate?.let { applyUrlPlaceholders(it, encodedKey, page) }.orEmpty()
            val contentType = extraHeaders["Content-Type"] ?: sourceHeaders["Content-Type"]
            val reqBody = when {
                rawBody.trimStart().startsWith("{") ->
                    rawBody.toRequestBody("application/json; charset=${requestCharset.name()}".toMediaType())
                contentType?.contains("json", ignoreCase = true) == true ->
                    rawBody.toRequestBody(contentType.toMediaType())
                rawBody.contains("=") -> {
                    val form = FormBody.Builder(requestCharset)
                    rawBody.split('&').forEach { pair ->
                        val k = pair.substringBefore('=')
                        val v = pair.substringAfter('=', "")
                        if (k.isNotBlank()) form.addEncoded(k, v)
                    }
                    form.build()
                }
                else -> rawBody.toRequestBody("text/plain; charset=${requestCharset.name()}".toMediaType())
            }
            requestBuilder.post(reqBody)
        } else {
            requestBuilder.get()
        }

        return requestBuilder.build() to explicitCharset
    }

    private suspend fun executeTemplatedRequestSuspend(
        template: String,
        keyword: String,
        page: Int,
        source: BookSourceRule,
        httpClient: OkHttpClient = sourceClient,
        maxBodyBytes: Int = 0
    ): HttpTextResponse? {
        val (request, charsetName) = buildTemplatedRequest(template, keyword, page, source) ?: return null
        return executeTextRequestAsync(request, charsetName, httpClient = httpClient, maxBodyBytes = maxBodyBytes)
    }

    private suspend fun fetchTextSuspend(
        url: String,
        source: BookSourceRule?,
        httpClient: OkHttpClient = sourceClient,
        maxBodyBytes: Int = 0
    ): String? {
        if (url.contains(",{") || url.contains("@Header:", ignoreCase = true) || url.contains("@char=", ignoreCase = true)) {
            val (request, charsetName) = buildTemplatedRequest(url, keyword = "", page = 1, source = source) ?: return null
            return executeTextRequestAsync(request, charsetName, httpClient = httpClient, maxBodyBytes = maxBodyBytes)?.body
        }
        val cleanUrl = RuleAnalyzer.resolveUrl(url, source?.bookSourceUrl)
        if (cleanUrl.isBlank()) return null
        val builder = Request.Builder().url(cleanUrl).get()
        builder.header("User-Agent", DEFAULT_USER_AGENT)
        parseHeaderMap(source?.header).forEach { (k, v) -> builder.header(k, v) }
        return executeTextRequestAsync(builder.build(), null, httpClient = httpClient, maxBodyBytes = maxBodyBytes)?.body
    }

    private suspend fun fetchBytesSuspend(url: String, source: BookSourceRule?): ByteArray? =
        suspendCancellableCoroutine { cont ->
            val (cleanUrl, inlineHeaders) = extractInlineUrlHeaders(url, source?.bookSourceUrl)
            if (cleanUrl.isBlank()) {
                if (cont.isActive) cont.resume(null)
                return@suspendCancellableCoroutine
            }
            val builder = Request.Builder().url(cleanUrl).get()
            builder.header("User-Agent", DEFAULT_USER_AGENT)
            parseHeaderMap(source?.header).forEach { (k, v) -> builder.header(k, v) }
            inlineHeaders.forEach { (k, v) -> builder.header(k, v) }
            val call = sourceClient.newCall(builder.build())
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resume(null)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        if (!resp.isSuccessful) {
                            if (cont.isActive) cont.resume(null)
                            return
                        }
                        val bytes = runCatching { resp.body.bytes() }.getOrNull()
                        if (cont.isActive) cont.resume(bytes)
                    }
                }
            })
        }

    private suspend fun executeTextRequestAsync(
        request: Request,
        explicitCharset: String?,
        httpClient: OkHttpClient = sourceClient,
        maxBodyBytes: Int = 0
    ): HttpTextResponse? = suspendCancellableCoroutine { cont ->
        val call = httpClient.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resume(null)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    if (!resp.isSuccessful) {
                        if (cont.isActive) cont.resume(null)
                        return
                    }
                    val result = runCatching {
                        val bytes = if (maxBodyBytes > 0) {
                            readBoundedBytes(resp.body, maxBodyBytes)
                        } else {
                            resp.body.bytes()
                        }
                        val text = decodeResponseBytes(bytes, resp.header("Content-Type"), explicitCharset)
                        HttpTextResponse(body = text, finalUrl = resp.request.url.toString())
                    }.getOrNull()
                    if (cont.isActive) cont.resume(result)
                }
            }
        })
    }

    // Synchronous fallback only for RuleAnalyzer.httpFetcher callbacks.
    private fun fetchText(url: String, source: BookSourceRule?): String? {
        val requestPair = if (url.contains(",{") || url.contains("@Header:", ignoreCase = true) || url.contains("@char=", ignoreCase = true)) {
            buildTemplatedRequest(url, keyword = "", page = 1, source = source)
        } else {
            val cleanUrl = RuleAnalyzer.resolveUrl(url, source?.bookSourceUrl)
            if (cleanUrl.isBlank()) return null
            val builder = Request.Builder().url(cleanUrl).get()
            builder.header("User-Agent", DEFAULT_USER_AGENT)
            parseHeaderMap(source?.header).forEach { (k, v) -> builder.header(k, v) }
            builder.build() to null
        } ?: return null

        return runCatching {
            sourceClient.newCall(requestPair.first).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                decodeResponseBytes(resp.body.bytes(), resp.header("Content-Type"), requestPair.second)
            }
        }.getOrNull()
    }

    private fun postText(url: String, body: String, headersJson: String?, source: BookSourceRule?): String? {
        val (cleanRaw, inlineHeaders) = extractInlineUrlHeaders(url, source?.bookSourceUrl)
        val cleanUrl = RuleAnalyzer.resolveUrl(cleanRaw, source?.bookSourceUrl)
        if (cleanUrl.isBlank()) return null
        val sourceHeaders = parseHeaderMap(source?.header)
        val extraHeaders = inlineHeaders + parseHeaderMap(headersJson)
        val contentType = extraHeaders["Content-Type"] ?: sourceHeaders["Content-Type"]
            ?: if (body.trimStart().startsWith("{")) "application/json; charset=UTF-8"
            else "application/x-www-form-urlencoded; charset=UTF-8"
        val builder = Request.Builder()
            .url(cleanUrl)
            .header("User-Agent", DEFAULT_USER_AGENT)
            .post(body.toRequestBody(contentType.toMediaType()))
        sourceHeaders.forEach { (k, v) -> builder.header(k, v) }
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }
        return runCatching {
            sourceClient.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                decodeResponseBytes(resp.body.bytes(), resp.header("Content-Type"), null)
            }
        }.getOrNull()
    }

    private fun parseHeaderMap(rawJson: String?): Map<String, String> {
        val obj = parseUrlOptions(rawJson) ?: return emptyMap()
        return runCatching {
            obj.mapValues { (_, v) -> v.jsonPrimitive.content }
        }.getOrDefault(emptyMap())
    }

    private fun normalizeChapterText(raw: String, replaceRegex: String?): String {
        if (raw.isBlank()) return ""
        // 使用结构化 HTML 提取（严禁直接 Jsoup.parse().text() 吞掉所有换行符）
        var text = com.luminaread.app.core.reader.TextPurifierAndFormatter.extractStructuredTextFromHtml(raw)
        if (!replaceRegex.isNullOrBlank()) {
            replaceRegex.lines().forEach { rule ->
                val cleanRule = rule.trim()
                if (cleanRule.startsWith("##")) {
                    val parts = cleanRule.removePrefix("##").split("##")
                    val pattern = parts.getOrNull(0).orEmpty()
                    val replacement = parts.getOrNull(1).orEmpty()
                    if (pattern.isNotEmpty()) {
                        runCatching {
                            text = text.replace(Regex(pattern, setOf(RegexOption.MULTILINE)), replacement)
                        }
                    }
                }
            }
        }
        return text.lines()
            .map { it.trim().trim('\u3000') }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private fun isBetterSource(candidate: BookSourceRule, existing: BookSourceRule): Boolean {
        if (candidate.weight != existing.weight) return candidate.weight > existing.weight
        return candidate.respondTime < existing.respondTime
    }

    private fun sortSearchResults(
        entries: Collection<Pair<BookSourceRule, OnlineBookItem>>,
        kw: String,
        lowerKw: String,
        filterTokens: List<String> = emptyList()
    ): List<OnlineBookItem> {
        val primaryLower = kw.lowercase()
        val extraTokens = if (filterTokens.size >= 2) filterTokens.drop(1) else emptyList()
        return entries
            .sortedWith(
                compareBy<Pair<BookSourceRule, OnlineBookItem>>(
                    { (_, item) ->
                        val nameLower = item.name.lowercase()
                        val authorLower = item.author.lowercase()
                        val matchesExtra = extraTokens.isEmpty() ||
                            extraTokens.all { tok -> authorLower.contains(tok) || nameLower.contains(tok) }
                        when {
                            extraTokens.isNotEmpty() && nameLower == primaryLower && matchesExtra -> 0
                            extraTokens.isNotEmpty() && nameLower.contains(primaryLower) && matchesExtra -> 1
                            item.name.equals(kw, ignoreCase = true) || item.name.equals(lowerKw, ignoreCase = true) -> 2
                            nameLower.contains(primaryLower) -> 3
                            authorLower.contains(primaryLower) || (extraTokens.isNotEmpty() && matchesExtra) -> 4
                            else -> 5
                        }
                    },
                    { (_, item) -> -item.alternateSources.size },
                    { (src, _) -> -src.weight },
                    { (src, _) -> src.respondTime }
                )
            )
            .map { it.second }
    }

    private fun interleaveAndDedup(buckets: List<List<OnlineBookItem>>): List<OnlineBookItem> =
        interleaveAndRankByConsensus(buckets)

    private fun cleanAuthor(raw: String): String = sanitizeAuthor(raw)

    private fun computeOnlineBookId(book: OnlineBookItem): String {
        val digest = MessageDigest.getInstance("SHA-1")
            .digest("${book.sourceUrl}|${book.bookUrl}".toByteArray(StandardCharsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }.take(16)
        return "online_$hex"
    }

    private data class HttpTextResponse(
        val body: String,
        val finalUrl: String
    )

    companion object {
        /**
         * 清洗野源错抓的作者字段：过滤整段网站导航栏/菜单多行垃圾，防止详情页头部被撑爆。
         */
        internal fun sanitizeAuthor(raw: String): String {
            if (raw.isBlank()) return ""
            val lines = raw.replace("\r", "\n")
                .split('\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (lines.isEmpty()) return ""

            val navNoiseTokens = listOf("首页", "排行榜", "书架", "手机版", "作家专区", "开始阅读", "加入书签", "目录(", "书籍信息")
            val candidate = if (lines.size == 1) {
                lines.first()
            } else {
                // 多行时说明规则可能误抓了整个页面容器，仅尝试精准提取「xxx 著」或「作者：xxx」行
                val tagged = lines.firstNotNullOfOrNull { line ->
                    Regex("""^(?:作者|著|编绘)[:：\s]+([^\s|·/]{1,24})$""").find(line)?.groupValues?.get(1)
                        ?: Regex("""^([^\s|·/]{1,20})\s+著$""").find(line)?.groupValues?.get(1)
                }
                tagged ?: lines.first().takeIf { lines.size <= 2 } ?: ""
            }
            if (candidate.isBlank()) return ""
            if (navNoiseTokens.any { candidate.contains(it) }) return ""
            val stripped = candidate
                .replace(Regex("^(作者[:：\\s]*|著[:：\\s]*|编绘[:：\\s]*)"), "")
                .replace(Regex("\\s*(著|作品)$"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (stripped.length > 32) return ""
            return stripped
        }

        /**
         * 跨源换源章节智能对齐算法（纯 JVM 可单测）：
         * 优先标准化章名精确匹配 → 章节数字号精确匹配 → 包含模糊匹配 → 兜底按原下标钳制。
         */
        fun matchChapterIndex(
            targetTitle: String,
            fallbackIndex: Int,
            newChapters: List<OnlineChapterItem>
        ): Int {
            if (newChapters.isEmpty()) return 0
            val cleanTarget = normalizeChapterTitle(targetTitle)
            if (cleanTarget.isNotEmpty()) {
                val exactIdx = newChapters.indexOfFirst { normalizeChapterTitle(it.title) == cleanTarget }
                if (exactIdx >= 0) return exactIdx
            }
            val targetNum = extractChapterNumber(targetTitle)
            if (targetNum != null) {
                val numIdx = newChapters.indexOfFirst { extractChapterNumber(it.title) == targetNum }
                if (numIdx >= 0) return numIdx
            }
            if (cleanTarget.length >= 2) {
                val fuzzyIdx = newChapters.indexOfFirst {
                    val c = normalizeChapterTitle(it.title)
                    c.isNotEmpty() && (c.contains(cleanTarget) || cleanTarget.contains(c))
                }
                if (fuzzyIdx >= 0) return fuzzyIdx
            }
            return fallbackIndex.coerceIn(0, newChapters.lastIndex)
        }

        private fun normalizeChapterTitle(raw: String): String =
            raw.lowercase()
                .replace(Regex("[\\s\\p{Punct}第章回话节卷：:·—_\\-]+"), "")
                .trim()

        private fun extractChapterNumber(raw: String): Int? {
            val m = Regex("""第\s*(\d+)\s*[章回话节]""").find(raw)
                ?: Regex("""^\s*(\d+)\s*[.、:：\s]""").find(raw)
            return m?.groupValues?.getOrNull(1)?.toIntOrNull()
        }

        /**
         * 多源共识热榜加权排序（纯 JVM 可单测）：
         * 跨多个独立书源同时上榜的作品自动上浮置顶并标注 `consensusCount` 与 `consensusSourceNames`，
         * 同共识度内维持原交错推荐顺序。
         */
        internal fun interleaveAndRankByConsensus(buckets: List<List<OnlineBookItem>>): List<OnlineBookItem> {
            val maxLen = buckets.maxOfOrNull { it.size } ?: return emptyList()
            val primaryByKey = LinkedHashMap<String, OnlineBookItem>()
            val sourceUrlsByKey = HashMap<String, LinkedHashSet<String>>()
            val sourceNamesByKey = HashMap<String, LinkedHashSet<String>>()
            val alternatesByKey = HashMap<String, MutableList<OnlineBookItem>>()

            for (i in 0 until maxLen) {
                for (b in buckets) {
                    val item = b.getOrNull(i) ?: continue
                    val key = "${item.name.trim().lowercase()}|${item.author.trim().lowercase()}"
                    val urlSet = sourceUrlsByKey.getOrPut(key) { LinkedHashSet() }
                    val nameSet = sourceNamesByKey.getOrPut(key) { LinkedHashSet() }
                    val isNewSource = urlSet.add(item.sourceUrl)
                    if (item.sourceName.isNotBlank()) nameSet.add(item.sourceName)
                    val existing = primaryByKey[key]
                    if (existing == null) {
                        primaryByKey[key] = item
                    } else {
                        if (existing.coverUrl.isNullOrBlank() && !item.coverUrl.isNullOrBlank()) {
                            primaryByKey[key] = existing.copy(coverUrl = item.coverUrl)
                        }
                        if (isNewSource) {
                            alternatesByKey.getOrPut(key) { mutableListOf() }.add(item)
                        }
                    }
                }
            }

            val merged = primaryByKey.entries.mapIndexed { orderIdx, (key, primary) ->
                val count = sourceUrlsByKey[key]?.size ?: 1
                val names = sourceNamesByKey[key]?.toList().orEmpty()
                val alts = alternatesByKey[key]?.toList().orEmpty()
                val enriched = primary.copy(
                    consensusCount = count,
                    consensusSourceNames = names,
                    alternateSources = (primary.alternateSources + alts)
                        .distinctBy { it.sourceUrl to it.bookUrl }
                        .filterNot { it.sourceUrl == primary.sourceUrl && it.bookUrl == primary.bookUrl }
                )
                orderIdx to enriched
            }

            return merged
                .sortedWith(
                    compareByDescending<Pair<Int, OnlineBookItem>> { if (it.second.consensusCount >= 2) it.second.consensusCount else 0 }
                        .thenBy { it.first }
                )
                .map { it.second }
        }

        internal const val MAX_SEARCH_SOURCES = 200
        internal const val SQLITE_IN_CHUNK_SIZE = 400
        internal const val UPSERT_CHUNK_SIZE = 200
        private const val MAX_BACKUP_SOURCES_PER_BOOK = 5
        private const val BACKUP_TOC_CACHE_TTL_MS = 15 * 60 * 1000L
        private const val SUBSCRIPTION_AUTO_SYNC_COOLDOWN_MS = 24 * 60 * 60 * 1000L
        private const val DB_PAGE_SIZE = 200
        private const val MAX_RULE_CACHE_SIZE = 800
        private const val RESPOND_TIME_FLUSH_BATCH = 25
        private const val STREAM_EMIT_INTERVAL_MS = 150L
        private const val SEARCH_CONCURRENCY = 36
        private const val SEARCH_MAX_BODY_BYTES = 1024 * 1024
        private const val SESSION_CIRCUIT_BREAKER_THRESHOLD = 2
        private const val SESSION_CIRCUIT_COOLDOWN_MS = 3 * 60 * 1000L
        private const val MAX_DIRECT_SEARCH_CACHE = 12
        private const val DIRECT_SEARCH_CACHE_TTL_MS = 5 * 60 * 1000L
        private const val MAX_VERIFIED_MATCH_CACHE = 24
        private const val VERIFIED_MATCH_CACHE_TTL_MS = 10 * 60 * 1000L
        private const val DOWNLOAD_CONCURRENCY = 10
        private const val BATCH_TEST_CONCURRENCY = 18
        private const val EXPLORE_PROBE_CONCURRENCY = 12
        private const val MAX_EXPLORE_PROBE_SOURCES = 60
        private const val MAX_CATEGORIES_PER_SOURCE = 50
        private const val MAX_TOTAL_EXPLORE_CATEGORIES = 400
        private const val SINGLE_SOURCE_TIMEOUT_MS = 4_000L
        private const val TEST_SOURCE_TIMEOUT_MS = 5_000L
        private const val TOC_VERIFY_TIMEOUT_MS = 7_000L
        private const val EXPLORE_TIMEOUT_MS = 5_500L
        private const val CHAPTER_TIMEOUT_MS = 8_000L
        private const val FAILED_RESPOND_TIME_MS = 999_999L
        private const val MAX_TOC_PAGES = 30
        private const val MAX_CHAPTER_PAGES = 10
        private const val MAX_MEMORY_CHAPTERS = 80
        private const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Mobile Safari/537.36"

        private val CHARSET_HEADER_RE = Regex("charset\\s*=\\s*[\"']?([A-Za-z0-9_\\-]+)", RegexOption.IGNORE_CASE)
        private val META_CHARSET_RE = Regex("(?:charset|encoding)\\s*=\\s*[\"']?([A-Za-z0-9_\\-]+)", RegexOption.IGNORE_CASE)
        private val PAGE_CONDITIONAL_RE = Regex("<([^<>]+)>")
        private val INLINE_HEADER_RE = Regex("@Header\\s*:\\s*\\{([^}]*)\\}", RegexOption.IGNORE_CASE)
        private val INLINE_CHARSET_RE = Regex("@char\\s*=\\s*([A-Za-z0-9_\\-]+)", RegexOption.IGNORE_CASE)
        private val INLINE_TEMPLATE_ANY_RE = Regex("\\{\\{([^{}]+)\\}\\}")
        private val CHAPTER_TITLE_RE = Regex("""第\s*[0-9零一二三四五六七八九十百千万]+\s*[章回话节卷]|(?:^|\s)(?:chapter|ch\.?)\s*\d+|序章|楔子|番外|尾声|后记|终章|引子|正文""", RegexOption.IGNORE_CASE)
        private val BOOK_ID_IN_URL_RE = Regex("""/(\d{3,})(?:\.html|/|$)""")
        private val LEGACY_SEARCH_KEY_RE = Regex("\\bsearchKey\\b")
        private val LEGACY_SEARCH_PAGE_MINUS_RE = Regex("\\bsearchPage\\s*-\\s*1\\b")
        private val LEGACY_SEARCH_PAGE_RE = Regex("\\bsearchPage\\b")
        private val HOT_KEYWORDS = listOf(
            "热门", "人气", "排行", "推荐", "热榜", "总榜", "精选", "更新", "最新",
            "完结", "完本", "收藏", "点击", "玄幻", "都市", "热血", "畅销", "月票", "热", "推", "榜", "全部", "主页"
        )

        /**
         * 统一剥离 URL 中携带的 `@Header:{Referer:host}` 与 Legado 标准 `,{"headers":{...}}`。
         */
        internal fun extractInlineUrlHeaders(raw: String, hostUrl: String?): Pair<String, Map<String, String>> {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return "" to emptyMap()
            val (noAtHeader, atHeaders) = stripInlineHeaders(trimmed, hostUrl)
            val optIdx = noAtHeader.indexOf(",{")
            if (optIdx <= 0) {
                return noAtHeader to atHeaders
            }
            val urlPart = noAtHeader.substring(0, optIdx).trim()
            val optionsRaw = noAtHeader.substring(optIdx + 1).trim()
            val options = parseUrlOptions(optionsRaw)
            val optHeaders = options?.get("headers")?.let { el ->
                runCatching {
                    el.jsonObject.mapValues { (_, v) -> v.jsonPrimitive.content }
                }.getOrDefault(emptyMap())
            }.orEmpty()
            return urlPart to (atHeaders + optHeaders)
        }

        /**
         * 清洗书籍简介中的 `<br/>`、`</p>`、`&nbsp;`、`&lrm;` 等 HTML 残留（修复飞卢等书源简介裸露 `<br/>`）。
         */
        fun cleanIntroText(raw: String): String {
            if (raw.isBlank()) return ""
            val withNewlines = raw
                .replace(Regex("(?i)<br\\s*/?>"), "\n")
                .replace(Regex("(?i)</p\\s*>"), "\n")
                .replace(Regex("(?i)</div\\s*>"), "\n")
                .replace(Regex("(?i)<div[^>]*>"), "\n")
            val decoded = if (withNewlines.contains('<') || withNewlines.contains('&')) {
                val sentinel = "___LUMINANL___"
                val doc = Jsoup.parseBodyFragment(withNewlines.replace("\n", sentinel))
                doc.outputSettings().prettyPrint(false)
                doc.text().replace(sentinel, "\n")
            } else {
                withNewlines
            }
            return decoded
                .replace("\u00A0", " ")
                .replace("\u200E", "")
                .replace("\u200F", "")
                .replace("\uFEFF", "")
                .replace(Regex("\\r\\n|\\r"), "\n")
                .lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
        }

        /**
         * 0 章智能启发式兜底：仅在原规则抽出 0 章且响应 HTML 有效时触发。
         * 基于同域名高密度链接集群打分，救回类似飞卢 `DivTd` → `DivTd3` 的轻微改版，
         * 同时严格过滤导航栏/页脚/广告链接避免误抓。
         */
        fun extractHeuristicTocChapters(
            html: String,
            baseUrl: String,
            bookUrl: String
        ): List<OnlineChapterItem> {
            if (html.length < 300) return emptyList()
            val lower = html.lowercase()
            if (!lower.contains("<a")) return emptyList()

            val baseHost = runCatching { java.net.URI(baseUrl).host?.lowercase() }.getOrNull()
            val bookId = BOOK_ID_IN_URL_RE.find(bookUrl)?.groupValues?.getOrNull(1)
                ?: BOOK_ID_IN_URL_RE.find(baseUrl)?.groupValues?.getOrNull(1)

            val doc = runCatching { Jsoup.parse(html, baseUrl) }.getOrNull() ?: return emptyList()
            // 按最近块级容器签名分组（同父节点或同类名容器）
            val groups = LinkedHashMap<String, MutableList<Pair<String, String>>>()
            val seenInGroup = HashMap<String, HashSet<String>>()

            val allLinks = doc.select("a[href]")
            for (a in allLinks) {
                if (a.parents().any { it.tagName().lowercase() in setOf("nav", "header", "footer", "aside") }) {
                    continue
                }
                val title = a.text().replace('\u00A0', ' ').trim()
                if (title.length < 2 || title.length > 80) continue
                val rawHref = a.attr("href").trim()
                if (rawHref.isEmpty() || rawHref.startsWith("#") || rawHref.startsWith("javascript:", true)) continue
                val absUrl = RuleAnalyzer.resolveUrl(rawHref, baseUrl)
                if (!absUrl.startsWith("http://", true) && !absUrl.startsWith("https://", true)) continue
                val linkHost = runCatching { java.net.URI(absUrl).host?.lowercase() }.getOrNull()
                if (baseHost != null && linkHost != null && linkHost != baseHost &&
                    !linkHost.endsWith(".${baseHost.removePrefix("www.")}") &&
                    !baseHost.endsWith(".${linkHost.removePrefix("www.")}")
                ) {
                    continue
                }
                val lowerHref = absUrl.lowercase()
                if (listOf("/login", "/register", "/search", "/logout", "vip", "pay.", "download", "/author", "/user").any { lowerHref.contains(it) }) {
                    continue
                }

                // 生成容器分组键：优先按祖父容器 + 自身父节点类名（飞卢 `DivTr > DivTd3 > a` 会聚合到同一组 `DivTd3` / `DivTr`）
                val parent = a.parent() ?: continue
                val parentTag = parent.tagName().lowercase()
                val parentCls = parent.className().trim().replace(Regex("\\s+"), ".")
                val grand = parent.parent()
                val grandKey = grand?.let { "${it.tagName().lowercase()}.${it.className().trim().replace(Regex("\\s+"), ".")}" }.orEmpty()
                val groupKey = if (parentCls.isNotEmpty() && grandKey.isNotEmpty()) {
                    "$parentTag.$parentCls"
                } else {
                    "$grandKey>$parentTag"
                }
                val groupSeen = seenInGroup.getOrPut(groupKey) { HashSet() }
                if (groupSeen.add(absUrl)) {
                    groups.getOrPut(groupKey) { mutableListOf() }.add(title to absUrl)
                }
            }

            // 按多维度严格评分筛选最佳章节集群
            var bestScore = 0.0
            var bestItems: List<Pair<String, String>> = emptyList()
            for ((_, items) in groups) {
                if (items.size < 3) continue
                val chapterNameHits = items.count { CHAPTER_TITLE_RE.containsMatchIn(it.first) }
                val bookIdHits = if (!bookId.isNullOrBlank()) {
                    items.count { it.second.contains("${bookId}_") || it.second.contains("/$bookId/") }
                } else {
                    0
                }
                val numericSuffixHits = items.count { Regex("""[_/]\d+\.(?:html?|php|aspx?)?$""", RegexOption.IGNORE_CASE).containsMatchIn(it.second) }

                val chapterRatio = chapterNameHits.toDouble() / items.size
                val bookIdRatio = bookIdHits.toDouble() / items.size
                val numericRatio = numericSuffixHits.toDouble() / items.size

                val score = chapterRatio * 50.0 +
                    bookIdRatio * 40.0 +
                    numericRatio * 15.0 +
                    minOf(items.size, 60) * 0.35

                // 严格阈值：至少要有明确章名特征或书号章节 URL 规律
                if ((chapterRatio >= 0.45 || bookIdRatio >= 0.65) && score > bestScore) {
                    bestScore = score
                    bestItems = items
                }
            }

            if (bestScore < 32.0 || bestItems.size < 3) return emptyList()
            return bestItems.mapIndexed { idx, (title, url) ->
                OnlineChapterItem(index = idx, title = title, url = url)
            }
        }

        internal fun stripInlineHeaders(raw: String, hostUrl: String?): Pair<String, Map<String, String>> {
            val match = INLINE_HEADER_RE.find(raw) ?: return raw to emptyMap()
            val headerMap = LinkedHashMap<String, String>()
            val body = match.groupValues[1]
            val pairs = body.split(',', ';')
            for (pair in pairs) {
                val sep = pair.indexOf(':')
                if (sep <= 0) continue
                val key = pair.substring(0, sep).trim().trim('"', '\'')
                var value = pair.substring(sep + 1).trim().trim('"', '\'')
                if (value.equals("host", ignoreCase = true) && !hostUrl.isNullOrBlank()) {
                    value = hostUrl.trimEnd('/') + "/"
                }
                if (key.isNotBlank() && value.isNotBlank()) {
                    headerMap[key] = value
                }
            }
            val cleaned = raw.removeRange(match.range).trim()
            return cleaned to headerMap
        }

        internal fun stripInlineCharset(raw: String): Pair<String, String?> {
            val match = INLINE_CHARSET_RE.find(raw) ?: return raw to null
            val charset = match.groupValues[1].trim().takeIf { it.isNotBlank() }
            val cleaned = raw.removeRange(match.range).trim()
            return cleaned to charset
        }

        internal fun applyUrlPlaceholders(input: String, encodedKey: String, page: Int): String {
            val pageMinusOne = (page - 1).coerceAtLeast(0).toString()
            return resolvePageConditionals(input, page)
                .replace("{{key}}", encodedKey)
                .replace("{{page}}", page.toString())
                .replace("{{page - 1}}", pageMinusOne)
                .replace("{{page-1}}", pageMinusOne)
                .replace(LEGACY_SEARCH_KEY_RE, encodedKey)
                .replace(LEGACY_SEARCH_PAGE_MINUS_RE, pageMinusOne)
                .replace(LEGACY_SEARCH_PAGE_RE, page.toString())
        }

        internal fun resolveCharset(name: String): Charset {
            return runCatching {
                when (name.trim().lowercase()) {
                    "gb2312", "gbk", "gb_2312", "gb-2312", "x-gbk", "gb18030" -> Charset.forName("GB18030")
                    else -> Charset.forName(name.trim())
                }
            }.getOrDefault(StandardCharsets.UTF_8)
        }

        internal fun sniffHtmlCharset(bytes: ByteArray): String? {
            val head = String(bytes, 0, minOf(bytes.size, 4096), StandardCharsets.ISO_8859_1)
            return META_CHARSET_RE.find(head)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
        }

        internal fun decodeResponseBytes(
            bytes: ByteArray,
            contentTypeHeader: String?,
            explicitCharset: String?
        ): String {
            val explicit = explicitCharset?.trim()?.takeIf { it.isNotBlank() }
            val detected = explicit
                ?: CHARSET_HEADER_RE.find(contentTypeHeader.orEmpty())?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
                ?: sniffHtmlCharset(bytes)
                ?: "UTF-8"
            val charset = resolveCharset(detected)
            val primary = String(bytes, charset)
            if (explicit == null && charset == StandardCharsets.UTF_8) {
                val utf8Bad = primary.count { it == '\uFFFD' }
                if (utf8Bad >= 2) {
                    val gb = runCatching { String(bytes, Charset.forName("GB18030")) }.getOrNull()
                    if (gb != null && gb.count { it == '\uFFFD' } < utf8Bad) {
                        return gb
                    }
                }
            }
            return primary
        }

        /**
         * Resolves Legado page-conditional tokens like `/book/<,index_{{page}}.html>`
         * by selecting the comma-separated branch matching the 1-based [page].
         */
        internal fun resolvePageConditionals(input: String, page: Int): String {
            return PAGE_CONDITIONAL_RE.replace(input) { match ->
                val inner = match.groupValues[1]
                if (!inner.contains(',')) {
                    match.value
                } else {
                    val parts = inner.split(',')
                    val idx = (page - 1).coerceIn(0, parts.lastIndex)
                    parts[idx]
                }
            }
        }

        /**
         * Parses strict or single-quoted Legado URL options/header JSON objects.
         */
        internal fun parseUrlOptions(rawOptions: String?): JsonObject? {
            val raw = rawOptions?.trim().orEmpty()
            if (raw.isEmpty() || !raw.startsWith("{")) return null
            // Use strict Json first so lenient mode does not keep literal single quotes inside keys/values.
            runCatching { kotlinx.serialization.json.Json.parseToJsonElement(raw).jsonObject }.getOrNull()?.let { return it }
            val normalized = normalizeSingleQuotedJson(raw)
            return runCatching { LegadoSourceParser.json.parseToJsonElement(normalized).jsonObject }.getOrNull()
        }

        private fun normalizeSingleQuotedJson(raw: String): String {
            val sb = StringBuilder(raw.length + 16)
            var inSingle = false
            var inDouble = false
            var i = 0
            while (i < raw.length) {
                val c = raw[i]
                when {
                    c == '\\' && i + 1 < raw.length -> {
                        val next = raw[i + 1]
                        if (inSingle && next == '\'') {
                            sb.append('\'')
                        } else if (inSingle && next == '"') {
                            sb.append("\\\"")
                        } else {
                            sb.append(c).append(next)
                        }
                        i += 2
                        continue
                    }
                    c == '\'' && !inDouble -> {
                        inSingle = !inSingle
                        sb.append('"')
                    }
                    c == '"' && inSingle -> {
                        sb.append("\\\"")
                    }
                    c == '"' && !inSingle -> {
                        inDouble = !inDouble
                        sb.append(c)
                    }
                    else -> sb.append(c)
                }
                i++
            }
            return sb.toString()
        }

        /**
         * Parses Legado `exploreUrl` in both JSON array format and `title::url` line/`&&` format,
         * filtering out empty section headers and complex `@js:` scripts, ranked by hot-list priority.
         */
        internal fun parseExploreCategories(
            source: BookSourceRule,
            jsBridgeFactory: (() -> RhinoJsBridge)? = null
        ): List<ExploreCategory> {
            val rawInput = source.exploreUrl?.trim().orEmpty()
            if (rawInput.isEmpty()) return emptyList()
            val raw = if (rawInput.startsWith("@js:", true) || rawInput.startsWith("<js>", true)) {
                val bridge = jsBridgeFactory?.invoke() ?: return emptyList()
                val code = if (rawInput.startsWith("@js:", true)) {
                    rawInput.substring(4)
                } else {
                    val endIdx = rawInput.indexOf("</js>", ignoreCase = true)
                    if (endIdx > 4) rawInput.substring(4, endIdx) else rawInput.substring(4)
                }
                bridge.eval(code, result = "", baseUrl = source.bookSourceUrl, source = source)
                    .getOrNull()?.toString()?.trim().orEmpty()
            } else {
                rawInput
            }
            if (raw.isEmpty()) return emptyList()

            val parsed = mutableListOf<ExploreCategory>()
            if (raw.startsWith("[")) {
                val sanitized = raw.replace(Regex(",\\s*([\\]}])"), "$1")
                val arr = runCatching { LegadoSourceParser.json.parseToJsonElement(sanitized) as? JsonArray }.getOrNull()
                if (arr != null) {
                    for (el in arr) {
                        val obj = el as? JsonObject ?: continue
                        val title = obj["title"]?.jsonPrimitive?.content?.trim().orEmpty()
                        val url = obj["url"]?.jsonPrimitive?.content?.trim().orEmpty()
                        if (title.isNotEmpty() && isUsableExploreUrl(url)) {
                            val displayTitle = ExploreCategoryNormalizer.cleanRawTitle(title)
                            if (displayTitle.isNotEmpty()) {
                                parsed.add(ExploreCategory(displayTitle, url, source.bookSourceUrl, source.bookSourceName))
                            }
                        }
                    }
                }
            } else {
                val tokens = raw.split('\n', '\r')
                    .flatMap { line -> line.split("&&") }
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                for (tok in tokens) {
                    val idx = tok.indexOf("::")
                    if (idx <= 0) continue
                    val title = tok.substring(0, idx).trim()
                    val url = tok.substring(idx + 2).trim()
                    if (title.isNotEmpty() && isUsableExploreUrl(url)) {
                        val displayTitle = ExploreCategoryNormalizer.cleanRawTitle(title)
                        if (displayTitle.isNotEmpty()) {
                            parsed.add(ExploreCategory(displayTitle, url, source.bookSourceUrl, source.bookSourceName))
                        }
                    }
                }
            }

            return parsed
                .distinctBy { it.title to it.urlTemplate }
                .sortedByDescending { cat ->
                    var score = 0
                    HOT_KEYWORDS.forEachIndexed { i, kw ->
                        if (cat.title.contains(kw)) {
                            score += (HOT_KEYWORDS.size - i)
                        }
                    }
                    score
                }
        }

        private const val VERIFY_CONCURRENCY = 12
        private const val VERIFY_SOURCE_TIMEOUT_MS = 6_000L

        internal fun readBoundedBytes(body: ResponseBody, maxBytes: Int): ByteArray {
            val out = ByteArrayOutputStream(minOf(maxBytes, 32 * 1024))
            val buf = ByteArray(8192)
            var remaining = maxBytes
            body.byteStream().use { input ->
                while (remaining > 0) {
                    val read = input.read(buf, 0, minOf(buf.size, remaining))
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    remaining -= read
                }
            }
            return out.toByteArray()
        }

        internal fun parseCompositeSearchQuery(rawKeyword: String): Pair<String, List<String>> {
            val tokens = rawKeyword.trim()
                .split(Regex("\\s+"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (tokens.size <= 1) {
                val single = tokens.firstOrNull().orEmpty()
                return single to listOfNotNull(single.lowercase().takeIf { it.isNotEmpty() })
            }
            return tokens.first() to tokens.map { it.lowercase() }
        }

        internal fun pickBestRankCategory(categories: List<ExploreCategory>): ExploreCategory {
            if (categories.size <= 1) return categories.first()
            return categories.maxByOrNull { cat ->
                var score = 0
                HOT_KEYWORDS.forEachIndexed { i, kw ->
                    if (cat.title.contains(kw)) {
                        score += (HOT_KEYWORDS.size - i) * 10
                    }
                }
                score
            } ?: categories.first()
        }

        private fun isUsableExploreUrl(url: String): Boolean {
            if (url.isBlank()) return false
            if (url.contains("@js:") || url.contains("<js>") || url.contains("java.")) return false
            return true
        }
    }
}
