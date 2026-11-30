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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fastfilesearch.ai.AiInstructionPreset
import com.example.fastfilesearch.ui.designsystem.AppDesignTokens
import com.example.fastfilesearch.ui.designsystem.AppPrimaryButton
import com.example.fastfilesearch.ui.designsystem.AppSecondaryButton
import com.example.fastfilesearch.ui.designsystem.AppSectionCard
import com.example.fastfilesearch.ui.designsystem.AppTopBar
import com.example.fastfilesearch.ui.designsystem.LocalAppColors

/**
 * Dedicated Full Screen for AI Instructions ("التعليمات"):
 * Styled exactly like the approved Settings screens (such as DefaultSearchMethodScreen):
 * - Flat AppTopBar with Back button (right in RTL) and (+) icon on the left (actions).
 * - Full AppSectionCard displaying all instruction presets with clean selection indicators.
 * - In-screen Add / Edit view conforming 100% to approved design system colors and tokens.
 */
@Composable
fun AiInstructionsScreen(
    presets: List<AiInstructionPreset>,
    activePresetId: String,
    onSelectPreset: (AiInstructionPreset) -> Unit,
    onSavePreset: (AiInstructionPreset) -> Unit,
    onDeletePreset: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current
    val context = LocalContext.current

    var isAddingOrEditing by remember { mutableStateOf(false) }
    var editingPreset by remember { mutableStateOf<AiInstructionPreset?>(null) }
    var presetToDelete by remember { mutableStateOf<AiInstructionPreset?>(null) }
    var presetToView by remember { mutableStateOf<AiInstructionPreset?>(null) }

    var formTitle by remember { mutableStateOf("") }
    var formInstructions by remember { mutableStateOf("") }

    // Intercept back key when in editing mode
    BackHandler {
        if (isAddingOrEditing) {
            isAddingOrEditing = false
        } else {
            onBack()
        }
    }

    // Delete Confirmation Dialog (using design system colors)
    if (presetToDelete != null) {
        val target = presetToDelete!!
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            AlertDialog(
                onDismissRequest = { presetToDelete = null },
                containerColor = colors.cardBackground,
                shape = RoundedCornerShape(AppDesignTokens.CardCornerRadius),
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

    // View Details Dialog for Read-Only / Default Presets
    if (presetToView != null) {
        val target = presetToView!!
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            AlertDialog(
                onDismissRequest = { presetToView = null },
                containerColor = colors.cardBackground,
                shape = RoundedCornerShape(AppDesignTokens.CardCornerRadius),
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
                            lineHeight = 20.sp,
                            color = colors.textPrimary
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("تعليمات ${target.title}", target.instructions))
                        Toast.makeText(context, "تم نسخ النص إلى الحافظة", Toast.LENGTH_SHORT).show()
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
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(colors.screenBackground)
                .navigationBarsPadding()
        ) {
            if (isAddingOrEditing) {
                // ==========================================
                // Mode B: Add / Edit Screen (Design System)
                // ==========================================
                AppTopBar(
                    title = if (editingPreset != null) "تعديل تعليمة" else "إضافة تعليمة جديدة",
                    onBack = { isAddingOrEditing = false }
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    AppSectionCard {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Text(
                                    text = "توجيهات وأوامر الذكاء الاصطناعي",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textPrimary
                                )
                                Text(
                                    text = "اكتب أسلوب التحليل والتركيز المطلوب من النموذج أثناء إعداد التقرير:",
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                    color = colors.textSecondary
                                )

                                OutlinedTextField(
                                    value = formTitle,
                                    onValueChange = { formTitle = it },
                                    label = { Text("اسم القالب (مثال: تدقيق مالي)") },
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = colors.textPrimary,
                                        unfocusedTextColor = colors.textPrimary,
                                        focusedBorderColor = colors.textPrimary,
                                        unfocusedBorderColor = colors.divider,
                                        focusedLabelColor = colors.textPrimary,
                                        unfocusedLabelColor = colors.textSecondary,
                                        cursorColor = colors.textPrimary,
                                        focusedContainerColor = colors.cardBackground,
                                        unfocusedContainerColor = colors.cardBackground
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                OutlinedTextField(
                                    value = formInstructions,
                                    onValueChange = { formInstructions = it },
                                    label = { Text("نص التعليمات والأوامر") },
                                    minLines = 6,
                                    maxLines = 10,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = colors.textPrimary,
                                        unfocusedTextColor = colors.textPrimary,
                                        focusedBorderColor = colors.textPrimary,
                                        unfocusedBorderColor = colors.divider,
                                        focusedLabelColor = colors.textPrimary,
                                        unfocusedLabelColor = colors.textSecondary,
                                        cursorColor = colors.textPrimary,
                                        focusedContainerColor = colors.cardBackground,
                                        unfocusedContainerColor = colors.cardBackground
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                TextButton(
                                    onClick = {
                                        formInstructions = AiInstructionPreset.DEFAULT_INSTRUCTIONS_TEXT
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
                    }

                    // Action Buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AppPrimaryButton(
                            text = "حفظ التعليمة",
                            onClick = {
                                val title = formTitle.trim()
                                val text = formInstructions.trim()
                                if (title.isNotBlank() && text.isNotBlank()) {
                                    val updated = if (editingPreset != null) {
                                        editingPreset!!.copy(title = title, instructions = text)
                                    } else {
                                        AiInstructionPreset.createCustom(title, text)
                                    }
                                    onSavePreset(updated)
                                    isAddingOrEditing = false
                                } else {
                                    Toast.makeText(context, "يرجى كتابة اسم القالب ونص التعليمات", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )

                        AppSecondaryButton(
                            text = "إلغاء",
                            onClick = { isAddingOrEditing = false },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            } else {
                // ==========================================
                // Mode A: Instructions Presets List Screen
                // ==========================================
                AppTopBar(
                    title = "التعليمات",
                    onBack = onBack,
                    actions = {
                        IconButton(
                            onClick = {
                                editingPreset = null
                                formTitle = ""
                                formInstructions = ""
                                isAddingOrEditing = true
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "إضافة تعليمة جديدة",
                                tint = colors.textPrimary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    AppSectionCard {
                        presets.forEach { preset ->
                            val isSelected = preset.id == activePresetId
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectPreset(preset) }
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    // Right side in RTL: Title & Subtitle snippet
                                    Column(
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(
                                            text = preset.title,
                                            fontSize = 15.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = colors.textPrimary
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = preset.instructions.replace("\n", " ").trim(),
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = colors.textSecondary
                                        )
                                    }

                                    // Left side in RTL: Action buttons + Selection indicator
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (preset.isDefault) {
                                            IconButton(
                                                onClick = { presetToView = preset },
                                                modifier = Modifier.size(36.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Visibility,
                                                    contentDescription = "عرض التعليمات الافتراضية",
                                                    tint = colors.textSecondary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        } else {
                                            IconButton(
                                                onClick = {
                                                    editingPreset = preset
                                                    formTitle = preset.title
                                                    formInstructions = preset.instructions
                                                    isAddingOrEditing = true
                                                },
                                                modifier = Modifier.size(36.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Edit,
                                                    contentDescription = "تعديل",
                                                    tint = colors.textSecondary,
                                                    modifier = Modifier.size(19.dp)
                                                )
                                            }

                                            IconButton(
                                                onClick = { presetToDelete = preset },
                                                modifier = Modifier.size(36.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.DeleteOutline,
                                                    contentDescription = "حذف",
                                                    tint = colors.textSecondary,
                                                    modifier = Modifier.size(19.dp)
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.width(4.dp))

                                        // Selection Radio / Check Circle (matching AppSelectableRow)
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
                                                    .background(colors.switchInactiveTrack)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Text(
                        text = "تحدد التعليمات أسلوب التحليل وأوامر النظام للذكاء الاصطناعي. يمكنك اختيار أحد القوالب أو إضافة تعليمات جديدة حسب تخصصك بنقر زر (+) في الأعلى.",
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        }
    }
}
