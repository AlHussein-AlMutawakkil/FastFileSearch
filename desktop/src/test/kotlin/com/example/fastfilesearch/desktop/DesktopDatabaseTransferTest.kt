package com.example.fastfilesearch.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.example.fastfilesearch.desktop.database.DesktopAppDataUsageBreakdown
import com.example.fastfilesearch.desktop.database.DesktopDataUsageHelper
import com.example.fastfilesearch.desktop.database.DesktopDatabaseHelper
import com.example.fastfilesearch.desktop.database.DesktopDatabaseImportInspectResult
import com.example.fastfilesearch.desktop.database.DesktopDatabaseMigration
import com.example.fastfilesearch.desktop.database.DesktopDatabasePackageException
import com.example.fastfilesearch.desktop.database.DesktopDatabasePackageMode
import com.example.fastfilesearch.desktop.database.DesktopDatabaseTransferCleaner
import com.example.fastfilesearch.desktop.database.PortableDatabasePackageCodec
import com.example.fastfilesearch.desktop.engine.DesktopSearchEngine
import com.example.fastfilesearch.desktop.model.SearchFilter
import com.example.fastfilesearch.desktop.model.SearchMethod
import com.example.fastfilesearch.desktop.storage.DesktopAppStorage
import com.example.fastfilesearch.desktop.ui.DesktopDatabaseScreen
import com.example.fastfilesearch.desktop.ui.ProvideDesktopTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.StandardCharsets
import java.sql.DriverManager

