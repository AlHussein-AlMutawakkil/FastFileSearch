package com.example.fastfilesearch.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase as FrameworkSQLiteDatabase
import android.net.Uri
import android.provider.DocumentsContract
import com.example.fastfilesearch.model.Workspace
import net.zetetic.database.sqlcipher.SQLiteDatabase as CipherSQLiteDatabase
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Arrays
import java.util.UUID

data class DatabaseImportPreview(
    val stagingDir: File,
    val plainSnapshotFile: File,
    val headerInfo: PackageHeaderInfo,
    val workspacesCount: Int,
    val filesCount: Int,
    val segmentsCount: Int,
    val deletedWorkspaceIds: Set<String>,
    val activeWorkspaceId: String?,
    val sourcePlatform: String,
    val exportedAtMs: Long
)

sealed class DatabaseImportInspectResult {
    data class PasswordRequired(val headerInfo: PackageHeaderInfo) : DatabaseImportInspectResult()
    data class Ready(val preview: DatabaseImportPreview) : DatabaseImportInspectResult()
}

data class DatabaseImportOutcome(
    val workspacesCount: Int,
    val filesCount: Int,
    val segmentsCount: Int,
    val deletedWorkspaceIds: Set<String>,
    val activeWorkspaceId: String?
)

/**
 * Pure JVM-testable lifecycle helper for internal transfer cache cleanup,
 * crash rollback recovery, atomic database replacement, and FTS5 compatibility validation.
 */
object DatabaseTransferTempCleaner {

    const val TRANSFER_CACHE_DIR_NAME = "db_transfer"
    const val IMPORTING_TMP_SUFFIX = ".importing.tmp"
    const val EXPORTING_TMP_SUFFIX = ".exporting.tmp"
    const val ROLLBACK_SUFFIX = ".rollback.bak"

    private val REQUIRED_CORE_TABLES = setOf(
        SearchDatabaseHelper.TABLE_WORKSPACES,
        SearchDatabaseHelper.TABLE_FILES,
        SearchDatabaseHelper.TABLE_SHEET_HEADERS,
        SearchDatabaseHelper.TABLE_FTS
    )

    private val REQUIRED_FTS5_COLUMNS = listOf(
        SearchDatabaseHelper.FTS_COL_WS_ID,
        SearchDatabaseHelper.FTS_COL_URI,
        SearchDatabaseHelper.FTS_COL_NAME,
        SearchDatabaseHelper.FTS_COL_LOCATION,
        SearchDatabaseHelper.FTS_COL_CONTENT,
        SearchDatabaseHelper.FTS_COL_NORMALIZED
    )

    fun getTransferCacheRoot(cacheDir: File): File = File(cacheDir, TRANSFER_CACHE_DIR_NAME)

    fun createSessionDir(cacheDir: File): File {
        return File(getTransferCacheRoot(cacheDir), "session_${UUID.randomUUID()}").apply {
            mkdirs()
        }
    }

    fun cleanupTransferCache(cacheDir: File) {
        try {
            getTransferCacheRoot(cacheDir).deleteRecursively()
        } catch (_: Throwable) {
        }
    }

    fun cleanupStartupArtifactsAndRecoverRollback(
        dbFile: File,
        isHealthyEncryptedDb: (File) -> Boolean
    ) {
        val dbDir = dbFile.parentFile ?: return
        val baseName = dbFile.name

        val importingTmp = File(dbDir, "$baseName$IMPORTING_TMP_SUFFIX")
        DatabaseMigrationFileSupport.deleteSqliteSidecars(importingTmp, deleteBaseFile = true)

        val exportingTmp = File(dbDir, "$baseName$EXPORTING_TMP_SUFFIX")
        DatabaseMigrationFileSupport.deleteSqliteSidecars(exportingTmp, deleteBaseFile = true)

        val rollbackFile = File(dbDir, "$baseName$ROLLBACK_SUFFIX")
        if (rollbackFile.exists() && rollbackFile.isFile && rollbackFile.length() > 0L) {
            val liveHealthy = dbFile.exists() && dbFile.isFile && dbFile.length() > 0L && isHealthyEncryptedDb(dbFile)
            if (!liveHealthy) {
                DatabaseMigrationFileSupport.deleteSqliteSidecars(dbFile, deleteBaseFile = true)
                DatabaseMigrationFileSupport.moveAtomically(rollbackFile, dbFile)
                DatabaseMigrationFileSupport.deleteSqliteSidecars(dbFile, deleteBaseFile = false)
                DatabaseMigrationFileSupport.deleteSqliteSidecars(rollbackFile, deleteBaseFile = true)
            } else {
                DatabaseMigrationFileSupport.deleteSqliteSidecars(rollbackFile, deleteBaseFile = true)
            }
        } else {
            DatabaseMigrationFileSupport.deleteSqliteSidecars(rollbackFile, deleteBaseFile = true)
        }
    }

