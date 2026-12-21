package com.luminaread.app.core.tts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

data class EdgeSentenceTiming(
    val offsetMs: Long,
    val durationMs: Long,
    val text: String
)

data class EdgeSynthesisResult(
    val file: File,
    val boundaries: List<EdgeSentenceTiming> = emptyList()
)

/**
 * Pure-Kotlin OkHttp WebSocket client for Microsoft Edge Neural TTS (v2 `Sec-MS-GEC` protocol).
 * Upgrades:
 * - Dedicated WebSocket client overriding global `callTimeout(14s)` with `callTimeout(0)`
 * - Persistent WebSocket connection reuse across consecutive requests (cuts handshake latency & 403 risk)
 * - 96kbps high-definition MP3 output (`audio-24khz-96kbitrate-mono-mp3`) with 48kbps toggle
 * - `SentenceBoundary` metadata parsing for millisecond-accurate highlighting inside multi-sentence chunks
 */
class EdgeNeuralTtsClient(
    baseOkHttpClient: OkHttpClient,
    private val requestTimeoutMs: Long = DEFAULT_TIMEOUT_MS
) {
    private val wsClient: OkHttpClient = baseOkHttpClient.newBuilder()
        .callTimeout(0, TimeUnit.SECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val requestMutex = Mutex()

    @Volatile
    private var clockSkewSeconds: Long = 0L

    @Volatile
    private var activeSocket: ReusableEdgeSocket? = null

    suspend fun synthesizeToFile(
        text: String,
        voice: String,
        rate: Float,
        pitch: Float,
        outputFile: File,
        highQuality: Boolean = true
    ): Result<File> = synthesizeWithTimings(
        text = text,
        voice = voice,
        rate = rate,
        pitch = pitch,
        outputFile = outputFile,
        highQuality = highQuality,
        enableSentenceBoundary = false
    ).map { it.file }

    suspend fun synthesizeWithTimings(
        text: String,
        voice: String,
        rate: Float,
        pitch: Float,
        outputFile: File,
        highQuality: Boolean = true,
        enableSentenceBoundary: Boolean = true
    ): Result<EdgeSynthesisResult> = withContext(Dispatchers.IO) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("待朗读文本为空"))
        }

        val format = if (highQuality) FORMAT_MP3_96K else FORMAT_MP3_48K

        requestMutex.withLock {
            var lastError: Throwable? = null
            repeat(2) { attempt ->
                try {
                    val outcome = withTimeout(requestTimeoutMs) {
                        val sock = ensureReusableSocket(format, enableSentenceBoundary)
                        sock.sendSsmlAndCollect(
                            ssml = buildSsml(cleanText, voice, rate, pitch),
                            timestamp = formatJsUtcDate()
                        )
                    }
                    if (outcome.audioBytes.isEmpty()) {
                        throw IllegalStateException("Edge TTS 返回音频为空")
                    }
                    outputFile.parentFile?.mkdirs()
                    val tmp = File(outputFile.parentFile, "${outputFile.name}.tmp")
                    tmp.writeBytes(outcome.audioBytes)
                    if (outputFile.exists()) outputFile.delete()
                    if (!tmp.renameTo(outputFile)) {
                        tmp.copyTo(outputFile, overwrite = true)
                        tmp.delete()
                    }
                    return@withContext Result.success(
                        EdgeSynthesisResult(
                            file = outputFile,
                            boundaries = outcome.boundaries
                        )
                    )
                } catch (t: Throwable) {
                    lastError = t
                    discardActiveSocket()
                    if (attempt == 0) {
                        delay(200L)
                    }
                }
            }
            Result.failure(lastError ?: IllegalStateException("Edge TTS 合成失败"))
        }
    }

    fun closePersistentConnection() {
        discardActiveSocket()
    }

    /**
     * Pre-warms the reusable WebSocket handshake with `sentenceBoundaryEnabled = true`
     * so clicking Play starts synthesizing immediately without cold TLS/WS latency.
     */
    suspend fun prewarmConnection(highQuality: Boolean = true): Unit = withContext(Dispatchers.IO) {
        val format = if (highQuality) FORMAT_MP3_96K else FORMAT_MP3_48K
        requestMutex.withLock {
            runCatching {
                withTimeout(8_000L) {
                    ensureReusableSocket(format, enableSentenceBoundary = true)
                }
            }
        }
    }

    private fun discardActiveSocket() {
        val sock = activeSocket
        activeSocket = null
        sock?.close()
    }

    private suspend fun ensureReusableSocket(
        outputFormat: String,
        enableSentenceBoundary: Boolean
    ): ReusableEdgeSocket {
        val existing = activeSocket
        val now = System.currentTimeMillis()
        if (
            existing != null &&
            existing.isUsable(outputFormat, enableSentenceBoundary, now)
        ) {
            return existing
        }
        discardActiveSocket()
        val fresh = openSocket(outputFormat, enableSentenceBoundary)
        activeSocket = fresh
        return fresh
    }

    private suspend fun openSocket(
        outputFormat: String,
        enableSentenceBoundary: Boolean
    ): ReusableEdgeSocket = suspendCancellableCoroutine { cont ->
        val connId = newConnectId()
        val nowSeconds = System.currentTimeMillis() / 1000L + clockSkewSeconds
        val gec = generateSecMsGecV2(nowSeconds)
        val url = "$WSS_URL&ConnectionId=$connId&Sec-MS-GEC=$gec&Sec-MS-GEC-Version=$SEC_MS_GEC_VERSION"

        val request = Request.Builder()
            .url(url)
            .header("Pragma", "no-cache")
            .header("Cache-Control", "no-cache")
            .header("Origin", EDGE_ORIGIN)
            .header("Sec-WebSocket-Version", "13")
            .header("User-Agent", EDGE_USER_AGENT)
            .header("Accept-Language", "zh-CN,zh;q=0.9,en-US;q=0.8,en;q=0.7")
            .header("Cookie", "muid=${generateMuid()};")
            .build()

        val opened = AtomicBoolean(false)
        lateinit var wrapper: ReusableEdgeSocket

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val timestamp = formatJsUtcDate()
                val sbFlag = if (enableSentenceBoundary) "true" else "false"
                val speechConfig = buildString {
                    append("X-Timestamp:").append(timestamp).append("\r\n")
                    append("Content-Type:application/json; charset=utf-8\r\n")
                    append("Path:speech.config\r\n\r\n")
                    append(
                        """{"context":{"synthesis":{"audio":{"metadataoptions":{"sentenceBoundaryEnabled":"$sbFlag","wordBoundaryEnabled":"false"},"outputFormat":"$outputFormat"}}}}"""
                    )
                    append("\r\n")
                }
                webSocket.send(speechConfig)
                wrapper.markReady(webSocket)
                if (opened.compareAndSet(false, true) && cont.isActive) {
                    cont.resume(wrapper)
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                wrapper.onTextFrame(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                wrapper.onBinaryFrame(bytes.toByteArray())
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, reason)
                wrapper.onClosed(IllegalStateException("Edge TTS 连接关闭（$code $reason）"))
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                wrapper.onClosed(IllegalStateException("Edge TTS 连接已断开（$code）"))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                response?.header("Date")?.let { serverDate ->
                    runCatching {
                        val serverSec = ZonedDateTime.parse(serverDate, DateTimeFormatter.RFC_1123_DATE_TIME)
                            .toEpochSecond()
                        val localSec = System.currentTimeMillis() / 1000L
                        clockSkewSeconds = serverSec - localSec
                    }
                }
                val detail = response?.let { " (HTTP ${it.code})" }.orEmpty()
                val err = IllegalStateException("Edge TTS 连接失败$detail：${t.message}", t)
                wrapper.onClosed(err)
                if (opened.compareAndSet(false, true) && cont.isActive) {
                    cont.resumeWithException(err)
                }
            }
        }

        wrapper = ReusableEdgeSocket(
            outputFormat = outputFormat,
            sentenceBoundaryEnabled = enableSentenceBoundary
        )
        val ws = wsClient.newWebSocket(request, listener)
        wrapper.attachPendingSocket(ws)

        cont.invokeOnCancellation {
            wrapper.close()
        }
    }

    private data class TurnOutcome(
        val audioBytes: ByteArray,
        val boundaries: List<EdgeSentenceTiming>
    )

    private class PendingTurn(
        val requestId: String,
        val onSuccess: (TurnOutcome) -> Unit,
        val onError: (Throwable) -> Unit
    ) {
        val audioStream = ByteArrayOutputStream(24_576)
        val boundaries = mutableListOf<EdgeSentenceTiming>()
        val done = AtomicBoolean(false)
    }

    private class ReusableEdgeSocket(
        private val outputFormat: String,
        private val sentenceBoundaryEnabled: Boolean
    ) {
        private val lock = Any()

        @Volatile
        private var webSocket: WebSocket? = null

        @Volatile
        private var alive: Boolean = false

        @Volatile
        private var lastUsedAtMs: Long = System.currentTimeMillis()

        @Volatile
        private var currentTurn: PendingTurn? = null

        fun attachPendingSocket(ws: WebSocket) {
            synchronized(lock) {
                webSocket = ws
            }
        }

        fun markReady(ws: WebSocket) {
            synchronized(lock) {
                webSocket = ws
                alive = true
                lastUsedAtMs = System.currentTimeMillis()
            }
        }

        fun isUsable(format: String, boundaryEnabled: Boolean, nowMs: Long): Boolean {
            return alive &&
                webSocket != null &&
                outputFormat == format &&
                sentenceBoundaryEnabled == boundaryEnabled &&
                (nowMs - lastUsedAtMs) < WS_IDLE_REUSE_MS
        }

        suspend fun sendSsmlAndCollect(ssml: String, timestamp: String): TurnOutcome =
            suspendCancellableCoroutine { cont ->
                val ws = synchronized(lock) {
                    if (!alive) null else webSocket
                }
                if (ws == null) {
                    cont.resumeWithException(IllegalStateException("WebSocket 不可用"))
                    return@suspendCancellableCoroutine
                }

                val reqId = newConnectId()
                val turn = PendingTurn(
                    requestId = reqId,
                    onSuccess = { outcome ->
                        lastUsedAtMs = System.currentTimeMillis()
                        if (cont.isActive) cont.resume(outcome)
                    },
                    onError = { err ->
                        if (cont.isActive) cont.resumeWithException(err)
                    }
                )
                currentTurn = turn

                val ssmlFrame = buildString {
                    append("X-RequestId:").append(reqId).append("\r\n")
                    append("Content-Type:application/ssml+xml\r\n")
                    append("X-Timestamp:").append(timestamp).append("Z\r\n")
                    append("Path:ssml\r\n\r\n")
                    append(ssml)
                }
                val sent = runCatching { ws.send(ssmlFrame) }.getOrDefault(false)
                if (!sent) {
                    currentTurn = null
                    alive = false
                    if (turn.done.compareAndSet(false, true) && cont.isActive) {
                        cont.resumeWithException(IllegalStateException("Edge TTS 发送请求失败"))
                    }
                    return@suspendCancellableCoroutine
                }

                cont.invokeOnCancellation {
                    if (currentTurn === turn) {
                        currentTurn = null
                    }
                    close()
                }
            }

        fun onTextFrame(text: String) {
            val turn = currentTurn ?: return
            if (text.contains("Path:audio.metadata")) {
                val parsed = parseSentenceBoundaries(text)
                if (parsed.isNotEmpty()) {
                    synchronized(turn.boundaries) {
                        turn.boundaries.addAll(parsed)
                    }
                }
            } else if (text.contains("Path:turn.end")) {
                if (currentTurn === turn) {
                    currentTurn = null
                }
                if (turn.done.compareAndSet(false, true)) {
                    val bytes = synchronized(turn.audioStream) { turn.audioStream.toByteArray() }
                    val metas = synchronized(turn.boundaries) { turn.boundaries.toList() }
                    turn.onSuccess(TurnOutcome(bytes, metas))
                }
            }
        }

        fun onBinaryFrame(raw: ByteArray) {
            val turn = currentTurn ?: return
            if (raw.size < 2) return
            val headerLen = ((raw[0].toInt() and 0xFF) shl 8) or (raw[1].toInt() and 0xFF)
            val audioStart = 2 + headerLen
            if (audioStart > raw.size) return
            val headerText = String(raw, 2, headerLen, StandardCharsets.UTF_8)
            if (headerText.contains("Path:audio") && audioStart < raw.size) {
                synchronized(turn.audioStream) {
                    turn.audioStream.write(raw, audioStart, raw.size - audioStart)
                }
            }
        }

        fun onClosed(error: Throwable) {
            alive = false
            val turn = currentTurn
            currentTurn = null
            if (turn != null && turn.done.compareAndSet(false, true)) {
                val bytes = synchronized(turn.audioStream) { turn.audioStream.toByteArray() }
                if (bytes.isNotEmpty()) {
                    val metas = synchronized(turn.boundaries) { turn.boundaries.toList() }
                    turn.onSuccess(TurnOutcome(bytes, metas))
                } else {
                    turn.onError(error)
                }
            }
        }

        fun close() {
            alive = false
            val ws = synchronized(lock) {
                val existing = webSocket
                webSocket = null
                existing
            }
            val turn = currentTurn
            currentTurn = null
            if (turn != null && turn.done.compareAndSet(false, true)) {
                turn.onError(IllegalStateException("Edge TTS 连接已重置"))
            }
            runCatching { ws?.close(1000, "idle") }
            runCatching { ws?.cancel() }
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 18_000L
        const val FORMAT_MP3_96K = "audio-24khz-96kbitrate-mono-mp3"
        const val FORMAT_MP3_48K = "audio-24khz-48kbitrate-mono-mp3"
        private const val WS_IDLE_REUSE_MS = 45_000L

        const val TRUSTED_CLIENT_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
        private const val CHROMIUM_FULL_VERSION = "143.0.3650.75"
        private const val CHROMIUM_MAJOR = "143"
        const val SEC_MS_GEC_VERSION = "2-$CHROMIUM_FULL_VERSION"
        private const val WSS_URL =
            "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1?TrustedClientToken=$TRUSTED_CLIENT_TOKEN"
        private const val EDGE_ORIGIN = "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold"
        private const val EDGE_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$CHROMIUM_MAJOR.0.0.0 Safari/537.36 Edg/$CHROMIUM_MAJOR.0.0.0"

        private const val WIN_EPOCH_SECONDS = 11_644_473_600L
        private val RANDOM = SecureRandom()
        private val HEX_UPPER = "0123456789ABCDEF".toCharArray()
        private val jsonParser = Json { ignoreUnknownKeys = true; isLenient = true }

        /**
         * Parses Microsoft `Path:audio.metadata` text frame into millisecond-precision
         * [EdgeSentenceTiming] records (`Offset` and `Duration` are reported in 100ns ticks).
         */
        internal fun parseSentenceBoundaries(frameText: String): List<EdgeSentenceTiming> {
            val sep = frameText.indexOf("\r\n\r\n")
            val payload = if (sep >= 0) frameText.substring(sep + 4).trim() else frameText.trim()
            if (!payload.startsWith("{")) return emptyList()
            val root = runCatching { jsonParser.parseToJsonElement(payload) as? JsonObject }.getOrNull()
                ?: return emptyList()
            val metadataArr = root["Metadata"] as? JsonArray ?: return emptyList()
            return metadataArr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val type = (obj["Type"] as? JsonPrimitive)?.content ?: return@mapNotNull null
                if (type != "SentenceBoundary") return@mapNotNull null
                val data = obj["Data"] as? JsonObject ?: return@mapNotNull null
                val offsetTicks = (data["Offset"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
                val durationTicks = (data["Duration"] as? JsonPrimitive)?.longOrNull ?: 0L
                val textObj = data["text"] as? JsonObject
                val text = (textObj?.get("Text") as? JsonPrimitive)?.content.orEmpty()
                EdgeSentenceTiming(
                    offsetMs = (offsetTicks / 10_000L).coerceAtLeast(0L),
                    durationMs = (durationTicks / 10_000L).coerceAtLeast(0L),
                    text = text
                )
            }
        }

        fun escapeXml(text: String): String = buildString(text.length + 16) {
            for (ch in text) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&apos;")
                    else -> {
                        val code = ch.code
                        if (code in 0x00..0x08 || code == 0x0B || code == 0x0C || code in 0x0E..0x1F) {
                            append(' ')
                        } else {
                            append(ch)
                        }
                    }
                }
            }
        }

        fun formatRate(rate: Float): String {
            val pct = ((rate.coerceIn(0.5f, 2.0f) - 1.0f) * 100f).roundToInt()
            return if (pct >= 0) "+$pct%" else "$pct%"
        }

        fun formatPitch(pitch: Float): String {
            val hz = ((pitch.coerceIn(0.5f, 1.8f) - 1.0f) * 50f).roundToInt()
            return if (hz >= 0) "+${hz}Hz" else "${hz}Hz"
        }

        fun buildSsml(
            text: String,
            voice: String,
            rate: Float = 1.0f,
            pitch: Float = 1.0f
        ): String {
            val safeVoice = escapeXml(voice.ifBlank { "zh-CN-YunxiNeural" })
            val escaped = escapeXml(text)
            val rateStr = formatRate(rate)
            val pitchStr = formatPitch(pitch)
            return "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='zh-CN'>" +
                "<voice name='$safeVoice'>" +
                "<prosody pitch='$pitchStr' rate='$rateStr' volume='+0%'>$escaped</prosody>" +
                "</voice></speak>"
        }

        /**
         * Generates v2 `Sec-MS-GEC` token (`<16-HEX CS64>-<64-HEX custom SHA-256>`),
         * exact port of edge-tts 7.4.2 `DRM.generate_sec_ms_gec_v2`.
         */
        fun generateSecMsGecV2(unixSeconds: Long): String {
            var ticks = unixSeconds + WIN_EPOCH_SECONDS
            ticks -= ticks % 300L
            val winTicks = ticks * 10_000_000L
            val data = "$winTicks$TRUSTED_CLIENT_TOKEN".toByteArray(StandardCharsets.US_ASCII)
            val digest = tokenSha256Digest(data)
            val (cs0, cs1) = cs64Digest(data, digest)
            val csBytes = ByteBuffer.allocate(8)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(cs0)
                .putInt(cs1)
                .array()
            return "${bytesToUpperHex(csBytes)}-${bytesToUpperHex(digest)}"
        }

        private val SHA256_INITIAL = intArrayOf(
            0x6A09E667, 0xBB67AE85.toInt(), 0x3C6EF372, 0xA54FF53A.toInt(),
            0x510E527F, 0x9B05688C.toInt(), 0x1F83D9AB, 0x5BE0CD19
        )
        private val SHA256_STATE = intArrayOf(
            0xFD9FBEA2.toInt(), 0x91243CE7.toInt(), 0xBE499094.toInt(), 0xCD2E1E0A.toInt(),
            0x6C006F49, 0x04BD35AB, 0xFEB0A7E4.toInt(), 0x03EFFBD2
        )
        private val SHA256_SCHEDULE = intArrayOf(
            0xEB24BF9E.toInt(), 0x1558691F, 0xA0C09EE2.toInt(), 0x0CFA32BA,
            0xA622EE8C.toInt(), 0xD1DD9491.toInt(), 0xC0DD25A0.toInt(), 0xF9E70AB6.toInt(),
            0xF0C31573.toInt(), 0x7058CE4E, 0x7188E606, 0x00E5AB33,
            0xD258B060.toInt(), 0x72766564
        )
        private val SHA256_ROUND_CONSTANTS = intArrayOf(
            0x428A2F98, 0x71374491, 0xB5C0FBCF.toInt(), 0xE9B5DBA5.toInt(),
            0x3956C25B, 0x59F111F1, 0x923F82A4.toInt(), 0xAB1C5ED5.toInt(),
            0xD807AA98.toInt(), 0x12835B01, 0x243185BE, 0x550C7DC3,
            0x72BE5D74, 0x80DEB1FE.toInt(), 0x9BDC06A7.toInt(), 0xC19BF174.toInt(),
            0xE49B69C1.toInt(), 0xEFBE4786.toInt(), 0x0FC19DC6, 0x240CA1CC,
            0x2DE92C6F, 0x4A7484AA, 0x5CB0A9DC, 0x76F988DA,
            0x983E5152.toInt(), 0xA831C66D.toInt(), 0xB00327C8.toInt(), 0xBF597FC7.toInt(),
            0xC6E00BF3.toInt(), 0xD5A79147.toInt(), 0x06CA6351, 0x14292967,
            0x27B70A85, 0x2E1B2138, 0x4D2C6DFC, 0x53380D13,
            0x650A7354, 0x766A0ABB, 0x81C2C92E.toInt(), 0x92722C85.toInt(),
            0xA2BFE8A1.toInt(), 0xA81A664B.toInt(), 0xC24B8B70.toInt(), 0xC76C51A3.toInt(),
            0xD192E819.toInt(), 0xD6990624.toInt(), 0xF40E3585.toInt(), 0x106AA070,
            0x19A4C116, 0x1E376C08, 0x2748774C, 0x34B0BCB5,
            0x391C0CB3, 0x4ED8AA4A, 0x5B9CCA4F, 0x682E6FF3,
            0x748F82EE, 0x78A5636F, 0x84C87814.toInt(), 0x8CC70208.toInt(),
            0x90BEFFFA.toInt(), 0xA4506CEB.toInt(), 0xBEF9A3F7.toInt(), 0xC67178F2.toInt()
        )
        private const val SHA256_ADJUSTMENT = 0xC9DC06A7.toInt()
        private val SHA256_BLOCK_CONSTANTS = SHA256_ROUND_CONSTANTS.copyOf().also {
            it[14] = SHA256_ADJUSTMENT
        }
        private const val SHA256_SIGMA0_ADJUSTMENT = 0x059C0B80
        private const val SHA256_SIGMA1_ADJUSTMENT = 0x000B92C0

        private val CS64_COEFF_A = intArrayOf(
            0xE82E91B1.toInt(), 0x44DE24C6, 0x3BEB65BC, 0xC89C5933.toInt(),
            0x8D1EC211.toInt(), 0x314EF5D5, 0xE92491B1.toInt(), 0xF0A5B9D5.toInt(),
            0x06064CF3, 0xDA79FA60.toInt(), 0xBED20560.toInt(), 0x89F9C9F8.toInt(),
            0x35FA38C6, 0xCB49E3C6.toInt()
        )
        private val CS64_COEFF_B = intArrayOf(
            0xB32700D0.toInt(), 0x88DFF51D.toInt(), 0x29514038, 0xB328CBDF.toInt(),
            0xD405B4D5.toInt(), 0x26E55F3C, 0x607801C6, 0x82B2C1FB.toInt(),
            0xFA51A3DA.toInt(), 0x207CC464, 0x3C3C74F3, 0xD2D14B61.toInt(),
            0xBB04A2C1.toInt(), 0xC5626167.toInt()
        )
        private const val CS64_FACTOR = 0x82893933.toInt()
        private const val CS64_ADJUSTMENT0 = 0xF2F90B1A.toInt()
        private const val CS64_ADJUSTMENT1 = 0x0B1A0000

        private fun rotr32(v: Int, n: Int): Int = (v ushr n) or (v shl (32 - n))
        private fun rol16(v: Int): Int = (v shl 16) or (v ushr 16)

        private fun sigma0(v: Int): Int = rotr32(v, 7) xor rotr32(v, 18) xor (v ushr 3)
        private fun sigma1(v: Int): Int = rotr32(v, 17) xor rotr32(v, 19) xor (v ushr 10)

        private fun expandSchedule(words: IntArray, firstWord: Int) {
            for (i in firstWord until 64) {
                words[i] = sigma1(words[i - 2]) + words[i - 7] + sigma0(words[i - 15]) + words[i - 16]
            }
        }

        private fun sha256Rounds(state: IntArray, words: IntArray, firstRound: Int = 0): IntArray {
            var a = state[0]
            var b = state[1]
            var c = state[2]
            var d = state[3]
            var e = state[4]
            var f = state[5]
            var g = state[6]
            var h = state[7]
            val constants = if (firstRound == 14) SHA256_BLOCK_CONSTANTS else SHA256_ROUND_CONSTANTS
            for (i in firstRound until 64) {
                val s1 = rotr32(e, 6) xor rotr32(e, 11) xor rotr32(e, 25)
                val ch = (e and f) xor (e.inv() and g)
                val t1 = h + s1 + ch + constants[i] + words[i]
                val s0 = rotr32(a, 2) xor rotr32(a, 13) xor rotr32(a, 22)
                val maj = (a and b) xor (a and c) xor (b and c)
                val t2 = s0 + maj
                h = g
                g = f
                f = e
                e = d + t1
                d = c
                c = b
                b = a
                a = t1 + t2
            }
            return intArrayOf(a, b, c, d, e, f, g, h)
        }

        private fun sha256Init(data: ByteArray): IntArray {
            val words = IntArray(64)
            words[14] = ((data[0].toInt() and 0xFF) shl 16) or
                ((data[1].toInt() and 0xFF) shl 8) or
                (data[2].toInt() and 0xFF)
            words[15] = ((data[3].toInt() and 0xFF) shl 24) or
                ((data[4].toInt() and 0xFF) shl 16) or
                ((data[5].toInt() and 0xFF) shl 8) or
                (data[6].toInt() and 0xFF)
            for (i in 16 until 30) {
                var v = SHA256_SCHEDULE[i - 16]
                if (i - 2 >= 14) {
                    val s = sigma1(words[i - 2])
                    v += if (i == 16) (s xor SHA256_SIGMA1_ADJUSTMENT) else s
                }
                if (i - 7 >= 14) v += words[i - 7]
                if (i - 15 >= 14) {
                    val s = sigma0(words[i - 15])
                    v += if (i == 29) (s xor SHA256_SIGMA0_ADJUSTMENT) else s
                }
                words[i] = v
            }
            words[30] = sigma1(words[28]) + words[23] + sigma0(words[15]) + words[14] +
                SHA256_ADJUSTMENT - SHA256_ROUND_CONSTANTS[14]
            expandSchedule(words, 31)
            val working = sha256Rounds(SHA256_STATE, words, 14)
            return IntArray(8) { i -> SHA256_INITIAL[i] + working[i] }
        }

        private fun tokenSha256Digest(data: ByteArray): ByteArray {
            val totalLen = 57L + data.size.toLong()
            val tailLen = data.size - 7
            val padZeros = ((55 - totalLen) % 64 + 64) % 64
            val buf = ByteBuffer.allocate(tailLen + 1 + padZeros.toInt() + 8)
                .order(ByteOrder.BIG_ENDIAN)
            buf.put(data, 7, tailLen)
            buf.put(0x80.toByte())
            repeat(padZeros.toInt()) { buf.put(0) }
            buf.putLong(totalLen * 8L)
            val padded = buf.array()

            val state = sha256Init(data)
            val words = IntArray(64)
            var off = 0
            while (off < padded.size) {
                for (i in 0 until 16) {
                    val p = off + i * 4
                    words[i] = ((padded[p].toInt() and 0xFF) shl 24) or
                        ((padded[p + 1].toInt() and 0xFF) shl 16) or
                        ((padded[p + 2].toInt() and 0xFF) shl 8) or
                        (padded[p + 3].toInt() and 0xFF)
                }
                expandSchedule(words, 16)
                val working = sha256Rounds(state, words)
                for (i in 0 until 8) state[i] += working[i]
                off += 64
            }
            val out = ByteBuffer.allocate(32).order(ByteOrder.BIG_ENDIAN)
            for (w in state) out.putInt(w)
            return out.array()
        }

        private fun cs64Digest(data: ByteArray, digest: ByteArray): Pair<Int, Int> {
            val keyBuf = ByteBuffer.wrap(digest, 0, 8).order(ByteOrder.LITTLE_ENDIAN)
            val keyA = keyBuf.int or 1
            val keyB = keyBuf.int or 1
            val factorA = keyA * CS64_FACTOR
            val factorB = keyB * CS64_FACTOR

            val paddedLen = (1 + data.size).let { l ->
                val rem = l % 4
                val aligned = if (rem == 0) l else l + (4 - rem)
                val wordsCount = aligned / 4
                if (wordsCount % 2 == 1) aligned + 4 else aligned
            }
            val raw = ByteArray(paddedLen)
            System.arraycopy(data, 0, raw, 1, data.size)
            val wordCount = paddedLen / 4
            val terms = IntArray(CS64_COEFF_A.size + wordCount)
            val offsets = IntArray(CS64_COEFF_B.size + wordCount)
            for (i in CS64_COEFF_A.indices) {
                terms[i] = CS64_COEFF_A[i] * (if (i % 2 == 0) factorA else factorB)
                offsets[i] = CS64_COEFF_B[i]
            }
            val rawBuf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until wordCount) {
                val w = rawBuf.int
                var t = w * (if (i % 2 == 0) keyA else keyB)
                var o = rol16(w) * (if (i % 2 == 0) 0xEF0569FB.toInt() else 0xC31713DB.toInt())
                if (i == 0) {
                    t += CS64_ADJUSTMENT0 * factorA
                    o += CS64_ADJUSTMENT1
                }
                terms[CS64_COEFF_A.size + i] = t
                offsets[CS64_COEFF_B.size + i] = o
            }

            var swapAcc = 0
            var swapLast = 0
            var state = 0
            var acc = 0
            var i = 0
            while (i < terms.size) {
                val x = terms[i]
                val y = terms[i + 1]
                var t = rol16(offsets[i] + x)
                var q = t * 0x76F50F34
                swapAcc += rol16(q) * 0xC3EFEA97.toInt() + q
                t = rol16(offsets[i + 1] + y)
                q = t * 0x1881CE3C
                swapLast = rol16(q) * 0x35BD1EC9 + q
                swapAcc += swapLast

                state = state * keyA + x
                state = rol16(state) * 0xCF98B111.toInt()
                state = rol16(state) * 0x87085B9F.toInt()
                state = rol16(state) * 0x12CEB96D
                state = rol16(state) * 0x257E1D83
                acc += state
                t = state * keyB + y
                t = rol16(t) * 0xA27416F5.toInt()
                t = rol16(t) * 0xD38396FF.toInt()
                state = rol16(rol16(t) * 0x7C932B89) * 0xBFA49F69.toInt()
                acc += state
                i += 2
            }
            return (swapLast xor state) to (swapAcc xor acc)
        }

        fun generateMuid(): String {
            val bytes = ByteArray(16)
            RANDOM.nextBytes(bytes)
            return bytesToUpperHex(bytes)
        }

        private fun newConnectId(): String = UUID.randomUUID().toString().replace("-", "")

        private fun bytesToUpperHex(bytes: ByteArray): String {
            val chars = CharArray(bytes.size * 2)
            for (i in bytes.indices) {
                val v = bytes[i].toInt() and 0xFF
                chars[i * 2] = HEX_UPPER[v ushr 4]
                chars[i * 2 + 1] = HEX_UPPER[v and 0x0F]
            }
            return String(chars)
        }

        private fun formatJsUtcDate(): String {
            val sdf = SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            return sdf.format(Date())
        }
    }
}
