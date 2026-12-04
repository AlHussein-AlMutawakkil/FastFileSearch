package com.example.fastfilesearch.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.OfflineBolt
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fastfilesearch.desktop.ai.DesktopAiBackendType
import com.example.fastfilesearch.desktop.ai.DesktopAiInstructionPreset
import com.example.fastfilesearch.desktop.ai.DesktopAiMemoryEvaluator
import com.example.fastfilesearch.desktop.ai.DesktopAiReportUiState
import com.example.fastfilesearch.desktop.ai.WindowsDesktopAiMemoryChecker
import kotlinx.coroutines.delay

@Composable
fun DesktopAiSettingsScreen(
    aiState: DesktopAiReportUiState,
    isAiEnabled: Boolean,
    onToggleAiEnabled: (Boolean) -> Unit,
    onPickModelClick: () -> Unit,
    onRemoveModelClick: () -> Unit,
    onUnloadModelClick: (() -> Unit)?,
    onSelectPreset: (DesktopAiInstructionPreset) -> Unit,
    onSavePreset: (DesktopAiInstructionPreset) -> Unit,
    onDeletePreset: (String) -> Unit
) {
    val colors = LocalDesktopColors.current
    var showInstructionsSubscreen by remember { mutableStateOf(false) }
    var showRemoveConfirmDialog by remember { mutableStateOf(false) }

    if (showInstructionsSubscreen) {
        DesktopAiInstructionsScreen(
            presets = aiState.instructionPresets,
            activePresetId = aiState.activeInstructionPreset.id,
            onSelectPreset = onSelectPreset,
            onSavePreset = onSavePreset,
            onDeletePreset = onDeletePreset,
            onBack = { showInstructionsSubscreen = false }
        )
        return
    }

    val model = aiState.importedModel
    val memoryChecker = remember { WindowsDesktopAiMemoryChecker() }
    val ramStatus by produceState(
        initialValue = memoryChecker.checkMemoryForModel(model?.sizeBytes ?: 0L, isGguf = model?.isGguf == true),
        key1 = model,
        key2 = aiState.isImportingModel,
        key3 = aiState.isGenerating
    ) {
        while (true) {
            value = memoryChecker.checkMemoryForModel(model?.sizeBytes ?: 0L, isGguf = model?.isGguf == true)
            delay(2000)
        }
    }

    var justUnloaded by remember(model?.path, aiState.isLoadingModel, aiState.isGenerating) {
        mutableStateOf(false)
    }

    val activeEngineValue = when {
        model == null -> "غير محدد"
        aiState.activeBackend == DesktopAiBackendType.GPU -> {
            val base = if (model.isGguf) "llama.cpp • GPU" else "LiteRT-LM • GPU"
            val hw = aiState.activeHardwareLabel?.takeIf { it.isNotBlank() }
            if (hw != null) "$base ($hw)" else base
        }
        aiState.activeBackend == DesktopAiBackendType.CPU -> {
            val base = if (model.isGguf) "llama.cpp • CPU" else "LiteRT-LM • CPU"
            val hw = aiState.activeHardwareLabel?.takeIf { it.isNotBlank() }
            if (hw != null) "$base ($hw)" else base
        }
        else -> "${if (model.isGguf) "llama.cpp" else "LiteRT-LM"} • تلقائي (GPU أولاً)"
    }

    if (showRemoveConfirmDialog) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            AlertDialog(
                onDismissRequest = { showRemoveConfirmDialog = false },
                containerColor = colors.cardBackground,
                shape = RoundedCornerShape(DesktopDesignTokens.CardCornerRadius),
                title = {
                    Text(
                        text = "إزالة النموذج المحلي؟",
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                },
                text = {
                    Text(
                        text = "سيتم حذف ملف النموذج المستورد من مساحة التطبيق وإفراغ الذاكرة.",
                        fontSize = 13.5.sp,
                        color = colors.textSecondary
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        showRemoveConfirmDialog = false
                        onRemoveModelClick()
                    }) {
                        Text("إزالة", color = colors.textPrimary, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showRemoveConfirmDialog = false }) {
                        Text("إلغاء", color = colors.textSecondary)
                    }
                }
            )
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 860.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "الذكاء الاصطناعي",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )

                // 1) Master Switch Card
                DesktopSectionCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleAiEnabled(!isAiEnabled) }
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = if (isAiEnabled) colors.textPrimary else colors.textSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = if (isAiEnabled) "مفعل" else "غير مفعل",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isAiEnabled) colors.textPrimary else colors.textSecondary
                            )
                        }

                        FluentToggleSwitch(
                            checked = isAiEnabled,
                            onCheckedChange = onToggleAiEnabled
                        )
                    }
                }

                // Import progress indicator
                if (aiState.isImportingModel) {
                    DesktopSectionCard {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = aiState.importStatusText.ifBlank { "جارٍ الاستيراد..." },
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.textPrimary
                            )
                            if (aiState.importProgress > 0f) {
                                LinearProgressIndicator(
                                    progress = { aiState.importProgress },
                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                                    color = colors.controlActiveBackground,
                                    trackColor = colors.divider
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                                    color = colors.controlActiveBackground,
                                    trackColor = colors.divider
                                )
                            }
                        }
                    }
                }

                // 2) Instructions Preset Navigation
                DesktopSectionCard {
                    AiSettingRow(
                        title = "التعليمات",
                        value = aiState.activeInstructionPreset.title,
                        subtitle = null,
                        icon = Icons.Outlined.Description,
                        showChevron = true,
                        onClick = { showInstructionsSubscreen = true }
                    )
                }

                // 3) Model Size, RAM Usage Bar, Max Tokens & Active Engine
                DesktopSectionCard {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        AiSettingRow(
                            title = "حجم النموذج",
                            value = model?.formattedSize ?: "غير مُعدّ",
                            subtitle = model?.fileName,
                            icon = Icons.Outlined.Shield,
                            showChevron = false
                        )

                        HorizontalDivider(color = colors.divider, thickness = DesktopDesignTokens.DividerThickness)

                        val usedRamBytes = (ramStatus.totalRamBytes - ramStatus.availableRamBytes).coerceAtLeast(0L)
                        DesktopRamUsageBar(
                            usedBytes = usedRamBytes,
                            totalBytes = ramStatus.totalRamBytes,
                            showTitle = true,
                            compact = false,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                        )

                        HorizontalDivider(color = colors.divider, thickness = DesktopDesignTokens.DividerThickness)

                        AiSettingRow(
                            title = "الحد الأقصى للرموز",
                            value = "${DesktopAiMemoryEvaluator.recommendedMaxNumTokens(ramStatus.totalRamBytes)} رمز",
                            subtitle = null,
                            icon = Icons.Outlined.OfflineBolt,
                            showChevron = false
                        )

                        HorizontalDivider(color = colors.divider, thickness = DesktopDesignTokens.DividerThickness)

                        AiSettingRow(
                            title = "المحرك النشط",
                            value = activeEngineValue,
                            subtitle = null,
                            icon = Icons.Default.AutoAwesome,
                            showChevron = false
                        )
                    }
                }

                // 4) Model Management Actions
                DesktopSectionCard {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        AiSettingRow(
                            title = if (model != null) "استبدال النموذج" else "اختيار ملف النموذج",
                            value = null,
                            subtitle = if (aiState.isImportingModel) "جارٍ الاستيراد..." else null,
                            icon = Icons.Outlined.UploadFile,
                            showChevron = false,
                            onClick = if (!aiState.isImportingModel) onPickModelClick else null
                        )

                        if (model != null) {
                            HorizontalDivider(color = colors.divider, thickness = DesktopDesignTokens.DividerThickness)

                            AiSettingRow(
                                title = "تفريغ من الذاكرة",
                                value = when {
                                    onUnloadModelClick != null && justUnloaded -> "تم التفريغ"
                                    onUnloadModelClick == null &&
                                        !aiState.isLoadingModel &&
                                        !aiState.isGenerating -> "مُفرّغ"
                                    else -> null
                                },
                                subtitle = null,
                                icon = Icons.Outlined.DeleteSweep,
                                showChevron = false,
                                onClick = if (onUnloadModelClick != null && !aiState.isImportingModel) {
                                    {
                                        onUnloadModelClick()
                                        justUnloaded = true
                                    }
                                } else {
                                    null
                                }
                            )

                            HorizontalDivider(color = colors.divider, thickness = DesktopDesignTokens.DividerThickness)

                            AiSettingRow(
                                title = "إزالة النموذج",
                                value = null,
                                subtitle = null,
                                icon = Icons.Outlined.DeleteOutline,
                                showChevron = false,
                                onClick = if (!aiState.isImportingModel) {
                                    { showRemoveConfirmDialog = true }
                                } else {
                                    null
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun AiSettingRow(
    title: String,
    value: String?,
    subtitle: String?,
    icon: ImageVector,
    showChevron: Boolean,
    onClick: (() -> Unit)? = null
) {
    val colors = LocalDesktopColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(20.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textPrimary
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        fontSize = 12.sp,
                        color = colors.textSecondary
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (!value.isNullOrBlank()) {
                Text(
                    text = value,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textSecondary
                )
            }
            if (showChevron) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
