package com.luminaread.app.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminaread.app.BuildConfig
import com.luminaread.app.core.sync.SyncProviderType
import com.luminaread.app.core.sync.WebDavPreset
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.glass.GlassSegmentedControl
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.viewmodel.AppServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 设置页「云同步」分类（百度网盘一键 OAuth2 登录 / WebDAV / 7 项独立开关 / 本地 .zip 备份）。
 * 严格遵守 Backdrop DAG：仅卡片外层为 GlassSurface，内部控件使用纯 Box。
 */
@Composable
fun CloudSyncSettingsContent(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onShowMessage: (String) -> Unit
) {
    CloudProviderConfigCard(
        config = config,
        canInteract = canInteract,
        onUpdateGlobal = onUpdateGlobal,
        onShowMessage = onShowMessage
    )
    SyncItemsToggleCard(
        config = config,
        canInteract = canInteract,
        onUpdateGlobal = onUpdateGlobal
    )
    LocalBackupCard(
        canInteract = canInteract,
        onShowMessage = onShowMessage
    )
}

fun LazyListScope.cloudSyncSettingsItems(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onShowMessage: (String) -> Unit
) {
    item(key = "sync_provider_card", contentType = "sync_card") {
        CloudProviderConfigCard(
            config = config,
            canInteract = canInteract,
            onUpdateGlobal = onUpdateGlobal,
            onShowMessage = onShowMessage
        )
    }

    item(key = "sync_toggles_card", contentType = "sync_card") {
        SyncItemsToggleCard(
            config = config,
            canInteract = canInteract,
            onUpdateGlobal = onUpdateGlobal
        )
    }

    item(key = "sync_backup_card", contentType = "sync_card") {
        LocalBackupCard(
            canInteract = canInteract,
            onShowMessage = onShowMessage
        )
    }
}

