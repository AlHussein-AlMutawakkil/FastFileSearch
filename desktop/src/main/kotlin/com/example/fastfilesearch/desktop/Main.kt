package com.example.fastfilesearch.desktop

import androidx.compose.animation.core.animateDpAsState
import com.example.fastfilesearch.desktop.edition.DesktopEditionConfig
import com.example.fastfilesearch.desktop.edition.DesktopEditionLogo
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.outlined.BrightnessMedium
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.example.fastfilesearch.desktop.ai.DesktopAiBackendType
import com.example.fastfilesearch.desktop.ai.DesktopAiModelManager
import com.example.fastfilesearch.desktop.ai.DesktopAiReportCoordinator
import com.example.fastfilesearch.desktop.ai.DesktopHybridLocalAiEngine
import com.example.fastfilesearch.desktop.ai.DesktopLiteRtLmEngine
import com.example.fastfilesearch.desktop.ai.DesktopLlamaCppEngine
import com.example.fastfilesearch.desktop.ai.WindowsDesktopAiMemoryChecker
import com.example.fastfilesearch.desktop.database.DesktopDatabaseImportInspectResult
import com.example.fastfilesearch.desktop.database.DesktopDatabaseImportPreview
import com.example.fastfilesearch.desktop.database.DesktopDatabaseInitProgress
import com.example.fastfilesearch.desktop.database.DesktopDatabasePackageException
import com.example.fastfilesearch.desktop.database.DesktopDatabasePackageMode
import com.example.fastfilesearch.desktop.engine.DesktopFolderWatcher
import com.example.fastfilesearch.desktop.engine.DesktopSearchEngine
import com.example.fastfilesearch.desktop.licensing.DesktopAppLockManager
import com.example.fastfilesearch.desktop.licensing.DesktopAppLockMode
import com.example.fastfilesearch.desktop.licensing.DesktopLicenseManager
import com.example.fastfilesearch.desktop.licensing.LicenseStatus
import com.example.fastfilesearch.desktop.model.DesktopSearchResponse
import com.example.fastfilesearch.desktop.model.IndexProgress
import com.example.fastfilesearch.desktop.model.SearchFilter
import com.example.fastfilesearch.desktop.model.SearchMethod
import com.example.fastfilesearch.desktop.model.SearchResult
import com.example.fastfilesearch.desktop.model.Workspace
import com.example.fastfilesearch.desktop.ui.DesktopAboutScreen
import com.example.fastfilesearch.desktop.ui.DesktopActivationScreen
import com.example.fastfilesearch.desktop.ui.DesktopAiFileDialogs
import com.example.fastfilesearch.desktop.ui.DesktopAiSettingsScreen
import com.example.fastfilesearch.desktop.ui.DesktopDatabaseScreen
import com.example.fastfilesearch.desktop.ui.DesktopDesignTokens
import com.example.fastfilesearch.desktop.ui.DesktopHelpScreen
import com.example.fastfilesearch.desktop.ui.DesktopLicenseScreen
import com.example.fastfilesearch.desktop.ui.DesktopLockScreen
import com.example.fastfilesearch.desktop.ui.DesktopSearchScreen
import com.example.fastfilesearch.desktop.ui.DesktopSectionCard
import com.example.fastfilesearch.desktop.ui.DesktopSettingsScreen
import com.example.fastfilesearch.desktop.ui.DesktopSystemActions
import com.example.fastfilesearch.desktop.ui.DesktopWorkspaceDropHelper
import com.example.fastfilesearch.desktop.ui.DesktopWorkspacesScreen
import com.example.fastfilesearch.desktop.ui.FluentTooltip
import com.example.fastfilesearch.desktop.ui.LocalDesktopColors
import com.example.fastfilesearch.desktop.ui.ProvideDesktopTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Dimension
import java.awt.Frame
import java.awt.Window
import java.io.File
import java.util.Arrays
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import javax.swing.UIManager

private enum class DesktopTab(val title: String, val icon: ImageVector) {
    SEARCH("البحث", Icons.Outlined.Search),
    WORKSPACES("المجلدات", Icons.Outlined.FolderOpen),
    AI("الذكاء الاصطناعي", Icons.Default.AutoAwesome),
    SETTINGS("الإعدادات", Icons.Outlined.Settings),
    DATABASE("قاعدة البيانات", Icons.Outlined.Storage),
    HELP("المساعدة", Icons.AutoMirrored.Outlined.HelpOutline),
    LICENSING("الترخيص", Icons.Outlined.VerifiedUser),
    ABOUT("حول التطبيق", Icons.Outlined.Info)
}

fun main() {
    try {
        UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName())
    } catch (_: Throwable) {
    }

    val activeEdition = DesktopEditionConfig.current
    val windowIconPainter = try {
        Thread.currentThread().contextClassLoader.getResourceAsStream(activeEdition.windowIconResource)?.use { stream ->
            ImageIO.read(stream)?.toComposeImageBitmap()?.let { BitmapPainter(it) }
        }
    } catch (_: Throwable) {
        null
    }

    application {
        val windowState = rememberWindowState(width = 1220.dp, height = 800.dp)
        Window(
            onCloseRequest = ::exitApplication,
            title = activeEdition.appName,
            icon = windowIconPainter,
            state = windowState
        ) {
            window.minimumSize = Dimension(640, 560)
            SafeSearchDesktopApp(ownerWindow = window)
        }
    }
}

