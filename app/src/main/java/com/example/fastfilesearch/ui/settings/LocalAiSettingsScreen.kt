package com.example.fastfilesearch.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.OfflineBolt
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fastfilesearch.ai.AiBackendType
import com.example.fastfilesearch.ai.AiInstructionPreset
import com.example.fastfilesearch.ai.AiMemoryEvaluator
import com.example.fastfilesearch.ai.AiReportUiState
import com.example.fastfilesearch.ai.AndroidAiMemoryChecker
import com.example.fastfilesearch.ai.RamStatus
import com.example.fastfilesearch.ui.TableCellHelper
import com.example.fastfilesearch.ui.components.AppRamUsageBar
import com.example.fastfilesearch.ui.designsystem.AppDesignTokens
import com.example.fastfilesearch.ui.designsystem.AppMonochromeSwitch
import com.example.fastfilesearch.ui.designsystem.AppNavigationRow
import com.example.fastfilesearch.ui.designsystem.AppSectionCard
import com.example.fastfilesearch.ui.designsystem.AppTopBar
import com.example.fastfilesearch.ui.designsystem.LocalAppColors

/**
 * Local AI Settings Screen designed like One UI Airplane Mode screen (Image 2):
 * - Prominent Top Card with "مفعل" / "غير مفعل" and master toggle Switch.
 * - Underneath:
 *   1. "التعليمات" (Instruction Presets): allows managing & switching analytical instructions.
 *   2. Model Size & RAM evaluation.
 *   3. Model Management & Acceleration.
 *   4. Offline Privacy Notice.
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
        AndroidAiMemoryChecker(context).checkMemoryForModel(model?.sizeBytes ?: 0L)
    }
    var justUnloaded by remember(model?.path, aiState.isLoadingModel, aiState.isGenerating) {
        mutableStateOf(false)
    }

    val executionModeText = when (aiState.activeBackend) {
        AiBackendType.GPU -> AiBackendType.GPU.displayNameArabic
        AiBackendType.CPU -> AiBackendType.CPU.displayNameArabic
        null -> "GPU (مع تحويل تلقائي إلى CPU)"
    }
    val engineSubtitle = buildString {
        append("وضع التنفيذ: $executionModeText")
        aiState.backendFallbackNote?.takeIf { it.isNotBlank() }?.let {
            append("\n")
            append(it)
        }
    }

    val availRamText = TableCellHelper.formatFileSize(ramStatus.availableRamBytes)
    val totalRamText = TableCellHelper.formatFileSize(ramStatus.totalRamBytes)
    val requiredRamText = TableCellHelper.formatFileSize(ramStatus.requiredRamBytes)
    val ramSubtitle = when {
        model != null && ramStatus.isSufficient -> "كافٍ لتشغيل النموذج المحلي بأمان"
        model != null -> "تحذير: الذاكرة الحرة منخفضة (المطلوب ~$requiredRamText)"
        ramStatus.isSufficient -> "كافٍ لتشغيل النماذج المحلية"
        else -> "تحذير: الذاكرة المتاحة منخفضة حالياً"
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
                        text = "إزالة النموذج المحلي",
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                },
                text = {
                    Text(
                        text = "هل تريد حذف النموذج «${model.fileName}» (${model.formattedSize}) من ذاكرة التطبيق؟ يمكنك إعادة استيراده لاحقاً في أي وقت.",
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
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
                // 1) Top Master Switch Card — EXACTLY like Image 2 ("وضع الطيران")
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

                // If model import is currently running, show dedicated progress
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
                            text = aiState.importStatusText.ifBlank {
                                "جارٍ نسخ ملف النموذج إلى ذاكرة التطبيق..."
                            },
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

                // 2) Instructions Section Card (إعداد التعليمات)
                AppSectionCard {
                    item {
                        AppNavigationRow(
                            title = "التعليمات",
                            value = aiState.activeInstructionPreset.title,
                            subtitle = if (aiState.activeInstructionPreset.isDefault) {
                                "الافتراضية • تحليل بيانات شامل واستنباط ذكي متماسك"
                            } else {
                                "مخصصة • «${aiState.activeInstructionPreset.title}»"
                            },
                            icon = Icons.Outlined.Description,
                            showChevron = true,
                            onClick = onNavigateToInstructions
                        )
                    }
                }

                // 3) Model Size, RAM & Engine Section Card (إعداد حجم النموذج والرام)
                AppSectionCard {
                    item {
                        AppNavigationRow(
                            title = "حجم النموذج",
                            value = model?.formattedSize ?: "غير مُعدّ",
                            subtitle = model?.let {
                                "${model.fileName} • صيغة .${model.formatExtension}"
                            } ?: "استورد ملف نموذج (.litertlm أو .task) لتشغيل الذكاء الاصطناعي",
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
                            title = "الحد الأقصى للرموز (Tokens)",
                            value = "${AiMemoryEvaluator.recommendedMaxNumTokens(ramStatus.totalRamBytes)} رمز",
                            subtitle = null,
                            icon = Icons.Outlined.OfflineBolt,
                            showChevron = false
                        )
                    }

                    item {
                        AppNavigationRow(
                            title = "المحرك النشط",
                            value = "Google LiteRT-LM",
                            subtitle = engineSubtitle,
                            icon = Icons.Default.AutoAwesome,
                            showChevron = false
                        )
                    }
                }

                // 4) Model Management Actions
                AppSectionCard {
                    item {
                        AppNavigationRow(
                            title = if (model != null) "استبدال ملف النموذج" else "اختيار ملف النموذج",
                            subtitle = if (aiState.isImportingModel) {
                                "جارٍ الاستيراد..."
                            } else {
                                "اختيار ملف نموذج بصيغة .litertlm أو .task من ذاكرة الجهاز"
                            },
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
                                subtitle = when {
                                    onUnloadModelClick != null && justUnloaded ->
                                        "تم تفريغ النموذج من الذاكرة العشوائية مع الإبقاء على الملف"
                                    onUnloadModelClick != null ->
                                        "تحرير الذاكرة العشوائية (RAM) دون حذف ملف النموذج"
                                    else ->
                                        "تُفرّغ الذاكرة تلقائياً عند مغادرة البحث أو الخمول مع الإبقاء على الملف"
                                },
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
                                subtitle = "حذف نسخة النموذج من ذاكرة التطبيق وتفريغ مساحة التخزين",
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

                // 5) Offline Privacy Notice
                AppSectionCard {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "الخصوصية والأمان بدون إنترنت",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary
                            )
                            Text(
                                text = "تتم جميع معالجات الذكاء الاصطناعي محلياً بنسبة 100% على عتاد جهازك فقط، دون إرسال أي بايت أو كلمة بحث أو نص ملف إلى أي خادم خارجي نهائياً، مع انعدام تام لأي إذن إنترنت في التطبيق.",
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                color = colors.textSecondary
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}
