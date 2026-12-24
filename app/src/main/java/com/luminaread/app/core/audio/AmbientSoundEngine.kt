package com.luminaread.app.core.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

/**
 * 5 种 0 体积实时 DSP 自然声景，支持自由多轨混音与听书自动压低垫底。
 */
enum class AmbientScene(
    val label: String,
    val subtitle: String,
    val emoji: String
) {
    RAIN("深夜细雨", "檐下绵密雨声与零星窗滴", "🌧️"),
    FIREPLACE("壁炉柴火", "温暖火焰低鸣与木柴噼啪", "🔥"),
    FOREST_WIND("林间清风", "缓慢呼吸感松林微风", "🍃"),
    OCEAN_WAVES("静谧海浪", "周期潮汐轻拍海岸", "🌊"),
    STUDY_BROWN("书房棕噪", "纯净深邃低频专注底噪", "☕")
}

data class AmbientMixPreset(
    val id: String,
    val label: String,
    val mix: Map<AmbientScene, Float>
)

object AmbientPresets {
    val all: List<AmbientMixPreset> = listOf(
        AmbientMixPreset(
            id = "rain_hearth",
            label = "雨夜围炉",
            mix = mapOf(AmbientScene.RAIN to 0.58f, AmbientScene.FIREPLACE to 0.44f)
        ),
        AmbientMixPreset(
            id = "mountain_wind",
            label = "空山听风",
            mix = mapOf(AmbientScene.FOREST_WIND to 0.60f, AmbientScene.RAIN to 0.24f)
        ),
        AmbientMixPreset(
            id = "night_coast",
            label = "深夜听海",
            mix = mapOf(AmbientScene.OCEAN_WAVES to 0.62f, AmbientScene.FOREST_WIND to 0.18f)
        ),
        AmbientMixPreset(
            id = "deep_focus",
            label = "深度专注",
            mix = mapOf(AmbientScene.STUDY_BROWN to 0.52f)
        )
    )
}

data class AmbientSoundState(
    val volumes: Map<AmbientScene, Float> = emptyMap(),
    val isPlaying: Boolean = false,
    val masterVolume: Float = 0.72f,
    val isDuckedByTts: Boolean = false,
    val sleepTimerMinutesRemaining: Int? = null
) {
    val activeSceneCount: Int get() = volumes.values.count { it > 0.01f }
}

/**
 * 纯 Kotlin 44.1kHz 立体声实时 DSP 氛围声景混音引擎（零外部音频资产、零后台偷电）：
 * - 独立低优先级 IO 协程写入 [AudioTrack]，无活跃音轨或停止时 100% 释放音轨与协程；
 * - 内置无爆音平滑增益包络（淡入/淡出/听书自动压低 28% 垫底/定时渐弱停止）。
 */
class AmbientSoundEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(AmbientSoundState())
    val state: StateFlow<AmbientSoundState> = _state.asStateFlow()

    @Volatile
    private var targetVolumes = FloatArray(AmbientScene.entries.size)

    @Volatile
    private var targetMasterVolume = 0.72f

    @Volatile
    private var targetDuckFactor = 1.0f

    @Volatile
    private var timerFadeFactor = 1.0f

    @Volatile
    private var running = false

    private var renderJob: Job? = null
    private var sleepTimerJob: Job? = null

    fun restoreSavedMix(rawJson: String) {
        val decoded = decodeVolumesJson(rawJson)
        if (decoded.isEmpty()) return
        val arr = FloatArray(AmbientScene.entries.size)
        decoded.forEach { (scene, v) -> arr[scene.ordinal] = v.coerceIn(0f, 1f) }
        targetVolumes = arr
        _state.update { it.copy(volumes = decoded) }
    }

    fun setSceneVolume(scene: AmbientScene, volume: Float, autoStart: Boolean = true) {
        val clamped = volume.coerceIn(0f, 1f)
        val nextMap = _state.value.volumes.toMutableMap()
        if (clamped <= 0.01f) {
            nextMap.remove(scene)
        } else {
            nextMap[scene] = clamped
        }
        val arr = FloatArray(AmbientScene.entries.size)
        nextMap.forEach { (s, v) -> arr[s.ordinal] = v }
        targetVolumes = arr
        _state.update { it.copy(volumes = nextMap) }

        if (nextMap.isEmpty()) {
            stop()
        } else if (autoStart && !running) {
            startInternal()
        }
    }

    fun toggleScene(scene: AmbientScene) {
        val cur = _state.value.volumes[scene] ?: 0f
        if (cur > 0.01f) {
            setSceneVolume(scene, 0f, autoStart = false)
        } else {
            setSceneVolume(scene, 0.55f, autoStart = true)
        }
    }

    fun applyPreset(preset: AmbientMixPreset) {
        val arr = FloatArray(AmbientScene.entries.size)
        preset.mix.forEach { (s, v) -> arr[s.ordinal] = v.coerceIn(0f, 1f) }
        targetVolumes = arr
        _state.update { it.copy(volumes = preset.mix) }
        if (preset.mix.isNotEmpty()) {
            if (!running) startInternal()
        } else {
            stop()
        }
    }

    fun setMasterVolume(volume: Float) {
        val clamped = volume.coerceIn(0.05f, 1f)
        targetMasterVolume = clamped
        _state.update { it.copy(masterVolume = clamped) }
    }

    fun togglePlayPause() {
        if (running) {
            stop()
        } else {
            if (_state.value.volumes.isEmpty()) {
                applyPreset(AmbientPresets.all.first())
            } else {
                startInternal()
            }
        }
    }

    /**
     * 听书（TTS）播放时平滑压低白噪音至 28% 作为氛围垫底，暂停/停止后平滑恢复。
     */
    fun setTtsDucking(duck: Boolean) {
        targetDuckFactor = if (duck) 0.28f else 1.0f
        if (_state.value.isDuckedByTts != duck) {
            _state.update { it.copy(isDuckedByTts = duck) }
        }
    }

    fun setSleepTimer(minutes: Int?) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        timerFadeFactor = 1.0f
        if (minutes == null || minutes <= 0) {
            _state.update { it.copy(sleepTimerMinutesRemaining = null) }
            return
        }
        _state.update { it.copy(sleepTimerMinutesRemaining = minutes) }
        sleepTimerJob = scope.launch {
            var remainingSec = minutes * 60
            while (isActive && remainingSec > 0 && running) {
                delay(1000L)
                remainingSec--
                // 最后 15 秒平滑渐弱至 0
                timerFadeFactor = if (remainingSec <= 15) {
                    (remainingSec / 15f).coerceIn(0f, 1f)
                } else {
                    1.0f
                }
                val remMin = ((remainingSec + 59) / 60).coerceAtLeast(0)
                if (_state.value.sleepTimerMinutesRemaining != remMin) {
                    _state.update { it.copy(sleepTimerMinutesRemaining = if (remMin > 0) remMin else null) }
                }
            }
            if (isActive && remainingSec <= 0) {
                stop()
            }
        }
    }

    fun stop() {
        running = false
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        timerFadeFactor = 1.0f
        renderJob?.cancel()
        renderJob = null
        _state.update { it.copy(isPlaying = false, sleepTimerMinutesRemaining = null) }
    }

    fun encodeCurrentMixJson(): String = encodeVolumesJson(_state.value.volumes)

    private fun startInternal() {
        if (running) return
        running = true
        timerFadeFactor = 1.0f
        _state.update { it.copy(isPlaying = true) }

        renderJob?.cancel()
        renderJob = scope.launch {
            val sampleRate = SAMPLE_RATE
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(FRAMES_PER_BUFFER * 4)

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(minBuf * 2)
                    .build()
            }.getOrNull()

            if (track == null || track.state != AudioTrack.STATE_INITIALIZED) {
                runCatching { track?.release() }
                running = false
                _state.update { it.copy(isPlaying = false) }
                return@launch
            }

            val dsp = AmbientDspSynthesizer(sampleRate)
            val pcmBuf = ShortArray(FRAMES_PER_BUFFER * 2)
            var smoothGain = 0f

            try {
                track.play()
                while (isActive && running) {
                    val vols = targetVolumes
                    val desiredGain = (targetMasterVolume * targetDuckFactor * timerFadeFactor).coerceIn(0f, 1f)
                    dsp.renderStereoBlock(
                        outPcm = pcmBuf,
                        frames = FRAMES_PER_BUFFER,
                        sceneVolumes = vols,
                        currentGain = smoothGain,
                        targetGain = desiredGain
                    ).let { smoothGain = it }

                    val written = track.write(pcmBuf, 0, pcmBuf.size)
                    if (written < 0) break
                }
            } finally {
                runCatching { track.pause() }
                runCatching { track.flush() }
                runCatching { track.stop() }
                runCatching { track.release() }
                if (!running) {
                    _state.update { it.copy(isPlaying = false) }
                }
            }
        }
    }

    companion object {
        const val SAMPLE_RATE = 44100
        const val FRAMES_PER_BUFFER = 2048

        private val json = Json { ignoreUnknownKeys = true }

        fun encodeVolumesJson(map: Map<AmbientScene, Float>): String {
            val clean = map.entries
                .filter { it.value > 0.01f }
                .associate { it.key.name to (kotlin.math.round(it.value * 100f) / 100f) }
            return runCatching { json.encodeToString(clean) }.getOrDefault("{}")
        }

        fun decodeVolumesJson(raw: String): Map<AmbientScene, Float> {
            if (raw.isBlank() || raw == "{}") return emptyMap()
            return runCatching {
                val parsed = json.decodeFromString<Map<String, Float>>(raw)
                buildMap {
                    parsed.forEach { (k, v) ->
                        val scene = AmbientScene.entries.firstOrNull { it.name == k }
                        if (scene != null && v > 0.01f) put(scene, v.coerceIn(0f, 1f))
                    }
                }
            }.getOrDefault(emptyMap())
        }
    }
}

