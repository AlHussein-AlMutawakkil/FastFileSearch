package com.example.fastfilesearch

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.fastfilesearch.ai.AiInstructionPreset
import com.example.fastfilesearch.ai.AiReportCoordinator
import com.example.fastfilesearch.ai.AiReportStyle
import com.example.fastfilesearch.ai.AiReportUiState
import com.example.fastfilesearch.ai.AndroidAiMemoryChecker
import com.example.fastfilesearch.ai.HybridLocalAiEngine
import com.example.fastfilesearch.ai.LiteRtLmLocalAiEngine
import com.example.fastfilesearch.ai.LlamaCppLocalAiEngine
import com.example.fastfilesearch.ai.LocalAiModelManager
import com.example.fastfilesearch.ai.SearchResultsTab
import com.example.fastfilesearch.database.AppDataUsageBreakdown
import com.example.fastfilesearch.database.DatabaseImportInspectResult
import com.example.fastfilesearch.database.DatabaseImportPreview
import com.example.fastfilesearch.database.DatabaseInitProgress
import com.example.fastfilesearch.database.DatabasePackageException
import com.example.fastfilesearch.database.DatabasePackageMode
import java.util.Arrays
import com.example.fastfilesearch.licensing.LicenseManager
import com.example.fastfilesearch.model.IndexedFileRecord
import com.example.fastfilesearch.model.SearchFilter
import com.example.fastfilesearch.model.SearchMethod
import com.example.fastfilesearch.model.SearchResult
import com.example.fastfilesearch.model.Workspace
import com.example.fastfilesearch.sync.SyncScheduler
import com.example.fastfilesearch.ui.selection.SelectedCellData
import com.example.fastfilesearch.ui.selection.SelectedRowData
import com.example.fastfilesearch.ui.selection.SelectionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SearchUiState(
    val workspaces: List<Workspace> = emptyList(),
    val deletedWorkspaceIds: Set<String> = emptySet(),
    val activeWorkspace: Workspace? = null,
    val folderUri: Uri? = null,
    val folderName: String = "",
    val searchQuery: String = "",
    val searchResults: List<SearchResult> = emptyList(),
    val isSearching: Boolean = false,
    val indexProgress: IndexProgress = IndexProgress(),
    val filesCount: Int = 0,
    val segmentsCount: Int = 0,
    val userMessage: String? = null,
    val stretchSingleColumn: Boolean = true,
    val showAllRows: Boolean = true,
    val verticalCopyFormat: Boolean = true,
    val expandFullCellText: Boolean = true,
    val appTheme: String = "system",
    val defaultSearchMethod: SearchMethod = SearchMethod.CONTAINS,
    val isSearchHistoryEnabled: Boolean = true,
    val searchHistory: List<String> = emptyList(),
    val isDeletingWorkspace: Boolean = false,
    val deletingWorkspaceMessage: String? = null,
    val workspaceStatusMessage: String? = null,
    val isExportingExcel: Boolean = false,
    val exportingMessage: String? = null,
    val isBackgroundSyncEnabled: Boolean = true,
    val isAiEnabled: Boolean = true,
    val searchFilter: SearchFilter = SearchFilter(),
    val indexedFiles: List<IndexedFileRecord> = emptyList(),
    val selectionState: SelectionState = SelectionState(),
    val aiReport: AiReportUiState = AiReportUiState(),
    val isDatabaseInitializing: Boolean = true,
    val databaseInitProgress: DatabaseInitProgress = DatabaseInitProgress("جاري تجهيز قاعدة البيانات..."),
    val databaseError: String? = null,
    val dataUsageBreakdown: AppDataUsageBreakdown = AppDataUsageBreakdown(0L, 0L, 0L),
    val totalFilesCount: Int = 0,
    val totalSegmentsCount: Int = 0,
    val isDatabaseTransferBusy: Boolean = false,
    val databaseTransferProgress: Float? = null,
    val databaseTransferStatus: String? = null,
    val pendingImportUri: Uri? = null,
    val pendingImportRequiresPassword: Boolean = false,
    val pendingImportPasswordError: String? = null,
    val pendingImportPreview: DatabaseImportPreview? = null
)

@OptIn(FlowPreview::class)
class SearchViewModel(application: Application) : AndroidViewModel(application) {

    private val searchEngine = SearchEngine(application, initializeDatabaseImmediately = false)
    private val aiModelManager = LocalAiModelManager(application)
    private val memoryChecker = AndroidAiMemoryChecker(application)
    private val liteRtEngine = LiteRtLmLocalAiEngine(application)
    private val llamaEngine = LlamaCppLocalAiEngine(memoryChecker = memoryChecker)
    private val aiEngine = HybridLocalAiEngine(
        liteRtEngine = liteRtEngine,
        llamaEngine = llamaEngine
    )
    private val aiCoordinator = AiReportCoordinator(
        scope = viewModelScope,
        engine = aiEngine,
        memoryChecker = memoryChecker,
        initialModel = aiModelManager.getImportedModel(),
        initialInstructionPresets = searchEngine.getAiInstructionPresets(),
        initialActivePresetId = searchEngine.getActiveAiInstructionPresetId()
    )

    private val _uiState = MutableStateFlow(
        SearchUiState(aiReport = aiCoordinator.state.value)
    )
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private val searchQueryFlow = MutableStateFlow("")
    private var searchJob: Job? = null
    private var syncJob: Job? = null

