package com.example.fastfilesearch.desktop.ui

import androidx.compose.foundation.background
import com.example.fastfilesearch.desktop.edition.DesktopEditionConfig
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.fastfilesearch.desktop.database.DesktopAppDataUsageBreakdown
import com.example.fastfilesearch.desktop.database.DesktopDataUsageHelper
import com.example.fastfilesearch.desktop.database.DesktopDatabaseImportPreview
import com.example.fastfilesearch.desktop.database.DesktopDatabasePackageMode
import com.example.fastfilesearch.desktop.database.PortableDatabasePackageCodec
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.text.SimpleDateFormat
import java.util.Arrays
import java.util.Date
import java.util.Locale
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.filechooser.FileNameExtensionFilter
import kotlinx.coroutines.delay

internal object DesktopDatabaseFileDialogs {

    fun pickExportTargetFile(
        mode: DesktopDatabasePackageMode,
        parentFrame: Frame? = null
    ): File? {
        val ext = mode.extension
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val defaultName = "${DesktopEditionConfig.current.exportFilePrefix}_$stamp.$ext"
        var selected: File? = null
        val task = Runnable {
            selected = try {
                val fd = FileDialog(parentFrame, "تصدير قاعدة البيانات (.$ext)", FileDialog.SAVE)
                fd.file = defaultName
                fd.isVisible = true
                val dir = fd.directory
                val file = fd.file
                if (!dir.isNullOrBlank() && !file.isNullOrBlank()) {
                    ensureExtension(File(dir, file), ext)
                } else {
                    null
                }
            } catch (_: Throwable) {
                val chooser = JFileChooser()
                chooser.dialogTitle = "تصدير قاعدة البيانات (.$ext)"
                chooser.selectedFile = File(defaultName)
                chooser.fileFilter = FileNameExtensionFilter("${DesktopEditionConfig.current.databaseFileFilterLabel} (*.$ext)", ext)
                if (chooser.showSaveDialog(parentFrame) == JFileChooser.APPROVE_OPTION) {
                    ensureExtension(chooser.selectedFile, ext)
                } else {
                    null
                }
            }
        }
        if (SwingUtilities.isEventDispatchThread()) {
            task.run()
        } else {
            SwingUtilities.invokeAndWait(task)
        }
        return selected
    }

    fun pickImportBackupFile(parentFrame: Frame? = null): File? {
        val ext1 = PortableDatabasePackageCodec.EXT_APP_ENCRYPTED
        val ext2 = PortableDatabasePackageCodec.EXT_PASSWORD_ENCRYPTED
        var selected: File? = null
        val task = Runnable {
            selected = try {
                val fd = FileDialog(parentFrame, "استيراد قاعدة البيانات (.$ext1 / .$ext2)", FileDialog.LOAD)
                fd.file = "*.$ext1;*.$ext2"
                fd.setFilenameFilter { _, name ->
                    val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    ext == ext1 || ext == ext2
                }
                fd.isVisible = true
                val dir = fd.directory
                val file = fd.file
                if (!dir.isNullOrBlank() && !file.isNullOrBlank()) File(dir, file) else null
            } catch (_: Throwable) {
                val chooser = JFileChooser()
                chooser.dialogTitle = "استيراد قاعدة البيانات (.$ext1 / .$ext2)"
                chooser.fileFilter = FileNameExtensionFilter("${DesktopEditionConfig.current.databaseFileFilterLabel} (*.$ext1, *.$ext2)", ext1, ext2)
                if (chooser.showOpenDialog(parentFrame) == JFileChooser.APPROVE_OPTION) {
                    chooser.selectedFile
                } else {
                    null
                }
            }
        }
        if (SwingUtilities.isEventDispatchThread()) {
            task.run()
        } else {
            SwingUtilities.invokeAndWait(task)
        }
        return selected
    }

    private fun ensureExtension(file: File, ext: String): File {
        return if (file.name.endsWith(".$ext", ignoreCase = true)) {
            file
        } else {
            File(file.parentFile, "${file.name}.$ext")
        }
    }
}

