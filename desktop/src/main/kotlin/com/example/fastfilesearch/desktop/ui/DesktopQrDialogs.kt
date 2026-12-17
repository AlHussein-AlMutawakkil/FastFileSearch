package com.example.fastfilesearch.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.SaveAlt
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.fastfilesearch.desktop.edition.DesktopEditionConfig
import com.example.fastfilesearch.desktop.licensing.DesktopQrCodeHelper

private enum class DesktopQrCodeKind(val label: String) {
    LICENSE("كود الترخيص"),
    ACTIVATION("كود التفعيل")
}

@Composable
internal fun DesktopQrBarcodeOnlyDialog(
    r2Code: String,
    activeLicenseCode: String? = null,
    onDismiss: () -> Unit
) {
    val colors = LocalDesktopColors.current
    val hasActive = !activeLicenseCode.isNullOrBlank()
    var selectedKind by remember(activeLicenseCode) {
        mutableStateOf(if (hasActive) DesktopQrCodeKind.ACTIVATION else DesktopQrCodeKind.LICENSE)
    }

    val currentContent = if (selectedKind == DesktopQrCodeKind.ACTIVATION && hasActive) {
        activeLicenseCode!!
    } else {
        r2Code
    }
    val fileDefaultName = if (selectedKind == DesktopQrCodeKind.ACTIVATION && hasActive) {
        "${DesktopEditionConfig.current.qrFilePrefix}_activation_qr.png"
    } else {
        "${DesktopEditionConfig.current.qrFilePrefix}_license_qr.png"
    }
    val qrBitmap = remember(currentContent) {
        runCatching { DesktopQrCodeHelper.generateQrImageBitmap(currentContent, 512) }.getOrNull()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            DesktopSectionCard(
                modifier = Modifier.width(320.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (hasActive) {
                                DesktopQrCodeKind.entries.forEach { kind ->
                                    val selected = kind == selectedKind
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(DesktopDesignTokens.ControlCornerRadius))
                                            .background(if (selected) colors.controlActiveBackground else colors.subCardBackground)
                                            .border(
                                                1.dp,
                                                if (selected) colors.controlActiveBackground else colors.divider,
                                                RoundedCornerShape(DesktopDesignTokens.ControlCornerRadius)
                                            )
                                            .clickable { selectedKind = kind }
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            text = kind.label,
                                            fontSize = 11.5.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) colors.controlActiveContent else colors.textPrimary
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    text = "كود الترخيص",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.textPrimary
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            IconButton(
                                onClick = {
                                    val target = DesktopSystemActions.pickSavePngFile(fileDefaultName)
                                    if (target != null) {
                                        DesktopQrCodeHelper.saveQrPng(currentContent, target)
                                    }
                                },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.SaveAlt,
                                    contentDescription = "حفظ PNG",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "إغلاق",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    if (qrBitmap != null) {
                        Box(
                            modifier = Modifier
                                .size(252.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White)
                                .border(1.dp, colors.divider, RoundedCornerShape(10.dp))
                                .padding(12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = qrBitmap,
                                contentDescription = selectedKind.label,
                                filterQuality = FilterQuality.None,
                                modifier = Modifier.size(228.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
