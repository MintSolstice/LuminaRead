package com.luminaread.app.core.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class MainstreamRankSubBoard(
    val id: String,
    val title: String,
    val platformId: String,
    val mediaType: Int
)

data class MainstreamRankPlatform(
    val id: String,
    val name: String,
    val mediaType: Int,
    val subBoards: List<MainstreamRankSubBoard>
)

data class MainstreamRankBook(
    val rank: Int,
    val title: String,
    val author: String,
    val coverUrl: String?,
    val intro: String?,
    val category: String?,
    val badge: String?,
    val platformId: String,
    val platformName: String,
    val mediaType: Int
)

/**
 * 国内直连实测明文可用的主流小说/漫画公开风向榜服务（100% 零 WebView、零反爬破解、开源合规）。
 *
 * - 一级按平台切换（小说：起点 / 七猫 / 纵横 / 微信读书；漫画：B站漫画 / 快看漫画 / 腾讯动漫）
 * - 二级按精准子榜切换（男频大热 / 女频大热 / 畅销 / 月票 / 国漫 / 日漫 / 韩漫 / 人气 / 飙升等）
 * - 内置 30 分钟轻量内存缓存，支持强制刷新；单平台故障隔离互不影响。
 */
class MainstreamRankService(
    private val okHttpClient: OkHttpClient
) {
    private data class CacheEntry(
        val savedAtMs: Long,
        val books: List<MainstreamRankBook>
    )

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    private val rankClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun platformsForMedia(mediaType: Int): List<MainstreamRankPlatform> =
        if (mediaType == 2) COMIC_PLATFORMS else NOVEL_PLATFORMS

    fun peekCached(platformId: String, boardId: String): List<MainstreamRankBook>? {
        val key = "$platformId::$boardId"
        return cache[key]?.books?.takeIf { it.isNotEmpty() }
    }

    suspend fun fetchRankBooks(
        platformId: String,
        boardId: String,
        forceRefresh: Boolean = false
    ): Result<List<MainstreamRankBook>> = withContext(Dispatchers.IO) {
        val key = "$platformId::$boardId"
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val hit = cache[key]
            if (hit != null && now - hit.savedAtMs < CACHE_TTL_MS && hit.books.isNotEmpty()) {
                return@withContext Result.success(hit.books)
            }
        }
        runCatching {
            val books = when (platformId) {
                PLATFORM_FANQIE -> fetchFanqieRank(boardId)
                PLATFORM_QIDIAN -> fetchQidianRank(boardId)
                PLATFORM_QIMAO -> fetchQimaoRank(boardId)
                PLATFORM_ZONGHENG -> fetchZonghengRank(boardId)
                PLATFORM_WEREAD -> fetchWeReadRank(boardId)
                PLATFORM_JJWXC -> fetchJjwxcRank(boardId)
                PLATFORM_SFACG -> fetchSfacgRank(boardId)
                PLATFORM_17K -> fetch17kRank(boardId)
                PLATFORM_BILICOMIC -> fetchBiliComicRank(boardId)
                PLATFORM_KUAIKAN -> fetchKuaikanRank(boardId)
                PLATFORM_QQCOMIC -> fetchQqComicRank(boardId)
                PLATFORM_MKZHAN -> fetchMkzhanRank(boardId)
                PLATFORM_DONGMAN -> fetchDongmanRank(boardId)
                else -> emptyList()
            }
            if (books.isEmpty()) {
                throw IllegalStateException("该榜单暂未拉取到有效数据")
            }
            cache[key] = CacheEntry(now, books)
            books
        }
    }

    private fun fetchGet(
        url: String,
        mobileUa: Boolean = false,
        referer: String? = null,
        acceptJson: Boolean = false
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
                if (acceptJson) header("X-Requested-With", "XMLHttpRequest")
            }
            .get()
            .build()
        rankClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            return resp.body.string()
        }
    }

    private fun fetchPostJson(
        url: String,
        jsonBody: String,
        referer: String? = null,
        origin: String? = null
    ): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA_PC)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .apply {
                if (!referer.isNullOrBlank()) header("Referer", referer)
                if (!origin.isNullOrBlank()) header("Origin", origin)
            }
            .post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        rankClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            return resp.body.string()
        }
    }

    private fun fetchQidianRank(boardId: String): List<MainstreamRankBook> {
        val slug = when (boardId) {
            "hotsales", "yuepiao", "readindex", "newfans" -> boardId
            else -> "hotsales"
        }
        val html = fetchGet("https://m.qidian.com/rank/$slug", mobileUa = true)
        return parseQidianMobileHtml(html)
    }

    private fun fetchQimaoRank(boardId: String): List<MainstreamRankBook> {
        // 优先走七猫官方公开榜单 JSON 接口（抗 HTML 改版与移动/代理适配问题），异常时自动回退网页解析
        val (isGirl, rankType, htmlPath) = when (boardId) {
            "boy_hot" -> Triple(0, 1, "boy/hot/date")
            "girl_hot" -> Triple(1, 1, "girl/hot/date")
            "boy_new" -> Triple(0, 2, "boy/new/date")
            "girl_new" -> Triple(1, 2, "girl/new/date")
            "boy_over" -> Triple(0, 3, "boy/over/date")
            "girl_over" -> Triple(1, 3, "girl/over/date")
            "boy_update" -> Triple(0, 6, "boy/update/date")
            else -> Triple(0, 1, "boy/hot/date")
        }
        val referer = "https://www.qimao.com/paihang/$htmlPath/"
        val apiBooks = runCatching {
            val jsonText = fetchGet(
                url = "https://www.qimao.com/api/rank/book-list?is_girl=$isGirl&rank_type=$rankType&date_type=1&page=1",
                mobileUa = false,
                referer = referer,
                acceptJson = true
            )
            parseQimaoApiJson(jsonText)
        }.getOrDefault(emptyList())
        if (apiBooks.isNotEmpty()) return apiBooks

        val html = fetchGet(referer, mobileUa = false, referer = "https://www.qimao.com/")
        return parseQimaoHtml(html)
    }

    private fun fetchZonghengRank(boardId: String): List<MainstreamRankBook> {
        val html = fetchGet(
            url = "https://www.zongheng.com/rank?nav=monthly-ticket&rankType=1",
            mobileUa = false,
            referer = "https://www.zongheng.com/"
        )
        val listKey = when (boardId) {
            "month_ticket" -> "monthTicketRankList"
            "popular" -> "popularRankList"
            "new_order" -> "newOrderRankList"
            "click" -> "clickRankList"
            "new_book" -> "newBookRankList"
            "recommend" -> "recommendRankList"
            else -> "monthTicketRankList"
        }
        return parseZonghengNuxtHtml(html, listKey)
    }

    private fun fetchWeReadRank(boardId: String): List<MainstreamRankBook> {
        val cat = when (boardId) {
            "all", "rising", "hot_search", "newbook", "general_novel_rising" -> boardId
            else -> "all"
        }
        val jsonText = fetchGet(
            url = "https://weread.qq.com/web/bookListInCategory/$cat?rank=1",
            mobileUa = false,
            referer = "https://weread.qq.com/",
            acceptJson = true
        )
        return parseWeReadJson(jsonText)
    }

    private fun fetchBiliComicRank(boardId: String): List<MainstreamRankBook> {
        val rankId = boardId.toIntOrNull() ?: 1
        val jsonText = fetchPostJson(
            url = "https://manga.bilibili.com/twirp/comic.v1.Comic/GetRankInfo?device=pc&platform=web",
            jsonBody = "{\"id\":$rankId}",
            referer = "https://manga.bilibili.com/ranking/nansheng",
            origin = "https://manga.bilibili.com"
        )
        return parseBiliComicJson(jsonText)
    }

    private fun fetchKuaikanRank(boardId: String): List<MainstreamRankBook> {
        val rankId = boardId.toIntOrNull() ?: 9
        val jsonText = fetchGet(
            url = "https://www.kuaikanmanhua.com/v2/pweb/rank/topics?rank_id=$rankId",
            mobileUa = false,
            referer = "https://www.kuaikanmanhua.com/ranking/",
            acceptJson = true
        )
        return parseKuaikanJson(jsonText)
    }

    private fun fetchQqComicRank(boardId: String): List<MainstreamRankBook> {
        val slug = when (boardId) {
            "changxiao", "pay" -> "changxiao"
            "zhenxiang", "mt" -> "zhenxiang"
            "xinzuo", "new", "pgv" -> "xinzuo"
            else -> "changxiao"
        }
        val html = fetchGet(
            url = "https://m.ac.qq.com/rank/$slug",
            mobileUa = true,
            referer = "https://m.ac.qq.com/"
        )
        return parseQqComicMobileHtml(html)
    }

    private fun fetchJjwxcRank(boardId: String): List<MainstreamRankBook> {
        // boardId 格式："yq:0"（言情第0个有效榜）/ "yq:1" / "nocp:0" / "bh:0"
        val parts = boardId.split(":")
        val channel = parts.getOrNull(0)?.takeIf { it in setOf("yq", "nocp", "bh") } ?: "yq"
        val blockIndex = parts.getOrNull(1)?.toIntOrNull() ?: 0
        val jsonText = fetchGet(
            url = "https://app-cdn.jjwxc.net/bookstore/getFullPage?channel=$channel&version=3",
            mobileUa = true,
            acceptJson = true
        )
        return parseJjwxcFullPageJson(jsonText, blockIndex)
    }

    private fun fetchSfacgRank(boardId: String): List<MainstreamRankBook> {
        val html = fetchGet("https://book.sfacg.com/rank/", mobileUa = false, referer = "https://book.sfacg.com/")
        val boardIdx = boardId.toIntOrNull() ?: 0
        return parseSfacgRankHtml(html, boardIdx)
    }

    private fun fetchFanqieRank(boardId: String): List<MainstreamRankBook> {
        return when (boardId) {
            "top" -> {
                val jsonText = fetchGet(
                    url = "https://fanqienovel.com/api/author/misc/top_book_list/v1/?limit=30&offset=0",
                    mobileUa = false,
                    referer = "https://fanqienovel.com/",
                    acceptJson = true
                )
                parseFanqieTopBookListJson(jsonText)
            }
            "male_hot" -> {
                val jsonText = fetchGet(
                    url = "https://novel.snssdk.com/api/novel/channel/homepage/rank/rank_list/v2/?aid=1967&limit=30&offset=0&side_type=1&type=1",
                    mobileUa = true,
                    acceptJson = true
                )
                parseFanqieRankListV2Json(jsonText)
            }
            else -> {
                val jsonText = fetchGet(
                    url = "https://novel.snssdk.com/api/novel/channel/homepage/rank/rank_list/v2/?aid=1967&limit=30&offset=0&side_type=2&type=1",
                    mobileUa = true,
                    acceptJson = true
                )
                parseFanqieRankListV2Json(jsonText)
            }
        }
    }

    private fun fetch17kRank(boardId: String): List<MainstreamRankBook> {
        val path = when (boardId) {
            "subscribe" -> "01_subscribe/01_subscribe__top_100_pc.html"
            "finished" -> "01_subscribe/01_subscribe_finished_top_100_pc.html"
            "man" -> "06_vipclick/06_vipclick_cnl_man_top_100_pc.html"
            "mm" -> "06_vipclick/06_vipclick_cnl_mm_top_100_pc.html"
            "new" -> "06_vipclick/06_vipclick_new_top_100_pc.html"
            "free" -> "06_vipclick/06_click_freeBook_top_100_pc.html"
            else -> "01_subscribe/01_subscribe__top_100_pc.html"
        }
        val html = fetchGet("https://www.17k.com/top/refactor/top100/$path", mobileUa = false, referer = "https://www.17k.com/top/")
        return parse17kTop100Html(html)
    }

    private fun fetchMkzhanRank(boardId: String): List<MainstreamRankBook> {
        val slug = when (boardId) {
            "popularity", "ascension", "collection", "ticket", "score", "latest" -> boardId
            else -> "popularity"
        }
        val html = fetchGet("https://www.mkzhan.com/top/$slug/", mobileUa = false, referer = "https://www.mkzhan.com/top/")
        return parseMkzhanTopHtml(html)
    }

    private fun fetchDongmanRank(boardId: String): List<MainstreamRankBook> {
        val html = fetchGet("https://www.dongmanmanhua.cn/top", mobileUa = false, referer = "https://www.dongmanmanhua.cn/")
        return parseDongmanTopHtml(html)
    }

    companion object {
        const val PLATFORM_FANQIE = "fanqie"
        const val PLATFORM_QIDIAN = "qidian"
        const val PLATFORM_QIMAO = "qimao"
        const val PLATFORM_ZONGHENG = "zongheng"
        const val PLATFORM_WEREAD = "weread"
        const val PLATFORM_JJWXC = "jjwxc"
        const val PLATFORM_SFACG = "sfacg"
        const val PLATFORM_17K = "17k"

        const val PLATFORM_BILICOMIC = "bilicomic"
        const val PLATFORM_KUAIKAN = "kuaikan"
        const val PLATFORM_QQCOMIC = "qqcomic"
        const val PLATFORM_MKZHAN = "mkzhan"
        const val PLATFORM_DONGMAN = "dongman"

        private const val CACHE_TTL_MS = 30 * 60 * 1000L
        private const val UA_MOBILE =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        private const val UA_PC =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        val NOVEL_PLATFORMS: List<MainstreamRankPlatform> = listOf(
            MainstreamRankPlatform(
                id = PLATFORM_QIDIAN,
                name = "起点",
                mediaType = 0,
                subBoards = listOf(
                    MainstreamRankSubBoard("hotsales", "畅销榜", PLATFORM_QIDIAN, 0),
                    MainstreamRankSubBoard("yuepiao", "月票榜", PLATFORM_QIDIAN, 0),
                    MainstreamRankSubBoard("readindex", "阅读指数", PLATFORM_QIDIAN, 0),
                    MainstreamRankSubBoard("newfans", "书友热推", PLATFORM_QIDIAN, 0)
                )
            ),
            MainstreamRankPlatform(
                id = PLATFORM_WEREAD,
                name = "微信读书",
                mediaType = 0,
                subBoards = listOf(
                    MainstreamRankSubBoard("general_novel_rising", "小说飙升", PLATFORM_WEREAD, 0),
                    MainstreamRankSubBoard("rising", "全站飙升", PLATFORM_WEREAD, 0),
                    MainstreamRankSubBoard("hot_search", "热搜榜", PLATFORM_WEREAD, 0),
                    MainstreamRankSubBoard("all", "总榜神作", PLATFORM_WEREAD, 0),
                    MainstreamRankSubBoard("newbook", "新书榜", PLATFORM_WEREAD, 0)
                )
            ),
            MainstreamRankPlatform(
                id = PLATFORM_ZONGHENG,
                name = "纵横",
                mediaType = 0,
                subBoards = listOf(
                    MainstreamRankSubBoard("month_ticket", "月票榜", PLATFORM_ZONGHENG, 0),
                    MainstreamRankSubBoard("popular", "人气榜", PLATFORM_ZONGHENG, 0),
                    MainstreamRankSubBoard("new_order", "畅销榜", PLATFORM_ZONGHENG, 0),
                    MainstreamRankSubBoard("click", "点击榜", PLATFORM_ZONGHENG, 0),
                    MainstreamRankSubBoard("new_book", "新书榜", PLATFORM_ZONGHENG, 0),
                    MainstreamRankSubBoard("recommend", "推荐榜", PLATFORM_ZONGHENG, 0)
                )
            ),
            MainstreamRankPlatform(
                id = PLATFORM_QIMAO,
                name = "七猫",
                mediaType = 0,
                subBoards = listOf(
                    MainstreamRankSubBoard("boy_hot", "男频大热", PLATFORM_QIMAO, 0),
                    MainstreamRankSubBoard("girl_hot", "女频大热", PLATFORM_QIMAO, 0),
                    MainstreamRankSubBoard("boy_new", "男频新书", PLATFORM_QIMAO, 0),
                    MainstreamRankSubBoard("girl_new", "女频新书", PLATFORM_QIMAO, 0),
                    MainstreamRankSubBoard("boy_over", "男频完结", PLATFORM_QIMAO, 0),
                    MainstreamRankSubBoard("girl_over", "女频完结", PLATFORM_QIMAO, 0),
                    MainstreamRankSubBoard("boy_update", "热门连载", PLATFORM_QIMAO, 0)
                )
            ),
            MainstreamRankPlatform(
                id = PLATFORM_JJWXC,
                name = "晋江",
                mediaType = 0,
                subBoards = listOf(
                    MainstreamRankSubBoard("yq:1", "言情强推", PLATFORM_JJWXC, 0),
                    MainstreamRankSubBoard("yq:2", "封面推荐", PLATFORM_JJWXC, 0),
                    MainstreamRankSubBoard("yq:4", "言情馆藏", PLATFORM_JJWXC, 0),
                    MainstreamRankSubBoard("nocp:1", "无CP佳作", PLATFORM_JJWXC, 0),
                    MainstreamRankSubBoard("bh:1", "百合佳作", PLATFORM_JJWXC, 0)
                )
            ),
            MainstreamRankPlatform(
                id = PLATFORM_SFACG,
                name = "菠萝包",
                mediaType = 0,
                subBoards = listOf(
                    MainstreamRankSubBoard("0", "月票总榜", PLATFORM_SFACG, 0),
                    MainstreamRankSubBoard("1", "点击热榜", PLATFORM_SFACG, 0),
                    MainstreamRankSubBoard("2", "新书热榜", PLATFORM_SFACG, 0)
                )
            )
        )

        val COMIC_PLATFORMS: List<MainstreamRankPlatform> = listOf(
            MainstreamRankPlatform(
                id = PLATFORM_BILICOMIC,
                name = "B站漫画",
                mediaType = 2,
                subBoards = listOf(
                    MainstreamRankSubBoard("1", "国漫榜", PLATFORM_BILICOMIC, 2),
                    MainstreamRankSubBoard("0", "日漫榜", PLATFORM_BILICOMIC, 2),
                    MainstreamRankSubBoard("2", "韩漫榜", PLATFORM_BILICOMIC, 2),
                    MainstreamRankSubBoard("11", "男生榜", PLATFORM_BILICOMIC, 2),
                    MainstreamRankSubBoard("12", "女生榜", PLATFORM_BILICOMIC, 2),
                    MainstreamRankSubBoard("7", "新作榜", PLATFORM_BILICOMIC, 2),
                    MainstreamRankSubBoard("5", "宝藏榜", PLATFORM_BILICOMIC, 2),
                    MainstreamRankSubBoard("13", "完结榜", PLATFORM_BILICOMIC, 2)
                )
            ),
            MainstreamRankPlatform(
                id = PLATFORM_KUAIKAN,
                name = "快看漫画",
                mediaType = 2,
                subBoards = listOf(
                    MainstreamRankSubBoard("9", "人气榜", PLATFORM_KUAIKAN, 2),
                    MainstreamRankSubBoard("7", "飙升榜", PLATFORM_KUAIKAN, 2),
                    MainstreamRankSubBoard("4", "畅销榜", PLATFORM_KUAIKAN, 2),
                    MainstreamRankSubBoard("2", "新作榜", PLATFORM_KUAIKAN, 2),
                    MainstreamRankSubBoard("11", "韩漫榜", PLATFORM_KUAIKAN, 2),
                    MainstreamRankSubBoard("10", "日漫榜", PLATFORM_KUAIKAN, 2),
                    MainstreamRankSubBoard("6", "恋爱榜", PLATFORM_KUAIKAN, 2),
                    MainstreamRankSubBoard("25", "剧情榜", PLATFORM_KUAIKAN, 2)
                )
            ),
            MainstreamRankPlatform(
                id = PLATFORM_QQCOMIC,
                name = "腾讯动漫",
                mediaType = 2,
                subBoards = listOf(
                    MainstreamRankSubBoard("changxiao", "畅销榜", PLATFORM_QQCOMIC, 2),
                    MainstreamRankSubBoard("zhenxiang", "人气热推", PLATFORM_QQCOMIC, 2),
                    MainstreamRankSubBoard("xinzuo", "新作榜", PLATFORM_QQCOMIC, 2)
                )
            ),
            MainstreamRankPlatform(
                id = PLATFORM_DONGMAN,
                name = "咚漫",
                mediaType = 2,
                subBoards = listOf(
                    MainstreamRankSubBoard("top", "人气总榜", PLATFORM_DONGMAN, 2)
                )
            )
        )

        private fun normalizeCoverUrl(raw: String?): String? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            val withScheme = when {
                trimmed.startsWith("//") -> "https:$trimmed"
                trimmed.startsWith("http://") -> "https://${trimmed.removePrefix("http://")}"
                trimmed.startsWith("https://") -> trimmed
                else -> return null
            }
            return CoverUrlResolver.rewriteByteDanceNovelCover(withScheme)
        }

        internal fun parseQidianMobileHtml(html: String): List<MainstreamRankBook> {
            val doc = Jsoup.parse(html, "https://m.qidian.com/")
            val items = doc.select("div.y-list__item")
            val out = ArrayList<MainstreamRankBook>(items.size)
            items.forEachIndexed { idx, el ->
                val title = el.selectFirst("h2")?.text()?.trim().orEmpty()
                if (title.isBlank()) return@forEachIndexed
                val img = el.selectFirst("img")
                val rawCover = img?.attr("data-src")?.takeIf { it.isNotBlank() }
                    ?: img?.attr("src")?.takeIf { !it.contains("b412ecf2") }
                val desc = el.selectFirst("p[class*=bookDesc]")?.text()?.trim()?.takeIf { it.isNotBlank() }
                val sub = el.selectFirst("p[class*=subTitle]")?.text()?.trim().orEmpty()
                val parts = sub.split("·").map { it.trim() }.filter { it.isNotEmpty() }
                val author = parts.getOrNull(0).orEmpty()
                val category = parts.getOrNull(1)
                val wordBadge = parts.getOrNull(2)
                out.add(
                    MainstreamRankBook(
                        rank = idx + 1,
                        title = title,
                        author = author,
                        coverUrl = normalizeCoverUrl(rawCover),
                        intro = desc,
                        category = category,
                        badge = wordBadge,
                        platformId = PLATFORM_QIDIAN,
                        platformName = "起点",
                        mediaType = 0
                    )
                )
            }
            return out
        }

        internal fun parseQimaoApiJson(jsonText: String): List<MainstreamRankBook> {
            val root = runCatching { json.parseToJsonElement(jsonText) as? JsonObject }.getOrNull() ?: return emptyList()
            val data = root["data"] as? JsonObject ?: return emptyList()
            val list = (data["table_data"] as? JsonArray) ?: (data["list"] as? JsonArray) ?: return emptyList()
            val out = ArrayList<MainstreamRankBook>(list.size)
            val seen = HashSet<String>()
            list.forEach { el ->
                val obj = el as? JsonObject ?: return@forEach
                val title = (obj["title"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (title.isBlank() || !seen.add(title)) return@forEach
                val author = (obj["author"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                val rawCover = (obj["image_link"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
                    ?: (obj["cover"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
                val intro = (obj["intro"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()
                    ?.takeIf { it.isNotBlank() }
                val cat1 = (obj["category1_name"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()
                val cat2 = (obj["category2_name"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()
                val category = listOfNotNull(cat1?.takeIf { it.isNotBlank() }, cat2?.takeIf { it.isNotBlank() })
                    .distinct()
                    .take(2)
                    .joinToString(" · ")
                    .takeIf { it.isNotBlank() }
                val words = (obj["words_num"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()
                    ?.takeIf { it.isNotBlank() }
                val isOver = (obj["is_over"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull == "1"
                val badge = listOfNotNull(words, if (isOver) "完结" else null)
                    .joinToString(" · ")
                    .takeIf { it.isNotBlank() }
                out.add(
                    MainstreamRankBook(
                        rank = out.size + 1,
                        title = title,
                        author = author,
                        coverUrl = normalizeCoverUrl(rawCover),
                        intro = intro,
                        category = category,
                        badge = badge,
                        platformId = PLATFORM_QIMAO,
                        platformName = "七猫",
                        mediaType = 0
                    )
                )
            }
            return out
        }

        internal fun parseQimaoHtml(html: String): List<MainstreamRankBook> {
            val doc = Jsoup.parse(html, "https://www.qimao.com/")
            val titleLinks = doc.select("a.s-book-title, .s-book-title a")
            val out = ArrayList<MainstreamRankBook>(titleLinks.size)
            val seen = HashSet<String>()
            titleLinks.forEach { link ->
                val title = link.text().trim()
                if (title.isBlank() || !seen.add(title)) return@forEach
                val container = link.closest("li") ?: link.parent()?.parent()?.parent()
                val infoLinks = container?.select("span.s-book-info a").orEmpty()
                val author = infoLinks.firstOrNull { it.attr("href").contains("/zuozhe/") }?.text()?.trim()
                    ?: infoLinks.firstOrNull()?.text()?.trim().orEmpty()
                val category = infoLinks.drop(1).firstOrNull()?.text()?.trim()
                val badge = container?.select("span.s-book-info em")?.map { it.text().trim() }
                    ?.lastOrNull { it.contains("万字") || it.contains("完结") || it.contains("连载") }
                val intro = container?.selectFirst("span.s-book-intro, p.s-book-intro")?.text()?.trim()
                    ?.takeIf { it.isNotBlank() }
                val img = container?.selectFirst("img")
                val rawCover = img?.attr("data-src")?.takeIf { it.isNotBlank() } ?: img?.attr("src")
                out.add(
                    MainstreamRankBook(
                        rank = out.size + 1,
                        title = title,
                        author = author,
                        coverUrl = normalizeCoverUrl(rawCover),
                        intro = intro,
                        category = category,
                        badge = badge,
                        platformId = PLATFORM_QIMAO,
                        platformName = "七猫",
                        mediaType = 0
                    )
                )
            }
            return out
        }

        internal fun parseZonghengNuxtHtml(html: String, listKey: String): List<MainstreamRankBook> {
            // 解析 Nuxt SSR 压缩的 IIFE 变量表 window.__NUXT__=(function(a,b,...){...})(val1,val2,...)
            val env = extractNuxtParamMap(html)
            val marker = "$listKey:["
            val startIdx = html.indexOf(marker)
            val searchSlice = if (startIdx >= 0) {
                val endIdx = findMatchingBracketEnd(html, startIdx + marker.length - 1)
                if (endIdx > startIdx) html.substring(startIdx, endIdx + 1)
                else html.substring(startIdx, (startIdx + 24_000).coerceAtMost(html.length))
            } else {
                html
            }

            fun resolveToken(token: String?): String {
                val t = token?.trim().orEmpty()
                if (t.isEmpty()) return ""
                if (t.length >= 2 && t.startsWith("\"") && t.endsWith("\"")) {
                    return unescapeJsString(t.substring(1, t.length - 1)).trim()
                }
                return env[t]?.trim().orEmpty()
            }

            val objRegex = Regex("""\{([^{}]{10,1600})\}""")
            val bookNameRe = Regex("""bookName:("(?:[^"\\]|\\.)*"|[A-Za-z_${'$'}][\w${'$'}]*)""")
            val authorNameRe = Regex("""authorName:("(?:[^"\\]|\\.)*"|[A-Za-z_${'$'}][\w${'$'}]*)""")
            val imageUrlRe = Regex("""imageUrl:("(?:[^"\\]|\\.)*"|[A-Za-z_${'$'}][\w${'$'}]*)""")
            val cateRe = Regex("""cateFineName:("(?:[^"\\]|\\.)*"|[A-Za-z_${'$'}][\w${'$'}]*)""")
            val wordsRe = Regex("""totalWords:(\d+|[A-Za-z_${'$'}][\w${'$'}]*)""")

            val out = ArrayList<MainstreamRankBook>()
            val seen = HashSet<String>()
            for (m in objRegex.findAll(searchSlice)) {
                val obj = m.groupValues[1]
                val title = resolveToken(bookNameRe.find(obj)?.groupValues?.get(1))
                if (title.isBlank() || !seen.add(title)) continue
                val author = resolveToken(authorNameRe.find(obj)?.groupValues?.get(1))
                val rawCover = resolveToken(imageUrlRe.find(obj)?.groupValues?.get(1))
                val category = resolveToken(cateRe.find(obj)?.groupValues?.get(1)).takeIf { it.isNotBlank() }
                val wordsRaw = wordsRe.find(obj)?.groupValues?.get(1)?.let { tok ->
                    tok.toLongOrNull() ?: env[tok]?.toLongOrNull()
                }
                val badge = wordsRaw?.takeIf { it >= 10_000L }?.let { "${it / 10_000L}万字" }
                out.add(
                    MainstreamRankBook(
                        rank = out.size + 1,
                        title = title,
                        author = author,
                        coverUrl = normalizeCoverUrl(rawCover),
                        intro = null,
                        category = category,
                        badge = badge,
                        platformId = PLATFORM_ZONGHENG,
                        platformName = "纵横",
                        mediaType = 0
                    )
                )
                if (out.size >= 30) break
            }
            return out
        }

        private fun findMatchingBracketEnd(text: String, openBracketIdx: Int): Int {
            if (openBracketIdx < 0 || openBracketIdx >= text.length || text[openBracketIdx] != '[') return -1
            var depth = 0
            var inStr = false
            var escaped = false
            for (i in openBracketIdx until text.length) {
                val ch = text[i]
                if (inStr) {
                    if (escaped) escaped = false
                    else if (ch == '\\') escaped = true
                    else if (ch == '"') inStr = false
                } else {
                    when (ch) {
                        '"' -> inStr = true
                        '[' -> depth++
                        ']' -> {
                            depth--
                            if (depth == 0) return i
                        }
                    }
                }
            }
            return -1
        }

        private fun extractNuxtParamMap(html: String): Map<String, String> {
            val startMarker = "window.__NUXT__=(function("
            val start = html.indexOf(startMarker)
            if (start < 0) return emptyMap()
            val paramsStart = start + startMarker.length
            val paramsEnd = html.indexOf("){", paramsStart)
            if (paramsEnd < 0) return emptyMap()
            val params = html.substring(paramsStart, paramsEnd)
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (params.isEmpty()) return emptyMap()

            val scriptEnd = html.indexOf("</script>", paramsEnd).let { if (it > paramsEnd) it else html.length }
            val invokeIdx = html.lastIndexOf("}(", scriptEnd)
            val closeIdx = html.lastIndexOf("));", scriptEnd).let { if (it > invokeIdx) it else html.lastIndexOf("))", scriptEnd) }
            if (invokeIdx <= paramsEnd || closeIdx <= invokeIdx + 2) return emptyMap()

            val argsRaw = html.substring(invokeIdx + 2, closeIdx)
            val values = tokenizeJsCallArgs(argsRaw)
            val map = HashMap<String, String>(minOf(params.size, values.size))
            val count = minOf(params.size, values.size)
            for (i in 0 until count) {
                map[params[i]] = values[i]
            }
            return map
        }

        private fun tokenizeJsCallArgs(raw: String): List<String> {
            val out = ArrayList<String>()
            var i = 0
            val n = raw.length
            while (i < n) {
                while (i < n && (raw[i] == ' ' || raw[i] == '\t' || raw[i] == '\r' || raw[i] == '\n' || raw[i] == ',')) i++
                if (i >= n) break
                if (raw[i] == '"') {
                    val sb = StringBuilder()
                    i++
                    while (i < n) {
                        val ch = raw[i]
                        if (ch == '\\' && i + 1 < n) {
                            val nxt = raw[i + 1]
                            if (nxt == 'u' && i + 5 < n) {
                                val code = raw.substring(i + 2, i + 6).toIntOrNull(16)
                                if (code != null) {
                                    sb.append(code.toChar())
                                    i += 6
                                    continue
                                }
                            }
                            sb.append(
                                when (nxt) {
                                    'n' -> '\n'
                                    'r' -> '\r'
                                    't' -> '\t'
                                    '"' -> '"'
                                    '\\' -> '\\'
                                    '/' -> '/'
                                    else -> nxt
                                }
                            )
                            i += 2
                        } else if (ch == '"') {
                            i++
                            break
                        } else {
                            sb.append(ch)
                            i++
                        }
                    }
                    out.add(sb.toString())
                } else {
                    val start = i
                    while (i < n && raw[i] != ',') i++
                    out.add(raw.substring(start, i).trim())
                    if (i < n && raw[i] == ',') i++
                }
            }
            return out
        }

        internal fun parseWeReadJson(jsonText: String): List<MainstreamRankBook> {
            val root = runCatching { json.parseToJsonElement(jsonText) as? JsonObject }.getOrNull() ?: return emptyList()
            val booksArr = root["books"] as? JsonArray ?: return emptyList()
            val out = ArrayList<MainstreamRankBook>(booksArr.size)
            booksArr.forEachIndexed { idx, el ->
                val obj = el as? JsonObject ?: return@forEachIndexed
                val info = obj["bookInfo"] as? JsonObject ?: return@forEachIndexed
                val title = info["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (title.isBlank()) return@forEachIndexed
                val author = info["author"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val rawCover = info["cover"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?.replace("/s_", "/t6_")
                val intro = info["intro"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val category = info["category"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val rating = info["newRating"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()?.let { r ->
                    if (r > 0) "推荐 ${r / 10.0}%" else null
                }
                out.add(
                    MainstreamRankBook(
                        rank = idx + 1,
                        title = title,
                        author = author,
                        coverUrl = normalizeCoverUrl(rawCover),
                        intro = intro,
                        category = category,
                        badge = rating,
                        platformId = PLATFORM_WEREAD,
                        platformName = "微信读书",
                        mediaType = 0
                    )
                )
            }
            return out
        }

        internal fun parseBiliComicJson(jsonText: String): List<MainstreamRankBook> {
            val root = runCatching { json.parseToJsonElement(jsonText) as? JsonObject }.getOrNull() ?: return emptyList()
            val data = root["data"] as? JsonObject ?: return emptyList()
            val list = data["list"] as? JsonArray ?: return emptyList()
            val out = ArrayList<MainstreamRankBook>(list.size)
            list.forEachIndexed { idx, el ->
                val item = el as? JsonObject ?: return@forEachIndexed
                val title = (item["title"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (title.isBlank()) return@forEachIndexed
                val authors = (item["author"] as? JsonArray)
                    ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim() }
                    ?.map { it.replace(Regex("^(作者[:：\\s]*|编绘[:：\\s]*)"), "").trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.joinToString(" / ")
                    .orEmpty()
                val rawCover = (item["vertical_cover"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
                    ?: (item["square_cover"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
                val styles = (item["styles"] as? JsonArray)?.mapNotNull {
                    ((it as? JsonObject)?.get("name") as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()
                }?.take(2)?.joinToString(" · ")?.takeIf { it.isNotBlank() }
                val lastShort = (item["last_short_title"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()
                    ?.takeIf { it.isNotBlank() }
                val intro = (item["comic_introduction"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: (item["evaluate"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                    ?: (item["classic_lines"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                out.add(
                    MainstreamRankBook(
                        rank = idx + 1,
                        title = title,
                        author = authors,
                        coverUrl = normalizeCoverUrl(rawCover),
                        intro = intro,
                        category = styles,
                        badge = lastShort?.let { if (it.startsWith("第")) "更至 $it" else "更至 $it 话" },
                        platformId = PLATFORM_BILICOMIC,
                        platformName = "B站漫画",
                        mediaType = 2
                    )
                )
            }
            return out
        }

        internal fun parseKuaikanJson(jsonText: String): List<MainstreamRankBook> {
            val root = runCatching { json.parseToJsonElement(jsonText) as? JsonObject }.getOrNull() ?: return emptyList()
            val data = root["data"] as? JsonObject ?: return emptyList()
            val rankInfo = data["rank_info"] as? JsonObject ?: return emptyList()
            val topics = rankInfo["topics"] as? JsonArray ?: return emptyList()
            val out = ArrayList<MainstreamRankBook>(topics.size)
            topics.forEachIndexed { idx, el ->
                val item = el as? JsonObject ?: return@forEachIndexed
                val title = (item["title"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (title.isBlank()) return@forEachIndexed
                val userObj = item["user"] as? JsonObject
                val author = (userObj?.get("nickname") as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                val rawCover = (item["vertical_image_url"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
                    ?: (item["cover_image_url"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
                val intro = (item["description"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()
                    ?.takeIf { it.isNotBlank() }
                val tags = ((item["tags"] as? JsonArray) ?: (item["category"] as? JsonArray))
                    ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.take(2)
                    ?.joinToString(" · ")
                    ?.takeIf { it.isNotBlank() }
                val latestComicObj = item["latest_comic"] as? JsonObject
                val latest = (latestComicObj?.get("title") as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: (item["latest_comic_title"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()
                        ?.takeIf { it.isNotBlank() }
                out.add(
                    MainstreamRankBook(
                        rank = idx + 1,
                        title = title,
                        author = author,
                        coverUrl = normalizeCoverUrl(rawCover),
                        intro = intro,
                        category = tags,
                        badge = latest,
                        platformId = PLATFORM_KUAIKAN,
                        platformName = "快看漫画",
                        mediaType = 2
                    )
                )
            }
            return out
        }

        internal fun parseQqComicMobileHtml(html: String): List<MainstreamRankBook> {
            val doc = Jsoup.parse(html, "https://m.ac.qq.com/")
            val out = ArrayList<MainstreamRankBook>()
            val seen = HashSet<String>()

            // Top 3 顺序在页面上是 2, 1, 3，按类名严格矫正为 1 -> 2 -> 3
            val top3Ordered = listOf(
                doc.selectFirst("div.top3-box-item1"),
                doc.selectFirst("div.top3-box-item2"),
                doc.selectFirst("div.top3-box-item3")
            ).filterNotNull()

            for (el in top3Ordered) {
                val title = el.selectFirst(".comic-title")?.text()?.trim().orEmpty()
                if (title.isBlank() || !seen.add(title)) continue
                val cover = el.selectFirst("img.comic-cover")?.attr("src")
                val update = el.selectFirst(".comic-update")?.text()?.trim()?.takeIf { it.isNotBlank() }
                out.add(
                    MainstreamRankBook(
                        rank = out.size + 1,
                        title = title,
                        author = "",
                        coverUrl = normalizeCoverUrl(cover),
                        intro = null,
                        category = null,
                        badge = update,
                        platformId = PLATFORM_QQCOMIC,
                        platformName = "腾讯动漫",
                        mediaType = 2
                    )
                )
            }

            // 第 4 名及以后的列表项
            for (el in doc.select("li.comic-item")) {
                val title = el.selectFirst(".comic-title")?.text()?.trim().orEmpty()
                if (title.isBlank() || !seen.add(title)) continue
                val img = el.selectFirst("img")
                val cover = img?.attr("data-src")?.takeIf { it.isNotBlank() } ?: img?.attr("src")
                val update = el.selectFirst(".comic-update")?.text()?.trim()?.takeIf { it.isNotBlank() }
                val tags = el.selectFirst(".comic-tag")?.text()?.trim()?.takeIf { it.isNotBlank() }
                val desc = el.selectFirst(".comic-desc")?.text()?.trim()?.takeIf { it.isNotBlank() }
                out.add(
                    MainstreamRankBook(
                        rank = out.size + 1,
                        title = title,
                        author = "",
                        coverUrl = normalizeCoverUrl(cover),
                        intro = desc,
                        category = tags,
                        badge = update,
                        platformId = PLATFORM_QQCOMIC,
                        platformName = "腾讯动漫",
                        mediaType = 2
                    )
                )
            }
            return out
        }

        internal fun parseJjwxcFullPageJson(jsonText: String, targetBlockIndex: Int = 1): List<MainstreamRankBook> {
            val arr = runCatching { json.parseToJsonElement(jsonText) as? JsonArray }.getOrNull() ?: return emptyList()
            val validBlocks = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val data = obj["data"] as? JsonArray ?: return@mapNotNull null
                val books = data.mapNotNull { it as? JsonObject }
                    .filter { !(it["novelName"] ?: it["novelname"])?.let { p -> (p as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }.isNullOrBlank() }
                if (books.isEmpty()) null else Pair(obj, books)
            }
            if (validBlocks.isEmpty()) return emptyList()
            val chosen = validBlocks.getOrNull(targetBlockIndex) ?: validBlocks.first()
            val boardLabel = (chosen.first["channelName"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()
            val out = ArrayList<MainstreamRankBook>(chosen.second.size)
            val seen = HashSet<String>()
            chosen.second.forEach { item ->
                val title = ((item["novelName"] ?: item["novelname"]) as? kotlinx.serialization.json.JsonPrimitive)
                    ?.contentOrNull?.trim().orEmpty()
                if (title.isBlank() || !seen.add(title)) return@forEach
                val author = ((item["authorName"] ?: item["authorname"]) as? kotlinx.serialization.json.JsonPrimitive)
                    ?.contentOrNull?.trim().orEmpty()
                val rawCover = (item["cover"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
                    ?: (item["localImg"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
                val intro = ((item["novelIntroShort"] ?: item["novelIntro"]) as? kotlinx.serialization.json.JsonPrimitive)
                    ?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val tags = ((item["tags"] ?: item["novelClass"]) as? kotlinx.serialization.json.JsonPrimitive)
                    ?.contentOrNull?.trim()?.split(' ', ',')?.filter { it.isNotBlank() }?.take(2)?.joinToString(" · ")
                    ?.takeIf { it.isNotBlank() }
                val words = (item["novelSizeformat"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()
                    ?.takeIf { it.isNotBlank() }
                out.add(
                    MainstreamRankBook(
                        rank = out.size + 1,
                        title = title,
                        author = author,
                        coverUrl = normalizeCoverUrl(rawCover),
                        intro = intro,
                        category = tags ?: boardLabel,
                        badge = words,
                        platformId = PLATFORM_JJWXC,
                        platformName = "晋江",
                        mediaType = 0
                    )
                )
            }
            return out
        }

        internal fun parseSfacgRankHtml(html: String, boardIndex: Int = 0): List<MainstreamRankBook> {
            val doc = Jsoup.parse(html, "https://book.sfacg.com/")
            val lists = doc.select("ul:has(li.bd_PHB_list)")
            val targetUl = lists.getOrNull(boardIndex) ?: lists.firstOrNull() ?: return emptyList()
            val out = ArrayList<MainstreamRankBook>()
            val seen = HashSet<String>()
            for (li in targetUl.select("li.bd_PHB_list")) {
                val link = li.selectFirst("a[href*=/Novel/]") ?: continue
                val title = link.text().trim()
                if (title.isBlank() || !seen.add(title)) continue
                val img = li.selectFirst("img")
                val rawImg = img?.attr("data-original")?.takeIf { it.isNotBlank() }
                    ?: img?.attr("data-src")?.takeIf { it.isNotBlank() }
                    ?: img?.attr("src")?.takeIf { it.isNotBlank() && !it.contains("default", ignoreCase = true) }
                out.add(
                    MainstreamRankBook(
                        rank = out.size + 1,
                        title = title,
                        author = "",
                        coverUrl = normalizeCoverUrl(rawImg),
                        intro = null,
                        category = "轻小说",
                        badge = null,
                        platformId = PLATFORM_SFACG,
                        platformName = "菠萝包",
                        mediaType = 0
                    )
                )
                if (out.size >= 30) break
            }
            return out
        }

        internal fun parseDongmanTopHtml(html: String): List<MainstreamRankBook> {
            val doc = Jsoup.parse(html, "https://www.dongmanmanhua.cn/")
            val out = ArrayList<MainstreamRankBook>()
            val seen = HashSet<String>()
            for (li in doc.select("li:has(p.subj)")) {
                val title = li.selectFirst("p.subj")?.text()?.trim().orEmpty()
                if (title.isBlank() || !seen.add(title)) continue
                val author = li.selectFirst("p.author")?.text()?.trim().orEmpty()
                val genre = li.selectFirst("p.genre, span.genre")?.text()?.trim()?.takeIf { it.isNotBlank() }
                val intro = li.selectFirst("p.summary")?.text()?.trim()?.takeIf { it.isNotBlank() }
                val img = li.selectFirst("img")
                val rawCover = img?.attr("data-url")?.takeIf { it.isNotBlank() }
                    ?: img?.attr("src")?.takeIf { it.startsWith("http") || it.startsWith("//") }
                out.add(
                    MainstreamRankBook(
                        rank = out.size + 1,
                        title = title,
                        author = author,
                        coverUrl = normalizeCoverUrl(rawCover),
                        intro = intro,
                        category = genre,
                        badge = null,
                        platformId = PLATFORM_DONGMAN,
                        platformName = "咚漫",
                        mediaType = 2
                    )
                )
                if (out.size >= 40) break
            }
            return out
        }

        internal fun parseFanqieTopBookListJson(jsonText: String): List<MainstreamRankBook> {
            val root = runCatching { json.parseToJsonElement(jsonText) as? JsonObject }.getOrNull() ?: return emptyList()
            val arr = root["book_list"] as? JsonArray ?: return emptyList()
            val out = ArrayList<MainstreamRankBook>(arr.size)
            val seen = HashSet<String>()
            arr.forEach { el ->
                val obj = el as? JsonObject ?: return@forEach
                val title = (obj["book_name"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (title.isBlank() || !seen.add(title)) return@forEach
                val author = (obj["author"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                val category = (obj["category"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val cover = normalizeCoverUrl((obj["thumb_url"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull)
                val status = (obj["creation_status"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
                val badge = when (status) { "0" -> "完结"; "1" -> "连载"; else -> null }
                out.add(MainstreamRankBook(out.size + 1, title, author, cover, null, category, badge, PLATFORM_FANQIE, "番茄", 0))
            }
            return out
        }

        internal fun parseFanqieRankListV2Json(jsonText: String): List<MainstreamRankBook> {
            val root = runCatching { json.parseToJsonElement(jsonText) as? JsonObject }.getOrNull() ?: return emptyList()
            val data = root["data"] as? JsonObject ?: return emptyList()
            val arr = data["result"] as? JsonArray ?: return emptyList()
            val out = ArrayList<MainstreamRankBook>(arr.size)
            val seen = HashSet<String>()
            arr.forEach { el ->
                val obj = el as? JsonObject ?: return@forEach
                val title = (obj["book_name"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (title.isBlank() || !seen.add(title)) return@forEach
                val author = (obj["author"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                val intro = (obj["abstract"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val category = (obj["category"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val cover = normalizeCoverUrl((obj["thumb_url"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull)
                val score = (obj["score"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() && it != "0" }
                out.add(MainstreamRankBook(out.size + 1, title, author, cover, intro, category, score?.let { "${it}分" }, PLATFORM_FANQIE, "番茄", 0))
            }
            return out
        }

        internal fun parse17kTop100Html(html: String): List<MainstreamRankBook> {
            val doc = Jsoup.parse(html, "https://www.17k.com/")
            val out = ArrayList<MainstreamRankBook>()
            val seen = HashSet<String>()
            for (tr in doc.select("tr")) {
                val tds = tr.select("td")
                if (tds.size < 7) continue
                val link = tds[2].selectFirst("a.red") ?: tds[2].selectFirst("a") ?: continue
                val title = link.attr("title").ifBlank { link.text() }.trim()
                if (title.isBlank() || !seen.add(title)) continue
                val cat = tds[1].text().trim().removePrefix("[").removeSuffix("]").takeIf { it.isNotBlank() }
                val author = tds[5].selectFirst("a")?.text()?.trim() ?: tds[5].text().trim()
                val status = tds[6].text().trim().takeIf { it.isNotBlank() }
                out.add(MainstreamRankBook(out.size + 1, title, author, null, null, cat, status, PLATFORM_17K, "17K", 0))
                if (out.size >= 50) break
            }
            return out
        }

        internal fun parseMkzhanTopHtml(html: String): List<MainstreamRankBook> {
            val doc = Jsoup.parse(html, "https://www.mkzhan.com/")
            val out = ArrayList<MainstreamRankBook>()
            val seen = HashSet<String>()
            for (el in doc.select("div.top-list__box-item")) {
                val title = el.selectFirst(".comic__title a")?.text()?.trim().orEmpty()
                if (title.isBlank() || !seen.add(title)) continue
                val author = el.selectFirst(".comic-author a")?.text()?.trim().orEmpty()
                val intro = el.selectFirst(".comic-feature")?.text()?.trim()?.takeIf { it.isNotBlank() }
                val img = el.selectFirst("img")
                val rawCover = img?.attr("data-src")?.takeIf { it.isNotBlank() } ?: img?.attr("src")
                val badge = el.selectFirst(".comic-update a")?.text()?.trim()?.takeIf { it.isNotBlank() }
                out.add(MainstreamRankBook(out.size + 1, title, author, normalizeCoverUrl(rawCover), intro, null, badge, PLATFORM_MKZHAN, "漫客栈", 2))
                if (out.size >= 40) break
            }
            return out
        }

        private fun unescapeJsString(raw: String): String =
            raw.replace("\\u002F", "/")
                .replace("\\u0026", "&")
                .replace("\\/", "/")
                .replace("\\\"", "\"")
    }
}
