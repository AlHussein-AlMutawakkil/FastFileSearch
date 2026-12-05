package com.example.fastfilesearch.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.use
import com.example.fastfilesearch.desktop.engine.DesktopSearchEngine
import com.example.fastfilesearch.desktop.model.IndexProgress
import com.example.fastfilesearch.desktop.model.SearchFilter
import com.example.fastfilesearch.desktop.model.SearchMethod
import com.example.fastfilesearch.desktop.ui.DesktopSystemActions
import com.example.fastfilesearch.desktop.ui.DesktopWorkspacesScreen
import com.example.fastfilesearch.desktop.ui.ProvideDesktopTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.StandardCharsets
import javax.swing.SwingUtilities

@OptIn(ExperimentalComposeUiApi::class)
class DesktopDeletedWorkspaceHandlingTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    @Test
    fun testDeletedFolderOnDiskStaysInAppStopsSyncingAndKeepsSearchableIndex() = runBlocking {
        val baseDir = tempFolder.newFolder("desktop_deleted_ws_base")
        val ws1Dir = tempFolder.newFolder("ws1_active")
        val ws2Dir = tempFolder.newFolder("ws2_deleted")
        val ws3Dir = tempFolder.newFolder("ws3_active")

        File(ws1Dir, "doc1.txt").writeText("ملف العمل الأول النشط", StandardCharsets.UTF_8)
        val deletedTargetFile = File(ws2Dir, "archived_report.txt")
        deletedTargetFile.writeText("تقرير أرشيفي مهم من المجلد الثاني", StandardCharsets.UTF_8)
        File(ws3Dir, "doc3.txt").writeText("ملف القسم الثالث النشط", StandardCharsets.UTF_8)

        val (ws1, ws2, ws3) = DesktopSearchEngine(baseDir = baseDir).use { engine ->
            val a = engine.addWorkspace(ws1Dir)
            val b = engine.addWorkspace(ws2Dir)
            val c = engine.addWorkspace(ws3Dir)
            val sync = engine.syncWorkspaces(listOf(a, b, c))
            assertEquals(3, sync.indexedCount)
            assertTrue(engine.getDeletedWorkspaceIds().isEmpty())
            Triple(a, b, c)
        }

        val originalModified = deletedTargetFile.lastModified()
        val originalLength = deletedTargetFile.length()

        // Simulate user deleting folder 2 from Windows Explorer while leaving folder 1 & folder 3
        assertTrue(ws2Dir.deleteRecursively())
        assertFalse(ws2Dir.exists())

        // Modify folder 1 to verify remaining active folders still sync normally
        File(ws1Dir, "doc1_new.txt").writeText("مستند محدث جديد", StandardCharsets.UTF_8)

        DesktopSearchEngine(baseDir = baseDir).use { reopened ->
            val detected = reopened.detectAndMarkDeletedWorkspaces(includeRestored = true)
            assertTrue(ws2.id in detected)
            assertFalse(ws1.id in detected)
            assertFalse(ws3.id in detected)

            // Workspace entry stays in app (never deleted from Workspaces list)
            val allWorkspaces = reopened.getAllWorkspaces()
            assertEquals(3, allWorkspaces.size)
            assertTrue(allWorkspaces.any { it.id == ws2.id })

            // Syncing runs only for remaining non-deleted folders and never wipes ws2 index
            val resync = reopened.syncWorkspaces(allWorkspaces, checkRestoredSources = false)
            assertEquals(1, resync.indexedCount) // only doc1_new.txt in ws1
            assertEquals(0, resync.deletedCount)

            // Search for deleted folder's content still works normally
            val hits = reopened.search("أرشيفي", SearchFilter(method = SearchMethod.CONTAINS))
            assertEquals(1, hits.size)
            assertEquals("archived_report.txt", hits.first().fileName)

            val ws2Stats = reopened.getIndexStats(ws2.id)
            assertEquals(1, ws2Stats.first)
            assertTrue(ws2Stats.second > 0)

            // Opening vanished file does not crash and fails safely
            val openRes = DesktopSystemActions.openFile(deletedTargetFile.absolutePath)
            assertTrue(openRes.isFailure)

            // User restores the exact same folder back to the same path and name, with the old file intact + 1 new file
            assertTrue(ws2Dir.mkdirs())
            deletedTargetFile.writeText("تقرير أرشيفي مهم من المجلد الثاني", StandardCharsets.UTF_8)
            deletedTargetFile.setLastModified(originalModified)
            assertEquals(originalLength, deletedTargetFile.length())
            File(ws2Dir, "restored_new.txt").writeText("ملف جديد بعد استرجاع المجلد", StandardCharsets.UTF_8)

            // Background-only checks do not search deleted workspaces
            val bgSync = reopened.syncWorkspaces(listOf(ws2), checkRestoredSources = false)
            assertEquals(0, bgSync.totalFound)
            assertTrue(reopened.isWorkspaceSourceDeleted(ws2.id))

            // Opening Workspaces / Startup / Refresh reconciles restored folder automatically, keeps existing entry, and syncs diff only
            val reconciled = reopened.detectAndMarkDeletedWorkspaces(includeRestored = true)
            assertFalse(ws2.id in reconciled)
            assertEquals(3, reopened.getAllWorkspaces().size)

            val restoredSync = reopened.syncWorkspaces(listOf(ws2), checkRestoredSources = true)
            assertEquals(1, restoredSync.skippedCount) // old unchanged file skipped
            assertEquals(1, restoredSync.indexedCount) // only new file indexed
            assertTrue(reopened.search("استرجاع المجلد").any { it.fileName == "restored_new.txt" })

            // Manual deletion inside app removes workspace and clears deleted marker
            assertTrue(reopened.deleteWorkspace(ws2.id))
            assertFalse(reopened.isWorkspaceSourceDeleted(ws2.id))
        }
    }

    @Test
    fun testDesktopWorkspacesScreenRendersDeletedFolderIconCleanly() {
        val baseDir = tempFolder.newFolder("desktop_ws_icon_ui")
        val ws1Dir = tempFolder.newFolder("ui_ws_ok")
        val ws2Dir = tempFolder.newFolder("ui_ws_deleted")

        DesktopSearchEngine(baseDir = baseDir).use { engine ->
            val okWs = engine.addWorkspace(ws1Dir)
            val delWs = engine.addWorkspace(ws2Dir)
            engine.markWorkspaceSourceDeleted(delWs.id)

            SwingUtilities.invokeAndWait {
                ImageComposeScene(
                    width = 960,
                    height = 600,
                    density = Density(1f),
                    layoutDirection = LayoutDirection.Rtl
                ) {
                    ProvideDesktopTheme(isDark = false) {
                        DesktopWorkspacesScreen(
                            workspaces = listOf(okWs, delWs),
                            activeWorkspaceId = null,
                            maxFoldersAllowed = 0,
                            indexProgress = IndexProgress(),
                            filesCount = 10,
                            segmentsCount = 50,
                            statusBanner = null,
                            onAddFolderClick = {},
                            onDeleteWorkspace = {},
                            onRefreshIndex = {},
                            onCancelIndexing = {},
                            deletedWorkspaceIds = setOf(delWs.id)
                        )
                    }
                }.use { scene ->
                    scene.render(10_000_000L)
                }
            }
        }
    }
}
