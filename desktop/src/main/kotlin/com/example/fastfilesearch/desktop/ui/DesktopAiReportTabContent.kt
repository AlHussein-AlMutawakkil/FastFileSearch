package com.example.fastfilesearch.desktop.ui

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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Memory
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fastfilesearch.desktop.ai.DesktopAiBackendType
import com.example.fastfilesearch.desktop.ai.DesktopAiInstructionPreset
import com.example.fastfilesearch.desktop.ai.DesktopAiReportStyle
import com.example.fastfilesearch.desktop.ai.DesktopAiReportUiState
import com.example.fastfilesearch.desktop.ai.WindowsDesktopAiMemoryChecker
import com.example.fastfilesearch.desktop.model.SearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DesktopAiReportTabContent(
    query: String,
    displayedResults: List<SearchResult>,
    aiState: DesktopAiReportUiState,
    onChangeStyle: (DesktopAiReportStyle) -> Unit,
    onRegenerate: () -> Unit,
    onStopGeneration: () -> Unit,
    onProceedDespiteLowRam: () -> Unit,
    onPickModelClick: () -> Unit,
    onSelectInstructionPreset: (DesktopAiInstructionPreset) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalDesktopColors.current
    val coroutineScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    val fullExportableText = remember(query, aiState.reportStyle, aiState.generatedReportText) {
        buildExportableReportText(query, aiState)
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Unified Top Command Bar
            DesktopAiUnifiedToolbarCard(
                aiState = aiState,
                hasExportableContent = fullExportableText.isNotBlank(),
                onChangeStyle = onChangeStyle,
                onRegenerate = onRegenerate,
                onStopGeneration = onStopGeneration,
                onCopyReport = {
                    DesktopSystemActions.copyToClipboard(fullExportableText)
                    onShowMessage("تم نسخ التقرير إلى الحافظة")
                },
                onExportText = {
                    val ts = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                    val target: File? = DesktopAiFileDialogs.pickSaveTextFile("تقرير_الذكاء_الاصطناعي_$ts.txt")
                    if (target != null) {
                        val content = fullExportableText
                        coroutineScope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    target.writeText(content, Charsets.UTF_8)
                                }
                                onShowMessage("تم تصدير التقرير النصي بنجاح")
                            } catch (e: Exception) {
                                onShowMessage("فشل تصدير التقرير: ${e.localizedMessage}")
                            }
                        }
                    }
                },
                onSelectInstructionPreset = onSelectInstructionPreset
            )

            // 2. Single Continuous Card: "تقرير الذكاء الاصطناعي"
            DesktopSingleAiReportCard(
                aiState = aiState,
                displayedResults = displayedResults,
                onPickModelClick = onPickModelClick,
                onRegenerate = onRegenerate,
                onProceedDespiteLowRam = onProceedDespiteLowRam
            )
        }
    }
}

