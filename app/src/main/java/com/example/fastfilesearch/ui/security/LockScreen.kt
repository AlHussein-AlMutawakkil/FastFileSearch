package com.example.fastfilesearch.ui.security

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.example.fastfilesearch.R
import com.example.fastfilesearch.edition.EditionBrandLogo
import com.example.fastfilesearch.security.AppLockManager
import com.example.fastfilesearch.security.AppLockMode
import com.example.fastfilesearch.security.LockCredentialHelper
import com.example.fastfilesearch.security.LockCredentialType
import com.example.fastfilesearch.ui.designsystem.AppDesignTokens
import com.example.fastfilesearch.ui.designsystem.AppPrimaryButton
import com.example.fastfilesearch.ui.designsystem.LocalAppColors
import com.example.fastfilesearch.ui.designsystem.ProvideAppDesignTokens
import com.example.fastfilesearch.util.findActivity
import kotlinx.coroutines.delay

@Composable
fun LockScreen(
    lockManager: AppLockManager,
    isDark: Boolean = isSystemInDarkTheme(),
    onUnlock: () -> Unit
) {
    val context = LocalContext.current
    val activity = context.findActivity<FragmentActivity>()

    BackHandler {
        activity?.moveTaskToBack(true)
    }

    ProvideAppDesignTokens(isDark = isDark) {
        val colors = LocalAppColors.current

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            val lockMode by lockManager.lockModeFlow.collectAsState()
            val credentialType = lockMode.credentialType()

            var passcode by remember { mutableStateOf("") }
            var passwordVisible by remember { mutableStateOf(false) }
            var pinCode by remember { mutableStateOf("") }
            var patternPreviewNodes by remember { mutableStateOf<List<Int>>(emptyList()) }
            var patternIsError by remember { mutableStateOf(false) }
            var errorMessage by remember { mutableStateOf<String?>(null) }
            var lockoutSeconds by remember { mutableIntStateOf(lockManager.getRemainingLockoutSeconds()) }

            LaunchedEffect(lockoutSeconds) {
                if (lockoutSeconds > 0) {
                    delay(1000L)
                    lockoutSeconds = lockManager.getRemainingLockoutSeconds()
                }
            }

            LaunchedEffect(patternIsError, patternPreviewNodes) {
                if (patternIsError && patternPreviewNodes.isNotEmpty()) {
                    delay(750L)
                    patternIsError = false
                    patternPreviewNodes = emptyList()
                }
            }

            val requestBiometricUnlock: (Boolean) -> Unit = { reportUnavailable ->
                if (activity != null) {
                    if (AppLockManager.canAuthenticateBiometric(context)) {
                        AppLockManager.showBiometricPrompt(
                            activity = activity,
                            onSuccess = {
                                lockManager.unlock()
                                onUnlock()
                            },
                            onError = { msg ->
                                if (reportUnavailable) {
                                    errorMessage = msg
                                }
                            }
                        )
                    } else if (lockMode == AppLockMode.BIOMETRIC_ONLY) {
                        if (AppLockManager.canAuthenticateDeviceCredential(context)) {
                            AppLockManager.showDeviceCredentialFallbackPrompt(
                                activity = activity,
                                onSuccess = {
                                    lockManager.unlock()
                                    onUnlock()
                                },
                                onError = { errorMessage = it }
                            )
                        } else {
                            lockManager.setLockMode(AppLockMode.DISABLED)
                            onUnlock()
                        }
                    } else if (reportUnavailable) {
                        errorMessage = "المقاييس الحيوية غير متوفرة حالياً؛ استخدم وسيلة القفل البديلة"
                    }
                }
            }

            // Launch biometric automatically when screen appears
            LaunchedEffect(lockMode) {
                if (lockMode.usesBiometric()) {
                    requestBiometricUnlock(false)
                }
            }

            val triggerBiometric = {
                requestBiometricUnlock(true)
            }

            val attemptPasscodeUnlock = {
                if (lockoutSeconds == 0) {
                    if (lockManager.verifyPasscode(passcode)) {
                        passcode = ""
                        errorMessage = null
                        onUnlock()
                    } else {
                        lockoutSeconds = lockManager.getRemainingLockoutSeconds()
                        errorMessage = if (lockoutSeconds > 0) {
                            "تم تجاوز عدد المحاولات. يرجى الانتظار $lockoutSeconds ثانية"
                        } else {
                            "كلمة المرور غير صحيحة"
                        }
                    }
                }
            }

            val attemptPinUnlock = {
                if (lockoutSeconds == 0) {
                    if (!LockCredentialHelper.isValidPin(pinCode)) {
                        errorMessage = "رقم PIN يجب أن يكون 4 أرقام على الأقل"
                    } else if (lockManager.verifyPin(pinCode)) {
                        pinCode = ""
                        errorMessage = null
                        onUnlock()
                    } else {
                        pinCode = ""
                        lockoutSeconds = lockManager.getRemainingLockoutSeconds()
                        errorMessage = if (lockoutSeconds > 0) {
                            "تم تجاوز عدد المحاولات. يرجى الانتظار $lockoutSeconds ثانية"
                        } else {
                            "رقم PIN غير صحيح"
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.screenBackground)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                EditionBrandLogo(
                    contentDescription = "شعار التطبيق",
                    tint = colors.textPrimary
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )

                Spacer(modifier = Modifier.height(24.dp))

                when (credentialType) {
                    LockCredentialType.PASSWORD -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(AppDesignTokens.SubCardCornerRadius))
                                .background(colors.cardBackground)
                                .border(
                                    width = 1.dp,
                                    color = if (errorMessage != null) colors.textPrimary else colors.divider,
                                    shape = RoundedCornerShape(AppDesignTokens.SubCardCornerRadius)
                                )
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                BasicTextField(
                                    value = passcode,
                                    onValueChange = {
                                        passcode = it
                                        errorMessage = null
                                    },
                                    singleLine = true,
                                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Password,
                                        imeAction = ImeAction.Done
                                    ),
                                    keyboardActions = KeyboardActions(onDone = { attemptPasscodeUnlock() }),
                                    textStyle = TextStyle(
                                        color = colors.textPrimary,
                                        fontSize = 16.sp,
                                        textAlign = TextAlign.Start
                                    ),
                                    cursorBrush = SolidColor(colors.textPrimary),
                                    enabled = lockoutSeconds == 0,
                                    modifier = Modifier.weight(1f),
                                    decorationBox = { innerTextField ->
                                        if (passcode.isEmpty()) {
                                            Text(
                                                text = "أدخل كلمة المرور",
                                                color = colors.textSecondary.copy(alpha = 0.6f),
                                                fontSize = 16.sp
                                            )
                                        }
                                        innerTextField()
                                    }
                                )

                                IconButton(
                                    onClick = { passwordVisible = !passwordVisible },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = if (passwordVisible) "إخفاء" else "إظهار",
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        LockStatusFeedbackText(
                            lockoutSeconds = lockoutSeconds,
                            errorMessage = errorMessage
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        AppPrimaryButton(
                            text = "فتح التطبيق",
                            onClick = { attemptPasscodeUnlock() },
                            enabled = passcode.isNotBlank() && lockoutSeconds == 0,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    LockCredentialType.PIN -> {
                        Text(
                            text = "أدخل رقم PIN",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        PinCodeEntrySection(
                            pin = pinCode,
                            onPinChange = {
                                pinCode = it
                                errorMessage = null
                            },
                            onSubmit = { attemptPinUnlock() },
                            enabled = lockoutSeconds == 0,
                            isError = errorMessage != null || lockoutSeconds > 0
                        )

                        LockStatusFeedbackText(
                            lockoutSeconds = lockoutSeconds,
                            errorMessage = errorMessage
                        )
                    }

                    LockCredentialType.PATTERN -> {
                        Text(
                            text = "ارسم النمط لفتح التطبيق",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary,
                            textAlign = TextAlign.Center
                        )

                        LockStatusFeedbackText(
                            lockoutSeconds = lockoutSeconds,
                            errorMessage = errorMessage
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        PatternLockCanvas(
                            modifier = Modifier.size(252.dp),
                            enabled = lockoutSeconds == 0,
                            isError = patternIsError,
                            previewNodes = patternPreviewNodes,
                            onPatternChanged = {
                                errorMessage = null
                                patternIsError = false
                                patternPreviewNodes = emptyList()
                            },
                            onPatternComplete = { nodes ->
                                if (lockoutSeconds == 0) {
                                    if (!LockCredentialHelper.isValidPattern(nodes)) {
                                        patternPreviewNodes = nodes
                                        patternIsError = true
                                        errorMessage = "النمط قصير جداً (4 نقاط على الأقل)"
                                    } else if (lockManager.verifyPattern(nodes)) {
                                        errorMessage = null
                                        patternIsError = false
                                        patternPreviewNodes = emptyList()
                                        onUnlock()
                                    } else {
                                        patternPreviewNodes = nodes
                                        patternIsError = true
                                        lockoutSeconds = lockManager.getRemainingLockoutSeconds()
                                        errorMessage = if (lockoutSeconds > 0) {
                                            "تم تجاوز عدد المحاولات. يرجى الانتظار $lockoutSeconds ثانية"
                                        } else {
                                            "النمط غير صحيح"
                                        }
                                    }
                                }
                            }
                        )
                    }

                    LockCredentialType.NONE -> Unit
                }

                if (lockMode.usesBiometric()) {
                    Spacer(modifier = Modifier.height(22.dp))

                    IconButton(
                        onClick = triggerBiometric,
                        modifier = Modifier.size(56.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Fingerprint,
                            contentDescription = "فتح بالمقاييس الحيوية",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(42.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LockStatusFeedbackText(
    lockoutSeconds: Int,
    errorMessage: String?
) {
    val colors = LocalAppColors.current
    if (lockoutSeconds > 0) {
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "المحاولات مقيدة. يرجى الانتظار $lockoutSeconds ثانية",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
            textAlign = TextAlign.Center
        )
    } else if (errorMessage != null) {
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = errorMessage,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
            textAlign = TextAlign.Center
        )
    }
}
