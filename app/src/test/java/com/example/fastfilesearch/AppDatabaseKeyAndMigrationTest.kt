package com.example.fastfilesearch

import com.example.fastfilesearch.database.AppDatabaseEncryptionException
import com.example.fastfilesearch.database.AppDatabaseKeyManager
import com.example.fastfilesearch.database.AppDekWrapperCipher
import com.example.fastfilesearch.database.DatabaseMigrationFileSupport
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class AppDatabaseKeyAndMigrationTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    private class SoftwareAesGcmTestCipher : AppDekWrapperCipher {
        private val masterKey = ByteArray(32).also { SecureRandom().nextBytes(it) }
        override val wrappingMode: String = "TEST_AES_GCM"

        override fun encrypt(plainDek: ByteArray): Pair<ByteArray, ByteArray> {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(masterKey, "AES"))
            return cipher.iv to cipher.doFinal(plainDek)
        }

        override fun decrypt(iv: ByteArray, cipherText: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(masterKey, "AES"), GCMParameterSpec(128, iv))
            return cipher.doFinal(cipherText)
        }
    }

    @Test
    fun testDekGenerationEnvelopePersistenceAndPasscodeSeparation() {
        val cipher = SoftwareAesGcmTestCipher()
        val envFile = File(tempFolder.newFolder("keys"), "index_key.envelope")

        val mgr1 = AppDatabaseKeyManager(envFile, cipher)
        assertFalse(mgr1.hasStoredKey())

        val dek1 = mgr1.getOrCreateDatabaseKey()
        assertEquals(32, dek1.size)
        assertTrue(mgr1.hasStoredKey())
        assertTrue(envFile.exists())

        // Raw DEK must never be saved plaintext inside envelope
        val rawText = envFile.readText(StandardCharsets.UTF_8)
        assertFalse(rawText.contains(Base64.getEncoder().encodeToString(dek1)))

        // Unwrapping retrieves exact DEK
        val mgr2 = AppDatabaseKeyManager(envFile, cipher)
        assertArrayEquals(dek1, mgr2.getOrCreateDatabaseKey())

        // Separate second envelope produces a distinct CSPRNG 256-bit DEK
        val otherEnv = File(tempFolder.newFolder("keys2"), "index_key.envelope")
        val otherDek = AppDatabaseKeyManager(otherEnv, cipher).getOrCreateDatabaseKey()
        assertFalse(dek1.contentEquals(otherDek))

        // App Lock binding wraps/unwraps existing DEK cleanly without altering DB key
        val passcode = "135790".toCharArray()
        assertFalse(mgr2.hasPasscodeWrapper())
        mgr2.bindPasscodeWrapper(passcode)
        assertTrue(mgr2.hasPasscodeWrapper())
        assertArrayEquals(dek1, mgr2.unwrapDekWithPasscode(passcode))

        assertThrows(AppDatabaseEncryptionException::class.java) {
            mgr2.unwrapDekWithPasscode("000000".toCharArray())
        }

        mgr2.clearPasscodeWrapper()
        assertFalse(mgr2.hasPasscodeWrapper())
        assertArrayEquals(dek1, mgr2.getOrCreateDatabaseKey())

        // Raw SQLCipher hex literal formatting check
        val rawHex = AppDatabaseKeyManager.formatSqlCipherRawHexLiteral(dek1)
        assertTrue(rawHex.startsWith("x'") && rawHex.endsWith("'"))
        assertEquals(67, rawHex.length)
        assertEquals(67, AppDatabaseKeyManager.formatSqlCipherRawHexKeyBytes(dek1).size)
    }

    @Test
    fun testCorruptEnvelopeThrowsInsteadOfOverwritingKey() {
        val cipher = SoftwareAesGcmTestCipher()
        val envFile = File(tempFolder.newFolder("corrupt_env"), "index_key.envelope")
        envFile.writeText("wrapped_dek=corrupt_data\n", StandardCharsets.UTF_8)

        assertThrows(AppDatabaseEncryptionException::class.java) {
            AppDatabaseKeyManager(envFile, cipher).getOrCreateDatabaseKey()
        }
    }

    @Test
    fun testPlaintextHeaderDetectionAndAtomicMigrationGuards() {
        val dir = tempFolder.newFolder("header_and_swap")
        val dbFile = File(dir, "fast_file_search.db")
        val walFile = File(dir, "fast_file_search.db-wal")
        val shmFile = File(dir, "fast_file_search.db-shm")

        // Plaintext header check
        val plaintextBytes = "SQLite format 3\u0000EXTRA_PLAINTEXT_PAYLOAD".toByteArray(StandardCharsets.US_ASCII)
        dbFile.writeBytes(plaintextBytes)
        walFile.writeBytes(byteArrayOf(1, 2, 3, 4))
        shmFile.writeBytes(byteArrayOf(5, 6, 7, 8))
        assertTrue(DatabaseMigrationFileSupport.isPlaintextSqliteDatabase(dbFile))

        // Failure case 1: simulated error before swap leaves original DB untouched
        val originalHash = sha256(dbFile)
        assertThrows(AppDatabaseEncryptionException::class.java) {
            DatabaseMigrationFileSupport.runAtomicReplacementMigration(
                dbFile = dbFile,
                beforeReplaceHook = { throw IllegalStateException("simulated failure") },
                produceEncryptedTemp = { tmp -> tmp.writeBytes(ByteArray(4096) { 0x42 }) }
            )
        }
        assertArrayEquals(originalHash, sha256(dbFile))
        assertTrue(walFile.exists())
        assertFalse(File(dir, "fast_file_search.db.encrypting.tmp").exists())

        // Failure case 2: refuse swap if temp file still has plaintext SQLite header
        assertThrows(AppDatabaseEncryptionException::class.java) {
            DatabaseMigrationFileSupport.runAtomicReplacementMigration(
                dbFile = dbFile,
                produceEncryptedTemp = { tmp -> tmp.writeBytes("SQLite format 3\u0000not_encrypted".toByteArray(StandardCharsets.US_ASCII)) }
            )
        }
        assertArrayEquals(originalHash, sha256(dbFile))

        // Happy path: encrypted payload swaps atomically and removes plaintext -wal/-shm
        val encryptedPayload = ByteArray(4096) { (it * 3 + 7).toByte() }
        DatabaseMigrationFileSupport.runAtomicReplacementMigration(
            dbFile = dbFile,
            produceEncryptedTemp = { tmp -> tmp.writeBytes(encryptedPayload) }
        )
        assertFalse(DatabaseMigrationFileSupport.isPlaintextSqliteDatabase(dbFile))
        assertArrayEquals(encryptedPayload, dbFile.readBytes())
        assertFalse(walFile.exists())
        assertFalse(shmFile.exists())
        assertFalse(File(dir, "fast_file_search.db.encrypting.tmp").exists())
    }

    private fun sha256(file: File): ByteArray {
        return MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file.toPath()))
    }
}