@Composable
private fun SafeSearchDesktopApp(ownerWindow: Window? = null) {
    val licenseManager = remember { DesktopLicenseManager() }
    val appLockManager = remember { DesktopAppLockManager() }
    var initAttempt by remember { mutableIntStateOf(0) }
    var isInitializing by remember(initAttempt) { mutableStateOf(true) }
    var initProgress by remember(initAttempt) {
        mutableStateOf(DesktopDatabaseInitProgress("جاري تجهيز قاعدة البيانات...", fraction = null))
    }
    var searchEngineResult by remember(initAttempt) { mutableStateOf<Result<DesktopSearchEngine>?>(null) }

    LaunchedEffect(initAttempt) {
        isInitializing = true
        searchEngineResult = null
        val result = withContext(Dispatchers.IO) {
            runCatching {
                DesktopSearchEngine(onProgress = { prog -> initProgress = prog })
            }
        }
        searchEngineResult = result
        isInitializing = false
    }

    val windowsDarkHint = remember { detectWindowsDarkTheme() }
    val fallbackDark = windowsDarkHint ?: isSystemInDarkTheme()

    if (isInitializing || searchEngineResult == null) {
        ProvideDesktopTheme(isDark = fallbackDark) {
            val colors = LocalDesktopColors.current
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.screenBackground)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    DesktopSectionCard(modifier = Modifier.width(460.dp)) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp),
                                    strokeWidth = 3.dp,
                                    color = colors.controlActiveBackground
                                )
                                Text(
                                    text = "تأمين وتجهيز قاعدة البيانات",
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                val pct = initProgress.fraction?.let { (it.coerceIn(0f, 1f) * 100).toInt() }
                                if (pct != null) {
                                    Text(
                                        text = "$pct%",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textPrimary
                                    )
                                }
                            }
                            Text(
                                text = initProgress.message,
                                fontSize = 13.5.sp,
                                color = colors.textPrimary
                            )
                            if (initProgress.detail.isNotBlank()) {
                                Text(
                                    text = initProgress.detail,
                                    fontSize = 12.sp,
                                    color = colors.textSecondary
                                )
                            }
                            val frac = initProgress.fraction
                            if (frac != null) {
                                LinearProgressIndicator(
                                    progress = { frac.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = colors.controlActiveBackground,
                                    trackColor = colors.divider
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = colors.controlActiveBackground,
                                    trackColor = colors.divider
                                )
                            }
                        }
                    }
                }
            }
        }
        return
    }

    val searchEngine = searchEngineResult!!.getOrNull()
    if (searchEngine == null) {
        val errorMessage = searchEngineResult!!.exceptionOrNull()?.message
            ?: "تعذّر تهيئة قاعدة بيانات الفهرس المشفّرة."
        ProvideDesktopTheme(isDark = fallbackDark) {
            val colors = LocalDesktopColors.current
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.screenBackground)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    DesktopSectionCard(modifier = Modifier.width(520.dp)) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "تعذّر فتح قاعدة البيانات المشفّرة",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary
                            )
                            Text(
                                text = errorMessage,
                                fontSize = 13.5.sp,
                                color = colors.textSecondary
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(onClick = { initAttempt++ }) {
                                    Text("إعادة المحاولة")
                                }
                                OutlinedButton(onClick = { ownerWindow?.dispose() }) {
                                    Text("إغلاق")
                                }
                            }
                        }
                    }
                }
            }
        }
        return
    }

    DisposableEffect(searchEngine) {
        onDispose { searchEngine.close() }
    }

    var licenseVersion by remember { mutableIntStateOf(0) }
    val licenseStatus = remember(licenseVersion) { licenseManager.getLicenseStatus() }
    val isLocked by appLockManager.isLocked.collectAsState()
    val lockMode by appLockManager.lockModeFlow.collectAsState()
    val autoLockTimeout by appLockManager.autoLockTimeoutFlow.collectAsState()

    var themeMode by remember { mutableStateOf(searchEngine.getThemeMode()) }
    var defaultSearchMethod by remember { mutableStateOf(searchEngine.getDefaultSearchMethod()) }
    var showAllRows by remember { mutableStateOf(searchEngine.isShowAllRows()) }
    var stretchSingleColumn by remember { mutableStateOf(searchEngine.isStretchSingleColumn()) }
    var verticalCopyFormat by remember { mutableStateOf(searchEngine.isVerticalCopyFormat()) }
    var expandFullCellText by remember { mutableStateOf(searchEngine.isExpandFullCellText()) }
    var backgroundSyncEnabled by remember { mutableStateOf(searchEngine.isBackgroundSyncEnabled()) }
    var searchHistoryEnabled by remember { mutableStateOf(searchEngine.isSearchHistoryEnabled()) }
    var searchHistory by remember {
        mutableStateOf(if (searchHistoryEnabled) searchEngine.getSearchHistory() else emptyList())
    }

    // Idle auto-lock check
    LaunchedEffect(licenseStatus, lockMode, autoLockTimeout, isLocked) {
        if (licenseStatus == LicenseStatus.ACTIVE && lockMode != DesktopAppLockMode.DISABLED && !isLocked) {
            while (isActive) {
                delay(5000L)
                appLockManager.checkIdleTimeout()
            }
        }
    }

    val systemDark = windowsDarkHint ?: isSystemInDarkTheme()
    val isDark = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> systemDark
    }

    ProvideDesktopTheme(isDark = isDark) {
        when {
            licenseStatus != LicenseStatus.ACTIVE -> {
                DesktopActivationScreen(
                    licenseManager = licenseManager,
                    onActivated = { licenseVersion++ }
                )
            }
            isLocked -> {
                DesktopLockScreen(
                    lockManager = appLockManager,
                    onUnlocked = { appLockManager.recordUserActivity() }
                )
            }
            else -> {
                DesktopMainShell(
                    ownerWindow = ownerWindow,
                    licenseManager = licenseManager,
                    appLockManager = appLockManager,
                searchEngine = searchEngine,
                themeMode = themeMode,
                defaultSearchMethod = defaultSearchMethod,
                showAllRows = showAllRows,
                stretchSingleColumn = stretchSingleColumn,
                verticalCopyFormat = verticalCopyFormat,
                expandFullCellText = expandFullCellText,
                backgroundSyncEnabled = backgroundSyncEnabled,
                searchHistoryEnabled = searchHistoryEnabled,
                searchHistory = searchHistory,
                onThemeChanged = { newTheme ->
                    themeMode = newTheme
                    searchEngine.setThemeMode(newTheme)
                },
                onDefaultMethodChanged = { newMethod ->
                    defaultSearchMethod = newMethod
                    searchEngine.setDefaultSearchMethod(newMethod)
                },
                onShowAllRowsChanged = { enabled ->
                    showAllRows = enabled
                    searchEngine.setShowAllRows(enabled)
                },
                onStretchSingleColumnChanged = { enabled ->
                    stretchSingleColumn = enabled
                    searchEngine.setStretchSingleColumn(enabled)
                },
                onVerticalCopyFormatChanged = { enabled ->
                    verticalCopyFormat = enabled
                    searchEngine.setVerticalCopyFormat(enabled)
                },
                onExpandFullCellTextChanged = { enabled ->
                    expandFullCellText = enabled
                    searchEngine.setExpandFullCellText(enabled)
                },
                onBackgroundSyncChanged = { enabled ->
                    backgroundSyncEnabled = enabled
                    searchEngine.setBackgroundSyncEnabled(enabled)
                },
                onSearchHistoryEnabledChanged = { enabled ->
                    searchHistoryEnabled = enabled
                    searchEngine.setSearchHistoryEnabled(enabled)
                    searchHistory = if (enabled) searchEngine.getSearchHistory() else emptyList()
                },
                onRecordHistory = { q, minLen ->
                    if (searchHistoryEnabled) {
                        searchHistory = searchEngine.addSearchHistory(q, minLength = minLen)
                    }
                },
                onRemoveHistoryItem = { q ->
                    searchHistory = searchEngine.removeSearchHistoryItem(q)
                },
                onClearSearchHistory = {
                    searchEngine.clearSearchHistory()
                    searchHistory = emptyList()
                },
                onLicenseUpdated = { licenseVersion++ }
            )
            }
        }
    }
}

