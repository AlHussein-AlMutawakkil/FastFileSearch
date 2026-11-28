package com.example.fastfilesearch.ui.security

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Pin
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.fragment.app.FragmentActivity
import com.example.fastfilesearch.licensing.LicenseManager
import com.example.fastfilesearch.security.AppLockManager
import com.example.fastfilesearch.security.AppLockMode
import com.example.fastfilesearch.security.AutoLockTimeout
import com.example.fastfilesearch.security.LockCredentialHelper
import com.example.fastfilesearch.security.LockCredentialType
import com.example.fastfilesearch.ui.designsystem.AppDesignTokens
import com.example.fastfilesearch.ui.designsystem.AppNavigationRow
import com.example.fastfilesearch.ui.designsystem.AppPrimaryButton
import com.example.fastfilesearch.ui.designsystem.AppSectionCard
import com.example.fastfilesearch.ui.designsystem.AppSelectableRow
import com.example.fastfilesearch.ui.designsystem.AppToggleRow
import com.example.fastfilesearch.ui.designsystem.AppTopBar
import com.example.fastfilesearch.ui.designsystem.LocalAppColors
import com.example.fastfilesearch.util.findActivity
import kotlinx.coroutines.delay

@Composable
fun AppLockSettingsScreen(
    lockManager: AppLockManager,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context.findActivity<FragmentActivity>()
    val colors = LocalAppColors.current

    val currentLockMode by lockManager.lockModeFlow.collectAsState()
    val currentTimeout by lockManager.autoLockTimeoutFlow.collectAsState()
    val currentCredentialType = currentLockMode.credentialType()

    var credentialToEdit by remember { mutableStateOf<LockCredentialType?>(null) }
    var targetModeAfterCredentialSet by remember { mutableStateOf<AppLockMode?>(null) }
    var showVerifyCurrentDialog by remember { mutableStateOf(false) }
    var pendingActionAfterVerify by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showTimeoutDialog by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)

    fun verifyCurrentLockThen(action: () -> Unit) {
        when {
            currentLockMode == AppLockMode.DISABLED -> action()
            currentLockMode == AppLockMode.BIOMETRIC_ONLY -> {
                if (activity != null && AppLockManager.canAuthenticateBiometric(context)) {
                    AppLockManager.showBiometricPrompt(
                        activity = activity,
                        title = "تأكيد الهوية",
                        onSuccess = action,
                        onError = { Toast.makeText(context, "فشل التحقق من المقاييس الحيوية", Toast.LENGTH_SHORT).show() }
                    )
                } else {
                    action()
                }
            }
            lockManager.hasCredential(currentCredentialType) -> {
                pendingActionAfterVerify = action
                showVerifyCurrentDialog = true
            }
            else -> action()
        }
    }

    fun checkLicenseAllowed(): Boolean {
        val licenseManager = LicenseManager.getInstance(context)
        if (!licenseManager.canUseAppLock()) {
            Toast.makeText(context, "ميزة قفل التطبيق غير مشمولة في الترخيص الحالي", Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    fun selectDisable() {
        if (currentLockMode == AppLockMode.DISABLED) return
        verifyCurrentLockThen {
            lockManager.setLockMode(AppLockMode.DISABLED)
        }
    }

    fun selectCredentialMode(targetType: LockCredentialType) {
        if (currentCredentialType == targetType) return
        if (!checkLicenseAllowed()) return

        val targetMode = when (targetType) {
            LockCredentialType.PIN -> AppLockMode.PIN_ONLY
            LockCredentialType.PATTERN -> AppLockMode.PATTERN_ONLY
            LockCredentialType.PASSWORD -> AppLockMode.PASSCODE_ONLY
            LockCredentialType.NONE -> AppLockMode.DISABLED
        }

        verifyCurrentLockThen {
            targetModeAfterCredentialSet = targetMode
            credentialToEdit = targetType
        }
    }

    fun toggleBiometricWithCredential(enable: Boolean) {
        if (!currentLockMode.requiresCredential()) return
        if (enable) {
            if (!checkLicenseAllowed()) return
            if (!AppLockManager.canAuthenticateBiometric(context)) {
                Toast.makeText(context, "المقاييس الحيوية غير متوفرة أو لم يتم تسجيلها على هذا الجهاز", Toast.LENGTH_LONG).show()
                return
            }
            if (activity != null) {
                AppLockManager.showBiometricPrompt(
                    activity = activity,
                    title = "تأكيد تفعيل المقاييس الحيوية",
                    onSuccess = { lockManager.setLockMode(currentLockMode.withBiometric(true)) },
                    onError = { Toast.makeText(context, "لم يتم تفعيل المقاييس الحيوية: تم إلغاء التحقق", Toast.LENGTH_SHORT).show() }
                )
            } else {
                Toast.makeText(context, "تعذر فتح نافذة التحقق من المقاييس الحيوية", Toast.LENGTH_SHORT).show()
            }
        } else {
            verifyCurrentLockThen {
                lockManager.setLockMode(currentLockMode.withBiometric(false))
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.screenBackground)
            .navigationBarsPadding()
    ) {
        AppTopBar(
            title = "قفل التطبيق",
            onBack = onBack
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Card 1: Lock Type (Biometrics only removed; biometrics pairs with PIN/Pattern/Password)
            AppSectionCard {
                item {
                    AppSelectableRow(
                        title = "معطّل",
                        selected = currentLockMode == AppLockMode.DISABLED,
                        onClick = { selectDisable() }
                    )
                }
                item {
                    AppSelectableRow(
                        title = "رقم PIN",
                        selected = currentCredentialType == LockCredentialType.PIN,
                        onClick = { selectCredentialMode(LockCredentialType.PIN) }
                    )
                }
                item {
                    AppSelectableRow(
                        title = "النمط",
                        selected = currentCredentialType == LockCredentialType.PATTERN,
                        onClick = { selectCredentialMode(LockCredentialType.PATTERN) }
                    )
                }
                item {
                    AppSelectableRow(
                        title = "كلمة مرور",
                        selected = currentCredentialType == LockCredentialType.PASSWORD,
                        onClick = { selectCredentialMode(LockCredentialType.PASSWORD) }
                    )
                }
            }

            // Card 2: Options (when lock is enabled)
            if (currentLockMode != AppLockMode.DISABLED) {
                AppSectionCard {
                    if (currentLockMode.requiresCredential()) {
                        item {
                            AppToggleRow(
                                title = "المقاييس الحيوية مع القفل",
                                icon = Icons.Outlined.Fingerprint,
                                checked = currentLockMode.usesBiometric(),
                                onCheckedChange = { toggleBiometricWithCredential(it) }
                            )
                        }

                        val (changeTitle, changeIcon) = when (currentCredentialType) {
                            LockCredentialType.PIN -> "تغيير رقم PIN" to Icons.Outlined.Pin
                            LockCredentialType.PATTERN -> "تغيير النمط" to Icons.Outlined.GridOn
                            LockCredentialType.PASSWORD -> "تغيير كلمة المرور" to Icons.Outlined.Lock
                            LockCredentialType.NONE -> "" to Icons.Outlined.Lock
                        }

                        item {
                            AppNavigationRow(
                                title = changeTitle,
                                icon = changeIcon,
                                showChevron = false,
                                onClick = {
                                    verifyCurrentLockThen {
                                        targetModeAfterCredentialSet = currentLockMode
                                        credentialToEdit = currentCredentialType
                                    }
                                }
                            )
                        }
                    }

                    item {
                        AppNavigationRow(
                            title = "القفل التلقائي",
                            value = currentTimeout.titleArabic,
                            icon = Icons.Outlined.Timer,
                            showChevron = false,
                            onClick = { showTimeoutDialog = true }
                        )
                    }
                }
            }
        }
    }

    // Set / Change Credential Dialogs
    when (credentialToEdit) {
        LockCredentialType.PASSWORD -> {
            PasscodeEditDialog(
                title = "تعيين كلمة المرور",
                onDismiss = {
                    credentialToEdit = null
                    targetModeAfterCredentialSet = null
                },
                onConfirm = { newPasscode ->
                    lockManager.setPasscode(newPasscode)
                    targetModeAfterCredentialSet?.let { lockManager.setLockMode(it) }
                    credentialToEdit = null
                    targetModeAfterCredentialSet = null
                    Toast.makeText(context, "تم حفظ كلمة المرور بنجاح", Toast.LENGTH_SHORT).show()
                }
            )
        }

        LockCredentialType.PIN -> {
            PinEditDialog(
                onDismiss = {
                    credentialToEdit = null
                    targetModeAfterCredentialSet = null
                },
                onConfirm = { newPin ->
                    lockManager.setPin(newPin)
                    targetModeAfterCredentialSet?.let { lockManager.setLockMode(it) }
                    credentialToEdit = null
                    targetModeAfterCredentialSet = null
                    Toast.makeText(context, "تم حفظ رقم PIN بنجاح", Toast.LENGTH_SHORT).show()
                }
            )
        }

        LockCredentialType.PATTERN -> {
            PatternEditDialog(
                onDismiss = {
                    credentialToEdit = null
                    targetModeAfterCredentialSet = null
                },
                onConfirm = { newPattern ->
                    lockManager.setPattern(newPattern)
                    targetModeAfterCredentialSet?.let { lockManager.setLockMode(it) }
                    credentialToEdit = null
                    targetModeAfterCredentialSet = null
                    Toast.makeText(context, "تم حفظ النمط بنجاح", Toast.LENGTH_SHORT).show()
                }
            )
        }

        LockCredentialType.NONE, null -> Unit
    }

    // Verify Current Credential Dialog
    if (showVerifyCurrentDialog) {
        CredentialVerifyDialog(
            credentialType = currentCredentialType,
            lockManager = lockManager,
            onDismiss = {
                showVerifyCurrentDialog = false
                pendingActionAfterVerify = null
            },
            onVerified = {
                showVerifyCurrentDialog = false
                val action = pendingActionAfterVerify
                pendingActionAfterVerify = null
                action?.invoke()
            }
        )
    }

    // AutoLockTimeout Dialog
    if (showTimeoutDialog) {
        AutoLockTimeoutSelectionDialog(
            currentTimeout = currentTimeout,
            onSelect = { timeout ->
                lockManager.setAutoLockTimeout(timeout)
                showTimeoutDialog = false
            },
            onDismiss = { showTimeoutDialog = false }
        )
    }
}

/**
 * Centered, RTL-safe, scrollable dialog frame used by all AppLock dialogs so children
 * (especially PatternLockCanvas) are always centered and never clipped on short viewports.
 */
@Composable
private fun LockDialogContainer(
    onDismissRequest: () -> Unit,
    horizontalPadding: Dp = 20.dp,
    verticalPadding: Dp = 20.dp,
    scrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LocalAppColors.current
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .widthIn(max = 360.dp)
                    .clip(RoundedCornerShape(AppDesignTokens.MenuCornerRadius))
                    .background(colors.cardBackground)
                    .border(
                        AppDesignTokens.DividerThickness,
                        colors.divider,
                        RoundedCornerShape(AppDesignTokens.MenuCornerRadius)
                    )
                    .padding(horizontal = horizontalPadding, vertical = verticalPadding),
                contentAlignment = Alignment.Center
            ) {
                val baseModifier = Modifier.fillMaxWidth()
                val columnModifier = if (scrollable) {
                    baseModifier.verticalScroll(rememberScrollState())
                } else {
                    baseModifier
                }
                Column(
                    modifier = columnModifier,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    content = content
                )
            }
        }
    }
}

