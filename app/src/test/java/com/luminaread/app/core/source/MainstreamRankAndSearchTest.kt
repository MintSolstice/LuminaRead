package com.luminaread.app.core.source

import com.luminaread.app.core.model.OnlineBookItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainstreamRankAndSearchTest {

    @Test
    fun `BookMatchScorer matches subtitle and rejects same-title different author`() {
        val good = OnlineBookItem(
            sourceUrl = "https://a.example",
            sourceName = "A源",
            bookUrl = "https://a.example/1",
            name = "我在精神病院学斩神",
            author = "作者：三九音域",
            intro = "你是否想过，在霓虹璀璨的都市之下，潜藏着来自古老神话的怪物？"
        )
        val sameTitleWrongAuthor = OnlineBookItem(
            sourceUrl = "https://b.example",
            sourceName = "B源",
            bookUrl = "https://b.example/2",
            name = "我在精神病院学斩神",
            author = "隔壁老王",
            intro = "一本毫无关系的都市种田甜宠日常故事，讲的是开饭馆卖炒饭。"
        )
        val missingAuthorGoodIntro = OnlineBookItem(
            sourceUrl = "https://c.example",
            sourceName = "C源",
            bookUrl = "https://c.example/3",
            name = "我在精神病院学斩神",
            author = "未知",
            intro = "在霓虹璀璨的都市之下，潜藏着来自古老神话的怪物，守夜人挺身而出。"
        )

        val s1 = BookMatchScorer.score(
            targetTitle = "我在精神病院学斩神（又名：斩神）",
            targetAuthor = "三九音域",
            targetIntro = "你是否想过，在霓虹璀璨的都市之下，潜藏着来自古老神话的怪物？守夜人守护人间。",
            candidate = good
        )
        assertTrue(s1.accepted)
        assertTrue(s1.authorMatched)

        val s2 = BookMatchScorer.score(
            targetTitle = "我在精神病院学斩神",
            targetAuthor = "三九音域",
            targetIntro = "你是否想过，在霓虹璀璨的都市之下，潜藏着来自古老神话的怪物？",
            candidate = sameTitleWrongAuthor
        )
        assertFalse(s2.accepted)
        assertTrue(s2.authorConflict)

        val s3 = BookMatchScorer.score(
            targetTitle = "我在精神病院学斩神",
            targetAuthor = "三九音域",
            targetIntro = "在霓虹璀璨的都市之下，潜藏着来自古老神话的怪物，守夜人守护人间。",
            candidate = missingAuthorGoodIntro
        )
        assertTrue(s3.accepted)
        assertTrue(s3.introSimilarity >= 0.12f)
    }

    @Test
    fun `BookMatchScorer handles comic multi-author lists`() {
        val cand = OnlineBookItem(
            sourceUrl = "https://comic.example",
            sourceName = "漫源",
            bookUrl = "https://comic.example/1",
            name = "魔男伊奇",
            author = "西修",
            bookSourceType = 2
        )
        val score = BookMatchScorer.score(
            targetTitle = "魔男伊奇",
            targetAuthor = "西修 / 宇佐崎代 / 集英社",
            targetIntro = null,
            candidate = cand
        )
        assertTrue(score.accepted)
        assertTrue(score.authorMatched)
    }

    @Test
    fun `parseCompositeSearchQuery splits title and author tokens`() {
        val (primary, tokens) = OnlineBookService.parseCompositeSearchQuery("剑来   烽火戏诸侯")
        assertEquals("剑来", primary)
        assertEquals(listOf("剑来", "烽火戏诸侯"), tokens)

        val (single, singleTokens) = OnlineBookService.parseCompositeSearchQuery("道诡异仙")
        assertEquals("道诡异仙", single)
        assertEquals(listOf("道诡异仙"), singleTokens)
    }

    @Test
    fun `pickBestRankCategory prefers hot rank over first arbitrary category`() {
        val cats = listOf(
            ExploreCategory("玄幻", "https://a/xh", "https://a", "A"),
            ExploreCategory("最新入库", "https://a/new", "https://a", "A"),
            ExploreCategory("热门排行", "https://a/hot", "https://a", "A")
        )
        val picked = OnlineBookService.pickBestRankCategory(cats)
        assertEquals("热门排行", picked.title)
    }

    @Test
    fun `LegadoSourceParser resets stale external respondTime on import`() {
        val json = """
            [{
              "bookSourceUrl": "https://dead-old.example",
              "bookSourceName": "旧源",
              "respondTime": 120,
              "searchUrl": "/s?k={{key}}"
            }]
        """.trimIndent()
        val sources = LegadoSourceParser.parseSources(json)
        assertEquals(1, sources.size)
        assertEquals(180000L, sources.first().respondTime)
    }

    @Test
    fun `MainstreamRankService parses all 7 platform formats accurately`() {
        val qidianHtml = """
            <div class="y-list__item"><a href="//m.qidian.com/book/1/">
              <img data-src="//bookcover.yuewen.com/qdbimg/349573/1/180" src="placeholder.png">
              <h2 class="_title_x">神宠供应商</h2>
              <p class="_bookDesc_x">海洋纪元御兽冒险。</p>
              <p class="_subTitle_x">轻泉流响 <em>·</em> 轻小说 <em>·</em> 118万字</p>
            </a></div>
        """.trimIndent()
        val qd = MainstreamRankService.parseQidianMobileHtml(qidianHtml)
        assertEquals(1, qd.size)
        assertEquals("神宠供应商", qd[0].title)
        assertEquals("轻泉流响", qd[0].author)
        assertEquals("https://bookcover.yuewen.com/qdbimg/349573/1/180", qd[0].coverUrl)

        val qimaoHtml = """
            <ul><li>
              <img src="https://cdn.qimao.com/cover.jpg"/>
              <a class="s-book-title" href="https://www.qimao.com/shuku/1/">盖世神医</a>
              <span class="s-book-info">
                <a href="https://www.qimao.com/zuozhe/1/">狐颜乱语</a>
                <a href="https://www.qimao.com/shuku/a/">都市</a>
                <em>954万字</em>
              </span>
              <span class="s-book-intro">一代神医重出江湖。</span>
            </li></ul>
        """.trimIndent()
        val qm = MainstreamRankService.parseQimaoHtml(qimaoHtml)
        assertEquals(1, qm.size)
        assertEquals("盖世神医", qm[0].title)
        assertEquals("狐颜乱语", qm[0].author)
        assertEquals("一代神医重出江湖。", qm[0].intro)

        val zonghengHtml = """
            monthTicketRankList:[{bookId:1,bookName:"吞噬九重天",authorId:2,authorName:"屠刀成佛",imageUrl:"https:\u002F\u002Fstatic.zongheng.com\u002Fa.jpg"}],popularRankList:[]
        """.trimIndent()
        val zh = MainstreamRankService.parseZonghengNuxtHtml(zonghengHtml, "monthTicketRankList")
        assertEquals(1, zh.size)
        assertEquals("吞噬九重天", zh[0].title)
        assertEquals("屠刀成佛", zh[0].author)
        assertEquals("https://static.zongheng.com/a.jpg", zh[0].coverUrl)

        val wereadJson = """
            {"books":[{"bookInfo":{"title":"三体全集","author":"刘慈欣","cover":"https://wfqqreader.cn/s_123.jpg","intro":"科幻巨著","category":"科幻","newRating":950}}]}
        """.trimIndent()
        val wr = MainstreamRankService.parseWeReadJson(wereadJson)
        assertEquals(1, wr.size)
        assertEquals("三体全集", wr[0].title)
        assertEquals("https://wfqqreader.cn/t6_123.jpg", wr[0].coverUrl)

        val biliJson = """
            {"data":{"list":[{"title":"魔男伊奇","author":["西修","宇佐崎代"],"vertical_cover":"https://i0.hdslb.com/1.jpg","styles":[{"name":"热血"}],"last_short_title":"第111狩"}]}}
        """.trimIndent()
        val bl = MainstreamRankService.parseBiliComicJson(biliJson)
        assertEquals(1, bl.size)
        assertEquals("魔男伊奇", bl[0].title)
        assertEquals("西修 / 宇佐崎代", bl[0].author)
        assertEquals(2, bl[0].mediaType)

        val kuaikanJson = """
            {"data":{"rank_info":{"topics":[{"title":"无冕之鸮","user":{"nickname":"原点格子"},"description":"悬疑冒险","vertical_image_url":"https://hs1.v3mh.com/1.webp","tags":["悬疑"]}]}}}
        """.trimIndent()
        val kk = MainstreamRankService.parseKuaikanJson(kuaikanJson)
        assertEquals(1, kk.size)
        assertEquals("无冕之鸮", kk[0].title)
        assertEquals("原点格子", kk[0].author)

        val qqComicHtml = """
            <div class="top3-box-item top3-box-item2"><img class="comic-cover" src="https://img/2.jpg"/><strong class="comic-title">老二</strong></div>
            <div class="top3-box-item top3-box-item1"><img class="comic-cover" src="https://img/1.jpg"/><strong class="comic-title">老大</strong></div>
            <li class="comic-item"><img src="https://img/4.jpg"/><strong class="comic-title">老四</strong></li>
        """.trimIndent()
        val qqc = MainstreamRankService.parseQqComicMobileHtml(qqComicHtml)
        assertEquals(listOf("老大", "老二", "老四"), qqc.map { it.title })
    }
}
