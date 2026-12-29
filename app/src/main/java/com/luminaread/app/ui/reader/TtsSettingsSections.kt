package com.luminaread.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.glass.luminaTierShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luminaread.app.core.tts.CustomTtsProfile
import com.luminaread.app.core.tts.EdgeRolePresets
import com.luminaread.app.core.tts.EdgeVoiceCategory
import com.luminaread.app.core.tts.EdgeVoicePresets
import com.luminaread.app.core.tts.ExternalTtsPresetTemplate
import com.luminaread.app.core.tts.ExternalTtsPresetTemplates
import com.luminaread.app.core.tts.SystemTtsEngineInfo
import com.luminaread.app.core.tts.SystemTtsVoiceInfo
import com.luminaread.app.core.tts.TtsPlaybackManager
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.TtsEngineType
import com.luminaread.app.ui.components.LuminaPrimaryButton
import com.luminaread.app.ui.components.LuminaSubCard
import com.luminaread.app.ui.components.SafeSettingsSlider
import com.luminaread.app.ui.glass.GlassPill
import com.luminaread.app.ui.glass.GlassSegmentedControl
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.readableAccentOnGlass
import com.luminaread.app.ui.theme.LocalReaderPalette
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

private val ttsJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

fun decodeCustomTtsProfiles(rawJson: String): List<CustomTtsProfile> =
    runCatching { ttsJson.decodeFromString<List<CustomTtsProfile>>(rawJson) }.getOrDefault(emptyList())

fun encodeCustomTtsProfiles(list: List<CustomTtsProfile>): String =
    runCatching { ttsJson.encodeToString(list) }.getOrDefault("[]")

/**
 * 共享的三轨听书配置组件（供 SettingsScreen 完整摊开与 TtsControlSheet 阅读弹窗共同复用）。
 * 内部严禁嵌套 GlassSurface，保持 Backdrop 有向无环。
 */
@Composable
fun TtsEngineSelectorRow(
    config: ReaderConfig,
    onSelectEngine: (TtsEngineType) -> Unit,
    canInteract: () -> Boolean = { true },
    modifier: Modifier = Modifier
) {
    GlassSegmentedControl(
        options = listOf(
            TtsEngineType.EDGE_NEURAL to "免费神经",
            TtsEngineType.SYSTEM_LOCAL to "系统引擎",
            TtsEngineType.CUSTOM_HTTP to "外置接口"
        ),
        selected = config.ttsEngineType,
        onSelect = { type -> if (canInteract()) onSelectEngine(type) },
        modifier = modifier
    )
}

