package com.luminaread.app.ui.settings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import java.nio.ByteBuffer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.luminaread.app.core.ai.AiConnectionTestResult
import com.luminaread.app.core.ai.AiContextScope
import com.luminaread.app.core.ai.AiPersona
import com.luminaread.app.core.ai.AiProfileCodec
import com.luminaread.app.core.ai.AiProviderPresets
import com.luminaread.app.core.ai.AiProviderProfile
import com.luminaread.app.core.ai.AiThinkingMode
import com.luminaread.app.core.ai.OpenAiCompatibleClient
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.components.LuminaPrimaryButton
import com.luminaread.app.ui.components.LuminaSecondaryButton
import com.luminaread.app.ui.components.LuminaSubCard
import com.luminaread.app.ui.components.LuminaSwitch
import com.luminaread.app.ui.components.LuminaTextField
import com.luminaread.app.ui.components.SafeSettingsSlider
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaAnimatedExpand
import com.luminaread.app.ui.glass.LuminaDialogCard
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.rememberSemanticColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Decodes (single-stream safe for MIUI/HyperOS), auto-orients, center-crops (max 256x256),
 * and persists a custom AI companion avatar locally.
 */
suspend fun importAiAvatarFromUri(context: Context, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("无法打开所选图片，请重试或从相册选择")
        if (rawBytes.isEmpty()) error("所选图片文件为空")

        val decoded: Bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                val source = ImageDecoder.createSource(ByteBuffer.wrap(rawBytes))
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = false
                    val maxDim = maxOf(info.size.width, info.size.height)
                    if (maxDim > 768) {
                        val scale = 768f / maxDim.toFloat()
                        decoder.setTargetSize(
                            (info.size.width * scale).roundToInt().coerceAtLeast(1),
                            (info.size.height * scale).roundToInt().coerceAtLeast(1)
                        )
                    }
                }
            }.getOrElse {
                decodeBitmapWithFallback(rawBytes)
            }
        } else {
            decodeBitmapWithFallback(rawBytes)
        }

        val side = minOf(decoded.width, decoded.height).coerceAtLeast(1)
        val x = (decoded.width - side) / 2
        val y = (decoded.height - side) / 2
        val cropped = Bitmap.createBitmap(decoded, x, y, side, side)
        val scaled = if (side > 256) Bitmap.createScaledBitmap(cropped, 256, 256, true) else cropped

        val dir = File(context.filesDir, "ai_avatar").apply { mkdirs() }
        dir.listFiles()?.forEach { runCatching { it.delete() } }
        val target = File(dir, "avatar_${System.currentTimeMillis()}.jpg")
        FileOutputStream(target).use { out ->
            val ok = scaled.compress(Bitmap.CompressFormat.JPEG, 90, out)
            if (!ok) error("图片保存失败")
        }
        if (scaled !== cropped) scaled.recycle()
        if (cropped !== decoded) cropped.recycle()
        decoded.recycle()
        target.absolutePath
    }
}

private fun decodeBitmapWithFallback(bytes: ByteArray): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        error("暂不支持该图片格式，请换一张 JPG/PNG/WEBP 图片")
    }
    var sample = 1
    while (bounds.outWidth / sample > 768 || bounds.outHeight / sample > 768) {
        sample *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        ?: error("图片解码失败，请换一张图片重试")
}

fun deleteAiAvatarFile(path: String?) {
    if (path.isNullOrBlank()) return
    runCatching { File(path).delete() }
}

