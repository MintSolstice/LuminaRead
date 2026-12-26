package com.luminaread.app.core.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.luminaread.app.BuildConfig
import com.luminaread.app.MainActivity
import com.luminaread.app.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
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
import java.util.Locale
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

/**
 * 全局应用更新后台下载状态机（弹窗、设置页、系统通知栏三端实时同步）。
 */
sealed class UpdateDownloadState {
    data object Idle : UpdateDownloadState()
    data class Downloading(
        val release: AppReleaseInfo,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val percent: Int
    ) : UpdateDownloadState()
    data class Ready(
        val release: AppReleaseInfo,
        val apkFile: File
    ) : UpdateDownloadState()
    data class Failed(
        val release: AppReleaseInfo,
        val message: String
    ) : UpdateDownloadState()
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
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _downloadState = MutableStateFlow<UpdateDownloadState>(UpdateDownloadState.Idle)
    val downloadState: StateFlow<UpdateDownloadState> = _downloadState.asStateFlow()
    private val _latestAvailableRelease = MutableStateFlow<AppReleaseInfo?>(null)
    val latestAvailableRelease: StateFlow<AppReleaseInfo?> = _latestAvailableRelease.asStateFlow()

    @Volatile
    private var downloadJob: Job? = null
    @Volatile
    private var lastNotifiedTag: String? = null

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
                    _latestAvailableRelease.value = release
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
                                    currentCoroutineContext().ensureActive()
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
                } catch (c: CancellationException) {
                    tmpFile.delete()
                    throw c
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

    fun hasNotificationPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    private fun ensureAlertChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = appContext.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID_UPDATE_ALERT) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID_UPDATE_ALERT,
                    "新版本更新推送",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "发现新版本或安装包后台下载完成时提醒"
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    /**
     * 向系统通知栏推送「发现新版本」提醒（附带「后台下载」一键快捷按钮，同版本单会话去重不打扰）。
     */
    fun notifyUpdateAvailable(
        release: AppReleaseInfo,
        useMirrorFallback: Boolean,
        force: Boolean = false
    ) {
        _latestAvailableRelease.value = release
        if (!hasNotificationPermission()) return
        if (!force && lastNotifiedTag == release.tagName) return
        lastNotifiedTag = release.tagName
        ensureAlertChannel()

        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_UPDATE_DIALOG, true)
        }
        val openPending = PendingIntent.getActivity(
            appContext,
            2201,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val sizePart = if (release.apkSizeBytes > 0L) {
            String.format(Locale.US, "%.1f MB · ", release.apkSizeBytes / (1024f * 1024f))
        } else {
            ""
        }
        val noteLine = release.releaseNotes
            .lineSequence()
            .map { it.trim().trimStart('#', '-', '*', ' ') }
            .firstOrNull { it.isNotBlank() }
            ?.take(48)
            .orEmpty()
        val contentText = buildString {
            append(sizePart)
            append(noteLine.ifBlank { "点击查看更新详情或一键后台下载" })
        }

        val builder = NotificationCompat.Builder(appContext, CHANNEL_ID_UPDATE_ALERT)
            .setSmallIcon(R.drawable.ic_notification_lumina)
            .setContentTitle("发现 LuminaRead 新版本 v${release.versionName}")
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        if (release.apkDownloadUrl.isNotBlank()) {
            val bgDlIntent = AppUpdateDownloadService.buildStartFromNotificationIntent(
                context = appContext,
                release = release,
                useMirrorFallback = useMirrorFallback
            )
            val bgDlPending = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                PendingIntent.getForegroundService(
                    appContext,
                    2202,
                    bgDlIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            } else {
                PendingIntent.getService(
                    appContext,
                    2202,
                    bgDlIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }
            builder.addAction(0, "后台下载", bgDlPending)
        }

        runCatching {
            appContext.getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID_UPDATE_ALERT, builder.build())
        }
    }

    private fun notifyDownloadReady(release: AppReleaseInfo, apkFile: File) {
        if (!hasNotificationPermission()) return
        ensureAlertChannel()

        val clickPending = if (canRequestPackageInstalls()) {
            PendingIntent.getActivity(
                appContext,
                2203,
                buildInstallApkIntent(apkFile),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            val openIntent = Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_UPDATE_DIALOG, true)
            }
            PendingIntent.getActivity(
                appContext,
                2204,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val notif = NotificationCompat.Builder(appContext, CHANNEL_ID_UPDATE_ALERT)
            .setSmallIcon(R.drawable.ic_notification_lumina)
            .setContentTitle("LuminaRead v${release.versionName} 下载完成")
            .setContentText("点击立即安装新版本")
            .setAutoCancel(true)
            .setContentIntent(clickPending)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        runCatching {
            appContext.getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID_UPDATE_ALERT, notif)
        }
    }

    private fun notifyDownloadFailed(release: AppReleaseInfo, message: String, useMirrorFallback: Boolean) {
        if (!hasNotificationPermission()) return
        ensureAlertChannel()
        val retryIntent = AppUpdateDownloadService.buildStartFromNotificationIntent(
            context = appContext,
            release = release,
            useMirrorFallback = useMirrorFallback
        )
        val retryPending = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(
                appContext,
                2205,
                retryIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            PendingIntent.getService(
                appContext,
                2205,
                retryIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
        val notif = NotificationCompat.Builder(appContext, CHANNEL_ID_UPDATE_ALERT)
            .setSmallIcon(R.drawable.ic_notification_lumina)
            .setContentTitle("LuminaRead v${release.versionName} 下载失败")
            .setContentText(message.ifBlank { "网络异常，请重试" })
            .setAutoCancel(true)
            .addAction(0, "重试下载", retryPending)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching {
            appContext.getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID_UPDATE_ALERT, notif)
        }
    }

    /**
     * 启动后台不中断 APK 下载：
     * - 命中已下载完整缓存直接进入 [UpdateDownloadState.Ready]；
     * - 否则通过 [AppUpdateDownloadService] 前台保活持续下载，弹窗可随时关闭、切后台不断流。
     */
    fun startBackgroundDownload(
        release: AppReleaseInfo,
        useMirrorFallback: Boolean,
        alreadyInService: Boolean = false
    ) {
        _latestAvailableRelease.value = release
        val cur = _downloadState.value
        if (cur is UpdateDownloadState.Downloading && cur.release.tagName == release.tagName && downloadJob?.isActive == true) {
            return
        }
        findCachedApk(release)?.let { cached ->
            _downloadState.value = UpdateDownloadState.Ready(release, cached)
            if (alreadyInService) AppUpdateDownloadService.stop(appContext)
            notifyDownloadReady(release, cached)
            return
        }

        downloadJob?.cancel()
        val title = "正在下载 LuminaRead v${release.versionName}"
        _downloadState.value = UpdateDownloadState.Downloading(
            release = release,
            downloadedBytes = 0L,
            totalBytes = release.apkSizeBytes,
            percent = 0
        )
        if (!alreadyInService) {
            AppUpdateDownloadService.updateProgress(appContext, title, "正在连接下载线路…", 0)
        }

        downloadJob = bgScope.launch {
            var lastNotifMs = 0L
            try {
                val res = downloadAndPrepareApk(
                    release = release,
                    useMirrorFallback = useMirrorFallback
                ) { downloaded, total ->
                    val pct = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
                    _downloadState.value = UpdateDownloadState.Downloading(
                        release = release,
                        downloadedBytes = downloaded,
                        totalBytes = total,
                        percent = pct
                    )
                    val now = System.currentTimeMillis()
                    if (now - lastNotifMs >= 320L || pct >= 100) {
                        lastNotifMs = now
                        val progressText = formatDownloadProgress(downloaded, total, pct)
                        AppUpdateDownloadService.updateProgress(appContext, title, progressText, pct)
                    }
                }
                AppUpdateDownloadService.stop(appContext)
                res.fold(
                    onSuccess = { apk ->
                        _downloadState.value = UpdateDownloadState.Ready(release, apk)
                        notifyDownloadReady(release, apk)
                    },
                    onFailure = { err ->
                        val msg = err.message ?: "下载安装包失败"
                        _downloadState.value = UpdateDownloadState.Failed(release, msg)
                        notifyDownloadFailed(release, msg, useMirrorFallback)
                    }
                )
            } catch (c: CancellationException) {
                AppUpdateDownloadService.stop(appContext)
                _downloadState.value = UpdateDownloadState.Idle
                throw c
            }
        }
    }

    fun cancelBackgroundDownload() {
        downloadJob?.cancel()
        downloadJob = null
        AppUpdateDownloadService.stop(appContext)
        _downloadState.value = UpdateDownloadState.Idle
    }

    fun clearDownloadFailure() {
        if (_downloadState.value is UpdateDownloadState.Failed) {
            _downloadState.value = UpdateDownloadState.Idle
        }
    }

    companion object {
        const val CHECK_COOLDOWN_MS = 12L * 60L * 60L * 1000L
        const val CHANNEL_ID_UPDATE_ALERT = "lumina_app_update_alert"
        const val NOTIFICATION_ID_UPDATE_ALERT = 4202
        const val EXTRA_OPEN_UPDATE_DIALOG = "extra_open_update_dialog"

        fun formatDownloadProgress(downloadedBytes: Long, totalBytes: Long, percent: Int): String {
            val dlMb = downloadedBytes / (1024f * 1024f)
            return if (totalBytes > 0L) {
                val totalMb = totalBytes / (1024f * 1024f)
                String.format(Locale.US, "已下载 %.1f / %.1f MB (%d%%)", dlMb, totalMb, percent)
            } else {
                String.format(Locale.US, "已下载 %.1f MB", dlMb)
            }
        }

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
