package com.example.fastfilesearch.desktop.database

import com.example.fastfilesearch.desktop.edition.DesktopEditionConfig
import com.example.fastfilesearch.desktop.storage.DesktopAppStorage
import com.sun.jna.Platform
import com.sun.jna.platform.win32.Crypt32Util
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import java.util.Arrays
import java.util.Base64
import java.util.Properties
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class DesktopDatabaseEncryptionException(
    message: String,
    cause: Throwable? = null
) : IllegalStateException(message, cause)

interface DesktopDekProtector {
    val wrappingMode: String
    fun protect(plainDek: ByteArray): ByteArray
    fun unprotect(protectedBlob: ByteArray): ByteArray
}

/**
 * Default Windows DPAPI protector bound to the current Windows device and user logon session.
 */
object WindowsDpapiDekProtector : DesktopDekProtector {
    override val wrappingMode: String = "WINDOWS_DPAPI"
    private val entropyBytes: ByteArray
        get() = DesktopEditionConfig.current.dpapiEntropy.toByteArray(StandardCharsets.UTF_8)

    override fun protect(plainDek: ByteArray): ByteArray {
        if (!Platform.isWindows()) {
            throw DesktopDatabaseEncryptionException("حماية مفتاح قاعدة البيانات عبر DPAPI تتطلب نظام ويندوز.")
        }
        return try {
            Crypt32Util.cryptProtectData(
                plainDek,
                entropyBytes,
                0,
                DesktopEditionConfig.current.dpapiDescription,
                null
            )
        } catch (t: Throwable) {
            throw DesktopDatabaseEncryptionException("تعذّر تغليف مفتاح قاعدة البيانات عبر Windows DPAPI.", t)
        }
    }

    override fun unprotect(protectedBlob: ByteArray): ByteArray {
        if (!Platform.isWindows()) {
            throw DesktopDatabaseEncryptionException("فك تغليف مفتاح قاعدة البيانات عبر DPAPI يتطلب نظام ويندوز.")
        }
        return try {
            Crypt32Util.cryptUnprotectData(protectedBlob, entropyBytes, 0, null)
        } catch (t: Throwable) {
            throw DesktopDatabaseEncryptionException(
                "تعذّر فك تشفير مفتاح قاعدة البيانات عبر Windows DPAPI. قد يكون الملف منقولاً من جهاز أو حساب مستخدم آخر أو تالفاً.",
                t
            )
        }
    }
}

interface DesktopDatabaseKeyProvider {
    fun hasStoredKey(): Boolean
    fun getOrCreateDatabaseKey(): ByteArray
}

/**
 * Manages the 256-bit Database Encryption Key (DEK) wrapped inside an extensible key envelope
 * so App Lock passcodes can wrap/rewrap the same DEK later without re-encrypting index.db.
 */