@Composable
private fun PinEditDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val colors = LocalAppColors.current
    var step by remember { mutableIntStateOf(1) }
    var firstPin by remember { mutableStateOf("") }
    var secondPin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    val activePin = if (step == 1) firstPin else secondPin

    LockDialogContainer(onDismissRequest = onDismiss) {
        Text(
            text = if (step == 1) "تعيين رقم PIN" else "تأكيد رقم PIN",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(14.dp))

        PinCodeEntrySection(
            pin = activePin,
            onPinChange = { value ->
                if (step == 1) firstPin = value else secondPin = value
                error = null
            },
            onSubmit = {
                if (step == 1) {
                    if (!LockCredentialHelper.isValidPin(firstPin)) {
                        error = "رقم PIN يجب أن يكون 4 أرقام على الأقل"
                    } else {
                        step = 2
                        secondPin = ""
                        error = null
                    }
                } else {
                    if (secondPin != firstPin) {
                        error = "رقما PIN غير متطابقين"
                        secondPin = ""
                    } else {
                        onConfirm(firstPin)
                    }
                }
            },
            isError = error != null,
            keySize = 54.dp,
            surfaceColor = colors.subCardBackground
        )

        if (error != null) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = error ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                textAlign = TextAlign.Center
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TextButton(
                onClick = {
                    if (step == 2) {
                        step = 1
                        firstPin = ""
                        secondPin = ""
                        error = null
                    } else {
                        onDismiss()
                    }
                },
                modifier = Modifier.weight(1f)
            ) {
                Text(if (step == 2) "رجوع" else "إلغاء", color = colors.textSecondary)
            }

            if (step == 2) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("إلغاء", color = colors.textSecondary)
                }
            }
        }
    }
}

