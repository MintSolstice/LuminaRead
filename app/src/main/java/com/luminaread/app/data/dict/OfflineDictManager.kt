package com.luminaread.app.data.dict

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.luminaread.app.core.model.DictLookupResult
import com.luminaread.app.core.model.OfflineDictApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * VPN-free offline bilingual dictionary engine backed by ECDICT (155k English entries)
 * and HanziDict (14.8k chars / 50k words / 30.8k idioms).
 */
class OfflineDictManager(private val context: Context) : OfflineDictApi {

    private val appCtx = context.applicationContext
    private val dictDir = File(appCtx.filesDir, "dict")
    private val ecdictFile = File(dictDir, "ecdict_v1.db")
    private val hanziFile = File(dictDir, "hanzi_dict_v1.db")

    private val initMutex = Mutex()
    private val dbLock = Any()

    @Volatile
    private var ecdictDb: SQLiteDatabase? = null

    @Volatile
    private var hanziDb: SQLiteDatabase? = null

    @Volatile
    private var ready: Boolean = false

    override fun isReady(): Boolean = ready && ecdictDb?.isOpen == true && hanziDb?.isOpen == true

    override suspend fun ensureReady(): Result<Unit> = withContext(Dispatchers.IO) {
        if (isReady()) return@withContext Result.success(Unit)
        initMutex.withLock {
            if (isReady()) return@withLock Result.success(Unit)
            runCatching {
                if (!dictDir.exists()) dictDir.mkdirs()
                cleanupStaleFiles()

                extractAssetIfNeeded(
                    targetFile = ecdictFile,
                    plainAssetPath = "dict/ecdict.db",
                    gzAssetPath = "dict/ecdict.db.gz",
                    minSizeBytes = 1_000_000L
                )
                extractAssetIfNeeded(
                    targetFile = hanziFile,
                    plainAssetPath = "dict/hanzi_dict.db",
                    gzAssetPath = "dict/hanzi_dict.db.gz",
                    minSizeBytes = 1_000_000L
                )

                try {
                    openDatabasesLocked()
                } catch (e: android.database.sqlite.SQLiteException) {
                    // 检测到磁盘 .db 损坏或被截断：释放句柄、删除坏库并自动重解自愈一次
                    close()
                    runCatching { ecdictFile.delete() }
                    runCatching { hanziFile.delete() }
                    extractAssetIfNeeded(ecdictFile, "dict/ecdict.db", "dict/ecdict.db.gz", 1_000_000L, forceReextract = true)
                    extractAssetIfNeeded(hanziFile, "dict/hanzi_dict.db", "dict/hanzi_dict.db.gz", 1_000_000L, forceReextract = true)
                    openDatabasesLocked()
                }
            }
        }
    }

    private fun openDatabasesLocked() {
        synchronized(dbLock) {
            try {
                if (ecdictDb?.isOpen != true) {
                    ecdictDb = SQLiteDatabase.openDatabase(
                        ecdictFile.absolutePath,
                        null,
                        SQLiteDatabase.OPEN_READONLY
                    )
                }
                if (hanziDb?.isOpen != true) {
                    hanziDb = SQLiteDatabase.openDatabase(
                        hanziFile.absolutePath,
                        null,
                        SQLiteDatabase.OPEN_READONLY
                    )
                }
                ready = true
            } catch (t: Throwable) {
                runCatching { ecdictDb?.close() }
                runCatching { hanziDb?.close() }
                ecdictDb = null
                hanziDb = null
                ready = false
                throw t
            }
        }
    }

    override suspend fun lookup(query: String): DictLookupResult? = withContext(Dispatchers.IO) {
        val raw = query.trim()
        if (raw.isEmpty()) return@withContext null
        if (ensureReady().isFailure) return@withContext null

        when (DictQueryRouter.classify(raw)) {
            DictQueryType.EMPTY -> null
            DictQueryType.ENGLISH -> lookupEnglish(raw)
            DictQueryType.PINYIN -> lookupByPinyin(raw)
            DictQueryType.SINGLE_CJK -> lookupSingleCjk(raw)
            DictQueryType.MULTI_CJK -> lookupMultiCjk(raw)
        }
    }

