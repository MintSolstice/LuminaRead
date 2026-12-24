package com.luminaread.app.core.epub

import com.luminaread.app.core.model.BlockAlign
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.core.model.ChapterBlock
import com.luminaread.app.core.model.OnlineBookItem
import com.luminaread.app.core.model.OnlineChapterItem
import com.luminaread.app.core.model.SpanType
import com.luminaread.app.core.model.TocItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class EpubParserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun packageAndRoundTripEpub3WithStoredMimetypeAndCover() {
        val workDir = tempFolder.newFolder("epub_roundtrip")
        val outputFile = File(workDir, "sample.epub")
        val extractDir = File(workDir, "unpacked")

        val fakePngCover = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01
        )

        val onlineBook = OnlineBookItem(
            sourceUrl = "https://example.com",
            sourceName = "测试书源",
            bookUrl = "https://example.com/book/1",
            name = "拾页漫游指南",
            author = "林清墨",
            intro = "这是一本用于验证 EPUB 3.0 往返一致性的测试书籍。"
        )
        val chapters = listOf(
            OnlineChapterItem(0, "第一章 初见纸墨", "https://example.com/c1") to
                "清晨的阳光透过窗棂洒在桌面。\n他轻轻翻开第一页，墨香伴随微风而来。",
            OnlineChapterItem(1, "第二章 夜读灯火", "https://example.com/c2") to
                "夜色渐深，窗外细雨绵绵。\n一盏暖灯，一本好书，足以安放整晚时光。"
        )

        val result = EpubPackager.packageToFile(
            book = onlineBook,
            chapters = chapters,
            coverBytes = fakePngCover,
            outputFile = outputFile,
            extractDir = extractDir
        )
        assertTrue("EPUB 打包应成功: ${result.exceptionOrNull()}", result.isSuccess)
        val parsed = result.getOrThrow()

        // 1. 验证 ZIP 首条目必须是 STORED 无压缩的 mimetype
        ZipFile(outputFile).use { zip ->
            val entries = zip.entries().toList()
            assertTrue(entries.isNotEmpty())
            val first = entries.first()
            assertEquals("mimetype", first.name)
            assertEquals(ZipEntry.STORED, first.method)
            val mimeText = zip.getInputStream(first).readBytes().toString(Charsets.US_ASCII)
            assertEquals("application/epub+zip", mimeText)
        }

        // 2. 验证元数据与封面
        assertEquals("拾页漫游指南", parsed.title)
        assertEquals("林清墨", parsed.author)
        assertEquals(BookOriginType.LOCAL_EPUB, parsed.originType)
        assertNotNull("应成功解析封面路径", parsed.coverPath)
        assertTrue(File(parsed.coverPath!!).exists())

        // 3. 验证目录与章节往返
        assertEquals(2, parsed.spine.size)
        assertEquals(2, parsed.toc.size)
        assertEquals("第一章 初见纸墨", parsed.toc[0].title)
        assertEquals("第二章 夜读灯火", parsed.toc[1].title)

        val ch0 = EpubParser.parseChapterFile(parsed.spine[0], extractDir).getOrThrow()
        assertEquals("第一章 初见纸墨", ch0.title)
        assertTrue(ch0.plainText.contains("墨香伴随微风而来"))

        val ch1 = EpubParser.parseChapterFile(parsed.spine[1], extractDir).getOrThrow()
        assertEquals("第二章 夜读灯火", ch1.title)
        assertTrue(ch1.plainText.contains("足以安放整晚时光"))
    }

    @Test
    fun parseXhtmlExtractsRichSpansBlocksAndImages() {
        val bookDir = tempFolder.newFolder("xhtml_test")
        val imgDir = File(bookDir, "images").apply { mkdirs() }
        val imgFile = File(imgDir, "scene.png").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }

        val html = """
            <html>
              <body>
                <h1>卷一 · 归途</h1>
                <p>这是<strong>加粗</strong>与<em>斜体</em>以及<u>下划线</u>文本<a epub:type="noteref" href="#fn1">[1]</a>。</p>
                <blockquote>山高水长，终有重逢。</blockquote>
                <hr/>
                <figure>
                  <img src="images/scene.png" alt="风景"/>
                  <figcaption>江南烟雨</figcaption>
                </figure>
                <aside epub:type="footnote" id="fn1">[1] 出自某古籍注疏。</aside>
              </body>
            </html>
        """.trimIndent()

        val chapter = EpubParser.parseXhtmlToChapter(
            html = html,
            chapterIndex = 0,
            fallbackTitle = "第1章",
            xhtmlDir = bookDir,
            bookRootDir = bookDir
        )

        assertEquals("卷一 · 归途", chapter.title)
        assertTrue(chapter.blocks.any { it is ChapterBlock.Heading })
        val para = chapter.blocks.filterIsInstance<ChapterBlock.Paragraph>().first()
        assertTrue(para.spans.any { it.type == SpanType.BOLD })
        assertTrue(para.spans.any { it.type == SpanType.ITALIC })
        assertTrue(para.spans.any { it.type == SpanType.UNDERLINE })
        assertTrue(para.spans.any { it.type == SpanType.FOOTNOTE_REF })
        assertTrue(chapter.blocks.any { it is ChapterBlock.BlockQuote })
        assertTrue(chapter.blocks.any { it is ChapterBlock.Divider })
        val img = chapter.blocks.filterIsInstance<ChapterBlock.ImageBlock>().first()
        assertEquals(imgFile.absolutePath, img.resolvedPath)
        assertEquals("江南烟雨", img.caption)
        assertTrue(chapter.blocks.any { it is ChapterBlock.FootnoteBlock && it.id == "fn1" })
    }

    @Test
    fun txtParserDetectsCharsetsAndSplitsChapters() {
        val sample = """
            楔子
            天地玄黄，宇宙洪荒。

            第一章 风起青萍之末
            风吹过山谷，带起一阵落叶。

            Chapter 2 Journey Begins
            The night was calm and clear.

            番外 拾遗
            一段往事随风散去。
        """.trimIndent()

        // GB18030 探测与解码
        val gb18030 = Charset.forName("GB18030")
        val gbBytes = sample.toByteArray(gb18030)
        val (decodedGb, detectedGb) = TxtParser.decodeBytes(gbBytes)
        assertEquals(gb18030.name(), detectedGb.name())
        assertTrue(decodedGb.contains("风起青萍之末"))

        // UTF-8 BOM 探测
        val utf8BomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + sample.toByteArray(Charsets.UTF_8)
        val (_, detectedUtf8) = TxtParser.decodeBytes(utf8BomBytes)
        assertEquals(Charsets.UTF_8, detectedUtf8)

        // 中文章节切分
        val slices = TxtParser.splitChapters(sample)
        assertEquals(4, slices.size)
        assertEquals("楔子", slices[0].title)
        assertEquals("第一章 风起青萍之末", slices[1].title)
        assertEquals("Chapter 2 Journey Begins", slices[2].title)
        assertEquals("番外 拾遗", slices[3].title)

        // 无标题长文本兜底切分
        val longText = "这是一段没有章节标题的连续长文本。" .repeat(1200)
        val fallbackSlices = TxtParser.splitChapters(longText, fallbackChunkSize = 8000)
        assertTrue("长文本应被兜底切分成多章，实际=${fallbackSlices.size}", fallbackSlices.size >= 3)
    }

    @Test
    fun parseEpubWithNamespacedOpfTags() {
        val workDir = tempFolder.newFolder("epub_ns")
        val epubFile = File(workDir, "namespaced.epub")
        val extractDir = File(workDir, "unpacked")

        val containerXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <c:container version="1.0" xmlns:c="urn:oasis:names:tc:opendocument:xmlns:container">
              <c:rootfiles>
                <c:rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
              </c:rootfiles>
            </c:container>
        """.trimIndent()

        val opfXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <opf:package xmlns:opf="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="uid">
              <opf:metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:identifier id="uid">urn:uuid:1234</dc:identifier>
                <dc:title>命名空间测试书</dc:title>
                <dc:creator>古墨</dc:creator>
                <dc:language>zh</dc:language>
              </opf:metadata>
              <opf:manifest>
                <opf:item id="ch1" href="text/ch1.xhtml" media-type="application/xhtml+xml"/>
              </opf:manifest>
              <opf:spine>
                <opf:itemref idref="ch1"/>
              </opf:spine>
            </opf:package>
        """.trimIndent()

        val ch1Xhtml = """
            <html xmlns="http://www.w3.org/1999/xhtml">
              <head><title>第一回 命名空间</title></head>
              <body><h1>第一回 命名空间</h1><p>正文顺利读取！</p></body>
            </html>
        """.trimIndent()

        writeZip(
            epubFile,
            mapOf(
                "mimetype" to "application/epub+zip".toByteArray(Charsets.US_ASCII),
                "META-INF/container.xml" to containerXml.toByteArray(Charsets.UTF_8),
                "OEBPS/content.opf" to opfXml.toByteArray(Charsets.UTF_8),
                "OEBPS/text/ch1.xhtml" to ch1Xhtml.toByteArray(Charsets.UTF_8)
            )
        )

        val parsed = EpubParser.extractAndParseEpub(epubFile, extractDir, "ns_book").getOrThrow()
        assertEquals("命名空间测试书", parsed.title)
        assertEquals("古墨", parsed.author)
        assertEquals(1, parsed.spine.size)
        val ch = EpubParser.parseChapterFile(parsed.spine[0], extractDir).getOrThrow()
        assertTrue(ch.plainText.contains("正文顺利读取"))
    }

    @Test
    fun resolvePathsContainingPlusAndSpaces() {
        assertEquals("text/chapter 1+2.xhtml", EpubParser.decodePath("text/chapter%201+2.xhtml"))
        assertEquals("images/a+b c.png", EpubParser.decodePath("images/a%2Bb%20c.png"))

        val workDir = tempFolder.newFolder("epub_plus")
        val epubFile = File(workDir, "plus.epub")
        val extractDir = File(workDir, "unpacked")

        val opfXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="2.0" unique-identifier="uid">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:title>特殊路径测试</dc:title>
              </metadata>
              <manifest>
                <item id="ch1" href="text/ch%201+bonus.xhtml" media-type="application/xhtml+xml"/>
                <item id="img1" href="images/fig%20a+b.png" media-type="image/png"/>
              </manifest>
              <spine><itemref idref="ch1"/></spine>
            </package>
        """.trimIndent()
        val ch1 = """
            <html><body><h1>番外</h1><p>含加号和空格路径测试</p><img src="../images/fig%20a+b.png"/></body></html>
        """.trimIndent()

        writeZip(
            epubFile,
            mapOf(
                "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>""".toByteArray(),
                "OEBPS/content.opf" to opfXml.toByteArray(Charsets.UTF_8),
                "OEBPS/text/ch 1+bonus.xhtml" to ch1.toByteArray(Charsets.UTF_8),
                "OEBPS/images/fig a+b.png" to byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
            )
        )

        val parsed = EpubParser.extractAndParseEpub(epubFile, extractDir, "plus_book").getOrThrow()
        assertEquals(1, parsed.spine.size)
        val content = EpubParser.parseChapterFile(parsed.spine[0], extractDir).getOrThrow()
        assertTrue(content.plainText.contains("含加号和空格路径测试"))
        val img = content.blocks.filterIsInstance<ChapterBlock.ImageBlock>().first()
        assertNotNull("含 + 与空格的图片路径应成功解析", img.resolvedPath)
        assertTrue(File(img.resolvedPath!!).exists())
    }

    @Test
    fun emptySpineFallsBackToScanningHtmlFiles() {
        val workDir = tempFolder.newFolder("epub_empty_spine")
        val epubFile = File(workDir, "empty_spine.epub")
        val extractDir = File(workDir, "unpacked")

        val opfXml = """
            <package version="3.0"><metadata><dc:title>空Spine兜底</dc:title></metadata>
              <manifest><item id="nav" href="nav.xhtml" properties="nav" media-type="application/xhtml+xml"/></manifest>
              <spine/>
            </package>
        """.trimIndent()

        writeZip(
            epubFile,
            mapOf(
                "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>""".toByteArray(),
                "OEBPS/content.opf" to opfXml.toByteArray(Charsets.UTF_8),
                "OEBPS/nav.xhtml" to """<html><body><nav><ol><li>目录</li></ol></nav></body></html>""".toByteArray(Charsets.UTF_8),
                "OEBPS/ch1.xhtml" to """<html><body><h1>第一章</h1><p>兜底扫描内容一</p></body></html>""".toByteArray(Charsets.UTF_8),
                "OEBPS/ch2.html" to """<html><body><h1>第二章</h1><p>兜底扫描内容二</p></body></html>""".toByteArray(Charsets.UTF_8)
            )
        )

        val parsed = EpubParser.extractAndParseEpub(epubFile, extractDir, "empty_spine").getOrThrow()
        assertEquals("应跳过 nav.xhtml 并兜底扫出 2 章", 2, parsed.spine.size)
        val ch0 = EpubParser.parseChapterFile(parsed.spine[0], extractDir).getOrThrow()
        assertTrue(ch0.plainText.contains("兜底扫描内容一"))
    }

    @Test
    fun detectsDrmEncryptedEpubWithClearMessage() {
        val workDir = tempFolder.newFolder("epub_drm")
        val epubFile = File(workDir, "drm.epub")
        val extractDir = File(workDir, "unpacked")

        val encXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <encryption xmlns="urn:oasis:names:tc:opendocument:xmlns:container"
                        xmlns:enc="http://www.w3.org/2001/04/xmlenc#">
              <enc:EncryptedData>
                <enc:EncryptionMethod Algorithm="http://www.w3.org/2001/04/xmlenc#aes128-cbc"/>
                <enc:CipherData><enc:CipherReference URI="OEBPS/text/ch1.xhtml"/></enc:CipherData>
              </enc:EncryptedData>
            </encryption>
        """.trimIndent()

        writeZip(
            epubFile,
            mapOf(
                "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>""".toByteArray(),
                "META-INF/encryption.xml" to encXml.toByteArray(Charsets.UTF_8),
                "OEBPS/content.opf" to """<package><metadata><dc:title>加密书</dc:title></metadata><manifest/><spine/></package>""".toByteArray(Charsets.UTF_8)
            )
        )

        val result = EpubParser.extractAndParseEpub(epubFile, extractDir, "drm_book")
        assertTrue("DRM 加密包应报错", result.isFailure)
        assertTrue(
            "应包含明确 DRM 中文提示，实际=${result.exceptionOrNull()?.message}",
            result.exceptionOrNull()?.message?.contains("DRM") == true
        )
    }

    @Test
    fun unzipSupportsGb18030EntryNames() {
        val workDir = tempFolder.newFolder("epub_gb18030")
        val epubFile = File(workDir, "gb_names.epub")
        val extractDir = File(workDir, "unpacked")
        val gb18030 = Charset.forName("GB18030")

        val opf = """
            <package><metadata><dc:title>中文路径GB18030</dc:title></metadata>
              <manifest><item id="c1" href="第一章.xhtml" media-type="application/xhtml+xml"/></manifest>
              <spine><itemref idref="c1"/></spine>
            </package>
        """.trimIndent()
        val ch1 = """<html><body><h1>第一章</h1><p>GB18030 文件名解压成功！</p></body></html>"""

        ZipOutputStream(FileOutputStream(epubFile), gb18030).use { zos ->
            listOf(
                "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="content.opf"/></rootfiles></container>""".toByteArray(gb18030),
                "content.opf" to opf.toByteArray(gb18030),
                "第一章.xhtml" to ch1.toByteArray(gb18030)
            ).forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }

        val parsed = EpubParser.extractAndParseEpub(epubFile, extractDir, "gb_book").getOrThrow()
        assertEquals("中文路径GB18030", parsed.title)
        assertEquals(1, parsed.spine.size)
        val ch = EpubParser.parseChapterFile(parsed.spine[0], extractDir).getOrThrow()
        assertTrue(ch.plainText.contains("GB18030 文件名解压成功"))
    }

    @Test
    fun importDiagnosticsKeepsLatestTwentyEntries() {
        ImportDiagnostics.clear()
        for (i in 1..25) {
            ImportDiagnostics.record(
                fileName = "book_$i.epub",
                sourceUri = "content://test/$i",
                success = i % 2 == 0,
                summary = "记录 $i",
                timestampMs = i.toLong()
            )
        }
        val list = ImportDiagnostics.recentEntries()
        assertEquals(ImportDiagnostics.MAX_ENTRIES, list.size)
        assertEquals("book_25.epub", list.first().fileName)
        assertEquals("book_6.epub", list.last().fileName)
        assertEquals(list, ImportDiagnostics.entriesFlow.value)
        ImportDiagnostics.clear()
        assertTrue(ImportDiagnostics.recentEntries().isEmpty())
    }

    @Test
    fun imageDimensionsProbePngAndJpegHeaders() {
        // PNG 600 x 800
        val pngBytes = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x02, 0x58, // 600
            0x00, 0x00, 0x03, 0x20  // 800
        )
        val pngSize = ImageDimensions.probeBytes(pngBytes)
        assertNotNull(pngSize)
        assertEquals(600, pngSize!!.width)
        assertEquals(800, pngSize.height)
        assertEquals(0.75f, pngSize.aspectRatio, 0.001f)

        // JPEG SOF0 1080 x 1920
        val jpgBytes = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(),
            0xFF.toByte(), 0xC0.toByte(),
            0x00, 0x0B, // length = 11
            0x08,       // precision
            0x07, 0x80.toByte(), // height = 1920
            0x04, 0x38, // width = 1080
            0x01, 0x01, 0x11, 0x00
        )
        val jpgSize = ImageDimensions.probeBytes(jpgBytes)
        assertNotNull(jpgSize)
        assertEquals(1080, jpgSize!!.width)
        assertEquals(1920, jpgSize.height)
    }

    @Test
    fun parseSvgCoverCopyrightTableAndCssRules() {
        val bookDir = tempFolder.newFolder("epub_css_svg")
        val imgDir = File(bookDir, "images").apply { mkdirs() }
        val styleDir = File(bookDir, "styles").apply { mkdirs() }

        val pngCover = File(imgDir, "front.png").apply {
            writeBytes(
                byteArrayOf(
                    0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                    0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
                    0x00, 0x00, 0x02, 0x58, // 600
                    0x00, 0x00, 0x03, 0x20  // 800
                )
            )
        }
        File(styleDir, "book.css").writeText(
            """
            .secret { display: none; }
            .center-bold { text-align: center; font-weight: bold; }
            """.trimIndent(),
            Charsets.UTF_8
        )

        // 1. SVG 封面页 -> 自动探测 aspectRatio 并标 isCover / isFullBleed
        val svgHtml = """
            <html><body>
              <svg viewBox="0 0 600 800">
                <image width="600" height="800" xlink:href="images/front.png"/>
              </svg>
            </body></html>
        """.trimIndent()
        val coverChapter = EpubParser.parseXhtmlToChapter(svgHtml, 0, "封面", bookDir, bookDir)
        val imgBlock = coverChapter.blocks.filterIsInstance<ChapterBlock.ImageBlock>().first()
        assertEquals(pngCover.absolutePath, imgBlock.resolvedPath)
        assertTrue(imgBlock.isCover)
        assertTrue(imgBlock.isFullBleed)
        assertEquals(0.75f, imgBlock.aspectRatio ?: 0f, 0.001f)

        // 2. CSS 样式表 + display:none + table 版权页
        val richHtml = """
            <html>
              <head><link rel="stylesheet" href="styles/book.css"/></head>
              <body>
                <p class="secret">这段隐藏提示不应该出现</p>
                <p class="center-bold">版权信息</p>
                <table>
                  <tr><th>书名</th><td>剑来（精排典藏版）</td></tr>
                  <tr><td>作者</td><td>烽火戏诸侯</td></tr>
                </table>
              </body>
            </html>
        """.trimIndent()
        val copyrightChapter = EpubParser.parseXhtmlToChapter(richHtml, 1, "版权页", bookDir, bookDir)
        assertTrue("display:none 节点应被跳过", !copyrightChapter.plainText.contains("这段隐藏提示"))
        val titlePara = copyrightChapter.blocks.filterIsInstance<ChapterBlock.Paragraph>().first()
        assertEquals("版权信息", titlePara.text)
        assertEquals(BlockAlign.CENTER, titlePara.align)
        assertTrue(titlePara.spans.any { it.type == SpanType.BOLD })
        assertTrue(copyrightChapter.plainText.contains("书名  剑来（精排典藏版）"))
        assertTrue(copyrightChapter.plainText.contains("作者  烽火戏诸侯"))
    }

    @Test
    fun nestedNcxVolumesAndFlatVolumeAutoGrouping() {
        val workDir = tempFolder.newFolder("epub_volumes")
        val epubFile = File(workDir, "jianlai.epub")
        val extractDir = File(workDir, "unpacked")

        val opf = """
            <package version="2.0" unique-identifier="uid">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:title>剑来测试</dc:title>
              </metadata>
              <manifest>
                <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                <item id="blank" href="blank.xhtml" media-type="application/xhtml+xml"/>
                <item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/>
                <item id="c2" href="c2.xhtml" media-type="application/xhtml+xml"/>
              </manifest>
              <spine toc="ncx">
                <itemref idref="blank"/>
                <itemref idref="c1"/>
                <itemref idref="c2"/>
              </spine>
            </package>
        """.trimIndent()

        val ncx = """
            <ncx version="2005-1">
              <navMap>
                <navPoint id="v1" playOrder="1">
                  <navLabel><text>第一卷 笼中雀</text></navLabel>
                  <navPoint id="np1" playOrder="2">
                    <navLabel><text>第一章 惊蛰</text></navLabel>
                    <content src="c1.xhtml"/>
                  </navPoint>
                  <navPoint id="np2" playOrder="3">
                    <navLabel><text>第二章 开门</text></navLabel>
                    <content src="c2.xhtml"/>
                  </navPoint>
                </navPoint>
              </navMap>
            </ncx>
        """.trimIndent()

        writeZip(
            epubFile,
            mapOf(
                "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>""".toByteArray(),
                "OEBPS/content.opf" to opf.toByteArray(Charsets.UTF_8),
                "OEBPS/toc.ncx" to ncx.toByteArray(Charsets.UTF_8),
                "OEBPS/blank.xhtml" to """<html><body>   </body></html>""".toByteArray(Charsets.UTF_8),
                "OEBPS/c1.xhtml" to """<html><body><h1>第一章 惊蛰</h1><p>二月二，龙抬头。</p></body></html>""".toByteArray(Charsets.UTF_8),
                "OEBPS/c2.xhtml" to """<html><body><h1>第二章 开门</h1><p>小镇少年。</p></body></html>""".toByteArray(Charsets.UTF_8)
            )
        )

        val parsed = EpubParser.extractAndParseEpub(epubFile, extractDir, "vol_book").getOrThrow()
        assertEquals("空白占位扉页应被过滤", 2, parsed.spine.size)
        assertEquals(1, parsed.toc.size)
        val vol = parsed.toc[0]
        assertEquals("第一卷 笼中雀", vol.title)
        assertEquals(0, vol.chapterIndex)
        assertEquals(2, vol.children.size)
        assertEquals("第一章 惊蛰", vol.children[0].title)
        assertEquals(1, vol.children[0].level)
        assertEquals("第二章 开门", vol.children[1].title)

        // 扁平分卷自动归组
        val flat = listOf(
            TocItem("序章", "p0.xhtml", 0, level = 0),
            TocItem("第一卷 笼中雀", "v1.xhtml", 1, level = 0),
            TocItem("第一章 惊蛰", "c1.xhtml", 2, level = 0),
            TocItem("第二章 开门", "c2.xhtml", 3, level = 0),
            TocItem("第二卷 山水郎", "v2.xhtml", 4, level = 0),
            TocItem("第三章 远游", "c3.xhtml", 5, level = 0)
        )
        val grouped = EpubParser.groupFlatTocIntoVolumes(flat)
        assertEquals(3, grouped.size)
        assertEquals("序章", grouped[0].title)
        assertEquals("第一卷 笼中雀", grouped[1].title)
        assertEquals(2, grouped[1].children.size)
        assertEquals("第二卷 山水郎", grouped[2].title)
        assertEquals(1, grouped[2].children.size)
    }

    private fun writeZip(target: File, entries: Map<String, ByteArray>) {
        ZipOutputStream(FileOutputStream(target)).use { zos ->
            for ((name, bytes) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
    }
}