@Composable
private fun PatternEditDialog(
    onDismiss: () -> Unit,
    onConfirm: (List<Int>) -> Unit
) {
    val colors = LocalAppColors.current
    var step by remember { mutableIntStateOf(1) }
    var firstPattern by remember { mutableStateOf<List<Int>>(emptyList()) }
    var previewNodes by remember { mutableStateOf<List<Int>>(emptyList()) }
    var isError by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(isError, previewNodes) {
        if (isError && previewNodes.isNotEmpty()) {
            delay(750L)
            isError = false
            previewNodes = emptyList()
        }
    }

    LockDialogContainer(onDismissRequest = onDismiss) {
        Text(
            text = if (step == 1) "رسم النمط الجديد" else "تأكيد النمط",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(14.dp))

        PatternLockCanvas(
            modifier = Modifier.size(240.dp),
            isError = isError,
            previewNodes = previewNodes,
            onPatternChanged = { drawnNow ->
                if (drawnNow.isNotEmpty()) {
                    error = null
                    isError = false
                    previewNodes = emptyList()
                    if (step == 1) {
                        firstPattern = emptyList()
                    }
                }
            },
            onPatternComplete = { drawn ->
                if (step == 1) {
                    if (!LockCredentialHelper.isValidPattern(drawn)) {
                        firstPattern = emptyList()
                        previewNodes = drawn
                        isError = true
                        error = "النمط قصير جداً (4 نقاط على الأقل)"
                    } else {
                        firstPattern = drawn
                        previewNodes = drawn
                        isError = false
                        error = null
                    }
                } else {
                    if (drawn == firstPattern) {
                        onConfirm(firstPattern)
                    } else {
                        previewNodes = drawn
                        isError = true
                        error = "النمطان غير متطابقين"
                    }
                }
            }
        )

        if (error != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = error ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                textAlign = TextAlign.Center
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (step == 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = {
                        if (firstPattern.isNotEmpty()) {
                            firstPattern = emptyList()
                            previewNodes = emptyList()
                            isError = false
                            error = null
                        } else {
                            onDismiss()
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = if (firstPattern.isNotEmpty()) "إعادة المحاولة" else "إلغاء",
                        color = colors.textSecondary
                    )
                }

                AppPrimaryButton(
                    text = "متابعة",
                    onClick = {
                        step = 2
                        previewNodes = emptyList()
                        isError = false
                        error = null
                    },
                    enabled = firstPattern.isNotEmpty(),
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("إلغاء", color = colors.textSecondary)
                }

                TextButton(
                    onClick = {
                        step = 1
                        firstPattern = emptyList()
                        previewNodes = emptyList()
                        isError = false
                        error = null
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("رجوع", color = colors.textPrimary)
                }
            }
        }
    }
}

@Composable
private fun PasscodeEditDialog(
    title: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val colors = LocalAppColors.current
    var p1 by remember { mutableStateOf("") }
    var p2 by remember { mutableStateOf("") }
    var v1 by remember { mutableStateOf(false) }
    var v2 by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LockDialogContainer(onDismissRequest = onDismiss) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(16.dp))

        PasscodeInputBox(
            value = p1,
            onValueChange = { p1 = it; error = null },
            placeholder = "كلمة المرور الجديدة (4 خانات على الأقل)",
            isVisible = v1,
            onToggleVisibility = { v1 = !v1 }
        )

        Spacer(modifier = Modifier.height(12.dp))

        PasscodeInputBox(
            value = p2,
            onValueChange = { p2 = it; error = null },
            placeholder = "تأكيد كلمة المرور",
            isVisible = v2,
            onToggleVisibility = { v2 = !v2 }
        )

        if (error != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = error ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                textAlign = TextAlign.Center
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            ) {
                Text("إلغاء", color = colors.textSecondary)
            }

            AppPrimaryButton(
                text = "حفظ",
                onClick = {
                    if (p1.length < 4) {
                        error = "كلمة المرور يجب أن تكون 4 خانات على الأقل"
                    } else if (p1 != p2) {
                        error = "كلمتا المرور غير متطابقتين"
                    } else {
                        onConfirm(p1)
                    }
                },
                modifier = Modifier.weight(1f),
                enabled = p1.isNotEmpty() && p2.isNotEmpty()
            )
        }
    }
}

