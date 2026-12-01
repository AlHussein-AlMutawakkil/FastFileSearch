package com.example.fastfilesearch.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import com.example.fastfilesearch.ai.AndroidAiMemoryChecker
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fastfilesearch.ai.AiBackendType
import com.example.fastfilesearch.ai.AiInstructionPreset
import com.example.fastfilesearch.ai.AiReportStyle
import com.example.fastfilesearch.ai.AiReportUiState
import com.example.fastfilesearch.ai.CitationTarget
import com.example.fastfilesearch.model.SearchResult
import com.example.fastfilesearch.security.AppLockManager
import com.example.fastfilesearch.ui.designsystem.AppDesignTokens
import com.example.fastfilesearch.ui.designsystem.AppPrimaryButton
import com.example.fastfilesearch.ui.designsystem.AppSecondaryButton
import com.example.fastfilesearch.ui.designsystem.LocalAppColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Clean and simplified AI Report Tab:
 * 1. Unified top toolbar: Style Toggle (مختصر / تفصيلي), Regenerate/Stop, Copy, Share, Export
 *    with a subtle progress indicator during generation.
 * 2. Exactly one continuous card titled "تقرير الذكاء الاصطناعي" displaying the full RTL Markdown report,
 *    or a direct local model import prompt when no model is imported yet.
 */
@Composable
fun AiReportTabContent(
    query: String,
    displayedResults: List<SearchResult>,
    aiState: AiReportUiState,
    bottomContentPadding: Dp,
    lockManager: AppLockManager,
    onChangeStyle: (AiReportStyle) -> Unit,
    onRegenerate: () -> Unit,
    onStopGeneration: () -> Unit,
    onProceedDespiteLowRam: () -> Unit,
    onPickModelClick: () -> Unit,
    onNavigateToCitation: (CitationTarget) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    onSelectInstructionPreset: ((AiInstructionPreset) -> Unit)? = null,
    onNavigateToAiSettings: (() -> Unit)? = null
) {
    val colors = LocalAppColors.current
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    val exportTextLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            val content = buildExportableReportText(query, aiState)
            coroutineScope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { os ->
                            os.write(content.toByteArray(Charsets.UTF_8))
                            os.flush()
                        } ?: throw IllegalStateException("تعذر فتح مسار الحفظ")
                    }
                    onShowMessage("تم تصدير التقرير النصي بنجاح")
                } catch (e: Exception) {
                    onShowMessage("فشل تصدير التقرير: ${e.localizedMessage}")
                }
            }
        }
    }

    val fullExportableText = remember(query, aiState.generatedReportText) {
        buildExportableReportText(query, aiState)
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Unified Top Command Bar
            AiUnifiedToolbarCard(
                aiState = aiState,
                hasExportableContent = fullExportableText.isNotBlank(),
                onChangeStyle = onChangeStyle,
                onRegenerate = onRegenerate,
                onStopGeneration = onStopGeneration,
                onCopyReport = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("تقرير البحث الذكي", fullExportableText))
                    onShowMessage("تم نسخ التقرير إلى الحافظة")
                },
                onShareReport = {
                    lockManager.suppressNextLockOnce()
                    try {
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            putExtra(Intent.EXTRA_TEXT, fullExportableText)
                            type = "text/plain"
                        }
                        val chooser = Intent.createChooser(sendIntent, "مشاركة التقرير الذكي")
                        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(chooser)
                    } catch (e: Exception) {
                        lockManager.clearSuppressedLock()
                        onShowMessage("تعذر فتح نافذة المشاركة")
                    }
                },
                onExportText = {
                    lockManager.suppressNextLockOnce()
                    try {
                        val ts = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                        exportTextLauncher.launch("تقرير_الذكاء_الاصطناعي_$ts.txt")
                    } catch (e: Exception) {
                        lockManager.clearSuppressedLock()
                        onShowMessage("تعذر فتح نافذة حفظ الملف")
                    }
                },
                onSelectInstructionPreset = onSelectInstructionPreset
            )

            // 2. Single Continuous Card: "تقرير الذكاء الاصطناعي"
            SingleAiReportCard(
                aiState = aiState,
                displayedResults = displayedResults,
                onPickModelClick = onPickModelClick,
                onRegenerate = onRegenerate,
                onProceedDespiteLowRam = onProceedDespiteLowRam,
                onNavigateToCitation = onNavigateToCitation
            )

            Spacer(modifier = Modifier.height(bottomContentPadding + 16.dp))
        }
    }
}

/**
 * Unified top toolbar containing:
 * - Style Toggle: [مختصر | تفصيلي]
 * - Regenerate / Stop
 * - Copy
 * - Share
 * - Export
 * - Subtle linear progress bar during active generation
 */
