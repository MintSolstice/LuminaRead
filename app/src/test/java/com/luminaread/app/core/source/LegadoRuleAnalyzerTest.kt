package com.luminaread.app.core.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LegadoRuleAnalyzerTest {

    private val sampleHtml = """
        <html>
          <head><title>测试书城</title></head>
          <body>
            <div class="book-list">
              <ul class="items">
                <li class="item">
                  <a class="title" href="/book/101">星海漫游 广告删除</a>
                  <span class="author">作者：林岚</span>
                  <img data-original="//cdn.example.com/101.jpg" src="/placeholder.png" />
                </li>
                <li class="item">
                  <a class="title" href="book/202">暮色归途</a>
                  <span class="author">陈舟</span>
                  <img data-original="https://img.example.com/202.jpg" />
                </li>
              </ul>
            </div>
            <div id="content">
              <p>第一段正文内容。</p>
              <p>第二段正文内容。</p>
              <p class="noise">版权声明</p>
            </div>
            <div class="pager">
              <a href="/search?page=2">下一页</a>
            </div>
          </body>
        </html>
    """.trimIndent()

    private val sampleJson = """
        {
          "code": 0,
          "data": {
            "books": [
              {"name": "山河志", "author": "周衡", "url": "/b/1"},
              {"name": "云中录", "author": "沈言", "url": "/b/2"}
            ]
          }
        }
    """.trimIndent()

    @Test
    fun `parses CSS and Legado shorthand rules including url resolution and exclusions`() {
        val analyzer = RuleAnalyzer(sampleHtml, baseUrl = "https://example.com/search/")
        assertEquals(2, analyzer.getElements("class.book-list.0@tag.li").size)
        assertEquals(
            "https://example.com/book/101",
            analyzer.getString("class.item.0@tag.a.0@href", isUrl = true)
        )
        assertEquals(
            "https://example.com/search/book/202",
            analyzer.getString("class.item.1@tag.a.0@href", isUrl = true)
        )
        assertEquals(
            "https://cdn.example.com/101.jpg",
            analyzer.getString("class.item.0@tag.img@data-original", isUrl = true)
        )
        assertEquals(
            "https://example.com/search?page=2",
            analyzer.getString("text.下一页@href", isUrl = true)
        )

        val textLines = analyzer.getStringList("id.content@tag.p!2@textNodes")
        assertEquals(listOf("第一段正文内容。", "第二段正文内容。"), textLines)
    }

    @Test
    fun `supports fallback OR, merge AND, and interleave zip combinators`() {
        val analyzer = RuleAnalyzer(sampleHtml, baseUrl = "https://example.com")

        // || fallback
        assertEquals(
            "暮色归途",
            analyzer.getString("class.missing@text||class.item.1@class.title@text")
        )

        // && merge
        val merged = analyzer.getStringList("class.item.0@class.title@text&&class.item.1@class.title@text")
        assertEquals(listOf("星海漫游 广告删除", "暮色归途"), merged)

        // %% interleave zip
        val zipped = analyzer.getStringList("class.item@class.title@text%%class.item@class.author@text")
        assertEquals(listOf("星海漫游 广告删除", "作者：林岚", "暮色归途", "陈舟"), zipped)
    }

    @Test
    fun `supports XPath and JsonPath rules`() {
        val htmlAnalyzer = RuleAnalyzer(sampleHtml, baseUrl = "https://example.com")
        assertEquals(
            listOf("星海漫游 广告删除", "暮色归途"),
            htmlAnalyzer.getStringList("@XPath://a[@class='title']/text()")
        )
        assertEquals(
            "https://example.com/search?page=2",
            htmlAnalyzer.getString("//div[@class='pager']/a/@href", isUrl = true)
        )

        val jsonAnalyzer = RuleAnalyzer(sampleJson, baseUrl = "https://example.com")
        assertEquals(
            listOf("山河志", "云中录"),
            jsonAnalyzer.getStringList("$.data.books[*].name")
        )
        assertEquals(
            listOf("周衡", "沈言"),
            jsonAnalyzer.getStringList("@json:$.data.books[*].author")
        )
    }

    @Test
    fun `supports regex removal, replacement, and first-only matching`() {
        val analyzer = RuleAnalyzer(sampleHtml, baseUrl = "https://example.com")
        assertEquals(
            "星海漫游",
            analyzer.getString("class.item.0@class.title@text##\\s*广告.*##")
        )
        assertEquals(
            "101",
            analyzer.getString("class.item.0@tag.a.0@href##\\d+###")
        )
        assertEquals(
            "a-X-b-2",
            RuleAnalyzer("a-1-b-2").getString("<js>result</js>##\\d+##X###")
        )
    }

    @Test
    fun `supports Rhino @js and js tags with java helpers, error isolation, and timeout`() {
        val analyzer = RuleAnalyzer(sampleHtml, baseUrl = "https://example.com/root")
        assertEquals(
            "HELLO-WORLD",
            analyzer.getString("class.item.1@class.title@text@js:'hello-world'.toUpperCase()")
        )

        // <js>...</js> + java.base64Decode / base64Encode / md5Encode / hexDecodeToString
        val scriptRule = """
            <js>
            var enc = java.base64Encode("拾页");
            var dec = java.base64Decode(enc);
            var md5 = java.md5Encode("abc");
            var hex = java.hexDecodeToString("6869");
            dec + "|" + md5 + "|" + hex + "|" + baseUrl;
            </js>
        """.trimIndent()
        assertEquals(
            "拾页|900150983cd24fb0d6963f7d28e17f72|hi|https://example.com/root",
            analyzer.getString(scriptRule)
        )

        // Exception isolation: broken JS does not crash
        assertEquals("", analyzer.getString("@js:throw new Error('boom')"))

        // Timeout protection against infinite loop
        val fastBridge = RhinoJsBridge(timeoutMs = 200L)
        val t0 = System.currentTimeMillis()
        val loopResult = fastBridge.eval("while (true) {}")
        val elapsed = System.currentTimeMillis() - t0
        assertTrue(loopResult.isFailure)
        assertTrue("Expected timeout to abort promptly, got ${elapsed}ms", elapsed < 2_500L)

        // Sandbox blocks dangerous JVM classes
        val blocked = fastBridge.eval("java.lang.Runtime.getRuntime()")
        assertTrue(blocked.isFailure)
    }

    @Test
    fun `LegadoSourceParser tolerates single object, array, unknown fields, and mixed types`() {
        val mixedArrayJson = """
            [
              {
                "bookSourceUrl": "https://example.com",
                "bookSourceName": "示例书源",
                "enabled": 1,
                "weight": "42",
                "unknownExtraField": {"foo": "bar"},
                "searchUrl": "/search?q={{key}}&p={{page}}",
                "ruleSearch": {
                  "bookList": "class.item",
                  "name": "class.title@text",
                  "bookUrl": "tag.a.0@href"
                }
              },
              {
                "bookSourceUrl": "https://example.org",
                "bookSourceName": "禁用源",
                "enabled": "false",
                "ruleSearch": "{\"bookList\":\"li\",\"name\":\"a@text\"}"
              }
            ]
        """.trimIndent()

        val parsed = LegadoSourceParser.parseSources(mixedArrayJson)
        assertEquals(2, parsed.size)
        assertTrue(parsed[0].enabled)
        assertEquals(42, parsed[0].weight)
        assertEquals("class.item", parsed[0].ruleSearch?.bookList)
        assertFalse(parsed[1].enabled)
        assertEquals("li", parsed[1].ruleSearch?.bookList)

        // Round-trip entity conversion
        val entity = parsed[0].toEntity()
        val restored = entity.toRule()
        assertEquals(parsed[0].bookSourceUrl, restored.bookSourceUrl)
        assertEquals(parsed[0].ruleSearch?.name, restored.ruleSearch?.name)

        // Single object form
        val singleJson = """{"bookSourceUrl":"https://single.example.com","bookSourceName":"单源"}"""
        val single = LegadoSourceParser.parseSources(singleJson)
        assertEquals(1, single.size)
        assertEquals("单源", single[0].bookSourceName)
    }

    @Test
    fun `parseExploreCategories supports JSON array and title-url formats with hot ranking priority`() {
        val jsonExploreSource = com.luminaread.app.core.model.BookSourceRule(
            bookSourceUrl = "https://rank.example.com",
            bookSourceName = "示例榜单源",
            exploreUrl = """
                [
                  {"title": "男生频道", "url": ""},
                  {"title": "言情小说", "url": "/cat/romance?p={{page}}"},
                  {"title": "月票榜", "url": "/rank/yuepiao?p={{page}}"},
                  {"title": "推荐榜单", "url": "/rank/hot?p={{page}}"},
                  {"title": "脚本源", "url": "@js:return '/bad'"}
                ]
            """.trimIndent()
        )
        val jsonCats = OnlineBookService.parseExploreCategories(jsonExploreSource)
        assertEquals(3, jsonCats.size)
        assertEquals("推荐榜单", jsonCats[0].title)
        assertEquals("月票榜", jsonCats[1].title)

        val lineExploreSource = com.luminaread.app.core.model.BookSourceRule(
            bookSourceUrl = "https://line.example.com",
            bookSourceName = "行式源",
            exploreUrl = "历史军事::/class/4.htm\n全部分类::/class/0.htm&&玄幻魔法::/class/1.htm\n热门推荐::/rank/hot.htm"
        )
        val lineCats = OnlineBookService.parseExploreCategories(lineExploreSource)
        assertEquals(4, lineCats.size)
        assertEquals("热门推荐", lineCats[0].title)
    }

    @Test
    fun `parses JSON Map items, inline templates, put rules, leading onclick attr, and POST options`() {
        val apiResponse = """
            {
              "result": {
                "books": [
                  {"_id": "abc123", "bookname": "大道争锋", "author": "误道者", "tags": "仙侠"}
                ]
              }
            }
        """.trimIndent()
        val rootAnalyzer = RuleAnalyzer(apiResponse, baseUrl = "https://api.example.com")
        val items = rootAnalyzer.getElements("$.result.books[*]")
        assertEquals(1, items.size)

        val itemAnalyzer = RuleAnalyzer(items.first(), baseUrl = "https://api.example.com")
        assertEquals("大道争锋", itemAnalyzer.getString("$.bookname@put:{id:_id,name:bookname}"))
        assertEquals(
            "https://api.example.com/book/abc123",
            itemAnalyzer.getString("https://api.example.com/book/{{$._id}}", isUrl = true)
        )
        assertEquals(
            "https://api.example.com/detail,{'method':'POST','body':'bid=abc123'}",
            itemAnalyzer.getString("/detail,{'method':'POST','body':'bid={{$._id}}'}", isUrl = true)
        )

        // Inline CSS template {{@@...}} + leading @onclick@js:... on selected card element
        val cardHtml = """<div class="card" onclick="openBook('/b/99', '', '')"><span class="tag">玄幻</span></div>"""
        val cardDocAnalyzer = RuleAnalyzer(cardHtml, baseUrl = "https://m.example.com")
        val cardEl = cardDocAnalyzer.getElements(".card").first()
        val cardAnalyzer = RuleAnalyzer(cardEl, baseUrl = "https://m.example.com")
        assertEquals("类型：玄幻", cardAnalyzer.getString("类型：{{@@.tag@text}}"))
        assertEquals(
            "https://m.example.com/b/99",
            cardAnalyzer.getString("@onclick@js:result.match(/\\('(.*?)'/)[1]", isUrl = true)
        )

        // Page-conditional `<,index_{{page}}.html>` and single-quoted JSON options
        assertEquals(
            "/book/",
            OnlineBookService.resolvePageConditionals("/book/<,index_{{page}}.html>", page = 1)
        )
        assertEquals(
            "/book/index_{{page}}.html",
            OnlineBookService.resolvePageConditionals("/book/<,index_{{page}}.html>", page = 2)
        )
        val opts = OnlineBookService.parseUrlOptions("{'method': 'POST', 'body': 'bid=42', 'charset': 'GBK'}")
        assertEquals("POST", opts?.get("method")?.toString()?.trim('"'))
        assertEquals("bid=42", opts?.get("body")?.toString()?.trim('"'))
        assertEquals("GBK", opts?.get("charset")?.toString()?.trim('"'))
    }

    @Test
    fun `decodeResponseBytes handles gbk meta headerless fallback and utf8 cleanly`() {
        val sample = "红叶书斋·我在精神病院学斩神"
        val gb18030 = java.nio.charset.Charset.forName("GB18030")

        // 1. GBK bytes with meta charset after >1200 bytes padding
        val padding = "<!-- " + "a".repeat(1300) + " -->"
        val metaHtml = "<html><head>$padding<meta http-equiv=\"Content-Type\" content=\"text/html; charset=gbk\"></head><body>$sample</body></html>"
        val metaDecoded = OnlineBookService.decodeResponseBytes(
            bytes = metaHtml.toByteArray(gb18030),
            contentTypeHeader = "text/html",
            explicitCharset = null
        )
        assertTrue(metaDecoded.contains(sample))

        // 2. GBK bytes with HTTP Content-Type: text/html; charset=gb2312
        val headerDecoded = OnlineBookService.decodeResponseBytes(
            bytes = sample.toByteArray(gb18030),
            contentTypeHeader = "text/html; charset=gb2312",
            explicitCharset = null
        )
        assertEquals(sample, headerDecoded)

        // 3. Headerless GBK bytes & mislabeled UTF-8 Content-Type auto-fallback to GB18030
        val headerlessDecoded = OnlineBookService.decodeResponseBytes(
            bytes = sample.toByteArray(gb18030),
            contentTypeHeader = null,
            explicitCharset = null
        )
        assertEquals(sample, headerlessDecoded)

        val mislabeledDecoded = OnlineBookService.decodeResponseBytes(
            bytes = sample.toByteArray(gb18030),
            contentTypeHeader = "text/html; charset=utf-8",
            explicitCharset = null
        )
        assertEquals(sample, mislabeledDecoded)

        // 4. Valid UTF-8 bytes remain untouched
        val utf8Decoded = OnlineBookService.decodeResponseBytes(
            bytes = sample.toByteArray(Charsets.UTF_8),
            contentTypeHeader = "text/html; charset=utf-8",
            explicitCharset = null
        )
        assertEquals(sample, utf8Decoded)
    }
}
