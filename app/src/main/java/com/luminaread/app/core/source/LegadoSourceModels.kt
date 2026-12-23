package com.luminaread.app.core.source

import com.luminaread.app.core.model.BookInfoRule
import com.luminaread.app.core.model.BookSourceRule
import com.luminaread.app.core.model.BookSourceSummary
import com.luminaread.app.core.model.ContentRule
import com.luminaread.app.core.model.ExploreRule
import com.luminaread.app.core.model.SearchRule
import com.luminaread.app.core.model.TocRule
import com.luminaread.app.data.db.BookSourceEntity
import com.luminaread.app.data.db.BookSourceSummaryRow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

data class ParseSourcesReport(
    val usable: List<BookSourceRule>,
    val skippedEncryptedCount: Int
)

/**
 * Tolerant Legado JSON book-source parser supporting single objects or arrays,
 * unknown fields, stringified nested rule objects, and mixed string/number/boolean primitives.
 */
object LegadoSourceParser {
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
        explicitNulls = false
    }

    /**
     * 检测异次元漫画 App 专属私有加密规则（`:_H006_` 等 `:_H` 前缀），第三方阅读器无法解密。
     */
    fun isEncryptedYiciyuanSource(rule: BookSourceRule): Boolean {
        val fields = listOf(
            rule.ruleToc?.chapterList,
            rule.ruleContent?.content,
            rule.ruleSearch?.bookList
        )
        return fields.any { it?.trimStart()?.startsWith(":_H") == true }
    }

    /**
     * 检测书源是否显式依赖 WebView（如 `webView: true` 或调用 `java.webView(`）。
     */
    fun requiresWebView(rule: BookSourceRule): Boolean {
        val texts = listOfNotNull(
            rule.searchUrl,
            rule.exploreUrl,
            rule.ruleSearch?.bookList,
            rule.ruleSearch?.bookUrl,
            rule.ruleBookInfo?.init,
            rule.ruleBookInfo?.tocUrl,
            rule.ruleToc?.preUpdateJs,
            rule.ruleToc?.chapterList,
            rule.ruleToc?.chapterUrl,
            rule.ruleContent?.content,
            rule.ruleContent?.webJs
        )
        return texts.any { raw ->
            WEBVIEW_FLAG_REGEX.containsMatchIn(raw) || raw.contains("java.webView(", ignoreCase = true)
        }
    }

    private val WEBVIEW_FLAG_REGEX = Regex("""["']?webView["']?\s*:\s*["']?true["']?""", RegexOption.IGNORE_CASE)

    fun parseSources(rawJson: String): List<BookSourceRule> =
        parseSourcesDetailed(rawJson, skipEncrypted = false).usable

    fun parseSourcesDetailed(
        rawJson: String,
        skipEncrypted: Boolean = true
    ): ParseSourcesReport {
        val trimmed = rawJson.trim().removePrefix("\uFEFF")
        if (trimmed.isEmpty()) return ParseSourcesReport(emptyList(), 0)

        val root = runCatching { json.parseToJsonElement(trimmed) }.getOrNull()
            ?: return ParseSourcesReport(emptyList(), 0)
        val objects = when (root) {
            is JsonArray -> root.mapNotNull { it as? JsonObject }
            is JsonObject -> listOf(root)
            else -> emptyList()
        }
        var parsed = objects.mapNotNull(::parseSourceObject)
        // 整批上下文归类：若整包中 >=60% 明确是漫画源且总数 >=3，其余未含明确小说关键词的条目一并归入漫画
        if (parsed.size >= 3) {
            val comicRatio = parsed.count { it.bookSourceType == 2 }.toFloat() / parsed.size.toFloat()
            if (comicRatio >= 0.6f) {
                parsed = parsed.map { rule ->
                    if (rule.bookSourceType == 0 && !containsExplicitNovelKeyword(rule.bookSourceName, rule.bookSourceGroup, rule.bookSourceUrl)) {
                        rule.copy(bookSourceType = 2)
                    } else {
                        rule
                    }
                }
            }
        }
        if (!skipEncrypted) {
            return ParseSourcesReport(dedupKeepLast(parsed), 0)
        }
        val usable = mutableListOf<BookSourceRule>()
        var skipped = 0
        for (rule in parsed) {
            if (isEncryptedYiciyuanSource(rule)) {
                skipped++
            } else {
                usable.add(rule)
            }
        }
        return ParseSourcesReport(dedupKeepLast(usable), skipped)
    }

    private fun dedupKeepLast(rules: List<BookSourceRule>): List<BookSourceRule> {
        if (rules.size <= 1) return rules
        val map = LinkedHashMap<String, BookSourceRule>(rules.size)
        for (rule in rules) {
            val url = rule.bookSourceUrl.trim()
            if (url.isNotEmpty()) {
                map[url] = if (url == rule.bookSourceUrl) rule else rule.copy(bookSourceUrl = url)
            }
        }
        return map.values.toList()
    }

    fun encodeSource(rule: BookSourceRule): String = json.encodeToString(rule)

    fun decodeSource(ruleJson: String): BookSourceRule? =
        parseSources(ruleJson).firstOrNull()

    /**
     * 对已入库的旧书源重新识别媒体类型（供「智能归类」按钮调用）。
     */
    fun reclassifyRule(rule: BookSourceRule): Int {
        return inferEffectiveSourceType(
            rawType = rule.bookSourceType,
            name = rule.bookSourceName,
            group = rule.bookSourceGroup,
            contentRule = rule.ruleContent,
            sourceUrl = rule.bookSourceUrl
        )
    }

    private fun parseSourceType(obj: JsonObject): Int {
        val rawStr = obj.str("bookSourceType")?.trim()?.lowercase().orEmpty()
        if (rawStr.isNotEmpty()) {
            when {
                listOf("漫画", "图片", "图源", "comic", "manga", "image").any { rawStr.contains(it) } -> return 2
                listOf("听书", "音频", "有声", "audio").any { rawStr.contains(it) } -> return 1
            }
        }
        return obj.int("bookSourceType", 0)
    }

    private fun parseSourceObject(obj: JsonObject): BookSourceRule? {
        val url = obj.str("bookSourceUrl")?.trim().orEmpty()
        if (url.isEmpty()) return null
        val name = obj.str("bookSourceName")?.trim().takeUnless { it.isNullOrEmpty() } ?: url
        val group = obj.str("bookSourceGroup")
        val rawType = parseSourceType(obj)
        val hasLegacyFlatFields = obj.str("ruleSearchUrl") != null ||
            obj.str("ruleFindUrl") != null ||
            obj.str("ruleBookContent") != null ||
            obj.str("ruleSearchList") != null

        val legacyUa = obj.str("httpUserAgent")?.trim().takeUnless { it.isNullOrEmpty() }
        val header = obj.str("header")?.takeIf { it.isNotBlank() }
            ?: legacyUa?.let { """{"User-Agent":"${it.replace("\\", "\\\\").replace("\"", "\\\"")}"}""" }

        val enabled = when {
            obj.containsKey("enabled") -> obj.bool("enabled", true)
            obj.containsKey("enable") -> obj.bool("enable", true)
            else -> true
        }
        val comment = obj.str("bookSourceComment")?.takeIf { it.isNotBlank() } ?: obj.str("sourceRemark")
        val searchUrl = obj.str("searchUrl")?.takeIf { it.isNotBlank() } ?: obj.str("ruleSearchUrl")
        val exploreUrl = obj.str("exploreUrl")?.takeIf { it.isNotBlank() } ?: obj.str("ruleFindUrl")

        val searchRule = obj.nestedObj("ruleSearch")?.let(::parseSearchRule)
            ?: parseLegacySearchRule(obj)
        val exploreRule = obj.nestedObj("ruleExplore")?.let(::parseExploreRule)
            ?: parseLegacyExploreRule(obj, searchRule, hasExploreUrl = !exploreUrl.isNullOrBlank())
        val bookInfoRule = obj.nestedObj("ruleBookInfo")?.let(::parseBookInfoRule)
            ?: parseLegacyBookInfoRule(obj)
        val tocRule = obj.nestedObj("ruleToc")?.let(::parseTocRule)
            ?: parseLegacyTocRule(obj)
        val contentRule = obj.nestedObj("ruleContent")?.let(::parseContentRule)
            ?: parseLegacyContentRule(obj, rawType)

        val effectiveType = inferEffectiveSourceType(
            rawType = rawType,
            name = name,
            group = group,
            contentRule = contentRule,
            sourceUrl = url,
            isLegacyComicHint = hasLegacyFlatFields && rawType == 2
        )

        return BookSourceRule(
            bookSourceUrl = url,
            bookSourceName = name,
            bookSourceGroup = group,
            bookSourceType = effectiveType,
            bookSourceComment = comment,
            enabled = enabled,
            enabledExplore = obj.bool("enabledExplore", true),
            customOrder = obj.int("customOrder", obj.int("serialNumber", 0)),
            weight = obj.int("weight", 0),
            header = header,
            loginUrl = obj.str("loginUrl"),
            searchUrl = searchUrl,
            exploreUrl = exploreUrl,
            ruleSearch = searchRule,
            ruleExplore = exploreRule,
            ruleBookInfo = bookInfoRule,
            ruleToc = tocRule,
            ruleContent = contentRule,
            // 忽略外部 JSON 自带的历史测速值（防止陈年失效源凭假 respondTime 抢占前排），统一由本机实测刷新
            respondTime = 180000L,
            lastUpdateTime = obj.long("lastUpdateTime", 0L),
            enabledCookieJar = obj.bool("enabledCookieJar", false),
            jsLib = obj.str("jsLib")?.takeIf { it.isNotBlank() },
            loginHeader = obj.str("loginHeader")?.takeIf { it.isNotBlank() },
            variableComment = obj.str("variableComment")?.takeIf { it.isNotBlank() }
        )
    }

    private fun containsExplicitNovelKeyword(name: String, group: String?, sourceUrl: String): Boolean {
        val label = "$name ${group.orEmpty()} $sourceUrl".lowercase()
        val hasComicWord = listOf("漫画", "漫源", "comic", "manga").any { label.contains(it) }
        if (hasComicWord) return false
        return listOf("小说", "轻小说", "听书", "文学", "书城", "网文").any { label.contains(it) }
    }

    /**
     * 智能识别误标为 bookSourceType=0 的民间漫画源（兼容 Legado 3.0 与异次元 / Legado 2.0）。
     */
    fun inferEffectiveSourceType(
        rawType: Int,
        name: String,
        group: String?,
        contentRule: ContentRule?,
        sourceUrl: String = "",
        isLegacyComicHint: Boolean = false
    ): Int {
        if (rawType == 2 || rawType == 1) return rawType
        if (isLegacyComicHint) return 2
        val label = "$name ${group.orEmpty()} $sourceUrl".lowercase()
        val hasNovelKeyword = listOf("小说", "轻小说", "听书", "文学", "书城", "网文").any { label.contains(it) }
        val hasComicKeyword = listOf(
            "漫画", "漫源", "comic", "manga", "绘本", "条漫", "看漫",
            "日漫", "韩漫", "国漫", "manhua", "bzmanga", "zaimanhua", "yydsmh", "图源"
        ).any { label.contains(it) }

        if (hasNovelKeyword && !hasComicKeyword) return rawType
        if (hasNovelKeyword) return rawType

        val isFullImageStyle = contentRule?.imageStyle.equals("FULL", ignoreCase = true)
        if (isFullImageStyle) return 2
        if (!hasComicKeyword) return rawType

        val contentExpr = contentRule?.content.orEmpty().lowercase()
        val hasImageRule = contentExpr.contains("img") ||
            contentExpr.contains("image") ||
            contentExpr.contains("pic") ||
            contentExpr.contains("data-original") ||
            contentExpr.contains("data-src") ||
            contentExpr.contains("page_url") ||
            contentExpr.contains("mh")
        return if (hasImageRule) 2 else rawType
    }

    private fun parseLegacySearchRule(obj: JsonObject): SearchRule? {
        val list = obj.str("ruleSearchList")
        val name = obj.str("ruleSearchName")
        val noteUrl = obj.str("ruleSearchNoteUrl")
        if (list.isNullOrBlank() && name.isNullOrBlank() && noteUrl.isNullOrBlank()) return null
        return SearchRule(
            bookList = list,
            name = name,
            author = obj.str("ruleSearchAuthor"),
            intro = obj.str("ruleSearchIntroduce"),
            kind = obj.str("ruleSearchKind"),
            lastChapter = obj.str("ruleSearchLastChapter"),
            bookUrl = noteUrl,
            coverUrl = obj.str("ruleSearchCoverUrl")
        )
    }

    private fun parseLegacyExploreRule(
        obj: JsonObject,
        searchRule: SearchRule?,
        hasExploreUrl: Boolean
    ): ExploreRule? {
        val findList = obj.str("ruleFindList")
        if (!findList.isNullOrBlank()) {
            return ExploreRule(
                bookList = findList,
                name = obj.str("ruleFindName"),
                author = obj.str("ruleFindAuthor"),
                intro = obj.str("ruleFindIntroduce"),
                kind = obj.str("ruleFindKind"),
                lastChapter = obj.str("ruleFindLastChapter"),
                bookUrl = obj.str("ruleFindNoteUrl"),
                coverUrl = obj.str("ruleFindCoverUrl")
            )
        }
        if (hasExploreUrl && searchRule != null) {
            return ExploreRule(
                bookList = searchRule.bookList,
                name = searchRule.name,
                author = searchRule.author,
                intro = searchRule.intro,
                kind = searchRule.kind,
                lastChapter = searchRule.lastChapter,
                bookUrl = searchRule.bookUrl,
                coverUrl = searchRule.coverUrl
            )
        }
        return null
    }

    private fun parseLegacyBookInfoRule(obj: JsonObject): BookInfoRule? {
        val name = obj.str("ruleBookName")
        val author = obj.str("ruleBookAuthor")
        val intro = obj.str("ruleIntroduce")
        val cover = obj.str("ruleCoverUrl")
        val tocUrl = obj.str("ruleChapterUrl")
        if (listOf(name, author, intro, cover, tocUrl).all { it.isNullOrBlank() }) return null
        return BookInfoRule(
            name = name,
            author = author,
            intro = intro,
            kind = obj.str("ruleBookKind"),
            lastChapter = obj.str("ruleBookLastChapter"),
            coverUrl = cover,
            tocUrl = tocUrl
        )
    }

    private fun parseLegacyTocRule(obj: JsonObject): TocRule? {
        val list = obj.str("ruleChapterList")
        val name = obj.str("ruleChapterName")
        val url = obj.str("ruleContentUrl")
        if (list.isNullOrBlank() && name.isNullOrBlank() && url.isNullOrBlank()) return null
        return TocRule(
            chapterList = list,
            chapterName = name,
            chapterUrl = url,
            nextTocUrl = obj.str("ruleChapterUrlNext")
        )
    }

    private fun parseLegacyContentRule(obj: JsonObject, rawType: Int): ContentRule? {
        val content = obj.str("ruleBookContent")
        if (content.isNullOrBlank()) return null
        return ContentRule(
            content = content,
            nextContentUrl = obj.str("ruleContentUrlNext"),
            imageStyle = if (rawType == 2) "FULL" else null
        )
    }

    private fun parseSearchRule(obj: JsonObject) = SearchRule(
        bookList = obj.str("bookList"),
        name = obj.str("name"),
        author = obj.str("author"),
        intro = obj.str("intro"),
        kind = obj.str("kind"),
        lastChapter = obj.str("lastChapter"),
        updateTime = obj.str("updateTime"),
        bookUrl = obj.str("bookUrl"),
        coverUrl = obj.str("coverUrl"),
        wordCount = obj.str("wordCount"),
        checkKeyWord = obj.str("checkKeyWord")
    )

    private fun parseExploreRule(obj: JsonObject) = ExploreRule(
        bookList = obj.str("bookList"),
        name = obj.str("name"),
        author = obj.str("author"),
        intro = obj.str("intro"),
        kind = obj.str("kind"),
        lastChapter = obj.str("lastChapter"),
        updateTime = obj.str("updateTime"),
        bookUrl = obj.str("bookUrl"),
        coverUrl = obj.str("coverUrl"),
        wordCount = obj.str("wordCount")
    )

    private fun parseBookInfoRule(obj: JsonObject) = BookInfoRule(
        init = obj.str("init"),
        name = obj.str("name"),
        author = obj.str("author"),
        intro = obj.str("intro"),
        kind = obj.str("kind"),
        lastChapter = obj.str("lastChapter"),
        updateTime = obj.str("updateTime"),
        coverUrl = obj.str("coverUrl"),
        tocUrl = obj.str("tocUrl"),
        wordCount = obj.str("wordCount"),
        canReName = obj.str("canReName")
    )

    private fun parseTocRule(obj: JsonObject) = TocRule(
        preUpdateJs = obj.str("preUpdateJs"),
        chapterList = obj.str("chapterList"),
        chapterName = obj.str("chapterName"),
        chapterUrl = obj.str("chapterUrl"),
        formatJs = obj.str("formatJs"),
        isVolume = obj.str("isVolume"),
        isVip = obj.str("isVip"),
        isPay = obj.str("isPay"),
        updateTime = obj.str("updateTime"),
        nextTocUrl = obj.str("nextTocUrl")
    )

    private fun parseContentRule(obj: JsonObject) = ContentRule(
        content = obj.str("content"),
        nextContentUrl = obj.str("nextContentUrl"),
        webJs = obj.str("webJs"),
        sourceRegex = obj.str("sourceRegex"),
        replaceRegex = obj.str("replaceRegex"),
        imageStyle = obj.str("imageStyle"),
        payAction = obj.str("payAction")
    )

    private fun JsonObject.str(key: String): String? {
        val el = this[key] ?: return null
        return when (el) {
            is JsonNull -> null
            is JsonPrimitive -> el.content
            is JsonObject, is JsonArray -> el.toString()
        }
    }

    private fun JsonObject.bool(key: String, default: Boolean): Boolean {
        val el = this[key] ?: return default
        if (el is JsonPrimitive) {
            el.booleanOrNull?.let { return it }
            el.intOrNull?.let { return it != 0 }
            val text = el.content.trim().lowercase()
            return when (text) {
                "true", "1", "yes", "on" -> true
                "false", "0", "no", "off" -> false
                else -> default
            }
        }
        return default
    }

    private fun JsonObject.int(key: String, default: Int): Int {
        val el = this[key] ?: return default
        if (el is JsonPrimitive) {
            el.intOrNull?.let { return it }
            el.content.trim().toIntOrNull()?.let { return it }
            el.content.trim().toDoubleOrNull()?.let { return it.toInt() }
        }
        return default
    }

    private fun JsonObject.long(key: String, default: Long): Long {
        val el = this[key] ?: return default
        if (el is JsonPrimitive) {
            el.longOrNull?.let { return it }
            el.content.trim().toLongOrNull()?.let { return it }
            el.content.trim().toDoubleOrNull()?.let { return it.toLong() }
        }
        return default
    }

    private fun JsonObject.nestedObj(key: String): JsonObject? {
        val el = this[key] ?: return null
        return when (el) {
            is JsonObject -> el
            is JsonPrimitive -> {
                if (el.isString && el.content.trim().startsWith("{")) {
                    runCatching { json.parseToJsonElement(el.content.trim()) as? JsonObject }.getOrNull()
                } else {
                    null
                }
            }
            else -> null
        }
    }
}

