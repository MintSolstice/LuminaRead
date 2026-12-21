package com.luminaread.app.core.tts

data class SpeechSentence(
    val index: Int,
    val text: String,
    val startOffset: Int,
    val endOffset: Int,
    val role: SpeechRole = SpeechRole.NARRATION
)

/**
 * Splits chapter plain text into speakable sentences while strictly preserving
 * original `(startOffset, endOffset)` indices for synchronized reader highlighting.
 */
object SentenceSplitter {
    private val STRONG_ENDINGS = setOf('。', '！', '？', '!', '?', '；', ';', '\n', '\r')
    private val SOFT_BREAKS = setOf('，', ',', '、', '：', ':', '—', '…')
    private val TRAILING_CLOSERS = setOf('”', '’', '"', '\'', '」', '』', '）', ')', '】', ']', '》', '>')

    fun split(plainText: String, maxLen: Int = 120): List<SpeechSentence> {
        if (plainText.isEmpty()) return emptyList()
        val safeMax = maxLen.coerceAtLeast(16)
        val out = mutableListOf<SpeechSentence>()

        var segStart = 0
        var i = 0
        val n = plainText.length

        fun emit(rawStart: Int, rawEnd: Int) {
            var s = rawStart
            var e = rawEnd
            while (s < e && plainText[s].isWhitespace()) s++
            while (e > s && plainText[e - 1].isWhitespace()) e--
            if (s >= e) return

            val slice = plainText.substring(s, e)
            // Skip pure punctuation / divider lines with no spoken characters.
            if (!slice.any { it.isLetterOrDigit() }) return

            if (slice.length <= safeMax) {
                out.add(
                    SpeechSentence(
                        index = out.size,
                        text = slice,
                        startOffset = s,
                        endOffset = e
                    )
                )
            } else {
                splitOverlong(plainText, s, e, safeMax, out)
            }
        }

        while (i < n) {
            val ch = plainText[i]
            if (ch in STRONG_ENDINGS) {
                var end = i + 1
                // Keep consecutive sentence marks / closing quotes attached to the sentence.
                while (end < n && (plainText[end] in TRAILING_CLOSERS || plainText[end] in setOf('。', '！', '？', '!', '?', '…'))) {
                    if (plainText[end] == '\n' || plainText[end] == '\r') break
                    end++
                }
                // Avoid splitting on decimal points like "3.14" (dot isn't in STRONG_ENDINGS anyway).
                emit(segStart, end)
                segStart = end
                i = end
            } else if (ch == '.' && isEnglishSentenceBoundary(plainText, i)) {
                var end = i + 1
                while (end < n && plainText[end] in TRAILING_CLOSERS) end++
                emit(segStart, end)
                segStart = end
                i = end
            } else {
                i++
            }
        }
        if (segStart < n) {
            emit(segStart, n)
        }
        return out
    }

