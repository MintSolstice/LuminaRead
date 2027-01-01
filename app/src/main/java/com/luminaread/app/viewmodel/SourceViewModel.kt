package com.luminaread.app.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.core.model.BookSourceSummary
import com.luminaread.app.core.model.OnlineBookDetail
import com.luminaread.app.core.model.OnlineBookItem
import com.luminaread.app.core.source.CachedExploreCategory
import com.luminaread.app.core.source.CachedExplorePayload
import com.luminaread.app.core.source.ExploreCategory
import com.luminaread.app.core.source.ExploreCategoryNormalizer
import com.luminaread.app.core.source.MainstreamRankBook
import com.luminaread.app.core.source.VerifiedSourceCandidate
import com.luminaread.app.core.source.SourceImportOutcome
import com.luminaread.app.core.source.toSummary
import com.luminaread.app.data.db.BookEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

class SourceViewModel(
    private val appContext: Context,
    private val services: AppServices
) : ViewModel() {

    private val bookSourceDao = services.container.database.bookSourceDao()
    private val bookDao = services.container.database.bookDao()
    private val subscriptionDao = services.container.database.sourceSubscriptionDao()

    private val _uiState = MutableStateFlow(SourceUiState())
    val uiState: StateFlow<SourceUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null
    private var exploreJob: Job? = null
    private var rankJob: Job? = null
    private var bookstoreJob: Job? = null
    private var metaSearchJob: Job? = null
    private var rankMatchJob: Job? = null
    private var detailJob: Job? = null
    private var batchTestJob: Job? = null
    private var downloadJob: Job? = null
    private var diagnosticJob: Job? = null
    private var didAutoLoadExplore = false
    private var hasTabActivatedOnce = false

    fun ensureInitialNetworkLoaded() {
        if (hasTabActivatedOnce) return
        hasTabActivatedOnce = true
        val initStore = services.mainstreamBookstoreService.defaultPlatform(0)
        val initTab = initStore.allTabs.first()
        loadBookstoreFirstPage(
            platformId = initStore.id,
            tabId = initTab.id,
            isRank = initTab.isRank,
            regionId = initStore.regions.firstOrNull()?.id.orEmpty(),
            statusId = initStore.statuses.firstOrNull()?.id.orEmpty(),
            sortId = initStore.sorts.firstOrNull()?.id.orEmpty(),
            forceRefresh = false
        )
        if (!didAutoLoadExplore && _uiState.value.sources.any { it.enabled }) {
            didAutoLoadExplore = true
            loadExploreFeed(forceRefresh = false)
        }
        // 订阅到期自动同步推迟至用户首次真实进入「书源」Tab，守住纯本地阅读冷启动零网络请求
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                services.onlineBookService.syncAllSubscriptions(onlyDueAutoSync = true)
            }
        }
    }

    init {
        viewModelScope.launch {
            var isFirstEmission = true
            bookSourceDao.observeAllSummaries()
                .map { rows -> rows.map { it.toSummary() } }
                .flowOn(Dispatchers.IO)
                .conflate()
                .collect { summaries ->
                    _uiState.update { state ->
                        state.copy(sources = summaries)
                    }
                    if (hasTabActivatedOnce && !didAutoLoadExplore && summaries.any { it.enabled }) {
                        didAutoLoadExplore = true
                        loadExploreFeed(forceRefresh = false)
                    }
                    if (isFirstEmission) {
                        isFirstEmission = false
                    } else {
                        delay(120L)
                    }
                }
        }
        viewModelScope.launch {
            subscriptionDao.observeAll().collect { subs ->
                _uiState.update { it.copy(subscriptions = subs) }
            }
        }
        viewModelScope.launch {
            services.globalDownloadManager.state.collect { g ->
                _uiState.update {
                    it.copy(
                        downloadState = DownloadTaskState(
                            isDownloading = g.isDownloading,
                            bookKey = g.bookKey ?: g.completedBookKey,
                            bookTitle = g.bookTitle,
                            current = g.current,
                            total = g.total,
                            chapterTitle = g.chapterTitle,
                            completedBookId = g.completedBookId,
                            completedBookTitle = g.completedBookTitle
                        )
                    )
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                bootstrapPreloadedSourcesIfPresent()
            }
        }
        viewModelScope.launch {
            services.container.readerPreferences.globalConfigFlow.collect { cfg ->
                val history = runCatching {
                    Json.decodeFromString<List<String>>(cfg.searchHistoryJson)
                }.getOrDefault(emptyList())
                _uiState.update { it.copy(searchHistory = history) }
            }
        }
    }

    fun selectGroup(group: String?) {
        _uiState.update { it.copy(selectedGroup = group) }
    }

    fun setManageSearchQuery(query: String) {
        _uiState.update { it.copy(manageSearchQuery = query) }
    }

    private fun handlePostImportSwitch(
        totalCount: Int,
        comicCount: Int,
        prefix: String,
        skippedEncryptedCount: Int = 0
    ) {
        val currentMedia = _uiState.value.sourceMediaType
        val allComic = totalCount > 0 && comicCount == totalCount
        val allNovel = totalCount > 0 && comicCount == 0
        val comicNote = when {
            comicCount > 0 && comicCount < totalCount -> "（小说 ${totalCount - comicCount} / 漫画 $comicCount）"
            allComic -> "（漫画源）"
            else -> ""
        }
        val encNote = if (skippedEncryptedCount > 0) "，已过滤 $skippedEncryptedCount 条异次元加密源" else ""
        if (allComic && currentMedia != 2) {
            _uiState.update {
                it.copy(
                    isImportingUrl = false,
                    toastMessage = "$prefix $totalCount 个漫画源$encNote，已自动切换至漫画频道"
                )
            }
            setSourceMediaType(2)
        } else if (allNovel && currentMedia == 2) {
            _uiState.update {
                it.copy(
                    isImportingUrl = false,
                    toastMessage = "$prefix $totalCount 个小说源$encNote，可切回小说频道查看"
                )
            }
            loadExploreFeed(forceRefresh = true)
        } else {
            _uiState.update {
                it.copy(
                    isImportingUrl = false,
                    toastMessage = "$prefix $totalCount 个书源$comicNote$encNote"
                )
            }
            loadExploreFeed(forceRefresh = true)
        }
    }

    fun importSourcesFromJson(json: String) {
        if (json.isBlank()) {
            _uiState.update { it.copy(toastMessage = "内容为空，请粘贴或选择有效的书源 JSON") }
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                services.onlineBookService.importSourcesFromJsonWithStats(json)
            }
            result.onSuccess { imported ->
                handlePostImportSwitch(
                    totalCount = imported.totalCount,
                    comicCount = imported.comicCount,
                    prefix = "成功导入",
                    skippedEncryptedCount = imported.skippedEncryptedCount
                )
            }.onFailure { err ->
                _uiState.update { it.copy(toastMessage = "导入失败：${err.message ?: "JSON 格式有误"}") }
            }
        }
    }

    fun importSourcesFromUrl(url: String) {
        val trimmed = url.trim()
        val lower = trimmed.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://") &&
            !lower.startsWith("yuedu://") && !lower.startsWith("legado://")
        ) {
            _uiState.update { it.copy(toastMessage = "请输入 http(s)://、yuedu:// 或 legado:// 链接") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingUrl = true, toastMessage = "正在通过国内镜像智能拉取...") }
            val result = withContext(Dispatchers.IO) {
                services.onlineBookService.importSourcesFromUrlSmart(trimmed)
            }
            result.onSuccess { outcome ->
                when (outcome) {
                    is SourceImportOutcome.Imported -> {
                        withContext(Dispatchers.IO) {
                            services.onlineBookService.upsertSubscription(
                                url = trimmed,
                                importedCount = outcome.totalCount,
                                addedCount = outcome.addedCount,
                                error = null,
                                syncedNow = true
                            )
                        }
                        handlePostImportSwitch(
                            totalCount = outcome.totalCount,
                            comicCount = outcome.comicCount,
                            prefix = if (outcome.updatedCount > 0) {
                                "新增 ${outcome.addedCount} / 更新 ${outcome.updatedCount} 条，共"
                            } else {
                                "成功导入"
                            },
                            skippedEncryptedCount = outcome.skippedEncryptedCount
                        )
                    }
                    is SourceImportOutcome.DiscoveredLinks -> {
                        _uiState.update {
                            it.copy(
                                isImportingUrl = false,
                                discoveredPageTitle = outcome.pageTitle,
                                discoveredLinks = outcome.links,
                                toastMessage = "已从网页嗅探到 ${outcome.links.size} 条书源订阅，请勾选导入"
                            )
                        }
                    }
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isImportingUrl = false,
                        toastMessage = err.message ?: "订阅拉取失败，请检查网络或地址"
                    )
                }
            }
        }
    }

    fun syncSubscription(url: String) {
        if (_uiState.value.isSyncingSubscriptions) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncingSubscriptions = true, toastMessage = "正在同步订阅…") }
            val res = withContext(Dispatchers.IO) { services.onlineBookService.syncSubscription(url) }
            _uiState.update { st ->
                st.copy(
                    isSyncingSubscriptions = false,
                    toastMessage = res.fold(
                        onSuccess = { imp -> "同步成功：新增 ${imp.addedCount}，更新 ${imp.updatedCount}（保留原有停用开关）" },
                        onFailure = { err -> "同步失败：${err.message ?: "请检查网络"}" }
                    )
                )
            }
        }
    }

    fun syncAllSubscriptions() {
        if (_uiState.value.isSyncingSubscriptions) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncingSubscriptions = true, toastMessage = "正在同步全部订阅…") }
            val (okCount, added) = withContext(Dispatchers.IO) {
                services.onlineBookService.syncAllSubscriptions(onlyDueAutoSync = false)
            }
            _uiState.update { st ->
                st.copy(
                    isSyncingSubscriptions = false,
                    toastMessage = "同步完成：成功 $okCount 条，新增 $added 个书源"
                )
            }
        }
    }

    fun toggleSubscriptionAutoSync(url: String, autoSync: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            subscriptionDao.setAutoSync(url, autoSync)
        }
    }

    fun deleteSubscription(url: String) {
        viewModelScope.launch(Dispatchers.IO) {
            subscriptionDao.deleteByUrl(url)
        }
        _uiState.update { it.copy(toastMessage = "已移除订阅记录（已导入的书源保留）") }
    }

    fun dismissDiscoveredLinks() {
        _uiState.update { it.copy(discoveredLinks = emptyList(), discoveredPageTitle = "") }
    }

    fun importSelectedDiscoveredLinks(urls: List<String>) {
        if (urls.isEmpty()) return
        dismissDiscoveredLinks()
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingUrl = true, toastMessage = "正在批量导入 ${urls.size} 条订阅...") }
            var total = 0
            var totalComic = 0
            var totalSkippedEnc = 0
            var okLinks = 0
            for (u in urls) {
                val res = withContext(Dispatchers.IO) {
                    services.onlineBookService.importSourcesFromUrlSmart(u)
                }
                val outcome = res.getOrNull()
                if (outcome is SourceImportOutcome.Imported) {
                    total += outcome.totalCount
                    totalComic += outcome.comicCount
                    totalSkippedEnc += outcome.skippedEncryptedCount
                    okLinks++
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val subName = u.substringAfterLast('/').substringBefore('?').ifBlank { "网页嗅探订阅" }
                            subscriptionDao.upsert(
                                com.luminaread.app.data.db.SourceSubscriptionEntity(
                                    url = u,
                                    name = subName,
                                    lastImportedCount = outcome.totalCount,
                                    lastSyncedAt = System.currentTimeMillis()
                                )
                            )
                        }
                    }
                }
            }
            if (okLinks > 0) {
                handlePostImportSwitch(
                    totalCount = total,
                    comicCount = totalComic,
                    prefix = "已导入（成功 $okLinks/${urls.size} 条）",
                    skippedEncryptedCount = totalSkippedEnc
                )
            } else {
                _uiState.update {
                    it.copy(
                        isImportingUrl = false,
                        toastMessage = "所选链接均未返回有效明文 JSON，请换一条试试"
                    )
                }
            }
        }
    }

    fun toggleSourceType(source: BookSourceSummary) {
        val next = if (source.bookSourceType == 2) 0 else 2
        viewModelScope.launch(Dispatchers.IO) {
            services.onlineBookService.setSourceType(source.bookSourceUrl, next)
        }
        _uiState.update {
            it.copy(toastMessage = "已将「${source.bookSourceName}」切换为${if (next == 2) "漫画源" else "小说源"}")
        }
    }

    fun setExactMatchOnly(enabled: Boolean) {
        _uiState.update { it.copy(exactMatchOnly = enabled) }
    }

    fun setSearchSourceGroup(group: String?) {
        _uiState.update { it.copy(searchSourceGroup = group) }
    }

    fun clearSearchHistory() {
        viewModelScope.launch {
            services.container.readerPreferences.updateGlobalConfig {
                it.copy(searchHistoryJson = "[]")
            }
        }
    }

    private fun recordSearchHistory(keyword: String) {
        val clean = keyword.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            services.container.readerPreferences.updateGlobalConfig { cfg ->
                val list = runCatching {
                    Json.decodeFromString<MutableList<String>>(cfg.searchHistoryJson)
                }.getOrDefault(mutableListOf())
                list.removeAll { it.equals(clean, ignoreCase = true) }
                list.add(0, clean)
                val trimmed = list.take(12)
                cfg.copy(searchHistoryJson = Json.encodeToString(trimmed))
            }
        }
    }

    fun importSourcesFromFileUri(uri: Uri) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
            }
            if (text.isNullOrBlank()) {
                _uiState.update { it.copy(toastMessage = "无法读取所选 JSON 文件") }
            } else {
                importSourcesFromJson(text)
            }
        }
    }

    fun toggleSourceEnabled(source: BookSourceSummary) {
        viewModelScope.launch(Dispatchers.IO) {
            bookSourceDao.setEnabled(source.bookSourceUrl, !source.enabled)
        }
    }

    fun deleteSource(source: BookSourceSummary) {
        viewModelScope.launch(Dispatchers.IO) {
            services.syncEngine.recordDeletionTombstone(
                com.luminaread.app.core.sync.SyncEntityTypes.SOURCE,
                source.bookSourceUrl
            )
            services.onlineBookService.deleteSourcesByUrls(listOf(source.bookSourceUrl))
        }
        _uiState.update { it.copy(toastMessage = "已删除书源「${source.bookSourceName}」") }
    }

    fun testSource(source: BookSourceSummary, keyword: String? = null) {
        val url = source.bookSourceUrl
        _uiState.update { it.copy(testingUrls = it.testingUrls + url) }
        viewModelScope.launch {
            val start = System.currentTimeMillis()
            val result = withContext(Dispatchers.IO) {
                services.onlineBookService.testSourceByUrl(url, keyword)
            }
            val elapsed = System.currentTimeMillis() - start
            val label = result.fold(
                onSuccess = { list -> "可用 · ${list.size} 条 · ${elapsed}ms" },
                onFailure = { err -> "失败 · ${err.message?.take(20) ?: "超时"}" }
            )
            val failed = result.isFailure || result.getOrNull().isNullOrEmpty()
            _uiState.update {
                it.copy(
                    testingUrls = it.testingUrls - url,
                    testResults = it.testResults + (url to label),
                    failedSourceUrls = if (failed) it.failedSourceUrls + url else it.failedSourceUrls - url
                )
            }
        }
    }

    fun batchTestAllEnabledSources(keyword: String? = null, verifyToc: Boolean = false) {
        if (_uiState.value.isBatchTesting) {
            batchTestJob?.cancel()
            _uiState.update { it.copy(isBatchTesting = false, toastMessage = "已停止批量测速") }
            return
        }
        val mediaType = _uiState.value.sourceMediaType
        val effectiveKeyword = keyword?.takeIf { it.isNotBlank() }
            ?: if (mediaType == 2) "海贼" else "凡人"
        val targetUrls = _uiState.value.sources
            .filter { it.enabled && it.bookSourceType == mediaType }
            .map { it.bookSourceUrl }
        if (targetUrls.isEmpty()) {
            _uiState.update {
                it.copy(toastMessage = if (mediaType == 2) "当前没有已启用的漫画源" else "当前没有已启用的小说源")
            }
            return
        }
        batchTestJob?.cancel()
        _uiState.update {
            it.copy(
                isBatchTesting = true,
                batchTestDone = 0,
                batchTestTotal = targetUrls.size,
                failedSourceUrls = emptySet()
            )
        }
        val localResults = _uiState.value.testResults.toMutableMap()
        val localFailed = mutableSetOf<String>()
        var lastEmitMs = 0L
        batchTestJob = viewModelScope.launch {
            try {
                services.onlineBookService.batchTestSourceUrls(targetUrls, effectiveKeyword, verifyToc = verifyToc).collect { upd ->
                    localResults[upd.sourceUrl] = upd.label
                    if (upd.success) localFailed.remove(upd.sourceUrl) else localFailed.add(upd.sourceUrl)
                    val now = System.currentTimeMillis()
                    if (upd.doneCount == upd.totalCount || now - lastEmitMs >= 150L) {
                        lastEmitMs = now
                        val resultsSnap = HashMap(localResults)
                        val failedSnap = HashSet(localFailed)
                        _uiState.update { st ->
                            st.copy(
                                batchTestDone = upd.doneCount,
                                batchTestTotal = upd.totalCount,
                                testResults = resultsSnap,
                                failedSourceUrls = failedSnap
                            )
                        }
                    }
                }
                val failCount = localFailed.size
                val mediaLabel = if (mediaType == 2) "漫画源" else "小说源"
                val modeLabel = if (verifyToc) "深度体检" else "测速"
                _uiState.update {
                    it.copy(
                        isBatchTesting = false,
                        toastMessage = "${mediaLabel}${modeLabel}完成：可用 ${targetUrls.size - failCount} 个，失效 $failCount 个"
                    )
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    fun retestDisabledSources() {
        if (_uiState.value.isBatchTesting) {
            batchTestJob?.cancel()
            _uiState.update { it.copy(isBatchTesting = false, toastMessage = "已停止复测") }
            return
        }
        val mediaType = _uiState.value.sourceMediaType
        val effectiveKeyword = if (mediaType == 2) "海贼" else "凡人"
        val targetUrls = _uiState.value.sources
            .filter { !it.enabled && it.bookSourceType == mediaType }
            .map { it.bookSourceUrl }
        if (targetUrls.isEmpty()) {
            _uiState.update { it.copy(toastMessage = "当前没有可复测的已停用源") }
            return
        }
        batchTestJob?.cancel()
        val revived = mutableListOf<String>()
        val localResults = _uiState.value.testResults.toMutableMap()
        val localFailed = _uiState.value.failedSourceUrls.toMutableSet()
        var lastEmitMs = 0L
        _uiState.update {
            it.copy(
                isBatchTesting = true,
                batchTestDone = 0,
                batchTestTotal = targetUrls.size
            )
        }
        batchTestJob = viewModelScope.launch {
            try {
                services.onlineBookService.batchTestSourceUrls(targetUrls, effectiveKeyword, verifyToc = false).collect { upd ->
                    if (upd.success) {
                        revived.add(upd.sourceUrl)
                        localFailed.remove(upd.sourceUrl)
                    }
                    localResults[upd.sourceUrl] = upd.label
                    val now = System.currentTimeMillis()
                    if (upd.doneCount == upd.totalCount || now - lastEmitMs >= 150L) {
                        lastEmitMs = now
                        val resultsSnap = HashMap(localResults)
                        val failedSnap = HashSet(localFailed)
                        _uiState.update { st ->
                            st.copy(
                                batchTestDone = upd.doneCount,
                                batchTestTotal = upd.totalCount,
                                testResults = resultsSnap,
                                failedSourceUrls = failedSnap
                            )
                        }
                    }
                }
                if (revived.isNotEmpty()) {
                    services.onlineBookService.setSourcesEnabledByUrls(revived, true)
                }
                _uiState.update {
                    it.copy(
                        isBatchTesting = false,
                        toastMessage = if (revived.isNotEmpty()) {
                            "复测完成：已复活并启用 ${revived.size} 个书源"
                        } else {
                            "复测完成：暂无已停用源恢复可用"
                        }
                    )
                }
                if (revived.isNotEmpty()) loadExploreFeed(forceRefresh = true)
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    fun runSourceDiagnostic(source: BookSourceSummary) {
        diagnosticJob?.cancel()
        _uiState.update {
            it.copy(
                diagnosingSource = source,
                diagnosticReport = null,
                isDiagnosing = true
            )
        }
        diagnosticJob = viewModelScope.launch {
            val report = services.onlineBookService.diagnoseSourceByUrl(source.bookSourceUrl)
            _uiState.update {
                it.copy(
                    diagnosticReport = report,
                    isDiagnosing = false
                )
            }
        }
    }

    fun dismissSourceDiagnostic() {
        diagnosticJob?.cancel()
        diagnosticJob = null
        _uiState.update {
            it.copy(
                diagnosingSource = null,
                diagnosticReport = null,
                isDiagnosing = false
            )
        }
    }

    fun cleanEncryptedSources() {
        viewModelScope.launch {
            val removedUrls = withContext(Dispatchers.IO) {
                val urls = services.onlineBookService.deleteEncryptedSources()
                services.syncEngine.recordDeletionTombstonesBatch(
                    com.luminaread.app.core.sync.SyncEntityTypes.SOURCE,
                    urls
                )
                urls
            }
            _uiState.update {
                it.copy(
                    toastMessage = if (removedUrls.isNotEmpty()) {
                        "已清理 ${removedUrls.size} 条异次元加密不兼容源"
                    } else {
                        "库中未发现异次元加密源"
                    }
                )
            }
        }
    }

    fun reclassifyAllSources() {
        viewModelScope.launch {
            val fixed = withContext(Dispatchers.IO) {
                services.onlineBookService.reclassifyStoredSources()
            }
            _uiState.update {
                it.copy(
                    toastMessage = if (fixed > 0) {
                        "已智能纠正 $fixed 个误分类书源"
                    } else {
                        "所有书源分类已准确，无需调整"
                    }
                )
            }
            if (fixed > 0) loadExploreFeed(forceRefresh = true)
        }
    }

    fun setFilteredSourcesEnabled(urls: List<String>, enabled: Boolean) {
        if (urls.isEmpty()) return
        viewModelScope.launch {
            services.onlineBookService.setSourcesEnabledByUrls(urls, enabled)
            _uiState.update {
                it.copy(toastMessage = if (enabled) "已启用 ${urls.size} 个源" else "已停用 ${urls.size} 个源")
            }
        }
    }

    suspend fun exportSourcesJson(urls: List<String>): String? {
        if (urls.isEmpty()) return null
        return withContext(Dispatchers.IO) {
            val rules = mutableListOf<String>()
            val dao = services.container.database.bookSourceDao()
            urls.distinct().chunked(400).forEach { chunk ->
                dao.getByUrls(chunk).forEach { entity ->
                    val raw = entity.ruleJson.trim()
                    if (raw.startsWith("{") && raw.endsWith("}")) {
                        rules.add(raw)
                    }
                }
            }
            if (rules.isEmpty()) null else "[\n" + rules.joinToString(",\n") + "\n]"
        }
    }

    fun deleteFilteredSources(urls: List<String>) {
        if (urls.isEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                services.syncEngine.recordDeletionTombstonesBatch(
                    com.luminaread.app.core.sync.SyncEntityTypes.SOURCE,
                    urls
                )
                services.onlineBookService.deleteSourcesByUrls(urls)
            }
            _uiState.update { it.copy(selectedGroup = null, toastMessage = "已删除 ${urls.size} 个源") }
        }
    }

    fun disableFailedSources() {
        val urls = _uiState.value.failedSourceUrls
        if (urls.isEmpty()) return
        viewModelScope.launch {
            services.onlineBookService.disableSourcesByUrls(urls)
            _uiState.update {
                it.copy(
                    failedSourceUrls = emptySet(),
                    toastMessage = "已停用 ${urls.size} 个失效书源，下次搜书将飞快"
                )
            }
        }
    }

    fun setSourceMediaType(mediaType: Int) {
        if (_uiState.value.sourceMediaType == mediaType) return
        exploreJob?.cancel()
        searchJob?.cancel()
        rankJob?.cancel()
        bookstoreJob?.cancel()
        metaSearchJob?.cancel()
        rankMatchJob?.cancel()
        detailJob?.cancel()
        val defaultStore = services.mainstreamBookstoreService.defaultPlatform(mediaType)
        val defaultTab = defaultStore.allTabs.first()
        val defaultStoreRegion = defaultStore.regions.firstOrNull()?.id.orEmpty()
        val defaultStoreStatus = defaultStore.statuses.firstOrNull()?.id.orEmpty()
        val defaultStoreSort = defaultStore.sorts.firstOrNull()?.id.orEmpty()
        _uiState.update {
            it.copy(
                sourceMediaType = mediaType,
                selectedGroup = null,
                manageSearchQuery = "",
                searchSourceGroup = null,
                failedSourceUrls = emptySet(),
                selectedBookstorePlatformId = defaultStore.id,
                selectedBookstoreCategoryId = defaultTab.id,
                selectedBookstoreTabIsRank = defaultTab.isRank,
                selectedBookstoreRegionId = defaultStoreRegion,
                selectedBookstoreStatusId = defaultStoreStatus,
                selectedBookstoreSortId = defaultStoreSort,
                bookstoreBooks = emptyList(),
                bookstorePage = 1,
                bookstoreHasMore = false,
                isLoadingBookstore = false,
                isLoadingMoreBookstore = false,
                bookstoreError = null,
                metaSearchResults = emptyList(),
                isMetaSearching = false,
                metaSearchHasQueried = false,
                matchingRankBook = null,
                rankMatchSnapshot = null,
                isMatchingRankBook = false,
                exploreBooks = emptyList(),
                exploreCategories = emptyList(),
                standardChannels = emptyList(),
                explorePrimaryGroups = emptyList(),
                selectedPrimaryGroupId = EXPLORE_ALL_KEY,
                selectedSubChannelId = null,
                selectedExploreCategoryKey = EXPLORE_ALL_KEY,
                activeExploreSourceNames = emptyList(),
                searchResults = emptyList(),
                isSearching = false,
                selectedBookDetail = null
            )
        }
        if (_uiState.value.exploreFeedMode == 0) {
            loadBookstoreFirstPage(
                platformId = defaultStore.id,
                tabId = defaultTab.id,
                isRank = defaultTab.isRank,
                regionId = defaultStoreRegion,
                statusId = defaultStoreStatus,
                sortId = defaultStoreSort,
                forceRefresh = false
            )
        } else {
            loadExploreFeed(forceRefresh = true, page = 1)
        }
    }

    fun setExploreFeedMode(mode: Int) {
        if (_uiState.value.exploreFeedMode == mode) return
        _uiState.update { it.copy(exploreFeedMode = mode) }
        when (mode) {
            0 -> if (_uiState.value.bookstoreBooks.isEmpty()) {
                val st = _uiState.value
                loadBookstoreFirstPage(
                    platformId = st.selectedBookstorePlatformId,
                    tabId = st.selectedBookstoreCategoryId,
                    isRank = st.selectedBookstoreTabIsRank,
                    regionId = st.selectedBookstoreRegionId,
                    statusId = st.selectedBookstoreStatusId,
                    sortId = st.selectedBookstoreSortId,
                    forceRefresh = false
                )
            }
            1 -> if (_uiState.value.exploreBooks.isEmpty()) {
                loadExploreFeed(forceRefresh = false, page = 1)
            }
        }
    }

    /**
     * 可选离线书源包首次静默引导：
     * - 开源仓库默认不含 assets/preloaded_sources.json，此处零开销静默跳过；
     * - 若打包为家庭/离线专属版时放入了该文件，首次启动自动导入并记录标志位，不重复执行。
     */
    private suspend fun bootstrapPreloadedSourcesIfPresent() {
        val prefs = appContext.getSharedPreferences("lumina_bootstrap", Context.MODE_PRIVATE)
        if (prefs.getBoolean("preloaded_sources_v1_done", false)) return
        val jsonText = runCatching {
            appContext.assets.open("preloaded_sources.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull() ?: return
        if (jsonText.isBlank()) return
        val res = services.onlineBookService.importSourcesFromJsonWithStats(jsonText)
        if (res.isSuccess) {
            prefs.edit().putBoolean("preloaded_sources_v1_done", true).apply()
        }
    }

    fun setMetaSearchMode(mode: Int) {
        if (_uiState.value.metaSearchMode == mode) return
        _uiState.update { it.copy(metaSearchMode = mode) }
        val kw = _uiState.value.searchKeyword.trim()
        if (kw.isNotEmpty()) {
            if (mode == 0 && _uiState.value.metaSearchResults.isEmpty() && !_uiState.value.isMetaSearching) {
                searchMainstreamCatalog()
            } else if (mode == 1 && _uiState.value.searchResults.isEmpty() && !_uiState.value.isSearching) {
                searchBooks()
            }
        }
    }

    private var metaSearchToken: Long = 0L

    fun searchMainstreamCatalog() {
        val kw = _uiState.value.searchKeyword.trim()
        if (kw.isEmpty()) return
        metaSearchJob?.cancel()
        val token = ++metaSearchToken
        val mediaType = _uiState.value.sourceMediaType
        recordSearchHistory(kw)
        _uiState.update {
            it.copy(
                metaSearchMode = 0,
                isMetaSearching = true,
                metaSearchHasQueried = true,
                metaSearchResults = emptyList()
            )
        }
        metaSearchJob = viewModelScope.launch {
            try {
                services.mainstreamBookstoreService.searchMainstreamCatalogFlow(kw, mediaType).collect { results ->
                    if (metaSearchToken == token) {
                        _uiState.update { cur ->
                            if (cur.sourceMediaType == mediaType) cur.copy(metaSearchResults = results) else cur
                        }
                    }
                }
            } finally {
                // 使用独立递增 token 判定，绝不因用户途中修改输入框 1 个字而致 isMetaSearching 永久卡死转圈
                if (metaSearchToken == token) {
                    _uiState.update { it.copy(isMetaSearching = false) }
                }
            }
        }
    }

    fun selectBookstorePlatform(platformId: String) {
        val platforms = services.mainstreamBookstoreService.platformsForMedia(_uiState.value.sourceMediaType)
        val platform = platforms.firstOrNull { it.id == platformId } ?: return
        val firstTab = platform.allTabs.firstOrNull() ?: return
        val regionId = platform.regions.firstOrNull()?.id.orEmpty()
        val statusId = platform.statuses.firstOrNull()?.id.orEmpty()
        val sortId = platform.sorts.firstOrNull()?.id.orEmpty()
        loadBookstoreFirstPage(platform.id, firstTab.id, firstTab.isRank, regionId, statusId, sortId, forceRefresh = false)
    }

    fun selectUnifiedMallTab(tabId: String, isRank: Boolean) {
        val st = _uiState.value
        if (st.selectedBookstoreCategoryId == tabId && st.selectedBookstoreTabIsRank == isRank && st.bookstoreBooks.isNotEmpty()) return
        loadBookstoreFirstPage(
            platformId = st.selectedBookstorePlatformId,
            tabId = tabId,
            isRank = isRank,
            regionId = st.selectedBookstoreRegionId,
            statusId = st.selectedBookstoreStatusId,
            sortId = st.selectedBookstoreSortId,
            forceRefresh = false
        )
    }

    fun selectBookstoreRegion(regionId: String) {
        val st = _uiState.value
        if (st.selectedBookstoreRegionId == regionId && st.bookstoreBooks.isNotEmpty()) return
        loadBookstoreFirstPage(
            platformId = st.selectedBookstorePlatformId,
            tabId = st.selectedBookstoreCategoryId,
            isRank = st.selectedBookstoreTabIsRank,
            regionId = regionId,
            statusId = st.selectedBookstoreStatusId,
            sortId = st.selectedBookstoreSortId,
            forceRefresh = false
        )
    }

    fun selectBookstoreStatus(statusId: String) {
        val st = _uiState.value
        if (st.selectedBookstoreStatusId == statusId && st.bookstoreBooks.isNotEmpty()) return
        loadBookstoreFirstPage(
            platformId = st.selectedBookstorePlatformId,
            tabId = st.selectedBookstoreCategoryId,
            isRank = st.selectedBookstoreTabIsRank,
            regionId = st.selectedBookstoreRegionId,
            statusId = statusId,
            sortId = st.selectedBookstoreSortId,
            forceRefresh = false
        )
    }

    fun selectBookstoreSort(sortId: String) {
        val st = _uiState.value
        if (st.selectedBookstoreSortId == sortId && st.bookstoreBooks.isNotEmpty()) return
        loadBookstoreFirstPage(
            platformId = st.selectedBookstorePlatformId,
            tabId = st.selectedBookstoreCategoryId,
            isRank = st.selectedBookstoreTabIsRank,
            regionId = st.selectedBookstoreRegionId,
            statusId = st.selectedBookstoreStatusId,
            sortId = sortId,
            forceRefresh = false
        )
    }

    fun refreshBookstore() {
        val st = _uiState.value
        loadBookstoreFirstPage(
            platformId = st.selectedBookstorePlatformId,
            tabId = st.selectedBookstoreCategoryId,
            isRank = st.selectedBookstoreTabIsRank,
            regionId = st.selectedBookstoreRegionId,
            statusId = st.selectedBookstoreStatusId,
            sortId = st.selectedBookstoreSortId,
            forceRefresh = true
        )
    }

    private fun loadBookstoreFirstPage(
        platformId: String,
        tabId: String,
        isRank: Boolean,
        regionId: String,
        statusId: String,
        sortId: String,
        forceRefresh: Boolean
    ) {
        bookstoreJob?.cancel()
        _uiState.update {
            it.copy(
                selectedBookstorePlatformId = platformId,
                selectedBookstoreCategoryId = tabId,
                selectedBookstoreTabIsRank = isRank,
                selectedBookstoreRegionId = regionId,
                selectedBookstoreStatusId = statusId,
                selectedBookstoreSortId = sortId,
                bookstoreBooks = emptyList(),
                bookstorePage = 1,
                bookstoreHasMore = false,
                isLoadingBookstore = true,
                isLoadingMoreBookstore = false,
                bookstoreError = null
            )
        }
        bookstoreJob = viewModelScope.launch {
            val res = services.mainstreamBookstoreService.fetchUnifiedTabPage(
                platformId = platformId,
                tabId = tabId,
                isRank = isRank,
                regionId = regionId,
                statusId = statusId,
                sortId = sortId,
                page = 1,
                forceRefresh = forceRefresh
            )
            res.onSuccess { pageResult ->
                _uiState.update { st ->
                    if (st.selectedBookstorePlatformId == platformId &&
                        st.selectedBookstoreCategoryId == tabId &&
                        st.selectedBookstoreTabIsRank == isRank &&
                        st.selectedBookstoreRegionId == regionId &&
                        st.selectedBookstoreStatusId == statusId &&
                        st.selectedBookstoreSortId == sortId
                    ) {
                        st.copy(
                            bookstoreBooks = pageResult.books,
                            bookstorePage = 1,
                            bookstoreHasMore = pageResult.hasMore,
                            isLoadingBookstore = false,
                            bookstoreError = null
                        )
                    } else st
                }
            }.onFailure { err ->
                _uiState.update { st ->
                    if (st.selectedBookstorePlatformId == platformId &&
                        st.selectedBookstoreCategoryId == tabId
                    ) {
                        st.copy(
                            isLoadingBookstore = false,
                            bookstoreError = err.message ?: "书城加载失败，请重试"
                        )
                    } else st
                }
            }
        }
    }

    fun loadMoreBookstorePage() {
        val st = _uiState.value
        if (st.selectedBookstoreTabIsRank || st.isLoadingBookstore || st.isLoadingMoreBookstore || !st.bookstoreHasMore) return
        val nextPage = st.bookstorePage + 1
        val platformId = st.selectedBookstorePlatformId
        val tabId = st.selectedBookstoreCategoryId
        val regionId = st.selectedBookstoreRegionId
        val statusId = st.selectedBookstoreStatusId
        val sortId = st.selectedBookstoreSortId
        _uiState.update { it.copy(isLoadingMoreBookstore = true) }
        bookstoreJob = viewModelScope.launch {
            val res = services.mainstreamBookstoreService.fetchUnifiedTabPage(
                platformId = platformId,
                tabId = tabId,
                isRank = false,
                regionId = regionId,
                statusId = statusId,
                sortId = sortId,
                page = nextPage,
                forceRefresh = false
            )
            res.onSuccess { pageResult ->
                _uiState.update { cur ->
                    if (cur.selectedBookstorePlatformId == platformId &&
                        cur.selectedBookstoreCategoryId == tabId &&
                        !cur.selectedBookstoreTabIsRank &&
                        cur.selectedBookstoreRegionId == regionId &&
                        cur.selectedBookstoreStatusId == statusId &&
                        cur.selectedBookstoreSortId == sortId
                    ) {
                        val existingTitles = cur.bookstoreBooks.map { it.title }.toHashSet()
                        val fresh = pageResult.books.filter { existingTitles.add(it.title) }
                        cur.copy(
                            bookstoreBooks = cur.bookstoreBooks + fresh,
                            bookstorePage = nextPage,
                            bookstoreHasMore = pageResult.hasMore && fresh.isNotEmpty(),
                            isLoadingMoreBookstore = false
                        )
                    } else cur
                }
            }.onFailure { err ->
                _uiState.update { cur ->
                    cur.copy(
                        isLoadingMoreBookstore = false,
                        toastMessage = "加载第 $nextPage 页失败：${err.message ?: "网络波动"}"
                    )
                }
            }
        }
    }

    fun selectRankPlatform(platformId: String) {
        val platforms = services.mainstreamRankService.platformsForMedia(_uiState.value.sourceMediaType)
        val platform = platforms.firstOrNull { it.id == platformId } ?: return
        val firstBoard = platform.subBoards.firstOrNull() ?: return
        if (_uiState.value.selectedRankPlatformId == platform.id &&
            _uiState.value.selectedRankBoardId == firstBoard.id &&
            _uiState.value.mainstreamRankBooks.isNotEmpty()
        ) return
        loadMainstreamRank(platform.id, firstBoard.id, forceRefresh = false)
    }

    fun selectRankSubBoard(boardId: String) {
        val platformId = _uiState.value.selectedRankPlatformId
        if (_uiState.value.selectedRankBoardId == boardId && _uiState.value.mainstreamRankBooks.isNotEmpty()) return
        loadMainstreamRank(platformId, boardId, forceRefresh = false)
    }

    fun refreshMainstreamRank() {
        loadMainstreamRank(_uiState.value.selectedRankPlatformId, _uiState.value.selectedRankBoardId, forceRefresh = true)
    }

    private fun loadMainstreamRank(platformId: String, boardId: String, forceRefresh: Boolean) {
        rankJob?.cancel()
        val cached = if (!forceRefresh) services.mainstreamRankService.peekCached(platformId, boardId) else null
        _uiState.update {
            it.copy(
                selectedRankPlatformId = platformId,
                selectedRankBoardId = boardId,
                mainstreamRankBooks = cached ?: emptyList(),
                isLoadingMainstreamRank = cached == null,
                mainstreamRankError = null
            )
        }
        rankJob = viewModelScope.launch {
            val result = services.mainstreamRankService.fetchRankBooks(platformId, boardId, forceRefresh)
            result.onSuccess { books ->
                _uiState.update { st ->
                    if (st.selectedRankPlatformId == platformId && st.selectedRankBoardId == boardId) {
                        st.copy(
                            mainstreamRankBooks = books,
                            isLoadingMainstreamRank = false,
                            mainstreamRankError = null
                        )
                    } else st
                }
            }.onFailure { err ->
                _uiState.update { st ->
                    if (st.selectedRankPlatformId == platformId && st.selectedRankBoardId == boardId) {
                        st.copy(
                            isLoadingMainstreamRank = false,
                            mainstreamRankError = err.message ?: "榜单加载失败，请稍后重试或切回我的书源发现"
                        )
                    } else st
                }
            }
        }
    }

    fun openRankBookMatcher(book: MainstreamRankBook) {
        rankMatchJob?.cancel()
        _uiState.update {
            it.copy(
                matchingRankBook = book,
                rankMatchSnapshot = null,
                isMatchingRankBook = true
            )
        }
        runRankBookMatcher(book = book, targetGreenCount = 6, resumeOffset = 0, existing = emptyList())
    }

    fun resumeRankBookMatcher() {
        val book = _uiState.value.matchingRankBook ?: return
        val snap = _uiState.value.rankMatchSnapshot ?: return
        if (!snap.hasMoreSources || _uiState.value.isMatchingRankBook) return
        val nextQuota = snap.verifiedCount + 6
        _uiState.update { it.copy(isMatchingRankBook = true) }
        runRankBookMatcher(
            book = book,
            targetGreenCount = nextQuota,
            resumeOffset = snap.nextResumeOffset,
            existing = snap.candidates
        )
    }

    private fun runRankBookMatcher(
        book: MainstreamRankBook,
        targetGreenCount: Int,
        resumeOffset: Int,
        existing: List<VerifiedSourceCandidate>
    ) {
        rankMatchJob?.cancel()
        rankMatchJob = viewModelScope.launch {
            try {
                services.onlineBookService.findVerifiedSourcesForRankBook(
                    target = book,
                    targetGreenCount = targetGreenCount,
                    resumeOffset = resumeOffset,
                    existingCandidates = existing
                ).collect { snap ->
                    _uiState.update { st ->
                        if (st.matchingRankBook == book) {
                            st.copy(
                                rankMatchSnapshot = snap,
                                isMatchingRankBook = !snap.isComplete
                            )
                        } else st
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isMatchingRankBook = false,
                        toastMessage = "验货找源失败：${e.message ?: "请检查网络"}"
                    )
                }
            }
        }
    }

    fun dismissRankBookMatcher() {
        rankMatchJob?.cancel()
        rankMatchJob = null
        _uiState.update {
            it.copy(
                matchingRankBook = null,
                rankMatchSnapshot = null,
                isMatchingRankBook = false
            )
        }
    }

    fun openPrefetchedBookDetail(detail: OnlineBookDetail) {
        detailJob?.cancel()
        // 顺手把同轮验货出的其他绿源挂入 alternateSources，加入书架时直接复用、免去重复后台搜源耗电
        val verifiedSiblings = _uiState.value.rankMatchSnapshot?.candidates
            .orEmpty()
            .filter {
                it.status == com.luminaread.app.core.source.VerifiedSourceStatus.VERIFIED &&
                    !(it.item.sourceUrl == detail.item.sourceUrl && it.item.bookUrl == detail.item.bookUrl)
            }
            .map { it.item.copy(alternateSources = emptyList()) }
        val mergedAlts = (detail.item.alternateSources + verifiedSiblings)
            .distinctBy { it.sourceUrl to it.bookUrl }
        val enrichedDetail = detail.copy(item = detail.item.copy(alternateSources = mergedAlts))
        // 保留 matchingRankBook 与 rankMatchSnapshot，退出详情页时自动回到已验货书源列表，无需重新扫描
        _uiState.update { it.copy(isLoadingDetail = false, selectedBookDetail = enrichedDetail) }

        // 若该详情来自极速验货（仅抓取多页目录第 1 页），后台静默补全完整目录，丝滑无缝升级
        if (enrichedDetail.tocIncomplete) {
            detailJob = viewModelScope.launch {
                val full = services.onlineBookService.getBookDetail(enrichedDetail.item).getOrNull() ?: return@launch
                if (full.chapters.size > enrichedDetail.chapters.size) {
                    val upgraded = full.copy(
                        item = enrichedDetail.item.copy(tocUrl = full.item.tocUrl ?: enrichedDetail.item.tocUrl),
                        tocIncomplete = false
                    )
                    _uiState.update { cur ->
                        val active = cur.selectedBookDetail
                        if (active != null &&
                            active.item.sourceUrl == upgraded.item.sourceUrl &&
                            active.item.bookUrl == upgraded.item.bookUrl
                        ) {
                            cur.copy(selectedBookDetail = upgraded)
                        } else cur
                    }
                }
            }
        }
    }

    fun loadExploreFeed(forceRefresh: Boolean = false, page: Int = 1) {
        if (!forceRefresh && _uiState.value.exploreBooks.isNotEmpty() && page == 1) return
        val mediaType = _uiState.value.sourceMediaType
        val enabledCount = _uiState.value.sources.count { it.enabled && it.bookSourceType == mediaType }
        if (enabledCount == 0) {
            _uiState.update {
                it.copy(
                    exploreBooks = emptyList(),
                    exploreCategories = emptyList(),
                    standardChannels = emptyList(),
                    explorePrimaryGroups = emptyList(),
                    selectedPrimaryGroupId = EXPLORE_ALL_KEY,
                    selectedSubChannelId = null,
                    isLoadingExplore = false
                )
            }
            return
        }
        val cacheKey = "explore|$mediaType|$EXPLORE_ALL_KEY|$page"
        exploreJob?.cancel()
        exploreJob = viewModelScope.launch {
            val cacheLookup = if (!forceRefresh) {
                withContext(Dispatchers.IO) {
                    services.onlineBookService.exploreCacheStore?.read(cacheKey)
                }
            } else null
            if (cacheLookup != null) {
                val cachedCats = cacheLookup.payload.categories.map { it.toModel() }
                val cachedGroups = ExploreCategoryNormalizer.buildPrimaryGroups(cachedCats, mediaType)
                val cachedChannels = cachedGroups.flatMap { it.subChannels }
                _uiState.update {
                    it.copy(
                        exploreBooks = cacheLookup.payload.books,
                        exploreCategories = cachedCats,
                        explorePrimaryGroups = cachedGroups,
                        standardChannels = cachedChannels,
                        activeExploreSourceNames = cacheLookup.payload.activeSourceNames,
                        selectedExploreCategoryKey = EXPLORE_ALL_KEY,
                        selectedPrimaryGroupId = EXPLORE_ALL_KEY,
                        selectedSubChannelId = null,
                        explorePage = page,
                        exploreFromCache = true,
                        isLoadingExplore = !cacheLookup.isFresh
                    )
                }
                if (cacheLookup.isFresh && cacheLookup.payload.books.isNotEmpty()) {
                    return@launch
                }
            } else {
                _uiState.update {
                    it.copy(
                        isLoadingExplore = true,
                        exploreFromCache = false,
                        selectedExploreCategoryKey = EXPLORE_ALL_KEY,
                        selectedPrimaryGroupId = EXPLORE_ALL_KEY,
                        selectedSubChannelId = null,
                        explorePage = page,
                        exploreBooks = if (page == 1) emptyList() else it.exploreBooks
                    )
                }
            }
            var latestBooks = emptyList<OnlineBookItem>()
            var latestCats = emptyList<ExploreCategory>()
            var latestSources = emptyList<String>()
            try {
                services.onlineBookService.loadCuratedExploreFeed(page = page, bookSourceType = mediaType).collect { res ->
                    val primaryGroups = ExploreCategoryNormalizer.buildPrimaryGroups(res.categories, mediaType)
                    val stdChannels = primaryGroups.flatMap { it.subChannels }
                    if (res.books.isNotEmpty()) latestBooks = res.books
                    if (res.categories.isNotEmpty()) latestCats = res.categories
                    if (res.activeSourceNames.isNotEmpty()) latestSources = res.activeSourceNames
                    _uiState.update { st ->
                        st.copy(
                            exploreBooks = if (res.books.isNotEmpty() || (page == 1 && cacheLookup == null)) res.books else st.exploreBooks,
                            exploreCategories = if (res.categories.isNotEmpty() || res.books.isEmpty()) res.categories else st.exploreCategories,
                            explorePrimaryGroups = if (primaryGroups.isNotEmpty() || res.categories.isEmpty()) primaryGroups else st.explorePrimaryGroups,
                            standardChannels = if (stdChannels.isNotEmpty() || res.categories.isEmpty()) stdChannels else st.standardChannels,
                            activeExploreSourceNames = if (res.activeSourceNames.isNotEmpty()) res.activeSourceNames else st.activeExploreSourceNames,
                            exploreFromCache = if (res.books.isNotEmpty()) false else st.exploreFromCache
                        )
                    }
                }
                if (latestBooks.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        services.onlineBookService.exploreCacheStore?.write(
                            cacheKey,
                            CachedExplorePayload(
                                savedAtMs = System.currentTimeMillis(),
                                books = latestBooks,
                                categories = latestCats.map { CachedExploreCategory(it.title, it.urlTemplate, it.sourceUrl, it.sourceName) },
                                activeSourceNames = latestSources
                            )
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _uiState.update { it.copy(isLoadingExplore = false) }
            }
        }
    }

    fun selectPrimaryGroup(groupId: String) {
        if (groupId == EXPLORE_ALL_KEY) {
            loadExploreFeed(forceRefresh = true, page = 1)
            return
        }
        val group = _uiState.value.explorePrimaryGroups.firstOrNull { it.id == groupId } ?: return
        val currentSub = _uiState.value.selectedSubChannelId
        val targetSub = group.subChannels.firstOrNull { it.id == currentSub } ?: group.subChannels.firstOrNull()
        _uiState.update {
            it.copy(
                selectedPrimaryGroupId = group.id,
                selectedSubChannelId = targetSub?.id
            )
        }
        if (targetSub != null) {
            selectExploreCategory(targetSub.id, page = 1)
        }
    }

    fun selectExploreCategory(categoryKey: String, page: Int = 1) {
        if (categoryKey == EXPLORE_ALL_KEY) {
            loadExploreFeed(forceRefresh = true, page = page)
            return
        }
        val stdChannel = _uiState.value.standardChannels.firstOrNull { it.id == categoryKey }
        if (stdChannel != null) {
            val mediaType = _uiState.value.sourceMediaType
            val chCacheKey = "std|$mediaType|${stdChannel.id}|$page"
            exploreJob?.cancel()
            exploreJob = viewModelScope.launch {
                val chCached = withContext(Dispatchers.IO) {
                    services.onlineBookService.exploreCacheStore?.read(chCacheKey)
                }
                _uiState.update {
                    it.copy(
                        selectedExploreCategoryKey = categoryKey,
                        selectedPrimaryGroupId = stdChannel.primaryGroupId.ifBlank { it.selectedPrimaryGroupId },
                        selectedSubChannelId = stdChannel.id,
                        isLoadingExplore = chCached == null || !chCached.isFresh,
                        explorePage = page,
                        exploreFromCache = chCached != null,
                        exploreBooks = chCached?.payload?.books ?: emptyList()
                    )
                }
                if (chCached != null && chCached.isFresh && chCached.payload.books.isNotEmpty()) {
                    return@launch
                }
                val books = try {
                    withContext(Dispatchers.IO) {
                        services.onlineBookService.fetchStandardChannelBooks(stdChannel, page)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
                val srcNames = stdChannel.categories.take(3).map { c -> c.sourceName }.distinct()
                if (books.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        services.onlineBookService.exploreCacheStore?.write(
                            chCacheKey,
                            CachedExplorePayload(
                                savedAtMs = System.currentTimeMillis(),
                                books = books,
                                activeSourceNames = srcNames
                            )
                        )
                    }
                }
                _uiState.update {
                    it.copy(
                        isLoadingExplore = false,
                        exploreBooks = if (books.isNotEmpty()) books else it.exploreBooks,
                        exploreFromCache = if (books.isNotEmpty()) false else it.exploreFromCache,
                        activeExploreSourceNames = srcNames,
                        toastMessage = if (books.isEmpty() && it.exploreBooks.isEmpty()) "「${stdChannel.title}」暂无数据，可换一批或切按源浏览" else null
                    )
                }
            }
            return
        }
        val cat = _uiState.value.exploreCategories.firstOrNull { it.key == categoryKey } ?: return
        exploreJob?.cancel()
        _uiState.update {
            it.copy(
                selectedExploreCategoryKey = categoryKey,
                isLoadingExplore = true,
                explorePage = page,
                exploreBooks = emptyList()
            )
        }
        exploreJob = viewModelScope.launch {
            val books = try {
                withContext(Dispatchers.IO) {
                    services.onlineBookService.fetchExploreBooks(cat, page)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            _uiState.update {
                it.copy(
                    isLoadingExplore = false,
                    exploreBooks = books,
                    activeExploreSourceNames = listOf(cat.sourceName),
                    toastMessage = if (books.isEmpty()) "该榜单暂无数据，可切换其他分类" else null
                )
            }
        }
    }

    fun refreshExploreNextBatch() {
        val nextPage = (_uiState.value.explorePage % 5) + 1
        selectExploreCategory(_uiState.value.selectedExploreCategoryKey, page = nextPage)
    }

    fun setSearchKeyword(keyword: String) {
        _uiState.update { it.copy(searchKeyword = keyword) }
    }

    fun stopSearch() {
        searchJob?.cancel()
        searchJob = null
        metaSearchJob?.cancel()
        metaSearchJob = null
        ++metaSearchToken
        _uiState.update { it.copy(isSearching = false, isMetaSearching = false) }
    }

    fun setSelectedSourceTab(tab: Int) {
        val safe = tab.coerceIn(0, 2)
        if (_uiState.value.selectedSourceTab != safe) {
            _uiState.update { it.copy(selectedSourceTab = safe) }
        }
    }

    fun setMallScrolledDown(scrolled: Boolean) {
        if (_uiState.value.mallScrolledDown != scrolled) {
            _uiState.update { it.copy(mallScrolledDown = scrolled) }
        }
    }

    fun saveDirectSearchScroll(index: Int, offset: Int) {
        _uiState.update {
            if (it.directSearchScrollIndex == index && it.directSearchScrollOffset == offset) it
            else it.copy(directSearchScrollIndex = index, directSearchScrollOffset = offset)
        }
    }

    fun saveMallScroll(index: Int, offset: Int) {
        _uiState.update {
            if (it.mallScrollIndex == index && it.mallScrollOffset == offset) it
            else it.copy(mallScrollIndex = index, mallScrollOffset = offset)
        }
    }

    fun searchBooks(forceRefresh: Boolean = true) {
        val keyword = _uiState.value.searchKeyword.trim()
        if (keyword.isEmpty()) return
        recordSearchHistory(keyword)
        searchJob?.cancel()
        val mediaType = _uiState.value.sourceMediaType
        val exactOnly = _uiState.value.exactMatchOnly
        val group = _uiState.value.searchSourceGroup
        val matchingCount = _uiState.value.sources.count {
            it.enabled && it.bookSourceType == mediaType &&
                (group.isNullOrBlank() || it.bookSourceGroup?.contains(group, ignoreCase = true) == true)
        }
        val enabledTotal = matchingCount
        _uiState.update {
            it.copy(
                searchSessionId = it.searchSessionId + 1L,
                isSearching = true,
                searchResults = emptyList(),
                searchFinishedSources = 0,
                searchTotalSources = enabledTotal,
                searchMatchedSources = 0
            )
        }
        searchJob = viewModelScope.launch {
            try {
                services.onlineBookService.searchBooksStreaming(
                    keyword = keyword,
                    bookSourceType = mediaType,
                    exactMatchOnly = exactOnly,
                    sourceGroup = group,
                    forceRefresh = forceRefresh
                ).collect { snapshot ->
                    _uiState.update {
                        it.copy(
                            searchResults = snapshot.books,
                            searchFinishedSources = snapshot.finishedSources,
                            searchTotalSources = snapshot.totalSources,
                            searchMatchedSources = snapshot.matchedSources
                        )
                    }
                }
                _uiState.update { st ->
                    st.copy(
                        isSearching = false,
                        toastMessage = if (st.searchResults.isEmpty()) "未搜到相关书籍，可尝试一键测速停用失效源" else null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSearching = false,
                        toastMessage = "搜书出错：${e.message ?: "请检查网络"}"
                    )
                }
            }
        }
    }

    fun openBookDetail(item: OnlineBookItem) {
        detailJob?.cancel()
        _uiState.update { it.copy(isLoadingDetail = true, selectedBookDetail = OnlineBookDetail(item)) }
        detailJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                services.onlineBookService.getBookDetail(item)
            }
            result.onSuccess { detail ->
                _uiState.update { it.copy(isLoadingDetail = false, selectedBookDetail = detail) }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingDetail = false,
                        toastMessage = "获取详情失败：${err.message ?: "请重试"}"
                    )
                }
            }
        }
    }

    fun dismissBookDetail() {
        detailJob?.cancel()
        detailJob = null
        _uiState.update { it.copy(selectedBookDetail = null, isLoadingDetail = false) }
    }

    fun addOnlineBookToShelf(
        detail: OnlineBookDetail,
        openReader: ((String) -> Unit)? = null,
        startChapterIndex: Int = 0
    ) {
        val item = detail.item
        val bookId = stableOnlineBookId(item)
        val isComic = item.bookSourceType == 2
        val safeChapterIdx = if (detail.chapters.isNotEmpty()) {
            startChapterIndex.coerceIn(0, detail.chapters.lastIndex)
        } else {
            0
        }
        viewModelScope.launch {
            val existingBook = withContext(Dispatchers.IO) { bookDao.getById(bookId) }
            val autoAdd = services.container.readerPreferences.getSnapshot().globalConfig.autoAddOnlineBookToShelf
            val shouldBeInShelf = openReader == null || existingBook?.isInShelf == true || autoAdd
            val bookDir = File(appContext.filesDir, "books/$bookId").apply { mkdirs() }
            // 若书架已有该书且用户换过本地高清封面（filesDir/covers/），优先保留本地封面防被远端小图覆盖
            val preservedCover = existingBook?.coverPath?.takeIf { existingPath ->
                existingPath.isNotBlank() &&
                    !existingPath.startsWith("http://", ignoreCase = true) &&
                    !existingPath.startsWith("https://", ignoreCase = true) &&
                    File(existingPath).let { it.isFile && it.length() > 64L }
            } ?: item.coverUrl?.takeIf { it.isNotBlank() } ?: existingBook?.coverPath
            val isSameSourceAndBook = existingBook != null &&
                existingBook.sourceUrl == item.sourceUrl &&
                existingBook.onlineBookUrl == item.bookUrl
            val entity = BookEntity(
                bookId = bookId,
                title = item.name,
                author = item.author,
                description = item.intro.orEmpty().ifBlank { existingBook?.description.orEmpty() },
                coverPath = preservedCover,
                rootDir = bookDir.absolutePath,
                originType = if (isComic) BookOriginType.ONLINE_COMIC.name else BookOriginType.ONLINE.name,
                sourceUrl = item.sourceUrl,
                onlineBookUrl = item.bookUrl,
                groupName = existingBook?.groupName ?: "默认书架",
                chapterCount = detail.chapters.size.coerceAtLeast(existingBook?.chapterCount ?: 0),
                currentChapterIndex = if (startChapterIndex > 0) safeChapterIdx else (existingBook?.currentChapterIndex ?: safeChapterIdx),
                currentCharOffset = if (startChapterIndex > 0) 0 else (existingBook?.currentCharOffset ?: 0),
                overallProgress = existingBook?.overallProgress ?: 0f,
                totalReadSeconds = existingBook?.totalReadSeconds ?: 0L,
                isFinished = existingBook?.isFinished ?: false,
                isPinned = existingBook?.isPinned ?: false,
                addedAt = existingBook?.addedAt ?: System.currentTimeMillis(),
                lastReadAt = System.currentTimeMillis(),
                updatedAt = existingBook?.updatedAt ?: System.currentTimeMillis(),
                syncKey = existingBook?.syncKey.orEmpty(),
                unreadNewChapters = if (isSameSourceAndBook) (existingBook?.unreadNewChapters ?: 0) else 0,
                lastCheckedAt = existingBook?.lastCheckedAt ?: 0L,
                isInShelf = shouldBeInShelf,
                customOrder = existingBook?.customOrder ?: 0,
                cachedChapterCount = if (isSameSourceAndBook) (existingBook?.cachedChapterCount ?: 0) else 0,
                lastChapterTitle = existingBook?.lastChapterTitle.orEmpty()
            )
            withContext(Dispatchers.IO) {
                if (isComic) {
                    val comicChapters = detail.chapters.mapIndexed { idx, ch ->
                        com.luminaread.app.core.comic.ComicLocalChapter(
                            index = idx,
                            title = ch.title,
                            onlineChapterUrl = ch.url
                        )
                    }
                    com.luminaread.app.core.comic.ComicArchiveParser.saveManifest(
                        appContext,
                        com.luminaread.app.core.comic.ComicManifest(
                            bookId = bookId,
                            title = item.name,
                            author = item.author,
                            coverPath = item.coverUrl,
                            sourceUrl = item.sourceUrl,
                            chapters = comicChapters
                        )
                    )
                }
                bookDao.upsert(entity)
                if (item.alternateSources.isNotEmpty()) {
                    services.onlineBookService.saveBackupSources(
                        bookId = bookId,
                        candidates = item.alternateSources,
                        primarySourceUrl = item.sourceUrl
                    )
                }
            }
            if (!isComic && item.alternateSources.size < 3) {
                viewModelScope.launch(Dispatchers.IO) {
                    runCatching {
                        services.onlineBookService.discoverAndSaveBackupSources(
                            bookId = bookId,
                            title = item.name,
                            author = item.author,
                            primarySourceUrl = item.sourceUrl,
                            mediaType = 0
                        )
                    }
                }
            }
            if (detail.tocIncomplete) {
                viewModelScope.launch(Dispatchers.IO) {
                    runCatching {
                        val full = services.onlineBookService.getBookDetail(item).getOrNull() ?: return@runCatching
                        if (full.chapters.size > detail.chapters.size) {
                            if (isComic) {
                                val comicChapters = full.chapters.mapIndexed { idx, ch ->
                                    com.luminaread.app.core.comic.ComicLocalChapter(
                                        index = idx,
                                        title = ch.title,
                                        onlineChapterUrl = ch.url
                                    )
                                }
                                com.luminaread.app.core.comic.ComicArchiveParser.saveManifest(
                                    appContext,
                                    com.luminaread.app.core.comic.ComicManifest(
                                        bookId = bookId,
                                        title = item.name,
                                        author = item.author,
                                        coverPath = item.coverUrl,
                                        sourceUrl = item.sourceUrl,
                                        chapters = comicChapters
                                    )
                                )
                            }
                            bookDao.updateOnlineUpdateInfo(
                                bookId = bookId,
                                chapterCount = full.chapters.size,
                                unreadNewChapters = 0,
                                lastCheckedAt = System.currentTimeMillis(),
                                updatedAt = System.currentTimeMillis()
                            )
                        }
                    }
                }
            }
            val msg = when {
                openReader == null -> "已加入书架《${item.name}》"
                !shouldBeInShelf -> "已进入试读模式（暂不加入书架）"
                isComic -> "已加入书架，正在打开漫画"
                else -> "已加入书架，正在打开在线阅读"
            }
            _uiState.update { it.copy(toastMessage = msg) }
            openReader?.invoke(bookId)
        }
    }

    fun cancelDownload() {
        services.globalDownloadManager.cancel()
        _uiState.update { it.copy(toastMessage = "已取消下载任务") }
    }

    fun downloadAsEpub(detail: OnlineBookDetail) {
        services.globalDownloadManager.startEpubDownload(detail) { msg ->
            _uiState.update { it.copy(toastMessage = msg) }
        }
    }

    fun clearCompletedDownload() {
        services.globalDownloadManager.clearCompleted()
    }

    fun consumeToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    private fun stableOnlineBookId(item: OnlineBookItem): String {
        val raw = "${item.sourceUrl}::${item.bookUrl}"
        val digest = MessageDigest.getInstance("SHA-1").digest(raw.toByteArray(Charsets.UTF_8))
        return "online_" + digest.take(8).joinToString("") { "%02x".format(it) }
    }
}