@Composable
private fun AiUnifiedToolbarCard(
    aiState: AiReportUiState,
    hasExportableContent: Boolean,
    onChangeStyle: (AiReportStyle) -> Unit,
    onRegenerate: () -> Unit,
    onStopGeneration: () -> Unit,
    onCopyReport: () -> Unit,
    onShareReport: () -> Unit,
    onExportText: () -> Unit,
    onSelectInstructionPreset: ((AiInstructionPreset) -> Unit)? = null
) {
    val colors = LocalAppColors.current
    val context = LocalContext.current
    var showPresetMenu by remember { mutableStateOf(false) }

    val liveRamStatus by produceState(
        initialValue = remember { AndroidAiMemoryChecker(context).checkMemoryForModel(0L) },
        key1 = aiState.isGenerating,
        key2 = aiState.isLoadingModel
    ) {
        val checker = AndroidAiMemoryChecker(context)
        while (aiState.isGenerating || aiState.isLoadingModel) {
            value = checker.checkMemoryForModel(0L)
            delay(1000)
        }
        value = checker.checkMemoryForModel(0L)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppDesignTokens.CardCornerRadius))
            .background(colors.cardBackground)
            .border(
                AppDesignTokens.DividerThickness,
                colors.divider,
                RoundedCornerShape(AppDesignTokens.CardCornerRadius)
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Row 1: Style Toggle [مختصر | تفصيلي] & Instructions Preset Selector directly beside it
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Style Toggle: مختصر / تفصيلي
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.segmentedContainer)
                    .padding(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AiReportStyle.entries.forEach { style ->
                    val isSelected = aiState.reportStyle == style
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) colors.segmentedActive else Color.Transparent)
                            .clickable { onChangeStyle(style) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = style.displayNameArabic,
                            fontSize = 12.5.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) colors.textPrimary else colors.textSecondary
                        )
                    }
                }
            }

            // Instructions Preset Selector: directly beside [مختصر | تفصيلي]
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.segmentedContainer)
                        .clickable { showPresetMenu = true }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Description,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = aiState.activeInstructionPreset.title,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }

                DropdownMenu(
                    expanded = showPresetMenu,
                    onDismissRequest = { showPresetMenu = false },
                    modifier = Modifier.background(colors.elevatedSurface)
                ) {
                    aiState.instructionPresets.forEach { preset ->
                        val isSelected = preset.id == aiState.activeInstructionPreset.id
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = preset.title,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSelected) colors.controlActiveBackground else colors.textPrimary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            onClick = {
                                showPresetMenu = false
                                onSelectInstructionPreset?.invoke(preset)
                            }
                        )
                    }
                }
            }
        }

        // Row 2: Action Buttons & Compact Inline RAM Bar in one unified row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Action Buttons (Right in RTL)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (aiState.isGenerating) {
                    // Stop Button
                    Row(
                        modifier = Modifier
                            .height(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.controlActiveBackground)
                            .clickable(onClick = onStopGeneration)
                            .padding(horizontal = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = "إيقاف",
                            tint = colors.controlActiveContent,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "إيقاف",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.controlActiveContent
                        )
                    }
                } else {
                    // Regenerate Button
                    AiToolbarIconButton(
                        icon = Icons.Default.Refresh,
                        label = "إعادة",
                        onClick = onRegenerate
                    )
                }

                // Copy
                AiToolbarIconButton(
                    icon = Icons.Outlined.ContentCopy,
                    label = "نسخ",
                    enabled = hasExportableContent,
                    onClick = onCopyReport
                )

                // Share
                AiToolbarIconButton(
                    icon = Icons.Outlined.Share,
                    label = "مشاركة",
                    enabled = hasExportableContent,
                    onClick = onShareReport
                )

                // Export
                AiToolbarIconButton(
                    icon = Icons.Outlined.FileDownload,
                    label = "تصدير",
                    enabled = hasExportableContent,
                    onClick = onExportText
                )
            }

            // Compact inline RAM indicator (Left in RTL, same row as action buttons)
            val usedRamBytes = (liveRamStatus.totalRamBytes - liveRamStatus.availableRamBytes).coerceAtLeast(0L)
            CompactInlineRamIndicator(
                usedBytes = usedRamBytes,
                totalBytes = liveRamStatus.totalRamBytes,
                modifier = Modifier.weight(1f)
            )
        }

        // Generation / loading progress indicator only (full card width)
        if (aiState.isGenerating || aiState.isLoadingModel) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(CircleShape),
                color = colors.controlActiveBackground,
                trackColor = colors.divider
            )
        }
    }
}