@Composable
private fun DesktopAiUnifiedToolbarCard(
    aiState: AiReportUiStateAlias,
    hasExportableContent: Boolean,
    onChangeStyle: (DesktopAiReportStyle) -> Unit,
    onRegenerate: () -> Unit,
    onStopGeneration: () -> Unit,
    onCopyReport: () -> Unit,
    onExportText: () -> Unit,
    onSelectInstructionPreset: (DesktopAiInstructionPreset) -> Unit
) {
    val colors = LocalDesktopColors.current
    val memoryChecker = remember { WindowsDesktopAiMemoryChecker() }
    var showPresetMenu by remember { mutableStateOf(false) }

    val liveRamStatus by produceState(
        initialValue = memoryChecker.checkMemoryForModel(0L),
        key1 = aiState.isGenerating,
        key2 = aiState.isLoadingModel
    ) {
        while (aiState.isGenerating || aiState.isLoadingModel) {
            value = memoryChecker.checkMemoryForModel(0L)
            delay(1000)
        }
        value = memoryChecker.checkMemoryForModel(0L)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(DesktopDesignTokens.CardCornerRadius))
            .background(colors.cardBackground)
            .border(
                DesktopDesignTokens.DividerThickness,
                colors.divider,
                RoundedCornerShape(DesktopDesignTokens.CardCornerRadius)
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Unified Single Row: Style Toggle [مختصر | تفصيلي] + Instructions Dropdown + Action Buttons + Compact Inline RAM Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Compact Style Toggle [مختصر | تفصيلي]
            Row(
                modifier = Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.subCardBackground)
                    .padding(3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                DesktopAiReportStyle.entries.forEach { style ->
                    val isSelected = aiState.reportStyle == style
                    Box(
                        modifier = Modifier
                            .height(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) colors.cardBackground else Color.Transparent)
                            .clickable { onChangeStyle(style) }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = style.displayNameArabic,
                            fontSize = 12.5.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) colors.textPrimary else colors.textSecondary,
                            maxLines = 1
                        )
                    }
                }
            }

            // 2. Instructions Preset Selector Dropdown
            Box {
                Row(
                    modifier = Modifier
                        .height(36.dp)
                        .widthIn(min = 140.dp, max = 210.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.subCardBackground)
                        .clickable { showPresetMenu = true }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f, fill = false)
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
                    modifier = Modifier.background(colors.cardBackground)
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
                                onSelectInstructionPreset(preset)
                            }
                        )
                    }
                }
            }

            // 3. Action Buttons (Stop/Regenerate, Copy, Export)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (aiState.isGenerating) {
                    Row(
                        modifier = Modifier
                            .height(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.controlActiveBackground)
                            .clickable(onClick = onStopGeneration)
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = "إيقاف",
                            tint = colors.controlActiveContent,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "إيقاف",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.controlActiveContent
                        )
                    }
                } else {
                    AiToolbarActionIcon(
                        icon = Icons.Default.Refresh,
                        label = "إعادة",
                        onClick = onRegenerate
                    )
                }

                AiToolbarActionIcon(
                    icon = Icons.Outlined.ContentCopy,
                    label = "نسخ",
                    enabled = hasExportableContent,
                    onClick = onCopyReport
                )

                AiToolbarActionIcon(
                    icon = Icons.Outlined.FileDownload,
                    label = "تصدير",
                    enabled = hasExportableContent,
                    onClick = onExportText
                )
            }

            // 4. Compact Inline RAM Bar
            val usedRamBytes = (liveRamStatus.totalRamBytes - liveRamStatus.availableRamBytes).coerceAtLeast(0L)
            DesktopCompactInlineRamIndicator(
                usedBytes = usedRamBytes,
                totalBytes = liveRamStatus.totalRamBytes,
                modifier = Modifier.weight(1f).widthIn(min = 150.dp)
            )
        }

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

private typealias AiReportUiStateAlias = DesktopAiReportUiState

