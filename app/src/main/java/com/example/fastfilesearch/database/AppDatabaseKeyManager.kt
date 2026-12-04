package com.example.fastfilesearch.database

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Arrays
import java.util.Base64
import java.util.Properties
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class AppDatabaseEncryptionException(
    message: String,
    cause: Throwable? = null
) : IllegalStateException(message, cause)

interface AppDekWrapperCipher {
    val wrappingMode: String
    fun encrypt(plainDek: ByteArray): Pair<ByteArray, ByteArray>
    fun decrypt(iv: ByteArray, cipherText: ByteArray): ByteArray
}

/**
 * Hardware-backed Android Keystore AES-256-GCM master key wrapper (API 26+).
 */
class AndroidKeystoreDekCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) : AppDekWrapperCipher {

    companion object {
        const val DEFAULT_KEY_ALIAS = "SafeSearchIndexMasterKey_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }

    override val wrappingMode: String = "ANDROID_KEYSTORE"

    override fun encrypt(plainDek: ByteArray): Pair<ByteArray, ByteArray> {
        return try {
            val secretKey = getOrCreateMasterKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val cipherText = cipher.doFinal(plainDek)
            cipher.iv to cipherText
        } catch (t: Throwable) {
            throw AppDatabaseEncryptionException("تعذّر تغليف مفتاح قاعدة البيانات عبر Android Keystore.", t)
        }
    }

    override fun decrypt(iv: ByteArray, cipherText: ByteArray): ByteArray {
        return try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val secretKey = (keyStore.getKey(keyAlias, null) as? SecretKey)
                ?: throw AppDatabaseEncryptionException("المفتاح الرئيسي في Android Keystore مفقود.")
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(cipherText)
        } catch (t: Throwable) {
            if (t is AppDatabaseEncryptionException) throw t
            throw AppDatabaseEncryptionException(
                "تعذّر فك تغليف مفتاح قاعدة البيانات عبر Android Keystore. قد يكون تالفاً أو منقولاً من جهاز آخر.",
                t
            )
        }
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(keyAlias, null) as? SecretKey)?.let { return it }

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }
}

interface AppDatabaseKeyProvider {
    fun hasStoredKey(): Boolean
    fun getOrCreateDatabaseKey(): ByteArray
}

/**
 * Generates and stores a random 256-bit DEK wrapped inside internal app storage (noBackupFilesDir),
 * separated cleanly from App Lock credentials so passcodes can wrap/rewrap the DEK in the future
 * without re-encrypting the SQLite database file.
 */
