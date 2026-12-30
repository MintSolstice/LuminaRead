package com.luminaread.app.core.source

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.luminaread.app.core.epub.EpubPackager
import com.luminaread.app.core.epub.EpubParser
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.core.model.OnlineBookItem
import com.luminaread.app.core.model.OnlineChapterItem
import com.luminaread.app.core.reader.TextPurifierAndFormatter
import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.data.db.ChapterCacheDao
import com.luminaread.app.data.db.ReplaceRuleEntity
import com.luminaread.app.data.prefs.TextLayoutPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream

/**
 * 将书籍一键导出至系统公开 `Download/LuminaRead/` 目录（系统文件管理器可见，支持 EPUB 与净化 TXT）。
 */
object PublicBookExporter {

    private fun sanitizeName(raw: String): String =
        raw.replace(Regex("""[^\w\-\u4e00-\u9fa5]"""), "_").take(50).ifBlank { "LuminaBook" }

    suspend fun exportBookToDownloads(
        context: Context,
        book: BookEntity,
        asTxt: Boolean,
        chapterCacheDao: ChapterCacheDao,
        epubParser: EpubParser,
        rules: List<ReplaceRuleEntity>,
        purifyEnabled: Boolean,
        smartTypesetting: Boolean,
        preset: TextLayoutPreset
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val safeTitle = sanitizeName(book.title)
            val ext = if (asTxt) "txt" else "epub"
            val mime = if (asTxt) "text/plain" else "application/epub+zip"
            val fileName = "${safeTitle}.${ext}"

            // 1. 优先复用已有打包好的本地 EPUB 文件
            if (!asTxt && book.originType == BookOriginType.LOCAL_EPUB.name) {
                val existingEpub = findExistingEpubFile(context, book)
                if (existingEpub != null && existingEpub.isFile) {
                    val savedPath = writeStreamToPublicDownloads(context, fileName, mime) { os ->
                        FileInputStream(existingEpub).use { it.copyTo(os) }
                    }
                    return@runCatching savedPath
                }
            }

            // 2. 收集章节内容（在线书读离线缓存；本地书读解析器）
            val chapterPairs = mutableListOf<Pair<OnlineChapterItem, String>>()
            if (book.originType == BookOriginType.ONLINE.name || book.originType == BookOriginType.WEB_ARTICLE.name) {
                val cached = chapterCacheDao.getChaptersForBook(book.bookId)
                if (cached.isEmpty()) {
                    throw IllegalStateException("该书尚无离线缓存章节，请先执行离线缓存")
                }
                cached.forEach { c ->
                    val purified = TextPurifierAndFormatter.purifyAndFormat(
                        rawTitle = c.title,
                        rawText = c.plainText,
                        bookId = book.bookId,
                        bookTitle = book.title,
                        rules = rules,
                        purifyEnabled = purifyEnabled,
                        smartTypesettingEnabled = smartTypesetting,
                        preset = preset,
                        isOnline = true
                    )
                    chapterPairs.add(
                        OnlineChapterItem(index = c.chapterIndex, title = purified.title, url = "") to purified.text
                    )
                }
            } else {
                val parsed = epubParser.loadBookMetadata(book.bookId).getOrThrow()
                parsed.spine.forEach { ch ->
                    val content = epubParser.parseChapter(book.bookId, ch.index).getOrNull()
                    if (content != null && content.plainText.isNotBlank()) {
                        val purified = TextPurifierAndFormatter.purifyAndFormat(
                            rawTitle = content.title.ifBlank { ch.title },
                            rawText = content.plainText,
                            bookId = book.bookId,
                            bookTitle = book.title,
                            rules = rules,
                            purifyEnabled = purifyEnabled,
                            smartTypesettingEnabled = smartTypesetting,
                            preset = preset,
                            isOnline = false
                        )
                        chapterPairs.add(
                            OnlineChapterItem(index = ch.index, title = purified.title, url = "") to purified.text
                        )
                    }
                }
            }

            if (chapterPairs.isEmpty()) {
                throw IllegalStateException("没有可导出的正文内容")
            }

            if (asTxt) {
                writeStreamToPublicDownloads(context, fileName, mime) { os ->
                    val writer = os.bufferedWriter(Charsets.UTF_8)
                    writer.write(book.title)
                    writer.newLine()
                    if (book.author.isNotBlank()) {
                        writer.write("作者：${book.author}")
                        writer.newLine()
                    }
                    writer.newLine()
                    chapterPairs.forEach { (ch, text) ->
                        writer.write(ch.title)
                        writer.newLine()
                        writer.newLine()
                        text.lines().forEach { line ->
                            if (line.isNotBlank()) {
                                writer.write("　　")
                                writer.write(line.trim())
                                writer.newLine()
                            }
                        }
                        writer.newLine()
                    }
                    writer.flush()
                }
            } else {
                val tempOut = File(context.cacheDir, "export_${book.bookId}_${System.currentTimeMillis()}.epub")
                val tempUnpack = File(context.cacheDir, "export_unpack_${book.bookId}_${System.currentTimeMillis()}")
                try {
                    val coverBytes = book.coverPath?.let { p ->
                        when {
                            p.startsWith("http://", ignoreCase = true) || p.startsWith("https://", ignoreCase = true) -> {
                                runCatching {
                                    val client = okhttp3.OkHttpClient.Builder()
                                        .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
                                        .readTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
                                        .build()
                                    val req = okhttp3.Request.Builder().url(p).get().build()
                                    client.newCall(req).execute().use { resp ->
                                        if (resp.isSuccessful) resp.body?.bytes()?.takeIf { it.size > 128 } else null
                                    }
                                }.getOrNull()
                            }
                            else -> {
                                val f = File(p)
                                if (f.isFile) runCatching { f.readBytes() }.getOrNull() else null
                            }
                        }
                    }
                    val fakeItem = OnlineBookItem(
                        sourceUrl = book.sourceUrl.orEmpty(),
                        sourceName = "LuminaRead",
                        bookUrl = book.onlineBookUrl ?: book.bookId,
                        name = book.title,
                        author = book.author,
                        intro = book.description,
                        coverUrl = book.coverPath
                    )
                    EpubPackager.packageToFile(
                        book = fakeItem,
                        chapters = chapterPairs,
                        coverBytes = coverBytes,
                        outputFile = tempOut,
                        extractDir = tempUnpack,
                        bookId = book.bookId
                    ).getOrThrow()

                    writeStreamToPublicDownloads(context, fileName, mime) { os ->
                        FileInputStream(tempOut).use { it.copyTo(os) }
                    }
                } finally {
                    tempOut.delete()
                    tempUnpack.deleteRecursively()
                }
            }
        }
    }

    private fun findExistingEpubFile(context: Context, book: BookEntity): File? {
        val exportsDir = File(context.filesDir, "epubs")
        if (exportsDir.isDirectory) {
            exportsDir.listFiles()?.firstOrNull { it.name.contains(book.bookId) && it.extension.equals("epub", true) }
                ?.let { return it }
        }
        val bookRoot = File(book.rootDir)
        if (bookRoot.isDirectory) {
            bookRoot.listFiles()?.firstOrNull { it.extension.equals("epub", true) }?.let { return it }
        }
        return null
    }

    private fun writeStreamToPublicDownloads(
        context: Context,
        fileName: String,
        mimeType: String,
        writer: (OutputStream) -> Unit
    ): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/LuminaRead"
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("无法创建 Download 目录导出文件")
            try {
                resolver.openOutputStream(uri)?.use(writer)
                    ?: throw IllegalStateException("无法写入导出文件流")
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Throwable) {
                resolver.delete(uri, null, null)
                throw e
            }
            "Download/LuminaRead/$fileName"
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "LuminaRead"
            ).apply { mkdirs() }
            val outFile = File(dir, fileName)
            outFile.outputStream().use(writer)
            outFile.absolutePath
        }
    }
}
