package com.luminaread.app.core.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.TtsEngineType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * Orchestrates streamlined three-track audiobook playback:
 * 1. Free Microsoft Edge Neural TTS (13 curated voices + 96kbps HD + WS reuse + context-batched synthesis + millisecond SentenceBoundary highlighting + dual-MediaPlayer gapless handoff)
 * 2. Built-in Android system / third-party `TextToSpeech`
 * 3. Custom HTTP / OpenAI / CosyVoice2 / Qwen3-TTS API
 */
class TtsPlaybackManager(
    private val context: Context,
    private val okHttpClient: OkHttpClient
) {
    private val appCtx = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = appCtx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val ttsCacheDir = File(appCtx.cacheDir, "tts")

    private val edgeClient by lazy { EdgeNeuralTtsClient(okHttpClient) }
    private val customClient by lazy { CustomHttpTtsClient(okHttpClient) }
    private val systemEngine by lazy { SystemLocalTtsEngine(appCtx) }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val _state = MutableStateFlow(TtsPlaybackState())
    val state: StateFlow<TtsPlaybackState> = _state.asStateFlow()

    private var sentences: List<SpeechSentence> = emptyList()
    private var currentPlainText: String = ""
    private var currentConfig: ReaderConfig = ReaderConfig()
    private var nextChapterCallback: (() -> Unit)? = null

    private var playbackJob: Job? = null
    private var prefetchChainJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var mediaPlayer: MediaPlayer? = null
    private var preparedNextChunkStart: Int = -1
    private var preparedNextPlayer: MediaPlayer? = null
    private var preparedNextFile: File? = null
    private var resumeAfterTransientFocusLoss = false

    private val prefetchMap = ConcurrentHashMap<Int, Deferred<Result<EdgeSynthesisResult>>>()
    private var sessionToken: Long = 0L

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeAfterTransientFocusLoss = false
                if (_state.value.isPlaying) pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (_state.value.isPlaying) {
                    resumeAfterTransientFocusLoss = true
                    pauseInternal(keepNotification = true)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                runCatching { mediaPlayer?.setVolume(0.25f, 0.25f) }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                runCatching { mediaPlayer?.setVolume(1.0f, 1.0f) }
                if (resumeAfterTransientFocusLoss && !_state.value.isPlaying) {
                    resumeAfterTransientFocusLoss = false
                    resume()
                }
            }
        }
    }

    private val audioFocusRequest: AudioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        .setOnAudioFocusChangeListener(audioFocusChangeListener)
        .build()

    init {
        TtsPlaybackService.bindCallback { action ->
            when (action) {
                TtsPlaybackService.ACTION_PLAY -> resume()
                TtsPlaybackService.ACTION_PAUSE -> pause()
                TtsPlaybackService.ACTION_NEXT -> nextSentence()
                TtsPlaybackService.ACTION_PREV -> prevSentence()
                TtsPlaybackService.ACTION_STOP -> stop()
            }
        }
    }

    private fun isMultiRoleActive(cfg: ReaderConfig): Boolean =
        cfg.ttsEngineType == TtsEngineType.EDGE_NEURAL && cfg.ttsMultiRoleEnabled

    fun previewSentences(plainText: String, multiRole: Boolean = isMultiRoleActive(currentConfig)): List<SpeechSentence> =
        if (multiRole) SentenceSplitter.splitWithRoles(plainText) else SentenceSplitter.split(plainText)

    fun startReading(
        bookId: String,
        bookTitle: String,
        chapterIndex: Int,
        chapterTitle: String,
        plainText: String,
        startCharOffset: Int,
        config: ReaderConfig,
        onRequestNextChapter: (() -> Unit)? = null,
        startSentenceIndex: Int? = null
    ) {
        currentConfig = config
        currentPlainText = plainText
        nextChapterCallback = onRequestNextChapter
        sentences = if (isMultiRoleActive(config)) {
            SentenceSplitter.splitWithRoles(plainText)
        } else {
            SentenceSplitter.split(plainText)
        }

        if (sentences.isEmpty()) {
            _state.update {
                it.copy(
                    isPlaying = false,
                    isSynthesizing = false,
                    bookId = bookId,
                    bookTitle = bookTitle,
                    chapterIndex = chapterIndex,
                    chapterTitle = chapterTitle,
                    totalSentences = 0,
                    errorMessage = "当前章节没有可朗读的文字内容"
                )
            }
            return
        }

        val startIdx = resolveStartSentenceIndex(sentences, startCharOffset, startSentenceIndex)
        val initialSentence = sentences[startIdx]
        clearPrefetch()
        sessionToken++

        _state.update {
            it.copy(
                isPlaying = true,
                isSynthesizing = false,
                bookId = bookId,
                bookTitle = bookTitle,
                chapterIndex = chapterIndex,
                chapterTitle = chapterTitle,
                sentenceIndex = startIdx,
                totalSentences = sentences.size,
                sentenceStartOffset = initialSentence.startOffset,
                sentenceEndOffset = initialSentence.endOffset,
                currentSentenceText = initialSentence.text,
                currentRole = initialSentence.role,
                activeEngineLabel = describeEngineLabel(config),
                errorMessage = null
            )
        }
        startPlaybackLoop(startIdx)
    }

    fun updateConfig(config: ReaderConfig) {
        val old = currentConfig
        currentConfig = config
        val multiRoleModeChanged = isMultiRoleActive(old) != isMultiRoleActive(config)
        val roleVoiceChanged = old.ttsRolePresetId != config.ttsRolePresetId ||
            old.ttsNarrationVoice != config.ttsNarrationVoice ||
            old.ttsMaleVoice != config.ttsMaleVoice ||
            old.ttsFemaleVoice != config.ttsFemaleVoice ||
            old.ttsDialogueRateDelta != config.ttsDialogueRateDelta ||
            old.ttsDialoguePitchDelta != config.ttsDialoguePitchDelta
        val edgeQualityOrBatchChanged = old.ttsEdgeHighQuality != config.ttsEdgeHighQuality ||
            old.ttsEdgeContextBatching != config.ttsEdgeContextBatching
        val engineChanged = old.ttsEngineType != config.ttsEngineType ||
            old.ttsEdgeVoice != config.ttsEdgeVoice ||
            old.ttsSystemEnginePkg != config.ttsSystemEnginePkg ||
            old.ttsSystemVoiceName != config.ttsSystemVoiceName ||
            old.ttsActiveCustomProfileId != config.ttsActiveCustomProfileId ||
            old.ttsCustomProfilesJson != config.ttsCustomProfilesJson ||
            roleVoiceChanged ||
            edgeQualityOrBatchChanged

        val rateOrPitchChanged = old.ttsSpeechRate != config.ttsSpeechRate || old.ttsPitch != config.ttsPitch

        if (multiRoleModeChanged && currentPlainText.isNotEmpty()) {
            val anchorOffset = _state.value.sentenceStartOffset
            sentences = if (isMultiRoleActive(config)) {
                SentenceSplitter.splitWithRoles(currentPlainText)
            } else {
                SentenceSplitter.split(currentPlainText)
            }
            val newIdx = resolveStartSentenceIndex(sentences, anchorOffset, null)
            val newSentence = sentences.getOrNull(newIdx)
            clearPrefetch()
            sessionToken++
            _state.update {
                it.copy(
                    sentenceIndex = newIdx,
                    totalSentences = sentences.size,
                    sentenceStartOffset = newSentence?.startOffset ?: 0,
                    sentenceEndOffset = newSentence?.endOffset ?: 0,
                    currentSentenceText = newSentence?.text.orEmpty(),
                    currentRole = newSentence?.role ?: SpeechRole.NARRATION,
                    activeEngineLabel = describeEngineLabel(config)
                )
            }
            if (_state.value.isPlaying && newSentence != null) {
                startPlaybackLoop(newIdx)
            }
            return
        }

        _state.update { it.copy(activeEngineLabel = describeEngineLabel(config)) }

        if (engineChanged || (rateOrPitchChanged && config.ttsEngineType != TtsEngineType.SYSTEM_LOCAL)) {
            clearPrefetch()
            sessionToken++
            if (_state.value.isPlaying) {
                startPlaybackLoop(_state.value.sentenceIndex)
            }
        } else if (rateOrPitchChanged && config.ttsEngineType == TtsEngineType.SYSTEM_LOCAL) {
            systemEngine.applyLiveRatePitch(config.ttsSpeechRate, config.ttsPitch)
        }
    }

    fun pause() {
        resumeAfterTransientFocusLoss = false
        pauseInternal(keepNotification = true)
    }

    fun resume() {
        if (sentences.isEmpty()) return
        if (_state.value.isPlaying) return
        _state.update { it.copy(isPlaying = true, errorMessage = null) }
        startPlaybackLoop(_state.value.sentenceIndex.coerceIn(0, sentences.lastIndex))
    }

    fun stop() {
        resumeAfterTransientFocusLoss = false
        playbackJob?.cancel()
        playbackJob = null
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        stopActiveAudio()
        clearPrefetch()
        abandonAudioFocus()
        edgeClient.closePersistentConnection()
        sentences = emptyList()
        currentPlainText = ""
        _state.value = TtsPlaybackState()
        TtsPlaybackService.stop(appCtx)
        cleanOldCacheFiles()
    }

    fun nextSentence() {
        if (sentences.isEmpty()) return
        val nextIdx = (_state.value.sentenceIndex + 1).coerceAtMost(sentences.lastIndex)
        if (nextIdx == _state.value.sentenceIndex && _state.value.isPlaying) {
            onChapterFinished()
            return
        }
        jumpToSentence(nextIdx)
    }

    fun prevSentence() {
        if (sentences.isEmpty()) return
        val prevIdx = (_state.value.sentenceIndex - 1).coerceAtLeast(0)
        jumpToSentence(prevIdx)
    }

    fun seekToSentence(sentenceIndex: Int, autoPlay: Boolean = true) {
        if (sentences.isEmpty()) return
        val targetIdx = sentenceIndex.coerceIn(0, sentences.lastIndex)
        val sentence = sentences[targetIdx]
        _state.update {
            it.copy(
                sentenceIndex = targetIdx,
                totalSentences = sentences.size,
                sentenceStartOffset = sentence.startOffset,
                sentenceEndOffset = sentence.endOffset,
                currentSentenceText = sentence.text,
                currentRole = sentence.role,
                errorMessage = null
            )
        }
        if (autoPlay) {
            _state.update { it.copy(isPlaying = true) }
            startPlaybackLoop(targetIdx)
        } else {
            if (_state.value.isPlaying) {
                pauseInternal(keepNotification = true)
            } else {
                TtsPlaybackService.sync(appCtx, _state.value)
            }
        }
    }

    fun setSleepTimer(minutes: Int?, afterChapter: Boolean = false) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null

        _state.update {
            it.copy(
                sleepTimerMinutesRemaining = minutes?.takeIf { m -> m > 0 },
                sleepAfterChapter = afterChapter
            )
        }

        val totalMinutes = minutes?.takeIf { it > 0 } ?: return
        sleepTimerJob = scope.launch {
            var remaining = totalMinutes
            while (remaining > 0 && isActive) {
                delay(60_000L)
                remaining--
                _state.update { it.copy(sleepTimerMinutesRemaining = remaining.takeIf { r -> r > 0 }) }
            }
            if (isActive) {
                pause()
            }
        }
    }

    fun listSystemEngines(): List<SystemTtsEngineInfo> = systemEngine.listEngines()

    suspend fun listSystemVoices(enginePkg: String): List<SystemTtsVoiceInfo> =
        systemEngine.listVoices(enginePkg)

    suspend fun testCustomProfile(
        profile: CustomTtsProfile,
        sampleText: String = "你好，这是一段语音接口试听。",
        rate: Float = 1.0f,
        pitch: Float = 1.0f
    ): Result<Unit> = withContext(Dispatchers.IO) {
        ttsCacheDir.mkdirs()
        val sampleFile = File(ttsCacheDir, "preview_${System.currentTimeMillis()}.mp3")
        val synth = customClient.synthesizeToFile(sampleText, profile, rate, pitch, sampleFile)
        if (synth.isFailure) {
            runCatching { sampleFile.delete() }
            return@withContext Result.failure(synth.exceptionOrNull() ?: IllegalStateException("试听合成失败"))
        }
        val playRes = withContext(Dispatchers.Main.immediate) {
            runCatching {
                // 若正在听书，先平滑 pause() 再试听，防止仅强杀 MediaPlayer 却把 playbackJob 挂死导致音画状态撕裂
                if (_state.value.isPlaying) {
                    pause()
                } else {
                    stopActiveAudio()
                }
                playSingleFileAndAwait(sampleFile)
            }
        }
        runCatching { sampleFile.delete() }
        playRes
    }

    suspend fun previewEdgeVoice(
        voice: String,
        rate: Float = 1.0f,
        pitch: Float = 1.0f,
        highQuality: Boolean = currentConfig.ttsEdgeHighQuality,
        sampleText: String = "你好，这是 LuminaRead 高清神经语音试听。"
    ): Result<Unit> = withContext(Dispatchers.IO) {
        ttsCacheDir.mkdirs()
        val sampleFile = File(ttsCacheDir, "preview_edge_${System.currentTimeMillis()}.mp3")
        val synth = edgeClient.synthesizeToFile(sampleText, voice, rate, pitch, sampleFile, highQuality = highQuality)
        if (synth.isFailure) {
            runCatching { sampleFile.delete() }
            return@withContext Result.failure(synth.exceptionOrNull() ?: IllegalStateException("试听合成失败"))
        }
        val playRes = withContext(Dispatchers.Main.immediate) {
            runCatching {
                // 若正在听书，先平滑 pause() 再试听，防止仅强杀 MediaPlayer 却把 playbackJob 挂死导致音画状态撕裂
                if (_state.value.isPlaying) {
                    pause()
                } else {
                    stopActiveAudio()
                }
                playSingleFileAndAwait(sampleFile)
            }
        }
        runCatching { sampleFile.delete() }
        playRes
    }

    fun prewarmIfNeeded(config: ReaderConfig) {
        if (config.ttsEngineType != TtsEngineType.EDGE_NEURAL || _state.value.isPlaying) return
        scope.launch {
            edgeClient.prewarmConnection(config.ttsEdgeHighQuality)
        }
    }

    fun release() {
        stop()
        systemEngine.release()
        edgeClient.closePersistentConnection()
        TtsPlaybackService.bindCallback(null)
    }

    private fun jumpToSentence(targetIdx: Int) {
        val sentence = sentences.getOrNull(targetIdx) ?: return
        _state.update {
            it.copy(
                sentenceIndex = targetIdx,
                sentenceStartOffset = sentence.startOffset,
                sentenceEndOffset = sentence.endOffset,
                currentSentenceText = sentence.text,
                currentRole = sentence.role,
                errorMessage = null
            )
        }
        if (_state.value.isPlaying) {
            startPlaybackLoop(targetIdx)
        } else {
            TtsPlaybackService.sync(appCtx, _state.value)
        }
    }

    private fun pauseInternal(keepNotification: Boolean) {
        playbackJob?.cancel()
        playbackJob = null
        stopActiveAudio()
        abandonAudioFocus()
        edgeClient.closePersistentConnection()
        _state.update { it.copy(isPlaying = false, isSynthesizing = false) }
        if (keepNotification) {
            TtsPlaybackService.sync(appCtx, _state.value)
        }
    }

    private fun startPlaybackLoop(startIdx: Int) {
        playbackJob?.cancel()
        stopActiveAudio()
        requestAudioFocus()
        val activeToken = sessionToken

        playbackJob = scope.launch {
            var idx = startIdx
            var isFirstChunkAfterStart = true
            var carriedPlayer: MediaPlayer? = null
            var carriedFile: File? = null
            var carriedStartIdx = -1

            while (idx in sentences.indices && isActive && sessionToken == activeToken) {
                val cfg = currentConfig
                when (cfg.ttsEngineType) {
                    TtsEngineType.SYSTEM_LOCAL -> {
                        val sentence = sentences[idx]
                        emitActiveSentence(idx, sentence)
                        val res = systemEngine.speakAndAwait(
                            text = sentence.text,
                            enginePkg = cfg.ttsSystemEnginePkg,
                            voiceName = cfg.ttsSystemVoiceName,
                            rate = cfg.ttsSpeechRate,
                            pitch = cfg.ttsPitch
                        )
                        if (res.isFailure) {
                            reportPlaybackError(res.exceptionOrNull()?.message ?: "本机系统 TTS 朗读失败")
                            return@launch
                        }
                        idx++
                    }

                    TtsEngineType.EDGE_NEURAL, TtsEngineType.CUSTOM_HTTP -> {
                        // Fast-start: synthesize only 1 sentence on the very first chunk after play/jump
                        val maxFirst = if (isFirstChunkAfterStart) 1 else MAX_CHUNK_SENTENCES
                        val chunk = buildEdgeChunkAt(sentences, idx, cfg, maxSentences = maxFirst)
                        isFirstChunkAfterStart = false
                        val nextStartIdx = chunk.startSentenceIndex + chunk.sentences.size
                        val nextChunk = if (nextStartIdx in sentences.indices) {
                            buildEdgeChunkAt(sentences, nextStartIdx, cfg)
                        } else null
                        val nextNextStartIdx = nextChunk?.let { it.startSentenceIndex + it.sentences.size } ?: -1
                        val nextNextChunk = if (nextNextStartIdx in sentences.indices) {
                            buildEdgeChunkAt(sentences, nextNextStartIdx, cfg)
                        } else null

                        // Ensure active chunk is scheduled FIRST and finishes before prefetches touch the mutex
                        schedulePrefetchChunk(chunk, activeToken)

                        val firstSentence = chunk.sentences.first()
                        emitActiveSentence(chunk.startSentenceIndex, firstSentence)

                        val deferred = prefetchMap[chunk.startSentenceIndex]
                        val alreadyDone = deferred?.isCompleted == true
                        if (!alreadyDone) {
                            _state.update { it.copy(isSynthesizing = true) }
                        }
                        val audioResult = deferred?.await()
                            ?: Result.failure(IllegalStateException("语音合成任务丢失"))
                        _state.update { it.copy(isSynthesizing = false) }

                        if (audioResult.isFailure) {
                            carriedPlayer?.let { releaseMediaPlayer(it) }
                            carriedPlayer = null
                            carriedFile?.let { runCatching { it.delete() } }
                            carriedFile = null
                            val hint = when (cfg.ttsEngineType) {
                                TtsEngineType.EDGE_NEURAL ->
                                    "Edge 神经语音暂不可用（${audioResult.exceptionOrNull()?.message ?: "网络异常"}），可切换系统引擎"
                                else ->
                                    audioResult.exceptionOrNull()?.message ?: "自定义语音接口调用失败"
                            }
                            reportPlaybackError(hint)
                            return@launch
                        }

                        // Now that current chunk audio is ready and playing, prefetch next 2 chunks strictly sequentially
                        scheduleSequentialPrefetch(listOfNotNull(nextChunk, nextNextChunk), activeToken)

                        val synthRes = audioResult.getOrThrow()
                        val preloadedMp = if (carriedStartIdx == chunk.startSentenceIndex && carriedPlayer != null) {
                            carriedPlayer
                        } else {
                            carriedPlayer?.let { releaseMediaPlayer(it) }
                            carriedFile?.let { runCatching { it.delete() } }
                            null
                        }
                        carriedPlayer = null
                        carriedFile = null
                        carriedStartIdx = -1

                        val nextDeferred = nextChunk?.let { prefetchMap[it.startSentenceIndex] }
                        val playResult = runCatching {
                            playChunkAndAwait(
                                chunk = chunk,
                                synthRes = synthRes,
                                preloadedPlayer = preloadedMp,
                                nextChunkStartIdx = nextChunk?.startSentenceIndex ?: -1,
                                nextChunkDeferred = nextDeferred,
                                activeToken = activeToken
                            )
                        }

                        // Capture gaplessly pre-prepared next player if it matches nextStartIdx
                        val nextReadyMp = preparedNextPlayer
                        val nextReadyFile = preparedNextFile
                        val nextReadyIdx = preparedNextChunkStart
                        preparedNextPlayer = null
                        preparedNextFile = null
                        preparedNextChunkStart = -1

                        prefetchMap.remove(chunk.startSentenceIndex)
                        runCatching { synthRes.file.delete() }

                        if (playResult.isFailure && isActive) {
                            nextReadyMp?.let { releaseMediaPlayer(it) }
                            nextReadyFile?.let { runCatching { it.delete() } }
                            reportPlaybackError("音频播放失败：${playResult.exceptionOrNull()?.message}")
                            return@launch
                        }

                        if (nextReadyMp != null && nextReadyIdx == nextStartIdx) {
                            carriedPlayer = nextReadyMp
                            carriedFile = nextReadyFile
                            carriedStartIdx = nextReadyIdx
                        } else {
                            nextReadyMp?.let { releaseMediaPlayer(it) }
                        }

                        idx = nextStartIdx
                    }
                }
            }

            carriedPlayer?.let { releaseMediaPlayer(it) }
            if (isActive && sessionToken == activeToken && idx >= sentences.size) {
                onChapterFinished()
            }
        }
    }

    private fun emitActiveSentence(sentenceIdx: Int, sentence: SpeechSentence) {
        _state.update {
            it.copy(
                isPlaying = true,
                sentenceIndex = sentenceIdx,
                totalSentences = sentences.size,
                sentenceStartOffset = sentence.startOffset,
                sentenceEndOffset = sentence.endOffset,
                currentSentenceText = sentence.text,
                currentRole = sentence.role,
                activeEngineLabel = describeEngineLabel(currentConfig),
                errorMessage = null
            )
        }
        TtsPlaybackService.sync(appCtx, _state.value)
    }

    private fun scheduleSequentialPrefetch(chunks: List<SpeechChunk>, token: Long) {
        if (chunks.isEmpty()) return
        val prev = prefetchChainJob
        prefetchChainJob = scope.launch(Dispatchers.IO) {
            prev?.cancel()
            for (c in chunks) {
                if (!isActive || sessionToken != token) break
                val key = c.startSentenceIndex
                val existing = prefetchMap[key]
                if (existing != null) {
                    if (!existing.isCompleted) {
                        runCatching { existing.await() }
                    }
                    continue
                }
                val job = schedulePrefetchChunk(c, token)
                runCatching { job.await() }
            }
        }
    }

    private fun schedulePrefetchChunk(chunk: SpeechChunk, token: Long): Deferred<Result<EdgeSynthesisResult>> {
        val key = chunk.startSentenceIndex
        prefetchMap[key]?.let { return it }
        val cfg = currentConfig
        val outFile = File(ttsCacheDir, "c_${token}_$key.mp3")

        val job = scope.async(Dispatchers.IO) {
            when (cfg.ttsEngineType) {
                TtsEngineType.EDGE_NEURAL -> edgeClient.synthesizeWithTimings(
                    text = chunk.mergedText,
                    voice = resolveEdgeVoiceForRole(cfg, chunk.role),
                    rate = resolveEdgeRateForRole(cfg, chunk.role),
                    pitch = resolveEdgePitchForRole(cfg, chunk.role),
                    outputFile = outFile,
                    highQuality = cfg.ttsEdgeHighQuality,
                    // Always true so 1-sentence dialogue and multi-sentence narration reuse the same WebSocket
                    enableSentenceBoundary = true
                )
                TtsEngineType.CUSTOM_HTTP -> {
                    val profile = resolveActiveCustomProfile(cfg)
                        ?: return@async Result.failure(IllegalStateException("尚未配置自定义 TTS 接口"))
                    customClient.synthesizeToFile(
                        text = chunk.mergedText,
                        profile = profile,
                        rate = cfg.ttsSpeechRate,
                        pitch = cfg.ttsPitch,
                        outputFile = outFile
                    ).map { EdgeSynthesisResult(it, emptyList()) }
                }
                TtsEngineType.SYSTEM_LOCAL -> Result.failure(IllegalStateException("无需预合成"))
            }
        }
        prefetchMap[key] = job
        return job
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun playChunkAndAwait(
        chunk: SpeechChunk,
        synthRes: EdgeSynthesisResult,
        preloadedPlayer: MediaPlayer?,
        nextChunkStartIdx: Int,
        nextChunkDeferred: Deferred<Result<EdgeSynthesisResult>>?,
        activeToken: Long
    ) = suspendCancellableCoroutine<Unit> { cont ->
        val mp = preloadedPlayer ?: MediaPlayer()
        mediaPlayer = mp
        var monitorJob: Job? = null
        var nextAttached = false

        fun cleanupMonitor() {
            monitorJob?.cancel()
            monitorJob = null
        }

        fun startMonitor(player: MediaPlayer) {
            if (chunk.sentences.size <= 1 && nextChunkDeferred == null) return
            monitorJob = scope.launch {
                var lastLocalOffset = 0
                while (isActive && sessionToken == activeToken && mediaPlayer === player) {
                    val posMs = runCatching { player.currentPosition.toLong() }.getOrDefault(0L)
                    val durMs = runCatching { player.duration.toLong() }.getOrDefault(0L)

                    if (chunk.sentences.size > 1) {
                        val activeLocal = resolveActiveSentenceOffsetInChunk(
                            chunk = chunk,
                            boundaries = synthRes.boundaries,
                            positionMs = posMs,
                            totalDurationMs = durMs
                        )
                        if (activeLocal != lastLocalOffset && activeLocal in chunk.sentences.indices) {
                            lastLocalOffset = activeLocal
                            emitActiveSentence(
                                chunk.startSentenceIndex + activeLocal,
                                chunk.sentences[activeLocal]
                            )
                        }
                    }

                    // Try preparing next MediaPlayer ahead of completion for gapless handoff
                    if (
                        !nextAttached &&
                        nextChunkStartIdx >= 0 &&
                        nextChunkDeferred != null &&
                        nextChunkDeferred.isCompleted
                    ) {
                        val nextRes = nextChunkDeferred.getCompleted().getOrNull()
                        if (nextRes != null && nextRes.file.isFile) {
                            nextAttached = true
                            val nextMp = MediaPlayer()
                            try {
                                nextMp.setAudioAttributes(
                                    AudioAttributes.Builder()
                                        .setUsage(AudioAttributes.USAGE_MEDIA)
                                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                        .build()
                                )
                                nextMp.setDataSource(nextRes.file.absolutePath)
                                nextMp.setOnPreparedListener { ready ->
                                    if (sessionToken != activeToken || mediaPlayer !== player) {
                                        runCatching { ready.release() }
                                        return@setOnPreparedListener
                                    }
                                    releasePreparedNextPlayer()
                                    preparedNextChunkStart = nextChunkStartIdx
                                    preparedNextPlayer = ready
                                    preparedNextFile = nextRes.file
                                    runCatching { player.setNextMediaPlayer(ready) }
                                }
                                nextMp.setOnErrorListener { failed, _, _ ->
                                    if (preparedNextPlayer === failed) {
                                        preparedNextPlayer = null
                                        preparedNextChunkStart = -1
                                        preparedNextFile = null
                                    }
                                    runCatching { failed.release() }
                                    true
                                }
                                nextMp.prepareAsync()
                            } catch (_: Throwable) {
                                runCatching { nextMp.release() }
                            }
                        }
                    }

                    delay(60L)
                }
            }
        }

        try {
            mp.setOnCompletionListener {
                cleanupMonitor()
                releaseMediaPlayer(mp)
                if (cont.isActive) cont.resume(Unit)
            }
            mp.setOnErrorListener { _, what, extra ->
                cleanupMonitor()
                releaseMediaPlayer(mp)
                if (cont.isActive) {
                    cont.resumeWith(Result.failure(IllegalStateException("MediaPlayer error ($what/$extra)")))
                }
                true
            }
            if (preloadedPlayer != null) {
                if (!runCatching { mp.isPlaying }.getOrDefault(false)) {
                    mp.start()
                }
                startMonitor(mp)
            } else {
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                mp.setDataSource(synthRes.file.absolutePath)
                mp.setOnPreparedListener { ready ->
                    ready.start()
                    startMonitor(ready)
                }
                mp.prepareAsync()
            }
        } catch (t: Throwable) {
            cleanupMonitor()
            releaseMediaPlayer(mp)
            if (cont.isActive) cont.resumeWith(Result.failure(t))
        }

        cont.invokeOnCancellation {
            cleanupMonitor()
            releaseMediaPlayer(mp)
        }
    }

    private suspend fun playSingleFileAndAwait(file: File) = suspendCancellableCoroutine<Unit> { cont ->
        val mp = MediaPlayer()
        mediaPlayer = mp
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mp.setDataSource(file.absolutePath)
            mp.setOnCompletionListener {
                releaseMediaPlayer(mp)
                if (cont.isActive) cont.resume(Unit)
            }
            mp.setOnErrorListener { _, what, extra ->
                releaseMediaPlayer(mp)
                if (cont.isActive) {
                    cont.resumeWith(Result.failure(IllegalStateException("MediaPlayer error ($what/$extra)")))
                }
                true
            }
            mp.setOnPreparedListener { it.start() }
            mp.prepareAsync()
        } catch (t: Throwable) {
            releaseMediaPlayer(mp)
            if (cont.isActive) cont.resumeWith(Result.failure(t))
        }
        cont.invokeOnCancellation {
            releaseMediaPlayer(mp)
        }
    }

    private fun releasePreparedNextPlayer() {
        val next = preparedNextPlayer
        preparedNextPlayer = null
        preparedNextChunkStart = -1
        preparedNextFile = null
        if (next != null) {
            runCatching { if (next.isPlaying) next.stop() }
            runCatching { next.release() }
        }
    }

    private fun releaseMediaPlayer(target: MediaPlayer) {
        if (mediaPlayer === target) mediaPlayer = null
        runCatching { if (target.isPlaying) target.stop() }
        runCatching { target.release() }
    }

    private fun stopActiveAudio() {
        releasePreparedNextPlayer()
        mediaPlayer?.let { releaseMediaPlayer(it) }
        systemEngine.stop()
    }

    private fun onChapterFinished() {
        if (_state.value.sleepAfterChapter) {
            _state.update { it.copy(sleepAfterChapter = false) }
            pause()
            return
        }
        val callback = nextChapterCallback
        if (callback != null) {
            callback.invoke()
        } else {
            pause()
        }
    }

    private fun reportPlaybackError(message: String) {
        abandonAudioFocus()
        _state.update {
            it.copy(
                isPlaying = false,
                isSynthesizing = false,
                errorMessage = message
            )
        }
        TtsPlaybackService.sync(appCtx, _state.value)
    }

    private fun clearPrefetch() {
        prefetchChainJob?.cancel()
        prefetchChainJob = null
        releasePreparedNextPlayer()
        val jobs = prefetchMap.values.toList()
        prefetchMap.clear()
        jobs.forEach { it.cancel() }
    }

    private fun cleanOldCacheFiles() {
        runCatching {
            ttsCacheDir.listFiles()?.forEach { f ->
                if (f.name.endsWith(".mp3") || f.name.endsWith(".wav") || f.name.endsWith(".tmp")) {
                    f.delete()
                }
            }
        }
    }

    private fun resolveActiveCustomProfile(cfg: ReaderConfig): CustomTtsProfile? {
        val profiles = runCatching {
            json.decodeFromString<List<CustomTtsProfile>>(cfg.ttsCustomProfilesJson)
        }.getOrDefault(emptyList())
        if (profiles.isEmpty()) return null
        return profiles.firstOrNull { it.id == cfg.ttsActiveCustomProfileId } ?: profiles.first()
    }

    private fun describeEngineLabel(cfg: ReaderConfig): String = when (cfg.ttsEngineType) {
        TtsEngineType.EDGE_NEURAL -> {
            val qualityTag = if (cfg.ttsEdgeHighQuality) "96k" else "48k"
            if (cfg.ttsMultiRoleEnabled) {
                val presetName = EdgeRolePresets.firstOrNull { it.id == cfg.ttsRolePresetId }?.name ?: "自定义组合"
                "多角色 · $presetName ($qualityTag)"
            } else {
                val preset = EdgeVoicePresets.firstOrNull { it.shortName == cfg.ttsEdgeVoice }
                "Edge · ${preset?.displayName ?: cfg.ttsEdgeVoice} ($qualityTag)"
            }
        }
        TtsEngineType.SYSTEM_LOCAL -> {
            if (cfg.ttsSystemVoiceName.isNotBlank()) "本机 · ${cfg.ttsSystemVoiceName}"
            else "系统引擎 TTS"
        }
        TtsEngineType.CUSTOM_HTTP -> {
            val profile = resolveActiveCustomProfile(cfg)
            "外置 · ${profile?.name ?: "HTTP TTS"}"
        }
    }

    private fun requestAudioFocus() {
        runCatching { audioManager.requestAudioFocus(audioFocusRequest) }
    }

    private fun abandonAudioFocus() {
        runCatching { audioManager.abandonAudioFocusRequest(audioFocusRequest) }
    }

    internal data class SpeechChunk(
        val startSentenceIndex: Int,
        val sentences: List<SpeechSentence>,
        val role: SpeechRole,
        val mergedText: String
    )

    companion object {
        const val MAX_CHUNK_SENTENCES = 4
        const val MAX_CHUNK_CHARS = 220

        internal fun resolveEdgeVoiceForRole(cfg: ReaderConfig, role: SpeechRole): String {
            if (!cfg.ttsMultiRoleEnabled) return cfg.ttsEdgeVoice.ifBlank { "zh-CN-YunxiNeural" }
            val fallback = cfg.ttsEdgeVoice.ifBlank { "zh-CN-YunxiNeural" }
            return when (role) {
                SpeechRole.NARRATION -> cfg.ttsNarrationVoice.ifBlank { fallback }
                SpeechRole.DIALOGUE_MALE -> cfg.ttsMaleVoice.ifBlank { fallback }
                SpeechRole.DIALOGUE_FEMALE -> cfg.ttsFemaleVoice.ifBlank { fallback }
            }
        }

        internal fun resolveEdgeRateForRole(cfg: ReaderConfig, role: SpeechRole): Float {
            val base = cfg.ttsSpeechRate.coerceIn(0.6f, 2.5f)
            if (!cfg.ttsMultiRoleEnabled || role == SpeechRole.NARRATION) return base
            return (base + cfg.ttsDialogueRateDelta).coerceIn(0.6f, 2.5f)
        }

        internal fun resolveEdgePitchForRole(cfg: ReaderConfig, role: SpeechRole): Float {
            val base = cfg.ttsPitch.coerceIn(0.7f, 1.4f)
            if (!cfg.ttsMultiRoleEnabled) return base
            return when (role) {
                SpeechRole.NARRATION -> base
                SpeechRole.DIALOGUE_MALE -> (base - cfg.ttsDialoguePitchDelta).coerceIn(0.7f, 1.4f)
                SpeechRole.DIALOGUE_FEMALE -> (base + cfg.ttsDialoguePitchDelta).coerceIn(0.7f, 1.4f)
            }
        }

        /**
         * Groups up to [MAX_CHUNK_SENTENCES] consecutive same-role sentences (<= [MAX_CHUNK_CHARS])
         * so Edge Neural sees full paragraph context and reads with natural prosody.
         */
        internal fun buildEdgeChunkAt(
            sentences: List<SpeechSentence>,
            startIdx: Int,
            cfg: ReaderConfig,
            maxSentences: Int = MAX_CHUNK_SENTENCES
        ): SpeechChunk {
            val first = sentences[startIdx]
            val safeMax = maxSentences.coerceIn(1, MAX_CHUNK_SENTENCES)
            if (cfg.ttsEngineType != TtsEngineType.EDGE_NEURAL || !cfg.ttsEdgeContextBatching || safeMax <= 1) {
                return SpeechChunk(
                    startSentenceIndex = startIdx,
                    sentences = listOf(first),
                    role = first.role,
                    mergedText = first.text
                )
            }
            val group = mutableListOf(first)
            var totalLen = first.text.length
            var nextIdx = startIdx + 1
            while (nextIdx in sentences.indices && group.size < safeMax) {
                val cand = sentences[nextIdx]
                if (cand.role != first.role) break
                if (totalLen + cand.text.length > MAX_CHUNK_CHARS) break
                group.add(cand)
                totalLen += cand.text.length
                nextIdx++
            }
            return SpeechChunk(
                startSentenceIndex = startIdx,
                sentences = group,
                role = first.role,
                mergedText = group.joinToString(separator = "") { it.text }
            )
        }

        /**
         * Maps playback position inside a multi-sentence chunk back to the active sentence index (`0..lastIndex`).
         * Uses exact Microsoft `SentenceBoundary` timestamps when available, with character-ratio fallback.
         */
        internal fun resolveActiveSentenceOffsetInChunk(
            chunk: SpeechChunk,
            boundaries: List<EdgeSentenceTiming>,
            positionMs: Long,
            totalDurationMs: Long
        ): Int {
            if (chunk.sentences.size <= 1) return 0
            val pos = positionMs.coerceAtLeast(0L)

            if (boundaries.size == chunk.sentences.size) {
                var active = 0
                for (i in boundaries.indices) {
                    if (pos >= boundaries[i].offsetMs) {
                        active = i
                    } else {
                        break
                    }
                }
                return active.coerceIn(0, chunk.sentences.lastIndex)
            }

            if (boundaries.isNotEmpty()) {
                // Find the active boundary's cumulative character offset and map onto chunk sentences
                var activeBoundaryIdx = 0
                for (i in boundaries.indices) {
                    if (pos >= boundaries[i].offsetMs) {
                        activeBoundaryIdx = i
                    } else {
                        break
                    }
                }
                val b = boundaries[activeBoundaryIdx]
                val bElapsedFrac = if (b.durationMs > 0L) {
                    ((pos - b.offsetMs).toFloat() / b.durationMs.toFloat()).coerceIn(0f, 1f)
                } else 0f
                var charCursor = 0
                for (i in 0 until activeBoundaryIdx) {
                    charCursor += boundaries[i].text.length.coerceAtLeast(1)
                }
                val estCharPos = charCursor + (b.text.length * bElapsedFrac).toInt()
                var sentCursor = 0
                for ((i, s) in chunk.sentences.withIndex()) {
                    sentCursor += s.text.length.coerceAtLeast(1)
                    if (estCharPos < sentCursor) return i
                }
                return chunk.sentences.lastIndex
            }

            // Proportional fallback when no boundary metadata was received
            if (totalDurationMs <= 0L) return 0
            val totalChars = chunk.sentences.sumOf { it.text.length.coerceAtLeast(1) }.toFloat()
            val ratio = (pos.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
            val targetChar = ratio * totalChars
            var acc = 0f
            for ((i, s) in chunk.sentences.withIndex()) {
                acc += s.text.length.coerceAtLeast(1)
                if (targetChar < acc) return i
            }
            return chunk.sentences.lastIndex
        }

        internal fun resolveStartSentenceIndex(
            sentences: List<SpeechSentence>,
            startCharOffset: Int,
            startSentenceIndex: Int?
        ): Int {
            if (sentences.isEmpty()) return 0
            if (startSentenceIndex != null) {
                return startSentenceIndex.coerceIn(0, sentences.lastIndex)
            }
            return sentences.indexOfFirst { it.endOffset > startCharOffset }
                .takeIf { it >= 0 } ?: 0
        }
    }
}
