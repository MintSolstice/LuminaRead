package com.luminaread.app.ui.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import android.content.Context
import android.media.AudioManager
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminaread.app.core.tts.ExternalTtsPresetTemplate
import com.luminaread.app.core.tts.SystemTtsEngineInfo
import com.luminaread.app.core.tts.SystemTtsVoiceInfo
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.TtsEngineType
import com.luminaread.app.ui.adaptive.LocalWindowLayoutState
import com.luminaread.app.ui.glass.GlassPill
import com.luminaread.app.ui.glass.GlassSlidingPillRow
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.viewmodel.AppServices
import kotlinx.coroutines.launch

/**
 * 四轨有声听书液态玻璃控制浮层（阅读页快捷控制，引擎/音色配置复用 TtsSettingsSections）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TtsControlSheet(
    visible: Boolean = true,
    config: ReaderConfig,
    onUpdateGlobalConfig: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onStartOrTogglePlayback: () -> Unit,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit,
    chapterTitle: String = "",
    chapterPlainText: String = "",
    currentPageCharOffset: Int = 0,
    onStartFromOffset: ((Int) -> Unit)? = null,
    onStartFromSentenceIndex: ((Int) -> Unit)? = null,
    onEnterTapPickMode: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val layout = LocalWindowLayoutState.current
    val palette = LocalReaderPalette.current
    val scope = rememberCoroutineScope()
    val ttsManager = remember(context) { AppServices.get(context).ttsManager }
    val ttsState by ttsManager.state.collectAsStateWithLifecycle()
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxMediaVolume = remember(audioManager) { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var mediaVolume by remember {
        mutableStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))
    }
    // 仅面板可见时监听外部物理音量键实时同步媒体音量滑条，面板收起后零后台监听开销
    androidx.compose.runtime.DisposableEffect(context, visible) {
        if (!visible) return@DisposableEffect onDispose {}
        mediaVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: android.content.Intent?) {
                if (intent?.action == "android.media.VOLUME_CHANGED_ACTION") {
                    mediaVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                }
            }
        }
        val filter = android.content.IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        androidx.core.content.ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    var systemEngines by remember { mutableStateOf<List<SystemTtsEngineInfo>>(emptyList()) }
    var systemVoices by remember { mutableStateOf<List<SystemTtsVoiceInfo>>(emptyList()) }
    var showAddProfileDialog by remember { mutableStateOf(false) }
    var pendingPresetTemplate by remember { mutableStateOf<ExternalTtsPresetTemplate?>(null) }
    var showImportJsonDialog by remember { mutableStateOf(false) }
    var isTestingProfile by remember { mutableStateOf(false) }
    var previewingKey by remember { mutableStateOf<String?>(null) }
    var showSentencePicker by remember { mutableStateOf(false) }

    val applyConfig: (ReaderConfig) -> Unit = remember(onUpdateGlobalConfig, ttsManager) {
        { next ->
            onUpdateGlobalConfig { next }
            ttsManager.updateConfig(next)
        }
    }

    val isMultiRoleUi = config.ttsEngineType == TtsEngineType.EDGE_NEURAL && config.ttsMultiRoleEnabled
    val previewSentences = remember(chapterPlainText, isMultiRoleUi) {
        if (chapterPlainText.isBlank()) emptyList() else ttsManager.previewSentences(chapterPlainText, isMultiRoleUi)
    }
    val currentPageSentenceIdx = remember(previewSentences, currentPageCharOffset) {
        if (previewSentences.isEmpty()) 0
        else previewSentences.indexOfFirst { it.endOffset > currentPageCharOffset }.takeIf { it >= 0 } ?: 0
    }
    var pickedSentenceIdx by remember(previewSentences.size, currentPageSentenceIdx) {
        mutableStateOf(currentPageSentenceIdx)
    }

    val customProfiles = remember(config.ttsCustomProfilesJson) {
        decodeCustomTtsProfiles(config.ttsCustomProfilesJson)
    }

    LaunchedEffect(config.ttsEngineType, config.ttsSystemEnginePkg) {
        if (config.ttsEngineType == TtsEngineType.SYSTEM_LOCAL) {
            systemEngines = ttsManager.listSystemEngines()
            systemVoices = runCatching { ttsManager.listSystemVoices(config.ttsSystemEnginePkg) }.getOrDefault(emptyList())
        }
    }

    val topBarInset = if (layout.isExpanded) {
        maxOf(
            WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding(),
            WindowInsets.displayCutout.asPaddingValues().calculateTopPadding(),
            WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
        )
    } else 0.dp

    val panelBody: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 18.dp, end = 18.dp, top = topBarInset + 14.dp, bottom = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.Headphones, null, tint = palette.accent, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "有声听书",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Outlined.Close, "关闭", tint = palette.textSecondary)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 播放控制主岛（纯半透明容器，避免在 SHEET GlassSurface 内嵌套 GlassSurface）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.surfaceVariant.copy(alpha = 0.44f))
                    .border(0.5.dp, palette.divider, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val sentencePreview = ttsState.currentSentenceText.ifBlank { "准备就绪，点击播放开始听书" }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isMultiRoleUi && ttsState.currentSentenceText.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(palette.accent.copy(alpha = 0.16f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = ttsState.currentRole.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accent
                            )
                        }
                    }
                    Text(
                        text = sentencePreview,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { ttsManager.prevSentence() }) {
                        Icon(Icons.Outlined.SkipPrevious, "上一句", tint = palette.textPrimary)
                    }
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(palette.accent)
                            .luminaPressable {
                                if (ttsState.isPlaying) ttsManager.pause()
                                else onStartOrTogglePlayback()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (ttsState.isSynthesizing && !ttsState.isPlaying) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp,
                                color = ReaderThemes.contrastTextOn(palette.accent)
                            )
                        } else {
                            Icon(
                                imageVector = if (ttsState.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                contentDescription = if (ttsState.isPlaying) "暂停" else "播放",
                                tint = ReaderThemes.contrastTextOn(palette.accent),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    IconButton(onClick = { ttsManager.nextSentence() }) {
                        Icon(Icons.Outlined.SkipNext, "下一句", tint = palette.textPrimary)
                    }
                    IconButton(onClick = { ttsManager.stop() }) {
                        Icon(Icons.Outlined.Stop, "停止", tint = palette.textSecondary)
                    }
                }

                // 快捷媒体音量条 + 语速胶囊（听书期间物理音量键自动归还系统调节音量）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                        contentDescription = "媒体音量",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Slider(
                        value = mediaVolume.toFloat(),
                        onValueChange = { raw ->
                            val next = raw.toInt().coerceIn(0, maxMediaVolume)
                            mediaVolume = next
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                        },
                        valueRange = 0f..maxMediaVolume.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = palette.accent,
                            activeTrackColor = palette.accent
                        ),
                        modifier = Modifier.weight(1f).height(26.dp)
                    )
                    Text(
                        text = "${((mediaVolume * 100f) / maxMediaVolume).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                }

                val quickRates = listOf(0.8f, 1.0f, 1.25f, 1.5f, 2.0f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickRates.forEach { rate ->
                        val active = kotlin.math.abs(config.ttsSpeechRate - rate) < 0.04f
                        GlassPill(
                            selected = active,
                            modifier = Modifier
                                .weight(1f)
                                .luminaPressable { applyConfig(config.copy(ttsSpeechRate = rate)) }
                        ) {
                            Text(
                                text = if (rate == 1.0f) "1.0x" else if (rate == 2.0f) "2.0x" else "${rate}x",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) palette.accent else palette.textPrimary,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(vertical = 5.dp)
                            )
                        }
                    }
                }

                // 错误提示 + 一键切换离线 AI / 系统引擎
                ttsState.errorMessage?.let { err ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFB84C4C).copy(alpha = 0.12f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFB84C4C),
                            modifier = Modifier.weight(1f),
                            maxLines = 2
                        )
                        TextButton(onClick = {
                            applyConfig(config.copy(ttsEngineType = TtsEngineType.SYSTEM_LOCAL))
                            onShowMessage("已切至系统引擎")
                        }) {
                            Text("切系统", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 朗读起点快捷控制（仅当处于阅读页且存在本章文本时显示）
            if (previewSentences.isNotEmpty() && (onStartFromOffset != null || onStartFromSentenceIndex != null)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GlassPill(
                            selected = false,
                            modifier = Modifier
                                .weight(1f)
                                .luminaPressable { onStartFromOffset?.invoke(currentPageCharOffset) }
                        ) {
                            Text(
                                text = "当前页",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.accent,
                                maxLines = 1,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(vertical = 7.dp)
                            )
                        }
                        GlassPill(
                            selected = false,
                            modifier = Modifier
                                .weight(1f)
                                .luminaPressable { onStartFromOffset?.invoke(0) }
                        ) {
                            Text(
                                text = "章开头",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.textPrimary,
                                maxLines = 1,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(vertical = 7.dp)
                            )
                        }
                        if (onEnterTapPickMode != null) {
                            GlassPill(
                                selected = false,
                                modifier = Modifier
                                    .weight(1f)
                                    .luminaPressable { onEnterTapPickMode() }
                            ) {
                                Text(
                                    text = "点文选句",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.accent,
                                    maxLines = 1,
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .padding(vertical = 7.dp)
                                )
                            }
                        }
                        GlassPill(
                            selected = showSentencePicker,
                            modifier = Modifier
                                .weight(1f)
                                .luminaPressable { showSentencePicker = !showSentencePicker }
                        ) {
                            Text(
                                text = if (showSentencePicker) "收起" else "列表选句",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (showSentencePicker) palette.accent else palette.textPrimary,
                                maxLines = 1,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(vertical = 7.dp)
                            )
                        }
                    }

                    if (showSentencePicker) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.surfaceVariant.copy(alpha = 0.45f))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = chapterTitle.ifBlank { "本章句子" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${pickedSentenceIdx + 1} / ${previewSentences.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.accent
                                )
                            }
                            Slider(
                                value = pickedSentenceIdx.toFloat(),
                                onValueChange = { pickedSentenceIdx = it.toInt().coerceIn(0, previewSentences.lastIndex) },
                                valueRange = 0f..previewSentences.lastIndex.coerceAtLeast(1).toFloat(),
                                colors = SliderDefaults.colors(thumbColor = palette.accent, activeTrackColor = palette.accent)
                            )
                            val startIdx = (pickedSentenceIdx - 1).coerceAtLeast(0)
                            val endIdx = (pickedSentenceIdx + 2).coerceAtMost(previewSentences.lastIndex)
                            for (i in startIdx..endIdx) {
                                val s = previewSentences[i]
                                val isPlayingThis = ttsState.isPlaying && ttsState.sentenceIndex == s.index
                                val isPageStart = s.index == currentPageSentenceIdx
                                val isPicked = i == pickedSentenceIdx
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isPlayingThis || isPicked) palette.accent.copy(alpha = 0.14f) else Color.Transparent)
                                        .clickable {
                                            pickedSentenceIdx = i
                                            onStartFromSentenceIndex?.invoke(s.index)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = s.text,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isPlayingThis || isPicked) palette.accent else palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (isPlayingThis) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("正在听", style = MaterialTheme.typography.labelSmall, color = palette.accent)
                                    } else if (isPageStart) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("当前页", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }

            TtsEngineSelectorRow(
                config = config,
                onSelectEngine = { type -> applyConfig(config.copy(ttsEngineType = type)) }
            )

            Spacer(modifier = Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (config.ttsEngineType) {
                    TtsEngineType.EDGE_NEURAL -> TtsEdgeConfigSection(
                        config = config,
                        ttsManager = ttsManager,
                        previewingKey = previewingKey,
                        onPreviewKeyChange = { previewingKey = it },
                        onApplyConfig = applyConfig,
                        onShowMessage = onShowMessage
                    )

                    TtsEngineType.SYSTEM_LOCAL -> TtsSystemConfigSection(
                        config = config,
                        systemEngines = systemEngines,
                        systemVoices = systemVoices,
                        onApplyConfig = applyConfig
                    )

                    TtsEngineType.CUSTOM_HTTP -> TtsCustomHttpConfigSection(
                        config = config,
                        customProfiles = customProfiles,
                        isTestingProfile = isTestingProfile,
                        onTestProfile = { profile ->
                            scope.launch {
                                isTestingProfile = true
                                val res = ttsManager.testCustomProfile(profile, "你好，这是 LuminaRead 试听语音。", config.ttsSpeechRate, config.ttsPitch)
                                isTestingProfile = false
                                res.onSuccess { onShowMessage("试听成功") }
                                    .onFailure { onShowMessage("试听失败：${it.message}") }
                            }
                        },
                        onSelectProfile = { id -> onUpdateGlobalConfig { it.copy(ttsActiveCustomProfileId = id) } },
                        onDeleteProfile = { id ->
                            val updated = customProfiles.filterNot { it.id == id }
                            onUpdateGlobalConfig {
                                it.copy(
                                    ttsCustomProfilesJson = encodeCustomTtsProfiles(updated),
                                    ttsActiveCustomProfileId = updated.firstOrNull()?.id.orEmpty()
                                )
                            }
                        },
                        onOpenAddDialog = { tpl ->
                            pendingPresetTemplate = tpl
                            showAddProfileDialog = true
                        },
                        onOpenImportDialog = { showImportJsonDialog = true }
                    )
                }

                HorizontalDivider(color = palette.divider)

                TtsPlaybackParamsSection(
                    config = config,
                    onApplyConfig = applyConfig
                )

                // 定时关闭
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Timer, null, tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("定时关闭", style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                }
                val timers = listOf(
                    Triple(null, false, "关闭"),
                    Triple(15, false, "15 分"),
                    Triple(30, false, "30 分"),
                    Triple(60, false, "60 分"),
                    Triple(null, true, "本章结束")
                )
                val selectedTimerKey = when {
                    ttsState.sleepAfterChapter -> "after_ch"
                    ttsState.sleepTimerMinutesRemaining != null -> "m:${ttsState.sleepTimerMinutesRemaining}"
                    else -> "off"
                }
                GlassSlidingPillRow(
                    options = timers.map { (mins, afterCh, label) ->
                        val key = when {
                            afterCh -> "after_ch"
                            mins != null -> "m:$mins"
                            else -> "off"
                        }
                        key to label
                    },
                    selected = selectedTimerKey,
                    onSelect = { key ->
                        val match = timers.firstOrNull { (mins, afterCh, _) ->
                            val k = when {
                                afterCh -> "after_ch"
                                mins != null -> "m:$mins"
                                else -> "off"
                            }
                            k == key
                        } ?: return@GlassSlidingPillRow
                        ttsManager.setSleepTimer(match.first, match.second)
                        onShowMessage("定时：${match.third}")
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    val sheetDragY = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        if (visible) sheetDragY.snapTo(0f)
    }
    val sheetFadeMs = com.luminaread.app.ui.glass.LuminaMotion.durationMs(
        com.luminaread.app.ui.glass.LuminaMotion.QUICK_MS,
        config
    )

    // 双层动画：遮罩淡入淡出 + 听书面板右侧（宽屏）/底部（手机）弹簧滑入与完整退场滑出
    Box(modifier = Modifier.fillMaxSize()) {
        androidx.compose.animation.AnimatedVisibility(
            visible = visible,
            enter = androidx.compose.animation.fadeIn(
                if (sheetFadeMs <= 0) androidx.compose.animation.core.snap()
                else androidx.compose.animation.core.tween(sheetFadeMs, easing = com.luminaread.app.ui.glass.LuminaMotion.StandardEasing)
            ),
            exit = androidx.compose.animation.fadeOut(
                if (sheetFadeMs <= 0) androidx.compose.animation.core.snap()
                else androidx.compose.animation.core.tween(sheetFadeMs, easing = com.luminaread.app.ui.glass.LuminaMotion.StandardEasing)
            )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.22f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = visible,
            enter = if (layout.isExpanded) {
                androidx.compose.animation.slideInHorizontally(
                    com.luminaread.app.ui.glass.LuminaMotion.intOffsetSpring(config)
                ) { it }
            } else {
                androidx.compose.animation.slideInVertically(
                    com.luminaread.app.ui.glass.LuminaMotion.intOffsetSpring(config)
                ) { it }
            },
            exit = if (layout.isExpanded) {
                androidx.compose.animation.slideOutHorizontally(
                    if (sheetFadeMs <= 0) androidx.compose.animation.core.snap()
                    else androidx.compose.animation.core.tween(sheetFadeMs, easing = com.luminaread.app.ui.glass.LuminaMotion.StandardEasing)
                ) { it }
            } else {
                androidx.compose.animation.slideOutVertically(
                    if (sheetFadeMs <= 0) androidx.compose.animation.core.snap()
                    else androidx.compose.animation.core.tween(sheetFadeMs, easing = com.luminaread.app.ui.glass.LuminaMotion.StandardEasing)
                ) { it }
            },
            modifier = Modifier.align(if (layout.isExpanded) Alignment.CenterEnd else Alignment.BottomCenter)
        ) {
            GlassSurface(
                tier = GlassTier.SHEET,
                shape = if (layout.isExpanded) {
                    RoundedCornerShape(topStart = 26.dp, bottomStart = 26.dp)
                } else {
                    RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
                },
                modifier = (if (layout.isExpanded) {
                    Modifier
                        .width(380.dp)
                        .fillMaxHeight()
                } else {
                    Modifier
                        .fillMaxWidth()
                        .widthIn(max = 560.dp)
                        .fillMaxHeight(0.78f)
                        .offset { IntOffset(0, sheetDragY.value.coerceAtLeast(0f).roundToInt()) }
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragCancel = {
                                    scope.launch {
                                        sheetDragY.animateTo(0f, spring(dampingRatio = 0.84f, stiffness = 420f))
                                    }
                                },
                                onDragEnd = {
                                    if (sheetDragY.value > 180f) {
                                        onDismiss()
                                    } else {
                                        scope.launch {
                                            sheetDragY.animateTo(0f, spring(dampingRatio = 0.84f, stiffness = 420f))
                                        }
                                    }
                                },
                                onVerticalDrag = { _, dragAmount ->
                                    val next = (sheetDragY.value + dragAmount).coerceAtLeast(0f)
                                    scope.launch { sheetDragY.snapTo(next) }
                                }
                            )
                        }
                }).clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
            ) {
                panelBody()
            }
        }
    }

    TtsCustomProfileDialogs(
        showAddDialog = showAddProfileDialog,
        initialTemplate = pendingPresetTemplate,
        showImportDialog = showImportJsonDialog,
        customProfiles = customProfiles,
        onUpdateGlobalConfig = onUpdateGlobalConfig,
        onShowMessage = onShowMessage,
        onDismissAdd = {
            showAddProfileDialog = false
            pendingPresetTemplate = null
        },
        onDismissImport = { showImportJsonDialog = false }
    )
}
