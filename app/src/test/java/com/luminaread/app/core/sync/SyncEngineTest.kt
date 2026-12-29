package com.luminaread.app.core.sync

import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.reader.PhoneAiDetent
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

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

    @Test
    fun `book fingerprint matcher aligns cross-source noisy titles empty author and isolates comics`() {
        val localNovel = BookEntity(
            bookId = "b_novel_1",
            title = "剑来（精校版）",
            author = "作者：烽火戏诸侯",
            rootDir = "",
            originType = "ONLINE",
            syncKey = "online:local_src_key_1",
            sourceUrl = "https://src-a.example",
            onlineBookUrl = "https://src-a.example/book/1"
        )
        val localComic = BookEntity(
            bookId = "b_comic_1",
            title = "剑来",
            author = "烽火戏诸侯",
            rootDir = "",
            originType = "ONLINE_COMIC",
            syncKey = "online_comic:comic_key_1",
            sourceUrl = "https://comic-a.example",
            onlineBookUrl = "https://comic-a.example/c/1"
        )
        val localUnknownAuthorNovel = BookEntity(
            bookId = "b_novel_2",
            title = "道诡异仙",
            author = "",
            rootDir = "",
            originType = "LOCAL_EPUB",
            syncKey = "local:local_epub_key_2"
        )
        val shelf = listOf(localNovel, localComic, localUnknownAuthorNovel)

        // L2：不同书源（syncKey 不同）且书名带噪音后缀、作者带前缀，仍能精准核对为同一本小说
        val matchedNovel = BookFingerprintMatcher.findBestLocalMatch(
            remoteSyncKey = "online:remote_src_key_other",
            remoteTitle = "《剑来》",
            remoteAuthor = "烽火戏诸侯 著",
            remoteOriginType = "ONLINE",
            localBooks = shelf
        )
        assertEquals("b_novel_1", matchedNovel?.bookId)

        // L2：同书名不同媒体（小说 vs 漫画）必须严格隔离，绝不混并
        val matchedComic = BookFingerprintMatcher.findBestLocalMatch(
            remoteSyncKey = "online_comic:other_comic_src",
            remoteTitle = "剑来（漫画）",
            remoteAuthor = "烽火戏诸侯",
            remoteOriginType = "ONLINE_COMIC",
            localBooks = shelf
        )
        assertEquals("b_comic_1", matchedComic?.bookId)

        // L3：本地空作者 EPUB 与远端带作者在线书跨源匹配
        val matchedEmptyAuthor = BookFingerprintMatcher.findBestLocalMatch(
            remoteSyncKey = "online:remote_daogui",
            remoteTitle = "道诡异仙（无删减）",
            remoteAuthor = "狐尾的笔",
            remoteOriginType = "ONLINE",
            localBooks = shelf
        )
        assertEquals("b_novel_2", matchedEmptyAuthor?.bookId)
    }

    @Test
    fun `book fingerprint computeForBook preserves online comic and local comic prefixes`() {
        val onlineComic = BookEntity(
            bookId = "oc1",
            title = "诡秘之主",
            author = "爱潜水的乌贼",
            rootDir = "",
            originType = "ONLINE_COMIC",
            sourceUrl = "https://comic.example",
            onlineBookUrl = "https://comic.example/1"
        )
        val localComic = BookEntity(
            bookId = "lc1",
            title = "诡秘之主",
            author = "爱潜水的乌贼",
            rootDir = "",
            originType = "LOCAL_COMIC",
            chapterCount = 12
        )
        val onlineNovel = BookEntity(
            bookId = "on1",
            title = "诡秘之主",
            author = "爱潜水的乌贼",
            rootDir = "",
            originType = "ONLINE",
            sourceUrl = "https://novel.example",
            onlineBookUrl = "https://novel.example/1"
        )

        val ocKey = BookFingerprintMatcher.computeForBook(onlineComic)
        val lcKey = BookFingerprintMatcher.computeForBook(localComic)
        val onKey = BookFingerprintMatcher.computeForBook(onlineNovel)

        assertTrue(ocKey.startsWith("online_comic:"))
        assertTrue(lcKey.startsWith("local_comic:"))
        assertTrue(onKey.startsWith("online:"))
        assertFalse(ocKey == onKey)
    }

    @Test
    fun `sync v2 models round trip cover chapterTitle subscriptions and keep v1 json compatible`() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        // 1) 新版字段完整往返
        val v2Book = SyncedBookRecord(
            syncKey = "online:abc123",
            title = "剑来",
            author = "烽火戏诸侯",
            originType = "ONLINE",
            coverUrl = "https://img.example/jianlai.jpg",
            remoteCoverName = "online_abc123.jpg",
            description = "大千世界，无奇不有。",
            currentChapterIndex = 372,
            currentChapterTitle = "第三百七十三章 问剑"
        )
        val v2Sources = SourcesBundle(
            updatedAt = 2000L,
            sources = listOf(
                SyncedSource(
                    bookSourceUrl = "https://src.example",
                    bookSourceName = "示例源",
                    ruleJson = """{"bookSourceUrl":"https://src.example"}"""
                )
            ),
            subscriptions = listOf(
                SyncedSourceSubscription(
                    url = "https://sub.example/sources.json",
                    name = "精选书源订阅",
                    autoSync = true,
                    createdAt = 1500L
                )
            )
        )
        val decodedBook = json.decodeFromString<SyncedBookRecord>(json.encodeToString(v2Book))
        val decodedSources = json.decodeFromString<SourcesBundle>(json.encodeToString(v2Sources))
        assertEquals("https://img.example/jianlai.jpg", decodedBook.coverUrl)
        assertEquals("online_abc123.jpg", decodedBook.remoteCoverName)
        assertEquals("第三百七十三章 问剑", decodedBook.currentChapterTitle)
        assertEquals(1, decodedSources.subscriptions.size)
        assertEquals("精选书源订阅", decodedSources.subscriptions.first().name)

        // 2) 旧版（v3.7.x）不含新字段的 JSON 必须 100% 平滑反序列化
        val legacyBookJson = """{"syncKey":"online:old","title":"活着","currentChapterIndex":5}"""
        val legacyDecoded = json.decodeFromString<SyncedBookRecord>(legacyBookJson)
        assertEquals("活着", legacyDecoded.title)
        assertEquals(5, legacyDecoded.currentChapterIndex)
        assertNull(legacyDecoded.coverUrl)
        assertNull(legacyDecoded.remoteCoverName)
        assertEquals("", legacyDecoded.currentChapterTitle)

        val legacySourcesJson = """{"updatedAt":1000,"sources":[]}"""
        val legacySourcesDecoded = json.decodeFromString<SourcesBundle>(legacySourcesJson)
        assertTrue(legacySourcesDecoded.subscriptions.isEmpty())
    }

    @Test
    fun `reader switch source dialog uses outer uiScope instead of self-canceling inner scope`() {
        val readerFile = File("src/main/java/com/luminaread/app/ui/reader/ReaderScreen.kt")
            .takeIf { it.isFile }
            ?: File("app/src/main/java/com/luminaread/app/ui/reader/ReaderScreen.kt")
        assertTrue("ReaderScreen.kt should exist", readerFile.isFile)
        val content = readerFile.readText()
        val blockStart = content.indexOf("if (showSwitchSourceDialog && switchBook != null)")
        assertTrue("Switch source dialog block should exist", blockStart >= 0)
        val block = content.substring(blockStart, (blockStart + 900).coerceAtMost(content.length))
        assertFalse(
            "Do not create local rememberCoroutineScope inside showSwitchSourceDialog branch",
            block.contains("rememberCoroutineScope()")
        )
        assertTrue(
            "Switch source action must launch on outer uiScope",
            block.contains("uiScope.launch")
        )
        assertNotNull(block)
    }
}
