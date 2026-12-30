package com.luminaread.app.core.source

import com.luminaread.app.core.model.BookSourceRule
import com.luminaread.app.core.model.OnlineBookItem
import com.luminaread.app.core.model.SourceDiagStatus
import com.luminaread.app.core.model.SourceDiagStep
import com.luminaread.app.core.model.SourceDiagnosticReport
import com.luminaread.app.data.db.SourceSubscriptionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.URI
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * 书源导入、订阅同步、测速、深度诊断与批量管理内部引擎。
 * 由 [OnlineBookService] 门面统一暴露公开 API。
 */
internal class OnlineSourceManager(
    private val service: OnlineBookService
) {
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
        service.okHttpClient.newBuilder()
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
            .header("User-Agent", OnlineBookService.DEFAULT_USER_AGENT)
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
                        OnlineBookService.decodeResponseBytes(bytes, resp.header("Content-Type"), null)
                    }.getOrNull()
                    if (cont.isActive) cont.resume(text)
                }
            }
        })
    }

    suspend fun importSourcesFromJson(json: String): Result<Int> = withContext(Dispatchers.IO) {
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
        val existingMap = service.bookSourceDao.getAllSummaries()
            .associateBy { it.bookSourceUrl }
        var added = 0
        var updated = 0
        val updatedUrls = ArrayList<String>(rules.size)
        rules.chunked(OnlineBookService.UPSERT_CHUNK_SIZE).forEach { chunk ->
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
            service.bookSourceDao.upsertAll(entities)
            entities.forEach { updatedUrls.add(it.bookSourceUrl) }
        }
        service.evictRuleCache(updatedUrls)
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
        val dao = service.sourceSubscriptionDao ?: return@withContext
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
        cooldownMs: Long = OnlineBookService.SUBSCRIPTION_AUTO_SYNC_COOLDOWN_MS
    ): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val dao = service.sourceSubscriptionDao ?: return@withContext (0 to 0)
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

    suspend fun setSourceType(url: String, type: Int) = withContext(Dispatchers.IO) {
        service.bookSourceDao.setSourceType(url, type)
        service.evictRuleCache(url)
    }

    suspend fun getEnabledSources(): List<BookSourceRule> = withContext(Dispatchers.IO) {
        service.bookSourceDao.getEnabled().map { it.toRule() }
    }

    suspend fun disableSourcesByUrls(urls: Collection<String>) = withContext(Dispatchers.IO) {
        if (urls.isEmpty()) return@withContext
        val list = urls.toList()
        list.chunked(OnlineBookService.SQLITE_IN_CHUNK_SIZE).forEach { chunk ->
            service.bookSourceDao.disableByUrls(chunk)
        }
        service.evictRuleCache(list)
    }

    suspend fun setSourcesEnabledByUrls(urls: Collection<String>, enabled: Boolean) = withContext(Dispatchers.IO) {
        if (urls.isEmpty()) return@withContext
        val list = urls.toList()
        list.chunked(OnlineBookService.SQLITE_IN_CHUNK_SIZE).forEach { chunk ->
            service.bookSourceDao.setEnabledByUrls(chunk, enabled)
        }
        service.evictRuleCache(list)
    }

    suspend fun deleteSourcesByUrls(urls: Collection<String>) = withContext(Dispatchers.IO) {
        if (urls.isEmpty()) return@withContext
        val list = urls.toList()
        list.chunked(OnlineBookService.SQLITE_IN_CHUNK_SIZE).forEach { chunk ->
            service.bookSourceDao.deleteByUrls(chunk)
        }
        service.evictRuleCache(list)
    }

    /**
     * 对已入库的全部旧书源重新跑一遍 Legado 3.0 + 异次元/2.0 智能识别归类，
     * 修正误标入小说区的漫画源（分页读取防止超大书源包触发 CursorWindow OOM）。
     */
    suspend fun reclassifyStoredSources(): Int = withContext(Dispatchers.IO) {
        var fixedCount = 0
        var offset = 0
        while (true) {
            val chunk = service.bookSourceDao.getAllChunked(OnlineBookService.DB_PAGE_SIZE, offset)
            if (chunk.isEmpty()) break
            for (entity in chunk) {
                val rule = entity.toRule()
                val newType = LegadoSourceParser.reclassifyRule(rule)
                if (newType != entity.bookSourceType) {
                    service.bookSourceDao.setSourceType(entity.bookSourceUrl, newType)
                    service.evictRuleCache(entity.bookSourceUrl)
                    fixedCount++
                }
            }
            if (chunk.size < OnlineBookService.DB_PAGE_SIZE) break
            offset += chunk.size
        }
        fixedCount
    }

    suspend fun deleteEncryptedSources(): List<String> = withContext(Dispatchers.IO) {
        val encryptedUrls = mutableListOf<String>()
        var offset = 0
        while (true) {
            val chunk = service.bookSourceDao.getAllChunked(OnlineBookService.DB_PAGE_SIZE, offset)
            if (chunk.isEmpty()) break
            for (entity in chunk) {
                if (LegadoSourceParser.isEncryptedYiciyuanSource(entity.toRule())) {
                    encryptedUrls.add(entity.bookSourceUrl)
                }
            }
            if (chunk.size < OnlineBookService.DB_PAGE_SIZE) break
            offset += chunk.size
        }
        if (encryptedUrls.isNotEmpty()) {
            encryptedUrls.chunked(OnlineBookService.SQLITE_IN_CHUNK_SIZE).forEach { chunk ->
                service.bookSourceDao.deleteByUrls(chunk)
            }
            service.evictRuleCache(encryptedUrls)
        }
        encryptedUrls
    }

    suspend fun testSourceByUrl(
        sourceUrl: String,
        keyword: String? = null,
        verifyToc: Boolean = false
    ): Result<List<OnlineBookItem>> = withContext(Dispatchers.IO) {
        val source = service.resolveSource(sourceUrl)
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
        val source = service.resolveSource(sourceUrl)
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
            runCatching { service.bookSourceDao.updateRespondTime(source.bookSourceUrl, OnlineBookService.FAILED_RESPOND_TIME_MS) }
            return@withContext Result.failure(IllegalStateException("异次元加密源（:_H）不兼容"))
        }
        val startMs = System.currentTimeMillis()
        val reqWebView = LegadoSourceParser.requiresWebView(source)
        runCatching {
            val results = withTimeoutOrNull(OnlineBookService.TEST_SOURCE_TIMEOUT_MS) {
                service.searchAndExploreEngine.searchSingleSource(source, keyword, page = 1)
            } ?: throw IllegalStateException("超时")
            if (results.isEmpty() && reqWebView) {
                throw IllegalStateException("需WebView（纯引擎暂不支持）")
            }
            if (verifyToc && results.isNotEmpty()) {
                val detail = withTimeoutOrNull(OnlineBookService.TOC_VERIFY_TIMEOUT_MS) {
                    service.getBookDetail(results.first()).getOrNull()
                }
                if (detail == null || detail.chapters.isEmpty()) {
                    throw IllegalStateException(detail?.diagnosticReason?.take(22) ?: "规则过时(0章)")
                }
            }
            val cost = if (results.isNotEmpty()) {
                (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            } else {
                OnlineBookService.FAILED_RESPOND_TIME_MS
            }
            runCatching { service.bookSourceDao.updateRespondTime(source.bookSourceUrl, cost) }
            results
        }.onFailure {
            runCatching { service.bookSourceDao.updateRespondTime(source.bookSourceUrl, OnlineBookService.FAILED_RESPOND_TIME_MS) }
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
        val jsBridge = service.buildJsBridge(source) { msg ->
            if (jsLogs.size < 6) jsLogs.add(msg.take(120))
        }
        val t1 = System.currentTimeMillis()
        val searchRes = withTimeoutOrNull(OnlineBookService.TEST_SOURCE_TIMEOUT_MS + 2_000L) {
            runCatching { service.searchAndExploreEngine.searchSingleSource(source, effectiveKeyword, page = 1, jsBridge = jsBridge) }
        }
        val e1 = (System.currentTimeMillis() - t1).coerceAtLeast(1L)
        val searchHits = searchRes?.getOrNull().orEmpty()
        val firstBook = searchHits.firstOrNull()
        val searchErr = jsBridge.lastError ?: searchRes?.exceptionOrNull()?.message

        if (firstBook == null) {
            val (status, summary, detail) = when {
                searchRes == null -> Triple(SourceDiagStatus.FAIL, "搜索超时", "超过 ${(OnlineBookService.TEST_SOURCE_TIMEOUT_MS + 2000L) / 1000}s 未响应，可能是源站失效或网络受限")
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
        val detailRes = withTimeoutOrNull(OnlineBookService.TOC_VERIFY_TIMEOUT_MS + 3_000L) {
            runCatching { service.contentAndCacheEngine.getBookDetailInternal(firstBook, source, jsBridge) }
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
            val comicRes = withTimeoutOrNull(OnlineBookService.CHAPTER_TIMEOUT_MS + 2_000L) {
                runCatching { service.contentAndCacheEngine.fetchComicChapterPagesInternal(source, sampleChapter, jsBridge) }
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
            val textRes = withTimeoutOrNull(OnlineBookService.CHAPTER_TIMEOUT_MS + 2_000L) {
                runCatching { service.contentAndCacheEngine.fetchChapterLive(source, sampleChapter, jsBridge) }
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
        val workerCount = (if (verifyToc) 8 else OnlineBookService.BATCH_TEST_CONCURRENCY).coerceAtMost(total)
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
                            val source = service.resolveSource(url)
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
                            service.flushRespondTimes(pendingTimes)
                            trySend(update)
                        }
                    }
                }
            }
        } finally {
            service.flushRespondTimes(pendingTimes, force = true)
        }
    }

    fun batchTestSources(
        sources: List<BookSourceRule>,
        keyword: String = "凡人",
        verifyToc: Boolean = false
    ): Flow<BatchTestUpdate> = channelFlow {
        if (sources.isEmpty()) return@channelFlow
        val total = sources.size
        val workerCount = (if (verifyToc) 8 else OnlineBookService.BATCH_TEST_CONCURRENCY).coerceAtMost(total)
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
                            service.flushRespondTimes(pendingTimes)
                            trySend(update)
                        }
                    }
                }
            }
        } finally {
            service.flushRespondTimes(pendingTimes, force = true)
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
            pendingTimes[source.bookSourceUrl] = OnlineBookService.FAILED_RESPOND_TIME_MS
            return BatchTestUpdate(
                sourceUrl = source.bookSourceUrl,
                success = false,
                label = "不兼容 · 异次元加密源",
                doneCount = done.incrementAndGet(),
                totalCount = total
            )
        }

        val reqWebView = LegadoSourceParser.requiresWebView(source)
        // 优先使用书源作者自带的 checkKeyWord，彻底避免硬搜「凡人/海贼」误杀女频、日轻、耽美等垂直好源
        val effectiveKeyword = source.ruleSearch?.checkKeyWord
            ?.substringBefore("::")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: keyword
        val t0 = System.currentTimeMillis()
        val jsBridge = service.buildJsBridge(source)
        val res = withTimeoutOrNull(OnlineBookService.TEST_SOURCE_TIMEOUT_MS) {
            runCatching { service.searchAndExploreEngine.searchSingleSource(source, effectiveKeyword, page = 1, jsBridge = jsBridge) }
        }
        val hits = res?.getOrNull()
        var tocChapters = -1
        var tocHeuristic = false
        var tocFailedMsg: String? = null

        if (verifyToc && !hits.isNullOrEmpty()) {
            var tocErrorReason: String? = null
            val detail = withTimeoutOrNull(OnlineBookService.TOC_VERIFY_TIMEOUT_MS) {
                runCatching {
                    service.contentAndCacheEngine.getBookDetailInternal(hits.first(), source, jsBridge)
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
        val isCleanEmptyHit = res != null && res.isSuccess && hits.isNullOrEmpty() && !reqWebView && jsBridge.lastError.isNullOrBlank()
        val ok = (!hits.isNullOrEmpty() && tocFailedMsg == null) || isCleanEmptyHit
        pendingTimes[source.bookSourceUrl] = if (ok) elapsed else OnlineBookService.FAILED_RESPOND_TIME_MS
        val label = when {
            res == null -> "失败 · 超时"
            res.isFailure -> "失败 · ${res.exceptionOrNull()?.message?.take(18) ?: "异常"}"
            hits.isNullOrEmpty() && reqWebView -> "不兼容 · 需WebView"
            hits.isNullOrEmpty() && !jsBridge.lastError.isNullOrBlank() -> "失败 · JS异常"
            isCleanEmptyHit -> "联通 · 未收录「$effectiveKeyword」· ${elapsed}ms"
            tocFailedMsg == "需WebView" -> "不兼容 · 需WebView"
            tocFailedMsg != null -> "失败 · $tocFailedMsg"
            verifyToc && tocChapters > 0 && tocHeuristic -> "可用 · ${tocChapters}章(兜底) · ${elapsed}ms"
            verifyToc && tocChapters > 0 -> "可用 · ${tocChapters}章 · ${elapsed}ms"
            else -> "可用 · ${hits!!.size} 条 · ${elapsed}ms"
        }
        return BatchTestUpdate(
            sourceUrl = source.bookSourceUrl,
            success = ok,
            label = label,
            doneCount = done.incrementAndGet(),
            totalCount = total
        )
    }
}
