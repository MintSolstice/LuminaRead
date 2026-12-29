package com.luminaread.app.core.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

/**
 * Wrapper around Android [TextToSpeech] supporting engine switching (e.g., MultiTTS,
 * iFlytek, Google TTS, system default), voice enumeration, rate/pitch control, and utterance callbacks.
 */
class SystemLocalTtsEngine(private val context: Context) {
    private val appCtx = context.applicationContext
    private val lock = Any()

    @Volatile
    private var tts: TextToSpeech? = null

    @Volatile
    private var currentEnginePkg: String = ""

    @Volatile
    private var initialized: Boolean = false

    fun listEngines(): List<SystemTtsEngineInfo> = listEngines(appCtx)

    suspend fun ensureReady(enginePkg: String): Result<Unit> = withContext(Dispatchers.Main) {
        val targetPkg = enginePkg.trim()
        synchronized(lock) {
            if (initialized && tts != null && currentEnginePkg == targetPkg) {
                return@withContext Result.success(Unit)
            }
        }

        releaseInternal()

        val initDeferred = CompletableDeferred<Int>()
        val created = try {
            val listener = TextToSpeech.OnInitListener { status ->
                if (!initDeferred.isCompleted) initDeferred.complete(status)
            }
            if (targetPkg.isNotEmpty()) {
                TextToSpeech(appCtx, listener, targetPkg)
            } else {
                TextToSpeech(appCtx, listener)
            }
        } catch (t: Throwable) {
            return@withContext Result.failure(
                IllegalStateException("无法初始化系统 TTS 引擎：${t.message}", t)
            )
        }

        val status = withTimeoutOrNull(INIT_TIMEOUT_MS) { initDeferred.await() }
            ?: run {
                runCatching { created.shutdown() }
                return@withContext Result.failure(
                    IllegalStateException("系统 TTS 引擎初始化超时，请确认该引擎可用")
                )
            }

        if (status != TextToSpeech.SUCCESS) {
            runCatching { created.shutdown() }
            return@withContext Result.failure(
                IllegalStateException("系统 TTS 引擎启动失败（状态码 $status）")
            )
        }

        synchronized(lock) {
            tts = created
            currentEnginePkg = targetPkg
            initialized = true
        }
        Result.success(Unit)
    }

    suspend fun listVoices(enginePkg: String): List<SystemTtsVoiceInfo> = withContext(Dispatchers.IO) {
        val targetPkg = enginePkg.trim()
        val tempResult = ensureReady(targetPkg)
        if (tempResult.isFailure) return@withContext emptyList()
        val engine = synchronized(lock) { tts } ?: return@withContext emptyList()
        runCatching {
            engine.voices.orEmpty()
                .map { voice ->
                    SystemTtsVoiceInfo(
                        name = voice.name,
                        locale = voice.locale?.toLanguageTag().orEmpty()
                    )
                }
                .sortedWith(compareBy<SystemTtsVoiceInfo>({ !it.locale.startsWith("zh") }, { it.locale }, { it.name }))
        }.getOrDefault(emptyList())
    }

    suspend fun speakAndAwait(
        text: String,
        enginePkg: String,
        voiceName: String,
        rate: Float,
        pitch: Float
    ): Result<Unit> {
        val ready = ensureReady(enginePkg)
        if (ready.isFailure) return ready

        val engine = synchronized(lock) { tts }
            ?: return Result.failure(IllegalStateException("系统 TTS 引擎未就绪"))

        applyParams(engine, voiceName, rate, pitch)

        val utteranceId = "lumina_${UUID.randomUUID()}"
        return suspendCancellableCoroutine { cont ->
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit

                override fun onDone(id: String?) {
                    if (id == utteranceId && cont.isActive) {
                        cont.resume(Result.success(Unit))
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    if (id == utteranceId && cont.isActive) {
                        cont.resume(Result.failure(IllegalStateException("系统 TTS 朗读出错")))
                    }
                }

                override fun onError(id: String?, errorCode: Int) {
                    if (id == utteranceId && cont.isActive) {
                        cont.resume(Result.failure(IllegalStateException("系统 TTS 朗读出错（错误码 $errorCode）")))
                    }
                }

                override fun onStop(id: String?, interrupted: Boolean) {
                    // 外部打断（来电/第三方引擎中断）仅触发 onStop 时及时恢复协程，防止听书永久假死
                    if (id == utteranceId && cont.isActive) {
                        cont.resume(Result.failure(kotlinx.coroutines.CancellationException("系统 TTS 朗读已中断")))
                    }
                }
            })

            val speakStatus = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            if (speakStatus != TextToSpeech.SUCCESS) {
                if (cont.isActive) {
                    cont.resume(Result.failure(IllegalStateException("系统 TTS 启动朗读失败")))
                }
                return@suspendCancellableCoroutine
            }

            cont.invokeOnCancellation {
                runCatching { engine.stop() }
            }
        }
    }

    fun applyLiveRatePitch(rate: Float, pitch: Float) {
        synchronized(lock) {
            tts?.let { engine ->
                runCatching {
                    engine.setSpeechRate(rate.coerceIn(0.5f, 2.0f))
                    engine.setPitch(pitch.coerceIn(0.5f, 1.8f))
                }
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            runCatching { tts?.stop() }
        }
    }

    fun release() {
        releaseInternal()
    }

    private fun releaseInternal() {
        synchronized(lock) {
            initialized = false
            val old = tts
            tts = null
            currentEnginePkg = ""
            if (old != null) {
                runCatching {
                    old.stop()
                    old.shutdown()
                }
            }
        }
    }

    private fun applyParams(engine: TextToSpeech, voiceName: String, rate: Float, pitch: Float) {
        runCatching {
            engine.setSpeechRate(rate.coerceIn(0.5f, 2.0f))
            engine.setPitch(pitch.coerceIn(0.5f, 1.8f))
            val desiredVoice = voiceName.trim()
            if (desiredVoice.isNotEmpty()) {
                val match = engine.voices?.firstOrNull { it.name == desiredVoice }
                if (match != null) {
                    engine.voice = match
                    return@runCatching
                }
            }
            // Prefer Simplified Chinese if available when no explicit voice is selected.
            val zhResult = engine.isLanguageAvailable(Locale.SIMPLIFIED_CHINESE)
            if (zhResult >= TextToSpeech.LANG_AVAILABLE) {
                engine.language = Locale.SIMPLIFIED_CHINESE
            }
        }
    }

    companion object {
        private const val INIT_TIMEOUT_MS = 8_000L

        fun listEngines(context: Context): List<SystemTtsEngineInfo> {
            return runCatching {
                var probe: TextToSpeech? = null
                try {
                    probe = TextToSpeech(context.applicationContext) {}
                    probe.engines.orEmpty().map { info ->
                        SystemTtsEngineInfo(
                            packageName = info.name,
                            label = info.label.ifBlank { info.name }
                        )
                    }
                } finally {
                    runCatching { probe?.shutdown() }
                }
            }.getOrDefault(emptyList())
        }
    }
}
