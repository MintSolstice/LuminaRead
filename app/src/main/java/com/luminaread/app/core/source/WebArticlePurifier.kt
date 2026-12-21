package com.luminaread.app.core.source

import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.net.URI

@Serializable
data class PurifiedWebArticle(
    val url: String,
    val title: String,
    val paragraphs: List<String>,
    val plainText: String,
    val prevUrl: String? = null,
    val nextUrl: String? = null,
    val tocUrl: String? = null,
    val siteName: String = ""
)

/**
 * 零书源纯 HTTP 网页净化提取器（100% 零 WebView，纯 JVM 可单测）：
 * 1. 从分享文本提取首个 HTTP(S) 链接并剥离尾部标点；
 * 2. 剔除脚本/导航/广告/评论噪音节点，基于「正文长度 × (1 - 链接密度) + 中文标点与段落加权」定位正文容器；
 * 3. 保真切段并过滤站内推广行；
 * 4. 启发式识别上一章 / 下一章 / 目录链接实现连续翻章阅读。
 */
object WebArticlePurifier {

    private val URL_EXTRACT_RE = Regex("""https?://[A-Za-z0-9\-._~:/?#\[\]@!$&'()*+,;=%]+""", RegexOption.IGNORE_CASE)
    private val TRAILING_PUNCT_SET = charArrayOf(
        '。', '，', '！', '？', '；', '：', '、', '”', '’', '）', '】', '》', '」', '』',
        '.', ',', '!', '?', ';', ':', ')', ']', '>', '"', '\''
    )

    private val REMOVE_TAGS_SELECTOR = "script, style, noscript, iframe, form, nav, header, footer, aside, svg, canvas, button, input, select"
    private val NOISE_ATTR_RE = Regex(
        """(comment|reply|sidebar|recommend|related|share|toolbar|navbar|breadcrumb|footer|header|advert|banner|popup|copyright|tuijian|pinglun|guanggao)""",
        RegexOption.IGNORE_CASE
    )
    private val CONTENT_CANDIDATE_SELECTOR = listOf(
        "#content", "#chaptercontent", "#BookText", "#novelcontent", "#article",
        ".content", ".chapter-content", ".chapter_content", ".read-content",
        ".article-content", ".entry-content", ".post-content", "article", "main",
        "[itemprop=articleBody]"
    ).joinToString(", ")

    private val PROMO_LINE_RE = Regex(
        """^(请记住本书首发域名|手机版阅读网址|最新网址|天才一秒记住|笔趣阁|本章未完|点击下一页继续阅读|加入书签|投推荐票|上一章|下一章|返回目录|目录|求收藏|求推荐|求月票|本书由.{0,12}整理|版权归.{0,12}所有)""",
        RegexOption.IGNORE_CASE
    )
    private val CHINESE_PUNCT_RE = Regex("""[，。！？；：“”‘’—…、]""")

    private val PREV_TEXT_RE = Regex("""^(上一[章页回节话]|上[一]?页|prev|previous)(?:$|[\s<«←])""", RegexOption.IGNORE_CASE)
    private val NEXT_TEXT_RE = Regex("""^(下一[章页回节话]|下[一]?页|next)(?:$|[\s>»→])""", RegexOption.IGNORE_CASE)
    private val TOC_TEXT_RE = Regex("""^(目录|章节列表|返回目录|返回书目|书籍目录|contents|index)(?:$|[\s])""", RegexOption.IGNORE_CASE)

    fun extractFirstHttpUrl(raw: String): String? {
        if (raw.isBlank()) return null
        val match = URL_EXTRACT_RE.find(raw) ?: return null
        var candidate = match.value.trim()
        while (candidate.isNotEmpty() && candidate.last() in TRAILING_PUNCT_SET) {
            candidate = candidate.dropLast(1)
        }
        return candidate.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
    }

    fun extractBodyText(html: String, baseUrl: String = ""): String {
        if (html.isBlank()) return ""
        val doc = Jsoup.parse(html, baseUrl)
        removeNoise(doc)
        val best = findBestContentElement(doc) ?: return ""
        return extractParagraphs(best).joinToString("\n\n")
    }

    fun purifyPage(html: String, pageUrl: String): PurifiedWebArticle {
        val rawDoc = Jsoup.parse(html, pageUrl)
        val prevUrl = findNavLink(rawDoc, pageUrl, PREV_TEXT_RE, listOf("prev", "prev_url", "pre_chapter", "linkPrev"))
        val nextUrl = findNavLink(rawDoc, pageUrl, NEXT_TEXT_RE, listOf("next", "next_url", "next_chapter", "linkNext"))
        val tocUrl = findNavLink(rawDoc, pageUrl, TOC_TEXT_RE, listOf("toc", "index", "catalog", "mulu"))
        val title = extractTitle(rawDoc)
        val siteName = runCatching { URI(pageUrl).host.orEmpty().removePrefix("www.") }.getOrDefault("")

        removeNoise(rawDoc)
        val best = findBestContentElement(rawDoc)
        val paragraphs = best?.let { extractParagraphs(it) }.orEmpty()
        val plainText = paragraphs.joinToString("\n\n")

        return PurifiedWebArticle(
            url = pageUrl,
            title = title.ifBlank { siteName.ifBlank { "网页阅读" } },
            paragraphs = paragraphs,
            plainText = plainText,
            prevUrl = prevUrl?.takeIf { it != pageUrl },
            nextUrl = nextUrl?.takeIf { it != pageUrl },
            tocUrl = tocUrl?.takeIf { it != pageUrl },
            siteName = siteName
        )
    }

