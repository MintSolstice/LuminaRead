package com.luminaread.app.core.comic

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.data.db.BookEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jsoup.Jsoup
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile

/**
 * 原生 120Hz 漫画解析与排版核心：
 * - 支持本地 `.cbz` / `.zip` 漫画包（流式按需解压单页，不爆内存）
 * - 支持本地漫画文件夹（单话或分话子目录）
 * - 支持 Legado `bookSourceType == 2` 漫画书源图片列表提取（兼容 `<img src/data-src/data-original>`、JSON/换行直链、防盗链 header）
 * - 提供平板横屏智能双页对开拼页算法（跨页宽图自动独占居中）
 */
object ComicArchiveParser {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")

    const val MANIFEST_FILE = "comic_manifest.json"
    const val ARCHIVE_FILE = "source.cbz"

    /**
     * 自然数字排序器：确保 `第2话 < 第10话`、`p2.jpg < p10.jpg`。
     */
    val naturalOrderComparator: Comparator<String> = Comparator { a, b ->
        var ia = 0
        var ib = 0
        while (ia < a.length && ib < b.length) {
            val ca = a[ia]
            val cb = b[ib]
            if (ca.isDigit() && cb.isDigit()) {
                var na = ia
                while (na < a.length && a[na].isDigit()) na++
                var nb = ib
                while (nb < b.length && b[nb].isDigit()) nb++
                val segA = a.substring(ia, na).trimStart('0').ifEmpty { "0" }
                val segB = b.substring(ib, nb).trimStart('0').ifEmpty { "0" }
                if (segA.length != segB.length) return@Comparator segA.length - segB.length
                val cmp = segA.compareTo(segB)
                if (cmp != 0) return@Comparator cmp
                ia = na
                ib = nb
            } else {
                val cmp = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (cmp != 0) return@Comparator cmp
                ia++
                ib++
            }
        }
        a.length - b.length
    }

    fun isComicFileName(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext == "cbz" || ext == "zip"
    }

    fun isImageName(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in imageExtensions && !name.startsWith("__MACOSX/") && !name.substringAfterLast('/').startsWith("._")
    }

