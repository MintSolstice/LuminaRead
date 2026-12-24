package com.luminaread.app.core.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class BookstoreCategory(
    val id: String,
    val name: String
)

data class BookstoreFilterOption(
    val id: String,
    val name: String
)

data class UnifiedCatalogTab(
    val id: String,
    val title: String,
    val isRank: Boolean // true = 实时热榜(🔥), false = 全分类无限分页书库
)

data class UnifiedMallPlatform(
    val id: String,
    val name: String,
    val mediaType: Int, // 0=小说, 2=漫画
    val rankPlatformId: String? = null,
    val rankTabs: List<UnifiedCatalogTab> = emptyList(),
    val categoryTabs: List<UnifiedCatalogTab> = emptyList(),
    val regions: List<BookstoreFilterOption> = emptyList(),
    val statuses: List<BookstoreFilterOption> = emptyList(),
    val sorts: List<BookstoreFilterOption> = emptyList()
) {
    val allTabs: List<UnifiedCatalogTab> get() = rankTabs + categoryTabs
}

data class BookstorePageResult(
    val books: List<MainstreamRankBook>,
    val page: Int,
    val hasMore: Boolean
)

/**
 * 统一大厂书城（榜单 + 全分类无限书库合一）与大厂目录并发秒搜引擎（100% 零 WebView、开源合规）。
 *
 * - 小说 7 大平台：微信读书 / 起点中文 / 纵横中文 / 晋江文学 / 菠萝包轻小说 / 七猫小说 / 17K小说
 * - 漫画 5 大平台：快看漫画 / 腾讯动漫 / B站漫画 / 漫客栈 / 咚漫
 * - 大厂目录秒搜：输入关键词并发查主流平台公开目录，0.3s 呈现干净高清封面/作者/简介，点中作品再触发本地 600+ 书源流式验货。
 */
