package com.example.fastfilesearch.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Spellcheck
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import com.example.fastfilesearch.R
import com.example.fastfilesearch.SearchUiState
import com.example.fastfilesearch.edition.EditionConfig
import com.example.fastfilesearch.ai.AiInstructionPreset
import com.example.fastfilesearch.ai.AiReportStyle
import com.example.fastfilesearch.ai.CitationTarget
import com.example.fastfilesearch.ai.SearchResultsTab
import com.example.fastfilesearch.export.ExcelExporter
import com.example.fastfilesearch.licensing.LicenseManager
import com.example.fastfilesearch.licensing.LicenseStatus
import com.example.fastfilesearch.model.RecordDetailData
import com.example.fastfilesearch.model.SearchFilter
import com.example.fastfilesearch.model.SearchMethod
import com.example.fastfilesearch.model.SearchResult
import com.example.fastfilesearch.database.DatabasePackageMode
import com.example.fastfilesearch.model.SupportedFileTypeGroups
import com.example.fastfilesearch.security.AppLockManager
import com.example.fastfilesearch.ui.components.AiReportTabContent
import com.example.fastfilesearch.ui.components.AppNotificationManager
import com.example.fastfilesearch.ui.components.ColumnSortFilterDialog
import com.example.fastfilesearch.ui.components.EmptyFolderPrompt
import com.example.fastfilesearch.ui.components.ExcelCellDetailDialogInfo
import com.example.fastfilesearch.ui.components.ExcelFileTopBar
import com.example.fastfilesearch.ui.components.ExcelSheetResolvedRows
import com.example.fastfilesearch.ui.components.ExcelSheetStrip
import com.example.fastfilesearch.ui.components.ExcelSheetUiState
import com.example.fastfilesearch.ui.components.ExcelTableColumnHeaderRow
import com.example.fastfilesearch.ui.components.ExcelTableDataRow
import com.example.fastfilesearch.ui.components.ExcelTableEmptyFilterBanner
import com.example.fastfilesearch.ui.components.ExcelTableSheetFooter
import com.example.fastfilesearch.ui.components.FileDetailsDialog
import com.example.fastfilesearch.ui.components.FileExportChoiceDialog
import com.example.fastfilesearch.ui.components.FileResultGroup
import com.example.fastfilesearch.ui.components.FilterSheet
import com.example.fastfilesearch.ui.components.FloatingResultsTabBar
import com.example.fastfilesearch.ui.components.NoResultsPrompt
import com.example.fastfilesearch.ui.components.ReadyToSearchPrompt
import com.example.fastfilesearch.ui.components.TextDetailInfo
import com.example.fastfilesearch.ui.components.UnifiedTextDetailDialog
import com.example.fastfilesearch.ui.components.WordPdfGroupedCard
import com.example.fastfilesearch.ui.components.buildExcelSheetTables
import com.example.fastfilesearch.ui.components.rememberExcelSheetBaseDimensions
import com.example.fastfilesearch.ui.components.rememberExcelTableColors
import com.example.fastfilesearch.ui.components.resolveExcelSheetRows
import com.example.fastfilesearch.ui.designsystem.AppDesignTokens
import com.example.fastfilesearch.ui.designsystem.AppSectionCard
import com.example.fastfilesearch.ui.designsystem.AppSelectableRow
import com.example.fastfilesearch.ui.designsystem.AppTwoLineMenuIcon
import com.example.fastfilesearch.ui.licensing.LicenseSettingsScreen
import com.example.fastfilesearch.ui.designsystem.LocalAppColors
import com.example.fastfilesearch.ui.designsystem.ProvideAppDesignTokens
import com.example.fastfilesearch.ui.security.AppLockSettingsScreen
import com.example.fastfilesearch.ui.selection.CellKey
import com.example.fastfilesearch.ui.selection.RowKey
import com.example.fastfilesearch.ui.selection.SelectedCellData
import com.example.fastfilesearch.ui.selection.SelectedRowData
import com.example.fastfilesearch.ui.selection.SelectionMode
import com.example.fastfilesearch.ui.settings.AboutScreen
import com.example.fastfilesearch.ui.settings.AiInstructionsScreen
import com.example.fastfilesearch.ui.settings.DatabaseManagementScreen
import com.example.fastfilesearch.ui.settings.DefaultSearchMethodScreen
import com.example.fastfilesearch.ui.settings.LocalAiSettingsScreen
import com.example.fastfilesearch.ui.settings.PermissionsScreen
import com.example.fastfilesearch.ui.settings.SettingsScreen
import com.example.fastfilesearch.ui.settings.SupportedFormatsScreen
import com.example.fastfilesearch.ui.settings.ThemeSettingsScreen
import com.example.fastfilesearch.ui.settings.WorkspacesScreen
import com.example.fastfilesearch.util.ValueInteractionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class AppDestination {
    SEARCH,
    SETTINGS,
    DATABASE,
    WORKSPACES,
    THEME_SETTINGS,
    DEFAULT_SEARCH_METHOD,
    PERMISSIONS,
    APP_LOCK,
    SUPPORTED_FORMATS,
    ABOUT,
    LICENSE,
    LOCAL_AI_SETTINGS,
    AI_INSTRUCTIONS_SETTINGS
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(
    uiState: SearchUiState,
    onSelectFolderClick: () -> Unit,
    onRefreshClick: () -> Unit,
    onQueryChanged: (String) -> Unit,
    onClearQuery: () -> Unit,
    onOpenFile: (String) -> Unit,
    onDismissMessage: () -> Unit,
    onSelectWorkspace: (String?) -> Unit = {},
    onAddWorkspace: (Uri, String) -> Unit = { _, _ -> },
    onRenameWorkspace: (String, String) -> Unit = { _, _ -> },
    onDeleteWorkspace: (String) -> Unit = {},
    onToggleBackgroundSync: (Boolean) -> Unit = {},
    onFilterChanged: (SearchFilter) -> Unit = {},
    onToggleStretchSingleColumn: (Boolean) -> Unit = {},
    onToggleShowAllRows: (Boolean) -> Unit = {},
    onToggleVerticalCopyFormat: (Boolean) -> Unit = {},
    onToggleExpandFullCellText: (Boolean) -> Unit = {},
    onSetAppTheme: (String) -> Unit = {},
    onSetDefaultSearchMethod: (SearchMethod) -> Unit = {},
    onSubmitSearch: (String) -> Unit = {},
    onSelectHistoryQuery: (String) -> Unit = {},
    onRemoveHistoryItem: (String) -> Unit = {},
    onClearSearchHistory: () -> Unit = {},
    onToggleSearchHistoryEnabled: (Boolean) -> Unit = {},
    onAddRowsToSelection: (List<SelectedRowData>) -> Unit = {},
    onSetExportingState: (Boolean, String?) -> Unit = { _, _ -> },
    onDismissWorkspaceStatusMessage: () -> Unit = {},
    onToggleRowSelection: (SelectedRowData) -> Unit = {},
    onToggleCellSelection: (SelectedCellData) -> Unit = {},
    onSelectAllRows: (List<SelectedRowData>) -> Unit = {},
    onSelectAllCells: (List<SelectedCellData>) -> Unit = {},
    onClearSelection: () -> Unit = {},
    onSelectResultsTab: (SearchResultsTab, List<SearchResult>, String) -> Unit = { _, _, _ -> },
    onChangeAiReportStyle: (AiReportStyle, List<SearchResult>, String) -> Unit = { _, _, _ -> },
    onRegenerateAiReport: (List<SearchResult>, String) -> Unit = { _, _ -> },
    onProceedDespiteLowRam: (List<SearchResult>, String) -> Unit = { _, _ -> },
    onStopAiGeneration: () -> Unit = {},
    onImportAiModel: (Uri, List<SearchResult>, String) -> Unit = { _, _, _ -> },
    onRemoveAiModel: () -> Unit = {},
    onUnloadAiModel: () -> Unit = {},
    onToggleAiEnabled: (Boolean) -> Unit = {},
    onSelectAiInstructionPreset: (AiInstructionPreset, List<SearchResult>, String) -> Unit = { _, _, _ -> },
    onSaveAiInstructionPreset: (AiInstructionPreset, List<SearchResult>, String) -> Unit = { _, _, _ -> },
    onDeleteAiInstructionPreset: (String, List<SearchResult>, String) -> Unit = { _, _, _ -> },
    onCheckDeletedWorkspaces: () -> Unit = {},
    onRefreshDatabaseStorageUsage: () -> Unit = {},
    onExportDatabaseToUri: (Uri, DatabasePackageMode, CharArray?) -> Unit = { _, _, _ -> },
    onImportDatabaseFileSelected: (Uri) -> Unit = {},
    onSubmitImportPassword: (CharArray) -> Unit = {},
    onConfirmPreparedImport: () -> Unit = {},
    onDismissDatabaseImportDialogs: () -> Unit = {},
    onDeleteDatabase: () -> Unit = {},
    lockManager: AppLockManager = AppLockManager.getInstance(LocalContext.current),
    licenseManager: LicenseManager = LicenseManager.getInstance(LocalContext.current),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val coroutineScope = rememberCoroutineScope()
    var currentDestination by rememberSaveable { mutableStateOf(AppDestination.SEARCH) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showWorkspaceSwitcherSheet by remember { mutableStateOf(false) }
    var activeRecordDetail by remember { mutableStateOf<RecordDetailData?>(null) }
    var showSelectionExcelMenu by remember { mutableStateOf(false) }
    var showExportAllMenu by remember { mutableStateOf(false) }
    var pendingWorkbookToSave by remember { mutableStateOf<org.apache.poi.xssf.usermodel.XSSFWorkbook?>(null) }
    var pendingExportItemCount by remember { mutableStateOf(0) }
    var collapsedFileUris by remember { mutableStateOf<Set<String>>(emptySet()) }
    val resultsListState = rememberLazyListState()
    val excelSheetStates = remember { mutableMapOf<String, ExcelSheetUiState>() }
    var activeExcelCellDetail by remember { mutableStateOf<ExcelCellDetailDialogInfo?>(null) }
    var activeFileDetailsGroup by remember { mutableStateOf<FileResultGroup?>(null) }
    var activeExportChoiceGroup by remember { mutableStateOf<FileResultGroup?>(null) }
    var pendingCitationTarget by remember { mutableStateOf<CitationTarget?>(null) }
    var highlightedCitationTarget by remember { mutableStateOf<CitationTarget?>(null) }

    LaunchedEffect(highlightedCitationTarget) {
        if (highlightedCitationTarget != null) {
            delay(2200L)
            highlightedCitationTarget = null
        }
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    ) { uri ->
        val wb = pendingWorkbookToSave
        val exportedCount = pendingExportItemCount
        if (uri != null && wb != null) {
            onSetExportingState(true, "جارٍ حفظ ملف Excel...")
            coroutineScope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { os ->
                            ExcelExporter.writeWorkbookToStream(wb, os)
                        } ?: throw IllegalStateException("تعذر فتح مسار الحفظ")
                    }
                    val countSuffix = if (exportedCount > 0) " ($exportedCount عنصر)" else ""
                    AppNotificationManager.show("تم حفظ ملف Excel بنجاح$countSuffix")
                } catch (e: Exception) {
                    AppNotificationManager.show("فشل حفظ الملف: ${e.message}")
                } finally {
                    pendingWorkbookToSave = null
                    pendingExportItemCount = 0
                    onSetExportingState(false, null)
                }
            }
        } else {
            wb?.close()
            pendingWorkbookToSave = null
            pendingExportItemCount = 0
            onSetExportingState(false, null)
            if (wb != null) {
                AppNotificationManager.show("تم إلغاء حفظ ملف Excel")
            }
        }
    }

    fun startExcelSave(
        itemCount: Int,
        buildWorkbook: () -> org.apache.poi.xssf.usermodel.XSSFWorkbook
    ) {
        if (!licenseManager.canExportExcel()) {
            AppNotificationManager.show("ميزة تصدير Excel غير مشمولة في الترخيص الحالي")
            return
        }
        onSetExportingState(true, "جارٍ تجهيز ملف Excel...")
        coroutineScope.launch {
            try {
                val wb = withContext(Dispatchers.IO) { buildWorkbook() }
                pendingWorkbookToSave = wb
                pendingExportItemCount = itemCount
                lockManager.suppressNextLockOnce()
                val timestamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                createDocumentLauncher.launch("${EditionConfig.exportFilePrefix}_$timestamp.xlsx")
            } catch (e: Exception) {
                onSetExportingState(false, null)
                AppNotificationManager.show("فشل تجهيز ملف Excel: ${e.message}")
            }
        }
    }

    fun startExcelShare(
        itemCount: Int,
        buildAndCacheFile: suspend () -> java.io.File
    ) {
        if (!licenseManager.canExportExcel()) {
            AppNotificationManager.show("ميزة تصدير Excel غير مشمولة في الترخيص الحالي")
            return
        }
        onSetExportingState(true, "جارٍ تجهيز ملف Excel للمشاركة...")
        coroutineScope.launch {
            try {
                lockManager.suppressNextLockOnce()
                val file = buildAndCacheFile()
                onSetExportingState(false, null)
                ExcelExporter.shareExcelFile(context, file)
                val countSuffix = if (itemCount > 0) " ($itemCount عنصر)" else ""
                AppNotificationManager.show("تم تجهيز ملف Excel للمشاركة$countSuffix")
            } catch (e: Exception) {
                onSetExportingState(false, null)
                AppNotificationManager.show("فشل تصدير ملف Excel: ${e.message}")
            }
        }
    }

    if (uiState.selectionState.isActive) {
        BackHandler {
            onClearSelection()
        }
    }

    LaunchedEffect(uiState.userMessage) {
        val msg = uiState.userMessage
        if (msg != null) {
            AppNotificationManager.show(msg)
            onDismissMessage()
        }
    }

    LaunchedEffect(uiState.searchQuery) {
        collapsedFileUris = emptySet()
        excelSheetStates.clear()
        activeExcelCellDetail = null
        activeFileDetailsGroup = null
        activeExportChoiceGroup = null
        pendingCitationTarget = null
        highlightedCitationTarget = null
        if (resultsListState.firstVisibleItemIndex > 0 || resultsListState.firstVisibleItemScrollOffset > 0) {
            resultsListState.scrollToItem(0)
        }
        if (uiState.searchQuery.isNotBlank()) {
            currentDestination = AppDestination.SEARCH
            activeRecordDetail = null
        }
    }

    // Group results by file URI: Word/PDF use Grouped Card, Excel/Text use Official Excel Grid
    val groupedResults = remember(uiState.searchResults) {
        uiState.searchResults
            .groupBy { it.fileUri }
            .map { (uri, results) ->
                val fileName = results.firstOrNull()?.fileName ?: ""
                FileResultGroup(
                    fileUri = uri,
                    fileName = fileName,
                    isDocument = TableCellHelper.isDocumentType(fileName),
                    results = results
                )
            }
    }

    val allSelectableRows = remember(groupedResults) {
        groupedResults.flatMap { group ->
            TableCellHelper.buildSelectableRowsForFile(
                fileUri = group.fileUri,
                fileName = group.fileName,
                isDocument = group.isDocument,
                results = group.results,
                combineDocumentRows = true
            )
        }
    }

    val indexedFilesByUri = remember(uiState.indexedFiles) {
        uiState.indexedFiles.associateBy { it.uri }
    }
    val workspacesById = remember(uiState.workspaces) {
        uiState.workspaces.associateBy { it.id }
    }

    val exportFileResults: (List<SearchResult>, Boolean) -> Unit = { resultsToExport, saveToDevice ->
        if (saveToDevice) {
            startExcelSave(itemCount = resultsToExport.size) {
                ExcelExporter.buildWorkbookForAllResults(resultsToExport)
            }
        } else {
            startExcelShare(itemCount = resultsToExport.size) {
                ExcelExporter.exportAllResultsToCache(context, resultsToExport)
            }
        }
    }

    val fileSheetTables = remember(groupedResults) {
        groupedResults.associate { group ->
            group.fileUri to if (group.isDocument) emptyList() else buildExcelSheetTables(group)
        }
    }

    val activeSheetKeys = remember(fileSheetTables) {
        fileSheetTables.values.flatten().map { it.sheetResetKey }.toSet()
    }
    LaunchedEffect(activeSheetKeys) {
        excelSheetStates.keys.retainAll(activeSheetKeys)
    }

    val sheetSortFilterSnapshots = groupedResults
        .filterNot { it.isDocument }
        .flatMap { group -> fileSheetTables[group.fileUri].orEmpty() }
        .associate { sheetData ->
            val sheetState = excelSheetStates.getOrPut(sheetData.sheetResetKey) { ExcelSheetUiState() }
            sheetData.sheetResetKey to sheetState.sortFilterState
        }

    val tableFilterSignature = remember(sheetSortFilterSnapshots) {
        sheetSortFilterSnapshots.entries
            .filter { it.value.hasActiveConstraints() }
            .sortedBy { it.key }
            .joinToString(";") { (k, state) ->
                val sortStr = state.sort?.let { "${it.colIndex}:${it.order.name}" } ?: ""
                val activeStr = state.activeFilters.entries
                    .sortedBy { it.key }
                    .joinToString(",") { "${it.key}=${it.value.sorted().joinToString("|")}" }
                val textStr = state.textFilters.entries
                    .sortedBy { it.key }
                    .joinToString(",") { "${it.key}=${it.value.operator.name}:${it.value.query}" }
                "$k[$sortStr][$activeStr][$textStr]"
            }
    }

    val displayedFilteredResults = remember(groupedResults, fileSheetTables, sheetSortFilterSnapshots) {
        groupedResults.flatMap { group ->
            if (group.isDocument) {
                group.results
            } else {
                fileSheetTables[group.fileUri].orEmpty().flatMap { sheetData ->
                    val filterState = sheetSortFilterSnapshots[sheetData.sheetResetKey] ?: TableSortFilterState()
                    if (!filterState.hasActiveConstraints()) {
                        sheetData.rawSortedResults
                    } else {
                        TableSortFilterHelper.applyFilterAndSort(
                            items = sheetData.rawSortedResults,
                            state = filterState
                        ) { res -> TableCellHelper.splitIntoCells(res.snippet) }
                    }
                }
            }
        }
    }

    val modelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportAiModel(uri, displayedFilteredResults, tableFilterSignature)
        }
    }

    val launchAiModelPicker: () -> Unit = {
        lockManager.suppressNextLockOnce()
        try {
            modelPickerLauncher.launch(arrayOf("*/*"))
        } catch (e: Exception) {
            lockManager.clearSuppressedLock()
            AppNotificationManager.show("تعذر فتح مستعرض الملفات: ${e.localizedMessage}")
        }
    }

    val allSelectableCells = remember(groupedResults) {
        val list = mutableListOf<SelectedCellData>()
        groupedResults.filterNot { it.isDocument }.forEach { group ->
            group.results.forEachIndexed { rIdx, res ->
                val sheet = res.sheetName ?: "ورقة 1"
                val cells = TableCellHelper.splitIntoCells(res.snippet)
                val rowNum = res.rowNumber?.toString() ?: (rIdx + 1).toString()
                cells.forEachIndexed { cIdx, cellVal ->
                    val colName = res.columnHeaders.getOrNull(cIdx)?.takeIf { it.isNotBlank() } ?: "عمود ${cIdx + 1}"
                    list.add(
                        SelectedCellData(
                            key = CellKey(group.fileUri, sheet, rIdx, cIdx),
                            fileName = group.fileName,
                            sheetName = sheet,
                            rowNumber = rowNum,
                            columnName = colName,
                            value = cellVal
                        )
                    )
                }
            }
        }
        list
    }

    val isDark = when (uiState.appTheme) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }

    ProvideAppDesignTokens(isDark = isDark) {
        val colors = LocalAppColors.current

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            if (activeRecordDetail != null) {
                RecordDetailScreen(
                    data = activeRecordDetail!!,
                    verticalCopyFormat = uiState.verticalCopyFormat,
                    isDark = isDark,
                    onBack = { activeRecordDetail = null }
                )
                return@CompositionLocalProvider
            }

            when (currentDestination) {
                AppDestination.SETTINGS -> {
                    val currentLockMode by lockManager.lockModeFlow.collectAsState()
                    val licenseStatus = remember(currentDestination) { licenseManager.getLicenseStatus() }
                    val payload = remember(currentDestination) { licenseManager.getActivePayload() }
                    val licenseLabel = when {
                        licenseStatus != LicenseStatus.ACTIVE -> "غير مفعّل"
                        payload == null -> "—"
                        payload.isPermanent -> "دائم"
                        else -> {
                            val daysRemaining = ((payload.exp * 1000L - System.currentTimeMillis()) / (24 * 3600 * 1000L)).toInt().coerceAtLeast(0)
                            "متبقي $daysRemaining يوماً"
                        }
                    }

                    SettingsScreen(
                        uiState = uiState,
                        onSelectFolderClick = onSelectFolderClick,
                        onRefreshClick = onRefreshClick,
                        onToggleStretchSingleColumn = onToggleStretchSingleColumn,
                        onToggleShowAllRows = onToggleShowAllRows,
                        onToggleVerticalCopyFormat = onToggleVerticalCopyFormat,
                        onToggleExpandFullCellText = onToggleExpandFullCellText,
                        onNavigateToDatabase = { currentDestination = AppDestination.DATABASE },
                        onNavigateToWorkspaces = { currentDestination = AppDestination.WORKSPACES },
                        onToggleBackgroundSync = onToggleBackgroundSync,
                        onNavigateToDefaultSearchMethod = { currentDestination = AppDestination.DEFAULT_SEARCH_METHOD },
                        onToggleSearchHistoryEnabled = onToggleSearchHistoryEnabled,
                        onClearSearchHistory = onClearSearchHistory,
                        onNavigateToTheme = { currentDestination = AppDestination.THEME_SETTINGS },
                        onNavigateToPermissions = { currentDestination = AppDestination.PERMISSIONS },
                        onNavigateToAppLock = { currentDestination = AppDestination.APP_LOCK },
                        lockModeLabel = currentLockMode.shortTitleArabic,
                        onNavigateToLicense = { currentDestination = AppDestination.LICENSE },
                        licenseLabel = licenseLabel,
                        onNavigateToSupportedFormats = { currentDestination = AppDestination.SUPPORTED_FORMATS },
                        onNavigateToAbout = { currentDestination = AppDestination.ABOUT },
                        onNavigateToLocalAi = { currentDestination = AppDestination.LOCAL_AI_SETTINGS },
                        onToggleAiEnabled = onToggleAiEnabled,
                        onBack = { currentDestination = AppDestination.SEARCH }
                    )
                    return@CompositionLocalProvider
                }

                AppDestination.LOCAL_AI_SETTINGS -> {
                    LocalAiSettingsScreen(
                        aiState = uiState.aiReport,
                        isAiEnabled = uiState.isAiEnabled,
                        onToggleAiEnabled = onToggleAiEnabled,
                        onPickModelClick = launchAiModelPicker,
                        onRemoveModelClick = onRemoveAiModel,
                        onUnloadModelClick = onUnloadAiModel,
                        onNavigateToInstructions = {
                            currentDestination = AppDestination.AI_INSTRUCTIONS_SETTINGS
                        },
                        onBack = { currentDestination = AppDestination.SETTINGS }
                    )
                    return@CompositionLocalProvider
                }

                AppDestination.AI_INSTRUCTIONS_SETTINGS -> {
                    AiInstructionsScreen(
                        presets = uiState.aiReport.instructionPresets,
                        activePresetId = uiState.aiReport.activeInstructionPreset.id,
                        onSelectPreset = { preset ->
                            onSelectAiInstructionPreset(preset, displayedFilteredResults, tableFilterSignature)
                        },
                        onSavePreset = { preset ->
                            onSaveAiInstructionPreset(preset, displayedFilteredResults, tableFilterSignature)
                        },
                        onDeletePreset = { presetId ->
                            onDeleteAiInstructionPreset(presetId, displayedFilteredResults, tableFilterSignature)
                        },
                        onBack = { currentDestination = AppDestination.LOCAL_AI_SETTINGS }
                    )
                    return@CompositionLocalProvider
                }

                AppDestination.LICENSE -> {
                    LicenseSettingsScreen(
                        licenseManager = licenseManager,
                        onBack = { currentDestination = AppDestination.SETTINGS },
                        isDark = isDark
                    )
                    return@CompositionLocalProvider
                }

                AppDestination.APP_LOCK -> {
                    AppLockSettingsScreen(
                        lockManager = lockManager,
                        onBack = { currentDestination = AppDestination.SETTINGS }
                    )
                    return@CompositionLocalProvider
                }

                AppDestination.WORKSPACES -> {
                    WorkspacesScreen(
                        uiState = uiState,
                        onSelectWorkspace = onSelectWorkspace,
                        onAddWorkspace = onAddWorkspace,
                        onRenameWorkspace = onRenameWorkspace,
                        onDeleteWorkspace = onDeleteWorkspace,
                        onCheckDeletedWorkspaces = onCheckDeletedWorkspaces,
                        onDismissStatusMessage = onDismissWorkspaceStatusMessage,
                        onBack = { currentDestination = AppDestination.SETTINGS }
                    )
                    return@CompositionLocalProvider
                }

                AppDestination.THEME_SETTINGS -> {
                    ThemeSettingsScreen(
                        currentTheme = uiState.appTheme,
                        onSetTheme = onSetAppTheme,
                        onBack = { currentDestination = AppDestination.SETTINGS }
                    )
                    return@CompositionLocalProvider
                }

                AppDestination.DEFAULT_SEARCH_METHOD -> {
                    DefaultSearchMethodScreen(
                        currentMethod = uiState.defaultSearchMethod,
                        onSetMethod = onSetDefaultSearchMethod,
                        onBack = { currentDestination = AppDestination.SETTINGS }
                    )
                    return@CompositionLocalProvider
                }

                AppDestination.PERMISSIONS -> {
                    PermissionsScreen(
                        folderUri = uiState.folderUri ?: uiState.workspaces.firstOrNull()?.let { Uri.parse(it.uri) },
                        onSelectFolderClick = onSelectFolderClick,
                        onBack = { currentDestination = AppDestination.SETTINGS }
                    )
                    return@CompositionLocalProvider
                }

                AppDestination.SUPPORTED_FORMATS -> {
                    SupportedFormatsScreen(
                        onBack = { currentDestination = AppDestination.SETTINGS }
                    )
                    return@CompositionLocalProvider
                }

                AppDestination.ABOUT -> {
                    AboutScreen(
                        onBack = { currentDestination = AppDestination.SETTINGS }
                    )
                    return@CompositionLocalProvider
                }

                AppDestination.DATABASE -> {
                    DatabaseManagementScreen(
                        uiState = uiState,
                        lockManager = lockManager,
                        canExportDatabase = licenseManager.canExportDatabase(),
                        canImportDatabase = licenseManager.canImportDatabase(),
                        onRefreshStorageUsage = onRefreshDatabaseStorageUsage,
                        onExportDatabaseToUri = onExportDatabaseToUri,
                        onImportFileSelected = onImportDatabaseFileSelected,
                        onSubmitImportPassword = onSubmitImportPassword,
                        onConfirmPreparedImport = onConfirmPreparedImport,
                        onDismissImportDialogs = onDismissDatabaseImportDialogs,
                        onDeleteDatabase = onDeleteDatabase,
                        onBack = { currentDestination = AppDestination.SETTINGS }
                    )
                    return@CompositionLocalProvider
                }

                AppDestination.SEARCH -> {
                    // Fallthrough to main search layout
                }
            }

            // Monochromatic Filter Bottom Sheet
            if (showFilterSheet) {
                FilterSheet(
                    uiState = uiState,
                    onApply = { newFilter ->
                        onFilterChanged(newFilter)
                        showFilterSheet = false
                    },
                    onDismiss = {
                        showFilterSheet = false
                    }
                )
            }

            activeFileDetailsGroup?.let { detailsGroup ->
                val detailsRecord = indexedFilesByUri[detailsGroup.fileUri]
                val detailsWorkspaceName = detailsRecord?.let { workspacesById[it.workspaceId]?.name }
                FileDetailsDialog(
                    fileName = detailsGroup.fileName,
                    matchesCount = detailsGroup.results.size,
                    fileRecord = detailsRecord,
                    workspaceName = detailsWorkspaceName,
                    onOpenFile = { onOpenFile(detailsGroup.fileUri) },
                    onDismissRequest = { activeFileDetailsGroup = null }
                )
            }

            activeExportChoiceGroup?.let { exportGroup ->
                FileExportChoiceDialog(
                    fileName = exportGroup.fileName,
                    onDismissRequest = { activeExportChoiceGroup = null },
                    onSaveToDevice = { exportFileResults(exportGroup.results, true) },
                    onShareFile = { exportFileResults(exportGroup.results, false) }
                )
            }

            activeExcelCellDetail?.let { info ->
                UnifiedTextDetailDialog(
                    info = TextDetailInfo(
                        title = info.columnName,
                        subtitle = "صف ${info.rowNumber}",
                        text = info.fullText,
                        query = info.query,
                        searchFilter = uiState.searchFilter
                    ),
                    onDismissRequest = { activeExcelCellDetail = null },
                    isDark = isDark
                )
            }

            // Quick Workspace Switcher Bottom Sheet matching the reference image
            if (showWorkspaceSwitcherSheet) {
                ModalBottomSheet(
                    onDismissRequest = { showWorkspaceSwitcherSheet = false },
                    containerColor = colors.cardBackground,
                    shape = RoundedCornerShape(
                        topStart = AppDesignTokens.BottomSheetCornerRadius,
                        topEnd = AppDesignTokens.BottomSheetCornerRadius
                    ),
                    dragHandle = {
                        Box(
                            modifier = Modifier
                                .padding(vertical = 10.dp)
                                .width(42.dp)
                                .height(4.5.dp)
                                .clip(CircleShape)
                                .background(colors.divider)
                        )
                    }
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colors.cardBackground)
                                .navigationBarsPadding()
                        ) {
                            // Header: Title on right, Close (×) on left
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "اختيار المجلد",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textPrimary
                                )
                                IconButton(
                                    onClick = { showWorkspaceSwitcherSheet = false },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "إغلاق",
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))

                            // "جميع المجلدات" option
                            WorkspaceSwitcherItem(
                                title = "جميع المجلدات",
                                isSelected = uiState.activeWorkspace == null,
                                onClick = {
                                    onSelectWorkspace(null)
                                    showWorkspaceSwitcherSheet = false
                                }
                            )

                            // List of configured workspaces separated by clean thin dividers
                            uiState.workspaces.forEach { ws ->
                                HorizontalDivider(
                                    color = colors.divider,
                                    thickness = AppDesignTokens.DividerThickness,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                                WorkspaceSwitcherItem(
                                    title = ws.name,
                                    isSelected = uiState.activeWorkspace?.id == ws.id,
                                    onClick = {
                                        onSelectWorkspace(ws.id)
                                        showWorkspaceSwitcherSheet = false
                                    }
                                )
                            }

                            Spacer(modifier = Modifier.height(20.dp))
                        }
                    }
                }
            }

            val hasWorkspaces = uiState.folderUri != null || uiState.workspaces.isNotEmpty()
            val showFloatingTabBar = uiState.isAiEnabled &&
                hasWorkspaces &&
                uiState.searchQuery.isNotBlank() &&
                uiState.searchResults.isNotEmpty()

            Scaffold(
                modifier = modifier.fillMaxSize(),
                containerColor = colors.screenBackground,
                bottomBar = {
                    if (showFloatingTabBar) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(top = 6.dp, bottom = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            FloatingResultsTabBar(
                                selectedTab = uiState.aiReport.activeTab,
                                onSelectTab = { targetTab ->
                                    onSelectResultsTab(
                                        targetTab,
                                        displayedFilteredResults,
                                        tableFilterSignature
                                    )
                                }
                            )
                        }
                    }
                },
                topBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.screenBackground)
                        .statusBarsPadding()
                ) {
                    if (uiState.selectionState.isActive) {
                        // Contextual Selection Action Bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .background(colors.cardBackground)
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            // Right side in RTL: Close + Count
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                IconButton(onClick = onClearSelection) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "إلغاء التحديد",
                                        tint = colors.textPrimary
                                    )
                                }
                                Text(
                                    text = uiState.selectionState.getFormattedCountArabic(),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textPrimary
                                )
                            }

                            // Left side in RTL: Action buttons (Select All, Copy, Share, Excel)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                // Select All
                                IconButton(
                                    onClick = {
                                        if (uiState.selectionState.mode == SelectionMode.ROWS) {
                                            onSelectAllRows(allSelectableRows)
                                        } else if (uiState.selectionState.mode == SelectionMode.CELLS) {
                                            onSelectAllCells(allSelectableCells)
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.SelectAll,
                                        contentDescription = "تحديد الكل",
                                        tint = colors.textPrimary
                                    )
                                }

                                // Copy
                                IconButton(
                                    onClick = {
                                        val text = if (uiState.selectionState.mode == SelectionMode.ROWS) {
                                            ValueInteractionHelper.formatMultipleRows(
                                                uiState.selectionState.selectedRows.values.toList(),
                                                uiState.verticalCopyFormat
                                            )
                                        } else {
                                            ValueInteractionHelper.formatMultipleCells(
                                                uiState.selectionState.selectedCells.values.toList(),
                                                uiState.verticalCopyFormat
                                            )
                                        }
                                        clipboardManager.setText(AnnotatedString(text))
                                        AppNotificationManager.show("تم نسخ ${uiState.selectionState.getFormattedCountArabic()} إلى الحافظة")
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ContentCopy,
                                        contentDescription = "نسخ",
                                        tint = colors.textPrimary
                                    )
                                }

                                // Share text
                                IconButton(
                                    onClick = {
                                        lockManager.suppressNextLockOnce()
                                        val text = if (uiState.selectionState.mode == SelectionMode.ROWS) {
                                            ValueInteractionHelper.formatMultipleRows(
                                                uiState.selectionState.selectedRows.values.toList(),
                                                uiState.verticalCopyFormat
                                            )
                                        } else {
                                            ValueInteractionHelper.formatMultipleCells(
                                                uiState.selectionState.selectedCells.values.toList(),
                                                uiState.verticalCopyFormat
                                            )
                                        }
                                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                            putExtra(Intent.EXTRA_TEXT, text)
                                            type = "text/plain"
                                        }
                                        val chooser = Intent.createChooser(sendIntent, "مشاركة النص المحدد")
                                        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        context.startActivity(chooser)
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Share,
                                        contentDescription = "مشاركة نص",
                                        tint = colors.textPrimary
                                    )
                                }

                                // Excel Menu (Share / Save)
                                Box {
                                    IconButton(onClick = {
                                        if (!licenseManager.canExportExcel()) {
                                            AppNotificationManager.show("ميزة تصدير Excel غير مشمولة في الترخيص الحالي")
                                        } else {
                                            showSelectionExcelMenu = true
                                        }
                                    }) {
                                        Icon(
                                            imageVector = Icons.Outlined.TableChart,
                                            contentDescription = "Excel",
                                            tint = colors.textPrimary
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = showSelectionExcelMenu,
                                        onDismissRequest = { showSelectionExcelMenu = false },
                                        modifier = Modifier
                                            .background(colors.cardBackground)
                                            .border(0.5.dp, colors.divider, RoundedCornerShape(8.dp))
                                    ) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "مشاركة كملف Excel (.xlsx)",
                                                    color = colors.textPrimary,
                                                    fontSize = 14.sp
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Outlined.Share,
                                                    contentDescription = null,
                                                    tint = colors.textPrimary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            },
                                            onClick = {
                                                showSelectionExcelMenu = false
                                                val mode = uiState.selectionState.mode
                                                val rowsCopy = uiState.selectionState.selectedRows.values.toList()
                                                val cellsCopy = uiState.selectionState.selectedCells.values.toList()
                                                val count = if (mode == SelectionMode.ROWS) rowsCopy.size else cellsCopy.size
                                                startExcelShare(itemCount = count) {
                                                    if (mode == SelectionMode.ROWS) {
                                                        ExcelExporter.exportRowsToCache(context, rowsCopy)
                                                    } else {
                                                        ExcelExporter.exportCellsToCache(context, cellsCopy)
                                                    }
                                                }
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "حفظ كملف Excel (.xlsx)",
                                                    color = colors.textPrimary,
                                                    fontSize = 14.sp
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Outlined.FileDownload,
                                                    contentDescription = null,
                                                    tint = colors.textPrimary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            },
                                            onClick = {
                                                showSelectionExcelMenu = false
                                                val mode = uiState.selectionState.mode
                                                val rowsCopy = uiState.selectionState.selectedRows.values.toList()
                                                val cellsCopy = uiState.selectionState.selectedCells.values.toList()
                                                val count = if (mode == SelectionMode.ROWS) rowsCopy.size else cellsCopy.size
                                                startExcelSave(itemCount = count) {
                                                    if (mode == SelectionMode.ROWS) {
                                                        ExcelExporter.buildWorkbookForRows(rowsCopy)
                                                    } else {
                                                        ExcelExporter.buildWorkbookForCells(cellsCopy)
                                                    }
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = colors.divider, thickness = 1.dp)
                    } else {
                        CenterAlignedTopAppBar(
                            title = {
                                val topBarTitle = if (uiState.activeWorkspace != null) {
                                    uiState.activeWorkspace.name
                                } else if (uiState.workspaces.isNotEmpty()) {
                                    "جميع المجلدات (${uiState.workspaces.size})"
                                } else {
                                    stringResource(R.string.app_name)
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { showWorkspaceSwitcherSheet = true }
                                            .padding(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = topBarTitle,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 18.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = colors.textPrimary
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Icon(
                                            imageVector = Icons.Default.KeyboardArrowDown,
                                            contentDescription = "اختيار المجلد",
                                            tint = colors.textPrimary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    if (uiState.folderUri != null || uiState.workspaces.isNotEmpty()) {
                                        Text(
                                            text = "${uiState.filesCount} ملف مفهرس • ${uiState.segmentsCount} مقطع",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.textSecondary
                                        )
                                    }
                                }
                            },
                            navigationIcon = {
                                IconButton(onClick = {
                                    onUnloadAiModel()
                                    currentDestination = AppDestination.SETTINGS
                                }) {
                                    AppTwoLineMenuIcon(
                                        tint = colors.textPrimary
                                    )
                                }
                            },
                            actions = {
                                val isIndexing = uiState.indexProgress.isIndexing
                                val rotation = if (isIndexing) {
                                    val infiniteTransition = rememberInfiniteTransition(label = "spin")
                                    val angle by infiniteTransition.animateFloat(
                                        initialValue = 0f,
                                        targetValue = 360f,
                                        animationSpec = infiniteRepeatable(
                                            animation = tween(1000, easing = FastOutSlowInEasing),
                                            repeatMode = RepeatMode.Restart
                                        ),
                                        label = "spinAngle"
                                    )
                                    angle
                                } else 0f

                                val hasWorkspaces = uiState.folderUri != null || uiState.workspaces.isNotEmpty()
                                IconButton(
                                    onClick = onRefreshClick,
                                    enabled = hasWorkspaces && !isIndexing
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = "تحديث الفهرس",
                                        modifier = Modifier.graphicsLayer { rotationZ = rotation },
                                        tint = if (hasWorkspaces && !isIndexing)
                                            colors.textPrimary
                                        else
                                            colors.textSecondary.copy(alpha = 0.38f)
                                    )
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = colors.screenBackground
                            )
                        )

                        // Indexing Progress Bar
                        AnimatedVisibility(visible = uiState.indexProgress.isIndexing) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(colors.cardBackground)
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                            ) {
                                val progress = uiState.indexProgress
                                if (progress.total > 0) {
                                    LinearProgressIndicator(
                                        progress = { progress.current.toFloat() / progress.total.toFloat() },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(2.dp)),
                                        color = colors.controlActiveBackground,
                                        trackColor = colors.divider
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(2.dp)),
                                        color = colors.controlActiveBackground,
                                        trackColor = colors.divider
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = progress.statusMessage,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Export / File Operation Progress Bar
                        AnimatedVisibility(visible = uiState.isExportingExcel) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(colors.cardBackground)
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                            ) {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(2.dp)),
                                    color = colors.controlActiveBackground,
                                    trackColor = colors.divider
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = uiState.exportingMessage ?: "جارٍ تجهيز ملف Excel...",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            val bottomContentPadding = innerPadding.calculateBottomPadding()
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding())
                    .then(
                        if (!showFloatingTabBar) {
                            Modifier.padding(bottom = bottomContentPadding)
                        } else {
                            Modifier
                        }
                    )
            ) {
                Spacer(modifier = Modifier.height(8.dp))

                // Integrated Search Bar with Filter Icon matching design
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Search Input Box
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isDark) Color(0xFF262A30) else Color(0xFFEFEFEF))
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "بحث",
                                modifier = Modifier.size(21.dp),
                                tint = if (isDark) Color(0xFF8E8E93) else Color(0xFF757575)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            BasicTextField(
                                value = uiState.searchQuery,
                                onValueChange = onQueryChanged,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(
                                    onSearch = {
                                        onSubmitSearch(uiState.searchQuery)
                                        keyboardController?.hide()
                                    }
                                ),
                                textStyle = TextStyle(
                                    fontSize = 15.sp,
                                    color = if (isDark) Color(0xFFEDEDED) else Color(0xFF1A1A1A)
                                ),
                                decorationBox = { innerTextField ->
                                    if (uiState.searchQuery.isEmpty()) {
                                        Text(
                                            text = "البحث",
                                            fontSize = 15.sp,
                                            color = if (isDark) Color(0xFF8E8E93) else Color(0xFF757575)
                                        )
                                    }
                                    innerTextField()
                                },
                                modifier = Modifier.weight(1f)
                            )
                            if (uiState.isSearching) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.textPrimary
                                )
                            } else if (uiState.searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = onClearQuery,
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Clear,
                                        contentDescription = "مسح",
                                        tint = if (isDark) Color(0xFF8E8E93) else Color(0xFF757575),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Side Filter Icon Button (clean and unbordered)
                    val isFilterActive = uiState.searchFilter.isFilterActive(uiState.defaultSearchMethod)
                    IconButton(
                        onClick = { showFilterSheet = true },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.FilterList,
                                contentDescription = "التصفية",
                                modifier = Modifier.size(26.dp),
                                tint = colors.textPrimary
                            )
                            if (isFilterActive) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .align(Alignment.TopEnd)
                                        .offset(x = 1.dp, y = (-1).dp)
                                        .background(
                                            color = colors.controlActiveBackground,
                                            shape = CircleShape
                                        )
                                )
                            }
                        }
                    }
                }

                // Active Filters Strip right under search bar
                AnimatedVisibility(visible = uiState.searchFilter.isFilterActive(uiState.defaultSearchMethod)) {
                    ActiveFiltersStrip(
                        filter = uiState.searchFilter,
                        defaultMethod = uiState.defaultSearchMethod,
                        workspacesById = workspacesById,
                        indexedFilesByUri = indexedFilesByUri,
                        onFilterChanged = onFilterChanged,
                        onResetAll = {
                            onFilterChanged(SearchFilter(method = uiState.defaultSearchMethod))
                        }
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Content View depending on State
                when {
                    !hasWorkspaces -> {
                        Box(modifier = Modifier.padding(horizontal = 14.dp)) {
                            EmptyFolderPrompt(onSelectFolderClick = onSelectFolderClick)
                        }
                    }

                    uiState.searchQuery.isBlank() -> {
                        if (uiState.isSearchHistoryEnabled && uiState.searchHistory.isNotEmpty()) {
                            RecentSearchHistorySection(
                                historyItems = uiState.searchHistory,
                                onSelectQuery = { q ->
                                    keyboardController?.hide()
                                    onSelectHistoryQuery(q)
                                },
                                onRemoveItem = onRemoveHistoryItem,
                                onClearAll = onClearSearchHistory,
                                modifier = Modifier.padding(horizontal = 14.dp)
                            )
                        } else {
                            Box(modifier = Modifier.padding(horizontal = 14.dp)) {
                                ReadyToSearchPrompt(
                                    folderName = if (uiState.folderName.isNotBlank()) uiState.folderName else "جميع المجلدات",
                                    filesCount = uiState.filesCount,
                                    segmentsCount = uiState.segmentsCount
                                )
                            }
                        }
                    }

                    uiState.searchResults.isEmpty() && !uiState.isSearching -> {
                        Box(modifier = Modifier.padding(horizontal = 14.dp)) {
                            NoResultsPrompt(query = uiState.searchQuery)
                        }
                    }

                    else -> {
                        if (uiState.isAiEnabled && uiState.aiReport.activeTab == SearchResultsTab.AI) {
                            AiReportTabContent(
                                query = uiState.searchQuery,
                                displayedResults = displayedFilteredResults,
                                aiState = uiState.aiReport,
                                bottomContentPadding = bottomContentPadding,
                                lockManager = lockManager,
                                onChangeStyle = { style ->
                                    onChangeAiReportStyle(style, displayedFilteredResults, tableFilterSignature)
                                },
                                onRegenerate = {
                                    onRegenerateAiReport(displayedFilteredResults, tableFilterSignature)
                                },
                                onStopGeneration = onStopAiGeneration,
                                onProceedDespiteLowRam = {
                                    onProceedDespiteLowRam(displayedFilteredResults, tableFilterSignature)
                                },
                                onPickModelClick = launchAiModelPicker,
                                onNavigateToCitation = { target ->
                                    pendingCitationTarget = target
                                    collapsedFileUris = collapsedFileUris - target.fileUri
                                    onSelectResultsTab(
                                        SearchResultsTab.TABLE,
                                        displayedFilteredResults,
                                        tableFilterSignature
                                    )
                                },
                                onShowMessage = { msg ->
                                    AppNotificationManager.show(msg)
                                },
                                onSelectInstructionPreset = { preset ->
                                    onSelectAiInstructionPreset(
                                        preset,
                                        displayedFilteredResults,
                                        tableFilterSignature
                                    )
                                },
                                onNavigateToAiSettings = {
                                    onUnloadAiModel()
                                    currentDestination = AppDestination.LOCAL_AI_SETTINGS
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            )
                        } else {
                        val fileCount = groupedResults.size
                        val fileWord = when {
                            fileCount == 1 -> "ملف واحد"
                            fileCount == 2 -> "ملفين"
                            fileCount in 3..10 -> "$fileCount ملفات"
                            else -> "$fileCount ملفاً"
                        }
                        val resultCount = uiState.searchResults.size

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp, horizontal = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "تم العثور على $resultCount نتيجة في $fileWord",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textSecondary,
                                fontWeight = FontWeight.Medium
                            )

                            if (resultCount > 0) {
                                val visibleFileUris = remember(groupedResults) {
                                    groupedResults.map { it.fileUri }
                                }
                                val anyExpanded = FileExpansionStateHelper.hasAnyExpanded(
                                    visibleFileUris = visibleFileUris,
                                    collapsedFileUris = collapsedFileUris
                                )
                                val collapseExpandDescription = if (anyExpanded) {
                                    "طي جميع الملفات"
                                } else {
                                    "توسيع جميع الملفات"
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    IconButton(
                                        onClick = {
                                            collapsedFileUris = FileExpansionStateHelper.toggleAll(
                                                visibleFileUris = visibleFileUris,
                                                collapsedFileUris = collapsedFileUris
                                            )
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (anyExpanded) Icons.Outlined.UnfoldLess else Icons.Outlined.UnfoldMore,
                                            contentDescription = collapseExpandDescription,
                                            tint = colors.textSecondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }

                                    Box {
                                        IconButton(
                                            onClick = {
                                                if (!licenseManager.canExportExcel()) {
                                                    AppNotificationManager.show("ميزة تصدير Excel غير مشمولة في الترخيص الحالي")
                                                } else {
                                                    showExportAllMenu = true
                                                }
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.FileDownload,
                                                contentDescription = "تصدير جميع النتائج كملف Excel",
                                                tint = colors.textSecondary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = showExportAllMenu,
                                            onDismissRequest = { showExportAllMenu = false },
                                            modifier = Modifier
                                                .background(colors.cardBackground)
                                                .border(0.5.dp, colors.divider, RoundedCornerShape(8.dp))
                                        ) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = "مشاركة كملف Excel (.xlsx)",
                                                        color = colors.textPrimary,
                                                        fontSize = 14.sp
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Share,
                                                        contentDescription = null,
                                                        tint = colors.textPrimary,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                },
                                                onClick = {
                                                    showExportAllMenu = false
                                                    val resultsSnapshot = uiState.searchResults
                                                    startExcelShare(itemCount = resultsSnapshot.size) {
                                                        ExcelExporter.exportAllResultsToCache(context, resultsSnapshot)
                                                    }
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = "حفظ كملف Excel (.xlsx)",
                                                        color = colors.textPrimary,
                                                        fontSize = 14.sp
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = Icons.Outlined.FileDownload,
                                                        contentDescription = null,
                                                        tint = colors.textPrimary,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                },
                                                onClick = {
                                                    showExportAllMenu = false
                                                    val resultsSnapshot = uiState.searchResults
                                                    startExcelSave(itemCount = resultsSnapshot.size) {
                                                        ExcelExporter.buildWorkbookForAllResults(resultsSnapshot)
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        ) {
                            val availableTableWidth = maxWidth
                            val tableColors = rememberExcelTableColors(isDark = isDark)
                            val copyRowHandler: (String) -> Unit = remember(clipboardManager) {
                                { text ->
                                    clipboardManager.setText(AnnotatedString(text))
                                    AppNotificationManager.show("تم النسخ إلى الحافظة")
                                }
                            }

                            val sheetRenderEntries = LinkedHashMap<String, Triple<ExcelSheetUiState, ExcelSheetResolvedRows, TableDimensions>>()
                            groupedResults.forEach { group ->
                                if (!group.isDocument && FileExpansionStateHelper.isExpanded(group.fileUri, collapsedFileUris)) {
                                    key(group.fileUri) {
                                        val visual = remember(group.fileName) { FileTypeHelper.getVisual(group.fileName) }
                                        val sheetTables = fileSheetTables[group.fileUri].orEmpty()
                                        sheetTables.forEach { sheetData ->
                                            key(sheetData.sheetResetKey) {
                                                val sheetState = remember(sheetData.sheetResetKey) {
                                                    excelSheetStates.getOrPut(sheetData.sheetResetKey) { ExcelSheetUiState() }
                                                }
                                                val resolved = remember(
                                                    sheetData,
                                                    sheetState.sortFilterState,
                                                    uiState.showAllRows,
                                                    sheetState.isExpandedAll
                                                ) {
                                                    resolveExcelSheetRows(
                                                        sheetData = sheetData,
                                                        sortFilterState = sheetState.sortFilterState,
                                                        showAllRows = uiState.showAllRows,
                                                        isExpandedAll = sheetState.isExpandedAll
                                                    )
                                                }
                                                val baseDims = rememberExcelSheetBaseDimensions(
                                                    sheetData = sheetData,
                                                    totalWidth = availableTableWidth,
                                                    stretchSingleColumn = uiState.stretchSingleColumn
                                                )

                                                sheetState.openFilterColIdx?.let { activeCol ->
                                                    val colTitle = sheetData.sheetHeaders.getOrNull(activeCol)?.takeIf { it.isNotBlank() }
                                                        ?: "عمود ${activeCol + 1}"
                                                    ColumnSortFilterDialog(
                                                        colIndex = activeCol,
                                                        colTitle = colTitle,
                                                        rawResults = sheetData.rawSortedResults,
                                                        sortFilterState = sheetState.sortFilterState,
                                                        accentColor = visual.color,
                                                        onApplyState = { nextState ->
                                                            sheetState.sortFilterState = nextState
                                                            sheetState.openFilterColIdx = null
                                                            onClearSelection()
                                                        },
                                                        onDismiss = { sheetState.openFilterColIdx = null }
                                                    )
                                                }

                                                sheetRenderEntries[sheetData.sheetResetKey] = Triple(sheetState, resolved, baseDims)
                                            }
                                        }
                                    }
                                }
                            }

                            LaunchedEffect(
                                pendingCitationTarget,
                                uiState.aiReport.activeTab,
                                groupedResults,
                                collapsedFileUris
                            ) {
                                val target = pendingCitationTarget ?: return@LaunchedEffect
                                if (uiState.aiReport.activeTab != SearchResultsTab.TABLE) return@LaunchedEffect

                                var needRecomposeAfterExpand = false
                                if (target.fileUri in collapsedFileUris) {
                                    collapsedFileUris = collapsedFileUris - target.fileUri
                                    needRecomposeAfterExpand = true
                                }

                                // Ensure sheet has expanded all rows if target row is beyond the 20-row collapsed limit
                                fileSheetTables[target.fileUri]?.forEach { sheetData ->
                                    if (target.sheetName == null || target.sheetName == sheetData.sheetName) {
                                        val entry = sheetRenderEntries[sheetData.sheetResetKey]
                                        if (entry != null && !uiState.showAllRows && !entry.first.isExpandedAll) {
                                            val resolved = entry.second
                                            val inDisplayed = resolved.displayedResults.any { res ->
                                                (target.resultId != 0L && res.id == target.resultId) ||
                                                    res.rowNumber == target.rowNumber ||
                                                    TableCellHelper.extractSheetAndRow(res.location).second.toIntOrNull() == target.rowNumber
                                            }
                                            val inSorted = resolved.sortedResults.any { res ->
                                                (target.resultId != 0L && res.id == target.resultId) ||
                                                    res.rowNumber == target.rowNumber ||
                                                    TableCellHelper.extractSheetAndRow(res.location).second.toIntOrNull() == target.rowNumber
                                            }
                                            if (!inDisplayed && inSorted) {
                                                entry.first.isExpandedAll = true
                                                needRecomposeAfterExpand = true
                                            }
                                        }
                                    }
                                }
                                if (needRecomposeAfterExpand) return@LaunchedEffect

                                var flatIdx = 0
                                var matchedIndex: Int? = null
                                outer@ for ((groupIdx, grp) in groupedResults.withIndex()) {
                                    if (grp.isDocument) {
                                        if (grp.fileUri == target.fileUri || grp.fileName == target.fileName) {
                                            matchedIndex = flatIdx
                                            break@outer
                                        }
                                        flatIdx++
                                    } else {
                                        val topIdx = flatIdx
                                        flatIdx++ // excel_top
                                        val expanded = FileExpansionStateHelper.isExpanded(grp.fileUri, collapsedFileUris)
                                        if (expanded) {
                                            val sheetTables = fileSheetTables[grp.fileUri].orEmpty()
                                            for (sheetData in sheetTables) {
                                                if (sheetTables.size > 1 || sheetData.sheetName != "ورقة 1") {
                                                    flatIdx++ // excel_strip
                                                }
                                                flatIdx++ // excel_col_hdr
                                                val entry = sheetRenderEntries[sheetData.sheetResetKey]
                                                if (entry != null) {
                                                    val (sheetState, resolved, _) = entry
                                                    if (resolved.displayedResults.isEmpty() && sheetState.sortFilterState.hasActiveConstraints()) {
                                                        flatIdx++ // excel_empty
                                                    }
                                                    val fileMatches = grp.fileUri == target.fileUri || grp.fileName == target.fileName
                                                    val sheetMatches = target.sheetName == null || target.sheetName == sheetData.sheetName
                                                    if (fileMatches && sheetMatches) {
                                                        val rowMatchIdx = resolved.displayedResults.indexOfFirst { res ->
                                                            (target.resultId != 0L && res.id == target.resultId) ||
                                                                res.rowNumber == target.rowNumber ||
                                                                TableCellHelper.extractSheetAndRow(res.location).second.toIntOrNull() == target.rowNumber
                                                        }
                                                        if (rowMatchIdx >= 0) {
                                                            matchedIndex = flatIdx + rowMatchIdx
                                                            break@outer
                                                        } else if (!target.exactRowMatch && resolved.displayedResults.isNotEmpty()) {
                                                            matchedIndex = flatIdx
                                                            break@outer
                                                        }
                                                    }
                                                    flatIdx += resolved.displayedResults.size
                                                }
                                                flatIdx++ // excel_footer
                                                flatIdx++ // excel_end
                                            }
                                        }
                                        if (grp.fileUri == target.fileUri || grp.fileName == target.fileName) {
                                            matchedIndex = topIdx
                                            break@outer
                                        }
                                    }
                                    if (groupIdx < groupedResults.lastIndex) {
                                        flatIdx++ // file_gap
                                    }
                                }

                                pendingCitationTarget = null
                                if (matchedIndex != null) {
                                    highlightedCitationTarget = target
                                    resultsListState.animateScrollToItem(matchedIndex.coerceAtLeast(0))
                                }
                            }

                            LazyColumn(
                                state = resultsListState,
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.Top,
                                contentPadding = PaddingValues(bottom = bottomContentPadding + 20.dp)
                            ) {
                                groupedResults.forEachIndexed { groupIndex, group ->
                                    val fileRecord = indexedFilesByUri[group.fileUri]
                                    val wsName = fileRecord?.let { workspacesById[it.workspaceId]?.name }
                                    val isCardExpanded = FileExpansionStateHelper.isExpanded(group.fileUri, collapsedFileUris)
                                    val onToggleCardExpanded: () -> Unit = {
                                        collapsedFileUris = FileExpansionStateHelper.toggleFile(group.fileUri, collapsedFileUris)
                                    }

                                    if (group.isDocument) {
                                        item(
                                            key = "doc_${group.fileUri}",
                                            contentType = "doc_card"
                                        ) {
                                            WordPdfGroupedCard(
                                                group = group,
                                                onOpenFile = { onOpenFile(group.fileUri) },
                                                isDark = isDark,
                                                showAllRows = uiState.showAllRows,
                                                selectionState = uiState.selectionState,
                                                onToggleRowSelection = onToggleRowSelection,
                                                onExportFileResults = exportFileResults,
                                                fileRecord = fileRecord,
                                                workspaceName = wsName,
                                                searchFilter = uiState.searchFilter,
                                                isExpanded = isCardExpanded,
                                                onToggleExpanded = onToggleCardExpanded,
                                                isHighlightedFromCitation = highlightedCitationTarget?.let {
                                                    it.fileUri == group.fileUri || it.fileName == group.fileName
                                                } == true,
                                                onCopySnippet = { text ->
                                                    clipboardManager.setText(AnnotatedString(text))
                                                    AppNotificationManager.show("تم نسخ الفقرة إلى الحافظة")
                                                }
                                            )
                                        }
                                    } else {
                                        item(
                                            key = "excel_top_${group.fileUri}",
                                            contentType = "excel_top"
                                        ) {
                                            val visual = remember(group.fileName) { FileTypeHelper.getVisual(group.fileName) }
                                            ExcelFileTopBar(
                                                fileName = group.fileName,
                                                matchesCount = group.results.size,
                                                visual = visual,
                                                isDark = isDark,
                                                isExpanded = isCardExpanded,
                                                colors = tableColors,
                                                onToggleExpanded = onToggleCardExpanded,
                                                onOpenFile = { onOpenFile(group.fileUri) },
                                                onExportToExcel = { activeExportChoiceGroup = group },
                                                onShowDetails = { activeFileDetailsGroup = group }
                                            )
                                        }

                                        if (isCardExpanded) {
                                            val sheetTables = fileSheetTables[group.fileUri].orEmpty()
                                            sheetTables.forEach { sheetData ->
                                                val sheetKey = sheetData.sheetResetKey
                                                val entry = sheetRenderEntries[sheetKey]
                                                if (entry != null) {
                                                    val (sheetState, resolved, baseDims) = entry

                                                    if (sheetTables.size > 1 || sheetData.sheetName != "ورقة 1") {
                                                        item(
                                                            key = "excel_strip_$sheetKey",
                                                            contentType = "excel_strip"
                                                        ) {
                                                            val visual = remember(group.fileName) { FileTypeHelper.getVisual(group.fileName) }
                                                            ExcelSheetStrip(
                                                                sheetName = sheetData.sheetName,
                                                                visual = visual,
                                                                colors = tableColors
                                                            )
                                                        }
                                                    }

                                                    stickyHeader(
                                                        key = "excel_col_hdr_$sheetKey",
                                                        contentType = "excel_col_hdr"
                                                    ) {
                                                        val visual = remember(group.fileName) { FileTypeHelper.getVisual(group.fileName) }
                                                        val dims = remember(baseDims, sheetState.customColumnWidths) {
                                                            TableLayoutCalculator.applyCustomColumnWidths(baseDims, sheetState.customColumnWidths)
                                                        }
                                                        ExcelTableColumnHeaderRow(
                                                            group = group,
                                                            sheetData = sheetData,
                                                            displayedResults = resolved.displayedResults,
                                                            sortedResults = resolved.sortedResults,
                                                            dims = dims,
                                                            visual = visual,
                                                            colors = tableColors,
                                                            sheetState = sheetState,
                                                            verticalCopyFormat = uiState.verticalCopyFormat,
                                                            onCopyRow = copyRowHandler,
                                                            onSelectFileRows = onAddRowsToSelection
                                                        )
                                                    }

                                                    if (resolved.displayedResults.isEmpty() && sheetState.sortFilterState.hasActiveConstraints()) {
                                                        item(
                                                            key = "excel_empty_$sheetKey",
                                                            contentType = "excel_empty"
                                                        ) {
                                                            val visual = remember(group.fileName) { FileTypeHelper.getVisual(group.fileName) }
                                                            ExcelTableEmptyFilterBanner(
                                                                visual = visual,
                                                                colors = tableColors,
                                                                onResetFilter = {
                                                                    sheetState.sortFilterState = TableSortFilterState()
                                                                    onClearSelection()
                                                                }
                                                            )
                                                        }
                                                    }

                                                    items(
                                                        count = resolved.displayedResults.size,
                                                        key = { idx -> "excel_row_${sheetKey}_$idx" },
                                                        contentType = { "excel_row" }
                                                    ) { idx ->
                                                        val result = resolved.displayedResults[idx]
                                                        val dims = remember(baseDims, sheetState.customColumnWidths) {
                                                            TableLayoutCalculator.applyCustomColumnWidths(baseDims, sheetState.customColumnWidths)
                                                        }
                                                        val isRowHighlighted = highlightedCitationTarget?.let { target ->
                                                            (target.fileUri == group.fileUri || target.fileName == group.fileName) &&
                                                                (target.sheetName == null || target.sheetName == sheetData.sheetName) &&
                                                                ((target.resultId != 0L && result.id == target.resultId) ||
                                                                    result.rowNumber == target.rowNumber ||
                                                                    TableCellHelper.extractSheetAndRow(result.location).second.toIntOrNull() == target.rowNumber)
                                                        } == true
                                                        ExcelTableDataRow(
                                                            group = group,
                                                            sheetName = sheetData.sheetName,
                                                            sheetHeaders = sheetData.sheetHeaders,
                                                            maxCols = sheetData.maxCols,
                                                            rowIndex = idx,
                                                            result = result,
                                                            dims = dims,
                                                            colors = tableColors,
                                                            isDark = isDark,
                                                            hScroll = sheetState.hScroll,
                                                            verticalCopyFormat = uiState.verticalCopyFormat,
                                                            expandFullCellText = uiState.expandFullCellText,
                                                            selectionState = uiState.selectionState,
                                                            searchFilter = uiState.searchFilter,
                                                            isMenuExpanded = sheetState.menuExpandedRowIndex == idx,
                                                            onOpenRowMenu = { sheetState.menuExpandedRowIndex = idx },
                                                            onDismissRowMenu = { sheetState.menuExpandedRowIndex = null },
                                                            onCopyRow = copyRowHandler,
                                                            onViewRecord = { activeRecordDetail = it },
                                                            onToggleRowSelection = onToggleRowSelection,
                                                            onToggleCellSelection = onToggleCellSelection,
                                                            onCellDetailClick = { activeExcelCellDetail = it },
                                                            isHighlightedFromCitation = isRowHighlighted
                                                        )
                                                    }

                                                    item(
                                                        key = "excel_footer_$sheetKey",
                                                        contentType = "excel_footer"
                                                    ) {
                                                        ExcelTableSheetFooter(
                                                            showExpandMore = !uiState.showAllRows && resolved.remainingRowsCount > 0,
                                                            remainingRowsCount = resolved.remainingRowsCount,
                                                            colors = tableColors,
                                                            onExpandMore = { sheetState.isExpandedAll = true }
                                                        )
                                                    }

                                                    stickyHeader(
                                                        key = "excel_end_$sheetKey",
                                                        contentType = "excel_end_sentinel"
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .height(1.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    if (groupIndex < groupedResults.lastIndex) {
                                        item(
                                            key = "file_gap_${group.fileUri}",
                                            contentType = "file_gap"
                                        ) {
                                            val gapHeight = if (!group.isDocument && isCardExpanded) 15.dp else 16.dp
                                            Spacer(modifier = Modifier.height(gapHeight))
                                        }
                                    }
                                }
                            }
                        }
                        }
                    }
                }
            }
        }
    }
}
}

@Composable
private fun WorkspaceSwitcherItem(
    title: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            fontSize = 16.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            color = colors.textPrimary
        )

        if (isSelected) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(colors.controlActiveBackground),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = colors.controlActiveContent,
                    modifier = Modifier.size(12.dp)
                )
            }
        }
    }
}

private data class ActiveFilterChipItem(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val iconTint: Color? = null,
    val onRemove: () -> Unit
)

@Composable
private fun ActiveFiltersStrip(
    filter: SearchFilter,
    defaultMethod: SearchMethod,
    workspacesById: Map<String, com.example.fastfilesearch.model.Workspace>,
    indexedFilesByUri: Map<String, com.example.fastfilesearch.model.IndexedFileRecord>,
    onFilterChanged: (SearchFilter) -> Unit,
    onResetAll: () -> Unit
) {
    val colors = LocalAppColors.current

    val chips = remember(filter, defaultMethod, workspacesById, indexedFilesByUri) {
        buildList {
            if (filter.method != defaultMethod) {
                add(
                    ActiveFilterChipItem(
                        id = "method",
                        label = filter.method.displayName,
                        icon = Icons.Outlined.Search,
                        onRemove = { onFilterChanged(filter.copy(method = defaultMethod)) }
                    )
                )
            }
            if (!filter.ignoreDiacritics) {
                add(
                    ActiveFilterChipItem(
                        id = "diacritics",
                        label = "مطابقة التشكيل",
                        icon = Icons.Outlined.Spellcheck,
                        onRemove = { onFilterChanged(filter.copy(ignoreDiacritics = true)) }
                    )
                )
            }

            if (filter.selectedExtensions.isNotEmpty()) {
                val handledExts = mutableSetOf<String>()
                SupportedFileTypeGroups.ALL_GROUPS.forEach { grp ->
                    if (grp.extensions.all { filter.selectedExtensions.contains(it) }) {
                        handledExts.addAll(grp.extensions)
                        val groupVisual = FileTypeHelper.getVisualForGroup(grp)
                        add(
                            ActiveFilterChipItem(
                                id = "ext_grp_${grp.id}",
                                label = grp.displayName,
                                icon = groupVisual.icon,
                                iconTint = groupVisual.color,
                                onRemove = {
                                    onFilterChanged(
                                        filter.copy(selectedExtensions = filter.selectedExtensions - grp.extensions)
                                    )
                                }
                            )
                        )
                    }
                }
                val leftover = filter.selectedExtensions - handledExts
                leftover.sorted().forEach { ext ->
                    val extVisual = FileTypeHelper.getVisual("file.$ext")
                    add(
                        ActiveFilterChipItem(
                            id = "ext_$ext",
                            label = ".$ext",
                            icon = extVisual.icon,
                            iconTint = extVisual.color,
                            onRemove = {
                                onFilterChanged(
                                    filter.copy(selectedExtensions = filter.selectedExtensions - ext)
                                )
                            }
                        )
                    )
                }
            }

            if (filter.selectedWorkspaceIds.isNotEmpty()) {
                filter.selectedWorkspaceIds.forEach { wsId ->
                    val wsName = workspacesById[wsId]?.name ?: "مجلد"
                    add(
                        ActiveFilterChipItem(
                            id = "ws_$wsId",
                            label = wsName,
                            icon = Icons.Outlined.FolderOpen,
                            onRemove = {
                                onFilterChanged(
                                    filter.copy(selectedWorkspaceIds = filter.selectedWorkspaceIds - wsId)
                                )
                            }
                        )
                    )
                }
            }

            if (filter.selectedFileUris.isNotEmpty()) {
                if (filter.selectedFileUris.size == 1) {
                    val onlyUri = filter.selectedFileUris.first()
                    val name = indexedFilesByUri[onlyUri]?.fileName
                    val fileVisual = name?.let { FileTypeHelper.getVisual(it) }
                    add(
                        ActiveFilterChipItem(
                            id = "files",
                            label = name ?: "ملف محدد",
                            icon = fileVisual?.icon ?: Icons.Outlined.Description,
                            iconTint = fileVisual?.color,
                            onRemove = { onFilterChanged(filter.copy(selectedFileUris = emptySet())) }
                        )
                    )
                } else {
                    add(
                        ActiveFilterChipItem(
                            id = "files",
                            label = "${filter.selectedFileUris.size} ملفات محددة",
                            icon = Icons.Outlined.Description,
                            onRemove = { onFilterChanged(filter.copy(selectedFileUris = emptySet())) }
                        )
                    )
                }
            }
        }
    }

    if (chips.isEmpty()) return

    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        contentPadding = PaddingValues(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items(chips, key = { it.id }) { chip ->
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.subCardBackground)
                    .border(AppDesignTokens.DividerThickness, colors.divider, RoundedCornerShape(8.dp))
                    .clickable { chip.onRemove() }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = chip.icon,
                    contentDescription = null,
                    tint = chip.iconTint ?: colors.textSecondary,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = chip.label,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "إزالة",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        if (chips.size >= 2) {
            item(key = "reset_all") {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onResetAll() }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "إعادة ضبط",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentSearchHistorySection(
    historyItems: List<String>,
    onSelectQuery: (String) -> Unit,
    onRemoveItem: (String) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "عمليات البحث الأخيرة",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textSecondary
            )

            Text(
                text = "مسح الكل",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textSecondary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onClearAll() }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        AppSectionCard {
            historyItems.forEach { queryText ->
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectQuery(queryText) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.History,
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = queryText,
                                fontSize = 14.sp,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        IconButton(
                            onClick = { onRemoveItem(queryText) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "حذف",
                                tint = colors.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
