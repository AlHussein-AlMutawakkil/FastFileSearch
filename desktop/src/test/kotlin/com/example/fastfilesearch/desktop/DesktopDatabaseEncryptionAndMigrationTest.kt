package com.example.fastfilesearch.desktop

import com.example.fastfilesearch.desktop.database.DesktopDatabaseEncryptionException
import com.example.fastfilesearch.desktop.database.DesktopDatabaseHelper
import com.example.fastfilesearch.desktop.database.DesktopDatabaseKeyManager
import com.example.fastfilesearch.desktop.database.DesktopDatabaseMigration
import com.example.fastfilesearch.desktop.engine.DesktopSearchEngine
import com.example.fastfilesearch.desktop.model.FileSegment
import com.example.fastfilesearch.desktop.model.IndexedFileRecord
import com.example.fastfilesearch.desktop.model.SearchFilter
import com.example.fastfilesearch.desktop.model.SearchMethod
import com.example.fastfilesearch.desktop.model.Workspace
import com.example.fastfilesearch.desktop.storage.DesktopAppStorage
import com.example.fastfilesearch.desktop.util.ArabicNormalizer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.MessageDigest
import java.sql.DriverManager
import java.util.Base64

class DesktopDatabaseEncryptionAndMigrationTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    @Test
    fun testWindowsDpapiKeyManagerRoundtripAndPasscodeEnvelopeSeparation() {
        val baseDir = tempFolder.newFolder("dpapi_keys")
        val keyFile = DesktopAppStorage.getIndexKeyFile(baseDir)

        val manager1 = DesktopDatabaseKeyManager(keyFile)
        assertFalse(manager1.hasStoredKey())

        val dek1 = manager1.getOrCreateDatabaseKey()
        assertEquals(32, dek1.size)
        assertTrue(manager1.hasStoredKey())
        assertTrue(keyFile.exists())

        // Raw DEK bytes must NOT appear plaintext inside index.key
        val keyFileText = keyFile.readText(StandardCharsets.UTF_8)
        assertFalse(keyFileText.contains(Base64.getEncoder().encodeToString(dek1)))

        // New instance unwraps the identical 256-bit DEK via Windows DPAPI
        val manager2 = DesktopDatabaseKeyManager(keyFile)
        val dek2 = manager2.getOrCreateDatabaseKey()
        assertArrayEquals(dek1, dek2)

        // App Lock binding wraps the existing DEK without needing to re-encrypt the DB
        assertFalse(manager2.hasPasscodeWrapper())
        val passcode = "SafeSearch#2026".toCharArray()
        manager2.bindPasscodeWrapper(passcode)
        assertTrue(manager2.hasPasscodeWrapper())
        val dekFromPasscode = manager2.unwrapDekWithPasscode(passcode)
        assertArrayEquals(dek1, dekFromPasscode)

        // Wrong passcode fails
        assertThrows(DesktopDatabaseEncryptionException::class.java) {
            manager2.unwrapDekWithPasscode("wrong-pass".toCharArray())
        }

        // Corrupt key file fails clearly instead of regenerating a mismatched key
        keyFile.writeText("wrapped_dek=not_valid_dpapi\n", StandardCharsets.UTF_8)
        assertThrows(DesktopDatabaseEncryptionException::class.java) {
            DesktopDatabaseKeyManager(keyFile).getOrCreateDatabaseKey()
        }
    }

    @Test
    fun testNewEncryptedDatabaseHasNoPlaintextHeaderAndFailsWithoutKey() {
        val baseDir = tempFolder.newFolder("new_enc_db")
        val dbFile = DesktopAppStorage.getIndexDatabaseFile(baseDir)
        val keyFile = DesktopAppStorage.getIndexKeyFile(baseDir)

        DesktopDatabaseHelper(dbFile).use { db ->
            db.insertWorkspace(Workspace("ws1", "العمل", "C:\\Work", 1000L))
            val content = "بيان رواتب الموظفين لشهر مارس ٢٠٢٦"
            db.saveFileAndSegments(
                record = IndexedFileRecord(
                    uri = "C:\\Work\\payroll.xlsx",
                    workspaceId = "ws1",
                    fileName = "payroll.xlsx",
                    mimeType = null,
                    size = 4096L,
                    lastModified = 2000L,
                    indexedAt = 3000L
                ),
                segments = listOf(
                    FileSegment(
                        fileUri = "C:\\Work\\payroll.xlsx",
                        workspaceId = "ws1",
                        fileName = "payroll.xlsx",
                        location = "ورقة: الرواتب، صف: 1",
                        content = content,
                        normalizedContent = ArabicNormalizer.normalize(content)
                    )
                ),
                sheetHeaders = mapOf("الرواتب" to listOf("المعرف", "الاسم", "الراتب"))
            )
        }

        assertTrue(dbFile.exists() && dbFile.length() >= 4096L)
        assertFalse("Encrypted DB must NOT start with SQLite format 3 header", DesktopDatabaseMigration.isPlaintextSqliteDatabase(dbFile))

        val first16 = ByteArray(16)
        dbFile.inputStream().use { it.read(first16) }
        assertNotEquals("SQLite format 3\u0000", String(first16, StandardCharsets.US_ASCII))

        // Opening without key fails cleanly
        assertThrows(Exception::class.java) {
            DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}").use { c ->
                c.createStatement().use { st ->
                    st.executeQuery("SELECT COUNT(*) FROM workspaces;").use { it.next() }
                }
            }
        }

        // Opening with wrong key fails cleanly
        val wrongKey = ByteArray(32) { 0x5A }
        val wrongProps = DesktopDatabaseMigration.buildEncryptedConnectionProperties(wrongKey)
        assertThrows(Exception::class.java) {
            DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}", wrongProps).use { c ->
                c.createStatement().use { st ->
                    st.executeQuery("SELECT COUNT(*) FROM workspaces;").use { it.next() }
                }
            }
        }

        // Removing key file fails cleanly on DesktopDatabaseHelper init instead of wiping index.db
        assertTrue(keyFile.delete())
        val originalSha256 = sha256(dbFile)
        assertThrows(DesktopDatabaseEncryptionException::class.java) {
            DesktopDatabaseHelper(dbFile)
        }
        assertArrayEquals(originalSha256, sha256(dbFile))
    }

    @Test
    fun testArabicFts5SearchModesWorkOnEncryptedDatabase() = runBlocking {
        val baseDir = tempFolder.newFolder("enc_fts5_arabic")
        val wsDir = tempFolder.newFolder("arabic_docs")
        File(wsDir, "memo_ar.txt").writeText(
            "مذكرة اعتماد الميزانية السنوية لإدارة التحول الرقمي\nأَحْمَد السَّعْد - الرياض",
            StandardCharsets.UTF_8
        )

        DesktopSearchEngine(baseDir).use { engine ->
            val ws = engine.addWorkspace(wsDir)
            engine.syncWorkspaces(listOf(ws))

            val exact = engine.search("الميزانية السنوية", SearchFilter(method = SearchMethod.EXACT_PHRASE))
            assertEquals(1, exact.size)
            assertEquals("memo_ar.txt", exact.first().fileName)

            val whole = engine.search("احمد", SearchFilter(method = SearchMethod.WHOLE_WORD))
            assertEquals(1, whole.size)

            val allWords = engine.search("الميزانية التحول", SearchFilter(method = SearchMethod.ALL_WORDS))
            assertEquals(1, allWords.size)

            val contains = engine.search("لسعد", SearchFilter(method = SearchMethod.CONTAINS))
            assertEquals(1, contains.size)
        }
    }

    @Test
    fun testSilentMigrationFromPlaintextWalDatabasePreserves100PercentDataAndSearch() {
        val baseDir = tempFolder.newFolder("silent_migration")
        val dbFile = DesktopAppStorage.getIndexDatabaseFile(baseDir)

        // 1. Construct a real UNENCRYPTED plaintext SQLite WAL database including pending -wal frames
        Class.forName("org.sqlite.JDBC")
        val norm1 = ArabicNormalizer.normalize("عقد صيانة الخوادم والشبكات الرئيسية الرياض")
        val norm2 = ArabicNormalizer.normalize("أَحْمَد إِبْرَاهِيم قسم المالية فاتورة 90210")

        DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}").use { plain ->
            plain.createStatement().use { st ->
                st.execute("PRAGMA journal_mode=WAL;")
                st.execute(
                    """
                    CREATE TABLE workspaces (
                        id TEXT PRIMARY KEY,
                        name TEXT NOT NULL,
                        path TEXT UNIQUE NOT NULL,
                        added_at INTEGER NOT NULL
                    );
                    """.trimIndent()
                )
                st.execute(
                    """
                    CREATE TABLE indexed_files (
                        file_uri TEXT PRIMARY KEY,
                        file_id INTEGER NOT NULL DEFAULT 0,
                        workspace_id TEXT NOT NULL,
                        file_name TEXT NOT NULL,
                        file_type TEXT NOT NULL DEFAULT '',
                        mime_type TEXT,
                        file_size INTEGER NOT NULL,
                        last_modified INTEGER NOT NULL,
                        indexed_at INTEGER NOT NULL
                    );
                    """.trimIndent()
                )
                st.execute(
                    """
                    CREATE TABLE segment_meta (
                        file_uri TEXT PRIMARY KEY,
                        file_id INTEGER NOT NULL,
                        workspace_id TEXT NOT NULL,
                        file_type TEXT NOT NULL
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

                st.execute("INSERT INTO workspaces VALUES ('ws_legacy', 'أرشيف العقود', 'C:\\LegacyContracts', 1700000000);")
                st.execute("INSERT INTO indexed_files VALUES ('C:\\LegacyContracts\\contract.docx', 101, 'ws_legacy', 'contract.docx', 'docx', 'application/docx', 2048, 1700000100, 1700000200);")
                st.execute("INSERT INTO indexed_files VALUES ('C:\\LegacyContracts\\invoices.xlsx', 102, 'ws_legacy', 'invoices.xlsx', 'xlsx', 'application/xlsx', 4096, 1700000300, 1700000400);")
                st.execute("INSERT INTO segment_meta VALUES ('C:\\LegacyContracts\\contract.docx', 101, 'ws_legacy', 'docx');")
                st.execute("INSERT INTO segment_meta VALUES ('C:\\LegacyContracts\\invoices.xlsx', 102, 'ws_legacy', 'xlsx');")
                st.execute("INSERT INTO sheet_headers VALUES ('C:\\LegacyContracts\\invoices.xlsx', 'الفواتير', 'الموظف\tالقسم\tالمبلغ');")
                st.execute("INSERT INTO file_segments_fts VALUES ('ws_legacy', 'C:\\LegacyContracts\\contract.docx', 'contract.docx', 'فقرة 1', 'عقد صيانة الخوادم والشبكات الرئيسية الرياض', '$norm1');")
                st.execute("INSERT INTO file_segments_fts VALUES ('ws_legacy', 'C:\\LegacyContracts\\invoices.xlsx', 'invoices.xlsx', 'ورقة: الفواتير، صف: 2', 'أَحْمَد إِبْرَاهِيم قسم المالية فاتورة 90210', '$norm2');")
                st.execute("PRAGMA user_version = 7;")
            }
        }

        // Confirm starting file is unencrypted plaintext SQLite
        assertTrue(DesktopDatabaseMigration.isPlaintextSqliteDatabase(dbFile))

        // 2. Open via DesktopSearchEngine -> triggers automatic silent migration on boot
        DesktopSearchEngine(baseDir).use { engine ->
            assertFalse(DesktopDatabaseMigration.isPlaintextSqliteDatabase(dbFile))
            val workspaces = engine.getAllWorkspaces()
            assertEquals(1, workspaces.size)
            assertEquals("أرشيف العقود", workspaces.first().name)

            val (filesCount, segmentsCount) = engine.getIndexStats()
            assertEquals(2, filesCount)
            assertEquals(2, segmentsCount)

            val ftsExact = engine.search("صيانة الخوادم", SearchFilter(method = SearchMethod.EXACT_PHRASE))
            assertEquals(1, ftsExact.size)
            assertEquals("contract.docx", ftsExact.first().fileName)

            val arabicExcel = engine.search("احمد ابراهيم", SearchFilter(method = SearchMethod.ALL_WORDS))
            assertEquals(1, arabicExcel.size)
            assertEquals("invoices.xlsx", arabicExcel.first().fileName)
            assertEquals(listOf("الموظف", "القسم", "المبلغ"), arabicExcel.first().columnHeaders)
        }

        // Re-verify migrated file has SQLCipher encrypted header & integrity=ok with DPAPI key
        assertFalse(DesktopDatabaseMigration.isPlaintextSqliteDatabase(dbFile))
        val dek = DesktopDatabaseKeyManager.forBaseDir(baseDir).getOrCreateDatabaseKey()
        val encProps = DesktopDatabaseMigration.buildEncryptedConnectionProperties(dek)
        DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}", encProps).use { conn ->
            conn.createStatement().use { st ->
                val integ = st.executeQuery("PRAGMA integrity_check;").use { if (it.next()) it.getString(1) else "" }
                assertEquals("ok", integ.lowercase())
                val uv = st.executeQuery("PRAGMA user_version;").use { if (it.next()) it.getInt(1) else 0 }
                assertEquals(7, uv)
            }
        }
    }

    @Test
    fun testBatchedMigrationReportsProgressiveFtsPercentages() {
        val baseDir = tempFolder.newFolder("batched_progress_migration")
        val dbFile = DesktopAppStorage.getIndexDatabaseFile(baseDir)

        Class.forName("org.sqlite.JDBC")
        val totalRows = 2650
        DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}").use { plain ->
            plain.createStatement().use { st ->
                st.execute("CREATE TABLE workspaces (id TEXT PRIMARY KEY, name TEXT NOT NULL, path TEXT UNIQUE NOT NULL, added_at INTEGER NOT NULL);")
                st.execute("CREATE TABLE indexed_files (file_uri TEXT PRIMARY KEY, file_id INTEGER NOT NULL DEFAULT 0, workspace_id TEXT NOT NULL, file_name TEXT NOT NULL, file_type TEXT NOT NULL DEFAULT '', mime_type TEXT, file_size INTEGER NOT NULL, last_modified INTEGER NOT NULL, indexed_at INTEGER NOT NULL);")
                st.execute("CREATE TABLE sheet_headers (file_uri TEXT NOT NULL, sheet_name TEXT NOT NULL, headers_text TEXT, PRIMARY KEY (file_uri, sheet_name));")
                st.execute("CREATE VIRTUAL TABLE file_segments_fts USING fts5(workspace_id UNINDEXED, file_uri UNINDEXED, file_name, location UNINDEXED, content UNINDEXED, normalized_content, tokenize = 'unicode61');")
                st.execute("INSERT INTO workspaces VALUES ('ws1', 'اختبار', 'C:\\Batch', 100);")
                st.execute("INSERT INTO indexed_files VALUES ('C:\\Batch\\big.txt', 1, 'ws1', 'big.txt', 'txt', 'text/plain', 1000, 100, 200);")
            }
            plain.autoCommit = false
            plain.prepareStatement("INSERT INTO file_segments_fts VALUES (?, ?, ?, ?, ?, ?)").use { ps ->
                for (i in 1..totalRows) {
                    val content = if (i == 2605) "سجل مميز في الدفعة الثانية تقرير مالي" else "بيانات اختبارية رقم $i"
                    ps.setString(1, "ws1")
                    ps.setString(2, "C:\\Batch\\big.txt")
                    ps.setString(3, "big.txt")
                    ps.setString(4, "سطر $i")
                    ps.setString(5, content)
                    ps.setString(6, ArabicNormalizer.normalize(content))
                    ps.addBatch()
                }
                ps.executeBatch()
            }
            plain.commit()
        }

        val dek = DesktopDatabaseKeyManager.forBaseDir(baseDir).getOrCreateDatabaseKey()
        val reportedFractions = mutableListOf<Float>()
        val reportedDetails = mutableListOf<String>()
        DesktopDatabaseMigration.migratePlaintextToEncryptedIfNeeded(
            dbFile = dbFile,
            dek = dek,
            onProgress = { prog ->
                prog.fraction?.let { reportedFractions.add(it) }
                if (prog.detail.isNotBlank()) reportedDetails.add(prog.detail)
            }
        )

        assertTrue(reportedDetails.any { it.contains("2500 / 2650") })
        assertTrue(reportedDetails.any { it.contains("2650 / 2650") })
        assertTrue(reportedFractions.size >= 5)
        for (idx in 1 until reportedFractions.size) {
            assertTrue(reportedFractions[idx] >= reportedFractions[idx - 1])
        }

        DesktopSearchEngine(baseDir).use { engine ->
            val (files, segments) = engine.getIndexStats()
            assertEquals(1, files)
            assertEquals(totalRows, segments)
            val hits = engine.search("الدفعة الثانية", SearchFilter(method = SearchMethod.EXACT_PHRASE))
            assertEquals(1, hits.size)
        }
    }

    @Test
    fun testFailedMigrationLeavesOriginalPlaintextDatabaseUntouched() {
        val baseDir = tempFolder.newFolder("failed_migration")
        val dbFile = DesktopAppStorage.getIndexDatabaseFile(baseDir)

        Class.forName("org.sqlite.JDBC")
        DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}").use { plain ->
            plain.createStatement().use { st ->
                st.execute("CREATE TABLE workspaces (id TEXT PRIMARY KEY, name TEXT NOT NULL, path TEXT UNIQUE NOT NULL, added_at INTEGER NOT NULL);")
                st.execute("INSERT INTO workspaces VALUES ('ws1', 'بيانات مهمة', 'C:\\Critical', 100);")
            }
        }
        val originalHash = sha256(dbFile)
        val dek = ByteArray(32) { (it + 1).toByte() }

        val err = assertThrows(DesktopDatabaseEncryptionException::class.java) {
            DesktopDatabaseMigration.migratePlaintextToEncryptedIfNeeded(
                dbFile = dbFile,
                dek = dek,
                beforeReplaceHook = { throw IllegalStateException("simulated IO interruption") }
            )
        }
        assertTrue(err.message!!.contains("سليماً"))
        assertTrue(DesktopDatabaseMigration.isPlaintextSqliteDatabase(dbFile))
        assertArrayEquals(originalHash, sha256(dbFile))
        assertFalse(File(baseDir, "index.db.encrypting.tmp").exists())
    }

    private fun sha256(file: File): ByteArray {
        return MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file.toPath()))
    }
}
