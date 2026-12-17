package com.example.fastfilesearch.database

import com.example.fastfilesearch.edition.EditionConfig
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Arrays
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class DatabasePackageException(
    message: String,
    val isWrongPassword: Boolean = false,
    cause: Throwable? = null
) : IllegalStateException(message, cause)

enum class DatabasePackageMode(
    val code: Byte,
    val extension: String
) {
    APP_ENCRYPTED(1, PortableDatabasePackageCodec.EXT_APP_ENCRYPTED),
    PASSWORD_PROTECTED(2, PortableDatabasePackageCodec.EXT_PASSWORD_ENCRYPTED);

    companion object {
        fun fromCode(code: Byte): DatabasePackageMode? = entries.firstOrNull { it.code == code }
    }
}

data class PackageHeaderInfo(
    val formatVersion: Byte,
    val mode: DatabasePackageMode,
    val kdfIterations: Int,
    val salt: ByteArray,
    val baseNonce: ByteArray,
    val chunkSize: Int,
    val plainSourceBytes: Long,
    val rawHeaderBytes: ByteArray
) {
    val requiresPassword: Boolean
        get() = mode == DatabasePackageMode.PASSWORD_PROTECTED
}

/**
 * Cross-platform streaming binary container codec shared between Android (:app) and Desktop (:desktop):
 * - Automatic encrypted package (.ffsdb): GZIP + chunked AES-256-GCM with portable app-backup key mixed with per-file salt.
 * - Password encrypted package (.ffslock): GZIP + chunked AES-256-GCM with PBKDF2WithHmacSHA256 (210,000 iterations).
 * - Unique per-chunk 96-bit nonce derived by XORing the last 4 bytes of baseNonce with chunkIndex.
 * - Authenticated AAD per chunk = 56-byte file header + chunkIndex (4B BE) + isFinal flag (1B), rejecting truncation, reordering, and header tampering.
 */
object PortableDatabasePackageCodec {

    const val EXT_APP_ENCRYPTED = "ffsdb"
    const val EXT_PASSWORD_ENCRYPTED = "ffslock"

    const val FORMAT_VERSION: Byte = 1
    const val HEADER_SIZE_BYTES = 56
    const val CHUNK_SIZE_BYTES = 64 * 1024
    const val PBKDF2_ITERATIONS = 210_000
    const val MIN_PBKDF2_ITERATIONS = 100_000
    const val MAX_PBKDF2_ITERATIONS = 2_000_000
    const val SALT_SIZE_BYTES = 16
    const val NONCE_SIZE_BYTES = 12
    const val GCM_TAG_BITS = 128
    private const val GCM_TAG_BYTES = 16
    private const val STREAM_BUFFER_BYTES = 64 * 1024
    private const val MAX_CHUNK_SIZE_BYTES = 1024 * 1024

    private val MAGIC_BYTES = "SSDBPKG1".toByteArray(StandardCharsets.US_ASCII)

    private class ThrottledProgressEmitter(
        private val downstream: ((Float, String) -> Unit)?
    ) {
        private var lastPercent = -1
        private var lastMessage: String? = null

        fun emit(fraction: Float, message: String) {
            val cb = downstream ?: return
            val clamped = fraction.coerceIn(0f, 1f)
            val pct = (clamped * 100f).toInt()
            if (pct != lastPercent || message != lastMessage) {
                lastPercent = pct
                lastMessage = message
                cb(clamped, message)
            }
        }
    }

    fun inspectHeader(input: InputStream): PackageHeaderInfo {
        val headerBytes = readHeaderBytesStrict(input)
        return parseHeaderBytes(headerBytes)
    }

