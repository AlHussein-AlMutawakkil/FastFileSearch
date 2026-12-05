package com.example.fastfilesearch

import com.example.fastfilesearch.model.Workspace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeletedWorkspaceUiStateTest {

    @Test
    fun testSearchUiStateTracksDeletedWorkspaceIdsWithoutRemovingWorkspace() {
        val ws1 = Workspace("ws1", "مجلد ١", "content://ws1", 100L)
        val ws2 = Workspace("ws2", "مجلد ٢", "content://ws2", 200L)

        val defaultState = SearchUiState()
        assertTrue(defaultState.deletedWorkspaceIds.isEmpty())

        val stateWithDeletedSource = defaultState.copy(
            workspaces = listOf(ws1, ws2),
            deletedWorkspaceIds = setOf(ws2.id)
        )
        assertEquals(2, stateWithDeletedSource.workspaces.size)
        assertFalse(ws1.id in stateWithDeletedSource.deletedWorkspaceIds)
        assertTrue(ws2.id in stateWithDeletedSource.deletedWorkspaceIds)
    }

    @Test
    fun testOriginalFileMissingMessageDefined() {
        assertEquals("الملف الأصلي غير متاح على الجهاز", SearchEngine.ORIGINAL_FILE_MISSING_MESSAGE)
    }
}