    override suspend fun searchPrefix(prefix: String, limit: Int): List<DictLookupResult> =
        withContext(Dispatchers.IO) {
            val q = prefix.trim()
            val safeLimit = limit.coerceIn(1, 100)
            if (q.isEmpty()) return@withContext emptyList()
            if (ensureReady().isFailure) return@withContext emptyList()

            val results = mutableListOf<DictLookupResult>()
            val seen = HashSet<String>()
            fun addUnique(item: DictLookupResult) {
                if (results.size >= safeLimit) return
                val key = item.word.lowercase()
                if (seen.add(key)) results.add(item)
            }

            if (DictQueryRouter.containsCjk(q)) {
                val cjk = DictQueryRouter.extractCjkCore(q).ifEmpty { q }
                searchCjkPrefix(cjk, safeLimit, ::addUnique)
            } else if (DictQueryRouter.hasPinyinToneMark(q)) {
                searchPinyinPrefix(q, safeLimit, ::addUnique)
            } else {
                searchEnglishPrefix(q, safeLimit, ::addUnique)
                // Also surface exact idiom abbreviation or pinyin hits when query looks like pinyin/abbr
                if (DictQueryRouter.isPinyinCandidate(q) && results.size < safeLimit) {
                    val remaining = safeLimit - results.size
                    searchIdiomAbbrAndPinyin(q, minOf(remaining, 8), ::addUnique)
                }
            }
            results
        }

    fun close() {
        synchronized(dbLock) {
            runCatching { ecdictDb?.close() }
            runCatching { hanziDb?.close() }
            ecdictDb = null
            hanziDb = null
            ready = false
        }
    }

    private fun cleanupStaleFiles() {
        dictDir.listFiles()?.forEach { f ->
            if (f.name.endsWith(".tmp")) {
                runCatching { f.delete() }
            }
        }
    }

    private fun extractAssetIfNeeded(
        targetFile: File,
        plainAssetPath: String,
        gzAssetPath: String,
        minSizeBytes: Long,
        forceReextract: Boolean = false
    ) {
        if (!forceReextract && targetFile.exists() && targetFile.length() >= minSizeBytes) return
        val tmpFile = File(dictDir, "${targetFile.name}.${System.nanoTime()}.tmp")
        val input: InputStream = try {
            BufferedInputStream(appCtx.assets.open(plainAssetPath), 65536)
        } catch (_: FileNotFoundException) {
            GZIPInputStream(BufferedInputStream(appCtx.assets.open(gzAssetPath), 65536), 65536)
        }
        try {
            input.use { src ->
                BufferedOutputStream(FileOutputStream(tmpFile), 65536).use { out ->
                    val buffer = ByteArray(32768)
                    while (true) {
                        val read = src.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                    }
                    out.flush()
                }
            }
            if (targetFile.exists()) targetFile.delete()
            if (!tmpFile.renameTo(targetFile)) {
                tmpFile.copyTo(targetFile, overwrite = true)
                tmpFile.delete()
            }
        } catch (t: Throwable) {
            runCatching { tmpFile.delete() }
            throw t
        }
    }

