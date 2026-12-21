package com.luminaread.app.core.source

import com.luminaread.app.core.comic.ComicArchiveParser
import com.luminaread.app.core.model.BookSourceRule
import com.luminaread.app.ui.components.LuminaToastState
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

class LegadoV112CompatTest {

    @Test
    fun singleHashFix_doesNotBreakCssIdSelectors() {
        val html = """
            <html><body>
              <div id="chapters-list"><a href="/c/1">第一章</a><a href="/c/2">第二章</a></div>
              <div id="mulun"><div class="juan">第一卷</div></div>
            </body></html>
        """.trimIndent()
        val analyzer = RuleAnalyzer(html, baseUrl = "https://example.com")
        assertEquals(2, analyzer.getElements("@css:#chapters-list a").size)
        assertEquals("第一卷", analyzer.getString("@css:#mulun>.juan@text"))
    }

    @Test
    fun singleHashLegacyReplacement_stillWorksAfterAttrExtractor() {
        val html = """
            <div class="item"><img data-src="https://img.example.com/1.jpg"></div>
        """.trimIndent()
        val analyzer = RuleAnalyzer(html, baseUrl = "http://www.yydsmh.com")
        assertEquals("http://img.example.com/1.jpg", analyzer.getString("class.item@img@data-src#https#http"))
    }

    @Test
    fun trailingAtHeader_strippedFromCssAndJs_andAttachedToComicUrls() {
        val rule = "class.item@img@data-src#https#http\n@Header:{Referer:host}"
        val html = """<div class="item"><img data-src="https://cdn.yydsmh.com/p1.jpg"></div>"""
        val src = BookSourceRule(bookSourceUrl = "http://www.yydsmh.com", bookSourceName = "YYDS", bookSourceType = 2)
        val analyzer = RuleAnalyzer(html, baseUrl = "http://www.yydsmh.com/ch1", source = src)
        val out = analyzer.getString(rule)
        val urls = ComicArchiveParser.extractComicImageRawEntries(out, "http://www.yydsmh.com/ch1")
        assertEquals(1, urls.size)
        val (cleanUrl, headers) = OnlineBookService.extractInlineUrlHeaders(urls.first(), src.bookSourceUrl)
        assertEquals("http://cdn.yydsmh.com/p1.jpg", cleanUrl)
        assertEquals("http://www.yydsmh.com/", headers["Referer"])
    }

    @Test
    fun comicArchiveParser_preservesPerImageJsonHeaders() {
        val raw = """<img src="https://img.iyouman.com/1.jpg,{"headers":{"Referer":"https://m.iyouman.com/"}}">"""
        val urls = ComicArchiveParser.extractComicImageRawEntries(raw, "https://m.iyouman.com/ch1")
        assertEquals(1, urls.size)
        val (clean, headers) = OnlineBookService.extractInlineUrlHeaders(urls.first(), "https://m.iyouman.com")
        assertEquals("https://img.iyouman.com/1.jpg", clean)
        assertEquals("https://m.iyouman.com/", headers["Referer"])
    }

    @Test
    fun jsonPathToJs_serializesStructuredJsonForJsonParse_zaimanhua() {
        val detailJson = """
            {
              "data": {
                "id": 9981,
                "chapterList": [
                  {"title": "连载", "data": [{"chapter_title": "第2话", "chapter_id": 2}, {"chapter_title": "第1话", "chapter_id": 1}]}
                ],
                "page_url": ["https://img.zmh.com/1.jpg", "https://img.zmh.com/2.jpg"]
              }
            }
        """.trimIndent()
        val analyzer = RuleAnalyzer(detailJson, baseUrl = "https://manhua.zaimanhua.com")
        val tocRule = """
            ${'$'}..chapterList
            @js:
            result = JSON.parse(result)[0];
            var res = [];
            result.forEach(function(v){
              res.push(JSON.stringify({chapter_title: v.title, isV: true}));
              v.data.reverse().forEach(function(c){ res.push(JSON.stringify(c)); });
            });
            res;
        """.trimIndent()
        val els = analyzer.getElements(tocRule)
        assertEquals(3, els.size)
        val contentRule = """${'$'}..page_url
@js:
JSON.parse(result).map(function(u){ return '<img src="' + u + '">'; }).join('\n');"""
        val imgsHtml = analyzer.getString(contentRule)
        assertTrue(imgsHtml.contains("https://img.zmh.com/1.jpg"))
        assertTrue(imgsHtml.contains("https://img.zmh.com/2.jpg"))
    }

