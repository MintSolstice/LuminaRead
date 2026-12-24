package com.luminaread.app.core.source

import android.graphics.Color
import com.luminaread.app.core.reader.PageTurnRenderer
import com.luminaread.app.data.prefs.PaperTextureType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V220CoverAndCurlPaperTest {

    @Test
    fun coverUrlResolver_rewritesFanqie403AndSignedUrlsToStableOrigin() {
        val bytecdn403 = "https://p6-tt.bytecdn.cn/novel-pic/p2o9e7324ddb1c339ae546f3f75fb7afea5~tplv-shrink:640:0.image"
        val resolved1 = CoverUrlResolver.resolve(bytecdn403)
        assertNotNull(resolved1)
        assertEquals(
            "https://p6-novel.byteimg.com/origin/novel-pic/p2o9e7324ddb1c339ae546f3f75fb7afea5",
            resolved1!!.url
        )
        assertEquals("https://fanqienovel.com/", resolved1.referer)

        val signedUrl = "https://p3-reading-sign.fqnovelpic.com/novel-pic/4900f950c7af7f82fdc14cf528e0e288~tplv-snk2bdmkp8-superreso-double-rz:1200:0.image?lk3s=ae45642e&x-expires=1803283626&x-signature=abc"
        val resolved2 = CoverUrlResolver.resolve(signedUrl, fallbackReferer = "https://wild-source.example/")
        assertNotNull(resolved2)
        assertEquals(
            "https://p6-novel.byteimg.com/origin/novel-pic/4900f950c7af7f82fdc14cf528e0e288",
            resolved2!!.url
        )
        // 大厂 CDN 不应被野源 Referer 污染
        assertEquals("https://fanqienovel.com/", resolved2.referer)
    }

    @Test
    fun coverUrlResolver_parsesLegadoHeadersAndProtocolRelativeUrls() {
        val legadoUrl = """https://img.example.com/c/123.jpg,{"headers":{"Referer":"https://source.example.com/","User-Agent":"CustomUA/1.0"}}"""
        val resolved = CoverUrlResolver.resolve(legadoUrl)
        assertNotNull(resolved)
        assertEquals("https://img.example.com/c/123.jpg", resolved!!.url)
        assertEquals("https://source.example.com/", resolved.referer)
        assertEquals("CustomUA/1.0", resolved.userAgent)

        val protoRel = "//bookcover.yuewen.com/qdbimg/349573/123456/180"
        val resolved2 = CoverUrlResolver.resolve(protoRel)
        assertNotNull(resolved2)
        assertEquals("https://bookcover.yuewen.com/qdbimg/349573/123456/180", resolved2!!.url)
        assertEquals("https://www.qidian.com/", resolved2.referer)

        assertNull(CoverUrlResolver.resolve("/storage/emulated/0/book/cover.jpg"))
    }

    @Test
    fun coverUrlResolver_mapsOfficialCdnsCorrectly() {
        assertEquals("https://manga.bilibili.com/", CoverUrlResolver.inferOfficialReferer("https://i0.hdslb.com/bfs/manga/test.jpg"))
        assertEquals("https://www.kuaikanmanhua.com/", CoverUrlResolver.inferOfficialReferer("https://f2.kkmh.com/image/test.webp"))
        assertEquals("https://www.dongmanmanhua.cn/", CoverUrlResolver.inferOfficialReferer("https://swebtoon-phinf.pstatic.net/test.jpg"))
        assertEquals("https://www.jjwxc.net/", CoverUrlResolver.inferOfficialReferer("https://s9-static.jjwxc.net/novelimage.php?novelid=123"))
        assertEquals("https://ac.qq.com/", CoverUrlResolver.inferOfficialReferer("https://manhua.acimg.cn/test.jpg") ?: CoverUrlResolver.inferOfficialReferer("https://manhua.qpic.cn/vertical/0/test.jpg"))
    }

    @Test
    fun curlBackMaterial_followsPaperTextureAndIsAlwaysOpaque() {
        assertTrue(PageTurnRenderer.shouldDrawCurlBackBleedThrough(PaperTextureType.NEWSPRINT))
        assertFalse(PageTurnRenderer.shouldDrawCurlBackBleedThrough(PaperTextureType.NONE))
        assertFalse(PageTurnRenderer.shouldDrawCurlBackBleedThrough(PaperTextureType.RICE_PAPER))
        assertFalse(PageTurnRenderer.shouldDrawCurlBackBleedThrough(PaperTextureType.COTTON))
        assertFalse(PageTurnRenderer.shouldDrawCurlBackBleedThrough(PaperTextureType.LINEN))

        val lightBack = PageTurnRenderer.resolveRealPaperBackColor(0xFFFAF9F6.toInt(), isDark = false)
        assertEquals(255, (lightBack ushr 24) and 0xFF)
        assertTrue(((lightBack ushr 16) and 0xFF) in 230..248)

        val darkBack = PageTurnRenderer.resolveRealPaperBackColor(0xFF000000.toInt(), isDark = true)
        assertEquals(255, (darkBack ushr 24) and 0xFF)
        assertTrue(((darkBack ushr 16) and 0xFF) >= 14)
    }
}