class MainstreamBookstoreService(
    private val okHttpClient: OkHttpClient,
    private val rankService: MainstreamRankService
) {
    private data class PageCacheEntry(
        val savedAtMs: Long,
        val result: BookstorePageResult
    )

    private val pageCache = ConcurrentHashMap<String, PageCacheEntry>()

    private val storeClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val metaSearchClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(7, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun platformsForMedia(mediaType: Int): List<UnifiedMallPlatform> =
        if (mediaType == 2) COMIC_MALL_PLATFORMS else NOVEL_MALL_PLATFORMS

    fun defaultPlatform(mediaType: Int): UnifiedMallPlatform =
        platformsForMedia(mediaType).first()

    /**
     * 统一加载某个大厂平台下的「🔥 实时热榜」或「全分类无限分页书库」。
     */
    suspend fun fetchUnifiedTabPage(
        platformId: String,
        tabId: String,
        isRank: Boolean,
        regionId: String = "",
        statusId: String = "",
        sortId: String = "",
        page: Int = 1,
        forceRefresh: Boolean = false
    ): Result<BookstorePageResult> = withContext(Dispatchers.IO) {
        val platform = (NOVEL_MALL_PLATFORMS + COMIC_MALL_PLATFORMS).firstOrNull { it.id == platformId }
            ?: return@withContext Result.failure(IllegalArgumentException("未知书城平台"))

        if (isRank) {
            val rankPid = platform.rankPlatformId ?: platformId
            return@withContext rankService.fetchRankBooks(rankPid, tabId, forceRefresh).map { list ->
                BookstorePageResult(books = list, page = 1, hasMore = false)
            }
        }

        val safePage = page.coerceAtLeast(1)
        val cacheKey = "$platformId|$tabId|$regionId|$statusId|$sortId|$safePage"
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val cached = pageCache[cacheKey]
            if (cached != null && now - cached.savedAtMs < CACHE_TTL_MS && cached.result.books.isNotEmpty()) {
                return@withContext Result.success(cached.result)
            }
        }

        runCatching {
            val result = when (platformId) {
                MALL_FANQIE -> fetchFanqieCategoryPage(tabId, safePage)
                MALL_WEREAD -> fetchWeReadCategoryPage(tabId, safePage)
                MALL_QIMAO -> fetchQimaoCategoryPage(tabId, sortId, safePage)
                MALL_JJWXC -> fetchJjwxcCategoryPage(tabId, statusId, sortId, safePage)
                MALL_ZONGHENG -> fetchZonghengCategoryPage(tabId, statusId, sortId, safePage)
                MALL_SFACG -> fetchSfacgCategoryPage(tabId, statusId, sortId, safePage)
                MALL_17K -> fetch17kCategoryPage(tabId, safePage)
                MALL_KUAIKAN -> fetchKuaikanCategoryPage(tabId, regionId, statusId, sortId, safePage)
                MALL_QQCOMIC -> fetchQqComicCategoryPage(tabId, statusId, sortId, safePage)
                MALL_MKZHAN -> fetchMkzhanCategoryPage(tabId, statusId, sortId, safePage)
                MALL_DONGMAN -> fetchDongmanGenrePage(tabId, safePage)
                else -> BookstorePageResult(emptyList(), safePage, hasMore = false)
            }
            if (safePage == 1 && result.books.isEmpty()) {
                throw IllegalStateException("该分类暂未拉取到作品数据")
            }
            if (result.books.isNotEmpty()) {
                pageCache[cacheKey] = PageCacheEntry(now, result)
            }
            result
        }
    }

    /**
     * 大厂目录并发秒搜（0.3s 级返回干净高清封面、作者与完整简介；单平台超时或风控自动隔离互不影响）。
     * - 小说并发：微信读书 + 起点中文 + 纵横中文 + 菠萝包轻小说 + 晋江文学
     * - 漫画并发：快看漫画 + 腾讯动漫 + 漫客栈 + 咚漫
     */
    /**
     * 流式大厂目录并发秒搜：谁先回包立刻合并去重推送 UI（约 0.25s 首屏出结果），不再苦等最慢平台。
     */
    fun searchMainstreamCatalogFlow(
        keyword: String,
        mediaType: Int
    ): Flow<List<MainstreamRankBook>> = channelFlow {
        val cleanKw = keyword.trim()
        if (cleanKw.isEmpty()) {
            trySend(emptyList())
            return@channelFlow
        }
        val tasks: List<suspend () -> List<MainstreamRankBook>> = if (mediaType == 2) {
            listOf(
                { withTimeoutOrNull(5500L) { runCatching { searchKuaikan(cleanKw) }.getOrDefault(emptyList()) } ?: emptyList() },
                { withTimeoutOrNull(5500L) { runCatching { searchQqComic(cleanKw) }.getOrDefault(emptyList()) } ?: emptyList() },
                { withTimeoutOrNull(5500L) { runCatching { searchMkzhan(cleanKw) }.getOrDefault(emptyList()) } ?: emptyList() },
                { withTimeoutOrNull(5500L) { runCatching { searchDongman(cleanKw) }.getOrDefault(emptyList()) } ?: emptyList() }
            )
        } else {
            listOf(
                { withTimeoutOrNull(5500L) { runCatching { searchFanqie(cleanKw) }.getOrDefault(emptyList()) } ?: emptyList() },
                { withTimeoutOrNull(5500L) { runCatching { searchWeRead(cleanKw) }.getOrDefault(emptyList()) } ?: emptyList() },
                { withTimeoutOrNull(5500L) { runCatching { searchQidian(cleanKw) }.getOrDefault(emptyList()) } ?: emptyList() },
                { withTimeoutOrNull(5500L) { runCatching { searchZongheng(cleanKw) }.getOrDefault(emptyList()) } ?: emptyList() },
                { withTimeoutOrNull(5500L) { runCatching { searchSfacg(cleanKw) }.getOrDefault(emptyList()) } ?: emptyList() },
                { withTimeoutOrNull(5500L) { runCatching { searchJjwxc(cleanKw) }.getOrDefault(emptyList()) } ?: emptyList() }
            )
        }
        val bucketChannel = Channel<List<MainstreamRankBook>>(Channel.UNLIMITED)
        val producer = launch(Dispatchers.IO) {
            try {
                coroutineScope {
                    tasks.forEach { task ->
                        launch(Dispatchers.IO) {
                            val list = task()
                            if (list.isNotEmpty()) {
                                bucketChannel.trySend(list)
                            }
                        }
                    }
                }
            } finally {
                bucketChannel.close()
            }
        }
        val accumulated = mutableListOf<MainstreamRankBook>()
        var emitted = false
        for (batch in bucketChannel) {
            accumulated.addAll(batch)
            trySend(mergeAndRankMetaSearchResults(cleanKw, accumulated))
            emitted = true
        }
        producer.join()
        if (!emitted) {
            trySend(emptyList())
        }
    }

    suspend fun searchMainstreamCatalog(
        keyword: String,
        mediaType: Int
    ): List<MainstreamRankBook> = withContext(Dispatchers.IO) {
        val cleanKw = keyword.trim()
        if (cleanKw.isEmpty()) return@withContext emptyList()
        val buckets = coroutineScope {
            if (mediaType == 2) {
                listOf(
                    async { withTimeoutOrNull(6000L) { runCatching { searchKuaikan(cleanKw) }.getOrDefault(emptyList()) } ?: emptyList() },
                    async { withTimeoutOrNull(6000L) { runCatching { searchQqComic(cleanKw) }.getOrDefault(emptyList()) } ?: emptyList() },
                    async { withTimeoutOrNull(6000L) { runCatching { searchMkzhan(cleanKw) }.getOrDefault(emptyList()) } ?: emptyList() },
                    async { withTimeoutOrNull(6000L) { runCatching { searchDongman(cleanKw) }.getOrDefault(emptyList()) } ?: emptyList() }
                ).awaitAll()
            } else {
                listOf(
                    async { withTimeoutOrNull(6000L) { runCatching { searchWeRead(cleanKw) }.getOrDefault(emptyList()) } ?: emptyList() },
                    async { withTimeoutOrNull(6000L) { runCatching { searchQidian(cleanKw) }.getOrDefault(emptyList()) } ?: emptyList() },
                    async { withTimeoutOrNull(6000L) { runCatching { searchZongheng(cleanKw) }.getOrDefault(emptyList()) } ?: emptyList() },
                    async { withTimeoutOrNull(6000L) { runCatching { searchSfacg(cleanKw) }.getOrDefault(emptyList()) } ?: emptyList() },
                    async { withTimeoutOrNull(6000L) { runCatching { searchJjwxc(cleanKw) }.getOrDefault(emptyList()) } ?: emptyList() }
                ).awaitAll()
            }
        }
        mergeAndRankMetaSearchResults(cleanKw, buckets.flatten())
    }

    private fun fetchGet(
        url: String,
        client: OkHttpClient = storeClient,
        mobileUa: Boolean = false,
        referer: String? = null,
        acceptJson: Boolean = false,
        charsetName: String = "UTF-8"
    ): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", if (mobileUa) UA_MOBILE else UA_PC)
            .header(
                "Accept",
                if (acceptJson) "application/json, text/plain, */*"
                else "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
            )
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .apply {
                if (!referer.isNullOrBlank()) header("Referer", referer)
            }
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            val bytes = resp.body.bytes()
            return String(bytes, Charset.forName(charsetName))
        }
    }

    // ==================== 书库分页拉取 ====================

    private fun fetchWeReadCategoryPage(categoryId: String, page: Int): BookstorePageResult {
        val cat = categoryId.ifBlank { "1900000" }
        val maxIndex = (page - 1) * WEREAD_PAGE_SIZE
        val url = "https://weread.qq.com/web/bookListInCategory/$cat?maxIndex=$maxIndex"
        val jsonText = fetchGet(url, referer = "https://weread.qq.com/web/category/$cat", acceptJson = true)
        return parseWeReadCategoryJson(jsonText, page, startRank = maxIndex + 1)
    }

    private fun fetchZonghengCategoryPage(
        categoryId: String,
        statusId: String,
        sortId: String,
        page: Int
    ): BookstorePageResult {
        val parts = categoryId.split(":")
        val channel = parts.getOrNull(0)?.takeIf { it == "b0" || it == "b1" } ?: "b0"
        val cid = parts.getOrNull(1)?.takeIf { it.all(Char::isDigit) } ?: "0"
        val status = statusId.takeIf { it in setOf("s9", "s0", "s1") } ?: "s9"
        val order = sortId.takeIf { it in setOf("u0", "u1", "u6", "u9", "u2") } ?: "u0"
        val url = "https://book.zongheng.com/store/c$cid/c0/$channel/$order/p$page/v9/$status/t0/u0/i1/ALL.html"
        val html = fetchGet(url, referer = "https://book.zongheng.com/store.html")
        return parseZonghengStoreHtml(html, page, startRank = (page - 1) * 50 + 1)
    }

    private fun fetchSfacgCategoryPage(
        categoryId: String,
        statusId: String,
        sortId: String,
        page: Int
    ): BookstorePageResult {
        val tid = categoryId.takeIf { it.isNotBlank() } ?: "-1"
        val finish = statusId.takeIf { it in setOf("2", "0", "1") } ?: "2" // 2=全部, 0=连载, 1=完结
        val order = sortId.takeIf { it in setOf("0", "1", "2") } ?: "0" // 0=人气, 1=最新, 2=收藏
        val url = "https://book.sfacg.com/List/default.aspx?tid=$tid&if=$finish&ud=$order&PageIndex=$page"
        val html = fetchGet(url, referer = "https://book.sfacg.com/")
        return parseSfacgStoreHtml(html, page, startRank = (page - 1) * 20 + 1)
    }

    private fun fetch17kCategoryPage(categoryId: String, page: Int): BookstorePageResult {
        val cid = categoryId.takeIf { it.isNotBlank() && it.all(Char::isDigit) } ?: "0"
        val url = "https://www.17k.com/all/book/2_${cid}_0_0_0_0_0_0_${page}.html"
        val html = fetchGet(url, referer = "https://www.17k.com/")
        return parse17kStoreHtml(html, page, startRank = (page - 1) * 30 + 1)
    }

    private fun fetchKuaikanCategoryPage(
        categoryId: String,
        regionId: String,
        statusId: String,
        sortId: String,
        page: Int
    ): BookstorePageResult {
        val tagId = categoryId.takeIf { it.isNotBlank() && it.all(Char::isDigit) } ?: "0"
        val region = regionId.takeIf { it in setOf("1", "2", "3", "4") } ?: "1"
        val status = statusId.takeIf { it in setOf("0", "1", "2") } ?: "0"
        val sort = sortId.takeIf { it in setOf("1", "2", "3") } ?: "1"
        val url = "https://www.kuaikanmanhua.com/search/mini/topic/multi_filter" +
            "?page=$page&size=$KUAIKAN_PAGE_SIZE&tag_id=$tagId" +
            "&update_status=$status&pay_status=0&label_dimension_origin=$region&sort=$sort"
        val jsonText = fetchGet(url, referer = "https://www.kuaikanmanhua.com/tag/$tagId", acceptJson = true)
        return parseKuaikanFilterJson(jsonText, page, startRank = (page - 1) * KUAIKAN_PAGE_SIZE + 1)
    }

    private fun fetchQqComicCategoryPage(
        categoryId: String,
        statusId: String,
        sortId: String,
        page: Int
    ): BookstorePageResult {
        val themeSegment = categoryId.takeIf { it.isNotBlank() && it != "0" && it.all(Char::isDigit) }
            ?.let { "/theme/$it" }.orEmpty()
        val finishSegment = statusId.takeIf { it == "1" || it == "2" }
            ?.let { "/finish/$it" }.orEmpty()
        val searchSegment = if (sortId == "time") "/search/time" else "/search/hot"
        val url = "https://ac.qq.com/Comic/all$themeSegment$finishSegment$searchSegment/page/$page"
        val html = fetchGet(url, referer = "https://ac.qq.com/Comic/all")
        return parseQqComicStoreHtml(html, page, startRank = (page - 1) * 12 + 1)
    }

    private fun fetchMkzhanCategoryPage(
        categoryId: String,
        statusId: String,
        sortId: String,
        page: Int
    ): BookstorePageResult {
        val themeId = categoryId.takeIf { it.isNotBlank() && it.all(Char::isDigit) } ?: "0"
        val finish = statusId.takeIf { it in setOf("0", "1", "2") } ?: "0"
        val order = sortId.takeIf { it in setOf("1", "2", "3") } ?: "1"
        val url = "https://comic.mkzcdn.com/search/filter/?theme_id=$themeId&finish=$finish&order=$order&page_num=$page&page_size=20"
        val jsonText = fetchGet(url, referer = "https://www.mkzhan.com/", acceptJson = true)
        return parseMkzhanFilterJson(jsonText, page, startRank = (page - 1) * 20 + 1)
    }

    private fun fetchDongmanGenrePage(genreKey: String, page: Int): BookstorePageResult {
        // 咚漫全分类页按 data-genre 区块一次性返回各题材精选作品，不分页
        val html = fetchGet("https://www.dongmanmanhua.cn/genre", referer = "https://www.dongmanmanhua.cn/")
        val books = parseDongmanGenreHtml(html, genreKey)
        return BookstorePageResult(books = books, page = 1, hasMore = false)
    }

    // ==================== 大厂并发目录秒搜 ====================

    private fun searchWeRead(keyword: String): List<MainstreamRankBook> {
        val q = URLEncoder.encode(keyword, "UTF-8")
        val jsonText = fetchGet(
            url = "https://weread.qq.com/web/search/global?keyword=$q&maxIdx=0&count=15",
            client = metaSearchClient,
            referer = "https://weread.qq.com/",
            acceptJson = true
        )
        return parseWeReadCategoryJson(jsonText, page = 1, startRank = 1).books
    }

    private fun searchQidian(keyword: String): List<MainstreamRankBook> {
        val q = URLEncoder.encode(keyword, "UTF-8")
        val html = fetchGet(
            url = "https://m.qidian.com/search?kw=$q",
            client = metaSearchClient,
            mobileUa = true,
            referer = "https://m.qidian.com/"
        )
        return MainstreamRankService.parseQidianMobileHtml(html).take(15)
    }

    private fun searchZongheng(keyword: String): List<MainstreamRankBook> {
        val q = URLEncoder.encode(keyword, "UTF-8")
        val jsonText = fetchGet(
            url = "https://search.zongheng.com/search/book?keyword=$q&pageNo=1&pageNum=15",
            client = metaSearchClient,
            referer = "https://search.zongheng.com/",
            acceptJson = true
        )
        return parseZonghengSearchJson(jsonText)
    }

    private fun searchSfacg(keyword: String): List<MainstreamRankBook> {
        val q = URLEncoder.encode(keyword, "UTF-8")
        val html = fetchGet(
            url = "https://s.sfacg.com/?Key=$q&S=1&SS=0",
            client = metaSearchClient,
            referer = "https://book.sfacg.com/"
        )
        return parseSfacgSearchHtml(html).take(12)
    }

    private fun searchJjwxc(keyword: String): List<MainstreamRankBook> {
        val q = URLEncoder.encode(keyword, "GB18030")
        val html = fetchGet(
            url = "https://m.jjwxc.net/search?kw=$q&t=1",
            client = metaSearchClient,
            mobileUa = true,
            referer = "https://m.jjwxc.net/",
            charsetName = "GB18030"
        )
        return parseJjwxcMobileSearchHtml(html).take(12)
    }

    private fun searchKuaikan(keyword: String): List<MainstreamRankBook> {
        val q = URLEncoder.encode(keyword, "UTF-8")
        val jsonText = fetchGet(
            url = "https://www.kuaikanmanhua.com/search/mini/topic/title_and_author?q=$q&page=1&size=15",
            client = metaSearchClient,
            referer = "https://www.kuaikanmanhua.com/",
            acceptJson = true
        )
        return parseKuaikanSearchJson(jsonText)
    }

    private fun searchQqComic(keyword: String): List<MainstreamRankBook> {
        val q = URLEncoder.encode(keyword, "UTF-8")
        val html = fetchGet(
            url = "https://m.ac.qq.com/search/result?word=$q",
            client = metaSearchClient,
            mobileUa = true,
            referer = "https://m.ac.qq.com/"
        )
        return MainstreamRankService.parseQqComicMobileHtml(html).take(15)
    }

    private fun searchMkzhan(keyword: String): List<MainstreamRankBook> {
        val q = URLEncoder.encode(keyword, "UTF-8")
        val html = fetchGet(
            url = "https://www.mkzhan.com/search/?keyword=$q",
            client = metaSearchClient,
            referer = "https://www.mkzhan.com/"
        )
        return parseMkzhanSearchHtml(html).take(12)
    }

    private fun searchDongman(keyword: String): List<MainstreamRankBook> {
        val q = URLEncoder.encode(keyword, "UTF-8")
        val html = fetchGet(
            url = "https://www.dongmanmanhua.cn/search?keyword=$q",
            client = metaSearchClient,
            referer = "https://www.dongmanmanhua.cn/"
        )
        return parseDongmanSearchHtml(html).take(12)
    }

    private fun fetchFanqieCategoryPage(tabId: String, page: Int): BookstorePageResult {
        val parts = tabId.split(":")
        val gender = parts.getOrNull(0)?.toIntOrNull() ?: 1
        val cid = parts.getOrNull(1)?.toIntOrNull() ?: 258
        val offset = (page - 1) * 20
        val url = "https://novel.snssdk.com/api/novel/channel/homepage/new_category/book_list/v1/?aid=1967&category_id=$cid&gender=$gender&limit=20&offset=$offset"
        val jsonText = fetchGet(url, mobileUa = true, acceptJson = true)
        return parseFanqieCategoryJson(jsonText, page, startRank = offset + 1)
    }

    private fun fetchQimaoCategoryPage(tabId: String, sortId: String, page: Int): BookstorePageResult {
        val slug = tabId.ifBlank { "a-a-a" }
        val sort = sortId.ifBlank { "click" }
        val url = "https://www.qimao.com/shuku/$slug-a-a-a-a-$sort-$page/"
        val html = fetchGet(url, referer = "https://www.qimao.com/shuku/")
        return parseQimaoShukuHtml(html, page, startRank = (page - 1) * 20 + 1)
    }

    private fun fetchJjwxcCategoryPage(tabId: String, statusId: String, sortId: String, page: Int): BookstorePageResult {
        val xx = tabId.ifBlank { "0" }
        val finish = statusId.ifBlank { "0" }
        val sort = sortId.ifBlank { "0" }
        val url = "https://www.jjwxc.net/bookbase.php?fw=0&fbsj=0&ycx=0&xx=$xx&mainview=0&sd=0&lx=0&fg=0&sortType=$sort&page=$page&isfinish=$finish"
        val html = fetchGet(url, referer = "https://www.jjwxc.net/", charsetName = "GB18030")
        return parseJjwxcBookbaseHtml(html, page, startRank = (page - 1) * 50 + 1)
    }

    private fun searchFanqie(keyword: String): List<MainstreamRankBook> {
        val q = URLEncoder.encode(keyword, "UTF-8")
        val jsonText = fetchGet(
            url = "https://novel.snssdk.com/api/novel/channel/homepage/search/search/v1/?aid=1967&q=$q&offset=0&limit=15",
            client = metaSearchClient,
            mobileUa = true,
            acceptJson = true
        )
        return parseFanqieSearchJson(jsonText)
    }

    companion object {
        const val MALL_FANQIE = "fanqie"
        const val MALL_WEREAD = "weread"
        const val MALL_QIDIAN = "qidian"
        const val MALL_ZONGHENG = "zongheng"
        const val MALL_JJWXC = "jjwxc"
        const val MALL_SFACG = "sfacg"
        const val MALL_QIMAO = "qimao"
        const val MALL_17K = "17k"

        const val MALL_KUAIKAN = "kuaikan"
        const val MALL_QQCOMIC = "qqcomic"
        const val MALL_BILICOMIC = "bilicomic"
        const val MALL_MKZHAN = "mkzhan"
        const val MALL_DONGMAN = "dongman"

        private const val CACHE_TTL_MS = 20 * 60 * 1000L
        private const val WEREAD_PAGE_SIZE = 20
        private const val KUAIKAN_PAGE_SIZE = 20
        private const val UA_PC =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        private const val UA_MOBILE =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        val NOVEL_MALL_PLATFORMS: List<UnifiedMallPlatform> = listOf(
            UnifiedMallPlatform(
                id = MALL_FANQIE,
                name = "番茄小说",
                mediaType = 0,
                rankPlatformId = MainstreamRankService.PLATFORM_FANQIE,
                rankTabs = listOf(
                    UnifiedCatalogTab("top", "巅峰总榜", isRank = true),
                    UnifiedCatalogTab("male_hot", "男频热榜", isRank = true),
                    UnifiedCatalogTab("female_hot", "女频热榜", isRank = true)
                ),
                categoryTabs = listOf(
                    UnifiedCatalogTab("1:258", "传统玄幻", isRank = false),
                    UnifiedCatalogTab("1:257", "玄幻脑洞", isRank = false),
                    UnifiedCatalogTab("1:1014", "都市高武", isRank = false),
                    UnifiedCatalogTab("1:262", "都市脑洞", isRank = false),
                    UnifiedCatalogTab("1:261", "都市日常", isRank = false),
                    UnifiedCatalogTab("1:263", "都市种田", isRank = false),
                    UnifiedCatalogTab("1:1140", "东方仙侠", isRank = false),
                    UnifiedCatalogTab("1:272", "历史脑洞", isRank = false),
                    UnifiedCatalogTab("1:273", "历史古代", isRank = false),
                    UnifiedCatalogTab("1:539", "悬疑脑洞", isRank = false),
                    UnifiedCatalogTab("1:751", "悬疑灵异", isRank = false),
                    UnifiedCatalogTab("1:8", "科幻末世", isRank = false),
                    UnifiedCatalogTab("1:746", "游戏体育", isRank = false),
                    UnifiedCatalogTab("0:267", "现言脑洞", isRank = false),
                    UnifiedCatalogTab("0:248", "玄幻言情", isRank = false),
                    UnifiedCatalogTab("0:246", "宫斗宅斗", isRank = false),
                    UnifiedCatalogTab("0:749", "青春甜宠", isRank = false),
                    UnifiedCatalogTab("0:24", "快穿", isRank = false),
                    UnifiedCatalogTab("0:23", "年代", isRank = false),
                    UnifiedCatalogTab("0:747", "女频悬疑", isRank = false)
                )
            ),
            UnifiedMallPlatform(
                id = MALL_WEREAD,
                name = "微信读书",
                mediaType = 0,
                rankPlatformId = MainstreamRankService.PLATFORM_WEREAD,
                rankTabs = listOf(
                    UnifiedCatalogTab("general_novel_rising", "小说飙升", isRank = true),
                    UnifiedCatalogTab("rising", "全站飙升", isRank = true),
                    UnifiedCatalogTab("hot_search", "热搜榜", isRank = true),
                    UnifiedCatalogTab("all", "总榜神作", isRank = true),
                    UnifiedCatalogTab("newbook", "新书榜", isRank = true)
                ),
                categoryTabs = listOf(
                    UnifiedCatalogTab("1900000", "男频全部", isRank = false),
                    UnifiedCatalogTab("1900001", "东方玄幻", isRank = false),
                    UnifiedCatalogTab("1900003", "仙侠武侠", isRank = false),
                    UnifiedCatalogTab("1900002", "都市小说", isRank = false),
                    UnifiedCatalogTab("1900006", "奇幻异界", isRank = false),
                    UnifiedCatalogTab("1900008", "历史架空", isRank = false),
                    UnifiedCatalogTab("1900010", "科幻未来", isRank = false),
                    UnifiedCatalogTab("1900009", "游戏竞技", isRank = false),
                    UnifiedCatalogTab("1900005", "异术超能", isRank = false),
                    UnifiedCatalogTab("1900011", "时空穿梭", isRank = false),
                    UnifiedCatalogTab("1900007", "同人衍生", isRank = false),
                    UnifiedCatalogTab("2000000", "女频全部", isRank = false),
                    UnifiedCatalogTab("2000003", "现代言情", isRank = false),
                    UnifiedCatalogTab("2000001", "穿越架空", isRank = false),
                    UnifiedCatalogTab("2000005", "古言精品", isRank = false),
                    UnifiedCatalogTab("2000004", "玄幻言情", isRank = false),
                    UnifiedCatalogTab("2000008", "仙侠奇缘", isRank = false),
                    UnifiedCatalogTab("2000007", "宫闱宅斗", isRank = false),
                    UnifiedCatalogTab("2000002", "豪门世家", isRank = false),
                    UnifiedCatalogTab("2000006", "快穿小说", isRank = false),
                    UnifiedCatalogTab("100000", "精品小说", isRank = false),
                    UnifiedCatalogTab("100008", "悬疑推理", isRank = false),
                    UnifiedCatalogTab("100004", "科幻经典", isRank = false),
                    UnifiedCatalogTab("100005", "战争军旅", isRank = false),
                    UnifiedCatalogTab("100001", "社会现实", isRank = false),
                    UnifiedCatalogTab("100003", "青春文学", isRank = false),
                    UnifiedCatalogTab("200000", "历史纪实", isRank = false),
                    UnifiedCatalogTab("300000", "经典文学", isRank = false)
                )
            ),
            UnifiedMallPlatform(
                id = MALL_QIDIAN,
                name = "起点中文",
                mediaType = 0,
                rankPlatformId = MainstreamRankService.PLATFORM_QIDIAN,
                rankTabs = listOf(
                    UnifiedCatalogTab("hotsales", "畅销榜", isRank = true),
                    UnifiedCatalogTab("yuepiao", "月票榜", isRank = true),
                    UnifiedCatalogTab("readindex", "阅读指数", isRank = true),
                    UnifiedCatalogTab("newfans", "书友热推", isRank = true)
                )
            ),
            UnifiedMallPlatform(
                id = MALL_ZONGHENG,
                name = "纵横中文",
                mediaType = 0,
                rankPlatformId = MainstreamRankService.PLATFORM_ZONGHENG,
                rankTabs = listOf(
                    UnifiedCatalogTab("month_ticket", "月票榜", isRank = true),
                    UnifiedCatalogTab("popular", "人气榜", isRank = true),
                    UnifiedCatalogTab("new_order", "畅销榜", isRank = true),
                    UnifiedCatalogTab("click", "点击榜", isRank = true),
                    UnifiedCatalogTab("new_book", "新书榜", isRank = true),
                    UnifiedCatalogTab("recommend", "推荐榜", isRank = true)
                ),
                categoryTabs = listOf(
                    UnifiedCatalogTab("b0:0", "男频全部", isRank = false),
                    UnifiedCatalogTab("b0:8101", "玄幻奇幻", isRank = false),
                    UnifiedCatalogTab("b0:8102", "武侠仙侠", isRank = false),
                    UnifiedCatalogTab("b0:8103", "都市娱乐", isRank = false),
                    UnifiedCatalogTab("b0:8104", "历史架空", isRank = false),
                    UnifiedCatalogTab("b0:8105", "科幻未来", isRank = false),
                    UnifiedCatalogTab("b0:8106", "悬疑灵异", isRank = false),
                    UnifiedCatalogTab("b0:8107", "游戏竞技", isRank = false),
                    UnifiedCatalogTab("b0:8108", "二次元", isRank = false),
                    UnifiedCatalogTab("b0:8109", "现实题材", isRank = false),
                    UnifiedCatalogTab("b0:8110", "体育竞技", isRank = false),
                    UnifiedCatalogTab("b0:8111", "军事战争", isRank = false),
                    UnifiedCatalogTab("b1:0", "女频全部", isRank = false),
                    UnifiedCatalogTab("b1:8161", "现代言情", isRank = false),
                    UnifiedCatalogTab("b1:8162", "古代言情", isRank = false),
                    UnifiedCatalogTab("b1:8163", "幻想言情", isRank = false),
                    UnifiedCatalogTab("b1:8164", "衍生言情", isRank = false),
                    UnifiedCatalogTab("b1:8165", "女频竞技", isRank = false),
                    UnifiedCatalogTab("b1:8166", "现实情感", isRank = false),
                    UnifiedCatalogTab("b1:8167", "纯爱佳作", isRank = false)
                ),
                statuses = listOf(
                    BookstoreFilterOption("s9", "全部进度"),
                    BookstoreFilterOption("s0", "连载中"),
                    BookstoreFilterOption("s1", "已完结")
                ),
                sorts = listOf(
                    BookstoreFilterOption("u0", "综合热门"),
                    BookstoreFilterOption("u1", "总点击"),
                    BookstoreFilterOption("u6", "月点击"),
                    BookstoreFilterOption("u9", "周点击"),
                    BookstoreFilterOption("u2", "总推荐")
                )
            ),
            UnifiedMallPlatform(
                id = MALL_JJWXC,
                name = "晋江文学",
                mediaType = 0,
                rankPlatformId = MainstreamRankService.PLATFORM_JJWXC,
                rankTabs = listOf(
                    UnifiedCatalogTab("yq:1", "言情强推", isRank = true),
                    UnifiedCatalogTab("yq:2", "封面推荐", isRank = true),
                    UnifiedCatalogTab("yq:4", "言情馆藏", isRank = true),
                    UnifiedCatalogTab("nocp:1", "无CP佳作", isRank = true),
                    UnifiedCatalogTab("bh:1", "百合佳作", isRank = true)
                ),
                categoryTabs = listOf(
                    UnifiedCatalogTab("0", "全部作品", isRank = false),
                    UnifiedCatalogTab("1", "言情", isRank = false),
                    UnifiedCatalogTab("2", "纯爱", isRank = false),
                    UnifiedCatalogTab("3", "百合", isRank = false),
                    UnifiedCatalogTab("4", "女尊", isRank = false),
                    UnifiedCatalogTab("5", "无CP", isRank = false)
                ),
                statuses = listOf(
                    BookstoreFilterOption("0", "全部进度"),
                    BookstoreFilterOption("1", "连载中"),
                    BookstoreFilterOption("2", "已完结")
                ),
                sorts = listOf(
                    BookstoreFilterOption("0", "综合积分"),
                    BookstoreFilterOption("2", "最新更新"),
                    BookstoreFilterOption("4", "收藏数")
                )
            ),
            UnifiedMallPlatform(
                id = MALL_SFACG,
                name = "菠萝包轻小说",
                mediaType = 0,
                rankPlatformId = MainstreamRankService.PLATFORM_SFACG,
                rankTabs = listOf(
                    UnifiedCatalogTab("0", "月票总榜", isRank = true),
                    UnifiedCatalogTab("1", "点击热榜", isRank = true),
                    UnifiedCatalogTab("2", "新书热榜", isRank = true)
                ),
                categoryTabs = listOf(
                    UnifiedCatalogTab("-1", "全部轻小说", isRank = false),
                    UnifiedCatalogTab("21", "魔幻", isRank = false),
                    UnifiedCatalogTab("22", "玄幻", isRank = false),
                    UnifiedCatalogTab("24", "科幻", isRank = false),
                    UnifiedCatalogTab("25", "校园", isRank = false),
                    UnifiedCatalogTab("26", "都市", isRank = false),
                    UnifiedCatalogTab("27", "游戏", isRank = false),
                    UnifiedCatalogTab("29", "悬疑", isRank = false)
                ),
                statuses = listOf(
                    BookstoreFilterOption("2", "全部进度"),
                    BookstoreFilterOption("0", "连载中"),
                    BookstoreFilterOption("1", "已完结")
                ),
                sorts = listOf(
                    BookstoreFilterOption("0", "人气最热"),
                    BookstoreFilterOption("1", "最新更新"),
                    BookstoreFilterOption("2", "最多收藏")
                )
            ),
            UnifiedMallPlatform(
                id = MALL_QIMAO,
                name = "七猫小说",
                mediaType = 0,
                rankPlatformId = MainstreamRankService.PLATFORM_QIMAO,
                rankTabs = listOf(
                    UnifiedCatalogTab("boy_hot", "男频大热", isRank = true),
                    UnifiedCatalogTab("girl_hot", "女频大热", isRank = true),
                    UnifiedCatalogTab("boy_new", "男频新书", isRank = true),
                    UnifiedCatalogTab("girl_new", "女频新书", isRank = true),
                    UnifiedCatalogTab("boy_over", "男频完结", isRank = true),
                    UnifiedCatalogTab("girl_over", "女频完结", isRank = true),
                    UnifiedCatalogTab("boy_update", "热门连载", isRank = true)
                ),
                categoryTabs = listOf(
                    UnifiedCatalogTab("a-a-a", "全部分类", isRank = false),
                    UnifiedCatalogTab("a-202-37", "东方玄幻", isRank = false),
                    UnifiedCatalogTab("a-205-225", "幻想修真", isRank = false),
                    UnifiedCatalogTab("a-203-219", "都市高武", isRank = false),
                    UnifiedCatalogTab("a-203-220", "都市高手", isRank = false),
                    UnifiedCatalogTab("a-203-223", "都市生活", isRank = false),
                    UnifiedCatalogTab("a-56-58", "架空历史", isRank = false),
                    UnifiedCatalogTab("a-2-209", "宫闱宅斗", isRank = false),
                    UnifiedCatalogTab("a-2-216", "古代情缘", isRank = false),
                    UnifiedCatalogTab("a-2-280", "权谋天下", isRank = false),
                    UnifiedCatalogTab("a-1-278", "年代重生", isRank = false),
                    UnifiedCatalogTab("a-1-8", "总裁豪门", isRank = false)
                ),
                sorts = listOf(
                    BookstoreFilterOption("click", "热门点击"),
                    BookstoreFilterOption("update", "最新更新"),
                    BookstoreFilterOption("words", "字数最多")
                )
            ),
            UnifiedMallPlatform(
                id = MALL_17K,
                name = "17K小说",
                mediaType = 0,
                rankPlatformId = MainstreamRankService.PLATFORM_17K,
                rankTabs = listOf(
                    UnifiedCatalogTab("subscribe", "畅销榜", isRank = true),
                    UnifiedCatalogTab("man", "男频点击", isRank = true),
                    UnifiedCatalogTab("mm", "女频点击", isRank = true),
                    UnifiedCatalogTab("finished", "完本榜", isRank = true),
                    UnifiedCatalogTab("new", "新书榜", isRank = true),
                    UnifiedCatalogTab("free", "免费热榜", isRank = true)
                ),
                categoryTabs = listOf(
                    UnifiedCatalogTab("0", "全部分类", isRank = false),
                    UnifiedCatalogTab("21", "玄幻奇幻", isRank = false),
                    UnifiedCatalogTab("24", "仙侠武侠", isRank = false),
                    UnifiedCatalogTab("3", "都市小说", isRank = false),
                    UnifiedCatalogTab("22", "历史军事", isRank = false),
                    UnifiedCatalogTab("23", "游戏竞技", isRank = false),
                    UnifiedCatalogTab("14", "科幻末世", isRank = false),
                    UnifiedCatalogTab("29", "悬疑推理", isRank = false),
                    UnifiedCatalogTab("30", "轻小说", isRank = false)
                )
            )
        )

        val COMIC_MALL_PLATFORMS: List<UnifiedMallPlatform> = listOf(
            UnifiedMallPlatform(
                id = MALL_KUAIKAN,
                name = "快看漫画",
                mediaType = 2,
                rankPlatformId = MainstreamRankService.PLATFORM_KUAIKAN,
                rankTabs = listOf(
                    UnifiedCatalogTab("9", "人气榜", isRank = true),
                    UnifiedCatalogTab("7", "飙升榜", isRank = true),
                    UnifiedCatalogTab("4", "畅销榜", isRank = true),
                    UnifiedCatalogTab("2", "新作榜", isRank = true),
                    UnifiedCatalogTab("11", "韩漫榜", isRank = true),
                    UnifiedCatalogTab("10", "日漫榜", isRank = true),
                    UnifiedCatalogTab("6", "恋爱榜", isRank = true),
                    UnifiedCatalogTab("25", "剧情榜", isRank = true)
                ),
                categoryTabs = listOf(
                    UnifiedCatalogTab("0", "全部题材", isRank = false),
                    UnifiedCatalogTab("67", "热血", isRank = false),
                    UnifiedCatalogTab("63", "玄幻", isRank = false),
                    UnifiedCatalogTab("22", "奇幻", isRank = false),
                    UnifiedCatalogTab("20", "恋爱", isRank = false),
                    UnifiedCatalogTab("46", "古风", isRank = false),
                    UnifiedCatalogTab("80", "穿越", isRank = false),
                    UnifiedCatalogTab("89", "重生", isRank = false),
                    UnifiedCatalogTab("86", "系统", isRank = false),
                    UnifiedCatalogTab("65", "悬疑", isRank = false),
                    UnifiedCatalogTab("81", "恐怖", isRank = false),
                    UnifiedCatalogTab("68", "异能", isRank = false),
                    UnifiedCatalogTab("91", "末世", isRank = false),
                    UnifiedCatalogTab("48", "都市", isRank = false),
                    UnifiedCatalogTab("74", "校园", isRank = false),
                    UnifiedCatalogTab("77", "大女主", isRank = false),
                    UnifiedCatalogTab("52", "总裁", isRank = false),
                    UnifiedCatalogTab("71", "搞笑", isRank = false),
                    UnifiedCatalogTab("23", "剧情", isRank = false),
                    UnifiedCatalogTab("62", "萌系", isRank = false),
                    UnifiedCatalogTab("85", "武侠", isRank = false),
                    UnifiedCatalogTab("92", "非人类", isRank = false),
                    UnifiedCatalogTab("54", "正能量", isRank = false)
                ),
                regions = listOf(
                    BookstoreFilterOption("1", "全部地区"),
                    BookstoreFilterOption("2", "国漫"),
                    BookstoreFilterOption("3", "韩漫"),
                    BookstoreFilterOption("4", "日漫")
                ),
                statuses = listOf(
                    BookstoreFilterOption("0", "全部进度"),
                    BookstoreFilterOption("1", "连载中"),
                    BookstoreFilterOption("2", "已完结")
                ),
                sorts = listOf(
                    BookstoreFilterOption("1", "推荐热门"),
                    BookstoreFilterOption("2", "最火热"),
                    BookstoreFilterOption("3", "新上架")
                )
            ),
            UnifiedMallPlatform(
                id = MALL_QQCOMIC,
                name = "腾讯动漫",
                mediaType = 2,
                rankPlatformId = MainstreamRankService.PLATFORM_QQCOMIC,
                rankTabs = listOf(
                    UnifiedCatalogTab("changxiao", "畅销榜", isRank = true),
                    UnifiedCatalogTab("zhenxiang", "人气热推", isRank = true),
                    UnifiedCatalogTab("xinzuo", "新作榜", isRank = true)
                ),
                categoryTabs = listOf(
                    UnifiedCatalogTab("0", "全部题材", isRank = false),
                    UnifiedCatalogTab("101", "玄幻", isRank = false),
                    UnifiedCatalogTab("102", "奇幻", isRank = false),
                    UnifiedCatalogTab("105", "恋爱", isRank = false),
                    UnifiedCatalogTab("2013", "战斗", isRank = false),
                    UnifiedCatalogTab("2001", "古风", isRank = false),
                    UnifiedCatalogTab("2004", "穿越", isRank = false),
                    UnifiedCatalogTab("2005", "重生", isRank = false),
                    UnifiedCatalogTab("2007", "系统", isRank = false),
                    UnifiedCatalogTab("103", "异能", isRank = false),
                    UnifiedCatalogTab("104", "冒险", isRank = false),
                    UnifiedCatalogTab("108", "科幻", isRank = false),
                    UnifiedCatalogTab("112", "悬疑", isRank = false),
                    UnifiedCatalogTab("2012", "灵异", isRank = false),
                    UnifiedCatalogTab("2011", "末日", isRank = false),
                    UnifiedCatalogTab("110", "恐怖", isRank = false),
                    UnifiedCatalogTab("3003", "搞笑", isRank = false),
                    UnifiedCatalogTab("106", "剧情", isRank = false),
                    UnifiedCatalogTab("109", "动作", isRank = false),
                    UnifiedCatalogTab("113", "日常", isRank = false),
                    UnifiedCatalogTab("114", "竞技", isRank = false),
                    UnifiedCatalogTab("115", "武侠", isRank = false),
                    UnifiedCatalogTab("116", "历史", isRank = false)
                ),
                statuses = listOf(
                    BookstoreFilterOption("0", "全部进度"),
                    BookstoreFilterOption("1", "连载中"),
                    BookstoreFilterOption("2", "已完结")
                ),
                sorts = listOf(
                    BookstoreFilterOption("hot", "最热门"),
                    BookstoreFilterOption("time", "最新更新")
                )
            ),
            UnifiedMallPlatform(
                id = MALL_BILICOMIC,
                name = "B站漫画",
                mediaType = 2,
                rankPlatformId = MainstreamRankService.PLATFORM_BILICOMIC,
                rankTabs = listOf(
                    UnifiedCatalogTab("1", "国漫榜", isRank = true),
                    UnifiedCatalogTab("0", "日漫榜", isRank = true),
                    UnifiedCatalogTab("2", "韩漫榜", isRank = true),
                    UnifiedCatalogTab("11", "男生榜", isRank = true),
                    UnifiedCatalogTab("12", "女生榜", isRank = true),
                    UnifiedCatalogTab("7", "新作榜", isRank = true),
                    UnifiedCatalogTab("5", "宝藏榜", isRank = true),
                    UnifiedCatalogTab("13", "完结榜", isRank = true)
                )
            ),
            UnifiedMallPlatform(
                id = MALL_MKZHAN,
                name = "漫客栈",
                mediaType = 2,
                rankPlatformId = MainstreamRankService.PLATFORM_MKZHAN,
                rankTabs = listOf(
                    UnifiedCatalogTab("popularity", "人气榜", isRank = true),
                    UnifiedCatalogTab("ascension", "飙升榜", isRank = true),
                    UnifiedCatalogTab("collection", "收藏榜", isRank = true),
                    UnifiedCatalogTab("ticket", "月票榜", isRank = true),
                    UnifiedCatalogTab("score", "评分榜", isRank = true),
                    UnifiedCatalogTab("latest", "新作榜", isRank = true)
                ),
                categoryTabs = listOf(
                    UnifiedCatalogTab("0", "全部题材", isRank = false),
                    UnifiedCatalogTab("8", "热血", isRank = false),
                    UnifiedCatalogTab("12", "玄幻", isRank = false),
                    UnifiedCatalogTab("2", "修真", isRank = false),
                    UnifiedCatalogTab("3", "恋爱", isRank = false),
                    UnifiedCatalogTab("19", "古风", isRank = false),
                    UnifiedCatalogTab("20", "穿越", isRank = false),
                    UnifiedCatalogTab("5", "冒险", isRank = false),
                    UnifiedCatalogTab("6", "搞笑", isRank = false),
                    UnifiedCatalogTab("4", "校园", isRank = false),
                    UnifiedCatalogTab("1", "霸总", isRank = false),
                    UnifiedCatalogTab("13", "悬疑", isRank = false),
                    UnifiedCatalogTab("14", "恐怖", isRank = false),
                    UnifiedCatalogTab("15", "灵异", isRank = false),
                    UnifiedCatalogTab("16", "动作", isRank = false),
                    UnifiedCatalogTab("17", "科幻", isRank = false),
                    UnifiedCatalogTab("9", "架空", isRank = false),
                    UnifiedCatalogTab("7", "生活", isRank = false),
                    UnifiedCatalogTab("21", "竞技", isRank = false),
                    UnifiedCatalogTab("18", "战争", isRank = false)
                ),
                statuses = listOf(
                    BookstoreFilterOption("0", "全部进度"),
                    BookstoreFilterOption("1", "连载中"),
                    BookstoreFilterOption("2", "已完结")
                ),
                sorts = listOf(
                    BookstoreFilterOption("1", "最热门"),
                    BookstoreFilterOption("2", "最新更新"),
                    BookstoreFilterOption("3", "新作推荐")
                )
            ),
            UnifiedMallPlatform(
                id = MALL_DONGMAN,
                name = "咚漫",
                mediaType = 2,
                rankPlatformId = MainstreamRankService.PLATFORM_DONGMAN,
                rankTabs = listOf(
                    UnifiedCatalogTab("top", "人气总榜", isRank = true)
                ),
                categoryTabs = listOf(
                    UnifiedCatalogTab("LOVE", "恋爱", isRank = false),
                    UnifiedCatalogTab("BOY", "少年", isRank = false),
                    UnifiedCatalogTab("ANCIENTCHINESE", "古风", isRank = false),
                    UnifiedCatalogTab("FANTASY", "奇幻", isRank = false),
                    UnifiedCatalogTab("COMEDY", "搞笑", isRank = false),
                    UnifiedCatalogTab("CAMPUS", "校园", isRank = false),
                    UnifiedCatalogTab("METROPOLIS", "都市", isRank = false),
                    UnifiedCatalogTab("HEALING", "治愈", isRank = false),
                    UnifiedCatalogTab("SUSPENSE", "悬疑", isRank = false),
                    UnifiedCatalogTab("INSPIRATIONAL", "励志", isRank = false),
                    UnifiedCatalogTab("TERMINATION", "完结精选", isRank = false)
                )
            )
        )

        internal fun parseFanqieCategoryJson(jsonText: String, page: Int, startRank: Int): BookstorePageResult {
            val root = runCatching { json.parseToJsonElement(jsonText) as? JsonObject }.getOrNull()
                ?: return BookstorePageResult(emptyList(), page, false)
            val data = root["data"] as? JsonObject ?: return BookstorePageResult(emptyList(), page, false)
            val hasMore = (data["has_more"] as? JsonPrimitive)?.contentOrNull?.let { it == "true" || it == "1" } ?: false
            val arr = data["data"] as? JsonArray ?: return BookstorePageResult(emptyList(), page, false)
            val out = ArrayList<MainstreamRankBook>(arr.size)
            arr.forEachIndexed { idx, el ->
                val obj = el as? JsonObject ?: return@forEachIndexed
                val title = (obj["book_name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (title.isBlank()) return@forEachIndexed
                val author = (obj["author"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                val intro = (obj["abstract"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val cat = (obj["category"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val cover = normalizeUrl((obj["thumb_url"] as? JsonPrimitive)?.contentOrNull)
                val score = (obj["score"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() && it != "0" }
                val wordsRaw = (obj["word_number"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
                val words = wordsRaw?.takeIf { it > 0L }?.let { "${it / 10000}万字" }
                val badge = listOfNotNull(score?.let { "${it}分" }, words).joinToString(" · ").takeIf { it.isNotBlank() }
                out.add(MainstreamRankBook(startRank + idx, title, author, cover, intro, cat, badge, MALL_FANQIE, "番茄小说", 0))
            }
            return BookstorePageResult(out, page, hasMore && out.isNotEmpty())
        }

        internal fun parseFanqieSearchJson(jsonText: String): List<MainstreamRankBook> {
            val root = runCatching { json.parseToJsonElement(jsonText) as? JsonObject }.getOrNull() ?: return emptyList()
            val data = root["data"] as? JsonObject ?: return emptyList()
            val arr = data["ret_data"] as? JsonArray ?: return emptyList()
            val out = ArrayList<MainstreamRankBook>(arr.size)
            val seen = HashSet<String>()
            arr.forEach { el ->
                val obj = el as? JsonObject ?: return@forEach
                val title = ((obj["title"] ?: obj["book_name"]) as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (title.isBlank() || !seen.add(title)) return@forEach
                val author = (obj["author"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                val intro = (obj["abstract"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val cat = (obj["category"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val cover = normalizeUrl((obj["thumb_url"] as? JsonPrimitive)?.contentOrNull)
                out.add(MainstreamRankBook(out.size + 1, title, author, cover, intro, cat, null, MALL_FANQIE, "番茄小说", 0))
            }
            return out
        }

        internal fun parseQimaoShukuHtml(html: String, page: Int, startRank: Int): BookstorePageResult {
            val doc = Jsoup.parse(html, "https://www.qimao.com/")
            val out = ArrayList<MainstreamRankBook>()
            val seen = HashSet<String>()
            for (el in doc.select("div.text-content.right-col")) {
                val parent = el.parent() ?: el
                val title = el.selectFirst(".s-tit a")?.text()?.trim().orEmpty()
                if (title.isBlank() || !seen.add(title)) continue
                val author = el.selectFirst(".text-bottom-row a")?.text()?.trim().orEmpty()
                val cat = el.selectFirst(".s-category")?.text()?.trim()?.takeIf { it.isNotBlank() }
                val status = el.selectFirst(".s-status")?.text()?.trim()?.takeIf { it.isNotBlank() }
                val words = el.selectFirst(".s-words-num")?.text()?.trim()?.takeIf { it.isNotBlank() }
                val intro = el.selectFirst(".s-desc")?.text()?.trim()?.takeIf { it.isNotBlank() }
                val cover = normalizeUrl(parent.selectFirst("img.book-cover-src")?.attr("src"))
                val badge = listOfNotNull(status, words).joinToString(" · ").takeIf { it.isNotBlank() }
                out.add(MainstreamRankBook(startRank + out.size, title, author, cover, intro, cat, badge, MALL_QIMAO, "七猫小说", 0))
            }
            return BookstorePageResult(out, page, hasMore = out.size >= 15)
        }

        internal fun parseJjwxcBookbaseHtml(html: String, page: Int, startRank: Int): BookstorePageResult {
            val doc = Jsoup.parse(html, "https://www.jjwxc.net/")
            val out = ArrayList<MainstreamRankBook>()
            val seen = HashSet<String>()
            for (tr in doc.select("table.cytable tr")) {
                val tds = tr.select("td")
                if (tds.size < 5) continue
                val titleLink = tds[1].selectFirst("a") ?: continue
                val title = titleLink.text().trim()
                if (title.isBlank() || title == "作品" || !seen.add(title)) continue
                val author = tds[0].text().trim()
                val cat = tds[2].text().trim().takeIf { it.isNotBlank() }
                val status = tds[3].text().trim().takeIf { it.isNotBlank() }
                val words = tds[4].text().trim().takeIf { it.isNotBlank() }?.let { if (it.endsWith("字")) it else "${it}字" }
                val badge = listOfNotNull(status, words).joinToString(" · ").takeIf { it.isNotBlank() }
                val novelId = Regex("""novelid=(\d+)""").find(titleLink.attr("href"))?.groupValues?.getOrNull(1)
                val coverUrl = novelId?.let { "https://s9-static.jjwxc.net/novelimage.php?novelid=$it" }
                out.add(MainstreamRankBook(startRank + out.size, title, author, coverUrl, null, cat, badge, MALL_JJWXC, "晋江文学", 0))
            }
            return BookstorePageResult(out, page, hasMore = out.size >= 25)
        }

        private fun normalizeUrl(raw: String?, basePrefix: String? = null): String? {
            val s = raw?.trim().orEmpty()
            if (s.isEmpty()) return null
            val resolved = when {
                s.startsWith("//") -> "https:$s"
                s.startsWith("http://") -> "https://${s.removePrefix("http://")}"
                s.startsWith("https://") -> s
                s.startsWith("/") && !basePrefix.isNullOrBlank() -> "${basePrefix.trimEnd('/')}$s"
                else -> return null
            }
            return CoverUrlResolver.rewriteByteDanceNovelCover(resolved)
        }

        private fun stripHtmlTags(raw: String): String =
            raw.replace(Regex("<[^>]+>"), "").trim()

        internal fun mergeAndRankMetaSearchResults(
            keyword: String,
            items: List<MainstreamRankBook>
        ): List<MainstreamRankBook> {
            if (items.isEmpty()) return emptyList()
            val kwLower = keyword.trim().lowercase()
            val tokens = kwLower.split(Regex("\\s+")).filter { it.isNotEmpty() }
            val primaryKw = tokens.firstOrNull().orEmpty()

            // 去重：同名+同作者（或同名且一方缺作者）保留元数据更丰富的那条
            val bestByKey = LinkedHashMap<String, MainstreamRankBook>()
            fun richness(b: MainstreamRankBook): Int {
                var r = 0
                if (!b.coverUrl.isNullOrBlank()) r += 3
                if (!b.intro.isNullOrBlank()) r += 2
                if (b.author.isNotBlank()) r += 2
                if (!b.category.isNullOrBlank()) r += 1
                return r
            }
            for (b in items) {
                val normTitle = b.title.lowercase()
                    .replace(Regex("[（(【\\[].*?[）)】\\]]"), "")
                    .replace(Regex("[\\s·：:《》\\-]+"), "")
                val normAuthor = b.author.lowercase().replace(Regex("[\\s·/]+"), "")
                val key = if (normAuthor.isNotEmpty()) "$normTitle|$normAuthor" else normTitle
                val existing = bestByKey[key]
                if (existing == null || richness(b) > richness(existing)) {
                    bestByKey[key] = b
                }
            }

            fun relevanceScore(b: MainstreamRankBook): Int {
                val t = b.title.lowercase()
                val a = b.author.lowercase()
                var score = 0
                when {
                    t == kwLower || t == primaryKw -> score += 100
                    t.startsWith(primaryKw) -> score += 72
                    primaryKw.isNotEmpty() && t.contains(primaryKw) -> score += 50
                }
                if (tokens.size >= 2 && tokens.drop(1).any { a.contains(it) }) {
                    score += 45
                } else if (primaryKw.isNotEmpty() && a.contains(primaryKw)) {
                    score += 38
                }
                score += richness(b) * 2
                return score
            }

            return bestByKey.values
                .sortedWith(compareByDescending<MainstreamRankBook> { relevanceScore(it) }.thenBy { it.rank })
                .mapIndexed { idx, b -> b.copy(rank = idx + 1) }
        }

        // ==================== 各平台解析器（纯 JVM 可单测） ====================

        internal fun parseWeReadCategoryJson(
            jsonText: String,
            page: Int,
            startRank: Int = 1
        ): BookstorePageResult {
            val root = runCatching { json.parseToJsonElement(jsonText) as? JsonObject }.getOrNull()
                ?: return BookstorePageResult(emptyList(), page, hasMore = false)
            val booksArr = root["books"] as? JsonArray
                ?: return BookstorePageResult(emptyList(), page, hasMore = false)
            val hasMoreFlag = ((root["hasMore"] as? JsonPrimitive)?.intOrNull ?: 0) == 1
            val out = ArrayList<MainstreamRankBook>(booksArr.size)
            booksArr.forEachIndexed { idx, el ->
                val obj = el as? JsonObject ?: return@forEachIndexed
                val info = obj["bookInfo"] as? JsonObject ?: return@forEachIndexed
                val title = (info["title"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (title.isBlank()) return@forEachIndexed
                val author = (info["author"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                val rawCover = (info["cover"] as? JsonPrimitive)?.contentOrNull?.trim()?.replace("/s_", "/t6_")
                val intro = (info["intro"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val category = (info["category"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val rating = (info["newRating"] as? JsonPrimitive)?.intOrNull?.let { r ->
                    if (r > 0) "推荐 ${r / 10.0}%" else null
                }
                out.add(
                    MainstreamRankBook(
                        rank = startRank + idx,
                        title = title,
                        author = author,
                        coverUrl = normalizeUrl(rawCover),
                        intro = intro,
                        category = category,
                        badge = rating,
                        platformId = MALL_WEREAD,
                        platformName = "微信读书",
                        mediaType = 0
                    )
                )
            }
            return BookstorePageResult(
                books = out,
                page = page,
                hasMore = hasMoreFlag && out.isNotEmpty()
            )
        }

        internal fun parseZonghengStoreHtml(
            html: String,
            page: Int,
            startRank: Int = 1
        ): BookstorePageResult {
            val doc = Jsoup.parse(html, "https://book.zongheng.com/")
            val boxes = doc.select("div.bookbox")
            val out = ArrayList<MainstreamRankBook>(boxes.size)
            val seen = HashSet<String>()
            boxes.forEach { box ->
                val title = box.selectFirst("div.bookname a")?.text()?.trim().orEmpty()
                if (title.isBlank() || !seen.add(title)) return@forEach
                val links = box.select("div.bookilnk a")
                val author = links.getOrNull(0)?.text()?.trim().orEmpty()
                val category = links.getOrNull(1)?.text()?.trim()?.takeIf { it.isNotBlank() }
                val spans = box.select("div.bookilnk span").map { it.text().replace("\u00A0", " ").trim() }
                    .filter { it.isNotEmpty() }
                val badge = spans.take(2).joinToString(" · ").takeIf { it.isNotBlank() }
                val intro = box.selectFirst("div.bookintro")?.text()?.trim()?.takeIf { it.isNotBlank() }
                val rawCover = box.selectFirst("div.bookimg img")?.attr("src")
                out.add(
                    MainstreamRankBook(
                        rank = startRank + out.size,
                        title = title,
                        author = author,
                        coverUrl = normalizeUrl(rawCover),
                        intro = intro,
                        category = category,
                        badge = badge,
                        platformId = MALL_ZONGHENG,
                        platformName = "纵横",
                        mediaType = 0
                    )
                )
            }
            val hasNextPage = doc.selectFirst("a.scrollpage[page=${page + 1}], a.next") != null || out.size >= 40
            return BookstorePageResult(
                books = out,
                page = page,
                hasMore = out.isNotEmpty() && hasNextPage
            )
        }

        internal fun parseZonghengSearchJson(jsonText: String): List<MainstreamRankBook> {
            val root = runCatching { json.parseToJsonElement(jsonText) as? JsonObject }.getOrNull() ?: return emptyList()
            val list = ((root["data"] as? JsonObject)?.get("datas") as? JsonObject)?.get("list") as? JsonArray
                ?: return emptyList()
            val out = ArrayList<MainstreamRankBook>(list.size)
            list.forEachIndexed { idx, el ->
                val item = el as? JsonObject ?: return@forEachIndexed
                val rawName = (item["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val title = stripHtmlTags(rawName)
                if (title.isBlank()) return@forEachIndexed
                val author = stripHtmlTags((item["authorName"] as? JsonPrimitive)?.contentOrNull.orEmpty())
                val rawCover = (item["coverUrlNonLogo"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: (item["coverUrl"] as? JsonPrimitive)?.contentOrNull
                val cover = normalizeUrl(rawCover, basePrefix = "https://static.zongheng.com/upload/s_image")
                val intro = stripHtmlTags((item["description"] as? JsonPrimitive)?.contentOrNull.orEmpty())
                    .takeIf { it.isNotBlank() }
                val cate = (item["catePName"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val status = (item["serialStatus"] as? JsonPrimitive)?.intOrNull?.let { if (it == 1) "已完结" else "连载中" }
                out.add(
                    MainstreamRankBook(
                        rank = idx + 1,
                        title = title,
                        author = author,
                        coverUrl = cover,
                        intro = intro,
                        category = cate,
                        badge = status,
                        platformId = MALL_ZONGHENG,
                        platformName = "纵横",
                        mediaType = 0
                    )
                )
            }
            return out
        }

        internal fun parseSfacgStoreHtml(
            html: String,
            page: Int,
            startRank: Int = 1
        ): BookstorePageResult {
            val doc = Jsoup.parse(html, "https://book.sfacg.com/")
            val uls = doc.select("ul.Comic_Pic_List")
            val out = ArrayList<MainstreamRankBook>(uls.size)
            val seen = HashSet<String>()
            uls.forEach { ul ->
                val title = ul.selectFirst("strong a")?.text()?.trim().orEmpty()
                if (title.isBlank() || !seen.add(title)) return@forEach
                val author = ul.selectFirst("a[id*=AuthorLink]")?.text()?.trim().orEmpty()
                val rawCover = ul.selectFirst("img")?.attr("src")
                val infoLi = ul.select("li").getOrNull(1)
                val fullText = infoLi?.text().orEmpty()
                val intro = fullText.substringAfter("简 介：", "").substringAfter("简介：", "")
                    .trim().takeIf { it.isNotBlank() }
                out.add(
                    MainstreamRankBook(
                        rank = startRank + out.size,
                        title = title,
                        author = author,
                        coverUrl = normalizeUrl(rawCover),
                        intro = intro,
                        category = "轻小说",
                        badge = null,
                        platformId = MALL_SFACG,
                        platformName = "菠萝包",
                        mediaType = 0
                    )
                )
            }
            val hasNext = doc.selectFirst("a[href*=PageIndex=${page + 1}]") != null || out.size >= 18
            return BookstorePageResult(books = out, page = page, hasMore = out.isNotEmpty() && hasNext)
        }

        internal fun parseSfacgSearchHtml(html: String): List<MainstreamRankBook> {
            val doc = Jsoup.parse(html, "https://s.sfacg.com/")
            val out = ArrayList<MainstreamRankBook>()
            val seen = HashSet<String>()
            for (ul in doc.select("ul:has(a.orange_link2)")) {
                val title = ul.selectFirst("a.orange_link2")?.text()?.trim().orEmpty()
                if (title.isBlank() || !seen.add(title)) continue
                val rawCover = ul.selectFirst("img")?.attr("src")
                val infoLi = ul.select("li").getOrNull(1)
                val rawHtml = infoLi?.html().orEmpty()
                val lines = rawHtml.split(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE))
                    .map { stripHtmlTags(it).trim() }
                    .filter { it.isNotEmpty() }
                val metaLine = lines.firstOrNull { it.contains("综合信息") }.orEmpty()
                val author = metaLine.substringAfter("综合信息：", "").substringAfter("综合信息:", "")
                    .substringBefore("/").trim()
                val intro = lines.drop(2).joinToString(" ").trim().takeIf { it.isNotBlank() }
                out.add(
                    MainstreamRankBook(
                        rank = out.size + 1,
                        title = title,
                        author = author,
                        coverUrl = normalizeUrl(rawCover),
                        intro = intro,
                        category = "轻小说",
                        badge = null,
                        platformId = MALL_SFACG,
                        platformName = "菠萝包",
                        mediaType = 0
                    )
                )
            }
            return out
        }

        internal fun parseJjwxcMobileSearchHtml(html: String): List<MainstreamRankBook> {
            val doc = Jsoup.parse(html, "https://m.jjwxc.net/")
            val out = ArrayList<MainstreamRankBook>()
            val seen = HashSet<String>()
            for (li in doc.select("li:has(a[href*=/book2/])")) {
                val titleLink = li.selectFirst("a[href*=/book2/]") ?: continue
                val title = titleLink.text().trim()
                if (title.isBlank() || !seen.add(title)) continue
                val author = li.selectFirst("a[href*=/wapauthor/]")?.text()?.trim().orEmpty()
                val badge = li.selectFirst("label.drama_label")?.text()?.trim()?.takeIf { it.isNotBlank() }
                val novelId = Regex("""/book2/(\d+)""").find(titleLink.attr("href"))?.groupValues?.getOrNull(1)
                val coverUrl = novelId?.let { "https://s9-static.jjwxc.net/novelimage.php?novelid=$it" }
                out.add(
                    MainstreamRankBook(
                        rank = out.size + 1,
                        title = title,
                        author = author,
                        coverUrl = coverUrl,
                        intro = null,
                        category = "晋江",
                        badge = badge,
                        platformId = MALL_JJWXC,
                        platformName = "晋江",
                        mediaType = 0
                    )
                )
            }
            return out
        }

        internal fun parse17kStoreHtml(
            html: String,
            page: Int,
            startRank: Int = 1
        ): BookstorePageResult {
            val doc = Jsoup.parse(html, "https://www.17k.com/")
            val rows = doc.select("tr.bg0, tr.bg1")
            val out = ArrayList<MainstreamRankBook>(rows.size)
            val seen = HashSet<String>()
            rows.forEach { tr ->
                val titleLink = tr.selectFirst("td.td3 a.jt") ?: return@forEach
                val title = titleLink.text().trim()
                if (title.isBlank() || !seen.add(title)) return@forEach
                val category = tr.selectFirst("td.td2 a")?.text()?.trim()?.takeIf { it.isNotBlank() }
                val author = tr.selectFirst("td.td6 a")?.text()?.trim().orEmpty()
                val words = tr.selectFirst("td.td5")?.text()?.trim()?.takeIf { it.isNotBlank() }
                val status = tr.selectFirst("td.td8")?.text()?.trim()?.takeIf { it.isNotBlank() }
                val popupId = titleLink.attr("rel").trim().removePrefix("#")
                val popup = popupId.takeIf { it.isNotBlank() }?.let { doc.getElementById(it) }
                val rawCover = popup?.selectFirst("img")?.attr("src")
                val intro = popup?.selectFirst("dd p, dd")?.text()?.trim()?.takeIf { it.isNotBlank() }
                out.add(
                    MainstreamRankBook(
                        rank = startRank + out.size,
                        title = title,
                        author = author,
                        coverUrl = normalizeUrl(rawCover),
                        intro = intro,
                        category = category,
                        badge = listOfNotNull(words, status).joinToString(" · ").takeIf { it.isNotBlank() },
                        platformId = MALL_17K,
                        platformName = "17K",
                        mediaType = 0
                    )
                )
            }
            val hasNext = doc.selectFirst("a[href*=_${page + 1}.html]") != null || out.size >= 25
            return BookstorePageResult(books = out, page = page, hasMore = out.isNotEmpty() && hasNext)
        }

        internal fun parseKuaikanFilterJson(
            jsonText: String,
            page: Int,
            startRank: Int = 1
        ): BookstorePageResult {
            val root = runCatching { json.parseToJsonElement(jsonText) as? JsonObject }.getOrNull()
                ?: return BookstorePageResult(emptyList(), page, hasMore = false)
            val hits = root["hits"] as? JsonObject
                ?: return BookstorePageResult(emptyList(), page, hasMore = false)
            val list = hits["topicMessageList"] as? JsonArray
                ?: return BookstorePageResult(emptyList(), page, hasMore = false)
            val total = (root["total"] as? JsonPrimitive)?.intOrNull ?: 0
            val out = parseKuaikanTopicArray(list, startRank)
            val hasMore = out.isNotEmpty() && (total <= 0 || page * KUAIKAN_PAGE_SIZE < total)
            return BookstorePageResult(books = out, page = page, hasMore = hasMore)
        }

        internal fun parseKuaikanSearchJson(jsonText: String): List<MainstreamRankBook> {
            val root = runCatching { json.parseToJsonElement(jsonText) as? JsonObject }.getOrNull() ?: return emptyList()
            val list = (root["hits"] as? JsonArray)
                ?: ((root["data"] as? JsonObject)?.get("hit") as? JsonArray)
                ?: return emptyList()
            return parseKuaikanTopicArray(list, startRank = 1)
        }

        private fun parseKuaikanTopicArray(list: JsonArray, startRank: Int): List<MainstreamRankBook> {
            val out = ArrayList<MainstreamRankBook>(list.size)
            list.forEachIndexed { idx, el ->
                val item = el as? JsonObject ?: return@forEachIndexed
                val title = (item["title"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (title.isBlank()) return@forEachIndexed
                val author = (item["author_name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                val rawCover = (item["vertical_image_url"] as? JsonPrimitive)?.contentOrNull
                    ?: (item["cover_image_url"] as? JsonPrimitive)?.contentOrNull
                val intro = (item["description"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val cats = (item["category"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.take(2)
                    ?.joinToString(" · ")
                    ?.takeIf { it.isNotBlank() }
                val comicsCount = (item["comics_count"] as? JsonPrimitive)?.intOrNull
                val badge = comicsCount?.takeIf { it > 0 }?.let { "共 $it 话" }
                out.add(
                    MainstreamRankBook(
                        rank = startRank + idx,
                        title = title,
                        author = author,
                        coverUrl = normalizeUrl(rawCover),
                        intro = intro,
                        category = cats,
                        badge = badge,
                        platformId = MALL_KUAIKAN,
                        platformName = "快看漫画",
                        mediaType = 2
                    )
                )
            }
            return out
        }

        internal fun parseQqComicStoreHtml(
            html: String,
            page: Int,
            startRank: Int = 1
        ): BookstorePageResult {
            val doc = Jsoup.parse(html, "https://ac.qq.com/")
            val items = doc.select("li.ret-search-item")
            val out = ArrayList<MainstreamRankBook>(items.size)
            val seen = HashSet<String>()
            items.forEach { el ->
                val titleLink = el.selectFirst("h3.ret-works-title a")
                val title = (titleLink?.attr("title")?.takeIf { it.isNotBlank() } ?: titleLink?.text())
                    ?.trim().orEmpty()
                if (title.isBlank() || !seen.add(title)) return@forEach
                val img = el.selectFirst("div.ret-works-cover img")
                val rawCover = img?.attr("data-original")?.takeIf { it.isNotBlank() }
                    ?: img?.attr("src")?.takeIf { !it.contains("blank.gif") }
                val author = el.selectFirst("p.ret-works-author")?.attr("title")?.trim()
                    ?: el.selectFirst("p.ret-works-author")?.text()?.trim().orEmpty()
                val tags = el.select("p.ret-works-tags span")
                    .map { it.text().trim() }
                    .filter { it.isNotEmpty() && !it.startsWith("人气") }
                    .take(2)
                    .joinToString(" · ")
                    .takeIf { it.isNotBlank() }
                val update = el.selectFirst("span.mod-cover-list-text")?.text()?.trim()?.takeIf { it.isNotBlank() }
                val intro = el.selectFirst("p.ret-works-decs")?.text()?.trim()?.takeIf { it.isNotBlank() }
                out.add(
                    MainstreamRankBook(
                        rank = startRank + out.size,
                        title = title,
                        author = author,
                        coverUrl = normalizeUrl(rawCover),
                        intro = intro,
                        category = tags,
                        badge = update,
                        platformId = MALL_QQCOMIC,
                        platformName = "腾讯动漫",
                        mediaType = 2
                    )
                )
            }
            val hasNext = doc.selectFirst("a.ret-page-next, a[href*=/page/${page + 1}]") != null
            return BookstorePageResult(books = out, page = page, hasMore = out.isNotEmpty() && hasNext)
        }

        internal fun parseMkzhanFilterJson(
            jsonText: String,
            page: Int,
            startRank: Int = 1
        ): BookstorePageResult {
            val root = runCatching { json.parseToJsonElement(jsonText) as? JsonObject }.getOrNull()
                ?: return BookstorePageResult(emptyList(), page, hasMore = false)
            val data = root["data"] as? JsonObject
                ?: return BookstorePageResult(emptyList(), page, hasMore = false)
            val list = data["list"] as? JsonArray
                ?: return BookstorePageResult(emptyList(), page, hasMore = false)
            val out = ArrayList<MainstreamRankBook>(list.size)
            list.forEachIndexed { idx, el ->
                val item = el as? JsonObject ?: return@forEachIndexed
                val title = (item["title"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (title.isBlank()) return@forEachIndexed
                val author = (item["author_title"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                val rawCover = (item["cover"] as? JsonPrimitive)?.contentOrNull
                val intro = (item["feature"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val latest = (item["chapter_title"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val finish = (item["finish"] as? JsonPrimitive)?.contentOrNull == "2"
                val badge = listOfNotNull(latest, if (finish) "已完结" else null)
                    .joinToString(" · ").takeIf { it.isNotBlank() }
                out.add(
                    MainstreamRankBook(
                        rank = startRank + idx,
                        title = title,
                        author = author,
                        coverUrl = normalizeUrl(rawCover),
                        intro = intro,
                        category = "国漫",
                        badge = badge,
                        platformId = MALL_MKZHAN,
                        platformName = "漫客栈",
                        mediaType = 2
                    )
                )
            }
            return BookstorePageResult(books = out, page = page, hasMore = out.size >= 18)
        }

        internal fun parseMkzhanSearchHtml(html: String): List<MainstreamRankBook> {
            val doc = Jsoup.parse(html, "https://www.mkzhan.com/")
            val out = ArrayList<MainstreamRankBook>()
            val seen = HashSet<String>()
            for (el in doc.select("div.common-comic-item")) {
                val title = el.selectFirst("p.comic__title a")?.text()?.trim().orEmpty()
                if (title.isBlank() || !seen.add(title)) continue
                val img = el.selectFirst("img")
                val rawCover = img?.attr("data-src")?.takeIf { it.isNotBlank() } ?: img?.attr("src")
                val intro = el.selectFirst("p.comic-feature")?.text()?.trim()?.takeIf { it.isNotBlank() }
                val update = el.selectFirst("p.comic-update")?.text()?.trim()?.takeIf { it.isNotBlank() }
                out.add(
                    MainstreamRankBook(
                        rank = out.size + 1,
                        title = title,
                        author = "",
                        coverUrl = normalizeUrl(rawCover),
                        intro = intro,
                        category = "漫客栈",
                        badge = update,
                        platformId = MALL_MKZHAN,
                        platformName = "漫客栈",
                        mediaType = 2
                    )
                )
            }
            return out
        }

        internal fun parseDongmanGenreHtml(html: String, genreKey: String): List<MainstreamRankBook> {
            val doc = Jsoup.parse(html, "https://www.dongmanmanhua.cn/")
            val section = doc.selectFirst("div[data-genre=$genreKey], ul[data-genre=$genreKey]")
                ?: doc.selectFirst("h2:contains($genreKey) + ul")
                ?: doc.body()
            val out = ArrayList<MainstreamRankBook>()
            val seen = HashSet<String>()
            for (li in section.select("li:has(p.subj)")) {
                val title = li.selectFirst("p.subj")?.text()?.trim().orEmpty()
                if (title.isBlank() || !seen.add(title)) continue
                val author = li.selectFirst("p.author")?.text()?.trim().orEmpty()
                val genre = li.selectFirst("p.genre, span.genre")?.text()?.trim()?.takeIf { it.isNotBlank() }
                val img = li.selectFirst("img")
                val rawCover = img?.attr("data-url")?.takeIf { it.isNotBlank() }
                    ?: img?.attr("src")?.takeIf { it.startsWith("http") || it.startsWith("//") }
                out.add(
                    MainstreamRankBook(
                        rank = out.size + 1,
                        title = title,
                        author = author,
                        coverUrl = normalizeUrl(rawCover),
                        intro = null,
                        category = genre ?: "咚漫",
                        badge = null,
                        platformId = MALL_DONGMAN,
                        platformName = "咚漫",
                        mediaType = 2
                    )
                )
                if (out.size >= 40) break
            }
            return out
        }

        internal fun parseDongmanSearchHtml(html: String): List<MainstreamRankBook> {
            val doc = Jsoup.parse(html, "https://www.dongmanmanhua.cn/")
            val out = ArrayList<MainstreamRankBook>()
            val seen = HashSet<String>()
            for (el in doc.select("a.card_item")) {
                val title = el.selectFirst("p.subj")?.text()?.trim().orEmpty()
                if (title.isBlank() || !seen.add(title)) continue
                val author = el.selectFirst("p.author")?.text()?.trim().orEmpty()
                val genre = el.selectFirst("span.genre, p.genre")?.text()?.trim()?.takeIf { it.isNotBlank() }
                val rawCover = el.selectFirst("img")?.attr("src")
                out.add(
                    MainstreamRankBook(
                        rank = out.size + 1,
                        title = title,
                        author = author,
                        coverUrl = normalizeUrl(rawCover),
                        intro = null,
                        category = genre ?: "咚漫",
                        badge = null,
                        platformId = MALL_DONGMAN,
                        platformName = "咚漫",
                        mediaType = 2
                    )
                )
            }
            return out
        }
    }
}