/**
 * Reusable BYOK AI model profile editor dialog (shared by Settings page & Reader AI onboarding).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiProfileEditorDialog(
    initialProfile: AiProviderProfile?,
    aiClient: OpenAiCompatibleClient,
    onSave: (AiProviderProfile) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val semanticColors = rememberSemanticColors(palette)
    val scope = rememberCoroutineScope()
    val cardCorner = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle)
    val chipShape = remember(cardCorner) { luminaShape((cardCorner - 4.dp).coerceIn(6.dp, 12.dp)) }
    val smallChipShape = remember(cardCorner) { luminaShape((cardCorner - 6.dp).coerceIn(6.dp, 10.dp)) }

    var presetId by remember(initialProfile) {
        mutableStateOf(initialProfile?.presetId ?: "deepseek")
    }
    val initialPreset = remember(presetId) { AiProviderPresets.findById(presetId) }

    var name by remember(initialProfile) {
        mutableStateOf(initialProfile?.name ?: initialPreset.displayName)
    }
    var baseUrl by remember(initialProfile) {
        mutableStateOf(initialProfile?.baseUrl ?: initialPreset.defaultBaseUrl)
    }
    var apiKey by remember(initialProfile) {
        mutableStateOf(initialProfile?.apiKey.orEmpty())
    }
    var showApiKey by remember { mutableStateOf(false) }
    var model by remember(initialProfile) {
        mutableStateOf(initialProfile?.model ?: initialPreset.defaultModel)
    }
    var temperature by remember(initialProfile) {
        mutableFloatStateOf(initialProfile?.temperature ?: 0.7f)
    }
    var thinkingMode by remember(initialProfile) {
        mutableStateOf(AiProfileCodec.parseThinkingMode(initialProfile?.thinkingMode ?: "AUTO"))
    }

    var fetchedModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var isFetchingModels by remember { mutableStateOf(false) }
    var fetchError by remember { mutableStateOf<String?>(null) }

    var isTesting by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<AiConnectionTestResult?>(null) }

    val activePreset = remember(presetId) { AiProviderPresets.findById(presetId) }

    val buildDraft: () -> AiProviderProfile = {
        AiProviderProfile(
            id = initialProfile?.id ?: UUID.randomUUID().toString(),
            name = name.trim().ifBlank { activePreset.displayName },
            presetId = presetId,
            baseUrl = baseUrl.trim(),
            apiKey = apiKey.trim(),
            model = model.trim(),
            temperature = temperature.coerceIn(0.1f, 1.2f),
            maxTokens = initialProfile?.maxTokens ?: 1500,
            thinkingMode = thinkingMode.name
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LuminaDialogCard(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 680.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 20.dp, vertical = 18.dp)
            ) {
                Text(
                    text = if (initialProfile == null) "添加 AI 模型方案" else "编辑 AI 模型方案",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.textPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "密钥仅保存在本机",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
                Spacer(modifier = Modifier.height(12.dp))

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "一键预设",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textSecondary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AiProviderPresets.all.forEach { preset ->
                            val selected = presetId == preset.id
                            Box(
                                modifier = Modifier
                                    .clip(chipShape)
                                    .background(
                                        if (selected) palette.accent.copy(alpha = if (palette.isDark) 0.16f else 0.09f)
                                        else palette.background.copy(alpha = 0.65f)
                                    )
                                    .border(
                                        width = if (selected) 0.85.dp else 0.6.dp,
                                        color = if (selected) palette.accent.copy(alpha = 0.38f) else palette.divider,
                                        shape = chipShape
                                    )
                                    .luminaPressable(pressedScale = 0.96f) {
                                        presetId = preset.id
                                        name = preset.displayName
                                        baseUrl = preset.defaultBaseUrl
                                        if (preset.defaultModel.isNotEmpty() || model.isBlank()) {
                                            model = preset.defaultModel
                                        }
                                        fetchedModels = emptyList()
                                        fetchError = null
                                        testResult = null
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = preset.displayName,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) palette.accent else palette.textPrimary,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Text(
                        text = activePreset.hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )

                    LuminaTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = "方案名称",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    LuminaTextField(
                        value = baseUrl,
                        onValueChange = {
                            baseUrl = it
                            testResult = null
                        },
                        label = "Base URL",
                        placeholder = "https://api.deepseek.com/v1",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    LuminaTextField(
                        value = apiKey,
                        onValueChange = {
                            apiKey = it
                            testResult = null
                        },
                        label = "API Key",
                        placeholder = if (AiProfileCodec.isLocalEndpoint(baseUrl)) "本地 Ollama 可留空" else "sk-...",
                        singleLine = true,
                        visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(
                                onClick = { showApiKey = !showApiKey },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = if (showApiKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = if (showApiKey) "隐藏 Key" else "显示 Key",
                                    tint = palette.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LuminaTextField(
                            value = model,
                            onValueChange = {
                                model = it
                                testResult = null
                            },
                            label = "模型名",
                            placeholder = "deepseek-flash",
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        LuminaSecondaryButton(
                            onClick = {
                                scope.launch {
                                    isFetchingModels = true
                                    fetchError = null
                                    val res = aiClient.fetchModels(buildDraft())
                                    res.onSuccess { list ->
                                        fetchedModels = list
                                        if (model.isBlank() && list.isNotEmpty()) {
                                            model = list.first()
                                        }
                                    }.onFailure { err ->
                                        fetchError = err.message ?: "拉取失败"
                                    }
                                    isFetchingModels = false
                                }
                            },
                            enabled = !isFetchingModels && baseUrl.isNotBlank(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.height(44.dp)
                        ) {
                            if (isFetchingModels) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("拉取", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    if (!fetchError.isNullOrBlank()) {
                        Text(
                            text = fetchError.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = semanticColors.danger
                        )
                    }

                    val chips = if (fetchedModels.isNotEmpty()) fetchedModels.take(24) else activePreset.suggestedModels
                    if (chips.isNotEmpty()) {
                        Text(
                            text = if (fetchedModels.isNotEmpty()) "可用模型（点选填入）" else "常用模型推荐",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            chips.forEach { m ->
                                val selected = model.trim() == m
                                Box(
                                    modifier = Modifier
                                        .clip(smallChipShape)
                                        .background(
                                            if (selected) palette.accent.copy(alpha = if (palette.isDark) 0.16f else 0.09f)
                                            else palette.background.copy(alpha = 0.6f)
                                        )
                                        .border(
                                            0.65.dp,
                                            if (selected) palette.accent.copy(alpha = 0.36f) else palette.divider,
                                            smallChipShape
                                        )
                                        .luminaPressable(pressedScale = 0.96f) {
                                            model = m
                                            testResult = null
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = m,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) palette.accent else palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "深度思考模式",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.textPrimary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AiThinkingMode.entries.forEach { mode ->
                                val selected = thinkingMode == mode
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(smallChipShape)
                                        .background(
                                            if (selected) palette.accent.copy(alpha = if (palette.isDark) 0.16f else 0.09f)
                                            else palette.background.copy(alpha = 0.6f)
                                        )
                                        .border(
                                            width = if (selected) 0.85.dp else 0.6.dp,
                                            color = if (selected) palette.accent.copy(alpha = 0.36f) else palette.divider,
                                            shape = smallChipShape
                                        )
                                        .luminaPressable(pressedScale = 0.96f) {
                                            thinkingMode = mode
                                            testResult = null
                                        }
                                        .padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) palette.accent else palette.textPrimary,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                }
                            }
                        }
                        Text(
                            text = "DeepSeek V4.1 等支持关闭思考秒回，或开启深度推理",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                    }

                    SafeSettingsSlider(
                        label = "温度（创意度）",
                        value = temperature,
                        range = 0.1f..1.2f,
                        step = 0.1f,
                        formatValue = { v -> String.format(Locale.US, "%.2f", v) },
                        onValueCommit = { v -> temperature = v }
                    )
                    Text(
                        text = "默认 0.7，开启深度思考时自动忽略",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )

                    testResult?.let { tr ->
                        val resultColor = if (tr.ok) semanticColors.success else semanticColors.danger
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(chipShape)
                                .background(resultColor.copy(alpha = 0.12f))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (tr.ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = resultColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "${tr.message} · ${tr.latencyMs}ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = resultColor,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = palette.divider)
                Spacer(modifier = Modifier.height(10.dp))

                val requiresApiKey = baseUrl.isNotBlank() && !AiProfileCodec.isLocalEndpoint(baseUrl)
                val missingRequiredKey = requiresApiKey && apiKey.isBlank()
                if (missingRequiredKey) {
                    Text(
                        text = "请填写 API Key",
                        style = MaterialTheme.typography.labelSmall,
                        color = semanticColors.warning
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LuminaSecondaryButton(
                        onClick = {
                            scope.launch {
                                isTesting = true
                                testResult = null
                                testResult = aiClient.testConnection(buildDraft())
                                isTesting = false
                            }
                        },
                        enabled = !isTesting && baseUrl.isNotBlank() && model.isNotBlank() && !missingRequiredKey,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        if (isTesting) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("测试中", style = MaterialTheme.typography.labelMedium)
                        } else {
                            Text("测试连通", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    TextButton(onClick = onDismiss) {
                        Text("取消", color = palette.textSecondary)
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    LuminaPrimaryButton(
                        onClick = { onSave(buildDraft()) },
                        enabled = baseUrl.isNotBlank() && model.isNotBlank() && !missingRequiredKey
                    ) {
                        Text("保存", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

/**
 * Settings Category #7: AI 伴读（专属形象与昵称 / BYOK 多方案配置 / 人设切换 / 省 Token 上下文策略）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiCompanionSettingsContent(
    config: ReaderConfig,
    profiles: List<AiProviderProfile>,
    canInteract: () -> Boolean,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onPickAvatarClick: () -> Unit,
    onResetAvatarClick: () -> Unit,
    onOpenAddProfile: () -> Unit,
    onOpenEditProfile: (AiProviderProfile) -> Unit,
    onDeleteProfile: (AiProviderProfile) -> Unit,
    onShowMessage: (String) -> Unit,
    includeIdentityAndModel: Boolean = true,
    includePersonaAndToken: Boolean = true
) {
    val cardCorner = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle)
    val itemCardShape = remember(cardCorner) { luminaShape(cardCorner.coerceAtMost(14.dp)) }
    val chipShape = remember(cardCorner) { luminaShape((cardCorner - 4.dp).coerceIn(6.dp, 12.dp)) }
    val badgeShape = remember(cardCorner) { luminaShape((cardCorner * 0.45f).coerceIn(4.dp, 7.dp)) }

    if (includeIdentityAndModel) {
        val palette = LocalReaderPalette.current
        var nameDraft by remember(config.aiCompanionName) { mutableStateOf(config.aiCompanionName) }
        val avatarFile = remember(config.aiCompanionAvatarPath) {
            config.aiCompanionAvatarPath?.let { File(it) }?.takeIf { it.isFile }
        }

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
                            text = "专属伴读形象",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.textPrimary
                        )
                        Text(
                            text = "阅读界面与悬浮气泡仅显示此昵称与头像",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                    }
                    if (avatarFile != null) {
                        TextButton(
                            onClick = { if (canInteract()) onResetAvatarClick() },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("恢复默认", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(CircleShape)
                            .background(palette.accent.copy(alpha = 0.14f))
                            .border(1.dp, palette.accent.copy(alpha = 0.45f), CircleShape)
                            .luminaPressable { if (canInteract()) onPickAvatarClick() },
                        contentAlignment = Alignment.Center
                    ) {
                        if (avatarFile != null) {
                            val avatarCtx = androidx.compose.ui.platform.LocalContext.current
                            val avatarReq = remember(avatarCtx, avatarFile) {
                                coil3.request.ImageRequest.Builder(avatarCtx)
                                    .data(avatarFile)
                                    .size(256, 256)
                                    .build()
                            }
                            AsyncImage(
                                model = avatarReq,
                                contentDescription = "伴读头像",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.PhotoCamera,
                                contentDescription = "选择头像",
                                tint = palette.accent,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LuminaTextField(
                            value = nameDraft,
                            onValueChange = { nameDraft = it },
                            label = if (nameDraft.trim().length > 12) "伴读昵称（保存时取前 12 字）" else "伴读昵称",
                            placeholder = "例如 Lumina / 阿离",
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        LuminaPrimaryButton(
                            onClick = {
                                val trimmed = nameDraft.trim().take(12).ifBlank { "Lumina" }
                                nameDraft = trimmed
                                onUpdateGlobal { it.copy(aiCompanionName = trimmed) }
                                onShowMessage("已更新伴读昵称为「$trimmed」")
                            },
                            enabled = nameDraft.trim().take(12).ifBlank { "Lumina" } != config.aiCompanionName,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                            modifier = Modifier.height(42.dp)
                        ) {
                            Text(
                                text = "保存",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }
        }

        val activeProfile = AiProfileCodec.resolveActiveProfile(profiles, config.aiActiveProfileId)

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
                            text = "模型与 API Key 方案",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.textPrimary
                        )
                        Text(
                            text = "仅存本机",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                    }
                    LuminaSecondaryButton(
                        onClick = { if (canInteract()) onOpenAddProfile() },
                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 7.dp)
                    ) {
                        Icon(Icons.Outlined.Add, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("添加", style = MaterialTheme.typography.labelMedium)
                    }
                }

                if (profiles.isEmpty()) {
                    LuminaSubCard(
                        shape = itemCardShape,
                        contentPadding = PaddingValues(14.dp),
                        onClick = { if (canInteract()) onOpenAddProfile() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Outlined.AutoAwesome, null, tint = palette.accent, modifier = Modifier.size(20.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "还没有配置 AI 模型",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "添加模型配置",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        profiles.forEach { profile ->
                            val isSelected = activeProfile?.id == profile.id
                            LuminaSubCard(
                                selected = isSelected,
                                shape = itemCardShape,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                onClick = {
                                    if (canInteract()) {
                                        onUpdateGlobal { it.copy(aiActiveProfileId = profile.id) }
                                        onShowMessage("已切换 AI 方案：${profile.name}")
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = profile.name,
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                                color = if (isSelected) palette.accent else palette.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (isSelected) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(badgeShape)
                                                        .background(palette.accent.copy(alpha = if (palette.isDark) 0.22f else 0.12f))
                                                        .padding(horizontal = 6.dp, vertical = 1.dp)
                                                ) {
                                                    Text("当前", style = MaterialTheme.typography.labelSmall, color = palette.accent)
                                                }
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = "${profile.model.ifBlank { "未设模型" }} · ${maskKeyHint(profile)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = { if (canInteract()) onOpenEditProfile(profile) },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(Icons.Outlined.Edit, "编辑", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(
                                        onClick = { if (canInteract()) onDeleteProfile(profile) },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(Icons.Outlined.DeleteOutline, "删除", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (includePersonaAndToken) {
        val palette = LocalReaderPalette.current
        val currentPersona = AiProfileCodec.parsePersona(config.aiPersona)

        GlassSurface(tier = GlassTier.CARD, modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column {
                    Text(
                        text = "伴读人设与口吻",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textPrimary
                    )
                    Text(
                        text = currentPersona.shortDesc,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AiPersona.entries.forEach { persona ->
                        val selected = currentPersona == persona
                        Box(
                            modifier = Modifier
                                .clip(chipShape)
                                .background(
                                    if (selected) palette.accent.copy(alpha = if (palette.isDark) 0.16f else 0.09f)
                                    else palette.background.copy(alpha = 0.55f)
                                )
                                .border(
                                    width = if (selected) 0.85.dp else 0.6.dp,
                                    color = if (selected) palette.accent.copy(alpha = 0.36f) else palette.divider,
                                    shape = chipShape
                                )
                                .luminaPressable(pressedScale = 0.96f) {
                                    if (canInteract()) {
                                        onUpdateGlobal { it.copy(aiPersona = persona.name) }
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = persona.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) palette.accent else palette.textPrimary
                            )
                        }
                    }
                }

                LuminaAnimatedExpand(visible = currentPersona == AiPersona.CUSTOM) {
                    var promptDraft by remember { mutableStateOf(config.aiCustomSystemPrompt) }
                    LaunchedEffect(config.aiCustomSystemPrompt) {
                        if (config.aiCustomSystemPrompt != promptDraft) {
                            promptDraft = config.aiCustomSystemPrompt
                        }
                    }
                    LaunchedEffect(promptDraft) {
                        kotlinx.coroutines.delay(400L)
                        if (promptDraft != config.aiCustomSystemPrompt) {
                            onUpdateGlobal { it.copy(aiCustomSystemPrompt = promptDraft) }
                        }
                    }
                    LuminaTextField(
                        value = promptDraft,
                        onValueChange = { promptDraft = it },
                        label = "自定义系统提示词",
                        placeholder = "例如：你是一位幽默的玄幻老书虫，帮我用通俗方式解读剧情和境界设定。",
                        singleLine = false,
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        val currentScope = AiProfileCodec.parseContextScope(config.aiDefaultContextScope)

        GlassSurface(tier = GlassTier.CARD, modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column {
                    Text(
                        text = "对话范围与记忆设置",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textPrimary
                    )
                    Text(
                        text = "仅参考已读进度，默认严守防剧透",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                }

                SettingsFieldLabel(title = "伴读参考范围")

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AiContextScope.entries.forEach { scope ->
                        val selected = currentScope == scope
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(chipShape)
                                .background(
                                    if (selected) palette.accent.copy(alpha = if (palette.isDark) 0.16f else 0.09f)
                                    else palette.background.copy(alpha = 0.55f)
                                )
                                .border(
                                    width = if (selected) 0.85.dp else 0.6.dp,
                                    color = if (selected) palette.accent.copy(alpha = 0.36f) else palette.divider,
                                    shape = chipShape
                                )
                                .luminaPressable(pressedScale = 0.96f) {
                                    if (canInteract()) {
                                        onUpdateGlobal { it.copy(aiDefaultContextScope = scope.name) }
                                    }
                                }
                                .padding(horizontal = 4.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = scope.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) palette.accent else palette.textPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }

                HorizontalDivider(color = palette.divider)

                val recallOverriddenByAgent = currentScope == AiContextScope.AGENT_BOOK
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "本地前文回忆",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (recallOverriddenByAgent) palette.textSecondary else palette.textPrimary
                        )
                        Text(
                            text = if (recallOverriddenByAgent) {
                                "全书检索模式已由自主工具替代；切至单页/单章/近3章时生效"
                            } else {
                                "自动检索已读短摘录"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                    }
                    LuminaSwitch(
                        checked = config.aiLocalRecallEnabled && !recallOverriddenByAgent,
                        enabled = !recallOverriddenByAgent,
                        onCheckedChange = { checked ->
                            if (!recallOverriddenByAgent && canInteract()) {
                                onUpdateGlobal { it.copy(aiLocalRecallEnabled = checked) }
                            }
                        }
                    )
                }

                SafeSettingsSlider(
                    label = "携带历史对话轮数",
                    value = config.aiMaxHistoryTurns.toFloat().coerceIn(2f, 12f),
                    range = 2f..12f,
                    step = 1f,
                    formatValue = { v -> "最近 ${v.roundToInt()} 轮" },
                    canInteract = canInteract,
                    onValueCommit = { v ->
                        onUpdateGlobal { it.copy(aiMaxHistoryTurns = v.roundToInt().coerceIn(2, 12)) }
                    }
                )

                Text(
                    text = "API Key 仅存本机，不进云备份。",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
            }
        }
    }
}

private fun maskKeyHint(profile: AiProviderProfile): String {
    val k = profile.apiKey.trim()
    if (k.isEmpty()) {
        return if (AiProfileCodec.isLocalEndpoint(profile.baseUrl)) "免 Key（本地）" else "未填 Key"
    }
    return if (k.length <= 8) "Key 已设置" else "${k.take(4)}…${k.takeLast(4)}"
}
