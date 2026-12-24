package com.luminaread.app.core.epub

import android.content.Context
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.core.model.EpubPackagerApi
import com.luminaread.app.core.model.OnlineBookItem
import com.luminaread.app.core.model.OnlineChapterItem
import com.luminaread.app.core.model.ParsedBook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubPackager(private val context: Context) : EpubPackagerApi {

    override suspend fun packageOnlineBook(
        book: OnlineBookItem,
        chapters: List<Pair<OnlineChapterItem, String>>,
        coverBytes: ByteArray?,
        outputFile: File?
    ): Result<ParsedBook> = withContext(Dispatchers.IO) {
        val booksRoot = File(context.filesDir, "books").also { it.mkdirs() }
        val exportsRoot = File(context.filesDir, "epubs").also { it.mkdirs() }
        val bookId = generateOnlineBookId(book)
        val safeTitle = sanitizeFileName(book.name.ifBlank { "book" })
        val epubFile = outputFile ?: File(exportsRoot, "${safeTitle}_$bookId.epub")
        val extractDir = File(booksRoot, bookId)
        packageToFile(
            book = book,
            chapters = chapters,
            coverBytes = coverBytes,
            outputFile = epubFile,
            extractDir = extractDir,
            bookId = bookId
        ).onSuccess { parsed ->
            EpubParser.saveBookMetadata(extractDir, parsed)
        }
    }

    companion object {
        private const val MIMETYPE_CONTENT = "application/epub+zip"

        /**
         * 纯 JVM 可测核心打包方法：生成标准合规 EPUB 3.0（mimetype 为首个 STORED 无压缩条目），
         * 并通过 [EpubParser.extractAndParseEpub] 解包验证返回 [ParsedBook]。
         */
        fun packageToFile(
            book: OnlineBookItem,
            chapters: List<Pair<OnlineChapterItem, String>>,
            coverBytes: ByteArray? = null,
            outputFile: File,
            extractDir: File? = null,
            bookId: String = generateOnlineBookId(book)
        ): Result<ParsedBook> = runCatching {
            require(chapters.isNotEmpty()) { "至少需要一个章节才能打包 EPUB" }
            outputFile.parentFile?.mkdirs()

            val uuid = "urn:uuid:${UUID.nameUUIDFromBytes((book.sourceUrl + "|" + book.bookUrl).toByteArray(StandardCharsets.UTF_8))}"
            val modifiedIso = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")
                .withZone(ZoneOffset.UTC)
                .format(Instant.now())

            val coverSpec = coverBytes?.takeIf { it.isNotEmpty() }?.let { detectImageSpec(it) }

            ZipOutputStream(BufferedOutputStream(FileOutputStream(outputFile))).use { zos ->
                zos.setLevel(Deflater.DEFAULT_COMPRESSION)

                // 1. 首条目必须是 STORED 无压缩、精确内容的 mimetype
                val mimeBytes = MIMETYPE_CONTENT.toByteArray(StandardCharsets.US_ASCII)
                val mimeEntry = ZipEntry("mimetype").apply {
                    method = ZipEntry.STORED
                    size = mimeBytes.size.toLong()
                    compressedSize = mimeBytes.size.toLong()
                    crc = CRC32().apply { update(mimeBytes) }.value
                    extra = null
                }
                zos.putNextEntry(mimeEntry)
                zos.write(mimeBytes)
                zos.closeEntry()

                // 2. META-INF/container.xml
                writeUtf8Entry(
                    zos,
                    "META-INF/container.xml",
                    buildContainerXml()
                )

                // 3. OEBPS/styles/main.css
                writeUtf8Entry(
                    zos,
                    "OEBPS/styles/main.css",
                    buildDefaultCss()
                )

                // 4. 可选封面
                if (coverSpec != null && coverBytes != null) {
                    val coverEntry = ZipEntry("OEBPS/images/cover.${coverSpec.extension}")
                    zos.putNextEntry(coverEntry)
                    zos.write(coverBytes)
                    zos.closeEntry()
                }

                // 5. 各章节 XHTML
                val chapterEntries = chapters.mapIndexed { idx, (meta, body) ->
                    val fileName = "chapter_${idx.toString().padStart(4, '0')}.xhtml"
                    val title = meta.title.ifBlank { "第${idx + 1}章" }
                    val xhtml = buildChapterXhtml(title = title, rawContent = body)
                    writeUtf8Entry(zos, "OEBPS/text/$fileName", xhtml)
                    Triple("ch_$idx", fileName, title)
                }

                // 6. OEBPS/nav.xhtml (EPUB 3)
                writeUtf8Entry(
                    zos,
                    "OEBPS/nav.xhtml",
                    buildNavXhtml(book.name, chapterEntries)
                )

                // 7. OEBPS/toc.ncx (EPUB 2 兼容)
                writeUtf8Entry(
                    zos,
                    "OEBPS/toc.ncx",
                    buildTocNcx(uuid, book.name, book.author, chapterEntries)
                )

                // 8. OEBPS/content.opf
                writeUtf8Entry(
                    zos,
                    "OEBPS/content.opf",
                    buildContentOpf(
                        uuid = uuid,
                        book = book,
                        modifiedIso = modifiedIso,
                        chapterEntries = chapterEntries,
                        coverExtension = coverSpec?.extension,
                        coverMimeType = coverSpec?.mimeType
                    )
                )
            }

            val targetExtract = extractDir ?: File(outputFile.parentFile, "${outputFile.nameWithoutExtension}_unpacked")
            if (targetExtract.exists()) {
                targetExtract.deleteRecursively()
            }
            targetExtract.mkdirs()

            EpubParser.extractAndParseEpub(
                epubFile = outputFile,
                destDir = targetExtract,
                bookId = bookId,
                originType = BookOriginType.LOCAL_EPUB
            ).getOrThrow()
        }

        private data class ImageSpec(val extension: String, val mimeType: String)

        private fun detectImageSpec(bytes: ByteArray): ImageSpec {
            if (bytes.size >= 8 &&
                bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
            ) {
                return ImageSpec("png", "image/png")
            }
            if (bytes.size >= 12 &&
                bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
                bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
            ) {
                return ImageSpec("webp", "image/webp")
            }
            if (bytes.size >= 3 &&
                bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte()
            ) {
                return ImageSpec("gif", "image/gif")
            }
            return ImageSpec("jpg", "image/jpeg")
        }

        private fun writeUtf8Entry(zos: ZipOutputStream, entryName: String, content: String) {
            val bytes = content.toByteArray(StandardCharsets.UTF_8)
            val entry = ZipEntry(entryName)
            zos.putNextEntry(entry)
            zos.write(bytes)
            zos.closeEntry()
        }

        private fun buildContainerXml(): String = """
            <?xml version="1.0" encoding="UTF-8"?>
            <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
              <rootfiles>
                <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
              </rootfiles>
            </container>
        """.trimIndent()

        private fun buildDefaultCss(): String = """
            body {
              font-family: serif;
              line-height: 1.7;
              margin: 1em;
            }
            h1 {
              font-size: 1.4em;
              margin: 0.8em 0 1em 0;
              text-align: center;
            }
            p {
              text-indent: 2em;
              margin: 0.4em 0;
              text-align: justify;
            }
        """.trimIndent()

        private fun buildChapterXhtml(title: String, rawContent: String): String {
            val safeTitle = escapeXml(title)
            val trimmed = rawContent.trim()
            val paragraphsHtml = if (trimmed.contains("<p", ignoreCase = true) || trimmed.contains("<br", ignoreCase = true)) {
                // 轻量清洗纯文本换行，若看起来是简单 HTML 则按段落剥离重封装保证 XHTML 合法
                val plainLines = trimmed
                    .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
                    .replace(Regex("""</p\s*>""", RegexOption.IGNORE_CASE), "\n")
                    .replace(Regex("""<[^>]+>"""), "")
                    .split('\n')
                    .map { it.trim().trimStart('\u3000') }
                    .filter { it.isNotEmpty() }
                plainLines.joinToString("\n") { "  <p>${escapeXml(it)}</p>" }
            } else {
                trimmed.replace("\r\n", "\n").replace("\r", "\n")
                    .split('\n')
                    .map { it.trim().trimStart('\u3000') }
                    .filter { it.isNotEmpty() }
                    .joinToString("\n") { "  <p>${escapeXml(it)}</p>" }
            }

            return """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE html>
                <html xmlns="http://www.w3.org/1999/xhtml" xml:lang="zh" lang="zh">
                <head>
                  <meta charset="UTF-8"/>
                  <title>$safeTitle</title>
                  <link rel="stylesheet" type="text/css" href="../styles/main.css"/>
                </head>
                <body>
                  <h1>$safeTitle</h1>
                $paragraphsHtml
                </body>
                </html>
            """.trimIndent()
        }

        private fun buildNavXhtml(bookTitle: String, chapters: List<Triple<String, String, String>>): String {
            val items = chapters.joinToString("\n") { (_, fileName, title) ->
                """      <li><a href="text/$fileName">${escapeXml(title)}</a></li>"""
            }
            return """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE html>
                <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="zh" lang="zh">
                <head>
                  <meta charset="UTF-8"/>
                  <title>${escapeXml(bookTitle)} - 目录</title>
                </head>
                <body>
                  <nav epub:type="toc" id="toc">
                    <h1>目录</h1>
                    <ol>
                $items
                    </ol>
                  </nav>
                </body>
                </html>
            """.trimIndent()
        }

        private fun buildTocNcx(
            uuid: String,
            bookTitle: String,
            author: String,
            chapters: List<Triple<String, String, String>>
        ): String {
            val navPoints = chapters.mapIndexed { idx, (id, fileName, title) ->
                val order = idx + 1
                """    <navPoint id="np_$id" playOrder="$order">
      <navLabel><text>${escapeXml(title)}</text></navLabel>
      <content src="text/$fileName"/>
    </navPoint>"""
            }.joinToString("\n")
            return """
                <?xml version="1.0" encoding="UTF-8"?>
                <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
                  <head>
                    <meta name="dtb:uid" content="${escapeXml(uuid)}"/>
                    <meta name="dtb:depth" content="1"/>
                    <meta name="dtb:totalPageCount" content="0"/>
                    <meta name="dtb:maxPageNumber" content="0"/>
                  </head>
                  <docTitle><text>${escapeXml(bookTitle)}</text></docTitle>
                  <docAuthor><text>${escapeXml(author)}</text></docAuthor>
                  <navMap>
                $navPoints
                  </navMap>
                </ncx>
            """.trimIndent()
        }

        private fun buildContentOpf(
            uuid: String,
            book: OnlineBookItem,
            modifiedIso: String,
            chapterEntries: List<Triple<String, String, String>>,
            coverExtension: String?,
            coverMimeType: String?
        ): String {
            val coverMeta = if (coverExtension != null) {
                """    <meta name="cover" content="cover-image"/>"""
            } else ""
            val coverItem = if (coverExtension != null && coverMimeType != null) {
                """    <item id="cover-image" href="images/cover.$coverExtension" media-type="$coverMimeType" properties="cover-image"/>"""
            } else ""
            val manifestChapters = chapterEntries.joinToString("\n") { (id, fileName, _) ->
                """    <item id="$id" href="text/$fileName" media-type="application/xhtml+xml"/>"""
            }
            val spineRefs = chapterEntries.joinToString("\n") { (id, _, _) ->
                """    <itemref idref="$id"/>"""
            }

            return """
                <?xml version="1.0" encoding="UTF-8"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="pub-id" xml:lang="zh">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:identifier id="pub-id">${escapeXml(uuid)}</dc:identifier>
                    <dc:title>${escapeXml(book.name)}</dc:title>
                    <dc:creator>${escapeXml(book.author)}</dc:creator>
                    <dc:language>zh</dc:language>
                    <dc:description>${escapeXml(book.intro.orEmpty())}</dc:description>
                    <dc:publisher>${escapeXml(book.sourceName)}</dc:publisher>
                    <meta property="dcterms:modified">$modifiedIso</meta>
                $coverMeta
                  </metadata>
                  <manifest>
                    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                    <item id="css" href="styles/main.css" media-type="text/css"/>
                $coverItem
                $manifestChapters
                  </manifest>
                  <spine toc="ncx">
                $spineRefs
                  </spine>
                </package>
            """.trimIndent()
        }

        private fun escapeXml(input: String): String = buildString(input.length) {
            for (ch in input) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&#39;")
                    else -> {
                        // 过滤非法 XML 1.0 控制字符
                        if (ch == '\t' || ch == '\n' || ch == '\r' || ch.code >= 0x20) {
                            append(ch)
                        }
                    }
                }
            }
        }

        private fun generateOnlineBookId(book: OnlineBookItem): String {
            val md = MessageDigest.getInstance("SHA-256")
            md.update((book.sourceUrl + "|" + book.bookUrl + "|" + book.name).toByteArray(StandardCharsets.UTF_8))
            return "ol_" + md.digest().take(6).joinToString("") { "%02x".format(it) }
        }

        private fun sanitizeFileName(name: String): String =
            name.replace(Regex("""[^\w\-\u4e00-\u9fa5]"""), "_").take(50).ifEmpty { "book" }
    }
}