    init {
        // Apply saved lightweight preferences immediately on frame 1 (e.g. theme) without touching DB on Main thread
        _uiState.update {
            it.copy(
                appTheme = searchEngine.getAppTheme(),
                isDatabaseInitializing = true,
                databaseInitProgress = searchEngine.databaseInitProgressFlow.value
            )
        }

        viewModelScope.launch {
            searchEngine.databaseInitProgressFlow.collect { prog ->
                _uiState.update { it.copy(databaseInitProgress = prog) }
            }
        }

        val instructionPresets = searchEngine.getAiInstructionPresets()
        val activePresetId = searchEngine.getActiveAiInstructionPresetId()
        aiCoordinator.setInstructionPresets(instructionPresets, activePresetId)

        // Mirror AI coordinator state into SearchUiState
        viewModelScope.launch {
            aiCoordinator.state.collect { aiState ->
                _uiState.update { it.copy(aiReport = aiState) }
            }
        }

        // Debounced search query listener
        viewModelScope.launch {
            searchQueryFlow
                .debounce(150L)
                .distinctUntilChanged()
                .collectLatest { query ->
                    executeSearch(query)
                }
        }

        // Record settled queries in search history once user stops typing
        viewModelScope.launch {
            searchQueryFlow
                .debounce(1500L)
                .distinctUntilChanged()
                .collectLatest { query ->
                    if (_uiState.value.isSearchHistoryEnabled && query.trim().length >= 2) {
                        val updated = withContext(Dispatchers.IO) {
                            searchEngine.addSearchHistory(query, minLength = 2)
                        }
                        _uiState.update { it.copy(searchHistory = updated) }
                    }
                }
        }

        // Initialize encrypted database and perform any silent migration off the Main UI thread
        viewModelScope.launch {
            val ready = withContext(Dispatchers.IO) {
                searchEngine.ensureDatabaseInitialized()
            }
            if (ready) {
                withContext(Dispatchers.IO) { searchEngine.checkAndMarkDeletedWorkspaces(includeRestored = true) }
            }
            loadInitialEngineState()
            if (ready && _uiState.value.workspaces.any { it.id !in _uiState.value.deletedWorkspaceIds }) {
                syncIncremental(isStartup = true)
            }
        }
    }