class AppDatabaseKeyManager(
    private val envelopeFile: File,
    private val wrapperCipher: AppDekWrapperCipher = AndroidKeystoreDekCipher(),
    private val random: SecureRandom = SecureRandom()
) : AppDatabaseKeyProvider {

    companion object {
        const val DEK_SIZE_BYTES = 32
        private const val ENVELOPE_FILE_NAME = "index_key.envelope"
        private const val ENVELOPE_VERSION = "1"
        private const val PROP_VERSION = "envelope_version"
        private const val PROP_WRAPPING_MODE = "wrapping_mode"
        private const val PROP_DEK_IV = "dek_iv"
        private const val PROP_WRAPPED_DEK = "wrapped_dek"
        private const val PROP_CREATED_AT = "created_at_ms"
        private const val PROP_PASSCODE_SALT = "passcode_kek_salt"
        private const val PROP_PASSCODE_IV = "passcode_dek_iv"
        private const val PROP_PASSCODE_WRAPPED_DEK = "passcode_wrapped_dek"
        private const val PROP_PASSCODE_KDF_ITER = "passcode_kdf_iter"
        private const val PASSCODE_KDF_ITERATIONS = 120_000
        private const val GCM_TAG_BITS = 128

        fun fromContext(context: Context): AppDatabaseKeyManager {
            val appCtx = context.applicationContext
            val internalDir = appCtx.noBackupFilesDir ?: appCtx.filesDir
            return AppDatabaseKeyManager(File(internalDir, ENVELOPE_FILE_NAME))
        }

        /**
         * Formats the 32-byte DEK into SQLCipher's raw hex key literal `x'<64hex>'` so both
         * SupportOpenHelperFactory and `ATTACH ... KEY` derive the exact same 256-bit key cleanly.
         */
        fun formatSqlCipherRawHexLiteral(dek: ByteArray): String {
            require(dek.size == DEK_SIZE_BYTES) { "Expected $DEK_SIZE_BYTES-byte DEK" }
            val hex = StringBuilder(DEK_SIZE_BYTES * 2)
            for (b in dek) {
                hex.append(Character.forDigit((b.toInt() ushr 4) and 0xF, 16))
                hex.append(Character.forDigit(b.toInt() and 0xF, 16))
            }
            return "x'$hex'"
        }

        fun formatSqlCipherRawHexKeyBytes(dek: ByteArray): ByteArray {
            return formatSqlCipherRawHexLiteral(dek).toByteArray(StandardCharsets.US_ASCII)
        }
    }

    @Synchronized
    override fun hasStoredKey(): Boolean {
        return envelopeFile.exists() && envelopeFile.isFile && envelopeFile.length() > 0L
    }

    @Synchronized
    override fun getOrCreateDatabaseKey(): ByteArray {
        if (hasStoredKey()) {
            return loadExistingDek()
        }
        val dek = ByteArray(DEK_SIZE_BYTES)
        random.nextBytes(dek)
        return try {
            val (iv, wrapped) = wrapperCipher.encrypt(dek)
            val enc = Base64.getEncoder()
            val props = Properties().apply {
                setProperty(PROP_VERSION, ENVELOPE_VERSION)
                setProperty(PROP_WRAPPING_MODE, wrapperCipher.wrappingMode)
                setProperty(PROP_DEK_IV, enc.encodeToString(iv))
                setProperty(PROP_WRAPPED_DEK, enc.encodeToString(wrapped))
                setProperty(PROP_CREATED_AT, System.currentTimeMillis().toString())
            }
            writePropertiesAtomically(props)
            dek.copyOf()
        } catch (t: Throwable) {
            Arrays.fill(dek, 0)
            if (t is AppDatabaseEncryptionException) throw t
            throw AppDatabaseEncryptionException("تعذّر إنشاء مفتاح تشفير قاعدة البيانات: ${t.message}", t)
        } finally {
            Arrays.fill(dek, 0)
        }
    }

    /**
     * Future App Lock binding seam: stores a passcode-wrapped copy of the existing DEK
     * without requiring re-encryption of `fast_file_search.db`.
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
            val wrapped = cipher.doFinal(dek)
            val enc = Base64.getEncoder()
            props.setProperty(PROP_PASSCODE_SALT, enc.encodeToString(salt))
            props.setProperty(PROP_PASSCODE_IV, enc.encodeToString(iv))
            props.setProperty(PROP_PASSCODE_WRAPPED_DEK, enc.encodeToString(wrapped))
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
            ?: throw AppDatabaseEncryptionException("لا يوجد غلاف رمز قفل مرتبط بمفتاح القاعدة.")
        val ivB64 = props.getProperty(PROP_PASSCODE_IV)
            ?: throw AppDatabaseEncryptionException("بيانات التهيئة لمغلف رمز القفل ناقصة.")
        val cipherB64 = props.getProperty(PROP_PASSCODE_WRAPPED_DEK)
            ?: throw AppDatabaseEncryptionException("بيانات مفتاح القاعدة المغلف مفقودة.")
        val iter = props.getProperty(PROP_PASSCODE_KDF_ITER)?.toIntOrNull() ?: PASSCODE_KDF_ITERATIONS

        val dec = Base64.getDecoder()
        val kek = derivePasscodeKek(passcode, dec.decode(saltB64), iter)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(GCM_TAG_BITS, dec.decode(ivB64)))
            val dek = cipher.doFinal(dec.decode(cipherB64))
            if (dek.size != DEK_SIZE_BYTES) {
                throw AppDatabaseEncryptionException("طول مفتاح قاعدة البيانات المفكوك غير صالح.")
            }
            dek
        } catch (t: Throwable) {
            if (t is AppDatabaseEncryptionException) throw t
            throw AppDatabaseEncryptionException("تعذّر فك غلاف مفتاح قاعدة البيانات برمز القفل.", t)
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
        val ivB64 = props.getProperty(PROP_DEK_IV)?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw AppDatabaseEncryptionException("بيانات متجه التهيئة لمفتاح القاعدة مفقودة.")
        val wrappedB64 = props.getProperty(PROP_WRAPPED_DEK)?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw AppDatabaseEncryptionException("ملف مفتاح قاعدة البيانات تالف أو فارغ.")
        val dec = Base64.getDecoder()
        val iv = try {
            dec.decode(ivB64)
        } catch (t: Throwable) {
            throw AppDatabaseEncryptionException("ترميز متجه التهيئة لمفتاح القاعدة غير صالح.", t)
        }
        val wrapped = try {
            dec.decode(wrappedB64)
        } catch (t: Throwable) {
            throw AppDatabaseEncryptionException("ترميز مفتاح قاعدة البيانات غير صالح.", t)
        }
        val dek = wrapperCipher.decrypt(iv, wrapped)
        if (dek.size != DEK_SIZE_BYTES) {
            Arrays.fill(dek, 0)
            throw AppDatabaseEncryptionException("حجم مفتاح تشفير قاعدة البيانات غير صحيح.")
        }
        return dek
    }

    private fun readPropertiesStrict(): Properties {
        val bytes = try {
            Files.readAllBytes(envelopeFile.toPath())
        } catch (t: Throwable) {
            throw AppDatabaseEncryptionException("تعذّر قراءة ملف مفتاح قاعدة البيانات: ${envelopeFile.name}", t)
        }
        val props = Properties()
        try {
            InputStreamReader(ByteArrayInputStream(bytes), StandardCharsets.UTF_8).use { reader ->
                props.load(reader)
            }
        } catch (t: Throwable) {
            throw AppDatabaseEncryptionException("ملف مفتاح قاعدة البيانات تالف.", t)
        }
        return props
    }

    private fun writePropertiesAtomically(props: Properties) {
        envelopeFile.parentFile?.mkdirs()
        val out = ByteArrayOutputStream()
        OutputStreamWriter(out, StandardCharsets.UTF_8).use { writer ->
            props.store(writer, "SafeSearch Android Index Key Envelope (v1)")
        }
        val tempFile = File(envelopeFile.parentFile, "${envelopeFile.name}.tmp")
        try {
            Files.write(tempFile.toPath(), out.toByteArray())
            try {
                Files.move(
                    tempFile.toPath(),
                    envelopeFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tempFile.toPath(), envelopeFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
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
