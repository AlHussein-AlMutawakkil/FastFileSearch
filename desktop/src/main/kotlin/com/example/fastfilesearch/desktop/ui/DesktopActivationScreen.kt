package com.example.fastfilesearch.desktop.ui

import androidx.compose.foundation.background
import com.example.fastfilesearch.desktop.edition.DesktopEditionConfig
import com.example.fastfilesearch.desktop.edition.DesktopEditionLogo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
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
import com.example.fastfilesearch.desktop.licensing.DesktopLicenseManager
import com.example.fastfilesearch.desktop.licensing.LicenseStatus

@Composable
fun DesktopActivationScreen(
    licenseManager: DesktopLicenseManager,
    onActivated: () -> Unit
) {
    val colors = LocalDesktopColors.current
    val r2Code = remember { licenseManager.buildR2ActivationRequest() }
    val currentStatus = remember { licenseManager.getLicenseStatus() }

    var licenseInput by remember { mutableStateOf("") }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var showQrDialog by remember { mutableStateOf(false) }

    val subtitle = when (currentStatus) {
        LicenseStatus.EXPIRED -> "انتهت صلاحية التفعيل الحالي"
        LicenseStatus.CLOCK_TAMPERED -> "يرجى تصحيح ساعة النظام وإعادة التحقق"
        else -> null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.screenBackground)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        IconButton(
            onClick = { showQrDialog = true },
            modifier = Modifier
                .align(AbsoluteAlignment.TopLeft)
                .size(38.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.QrCode2,
                contentDescription = "QR",
                tint = colors.textPrimary,
                modifier = Modifier.size(22.dp)
            )
        }

        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            DesktopEditionLogo(
                fallbackIcon = Icons.Outlined.VerifiedUser,
                standardSize = 54.dp,
                customSize = 84.dp,
                tint = colors.textPrimary,
                contentDescription = "شعار التفعيل"
            )

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = DesktopEditionConfig.current.appName,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                subtitle?.let { sub ->
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = sub,
                        fontSize = 14.sp,
                        color = colors.textSecondary
                    )
                }
            }

            DesktopSectionCard(modifier = Modifier.padding(2.dp)) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = "كود الترخيص",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.textSecondary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    DesktopR2CodeBox(
                        r2Code = r2Code,
                        onCopied = { feedbackMessage = "تم نسخ كود الترخيص." }
                    )
                }
            }

            DesktopSectionCard {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "كود التفعيل",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.textSecondary
                    )

                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        FluentTextBox(
                            value = licenseInput,
                            onValueChange = {
                                licenseInput = it
                                feedbackMessage = null
                            },
                            placeholder = "XXXX-XXXX-XXXX-XXXX",
                            isError = feedbackMessage != null && !feedbackMessage!!.contains("نسخ"),
                            textStyle = TextStyle(
                                color = colors.textPrimary,
                                fontSize = 15.sp,
                                fontFamily = FontFamily.Monospace,
                                textAlign = TextAlign.Center
                            ),
                            modifier = Modifier.fillMaxWidth(),
                            trailingContent = {
                                FluentTooltip("لصق الكود من الحافظة") {
                                    IconButton(
                                        onClick = {
                                            val pasted = DesktopSystemActions.pasteFromClipboard().trim()
                                            if (pasted.isNotEmpty()) {
                                                licenseInput = pasted
                                                feedbackMessage = null
                                            }
                                        },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ContentPaste,
                                            contentDescription = "لصق الكود",
                                            tint = colors.textSecondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        )
                    }

                    feedbackMessage?.let { msg ->
                        Text(
                            text = msg,
                            fontSize = 13.sp,
                            color = if (msg.contains("نسخ")) colors.textSecondary else colors.dangerText
                        )
                    }

                    DesktopPrimaryButton(
                        text = "تفعيل",
                        icon = Icons.Outlined.Key,
                        enabled = licenseInput.isNotBlank(),
                        onClick = {
                            val result = licenseManager.activateLicense(licenseInput)
                            if (result.status == LicenseStatus.ACTIVE) {
                                onActivated()
                            } else {
                                feedbackMessage = result.errorMessage ?: "كود التفعيل غير صالح"
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    if (showQrDialog) {
        DesktopQrBarcodeOnlyDialog(
            r2Code = r2Code,
            activeLicenseCode = null,
            onDismiss = { showQrDialog = false }
        )
    }
}