    /**
     * MultiTTS-style multi-role splitter: separates narration and dialogue quotes,
     * infers male/female speaker role from attribution cues, remembered chapter character
     * names, and alternating pure dialogue lines, while strictly preserving original
     * `(startOffset, endOffset)` indices for synchronized highlighting.
     */
    fun splitWithRoles(plainText: String, maxLen: Int = 120): List<SpeechSentence> {
        if (plainText.isEmpty()) return emptyList()
        val safeMax = maxLen.coerceAtLeast(16)
        val out = mutableListOf<SpeechSentence>()
        val speakerMemory = HashMap<String, SpeechRole>()
        var lastDialogueRole: SpeechRole? = null
        var prevParagraphTail = ""

        var paraStart = 0
        val len = plainText.length
        while (paraStart < len) {
            var paraEnd = plainText.indexOf('\n', paraStart)
            if (paraEnd < 0) paraEnd = len
            val rawParaEnd = if (paraEnd > paraStart && plainText[paraEnd - 1] == '\r') paraEnd - 1 else paraEnd

            if (rawParaEnd > paraStart) {
                val paraText = plainText.substring(paraStart, rawParaEnd)
                updateSpeakerMemoryFromParagraph(paraText, speakerMemory)

                val segments = extractDialogueSegments(paraText)
                var hasDialogueInPara = false
                for (seg in segments) {
                    if (seg.isDialogue) {
                        hasDialogueInPara = true
                        val beforeWindow = if (seg.start > 0) {
                            paraText.substring((seg.start - 48).coerceAtLeast(0), seg.start)
                        } else {
                            prevParagraphTail
                        }
                        val afterWindow = paraText.substring(
                            seg.end,
                            (seg.end + 32).coerceAtMost(paraText.length)
                        )
                        val inferred = inferDialogueRole(
                            beforeText = beforeWindow,
                            afterText = afterWindow,
                            speakerMemory = speakerMemory,
                            lastDialogueRole = lastDialogueRole
                        )
                        lastDialogueRole = inferred
                        emitRangeWithRole(
                            plainText = plainText,
                            start = paraStart + seg.start,
                            end = paraStart + seg.end,
                            maxLen = safeMax,
                            role = inferred,
                            out = out
                        )
                    } else {
                        emitRangeWithRole(
                            plainText = plainText,
                            start = paraStart + seg.start,
                            end = paraStart + seg.end,
                            maxLen = safeMax,
                            role = SpeechRole.NARRATION,
                            out = out
                        )
                    }
                }
                if (!hasDialogueInPara) {
                    val trimmedTail = paraText.trim()
                    if (trimmedTail.isNotEmpty()) {
                        prevParagraphTail = trimmedTail.takeLast(36)
                    }
                } else {
                    val lastNarration = segments.lastOrNull { !it.isDialogue }
                        ?.let { paraText.substring(it.start, it.end).trim() }
                        .orEmpty()
                    prevParagraphTail = lastNarration.takeLast(36)
                }
            }

            paraStart = paraEnd + 1
        }
        return out
    }

    private data class TextSegment(val start: Int, val end: Int, val isDialogue: Boolean)

    private val QUOTE_PAIRS: Map<Char, Char> = mapOf(
        '“' to '”',
        '「' to '」',
        '『' to '』'
    )

    private val FEMALE_CUES = listOf(
        "她", "少女", "女子", "女孩", "姑娘", "小姐", "夫人", "师姐", "师妹", "圣女", "仙子",
        "公主", "皇后", "母后", "母亲", "妈妈", "姐姐", "妹妹", "阿姨", "婆婆", "奶奶", "老妪",
        "女修", "学姐", "学妹", "妻子", "娘子", "嫂子", "丫鬟", "侍女", "小丫头", "美妇", "御姐",
        "萝莉", "娇笑", "娇声", "娇嗔", "红唇", "俏脸"
    )

    private val MALE_CUES = listOf(
        "他", "少年", "男子", "男孩", "青年", "大汉", "壮汉", "老者", "老头", "老人", "师兄",
        "师弟", "师父", "师傅", "长老", "宗主", "皇帝", "陛下", "王爷", "殿下", "公子", "少爷",
        "父亲", "爸爸", "哥哥", "弟弟", "叔叔", "大叔", "爷爷", "老夫", "本座", "小子", "兄弟",
        "男人", "汉子", "将军", "统领", "沉声", "朗声"
    )