    fun executeAtomicSwapWithRollback(
        dbFile: File,
        encryptedTempDb: File,
        closeLiveConnections: () -> Unit,
        reopenAndVerify: () -> Unit
    ) {
        val dbDir = dbFile.parentFile ?: File(".")
        val rollbackFile = File(dbDir, "${dbFile.name}$ROLLBACK_SUFFIX")
        DatabaseMigrationFileSupport.deleteSqliteSidecars(rollbackFile, deleteBaseFile = true)

        closeLiveConnections()
        val hadOriginal = dbFile.exists() && dbFile.isFile && dbFile.length() > 0L
        if (hadOriginal) {
            DatabaseMigrationFileSupport.moveAtomically(dbFile, rollbackFile)
        }
        DatabaseMigrationFileSupport.deleteSqliteSidecars(dbFile, deleteBaseFile = false)

        try {
            DatabaseMigrationFileSupport.moveAtomically(encryptedTempDb, dbFile)
            DatabaseMigrationFileSupport.deleteSqliteSidecars(dbFile, deleteBaseFile = false)
            DatabaseMigrationFileSupport.deleteSqliteSidecars(encryptedTempDb, deleteBaseFile = true)
            reopenAndVerify()
            DatabaseMigrationFileSupport.deleteSqliteSidecars(rollbackFile, deleteBaseFile = true)
        } catch (t: Throwable) {
            try {
                closeLiveConnections()
            } catch (_: Throwable) {
            }
            DatabaseMigrationFileSupport.deleteSqliteSidecars(dbFile, deleteBaseFile = true)
            if (rollbackFile.exists() && rollbackFile.isFile) {
                try {
                    DatabaseMigrationFileSupport.moveAtomically(rollbackFile, dbFile)
                    DatabaseMigrationFileSupport.deleteSqliteSidecars(dbFile, deleteBaseFile = false)
                    reopenAndVerify()
                } catch (_: Throwable) {
                }
            }
            throw t
        }
    }

    fun validateCoreTablesAndFts5Schema(
        existingTables: Set<String>,
        ftsMasterSql: String?,
        ftsColumns: Set<String>
    ) {
        val missing = REQUIRED_CORE_TABLES - existingTables
        if (missing.isNotEmpty()) {
            throw DatabasePackageException("قاعدة البيانات المستوردة تفتقد جداول أساسية: ${missing.joinToString(", ")}")
        }
        val sqlLower = ftsMasterSql.orEmpty().lowercase()
        if (!sqlLower.contains("fts5") || !sqlLower.contains("unicode61")) {
            throw DatabasePackageException("تعريف جدول البحث (FTS5) غير متوافق أو تالف في النسخة المستوردة.")
        }
        val normalizedCols = ftsColumns.map { it.lowercase() }.toSet()
        val missingFtsCols = REQUIRED_FTS5_COLUMNS.filterNot { it in normalizedCols }
        if (missingFtsCols.isNotEmpty()) {
            throw DatabasePackageException("أعمدة جدول FTS5 غير مكتملة في النسخة المستوردة: ${missingFtsCols.joinToString(", ")}")
        }
    }

    fun isUriLikelyAvailableOnAndroidScheme(uriString: String): Boolean {
        val trimmed = uriString.trim()
        if (trimmed.isEmpty()) return false
        return trimmed.startsWith("content://", ignoreCase = true) ||
            trimmed.startsWith("file://", ignoreCase = true)
    }
}

/**
 * Orchestrates encrypted portable database export (.ffsdb / .ffslock) and validated
 * atomic+rollback import on Android using private internal cache staging only.
 */
object AppDatabaseTransferManager {

    private const val FTS_BATCH_SIZE = 2500
    private const val TABLE_EXPORT_META = "export_metadata"

    fun exportToStream(
        context: Context,
        dbHelper: SearchDatabaseHelper,
        outputStream: OutputStream,
        mode: DatabasePackageMode,
        password: CharArray? = null,
        deletedWorkspaceIds: Set<String> = emptySet(),
        activeWorkspaceId: String? = null,
        onProgress: ((Float, String) -> Unit)? = null
    ) {
        val appContext = context.applicationContext
        val stagingDir = DatabaseTransferTempCleaner.createSessionDir(appContext.cacheDir)
        val plainSnapshot = File(stagingDir, "export_snapshot.db")
        try {
            onProgress?.invoke(0.04f, "جاري تجهيز نسخة آمنة من قاعدة البيانات...")
            createPortablePlainSnapshot(
                appContext = appContext,
                dbHelper = dbHelper,
                targetPlainFile = plainSnapshot,
                deletedWorkspaceIds = deletedWorkspaceIds,
                activeWorkspaceId = activeWorkspaceId,
                onProgress = onProgress
            )
            PortableDatabasePackageCodec.encryptFileToPackage(
                sourcePlainFile = plainSnapshot,
                outputStream = outputStream,
                tempWorkingDir = stagingDir,
                mode = mode,
                password = password,
                onProgress = onProgress
            )
        } finally {
            password?.let { Arrays.fill(it, '\u0000') }
            stagingDir.deleteRecursively()
        }
    }

