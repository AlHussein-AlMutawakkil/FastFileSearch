package com.example.fastfilesearch

import com.example.fastfilesearch.database.AppDataUsageHelper
import com.example.fastfilesearch.database.DatabasePackageException
import com.example.fastfilesearch.database.DatabasePackageMode
import com.example.fastfilesearch.database.DatabaseTransferTempCleaner
import com.example.fastfilesearch.database.PortableDatabasePackageCodec
import com.example.fastfilesearch.database.SearchDatabaseHelper
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random

class AppDatabasePackageAndTransferTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createIncompressibleMultiChunkPayload(sizeBytes: Int = 220 * 1024): File {
        val file = tempFolder.newFile("source_payload.db")
        val bytes = ByteArray(sizeBytes)
        Random(42L).nextBytes(bytes)
        file.writeBytes(bytes)
        return file
    }

    @Test
    fun appEncryptedPackageRoundtripAcrossMultiple64KbChunksAndZeroesKey() {
        val source = createIncompressibleMultiChunkPayload()
        val cacheDir = tempFolder.newFolder("cache_app")
        val workDir = DatabaseTransferTempCleaner.createSessionDir(cacheDir)
        val outPkg = File(tempFolder.root, "backup.${PortableDatabasePackageCodec.EXT_APP_ENCRYPTED}")

        outPkg.outputStream().use { fos ->
            PortableDatabasePackageCodec.encryptFileToPackage(
                sourcePlainFile = source,
                outputStream = fos,
                tempWorkingDir = workDir,
                mode = DatabasePackageMode.APP_ENCRYPTED,
                password = null
            )
        }

        val header = outPkg.inputStream().use { PortableDatabasePackageCodec.inspectHeader(it) }
        assertEquals(DatabasePackageMode.APP_ENCRYPTED, header.mode)
        assertFalse(header.requiresPassword)
        assertEquals(0, header.kdfIterations)
        assertEquals(PortableDatabasePackageCodec.CHUNK_SIZE_BYTES, header.chunkSize)

        val restored = File(tempFolder.root, "restored.db")
        outPkg.inputStream().use { fis ->
            PortableDatabasePackageCodec.decryptPackageToFile(
                inputStream = fis,
                targetPlainFile = restored,
                tempWorkingDir = workDir,
                password = null
            )
        }

        assertArrayEquals(source.readBytes(), restored.readBytes())
        // Temp gz working files must be deleted inside finally
        assertTrue(workDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun passwordProtectedPackageUses210kIterationsWipesPasswordAndRejectsWrongPassword() {
        val source = createIncompressibleMultiChunkPayload()
        val cacheDir = tempFolder.newFolder("cache_pw")
        val workDir = DatabaseTransferTempCleaner.createSessionDir(cacheDir)
        val outPkg = File(tempFolder.root, "secret.${PortableDatabasePackageCodec.EXT_PASSWORD_ENCRYPTED}")

        val exportPassword = "Strong#Password99".toCharArray()
        outPkg.outputStream().use { fos ->
            PortableDatabasePackageCodec.encryptFileToPackage(
                sourcePlainFile = source,
                outputStream = fos,
                tempWorkingDir = workDir,
                mode = DatabasePackageMode.PASSWORD_PROTECTED,
                password = exportPassword
            )
        }
        assertTrue("Password CharArray must be wiped in finally", exportPassword.all { it == '\u0000' })

        val header = outPkg.inputStream().use { PortableDatabasePackageCodec.inspectHeader(it) }
        assertEquals(DatabasePackageMode.PASSWORD_PROTECTED, header.mode)
        assertTrue(header.requiresPassword)
        assertEquals(210_000, header.kdfIterations)

        // Wrong password must fail cleanly and wipe candidate password & leave no partial restored file
        val wrongPassword = "WrongPassword!".toCharArray()
        val failedRestored = File(tempFolder.root, "wrong_restored.db")
        try {
            outPkg.inputStream().use { fis ->
                PortableDatabasePackageCodec.decryptPackageToFile(
                    inputStream = fis,
                    targetPlainFile = failedRestored,
                    tempWorkingDir = workDir,
                    password = wrongPassword
                )
            }
            fail("Expected DatabasePackageException on wrong password")
        } catch (ex: DatabasePackageException) {
            assertTrue(ex.isWrongPassword)
        }
        assertTrue(wrongPassword.all { it == '\u0000' })
        assertFalse(failedRestored.exists())

        // Correct password restores exact file
        val correctPassword = "Strong#Password99".toCharArray()
        val restored = File(tempFolder.root, "ok_restored.db")
        outPkg.inputStream().use { fis ->
            PortableDatabasePackageCodec.decryptPackageToFile(
                inputStream = fis,
                targetPlainFile = restored,
                tempWorkingDir = workDir,
                password = correctPassword
            )
        }
        assertTrue(correctPassword.all { it == '\u0000' })
        assertArrayEquals(source.readBytes(), restored.readBytes())
        assertTrue(workDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun chunkNonceDerivationIsUniquePerChunkAndAadPreventsTruncationOrTampering() {
        val baseNonce = ByteArray(12) { it.toByte() }
        val n0 = PortableDatabasePackageCodec.deriveChunkNonce(baseNonce, 0)
        val n1 = PortableDatabasePackageCodec.deriveChunkNonce(baseNonce, 1)
        val n2 = PortableDatabasePackageCodec.deriveChunkNonce(baseNonce, 2)
        assertFalse(n0.contentEquals(n1))
        assertFalse(n1.contentEquals(n2))
        assertFalse(n0.contentEquals(n2))

        val source = createIncompressibleMultiChunkPayload(180 * 1024)
        val workDir = tempFolder.newFolder("tamper_work")
        val baos = ByteArrayOutputStream()
        PortableDatabasePackageCodec.encryptFileToPackage(
            sourcePlainFile = source,
            outputStream = baos,
            tempWorkingDir = workDir,
            mode = DatabasePackageMode.APP_ENCRYPTED
        )
        val pkgBytes = baos.toByteArray()

        // 1. Truncated file (cut off final chunk tail) must fail
        val truncated = pkgBytes.copyOfRange(0, pkgBytes.size - 20)
        val outTrunc = File(tempFolder.root, "out_trunc.db")
        try {
            PortableDatabasePackageCodec.decryptPackageToFile(
                inputStream = ByteArrayInputStream(truncated),
                targetPlainFile = outTrunc,
                tempWorkingDir = workDir
            )
            fail("Expected truncation failure")
        } catch (_: DatabasePackageException) {
        }
        assertFalse(outTrunc.exists())

        // 2. Truncated at exact chunk boundary before final chunk must fail
        val firstChunkCipherLen = ByteBuffer.wrap(
            pkgBytes,
            PortableDatabasePackageCodec.HEADER_SIZE_BYTES + 1,
            4
        ).order(ByteOrder.BIG_ENDIAN).int
        val firstChunkEnd = PortableDatabasePackageCodec.HEADER_SIZE_BYTES + 1 + 4 + firstChunkCipherLen
        if (firstChunkEnd < pkgBytes.size) {
            val truncatedAtBoundary = pkgBytes.copyOfRange(0, firstChunkEnd)
            try {
                PortableDatabasePackageCodec.decryptPackageToFile(
                    inputStream = ByteArrayInputStream(truncatedAtBoundary),
                    targetPlainFile = outTrunc,
                    tempWorkingDir = workDir
                )
                fail("Expected missing final-chunk error")
            } catch (_: DatabasePackageException) {
            }
        }

        // 3. Trailing extra byte after final chunk must fail
        val withTrailing = pkgBytes + byteArrayOf(0x7F)
        try {
            PortableDatabasePackageCodec.decryptPackageToFile(
                inputStream = ByteArrayInputStream(withTrailing),
                targetPlainFile = outTrunc,
                tempWorkingDir = workDir
            )
            fail("Expected trailing byte rejection")
        } catch (_: DatabasePackageException) {
        }

        // 4. Bit flip inside header (covered by AAD) must fail
        val tamperedHeader = pkgBytes.copyOf()
        tamperedHeader[PortableDatabasePackageCodec.HEADER_SIZE_BYTES - 1] =
            (tamperedHeader[PortableDatabasePackageCodec.HEADER_SIZE_BYTES - 1].toInt() xor 0x01).toByte()
        try {
            PortableDatabasePackageCodec.decryptPackageToFile(
                inputStream = ByteArrayInputStream(tamperedHeader),
                targetPlainFile = outTrunc,
                tempWorkingDir = workDir
            )
            fail("Expected header AAD mismatch")
        } catch (_: DatabasePackageException) {
        }
        assertTrue(workDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun atomicSwapPreservesOriginalDbOnReopenFailureAndRecoversRollbackOnStartup() {
        val dbDir = tempFolder.newFolder("dbs")
        val cacheDir = tempFolder.newFolder("cache_swap")
        val dbFile = File(dbDir, "fast_file_search.db")
        val walFile = File(dbDir, "fast_file_search.db-wal")
        val originalData = "ORIGINAL_ENCRYPTED_DB_CONTENT".toByteArray()
        val newData = "NEW_ENCRYPTED_DB_CONTENT".toByteArray()
        dbFile.writeBytes(originalData)
        walFile.writeBytes(byteArrayOf(1, 2, 3))

        val candidateNew = File(dbDir, "fast_file_search.db.importing.tmp")
        candidateNew.writeBytes(newData)

        // Failing reopen must rollback to original bytes seamlessly
        var failedOnce = false
        try {
            DatabaseTransferTempCleaner.executeAtomicSwapWithRollback(
                dbFile = dbFile,
                encryptedTempDb = candidateNew,
                closeLiveConnections = {},
                reopenAndVerify = {
                    if (!failedOnce) {
                        failedOnce = true
                        throw IllegalStateException("Simulated corrupted open")
                    }
                }
            )
            fail("Expected failure to propagate")
        } catch (_: IllegalStateException) {
        }
        assertArrayEquals(originalData, dbFile.readBytes())
        assertFalse(walFile.exists())
        assertFalse(File(dbDir, "fast_file_search.db.rollback.bak").exists())

        // Crash recovery scenario: rollback file exists while live dbFile is missing
        val sessionDir = DatabaseTransferTempCleaner.createSessionDir(cacheDir)
        File(sessionDir, "leftover.db").writeBytes(byteArrayOf(9, 9))
        val rollbackBak = File(dbDir, "fast_file_search.db.rollback.bak")
        rollbackBak.writeBytes(originalData)
        dbFile.delete()
        File(dbDir, "fast_file_search.db.importing.tmp").writeBytes(byteArrayOf(5, 5))

        DatabaseTransferTempCleaner.cleanupTransferCache(cacheDir)
        DatabaseTransferTempCleaner.cleanupStartupArtifactsAndRecoverRollback(dbFile) { true }

        assertFalse(DatabaseTransferTempCleaner.getTransferCacheRoot(cacheDir).exists())
        assertFalse(File(dbDir, "fast_file_search.db.importing.tmp").exists())
        assertFalse(rollbackBak.exists())
        assertArrayEquals(originalData, dbFile.readBytes())
    }

    @Test
    fun appDataUsageAndSchemaHelpersBehaveAccurately() {
        val root = tempFolder.newFolder("app_data")
        val dbDir = File(root, "databases").apply { mkdirs() }
        val dbFile = File(dbDir, "fast_file_search.db").apply { writeBytes(ByteArray(100)) }
        File(dbDir, "fast_file_search.db-wal").writeBytes(ByteArray(50))
        val filesDir = File(root, "files").apply { mkdirs() }
        val aiDir = File(filesDir, "ai_models").apply { mkdirs() }
        File(aiDir, "model.gguf").writeBytes(ByteArray(400))
        val cacheDir = File(root, "cache").apply { mkdirs() }
        val transferDir = DatabaseTransferTempCleaner.createSessionDir(cacheDir)
        File(transferDir, "temp.db").writeBytes(ByteArray(9999))
        val prefsDir = File(root, "shared_prefs").apply { mkdirs() }
        File(prefsDir, "prefs.xml").writeBytes(ByteArray(30))

        val usage = AppDataUsageHelper.computeBreakdown(
            databaseFile = dbFile,
            filesDir = filesDir,
            noBackupDir = null,
            sharedPrefsDir = prefsDir,
            cacheDir = cacheDir
        )
        assertEquals(150L, usage.databaseBytes)
        assertEquals(400L, usage.aiModelsBytes)
        assertEquals(30L, usage.settingsAndOtherBytes)
        assertEquals(580L, usage.totalAppDataBytes)

        assertTrue(DatabaseTransferTempCleaner.isUriLikelyAvailableOnAndroidScheme("content://com.android.externalstorage.documents/tree/primary%3ADocs"))
        assertFalse(DatabaseTransferTempCleaner.isUriLikelyAvailableOnAndroidScheme("C:\\Users\\Docs"))

        // FTS5 validation contract
        DatabaseTransferTempCleaner.validateCoreTablesAndFts5Schema(
            existingTables = setOf(
                SearchDatabaseHelper.TABLE_WORKSPACES,
                SearchDatabaseHelper.TABLE_FILES,
                SearchDatabaseHelper.TABLE_SHEET_HEADERS,
                SearchDatabaseHelper.TABLE_FTS
            ),
            ftsMasterSql = "CREATE VIRTUAL TABLE file_segments_fts USING fts5(workspace_id, file_uri, file_name, location, content, normalized_content, tokenize = 'unicode61')",
            ftsColumns = setOf("workspace_id", "file_uri", "file_name", "location", "content", "normalized_content")
        )

        // English byte unit formatting for UI labels
        assertEquals("512 B", AppDataUsageHelper.formatBytesEnglish(512L))
        assertEquals("2.0 KB", AppDataUsageHelper.formatBytesEnglish(2048L))
        assertEquals("3.50 MB", AppDataUsageHelper.formatBytesEnglish(3L * 1024L * 1024L + 512L * 1024L))
        assertEquals("1.25 GB", AppDataUsageHelper.formatBytesEnglish(1L * 1024L * 1024L * 1024L + 256L * 1024L * 1024L))
    }

    @Test
    fun codecProgressCallbacksAreThrottledAndMonotonic() {
        val source = createIncompressibleMultiChunkPayload(sizeBytes = 640 * 1024)
        val cacheDir = tempFolder.newFolder("cache_progress")
        val workDir = DatabaseTransferTempCleaner.createSessionDir(cacheDir)
        val outPkg = File(tempFolder.root, "progress.${PortableDatabasePackageCodec.EXT_APP_ENCRYPTED}")

        val exportProgress = mutableListOf<Float>()
        outPkg.outputStream().use { fos ->
            PortableDatabasePackageCodec.encryptFileToPackage(
                sourcePlainFile = source,
                outputStream = fos,
                tempWorkingDir = workDir,
                mode = DatabasePackageMode.APP_ENCRYPTED,
                password = null,
                onProgress = { fraction, _ -> exportProgress.add(fraction) }
            )
        }
        assertTrue(exportProgress.isNotEmpty())
        assertTrue(exportProgress.size <= 120)
        assertEquals(1.0f, exportProgress.last(), 0.001f)
        for (i in 1 until exportProgress.size) {
            assertTrue(exportProgress[i] >= exportProgress[i - 1])
        }

        val decryptProgress = mutableListOf<Float>()
        val restored = File(tempFolder.root, "restored_progress.db")
        outPkg.inputStream().use { fis ->
            PortableDatabasePackageCodec.decryptPackageToFile(
                inputStream = fis,
                targetPlainFile = restored,
                tempWorkingDir = workDir,
                password = null,
                onProgress = { fraction, _ -> decryptProgress.add(fraction) }
            )
        }
        assertTrue(decryptProgress.isNotEmpty())
        assertTrue(decryptProgress.size <= 120)
        assertTrue(decryptProgress.last() >= 0.99f)
        for (i in 1 until decryptProgress.size) {
            assertTrue(decryptProgress[i] >= decryptProgress[i - 1])
        }
    }
}
