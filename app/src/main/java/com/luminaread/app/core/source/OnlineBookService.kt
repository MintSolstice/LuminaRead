package com.luminaread.app.core.source

import com.luminaread.app.core.comic.ComicPageImage
import com.luminaread.app.core.model.BookSourceRule
import com.luminaread.app.core.model.EpubPackagerApi
import com.luminaread.app.core.model.OnlineBookDetail
import com.luminaread.app.core.model.OnlineBookItem
import com.luminaread.app.core.model.OnlineBookServiceApi
import com.luminaread.app.core.model.OnlineChapterItem
import com.luminaread.app.core.model.ParsedBook
import com.luminaread.app.core.model.SelfHealChapterResult
import com.luminaread.app.core.model.SourceDiagnosticReport
import com.luminaread.app.data.db.BookBackupSourceDao
import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.data.db.BookSourceDao
import com.luminaread.app.data.db.BookSourceSummaryRow
import com.luminaread.app.data.db.ChapterCacheDao
import com.luminaread.app.data.db.SourceSubscriptionDao
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.suspendCancellableCoroutine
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
    val tocIncomplete: Boolean = false,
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
    internal val okHttpClient: OkHttpClient,
    internal val bookSourceDao: BookSourceDao,
    internal val chapterCacheDao: ChapterCacheDao,
    internal val epubPackager: EpubPackagerApi,
    internal val bookBackupSourceDao: BookBackupSourceDao? = null,
    internal val sourceSubscriptionDao: SourceSubscriptionDao? = null,
    val exploreCacheStore: ExploreFeedCacheStore? = null
) : OnlineBookServiceApi {

    internal val memoryChapterCache: MutableMap<String, String> =
        Collections.synchronizedMap(object : LinkedHashMap<String, String>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
                size > MAX_MEMORY_CHAPTERS
        })

    // 专属书源 CookieJar 与 HTTP 客户端：search -> detail -> toc -> content 全链路共享 Cookie，绝不污染其他模块
    val sourceCookieJar: SourceCookieJar = SourceCookieJar()

    internal val sourceClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .cookieJar(sourceCookieJar)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    // 搜书专用极速短超时客户端：死源 2.5s 连接快速淘汰，绝不拖累 36 并发搜索吞吐与电量
    internal val searchClient: OkHttpClient by lazy {
        sourceClient.newBuilder()
            .connectTimeout(2500, java.util.concurrent.TimeUnit.MILLISECONDS)
            .readTimeout(3500, java.util.concurrent.TimeUnit.MILLISECONDS)
            .writeTimeout(3500, java.util.concurrent.TimeUnit.MILLISECONDS)
            .callTimeout(4500, java.util.concurrent.TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    // 验货专用短超时客户端：详情+目录第1页+首章验货独立控制，避免慢源卡死协程
    internal val verifyClient: OkHttpClient by lazy {
        sourceClient.newBuilder()
            .connectTimeout(3000, java.util.concurrent.TimeUnit.MILLISECONDS)
            .readTimeout(5000, java.util.concurrent.TimeUnit.MILLISECONDS)
            .writeTimeout(5000, java.util.concurrent.TimeUnit.MILLISECONDS)
            .callTimeout(7000, java.util.concurrent.TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    internal val sourceCacheStore = ConcurrentHashMap<String, ConcurrentHashMap<String, String>>()

    internal val dynamicExploreCache = ConcurrentHashMap<String, List<ExploreCategory>>()

    internal val backupTocCache = ConcurrentHashMap<String, Pair<Long, List<OnlineChapterItem>>>()

    // 会话级自学习表：本轮实测故障带 3 分钟冷却自动解封（绝不因 VPN 抖动永久误关好源）
    internal val goldSourceUrls = ConcurrentHashMap<String, Long>()

    internal val sessionNetworkFails = ConcurrentHashMap<String, Pair<Int, Long>>()

    internal val directSearchCacheLock = Any()

    internal val directSearchCache = object : LinkedHashMap<String, Pair<Long, SearchProgressSnapshot>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, SearchProgressSnapshot>>?): Boolean =
            size > MAX_DIRECT_SEARCH_CACHE
    }

    internal val verifiedMatchCacheLock = Any()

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

    internal suspend fun flushHealthScores(pending: ConcurrentHashMap<String, Int>, force: Boolean = false) {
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

    internal val verifiedMatchCache = object : LinkedHashMap<String, Pair<Long, VerifiedSourceMatchSnapshot>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, VerifiedSourceMatchSnapshot>>?): Boolean =
            size > MAX_VERIFIED_MATCH_CACHE
    }

    internal val ruleCacheLock = Any()

    internal val sourceRuleCache = object : LinkedHashMap<String, Pair<Long, BookSourceRule>>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, BookSourceRule>>?): Boolean =
            size > MAX_RULE_CACHE_SIZE
    }

    internal fun evictRuleCache(urls: Collection<String>) {
        if (urls.isEmpty()) return
        synchronized(ruleCacheLock) {
            urls.forEach { sourceRuleCache.remove(it) }
        }
    }

    internal fun evictRuleCache(url: String) {
        synchronized(ruleCacheLock) {
            sourceRuleCache.remove(url)
        }
    }

    fun clearAllSourceRuleCache() {
        synchronized(ruleCacheLock) {
            sourceRuleCache.clear()
        }
    }

    internal suspend fun flushRespondTimes(pending: ConcurrentHashMap<String, Long>, force: Boolean = false) {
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

    internal val json = LegadoSourceParser.json

    internal fun sharedCacheFor(sourceUrl: String): ConcurrentHashMap<String, String> =
        sourceCacheStore.computeIfAbsent(sourceUrl) { ConcurrentHashMap() }

    internal fun buildJsBridge(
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

    internal fun executeJsHttp(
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

    internal fun resolveDynamicUrlTemplate(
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

    internal suspend fun resolveSource(sourceUrl: String): BookSourceRule? {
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
    internal suspend fun resolveSourcesBatchBySummaries(summaries: List<BookSourceSummaryRow>): List<BookSourceRule> {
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

    internal suspend fun resolveSourcesBatch(sourceUrls: List<String>): List<BookSourceRule> {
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

    internal fun buildTemplatedRequest(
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
            val contentType = extraHeaders.entries.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }?.value
                ?: sourceHeaders.entries.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }?.value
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

    internal suspend fun executeTemplatedRequestSuspend(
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

    internal suspend fun fetchTextSuspend(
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

    internal suspend fun fetchBytesSuspend(url: String, source: BookSourceRule?): ByteArray? =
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

    internal suspend fun executeTextRequestAsync(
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
    internal fun fetchText(url: String, source: BookSourceRule?): String? {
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

    internal fun postText(url: String, body: String, headersJson: String?, source: BookSourceRule?): String? {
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

    internal fun parseHeaderMap(rawJson: String?): Map<String, String> {
        val obj = parseUrlOptions(rawJson) ?: return emptyMap()
        return runCatching {
            obj.mapValues { (_, v) -> v.jsonPrimitive.content }
        }.getOrDefault(emptyMap())
    }

    internal fun normalizeChapterText(raw: String, replaceRegex: String?): String {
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

    internal fun isBetterSource(candidate: BookSourceRule, existing: BookSourceRule): Boolean {
        if (candidate.weight != existing.weight) return candidate.weight > existing.weight
        return candidate.respondTime < existing.respondTime
    }

    internal fun cleanAuthor(raw: String): String = sanitizeAuthor(raw)

    internal fun computeOnlineBookId(book: OnlineBookItem): String {
        val digest = MessageDigest.getInstance("SHA-1")
            .digest("${book.sourceUrl}::${book.bookUrl}".toByteArray(StandardCharsets.UTF_8))
        val hex = digest.take(8).joinToString("") { "%02x".format(it) }
        return "online_$hex"
    }

    internal data class HttpTextResponse(
        val body: String,
        val finalUrl: String
    )

    internal val sourceManager: OnlineSourceManager by lazy { OnlineSourceManager(this) }
    internal val searchAndExploreEngine: OnlineSearchAndExploreEngine by lazy { OnlineSearchAndExploreEngine(this) }
    internal val contentAndCacheEngine: OnlineContentAndCacheEngine by lazy { OnlineContentAndCacheEngine(this) }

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

    // ==================== 书源管理 / 导入 / 订阅 / 测速与诊断（委托 OnlineSourceManager） ====================

    suspend fun importSourcesFromUrl(url: String): Result<Int> =
        sourceManager.importSourcesFromUrl(url)

    suspend fun importSourcesFromUrlSmart(rawUrl: String): Result<SourceImportOutcome> =
        sourceManager.importSourcesFromUrlSmart(rawUrl)

    override suspend fun importSourcesFromJson(json: String): Result<Int> =
        sourceManager.importSourcesFromJson(json)

    suspend fun importSourcesFromJsonWithStats(json: String): Result<SourceImportOutcome.Imported> =
        sourceManager.importSourcesFromJsonWithStats(json)

    suspend fun upsertSubscription(
        url: String,
        name: String? = null,
        importedCount: Int = 0,
        addedCount: Int = 0,
        error: String? = null,
        syncedNow: Boolean = true
    ) =
        sourceManager.upsertSubscription(url, name, importedCount, addedCount, error, syncedNow)

    suspend fun syncSubscription(url: String): Result<SourceImportOutcome.Imported> =
        sourceManager.syncSubscription(url)

    suspend fun syncAllSubscriptions(
        onlyDueAutoSync: Boolean = false,
        cooldownMs: Long = SUBSCRIPTION_AUTO_SYNC_COOLDOWN_MS
    ): Pair<Int, Int> =
        sourceManager.syncAllSubscriptions(onlyDueAutoSync, cooldownMs)

    suspend fun setSourceType(url: String, type: Int) =
        sourceManager.setSourceType(url, type)

    override suspend fun getEnabledSources(): List<BookSourceRule> =
        sourceManager.getEnabledSources()

    suspend fun disableSourcesByUrls(urls: Collection<String>) =
        sourceManager.disableSourcesByUrls(urls)

    suspend fun setSourcesEnabledByUrls(urls: Collection<String>, enabled: Boolean) =
        sourceManager.setSourcesEnabledByUrls(urls, enabled)

    suspend fun deleteSourcesByUrls(urls: Collection<String>) =
        sourceManager.deleteSourcesByUrls(urls)

    suspend fun reclassifyStoredSources(): Int =
        sourceManager.reclassifyStoredSources()

    suspend fun deleteEncryptedSources(): List<String> =
        sourceManager.deleteEncryptedSources()

    suspend fun testSourceByUrl(
        sourceUrl: String,
        keyword: String? = null,
        verifyToc: Boolean = false
    ): Result<List<OnlineBookItem>> =
        sourceManager.testSourceByUrl(sourceUrl, keyword, verifyToc)

    suspend fun diagnoseSourceByUrl(
        sourceUrl: String,
        keyword: String? = null
    ): SourceDiagnosticReport =
        sourceManager.diagnoseSourceByUrl(sourceUrl, keyword)

    suspend fun testSource(
        source: BookSourceRule,
        keyword: String = "凡人",
        verifyToc: Boolean = false
    ): Result<List<OnlineBookItem>> =
        sourceManager.testSource(source, keyword, verifyToc)

    suspend fun diagnoseSource(
        source: BookSourceRule,
        keyword: String? = null
    ): SourceDiagnosticReport =
        sourceManager.diagnoseSource(source, keyword)

    fun batchTestSourceUrls(
        sourceUrls: List<String>,
        keyword: String = "凡人",
        verifyToc: Boolean = false
    ): Flow<BatchTestUpdate> =
        sourceManager.batchTestSourceUrls(sourceUrls, keyword, verifyToc)

    fun batchTestSources(
        sources: List<BookSourceRule>,
        keyword: String = "凡人",
        verifyToc: Boolean = false
    ): Flow<BatchTestUpdate> =
        sourceManager.batchTestSources(sources, keyword, verifyToc)


    // ==================== 流式搜书 / 榜单验货 / 发现频道（委托 OnlineSearchAndExploreEngine） ====================

    fun searchBooksStreaming(
        keyword: String,
        sourceUrls: List<String>? = null,
        page: Int = 1,
        bookSourceType: Int = 0,
        exactMatchOnly: Boolean = false,
        sourceGroup: String? = null,
        forceRefresh: Boolean = false
    ): Flow<SearchProgressSnapshot> =
        searchAndExploreEngine.searchBooksStreaming(keyword, sourceUrls, page, bookSourceType, exactMatchOnly, sourceGroup, forceRefresh)

    fun findVerifiedSourcesForRankBook(
        target: MainstreamRankBook,
        targetGreenCount: Int = 6,
        resumeOffset: Int = 0,
        existingCandidates: List<VerifiedSourceCandidate> = emptyList(),
        forceRefresh: Boolean = false
    ): Flow<VerifiedSourceMatchSnapshot> =
        searchAndExploreEngine.findVerifiedSourcesForRankBook(target, targetGreenCount, resumeOffset, existingCandidates, forceRefresh)

    fun searchAlternativeSourcesForBook(
        title: String,
        author: String,
        mediaType: Int
    ): Flow<List<OnlineBookItem>> =
        searchAndExploreEngine.searchAlternativeSourcesForBook(title, author, mediaType)

    suspend fun fetchStandardChannelBooks(
        channel: StandardExploreChannel,
        page: Int = 1
    ): List<OnlineBookItem> =
        searchAndExploreEngine.fetchStandardChannelBooks(channel, page)

    override suspend fun searchBooks(
        keyword: String,
        sourceUrls: List<String>?,
        page: Int
    ): List<OnlineBookItem> =
        searchAndExploreEngine.searchBooks(keyword, sourceUrls, page)

    fun loadCuratedExploreFeed(
        page: Int = 1,
        maxSources: Int = 8,
        bookSourceType: Int = 0
    ): Flow<ExploreFeedResult> =
        searchAndExploreEngine.loadCuratedExploreFeed(page, maxSources, bookSourceType)

    suspend fun fetchExploreBooks(
        category: ExploreCategory,
        page: Int = 1
    ): List<OnlineBookItem> =
        searchAndExploreEngine.fetchExploreBooks(category, page)


    // ==================== 详情 / 正文 / 漫画 / 备用源自愈 / 离线缓存与 EPUB（委托 OnlineContentAndCacheEngine） ====================

    suspend fun saveBackupSources(
        bookId: String,
        candidates: List<OnlineBookItem>,
        primarySourceUrl: String,
        maxCount: Int = MAX_BACKUP_SOURCES_PER_BOOK
    ): Int =
        contentAndCacheEngine.saveBackupSources(bookId, candidates, primarySourceUrl, maxCount)

    suspend fun discoverAndSaveBackupSources(
        bookId: String,
        title: String,
        author: String,
        primarySourceUrl: String,
        mediaType: Int = 0
    ): Int =
        contentAndCacheEngine.discoverAndSaveBackupSources(bookId, title, author, primarySourceUrl, mediaType)

    suspend fun getChapterContentSelfHealing(
        bookId: String,
        book: OnlineBookItem,
        chapter: OnlineChapterItem,
        checkAntiTheft: Boolean = true
    ): Result<SelfHealChapterResult> =
        contentAndCacheEngine.getChapterContentSelfHealing(bookId, book, chapter, checkAntiTheft)

    suspend fun mergeExtendedChaptersFromBackups(
        bookId: String,
        primaryChapters: List<OnlineChapterItem>
    ): List<OnlineChapterItem> =
        contentAndCacheEngine.mergeExtendedChaptersFromBackups(bookId, primaryChapters)

    suspend fun purifyWebArticle(rawUrl: String): Result<PurifiedWebArticle> =
        contentAndCacheEngine.purifyWebArticle(rawUrl)

    suspend fun checkOnlineBookLatestChapters(book: BookEntity): Result<List<OnlineChapterItem>> =
        contentAndCacheEngine.checkOnlineBookLatestChapters(book)

    override suspend fun getBookDetail(book: OnlineBookItem): Result<OnlineBookDetail> =
        contentAndCacheEngine.getBookDetail(book)

    override suspend fun getChapterContent(
        book: OnlineBookItem,
        chapter: OnlineChapterItem
    ): Result<String> =
        contentAndCacheEngine.getChapterContent(book, chapter)

    suspend fun cacheOnlineChaptersToDb(
        bookId: String,
        book: OnlineBookItem,
        chapters: List<OnlineChapterItem>,
        forceOverwrite: Boolean = false,
        onProgress: (current: Int, total: Int, title: String) -> Unit
    ): Result<OfflineCacheBatchResult> =
        contentAndCacheEngine.cacheOnlineChaptersToDb(bookId, book, chapters, forceOverwrite, onProgress)

    override suspend fun downloadBookAsEpub(
        book: OnlineBookItem,
        selectedChapters: List<OnlineChapterItem>?,
        onProgress: (current: Int, total: Int, title: String) -> Unit
    ): Result<ParsedBook> =
        contentAndCacheEngine.downloadBookAsEpub(book, selectedChapters, onProgress)

    suspend fun fetchComicChapterPages(
        sourceUrl: String,
        chapterUrl: String
    ): Result<List<ComicPageImage>> =
        contentAndCacheEngine.fetchComicChapterPages(sourceUrl, chapterUrl)

    suspend fun cacheComicChapterImages(
        bookDir: File,
        chapterIndex: Int,
        pages: List<ComicPageImage>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Result<Int> =
        contentAndCacheEngine.cacheComicChapterImages(
            bookDir = bookDir,
            chapterIndex = chapterIndex,
            pages = pages,
            forceOverwrite = false,
            onProgress = onProgress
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
                val exactIdx = newChapters.indexOfFirst { !it.isVolume && normalizeChapterTitle(it.title) == cleanTarget }
                if (exactIdx >= 0) return exactIdx
            }
            val targetNum = extractChapterNumber(targetTitle)
            if (targetNum != null) {
                val numIdx = newChapters.indexOfFirst { !it.isVolume && extractChapterNumber(it.title) == targetNum }
                if (numIdx >= 0) return numIdx
            }
            if (cleanTarget.length >= 2) {
                val fuzzyIdx = newChapters.indexOfFirst {
                    if (it.isVolume) return@indexOfFirst false
                    val c = normalizeChapterTitle(it.title)
                    c.isNotEmpty() && (c.contains(cleanTarget) || cleanTarget.contains(c))
                }
                if (fuzzyIdx >= 0) return fuzzyIdx
            }
            val clamped = fallbackIndex.coerceIn(0, newChapters.lastIndex)
            if (!newChapters[clamped].isVolume) return clamped
            return newChapters.indexOfFirst { !it.isVolume }.takeIf { it >= 0 } ?: clamped
        }

        internal fun normalizeChapterTitle(raw: String): String =
            raw.lowercase()
                .replace(Regex("[\\s\\p{Punct}第章回话节卷：:·—_\\-]+"), "")
                .trim()

        internal fun extractChapterNumber(raw: String): Int? {
            val arabic = Regex("""第\s*(\d+)\s*[章回话节]""").find(raw)
                ?: Regex("""^\s*(\d+)\s*[.、:：\s]""").find(raw)
            arabic?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
            val zhMatch = Regex("""第\s*([零〇一二两三四五六七八九十百千万]+)\s*[章回话节]""").find(raw)
                ?: return null
            return parseChineseChapterNumber(zhMatch.groupValues[1])
        }

        internal fun parseChineseChapterNumber(token: String): Int? {
            if (token.isBlank()) return null
            val digitMap = mapOf(
                '零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2,
                '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9
            )
            // 纯位序数字（如 一二三）
            if (token.all { it in digitMap }) {
                var acc = 0
                for (ch in token) acc = acc * 10 + (digitMap[ch] ?: 0)
                return acc.takeIf { it > 0 }
            }
            var total = 0
            var section = 0
            var number = 0
            for (ch in token) {
                val d = digitMap[ch]
                if (d != null) {
                    number = d
                } else {
                    val unit = when (ch) {
                        '十' -> 10
                        '百' -> 100
                        '千' -> 1000
                        '万' -> 10000
                        else -> return null
                    }
                    if (unit == 10000) {
                        section = (section + number) * unit
                        total += section
                        section = 0
                        number = 0
                    } else {
                        val mult = if (number == 0 && unit == 10) 1 else number
                        section += mult * unit
                        number = 0
                    }
                }
            }
            val result = total + section + number
            return result.takeIf { it > 0 }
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
        internal const val MAX_BACKUP_SOURCES_PER_BOOK = 5
        internal const val BACKUP_TOC_CACHE_TTL_MS = 15 * 60 * 1000L
        internal const val SUBSCRIPTION_AUTO_SYNC_COOLDOWN_MS = 24 * 60 * 60 * 1000L
        internal const val DB_PAGE_SIZE = 200
        internal const val MAX_RULE_CACHE_SIZE = 800
        internal const val RESPOND_TIME_FLUSH_BATCH = 25
        internal const val STREAM_EMIT_INTERVAL_MS = 150L
        internal const val SEARCH_CONCURRENCY = 36
        internal const val SEARCH_MAX_BODY_BYTES = 1024 * 1024
        internal const val SESSION_CIRCUIT_BREAKER_THRESHOLD = 2
        internal const val SESSION_CIRCUIT_COOLDOWN_MS = 3 * 60 * 1000L
        internal const val MAX_DIRECT_SEARCH_CACHE = 12
        internal const val DIRECT_SEARCH_CACHE_TTL_MS = 5 * 60 * 1000L
        internal const val MAX_VERIFIED_MATCH_CACHE = 24
        internal const val VERIFIED_MATCH_CACHE_TTL_MS = 10 * 60 * 1000L
        internal const val DOWNLOAD_CONCURRENCY = 10
        internal const val BATCH_TEST_CONCURRENCY = 18
        internal const val EXPLORE_PROBE_CONCURRENCY = 12
        internal const val MAX_EXPLORE_PROBE_SOURCES = 60
        internal const val MAX_CATEGORIES_PER_SOURCE = 50
        internal const val MAX_TOTAL_EXPLORE_CATEGORIES = 400
        internal const val SINGLE_SOURCE_TIMEOUT_MS = 4_000L
        internal const val TEST_SOURCE_TIMEOUT_MS = 5_000L
        internal const val TOC_VERIFY_TIMEOUT_MS = 7_000L
        internal const val EXPLORE_TIMEOUT_MS = 5_500L
        internal const val CHAPTER_TIMEOUT_MS = 8_000L
        internal const val FAILED_RESPOND_TIME_MS = 999_999L
        internal const val MAX_TOC_PAGES = 30
        internal const val MAX_CHAPTER_PAGES = 10
        internal const val MAX_MEMORY_CHAPTERS = 80
        internal const val DEFAULT_USER_AGENT =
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
        internal val HOT_KEYWORDS = listOf(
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

        internal const val VERIFY_CONCURRENCY = 12
        internal const val VERIFY_SOURCE_TIMEOUT_MS = 6_000L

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

        internal fun isUsableExploreUrl(url: String): Boolean {
            if (url.isBlank()) return false
            if (url.contains("@js:") || url.contains("<js>") || url.contains("java.")) return false
            return true
        }
    }
}
