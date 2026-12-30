package com.luminaread.app.ui.settings

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminaread.app.BuildConfig
import com.luminaread.app.core.epub.ImportLogEntry
import com.luminaread.app.core.model.DictLookupResult
import com.luminaread.app.core.tts.ExternalTtsPresetTemplate
import com.luminaread.app.core.tts.SystemTtsEngineInfo
import com.luminaread.app.core.tts.SystemTtsVoiceInfo
import com.luminaread.app.core.tts.TtsPlaybackManager
import com.luminaread.app.core.update.AppReleaseInfo
import com.luminaread.app.core.update.AppUpdateManager
import com.luminaread.app.core.update.UpdateDownloadState
import com.luminaread.app.core.update.UpdateCheckResult
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.TtsEngineType
import com.luminaread.app.ui.components.LuminaPrimaryButton
import com.luminaread.app.ui.components.LuminaSecondaryButton
import com.luminaread.app.ui.components.LuminaTextField
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.reader.TtsCustomHttpConfigSection
import com.luminaread.app.ui.reader.TtsEdgeConfigSection
import com.luminaread.app.ui.reader.TtsEngineSelectorRow
import com.luminaread.app.ui.reader.TtsPlaybackParamsSection
import com.luminaread.app.ui.reader.TtsSystemConfigSection
import com.luminaread.app.ui.reader.encodeCustomTtsProfiles
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.rememberSemanticColors
import com.luminaread.app.viewmodel.AppServices
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ==================== 4. 有声听书（完整摊开） ====================

@Composable
internal fun TtsSettingsSectionContent(
    config: ReaderConfig,
    ttsManager: TtsPlaybackManager,
    systemEngines: List<SystemTtsEngineInfo>,
    systemVoices: List<SystemTtsVoiceInfo>,
    customProfiles: List<com.luminaread.app.core.tts.CustomTtsProfile>,
    previewingKey: String?,
    isTestingProfile: Boolean,
    canInteract: () -> Boolean,
    onPreviewKeyChange: (String?) -> Unit,
    onApplyConfig: (ReaderConfig) -> Unit,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onTestProfile: (com.luminaread.app.core.tts.CustomTtsProfile) -> Unit,
    onOpenAddDialog: (ExternalTtsPresetTemplate?) -> Unit,
    onOpenImportDialog: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    run {
        val engineLabel = when (config.ttsEngineType) {
            TtsEngineType.EDGE_NEURAL -> buildString {
                append("免费微软神经")
                append(if (config.ttsEdgeHighQuality) " · 96k 高清" else " · 48k 省流")
                if (config.ttsEdgeContextBatching) append(" · 连贯合成")
            }
            TtsEngineType.SYSTEM_LOCAL -> "系统引擎"
            TtsEngineType.CUSTOM_HTTP -> "外置接口"
        }
        SettingsSectionCard(
            title = "朗读引擎",
            summary = engineLabel
        ) {
            TtsEngineSelectorRow(
                config = config,
                canInteract = canInteract,
                onSelectEngine = { type -> onApplyConfig(config.copy(ttsEngineType = type)) }
            )
        }
    }

    run {
        val sectionTitle = when (config.ttsEngineType) {
            TtsEngineType.EDGE_NEURAL -> "云端音色与剧场"
            TtsEngineType.SYSTEM_LOCAL -> "系统引擎与语音"
            TtsEngineType.CUSTOM_HTTP -> "大模型预设与外置接口"
        }
        SettingsSectionCard(title = sectionTitle) {
            AnimatedContent(
                targetState = config.ttsEngineType,
                transitionSpec = {
                    if (LuminaMotion.isMotionDisabled(config)) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        (fadeIn(LuminaMotion.alphaSpec(LuminaMotion.QUICK_MS, config)) +
                            scaleIn(LuminaMotion.tweenSpec(LuminaMotion.QUICK_MS, config), initialScale = 0.98f))
                            .togetherWith(fadeOut(LuminaMotion.alphaSpec(LuminaMotion.QUICK_MS, config)))
                    }
                },
                label = "tts_engine_content"
            ) { engine ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (engine) {
                        TtsEngineType.EDGE_NEURAL -> TtsEdgeConfigSection(
                            config = config,
                            ttsManager = ttsManager,
                            previewingKey = previewingKey,
                            onPreviewKeyChange = onPreviewKeyChange,
                            onApplyConfig = onApplyConfig,
                            onShowMessage = onShowMessage,
                            canInteract = canInteract
                        )

                        TtsEngineType.SYSTEM_LOCAL -> TtsSystemConfigSection(
                            config = config,
                            systemEngines = systemEngines,
                            systemVoices = systemVoices,
                            onApplyConfig = onApplyConfig,
                            canInteract = canInteract
                        )

                        TtsEngineType.CUSTOM_HTTP -> TtsCustomHttpConfigSection(
                            config = config,
                            customProfiles = customProfiles,
                            isTestingProfile = isTestingProfile,
                            onTestProfile = onTestProfile,
                            onSelectProfile = { id -> onUpdateGlobal { it.copy(ttsActiveCustomProfileId = id) } },
                            onDeleteProfile = { id ->
                                val updated = customProfiles.filterNot { it.id == id }
                                onUpdateGlobal {
                                    it.copy(
                                        ttsCustomProfilesJson = encodeCustomTtsProfiles(updated),
                                        ttsActiveCustomProfileId = updated.firstOrNull()?.id.orEmpty()
                                    )
                                }
                            },
                            onOpenAddDialog = onOpenAddDialog,
                            onOpenImportDialog = onOpenImportDialog,
                            canInteract = canInteract
                        )
                    }
                }
            }
        }
    }

}

