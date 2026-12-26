package com.luminaread.app.core.source

import com.luminaread.app.core.model.OnlineBookItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceMatchQualityPolicyTest {

    private fun verified(
        name: String,
        url: String,
        chapters: Int,
        tocIncomplete: Boolean = false,
        elapsedMs: Long = 1200L,
        score: Int = 95
    ): VerifiedSourceCandidate {
        return VerifiedSourceCandidate(
            item = OnlineBookItem(
                name = "这个游戏不对劲，我挖矿成神！",
                author = "道不易",
                bookUrl = "$url/book/1",
                sourceUrl = url,
                sourceName = name
            ),
            matchReason = "书名+作者匹配",
            matchScore = score,
            status = VerifiedSourceStatus.VERIFIED,
            chapterCount = chapters,
            tocIncomplete = tocIncomplete,
            elapsedMs = elapsedMs,
            previewSample = "首章实测 1500 字可正常阅读"
        )
    }

    @Test
    fun longNovel_dropsTruncated50ChapterStubsAndKeepsCompleteSources() {
        val raw = listOf(
            verified("梦芳小说", "https://s1.test", chapters = 1198, elapsedMs = 1601L),
            verified("文桑小说", "https://s2.test", chapters = 1198, elapsedMs = 1981L),
            verified("天天书吧2", "https://s3.test", chapters = 50, tocIncomplete = false, elapsedMs = 955L),
            verified("抖音小说", "https://s4.test", chapters = 25, tocIncomplete = false, elapsedMs = 800L),
            verified("全本小说", "https://s5.test", chapters = 50, tocIncomplete = false, elapsedMs = 2195L)
        )

        val result = SourceMatchQualityPolicy.reconcileCandidates(raw, mediaType = 0, isComplete = false)
        val verifiedNames = result.orderedCandidates
            .filter { it.status == VerifiedSourceStatus.VERIFIED }
            .map { it.item.sourceName }
        val filtered = result.orderedCandidates.filter { it.status == VerifiedSourceStatus.FAILED }

        assertEquals(listOf("梦芳小说", "文桑小说"), verifiedNames)
        assertEquals(2, result.visibleVerifiedCount)
        assertEquals(2, result.qualifiedQuotaCount)
        assertEquals(3, filtered.size)
        assertTrue(filtered.all { it.failReason?.contains("章节残缺") == true })
    }

    @Test
    fun shortNovel_neverDropsLegitimate40ChapterSources() {
        val raw = listOf(
            verified("精品书站A", "https://a.test", chapters = 42, tocIncomplete = false),
            verified("精品书站B", "https://b.test", chapters = 38, tocIncomplete = false),
            verified("精品书站C", "https://c.test", chapters = 40, tocIncomplete = false)
        )

        val result = SourceMatchQualityPolicy.reconcileCandidates(raw, mediaType = 0, isComplete = false)
        assertEquals(3, result.visibleVerifiedCount)
        assertEquals(3, result.qualifiedQuotaCount)
        assertTrue(result.orderedCandidates.none { it.status == VerifiedSourceStatus.FAILED })
    }

    @Test
    fun paginatedSource_isNotDroppedButDeferredBehindCompleteSourcesAndExcludedFromQuota() {
        val raw = listOf(
            verified("分页大站", "https://page.test", chapters = 50, tocIncomplete = true, elapsedMs = 600L),
            verified("完整千章源", "https://full.test", chapters = 1198, tocIncomplete = false, elapsedMs = 1800L),
            verified("真残缺源", "https://stub.test", chapters = 50, tocIncomplete = false, elapsedMs = 500L)
        )

        val result = SourceMatchQualityPolicy.reconcileCandidates(raw, mediaType = 0, isComplete = false)
        val visibleVerified = result.orderedCandidates.filter { it.status == VerifiedSourceStatus.VERIFIED }

        assertEquals(listOf("完整千章源", "分页大站"), visibleVerified.map { it.item.sourceName })
        assertEquals(2, result.visibleVerifiedCount)
        // 分页未展开源不占据千章完整源早停名额，促使引擎继续找完整源
        assertEquals(1, result.qualifiedQuotaCount)
        assertFalse(SourceMatchQualityPolicy.isTruncatedStubSource(50, tocIncomplete = true, referenceMaxChapters = 1198, mediaType = 0))
    }

    @Test
    fun duplicateNamedMirrorSources_collapseToBestSingleEntry() {
        val raw = listOf(
            verified("书海阁子", "https://m1.test", chapters = 50, elapsedMs = 1858L),
            verified("书海阁子 ", "https://m2.test", chapters = 50, elapsedMs = 1646L),
            verified(" 书海阁子", "https://m3.test", chapters = 50, elapsedMs = 1856L)
        )

        val result = SourceMatchQualityPolicy.reconcileCandidates(raw, mediaType = 0, isComplete = false)
        val visibleVerified = result.orderedCandidates.filter { it.status == VerifiedSourceStatus.VERIFIED }

        assertEquals(1, visibleVerified.size)
        assertEquals("https://m2.test", visibleVerified.first().item.sourceUrl)
        assertEquals(1, result.qualifiedQuotaCount)
    }

    @Test
    fun dynamicBackfill_revokesEarlierStubQuotaOnceCompleteSourceArrives() {
        val early = mutableListOf(
            verified("残缺A", "https://a.test", chapters = 50),
            verified("残缺B", "https://b.test", chapters = 50),
            verified("残缺C", "https://c.test", chapters = 50)
        )
        val snap1 = SourceMatchQualityPolicy.reconcileCandidates(early, mediaType = 0, isComplete = false)
        assertEquals(3, snap1.qualifiedQuotaCount)

        // 随后扫到 1198 章完整源，之前 3 个 50 章残缺源立刻动态降级并释放配额继续深挖
        early.add(verified("千章金源", "https://gold.test", chapters = 1198))
        val snap2 = SourceMatchQualityPolicy.reconcileCandidates(early, mediaType = 0, isComplete = false)
        assertEquals(1, snap2.visibleVerifiedCount)
        assertEquals(1, snap2.qualifiedQuotaCount)
        assertEquals(3, snap2.orderedCandidates.count { it.status == VerifiedSourceStatus.FAILED })
    }
}