    fun exportToUri(
        context: Context,
        dbHelper: SearchDatabaseHelper,
        targetUri: Uri,
        mode: DatabasePackageMode,
        password: CharArray? = null,
        deletedWorkspaceIds: Set<String> = emptySet(),
        activeWorkspaceId: String? = null,
        onProgress: ((Float, String) -> Unit)? = null
    ) {
        val resolver = context.applicationContext.contentResolver
        try {
            val out = resolver.openOutputStream(targetUri)
                ?: throw DatabasePackageException("تعذّر فتح مسار الحفظ المختار لتصدير قاعدة البيانات.")
            out.use { stream ->
                exportToStream(
                    context = context,
                    dbHelper = dbHelper,
                    outputStream = stream,
                    mode = mode,
                    password = password,
                    deletedWorkspaceIds = deletedWorkspaceIds,
                    activeWorkspaceId = activeWorkspaceId,
                    onProgress = onProgress
                )
            }
        } catch (t: Throwable) {
            try {
                DocumentsContract.deleteDocument(resolver, targetUri)
            } catch (_: Throwable) {
            }
            if (t is DatabasePackageException) throw t
            throw DatabasePackageException("فشل تصدير قاعدة البيانات: ${t.localizedMessage ?: t.message}", cause = t)
        } finally {
            password?.let { Arrays.fill(it, '\u0000') }
        }
    }

    fun inspectImportFromUri(
        context: Context,
        sourceUri: Uri,
        password: CharArray? = null,
        onProgress: ((Float, String) -> Unit)? = null
    ): DatabaseImportInspectResult {
        val appContext = context.applicationContext
        val resolver = appContext.contentResolver

        val headerOnly = try {
            val probeStream = resolver.openInputStream(sourceUri)
                ?: throw DatabasePackageException("تعذّر فتح ملف النسخة الاحتياطية المختار.")
            probeStream.use { PortableDatabasePackageCodec.inspectHeader(it) }
        } catch (t: Throwable) {
            if (t is DatabasePackageException) throw t
            throw DatabasePackageException("تعذّر قراءة ملف النسخة الاحتياطية: ${t.localizedMessage ?: t.message}", cause = t)
        }

        if (headerOnly.requiresPassword && (password == null || password.isEmpty())) {
            return DatabaseImportInspectResult.PasswordRequired(headerOnly)
        }

        val inputStream = resolver.openInputStream(sourceUri)
            ?: throw DatabasePackageException("تعذّر فتح ملف النسخة الاحتياطية المختار.")
        return inputStream.use {
            inspectImportFromStream(
                cacheDir = appContext.cacheDir,
                inputStream = it,
                password = password,
                onProgress = onProgress
            )
        }
    }

    fun inspectImportFromStream(
        cacheDir: File,
        inputStream: InputStream,
        password: CharArray? = null,
        onProgress: ((Float, String) -> Unit)? = null
    ): DatabaseImportInspectResult {
        val stagingDir = DatabaseTransferTempCleaner.createSessionDir(cacheDir)
        val plainSnapshot = File(stagingDir, "import_snapshot.db")
        try {
            val header = PortableDatabasePackageCodec.decryptPackageToFile(
                inputStream = inputStream,
                targetPlainFile = plainSnapshot,
                tempWorkingDir = stagingDir,
                password = password,
                onProgress = onProgress
            )
            onProgress?.invoke(0.95f, "جاري فحص سلامة وتكامل النسخة الاحتياطية...")
            val stats = inspectAndValidatePlainSnapshot(plainSnapshot)
            val preview = DatabaseImportPreview(
                stagingDir = stagingDir,
                plainSnapshotFile = plainSnapshot,
                headerInfo = header,
                workspacesCount = stats.workspacesCount,
                filesCount = stats.filesCount,
                segmentsCount = stats.segmentsCount,
                deletedWorkspaceIds = stats.deletedWorkspaceIds,
                activeWorkspaceId = stats.activeWorkspaceId,
                sourcePlatform = stats.sourcePlatform,
                exportedAtMs = stats.exportedAtMs
            )
            return DatabaseImportInspectResult.Ready(preview)
        } catch (t: Throwable) {
            stagingDir.deleteRecursively()
            DatabaseTransferTempCleaner.cleanupTransferCache(cacheDir)
            if (t is DatabasePackageException) throw t
            throw DatabasePackageException("فشل قراءة وفحص ملف الاستيراد: ${t.localizedMessage ?: t.message}", cause = t)
        } finally {
            password?.let { Arrays.fill(it, '\u0000') }
        }
    }

