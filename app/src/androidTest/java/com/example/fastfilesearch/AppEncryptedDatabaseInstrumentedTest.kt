package com.example.fastfilesearch

import android.content.Context
import android.database.sqlite.SQLiteDatabase as FrameworkSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.fastfilesearch.database.AppDatabaseEncryptionException
import com.example.fastfilesearch.database.AppDatabaseKeyManager
import com.example.fastfilesearch.database.AppDatabaseMigration
import com.example.fastfilesearch.database.DatabaseMigrationFileSupport
import com.example.fastfilesearch.database.SearchDatabaseHelper
import com.example.fastfilesearch.model.FileSegment
import com.example.fastfilesearch.model.IndexedFileRecord
import com.example.fastfilesearch.model.SearchFilter
import com.example.fastfilesearch.model.SearchMethod
import com.example.fastfilesearch.model.Workspace
import com.example.fastfilesearch.util.ArabicNormalizer
import net.zetetic.database.sqlcipher.SQLiteDatabase as CipherSQLiteDatabase
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest

@RunWith(AndroidJUnit4::class)
class AppEncryptedDatabaseInstrumentedTest {

    private lateinit var context: Context
    private val dbName = "test_encrypted_index_${System.currentTimeMillis()}.db"
    private lateinit var envFile: File
    private lateinit var dbFile: File

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        dbFile = context.getDatabasePath(dbName)
        envFile = File(context.noBackupFilesDir ?: context.filesDir, "test_enc_env_${System.currentTimeMillis()}.envelope")
        cleanupDb()
    }

    @After
    fun tearDown() {
        cleanupDb()
    }

    private fun cleanupDb() {
        DatabaseMigrationFileSupport.deleteSqliteSidecars(dbFile, deleteBaseFile = true)
        envFile.delete()
        File(envFile.parentFile, "${envFile.name}.tmp").delete()
    }

    @Test
    fun testNewEncryptedDatabaseHeaderFailsWithoutKeyAndSupportsArabicFts5() {
        val keyManager = AppDatabaseKeyManager(envFile)
        val helper = SearchDatabaseHelper(context, dbName, keyManager)
        assertNull(helper.getInitializationError())
        assertTrue(helper.isReady())

        val ws = Workspace("ws_ar", "ملفات المؤسسة", "content://ws_ar", 1000L)
        assertTrue(helper.insertWorkspace(ws))

        val arabicText = "مذكرة اعتماد الميزانية التشغيلية للتحول الرقمي - أَحْمَد السَّعْد"
        helper.saveFileAndSegments(
            record = IndexedFileRecord(
                uri = "content://ws_ar/memo.docx",
                workspaceId = "ws_ar",
                fileName = "memo.docx",
                mimeType = "application/docx",
                size = 2048L,
                lastModified = 100L,
                indexedAt = 200L
            ),
            segments = listOf(
                FileSegment(
                    fileUri = "content://ws_ar/memo.docx",
                    fileName = "memo.docx",
                    location = "فقرة 1",
                    content = arabicText,
                    normalizedContent = ArabicNormalizer.normalize(arabicText)
                )
            )
        )

        val exact = helper.search("اعتماد الميزانية", SearchFilter(method = SearchMethod.EXACT_PHRASE))
        assertEquals(1, exact.size)
        val whole = helper.search("احمد", SearchFilter(method = SearchMethod.WHOLE_WORD))
        assertEquals(1, whole.size)
        val allWords = helper.search("الميزانية الرقمي", SearchFilter(method = SearchMethod.ALL_WORDS))
        assertEquals(1, allWords.size)
        val contains = helper.search("لسعد", SearchFilter(method = SearchMethod.CONTAINS))
        assertEquals(1, contains.size)

        helper.close()

        // Encrypted file must NOT start with "SQLite format 3\0"
        assertTrue(dbFile.exists() && dbFile.length() >= 4096L)
        assertFalse(DatabaseMigrationFileSupport.isPlaintextSqliteDatabase(dbFile))

        // Opening via unencrypted system SQLite fails
        assertThrows(Exception::class.java) {
            FrameworkSQLiteDatabase.openDatabase(
                dbFile.absolutePath,
                null,
                FrameworkSQLiteDatabase.OPEN_READONLY
            ).use { db ->
                db.rawQuery("SELECT COUNT(*) FROM workspaces", null).use { it.moveToFirst() }
            }
        }
    }

    @Test
    fun testSilentMigrationFromPlaintextAndroidSqlitePreserves100PercentDataAndFts5() {
        dbFile.parentFile?.mkdirs()
        // Build legacy unencrypted WAL database via Android framework SQLiteDatabase
        val legacyDb = FrameworkSQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            legacyDb.enableWriteAheadLogging()
            legacyDb.execSQL(
                "CREATE TABLE workspaces (id TEXT PRIMARY KEY, name TEXT NOT NULL, uri TEXT UNIQUE NOT NULL, added_at INTEGER NOT NULL);"
            )
            legacyDb.execSQL(
                "CREATE TABLE indexed_files (file_uri TEXT PRIMARY KEY, workspace_id TEXT NOT NULL, file_name TEXT NOT NULL, mime_type TEXT, file_size INTEGER NOT NULL, last_modified INTEGER NOT NULL, indexed_at INTEGER NOT NULL);"
            )
            legacyDb.execSQL(
                "CREATE TABLE sheet_headers (file_uri TEXT NOT NULL, sheet_name TEXT NOT NULL, headers_text TEXT, PRIMARY KEY (file_uri, sheet_name));"
            )
            legacyDb.execSQL(
                """
                CREATE VIRTUAL TABLE file_segments_fts USING fts4(
                    workspace_id,
                    file_uri,
                    file_name,
                    location,
                    content,
                    normalized_content,
                    notindexed=workspace_id,
                    notindexed=file_uri,
                    notindexed=location,
                    notindexed=content,
                    tokenize=unicode61
                );
                """.trimIndent()
            )
            legacyDb.execSQL("INSERT INTO workspaces VALUES ('ws_1', 'المستندات القديمة', 'content://legacy', 5000);")
            legacyDb.execSQL("INSERT INTO indexed_files VALUES ('content://legacy/salaries.xlsx', 'ws_1', 'salaries.xlsx', 'application/xlsx', 4096, 6000, 7000);")
            legacyDb.execSQL("INSERT INTO sheet_headers VALUES ('content://legacy/salaries.xlsx', 'الرواتب', 'الرقم\tالاسم\tالراتب');")
            val text = "أَحْمَد السَّالِم إدارة تقنية المعلومات الرياض"
            val norm = ArabicNormalizer.normalize(text)
            legacyDb.execSQL(
                "INSERT INTO file_segments_fts VALUES ('ws_1', 'content://legacy/salaries.xlsx', 'salaries.xlsx', 'ورقة: الرواتب، صف: 1', ?, ?);",
                arrayOf(text, norm)
            )
            legacyDb.version = SearchDatabaseHelper.DATABASE_VERSION
        } finally {
            legacyDb.close()
        }

        assertTrue(DatabaseMigrationFileSupport.isPlaintextSqliteDatabase(dbFile))

        // Open with encrypted SearchDatabaseHelper -> triggers silent sqlcipher_export migration
        val keyManager = AppDatabaseKeyManager(envFile)
        val helper = SearchDatabaseHelper(context, dbName, keyManager)
        assertNull(helper.getInitializationError())
        assertFalse(DatabaseMigrationFileSupport.isPlaintextSqliteDatabase(dbFile))

        val workspaces = helper.getAllWorkspaces()
        assertEquals(1, workspaces.size)
        assertEquals("المستندات القديمة", workspaces.first().name)

        val stats = helper.getStats()
        assertEquals(1, stats.first)
        assertEquals(1, stats.second)

        val results = helper.search("احمد تقنية", SearchFilter(method = SearchMethod.ALL_WORDS))
        assertEquals(1, results.size)
        assertEquals("salaries.xlsx", results.first().fileName)
        assertEquals(listOf("الرقم", "الاسم", "الراتب"), results.first().columnHeaders)
        helper.close()

        // Double check with SQLCipher directly: integrity_check == ok & version == 5
        val dek = keyManager.getOrCreateDatabaseKey()
        val hexKey = AppDatabaseKeyManager.formatSqlCipherRawHexKeyBytes(dek)
        val checkDb = CipherSQLiteDatabase.openDatabase(
            dbFile.absolutePath,
            hexKey,
            null,
            CipherSQLiteDatabase.OPEN_READONLY,
            null,
            null
        )
        try {
            val integrity = checkDb.rawQuery("PRAGMA integrity_check;", null).use {
                if (it.moveToFirst()) it.getString(0) else ""
            }
            assertEquals("ok", integrity.lowercase())
            assertEquals(SearchDatabaseHelper.DATABASE_VERSION, checkDb.version)
        } finally {
            checkDb.close()
        }
    }

    @Test
    fun testFailedMigrationKeepsPlaintextDatabaseIntact() {
        dbFile.parentFile?.mkdirs()
        val legacyDb = FrameworkSQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            legacyDb.execSQL("CREATE TABLE workspaces (id TEXT PRIMARY KEY, name TEXT NOT NULL, uri TEXT UNIQUE NOT NULL, added_at INTEGER NOT NULL);")
            legacyDb.execSQL("INSERT INTO workspaces VALUES ('ws_safe', 'أرشيف مهم', 'content://safe', 100);")
        } finally {
            legacyDb.close()
        }
        val originalHash = MessageDigest.getInstance("SHA-256").digest(dbFile.readBytes())
        val dek = AppDatabaseKeyManager(envFile).getOrCreateDatabaseKey()

        assertThrows(AppDatabaseEncryptionException::class.java) {
            AppDatabaseMigration.migratePlaintextToEncryptedIfNeeded(
                dbFile = dbFile,
                dek = dek,
                beforeReplaceHook = { throw IllegalStateException("simulated power failure") }
            )
        }
        assertTrue(DatabaseMigrationFileSupport.isPlaintextSqliteDatabase(dbFile))
        val afterHash = MessageDigest.getInstance("SHA-256").digest(dbFile.readBytes())
        assertArrayEquals(originalHash, afterHash)
    }
}
