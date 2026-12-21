package com.luminaread.app.core.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.luminaread.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

data class AppReleaseInfo(
    val versionName: String,
    val tagName: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val publishedAt: String
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val release: AppReleaseInfo) : UpdateCheckResult()
    data object UpToDate : UpdateCheckResult()
    data class Skipped(val reason: String) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

object SemverComparator {
    fun normalizeVersion(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+').trim()

    fun parseParts(raw: String): List<Int> =
        normalizeVersion(raw)
            .split('.')
            .mapNotNull { part -> part.filter { it.isDigit() }.toIntOrNull() }
            .ifEmpty { listOf(0) }

    fun isNewer(remoteTag: String, currentVersion: String): Boolean {
        val remote = parseParts(remoteTag)
        val local = parseParts(currentVersion)
        val maxLen = maxOf(remote.size, local.size)
        for (i in 0 until maxLen) {
            val r = remote.getOrElse(i) { 0 }
            val l = local.getOrElse(i) { 0 }
            if (r != l) return r > l
        }
        return false
    }
}

/**
 * 零服务器成本应用内新版推送管理器（基于 GitHub Releases + 国内加速镜像回退）。
 */
class AppUpdateManager(
    private val appContext: Context,
    baseOkHttpClient: OkHttpClient
) {
    private val checkClient = baseOkHttpClient.newBuilder()
        .callTimeout(10, TimeUnit.SECONDS)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private val downloadClient = baseOkHttpClient.newBuilder()
        .callTimeout(0, TimeUnit.SECONDS)
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    val githubRepo: String get() = BuildConfig.UPDATE_GITHUB_REPO.trim()

    suspend fun checkLatestRelease(
        lastCheckedAt: Long,
        ignoredVersion: String,
        useMirrorFallback: Boolean,
        force: Boolean = false
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!force && lastCheckedAt > 0L && now - lastCheckedAt < CHECK_COOLDOWN_MS) {
            return@withContext UpdateCheckResult.Skipped("冷却期内跳过检查")
        }
        if (githubRepo.isBlank() || !githubRepo.contains('/')) {
            return@withContext UpdateCheckResult.Error("未配置 GitHub 仓库地址")
        }

        val apiUrl = "https://api.github.com/repos/$githubRepo/releases/latest"
        val candidates = buildCandidateUrls(apiUrl, useMirrorFallback)

        var lastErr: Throwable? = null
        for (url in candidates) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "LuminaRead/${BuildConfig.VERSION_NAME}")
                    .get()
                    .build()
                checkClient.newCall(req).execute().use { resp ->
                    if (resp.code == 404) {
                        return@withContext UpdateCheckResult.UpToDate
                    }
                    if (!resp.isSuccessful) {
                        throw IOException("检查更新失败 (HTTP ${resp.code})")
                    }
                    val body = resp.body.string()
                    val release = parseLatestReleaseJson(body, BuildConfig.VERSION_NAME)
                        ?: return@withContext UpdateCheckResult.UpToDate
                    if (!force && ignoredVersion.isNotBlank() &&
                        SemverComparator.normalizeVersion(ignoredVersion) ==
                        SemverComparator.normalizeVersion(release.versionName)
                    ) {
                        return@withContext UpdateCheckResult.Skipped("已忽略该版本")
                    }
                    return@withContext UpdateCheckResult.UpdateAvailable(release)
                }
            } catch (t: Throwable) {
                lastErr = t
            }
        }
        UpdateCheckResult.Error(lastErr?.message ?: "网络不可达，请稍后重试")
    }

    /**
     * 检查当前版本是否已有完整下载好的安装包缓存（用于授权返回后免重下直接安装）。
     */
    fun findCachedApk(release: AppReleaseInfo): File? {
        val targetDir = File(appContext.cacheDir, "updates")
        if (!targetDir.isDirectory) return null
        val destFile = File(targetDir, sanitizeApkFileName(release))
        return validateCachedApk(destFile, release.apkSizeBytes)
    }

    suspend fun downloadAndPrepareApk(
        release: AppReleaseInfo,
        useMirrorFallback: Boolean,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val targetDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
            val safeName = sanitizeApkFileName(release)
            val destFile = File(targetDir, safeName)
            val tmpFile = File(targetDir, "$safeName.tmp")

            // 命中当前版本完整缓存时直接秒回，避免跳转权限页返回后重下
            validateCachedApk(destFile, release.apkSizeBytes)?.let { cached ->
                onProgress(cached.length(), cached.length())
                return@runCatching cached
            }

            // 仅清理其他旧版本的 .apk 与残留 .tmp，严禁误删当前版本完整安装包
            targetDir.listFiles()?.forEach { f ->
                val isCurrentApk = f.name == safeName
                if (!isCurrentApk && (f.name.endsWith(".apk") || f.name.endsWith(".tmp"))) {
                    f.delete()
                }
            }

            val urls = buildCandidateUrls(release.apkDownloadUrl, useMirrorFallback)

            var lastErr: Throwable? = null
            for (url in urls) {
                try {
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", "LuminaRead/${BuildConfig.VERSION_NAME}")
                        .get()
                        .build()
                    downloadClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IOException("下载失败 (HTTP ${resp.code})")
                        val body = resp.body
                        val total = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes
                        var downloaded = 0L
                        var lastEmit = 0L
                        body.byteStream().use { input ->
                            FileOutputStream(tmpFile).use { output ->
                                val buf = ByteArray(16 * 1024)
                                while (true) {
                                    val n = input.read(buf)
                                    if (n <= 0) break
                                    output.write(buf, 0, n)
                                    downloaded += n
                                    val now = System.currentTimeMillis()
                                    if (now - lastEmit >= 120L || downloaded == total) {
                                        lastEmit = now
                                        onProgress(downloaded, total)
                                    }
                                }
                                output.flush()
                            }
                        }
                        if (tmpFile.length() < 1024L * 1024L) {
                            tmpFile.delete()
                            throw IOException("安装包不完整，请重试")
                        }
                        if (destFile.exists()) destFile.delete()
                        tmpFile.renameTo(destFile)
                        onProgress(destFile.length(), destFile.length())
                        return@runCatching destFile
                    }
                } catch (t: Throwable) {
                    tmpFile.delete()
                    lastErr = t
                }
            }
            throw (lastErr ?: IOException("下载安装包失败"))
        }
    }

    fun canRequestPackageInstalls(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            appContext.packageManager.canRequestPackageInstalls()
        } else true

    fun buildInstallPermissionIntent(): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${appContext.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun buildInstallApkIntent(apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    companion object {
        const val CHECK_COOLDOWN_MS = 12L * 60L * 60L * 1000L

        /** 实测国内免 VPN 全通的 4 路 GitHub 加速镜像（400~500ms 响应） */
        val DOMESTIC_GH_MIRRORS: List<String> = listOf(
            "https://edgeone.gh-proxy.org/",
            "https://gh-proxy.org/",
            "https://hk.gh-proxy.org/",
            "https://gh-proxy.com/"
        )

        /**
         * 生成候选请求 URL 列表：开启镜像加速时国内 4 路优先、直连兜底；关闭时仅直连。
         */
        fun buildCandidateUrls(rawUrl: String, useMirrorFallback: Boolean): List<String> {
            val clean = rawUrl.trim()
            if (clean.isEmpty()) return emptyList()
            val isGitHub = clean.startsWith("https://github.com/") || clean.startsWith("https://api.github.com/")
            return if (useMirrorFallback && isGitHub) {
                DOMESTIC_GH_MIRRORS.map { it + clean } + clean
            } else {
                listOf(clean)
            }
        }

        fun sanitizeApkFileName(release: AppReleaseInfo): String =
            release.apkFileName.ifBlank { "LuminaRead-${release.versionName}.apk" }
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")

        fun validateCachedApk(file: File, expectedSizeBytes: Long): File? {
            if (!file.isFile) return null
            val len = file.length()
            val valid = if (expectedSizeBytes > 0L) len == expectedSizeBytes else len >= 10L * 1024L * 1024L
            return if (valid) file else null
        }

        /**
         * 纯 JVM 可测试的 GitHub Release JSON 解析器。
         */
        fun parseLatestReleaseJson(rawJson: String, currentVersion: String): AppReleaseInfo? {
            if (rawJson.isBlank()) return null
            val parser = Json { ignoreUnknownKeys = true }
            val obj = runCatching { parser.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
            if (obj["draft"]?.jsonPrimitive?.booleanOrNull == true) return null
            if (obj["prerelease"]?.jsonPrimitive?.booleanOrNull == true) return null

            val tagName = obj["tag_name"]?.jsonPrimitive?.content?.trim().orEmpty()
            if (tagName.isBlank()) return null
            if (!SemverComparator.isNewer(tagName, currentVersion)) return null

            val versionName = SemverComparator.normalizeVersion(tagName)
            val assets = obj["assets"]?.jsonArray
            val apkAsset = assets?.mapNotNull { runCatching { it.jsonObject }.getOrNull() }
                ?.firstOrNull { asset ->
                    asset["name"]?.jsonPrimitive?.content?.endsWith(".apk", ignoreCase = true) == true
                }
            val apkUrl = apkAsset?.get("browser_download_url")?.jsonPrimitive?.content.orEmpty()
            val apkName = apkAsset?.get("name")?.jsonPrimitive?.content.orEmpty()
            val apkSize = apkAsset?.get("size")?.jsonPrimitive?.longOrNull ?: 0L
            val htmlUrl = obj["html_url"]?.jsonPrimitive?.content.orEmpty()

            return AppReleaseInfo(
                versionName = versionName,
                tagName = tagName,
                releaseNotes = obj["body"]?.jsonPrimitive?.content?.trim().orEmpty(),
                htmlUrl = htmlUrl,
                apkDownloadUrl = apkUrl,
                apkFileName = apkName,
                apkSizeBytes = apkSize,
                publishedAt = obj["published_at"]?.jsonPrimitive?.content?.take(10).orEmpty()
            )
        }
    }
}