@Composable
internal fun TtsPlaybackParamsSectionContent(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onApplyConfig: (ReaderConfig) -> Unit
) {
    run {
        val palette = LocalReaderPalette.current
        SettingsSectionCard(
            title = "播报参数与交互",
            summary = "语速 ${String.format(Locale.US, "%.2fx", config.ttsSpeechRate)} · 音调 ${String.format(Locale.US, "%.2fx", config.ttsPitch)}"
        ) {
            Text(
                text = "听书时音量键自动切回系统音量",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary
            )
            TtsPlaybackParamsSection(
                config = config,
                onApplyConfig = onApplyConfig,
                canInteract = canInteract
            )
        }
    }
}

// ==================== 6. 词典系统 ====================

@Composable
internal fun SystemOfflineDictCard(
    dictReady: Boolean,
    testQuery: String,
    isTestingDict: Boolean,
    testResult: DictLookupResult?,
    testError: String?,
    canInteract: () -> Boolean,
    onTestQueryChange: (String) -> Unit,
    onRunDictTest: () -> Unit
) {
    run {
        val palette = LocalReaderPalette.current
        val config = LocalLuminaConfig.current
        val semanticColors = rememberSemanticColors(palette)
        val subtleShape = remember(config.cornerRadiusStyle) {
            luminaShape((glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle) - 4.dp).coerceIn(6.dp, 12.dp))
        }
        CollapsibleSettingsCard(
            title = "离线双词典",
            summary = if (dictReady) "已就绪" else "首次查词时自动加载",
            defaultExpanded = true,
            canInteract = canInteract
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(if (dictReady) semanticColors.success else semanticColors.warning)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (dictReady) "已就绪" else "首次查词按需解压",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textPrimary
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LuminaTextField(
                    value = testQuery,
                    onValueChange = onTestQueryChange,
                    placeholder = "输入测试词",
                    leadingIcon = { Icon(Icons.Outlined.Search, null, tint = palette.textSecondary, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                LuminaPrimaryButton(
                    onClick = { if (canInteract()) onRunDictTest() },
                    enabled = !isTestingDict && testQuery.isNotBlank(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
                    modifier = Modifier.height(42.dp)
                ) {
                    if (isTestingDict) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = LocalContentColor.current
                        )
                    } else {
                        Text("查词", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            testResult?.let { res ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(subtleShape)
                        .background(palette.surfaceVariant.copy(alpha = 0.55f))
                        .padding(10.dp)
                ) {
                    Text(res.word, style = MaterialTheme.typography.titleMedium, color = palette.accent)
                    if (res.translation.isNotBlank()) {
                        Text(res.translation, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                    }
                }
            }
            testError?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = semanticColors.danger) }
        }
    }
}

@Composable
internal fun SystemImportLogsCard(
    importEntries: List<ImportLogEntry>,
    canInteract: () -> Boolean,
    onClearLogs: () -> Unit
) {
    run {
        val palette = LocalReaderPalette.current
        CollapsibleSettingsCard(
            title = "导入诊断日志",
            summary = "${importEntries.size}/20 条",
            defaultExpanded = false,
            canInteract = canInteract,
            trailing = {
                if (importEntries.isNotEmpty()) {
                    TextButton(onClick = { if (canInteract()) onClearLogs() }) { Text("清空") }
                }
            }
        ) {
            if (importEntries.isEmpty()) {
                Text("暂无记录", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            } else {
                val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    importEntries.forEach { entry -> ImportLogRow(entry, timeFmt, canInteract) }
                }
            }
        }
    }
}

@Composable
internal fun SystemStorageAndAboutSectionContent(
    booksBytes: Long,
    comicOfflineBytes: Long = 0L,
    legacyVoiceBytes: Long,
    cacheBytes: Long,
    canInteract: () -> Boolean,
    onClearCache: () -> Unit,
    onClearOfflineComics: () -> Unit = {},
    onVacuumDatabase: () -> Unit,
    config: ReaderConfig,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onShowMessage: (String) -> Unit
) {
    run {
        val palette = LocalReaderPalette.current
        val semanticColors = rememberSemanticColors(palette)
        var showClearOfflineComicsDialog by remember { mutableStateOf(false) }
        val summary = buildList {
            add("书库 ${formatBytes(booksBytes)}")
            if (comicOfflineBytes > 0L) add("离线漫画 ${formatBytes(comicOfflineBytes)}")
            add("缓存 ${formatBytes(cacheBytes)}")
            if (legacyVoiceBytes > 0L) add("旧语音 ${formatBytes(legacyVoiceBytes)}")
        }.joinToString(" · ")
        SettingsSectionCard(
            title = "存储与缓存",
            summary = summary
        ) {
            // Apple 风格分段彩色占比进度条
            val totalBytes = (booksBytes + comicOfflineBytes + cacheBytes + legacyVoiceBytes).coerceAtLeast(1L).toFloat()
            val bookRatio = (booksBytes / totalBytes).coerceIn(0f, 1f)
            val comicRatio = (comicOfflineBytes / totalBytes).coerceIn(0f, 1f)
            val cacheRatio = (cacheBytes / totalBytes).coerceIn(0f, 1f)
            val legacyRatio = (legacyVoiceBytes / totalBytes).coerceIn(0f, 1f)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(luminaCapsuleShape())
                    .background(palette.divider.copy(alpha = 0.45f))
            ) {
                if (bookRatio > 0.01f) {
                    Box(modifier = Modifier.weight(bookRatio).fillMaxHeight().background(palette.accent))
                }
                if (comicRatio > 0.01f) {
                    Box(modifier = Modifier.weight(comicRatio).fillMaxHeight().background(semanticColors.warning))
                }
                if (cacheRatio > 0.01f) {
                    Box(modifier = Modifier.weight(cacheRatio).fillMaxHeight().background(semanticColors.info))
                }
                if (legacyRatio > 0.01f) {
                    Box(modifier = Modifier.weight(legacyRatio).fillMaxHeight().background(semanticColors.danger))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(palette.accent))
                        Text("书库", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                    }
                    Text(formatBytes(booksBytes), style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                }
                if (comicOfflineBytes > 0L) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(semanticColors.warning))
                            Text("离线漫", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                        }
                        Text(formatBytes(comicOfflineBytes), style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    }
                }
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(semanticColors.info))
                        Text("缓存", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                    }
                    Text(formatBytes(cacheBytes), style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                }
                if (legacyVoiceBytes > 0L) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(semanticColors.danger))
                            Text("旧语音", style = MaterialTheme.typography.labelSmall, color = semanticColors.danger)
                        }
                        Text(formatBytes(legacyVoiceBytes), style = MaterialTheme.typography.titleMedium, color = semanticColors.danger)
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LuminaSecondaryButton(
                    onClick = { if (canInteract()) onVacuumDatabase() },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Tune, null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("整理数据库", style = MaterialTheme.typography.labelMedium)
                }
                LuminaSecondaryButton(
                    onClick = { if (canInteract()) onClearCache() },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.CleaningServices, null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("清理临时缓存", style = MaterialTheme.typography.labelMedium)
                }
            }
            if (comicOfflineBytes > 0L) {
                LuminaSecondaryButton(
                    onClick = { if (canInteract()) showClearOfflineComicsDialog = true },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "清理已离线漫画图片（${formatBytes(comicOfflineBytes)}）",
                        style = MaterialTheme.typography.labelMedium,
                        color = semanticColors.danger
                    )
                }
            }
        }

        if (showClearOfflineComicsDialog) {
            com.luminaread.app.ui.glass.LuminaAlertDialog(
                onDismissRequest = { showClearOfflineComicsDialog = false },
                title = { Text("确认清理离线漫画？") },
                text = {
                    Text("将删除全部在线漫画已离线缓存的图片（共 ${formatBytes(comicOfflineBytes)}），并重置书架离线话数计数。本地导入的 CBZ/目录漫画不受影响。")
                },
                confirmButton = {
                    LuminaPrimaryButton(
                        onClick = {
                            showClearOfflineComicsDialog = false
                            onClearOfflineComics()
                        }
                    ) { Text("确认清理") }
                },
                dismissButton = {
                    TextButton(onClick = { showClearOfflineComicsDialog = false }) {
                        Text("取消")
                    }
                }
            )
        }
    }

    run {
        val context = LocalContext.current
        val palette = LocalReaderPalette.current
        val scope = rememberCoroutineScope()
        val updateManager = remember(context) { AppServices.get(context).appUpdateManager }
        val dlState by updateManager.downloadState.collectAsStateWithLifecycle()
        val latestCachedRelease by updateManager.latestAvailableRelease.collectAsStateWithLifecycle()
        var isChecking by remember { mutableStateOf(false) }
        var foundRelease by remember { mutableStateOf<AppReleaseInfo?>(null) }
        var statusNote by remember { mutableStateOf<String?>(null) }
        var pendingInstallApk by remember { mutableStateOf<java.io.File?>(null) }

        val notifPermissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (!granted) {
                onShowMessage("未授予通知权限，可在系统设置中随时开启更新推送")
            }
        }

        val activeRelease = foundRelease ?: latestCachedRelease
        val isDownloadingAny = dlState is UpdateDownloadState.Downloading

        val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        androidx.compose.runtime.DisposableEffect(lifecycleOwner, pendingInstallApk) {
            val apkToInstall = pendingInstallApk
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME &&
                    apkToInstall != null &&
                    apkToInstall.isFile &&
                    updateManager.canRequestPackageInstalls()
                ) {
                    pendingInstallApk = null
                    context.startActivity(updateManager.buildInstallApkIntent(apkToInstall))
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        GlassSurface(tier = GlassTier.CARD, modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("LuminaRead", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        Text(
                            text = "v${BuildConfig.VERSION_NAME} · Apache-2.0 开源阅读器",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    LuminaPrimaryButton(
                        onClick = {
                            if (!canInteract() || isChecking) return@LuminaPrimaryButton
                            isChecking = true
                            statusNote = null
                            scope.launch {
                                val res = updateManager.checkLatestRelease(
                                    lastCheckedAt = 0L,
                                    ignoredVersion = "",
                                    useMirrorFallback = config.updateUseMirrorFallback,
                                    force = true
                                )
                                isChecking = false
                                onUpdateGlobal { it.copy(updateLastCheckedAt = System.currentTimeMillis()) }
                                when (res) {
                                    is UpdateCheckResult.UpdateAvailable -> {
                                        foundRelease = res.release
                                        statusNote = "发现新版本 v${res.release.versionName}"
                                        if (config.updatePushNotificationEnabled) {
                                            updateManager.notifyUpdateAvailable(
                                                release = res.release,
                                                useMirrorFallback = config.updateUseMirrorFallback,
                                                force = true
                                            )
                                        }
                                    }
                                    is UpdateCheckResult.UpToDate -> {
                                        foundRelease = null
                                        statusNote = "已是最新版本"
                                    }
                                    is UpdateCheckResult.Error -> {
                                        statusNote = "检查失败：${res.message}"
                                    }
                                    is UpdateCheckResult.Skipped -> Unit
                                }
                            }
                        },
                        enabled = !isChecking && !isDownloadingAny,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        if (isChecking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = LocalContentColor.current
                            )
                        } else {
                            Text("检查更新", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                androidx.compose.material3.HorizontalDivider(color = palette.divider.copy(alpha = 0.45f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "启动时检查更新",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f).padding(end = 12.dp)
                    )
                    com.luminaread.app.ui.components.LuminaSwitch(
                        checked = config.updateAutoCheckOnLaunch,
                        onCheckedChange = { v ->
                            if (!canInteract()) return@LuminaSwitch
                            onUpdateGlobal { it.copy(updateAutoCheckOnLaunch = v) }
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "新版本通知推送",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f).padding(end = 12.dp)
                    )
                    com.luminaread.app.ui.components.LuminaSwitch(
                        checked = config.updatePushNotificationEnabled,
                        onCheckedChange = { v ->
                            if (!canInteract()) return@LuminaSwitch
                            onUpdateGlobal { it.copy(updatePushNotificationEnabled = v) }
                            if (v && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !updateManager.hasNotificationPermission()) {
                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "国内加速镜像",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f).padding(end = 12.dp)
                    )
                    com.luminaread.app.ui.components.LuminaSwitch(
                        checked = config.updateUseMirrorFallback,
                        onCheckedChange = { v ->
                            if (!canInteract()) return@LuminaSwitch
                            onUpdateGlobal { it.copy(updateUseMirrorFallback = v) }
                        }
                    )
                }

                statusNote?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = palette.accent)
                }

                activeRelease?.let { release ->
                    val curDownloading = (dlState as? UpdateDownloadState.Downloading)
                        ?.takeIf { it.release.tagName == release.tagName }
                    val readyApkFromState = (dlState as? UpdateDownloadState.Ready)
                        ?.takeIf { it.release.tagName == release.tagName }
                        ?.apkFile
                    val failedState = (dlState as? UpdateDownloadState.Failed)
                        ?.takeIf { it.release.tagName == release.tagName }
                    val failedMsg = failedState?.message
                    val partialBytes = remember(release, dlState) {
                        failedState?.partialBytes?.takeIf { it > 0L } ?: updateManager.findPartialBytes(release)
                    }
                    val cachedApk = remember(release, dlState) {
                        readyApkFromState ?: updateManager.findCachedApk(release)
                    }
                    val fallbackUrl = remember(release, config.updateUseMirrorFallback) {
                        AppUpdateManager.buildPreferredBrowserDownloadUrl(release, config.updateUseMirrorFallback)
                    }
                    if (curDownloading != null) {
                        com.luminaread.app.ui.components.LuminaProgressBar(
                            progress = { curDownloading.percent / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when {
                                curDownloading != null -> AppUpdateManager.formatDetailedDownloadProgress(
                                    downloadedBytes = curDownloading.downloadedBytes,
                                    totalBytes = curDownloading.totalBytes,
                                    percent = curDownloading.percent,
                                    speedBytesPerSec = curDownloading.speedBytesPerSec,
                                    resumedFromBytes = curDownloading.resumedFromBytes,
                                    routeLabel = curDownloading.activeRouteLabel
                                )
                                cachedApk != null -> "v${release.versionName} 安装包已校验就绪，点击立即安装"
                                failedMsg != null && partialBytes >= 1024L * 1024L -> String.format(
                                    Locale.US,
                                    "下载暂停（已留 %.1f MB 断点）：%s",
                                    partialBytes / (1024f * 1024f),
                                    failedMsg
                                )
                                failedMsg != null -> "下载暂停：$failedMsg"
                                partialBytes >= 1024L * 1024L -> String.format(
                                    Locale.US,
                                    "v${release.versionName} 已有 %.1f MB 断点进度，可继续续传",
                                    partialBytes / (1024f * 1024f)
                                )
                                else -> "新版本 v${release.versionName} 支持后台断点续传下载"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        if (curDownloading != null) {
                            TextButton(
                                onClick = {
                                    updateManager.cancelBackgroundDownload()
                                    onShowMessage("已暂停下载，已下载部分已自动保留断点")
                                }
                            ) {
                                Text("暂停", color = palette.textSecondary)
                            }
                        } else if (release.apkDownloadUrl.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    val readyApk = readyApkFromState ?: updateManager.findCachedApk(release)
                                    if (readyApk != null) {
                                        if (!updateManager.canRequestPackageInstalls()) {
                                            pendingInstallApk = readyApk
                                            onShowMessage("请允许「安装未知应用」，返回后将自动安装")
                                            context.startActivity(updateManager.buildInstallPermissionIntent())
                                        } else {
                                            context.startActivity(updateManager.buildInstallApkIntent(readyApk))
                                        }
                                        return@TextButton
                                    }
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                        config.updatePushNotificationEnabled &&
                                        !updateManager.hasNotificationPermission()
                                    ) {
                                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                    updateManager.startBackgroundDownload(
                                        release = release,
                                        useMirrorFallback = config.updateUseMirrorFallback
                                    )
                                    onShowMessage(
                                        if (partialBytes >= 1024L * 1024L) "已从断点继续后台下载，通知栏可查看进度"
                                        else "已转入后台下载，通知栏可随时查看进度"
                                    )
                                }
                            ) {
                                Text(
                                    when {
                                        cachedApk != null -> "立即安装"
                                        partialBytes >= 1024L * 1024L -> "继续续传"
                                        else -> "后台下载"
                                    },
                                    color = palette.accent
                                )
                            }
                        }
                    }
                    if (cachedApk == null && fallbackUrl.isNotBlank()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            TextButton(
                                onClick = {
                                    val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                                    cm?.setPrimaryClip(android.content.ClipData.newPlainText("LuminaRead APK", fallbackUrl))
                                    onShowMessage("已复制国内加速下载链接")
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text("复制加速链接", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                            }
                            TextButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl))
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }.onFailure {
                                        onShowMessage("无法打开浏览器，请先复制加速链接")
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text("浏览器下载", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportLogRow(entry: ImportLogEntry, timeFmt: SimpleDateFormat, canInteract: () -> Boolean) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val semanticColors = rememberSemanticColors(palette)
    val rowShape = remember(config.cornerRadiusStyle) {
        luminaShape((glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle) - 4.dp).coerceIn(6.dp, 12.dp))
    }
    var expanded by remember { mutableStateOf(false) }
    val color = if (entry.success) semanticColors.success else semanticColors.danger
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(color.copy(alpha = 0.08f))
            .border(0.5.dp, color.copy(alpha = 0.25f), rowShape)
            .luminaPressable(pressedScale = 0.985f) { if (canInteract() && entry.detail.isNotBlank()) expanded = !expanded }
            .padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (entry.success) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                null,
                tint = color,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                entry.fileName.ifBlank { "未知文件" },
                style = MaterialTheme.typography.labelLarge,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(timeFmt.format(Date(entry.timestampMs)), style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
        }
        Text(entry.summary, style = MaterialTheme.typography.labelMedium, color = if (entry.success) palette.textSecondary else color)
        if (expanded && entry.detail.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(entry.detail, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
        }
    }
}