    private fun extractTitle(doc: Document): String {
        val h1 = doc.select("h1").firstOrNull { it.text().trim().length in 2..80 }?.text()?.trim()
        if (!h1.isNullOrBlank()) return h1
        val meta = doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
        if (!meta.isNullOrBlank()) return meta
        return doc.title()
            .trim()
            .split(Regex("""\s*[-_|—–]\s*"""))
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            .orEmpty()
    }

    private fun removeNoise(doc: Document) {
        doc.select(REMOVE_TAGS_SELECTOR).remove()
        val body = doc.body() ?: return
        val toRemove = mutableListOf<Element>()
        for (el in body.allElements) {
            if (el === body) continue
            val idAndClass = "${el.id()} ${el.className()}".trim()
            if (idAndClass.isNotEmpty() && NOISE_ATTR_RE.containsMatchIn(idAndClass)) {
                // 避免误删包含巨量正文的主包裹层
                val textLen = el.text().length
                if (textLen < 600 || el.tagName() in setOf("ul", "ol", "span", "p", "a")) {
                    toRemove.add(el)
                }
            }
        }
        toRemove.forEach { it.remove() }
    }

    private fun findBestContentElement(doc: Document): Element? {
        val body = doc.body() ?: return null
        val candidates = LinkedHashSet<Element>()
        doc.select(CONTENT_CANDIDATE_SELECTOR).forEach { candidates.add(it) }
        body.select("div, section, article, main, td").forEach { candidates.add(it) }
        if (candidates.isEmpty()) return body

        var bestEl: Element? = null
        var bestScore = 0.0

        for (el in candidates) {
            val rawText = el.text().trim()
            val textLen = rawText.length
            if (textLen < 40) continue

            val linkTextLen = el.select("a").sumOf { it.text().trim().length }
            val linkDensity = (linkTextLen.toDouble() / textLen.toDouble()).coerceIn(0.0, 1.0)
            if (linkDensity > 0.55) continue

            val punctCount = CHINESE_PUNCT_RE.findAll(rawText).count()
            val pCount = el.select("p").size
            val brCount = el.select("br").size
            val paragraphBonus = (pCount.coerceAtMost(40) * 18.0) + (brCount.coerceAtMost(60) * 8.0)
            val idClass = "${el.id()} ${el.className()}".lowercase()
            val semanticBoost = if (
                idClass.contains("content") || idClass.contains("chapter") ||
                idClass.contains("article") || el.tagName() == "article"
            ) 1.35 else 1.0

            val score = ((textLen * (1.0 - linkDensity)) + punctCount * 6.0 + paragraphBonus) * semanticBoost
            // 同分/接近分时偏好层级更深（噪音更少）的精确节点
            val isDeeperBetter = bestEl != null &&
                el.parents().contains(bestEl) &&
                score >= bestScore * 0.88
            if (score > bestScore || isDeeperBetter) {
                bestScore = score
                bestEl = el
            }
        }
        return bestEl
    }

    private fun extractParagraphs(root: Element): List<String> {
        val sb = StringBuilder()
        fun walk(node: Node) {
            when (node) {
                is TextNode -> sb.append(node.text())
                is Element -> {
                    val tag = node.tagName().lowercase()
                    when (tag) {
                        "br" -> sb.append('\n')
                        "p", "div", "li", "h2", "h3", "h4", "blockquote" -> {
                            sb.append('\n')
                            node.childNodes().forEach(::walk)
                            sb.append('\n')
                        }
                        "script", "style", "a" -> {
                            if (tag == "a") {
                                val t = node.text().trim()
                                if (t.length <= 20 && (t.contains("下一章") || t.contains("上一章") || t.contains("返回目录"))) {
                                    return
                                }
                                sb.append(t)
                            }
                        }
                        else -> node.childNodes().forEach(::walk)
                    }
                }
            }
        }
        walk(root)

        return sb.toString()
            .replace('\u00A0', ' ')
            .replace('\u3000', ' ')
            .lines()
            .map { it.trim() }
            .filter { line ->
                line.isNotEmpty() && !(line.length <= 60 && PROMO_LINE_RE.containsMatchIn(line))
            }
    }

    private fun findNavLink(
        doc: Document,
        baseUrl: String,
        textPattern: Regex,
        attrHints: List<String>
    ): String? {
        val links = doc.select("a[href]")
        // 1. 优先精确文案匹配
        for (a in links) {
            val text = a.text().trim()
            if (text.length in 1..14 && textPattern.containsMatchIn(text)) {
                val resolved = resolveAbsoluteUrl(a.absUrl("href").ifBlank { a.attr("href") }, baseUrl)
                if (resolved != null) return resolved
            }
        }
        // 2. 次选 id/class/rel 线索
        for (a in links) {
            val marker = "${a.attr("rel")} ${a.id()} ${a.className()}".lowercase()
            if (attrHints.any { marker.contains(it) }) {
                val resolved = resolveAbsoluteUrl(a.absUrl("href").ifBlank { a.attr("href") }, baseUrl)
                if (resolved != null) return resolved
            }
        }
        return null
    }

    private fun resolveAbsoluteUrl(raw: String, baseUrl: String): String? {
        val clean = raw.trim()
        if (clean.isEmpty() || clean.startsWith("javascript:", true) || clean.startsWith("#")) return null
        return runCatching {
            val uri = URI(baseUrl).resolve(clean)
            val scheme = uri.scheme?.lowercase()
            if (scheme == "http" || scheme == "https") uri.toString() else null
        }.getOrNull()
    }
}
