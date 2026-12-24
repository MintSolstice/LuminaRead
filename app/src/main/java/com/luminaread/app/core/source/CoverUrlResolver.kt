package com.luminaread.app.core.source

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URI

/**
 * 全链路封面 URL 清洗、番茄防 403/过期签名自愈与大厂 CDN 智能 Referer 路由器（v2.2.0）：
 * 1. 自动剥离 Legado 书源特有的 `,{"headers":{"Referer":...}}` 后缀并提取自定义请求头；
 * 2. 自动补全 `//cdn...` 协议相对链接与反斜杠转义；
 * 3. 自动将字节系易 403 的 `bytecdn.cn/novel-pic/<id>` 与带短期过期签名的 `fqnovelpic.com/novel-pic/<id>`
 *    重写为永久免签名直出图床 `https://p6-novel.byteimg.com/origin/novel-pic/<id>`；
 * 4. 按目标图片宿主域名智能匹配官方 Referer（杜绝书架野源 URL 跨站污染大厂封面触发 403）。
 */
object CoverUrlResolver {

    const val DEFAULT_MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    const val DEFAULT_IMAGE_ACCEPT =
        "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"

    private val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }
    private val novelPicIdRegex = Regex("""/(novel-pic/[A-Za-z0-9_-]+)""")

    data class ResolvedCoverRequest(
        val url: String,
        val referer: String?,
        val userAgent: String = DEFAULT_MOBILE_UA,
        val extraHeaders: Map<String, String> = emptyMap()
    )

    /** 判断输入字符串是否为远程图片链接（含 `//` 协议相对链接与 Legado `,{headers}` 链接） */
    fun isRemoteCoverUrl(raw: String?): Boolean {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return false
        return s.startsWith("http://", ignoreCase = true) ||
            s.startsWith("https://", ignoreCase = true) ||
            s.startsWith("//")
    }

    /**
     * 将易 403 或短期过期的番茄/字节 `novel-pic/` 链接重写为永久免签名稳定原图 URL。
     */
    fun rewriteByteDanceNovelCover(url: String): String {
        val lower = url.lowercase()
        val isByteNovelHost = lower.contains("bytecdn.cn") ||
            lower.contains("fqnovelpic.com") ||
            lower.contains("snssdk.com")
        if (!isByteNovelHost) return url
        val m = novelPicIdRegex.find(url) ?: return url
        val picPath = m.groupValues[1]
        return "https://p6-novel.byteimg.com/origin/$picPath"
    }

    /**
     * 按大厂图片 CDN 宿主域名自动推导匹配的官方 Referer，彻底避免空 Referer 或野源跨站 Referer 触发 403。
     */
    fun inferOfficialReferer(url: String): String? {
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull().orEmpty()
        if (host.isBlank()) return null
        return when {
            host.contains("hdslb.com") || host.contains("biliimg.com") || host.contains("bilibili.com") ->
                "https://manga.bilibili.com/"
            host.contains("kkmh.com") || host.contains("kuaikanmanhua.com") ->
                "https://www.kuaikanmanhua.com/"
            host.contains("pstatic.net") || host.contains("dongmanmanhua.cn") ->
                "https://www.dongmanmanhua.cn/"
            host.contains("yuewen.com") || host.contains("qidian.com") ->
                "https://www.qidian.com/"
            host.contains("jjwxc.net") ->
                "https://www.jjwxc.net/"
            host.contains("zongheng.com") ->
                "https://book.zongheng.com/"
            host.contains("fqnovelpic.com") || host.contains("byteimg.com") || host.contains("bytecdn.cn") ->
                "https://fanqienovel.com/"
            host.contains("wtzw.com") || host.contains("qimao.com") ->
                "https://www.qimao.com/"
            host.contains("sfacg.com") ->
                "https://book.sfacg.com/"
            host.contains("17k.com") ->
                "https://www.17k.com/"
            host.contains("mkzhan.com") || host.contains("mkzcdn.com") ->
                "https://www.mkzhan.com/"
            host.contains("weread") ->
                "https://weread.qq.com/"
            host.contains("gtimg.com") || host.contains("qpic.cn") || host.contains("acimg.cn") || host.contains("qq.com") ->
                if (url.contains("weread", ignoreCase = true) || url.contains("wfqqreader", ignoreCase = true)) {
                    "https://weread.qq.com/"
                } else {
                    "https://ac.qq.com/"
                }
            else -> null
        }
    }

    /**
     * 完整解析远程封面链接：支持 Legado `,{"headers":{...}}`、协议相对 `//`、番茄重写与智能 Referer。
     */
    fun resolve(rawUrl: String?, fallbackReferer: String? = null): ResolvedCoverRequest? {
        val trimmed = rawUrl?.trim()?.replace("&amp;", "&")?.replace("\\/", "/").orEmpty()
        if (!isRemoteCoverUrl(trimmed)) return null

        var cleanUrl = trimmed
        val extraHeaders = LinkedHashMap<String, String>()

        // 解析 Legado 封面后缀 `,{"headers":{"Referer":"...","User-Agent":"..."}}`
        val commaJsonIdx = trimmed.indexOf(",{")
        if (commaJsonIdx > 8) {
            cleanUrl = trimmed.substring(0, commaJsonIdx).trim()
            val jsonPart = trimmed.substring(commaJsonIdx + 1).trim()
            runCatching {
                val root = lenientJson.parseToJsonElement(jsonPart) as? JsonObject
                val headersObj = root?.get("headers") as? JsonObject
                headersObj?.forEach { (k, v) ->
                    val s = (v as? JsonPrimitive)?.contentOrNull?.trim()
                    if (!s.isNullOrBlank()) extraHeaders[k] = s
                }
            }
        }

        if (cleanUrl.startsWith("//")) {
            cleanUrl = "https:$cleanUrl"
        }
        if (cleanUrl.isBlank()) return null

        cleanUrl = rewriteByteDanceNovelCover(cleanUrl)

        val explicitReferer = extraHeaders.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
        val explicitUa = extraHeaders.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
        val officialReferer = inferOfficialReferer(cleanUrl)
        val selfOrigin = runCatching {
            val u = URI(cleanUrl)
            if (!u.scheme.isNullOrBlank() && !u.host.isNullOrBlank()) "${u.scheme}://${u.host}/" else null
        }.getOrNull()

        // 优先级：规则显式 Referer > 大厂官方 CDN Referer（防野源污染）> 调用方传入 > 封面同源
        val finalReferer = explicitReferer
            ?: officialReferer
            ?: fallbackReferer?.trim()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?: selfOrigin

        val filteredExtra = extraHeaders.filterKeys {
            !it.equals("Referer", ignoreCase = true) && !it.equals("User-Agent", ignoreCase = true)
        }

        return ResolvedCoverRequest(
            url = cleanUrl,
            referer = finalReferer,
            userAgent = explicitUa ?: DEFAULT_MOBILE_UA,
            extraHeaders = filteredExtra
        )
    }
}
