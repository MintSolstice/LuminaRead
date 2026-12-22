package com.luminaread.app.core.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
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

data class BookstorePlatform(
    val id: String,
    val name: String,
    val mediaType: Int,
    val categories: List<BookstoreCategory>,
    val regions: List<BookstoreFilterOption> = emptyList(),
    val statuses: List<BookstoreFilterOption> = emptyList(),
    val sorts: List<BookstoreFilterOption> = emptyList()
)

data class BookstorePageResult(
    val books: List<MainstreamRankBook>,
    val page: Int,
    val hasMore: Boolean
)

/**
 * 大厂公开全分类无限分页书库服务（100% 零 WebView、零反爬破解、开源合规）。
 *
 * - 小说全分类书库：
 *   1. 微信读书（27 个男频/女频/精品/出版全量细分品类，纯 JSON，maxIndex 无限翻页，直连/代理全稳）
 *   2. 纵横网文（20 个男频/女频纯网文全品类，每页 50 本，支持连载/完结与排序筛选 + 无限翻页）
 * - 漫画全分类书库：
 *   1. 快看漫画（23 个全量题材，近万部作品，纯 JSON，支持地区/题材/连载完结/排序四维筛选 + 无限翻页）
 *   2. 腾讯动漫（23 个全量题材，支持题材/连载完结/热门最新筛选 + 无限翻页）
 *
 * 返回统一 [MainstreamRankBook]，点击任意作品无缝复用「流式三维对齐 + 真可看验货找源」引擎。
 */