@Composable
fun TtsEdgeConfigSection(
    config: ReaderConfig,
    ttsManager: TtsPlaybackManager,
    previewingKey: String?,
    onPreviewKeyChange: (String?) -> Unit,
    onApplyConfig: (ReaderConfig) -> Unit,
    onShowMessage: (String) -> Unit,
    canInteract: () -> Boolean = { true }
) {
    val palette = LocalReaderPalette.current
    val scope = rememberCoroutineScope()
    var showCustomRoleVoices by remember { mutableStateOf(false) }
    val activeAccent = remember(palette.accent, palette.isDark) {
        readableAccentOnGlass(palette.accent, palette.isDark)
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { onPreviewKeyChange(null) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "朗读模式",
            style = MaterialTheme.typography.labelLarge,
            color = palette.textPrimary
        )
        GlassSegmentedControl(
            options = listOf(
                false to "单音色",
                true to "多角色剧场"
            ),
            selected = config.ttsMultiRoleEnabled,
            height = 36.dp,
            onSelect = { multi ->
                if (!canInteract()) return@GlassSegmentedControl
                onApplyConfig(config.copy(ttsMultiRoleEnabled = multi))
            }
        )
        if (config.ttsMultiRoleEnabled) {
            Text(
                text = "精选剧场组合（点右侧喇叭试听）",
                style = MaterialTheme.typography.labelLarge,
                color = palette.textPrimary
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EdgeRolePresets.forEach { preset ->
                    val selected = config.ttsRolePresetId == preset.id
                    val pKey = "role:${preset.id}"
                    LuminaSubCard(
                        selected = selected,
                        contentPadding = PaddingValues(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                        onClick = {
                            if (!canInteract()) return@LuminaSubCard
                            onApplyConfig(
                                config.copy(
                                    ttsRolePresetId = preset.id,
                                    ttsNarrationVoice = preset.narrationVoice,
                                    ttsMaleVoice = preset.maleVoice,
                                    ttsFemaleVoice = preset.femaleVoice
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = preset.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) activeAccent else palette.textPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = preset.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary
                                )
                            }
                            PreviewVoiceIconButton(
                                isLoading = previewingKey == pKey,
                                enabled = previewingKey == null,
                                tint = activeAccent,
                                onClick = {
                                    if (!canInteract()) return@PreviewVoiceIconButton
                                    scope.launch {
                                        onPreviewKeyChange(pKey)
                                        try {
                                            val res = ttsManager.previewEdgeVoice(
                                                voice = preset.narrationVoice,
                                                rate = config.ttsSpeechRate,
                                                pitch = config.ttsPitch,
                                                highQuality = config.ttsEdgeHighQuality,
                                                sampleText = "夜色渐深，故事就此展开。"
                                            )
                                            res.onFailure { onShowMessage("试听失败：${it.message}") }
                                        } finally {
                                            onPreviewKeyChange(null)
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }

            // 角色声线微调（在无 express-as 标签下拉开旁白与对话层次）
            val sectionCardShape = remember(config.cornerRadiusStyle) { luminaTierShape(GlassTier.CARD, config.cornerRadiusStyle) }
            val toggleRowShape = remember(config.cornerRadiusStyle) { luminaTierShape(GlassTier.PILL, config.cornerRadiusStyle) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(sectionCardShape)
                    .background(palette.surfaceVariant.copy(alpha = 0.40f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "角色声线微调",
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.textPrimary
                )
                SafeSettingsSlider(
                    label = "对话语速差",
                    value = config.ttsDialogueRateDelta,
                    range = -0.15f..0.15f,
                    step = 0.01f,
                    formatValue = { d ->
                        val pct = (d * 100f).roundToInt()
                        if (pct >= 0) "+$pct%" else "$pct%"
                    },
                    canInteract = canInteract,
                    onValueCommit = { d -> onApplyConfig(config.copy(ttsDialogueRateDelta = d)) }
                )
                SafeSettingsSlider(
                    label = "对话音调层次",
                    value = config.ttsDialoguePitchDelta,
                    range = 0f..0.12f,
                    step = 0.01f,
                    formatValue = { d -> "±${(d * 100f).roundToInt()}%" },
                    canInteract = canInteract,
                    onValueCommit = { d -> onApplyConfig(config.copy(ttsDialoguePitchDelta = d)) }
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(toggleRowShape)
                    .luminaPressable(pressedScale = 0.985f) {
                        if (canInteract()) showCustomRoleVoices = !showCustomRoleVoices
                    }
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("自定义各角色音色", style = MaterialTheme.typography.labelLarge, color = palette.textSecondary)
                Icon(
                    imageVector = if (showCustomRoleVoices) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = palette.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
            if (showCustomRoleVoices) {
                RoleVoicePickerRow(
                    label = "旁白",
                    selectedVoice = config.ttsNarrationVoice,
                    canInteract = canInteract,
                    onSelectVoice = { v -> onApplyConfig(config.copy(ttsRolePresetId = "custom", ttsNarrationVoice = v)) }
                )
                RoleVoicePickerRow(
                    label = "男声对话",
                    selectedVoice = config.ttsMaleVoice,
                    canInteract = canInteract,
                    onSelectVoice = { v -> onApplyConfig(config.copy(ttsRolePresetId = "custom", ttsMaleVoice = v)) }
                )
                RoleVoicePickerRow(
                    label = "女声对话",
                    selectedVoice = config.ttsFemaleVoice,
                    canInteract = canInteract,
                    onSelectVoice = { v -> onApplyConfig(config.copy(ttsRolePresetId = "custom", ttsFemaleVoice = v)) }
                )
            }
        } else {
            EdgeVoiceCategory.entries.forEachIndexed { catIdx, category ->
                val group = EdgeVoicePresets.filter { it.category == category }
                if (group.isNotEmpty()) {
                    Text(
                        text = category.label,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textSecondary,
                        modifier = Modifier.padding(top = if (catIdx == 0) 2.dp else 6.dp, start = 2.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        group.chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                pair.forEach { preset ->
                                    val selected = config.ttsEdgeVoice == preset.shortName
                                    val pKey = "edge:${preset.shortName}"
                                    LuminaSubCard(
                                        selected = selected,
                                        contentPadding = PaddingValues(start = 11.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
                                        onClick = {
                                            if (!canInteract()) return@LuminaSubCard
                                            onApplyConfig(config.copy(ttsEdgeVoice = preset.shortName))
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = preset.displayName,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = if (selected) activeAccent else palette.textPrimary,
                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = preset.styleHint,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = palette.textSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            PreviewVoiceIconButton(
                                                isLoading = previewingKey == pKey,
                                                enabled = previewingKey == null,
                                                tint = activeAccent,
                                                onClick = {
                                                    if (!canInteract()) return@PreviewVoiceIconButton
                                                    scope.launch {
                                                        onPreviewKeyChange(pKey)
                                                        try {
                                                            val res = ttsManager.previewEdgeVoice(
                                                                voice = preset.shortName,
                                                                rate = config.ttsSpeechRate,
                                                                pitch = config.ttsPitch,
                                                                highQuality = config.ttsEdgeHighQuality
                                                            )
                                                            res.onFailure { onShowMessage("试听失败：${it.message}") }
                                                        } finally {
                                                            onPreviewKeyChange(null)
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = palette.divider.copy(alpha = 0.6f))
        Text(
            text = "高清与连贯优化",
            style = MaterialTheme.typography.labelLarge,
            color = palette.textPrimary
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("高清音质（96k）", style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                Text("人声更通透饱满，略微增加流量消耗", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
            }
            com.luminaread.app.ui.components.LuminaSwitch(
                checked = config.ttsEdgeHighQuality,
                onCheckedChange = { enabled ->
                    if (canInteract()) onApplyConfig(config.copy(ttsEdgeHighQuality = enabled))
                }
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("整段连贯朗读", style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                Text("语调更自然连贯，并保持精准逐句高亮", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
            }
            com.luminaread.app.ui.components.LuminaSwitch(
                checked = config.ttsEdgeContextBatching,
                onCheckedChange = { enabled ->
                    if (canInteract()) onApplyConfig(config.copy(ttsEdgeContextBatching = enabled))
                }
            )
        }
    }
}

@Composable
fun TtsSystemConfigSection(
    config: ReaderConfig,
    systemEngines: List<SystemTtsEngineInfo>,
    systemVoices: List<SystemTtsVoiceInfo>,
    onApplyConfig: (ReaderConfig) -> Unit,
    canInteract: () -> Boolean = { true }
) {
    val palette = LocalReaderPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("已安装引擎", style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
        if (systemEngines.isEmpty()) {
            Text("未检测到第三方引擎，将使用系统默认（也可安装 MultiTTS 等外部引擎）", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
        } else {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                systemEngines.forEach { eng ->
                    val selected = config.ttsSystemEnginePkg == eng.packageName
                    GlassPill(
                        selected = selected,
                        modifier = Modifier.luminaPressable {
                            if (!canInteract()) return@luminaPressable
                            onApplyConfig(config.copy(ttsSystemEnginePkg = eng.packageName, ttsSystemVoiceName = ""))
                        }
                    ) {
                        Text(
                            text = eng.label,
                            color = if (selected) LocalContentColor.current else palette.textPrimary,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }
        if (systemVoices.isNotEmpty()) {
            Text("语音包", style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                systemVoices.take(20).forEach { v ->
                    val selected = config.ttsSystemVoiceName == v.name
                    GlassPill(
                        selected = selected,
                        modifier = Modifier.luminaPressable {
                            if (!canInteract()) return@luminaPressable
                            onApplyConfig(config.copy(ttsSystemVoiceName = v.name))
                        }
                    ) {
                        Text(
                            text = "${v.locale} · ${v.name.takeLast(10)}",
                            color = if (selected) LocalContentColor.current else palette.textPrimary,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TtsCustomHttpConfigSection(
    config: ReaderConfig,
    customProfiles: List<CustomTtsProfile>,
    isTestingProfile: Boolean,
    onTestProfile: (CustomTtsProfile) -> Unit,
    onSelectProfile: (String) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onOpenAddDialog: (ExternalTtsPresetTemplate?) -> Unit,
    onOpenImportDialog: () -> Unit,
    canInteract: () -> Boolean = { true }
) {
    val palette = LocalReaderPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("大模型 TTS 一键预设", style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
        val presetCardShape = remember(config.cornerRadiusStyle) { luminaTierShape(GlassTier.CARD, config.cornerRadiusStyle) }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ExternalTtsPresetTemplates.forEach { tpl ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(presetCardShape)
                        .background(palette.surfaceVariant.copy(alpha = 0.42f))
                        .border(0.5.dp, palette.divider, presetCardShape)
                        .luminaPressable {
                            if (canInteract()) onOpenAddDialog(tpl)
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tpl.title,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = tpl.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "填入配置",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.accent,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        HorizontalDivider(color = palette.divider.copy(alpha = 0.6f))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("已保存接口", style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
            Row {
                TextButton(onClick = { if (canInteract()) onOpenImportDialog() }) { Text("导入 JSON") }
                TextButton(onClick = { if (canInteract()) onOpenAddDialog(null) }) {
                    Icon(Icons.Outlined.Add, null, modifier = Modifier.size(16.dp))
                    Text("自定义")
                }
            }
        }
        if (customProfiles.isEmpty()) {
            Text("点上方预设卡片只需填入 API Key，或导入 Legado HttpTTS JSON", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                customProfiles.forEach { profile ->
                    val selected = config.ttsActiveCustomProfileId == profile.id
                    LuminaSubCard(
                        selected = selected,
                        contentPadding = PaddingValues(10.dp),
                        onClick = { if (canInteract()) onSelectProfile(profile.id) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(profile.name, style = MaterialTheme.typography.labelLarge, color = if (selected) palette.accent else palette.textPrimary)
                                Text(profile.endpointUrl, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton(
                                enabled = !isTestingProfile,
                                onClick = { if (canInteract()) onTestProfile(profile) }
                            ) { Text("试听") }
                            IconButton(
                                onClick = { if (canInteract()) onDeleteProfile(profile.id) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, "删除", tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TtsPlaybackParamsSection(
    config: ReaderConfig,
    onApplyConfig: (ReaderConfig) -> Unit,
    canInteract: () -> Boolean = { true }
) {
    val palette = LocalReaderPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SafeSettingsSlider(
            label = "语速",
            value = config.ttsSpeechRate.coerceIn(0.6f, 2.5f),
            range = 0.6f..2.5f,
            step = 0.05f,
            formatValue = { String.format(Locale.US, "%.2fx", it) },
            canInteract = canInteract,
            onValueCommit = { r -> onApplyConfig(config.copy(ttsSpeechRate = r)) }
        )
        SafeSettingsSlider(
            label = "音调",
            value = config.ttsPitch.coerceIn(0.7f, 1.4f),
            range = 0.7f..1.4f,
            step = 0.05f,
            formatValue = { String.format(Locale.US, "%.2fx", it) },
            canInteract = canInteract,
            onValueCommit = { p -> onApplyConfig(config.copy(ttsPitch = p)) }
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("听书时点字跳读", style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                Text("播放期间轻点正文任意句子即可直接跳读", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
            }
            com.luminaread.app.ui.components.LuminaSwitch(
                checked = config.ttsTapToJumpEnabled,
                onCheckedChange = { enabled ->
                    if (canInteract()) onApplyConfig(config.copy(ttsTapToJumpEnabled = enabled))
                }
            )
        }
    }
}

@Composable
fun TtsCustomProfileDialogs(
    showAddDialog: Boolean,
    initialTemplate: ExternalTtsPresetTemplate?,
    showImportDialog: Boolean,
    customProfiles: List<CustomTtsProfile>,
    onUpdateGlobalConfig: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onShowMessage: (String) -> Unit,
    onDismissAdd: () -> Unit,
    onDismissImport: () -> Unit
) {
    val palette = LocalReaderPalette.current
    if (showAddDialog) {
        AddCustomTtsDialog(
            template = initialTemplate,
            onSave = { profile ->
                val next = customProfiles + profile
                onUpdateGlobalConfig {
                    it.copy(
                        ttsCustomProfilesJson = encodeCustomTtsProfiles(next),
                        ttsActiveCustomProfileId = profile.id
                    )
                }
                onDismissAdd()
                onShowMessage("已保存「${profile.name}」")
            },
            onDismiss = onDismissAdd
        )
    }

    if (showImportDialog) {
        var jsonInput by remember { mutableStateOf("") }
        LuminaAlertDialog(
            onDismissRequest = onDismissImport,
            title = { Text("导入 Legado HttpTTS JSON", color = palette.textPrimary) },
            text = {
                com.luminaread.app.ui.components.LuminaTextField(
                    value = jsonInput,
                    onValueChange = { jsonInput = it },
                    placeholder = "[{ \"name\": ..., \"url\": ... }]",
                    singleLine = false,
                    minLines = 5,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                LuminaPrimaryButton(onClick = {
                    val parsed = CustomTtsProfile.parseLegadoHttpTtsJson(jsonInput)
                    if (parsed.isEmpty()) {
                        onShowMessage("未解析出有效接口")
                    } else {
                        val merged = customProfiles + parsed
                        onUpdateGlobalConfig {
                            it.copy(
                                ttsCustomProfilesJson = encodeCustomTtsProfiles(merged),
                                ttsActiveCustomProfileId = parsed.first().id
                            )
                        }
                        onShowMessage("已导入 ${parsed.size} 个接口")
                    }
                    onDismissImport()
                }) { Text("导入") }
            },
            dismissButton = { TextButton(onClick = onDismissImport) { Text("取消") } }
        )
    }
}

@Composable
internal fun PreviewVoiceIconButton(
    isLoading: Boolean,
    enabled: Boolean,
    tint: Color = LocalReaderPalette.current.accent,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        enabled = enabled && !isLoading,
        modifier = Modifier.size(30.dp)
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                strokeWidth = 1.8.dp,
                color = tint,
                modifier = Modifier.size(14.dp)
            )
        } else {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                contentDescription = "试听",
                tint = tint,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun RoleVoicePickerRow(
    label: String,
    selectedVoice: String,
    canInteract: () -> Boolean,
    onSelectVoice: (String) -> Unit
) {
    val palette = LocalReaderPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            EdgeVoicePresets.forEach { preset ->
                val selected = selectedVoice == preset.shortName
                GlassPill(
                    selected = selected,
                    modifier = Modifier.luminaPressable { if (canInteract()) onSelectVoice(preset.shortName) }
                ) {
                    Text(
                        text = preset.displayName.replace("（推荐）", ""),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = if (selected) LocalContentColor.current else palette.textPrimary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AddCustomTtsDialog(
    template: ExternalTtsPresetTemplate?,
    onSave: (CustomTtsProfile) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalReaderPalette.current
    var name by remember(template?.id) { mutableStateOf(template?.title ?: "OpenAI 兼容 TTS") }
    var endpoint by remember(template?.id) { mutableStateOf(template?.endpointUrl ?: "https://api.openai.com/v1/audio/speech") }
    var apiKey by remember(template?.id) { mutableStateOf("") }
    var model by remember(template?.id) { mutableStateOf(template?.defaultModel ?: "tts-1") }
    var voice by remember(template?.id) { mutableStateOf(template?.defaultVoice ?: "alloy") }
    var showApiKey by remember { mutableStateOf(false) }

    LuminaAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(template?.title ?: "新增 OpenAI 兼容接口", color = palette.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                com.luminaread.app.ui.components.LuminaTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = "名称",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                com.luminaread.app.ui.components.LuminaTextField(
                    value = endpoint,
                    onValueChange = { endpoint = it },
                    label = "接口 URL",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                com.luminaread.app.ui.components.LuminaTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = "API Key",
                    singleLine = true,
                    visualTransformation = if (showApiKey) {
                        androidx.compose.ui.text.input.VisualTransformation.None
                    } else {
                        androidx.compose.ui.text.input.PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        TextButton(onClick = { showApiKey = !showApiKey }) {
                            Text(if (showApiKey) "隐藏" else "显示", style = MaterialTheme.typography.labelSmall)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.luminaread.app.ui.components.LuminaTextField(
                        value = model,
                        onValueChange = { model = it },
                        label = "模型",
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    com.luminaread.app.ui.components.LuminaTextField(
                        value = voice,
                        onValueChange = { voice = it },
                        label = "音色",
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (!template?.voiceHints.isNullOrBlank()) {
                    Text(
                        text = template.voiceHints,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                }
            }
        },
        confirmButton = {
            LuminaPrimaryButton(
                onClick = {
                    val profile = CustomTtsProfile.openAiTemplate(
                        id = "tts_${UUID.randomUUID().toString().take(8)}",
                        name = name.ifBlank { "自定义 TTS" },
                        endpointUrl = endpoint.trim(),
                        apiKey = apiKey.trim(),
                        model = model.ifBlank { "tts-1" },
                        voice = voice.ifBlank { "alloy" }
                    )
                    onSave(profile)
                }
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