@Composable
private fun CompactInlineRamIndicator(
    usedBytes: Long,
    totalBytes: Long,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current

    val rawRatio = if (totalBytes > 0L) {
        (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val animatedRatio by animateFloatAsState(
        targetValue = rawRatio,
        animationSpec = tween(durationMillis = 350),
        label = "inlineRamRatio"
    )

    val usedPercent = (rawRatio * 100).toInt().coerceIn(0, 100)
    val usedGbDouble = usedBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
    val totalGbDouble = totalBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)

    val usedGbStr = String.format(Locale.US, "%.1f", usedGbDouble)
    val totalGbStr = if (kotlin.math.abs(totalGbDouble - kotlin.math.round(totalGbDouble)) < 0.08) {
        kotlin.math.round(totalGbDouble).toLong().toString()
    } else {
        String.format(Locale.US, "%.1f", totalGbDouble)
    }

    val targetColor = when {
        rawRatio > 0.88f -> Color(0xFFE53935)
        rawRatio > 0.75f -> Color(0xFFFFA000)
        else -> Color(0xFF2979FF)
    }
    val animatedBarColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(durationMillis = 350),
        label = "inlineRamBarColor"
    )

    val sizeAnnotated = buildAnnotatedString {
        withStyle(
            SpanStyle(
                color = colors.textPrimary,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold
            )
        ) {
            append(usedGbStr)
        }
        withStyle(
            SpanStyle(
                color = colors.textSecondary,
                fontSize = 9.sp,
                fontWeight = FontWeight.Normal
            )
        ) {
            append(" GB/")
        }
        withStyle(
            SpanStyle(
                color = colors.textPrimary,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold
            )
        ) {
            append(totalGbStr)
        }
        withStyle(
            SpanStyle(
                color = colors.textSecondary,
                fontSize = 9.sp,
                fontWeight = FontWeight.Normal
            )
        ) {
            append(" GB")
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "$usedPercent%",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                maxLines = 1,
                softWrap = false
            )

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = sizeAnnotated,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape)
                .background(colors.segmentedContainer.copy(alpha = 0.6f)),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction = animatedRatio.coerceAtLeast(0.02f))
                    .fillMaxHeight()
                    .background(animatedBarColor.copy(alpha = 0.52f))
            )
        }
    }
}

@Composable
private fun AiToolbarIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val colors = LocalAppColors.current

    Box(
        modifier = modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.subCardBackground)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (enabled) colors.textPrimary else colors.textSecondary.copy(alpha = 0.4f),
            modifier = Modifier.size(17.dp)
        )
    }
}

/**
 * Exactly one continuous card titled "تقرير الذكاء الاصطناعي".
 * Displays either the Markdown report or the concise import prompt if no model is loaded.
 */
