package com.luminaread.app.core.source

import com.luminaread.app.core.model.ContentRule
import com.luminaread.app.core.model.OnlineChapterItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartSourceUpgradeTest {

    @Test
    fun `smart importer unwraps yuedu and legado deep links`() {
        val yuedu = "yuedu://booksource/importonline?src=https%3A%2F%2Fexample.com%2Fsources.json"
        assertEquals("https://example.com/sources.json", SmartSourceImporter.unwrapImportUrl(yuedu))

        val legado = "legado://import/bookSource?src=https%3A%2F%2Fraw.githubusercontent.com%2Ffoo%2Fbar%2Fmain%2Fs.json"
        assertEquals("https://raw.githubusercontent.com/foo/bar/main/s.json", SmartSourceImporter.unwrapImportUrl(legado))

        val mirrors = SmartSourceImporter.buildMirrorFallbackUrls(legado)
        assertTrue(mirrors.size >= 4)
        assertTrue(mirrors.first().startsWith("https://edgeone.gh-proxy.org/"))
        assertTrue(mirrors.any { it.startsWith("https://gh-proxy.com/") })
    }

    @Test
    fun `smart importer sniffs subscription links from navigation HTML`() {
        val html = """
            <!doctype html>
            <html><head><title>书源合集</title></head><body>
              <a href="yuedu://booksource/importonline?src=https%3A%2F%2Fcdn.example.com%2Fmain.json">主力小说源</a>
              <a href="/packs/comic.json">漫画合集</a>
              <a href="https://example.com/about.html">关于</a>
            </body></html>
        """.trimIndent()
        val (title, links) = SmartSourceImporter.sniffSubscriptionLinksFromHtml(html, "https://yuedu.example.com/")
        assertEquals("书源合集", title)
        assertEquals(2, links.size)
        assertEquals("https://cdn.example.com/main.json", links[0].url)
        assertEquals("https://yuedu.example.com/packs/comic.json", links[1].url)
    }

    @Test
    fun `inferEffectiveSourceType upgrades mislabeled comic sources without affecting novels`() {
        assertEquals(
            2,
            LegadoSourceParser.inferEffectiveSourceType(
                rawType = 0,
                name = "再漫画",
                group = "漫画",
                contentRule = ContentRule(content = "class.comic@tag.img@src", imageStyle = "FULL")
            )
        )
        assertEquals(
            0,
            LegadoSourceParser.inferEffectiveSourceType(
                rawType = 0,
                name = "笔趣阁小说",
                group = "小说",
                contentRule = ContentRule(content = "#content@html")
            )
        )
        assertEquals(
            0,
            LegadoSourceParser.inferEffectiveSourceType(
                rawType = 0,
                name = "轻小说文库",
                group = "轻小说",
                contentRule = ContentRule(content = "tag.img@src", imageStyle = "DEFAULT")
            )
        )
    }

    @Test
    fun `explore category normalizer merges synonyms into mainstream channels`() {
        val raw = listOf(
            ExploreCategory("总推", "t1", "u1", "源A"),
            ExploreCategory("月排行榜", "t2", "u2", "源B"),
            ExploreCategory("东方玄幻", "t3", "u3", "源A"),
            ExploreCategory("全本完结", "t4", "u4", "源B")
        )
        val channels = ExploreCategoryNormalizer.groupExploreCategories(raw, mediaType = 0)
        assertEquals(listOf("热榜", "玄幻", "完本"), channels.map { it.title })
        assertEquals(2, channels.first { it.title == "热榜" }.categories.size)
    }

    @Test
    fun `matchChapterIndex aligns chapter across different sources by title and number`() {
        val newChapters = listOf(
            OnlineChapterItem(0, "序章 起点", "u0"),
            OnlineChapterItem(1, "第1章 青萍", "u1"),
            OnlineChapterItem(2, "第2章 剑鸣", "u2"),
            OnlineChapterItem(3, "第12章 远行", "u3")
        )
        assertEquals(2, OnlineBookService.matchChapterIndex("第2章 剑鸣", 0, newChapters))
        assertEquals(3, OnlineBookService.matchChapterIndex("第12章", 0, newChapters))
        assertEquals(1, OnlineBookService.matchChapterIndex("完全不一样的标题", 1, newChapters))
    }

    @Test
    fun `parseSources handles legacy flat comic source format and cleans explore categories`() {
        val raw = """
            [
              {
                "bookSourceName": "◯ YYDS",
                "bookSourceGroup": "◯ 漫画",
                "bookSourceType": "漫画",
                "bookSourceUrl": "http://www.yydsmh.com",
                "enable": true,
                "httpUserAgent": "Mozilla/5.0 Mobile",
                "ruleFindUrl": "◯ 主页 ::http://www.yydsmh.com/\n⚪︎ 热血 ::/manga-lists/9/热血/3/searchPage.html\n⚪︎ 日漫 ::/japan/searchPage.html",
                "ruleSearchUrl": "http://www.yydsmh.com/search?q=searchKey&p=searchPage",
                "ruleSearchList": ".item",
                "ruleSearchName": "a@text",
                "ruleSearchNoteUrl": "a@href",
                "ruleChapterList": "#chapters li",
                "ruleChapterName": "a@text",
                "ruleContentUrl": "a@href",
                "ruleBookContent": "class.item@img@data-src@Header:{Referer:host}"
              }
            ]
        """.trimIndent()
        val parsed = LegadoSourceParser.parseSources(raw)
        assertEquals(1, parsed.size)
        val src = parsed[0]
        assertEquals(2, src.bookSourceType)
        assertTrue(src.enabled)
        assertTrue(src.header.orEmpty().contains("Mozilla/5.0 Mobile"))
        assertTrue(!src.exploreUrl.isNullOrBlank())
        assertTrue(!src.searchUrl.isNullOrBlank())
        assertEquals(".item", src.ruleSearch?.bookList)
        assertEquals(".item", src.ruleExplore?.bookList)
        assertEquals("#chapters li", src.ruleToc?.chapterList)
        assertEquals("FULL", src.ruleContent?.imageStyle)

        val cats = OnlineBookService.parseExploreCategories(src)
        assertEquals(3, cats.size)
        assertTrue(cats.any { it.title == "热血" })
        assertTrue(cats.any { it.title == "日漫" })
        assertTrue(cats.none { it.title.startsWith("◯") || it.title.startsWith("⚪") })
    }

    @Test
    fun `parseSources applies batch comic context classification without misclassifying novels`() {
        val raw = """
            [
              {"bookSourceName":"源A","bookSourceType":"漫画","bookSourceUrl":"https://a.example.com","ruleBookContent":"img@src"},
              {"bookSourceName":"源B","bookSourceType":"漫画","bookSourceUrl":"https://b.example.com","ruleBookContent":"img@src"},
              {"bookSourceName":"源C","bookSourceType":"漫画","bookSourceUrl":"https://c.example.com","ruleBookContent":"img@src"},
              {"bookSourceName":"波洞","bookSourceType":0,"bookSourceUrl":"https://d.example.com","ruleBookContent":".page img@src"},
              {"bookSourceName":"纯小说站","bookSourceType":0,"bookSourceUrl":"https://n.example.com","ruleBookContent":"#content@text"}
            ]
        """.trimIndent()
        val parsed = LegadoSourceParser.parseSources(raw).associateBy { it.bookSourceName }
        assertEquals(2, parsed["波洞"]?.bookSourceType)
        assertEquals(0, parsed["纯小说站"]?.bookSourceType)
    }

    @Test
    fun `explore category normalizer builds two-level primary groups for novels and comics`() {
        val novelRaw = listOf(
            ExploreCategory("总推", "t1", "u1", "源A"),
            ExploreCategory("玄幻", "t2", "u2", "源A"),
            ExploreCategory("古言", "t3", "u3", "源B"),
            ExploreCategory("二次元", "t4", "u4", "源A"),
            ExploreCategory("完本", "t5", "u5", "源B")
        )
        val novelGroups = ExploreCategoryNormalizer.buildPrimaryGroups(novelRaw, mediaType = 0)
        assertEquals(listOf("榜单", "男频", "女频", "轻小说", "专题"), novelGroups.map { it.title })

        val comicRaw = listOf(
            ExploreCategory("热门", "c1", "u1", "漫A"),
            ExploreCategory("热门", "c2", "u2", "漫B"),
            ExploreCategory("日漫", "c3", "u3", "漫A"),
            ExploreCategory("热血", "c4", "u4", "漫B"),
            ExploreCategory("少女", "c5", "u5", "漫A")
        )
        val comicGroups = ExploreCategoryNormalizer.buildPrimaryGroups(comicRaw, mediaType = 2)
        assertEquals(listOf("榜单", "地区", "题材", "专题"), comicGroups.map { it.title })
        assertEquals(2, comicGroups.first { it.title == "榜单" }.subChannels.first { it.title == "热门" }.sourceCount)
    }

    @Test
    fun `legacy URL header charset and placeholder helpers parse cleanly`() {
        val (noHeader, headers) = OnlineBookService.stripInlineHeaders(
            "https://img.example.com/1.jpg@Header:{Referer:host}",
            "https://comic.example.com"
        )
        assertEquals("https://img.example.com/1.jpg", noHeader)
        assertEquals("https://comic.example.com/", headers["Referer"])

        val (noCharset, charset) = OnlineBookService.stripInlineCharset("https://s.example.com?q=searchKey@char=gbk")
        assertEquals("gbk", charset)
        assertEquals(
            "https://s.example.com?q=%E6%B5%B7%E8%B4%BC&p=2&o=1",
            OnlineBookService.applyUrlPlaceholders("$noCharset&p=searchPage&o=searchPage-1", "%E6%B5%B7%E8%B4%BC", 2)
        )
    }

    @Test
    fun `parseSourcesDetailed filters encrypted yiciyuan sources while keeping plain sources`() {
        val raw = """
            [
              {"bookSourceName":"加密漫","bookSourceType":"漫画","bookSourceUrl":"https://enc.example.com","ruleChapterList":":_H006_abcdef==","ruleBookContent":":_H006_1234=="},
              {"bookSourceName":"明文漫","bookSourceType":"漫画","bookSourceUrl":"https://ok.example.com","ruleChapterList":"li a","ruleBookContent":"img@src"}
            ]
        """.trimIndent()
        val report = LegadoSourceParser.parseSourcesDetailed(raw, skipEncrypted = true)
        assertEquals(1, report.skippedEncryptedCount)
        assertEquals(1, report.usable.size)
        assertEquals("明文漫", report.usable[0].bookSourceName)
    }

    @Test
    fun `smart importer builds domestic multi-mirror fallback queues for jsdelivr and github`() {
        val jsd = SmartSourceImporter.buildMirrorFallbackUrls(
            "https://cdn.jsdelivr.net/gh/foo/bar@main/sources.json"
        )
        assertTrue(jsd.first().startsWith("https://cdn.jsdmirror.com/"))
        assertTrue(jsd.any { it.startsWith("https://gcore.jsdelivr.net/") })
        assertTrue(jsd.any { it.startsWith("https://edgeone.gh-proxy.org/") })
        assertTrue(jsd.last() == "https://cdn.jsdelivr.net/gh/foo/bar@main/sources.json")

        val gh = SmartSourceImporter.buildMirrorFallbackUrls(
            "https://raw.githubusercontent.com/foo/bar/main/sources.json"
        )
        assertTrue(gh.first().startsWith("https://edgeone.gh-proxy.org/"))
        assertTrue(gh.any { it.startsWith("https://gh-proxy.org/") })
        assertTrue(gh.last() == "https://raw.githubusercontent.com/foo/bar/main/sources.json")
    }

    @Test
    fun `rule analyzer supports reverse list prefix, implicit json path, put-get vars, and single-hash replace`() {
        val json = """{"data":{"chapters":[{"name":"第1话","id":"c1"},{"name":"第2话","id":"c2"}]}}"""
        val sharedBridge = RhinoJsBridge()
        val analyzer = RuleAnalyzer(content = json, baseUrl = "https://api.example.com", jsBridge = sharedBridge)

        // 前导 `-` 倒序 + 省略 `$.` 的 JSONPath
        val reversed = analyzer.getElements("-data.chapters.*")
        assertEquals(2, reversed.size)
        val firstRow = RuleAnalyzer(content = reversed[0], jsBridge = sharedBridge)
        assertEquals("第2话", firstRow.getString("name"))

        // `@put:{...}` + `@get:{...}` 跨步骤共享变量池
        assertEquals("第2话", firstRow.getString("@put:{cid:id}name"))
        val otherAnalyzer = RuleAnalyzer(content = "<html></html>", jsBridge = sharedBridge)
        assertEquals("c2", otherAnalyzer.getString("@get:{cid}"))

        // 单 `#` 正则替换不破坏普通 CSS `#id`
        val html = """<div id="main"><img data-src="https://img.example.com/a.jpg"></div>"""
        val htmlAnalyzer = RuleAnalyzer(content = html, baseUrl = "https://comic.example.com")
        assertEquals("http://img.example.com/a.jpg", htmlAnalyzer.getString("#main img@data-src#https#http"))
    }
}
