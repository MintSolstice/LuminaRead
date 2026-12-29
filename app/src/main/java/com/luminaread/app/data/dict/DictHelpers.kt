package com.luminaread.app.data.dict

enum class DictQueryType {
    EMPTY,
    ENGLISH,
    PINYIN,
    SINGLE_CJK,
    MULTI_CJK
}

object EnglishLemmatizer {
    val IRREGULAR_LEMMAS: Map<String, String> = mapOf(
        // be / do / have
        "was" to "be", "were" to "be", "been" to "be", "am" to "be", "is" to "be", "are" to "be",
        "did" to "do", "done" to "do", "does" to "do",
        "had" to "have", "has" to "have",
        // irregular verbs
        "went" to "go", "gone" to "go", "goes" to "go",
        "said" to "say", "made" to "make", "came" to "come",
        "saw" to "see", "seen" to "see",
        "took" to "take", "taken" to "take",
        "got" to "get", "gotten" to "get",
        "gave" to "give", "given" to "give",
        "knew" to "know", "known" to "know",
        "thought" to "think", "bought" to "buy", "brought" to "bring",
        "taught" to "teach", "caught" to "catch", "fought" to "fight", "sought" to "seek",
        "found" to "find", "told" to "tell", "sold" to "sell", "held" to "hold",
        "became" to "become", "began" to "begin", "begun" to "begin",
        "broke" to "break", "broken" to "break",
        "chose" to "choose", "chosen" to "choose",
        "spoke" to "speak", "spoken" to "speak",
        "wrote" to "write", "written" to "write",
        "drove" to "drive", "driven" to "drive",
        "rode" to "ride", "ridden" to "ride",
        "rose" to "rise", "risen" to "rise",
        "woke" to "wake", "woken" to "wake",
        "ate" to "eat", "eaten" to "eat",
        "fell" to "fall", "fallen" to "fall",
        "felt" to "feel", "kept" to "keep", "left" to "leave",
        "slept" to "sleep", "swept" to "sweep", "wept" to "weep",
        "met" to "meet", "fed" to "feed", "led" to "lead",
        "flew" to "fly", "flown" to "fly",
        "blew" to "blow", "blown" to "blow",
        "grew" to "grow", "grown" to "grow",
        "threw" to "throw", "thrown" to "throw",
        "drew" to "draw", "drawn" to "draw",
        "showed" to "show", "shown" to "show",
        "forgot" to "forget", "forgotten" to "forget",
        "forgave" to "forgive", "forgiven" to "forgive",
        "hid" to "hide", "hidden" to "hide",
        "bit" to "bite", "bitten" to "bite",
        "ran" to "run", "sang" to "sing", "sung" to "sing",
        "rang" to "ring", "rung" to "ring",
        "drank" to "drink", "drunk" to "drink",
        "swam" to "swim", "swum" to "swim",
        "sank" to "sink", "sunk" to "sink",
        "sat" to "sit", "stood" to "stand", "understood" to "understand",
        "won" to "win", "lost" to "lose",
        "wore" to "wear", "worn" to "wear",
        "tore" to "tear", "torn" to "tear",
        "bore" to "bear", "born" to "bear", "borne" to "bear",
        "swore" to "swear", "sworn" to "swear",
        "shot" to "shoot", "hung" to "hang", "dug" to "dig",
        "stuck" to "stick", "struck" to "strike",
        "spat" to "spit", "sent" to "send", "spent" to "spend",
        "lent" to "lend", "bent" to "bend", "built" to "build",
        "paid" to "pay", "laid" to "lay", "heard" to "hear",
        "dealt" to "deal", "meant" to "mean",
        "dreamt" to "dream", "learnt" to "learn", "burnt" to "burn",
        "smelt" to "smell", "spelt" to "spell", "shone" to "shine",
        "froze" to "freeze", "frozen" to "freeze",
        "stole" to "steal", "stolen" to "steal",
        "shook" to "shake", "shaken" to "shake",
        "mistook" to "mistake", "mistaken" to "mistake",
        // irregular plurals
        "children" to "child", "men" to "man", "women" to "woman",
        "feet" to "foot", "teeth" to "tooth", "geese" to "goose",
        "mice" to "mouse", "oxen" to "ox", "people" to "person",
        "leaves" to "leaf", "knives" to "knife", "lives" to "life",
        "wives" to "wife", "wolves" to "wolf", "halves" to "half",
        "shelves" to "shelf", "thieves" to "thief", "loaves" to "loaf",
        "criteria" to "criterion", "phenomena" to "phenomenon", "analyses" to "analysis",
        // irregular comparatives & superlatives
        "better" to "good", "best" to "good",
        "worse" to "bad", "worst" to "bad",
        "less" to "little", "least" to "little",
        "more" to "much", "most" to "much",
        "farther" to "far", "farthest" to "far",
        "further" to "far", "furthest" to "far",
        "elder" to "old", "eldest" to "old"
    )

