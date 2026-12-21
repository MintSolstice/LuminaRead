package com.luminaread.app.core.source

import com.github.liuyueyi.quick.transfer.ChineseUtils
import com.luminaread.app.core.model.BookSourceRule
import kotlinx.serialization.json.JsonPrimitive
import org.mozilla.javascript.ClassShutter
import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.NativeArray
import org.mozilla.javascript.NativeJavaObject
import org.mozilla.javascript.NativeObject
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import org.mozilla.javascript.Undefined
import org.mozilla.javascript.WrapFactory
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Lazily isolated Mozilla Rhino 1.8.1 sandbox for Legado 3.x `@js:` / `<js>...</js>` rules.
 *
 * CRITICAL:
 * - Always runs in interpreted mode (`optimizationLevel = -1`) because Android cannot
 *   dynamically load JVM bytecode emitted by Rhino's optimizer.
 * - Enforces an instruction-count deadline (default 5s) so infinite loops cannot hang the app.
 * - Must NEVER be referenced outside `com.luminaread.app.core.source`.
 */
class RhinoJsBridge(
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val httpFetcher: ((String) -> String)? = null,
    private val httpPoster: ((url: String, body: String, headersJson: String?) -> String)? = null,
    private val logger: (String) -> Unit = {},
    private val httpExecutor: ((url: String, method: String, body: String?, headers: Map<String, String>?) -> JsStrResponse)? = null,
    private val cookieJar: SourceCookieJar? = null,
    sharedCache: ConcurrentHashMap<String, String>? = null
) {
    private val memoryCache = sharedCache ?: ConcurrentHashMap()
    private val variableStore = ConcurrentHashMap<String, String>()

    @Volatile
    var lastError: String? = null
        private set

    fun clearLastError() {
        lastError = null
    }

    internal fun putVar(key: String, value: String) {
        if (key.isNotBlank()) variableStore[key] = value
    }

    internal fun getVar(key: String): String = variableStore[key].orEmpty()

    internal fun putCache(key: String, value: String) {
        if (key.isNotBlank()) memoryCache[key] = value
    }

    internal fun getCache(key: String): String? = memoryCache[key]

    companion object {
        const val DEFAULT_TIMEOUT_MS = 5_000L
        private const val INSTRUCTION_CHECK_INTERVAL = 10_000
        private const val DEADLINE_KEY = "luminaread.rhino.deadlineMs"
        private val HEX_CHARS = "0123456789abcdef".toCharArray()

        private val BLOCKED_CLASS_PREFIXES = listOf(
            "java.lang.Runtime",
            "java.lang.Process",
            "java.lang.System",
            "java.lang.ClassLoader",
            "java.lang.Thread",
            "java.lang.reflect.",
            "java.io.File",
            "java.io.RandomAccessFile",
            "java.nio.file.",
            "javax.script.",
            "android.os.Process",
            "dalvik."
        )

        private val SANDBOX_CLASS_SHUTTER = ClassShutter { fullClassName ->
            BLOCKED_CLASS_PREFIXES.none { prefix -> fullClassName.startsWith(prefix) }
        }

        private val SANDBOX_WRAP_FACTORY = object : WrapFactory() {
            init {
                isJavaPrimitiveWrap = false
            }

            override fun wrap(cx: Context?, scope: Scriptable?, obj: Any?, staticType: Class<*>?): Any? {
                return super.wrap(cx, scope, obj, staticType)
            }
        }

        private class TimeoutError(message: String) : Error(message)

        private val SANDBOX_CONTEXT_FACTORY = object : ContextFactory() {
            override fun makeContext(): Context {
                val cx = super.makeContext()
                // MUST be -1 on Android (no dynamic JVM bytecode compilation).
                cx.optimizationLevel = -1
                cx.languageVersion = Context.VERSION_ES6
                cx.instructionObserverThreshold = INSTRUCTION_CHECK_INTERVAL
                cx.setClassShutter(SANDBOX_CLASS_SHUTTER)
                cx.wrapFactory = SANDBOX_WRAP_FACTORY
                return cx
            }

            override fun observeInstructionCount(cx: Context, instructionCount: Int) {
                val deadline = cx.getThreadLocal(DEADLINE_KEY) as? Long ?: return
                if (System.currentTimeMillis() > deadline) {
                    throw TimeoutError("JS execution timed out")
                }
            }

            override fun hasFeature(cx: Context?, featureIndex: Int): Boolean {
                return when (featureIndex) {
                    Context.FEATURE_ENABLE_JAVA_MAP_ACCESS -> true
                    else -> super.hasFeature(cx, featureIndex)
                }
            }
        }

        internal fun toHeaderMap(raw: Any?): Map<String, String> {
            return when (raw) {
                null, is Undefined -> emptyMap()
                is Map<*, *> -> raw.entries.mapNotNull { (k, v) ->
                    val key = k?.toString()?.trim().orEmpty()
                    val value = v?.toString()?.trim().orEmpty()
                    if (key.isNotEmpty() && value.isNotEmpty()) key to value else null
                }.toMap()
                is NativeObject -> {
                    val out = LinkedHashMap<String, String>()
                    for (id in raw.ids) {
                        val key = id?.toString()?.trim().orEmpty()
                        val v = raw.get(id)
                        val value = unwrapStatic(v)?.toString()?.trim().orEmpty()
                        if (key.isNotEmpty() && value.isNotEmpty()) out[key] = value
                    }
                    out
                }
                is String -> {
                    val obj = OnlineBookService.parseUrlOptions(raw) ?: return emptyMap()
                    obj.mapValues { (_, v) ->
                        when (v) {
                            is JsonPrimitive -> v.content
                            else -> v.toString()
                        }
                    }
                }
                else -> emptyMap()
            }
        }

        private fun unwrapStatic(value: Any?): Any? = when (value) {
            null, is Undefined -> null
            is NativeJavaObject -> value.unwrap()
            else -> value
        }

        internal fun toByteArray(input: Any?): ByteArray = when (input) {
            null, is Undefined -> ByteArray(0)
            is ByteArray -> input
            is String -> input.toByteArray(StandardCharsets.UTF_8)
            else -> input.toString().toByteArray(StandardCharsets.UTF_8)
        }

        internal fun hexToBytes(hex: String?): ByteArray {
            if (hex.isNullOrBlank()) return ByteArray(0)
            val clean = hex.trim().replace(" ", "").replace("\n", "").replace("\r", "")
            if (clean.length % 2 != 0) return ByteArray(0)
            val out = ByteArray(clean.length / 2)
            for (i in out.indices) {
                out[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
            return out
        }

        internal fun bytesToHex(bytes: ByteArray): String {
            val sb = StringBuilder(bytes.size * 2)
            for (b in bytes) {
                val v = b.toInt() and 0xFF
                sb.append(HEX_CHARS[v ushr 4])
                sb.append(HEX_CHARS[v and 0x0F])
            }
            return sb.toString()
        }

        internal fun decodeBase64Bytes(str: String?): ByteArray {
            if (str.isNullOrBlank()) return ByteArray(0)
            val normalized = str.trim().replace("\r", "").replace("\n", "").replace(" ", "")
            return try {
                Base64.getDecoder().decode(normalized)
            } catch (_: IllegalArgumentException) {
                runCatching { Base64.getUrlDecoder().decode(normalized) }.getOrDefault(ByteArray(0))
            }
        }

        internal fun mapToJson(map: Map<String, String>): String {
            if (map.isEmpty()) return "{}"
            val sb = StringBuilder("{")
            map.entries.forEachIndexed { idx, (k, v) ->
                if (idx > 0) sb.append(',')
                sb.append('"').append(escapeJson(k)).append("\":\"").append(escapeJson(v)).append('"')
            }
            return sb.append('}').toString()
        }

        internal fun escapeJson(s: String): String = buildString(s.length + 4) {
            for (c in s) {
                when (c) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (c.code < 0x20) {
                        append(String.format(Locale.US, "\\u%04x", c.code))
                    } else {
                        append(c)
                    }
                }
            }
        }

        private fun normalizeTransformation(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return "AES/ECB/PKCS5Padding"
            val parts = trimmed.split('/')
            val algo = parts.getOrNull(0)?.uppercase(Locale.US) ?: "AES"
            val mode = parts.getOrNull(1)?.uppercase(Locale.US) ?: "ECB"
            val padRaw = parts.getOrNull(2).orEmpty().ifBlank { "PKCS5Padding" }
            val pad = when (padRaw.lowercase(Locale.US)) {
                "pkcs7", "pkcs7padding", "pkcs5", "pkcs5padding" -> "PKCS5Padding"
                "zeropadding", "nopadding", "none" -> "NoPadding"
                else -> padRaw
            }
            return "$algo/$mode/$pad"
        }

        private fun padKeyBytes(raw: ByteArray, algo: String): ByteArray {
            if (algo.equals("AES", ignoreCase = true)) {
                return when {
                    raw.size <= 16 -> raw.copyOf(16)
                    raw.size <= 24 -> raw.copyOf(24)
                    else -> raw.copyOf(32)
                }
            }
            return raw
        }
    }

    /**
     * Evaluates a JS snippet inside the sandbox and returns the result as a JVM object.
     */
    fun eval(
        script: String,
        result: Any? = null,
        baseUrl: String? = null,
        source: BookSourceRule? = null,
        ruleAnalyzer: RuleAnalyzer? = null,
        prePage: String? = null,
        book: JsBookBridge? = null,
        chapter: JsChapterBridge? = null,
        extraVars: Map<String, Any?> = emptyMap()
    ): Result<Any?> {
        val code = script.trim()
        if (code.isEmpty()) return Result.success(result)

        val cx = SANDBOX_CONTEXT_FACTORY.enterContext()
        cx.putThreadLocal(DEADLINE_KEY, System.currentTimeMillis() + timeoutMs)
        return try {
            val scope = cx.initStandardObjects()
            val javaBridge = JsJavaBridge(
                baseUrl = baseUrl,
                source = source,
                httpFetcher = httpFetcher,
                httpPoster = httpPoster,
                httpExecutor = httpExecutor,
                memoryStore = variableStore,
                analyzerProvider = { target, overrideBase ->
                    val effectiveBase = overrideBase ?: baseUrl
                    when {
                        target != null -> RuleAnalyzer(
                            content = target,
                            baseUrl = effectiveBase,
                            source = source,
                            jsBridge = this,
                            httpFetcher = httpFetcher,
                            prePage = prePage,
                            book = book,
                            chapter = chapter
                        )
                        ruleAnalyzer != null && overrideBase == null -> ruleAnalyzer
                        else -> RuleAnalyzer(
                            content = result,
                            baseUrl = effectiveBase,
                            source = source,
                            jsBridge = this,
                            httpFetcher = httpFetcher,
                            prePage = prePage,
                            book = book,
                            chapter = chapter
                        )
                    }
                },
                logger = logger
            )
            val cacheBridge = JsCacheBridge(memoryCache)
            val cookieBridge = JsCookieBridge(cookieJar)
            val sourceBridge = JsSourceBridge(source, variableStore)
            val bookBridge = book ?: JsBookBridge(
                origin = source?.bookSourceUrl.orEmpty(),
                originName = source?.bookSourceName.orEmpty()
            )
            val chapterBridge = chapter ?: JsChapterBridge()

            val wrappedResult = wrapForJs(result, cx, scope)
            ScriptableObject.putProperty(scope, "result", wrappedResult)
            ScriptableObject.putProperty(scope, "baseUrl", baseUrl.orEmpty())
            ScriptableObject.putProperty(scope, "host", source?.bookSourceUrl.orEmpty())
            if (!prePage.isNullOrBlank()) {
                ScriptableObject.putProperty(scope, "prePage", prePage)
            }
            ScriptableObject.putProperty(scope, "java", Context.javaToJS(javaBridge, scope))
            ScriptableObject.putProperty(scope, "source", Context.javaToJS(sourceBridge, scope))
            ScriptableObject.putProperty(scope, "cookie", Context.javaToJS(cookieBridge, scope))
            ScriptableObject.putProperty(scope, "cache", Context.javaToJS(cacheBridge, scope))
            ScriptableObject.putProperty(scope, "book", Context.javaToJS(bookBridge, scope))
            ScriptableObject.putProperty(scope, "chapter", Context.javaToJS(chapterBridge, scope))
            for ((k, v) in extraVars) {
                if (k.isNotBlank()) {
                    ScriptableObject.putProperty(scope, k, wrapForJs(v, cx, scope))
                }
            }

            // 预加载书源公共脚本库 jsLib（失败仅记录日志，不阻断主规则）
            val lib = source?.jsLib?.trim()
            if (!lib.isNullOrEmpty()) {
                runCatching {
                    cx.evaluateString(scope, lib, "<legado-jslib>", 1, null)
                }.onFailure { err ->
                    logger("jsLib error: ${err.message}")
                }
            }

            val raw = cx.evaluateString(scope, code, "<legado-js>", 1, null)
            Result.success(unwrapFromJs(raw))
        } catch (err: TimeoutError) {
            val msg = err.message ?: "JS execution timed out"
            lastError = msg
            logger(msg)
            Result.failure(IllegalStateException(msg, err))
        } catch (t: Throwable) {
            val msg = "JS evaluation failed: ${t.message}"
            lastError = msg
            logger(msg)
            Result.failure(RuntimeException(msg, t))
        } finally {
            cx.removeThreadLocal(DEADLINE_KEY)
            Context.exit()
        }
    }

    private fun wrapForJs(value: Any?, cx: Context, scope: Scriptable): Any? {
        return when (value) {
            null -> null
            is String, is Number, is Boolean -> value
            is List<*> -> {
                val arr = value.map { wrapForJs(it, cx, scope) }.toTypedArray()
                cx.newArray(scope, arr)
            }
            else -> Context.javaToJS(value, scope)
        }
    }

    private fun unwrapFromJs(value: Any?): Any? {
        return when (value) {
            null, is Undefined -> null
            is NativeJavaObject -> value.unwrap()
            is NativeArray -> value.map { unwrapFromJs(it) }
            else -> value
        }
    }

    /**
     * 对齐 Legado `StrResponse`：支持 `.body()` / `.url()` / `.code()` / `.headers()` / `.raw()` 与直接当字符串使用。
     */
    class JsStrResponse(
        val url: String = "",
        val code: Int = 200,
        private val bodyText: String = "",
        private val headerMap: Map<String, String> = emptyMap()
    ) {
        fun body(): String = bodyText
        fun url(): String = url
        fun code(): Int = code
        fun headers(): Map<String, String> = headerMap
        fun header(name: String): String =
            headerMap.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value.orEmpty()
        fun raw(): String = bodyText
        fun isSuccessful(): Boolean = code in 200..299
        override fun toString(): String = bodyText
    }

    /**
     * 对齐 Legado `book` 对象。
     */
    class JsBookBridge(
        @JvmField var name: String = "",
        @JvmField var author: String = "",
        @JvmField var bookUrl: String = "",
        @JvmField var tocUrl: String = "",
        @JvmField var coverUrl: String = "",
        @JvmField var intro: String = "",
        @JvmField var origin: String = "",
        @JvmField var originName: String = "",
        @JvmField var type: Int = 0,
        private val variables: ConcurrentHashMap<String, String> = ConcurrentHashMap()
    ) {
        private var customVar: String = ""

        fun getVariable(key: String): String = variables[key].orEmpty()
        fun putVariable(key: String, value: Any?): String {
            val s = value?.toString().orEmpty()
            variables[key] = s
            return s
        }
        fun getCustomVariable(): String = customVar
        fun putCustomVariable(value: Any?) {
            customVar = value?.toString().orEmpty()
        }
        fun setType(newType: Int) {
            type = newType
        }
    }

    /**
     * 对齐 Legado `chapter` 对象。
     */
    class JsChapterBridge(
        @JvmField var title: String = "",
        @JvmField var url: String = "",
        @JvmField var index: Int = 0,
        @JvmField var isVolume: Boolean = false,
        @JvmField var isVip: Boolean = false,
        @JvmField var isPay: Boolean = false
    ) {
        private val vars = ConcurrentHashMap<String, String>()
        fun getVariable(key: String): String = vars[key].orEmpty()
        fun putVariable(key: String, value: Any?): String {
            val s = value?.toString().orEmpty()
            vars[key] = s
            return s
        }
    }

    /**
     * 对齐 Legado `java.createSymmetricCrypto(transformation, key, iv)`。
     */
    class JsSymmetricCrypto(
        transformation: String,
        private val key: ByteArray,
        private val iv: ByteArray? = null
    ) {
        private val normalizedTrans = normalizeTransformation(transformation)
        private val algo = normalizedTrans.substringBefore('/')
        private val effectiveKey = padKeyBytes(key, algo)

        private fun buildCipher(opMode: Int): Cipher {
            val cipher = Cipher.getInstance(normalizedTrans)
            val keySpec = SecretKeySpec(effectiveKey, algo)
            val needsIv = !normalizedTrans.contains("/ECB/", ignoreCase = true) && iv != null && iv.isNotEmpty()
            if (needsIv) {
                cipher.init(opMode, keySpec, IvParameterSpec(iv))
            } else {
                cipher.init(opMode, keySpec)
            }
            return cipher
        }

        fun decrypt(data: Any?): ByteArray = runCatching {
            val bytes = when (data) {
                is ByteArray -> data
                is String -> {
                    val s = data.trim()
                    if (s.matches(Regex("^[0-9a-fA-F]+$")) && s.length % 2 == 0) {
                        hexToBytes(s)
                    } else {
                        decodeBase64Bytes(s)
                    }
                }
                else -> toByteArray(data)
            }
            buildCipher(Cipher.DECRYPT_MODE).doFinal(bytes)
        }.getOrDefault(ByteArray(0))

        fun decryptStr(data: Any?): String = String(decrypt(data), StandardCharsets.UTF_8)

        fun encrypt(data: Any?): ByteArray = runCatching {
            buildCipher(Cipher.ENCRYPT_MODE).doFinal(toByteArray(data))
        }.getOrDefault(ByteArray(0))

        fun encryptBase64(data: Any?): String = Base64.getEncoder().encodeToString(encrypt(data))

        fun encryptHex(data: Any?): String = bytesToHex(encrypt(data))
    }

    class JsJavaBridge(
        private var baseUrl: String?,
        private val source: BookSourceRule?,
        private val httpFetcher: ((String) -> String)?,
        private val httpPoster: ((url: String, body: String, headersJson: String?) -> String)? = null,
        private val httpExecutor: ((url: String, method: String, body: String?, headers: Map<String, String>?) -> JsStrResponse)? = null,
        private val memoryStore: ConcurrentHashMap<String, String>,
        private val analyzerProvider: (Any?, String?) -> RuleAnalyzer,
        private val logger: (String) -> Unit
    ) {
        private var currentContent: Any? = null

        private fun execHttp(url: String, method: String, body: String?, headers: Map<String, String>?): JsStrResponse {
            val resolved = RuleAnalyzer.resolveUrl(url, baseUrl)
            if (resolved.isBlank()) return JsStrResponse(url = "", code = 0, bodyText = "")
            httpExecutor?.let { exec ->
                return runCatching { exec(resolved, method, body, headers) }
                    .getOrElse {
                        logger("HTTP $method failed: ${it.message}")
                        JsStrResponse(url = resolved, code = 0, bodyText = "")
                    }
            }
            return if (method.equals("POST", ignoreCase = true)) {
                val hdrJson = headers?.takeIf { it.isNotEmpty() }?.let(::mapToJson)
                val text = runCatching { httpPoster?.invoke(resolved, body.orEmpty(), hdrJson).orEmpty() }.getOrDefault("")
                JsStrResponse(url = resolved, code = if (text.isNotEmpty()) 200 else 0, bodyText = text)
            } else {
                val text = runCatching { httpFetcher?.invoke(resolved).orEmpty() }.getOrDefault("")
                JsStrResponse(url = resolved, code = if (text.isNotEmpty()) 200 else 0, bodyText = text)
            }
        }

        fun ajax(url: Any?): String {
            val raw = url?.toString().orEmpty()
            if (raw.isBlank()) return ""
            return execHttp(raw, "GET", null, null).body()
        }

        fun aJax(url: Any?): String = ajax(url)

        fun ajaxAll(urls: Any?): List<JsStrResponse> {
            val list = when (urls) {
                is List<*> -> urls.mapNotNull { it?.toString() }
                is NativeArray -> urls.mapNotNull { it?.toString() }
                is Array<*> -> urls.mapNotNull { it?.toString() }
                else -> return emptyList()
            }
            return list.map { execHttp(it, "GET", null, null) }
        }

        fun connect(url: String): JsStrResponse = execHttp(url, "GET", null, null)

        fun connect(url: String, headers: Any?): JsStrResponse =
            execHttp(url, "GET", null, toHeaderMap(headers))

        /** 1 参数：读共享变量池（Legado 经典语义） */
        fun get(key: String): String = memoryStore[key].orEmpty()

        /** 2 参数：发起 HTTP GET 请求并返回 `StrResponse`（如八叉书库等源使用 `java.get(url, headers)`） */
        fun get(url: String, headers: Any?): JsStrResponse =
            execHttp(url, "GET", null, toHeaderMap(headers))

        fun head(url: String): JsStrResponse = execHttp(url, "HEAD", null, null)

        fun head(url: String, headers: Any?): JsStrResponse =
            execHttp(url, "HEAD", null, toHeaderMap(headers))

        fun post(url: String, body: Any?): JsStrResponse =
            execHttp(url, "POST", body?.toString().orEmpty(), null)

        fun post(url: String, body: Any?, headers: Any?): JsStrResponse =
            execHttp(url, "POST", body?.toString().orEmpty(), toHeaderMap(headers))

        /** 兼容异次元 `java.fetch(url, { method, headers, body })` */
        @JvmOverloads
        fun fetch(url: String, options: Any? = null): String {
            val opts = options as? NativeObject
            val method = opts?.get("method")?.toString()?.uppercase(Locale.US)?.takeIf { it.isNotBlank() } ?: "GET"
            val body = opts?.get("body")?.let { unwrapStatic(it)?.toString() }
            val headers = opts?.get("headers")?.let { toHeaderMap(it) }
            return execHttp(url, method, body, headers).body()
        }

        fun put(key: String, value: Any?): String {
            val str = value?.toString().orEmpty()
            memoryStore[key] = str
            return str
        }

        fun setContent(content: Any?): JsJavaBridge {
            currentContent = content
            return this
        }

        fun setContent(content: Any?, baseUrl: String?): JsJavaBridge {
            currentContent = content
            if (!baseUrl.isNullOrBlank()) this.baseUrl = baseUrl
            return this
        }

        fun encodeURI(str: String?): String = encodeURI(str, "UTF-8")

        fun encodeURI(str: String?, enc: String?): String {
            if (str.isNullOrEmpty()) return ""
            val charset = enc?.takeIf { it.isNotBlank() } ?: "UTF-8"
            return runCatching { URLEncoder.encode(str, charset) }.getOrDefault(str)
        }

        fun decodeURI(str: String?): String = decodeURI(str, "UTF-8")

        fun decodeURI(str: String?, enc: String?): String {
            if (str.isNullOrEmpty()) return ""
            val charset = enc?.takeIf { it.isNotBlank() } ?: "UTF-8"
            return runCatching { URLDecoder.decode(str, charset) }.getOrDefault(str)
        }

        fun t2s(str: String?): String {
            if (str.isNullOrEmpty()) return ""
            return runCatching { ChineseUtils.t2s(str) }.getOrDefault(str)
        }

        fun s2t(str: String?): String {
            if (str.isNullOrEmpty()) return ""
            return runCatching { ChineseUtils.s2t(str) }.getOrDefault(str)
        }

        fun base64Decode(str: String?): String =
            String(decodeBase64Bytes(str), StandardCharsets.UTF_8)

        fun base64DecodeToByteArray(str: String?): ByteArray = decodeBase64Bytes(str)

        fun base64Encode(str: String?): String {
            if (str.isNullOrEmpty()) return ""
            return Base64.getEncoder().encodeToString(str.toByteArray(StandardCharsets.UTF_8))
        }

        fun base64Encode(bytes: ByteArray?): String {
            if (bytes == null || bytes.isEmpty()) return ""
            return Base64.getEncoder().encodeToString(bytes)
        }

        fun md5Encode(str: String?): String = digestHex(str, "MD5")

        fun md5Encode16(str: String?): String {
            val full = md5Encode(str)
            return if (full.length >= 24) full.substring(8, 24) else full
        }

        fun digestHex(str: String?, algorithm: String): String {
            if (str == null) return ""
            return runCatching {
                val digest = MessageDigest.getInstance(algorithm)
                    .digest(str.toByteArray(StandardCharsets.UTF_8))
                bytesToHex(digest)
            }.getOrDefault("")
        }

        fun hexDecodeToString(hex: String?): String =
            String(hexToBytes(hex), StandardCharsets.UTF_8)

        fun hexDecodeToByteArray(hex: String?): ByteArray = hexToBytes(hex)

        fun hexEncodeToString(str: String?): String {
            if (str.isNullOrEmpty()) return ""
            return bytesToHex(str.toByteArray(StandardCharsets.UTF_8))
        }

        @JvmOverloads
        fun createSymmetricCrypto(transformation: String, key: Any?, iv: Any? = null): JsSymmetricCrypto {
            return JsSymmetricCrypto(
                transformation = transformation,
                key = toByteArray(key),
                iv = iv?.let(::toByteArray)
            )
        }

        @JvmOverloads
        fun aesDecodeToString(data: Any?, key: Any?, transformation: String = "AES/ECB/PKCS5Padding", iv: Any? = null): String =
            createSymmetricCrypto(transformation, key, iv).decryptStr(data)

        @JvmOverloads
        fun aesBase64DecodeToString(data: String?, key: Any?, transformation: String = "AES/ECB/PKCS5Padding", iv: Any? = null): String =
            createSymmetricCrypto(transformation, key, iv).decryptStr(decodeBase64Bytes(data))

        @JvmOverloads
        fun aesEncodeToString(data: Any?, key: Any?, transformation: String = "AES/ECB/PKCS5Padding", iv: Any? = null): String =
            createSymmetricCrypto(transformation, key, iv).encryptHex(data)

        @JvmOverloads
        fun aesBase64EncodeToString(data: Any?, key: Any?, transformation: String = "AES/ECB/PKCS5Padding", iv: Any? = null): String =
            createSymmetricCrypto(transformation, key, iv).encryptBase64(data)

        fun timeFormat(timeMs: Long): String = timeFormat(timeMs, "yyyy-MM-dd HH:mm:ss")

        fun timeFormat(timeMs: Long, pattern: String): String = runCatching {
            SimpleDateFormat(pattern, Locale.US).format(Date(timeMs))
        }.getOrDefault("")

        fun randomUUID(): String = UUID.randomUUID().toString()

        fun getString(rule: String?): String =
            analyzerProvider(currentContent, null).getString(rule)

        fun getString(rule: String?, isUrl: Boolean): String =
            analyzerProvider(currentContent, null).getString(rule, isUrl = isUrl)

        fun getString(rule: String?, content: Any?): String =
            analyzerProvider(content, null).getString(rule)

        fun getElement(rule: String?): Any? =
            analyzerProvider(currentContent, null).getElements(rule).firstOrNull()

        fun getElement(rule: String?, content: Any?): Any? =
            analyzerProvider(content, null).getElements(rule).firstOrNull()

        fun getElements(rule: String?): List<Any> =
            analyzerProvider(currentContent, null).getElements(rule)

        fun getElements(rule: String?, content: Any?): List<Any> =
            analyzerProvider(content, null).getElements(rule)

        fun getStringList(rule: String?): List<String> =
            analyzerProvider(currentContent, null).getStringList(rule)

        fun getStringList(rule: String?, isUrl: Boolean): List<String> =
            analyzerProvider(currentContent, null).getStringList(rule, isUrl = isUrl)

        @JvmOverloads
        fun toURL(url: String?, base: String? = baseUrl): String =
            RuleAnalyzer.resolveUrl(url, base ?: baseUrl)

        fun initUrl(url: String?): String = RuleAnalyzer.resolveUrl(url, baseUrl)

        fun log(msg: Any?): Any? {
            logger(msg?.toString().orEmpty())
            return msg
        }

        fun logType(any: Any?): Any? {
            logger("type=${any?.javaClass?.simpleName ?: "null"}")
            return any
        }

        fun toast(msg: Any?) {
            logger("toast: ${msg?.toString().orEmpty()}")
        }

        fun longToast(msg: Any?) {
            logger("longToast: ${msg?.toString().orEmpty()}")
        }

        fun webView(html: String?, url: String?, js: String?): String {
            logger("需要 WebView（纯引擎不支持）: ${url.orEmpty()}")
            return ""
        }

        fun startBrowser(url: String?, title: String?): String {
            logger("需要浏览器验证: ${url.orEmpty()}")
            return ""
        }

        fun startBrowserAwait(url: String?, title: String?): JsStrResponse {
            logger("需要浏览器验证: ${url.orEmpty()}")
            return JsStrResponse(url = url.orEmpty(), code = 0, bodyText = "")
        }

        fun getSource(): BookSourceRule? = source
    }

    class JsCacheBridge(private val store: ConcurrentHashMap<String, String>) {
        fun get(key: String): String? = store[key]
        fun getInt(key: String): Int = store[key]?.toIntOrNull() ?: 0
        fun getLong(key: String): Long = store[key]?.toLongOrNull() ?: 0L
        fun put(key: String, value: Any?) {
            store[key] = value?.toString().orEmpty()
        }
        fun delete(key: String) {
            store.remove(key)
        }
        fun deleteMemory(key: String) {
            store.remove(key)
        }
    }

    class JsCookieBridge(private val cookieJar: SourceCookieJar? = null) {
        private val fallbackCookies = ConcurrentHashMap<String, String>()

        fun getCookie(tag: String): String =
            cookieJar?.getCookieHeader(tag)?.takeIf { it.isNotEmpty() } ?: fallbackCookies[tag].orEmpty()

        fun getCookie(tag: String, key: String): String {
            cookieJar?.getCookieValue(tag, key)?.takeIf { it.isNotEmpty() }?.let { return it }
            val raw = fallbackCookies[tag] ?: return ""
            return raw.split(';')
                .map { it.trim() }
                .firstOrNull { it.startsWith("$key=") }
                ?.substringAfter('=')
                .orEmpty()
        }

        fun setCookie(tag: String, cookie: String) {
            if (cookieJar != null) {
                cookieJar.setCookieString(tag, cookie)
            } else {
                fallbackCookies[tag] = cookie
            }
        }

        fun replaceCookie(tag: String, cookie: String) {
            removeCookie(tag)
            setCookie(tag, cookie)
        }

        fun removeCookie(tag: String) {
            cookieJar?.removeCookie(tag)
            fallbackCookies.remove(tag)
        }

        fun getKey(tag: String, key: String): String = getCookie(tag, key)
    }

    class JsSourceBridge(
        private val source: BookSourceRule?,
        private val store: ConcurrentHashMap<String, String>
    ) {
        @JvmField val bookSourceUrl: String = source?.bookSourceUrl.orEmpty()
        @JvmField val bookSourceName: String = source?.bookSourceName.orEmpty()
        @JvmField val bookSourceGroup: String = source?.bookSourceGroup.orEmpty()
        @JvmField val bookSourceComment: String = source?.bookSourceComment.orEmpty()
        @JvmField val key: String = source?.bookSourceUrl.orEmpty()
        @JvmField val loginUrl: String = source?.loginUrl.orEmpty()
        @JvmField val header: String = source?.header.orEmpty()

        fun getKey(): String = bookSourceUrl
        fun getName(): String = bookSourceName
        fun getVariable(): String = store["__source_var__"].orEmpty()
        fun setVariable(value: Any?) {
            store["__source_var__"] = value?.toString().orEmpty()
        }
        fun getLoginHeader(): String = source?.loginHeader.orEmpty()
        fun getLoginHeaderMap(): Map<String, String> = toHeaderMap(source?.loginHeader)
        fun getLoginInfo(): String = store["__login_info__"].orEmpty()
        fun getLoginInfoMap(): Map<String, String> = toHeaderMap(store["__login_info__"])
        fun get(key: String): String = store[key].orEmpty()
        fun put(key: String, value: Any?): String {
            val str = value?.toString().orEmpty()
            store[key] = str
            return str
        }
    }
}