@Composable
private fun CloudProviderConfigCard(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val palette = LocalReaderPalette.current
    val scope = rememberCoroutineScope()
    val services = remember(context) { AppServices.get(context) }
    val syncEngine = services.syncEngine
    val baiduAuth = services.baiduAuthManager
    val syncState by syncEngine.state.collectAsStateWithLifecycle()
    val authState by baiduAuth.state.collectAsStateWithLifecycle()

    val currentProvider = remember(config.syncProvider) { SyncProviderType.parse(config.syncProvider) }
    var isTesting by remember { mutableStateOf(false) }
    var testResultMsg by remember { mutableStateOf<String?>(null) }
    var testIsError by remember { mutableStateOf(false) }
    var showPassword by remember { mutableStateOf(false) }
    var showGuide by remember { mutableStateOf(false) }
    var showCustomAppKey by remember { mutableStateOf(false) }

    val lastTimeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    GlassSurface(tier = GlassTier.CARD, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "多端云同步",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textPrimary
                    )
                    Text(
                        text = when {
                            syncState.isSyncing -> syncState.statusText.ifBlank { "同步中…" }
                            config.syncLastAt > 0L -> "上次 ${lastTimeFmt.format(Date(config.syncLastAt))}"
                            else -> currentProvider.subtitle
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (syncState.lastError != null) Color(0xFFB84C4C) else palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val dotColor = when {
                    syncState.isSyncing -> palette.accent
                    currentProvider == SyncProviderType.NONE -> palette.textSecondary.copy(alpha = 0.45f)
                    syncState.lastError != null -> Color(0xFFB84C4C)
                    else -> Color(0xFF4B8E5C)
                }
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }

            GlassSegmentedControl(
                options = listOf(
                    SyncProviderType.NONE to "关闭",
                    SyncProviderType.BAIDU_NETDISK to "百度网盘",
                    SyncProviderType.WEBDAV to "WebDAV"
                ),
                selected = currentProvider,
                onSelect = { next ->
                    if (canInteract()) {
                        testResultMsg = null
                        onUpdateGlobal { it.copy(syncProvider = next.name) }
                    }
                }
            )

            // 百度网盘一键授权区域
            AnimatedVisibility(visible = currentProvider == SyncProviderType.BAIDU_NETDISK) {
                val hasToken = config.baiduAccessToken.isNotBlank()
                val isExpired = hasToken && config.baiduTokenExpiresAt > 0L &&
                    System.currentTimeMillis() >= config.baiduTokenExpiresAt - 60_000L
                val daysLeft = if (hasToken && config.baiduTokenExpiresAt > 0L) {
                    ((config.baiduTokenExpiresAt - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0L)
                } else 0L

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.surfaceVariant.copy(alpha = 0.48f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (hasToken && !isExpired) Icons.Outlined.CloudDone else Icons.Outlined.CloudOff,
                            contentDescription = null,
                            tint = if (hasToken && !isExpired) Color(0xFF4B8E5C) else palette.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    hasToken && !isExpired -> config.baiduUserName.ifBlank { "已授权百度网盘" }
                                    isExpired -> "授权已到期，请一键续签"
                                    else -> "未连接百度网盘"
                                },
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = palette.textPrimary
                            )
                            Text(
                                text = when {
                                    hasToken && !isExpired -> "专属目录 /apps/LuminaRead/ · 剩余约 $daysLeft 天"
                                    else -> "仅访问应用专属目录，不碰其他个人文件"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                if (!canInteract()) return@Button
                                val res = baiduAuth.startBrowserAuth(config.baiduCustomAppKey)
                                res.onFailure { onShowMessage(it.message ?: "启动授权失败") }
                            },
                            enabled = !authState.isWaitingForBrowser,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (authState.isWaitingForBrowser) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = ReaderThemes.contrastTextOn(palette.accent)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("等待浏览器授权…", color = ReaderThemes.contrastTextOn(palette.accent))
                            } else {
                                Text(
                                    text = if (hasToken) "重新授权续签" else "一键登录百度网盘",
                                    color = ReaderThemes.contrastTextOn(palette.accent)
                                )
                            }
                        }
                        if (hasToken) {
                            OutlinedButton(
                                onClick = {
                                    if (!canInteract()) return@OutlinedButton
                                    scope.launch {
                                        baiduAuth.logout()
                                        onShowMessage("已退出百度网盘授权")
                                    }
                                },
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("退出", color = palette.textPrimary)
                            }
                        }
                    }

                    val builtInMissing = BuildConfig.BAIDU_APP_KEY.isBlank()
                    if (builtInMissing || showCustomAppKey) {
                        OutlinedTextField(
                            value = config.baiduCustomAppKey,
                            onValueChange = { v -> onUpdateGlobal { it.copy(baiduCustomAppKey = v.trim()) } },
                            label = { Text("自定义百度 AppKey（可选）") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = palette.accent,
                                unfocusedBorderColor = palette.divider
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text(
                            text = "自行编译想换用自己的百度 AppKey？点此展开",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { showCustomAppKey = true }
                                .padding(vertical = 2.dp)
                        )
                    }

                    authState.lastError?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = Color(0xFFB84C4C))
                    }
                    authState.lastMessage?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = Color(0xFF4B8E5C))
                    }
                }
            }

            // WebDAV 配置区域
            AnimatedVisibility(visible = currentProvider == SyncProviderType.WEBDAV) {
                val activePreset = remember(config.webDavPreset) { WebDavPreset.parse(config.webDavPreset) }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassSegmentedControl(
                        options = WebDavPreset.entries.map { it to it.label },
                        selected = activePreset,
                        onSelect = { preset ->
                            if (canInteract()) {
                                onUpdateGlobal {
                                    it.copy(
                                        webDavPreset = preset.name,
                                        webDavUrl = if (preset.defaultUrl.isNotBlank()) preset.defaultUrl else it.webDavUrl
                                    )
                                }
                            }
                        }
                    )

                    // 3 步填表提示
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.surfaceVariant.copy(alpha = 0.42f))
                            .clickable { showGuide = !showGuide }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "${activePreset.label} 3 步配置指引",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                color = palette.accent,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(Icons.Outlined.KeyboardArrowDown, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                        }
                        AnimatedVisibility(visible = showGuide) {
                            Column(
                                modifier = Modifier.padding(top = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                activePreset.guideSteps.forEachIndexed { idx, step ->
                                    Text(
                                        text = "${idx + 1}. $step",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textSecondary
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = config.webDavUrl,
                        onValueChange = { v -> onUpdateGlobal { it.copy(webDavUrl = v.trim()) } },
                        label = { Text("服务器地址") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.divider
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = config.webDavUsername,
                        onValueChange = { v -> onUpdateGlobal { it.copy(webDavUsername = v.trim()) } },
                        label = { Text("用户名 / 邮箱") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.divider
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = config.webDavPassword,
                        onValueChange = { v -> onUpdateGlobal { it.copy(webDavPassword = v) } },
                        label = { Text("应用密码") },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { showPassword = !showPassword }) {
                                Text(if (showPassword) "隐藏" else "显示", style = MaterialTheme.typography.labelSmall)
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.divider
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = config.webDavRemoteDir,
                        onValueChange = { v -> onUpdateGlobal { it.copy(webDavRemoteDir = v.trim()) } },
                        label = { Text("云端目录名（默认 LuminaRead）") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.divider
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (currentProvider != SyncProviderType.NONE) {
                HorizontalDivider(color = palette.divider.copy(alpha = 0.5f))
                SyncSwitchRow(
                    label = "自动无感同步",
                    subtitle = "进书架拉取、退阅读页防抖推送（翻页不发请求）",
                    checked = config.syncAutoEnabled,
                    onCheckedChange = { v -> if (canInteract()) onUpdateGlobal { it.copy(syncAutoEnabled = v) } }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            if (!canInteract()) return@OutlinedButton
                            isTesting = true
                            testResultMsg = null
                            scope.launch {
                                val res = syncEngine.testConnection(config)
                                isTesting = false
                                res.fold(
                                    onSuccess = {
                                        testIsError = false
                                        testResultMsg = it
                                    },
                                    onFailure = {
                                        testIsError = true
                                        testResultMsg = it.message ?: "连接失败"
                                    }
                                )
                            }
                        },
                        enabled = !isTesting && !syncState.isSyncing,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (isTesting) {
                            CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                        } else {
                            Text("测试连接", color = palette.textPrimary)
                        }
                    }
                    Button(
                        onClick = {
                            if (!canInteract()) return@Button
                            scope.launch {
                                val res = syncEngine.syncNow(activeBookId = null, silent = false)
                                res.fold(
                                    onSuccess = { onShowMessage(it) },
                                    onFailure = { onShowMessage(it.message ?: "同步失败") }
                                )
                            }
                        },
                        enabled = !syncState.isSyncing && !isTesting,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (syncState.isSyncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(15.dp),
                                strokeWidth = 2.dp,
                                color = ReaderThemes.contrastTextOn(palette.accent)
                            )
                        } else {
                            Icon(Icons.Outlined.Sync, null, tint = ReaderThemes.contrastTextOn(palette.accent), modifier = Modifier.size(16.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (syncState.isSyncing) "同步中…" else "立即同步",
                            color = ReaderThemes.contrastTextOn(palette.accent)
                        )
                    }
                }

                testResultMsg?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (testIsError) Color(0xFFB84C4C) else Color(0xFF4B8E5C)
                    )
                }
                syncState.lastError?.let { err ->
                    Text(err, style = MaterialTheme.typography.labelSmall, color = Color(0xFFB84C4C))
                }
                if (config.syncLastSummary.isNotBlank() && syncState.lastError == null) {
                    Text(config.syncLastSummary, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                }
            }
        }
    }
}

@Composable
private fun SyncItemsToggleCard(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit
) {
    val palette = LocalReaderPalette.current
    GlassSurface(tier = GlassTier.CARD, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "独立同步项目",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.textPrimary
            )
            Text(
                text = "AI / TTS 的 API Key 与网盘凭证永不默认上传云端",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary
            )

            SyncSwitchRow("阅读进度", "章节与字偏移，跨设备按书名/文件指纹对齐", config.syncProgressEnabled) { v ->
                if (canInteract()) onUpdateGlobal { it.copy(syncProgressEnabled = v) }
            }
            SyncSwitchRow("书签与划线笔记", "双向并集 + 删除墓碑防复活", config.syncAnnotationsEnabled) { v ->
                if (canInteract()) onUpdateGlobal { it.copy(syncAnnotationsEnabled = v) }
            }
            SyncSwitchRow("阅读时长统计", "多端会话无损合并", config.syncStatsEnabled) { v ->
                if (canInteract()) onUpdateGlobal { it.copy(syncStatsEnabled = v) }
            }
            SyncSwitchRow("书源列表", "Legado 兼容书源规则与启用状态", config.syncSourcesEnabled) { v ->
                if (canInteract()) onUpdateGlobal { it.copy(syncSourcesEnabled = v) }
            }
            SyncSwitchRow("外观与排版设置", "主题、字体、玻璃与动效偏好（不含私钥）", config.syncAppearanceEnabled) { v ->
                if (canInteract()) onUpdateGlobal { it.copy(syncAppearanceEnabled = v) }
            }
            HorizontalDivider(color = palette.divider.copy(alpha = 0.4f))
            SyncSwitchRow(
                label = "书籍文件本体（默认关）",
                subtitle = "开启后上传 EPUB/TXT；其他设备显示云端角标按需下载",
                checked = config.syncBookFilesEnabled
            ) { v ->
                if (canInteract()) onUpdateGlobal { it.copy(syncBookFilesEnabled = v) }
            }
            SyncSwitchRow(
                label = "AI 伴读聊天记录（默认关）",
                subtitle = "按需同步各书话题对话历史",
                checked = config.syncAiHistoryEnabled
            ) { v ->
                if (canInteract()) onUpdateGlobal { it.copy(syncAiHistoryEnabled = v) }
            }
        }
    }
}

@Composable
private fun LocalBackupCard(
    canInteract: () -> Boolean,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val palette = LocalReaderPalette.current
    val scope = rememberCoroutineScope()
    val syncEngine = remember(context) { AppServices.get(context).syncEngine }
    var isBusy by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isBusy = true
            val res = syncEngine.exportLocalBackupZip().mapCatching { bytes ->
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        ?: throw IllegalStateException("无法写入目标文件")
                }
            }
            isBusy = false
            res.fold(
                onSuccess = { onShowMessage("已导出本地完整备份 (.zip)") },
                onFailure = { onShowMessage("导出失败：${it.message}") }
            )
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isBusy = true
            val res = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("无法读取备份文件")
                }
            }.mapCatching { bytes ->
                syncEngine.importLocalBackupZip(bytes).getOrThrow()
            }
            isBusy = false
            res.fold(
                onSuccess = { onShowMessage(it) },
                onFailure = { onShowMessage("恢复失败：${it.message}") }
            )
        }
    }

    GlassSurface(tier = GlassTier.CARD, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "本地单文件备份",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.textPrimary
            )
            Text(
                text = "无需网盘账号，一键导出/无损合并 .zip 备份（不含 API Key 与密码）",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        if (!canInteract()) return@OutlinedButton
                        val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
                        exportLauncher.launch("LuminaRead-backup-$stamp.zip")
                    },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.CloudUpload, null, tint = palette.textPrimary, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("导出 .zip", color = palette.textPrimary)
                }
                Button(
                    onClick = {
                        if (!canInteract()) return@Button
                        importLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                    },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.CloudDownload, null, tint = ReaderThemes.contrastTextOn(palette.accent), modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("导入恢复", color = ReaderThemes.contrastTextOn(palette.accent))
                }
            }
        }
    }
}

@Composable
private fun SyncSwitchRow(
    label: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = LocalReaderPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
        }
        com.luminaread.app.ui.components.LuminaSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
