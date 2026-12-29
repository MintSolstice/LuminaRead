package com.luminaread.app.core.sync

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class LocalBackupArchive(
    val manifest: SyncManifest,
    val books: BooksProgressBundle? = null,
    val annotations: AnnotationBundle? = null,
    val stats: StatsBundle? = null,
    val sources: SourcesBundle? = null,
    val appearance: SyncedAppearance? = null,
    val aiHistory: AiHistoryBundle? = null,
    val replaceRules: ReplaceRulesBundle? = null
)

/**
 * 单文件 `.zip` 本地备份与恢复编解码器。
 * 严格脱敏：绝不写入任何 AI/TTS API Key、WebDAV 密码或百度 Token。
 */
object LocalBackupZipCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    const val ENTRY_MANIFEST = "manifest.json"
    const val ENTRY_BOOKS = "books_progress.json"
    const val ENTRY_ANNOTATIONS = "annotations.json"
    const val ENTRY_STATS = "stats.json"
    const val ENTRY_SOURCES = "sources.json"
    const val ENTRY_APPEARANCE = "appearance.json"
    const val ENTRY_AI_HISTORY = "ai_history.json"
    const val ENTRY_REPLACE_RULES = "replace_rules.json"

    fun encode(archive: LocalBackupArchive): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            putJson(zos, ENTRY_MANIFEST, json.encodeToString(archive.manifest))
            archive.books?.let { putJson(zos, ENTRY_BOOKS, json.encodeToString(it)) }
            archive.annotations?.let { putJson(zos, ENTRY_ANNOTATIONS, json.encodeToString(it)) }
            archive.stats?.let { putJson(zos, ENTRY_STATS, json.encodeToString(it)) }
            archive.sources?.let { putJson(zos, ENTRY_SOURCES, json.encodeToString(it)) }
            archive.appearance?.let { putJson(zos, ENTRY_APPEARANCE, json.encodeToString(it)) }
            archive.aiHistory?.let { putJson(zos, ENTRY_AI_HISTORY, json.encodeToString(it)) }
            archive.replaceRules?.let { putJson(zos, ENTRY_REPLACE_RULES, json.encodeToString(it)) }
        }
        return baos.toByteArray()
    }

    private const val MAX_TOTAL_UNCOMPRESSED_BYTES = 64L * 1024L * 1024L

    fun decode(zipBytes: ByteArray): LocalBackupArchive {
        if (zipBytes.size < 4 || zipBytes[0] != 0x50.toByte() || zipBytes[1] != 0x4B.toByte()) {
            throw IllegalArgumentException("所选文件不是有效的 LuminaRead 备份压缩包（.zip）")
        }
        val map = mutableMapOf<String, String>()
        var totalRead = 0L
        val buffer = ByteArray(16 * 1024)
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (!entry.isDirectory) {
                    val name = entry.name.substringAfterLast('/')
                    if (name.endsWith(".json", ignoreCase = true)) {
                        val out = ByteArrayOutputStream()
                        while (true) {
                            val n = zis.read(buffer)
                            if (n <= 0) break
                            totalRead += n
                            if (totalRead > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                                throw IllegalArgumentException("备份文件解压体积超过安全上限（64 MB）")
                            }
                            out.write(buffer, 0, n)
                        }
                        map[name] = out.toByteArray().toString(Charsets.UTF_8)
                    }
                }
                zis.closeEntry()
            }
        }
        val manifest = map[ENTRY_MANIFEST]?.let {
            runCatching { json.decodeFromString<SyncManifest>(it) }.getOrNull()
        }
        val books = map[ENTRY_BOOKS]?.let {
            runCatching { json.decodeFromString<BooksProgressBundle>(it) }.getOrNull()
        }
        val annotations = map[ENTRY_ANNOTATIONS]?.let {
            runCatching { json.decodeFromString<AnnotationBundle>(it) }.getOrNull()
        }
        val stats = map[ENTRY_STATS]?.let {
            runCatching { json.decodeFromString<StatsBundle>(it) }.getOrNull()
        }
        val sources = map[ENTRY_SOURCES]?.let {
            runCatching { json.decodeFromString<SourcesBundle>(it) }.getOrNull()
        }
        val appearance = map[ENTRY_APPEARANCE]?.let {
            runCatching { json.decodeFromString<SyncedAppearance>(it) }.getOrNull()
        }
        val aiHistory = map[ENTRY_AI_HISTORY]?.let {
            runCatching { json.decodeFromString<AiHistoryBundle>(it) }.getOrNull()
        }
        val replaceRules = map[ENTRY_REPLACE_RULES]?.let {
            runCatching { json.decodeFromString<ReplaceRulesBundle>(it) }.getOrNull()
        }
        val hasAnyRecognizedBundle = manifest != null ||
            books != null ||
            annotations != null ||
            stats != null ||
            sources != null ||
            appearance != null ||
            aiHistory != null ||
            replaceRules != null
        if (!hasAnyRecognizedBundle) {
            throw IllegalArgumentException("压缩包内未找到有效的 LuminaRead 备份数据，请确认没有选错文件")
        }
        return LocalBackupArchive(
            manifest = manifest ?: SyncManifest(),
            books = books,
            annotations = annotations,
            stats = stats,
            sources = sources,
            appearance = appearance,
            aiHistory = aiHistory,
            replaceRules = replaceRules
        )
    }

    private fun putJson(zos: ZipOutputStream, entryName: String, content: String) {
        val entry = ZipEntry(entryName)
        zos.putNextEntry(entry)
        zos.write(content.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }
}