@Composable
private fun SingleAiReportCard(
    aiState: AiReportUiState,
    displayedResults: List<SearchResult>,
    onPickModelClick: () -> Unit,
    onRegenerate: () -> Unit,
    onProceedDespiteLowRam: () -> Unit,
    onNavigateToCitation: (CitationTarget) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current
    val model = aiState.importedModel

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppDesignTokens.CardCornerRadius))
            .background(colors.cardBackground)
            .border(
                AppDesignTokens.DividerThickness,
                colors.divider,
                RoundedCornerShape(AppDesignTokens.CardCornerRadius)
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Card Header: "تقرير الذكاء الاصطناعي"
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = colors.textPrimary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "تقرير الذكاء الاصطناعي",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
            }

            val backendShortText = when {
                aiState.activeBackend == AiBackendType.GPU -> "GPU"
                aiState.activeBackend == AiBackendType.CPU -> "CPU"
                model?.isGguf == true -> "CPU"
                else -> null
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when {
                    aiState.isGenerating -> {
                        Text(
                            text = "جارٍ التوليد...",
                            fontSize = 12.sp,
                            color = colors.textSecondary
                        )
                    }
                    aiState.isLoadingModel -> {
                        Text(
                            text = "جارٍ التهيئة...",
                            fontSize = 12.sp,
                            color = colors.textSecondary
                        )
                    }
                    aiState.isFromCache -> {
                        Text(
                            text = "محفوظ",
                            fontSize = 12.sp,
                            color = colors.textSecondary
                        )
                    }
                }
                if (backendShortText != null) {
                    Text(
                        text = backendShortText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textSecondary
                    )
                }
            }
        }

        HorizontalDivider(color = colors.divider, thickness = AppDesignTokens.DividerThickness)

        // Card Content
        when {
            // Case 1: No local model imported yet
            model == null -> {
                NoModelPromptContent(
                    isImporting = aiState.isImportingModel,
                    importStatusText = aiState.importStatusText,
                    importProgress = aiState.importProgress,
                    onPickModelClick = onPickModelClick
                )
            }

            // Case 2: Model import in progress
            aiState.isImportingModel -> {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = aiState.importStatusText.ifBlank { "جارٍ استيراد ملف النموذج المحلي..." },
                        fontSize = 13.5.sp,
                        color = colors.textPrimary
                    )
                    LinearProgressIndicator(
                        progress = { if (aiState.importProgress > 0f) aiState.importProgress else 0f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                        color = colors.controlActiveBackground,
                        trackColor = colors.divider
                    )
                }
            }

            // Case 3: RAM warning
            aiState.ramWarningStatus != null -> {
                val ramWarn = aiState.ramWarningStatus
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Memory,
                            contentDescription = null,
                            tint = colors.textPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "تنبيه الذاكرة العشوائية (RAM)",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                    }

                    Text(
                        text = ramWarn.buildWarningMessage(),
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = colors.textSecondary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AppSecondaryButton(
                            text = "إعادة الفحص",
                            onClick = onRegenerate,
                            modifier = Modifier.weight(1f)
                        )
                        AppPrimaryButton(
                            text = "المتابعة على أي حال",
                            onClick = onProceedDespiteLowRam,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Case 4: Error during generation
            !aiState.errorMessage.isNullOrBlank() -> {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            tint = colors.textPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = aiState.errorMessage,
                            fontSize = 13.5.sp,
                            color = colors.textPrimary
                        )
                    }
                    AppSecondaryButton(
                        text = "إعادة المحاولة",
                        onClick = onRegenerate
                    )
                }
            }

            // Case 5: Normal generation / Report display
            else -> {
                val sanitizedReport = remember(aiState.generatedReportText) {
                    AiMarkdownSanitizer.sanitizeForDisplay(aiState.generatedReportText)
                }

                when {
                    sanitizedReport.isNotBlank() -> {
                        RtlMarkdownReportView(
                            rawText = aiState.generatedReportText,
                            displayedResults = displayedResults,
                            citationMap = aiState.preAnalysis?.llmPayload?.citationMap.orEmpty(),
                            onNavigateToCitation = onNavigateToCitation
                        )

                        // If user stopped generation, display subtle indicator
                        if (aiState.isGenerationStopped && !aiState.isGenerating) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(colors.subCardBackground)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "تم إيقاف التوليد.",
                                    fontSize = 12.sp,
                                    color = colors.textSecondary
                                )
                                Text(
                                    text = "إعادة التوليد",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textPrimary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable(onClick = onRegenerate)
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    aiState.isLoadingModel -> {
                        Text(
                            text = "جارٍ تهيئة النموذج المحلي (${model.fileName})...",
                            fontSize = 13.5.sp,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    }

                    aiState.isGenerating -> {
                        Text(
                            text = "جارٍ صياغة التقرير الذكي محلياً...",
                            fontSize = 13.5.sp,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    }

                    else -> {
                        Text(
                            text = "لا يتوفر نص للتقرير حالياً.",
                            fontSize = 13.5.sp,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Concise prompt displayed inside the single card when no local model is imported yet.
 */
@Composable
private fun NoModelPromptContent(
    isImporting: Boolean,
    importStatusText: String,
    importProgress: Float,
    onPickModelClick: () -> Unit
) {
    val colors = LocalAppColors.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "يتطلب توليد التقرير الذكي استيراد نموذج ذكاء اصطناعي محلي يعمل بدون إنترنت (.litertlm أو .task أو .gguf).",
            fontSize = 13.5.sp,
            lineHeight = 21.sp,
            color = colors.textSecondary,
            textAlign = TextAlign.Center
        )

        if (isImporting) {
            Column(
                modifier = Modifier.fillMaxWidth(0.9f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = importStatusText.ifBlank { "جارٍ استيراد ملف النموذج..." },
                    fontSize = 12.5.sp,
                    color = colors.textPrimary
                )
                LinearProgressIndicator(
                    progress = { if (importProgress > 0f) importProgress else 0f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape),
                    color = colors.controlActiveBackground,
                    trackColor = colors.divider
                )
            }
        } else {
            AppPrimaryButton(
                text = "استيراد ملف النموذج",
                onClick = onPickModelClick
            )
        }
    }
}

private fun buildExportableReportText(
    query: String,
    aiState: AiReportUiState
): String {
    val sanitizedReport = AiMarkdownSanitizer.sanitizeForDisplay(aiState.generatedReportText)
    if (sanitizedReport.isNotBlank()) {
        return buildString {
            append("تقرير الذكاء الاصطناعي (${aiState.reportStyle.displayNameArabic})\n")
            append("موضوع البحث: ").append(query.trim()).append("\n\n")
            append(sanitizedReport)
        }
    }
    return ""
}