/**
 * 纯 Kotlin 零依赖立体声自然声景 DSP 合成器（JVM 单元测试可直接调用验证无 NaN/爆音/溢出）。
 */
internal class AmbientDspSynthesizer(
    private val sampleRate: Int = AmbientSoundEngine.SAMPLE_RATE,
    seed: Int = 20261224
) {
    private val rng = Random(seed)

    // Paul Kellet 粉红噪声滤波器状态（左右双声道独立，呈现开阔自然声场）
    private val pinkL = FloatArray(7)
    private val pinkR = FloatArray(7)

    // 低通 & 布朗噪声状态
    private var rainLpL = 0f
    private var rainLpR = 0f
    private var dropEnvL = 0f
    private var dropPhaseL = 0f
    private var dropFreqL = 1200f
    private var dropEnvR = 0f
    private var dropPhaseR = 0f
    private var dropFreqR = 1450f

    private var fireBrownL = 0f
    private var fireBrownR = 0f
    private var crackleEnvL = 0f
    private var crackleEnvR = 0f

    private var windLpL = 0f
    private var windHpL = 0f
    private var windLpR = 0f
    private var windHpR = 0f
    private var windLfoPhase = 0.0

    private var oceanLpL = 0f
    private var oceanLpR = 0f
    private var oceanPhase = 0.0

    private var studyBrownL = 0f
    private var studyBrownR = 0f

    private fun nextWhite(): Float = rng.nextFloat() * 2f - 1f

    private fun nextPink(s: FloatArray, white: Float): Float {
        s[0] = 0.99886f * s[0] + white * 0.0555179f
        s[1] = 0.99332f * s[1] + white * 0.0750759f
        s[2] = 0.96900f * s[2] + white * 0.1538520f
        s[3] = 0.86650f * s[3] + white * 0.3104856f
        s[4] = 0.55000f * s[4] + white * 0.5329522f
        s[5] = -0.7616f * s[5] - white * 0.0168980f
        val pink = s[0] + s[1] + s[2] + s[3] + s[4] + s[5] + s[6] + white * 0.5362f
        s[6] = white * 0.115926f
        return pink * 0.11f
    }

    fun renderStereoBlock(
        outPcm: ShortArray,
        frames: Int,
        sceneVolumes: FloatArray,
        currentGain: Float,
        targetGain: Float
    ): Float {
        val vRain = sceneVolumes.getOrElse(AmbientScene.RAIN.ordinal) { 0f }
        val vFire = sceneVolumes.getOrElse(AmbientScene.FIREPLACE.ordinal) { 0f }
        val vWind = sceneVolumes.getOrElse(AmbientScene.FOREST_WIND.ordinal) { 0f }
        val vOcean = sceneVolumes.getOrElse(AmbientScene.OCEAN_WAVES.ordinal) { 0f }
        val vStudy = sceneVolumes.getOrElse(AmbientScene.STUDY_BROWN.ordinal) { 0f }

        val needPink = vRain > 0.01f || vWind > 0.01f || vOcean > 0.01f
        val gainStep = (targetGain - currentGain) / frames.coerceAtLeast(1)
        var gain = currentGain
        val twoPiOverSr = (2.0 * PI) / sampleRate.toDouble()

        for (i in 0 until frames) {
            gain += gainStep
            val wL = nextWhite()
            val wR = nextWhite()
            val pL = if (needPink) nextPink(pinkL, wL) else 0f
            val pR = if (needPink) nextPink(pinkR, wR) else 0f

            var mixL = 0f
            var mixR = 0f

            // 1. 深夜细雨：柔和滤波粉红底雨 + 稀疏清脆雨滴
            if (vRain > 0.01f) {
                rainLpL += 0.19f * (pL - rainLpL)
                rainLpR += 0.19f * (pR - rainLpR)
                if (dropEnvL < 0.002f && rng.nextFloat() < 0.00018f) {
                    dropEnvL = 0.20f + rng.nextFloat() * 0.22f
                    dropFreqL = 920f + rng.nextFloat() * 980f
                    dropPhaseL = 0f
                }
                if (dropEnvR < 0.002f && rng.nextFloat() < 0.00018f) {
                    dropEnvR = 0.20f + rng.nextFloat() * 0.22f
                    dropFreqR = 920f + rng.nextFloat() * 980f
                    dropPhaseR = 0f
                }
                val dL = if (dropEnvL > 0.001f) {
                    dropPhaseL += (twoPiOverSr * dropFreqL).toFloat()
                    dropEnvL *= 0.9965f
                    sin(dropPhaseL) * dropEnvL * 0.35f
                } else 0f
                val dR = if (dropEnvR > 0.001f) {
                    dropPhaseR += (twoPiOverSr * dropFreqR).toFloat()
                    dropEnvR *= 0.9965f
                    sin(dropPhaseR) * dropEnvR * 0.35f
                } else 0f
                mixL += (rainLpL * 0.85f + dL) * vRain
                mixR += (rainLpR * 0.85f + dR) * vRain
            }

            // 2. 壁炉柴火：低沉暖流 + 偶发木柴清脆噼啪声
            if (vFire > 0.01f) {
                fireBrownL = (fireBrownL * 0.985f + wL * 0.052f).coerceIn(-1f, 1f)
                fireBrownR = (fireBrownR * 0.985f + wR * 0.052f).coerceIn(-1f, 1f)
                if (crackleEnvL < 0.005f && rng.nextFloat() < 0.00032f) {
                    crackleEnvL = 0.35f + rng.nextFloat() * 0.55f
                }
                if (crackleEnvR < 0.005f && rng.nextFloat() < 0.00032f) {
                    crackleEnvR = 0.35f + rng.nextFloat() * 0.55f
                }
                val cL = if (crackleEnvL > 0.002f) {
                    crackleEnvL *= 0.972f
                    wL * crackleEnvL * 0.45f
                } else 0f
                val cR = if (crackleEnvR > 0.002f) {
                    crackleEnvR *= 0.972f
                    wR * crackleEnvR * 0.45f
                } else 0f
                mixL += (fireBrownL * 0.72f + cL) * vFire
                mixR += (fireBrownR * 0.72f + cR) * vFire
            }

            // 3. 林间清风：双声道相位错开的慢速呼吸风声
            if (vWind > 0.01f) {
                windLfoPhase += twoPiOverSr * 0.14
                if (windLfoPhase > 2.0 * PI) windLfoPhase -= 2.0 * PI
                val modL = (0.45 + 0.55 * (0.5 + 0.5 * sin(windLfoPhase))).toFloat()
                val modR = (0.45 + 0.55 * (0.5 + 0.5 * cos(windLfoPhase * 0.92))).toFloat()
                val cutL = 0.045f + 0.075f * modL
                val cutR = 0.045f + 0.075f * modR
                windLpL += cutL * (pL - windLpL)
                windHpL += 0.008f * (windLpL - windHpL)
                windLpR += cutR * (pR - windLpR)
                windHpR += 0.008f * (windLpR - windHpR)
                mixL += (windLpL - windHpL) * (1.25f * modL) * vWind
                mixR += (windLpR - windHpR) * (1.25f * modR) * vWind
            }

            // 4. 静谧海浪：~8.8 秒潮汐涌起回落包络
            if (vOcean > 0.01f) {
                oceanPhase += twoPiOverSr * 0.114
                if (oceanPhase > 2.0 * PI) oceanPhase -= 2.0 * PI
                val wave = (0.5 - 0.5 * cos(oceanPhase)).toFloat()
                val surf = wave * wave
                val cut = 0.05f + 0.24f * surf
                oceanLpL += cut * (pL - oceanLpL)
                oceanLpR += cut * (pR - oceanLpR)
                val amp = 0.30f + 0.85f * surf
                mixL += oceanLpL * amp * vOcean
                mixR += oceanLpR * amp * vOcean
            }

            // 5. 书房棕噪：丝绒般深沉低频底噪
            if (vStudy > 0.01f) {
                studyBrownL = (studyBrownL * 0.990f + wL * 0.036f).coerceIn(-1f, 1f)
                studyBrownR = (studyBrownR * 0.990f + wR * 0.036f).coerceIn(-1f, 1f)
                mixL += studyBrownL * 0.82f * vStudy
                mixR += studyBrownR * 0.82f * vStudy
            }

            // 软限幅防多轨叠加削波失真
            val finalL = tanh((mixL * gain).toDouble()).toFloat()
            val finalR = tanh((mixR * gain).toDouble()).toFloat()
            outPcm[i * 2] = (finalL * 29000f).toInt().coerceIn(-32767, 32767).toShort()
            outPcm[i * 2 + 1] = (finalR * 29000f).toInt().coerceIn(-32767, 32767).toShort()
        }
        return targetGain
    }
}
