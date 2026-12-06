package com.example.fastfilesearch.desktop.database

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.sql.Connection
import java.sql.DriverManager
import java.sql.Statement
import java.util.Arrays
import java.util.Properties
import java.util.UUID

data class DesktopDatabaseImportPreview(
    val stagingDir: File,
    val plainSnapshotFile: File,
    val headerInfo: DesktopPackageHeaderInfo,
    val workspacesCount: Int,
    val filesCount: Int,
    val segmentsCount: Int,
    val deletedWorkspaceIds: Set<String>,
    val activeWorkspaceId: String?,
    val sourcePlatform: String,
    val exportedAtMs: Long
)

sealed class DesktopDatabaseImportInspectResult {
    data class PasswordRequired(val headerInfo: DesktopPackageHeaderInfo) : DesktopDatabaseImportInspectResult()
    data class Ready(val preview: DesktopDatabaseImportPreview) : DesktopDatabaseImportInspectResult()
}

data class DesktopDatabaseImportOutcome(
    val workspacesCount: Int,
    val filesCount: Int,
    val segmentsCount: Int,
    val deletedWorkspaceIds: Set<String>,
    val activeWorkspaceId: String?
)

object DesktopDatabaseTransferCleaner {

    const val TRANSFER_TEMP_DIR_NAME = "tmp"
    const val TRANSFER_SESSION_PREFIX = "db_transfer_"
    const val IMPORTING_TMP_SUFFIX = ".importing.tmp"
    const val EXPORTING_TMP_SUFFIX = ".exporting.tmp"
    const val ROLLBACK_SUFFIX = ".rollback.bak"

    private val REQUIRED_CORE_TABLES = setOf(
        DesktopDatabaseHelper.TABLE_WORKSPACES,
        DesktopDatabaseHelper.TABLE_FILES,
        DesktopDatabaseHelper.TABLE_SHEET_HEADERS,
        DesktopDatabaseHelper.TABLE_FTS
    )

    private val REQUIRED_FTS5_COLUMNS = listOf(
        DesktopDatabaseHelper.FTS_COL_WS_ID,
        DesktopDatabaseHelper.FTS_COL_URI,
        DesktopDatabaseHelper.FTS_COL_NAME,
        DesktopDatabaseHelper.FTS_COL_LOCATION,
        DesktopDatabaseHelper.FTS_COL_CONTENT,
        DesktopDatabaseHelper.FTS_COL_NORMALIZED
    )

    fun getTransferTempRoot(baseDir: File): File = File(baseDir, TRANSFER_TEMP_DIR_NAME)

    fun createSessionDir(baseDir: File): File {
        return File(getTransferTempRoot(baseDir), "$TRANSFER_SESSION_PREFIX${UUID.randomUUID()}").apply {
            mkdirs()
        }
    }

    fun cleanupTransferTempFiles(baseDir: File) {
        try {
            val tempRoot = getTransferTempRoot(baseDir)
            if (tempRoot.exists() && tempRoot.isDirectory) {
                tempRoot.listFiles()?.forEach { child ->
                    if (child.name.startsWith(TRANSFER_SESSION_PREFIX) ||
                        child.name.startsWith("pkg_cmp_") ||
                        child.name.startsWith("pkg_dec_")
                    ) {
                        child.deleteRecursively()
                    }
                }
                if (tempRoot.listFiles()?.isEmpty() == true) {
                    tempRoot.delete()
                }
            }
        } catch (_: Throwable) {
        }
    }

