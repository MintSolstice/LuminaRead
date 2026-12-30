package com.luminaread.app.core.epub

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.luminaread.app.core.model.BlockAlign
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.core.model.ChapterBlock
import com.luminaread.app.core.model.ChapterContent
import com.luminaread.app.core.model.ChapterMeta
import com.luminaread.app.core.model.EpubParserApi
import com.luminaread.app.core.model.InBookSearchHit
import com.luminaread.app.core.model.ParsedBook
import com.luminaread.app.core.model.SpanType
import com.luminaread.app.core.model.StyledSpan
import com.luminaread.app.core.model.TocItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

class EpubParser(private val context: Context) : EpubParserApi {

    private val booksRootDir: File
        get() = File(context.filesDir, "books").also { if (!it.exists()) it.mkdirs() }

    fun getBookDir(bookId: String): File = File(booksRootDir, sanitizeBookId(bookId))

    fun resolveBookImageFile(bookId: String, href: String): File? {
        val trimmed = href.trim()
        if (trimmed.isEmpty()) return null
        val direct = File(trimmed)
        if (direct.isAbsolute && direct.exists() && direct.isFile) {
            return direct
        }
        val bookDir = getBookDir(bookId)
        val cleanHref = trimmed.substringBefore('#').substringBefore('?').let { decodePath(it) }
        val candidates = listOf(
            File(bookDir, cleanHref),
            File(bookDir, "OEBPS/$cleanHref"),
            File(bookDir, "OPS/$cleanHref"),
            File(bookDir, "EPUB/$cleanHref"),
            File(bookDir, "images/${File(cleanHref).name}")
        )
        candidates.firstOrNull { candidate ->
            isInsideDirectory(bookDir, candidate) && candidate.exists() && candidate.isFile
        }?.let { return it }
        return resolveSafeFile(bookDir, cleanHref, bookDir)?.takeIf { it.exists() && it.isFile }
    }

    override suspend fun importLocalBook(sourceUri: String, originalFileName: String?): Result<ParsedBook> =
        withContext(Dispatchers.IO) {
            var resolvedName = originalFileName?.takeIf { it.isNotBlank() } ?: "未命名书籍"
            val result = runCatching {
                resolvedName = originalFileName?.takeIf { it.isNotBlank() }
                    ?: resolveDisplayName(sourceUri)
                    ?: "imported_book.epub"

                val lowerName = resolvedName.lowercase(Locale.ROOT)
                when {
                    lowerName.endsWith(".pdf") ->
                        throw IllegalArgumentException("暂不支持 PDF 格式，请导入 EPUB 或 TXT 文件")
                    lowerName.endsWith(".mobi") || lowerName.endsWith(".azw") || lowerName.endsWith(".azw3") ->
                        throw IllegalArgumentException("暂不支持 MOBI/AZW 格式，请先转换为 EPUB 或 TXT")
                }

                val tempFile = File(context.cacheDir, "import_${System.currentTimeMillis()}_${safeFileName(resolvedName)}")
                try {
                    try {
                        copyUriToFile(sourceUri, tempFile)
                    } catch (e: SecurityException) {
                        throw IllegalStateException("没有读取所选文件的权限，请重新通过系统选择器导入", e)
                    } catch (e: IOException) {
                        throw IllegalStateException("无法读取文件（${e.message ?: "存储路径不可访问"}）", e)
                    }

                    if (!tempFile.exists() || tempFile.length() == 0L) {
                        throw IllegalArgumentException("所选文件为空（0 字节），无法导入")
                    }

                    val bookId = generateBookId(tempFile, resolvedName)
                    val destDir = getBookDir(bookId)
                    // 先在独立暂存目录完成解析，成功后再原子替换目标目录，彻底杜绝重导坏文件毁掉书架原书
                    val stagingDir = File(destDir.parentFile, ".staging_${bookId}_${System.nanoTime()}").apply { mkdirs() }
                    try {
                        val isTxt = lowerName.endsWith(".txt") || (!lowerName.endsWith(".epub") && !looksLikeZip(tempFile))
                        val stagedParsed = if (isTxt) {
                            importTxtFile(tempFile, stagingDir, bookId, resolvedName).getOrThrow()
                        } else {
                            if (!looksLikeZip(tempFile)) {
                                throw IllegalArgumentException("文件不是有效的 EPUB 压缩包（可能已损坏或扩展名有误）")
                            }
                            extractAndParseEpub(tempFile, stagingDir, bookId, BookOriginType.LOCAL_EPUB).getOrThrow()
                        }
                        // 保留原始归档（≤45MB）供跨设备云同步上传本地书籍本体（SyncEngine.findLocalBookBinary）
                        if (tempFile.length() in 1L..45L * 1024L * 1024L) {
                            val archiveName = if (isTxt) "source.txt" else "source.epub"
                            runCatching { tempFile.copyTo(File(stagingDir, archiveName), overwrite = true) }
                        }
                        if (destDir.exists()) {
                            destDir.deleteRecursively()
                        }
                        if (!stagingDir.renameTo(destDir)) {
                            stagingDir.copyRecursively(destDir, overwrite = true)
                            stagingDir.deleteRecursively()
                        }
                        val stagedPrefix = stagingDir.absolutePath
                        val destPrefix = destDir.absolutePath
                        val finalParsed = stagedParsed.copy(
                            rootDir = destPrefix,
                            coverPath = stagedParsed.coverPath?.replace(stagedPrefix, destPrefix),
                            spine = stagedParsed.spine.map { ch ->
                                ch.copy(filePath = ch.filePath.replace(stagedPrefix, destPrefix))
                            }
                        )
                        saveBookMetadata(destDir, finalParsed)
                        finalParsed
                    } catch (t: Throwable) {
                        runCatching { stagingDir.deleteRecursively() }
                        throw t
                    }
                } finally {
                    tempFile.delete()
                }
            }

            result.onSuccess { book ->
                val summary = "导入成功：${book.title}（${book.spine.size} 章，${book.originType.name}）"
                ImportDiagnostics.record(
                    fileName = resolvedName,
                    sourceUri = sourceUri,
                    success = true,
                    summary = summary
                )
            }.onFailure { err ->
                val summary = err.message?.takeIf { it.isNotBlank() } ?: err::class.java.simpleName
                val detail = err.stackTraceToString().take(2000)
                ImportDiagnostics.record(
                    fileName = resolvedName,
                    sourceUri = sourceUri,
                    success = false,
                    summary = "导入失败：$summary",
                    detail = detail
                )
                safeLogError("导入失败 file=$resolvedName uri=$sourceUri: $summary", err)
            }
            result
        }

