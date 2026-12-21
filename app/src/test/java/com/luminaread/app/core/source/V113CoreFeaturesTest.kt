package com.luminaread.app.core.source

import com.luminaread.app.core.model.OnlineBookItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class V113CoreFeaturesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun chapterQualityChecker_detectsBrokenAntiTheftGarbledAndExemptsShortNotice() {
        assertFalse(ChapterQualityChecker.evaluate("第一章", "").isHealthy)
        assertFalse(ChapterQualityChecker.evaluate("第一章", "只有几个字").isHealthy)
        assertFalse(
            ChapterQualityChecker.evaluate(
                "第二章",
                "本章内容正在手打中，请稍后刷新重试。" + "填充".repeat(50)
            ).isHealthy
        )
        assertFalse(
            ChapterQualityChecker.evaluate(
                "第三章",
                "正常汉字" + "\uFFFD".repeat(5) + "更多正常内容".repeat(20)
            ).isHealthy
        )
        // 豁免短通知/请假条/楔子
        assertTrue(ChapterQualityChecker.evaluate("请假条", "今天身体不舒服，请假一天，明天补上。").isHealthy)
        assertTrue(ChapterQualityChecker.evaluate("楔子", "风起于青萍之末。").isHealthy)
        // 正常长章节
        val good = "清晨的薄雾还未散尽，石板路上泛着微微湿意。少年背着行囊缓缓走过长街，耳畔传来远处的钟声。".repeat(4)
        assertTrue(ChapterQualityChecker.evaluate("第一章 启程", good).isHealthy)
    }

    @Test
    fun webArticlePurifier_extractsUrlBodyAndNavigationLinks() {
        val rawShare = "推荐这篇小说很好看！https://novel.example.com/book/1/ch2.html）。快来读吧"
        assertEquals(
            "https://novel.example.com/book/1/ch2.html",
            WebArticlePurifier.extractFirstHttpUrl(rawShare)
        )
        assertNull(WebArticlePurifier.extractFirstHttpUrl("没有链接的纯文本"))

        val html = """
            <html>
              <head><title>第二章 夜雨 - 示例小说网</title></head>
              <body>
                <nav><a href="/home">首页</a><a href="/rank">排行榜</a></nav>
                <div class="ad-banner">广告位招租</div>
                <h1>第二章 夜雨</h1>
                <div id="content">
                  <p>夜幕降临，檐角的雨水顺着青瓦滴落下来，砸在院中的石阶上发出清脆声响。</p>
                  <p>林舟点亮油灯，摊开手中的古旧地图，目光停留在北境那座被标注为寒霜谷的地方。</p>
                  <p>天才一秒记住本站地址：example.com</p>
                  <p>门外忽然传来急促的敲门声，他神色一凛，迅速将地图收入袖中起身迎去。</p>
                </div>
                <div class="pager">
                  <a href="/book/1/ch1.html">上一章</a>
                  <a href="/book/1/index.html">返回目录</a>
                  <a href="/book/1/ch3.html">下一章</a>
                </div>
                <script>var secret = "ignore me";</script>
              </body>
            </html>
        """.trimIndent()

        val article = WebArticlePurifier.purifyPage(html, "https://novel.example.com/book/1/ch2.html")
        assertEquals("第二章 夜雨", article.title)
        assertEquals("https://novel.example.com/book/1/ch1.html", article.prevUrl)
        assertEquals("https://novel.example.com/book/1/ch3.html", article.nextUrl)
        assertEquals("https://novel.example.com/book/1/index.html", article.tocUrl)
        assertTrue(article.plainText.contains("林舟点亮油灯"))
        assertFalse(article.plainText.contains("广告位招租"))
        assertFalse(article.plainText.contains("ignore me"))
        assertFalse(article.plainText.contains("天才一秒记住"))
    }

    @Test
    fun exploreFeedCacheStore_respectsFreshAndStaleTtl() {
        val store = ExploreFeedCacheStore(tempFolder.newFolder("explore_cache"), ttlMs = 1_000L)
        val payload = CachedExplorePayload(
            savedAtMs = 10_000L,
            books = listOf(
                OnlineBookItem(
                    sourceUrl = "https://s1.example.com",
                    sourceName = "源1",
                    bookUrl = "https://s1.example.com/b1",
                    name = "测试书",
                    author = "作者A"
                )
            ),
            categories = listOf(
                CachedExploreCategory("热榜", "/rank", "https://s1.example.com", "源1")
            ),
            activeSourceNames = listOf("源1")
        )
        store.write("explore|0|ALL|1", payload)

        val fresh = store.read("explore|0|ALL|1", nowMs = 10_500L)
        assertNotNull(fresh)
        assertTrue(fresh!!.isFresh)
        assertEquals(1, fresh.payload.books.size)

        val stale = store.read("explore|0|ALL|1", nowMs = 12_000L)
        assertNotNull(stale)
        assertFalse(stale!!.isFresh)
        assertEquals("测试书", stale.payload.books.first().name)
    }

    @Test
    fun interleaveAndRankByConsensus_promotesCrossSourcePopularBooks() {
        val b1 = listOf(
            OnlineBookItem("https://s1.com", "源1", "/1", "冷门甲", "作者1"),
            OnlineBookItem("https://s1.com", "源1", "/2", "全网爆款", "大神")
        )
        val b2 = listOf(
            OnlineBookItem("https://s2.com", "源2", "/3", "冷门乙", "作者2"),
            OnlineBookItem("https://s2.com", "源2", "/4", "全网爆款", "大神")
        )
        val b3 = listOf(
            OnlineBookItem("https://s3.com", "源3", "/5", "全网爆款", "大神"),
            OnlineBookItem("https://s3.com", "源3", "/6", "双源推荐", "作者3")
        )
        val b4 = listOf(
            OnlineBookItem("https://s4.com", "源4", "/7", "双源推荐", "作者3")
        )

        val ranked = OnlineBookService.interleaveAndRankByConsensus(listOf(b1, b2, b3, b4))
        assertEquals("全网爆款", ranked[0].name)
        assertEquals(3, ranked[0].consensusCount)
        assertEquals(2, ranked[0].alternateSources.size)

        assertEquals("双源推荐", ranked[1].name)
        assertEquals(2, ranked[1].consensusCount)
    }
}
