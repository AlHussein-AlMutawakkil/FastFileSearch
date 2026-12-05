package com.example.fastfilesearch

import android.content.Context
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.fastfilesearch.model.SearchFilter
import com.example.fastfilesearch.model.SearchMethod
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AppDeletedWorkspaceInstrumentedTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var engine: SearchEngine

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        context.getSharedPreferences("fast_file_search_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        engine = SearchEngine(context, initializeDatabaseImmediately = true)
        engine.clearAll()
    }

    @After
    fun tearDown() {
        engine.clearAll()
        context.getSharedPreferences("fast_file_search_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun testDeletedWorkspaceStaysInAppStopsSyncingAndKeepsSearchResults() = runBlocking {
        val ws1Dir = tempFolder.newFolder("android_ws1")
        val ws2Dir = tempFolder.newFolder("android_ws2")

        File(ws1Dir, "active.txt").writeText("مستند نشط في المجلد الأول")
        val doomedFile = File(ws2Dir, "saved_contract.txt")
        doomedFile.writeText("عقد محفوظ في المجلد المحذوف محلياً")

        val ws1 = engine.addWorkspace(Uri.fromFile(ws1Dir), "المجلد الأول")
        val ws2 = engine.addWorkspace(Uri.fromFile(ws2Dir), "المجلد الثاني")
        engine.setActiveWorkspaceId(null)

        val initial = engine.syncAllWorkspacesIncremental()
        assertEquals(2, initial.indexedCount)
        assertTrue(engine.getDeletedWorkspaceIds().isEmpty())

        val originalMod = doomedFile.lastModified()

        // User deletes ws2 from phone storage (not via app delete button)
        assertTrue(ws2Dir.deleteRecursively())
        File(ws1Dir, "active_added.txt").writeText("ملف إضافي في المجلد النشط")

        val deletedSet = engine.checkAndMarkDeletedWorkspaces(includeRestored = true)
        assertTrue(ws2.id in deletedSet)
        assertFalse(ws1.id in deletedSet)

        // Background sync skips deleted ws2 and syncs remaining active folders without wiping ws2
        val afterSync = engine.syncAllWorkspacesIncremental(checkRestoredSources = false)
        assertEquals(1, afterSync.indexedCount)
        assertEquals(0, afterSync.deletedCount)
        assertEquals(2, engine.getAllWorkspaces().size)

        // Arabic FTS5 search still returns records from deleted folder
        val hits = engine.search("عقد محفوظ", SearchFilter(method = SearchMethod.CONTAINS))
        assertEquals(1, hits.size)
        assertEquals("saved_contract.txt", hits.first().fileName)

        // Attempting to open vanished file fails cleanly without crash
        val openRes = engine.openFile(Uri.fromFile(doomedFile).toString())
        assertTrue(openRes.isFailure)
        assertEquals(SearchEngine.ORIGINAL_FILE_MISSING_MESSAGE, openRes.exceptionOrNull()?.message)

        // User restores the exact same folder back to the same path and name with original file + 1 new file
        assertTrue(ws2Dir.mkdirs())
        doomedFile.writeText("عقد محفوظ في المجلد المحذوف محلياً")
        doomedFile.setLastModified(originalMod)
        File(ws2Dir, "restored_added.txt").writeText("ملف جديد بعد عودة المجلد")

        // Background sync ignores already-deleted workspaces until startup / Workspaces / Refresh
        val bgSkipped = engine.syncWorkspaceIncremental(ws2, checkRestoredSources = false)
        assertEquals(0, bgSkipped.totalFound)
        assertTrue(engine.isWorkspaceSourceDeleted(ws2.id))

        // Startup / Workspaces / Refresh reconciles restored folder automatically and syncs differential only
        val reconciled = engine.checkAndMarkDeletedWorkspaces(includeRestored = true)
        assertFalse(ws2.id in reconciled)
        assertEquals(2, engine.getAllWorkspaces().size)

        val restoredSummary = engine.syncWorkspaceIncremental(ws2, checkRestoredSources = true)
        assertEquals(1, restoredSummary.skippedCount)
        assertEquals(1, restoredSummary.indexedCount)
        assertTrue(engine.search("عودة المجلد").any { it.fileName == "restored_added.txt" })
    }
}