    private fun lookupEnglish(raw: String): DictLookupResult? {
        val db = ecdictDb ?: return null
        val cleaned = EnglishLemmatizer.normalizeLookupWord(raw)
        if (cleaned.isEmpty()) return null
        val lower = cleaned.lowercase()

        // 1. Direct match (case-insensitive via indexed sw column, preferring exact casing)
        val exact = queryEcdictBySw(db, lower, preferWord = cleaned)
        if (exact != null) {
            val exchangeLemma = EnglishLemmatizer.extractLemmaFromExchange(exact.exchange)
            val resolvedLemma = exchangeLemma?.takeIf { !it.equals(exact.word, ignoreCase = true) }
            return exact.copy(lemma = resolvedLemma, isExactMatch = true)
        }

        // 2. Irregular + rule-based lemmatization (e.g. went -> go, studied -> study, running -> run)
        for (candidate in EnglishLemmatizer.guessLemmas(cleaned)) {
            val hit = queryEcdictBySw(db, candidate, preferWord = candidate)
            if (hit != null) {
                return hit.copy(
                    lemma = hit.word,
                    isExactMatch = false
                )
            }
        }

        // 3. Fallback: check if query is actually a pinyin or idiom abbr (e.g. "hstz", "xue")
        if (DictQueryRouter.isPinyinCandidate(cleaned)) {
            return lookupByPinyin(cleaned)
        }
        return null
    }

    private fun queryEcdictBySw(
        db: SQLiteDatabase,
        swLower: String,
        preferWord: String
    ): DictLookupResult? {
        val sql = """
            SELECT word, phonetic, definition, translation, pos, tag, collins, oxford, frq, exchange
            FROM dict
            WHERE sw = ?
            ORDER BY CASE WHEN word = ? THEN 0 ELSE 1 END, oxford DESC, collins DESC,
                     CASE WHEN frq = 0 THEN 999999 ELSE frq END ASC
            LIMIT 1
        """.trimIndent()
        return runCatching {
            db.rawQuery(sql, arrayOf(swLower, preferWord)).use { c ->
                if (!c.moveToFirst()) return@use null
                val phonetic = c.getString(1).orEmpty().trim().ifEmpty { null }
                val rawTag = c.getString(5).orEmpty()
                val collins = c.getInt(6)
                val oxford = c.getInt(7)
                DictLookupResult(
                    word = c.getString(0),
                    phoneticUs = phonetic,
                    phoneticUk = phonetic,
                    definition = c.getString(2).orEmpty(),
                    translation = c.getString(3).orEmpty(),
                    pos = c.getString(4).orEmpty().ifBlank { null },
                    collins = collins,
                    oxford = oxford == 1,
                    tag = DictQueryRouter.formatTagLabels(rawTag, oxford, collins) ?: rawTag.ifBlank { null },
                    exchange = c.getString(9).orEmpty().ifBlank { null },
                    frq = c.getInt(8),
                    isExactMatch = true
                )
            }
        }.getOrNull()
    }

    private fun lookupSingleCjk(raw: String): DictLookupResult? {
        val ch = DictQueryRouter.extractCjkCore(raw).firstOrNull()?.toString() ?: return null
        val hDb = hanziDb ?: return null

        val hanziResult = runCatching {
            hDb.rawQuery(
                "SELECT ch, oldword, pinyin, radicals, strokes, structure, explanation, freq_rank FROM hanzi WHERE ch = ? LIMIT 1",
                arrayOf(ch)
            ).use { c ->
                if (!c.moveToFirst()) return@use null
                val oldWord = c.getString(1).orEmpty().trim()
                val pinyin = c.getString(2).orEmpty().trim()
                val radicals = c.getString(3).orEmpty().trim()
                val strokes = c.getInt(4)
                val structure = c.getString(5).orEmpty().trim()
                val explanation = c.getString(6).orEmpty().trim()
                val freqRank = c.getInt(7)

                val metaParts = buildList {
                    if (radicals.isNotEmpty()) add("部首 $radicals")
                    if (strokes > 0) add("${strokes}画")
                    if (structure.isNotEmpty()) add(structure)
                    if (oldWord.isNotEmpty() && oldWord != ch) add("繁 $oldWord")
                }

                val idioms = queryIdiomsByChar(hDb, ch, limit = 5)
                val zhEnglish = queryEnglishRefsForChinese(ch, limit = 3)

                val fullTranslation = buildString {
                    append(explanation)
                    if (idioms.isNotEmpty()) {
                        append("\n\n相关成语：")
                        idioms.forEach { (word, idiomPy, idiomExp) ->
                            append("\n· ")
                            append(word)
                            if (idiomPy.isNotBlank()) append("（$idiomPy）")
                            append("：")
                            append(DictQueryRouter.firstBrief(idiomExp, 42))
                        }
                    }
                }

                DictLookupResult(
                    word = ch,
                    phoneticUs = pinyin.ifEmpty { null },
                    translation = fullTranslation,
                    definition = zhEnglish,
                    pos = metaParts.joinToString(" · ").ifEmpty { null },
                    tag = "汉字",
                    frq = freqRank,
                    isExactMatch = true
                )
            }
        }.getOrNull()

        if (hanziResult != null) return hanziResult

        // Fallback to zh_idx English reference if rare char isn't in hanzi table
        val zhRef = queryEnglishRefsForChinese(ch, limit = 5)
        if (zhRef.isNotBlank()) {
            return DictLookupResult(
                word = ch,
                translation = zhRef,
                tag = "汉英参考",
                isExactMatch = true
            )
        }
        return null
    }

