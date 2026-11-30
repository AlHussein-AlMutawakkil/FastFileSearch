package com.example.fastfilesearch

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.documentfile.provider.DocumentFile
import androidx.fragment.app.FragmentActivity
import com.example.fastfilesearch.licensing.LicenseManager
import com.example.fastfilesearch.security.AppLockManager
import com.example.fastfilesearch.ui.SearchScreen
import com.example.fastfilesearch.ui.designsystem.LocalAppColors
import com.example.fastfilesearch.ui.designsystem.ProvideAppDesignTokens
import com.example.fastfilesearch.ui.licensing.LicenseActivationScreen
import com.example.fastfilesearch.ui.security.LockScreen
import com.example.fastfilesearch.ui.theme.FastFileSearchTheme

class MainActivity : FragmentActivity() {

    private val viewModel: SearchViewModel by viewModels()
    private lateinit var lockManager: AppLockManager
    private lateinit var licenseManager: LicenseManager
    private var pendingProcessText: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lockManager = AppLockManager.getInstance(this)
        licenseManager = LicenseManager.getInstance(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.parseColor("#F5F6F8"), android.graphics.Color.BLACK)
        )

        handleIntent(intent)

        setContent {
            val uiState by viewModel.uiState.collectAsState()
            val isLocked by lockManager.isLocked.collectAsState()
            var isLicenseActive by remember { mutableStateOf(licenseManager.isLicenseActive()) }

            LaunchedEffect(Unit) {
                isLicenseActive = licenseManager.isLicenseActive()
            }

            val isDark = when (uiState.appTheme) {
                "dark" -> true
                "light" -> false
                else -> isSystemInDarkTheme()
            }

            // Dynamically set system status and navigation bar icon colors based on active theme
            val insetsController = WindowCompat.getInsetsController(window, window.decorView)
            insetsController.isAppearanceLightStatusBars = !isDark
            insetsController.isAppearanceLightNavigationBars = !isDark

            LaunchedEffect(isDark) {
                val navColor = if (isDark) {
                    android.graphics.Color.BLACK
                } else {
                    android.graphics.Color.parseColor("#F5F6F8")
                }
                @Suppress("DEPRECATION")
                window.navigationBarColor = navColor

                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(android.graphics.Color.BLACK)
                    } else {
                        SystemBarStyle.light(android.graphics.Color.parseColor("#F5F6F8"), android.graphics.Color.parseColor("#F5F6F8"))
                    }
                )
            }

            FastFileSearchTheme(darkTheme = isDark) {
                ProvideAppDesignTokens(isDark = isDark) {
                    val colors = LocalAppColors.current

                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = colors.screenBackground
                    ) {
                        if (!isLicenseActive) {
                            LicenseActivationScreen(
                                licenseManager = licenseManager,
                                isDark = isDark,
                                onActivationSuccess = {
                                    isLicenseActive = true
                                    if (!isLocked && pendingProcessText != null) {
                                        viewModel.onProcessTextReceived(pendingProcessText!!)
                                        pendingProcessText = null
                                    }
                                }
                            )
                        } else if (isLocked) {
                            LockScreen(
                                lockManager = lockManager,
                                isDark = isDark,
                                onUnlock = {
                                    val query = pendingProcessText
                                    if (query != null) {
                                        pendingProcessText = null
                                        viewModel.onProcessTextReceived(query)
                                    }
                                }
                            )
                        } else {
                            // Folder Picker Contract using SAF
                            val folderPickerLauncher = rememberLauncherForActivityResult(
                                contract = ActivityResultContracts.OpenDocumentTree()
                            ) { uri ->
                                if (uri != null) {
                                    val docFile = DocumentFile.fromTreeUri(this, uri)
                                    val folderName = docFile?.name ?: uri.lastPathSegment ?: "المجلد المحدد"
                                    viewModel.onFolderSelected(uri, folderName)
                                }
                            }

                            SearchScreen(
                                uiState = uiState,
                                onSelectFolderClick = {
                                    val currentCount = viewModel.uiState.value.workspaces.size
                                    if (!licenseManager.canAddWorkspace(currentCount)) {
                                        val maxAllowed = licenseManager.getActivePayload()?.maxWorkspaces ?: 0
                                        Toast.makeText(
                                            this@MainActivity,
                                            "تم الوصول إلى الحد الأقصى للمجلدات المسموح بها في ترخيصك ($maxAllowed)",
                                            Toast.LENGTH_LONG
                                        ).show()
                                        return@SearchScreen
                                    }
                                    lockManager.suppressNextLockOnce()
                                    try {
                                        folderPickerLauncher.launch(null)
                                    } catch (e: Exception) {
                                        lockManager.clearSuppressedLock()
                                        Toast.makeText(
                                            this@MainActivity,
                                            "تعذر فتح منتقي المجلدات: ${e.localizedMessage}",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                onRefreshClick = { viewModel.onRefreshClicked() },
                                onQueryChanged = { viewModel.onQueryChanged(it) },
                                onClearQuery = { viewModel.onClearQuery() },
                                onOpenFile = {
                                    lockManager.suppressNextLockOnce()
                                    viewModel.onOpenFile(it)
                                },
                                onDismissMessage = { viewModel.onDismissMessage() },
                                onSelectWorkspace = { viewModel.onSelectWorkspace(it) },
                                onAddWorkspace = { uri, name -> viewModel.onAddWorkspace(uri, name) },
                                onRenameWorkspace = { id, name -> viewModel.onRenameWorkspace(id, name) },
                                onDeleteWorkspace = { viewModel.onDeleteWorkspace(it) },
                                onToggleBackgroundSync = { viewModel.onToggleBackgroundSync(it) },
                                onFilterChanged = { viewModel.onFilterChanged(it) },
                                onToggleStretchSingleColumn = { viewModel.onToggleStretchSingleColumn(it) },
                                onToggleShowAllRows = { viewModel.onToggleShowAllRows(it) },
                                onToggleVerticalCopyFormat = { viewModel.onToggleVerticalCopyFormat(it) },
                                onToggleExpandFullCellText = { viewModel.onToggleExpandFullCellText(it) },
                                onSetAppTheme = { viewModel.onSetAppTheme(it) },
                                onSetDefaultSearchMethod = { viewModel.onSetDefaultSearchMethod(it) },
                                onSubmitSearch = { viewModel.onSubmitSearch(it) },
                                onSelectHistoryQuery = { viewModel.onSelectHistoryQuery(it) },
                                onRemoveHistoryItem = { viewModel.onRemoveHistoryItem(it) },
                                onClearSearchHistory = { viewModel.onClearSearchHistory() },
                                onToggleSearchHistoryEnabled = { viewModel.onToggleSearchHistoryEnabled(it) },
                                onAddRowsToSelection = { viewModel.addRowsToSelection(it) },
                                onSetExportingState = { exporting, msg -> viewModel.setExportingState(exporting, msg) },
                                onDismissWorkspaceStatusMessage = { viewModel.onDismissWorkspaceStatusMessage() },
                                onToggleRowSelection = { viewModel.toggleRowSelection(it) },
                                onToggleCellSelection = { viewModel.toggleCellSelection(it) },
                                onSelectAllRows = { viewModel.selectAllRows(it) },
                                onSelectAllCells = { viewModel.selectAllCells(it) },
                                onClearSelection = { viewModel.clearSelection() },
                                onSelectResultsTab = { tab, displayed, sig ->
                                    viewModel.onSelectResultsTab(tab, displayed, sig)
                                },
                                onChangeAiReportStyle = { style, displayed, sig ->
                                    viewModel.onChangeAiReportStyle(style, displayed, sig)
                                },
                                onRegenerateAiReport = { displayed, sig ->
                                    viewModel.onRegenerateAiReport(displayed, sig)
                                },
                                onProceedDespiteLowRam = { displayed, sig ->
                                    viewModel.onProceedDespiteLowRam(displayed, sig)
                                },
                                onStopAiGeneration = { viewModel.onStopAiGeneration() },
                                onImportAiModel = { uri, displayed, sig ->
                                    viewModel.onImportAiModel(uri, displayed, sig)
                                },
                                onRemoveAiModel = { viewModel.onRemoveAiModel() },
                                onUnloadAiModel = { viewModel.onUnloadAiModel() },
                                onToggleAiEnabled = { viewModel.onToggleAiEnabled(it) },
                                onSelectAiInstructionPreset = { preset, displayed, sig ->
                                    viewModel.onSelectAiInstructionPreset(preset, displayed, sig)
                                },
                                onSaveAiInstructionPreset = { preset, displayed, sig ->
                                    viewModel.onSaveAiInstructionPreset(preset, displayed, sig)
                                },
                                onDeleteAiInstructionPreset = { presetId, displayed, sig ->
                                    viewModel.onDeleteAiInstructionPreset(presetId, displayed, sig)
                                },
                                lockManager = lockManager
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        licenseManager.recordActivityTime()
        lockManager.onAppForegrounded()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            viewModel.onUnloadAiModel()
            lockManager.onAppBackgrounded()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        viewModel.onTrimMemory(level)
    }

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {
        super.onLowMemory()
        viewModel.onUnloadAiModel()
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_PROCESS_TEXT) {
            val rawText = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            val cleanText = rawText?.trim()
            if (!cleanText.isNullOrBlank()) {
                if (!licenseManager.isLicenseActive()) {
                    pendingProcessText = cleanText
                } else if (lockManager.isLocked.value) {
                    pendingProcessText = cleanText
                } else {
                    viewModel.onProcessTextReceived(cleanText)
                }
            }
        }
    }
}