    suspend fun importComicArchive(
        context: Context,
        sourceUri: Uri,
        originalFileName: String?
    ): Result<BookEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val baseName = originalFileName?.substringBeforeLast('.')?.trim()?.takeIf { it.isNotBlank() } ?: "未命名漫画"
            val tmpArchive = File(context.cacheDir, "comic_import_${System.nanoTime()}.cbz")
            var bookDir: File? = null
            try {
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    FileOutputStream(tmpArchive).use { out ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: error("无法读取漫画压缩包")
                if (!tmpArchive.exists() || tmpArchive.length() <= 0L) {
                    error("漫画压缩包为空")
                }

                // 基于文件名与大小 + 头尾字节生成稳定去重 bookId，重复导入不再生成双胞胎书籍
                val headSample = tmpArchive.inputStream().use { inp ->
                    val buf = ByteArray(4096)
                    val n = inp.read(buf).coerceAtLeast(0)
                    buf.copyOf(n).joinToString("") { "%02x".format(it) }.take(32)
                }
                val bookId = "comic_" + shortHash("${baseName}_${tmpArchive.length()}_$headSample")
                val targetDir = File(context.filesDir, "books/$bookId")
                val stagingDir = File(context.filesDir, "books/.staging_${bookId}_${System.nanoTime()}").apply { mkdirs() }
                bookDir = stagingDir
                val archiveFile = File(stagingDir, ARCHIVE_FILE)
                if (!tmpArchive.renameTo(archiveFile)) {
                    tmpArchive.copyTo(archiveFile, overwrite = true)
                    tmpArchive.delete()
                }

                val chapters = mutableListOf<ComicLocalChapter>()
                var coverPath: String? = null

                ZipFile(archiveFile).use { zip ->
                    val imageEntries = mutableListOf<String>()
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val e = entries.nextElement()
                        if (!e.isDirectory && isImageName(e.name)) {
                            imageEntries.add(e.name)
                        }
                    }
                    if (imageEntries.isEmpty()) {
                        error("压缩包内未找到任何图片（支持 JPG/PNG/WEBP）")
                    }

                    // 按子文件夹自动拆分话数
                    val grouped = imageEntries.groupBy { path ->
                        val norm = path.replace('\\', '/').trimStart('/')
                        if (norm.contains('/')) norm.substringBeforeLast('/') else ""
                    }
                    val sortedGroups = grouped.keys.sortedWith(naturalOrderComparator)
                    sortedGroups.forEachIndexed { chIdx, folder ->
                        val pages = grouped[folder].orEmpty().sortedWith(naturalOrderComparator)
                        val title = if (folder.isBlank()) {
                            if (sortedGroups.size == 1) "全一卷" else "第 ${chIdx + 1} 话"
                        } else {
                            folder.substringAfterLast('/')
                        }
                        chapters.add(
                            ComicLocalChapter(
                                index = chIdx,
                                title = title,
                                entryPaths = pages
                            )
                        )
                    }

                    // 抽取首张图作为封面
                    val firstEntryName = chapters.firstOrNull()?.entryPaths?.firstOrNull()
                    if (firstEntryName != null) {
                        val entry = zip.getEntry(firstEntryName)
                        if (entry != null) {
                            val ext = firstEntryName.substringAfterLast('.', "jpg").lowercase(Locale.ROOT)
                            val coverFile = File(stagingDir, "cover.$ext")
                            zip.getInputStream(entry).use { input ->
                                FileOutputStream(coverFile).use { out -> input.copyTo(out) }
                            }
                            if (coverFile.length() > 100L) coverPath = coverFile.absolutePath
                        }
                    }
                }

                if (targetDir.exists()) targetDir.deleteRecursively()
                if (!stagingDir.renameTo(targetDir)) {
                    stagingDir.copyRecursively(targetDir, overwrite = true)
                    stagingDir.deleteRecursively()
                }
                bookDir = null
                val finalCoverPath = coverPath?.replace(stagingDir.absolutePath, targetDir.absolutePath)

                val manifest = ComicManifest(
                    bookId = bookId,
                    title = baseName,
                    author = "本地漫画",
                    coverPath = finalCoverPath,
                    archiveFileName = ARCHIVE_FILE,
                    chapters = chapters
                )
                File(targetDir, MANIFEST_FILE).writeText(json.encodeToString(manifest), Charsets.UTF_8)

                val totalPages = chapters.sumOf { it.entryPaths.size }.toLong()
                BookEntity(
                    bookId = bookId,
                    title = baseName,
                    author = "本地漫画",
                    coverPath = finalCoverPath,
                    rootDir = targetDir.absolutePath,
                    sourceUri = sourceUri.toString(),
                    originType = BookOriginType.LOCAL_COMIC.name,
                    chapterCount = chapters.size,
                    totalCharCount = totalPages
                )
            } catch (t: Throwable) {
                runCatching { bookDir?.deleteRecursively() }
                throw t
            } finally {
                runCatching { if (tmpArchive.exists()) tmpArchive.delete() }
            }
        }
    }

    /**
     * 导入本地漫画文件夹（支持单话图片文件夹，或含多话子目录的整部漫画文件夹）。
     */
    suspend fun importComicFolder(
        context: Context,
        treeUri: Uri
    ): Result<BookEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootChildren = queryChildren(context, treeUri, rootDocId)
            val rootTitle = rootDocId.substringAfterLast(':').substringAfterLast('/').ifBlank { "本地漫画" }

            val subDirs = rootChildren.filter { it.isDir }.sortedWith(compareBy(naturalOrderComparator) { it.name })
            val rootImages = rootChildren.filter { !it.isDir && isImageName(it.name) }
                .sortedWith(compareBy(naturalOrderComparator) { it.name })

            val chapterBuckets = mutableListOf<Pair<String, List<DocItem>>>()
            if (rootImages.isNotEmpty()) {
                chapterBuckets.add((if (subDirs.isEmpty()) "全一卷" else "序章") to rootImages)
            }
            for (dir in subDirs) {
                val imgs = queryChildren(context, treeUri, dir.docId)
                    .filter { !it.isDir && isImageName(it.name) }
                    .sortedWith(compareBy(naturalOrderComparator) { it.name })
                if (imgs.isNotEmpty()) {
                    chapterBuckets.add(dir.name to imgs)
                }
            }
            if (chapterBuckets.isEmpty()) {
                error("所选文件夹内未找到任何图片")
            }

            // 持久化目录读取权限
            runCatching {
                resolver.takePersistableUriPermission(
                    treeUri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }

            val bookId = "comic_dir_" + shortHash(treeUri.toString())
            val bookDir = File(context.filesDir, "books/$bookId").apply { mkdirs() }
            val chapters = mutableListOf<ComicLocalChapter>()
            var coverPath: String? = null

            chapterBuckets.forEachIndexed { idx, (title, docs) ->
                val uriList = docs.map { doc ->
                    DocumentsContract.buildDocumentUriUsingTree(treeUri, doc.docId).toString()
                }
                if (coverPath == null && uriList.isNotEmpty()) {
                    val coverFile = File(bookDir, "cover.jpg")
                    runCatching {
                        resolver.openInputStream(Uri.parse(uriList.first()))?.use { input ->
                            FileOutputStream(coverFile).use { out -> input.copyTo(out) }
                        }
                        if (coverFile.length() > 100L) coverPath = coverFile.absolutePath
                    }
                }
                chapters.add(ComicLocalChapter(index = idx, title = title, entryPaths = uriList))
            }

            val manifest = ComicManifest(
                bookId = bookId,
                title = rootTitle,
                author = "本地漫画",
                coverPath = coverPath,
                archiveFileName = null,
                chapters = chapters
            )
            File(bookDir, MANIFEST_FILE).writeText(json.encodeToString(manifest), Charsets.UTF_8)

            val totalPages = chapters.sumOf { it.entryPaths.size }.toLong()
            BookEntity(
                bookId = bookId,
                title = rootTitle,
                author = "本地漫画",
                coverPath = coverPath,
                rootDir = bookDir.absolutePath,
                sourceUri = treeUri.toString(),
                originType = BookOriginType.LOCAL_COMIC.name,
                chapterCount = chapters.size,
                totalCharCount = totalPages
            )
        }
    }

    fun loadManifest(context: Context, bookId: String): ComicManifest? {
        val file = File(context.filesDir, "books/$bookId/$MANIFEST_FILE")
        if (!file.isFile) return null
        return runCatching { json.decodeFromString<ComicManifest>(file.readText(Charsets.UTF_8)) }.getOrNull()
    }

    fun saveManifest(context: Context, manifest: ComicManifest) {
        val dir = File(context.filesDir, "books/${manifest.bookId}").apply { mkdirs() }
        File(dir, MANIFEST_FILE).writeText(json.encodeToString(manifest), Charsets.UTF_8)
    }

    /**
     * 按需解压单页到本地缓存目录（仅适用于 `.cbz/.zip`），保证大包低内存占用。
     */
    suspend fun resolveLocalComicPage(
        context: Context,
        manifest: ComicManifest,
        chapterIndex: Int,
        pageIndex: Int
    ): String? = withContext(Dispatchers.IO) {
        val chapter = manifest.chapters.getOrNull(chapterIndex) ?: return@withContext null
        val entryPath = chapter.entryPaths.getOrNull(pageIndex) ?: return@withContext null
        if (entryPath.startsWith("content://") || entryPath.startsWith("file://") || entryPath.startsWith("http")) {
            return@withContext entryPath
        }
        val archiveName = manifest.archiveFileName ?: return@withContext null
        val archiveFile = File(context.filesDir, "books/${manifest.bookId}/$archiveName")
        if (!archiveFile.isFile) return@withContext null

        val ext = entryPath.substringAfterLast('.', "jpg").lowercase(Locale.ROOT)
        val cacheDir = File(context.cacheDir, "comic_pages/${manifest.bookId}/ch_$chapterIndex").apply { mkdirs() }
        val target = File(cacheDir, "p_$pageIndex.$ext")
        if (target.isFile && target.length() > 100L) return@withContext target.absolutePath

        runCatching {
            ZipFile(archiveFile).use { zip ->
                val entry = zip.getEntry(entryPath) ?: return@runCatching null
                zip.getInputStream(entry).use { input ->
                    FileOutputStream(target).use { out -> input.copyTo(out) }
                }
                target.absolutePath
            }
        }.getOrNull()
    }

    /**
     * 从 Legado 漫画书源 `ruleContent` 输出中提取全部纯图片 URL（兼容旧接口与单测）。
     */
    fun extractComicImageUrls(rawHtmlOrText: String, baseUrl: String): List<String> =
        extractComicImageRawEntries(rawHtmlOrText, baseUrl)
            .map { it.substringBefore(",{").substringBefore("@Header:").trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    /**
     * 从 Legado 漫画书源 `ruleContent` 输出中提取全部图片条目，完整保留 `,{headers}` 与 `@Header:{...}` 防盗链后缀。
     * 兼容 `<img src="url,{\"headers\":{\"Referer\":\"...\"}}">` 这种含未转义嵌套引号的真实民间规则。
     */
    fun extractComicImageRawEntries(rawHtmlOrText: String, baseUrl: String): List<String> {
        if (rawHtmlOrText.isBlank()) return emptyList()
        val found = LinkedHashSet<String>()

        if (rawHtmlOrText.contains("<img", ignoreCase = true)) {
            // 优先匹配可能包含未转义 JSON `,{...}` 的 `<img src="... ,{...}">`
            val rawAttrRe = Regex(
                """(?:data-original|data-src|data-lazy-src|src)\s*=\s*(?:"((?:https?:|//|/)[^"]*?,\{[^{}]*(?:\{[^{}]*\}[^{}]*)*\})"|'((?:https?:|//|/)[^']*?,\{[^{}]*(?:\{[^{}]*\}[^{}]*)*\})')""",
                RegexOption.IGNORE_CASE
            )
            rawAttrRe.findAll(rawHtmlOrText).forEach { m ->
                val rawVal = m.groupValues[1].ifBlank { m.groupValues[2] }.trim()
                val resolved = resolveUrl(baseUrl, rawVal)
                val checkPart = resolved.substringBefore(",{").substringBefore("@Header:")
                if (isLikelyComicImageUrl(checkPart)) found.add(resolved)
            }

            if (found.isEmpty()) {
                val doc = Jsoup.parse(rawHtmlOrText, baseUrl)
                val imgs = doc.select("img")
                for (img in imgs) {
                    val rawSrc = listOf(
                        img.attr("data-original"),
                        img.attr("data-src"),
                        img.attr("data-lazy-src"),
                        img.attr("src")
                    ).firstOrNull { it.isNotBlank() && !it.startsWith("data:image", ignoreCase = true) }
                        ?.trim() ?: continue
                    val resolved = resolveUrl(baseUrl, rawSrc)
                    val checkPart = resolved.substringBefore(",{").substringBefore("@Header:")
                    if (isLikelyComicImageUrl(checkPart)) found.add(resolved)
                }
            }
        }

        // 兜底：匹配换行/空格/JSON 中的直链图片 URL（完整保留最多两层嵌套的 ,{headers} 后缀）
        val urlRegex = Regex(
            """https?://[^\s"'<>\]\),]+?\.(?:jpg|jpeg|png|webp|gif|bmp)(?:\?[^\s"'<>\]\),]*)?(?:,\{[^{}]*(?:\{[^{}]*\}[^{}]*)*\})?""",
            RegexOption.IGNORE_CASE
        )
        if (found.isEmpty()) {
            urlRegex.findAll(rawHtmlOrText).forEach { m ->
                val raw = m.value.trim()
                if (isLikelyComicImageUrl(raw.substringBefore(",{"))) found.add(raw)
            }
        }

        // 兜底2：每行就是一条 URL（如 ruleContent 返回 `tag.img@src` 或带 `,{headers}` / `@Header:{...}` 的换行结果）
        if (found.isEmpty()) {
            rawHtmlOrText.lines().forEach { line ->
                val trimmed = line.trim()
                if (trimmed.startsWith("http://") || trimmed.startsWith("https://") || trimmed.startsWith("//") || trimmed.startsWith("/")) {
                    val resolved = resolveUrl(baseUrl, trimmed)
                    val cleanCheck = resolved.substringBefore(",{").substringBefore("@Header:")
                    if (cleanCheck.startsWith("http") && isLikelyComicImageUrl(cleanCheck)) found.add(resolved)
                }
            }
        }
        return found.toList()
    }

    /**
     * 平板横屏智能双页拼页算法（纯 JVM 可测）：
     * - 宽跨页图（`width > height * 1.08`）自动独占一屏居中；
     * - 普通竖图自动两两拼页。
     */
    fun groupIntoSpreads(
        pages: List<ComicPageImage>,
        isWideLandscape: Boolean,
        doublePageEnabled: Boolean
    ): List<ComicSpread> {
        if (!isWideLandscape || !doublePageEnabled) {
            return pages.map { ComicSpread(primaryPage = it) }
        }
        val spreads = mutableListOf<ComicSpread>()
        var i = 0
        while (i < pages.size) {
            val first = pages[i]
            val firstIsWide = first.width > 0 && first.height > 0 && first.width > first.height * 1.08f
            val second = pages.getOrNull(i + 1)
            val secondIsWide = second != null && second.width > 0 && second.height > 0 && second.width > second.height * 1.08f
            if (firstIsWide || second == null || secondIsWide) {
                spreads.add(ComicSpread(primaryPage = first))
                i += 1
            } else {
                spreads.add(ComicSpread(primaryPage = first, secondaryPage = second))
                i += 2
            }
        }
        return spreads
    }

    private fun isLikelyComicImageUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        if (lower.isBlank()) return false
        if (lower.contains("loading.gif") || lower.contains("placeholder") || lower.contains("1x1")) return false
        return lower.startsWith("http://") || lower.startsWith("https://")
    }

    private fun resolveUrl(baseUrl: String, raw: String): String {
        val trimmed = raw.trim()
        val optIdx = trimmed.indexOf(",{")
        if (optIdx > 0) {
            val urlPart = trimmed.substring(0, optIdx).trim()
            val optSuffix = trimmed.substring(optIdx)
            val resolvedPart = resolveUrl(baseUrl, urlPart)
            return if (resolvedPart.isNotBlank()) resolvedPart + optSuffix else trimmed
        }
        val hdrIdx = trimmed.indexOf("@Header:", ignoreCase = true)
        if (hdrIdx > 0) {
            val urlPart = trimmed.substring(0, hdrIdx).trim()
            val hdrSuffix = trimmed.substring(hdrIdx)
            val resolvedPart = resolveUrl(baseUrl, urlPart)
            return if (resolvedPart.isNotBlank()) resolvedPart + hdrSuffix else trimmed
        }
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        if (trimmed.startsWith("//")) return "https:$trimmed"
        return runCatching { URI(baseUrl).resolve(trimmed).toString() }.getOrDefault(trimmed)
    }

    private data class DocItem(val docId: String, val name: String, val isDir: Boolean)

    private fun queryChildren(context: Context, treeUri: Uri, parentDocId: String): List<DocItem> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val list = mutableListOf<DocItem>()
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    val id = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                    list.add(DocItem(id, name, mime == DocumentsContract.Document.MIME_TYPE_DIR))
                }
            }
        }
        return list
    }

    private fun shortHash(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { String.format(Locale.US, "%02x", it) }
    }
}