@Composable
private fun CredentialVerifyDialog(
    credentialType: LockCredentialType,
    lockManager: AppLockManager,
    onDismiss: () -> Unit,
    onVerified: () -> Unit
) {
    val colors = LocalAppColors.current
    var passcode by remember { mutableStateOf("") }
    var isVisible by remember { mutableStateOf(false) }
    var pinCode by remember { mutableStateOf("") }
    var patternPreview by remember { mutableStateOf<List<Int>>(emptyList()) }
    var patternError by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var lockoutSeconds by remember { mutableIntStateOf(lockManager.getRemainingLockoutSeconds()) }

    LaunchedEffect(lockoutSeconds) {
        if (lockoutSeconds > 0) {
            delay(1000L)
            lockoutSeconds = lockManager.getRemainingLockoutSeconds()
        }
    }

    LaunchedEffect(patternError, patternPreview) {
        if (patternError && patternPreview.isNotEmpty()) {
            delay(750L)
            patternError = false
            patternPreview = emptyList()
        }
    }

    val title = when (credentialType) {
        LockCredentialType.PIN -> "التحقق من رقم PIN الحالي"
        LockCredentialType.PATTERN -> "التحقق من النمط الحالي"
        LockCredentialType.PASSWORD -> "التحقق من كلمة المرور الحالية"
        LockCredentialType.NONE -> "التحقق"
    }

    LockDialogContainer(onDismissRequest = onDismiss) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(16.dp))

        when (credentialType) {
            LockCredentialType.PASSWORD -> {
                PasscodeInputBox(
                    value = passcode,
                    onValueChange = { passcode = it; error = null },
                    placeholder = "أدخل كلمة المرور الحالية",
                    isVisible = isVisible,
                    onToggleVisibility = { isVisible = !isVisible }
                )

                if (lockoutSeconds > 0 || error != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = if (lockoutSeconds > 0) {
                            "المحاولات مقيدة. يرجى الانتظار $lockoutSeconds ثانية"
                        } else {
                            error ?: ""
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("إلغاء", color = colors.textSecondary)
                    }

                    AppPrimaryButton(
                        text = "تأكيد",
                        onClick = {
                            if (lockoutSeconds == 0) {
                                if (lockManager.verifyPasscode(passcode)) {
                                    onVerified()
                                } else {
                                    lockoutSeconds = lockManager.getRemainingLockoutSeconds()
                                    error = if (lockoutSeconds > 0) {
                                        "تم تجاوز عدد المحاولات. يرجى الانتظار $lockoutSeconds ثانية"
                                    } else {
                                        "كلمة المرور غير صحيحة"
                                    }
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                        enabled = passcode.isNotEmpty() && lockoutSeconds == 0
                    )
                }
            }

            LockCredentialType.PIN -> {
                PinCodeEntrySection(
                    pin = pinCode,
                    onPinChange = { pinCode = it; error = null },
                    onSubmit = {
                        if (lockoutSeconds == 0) {
                            if (lockManager.verifyPin(pinCode)) {
                                onVerified()
                            } else {
                                pinCode = ""
                                lockoutSeconds = lockManager.getRemainingLockoutSeconds()
                                error = if (lockoutSeconds > 0) {
                                    "تم تجاوز عدد المحاولات. يرجى الانتظار $lockoutSeconds ثانية"
                                } else {
                                    "رقم PIN غير صحيح"
                                }
                            }
                        }
                    },
                    enabled = lockoutSeconds == 0,
                    isError = error != null || lockoutSeconds > 0,
                    keySize = 54.dp,
                    surfaceColor = colors.subCardBackground
                )

                if (lockoutSeconds > 0 || error != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (lockoutSeconds > 0) {
                            "المحاولات مقيدة. يرجى الانتظار $lockoutSeconds ثانية"
                        } else {
                            error ?: ""
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                TextButton(onClick = onDismiss) {
                    Text("إلغاء", color = colors.textSecondary)
                }
            }

            LockCredentialType.PATTERN -> {
                PatternLockCanvas(
                    modifier = Modifier.size(240.dp),
                    enabled = lockoutSeconds == 0,
                    isError = patternError,
                    previewNodes = patternPreview,
                    onPatternChanged = { drawnNow ->
                        if (drawnNow.isNotEmpty()) {
                            error = null
                            patternError = false
                            patternPreview = emptyList()
                        }
                    },
                    onPatternComplete = { drawn ->
                        if (lockoutSeconds == 0) {
                            if (lockManager.verifyPattern(drawn)) {
                                onVerified()
                            } else {
                                patternPreview = drawn
                                patternError = true
                                lockoutSeconds = lockManager.getRemainingLockoutSeconds()
                                error = if (lockoutSeconds > 0) {
                                    "تم تجاوز عدد المحاولات. يرجى الانتظار $lockoutSeconds ثانية"
                                } else {
                                    "النمط غير صحيح"
                                }
                            }
                        }
                    }
                )

                if (lockoutSeconds > 0 || error != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = if (lockoutSeconds > 0) {
                            "المحاولات مقيدة. يرجى الانتظار $lockoutSeconds ثانية"
                        } else {
                            error ?: ""
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                TextButton(onClick = onDismiss) {
                    Text("إلغاء", color = colors.textSecondary)
                }
            }

            LockCredentialType.NONE -> {
                TextButton(onClick = onDismiss) {
                    Text("إلغاء", color = colors.textSecondary)
                }
            }
        }
    }
}

@Composable
private fun PasscodeInputBox(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    isVisible: Boolean,
    onToggleVisibility: () -> Unit
) {
    val colors = LocalAppColors.current

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppDesignTokens.SubCardCornerRadius))
            .background(colors.subCardBackground)
            .border(AppDesignTokens.DividerThickness, colors.divider, RoundedCornerShape(AppDesignTokens.SubCardCornerRadius))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                visualTransformation = if (isVisible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done
                ),
                textStyle = TextStyle(
                    color = colors.textPrimary,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Start
                ),
                cursorBrush = SolidColor(colors.textPrimary),
                modifier = Modifier.weight(1f),
                decorationBox = { innerTextField ->
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            color = colors.textSecondary.copy(alpha = 0.6f),
                            fontSize = 14.sp
                        )
                    }
                    innerTextField()
                }
            )

            IconButton(
                onClick = onToggleVisibility,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    imageVector = if (isVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun AutoLockTimeoutSelectionDialog(
    currentTimeout: AutoLockTimeout,
    onSelect: (AutoLockTimeout) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalAppColors.current

    LockDialogContainer(
        onDismissRequest = onDismiss,
        horizontalPadding = 0.dp,
        verticalPadding = 16.dp
    ) {
        Text(
            text = "القفل التلقائي",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        )

        HorizontalDivider(color = colors.divider, thickness = AppDesignTokens.DividerThickness)

        AutoLockTimeout.entries.forEach { timeout ->
            AppSelectableRow(
                title = timeout.titleArabic,
                selected = currentTimeout == timeout,
                onClick = { onSelect(timeout) }
            )
        }
    }
}
