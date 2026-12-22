package com.luminaread.app.core.source

import com.luminaread.app.core.model.OnlineBookItem

/**
 * 大厂榜单作品与第三方书源候选书的三维精准对齐评分器（纯 Kotlin，可离线 JVM 单测）。
 *
 * 综合三项维度过滤同名“李鬼书”：
 * 1. 书名对齐（完整匹配 > 去括号/冒号副标题核心匹配 > 包含匹配）
 * 2. 作者对齐（支持清洗前缀与漫画多作者列表；书源明确标注不同作者时直接否决）
 * 3. 简介语义对齐（中文/字母 2-gram Jaccard 重合度，解决小站缺失作者或笔名差异）
 */
object BookMatchScorer {

    data class MatchScore(
        val accepted: Boolean,
        val totalScore: Int,
        val titleScore: Int,
        val authorMatched: Boolean,
        val authorConflict: Boolean,
        val introSimilarity: Float,
        val reason: String
    )

    private val BRACKET_SUBTITLE_RE = Regex("[（(【\\[][^）)】\\]]{1,24}[）)】\\]]")
    private val PUNCT_SPACE_RE = Regex("[\\s\\p{Punct}，。！？：；、“”‘’《》【】（）—·…～~]+")
    private val AUTHOR_PREFIX_RE = Regex("^(?:作者|著|原著|编剧|主笔|漫画|绘|文|图|出品)[:：\\s]*")
    private val AUTHOR_SPLIT_RE = Regex("[,，、/&·\\s+]+")
    private val INTRO_STOPWORDS = setOf(
        "简介", "内容", "故事", "讲述", "一个", "他们", "我们", "你们", "自己", "因为",
        "所以", "但是", "如果", "这个", "那个", "什么", "没有", "已经", "开始", "成为",
        "连载", "完结", "更新", "章节", "免费", "小说", "漫画", "全本", "最新"
    )

    fun normalizeTitle(raw: String): String =
        raw.trim()
            .lowercase()
            .replace(PUNCT_SPACE_RE, "")

    /**
     * 剥离常见副标题，例如《我在精神病院学斩神（又名：斩神）》->《我在精神病院学斩神》。
     */
    fun stripSubtitle(raw: String): String {
        val noBracket = raw.replace(BRACKET_SUBTITLE_RE, "").trim()
        val beforeColon = noBracket
            .substringBefore("：")
            .substringBefore(":")
            .substringBefore("—")
            .substringBefore(" - ")
            .trim()
        return if (beforeColon.length >= 2) beforeColon else noBracket.ifBlank { raw.trim() }
    }

    fun normalizeAuthors(raw: String): List<String> {
        val cleaned = raw.trim()
            .replace(AUTHOR_PREFIX_RE, "")
            .replace(Regex("(?:著|绘|编剧|原著|出品)$"), "")
            .trim()
        if (cleaned.isBlank()) return emptyList()
        val lower = cleaned.lowercase()
        if (lower in setOf("未知", "佚名", "无", "暂无", "unknown", "none", "null")) return emptyList()
        return lower
            .split(AUTHOR_SPLIT_RE)
            .map { it.replace(PUNCT_SPACE_RE, "") }
            .filter { it.length >= 2 || (it.length == 1 && cleaned.length <= 2) }
            .distinct()
    }

    fun introSimilarity(targetIntro: String?, candidateIntro: String?): Float {
        val a = extractBigrams(targetIntro)
        val b = extractBigrams(candidateIntro)
        if (a.isEmpty() || b.isEmpty()) return 0f
        var intersect = 0
        for (gram in a) {
            if (gram in b) intersect++
        }
        val union = a.size + b.size - intersect
        if (union <= 0) return 0f
        return intersect.toFloat() / union.toFloat()
    }

    private fun extractBigrams(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        val clean = raw.lowercase()
            .replace(Regex("<[^>]+>"), "")
            .replace(PUNCT_SPACE_RE, "")
        if (clean.length < 4) return emptySet()
        val out = HashSet<String>(clean.length)
        val maxLen = minOf(clean.length, 240)
        for (i in 0 until maxLen - 1) {
            val g = clean.substring(i, i + 2)
            if (g !in INTRO_STOPWORDS) {
                out.add(g)
            }
        }
        return out
    }