    override suspend fun loadBookMetadata(bookId: String): Result<ParsedBook> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bookDir = getBookDir(bookId)
                val metaFile = File(bookDir, META_FILE_NAME)
                if (!metaFile.exists()) {
                    throw IllegalStateException("未找到书籍元数据: $bookId")
                }
                metaJson.decodeFromString<ParsedBook>(metaFile.readText(Charsets.UTF_8))
            }
        }

    override suspend fun parseChapter(bookId: String, chapterIndex: Int): Result<ChapterContent> =
        withContext(Dispatchers.IO) {
            runCatching {
                val book = loadBookMetadata(bookId).getOrThrow()
                val chapterMeta = book.spine.getOrNull(chapterIndex)
                    ?: throw IndexOutOfBoundsException("章节索引越界: $chapterIndex / ${book.spine.size}")
                val bookDir = getBookDir(bookId)
                parseChapterFile(chapterMeta, bookDir).getOrThrow()
            }
        }

    override suspend fun searchInBook(bookId: String, query: String, maxResults: Int): List<InBookSearchHit> =
        withContext(Dispatchers.IO) {
            val trimmedQuery = query.trim()
            if (trimmedQuery.isEmpty() || maxResults <= 0) return@withContext emptyList()
            val book = loadBookMetadata(bookId).getOrNull() ?: return@withContext emptyList()
            val bookDir = getBookDir(bookId)
            val hits = mutableListOf<InBookSearchHit>()
            val queryLower = trimmedQuery.lowercase(Locale.ROOT)

            for (chapter in book.spine) {
                if (hits.size >= maxResults) break
                val content = parseChapterFile(chapter, bookDir).getOrNull() ?: continue
                val text = content.plainText
                val textLower = text.lowercase(Locale.ROOT)
                var fromIndex = 0
                while (hits.size < maxResults) {
                    val found = textLower.indexOf(queryLower, fromIndex)
                    if (found < 0) break
                    val snippetStart = maxOf(0, found - 20)
                    val snippetEnd = minOf(text.length, found + trimmedQuery.length + 30)
                    val snippet = text.substring(snippetStart, snippetEnd).replace('\n', ' ')
                    hits.add(
                        InBookSearchHit(
                            chapterIndex = chapter.index,
                            chapterTitle = content.title,
                            charOffset = found,
                            matchLength = trimmedQuery.length,
                            snippet = snippet
                        )
                    )
                    fromIndex = found + trimmedQuery.length
                }
            }
            hits
        }

    override suspend fun deleteBookFiles(bookId: String) = withContext(Dispatchers.IO) {
        val dir = getBookDir(bookId)
        if (dir.exists()) {
            dir.deleteRecursively()
        }
    }

    private fun resolveDisplayName(sourceUri: String): String? {
        if (sourceUri.startsWith("content://")) {
            return runCatching {
                val uri = Uri.parse(sourceUri)
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }
            }.getOrNull()
        }
        return runCatching { File(sourceUri.removePrefix("file://")).name }.getOrNull()
    }

    private fun copyUriToFile(sourceUri: String, target: File) {
        val input = if (sourceUri.startsWith("content://")) {
            context.contentResolver.openInputStream(Uri.parse(sourceUri))
                ?: throw IOException("无法打开内容 URI，文件可能已移动或无授权")
        } else {
            val path = sourceUri.removePrefix("file://")
            FileInputStream(File(path))
        }
        input.use { src ->
            FileOutputStream(target).use { dst ->
                src.copyTo(dst, bufferSize = 32 * 1024)
            }
        }
    }

    companion object {
        const val META_FILE_NAME = "book_meta.json"
        private const val TXT_CHAPTER_DIR = "chapters"
        private val HTML_EXTENSIONS = setOf("xhtml", "html", "htm")
        private val NAV_FILE_NAMES = setOf("nav.xhtml", "nav.html", "toc.xhtml", "toc.html", "contents.xhtml", "contents.html")

        internal val metaJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = false
        }

        private fun safeLogError(message: String, throwable: Throwable? = null) {
            runCatching { Log.e("LuminaImport", message, throwable) }
        }

        fun saveBookMetadata(bookDir: File, book: ParsedBook) {
            if (!bookDir.exists()) bookDir.mkdirs()
            val metaFile = File(bookDir, META_FILE_NAME)
            metaFile.writeText(metaJson.encodeToString(book), Charsets.UTF_8)
        }

        fun importTxtFile(
            txtFile: File,
            destDir: File,
            bookId: String,
            displayName: String
        ): Result<ParsedBook> = runCatching {
            if (!txtFile.exists() || txtFile.length() == 0L) {
                throw IllegalArgumentException("TXT 文件为空（0 字节），无法导入")
            }
            if (!destDir.exists()) destDir.mkdirs()
            val (decoded, _) = TxtParser.decodeFile(txtFile)
            val slices = TxtParser.splitChapters(decoded)
            val chaptersDir = File(destDir, TXT_CHAPTER_DIR).also { it.mkdirs() }

            val spine = mutableListOf<ChapterMeta>()
            val toc = mutableListOf<TocItem>()
            var totalChars = 0L

            for (slice in slices) {
                val relHref = "$TXT_CHAPTER_DIR/ch_${slice.index.toString().padStart(5, '0')}.txt"
                val outFile = File(chaptersDir.parentFile ?: destDir, relHref)
                outFile.writeText(slice.content, Charsets.UTF_8)
                val charCount = slice.content.length
                totalChars += charCount
                spine.add(
                    ChapterMeta(
                        index = slice.index,
                        id = "txt_ch_${slice.index}",
                        title = slice.title,
                        href = relHref,
                        filePath = outFile.absolutePath,
                        charCount = charCount,
                        wordCount = charCount,
                        mediaType = "text/plain"
                    )
                )
                toc.add(
                    TocItem(
                        title = slice.title,
                        href = relHref,
                        chapterIndex = slice.index,
                        level = 0
                    )
                )
            }

            val baseTitle = displayName
                .substringBeforeLast('.')
                .trim()
                .ifEmpty { "未命名文本" }

            ParsedBook(
                bookId = bookId,
                title = baseTitle,
                author = "",
                language = "zh",
                rootDir = destDir.absolutePath,
                spine = spine,
                toc = toc,
                totalCharCount = totalChars,
                originType = BookOriginType.LOCAL_TXT
            )
        }

        fun extractAndParseEpub(
            epubFile: File,
            destDir: File,
            bookId: String,
            originType: BookOriginType = BookOriginType.LOCAL_EPUB
        ): Result<ParsedBook> = runCatching {
            if (!epubFile.exists() || epubFile.length() == 0L) {
                throw IllegalArgumentException("EPUB 文件为空（0 字节），无法导入")
            }
            if (!destDir.exists()) destDir.mkdirs()
            unzipSafely(epubFile, destDir)

            // DRM 加密检测（区分合法字体混淆与真实内容加密）
            if (hasContentDrmEncryption(destDir)) {
                throw IllegalStateException("此 EPUB 受 DRM 加密保护，暂不支持直接导入")
            }

            val containerFile = findFileIgnoringCase(destDir, "META-INF/container.xml")
            val opfPath = if (containerFile != null && containerFile.exists()) {
                parseOpfPathFromContainer(containerFile) ?: findFirstOpf(destDir)
            } else {
                findFirstOpf(destDir)
            }

            if (opfPath == null) {
                // 没有 OPF 时直接尝试兜底扫描全部 HTML 章节
                val fallbackSpine = scanFallbackHtmlSpine(destDir)
                if (fallbackSpine.isEmpty()) {
                    throw IllegalStateException("EPUB 缺少 container.xml 或 .opf 文件，且未找到可阅读的 HTML 章节")
                }
                return@runCatching ParsedBook(
                    bookId = bookId,
                    title = epubFile.nameWithoutExtension.ifBlank { "未命名书籍" },
                    author = "",
                    language = "zh",
                    rootDir = destDir.absolutePath,
                    spine = fallbackSpine,
                    toc = fallbackSpine.map { TocItem(it.title, it.href, it.index, level = 0) },
                    totalCharCount = fallbackSpine.sumOf { it.charCount.toLong() },
                    originType = originType
                )
            }

            val opfFile = resolveSafeFile(destDir, opfPath, destDir)
                ?: findFirstOpf(destDir)?.let { resolveSafeFile(destDir, it, destDir) }
                ?: throw IllegalStateException("无效或缺失的 OPF 路径: $opfPath")
            val opfDir = opfFile.parentFile ?: destDir

            val opfDoc = Jsoup.parse(readSmartText(opfFile), "", Parser.xmlParser())
            val metadataEl = opfDoc.findFirstDescendantByLocalName("metadata") ?: opfDoc
            val title = firstTextByLocalName(metadataEl, "title").ifEmpty { epubFile.nameWithoutExtension }
            val author = metadataEl.findDescendantsByLocalName("creator")
                .map { it.text().trim() }
                .filter { it.isNotEmpty() }
                .joinToString(" / ")
            val language = firstTextByLocalName(metadataEl, "language").ifEmpty { "zh" }
            val description = firstTextByLocalName(metadataEl, "description")
            val publisher = firstTextByLocalName(metadataEl, "publisher")
            val isbn = metadataEl.findDescendantsByLocalName("identifier")
                .map { it.text().trim() }
                .firstOrNull { it.contains("isbn", ignoreCase = true) || it.replace("-", "").matches(Regex("""\d{10,13}""")) }
                ?: firstTextByLocalName(metadataEl, "identifier")

            // Manifest 映射（兼容 opf:manifest / opf:item 等任意命名空间前缀）
            data class ManifestEntry(
                val id: String,
                val href: String,
                val mediaType: String,
                val properties: String,
                val file: File?
            )

            val manifestEl = opfDoc.findFirstDescendantByLocalName("manifest")
            val manifestItemEls = manifestEl?.findChildrenByLocalName("item")
                ?: opfDoc.findDescendantsByLocalName("item")

            val manifestById = linkedMapOf<String, ManifestEntry>()
            for (item in manifestItemEls) {
                val id = item.attrIgnoringNs("id").trim()
                val rawHref = item.attrIgnoringNs("href").trim()
                if (id.isEmpty() || rawHref.isEmpty()) continue
                val href = decodePath(rawHref)
                val mediaType = item.attrIgnoringNs("media-type").trim()
                val properties = item.attrIgnoringNs("properties").trim()
                val resolved = resolveSafeFile(opfDir, rawHref, destDir)
                    ?: resolveSafeFile(opfDir, href, destDir)
                manifestById[id] = ManifestEntry(id, href, mediaType, properties, resolved)
            }

            // 封面提取（EPUB3 properties -> EPUB2 meta -> guide -> 启发式）
            val coverEntry = manifestById.values.findCoverInternal(
                opfDoc = opfDoc,
                getId = { it.id },
                getMediaType = { it.mediaType },
                getProps = { it.properties },
                getHref = { it.href }
            )
            val coverPath = coverEntry?.file?.takeIf { it.exists() }?.absolutePath

            // 竖排检测
            val spineEl = opfDoc.findFirstDescendantByLocalName("spine")
            val pageProgression = spineEl?.attrIgnoringNs("page-progression-direction").orEmpty()
            val isVerticalDefault = pageProgression.equals("rtl", ignoreCase = true)

            // 解析目录（优先 EPUB3 nav.xhtml，再 EPUB2 toc.ncx）
            val rawTocNodes = parseTocRaw(opfDoc, manifestItemEls, opfDir, destDir)

            // 构建 spine
            val spine = mutableListOf<ChapterMeta>()
            val filePathToChapterIndex = mutableMapOf<String, Int>()
            var totalChars = 0L

            val itemRefs = spineEl?.findChildrenByLocalName("itemref").orEmpty()
            for (ref in itemRefs) {
                val idRef = ref.attrIgnoringNs("idref").trim()
                val linear = ref.attrIgnoringNs("linear").trim()
                if (linear.equals("no", ignoreCase = true) && itemRefs.size > 1) continue
                val entry = manifestById[idRef] ?: continue
                val chapterFile = entry.file?.takeIf { it.exists() && it.isFile } ?: continue
                val lowerType = entry.mediaType.lowercase(Locale.ROOT)
                val isHtml = lowerType.contains("html") || lowerType.contains("xml") ||
                    chapterFile.extension.lowercase(Locale.ROOT) in HTML_EXTENSIONS
                if (!isHtml) continue

                // 过滤纯空白占位扉页（既无可见文字也无有效图片/SVG，且 spine > 1）
                if (itemRefs.size > 1 && isBlankPlaceholderXhtml(chapterFile)) {
                    continue
                }

                val chapterIdx = spine.size
                val estimatedChars = estimateTextLength(chapterFile)
                totalChars += estimatedChars
                val relHref = relativePath(destDir, chapterFile)
                filePathToChapterIndex[chapterFile.canonicalPath] = chapterIdx

                spine.add(
                    ChapterMeta(
                        index = chapterIdx,
                        id = entry.id,
                        title = "第${chapterIdx + 1}章",
                        href = relHref,
                        filePath = chapterFile.absolutePath,
                        charCount = estimatedChars,
                        wordCount = estimatedChars,
                        mediaType = entry.mediaType.ifEmpty { "application/xhtml+xml" }
                    )
                )
            }

            // 空 spine 兜底扫描：自动查找全部 HTML/XHTML（排除 nav/toc 纯导航文件）
            val effectiveSpine = if (spine.isNotEmpty()) {
                spine
            } else {
                val scanned = scanFallbackHtmlSpine(destDir)
                if (scanned.isEmpty()) {
                    throw IllegalStateException("未在 EPUB 中找到可阅读的章节文件")
                }
                scanned.forEach { filePathToChapterIndex[File(it.filePath).canonicalPath] = it.index }
                totalChars = scanned.sumOf { it.charCount.toLong() }
                scanned
            }

            // 回填目录中的 chapterIndex 与章节标题
            val toc = resolveTocChapterIndices(rawTocNodes, filePathToChapterIndex, destDir)
            val titleByChapter = mutableMapOf<Int, String>()
            fun collectTitles(items: List<TocItem>) {
                for (item in items) {
                    if (item.chapterIndex in effectiveSpine.indices && !titleByChapter.containsKey(item.chapterIndex)) {
                        titleByChapter[item.chapterIndex] = item.title
                    }
                    collectTitles(item.children)
                }
            }
            collectTitles(toc)

            val namedSpine = effectiveSpine.map { meta ->
                val tocTitle = titleByChapter[meta.index]
                val fileTitle = if (tocTitle.isNullOrBlank()) {
                    extractHeadingTitleFromXhtml(File(meta.filePath))
                } else null
                val finalTitle = tocTitle?.takeIf { it.isNotBlank() }
                    ?: fileTitle?.takeIf { it.isNotBlank() }
                    ?: meta.title
                meta.copy(title = finalTitle)
            }

            val rawFinalToc = if (toc.isNotEmpty()) {
                toc
            } else {
                namedSpine.map { TocItem(title = it.title, href = it.href, chapterIndex = it.index, level = 0) }
            }
            val finalToc = groupFlatTocIntoVolumes(rawFinalToc)

            ParsedBook(
                bookId = bookId,
                title = title,
                author = author,
                language = language,
                description = description,
                publisher = publisher,
                isbn = isbn,
                coverPath = coverPath,
                rootDir = destDir.absolutePath,
                spine = namedSpine,
                toc = finalToc,
                totalCharCount = totalChars,
                isVerticalDefault = isVerticalDefault,
                originType = originType
            )
        }

        private fun scanFallbackHtmlSpine(destDir: File): List<ChapterMeta> {
            val allHtml = destDir.walkTopDown()
                .filter { it.isFile && it.extension.lowercase(Locale.ROOT) in HTML_EXTENSIONS }
                .sortedWith(compareBy { naturalSortKey(relativePath(destDir, it)) })
                .toList()
            if (allHtml.isEmpty()) return emptyList()

            val nonNav = allHtml.filterNot { it.name.lowercase(Locale.ROOT) in NAV_FILE_NAMES }
            val chosen = if (nonNav.isNotEmpty()) nonNav else allHtml
            return chosen.mapIndexed { idx, file ->
                val chars = estimateTextLength(file)
                val title = extractHeadingTitleFromXhtml(file) ?: file.nameWithoutExtension.ifBlank { "第${idx + 1}章" }
                ChapterMeta(
                    index = idx,
                    id = "fallback_ch_$idx",
                    title = title,
                    href = relativePath(destDir, file),
                    filePath = file.absolutePath,
                    charCount = chars,
                    wordCount = chars,
                    mediaType = "application/xhtml+xml"
                )
            }
        }

        private fun naturalSortKey(path: String): String {
            return path.lowercase(Locale.ROOT).replace(Regex("""\d+""")) { m ->
                m.value.padStart(10, '0')
            }
        }

        fun hasContentDrmEncryption(destDir: File): Boolean {
            val encFile = findFileIgnoringCase(destDir, "META-INF/encryption.xml") ?: return false
            if (!encFile.exists() || !encFile.isFile) return false
            val doc = runCatching {
                Jsoup.parse(readSmartText(encFile), "", Parser.xmlParser())
            }.getOrNull() ?: return false

            val encryptedDataList = doc.findDescendantsByLocalName("EncryptedData")
            for (ed in encryptedDataList) {
                val methodAlg = ed.findFirstDescendantByLocalName("EncryptionMethod")
                    ?.attrIgnoringNs("Algorithm")
                    ?.lowercase(Locale.ROOT)
                    .orEmpty()
                val cipherUri = ed.findFirstDescendantByLocalName("CipherReference")
                    ?.attrIgnoringNs("URI")
                    ?.lowercase(Locale.ROOT)
                    .orEmpty()

                val isFontObfuscation = methodAlg.contains("font-obfuscation") ||
                    methodAlg.contains("embedding") ||
                    cipherUri.endsWith(".ttf") ||
                    cipherUri.endsWith(".otf") ||
                    cipherUri.endsWith(".woff") ||
                    cipherUri.endsWith(".woff2")
                if (!isFontObfuscation) {
                    return true
                }
            }
            return false
        }

        fun parseChapterFile(chapterMeta: ChapterMeta, bookRootDir: File): Result<ChapterContent> = runCatching {
            val file = File(chapterMeta.filePath).let {
                if (it.exists()) it else resolveSafeFile(bookRootDir, chapterMeta.href, bookRootDir) ?: File(bookRootDir, chapterMeta.href)
            }
            if (!file.exists()) {
                throw IllegalStateException("章节文件不存在: ${chapterMeta.filePath}")
            }
            if (chapterMeta.mediaType == "text/plain") {
                val (text, _) = TxtParser.decodeFile(file)
                return@runCatching TxtParser.toChapterContent(chapterMeta.index, chapterMeta.title, text)
            }
            val html = readSmartText(file)
            parseXhtmlToChapter(
                html = html,
                chapterIndex = chapterMeta.index,
                fallbackTitle = chapterMeta.title,
                xhtmlDir = file.parentFile ?: bookRootDir,
                bookRootDir = bookRootDir
            )
        }

        fun parseXhtmlToChapter(
            html: String,
            chapterIndex: Int,
            fallbackTitle: String,
            xhtmlDir: File,
            bookRootDir: File
        ): ChapterContent {
            val doc: Document = Jsoup.parse(html)
            val docTitle = doc.title().trim().takeIf { it.isNotEmpty() }
            val body = doc.body() ?: return ChapterContent(chapterIndex, fallbackTitle, emptyList(), "")

            // 解析本地 CSS 样式表（支持 display:none / text-align / font-weight / font-style）
            val cssRules = loadCssRules(doc, xhtmlDir, bookRootDir)

            // 移除非正文节点
            body.select("script, style, meta, link").remove()

            val blocks = mutableListOf<ChapterBlock>()
            val footnotes = mutableListOf<ChapterBlock.FootnoteBlock>()
            val plain = StringBuilder()
            var detectedHeadingTitle: String? = null
            var isFirstParagraph = true

            fun appendPlain(text: String) {
                if (text.isNotEmpty()) {
                    plain.append(text).append('\n')
                }
            }

            fun resolveImageFile(src: String): File? {
                val rawClean = src.substringBefore('#').substringBefore('?').trim()
                if (rawClean.isEmpty() || rawClean.startsWith("http://") || rawClean.startsWith("https://") || rawClean.startsWith("data:")) {
                    return null
                }
                val file = resolveSafeFile(xhtmlDir, rawClean, bookRootDir)
                    ?: resolveSafeFile(bookRootDir, rawClean, bookRootDir)
                return file?.takeIf { it.exists() && it.isFile }
            }

            fun buildImageBlock(
                src: String,
                alt: String? = null,
                caption: String? = null,
                forceCover: Boolean = false
            ): ChapterBlock.ImageBlock {
                val file = resolveImageFile(src)
                val size = file?.let { ImageDimensions.probeFile(it) }
                val lowerSrc = src.lowercase(Locale.ROOT)
                val looksCover = forceCover || lowerSrc.contains("cover") || lowerSrc.contains("titlepage")
                return ChapterBlock.ImageBlock(
                    src = src,
                    resolvedPath = file?.absolutePath,
                    alt = alt?.ifEmpty { null },
                    caption = caption?.ifEmpty { null },
                    aspectRatio = size?.aspectRatio,
                    isFullBleed = looksCover,
                    isCover = looksCover
                )
            }

            fun extractStyleHints(el: Element): CssStyleHint =
                resolveElementCssHint(el, cssRules)

            fun applyBlockStyleSpans(baseSpans: List<StyledSpan>, textLength: Int, hint: CssStyleHint): List<StyledSpan> {
                if (textLength <= 0) return baseSpans
                val extra = mutableListOf<StyledSpan>()
                if (hint.isBold == true && baseSpans.none { it.type == SpanType.BOLD && it.start == 0 && it.end >= textLength }) {
                    extra.add(StyledSpan(0, textLength, SpanType.BOLD))
                }
                if (hint.isItalic == true && baseSpans.none { it.type == SpanType.ITALIC && it.start == 0 && it.end >= textLength }) {
                    extra.add(StyledSpan(0, textLength, SpanType.ITALIC))
                }
                return if (extra.isEmpty()) baseSpans else baseSpans + extra
            }

            fun processContainer(container: Element) {
                for (child in container.childNodes()) {
                    when (child) {
                        is TextNode -> {
                            val text = collapseWhitespace(child.wholeText).trim()
                            if (text.isNotEmpty()) {
                                blocks.add(
                                    ChapterBlock.Paragraph(
                                        text = text,
                                        align = BlockAlign.JUSTIFY,
                                        isFirstInSection = isFirstParagraph
                                    )
                                )
                                appendPlain(text)
                                isFirstParagraph = false
                            }
                        }

                        is Element -> {
                            val styleHint = extractStyleHints(child)
                            if (styleHint.isHidden) {
                                continue
                            }

                            val tag = child.localTag()
                            val epubType = child.attrIgnoringNs("type").lowercase(Locale.ROOT)
                            val role = child.attr("role").lowercase(Locale.ROOT)

                            // 识别脚注块
                            if (epubType.contains("footnote") || role == "doc-footnote" ||
                                (tag == "aside" && child.id().isNotEmpty())
                            ) {
                                val (fnText, fnSpans) = extractInlineWithSpans(child)
                                if (fnText.isNotBlank()) {
                                    val label = fnText.takeWhile { it.isDigit() || it == '[' || it == ']' || it == '*' }
                                        .trim('[', ']', ' ')
                                        .ifEmpty { (footnotes.size + 1).toString() }
                                    footnotes.add(
                                        ChapterBlock.FootnoteBlock(
                                            id = child.id().ifEmpty { "fn_${footnotes.size + 1}" },
                                            label = label,
                                            text = fnText,
                                            spans = fnSpans
                                        )
                                    )
                                }
                                continue
                            }

                            when (tag) {
                                "h1", "h2", "h3", "h4", "h5", "h6" -> {
                                    val level = tag.substring(1).toIntOrNull() ?: 2
                                    val (text, spans) = extractInlineWithSpans(child)
                                    val trimmed = text.trim()
                                    if (trimmed.isNotEmpty()) {
                                        if (detectedHeadingTitle == null && level <= 2) {
                                            detectedHeadingTitle = trimmed
                                        }
                                        blocks.add(
                                            ChapterBlock.Heading(
                                                level = level,
                                                text = trimmed,
                                                spans = applyBlockStyleSpans(spans, trimmed.length, styleHint),
                                                anchorId = child.id().ifEmpty { null }
                                            )
                                        )
                                        appendPlain(trimmed)
                                        isFirstParagraph = true
                                    }
                                }

                                "p" -> {
                                    val imgs = child.select("img, image")
                                    val (text, spans) = extractInlineWithSpans(child)
                                    val trimmed = text.trim()
                                    if (imgs.isNotEmpty() && trimmed.isEmpty()) {
                                        for (img in imgs) {
                                            val src = img.attr("src").ifEmpty {
                                                img.attr("xlink:href").ifEmpty { img.attr("href") }
                                            }
                                            if (src.isNotBlank()) {
                                                blocks.add(buildImageBlock(src = src, alt = img.attr("alt")))
                                            }
                                        }
                                    } else if (trimmed.isNotEmpty()) {
                                        val align = styleHint.align ?: parseAlign(child)
                                        blocks.add(
                                            ChapterBlock.Paragraph(
                                                text = trimmed,
                                                spans = applyBlockStyleSpans(spans, trimmed.length, styleHint),
                                                align = align,
                                                isFirstInSection = isFirstParagraph,
                                                cssClass = child.className().ifEmpty { null }
                                            )
                                        )
                                        appendPlain(trimmed)
                                        isFirstParagraph = false
                                        for (img in imgs) {
                                            val src = img.attr("src").ifEmpty {
                                                img.attr("xlink:href").ifEmpty { img.attr("href") }
                                            }
                                            if (src.isNotBlank()) {
                                                blocks.add(buildImageBlock(src = src, alt = img.attr("alt")))
                                            }
                                        }
                                    }
                                }

                                "table" -> {
                                    for (tr in child.select("tr")) {
                                        val rowText = tr.select("th, td")
                                            .map { it.text().trim() }
                                            .filter { it.isNotEmpty() }
                                            .joinToString("  ")
                                        if (rowText.isNotEmpty()) {
                                            blocks.add(
                                                ChapterBlock.Paragraph(
                                                    text = rowText,
                                                    align = BlockAlign.START,
                                                    indentEm = 0f
                                                )
                                            )
                                            appendPlain(rowText)
                                        }
                                    }
                                    isFirstParagraph = false
                                }

                                "blockquote" -> {
                                    val (text, spans) = extractInlineWithSpans(child)
                                    val trimmed = text.trim()
                                    if (trimmed.isNotEmpty()) {
                                        blocks.add(
                                            ChapterBlock.BlockQuote(
                                                text = trimmed,
                                                spans = applyBlockStyleSpans(spans, trimmed.length, styleHint)
                                            )
                                        )
                                        appendPlain(trimmed)
                                        isFirstParagraph = false
                                    }
                                }

                                "pre" -> {
                                    val codeEl = child.selectFirst("code")
                                    val code = (codeEl?.wholeText() ?: child.wholeText()).trimEnd('\n')
                                    if (code.isNotBlank()) {
                                        val lang = codeEl?.className()?.let { cls ->
                                            Regex("""language-([a-zA-Z0-9_+-]+)""").find(cls)?.groupValues?.getOrNull(1)
                                        }
                                        blocks.add(ChapterBlock.CodeBlock(code = code, language = lang))
                                        appendPlain(code)
                                        isFirstParagraph = false
                                    }
                                }

                                "hr" -> {
                                    blocks.add(ChapterBlock.Divider(style = "line"))
                                    plain.append('\n')
                                    isFirstParagraph = true
                                }

                                "ul", "ol" -> {
                                    val ordered = tag == "ol"
                                    child.children().filter { it.localTag() == "li" }
                                        .forEachIndexed { idx, li ->
                                            val marker = if (ordered) "${idx + 1}." else "•"
                                            val (text, spans) = extractInlineWithSpans(li)
                                            val trimmed = text.trim()
                                            if (trimmed.isNotEmpty()) {
                                                blocks.add(
                                                    ChapterBlock.ListItem(
                                                        marker = marker,
                                                        text = trimmed,
                                                        spans = spans,
                                                        depth = 0
                                                    )
                                                )
                                                appendPlain("$marker $trimmed")
                                            }
                                        }
                                    isFirstParagraph = false
                                }

                                "figure" -> {
                                    val img = child.selectFirst("img, image")
                                    val caption = child.selectFirst("figcaption")?.text()?.trim()?.ifEmpty { null }
                                    if (img != null) {
                                        val src = img.attr("src").ifEmpty {
                                            img.attr("xlink:href").ifEmpty { img.attr("href") }
                                        }
                                        if (src.isNotBlank()) {
                                            blocks.add(buildImageBlock(src = src, alt = img.attr("alt"), caption = caption))
                                        }
                                    } else {
                                        processContainer(child)
                                    }
                                }

                                "img", "image" -> {
                                    val src = child.attr("src").ifEmpty {
                                        child.attr("xlink:href").ifEmpty { child.attr("href") }
                                    }
                                    if (src.isNotBlank()) {
                                        blocks.add(buildImageBlock(src = src, alt = child.attr("alt")))
                                    }
                                }

                                "svg" -> {
                                    val img = child.selectFirst("image")
                                    if (img != null) {
                                        val src = img.attr("xlink:href").ifEmpty { img.attr("href") }
                                        if (src.isNotBlank()) {
                                            blocks.add(buildImageBlock(src = src, forceCover = true))
                                        }
                                    }
                                }

                                "div", "section", "article", "main", "header", "footer", "aside", "nav" -> {
                                    val hasBlockChildren = child.children().any { c ->
                                        c.localTag() in BLOCK_TAGS
                                    } || child.selectFirst("img, image, svg") != null
                                    if (hasBlockChildren) {
                                        processContainer(child)
                                    } else {
                                        val (text, spans) = extractInlineWithSpans(child)
                                        val trimmed = text.trim()
                                        if (trimmed.isNotEmpty()) {
                                            val align = styleHint.align ?: parseAlign(child)
                                            blocks.add(
                                                ChapterBlock.Paragraph(
                                                    text = trimmed,
                                                    spans = applyBlockStyleSpans(spans, trimmed.length, styleHint),
                                                    align = align,
                                                    isFirstInSection = isFirstParagraph
                                                )
                                            )
                                            appendPlain(trimmed)
                                            isFirstParagraph = false
                                        }
                                    }
                                }

                                else -> processContainer(child)
                            }
                        }
                    }
                }
            }

            processContainer(body)
            blocks.addAll(footnotes)

            val plainText = plain.toString().trimEnd('\n')

            // 单图且几乎无文字 -> 自动标记为封面/全屏插画页
            val contentBlocks = blocks.filter { it !is ChapterBlock.FootnoteBlock }
            val finalBlocks = if (contentBlocks.size == 1 && contentBlocks.first() is ChapterBlock.ImageBlock && plainText.length <= 24) {
                blocks.map {
                    if (it is ChapterBlock.ImageBlock) it.copy(isCover = true, isFullBleed = true) else it
                }
            } else blocks

            // 尊重有实质内容的 EPUB 目录标题，仅在目录标题为空或纯数字占位（如「第1章」）时采用正文 h1/docTitle
            val trimmedFallback = fallbackTitle.trim()
            val isGenericPlaceholder = trimmedFallback.isEmpty() ||
                trimmedFallback.matches(Regex("^(?:第\\s*\\d+\\s*[章回节]|chapter\\s*\\d+)$", RegexOption.IGNORE_CASE))
            val headingTitle = detectedHeadingTitle
            val finalTitle = when {
                !isGenericPlaceholder -> trimmedFallback
                !headingTitle.isNullOrBlank() -> headingTitle
                !docTitle.isNullOrBlank() -> docTitle
                trimmedFallback.isNotEmpty() -> trimmedFallback
                else -> "第${chapterIndex + 1}章"
            }

            return ChapterContent(
                chapterIndex = chapterIndex,
                title = finalTitle,
                blocks = finalBlocks,
                plainText = plainText,
                charCount = plainText.length
            )
        }

        private val BLOCK_TAGS = setOf(
            "p", "h1", "h2", "h3", "h4", "h5", "h6", "div", "section", "article", "table",
            "blockquote", "pre", "ul", "ol", "hr", "figure", "img", "image", "svg", "aside"
        )

        private fun extractInlineWithSpans(root: Element): Pair<String, List<StyledSpan>> {
            val sb = StringBuilder()
            val spans = mutableListOf<StyledSpan>()

            fun walk(node: Node) {
                when (node) {
                    is TextNode -> {
                        val normalized = collapseWhitespace(node.wholeText)
                        if (normalized.isNotEmpty()) {
                            val toAppend = if (sb.isEmpty()) normalized.trimStart() else normalized
                            if (toAppend.isNotEmpty()) {
                                sb.append(toAppend)
                            }
                        }
                    }

                    is Element -> {
                        val tag = node.localTag()
                        if (tag == "img" || tag == "image" || tag == "script" || tag == "style") return
                        if (tag == "br") {
                            sb.append('\n')
                            return
                        }
                        val start = sb.length
                        for (child in node.childNodes()) {
                            walk(child)
                        }
                        val end = sb.length
                        if (end <= start) return

                        when (tag) {
                            "b", "strong" -> spans.add(StyledSpan(start, end, SpanType.BOLD))
                            "i", "em", "cite" -> spans.add(StyledSpan(start, end, SpanType.ITALIC))
                            "u", "ins" -> spans.add(StyledSpan(start, end, SpanType.UNDERLINE))
                            "s", "del", "strike" -> spans.add(StyledSpan(start, end, SpanType.STRIKETHROUGH))
                            "sup" -> spans.add(StyledSpan(start, end, SpanType.SUPERSCRIPT))
                            "sub" -> spans.add(StyledSpan(start, end, SpanType.SUBSCRIPT))
                            "code", "kbd", "tt" -> spans.add(StyledSpan(start, end, SpanType.CODE))
                            "mark" -> spans.add(StyledSpan(start, end, SpanType.HIGHLIGHT))
                            "a" -> {
                                val href = node.attr("href").ifEmpty { null }
                                val epubType = node.attrIgnoringNs("type").lowercase(Locale.ROOT)
                                val role = node.attr("role").lowercase(Locale.ROOT)
                                val isFootnote = epubType.contains("noteref") || role == "doc-noteref" ||
                                    node.className().contains("footnote", ignoreCase = true) ||
                                    node.className().contains("duokan-footnote", ignoreCase = true)
                                spans.add(
                                    StyledSpan(
                                        start,
                                        end,
                                        if (isFootnote) SpanType.FOOTNOTE_REF else SpanType.LINK,
                                        payload = href
                                    )
                                )
                            }
                        }
                    }
                }
            }

            for (child in root.childNodes()) {
                walk(child)
            }
            val raw = sb.toString()
            val trimmedEnd = raw.trimEnd()
            val finalSpans = if (trimmedEnd.length < raw.length) {
                spans.mapNotNull { span ->
                    val clampedEnd = minOf(span.end, trimmedEnd.length)
                    if (span.start < clampedEnd) span.copy(end = clampedEnd) else null
                }
            } else spans
            return trimmedEnd to finalSpans
        }

        private fun parseAlign(el: Element): BlockAlign {
            val style = el.attr("style").lowercase(Locale.ROOT)
            val cls = el.className().lowercase(Locale.ROOT)
            return when {
                style.contains("text-align:center") || style.contains("text-align: center") || cls.contains("center") -> BlockAlign.CENTER
                style.contains("text-align:right") || style.contains("text-align: right") || cls.contains("right") -> BlockAlign.END
                style.contains("text-align:left") || style.contains("text-align: left") -> BlockAlign.START
                else -> BlockAlign.JUSTIFY
            }
        }

        private fun collapseWhitespace(s: String): String =
            s.replace(Regex("""[\t\n\r ]+"""), " ")

        private fun parseOpfPathFromContainer(containerFile: File): String? {
            val doc = Jsoup.parse(readSmartText(containerFile), "", Parser.xmlParser())
            return doc.findFirstDescendantByLocalName("rootfile")
                ?.attrIgnoringNs("full-path")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }

        private fun findFirstOpf(dir: File): String? {
            return dir.walkTopDown()
                .firstOrNull { it.isFile && it.extension.equals("opf", ignoreCase = true) }
                ?.let { relativePath(dir, it) }
        }

        private fun firstTextByLocalName(root: Element, localName: String): String =
            root.findFirstDescendantByLocalName(localName)?.text()?.trim().orEmpty()

        private data class RawTocNode(
            val title: String,
            val targetFile: File?,
            val rawHref: String,
            val anchor: String?,
            val level: Int,
            val children: List<RawTocNode> = emptyList()
        )

        private fun parseTocRaw(
            opfDoc: Document,
            manifestItemEls: List<Element>,
            opfDir: File,
            destDir: File
        ): List<RawTocNode> {
            val navItem = manifestItemEls.firstOrNull {
                it.attrIgnoringNs("properties").split(Regex("""\s+""")).contains("nav")
            }
            if (navItem != null) {
                val rawHref = navItem.attrIgnoringNs("href")
                val navFile = resolveSafeFile(opfDir, rawHref, destDir)
                    ?: resolveSafeFile(opfDir, decodePath(rawHref), destDir)
                if (navFile != null && navFile.exists()) {
                    val nodes = parseNavXhtml(navFile, destDir)
                    if (nodes.isNotEmpty()) return nodes
                }
            }

            val spineTocId = opfDoc.findFirstDescendantByLocalName("spine")?.attrIgnoringNs("toc")?.trim()
            val ncxItem = (if (!spineTocId.isNullOrEmpty()) {
                manifestItemEls.firstOrNull { it.attrIgnoringNs("id") == spineTocId }
            } else null) ?: manifestItemEls.firstOrNull {
                it.attrIgnoringNs("media-type").equals("application/x-dtbncx+xml", ignoreCase = true)
            }
            if (ncxItem != null) {
                val rawHref = ncxItem.attrIgnoringNs("href")
                val ncxFile = resolveSafeFile(opfDir, rawHref, destDir)
                    ?: resolveSafeFile(opfDir, decodePath(rawHref), destDir)
                if (ncxFile != null && ncxFile.exists()) {
                    val nodes = parseTocNcx(ncxFile, destDir)
                    if (nodes.isNotEmpty()) return nodes
                }
            }

            return emptyList()
        }

        private fun parseNavXhtml(navFile: File, destDir: File): List<RawTocNode> {
            val doc = Jsoup.parse(readSmartText(navFile))
            val navs = doc.findDescendantsByLocalName("nav")
            val nav = navs.firstOrNull { it.attrIgnoringNs("type").contains("toc", ignoreCase = true) }
                ?: navs.firstOrNull { it.attr("role").equals("doc-toc", ignoreCase = true) }
                ?: navs.firstOrNull { it.id().equals("toc", ignoreCase = true) }
                ?: navs.firstOrNull()
                ?: return emptyList()
            val ol = nav.findFirstDescendantByLocalName("ol") ?: return emptyList()
            val navDir = navFile.parentFile ?: return emptyList()

            fun parseOl(listEl: Element, level: Int): List<RawTocNode> {
                val result = mutableListOf<RawTocNode>()
                for (li in listEl.findChildrenByLocalName("li")) {
                    val a = li.findFirstChildByLocalName("a")
                        ?: li.findFirstChildByLocalName("span")?.findFirstChildByLocalName("a")
                    val childOl = li.findFirstChildByLocalName("ol")
                    val children = if (childOl != null) parseOl(childOl, level + 1) else emptyList()
                    val title = a?.text()?.trim()
                        ?: li.findFirstChildByLocalName("span")?.text()?.trim()
                        ?: ""
                    val href = a?.attr("href")?.trim().orEmpty()
                    val cleanHref = href.substringBefore('#')
                    val anchor = href.substringAfter('#', "").ifEmpty { null }
                    val target = if (cleanHref.isNotEmpty()) {
                        resolveSafeFile(navDir, cleanHref, destDir)
                            ?: resolveSafeFile(navDir, decodePath(cleanHref), destDir)
                    } else null
                    if (title.isNotEmpty() || children.isNotEmpty()) {
                        result.add(
                            RawTocNode(
                                title = title.ifEmpty { "章节" },
                                targetFile = target,
                                rawHref = href,
                                anchor = anchor,
                                level = level,
                                children = children
                            )
                        )
                    }
                }
                return result
            }

            return parseOl(ol, 0)
        }

        private fun parseTocNcx(ncxFile: File, destDir: File): List<RawTocNode> {
            val doc = Jsoup.parse(readSmartText(ncxFile), "", Parser.xmlParser())
            val navMap = doc.findFirstDescendantByLocalName("navMap") ?: return emptyList()
            val ncxDir = ncxFile.parentFile ?: return emptyList()

            fun parseNavPoints(parent: Element, level: Int): List<RawTocNode> {
                val result = mutableListOf<RawTocNode>()
                for (point in parent.findChildrenByLocalName("navPoint")) {
                    val navLabel = point.findFirstChildByLocalName("navLabel")
                    val title = navLabel?.findFirstChildByLocalName("text")?.text()?.trim().orEmpty()
                    val src = point.findFirstChildByLocalName("content")?.attrIgnoringNs("src")?.trim().orEmpty()
                    val cleanSrc = src.substringBefore('#')
                    val anchor = src.substringAfter('#', "").ifEmpty { null }
                    val target = if (cleanSrc.isNotEmpty()) {
                        resolveSafeFile(ncxDir, cleanSrc, destDir)
                            ?: resolveSafeFile(ncxDir, decodePath(cleanSrc), destDir)
                    } else null
                    val children = parseNavPoints(point, level + 1)
                    if (title.isNotEmpty() || children.isNotEmpty()) {
                        result.add(
                            RawTocNode(
                                title = title.ifEmpty { "章节" },
                                targetFile = target,
                                rawHref = src,
                                anchor = anchor,
                                level = level,
                                children = children
                            )
                        )
                    }
                }
                return result
            }

            return parseNavPoints(navMap, 0)
        }

        private fun resolveTocChapterIndices(
            nodes: List<RawTocNode>,
            filePathToChapterIndex: Map<String, Int>,
            destDir: File
        ): List<TocItem> {
            var lastKnownIndex = 0

            fun findFirstDescendantChapterIndex(node: RawTocNode): Int? {
                node.targetFile?.let { filePathToChapterIndex[it.canonicalPath] }?.let { return it }
                for (child in node.children) {
                    findFirstDescendantChapterIndex(child)?.let { return it }
                }
                return null
            }

            fun convert(list: List<RawTocNode>): List<TocItem> = list.map { node ->
                val resolvedIdx = node.targetFile?.let { filePathToChapterIndex[it.canonicalPath] }
                    ?: findFirstDescendantChapterIndex(node)
                val idx = resolvedIdx ?: lastKnownIndex
                if (resolvedIdx != null) lastKnownIndex = resolvedIdx
                val relHref = node.targetFile?.takeIf { it.exists() }?.let { relativePath(destDir, it) } ?: node.rawHref
                TocItem(
                    title = node.title,
                    href = relHref,
                    chapterIndex = idx,
                    anchor = node.anchor,
                    level = node.level,
                    children = convert(node.children)
                )
            }
            return convert(nodes)
        }

        private val VOLUME_TITLE_REGEX = Regex(
            """^\s*(?:第[一二三四五六七八九十百千万两〇0-9]+[卷册部篇]|卷[一二三四五六七八九十百千万两〇0-9]+)(?:\s|：|:|·|、|$).*"""
        )

        /**
         * 若原始目录为扁平列表且包含明显分卷/分册标题（如“第一卷”“卷二”“第3册”），
         * 自动归组为二层分册树，保留所有章节顺序与跳转索引。
         */
        fun groupFlatTocIntoVolumes(toc: List<TocItem>): List<TocItem> {
            if (toc.isEmpty() || toc.any { it.children.isNotEmpty() || it.level > 0 }) {
                return toc
            }
            val volumeIndices = toc.indices.filter { VOLUME_TITLE_REGEX.matches(toc[it].title.trim()) }
            if (volumeIndices.isEmpty() || volumeIndices.size == toc.size) {
                return toc
            }

            val grouped = mutableListOf<TocItem>()
            // 首个分卷标题前的序章/楔子等节点保持顶层
            val firstVolIdx = volumeIndices.first()
            for (i in 0 until firstVolIdx) {
                grouped.add(toc[i])
            }
            for (pos in volumeIndices.indices) {
                val volIdx = volumeIndices[pos]
                val nextVolIdx = if (pos + 1 < volumeIndices.size) volumeIndices[pos + 1] else toc.size
                val volNode = toc[volIdx]
                val children = if (volIdx + 1 < nextVolIdx) {
                    toc.subList(volIdx + 1, nextVolIdx).map { it.copy(level = 1) }
                } else {
                    emptyList()
                }
                grouped.add(
                    volNode.copy(
                        level = 0,
                        children = children
                    )
                )
            }
            return grouped
        }

        private data class CssStyleHint(
            val align: BlockAlign? = null,
            val isBold: Boolean? = null,
            val isItalic: Boolean? = null,
            val isHidden: Boolean = false
        ) {
            fun merge(other: CssStyleHint): CssStyleHint = CssStyleHint(
                align = other.align ?: align,
                isBold = other.isBold ?: isBold,
                isItalic = other.isItalic ?: isItalic,
                isHidden = isHidden || other.isHidden
            )
        }

        private fun loadCssRules(doc: Document, xhtmlDir: File, bookRootDir: File): Map<String, CssStyleHint> {
            val rawCss = StringBuilder()
            // 1. 内联 <style> 标签
            doc.select("style").forEach { styleEl ->
                rawCss.append(styleEl.data()).append('\n')
            }
            // 2. 外部 <link rel="stylesheet" href="...">
            doc.select("link[rel~=stylesheet], link[type=text/css]").forEach { linkEl ->
                val href = linkEl.attr("href").trim().substringBefore('#').substringBefore('?')
                if (href.isNotEmpty() && !href.startsWith("http")) {
                    val cssFile = resolveSafeFile(xhtmlDir, href, bookRootDir)
                        ?: resolveSafeFile(bookRootDir, href, bookRootDir)
                    if (cssFile != null && cssFile.exists() && cssFile.isFile && cssFile.length() < 512 * 1024) {
                        runCatching { rawCss.append(readSmartText(cssFile)).append('\n') }
                    }
                }
            }
            if (rawCss.isEmpty()) return emptyMap()
            return parseSimpleCss(rawCss.toString())
        }

        private fun parseSimpleCss(css: String): Map<String, CssStyleHint> {
            val cleaned = css.replace(Regex("""/\*[\s\S]*?\*/"""), "")
            val rules = mutableMapOf<String, CssStyleHint>()
            val blockRegex = Regex("""([^{}]+)\{([^{}]*)\}""")
            for (match in blockRegex.findAll(cleaned)) {
                val selectorsRaw = match.groupValues[1].trim()
                val declsRaw = match.groupValues[2].trim()
                if (selectorsRaw.startsWith("@") || declsRaw.isEmpty()) continue
                val hint = parseCssDeclarations(declsRaw)
                if (hint.align == null && hint.isBold == null && hint.isItalic == null && !hint.isHidden) continue
                for (sel in selectorsRaw.split(',')) {
                    val normalized = sel.trim().lowercase(Locale.ROOT)
                    if (normalized.isEmpty()) continue
                    val prev = rules[normalized]
                    rules[normalized] = if (prev == null) hint else prev.merge(hint)
                }
            }
            return rules
        }

        private fun parseCssDeclarations(decls: String): CssStyleHint {
            var align: BlockAlign? = null
            var isBold: Boolean? = null
            var isItalic: Boolean? = null
            var isHidden = false
            for (decl in decls.split(';')) {
                val colon = decl.indexOf(':')
                if (colon <= 0) continue
                val prop = decl.substring(0, colon).trim().lowercase(Locale.ROOT)
                val value = decl.substring(colon + 1).trim().lowercase(Locale.ROOT).replace("!important", "").trim()
                when (prop) {
                    "text-align" -> align = when (value) {
                        "center" -> BlockAlign.CENTER
                        "right", "end" -> BlockAlign.END
                        "left", "start" -> BlockAlign.START
                        "justify" -> BlockAlign.JUSTIFY
                        else -> align
                    }
                    "font-weight" -> {
                        val num = value.toIntOrNull()
                        isBold = when {
                            value == "bold" || value == "bolder" || (num != null && num >= 600) -> true
                            value == "normal" || (num != null && num < 600) -> false
                            else -> isBold
                        }
                    }
                    "font-style" -> isItalic = when (value) {
                        "italic", "oblique" -> true
                        "normal" -> false
                        else -> isItalic
                    }
                    "display" -> if (value == "none") isHidden = true
                }
            }
            return CssStyleHint(align = align, isBold = isBold, isItalic = isItalic, isHidden = isHidden)
        }

        private fun resolveElementCssHint(el: Element, cssRules: Map<String, CssStyleHint>): CssStyleHint {
            var merged = CssStyleHint()
            if (cssRules.isNotEmpty()) {
                val tag = el.localTag()
                cssRules[tag]?.let { merged = merged.merge(it) }
                for (cls in el.classNames()) {
                    val c = cls.lowercase(Locale.ROOT)
                    cssRules[".$c"]?.let { merged = merged.merge(it) }
                    cssRules["$tag.$c"]?.let { merged = merged.merge(it) }
                }
                val id = el.id().lowercase(Locale.ROOT)
                if (id.isNotEmpty()) {
                    cssRules["#$id"]?.let { merged = merged.merge(it) }
                    cssRules["$tag#$id"]?.let { merged = merged.merge(it) }
                }
            }
            val inlineStyle = el.attr("style")
            if (inlineStyle.isNotBlank()) {
                merged = merged.merge(parseCssDeclarations(inlineStyle))
            }
            return merged
        }

        private fun isBlankPlaceholderXhtml(file: File): Boolean {
            return runCatching {
                val doc = Jsoup.parse(readSmartText(file))
                val body = doc.body() ?: return@runCatching true
                if (body.select("img, image, svg, table, hr").isNotEmpty()) return@runCatching false
                body.text().replace(Regex("""[\s\u00A0\u3000]+"""), "").isEmpty()
            }.getOrDefault(false)
        }

        private fun extractHeadingTitleFromXhtml(file: File): String? {
            return runCatching {
                val doc = Jsoup.parse(readSmartText(file))
                doc.selectFirst("h1, h2, title")?.text()?.trim()?.takeIf { it.isNotEmpty() && it.length <= 80 }
            }.getOrNull()
        }

        private fun estimateTextLength(file: File): Int {
            return runCatching {
                readSmartText(file).replace(Regex("""<[^>]+>"""), "").trim().length
            }.getOrDefault(0)
        }

        /**
         * 智能文本读取：自动剥离 UTF-8/UTF-16 BOM；若非法 UTF-8 字节则自动回退 GB18030。
         */
        fun readSmartText(file: File): String {
            val bytes = file.readBytes()
            if (bytes.isEmpty()) return ""

            // BOM 识别
            if (bytes.size >= 3 &&
                bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
            ) {
                return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            }
            if (bytes.size >= 2) {
                if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
                    return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
                }
                if (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
                    return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
                }
            }

            // 严格 UTF-8 校验
            val utf8Decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            return try {
                utf8Decoder.decode(ByteBuffer.wrap(bytes)).toString()
            } catch (_: CharacterCodingException) {
                val gb = runCatching { Charset.forName("GB18030") }.getOrDefault(Charsets.UTF_8)
                String(bytes, gb)
            }
        }

        /**
         * 加固解压：
         * 1. 优先 `ZipFile(zipFile, UTF_8)`（按 Central Directory 兼容 Data Descriptor）；
         * 2. 若字符编码或格式异常，回退 `ZipFile(zipFile, GB18030)`；
         * 3. 仍失败则兜底 `ZipInputStream(..., GB18030)`；
         * 4. 单个损坏条目跳过不拖垮整本；严格防御 Zip Slip。
         */
        internal fun unzipSafely(zipFile: File, destDir: File) {
            val utf8Result = runCatching { unzipWithZipFile(zipFile, destDir, Charsets.UTF_8) }
            if (utf8Result.isSuccess && utf8Result.getOrDefault(0) > 0) {
                return
            }

            val gb18030 = runCatching { Charset.forName("GB18030") }.getOrDefault(Charsets.UTF_8)
            val errUtf8 = utf8Result.exceptionOrNull()
            if (errUtf8 != null) {
                safeLogError("UTF-8 ZipFile 解压失败，回退 GB18030: ${errUtf8.message}")
            }

            val gbResult = runCatching {
                cleanDirectory(destDir)
                unzipWithZipFile(zipFile, destDir, gb18030)
            }
            if (gbResult.isSuccess && gbResult.getOrDefault(0) > 0) {
                return
            }

            val errGb = gbResult.exceptionOrNull()
            if (errGb != null) {
                safeLogError("GB18030 ZipFile 解压失败，兜底 ZipInputStream: ${errGb.message}")
            }

            cleanDirectory(destDir)
            val streamCount = unzipWithZipInputStream(zipFile, destDir, gb18030)
            if (streamCount == 0) {
                throw ZipException("无法从 EPUB 压缩包解压出任何有效文件")
            }
        }

        private fun unzipWithZipFile(zipFile: File, destDir: File, charset: Charset): Int {
            val destCanonical = destDir.canonicalPath.trimEnd(File.separatorChar)
            val destPrefix = destCanonical + File.separator
            var extractedCount = 0
            val buffer = ByteArray(16 * 1024)

            ZipFile(zipFile, charset).use { zf ->
                val entriesList = zf.entries().toList()
                // 若按 UTF-8 读取时出现 replacement character，说明压缩包可能是 GB18030 编码文件名，主动抛异常触发回退
                if (charset == Charsets.UTF_8 && entriesList.any { it.name.contains('\uFFFD') }) {
                    throw IllegalArgumentException("ZIP 条目名包含非法 UTF-8 字节")
                }
                for (entry in entriesList) {
                    val name = entry.name.replace('\\', '/')
                    if (hasUnsafePathSegment(name)) continue
                    val outFile = File(destDir, name)
                    val outCanonical = runCatching { outFile.canonicalPath }.getOrNull() ?: continue
                    if (outCanonical != destCanonical && !outCanonical.startsWith(destPrefix)) continue

                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        val ok = runCatching {
                            outFile.parentFile?.mkdirs()
                            zf.getInputStream(entry).use { ins ->
                                FileOutputStream(outFile).use { fos ->
                                    var read: Int
                                    while (ins.read(buffer).also { read = it } != -1) {
                                        fos.write(buffer, 0, read)
                                    }
                                }
                            }
                            true
                        }.getOrElse { ex ->
                            safeLogError("跳过损坏 ZIP 条目: $name (${ex.message})")
                            outFile.delete()
                            false
                        }
                        if (ok) extractedCount++
                    }
                }
            }
            return extractedCount
        }

        private fun unzipWithZipInputStream(zipFile: File, destDir: File, charset: Charset): Int {
            val destCanonical = destDir.canonicalPath.trimEnd(File.separatorChar)
            val destPrefix = destCanonical + File.separator
            var extractedCount = 0
            val buffer = ByteArray(16 * 1024)

            ZipInputStream(BufferedInputStream(FileInputStream(zipFile)), charset).use { zis ->
                while (true) {
                    val entry = runCatching { zis.nextEntry }.getOrNull() ?: break
                    val name = entry.name.replace('\\', '/')
                    if (hasUnsafePathSegment(name)) {
                        runCatching { zis.closeEntry() }
                        continue
                    }
                    val outFile = File(destDir, name)
                    val outCanonical = runCatching { outFile.canonicalPath }.getOrNull()
                    if (outCanonical == null || (outCanonical != destCanonical && !outCanonical.startsWith(destPrefix))) {
                        runCatching { zis.closeEntry() }
                        continue
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        val ok = runCatching {
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { fos ->
                                var read: Int
                                while (zis.read(buffer).also { read = it } != -1) {
                                    fos.write(buffer, 0, read)
                                }
                            }
                            true
                        }.getOrElse { ex ->
                            safeLogError("ZipInputStream 跳过损坏条目: $name (${ex.message})")
                            outFile.delete()
                            false
                        }
                        if (ok) extractedCount++
                    }
                    runCatching { zis.closeEntry() }
                }
            }
            return extractedCount
        }

        private fun hasUnsafePathSegment(path: String): Boolean {
            if (path.startsWith("/") || path.contains(':')) return true
            return path.split('/').any { it == ".." }
        }

        private fun cleanDirectory(dir: File) {
            dir.listFiles()?.forEach { child ->
                if (child.isDirectory) child.deleteRecursively() else child.delete()
            }
        }

        /**
         * 安全路径解析，带 URL 解码（保留 `+` 号）与大小写不敏感容错查找。
         */
        private fun resolveSafeFile(baseDir: File, relativeHref: String, rootLimitDir: File? = null): File? {
            val rawClean = relativeHref.trim().replace('\\', '/')
            if (rawClean.isEmpty()) return null
            val limit = (rootLimitDir ?: baseDir.parentFile ?: baseDir).canonicalFile
            val limitPath = limit.path
            val limitPrefix = limitPath.trimEnd(File.separatorChar) + File.separator

            fun checkWithinLimit(file: File): File? {
                val canonical = runCatching { file.canonicalFile }.getOrNull() ?: return null
                val path = canonical.path
                return if (path == limitPath || path.startsWith(limitPrefix)) canonical else null
            }

            // 1. 先按原串与 URL 解码后串精确匹配
            val decoded = decodePath(rawClean)
            val candidates = linkedSetOf(rawClean, decoded)
            for (cand in candidates) {
                val resolved = checkWithinLimit(File(baseDir, cand))
                if (resolved != null && resolved.exists()) return resolved
            }

            // 2. 容错：逐级忽略大小写 + URL 解码匹配（针对部分打包不规范的中文/空格/大写扩展名 EPUB）
            for (cand in candidates) {
                val normalized = cand.trimStart('/').removePrefix("./")
                val fuzzy = resolveFuzzyIgnoringCase(baseDir, normalized)
                if (fuzzy != null) {
                    val safe = checkWithinLimit(fuzzy)
                    if (safe != null && safe.exists()) return safe
                }
            }

            // 3. 若不存在但仍在安全边界内，返回候选规范路径（供调用方按需检查 exists）
            return checkWithinLimit(File(baseDir, decoded))
        }

        private fun resolveFuzzyIgnoringCase(baseDir: File, relativePath: String): File? {
            var current = baseDir
            val segments = relativePath.split('/').filter { it.isNotEmpty() && it != "." }
            for (seg in segments) {
                if (seg == "..") {
                    current = current.parentFile ?: return null
                    continue
                }
                val direct = File(current, seg)
                if (direct.exists()) {
                    current = direct
                    continue
                }
                val decodedSeg = decodePath(seg)
                val decodedDirect = File(current, decodedSeg)
                if (decodedDirect.exists()) {
                    current = decodedDirect
                    continue
                }
                val children = current.listFiles() ?: return null
                val matched = children.firstOrNull { child ->
                    child.name.equals(seg, ignoreCase = true) ||
                        child.name.equals(decodedSeg, ignoreCase = true) ||
                        decodePath(child.name).equals(decodedSeg, ignoreCase = true)
                } ?: return null
                current = matched
            }
            return current
        }

        private fun findFileIgnoringCase(root: File, relativePath: String): File? {
            val direct = File(root, relativePath)
            if (direct.exists()) return direct
            return resolveFuzzyIgnoringCase(root, relativePath)
        }

        private fun isInsideDirectory(root: File, target: File): Boolean {
            return runCatching {
                target.canonicalPath.startsWith(root.canonicalPath.trimEnd(File.separatorChar) + File.separator)
            }.getOrDefault(false)
        }

        private fun relativePath(root: File, file: File): String {
            val rootPath = root.canonicalPath.trimEnd(File.separatorChar) + File.separator
            val filePath = file.canonicalPath
            return if (filePath.startsWith(rootPath)) {
                filePath.removePrefix(rootPath).replace('\\', '/')
            } else {
                file.name
            }
        }

        /**
         * 安全的 URL 路径解码：先将 `+` 转为 `%2B` 防止路径中的 `+` 号被误解码为空格。
         */
        fun decodePath(raw: String): String {
            if (!raw.contains('%')) return raw
            return runCatching {
                URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
            }.getOrDefault(raw)
        }

        private fun looksLikeZip(file: File): Boolean {
            if (!file.exists() || file.length() < 4) return false
            val header = ByteArray(4)
            FileInputStream(file).use { it.read(header) }
            return header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
        }

        private fun generateBookId(file: File, name: String): String {
            val md = MessageDigest.getInstance("SHA-256")
            md.update(name.toByteArray(Charsets.UTF_8))
            md.update(file.length().toString().toByteArray(Charsets.UTF_8))
            FileInputStream(file).use { fis ->
                val buf = ByteArray(64 * 1024)
                val read = fis.read(buf)
                if (read > 0) md.update(buf, 0, read)
            }
            return md.digest().take(8).joinToString("") { "%02x".format(it) }
        }

        private fun sanitizeBookId(bookId: String): String =
            bookId.replace(Regex("""[^a-zA-Z0-9_\-]"""), "_")

        private fun safeFileName(name: String): String =
            name.replace(Regex("""[^\w.\-\u4e00-\u9fa5]"""), "_").take(80)

        /** 兼容 findCoverEntry 无泛型实现（忽略命名空间前缀） */
        private inline fun <T> Collection<T>.findCoverInternal(
            opfDoc: Document,
            getId: (T) -> String,
            getMediaType: (T) -> String,
            getProps: (T) -> String,
            getHref: (T) -> String
        ): T? {
            // 1. EPUB3 properties="cover-image"
            firstOrNull { getProps(it).split(Regex("""\s+""")).contains("cover-image") }?.let { return it }
            // 2. EPUB2 <meta name="cover" content="id"/>
            val coverId = opfDoc.findDescendantsByLocalName("meta")
                .firstOrNull { it.attrIgnoringNs("name").equals("cover", ignoreCase = true) }
                ?.attrIgnoringNs("content")
                ?.trim()
            if (!coverId.isNullOrEmpty()) {
                firstOrNull { getId(it) == coverId }?.let { return it }
            }
            // 3. guide reference type="cover"
            val guideHref = opfDoc.findFirstDescendantByLocalName("guide")
                ?.findDescendantsByLocalName("reference")
                ?.firstOrNull { it.attrIgnoringNs("type").equals("cover", ignoreCase = true) }
                ?.attrIgnoringNs("href")
                ?.trim()
            if (!guideHref.isNullOrEmpty()) {
                val decoded = decodePath(guideHref.substringBefore('#'))
                firstOrNull { getHref(it).equals(decoded, ignoreCase = true) }?.let { return it }
            }
            // 4. 图片文件名含 cover
            return firstOrNull {
                getMediaType(it).startsWith("image/") &&
                    (getId(it).contains("cover", ignoreCase = true) || getHref(it).contains("cover", ignoreCase = true))
            }
        }

        // === XML 命名空间前缀无关辅助扩展 ===

        private fun Element.localTag(): String =
            normalName().substringAfter(':')

        private fun Element.findChildrenByLocalName(localName: String): List<Element> {
            val target = localName.lowercase(Locale.ROOT)
            return children().filter { it.localTag() == target }
        }

        private fun Element.findFirstChildByLocalName(localName: String): Element? {
            val target = localName.lowercase(Locale.ROOT)
            return children().firstOrNull { it.localTag() == target }
        }

        private fun Element.findDescendantsByLocalName(localName: String): List<Element> {
            val target = localName.lowercase(Locale.ROOT)
            val result = mutableListOf<Element>()
            for (el in allElements) {
                if (el !== this && el.localTag() == target) {
                    result.add(el)
                }
            }
            return result
        }

        private fun Element.findFirstDescendantByLocalName(localName: String): Element? {
            val target = localName.lowercase(Locale.ROOT)
            for (el in allElements) {
                if (el !== this && el.localTag() == target) {
                    return el
                }
            }
            return null
        }

        private fun Element.attrIgnoringNs(localName: String): String {
            val target = localName.lowercase(Locale.ROOT)
            for (attr in attributes()) {
                val key = attr.key.lowercase(Locale.ROOT)
                if (key == target || key.substringAfter(':') == target) {
                    return attr.value
                }
            }
            return ""
        }
    }
}