    fun retryDatabaseInitialization() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDatabaseInitializing = true,
                    databaseError = null,
                    databaseInitProgress = DatabaseInitProgress("جاري إعادة المحاولة...", fraction = null)
                )
            }
            val ok = withContext(Dispatchers.IO) {
                searchEngine.retryDatabaseInitialization()
            }
            if (ok) {
                withContext(Dispatchers.IO) { searchEngine.checkAndMarkDeletedWorkspaces(includeRestored = true) }
            }
            loadInitialEngineState()
            if (ok && _uiState.value.workspaces.any { it.id !in _uiState.value.deletedWorkspaceIds }) {
                syncIncremental(isStartup = true)
            }
        }
    }

    private fun loadInitialEngineState() {
        val dbError = searchEngine.getDatabaseError()
        val workspaces = if (dbError == null) searchEngine.getAllWorkspaces() else emptyList()
        val activeWs = if (dbError == null) searchEngine.getActiveWorkspace() else null
        val deletedIds = if (dbError == null) searchEngine.getDeletedWorkspaceIds() else emptySet()
        val stretchPref = searchEngine.isStretchSingleColumn()
        val showAllRowsPref = searchEngine.isShowAllRows()
        val verticalCopyPref = searchEngine.isVerticalCopyFormat()
        val expandCellPref = searchEngine.isExpandFullCellText()
        val themePref = searchEngine.getAppTheme()
        val defaultMethodPref = searchEngine.getDefaultSearchMethod()
        val searchHistoryEnabledPref = searchEngine.isSearchHistoryEnabled()
        val savedHistory = if (searchHistoryEnabledPref) searchEngine.getSearchHistory() else emptyList()
        val bgSyncPref = searchEngine.isBackgroundSyncEnabled()
        val aiEnabledPref = searchEngine.isAiEnabled()

        val app = getApplication<Application>()
        val licenseManager = LicenseManager.getInstance(app)
        val canBgSync = licenseManager.canUseBackgroundSync()
        if (dbError == null && bgSyncPref && canBgSync) {
            SyncScheduler.schedulePeriodicSync(app)
        } else if (!canBgSync) {
            SyncScheduler.cancelPeriodicSync(app)
        }

        val displayName = activeWs?.name ?: if (workspaces.isNotEmpty()) "جميع المجلدات (${workspaces.size})" else ""
        val activeUri = activeWs?.let { Uri.parse(it.uri) }

        _uiState.update {
            it.copy(
                workspaces = workspaces,
                deletedWorkspaceIds = deletedIds,
                activeWorkspace = activeWs,
                folderUri = activeUri,
                folderName = displayName,
                stretchSingleColumn = stretchPref,
                showAllRows = showAllRowsPref,
                verticalCopyFormat = verticalCopyPref,
                expandFullCellText = expandCellPref,
                appTheme = themePref,
                defaultSearchMethod = defaultMethodPref,
                searchFilter = it.searchFilter.copy(method = defaultMethodPref),
                isSearchHistoryEnabled = searchHistoryEnabledPref,
                searchHistory = savedHistory,
                isBackgroundSyncEnabled = bgSyncPref,
                isAiEnabled = aiEnabledPref,
                isDatabaseInitializing = false,
                databaseError = dbError
            )
        }

        if (dbError == null) {
            refreshStatsAndFiles()
        }
    }

    fun checkDeletedWorkspaces() {
        viewModelScope.launch {
            val previousDeleted = _uiState.value.deletedWorkspaceIds
            val updatedDeleted = withContext(Dispatchers.IO) {
                searchEngine.checkAndMarkDeletedWorkspaces(includeRestored = true)
            }
            _uiState.update { it.copy(deletedWorkspaceIds = updatedDeleted) }
            val restoredIds = previousDeleted - updatedDeleted
            if (restoredIds.isNotEmpty() && !_uiState.value.indexProgress.isIndexing) {
                val restoredWorkspaces = withContext(Dispatchers.IO) {
                    searchEngine.getAllWorkspaces().filter { it.id in restoredIds }
                }
                for (ws in restoredWorkspaces) {
                    try {
                        searchEngine.syncWorkspaceIncremental(ws, checkRestoredSources = true) { progress ->
                            _uiState.update { it.copy(indexProgress = progress) }
                        }
                    } catch (t: Throwable) {
                        android.util.Log.e("SearchViewModel", "Failed syncing restored workspace ${ws.name}", t)
                    }
                }
                refreshStatsAndFiles()
            }
        }
    }

    private fun refreshStatsAndFiles() {
        viewModelScope.launch(Dispatchers.IO) {
            val stats = searchEngine.getIndexStats()
            val totalStats = searchEngine.getTotalIndexStats()
            val usage = searchEngine.getAppDataUsageBreakdown()
            val allFiles = searchEngine.getAllIndexedFiles()
            val currentWorkspaces = searchEngine.getAllWorkspaces()
            val activeWs = searchEngine.getActiveWorkspace()
            val deletedIds = searchEngine.getDeletedWorkspaceIds()
            val displayName = activeWs?.name ?: if (currentWorkspaces.isNotEmpty()) "جميع المجلدات (${currentWorkspaces.size})" else ""

            _uiState.update {
                it.copy(
                    workspaces = currentWorkspaces,
                    deletedWorkspaceIds = deletedIds,
                    activeWorkspace = activeWs,
                    folderUri = activeWs?.let { ws -> Uri.parse(ws.uri) },
                    folderName = displayName,
                    filesCount = stats.first,
                    segmentsCount = stats.second,
                    totalFilesCount = totalStats.first,
                    totalSegmentsCount = totalStats.second,
                    dataUsageBreakdown = usage,
                    indexedFiles = allFiles
                )
            }
        }
    }

    fun onSelectWorkspace(workspaceId: String?) {
        aiCoordinator.onSearchContextInvalidated()
        searchEngine.setActiveWorkspaceId(workspaceId)
        val activeWs = searchEngine.getActiveWorkspace()
        val displayName = activeWs?.name ?: if (_uiState.value.workspaces.isNotEmpty()) "جميع المجلدات (${_uiState.value.workspaces.size})" else ""

        _uiState.update {
            it.copy(
                activeWorkspace = activeWs,
                folderUri = activeWs?.let { ws -> Uri.parse(ws.uri) },
                folderName = displayName,
                searchFilter = it.searchFilter.copy(selectedWorkspaceIds = emptySet())
            )
        }
        refreshStatsAndFiles()

        val currentQuery = _uiState.value.searchQuery
        if (currentQuery.isNotBlank()) {
            executeSearch(currentQuery)
        }
    }

    fun onFolderSelected(uri: Uri, folderName: String) {
        onAddWorkspace(uri, folderName)
    }

    fun onAddWorkspace(uri: Uri, displayName: String = "") {
        val licenseManager = LicenseManager.getInstance(getApplication())
        val isExistingOrRestored = searchEngine.findMatchingWorkspace(uri) != null
        if (!isExistingOrRestored && !licenseManager.canAddWorkspace(_uiState.value.workspaces.size)) {
            val max = licenseManager.getActivePayload()?.maxWorkspaces ?: 1
            _uiState.update {
                it.copy(userMessage = "تم بلوغ الحد الأقصى للمجلدات ($max) المسموح به في الترخيص الحالي")
            }
            return
        }

        val newWs = searchEngine.addWorkspace(uri, displayName)
        refreshStatsAndFiles()

        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            try {
                val summary = searchEngine.syncWorkspaceIncremental(newWs, checkRestoredSources = true) { progress ->
                    _uiState.update { it.copy(indexProgress = progress) }
                }
                refreshStatsAndFiles()
                _uiState.update {
                    it.copy(
                        userMessage = if (isExistingOrRestored) {
                            "تمت استعادة المجلد ومزامنة الفروقات (${summary.indexedCount} محدث)."
                        } else {
                            "تمت إضافة المجلد وفهرسة ${summary.indexedCount} ملف بنجاح."
                        }
                    )
                }
                val currentQuery = _uiState.value.searchQuery
                if (currentQuery.isNotBlank()) {
                    executeSearch(currentQuery)
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(userMessage = "فشلت فهرسة المجلد الجديد: ${t.localizedMessage}")
                }
            }
        }
    }

    fun onRenameWorkspace(workspaceId: String, newName: String) {
        searchEngine.renameWorkspace(workspaceId, newName)
        refreshStatsAndFiles()
    }

    fun onDeleteWorkspace(workspaceId: String) {
        if (_uiState.value.isDeletingWorkspace) return
        val wsName = _uiState.value.workspaces.firstOrNull { it.id == workspaceId }?.name ?: "المجلد"

        _uiState.update {
            it.copy(
                isDeletingWorkspace = true,
                deletingWorkspaceMessage = "جارٍ حذف المجلد «$wsName» وتنظيف الفهرس...",
                workspaceStatusMessage = null
            )
        }

        viewModelScope.launch {
            try {
                val stats = withContext(Dispatchers.IO) {
                    searchEngine.deleteWorkspaceWithStats(workspaceId)
                }
                val statsPair = withContext(Dispatchers.IO) { searchEngine.getIndexStats() }
                val allFiles = withContext(Dispatchers.IO) { searchEngine.getAllIndexedFiles() }
                val currentWorkspaces = withContext(Dispatchers.IO) { searchEngine.getAllWorkspaces() }
                val activeWs = withContext(Dispatchers.IO) { searchEngine.getActiveWorkspace() }
                val deletedIds = withContext(Dispatchers.IO) { searchEngine.getDeletedWorkspaceIds() }
                val displayName = activeWs?.name ?: if (currentWorkspaces.isNotEmpty()) "جميع المجلدات (${currentWorkspaces.size})" else ""

                val resultMsg = if (stats.deleted) {
                    "تم حذف المجلد «$wsName» وإزالة ${stats.deletedFilesCount} ملف و ${stats.deletedSegmentsCount} مقطع من الفهرس."
                } else {
                    "تعذر حذف المجلد «$wsName»."
                }

                _uiState.update {
                    it.copy(
                        workspaces = currentWorkspaces,
                        deletedWorkspaceIds = deletedIds,
                        activeWorkspace = activeWs,
                        folderUri = activeWs?.let { ws -> Uri.parse(ws.uri) },
                        folderName = displayName,
                        filesCount = statsPair.first,
                        segmentsCount = statsPair.second,
                        indexedFiles = allFiles,
                        isDeletingWorkspace = false,
                        deletingWorkspaceMessage = null,
                        workspaceStatusMessage = resultMsg,
                        userMessage = resultMsg,
                        selectionState = it.selectionState.clear()
                    )
                }

                val currentQuery = _uiState.value.searchQuery
                if (currentQuery.isNotBlank()) {
                    executeSearch(currentQuery)
                }
            } catch (t: Throwable) {
                val errMsg = "فشل حذف المجلد «$wsName»: ${t.localizedMessage}"
                _uiState.update {
                    it.copy(
                        isDeletingWorkspace = false,
                        deletingWorkspaceMessage = null,
                        workspaceStatusMessage = errMsg,
                        userMessage = errMsg
                    )
                }
            }
        }
    }

    fun onDismissWorkspaceStatusMessage() {
        _uiState.update { it.copy(workspaceStatusMessage = null) }
    }

    fun onToggleBackgroundSync(enabled: Boolean) {
        val licenseManager = LicenseManager.getInstance(getApplication())
        if (enabled && !licenseManager.canUseBackgroundSync()) {
            _uiState.update {
                it.copy(
                    isBackgroundSyncEnabled = false,
                    userMessage = "ميزة المزامنة التلقائية غير مشمولة في الترخيص الحالي"
                )
            }
            SyncScheduler.cancelPeriodicSync(getApplication())
            return
        }
        searchEngine.setBackgroundSyncEnabled(enabled)
        _uiState.update { it.copy(isBackgroundSyncEnabled = enabled) }
        if (enabled) {
            SyncScheduler.schedulePeriodicSync(getApplication())
        } else {
            SyncScheduler.cancelPeriodicSync(getApplication())
        }
    }

    fun onRefreshClicked() {
        syncIncremental(isStartup = false)
    }

    private fun syncIncremental(isStartup: Boolean) {
        if (_uiState.value.indexProgress.isIndexing) return

        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            try {
                val updatedDeleted = withContext(Dispatchers.IO) {
                    searchEngine.checkAndMarkDeletedWorkspaces(includeRestored = true)
                }
                _uiState.update { it.copy(deletedWorkspaceIds = updatedDeleted) }
                val activeWs = withContext(Dispatchers.IO) { searchEngine.getActiveWorkspace() }
                if (activeWs != null && activeWs.id in updatedDeleted) {
                    if (!isStartup) {
                        _uiState.update { it.copy(userMessage = "لا يمكن المزامنة: المجلد المحدد غير متاح أو يفتقر لإذن الوصول.") }
                    }
                    return@launch
                }
                if (activeWs == null && searchEngine.getAllWorkspaces().all { it.id in updatedDeleted }) {
                    if (!isStartup && _uiState.value.workspaces.isNotEmpty()) {
                        _uiState.update { it.copy(userMessage = "لا توجد مجلدات متاحة للمزامنة على هذا الجهاز حالياً.") }
                    }
                    return@launch
                }
                val summary = if (activeWs != null) {
                    searchEngine.syncWorkspaceIncremental(activeWs, checkRestoredSources = true) { progress ->
                        _uiState.update { it.copy(indexProgress = progress) }
                    }
                } else {
                    searchEngine.syncAllWorkspacesIncremental(checkRestoredSources = true) { progress ->
                        _uiState.update { it.copy(indexProgress = progress) }
                    }
                }

                refreshStatsAndFiles()

                val message: String? = when {
                    summary.indexedCount > 0 ->
                        "اكتملت الفهرسة: تم تحديث ${summary.indexedCount} ملف، وتخطي ${summary.skippedCount} ملف دون تغيير."
                    summary.deletedCount > 0 ->
                        "تم حذف ${summary.deletedCount} ملف غير موجود."
                    isStartup ->
                        null // Silent on startup when all files are already up to date
                    else ->
                        "جميع الملفات محدثة (${summary.skippedCount} ملف)."
                }

                if (message != null) {
                    _uiState.update { it.copy(userMessage = message) }
                }

                val currentQuery = _uiState.value.searchQuery
                if (currentQuery.isNotBlank()) {
                    executeSearch(currentQuery)
                }
            } catch (t: Throwable) {
                android.util.Log.e("SearchViewModel", "Incremental sync error", t)
                _uiState.update {
                    it.copy(
                        indexProgress = IndexProgress(isIndexing = false),
                        userMessage = if (!isStartup) "فشل تحديث الفهرس: ${t.localizedMessage}" else null
                    )
                }
            }
        }
    }

    fun onQueryChanged(newQuery: String) {
        aiCoordinator.onSearchContextInvalidated()
        _uiState.update { it.copy(searchQuery = newQuery, selectionState = it.selectionState.clear()) }
        searchQueryFlow.value = newQuery
    }

    fun onProcessTextReceived(text: String) {
        val clean = text.trim()
        if (clean.isBlank()) return
        searchJob?.cancel()
        aiCoordinator.onSearchContextInvalidated()
        val updatedHistory = if (_uiState.value.isSearchHistoryEnabled) {
            searchEngine.addSearchHistory(clean, minLength = 1)
        } else {
            _uiState.value.searchHistory
        }
        _uiState.update {
            it.copy(
                searchQuery = clean,
                searchHistory = updatedHistory,
                selectionState = it.selectionState.clear()
            )
        }
        searchQueryFlow.value = clean
        executeSearch(clean)
    }

    fun onSubmitSearch(query: String) {
        val clean = query.trim()
        if (clean.isBlank()) return
        aiCoordinator.onSearchContextInvalidated()
        val updatedHistory = if (_uiState.value.isSearchHistoryEnabled) {
            searchEngine.addSearchHistory(clean, minLength = 1)
        } else {
            _uiState.value.searchHistory
        }
        _uiState.update {
            it.copy(
                searchQuery = clean,
                searchHistory = updatedHistory,
                selectionState = it.selectionState.clear()
            )
        }
        searchQueryFlow.value = clean
        executeSearch(clean)
    }

    fun onSelectHistoryQuery(query: String) {
        onSubmitSearch(query)
    }

    fun onRemoveHistoryItem(query: String) {
        val updated = searchEngine.removeSearchHistoryItem(query)
        _uiState.update { it.copy(searchHistory = updated) }
    }

    fun onClearSearchHistory() {
        searchEngine.clearSearchHistory()
        _uiState.update { it.copy(searchHistory = emptyList(), userMessage = "تم مسح سجل البحث السريع") }
    }

    fun onToggleSearchHistoryEnabled(enabled: Boolean) {
        searchEngine.setSearchHistoryEnabled(enabled)
        val history = if (enabled) searchEngine.getSearchHistory() else emptyList()
        _uiState.update {
            it.copy(
                isSearchHistoryEnabled = enabled,
                searchHistory = history
            )
        }
    }

    fun onClearQuery() {
        searchJob?.cancel()
        aiCoordinator.onSearchContextInvalidated()
        _uiState.update {
            it.copy(
                searchQuery = "",
                searchResults = emptyList(),
                isSearching = false,
                selectionState = it.selectionState.clear()
            )
        }
        searchQueryFlow.value = ""
    }

    private fun executeSearch(query: String) {
        searchJob?.cancel()
        aiCoordinator.onSearchContextInvalidated()
        LicenseManager.getInstance(getApplication()).recordActivityTime()

        if (query.isBlank()) {
            _uiState.update {
                it.copy(
                    searchResults = emptyList(),
                    isSearching = false
                )
            }
            return
        }

        _uiState.update { it.copy(isSearching = true) }

        searchJob = viewModelScope.launch {
            try {
                val dbReady = withContext(Dispatchers.IO) {
                    searchEngine.ensureDatabaseInitialized()
                }
                if (!dbReady) {
                    _uiState.update {
                        it.copy(
                            searchResults = emptyList(),
                            isSearching = false
                        )
                    }
                    return@launch
                }
                val results = searchEngine.search(query, _uiState.value.searchFilter)
                _uiState.update {
                    it.copy(
                        searchResults = results,
                        isSearching = false
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        searchResults = emptyList(),
                        isSearching = false,
                        userMessage = "حدث خطأ أثناء البحث: ${e.localizedMessage}"
                    )
                }
            }
        }
    }

    fun onOpenFile(fileUri: String) {
        val result = searchEngine.openFile(fileUri)
        if (result.isFailure) {
            val errorMsg = if (result.exceptionOrNull()?.message == SearchEngine.ORIGINAL_FILE_MISSING_MESSAGE) {
                SearchEngine.ORIGINAL_FILE_MISSING_MESSAGE
            } else {
                "تعذر فتح الملف، تأكد من توفر تطبيق مناسب على الهاتف"
            }
            _uiState.update {
                it.copy(userMessage = errorMsg)
            }
        }
    }

    fun onToggleStretchSingleColumn(stretch: Boolean) {
        searchEngine.setStretchSingleColumn(stretch)
        _uiState.update { it.copy(stretchSingleColumn = stretch) }
    }

    fun onToggleShowAllRows(showAll: Boolean) {
        searchEngine.setShowAllRows(showAll)
        _uiState.update { it.copy(showAllRows = showAll) }
    }

    fun onToggleVerticalCopyFormat(vertical: Boolean) {
        searchEngine.setVerticalCopyFormat(vertical)
        _uiState.update { it.copy(verticalCopyFormat = vertical) }
    }

    fun onToggleExpandFullCellText(expand: Boolean) {
        searchEngine.setExpandFullCellText(expand)
        _uiState.update { it.copy(expandFullCellText = expand) }
    }

    fun onToggleAiEnabled(enabled: Boolean) {
        searchEngine.setAiEnabled(enabled)
        _uiState.update { it.copy(isAiEnabled = enabled) }
        if (!enabled) {
            aiCoordinator.stopGeneration()
            aiCoordinator.selectTab(
                tab = SearchResultsTab.TABLE,
                query = _uiState.value.searchQuery,
                searchFilter = _uiState.value.searchFilter,
                displayedResults = emptyList()
            )
        }
    }

    fun onSetAppTheme(theme: String) {
        searchEngine.setAppTheme(theme)
        _uiState.update { it.copy(appTheme = theme) }
    }

    fun onSetDefaultSearchMethod(method: SearchMethod) {
        aiCoordinator.onSearchContextInvalidated()
        searchEngine.setDefaultSearchMethod(method)
        _uiState.update {
            it.copy(
                defaultSearchMethod = method,
                searchFilter = it.searchFilter.copy(method = method),
                selectionState = it.selectionState.clear()
            )
        }
        val currentQuery = _uiState.value.searchQuery
        if (currentQuery.isNotBlank()) {
            executeSearch(currentQuery)
        }
    }

    fun onFilterChanged(newFilter: SearchFilter) {
        aiCoordinator.onSearchContextInvalidated()
        _uiState.update { it.copy(searchFilter = newFilter, selectionState = it.selectionState.clear()) }
        val currentQuery = _uiState.value.searchQuery
        if (currentQuery.isNotBlank()) {
            executeSearch(currentQuery)
        }
    }

    fun toggleRowSelection(rowData: SelectedRowData) {
        _uiState.update { it.copy(selectionState = it.selectionState.toggleRow(rowData)) }
    }

    fun toggleCellSelection(cellData: SelectedCellData) {
        _uiState.update { it.copy(selectionState = it.selectionState.toggleCell(cellData)) }
    }

    fun selectAllRows(allRows: List<SelectedRowData>) {
        _uiState.update { it.copy(selectionState = it.selectionState.selectAllRows(allRows)) }
    }

    fun addRowsToSelection(rows: List<SelectedRowData>) {
        _uiState.update { it.copy(selectionState = it.selectionState.addRows(rows)) }
    }

    fun setExportingState(isExporting: Boolean, message: String? = null) {
        _uiState.update { it.copy(isExportingExcel = isExporting, exportingMessage = message) }
    }

    fun selectAllCells(allCells: List<SelectedCellData>) {
        _uiState.update { it.copy(selectionState = it.selectionState.selectAllCells(allCells)) }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectionState = it.selectionState.clear()) }
    }

    fun onResetFilter() {
        onFilterChanged(SearchFilter(method = _uiState.value.defaultSearchMethod))
    }

    fun onDismissMessage() {
        _uiState.update { it.copy(userMessage = null) }
    }

    // ==========================================
    // LOCAL AI REPORT & MODEL MANAGEMENT
    // ==========================================

    fun onSelectResultsTab(
        tab: SearchResultsTab,
        displayedResults: List<SearchResult>,
        tableFilterSignature: String = ""
    ) {
        if (tab == SearchResultsTab.AI && _uiState.value.selectionState.isActive) {
            clearSelection()
        }
        aiCoordinator.selectTab(
            tab = tab,
            query = _uiState.value.searchQuery,
            searchFilter = _uiState.value.searchFilter,
            displayedResults = displayedResults,
            tableFilterSignature = tableFilterSignature
        )
    }

    fun onChangeAiReportStyle(
        style: AiReportStyle,
        displayedResults: List<SearchResult>,
        tableFilterSignature: String = ""
    ) {
        aiCoordinator.changeReportStyle(
            style = style,
            query = _uiState.value.searchQuery,
            searchFilter = _uiState.value.searchFilter,
            displayedResults = displayedResults,
            tableFilterSignature = tableFilterSignature
        )
    }

    fun onRegenerateAiReport(
        displayedResults: List<SearchResult>,
        tableFilterSignature: String = ""
    ) {
        aiCoordinator.regenerateReport(
            query = _uiState.value.searchQuery,
            searchFilter = _uiState.value.searchFilter,
            displayedResults = displayedResults,
            tableFilterSignature = tableFilterSignature
        )
    }

    fun onProceedDespiteLowRam(
        displayedResults: List<SearchResult>,
        tableFilterSignature: String = ""
    ) {
        aiCoordinator.proceedDespiteLowRam(
            query = _uiState.value.searchQuery,
            searchFilter = _uiState.value.searchFilter,
            displayedResults = displayedResults,
            tableFilterSignature = tableFilterSignature
        )
    }

    fun onSelectAiInstructionPreset(
        preset: AiInstructionPreset,
        displayedResults: List<SearchResult> = emptyList(),
        tableFilterSignature: String = ""
    ) {
        searchEngine.setActiveAiInstructionPresetId(preset.id)
        aiCoordinator.changeInstructionPreset(
            preset = preset,
            query = _uiState.value.searchQuery,
            searchFilter = _uiState.value.searchFilter,
            displayedResults = displayedResults,
            tableFilterSignature = tableFilterSignature
        )
    }

    fun onSaveAiInstructionPreset(
        preset: AiInstructionPreset,
        displayedResults: List<SearchResult> = emptyList(),
        tableFilterSignature: String = ""
    ) {
        val currentPresets = searchEngine.getAiInstructionPresets().toMutableList()
        val existingIndex = currentPresets.indexOfFirst { it.id == preset.id }
        if (existingIndex >= 0) {
            currentPresets[existingIndex] = preset
        } else {
            currentPresets.add(preset)
        }
        searchEngine.saveAiInstructionPresets(currentPresets)
        searchEngine.setActiveAiInstructionPresetId(preset.id)
        aiCoordinator.setInstructionPresets(currentPresets, preset.id)
        if (displayedResults.isNotEmpty() && _uiState.value.aiReport.activeTab == SearchResultsTab.AI) {
            aiCoordinator.changeInstructionPreset(
                preset = preset,
                query = _uiState.value.searchQuery,
                searchFilter = _uiState.value.searchFilter,
                displayedResults = displayedResults,
                tableFilterSignature = tableFilterSignature
            )
        }
    }

    fun onDeleteAiInstructionPreset(
        presetId: String,
        displayedResults: List<SearchResult> = emptyList(),
        tableFilterSignature: String = ""
    ) {
        if (presetId == AiInstructionPreset.DEFAULT_PRESET_ID) return
        val currentPresets = searchEngine.getAiInstructionPresets().filterNot { it.id == presetId }
        searchEngine.saveAiInstructionPresets(currentPresets)
        val activeId = searchEngine.getActiveAiInstructionPresetId()
        val newActiveId = if (activeId == presetId) AiInstructionPreset.DEFAULT_PRESET_ID else activeId
        searchEngine.setActiveAiInstructionPresetId(newActiveId)
        aiCoordinator.setInstructionPresets(currentPresets, newActiveId)
        val newActivePreset = currentPresets.firstOrNull { it.id == newActiveId } ?: AiInstructionPreset.DEFAULT
        if (displayedResults.isNotEmpty() && _uiState.value.aiReport.activeTab == SearchResultsTab.AI) {
            aiCoordinator.changeInstructionPreset(
                preset = newActivePreset,
                query = _uiState.value.searchQuery,
                searchFilter = _uiState.value.searchFilter,
                displayedResults = displayedResults,
                tableFilterSignature = tableFilterSignature
            )
        }
    }

    fun onStopAiGeneration() {
        aiCoordinator.stopGeneration()
    }

    fun onImportAiModel(
        uri: Uri,
        displayedResults: List<SearchResult> = _uiState.value.searchResults,
        tableFilterSignature: String = ""
    ) {
        if (_uiState.value.aiReport.isImportingModel) return
        aiCoordinator.stopGeneration()
        aiCoordinator.onUnloadRequested()
        aiCoordinator.updateImportProgress(
            isImporting = true,
            progress = 0f,
            statusText = "جارٍ التحقق من ملف النموذج..."
        )
        viewModelScope.launch {
            val result = aiModelManager.importModelFromUri(uri) { progress, status ->
                aiCoordinator.updateImportProgress(
                    isImporting = true,
                    progress = progress,
                    statusText = status
                )
            }
            result.fold(
                onSuccess = { modelInfo ->
                    aiCoordinator.onModelUpdated(
                        model = modelInfo,
                        query = _uiState.value.searchQuery,
                        searchFilter = _uiState.value.searchFilter,
                        displayedResults = displayedResults,
                        tableFilterSignature = tableFilterSignature
                    )
                    _uiState.update {
                        it.copy(userMessage = "تم استيراد النموذج المحلي (${modelInfo.fileName}) بنجاح.")
                    }
                },
                onFailure = { err ->
                    aiCoordinator.updateImportProgress(isImporting = false)
                    _uiState.update {
                        it.copy(userMessage = err.localizedMessage ?: "تعذر استيراد ملف النموذج")
                    }
                }
            )
        }
    }

    fun onRemoveAiModel() {
        aiCoordinator.onUnloadRequested()
        aiModelManager.removeModel()
        aiCoordinator.onModelUpdated(
            model = null,
            query = _uiState.value.searchQuery,
            searchFilter = _uiState.value.searchFilter,
            displayedResults = _uiState.value.searchResults
        )
        _uiState.update {
            it.copy(userMessage = "تمت إزالة النموذج المحلي وتحرير مساحة التخزين.")
        }
    }

    fun onUnloadAiModel() {
        aiCoordinator.onUnloadRequested()
    }

    fun onTrimMemory(level: Int) {
        aiCoordinator.onTrimMemory(level)
    }

    fun refreshDatabaseStorageUsage() {
        viewModelScope.launch(Dispatchers.IO) {
            val usage = searchEngine.getAppDataUsageBreakdown()
            _uiState.update { it.copy(dataUsageBreakdown = usage) }
        }
    }

    fun onExportDatabaseToUri(
        targetUri: Uri,
        mode: DatabasePackageMode,
        password: CharArray?
    ) {
        if (!LicenseManager.getInstance(getApplication()).canExportDatabase()) {
            password?.let { Arrays.fill(it, '\u0000') }
            _uiState.update { it.copy(userMessage = "ميزة تصدير قاعدة البيانات غير مشمولة في الترخيص الحالي") }
            return
        }
        if (_uiState.value.isDatabaseTransferBusy) {
            password?.let { Arrays.fill(it, '\u0000') }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDatabaseTransferBusy = true,
                    databaseTransferProgress = 0.02f,
                    databaseTransferStatus = "جارٍ تجهيز التصدير المشفّر..."
                )
            }
            try {
                searchEngine.exportEncryptedDatabaseToUri(
                    targetUri = targetUri,
                    mode = mode,
                    password = password,
                    onProgress = { progress, status ->
                        _uiState.update {
                            it.copy(
                                databaseTransferProgress = progress,
                                databaseTransferStatus = status
                            )
                        }
                    }
                )
                refreshStatsAndFiles()
                _uiState.update {
                    it.copy(
                        isDatabaseTransferBusy = false,
                        databaseTransferProgress = null,
                        databaseTransferStatus = null,
                        userMessage = "تم تصدير قاعدة البيانات المشفّرة (.${mode.extension}) بنجاح."
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isDatabaseTransferBusy = false,
                        databaseTransferProgress = null,
                        databaseTransferStatus = null,
                        userMessage = t.localizedMessage ?: "فشل تصدير قاعدة البيانات."
                    )
                }
            } finally {
                password?.let { Arrays.fill(it, '\u0000') }
                withContext(Dispatchers.IO) { searchEngine.cleanupTransferTempCache() }
            }
        }
    }

    fun onImportDatabaseFileSelected(sourceUri: Uri) {
        if (!LicenseManager.getInstance(getApplication()).canImportDatabase()) {
            _uiState.update { it.copy(userMessage = "ميزة استيراد قاعدة البيانات غير مشمولة في الترخيص الحالي") }
            return
        }
        if (_uiState.value.isDatabaseTransferBusy) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDatabaseTransferBusy = true,
                    databaseTransferProgress = 0.02f,
                    databaseTransferStatus = "جارٍ فحص ملف النسخة الاحتياطية...",
                    pendingImportPasswordError = null
                )
            }
            try {
                when (val inspect = searchEngine.inspectEncryptedDatabaseImport(
                    sourceUri = sourceUri,
                    password = null,
                    onProgress = { progress, status ->
                        _uiState.update {
                            it.copy(
                                databaseTransferProgress = progress,
                                databaseTransferStatus = status
                            )
                        }
                    }
                )) {
                    is DatabaseImportInspectResult.PasswordRequired -> {
                        _uiState.update {
                            it.copy(
                                isDatabaseTransferBusy = false,
                                databaseTransferProgress = null,
                                databaseTransferStatus = null,
                                pendingImportUri = sourceUri,
                                pendingImportRequiresPassword = true,
                                pendingImportPasswordError = null
                            )
                        }
                    }
                    is DatabaseImportInspectResult.Ready -> {
                        _uiState.update {
                            it.copy(
                                isDatabaseTransferBusy = false,
                                databaseTransferProgress = null,
                                databaseTransferStatus = null,
                                pendingImportUri = null,
                                pendingImportRequiresPassword = false,
                                pendingImportPasswordError = null,
                                pendingImportPreview = inspect.preview
                            )
                        }
                    }
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.IO) { searchEngine.cleanupTransferTempCache() }
                _uiState.update {
                    it.copy(
                        isDatabaseTransferBusy = false,
                        databaseTransferProgress = null,
                        databaseTransferStatus = null,
                        pendingImportUri = null,
                        pendingImportRequiresPassword = false,
                        pendingImportPasswordError = null,
                        pendingImportPreview = null,
                        userMessage = t.localizedMessage ?: "تعذّر قراءة ملف الاستيراد."
                    )
                }
            }
        }
    }

    fun onSubmitImportPassword(password: CharArray) {
        val uri = _uiState.value.pendingImportUri
        if (uri == null || _uiState.value.isDatabaseTransferBusy) {
            Arrays.fill(password, '\u0000')
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDatabaseTransferBusy = true,
                    databaseTransferProgress = 0.05f,
                    databaseTransferStatus = "جارٍ التحقق من كلمة السر وفك التشفير...",
                    pendingImportPasswordError = null
                )
            }
            try {
                val inspect = searchEngine.inspectEncryptedDatabaseImport(
                    sourceUri = uri,
                    password = password,
                    onProgress = { progress, status ->
                        _uiState.update {
                            it.copy(
                                databaseTransferProgress = progress,
                                databaseTransferStatus = status
                            )
                        }
                    }
                )
                when (inspect) {
                    is DatabaseImportInspectResult.Ready -> {
                        _uiState.update {
                            it.copy(
                                isDatabaseTransferBusy = false,
                                databaseTransferProgress = null,
                                databaseTransferStatus = null,
                                pendingImportUri = null,
                                pendingImportRequiresPassword = false,
                                pendingImportPasswordError = null,
                                pendingImportPreview = inspect.preview
                            )
                        }
                    }
                    is DatabaseImportInspectResult.PasswordRequired -> {
                        _uiState.update {
                            it.copy(
                                isDatabaseTransferBusy = false,
                                databaseTransferProgress = null,
                                databaseTransferStatus = null,
                                pendingImportPasswordError = "يرجى إدخال كلمة سر صالحة."
                            )
                        }
                    }
                }
            } catch (pkgEx: DatabasePackageException) {
                withContext(Dispatchers.IO) { searchEngine.cleanupTransferTempCache() }
                if (pkgEx.isWrongPassword) {
                    _uiState.update {
                        it.copy(
                            isDatabaseTransferBusy = false,
                            databaseTransferProgress = null,
                            databaseTransferStatus = null,
                            pendingImportPasswordError = pkgEx.message ?: "كلمة السر غير صحيحة."
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isDatabaseTransferBusy = false,
                            databaseTransferProgress = null,
                            databaseTransferStatus = null,
                            pendingImportUri = null,
                            pendingImportRequiresPassword = false,
                            pendingImportPasswordError = null,
                            userMessage = pkgEx.message ?: "فشل استيراد الملف."
                        )
                    }
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.IO) { searchEngine.cleanupTransferTempCache() }
                _uiState.update {
                    it.copy(
                        isDatabaseTransferBusy = false,
                        databaseTransferProgress = null,
                        databaseTransferStatus = null,
                        pendingImportUri = null,
                        pendingImportRequiresPassword = false,
                        pendingImportPasswordError = null,
                        userMessage = t.localizedMessage ?: "فشل فك التشفير."
                    )
                }
            } finally {
                Arrays.fill(password, '\u0000')
            }
        }
    }

    fun onConfirmPreparedImport() {
        val preview = _uiState.value.pendingImportPreview ?: return
        if (_uiState.value.isDatabaseTransferBusy) return
        searchJob?.cancel()
        syncJob?.cancel()
        aiCoordinator.onSearchContextInvalidated()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    pendingImportPreview = null,
                    isDatabaseTransferBusy = true,
                    databaseTransferProgress = 0.05f,
                    databaseTransferStatus = "جارٍ استبدال وتشفير قاعدة البيانات...",
                    selectionState = it.selectionState.clear()
                )
            }
            try {
                val outcome = searchEngine.applyPreparedDatabaseImport(
                    preview = preview,
                    onProgress = { progress, status ->
                        _uiState.update {
                            it.copy(
                                databaseTransferProgress = progress,
                                databaseTransferStatus = status
                            )
                        }
                    }
                )
                withContext(Dispatchers.IO) { loadInitialEngineState() }
                _uiState.update {
                    it.copy(
                        searchQuery = "",
                        searchResults = emptyList(),
                        isSearching = false,
                        isDatabaseTransferBusy = false,
                        databaseTransferProgress = null,
                        databaseTransferStatus = null,
                        userMessage = "تم استيراد قاعدة البيانات بنجاح (${outcome.filesCount} ملف، ${outcome.segmentsCount} مقطع)."
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isDatabaseTransferBusy = false,
                        databaseTransferProgress = null,
                        databaseTransferStatus = null,
                        userMessage = t.localizedMessage ?: "فشل استيراد قاعدة البيانات."
                    )
                }
            } finally {
                withContext(Dispatchers.IO) {
                    searchEngine.cancelPreparedImport(preview)
                    searchEngine.cleanupTransferTempCache()
                }
                refreshStatsAndFiles()
            }
        }
    }

    fun onDismissDatabaseImportDialogs() {
        val preview = _uiState.value.pendingImportPreview
        _uiState.update {
            it.copy(
                pendingImportUri = null,
                pendingImportRequiresPassword = false,
                pendingImportPasswordError = null,
                pendingImportPreview = null
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            searchEngine.cancelPreparedImport(preview)
            searchEngine.cleanupTransferTempCache()
        }
    }

    fun onDeleteDatabase() {
        if (_uiState.value.isDatabaseTransferBusy) return
        searchJob?.cancel()
        syncJob?.cancel()
        aiCoordinator.onSearchContextInvalidated()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDatabaseTransferBusy = true,
                    databaseTransferProgress = 0.05f,
                    databaseTransferStatus = "جارٍ حذف قاعدة البيانات...",
                    selectionState = it.selectionState.clear()
                )
            }
            try {
                searchEngine.deleteDatabaseAndReset { progress, status ->
                    _uiState.update {
                        it.copy(
                            databaseTransferProgress = progress,
                            databaseTransferStatus = status
                        )
                    }
                }
                refreshDatabaseStorageUsage()
                withContext(Dispatchers.IO) { loadInitialEngineState() }
                _uiState.update {
                    it.copy(
                        searchQuery = "",
                        searchResults = emptyList(),
                        isSearching = false,
                        isDatabaseTransferBusy = false,
                        databaseTransferProgress = null,
                        databaseTransferStatus = null,
                        userMessage = "تم حذف قاعدة البيانات."
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isDatabaseTransferBusy = false,
                        databaseTransferProgress = null,
                        databaseTransferStatus = null,
                        userMessage = t.localizedMessage ?: "فشل حذف قاعدة البيانات."
                    )
                }
            } finally {
                refreshStatsAndFiles()
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        aiCoordinator.release()
    }
}
