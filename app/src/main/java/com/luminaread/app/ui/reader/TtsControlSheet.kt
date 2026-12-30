package com.luminaread.app.ui.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import com.luminaread.app.ui.glass.AccentGlazeTokens
import com.luminaread.app.ui.glass.GlassDockedEdge
import com.luminaread.app.ui.glass.GlassPill
import com.luminaread.app.ui.glass.GlassSlidingPillRow
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.glass.luminaTierShape
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.rememberSemanticColors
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
    val semanticColors = rememberSemanticColors(palette)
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

    val rawTopInset = com.luminaread.app.ui.glass.resolveReaderOverlayTopInsetDp(
        statusBarMode = config.statusBarMode,
        extendIntoCutout = config.extendIntoCutout,
        statusBarTopDp = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding(),
        cutoutTopDp = WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
    )
    val topBarInset = 0.dp
    val cardCorner = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle)
    val islandShape = remember(config.cornerRadiusStyle) { luminaTierShape(GlassTier.CARD, config.cornerRadiusStyle) }
    val pickerBoxShape = remember(cardCorner) { luminaShape(cardCorner.coerceAtMost(12.dp)) }
    val errorBoxShape = remember(cardCorner) { luminaShape((cardCorner - 4.dp).coerceIn(6.dp, 12.dp)) }
    val rowChipShape = remember(cardCorner) { luminaShape((cardCorner - 6.dp).coerceIn(5.dp, 10.dp)) }
    val roleTagShape = remember(cardCorner) { luminaShape((cardCorner * 0.42f).coerceIn(4.dp, 7.dp)) }
    val activeGlaze = remember(palette.accent, palette.isDark, config.glassMode, config.eInkFastMode) {
        AccentGlazeTokens.saturated(palette.accent, palette.isDark, config)
    }

    val safeBottomInset = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    val panelBody: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = 18.dp,
                    end = 18.dp,
                    top = if (layout.isExpanded) topBarInset + 14.dp else 10.dp,
                    bottom = if (layout.isExpanded) 14.dp else safeBottomInset + 14.dp
                )
        ) {
            if (!layout.isExpanded) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 10.dp)
                        .width(38.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(palette.textSecondary.copy(alpha = 0.28f))
                )
            }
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
                    .clip(islandShape)
                    .background(palette.surfaceVariant.copy(alpha = 0.44f))
                    .border(0.5.dp, palette.divider, islandShape)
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
                                .clip(roleTagShape)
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
                            .then(
                                if (activeGlaze.shadowElevation > 0.dp) {
                                    Modifier.shadow(
                                        elevation = activeGlaze.shadowElevation,
                                        shape = CircleShape,
                                        clip = false,
                                        ambientColor = activeGlaze.ambientShadowColor,
                                        spotColor = activeGlaze.spotShadowColor
                                    )
                                } else Modifier
                            )
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(activeGlaze.fillBrush)
                            .background(activeGlaze.specularBrush)
                            .border(0.85.dp, activeGlaze.borderBrush, CircleShape)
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
                                color = activeGlaze.contentColor
                            )
                        } else {
                            Icon(
                                imageVector = if (ttsState.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                contentDescription = if (ttsState.isPlaying) "暂停" else "播放",
                                tint = activeGlaze.contentColor,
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
                    com.luminaread.app.ui.components.LuminaThinSlider(
                        value = mediaVolume.toFloat(),
                        onValueChange = { raw ->
                            val next = raw.roundToInt().coerceIn(0, maxMediaVolume)
                            mediaVolume = next
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                        },
                        valueRange = 0f..maxMediaVolume.toFloat(),
                        modifier = Modifier.weight(1f)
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
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (active) LocalContentColor.current else palette.textPrimary,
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
                            .clip(errorBoxShape)
                            .background(semanticColors.danger.copy(alpha = 0.12f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.labelSmall,
                            color = semanticColors.danger,
                            modifier = Modifier.weight(1f),
                            maxLines = 2
                        )
                        TextButton(onClick = {
                            applyConfig(config.copy(ttsEngineType = TtsEngineType.SYSTEM_LOCAL))
                            onShowMessage("已切至系统引擎并继续朗读")
                            if (!ttsState.isPlaying) {
                                onStartOrTogglePlayback()
                            }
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
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(horizontal = 4.dp, vertical = 7.dp)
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
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(horizontal = 4.dp, vertical = 7.dp)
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
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .padding(horizontal = 4.dp, vertical = 7.dp)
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
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (showSentencePicker) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (showSentencePicker) LocalContentColor.current else palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(horizontal = 4.dp, vertical = 7.dp)
                            )
                        }
                    }

                    if (showSentencePicker) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(pickerBoxShape)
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
                            com.luminaread.app.ui.components.LuminaThinSlider(
                                value = pickedSentenceIdx.toFloat(),
                                onValueChange = { pickedSentenceIdx = it.roundToInt().coerceIn(0, previewSentences.lastIndex) },
                                valueRange = 0f..previewSentences.lastIndex.coerceAtLeast(1).toFloat(),
                                modifier = Modifier.fillMaxWidth()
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
                                        .clip(rowChipShape)
                                        .background(if (isPlayingThis || isPicked) palette.accent.copy(alpha = 0.14f) else Color.Transparent)
                                        .luminaPressable(pressedScale = 0.985f) {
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
                        onSelectProfile = { id -> applyConfig(config.copy(ttsActiveCustomProfileId = id)) },
                        onDeleteProfile = { id ->
                            val updated = customProfiles.filterNot { it.id == id }
                            applyConfig(
                                config.copy(
                                    ttsCustomProfilesJson = encodeCustomTtsProfiles(updated),
                                    ttsActiveCustomProfileId = updated.firstOrNull()?.id.orEmpty()
                                )
                            )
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

                // 定时关闭（完整覆盖倒计时区间 + 标题行直显剩余分钟，绝不倒数 1 分钟就全部灭灯）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Timer, null, tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "定时关闭",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    val timerHint = when {
                        ttsState.sleepAfterChapter -> "本章结束自动停"
                        ttsState.sleepTimerMinutesRemaining != null -> "剩余 ${ttsState.sleepTimerMinutesRemaining} 分钟"
                        else -> ""
                    }
                    if (timerHint.isNotEmpty()) {
                        Text(
                            text = timerHint,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = palette.accent
                        )
                    }
                }
                val timers = listOf(
                    Triple(null, false, "关闭"),
                    Triple(15, false, "15 分"),
                    Triple(30, false, "30 分"),
                    Triple(60, false, "60 分"),
                    Triple(null, true, "本章结束")
                )
                val remMins = ttsState.sleepTimerMinutesRemaining
                val selectedTimerKey = when {
                    ttsState.sleepAfterChapter -> "after_ch"
                    remMins == null -> "off"
                    remMins <= 15 -> "m:15"
                    remMins <= 30 -> "m:30"
                    else -> "m:60"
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
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 88.dp.toPx() }
    LaunchedEffect(visible) {
        if (visible) sheetDragY.snapTo(0f)
    }

    // 双层动画：遮罩淡入淡出 + 听书面板右侧（宽屏）/底部（手机）弹簧滑入与完整退场滑出
    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = LuminaMotion.scrimEnter(config),
            exit = LuminaMotion.scrimExit(config)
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

        AnimatedVisibility(
            visible = visible,
            enter = LuminaMotion.sheetSlideEnter(fromEnd = layout.isExpanded, config = config),
            exit = LuminaMotion.sheetSlideExit(toEnd = layout.isExpanded, config = config),
            modifier = Modifier.align(if (layout.isExpanded) Alignment.CenterEnd else Alignment.BottomCenter)
        ) {
            val safeEndInset = if (layout.isExpanded) {
                maxOf(
                    WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
                    WindowInsets.displayCutout.asPaddingValues().calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr)
                )
            } else 0.dp
            GlassSurface(
                tier = GlassTier.SHEET,
                dockedEdge = if (layout.isExpanded) null else GlassDockedEdge.BOTTOM,
                modifier = (if (layout.isExpanded) {
                    Modifier
                        .padding(
                            top = rawTopInset + 12.dp,
                            end = safeEndInset + 14.dp,
                            bottom = safeBottomInset + 12.dp
                        )
                        .width(400.dp)
                        .fillMaxHeight()
                } else {
                    Modifier
                        .fillMaxWidth()
                        .widthIn(max = 560.dp)
                        .fillMaxHeight(0.78f)
                        .offset { IntOffset(0, sheetDragY.value.coerceAtLeast(0f).roundToInt()) }
                        .pointerInput(dismissThresholdPx, config) {
                            detectVerticalDragGestures(
                                onDragCancel = {
                                    scope.launch {
                                        sheetDragY.animateTo(0f, LuminaMotion.spatialSpring(config))
                                    }
                                },
                                onDragEnd = {
                                    if (sheetDragY.value > dismissThresholdPx) {
                                        onDismiss()
                                    } else {
                                        scope.launch {
                                            sheetDragY.animateTo(0f, LuminaMotion.spatialSpring(config))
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
                Box(modifier = Modifier.fillMaxSize()) {
                    panelBody()
                }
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