    @Test
    fun jsRulePrefixTemplate_expandedBeforeJsExecution() {
        val json = """{"data":{"id":12345}}"""
        val bridge = RhinoJsBridge()
        val analyzer = RuleAnalyzer(json, jsBridge = bridge)
        val out = analyzer.getString("@js:\njava.put('bid', `{{\$..id}}`);\njava.get('bid');")
        assertEquals("12345", out)
        assertEquals("12345", bridge.getVar("bid"))
    }

    @Test
    fun singleBraceJsonPathTemplate_xinmanhua() {
        val json = """{"id":"42","attributes":{"title":"第一话"}}"""
        val analyzer = RuleAnalyzer(json)
        assertEquals(
            "https://xapi.xinmanhua.net/chapters/42/qualitywebs",
            analyzer.getString("https://xapi.xinmanhua.net/chapters/{$.id}/qualitywebs")
        )
    }

    @Test
    fun bracketIndexShorthand_andAllInOneRegex() {
        val html = """<div><p>A</p><p>B</p><p>C</p></div>"""
        val analyzer = RuleAnalyzer(html)
        assertEquals("C", analyzer.getString("tag.p[-1]@text"))
        assertEquals("A", analyzer.getString("tag.p[0]@text"))
        val links = analyzer.getStringList(""" :<a href="([^"]+)">""".trim())
        assertTrue(links.isEmpty())
        val withLinks = """<a href="/a1">1</a><a href="/a2">2</a>"""
        assertEquals(listOf("/a1", "/a2"), RuleAnalyzer(withLinks).getStringList(""":href="([^"]+)""""))
    }

    @Test
    fun jsRuntime_strResponse_getElement_toast_jsLib_andSymmetricCrypto() {
        val src = BookSourceRule(
            bookSourceUrl = "https://demo.example.com",
            bookSourceName = "Demo",
            bookSourceComment = "comment-ok",
            jsLib = "const HO = 'https://jslib.example.com'; function greet(x){ return HO + '/' + x; }"
        )
        val html = """<div class="readerContainer" data-id="7788"><p>hello</p></div>"""
        val logs = mutableListOf<String>()
        val bridge = RhinoJsBridge(
            logger = { logs.add(it) },
            httpExecutor = { url, method, _, _ ->
                RhinoJsBridge.JsStrResponse(url = url, code = 200, bodyText = """{"ok":"$method:$url"}""")
            }
        )
        val script = """
            java.toast("hi");
            var el = java.getElement('.readerContainer');
            var id = el.attr('data-id');
            var postBody = java.post('https://api.example.com/list', 'id=' + id, {Referer: baseUrl}).body();
            var crypto = java.createSymmetricCrypto('AES/ECB/PKCS5Padding', '1234567890123456');
            var cipherHex = crypto.encryptHex('lumina-comic');
            var plain = crypto.decryptStr(cipherHex);
            greet(id) + '|' + JSON.parse(postBody).ok + '|' + plain + '|' + source.bookSourceComment;
        """.trimIndent()
        val result = bridge.eval(script, result = html, baseUrl = "https://demo.example.com/b/1", source = src).getOrThrow()
        assertEquals(
            "https://jslib.example.com/7788|POST:https://api.example.com/list|lumina-comic|comment-ok",
            result
        )
        assertTrue(logs.any { it.contains("toast: hi") })
    }

    @Test
    fun sourceCookieJar_sharesAcrossSubdomainsAndRhino() {
        val jar = SourceCookieJar()
        val url = "https://wap.faloo.com/login".toHttpUrl()
        val cookie = Cookie.Builder().name("sid").value("abc123").domain("faloo.com").path("/").build()
        jar.saveFromResponse(url, listOf(cookie))
        assertEquals("sid=abc123", jar.getCookieHeader("https://b.faloo.com/803801.html"))
        assertEquals("abc123", jar.getCookieValue("https://b.faloo.com", "sid"))

        val bridge = RhinoJsBridge(cookieJar = jar)
        assertEquals("abc123", bridge.eval("""cookie.getCookie('https://b.faloo.com', 'sid');""").getOrThrow())
        bridge.eval("""cookie.removeCookie('https://wap.faloo.com');""")
        assertEquals("", jar.getCookieHeader("https://b.faloo.com/803801.html"))
    }

    @Test
    fun falooIntroCleaning_andHeuristicTocRescueDivTd3() {
        val rawIntro = """职场女性骚扰？<br/>愤然离职后为何被神秘游戏选中？&nbsp;&lrm;<br/>危机四伏！"""
        val cleaned = OnlineBookService.cleanIntroText(rawIntro)
        assertFalse(cleaned.contains("<br"))
        assertEquals("职场女性骚扰？\n愤然离职后为何被神秘游戏选中？\n危机四伏！", cleaned)

        val falooHtml = buildString {
            append("<html><body><nav><a href=\"/home\">首页</a><a href=\"/rank\">排行</a></nav><div class=\"list\">")
            for (i in 1..15) {
                append("""<div class="DivTr"><div class="DivTd3"><a href="//b.faloo.com/803801_$i.html">第${i}章 测试章节$i</a></div></div>""")
            }
            append("</div><footer><a href=\"/about\">关于</a></footer></body></html>")
        }
        val rescued = OnlineBookService.extractHeuristicTocChapters(
            html = falooHtml,
            baseUrl = "https://b.faloo.com/803801.html",
            bookUrl = "https://b.faloo.com/803801.html"
        )
        assertEquals(15, rescued.size)
        assertEquals("https://b.faloo.com/803801_1.html", rescued.first().url)
        assertEquals("第1章 测试章节1", rescued.first().title)
    }

    @Test
    fun requiresWebView_andLegadoNewFields_parsedCorrectly() {
        val json = """
            [{
              "bookSourceName": "测试WebView源",
              "bookSourceUrl": "https://wv.example.com",
              "enabledCookieJar": true,
              "jsLib": "const VER = 1;",
              "loginHeader": "{\"Authorization\":\"Bearer x\"}",
              "ruleToc": {"chapterUrl": "href##$##,{\"webView\": true}"}
            }]
        """.trimIndent()
        val parsed = LegadoSourceParser.parseSources(json).single()
        assertTrue(parsed.enabledCookieJar)
        assertEquals("const VER = 1;", parsed.jsLib)
        assertNotNull(parsed.loginHeader)
        assertTrue(LegadoSourceParser.requiresWebView(parsed))
    }

    @Test
    fun luminaToastState_replacesImmediately_andCooldownsBoundaryHints() {
        val fakeNow = AtomicLong(10_000L)
        val state = LuminaToastState(clockMs = fakeNow::get)

        assertTrue(state.show("第一条消息"))
        val firstId = state.current.value?.id
        assertTrue(state.show("第二条消息"))
        assertEquals("第二条消息", state.current.value?.text)
        assertTrue((state.current.value?.id ?: 0L) > (firstId ?: 0L))

        assertTrue(state.show("已经是第一页了"))
        assertEquals(LuminaToastState.BOUNDARY_DURATION_MS, state.current.value?.durationMs)
        // 冷却期内重复边界提示被抑制
        fakeNow.addAndGet(500L)
        assertFalse(state.show("已经是第一页了"))
        // 超过冷却期后允许再次提示
        fakeNow.addAndGet(LuminaToastState.BOUNDARY_COOLDOWN_MS)
        assertTrue(state.show("已经是第一页了"))

        state.dismiss()
        assertNull(state.current.value)
    }
}
