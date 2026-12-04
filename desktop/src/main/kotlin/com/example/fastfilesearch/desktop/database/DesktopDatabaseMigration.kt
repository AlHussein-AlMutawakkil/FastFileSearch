package com.example.fastfilesearch.desktop.database

import org.sqlite.mc.SQLiteMCSqlCipherConfig
import java.io.File
import java.io.FileInputStream
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.sql.Connection
import java.sql.DriverManager
import java.util.Properties

data class DesktopDatabaseInitProgress(
    val message: String,
    val detail: String = "",
    val fraction: Float? = null
)

/**
 * Handles silent, zero-data-loss migration from unencrypted SQLite desktop databases
 * to mandatory SQLCipher v4 AES-256 encrypted databases while preserving FTS5 virtual tables and indices.
 */
object DesktopDatabaseMigration {

    private val SQLITE_PLAINTEXT_HEADER: ByteArray =
        "SQLite format 3\u0000".toByteArray(StandardCharsets.US_ASCII)
    private const val FTS_BATCH_SIZE = 2500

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

    fun buildEncryptedConnectionProperties(dek: ByteArray): Properties {
        require(dek.size == DesktopDatabaseKeyManager.DEK_SIZE_BYTES) {
            "Expected ${DesktopDatabaseKeyManager.DEK_SIZE_BYTES}-byte DEK"
        }
        return SQLiteMCSqlCipherConfig.getV4Defaults()
            .withHexKey(dek)
            .build()
            .toProperties()
    }

    /**
     * Checks whether [dbFile] starts with the plaintext SQLite header ("SQLite format 3\0").
     * If so:
     * 1) Checkpoints any old -wal into [dbFile].
     * 2) Copies tables, indices, and FTS5 content transactionally into an encrypted temp database.
     * 3) Verifies integrity_check and exact row counts on the reopened encrypted database.
     * 4) Atomically swaps the encrypted database into place and deletes old -wal/-shm sidecars.
     * On any failure before step 4 commits, leaves [dbFile] untouched and throws [DesktopDatabaseEncryptionException].
     */
    fun migratePlaintextToEncryptedIfNeeded(
        dbFile: File,
        dek: ByteArray,
        beforeReplaceHook: ((File) -> Unit)? = null,
        onProgress: ((DesktopDatabaseInitProgress) -> Unit)? = null
    ) {
        if (!isPlaintextSqliteDatabase(dbFile)) {
            return
        }

        Class.forName("org.sqlite.JDBC")
        val parentDir = dbFile.parentFile ?: File(".")
        val tempEncryptedFile = File(parentDir, "${dbFile.name}.encrypting.tmp")
        deleteSqliteSidecars(tempEncryptedFile, deleteBaseFile = true)

        try {
            onProgress?.invoke(
                DesktopDatabaseInitProgress(
                    message = "جاري تجهيز قاعدة البيانات للترحيل...",
                    detail = "تفريغ سجلات WAL وفحص الفهرس الحالي",
                    fraction = 0.12f
                )
            )
            val snapshot = checkpointAndInspectPlaintextSource(dbFile)
            val encProps = buildEncryptedConnectionProperties(dek)

            onProgress?.invoke(
                DesktopDatabaseInitProgress(
                    message = "جاري إنشاء القاعدة المشفّرة ونقل البيانات...",
                    detail = "تهيئة التشفير AES-256",
                    fraction = 0.25f
                )
            )
            DriverManager.getConnection("jdbc:sqlite:${tempEncryptedFile.absolutePath}", encProps).use { encConn ->
                val escapedPlainPath = dbFile.absolutePath.replace("'", "''")
                encConn.createStatement().use { st ->
                    st.execute("PRAGMA temp_store=MEMORY;")
                    st.execute("PRAGMA busy_timeout=5000;")
                    st.execute("ATTACH DATABASE '$escapedPlainPath' AS plain KEY '';")
                }

                try {
                    encConn.autoCommit = false
                    encConn.createStatement().use { st ->
                        createEncryptedSchema(st)
                        copyTablesTransactionally(encConn, st, snapshot, onProgress)
                        if (snapshot.userVersion != 0) {
                            st.execute("PRAGMA user_version = ${snapshot.userVersion};")
                        }
                    }
                    encConn.commit()
                    encConn.autoCommit = true
                } catch (t: Throwable) {
                    try {
                        encConn.rollback()
                    } catch (_: Throwable) {
                    }
                    throw t
                } finally {
                    try {
                        encConn.createStatement().use { it.execute("DETACH DATABASE plain;") }
                    } catch (_: Throwable) {
                    }
                }
            }

            onProgress?.invoke(
                DesktopDatabaseInitProgress(
                    message = "جاري التحقق من سلامة القاعدة المشفّرة...",
                    detail = "فحص التكامل وتطابق عدد السجلات",
                    fraction = 0.85f
                )
            )
            verifyMigratedEncryptedDatabase(tempEncryptedFile, encProps, snapshot)
            beforeReplaceHook?.invoke(tempEncryptedFile)

            onProgress?.invoke(
                DesktopDatabaseInitProgress(
                    message = "جاري اعتماد القاعدة المشفّرة...",
                    detail = "إتمام التبديل الآمن",
                    fraction = 0.96f
                )
            )
            moveAtomically(tempEncryptedFile, dbFile)
            deleteSqliteSidecars(dbFile, deleteBaseFile = false)
            deleteSqliteSidecars(tempEncryptedFile, deleteBaseFile = true)
        } catch (t: Throwable) {
            deleteSqliteSidecars(tempEncryptedFile, deleteBaseFile = true)
            if (t is DesktopDatabaseEncryptionException) throw t
            throw DesktopDatabaseEncryptionException(
                "تعذّر ترحيل قاعدة بيانات الفهرس الحالية إلى الصيغة المشفّرة. تم الإبقاء على ملفك الأصلي سليماً دون تعديل: ${t.message}",
                t
            )
        }
    }

