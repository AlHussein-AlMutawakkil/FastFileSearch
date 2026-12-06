package com.example.fastfilesearch

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.example.fastfilesearch.ai.AiInstructionPreset
import com.example.fastfilesearch.ai.AiInstructionPresetCodec
import com.example.fastfilesearch.database.AppDataUsageBreakdown
import com.example.fastfilesearch.database.AppDataUsageHelper
import com.example.fastfilesearch.database.AppDatabaseTransferManager
import com.example.fastfilesearch.database.DatabaseImportInspectResult
import com.example.fastfilesearch.database.DatabaseImportOutcome
import com.example.fastfilesearch.database.DatabaseImportPreview
import com.example.fastfilesearch.database.DatabaseInitProgress
import com.example.fastfilesearch.database.DatabasePackageMode
import com.example.fastfilesearch.database.DatabaseTransferTempCleaner
import com.example.fastfilesearch.database.SearchDatabaseHelper
import com.example.fastfilesearch.model.FileSegment
import com.example.fastfilesearch.model.IndexedFileRecord
import com.example.fastfilesearch.model.SearchFilter
import com.example.fastfilesearch.model.SearchHistoryCodec
import com.example.fastfilesearch.model.SearchMethod
import com.example.fastfilesearch.model.SearchResult
import com.example.fastfilesearch.model.Workspace
import com.example.fastfilesearch.parser.FileParserDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

data class IndexProgress(
    val current: Int = 0,
    val total: Int = 0,
    val currentFileName: String = "",
    val isIndexing: Boolean = false,
    val statusMessage: String = ""
)

data class SyncSummary(
    val totalFound: Int = 0,
    val indexedCount: Int = 0,
    val skippedCount: Int = 0,
    val deletedCount: Int = 0
) {
    operator fun plus(other: SyncSummary): SyncSummary {
        return SyncSummary(
            totalFound = this.totalFound + other.totalFound,
            indexedCount = this.indexedCount + other.indexedCount,
            skippedCount = this.skippedCount + other.skippedCount,
            deletedCount = this.deletedCount + other.deletedCount
        )
    }
}

data class DiscoveredFile(
    val uri: Uri,
    val name: String,
    val size: Long,
    val lastModified: Long,
    val mimeType: String?
)

