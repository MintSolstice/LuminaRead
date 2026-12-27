package com.luminaread.app.core.reader

import android.content.Context
import com.github.liuyueyi.quick.transfer.ChineseUtils
import com.luminaread.app.core.model.ChapterBlock
import com.luminaread.app.core.model.ChapterContent
import com.luminaread.app.data.prefs.ChineseConvertMode
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream

/**
 * OpenCC 短语级离线简繁转换引擎（Apache-2.0 BYVoid/OpenCC 42k+ 短语词典优先 + `quick-chinese-transfer` 兜底）：
 * - 彻底消灭单字替换导致的经典歧义错字（如「皇后/以后」「头发/发展」「干杯/干燥」「家里/五里路」）；
 * - 当模式为 [ChineseConvertMode.NONE] 时零开销直返原引用，绝不提前加载词典占用内存；
 * - 纯 Kotlin 前缀长度最大正向匹配（FMM），无原生 `.so` 依赖，毫秒级加载与转换。
 */
object ChineseConverter {

    private class PhraseDict(
        val phrases: HashMap<String, String>,
        val maxKeyLen: Int,
        val firstCharMaxLen: HashMap<Char, Int>
    ) {
        fun convert(text: String): String {
            val n = text.length
            val out = StringBuilder(n)
            var i = 0
            while (i < n) {
                val ch = text[i]
                val maxLenHere = firstCharMaxLen[ch]
                if (maxLenHere == null) {
                    out.append(ch)
                    i++
                    continue
                }
                val limit = minOf(maxLenHere, n - i)
                var matchedLen = 0
                var matchedVal: String? = null
                var len = limit
                while (len >= 1) {
                    val sub = text.substring(i, i + len)
                    val hit = phrases[sub]
                    if (hit != null) {
                        matchedLen = len
                        matchedVal = hit
                        break
                    }
                    len--
                }
                if (matchedVal != null) {
                    out.append(matchedVal)
                    i += matchedLen
                } else {
                    out.append(ch)
                    i++
                }
            }
            return out.toString()
        }
    }

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var stDict: PhraseDict? = null

    @Volatile
    private var tsDict: PhraseDict? = null

    private val loadLock = Any()

    fun initAssets(context: Context) {
        appContext = context.applicationContext
    }

    /** 供 JVM 单元测试直接注入预打包 OpenCC `.tsv.gz` 流进行全真验证。 */
    internal fun loadDictionariesFromStreams(
        stGzipStream: InputStream?,
        tsGzipStream: InputStream?
    ) {
        synchronized(loadLock) {
            if (stGzipStream != null) {
                stDict = parseGzipDict(stGzipStream)
            }
            if (tsGzipStream != null) {
                tsDict = parseGzipDict(tsGzipStream)
            }
        }
    }

    internal fun isOpenCcReady(mode: ChineseConvertMode): Boolean = when (mode) {
        ChineseConvertMode.TO_TRADITIONAL -> ensureDictLoaded(isToTraditional = true) != null
        ChineseConvertMode.TO_SIMPLIFIED -> ensureDictLoaded(isToTraditional = false) != null
        ChineseConvertMode.NONE -> true
    }

    private fun ensureDictLoaded(isToTraditional: Boolean): PhraseDict? {
        val cached = if (isToTraditional) stDict else tsDict
        if (cached != null) return cached
        val ctx = appContext ?: return null
        return synchronized(loadLock) {
            val again = if (isToTraditional) stDict else tsDict
            if (again != null) return@synchronized again
            val plainPath = if (isToTraditional) "opencc/st_phrases.tsv" else "opencc/ts_phrases.tsv"
            val gzPath = "$plainPath.gz"
            val loaded = runCatching {
                try {
                    ctx.assets.open(plainPath).use { parsePlainTsvDict(it) }
                } catch (_: java.io.FileNotFoundException) {
                    ctx.assets.open(gzPath).use { parseGzipDict(it) }
                }
            }.getOrNull()
            if (isToTraditional) stDict = loaded else tsDict = loaded
            loaded
        }
    }

    private fun parseGzipDict(input: InputStream): PhraseDict =
        GZIPInputStream(input.buffered(32768), 32768).use { parsePlainTsvDict(it) }

    private fun parsePlainTsvDict(input: InputStream): PhraseDict {
        val phrases = HashMap<String, String>(48_000)
        val firstCharMaxLen = HashMap<Char, Int>(8_192)
        var maxLen = 1
        BufferedReader(InputStreamReader(input.buffered(32768), Charsets.UTF_8), 32768).use { reader ->
            while (true) {
                val line = reader.readLine() ?: break
                val tab = line.indexOf('\t')
                if (tab <= 0 || tab >= line.length - 1) continue
                val key = line.substring(0, tab)
                val value = line.substring(tab + 1)
                phrases[key] = value
                val kLen = key.length
                if (kLen > maxLen) maxLen = kLen
                val first = key[0]
                val prev = firstCharMaxLen[first]
                if (prev == null || kLen > prev) {
                    firstCharMaxLen[first] = kLen
                }
            }
        }
        return PhraseDict(phrases = phrases, maxKeyLen = maxLen, firstCharMaxLen = firstCharMaxLen)
    }

    fun convert(text: String, mode: ChineseConvertMode): String {
        if (mode == ChineseConvertMode.NONE || text.isEmpty()) return text
        return runCatching {
            when (mode) {
                ChineseConvertMode.NONE -> text
                ChineseConvertMode.TO_SIMPLIFIED -> {
                    ensureDictLoaded(isToTraditional = false)?.convert(text) ?: ChineseUtils.t2s(text)
                }
                ChineseConvertMode.TO_TRADITIONAL -> {
                    ensureDictLoaded(isToTraditional = true)?.convert(text) ?: ChineseUtils.s2t(text)
                }
            }
        }.getOrDefault(text)
    }

    fun convertChapter(chapter: ChapterContent, mode: ChineseConvertMode): ChapterContent {
        if (mode == ChineseConvertMode.NONE) return chapter
        val convertedBlocks = chapter.blocks.map { block ->
            when (block) {
                is ChapterBlock.Paragraph -> block.copy(text = convert(block.text, mode))
                is ChapterBlock.Heading -> block.copy(text = convert(block.text, mode))
                is ChapterBlock.BlockQuote -> block.copy(
                    text = convert(block.text, mode),
                    attribution = block.attribution?.let { convert(it, mode) }
                )
                is ChapterBlock.ListItem -> block.copy(text = convert(block.text, mode))
                is ChapterBlock.FootnoteBlock -> block.copy(text = convert(block.text, mode))
                is ChapterBlock.ImageBlock -> block.copy(
                    alt = block.alt?.let { convert(it, mode) },
                    caption = block.caption?.let { convert(it, mode) }
                )
                is ChapterBlock.CodeBlock -> block
                is ChapterBlock.Divider -> block
            }
        }
        val convertedPlain = convert(chapter.plainText, mode)
        return chapter.copy(
            title = convert(chapter.title, mode),
            blocks = convertedBlocks,
            plainText = convertedPlain,
            charCount = convertedPlain.length
        )
    }
}