@Composable
private fun DesktopMainShell(
    ownerWindow: Window?,
    licenseManager: DesktopLicenseManager,
    appLockManager: DesktopAppLockManager,
    searchEngine: DesktopSearchEngine,
    themeMode: String,
    defaultSearchMethod: SearchMethod,
    showAllRows: Boolean,
    stretchSingleColumn: Boolean,
    verticalCopyFormat: Boolean,
    expandFullCellText: Boolean,
    backgroundSyncEnabled: Boolean,
    searchHistoryEnabled: Boolean,
    searchHistory: List<String>,
    onThemeChanged: (String) -> Unit,
    onDefaultMethodChanged: (SearchMethod) -> Unit,
    onShowAllRowsChanged: (Boolean) -> Unit,
    onStretchSingleColumnChanged: (Boolean) -> Unit,
    onVerticalCopyFormatChanged: (Boolean) -> Unit,
    onExpandFullCellTextChanged: (Boolean) -> Unit,
    onBackgroundSyncChanged: (Boolean) -> Unit,
    onSearchHistoryEnabledChanged: (Boolean) -> Unit,
    onRecordHistory: (String, Int) -> Unit,
    onRemoveHistoryItem: (String) -> Unit,
    onClearSearchHistory: () -> Unit,
    onLicenseUpdated: () -> Unit
) {
    val colors = LocalDesktopColors.current
    val scope = rememberCoroutineScope()
    val lockMode by appLockManager.lockModeFlow.collectAsState()

    val aiModelManager = remember { DesktopAiModelManager() }
    val aiMemoryChecker = remember { WindowsDesktopAiMemoryChecker() }
    val aiEngine = remember {
        DesktopHybridLocalAiEngine(
            liteRtEngine = DesktopLiteRtLmEngine(
                cacheDirProvider = { aiModelManager.getLiteRtCacheDir() }
            ),
            llamaEngine = DesktopLlamaCppEngine(
                memoryChecker = aiMemoryChecker
            )
        )
    }
    val aiCoordinator = remember(scope) {
        DesktopAiReportCoordinator(
            scope = scope,
            engine = aiEngine,
            memoryChecker = aiMemoryChecker,
            initialModel = aiModelManager.getImportedModel(),
            initialInstructionPresets = aiModelManager.getInstructionPresets(),
            initialActivePresetId = aiModelManager.getActiveInstructionPresetId()
        )
    }
    DisposableEffect(aiCoordinator) {
        onDispose { aiCoordinator.release() }
    }
    var isAiEnabled by remember { mutableStateOf(aiModelManager.isAiEnabled()) }
    val aiState by aiCoordinator.state.collectAsState()
    var aiImportErrorMessage by remember { mutableStateOf<String?>(null) }

    var currentTab by remember { mutableStateOf(DesktopTab.SEARCH) }
    var workspaces by remember { mutableStateOf(searchEngine.getAllWorkspaces()) }
    var deletedWorkspaceIds by remember { mutableStateOf(searchEngine.getDeletedWorkspaceIds()) }
    var activeWorkspaceId by remember { mutableStateOf(searchEngine.getActiveWorkspaceId()) }
    var stats by remember { mutableStateOf(searchEngine.getIndexStats()) }
    var totalStats by remember { mutableStateOf(searchEngine.getTotalIndexStats()) }
    var dataUsageBreakdown by remember { mutableStateOf(searchEngine.getAppDataUsageBreakdown()) }
    var indexedFiles by remember { mutableStateOf(searchEngine.getAllIndexedFiles()) }
    var indexProgress by remember { mutableStateOf(IndexProgress()) }
    var indexingJob by remember { mutableStateOf<Job?>(null) }
    var workspaceBanner by remember { mutableStateOf<String?>(null) }
    var isPickingFolder by remember { mutableStateOf(false) }

    var isDbTransferBusy by remember { mutableStateOf(false) }
    var dbTransferProgress by remember { mutableStateOf<Float?>(null) }
    var dbTransferStatus by remember { mutableStateOf<String?>(null) }
    var dbTransferBanner by remember { mutableStateOf<String?>(null) }
    var dbTransferIsError by remember { mutableStateOf(false) }
    var pendingImportFile by remember { mutableStateOf<File?>(null) }
    var pendingImportRequiresPassword by remember { mutableStateOf(false) }
    var pendingImportPasswordError by remember { mutableStateOf<String?>(null) }
    var pendingImportPreview by remember { mutableStateOf<DesktopDatabaseImportPreview?>(null) }

    var indexedTypeCounts by remember { mutableStateOf(searchEngine.getIndexedTypeCounts(activeWorkspaceId)) }
    var searchQuery by remember { mutableStateOf("") }
    var searchFilter by remember { mutableStateOf(SearchFilter(method = defaultSearchMethod)) }
    var searchResponse by remember { mutableStateOf(DesktopSearchResponse()) }
    var unfilteredSearchTypeCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var searchResults by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }

    fun refreshMetadata() {
        val currentWs = searchEngine.getActiveWorkspaceId()
        workspaces = searchEngine.getAllWorkspaces()
        deletedWorkspaceIds = searchEngine.getDeletedWorkspaceIds()
        activeWorkspaceId = currentWs
        stats = searchEngine.getIndexStats()
        totalStats = searchEngine.getTotalIndexStats()
        dataUsageBreakdown = searchEngine.getAppDataUsageBreakdown()
        indexedFiles = searchEngine.getAllIndexedFiles()
        indexedTypeCounts = searchEngine.getIndexedTypeCounts(currentWs)
    }

    fun startIndexing(
        targetWorkspaces: List<Workspace> = searchEngine.getAllWorkspaces(),
        silentIfUnchanged: Boolean = false,
        checkRestoredSources: Boolean = true
    ) {
        if (indexProgress.isIndexing || targetWorkspaces.isEmpty()) return
        indexingJob = scope.launch {
            val updatedDeleted = withContext(Dispatchers.IO) {
                searchEngine.detectAndMarkDeletedWorkspaces(includeRestored = checkRestoredSources)
            }
            deletedWorkspaceIds = updatedDeleted
            val eligibleTargets = targetWorkspaces.filterNot { it.id in updatedDeleted }
            if (eligibleTargets.isEmpty()) return@launch
            val summary = searchEngine.syncWorkspaces(
                workspaces = eligibleTargets,
                checkRestoredSources = checkRestoredSources
            ) { prog ->
                indexProgress = prog
            }
            refreshMetadata()
            if (summary.cancelled) {
                workspaceBanner = "تم إيقاف الفهرسة بناءً على طلبك."
            } else if (!silentIfUnchanged || summary.indexedCount > 0 || summary.deletedCount > 0) {
                workspaceBanner = "اكتملت الفهرسة: ${summary.indexedCount} محدث • ${summary.skippedCount} دون تغيير • ${summary.deletedCount} محذوف."
            }
            if (searchQuery.isNotBlank()) {
                isSearching = true
                try {
                    val res = withContext(Dispatchers.IO) {
                        searchEngine.searchGrouped(
                            searchQuery,
                            searchFilter,
                            perFileInitialRows = if (showAllRows) 500 else 35
                        )
                    }
                    searchResponse = res
                    searchResults = res.groups.flatMap { it.results }
                    if (searchFilter.selectedExtensions.isEmpty() || unfilteredSearchTypeCounts.isEmpty()) {
                        unfilteredSearchTypeCounts = res.typeCounts
                    }
                    isSearching = false
                } catch (c: kotlinx.coroutines.CancellationException) {
                    searchEngine.cancelActiveSearch()
                    throw c
                } catch (_: Throwable) {
                    isSearching = false
                }
            }
        }
    }

    // Folder Watcher for Desktop Auto-Sync
    val folderWatcher = remember {
        DesktopFolderWatcher(debounceMs = 2500L) {
            withContext(Dispatchers.Main) {
                val updatedDeleted = withContext(Dispatchers.IO) {
                    searchEngine.detectAndMarkDeletedWorkspaces(includeRestored = false)
                }
                deletedWorkspaceIds = updatedDeleted
                if (!indexProgress.isIndexing) {
                    val activeTargets = searchEngine.getAllWorkspaces().filterNot { it.id in updatedDeleted }
                    if (activeTargets.isNotEmpty()) {
                        startIndexing(
                            targetWorkspaces = activeTargets,
                            silentIfUnchanged = true,
                            checkRestoredSources = false
                        )
                    }
                }
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { folderWatcher.close() }
    }
    val canUseBackgroundSync = licenseManager.canUseBackgroundSync()
    LaunchedEffect(workspaces, deletedWorkspaceIds, backgroundSyncEnabled, canUseBackgroundSync) {
        val watchableWorkspaces = workspaces.filterNot { it.id in deletedWorkspaceIds }
        val activeSync = backgroundSyncEnabled && canUseBackgroundSync && watchableWorkspaces.isNotEmpty()
        folderWatcher.updateWatchedWorkspaces(watchableWorkspaces, activeSync)
    }

    // Startup deleted-folder reconciliation and differential sync
    LaunchedEffect(Unit) {
        val updatedDeleted = withContext(Dispatchers.IO) {
            searchEngine.detectAndMarkDeletedWorkspaces(includeRestored = true)
        }
        deletedWorkspaceIds = updatedDeleted
        val activeTargets = workspaces.filterNot { it.id in updatedDeleted }
        if (activeTargets.isNotEmpty()) {
            startIndexing(
                targetWorkspaces = activeTargets,
                silentIfUnchanged = true,
                checkRestoredSources = true
            )
        }
    }

    LaunchedEffect(currentTab) {
        if (currentTab == DesktopTab.WORKSPACES) {
            val previousDeleted = deletedWorkspaceIds
            val updatedDeleted = withContext(Dispatchers.IO) {
                searchEngine.detectAndMarkDeletedWorkspaces(includeRestored = true)
            }
            deletedWorkspaceIds = updatedDeleted
            val restoredIds = previousDeleted - updatedDeleted
            if (restoredIds.isNotEmpty() && !indexProgress.isIndexing) {
                startIndexing(
                    targetWorkspaces = workspaces.filter { it.id in restoredIds },
                    silentIfUnchanged = true,
                    checkRestoredSources = true
                )
            }
        }
    }

    LaunchedEffect(
        searchQuery,
        searchFilter.method,
        searchFilter.ignoreDiacritics,
        searchFilter.selectedWorkspaceIds,
        searchFilter.selectedFileUris,
        activeWorkspaceId
    ) {
        unfilteredSearchTypeCounts = emptyMap()
    }

    LaunchedEffect(searchQuery, searchFilter, activeWorkspaceId) {
        aiCoordinator.onSearchContextInvalidated()
    }

    val pickAndImportAiModel: () -> Unit = {
        val selectedFile = DesktopAiFileDialogs.pickAiModelFile(ownerWindow as? java.awt.Frame)
        if (selectedFile != null) {
            scope.launch {
                aiCoordinator.updateImportProgress(true, 0f, "جارٍ التحقق من ملف النموذج...")
                try {
                    val imported = aiModelManager.importModelFile(selectedFile) { progress, status ->
                        aiCoordinator.updateImportProgress(true, progress, status)
                    }
                    aiCoordinator.onModelUpdated(
                        model = imported,
                        query = searchQuery,
                        searchFilter = searchFilter,
                        displayedResults = searchResults
                    )
                } catch (t: Throwable) {
                    aiCoordinator.updateImportProgress(false, 0f, "")
                    aiCoordinator.onModelUpdated(
                        model = aiModelManager.getImportedModel(),
                        query = searchQuery,
                        searchFilter = searchFilter,
                        displayedResults = searchResults
                    )
                    aiImportErrorMessage = t.localizedMessage ?: "تعذر استيراد ملف النموذج"
                }
            }
        }
    }

    // Smart-debounced live search with active query cancellation
    LaunchedEffect(searchQuery, searchFilter, activeWorkspaceId, showAllRows) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            searchEngine.cancelActiveSearch()
            searchResponse = DesktopSearchResponse()
            searchResults = emptyList()
            isSearching = false
            return@LaunchedEffect
        }
        isSearching = true
        searchEngine.cancelActiveSearch()
        val debounceMs = if (q.length <= 2) 380L else 220L
        delay(debounceMs)
        try {
            val response = withContext(Dispatchers.IO) {
                searchEngine.searchGrouped(
                    q,
                    searchFilter,
                    perFileInitialRows = if (showAllRows) 500 else 35
                )
            }
            searchResponse = response
            searchResults = response.groups.flatMap { it.results }
            if (searchFilter.selectedExtensions.isEmpty() || unfilteredSearchTypeCounts.isEmpty()) {
                unfilteredSearchTypeCounts = response.typeCounts
            }
            isSearching = false
        } catch (c: kotlinx.coroutines.CancellationException) {
            searchEngine.cancelActiveSearch()
            throw c
        } catch (_: Throwable) {
            isSearching = false
        }
    }

    val activeWorkspace = remember(workspaces, activeWorkspaceId) {
        workspaces.firstOrNull { it.id == activeWorkspaceId }
    }
    val activeTypeCounts = remember(searchQuery, indexedTypeCounts, searchResponse) {
        if (searchQuery.trim().isEmpty()) {
            indexedTypeCounts
        } else {
            searchResponse.typeCounts
        }
    }
    var selectionSummary by remember { mutableStateOf<String?>(null) }
    var resultsSummary by remember { mutableStateOf(0 to 0) }
    val watcherActive = backgroundSyncEnabled &&
        canUseBackgroundSync &&
        workspaces.any { it.id !in deletedWorkspaceIds }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isCompactWidth = maxWidth < 1100.dp
        var isNavExpanded by remember { mutableStateOf(!isCompactWidth) }
        var previousCompactWidth by remember { mutableStateOf(isCompactWidth) }
        LaunchedEffect(isCompactWidth) {
            if (isCompactWidth != previousCompactWidth) {
                previousCompactWidth = isCompactWidth
                isNavExpanded = !isCompactWidth
            }
        }
        val navWidth by animateDpAsState(targetValue = if (isNavExpanded) expandedSidebarWidth() else 62.dp)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.screenBackground)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent(PointerEventPass.Initial)
                            appLockManager.recordUserActivity()
                        }
                    }
                }
                .onPreviewKeyEvent { keyEvent ->
                    appLockManager.recordUserActivity()
                    if (keyEvent.type == KeyEventType.KeyDown &&
                        (keyEvent.isCtrlPressed || keyEvent.isMetaPressed) &&
                        keyEvent.key == Key.L &&
                        lockMode != DesktopAppLockMode.DISABLED
                    ) {
                        appLockManager.lockNow()
                        true
                    } else if (keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.F1) {
                        currentTab = DesktopTab.HELP
                        true
                    } else if (keyEvent.type == KeyEventType.KeyDown &&
                        keyEvent.key == Key.F5 &&
                        workspaces.isNotEmpty() &&
                        !indexProgress.isIndexing
                    ) {
                        val targets = activeWorkspace?.let { listOf(it) } ?: workspaces
                        startIndexing(targets, silentIfUnchanged = false, checkRestoredSources = true)
                        true
                    } else {
                        false
                    }
                }
        ) {
        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            // Collapsible Windows 11 NavigationView Rail
            Column(
                modifier = Modifier
                    .width(navWidth)
                    .fillMaxHeight()
                    .background(colors.sidebarBackground)
                    .padding(horizontal = if (isNavExpanded) 12.dp else 8.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DesktopSidebarHeader(
                        isNavExpanded = isNavExpanded,
                        onToggleNav = { isNavExpanded = !isNavExpanded }
                    )

                    Spacer(modifier = Modifier.height(4.dp))
                    HorizontalDivider(color = colors.divider, thickness = 1.dp)
                    Spacer(modifier = Modifier.height(6.dp))

                    DesktopTab.entries.forEach { tab ->
                        DesktopNavRailItem(
                            title = tab.title,
                            icon = tab.icon,
                            selected = currentTab == tab,
                            expanded = isNavExpanded,
                            onClick = { currentTab = tab }
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    HorizontalDivider(color = colors.divider, thickness = 1.dp)
                    Spacer(modifier = Modifier.height(2.dp))

                    if (lockMode != DesktopAppLockMode.DISABLED) {
                        DesktopNavRailItem(
                            title = "قفل التطبيق",
                            icon = Icons.Outlined.Lock,
                            selected = false,
                            expanded = isNavExpanded,
                            tooltipOverride = "قفل التطبيق (Ctrl+L)",
                            onClick = { appLockManager.lockNow() }
                        )
                    }

                    val themeLabel = if (colors.isDark) "الوضع الفاتح" else "الوضع الداكن"
                    DesktopNavRailItem(
                        title = themeLabel,
                        icon = Icons.Outlined.BrightnessMedium,
                        selected = false,
                        expanded = isNavExpanded,
                        tooltipOverride = themeLabel,
                        onClick = {
                            val next = when (themeMode) {
                                "light" -> "dark"
                                "dark" -> "light"
                                else -> if (colors.isDark) "light" else "dark"
                            }
                            onThemeChanged(next)
                        }
                    )
                }
            }

            Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(colors.divider))

            // Main Screen Content
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                when (currentTab) {
                    DesktopTab.SEARCH -> {
                        DesktopSearchScreen(
                            searchQuery = searchQuery,
                            searchFilter = searchFilter,
                            defaultSearchMethod = defaultSearchMethod,
                            searchResults = searchResults,
                            isSearching = isSearching,
                            workspaces = workspaces,
                            activeWorkspace = activeWorkspace,
                            indexedFiles = indexedFiles,
                            indexProgress = indexProgress,
                            filesCount = stats.first,
                            segmentsCount = stats.second,
                            canExportExcel = licenseManager.canExportExcel(),
                            showAllRows = showAllRows,
                            stretchSingleColumn = stretchSingleColumn,
                            verticalCopyFormat = verticalCopyFormat,
                            expandFullCellText = expandFullCellText,
                            isSearchHistoryEnabled = searchHistoryEnabled,
                            searchHistory = searchHistory,
                            onQueryChange = { searchQuery = it },
                            onSubmitSearch = { q ->
                                val clean = q.trim()
                                if (clean.isNotEmpty()) {
                                    searchQuery = clean
                                    onRecordHistory(clean, 1)
                                }
                            },
                            onSelectHistoryQuery = { q ->
                                searchQuery = q
                                onRecordHistory(q, 1)
                            },
                            onRemoveHistoryItem = onRemoveHistoryItem,
                            onClearSearchHistory = onClearSearchHistory,
                            onSelectActiveWorkspace = { wsId ->
                                searchEngine.setActiveWorkspaceId(wsId)
                                searchFilter = searchFilter.copy(selectedWorkspaceIds = emptySet(), selectedFileUris = emptySet())
                                refreshMetadata()
                            },
                            onRefreshIndex = {
                                val targets = activeWorkspace?.let { listOf(it) } ?: workspaces
                                startIndexing(targets, silentIfUnchanged = false, checkRestoredSources = true)
                            },
                            onFilterChange = { searchFilter = it },
                            onOpenWorkspaces = { currentTab = DesktopTab.WORKSPACES },
                            onSelectionSummaryChange = { selectionSummary = it },
                            onResultsSummaryChange = { resCount, fileCount ->
                                resultsSummary = resCount to fileCount
                            },
                            searchResponse = searchResponse,
                            typeCounts = activeTypeCounts,
                            onLoadMoreForFile = { targetUri ->
                                val q = searchQuery.trim()
                                if (q.isNotEmpty()) {
                                    scope.launch {
                                        try {
                                            val currentGrp = searchResponse.groups.firstOrNull { it.fileUri == targetUri }
                                            val offset = currentGrp?.results?.size ?: 0
                                            val more = withContext(Dispatchers.IO) {
                                                searchEngine.loadMoreForFile(q, searchFilter, targetUri, offset = offset, limit = 200)
                                            }
                                            val updatedGroups = searchResponse.groups.map { grp ->
                                                if (grp.fileUri == targetUri) {
                                                    val merged = (grp.results + more).distinctBy {
                                                        "${it.fileUri}|${it.sheetName}|${it.rowNumber}|${it.location}|${it.snippet}"
                                                    }
                                                    grp.copy(
                                                        results = merged,
                                                        hasMoreRows = more.isNotEmpty() && merged.size < grp.totalMatchesCount
                                                    )
                                                } else {
                                                    grp
                                                }
                                            }
                                            searchResponse = searchResponse.copy(groups = updatedGroups)
                                            searchResults = updatedGroups.flatMap { it.results }
                                        } catch (c: kotlinx.coroutines.CancellationException) {
                                            throw c
                                        } catch (_: Throwable) {
                                        }
                                    }
                                }
                            },
                            isAiEnabled = isAiEnabled,
                            aiState = aiState,
                            onSelectResultsTab = { tab ->
                                aiCoordinator.selectTab(
                                    tab = tab,
                                    query = searchQuery,
                                    searchFilter = searchFilter,
                                    displayedResults = searchResults
                                )
                            },
                            onChangeAiReportStyle = { style ->
                                aiCoordinator.changeReportStyle(
                                    style = style,
                                    query = searchQuery,
                                    searchFilter = searchFilter,
                                    displayedResults = searchResults
                                )
                            },
                            onRegenerateAiReport = {
                                aiCoordinator.regenerateReport(
                                    query = searchQuery,
                                    searchFilter = searchFilter,
                                    displayedResults = searchResults
                                )
                            },
                            onStopAiGeneration = { aiCoordinator.stopGeneration() },
                            onProceedAiLowRam = {
                                aiCoordinator.proceedDespiteLowRam(
                                    query = searchQuery,
                                    searchFilter = searchFilter,
                                    displayedResults = searchResults
                                )
                            },
                            onPickAiModel = pickAndImportAiModel,
                            onSelectAiInstructionPreset = { preset ->
                                aiModelManager.setActiveInstructionPresetId(preset.id)
                                aiCoordinator.changeInstructionPreset(
                                    preset = preset,
                                    query = searchQuery,
                                    searchFilter = searchFilter,
                                    displayedResults = searchResults
                                )
                            }
                        )
                    }

                    DesktopTab.WORKSPACES -> {
                        val activePayload = licenseManager.getActivePayload()
                        DesktopWorkspacesScreen(
                            workspaces = workspaces,
                            activeWorkspaceId = activeWorkspaceId,
                            maxFoldersAllowed = activePayload?.maxWorkspaces ?: 0,
                            indexProgress = indexProgress,
                            filesCount = stats.first,
                            segmentsCount = stats.second,
                            statusBanner = workspaceBanner,
                            onSelectWorkspace = { wsId ->
                                searchEngine.setActiveWorkspaceId(wsId)
                                searchFilter = searchFilter.copy(selectedWorkspaceIds = emptySet(), selectedFileUris = emptySet())
                                refreshMetadata()
                            },
                            onAddFolderClick = {
                                if (!licenseManager.canAddWorkspace(workspaces.size) && deletedWorkspaceIds.isEmpty()) {
                                    workspaceBanner = "تم بلوغ الحد الأقصى للمجلدات المسموح بها في الترخيص الحالي."
                                    return@DesktopWorkspacesScreen
                                }
                                if (!isPickingFolder && !indexProgress.isIndexing) {
                                    isPickingFolder = true
                                    scope.launch {
                                        try {
                                            val picked = withContext(Dispatchers.IO) {
                                                DesktopSystemActions.pickFolder(ownerWindow = ownerWindow)
                                            }
                                            if (picked != null && picked.isDirectory) {
                                                val classification = DesktopWorkspaceDropHelper.classifyDroppedEntries(
                                                    listOf(picked),
                                                    workspaces
                                                )
                                                if (classification.alreadyAddedFolders.isEmpty() &&
                                                    !licenseManager.canAddWorkspace(workspaces.size)
                                                ) {
                                                    workspaceBanner = "تم بلوغ الحد الأقصى للمجلدات المسموح بها في الترخيص الحالي."
                                                    return@launch
                                                }
                                                val added = searchEngine.addWorkspace(picked)
                                                refreshMetadata()
                                                if (classification.alreadyAddedFolders.isNotEmpty()) {
                                                    workspaceBanner = "المجلد «${added.name}» مضاف مسبقاً؛ جارٍ تحديث الفهرس..."
                                                } else {
                                                    workspaceBanner = "تمت إضافة المجلد «${added.name}» وبدأت الفهرسة..."
                                                }
                                                startIndexing(listOf(added), silentIfUnchanged = false)
                                            }
                                        } finally {
                                            isPickingFolder = false
                                        }
                                    }
                                }
                            },
                            onDropFolders = { droppedFiles ->
                                if (indexProgress.isIndexing) {
                                    workspaceBanner = "يرجى انتظار اكتمال الفهرسة الحالية قبل إضافة مجلدات جديدة."
                                } else {
                                    val classification = DesktopWorkspaceDropHelper.classifyDroppedEntries(
                                        droppedFiles,
                                        workspaces
                                    )
                                    when {
                                        classification.validNewFolders.isNotEmpty() -> {
                                            if (!licenseManager.canAddWorkspace(workspaces.size)) {
                                                workspaceBanner = "تم بلوغ الحد الأقصى للمجلدات المسموح بها في الترخيص الحالي."
                                            } else {
                                                val maxWs = activePayload?.maxWorkspaces ?: 0
                                                val remainingSlots = if (maxWs <= 0) {
                                                    classification.validNewFolders.size
                                                } else {
                                                    (maxWs - workspaces.size).coerceAtLeast(0)
                                                }
                                                val foldersToAdd = classification.validNewFolders.take(remainingSlots)
                                                val addedList = foldersToAdd.map { dir ->
                                                    searchEngine.addWorkspace(dir)
                                                }
                                                refreshMetadata()
                                                workspaceBanner = when {
                                                    addedList.size < classification.validNewFolders.size ->
                                                        "تمت إضافة ${addedList.size} من أصل ${classification.validNewFolders.size} مجلدات حتى بلوغ الحد الأقصى المسموح في الترخيص الحالي."
                                                    addedList.size == 1 ->
                                                        "تمت إضافة المجلد «${addedList.first().name}» وبدأت الفهرسة..."
                                                    else ->
                                                        "تمت إضافة ${addedList.size} مجلدات وبدأت الفهرسة..."
                                                }
                                                startIndexing(addedList, silentIfUnchanged = false)
                                            }
                                        }
                                        classification.alreadyAddedFolders.isNotEmpty() -> {
                                            val first = classification.alreadyAddedFolders.first()
                                            workspaceBanner = "المجلد «${first.name}» مضاف مسبقاً في الفهرس."
                                        }
                                        classification.nonDirectoryFiles.isNotEmpty() -> {
                                            workspaceBanner = "يرجى سحب مجلد وليس ملفاً لإضافته إلى الفهرس."
                                        }
                                    }
                                }
                            },
                            onRenameWorkspace = { ws, newName ->
                                if (searchEngine.renameWorkspace(ws.id, newName)) {
                                    refreshMetadata()
                                    workspaceBanner = "تمت إعادة تسمية المجلد إلى «$newName»."
                                }
                            },
                            onDeleteWorkspace = { ws ->
                                val delStats = searchEngine.deleteWorkspaceWithStats(ws.id)
                                refreshMetadata()
                                workspaceBanner = if (delStats.deleted) {
                                    "تم حذف المجلد «${ws.name}» وإزالة ${delStats.deletedFilesCount} ملف و ${delStats.deletedSegmentsCount} مقطع من الفهرس."
                                } else {
                                    "تعذر حذف المجلد «${ws.name}»."
                                }
                            },
                            onRefreshIndex = {
                                startIndexing(workspaces, silentIfUnchanged = false, checkRestoredSources = true)
                            },
                            onCancelIndexing = { indexingJob?.cancel() },
                            deletedWorkspaceIds = deletedWorkspaceIds
                        )
                    }

                    DesktopTab.AI -> {
                        DesktopAiSettingsScreen(
                            aiState = aiState,
                            isAiEnabled = isAiEnabled,
                            onToggleAiEnabled = { enabled ->
                                isAiEnabled = enabled
                                aiModelManager.setAiEnabled(enabled)
                                if (!enabled) {
                                    aiCoordinator.onSearchContextInvalidated()
                                    aiCoordinator.onUnloadRequested()
                                }
                            },
                            onPickModelClick = pickAndImportAiModel,
                            onRemoveModelClick = {
                                scope.launch {
                                    aiModelManager.removeModel()
                                    aiCoordinator.onModelUpdated(
                                        model = null,
                                        query = searchQuery,
                                        searchFilter = searchFilter,
                                        displayedResults = searchResults
                                    )
                                }
                            },
                            onUnloadModelClick = if (aiEngine.isModelLoaded()) {
                                { aiCoordinator.onUnloadRequested() }
                            } else {
                                null
                            },
                            onSelectPreset = { preset ->
                                aiModelManager.setActiveInstructionPresetId(preset.id)
                                aiCoordinator.changeInstructionPreset(
                                    preset = preset,
                                    query = searchQuery,
                                    searchFilter = searchFilter,
                                    displayedResults = searchResults
                                )
                            },
                            onSavePreset = { preset ->
                                val updatedList = aiModelManager.saveInstructionPreset(preset)
                                aiModelManager.setActiveInstructionPresetId(preset.id)
                                aiCoordinator.setInstructionPresets(updatedList, preset.id)
                            },
                            onDeletePreset = { presetId ->
                                val (updatedList, newActiveId) = aiModelManager.deleteInstructionPreset(presetId)
                                aiCoordinator.setInstructionPresets(updatedList, newActiveId)
                            }
                        )
                    }

                    DesktopTab.SETTINGS -> {
                        DesktopSettingsScreen(
                            licenseManager = licenseManager,
                            appLockManager = appLockManager,
                            themeMode = themeMode,
                            defaultSearchMethod = defaultSearchMethod,
                            showAllRows = showAllRows,
                            stretchSingleColumn = stretchSingleColumn,
                            verticalCopyFormat = verticalCopyFormat,
                            expandFullCellText = expandFullCellText,
                            backgroundSyncEnabled = backgroundSyncEnabled,
                            searchHistoryEnabled = searchHistoryEnabled,
                            searchHistoryCount = searchHistory.size,
                            onChangeTheme = onThemeChanged,
                            onChangeDefaultMethod = { method ->
                                onDefaultMethodChanged(method)
                                searchFilter = searchFilter.copy(method = method)
                            },
                            onToggleShowAllRows = onShowAllRowsChanged,
                            onToggleStretchSingleColumn = onStretchSingleColumnChanged,
                            onToggleVerticalCopyFormat = onVerticalCopyFormatChanged,
                            onToggleExpandFullCellText = onExpandFullCellTextChanged,
                            onToggleBackgroundSync = onBackgroundSyncChanged,
                            onToggleSearchHistory = onSearchHistoryEnabledChanged,
                            onClearSearchHistory = onClearSearchHistory,
                            onOpenAbout = { currentTab = DesktopTab.ABOUT }
                        )
                    }

                    DesktopTab.DATABASE -> {
                        DesktopDatabaseScreen(
                            ownerFrame = ownerWindow as? Frame,
                            dataUsageBreakdown = dataUsageBreakdown,
                            workspacesCount = workspaces.size,
                            totalFilesCount = totalStats.first,
                            totalSegmentsCount = totalStats.second,
                            isTransferBusy = isDbTransferBusy,
                            transferProgress = dbTransferProgress,
                            transferStatus = dbTransferStatus,
                            statusBanner = dbTransferBanner,
                            statusIsError = dbTransferIsError,
                            pendingImportFileName = pendingImportFile?.name,
                            pendingImportRequiresPassword = pendingImportRequiresPassword,
                            pendingImportPasswordError = pendingImportPasswordError,
                            pendingImportPreview = pendingImportPreview,
                            canExportDatabase = licenseManager.canExportDatabase(),
                            canImportDatabase = licenseManager.canImportDatabase(),
                            onPermissionDenied = { msg ->
                                dbTransferBanner = msg
                                dbTransferIsError = true
                            },
                            onDismissStatusBanner = { dbTransferBanner = null },
                            onRefreshStorageUsage = {
                                scope.launch {
                                    dataUsageBreakdown = withContext(Dispatchers.IO) {
                                        searchEngine.getAppDataUsageBreakdown()
                                    }
                                }
                            },
                            onExportDatabase = { targetFile, mode, pwdChars ->
                                if (!licenseManager.canExportDatabase()) {
                                    pwdChars?.let { Arrays.fill(it, '\u0000') }
                                    dbTransferBanner = "ميزة تصدير قاعدة البيانات غير مفعّلة في هذا الترخيص."
                                    dbTransferIsError = true
                                    return@DesktopDatabaseScreen
                                }
                                if (isDbTransferBusy) {
                                    pwdChars?.let { Arrays.fill(it, '\u0000') }
                                    return@DesktopDatabaseScreen
                                }
                                scope.launch {
                                    isDbTransferBusy = true
                                    dbTransferProgress = 0.02f
                                    dbTransferStatus = "جارٍ تجهيز التصدير المشفّر..."
                                    dbTransferBanner = null
                                    dbTransferIsError = false
                                    try {
                                        searchEngine.exportEncryptedDatabaseToFile(
                                            targetFile = targetFile,
                                            mode = mode,
                                            password = pwdChars,
                                            onProgress = { progress, status ->
                                                dbTransferProgress = progress
                                                dbTransferStatus = status
                                            }
                                        )
                                        refreshMetadata()
                                        dbTransferBanner = "تم تصدير قاعدة البيانات المشفّرة (${targetFile.name}) بنجاح."
                                        dbTransferIsError = false
                                    } catch (t: Throwable) {
                                        dbTransferBanner = t.message ?: "فشل تصدير قاعدة البيانات."
                                        dbTransferIsError = true
                                    } finally {
                                        pwdChars?.let { Arrays.fill(it, '\u0000') }
                                        isDbTransferBusy = false
                                        dbTransferProgress = null
                                        dbTransferStatus = null
                                        withContext(Dispatchers.IO) { searchEngine.cleanupTransferTempFiles() }
                                    }
                                }
                            },
                            onImportFileSelected = { selectedFile ->
                                if (!licenseManager.canImportDatabase()) {
                                    dbTransferBanner = "ميزة استيراد قاعدة البيانات غير مفعّلة في هذا الترخيص."
                                    dbTransferIsError = true
                                    return@DesktopDatabaseScreen
                                }
                                if (isDbTransferBusy) return@DesktopDatabaseScreen
                                scope.launch {
                                    isDbTransferBusy = true
                                    dbTransferProgress = 0.02f
                                    dbTransferStatus = "جارٍ فحص ملف النسخة الاحتياطية..."
                                    dbTransferBanner = null
                                    dbTransferIsError = false
                                    pendingImportPasswordError = null
                                    try {
                                        when (val res = searchEngine.inspectEncryptedDatabaseImport(
                                            sourceFile = selectedFile,
                                            password = null,
                                            onProgress = { progress, status ->
                                                dbTransferProgress = progress
                                                dbTransferStatus = status
                                            }
                                        )) {
                                            is DesktopDatabaseImportInspectResult.PasswordRequired -> {
                                                pendingImportFile = selectedFile
                                                pendingImportRequiresPassword = true
                                                pendingImportPasswordError = null
                                            }
                                            is DesktopDatabaseImportInspectResult.Ready -> {
                                                pendingImportFile = null
                                                pendingImportRequiresPassword = false
                                                pendingImportPasswordError = null
                                                pendingImportPreview = res.preview
                                            }
                                        }
                                    } catch (t: Throwable) {
                                        withContext(Dispatchers.IO) { searchEngine.cleanupTransferTempFiles() }
                                        pendingImportFile = null
                                        pendingImportRequiresPassword = false
                                        pendingImportPreview = null
                                        dbTransferBanner = t.message ?: "تعذّر قراءة ملف النسخة الاحتياطية."
                                        dbTransferIsError = true
                                    } finally {
                                        isDbTransferBusy = false
                                        dbTransferProgress = null
                                        dbTransferStatus = null
                                    }
                                }
                            },
                            onSubmitImportPassword = { pwdChars ->
                                val file = pendingImportFile
                                if (file == null || isDbTransferBusy) {
                                    Arrays.fill(pwdChars, '\u0000')
                                    return@DesktopDatabaseScreen
                                }
                                scope.launch {
                                    isDbTransferBusy = true
                                    dbTransferProgress = 0.05f
                                    dbTransferStatus = "جارٍ التحقق من كلمة السر وفك التشفير..."
                                    pendingImportPasswordError = null
                                    try {
                                        when (val res = searchEngine.inspectEncryptedDatabaseImport(
                                            sourceFile = file,
                                            password = pwdChars,
                                            onProgress = { progress, status ->
                                                dbTransferProgress = progress
                                                dbTransferStatus = status
                                            }
                                        )) {
                                            is DesktopDatabaseImportInspectResult.Ready -> {
                                                pendingImportFile = null
                                                pendingImportRequiresPassword = false
                                                pendingImportPasswordError = null
                                                pendingImportPreview = res.preview
                                            }
                                            is DesktopDatabaseImportInspectResult.PasswordRequired -> {
                                                pendingImportPasswordError = "يرجى إدخال كلمة سر صالحة."
                                            }
                                        }
                                    } catch (pkgEx: DesktopDatabasePackageException) {
                                        withContext(Dispatchers.IO) { searchEngine.cleanupTransferTempFiles() }
                                        if (pkgEx.isWrongPassword) {
                                            pendingImportPasswordError = pkgEx.message ?: "كلمة السر غير صحيحة."
                                        } else {
                                            pendingImportFile = null
                                            pendingImportRequiresPassword = false
                                            dbTransferBanner = pkgEx.message ?: "فشل قراءة ملف الاستيراد."
                                            dbTransferIsError = true
                                        }
                                    } catch (t: Throwable) {
                                        withContext(Dispatchers.IO) { searchEngine.cleanupTransferTempFiles() }
                                        pendingImportFile = null
                                        pendingImportRequiresPassword = false
                                        dbTransferBanner = t.message ?: "فشل فك التشفير."
                                        dbTransferIsError = true
                                    } finally {
                                        Arrays.fill(pwdChars, '\u0000')
                                        isDbTransferBusy = false
                                        dbTransferProgress = null
                                        dbTransferStatus = null
                                    }
                                }
                            },
                            onConfirmPreparedImport = {
                                val preview = pendingImportPreview ?: return@DesktopDatabaseScreen
                                if (isDbTransferBusy) return@DesktopDatabaseScreen
                                pendingImportPreview = null
                                indexingJob?.cancel()
                                searchEngine.cancelActiveSearch()
                                aiCoordinator.onSearchContextInvalidated()
                                scope.launch {
                                    isDbTransferBusy = true
                                    dbTransferProgress = 0.05f
                                    dbTransferStatus = "جارٍ استبدال وتشفير قاعدة البيانات..."
                                    dbTransferBanner = null
                                    dbTransferIsError = false
                                    try {
                                        val outcome = searchEngine.applyPreparedDatabaseImport(
                                            preview = preview,
                                            onProgress = { progress, status ->
                                                dbTransferProgress = progress
                                                dbTransferStatus = status
                                            }
                                        )
                                        searchQuery = ""
                                        searchResponse = DesktopSearchResponse()
                                        searchResults = emptyList()
                                        unfilteredSearchTypeCounts = emptyMap()
                                        refreshMetadata()
                                        dbTransferBanner = "تم استيراد قاعدة البيانات بنجاح (${outcome.filesCount} ملف، ${outcome.segmentsCount} مقطع)."
                                        dbTransferIsError = false
                                    } catch (t: Throwable) {
                                        dbTransferBanner = t.message ?: "فشل استيراد قاعدة البيانات."
                                        dbTransferIsError = true
                                    } finally {
                                        withContext(Dispatchers.IO) {
                                            searchEngine.cancelPreparedImport(preview)
                                            searchEngine.cleanupTransferTempFiles()
                                        }
                                        refreshMetadata()
                                        isDbTransferBusy = false
                                        dbTransferProgress = null
                                        dbTransferStatus = null
                                    }
                                }
                            },
                            onDismissImportDialogs = {
                                val preview = pendingImportPreview
                                pendingImportFile = null
                                pendingImportRequiresPassword = false
                                pendingImportPasswordError = null
                                pendingImportPreview = null
                                scope.launch(Dispatchers.IO) {
                                    searchEngine.cancelPreparedImport(preview)
                                    searchEngine.cleanupTransferTempFiles()
                                }
                            },
                            onDeleteDatabase = {
                                if (isDbTransferBusy) return@DesktopDatabaseScreen
                                indexingJob?.cancel()
                                searchEngine.cancelActiveSearch()
                                aiCoordinator.onSearchContextInvalidated()
                                scope.launch {
                                    isDbTransferBusy = true
                                    dbTransferProgress = 0.05f
                                    dbTransferStatus = "جارٍ حذف قاعدة البيانات..."
                                    dbTransferBanner = null
                                    dbTransferIsError = false
                                    try {
                                        searchEngine.deleteDatabaseAndReset { progress, status ->
                                            dbTransferProgress = progress
                                            dbTransferStatus = status
                                        }
                                        dataUsageBreakdown = withContext(Dispatchers.IO) {
                                            searchEngine.getAppDataUsageBreakdown()
                                        }
                                        searchQuery = ""
                                        searchResponse = DesktopSearchResponse()
                                        searchResults = emptyList()
                                        unfilteredSearchTypeCounts = emptyMap()
                                        refreshMetadata()
                                        dbTransferBanner = "تم حذف قاعدة البيانات."
                                        dbTransferIsError = false
                                    } catch (t: Throwable) {
                                        dbTransferBanner = t.message ?: "فشل حذف قاعدة البيانات."
                                        dbTransferIsError = true
                                    } finally {
                                        isDbTransferBusy = false
                                        dbTransferProgress = null
                                        dbTransferStatus = null
                                    }
                                }
                            }
                        )
                    }

                    DesktopTab.HELP -> {
                        DesktopHelpScreen()
                    }

                    DesktopTab.LICENSING -> {
                        DesktopLicenseScreen(
                            licenseManager = licenseManager,
                            onLicenseUpdated = onLicenseUpdated
                        )
                    }

                    DesktopTab.ABOUT -> {
                        DesktopAboutScreen(
                            onStatusMessage = { msg -> workspaceBanner = msg }
                        )
                    }
                }
            }
        }

        if (aiImportErrorMessage != null) {
            AlertDialog(
                onDismissRequest = { aiImportErrorMessage = null },
                containerColor = colors.cardBackground,
                shape = RoundedCornerShape(DesktopDesignTokens.CardCornerRadius),
                title = {
                    Text(
                        text = "تعذر استيراد النموذج",
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                },
                text = {
                    Text(
                        text = aiImportErrorMessage.orEmpty(),
                        fontSize = 13.5.sp,
                        color = colors.textSecondary
                    )
                },
                confirmButton = {
                    TextButton(onClick = { aiImportErrorMessage = null }) {
                        Text("حسناً", color = colors.controlActiveBackground, fontWeight = FontWeight.Bold)
                    }
                }
            )
        }

        // Bottom Windows 11 Status Bar (28.dp)
        DesktopStatusBar(
            indexProgress = indexProgress,
            watcherActive = watcherActive,
            activeWorkspaceName = activeWorkspace?.name,
            workspacesCount = workspaces.size,
            filesCount = stats.first,
            segmentsCount = stats.second,
            resultsSummary = if (searchQuery.isNotBlank() && resultsSummary.first > 0) resultsSummary else null,
            selectionSummary = selectionSummary,
            hasAiModel = aiState.importedModel != null,
            aiBackend = aiState.activeBackend,
            aiHardwareLabel = aiState.activeHardwareLabel,
            isAiLoadingModel = aiState.isLoadingModel
        )
    }
    }
}