class SearchEngine(
    private val context: Context,
    initializeDatabaseImmediately: Boolean = true
) {

    companion object {
        private const val TAG = "SearchEngine"
        private const val PREFS_NAME = "fast_file_search_prefs"
        private const val KEY_FOLDER_URI = "saved_folder_uri"
        private const val KEY_FOLDER_NAME = "saved_folder_name"
        private const val KEY_ACTIVE_WORKSPACE_ID = "active_workspace_id"
        private const val KEY_BACKGROUND_SYNC_ENABLED = "background_sync_enabled"
        private const val KEY_DELETED_WORKSPACE_IDS = "deleted_workspace_ids"
        private const val KEY_STRETCH_SINGLE_COLUMN = "stretch_single_column"
        private const val KEY_SHOW_ALL_ROWS = "show_all_rows"
        private const val KEY_VERTICAL_COPY_FORMAT = "vertical_copy_format"
        private const val KEY_EXPAND_FULL_CELL_TEXT = "expand_full_cell_text"
        private const val KEY_APP_THEME = "app_theme"
        private const val KEY_DEFAULT_SEARCH_METHOD = "default_search_method"
        private const val KEY_SEARCH_HISTORY_ENABLED = "search_history_enabled"
        private const val KEY_SEARCH_HISTORY = "search_history_list"
        private const val KEY_AI_ENABLED = "local_ai_enabled"
        private const val KEY_AI_INSTRUCTION_PRESETS = "local_ai_instruction_presets"
        private const val KEY_ACTIVE_AI_INSTRUCTION_PRESET_ID = "active_local_ai_instruction_preset_id"
        private const val PARALLEL_WORKERS = 4

        const val ORIGINAL_FILE_MISSING_MESSAGE = "الملف الأصلي غير متاح على الجهاز"
    }

    private val dbHelper = SearchDatabaseHelper.getInstance(context, autoInitialize = initializeDatabaseImmediately)
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    val databaseInitProgressFlow: StateFlow<DatabaseInitProgress>
        get() = dbHelper.initProgressFlow

    private val syncMutex = Mutex()

    init {
        if (initializeDatabaseImmediately) {
            migrateLegacyFolderIfNeeded()
        }
    }

    fun ensureDatabaseInitialized(): Boolean {
        val ok = dbHelper.ensureInitialized()
        if (ok) {
            migrateLegacyFolderIfNeeded()
        }
        return ok
    }

    fun getDatabaseError(): String? = dbHelper.getInitializationError()

    fun retryDatabaseInitialization(): Boolean {
        val ok = dbHelper.retryInitialization()
        if (ok) {
            migrateLegacyFolderIfNeeded()
        }
        return ok
    }

    /**
     * Requirement 1: Migration: If user previously had a saved folder, migrate it safely to the first Workspace.
     */
    private fun migrateLegacyFolderIfNeeded() {
        if (!dbHelper.isReady()) return
        try {
            val existingWorkspaces = dbHelper.getAllWorkspaces()
            if (existingWorkspaces.isEmpty()) {
                val legacyUriStr = prefs.getString(KEY_FOLDER_URI, null)
                val legacyName = prefs.getString(KEY_FOLDER_NAME, "") ?: ""
                if (!legacyUriStr.isNullOrBlank()) {
                    val uri = Uri.parse(legacyUriStr)
                    val name = if (legacyName.isNotBlank()) legacyName else (uri.lastPathSegment ?: "مجلد المستندات")
                    val workspace = Workspace(
                        id = UUID.randomUUID().toString(),
                        name = name,
                        uri = legacyUriStr,
                        addedAt = System.currentTimeMillis()
                    )
                    dbHelper.insertWorkspace(workspace)
                    setActiveWorkspaceId(workspace.id)
                    Log.i(TAG, "Successfully migrated legacy folder to Workspace: ${workspace.name}")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error during legacy folder migration", e)
        }
    }

    // ==========================================
    // WORKSPACES API
    // ==========================================

    fun getAllWorkspaces(): List<Workspace> {
        return dbHelper.getAllWorkspaces()
    }

    fun getWorkspace(id: String): Workspace? {
        return dbHelper.getWorkspace(id)
    }

    fun isMatchingWorkspaceUri(existingUriString: String, pickedUri: Uri): Boolean {
        if (existingUriString == pickedUri.toString()) return true
        return try {
            val existingUri = Uri.parse(existingUriString)
            if (existingUri.scheme.equals("content", ignoreCase = true) &&
                pickedUri.scheme.equals("content", ignoreCase = true) &&
                existingUri.authority == pickedUri.authority
            ) {
                DocumentsContract.getTreeDocumentId(existingUri) == DocumentsContract.getTreeDocumentId(pickedUri)
            } else {
                false
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun findMatchingWorkspace(uri: Uri): Workspace? {
        return dbHelper.getAllWorkspaces().firstOrNull { isMatchingWorkspaceUri(it.uri, uri) }
    }

    fun addWorkspace(uri: Uri, folderName: String = ""): Workspace {
        val existing = findMatchingWorkspace(uri)
        // Persist SAF permissions
        try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, flags)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to take persistable URI permission for $uri", e)
        }

        if (existing != null) {
            clearWorkspaceSourceDeleted(existing.id)
            return existing
        }

        val resolvedName = if (folderName.isNotBlank()) {
            folderName
        } else {
            val docFile = DocumentFile.fromTreeUri(context, uri)
            docFile?.name ?: uri.lastPathSegment ?: "مجلد محدد"
        }

        val workspace = Workspace(
            id = UUID.randomUUID().toString(),
            name = resolvedName,
            uri = uri.toString(),
            addedAt = System.currentTimeMillis()
        )
        dbHelper.insertWorkspace(workspace)
        clearWorkspaceSourceDeleted(workspace.id)

        // Set as active workspace if none was active
        if (getActiveWorkspaceId() == null) {
            setActiveWorkspaceId(workspace.id)
        }

        return workspace
    }

    fun renameWorkspace(id: String, newName: String): Boolean {
        return dbHelper.renameWorkspace(id, newName)
    }

    fun deleteWorkspace(id: String): Boolean {
        return deleteWorkspaceWithStats(id).deleted
    }

    fun deleteWorkspaceWithStats(id: String): SearchDatabaseHelper.WorkspaceDeleteStats {
        val stats = dbHelper.deleteWorkspaceWithStats(id)
        clearWorkspaceSourceDeleted(id)
        if (getActiveWorkspaceId() == id) {
            val remaining = dbHelper.getAllWorkspaces()
            setActiveWorkspaceId(remaining.firstOrNull()?.id)
        }
        return stats
    }

    fun getDeletedWorkspaceIds(): Set<String> {
        return (prefs.getStringSet(KEY_DELETED_WORKSPACE_IDS, emptySet()) ?: emptySet()).toSet()
    }

    fun isWorkspaceSourceDeleted(workspaceId: String): Boolean {
        return workspaceId in getDeletedWorkspaceIds()
    }

    fun markWorkspaceSourceDeleted(workspaceId: String) {
        val updated = HashSet(getDeletedWorkspaceIds())
        if (updated.add(workspaceId)) {
            prefs.edit().putStringSet(KEY_DELETED_WORKSPACE_IDS, updated).apply()
        }
    }

    fun clearWorkspaceSourceDeleted(workspaceId: String) {
        val updated = HashSet(getDeletedWorkspaceIds())
        if (updated.remove(workspaceId)) {
            prefs.edit().putStringSet(KEY_DELETED_WORKSPACE_IDS, updated).apply()
        }
    }

    fun isWorkspaceSourceAvailable(workspace: Workspace): Boolean {
        if (!DatabaseTransferTempCleaner.isUriLikelyAvailableOnAndroidScheme(workspace.uri)) {
            return false
        }
        return try {
            val uri = Uri.parse(workspace.uri)
            if (uri.scheme.equals("file", ignoreCase = true)) {
                val path = uri.path ?: return false
                val dir = java.io.File(path)
                return dir.exists() && dir.isDirectory
            }
            val hasPermission = context.contentResolver.persistedUriPermissions.any {
                it.uri == uri && it.isReadPermission
            }
            if (!hasPermission) return false
            val docFile = DocumentFile.fromTreeUri(context, uri)
            docFile != null && docFile.exists() && docFile.isDirectory
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Reconciles workspace source availability:
     * - Missing active workspaces are marked as deleted (without wiping indexed rows).
     * - If [includeRestored] is true and a previously-deleted workspace directory returns at the
     *   same path and name with accessible permissions, its deleted marker is cleared so normal
     *   icon and differential sync resume.
     */
    fun checkAndMarkDeletedWorkspaces(
        workspaces: List<Workspace> = dbHelper.getAllWorkspaces(),
        includeRestored: Boolean = true
    ): Set<String> {
        val updated = HashSet(getDeletedWorkspaceIds())
        var changed = false
        for (ws in workspaces) {
            val available = isWorkspaceSourceAvailable(ws)
            if (available && includeRestored && ws.id in updated) {
                updated.remove(ws.id)
                changed = true
            } else if (!available && ws.id !in updated) {
                updated.add(ws.id)
                changed = true
            }
        }
        if (changed) {
            if (updated.isEmpty()) {
                prefs.edit().remove(KEY_DELETED_WORKSPACE_IDS).apply()
            } else {
                prefs.edit().putStringSet(KEY_DELETED_WORKSPACE_IDS, updated).apply()
            }
        }
        return updated.toSet()
    }

    fun getActiveWorkspaceId(): String? {
        val active = prefs.getString(KEY_ACTIVE_WORKSPACE_ID, null)
        if (active != null) {
            val exists = dbHelper.getWorkspace(active) != null
            if (!exists) {
                val first = dbHelper.getAllWorkspaces().firstOrNull()
                setActiveWorkspaceId(first?.id)
                return first?.id
            }
        }
        return active
    }

    fun setActiveWorkspaceId(id: String?) {
        if (id == null) {
            prefs.edit().remove(KEY_ACTIVE_WORKSPACE_ID).apply()
        } else {
            prefs.edit().putString(KEY_ACTIVE_WORKSPACE_ID, id).apply()
        }
    }

    fun getActiveWorkspace(): Workspace? {
        val id = getActiveWorkspaceId() ?: return null
        return dbHelper.getWorkspace(id)
    }

    fun isBackgroundSyncEnabled(): Boolean {
        return prefs.getBoolean(KEY_BACKGROUND_SYNC_ENABLED, true)
    }

    fun setBackgroundSyncEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BACKGROUND_SYNC_ENABLED, enabled).apply()
    }

    fun isAiEnabled(): Boolean {
        return prefs.getBoolean(KEY_AI_ENABLED, true)
    }

    fun setAiEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AI_ENABLED, enabled).apply()
    }

    fun getAiInstructionPresets(): List<AiInstructionPreset> {
        val raw = prefs.getString(KEY_AI_INSTRUCTION_PRESETS, null)
        return AiInstructionPresetCodec.decode(raw)
    }

    fun saveAiInstructionPresets(presets: List<AiInstructionPreset>) {
        prefs.edit().putString(KEY_AI_INSTRUCTION_PRESETS, AiInstructionPresetCodec.encode(presets)).apply()
    }

    fun getActiveAiInstructionPresetId(): String {
        return prefs.getString(KEY_ACTIVE_AI_INSTRUCTION_PRESET_ID, AiInstructionPreset.DEFAULT_PRESET_ID)
            ?: AiInstructionPreset.DEFAULT_PRESET_ID
    }

    fun setActiveAiInstructionPresetId(id: String) {
        prefs.edit().putString(KEY_ACTIVE_AI_INSTRUCTION_PRESET_ID, id).apply()
    }

    fun getActiveAiInstructionPreset(): AiInstructionPreset {
        val presets = getAiInstructionPresets()
        val activeId = getActiveAiInstructionPresetId()
        return presets.firstOrNull { it.id == activeId } ?: AiInstructionPreset.DEFAULT
    }

    // ==========================================
    // PREFERENCES
    // ==========================================

    fun isStretchSingleColumn(): Boolean {
        return prefs.getBoolean(KEY_STRETCH_SINGLE_COLUMN, true)
    }

    fun setStretchSingleColumn(stretch: Boolean) {
        prefs.edit().putBoolean(KEY_STRETCH_SINGLE_COLUMN, stretch).apply()
    }

    fun isShowAllRows(): Boolean {
        return prefs.getBoolean(KEY_SHOW_ALL_ROWS, true)
    }

    fun setShowAllRows(showAll: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_ALL_ROWS, showAll).apply()
    }

    fun isVerticalCopyFormat(): Boolean {
        return prefs.getBoolean(KEY_VERTICAL_COPY_FORMAT, true)
    }

    fun setVerticalCopyFormat(vertical: Boolean) {
        prefs.edit().putBoolean(KEY_VERTICAL_COPY_FORMAT, vertical).apply()
    }

    fun isExpandFullCellText(): Boolean {
        return prefs.getBoolean(KEY_EXPAND_FULL_CELL_TEXT, true)
    }

    fun setExpandFullCellText(expand: Boolean) {
        prefs.edit().putBoolean(KEY_EXPAND_FULL_CELL_TEXT, expand).apply()
    }

    fun getAppTheme(): String {
        return prefs.getString(KEY_APP_THEME, "system") ?: "system"
    }

    fun setAppTheme(theme: String) {
        prefs.edit().putString(KEY_APP_THEME, theme).apply()
    }

    fun getDefaultSearchMethod(): SearchMethod {
        val raw = prefs.getString(KEY_DEFAULT_SEARCH_METHOD, null)
        return SearchMethod.fromStoredName(raw)
    }

    fun setDefaultSearchMethod(method: SearchMethod) {
        prefs.edit().putString(KEY_DEFAULT_SEARCH_METHOD, method.name).apply()
    }

    fun isSearchHistoryEnabled(): Boolean {
        return prefs.getBoolean(KEY_SEARCH_HISTORY_ENABLED, true)
    }

    fun setSearchHistoryEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SEARCH_HISTORY_ENABLED, enabled).apply()
    }

    fun getSearchHistory(): List<String> {
        return SearchHistoryCodec.decode(prefs.getString(KEY_SEARCH_HISTORY, null))
    }

    fun addSearchHistory(query: String, minLength: Int = 2): List<String> {
        val current = getSearchHistory()
        val updated = SearchHistoryCodec.record(current, query, minLength = minLength)
        if (updated != current) {
            prefs.edit().putString(KEY_SEARCH_HISTORY, SearchHistoryCodec.encode(updated)).apply()
        }
        return updated
    }

    fun removeSearchHistoryItem(query: String): List<String> {
        val updated = getSearchHistory().filterNot { it == query }
        prefs.edit().putString(KEY_SEARCH_HISTORY, SearchHistoryCodec.encode(updated)).apply()
        return updated
    }

    fun clearSearchHistory() {
        prefs.edit().remove(KEY_SEARCH_HISTORY).apply()
    }

    // ==========================================
    // INCREMENTAL DIFFERENTIAL INDEXING
    // ==========================================

    /**
     * Requirement 2: Smart incremental indexing for a single workspace.
     * Uses Mutex to prevent concurrent sync operations.
     */
    suspend fun syncWorkspaceIncremental(
        workspace: Workspace,
        checkRestoredSources: Boolean = true,
        onProgress: (IndexProgress) -> Unit = {}
    ): SyncSummary = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            val wasDeleted = isWorkspaceSourceDeleted(workspace.id)
            if (wasDeleted && !checkRestoredSources) {
                return@withContext SyncSummary()
            }
            val uri = Uri.parse(workspace.uri)

            if (!isWorkspaceSourceAvailable(workspace)) {
                Log.w(TAG, "Workspace source deleted or unavailable; preserving index for: ${workspace.name}")
                markWorkspaceSourceDeleted(workspace.id)
                return@withContext SyncSummary()
            }
            if (wasDeleted) {
                clearWorkspaceSourceDeleted(workspace.id)
            }

            onProgress(
                IndexProgress(
                    current = 0,
                    total = 0,
                    isIndexing = true,
                    statusMessage = "فحص التغييرات في ${workspace.name}..."
                )
            )

            // 1. Discover current files in folder
            val discoveredFiles = scanDirectoryTree(uri)
            if (discoveredFiles.isEmpty() && !isWorkspaceSourceAvailable(workspace)) {
                markWorkspaceSourceDeleted(workspace.id)
                onProgress(IndexProgress(isIndexing = false))
                return@withContext SyncSummary()
            }
            val discoveredMap = discoveredFiles.associateBy { it.uri.toString() }

            // 2. Load existing records for this workspace
            val existingMap = dbHelper.getIndexedFiles(workspace.id)

            // 3. Differential comparison
            val toAdd = mutableListOf<DiscoveredFile>()
            val toUpdate = mutableListOf<DiscoveredFile>()
            val toDelete = mutableListOf<String>()
            var skippedCount = 0

            for (discovered in discoveredFiles) {
                val exist = existingMap[discovered.uri.toString()]
                if (exist == null) {
                    toAdd.add(discovered)
                } else if (exist.size != discovered.size || exist.lastModified != discovered.lastModified) {
                    toUpdate.add(discovered)
                } else {
                    skippedCount++
                }
            }

            for (existUri in existingMap.keys) {
                if (!discoveredMap.containsKey(existUri)) {
                    toDelete.add(existUri)
                }
            }

            // 4. Delete removed files from index
            for (delUri in toDelete) {
                dbHelper.deleteFileIndex(delUri)
            }

            // 5. Index new and modified files
            val filesToIndex = toAdd + toUpdate
            val totalToIndex = filesToIndex.size
            val processedCounter = AtomicInteger(0)

            if (totalToIndex > 0) {
                onProgress(
                    IndexProgress(
                        current = 0,
                        total = totalToIndex,
                        isIndexing = true,
                        statusMessage = "مزامنة $totalToIndex ملف في ${workspace.name}..."
                    )
                )

                val semaphore = Semaphore(PARALLEL_WORKERS)
                coroutineScope {
                    filesToIndex.map { file ->
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                val count = processedCounter.incrementAndGet()
                                onProgress(
                                    IndexProgress(
                                        current = count,
                                        total = totalToIndex,
                                        currentFileName = file.name,
                                        isIndexing = true,
                                        statusMessage = "فهرسة (${count}/$totalToIndex): ${file.name}"
                                    )
                                )
                                // Delete old chunks if updating
                                if (existingMap.containsKey(file.uri.toString())) {
                                    dbHelper.deleteFileChunks(file.uri.toString())
                                }
                                indexSingleFile(workspace.id, file)
                            }
                        }
                    }.awaitAll()
                }
            }

            onProgress(
                IndexProgress(
                    current = totalToIndex,
                    total = totalToIndex,
                    isIndexing = false,
                    statusMessage = "اكتملت مزامنة ${workspace.name}"
                )
            )

            SyncSummary(
                totalFound = discoveredFiles.size,
                indexedCount = totalToIndex,
                skippedCount = skippedCount,
                deletedCount = toDelete.size
            )
        }
    }

    /**
     * Requirement 2 & 3: Incremental differential indexing for ALL workspaces.
     */
    suspend fun syncAllWorkspacesIncremental(
        checkRestoredSources: Boolean = true,
        onProgress: (IndexProgress) -> Unit = {}
    ): SyncSummary = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            val workspaces = dbHelper.getAllWorkspaces()
            val deletedIds = checkAndMarkDeletedWorkspaces(
                workspaces = workspaces,
                includeRestored = checkRestoredSources
            )
            val activeWorkspaces = workspaces.filterNot { it.id in deletedIds }
            var totalSummary = SyncSummary()

            for ((index, ws) in activeWorkspaces.withIndex()) {
                if (!isWorkspaceSourceAvailable(ws)) {
                    Log.w(TAG, "Marking missing workspace source as deleted; preserving index: ${ws.name}")
                    markWorkspaceSourceDeleted(ws.id)
                    continue
                }

                onProgress(
                    IndexProgress(
                        current = index,
                        total = activeWorkspaces.size,
                        isIndexing = true,
                        statusMessage = "مزامنة [${index + 1}/${activeWorkspaces.size}]: ${ws.name}"
                    )
                )

                // Call inner logic directly (since mutex is already locked)
                val summary = internalSyncWorkspace(ws, checkRestoredSources, onProgress)
                totalSummary += summary
            }

            onProgress(
                IndexProgress(
                    current = activeWorkspaces.size,
                    total = activeWorkspaces.size,
                    isIndexing = false,
                    statusMessage = "اكتملت المزامنة لجميع المجلدات"
                )
            )

            totalSummary
        }
    }

    private suspend fun internalSyncWorkspace(
        workspace: Workspace,
        checkRestoredSources: Boolean,
        onProgress: (IndexProgress) -> Unit
    ): SyncSummary {
        val wasDeleted = isWorkspaceSourceDeleted(workspace.id)
        if (wasDeleted && !checkRestoredSources) return SyncSummary()
        if (!isWorkspaceSourceAvailable(workspace)) {
            markWorkspaceSourceDeleted(workspace.id)
            return SyncSummary()
        }
        if (wasDeleted) {
            clearWorkspaceSourceDeleted(workspace.id)
        }
        val uri = Uri.parse(workspace.uri)
        val discoveredFiles = scanDirectoryTree(uri)
        if (discoveredFiles.isEmpty() && !isWorkspaceSourceAvailable(workspace)) {
            markWorkspaceSourceDeleted(workspace.id)
            return SyncSummary()
        }
        val discoveredMap = discoveredFiles.associateBy { it.uri.toString() }
        val existingMap = dbHelper.getIndexedFiles(workspace.id)

        val toAdd = mutableListOf<DiscoveredFile>()
        val toUpdate = mutableListOf<DiscoveredFile>()
        val toDelete = mutableListOf<String>()
        var skippedCount = 0

        for (discovered in discoveredFiles) {
            val exist = existingMap[discovered.uri.toString()]
            if (exist == null) {
                toAdd.add(discovered)
            } else if (exist.size != discovered.size || exist.lastModified != discovered.lastModified) {
                toUpdate.add(discovered)
            } else {
                skippedCount++
            }
        }

        for (existUri in existingMap.keys) {
            if (!discoveredMap.containsKey(existUri)) {
                toDelete.add(existUri)
            }
        }

        for (delUri in toDelete) {
            dbHelper.deleteFileIndex(delUri)
        }

        val filesToIndex = toAdd + toUpdate
        val totalToIndex = filesToIndex.size
        val processedCounter = AtomicInteger(0)

        if (totalToIndex > 0) {
            val semaphore = Semaphore(PARALLEL_WORKERS)
            coroutineScope {
                filesToIndex.map { file ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val count = processedCounter.incrementAndGet()
                            onProgress(
                                IndexProgress(
                                    current = count,
                                    total = totalToIndex,
                                    currentFileName = file.name,
                                    isIndexing = true,
                                    statusMessage = "فهرسة ($count/$totalToIndex): ${file.name}"
                                )
                            )
                            indexSingleFile(workspace.id, file)
                        }
                    }
                }.awaitAll()
            }
        }

        return SyncSummary(
            totalFound = discoveredFiles.size,
            indexedCount = totalToIndex,
            skippedCount = skippedCount,
            deletedCount = toDelete.size
        )
    }

    private fun indexSingleFile(workspaceId: String, file: DiscoveredFile) {
        try {
            val segments = mutableListOf<FileSegment>()
            val sheetHeaders = mutableMapOf<String, List<String>>()

            context.contentResolver.openInputStream(file.uri)?.use { inputStream ->
                FileParserDispatcher.parseFile(
                    context = context,
                    inputStream = inputStream,
                    fileUri = file.uri.toString(),
                    fileName = file.name,
                    onHeaderFound = { sheetName, headers ->
                        sheetHeaders[sheetName] = headers
                    }
                ) { segment ->
                    segments.add(segment.copy(workspaceId = workspaceId))
                }
            }

            val record = IndexedFileRecord(
                uri = file.uri.toString(),
                workspaceId = workspaceId,
                fileName = file.name,
                mimeType = file.mimeType,
                size = file.size,
                lastModified = file.lastModified
            )

            dbHelper.saveFileAndSegments(record, segments, sheetHeaders)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed indexing file ${file.name} at ${file.uri}", t)
        }
    }

    private fun scanDirectoryTree(treeUri: Uri): List<DiscoveredFile> {
        val results = mutableListOf<DiscoveredFile>()
        if (treeUri.scheme.equals("file", ignoreCase = true)) {
            val rootPath = treeUri.path ?: return results
            val rootDir = java.io.File(rootPath)
            if (rootDir.exists() && rootDir.isDirectory) {
                scanLocalDirectoryRecursive(rootDir, results)
            }
            return results
        }

        try {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            scanFolderRecursive(treeUri, rootDocId, results)
        } catch (e: Exception) {
            Log.w(TAG, "Direct DocumentsContract tree scan failed, falling back to DocumentFile", e)
            val docFile = DocumentFile.fromTreeUri(context, treeUri)
            if (docFile != null && docFile.isDirectory) {
                scanDocumentFileRecursive(docFile, results)
            }
        }

        return results
    }

    private fun scanLocalDirectoryRecursive(
        dir: java.io.File,
        results: MutableList<DiscoveredFile>
    ) {
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory) {
                scanLocalDirectoryRecursive(child, results)
            } else if (child.isFile && FileParserDispatcher.isSupportedFile(child.name)) {
                results.add(
                    DiscoveredFile(
                        uri = Uri.fromFile(child),
                        name = child.name,
                        size = child.length(),
                        lastModified = child.lastModified(),
                        mimeType = null
                    )
                )
            }
        }
    }

    private fun scanFolderRecursive(
        treeUri: Uri,
        folderDocId: String,
        results: MutableList<DiscoveredFile>
    ) {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, folderDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        try {
            val cursor = context.contentResolver.query(
                childrenUri,
                projection,
                null,
                null,
                null
            )
            cursor?.use {
                val idIdx = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (it.moveToNext()) {
                    val docId = it.getString(idIdx)
                    val name = it.getString(nameIdx) ?: continue
                    val mime = it.getString(mimeIdx)

                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        scanFolderRecursive(treeUri, docId, results)
                    } else {
                        if (FileParserDispatcher.isSupportedFile(name)) {
                            val size = if (it.isNull(sizeIdx)) 0L else it.getLong(sizeIdx)
                            val modified = if (it.isNull(modIdx)) 0L else it.getLong(modIdx)
                            val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            results.add(
                                DiscoveredFile(
                                    uri = fileUri,
                                    name = name,
                                    size = size,
                                    lastModified = modified,
                                    mimeType = mime
                                )
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error scanning folder with docId: $folderDocId", e)
        }
    }

    private fun scanDocumentFileRecursive(
        directory: DocumentFile,
        results: MutableList<DiscoveredFile>
    ) {
        val files = directory.listFiles()
        for (file in files) {
            if (file.isDirectory) {
                scanDocumentFileRecursive(file, results)
            } else {
                val name = file.name ?: continue
                if (FileParserDispatcher.isSupportedFile(name)) {
                    results.add(
                        DiscoveredFile(
                            uri = file.uri,
                            name = name,
                            size = file.length(),
                            lastModified = file.lastModified(),
                            mimeType = file.type
                        )
                    )
                }
            }
        }
    }

    // ==========================================
    // SEARCH & STATS
    // ==========================================

    /**
     * Executes instant FTS search with filter options.
     * Automatically applies active workspace scoping if no specific workspace filter is selected.
     */
    suspend fun search(
        query: String,
        filter: SearchFilter = SearchFilter()
    ): List<SearchResult> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()

        val activeId = getActiveWorkspaceId()
        val effectiveFilter = if (activeId != null) {
            filter.copy(selectedWorkspaceIds = setOf(activeId))
        } else {
            filter
        }

        dbHelper.search(query, effectiveFilter)
    }

    fun getAllIndexedFiles(workspaceId: String? = null): List<IndexedFileRecord> {
        val targetWsId = workspaceId ?: getActiveWorkspaceId()
        return dbHelper.getIndexedFiles(targetWsId).values.toList()
    }

    fun getIndexStats(workspaceId: String? = null): Pair<Int, Int> {
        val targetWsId = workspaceId ?: getActiveWorkspaceId()
        return dbHelper.getStats(targetWsId)
    }

    fun getTotalIndexStats(): Pair<Int, Int> {
        return dbHelper.getStats(null)
    }

    fun getAppDataUsageBreakdown(): AppDataUsageBreakdown {
        return AppDataUsageHelper.fromContext(context)
    }

    fun cleanupTransferTempCache() {
        DatabaseTransferTempCleaner.cleanupTransferCache(context.applicationContext.cacheDir)
    }

    suspend fun exportEncryptedDatabaseToUri(
        targetUri: Uri,
        mode: DatabasePackageMode,
        password: CharArray? = null,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ) = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            AppDatabaseTransferManager.exportToUri(
                context = context,
                dbHelper = dbHelper,
                targetUri = targetUri,
                mode = mode,
                password = password,
                deletedWorkspaceIds = getDeletedWorkspaceIds(),
                activeWorkspaceId = getActiveWorkspaceId(),
                onProgress = onProgress
            )
        }
    }

    suspend fun inspectEncryptedDatabaseImport(
        sourceUri: Uri,
        password: CharArray? = null,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): DatabaseImportInspectResult = withContext(Dispatchers.IO) {
        AppDatabaseTransferManager.inspectImportFromUri(
            context = context,
            sourceUri = sourceUri,
            password = password,
            onProgress = onProgress
        )
    }

    fun cancelPreparedImport(preview: DatabaseImportPreview?) {
        AppDatabaseTransferManager.cancelPreparedImport(preview)
    }

    suspend fun applyPreparedDatabaseImport(
        preview: DatabaseImportPreview,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): DatabaseImportOutcome = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            val outcome = AppDatabaseTransferManager.applyPreparedImport(
                context = context,
                dbHelper = dbHelper,
                preview = preview,
                onProgress = onProgress
            )
            reconcileImportedWorkspaceState(
                importedDeletedIds = outcome.deletedWorkspaceIds,
                preferredActiveWorkspaceId = outcome.activeWorkspaceId
            )
            outcome
        }
    }

    private fun reconcileImportedWorkspaceState(
        importedDeletedIds: Set<String>,
        preferredActiveWorkspaceId: String?
    ): Set<String> {
        val allWorkspaces = dbHelper.getAllWorkspaces()
        val reconciledDeleted = HashSet<String>()
        for (ws in allWorkspaces) {
            val available = isWorkspaceSourceAvailable(ws)
            if (!available || ws.id in importedDeletedIds) {
                reconciledDeleted.add(ws.id)
            }
        }
        if (reconciledDeleted.isEmpty()) {
            prefs.edit().remove(KEY_DELETED_WORKSPACE_IDS).apply()
        } else {
            prefs.edit().putStringSet(KEY_DELETED_WORKSPACE_IDS, reconciledDeleted).apply()
        }

        val resolvedActive = if (!preferredActiveWorkspaceId.isNullOrBlank() &&
            dbHelper.getWorkspace(preferredActiveWorkspaceId) != null
        ) {
            preferredActiveWorkspaceId
        } else {
            null
        }
        setActiveWorkspaceId(resolvedActive)
        return reconciledDeleted
    }

    suspend fun deleteDatabaseAndReset(
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ) = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            onProgress(0.05f, "جارٍ مسح ارتباط المجلدات...")
            prefs.edit()
                .remove(KEY_FOLDER_URI)
                .remove(KEY_FOLDER_NAME)
                .remove(KEY_ACTIVE_WORKSPACE_ID)
                .remove(KEY_DELETED_WORKSPACE_IDS)
                .apply()
            dbHelper.deleteDatabaseViaCleanRebuild(onProgress)
            DatabaseTransferTempCleaner.cleanupTransferCache(context.applicationContext.cacheDir)
            onProgress(1.0f, "تم حذف قاعدة البيانات.")
        }
    }

    fun clearAll() {
        prefs.edit()
            .remove(KEY_FOLDER_URI)
            .remove(KEY_FOLDER_NAME)
            .remove(KEY_ACTIVE_WORKSPACE_ID)
            .remove(KEY_DELETED_WORKSPACE_IDS)
            .apply()
        dbHelper.clearAll()
    }

    private fun isOriginalFileAccessible(uri: Uri): Boolean {
        return try {
            when (uri.scheme?.lowercase()) {
                "file" -> uri.path?.let { java.io.File(it).exists() } == true
                "content" -> {
                    val doc = DocumentFile.fromSingleUri(context, uri)
                    if (doc != null && doc.exists() && doc.canRead()) {
                        true
                    } else {
                        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
                    }
                }
                else -> false
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun openFile(fileUriString: String): Result<Unit> {
        return try {
            val uri = Uri.parse(fileUriString)
            if (!isOriginalFileAccessible(uri)) {
                return Result.failure(IllegalStateException(ORIGINAL_FILE_MISSING_MESSAGE))
            }
            val mimeType = context.contentResolver.getType(uri) ?: "*/*"

            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Result.success(Unit)
        } catch (e: Exception) {
            try {
                val uri = Uri.parse(fileUriString)
                if (!isOriginalFileAccessible(uri)) {
                    return Result.failure(IllegalStateException(ORIGINAL_FILE_MISSING_MESSAGE))
                }
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "*/*")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                Result.success(Unit)
            } catch (fallbackEx: Exception) {
                Log.e(TAG, "Failed to open file: $fileUriString", fallbackEx)
                Result.failure(fallbackEx)
            }
        }
    }
}
