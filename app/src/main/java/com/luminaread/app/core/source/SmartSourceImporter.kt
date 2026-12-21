package com.luminaread.app.core.source

import org.jsoup.Jsoup
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

data class SniffedSourceLink(
    val title: String,
    val url: String
)

sealed class SourceImportOutcome {
    data class Imported(
        val totalCount: Int,
        val comicCount: Int,
        val skippedEncryptedCount: Int = 0,
        val usedMirrorHost: String? = null,
        val addedCount: Int = totalCount,
        val updatedCount: Int = 0
    ) : SourceImportOutcome()

    data class DiscoveredLinks(
        val pageTitle: String,
        val links: List<SniffedSourceLink>
    ) : SourceImportOutcome()
}

/**
 * 全能书源智能导入解析器（纯 JVM 可单测）：
 * - 解码 `yuedu://booksource/importonline?src=...` 与 `legado://import/bookSource?src=...` 协议；
 * - 为 GitHub / Raw / Gist 链接自动生成国内免代理加速镜像回退；
 * - 当用户粘贴 HTML 导航页（如 yuedu.xiu2.xyz / 一程书源）时，自动嗅探页内全部可导入的订阅直链。
 */
object SmartSourceImporter {

    fun unwrapImportUrl(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ""
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower.startsWith("yuedu://") || lower.startsWith("legado://")) {
            val query = trimmed.substringAfter('?', "")
            if (query.isNotEmpty()) {
                for (pair in query.split('&')) {
                    val key = pair.substringBefore('=').lowercase(Locale.ROOT)
                    if (key == "src" || key == "url") {
                        val rawVal = pair.substringAfter('=', "")
                        val decoded = runCatching { URLDecoder.decode(rawVal, "UTF-8") }.getOrDefault(rawVal).trim()
                        if (decoded.startsWith("http://") || decoded.startsWith("https://")) {
                            return decoded
                        }
                    }
                }
            }
        }
        return trimmed
    }

    private val JSDELIVR_GH_RE = Regex(
        "^https?://(?:cdn|fastly|gcore|testingcf)\\.jsdelivr\\.net/gh/([^/]+)/([^/@]+)@([^/]+)/(.+)$",
        RegexOption.IGNORE_CASE
    )

    fun buildMirrorFallbackUrls(url: String): List<String> {
        val clean = unwrapImportUrl(url)
        if (clean.isBlank()) return emptyList()
        val ordered = LinkedHashSet<String>()

        // 1. jsDelivr 链接 -> 优先国内全通镜像并反解 GitHub Raw 交叉兜底
        val jsdMatch = JSDELIVR_GH_RE.matchEntire(clean)
        if (jsdMatch != null) {
            val (user, repo, ref, path) = jsdMatch.destructured
            val rawGh = "https://raw.githubusercontent.com/$user/$repo/$ref/$path"
            ordered.add("https://cdn.jsdmirror.com/gh/$user/$repo@$ref/$path")
            ordered.add("https://gcore.jsdelivr.net/gh/$user/$repo@$ref/$path")
            ordered.add("https://jsd.onmicrosoft.cn/gh/$user/$repo@$ref/$path")
            ordered.add("https://edgeone.gh-proxy.org/$rawGh")
            ordered.add("https://gh-proxy.org/$rawGh")
            ordered.add("https://gh-proxy.com/$rawGh")
            ordered.add(clean)
            return ordered.toList()
        }

        // 2. GitHub / Raw / Gist 链接 -> 优先国内全通反代队列
        val lower = clean.lowercase(Locale.ROOT)
        val isGitHub = lower.startsWith("https://raw.githubusercontent.com/") ||
            lower.startsWith("https://github.com/") ||
            lower.startsWith("https://gist.githubusercontent.com/")
        if (isGitHub) {
            ordered.add("https://edgeone.gh-proxy.org/$clean")
            ordered.add("https://gh-proxy.org/$clean")
            ordered.add("https://hk.gh-proxy.org/$clean")
            ordered.add("https://gh-proxy.com/$clean")
            ordered.add(clean)
            return ordered.toList()
        }

        return listOf(clean)
    }

    fun isLikelyHtml(body: String): Boolean {
        val head = body.trimStart().take(320).lowercase(Locale.ROOT)
        return head.startsWith("<!doctype html") ||
            head.startsWith("<html") ||
            head.contains("<head") ||
            head.contains("<body")
    }

    fun sniffSubscriptionLinksFromHtml(html: String, baseUrl: String): Pair<String, List<SniffedSourceLink>> {
        if (html.isBlank()) return "" to emptyList()
        val doc = Jsoup.parse(html, baseUrl)
        val pageTitle = doc.title().trim()
        val seenUrls = LinkedHashSet<String>()
        val results = mutableListOf<SniffedSourceLink>()

        fun addCandidate(rawUrl: String, label: String) {
            val unwrapped = unwrapImportUrl(rawUrl)
            if (!unwrapped.startsWith("http://") && !unwrapped.startsWith("https://")) return
            val lower = unwrapped.lowercase(Locale.ROOT)
            if (lower.endsWith(".html") || lower.endsWith(".htm") || lower.endsWith(".png") || lower.endsWith(".jpg")) return
            if (!seenUrls.add(unwrapped)) return
            val cleanLabel = label.replace(Regex("\\s+"), " ").trim()
                .ifBlank { unwrapped.substringAfterLast('/').substringBefore('?').ifBlank { unwrapped } }
                .take(40)
            results.add(SniffedSourceLink(title = cleanLabel, url = unwrapped))
        }

        // 1. 优先提取 yuedu:// 和 legado:// 一键导入链接
        for (a in doc.select("a[href]")) {
            val href = a.attr("href").trim()
            val lowerHref = href.lowercase(Locale.ROOT)
            if (lowerHref.startsWith("yuedu://") || lowerHref.startsWith("legado://")) {
                addCandidate(href, a.text())
            }
        }

        // 2. 提取页内直链 .json / /source/ 订阅地址
        for (a in doc.select("a[href]")) {
            val href = a.attr("href").trim()
            val lowerHref = href.lowercase(Locale.ROOT)
            val resolved = runCatching { URI(baseUrl).resolve(href).toString() }.getOrDefault(href)
            if (lowerHref.contains(".json") || lowerHref.contains("booksource") || lowerHref.contains("legado")) {
                if (resolved.startsWith("http://") || resolved.startsWith("https://")) {
                    addCandidate(resolved, a.text())
                }
            }
        }

        // 3. 兜底正则：捕获 JS 字符串或文本里的 yuedu:// 或 .json 直链
        val yueduRegex = Regex("""(?:yuedu|legado)://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
        yueduRegex.findAll(html).forEach { m ->
            addCandidate(m.value, "")
        }
        val jsonUrlRegex = Regex("""https?://[^\s"'<>]+?\.json(?:\?[^\s"'<>]*)?""", RegexOption.IGNORE_CASE)
        jsonUrlRegex.findAll(html).forEach { m ->
            addCandidate(m.value, "")
        }

        return pageTitle to results.take(30)
    }
}