class MainstreamBookstoreService(
    private val okHttpClient: OkHttpClient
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

    fun platformsForMedia(mediaType: Int): List<BookstorePlatform> =
        if (mediaType == 2) COMIC_PLATFORMS else NOVEL_PLATFORMS

    fun defaultPlatform(mediaType: Int): BookstorePlatform =
        platformsForMedia(mediaType).first()

    suspend fun fetchCategoryPage(
        platformId: String,
        categoryId: String,
        regionId: String = "",
        statusId: String = "",
        sortId: String = "",
        page: Int = 1,
        forceRefresh: Boolean = false
    ): Result<BookstorePageResult> = withContext(Dispatchers.IO) {
        val safePage = page.coerceAtLeast(1)
        val cacheKey = "$platformId|$categoryId|$regionId|$statusId|$sortId|$safePage"
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val cached = pageCache[cacheKey]
            if (cached != null && now - cached.savedAtMs < CACHE_TTL_MS && cached.result.books.isNotEmpty()) {
                return@withContext Result.success(cached.result)
            }
        }
        runCatching {
            val result = when (platformId) {
                STORE_WEREAD -> fetchWeReadCategoryPage(categoryId, safePage)
                STORE_ZONGHENG -> fetchZonghengCategoryPage(categoryId, statusId, sortId, safePage)
                STORE_KUAIKAN -> fetchKuaikanCategoryPage(categoryId, regionId, statusId, sortId, safePage)
                STORE_QQCOMIC -> fetchQqComicCategoryPage(categoryId, statusId, sortId, safePage)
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

    private fun fetchGet(url: String, referer: String? = null, acceptJson: Boolean = false): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA_PC)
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
        storeClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            return resp.body.string()
        }
    }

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
        // categoryId 格式："b0:8101"（男频玄幻）或 "b1:8161"（女频现言）
        val parts = categoryId.split(":")
        val channel = parts.getOrNull(0)?.takeIf { it == "b0" || it == "b1" } ?: "b0"
        val cid = parts.getOrNull(1)?.takeIf { it.all(Char::isDigit) } ?: "0"
        val status = statusId.takeIf { it in setOf("s9", "s0", "s1") } ?: "s9"
        val order = sortId.takeIf { it in setOf("u0", "u1", "u6", "u9", "u2") } ?: "u0"
        val url = "https://book.zongheng.com/store/c$cid/c0/$channel/$order/p$page/v9/$status/t0/u0/i1/ALL.html"
        val html = fetchGet(url, referer = "https://book.zongheng.com/store.html")
        return parseZonghengStoreHtml(html, page, startRank = (page - 1) * 50 + 1)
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

    companion object {
        const val STORE_WEREAD = "weread_store"
        const val STORE_ZONGHENG = "zongheng_store"
        const val STORE_KUAIKAN = "kuaikan_store"
        const val STORE_QQCOMIC = "qqcomic_store"

        private const val CACHE_TTL_MS = 20 * 60 * 1000L
        private const val WEREAD_PAGE_SIZE = 20
        private const val KUAIKAN_PAGE_SIZE = 20
        private const val UA_PC =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        val NOVEL_PLATFORMS: List<BookstorePlatform> = listOf(
            BookstorePlatform(
                id = STORE_WEREAD,
                name = "微信读书书库",
                mediaType = 0,
                categories = listOf(
                    BookstoreCategory("1900000", "男频全部"),
                    BookstoreCategory("1900001", "东方玄幻"),
                    BookstoreCategory("1900003", "仙侠武侠"),
                    BookstoreCategory("1900002", "都市小说"),
                    BookstoreCategory("1900006", "奇幻异界"),
                    BookstoreCategory("1900008", "历史架空"),
                    BookstoreCategory("1900010", "科幻未来"),
                    BookstoreCategory("1900009", "游戏竞技"),
                    BookstoreCategory("1900005", "异术超能"),
                    BookstoreCategory("1900011", "时空穿梭"),
                    BookstoreCategory("1900007", "同人衍生"),
                    BookstoreCategory("2000000", "女频全部"),
                    BookstoreCategory("2000003", "现代言情"),
                    BookstoreCategory("2000001", "穿越架空"),
                    BookstoreCategory("2000005", "古言精品"),
                    BookstoreCategory("2000004", "玄幻言情"),
                    BookstoreCategory("2000008", "仙侠奇缘"),
                    BookstoreCategory("2000007", "宫闱宅斗"),
                    BookstoreCategory("2000002", "豪门世家"),
                    BookstoreCategory("2000006", "快穿小说"),
                    BookstoreCategory("100000", "精品小说"),
                    BookstoreCategory("100008", "悬疑推理"),
                    BookstoreCategory("100004", "科幻经典"),
                    BookstoreCategory("100005", "战争军旅"),
                    BookstoreCategory("100001", "社会现实"),
                    BookstoreCategory("100003", "青春文学"),
                    BookstoreCategory("200000", "历史纪实"),
                    BookstoreCategory("300000", "经典文学")
                )
            ),
            BookstorePlatform(
                id = STORE_ZONGHENG,
                name = "纵横网文库",
                mediaType = 0,
                categories = listOf(
                    BookstoreCategory("b0:0", "男频全部"),
                    BookstoreCategory("b0:8101", "玄幻奇幻"),
                    BookstoreCategory("b0:8102", "武侠仙侠"),
                    BookstoreCategory("b0:8103", "都市娱乐"),
                    BookstoreCategory("b0:8104", "历史架空"),
                    BookstoreCategory("b0:8105", "科幻未来"),
                    BookstoreCategory("b0:8106", "悬疑灵异"),
                    BookstoreCategory("b0:8107", "游戏竞技"),
                    BookstoreCategory("b0:8108", "二次元"),
                    BookstoreCategory("b0:8109", "现实题材"),
                    BookstoreCategory("b0:8110", "体育竞技"),
                    BookstoreCategory("b0:8111", "军事战争"),
                    BookstoreCategory("b1:0", "女频全部"),
                    BookstoreCategory("b1:8161", "现代言情"),
                    BookstoreCategory("b1:8162", "古代言情"),
                    BookstoreCategory("b1:8163", "幻想言情"),
                    BookstoreCategory("b1:8164", "衍生言情"),
                    BookstoreCategory("b1:8165", "女频竞技"),
                    BookstoreCategory("b1:8166", "现实情感"),
                    BookstoreCategory("b1:8167", "纯爱佳作")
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
            )
        )

        val COMIC_PLATFORMS: List<BookstorePlatform> = listOf(
            BookstorePlatform(
                id = STORE_KUAIKAN,
                name = "快看漫画库",
                mediaType = 2,
                categories = listOf(
                    BookstoreCategory("0", "全部题材"),
                    BookstoreCategory("67", "热血"),
                    BookstoreCategory("63", "玄幻"),
                    BookstoreCategory("22", "奇幻"),
                    BookstoreCategory("20", "恋爱"),
                    BookstoreCategory("46", "古风"),
                    BookstoreCategory("80", "穿越"),
                    BookstoreCategory("89", "重生"),
                    BookstoreCategory("86", "系统"),
                    BookstoreCategory("65", "悬疑"),
                    BookstoreCategory("81", "恐怖"),
                    BookstoreCategory("68", "异能"),
                    BookstoreCategory("91", "末世"),
                    BookstoreCategory("48", "都市"),
                    BookstoreCategory("74", "校园"),
                    BookstoreCategory("77", "大女主"),
                    BookstoreCategory("52", "总裁"),
                    BookstoreCategory("71", "搞笑"),
                    BookstoreCategory("23", "剧情"),
                    BookstoreCategory("62", "萌系"),
                    BookstoreCategory("85", "武侠"),
                    BookstoreCategory("92", "非人类"),
                    BookstoreCategory("54", "正能量")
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
            BookstorePlatform(
                id = STORE_QQCOMIC,
                name = "腾讯动漫库",
                mediaType = 2,
                categories = listOf(
                    BookstoreCategory("0", "全部题材"),
                    BookstoreCategory("101", "玄幻"),
                    BookstoreCategory("102", "奇幻"),
                    BookstoreCategory("105", "恋爱"),
                    BookstoreCategory("2013", "战斗"),
                    BookstoreCategory("2001", "古风"),
                    BookstoreCategory("2004", "穿越"),
                    BookstoreCategory("2005", "重生"),
                    BookstoreCategory("2007", "系统"),
                    BookstoreCategory("103", "异能"),
                    BookstoreCategory("104", "冒险"),
                    BookstoreCategory("108", "科幻"),
                    BookstoreCategory("112", "悬疑"),
                    BookstoreCategory("2012", "灵异"),
                    BookstoreCategory("2011", "末日"),
                    BookstoreCategory("110", "恐怖"),
                    BookstoreCategory("3003", "搞笑"),
                    BookstoreCategory("106", "剧情"),
                    BookstoreCategory("109", "动作"),
                    BookstoreCategory("113", "日常"),
                    BookstoreCategory("114", "竞技"),
                    BookstoreCategory("115", "武侠"),
                    BookstoreCategory("116", "历史")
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
            )
        )

        private fun normalizeUrl(raw: String?): String? {
            val s = raw?.trim().orEmpty()
            if (s.isEmpty()) return null
            return when {
                s.startsWith("//") -> "https:$s"
                s.startsWith("http://") -> "https://${s.removePrefix("http://")}"
                s.startsWith("https://") -> s
                else -> null
            }
        }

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
                        platformId = STORE_WEREAD,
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
                        platformId = STORE_ZONGHENG,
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
                        platformId = STORE_KUAIKAN,
                        platformName = "快看漫画",
                        mediaType = 2
                    )
                )
            }
            val hasMore = out.isNotEmpty() && (total <= 0 || page * KUAIKAN_PAGE_SIZE < total)
            return BookstorePageResult(
                books = out,
                page = page,
                hasMore = hasMore
            )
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
                        platformId = STORE_QQCOMIC,
                        platformName = "腾讯动漫",
                        mediaType = 2
                    )
                )
            }
            val hasNext = doc.selectFirst("a.ret-page-next, a[href*=/page/${page + 1}]") != null
            return BookstorePageResult(
                books = out,
                page = page,
                hasMore = out.isNotEmpty() && hasNext
            )
        }
    }
}
