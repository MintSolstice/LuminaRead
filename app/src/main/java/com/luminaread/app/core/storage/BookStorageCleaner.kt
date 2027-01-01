package com.luminaread.app.core.storage

import android.content.Context
import java.io.File

/**
 * 统一书籍本地残留文件清理器：
 * 供书架删书、批量删书与云同步远端墓碑删书共用，彻底杜绝封面、EPUB 解包与漫画缓存孤儿文件堆积。
 */
object BookStorageCleaner {

    fun purgeBookFiles(
        context: Context,
        bookId: String,
        coverPath: String? = null,
        syncKey: String? = null
    ) {
        if (bookId.isBlank()) return

        // 1. 书籍主目录（含 EPUB 解包文本/图片、导入源副本及离线 comic_cache）
        runCatching {
            val bookDir = File(context.filesDir, "books/$bookId")
            if (bookDir.exists()) bookDir.deleteRecursively()
        }

        // 2. 漫画页缓存目录
        runCatching {
            val comicCache = File(context.cacheDir, "comic_pages/$bookId")
            if (comicCache.exists()) comicCache.deleteRecursively()
        }

        // 3. 遗留 epubs 目录副本
        runCatching {
            val epubsDir = File(context.filesDir, "epubs")
            if (epubsDir.isDirectory) {
                epubsDir.listFiles()?.filter { it.name.contains(bookId) }?.forEach {
                    runCatching { it.delete() }
                }
            }
        }

        // 4. 用户自定义封面目录（filesDir/covers）
        runCatching {
            val coversDir = File(context.filesDir, "covers")
            if (coversDir.isDirectory) {
                coversDir.listFiles()?.filter { it.name.startsWith("${bookId}_") }?.forEach {
                    runCatching { it.delete() }
                }
            }
        }

        // 5. 云同步还原封面目录（filesDir/synced_covers）
        runCatching {
            val syncedCoversDir = File(context.filesDir, "synced_covers")
            if (syncedCoversDir.isDirectory) {
                val safeKeyPrefix = syncKey?.takeIf { it.isNotBlank() }?.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                syncedCoversDir.listFiles()?.forEach { f ->
                    val matchesBook = f.name.contains(bookId) ||
                        (safeKeyPrefix != null && f.name.contains(safeKeyPrefix)) ||
                        (!coverPath.isNullOrBlank() && f.absolutePath == coverPath)
                    if (matchesBook) {
                        runCatching { f.delete() }
                    }
                }
            }
        }

        // 6. 若 coverPath 指向应用私有目录内的孤儿文件，一并安全清理
        if (!coverPath.isNullOrBlank() && !coverPath.startsWith("http", ignoreCase = true)) {
            runCatching {
                val f = File(coverPath)
                val filesRoot = context.filesDir.canonicalPath
                if (f.isFile && f.canonicalPath.startsWith(filesRoot)) {
                    f.delete()
                }
            }
        }
    }
}
