package com.luminaread.app.core.model

import java.io.File

data class InBookSearchHit(
    val chapterIndex: Int,
    val chapterTitle: String,
    val charOffset: Int,
    val matchLength: Int,
    val snippet: String
)

interface EpubParserApi {
    suspend fun importLocalBook(sourceUri: String, originalFileName: String? = null): Result<ParsedBook>
    suspend fun loadBookMetadata(bookId: String): Result<ParsedBook>
    suspend fun parseChapter(bookId: String, chapterIndex: Int): Result<ChapterContent>
    suspend fun searchInBook(bookId: String, query: String, maxResults: Int = 100): List<InBookSearchHit>
    suspend fun deleteBookFiles(bookId: String)
}

interface EpubPackagerApi {
    suspend fun packageOnlineBook(
        book: OnlineBookItem,
        chapters: List<Pair<OnlineChapterItem, String>>,
        coverBytes: ByteArray? = null,
        outputFile: File? = null
    ): Result<ParsedBook>
}

interface OfflineDictApi {
    suspend fun ensureReady(): Result<Unit>
    suspend fun lookup(query: String): DictLookupResult?
    suspend fun searchPrefix(prefix: String, limit: Int = 20): List<DictLookupResult>
    fun isReady(): Boolean
}

interface OnlineBookServiceApi {
    suspend fun importSourcesFromJson(json: String): Result<Int>
    suspend fun getEnabledSources(): List<BookSourceRule>
    suspend fun searchBooks(
        keyword: String,
        sourceUrls: List<String>? = null,
        page: Int = 1
    ): List<OnlineBookItem>

    suspend fun getBookDetail(book: OnlineBookItem): Result<OnlineBookDetail>
    suspend fun getChapterContent(book: OnlineBookItem, chapter: OnlineChapterItem): Result<String>
    suspend fun downloadBookAsEpub(
        book: OnlineBookItem,
        selectedChapters: List<OnlineChapterItem>? = null,
        onProgress: (current: Int, total: Int, title: String) -> Unit = { _, _, _ -> }
    ): Result<ParsedBook>
}
