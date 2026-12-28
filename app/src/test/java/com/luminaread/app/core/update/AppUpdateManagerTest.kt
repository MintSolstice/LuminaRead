package com.luminaread.app.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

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
    fun `buildCandidateUrls prioritizes five multi-family domestic mirrors before direct github`() {
        val raw = "https://github.com/MintSolstice/LuminaRead/releases/download/v3.5.0/LuminaRead-v3.5.0.apk"
        val withMirrors = AppUpdateManager.buildCandidateUrls(raw, useMirrorFallback = true)
        assertEquals(6, withMirrors.size)
        assertTrue(withMirrors[0].startsWith("https://edgeone.gh-proxy.org/"))
        assertTrue(withMirrors[1].startsWith("https://gh.nxnow.top/"))
        assertTrue(withMirrors[2].startsWith("https://ghproxy.net/"))
        assertTrue(withMirrors[3].startsWith("https://gh-proxy.com/"))
        assertTrue(withMirrors[4].startsWith("https://hk.gh-proxy.org/"))
        assertEquals(raw, withMirrors[5])

        val directOnly = AppUpdateManager.buildCandidateUrls(raw, useMirrorFallback = false)
        assertEquals(listOf(raw), directOnly)

        val manifestUrls = AppUpdateManager.buildManifestCandidateUrls("MintSolstice/LuminaRead", true)
        assertEquals(6, manifestUrls.size)
        assertTrue(manifestUrls[0].startsWith("https://gh-proxy.com/https://raw.githubusercontent.com/"))
        assertTrue(manifestUrls[1].startsWith("https://edgeone.gh-proxy.org/https://raw.githubusercontent.com/"))
        assertTrue(manifestUrls[2].startsWith("https://gcore.jsdelivr.net/"))
        assertTrue(manifestUrls[3].startsWith("https://cdn.jsdmirror.com/"))
        assertTrue(manifestUrls[4].startsWith("https://fastly.jsdelivr.net/"))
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