internal fun expandedSidebarWidth(): Dp =
    if (DesktopEditionConfig.current.brandLogoResource != null) 276.dp else 240.dp

@Composable
internal fun DesktopSidebarHeader(
    isNavExpanded: Boolean,
    onToggleNav: () -> Unit,
    onTitleLayout: (TextLayoutResult) -> Unit = {},
    onSubtitleLayout: (TextLayoutResult) -> Unit = {}
) {
    val colors = LocalDesktopColors.current
    val edition = DesktopEditionConfig.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (isNavExpanded) Arrangement.spacedBy(6.dp) else Arrangement.Center
    ) {
        FluentTooltip(if (isNavExpanded) "طيّ القائمة الجانبية" else "توسيع القائمة الجانبية") {
            IconButton(
                onClick = onToggleNav,
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Menu,
                    contentDescription = if (isNavExpanded) "طيّ القائمة" else "توسيع القائمة",
                    tint = colors.textPrimary,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        if (isNavExpanded) {
            if (edition.brandLogoResource != null) {
                DesktopEditionLogo(
                    fallbackIcon = DesktopDesignTokens.AppLogo,
                    standardSize = 24.dp,
                    customSize = 42.dp,
                    tint = colors.textPrimary,
                    contentDescription = edition.appName
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = edition.sidebarTitle,
                    fontSize = if (edition.sidebarSubtitle != null) 15.5.sp else 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    softWrap = false,
                    onTextLayout = onTitleLayout
                )
                edition.sidebarSubtitle?.let { subtitle ->
                    Text(
                        text = subtitle,
                        fontSize = 11.sp,
                        color = colors.textSecondary,
                        maxLines = 1,
                        softWrap = false,
                        onTextLayout = onSubtitleLayout
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopNavRailItem(
    title: String,
    icon: ImageVector,
    selected: Boolean,
    expanded: Boolean,
    tooltipOverride: String? = null,
    onClick: () -> Unit
) {
    val colors = LocalDesktopColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()

    val bg = when {
        selected -> colors.subCardBackground
        isHovered -> colors.subCardBackground.copy(alpha = 0.65f)
        else -> Color.Transparent
    }

    val rowContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .clip(RoundedCornerShape(DesktopDesignTokens.ControlCornerRadius))
                .background(bg)
                .then(
                    if (selected) {
                        Modifier.border(0.5.dp, colors.divider, RoundedCornerShape(DesktopDesignTokens.ControlCornerRadius))
                    } else {
                        Modifier
                    }
                )
                .hoverable(interactionSource = interactionSource)
                .clickable(onClick = onClick)
                .padding(horizontal = if (expanded) 8.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (expanded) Arrangement.spacedBy(10.dp) else Arrangement.Center
        ) {
            // Fluent Accent Pill Indicator
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (selected) colors.controlActiveBackground else Color.Transparent)
            )

            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = if (selected) colors.controlActiveBackground else colors.textSecondary,
                modifier = Modifier.size(18.dp)
            )

            if (expanded) {
                Text(
                    text = title,
                    fontSize = 13.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) colors.textPrimary else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (!expanded || tooltipOverride != null) {
        FluentTooltip(tooltipOverride ?: title) {
            rowContent()
        }
    } else {
        rowContent()
    }
}

@Composable
private fun DesktopStatusBar(
    indexProgress: IndexProgress,
    watcherActive: Boolean,
    activeWorkspaceName: String?,
    workspacesCount: Int,
    filesCount: Int,
    segmentsCount: Int,
    resultsSummary: Pair<Int, Int>?,
    selectionSummary: String?,
    hasAiModel: Boolean = false,
    aiBackend: DesktopAiBackendType? = null,
    aiHardwareLabel: String? = null,
    isAiLoadingModel: Boolean = false
) {
    val colors = LocalDesktopColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(color = colors.divider, thickness = 1.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .background(colors.sidebarBackground)
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (indexProgress.isIndexing) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(11.dp),
                            strokeWidth = 1.5.dp,
                            color = colors.controlActiveBackground
                        )
                        val progressLabel = if (indexProgress.total > 0) {
                            "جارٍ الفهرسة (${indexProgress.current}/${indexProgress.total})"
                        } else {
                            "جارٍ تحديث الفهرس..."
                        }
                        Text(progressLabel, fontSize = 11.5.sp, color = colors.textPrimary)
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (watcherActive) colors.statusSuccess else colors.textSecondary.copy(alpha = 0.55f))
                        )
                        Text(
                            text = if (watcherActive) "المراقبة الفورية نشطة" else "جاهز",
                            fontSize = 11.5.sp,
                            color = colors.textSecondary
                        )
                    }
                }

                Box(modifier = Modifier.width(1.dp).height(13.dp).background(colors.divider))

                Text(
                    text = activeWorkspaceName ?: if (workspacesCount > 0) "جميع المجلدات ($workspacesCount)" else "لا توجد مجلدات",
                    fontSize = 11.5.sp,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                selectionSummary?.let { sel ->
                    Box(modifier = Modifier.width(1.dp).height(13.dp).background(colors.divider))
                    Text(
                        text = sel,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                resultsSummary?.let { (resCount, fileCount) ->
                    Text(
                        text = "النتائج: $resCount في $fileCount ملف",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.textPrimary
                    )
                    Box(modifier = Modifier.width(1.dp).height(13.dp).background(colors.divider))
                }

                Text(
                    text = "$filesCount ملف • $segmentsCount سجل",
                    fontSize = 11.5.sp,
                    color = colors.textSecondary
                )

                Box(modifier = Modifier.width(1.dp).height(13.dp).background(colors.divider))

                Text(
                    text = "الإصدار ${DesktopDesignTokens.DESKTOP_APP_VERSION}",
                    fontSize = 11.5.sp,
                    color = colors.textSecondary
                )

                if (hasAiModel) {
                    val aiStatusText = when {
                        aiBackend == DesktopAiBackendType.GPU -> "AI: GPU"
                        aiBackend == DesktopAiBackendType.CPU -> "AI: CPU"
                        isAiLoadingModel -> "AI: تهيئة..."
                        else -> "AI: جاهز"
                    }
                    val aiTooltip = buildString {
                        when (aiBackend) {
                            DesktopAiBackendType.GPU -> append("الذكاء الاصطناعي يعمل بتسريع الرسوميات (GPU)")
                            DesktopAiBackendType.CPU -> append("الذكاء الاصطناعي يعمل على المعالج المركزي (CPU)")
                            null -> append("الذكاء الاصطناعي جاهز (يفضّل GPU تلقائياً عند التشغيل)")
                        }
                        aiHardwareLabel?.takeIf { it.isNotBlank() }?.let { label ->
                            append("\n").append(label)
                        }
                    }
                    Box(modifier = Modifier.width(1.dp).height(13.dp).background(colors.divider))
                    FluentTooltip(aiTooltip) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when (aiBackend) {
                                            DesktopAiBackendType.GPU -> colors.statusSuccess
                                            DesktopAiBackendType.CPU -> colors.textSecondary.copy(alpha = 0.7f)
                                            null -> colors.textSecondary.copy(alpha = 0.4f)
                                        }
                                    )
                            )
                            Text(
                                text = aiStatusText,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.textSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun detectWindowsDarkTheme(): Boolean? {
    return try {
        val process = ProcessBuilder(
            "reg.exe", "query",
            "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
            "/v", "AppsUseLightTheme"
        ).redirectErrorStream(true).start()
        val ok = process.waitFor(2, TimeUnit.SECONDS)
        if (!ok) {
            process.destroyForcibly()
            return null
        }
        val output = process.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        when {
            output.contains("0x0") -> true
            output.contains("0x1") -> false
            else -> null
        }
    } catch (_: Throwable) {
        null
    }
}