    /**
     * 轻量书名初筛（数学上严格是 score() 通过集合的超集，零误杀）：
     * 供搜索解析阶段先提取书名即可跳过其余 7 个字段（作者/简介/封面/字数等）的 Jsoup/正则 CPU 开销。
     */
    fun isLooseTitleCandidate(targetTitle: String, candidateName: String): Boolean {
        val tFull = normalizeTitle(targetTitle)
        val cFull = normalizeTitle(candidateName)
        if (tFull.isEmpty() || cFull.isEmpty()) return false
        if (cFull == tFull) return true
        val tCore = normalizeTitle(stripSubtitle(targetTitle))
        val cCore = normalizeTitle(stripSubtitle(candidateName))
        if (cCore.isNotEmpty() && tCore.isNotEmpty() && cCore == tCore) return true
        if (tFull.length >= 3 && (cFull.contains(tFull) || tFull.contains(cFull))) return true
        if (tCore.length >= 3 && cCore.length >= 3 && (cCore.contains(tCore) || tCore.contains(cCore))) return true
        return false
    }

    fun score(
        targetTitle: String,
        targetAuthor: String,
        targetIntro: String?,
        candidate: OnlineBookItem
    ): MatchScore {
        val tFull = normalizeTitle(targetTitle)
        val tCore = normalizeTitle(stripSubtitle(targetTitle))
        val cFull = normalizeTitle(candidate.name)
        val cCore = normalizeTitle(stripSubtitle(candidate.name))

        if (tFull.isEmpty() || cFull.isEmpty()) {
            return MatchScore(false, 0, 0, false, false, 0f, "书名为空")
        }

        val titleScore = when {
            cFull == tFull -> 100
            cCore.isNotEmpty() && tCore.isNotEmpty() && cCore == tCore -> 92
            tFull.length >= 3 && (cFull.contains(tFull) || tFull.contains(cFull)) -> {
                val ratio = minOf(cFull.length, tFull.length).toFloat() / maxOf(cFull.length, tFull.length).toFloat()
                if (ratio >= 0.55f) 76 else 52
            }
            tCore.length >= 3 && cCore.length >= 3 && (cCore.contains(tCore) || tCore.contains(cCore)) -> {
                val ratio = minOf(cCore.length, tCore.length).toFloat() / maxOf(cCore.length, tCore.length).toFloat()
                if (ratio >= 0.60f) 70 else 44
            }
            else -> 0
        }
        if (titleScore == 0) {
            return MatchScore(false, 0, 0, false, false, 0f, "书名不匹配")
        }

        val tAuthors = normalizeAuthors(targetAuthor)
        val cAuthors = normalizeAuthors(candidate.author)
        val authorMatched = tAuthors.isNotEmpty() && cAuthors.isNotEmpty() && tAuthors.any { ta ->
            cAuthors.any { ca -> ta == ca || (ta.length >= 2 && ca.length >= 2 && (ta.contains(ca) || ca.contains(ta))) }
        }
        val authorConflict = tAuthors.isNotEmpty() && cAuthors.isNotEmpty() && !authorMatched

        val introSim = introSimilarity(targetIntro, candidate.intro)

        // 明确作者冲突时，除非简介高度一致（同一本书被小站填错笔名/译名），否则坚决淘汰李鬼书
        if (authorConflict && introSim < 0.24f) {
            return MatchScore(
                accepted = false,
                totalScore = 0,
                titleScore = titleScore,
                authorMatched = false,
                authorConflict = true,
                introSimilarity = introSim,
                reason = "同名不同作者"
            )
        }

        val authorBonus = when {
            authorMatched -> 45
            authorConflict && introSim >= 0.24f -> 5
            else -> 12 // 书源未标作者时给中性分，交由书名+简介把关
        }
        val introBonus = when {
            introSim >= 0.25f -> 35
            introSim >= 0.12f -> 20
            introSim >= 0.06f -> 10
            else -> 0
        }

        val total = titleScore + authorBonus + introBonus
        val accepted = when {
            authorMatched && titleScore >= 52 -> true
            titleScore >= 92 && !authorConflict -> {
                // 书名完全一致且无作者冲突：若双方都有较长简介但重合度接近 0 且书名偏短（<=2字），提高警惕
                if (tFull.length <= 2 && !targetIntro.isNullOrBlank() && !candidate.intro.isNullOrBlank() &&
                    targetIntro.length >= 25 && candidate.intro.length >= 25 && introSim < 0.04f && !authorMatched
                ) {
                    false
                } else {
                    true
                }
            }
            titleScore >= 70 && introSim >= 0.12f -> true
            else -> false
        }

        val reason = when {
            authorMatched && introSim >= 0.12f -> "书名+作者+简介全匹配"
            authorMatched -> "书名+作者匹配"
            introSim >= 0.12f -> "书名+简介确认同本"
            titleScore >= 92 -> "书名精确匹配"
            else -> "匹配度不足"
        }
        return MatchScore(accepted, total, titleScore, authorMatched, authorConflict, introSim, reason)
    }
}
