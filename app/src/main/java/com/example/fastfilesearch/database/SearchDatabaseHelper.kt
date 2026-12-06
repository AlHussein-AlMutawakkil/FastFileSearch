package com.example.fastfilesearch.database

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.SupportSQLiteStatement
import com.example.fastfilesearch.model.FileSegment
import com.example.fastfilesearch.model.IndexedFileRecord
import com.example.fastfilesearch.model.SearchFilter
import com.example.fastfilesearch.model.SearchMethod
import com.example.fastfilesearch.model.SearchResult
import com.example.fastfilesearch.model.Workspace
import com.example.fastfilesearch.util.ArabicNormalizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import net.zetetic.database.sqlcipher.SQLiteDatabase as CipherSQLiteDatabase
import java.io.Closeable
import java.io.File
import java.util.Arrays

class SearchDatabaseHelper internal constructor(
    context: Context,
    private val dbName: String = DATABASE_NAME,
    private val keyProvider: AppDatabaseKeyProvider = AppDatabaseKeyManager.fromContext(context),
    autoInitialize: Boolean = true
) : Closeable {

    private val appContext = context.applicationContext

    companion object {
        private const val TAG = "SearchDatabaseHelper"
        const val DATABASE_NAME = "fast_file_search.db"
        // Version 5: Re-queue .csv / text files for tabular CSV + Windows-1256 re-indexing without losing workspaces
        const val DATABASE_VERSION = 5

        const val TABLE_WORKSPACES = "workspaces"
        const val COL_WS_ID = "id"
        const val COL_WS_NAME = "name"
        const val COL_WS_URI = "uri"
        const val COL_WS_ADDED_AT = "added_at"

        const val TABLE_FILES = "indexed_files"
        const val COL_FILE_URI = "file_uri"
        const val COL_FILE_WS_ID = "workspace_id"
        const val COL_FILE_NAME = "file_name"
        const val COL_MIME_TYPE = "mime_type"
        const val COL_FILE_SIZE = "file_size"
        const val COL_LAST_MODIFIED = "last_modified"
        const val COL_INDEXED_AT = "indexed_at"

        const val TABLE_SHEET_HEADERS = "sheet_headers"
        const val COL_SH_FILE_URI = "file_uri"
        const val COL_SH_SHEET_NAME = "sheet_name"
        const val COL_SH_HEADERS_TEXT = "headers_text"

        const val TABLE_FTS = "file_segments_fts"
        const val FTS_COL_WS_ID = "workspace_id"
        const val FTS_COL_URI = "file_uri"
        const val FTS_COL_NAME = "file_name"
        const val FTS_COL_LOCATION = "location"
        const val FTS_COL_CONTENT = "content"
        const val FTS_COL_NORMALIZED = "normalized_content"

        @Volatile
        private var instance: SearchDatabaseHelper? = null

        fun getInstance(context: Context, autoInitialize: Boolean = true): SearchDatabaseHelper {
            val helper = instance ?: synchronized(this) {
                instance ?: SearchDatabaseHelper(
                    context = context,
                    autoInitialize = autoInitialize
                ).also { instance = it }
            }
            if (autoInitialize) {
                helper.ensureInitialized()
            }
            return helper
        }
    }

    @Volatile
    private var isUsingFts5: Boolean? = null

    @Volatile
    private var openHelper: SupportSQLiteOpenHelper? = null

    @Volatile
    private var initializationError: String? = null

    private val _initProgress = MutableStateFlow(
        DatabaseInitProgress(message = "جاري تجهيز قاعدة البيانات...", fraction = null)
    )
    val initProgressFlow: StateFlow<DatabaseInitProgress> = _initProgress.asStateFlow()

    init {
        if (autoInitialize) {
            initializeSafely()
        }
    }

    @Synchronized
    fun ensureInitialized(): Boolean {
        if (openHelper != null && initializationError == null) return true
        if (openHelper == null && initializationError == null) {
            initializeSafely()
        }
        return openHelper != null && initializationError == null
    }

    @Synchronized
    fun getInitializationError(): String? = initializationError

    @Synchronized
    fun isReady(): Boolean = openHelper != null && initializationError == null

    @Synchronized
    fun retryInitialization(): Boolean {
        if (openHelper != null && initializationError == null) return true
        closeOpenHelperQuietly()
        initializationError = null
        initializeSafely()
        return openHelper != null && initializationError == null
    }

    @Synchronized
    private fun initializeSafely() {
        val dbFile = appContext.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        var rawHexBytes: ByteArray? = null
        var dek: ByteArray? = null
        try {
            _initProgress.value = DatabaseInitProgress(
                message = "جاري تهيئة محرك التشفير ومفتاح الأمان...",
                fraction = 0.05f
            )
            DatabaseTransferTempCleaner.cleanupTransferCache(appContext.cacheDir)
            AppDatabaseMigration.ensureNativeLoaded()
            DatabaseTransferTempCleaner.cleanupStartupArtifactsAndRecoverRollback(dbFile) { candidate ->
                canOpenEncryptedDbHealthy(candidate)
            }

            val hasNonEmptyDb = dbFile.exists() && dbFile.isFile && dbFile.length() > 0L
            val isPlaintext = DatabaseMigrationFileSupport.isPlaintextSqliteDatabase(dbFile)
            if (hasNonEmptyDb && !isPlaintext && !keyProvider.hasStoredKey()) {
                throw AppDatabaseEncryptionException(
                    "قاعدة بيانات الفهرس مشفّرة بالفعل، لكن ملف مفتاح التشفير مفقود من التخزين الداخلي."
                )
            }

            dek = keyProvider.getOrCreateDatabaseKey()
            AppDatabaseMigration.migratePlaintextToEncryptedIfNeeded(
                dbFile = dbFile,
                dek = dek,
                onProgress = { _initProgress.value = it }
            )

            _initProgress.value = DatabaseInitProgress(
                message = "جاري فتح قاعدة البيانات المشفّرة...",
                fraction = 0.98f
            )
            rawHexBytes = AppDatabaseKeyManager.formatSqlCipherRawHexKeyBytes(dek)
            val callback = object : SupportSQLiteOpenHelper.Callback(DATABASE_VERSION) {
                override fun onConfigure(db: SupportSQLiteDatabase) {
                    try {
                        if (!db.isWriteAheadLoggingEnabled) {
                            db.enableWriteAheadLogging()
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to enable write-ahead logging (WAL)", e)
                    }
                }

                override fun onCreate(db: SupportSQLiteDatabase) {
                    createTables(db)
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                    handleUpgrade(db, oldVersion, newVersion)
                }
            }

            val config = SupportSQLiteOpenHelper.Configuration.builder(appContext)
                .name(dbName)
                .callback(callback)
                .build()

            val factory = SupportOpenHelperFactory(rawHexBytes.copyOf(), null, true)
            val helper = factory.create(config)
            // Trigger initial key check/creation immediately so any mismatch is surfaced safely
            val db = helper.writableDatabase
            db.query("SELECT COUNT(*) FROM sqlite_master").use { it.moveToFirst() }
            openHelper = helper
            initializationError = null
            _initProgress.value = DatabaseInitProgress(
                message = "تم تجهيز قاعدة البيانات بنجاح.",
                fraction = 1.0f
            )
        } catch (t: Throwable) {
            Log.e(TAG, "Encrypted database initialization failed", t)
            closeOpenHelperQuietly()
            initializationError = if (t is AppDatabaseEncryptionException) {
                t.message
            } else {
                "تعذّر فتح قاعدة بيانات الفهرس المشفّرة: ${t.localizedMessage ?: t.message}"
            }
        } finally {
            dek?.let { Arrays.fill(it, 0) }
            rawHexBytes?.let { Arrays.fill(it, 0) }
        }
    }

    private fun closeOpenHelperQuietly() {
        try {
            openHelper?.close()
        } catch (_: Throwable) {
        }
        openHelper = null
    }

    override fun close() {
        synchronized(this) {
            closeOpenHelperQuietly()
        }
    }

    fun getDatabaseFile(): File = appContext.getDatabasePath(dbName)

    @Synchronized
    fun checkpointWalAndFlush() {
        try {
            openHelper?.writableDatabase?.query("PRAGMA wal_checkpoint(TRUNCATE);")?.use { it.moveToFirst() }
        } catch (e: Exception) {
            Log.w(TAG, "WAL checkpoint before export failed cleanly", e)
        }
    }

    @Synchronized
    fun replaceEncryptedDatabaseAtomically(encryptedTempDb: File) {
        val dbFile = getDatabaseFile()
        DatabaseTransferTempCleaner.executeAtomicSwapWithRollback(
            dbFile = dbFile,
            encryptedTempDb = encryptedTempDb,
            closeLiveConnections = {
                isUsingFts5 = null
                closeOpenHelperQuietly()
            },
            reopenAndVerify = {
                initializationError = null
                initializeSafely()
                val db = openHelper?.readableDatabase
                    ?: throw AppDatabaseEncryptionException(initializationError ?: "فشل فتح قاعدة البيانات الجديدة.")
                db.query("SELECT COUNT(*) FROM $TABLE_WORKSPACES").use { it.moveToFirst() }
            }
        )
    }

    private fun canOpenEncryptedDbHealthy(candidate: File): Boolean {
        if (!keyProvider.hasStoredKey() || DatabaseMigrationFileSupport.isPlaintextSqliteDatabase(candidate)) {
            return false
        }
        var dek: ByteArray? = null
        var rawHexBytes: ByteArray? = null
        var db: CipherSQLiteDatabase? = null
        return try {
            dek = keyProvider.getOrCreateDatabaseKey()
            rawHexBytes = AppDatabaseKeyManager.formatSqlCipherRawHexKeyBytes(dek)
            db = CipherSQLiteDatabase.openDatabase(
                candidate.absolutePath,
                rawHexBytes,
                null,
                CipherSQLiteDatabase.OPEN_READONLY,
                null,
                null
            )
            db.rawQuery("PRAGMA quick_check;", null).use { c ->
                c.moveToFirst() && c.getString(0).equals("ok", ignoreCase = true)
            }
        } catch (_: Throwable) {
            false
        } finally {
            try { db?.close() } catch (_: Throwable) {}
            dek?.let { Arrays.fill(it, 0) }
            rawHexBytes?.let { Arrays.fill(it, 0) }
        }
    }

    private val readableDatabase: SupportSQLiteDatabase
        get() = openHelper?.readableDatabase
            ?: throw AppDatabaseEncryptionException(initializationError ?: "قاعدة البيانات غير مهيأة.")

    private val writableDatabase: SupportSQLiteDatabase
        get() = openHelper?.writableDatabase
            ?: throw AppDatabaseEncryptionException(initializationError ?: "قاعدة البيانات غير مهيأة.")

    private fun handleUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
        Log.i(TAG, "Upgrading database from $oldVersion to $newVersion")
        if (oldVersion == 4 && newVersion >= 5) {
            try {
                // Preserve workspaces and Excel/Access/PDF caches; invalidate .csv & plain text stamps
                // so next sync re-parses CSV tables and Windows-1256 encodings automatically.
                db.execSQL(
                    """
                    UPDATE $TABLE_FILES
                    SET $COL_LAST_MODIFIED = 0, $COL_FILE_SIZE = -1
                    WHERE LOWER($COL_FILE_NAME) LIKE '%.csv'
                       OR LOWER($COL_FILE_NAME) LIKE '%.txt'
                       OR LOWER($COL_FILE_NAME) LIKE '%.log'
                       OR LOWER($COL_FILE_NAME) LIKE '%.md'
                       OR LOWER($COL_FILE_NAME) LIKE '%.json'
                    """.trimIndent()
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed selective migration 4 -> 5", e)
            }
            return
        }
        try {
            db.execSQL("DROP TABLE IF EXISTS $TABLE_WORKSPACES")
            db.execSQL("DROP TABLE IF EXISTS $TABLE_FILES")
            db.execSQL("DROP TABLE IF EXISTS $TABLE_FTS")
            db.execSQL("DROP TABLE IF EXISTS $TABLE_SHEET_HEADERS")
        } catch (e: Exception) {
            Log.e(TAG, "Error dropping tables during upgrade", e)
        }
        createTables(db)
    }

    private fun createTables(db: SupportSQLiteDatabase) {
        // 1. Workspaces table
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_WORKSPACES (
                $COL_WS_ID TEXT PRIMARY KEY,
                $COL_WS_NAME TEXT NOT NULL,
                $COL_WS_URI TEXT UNIQUE NOT NULL,
                $COL_WS_ADDED_AT INTEGER NOT NULL
            );
            """.trimIndent()
        )

        // 2. Files metadata table
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_FILES (
                $COL_FILE_URI TEXT PRIMARY KEY,
                $COL_FILE_WS_ID TEXT NOT NULL,
                $COL_FILE_NAME TEXT NOT NULL,
                $COL_MIME_TYPE TEXT,
                $COL_FILE_SIZE INTEGER NOT NULL,
                $COL_LAST_MODIFIED INTEGER NOT NULL,
                $COL_INDEXED_AT INTEGER NOT NULL
            );
            """.trimIndent()
        )

        db.execSQL("CREATE INDEX IF NOT EXISTS idx_files_ws ON $TABLE_FILES ($COL_FILE_WS_ID);")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_files_uri ON $TABLE_FILES ($COL_FILE_URI);")

        // 3. Sheet headers table
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_SHEET_HEADERS (
                $COL_SH_FILE_URI TEXT NOT NULL,
                $COL_SH_SHEET_NAME TEXT NOT NULL,
                $COL_SH_HEADERS_TEXT TEXT,
                PRIMARY KEY ($COL_SH_FILE_URI, $COL_SH_SHEET_NAME)
            );
            """.trimIndent()
        )

        // 4. FTS Virtual Table
        val fts5Available = probeFts5(db)

        if (fts5Available) {
            Log.i(TAG, "FTS5 is supported. Creating FTS5 virtual table with workspace_id.")
            try {
                db.execSQL(
                    """
                    CREATE VIRTUAL TABLE IF NOT EXISTS $TABLE_FTS USING fts5(
                        $FTS_COL_WS_ID UNINDEXED,
                        $FTS_COL_URI UNINDEXED,
                        $FTS_COL_NAME,
                        $FTS_COL_LOCATION UNINDEXED,
                        $FTS_COL_CONTENT UNINDEXED,
                        $FTS_COL_NORMALIZED,
                        tokenize = 'unicode61'
                    );
                    """.trimIndent()
                )
                isUsingFts5 = true
                return
            } catch (e: Exception) {
                Log.w(TAG, "Failed creating FTS5 table, falling back to FTS4", e)
            }
        }

        // Fallback to FTS4
        Log.i(TAG, "Using FTS4 virtual table with workspace_id.")
        val fts4Unicode61 = probeFts4Unicode61(db)
        val tokenizeClause = if (fts4Unicode61) "tokenize=unicode61" else ""

        val fts4Sql = buildString {
            append("CREATE VIRTUAL TABLE IF NOT EXISTS $TABLE_FTS USING fts4(")
            append("$FTS_COL_WS_ID, ")
            append("$FTS_COL_URI, ")
            append("$FTS_COL_NAME, ")
            append("$FTS_COL_LOCATION, ")
            append("$FTS_COL_CONTENT, ")
            append("$FTS_COL_NORMALIZED, ")
            append("notindexed=$FTS_COL_WS_ID, ")
            append("notindexed=$FTS_COL_URI, ")
            append("notindexed=$FTS_COL_LOCATION, ")
            append("notindexed=$FTS_COL_CONTENT")
            if (tokenizeClause.isNotEmpty()) {
                append(", $tokenizeClause")
            }
            append(");")
        }

        db.execSQL(fts4Sql)
        isUsingFts5 = false
    }

    private fun probeFts5(db: SupportSQLiteDatabase): Boolean {
        return try {
            db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS _probe_fts5 USING fts5(x);")
            db.execSQL("DROP TABLE IF EXISTS _probe_fts5;")
            true
        } catch (e: Exception) {
            Log.d(TAG, "FTS5 probe failed: ${e.message}")
            false
        }
    }

    private fun probeFts4Unicode61(db: SupportSQLiteDatabase): Boolean {
        return try {
            db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS _probe_fts4 USING fts4(x, tokenize=unicode61);")
            db.execSQL("DROP TABLE IF EXISTS _probe_fts4;")
            true
        } catch (e: Exception) {
            Log.d(TAG, "FTS4 unicode61 probe failed: ${e.message}")
            false
        }
    }

    private fun checkIsFts5(db: SupportSQLiteDatabase): Boolean {
        isUsingFts5?.let { return it }

        var usingFts5 = false
        try {
            val cursor = db.query(
                "SELECT sql FROM sqlite_master WHERE type='table' AND name='$TABLE_FTS'"
            )
            cursor.use {
                if (it.moveToFirst()) {
                    val sql = it.getString(0) ?: ""
                    usingFts5 = sql.contains("fts5", ignoreCase = true)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not determine FTS type from sqlite_master", e)
        }

        isUsingFts5 = usingFts5
        return usingFts5
    }

    // ==========================================
    // WORKSPACES CRUD
    // ==========================================

    fun getAllWorkspaces(): List<Workspace> {
        val list = mutableListOf<Workspace>()
        try {
            val db = readableDatabase
            val cursor = db.query(
                "SELECT $COL_WS_ID, $COL_WS_NAME, $COL_WS_URI, $COL_WS_ADDED_AT FROM $TABLE_WORKSPACES ORDER BY $COL_WS_ADDED_AT ASC"
            )
            cursor.use {
                val idIdx = it.getColumnIndexOrThrow(COL_WS_ID)
                val nameIdx = it.getColumnIndexOrThrow(COL_WS_NAME)
                val uriIdx = it.getColumnIndexOrThrow(COL_WS_URI)
                val timeIdx = it.getColumnIndexOrThrow(COL_WS_ADDED_AT)

                while (it.moveToNext()) {
                    list.add(
                        Workspace(
                            id = it.getString(idIdx),
                            name = it.getString(nameIdx),
                            uri = it.getString(uriIdx),
                            addedAt = it.getLong(timeIdx)
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed reading workspaces", e)
        }
        return list
    }

    fun getWorkspace(id: String): Workspace? {
        try {
            val db = readableDatabase
            val cursor = db.query(
                "SELECT $COL_WS_ID, $COL_WS_NAME, $COL_WS_URI, $COL_WS_ADDED_AT FROM $TABLE_WORKSPACES WHERE $COL_WS_ID = ?",
                arrayOf(id)
            )
            cursor.use {
                if (it.moveToFirst()) {
                    return Workspace(
                        id = it.getString(0),
                        name = it.getString(1),
                        uri = it.getString(2),
                        addedAt = it.getLong(3)
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed getting workspace $id", e)
        }
        return null
    }

    fun insertWorkspace(workspace: Workspace): Boolean {
        val db = writableDatabase
        return try {
            val cv = ContentValues().apply {
                put(COL_WS_ID, workspace.id)
                put(COL_WS_NAME, workspace.name)
                put(COL_WS_URI, workspace.uri)
                put(COL_WS_ADDED_AT, workspace.addedAt)
            }
            db.insert(TABLE_WORKSPACES, SQLiteDatabase.CONFLICT_REPLACE, cv) >= 0
        } catch (e: Exception) {
            Log.e(TAG, "Failed inserting workspace ${workspace.name}", e)
            false
        }
    }

    fun renameWorkspace(id: String, newName: String): Boolean {
        val db = writableDatabase
        return try {
            val cv = ContentValues().apply {
                put(COL_WS_NAME, newName)
            }
            db.update(TABLE_WORKSPACES, SQLiteDatabase.CONFLICT_ABORT, cv, "$COL_WS_ID = ?", arrayOf(id)) > 0
        } catch (e: Exception) {
            Log.e(TAG, "Failed renaming workspace $id", e)
            false
        }
    }

    data class WorkspaceDeleteStats(
        val deleted: Boolean,
        val deletedFilesCount: Int,
        val deletedSegmentsCount: Int
    )

    fun deleteWorkspace(workspaceId: String): Boolean {
        return deleteWorkspaceWithStats(workspaceId).deleted
    }

    fun deleteWorkspaceWithStats(workspaceId: String): WorkspaceDeleteStats {
        val db = writableDatabase
        db.beginTransaction()
        return try {
            // Delete FTS entries
            val segmentsRemoved = db.delete(TABLE_FTS, "$FTS_COL_WS_ID = ?", arrayOf(workspaceId))

            // Delete Sheet Headers for files in this workspace
            db.execSQL(
                "DELETE FROM $TABLE_SHEET_HEADERS WHERE $COL_SH_FILE_URI IN (SELECT $COL_FILE_URI FROM $TABLE_FILES WHERE $COL_FILE_WS_ID = ?)",
                arrayOf(workspaceId)
            )

            // Delete indexed files
            val filesRemoved = db.delete(TABLE_FILES, "$COL_FILE_WS_ID = ?", arrayOf(workspaceId))

            // Delete workspace
            val count = db.delete(TABLE_WORKSPACES, "$COL_WS_ID = ?", arrayOf(workspaceId))
            db.setTransactionSuccessful()
            WorkspaceDeleteStats(
                deleted = count > 0,
                deletedFilesCount = filesRemoved,
                deletedSegmentsCount = segmentsRemoved
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed deleting workspace $workspaceId", e)
            WorkspaceDeleteStats(deleted = false, deletedFilesCount = 0, deletedSegmentsCount = 0)
        } finally {
            db.endTransaction()
        }
    }

    // ==========================================
    // FILES & CHUNKS MANAGEMENT
    // ==========================================

    fun getIndexedFiles(workspaceId: String? = null): Map<String, IndexedFileRecord> {
        val result = mutableMapOf<String, IndexedFileRecord>()
        try {
            val db = readableDatabase
            val sql = if (workspaceId != null) {
                "SELECT $COL_FILE_URI, $COL_FILE_WS_ID, $COL_FILE_NAME, $COL_MIME_TYPE, $COL_FILE_SIZE, $COL_LAST_MODIFIED, $COL_INDEXED_AT FROM $TABLE_FILES WHERE $COL_FILE_WS_ID = ?"
            } else {
                "SELECT $COL_FILE_URI, $COL_FILE_WS_ID, $COL_FILE_NAME, $COL_MIME_TYPE, $COL_FILE_SIZE, $COL_LAST_MODIFIED, $COL_INDEXED_AT FROM $TABLE_FILES"
            }
            val cursor = if (workspaceId != null) {
                db.query(sql, arrayOf(workspaceId))
            } else {
                db.query(sql)
            }
            cursor.use {
                val uriIdx = it.getColumnIndexOrThrow(COL_FILE_URI)
                val wsIdx = it.getColumnIndexOrThrow(COL_FILE_WS_ID)
                val nameIdx = it.getColumnIndexOrThrow(COL_FILE_NAME)
                val mimeIdx = it.getColumnIndexOrThrow(COL_MIME_TYPE)
                val sizeIdx = it.getColumnIndexOrThrow(COL_FILE_SIZE)
                val modIdx = it.getColumnIndexOrThrow(COL_LAST_MODIFIED)
                val timeIdx = it.getColumnIndexOrThrow(COL_INDEXED_AT)

                while (it.moveToNext()) {
                    val uri = it.getString(uriIdx)
                    result[uri] = IndexedFileRecord(
                        uri = uri,
                        workspaceId = it.getString(wsIdx),
                        fileName = it.getString(nameIdx),
                        mimeType = if (it.isNull(mimeIdx)) null else it.getString(mimeIdx),
                        size = it.getLong(sizeIdx),
                        lastModified = it.getLong(modIdx),
                        indexedAt = it.getLong(timeIdx)
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed reading indexed files", e)
        }
        return result
    }

    /**
     * Deletes only the search chunks/FTS records and sheet headers for a single file (for re-indexing).
     */
    fun deleteFileChunks(fileUri: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(TABLE_FTS, "$FTS_COL_URI = ?", arrayOf(fileUri))
            db.delete(TABLE_SHEET_HEADERS, "$COL_SH_FILE_URI = ?", arrayOf(fileUri))
            db.setTransactionSuccessful()
        } catch (e: Exception) {
            Log.e(TAG, "Failed deleting file chunks for $fileUri", e)
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Removes all indexing records, segments, and sheet headers for a specific file URI.
     */
    fun deleteFileIndex(fileUri: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(TABLE_FILES, "$COL_FILE_URI = ?", arrayOf(fileUri))
            db.delete(TABLE_FTS, "$FTS_COL_URI = ?", arrayOf(fileUri))
            db.delete(TABLE_SHEET_HEADERS, "$COL_SH_FILE_URI = ?", arrayOf(fileUri))
            db.setTransactionSuccessful()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete file index for $fileUri", e)
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Saves a file record and batch-inserts all its extracted segments and sheet headers in a single fast transaction.
     */
    fun saveFileAndSegments(
        record: IndexedFileRecord,
        segments: List<FileSegment>,
        sheetHeaders: Map<String, List<String>> = emptyMap()
    ) {
        val db = writableDatabase
        db.beginTransaction()
        var statement: SupportSQLiteStatement? = null
        var shStatement: SupportSQLiteStatement? = null
        try {
            // 1. Delete previous records for this file if existing
            db.delete(TABLE_FILES, "$COL_FILE_URI = ?", arrayOf(record.uri))
            db.delete(TABLE_FTS, "$FTS_COL_URI = ?", arrayOf(record.uri))
            db.delete(TABLE_SHEET_HEADERS, "$COL_SH_FILE_URI = ?", arrayOf(record.uri))

            // 2. Insert into indexed_files
            val cv = ContentValues().apply {
                put(COL_FILE_URI, record.uri)
                put(COL_FILE_WS_ID, record.workspaceId)
                put(COL_FILE_NAME, record.fileName)
                put(COL_MIME_TYPE, record.mimeType)
                put(COL_FILE_SIZE, record.size)
                put(COL_LAST_MODIFIED, record.lastModified)
                put(COL_INDEXED_AT, record.indexedAt)
            }
            db.insert(TABLE_FILES, SQLiteDatabase.CONFLICT_REPLACE, cv)

            // 3. Insert sheet headers
            if (sheetHeaders.isNotEmpty()) {
                val shInsertSql = """
                    INSERT OR REPLACE INTO $TABLE_SHEET_HEADERS ($COL_SH_FILE_URI, $COL_SH_SHEET_NAME, $COL_SH_HEADERS_TEXT)
                    VALUES (?, ?, ?)
                """.trimIndent()
                shStatement = db.compileStatement(shInsertSql)
                for ((sheetName, headersList) in sheetHeaders) {
                    shStatement.clearBindings()
                    shStatement.bindString(1, record.uri)
                    shStatement.bindString(2, sheetName)
                    shStatement.bindString(3, headersList.joinToString("\t"))
                    shStatement.executeInsert()
                }
            }

            // 4. Batch insert segments into FTS
            val normalizedFileName = ArabicNormalizer.normalize(record.fileName)
            val insertSql = """
                INSERT INTO $TABLE_FTS ($FTS_COL_WS_ID, $FTS_COL_URI, $FTS_COL_NAME, $FTS_COL_LOCATION, $FTS_COL_CONTENT, $FTS_COL_NORMALIZED)
                VALUES (?, ?, ?, ?, ?, ?)
            """.trimIndent()
            statement = db.compileStatement(insertSql)

            if (segments.isNotEmpty()) {
                for (segment in segments) {
                    statement.clearBindings()
                    statement.bindString(1, record.workspaceId)
                    statement.bindString(2, segment.fileUri)
                    statement.bindString(3, segment.fileName)
                    statement.bindString(4, segment.location)
                    statement.bindString(5, segment.content)

                    val combinedNormalized = if (normalizedFileName.isNotEmpty()) {
                        "$normalizedFileName ${segment.normalizedContent}"
                    } else {
                        segment.normalizedContent
                    }
                    statement.bindString(6, combinedNormalized)
                    statement.executeInsert()
                }
            } else {
                // File with 0 segments: insert file record entry
                statement.clearBindings()
                statement.bindString(1, record.workspaceId)
                statement.bindString(2, record.uri)
                statement.bindString(3, record.fileName)
                statement.bindString(4, "ملف")
                statement.bindString(5, record.fileName)
                statement.bindString(6, normalizedFileName)
                statement.executeInsert()
            }

            db.setTransactionSuccessful()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save file and segments for ${record.fileName}", e)
        } finally {
            try { statement?.close() } catch (_: Throwable) {}
            try { shStatement?.close() } catch (_: Throwable) {}
            db.endTransaction()
        }
    }

    private data class SearchHit(
        val id: Long,
        val workspaceId: String,
        val fileUri: String,
        val fileName: String,
        val location: String,
        val content: String
    )

    private fun parseSheetAndRow(location: String): Pair<String?, Int?> {
        var sheet: String? = null
        var row: Int? = null

        if (location.contains("ورقة:")) {
            val parts = location.split("،")
            sheet = parts.getOrNull(0)?.substringAfter("ورقة:")?.trim()
            val rowPart = parts.getOrNull(1)?.replace("صف:", "")?.replace("صف", "")?.trim()
            row = rowPart?.toIntOrNull()
        } else if (location.contains("جدول:")) {
            val parts = location.split("،")
            sheet = parts.getOrNull(0)?.substringAfter("جدول:")?.trim()
            val rowPart = parts.getOrNull(1)?.replace("صف:", "")?.replace("صف", "")?.trim()
            row = rowPart?.toIntOrNull()
        } else if (location.contains("سطر")) {
            row = location.replace("سطر", "").replace(":", "").trim().toIntOrNull()
        } else if (location.contains("فقرة")) {
            row = location.replace("فقرة", "").trim().toIntOrNull()
        }

        return Pair(sheet, row)
    }

    private fun getSheetHeadersForFiles(
        db: SupportSQLiteDatabase,
        fileUris: Set<String>
    ): Map<Pair<String, String>, List<String>> {
        if (fileUris.isEmpty()) return emptyMap()
        val headersMap = mutableMapOf<Pair<String, String>, List<String>>()

        fileUris.chunked(500).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            val sql = """
                SELECT $COL_SH_FILE_URI, $COL_SH_SHEET_NAME, $COL_SH_HEADERS_TEXT 
                FROM $TABLE_SHEET_HEADERS 
                WHERE $COL_SH_FILE_URI IN ($placeholders)
            """.trimIndent()
            val cursor = db.query(sql, chunk.toTypedArray())
            cursor.use {
                val uriIdx = it.getColumnIndexOrThrow(COL_SH_FILE_URI)
                val sheetIdx = it.getColumnIndexOrThrow(COL_SH_SHEET_NAME)
                val textIdx = it.getColumnIndexOrThrow(COL_SH_HEADERS_TEXT)

                while (it.moveToNext()) {
                    val uri = it.getString(uriIdx)
                    val sheet = it.getString(sheetIdx)
                    val text = if (it.isNull(textIdx)) "" else it.getString(textIdx)
                    val list = if (text.isNotEmpty()) text.split("\t") else emptyList()
                    headersMap[Pair(uri, sheet)] = list
                }
            }
        }

        return headersMap
    }

    private fun enrichSearchResults(
        db: SupportSQLiteDatabase,
        hits: List<SearchHit>,
        rawQuery: String
    ): List<SearchResult> {
        if (hits.isEmpty()) return emptyList()

        val fileUris = hits.map { it.fileUri }.toSet()
        val headersMap = getSheetHeadersForFiles(db, fileUris)

        return hits.map { hit ->
            val (sheet, row) = parseSheetAndRow(hit.location)
            val headers = if (sheet != null) {
                headersMap[Pair(hit.fileUri, sheet)] ?: emptyList()
            } else {
                emptyList()
            }

            SearchResult(
                id = hit.id,
                fileUri = hit.fileUri,
                workspaceId = hit.workspaceId,
                fileName = hit.fileName,
                location = hit.location,
                snippet = hit.content,
                query = rawQuery.trim(),
                sheetName = sheet,
                rowNumber = row,
                columnHeaders = headers
            )
        }
    }

    /**
     * Executes search with filtering by Workspace IDs, File URIs, Extensions, and Search Method.
     */
    fun search(
        rawQuery: String,
        filter: SearchFilter = SearchFilter(),
        limit: Int = 150
    ): List<SearchResult> {
        val normalizedQuery = ArabicNormalizer.normalize(rawQuery).trim()
        if (normalizedQuery.isBlank()) return emptyList()

        val tokens = normalizedQuery.split("[^\\p{L}\\p{Nd}]+".toRegex()).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()

        val db = readableDatabase
        val fts5 = checkIsFts5(db)

        val additionalWhere = mutableListOf<String>()
        val additionalArgs = mutableListOf<String>()

        // 1. Workspace filter
        if (filter.selectedWorkspaceIds.isNotEmpty()) {
            val placeholders = filter.selectedWorkspaceIds.joinToString(",") { "?" }
            additionalWhere.add("$FTS_COL_WS_ID IN ($placeholders)")
            additionalArgs.addAll(filter.selectedWorkspaceIds)
        }

        // 2. File URI filter
        if (filter.selectedFileUris.isNotEmpty()) {
            val placeholders = filter.selectedFileUris.joinToString(",") { "?" }
            additionalWhere.add("$FTS_COL_URI IN ($placeholders)")
            additionalArgs.addAll(filter.selectedFileUris)
        }

        // 3. Extension filter
        if (filter.selectedExtensions.isNotEmpty()) {
            val extConditions = filter.selectedExtensions.joinToString(" OR ") {
                "$FTS_COL_NAME LIKE ?"
            }
            additionalWhere.add("($extConditions)")
            filter.selectedExtensions.forEach { ext ->
                additionalArgs.add("%.$ext")
            }
        }

        val rawHits = mutableListOf<SearchHit>()

        if (filter.method == SearchMethod.CONTAINS) {
            val instrConditions = tokens.map { "instr($FTS_COL_NORMALIZED, ?) > 0" }
            val allWhereClauses = (instrConditions + additionalWhere).joinToString(" AND ")
            val sql = """
                SELECT rowid, $FTS_COL_WS_ID, $FTS_COL_URI, $FTS_COL_NAME, $FTS_COL_LOCATION, $FTS_COL_CONTENT
                FROM $TABLE_FTS
                WHERE $allWhereClauses
                LIMIT ?
            """.trimIndent()
            val queryArgs = (tokens + additionalArgs + listOf(limit.toString())).toTypedArray()

            try {
                val cursor = db.query(sql, queryArgs)
                cursor.use {
                    val idIdx = it.getColumnIndexOrThrow("rowid")
                    val wsIdx = it.getColumnIndexOrThrow(FTS_COL_WS_ID)
                    val uriIdx = it.getColumnIndexOrThrow(FTS_COL_URI)
                    val nameIdx = it.getColumnIndexOrThrow(FTS_COL_NAME)
                    val locIdx = it.getColumnIndexOrThrow(FTS_COL_LOCATION)
                    val contentIdx = it.getColumnIndexOrThrow(FTS_COL_CONTENT)

                    while (it.moveToNext()) {
                        rawHits.add(
                            SearchHit(
                                id = it.getLong(idIdx),
                                workspaceId = it.getString(wsIdx),
                                fileUri = it.getString(uriIdx),
                                fileName = it.getString(nameIdx),
                                location = it.getString(locIdx),
                                content = it.getString(contentIdx)
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "CONTAINS query failed", e)
            }
        } else {
            val matchExpr = when (filter.method) {
                SearchMethod.EXACT_PHRASE -> "\"${tokens.joinToString(" ")}\""
                SearchMethod.WHOLE_WORD -> if (fts5) tokens.joinToString(" ") { "\"$it\"" } else tokens.joinToString(" ") { it }
                SearchMethod.ALL_WORDS, SearchMethod.CONTAINS -> if (fts5) tokens.joinToString(" ") { "\"$it\"*" } else tokens.joinToString(" ") { "$it*" }
            }

            val ftsWhereClauses = mutableListOf<String>()
            val ftsArgs = mutableListOf<String>()

            ftsWhereClauses.add("$TABLE_FTS MATCH ?")
            ftsArgs.add(matchExpr)

            ftsWhereClauses.addAll(additionalWhere)
            ftsArgs.addAll(additionalArgs)

            val whereClause = ftsWhereClauses.joinToString(" AND ")
            val orderClause = if (fts5) "ORDER BY bm25($TABLE_FTS)" else ""

            val sql = """
                SELECT rowid, $FTS_COL_WS_ID, $FTS_COL_URI, $FTS_COL_NAME, $FTS_COL_LOCATION, $FTS_COL_CONTENT
                FROM $TABLE_FTS
                WHERE $whereClause
                $orderClause
                LIMIT ?
            """.trimIndent()

            ftsArgs.add(limit.toString())

            try {
                val cursor = db.query(sql, ftsArgs.toTypedArray())
                cursor.use {
                    val idIdx = it.getColumnIndexOrThrow("rowid")
                    val wsIdx = it.getColumnIndexOrThrow(FTS_COL_WS_ID)
                    val uriIdx = it.getColumnIndexOrThrow(FTS_COL_URI)
                    val nameIdx = it.getColumnIndexOrThrow(FTS_COL_NAME)
                    val locIdx = it.getColumnIndexOrThrow(FTS_COL_LOCATION)
                    val contentIdx = it.getColumnIndexOrThrow(FTS_COL_CONTENT)

                    while (it.moveToNext()) {
                        rawHits.add(
                            SearchHit(
                                id = it.getLong(idIdx),
                                workspaceId = it.getString(wsIdx),
                                fileUri = it.getString(uriIdx),
                                fileName = it.getString(nameIdx),
                                location = it.getString(locIdx),
                                content = it.getString(contentIdx)
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Primary FTS query failed for expr [$matchExpr], trying fallback", e)
                try {
                    val fallbackExpr = tokens.joinToString(" ")
                    val fallbackWhere = (listOf("$TABLE_FTS MATCH ?") + additionalWhere).joinToString(" AND ")
                    val fallbackArgs = (listOf(fallbackExpr) + additionalArgs + listOf(limit.toString())).toTypedArray()
                    val fallbackSql = """
                        SELECT rowid, $FTS_COL_WS_ID, $FTS_COL_URI, $FTS_COL_NAME, $FTS_COL_LOCATION, $FTS_COL_CONTENT
                        FROM $TABLE_FTS
                        WHERE $fallbackWhere
                        LIMIT ?
                    """.trimIndent()

                    val cursor = db.query(fallbackSql, fallbackArgs)
                    cursor.use {
                        val idIdx = it.getColumnIndexOrThrow("rowid")
                        val wsIdx = it.getColumnIndexOrThrow(FTS_COL_WS_ID)
                        val uriIdx = it.getColumnIndexOrThrow(FTS_COL_URI)
                        val nameIdx = it.getColumnIndexOrThrow(FTS_COL_NAME)
                        val locIdx = it.getColumnIndexOrThrow(FTS_COL_LOCATION)
                        val contentIdx = it.getColumnIndexOrThrow(FTS_COL_CONTENT)

                        while (it.moveToNext()) {
                            rawHits.add(
                                SearchHit(
                                    id = it.getLong(idIdx),
                                    workspaceId = it.getString(wsIdx),
                                    fileUri = it.getString(uriIdx),
                                    fileName = it.getString(nameIdx),
                                    location = it.getString(locIdx),
                                    content = it.getString(contentIdx)
                                )
                            )
                        }
                    }
                } catch (fallbackEx: Exception) {
                    Log.e(TAG, "Search fallback failed", fallbackEx)
                }
            }
        }

        var processedHits: List<SearchHit> = rawHits

        if (filter.method == SearchMethod.EXACT_PHRASE) {
            processedHits = processedHits.filter { hit ->
                val normContent = ArabicNormalizer.normalize(hit.content)
                val normName = ArabicNormalizer.normalize(hit.fileName)
                normContent.contains(normalizedQuery) || normName.contains(normalizedQuery)
            }
        } else if (filter.method == SearchMethod.WHOLE_WORD) {
            processedHits = processedHits.filter { hit ->
                val normContent = ArabicNormalizer.normalize(hit.content)
                val normName = ArabicNormalizer.normalize(hit.fileName)
                tokens.all { token ->
                    val regex = Regex("(?<![\\p{L}\\p{Nd}])${Regex.escape(token)}(?![\\p{L}\\p{Nd}])")
                    regex.containsMatchIn(normContent) || regex.containsMatchIn(normName)
                }
            }
        }

        if (!filter.ignoreDiacritics) {
            val rawTrimmed = rawQuery.trim()
            val rawTokens = rawTrimmed.split("[^\\p{L}\\p{Nd}]+".toRegex()).filter { it.isNotBlank() }
            processedHits = processedHits.filter { hit ->
                when (filter.method) {
                    SearchMethod.EXACT_PHRASE -> {
                        hit.content.contains(rawTrimmed) || hit.fileName.contains(rawTrimmed)
                    }
                    SearchMethod.WHOLE_WORD -> {
                        rawTokens.all { token ->
                            val regex = Regex("(?<![\\p{L}\\p{Nd}])${Regex.escape(token)}(?![\\p{L}\\p{Nd}])")
                            regex.containsMatchIn(hit.content) || regex.containsMatchIn(hit.fileName)
                        }
                    }
                    SearchMethod.CONTAINS, SearchMethod.ALL_WORDS -> {
                        rawTokens.all { hit.content.contains(it) || hit.fileName.contains(it) }
                    }
                }
            }
        }

        return enrichSearchResults(db, processedHits, rawQuery)
    }

    @Synchronized
    fun deleteDatabaseViaCleanRebuild(onProgress: ((Float, String) -> Unit)? = null) {
        val dbFile = getDatabaseFile()
        val dbDir = dbFile.parentFile ?: appContext.getDatabasePath(dbName).parentFile
        val tempEmptyDb = File(dbDir, "${dbFile.name}${DatabaseTransferTempCleaner.IMPORTING_TMP_SUFFIX}")
        var dek: ByteArray? = null
        var rawHexBytes: ByteArray? = null

        try {
            onProgress?.invoke(0.15f, "جارٍ تجهيز حذف قاعدة البيانات...")
            DatabaseMigrationFileSupport.deleteSqliteSidecars(tempEmptyDb, deleteBaseFile = true)
            AppDatabaseMigration.ensureNativeLoaded()
            dek = keyProvider.getOrCreateDatabaseKey()
            rawHexBytes = AppDatabaseKeyManager.formatSqlCipherRawHexKeyBytes(dek)

            onProgress?.invoke(0.45f, "جارٍ إنشاء قاعدة بيانات فارغة مشفّرة...")
            val emptyDb = CipherSQLiteDatabase.openOrCreateDatabase(
                tempEmptyDb,
                rawHexBytes,
                null,
                null,
                null
            )
            try {
                emptyDb.rawQuery("PRAGMA busy_timeout=5000;", null).use { it.moveToFirst() }
                emptyDb.beginTransactionNonExclusive()
                try {
                    createTables(emptyDb)
                    emptyDb.setTransactionSuccessful()
                } finally {
                    emptyDb.endTransaction()
                }
                emptyDb.version = DATABASE_VERSION
            } finally {
                emptyDb.close()
            }

            onProgress?.invoke(0.75f, "جارٍ استبدال القاعدة وتحرير المساحة...")
            replaceEncryptedDatabaseAtomically(tempEmptyDb)
            onProgress?.invoke(0.96f, "جارٍ تحديث المساحة المستخدمة...")
        } finally {
            dek?.let { Arrays.fill(it, 0) }
            rawHexBytes?.let { Arrays.fill(it, 0) }
            DatabaseMigrationFileSupport.deleteSqliteSidecars(tempEmptyDb, deleteBaseFile = true)
        }
    }

    @Synchronized
    fun clearAllAndCompact() {
        clearAll()
        try {
            val db = writableDatabase
            db.query("PRAGMA wal_checkpoint(TRUNCATE);").use { it.moveToFirst() }
            db.execSQL("VACUUM;")
            db.query("PRAGMA wal_checkpoint(TRUNCATE);").use { it.moveToFirst() }
        } catch (e: Exception) {
            Log.w(TAG, "WAL checkpoint/VACUUM after clearAll failed cleanly", e)
        }
    }

    @Synchronized
    fun exportPortableSnapshotToPlainFile(
        targetPlainFile: File,
        deletedWorkspaceIds: Set<String>,
        activeWorkspaceId: String?,
        onProgress: ((Float, String) -> Unit)? = null
    ) {
        ensureInitialized()
        DatabaseMigrationFileSupport.deleteSqliteSidecars(targetPlainFile, deleteBaseFile = true)
        checkpointWalAndFlush()

        val srcDb = readableDatabase
        val plainDb = CipherSQLiteDatabase.openOrCreateDatabase(
            targetPlainFile,
            ByteArray(0),
            null,
            null,
            null
        )
        try {
            plainDb.rawQuery("PRAGMA journal_mode=DELETE;", null).use { it.moveToFirst() }
            plainDb.rawQuery("PRAGMA synchronous=OFF;", null).use { it.moveToFirst() }
            plainDb.rawQuery("PRAGMA temp_store=MEMORY;", null).use { it.moveToFirst() }

            plainDb.execSQL(
                """
                CREATE TABLE IF NOT EXISTS $TABLE_WORKSPACES (
                    $COL_WS_ID TEXT PRIMARY KEY,
                    $COL_WS_NAME TEXT NOT NULL,
                    $COL_WS_URI TEXT UNIQUE NOT NULL,
                    $COL_WS_ADDED_AT INTEGER NOT NULL
                );
                """.trimIndent()
            )
            plainDb.execSQL(
                """
                CREATE TABLE IF NOT EXISTS $TABLE_FILES (
                    $COL_FILE_URI TEXT PRIMARY KEY,
                    file_id INTEGER NOT NULL DEFAULT 0,
                    $COL_FILE_WS_ID TEXT NOT NULL,
                    $COL_FILE_NAME TEXT NOT NULL,
                    file_type TEXT NOT NULL DEFAULT '',
                    $COL_MIME_TYPE TEXT,
                    $COL_FILE_SIZE INTEGER NOT NULL,
                    $COL_LAST_MODIFIED INTEGER NOT NULL,
                    $COL_INDEXED_AT INTEGER NOT NULL
                );
                """.trimIndent()
            )
            plainDb.execSQL(
                """
                CREATE TABLE IF NOT EXISTS $TABLE_SHEET_HEADERS (
                    $COL_SH_FILE_URI TEXT NOT NULL,
                    $COL_SH_SHEET_NAME TEXT NOT NULL,
                    $COL_SH_HEADERS_TEXT TEXT,
                    PRIMARY KEY ($COL_SH_FILE_URI, $COL_SH_SHEET_NAME)
                );
                """.trimIndent()
            )
            plainDb.execSQL(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS $TABLE_FTS USING fts5(
                    $FTS_COL_WS_ID UNINDEXED,
                    $FTS_COL_URI UNINDEXED,
                    $FTS_COL_NAME,
                    $FTS_COL_LOCATION UNINDEXED,
                    $FTS_COL_CONTENT UNINDEXED,
                    $FTS_COL_NORMALIZED,
                    tokenize = 'unicode61'
                );
                """.trimIndent()
            )
            plainDb.execSQL(
                """
                CREATE TABLE IF NOT EXISTS export_metadata (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL
                );
                """.trimIndent()
            )

            plainDb.beginTransaction()
            try {
                // 1. Copy workspaces
                val wsStmt = plainDb.compileStatement(
                    "INSERT INTO $TABLE_WORKSPACES ($COL_WS_ID, $COL_WS_NAME, $COL_WS_URI, $COL_WS_ADDED_AT) VALUES (?, ?, ?, ?)"
                )
                var wsCount = 0
                try {
                    srcDb.query(
                        "SELECT $COL_WS_ID, $COL_WS_NAME, $COL_WS_URI, $COL_WS_ADDED_AT FROM $TABLE_WORKSPACES"
                    ).use { c ->
                        while (c.moveToNext()) {
                            wsStmt.clearBindings()
                            wsStmt.bindString(1, c.getString(0))
                            wsStmt.bindString(2, c.getString(1))
                            wsStmt.bindString(3, c.getString(2))
                            wsStmt.bindLong(4, c.getLong(3))
                            wsStmt.executeInsert()
                            wsCount++
                        }
                    }
                } finally {
                    wsStmt.close()
                }

                // 2. Copy indexed_files
                val filesStmt = plainDb.compileStatement(
                    "INSERT INTO $TABLE_FILES ($COL_FILE_URI, $COL_FILE_WS_ID, $COL_FILE_NAME, $COL_MIME_TYPE, $COL_FILE_SIZE, $COL_LAST_MODIFIED, $COL_INDEXED_AT) VALUES (?, ?, ?, ?, ?, ?, ?)"
                )
                var filesCount = 0
                try {
                    srcDb.query(
                        "SELECT $COL_FILE_URI, $COL_FILE_WS_ID, $COL_FILE_NAME, $COL_MIME_TYPE, $COL_FILE_SIZE, $COL_LAST_MODIFIED, $COL_INDEXED_AT FROM $TABLE_FILES"
                    ).use { c ->
                        while (c.moveToNext()) {
                            filesStmt.clearBindings()
                            filesStmt.bindString(1, c.getString(0))
                            filesStmt.bindString(2, c.getString(1))
                            filesStmt.bindString(3, c.getString(2))
                            if (c.isNull(3)) filesStmt.bindNull(4) else filesStmt.bindString(4, c.getString(3))
                            filesStmt.bindLong(5, c.getLong(4))
                            filesStmt.bindLong(6, c.getLong(5))
                            filesStmt.bindLong(7, c.getLong(6))
                            filesStmt.executeInsert()
                            filesCount++
                        }
                    }
                } finally {
                    filesStmt.close()
                }

                // 3. Copy sheet_headers
                val shStmt = plainDb.compileStatement(
                    "INSERT INTO $TABLE_SHEET_HEADERS ($COL_SH_FILE_URI, $COL_SH_SHEET_NAME, $COL_SH_HEADERS_TEXT) VALUES (?, ?, ?)"
                )
                try {
                    srcDb.query(
                        "SELECT $COL_SH_FILE_URI, $COL_SH_SHEET_NAME, $COL_SH_HEADERS_TEXT FROM $TABLE_SHEET_HEADERS"
                    ).use { c ->
                        while (c.moveToNext()) {
                            shStmt.clearBindings()
                            shStmt.bindString(1, c.getString(0))
                            shStmt.bindString(2, c.getString(1))
                            if (c.isNull(2)) shStmt.bindNull(3) else shStmt.bindString(3, c.getString(2))
                            shStmt.executeInsert()
                        }
                    }
                } finally {
                    shStmt.close()
                }

                // 4. Copy file_segments_fts in 2500-row batches by rowid
                val totalFtsRows = srcDb.query("SELECT COUNT(*) FROM $TABLE_FTS").use { c ->
                    if (c.moveToFirst()) c.getInt(0) else 0
                }
                val ftsStmt = plainDb.compileStatement(
                    "INSERT INTO $TABLE_FTS (rowid, $FTS_COL_WS_ID, $FTS_COL_URI, $FTS_COL_NAME, $FTS_COL_LOCATION, $FTS_COL_CONTENT, $FTS_COL_NORMALIZED) VALUES (?, ?, ?, ?, ?, ?, ?)"
                )
                var copiedFts = 0
                try {
                    var lastRowId = 0L
                    var hasLast = false
                    while (true) {
                        val batchSql = if (!hasLast) {
                            "SELECT rowid, $FTS_COL_WS_ID, $FTS_COL_URI, $FTS_COL_NAME, $FTS_COL_LOCATION, $FTS_COL_CONTENT, $FTS_COL_NORMALIZED FROM $TABLE_FTS ORDER BY rowid ASC LIMIT 2500"
                        } else {
                            "SELECT rowid, $FTS_COL_WS_ID, $FTS_COL_URI, $FTS_COL_NAME, $FTS_COL_LOCATION, $FTS_COL_CONTENT, $FTS_COL_NORMALIZED FROM $TABLE_FTS WHERE rowid > ? ORDER BY rowid ASC LIMIT 2500"
                        }
                        val args: Array<Any> = if (!hasLast) emptyArray() else arrayOf(lastRowId)
                        var rowsInBatch = 0
                        srcDb.query(batchSql, args).use { c ->
                            while (c.moveToNext()) {
                                val rowId = c.getLong(0)
                                ftsStmt.clearBindings()
                                ftsStmt.bindLong(1, rowId)
                                ftsStmt.bindString(2, c.getString(1).orEmpty())
                                ftsStmt.bindString(3, c.getString(2).orEmpty())
                                ftsStmt.bindString(4, c.getString(3).orEmpty())
                                ftsStmt.bindString(5, c.getString(4).orEmpty())
                                ftsStmt.bindString(6, c.getString(5).orEmpty())
                                ftsStmt.bindString(7, c.getString(6).orEmpty())
                                ftsStmt.executeInsert()
                                lastRowId = rowId
                                hasLast = true
                                rowsInBatch++
                                copiedFts++
                            }
                        }
                        if (rowsInBatch == 0) break
                        if (totalFtsRows > 0 && (copiedFts % 2500 == 0 || copiedFts >= totalFtsRows)) {
                            val ratio = (copiedFts.toFloat() / totalFtsRows.toFloat()).coerceIn(0f, 1f)
                            onProgress?.invoke(0.06f + 0.12f * ratio, "جاري تجهيز قاعدة البيانات للتصدير...")
                            Thread.yield()
                        }
                    }
                } finally {
                    ftsStmt.close()
                }

                // 5. Write export_metadata
                val metaStmt = plainDb.compileStatement(
                    "INSERT OR REPLACE INTO export_metadata (key, value) VALUES (?, ?)"
                )
                try {
                    val meta = linkedMapOf(
                        "format_version" to "1",
                        "source_platform" to "android",
                        "exported_at" to System.currentTimeMillis().toString(),
                        "workspaces_count" to wsCount.toString(),
                        "files_count" to filesCount.toString(),
                        "segments_count" to totalFtsRows.toString(),
                        "deleted_workspace_ids" to deletedWorkspaceIds.joinToString(","),
                        "active_workspace_id" to activeWorkspaceId.orEmpty()
                    )
                    for ((k, v) in meta) {
                        metaStmt.clearBindings()
                        metaStmt.bindString(1, k)
                        metaStmt.bindString(2, v)
                        metaStmt.executeInsert()
                    }
                } finally {
                    metaStmt.close()
                }

                plainDb.setTransactionSuccessful()
            } finally {
                plainDb.endTransaction()
            }
        } finally {
            try { plainDb.close() } catch (_: Throwable) {}
        }

        if (!DatabaseMigrationFileSupport.isPlaintextSqliteDatabase(targetPlainFile)) {
            throw DatabasePackageException("فشل إنشاء نسخة التصدير الموحّدة المؤقتة.")
        }
        DatabaseMigrationFileSupport.deleteSqliteSidecars(targetPlainFile, deleteBaseFile = false)
    }

    /**
     * Clears all indexed data, workspaces, and sheet headers.
     */
    fun clearAll() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(TABLE_WORKSPACES, null, null)
            db.delete(TABLE_FILES, null, null)
            db.delete(TABLE_FTS, null, null)
            db.delete(TABLE_SHEET_HEADERS, null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Returns the count of indexed files and segments for a specific workspace or all.
     */
    fun getStats(workspaceId: String? = null): Pair<Int, Int> {
        var filesCount = 0
        var segmentsCount = 0

        try {
            val db = readableDatabase
            val filesSql = if (workspaceId != null) {
                "SELECT COUNT(*) FROM $TABLE_FILES WHERE $COL_FILE_WS_ID = ?"
            } else {
                "SELECT COUNT(*) FROM $TABLE_FILES"
            }
            val segmentsSql = if (workspaceId != null) {
                "SELECT COUNT(*) FROM $TABLE_FTS WHERE $FTS_COL_WS_ID = ?"
            } else {
                "SELECT COUNT(*) FROM $TABLE_FTS"
            }

            val filesCursor = if (workspaceId != null) db.query(filesSql, arrayOf(workspaceId)) else db.query(filesSql)
            filesCursor.use {
                if (it.moveToFirst()) filesCount = it.getInt(0)
            }
            val segmentsCursor = if (workspaceId != null) db.query(segmentsSql, arrayOf(workspaceId)) else db.query(segmentsSql)
            segmentsCursor.use {
                if (it.moveToFirst()) segmentsCount = it.getInt(0)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed reading stats", e)
        }

        return Pair(filesCount, segmentsCount)
    }
}
