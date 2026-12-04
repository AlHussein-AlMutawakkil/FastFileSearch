package com.example.fastfilesearch.database

import android.database.sqlite.SQLiteDatabase as FrameworkSQLiteDatabase
import net.zetetic.database.sqlcipher.SQLiteDatabase as CipherSQLiteDatabase
import java.io.File
import java.io.FileInputStream
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Arrays
import java.util.concurrent.atomic.AtomicBoolean

data class DatabaseInitProgress(
    val message: String,
    val detail: String = "",
    val fraction: Float? = null
)

/**
 * Pure JVM-testable file-level helpers for plaintext SQLite header detection and atomic swap.
 */
object DatabaseMigrationFileSupport {

    private val SQLITE_PLAINTEXT_HEADER: ByteArray =
        "SQLite format 3\u0000".toByteArray(StandardCharsets.US_ASCII)

    fun isPlaintextSqliteDatabase(dbFile: File): Boolean {
        if (!dbFile.exists() || !dbFile.isFile || dbFile.length() < SQLITE_PLAINTEXT_HEADER.size) {
            return false
        }
        val header = ByteArray(SQLITE_PLAINTEXT_HEADER.size)
        return try {
            FileInputStream(dbFile).use { fis ->
                var totalRead = 0
                while (totalRead < header.size) {
                    val read = fis.read(header, totalRead, header.size - totalRead)
                    if (read <= 0) break
                    totalRead += read
                }
                totalRead == header.size && header.contentEquals(SQLITE_PLAINTEXT_HEADER)
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun moveAtomically(source: File, target: File) {
        try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    fun deleteSqliteSidecars(baseFile: File, deleteBaseFile: Boolean) {
        val dir = baseFile.parentFile
        if (deleteBaseFile) {
            baseFile.delete()
        }
        File(dir, "${baseFile.name}-wal").delete()
        File(dir, "${baseFile.name}-shm").delete()
        File(dir, "${baseFile.name}-journal").delete()
    }

    fun runAtomicReplacementMigration(
        dbFile: File,
        beforeReplaceHook: ((File) -> Unit)? = null,
        produceEncryptedTemp: (File) -> Unit
    ) {
        val parentDir = dbFile.parentFile ?: File(".")
        val tempEncryptedFile = File(parentDir, "${dbFile.name}.encrypting.tmp")
        deleteSqliteSidecars(tempEncryptedFile, deleteBaseFile = true)

        try {
            produceEncryptedTemp(tempEncryptedFile)
            if (!tempEncryptedFile.exists() || tempEncryptedFile.length() == 0L) {
                throw AppDatabaseEncryptionException("ملف قاعدة البيانات المؤقت المشفّر فارغ أو مفقود.")
            }
            if (isPlaintextSqliteDatabase(tempEncryptedFile)) {
                throw AppDatabaseEncryptionException("تحذير أمني: القاعدة المؤقتة لا تزال تحمل ترويسة غير مشفّرة.")
            }
            beforeReplaceHook?.invoke(tempEncryptedFile)
            moveAtomically(tempEncryptedFile, dbFile)
            deleteSqliteSidecars(dbFile, deleteBaseFile = false)
            deleteSqliteSidecars(tempEncryptedFile, deleteBaseFile = true)
        } catch (t: Throwable) {
            deleteSqliteSidecars(tempEncryptedFile, deleteBaseFile = true)
            if (t is AppDatabaseEncryptionException) throw t
            throw AppDatabaseEncryptionException(
                "تعذّر ترحيل قاعدة بيانات الفهرس الحالية إلى الصيغة المشفّرة. تم الإبقاء على بياناتك الأصلية سليمة دون تعديل: ${t.message}",
                t
            )
        }
    }
}

/**
 * Silent zero-data-loss migration from unencrypted Android SQLite databases (WAL/DELETE, FTS4/FTS5)
 * to SQLCipher v4 AES-256 + FTS5 via transactional `ATTACH DATABASE ... AS plain KEY ''` copy,
 * emitting live batched progress updates without blocking the UI thread.
 */
object AppDatabaseMigration {

    private val nativeLoaded = AtomicBoolean(false)
    private const val FTS_BATCH_SIZE = 2500

    fun ensureNativeLoaded() {
        if (nativeLoaded.compareAndSet(false, true)) {
            try {
                System.loadLibrary("sqlcipher")
            } catch (t: Throwable) {
                nativeLoaded.set(false)
                throw AppDatabaseEncryptionException("تعذّر تحميل مكتبة التشفير الأصلية (SQLCipher): ${t.message}", t)
            }
        }
    }

    fun migratePlaintextToEncryptedIfNeeded(
        dbFile: File,
        dek: ByteArray,
        beforeReplaceHook: ((File) -> Unit)? = null,
        onProgress: ((DatabaseInitProgress) -> Unit)? = null
    ) {
        ensureNativeLoaded()
        if (dbFile.exists() && dbFile.isFile && dbFile.length() == 0L) {
            dbFile.delete()
            return
        }
        if (!DatabaseMigrationFileSupport.isPlaintextSqliteDatabase(dbFile)) {
            return
        }

        val rawHexBytes = AppDatabaseKeyManager.formatSqlCipherRawHexKeyBytes(dek)
        try {
            DatabaseMigrationFileSupport.runAtomicReplacementMigration(
                dbFile = dbFile,
                beforeReplaceHook = beforeReplaceHook
            ) { tempEncryptedFile ->
                onProgress?.invoke(
                    DatabaseInitProgress(
                        message = "جاري تجهيز قاعدة البيانات للترحيل...",
                        detail = "تفريغ سجلات WAL وقراءة الفهرس الحالي",
                        fraction = 0.12f
                    )
                )
                val snapshot = checkpointAndInspectPlaintextSource(dbFile)

                onProgress?.invoke(
                    DatabaseInitProgress(
                        message = "جاري إنشاء القاعدة المشفّرة ونقل البيانات...",
                        detail = "تهيئة التشفير AES-256",
                        fraction = 0.25f
                    )
                )
                copyPlaintextTransactionallyToEncrypted(dbFile, tempEncryptedFile, rawHexBytes, snapshot, onProgress)

                onProgress?.invoke(
                    DatabaseInitProgress(
                        message = "جاري التحقق من سلامة القاعدة المشفّرة...",
                        detail = "فحص التكامل وتطابق عدد السجلات",
                        fraction = 0.85f
                    )
                )
                verifyMigratedEncryptedDatabase(tempEncryptedFile, rawHexBytes, snapshot)

                onProgress?.invoke(
                    DatabaseInitProgress(
                        message = "جاري اعتماد القاعدة المشفّرة...",
                        detail = "إتمام التبديل الآمن",
                        fraction = 0.96f
                    )
                )
            }
        } finally {
            Arrays.fill(rawHexBytes, 0)
        }
    }

    private data class PlaintextSnapshot(
        val tableCounts: Map<String, Int>,
        val ftsColumns: Set<String>,
        val indexedFileColumns: Set<String>,
        val userVersion: Int
    )

    private fun checkpointAndInspectPlaintextSource(plainDbFile: File): PlaintextSnapshot {
        var fwThrowable: Throwable? = null
        try {
            val fwDb = FrameworkSQLiteDatabase.openDatabase(
                plainDbFile.absolutePath,
                null,
                FrameworkSQLiteDatabase.OPEN_READWRITE
            )
            try {
                try {
                    fwDb.disableWriteAheadLogging()
                } catch (_: Throwable) {
                }
                fwDb.rawQuery("PRAGMA busy_timeout=5000;", null).use { it.moveToFirst() }
                fwDb.rawQuery("PRAGMA wal_checkpoint(TRUNCATE);", null).use { it.moveToFirst() }
                try {
                    fwDb.rawQuery("PRAGMA journal_mode=DELETE;", null).use { it.moveToFirst() }
                } catch (_: Throwable) {
                }
                return readSnapshotFromQueries(
                    readUserVersion = { fwDb.version },
                    queryCursor = { sql -> fwDb.rawQuery(sql, null) }
                )
            } finally {
                fwDb.close()
            }
        } catch (t: Throwable) {
            fwThrowable = t
        }

        val plainCipherDb = CipherSQLiteDatabase.openDatabase(
            plainDbFile.absolutePath,
            ByteArray(0),
            null,
            CipherSQLiteDatabase.OPEN_READWRITE,
            null,
            null
        )
        return try {
            plainCipherDb.rawQuery("PRAGMA busy_timeout=5000;", null).use { it.moveToFirst() }
            plainCipherDb.rawQuery("PRAGMA wal_checkpoint(TRUNCATE);", null).use { it.moveToFirst() }
            plainCipherDb.rawQuery("PRAGMA journal_mode=DELETE;", null).use { it.moveToFirst() }
            readSnapshotFromQueries(
                readUserVersion = { plainCipherDb.version },
                queryCursor = { sql -> plainCipherDb.rawQuery(sql, null) }
            )
        } catch (t: Throwable) {
            fwThrowable?.let { t.addSuppressed(it) }
            throw t
        } finally {
            plainCipherDb.close()
        }
    }

    private fun readSnapshotFromQueries(
        readUserVersion: () -> Int,
        queryCursor: (String) -> android.database.Cursor
    ): PlaintextSnapshot {
        val targetTables = listOf(
            SearchDatabaseHelper.TABLE_WORKSPACES,
            SearchDatabaseHelper.TABLE_FILES,
            SearchDatabaseHelper.TABLE_SHEET_HEADERS,
            SearchDatabaseHelper.TABLE_FTS
        )
        val existingTables = mutableSetOf<String>()
        queryCursor("SELECT name FROM sqlite_master WHERE type='table'").use { c ->
            while (c.moveToNext()) {
                val name = c.getString(0) ?: continue
                if (name in targetTables) {
                    existingTables.add(name)
                }
            }
        }

        val counts = linkedMapOf<String, Int>()
        for (table in targetTables) {
            if (table in existingTables) {
                queryCursor("SELECT COUNT(*) FROM $table").use { c ->
                    counts[table] = if (c.moveToFirst()) c.getInt(0) else 0
                }
            }
        }

        val ftsColumns = mutableSetOf<String>()
        if (SearchDatabaseHelper.TABLE_FTS in existingTables) {
            queryCursor("PRAGMA table_info(${SearchDatabaseHelper.TABLE_FTS})").use { c ->
                val nameIdx = c.getColumnIndex("name")
                while (c.moveToNext()) {
                    if (nameIdx >= 0) {
                        ftsColumns.add(c.getString(nameIdx).lowercase())
                    }
                }
            }
        }

        val fileColumns = mutableSetOf<String>()
        if (SearchDatabaseHelper.TABLE_FILES in existingTables) {
            queryCursor("PRAGMA table_info(${SearchDatabaseHelper.TABLE_FILES})").use { c ->
                val nameIdx = c.getColumnIndex("name")
                while (c.moveToNext()) {
                    if (nameIdx >= 0) {
                        fileColumns.add(c.getString(nameIdx).lowercase())
                    }
                }
            }
        }

        return PlaintextSnapshot(
            tableCounts = counts,
            ftsColumns = ftsColumns,
            indexedFileColumns = fileColumns,
            userVersion = readUserVersion()
        )
    }

    private fun copyPlaintextTransactionallyToEncrypted(
        plainDbFile: File,
        tempEncryptedFile: File,
        rawHexBytes: ByteArray,
        snapshot: PlaintextSnapshot,
        onProgress: ((DatabaseInitProgress) -> Unit)?
    ) {
        val encDb = CipherSQLiteDatabase.openOrCreateDatabase(
            tempEncryptedFile,
            rawHexBytes,
            null,
            null,
            null
        )
        try {
            encDb.rawExecSQL("PRAGMA busy_timeout=5000;")
            encDb.rawExecSQL("PRAGMA temp_store=MEMORY;")

            val escapedPlainPath = plainDbFile.absolutePath.replace("'", "''")
            encDb.rawExecSQL("ATTACH DATABASE '$escapedPlainPath' AS plain KEY '';")

            try {
                encDb.beginTransaction()
                try {
                    createEncryptedTargetSchema(encDb)
                    copyTablesTransactionally(encDb, snapshot, onProgress)
                    encDb.setTransactionSuccessful()
                } finally {
                    encDb.endTransaction()
                }
            } finally {
                try {
                    encDb.rawExecSQL("DETACH DATABASE plain;")
                } catch (_: Throwable) {
                }
            }

            if (snapshot.userVersion > 0) {
                encDb.version = snapshot.userVersion
            }
        } finally {
            encDb.close()
        }
    }

    private fun createEncryptedTargetSchema(encDb: CipherSQLiteDatabase) {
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
        encDb.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_files_ws ON ${SearchDatabaseHelper.TABLE_FILES} (${SearchDatabaseHelper.COL_FILE_WS_ID});"
        )
        encDb.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_files_uri ON ${SearchDatabaseHelper.TABLE_FILES} (${SearchDatabaseHelper.COL_FILE_URI});"
        )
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
    }

    private fun copyTablesTransactionally(
        encDb: CipherSQLiteDatabase,
        snapshot: PlaintextSnapshot,
        onProgress: ((DatabaseInitProgress) -> Unit)?
    ) {
        if (SearchDatabaseHelper.TABLE_WORKSPACES in snapshot.tableCounts) {
            onProgress?.invoke(
                DatabaseInitProgress(
                    message = "نقل وتشفير المجلدات...",
                    detail = "${snapshot.tableCounts[SearchDatabaseHelper.TABLE_WORKSPACES]} مجلد",
                    fraction = 0.30f
                )
            )
            encDb.execSQL(
                """
                INSERT INTO main.${SearchDatabaseHelper.TABLE_WORKSPACES}
                    (${SearchDatabaseHelper.COL_WS_ID}, ${SearchDatabaseHelper.COL_WS_NAME}, ${SearchDatabaseHelper.COL_WS_URI}, ${SearchDatabaseHelper.COL_WS_ADDED_AT})
                SELECT
                    ${SearchDatabaseHelper.COL_WS_ID}, ${SearchDatabaseHelper.COL_WS_NAME}, ${SearchDatabaseHelper.COL_WS_URI}, ${SearchDatabaseHelper.COL_WS_ADDED_AT}
                FROM plain.${SearchDatabaseHelper.TABLE_WORKSPACES};
                """.trimIndent()
            )
        }

        if (SearchDatabaseHelper.TABLE_FILES in snapshot.tableCounts) {
            onProgress?.invoke(
                DatabaseInitProgress(
                    message = "نقل وتشفير سجلات الملفات...",
                    detail = "${snapshot.tableCounts[SearchDatabaseHelper.TABLE_FILES]} ملف",
                    fraction = 0.38f
                )
            )
            val cols = listOf(
                SearchDatabaseHelper.COL_FILE_URI,
                SearchDatabaseHelper.COL_FILE_WS_ID,
                SearchDatabaseHelper.COL_FILE_NAME,
                SearchDatabaseHelper.COL_MIME_TYPE,
                SearchDatabaseHelper.COL_FILE_SIZE,
                SearchDatabaseHelper.COL_LAST_MODIFIED,
                SearchDatabaseHelper.COL_INDEXED_AT
            ).filter { it.lowercase() in snapshot.indexedFileColumns }
            if (cols.isNotEmpty()) {
                val colList = cols.joinToString(", ")
                encDb.execSQL(
                    "INSERT INTO main.${SearchDatabaseHelper.TABLE_FILES} ($colList) SELECT $colList FROM plain.${SearchDatabaseHelper.TABLE_FILES};"
                )
            }
        }

        if (SearchDatabaseHelper.TABLE_SHEET_HEADERS in snapshot.tableCounts) {
            encDb.execSQL(
                """
                INSERT INTO main.${SearchDatabaseHelper.TABLE_SHEET_HEADERS}
                    (${SearchDatabaseHelper.COL_SH_FILE_URI}, ${SearchDatabaseHelper.COL_SH_SHEET_NAME}, ${SearchDatabaseHelper.COL_SH_HEADERS_TEXT})
                SELECT
                    ${SearchDatabaseHelper.COL_SH_FILE_URI}, ${SearchDatabaseHelper.COL_SH_SHEET_NAME}, ${SearchDatabaseHelper.COL_SH_HEADERS_TEXT}
                FROM plain.${SearchDatabaseHelper.TABLE_SHEET_HEADERS};
                """.trimIndent()
            )
        }

        if (SearchDatabaseHelper.TABLE_FTS in snapshot.tableCounts) {
            val totalFtsRows = snapshot.tableCounts[SearchDatabaseHelper.TABLE_FTS] ?: 0
            val wsExpr = if (SearchDatabaseHelper.FTS_COL_WS_ID in snapshot.ftsColumns) SearchDatabaseHelper.FTS_COL_WS_ID else "''"
            val uriExpr = if (SearchDatabaseHelper.FTS_COL_URI in snapshot.ftsColumns) SearchDatabaseHelper.FTS_COL_URI else "''"
            val nameExpr = if (SearchDatabaseHelper.FTS_COL_NAME in snapshot.ftsColumns) SearchDatabaseHelper.FTS_COL_NAME else "''"
            val locExpr = if (SearchDatabaseHelper.FTS_COL_LOCATION in snapshot.ftsColumns) SearchDatabaseHelper.FTS_COL_LOCATION else "''"
            val contentExpr = if (SearchDatabaseHelper.FTS_COL_CONTENT in snapshot.ftsColumns) SearchDatabaseHelper.FTS_COL_CONTENT else "''"
            val normExpr = if (SearchDatabaseHelper.FTS_COL_NORMALIZED in snapshot.ftsColumns) SearchDatabaseHelper.FTS_COL_NORMALIZED else contentExpr

            val targetCols = "${SearchDatabaseHelper.FTS_COL_WS_ID}, ${SearchDatabaseHelper.FTS_COL_URI}, ${SearchDatabaseHelper.FTS_COL_NAME}, ${SearchDatabaseHelper.FTS_COL_LOCATION}, ${SearchDatabaseHelper.FTS_COL_CONTENT}, ${SearchDatabaseHelper.FTS_COL_NORMALIZED}"
            val selectCols = "$wsExpr, $uriExpr, $nameExpr, $locExpr, $contentExpr, $normExpr"

            if (totalFtsRows <= FTS_BATCH_SIZE) {
                onProgress?.invoke(
                    DatabaseInitProgress(
                        message = "تشفير وبناء فهرس البحث...",
                        detail = "$totalFtsRows سجل",
                        fraction = 0.65f
                    )
                )
                encDb.execSQL(
                    "INSERT INTO main.${SearchDatabaseHelper.TABLE_FTS} (rowid, $targetCols) SELECT rowid, $selectCols FROM plain.${SearchDatabaseHelper.TABLE_FTS};"
                )
            } else {
                var lastRowId = 0L
                var hasLastRowId = false
                var copied = 0
                while (true) {
                    val rangeSql = if (!hasLastRowId) {
                        "SELECT MIN(rowid), MAX(rowid), COUNT(*) FROM (SELECT rowid FROM plain.${SearchDatabaseHelper.TABLE_FTS} ORDER BY rowid ASC LIMIT $FTS_BATCH_SIZE)"
                    } else {
                        "SELECT MIN(rowid), MAX(rowid), COUNT(*) FROM (SELECT rowid FROM plain.${SearchDatabaseHelper.TABLE_FTS} WHERE rowid > ? ORDER BY rowid ASC LIMIT $FTS_BATCH_SIZE)"
                    }
                    val rangeArgs = if (!hasLastRowId) null else arrayOf(lastRowId.toString())
                    var minId = 0L
                    var maxId = 0L
                    var count = 0
                    encDb.rawQuery(rangeSql, rangeArgs).use { c ->
                        if (c.moveToFirst() && !c.isNull(0)) {
                            minId = c.getLong(0)
                            maxId = c.getLong(1)
                            count = c.getInt(2)
                        }
                    }
                    if (count <= 0) break

                    encDb.execSQL(
                        "INSERT INTO main.${SearchDatabaseHelper.TABLE_FTS} (rowid, $targetCols) SELECT rowid, $selectCols FROM plain.${SearchDatabaseHelper.TABLE_FTS} WHERE rowid >= ? AND rowid <= ? ORDER BY rowid ASC;",
                        arrayOf<Any>(minId, maxId)
                    )
                    copied += count
                    lastRowId = maxId
                    hasLastRowId = true
                    val ratio = (copied.toFloat() / totalFtsRows.toFloat()).coerceIn(0f, 1f)
                    onProgress?.invoke(
                        DatabaseInitProgress(
                            message = "تشفير وبناء فهرس البحث...",
                            detail = "$copied / $totalFtsRows سجل",
                            fraction = 0.42f + 0.40f * ratio
                        )
                    )
                }
            }
        }
    }

    private fun verifyMigratedEncryptedDatabase(
        tempEncryptedFile: File,
        rawHexBytes: ByteArray,
        snapshot: PlaintextSnapshot
    ) {
        if (DatabaseMigrationFileSupport.isPlaintextSqliteDatabase(tempEncryptedFile)) {
            throw AppDatabaseEncryptionException("فشل تشفير ترويسة قاعدة البيانات المؤقتة.")
        }
        val encDb = CipherSQLiteDatabase.openDatabase(
            tempEncryptedFile.absolutePath,
            rawHexBytes,
            null,
            CipherSQLiteDatabase.OPEN_READWRITE,
            null,
            null
        )
        try {
            val integrity = encDb.rawQuery("PRAGMA integrity_check;", null).use { c ->
                if (c.moveToFirst()) c.getString(0) else ""
            }
            if (!integrity.equals("ok", ignoreCase = true)) {
                throw AppDatabaseEncryptionException("فشل فحص سلامة القاعدة المشفّرة: $integrity")
            }

            val actualVersion = encDb.version
            if (actualVersion != snapshot.userVersion) {
                throw AppDatabaseEncryptionException(
                    "عدم تطابق إصدار المخطط بعد الترحيل (المتوقع ${snapshot.userVersion}، الفعلي $actualVersion)."
                )
            }

            for ((table, expected) in snapshot.tableCounts) {
                val actual = encDb.rawQuery("SELECT COUNT(*) FROM $table", null).use { c ->
                    if (c.moveToFirst()) c.getInt(0) else -1
                }
                if (actual != expected) {
                    throw AppDatabaseEncryptionException(
                        "اختلاف عدد السجلات في جدول $table بعد التشفير (المتوقع $expected، الفعلي $actual)."
                    )
                }
            }

            if (SearchDatabaseHelper.TABLE_FTS in snapshot.tableCounts) {
                encDb.rawQuery(
                    "SELECT COUNT(*) FROM ${SearchDatabaseHelper.TABLE_FTS} WHERE ${SearchDatabaseHelper.TABLE_FTS} MATCH 'probe'",
                    null
                ).use { it.moveToFirst() }
            }
        } finally {
            encDb.close()
        }
    }
}
