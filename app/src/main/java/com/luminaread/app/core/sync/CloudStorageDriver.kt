package com.luminaread.app.core.sync

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 统一云存储驱动抽象（WebDAV / 百度网盘等均实现该接口）。
 */
interface CloudStorageDriver {
    val providerName: String

    suspend fun testConnection(): Result<String>
    suspend fun ensureDir(relativeDir: String)
    suspend fun list(relativeDir: String): List<CloudRemoteEntry>
    suspend fun readBytes(relativePath: String): ByteArray?
    suspend fun writeBytes(relativePath: String, bytes: ByteArray)
    suspend fun delete(relativePath: String)
}

internal fun OkHttpClient.cloneForCloudSync(): OkHttpClient =
    newBuilder()
        .callTimeout(0, TimeUnit.SECONDS)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

internal fun normalizeRelativePath(path: String): String =
    path.trim()
        .replace('\\', '/')
        .split('/')
        .filter { it.isNotBlank() && it != "." && it != ".." }
        .joinToString("/")