    fun normalizeLookupWord(raw: String): String {
        var word = raw.trim().trim(
            '"', '\'', '“', '”', '‘', '’', '.', ',', ';', ':', '!', '?', '(', ')', '[', ']',
            '。', '，', '、', '；', '：', '！', '？', '（', '）', '【', '】', '《', '》', '「', '」', '『', '』', '…', '—'
        )
        if (word.endsWith("'s", ignoreCase = true) || word.endsWith("’s", ignoreCase = true)) {
            word = word.dropLast(2)
        }
        return word.trim()
    }

    /**
     * Generates ranked lemma candidates for an English inflected word.
     * Example: went -> [go], studied -> [study], running -> [run], boxes -> [box].
     */
    fun guessLemmas(rawWord: String): List<String> {
        val w = normalizeLookupWord(rawWord).lowercase()
        if (w.length < 2) return emptyList()
        val out = LinkedHashSet<String>()

        IRREGULAR_LEMMAS[w]?.let { out.add(it) }
        if (w.length < 3) {
            out.remove(w)
            return out.toList()
        }

        if (w.endsWith("'s") && w.length > 3) out.add(w.dropLast(2))
        if (w.endsWith("ies") && w.length > 4) out.add(w.dropLast(3) + "y")
        if (w.endsWith("ves") && w.length > 4) {
            out.add(w.dropLast(3) + "f")
            out.add(w.dropLast(3) + "fe")
        }
        if (w.endsWith("ses") || w.endsWith("xes") || w.endsWith("zes") ||
            w.endsWith("ches") || w.endsWith("shes")
        ) {
            if (w.length > 4) out.add(w.dropLast(2))
        }
        if (w.endsWith("es") && w.length > 3) {
            out.add(w.dropLast(2))
            out.add(w.dropLast(1))
        }
        if (w.endsWith("s") && !w.endsWith("ss") && w.length > 3) {
            out.add(w.dropLast(1))
        }
        if (w.endsWith("ied") && w.length > 4) {
            out.add(w.dropLast(3) + "y")
        }
        if (w.endsWith("ed") && w.length > 3) {
            val stem = w.dropLast(2)
            if (stem.length >= 3 && stem.last() == stem[stem.length - 2]) {
                out.add(stem.dropLast(1))
            }
            out.add(stem)
            out.add(stem + "e")
        }
        if (w.endsWith("ing") && w.length > 4) {
            val stem = w.dropLast(3)
            if (stem.length >= 3 && stem.last() == stem[stem.length - 2]) {
                out.add(stem.dropLast(1))
            }
            out.add(stem)
            out.add(stem + "e")
        }
        if (w.endsWith("ier") && w.length > 4) {
            out.add(w.dropLast(3) + "y")
        }
        if (w.endsWith("er") && w.length > 3) {
            val stem = w.dropLast(2)
            if (stem.length >= 3 && stem.last() == stem[stem.length - 2]) {
                out.add(stem.dropLast(1))
            }
            out.add(stem)
            out.add(stem + "e")
        }
        if (w.endsWith("iest") && w.length > 5) {
            out.add(w.dropLast(4) + "y")
        }
        if (w.endsWith("est") && w.length > 4) {
            val stem = w.dropLast(3)
            if (stem.length >= 3 && stem.last() == stem[stem.length - 2]) {
                out.add(stem.dropLast(1))
            }
            out.add(stem)
            out.add(stem + "e")
        }

        out.remove(w)
        return out.toList()
    }

    /**
     * Extracts base form (code "0") from ECDICT `exchange` field, e.g. `0:study/1:ed`.
     */
    fun extractLemmaFromExchange(exchange: String?): String? {
        if (exchange.isNullOrBlank()) return null
        exchange.split('/').forEach { item ->
            val idx = item.indexOf(':')
            if (idx > 0 && item.substring(0, idx).trim() == "0") {
                val base = item.substring(idx + 1).trim()
                if (base.isNotEmpty()) return base
            }
        }
        return null
    }
}

object DictQueryRouter {
    private val PINYIN_WITH_TONE_RE = Regex("^[A-Za-zāáǎàōóǒòēéěèīíǐìūúǔùǖǘǚǜüńňǹḿê]+$")
    private val ASCII_WORD_RE = Regex("^[A-Za-z][A-Za-z'\\-\\s]{0,63}$")
    private val WS_RE = Regex("\\s+")

