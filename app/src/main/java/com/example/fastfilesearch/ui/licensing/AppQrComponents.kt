package com.example.fastfilesearch.ui.licensing

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.fastfilesearch.ui.components.AppDialogNotificationOverlay
import com.example.fastfilesearch.ui.components.AppNotificationManager
import com.example.fastfilesearch.ui.designsystem.AppDesignTokens
import com.example.fastfilesearch.ui.designsystem.AppSecondaryButton
import com.example.fastfilesearch.ui.designsystem.LocalAppColors
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private enum class AppQrCodeKind(val label: String) {
    LICENSE("كود الترخيص"),
    ACTIVATION("كود التفعيل")
}

@Composable
fun AppQrBarcodeOnlyDialog(
    r2Code: String,
    activeLicenseCode: String? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalAppColors.current
    val hasActive = !activeLicenseCode.isNullOrBlank()
    var selectedKind by remember(activeLicenseCode) {
        mutableStateOf(if (hasActive) AppQrCodeKind.ACTIVATION else AppQrCodeKind.LICENSE)
    }

    val currentContent = if (selectedKind == AppQrCodeKind.ACTIVATION && hasActive) {
        activeLicenseCode!!
    } else {
        r2Code
    }
    val filePrefix = if (selectedKind == AppQrCodeKind.ACTIVATION && hasActive) "activation" else "license"
    val qrBitmap = remember(currentContent) {
        runCatching { AppQrCodeHelper.generateQrBitmap(currentContent, 720) }.getOrNull()
    }

    val createPngLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        if (uri != null && qrBitmap != null) {
            AppQrCodeHelper.saveQrBitmapToUri(context, qrBitmap, uri)
                .onSuccess {
                    AppNotificationManager.show("تم حفظ PNG")
                }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.84f)
                    .clip(RoundedCornerShape(AppDesignTokens.MenuCornerRadius))
                    .background(colors.cardBackground)
                    .border(
                        AppDesignTokens.DividerThickness,
                        colors.divider,
                        RoundedCornerShape(AppDesignTokens.MenuCornerRadius)
                    )
                    .padding(14.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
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
                                AppQrCodeKind.entries.forEach { kind ->
                                    val selected = kind == selectedKind
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (selected) colors.textPrimary else colors.subCardBackground)
                                            .border(
                                                AppDesignTokens.DividerThickness,
                                                if (selected) colors.textPrimary else colors.divider,
                                                RoundedCornerShape(8.dp)
                                            )
                                            .clickable { selectedKind = kind }
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            text = kind.label,
                                            fontSize = 11.5.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) colors.cardBackground else colors.textPrimary
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    text = "كود الترخيص",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textPrimary
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (qrBitmap != null) {
                                IconButton(
                                    onClick = {
                                        AppQrCodeHelper.shareQrBitmap(
                                            context = context,
                                            bitmap = qrBitmap,
                                            fileNamePrefix = filePrefix,
                                            chooserTitle = selectedKind.label
                                        )
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Share,
                                        contentDescription = "مشاركة",
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { createPngLauncher.launch("${filePrefix}_qr.png") },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.SaveAlt,
                                        contentDescription = "حفظ",
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                            IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "إغلاق",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }

                    if (qrBitmap != null) {
                        Box(
                            modifier = Modifier
                                .size(250.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White)
                                .border(1.dp, colors.divider, RoundedCornerShape(12.dp))
                                .padding(12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = qrBitmap.asImageBitmap(),
                                contentDescription = selectedKind.label,
                                filterQuality = FilterQuality.None,
                                modifier = Modifier.size(226.dp)
                            )
                        }
                    }
                }
                AppDialogNotificationOverlay()
            }
        }
    }
}

@Composable
fun AppQrScannerDialog(
    onScanned: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = LocalAppColors.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionRequestedOnce by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var cameraControlRef by remember { mutableStateOf<Camera?>(null) }
    var scanError by remember { mutableStateOf<String?>(null) }
    val delivered = remember { AtomicBoolean(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            AppQrCodeHelper.decodeQrFromUri(context, uri)
                .onSuccess { text ->
                    if (delivered.compareAndSet(false, true)) {
                        onScanned(text)
                    }
                }
                .onFailure {
                    scanError = "QR غير صالح"
                }
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission && !permissionRequestedOnce) {
            permissionRequestedOnce = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .clip(RoundedCornerShape(AppDesignTokens.MenuCornerRadius))
                    .background(colors.cardBackground)
                    .border(
                        AppDesignTokens.DividerThickness,
                        colors.divider,
                        RoundedCornerShape(AppDesignTokens.MenuCornerRadius)
                    )
                    .padding(14.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "مسح QR",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { galleryLauncher.launch("image/*") },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Image,
                                    contentDescription = "صورة",
                                    tint = colors.textPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            if (hasCameraPermission && cameraControlRef?.cameraInfo?.hasFlashUnit() == true) {
                                IconButton(
                                    onClick = {
                                        val next = !torchEnabled
                                        torchEnabled = next
                                        cameraControlRef?.cameraControl?.enableTorch(next)
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = if (torchEnabled) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff,
                                        contentDescription = "الفلاش",
                                        tint = colors.textPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "إغلاق",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    if (hasCameraPermission) {
                        val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
                        val previewView = remember { PreviewView(context) }

                        DisposableEffect(lifecycleOwner) {
                            val future = ProcessCameraProvider.getInstance(context)
                            val mainExecutor = ContextCompat.getMainExecutor(context)
                            future.addListener({
                                try {
                                    val cameraProvider = future.get()
                                    val preview = Preview.Builder().build().apply {
                                        surfaceProvider = previewView.surfaceProvider
                                    }
                                    val imageAnalysis = ImageAnalysis.Builder()
                                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                        .build()
                                    imageAnalysis.setAnalyzer(analysisExecutor) { proxy ->
                                        try {
                                            if (!delivered.get()) {
                                                val decoded = AppQrCodeHelper.decodeQrFromImageProxy(proxy)
                                                if (!decoded.isNullOrBlank() && delivered.compareAndSet(false, true)) {
                                                    mainExecutor.execute { onScanned(decoded) }
                                                }
                                            }
                                        } finally {
                                            proxy.close()
                                        }
                                    }
                                    cameraProvider.unbindAll()
                                    cameraControlRef = cameraProvider.bindToLifecycle(
                                        lifecycleOwner,
                                        CameraSelector.DEFAULT_BACK_CAMERA,
                                        preview,
                                        imageAnalysis
                                    )
                                } catch (_: Throwable) {
                                    scanError = "تعذر تشغيل الكاميرا"
                                }
                            }, mainExecutor)

                            onDispose {
                                runCatching { future.get().unbindAll() }
                                analysisExecutor.shutdown()
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(300.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.Black),
                            contentAlignment = Alignment.Center
                        ) {
                            AndroidView(
                                factory = { previewView },
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .size(190.dp)
                                    .border(2.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(14.dp))
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.subCardBackground)
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            AppSecondaryButton(
                                text = "تشغيل الكاميرا",
                                onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    scanError?.let { err ->
                        Text(
                            text = err,
                            fontSize = 12.sp,
                            color = colors.textPrimary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}