class DesktopDatabaseKeyManager(
    private val keyFile: File,
    private val protector: DesktopDekProtector = WindowsDpapiDekProtector,
    private val random: SecureRandom = SecureRandom()
) : DesktopDatabaseKeyProvider {

    companion object {
        const val DEK_SIZE_BYTES = 32
        private const val ENVELOPE_VERSION = "1"
        private const val PROP_VERSION = "envelope_version"
        private const val PROP_WRAPPING_MODE = "wrapping_mode"
        private const val PROP_WRAPPED_DEK = "wrapped_dek"
        private const val PROP_CREATED_AT = "created_at_ms"
        private const val PROP_PASSCODE_SALT = "passcode_kek_salt"
        private const val PROP_PASSCODE_IV = "passcode_dek_iv"
        private const val PROP_PASSCODE_WRAPPED_DEK = "passcode_wrapped_dek"
        private const val PROP_PASSCODE_KDF_ITER = "passcode_kdf_iter"
        private const val PASSCODE_KDF_ITERATIONS = 120_000
        private const val GCM_TAG_BITS = 128

        fun forBaseDir(
            baseDir: File = DesktopAppStorage.defaultAppDataDir(),
            protector: DesktopDekProtector = WindowsDpapiDekProtector
        ): DesktopDatabaseKeyManager {
            return DesktopDatabaseKeyManager(DesktopAppStorage.getIndexKeyFile(baseDir), protector)
        }
    }

    @Synchronized
    override fun hasStoredKey(): Boolean = keyFile.exists() && keyFile.isFile && keyFile.length() > 0L

    @Synchronized
    override fun getOrCreateDatabaseKey(): ByteArray {
        if (hasStoredKey()) {
            return loadExistingDek()
        }
        val dek = ByteArray(DEK_SIZE_BYTES)
        random.nextBytes(dek)
        return try {
            val wrapped = protector.protect(dek)
            val props = Properties().apply {
                setProperty(PROP_VERSION, ENVELOPE_VERSION)
                setProperty(PROP_WRAPPING_MODE, protector.wrappingMode)
                setProperty(PROP_WRAPPED_DEK, Base64.getEncoder().encodeToString(wrapped))
                setProperty(PROP_CREATED_AT, System.currentTimeMillis().toString())
            }
            writePropertiesAtomically(props)
            dek.copyOf()
        } catch (t: Throwable) {
            Arrays.fill(dek, 0)
            if (t is DesktopDatabaseEncryptionException) throw t
            throw DesktopDatabaseEncryptionException("تعذّر إنشاء مفتاح تشفير قاعدة البيانات: ${t.message}", t)
        } finally {
            Arrays.fill(dek, 0)
        }
    }

    /**
     * Future App Lock binding seam: stores a passcode-wrapped copy of the existing DEK without touching index.db.
     */
    @Synchronized
    fun bindPasscodeWrapper(passcode: CharArray) {
        require(passcode.isNotEmpty()) { "Passcode must not be empty" }
        val props = readPropertiesStrict()
        val dek = loadExistingDek()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val kek = derivePasscodeKek(passcode, salt, PASSCODE_KDF_ITERATIONS)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            val wrappedByPasscode = cipher.doFinal(dek)
            val enc = Base64.getEncoder()
            props.setProperty(PROP_PASSCODE_SALT, enc.encodeToString(salt))
            props.setProperty(PROP_PASSCODE_IV, enc.encodeToString(iv))
            props.setProperty(PROP_PASSCODE_WRAPPED_DEK, enc.encodeToString(wrappedByPasscode))
            props.setProperty(PROP_PASSCODE_KDF_ITER, PASSCODE_KDF_ITERATIONS.toString())
            writePropertiesAtomically(props)
        } finally {
            Arrays.fill(dek, 0)
            Arrays.fill(kek, 0)
        }
    }

    @Synchronized
    fun hasPasscodeWrapper(): Boolean {
        if (!hasStoredKey()) return false
        val props = readPropertiesStrict()
        return !props.getProperty(PROP_PASSCODE_WRAPPED_DEK).isNullOrBlank()
    }

    @Synchronized
    fun unwrapDekWithPasscode(passcode: CharArray): ByteArray {
        val props = readPropertiesStrict()
        val saltB64 = props.getProperty(PROP_PASSCODE_SALT)
            ?: throw DesktopDatabaseEncryptionException("لا يوجد غلاف رمز قفل مرتبط بمفتاح القاعدة.")
        val ivB64 = props.getProperty(PROP_PASSCODE_IV)
            ?: throw DesktopDatabaseEncryptionException("بيانات التهيئة لمغلف رمز القفل ناقصة.")
        val cipherB64 = props.getProperty(PROP_PASSCODE_WRAPPED_DEK)
            ?: throw DesktopDatabaseEncryptionException("بيانات مفتاح القاعدة المغلف مفقودة.")
        val iter = props.getProperty(PROP_PASSCODE_KDF_ITER)?.toIntOrNull() ?: PASSCODE_KDF_ITERATIONS

        val dec = Base64.getDecoder()
        val kek = derivePasscodeKek(passcode, dec.decode(saltB64), iter)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(GCM_TAG_BITS, dec.decode(ivB64)))
            val dek = cipher.doFinal(dec.decode(cipherB64))
            if (dek.size != DEK_SIZE_BYTES) {
                throw DesktopDatabaseEncryptionException("طول مفتاح قاعدة البيانات المفكوك غير صالح.")
            }
            dek
        } catch (t: Throwable) {
            if (t is DesktopDatabaseEncryptionException) throw t
            throw DesktopDatabaseEncryptionException("تعذّر فك غلاف مفتاح قاعدة البيانات برمز القفل.", t)
        } finally {
            Arrays.fill(kek, 0)
        }
    }

    @Synchronized
    fun clearPasscodeWrapper() {
        if (!hasStoredKey()) return
        val props = readPropertiesStrict()
        props.remove(PROP_PASSCODE_SALT)
        props.remove(PROP_PASSCODE_IV)
        props.remove(PROP_PASSCODE_WRAPPED_DEK)
        props.remove(PROP_PASSCODE_KDF_ITER)
        writePropertiesAtomically(props)
    }

    private fun loadExistingDek(): ByteArray {
        val props = readPropertiesStrict()
        val wrappedB64 = props.getProperty(PROP_WRAPPED_DEK)?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: throw DesktopDatabaseEncryptionException("ملف مفتاح قاعدة البيانات تالف أو فارغ: ${keyFile.name}")
        val wrappedBytes = try {
            Base64.getDecoder().decode(wrappedB64)
        } catch (t: Throwable) {
            throw DesktopDatabaseEncryptionException("ترميز مفتاح قاعدة البيانات غير صالح.", t)
        }
        val unwrapped = protector.unprotect(wrappedBytes)
        if (unwrapped.size != DEK_SIZE_BYTES) {
            Arrays.fill(unwrapped, 0)
            throw DesktopDatabaseEncryptionException("حجم مفتاح تشفير قاعدة البيانات غير صحيح.")
        }
        return unwrapped
    }

    private fun readPropertiesStrict(): Properties {
        val bytes = try {
            Files.readAllBytes(keyFile.toPath())
        } catch (t: Throwable) {
            throw DesktopDatabaseEncryptionException("تعذّر قراءة ملف مفتاح قاعدة البيانات: ${keyFile.name}", t)
        }
        val props = Properties()
        try {
            InputStreamReader(ByteArrayInputStream(bytes), StandardCharsets.UTF_8).use { reader ->
                props.load(reader)
            }
        } catch (t: Throwable) {
            throw DesktopDatabaseEncryptionException("ملف مفتاح قاعدة البيانات تالف.", t)
        }
        return props
    }

    private fun writePropertiesAtomically(props: Properties) {
        keyFile.parentFile?.mkdirs()
        val out = ByteArrayOutputStream()
        OutputStreamWriter(out, StandardCharsets.UTF_8).use { writer ->
            props.store(writer, DesktopEditionConfig.current.keyEnvelopeComment)
        }
        val tempFile = File(keyFile.parentFile, "${keyFile.name}.tmp")
        try {
            Files.write(tempFile.toPath(), out.toByteArray())
            try {
                Files.move(
                    tempFile.toPath(),
                    keyFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tempFile.toPath(), keyFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    private fun derivePasscodeKek(passcode: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(passcode, salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
