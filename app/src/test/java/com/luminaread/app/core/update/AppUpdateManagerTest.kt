package com.luminaread.app.core.update

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerTest {

    @Test
    fun `semver comparator accurately compares version tags`() {
        assertTrue(SemverComparator.isNewer("v1.7.1", "1.7.0"))
        assertTrue(SemverComparator.isNewer("v2.0.0", "1.9.9"))
        assertTrue(SemverComparator.isNewer("1.10.0", "1.9.2"))
        assertFalse(SemverComparator.isNewer("v1.7.0", "1.7.0"))
        assertFalse(SemverComparator.isNewer("v1.6.9", "1.7.0"))
        assertFalse(SemverComparator.isNewer("1.7.0-beta1", "1.7.0"))
    }

    @Test
    fun `github release parser extracts apk asset and ignores drafts and prereleases`() {
        val sampleJson = """
            {
              "tag_name": "v1.8.0",
              "draft": false,
              "prerelease": false,
              "published_at": "2026-12-25T10:00:00Z",
              "html_url": "https://github.com/MintSolstice/LuminaRead/releases/tag/v1.8.0",
              "body": "新增更多主题与同步优化",
              "assets": [
                {
                  "name": "LuminaRead-v1.8.0.apk",
                  "size": 64500000,
                  "browser_download_url": "https://github.com/MintSolstice/LuminaRead/releases/download/v1.8.0/LuminaRead-v1.8.0.apk"
                }
              ]
            }
        """.trimIndent()

        val release = AppUpdateManager.parseLatestReleaseJson(sampleJson, "1.7.0")
        assertNotNull(release)
        assertEquals("1.8.0", release!!.versionName)
        assertEquals("LuminaRead-v1.8.0.apk", release.apkFileName)
        assertEquals(64500000L, release.apkSizeBytes)
        assertEquals("2026-12-25", release.publishedAt)

        // 旧版本或相同版本返回 null
        assertNull(AppUpdateManager.parseLatestReleaseJson(sampleJson, "1.8.0"))
        assertNull(AppUpdateManager.parseLatestReleaseJson(sampleJson.replace("\"prerelease\": false", "\"prerelease\": true"), "1.7.0"))
    }

    @Test
    fun `buildCandidateUrls prioritizes four domestic mirrors before direct github`() {
        val raw = "https://github.com/MintSolstice/LuminaRead/releases/download/v1.12.0/LuminaRead-v1.12.0.apk"
        val withMirrors = AppUpdateManager.buildCandidateUrls(raw, useMirrorFallback = true)
        assertEquals(5, withMirrors.size)
        assertTrue(withMirrors[0].startsWith("https://edgeone.gh-proxy.org/"))
        assertTrue(withMirrors[1].startsWith("https://gh-proxy.org/"))
        assertTrue(withMirrors[2].startsWith("https://hk.gh-proxy.org/"))
        assertTrue(withMirrors[3].startsWith("https://gh-proxy.com/"))
        assertEquals(raw, withMirrors[4])

        val directOnly = AppUpdateManager.buildCandidateUrls(raw, useMirrorFallback = false)
        assertEquals(listOf(raw), directOnly)
    }

    @Test
    fun `validateCachedApk accepts exact size and rejects partial file`() {
        val tmp = File.createTempFile("lumina_upd_test_", ".apk")
        try {
            tmp.writeBytes(ByteArray(1024))
            assertEquals(tmp, AppUpdateManager.validateCachedApk(tmp, 1024L))
            assertNull(AppUpdateManager.validateCachedApk(tmp, 2048L))
            assertNull(AppUpdateManager.validateCachedApk(tmp, 0L))
        } finally {
            tmp.delete()
        }
    }
}
