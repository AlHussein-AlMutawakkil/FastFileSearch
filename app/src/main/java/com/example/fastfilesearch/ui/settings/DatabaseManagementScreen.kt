package com.example.fastfilesearch.ui.settings

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fastfilesearch.SearchUiState
import com.example.fastfilesearch.database.AppDataUsageHelper
import com.example.fastfilesearch.database.DatabasePackageMode
import com.example.fastfilesearch.database.PortableDatabasePackageCodec
import com.example.fastfilesearch.edition.EditionConfig
import com.example.fastfilesearch.security.AppLockManager
import com.example.fastfilesearch.ui.components.AppNotificationManager
import com.example.fastfilesearch.ui.designsystem.AppDesignTokens
import com.example.fastfilesearch.ui.designsystem.AppPrimaryButton
import com.example.fastfilesearch.ui.designsystem.AppSecondaryButton
import com.example.fastfilesearch.ui.designsystem.AppSectionCard
import com.example.fastfilesearch.ui.designsystem.AppTopBar
import com.example.fastfilesearch.ui.designsystem.LocalAppColors
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Arrays
import java.util.Date
import java.util.Locale

@Composable
fun DatabaseManagementScreen(
    uiState: SearchUiState,
    lockManager: AppLockManager,
    canExportDatabase: Boolean = true,
    canImportDatabase: Boolean = true,
    onRefreshStorageUsage: () -> Unit,
    onExportDatabaseToUri: (Uri, DatabasePackageMode, CharArray?) -> Unit,
    onImportFileSelected: (Uri) -> Unit,
    onSubmitImportPassword: (CharArray) -> Unit,
    onConfirmPreparedImport: () -> Unit,
    onDismissImportDialogs: () -> Unit,
    onDeleteDatabase: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current

    BackHandler(enabled = !uiState.isDatabaseTransferBusy, onBack = onBack)

    LaunchedEffect(Unit) {
        while (true) {
            onRefreshStorageUsage()
            delay(800L)
        }
    }

    var showExportModeDialog by remember { mutableStateOf(false) }
    var showExportPasswordDialog by remember { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var exportPasswordInput by remember { mutableStateOf("") }
    var exportPasswordConfirm by remember { mutableStateOf("") }
    var exportPasswordError by remember { mutableStateOf<String?>(null) }
    var showExportPasswordText by remember { mutableStateOf(false) }
    var pendingExportMode by remember { mutableStateOf(DatabasePackageMode.APP_ENCRYPTED) }
    var pendingExportPasswordChars by remember { mutableStateOf<CharArray?>(null) }

    var importPasswordInput by remember { mutableStateOf("") }
    var showImportPasswordText by remember { mutableStateOf(false) }
    val latestTransferBusy by rememberUpdatedState(uiState.isDatabaseTransferBusy)

    DisposableEffect(Unit) {
        onDispose {
            pendingExportPasswordChars?.let { Arrays.fill(it, '\u0000') }
            pendingExportPasswordChars = null
            if (!latestTransferBusy) {
                onDismissImportDialogs()
            }
        }
    }

    val createBackupDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val mode = pendingExportMode
        val pwd = pendingExportPasswordChars
        pendingExportPasswordChars = null
        if (uri != null) {
            onExportDatabaseToUri(uri, mode, pwd)
        } else {
            pwd?.let { Arrays.fill(it, '\u0000') }
        }
    }

    val openBackupDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportFileSelected(uri)
        }
    }

    fun launchSaveDocumentFor(mode: DatabasePackageMode, passwordChars: CharArray? = null) {
        pendingExportMode = mode
        pendingExportPasswordChars?.let { Arrays.fill(it, '\u0000') }
        pendingExportPasswordChars = passwordChars
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val defaultName = "${EditionConfig.exportFilePrefix}_$stamp.${mode.extension}"
        lockManager.suppressNextLockOnce()
        try {
            createBackupDocumentLauncher.launch(defaultName)
        } catch (e: Exception) {
            lockManager.clearSuppressedLock()
            pendingExportPasswordChars?.let { Arrays.fill(it, '\u0000') }
            pendingExportPasswordChars = null
            AppNotificationManager.show("تعذر فتح نافذة حفظ الملف: ${e.localizedMessage}")
        }
    }

    val breakdown = uiState.dataUsageBreakdown

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.screenBackground)
            .navigationBarsPadding()
    ) {
        AppTopBar(
            title = "قاعدة البيانات",
            onBack = {
                if (!uiState.isDatabaseTransferBusy) {
                    onBack()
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
            // Card 1: حجم بيانات التطبيق
            AppSectionCard {
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 16.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Storage,
                                contentDescription = null,
                                tint = colors.textPrimary,
                                modifier = Modifier.size(24.dp)
                            )
                            Text(
                                text = "حجم بيانات التطبيق",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.textPrimary
                            )
                        }
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = AppDataUsageHelper.formatBytesEnglish(breakdown.totalAppDataBytes),
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.controlActiveBackground
                            )
                        }
                    }
                }
            }

            if (uiState.isDatabaseTransferBusy) {
                val safeProgress = (uiState.databaseTransferProgress ?: 0f).coerceIn(0f, 1f)
                val percent = (safeProgress * 100f).toInt().coerceIn(0, 100)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AppDesignTokens.CardCornerRadius))
                        .background(colors.cardBackground)
                        .border(AppDesignTokens.DividerThickness, colors.divider, RoundedCornerShape(AppDesignTokens.CardCornerRadius))
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = uiState.databaseTransferStatus ?: "جارٍ التنفيذ...",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = "$percent%",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.controlActiveBackground
                            )
                        }
                    }
                    LinearProgressIndicator(
                        progress = { safeProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = colors.controlActiveBackground,
                        trackColor = colors.divider
                    )
                }
            }

            // Card 2: استيراد وتصدير وحذف قاعدة البيانات (بدون شروحات)
            AppSectionCard {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AppPrimaryButton(
                            text = "تصدير قاعدة البيانات",
                            enabled = !uiState.isDatabaseTransferBusy && uiState.databaseError == null,
                            onClick = {
                                if (!canExportDatabase) {
                                    AppNotificationManager.show("ميزة تصدير قاعدة البيانات غير مشمولة في الترخيص الحالي")
                                } else {
                                    showExportModeDialog = true
                                }
                            }
                        )

                        AppSecondaryButton(
                            text = "استيراد قاعدة البيانات",
                            enabled = !uiState.isDatabaseTransferBusy,
                            onClick = {
                                if (!canImportDatabase) {
                                    AppNotificationManager.show("ميزة استيراد قاعدة البيانات غير مشمولة في الترخيص الحالي")
                                } else {
                                    lockManager.suppressNextLockOnce()
                                    try {
                                        openBackupDocumentLauncher.launch(arrayOf("*/*"))
                                    } catch (e: Exception) {
                                        lockManager.clearSuppressedLock()
                                        AppNotificationManager.show("تعذر فتح مستعرض الملفات: ${e.localizedMessage}")
                                    }
                                }
                            }
                        )

                        AppSecondaryButton(
                            text = "حذف قاعدة البيانات",
                            enabled = !uiState.isDatabaseTransferBusy && uiState.databaseError == null,
                            onClick = { showDeleteConfirmDialog = true }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    // Export Format Selection Dialog (.ffsdb vs .ffslock) without explanations
    if (showExportModeDialog) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            AlertDialog(
                onDismissRequest = { showExportModeDialog = false },
                containerColor = colors.cardBackground,
                shape = RoundedCornerShape(AppDesignTokens.CardCornerRadius),
                title = {
                    Text(
                        text = "نوع ملف التصدير",
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ExportFormatChoiceCard(
                            title = "تصدير مشفّر للتطبيق فقط (.${PortableDatabasePackageCodec.EXT_APP_ENCRYPTED})",
                            icon = Icons.Outlined.Upload,
                            onClick = {
                                showExportModeDialog = false
                                launchSaveDocumentFor(DatabasePackageMode.APP_ENCRYPTED, null)
                            }
                        )
                        ExportFormatChoiceCard(
                            title = "تصدير محمي بكلمة سر (.${PortableDatabasePackageCodec.EXT_PASSWORD_ENCRYPTED})",
                            icon = Icons.Outlined.Lock,
                            onClick = {
                                showExportModeDialog = false
                                exportPasswordInput = ""
                                exportPasswordConfirm = ""
                                exportPasswordError = null
                                showExportPasswordText = false
                                showExportPasswordDialog = true
                            }
                        )
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { showExportModeDialog = false }) {
                        Text("إلغاء", color = colors.textSecondary)
                    }
                }
            )
        }
    }

    // Password setup dialog for .ffslock export
    if (showExportPasswordDialog) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            AlertDialog(
                onDismissRequest = {
                    exportPasswordInput = ""
                    exportPasswordConfirm = ""
                    exportPasswordError = null
                    showExportPasswordDialog = false
                },
                containerColor = colors.cardBackground,
                shape = RoundedCornerShape(AppDesignTokens.CardCornerRadius),
                title = {
                    Text(
                        text = "كلمة سر التصدير (.${PortableDatabasePackageCodec.EXT_PASSWORD_ENCRYPTED})",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = colors.textPrimary
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = exportPasswordInput,
                            onValueChange = {
                                exportPasswordInput = it
                                exportPasswordError = null
                            },
                            singleLine = true,
                            label = { Text("كلمة السر") },
                            visualTransformation = if (showExportPasswordText) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showExportPasswordText = !showExportPasswordText }) {
                                    Icon(
                                        imageVector = if (showExportPasswordText) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = null,
                                        tint = colors.textSecondary
                                    )
                                }
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colors.controlActiveBackground,
                                unfocusedBorderColor = colors.divider,
                                focusedTextColor = colors.textPrimary,
                                unfocusedTextColor = colors.textPrimary
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = exportPasswordConfirm,
                            onValueChange = {
                                exportPasswordConfirm = it
                                exportPasswordError = null
                            },
                            singleLine = true,
                            label = { Text("تأكيد كلمة السر") },
                            visualTransformation = if (showExportPasswordText) VisualTransformation.None else PasswordVisualTransformation(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colors.controlActiveBackground,
                                unfocusedBorderColor = colors.divider,
                                focusedTextColor = colors.textPrimary,
                                unfocusedTextColor = colors.textPrimary
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (exportPasswordError != null) {
                            Text(
                                text = exportPasswordError!!,
                                fontSize = 12.5.sp,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        when {
                            exportPasswordInput.length < 4 -> {
                                exportPasswordError = "يجب أن لا تقل كلمة السر عن 4 أحرف."
                            }
                            exportPasswordInput != exportPasswordConfirm -> {
                                exportPasswordError = "كلمتا السر غير متطابقتين."
                            }
                            else -> {
                                val chars = exportPasswordInput.toCharArray()
                                exportPasswordInput = ""
                                exportPasswordConfirm = ""
                                exportPasswordError = null
                                showExportPasswordDialog = false
                                launchSaveDocumentFor(DatabasePackageMode.PASSWORD_PROTECTED, chars)
                            }
                        }
                    }) {
                        Text("متابعة", color = colors.controlActiveBackground, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        exportPasswordInput = ""
                        exportPasswordConfirm = ""
                        exportPasswordError = null
                        showExportPasswordDialog = false
                    }) {
                        Text("إلغاء", color = colors.textSecondary)
                    }
                }
            )
        }
    }

    // Password prompt dialog when importing a .ffslock file
    if (uiState.pendingImportRequiresPassword && uiState.pendingImportUri != null) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            AlertDialog(
                onDismissRequest = {
                    importPasswordInput = ""
                    onDismissImportDialogs()
                },
                containerColor = colors.cardBackground,
                shape = RoundedCornerShape(AppDesignTokens.CardCornerRadius),
                title = {
                    Text(
                        text = "أدخل كلمة السر (.${PortableDatabasePackageCodec.EXT_PASSWORD_ENCRYPTED})",
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = importPasswordInput,
                            onValueChange = { importPasswordInput = it },
                            singleLine = true,
                            label = { Text("كلمة السر") },
                            visualTransformation = if (showImportPasswordText) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showImportPasswordText = !showImportPasswordText }) {
                                    Icon(
                                        imageVector = if (showImportPasswordText) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = null,
                                        tint = colors.textSecondary
                                    )
                                }
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colors.controlActiveBackground,
                                unfocusedBorderColor = colors.divider,
                                focusedTextColor = colors.textPrimary,
                                unfocusedTextColor = colors.textPrimary
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (!uiState.pendingImportPasswordError.isNullOrBlank()) {
                            Text(
                                text = uiState.pendingImportPasswordError,
                                fontSize = 12.5.sp,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = importPasswordInput.isNotEmpty() && !uiState.isDatabaseTransferBusy,
                        onClick = {
                            val chars = importPasswordInput.toCharArray()
                            importPasswordInput = ""
                            onSubmitImportPassword(chars)
                        }
                    ) {
                        Text("استيراد", color = colors.controlActiveBackground, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        importPasswordInput = ""
                        onDismissImportDialogs()
                    }) {
                        Text("إلغاء", color = colors.textSecondary)
                    }
                }
            )
        }
    }

    // Confirmation dialog with imported counts before atomic replacement
    val preview = uiState.pendingImportPreview
    if (preview != null) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            AlertDialog(
                onDismissRequest = {
                    importPasswordInput = ""
                    onDismissImportDialogs()
                },
                containerColor = colors.cardBackground,
                shape = RoundedCornerShape(AppDesignTokens.CardCornerRadius),
                title = {
                    Text(
                        text = "استيراد قاعدة البيانات",
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.subCardBackground)
                            .border(AppDesignTokens.DividerThickness, colors.divider, RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StorageDetailRow("المجلدات", "${preview.workspacesCount}")
                        StorageDetailRow("الملفات", "${preview.filesCount}")
                        StorageDetailRow("المقاطع", "${preview.segmentsCount}")
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        importPasswordInput = ""
                        onConfirmPreparedImport()
                    }) {
                        Text("تأكيد الاستبدال", color = colors.controlActiveBackground, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        importPasswordInput = ""
                        onDismissImportDialogs()
                    }) {
                        Text("إلغاء", color = colors.textSecondary)
                    }
                }
            )
        }
    }

    // Delete database confirmation dialog
    if (showDeleteConfirmDialog) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirmDialog = false },
                containerColor = colors.cardBackground,
                shape = RoundedCornerShape(AppDesignTokens.CardCornerRadius),
                title = {
                    Text(
                        text = "حذف قاعدة البيانات",
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.subCardBackground)
                            .border(AppDesignTokens.DividerThickness, colors.divider, RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StorageDetailRow("المجلدات", "${uiState.workspaces.size}")
                        StorageDetailRow("الملفات", "${uiState.totalFilesCount}")
                        StorageDetailRow("المقاطع", "${uiState.totalSegmentsCount}")
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        showDeleteConfirmDialog = false
                        onDeleteDatabase()
                    }) {
                        Text("حذف", color = colors.controlActiveBackground, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteConfirmDialog = false }) {
                        Text("إلغاء", color = colors.textSecondary)
                    }
                }
            )
        }
    }
}

@Composable
private fun StorageDetailRow(label: String, value: String) {
    val colors = LocalAppColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = colors.textSecondary
        )
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = colors.textPrimary
        )
    }
}

@Composable
private fun ExportFormatChoiceCard(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    val colors = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.subCardBackground)
            .border(AppDesignTokens.DividerThickness, colors.divider, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.controlActiveBackground,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = title,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = colors.textPrimary
        )
    }
}
