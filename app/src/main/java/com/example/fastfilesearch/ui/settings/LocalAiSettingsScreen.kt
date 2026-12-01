package com.example.fastfilesearch.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.OfflineBolt
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fastfilesearch.ai.AiBackendType
import com.example.fastfilesearch.ai.AiMemoryEvaluator
import com.example.fastfilesearch.ai.AiReportUiState
import com.example.fastfilesearch.ai.AndroidAiMemoryChecker
import com.example.fastfilesearch.ai.RamStatus
import com.example.fastfilesearch.ui.components.AppRamUsageBar
import com.example.fastfilesearch.ui.designsystem.AppDesignTokens
import com.example.fastfilesearch.ui.designsystem.AppMonochromeSwitch
import com.example.fastfilesearch.ui.designsystem.AppNavigationRow
import com.example.fastfilesearch.ui.designsystem.AppSectionCard
import com.example.fastfilesearch.ui.designsystem.AppTopBar
import com.example.fastfilesearch.ui.designsystem.LocalAppColors

/**
 * Clean Local AI Settings Screen showing only essential controls and metrics without verbose text.
 */
@Composable
fun LocalAiSettingsScreen(
    aiState: AiReportUiState,
    isAiEnabled: Boolean,
    onToggleAiEnabled: (Boolean) -> Unit,
    onPickModelClick: () -> Unit,
    onRemoveModelClick: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onUnloadModelClick: (() -> Unit)? = null,
    ramStatusOverride: RamStatus? = null,
    onNavigateToInstructions: () -> Unit = {}
) {
    val colors = LocalAppColors.current
    val context = LocalContext.current
    var showRemoveConfirmDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = !aiState.isImportingModel, onBack = onBack)

    val model = aiState.importedModel
    val ramStatus = ramStatusOverride ?: remember(model, aiState.isImportingModel) {
        AndroidAiMemoryChecker(context).checkMemoryForModel(
            model?.sizeBytes ?: 0L,
            isGguf = model?.isGguf == true
        )
    }
    var justUnloaded by remember(model?.path, aiState.isLoadingModel, aiState.isGenerating) {
        mutableStateOf(false)
    }

    val activeEngineValue = when {
        model?.isGguf == true -> "llama.cpp • CPU"
        model != null && aiState.activeBackend == AiBackendType.GPU -> "LiteRT-LM • GPU"
        model != null && aiState.activeBackend == AiBackendType.CPU -> "LiteRT-LM • CPU"
        model != null -> "LiteRT-LM"
        else -> "غير محدد"
    }

    // Confirm Remove Model Dialog
    if (showRemoveConfirmDialog && model != null) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            AlertDialog(
                onDismissRequest = { showRemoveConfirmDialog = false },
                containerColor = colors.elevatedSurface,
                shape = RoundedCornerShape(AppDesignTokens.CardCornerRadius),
                title = {
                    Text(
                        text = "إزالة النموذج",
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                },
                text = {
                    Text(
                        text = "حذف «${model.fileName}» (${model.formattedSize})؟",
                        fontSize = 14.sp,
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
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(colors.screenBackground)
                .navigationBarsPadding()
        ) {
            AppTopBar(
                title = "الذكاء الاصطناعي",
                onBack = { if (!aiState.isImportingModel) onBack() }
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1) Top Master Switch Card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AppDesignTokens.CardCornerRadius))
                        .background(colors.cardBackground)
                        .clickable { onToggleAiEnabled(!isAiEnabled) }
                        .padding(horizontal = 20.dp, vertical = 18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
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
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = if (isAiEnabled) "مفعل" else "غير مفعل",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isAiEnabled) colors.textPrimary else colors.textSecondary
                            )
                        }

                        AppMonochromeSwitch(
                            checked = isAiEnabled,
                            onCheckedChange = onToggleAiEnabled
                        )
                    }
                }

                // Import progress indicator when importing
                if (aiState.isImportingModel) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(AppDesignTokens.CardCornerRadius))
                            .background(colors.cardBackground)
                            .padding(16.dp),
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
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(CircleShape),
                                color = colors.controlActiveBackground,
                                trackColor = colors.divider
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(CircleShape),
                                color = colors.controlActiveBackground,
                                trackColor = colors.divider
                            )
                        }
                    }
                }

                // 2) Instructions Preset
                AppSectionCard {
                    item {
                        AppNavigationRow(
                            title = "التعليمات",
                            value = aiState.activeInstructionPreset.title,
                            subtitle = null,
                            icon = Icons.Outlined.Description,
                            showChevron = true,
                            onClick = onNavigateToInstructions
                        )
                    }
                }

                // 3) Model Size, RAM, Max Tokens & Engine
                AppSectionCard {
                    item {
                        AppNavigationRow(
                            title = "حجم النموذج",
                            value = model?.formattedSize ?: "غير مُعدّ",
                            subtitle = model?.fileName,
                            icon = Icons.Outlined.Shield,
                            showChevron = false
                        )
                    }

                    item {
                        val usedRamBytes = (ramStatus.totalRamBytes - ramStatus.availableRamBytes).coerceAtLeast(0L)
                        AppRamUsageBar(
                            usedBytes = usedRamBytes,
                            totalBytes = ramStatus.totalRamBytes,
                            showTitle = true,
                            compact = false
                        )
                    }

                    item {
                        AppNavigationRow(
                            title = "الحد الأقصى للرموز",
                            value = "${AiMemoryEvaluator.recommendedMaxNumTokens(ramStatus.totalRamBytes)} رمز",
                            subtitle = null,
                            icon = Icons.Outlined.OfflineBolt,
                            showChevron = false
                        )
                    }

                    item {
                        AppNavigationRow(
                            title = "المحرك النشط",
                            value = activeEngineValue,
                            subtitle = null,
                            icon = Icons.Default.AutoAwesome,
                            showChevron = false
                        )
                    }
                }

                // 4) Model Management Actions
                AppSectionCard {
                    item {
                        AppNavigationRow(
                            title = if (model != null) "استبدال النموذج" else "اختيار ملف النموذج",
                            subtitle = if (aiState.isImportingModel) "جارٍ الاستيراد..." else null,
                            icon = Icons.Outlined.UploadFile,
                            showChevron = false,
                            onClick = if (!aiState.isImportingModel) onPickModelClick else null
                        )
                    }

                    if (model != null) {
                        item {
                            AppNavigationRow(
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
                        }

                        item {
                            AppNavigationRow(
                                title = "إزالة النموذج",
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

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}