    private data class PlaintextSourceSnapshot(
        val tableCounts: Map<String, Int>,
        val indexedFilesColumns: Set<String>,
        val userVersion: Int
    )

    private fun checkpointAndInspectPlaintextSource(dbFile: File): PlaintextSourceSnapshot {
        DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}").use { plainConn ->
            plainConn.createStatement().use { st ->
                st.execute("PRAGMA busy_timeout=5000;")
                // Flush pending WAL frames cleanly into the main plaintext file first
                st.executeQuery("PRAGMA wal_checkpoint(TRUNCATE);").close()
                st.executeQuery("PRAGMA journal_mode=DELETE;").close()

                val userVersion = st.executeQuery("PRAGMA user_version;").use { rs ->
                    if (rs.next()) rs.getInt(1) else 0
                }

                val existingTables = mutableSetOf<String>()
                val targetTables = listOf(
                    DesktopDatabaseHelper.TABLE_WORKSPACES,
                    DesktopDatabaseHelper.TABLE_FILES,
                    DesktopDatabaseHelper.TABLE_SHEET_HEADERS,
                    DesktopDatabaseHelper.TABLE_SEG_META,
                    DesktopDatabaseHelper.TABLE_FTS
                )
                st.executeQuery("SELECT name FROM sqlite_master WHERE type='table'").use { rs ->
                    while (rs.next()) {
                        val name = rs.getString(1) ?: continue
                        if (name in targetTables) {
                            existingTables.add(name)
                        }
                    }
                }

                val counts = linkedMapOf<String, Int>()
                for (table in targetTables) {
                    if (table in existingTables) {
                        st.executeQuery("SELECT COUNT(*) FROM $table").use { rs ->
                            counts[table] = if (rs.next()) rs.getInt(1) else 0
                        }
                    }
                }

                val fileCols = mutableSetOf<String>()
                if (DesktopDatabaseHelper.TABLE_FILES in existingTables) {
                    st.executeQuery("PRAGMA table_info(${DesktopDatabaseHelper.TABLE_FILES})").use { rs ->
                        while (rs.next()) {
                            fileCols.add(rs.getString("name").lowercase())
                        }
                    }
                }

                return PlaintextSourceSnapshot(
                    tableCounts = counts,
                    indexedFilesColumns = fileCols,
                    userVersion = userVersion
                )
            }
        }
    }

    private fun createEncryptedSchema(st: java.sql.Statement) {
        st.execute(
            """
            CREATE TABLE IF NOT EXISTS ${DesktopDatabaseHelper.TABLE_WORKSPACES} (
                ${DesktopDatabaseHelper.COL_WS_ID} TEXT PRIMARY KEY,
                ${DesktopDatabaseHelper.COL_WS_NAME} TEXT NOT NULL,
                ${DesktopDatabaseHelper.COL_WS_PATH} TEXT UNIQUE NOT NULL,
                ${DesktopDatabaseHelper.COL_WS_ADDED_AT} INTEGER NOT NULL
            );
            """.trimIndent()
        )
        st.execute(
            """
            CREATE TABLE IF NOT EXISTS ${DesktopDatabaseHelper.TABLE_FILES} (
                ${DesktopDatabaseHelper.COL_FILE_URI} TEXT PRIMARY KEY,
                ${DesktopDatabaseHelper.COL_FILE_ID} INTEGER NOT NULL DEFAULT 0,
                ${DesktopDatabaseHelper.COL_FILE_WS_ID} TEXT NOT NULL,
                ${DesktopDatabaseHelper.COL_FILE_NAME} TEXT NOT NULL,
                ${DesktopDatabaseHelper.COL_FILE_TYPE} TEXT NOT NULL DEFAULT '',
                ${DesktopDatabaseHelper.COL_MIME_TYPE} TEXT,
                ${DesktopDatabaseHelper.COL_FILE_SIZE} INTEGER NOT NULL,
                ${DesktopDatabaseHelper.COL_LAST_MODIFIED} INTEGER NOT NULL,
                ${DesktopDatabaseHelper.COL_INDEXED_AT} INTEGER NOT NULL
            );
            """.trimIndent()
        )
        st.execute("CREATE INDEX IF NOT EXISTS idx_files_ws ON ${DesktopDatabaseHelper.TABLE_FILES} (${DesktopDatabaseHelper.COL_FILE_WS_ID});")
        st.execute("CREATE INDEX IF NOT EXISTS idx_files_uri ON ${DesktopDatabaseHelper.TABLE_FILES} (${DesktopDatabaseHelper.COL_FILE_URI});")
        st.execute("CREATE INDEX IF NOT EXISTS idx_files_id ON ${DesktopDatabaseHelper.TABLE_FILES} (${DesktopDatabaseHelper.COL_FILE_ID});")
        st.execute("CREATE INDEX IF NOT EXISTS idx_files_type ON ${DesktopDatabaseHelper.TABLE_FILES} (${DesktopDatabaseHelper.COL_FILE_TYPE});")
        st.execute(
            "CREATE INDEX IF NOT EXISTS idx_files_ws_type ON ${DesktopDatabaseHelper.TABLE_FILES} (${DesktopDatabaseHelper.COL_FILE_WS_ID}, ${DesktopDatabaseHelper.COL_FILE_TYPE}, ${DesktopDatabaseHelper.COL_FILE_URI});"
        )
        st.execute(
            """
            CREATE TABLE IF NOT EXISTS ${DesktopDatabaseHelper.TABLE_SEG_META} (
                ${DesktopDatabaseHelper.COL_SM_FILE_URI} TEXT PRIMARY KEY,
                ${DesktopDatabaseHelper.COL_SM_FILE_ID} INTEGER NOT NULL,
                ${DesktopDatabaseHelper.COL_SM_WS_ID} TEXT NOT NULL,
                ${DesktopDatabaseHelper.COL_SM_FILE_TYPE} TEXT NOT NULL
            );
            """.trimIndent()
        )
        st.execute("CREATE INDEX IF NOT EXISTS idx_seg_meta_file_id ON ${DesktopDatabaseHelper.TABLE_SEG_META} (${DesktopDatabaseHelper.COL_SM_FILE_ID});")
        st.execute("CREATE INDEX IF NOT EXISTS idx_seg_meta_ws ON ${DesktopDatabaseHelper.TABLE_SEG_META} (${DesktopDatabaseHelper.COL_SM_WS_ID});")
        st.execute("CREATE INDEX IF NOT EXISTS idx_seg_meta_type ON ${DesktopDatabaseHelper.TABLE_SEG_META} (${DesktopDatabaseHelper.COL_SM_FILE_TYPE});")
        st.execute(
            """
            CREATE TABLE IF NOT EXISTS ${DesktopDatabaseHelper.TABLE_SHEET_HEADERS} (
                ${DesktopDatabaseHelper.COL_SH_FILE_URI} TEXT NOT NULL,
                ${DesktopDatabaseHelper.COL_SH_SHEET_NAME} TEXT NOT NULL,
                ${DesktopDatabaseHelper.COL_SH_HEADERS_TEXT} TEXT,
                PRIMARY KEY (${DesktopDatabaseHelper.COL_SH_FILE_URI}, ${DesktopDatabaseHelper.COL_SH_SHEET_NAME})
            );
            """.trimIndent()
        )
        st.execute(
            """
            CREATE VIRTUAL TABLE IF NOT EXISTS ${DesktopDatabaseHelper.TABLE_FTS} USING fts5(
                ${DesktopDatabaseHelper.FTS_COL_WS_ID} UNINDEXED,
                ${DesktopDatabaseHelper.FTS_COL_URI} UNINDEXED,
                ${DesktopDatabaseHelper.FTS_COL_NAME},
                ${DesktopDatabaseHelper.FTS_COL_LOCATION} UNINDEXED,
                ${DesktopDatabaseHelper.FTS_COL_CONTENT} UNINDEXED,
                ${DesktopDatabaseHelper.FTS_COL_NORMALIZED},
                tokenize = 'unicode61'
            );
            """.trimIndent()
        )
    }

    private fun copyTablesTransactionally(
        encConn: Connection,
        st: java.sql.Statement,
        snapshot: PlaintextSourceSnapshot,
        onProgress: ((DesktopDatabaseInitProgress) -> Unit)?
    ) {
        if (DesktopDatabaseHelper.TABLE_WORKSPACES in snapshot.tableCounts) {
            onProgress?.invoke(
                DesktopDatabaseInitProgress(
                    message = "نقل وتشفير المجلدات...",
                    detail = "${snapshot.tableCounts[DesktopDatabaseHelper.TABLE_WORKSPACES]} مجلد",
                    fraction = 0.30f
                )
            )
            st.execute(
                """
                INSERT INTO main.${DesktopDatabaseHelper.TABLE_WORKSPACES}
                    (${DesktopDatabaseHelper.COL_WS_ID}, ${DesktopDatabaseHelper.COL_WS_NAME}, ${DesktopDatabaseHelper.COL_WS_PATH}, ${DesktopDatabaseHelper.COL_WS_ADDED_AT})
                SELECT
                    ${DesktopDatabaseHelper.COL_WS_ID}, ${DesktopDatabaseHelper.COL_WS_NAME}, ${DesktopDatabaseHelper.COL_WS_PATH}, ${DesktopDatabaseHelper.COL_WS_ADDED_AT}
                FROM plain.${DesktopDatabaseHelper.TABLE_WORKSPACES};
                """.trimIndent()
            )
        }

        if (DesktopDatabaseHelper.TABLE_FILES in snapshot.tableCounts) {
            onProgress?.invoke(
                DesktopDatabaseInitProgress(
                    message = "نقل وتشفير سجلات الملفات...",
                    detail = "${snapshot.tableCounts[DesktopDatabaseHelper.TABLE_FILES]} ملف",
                    fraction = 0.38f
                )
            )
            val hasFileId = DesktopDatabaseHelper.COL_FILE_ID in snapshot.indexedFilesColumns
            val hasFileType = DesktopDatabaseHelper.COL_FILE_TYPE in snapshot.indexedFilesColumns
            if (hasFileId && hasFileType) {
                st.execute(
                    """
                    INSERT INTO main.${DesktopDatabaseHelper.TABLE_FILES}
                        (${DesktopDatabaseHelper.COL_FILE_URI}, ${DesktopDatabaseHelper.COL_FILE_ID}, ${DesktopDatabaseHelper.COL_FILE_WS_ID}, ${DesktopDatabaseHelper.COL_FILE_NAME}, ${DesktopDatabaseHelper.COL_FILE_TYPE}, ${DesktopDatabaseHelper.COL_MIME_TYPE}, ${DesktopDatabaseHelper.COL_FILE_SIZE}, ${DesktopDatabaseHelper.COL_LAST_MODIFIED}, ${DesktopDatabaseHelper.COL_INDEXED_AT})
                    SELECT
                        ${DesktopDatabaseHelper.COL_FILE_URI}, ${DesktopDatabaseHelper.COL_FILE_ID}, ${DesktopDatabaseHelper.COL_FILE_WS_ID}, ${DesktopDatabaseHelper.COL_FILE_NAME}, ${DesktopDatabaseHelper.COL_FILE_TYPE}, ${DesktopDatabaseHelper.COL_MIME_TYPE}, ${DesktopDatabaseHelper.COL_FILE_SIZE}, ${DesktopDatabaseHelper.COL_LAST_MODIFIED}, ${DesktopDatabaseHelper.COL_INDEXED_AT}
                    FROM plain.${DesktopDatabaseHelper.TABLE_FILES};
                    """.trimIndent()
                )
            } else {
                st.execute(
                    """
                    INSERT INTO main.${DesktopDatabaseHelper.TABLE_FILES}
                        (${DesktopDatabaseHelper.COL_FILE_URI}, ${DesktopDatabaseHelper.COL_FILE_WS_ID}, ${DesktopDatabaseHelper.COL_FILE_NAME}, ${DesktopDatabaseHelper.COL_MIME_TYPE}, ${DesktopDatabaseHelper.COL_FILE_SIZE}, ${DesktopDatabaseHelper.COL_LAST_MODIFIED}, ${DesktopDatabaseHelper.COL_INDEXED_AT})
                    SELECT
                        ${DesktopDatabaseHelper.COL_FILE_URI}, ${DesktopDatabaseHelper.COL_FILE_WS_ID}, ${DesktopDatabaseHelper.COL_FILE_NAME}, ${DesktopDatabaseHelper.COL_MIME_TYPE}, ${DesktopDatabaseHelper.COL_FILE_SIZE}, ${DesktopDatabaseHelper.COL_LAST_MODIFIED}, ${DesktopDatabaseHelper.COL_INDEXED_AT}
                    FROM plain.${DesktopDatabaseHelper.TABLE_FILES};
                    """.trimIndent()
                )
            }
        }

        if (DesktopDatabaseHelper.TABLE_SEG_META in snapshot.tableCounts) {
            st.execute(
                """
                INSERT INTO main.${DesktopDatabaseHelper.TABLE_SEG_META}
                    (${DesktopDatabaseHelper.COL_SM_FILE_URI}, ${DesktopDatabaseHelper.COL_SM_FILE_ID}, ${DesktopDatabaseHelper.COL_SM_WS_ID}, ${DesktopDatabaseHelper.COL_SM_FILE_TYPE})
                SELECT
                    ${DesktopDatabaseHelper.COL_SM_FILE_URI}, ${DesktopDatabaseHelper.COL_SM_FILE_ID}, ${DesktopDatabaseHelper.COL_SM_WS_ID}, ${DesktopDatabaseHelper.COL_SM_FILE_TYPE}
                FROM plain.${DesktopDatabaseHelper.TABLE_SEG_META};
                """.trimIndent()
            )
        }

        if (DesktopDatabaseHelper.TABLE_SHEET_HEADERS in snapshot.tableCounts) {
            st.execute(
                """
                INSERT INTO main.${DesktopDatabaseHelper.TABLE_SHEET_HEADERS}
                    (${DesktopDatabaseHelper.COL_SH_FILE_URI}, ${DesktopDatabaseHelper.COL_SH_SHEET_NAME}, ${DesktopDatabaseHelper.COL_SH_HEADERS_TEXT})
                SELECT
                    ${DesktopDatabaseHelper.COL_SH_FILE_URI}, ${DesktopDatabaseHelper.COL_SH_SHEET_NAME}, ${DesktopDatabaseHelper.COL_SH_HEADERS_TEXT}
                FROM plain.${DesktopDatabaseHelper.TABLE_SHEET_HEADERS};
                """.trimIndent()
            )
        }

        if (DesktopDatabaseHelper.TABLE_FTS in snapshot.tableCounts) {
            val totalFtsRows = snapshot.tableCounts[DesktopDatabaseHelper.TABLE_FTS] ?: 0
            val cols = "${DesktopDatabaseHelper.FTS_COL_WS_ID}, ${DesktopDatabaseHelper.FTS_COL_URI}, ${DesktopDatabaseHelper.FTS_COL_NAME}, ${DesktopDatabaseHelper.FTS_COL_LOCATION}, ${DesktopDatabaseHelper.FTS_COL_CONTENT}, ${DesktopDatabaseHelper.FTS_COL_NORMALIZED}"
            if (totalFtsRows <= FTS_BATCH_SIZE) {
                onProgress?.invoke(
                    DesktopDatabaseInitProgress(
                        message = "تشفير وبناء فهرس البحث...",
                        detail = "$totalFtsRows سجل",
                        fraction = 0.65f
                    )
                )
                st.execute(
                    "INSERT INTO main.${DesktopDatabaseHelper.TABLE_FTS} (rowid, $cols) SELECT rowid, $cols FROM plain.${DesktopDatabaseHelper.TABLE_FTS};"
                )
            } else {
                var lastRowId = 0L
                var hasLastRowId = false
                var copied = 0
                while (true) {
                    var minId = 0L
                    var maxId = 0L
                    var count = 0
                    if (!hasLastRowId) {
                        st.executeQuery(
                            "SELECT MIN(rowid), MAX(rowid), COUNT(*) FROM (SELECT rowid FROM plain.${DesktopDatabaseHelper.TABLE_FTS} ORDER BY rowid ASC LIMIT $FTS_BATCH_SIZE)"
                        ).use { rs ->
                            if (rs.next() && rs.getObject(1) != null) {
                                minId = rs.getLong(1)
                                maxId = rs.getLong(2)
                                count = rs.getInt(3)
                            }
                        }
                    } else {
                        encConn.prepareStatement(
                            "SELECT MIN(rowid), MAX(rowid), COUNT(*) FROM (SELECT rowid FROM plain.${DesktopDatabaseHelper.TABLE_FTS} WHERE rowid > ? ORDER BY rowid ASC LIMIT $FTS_BATCH_SIZE)"
                        ).use { ps ->
                            ps.setLong(1, lastRowId)
                            ps.executeQuery().use { rs ->
                                if (rs.next() && rs.getObject(1) != null) {
                                    minId = rs.getLong(1)
                                    maxId = rs.getLong(2)
                                    count = rs.getInt(3)
                                }
                            }
                        }
                    }
                    if (count <= 0) break

                    encConn.prepareStatement(
                        "INSERT INTO main.${DesktopDatabaseHelper.TABLE_FTS} (rowid, $cols) SELECT rowid, $cols FROM plain.${DesktopDatabaseHelper.TABLE_FTS} WHERE rowid >= ? AND rowid <= ? ORDER BY rowid ASC;"
                    ).use { ps ->
                        ps.setLong(1, minId)
                        ps.setLong(2, maxId)
                        ps.executeUpdate()
                    }
                    copied += count
                    lastRowId = maxId
                    hasLastRowId = true
                    val ratio = (copied.toFloat() / totalFtsRows.toFloat()).coerceIn(0f, 1f)
                    onProgress?.invoke(
                        DesktopDatabaseInitProgress(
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
        encProps: Properties,
        snapshot: PlaintextSourceSnapshot
    ) {
        if (!tempEncryptedFile.exists() || tempEncryptedFile.length() == 0L) {
            throw DesktopDatabaseEncryptionException("الملف المؤقت المشفّر فارغ أو مفقود.")
        }
        if (isPlaintextSqliteDatabase(tempEncryptedFile)) {
            throw DesktopDatabaseEncryptionException("تحذير أمني: القاعدة المؤقتة لا تزال تحمل ترويسة غير مشفّرة.")
        }

        DriverManager.getConnection("jdbc:sqlite:${tempEncryptedFile.absolutePath}", encProps).use { verifyConn ->
            verifyConn.createStatement().use { st ->
                val integrity = st.executeQuery("PRAGMA integrity_check;").use { rs ->
                    if (rs.next()) rs.getString(1) else ""
                }
                if (!integrity.equals("ok", ignoreCase = true)) {
                    throw DesktopDatabaseEncryptionException("فشل فحص سلامة القاعدة المشفّرة: $integrity")
                }

                for ((tableName, expectedCount) in snapshot.tableCounts) {
                    val actualCount = st.executeQuery("SELECT COUNT(*) FROM $tableName").use { rs ->
                        if (rs.next()) rs.getInt(1) else -1
                    }
                    if (actualCount != expectedCount) {
                        throw DesktopDatabaseEncryptionException(
                            "اختلاف عدد السجلات بعد التشفير في جدول $tableName (المتوقع $expectedCount، الفعلي $actualCount)."
                        )
                    }
                }

                // Confirm FTS5 virtual table is readable and queryable
                val ftsSql = st.executeQuery(
                    "SELECT sql FROM sqlite_master WHERE type='table' AND name='${DesktopDatabaseHelper.TABLE_FTS}'"
                ).use { rs ->
                    if (rs.next()) rs.getString(1).orEmpty() else ""
                }
                if (!ftsSql.contains("fts5", ignoreCase = true)) {
                    throw DesktopDatabaseEncryptionException("جدول الفهرس FTS5 غير مكتمل بعد الترحيل.")
                }
                st.executeQuery(
                    "SELECT COUNT(*) FROM ${DesktopDatabaseHelper.TABLE_FTS} WHERE ${DesktopDatabaseHelper.TABLE_FTS} MATCH 'probe'"
                ).close()
            }
        }
    }

    private fun moveAtomically(source: File, target: File) {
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

    private fun deleteSqliteSidecars(baseFile: File, deleteBaseFile: Boolean) {
        val dir = baseFile.parentFile
        if (deleteBaseFile) {
            baseFile.delete()
        }
        File(dir, "${baseFile.name}-wal").delete()
        File(dir, "${baseFile.name}-shm").delete()
        File(dir, "${baseFile.name}-journal").delete()
    }
}
