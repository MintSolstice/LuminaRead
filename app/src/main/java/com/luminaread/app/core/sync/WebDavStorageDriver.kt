package com.luminaread.app.core.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.w3c.dom.Element
import org.w3c.dom.NodeList
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 标准 WebDAV 云存储驱动（兼容坚果云 / Alist / OpenList / Nextcloud / NAS）。
 */
class WebDavStorageDriver(
    baseOkHttpClient: OkHttpClient,
    serverUrl: String,
    private val username: String,
    private val password: String,
    remoteDir: String = "LuminaRead"
) : CloudStorageDriver {

    override val providerName: String = "WebDAV"

    private val client: OkHttpClient = baseOkHttpClient.cloneForCloudSync()
    private val authHeader: String? =
        if (username.isNotBlank() || password.isNotBlank()) Credentials.basic(username, password) else null

    private val normalizedBaseUrl: String = serverUrl.trim().trimEnd('/') + "/"
    private val rootDirPath: String = normalizeRelativePath(remoteDir)

    override suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(normalizedBaseUrl.startsWith("http://") || normalizedBaseUrl.startsWith("https://")) {
                "服务器地址须以 http:// 或 https:// 开头"
            }
            ensureDir("")
            list("")
            "WebDAV 连接成功（/$rootDirPath）"
        }
    }

    override suspend fun ensureDir(relativeDir: String) = withContext(Dispatchers.IO) {
        val full = combinePath(relativeDir)
        if (full.isBlank()) return@withContext
        val parts = full.split('/').filter { it.isNotBlank() }
        var acc = ""
        for (segment in parts) {
            acc = if (acc.isEmpty()) segment else "$acc/$segment"
            val url = buildUrl(acc, isDir = true)
            val req = Request.Builder()
                .url(url)
                .applyAuth()
                .method("MKCOL", null)
                .build()
            client.newCall(req).execute().use { resp ->
                when (resp.code) {
                    in 200..299, 301, 405, 409 -> Unit // 已存在或服务端返回 405 均视为目录可用
                    401, 403 -> throw IOException("WebDAV 认证失败 (${resp.code})，请检查用户名或应用密码")
                    else -> {
                        if (resp.code != 400) {
                            throw IOException("创建目录失败 (${resp.code}): /$acc")
                        }
                    }
                }
            }
        }
    }

    override suspend fun list(relativeDir: String): List<CloudRemoteEntry> = withContext(Dispatchers.IO) {
        val full = combinePath(relativeDir)
        val url = buildUrl(full, isDir = true)
        val propBody = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:propfind xmlns:d="DAV:">
              <d:prop>
                <d:displayname/>
                <d:getcontentlength/>
                <d:getlastmodified/>
                <d:resourcetype/>
              </d:prop>
            </d:propfind>
        """.trimIndent().toRequestBody("application/xml; charset=utf-8".toMediaType())

        val req = Request.Builder()
            .url(url)
            .applyAuth()
            .header("Depth", "1")
            .method("PROPFIND", propBody)
            .build()

        client.newCall(req).execute().use { resp ->
            when {
                resp.code == 404 -> return@withContext emptyList()
                resp.code == 401 || resp.code == 403 ->
                    throw IOException("WebDAV 认证失败 (${resp.code})，请检查账号或应用密码")
                resp.code !in 200..299 ->
                    throw IOException("读取远端目录失败 (${resp.code})")
            }
            val xml = resp.body.string()
            parsePropfindResponse(xml, relativeDir)
        }
    }

    override suspend fun readBytes(relativePath: String): ByteArray? = withContext(Dispatchers.IO) {
        val url = buildUrl(combinePath(relativePath), isDir = false)
        val req = Request.Builder()
            .url(url)
            .applyAuth()
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            when {
                resp.code == 404 -> null
                resp.code == 401 || resp.code == 403 ->
                    throw IOException("WebDAV 认证失败 (${resp.code})")
                !resp.isSuccessful ->
                    throw IOException("下载文件失败 (${resp.code}): $relativePath")
                else -> resp.body.bytes()
            }
        }
    }

    override suspend fun writeBytes(relativePath: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        val norm = normalizeRelativePath(relativePath)
        val parent = norm.substringBeforeLast('/', "")
        if (parent.isNotEmpty() || rootDirPath.isNotEmpty()) {
            ensureDir(parent)
        }
        val url = buildUrl(combinePath(norm), isDir = false)
        val mediaType = when {
            norm.endsWith(".json", true) -> "application/json; charset=utf-8"
            norm.endsWith(".epub", true) -> "application/epub+zip"
            norm.endsWith(".txt", true) -> "text/plain; charset=utf-8"
            else -> "application/octet-stream"
        }.toMediaType()

        val req = Request.Builder()
            .url(url)
            .applyAuth()
            .put(bytes.toRequestBody(mediaType))
            .build()
        client.newCall(req).execute().use { resp ->
            when {
                resp.code == 401 || resp.code == 403 ->
                    throw IOException("WebDAV 写入认证失败 (${resp.code})")
                resp.code == 429 ->
                    throw IOException("WebDAV 请求过于频繁 (429)，请稍后再试")
                !resp.isSuccessful ->
                    throw IOException("上传文件失败 (${resp.code}): $relativePath")
            }
        }
    }

    override suspend fun delete(relativePath: String) = withContext(Dispatchers.IO) {
        val url = buildUrl(combinePath(relativePath), isDir = false)
        val req = Request.Builder()
            .url(url)
            .applyAuth()
            .delete()
            .build()
        client.newCall(req).execute().use { resp ->
            if (resp.code == 404) return@withContext
            if (!resp.isSuccessful) {
                throw IOException("删除远端文件失败 (${resp.code}): $relativePath")
            }
        }
    }

    private fun Request.Builder.applyAuth(): Request.Builder =
        if (authHeader != null) header("Authorization", authHeader) else this

    private fun combinePath(relative: String): String {
        val r = normalizeRelativePath(relative)
        return when {
            rootDirPath.isEmpty() -> r
            r.isEmpty() -> rootDirPath
            else -> "$rootDirPath/$r"
        }
    }

    private fun buildUrl(pathFromBase: String, isDir: Boolean): String {
        val encoded = pathFromBase
            .split('/')
            .filter { it.isNotBlank() }
            .joinToString("/") { segment ->
                URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
            }
        val base = normalizedBaseUrl
        val url = if (encoded.isEmpty()) base else "$base$encoded"
        return if (isDir && !url.endsWith('/')) "$url/" else url
    }

    companion object {
        /**
         * 纯 JVM 可测试的 PROPFIND XML 解析器。
         */
        fun parsePropfindResponse(xml: String, requestRelativeDir: String): List<CloudRemoteEntry> {
            if (xml.isBlank()) return emptyList()
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            }
            val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
            val responses = findByLocalName(doc.documentElement, "response")
            val normDir = normalizeRelativePath(requestRelativeDir)
            val entries = mutableListOf<CloudRemoteEntry>()

            for (i in 0 until responses.length) {
                val respEl = responses.item(i) as? Element ?: continue
                val hrefRaw = firstText(respEl, "href")?.trim().orEmpty()
                if (hrefRaw.isBlank()) continue
                val decodedHref = runCatching {
                    URLDecoder.decode(hrefRaw, "UTF-8")
                }.getOrDefault(hrefRaw).trimEnd('/')

                // 第一条通常是目录本身
                if (i == 0 && (hrefRaw.endsWith('/') || decodedHref.endsWith("/$normDir") && normDir.isNotBlank())) {
                    continue
                }
                val resTypeNodes = findByLocalName(respEl, "resourcetype")
                val isDir = if (resTypeNodes.length > 0) {
                    val rtEl = resTypeNodes.item(0) as? Element
                    rtEl != null && findByLocalName(rtEl, "collection").length > 0
                } else {
                    hrefRaw.endsWith('/')
                }

                val name = firstText(respEl, "displayname")?.trim()?.takeIf { it.isNotBlank() }
                    ?: decodedHref.substringAfterLast('/')
                if (name.isBlank()) continue

                // 避免某些服务不以斜杠结尾导致目录自身被列出
                if (i == 0 && isDir && (normDir.isEmpty() || name.equals(normDir.substringAfterLast('/'), true))) {
                    continue
                }

                val size = firstText(respEl, "getcontentlength")?.trim()?.toLongOrNull() ?: 0L
                val modified = firstText(respEl, "getlastmodified")?.trim()?.let(::parseHttpDate) ?: 0L
                val rel = if (normDir.isEmpty()) name else "$normDir/$name"

                entries.add(
                    CloudRemoteEntry(
                        name = name,
                        relativePath = rel,
                        isDir = isDir,
                        sizeBytes = size,
                        modifiedAt = modified
                    )
                )
            }
            return entries
        }

        private fun findByLocalName(root: Element, localName: String): NodeList {
            val ns = root.getElementsByTagNameNS("*", localName)
            return if (ns.length > 0) ns else root.getElementsByTagName(localName)
        }

        private fun firstText(root: Element, localName: String): String? {
            val list = findByLocalName(root, localName)
            if (list.length == 0) return null
            return list.item(0)?.textContent
        }

        private fun parseHttpDate(value: String): Long {
            val patterns = listOf(
                "EEE, dd MMM yyyy HH:mm:ss z",
                "yyyy-MM-dd'T'HH:mm:ss'Z'"
            )
            for (p in patterns) {
                val parsed = runCatching {
                    SimpleDateFormat(p, Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("GMT")
                    }.parse(value)?.time
                }.getOrNull()
                if (parsed != null) return parsed
            }
            return 0L
        }
    }
}