    private fun lookupMultiCjk(raw: String): DictLookupResult? {
        val cjk = DictQueryRouter.extractCjkCore(raw).ifEmpty { raw.trim() }
        val hDb = hanziDb

        if (hDb != null && cjk.length <= 12) {
            // 1. Exact idiom match
            val idiomHit = queryIdiomExact(hDb, cjk)
            if (idiomHit != null) return idiomHit

            // 2. Exact ci (word) match
            val ciHit = queryCiExact(hDb, cjk)
            if (ciHit != null) return ciHit
        }

        // 3. Fallback: English reverse lookup via zh_idx + char-by-char breakdown
        val englishRefs = queryEnglishRefsForChinese(cjk, limit = 5)
        val charBreakdowns = if (hDb != null && cjk.length in 2..12) {
            cjk.mapNotNull { ch ->
                if (!DictQueryRouter.isCjkChar(ch)) return@mapNotNull null
                runCatching {
                    hDb.rawQuery(
                        "SELECT pinyin, explanation FROM hanzi WHERE ch = ? LIMIT 1",
                        arrayOf(ch.toString())
                    ).use { c ->
                        if (!c.moveToFirst()) return@use null
                        val py = c.getString(0).orEmpty()
                        val brief = DictQueryRouter.firstBrief(c.getString(1).orEmpty(), 40)
                        "$ch ($py)：$brief"
                    }
                }.getOrNull()
            }
        } else {
            emptyList()
        }

        if (englishRefs.isBlank() && charBreakdowns.isEmpty()) return null

        val translation = buildString {
            if (charBreakdowns.isNotEmpty()) {
                append("逐字解析：\n")
                append(charBreakdowns.joinToString("\n"))
            } else {
                append(englishRefs)
            }
        }

        return DictLookupResult(
            word = cjk,
            translation = translation,
            definition = if (charBreakdowns.isNotEmpty()) englishRefs else "",
            tag = if (englishRefs.isNotBlank() && charBreakdowns.isEmpty()) "汉英反查" else "拆字参考",
            isExactMatch = false
        )
    }