fun BookSourceRule.toEntity(): BookSourceEntity = BookSourceEntity(
    bookSourceUrl = bookSourceUrl,
    bookSourceName = bookSourceName,
    bookSourceGroup = bookSourceGroup,
    bookSourceType = bookSourceType,
    enabled = enabled,
    enabledExplore = enabledExplore,
    customOrder = customOrder,
    weight = weight,
    respondTime = respondTime,
    ruleJson = LegadoSourceParser.encodeSource(this),
    lastUpdateTime = if (lastUpdateTime > 0L) lastUpdateTime else System.currentTimeMillis()
)

fun BookSourceEntity.toRule(): BookSourceRule =
    LegadoSourceParser.decodeSource(ruleJson)?.copy(
        bookSourceUrl = bookSourceUrl,
        bookSourceName = bookSourceName,
        bookSourceGroup = bookSourceGroup,
        bookSourceType = bookSourceType,
        enabled = enabled,
        enabledExplore = enabledExplore,
        customOrder = customOrder,
        weight = weight,
        respondTime = respondTime,
        lastUpdateTime = lastUpdateTime
    ) ?: BookSourceRule(
        bookSourceUrl = bookSourceUrl,
        bookSourceName = bookSourceName,
        bookSourceGroup = bookSourceGroup,
        bookSourceType = bookSourceType,
        enabled = enabled,
        enabledExplore = enabledExplore,
        customOrder = customOrder,
        weight = weight,
        respondTime = respondTime,
        lastUpdateTime = lastUpdateTime
    )

fun BookSourceSummaryRow.toSummary(): BookSourceSummary = BookSourceSummary(
    bookSourceUrl = bookSourceUrl,
    bookSourceName = bookSourceName,
    bookSourceGroup = bookSourceGroup,
    bookSourceType = bookSourceType,
    enabled = enabled,
    enabledExplore = enabledExplore,
    customOrder = customOrder,
    weight = weight,
    respondTime = respondTime,
    lastUpdateTime = lastUpdateTime,
    requiresWebView = requiresWebViewFlag != 0,
    healthScore = healthScore
)
