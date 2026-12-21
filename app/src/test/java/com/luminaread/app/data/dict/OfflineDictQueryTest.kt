package com.luminaread.app.data.dict

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

class OfflineDictQueryTest {

    @Test
    fun `lemmatizer resolves irregular and regular English inflections`() {
        assertTrue(EnglishLemmatizer.guessLemmas("went").contains("go"))
        assertTrue(EnglishLemmatizer.guessLemmas("gone").contains("go"))
        assertTrue(EnglishLemmatizer.guessLemmas("better").contains("good"))
        assertTrue(EnglishLemmatizer.guessLemmas("children").contains("child"))
        assertTrue(EnglishLemmatizer.guessLemmas("running").contains("run"))
        assertTrue(EnglishLemmatizer.guessLemmas("stopped").contains("stop"))
        assertTrue(EnglishLemmatizer.guessLemmas("studied").contains("study"))
        assertTrue(EnglishLemmatizer.guessLemmas("studies").contains("study"))
        assertTrue(EnglishLemmatizer.guessLemmas("boxes").contains("box"))
        assertTrue(EnglishLemmatizer.guessLemmas("wolves").contains("wolf"))
        assertTrue(EnglishLemmatizer.guessLemmas("making").contains("make"))
        assertTrue(EnglishLemmatizer.guessLemmas("cats").contains("cat"))
        assertEquals("Apple", EnglishLemmatizer.normalizeLookupWord("Apple's"))
    }

    @Test
    fun `extractLemmaFromExchange parses base form code 0`() {
        assertEquals("study", EnglishLemmatizer.extractLemmaFromExchange("0:study/1:d"))
        assertEquals("go", EnglishLemmatizer.extractLemmaFromExchange("p:went/0:go"))
        assertEquals(null, EnglishLemmatizer.extractLemmaFromExchange("s:apples/p:apple"))
    }

    @Test
    fun `query router classifies English, CJK char, CJK word, and toned pinyin accurately`() {
        assertEquals(DictQueryType.EMPTY, DictQueryRouter.classify("   "))
        assertEquals(DictQueryType.ENGLISH, DictQueryRouter.classify("apple"))
        assertEquals(DictQueryType.ENGLISH, DictQueryRouter.classify("take off"))
        assertEquals(DictQueryType.ENGLISH, DictQueryRouter.classify("well-known"))
        assertEquals(DictQueryType.SINGLE_CJK, DictQueryRouter.classify("学"))
        assertEquals(DictQueryType.MULTI_CJK, DictQueryRouter.classify("坚持"))
        assertEquals(DictQueryType.MULTI_CJK, DictQueryRouter.classify("画蛇添足"))
        assertEquals(DictQueryType.PINYIN, DictQueryRouter.classify("xué"))
        assertEquals("xue", DictQueryRouter.stripPinyinTone("xué"))
        assertEquals("lv", DictQueryRouter.stripPinyinTone("lǚ"))
        assertFalse(DictQueryRouter.isSingleCjk("坚持"))
        assertTrue(DictQueryRouter.isSingleCjk("学"))
    }

    @Test
    fun `formatTagLabels formats exam tags and ratings cleanly`() {
        val label = DictQueryRouter.formatTagLabels("zk gk cet4", oxford = 1, collins = 4)
        assertNotNull(label)
        assertTrue(label!!.contains("中考"))
        assertTrue(label.contains("高考"))
        assertTrue(label.contains("四级"))
        assertTrue(label.contains("牛津核心"))
        assertTrue(label.contains("柯林斯4★"))
    }

    @Test
    fun `bundled dictionary gzip assets exist and decompress to valid SQLite headers`() {
        val assetDir = sequenceOf(
            File("src/main/assets/dict"),
            File("app/src/main/assets/dict")
        ).firstOrNull { it.exists() }
        assertNotNull("Expected assets/dict directory to exist", assetDir)

        for (fileName in listOf("ecdict.db.gz", "hanzi_dict.db.gz")) {
            val gzFile = File(assetDir!!, fileName)
            assertTrue("Missing $fileName at ${gzFile.absolutePath}", gzFile.exists() && gzFile.length() > 1_000_000L)

            val header = ByteArray(16)
            GZIPInputStream(gzFile.inputStream().buffered()).use { stream ->
                val read = stream.read(header)
                assertEquals(16, read)
            }
            val magic = String(header, Charsets.US_ASCII)
            assertEquals("SQLite format 3\u0000", magic)
        }
    }
}
