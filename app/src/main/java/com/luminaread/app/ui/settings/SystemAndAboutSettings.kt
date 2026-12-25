package com.luminaread.app.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.luminaread.app.BuildConfig
import com.luminaread.app.core.epub.ImportLogEntry
import com.luminaread.app.core.model.DictLookupResult
import com.luminaread.app.core.tts.ExternalTtsPresetTemplate
import com.luminaread.app.core.tts.SystemTtsEngineInfo
import com.luminaread.app.core.tts.SystemTtsVoiceInfo
import com.luminaread.app.core.tts.TtsPlaybackManager
import com.luminaread.app.core.update.AppReleaseInfo
import com.luminaread.app.core.update.UpdateCheckResult
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.TtsEngineType
import com.luminaread.app.ui.components.LuminaTextField
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.reader.TtsCustomHttpConfigSection
import com.luminaread.app.ui.reader.TtsEdgeConfigSection
import com.luminaread.app.ui.reader.TtsEngineSelectorRow
import com.luminaread.app.ui.reader.TtsPlaybackParamsSection
import com.luminaread.app.ui.reader.TtsSystemConfigSection
import com.luminaread.app.ui.reader.encodeCustomTtsProfiles
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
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
                text = "听书播放时，音量键自动归还系统调节音量；停止后恢复翻页。",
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
internal fun SystemDictAndLogsSectionContent(
    dictReady: Boolean,
    testQuery: String,
    isTestingDict: Boolean,
    testResult: DictLookupResult?,
    testError: String?,
    importEntries: List<ImportLogEntry>,
    canInteract: () -> Boolean,
    onTestQueryChange: (String) -> Unit,
    onRunDictTest: () -> Unit,
    onClearLogs: () -> Unit
) {
    run {
        val palette = LocalReaderPalette.current
        val config = LocalLuminaConfig.current
        val semanticColors = rememberSemanticColors(palette)
        val controlShape = remember(config.cornerRadiusStyle) {
            luminaShape(glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle).coerceAtMost(12.dp))
        }
        val subtleShape = remember(config.cornerRadiusStyle) {
            luminaShape((glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle) - 4.dp).coerceIn(6.dp, 12.dp))
        }
        val onAccent = ReaderThemes.contrastTextOn(palette.accent)
        CollapsibleSettingsCard(
            title = "离线双词典",
            summary = if (dictReady) "已就绪 · 点击展开测试查词" else "按需解压 · 点击展开测试",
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
                Button(
                    onClick = { if (canInteract()) onRunDictTest() },
                    enabled = !isTestingDict && testQuery.isNotBlank(),
                    shape = controlShape,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                    modifier = Modifier.height(42.dp)
                ) {
                    if (isTestingDict) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = onAccent
                        )
                    } else {
                        Text("查词", color = onAccent)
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
    legacyVoiceBytes: Long,
    cacheBytes: Long,
    canInteract: () -> Boolean,
    onClearCache: () -> Unit,
    onVacuumDatabase: () -> Unit,
    config: ReaderConfig,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onShowMessage: (String) -> Unit
) {
    run {
        val palette = LocalReaderPalette.current
        val semanticColors = rememberSemanticColors(palette)
        val buttonShape = remember(config.cornerRadiusStyle) {
            luminaShape((glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle) - 2.dp).coerceIn(6.dp, 12.dp))
        }
        val summary = if (legacyVoiceBytes > 0L) {
            "书库 ${formatBytes(booksBytes)} · 缓存 ${formatBytes(cacheBytes)} · 旧语音残留 ${formatBytes(legacyVoiceBytes)}"
        } else {
            "书库 ${formatBytes(booksBytes)} · 缓存 ${formatBytes(cacheBytes)}"
        }
        SettingsSectionCard(
            title = "存储与缓存",
            summary = summary
        ) {
            // Apple 风格分段彩色占比进度条
            val totalBytes = (booksBytes + cacheBytes + legacyVoiceBytes).coerceAtLeast(1L).toFloat()
            val bookRatio = (booksBytes / totalBytes).coerceIn(0f, 1f)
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
                if (cacheRatio > 0.01f) {
                    Box(modifier = Modifier.weight(cacheRatio).fillMaxHeight().background(semanticColors.info))
                }
                if (legacyRatio > 0.01f) {
                    Box(modifier = Modifier.weight(legacyRatio).fillMaxHeight().background(semanticColors.danger))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(palette.accent))
                        Text("书库", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                    }
                    Text(formatBytes(booksBytes), style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { if (canInteract()) onVacuumDatabase() },
                        shape = buttonShape,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("整理库", color = palette.textPrimary, style = MaterialTheme.typography.labelMedium)
                    }
                    Button(
                        onClick = { if (canInteract()) onClearCache() },
                        shape = buttonShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceVariant)
                    ) {
                        Icon(Icons.Outlined.CleaningServices, null, tint = palette.textPrimary, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("清理", color = palette.textPrimary)
                    }
                }
            }
        }
    }

    run {
        val context = LocalContext.current
        val palette = LocalReaderPalette.current
        val buttonShape = remember(config.cornerRadiusStyle) {
            luminaShape((glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle) - 2.dp).coerceIn(6.dp, 12.dp))
        }
        val scope = rememberCoroutineScope()
        val updateManager = remember(context) { AppServices.get(context).appUpdateManager }
        var isChecking by remember { mutableStateOf(false) }
        var foundRelease by remember { mutableStateOf<AppReleaseInfo?>(null) }
        var statusNote by remember { mutableStateOf<String?>(null) }
        var downloadPct by remember { mutableStateOf<Int?>(null) }
        var pendingInstallApk by remember { mutableStateOf<java.io.File?>(null) }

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
                    Column {
                        Text("LuminaRead", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        Text(
                            text = "v${BuildConfig.VERSION_NAME} · Apache-2.0 · ${updateManager.githubRepo}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                    }
                    Button(
                        onClick = {
                            if (!canInteract() || isChecking) return@Button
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
                        enabled = !isChecking && downloadPct == null,
                        shape = buttonShape,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
                    ) {
                        if (isChecking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = ReaderThemes.contrastTextOn(palette.accent)
                            )
                        } else {
                            Text("检查更新", color = ReaderThemes.contrastTextOn(palette.accent))
                        }
                    }
                }

                MiniSwitch(
                    title = "国内加速镜像回退",
                    checked = config.updateUseMirrorFallback,
                    canInteract = canInteract
                ) { v ->
                    onUpdateGlobal { it.copy(updateUseMirrorFallback = v) }
                }

                statusNote?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = palette.accent)
                }

                foundRelease?.let { release ->
                    val cachedApk = remember(release, downloadPct) { updateManager.findCachedApk(release) }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when {
                                downloadPct != null -> "下载中 $downloadPct%"
                                cachedApk != null -> "安装包已就绪，点击立即安装"
                                else -> "点击下载并安装 v${release.versionName}"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.textPrimary
                        )
                        if (release.apkDownloadUrl.isNotBlank()) {
                            TextButton(
                                enabled = downloadPct == null,
                                onClick = {
                                    val readyApk = updateManager.findCachedApk(release)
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
                                    scope.launch {
                                        downloadPct = 0
                                        val res = updateManager.downloadAndPrepareApk(
                                            release = release,
                                            useMirrorFallback = config.updateUseMirrorFallback
                                        ) { downloaded, total ->
                                            if (total > 0L) {
                                                downloadPct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                            }
                                        }
                                        downloadPct = null
                                        res.fold(
                                            onSuccess = { apk ->
                                                if (!updateManager.canRequestPackageInstalls()) {
                                                    pendingInstallApk = apk
                                                    onShowMessage("请允许「安装未知应用」，返回后将自动安装")
                                                    context.startActivity(updateManager.buildInstallPermissionIntent())
                                                } else {
                                                    context.startActivity(updateManager.buildInstallApkIntent(apk))
                                                }
                                            },
                                            onFailure = { onShowMessage("下载失败：${it.message}") }
                                        )
                                    }
                                }
                            ) {
                                Text(if (cachedApk != null) "立即安装" else "立即更新", color = palette.accent)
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
            .clickable { if (canInteract() && entry.detail.isNotBlank()) expanded = !expanded }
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
