package com.example.fastfilesearch.desktop.ui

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.fastfilesearch.desktop.licensing.DesktopLicenseManager
import com.example.fastfilesearch.desktop.licensing.LicenseStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DesktopLicenseScreen(
    licenseManager: DesktopLicenseManager,
    onLicenseUpdated: () -> Unit
) {
    val colors = LocalDesktopColors.current
    val r2Code = remember { licenseManager.buildR2ActivationRequest() }
    val status = licenseManager.getLicenseStatus()
    val payload = licenseManager.getActivePayload()
    val savedLicenseCode = licenseManager.getSavedLicenseCode()

    var statusToast by remember { mutableStateOf<String?>(null) }
    var showRenewDialog by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }

    val statusText = when (status) {
        LicenseStatus.ACTIVE -> "نشط"
        LicenseStatus.EXPIRED -> "منتهي الصلاحية"
        LicenseStatus.CLOCK_TAMPERED -> "خلل في ساعة النظام"
        LicenseStatus.NOT_ACTIVATED -> "غير مفعّل"
        LicenseStatus.INVALID -> "غير صالح"
    }

    val validityText = remember(payload) {
        if (payload == null) {
            "—"
        } else if (payload.isPermanent) {
            "دائم (بلا انتهاء)"
        } else {
            val sdf = SimpleDateFormat("yyyy/MM/dd", Locale.US)
            val dateStr = sdf.format(Date(payload.exp * 1000L))
            val daysLeft = ((payload.exp * 1000L - System.currentTimeMillis()) / 86_400_000L)
                .toInt()
                .coerceAtLeast(0)
            "$dateStr (متبقي $daysLeft يوماً)"
        }
    }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "الترخيص",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )

                IconButton(
                    onClick = { showQrDialog = true },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.QrCode2,
                        contentDescription = "QR",
                        tint = colors.textPrimary,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }

            statusToast?.let { msg ->
                DesktopSectionCard {
                    Text(
                        text = msg,
                        fontSize = 13.sp,
                        color = colors.textPrimary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
            }

            // R2 Device Code Card
            DesktopSectionCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "كود الترخيص",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary
                    )
                    DesktopR2CodeBox(
                        r2Code = r2Code,
                        onCopied = { statusToast = "تم نسخ كود الترخيص." }
                    )
                }
            }

            // License Status & Entitlements Card
            DesktopSectionCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "تفاصيل الترخيص الحالي",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary
                    )

                    InfoRow(title = "حالة الترخيص", value = statusText)
                    InfoRow(title = "صلاحية الترخيص", value = validityText)
                    InfoRow(
                        title = "الحد الأقصى للمجلدات",
                        value = if (payload == null || payload.maxWorkspaces <= 0) "غير محدود" else "${payload.maxWorkspaces} مجلدات"
                    )
                    InfoRow(
                        title = "تصدير Excel (.xlsx)",
                        value = if (payload?.allowExcelExport == true) "مفعّل" else "غير مفعّل"
                    )
                    InfoRow(
                        title = "قفل التطبيق بكلمة مرور",
                        value = if (payload?.allowAppLock == true) "مفعّل" else "غير مفعّل"
                    )
                    InfoRow(
                        title = "المزامنة التلقائية بالخلفية",
                        value = if (payload?.allowAccess == true) "مفعّل" else "غير مفعّل"
                    )
                    InfoRow(
                        title = "تصدير قاعدة البيانات",
                        value = if (payload?.allowDatabaseExport == true) "مفعّل" else "غير مفعّل"
                    )
                    InfoRow(
                        title = "استيراد قاعدة البيانات",
                        value = if (payload?.allowDatabaseImport == true) "مفعّل" else "غير مفعّل"
                    )

                    HorizontalDivider(color = colors.divider, thickness = 1.dp)

                    Spacer(modifier = Modifier.height(2.dp))
                    DesktopSecondaryButton(
                        text = "تحديث كود التفعيل",
                        icon = Icons.Outlined.Key,
                        onClick = { showRenewDialog = true }
                    )
                }
            }
        }
    }

    if (showRenewDialog) {
        var newCode by remember { mutableStateOf("") }
        var renewErr by remember { mutableStateOf<String?>(null) }

        Dialog(onDismissRequest = { showRenewDialog = false }) {
            DesktopSectionCard(modifier = Modifier.width(440.dp)) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "تحديث كود التفعيل",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        FluentTextBox(
                            value = newCode,
                            onValueChange = {
                                newCode = it
                                renewErr = null
                            },
                            placeholder = "XXXX-XXXX-XXXX-XXXX",
                            isError = renewErr != null,
                            textStyle = TextStyle(
                                color = colors.textPrimary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 14.sp,
                                textAlign = TextAlign.Center
                            ),
                            modifier = Modifier.fillMaxWidth(),
                            trailingContent = {
                                IconButton(
                                    onClick = {
                                        val pasted = DesktopSystemActions.pasteFromClipboard().trim()
                                        if (pasted.isNotEmpty()) {
                                            newCode = pasted
                                            renewErr = null
                                        }
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ContentPaste,
                                        contentDescription = "لصق الكود",
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                        )
                    }

                    renewErr?.let { err ->
                        Text(text = err, color = colors.dangerText, fontSize = 13.sp)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DesktopPrimaryButton(
                            text = "تفعيل",
                            enabled = newCode.isNotBlank(),
                            onClick = {
                                val res = licenseManager.activateLicense(newCode)
                                if (res.status == LicenseStatus.ACTIVE) {
                                    showRenewDialog = false
                                    statusToast = "تم تحديث كود التفعيل بنجاح."
                                    onLicenseUpdated()
                                } else {
                                    renewErr = res.errorMessage ?: "كود غير صالح"
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        DesktopSecondaryButton(
                            text = "إلغاء",
                            onClick = { showRenewDialog = false },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }

    if (showQrDialog) {
        DesktopQrBarcodeOnlyDialog(
            r2Code = r2Code,
            activeLicenseCode = savedLicenseCode,
            onDismiss = { showQrDialog = false }
        )
    }
}
