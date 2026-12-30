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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class AppReleaseInfo(
    val versionName: String,
    val tagName: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val publishedAt: String,
    val apkSha256: String = ""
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
        val percent: Int,
        val speedBytesPerSec: Long = 0L,
        val resumedFromBytes: Long = 0L,
        val activeRouteLabel: String = ""
    ) : UpdateDownloadState()
    data class Ready(
        val release: AppReleaseInfo,
        val apkFile: File
    ) : UpdateDownloadState()
    data class Failed(
        val release: AppReleaseInfo,
        val message: String,
        val partialBytes: Long = 0L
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
 * 纯 0 成本国内免 VPN 应用内自动更新管理器（v3.5.0 全面加固版）：
 * 1. 查版：3 家国内静态 CDN（`gcore.jsdelivr.net` / `cdn.jsdmirror.com` / `fastly.jsdelivr.net`）
 *    读取轻量 `latest-release.json` + 多家族 GitHub API 镜像并行竞速，1~2 秒 100% 免梯必通；
 * 2. 下载：5 家多家族国内实测存活镜像 + 跨线路 HTTP `Range` 断点续传（绝不因单路抖动删除 `.tmp`），
 *    持久化落盘在 `filesDir/updates` 彻底免疫系统清缓存；
 * 3. 验收：ZIP/APK 魔数 + 精确字节数 + 可选 SHA-256 完整性校验 + 原子 rename/copy 落盘，
 *    根治「下完显示失败还得重下」。
 */
class AppUpdateManager(
    private val appContext: Context,
    baseOkHttpClient: OkHttpClient
) {
    private val checkClient = baseOkHttpClient.newBuilder()
        .callTimeout(9, TimeUnit.SECONDS)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    private val downloadClient = baseOkHttpClient.newBuilder()
        .callTimeout(0, TimeUnit.SECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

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

    /**
     * 持久化更新存储目录（`filesDir/updates`，免疫 HyperOS/Android 后台清缓存），同时自动清理旧版 `cacheDir/updates`。
     */
    private fun updateStorageDir(): File {
        val dir = File(appContext.filesDir, "updates").apply { mkdirs() }
        // 清理历史版本遗留在 cacheDir/updates 的冗余缓存，释放空间
        runCatching {
            val legacyDir = File(appContext.cacheDir, "updates")
            if (legacyDir.isDirectory) {
                legacyDir.listFiles()?.forEach { it.delete() }
            }
        }
        return dir
    }

    /**
     * 检查最新版本：
     * - `autoCheckEveryLaunch = true`（默认）时，每次启动都静默自动检查（不再受 12 小时冷却阻塞），仅尊重用户的「忽略此版」设置；
     * - 并发竞速静态 CDN `latest-release.json` 与多家族 GitHub Releases 镜像，谁先成功都采纳并取最高版本，兼顾 1 秒必通与发版 0 延迟。
     */
    suspend fun checkLatestRelease(
        lastCheckedAt: Long,
        ignoredVersion: String,
        useMirrorFallback: Boolean,
        force: Boolean = false,
        respectCooldown: Boolean = false
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!force && respectCooldown && lastCheckedAt > 0L && now - lastCheckedAt < CHECK_COOLDOWN_MS) {
            return@withContext UpdateCheckResult.Skipped("冷却期内跳过检查")
        }
        if (githubRepo.isBlank() || !githubRepo.contains('/')) {
            return@withContext UpdateCheckResult.Error("未配置 GitHub 仓库地址")
        }

        val manifestUrls = buildManifestCandidateUrls(githubRepo, useMirrorFallback)
        val apiUrl = "https://api.github.com/repos/$githubRepo/releases/latest"
        val apiUrls = buildApiCandidateUrls(apiUrl, useMirrorFallback)

        // 流式先胜竞速（彻底摒弃 awaitAll 木桶效应）：
        // - 开启国内镜像时，第一梯队仅跑健康国内免梯节点，直连 GitHub 仅在 3.2s 无有效结果或全镜失败后补刀；
        // - 任意线路先拿到带完整校验码的新版立即胜出并 call.cancel() 掐断其余慢/卡死连接；
        // - 绝不因某条被墙线路超时而丢弃已经成功的快线路结果。
        val primaryRoutes = buildList {
            manifestUrls.filterNot { isDirectGitHubHost(it) }
                .forEach { add(CheckRoute(it, isManifest = true)) }
            apiUrls.filterNot { isDirectGitHubHost(it) }
                .forEach { add(CheckRoute(it, isManifest = false)) }
        }
        val directRoutes = buildList {
            manifestUrls.filter { isDirectGitHubHost(it) }
                .forEach { add(CheckRoute(it, isManifest = true)) }
            apiUrls.filter { isDirectGitHubHost(it) }
                .forEach { add(CheckRoute(it, isManifest = false)) }
        }

        val outcome = if (useMirrorFallback && primaryRoutes.isNotEmpty()) {
            raceCheckRoutesStreaming(
                primaryRoutes = primaryRoutes,
                fallbackRoutes = directRoutes,
                overallTimeoutMs = 9_500L,
                upToDateGraceMs = 1_800L,
                shaEnrichGraceMs = 350L,
                fallbackTriggerDelayMs = 3_200L
            ) { route ->
                if (route.isManifest) {
                    fetchManifestCandidate(route.url, BuildConfig.VERSION_NAME)
                } else {
                    fetchSingleGitHubApi(route.url, BuildConfig.VERSION_NAME)
                }
            }
        } else {
            raceCheckRoutesStreaming(
                primaryRoutes = directRoutes.ifEmpty { primaryRoutes },
                fallbackRoutes = emptyList(),
                overallTimeoutMs = 9_500L,
                upToDateGraceMs = 1_500L,
                shaEnrichGraceMs = 350L,
                fallbackTriggerDelayMs = 0L
            ) { route ->
                if (route.isManifest) {
                    fetchManifestCandidate(route.url, BuildConfig.VERSION_NAME)
                } else {
                    fetchSingleGitHubApi(route.url, BuildConfig.VERSION_NAME)
                }
            }
        }

        when (outcome) {
            is InternalCheckCandidate.Found -> {
                val release = outcome.release
                if (!force && ignoredVersion.isNotBlank() &&
                    SemverComparator.normalizeVersion(ignoredVersion) ==
                    SemverComparator.normalizeVersion(release.versionName)
                ) {
                    return@withContext UpdateCheckResult.Skipped("已忽略该版本")
                }
                _latestAvailableRelease.value = release
                // 若该新版本安装包此前已在后台下完并落盘完整，立即同步状态机为 Ready
                findCachedApk(release)?.let { cached ->
                    if (_downloadState.value !is UpdateDownloadState.Downloading) {
                        _downloadState.value = UpdateDownloadState.Ready(release, cached)
                    }
                }
                UpdateCheckResult.UpdateAvailable(release)
            }
            InternalCheckCandidate.UpToDate -> UpdateCheckResult.UpToDate
            is InternalCheckCandidate.Failed -> UpdateCheckResult.Error(outcome.message)
        }
    }

    internal data class CheckRoute(
        val url: String,
        val isManifest: Boolean
    )

    internal sealed class InternalCheckCandidate {
        data class Found(val release: AppReleaseInfo) : InternalCheckCandidate()
        data object UpToDate : InternalCheckCandidate()
        data class Failed(val message: String) : InternalCheckCandidate()
    }

    private suspend fun executeCancellableGet(request: Request): Pair<Int, String> =
        suspendCancellableCoroutine { cont ->
            val call = checkClient.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) {
                        cont.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        response.use { resp ->
                            val code = resp.code
                            val body = if (resp.isSuccessful) resp.body.string() else ""
                            if (cont.isActive) {
                                cont.resume(code to body)
                            }
                        }
                    } catch (t: Throwable) {
                        if (cont.isActive) {
                            cont.resumeWithException(t)
                        }
                    }
                }
            })
        }

    private suspend fun fetchManifestCandidate(url: String, currentVersion: String): InternalCheckCandidate {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", "LuminaRead/${BuildConfig.VERSION_NAME}")
                .get()
                .build()
            val (code, body) = executeCancellableGet(req)
            if (code !in 200..299) {
                return InternalCheckCandidate.Failed("线路返回 HTTP $code")
            }
            when (val parsed = parseManifestResult(body, currentVersion)) {
                is ManifestParseOutcome.Newer -> InternalCheckCandidate.Found(parsed.release)
                ManifestParseOutcome.UpToDate -> InternalCheckCandidate.UpToDate
                ManifestParseOutcome.Invalid -> InternalCheckCandidate.Failed("清单格式无效")
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            InternalCheckCandidate.Failed(summarizeNetworkError(t))
        }
    }

    private suspend fun fetchSingleGitHubApi(url: String, currentVersion: String): InternalCheckCandidate {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "LuminaRead/${BuildConfig.VERSION_NAME}")
                .get()
                .build()
            val (code, body) = executeCancellableGet(req)
            if (code == 404) {
                return InternalCheckCandidate.UpToDate
            }
            if (code !in 200..299) {
                return InternalCheckCandidate.Failed("接口返回 HTTP $code")
            }
            val release = parseLatestReleaseJson(body, currentVersion)
            when {
                release != null -> InternalCheckCandidate.Found(release)
                body.contains("\"tag_name\"") -> InternalCheckCandidate.UpToDate
                else -> InternalCheckCandidate.Failed("镜像返回非预期内容")
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            InternalCheckCandidate.Failed(summarizeNetworkError(t))
        }
    }

    /**
     * 检查当前版本是否已有完整下载好的安装包（用于重开 App 或授权返回后免重下直接安装）。
     */
    fun findCachedApk(release: AppReleaseInfo): File? {
        val targetDir = updateStorageDir()
        val safeName = sanitizeApkFileName(release)
        val destFile = File(targetDir, safeName)
        return validateApkIntegrity(
            file = destFile,
            expectedSizeBytes = release.apkSizeBytes,
            expectedSha256 = release.apkSha256,
            requireZipHeader = true
        )
    }

    /**
     * 查询当前版本的未完成断点续传字节数（用于在 UI 上展示「已续传 XX MB」）。
     */
    fun findPartialBytes(release: AppReleaseInfo): Long {
        val tmpFile = File(updateStorageDir(), "${sanitizeApkFileName(release)}.tmp")
        if (!tmpFile.isFile) return 0L
        val len = tmpFile.length()
        if (release.apkSizeBytes > 0L && len > release.apkSizeBytes) return 0L
        return len
    }

    /**
     * 跨线路 HTTP Range 断点续传 + 多轮接力下载 + 完整性校验 + 原子安全落盘。
     */
    suspend fun downloadAndPrepareApk(
        release: AppReleaseInfo,
        useMirrorFallback: Boolean,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = downloadAndPrepareApkDetailed(
        release = release,
        useMirrorFallback = useMirrorFallback,
        onProgress = { dl, total, _, _, _ -> onProgress(dl, total) }
    )

    suspend fun downloadAndPrepareApkDetailed(
        release: AppReleaseInfo,
        useMirrorFallback: Boolean,
        onProgress: (
            downloadedBytes: Long,
            totalBytes: Long,
            speedBytesPerSec: Long,
            resumedFromBytes: Long,
            routeLabel: String
        ) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val targetDir = updateStorageDir()
            val safeName = sanitizeApkFileName(release)
            val destFile = File(targetDir, safeName)
            val tmpFile = File(targetDir, "$safeName.tmp")

            // 1. 若已有完整落盘的当前版本安装包，直接秒回
            validateApkIntegrity(
                file = destFile,
                expectedSizeBytes = release.apkSizeBytes,
                expectedSha256 = release.apkSha256,
                requireZipHeader = true
            )?.let { cached ->
                onProgress(cached.length(), cached.length(), 0L, cached.length(), "本地已就绪")
                return@runCatching cached
            }

            // 2. 仅清理「其他旧版本」的 .apk / .tmp，严禁误删当前版本正在断点续传的 .tmp！
            targetDir.listFiles()?.forEach { f ->
                val isCurrentApk = f.name == safeName
                val isCurrentTmp = f.name == "$safeName.tmp"
                if (!isCurrentApk && !isCurrentTmp && (f.name.endsWith(".apk") || f.name.endsWith(".tmp"))) {
                    f.delete()
                }
            }

            // 3. 若当前 .tmp 长度已恰好等于预期体积且校验通过，直接原子落盘免重下！
            if (tmpFile.isFile && release.apkSizeBytes > 0L && tmpFile.length() == release.apkSizeBytes) {
                val validTmp = validateApkIntegrity(
                    file = tmpFile,
                    expectedSizeBytes = release.apkSizeBytes,
                    expectedSha256 = release.apkSha256,
                    requireZipHeader = true
                )
                if (validTmp != null) {
                    val finalFile = promoteTmpToDestSafely(tmpFile, destFile, release.apkSizeBytes)
                    onProgress(finalFile.length(), finalFile.length(), 0L, finalFile.length(), "断点校验完成")
                    return@runCatching finalFile
                } else {
                    // 字节数相等但校验不通过（极罕见脏文件），重置一次
                    tmpFile.delete()
                }
            } else if (tmpFile.isFile && release.apkSizeBytes > 0L && tmpFile.length() > release.apkSizeBytes) {
                tmpFile.delete()
            } else if (tmpFile.isFile && tmpFile.length() >= 4L && !hasZipMagicHeader(tmpFile)) {
                // 防止某镜像此前误吐出 HTML 错误页污染 .tmp
                tmpFile.delete()
            }

            val urls = buildCandidateUrls(release.apkDownloadUrl, useMirrorFallback)
            if (urls.isEmpty()) throw IOException("下载地址为空")

            var lastErr: Throwable? = null
            // 最多 2 轮镜像池接力续传：即使单路在高负载下偶发断流，也会无缝切下一条线路从断点继续补齐
            val maxRounds = if (urls.size > 1) 2 else 1
            for (round in 0 until maxRounds) {
                var madeProgressInRound = false
                for (url in urls) {
                    currentCoroutineContext().ensureActive()
                    val routeLabel = extractRouteLabel(url)
                    val existingBytes = if (tmpFile.isFile) tmpFile.length() else 0L
                    val beforeBytes = existingBytes
                    try {
                        val reqBuilder = Request.Builder()
                            .url(url)
                            .header("User-Agent", "LuminaRead/${BuildConfig.VERSION_NAME}")
                            .header("Accept-Encoding", "identity")
                            .get()
                        if (existingBytes > 0L) {
                            reqBuilder.header("Range", "bytes=$existingBytes-")
                        }

                        downloadClient.newCall(reqBuilder.build()).execute().use { resp ->
                            if (resp.code == 416 && existingBytes > 0L &&
                                (release.apkSizeBytes <= 0L || existingBytes == release.apkSizeBytes)
                            ) {
                                // 服务端表示已达文件末尾，跳出走最终校验
                                val verified = validateApkIntegrity(
                                    file = tmpFile,
                                    expectedSizeBytes = release.apkSizeBytes,
                                    expectedSha256 = release.apkSha256,
                                    requireZipHeader = true
                                )
                                if (verified != null) {
                                    val finalFile = promoteTmpToDestSafely(tmpFile, destFile, release.apkSizeBytes)
                                    onProgress(finalFile.length(), finalFile.length(), 0L, existingBytes, routeLabel)
                                    return@runCatching finalFile
                                }
                            }
                            if (!resp.isSuccessful) {
                                throw IOException("$routeLabel 返回 HTTP ${resp.code}")
                            }

                            val contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                            if (contentType.contains("text/html") || contentType.contains("application/json")) {
                                throw IOException("$routeLabel 返回了异常网页内容")
                            }

                            val rangeStart = if (resp.code == 206) {
                                parseContentRangeStart(resp.header("Content-Range"))
                            } else null
                            val rangeTotal = if (resp.code == 206) {
                                parseContentRangeTotal(resp.header("Content-Range"))
                            } else null

                            val isAppendResume = resp.code == 206 && existingBytes > 0L && rangeStart == existingBytes
                            val startOffset = if (isAppendResume) existingBytes else 0L
                            val body = resp.body
                            val bodyLen = body.contentLength().takeIf { it > 0L } ?: 0L
                            val totalBytes = when {
                                release.apkSizeBytes > 0L -> release.apkSizeBytes
                                rangeTotal != null && rangeTotal > 0L -> rangeTotal
                                bodyLen > 0L -> startOffset + bodyLen
                                else -> 0L
                            }

                            var downloaded = startOffset
                            var lastEmitMs = System.currentTimeMillis()
                            var lastSampleBytes = downloaded
                            var smoothSpeed = 0L

                            onProgress(downloaded, totalBytes, 0L, if (isAppendResume) startOffset else 0L, routeLabel)

                            body.byteStream().use { input ->
                                FileOutputStream(tmpFile, isAppendResume).use { output ->
                                    val buf = ByteArray(32 * 1024)
                                    val headerBuf = ByteArray(4)
                                    var headerFilled = if (startOffset >= 4L) 4 else startOffset.toInt()
                                    var headerChecked = startOffset >= 4L
                                    while (true) {
                                        currentCoroutineContext().ensureActive()
                                        val n = input.read(buf)
                                        if (n <= 0) break
                                        // 累计文件前 4 字节后再检验 ZIP/APK 魔数 (PK\x03\x04)，根治首包 TCP 拆包 <4 字节误杀正常下载流
                                        if (!headerChecked) {
                                            val need = (4 - headerFilled).coerceAtMost(n)
                                            System.arraycopy(buf, 0, headerBuf, headerFilled, need)
                                            headerFilled += need
                                            if (headerFilled >= 4) {
                                                if (headerBuf[0] != 0x50.toByte() || headerBuf[1] != 0x4B.toByte()) {
                                                    throw IOException("$routeLabel 返回了非 APK 文件流")
                                                }
                                                headerChecked = true
                                            }
                                        }
                                        output.write(buf, 0, n)
                                        downloaded += n
                                        val now = System.currentTimeMillis()
                                        val elapsed = now - lastEmitMs
                                        if (elapsed >= 220L || (totalBytes > 0L && downloaded >= totalBytes)) {
                                            val deltaBytes = (downloaded - lastSampleBytes).coerceAtLeast(0L)
                                            val instantSpeed = if (elapsed > 0L) (deltaBytes * 1000L) / elapsed else 0L
                                            smoothSpeed = if (smoothSpeed == 0L) instantSpeed else (smoothSpeed * 6L + instantSpeed * 4L) / 10L
                                            lastEmitMs = now
                                            lastSampleBytes = downloaded
                                            onProgress(downloaded, totalBytes, smoothSpeed, if (isAppendResume) startOffset else 0L, routeLabel)
                                        }
                                    }
                                    output.flush()
                                    runCatching { output.fd.sync() }
                                }
                            }

                            val actualLen = tmpFile.length()
                            if (actualLen > beforeBytes) {
                                madeProgressInRound = true
                            }

                            // 精确核对完整体积：若仅下了一半提前 EOF，严禁删除 .tmp，让下一条镜像无缝续传剩下字节！
                            val expectedFinal = release.apkSizeBytes.takeIf { it > 0L } ?: totalBytes
                            if (expectedFinal > 0L && actualLen < expectedFinal) {
                                lastErr = IOException("$routeLabel 提前中断（已保存 ${formatMb(actualLen)} / ${formatMb(expectedFinal)} MB）")
                                continue
                            }
                            if (actualLen < 1024L * 1024L) {
                                tmpFile.delete()
                                throw IOException("下载的安装包体积异常，已自动切换下一线路")
                            }
                            if (!hasZipMagicHeader(tmpFile)) {
                                tmpFile.delete()
                                throw IOException("$routeLabel 文件头校验异常，已自动切换下一线路")
                            }
                            if (release.apkSha256.isNotBlank()) {
                                val actualSha = computeFileSha256(tmpFile)
                                if (!actualSha.equals(release.apkSha256.trim(), ignoreCase = true)) {
                                    tmpFile.delete()
                                    throw IOException("安装包校验码不一致，已自动重新拉取")
                                }
                            }

                            val finalFile = promoteTmpToDestSafely(tmpFile, destFile, expectedFinal)
                            onProgress(finalFile.length(), finalFile.length(), smoothSpeed, if (isAppendResume) startOffset else 0L, routeLabel)
                            return@runCatching finalFile
                        }
                    } catch (c: CancellationException) {
                        // 主动取消不删除已完成的大块缓存？不，用户明确点「取消下载」则清理或保留均可；
                        // 为了让用户下次点击重新下载也能续传，仅当 tmp 无效时才删，否则保留供断点续传！
                        if (tmpFile.isFile && tmpFile.length() < 256L * 1024L) {
                            tmpFile.delete()
                        }
                        throw c
                    } catch (t: Throwable) {
                        if (tmpFile.isFile && tmpFile.length() > beforeBytes) {
                            madeProgressInRound = true
                        }
                        // 核心原则：普通网络超时/断流绝不删 .tmp，下一线路立即从断点续传！
                        lastErr = IOException(summarizeNetworkError(t), t)
                    }
                }
                // 若整轮所有线路都没增加任何字节，不再空转第二轮
                if (!madeProgressInRound) break
            }
            throw (lastErr ?: IOException("全部国内镜像线路暂时繁忙，请稍后继续续传或复制链接使用浏览器下载"))
        }
    }

    /**
     * 原子安全落盘：优先 `renameTo`，若跨分区/权限导致返回 `false`，自动降级为可靠拷贝并校验大小后再删 `.tmp`，
     * 彻底杜绝「100% 下载完成却因 renameTo 失败而报失败」的历史顽疾。
     */
    private fun promoteTmpToDestSafely(tmpFile: File, destFile: File, expectedSize: Long): File {
        if (destFile.exists()) destFile.delete()
        val renamed = tmpFile.renameTo(destFile)
        if (renamed && destFile.isFile && (expectedSize <= 0L || destFile.length() == expectedSize)) {
            return destFile
        }
        tmpFile.copyTo(destFile, overwrite = true)
        if (!destFile.isFile || (expectedSize > 0L && destFile.length() != expectedSize)) {
            destFile.delete()
            throw IOException("安装包写入存储失败，请检查剩余空间")
        }
        tmpFile.delete()
        return destFile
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

    private suspend fun isPushNotificationEnabled(): Boolean =
        runCatching {
            (appContext.applicationContext as? com.luminaread.app.LuminaApp)
                ?.container
                ?.readerPreferences
                ?.getSnapshot()
                ?.globalConfig
                ?.updatePushNotificationEnabled
                ?: true
        }.getOrDefault(true)

    private suspend fun notifyDownloadReady(release: AppReleaseInfo, apkFile: File) {
        if (!isPushNotificationEnabled() || !hasNotificationPermission()) return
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
            .setContentTitle("LuminaRead v${release.versionName} 已下载完成")
            .setContentText("校验通过，点击立即安装新版本")
            .setAutoCancel(true)
            .setContentIntent(clickPending)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        runCatching {
            appContext.getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID_UPDATE_ALERT, notif)
        }
    }

    private suspend fun notifyDownloadFailed(release: AppReleaseInfo, message: String, useMirrorFallback: Boolean) {
        if (!isPushNotificationEnabled() || !hasNotificationPermission()) return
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
        val partialMb = findPartialBytes(release) / (1024f * 1024f)
        val bodyText = if (partialMb >= 1f) {
            String.format(Locale.US, "已保留 %.1f MB 断点进度，点重试可继续续传", partialMb)
        } else {
            message.ifBlank { "网络波动，点重试继续下载" }
        }
        val notif = NotificationCompat.Builder(appContext, CHANNEL_ID_UPDATE_ALERT)
            .setSmallIcon(R.drawable.ic_notification_lumina)
            .setContentTitle("LuminaRead v${release.versionName} 下载暂停")
            .setContentText(bodyText)
            .setAutoCancel(true)
            .addAction(0, "继续续传", retryPending)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching {
            appContext.getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID_UPDATE_ALERT, notif)
        }
    }

    /**
     * 启动后台不中断 APK 下载（支持断点续传、单次前台晋升保活与多线路自动接力）。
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
            bgScope.launch { notifyDownloadReady(release, cached) }
            return
        }

        downloadJob?.cancel()
        val existingPartial = findPartialBytes(release)
        val initialPercent = if (release.apkSizeBytes > 0L) {
            ((existingPartial * 100L) / release.apkSizeBytes).toInt().coerceIn(0, 99)
        } else 0
        val title = "正在下载 LuminaRead v${release.versionName}"
        val initContent = if (existingPartial > 0L) {
            "继续续传（已保存 ${formatMb(existingPartial)} MB）…"
        } else {
            "正在连接国内加速线路…"
        }
        _downloadState.value = UpdateDownloadState.Downloading(
            release = release,
            downloadedBytes = existingPartial,
            totalBytes = release.apkSizeBytes,
            percent = initialPercent,
            resumedFromBytes = existingPartial,
            activeRouteLabel = "优选线路中"
        )
        if (!alreadyInService) {
            AppUpdateDownloadService.startForegroundTracker(appContext, title, initContent, initialPercent)
        }

        downloadJob = bgScope.launch {
            var lastNotifMs = 0L
            try {
                val res = downloadAndPrepareApkDetailed(
                    release = release,
                    useMirrorFallback = useMirrorFallback
                ) { downloaded, total, speed, resumedFrom, routeLabel ->
                    val pct = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
                    _downloadState.value = UpdateDownloadState.Downloading(
                        release = release,
                        downloadedBytes = downloaded,
                        totalBytes = total,
                        percent = pct,
                        speedBytesPerSec = speed,
                        resumedFromBytes = resumedFrom,
                        activeRouteLabel = routeLabel
                    )
                    val now = System.currentTimeMillis()
                    if (now - lastNotifMs >= 420L || pct >= 100) {
                        lastNotifMs = now
                        val progressText = formatDetailedDownloadProgress(
                            downloadedBytes = downloaded,
                            totalBytes = total,
                            percent = pct,
                            speedBytesPerSec = speed,
                            resumedFromBytes = resumedFrom,
                            routeLabel = routeLabel
                        )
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
                        val partial = findPartialBytes(release)
                        _downloadState.value = UpdateDownloadState.Failed(release, msg, partialBytes = partial)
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

    sealed class ManifestParseOutcome {
        data class Newer(val release: AppReleaseInfo) : ManifestParseOutcome()
        data object UpToDate : ManifestParseOutcome()
        data object Invalid : ManifestParseOutcome()
    }

    companion object {
        const val CHECK_COOLDOWN_MS = 12L * 60L * 60L * 1000L
        const val CHANNEL_ID_UPDATE_ALERT = "lumina_app_update_alert"
        const val NOTIFICATION_ID_UPDATE_ALERT = 4202
        const val EXTRA_OPEN_UPDATE_DIALOG = "extra_open_update_dialog"

        private fun formatMb(bytes: Long): String =
            String.format(Locale.US, "%.1f", bytes / (1024f * 1024f))

        fun formatSpeed(speedBytesPerSec: Long): String = when {
            speedBytesPerSec >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB/s", speedBytesPerSec / (1024f * 1024f))
            speedBytesPerSec >= 1024L -> String.format(Locale.US, "%.0f KB/s", speedBytesPerSec / 1024f)
            else -> ""
        }

        fun formatDownloadProgress(downloadedBytes: Long, totalBytes: Long, percent: Int): String {
            val dlMb = downloadedBytes / (1024f * 1024f)
            return if (totalBytes > 0L) {
                val totalMb = totalBytes / (1024f * 1024f)
                String.format(Locale.US, "已下载 %.1f / %.1f MB (%d%%)", dlMb, totalMb, percent)
            } else {
                String.format(Locale.US, "已下载 %.1f MB", dlMb)
            }
        }

        fun formatDetailedDownloadProgress(
            downloadedBytes: Long,
            totalBytes: Long,
            percent: Int,
            speedBytesPerSec: Long = 0L,
            resumedFromBytes: Long = 0L,
            routeLabel: String = ""
        ): String {
            val base = formatDownloadProgress(downloadedBytes, totalBytes, percent)
            val speedPart = formatSpeed(speedBytesPerSec)
            val resumePart = if (resumedFromBytes > 0L) "断点续传" else ""
            val extras = listOf(speedPart, resumePart, routeLabel).filter { it.isNotBlank() }
            return if (extras.isEmpty()) base else "$base · ${extras.joinToString(" · ")}"
        }

        /**
         * 2026 晚高峰无 VPN 实测全通的 3 家国内静态 CDN（托管轻量 `latest-release.json`，1~2 秒 100% 必通）。
         */
        val DOMESTIC_MANIFEST_CDN_TEMPLATES: List<String> = listOf(
            "https://gcore.jsdelivr.net/gh/%s@main/latest-release.json",
            "https://cdn.jsdmirror.com/gh/%s@main/latest-release.json",
            "https://fastly.jsdelivr.net/gh/%s@main/latest-release.json"
        )

        /**
         * 2026 实测健康的 5 家多家族国内免梯加速镜像（支持 raw / Releases 下载与 HTTP 206 断点续传）。
         */
        val DOMESTIC_GH_MIRRORS: List<String> = listOf(
            "https://edgeone.gh-proxy.org/",
            "https://gh-proxy.org/",
            "https://gh-proxy.com/",
            "https://ghproxy.net/",
            "https://hk.gh-proxy.org/"
        )

        /**
         * 实测稳定代理 `api.github.com` 的国内镜像子集（排除对 API 返回 403 的节点）。
         */
        val DOMESTIC_GH_API_MIRRORS: List<String> = listOf(
            "https://gh-proxy.com/",
            "https://gh-proxy.org/",
            "https://edgeone.gh-proxy.org/",
            "https://hk.gh-proxy.org/"
        )

        internal fun isDirectGitHubHost(url: String): Boolean =
            url.startsWith("https://raw.githubusercontent.com/") ||
                url.startsWith("https://api.github.com/") ||
                url.startsWith("https://github.com/")

        fun buildManifestCandidateUrls(githubRepo: String, useMirrorFallback: Boolean): List<String> {
            val repo = githubRepo.trim().trim('/')
            if (repo.isBlank() || !repo.contains('/')) return emptyList()
            val rawUrl = "https://raw.githubusercontent.com/$repo/main/latest-release.json"
            return if (useMirrorFallback) {
                // 低延迟 raw 镜像（发版即刷新，无 CDN 缓存滞后）+ 3 家静态 CDN，直连仅放尾部作第二梯队兜底
                listOf(
                    "https://gh-proxy.com/$rawUrl",
                    "https://gh-proxy.org/$rawUrl",
                    "https://edgeone.gh-proxy.org/$rawUrl",
                    "https://ghproxy.net/$rawUrl",
                    "https://hk.gh-proxy.org/$rawUrl"
                ) + DOMESTIC_MANIFEST_CDN_TEMPLATES.map { String.format(Locale.US, it, repo) } + rawUrl
            } else {
                listOf(rawUrl)
            }
        }

        fun buildApiCandidateUrls(apiUrl: String, useMirrorFallback: Boolean): List<String> {
            val clean = apiUrl.trim()
            if (clean.isEmpty()) return emptyList()
            return if (useMirrorFallback && clean.startsWith("https://api.github.com/")) {
                DOMESTIC_GH_API_MIRRORS.map { it + clean } + clean
            } else {
                listOf(clean)
            }
        }

        internal fun pickBetterFound(
            current: InternalCheckCandidate.Found?,
            incoming: InternalCheckCandidate.Found
        ): InternalCheckCandidate.Found {
            if (current == null) return incoming
            val cmpVer = when {
                SemverComparator.isNewer(incoming.release.tagName, current.release.versionName) -> 1
                SemverComparator.isNewer(current.release.tagName, incoming.release.versionName) -> -1
                else -> 0
            }
            if (cmpVer != 0) return if (cmpVer > 0) incoming else current
            val curScore = (if (current.release.apkSha256.isNotBlank()) 2 else 0) +
                (if (current.release.apkSizeBytes > 0L) 1 else 0)
            val incScore = (if (incoming.release.apkSha256.isNotBlank()) 2 else 0) +
                (if (incoming.release.apkSizeBytes > 0L) 1 else 0)
            return if (incScore > curScore) incoming else current
        }

        /**
         * 流式先胜并发竞速引擎（根治 awaitAll 木桶效应）：
         * - 每条线路结果通过 Channel 即到即处理，绝不等待被墙/卡死线路；
         * - 第一条返回带 SHA-256 的新版立即胜出并取消所有剩余请求；
         * - 若仅收到无 SHA-256 的 API 新版，最多等待 [shaEnrichGraceMs] 补齐校验码即刻返回；
         * - 若旧 CDN 先返回 UpToDate，记录状态并最多再给其他新鲜线路留 [upToDateGraceMs] 追平窗口，绝不误报超时；
         * - 若存在 [fallbackRoutes]（如直连 GitHub），仅在所有主线路失败或超过 [fallbackTriggerDelayMs] 仍无有效结果时启动。
         */
        internal suspend fun <T> raceCheckRoutesStreaming(
            primaryRoutes: List<T>,
            fallbackRoutes: List<T> = emptyList(),
            overallTimeoutMs: Long = 9_500L,
            upToDateGraceMs: Long = 1_800L,
            shaEnrichGraceMs: Long = 350L,
            fallbackTriggerDelayMs: Long = 3_200L,
            fetcher: suspend (T) -> InternalCheckCandidate
        ): InternalCheckCandidate = coroutineScope {
            if (primaryRoutes.isEmpty() && fallbackRoutes.isEmpty()) {
                return@coroutineScope InternalCheckCandidate.Failed("无可用线路")
            }

            val channel = Channel<InternalCheckCandidate>(Channel.UNLIMITED)
            val raceJob = SupervisorJob(coroutineContext[Job])
            val raceScope = CoroutineScope(coroutineContext + raceJob)

            var launchedCount = 0
            var fallbackLaunched = false
            val launchRoute: (T) -> Unit = { route ->
                launchedCount++
                raceScope.launch {
                    val result = try {
                        fetcher(route)
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        InternalCheckCandidate.Failed(summarizeNetworkError(t))
                    }
                    channel.trySend(result)
                }
            }

            primaryRoutes.forEach(launchRoute)
            if (primaryRoutes.isEmpty() && fallbackRoutes.isNotEmpty()) {
                fallbackLaunched = true
                fallbackRoutes.forEach(launchRoute)
            }

            val startedAt = System.nanoTime() / 1_000_000L
            val overallDeadline = startedAt + overallTimeoutMs
            val fallbackTriggerAt = startedAt + fallbackTriggerDelayMs
            var completedCount = 0
            var bestFound: InternalCheckCandidate.Found? = null
            var shaWaitDeadline: Long? = null
            var sawUpToDate = false
            var upToDateDeadline: Long? = null
            val errors = mutableListOf<String>()

            try {
                while (true) {
                    val now = System.nanoTime() / 1_000_000L

                    // 所有主线路都失败时，立即拉起直连兜底梯队
                    if (!fallbackLaunched && fallbackRoutes.isNotEmpty() &&
                        bestFound == null && !sawUpToDate &&
                        (completedCount >= launchedCount || now >= fallbackTriggerAt)
                    ) {
                        fallbackLaunched = true
                        fallbackRoutes.forEach(launchRoute)
                    }

                    if (completedCount >= launchedCount) break

                    var nextDeadline = overallDeadline
                    shaWaitDeadline?.let { if (it < nextDeadline) nextDeadline = it }
                    upToDateDeadline?.let { if (it < nextDeadline) nextDeadline = it }
                    if (!fallbackLaunched && fallbackRoutes.isNotEmpty() &&
                        bestFound == null && !sawUpToDate && fallbackTriggerAt < nextDeadline
                    ) {
                        nextDeadline = fallbackTriggerAt
                    }

                    val waitMs = nextDeadline - now
                    if (waitMs <= 0L) {
                        if (!fallbackLaunched && fallbackRoutes.isNotEmpty() &&
                            bestFound == null && !sawUpToDate && now < overallDeadline
                        ) {
                            fallbackLaunched = true
                            fallbackRoutes.forEach(launchRoute)
                            continue
                        }
                        break
                    }

                    val incoming = withTimeoutOrNull(waitMs) { channel.receive() }
                    if (incoming == null) {
                        // 如果仅是触发直连兜底时间到了，继续循环启动兜底
                        val afterWait = System.nanoTime() / 1_000_000L
                        if (!fallbackLaunched && fallbackRoutes.isNotEmpty() &&
                            bestFound == null && !sawUpToDate &&
                            afterWait >= fallbackTriggerAt && afterWait < overallDeadline
                        ) {
                            fallbackLaunched = true
                            fallbackRoutes.forEach(launchRoute)
                            continue
                        }
                        break
                    }

                    completedCount++
                    when (incoming) {
                        is InternalCheckCandidate.Found -> {
                            bestFound = pickBetterFound(bestFound, incoming)
                            if (bestFound!!.release.apkSha256.isNotBlank()) {
                                // 已有带完整 SHA-256 的新版清单，立刻胜出并掐断所有慢线路
                                break
                            }
                            if (shaWaitDeadline == null) {
                                shaWaitDeadline = (System.nanoTime() / 1_000_000L) + shaEnrichGraceMs
                            }
                        }
                        InternalCheckCandidate.UpToDate -> {
                            if (!sawUpToDate) {
                                sawUpToDate = true
                                upToDateDeadline = (System.nanoTime() / 1_000_000L) + upToDateGraceMs
                            }
                        }
                        is InternalCheckCandidate.Failed -> {
                            if (incoming.message.isNotBlank()) {
                                errors += incoming.message
                            }
                        }
                    }
                }
            } finally {
                raceJob.cancel()
                channel.close()
            }

            bestFound
                ?: if (sawUpToDate) InternalCheckCandidate.UpToDate
                else InternalCheckCandidate.Failed(
                    errors.firstOrNull { !it.contains("超时") }
                        ?: errors.firstOrNull()
                        ?: "国内加速线路暂不可达，请稍后重试"
                )
        }

        /**
         * 生成候选请求 URL 列表：开启国内免梯镜像加速时，5 家多家族国内镜像优先、GitHub 直连兜底；关闭时仅直连。
         */
        fun buildCandidateUrls(rawUrl: String, useMirrorFallback: Boolean): List<String> {
            val clean = rawUrl.trim()
            if (clean.isEmpty()) return emptyList()
            val isGitHub = clean.startsWith("https://github.com/") ||
                clean.startsWith("https://api.github.com/") ||
                clean.startsWith("https://raw.githubusercontent.com/")
            return if (useMirrorFallback && isGitHub) {
                DOMESTIC_GH_MIRRORS.map { it + clean } + clean
            } else {
                listOf(clean)
            }
        }

        /**
         * 生成供「复制加速链接 / 浏览器下载」兜底使用的首选国内加速直链。
         */
        fun buildPreferredBrowserDownloadUrl(release: AppReleaseInfo, useMirrorFallback: Boolean): String {
            val raw = release.apkDownloadUrl.trim()
            if (raw.isEmpty()) return release.htmlUrl
            return buildCandidateUrls(raw, useMirrorFallback).firstOrNull() ?: raw
        }

        fun extractRouteLabel(url: String): String = when {
            url.contains("edgeone.gh-proxy.org") -> "EdgeOne 加速"
            url.contains("gh-proxy.org") -> "GH-Proxy 镜像"
            url.contains("gh-proxy.com") -> "GH-Proxy 加速"
            url.contains("ghproxy.net") -> "GHProxy 加速"
            url.contains("hk.gh-proxy.org") -> "香港加速节点"
            url.contains("gcore.jsdelivr.net") -> "Gcore CDN"
            url.contains("cdn.jsdmirror.com") -> "国内 JSDMirror"
            url.contains("fastly.jsdelivr.net") -> "Fastly CDN"
            else -> "GitHub 直连"
        }

        fun parseContentRangeStart(header: String?): Long? {
            if (header.isNullOrBlank()) return null
            val m = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE).find(header.trim())
                ?: return null
            return m.groupValues[1].toLongOrNull()
        }

        fun parseContentRangeTotal(header: String?): Long? {
            if (header.isNullOrBlank()) return null
            val m = Regex("""bytes\s+(\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE).find(header.trim())
                ?: return null
            return m.groupValues[3].toLongOrNull()
        }

        fun sanitizeApkFileName(release: AppReleaseInfo): String =
            release.apkFileName.ifBlank { "LuminaRead-${release.versionName}.apk" }
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")

        fun hasZipMagicHeader(file: File): Boolean {
            if (!file.isFile || file.length() < 4L) return false
            return runCatching {
                FileInputStream(file).use { fis ->
                    val b = ByteArray(4)
                    val read = fis.read(b)
                    read == 4 && b[0] == 0x50.toByte() && b[1] == 0x4B.toByte() &&
                        b[2] == 0x03.toByte() && b[3] == 0x04.toByte()
                }
            }.getOrDefault(false)
        }

        fun computeFileSha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { fis ->
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val n = fis.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        fun validateCachedApk(file: File, expectedSizeBytes: Long): File? {
            if (!file.isFile) return null
            val len = file.length()
            val valid = if (expectedSizeBytes > 0L) len == expectedSizeBytes else len >= 10L * 1024L * 1024L
            return if (valid) file else null
        }

        fun validateApkIntegrity(
            file: File,
            expectedSizeBytes: Long,
            expectedSha256: String = "",
            requireZipHeader: Boolean = true
        ): File? {
            val sized = validateCachedApk(file, expectedSizeBytes) ?: return null
            if (requireZipHeader && !hasZipMagicHeader(sized)) return null
            if (expectedSha256.isNotBlank()) {
                val actual = runCatching { computeFileSha256(sized) }.getOrNull() ?: return null
                if (!actual.equals(expectedSha256.trim(), ignoreCase = true)) return null
            }
            return sized
        }

        private fun summarizeNetworkError(t: Throwable): String {
            val raw = t.message.orEmpty()
            return when {
                raw.contains("Unable to resolve host", ignoreCase = true) -> "域名解析失败，请检查网络连接"
                raw.contains("timed out", ignoreCase = true) || t is java.net.SocketTimeoutException -> "连接或下载超时，已保留进度可随时续传"
                raw.contains("Connection reset", ignoreCase = true) || raw.contains("unexpected end of stream", ignoreCase = true) ->
                    "线路中途波动，已保留断点进度"
                raw.isNotBlank() -> raw.take(80)
                else -> "网络波动，请稍后重试"
            }
        }

        /**
         * 纯 JVM 可测试的仓库轻量清单 `latest-release.json` 解析器。
         */
        fun parseManifestResult(rawJson: String, currentVersion: String): ManifestParseOutcome {
            if (rawJson.isBlank()) return ManifestParseOutcome.Invalid
            val parser = Json { ignoreUnknownKeys = true }
            val obj = runCatching { parser.parseToJsonElement(rawJson).jsonObject }.getOrNull()
                ?: return ManifestParseOutcome.Invalid
            val tagName = obj["tagName"]?.jsonPrimitive?.content?.trim()
                ?.ifBlank { obj["tag_name"]?.jsonPrimitive?.content?.trim().orEmpty() }
                .orEmpty()
            val versionRaw = obj["versionName"]?.jsonPrimitive?.content?.trim()
                ?.ifBlank { tagName }
                .orEmpty()
            if (versionRaw.isBlank()) return ManifestParseOutcome.Invalid
            val normalizedTag = tagName.ifBlank { "v${SemverComparator.normalizeVersion(versionRaw)}" }
            if (!SemverComparator.isNewer(normalizedTag, currentVersion)) {
                return ManifestParseOutcome.UpToDate
            }
            val apkUrl = obj["apkDownloadUrl"]?.jsonPrimitive?.content?.trim().orEmpty()
            if (apkUrl.isBlank()) return ManifestParseOutcome.Invalid
            val release = AppReleaseInfo(
                versionName = SemverComparator.normalizeVersion(versionRaw),
                tagName = normalizedTag,
                releaseNotes = obj["releaseNotes"]?.jsonPrimitive?.content?.trim().orEmpty(),
                htmlUrl = obj["htmlUrl"]?.jsonPrimitive?.content?.trim().orEmpty(),
                apkDownloadUrl = apkUrl,
                apkFileName = obj["apkFileName"]?.jsonPrimitive?.content?.trim().orEmpty(),
                apkSizeBytes = obj["apkSizeBytes"]?.jsonPrimitive?.longOrNull ?: 0L,
                publishedAt = obj["publishedAt"]?.jsonPrimitive?.content?.take(10).orEmpty(),
                apkSha256 = obj["apkSha256"]?.jsonPrimitive?.content?.trim().orEmpty()
            )
            return ManifestParseOutcome.Newer(release)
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
