package com.luminaread.app.ui.theme

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.luminaread.app.data.prefs.CustomFontEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class BundledFontManifestEntry(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val fileName: String,
    val bundled: Boolean = true,
    val sha256: String = "",
    val boldFileName: String? = null,
    val boldBundled: Boolean = false,
    val boldSizeBytes: Long = 0L,
    val boldSha256: String = "",
    val sizeBytes: Long,
    val license: String,
    val category: String
)

enum class FontSourceKind {
    SYSTEM,
    BUNDLED,
    CLOUD,
    CUSTOM
}

@Immutable
data class ReaderFontOption(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val category: String,
    val license: String,
    val sourceKind: FontSourceKind,
    val assetPath: String? = null,
    val boldAssetPath: String? = null,
    val filePath: String? = null,
    val boldFilePath: String? = null,
    val downloadFileName: String? = null,
    val sha256: String = "",
    val isDownloaded: Boolean = true,
    val sizeBytes: Long = 0L
)

object FontCatalog {
    const val SYSTEM_SERIF_ID = "system_serif"
    const val SYSTEM_SANS_ID = "system_sans"

    private val json = Json { ignoreUnknownKeys = true }
    private val typefaceCache = ConcurrentHashMap<String, Typeface>()
    private val fontFamilyCache = ConcurrentHashMap<String, FontFamily>()

    @Volatile
    private var manifestCache: List<BundledFontManifestEntry>? = null

    fun cloudFontsDir(context: Context): File =
        File(context.applicationContext.filesDir, "cloud_fonts")

    fun invalidateCache(fontId: String) {
        typefaceCache.keys.removeAll { it == fontId || it.startsWith("$fontId#") }
        fontFamilyCache.remove(fontId)
    }

    fun deleteCloudFontFile(context: Context, option: ReaderFontOption): Boolean {
        val fileName = option.downloadFileName?.takeIf { it.isNotBlank() } ?: return false
        invalidateCache(option.id)
        val file = File(cloudFontsDir(context), fileName)
        return runCatching { !file.exists() || file.delete() }.getOrDefault(false)
    }

    private fun loadManifestEntries(context: Context): List<BundledFontManifestEntry> {
        manifestCache?.let { return it }
        val loaded = runCatching {
            val raw = context.assets.open("fonts/fonts_manifest.json").bufferedReader().use { it.readText() }
            json.decodeFromString<List<BundledFontManifestEntry>>(raw)
        }.getOrDefault(emptyList())
        manifestCache = loaded
        return loaded
    }

    fun loadBundledFonts(context: Context): List<ReaderFontOption> {
        val cloudDir = cloudFontsDir(context)
        return loadManifestEntries(context).map { entry ->
            val boldCloudFile = entry.boldFileName?.takeIf { it.isNotBlank() }?.let { File(cloudDir, it) }
            val resolvedBoldFilePath = boldCloudFile?.takeIf { it.isFile && it.length() >= 4096L }?.absolutePath
            if (entry.bundled) {
                ReaderFontOption(
                    id = entry.id,
                    displayName = entry.displayName,
                    subtitle = entry.subtitle,
                    category = entry.category,
                    license = entry.license,
                    sourceKind = FontSourceKind.BUNDLED,
                    assetPath = "fonts/${entry.fileName}",
                    boldAssetPath = if (entry.boldBundled && !entry.boldFileName.isNullOrBlank()) "fonts/${entry.boldFileName}" else null,
                    boldFilePath = resolvedBoldFilePath,
                    downloadFileName = entry.fileName,
                    sha256 = entry.sha256,
                    isDownloaded = true,
                    sizeBytes = entry.sizeBytes
                )
            } else {
                val localCloudFile = File(cloudDir, entry.fileName)
                val downloaded = localCloudFile.isFile && localCloudFile.length() >= 4096L
                ReaderFontOption(
                    id = entry.id,
                    displayName = entry.displayName,
                    subtitle = entry.subtitle,
                    category = entry.category,
                    license = entry.license,
                    sourceKind = FontSourceKind.CLOUD,
                    filePath = if (downloaded) localCloudFile.absolutePath else null,
                    boldFilePath = resolvedBoldFilePath,
                    downloadFileName = entry.fileName,
                    sha256 = entry.sha256,
                    isDownloaded = downloaded,
                    sizeBytes = entry.sizeBytes
                )
            }
        }
    }