    fun encryptFileToPackage(
        sourcePlainFile: File,
        outputStream: OutputStream,
        tempWorkingDir: File,
        mode: DatabasePackageMode,
        password: CharArray? = null,
        onProgress: ((Float, String) -> Unit)? = null
    ) {
        if (!sourcePlainFile.exists() || !sourcePlainFile.isFile || sourcePlainFile.length() <= 0L) {
            throw DatabasePackageException("ملف قاعدة البيانات المؤقت للتصدير غير صالح أو فارغ.")
        }
        if (mode == DatabasePackageMode.PASSWORD_PROTECTED && (password == null || password.isEmpty())) {
            throw DatabasePackageException("يرجى إدخال كلمة سر صالحة للتشفير.")
        }

        tempWorkingDir.mkdirs()
        val compressedTemp = File.createTempFile("pkg_cmp_", ".gz", tempWorkingDir)
        var derivedKey: ByteArray? = null
        val emitter = ThrottledProgressEmitter(onProgress)
        try {
            val plainSize = sourcePlainFile.length()
            emitter.emit(0.20f, "جارٍ ضغط قاعدة البيانات...")
            compressFile(sourcePlainFile, compressedTemp, plainSize) { ratio ->
                emitter.emit(0.20f + 0.30f * ratio, "جارٍ ضغط قاعدة البيانات...")
            }

            val totalCompressed = compressedTemp.length()
            if (totalCompressed <= 0L) {
                throw DatabasePackageException("فشل ضغط بيانات التصدير.")
            }

            val random = SecureRandom()
            val salt = ByteArray(SALT_SIZE_BYTES).also { random.nextBytes(it) }
            val baseNonce = ByteArray(NONCE_SIZE_BYTES).also { random.nextBytes(it) }
            val iterations = if (mode == DatabasePackageMode.PASSWORD_PROTECTED) PBKDF2_ITERATIONS else 0

            val headerBytes = buildHeaderBytes(
                mode = mode,
                kdfIterations = iterations,
                salt = salt,
                baseNonce = baseNonce,
                chunkSize = CHUNK_SIZE_BYTES,
                plainSourceBytes = plainSize
            )

            emitter.emit(0.52f, "جارٍ اشتقاق مفتاح التشفير...")
            derivedKey = derivePackageKey(mode, salt, iterations, password)
            val keySpec = SecretKeySpec(derivedKey, "AES")

            val bufferedOut = BufferedOutputStream(outputStream, STREAM_BUFFER_BYTES)
            bufferedOut.write(headerBytes)

            val plainBuf = ByteArray(CHUNK_SIZE_BYTES)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            FileInputStream(compressedTemp).use { fis ->
                var remaining = totalCompressed
                var chunkIndex = 0
                while (remaining > 0L) {
                    val toRead = minOf(CHUNK_SIZE_BYTES.toLong(), remaining).toInt()
                    readFullyStrict(fis, plainBuf, toRead)
                    remaining -= toRead
                    val isFinal = (remaining == 0L)

                    val chunkNonce = deriveChunkNonce(baseNonce, chunkIndex)
                    val aad = buildChunkAad(headerBytes, chunkIndex, isFinal)
                    cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, chunkNonce))
                    cipher.updateAAD(aad)
                    val cipherBytes = cipher.doFinal(plainBuf, 0, toRead)

                    bufferedOut.write(if (isFinal) 1 else 0)
                    writeIntBigEndian(bufferedOut, cipherBytes.size)
                    bufferedOut.write(cipherBytes)

                    chunkIndex++
                    if ((chunkIndex and 0x0F) == 0) Thread.yield()
                    val encRatio = ((totalCompressed - remaining).toFloat() / totalCompressed.toFloat()).coerceIn(0f, 1f)
                    emitter.emit(0.55f + 0.42f * encRatio, "جارٍ التشفير...")
                }
            }
            bufferedOut.flush()
            emitter.emit(1.0f, "تم إتمام التصدير.")
        } catch (t: Throwable) {
            if (t is DatabasePackageException) throw t
            throw DatabasePackageException("فشل تشفير حزمة قاعدة البيانات: ${t.localizedMessage ?: t.message}", cause = t)
        } finally {
            Arrays.fill(derivedKey ?: ByteArray(0), 0)
            derivedKey?.let { Arrays.fill(it, 0) }
            password?.let { Arrays.fill(it, '\u0000') }
            compressedTemp.delete()
        }
    }

    fun decryptPackageToFile(
        inputStream: InputStream,
        targetPlainFile: File,
        tempWorkingDir: File,
        password: CharArray? = null,
        onProgress: ((Float, String) -> Unit)? = null
    ): PackageHeaderInfo {
        tempWorkingDir.mkdirs()
        targetPlainFile.parentFile?.mkdirs()
        val compressedTemp = File.createTempFile("pkg_dec_", ".gz", tempWorkingDir)
        var derivedKey: ByteArray? = null
        val emitter = ThrottledProgressEmitter(onProgress)
        try {
            val bufferedIn = BufferedInputStream(inputStream, STREAM_BUFFER_BYTES)
            val header = inspectHeader(bufferedIn)
            if (header.requiresPassword && (password == null || password.isEmpty())) {
                throw DatabasePackageException(
                    "هذا الملف محمي بكلمة سر؛ يرجى إدخال كلمة السر للمتابعة.",
                    isWrongPassword = true
                )
            }

            emitter.emit(0.10f, "جارٍ التحقق من مفتاح فك التشفير...")
            derivedKey = derivePackageKey(header.mode, header.salt, header.kdfIterations, password)
            val keySpec = SecretKeySpec(derivedKey, "AES")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val maxCipherChunkBytes = header.chunkSize + 1024

            var chunkIndex = 0
            var sawFinalChunk = false
            var totalDecryptedCompressed = 0L

            FileOutputStream(compressedTemp).use { fos ->
                while (!sawFinalChunk) {
                    val finalFlag = bufferedIn.read()
                    if (finalFlag == -1) {
                        throw DatabasePackageException("ملف النسخة الاحتياطية غير مكتمل أو مقطوع.")
                    }
                    if (finalFlag != 0 && finalFlag != 1) {
                        throw DatabasePackageException("بنية ملف النسخة الاحتياطية تالفة (علامة الدفعة غير صالحة).")
                    }
                    val isFinal = (finalFlag == 1)

                    val cipherLen = readIntBigEndianStrict(bufferedIn)
                    if (cipherLen <= GCM_TAG_BYTES || cipherLen > maxCipherChunkBytes) {
                        throw DatabasePackageException("بنية ملف النسخة الاحتياطية تالفة (حجم الدفعة غير صالح).")
                    }
                    val cipherBytes = ByteArray(cipherLen)
                    readFullyStrict(bufferedIn, cipherBytes, cipherLen)

                    val chunkNonce = deriveChunkNonce(header.baseNonce, chunkIndex)
                    val aad = buildChunkAad(header.rawHeaderBytes, chunkIndex, isFinal)

                    val plainBytes = try {
                        cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, chunkNonce))
                        cipher.updateAAD(aad)
                        cipher.doFinal(cipherBytes)
                    } catch (e: AEADBadTagException) {
                        val msg = if (header.requiresPassword) {
                            "كلمة السر غير صحيحة أو أن الملف تالف."
                        } else {
                            "تعذّر التحقق من سلامة الملف المشفّر؛ قد يكون تالفاً أو معدّلاً."
                        }
                        throw DatabasePackageException(msg, isWrongPassword = header.requiresPassword, cause = e)
                    } catch (e: GeneralSecurityException) {
                        throw DatabasePackageException(
                            "فشل التحقق التشفيري من سلامة النسخة الاحتياطية.",
                            isWrongPassword = header.requiresPassword,
                            cause = e
                        )
                    }

                    fos.write(plainBytes)
                    totalDecryptedCompressed += plainBytes.size
                    chunkIndex++
                    if ((chunkIndex and 0x0F) == 0) Thread.yield()
                    if (isFinal) {
                        sawFinalChunk = true
                    }

                    if (header.plainSourceBytes > 0L) {
                        val estimatedCompressed = maxOf(1L, header.plainSourceBytes / 2L)
                        val approxRatio = (totalDecryptedCompressed.toFloat() / estimatedCompressed.toFloat()).coerceIn(0f, 1f)
                        emitter.emit(0.15f + 0.55f * approxRatio, "جارٍ فك التشفير والتحقق من السلامة...")
                    }
                }
                fos.flush()
            }

            if (chunkIndex == 0 || !sawFinalChunk) {
                throw DatabasePackageException("ملف النسخة الاحتياطية فارغ أو مقطوع.")
            }
            if (bufferedIn.read() != -1) {
                throw DatabasePackageException("ملف النسخة الاحتياطية يحتوي على بيانات زائدة غير موثقة.")
            }

            emitter.emit(0.75f, "جارٍ فك ضغط البيانات...")
            decompressFile(compressedTemp, targetPlainFile, header.plainSourceBytes) { ratio ->
                emitter.emit(0.75f + 0.23f * ratio, "جارٍ فك ضغط البيانات...")
            }
            emitter.emit(0.99f, "تم فك التشفير.")
            return header
        } catch (t: Throwable) {
            targetPlainFile.delete()
            if (t is DatabasePackageException) throw t
            throw DatabasePackageException("فشل فك تشفير النسخة الاحتياطية: ${t.localizedMessage ?: t.message}", cause = t)
        } finally {
            derivedKey?.let { Arrays.fill(it, 0) }
            password?.let { Arrays.fill(it, '\u0000') }
            compressedTemp.delete()
        }
    }

    internal fun deriveChunkNonce(baseNonce: ByteArray, chunkIndex: Int): ByteArray {
        require(baseNonce.size == NONCE_SIZE_BYTES) { "Invalid nonce size" }
        require(chunkIndex >= 0) { "Negative chunk index" }
        val nonce = baseNonce.copyOf()
        nonce[8] = (nonce[8].toInt() xor ((chunkIndex ushr 24) and 0xFF)).toByte()
        nonce[9] = (nonce[9].toInt() xor ((chunkIndex ushr 16) and 0xFF)).toByte()
        nonce[10] = (nonce[10].toInt() xor ((chunkIndex ushr 8) and 0xFF)).toByte()
        nonce[11] = (nonce[11].toInt() xor (chunkIndex and 0xFF)).toByte()
        return nonce
    }

    internal fun buildChunkAad(
        rawHeaderBytes: ByteArray,
        chunkIndex: Int,
        isFinal: Boolean
    ): ByteArray {
        val buf = ByteBuffer.allocate(rawHeaderBytes.size + 5).order(ByteOrder.BIG_ENDIAN)
        buf.put(rawHeaderBytes)
        buf.putInt(chunkIndex)
        buf.put(if (isFinal) 1 else 0)
        return buf.array()
    }

    private fun buildHeaderBytes(
        mode: DatabasePackageMode,
        kdfIterations: Int,
        salt: ByteArray,
        baseNonce: ByteArray,
        chunkSize: Int,
        plainSourceBytes: Long
    ): ByteArray {
        require(salt.size == SALT_SIZE_BYTES)
        require(baseNonce.size == NONCE_SIZE_BYTES)
        val buf = ByteBuffer.allocate(HEADER_SIZE_BYTES).order(ByteOrder.BIG_ENDIAN)
        buf.put(MAGIC_BYTES)
        buf.put(FORMAT_VERSION)
        buf.put(mode.code)
        buf.putShort(0)
        buf.putInt(kdfIterations)
        buf.put(salt)
        buf.put(baseNonce)
        buf.putInt(chunkSize)
        buf.putLong(plainSourceBytes)
        return buf.array()
    }

    private fun readHeaderBytesStrict(input: InputStream): ByteArray {
        val bytes = ByteArray(HEADER_SIZE_BYTES)
        var offset = 0
        while (offset < HEADER_SIZE_BYTES) {
            val read = input.read(bytes, offset, HEADER_SIZE_BYTES - offset)
            if (read <= 0) break
            offset += read
        }
        if (offset < HEADER_SIZE_BYTES) {
            throw DatabasePackageException("الملف صغير جداً ولا يمثل نسخة قاعدة بيانات صالحة من ${EditionConfig.appName}.")
        }
        return bytes
    }

    private fun parseHeaderBytes(rawHeader: ByteArray): PackageHeaderInfo {
        if (rawHeader.size != HEADER_SIZE_BYTES) {
            throw DatabasePackageException("طول ترويسة الملف غير صالح.")
        }
        val magic = rawHeader.copyOfRange(0, MAGIC_BYTES.size)
        if (!magic.contentEquals(MAGIC_BYTES)) {
            throw DatabasePackageException("صيغة الملف غير مدعومة؛ يجب اختيار ملف .ffsdb أو .ffslock خاص بالتطبيق.")
        }
        val buf = ByteBuffer.wrap(rawHeader, MAGIC_BYTES.size, HEADER_SIZE_BYTES - MAGIC_BYTES.size)
            .order(ByteOrder.BIG_ENDIAN)
        val version = buf.get()
        if (version != FORMAT_VERSION) {
            throw DatabasePackageException("إصدار حزمة قاعدة البيانات ($version) غير مدعوم في هذا التطبيق.")
        }
        val modeByte = buf.get()
        val mode = DatabasePackageMode.fromCode(modeByte)
            ?: throw DatabasePackageException("نوع حماية النسخة الاحتياطية غير معروف.")
        buf.short // reserved flags
        val kdfIterations = buf.int
        if (mode == DatabasePackageMode.PASSWORD_PROTECTED &&
            (kdfIterations < MIN_PBKDF2_ITERATIONS || kdfIterations > MAX_PBKDF2_ITERATIONS)
        ) {
            throw DatabasePackageException("معاملات اشتقاق كلمة السر غير صالحة.")
        }
        val salt = ByteArray(SALT_SIZE_BYTES).also { buf.get(it) }
        val baseNonce = ByteArray(NONCE_SIZE_BYTES).also { buf.get(it) }
        val chunkSize = buf.int
        if (chunkSize <= 0 || chunkSize > MAX_CHUNK_SIZE_BYTES) {
            throw DatabasePackageException("حجم الدفعة داخل ترويسة الملف غير صالح.")
        }
        val plainSourceBytes = buf.long.coerceAtLeast(0L)
        return PackageHeaderInfo(
            formatVersion = version,
            mode = mode,
            kdfIterations = kdfIterations,
            salt = salt,
            baseNonce = baseNonce,
            chunkSize = chunkSize,
            plainSourceBytes = plainSourceBytes,
            rawHeaderBytes = rawHeader.copyOf()
        )
    }

    private fun derivePackageKey(
        mode: DatabasePackageMode,
        salt: ByteArray,
        iterations: Int,
        password: CharArray?
    ): ByteArray {
        return when (mode) {
            DatabasePackageMode.APP_ENCRYPTED -> deriveAppBackupKey(salt)
            DatabasePackageMode.PASSWORD_PROTECTED -> {
                val chars = password ?: throw DatabasePackageException(
                    "كلمة السر مطلوبة لفك تشفير الملف.",
                    isWrongPassword = true
                )
                val spec = PBEKeySpec(chars, salt, iterations, 256)
                try {
                    SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
                } finally {
                    spec.clearPassword()
                }
            }
        }
    }

    /**
     * Domain-separated key derivation shared strictly between :app and :desktop for .ffsdb backups.
     */
    private fun deriveAppBackupKey(salt: ByteArray): ByteArray {
        val domainA = byteArrayOf(0x53, 0x61, 0x66, 0x65, 0x53, 0x65, 0x61, 0x72, 0x63, 0x68)
        val domainB = byteArrayOf(0x2D, 0x50, 0x6F, 0x72, 0x74, 0x61, 0x62, 0x6C, 0x65, 0x2D, 0x44, 0x42, 0x2D, 0x56, 0x31)
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(domainA)
        digest.update(domainB)
        digest.update(salt)
        val round1 = digest.digest()
        return try {
            val digest2 = MessageDigest.getInstance("SHA-256")
            digest2.update(round1)
            digest2.update(salt)
            digest2.digest()
        } finally {
            Arrays.fill(round1, 0)
        }
    }

    private fun compressFile(
        source: File,
        compressedTarget: File,
        totalBytes: Long,
        onFraction: (Float) -> Unit
    ) {
        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        var processed = 0L
        FileInputStream(source).use { fis ->
            GZIPOutputStream(BufferedOutputStream(FileOutputStream(compressedTarget), STREAM_BUFFER_BYTES), STREAM_BUFFER_BYTES).use { gzos ->
                while (true) {
                    val read = fis.read(buffer)
                    if (read <= 0) break
                    gzos.write(buffer, 0, read)
                    processed += read
                    if (totalBytes > 0L) {
                        onFraction((processed.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                    }
                }
                gzos.finish()
            }
        }
    }

    private fun decompressFile(
        compressedSource: File,
        plainTarget: File,
        expectedPlainBytes: Long,
        onFraction: (Float) -> Unit
    ) {
        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        var written = 0L
        GZIPInputStream(BufferedInputStream(FileInputStream(compressedSource), STREAM_BUFFER_BYTES), STREAM_BUFFER_BYTES).use { gzis ->
            BufferedOutputStream(FileOutputStream(plainTarget), STREAM_BUFFER_BYTES).use { bos ->
                while (true) {
                    val read = gzis.read(buffer)
                    if (read <= 0) break
                    bos.write(buffer, 0, read)
                    written += read
                    if (expectedPlainBytes > 0L) {
                        onFraction((written.toFloat() / expectedPlainBytes.toFloat()).coerceIn(0f, 1f))
                    }
                }
                bos.flush()
            }
        }
        if (plainTarget.length() <= 0L) {
            throw DatabasePackageException("البيانات المستخرجة من النسخة الاحتياطية فارغة.")
        }
    }

    private fun readFullyStrict(input: InputStream, dest: ByteArray, length: Int) {
        var offset = 0
        while (offset < length) {
            val read = input.read(dest, offset, length - offset)
            if (read <= 0) {
                throw EOFException("Unexpected end of stream")
            }
            offset += read
        }
    }

    private fun readIntBigEndianStrict(input: InputStream): Int {
        val buf = ByteArray(4)
        readFullyStrict(input, buf, 4)
        return ByteBuffer.wrap(buf).order(ByteOrder.BIG_ENDIAN).int
    }

    private fun writeIntBigEndian(out: OutputStream, value: Int) {
        val buf = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(value).array()
        out.write(buf)
    }
}
