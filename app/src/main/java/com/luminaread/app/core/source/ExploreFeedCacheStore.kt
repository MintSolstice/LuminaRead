package com.luminaread.app.core.source

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

@Serializable
data class CachedExplorePayload(
    val savedAtMs: Long,
    val books: List<com.luminaread.app.core.model.OnlineBookItem> = emptyList(),
    val categories: List<CachedExploreCategory> = emptyList(),
    val activeSourceNames: List<String> = emptyList()
)

@Serializable
data class CachedExploreCategory(
    val title: String,
    val urlTemplate: String,
    val sourceUrl: String,
    val sourceName: String
) {
    fun toModel(): ExploreCategory = ExploreCategory(title, urlTemplate, sourceUrl, sourceName)
}

data class ExploreCacheLookup(
    val payload: CachedExplorePayload,
    val isFresh: Boolean
)

/**
 * 发现榜单本地 30 分钟秒开缓存（Stale-While-Revalidate）：
 * 30 分钟内直接 0ms 返回；过期时先秒显旧数据，再后台静默刷新替换。
 */
class ExploreFeedCacheStore(
    private val cacheDir: File,
    private val ttlMs: Long = DEFAULT_TTL_MS
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun read(key: String, nowMs: Long = System.currentTimeMillis()): ExploreCacheLookup? {
        val file = fileFor(key)
        if (!file.isFile) return null
        val payload = runCatching {
            json.decodeFromString<CachedExplorePayload>(file.readText(StandardCharsets.UTF_8))
        }.getOrNull() ?: return null
        val age = nowMs - payload.savedAtMs
        return ExploreCacheLookup(payload = payload, isFresh = age in 0..ttlMs)
    }

    fun write(key: String, payload: CachedExplorePayload) {
        runCatching {
            if (!cacheDir.exists()) cacheDir.mkdirs()
            fileFor(key).writeText(json.encodeToString(payload), StandardCharsets.UTF_8)
        }
    }

    fun clear() {
        runCatching {
            cacheDir.listFiles()?.forEach { it.delete() }
        }
    }

    private fun fileFor(key: String): File {
        val digest = MessageDigest.getInstance("SHA-1")
            .digest(key.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(cacheDir, "$digest.json")
    }

    companion object {
        const val DEFAULT_TTL_MS: Long = 30 * 60 * 1000L
    }
}