    private val systemOptions: List<ReaderFontOption> = listOf(
        ReaderFontOption(
            id = SYSTEM_SERIF_ID,
            displayName = "系统衬线",
            subtitle = "默认衬线",
            category = "serif",
            license = "System",
            sourceKind = FontSourceKind.SYSTEM
        ),
        ReaderFontOption(
            id = SYSTEM_SANS_ID,
            displayName = "系统黑体",
            subtitle = "默认黑体",
            category = "sans",
            license = "System",
            sourceKind = FontSourceKind.SYSTEM
        )
    )

    fun allFonts(context: Context, customFonts: List<CustomFontEntry>): List<ReaderFontOption> {
        val manifestFonts = loadBundledFonts(context)
        val bundled = manifestFonts.filter { it.sourceKind == FontSourceKind.BUNDLED }
        val cloudDownloaded = manifestFonts.filter { it.sourceKind == FontSourceKind.CLOUD && it.isDownloaded }
        val cloudAvailable = manifestFonts.filter { it.sourceKind == FontSourceKind.CLOUD && !it.isDownloaded }
        val custom = customFonts.mapNotNull { entry ->
            val file = File(entry.filePath)
            if (!file.exists()) return@mapNotNull null
            ReaderFontOption(
                id = entry.id,
                displayName = entry.name,
                subtitle = "已导入本地字体",
                category = "custom",
                license = "Local",
                sourceKind = FontSourceKind.CUSTOM,
                filePath = entry.filePath,
                sizeBytes = file.length()
            )
        }
        return bundled + systemOptions + cloudDownloaded + custom + cloudAvailable
    }

    fun findFont(
        context: Context,
        fontId: String,
        customFonts: List<CustomFontEntry>
    ): ReaderFontOption {
        val list = allFonts(context, customFonts)
        return list.firstOrNull { it.id == fontId } ?: systemOptions.first()
    }

    fun resolveTypeface(
        context: Context,
        fontId: String,
        customFonts: List<CustomFontEntry>,
        weight: Int = 400
    ): Typeface {
        val clampedWeight = weight.coerceIn(100, 900)
        val opt = findFont(context, fontId, customFonts)
        if (opt.sourceKind == FontSourceKind.CLOUD && !opt.isDownloaded) {
            val fallbackBase = if (opt.category == "sans") Typeface.SANS_SERIF else Typeface.SERIF
            return if (clampedWeight == 400) fallbackBase
            else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                Typeface.create(fallbackBase, clampedWeight, false)
            } else {
                if (clampedWeight >= 600) Typeface.create(fallbackBase, Typeface.BOLD) else fallbackBase
            }
        }
        val weightedKey = "${opt.id}#w$clampedWeight"
        typefaceCache[weightedKey]?.let { return it }

        val useBundledBold = opt.sourceKind == FontSourceKind.BUNDLED &&
            !opt.boldAssetPath.isNullOrBlank() &&
            clampedWeight >= 550
        val useFileBold = !opt.boldFilePath.isNullOrBlank() && clampedWeight >= 550

