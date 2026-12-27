package com.luminaread.app.core.comic

import kotlinx.serialization.Serializable

@Serializable
enum class ComicReadingMode(val label: String) {
    WEBTOON("条漫"),
    RTL("日漫"),
    LTR("普漫");

    companion object {
        fun parse(raw: String): ComicReadingMode = when (raw.trim().uppercase()) {
            "RTL", "PAGED_RTL" -> RTL
            "LTR", "PAGED_LTR" -> LTR
            else -> entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: WEBTOON
        }
    }
}

@Serializable
data class ComicPageImage(
    val index: Int,
    val uriOrUrl: String,
    val headers: Map<String, String> = emptyMap(),
    val width: Int = 0,
    val height: Int = 0
)

@Serializable
data class ComicLocalChapter(
    val index: Int,
    val title: String,
    val entryPaths: List<String> = emptyList(),
    val onlineChapterUrl: String = ""
)

@Serializable
data class ComicManifest(
    val bookId: String,
    val title: String,
    val author: String = "",
    val coverPath: String? = null,
    val archiveFileName: String? = null,
    val sourceUrl: String? = null,
    val chapters: List<ComicLocalChapter> = emptyList()
)

data class ComicSpread(
    val primaryPage: ComicPageImage,
    val secondaryPage: ComicPageImage? = null
) {
    val isDouble: Boolean get() = secondaryPage != null
}
