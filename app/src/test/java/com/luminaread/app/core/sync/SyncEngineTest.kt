package com.luminaread.app.core.sync

import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.reader.PhoneAiDetent
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncEngineTest {

    @Test
    fun `book fingerprint normalizes punctuation and casing consistently`() {
        val k1 = BookFingerprintMatcher.computeOnlineFingerprint("《剑来》", "烽火戏诸侯")
        val k2 = BookFingerprintMatcher.computeOnlineFingerprint("剑来", "  烽火戏诸侯 ")
        assertEquals(k1, k2)
        assertTrue(k1.startsWith("online:"))

        val l1 = BookFingerprintMatcher.computeLocalFingerprint("诡秘之主", "爱潜水的乌贼", 123456L)
        val l2 = BookFingerprintMatcher.computeLocalFingerprint("诡秘之主", "爱潜水的乌贼", 123456L)
        assertEquals(l1, l2)
        assertTrue(l1.startsWith("local:"))
    }

    @Test
    fun `synced appearance strips all api keys and cloud secrets`() {
        val secretConfig = ReaderConfig(
            themeId = "quiet_night_blue",
            fontSizeSp = 21f,
            aiProfilesJson = """[{"apiKey":"sk-SECRET-KEY-DO-NOT-SYNC"}]""",
            ttsCustomProfilesJson = """[{"headers":"Bearer TTS-SECRET"}]""",
            webDavPassword = "SUPER_SECRET_PASSWORD",
            baiduAccessToken = "BAIDU_ACCESS_TOKEN_SECRET"
        )
        val appearance = SyncedAppearance.fromConfig(secretConfig, updatedAt = 1000L)
        val serialized = Json.encodeToString(appearance)

        assertFalse(serialized.contains("sk-SECRET-KEY"))
        assertFalse(serialized.contains("TTS-SECRET"))
        assertFalse(serialized.contains("SUPER_SECRET_PASSWORD"))
        assertFalse(serialized.contains("BAIDU_ACCESS_TOKEN_SECRET"))

        val target = ReaderConfig(
            themeId = "frost_white",
            webDavPassword = "KEEP_LOCAL_PASSWORD",
            baiduAccessToken = "KEEP_LOCAL_TOKEN"
        )
        val applied = appearance.applyTo(target)
        assertEquals("quiet_night_blue", applied.themeId)
        assertEquals(21f, applied.fontSizeSp, 0.001f)
        assertEquals("KEEP_LOCAL_PASSWORD", applied.webDavPassword)
        assertEquals("KEEP_LOCAL_TOKEN", applied.baiduAccessToken)
    }

    @Test
    fun `webdav propfind parser reads files and skips collection root`() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:multistatus xmlns:d="DAV:">
              <d:response>
                <d:href>/dav/LuminaRead/</d:href>
                <d:propstat><d:prop>
                  <d:resourcetype><d:collection/></d:resourcetype>
                  <d:displayname>LuminaRead</d:displayname>
                </d:prop></d:propstat>
              </d:response>
              <d:response>
                <d:href>/dav/LuminaRead/manifest.json</d:href>
                <d:propstat><d:prop>
                  <d:resourcetype/>
                  <d:displayname>manifest.json</d:displayname>
                  <d:getcontentlength>512</d:getcontentlength>
                </d:prop></d:propstat>
              </d:response>
              <d:response>
                <d:href>/dav/LuminaRead/books/</d:href>
                <d:propstat><d:prop>
                  <d:resourcetype><d:collection/></d:resourcetype>
                  <d:displayname>books</d:displayname>
                </d:prop></d:propstat>
              </d:response>
            </d:multistatus>
        """.trimIndent()

        val entries = WebDavStorageDriver.parsePropfindResponse(xml, "")
        assertEquals(2, entries.size)
        assertEquals("manifest.json", entries[0].name)
        assertFalse(entries[0].isDir)
        assertEquals(512L, entries[0].sizeBytes)
        assertEquals("books", entries[1].name)
        assertTrue(entries[1].isDir)
    }

    @Test
    fun `local backup zip round trip preserves bundles`() {
        val archive = LocalBackupArchive(
            manifest = SyncManifest(appVersion = "1.7.0", updatedAt = 1234L, deviceName = "Pad"),
            books = BooksProgressBundle(
                updatedAt = 1234L,
                books = listOf(SyncedBookRecord(syncKey = "online:abc", title = "剑来", currentChapterIndex = 42))
            ),
            appearance = SyncedAppearance(updatedAt = 1234L, themeId = "parchment_warm", fontSizeSp = 19.5f)
        )
        val zip = LocalBackupZipCodec.encode(archive)
        val decoded = LocalBackupZipCodec.decode(zip)

        assertEquals("1.7.0", decoded.manifest.appVersion)
        assertEquals(1, decoded.books?.books?.size)
        assertEquals(42, decoded.books?.books?.first()?.currentChapterIndex)
        assertEquals("parchment_warm", decoded.appearance?.themeId)
    }

    @Test
    fun `phone ai detent snaps to 3 detents and minimizes below 22 percent`() {
        assertNull(PhoneAiDetent.resolveTarget(0.18f, 0f, PhoneAiDetent.COMPACT))
        assertEquals(PhoneAiDetent.COMPACT, PhoneAiDetent.resolveTarget(0.32f, 0f, PhoneAiDetent.HALF))
        assertEquals(PhoneAiDetent.HALF, PhoneAiDetent.resolveTarget(0.54f, 0f, PhoneAiDetent.EXPANDED))
        assertEquals(PhoneAiDetent.EXPANDED, PhoneAiDetent.resolveTarget(0.76f, 0f, PhoneAiDetent.HALF))
        // 快速下甩：沉浸 -> 半屏；半屏 -> 气泡
        assertEquals(PhoneAiDetent.HALF, PhoneAiDetent.resolveTarget(0.75f, 1500f, PhoneAiDetent.EXPANDED))
        assertNull(PhoneAiDetent.resolveTarget(0.48f, 1500f, PhoneAiDetent.HALF))
        // 快速上甩：紧凑 -> 半屏 -> 沉浸
        assertEquals(PhoneAiDetent.HALF, PhoneAiDetent.resolveTarget(0.36f, -1500f, PhoneAiDetent.COMPACT))
        assertEquals(PhoneAiDetent.EXPANDED, PhoneAiDetent.resolveTarget(0.50f, -1500f, PhoneAiDetent.HALF))
    }
}
