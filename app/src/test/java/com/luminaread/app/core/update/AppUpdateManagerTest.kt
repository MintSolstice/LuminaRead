package com.luminaread.app.core.update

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
}