    fun cancelPreparedImport(preview: DatabaseImportPreview?) {
        if (preview == null) return
        try {
            preview.stagingDir.deleteRecursively()
        } catch (_: Throwable) {
        }
    }

    fun applyPreparedImport(
        context: Context,
        dbHelper: SearchDatabaseHelper,
        preview: DatabaseImportPreview,
        onProgress: ((Float, String) -> Unit)? = null
    ): DatabaseImportOutcome {
        val appContext = context.applicationContext
        val dbFile = dbHelper.getDatabaseFile()
        val dbDir = dbFile.parentFile ?: appContext.getDatabasePath(SearchDatabaseHelper.DATABASE_NAME).parentFile
        val tempEncryptedDb = File(dbDir, "${dbFile.name}${DatabaseTransferTempCleaner.IMPORTING_TMP_SUFFIX}")
        val keyProvider = AppDatabaseKeyManager.fromContext(appContext)
        var dek: ByteArray? = null
        var rawHexBytes: ByteArray? = null

        try {
            AppDatabaseMigration.ensureNativeLoaded()
            if (!preview.plainSnapshotFile.exists() || !DatabaseMigrationFileSupport.isPlaintextSqliteDatabase(preview.plainSnapshotFile)) {
                throw DatabasePackageException("ملف المعاينة المؤقت للاستيراد لم يعد متاحاً أو غير صالح.")
            }

            DatabaseMigrationFileSupport.deleteSqliteSidecars(tempEncryptedDb, deleteBaseFile = true)
            onProgress?.invoke(0.08f, "جاري تجهيز مفتاح التشفير المحلي...")
            dek = keyProvider.getOrCreateDatabaseKey()
            rawHexBytes = AppDatabaseKeyManager.formatSqlCipherRawHexKeyBytes(dek)

            onProgress?.invoke(0.15f, "جاري إعادة بناء وتشفير قاعدة البيانات...")
            buildEncryptedDatabaseFromPlainSnapshot(
                plainSnapshot = preview.plainSnapshotFile,
                tempEncryptedDb = tempEncryptedDb,
                rawHexBytes = rawHexBytes,
                onProgress = onProgress
            )

            onProgress?.invoke(0.84f, "جاري الفحص السريع والتحقق من FTS5...")
            verifyEncryptedImportedDatabase(
                encryptedDbFile = tempEncryptedDb,
                rawHexBytes = rawHexBytes,
                expectedWorkspaces = preview.workspacesCount,
                expectedFiles = preview.filesCount,
                expectedSegments = preview.segmentsCount
            )

            onProgress?.invoke(0.94f, "جاري اعتماد القاعدة الجديدة مع نسخة تراجع أمان...")
            dbHelper.replaceEncryptedDatabaseAtomically(tempEncryptedDb)

            onProgress?.invoke(1.0f, "تم استيراد قاعدة البيانات المشفّرة بنجاح.")
            return DatabaseImportOutcome(
                workspacesCount = preview.workspacesCount,
                filesCount = preview.filesCount,
                segmentsCount = preview.segmentsCount,
                deletedWorkspaceIds = preview.deletedWorkspaceIds,
                activeWorkspaceId = preview.activeWorkspaceId
            )
        } catch (t: Throwable) {
            DatabaseMigrationFileSupport.deleteSqliteSidecars(tempEncryptedDb, deleteBaseFile = true)
            if (t is DatabasePackageException) throw t
            throw DatabasePackageException("تعذّر استيراد قاعدة البيانات: ${t.localizedMessage ?: t.message}", cause = t)
        } finally {
            dek?.let { Arrays.fill(it, 0) }
            rawHexBytes?.let { Arrays.fill(it, 0) }
            DatabaseMigrationFileSupport.deleteSqliteSidecars(tempEncryptedDb, deleteBaseFile = true)
            cancelPreparedImport(preview)
            DatabaseTransferTempCleaner.cleanupTransferCache(appContext.cacheDir)
        }
    }

