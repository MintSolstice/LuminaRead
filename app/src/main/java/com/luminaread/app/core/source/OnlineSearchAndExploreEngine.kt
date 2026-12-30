package com.luminaread.app.core.source

import com.luminaread.app.core.model.BookSourceRule
import com.luminaread.app.core.model.OnlineBookItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import org.jsoup.Jsoup
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 流式并发搜书、榜单验货换源与精选发现频道内部引擎。
 * 由 [OnlineBookService] 门面统一暴露公开 API。
 */
internal class OnlineSearchAndExploreEngine(
    private val service: OnlineBookService
) {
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
            val cached = synchronized(service.directSearchCacheLock) {
                service.directSearchCache[cacheKey]?.takeIf { System.currentTimeMillis() - it.first <= OnlineBookService.DIRECT_SEARCH_CACHE_TTL_MS }?.second
            }
            if (cached != null) {
                trySend(cached)
                return@channelFlow
            }
        }
        if (forceRefresh) service.clearSessionCircuitBreaker()

        // 解析「书名 作者」空格组合查询：主词发给书源接口，副词用于本地精准过滤与置顶加权
        val (requestKw, filterTokens) = OnlineBookService.parseCompositeSearchQuery(kw)
        val summaries = if (sourceUrls.isNullOrEmpty()) {
            service.bookSourceDao.getEnabledSummariesByType(bookSourceType).filter { src ->
                sourceGroup.isNullOrBlank() || src.bookSourceGroup?.contains(sourceGroup, ignoreCase = true) == true
            }
        } else {
            val allowed = sourceUrls.toSet()
            service.bookSourceDao.getAllSummaries().filter { it.enabled && it.bookSourceUrl in allowed }
        }
        // 持久健康分统一排序（全量不漏源）：非WebView -> 健康分(金牌≥5/正常/异常<0) -> 纯规则优先于重JS -> 实测速度 -> 权重 -> 顺序
        val targets = summaries.sortedWith(
            compareBy(
                { if (it.requiresWebViewFlag != 0) 1 else 0 },
                { src ->
                    when {
                        service.goldSourceUrls.containsKey(src.bookSourceUrl) || src.healthScore >= 5 -> 0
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

        val workerCount = OnlineBookService.SEARCH_CONCURRENCY.coerceAtMost(total)
        val cursor = AtomicInteger(0)
        val finished = AtomicInteger(0)
        val matched = AtomicInteger(0)
        val lowerKw = kw.lowercase()
        val pendingTimes = ConcurrentHashMap<String, Long>()
        val pendingHealth = ConcurrentHashMap<String, Int>()
        val prefetchedRules = ConcurrentHashMap<String, BookSourceRule>()
        val resultChannel = Channel<Pair<BookSourceRule, List<OnlineBookItem>>>(Channel.UNLIMITED)

        // 先缓存优先预热首批 80 条书源规则到内存，热命中直接 0ms 零 SQLite I/O
        service.resolveSourcesBatchBySummaries(targets.take(80)).forEach { prefetchedRules[it.bookSourceUrl] = it }

        val producerJob = launch(Dispatchers.IO) {
            // 后台按批继续预热后续书源规则
            val prefetchJob = if (targets.size > 80) {
                launch(Dispatchers.IO) {
                    targets.drop(80).chunked(60).forEach { chunk ->
                        service.resolveSourcesBatchBySummaries(chunk).forEach {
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
                                if (service.isSessionCircuitOpen(summary.bookSourceUrl)) {
                                    resultChannel.trySend(
                                        BookSourceRule(summary.bookSourceUrl, summary.bookSourceName) to emptyList()
                                    )
                                    continue
                                }
                                val source = prefetchedRules.remove(summary.bookSourceUrl)
                                    ?: service.resolveSource(summary.bookSourceUrl)
                                if (source == null) {
                                    resultChannel.trySend(
                                        BookSourceRule(summary.bookSourceUrl, summary.bookSourceName) to emptyList()
                                    )
                                    continue
                                }
                                val t0 = System.currentTimeMillis()
                                val hitResult = withTimeoutOrNull(OnlineBookService.SINGLE_SOURCE_TIMEOUT_MS) {
                                    runCatching {
                                        searchSingleSource(
                                            source = source,
                                            keyword = requestKw,
                                            page = page,
                                            httpClient = service.searchClient,
                                            maxBodyBytes = OnlineBookService.SEARCH_MAX_BODY_BYTES
                                        )
                                    }
                                }
                                val hits = hitResult?.getOrNull()
                                if (hits != null && hits.isNotEmpty()) {
                                    service.sessionNetworkFails.remove(source.bookSourceUrl)
                                    val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                                    pendingTimes[source.bookSourceUrl] = elapsed
                                    pendingHealth[source.bookSourceUrl] = (pendingHealth[source.bookSourceUrl] ?: 0) + 1
                                    matched.incrementAndGet()
                                    resultChannel.trySend(source to hits)
                                } else {
                                    if (hitResult == null || hitResult.isFailure) {
                                        pendingTimes[source.bookSourceUrl] = OnlineBookService.FAILED_RESPOND_TIME_MS
                                        pendingHealth[source.bookSourceUrl] = (pendingHealth[source.bookSourceUrl] ?: 0) - 2
                                        service.recordSessionNetworkFail(source.bookSourceUrl)
                                    } else {
                                        service.sessionNetworkFails.remove(source.bookSourceUrl)
                                    }
                                    resultChannel.trySend(source to emptyList())
                                }
                                service.flushRespondTimes(pendingTimes)
                                service.flushHealthScores(pendingHealth)
                            }
                        }
                    }
                }
            } finally {
                prefetchJob?.cancel()
                service.flushRespondTimes(pendingTimes, force = true)
                service.flushHealthScores(pendingHealth, force = true)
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
                    if (service.isBetterSource(source, existing.first)) {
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
            if (isFirstHit || doneCount == total || (now - lastEmitMs >= OnlineBookService.STREAM_EMIT_INTERVAL_MS && (changed || doneCount % 5 == 0))) {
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
            synchronized(service.directSearchCacheLock) {
                service.directSearchCache[cacheKey] = System.currentTimeMillis() to finalSnap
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
            val cachedSnap = synchronized(service.verifiedMatchCacheLock) {
                val entry = service.verifiedMatchCache[matchCacheKey]
                if (entry != null && System.currentTimeMillis() - entry.first <= OnlineBookService.VERIFIED_MATCH_CACHE_TTL_MS && entry.second.verifiedCount > 0) {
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

        val allEnabled = service.bookSourceDao.getEnabledSummariesByType(target.mediaType)
            .sortedWith(
                compareBy(
                    { if (it.requiresWebViewFlag != 0) 1 else 0 },
                    { src ->
                        when {
                            service.goldSourceUrls.containsKey(src.bookSourceUrl) || src.healthScore >= 5 -> 0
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

        service.resolveSourcesBatchBySummaries(remaining.take(80)).forEach {
            prefetchedRules[it.bookSourceUrl] = it
        }

        fun buildSnapshot(isComplete: Boolean): VerifiedSourceMatchSnapshot {
            val reconciled = SourceMatchQualityPolicy.reconcileCandidates(
                rawCandidates = candidateMap.values,
                mediaType = target.mediaType,
                isComplete = isComplete
            )
            greenCount.set(reconciled.qualifiedQuotaCount)
            val scannedNow = scanned.get().coerceAtMost(total)
            val nextOff = (startOffset + cursor.get()).coerceAtMost(total)
            val paused = quotaReached.get() && nextOff < total
            return VerifiedSourceMatchSnapshot(
                candidates = reconciled.orderedCandidates,
                scannedSources = scannedNow,
                totalSources = total,
                verifiedCount = reconciled.visibleVerifiedCount,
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
                repeat(OnlineBookService.VERIFY_CONCURRENCY) {
                    launch(Dispatchers.IO) {
                        for ((source, item, score) in verifyChannel) {
                            if (quotaReached.get() || greenCount.get() >= targetGreenCount) {
                                quotaReached.set(true)
                                break
                            }
                            val key = "${item.sourceUrl}::${item.bookUrl}"
                            val t0 = System.currentTimeMillis()
                            val verified = withTimeoutOrNull(OnlineBookService.VERIFY_SOURCE_TIMEOUT_MS) {
                                runCatching {
                                    val jsBridge = service.buildJsBridge(source)
                                    // 极速验货：目录仅抓第 1 页（多页目录标记 tocIncomplete，点击进入详情后再静默补全，兼顾秒出与完整目录）
                                    val detail = service.contentAndCacheEngine.getBookDetailInternal(
                                        book = item,
                                        source = source,
                                        sessionJsBridge = jsBridge,
                                        maxTocPages = 1,
                                        httpClient = service.verifyClient
                                    )
                                    val realChapters = detail.chapters.filterNot { it.isVolume }
                                    if (realChapters.isEmpty()) {
                                        throw IllegalStateException(detail.diagnosticReason ?: "目录为空（0章）")
                                    }
                                    val firstCh = realChapters.first()
                                    val sampleInfo: String
                                    if (target.mediaType == 2) {
                                        val imgs = service.contentAndCacheEngine.fetchComicChapterPagesInternal(
                                            source = source,
                                            chapter = firstCh,
                                            jsBridge = jsBridge,
                                            maxPages = 1,
                                            httpClient = service.verifyClient
                                        )
                                        if (imgs.isEmpty()) throw IllegalStateException("首话未提取到漫画图片")
                                        sampleInfo = "首话实测 ${imgs.size} 张图"
                                    } else {
                                        var sampleCh = firstCh
                                        var chRes = service.contentAndCacheEngine.fetchChapterLiveResult(
                                            source = source,
                                            chapter = sampleCh,
                                            jsBridge = jsBridge,
                                            maxPages = 1,
                                            httpClient = service.verifyClient
                                        )
                                        var body = chRes.text
                                        var quality = ChapterQualityChecker.evaluate(sampleCh.title, body)
                                        // 首章若是短序言/楔子（<80字），自动补抽第 2 章验货，避免误杀精品出版源与短序章源
                                        if ((body.length < 80 || !quality.isHealthy) && realChapters.size >= 2) {
                                            sampleCh = realChapters[1]
                                            chRes = service.contentAndCacheEngine.fetchChapterLiveResult(
                                                source = source,
                                                chapter = sampleCh,
                                                jsBridge = jsBridge,
                                                maxPages = 1,
                                                httpClient = service.verifyClient
                                            )
                                            body = chRes.text
                                            quality = ChapterQualityChecker.evaluate(sampleCh.title, body)
                                        }
                                        if (body.length < 80 || !quality.isHealthy) {
                                            throw IllegalStateException("正文异常或疑似防盗占位")
                                        }
                                        // 冲突防护：仅当无分页续页时才写入阅读正文缓存，避免半章缓存污染阅读页
                                        if (!chRes.hasMorePages) {
                                            val bookId = service.computeOnlineBookId(detail.item)
                                            service.memoryChapterCache["$bookId:${sampleCh.index}:${sampleCh.url}"] = body
                                        }
                                        val sourceTitleTag = if (detail.item.name.isNotBlank() &&
                                            detail.item.name.trim() != target.title.trim()
                                        ) "源名「${detail.item.name.take(10)}」· " else ""
                                        sampleInfo = "${sourceTitleTag}实测 ${body.length} 字"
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
                                        tocIncomplete = detail.tocIncomplete,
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
                                service.goldSourceUrls[source.bookSourceUrl] = System.currentTimeMillis()
                                service.sessionNetworkFails.remove(source.bookSourceUrl)
                                pendingHealth[source.bookSourceUrl] = (pendingHealth[source.bookSourceUrl] ?: 0) + 5
                                // 按动态完整度淘汰残缺源并合并同名镜像后，再计算真正有效的完整绿源配额；
                                // 残缺 50 章源绝不占坑触发早停，引擎自动继续深挖真正完整的千章好源！
                                val reconciledNow = SourceMatchQualityPolicy.reconcileCandidates(
                                    rawCandidates = candidateMap.values,
                                    mediaType = target.mediaType,
                                    isComplete = false
                                )
                                val nowGreen = reconciledNow.qualifiedQuotaCount
                                greenCount.set(nowGreen)
                                updateSignal.trySend(Unit)
                                if (nowGreen >= targetGreenCount && quotaReached.compareAndSet(false, true)) {
                                    // 凑够高完整度绿源即刻硬刹：立即取消剩余在途搜索与验货 HTTP 请求，零空转省电省流量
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
                        service.resolveSourcesBatchBySummaries(chunk).forEach {
                            prefetchedRules[it.bookSourceUrl] = it
                        }
                    }
                }
            } else null
            try {
                coroutineScope {
                    repeat(OnlineBookService.SEARCH_CONCURRENCY.coerceAtMost(remaining.size)) {
                        launch(Dispatchers.IO) {
                            while (!quotaReached.get()) {
                                val idx = cursor.getAndIncrement()
                                if (idx >= remaining.size) break
                                val summary = remaining[idx]
                                if (service.isSessionCircuitOpen(summary.bookSourceUrl)) {
                                    val done = scanned.incrementAndGet()
                                    if (done % 8 == 0) updateSignal.trySend(Unit)
                                    continue
                                }
                                val source = prefetchedRules.remove(summary.bookSourceUrl)
                                    ?: service.resolveSource(summary.bookSourceUrl)
                                if (source != null) {
                                    val t0 = System.currentTimeMillis()
                                    val hitRes = withTimeoutOrNull(OnlineBookService.SINGLE_SOURCE_TIMEOUT_MS) {
                                        runCatching {
                                            searchSingleSource(
                                                source = source,
                                                keyword = searchKw,
                                                page = 1,
                                                httpClient = service.searchClient,
                                                maxBodyBytes = OnlineBookService.SEARCH_MAX_BODY_BYTES,
                                                titleFilter = { name -> BookMatchScorer.isLooseTitleCandidate(target.title, name) }
                                            )
                                        }
                                    }
                                    val hits = hitRes?.getOrNull()
                                    if (!hits.isNullOrEmpty()) {
                                        service.sessionNetworkFails.remove(source.bookSourceUrl)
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
                                        pendingTimes[source.bookSourceUrl] = OnlineBookService.FAILED_RESPOND_TIME_MS
                                        pendingHealth[source.bookSourceUrl] = (pendingHealth[source.bookSourceUrl] ?: 0) - 2
                                        service.recordSessionNetworkFail(source.bookSourceUrl)
                                    } else {
                                        service.sessionNetworkFails.remove(source.bookSourceUrl)
                                    }
                                    service.flushRespondTimes(pendingTimes)
                                    service.flushHealthScores(pendingHealth)
                                }
                                val done = scanned.incrementAndGet()
                                if (done % 4 == 0) updateSignal.trySend(Unit)
                            }
                        }
                    }
                }
            } finally {
                prefetchJob?.cancel()
                service.flushRespondTimes(pendingTimes, force = true)
                service.flushHealthScores(pendingHealth, force = true)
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
            synchronized(service.verifiedMatchCacheLock) {
                service.verifiedMatchCache[matchCacheKey] = System.currentTimeMillis() to finalSnapshot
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
        val rawTitle = title.trim()
        val searchKeyword = rawTitle
            .replace(Regex("[《》【】]"), "")
            .replace(Regex("[\\(\\[（【]\\s*(?:精校版?|校对版?|无删减版?|完整版?|修正版?|全本|完结|全集)\\s*[\\)\\]）】]$"), "")
            .trim()
            .ifBlank { rawTitle }
        val normTitle = com.luminaread.app.core.sync.BookFingerprintMatcher.cleanTitleForMatch(rawTitle)
        val normAuthor = com.luminaread.app.core.sync.BookFingerprintMatcher.cleanAuthorForMatch(author)
        val collected = mutableListOf<OnlineBookItem>()
        searchBooksStreaming(
            keyword = searchKeyword,
            bookSourceType = mediaType,
            exactMatchOnly = false
        ).collect { snap ->
            val flattened = mutableListOf<OnlineBookItem>()
            for (primary in snap.books) {
                val matchTitle = com.luminaread.app.core.sync.BookFingerprintMatcher.cleanTitleForMatch(primary.name)
                val titleOk = matchTitle.isNotEmpty() && normTitle.isNotEmpty() &&
                    (matchTitle == normTitle || matchTitle.contains(normTitle) || normTitle.contains(matchTitle))
                if (!titleOk) continue
                val matchAuthor = com.luminaread.app.core.sync.BookFingerprintMatcher.cleanAuthorForMatch(primary.author)
                val authorOk = normAuthor.isEmpty() || matchAuthor.isEmpty() ||
                    matchAuthor.contains(normAuthor) || normAuthor.contains(matchAuthor)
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
        val sourceSpeedMap = service.bookSourceDao.getAllSummaries().associateBy({ it.bookSourceUrl }, { it.respondTime })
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
                        withTimeoutOrNull(OnlineBookService.EXPLORE_TIMEOUT_MS) {
                            runCatching {
                                val src = service.resolveSource(cat.sourceUrl) ?: return@runCatching emptyList()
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

    suspend fun searchBooks(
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
        val summaryCandidates = service.bookSourceDao.getEnabledSummariesByType(bookSourceType)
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
            .take(OnlineBookService.MAX_EXPLORE_PROBE_SOURCES * 2)
        if (summaryCandidates.isEmpty()) {
            trySend(ExploreFeedResult(emptyList(), emptyList(), emptyList()))
            return@channelFlow
        }

        val loadedRules = service.resolveSourcesBatch(summaryCandidates.map { it.bookSourceUrl })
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
            .take(OnlineBookService.MAX_EXPLORE_PROBE_SOURCES)

        val ordered = orderedCandidates.mapNotNull { src ->
            val cats = OnlineBookService.parseExploreCategories(src, jsBridgeFactory = { service.buildJsBridge(src) })
            if (cats.isEmpty()) null else src to cats
        }
        if (ordered.isEmpty()) {
            trySend(ExploreFeedResult(emptyList(), emptyList(), emptyList()))
            return@channelFlow
        }

        // 解除分类截断：先聚合全部候选源分类（单源最多 50 条，总池最多 400 条），让一级/二级菜单瞬时显现
        val allPooledCategories = ordered
            .flatMap { (_, cats) -> cats.take(OnlineBookService.MAX_CATEGORIES_PER_SOURCE) }
            .distinctBy { it.sourceUrl to it.urlTemplate }
            .take(OnlineBookService.MAX_TOTAL_EXPLORE_CATEGORIES)
        trySend(ExploreFeedResult(emptyList(), allPooledCategories, emptyList()))

        val workerCount = OnlineBookService.EXPLORE_PROBE_CONCURRENCY.coerceAtMost(ordered.size)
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
                                val bestCat = OnlineBookService.pickBestRankCategory(cats)
                                val t0 = System.currentTimeMillis()
                                val list = withTimeoutOrNull(OnlineBookService.EXPLORE_TIMEOUT_MS) {
                                    runCatching { fetchExploreBooksInternal(src, bestCat.urlTemplate, page).take(12) }.getOrNull()
                                }
                                if (!list.isNullOrEmpty()) {
                                    val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                                    pendingTimes[src.bookSourceUrl] = elapsed
                                    workingCount.incrementAndGet()
                                    ch.trySend(Triple(src, cats.take(OnlineBookService.MAX_CATEGORIES_PER_SOURCE), list))
                                } else {
                                    pendingTimes[src.bookSourceUrl] = OnlineBookService.FAILED_RESPOND_TIME_MS
                                }
                                service.flushRespondTimes(pendingTimes)
                            }
                        }
                    }
                }
            } finally {
                service.flushRespondTimes(pendingTimes, force = true)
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
                .take(OnlineBookService.MAX_TOTAL_EXPLORE_CATEGORIES)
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
        val source = service.resolveSource(category.sourceUrl) ?: return@withContext emptyList()
        withTimeoutOrNull(OnlineBookService.EXPLORE_TIMEOUT_MS) {
            runCatching { fetchExploreBooksInternal(source, category.urlTemplate, page) }.getOrDefault(emptyList())
        } ?: emptyList()
    }

    internal suspend fun searchSingleSource(
        source: BookSourceRule,
        keyword: String,
        page: Int,
        jsBridge: RhinoJsBridge = service.buildJsBridge(source),
        httpClient: OkHttpClient = service.sourceClient,
        maxBodyBytes: Int = 0,
        titleFilter: ((String) -> Boolean)? = null
    ): List<OnlineBookItem> {
        val searchUrlTemplate = source.searchUrl?.trim().orEmpty()
        val searchRule = source.ruleSearch ?: return emptyList()
        if (searchUrlTemplate.isEmpty() || searchRule.bookList.isNullOrBlank()) return emptyList()

        val resolvedTemplate = service.resolveDynamicUrlTemplate(searchUrlTemplate, keyword, page, source, jsBridge)
            ?: return emptyList()
        val response = service.executeTemplatedRequestSuspend(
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

    internal suspend fun fetchExploreBooksInternal(
        source: BookSourceRule,
        urlTemplate: String,
        page: Int,
        jsBridge: RhinoJsBridge = service.buildJsBridge(source)
    ): List<OnlineBookItem> {
        val exRule = source.ruleExplore
        val sRule = source.ruleSearch
        val listRule = exRule?.bookList?.takeIf { it.isNotBlank() } ?: sRule?.bookList ?: return emptyList()

        val resolvedTemplate = service.resolveDynamicUrlTemplate(urlTemplate, "", page, source, jsBridge)
            ?: return emptyList()
        val response = service.executeTemplatedRequestSuspend(resolvedTemplate, keyword = "", page = page, source = source)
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
        jsBridge: RhinoJsBridge = service.buildJsBridge(source),
        titleFilter: ((String) -> Boolean)? = null
    ): List<OnlineBookItem> {
        val analyzer = RuleAnalyzer(
            content = body,
            baseUrl = finalUrl,
            source = source,
            jsBridge = jsBridge,
            httpFetcher = { url -> service.fetchText(url, source).orEmpty() }
        )
        val elements = analyzer.getElements(listRule)
        val out = mutableListOf<OnlineBookItem>()
        for (el in elements) {
            val itemAnalyzer = RuleAnalyzer(
                content = el,
                baseUrl = finalUrl,
                source = source,
                jsBridge = jsBridge,
                httpFetcher = { url -> service.fetchText(url, source).orEmpty() }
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
                    author = service.cleanAuthor(itemAnalyzer.getString(authorRule)),
                    kind = itemAnalyzer.getString(kindRule).ifBlank { null },
                    latestChapter = itemAnalyzer.getString(lastChapterRule).ifBlank { null },
                    intro = OnlineBookService.cleanIntroText(itemAnalyzer.getString(introRule)).ifBlank { null },
                    coverUrl = OnlineBookService.extractInlineUrlHeaders(rawCover, source.bookSourceUrl).first.ifBlank { null },
                    wordCount = itemAnalyzer.getString(wordCountRule).ifBlank { null },
                    bookSourceType = source.bookSourceType
                )
            )
        }
        return out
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
                    // v3.3.0 慢源/劣质源自动沉底：连续超时或负权重源排到最后
                    { (src, _) -> if (src.weight < 0 || src.respondTime >= 8_000L) 1 else 0 },
                    // 同名聚合择优：有高清封面 + 有最新章节信息显著优先
                    { (_, item) ->
                        val hasCover = !item.coverUrl.isNullOrBlank()
                        val hasLatest = !item.latestChapter.isNullOrBlank()
                        when {
                            hasCover && hasLatest -> 0
                            hasCover -> 1
                            hasLatest -> 2
                            else -> 3
                        }
                    },
                    { (_, item) -> -item.alternateSources.size },
                    { (src, _) -> -src.weight },
                    { (src, _) -> src.respondTime.coerceAtLeast(0L) }
                )
            )
            .map { it.second }
    }

    private fun interleaveAndDedup(buckets: List<List<OnlineBookItem>>): List<OnlineBookItem> =
        OnlineBookService.interleaveAndRankByConsensus(buckets)
}
