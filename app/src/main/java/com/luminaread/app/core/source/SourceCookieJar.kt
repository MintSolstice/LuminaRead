package com.luminaread.app.core.source

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * 线程安全的域名级 CookieJar，在 OkHttp 请求与 Rhino `cookie` 对象之间双向共享。
 * 支持子域匹配（如 `.faloo.com` / `faloo.com` 覆盖 `b.faloo.com` 与 `wap.faloo.com`）。
 */
class SourceCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val key = baseHostKey(url.host)
        val bucket = store.computeIfAbsent(key) { mutableListOf() }
        synchronized(bucket) {
            val now = System.currentTimeMillis()
            bucket.removeAll { it.expiresAt < now }
            for (cookie in cookies) {
                bucket.removeAll {
                    it.name == cookie.name &&
                        it.domain.equals(cookie.domain, ignoreCase = true) &&
                        it.path == cookie.path
                }
                if (cookie.expiresAt >= now) {
                    bucket.add(cookie)
                }
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val results = LinkedHashMap<String, Cookie>()
        val candidateKeys = collectMatchingKeys(url.host)
        for (key in candidateKeys) {
            val bucket = store[key] ?: continue
            synchronized(bucket) {
                bucket.removeAll { it.expiresAt < now }
                for (cookie in bucket) {
                    if (cookie.matches(url)) {
                        results["${cookie.name}@${cookie.path}"] = cookie
                    }
                }
            }
        }
        return results.values.toList()
    }

    fun getCookieHeader(urlOrHost: String): String {
        val normalized = normalizeUrl(urlOrHost)
        val httpUrl = normalized?.toHttpUrlOrNull()
        val list = if (httpUrl != null) {
            loadForRequest(httpUrl)
        } else {
            val host = extractHost(urlOrHost) ?: return ""
            val now = System.currentTimeMillis()
            collectMatchingKeys(host).flatMap { key ->
                val bucket = store[key] ?: return@flatMap emptyList()
                synchronized(bucket) {
                    bucket.removeAll { it.expiresAt < now }
                    bucket.toList()
                }
            }
        }
        return list.distinctBy { it.name }.joinToString("; ") { "${it.name}=${it.value}" }
    }

    fun getCookieValue(urlOrHost: String, key: String): String {
        if (key.isBlank()) return ""
        val header = getCookieHeader(urlOrHost)
        if (header.isBlank()) return ""
        return header.split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("$key=") }
            ?.substringAfter('=')
            .orEmpty()
    }

    fun setCookieString(urlOrHost: String, cookieStr: String) {
        val raw = cookieStr.trim()
        if (raw.isEmpty()) return
        val httpUrl = normalizeUrl(urlOrHost)?.toHttpUrlOrNull() ?: return
        val hostKey = baseHostKey(httpUrl.host)
        val parsed = mutableListOf<Cookie>()
        // 兼容完整 Set-Cookie 或 `a=1; b=2` 键值对形式
        Cookie.parse(httpUrl, raw)?.let { parsed.add(it) }
        if (parsed.isEmpty() || (raw.contains(';') && !raw.contains("expires=", true) && !raw.contains("path=", true) && !raw.contains("max-age=", true))) {
            raw.split(';').forEach { part ->
                val seg = part.trim()
                val eq = seg.indexOf('=')
                if (eq > 0) {
                    val name = seg.substring(0, eq).trim()
                    val value = seg.substring(eq + 1).trim()
                    val lower = name.lowercase()
                    if (lower !in SET_COOKIE_ATTRS && name.isNotBlank()) {
                        runCatching {
                            Cookie.Builder()
                                .name(name)
                                .value(value)
                                .domain(httpUrl.host)
                                .path("/")
                                .expiresAt(System.currentTimeMillis() + DEFAULT_COOKIE_TTL_MS)
                                .build()
                        }.getOrNull()?.let { parsed.add(it) }
                    }
                }
            }
        }
        if (parsed.isEmpty()) return
        val bucket = store.computeIfAbsent(hostKey) { mutableListOf() }
        synchronized(bucket) {
            for (cookie in parsed) {
                bucket.removeAll { it.name == cookie.name && it.path == cookie.path }
                bucket.add(cookie)
            }
        }
    }

    fun removeCookie(urlOrHost: String) {
        val host = extractHost(urlOrHost) ?: return
        val baseKey = baseHostKey(host)
        store.remove(baseKey)
        store.remove(host.lowercase())
    }

    fun clearAll() {
        store.clear()
    }

    private fun collectMatchingKeys(host: String): List<String> {
        val lower = host.lowercase()
        val keys = LinkedHashSet<String>()
        keys.add(lower)
        keys.add(baseHostKey(lower))
        store.keys.forEach { k ->
            if (lower == k || lower.endsWith(".$k")) keys.add(k)
        }
        return keys.toList()
    }

    private fun normalizeUrl(urlOrHost: String): String? {
        val trimmed = urlOrHost.trim()
        if (trimmed.isEmpty()) return null
        val noTag = trimmed.substringBefore('#').substringBefore(",{").trim()
        if (noTag.isEmpty()) return null
        return when {
            noTag.startsWith("http://", true) || noTag.startsWith("https://", true) -> noTag
            noTag.startsWith("//") -> "https:$noTag"
            else -> "https://$noTag"
        }
    }

    private fun extractHost(urlOrHost: String): String? {
        val norm = normalizeUrl(urlOrHost) ?: return null
        return runCatching { URI(norm).host }.getOrNull()?.lowercase()?.takeIf { it.isNotBlank() }
    }

    private fun baseHostKey(host: String): String {
        val lower = host.lowercase().trimStart('.')
        val parts = lower.split('.').filter { it.isNotBlank() }
        if (parts.size <= 2) return lower
        val lastTwo = "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
        return if (lastTwo in SECOND_LEVEL_TLDS && parts.size >= 3) {
            "${parts[parts.size - 3]}.$lastTwo"
        } else {
            lastTwo
        }
    }

    companion object {
        private const val DEFAULT_COOKIE_TTL_MS = 30L * 24 * 60 * 60 * 1000
        private val SECOND_LEVEL_TLDS = setOf("com.cn", "net.cn", "org.cn", "gov.cn", "co.jp", "co.uk")
        private val SET_COOKIE_ATTRS = setOf("path", "domain", "expires", "max-age", "secure", "httponly", "samesite")
    }
}