    private fun lookupByPinyin(raw: String): DictLookupResult? {
        val hDb = hanziDb ?: return null
        val py = DictQueryRouter.stripPinyinTone(raw)
        if (py.isEmpty()) return null

        if (py.length >= 2) {
            val abbrIdiom = runCatching {
                hDb.rawQuery(
                    "SELECT word, pinyin, abbr, explanation, derivation, example FROM idiom WHERE abbr = ? LIMIT 1",
                    arrayOf(py)
                ).use { c ->
                    if (!c.moveToFirst()) return@use null
                    formatIdiomResult(
                        word = c.getString(0),
                        pinyin = c.getString(1).orEmpty(),
                        abbr = c.getString(2).orEmpty(),
                        explanation = c.getString(3).orEmpty(),
                        derivation = c.getString(4).orEmpty(),
                        example = c.getString(5).orEmpty(),
                        isExact = true
                    )
                }
            }.getOrNull()
            if (abbrIdiom != null) return abbrIdiom
        }

        return runCatching {
            hDb.rawQuery(
                """
                SELECT h.ch, h.pinyin, h.radicals, h.strokes, h.structure, h.explanation, h.freq_rank
                FROM pinyin_idx p
                JOIN hanzi h ON h.ch = p.ch
                WHERE p.py = ?
                ORDER BY p.freq_rank ASC
                LIMIT 1
                """.trimIndent(),
                arrayOf(py)
            ).use { c ->
                if (!c.moveToFirst()) return@use null
                val meta = listOfNotNull(
                    c.getString(2).orEmpty().takeIf { it.isNotBlank() }?.let { "部首 $it" },
                    c.getInt(3).takeIf { it > 0 }?.let { "${it}画" },
                    c.getString(4).orEmpty().takeIf { it.isNotBlank() }
                ).joinToString(" · ")
                DictLookupResult(
                    word = c.getString(0),
                    phoneticUs = c.getString(1).orEmpty().ifBlank { null },
                    translation = c.getString(5).orEmpty(),
                    pos = meta.ifBlank { null },
                    tag = "拼音查字",
                    frq = c.getInt(6),
                    isExactMatch = true
                )
            }
        }.getOrNull()
    }

    private fun queryIdiomExact(hDb: SQLiteDatabase, word: String): DictLookupResult? {
        return runCatching {
            hDb.rawQuery(
                "SELECT word, pinyin, abbr, explanation, derivation, example FROM idiom WHERE word = ? LIMIT 1",
                arrayOf(word)
            ).use { c ->
                if (!c.moveToFirst()) return@use null
                formatIdiomResult(
                    word = c.getString(0),
                    pinyin = c.getString(1).orEmpty(),
                    abbr = c.getString(2).orEmpty(),
                    explanation = c.getString(3).orEmpty(),
                    derivation = c.getString(4).orEmpty(),
                    example = c.getString(5).orEmpty(),
                    isExact = true
                )
            }
        }.getOrNull()
    }

    private fun formatIdiomResult(
        word: String,
        pinyin: String,
        abbr: String,
        explanation: String,
        derivation: String,
        example: String,
        isExact: Boolean
    ): DictLookupResult {
        val body = buildString {
            append(explanation.trim())
            if (derivation.isNotBlank()) {
                append("\n\n出处：").append(derivation.trim())
            }
            if (example.isNotBlank()) {
                append("\n\n例句：").append(example.trim())
            }
        }
        return DictLookupResult(
            word = word,
            phoneticUs = pinyin.ifBlank { null },
            translation = body,
            definition = queryEnglishRefsForChinese(word, limit = 3),
            pos = abbr.takeIf { it.isNotBlank() }?.let { "简拼 $it" },
            tag = "成语",
            isExactMatch = isExact
        )
    }

    private fun queryCiExact(hDb: SQLiteDatabase, word: String): DictLookupResult? {
        return runCatching {
            hDb.rawQuery(
                "SELECT word, explanation FROM ci WHERE word = ? LIMIT 1",
                arrayOf(word)
            ).use { c ->
                if (!c.moveToFirst()) return@use null
                DictLookupResult(
                    word = c.getString(0),
                    translation = c.getString(1).orEmpty().trim(),
                    definition = queryEnglishRefsForChinese(word, limit = 4),
                    tag = "词语",
                    isExactMatch = true
                )
            }
        }.getOrNull()
    }