@Composable
fun DesktopDatabaseScreen(
    ownerFrame: Frame?,
    dataUsageBreakdown: DesktopAppDataUsageBreakdown,
    workspacesCount: Int,
    totalFilesCount: Int,
    totalSegmentsCount: Int,
    isTransferBusy: Boolean,
    transferProgress: Float?,
    transferStatus: String?,
    statusBanner: String?,
    statusIsError: Boolean,
    pendingImportFileName: String?,
    pendingImportRequiresPassword: Boolean,
    pendingImportPasswordError: String?,
    pendingImportPreview: DesktopDatabaseImportPreview?,
    canExportDatabase: Boolean = true,
    canImportDatabase: Boolean = true,
    onPermissionDenied: (String) -> Unit = {},
    onDismissStatusBanner: () -> Unit,
    onRefreshStorageUsage: () -> Unit,
    onExportDatabase: (File, DesktopDatabasePackageMode, CharArray?) -> Unit,
    onImportFileSelected: (File) -> Unit,
    onSubmitImportPassword: (CharArray) -> Unit,
    onConfirmPreparedImport: () -> Unit,
    onDismissImportDialogs: () -> Unit,
    onDeleteDatabase: () -> Unit
) {
    val colors = LocalDesktopColors.current
    val latestBusy by rememberUpdatedState(isTransferBusy)

    LaunchedEffect(Unit) {
        while (true) {
            onRefreshStorageUsage()
            delay(800L)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (!latestBusy) {
                onDismissImportDialogs()
            }
        }
    }

    var showExportModeDialog by remember { mutableStateOf(false) }
    var showExportPasswordDialog by remember { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var exportPasswordInput by remember { mutableStateOf("") }
    var exportPasswordConfirm by remember { mutableStateOf("") }
    var exportPasswordError by remember { mutableStateOf<String?>(null) }
    var showExportPasswordText by remember { mutableStateOf(false) }

    var importPasswordInput by remember { mutableStateOf("") }
    var showImportPasswordText by remember { mutableStateOf(false) }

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
                text = "قاعدة البيانات",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )

            // Card 1: حجم بيانات التطبيق
            DesktopSectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Storage,
                            contentDescription = null,
                            tint = colors.controlActiveBackground,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = "حجم بيانات التطبيق",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                    }
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = DesktopDataUsageHelper.formatBytesEnglish(dataUsageBreakdown.totalAppDataBytes),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.controlActiveBackground
                        )
                    }
                }
            }

            if (isTransferBusy) {
                val safeProgress = (transferProgress ?: 0f).coerceIn(0f, 1f)
                val percent = (safeProgress * 100f).toInt().coerceIn(0, 100)
                DesktopSectionCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = transferStatus ?: "جارٍ التنفيذ...",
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
            } else if (!statusBanner.isNullOrBlank()) {
                DesktopSectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (statusIsError) Icons.Outlined.ErrorOutline else Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = if (statusIsError) colors.dangerText else colors.controlActiveBackground,
                            modifier = Modifier.size(19.dp)
                        )
                        Text(
                            text = statusBanner,
                            fontSize = 13.sp,
                            color = if (statusIsError) colors.dangerText else colors.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDismissStatusBanner,
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "إغلاق",
                                tint = colors.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // Card 2: استيراد وتصدير وحذف قاعدة البيانات (بدون شروحات)
            DesktopSectionCard {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        DesktopPrimaryButton(
                            text = "تصدير قاعدة البيانات",
                            icon = Icons.Outlined.Upload,
                            enabled = !isTransferBusy,
                            onClick = {
                                if (!canExportDatabase) {
                                    onPermissionDenied("ميزة تصدير قاعدة البيانات غير مفعّلة في هذا الترخيص.")
                                } else {
                                    showExportModeDialog = true
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        DesktopSecondaryButton(
                            text = "استيراد قاعدة البيانات",
                            icon = Icons.Outlined.Download,
                            enabled = !isTransferBusy,
                            onClick = {
                                if (!canImportDatabase) {
                                    onPermissionDenied("ميزة استيراد قاعدة البيانات غير مفعّلة في هذا الترخيص.")
                                } else {
                                    val file = DesktopDatabaseFileDialogs.pickImportBackupFile(ownerFrame)
                                    if (file != null) {
                                        onImportFileSelected(file)
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        DesktopSecondaryButton(
                            text = "حذف قاعدة البيانات",
                            icon = Icons.Outlined.DeleteOutline,
                            enabled = !isTransferBusy,
                            onClick = { showDeleteConfirmDialog = true },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }

    // Export mode chooser dialog without explanations
    if (showExportModeDialog) {
        Dialog(onDismissRequest = { showExportModeDialog = false }) {
            DesktopSectionCard(modifier = Modifier.width(440.dp)) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "نوع ملف التصدير",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                    DesktopExportFormatCard(
                        title = "تصدير مشفّر للتطبيق فقط (.${PortableDatabasePackageCodec.EXT_APP_ENCRYPTED})",
                        icon = Icons.Outlined.Upload,
                        onClick = {
                            showExportModeDialog = false
                            val target = DesktopDatabaseFileDialogs.pickExportTargetFile(
                                DesktopDatabasePackageMode.APP_ENCRYPTED,
                                ownerFrame
                            )
                            if (target != null) {
                                onExportDatabase(target, DesktopDatabasePackageMode.APP_ENCRYPTED, null)
                            }
                        }
                    )
                    DesktopExportFormatCard(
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
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        DesktopSecondaryButton(
                            text = "إلغاء",
                            onClick = { showExportModeDialog = false }
                        )
                    }
                }
            }
        }
    }

    // Password setup dialog for .ffslock export
    if (showExportPasswordDialog) {
        Dialog(onDismissRequest = {
            exportPasswordInput = ""
            exportPasswordConfirm = ""
            exportPasswordError = null
            showExportPasswordDialog = false
        }) {
            DesktopSectionCard(modifier = Modifier.width(420.dp)) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "كلمة سر التصدير (.${PortableDatabasePackageCodec.EXT_PASSWORD_ENCRYPTED})",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                    DesktopPasswordBox(
                        value = exportPasswordInput,
                        onValueChange = {
                            exportPasswordInput = it
                            exportPasswordError = null
                        },
                        placeholder = "كلمة السر",
                        visible = showExportPasswordText,
                        onToggleVisible = { showExportPasswordText = !showExportPasswordText }
                    )
                    DesktopPasswordBox(
                        value = exportPasswordConfirm,
                        onValueChange = {
                            exportPasswordConfirm = it
                            exportPasswordError = null
                        },
                        placeholder = "تأكيد كلمة السر",
                        visible = showExportPasswordText,
                        onToggleVisible = { showExportPasswordText = !showExportPasswordText }
                    )
                    exportPasswordError?.let {
                        Text(it, fontSize = 12.5.sp, color = colors.dangerText)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DesktopPrimaryButton(
                            text = "متابعة",
                            enabled = exportPasswordInput.isNotEmpty() && exportPasswordConfirm.isNotEmpty(),
                            onClick = {
                                when {
                                    exportPasswordInput.length < 4 -> {
                                        exportPasswordError = "يجب أن لا تقل كلمة السر عن 4 أحرف."
                                    }
                                    exportPasswordInput != exportPasswordConfirm -> {
                                        exportPasswordError = "كلمتا السر غير متطابقتين."
                                    }
                                    else -> {
                                        val pwdChars = exportPasswordInput.toCharArray()
                                        exportPasswordInput = ""
                                        exportPasswordConfirm = ""
                                        exportPasswordError = null
                                        showExportPasswordDialog = false
                                        val target = DesktopDatabaseFileDialogs.pickExportTargetFile(
                                            DesktopDatabasePackageMode.PASSWORD_PROTECTED,
                                            ownerFrame
                                        )
                                        if (target != null) {
                                            onExportDatabase(target, DesktopDatabasePackageMode.PASSWORD_PROTECTED, pwdChars)
                                        } else {
                                            Arrays.fill(pwdChars, '\u0000')
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        DesktopSecondaryButton(
                            text = "إلغاء",
                            onClick = {
                                exportPasswordInput = ""
                                exportPasswordConfirm = ""
                                exportPasswordError = null
                                showExportPasswordDialog = false
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }

    // Password prompt dialog when importing .ffslock
    if (pendingImportRequiresPassword) {
        Dialog(onDismissRequest = {
            importPasswordInput = ""
            onDismissImportDialogs()
        }) {
            DesktopSectionCard(modifier = Modifier.width(420.dp)) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = if (!pendingImportFileName.isNullOrBlank()) {
                            "أدخل كلمة السر ($pendingImportFileName)"
                        } else {
                            "أدخل كلمة السر (.${PortableDatabasePackageCodec.EXT_PASSWORD_ENCRYPTED})"
                        },
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                    DesktopPasswordBox(
                        value = importPasswordInput,
                        onValueChange = { importPasswordInput = it },
                        placeholder = "كلمة السر",
                        visible = showImportPasswordText,
                        onToggleVisible = { showImportPasswordText = !showImportPasswordText }
                    )
                    pendingImportPasswordError?.let {
                        Text(it, fontSize = 12.5.sp, color = colors.dangerText)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DesktopPrimaryButton(
                            text = "استيراد",
                            enabled = importPasswordInput.isNotEmpty() && !isTransferBusy,
                            onClick = {
                                val chars = importPasswordInput.toCharArray()
                                importPasswordInput = ""
                                onSubmitImportPassword(chars)
                            },
                            modifier = Modifier.weight(1f)
                        )
                        DesktopSecondaryButton(
                            text = "إلغاء",
                            onClick = {
                                importPasswordInput = ""
                                onDismissImportDialogs()
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }

    // Confirmation dialog with imported counts before atomic replacement
    if (pendingImportPreview != null) {
        Dialog(onDismissRequest = {
            importPasswordInput = ""
            onDismissImportDialogs()
        }) {
            DesktopSectionCard(modifier = Modifier.width(420.dp)) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "استيراد قاعدة البيانات",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(DesktopDesignTokens.SubCardCornerRadius))
                            .background(colors.subCardBackground)
                            .border(1.dp, colors.divider, RoundedCornerShape(DesktopDesignTokens.SubCardCornerRadius))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        InfoRow("المجلدات", "${pendingImportPreview.workspacesCount}")
                        InfoRow("الملفات", "${pendingImportPreview.filesCount}")
                        InfoRow("المقاطع", "${pendingImportPreview.segmentsCount}")
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DesktopPrimaryButton(
                            text = "تأكيد الاستبدال",
                            onClick = {
                                importPasswordInput = ""
                                onConfirmPreparedImport()
                            },
                            modifier = Modifier.weight(1f)
                        )
                        DesktopSecondaryButton(
                            text = "إلغاء",
                            onClick = {
                                importPasswordInput = ""
                                onDismissImportDialogs()
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }

    // Delete database confirmation dialog
    if (showDeleteConfirmDialog) {
        Dialog(onDismissRequest = { showDeleteConfirmDialog = false }) {
            DesktopSectionCard(modifier = Modifier.width(420.dp)) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "حذف قاعدة البيانات",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(DesktopDesignTokens.SubCardCornerRadius))
                            .background(colors.subCardBackground)
                            .border(1.dp, colors.divider, RoundedCornerShape(DesktopDesignTokens.SubCardCornerRadius))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        InfoRow("المجلدات", "$workspacesCount")
                        InfoRow("الملفات", "$totalFilesCount")
                        InfoRow("المقاطع", "$totalSegmentsCount")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DesktopPrimaryButton(
                            text = "حذف",
                            onClick = {
                                showDeleteConfirmDialog = false
                                onDeleteDatabase()
                            },
                            modifier = Modifier.weight(1f)
                        )
                        DesktopSecondaryButton(
                            text = "إلغاء",
                            onClick = { showDeleteConfirmDialog = false },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopPasswordBox(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    visible: Boolean,
    onToggleVisible: () -> Unit
) {
    val colors = LocalDesktopColors.current
    FluentTextBox(
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        textStyle = TextStyle(color = colors.textPrimary, fontSize = 14.sp),
        modifier = Modifier.fillMaxWidth(),
        trailingContent = {
            IconButton(onClick = onToggleVisible, modifier = Modifier.size(26.dp)) {
                Icon(
                    imageVector = if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    )
}

@Composable
private fun DesktopExportFormatCard(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    val colors = LocalDesktopColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(DesktopDesignTokens.SubCardCornerRadius))
            .background(colors.subCardBackground)
            .border(1.dp, colors.divider, RoundedCornerShape(DesktopDesignTokens.SubCardCornerRadius))
            .clickable(onClick = onClick)
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.controlActiveBackground,
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = title,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            color = colors.textPrimary
        )
    }
}
