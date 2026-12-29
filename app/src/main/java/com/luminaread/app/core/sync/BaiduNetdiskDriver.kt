package com.luminaread.app.core.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale

/**
 * 百度网盘开放平台专属目录驱动（严格限定读写 `/apps/LuminaRead/`）。
 * 不触碰用户网盘其他任何个人文件；走官方三步分片上传 + dlink 流式下载。
 */
class BaiduNetdiskDriver(
    baseOkHttpClient: OkHttpClient,
    private val accessToken: String,
    private val tokenExpiresAt: Long,
    private val appFolderName: String = "LuminaRead"
) : CloudStorageDriver {

    override val providerName: String = "百度网盘"

    private val client: OkHttpClient = baseOkHttpClient.cloneForCloudSync()
    private val json = Json { ignoreUnknownKeys = true }
    private val appRoot: String = "/apps/${normalizeRelativePath(appFolderName).ifBlank { "LuminaRead" }}"

    private fun checkTokenValid() {
        if (accessToken.isBlank()) {
            throw IOException("尚未登录百度网盘，请先点击「一键授权登录」")
        }
        if (tokenExpiresAt > 0L && System.currentTimeMillis() >= tokenExpiresAt - 60_000L) {
            throw IOException("百度网盘授权已到期，请点击「重新授权」一键续签")
        }
    }

    override suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            checkTokenValid()
            val url = "https://pan.baidu.com/rest/2.0/xpan/nas?method=uinfo&access_token=${enc(accessToken)}"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", BAIDU_UA)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("百度网盘响应异常 (${resp.code})")
                val obj = json.parseToJsonElement(resp.body.string()).jsonObject
                val errno = obj["errno"]?.jsonPrimitive?.intOrNull ?: 0
                if (errno != 0) throw handleErrno(errno, obj["errmsg"]?.jsonPrimitive?.content)
                val name = obj["baidu_name"]?.jsonPrimitive?.content
                    ?: obj["netdisk_name"]?.jsonPrimitive?.content
                    ?: "已登录"
                "已连接百度网盘（$name · $appRoot）"
            }
        }
    }

    override suspend fun ensureDir(relativeDir: String) = withContext(Dispatchers.IO) {
        checkTokenValid()
        // 百度网盘 create 接口（rtype=3）上传文件时会自动创建多级父目录，这里保持轻量无多余请求
        Unit
    }

    override suspend fun list(relativeDir: String): List<CloudRemoteEntry> = withContext(Dispatchers.IO) {
        checkTokenValid()
        val fullDir = fullBaiduPath(relativeDir)
        val url = "https://pan.baidu.com/rest/2.0/xpan/file?method=list" +
            "&access_token=${enc(accessToken)}" +
            "&dir=${enc(fullDir)}" +
            "&order=name&limit=1000"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", BAIDU_UA)
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("读取百度网盘目录失败 (${resp.code})")
            val obj = json.parseToJsonElement(resp.body.string()).jsonObject
            val errno = obj["errno"]?.jsonPrimitive?.intOrNull ?: 0
            if (errno == -9 || errno == -7) return@withContext emptyList()
            if (errno != 0) throw handleErrno(errno, obj["errmsg"]?.jsonPrimitive?.content)

            val listArr = obj["list"]?.jsonArray ?: return@withContext emptyList()
            val normDir = normalizeRelativePath(relativeDir)
            listArr.mapNotNull { el ->
                val item = el.jsonObject
                val serverName = item["server_filename"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val isDir = (item["isdir"]?.jsonPrimitive?.intOrNull ?: 0) == 1
                val size = item["size"]?.jsonPrimitive?.longOrNull ?: 0L
                val mtime = (item["server_mtime"]?.jsonPrimitive?.longOrNull ?: 0L) * 1000L
                val fsId = item["fs_id"]?.jsonPrimitive?.longOrNull ?: 0L
                val rel = if (normDir.isEmpty()) serverName else "$normDir/$serverName"
                CloudRemoteEntry(
                    name = serverName,
                    relativePath = rel,
                    isDir = isDir,
                    sizeBytes = size,
                    modifiedAt = mtime,
                    remoteId = fsId
                )
            }
        }
    }

    override suspend fun readBytes(relativePath: String): ByteArray? = withContext(Dispatchers.IO) {
        checkTokenValid()
        val norm = normalizeRelativePath(relativePath)
        val parent = norm.substringBeforeLast('/', "")
        val fileName = norm.substringAfterLast('/')
        val entry = list(parent).firstOrNull { !it.isDir && it.name == fileName } ?: return@withContext null
        if (entry.remoteId == 0L) return@withContext null

        val metaUrl = "https://pan.baidu.com/rest/2.0/xpan/multimedia?method=filemetas" +
            "&access_token=${enc(accessToken)}" +
            "&fsids=${enc("[${entry.remoteId}]")}" +
            "&dlink=1"
        val metaReq = Request.Builder()
            .url(metaUrl)
            .header("User-Agent", BAIDU_UA)
            .get()
            .build()
        val dlink = client.newCall(metaReq).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("获取文件下载链接失败 (${resp.code})")
            val obj = json.parseToJsonElement(resp.body.string()).jsonObject
            val errno = obj["errno"]?.jsonPrimitive?.intOrNull ?: 0
            if (errno != 0) throw handleErrno(errno, obj["errmsg"]?.jsonPrimitive?.content)
            val listArr = obj["list"]?.jsonArray ?: return@withContext null
            if (listArr.isEmpty()) return@withContext null
            listArr[0].jsonObject["dlink"]?.jsonPrimitive?.content
        } ?: return@withContext null

        val downloadUrl = when {
            dlink.contains("access_token=") -> dlink
            dlink.contains('?') -> "$dlink&access_token=${enc(accessToken)}"
            else -> "$dlink?access_token=${enc(accessToken)}"
        }
        val dlReq = Request.Builder()
            .url(downloadUrl)
            .header("User-Agent", BAIDU_UA)
            .get()
            .build()
        client.newCall(dlReq).execute().use { resp ->
            if (resp.code == 404) return@withContext null
            if (!resp.isSuccessful) throw IOException("从百度网盘下载失败 (${resp.code}): $fileName")
            resp.body.bytes()
        }
    }

    override suspend fun writeBytes(relativePath: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        checkTokenValid()
        val remotePath = fullBaiduPath(relativePath)
        val chunks = splitChunks(bytes, CHUNK_SIZE_BYTES)
        val blockListJson = chunks.joinToString(prefix = "[", postfix = "]") { "\"${md5Hex(it)}\"" }

        // 1. precreate
        val precreateUrl = "https://pan.baidu.com/rest/2.0/xpan/file?method=precreate&access_token=${enc(accessToken)}"
        val precreateBody = FormBody.Builder()
            .add("path", remotePath)
            .add("size", bytes.size.toString())
            .add("isdir", "0")
            .add("autoinit", "1")
            .add("rtype", "3") // 同名覆盖
            .add("block_list", blockListJson)
            .build()
        val uploadId = client.newCall(
            Request.Builder().url(precreateUrl).header("User-Agent", BAIDU_UA).post(precreateBody).build()
        ).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("百度网盘预上传失败 (${resp.code})")
            val obj = json.parseToJsonElement(resp.body.string()).jsonObject
            val errno = obj["errno"]?.jsonPrimitive?.intOrNull ?: 0
            if (errno != 0) throw handleErrno(errno, obj["errmsg"]?.jsonPrimitive?.content)
            obj["uploadid"]?.jsonPrimitive?.content.orEmpty()
        }
        if (uploadId.isBlank()) throw IOException("百度网盘未返回 uploadid")

        // 2. superfile2 逐片上传
        chunks.forEachIndexed { partSeq, chunk ->
            val uploadUrl = "https://d.pcs.baidu.com/rest/2.0/pcs/superfile2" +
                "?method=upload" +
                "&access_token=${enc(accessToken)}" +
                "&type=tmpfile" +
                "&path=${enc(remotePath)}" +
                "&uploadid=${enc(uploadId)}" +
                "&partseq=$partSeq"
            val mpBody = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "file",
                    "part_$partSeq",
                    chunk.toRequestBody("application/octet-stream".toMediaType())
                )
                .build()
            client.newCall(
                Request.Builder().url(uploadUrl).header("User-Agent", BAIDU_UA).post(mpBody).build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("百度网盘分片上传失败 (${resp.code})")
                val bodyText = runCatching { resp.body.string() }.getOrDefault("")
                if (bodyText.startsWith("{")) {
                    val obj = runCatching { json.parseToJsonElement(bodyText).jsonObject }.getOrNull()
                    val errno = obj?.get("errno")?.jsonPrimitive?.intOrNull
                        ?: obj?.get("error_code")?.jsonPrimitive?.intOrNull
                        ?: 0
                    if (errno != 0) {
                        throw handleErrno(errno, obj?.get("error_msg")?.jsonPrimitive?.content ?: obj?.get("errmsg")?.jsonPrimitive?.content)
                    }
                }
            }
        }

        // 3. create 提交文件
        val createUrl = "https://pan.baidu.com/rest/2.0/xpan/file?method=create&access_token=${enc(accessToken)}"
        val createBody = FormBody.Builder()
            .add("path", remotePath)
            .add("size", bytes.size.toString())
            .add("isdir", "0")
            .add("uploadid", uploadId)
            .add("block_list", blockListJson)
            .add("rtype", "3")
            .build()
        client.newCall(
            Request.Builder().url(createUrl).header("User-Agent", BAIDU_UA).post(createBody).build()
        ).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("百度网盘完成上传失败 (${resp.code})")
            val obj = json.parseToJsonElement(resp.body.string()).jsonObject
            val errno = obj["errno"]?.jsonPrimitive?.intOrNull ?: 0
            if (errno != 0) throw handleErrno(errno, obj["errmsg"]?.jsonPrimitive?.content)
        }
    }

    override suspend fun delete(relativePath: String) = withContext(Dispatchers.IO) {
        checkTokenValid()
        val remotePath = fullBaiduPath(relativePath)
        val url = "https://pan.baidu.com/rest/2.0/xpan/filemanager?opera=delete&access_token=${enc(accessToken)}"
        val escapedPath = remotePath.replace("\\", "\\\\").replace("\"", "\\\"")
        val body = FormBody.Builder()
            .add("async", "0")
            .add("filelist", "[\"$escapedPath\"]")
            .build()
        client.newCall(
            Request.Builder().url(url).header("User-Agent", BAIDU_UA).post(body).build()
        ).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("百度网盘删除文件失败 (${resp.code})")
            val bodyText = runCatching { resp.body.string() }.getOrDefault("")
            if (bodyText.startsWith("{")) {
                val obj = runCatching { json.parseToJsonElement(bodyText).jsonObject }.getOrNull()
                val errno = obj?.get("errno")?.jsonPrimitive?.intOrNull ?: 0
                if (errno != 0 && errno != -9) {
                    throw handleErrno(errno, obj?.get("errmsg")?.jsonPrimitive?.content)
                }
            }
        }
    }

    private fun fullBaiduPath(relative: String): String {
        val norm = normalizeRelativePath(relative)
        return if (norm.isEmpty()) appRoot else "$appRoot/$norm"
    }

    private fun handleErrno(errno: Int, errmsg: String?): IOException = when (errno) {
        110, 111, -6 -> IOException("百度网盘授权已到期，请点击「重新授权续签」")
        -10, 31066, 31190 -> IOException("百度网盘剩余空间不足，请清理空间或保持「书籍文件本体同步」关闭")
        31062 -> IOException("文件名包含百度网盘不支持的字符")
        -7, -9 -> IOException("目录或文件不存在")
        else -> IOException("百度网盘错误 ($errno)${if (!errmsg.isNullOrBlank()) ": $errmsg" else ""}")
    }

    private fun splitChunks(data: ByteArray, chunkSize: Int): List<ByteArray> {
        if (data.isEmpty()) return listOf(ByteArray(0))
        val out = ArrayList<ByteArray>((data.size + chunkSize - 1) / chunkSize)
        var offset = 0
        while (offset < data.size) {
            val end = minOf(offset + chunkSize, data.size)
            out.add(data.copyOfRange(offset, end))
            offset = end
        }
        return out
    }

    private fun md5Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("MD5").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) sb.append(String.format(Locale.US, "%02x", b))
        return sb.toString()
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    companion object {
        private const val BAIDU_UA = "pan.baidu.com"
        private const val CHUNK_SIZE_BYTES = 4 * 1024 * 1024
    }
}
