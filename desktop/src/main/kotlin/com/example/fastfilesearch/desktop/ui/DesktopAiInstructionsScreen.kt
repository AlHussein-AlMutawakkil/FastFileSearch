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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fastfilesearch.desktop.ai.DesktopAiInstructionPreset

@Composable
fun DesktopAiInstructionsScreen(
    presets: List<DesktopAiInstructionPreset>,
    activePresetId: String,
    onSelectPreset: (DesktopAiInstructionPreset) -> Unit,
    onSavePreset: (DesktopAiInstructionPreset) -> Unit,
    onDeletePreset: (String) -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalDesktopColors.current

    var isAddingOrEditing by remember { mutableStateOf(false) }
    var editingPreset by remember { mutableStateOf<DesktopAiInstructionPreset?>(null) }
    var presetToDelete by remember { mutableStateOf<DesktopAiInstructionPreset?>(null) }
    var presetToView by remember { mutableStateOf<DesktopAiInstructionPreset?>(null) }

    var formTitle by remember { mutableStateOf("") }
    var formInstructions by remember { mutableStateOf("") }
    var formError by remember { mutableStateOf<String?>(null) }

    if (presetToDelete != null) {
        val target = presetToDelete!!
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            AlertDialog(
                onDismissRequest = { presetToDelete = null },
                containerColor = colors.cardBackground,
                shape = RoundedCornerShape(DesktopDesignTokens.CardCornerRadius),
                title = {
                    Text(
                        text = "حذف قالب التعليمات",
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                },
                text = {
                    Text(
                        text = "هل أنت متأكد من حذف قالب «${target.title}»؟",
                        fontSize = 14.sp,
                        color = colors.textSecondary
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        onDeletePreset(target.id)
                        presetToDelete = null
                    }) {
                        Text("حذف", color = colors.textPrimary, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { presetToDelete = null }) {
                        Text("إلغاء", color = colors.textSecondary)
                    }
                }
            )
        }
    }

    if (presetToView != null) {
        val target = presetToView!!
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            AlertDialog(
                onDismissRequest = { presetToView = null },
                containerColor = colors.cardBackground,
                shape = RoundedCornerShape(DesktopDesignTokens.CardCornerRadius),
                title = {
                    Text(
                        text = target.title,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = target.instructions,
                            fontSize = 13.5.sp,
                            lineHeight = 21.sp,
                            color = colors.textPrimary
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        DesktopSystemActions.copyToClipboard(target.instructions)
                    }) {
                        Text("نسخ النص", color = colors.controlActiveBackground, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { presetToView = null }) {
                        Text("إغلاق", color = colors.textSecondary)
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
                if (isAddingOrEditing) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        IconButton(
                            onClick = { isAddingOrEditing = false },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "رجوع",
                                tint = colors.textPrimary
                            )
                        }
                        Text(
                            text = if (editingPreset != null) "تعديل تعليمة" else "إضافة تعليمة جديدة",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                    }

                    DesktopSectionCard {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            OutlinedTextField(
                                value = formTitle,
                                onValueChange = {
                                    formTitle = it
                                    formError = null
                                },
                                label = { Text("اسم القالب (مثال: تدقيق مالي)") },
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = colors.textPrimary,
                                    unfocusedTextColor = colors.textPrimary,
                                    focusedBorderColor = colors.textPrimary,
                                    unfocusedBorderColor = colors.divider,
                                    focusedLabelColor = colors.textPrimary,
                                    unfocusedLabelColor = colors.textSecondary,
                                    cursorColor = colors.textPrimary
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            )

                            OutlinedTextField(
                                value = formInstructions,
                                onValueChange = {
                                    formInstructions = it
                                    formError = null
                                },
                                label = { Text("نص التعليمات والأوامر") },
                                minLines = 6,
                                maxLines = 12,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = colors.textPrimary,
                                    unfocusedTextColor = colors.textPrimary,
                                    focusedBorderColor = colors.textPrimary,
                                    unfocusedBorderColor = colors.divider,
                                    focusedLabelColor = colors.textPrimary,
                                    unfocusedLabelColor = colors.textSecondary,
                                    cursorColor = colors.textPrimary
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            )

                            if (formError != null) {
                                Text(
                                    text = formError!!,
                                    fontSize = 12.5.sp,
                                    color = colors.dangerText
                                )
                            }

                            TextButton(
                                onClick = {
                                    formInstructions = DesktopAiInstructionPreset.DEFAULT_INSTRUCTIONS_TEXT
                                    formError = null
                                },
                                modifier = Modifier.align(Alignment.End)
                            ) {
                                Text(
                                    text = "استخدام النص الافتراضي كمسودة",
                                    fontSize = 12.5.sp,
                                    color = colors.controlActiveBackground,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        DesktopPrimaryButton(
                            text = "حفظ التعليمة",
                            onClick = {
                                val title = formTitle.trim()
                                val text = formInstructions.trim()
                                if (title.isNotBlank() && text.isNotBlank()) {
                                    val updated = if (editingPreset != null) {
                                        editingPreset!!.copy(title = title, instructions = text)
                                    } else {
                                        DesktopAiInstructionPreset.createCustom(title, text)
                                    }
                                    onSavePreset(updated)
                                    isAddingOrEditing = false
                                } else {
                                    formError = "يرجى كتابة اسم القالب ونص التعليمات"
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )

                        DesktopSecondaryButton(
                            text = "إلغاء",
                            onClick = { isAddingOrEditing = false },
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "رجوع",
                                    tint = colors.textPrimary
                                )
                            }
                            Text(
                                text = "التعليمات",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary
                            )
                        }

                        DesktopPrimaryButton(
                            text = "إضافة تعليمة",
                            icon = Icons.Default.Add,
                            onClick = {
                                editingPreset = null
                                formTitle = ""
                                formInstructions = ""
                                formError = null
                                isAddingOrEditing = true
                            }
                        )
                    }

                    DesktopSectionCard {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            presets.forEachIndexed { index, preset ->
                                val isSelected = preset.id == activePresetId
                                if (index > 0) {
                                    HorizontalDivider(color = colors.divider, thickness = DesktopDesignTokens.DividerThickness)
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectPreset(preset) }
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = preset.title,
                                            fontSize = 15.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = colors.textPrimary
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = preset.instructions.replace("\n", " ").trim(),
                                            fontSize = 12.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = colors.textSecondary
                                        )
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (preset.isDefault) {
                                            IconButton(
                                                onClick = { presetToView = preset },
                                                modifier = Modifier.size(34.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Visibility,
                                                    contentDescription = "عرض",
                                                    tint = colors.textSecondary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        } else {
                                            IconButton(
                                                onClick = {
                                                    editingPreset = preset
                                                    formTitle = preset.title
                                                    formInstructions = preset.instructions
                                                    formError = null
                                                    isAddingOrEditing = true
                                                },
                                                modifier = Modifier.size(34.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Edit,
                                                    contentDescription = "تعديل",
                                                    tint = colors.textSecondary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            IconButton(
                                                onClick = { presetToDelete = preset },
                                                modifier = Modifier.size(34.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.DeleteOutline,
                                                    contentDescription = "حذف",
                                                    tint = colors.textSecondary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.width(6.dp))

                                        if (isSelected) {
                                            Box(
                                                modifier = Modifier
                                                    .size(20.dp)
                                                    .clip(CircleShape)
                                                    .background(colors.controlActiveBackground),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = "محدد",
                                                    tint = colors.controlActiveContent,
                                                    modifier = Modifier.size(12.dp)
                                                )
                                            }
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .size(20.dp)
                                                    .clip(CircleShape)
                                                    .background(colors.divider)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
