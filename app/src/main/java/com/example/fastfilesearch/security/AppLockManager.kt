package com.example.fastfilesearch.security

import android.content.Context
import android.content.SharedPreferences
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

enum class LockCredentialType {
    NONE,
    PIN,
    PATTERN,
    PASSWORD
}

enum class AppLockMode(val titleArabic: String, val shortTitleArabic: String) {
    DISABLED("معطّل", "معطّل"),
    BIOMETRIC_ONLY("المقاييس الحيوية فقط", "المقاييس الحيوية"),
    PASSCODE_ONLY("كلمة مرور فقط", "كلمة مرور"),
    PIN_ONLY("رقم PIN فقط", "رقم PIN"),
    PATTERN_ONLY("النمط فقط", "النمط"),
    BOTH("المقاييس الحيوية وكلمة المرور", "المقاييس الحيوية وكلمة المرور"),
    BIOMETRIC_AND_PIN("المقاييس الحيوية وPIN", "المقاييس الحيوية وPIN"),
    BIOMETRIC_AND_PATTERN("المقاييس الحيوية والنمط", "المقاييس الحيوية والنمط");

    fun usesBiometric(): Boolean =
        this == BIOMETRIC_ONLY || this == BOTH || this == BIOMETRIC_AND_PIN || this == BIOMETRIC_AND_PATTERN

    fun credentialType(): LockCredentialType = when (this) {
        PASSCODE_ONLY, BOTH -> LockCredentialType.PASSWORD
        PIN_ONLY, BIOMETRIC_AND_PIN -> LockCredentialType.PIN
        PATTERN_ONLY, BIOMETRIC_AND_PATTERN -> LockCredentialType.PATTERN
        DISABLED, BIOMETRIC_ONLY -> LockCredentialType.NONE
    }

    fun requiresCredential(): Boolean = credentialType() != LockCredentialType.NONE

    fun withBiometric(enabled: Boolean): AppLockMode = when (credentialType()) {
        LockCredentialType.NONE -> if (enabled) BIOMETRIC_ONLY else DISABLED
        LockCredentialType.PASSWORD -> if (enabled) BOTH else PASSCODE_ONLY
        LockCredentialType.PIN -> if (enabled) BIOMETRIC_AND_PIN else PIN_ONLY
        LockCredentialType.PATTERN -> if (enabled) BIOMETRIC_AND_PATTERN else PATTERN_ONLY
    }
}

object LockCredentialHelper {
    const val MIN_PIN_LENGTH = 4
    const val MIN_PATTERN_NODES = 4

    fun isValidPin(pin: String): Boolean {
        return pin.length >= MIN_PIN_LENGTH && pin.all { it.isDigit() }
    }

    fun isValidPattern(nodes: List<Int>): Boolean {
        return nodes.size >= MIN_PATTERN_NODES &&
            nodes.distinct().size == nodes.size &&
            nodes.all { it in 0..8 }
    }

    fun encodePattern(nodes: List<Int>): String = nodes.joinToString("-")

    /**
     * Appends [nextNode] to [current], auto-inserting any skipped colinear midpoint on the 3x3 grid.
     */
    fun appendPatternNode(current: List<Int>, nextNode: Int): List<Int> {
        if (nextNode !in 0..8 || nextNode in current) return current
        val updated = current.toMutableList()
        val last = updated.lastOrNull()
        if (last != null) {
            val r1 = last / 3
            val c1 = last % 3
            val r2 = nextNode / 3
            val c2 = nextNode % 3
            if ((r1 + r2) % 2 == 0 && (c1 + c2) % 2 == 0) {
                val mid = ((r1 + r2) / 2) * 3 + ((c1 + c2) / 2)
                if (mid !in updated) {
                    updated.add(mid)
                }
            }
        }
        updated.add(nextNode)
        return updated
    }
}

enum class AutoLockTimeout(val titleArabic: String, val durationMs: Long) {
    IMMEDIATE("فوراً", 0L),
    ONE_MINUTE("بعد دقيقة", 60_000L),
    FIVE_MINUTES("بعد 5 دقائق", 300_000L)
}