    private val SPEAK_VERB_RE = Regex("(笑道|说道|问道|喊道|喝道|叹道|答道|回道|叫道|冷哼|惊呼|低语|轻声|沉声|朗声|娇声|开口|道|说|问|笑|喊|喝|叹|答|叫)")
    private val NAME_BEFORE_SPEAK_RE = Regex("([\\u4e00-\\u9fa5]{2,3})(?:冷|轻|微|淡|大|沉|朗|娇|笑|叹|急|缓|低)?(?:笑道|说道|问道|喊道|喝道|叹道|答道|回道|叫道|冷哼|惊呼|低语|轻声|开口|道|说|问|笑|喊|喝|叹|答|叫)")
    private val NAME_PRONOUN_BIND_RE = Regex("(?:^|[。！？；，\\s])([\\u4e00-\\u9fa5]{2,3})[^。！？；\\n]{0,12}?[，,]?\\s*(她|他)")
    private val PRONOUN_CALL_NAME_RE = Regex("(她|他)(?:叫|名为|叫做)([\\u4e00-\\u9fa5]{2,3})")
    private val TRAILING_VERB_CHARS = setOf(
        '看', '说', '笑', '听', '想', '走', '站', '坐', '点', '摇', '微', '轻', '冷', '淡',
        '低', '抬', '转', '皱', '伸', '挥', '眨', '叹', '问', '喊', '答', '回', '把', '将',
        '对', '向', '往', '从', '被', '在', '正', '刚', '又', '也', '都', '就', '便', '却',
        '只', '还', '已', '不', '没', '很', '真', '好', '了', '着', '的', '地', '得'
    )
    private val STOP_NAMES = setOf(
        "自己", "这时", "此时", "于是", "突然", "忽然", "然后", "不过", "只是", "可是", "还是",
        "他们", "她们", "我们", "你们", "两人", "众人", "大家", "闻言", "见状", "不由", "不禁",
        "立刻", "马上", "连忙", "赶紧", "一边", "似乎", "好像", "应该", "已经", "没有", "不是",
        "看着", "听到", "看到", "说着", "笑着", "问道", "说道", "回答", "开口", "低头", "抬头"
    )

    private fun extractDialogueSegments(para: String): List<TextSegment> {
        val out = mutableListOf<TextSegment>()
        var cursor = 0
        var i = 0
        val n = para.length
        while (i < n) {
            val ch = para[i]
            val closing = QUOTE_PAIRS[ch]
            if (closing != null) {
                val closeIdx = para.indexOf(closing, i + 1)
                if (closeIdx > i + 1) {
                    if (i > cursor) out.add(TextSegment(cursor, i, isDialogue = false))
                    out.add(TextSegment(i, closeIdx + 1, isDialogue = true))
                    cursor = closeIdx + 1
                    i = closeIdx + 1
                    continue
                }
            } else if (ch == '"') {
                val closeIdx = para.indexOf('"', i + 1)
                if (closeIdx > i + 1 && para.substring(i + 1, closeIdx).any { it in '\u4e00'..'\u9fff' }) {
                    if (i > cursor) out.add(TextSegment(cursor, i, isDialogue = false))
                    out.add(TextSegment(i, closeIdx + 1, isDialogue = true))
                    cursor = closeIdx + 1
                    i = closeIdx + 1
                    continue
                }
            }
            i++
        }
        if (cursor < n) {
            out.add(TextSegment(cursor, n, isDialogue = false))
        }
        return out
    }

    private fun updateSpeakerMemoryFromParagraph(para: String, memory: MutableMap<String, SpeechRole>) {
        // Strip quoted dialogue so we only learn names from narration.
        val narration = extractDialogueSegments(para)
            .filterNot { it.isDialogue }
            .joinToString("，") { para.substring(it.start, it.end) }
        if (narration.isBlank()) return

        PRONOUN_CALL_NAME_RE.findAll(narration).forEach { m ->
            val role = if (m.groupValues[1] == "她") SpeechRole.DIALOGUE_FEMALE else SpeechRole.DIALOGUE_MALE
            val name = m.groupValues[2]
            if (name !in STOP_NAMES) memory[name] = role
        }
        NAME_PRONOUN_BIND_RE.findAll(narration).forEach { m ->
            val rawName = m.groupValues[1]
            val name = if (rawName.length == 3 && rawName[2] in TRAILING_VERB_CHARS) {
                rawName.substring(0, 2)
            } else {
                rawName
            }
            val pronoun = m.groupValues[2]
            if (name !in STOP_NAMES && name.length in 2..3 && !name.contains('的') && !name.contains('了') && !name.contains('着') && !name.contains('在')) {
                val role = if (pronoun == "她") SpeechRole.DIALOGUE_FEMALE else SpeechRole.DIALOGUE_MALE
                memory[name] = role
            }
        }
    }

