package com.luminaread.app.core.sync

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.luminaread.app.BuildConfig
import com.luminaread.app.data.prefs.ReaderPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class BaiduAuthState(
    val isWaitingForBrowser: Boolean = false,
    val lastMessage: String? = null,
    val lastError: String? = null
)

/**
 * 免 WebView、免 SecretKey 的百度网盘 OAuth2 授权管理器（Implicit Grant + 本地回环监听）。
 * - 零 SecretKey 打包进 APK，开源合规安全；
 * - 通过系统浏览器完成授权后自动回跳 `luminaread://oauth/done` 唤回 App。
 */
class BaiduNetdiskAuthManager(
    private val appContext: Context,
    baseOkHttpClient: OkHttpClient,
    private val prefs: ReaderPreferences
) {
    private val client = baseOkHttpClient.newBuilder()
        .callTimeout(15, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(BaiduAuthState())
    val state: StateFlow<BaiduAuthState> = _state.asStateFlow()

    @Volatile
    private var activeServer: ServerSocket? = null
    private var waitJob: Job? = null

    fun resolveAppKey(customAppKey: String): String =
        customAppKey.trim().ifBlank { BuildConfig.BAIDU_APP_KEY.trim() }

    fun startBrowserAuth(customAppKey: String): Result<Unit> {
        val appKey = resolveAppKey(customAppKey)
        if (appKey.isBlank()) {
            val err = "当前构建未内置百度 AppKey，请在下方展开项填入你申请的 AppKey"
            _state.value = BaiduAuthState(lastError = err)
            return Result.failure(IllegalStateException(err))
        }

        cancelPendingAuth()

        return runCatching {
            val server = ServerSocket().apply {
                reuseAddress = true
                bind(java.net.InetSocketAddress(InetAddress.getByName("127.0.0.1"), LOOPBACK_PORT), 4)
                soTimeout = 180_000
            }
            activeServer = server
            _state.value = BaiduAuthState(isWaitingForBrowser = true, lastMessage = "请在浏览器中完成百度网盘授权…")

            waitJob = scope.launch {
                listenForToken(server)
            }

            val encodedRedirect = URLEncoder.encode(REDIRECT_URI, "UTF-8")
            val authUrl = "https://openapi.baidu.com/oauth/2.0/authorize" +
                "?response_type=token" +
                "&client_id=${URLEncoder.encode(appKey, "UTF-8")}" +
                "&redirect_uri=$encodedRedirect" +
                "&scope=basic,netdisk" +
                "&display=mobile"

            val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(authUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(browserIntent)
        }.onFailure { e ->
            cancelPendingAuth()
            _state.value = BaiduAuthState(lastError = "无法拉起浏览器授权：${e.message}")
        }
    }

    fun cancelPendingAuth() {
        waitJob?.cancel()
        waitJob = null
        runCatching { activeServer?.close() }
        activeServer = null
        if (_state.value.isWaitingForBrowser) {
            _state.value = _state.value.copy(isWaitingForBrowser = false)
        }
    }

    suspend fun logout() {
        cancelPendingAuth()
        prefs.updateGlobalConfig {
            it.copy(
                baiduAccessToken = "",
                baiduTokenExpiresAt = 0L,
                baiduUserName = "",
                syncProvider = if (it.syncProvider == SyncProviderType.BAIDU_NETDISK.name) {
                    SyncProviderType.NONE.name
                } else {
                    it.syncProvider
                }
            )
        }
        _state.value = BaiduAuthState(lastMessage = "已退出百度网盘授权")
    }

    private suspend fun listenForToken(server: ServerSocket) = withContext(Dispatchers.IO) {
        try {
            val deadline = System.currentTimeMillis() + 180_000L
            while (System.currentTimeMillis() < deadline && !server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (_: SocketTimeoutException) {
                    break
                } catch (_: Throwable) {
                    break
                }

                socket.use { s ->
                    s.soTimeout = 5_000
                    val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                    val requestLine = reader.readLine().orEmpty()
                    // 完整消耗掉浏览器发送的 HTTP 请求头至空行再回写并关连接，杜绝内核 TCP RST 引发浏览器回传失败
                    var headerCount = 0
                    while (headerCount < 64) {
                        val line = runCatching { reader.readLine() }.getOrNull() ?: break
                        if (line.isEmpty()) break
                        headerCount++
                    }
                    val target = requestLine.split(' ').getOrNull(1).orEmpty()

                    when {
                        target.startsWith("/callback") -> {
                            sendHtml(s.getOutputStream(), CALLBACK_BRIDGE_HTML)
                        }

                        target.startsWith("/capture") -> {
                            val query = target.substringAfter('?', "")
                            val params = parseQuery(query)
                            val token = params["access_token"].orEmpty()
                            val expiresInSec = params["expires_in"]?.toLongOrNull() ?: (30L * 86400L)
                            val errorDesc = params["error_description"] ?: params["error"]

                            if (token.isNotBlank()) {
                                val userName = fetchUserName(token)
                                val expiresAt = System.currentTimeMillis() + expiresInSec * 1000L
                                prefs.updateGlobalConfig {
                                    it.copy(
                                        syncProvider = SyncProviderType.BAIDU_NETDISK.name,
                                        baiduAccessToken = token,
                                        baiduTokenExpiresAt = expiresAt,
                                        baiduUserName = userName
                                    )
                                }
                                _state.value = BaiduAuthState(
                                    isWaitingForBrowser = false,
                                    lastMessage = if (userName.isNotBlank()) {
                                        "已连接百度网盘：$userName"
                                    } else {
                                        "百度网盘授权成功"
                                    }
                                )
                                sendText(s.getOutputStream(), "200 OK", "ok")
                                return@withContext
                            } else {
                                _state.value = BaiduAuthState(
                                    isWaitingForBrowser = false,
                                    lastError = errorDesc ?: "未获取到授权凭证"
                                )
                                sendText(s.getOutputStream(), "400 Bad Request", "missing_token")
                                return@withContext
                            }
                        }

                        else -> {
                            sendText(s.getOutputStream(), "200 OK", "LuminaRead OAuth Ready")
                        }
                    }
                }
            }
            if (_state.value.isWaitingForBrowser) {
                _state.value = BaiduAuthState(
                    isWaitingForBrowser = false,
                    lastError = "授权等待超时，请重试"
                )
            }
        } finally {
            runCatching { server.close() }
            if (activeServer === server) {
                activeServer = null
            }
            if (_state.value.isWaitingForBrowser) {
                _state.value = _state.value.copy(isWaitingForBrowser = false)
            }
        }
    }

    private fun fetchUserName(accessToken: String): String {
        val url = "https://pan.baidu.com/rest/2.0/xpan/nas?method=uinfo&access_token=${
            URLEncoder.encode(accessToken, "UTF-8")
        }"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "pan.baidu.com")
            .get()
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching ""
                val obj = json.parseToJsonElement(resp.body.string()).jsonObject
                obj["baidu_name"]?.jsonPrimitive?.content
                    ?: obj["netdisk_name"]?.jsonPrimitive?.content
                    ?: ""
            }
        }.getOrDefault("")
    }

    private fun parseQuery(raw: String): Map<String, String> =
        raw.split('&')
            .filter { it.contains('=') }
            .associate { pair ->
                val k = pair.substringBefore('=')
                val v = pair.substringAfter('=')
                val dk = runCatching { URLDecoder.decode(k, "UTF-8") }.getOrDefault(k)
                val dv = runCatching { URLDecoder.decode(v, "UTF-8") }.getOrDefault(v)
                dk to dv
            }

    private fun sendHtml(out: java.io.OutputStream, html: String) {
        val bytes = html.toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        out.write(headers.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    private fun sendText(out: java.io.OutputStream, status: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 $status\r\n" +
            "Content-Type: text/plain; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        out.write(headers.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    companion object {
        const val LOOPBACK_PORT = 18423
        const val REDIRECT_URI = "http://127.0.0.1:$LOOPBACK_PORT/callback"

        private val CALLBACK_BRIDGE_HTML = """
            <!doctype html>
            <html lang="zh-CN">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>LuminaRead 授权完成</title>
              <style>
                body { font-family: system-ui, -apple-system, sans-serif; display: flex; min-height: 90vh;
                       align-items: center; justify-content: center; background: #F5F6F8; color: #1C2026; margin: 0; padding: 24px; }
                .card { background: #fff; border-radius: 20px; padding: 28px 24px; max-width: 360px; width: 100%;
                        text-align: center; box-shadow: 0 12px 32px rgba(20, 30, 50, 0.08); }
                h2 { margin: 0 0 10px; font-size: 20px; }
                p { margin: 0 0 18px; color: #5C6470; font-size: 14px; line-height: 1.5; }
                a { display: inline-block; background: #2D5D4E; color: #fff; text-decoration: none;
                    padding: 10px 22px; border-radius: 12px; font-weight: 600; font-size: 14px; }
              </style>
            </head>
            <body>
              <div class="card">
                <h2 id="title">正在完成授权…</h2>
                <p id="desc">请稍候，正在将凭证安全传回 LuminaRead。</p>
                <a id="backBtn" href="luminaread://oauth/done" style="display:none">返回 LuminaRead</a>
              </div>
              <script>
                (function() {
                  var hash = window.location.hash ? window.location.hash.substring(1) : "";
                  var qs = hash || (window.location.search ? window.location.search.substring(1) : "");
                  fetch("/capture?" + qs)
                    .then(function(r) {
                      if (r.ok) {
                        document.getElementById("title").textContent = "授权成功";
                        document.getElementById("desc").textContent = "百度网盘已安全连接到 LuminaRead，可以切回应用开始同步。";
                        document.getElementById("backBtn").style.display = "inline-block";
                        setTimeout(function() { window.location.href = "luminaread://oauth/done"; }, 350);
                      } else {
                        document.getElementById("title").textContent = "授权未完成";
                        document.getElementById("desc").textContent = "请返回 LuminaRead 重新发起授权。";
                      }
                    })
                    .catch(function() {
                      document.getElementById("title").textContent = "回传失败";
                      document.getElementById("desc").textContent = "请保持 LuminaRead 在后台运行后重试。";
                    });
                })();
              </script>
            </body>
            </html>
        """.trimIndent()
    }
}