    private fun queryIdiomsByChar(
        hDb: SQLiteDatabase,
        ch: String,
        limit: Int
    ): List<Triple<String, String, String>> {
        val out = mutableListOf<Triple<String, String, String>>()
        runCatching {
            hDb.rawQuery(
                """
                SELECT i.word, i.pinyin, i.explanation
                FROM idiom_ch ic
                JOIN idiom i ON i.word = ic.word
                WHERE ic.ch = ?
                LIMIT ?
                """.trimIndent(),
                arrayOf(ch, limit.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    out.add(Triple(c.getString(0), c.getString(1).orEmpty(), c.getString(2).orEmpty()))
                }
            }
        }
        return out
    }

    private fun queryEnglishRefsForChinese(zhTerm: String, limit: Int): String {
        val db = ecdictDb ?: return ""
        val hits = mutableListOf<String>()
        runCatching {
            db.rawQuery(
                """
                SELECT d.word, d.phonetic, d.translation
                FROM zh_idx z
                JOIN dict d ON d.id = z.word_id
                WHERE z.zh = ?
                ORDER BY z.priority DESC, length(d.word) ASC
                LIMIT ?
                """.trimIndent(),
                arrayOf(zhTerm, limit.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    val word = c.getString(0)
                    val phonetic = c.getString(1).orEmpty()
                    val brief = DictQueryRouter.firstBrief(c.getString(2).orEmpty(), 36)
                    val line = if (phonetic.isNotBlank()) "$word /$phonetic/ — $brief" else "$word — $brief"
                    hits.add(line)
                }
            }
        }
        return hits.joinToString("\n")
    }

    private fun searchEnglishPrefix(
        query: String,
        limit: Int,
        addUnique: (DictLookupResult) -> Unit
    ) {
        val db = ecdictDb ?: return
        val lower = EnglishLemmatizer.normalizeLookupWord(query).lowercase()
        if (lower.isEmpty()) return

        // Exact hit first
        queryEcdictBySw(db, lower, preferWord = query.trim())?.let(addUnique)

        // Prefix matches ordered by dictionary importance
        runCatching {
            db.rawQuery(
                """
                SELECT word, phonetic, definition, translation, pos, tag, collins, oxford, frq, exchange
                FROM dict
                WHERE sw >= ? AND sw < ?
                ORDER BY CASE WHEN sw = ? THEN 0 ELSE 1 END,
                         oxford DESC, collins DESC,
                         CASE WHEN frq = 0 THEN 999999 ELSE frq END ASC,
                         length(word) ASC
                LIMIT ?
                """.trimIndent(),
                arrayOf(lower, "$lower\uFFFF", lower, limit.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    val phonetic = c.getString(1).orEmpty().trim().ifEmpty { null }
                    val rawTag = c.getString(5).orEmpty()
                    val collins = c.getInt(6)
                    val oxford = c.getInt(7)
                    addUnique(
                        DictLookupResult(
                            word = c.getString(0),
                            phoneticUs = phonetic,
                            phoneticUk = phonetic,
                            definition = c.getString(2).orEmpty(),
                            translation = DictQueryRouter.firstBrief(c.getString(3).orEmpty(), 72),
                            pos = c.getString(4).orEmpty().ifBlank { null },
                            collins = collins,
                            oxford = oxford == 1,
                            tag = DictQueryRouter.formatTagLabels(rawTag, oxford, collins) ?: rawTag.ifBlank { null },
                            exchange = c.getString(9).orEmpty().ifBlank { null },
                            frq = c.getInt(8),
                            isExactMatch = c.getString(0).equals(lower, ignoreCase = true)
                        )
                    )
                }
            }
        }

        // Lemmatizer fallback for inflected words absent from direct prefix
        if (!lower.contains(' ')) {
            for (lemma in EnglishLemmatizer.guessLemmas(lower)) {
                queryEcdictBySw(db, lemma, preferWord = lemma)?.let {
                    addUnique(it.copy(lemma = it.word, isExactMatch = false))
                }
            }
        }
    }