    private val TONE_MAP = mapOf(
        'ā' to 'a', 'á' to 'a', 'ǎ' to 'a', 'à' to 'a',
        'ō' to 'o', 'ó' to 'o', 'ǒ' to 'o', 'ò' to 'o',
        'ē' to 'e', 'é' to 'e', 'ě' to 'e', 'è' to 'e',
        'ī' to 'i', 'í' to 'i', 'ǐ' to 'i', 'ì' to 'i',
        'ū' to 'u', 'ú' to 'u', 'ǔ' to 'u', 'ù' to 'u',
        'ǖ' to 'v', 'ǘ' to 'v', 'ǚ' to 'v', 'ǜ' to 'v', 'ü' to 'v',
        'ń' to 'n', 'ň' to 'n', 'ǹ' to 'n', 'ḿ' to 'm',
        'ê' to 'e'
    )

    private val TAG_LABELS = mapOf(
        "zk" to "中考",
        "gk" to "高考",
        "cet4" to "四级",
        "cet6" to "六级",
        "ky" to "考研",
        "toefl" to "托福",
        "ielts" to "雅思",
        "gre" to "GRE"
    )

    fun isCjkChar(c: Char): Boolean =
        c in '\u4E00'..'\u9FFF' || c in '\u3400'..'\u4DBF'

    fun containsCjk(text: String): Boolean = text.any { isCjkChar(it) }

    fun isSingleCjk(text: String): Boolean {
        val t = text.trim()
        return t.length == 1 && isCjkChar(t[0])
    }

    fun hasPinyinToneMark(text: String): Boolean = text.any { it in TONE_MAP }

    fun stripPinyinTone(pinyin: String): String {
        val sb = StringBuilder(pinyin.length)
        for (ch in pinyin.trim().lowercase()) {
            val mapped = TONE_MAP[ch] ?: ch
            if (mapped in 'a'..'z') sb.append(mapped)
        }
        return sb.toString()
    }

    fun isPinyinCandidate(query: String): Boolean {
        val t = query.trim()
        return t.length in 1..16 && PINYIN_WITH_TONE_RE.matches(t)
    }

    /**
     * Routes lookup queries into English, Pinyin (only when tone marks explicitly present),
     * Single CJK char, or Multi-CJK word/idiom/phrase.
     */
    fun classify(rawQuery: String): DictQueryType {
        val q = rawQuery.trim()
        if (q.isEmpty()) return DictQueryType.EMPTY
        if (containsCjk(q)) {
            val cjkOnly = q.filter { isCjkChar(it) }
            // 带引号/句号等标点的单汉字（如「学」、学。）也应精确路由到 SINGLE_CJK
            val hasAsciiLetter = q.any { it in 'a'..'z' || it in 'A'..'Z' }
            return if (cjkOnly.length == 1 && !hasAsciiLetter) {
                DictQueryType.SINGLE_CJK
            } else {
                DictQueryType.MULTI_CJK
            }
        }
        if (hasPinyinToneMark(q) && isPinyinCandidate(q)) {
            return DictQueryType.PINYIN
        }
        if (ASCII_WORD_RE.matches(q) || q.any { it in 'a'..'z' || it in 'A'..'Z' }) {
            return DictQueryType.ENGLISH
        }
        // 纯标点符号（无汉字也无英文字母数字）直接归为空查询，避免无意义 SQL 检索
        if (q.none { it.isLetterOrDigit() }) {
            return DictQueryType.EMPTY
        }
        return DictQueryType.MULTI_CJK
    }

    fun formatTagLabels(rawTag: String?, oxford: Int, collins: Int): String? {
        val labels = mutableListOf<String>()
        rawTag?.trim()
            ?.split(WS_RE)
            ?.filter { it.isNotBlank() }
            ?.forEach { token ->
                TAG_LABELS[token.lowercase()]?.let { labels.add(it) }
            }
        if (oxford == 1) labels.add("牛津核心")
        if (collins > 0) labels.add("柯林斯${collins}★")
        return labels.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    fun firstBrief(raw: String, maxLen: Int = 56): String {
        val clean = raw.replace('\r', ' ').replace('\n', ' ').replace(WS_RE, " ").trim()
        return if (clean.length <= maxLen) clean else clean.take(maxLen - 1) + "…"
    }

    fun extractCjkCore(raw: String): String =
        raw.filter { isCjkChar(it) }
}
