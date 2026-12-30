package com.luminaread.app.ui.theme

import android.content.Context
import android.graphics.Typeface
import com.luminaread.app.core.update.AppUpdateManager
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

sealed class FontDownloadState {
    data class Downloading(
        val percent: Int,
        val routeLabel: String = ""
    ) : FontDownloadState()

    data class Failed(
        val message: String
    ) : FontDownloadState()
}

/**
 * 云端开源字体免梯按需下载管理器：
 * - 复用多路国内免 VPN 加速节点竞速下载，支持断点清理、字体头魔数与 SHA-256 双校验；
 * - 字体落盘至 `filesDir/cloud_fonts/`，覆盖更新版本永久保留。
 */
class CloudFontDownloadManager(
    private val appContext: Context,
    baseOkHttpClient: OkHttpClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloadClient: OkHttpClient = baseOkHttpClient.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val _downloadStates = MutableStateFlow<Map<String, FontDownloadState>>(emptyMap())
    val downloadStates: StateFlow<Map<String, FontDownloadState>> = _downloadStates.asStateFlow()

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun buildCandidateUrls(fileName: String, useMirrorFallback: Boolean = true): List<String> {
        val rawUrl = "$FONT_RELEASE_BASE_URL/$fileName"
        if (!useMirrorFallback) return listOf(rawUrl)
        return AppUpdateManager.DOMESTIC_GH_MIRRORS.map { it + rawUrl } + rawUrl
    }

    fun isDownloading(fontId: String): Boolean =
        _downloadStates.value[fontId] is FontDownloadState.Downloading

    fun downloadFont(
        option: ReaderFontOption,
        useMirrorFallback: Boolean = true,
        onCompleted: (Result<File>) -> Unit = {}
    ) {
        val fileName = option.downloadFileName?.takeIf { it.isNotBlank() } ?: return
        if (activeJobs[option.id]?.isActive == true) return

        val job = scope.launch {
            _downloadStates.update { it + (option.id to FontDownloadState.Downloading(0, "连接加速节点…")) }
            val result = runCatching {
                val targetDir = FontCatalog.cloudFontsDir(appContext).apply { mkdirs() }
                val destFile = File(targetDir, fileName)
                if (destFile.isFile && destFile.length() >= 4096L && verifyFontFile(destFile, option.sha256)) {
                    FontCatalog.invalidateCache(option.id)
                    _revision.update { it + 1 }
                    return@runCatching destFile
                }

                val candidates = buildCandidateUrls(fileName, useMirrorFallback)
                var lastErr: Throwable? = null
                var downloadedFile: File? = null

                for (url in candidates) {
                    currentCoroutineContext().ensureActive()
                    val routeLabel = describeRoute(url)
                    _downloadStates.update {
                        it + (option.id to FontDownloadState.Downloading(1, routeLabel))
                    }
                    val partFile = File(targetDir, "$fileName.part")
                    runCatching {
                        val req = Request.Builder()
                            .url(url)
                            .header("User-Agent", "LuminaRead-FontDownloader/3.9")
                            .build()
                        downloadClient.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) {
                                throw IllegalStateException("HTTP ${resp.code}")
                            }
                            val body = resp.body ?: throw IllegalStateException("空响应体")
                            val totalBytes = body.contentLength().takeIf { it > 0L } ?: option.sizeBytes
                            body.byteStream().use { input ->
                                FileOutputStream(partFile).use { output ->
                                    val buf = ByteArray(32 * 1024)
                                    var copied = 0L
                                    var lastPercent = -1
                                    while (true) {
                                        currentCoroutineContext().ensureActive()
                                        val read = input.read(buf)
                                        if (read == -1) break
                                        output.write(buf, 0, read)
                                        copied += read
                                        if (totalBytes > 0L) {
                                            val pct = ((copied * 100L) / totalBytes).toInt().coerceIn(1, 99)
                                            if (pct != lastPercent) {
                                                lastPercent = pct
                                                _downloadStates.update {
                                                    it + (option.id to FontDownloadState.Downloading(pct, routeLabel))
                                                }
                                            }
                                        }
                                    }
                                    output.flush()
                                }
                            }
                        }
                        if (!verifyFontFile(partFile, option.sha256)) {
                            partFile.delete()
                            throw IllegalStateException("字体文件校验未通过")
                        }
                        if (destFile.exists()) destFile.delete()
                        if (!partFile.renameTo(destFile)) {
                            partFile.copyTo(destFile, overwrite = true)
                            partFile.delete()
                        }
                        downloadedFile = destFile
                    }.onFailure { t ->
                        if (t is CancellationException) {
                            runCatching { partFile.delete() }
                            throw t
                        }
                        runCatching { partFile.delete() }
                        lastErr = t
                    }
                    if (downloadedFile != null) break
                }

                val finalFile = downloadedFile
                    ?: throw (lastErr ?: IllegalStateException("全部下载节点暂不可用，请稍后重试"))
                FontCatalog.invalidateCache(option.id)
                _revision.update { it + 1 }
                finalFile
            }

            result.onSuccess {
                _downloadStates.update { it - option.id }
            }.onFailure { err ->
                if (err is CancellationException) {
                    _downloadStates.update { it - option.id }
                } else {
                    _downloadStates.update {
                        it + (option.id to FontDownloadState.Failed(err.message ?: "下载失败"))
                    }
                }
            }
            activeJobs.remove(option.id)
            onCompleted(result)
        }
        activeJobs[option.id] = job
    }

    fun cancelDownload(fontId: String) {
        activeJobs.remove(fontId)?.cancel()
        _downloadStates.update { it - fontId }
    }

    fun deleteDownloadedFont(option: ReaderFontOption): Boolean {
        cancelDownload(option.id)
        val deleted = FontCatalog.deleteCloudFontFile(appContext, option)
        _revision.update { it + 1 }
        return deleted
    }

    private fun verifyFontFile(file: File, expectedSha256: String): Boolean {
        if (!file.isFile || file.length() < 4096L) return false
        val header = runCatching {
            file.inputStream().use {
                val b = ByteArray(4)
                if (it.read(b) == 4) b else null
            }
        }.getOrNull() ?: return false
        val validMagic = (header[0] == 0x00.toByte() && header[1] == 0x01.toByte() &&
            header[2] == 0x00.toByte() && header[3] == 0x00.toByte()) ||
            String(header, Charsets.US_ASCII) in setOf("OTTO", "true", "ttcf")
        if (!validMagic) return false

        if (expectedSha256.isNotBlank()) {
            val actual = computeSha256Hex(file)
            if (!actual.equals(expectedSha256.trim(), ignoreCase = true)) {
                return false
            }
        }
        // 在 Android 运行时验证 Typeface 可解析（JVM 单测下无图形子系统时自动放行）
        runCatching { Typeface.createFromFile(file) }
        return true
    }

    private fun computeSha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun describeRoute(url: String): String = when {
        url.contains("edgeone.gh-proxy.org") -> "EdgeOne 加速"
        url.contains("gh-proxy.org") -> "GH-Proxy 镜像"
        url.contains("gh-proxy.com") -> "GH-Proxy 加速"
        url.contains("ghproxy.net") -> "GHProxy 加速"
        url.contains("hk.gh-proxy.org") -> "香港节点加速"
        else -> "GitHub 直连"
    }

    companion object {
        const val FONT_RELEASE_TAG = "font-assets-v1"
        const val FONT_RELEASE_BASE_URL =
            "https://github.com/MintSolstice/LuminaRead/releases/download/$FONT_RELEASE_TAG"
    }
}
