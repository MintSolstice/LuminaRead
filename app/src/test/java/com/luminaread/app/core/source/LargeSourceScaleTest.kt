package com.luminaread.app.core.source

import com.luminaread.app.core.model.OnlineBookItem
import com.luminaread.app.data.db.BookSourceSummaryRow
import com.luminaread.app.ui.source.buildUniqueLazyKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LargeSourceScaleTest {

    @Test
    fun parse4000Sources_dedupsByUrl_skipsEncrypted_andRunsFast() {
        val sb = StringBuilder(1_200_000)
        sb.append('[')
        var first = true
        fun appendObj(json: String) {
            if (!first) sb.append(',')
            first = false
            sb.append(json)
        }

        // 3,900 unique sources (mixed novel/comic, some with webView:true)
        for (i in 0 until 3900) {
            val isComic = i % 10 == 0
            val webViewAttr = if (i % 25 == 0) ""","webView":true""" else ""
            appendObj(
                """{"bookSourceUrl":"https://src-$i.example.com","bookSourceName":"源$i","bookSourceGroup":"分组${i % 30}","bookSourceType":${if (isComic) 2 else 0},"searchUrl":"https://src-$i.example.com/s?q={{key}}","ruleSearch":{"bookList":"div.item","name":"a@text","bookUrl":"a@href"$webViewAttr}}"""
            )
        }
        // 50 duplicate URLs (should collapse keeping last entry)
        for (i in 0 until 50) {
            appendObj(
                """{"bookSourceUrl":"https://src-$i.example.com","bookSourceName":"更新源$i","bookSourceGroup":"分组${i % 30}","bookSourceType":0,"searchUrl":"https://src-$i.example.com/s2?q={{key}}","ruleSearch":{"bookList":"div.item","name":"a@text","bookUrl":"a@href"}}"""
            )
        }
        // 50 encrypted Yiciyuan sources (should be filtered out)
        for (i in 0 until 50) {
            appendObj(
                """{"bookSourceUrl":"https://enc-$i.example.com","bookSourceName":"加密源$i","bookSourceType":2,"ruleSearch":{"bookList":":_H006_abc","name":"a@text","bookUrl":"a@href"}}"""
            )
        }
        sb.append(']')

        val start = System.currentTimeMillis()
        val report = LegadoSourceParser.parseSourcesDetailed(sb.toString(), skipEncrypted = true)
        val elapsedMs = System.currentTimeMillis() - start

        assertEquals(3900, report.usable.size)
        assertEquals(50, report.skippedEncryptedCount)
        assertEquals("更新源0", report.usable.first { it.bookSourceUrl == "https://src-0.example.com" }.bookSourceName)
        assertTrue("Expected parsing 4,000 sources within 15s, took ${elapsedMs}ms", elapsedMs < 15_000L)
    }

    @Test
    fun buildUniqueLazyKeys_handlesGongzicpDuplicateBookUrlsFromTabletCrash() {
        val books = listOf(
            OnlineBookItem(
                name = "书A",
                author = "甲",
                bookUrl = "https://webapi.gongzicp.com/novel/novelInfo?id=",
                sourceUrl = "https://webapi.gongzicp.com",
                sourceName = "长佩"
            ),
            OnlineBookItem(
                name = "书B",
                author = "乙",
                bookUrl = "https://webapi.gongzicp.com/novel/novelInfo?id=",
                sourceUrl = "https://webapi.gongzicp.com",
                sourceName = "长佩"
            ),
            OnlineBookItem(
                name = "书C",
                author = "丙",
                bookUrl = "https://webapi.gongzicp.com/novel/novelInfo?id=",
                sourceUrl = "https://webapi.gongzicp.com",
                sourceName = "长佩"
            ),
            OnlineBookItem(
                name = "正常书",
                author = "丁",
                bookUrl = "https://ok.example.com/book/123",
                sourceUrl = "https://ok.example.com",
                sourceName = "正常源"
            )
        )

        val keys = buildUniqueLazyKeys(books) { "${it.sourceUrl}::${it.bookUrl}" }

        assertEquals(4, keys.size)
        assertEquals(4, keys.toSet().size)
        assertEquals("https://webapi.gongzicp.com::https://webapi.gongzicp.com/novel/novelInfo?id=", keys[0])
        assertEquals("https://webapi.gongzicp.com::https://webapi.gongzicp.com/novel/novelInfo?id=#2", keys[1])
        assertEquals("https://webapi.gongzicp.com::https://webapi.gongzicp.com/novel/novelInfo?id=#3", keys[2])
        assertEquals("https://ok.example.com::https://ok.example.com/book/123", keys[3])
    }

    @Test
    fun chunkConstantsAndSummaryMapping_stayWithinSqliteLimits() {
        assertTrue(OnlineBookService.SQLITE_IN_CHUNK_SIZE <= 400)
        assertTrue(OnlineBookService.UPSERT_CHUNK_SIZE <= 200)
        assertTrue(OnlineBookService.MAX_SEARCH_SOURCES == 200)

        val urls = (0 until 4050).map { "https://s$it.example.com" }
        val chunks = urls.chunked(OnlineBookService.SQLITE_IN_CHUNK_SIZE)
        assertTrue(chunks.all { it.size <= 400 })
        assertEquals(4050, chunks.sumOf { it.size })

        val webViewRow = BookSourceSummaryRow(
            bookSourceUrl = "https://wv.example.com",
            bookSourceName = "WV源",
            bookSourceGroup = "精选",
            bookSourceType = 0,
            enabled = true,
            enabledExplore = true,
            customOrder = 1,
            weight = 10,
            respondTime = 300L,
            lastUpdateTime = 1234L,
            requiresWebViewFlag = 1
        )
        val normalRow = webViewRow.copy(bookSourceUrl = "https://n.example.com", requiresWebViewFlag = 0)
        assertTrue(webViewRow.toSummary().requiresWebView)
        assertFalse(normalRow.toSummary().requiresWebView)
    }
}
