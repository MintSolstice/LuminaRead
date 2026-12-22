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

        val qimaoJson = """
            {"data":{"table_data":[{"title":"盖世神医","author":"狐颜乱语","image_link":"https://cdn.qimao.com/1.jpg","intro":"一代神医。","category1_name":"都市","category2_name":"都市高武","words_num":"954万字","is_over":"0"}]}}
        """.trimIndent()
        val qmApi = MainstreamRankService.parseQimaoApiJson(qimaoJson)
        assertEquals(1, qmApi.size)
        assertEquals("盖世神医", qmApi[0].title)
        assertEquals("狐颜乱语", qmApi[0].author)
        assertEquals("都市 · 都市高武", qmApi[0].category)
        assertEquals("954万字", qmApi[0].badge)

        val zonghengNuxtIife = """
            <script>window.__NUXT__=(function(a,b,c,d,e,f){return {data:[{monthTicketRankList:[{bookId:1,bookName:a,authorName:b,imageUrl:c,cateFineName:d,totalWords:e},{bookId:2,bookName:"吞噬九重天",authorName:"屠刀成佛",imageUrl:"https:\u002F\u002Fstatic.zongheng.com\u002Fa.jpg",cateFineName:f,totalWords:1250000}],popularRankList:[]}]}}("无敌天命","青鸾峰上","https:\u002F\u002Fstatic.zongheng.com\u002Fb.jpg","玄幻奇幻",2800000,"武侠仙侠"));</script>
        """.trimIndent()
        val zh = MainstreamRankService.parseZonghengNuxtHtml(zonghengNuxtIife, "monthTicketRankList")
        assertEquals(2, zh.size)
        assertEquals("无敌天命", zh[0].title)
        assertEquals("青鸾峰上", zh[0].author)
        assertEquals("玄幻奇幻", zh[0].category)
        assertEquals("280万字", zh[0].badge)
        assertEquals("https://static.zongheng.com/b.jpg", zh[0].coverUrl)
        assertEquals("吞噬九重天", zh[1].title)
        assertEquals("屠刀成佛", zh[1].author)

        val wereadJson = """
            {"books":[{"bookInfo":{"title":"三体全集","author":"刘慈欣","cover":"https://wfqqreader.cn/s_123.jpg","intro":"科幻巨著","category":"科幻","newRating":950}}]}
        """.trimIndent()
        val wr = MainstreamRankService.parseWeReadJson(wereadJson)
        assertEquals(1, wr.size)
        assertEquals("三体全集", wr[0].title)
        assertEquals("https://wfqqreader.cn/t6_123.jpg", wr[0].coverUrl)

        val biliJson = """
            {"data":{"list":[{"title":"魔男伊奇","author":["作者: 西修","宇佐崎代"],"vertical_cover":"https://i0.hdslb.com/1.jpg","styles":[{"name":"热血"}],"last_short_title":"111","comic_introduction":"奇幻大冒险"}]}}
        """.trimIndent()
        val bl = MainstreamRankService.parseBiliComicJson(biliJson)
        assertEquals(1, bl.size)
        assertEquals("魔男伊奇", bl[0].title)
        assertEquals("西修 / 宇佐崎代", bl[0].author)
        assertEquals("奇幻大冒险", bl[0].intro)
        assertEquals(2, bl[0].mediaType)

        val kuaikanJson = """
            {"data":{"rank_info":{"topics":[{"title":"无冕之鸮","user":{"nickname":"原点格子"},"description":"悬疑冒险","vertical_image_url":"https://hs1.v3mh.com/1.webp","tags":["悬疑"],"latest_comic":{"title":"第04话"}},{"title":"空作者测试","user":null,"vertical_image_url":"https://hs1.v3mh.com/2.webp","tags":null}]}}}
        """.trimIndent()
        val kk = MainstreamRankService.parseKuaikanJson(kuaikanJson)
        assertEquals(2, kk.size)
        assertEquals("无冕之鸮", kk[0].title)
        assertEquals("原点格子", kk[0].author)
        assertEquals("第04话", kk[0].badge)
        assertEquals("空作者测试", kk[1].title)
        assertEquals("", kk[1].author)

        val qqComicHtml = """
            <div class="top3-box-item top3-box-item2"><img class="comic-cover" src="https://img/2.jpg"/><strong class="comic-title">老二</strong></div>
            <div class="top3-box-item top3-box-item1"><img class="comic-cover" src="https://img/1.jpg"/><strong class="comic-title">老大</strong></div>
            <li class="comic-item"><img src="https://img/4.jpg"/><strong class="comic-title">老四</strong></li>
        """.trimIndent()
        val qqc = MainstreamRankService.parseQqComicMobileHtml(qqComicHtml)
        assertEquals(listOf("老大", "老二", "老四"), qqc.map { it.title })
    }

    @Test
    fun `OnlineBookService sanitizeAuthor strips broken navbar scrapes`() {
        val navJunk = """
            QQ阅读小说网
            首页
            分类
            排行榜
            书架
            轻泉流响 著
            第334章 登月与联盟创立者
            开始阅读
        """.trimIndent()
        assertEquals("轻泉流响", OnlineBookService.sanitizeAuthor(navJunk))

        val pureNav = "QQ阅读小说网\n首页\n排行榜\n书架\n手机版"
        assertEquals("", OnlineBookService.sanitizeAuthor(pureNav))

        assertEquals("三九音域", OnlineBookService.sanitizeAuthor("作者：三九音域"))
    }

    @Test
    fun `MainstreamBookstoreService parses all 4 paginated category bookstore formats`() {
        val wereadJson = """
            {"hasMore":1,"books":[{"bookInfo":{"title":"剑来","author":"烽火戏诸侯","cover":"https://wfqqreader.cn/s_1.jpg","intro":"大千世界","category":"男生小说-东方玄幻","newRating":942}}]}
        """.trimIndent()
        val wr = MainstreamBookstoreService.parseWeReadCategoryJson(wereadJson, page = 2, startRank = 21)
        assertTrue(wr.hasMore)
        assertEquals(1, wr.books.size)
        assertEquals(21, wr.books[0].rank)
        assertEquals("剑来", wr.books[0].title)
        assertEquals("https://wfqqreader.cn/t6_1.jpg", wr.books[0].coverUrl)

        val zonghengHtml = """
            <div class="bookbox fl">
              <div class="bookimg"><img src="https://static.zongheng.com/c.jpg"/></div>
              <div class="bookinfo">
                <div class="bookname"><a href="/book/1.html">元尊</a></div>
                <div class="bookilnk"><a href="/u/1">天蚕土豆</a>|<a href="/c/8101">玄幻奇幻</a>|<span>已完结</span></div>
                <div class="bookintro">天地为炉，万物为铜。</div>
              </div>
            </div>
            <a class="scrollpage" page="2">2</a>
        """.trimIndent()
        val zh = MainstreamBookstoreService.parseZonghengStoreHtml(zonghengHtml, page = 1, startRank = 1)
        assertTrue(zh.hasMore)
        assertEquals(1, zh.books.size)
        assertEquals("元尊", zh.books[0].title)
        assertEquals("天蚕土豆", zh.books[0].author)
        assertEquals("玄幻奇幻", zh.books[0].category)

        val kuaikanJson = """
            {"total":1587,"hits":{"topicMessageList":[{"title":"魔皇大管家","author_name":"天蚕","vertical_image_url":"https://hs1.v3mh.com/m.webp","category":["玄幻","热血"],"comics_count":620,"description":"魔皇重生"}]}}
        """.trimIndent()
        val kk = MainstreamBookstoreService.parseKuaikanFilterJson(kuaikanJson, page = 1, startRank = 1)
        assertTrue(kk.hasMore)
        assertEquals(1, kk.books.size)
        assertEquals("魔皇大管家", kk.books[0].title)
        assertEquals("共 620 话", kk.books[0].badge)
        assertEquals(2, kk.books[0].mediaType)

        val qqHtml = """
            <li class="ret-search-item">
              <div class="ret-works-cover">
                <img data-original="https://manhua.acimg.cn/1.jpg/420" src="//gtimgcdn.ac.qq.com/blank.gif"/>
                <span class="mod-cover-list-text">更新至845话</span>
              </div>
              <div class="ret-works-info">
                <h3 class="ret-works-title"><a title="一人之下">一人之下</a></h3>
                <p class="ret-works-author" title="米二">米二</p>
                <p class="ret-works-tags"><span>玄幻</span><span>战斗</span><span>人气：99亿</span></p>
                <p class="ret-works-decs">异人世界。</p>
              </div>
            </li>
            <a class="ret-page-next" href="/Comic/all/page/2">下一页</a>
        """.trimIndent()
        val qq = MainstreamBookstoreService.parseQqComicStoreHtml(qqHtml, page = 1, startRank = 1)
        assertTrue(qq.hasMore)
        assertEquals(1, qq.books.size)
        assertEquals("一人之下", qq.books[0].title)
        assertEquals("米二", qq.books[0].author)
        assertEquals("玄幻 · 战斗", qq.books[0].category)
        assertEquals("更新至845话", qq.books[0].badge)
    }

    @Test
    fun `Expanded mainstream platforms and concurrent meta-search dedup work accurately`() {
        val jjwxcJson = """
            [{"channelName":"VIP强推","data":[{"novelName":"乱浮生","authorName":"柿橙","cover":"https://img/1.jpg","novelIntroShort":"破镜重圆","novelSizeformat":"32万字"}]}]
        """.trimIndent()
        val jj = MainstreamRankService.parseJjwxcFullPageJson(jjwxcJson, targetBlockIndex = 0)
        assertEquals(1, jj.size)
        assertEquals("乱浮生", jj[0].title)
        assertEquals("柿橙", jj[0].author)

        val sfRank = """
            <ul><li class="bd_PHB_li1">月票榜</li><li class="bd_PHB_list"><span>1</span><span><a href="/Novel/1/">黑道公主</a></span>999</li></ul>
        """.trimIndent()
        assertEquals("黑道公主", MainstreamRankService.parseSfacgRankHtml(sfRank)[0].title)

        val zhSearch = """
            {"code":0,"data":{"datas":{"list":[{"name":"<font color=\"RED\">剑来</font>","authorName":"烽火戏诸侯","coverUrl":"/cover/a.jpg","catePName":"武侠仙侠","description":"陈平安","serialStatus":1}]}}}
        """.trimIndent()
        val zhs = MainstreamBookstoreService.parseZonghengSearchJson(zhSearch)
        assertEquals(1, zhs.size)
        assertEquals("剑来", zhs[0].title)
        assertEquals("https://static.zongheng.com/upload/s_image/cover/a.jpg", zhs[0].coverUrl)

        val mkzFilter = """
            {"data":{"list":[{"title":"妖神记","author_title":"踏雪动漫","cover":"http://oss.mkzcdn.com/1.jpg","feature":"妖灵之书","chapter_title":"第542话","finish":"1"}]}}
        """.trimIndent()
        val mkz = MainstreamBookstoreService.parseMkzhanFilterJson(mkzFilter, page = 1)
        assertEquals(1, mkz.books.size)
        assertEquals("妖神记", mkz.books[0].title)
        assertEquals("https://oss.mkzcdn.com/1.jpg", mkz.books[0].coverUrl)

        val dmTop = """
            <ul><li><img src="https://cdn.dongmanmanhua.cn/1.jpg"/><p class="genre">恋爱</p><p class="subj">地堡的白昼</p><p class="author">Lee</p><p class="summary">悬疑故事</p></li></ul>
        """.trimIndent()
        val dm = MainstreamRankService.parseDongmanTopHtml(dmTop)
        assertEquals(1, dm.size)
        assertEquals("地堡的白昼", dm[0].title)

        val merged = MainstreamBookstoreService.mergeAndRankMetaSearchResults(
            keyword = "剑来",
            items = listOf(
                MainstreamRankBook(1, "剑来外传", "其他作者", null, null, null, null, "p1", "源1", 0),
                MainstreamRankBook(2, "剑来", "烽火戏诸侯", null, null, null, null, "p1", "源1", 0),
                MainstreamRankBook(1, "剑来", "烽火戏诸侯", "https://img/hd.jpg", "大千世界", "仙侠", null, "p2", "微信读书", 0)
            )
        )
        assertEquals(2, merged.size)
        assertEquals("剑来", merged[0].title)
        assertEquals("https://img/hd.jpg", merged[0].coverUrl)
    }

    @Test
    fun `BookMatchScorer isLooseTitleCandidate is a zero-false-negative superset of score`() {
        assertTrue(BookMatchScorer.isLooseTitleCandidate("我在精神病院学斩神（又名：斩神）", "我在精神病院学斩神"))
        assertTrue(BookMatchScorer.isLooseTitleCandidate("剑来", "剑来（精校全本）"))
        assertTrue(BookMatchScorer.isLooseTitleCandidate("诡秘之主", "诡秘之主·番外"))
        assertFalse(BookMatchScorer.isLooseTitleCandidate("诡秘之主", "斗破苍穹"))
        assertFalse(BookMatchScorer.isLooseTitleCandidate("剑来", ""))
    }

    @Test
    fun `OnlineBookService readBoundedBytes caps oversized responses cleanly`() {
        val oversized = "A".repeat(1024 * 600).toByteArray()
        val body = okhttp3.ResponseBody.create(null, oversized)
        val capped = OnlineBookService.readBoundedBytes(body, 512 * 1024)
        assertEquals(512 * 1024, capped.size)
    }
}