    fun cleanupStartupArtifactsAndRecoverRollback(
        dbFile: File,
        baseDir: File,
        isHealthyEncryptedDb: (File) -> Boolean
    ) {
        cleanupTransferTempFiles(baseDir)

        val dbDir = dbFile.parentFile ?: return
        val baseName = dbFile.name
        deleteSqliteSidecars(File(dbDir, "$baseName$IMPORTING_TMP_SUFFIX"), deleteBaseFile = true)
        deleteSqliteSidecars(File(dbDir, "$baseName$EXPORTING_TMP_SUFFIX"), deleteBaseFile = true)

        val rollbackFile = File(dbDir, "$baseName$ROLLBACK_SUFFIX")
        if (rollbackFile.exists() && rollbackFile.isFile && rollbackFile.length() > 0L) {
            val liveHealthy = dbFile.exists() && dbFile.isFile && dbFile.length() > 0L && isHealthyEncryptedDb(dbFile)
            if (!liveHealthy) {
                deleteSqliteSidecars(dbFile, deleteBaseFile = true)
                moveAtomically(rollbackFile, dbFile)
                deleteSqliteSidecars(dbFile, deleteBaseFile = false)
                deleteSqliteSidecars(rollbackFile, deleteBaseFile = true)
            } else {
                deleteSqliteSidecars(rollbackFile, deleteBaseFile = true)
            }
        } else {
            deleteSqliteSidecars(rollbackFile, deleteBaseFile = true)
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
        deleteSqliteSidecars(rollbackFile, deleteBaseFile = true)

        closeLiveConnections()
        val hadOriginal = dbFile.exists() && dbFile.isFile && dbFile.length() > 0L
        if (hadOriginal) {
            moveAtomically(dbFile, rollbackFile)
        }
        deleteSqliteSidecars(dbFile, deleteBaseFile = false)

        try {
            moveAtomically(encryptedTempDb, dbFile)
            deleteSqliteSidecars(dbFile, deleteBaseFile = false)
            deleteSqliteSidecars(encryptedTempDb, deleteBaseFile = true)
            reopenAndVerify()
            deleteSqliteSidecars(rollbackFile, deleteBaseFile = true)
        } catch (t: Throwable) {
            try {
                closeLiveConnections()
            } catch (_: Throwable) {
            }
            deleteSqliteSidecars(dbFile, deleteBaseFile = true)
            if (rollbackFile.exists() && rollbackFile.isFile) {
                try {
                    moveAtomically(rollbackFile, dbFile)
                    deleteSqliteSidecars(dbFile, deleteBaseFile = false)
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
            throw DesktopDatabasePackageException("قاعدة البيانات المستوردة تفتقد جداول أساسية: ${missing.joinToString(", ")}")
        }
        val sqlLower = ftsMasterSql.orEmpty().lowercase()
        if (!sqlLower.contains("fts5") || !sqlLower.contains("unicode61")) {
            throw DesktopDatabasePackageException("تعريف جدول البحث (FTS5) غير متوافق أو تالف في النسخة المستوردة.")
        }
        val normalizedCols = ftsColumns.map { it.lowercase() }.toSet()
        val missingFtsCols = REQUIRED_FTS5_COLUMNS.filterNot { it in normalizedCols }
        if (missingFtsCols.isNotEmpty()) {
            throw DesktopDatabasePackageException("أعمدة جدول FTS5 غير مكتملة: ${missingFtsCols.joinToString(", ")}")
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
}

/**
 * Orchestrates cross-platform encrypted database export (.ffsdb / .ffslock) and validated
 * atomic+rollback import for SafeSearch Desktop under %LOCALAPPDATA%\SafeSearch\tmp\.
 */
object DesktopDatabaseTransferManager {

    private const val FTS_BATCH_SIZE = 2500
    private const val TABLE_EXPORT_META = "export_metadata"

    fun exportToFile(
        baseDir: File,
        dbHelper: DesktopDatabaseHelper,
        keyProvider: DesktopDatabaseKeyProvider,
        targetFile: File,
        mode: DesktopDatabasePackageMode,
        password: CharArray? = null,
        deletedWorkspaceIds: Set<String> = emptySet(),
        activeWorkspaceId: String? = null,
        onProgress: ((Float, String) -> Unit)? = null
    ) {
        val stagingDir = DesktopDatabaseTransferCleaner.createSessionDir(baseDir)
        val plainSnapshot = File(stagingDir, "export_snapshot.db")
        val tempPackageOut = File(stagingDir, "package_out.tmp")
        try {
            onProgress?.invoke(0.04f, "جاري تجهيز نسخة آمنة من قاعدة البيانات...")
            createPortablePlainSnapshot(
                dbHelper = dbHelper,
                keyProvider = keyProvider,
                targetPlainFile = plainSnapshot,
                deletedWorkspaceIds = deletedWorkspaceIds,
                activeWorkspaceId = activeWorkspaceId,
                onProgress = onProgress
            )
            FileOutputStream(tempPackageOut).use { fos ->
                PortableDatabasePackageCodec.encryptFileToPackage(
                    sourcePlainFile = plainSnapshot,
                    outputStream = fos,
                    tempWorkingDir = stagingDir,
                    mode = mode,
                    password = password,
                    onProgress = onProgress
                )
            }
            targetFile.parentFile?.mkdirs()
            DesktopDatabaseTransferCleaner.moveAtomically(tempPackageOut, targetFile)
        } finally {
            password?.let { Arrays.fill(it, '\u0000') }
            tempPackageOut.delete()
            stagingDir.deleteRecursively()
            DesktopDatabaseTransferCleaner.cleanupTransferTempFiles(baseDir)
        }
    }

    fun inspectImportFile(
        baseDir: File,
        sourceFile: File,
        password: CharArray? = null,
        onProgress: ((Float, String) -> Unit)? = null
    ): DesktopDatabaseImportInspectResult {
        val headerOnly = PortableDatabasePackageCodec.inspectHeader(sourceFile)
        if (headerOnly.requiresPassword && (password == null || password.isEmpty())) {
            return DesktopDatabaseImportInspectResult.PasswordRequired(headerOnly)
        }

        val stagingDir = DesktopDatabaseTransferCleaner.createSessionDir(baseDir)
        val plainSnapshot = File(stagingDir, "import_snapshot.db")
        try {
            val header = FileInputStream(sourceFile).use { fis ->
                PortableDatabasePackageCodec.decryptPackageToFile(
                    inputStream = fis,
                    targetPlainFile = plainSnapshot,
                    tempWorkingDir = stagingDir,
                    password = password,
                    onProgress = onProgress
                )
            }
            onProgress?.invoke(0.95f, "جاري فحص سلامة وتكامل النسخة الاحتياطية...")
            val stats = inspectAndValidatePlainSnapshot(plainSnapshot)
            return DesktopDatabaseImportInspectResult.Ready(
                DesktopDatabaseImportPreview(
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
            )
        } catch (t: Throwable) {
            stagingDir.deleteRecursively()
            DesktopDatabaseTransferCleaner.cleanupTransferTempFiles(baseDir)
            if (t is DesktopDatabasePackageException) throw t
            throw DesktopDatabasePackageException("فشل فحص ملف الاستيراد: ${t.message}", cause = t)
        } finally {
            password?.let { Arrays.fill(it, '\u0000') }
        }
    }

    fun cancelPreparedImport(baseDir: File, preview: DesktopDatabaseImportPreview?) {
        if (preview != null) {
            try {
                preview.stagingDir.deleteRecursively()
            } catch (_: Throwable) {
            }
        }
        DesktopDatabaseTransferCleaner.cleanupTransferTempFiles(baseDir)
    }

    fun applyPreparedImport(
        baseDir: File,
        dbHelper: DesktopDatabaseHelper,
        keyProvider: DesktopDatabaseKeyProvider,
        preview: DesktopDatabaseImportPreview,
        onProgress: ((Float, String) -> Unit)? = null
    ): DesktopDatabaseImportOutcome {
        val dbFile = dbHelper.getDatabaseFile()
        val dbDir = dbFile.parentFile ?: baseDir
        val tempEncryptedDb = File(dbDir, "${dbFile.name}${DesktopDatabaseTransferCleaner.IMPORTING_TMP_SUFFIX}")
        var dek: ByteArray? = null
        try {
            if (!preview.plainSnapshotFile.exists() ||
                !DesktopDatabaseMigration.isPlaintextSqliteDatabase(preview.plainSnapshotFile)
            ) {
                throw DesktopDatabasePackageException("ملف المعاينة المؤقت للاستيراد غير متاح أو تالف.")
            }

            DesktopDatabaseTransferCleaner.deleteSqliteSidecars(tempEncryptedDb, deleteBaseFile = true)
            onProgress?.invoke(0.08f, "جاري تجهيز مفتاح التشفير المحلي...")
            dek = keyProvider.getOrCreateDatabaseKey()
            val encProps = DesktopDatabaseMigration.buildEncryptedConnectionProperties(dek)

            onProgress?.invoke(0.15f, "جاري إعادة بناء وتشفير قاعدة البيانات...")
            buildEncryptedDatabaseFromPlainSnapshot(
                plainSnapshot = preview.plainSnapshotFile,
                tempEncryptedDb = tempEncryptedDb,
                encProps = encProps,
                onProgress = onProgress
            )

            onProgress?.invoke(0.84f, "جاري الفحص السريع والتحقق من FTS5...")
            verifyEncryptedImportedDatabase(
                encryptedDbFile = tempEncryptedDb,
                encProps = encProps,
                expectedWorkspaces = preview.workspacesCount,
                expectedFiles = preview.filesCount,
                expectedSegments = preview.segmentsCount
            )

            onProgress?.invoke(0.94f, "جاري اعتماد القاعدة الجديدة مع نسخة تراجع أمان...")
            dbHelper.replaceEncryptedDatabaseAtomically(tempEncryptedDb)

            onProgress?.invoke(1.0f, "تم استيراد قاعدة البيانات المشفّرة بنجاح.")
            return DesktopDatabaseImportOutcome(
                workspacesCount = preview.workspacesCount,
                filesCount = preview.filesCount,
                segmentsCount = preview.segmentsCount,
                deletedWorkspaceIds = preview.deletedWorkspaceIds,
                activeWorkspaceId = preview.activeWorkspaceId
            )
        } catch (t: Throwable) {
            DesktopDatabaseTransferCleaner.deleteSqliteSidecars(tempEncryptedDb, deleteBaseFile = true)
            if (t is DesktopDatabasePackageException) throw t
            throw DesktopDatabasePackageException("تعذّر استيراد قاعدة البيانات: ${t.message}", cause = t)
        } finally {
            dek?.let { Arrays.fill(it, 0) }
            DesktopDatabaseTransferCleaner.deleteSqliteSidecars(tempEncryptedDb, deleteBaseFile = true)
            cancelPreparedImport(baseDir, preview)
        }
    }

    private fun createPortablePlainSnapshot(
        dbHelper: DesktopDatabaseHelper,
        keyProvider: DesktopDatabaseKeyProvider,
        targetPlainFile: File,
        deletedWorkspaceIds: Set<String>,
        activeWorkspaceId: String?,
        onProgress: ((Float, String) -> Unit)?
    ) {
        Class.forName("org.sqlite.JDBC")
        DesktopDatabaseTransferCleaner.deleteSqliteSidecars(targetPlainFile, deleteBaseFile = true)
        dbHelper.checkpointWalAndFlush()

        val dbFile = dbHelper.getDatabaseFile()
        val dek = keyProvider.getOrCreateDatabaseKey()
        val encProps: Properties = DesktopDatabaseMigration.buildEncryptedConnectionProperties(dek)
        try {
            DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}", encProps).use { encConn ->
                val escapedPlainPath = targetPlainFile.absolutePath.replace("'", "''")
                encConn.createStatement().use { st ->
                    st.execute("PRAGMA busy_timeout=5000;")
                    st.execute("PRAGMA temp_store=MEMORY;")
                    st.execute("ATTACH DATABASE '$escapedPlainPath' AS export_plain KEY '';")
                }
                try {
                    encConn.autoCommit = true
                    encConn.createStatement().use { st ->
                        st.execute("BEGIN IMMEDIATE;")
                        try {
                            st.execute(
                                """
                                CREATE TABLE IF NOT EXISTS export_plain.${DesktopDatabaseHelper.TABLE_WORKSPACES} (
                                    ${DesktopDatabaseHelper.COL_WS_ID} TEXT PRIMARY KEY,
                                    ${DesktopDatabaseHelper.COL_WS_NAME} TEXT NOT NULL,
                                    uri TEXT UNIQUE NOT NULL,
                                    ${DesktopDatabaseHelper.COL_WS_ADDED_AT} INTEGER NOT NULL
                                );
                                """.trimIndent()
                            )
                            st.execute(
                                """
                                CREATE TABLE IF NOT EXISTS export_plain.${DesktopDatabaseHelper.TABLE_FILES} (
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
                            st.execute(
                                """
                                CREATE TABLE IF NOT EXISTS export_plain.${DesktopDatabaseHelper.TABLE_SHEET_HEADERS} (
                                    ${DesktopDatabaseHelper.COL_SH_FILE_URI} TEXT NOT NULL,
                                    ${DesktopDatabaseHelper.COL_SH_SHEET_NAME} TEXT NOT NULL,
                                    ${DesktopDatabaseHelper.COL_SH_HEADERS_TEXT} TEXT,
                                    PRIMARY KEY (${DesktopDatabaseHelper.COL_SH_FILE_URI}, ${DesktopDatabaseHelper.COL_SH_SHEET_NAME})
                                );
                                """.trimIndent()
                            )
                            st.execute(
                                """
                                CREATE VIRTUAL TABLE IF NOT EXISTS export_plain.${DesktopDatabaseHelper.TABLE_FTS} USING fts5(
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
                            st.execute(
                                """
                                CREATE TABLE IF NOT EXISTS export_plain.$TABLE_EXPORT_META (
                                    key TEXT PRIMARY KEY,
                                    value TEXT NOT NULL
                                );
                                """.trimIndent()
                            )

                            st.execute(
                                """
                                INSERT INTO export_plain.${DesktopDatabaseHelper.TABLE_WORKSPACES}
                                    (${DesktopDatabaseHelper.COL_WS_ID}, ${DesktopDatabaseHelper.COL_WS_NAME}, uri, ${DesktopDatabaseHelper.COL_WS_ADDED_AT})
                                SELECT
                                    ${DesktopDatabaseHelper.COL_WS_ID}, ${DesktopDatabaseHelper.COL_WS_NAME}, ${DesktopDatabaseHelper.COL_WS_PATH}, ${DesktopDatabaseHelper.COL_WS_ADDED_AT}
                                FROM main.${DesktopDatabaseHelper.TABLE_WORKSPACES};
                                """.trimIndent()
                            )

                            st.execute(
                                """
                                INSERT INTO export_plain.${DesktopDatabaseHelper.TABLE_FILES}
                                    (${DesktopDatabaseHelper.COL_FILE_URI}, ${DesktopDatabaseHelper.COL_FILE_ID}, ${DesktopDatabaseHelper.COL_FILE_WS_ID}, ${DesktopDatabaseHelper.COL_FILE_NAME}, ${DesktopDatabaseHelper.COL_FILE_TYPE}, ${DesktopDatabaseHelper.COL_MIME_TYPE}, ${DesktopDatabaseHelper.COL_FILE_SIZE}, ${DesktopDatabaseHelper.COL_LAST_MODIFIED}, ${DesktopDatabaseHelper.COL_INDEXED_AT})
                                SELECT
                                    ${DesktopDatabaseHelper.COL_FILE_URI}, ${DesktopDatabaseHelper.COL_FILE_ID}, ${DesktopDatabaseHelper.COL_FILE_WS_ID}, ${DesktopDatabaseHelper.COL_FILE_NAME}, ${DesktopDatabaseHelper.COL_FILE_TYPE}, ${DesktopDatabaseHelper.COL_MIME_TYPE}, ${DesktopDatabaseHelper.COL_FILE_SIZE}, ${DesktopDatabaseHelper.COL_LAST_MODIFIED}, ${DesktopDatabaseHelper.COL_INDEXED_AT}
                                FROM main.${DesktopDatabaseHelper.TABLE_FILES};
                                """.trimIndent()
                            )

                            st.execute(
                                """
                                INSERT INTO export_plain.${DesktopDatabaseHelper.TABLE_SHEET_HEADERS}
                                    (${DesktopDatabaseHelper.COL_SH_FILE_URI}, ${DesktopDatabaseHelper.COL_SH_SHEET_NAME}, ${DesktopDatabaseHelper.COL_SH_HEADERS_TEXT})
                                SELECT
                                    ${DesktopDatabaseHelper.COL_SH_FILE_URI}, ${DesktopDatabaseHelper.COL_SH_SHEET_NAME}, ${DesktopDatabaseHelper.COL_SH_HEADERS_TEXT}
                                FROM main.${DesktopDatabaseHelper.TABLE_SHEET_HEADERS};
                                """.trimIndent()
                            )

                            val wsCount = queryIntScalar(st, "SELECT COUNT(*) FROM main.${DesktopDatabaseHelper.TABLE_WORKSPACES}")
                            val filesCount = queryIntScalar(st, "SELECT COUNT(*) FROM main.${DesktopDatabaseHelper.TABLE_FILES}")
                            val totalFtsRows = queryIntScalar(st, "SELECT COUNT(*) FROM main.${DesktopDatabaseHelper.TABLE_FTS}")
                            val ftsCols = "${DesktopDatabaseHelper.FTS_COL_WS_ID}, ${DesktopDatabaseHelper.FTS_COL_URI}, ${DesktopDatabaseHelper.FTS_COL_NAME}, ${DesktopDatabaseHelper.FTS_COL_LOCATION}, ${DesktopDatabaseHelper.FTS_COL_CONTENT}, ${DesktopDatabaseHelper.FTS_COL_NORMALIZED}"

                            copyFtsInBatches(
                                totalRows = totalFtsRows,
                                rangeQuery = { hasLast, lastId ->
                                    if (!hasLast) {
                                        st.executeQuery(
                                            "SELECT MIN(rowid), MAX(rowid), COUNT(*) FROM (SELECT rowid FROM main.${DesktopDatabaseHelper.TABLE_FTS} ORDER BY rowid ASC LIMIT $FTS_BATCH_SIZE)"
                                        ).use { rs ->
                                            if (rs.next() && rs.getObject(1) != null) {
                                                Triple(rs.getLong(1), rs.getLong(2), rs.getInt(3))
                                            } else {
                                                null
                                            }
                                        }
                                    } else {
                                        encConn.prepareStatement(
                                            "SELECT MIN(rowid), MAX(rowid), COUNT(*) FROM (SELECT rowid FROM main.${DesktopDatabaseHelper.TABLE_FTS} WHERE rowid > ? ORDER BY rowid ASC LIMIT $FTS_BATCH_SIZE)"
                                        ).use { ps ->
                                            ps.setLong(1, lastId)
                                            ps.executeQuery().use { rs ->
                                                if (rs.next() && rs.getObject(1) != null) {
                                                    Triple(rs.getLong(1), rs.getLong(2), rs.getInt(3))
                                                } else {
                                                    null
                                                }
                                            }
                                        }
                                    }
                                },
                                copyRange = { minId, maxId ->
                                    encConn.prepareStatement(
                                        "INSERT INTO export_plain.${DesktopDatabaseHelper.TABLE_FTS} (rowid, $ftsCols) SELECT rowid, $ftsCols FROM main.${DesktopDatabaseHelper.TABLE_FTS} WHERE rowid >= ? AND rowid <= ? ORDER BY rowid ASC;"
                                    ).use { ps ->
                                        ps.setLong(1, minId)
                                        ps.setLong(2, maxId)
                                        ps.executeUpdate()
                                    }
                                },
                                onBatchProgress = { ratio ->
                                    onProgress?.invoke(0.06f + 0.12f * ratio, "جاري تجميع وتجهيز الفهرس للتصدير...")
                                }
                            )

                            val meta = linkedMapOf(
                                "format_version" to "1",
                                "source_platform" to "desktop",
                                "exported_at" to System.currentTimeMillis().toString(),
                                "workspaces_count" to wsCount.toString(),
                                "files_count" to filesCount.toString(),
                                "segments_count" to totalFtsRows.toString(),
                                "deleted_workspace_ids" to deletedWorkspaceIds.joinToString(","),
                                "active_workspace_id" to activeWorkspaceId.orEmpty()
                            )
                            encConn.prepareStatement(
                                "INSERT OR REPLACE INTO export_plain.$TABLE_EXPORT_META (key, value) VALUES (?, ?);"
                            ).use { ps ->
                                for ((k, v) in meta) {
                                    ps.setString(1, k)
                                    ps.setString(2, v)
                                    ps.addBatch()
                                }
                                ps.executeBatch()
                            }

                            st.execute("COMMIT;")
                        } catch (t: Throwable) {
                            try {
                                st.execute("ROLLBACK;")
                            } catch (_: Throwable) {
                            }
                            throw t
                        }
                    }
                } finally {
                    try {
                        encConn.createStatement().use { it.execute("DETACH DATABASE export_plain;") }
                    } catch (_: Throwable) {
                    }
                }
            }

            if (!DesktopDatabaseMigration.isPlaintextSqliteDatabase(targetPlainFile)) {
                throw DesktopDatabasePackageException("فشل إنشاء نسخة التصدير الموحّدة المؤقتة.")
            }
            DesktopDatabaseTransferCleaner.deleteSqliteSidecars(targetPlainFile, deleteBaseFile = false)
        } finally {
            Arrays.fill(dek, 0)
        }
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
        if (!DesktopDatabaseMigration.isPlaintextSqliteDatabase(plainSnapshot)) {
            throw DesktopDatabasePackageException("الملف المفكوك ليس قاعدة بيانات SQLite صالحة.")
        }
        Class.forName("org.sqlite.JDBC")
        val roProps = Properties().apply {
            setProperty("open_mode", "1")
        }
        DriverManager.getConnection("jdbc:sqlite:${plainSnapshot.absolutePath}", roProps).use { conn ->
            conn.createStatement().use { st ->
                val quickCheck = st.executeQuery("PRAGMA quick_check;").use { rs ->
                    if (rs.next()) rs.getString(1).orEmpty() else ""
                }
                if (!quickCheck.equals("ok", ignoreCase = true)) {
                    throw DesktopDatabasePackageException("فشل الفحص السريع لسلامة قاعدة البيانات المستوردة: $quickCheck")
                }

                val existingTables = mutableSetOf<String>()
                st.executeQuery("SELECT name FROM sqlite_master WHERE type='table'").use { rs ->
                    while (rs.next()) {
                        rs.getString(1)?.let { existingTables.add(it) }
                    }
                }
                val ftsSql = st.executeQuery(
                    "SELECT sql FROM sqlite_master WHERE type='table' AND name='${DesktopDatabaseHelper.TABLE_FTS}'"
                ).use { rs ->
                    if (rs.next()) rs.getString(1) else null
                }
                val ftsCols = readPragmaColumnNames(st, "PRAGMA table_info(${DesktopDatabaseHelper.TABLE_FTS})")
                DesktopDatabaseTransferCleaner.validateCoreTablesAndFts5Schema(
                    existingTables = existingTables,
                    ftsMasterSql = ftsSql,
                    ftsColumns = ftsCols
                )

                st.executeQuery(
                    "SELECT COUNT(*) FROM ${DesktopDatabaseHelper.TABLE_FTS} WHERE ${DesktopDatabaseHelper.TABLE_FTS} MATCH 'probe'"
                ).close()

                val wsCount = queryIntScalar(st, "SELECT COUNT(*) FROM ${DesktopDatabaseHelper.TABLE_WORKSPACES}")
                val filesCount = queryIntScalar(st, "SELECT COUNT(*) FROM ${DesktopDatabaseHelper.TABLE_FILES}")
                val segmentsCount = queryIntScalar(st, "SELECT COUNT(*) FROM ${DesktopDatabaseHelper.TABLE_FTS}")

                var deletedIds = emptySet<String>()
                var activeWsId: String? = null
                var sourcePlatform = "unknown"
                var exportedAt = 0L

                if (TABLE_EXPORT_META in existingTables) {
                    st.executeQuery("SELECT key, value FROM $TABLE_EXPORT_META").use { rs ->
                        while (rs.next()) {
                            val k = rs.getString(1).orEmpty()
                            val v = rs.getString(2).orEmpty()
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

                return SnapshotInspectionStats(
                    workspacesCount = wsCount,
                    filesCount = filesCount,
                    segmentsCount = segmentsCount,
                    deletedWorkspaceIds = deletedIds,
                    activeWorkspaceId = activeWsId,
                    sourcePlatform = sourcePlatform,
                    exportedAtMs = exportedAt
                )
            }
        }
    }

    private fun buildEncryptedDatabaseFromPlainSnapshot(
        plainSnapshot: File,
        tempEncryptedDb: File,
        encProps: Properties,
        onProgress: ((Float, String) -> Unit)?
    ) {
        Class.forName("org.sqlite.JDBC")
        DriverManager.getConnection("jdbc:sqlite:${tempEncryptedDb.absolutePath}", encProps).use { encConn ->
            val escapedPlain = plainSnapshot.absolutePath.replace("'", "''")
            encConn.createStatement().use { st ->
                st.execute("PRAGMA temp_store=MEMORY;")
                st.execute("PRAGMA busy_timeout=5000;")
                st.execute("ATTACH DATABASE '$escapedPlain' AS src KEY '';")
            }

            try {
                encConn.autoCommit = true
                encConn.createStatement().use { st ->
                    st.execute("BEGIN IMMEDIATE;")
                    try {
                        createEncryptedDesktopSchema(st)

                        val srcWsCols = readPragmaColumnNames(st, "PRAGMA src.table_info(${DesktopDatabaseHelper.TABLE_WORKSPACES})")
                        val srcWsPathCol = when {
                            DesktopDatabaseHelper.COL_WS_PATH in srcWsCols -> DesktopDatabaseHelper.COL_WS_PATH
                            "uri" in srcWsCols -> "uri"
                            else -> throw DesktopDatabasePackageException("جدول المجلدات في النسخة المستوردة يفتقد عمود المسار.")
                        }
                        st.execute(
                            """
                            INSERT INTO main.${DesktopDatabaseHelper.TABLE_WORKSPACES}
                                (${DesktopDatabaseHelper.COL_WS_ID}, ${DesktopDatabaseHelper.COL_WS_NAME}, ${DesktopDatabaseHelper.COL_WS_PATH}, ${DesktopDatabaseHelper.COL_WS_ADDED_AT})
                            SELECT
                                ${DesktopDatabaseHelper.COL_WS_ID}, ${DesktopDatabaseHelper.COL_WS_NAME}, $srcWsPathCol, ${DesktopDatabaseHelper.COL_WS_ADDED_AT}
                            FROM src.${DesktopDatabaseHelper.TABLE_WORKSPACES};
                            """.trimIndent()
                        )

                        val srcFileCols = readPragmaColumnNames(st, "PRAGMA src.table_info(${DesktopDatabaseHelper.TABLE_FILES})")
                        val hasFileId = DesktopDatabaseHelper.COL_FILE_ID in srcFileCols
                        val hasFileType = DesktopDatabaseHelper.COL_FILE_TYPE in srcFileCols
                        if (hasFileId && hasFileType) {
                            st.execute(
                                """
                                INSERT INTO main.${DesktopDatabaseHelper.TABLE_FILES}
                                    (${DesktopDatabaseHelper.COL_FILE_URI}, ${DesktopDatabaseHelper.COL_FILE_ID}, ${DesktopDatabaseHelper.COL_FILE_WS_ID}, ${DesktopDatabaseHelper.COL_FILE_NAME}, ${DesktopDatabaseHelper.COL_FILE_TYPE}, ${DesktopDatabaseHelper.COL_MIME_TYPE}, ${DesktopDatabaseHelper.COL_FILE_SIZE}, ${DesktopDatabaseHelper.COL_LAST_MODIFIED}, ${DesktopDatabaseHelper.COL_INDEXED_AT})
                                SELECT
                                    ${DesktopDatabaseHelper.COL_FILE_URI}, ${DesktopDatabaseHelper.COL_FILE_ID}, ${DesktopDatabaseHelper.COL_FILE_WS_ID}, ${DesktopDatabaseHelper.COL_FILE_NAME}, ${DesktopDatabaseHelper.COL_FILE_TYPE}, ${DesktopDatabaseHelper.COL_MIME_TYPE}, ${DesktopDatabaseHelper.COL_FILE_SIZE}, ${DesktopDatabaseHelper.COL_LAST_MODIFIED}, ${DesktopDatabaseHelper.COL_INDEXED_AT}
                                FROM src.${DesktopDatabaseHelper.TABLE_FILES};
                                """.trimIndent()
                            )
                        } else {
                            st.execute(
                                """
                                INSERT INTO main.${DesktopDatabaseHelper.TABLE_FILES}
                                    (${DesktopDatabaseHelper.COL_FILE_URI}, ${DesktopDatabaseHelper.COL_FILE_WS_ID}, ${DesktopDatabaseHelper.COL_FILE_NAME}, ${DesktopDatabaseHelper.COL_MIME_TYPE}, ${DesktopDatabaseHelper.COL_FILE_SIZE}, ${DesktopDatabaseHelper.COL_LAST_MODIFIED}, ${DesktopDatabaseHelper.COL_INDEXED_AT})
                                SELECT
                                    ${DesktopDatabaseHelper.COL_FILE_URI}, ${DesktopDatabaseHelper.COL_FILE_WS_ID}, ${DesktopDatabaseHelper.COL_FILE_NAME}, ${DesktopDatabaseHelper.COL_MIME_TYPE}, ${DesktopDatabaseHelper.COL_FILE_SIZE}, ${DesktopDatabaseHelper.COL_LAST_MODIFIED}, ${DesktopDatabaseHelper.COL_INDEXED_AT}
                                FROM src.${DesktopDatabaseHelper.TABLE_FILES};
                                """.trimIndent()
                            )
                        }

                        // Backfill missing file_id / file_type AND populate segment_meta cleanly in the exact same transaction
                        backfillFileIdsTypesAndSegmentMetaInTransaction(encConn, st)

                        st.execute(
                            """
                            INSERT INTO main.${DesktopDatabaseHelper.TABLE_SHEET_HEADERS}
                                (${DesktopDatabaseHelper.COL_SH_FILE_URI}, ${DesktopDatabaseHelper.COL_SH_SHEET_NAME}, ${DesktopDatabaseHelper.COL_SH_HEADERS_TEXT})
                            SELECT
                                ${DesktopDatabaseHelper.COL_SH_FILE_URI}, ${DesktopDatabaseHelper.COL_SH_SHEET_NAME}, ${DesktopDatabaseHelper.COL_SH_HEADERS_TEXT}
                            FROM src.${DesktopDatabaseHelper.TABLE_SHEET_HEADERS};
                            """.trimIndent()
                        )

                        val totalFtsRows = queryIntScalar(st, "SELECT COUNT(*) FROM src.${DesktopDatabaseHelper.TABLE_FTS}")
                        val ftsCols = "${DesktopDatabaseHelper.FTS_COL_WS_ID}, ${DesktopDatabaseHelper.FTS_COL_URI}, ${DesktopDatabaseHelper.FTS_COL_NAME}, ${DesktopDatabaseHelper.FTS_COL_LOCATION}, ${DesktopDatabaseHelper.FTS_COL_CONTENT}, ${DesktopDatabaseHelper.FTS_COL_NORMALIZED}"
                        copyFtsInBatches(
                            totalRows = totalFtsRows,
                            rangeQuery = { hasLast, lastId ->
                                if (!hasLast) {
                                    st.executeQuery(
                                        "SELECT MIN(rowid), MAX(rowid), COUNT(*) FROM (SELECT rowid FROM src.${DesktopDatabaseHelper.TABLE_FTS} ORDER BY rowid ASC LIMIT $FTS_BATCH_SIZE)"
                                    ).use { rs ->
                                        if (rs.next() && rs.getObject(1) != null) {
                                            Triple(rs.getLong(1), rs.getLong(2), rs.getInt(3))
                                        } else {
                                            null
                                        }
                                    }
                                } else {
                                    encConn.prepareStatement(
                                        "SELECT MIN(rowid), MAX(rowid), COUNT(*) FROM (SELECT rowid FROM src.${DesktopDatabaseHelper.TABLE_FTS} WHERE rowid > ? ORDER BY rowid ASC LIMIT $FTS_BATCH_SIZE)"
                                    ).use { ps ->
                                        ps.setLong(1, lastId)
                                        ps.executeQuery().use { rs ->
                                            if (rs.next() && rs.getObject(1) != null) {
                                                Triple(rs.getLong(1), rs.getLong(2), rs.getInt(3))
                                            } else {
                                                null
                                            }
                                        }
                                    }
                                }
                            },
                            copyRange = { minId, maxId ->
                                encConn.prepareStatement(
                                    "INSERT INTO main.${DesktopDatabaseHelper.TABLE_FTS} (rowid, $ftsCols) SELECT rowid, $ftsCols FROM src.${DesktopDatabaseHelper.TABLE_FTS} WHERE rowid >= ? AND rowid <= ? ORDER BY rowid ASC;"
                                ).use { ps ->
                                    ps.setLong(1, minId)
                                    ps.setLong(2, maxId)
                                    ps.executeUpdate()
                                }
                            },
                            onBatchProgress = { ratio ->
                                onProgress?.invoke(0.25f + 0.55f * ratio, "جاري استيراد وتشفير فهرس البحث...")
                            }
                        )

                        st.execute("COMMIT;")
                    } catch (t: Throwable) {
                        try {
                            st.execute("ROLLBACK;")
                        } catch (_: Throwable) {
                        }
                        throw t
                    }
                }
            } finally {
                try {
                    encConn.createStatement().use { it.execute("DETACH DATABASE src;") }
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun backfillFileIdsTypesAndSegmentMetaInTransaction(conn: Connection, st: Statement) {
        val updates = mutableListOf<Triple<String, Long, String>>()
        st.executeQuery(
            "SELECT ${DesktopDatabaseHelper.COL_FILE_URI}, ${DesktopDatabaseHelper.COL_FILE_NAME} FROM main.${DesktopDatabaseHelper.TABLE_FILES} WHERE ${DesktopDatabaseHelper.COL_FILE_ID} = 0 OR ${DesktopDatabaseHelper.COL_FILE_TYPE} = ''"
        ).use { rs ->
            while (rs.next()) {
                val uri = rs.getString(1)
                val name = rs.getString(2)
                updates.add(Triple(uri, stableFileId(uri), extractExtensionLower(name)))
            }
        }
        if (updates.isNotEmpty()) {
            conn.prepareStatement(
                "UPDATE main.${DesktopDatabaseHelper.TABLE_FILES} SET ${DesktopDatabaseHelper.COL_FILE_ID} = ?, ${DesktopDatabaseHelper.COL_FILE_TYPE} = ? WHERE ${DesktopDatabaseHelper.COL_FILE_URI} = ?"
            ).use { ps ->
                for ((uri, fid, ext) in updates) {
                    ps.setLong(1, fid)
                    ps.setString(2, ext)
                    ps.setString(3, uri)
                    ps.addBatch()
                }
                ps.executeBatch()
            }
        }

        st.execute(
            """
            INSERT OR REPLACE INTO main.${DesktopDatabaseHelper.TABLE_SEG_META}
                (${DesktopDatabaseHelper.COL_SM_FILE_URI}, ${DesktopDatabaseHelper.COL_SM_FILE_ID}, ${DesktopDatabaseHelper.COL_SM_WS_ID}, ${DesktopDatabaseHelper.COL_SM_FILE_TYPE})
            SELECT
                ${DesktopDatabaseHelper.COL_FILE_URI}, ${DesktopDatabaseHelper.COL_FILE_ID}, ${DesktopDatabaseHelper.COL_FILE_WS_ID}, ${DesktopDatabaseHelper.COL_FILE_TYPE}
            FROM main.${DesktopDatabaseHelper.TABLE_FILES};
            """.trimIndent()
        )
    }

    private fun createEncryptedDesktopSchema(st: Statement) {
        st.execute(
            """
            CREATE TABLE IF NOT EXISTS main.${DesktopDatabaseHelper.TABLE_WORKSPACES} (
                ${DesktopDatabaseHelper.COL_WS_ID} TEXT PRIMARY KEY,
                ${DesktopDatabaseHelper.COL_WS_NAME} TEXT NOT NULL,
                ${DesktopDatabaseHelper.COL_WS_PATH} TEXT UNIQUE NOT NULL,
                ${DesktopDatabaseHelper.COL_WS_ADDED_AT} INTEGER NOT NULL
            );
            """.trimIndent()
        )
        st.execute(
            """
            CREATE TABLE IF NOT EXISTS main.${DesktopDatabaseHelper.TABLE_FILES} (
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
        st.execute("CREATE INDEX IF NOT EXISTS main.idx_files_ws ON ${DesktopDatabaseHelper.TABLE_FILES} (${DesktopDatabaseHelper.COL_FILE_WS_ID});")
        st.execute("CREATE INDEX IF NOT EXISTS main.idx_files_uri ON ${DesktopDatabaseHelper.TABLE_FILES} (${DesktopDatabaseHelper.COL_FILE_URI});")
        st.execute("CREATE INDEX IF NOT EXISTS main.idx_files_id ON ${DesktopDatabaseHelper.TABLE_FILES} (${DesktopDatabaseHelper.COL_FILE_ID});")
        st.execute("CREATE INDEX IF NOT EXISTS main.idx_files_type ON ${DesktopDatabaseHelper.TABLE_FILES} (${DesktopDatabaseHelper.COL_FILE_TYPE});")
        st.execute("CREATE INDEX IF NOT EXISTS main.idx_files_ws_type ON ${DesktopDatabaseHelper.TABLE_FILES} (${DesktopDatabaseHelper.COL_FILE_WS_ID}, ${DesktopDatabaseHelper.COL_FILE_TYPE}, ${DesktopDatabaseHelper.COL_FILE_URI});")
        st.execute(
            """
            CREATE TABLE IF NOT EXISTS main.${DesktopDatabaseHelper.TABLE_SEG_META} (
                ${DesktopDatabaseHelper.COL_SM_FILE_URI} TEXT PRIMARY KEY,
                ${DesktopDatabaseHelper.COL_SM_FILE_ID} INTEGER NOT NULL,
                ${DesktopDatabaseHelper.COL_SM_WS_ID} TEXT NOT NULL,
                ${DesktopDatabaseHelper.COL_SM_FILE_TYPE} TEXT NOT NULL
            );
            """.trimIndent()
        )
        st.execute("CREATE INDEX IF NOT EXISTS main.idx_seg_meta_file_id ON ${DesktopDatabaseHelper.TABLE_SEG_META} (${DesktopDatabaseHelper.COL_SM_FILE_ID});")
        st.execute("CREATE INDEX IF NOT EXISTS main.idx_seg_meta_ws ON ${DesktopDatabaseHelper.TABLE_SEG_META} (${DesktopDatabaseHelper.COL_SM_WS_ID});")
        st.execute("CREATE INDEX IF NOT EXISTS main.idx_seg_meta_type ON ${DesktopDatabaseHelper.TABLE_SEG_META} (${DesktopDatabaseHelper.COL_SM_FILE_TYPE});")
        st.execute(
            """
            CREATE TABLE IF NOT EXISTS main.${DesktopDatabaseHelper.TABLE_SHEET_HEADERS} (
                ${DesktopDatabaseHelper.COL_SH_FILE_URI} TEXT NOT NULL,
                ${DesktopDatabaseHelper.COL_SH_SHEET_NAME} TEXT NOT NULL,
                ${DesktopDatabaseHelper.COL_SH_HEADERS_TEXT} TEXT,
                PRIMARY KEY (${DesktopDatabaseHelper.COL_SH_FILE_URI}, ${DesktopDatabaseHelper.COL_SH_SHEET_NAME})
            );
            """.trimIndent()
        )
        st.execute(
            """
            CREATE VIRTUAL TABLE IF NOT EXISTS main.${DesktopDatabaseHelper.TABLE_FTS} USING fts5(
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

    private fun verifyEncryptedImportedDatabase(
        encryptedDbFile: File,
        encProps: Properties,
        expectedWorkspaces: Int,
        expectedFiles: Int,
        expectedSegments: Int
    ) {
        if (!encryptedDbFile.exists() || encryptedDbFile.length() == 0L) {
            throw DesktopDatabasePackageException("ملف قاعدة البيانات المشفّرة المؤقت غير موجود.")
        }
        if (DesktopDatabaseMigration.isPlaintextSqliteDatabase(encryptedDbFile)) {
            throw DesktopDatabasePackageException("تحذير أمني: القاعدة المستوردة لا تزال غير مشفّرة.")
        }
        DriverManager.getConnection("jdbc:sqlite:${encryptedDbFile.absolutePath}", encProps).use { conn ->
            conn.createStatement().use { st ->
                val quickCheck = st.executeQuery("PRAGMA quick_check;").use { rs ->
                    if (rs.next()) rs.getString(1).orEmpty() else ""
                }
                if (!quickCheck.equals("ok", ignoreCase = true)) {
                    throw DesktopDatabasePackageException("فشل الفحص السريع بعد تشفير القاعدة المستوردة: $quickCheck")
                }

                val existingTables = mutableSetOf<String>()
                st.executeQuery("SELECT name FROM sqlite_master WHERE type='table'").use { rs ->
                    while (rs.next()) {
                        rs.getString(1)?.let { existingTables.add(it) }
                    }
                }
                val ftsSql = st.executeQuery(
                    "SELECT sql FROM sqlite_master WHERE type='table' AND name='${DesktopDatabaseHelper.TABLE_FTS}'"
                ).use { rs ->
                    if (rs.next()) rs.getString(1) else null
                }
                val ftsCols = readPragmaColumnNames(st, "PRAGMA table_info(${DesktopDatabaseHelper.TABLE_FTS})")
                DesktopDatabaseTransferCleaner.validateCoreTablesAndFts5Schema(
                    existingTables = existingTables,
                    ftsMasterSql = ftsSql,
                    ftsColumns = ftsCols
                )

                st.executeQuery(
                    "SELECT COUNT(*) FROM ${DesktopDatabaseHelper.TABLE_FTS} WHERE ${DesktopDatabaseHelper.TABLE_FTS} MATCH 'probe'"
                ).close()

                val actualWs = queryIntScalar(st, "SELECT COUNT(*) FROM ${DesktopDatabaseHelper.TABLE_WORKSPACES}")
                val actualFiles = queryIntScalar(st, "SELECT COUNT(*) FROM ${DesktopDatabaseHelper.TABLE_FILES}")
                val actualSegments = queryIntScalar(st, "SELECT COUNT(*) FROM ${DesktopDatabaseHelper.TABLE_FTS}")
                val actualSegMeta = queryIntScalar(st, "SELECT COUNT(*) FROM ${DesktopDatabaseHelper.TABLE_SEG_META}")
                if (actualWs != expectedWorkspaces ||
                    actualFiles != expectedFiles ||
                    actualSegments != expectedSegments ||
                    actualSegMeta != expectedFiles
                ) {
                    throw DesktopDatabasePackageException("عدم تطابق عدد السجلات بعد تشفير القاعدة المستوردة.")
                }
            }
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

    private fun queryIntScalar(st: Statement, sql: String): Int {
        return st.executeQuery(sql).use { rs ->
            if (rs.next()) rs.getInt(1) else 0
        }
    }

    private fun readPragmaColumnNames(st: Statement, pragmaSql: String): Set<String> {
        val cols = mutableSetOf<String>()
        st.executeQuery(pragmaSql).use { rs ->
            while (rs.next()) {
                cols.add(rs.getString("name").orEmpty().lowercase())
            }
        }
        return cols
    }

    private fun stableFileId(uri: String): Long {
        var h = 1125899906842597L
        for (ch in uri) {
            h = 31L * h + ch.code
        }
        return h and 0x7FFF_FFFF_FFFF_FFFFL
    }

    private fun extractExtensionLower(fileName: String): String {
        return fileName.substringAfterLast('.', "").lowercase().trim()
    }
}