    private fun searchPinyinPrefix(
        raw: String,
        limit: Int,
        addUnique: (DictLookupResult) -> Unit
    ) {
        val py = DictQueryRouter.stripPinyinTone(raw)
        if (py.isEmpty()) return
        searchIdiomAbbrAndPinyin(py, limit, addUnique)
    }

    private fun searchIdiomAbbrAndPinyin(
        raw: String,
        limit: Int,
        addUnique: (DictLookupResult) -> Unit
    ) {
        val hDb = hanziDb ?: return
        val py = DictQueryRouter.stripPinyinTone(raw)
        if (py.isEmpty()) return

        if (py.length >= 2) {
            runCatching {
                hDb.rawQuery(
                    """
                    SELECT word, pinyin, abbr, explanation
                    FROM idiom
                    WHERE abbr >= ? AND abbr < ?
                    ORDER BY CASE WHEN abbr = ? THEN 0 ELSE 1 END, length(word) ASC
                    LIMIT ?
                    """.trimIndent(),
                    arrayOf(py, "$py\uFFFF", py, minOf(limit, 8).toString())
                ).use { c ->
                    while (c.moveToNext()) {
                        addUnique(
                            DictLookupResult(
                                word = c.getString(0),
                                phoneticUs = c.getString(1).orEmpty().ifBlank { null },
                                translation = DictQueryRouter.firstBrief(c.getString(3).orEmpty(), 60),
                                pos = "简拼 ${c.getString(2).orEmpty()}",
                                tag = "成语",
                                isExactMatch = c.getString(2).equals(py, ignoreCase = true)
                            )
                        )
                    }
                }
            }
        }

        runCatching {
            hDb.rawQuery(
                """
                SELECT h.ch, h.pinyin, h.radicals, h.strokes, h.explanation, p.freq_rank
                FROM pinyin_idx p
                JOIN hanzi h ON h.ch = p.ch
                WHERE p.py >= ? AND p.py < ?
                ORDER BY CASE WHEN p.py = ? THEN 0 ELSE 1 END, p.freq_rank ASC
                LIMIT ?
                """.trimIndent(),
                arrayOf(py, "$py\uFFFF", py, limit.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    val meta = listOfNotNull(
                        c.getString(2).orEmpty().takeIf { it.isNotBlank() }?.let { "${it}部" },
                        c.getInt(3).takeIf { it > 0 }?.let { "${it}画" }
                    ).joinToString(" ")
                    addUnique(
                        DictLookupResult(
                            word = c.getString(0),
                            phoneticUs = c.getString(1).orEmpty().ifBlank { null },
                            translation = DictQueryRouter.firstBrief(c.getString(4).orEmpty(), 60),
                            pos = meta.ifBlank { null },
                            tag = "汉字",
                            frq = c.getInt(5),
                            isExactMatch = DictQueryRouter.stripPinyinTone(c.getString(1).orEmpty()) == py
                        )
                    )
                }
            }
        }
    }