        val resolved = if (useBundledBold) {
            val boldPath = requireNotNull(opt.boldAssetPath)
            val boldBase = typefaceCache.getOrPut("${opt.id}#bold") {
                runCatching {
                    Typeface.createFromAsset(context.assets, boldPath)
                }.getOrElse { Typeface.SERIF }
            }
            if (clampedWeight in 550..750) {
                boldBase
            } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                Typeface.create(boldBase, clampedWeight, false)
            } else {
                boldBase
            }
        } else if (useFileBold) {
            val boldFile = File(requireNotNull(opt.boldFilePath))
            val boldBase = typefaceCache.getOrPut("${opt.id}#bold") {
                runCatching { Typeface.createFromFile(boldFile) }.getOrElse { Typeface.SERIF }
            }
            if (clampedWeight in 550..750) {
                boldBase
            } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                Typeface.create(boldBase, clampedWeight, false)
            } else {
                boldBase
            }
        } else {
            val base = typefaceCache.getOrPut(opt.id) {
                when (opt.sourceKind) {
                    FontSourceKind.BUNDLED -> {
                        val assetPath = opt.assetPath
                        if (assetPath.isNullOrBlank()) Typeface.SERIF
                        else runCatching {
                            Typeface.createFromAsset(context.assets, assetPath)
                        }.getOrElse { Typeface.SERIF }
                    }
                    FontSourceKind.CLOUD, FontSourceKind.CUSTOM -> {
                        val filePath = opt.filePath
                        if (filePath.isNullOrBlank()) {
                            if (opt.category == "sans") Typeface.SANS_SERIF else Typeface.SERIF
                        } else runCatching {
                            Typeface.createFromFile(File(filePath))
                        }.getOrElse { Typeface.SERIF }
                    }
                    FontSourceKind.SYSTEM -> {
                        if (opt.id == SYSTEM_SANS_ID) Typeface.SANS_SERIF else Typeface.SERIF
                    }
                }
            }
            if (clampedWeight == 400) {
                base
            } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                Typeface.create(base, clampedWeight, false)
            } else {
                if (clampedWeight >= 600) Typeface.create(base, Typeface.BOLD) else base
            }
        }
        typefaceCache[weightedKey] = resolved
        return resolved
    }

    fun getCachedFontFamily(option: ReaderFontOption): FontFamily? {
        if (option.sourceKind == FontSourceKind.SYSTEM) {
            return if (option.id == SYSTEM_SANS_ID) FontFamily.SansSerif else FontFamily.Serif
        }
        if (option.sourceKind == FontSourceKind.CLOUD && !option.isDownloaded) {
            return if (option.category == "sans") FontFamily.SansSerif else FontFamily.Serif
        }
        return fontFamilyCache[option.id]
    }

    fun resolveFontFamily(
        context: Context,
        option: ReaderFontOption
    ): FontFamily {
        if (option.sourceKind == FontSourceKind.CLOUD && !option.isDownloaded) {
            return if (option.category == "sans") FontFamily.SansSerif else FontFamily.Serif
        }
        return fontFamilyCache.getOrPut(option.id) {
            when (option.sourceKind) {
                FontSourceKind.SYSTEM -> {
                    if (option.id == SYSTEM_SANS_ID) FontFamily.SansSerif else FontFamily.Serif
                }
                FontSourceKind.BUNDLED -> {
                    val assetPath = option.assetPath
                    val boldAssetPath = option.boldAssetPath
                    if (assetPath.isNullOrBlank()) {
                        FontFamily.Serif
                    } else if (!boldAssetPath.isNullOrBlank()) {
                        runCatching {
                            FontFamily(
                                Font(assetPath, context.assets, weight = FontWeight.Normal),
                                Font(boldAssetPath, context.assets, weight = FontWeight.SemiBold),
                                Font(boldAssetPath, context.assets, weight = FontWeight.Bold)
                            )
                        }.getOrElse {
                            runCatching {
                                FontFamily(Typeface.createFromAsset(context.assets, assetPath))
                            }.getOrElse { FontFamily.Serif }
                        }
                    } else {
                        runCatching {
                            FontFamily(Typeface.createFromAsset(context.assets, assetPath))
                        }.getOrElse { FontFamily.Serif }
                    }
                }
                FontSourceKind.CLOUD, FontSourceKind.CUSTOM -> {
                    val filePath = option.filePath
                    if (filePath.isNullOrBlank()) {
                        if (option.category == "sans") FontFamily.SansSerif else FontFamily.Serif
                    } else runCatching {
                        FontFamily(Typeface.createFromFile(File(filePath)))
                    }.getOrElse { FontFamily.Serif }
                }
            }
        }
    }

    /**
     * 在 IO 线程异步解码单个字体的 FontFamily 并写入缓存，杜绝主线程组合期同步读盘/解析 TTF 触发掉帧。
     */
    suspend fun loadFontFamilyAsync(
        context: Context,
        option: ReaderFontOption
    ): FontFamily {
        getCachedFontFamily(option)?.let { return it }
        return withContext(Dispatchers.IO) {
            resolveFontFamily(context.applicationContext, option)
        }
    }

    /**
     * 仅预热当前选中的字体（避免一次性将 5+ 套 40MB+ CJK 字体全部解码驻留 FreeType Native Heap）；
     * 其余候选字体由字体列表按需异步加载。
     */
    suspend fun warmUpSelectedFontAsync(
        context: Context,
        selectedFontId: String,
        customFonts: List<CustomFontEntry>,
        fontWeight: Int = 400
    ) = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val selected = findFont(appCtx, selectedFontId, customFonts)
        if (getCachedFontFamily(selected) == null) {
            resolveFontFamily(appCtx, selected)
        }
        resolveTypeface(appCtx, selectedFontId, customFonts, weight = fontWeight)
    }

    /**
     * 后台静默预热全部内置与自定义字体缓存，打开字体选择器瞬间 0ms 命中内存缓存。
     */
    suspend fun warmUpAllFontsAsync(
        context: Context,
        customFonts: List<CustomFontEntry>
    ) = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val list = allFonts(appCtx, customFonts)
        for (option in list) {
            if (getCachedFontFamily(option) == null) {
                resolveFontFamily(appCtx, option)
            }
        }
    }

    suspend fun importFontFromUri(
        context: Context,
        uri: Uri
    ): Result<CustomFontEntry> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val rawName = queryDisplayName(context, uri) ?: "自定义字体.ttf"
            val lower = rawName.lowercase()
            require(lower.endsWith(".ttf") || lower.endsWith(".otf") || lower.endsWith(".ttc")) {
                "仅支持 .ttf / .otf / .ttc 字体文件"
            }
            val ext = rawName.substringAfterLast('.', "ttf").lowercase()
            val fontsDir = File(context.filesDir, "fonts").apply { mkdirs() }
            val fontId = "custom_${UUID.randomUUID().toString().take(8)}"
            val destFile = File(fontsDir, "$fontId.$ext")

            resolver.openInputStream(uri)?.use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: error("无法读取所选字体文件")

            // 校验文件头并确保 Android Typeface 可正常解析
            require(destFile.length() >= 4096L) { "字体文件过小或已损坏" }
            val header = destFile.inputStream().use {
                val buf = ByteArray(4)
                it.read(buf)
                buf
            }
            val validMagic = (header[0] == 0x00.toByte() && header[1] == 0x01.toByte() &&
                header[2] == 0x00.toByte() && header[3] == 0x00.toByte()) ||
                String(header, Charsets.US_ASCII) in setOf("OTTO", "true", "ttcf")
            require(validMagic) { "不是有效的 OpenType / TrueType 字体文件" }

            Typeface.createFromFile(destFile)

            val cleanName = rawName.substringBeforeLast('.').ifBlank { "自定义字体" }
            CustomFontEntry(
                id = fontId,
                name = cleanName,
                filePath = destFile.absolutePath
            )
        }
    }

    fun deleteCustomFontFile(entry: CustomFontEntry) {
        typefaceCache.remove(entry.id)
        fontFamilyCache.remove(entry.id)
        runCatching { File(entry.filePath).delete() }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
    }

    fun formatSizeMb(bytes: Long): String {
        if (bytes <= 0L) return ""
        return String.format(java.util.Locale.US, "%.1f MB", bytes / (1024f * 1024f))
    }
}

/**
 * 零主线程阻塞的异步 FontFamily 记忆钩子：
 * - 已缓存或系统字体首帧 0ms 同步返回；
 * - 未缓存的中文字体先用系统衬线轻量占位，在 Dispatchers.IO 解码完成后自动刷新显示真实字形。
 */
@Composable
fun rememberAsyncFontFamily(option: ReaderFontOption?): FontFamily {
    if (option == null) return FontFamily.Serif
    val context = LocalContext.current
    val fallback = if (option.id == FontCatalog.SYSTEM_SANS_ID) FontFamily.SansSerif else FontFamily.Serif
    var resolved by remember(option.id, option.filePath) {
        mutableStateOf(FontCatalog.getCachedFontFamily(option) ?: fallback)
    }
    LaunchedEffect(option.id, option.filePath) {
        if (FontCatalog.getCachedFontFamily(option) == null) {
            resolved = FontCatalog.loadFontFamilyAsync(context, option)
        }
    }
    return resolved
}