    private fun inferDialogueRole(
        beforeText: String,
        afterText: String,
        speakerMemory: Map<String, SpeechRole>,
        lastDialogueRole: SpeechRole?
    ): SpeechRole {
        val beforeScore = scoreAttributionWindow(beforeText, preferEnd = true, speakerMemory = speakerMemory)
        val afterScore = scoreAttributionWindow(afterText, preferEnd = false, speakerMemory = speakerMemory)

        val totalFemale = beforeScore.first + afterScore.first
        val totalMale = beforeScore.second + afterScore.second

        return when {
            totalFemale > totalMale -> SpeechRole.DIALOGUE_FEMALE
            totalMale > totalFemale -> SpeechRole.DIALOGUE_MALE
            lastDialogueRole == SpeechRole.DIALOGUE_MALE -> SpeechRole.DIALOGUE_FEMALE
            lastDialogueRole == SpeechRole.DIALOGUE_FEMALE -> SpeechRole.DIALOGUE_MALE
            else -> SpeechRole.DIALOGUE_MALE
        }
    }

    private fun scoreAttributionWindow(
        window: String,
        preferEnd: Boolean,
        speakerMemory: Map<String, SpeechRole>
    ): Pair<Int, Int> {
        if (window.isBlank()) return 0 to 0
        var female = 0
        var male = 0

        val verbMatch = if (preferEnd) {
            SPEAK_VERB_RE.findAll(window).lastOrNull()
        } else {
            SPEAK_VERB_RE.find(window)
        }
        val focusClause = if (verbMatch != null && preferEnd) {
            val clauseStart = window.substring(0, verbMatch.range.first)
                .lastIndexOfAny(charArrayOf('。', '！', '？', '，', '；', '”', '」', '』'))
                .let { if (it >= 0) it + 1 else 0 }
            window.substring(clauseStart, verbMatch.range.last + 1)
        } else if (verbMatch != null) {
            window.substring(0, (verbMatch.range.last + 1).coerceAtMost(window.length))
        } else {
            window
        }

        // First check explicit cues in the focused clause (closest to the speaking verb).
        fun addCueScores(text: String, weight: Int) {
            var bestFemalePos = -1
            var bestMalePos = -1
            for (cue in FEMALE_CUES) {
                val idx = if (preferEnd) text.lastIndexOf(cue) else text.indexOf(cue)
                if (idx >= 0) {
                    female += weight
                    if (bestFemalePos < 0 || (preferEnd && idx > bestFemalePos) || (!preferEnd && idx < bestFemalePos)) {
                        bestFemalePos = idx
                    }
                }
            }
            for (cue in MALE_CUES) {
                val idx = if (preferEnd) text.lastIndexOf(cue) else text.indexOf(cue)
                if (idx >= 0) {
                    male += weight
                    if (bestMalePos < 0 || (preferEnd && idx > bestMalePos) || (!preferEnd && idx < bestMalePos)) {
                        bestMalePos = idx
                    }
                }
            }
            // Slight proximity bonus when both pronouns appear (e.g. "她看着他笑道").
            if (bestFemalePos >= 0 && bestMalePos >= 0) {
                if (preferEnd) {
                    if (bestFemalePos > bestMalePos) female += 1 else male += 1
                } else {
                    if (bestFemalePos < bestMalePos) female += 1 else male += 1
                }
            }
        }

        addCueScores(focusClause, weight = 4)
        if (female == 0 && male == 0) {
            // Check remembered speaker names before falling back to full window.
            val nameCandidates = NAME_BEFORE_SPEAK_RE.findAll(focusClause).map { it.groupValues[1] }.toList()
            for (candidate in nameCandidates) {
                speakerMemory[candidate]?.let { role ->
                    if (role == SpeechRole.DIALOGUE_FEMALE) female += 5 else male += 5
                }
            }
            if (female == 0 && male == 0 && speakerMemory.isNotEmpty()) {
                for ((name, role) in speakerMemory) {
                    if (focusClause.contains(name)) {
                        if (role == SpeechRole.DIALOGUE_FEMALE) female += 3 else male += 3
                    }
                }
            }
        }
        if (female == 0 && male == 0 && focusClause != window) {
            addCueScores(window, weight = 2)
        }
        return female to male
    }

