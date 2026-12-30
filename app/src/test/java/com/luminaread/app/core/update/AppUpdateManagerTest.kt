package com.luminaread.app.core.update

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class AppUpdateManagerTest {

    @Test
    fun `semver comparator handles v prefix and multi-segment versions`() {
        assertTrue(SemverComparator.isNewer("v1.8.0", "1.7.0"))
        assertTrue(SemverComparator.isNewer("1.10.0", "1.9.9"))
        assertTrue(SemverComparator.isNewer("v2.0.0-beta.1", "1.9.9"))
        assertTrue(SemverComparator.isNewer("v3.5.0", "3.4.1"))
        assertFalse(SemverComparator.isNewer("v1.7.0", "1.7.0"))
        assertFalse(SemverComparator.isNewer("1.6.9", "1.7.0"))
    }

    @Test
    fun `parseLatestReleaseJson extracts apk asset and ignores older or prerelease`() {
        val sampleJson = """
            {
              "tag_name": "v1.8.0",
              "draft": false,
              "prerelease": false,
              "html_url": "https://github.com/MintSolstice/LuminaRead/releases/tag/v1.8.0",
              "published_at": "2026-04-06T10:00:00Z",
              "body": "新增云同步与自动更新",
              "assets": [
                {
                  "name": "LuminaRead-v1.8.0.apk",
                  "size": 18234567,
                  "browser_download_url": "https://github.com/MintSolstice/LuminaRead/releases/download/v1.8.0/LuminaRead-v1.8.0.apk"
                }
              ]
            }
        """.trimIndent()

        val release = AppUpdateManager.parseLatestReleaseJson(sampleJson, "1.7.0")
        assertNotNull(release)
        assertEquals("1.8.0", release!!.versionName)
        assertEquals("LuminaRead-v1.8.0.apk", release.apkFileName)
        assertEquals(18234567L, release.apkSizeBytes)
        assertEquals("2026-04-06", release.publishedAt)

        // 旧版本或相同版本返回 null
        assertNull(AppUpdateManager.parseLatestReleaseJson(sampleJson, "1.8.0"))
        assertNull(AppUpdateManager.parseLatestReleaseJson(sampleJson.replace("\"prerelease\": false", "\"prerelease\": true"), "1.7.0"))
    }

    @Test
    fun `parseManifestResult parses lightweight latest-release json with sha256`() {
        val manifest = """
            {
              "versionName": "3.5.0",
              "tagName": "v3.5.0",
              "publishedAt": "2026-12-28",
              "apkFileName": "LuminaRead-v3.5.0.apk",
              "apkSizeBytes": 119537664,
              "apkSha256": "ABCDEF0123456789",
              "apkDownloadUrl": "https://github.com/MintSolstice/LuminaRead/releases/download/v3.5.0/LuminaRead-v3.5.0.apk",
              "htmlUrl": "https://github.com/MintSolstice/LuminaRead/releases/tag/v3.5.0",
              "releaseNotes": "纯0成本国内免梯更新与平板触控笔适配"
            }
        """.trimIndent()

        val newer = AppUpdateManager.parseManifestResult(manifest, "3.4.1")
        assertTrue(newer is AppUpdateManager.ManifestParseOutcome.Newer)
        val rel = (newer as AppUpdateManager.ManifestParseOutcome.Newer).release
        assertEquals("3.5.0", rel.versionName)
        assertEquals("v3.5.0", rel.tagName)
        assertEquals(119537664L, rel.apkSizeBytes)
        assertEquals("ABCDEF0123456789", rel.apkSha256)

        val upToDate = AppUpdateManager.parseManifestResult(manifest, "3.5.0")
        assertTrue(upToDate is AppUpdateManager.ManifestParseOutcome.UpToDate)
    }

    @Test
    fun `buildCandidateUrls prioritizes five healthy domestic mirrors before direct github`() {
        val raw = "https://github.com/MintSolstice/LuminaRead/releases/download/v3.9.1/LuminaRead-v3.9.1.apk"
        val withMirrors = AppUpdateManager.buildCandidateUrls(raw, useMirrorFallback = true)
        assertEquals(6, withMirrors.size)
        assertTrue(withMirrors[0].startsWith("https://edgeone.gh-proxy.org/"))
        assertTrue(withMirrors[1].startsWith("https://gh-proxy.org/"))
        assertTrue(withMirrors[2].startsWith("https://gh-proxy.com/"))
        assertTrue(withMirrors[3].startsWith("https://ghproxy.net/"))
        assertTrue(withMirrors[4].startsWith("https://hk.gh-proxy.org/"))
        assertEquals(raw, withMirrors[5])

        val directOnly = AppUpdateManager.buildCandidateUrls(raw, useMirrorFallback = false)
        assertEquals(listOf(raw), directOnly)

        val manifestUrls = AppUpdateManager.buildManifestCandidateUrls("MintSolstice/LuminaRead", true)
        assertEquals(9, manifestUrls.size)
        assertTrue(manifestUrls[0].startsWith("https://gh-proxy.com/https://raw.githubusercontent.com/"))
        assertTrue(manifestUrls[1].startsWith("https://gh-proxy.org/https://raw.githubusercontent.com/"))
        assertTrue(manifestUrls[2].startsWith("https://edgeone.gh-proxy.org/https://raw.githubusercontent.com/"))
        assertTrue(manifestUrls.any { it.startsWith("https://gcore.jsdelivr.net/") })
        assertTrue(manifestUrls.any { it.startsWith("https://cdn.jsdmirror.com/") })
        assertTrue(manifestUrls.any { it.startsWith("https://fastly.jsdelivr.net/") })
        assertEquals("https://raw.githubusercontent.com/MintSolstice/LuminaRead/main/latest-release.json", manifestUrls.last())
    }

    @Test
    fun `streaming race returns immediately when one fast mirror finds newer release even while other routes hang`() = runBlocking {
        val sampleRelease = AppReleaseInfo(
            versionName = "3.9.1",
            tagName = "v3.9.1",
            releaseNotes = "fix",
            htmlUrl = "https://github.com/MintSolstice/LuminaRead/releases/tag/v3.9.1",
            apkDownloadUrl = "https://github.com/MintSolstice/LuminaRead/releases/download/v3.9.1/LuminaRead-v3.9.1.apk",
            apkFileName = "LuminaRead-v3.9.1.apk",
            apkSizeBytes = 54_800_000L,
            publishedAt = "2026-12-30",
            apkSha256 = "ABCDEF0123456789"
        )
        val started = System.currentTimeMillis()
        val result = AppUpdateManager.raceCheckRoutesStreaming(
            primaryRoutes = listOf("hung-1", "hung-2", "fast-winner", "error-route"),
            fallbackRoutes = listOf("direct-hung"),
            overallTimeoutMs = 5_000L,
            upToDateGraceMs = 500L,
            shaEnrichGraceMs = 150L,
            fallbackTriggerDelayMs = 1_500L
        ) { route ->
            when (route) {
                "fast-winner" -> {
                    delay(40L)
                    AppUpdateManager.InternalCheckCandidate.Found(sampleRelease)
                }
                "error-route" -> AppUpdateManager.InternalCheckCandidate.Failed("HTTP 403")
                else -> {
                    delay(30_000L) // 模拟被墙或卡死线路
                    AppUpdateManager.InternalCheckCandidate.Failed("超时")
                }
            }
        }
        val elapsedMs = System.currentTimeMillis() - started
        assertTrue("快线路胜出不应被卡死线路拖慢，实际耗时=${elapsedMs}ms", elapsedMs < 800L)
        assertTrue(result is AppUpdateManager.InternalCheckCandidate.Found)
        assertEquals("3.9.1", (result as AppUpdateManager.InternalCheckCandidate.Found).release.versionName)
    }

    @Test
    fun `streaming race keeps UpToDate instead of timing out when stale CDN finishes before hung routes and still lets fresh mirror win`() = runBlocking {
        val freshRelease = AppReleaseInfo(
            versionName = "3.9.1",
            tagName = "v3.9.1",
            releaseNotes = "fix",
            htmlUrl = "https://example.com",
            apkDownloadUrl = "https://example.com/app.apk",
            apkFileName = "LuminaRead-v3.9.1.apk",
            apkSizeBytes = 54_800_000L,
            publishedAt = "2026-12-30",
            apkSha256 = "1234567890ABCDEF"
        )
        // 场景 A：旧 CDN 先返回 UpToDate，稍慢的新鲜镜像在宽限窗内返回新版 -> 必须采纳新版
        val upgraded = AppUpdateManager.raceCheckRoutesStreaming(
            primaryRoutes = listOf("stale-cdn", "fresh-mirror", "hung-route"),
            overallTimeoutMs = 4_000L,
            upToDateGraceMs = 400L
        ) { route ->
            when (route) {
                "stale-cdn" -> {
                    delay(20L)
                    AppUpdateManager.InternalCheckCandidate.UpToDate
                }
                "fresh-mirror" -> {
                    delay(120L)
                    AppUpdateManager.InternalCheckCandidate.Found(freshRelease)
                }
                else -> {
                    delay(30_000L)
                    AppUpdateManager.InternalCheckCandidate.Failed("超时")
                }
            }
        }
        assertTrue(upgraded is AppUpdateManager.InternalCheckCandidate.Found)

        // 场景 B：已是最新版且其余线路卡死 -> 宽限窗结束后干净返回 UpToDate，绝不报「接口线路超时」
        val upToDate = AppUpdateManager.raceCheckRoutesStreaming(
            primaryRoutes = listOf("fast-uptodate", "hung-route"),
            overallTimeoutMs = 4_000L,
            upToDateGraceMs = 150L
        ) { route ->
            when (route) {
                "fast-uptodate" -> {
                    delay(20L)
                    AppUpdateManager.InternalCheckCandidate.UpToDate
                }
                else -> {
                    delay(30_000L)
                    AppUpdateManager.InternalCheckCandidate.Failed("超时")
                }
            }
        }
        assertTrue(upToDate is AppUpdateManager.InternalCheckCandidate.UpToDate)

        // 场景 C：所有国内镜像全部快失败时，立即唤醒直连兜底梯队成功返回
        val fallbackCalls = AtomicInteger(0)
        val rescued = AppUpdateManager.raceCheckRoutesStreaming(
            primaryRoutes = listOf("bad-1", "bad-2"),
            fallbackRoutes = listOf("direct-ok"),
            overallTimeoutMs = 3_000L,
            fallbackTriggerDelayMs = 2_000L
        ) { route ->
            when (route) {
                "direct-ok" -> {
                    fallbackCalls.incrementAndGet()
                    delay(30L)
                    AppUpdateManager.InternalCheckCandidate.Found(freshRelease)
                }
                else -> AppUpdateManager.InternalCheckCandidate.Failed("HTTP 502")
            }
        }
        assertEquals(1, fallbackCalls.get())
        assertTrue(rescued is AppUpdateManager.InternalCheckCandidate.Found)
    }

    @Test
    fun `content range header parser and apk integrity checks protect resume and prevent corrupt installs`() {
        assertEquals(1048576L, AppUpdateManager.parseContentRangeStart("bytes 1048576-2097151/10485760"))
        assertEquals(10485760L, AppUpdateManager.parseContentRangeTotal("bytes 1048576-2097151/10485760"))
        assertNull(AppUpdateManager.parseContentRangeStart("invalid"))

        val tmp = File.createTempFile("lumina_upd_integrity_", ".apk")
        try {
            // 合法 ZIP/APK 魔数 + 精确字节数 + SHA-256 校验
            val bytes = ByteArray(1024) { idx ->
                when (idx) {
                    0 -> 0x50
                    1 -> 0x4B
                    2 -> 0x03
                    3 -> 0x04
                    else -> (idx % 127).toByte()
                }
            }
            tmp.writeBytes(bytes)
            val sha = AppUpdateManager.computeFileSha256(tmp)
            assertEquals(tmp, AppUpdateManager.validateCachedApk(tmp, 1024L))
            assertEquals(tmp, AppUpdateManager.validateApkIntegrity(tmp, 1024L, sha, requireZipHeader = true))
            assertNull(AppUpdateManager.validateApkIntegrity(tmp, 1024L, "deadbeef", requireZipHeader = true))
            assertNull(AppUpdateManager.validateCachedApk(tmp, 2048L))
            assertNull(AppUpdateManager.validateCachedApk(tmp, 0L))

            // 非 ZIP 头（例如镜像误返回 HTML）被严格拒收
            tmp.writeText("<html>502 Bad Gateway</html>")
            assertFalse(AppUpdateManager.hasZipMagicHeader(tmp))
            assertNull(AppUpdateManager.validateApkIntegrity(tmp, tmp.length(), "", requireZipHeader = true))
        } finally {
            tmp.delete()
        }
    }
}