    private fun createPortablePlainSnapshot(
        appContext: Context,
        dbHelper: SearchDatabaseHelper,
        targetPlainFile: File,
        deletedWorkspaceIds: Set<String>,
        activeWorkspaceId: String?,
        onProgress: ((Float, String) -> Unit)?
    ) {
        dbHelper.exportPortableSnapshotToPlainFile(
            targetPlainFile = targetPlainFile,
            deletedWorkspaceIds = deletedWorkspaceIds,
            activeWorkspaceId = activeWorkspaceId,
            onProgress = onProgress
        )
    }

    private data class SnapshotInspectionStats(
        val workspacesCount: Int,
        val filesCount: Int,
        val segmentsCount: Int,
        val deletedWorkspaceIds: Set<String>,
        val activeWorkspaceId: String?,
        val sourcePlatform: String,
        val exportedAtMs: Long
    )

    private fun inspectAndValidatePlainSnapshot(plainSnapshot: File): SnapshotInspectionStats {
        if (!DatabaseMigrationFileSupport.isPlaintextSqliteDatabase(plainSnapshot)) {
            throw DatabasePackageException("الملف المفكوك ليس قاعدة بيانات SQLite صالحة.")
        }
        AppDatabaseMigration.ensureNativeLoaded()
        val db = CipherSQLiteDatabase.openDatabase(
            plainSnapshot.absolutePath,
            ByteArray(0),
            null,
            CipherSQLiteDatabase.OPEN_READONLY,
            null,
            null
        )
        return try {
            val quickCheck = db.rawQuery("PRAGMA quick_check;", null).use { c ->
                if (c.moveToFirst()) c.getString(0).orEmpty() else ""
            }
            if (!quickCheck.equals("ok", ignoreCase = true)) {
                throw DatabasePackageException("فشل الفحص السريع لسلامة قاعدة البيانات المستوردة: $quickCheck")
            }

            val existingTables = mutableSetOf<String>()
            db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c ->
                while (c.moveToNext()) {
                    c.getString(0)?.let { existingTables.add(it) }
                }
            }
            val ftsSql = db.rawQuery(
                "SELECT sql FROM sqlite_master WHERE type='table' AND name='${SearchDatabaseHelper.TABLE_FTS}'",
                null
            ).use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
            val ftsCols = mutableSetOf<String>()
            db.rawQuery("PRAGMA table_info(${SearchDatabaseHelper.TABLE_FTS})", null).use { c ->
                val nameIdx = c.getColumnIndex("name")
                while (c.moveToNext()) {
                    if (nameIdx >= 0) ftsCols.add(c.getString(nameIdx).orEmpty().lowercase())
                }
            }
            DatabaseTransferTempCleaner.validateCoreTablesAndFts5Schema(
                existingTables = existingTables,
                ftsMasterSql = ftsSql,
                ftsColumns = ftsCols
            )

            // Quick FTS5 operational probe query
            db.rawQuery(
                "SELECT COUNT(*) FROM ${SearchDatabaseHelper.TABLE_FTS} WHERE ${SearchDatabaseHelper.TABLE_FTS} MATCH 'probe'",
                null
            ).use { it.moveToFirst() }

            val wsCount = queryIntScalar(db, "SELECT COUNT(*) FROM ${SearchDatabaseHelper.TABLE_WORKSPACES}")
            val filesCount = queryIntScalar(db, "SELECT COUNT(*) FROM ${SearchDatabaseHelper.TABLE_FILES}")
            val segmentsCount = queryIntScalar(db, "SELECT COUNT(*) FROM ${SearchDatabaseHelper.TABLE_FTS}")

            var deletedIds = emptySet<String>()
            var activeWsId: String? = null
            var sourcePlatform = "unknown"
            var exportedAt = 0L

            if (TABLE_EXPORT_META in existingTables) {
                db.rawQuery("SELECT key, value FROM $TABLE_EXPORT_META", null).use { c ->
                    while (c.moveToNext()) {
                        val k = c.getString(0).orEmpty()
                        val v = c.getString(1).orEmpty()
                        when (k) {
                            "deleted_workspace_ids" -> {
                                deletedIds = v.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                            }
                            "active_workspace_id" -> activeWsId = v.takeIf { it.isNotBlank() }
                            "source_platform" -> sourcePlatform = v.ifBlank { "unknown" }
                            "exported_at" -> exportedAt = v.toLongOrNull() ?: 0L
                        }
                    }
                }
            }

            SnapshotInspectionStats(
                workspacesCount = wsCount,
                filesCount = filesCount,
                segmentsCount = segmentsCount,
                deletedWorkspaceIds = deletedIds,
                activeWorkspaceId = activeWsId,
                sourcePlatform = sourcePlatform,
                exportedAtMs = exportedAt
            )
        } finally {
            db.close()
        }
    }

    private fun buildEncryptedDatabaseFromPlainSnapshot(
        plainSnapshot: File,
        tempEncryptedDb: File,
        rawHexBytes: ByteArray,
        onProgress: ((Float, String) -> Unit)?
    ) {
        val encDb = CipherSQLiteDatabase.openOrCreateDatabase(
            tempEncryptedDb,
            rawHexBytes,
            null,
            null,
            null
        )
        try {
            encDb.rawExecSQL("PRAGMA busy_timeout=5000;")
            encDb.rawExecSQL("PRAGMA temp_store=MEMORY;")

            val escapedPlain = plainSnapshot.absolutePath.replace("'", "''")
            encDb.rawExecSQL("ATTACH DATABASE '$escapedPlain' AS src KEY '';")
            try {
                encDb.beginTransactionNonExclusive()
                try {
                    encDb.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS ${SearchDatabaseHelper.TABLE_WORKSPACES} (
                            ${SearchDatabaseHelper.COL_WS_ID} TEXT PRIMARY KEY,
                            ${SearchDatabaseHelper.COL_WS_NAME} TEXT NOT NULL,
                            ${SearchDatabaseHelper.COL_WS_URI} TEXT UNIQUE NOT NULL,
                            ${SearchDatabaseHelper.COL_WS_ADDED_AT} INTEGER NOT NULL
                        );
                        """.trimIndent()
                    )
                    encDb.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS ${SearchDatabaseHelper.TABLE_FILES} (
                            ${SearchDatabaseHelper.COL_FILE_URI} TEXT PRIMARY KEY,
                            ${SearchDatabaseHelper.COL_FILE_WS_ID} TEXT NOT NULL,
                            ${SearchDatabaseHelper.COL_FILE_NAME} TEXT NOT NULL,
                            ${SearchDatabaseHelper.COL_MIME_TYPE} TEXT,
                            ${SearchDatabaseHelper.COL_FILE_SIZE} INTEGER NOT NULL,
                            ${SearchDatabaseHelper.COL_LAST_MODIFIED} INTEGER NOT NULL,
                            ${SearchDatabaseHelper.COL_INDEXED_AT} INTEGER NOT NULL
                        );
                        """.trimIndent()
                    )
                    encDb.execSQL("CREATE INDEX IF NOT EXISTS idx_files_ws ON ${SearchDatabaseHelper.TABLE_FILES} (${SearchDatabaseHelper.COL_FILE_WS_ID});")
                    encDb.execSQL("CREATE INDEX IF NOT EXISTS idx_files_uri ON ${SearchDatabaseHelper.TABLE_FILES} (${SearchDatabaseHelper.COL_FILE_URI});")
                    encDb.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS ${SearchDatabaseHelper.TABLE_SHEET_HEADERS} (
                            ${SearchDatabaseHelper.COL_SH_FILE_URI} TEXT NOT NULL,
                            ${SearchDatabaseHelper.COL_SH_SHEET_NAME} TEXT NOT NULL,
                            ${SearchDatabaseHelper.COL_SH_HEADERS_TEXT} TEXT,
                            PRIMARY KEY (${SearchDatabaseHelper.COL_SH_FILE_URI}, ${SearchDatabaseHelper.COL_SH_SHEET_NAME})
                        );
                        """.trimIndent()
                    )
                    encDb.execSQL(
                        """
                        CREATE VIRTUAL TABLE IF NOT EXISTS ${SearchDatabaseHelper.TABLE_FTS} USING fts5(
                            ${SearchDatabaseHelper.FTS_COL_WS_ID} UNINDEXED,
                            ${SearchDatabaseHelper.FTS_COL_URI} UNINDEXED,
                            ${SearchDatabaseHelper.FTS_COL_NAME},
                            ${SearchDatabaseHelper.FTS_COL_LOCATION} UNINDEXED,
                            ${SearchDatabaseHelper.FTS_COL_CONTENT} UNINDEXED,
                            ${SearchDatabaseHelper.FTS_COL_NORMALIZED},
                            tokenize = 'unicode61'
                        );
                        """.trimIndent()
                    )

                    val srcWsCols = readPragmaColumnNames(encDb, "PRAGMA src.table_info(${SearchDatabaseHelper.TABLE_WORKSPACES})")
                    val srcWsUriCol = when {
                        SearchDatabaseHelper.COL_WS_URI in srcWsCols -> SearchDatabaseHelper.COL_WS_URI
                        "path" in srcWsCols -> "path"
                        else -> throw DatabasePackageException("جدول المجلدات في النسخة المستوردة يفتقد عمود المسار.")
                    }

                    encDb.execSQL(
                        """
                        INSERT INTO main.${SearchDatabaseHelper.TABLE_WORKSPACES}
                            (${SearchDatabaseHelper.COL_WS_ID}, ${SearchDatabaseHelper.COL_WS_NAME}, ${SearchDatabaseHelper.COL_WS_URI}, ${SearchDatabaseHelper.COL_WS_ADDED_AT})
                        SELECT
                            ${SearchDatabaseHelper.COL_WS_ID}, ${SearchDatabaseHelper.COL_WS_NAME}, $srcWsUriCol, ${SearchDatabaseHelper.COL_WS_ADDED_AT}
                        FROM src.${SearchDatabaseHelper.TABLE_WORKSPACES};
                        """.trimIndent()
                    )

                    val srcFileCols = readPragmaColumnNames(encDb, "PRAGMA src.table_info(${SearchDatabaseHelper.TABLE_FILES})")
                    val copyFileCols = listOf(
                        SearchDatabaseHelper.COL_FILE_URI,
                        SearchDatabaseHelper.COL_FILE_WS_ID,
                        SearchDatabaseHelper.COL_FILE_NAME,
                        SearchDatabaseHelper.COL_MIME_TYPE,
                        SearchDatabaseHelper.COL_FILE_SIZE,
                        SearchDatabaseHelper.COL_LAST_MODIFIED,
                        SearchDatabaseHelper.COL_INDEXED_AT
                    ).filter { it.lowercase() in srcFileCols }
                    if (copyFileCols.isNotEmpty()) {
                        val colList = copyFileCols.joinToString(", ")
                        encDb.execSQL(
                            "INSERT INTO main.${SearchDatabaseHelper.TABLE_FILES} ($colList) SELECT $colList FROM src.${SearchDatabaseHelper.TABLE_FILES};"
                        )
                    }

                    encDb.execSQL(
                        """
                        INSERT INTO main.${SearchDatabaseHelper.TABLE_SHEET_HEADERS}
                            (${SearchDatabaseHelper.COL_SH_FILE_URI}, ${SearchDatabaseHelper.COL_SH_SHEET_NAME}, ${SearchDatabaseHelper.COL_SH_HEADERS_TEXT})
                        SELECT
                            ${SearchDatabaseHelper.COL_SH_FILE_URI}, ${SearchDatabaseHelper.COL_SH_SHEET_NAME}, ${SearchDatabaseHelper.COL_SH_HEADERS_TEXT}
                        FROM src.${SearchDatabaseHelper.TABLE_SHEET_HEADERS};
                        """.trimIndent()
                    )

                    val totalFtsRows = queryIntScalar(encDb, "SELECT COUNT(*) FROM src.${SearchDatabaseHelper.TABLE_FTS}")
                    val ftsCols = "${SearchDatabaseHelper.FTS_COL_WS_ID}, ${SearchDatabaseHelper.FTS_COL_URI}, ${SearchDatabaseHelper.FTS_COL_NAME}, ${SearchDatabaseHelper.FTS_COL_LOCATION}, ${SearchDatabaseHelper.FTS_COL_CONTENT}, ${SearchDatabaseHelper.FTS_COL_NORMALIZED}"
                    copyFtsInBatches(
                        totalRows = totalFtsRows,
                        rangeQuery = { hasLast, lastId ->
                            val sql = if (!hasLast) {
                                "SELECT MIN(rowid), MAX(rowid), COUNT(*) FROM (SELECT rowid FROM src.${SearchDatabaseHelper.TABLE_FTS} ORDER BY rowid ASC LIMIT $FTS_BATCH_SIZE)"
                            } else {
                                "SELECT MIN(rowid), MAX(rowid), COUNT(*) FROM (SELECT rowid FROM src.${SearchDatabaseHelper.TABLE_FTS} WHERE rowid > ? ORDER BY rowid ASC LIMIT $FTS_BATCH_SIZE)"
                            }
                            val args = if (!hasLast) null else arrayOf(lastId.toString())
                            encDb.rawQuery(sql, args).use { c ->
                                if (c.moveToFirst() && !c.isNull(0)) {
                                    Triple(c.getLong(0), c.getLong(1), c.getInt(2))
                                } else {
                                    null
                                }
                            }
                        },
                        copyRange = { minId, maxId ->
                            encDb.execSQL(
                                "INSERT INTO main.${SearchDatabaseHelper.TABLE_FTS} (rowid, $ftsCols) SELECT rowid, $ftsCols FROM src.${SearchDatabaseHelper.TABLE_FTS} WHERE rowid >= ? AND rowid <= ? ORDER BY rowid ASC;",
                                arrayOf<Any>(minId, maxId)
                            )
                        },
                        onBatchProgress = { ratio ->
                            onProgress?.invoke(0.25f + 0.55f * ratio, "جاري استيراد وتشفير فهرس البحث...")
                        }
                    )

                    encDb.setTransactionSuccessful()
                } finally {
                    encDb.endTransaction()
                }
            } finally {
                try {
                    encDb.rawExecSQL("DETACH DATABASE src;")
                } catch (_: Throwable) {
                }
            }
            encDb.version = SearchDatabaseHelper.DATABASE_VERSION
        } finally {
            encDb.close()
        }
    }

    private fun verifyEncryptedImportedDatabase(
        encryptedDbFile: File,
        rawHexBytes: ByteArray,
        expectedWorkspaces: Int,
        expectedFiles: Int,
        expectedSegments: Int
    ) {
        if (!encryptedDbFile.exists() || encryptedDbFile.length() == 0L) {
            throw DatabasePackageException("ملف قاعدة البيانات المشفّرة المؤقت غير موجود.")
        }
        if (DatabaseMigrationFileSupport.isPlaintextSqliteDatabase(encryptedDbFile)) {
            throw DatabasePackageException("تحذير أمني: القاعدة المستوردة لا تزال غير مشفّرة.")
        }
        val db = CipherSQLiteDatabase.openDatabase(
            encryptedDbFile.absolutePath,
            rawHexBytes,
            null,
            CipherSQLiteDatabase.OPEN_READONLY,
            null,
            null
        )
        try {
            val quickCheck = db.rawQuery("PRAGMA quick_check;", null).use { c ->
                if (c.moveToFirst()) c.getString(0).orEmpty() else ""
            }
            if (!quickCheck.equals("ok", ignoreCase = true)) {
                throw DatabasePackageException("فشل الفحص السريع بعد تشفير القاعدة المستوردة: $quickCheck")
            }

            val existingTables = mutableSetOf<String>()
            db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c ->
                while (c.moveToNext()) {
                    c.getString(0)?.let { existingTables.add(it) }
                }
            }
            val ftsSql = db.rawQuery(
                "SELECT sql FROM sqlite_master WHERE type='table' AND name='${SearchDatabaseHelper.TABLE_FTS}'",
                null
            ).use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
            val ftsCols = readPragmaColumnNames(db, "PRAGMA table_info(${SearchDatabaseHelper.TABLE_FTS})")
            DatabaseTransferTempCleaner.validateCoreTablesAndFts5Schema(
                existingTables = existingTables,
                ftsMasterSql = ftsSql,
                ftsColumns = ftsCols
            )

            db.rawQuery(
                "SELECT COUNT(*) FROM ${SearchDatabaseHelper.TABLE_FTS} WHERE ${SearchDatabaseHelper.TABLE_FTS} MATCH 'probe'",
                null
            ).use { it.moveToFirst() }

            val actualWs = queryIntScalar(db, "SELECT COUNT(*) FROM ${SearchDatabaseHelper.TABLE_WORKSPACES}")
            val actualFiles = queryIntScalar(db, "SELECT COUNT(*) FROM ${SearchDatabaseHelper.TABLE_FILES}")
            val actualSegments = queryIntScalar(db, "SELECT COUNT(*) FROM ${SearchDatabaseHelper.TABLE_FTS}")
            if (actualWs != expectedWorkspaces || actualFiles != expectedFiles || actualSegments != expectedSegments) {
                throw DatabasePackageException("عدم تطابق عدد السجلات بعد تشفير القاعدة المستوردة.")
            }
        } finally {
            db.close()
        }
    }

    private fun copyFtsInBatches(
        totalRows: Int,
        rangeQuery: (hasLast: Boolean, lastId: Long) -> Triple<Long, Long, Int>?,
        copyRange: (minId: Long, maxId: Long) -> Unit,
        onBatchProgress: (Float) -> Unit
    ) {
        if (totalRows <= 0) {
            onBatchProgress(1f)
            return
        }
        var lastRowId = 0L
        var hasLastRowId = false
        var copied = 0
        while (true) {
            val range = rangeQuery(hasLastRowId, lastRowId) ?: break
            val (minId, maxId, count) = range
            if (count <= 0) break
            copyRange(minId, maxId)
            copied += count
            lastRowId = maxId
            hasLastRowId = true
            onBatchProgress((copied.toFloat() / totalRows.toFloat()).coerceIn(0f, 1f))
        }
    }

    private fun queryIntScalar(db: CipherSQLiteDatabase, sql: String): Int {
        return db.rawQuery(sql, null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    private fun readPragmaColumnNames(db: CipherSQLiteDatabase, pragmaSql: String): Set<String> {
        val cols = mutableSetOf<String>()
        db.rawQuery(pragmaSql, null).use { c ->
            val idx = c.getColumnIndex("name")
            while (c.moveToNext()) {
                if (idx >= 0) cols.add(c.getString(idx).orEmpty().lowercase())
            }
        }
        return cols
    }
}