object CryptoHelper {
    private const val ITERATIONS = 10000
    private const val KEY_LENGTH = 256
    private const val ALGORITHM = "PBKDF2WithHmacSHA256"

    fun generateSalt(size: Int = 16): ByteArray {
        val salt = ByteArray(size)
        SecureRandom().nextBytes(salt)
        return salt
    }

    fun hashPasscode(passcode: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(passcode.toCharArray(), salt, ITERATIONS, KEY_LENGTH)
        val factory = SecretKeyFactory.getInstance(ALGORITHM)
        return factory.generateSecret(spec).encoded
    }

    fun verifyPasscode(passcode: String, salt: ByteArray, expectedHash: ByteArray): Boolean {
        val computed = hashPasscode(passcode, salt)
        return MessageDigest.isEqual(computed, expectedHash)
    }
}

class AppLockManager(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _lockMode = MutableStateFlow(loadLockMode())
    val lockModeFlow: StateFlow<AppLockMode> = _lockMode.asStateFlow()

    private val _autoLockTimeout = MutableStateFlow(loadAutoLockTimeout())
    val autoLockTimeoutFlow: StateFlow<AutoLockTimeout> = _autoLockTimeout.asStateFlow()

    private val _isLocked = MutableStateFlow(_lockMode.value != AppLockMode.DISABLED)
    val isLocked: StateFlow<Boolean> = _isLocked.asStateFlow()

    var lastBackgroundTimestamp: Long = 0L
        internal set

    var suppressNextLock: Boolean = false
        internal set

    var failedAttempts: Int = prefs.getInt(KEY_FAILED_ATTEMPTS, 0)
        internal set

    var lockoutUntilTimestamp: Long = prefs.getLong(KEY_LOCKOUT_UNTIL, 0L)
        internal set

    val lockMode: AppLockMode
        get() = _lockMode.value

    val autoLockTimeout: AutoLockTimeout
        get() = _autoLockTimeout.value

    fun hasPasscode(): Boolean = hasSecret(KEY_PASSCODE_HASH, KEY_PASSCODE_SALT)

    fun setPasscode(passcode: String) = setSecret(KEY_PASSCODE_HASH, KEY_PASSCODE_SALT, passcode)

    fun clearPasscode() = clearSecret(KEY_PASSCODE_HASH, KEY_PASSCODE_SALT)

    fun verifyPasscode(passcode: String, currentTime: Long = System.currentTimeMillis()): Boolean =
        verifySecret(KEY_PASSCODE_HASH, KEY_PASSCODE_SALT, passcode, currentTime)

    fun hasPin(): Boolean = hasSecret(KEY_PIN_HASH, KEY_PIN_SALT)

    fun setPin(pin: String) {
        require(LockCredentialHelper.isValidPin(pin)) { "PIN must contain at least 4 digits" }
        setSecret(KEY_PIN_HASH, KEY_PIN_SALT, pin)
    }

    fun clearPin() = clearSecret(KEY_PIN_HASH, KEY_PIN_SALT)

    fun verifyPin(pin: String, currentTime: Long = System.currentTimeMillis()): Boolean =
        verifySecret(KEY_PIN_HASH, KEY_PIN_SALT, pin, currentTime)

    fun hasPattern(): Boolean = hasSecret(KEY_PATTERN_HASH, KEY_PATTERN_SALT)

    fun setPattern(nodes: List<Int>) {
        require(LockCredentialHelper.isValidPattern(nodes)) { "Pattern must contain at least 4 distinct nodes" }
        setSecret(KEY_PATTERN_HASH, KEY_PATTERN_SALT, LockCredentialHelper.encodePattern(nodes))
    }

    fun clearPattern() = clearSecret(KEY_PATTERN_HASH, KEY_PATTERN_SALT)

    fun verifyPattern(nodes: List<Int>, currentTime: Long = System.currentTimeMillis()): Boolean {
        if (!LockCredentialHelper.isValidPattern(nodes)) {
            return verifySecret(KEY_PATTERN_HASH, KEY_PATTERN_SALT, "", currentTime)
        }
        return verifySecret(
            KEY_PATTERN_HASH,
            KEY_PATTERN_SALT,
            LockCredentialHelper.encodePattern(nodes),
            currentTime
        )
    }

    fun hasCredential(type: LockCredentialType): Boolean = when (type) {
        LockCredentialType.NONE -> true
        LockCredentialType.PIN -> hasPin()
        LockCredentialType.PATTERN -> hasPattern()
        LockCredentialType.PASSWORD -> hasPasscode()
    }

    private fun hasSecret(hashKey: String, saltKey: String): Boolean {
        return prefs.contains(hashKey) && prefs.contains(saltKey)
    }

    private fun setSecret(hashKey: String, saltKey: String, secret: String) {
        val salt = CryptoHelper.generateSalt(16)
        val hash = CryptoHelper.hashPasscode(secret, salt)
        prefs.edit()
            .putString(saltKey, Base64.getEncoder().encodeToString(salt))
            .putString(hashKey, Base64.getEncoder().encodeToString(hash))
            .apply()
    }

    private fun clearSecret(hashKey: String, saltKey: String) {
        prefs.edit()
            .remove(saltKey)
            .remove(hashKey)
            .apply()
    }

    private fun verifySecret(
        hashKey: String,
        saltKey: String,
        input: String,
        currentTime: Long
    ): Boolean {
        if (getRemainingLockoutSeconds(currentTime) > 0) {
            return false
        }

        val saltStr = prefs.getString(saltKey, null) ?: return false
        val hashStr = prefs.getString(hashKey, null) ?: return false

        val salt = Base64.getDecoder().decode(saltStr)
        val expectedHash = Base64.getDecoder().decode(hashStr)

        val success = CryptoHelper.verifyPasscode(input, salt, expectedHash)
        if (success) {
            unlock()
        } else {
            failedAttempts++
            if (failedAttempts >= 5) {
                lockoutUntilTimestamp = currentTime + 30_000L
            }
            persistRateLimitState()
        }
        return success
    }

    private fun persistRateLimitState() {
        prefs.edit()
            .putInt(KEY_FAILED_ATTEMPTS, failedAttempts)
            .putLong(KEY_LOCKOUT_UNTIL, lockoutUntilTimestamp)
            .apply()
    }

    fun getRemainingLockoutSeconds(currentTime: Long = System.currentTimeMillis()): Int {
        return if (currentTime < lockoutUntilTimestamp) {
            val remainingMs = lockoutUntilTimestamp - currentTime
            maxOf(1, ((remainingMs + 999) / 1000).toInt())
        } else {
            0
        }
    }

    fun setLockMode(mode: AppLockMode) {
        prefs.edit().putString(KEY_LOCK_MODE, mode.name).apply()
        _lockMode.value = mode
        if (mode == AppLockMode.DISABLED) {
            _isLocked.value = false
            failedAttempts = 0
            lockoutUntilTimestamp = 0L
            persistRateLimitState()
        }
    }

    fun setAutoLockTimeout(timeout: AutoLockTimeout) {
        prefs.edit().putString(KEY_AUTO_LOCK_TIMEOUT, timeout.name).apply()
        _autoLockTimeout.value = timeout
    }

    fun lock() {
        if (_lockMode.value != AppLockMode.DISABLED) {
            _isLocked.value = true
        }
    }

    fun unlock() {
        _isLocked.value = false
        failedAttempts = 0
        lockoutUntilTimestamp = 0L
        persistRateLimitState()
    }

    fun suppressNextLockOnce() {
        suppressNextLock = true
    }

    fun clearSuppressedLock() {
        suppressNextLock = false
    }

    fun onAppBackgrounded(timestamp: Long = System.currentTimeMillis()) {
        if (suppressNextLock) {
            suppressNextLock = false
            return
        }
        lastBackgroundTimestamp = timestamp
        if (_autoLockTimeout.value == AutoLockTimeout.IMMEDIATE && _lockMode.value != AppLockMode.DISABLED) {
            _isLocked.value = true
        }
    }

    fun onAppForegrounded(timestamp: Long = System.currentTimeMillis()) {
        if (_lockMode.value == AppLockMode.DISABLED) {
            _isLocked.value = false
            return
        }
        if (_isLocked.value) {
            return
        }
        if (lastBackgroundTimestamp > 0L) {
            val elapsed = timestamp - lastBackgroundTimestamp
            if (elapsed >= _autoLockTimeout.value.durationMs) {
                _isLocked.value = true
            }
        }
        lastBackgroundTimestamp = 0L
    }

    companion object {
        private const val PREFS_NAME = "app_lock_prefs"
        private const val KEY_LOCK_MODE = "lock_mode"
        private const val KEY_AUTO_LOCK_TIMEOUT = "auto_lock_timeout"
        private const val KEY_PASSCODE_HASH = "passcode_hash"
        private const val KEY_PASSCODE_SALT = "passcode_salt"
        private const val KEY_PIN_HASH = "pin_hash"
        private const val KEY_PIN_SALT = "pin_salt"
        private const val KEY_PATTERN_HASH = "pattern_hash"
        private const val KEY_PATTERN_SALT = "pattern_salt"
        private const val KEY_FAILED_ATTEMPTS = "failed_attempts"
        private const val KEY_LOCKOUT_UNTIL = "lockout_until"

        @Volatile
        private var instance: AppLockManager? = null

        fun getInstance(context: Context): AppLockManager {
            return instance ?: synchronized(this) {
                instance ?: AppLockManager(context.applicationContext).also { instance = it }
            }
        }

        fun canAuthenticateBiometric(context: Context): Boolean {
            val biometricManager = BiometricManager.from(context)
            return biometricManager.canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
            ) == BiometricManager.BIOMETRIC_SUCCESS
        }

        fun canAuthenticateDeviceCredential(context: Context): Boolean {
            val biometricManager = BiometricManager.from(context)
            val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
            return biometricManager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
        }

        fun showBiometricPrompt(
            activity: FragmentActivity,
            title: String = "فتح التطبيق",
            subtitle: String = "استخدم المقاييس الحيوية للمتابعة",
            negativeButtonText: String = "إلغاء",
            onSuccess: () -> Unit,
            onError: (String) -> Unit = {}
        ) {
            val executor = ContextCompat.getMainExecutor(activity)
            val callback = object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    onError(errString.toString())
                }
            }

            val promptInfo = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setNegativeButtonText(negativeButtonText)
                .setAllowedAuthenticators(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
                )
                .build()

            val biometricPrompt = BiometricPrompt(activity, executor, callback)
            biometricPrompt.authenticate(promptInfo)
        }

        fun showDeviceCredentialFallbackPrompt(
            activity: FragmentActivity,
            title: String = "فتح التطبيق",
            subtitle: String = "استخدم قفل الجهاز للمتابعة",
            onSuccess: () -> Unit,
            onError: (String) -> Unit = {}
        ) {
            val executor = ContextCompat.getMainExecutor(activity)
            val callback = object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    onError(errString.toString())
                }
            }

            val promptInfo = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setAllowedAuthenticators(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.BIOMETRIC_WEAK or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL
                )
                .build()

            val biometricPrompt = BiometricPrompt(activity, executor, callback)
            biometricPrompt.authenticate(promptInfo)
        }
    }

    private fun loadLockMode(): AppLockMode {
        val name = prefs.getString(KEY_LOCK_MODE, AppLockMode.DISABLED.name)
        val parsed = try {
            AppLockMode.valueOf(name ?: AppLockMode.DISABLED.name)
        } catch (_: Exception) {
            AppLockMode.DISABLED
        }
        val credType = parsed.credentialType()
        return if (credType != LockCredentialType.NONE && !hasCredential(credType)) {
            if (parsed.usesBiometric()) AppLockMode.BIOMETRIC_ONLY else AppLockMode.DISABLED
        } else {
            parsed
        }
    }

    private fun loadAutoLockTimeout(): AutoLockTimeout {
        val name = prefs.getString(KEY_AUTO_LOCK_TIMEOUT, AutoLockTimeout.IMMEDIATE.name)
        return try {
            AutoLockTimeout.valueOf(name ?: AutoLockTimeout.IMMEDIATE.name)
        } catch (_: Exception) {
            AutoLockTimeout.IMMEDIATE
        }
    }
}