    private fun emitRangeWithRole(
        plainText: String,
        start: Int,
        end: Int,
        maxLen: Int,
        role: SpeechRole,
        out: MutableList<SpeechSentence>
    ) {
        if (start >= end) return
        val slice = plainText.substring(start, end)
        val subSentences = split(slice, maxLen = maxLen)
        for (sub in subSentences) {
            out.add(
                SpeechSentence(
                    index = out.size,
                    text = sub.text,
                    startOffset = start + sub.startOffset,
                    endOffset = start + sub.endOffset,
                    role = role
                )
            )
        }
    }

    private fun splitOverlong(
        fullText: String,
        start: Int,
        end: Int,
        maxLen: Int,
        out: MutableList<SpeechSentence>
    ) {
        var cursor = start
        while (cursor < end) {
            while (cursor < end && fullText[cursor].isWhitespace()) cursor++
            if (cursor >= end) break

            val remaining = end - cursor
            if (remaining <= maxLen) {
                var trimmedEnd = end
                while (trimmedEnd > cursor && fullText[trimmedEnd - 1].isWhitespace()) trimmedEnd--
                val chunk = fullText.substring(cursor, trimmedEnd)
                if (chunk.any { it.isLetterOrDigit() }) {
                    out.add(SpeechSentence(out.size, chunk, cursor, trimmedEnd))
                }
                break
            }

            val hardEnd = (cursor + maxLen).coerceAtMost(end)
            // Prefer breaking at the rightmost soft punctuation in the second half of the window.
            val searchFrom = (cursor + maxLen / 3).coerceAtMost(hardEnd)
            var breakIdx = -1
            for (pos in hardEnd - 1 downTo searchFrom) {
                if (fullText[pos] in SOFT_BREAKS) {
                    breakIdx = pos + 1
                    break
                }
            }
            if (breakIdx <= cursor) {
                // Fallback: whitespace boundary for English text.
                for (pos in hardEnd - 1 downTo searchFrom) {
                    if (fullText[pos].isWhitespace()) {
                        breakIdx = pos
                        break
                    }
                }
            }
            if (breakIdx <= cursor) {
                breakIdx = hardEnd
            }

            var pieceStart = cursor
            var pieceEnd = breakIdx
            while (pieceStart < pieceEnd && fullText[pieceStart].isWhitespace()) pieceStart++
            while (pieceEnd > pieceStart && fullText[pieceEnd - 1].isWhitespace()) pieceEnd--
            if (pieceStart < pieceEnd) {
                val chunk = fullText.substring(pieceStart, pieceEnd)
                if (chunk.any { it.isLetterOrDigit() }) {
                    out.add(SpeechSentence(out.size, chunk, pieceStart, pieceEnd))
                }
            }
            cursor = breakIdx
        }
    }

    private fun isEnglishSentenceBoundary(text: String, dotIndex: Int): Boolean {
        val next = text.getOrNull(dotIndex + 1) ?: return true
        if (!next.isWhitespace() && next !in TRAILING_CLOSERS) return false
        val prev = text.getOrNull(dotIndex - 1) ?: return false
        if (prev.isDigit()) return false
        // Avoid splitting right after common short abbreviations like "Mr.", "Dr."
        val wordStart = (dotIndex - 1 downTo 0)
            .takeWhile { text[it].isLetter() }
            .lastOrNull() ?: return true
        val prevWord = text.substring(wordStart, dotIndex).lowercase()
        return prevWord !in setOf("mr", "mrs", "ms", "dr", "prof", "st", "vs", "etc", "e.g", "i.e")
    }
}