@Composable
private fun DesktopCompactInlineRamIndicator(
    usedBytes: Long,
    totalBytes: Long,
    modifier: Modifier = Modifier
) {
    val colors = LocalDesktopColors.current

    val rawRatio = if (totalBytes > 0L) {
        (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val animatedRatio by animateFloatAsState(
        targetValue = rawRatio,
        animationSpec = tween(durationMillis = 350),
        label = "desktopInlineRamRatio"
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
        label = "desktopInlineRamBarColor"
    )

    val sizeAnnotated = buildAnnotatedString {
        withStyle(SpanStyle(color = colors.textPrimary, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)) {
            append(usedGbStr)
        }
        withStyle(SpanStyle(color = colors.textSecondary, fontSize = 9.sp, fontWeight = FontWeight.Normal)) {
            append(" GB/")
        }
        withStyle(SpanStyle(color = colors.textPrimary, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)) {
            append(totalGbStr)
        }
        withStyle(SpanStyle(color = colors.textSecondary, fontSize = 9.sp, fontWeight = FontWeight.Normal)) {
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
                text = if (totalBytes > 0L) "$usedPercent%" else "—",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                maxLines = 1,
                softWrap = false
            )

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = if (totalBytes > 0L) sizeAnnotated else buildAnnotatedString { append("—") },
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
                .background(colors.subCardBackground.copy(alpha = 0.85f)),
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
private fun AiToolbarActionIcon(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    val colors = LocalDesktopColors.current
    FluentTooltip(label) {
        Box(
            modifier = Modifier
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
}

@Composable
private fun DesktopSingleAiReportCard(
    aiState: DesktopAiReportUiState,
    displayedResults: List<SearchResult>,
    onPickModelClick: () -> Unit,
    onRegenerate: () -> Unit,
    onProceedDespiteLowRam: () -> Unit
) {
    val colors = LocalDesktopColors.current
    val model = aiState.importedModel

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(DesktopDesignTokens.CardCornerRadius))
            .background(colors.cardBackground)
            .border(
                DesktopDesignTokens.DividerThickness,
                colors.divider,
                RoundedCornerShape(DesktopDesignTokens.CardCornerRadius)
            )
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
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

            val backendShortText = when (aiState.activeBackend) {
                DesktopAiBackendType.GPU -> "GPU"
                DesktopAiBackendType.CPU -> "CPU"
                null -> if (aiState.isLoadingModel) "..." else null
            }
            val backendTooltip = buildString {
                when (aiState.activeBackend) {
                    DesktopAiBackendType.GPU -> append("تسريع الرسوميات (GPU)")
                    DesktopAiBackendType.CPU -> append("المعالج المركزي (CPU)")
                    null -> append("جارٍ تهيئة المحرك...")
                }
                aiState.activeHardwareLabel?.takeIf { it.isNotBlank() }?.let { hw ->
                    append(" — ").append(hw)
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when {
                    aiState.isGenerating -> {
                        Text(text = "جارٍ التوليد...", fontSize = 12.sp, color = colors.textSecondary)
                    }
                    aiState.isLoadingModel -> {
                        Text(text = "جارٍ التهيئة...", fontSize = 12.sp, color = colors.textSecondary)
                    }
                    aiState.isFromCache -> {
                        Text(text = "محفوظ", fontSize = 12.sp, color = colors.textSecondary)
                    }
                }
                if (backendShortText != null) {
                    FluentTooltip(backendTooltip) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(colors.subCardBackground)
                                .border(DesktopDesignTokens.DividerThickness, colors.divider, RoundedCornerShape(4.dp))
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (aiState.activeBackend == DesktopAiBackendType.GPU) {
                                            colors.statusSuccess
                                        } else {
                                            colors.textSecondary.copy(alpha = 0.7f)
                                        }
                                    )
                            )
                            Text(
                                text = backendShortText,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = colors.divider, thickness = DesktopDesignTokens.DividerThickness)

        when {
            model == null -> {
                DesktopNoModelPromptContent(
                    isImporting = aiState.isImportingModel,
                    importStatusText = aiState.importStatusText,
                    importProgress = aiState.importProgress,
                    onPickModelClick = onPickModelClick
                )
            }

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
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                        color = colors.controlActiveBackground,
                        trackColor = colors.divider
                    )
                }
            }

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
                        lineHeight = 20.sp,
                        color = colors.textSecondary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        DesktopSecondaryButton(
                            text = "إعادة الفحص",
                            onClick = onRegenerate,
                            modifier = Modifier.weight(1f)
                        )
                        DesktopPrimaryButton(
                            text = "المتابعة على أي حال",
                            onClick = onProceedDespiteLowRam,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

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
                    DesktopSecondaryButton(
                        text = "إعادة المحاولة",
                        onClick = onRegenerate
                    )
                }
            }

            else -> {
                val sanitizedReport = remember(aiState.generatedReportText) {
                    DesktopAiMarkdownSanitizer.sanitizeForDisplay(aiState.generatedReportText)
                }

                when {
                    sanitizedReport.isNotBlank() -> {
                        DesktopRtlMarkdownReportView(
                            rawText = aiState.generatedReportText,
                            displayedResults = displayedResults,
                            citationMap = aiState.preAnalysis?.llmPayload?.citationMap.orEmpty()
                        )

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

@Composable
private fun DesktopNoModelPromptContent(
    isImporting: Boolean,
    importStatusText: String,
    importProgress: Float,
    onPickModelClick: () -> Unit
) {
    val colors = LocalDesktopColors.current
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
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
                modifier = Modifier.fillMaxWidth(0.7f),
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
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                    color = colors.controlActiveBackground,
                    trackColor = colors.divider
                )
            }
        } else {
            DesktopPrimaryButton(
                text = "استيراد ملف النموذج",
                onClick = onPickModelClick
            )
        }
    }
}

private fun buildExportableReportText(
    query: String,
    aiState: DesktopAiReportUiState
): String {
    val sanitizedReport = DesktopAiMarkdownSanitizer.sanitizeForDisplay(aiState.generatedReportText)
    if (sanitizedReport.isNotBlank()) {
        return buildString {
            append("تقرير الذكاء الاصطناعي (${aiState.reportStyle.displayNameArabic})\n")
            append("موضوع البحث: ").append(query.trim()).append("\n\n")
            append(sanitizedReport)
        }
    }
    return ""
}