    private fun searchCjkPrefix(
        query: String,
        limit: Int,
        addUnique: (DictLookupResult) -> Unit
    ) {
        val hDb = hanziDb
        if (hDb != null) {
            if (query.length == 1) {
                runCatching {
                    hDb.rawQuery(
                        "SELECT ch, pinyin, radicals, strokes, explanation, freq_rank FROM hanzi WHERE ch = ? LIMIT 1",
                        arrayOf(query)
                    ).use { c ->
                        if (c.moveToFirst()) {
                            val meta = listOfNotNull(
                                c.getString(2).orEmpty().takeIf { it.isNotBlank() }?.let { "${it}部" },
                                c.getInt(3).takeIf { it > 0 }?.let { "${it}画" }
                            ).joinToString(" ")
                            addUnique(
                                DictLookupResult(
                                    word = c.getString(0),
                                    phoneticUs = c.getString(1).orEmpty().ifBlank { null },
                                    translation = DictQueryRouter.firstBrief(c.getString(4).orEmpty(), 64),
                                    pos = meta.ifBlank { null },
                                    tag = "汉字",
                                    frq = c.getInt(5),
                                    isExactMatch = true
                                )
                            )
                        }
                    }
                }
                runCatching {
                    hDb.rawQuery(
                        "SELECT word, explanation FROM ci WHERE first_ch = ? ORDER BY length(word) ASC LIMIT ?",
                        arrayOf(query, minOf(limit, 8).toString())
                    ).use { c ->
                        while (c.moveToNext()) {
                            addUnique(
                                DictLookupResult(
                                    word = c.getString(0),
                                    translation = DictQueryRouter.firstBrief(c.getString(1).orEmpty(), 60),
                                    tag = "词语",
                                    isExactMatch = false
                                )
                            )
                        }
                    }
                }
            }

            runCatching {
                hDb.rawQuery(
                    "SELECT word, pinyin, explanation FROM idiom WHERE word >= ? AND word < ? ORDER BY length(word) ASC LIMIT ?",
                    arrayOf(query, "$query\uFFFF", minOf(limit, 8).toString())
                ).use { c ->
                    while (c.moveToNext()) {
                        addUnique(
                            DictLookupResult(
                                word = c.getString(0),
                                phoneticUs = c.getString(1).orEmpty().ifBlank { null },
                                translation = DictQueryRouter.firstBrief(c.getString(2).orEmpty(), 60),
                                tag = "成语",
                                isExactMatch = c.getString(0) == query
                            )
                        )
                    }
                }
            }

            if (query.length > 1) {
                runCatching {
                    hDb.rawQuery(
                        "SELECT word, explanation FROM ci WHERE word >= ? AND word < ? ORDER BY length(word) ASC LIMIT ?",
                        arrayOf(query, "$query\uFFFF", minOf(limit, 10).toString())
                    ).use { c ->
                        while (c.moveToNext()) {
                            addUnique(
                                DictLookupResult(
                                    word = c.getString(0),
                                    translation = DictQueryRouter.firstBrief(c.getString(1).orEmpty(), 60),
                                    tag = "词语",
                                    isExactMatch = c.getString(0) == query
                                )
                            )
                        }
                    }
                }
            }
        }

        // Cross-language English results from zh_idx
        val eDb = ecdictDb ?: return
        runCatching {
            eDb.rawQuery(
                """
                SELECT d.word, d.phonetic, d.translation, d.tag, d.collins, d.oxford, MAX(z.priority) AS p
                FROM zh_idx z
                JOIN dict d ON d.id = z.word_id
                WHERE z.zh >= ? AND z.zh < ?
                GROUP BY d.id
                ORDER BY CASE WHEN z.zh = ? THEN 0 ELSE 1 END ASC, p DESC, length(d.word) ASC
                LIMIT ?
                """.trimIndent(),
                arrayOf(query, "$query\uFFFF", query, minOf(limit, 8).toString())
            ).use { c ->
                while (c.moveToNext()) {
                    val phonetic = c.getString(1).orEmpty().trim().ifEmpty { null }
                    val rawTag = c.getString(3).orEmpty()
                    val collins = c.getInt(4)
                    val oxford = c.getInt(5)
                    addUnique(
                        DictLookupResult(
                            word = c.getString(0),
                            phoneticUs = phonetic,
                            phoneticUk = phonetic,
                            translation = DictQueryRouter.firstBrief(c.getString(2).orEmpty(), 64),
                            collins = collins,
                            oxford = oxford == 1,
                            tag = DictQueryRouter.formatTagLabels(rawTag, oxford, collins) ?: "汉英",
                            isExactMatch = false
                        )
                    )
                }
            }
        }
    }
}