@OptIn(ExperimentalComposeUiApi::class)
class DesktopDatabaseTransferTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    @Test
    fun exportAndImportBothExtensionsReplaceIndexCleanlyAndLeaveNoTempFiles() = runBlocking {
        val baseDirA = tempFolder.newFolder("desktop_a")
        val baseDirB = tempFolder.newFolder("desktop_b")
        val ws1Dir = tempFolder.newFolder("ws1")
        val ws2Dir = tempFolder.newFolder("ws2")
        val otherDir = tempFolder.newFolder("ws_other")

        File(ws1Dir, "invoice.txt").writeText("فاتورة المبيعات رقم 98765 العميل أحمد", StandardCharsets.UTF_8)
        File(ws2Dir, "notes.txt").writeText("ملاحظات الاجتماع السنوي والنتائج", StandardCharsets.UTF_8)
        File(otherDir, "stale.txt").writeText("ملف مؤقت سيتم استبداله بالكامل عند الاستيراد", StandardCharsets.UTF_8)

        val ffsdbFile = File(tempFolder.root, "backup_app.${PortableDatabasePackageCodec.EXT_APP_ENCRYPTED}")
        val ffslockFile = File(tempFolder.root, "backup_secret.${PortableDatabasePackageCodec.EXT_PASSWORD_ENCRYPTED}")

        DesktopSearchEngine(baseDir = baseDirA).use { engineA ->
            val w1 = engineA.addWorkspace(ws1Dir)
            val w2 = engineA.addWorkspace(ws2Dir)
            engineA.syncWorkspaces(listOf(w1, w2))

            // Verify app data size breakdown helper sees encrypted DB + excludes tmp dir
            val usage = engineA.getAppDataUsageBreakdown()
            assertTrue(usage.databaseBytes > 0L)
            assertEquals(usage.databaseBytes + usage.aiModelsBytes + usage.settingsAndOtherBytes, usage.totalAppDataBytes)

            // Export .ffsdb (app encrypted, no password)
            engineA.exportEncryptedDatabaseToFile(
                targetFile = ffsdbFile,
                mode = DesktopDatabasePackageMode.APP_ENCRYPTED,
                password = null
            )
            assertTrue(ffsdbFile.exists() && ffsdbFile.length() > PortableDatabasePackageCodec.HEADER_SIZE_BYTES)
            assertFalse(DesktopDatabaseMigration.isPlaintextSqliteDatabase(ffsdbFile))

            // Export .ffslock (password protected, 210k PBKDF2)
            val exportPass = "DesktopSecret#2026".toCharArray()
            engineA.exportEncryptedDatabaseToFile(
                targetFile = ffslockFile,
                mode = DesktopDatabasePackageMode.PASSWORD_PROTECTED,
                password = exportPass
            )
            assertTrue(exportPass.all { it == '\u0000' })
            assertTrue(ffslockFile.exists() && ffslockFile.length() > PortableDatabasePackageCodec.HEADER_SIZE_BYTES)
            assertFalse(DesktopDatabaseMigration.isPlaintextSqliteDatabase(ffslockFile))
            assertFalse(DesktopDatabaseTransferCleaner.getTransferTempRoot(baseDirA).exists())
        }

        // Verify Desktop export contains portable Android-compatible columns (workspaces.uri + export_metadata + FTS5)
        val snapshotVerifyDir = DesktopDatabaseTransferCleaner.createSessionDir(tempFolder.root)
        val verifiedPlain = File(snapshotVerifyDir, "verify.db")
        ffsdbFile.inputStream().use { fis ->
            PortableDatabasePackageCodec.decryptPackageToFile(fis, verifiedPlain, snapshotVerifyDir, null)
        }
        DriverManager.getConnection("jdbc:sqlite:${verifiedPlain.absolutePath}").use { conn ->
            conn.createStatement().use { st ->
                val wsCols = mutableSetOf<String>()
                st.executeQuery("PRAGMA table_info(workspaces)").use { rs ->
                    while (rs.next()) wsCols.add(rs.getString("name").lowercase())
                }
                assertTrue("uri" in wsCols)
                val ftsSql = st.executeQuery("SELECT sql FROM sqlite_master WHERE type='table' AND name='file_segments_fts'").use { rs ->
                    if (rs.next()) rs.getString(1) else ""
                }
                assertTrue(ftsSql.contains("fts5", ignoreCase = true))
                assertTrue(ftsSql.contains("unicode61", ignoreCase = true))
            }
        }
        snapshotVerifyDir.deleteRecursively()

        // Populate engine B with unrelated data and test full replacement + wrong password preservation
        DesktopSearchEngine(baseDir = baseDirB).use { engineB ->
            val otherWs = engineB.addWorkspace(otherDir)
            engineB.syncWorkspaces(listOf(otherWs))
            assertEquals(1, engineB.search("ستبداله").size)

            // 1. .ffslock requires password upfront
            val needPw = engineB.inspectEncryptedDatabaseImport(ffslockFile, password = null)
            assertTrue(needPw is DesktopDatabaseImportInspectResult.PasswordRequired)

            // 2. Wrong password rejects & leaves engineB data completely untouched
            val badPass = "WrongPass99".toCharArray()
            try {
                engineB.inspectEncryptedDatabaseImport(ffslockFile, password = badPass)
                fail("Expected wrong password rejection")
            } catch (ex: DesktopDatabasePackageException) {
                assertTrue(ex.isWrongPassword)
            }
            assertTrue(badPass.all { it == '\u0000' })
            assertEquals(1, engineB.getAllWorkspaces().size)
            assertEquals(1, engineB.search("ستبداله").size)

            // 3. Cancel prepared import cleans staging cache without touching engineB
            val readyForCancel = engineB.inspectEncryptedDatabaseImport(ffsdbFile, password = null)
                as DesktopDatabaseImportInspectResult.Ready
            assertEquals(2, readyForCancel.preview.workspacesCount)
            assertEquals(2, readyForCancel.preview.filesCount)
            assertTrue(readyForCancel.preview.segmentsCount >= 2)
            engineB.cancelPreparedImport(readyForCancel.preview)
            assertFalse(DesktopDatabaseTransferCleaner.getTransferTempRoot(baseDirB).exists())
            assertEquals(1, engineB.search("ستبداله").size)

            // 4. Correct password import replaces index completely (no merge)
            val goodPass = "DesktopSecret#2026".toCharArray()
            val ready = engineB.inspectEncryptedDatabaseImport(ffslockFile, password = goodPass)
                as DesktopDatabaseImportInspectResult.Ready
            assertTrue(goodPass.all { it == '\u0000' })

            val outcome = engineB.applyPreparedDatabaseImport(ready.preview)
            assertEquals(2, outcome.workspacesCount)
            assertEquals(2, outcome.filesCount)
            assertFalse(DesktopDatabaseTransferCleaner.getTransferTempRoot(baseDirB).exists())

            // Stale data from B is gone; imported data from A works immediately
            assertEquals(2, engineB.getAllWorkspaces().size)
            assertEquals(0, engineB.search("ستبداله").size)
            val invoiceHits = engineB.search("98765", SearchFilter(method = SearchMethod.CONTAINS))
            assertEquals(1, invoiceHits.size)
            assertEquals("invoice.txt", invoiceHits.first().fileName)

            // Re-test .ffsdb import too
            val readyApp = engineB.inspectEncryptedDatabaseImport(ffsdbFile, password = null)
                as DesktopDatabaseImportInspectResult.Ready
            engineB.applyPreparedDatabaseImport(readyApp.preview)
            assertEquals(1, engineB.search("السنوي", SearchFilter(method = SearchMethod.CONTAINS)).size)
            assertFalse(DesktopDatabaseTransferCleaner.getTransferTempRoot(baseDirB).exists())
        }
    }

    @Test
    fun truncatedAndTamperedPackagesAreRejectedWithoutHarmingLiveDatabase() = runBlocking {
        val baseDir = tempFolder.newFolder("tamper_live")
        val wsDir = tempFolder.newFolder("tamper_ws")
        File(wsDir, "keep.txt").writeText("بيانات مهمة يجب ألا تتأثر", StandardCharsets.UTF_8)
        val pkgFile = File(tempFolder.root, "tamper_src.${PortableDatabasePackageCodec.EXT_PASSWORD_ENCRYPTED}")

        DesktopSearchEngine(baseDir = baseDir).use { engine ->
            val ws = engine.addWorkspace(wsDir)
            engine.syncWorkspaces(listOf(ws))
            engine.exportEncryptedDatabaseToFile(
                targetFile = pkgFile,
                mode = DesktopDatabasePackageMode.PASSWORD_PROTECTED,
                password = "KeepPassword#1".toCharArray()
            )

            // Corrupt final chunk / truncate package
            val raw = pkgFile.readBytes()
            val truncatedFile = File(tempFolder.root, "truncated.${PortableDatabasePackageCodec.EXT_PASSWORD_ENCRYPTED}")
            truncatedFile.writeBytes(raw.copyOfRange(0, raw.size - 12))
            try {
                engine.inspectEncryptedDatabaseImport(truncatedFile, "KeepPassword#1".toCharArray())
                fail("Expected truncation rejection")
            } catch (_: DesktopDatabasePackageException) {
            }

            // Flip byte in header
            val flipped = raw.copyOf()
            flipped[20] = (flipped[20].toInt() xor 0xFF).toByte()
            val tamperedFile = File(tempFolder.root, "tampered.${PortableDatabasePackageCodec.EXT_PASSWORD_ENCRYPTED}")
            tamperedFile.writeBytes(flipped)
            try {
                engine.inspectEncryptedDatabaseImport(tamperedFile, "KeepPassword#1".toCharArray())
                fail("Expected AAD/GCM tamper rejection")
            } catch (_: DesktopDatabasePackageException) {
            }

            assertFalse(DesktopDatabaseTransferCleaner.getTransferTempRoot(baseDir).exists())
            assertEquals(1, engine.search("بيانات").size)
        }
    }

    @Test
    fun deleteDatabaseAndResetClearsAllIndexDataWhilePreservingPreferences() = runBlocking {
        val baseDir = tempFolder.newFolder("delete_db_base")
        val wsDir = tempFolder.newFolder("delete_db_ws")
        File(wsDir, "sample.txt").writeText("بيانات ستحذف من قاعدة البيانات", StandardCharsets.UTF_8)

        DesktopSearchEngine(baseDir = baseDir).use { engine ->
            engine.setThemeMode("dark")
            val ws = engine.addWorkspace(wsDir)
            engine.setActiveWorkspaceId(ws.id)
            engine.syncWorkspaces(listOf(ws))
            assertEquals(1, engine.getTotalIndexStats().first)
            assertEquals(1, engine.search("ستحذف").size)

            engine.deleteDatabaseAndReset()

            assertTrue(engine.getAllWorkspaces().isEmpty())
            assertTrue(engine.getAllIndexedFiles(null).isEmpty())
            assertTrue(engine.getDeletedWorkspaceIds().isEmpty())
            assertEquals(null, engine.getActiveWorkspaceId())
            assertEquals(Pair(0, 0), engine.getTotalIndexStats())
            assertTrue(engine.search("ستحذف").isEmpty())
            assertEquals("dark", engine.getThemeMode())
            assertFalse(DesktopDatabaseTransferCleaner.getTransferTempRoot(baseDir).exists())
        }
    }

    @Test
    fun androidSchemaBackupImportsCleanlyIntoDesktopMarksSafWorkspacesUnavailableAndBuildsSegmentMeta() = runBlocking {
        // Build a synthetic plaintext snapshot matching Android (:app) schema exactly:
        // workspaces has (id, name, uri, added_at) with content:// SAF URI,
        // indexed_files has NO file_id/file_type, and NO segment_meta table.
        val staging = tempFolder.newFolder("android_sim_stage")
        val androidPlainDb = File(staging, "android_export.db")
        Class.forName("org.sqlite.JDBC")
        DriverManager.getConnection("jdbc:sqlite:${androidPlainDb.absolutePath}").use { conn ->
            conn.createStatement().use { st ->
                st.execute(
                    """
                    CREATE TABLE workspaces (
                        id TEXT PRIMARY KEY,
                        name TEXT NOT NULL,
                        uri TEXT UNIQUE NOT NULL,
                        added_at INTEGER NOT NULL
                    );
                    """.trimIndent()
                )
                st.execute(
                    """
                    CREATE TABLE indexed_files (
                        file_uri TEXT PRIMARY KEY,
                        workspace_id TEXT NOT NULL,
                        file_name TEXT NOT NULL,
                        mime_type TEXT,
                        file_size INTEGER NOT NULL,
                        last_modified INTEGER NOT NULL,
                        indexed_at INTEGER NOT NULL
                    );
                    """.trimIndent()
                )
                st.execute(
                    """
                    CREATE TABLE sheet_headers (
                        file_uri TEXT NOT NULL,
                        sheet_name TEXT NOT NULL,
                        headers_text TEXT,
                        PRIMARY KEY (file_uri, sheet_name)
                    );
                    """.trimIndent()
                )
                st.execute(
                    """
                    CREATE VIRTUAL TABLE file_segments_fts USING fts5(
                        workspace_id UNINDEXED,
                        file_uri UNINDEXED,
                        file_name,
                        location UNINDEXED,
                        content UNINDEXED,
                        normalized_content,
                        tokenize = 'unicode61'
                    );
                    """.trimIndent()
                )
                st.execute(
                    """
                    INSERT INTO workspaces (id, name, uri, added_at)
                    VALUES ('android-ws-1', 'مجلد الهاتف', 'content://com.android.externalstorage.documents/tree/primary%3ADocs', 1700000000000);
                    """.trimIndent()
                )
                st.execute(
                    """
                    INSERT INTO indexed_files (file_uri, workspace_id, file_name, mime_type, file_size, last_modified, indexed_at)
                    VALUES ('content://doc/sheet.xlsx', 'android-ws-1', 'sheet.xlsx', 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet', 4096, 1700000000000, 1700000001000);
                    """.trimIndent()
                )
                st.execute(
                    """
                    INSERT INTO sheet_headers (file_uri, sheet_name, headers_text)
                    VALUES ('content://doc/sheet.xlsx', 'البيانات', 'الاسم	الرصيد');
                    """.trimIndent()
                )
                st.execute(
                    """
                    INSERT INTO file_segments_fts (workspace_id, file_uri, file_name, location, content, normalized_content)
                    VALUES ('android-ws-1', 'content://doc/sheet.xlsx', 'sheet.xlsx', 'ورقة: البيانات، صف 2', 'خالد المنصور | 5500', 'خالد المنصور | 5500');
                    """.trimIndent()
                )
            }
        }

        val crossPkg = File(tempFolder.root, "from_android.${PortableDatabasePackageCodec.EXT_PASSWORD_ENCRYPTED}")
        crossPkg.outputStream().use { fos ->
            PortableDatabasePackageCodec.encryptFileToPackage(
                sourcePlainFile = androidPlainDb,
                outputStream = fos,
                tempWorkingDir = staging,
                mode = DesktopDatabasePackageMode.PASSWORD_PROTECTED,
                password = "CrossPlatformPass!".toCharArray()
            )
        }

        val targetDesktopBase = tempFolder.newFolder("target_desktop")
        DesktopSearchEngine(baseDir = targetDesktopBase).use { desktopEngine ->
            val inspect = desktopEngine.inspectEncryptedDatabaseImport(
                sourceFile = crossPkg,
                password = "CrossPlatformPass!".toCharArray()
            ) as DesktopDatabaseImportInspectResult.Ready

            assertEquals(1, inspect.preview.workspacesCount)
            assertEquals(1, inspect.preview.filesCount)
            assertEquals(1, inspect.preview.segmentsCount)

            desktopEngine.applyPreparedDatabaseImport(inspect.preview)

            // Verify SAF workspace imported cleanly, is marked unavailable/deleted on Desktop, and cannot be wiped by sync
            val importedWorkspaces = desktopEngine.getAllWorkspaces()
            assertEquals(1, importedWorkspaces.size)
            assertEquals("مجلد الهاتف", importedWorkspaces.first().name)
            assertTrue("android-ws-1" in desktopEngine.getDeletedWorkspaceIds())

            val syncResult = desktopEngine.syncWorkspaces(importedWorkspaces, checkRestoredSources = true)
            assertEquals(0, syncResult.deletedCount)
            assertEquals(0, syncResult.indexedCount)

            // Verify type counts, file_id/file_type backfill, segment_meta population, sheet headers, and FTS5 search!
            val typeCounts = desktopEngine.getIndexedTypeCounts(null)
            assertEquals(1, typeCounts["xlsx"])
            val hits = desktopEngine.search("المنصور", SearchFilter(method = SearchMethod.CONTAINS))
            assertEquals(1, hits.size)
            assertEquals("sheet.xlsx", hits.first().fileName)
            assertEquals(listOf("الاسم", "الرصيد"), hits.first().columnHeaders)
            assertFalse(DesktopDatabaseTransferCleaner.getTransferTempRoot(targetDesktopBase).exists())
        }
    }

    @Test
    fun rollbackPreservesOriginalEncryptedDbOnSwapFailureAndRecoversOnStartup() {
        val baseDir = tempFolder.newFolder("rollback_desktop")
        val dbFile = DesktopAppStorage.getIndexDatabaseFile(baseDir)
        val original = "ORIGINAL_DESKTOP_CIPHER_DB".toByteArray()
        val corruptNew = "CORRUPT_CANDIDATE".toByteArray()
        dbFile.writeBytes(original)

        val candidate = File(baseDir, "index.db.importing.tmp").apply { writeBytes(corruptNew) }
        try {
            DesktopDatabaseTransferCleaner.executeAtomicSwapWithRollback(
                dbFile = dbFile,
                encryptedTempDb = candidate,
                closeLiveConnections = {},
                reopenAndVerify = {
                    if (dbFile.readBytes().contentEquals(corruptNew)) {
                        throw IllegalStateException("Corrupted reopened DB")
                    }
                }
            )
            fail("Expected failure on corrupted open")
        } catch (_: IllegalStateException) {
        }
        assertArrayEquals(original, dbFile.readBytes())
        assertFalse(File(baseDir, "index.db.rollback.bak").exists())

        // Crash recovery when rollback.bak exists and index.db is missing
        val rollbackBak = File(baseDir, "index.db.rollback.bak").apply { writeBytes(original) }
        dbFile.delete()
        val staleSession = DesktopDatabaseTransferCleaner.createSessionDir(baseDir)
        File(staleSession, "stale.tmp").writeBytes(byteArrayOf(1, 2, 3))

        DesktopDatabaseTransferCleaner.cleanupStartupArtifactsAndRecoverRollback(dbFile, baseDir) { true }
        assertArrayEquals(original, dbFile.readBytes())
        assertFalse(rollbackBak.exists())
        assertFalse(DesktopDatabaseTransferCleaner.getTransferTempRoot(baseDir).exists())
    }

    @Test
    fun deleteDatabaseViaCleanRebuildEmitsPercentageProgressAndShrinksDiskSizeImmediately() = runBlocking {
        assertEquals("512 B", DesktopDataUsageHelper.formatBytesEnglish(512L))
        assertEquals("2.0 KB", DesktopDataUsageHelper.formatBytesEnglish(2048L))
        assertEquals("3.50 MB", DesktopDataUsageHelper.formatBytesEnglish(3L * 1024L * 1024L + 512L * 1024L))
        assertEquals("1.25 GB", DesktopDataUsageHelper.formatBytesEnglish(1L * 1024L * 1024L * 1024L + 256L * 1024L * 1024L))

        val baseDir = tempFolder.newFolder("desktop_delete_shrink")
        val docsDir = tempFolder.newFolder("docs_for_delete")
        repeat(25) { idx ->
            File(docsDir, "report_$idx.txt").writeText(
                List(200) { line -> "سجل المعاملة المالية رقم ${idx * 1000 + line} في النظام المركزي السريع" }
                    .joinToString("\n"),
                StandardCharsets.UTF_8
            )
        }

        DesktopSearchEngine(baseDir = baseDir).use { engine ->
            val ws = engine.addWorkspace(docsDir)
            engine.syncWorkspaces(listOf(ws))
            val beforeStats = engine.getTotalIndexStats()
            val beforeBytes = engine.getAppDataUsageBreakdown().databaseBytes
            assertTrue(beforeStats.first == 25)
            assertTrue(beforeStats.second > 0)
            assertTrue(beforeBytes > 128 * 1024L)

            val progressEvents = mutableListOf<Float>()
            engine.deleteDatabaseAndReset { p, _ -> progressEvents.add(p) }

            assertTrue(progressEvents.isNotEmpty())
            assertEquals(1.0f, progressEvents.last(), 0.001f)
            for (i in 1 until progressEvents.size) {
                assertTrue(progressEvents[i] >= progressEvents[i - 1])
            }

            val afterStats = engine.getTotalIndexStats()
            val afterBytes = engine.getAppDataUsageBreakdown().databaseBytes
            assertEquals(0, afterStats.first)
            assertEquals(0, afterStats.second)
            assertTrue(engine.getAllWorkspaces().isEmpty())
            assertTrue("Expected database bytes to shrink after clean rebuild ($afterBytes < $beforeBytes)", afterBytes < beforeBytes)
        }
    }

    @Test
    fun desktopDatabaseScreenRendersCleanlyInBothThemes() {
        listOf(false, true).forEach { isDark ->
            listOf(false, true).forEach { busy ->
                ImageComposeScene(width = 1000, height = 760, density = Density(1f)) {
                    ProvideDesktopTheme(isDark = isDark) {
                        DesktopDatabaseScreen(
                            ownerFrame = null,
                            dataUsageBreakdown = DesktopAppDataUsageBreakdown(1024L * 1024L * 5, 1024L * 1024L * 2, 4096L),
                            workspacesCount = 2,
                            totalFilesCount = 120,
                            totalSegmentsCount = 4500,
                            isTransferBusy = busy,
                            transferProgress = if (busy) 0.64f else null,
                            transferStatus = if (busy) "جارٍ التصدير..." else null,
                            statusBanner = null,
                            statusIsError = false,
                            pendingImportFileName = null,
                            pendingImportRequiresPassword = false,
                            pendingImportPasswordError = null,
                            pendingImportPreview = null,
                            onDismissStatusBanner = {},
                            onRefreshStorageUsage = {},
                            onExportDatabase = { _, _, _ -> },
                            onImportFileSelected = {},
                            onSubmitImportPassword = {},
                            onConfirmPreparedImport = {},
                            onDismissImportDialogs = {},
                            onDeleteDatabase = {}
                        )
                    }
                }.use { scene ->
                    val img = scene.render()
                    assertEquals(1000, img.width)
                    assertEquals(760, img.height)
                }
            }
        }
    }
}
