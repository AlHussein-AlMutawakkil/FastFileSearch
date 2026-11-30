package com.example.fastfilesearch.ui.components

import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fastfilesearch.model.IndexedFileRecord
import com.example.fastfilesearch.model.RecordDetailData
import com.example.fastfilesearch.model.SearchFilter
import com.example.fastfilesearch.model.SearchResult
import com.example.fastfilesearch.ui.ColumnSortOrder
import com.example.fastfilesearch.ui.FileTypeHelper
import com.example.fastfilesearch.ui.FileTypeVisual
import com.example.fastfilesearch.ui.TableCellHelper
import com.example.fastfilesearch.ui.TableDimensions
import com.example.fastfilesearch.ui.TableLayoutCalculator
import com.example.fastfilesearch.ui.TableSortFilterHelper
import com.example.fastfilesearch.ui.TableSortFilterState
import com.example.fastfilesearch.ui.TextHighlighter
import com.example.fastfilesearch.ui.designsystem.AppDesignTokens
import com.example.fastfilesearch.ui.designsystem.LocalAppColors
import com.example.fastfilesearch.ui.selection.CellKey
import com.example.fastfilesearch.ui.selection.RowKey
import com.example.fastfilesearch.ui.selection.SelectedCellData
import com.example.fastfilesearch.ui.selection.SelectedRowData
import com.example.fastfilesearch.ui.selection.SelectionMode
import com.example.fastfilesearch.ui.selection.SelectionState

internal class ExcelTableThemeColors(
    val tableBg: Color,
    val rowAltBg: Color,
    val colHeaderBg: Color,
    val rowNumBg: Color,
    val gridBorderColor: Color,
    val headerBorderColor: Color,
    val headerTextColor: Color,
    val cellTextColor: Color,
    val matchBg: Color,
    val popupBg: Color,
    val sheetStripBg: Color
)

@Composable
internal fun rememberExcelTableColors(isDark: Boolean): ExcelTableThemeColors {
    return remember(isDark) {
        if (isDark) {
            ExcelTableThemeColors(
                tableBg = Color(0xFF131518),
                rowAltBg = Color(0xFF16191D),
                colHeaderBg = Color(0xFF1F2328),
                rowNumBg = Color(0xFF1B1E22),
                gridBorderColor = Color(0xFF2D3137),
                headerBorderColor = Color(0xFF33383F),
                headerTextColor = Color(0xFFB5B9BF),
                cellTextColor = Color(0xFFE4E7EB),
                matchBg = Color(0xFF28251C),
                popupBg = Color(0xFF202328),
                sheetStripBg = Color(0xFF181B1F)
            )
        } else {
            ExcelTableThemeColors(
                tableBg = Color(0xFFFFFFFF),
                rowAltBg = Color(0xFFF9FAFB),
                colHeaderBg = Color(0xFFF1F3F5),
                rowNumBg = Color(0xFFEDEDF0),
                gridBorderColor = Color(0xFFE2E4E8),
                headerBorderColor = Color(0xFFD0D3D9),
                headerTextColor = Color(0xFF495057),
                cellTextColor = Color(0xFF212529),
                matchBg = Color(0xFFFFF8E7),
                popupBg = Color(0xFFFFFFFF),
                sheetStripBg = Color(0xFFF1F3F5)
            )
        }
    }
}

data class ExcelCellDetailDialogInfo(
    val columnName: String,
    val rowNumber: String,
    val fullText: String,
    val query: String = ""
)

data class ExcelSheetTableData(
    val sheetName: String,
    val sheetResults: List<SearchResult>,
    val rawSortedResults: List<SearchResult>,
    val sheetHeaders: List<String>,
    val maxCols: Int,
    val sampleForLayout: List<Triple<String, List<String>, SearchResult>>,
    val sheetResetKey: String
)

data class ExcelSheetResolvedRows(
    val sortedResults: List<SearchResult>,
    val displayedResults: List<SearchResult>,
    val remainingRowsCount: Int
)

@Stable
class ExcelSheetUiState {
    var sortFilterState by mutableStateOf(TableSortFilterState())
    var customColumnWidths by mutableStateOf<Map<Int, Dp>>(emptyMap())
    var isExpandedAll by mutableStateOf(false)
    val hScroll: ScrollState = ScrollState(initial = 0)
    var openFilterColIdx by mutableStateOf<Int?>(null)
    var sheetMenuExpanded by mutableStateOf(false)
    var menuExpandedRowIndex by mutableStateOf<Int?>(null)
}

fun buildExcelSheetTables(group: FileResultGroup): List<ExcelSheetTableData> {
    val sheetGroups = group.results.groupBy { result ->
        result.sheetName ?: extractSheetAndRow(result.location).first
    }
    return sheetGroups.map { (sheetName, sheetResults) ->
        val rawSortedResults = sheetResults.sortedBy { res ->
            res.rowNumber ?: extractSheetAndRow(res.location).second.toIntOrNull() ?: 0
        }
        val sheetHeaders = rawSortedResults
            .firstOrNull { it.columnHeaders.isNotEmpty() }
            ?.columnHeaders
            ?: emptyList()
        val sampleForLayout = rawSortedResults.take(20).map { res ->
            val rowNum = res.rowNumber?.toString() ?: extractSheetAndRow(res.location).second
            val cells = TableCellHelper.splitIntoCells(res.snippet)
            Triple(rowNum, cells, res)
        }
        val maxCols = maxOf(
            sheetHeaders.size,
            rawSortedResults.maxOfOrNull { TableCellHelper.splitIntoCells(it.snippet).size } ?: 1
        ).coerceAtLeast(1)
        val sheetResetKey = "${group.fileUri}::${sheetName}::${rawSortedResults.firstOrNull()?.query.orEmpty()}"

        ExcelSheetTableData(
            sheetName = sheetName,
            sheetResults = sheetResults,
            rawSortedResults = rawSortedResults,
            sheetHeaders = sheetHeaders,
            maxCols = maxCols,
            sampleForLayout = sampleForLayout,
            sheetResetKey = sheetResetKey
        )
    }
}

fun resolveExcelSheetRows(
    sheetData: ExcelSheetTableData,
    sortFilterState: TableSortFilterState,
    showAllRows: Boolean,
    isExpandedAll: Boolean
): ExcelSheetResolvedRows {
    val sortedResults = TableSortFilterHelper.applyFilterAndSort(
        items = sheetData.rawSortedResults,
        state = sortFilterState
    ) { res -> TableCellHelper.splitIntoCells(res.snippet) }

    val displayedResults = if (showAllRows || isExpandedAll || sortedResults.size <= 20) {
        sortedResults
    } else {
        sortedResults.take(20)
    }
    val remainingRowsCount = (sortedResults.size - displayedResults.size).coerceAtLeast(0)
    return ExcelSheetResolvedRows(
        sortedResults = sortedResults,
        displayedResults = displayedResults,
        remainingRowsCount = remainingRowsCount
    )
}

@Composable
internal fun rememberExcelSheetBaseDimensions(
    sheetData: ExcelSheetTableData,
    totalWidth: Dp,
    stretchSingleColumn: Boolean
): TableDimensions {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val cellTextStyle = remember { TextStyle(fontSize = 13.sp) }
    val headerTextStyle = remember { TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold) }
    val rowNumTextStyle = remember {
        TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
    }

    return remember(
        sheetData.sampleForLayout,
        sheetData.sheetHeaders,
        sheetData.maxCols,
        totalWidth,
        stretchSingleColumn,
        density
    ) {
        TableLayoutCalculator.calculate(
            rowsData = sheetData.sampleForLayout,
            columnHeaders = sheetData.sheetHeaders,
            maxCols = sheetData.maxCols,
            totalContainerWidth = totalWidth,
            stretchSingleColumn = stretchSingleColumn,
            textMeasurer = textMeasurer,
            density = density,
            cellTextStyle = cellTextStyle,
            headerTextStyle = headerTextStyle,
            rowNumTextStyle = rowNumTextStyle
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OfficialExcelTableCard(
    group: FileResultGroup,
    onOpenFile: () -> Unit,
    isDark: Boolean = isSystemInDarkTheme(),
    stretchSingleColumn: Boolean = true,
    showAllRows: Boolean = true,
    verticalCopyFormat: Boolean = true,
    expandFullCellText: Boolean = true,
    onCopyRow: ((String) -> Unit)? = null,
    onViewRecord: ((RecordDetailData) -> Unit)? = null,
    selectionState: SelectionState = SelectionState(),
    onToggleRowSelection: ((SelectedRowData) -> Unit)? = null,
    onToggleCellSelection: ((SelectedCellData) -> Unit)? = null,
    onSelectFileRows: ((List<SelectedRowData>) -> Unit)? = null,
    onExportFileResults: ((List<SearchResult>, Boolean) -> Unit)? = null,
    fileRecord: IndexedFileRecord? = null,
    workspaceName: String? = null,
    searchFilter: SearchFilter = SearchFilter(),
    isExpanded: Boolean? = null,
    onToggleExpanded: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER")
    viewportBoundsProvider: (() -> Rect?)? = null,
    onClearSelection: (() -> Unit)? = null
) {
    val visual = remember(group.fileName) { FileTypeHelper.getVisual(group.fileName) }
    val colors = rememberExcelTableColors(isDark)
    val sheetTables = remember(group.results) { buildExcelSheetTables(group) }

    var selectedCellInfo by remember { mutableStateOf<ExcelCellDetailDialogInfo?>(null) }
    var localExpanded by remember { mutableStateOf(true) }
    val isCardExpanded = isExpanded ?: localExpanded
    val toggleExpanded: () -> Unit = {
        if (onToggleExpanded != null) {
            onToggleExpanded()
        } else {
            localExpanded = !localExpanded
        }
    }
    var showFileDetailsDialog by remember { mutableStateOf(false) }
    var showExportChoiceDialog by remember { mutableStateOf(false) }

    if (showFileDetailsDialog) {
        FileDetailsDialog(
            fileName = group.fileName,
            matchesCount = group.results.size,
            fileRecord = fileRecord,
            workspaceName = workspaceName,
            onOpenFile = onOpenFile,
            onDismissRequest = { showFileDetailsDialog = false }
        )
    }

    if (showExportChoiceDialog) {
        FileExportChoiceDialog(
            fileName = group.fileName,
            onDismissRequest = { showExportChoiceDialog = false },
            onSaveToDevice = { onExportFileResults?.invoke(group.results, true) },
            onShareFile = { onExportFileResults?.invoke(group.results, false) }
        )
    }

    selectedCellInfo?.let { info ->
        UnifiedTextDetailDialog(
            info = TextDetailInfo(
                title = info.columnName,
                subtitle = "صف ${info.rowNumber}",
                text = info.fullText,
                query = info.query,
                searchFilter = searchFilter
            ),
            onDismissRequest = { selectedCellInfo = null },
            isDark = isDark
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.tableBg)
    ) {
        ExcelFileTopBar(
            fileName = group.fileName,
            matchesCount = group.results.size,
            visual = visual,
            isDark = isDark,
            isExpanded = isCardExpanded,
            colors = colors,
            onToggleExpanded = toggleExpanded,
            onOpenFile = onOpenFile,
            onExportToExcel = { showExportChoiceDialog = true },
            onShowDetails = { showFileDetailsDialog = true }
        )

        AnimatedVisibility(
            visible = isCardExpanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                sheetTables.forEach { sheetData ->
                    key(sheetData.sheetResetKey) {
                        val sheetState = remember(sheetData.sheetResetKey) { ExcelSheetUiState() }
                        val resolved = remember(
                            sheetData,
                            sheetState.sortFilterState,
                            showAllRows,
                            sheetState.isExpandedAll
                        ) {
                            resolveExcelSheetRows(
                                sheetData = sheetData,
                                sortFilterState = sheetState.sortFilterState,
                                showAllRows = showAllRows,
                                isExpandedAll = sheetState.isExpandedAll
                            )
                        }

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
                                    onClearSelection?.invoke()
                                },
                                onDismiss = { sheetState.openFilterColIdx = null }
                            )
                        }

                        if (sheetTables.size > 1 || sheetData.sheetName != "ورقة 1") {
                            ExcelSheetStrip(
                                sheetName = sheetData.sheetName,
                                visual = visual,
                                colors = colors
                            )
                        }

                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            val baseDims = rememberExcelSheetBaseDimensions(
                                sheetData = sheetData,
                                totalWidth = maxWidth,
                                stretchSingleColumn = stretchSingleColumn
                            )
                            val dims = remember(baseDims, sheetState.customColumnWidths) {
                                TableLayoutCalculator.applyCustomColumnWidths(baseDims, sheetState.customColumnWidths)
                            }

                            Column(modifier = Modifier.fillMaxWidth()) {
                                ExcelTableColumnHeaderRow(
                                    group = group,
                                    sheetData = sheetData,
                                    displayedResults = resolved.displayedResults,
                                    sortedResults = resolved.sortedResults,
                                    dims = dims,
                                    visual = visual,
                                    colors = colors,
                                    sheetState = sheetState,
                                    verticalCopyFormat = verticalCopyFormat,
                                    onCopyRow = onCopyRow,
                                    onSelectFileRows = onSelectFileRows
                                )

                                if (resolved.displayedResults.isEmpty() && sheetState.sortFilterState.hasActiveConstraints()) {
                                    ExcelTableEmptyFilterBanner(
                                        visual = visual,
                                        colors = colors,
                                        onResetFilter = {
                                            sheetState.sortFilterState = TableSortFilterState()
                                            onClearSelection?.invoke()
                                        }
                                    )
                                }

                                resolved.displayedResults.forEachIndexed { index, result ->
                                    ExcelTableDataRow(
                                        group = group,
                                        sheetName = sheetData.sheetName,
                                        sheetHeaders = sheetData.sheetHeaders,
                                        maxCols = sheetData.maxCols,
                                        rowIndex = index,
                                        result = result,
                                        dims = dims,
                                        colors = colors,
                                        isDark = isDark,
                                        hScroll = sheetState.hScroll,
                                        verticalCopyFormat = verticalCopyFormat,
                                        expandFullCellText = expandFullCellText,
                                        selectionState = selectionState,
                                        searchFilter = searchFilter,
                                        isMenuExpanded = sheetState.menuExpandedRowIndex == index,
                                        onOpenRowMenu = { sheetState.menuExpandedRowIndex = index },
                                        onDismissRowMenu = { sheetState.menuExpandedRowIndex = null },
                                        onCopyRow = onCopyRow,
                                        onViewRecord = onViewRecord,
                                        onToggleRowSelection = onToggleRowSelection,
                                        onToggleCellSelection = onToggleCellSelection,
                                        onCellDetailClick = { selectedCellInfo = it }
                                    )
                                }
                            }
                        }

                        ExcelTableSheetFooter(
                            showExpandMore = !showAllRows && resolved.remainingRowsCount > 0,
                            remainingRowsCount = resolved.remainingRowsCount,
                            colors = colors,
                            onExpandMore = { sheetState.isExpandedAll = true }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ExcelFileTopBar(
    fileName: String,
    matchesCount: Int,
    visual: FileTypeVisual,
    isDark: Boolean,
    isExpanded: Boolean,
    colors: ExcelTableThemeColors,
    onToggleExpanded: () -> Unit,
    onOpenFile: () -> Unit,
    onExportToExcel: () -> Unit,
    onShowDetails: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var showHeaderMenu by remember { mutableStateOf(false) }

    val topBarBg = remember(visual.color, isDark) {
        if (isDark) visual.color.copy(alpha = 0.16f) else visual.color.copy(alpha = 0.10f)
    }
    val topBarTextColor = if (isDark) Color(0xFFE4E7EB) else Color(0xFF1F2937)
    val arrowRotation by animateFloatAsState(
        targetValue = if (isExpanded) 0f else 180f,
        label = "cardExpandArrow"
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.tableBg)
                    .background(topBarBg)
                    .combinedClickable(
                        onClick = onToggleExpanded,
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            showHeaderMenu = true
                        }
                    )
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = visual.icon,
                    contentDescription = visual.typeName,
                    tint = visual.color,
                    modifier = Modifier.size(24.dp)
                )

                Spacer(modifier = Modifier.width(10.dp))

                Text(
                    text = fileName,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = topBarTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(visual.color.copy(alpha = if (isDark) 0.22f else 0.16f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "$matchesCount",
                        color = if (isDark) Color(0xFFE4E7EB) else visual.color,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Icon(
                    imageVector = Icons.Outlined.KeyboardArrowDown,
                    contentDescription = if (isExpanded) "طيّ البطاقة" else "فتح البطاقة",
                    tint = if (isDark) Color(0xFF8E8E93) else Color(0xFF86868B),
                    modifier = Modifier
                        .size(19.dp)
                        .rotate(arrowRotation)
                )
            }

            FileHeaderActionMenu(
                expanded = showHeaderMenu,
                onDismissRequest = { showHeaderMenu = false },
                onOpenFile = onOpenFile,
                onExportToExcel = onExportToExcel,
                onShowDetails = onShowDetails
            )
        }

        if (isExpanded) {
            HorizontalDivider(color = colors.gridBorderColor, thickness = 1.dp)
        }
    }
}

@Composable
internal fun ExcelSheetStrip(
    sheetName: String,
    visual: FileTypeVisual,
    colors: ExcelTableThemeColors
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.sheetStripBg)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(visual.color)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = sheetName,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = colors.headerTextColor
            )
        }
        HorizontalDivider(color = colors.gridBorderColor, thickness = 0.5.dp)
    }
}

@Composable
internal fun ExcelTableColumnHeaderRow(
    group: FileResultGroup,
    sheetData: ExcelSheetTableData,
    displayedResults: List<SearchResult>,
    sortedResults: List<SearchResult>,
    dims: TableDimensions,
    visual: FileTypeVisual,
    colors: ExcelTableThemeColors,
    sheetState: ExcelSheetUiState,
    verticalCopyFormat: Boolean,
    onCopyRow: ((String) -> Unit)?,
    onSelectFileRows: ((List<SelectedRowData>) -> Unit)?
) {
    val clipboardManager = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    val latestDisplayedResults by rememberUpdatedState(displayedResults)
    val latestSortedResults by rememberUpdatedState(sortedResults)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.colHeaderBg)
            .horizontalScroll(sheetState.hScroll)
    ) {
        Row(
            modifier = Modifier
                .width(dims.totalTableWidth)
                .defaultMinSize(minHeight = 40.dp)
                .height(IntrinsicSize.Min)
                .background(colors.colHeaderBg),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Corner options cell
            Box(
                modifier = Modifier
                    .width(dims.rowNumWidth)
                    .fillMaxHeight()
                    .defaultMinSize(minHeight = 40.dp)
                    .border(0.5.dp, colors.headerBorderColor)
                    .background(colors.colHeaderBg)
                    .clickable { sheetState.sheetMenuExpanded = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Menu,
                    contentDescription = "خيارات الورقة",
                    tint = colors.headerTextColor,
                    modifier = Modifier.size(16.dp)
                )

                DropdownMenu(
                    expanded = sheetState.sheetMenuExpanded,
                    onDismissRequest = { sheetState.sheetMenuExpanded = false },
                    modifier = Modifier
                        .background(colors.popupBg)
                        .border(0.5.dp, colors.gridBorderColor, RoundedCornerShape(8.dp))
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "نسخ جميع الصفوف",
                                color = colors.cellTextColor,
                                fontSize = 13.sp
                            )
                        },
                        onClick = {
                            sheetState.sheetMenuExpanded = false
                            val allText = formatSheetRowsText(
                                results = latestDisplayedResults,
                                headers = sheetData.sheetHeaders,
                                vertical = verticalCopyFormat
                            )
                            if (onCopyRow != null) {
                                onCopyRow(allText)
                            } else {
                                clipboardManager.setText(AnnotatedString(allText))
                            }
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = null,
                                tint = colors.headerTextColor,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )

                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "تحديد الكل",
                                color = colors.cellTextColor,
                                fontSize = 13.sp
                            )
                        },
                        onClick = {
                            sheetState.sheetMenuExpanded = false
                            val currentSorted = latestSortedResults
                            val targetResults = if (currentSorted.isNotEmpty()) currentSorted else sheetData.sheetResults
                            val fileRows = TableCellHelper.buildSelectableRowsForFile(
                                fileUri = group.fileUri,
                                fileName = group.fileName,
                                isDocument = false,
                                results = targetResults
                            )
                            onSelectFileRows?.invoke(fileRows)
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.SelectAll,
                                contentDescription = null,
                                tint = colors.headerTextColor,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }
            }

            // Sortable/Filterable & Resizable Column Headers (no default arrow; icon only when sort/filter is active)
            for (colIndex in 0 until sheetData.maxCols) {
                key(colIndex) {
                    val colW = dims.columnWidths.getOrElse(colIndex) { 110.dp }
                    val currentColW by rememberUpdatedState(colW)
                    val colTitle = sheetData.sheetHeaders.getOrNull(colIndex)?.takeIf { it.isNotBlank() }
                        ?: "عمود ${colIndex + 1}"
                    val colSortOrder = sheetState.sortFilterState.getColumnSortOrder(colIndex)
                    val isColFiltered = sheetState.sortFilterState.isColumnFiltered(colIndex)
                    val isColActive = colSortOrder != ColumnSortOrder.NONE || isColFiltered
                    var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

                    Box(
                        modifier = Modifier
                            .width(colW)
                            .fillMaxHeight()
                            .defaultMinSize(minHeight = 40.dp)
                            .border(0.5.dp, colors.headerBorderColor)
                            .background(colors.colHeaderBg)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(start = 6.dp, end = 12.dp)
                                .clickable { sheetState.openFilterColIdx = colIndex }
                                .padding(vertical = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = colTitle,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 17.sp,
                                    color = if (isColActive) visual.color else colors.headerTextColor,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.weight(1f, fill = false)
                                )

                                if (isColFiltered) {
                                    Icon(
                                        imageVector = Icons.Default.FilterList,
                                        contentDescription = "تصفية مفعّلة",
                                        tint = visual.color,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }

                                if (colSortOrder == ColumnSortOrder.ASCENDING || colSortOrder == ColumnSortOrder.DESCENDING) {
                                    Icon(
                                        imageVector = if (colSortOrder == ColumnSortOrder.ASCENDING) {
                                            Icons.Outlined.ArrowUpward
                                        } else {
                                            Icons.Outlined.ArrowDownward
                                        },
                                        contentDescription = if (colSortOrder == ColumnSortOrder.ASCENDING) {
                                            "فرز تصاعدي"
                                        } else {
                                            "فرز تنازلي"
                                        },
                                        tint = visual.color,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }

                        // Touch-friendly trailing resize handle + double-tap reset
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight()
                                .width(16.dp)
                                .onGloballyPositioned { handleCoords = it }
                                .pointerInput(colIndex) {
                                    detectTapGestures(
                                        onDoubleTap = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            sheetState.customColumnWidths = sheetState.customColumnWidths - colIndex
                                        }
                                    )
                                }
                                .pointerInput(colIndex, isRtl) {
                                    var dragStartRootX = 0f
                                    var dragStartWidth = currentColW
                                    detectHorizontalDragGestures(
                                        onDragStart = { downOffset ->
                                            dragStartWidth = currentColW
                                            val coords = handleCoords
                                            dragStartRootX = if (coords != null && coords.isAttached) {
                                                coords.localToRoot(downOffset).x
                                            } else {
                                                downOffset.x
                                            }
                                        },
                                        onHorizontalDrag = { change, dragAmount ->
                                            change.consume()
                                            val coords = handleCoords
                                            val newWidth = if (coords != null && coords.isAttached) {
                                                val currentRootX = coords.localToRoot(change.position).x
                                                val deltaPx = currentRootX - dragStartRootX
                                                val deltaDp = with(density) { deltaPx.toDp() }
                                                TableLayoutCalculator.applyColumnResizeDelta(
                                                    currentWidth = dragStartWidth,
                                                    dragDeltaDp = deltaDp,
                                                    isRtl = isRtl
                                                )
                                            } else {
                                                val deltaDp = with(density) { dragAmount.toDp() }
                                                val baseW = sheetState.customColumnWidths[colIndex] ?: currentColW
                                                TableLayoutCalculator.applyColumnResizeDelta(
                                                    currentWidth = baseW,
                                                    dragDeltaDp = deltaDp,
                                                    isRtl = isRtl
                                                )
                                            }
                                            sheetState.customColumnWidths = sheetState.customColumnWidths + (colIndex to newWidth)
                                        }
                                    )
                                },
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(end = 2.dp)
                                    .width(2.dp)
                                    .height(16.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (sheetState.customColumnWidths.containsKey(colIndex)) {
                                            visual.color.copy(alpha = 0.7f)
                                        } else {
                                            colors.headerBorderColor.copy(alpha = 0.75f)
                                        }
                                    )
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ExcelTableEmptyFilterBanner(
    visual: FileTypeVisual,
    colors: ExcelTableThemeColors,
    onResetFilter: () -> Unit
) {
    val appColors = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.rowAltBg)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "لا توجد صفوف مطابقة لعامل التصفية الحالي.",
            fontSize = 12.5.sp,
            color = appColors.textSecondary
        )
        Text(
            text = "إلغاء عامل التصفية",
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            color = visual.color,
            modifier = Modifier.clickable(onClick = onResetFilter)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ExcelTableDataRow(
    group: FileResultGroup,
    sheetName: String,
    sheetHeaders: List<String>,
    maxCols: Int,
    rowIndex: Int,
    result: SearchResult,
    dims: TableDimensions,
    colors: ExcelTableThemeColors,
    isDark: Boolean,
    hScroll: ScrollState,
    verticalCopyFormat: Boolean,
    expandFullCellText: Boolean,
    selectionState: SelectionState,
    searchFilter: SearchFilter,
    isMenuExpanded: Boolean,
    onOpenRowMenu: () -> Unit,
    onDismissRowMenu: () -> Unit,
    onCopyRow: ((String) -> Unit)?,
    onViewRecord: ((RecordDetailData) -> Unit)?,
    onToggleRowSelection: ((SelectedRowData) -> Unit)?,
    onToggleCellSelection: ((SelectedCellData) -> Unit)?,
    onCellDetailClick: (ExcelCellDetailDialogInfo) -> Unit,
    isHighlightedFromCitation: Boolean = false
) {
    val appColors = LocalAppColors.current
    val highlightBg = if (isDark) Color(0xFF3D351A) else Color(0xFFFFECB3)
    val highlightFg = if (isDark) Color(0xFFFFE082) else Color(0xFF332600)

    val rowNum = remember(result.rowNumber, result.location) {
        result.rowNumber?.toString() ?: extractSheetAndRow(result.location).second
    }
    val cells = remember(result.snippet) { TableCellHelper.splitIntoCells(result.snippet) }

    val rowKey = remember(group.fileUri, sheetName, rowIndex) {
        RowKey(fileUri = group.fileUri, sheetName = sheetName, rowIndex = rowIndex)
    }
    val isRowSelected = selectionState.isRowSelected(rowKey)
    val rowData = remember(rowKey, group.fileName, sheetName, rowNum, cells, sheetHeaders) {
        SelectedRowData(
            key = rowKey,
            fileName = group.fileName,
            sheetName = sheetName,
            rowNumber = rowNum,
            cells = cells,
            headers = sheetHeaders,
            isDocument = false
        )
    }

    val isEven = rowIndex % 2 == 0
    val rowBg = if (isRowSelected) {
        appColors.textPrimary.copy(alpha = 0.08f)
    } else if (isHighlightedFromCitation) {
        if (isDark) Color(0xFF332D1B) else Color(0xFFFFF4D1)
    } else if (isEven) {
        colors.tableBg
    } else {
        colors.rowAltBg
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.tableBg)
            .horizontalScroll(hScroll)
    ) {
        Row(
            modifier = Modifier
                .width(dims.totalTableWidth)
                .background(rowBg)
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ExcelRowNumberCell(
                rowNum = rowNum,
                rowWidth = dims.rowNumWidth,
                isRowSelected = isRowSelected,
                colors = colors,
                group = group,
                sheetName = sheetName,
                sheetHeaders = sheetHeaders,
                cells = cells,
                result = result,
                rowData = rowData,
                verticalCopyFormat = verticalCopyFormat,
                selectionMode = selectionState.mode,
                searchFilter = searchFilter,
                isMenuExpanded = isMenuExpanded,
                onOpenRowMenu = onOpenRowMenu,
                onDismissRowMenu = onDismissRowMenu,
                onCopyRow = onCopyRow,
                onViewRecord = onViewRecord,
                onToggleRowSelection = onToggleRowSelection
            )

            for (colIndex in 0 until maxCols) {
                val cellText = cells.getOrNull(colIndex) ?: ""
                val colW = dims.columnWidths.getOrElse(colIndex) { 110.dp }
                val colTitle = sheetHeaders.getOrNull(colIndex)?.takeIf { it.isNotBlank() }
                    ?: "عمود ${colIndex + 1}"
                val cellKey = remember(group.fileUri, sheetName, rowIndex, colIndex) {
                    CellKey(fileUri = group.fileUri, sheetName = sheetName, rowIndex = rowIndex, colIndex = colIndex)
                }

                ExcelTableDataCell(
                    cellKey = cellKey,
                    cellText = cellText,
                    colWidth = colW,
                    colTitle = colTitle,
                    rowNum = rowNum,
                    fileName = group.fileName,
                    sheetName = sheetName,
                    query = result.query,
                    maxCols = maxCols,
                    colors = colors,
                    isDark = isDark,
                    highlightBg = highlightBg,
                    highlightFg = highlightFg,
                    expandFullCellText = expandFullCellText,
                    selectionState = selectionState,
                    searchFilter = searchFilter,
                    onToggleCellSelection = onToggleCellSelection,
                    onCellDetailClick = onCellDetailClick
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExcelRowNumberCell(
    rowNum: String,
    rowWidth: Dp,
    isRowSelected: Boolean,
    colors: ExcelTableThemeColors,
    group: FileResultGroup,
    sheetName: String,
    sheetHeaders: List<String>,
    cells: List<String>,
    result: SearchResult,
    rowData: SelectedRowData,
    verticalCopyFormat: Boolean,
    selectionMode: SelectionMode,
    searchFilter: SearchFilter,
    isMenuExpanded: Boolean,
    onOpenRowMenu: () -> Unit,
    onDismissRowMenu: () -> Unit,
    onCopyRow: ((String) -> Unit)?,
    onViewRecord: ((RecordDetailData) -> Unit)?,
    onToggleRowSelection: ((SelectedRowData) -> Unit)?
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val appColors = LocalAppColors.current

    val rowNumCellBg = if (isRowSelected) appColors.controlActiveBackground else colors.rowNumBg
    val rowNumCellFg = if (isRowSelected) appColors.controlActiveContent else colors.headerTextColor

    Box(
        modifier = Modifier
            .width(rowWidth)
            .fillMaxHeight()
            .defaultMinSize(minHeight = 42.dp)
            .border(0.5.dp, colors.headerBorderColor)
            .background(rowNumCellBg)
            .combinedClickable(
                onClick = {
                    if (selectionMode == SelectionMode.ROWS) {
                        onToggleRowSelection?.invoke(rowData)
                    } else {
                        onOpenRowMenu()
                    }
                },
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onToggleRowSelection?.invoke(rowData)
                }
            )
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = rowNum,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = rowNumCellFg,
            fontFamily = FontFamily.Monospace
        )

        DropdownMenu(
            expanded = isMenuExpanded,
            onDismissRequest = onDismissRowMenu,
            modifier = Modifier
                .background(appColors.elevatedSurface)
                .border(
                    AppDesignTokens.DividerThickness,
                    appColors.divider,
                    RoundedCornerShape(AppDesignTokens.MenuCornerRadius)
                )
        ) {
            val formattedRow = remember(cells, sheetHeaders, verticalCopyFormat) {
                formatRowText(cells, sheetHeaders, vertical = verticalCopyFormat)
            }

            DropdownMenuItem(
                text = { Text("عرض", color = appColors.textPrimary, fontSize = 14.sp) },
                onClick = {
                    onDismissRowMenu()
                    onViewRecord?.invoke(
                        RecordDetailData(
                            fileName = group.fileName,
                            sheetName = sheetName,
                            rowNumber = rowNum,
                            cells = cells,
                            headers = sheetHeaders,
                            query = result.query,
                            searchFilter = searchFilter
                        )
                    )
                },
                leadingIcon = {
                    Icon(Icons.Outlined.Visibility, "عرض", tint = appColors.textSecondary, modifier = Modifier.size(18.dp))
                }
            )

            DropdownMenuItem(
                text = { Text("نسخ", color = appColors.textPrimary, fontSize = 14.sp) },
                onClick = {
                    onDismissRowMenu()
                    if (onCopyRow != null) {
                        onCopyRow(formattedRow)
                    } else {
                        clipboardManager.setText(AnnotatedString(formattedRow))
                    }
                },
                leadingIcon = {
                    Icon(Icons.Outlined.ContentCopy, "نسخ", tint = appColors.textSecondary, modifier = Modifier.size(18.dp))
                }
            )

            DropdownMenuItem(
                text = { Text("مشاركة", color = appColors.textPrimary, fontSize = 14.sp) },
                onClick = {
                    onDismissRowMenu()
                    shareRowText(context, formattedRow)
                },
                leadingIcon = {
                    Icon(Icons.Outlined.Share, "مشاركة", tint = appColors.textSecondary, modifier = Modifier.size(18.dp))
                }
            )

            DropdownMenuItem(
                text = { Text("تحديد", color = appColors.textPrimary, fontSize = 14.sp) },
                onClick = {
                    onDismissRowMenu()
                    onToggleRowSelection?.invoke(rowData)
                },
                leadingIcon = {
                    Icon(Icons.Outlined.CheckCircle, "تحديد", tint = appColors.textSecondary, modifier = Modifier.size(18.dp))
                }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExcelTableDataCell(
    cellKey: CellKey,
    cellText: String,
    colWidth: Dp,
    colTitle: String,
    rowNum: String,
    fileName: String,
    sheetName: String,
    query: String,
    maxCols: Int,
    colors: ExcelTableThemeColors,
    isDark: Boolean,
    highlightBg: Color,
    highlightFg: Color,
    expandFullCellText: Boolean,
    selectionState: SelectionState,
    searchFilter: SearchFilter,
    onToggleCellSelection: ((SelectedCellData) -> Unit)?,
    onCellDetailClick: (ExcelCellDetailDialogInfo) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val appColors = LocalAppColors.current

    val isCellSelected = selectionState.isCellSelected(cellKey)
    val cellData = remember(cellKey, fileName, sheetName, rowNum, colTitle, cellText) {
        SelectedCellData(
            key = cellKey,
            fileName = fileName,
            sheetName = sheetName,
            rowNumber = rowNum,
            columnName = colTitle,
            value = cellText
        )
    }

    val isMatch = remember(cellText, query) {
        TableCellHelper.isCellMatching(cellText, query)
    }

    val cellBg = if (isCellSelected) {
        appColors.textPrimary.copy(alpha = 0.14f)
    } else if (isMatch) {
        colors.matchBg
    } else {
        Color.Transparent
    }

    val cellBorderModifier = if (isCellSelected) {
        Modifier.border(1.5.dp, appColors.textPrimary)
    } else {
        Modifier.border(0.5.dp, colors.gridBorderColor)
    }

    val isLong = cellText.length > 22 || maxCols == 1
    val contentAlignment = if (isLong) Alignment.CenterStart else Alignment.Center
    val textAlign = if (isLong) TextAlign.Start else TextAlign.Center

    Box(
        modifier = Modifier
            .width(colWidth)
            .fillMaxHeight()
            .defaultMinSize(minHeight = 42.dp)
            .then(cellBorderModifier)
            .background(cellBg)
            .combinedClickable(
                onClick = {
                    if (selectionState.mode == SelectionMode.CELLS) {
                        if (cellText.isNotBlank()) {
                            onToggleCellSelection?.invoke(cellData)
                        }
                    } else if (cellText.isNotBlank()) {
                        onCellDetailClick(
                            ExcelCellDetailDialogInfo(
                                columnName = colTitle,
                                rowNumber = rowNum,
                                fullText = cellText,
                                query = query
                            )
                        )
                    }
                },
                onLongClick = {
                    if (cellText.isNotBlank()) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggleCellSelection?.invoke(cellData)
                    }
                }
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = contentAlignment
    ) {
        if (cellText.isNotEmpty()) {
            val highlightedText = remember(cellText, query, isDark, searchFilter) {
                TextHighlighter.highlight(
                    text = cellText,
                    query = query,
                    method = searchFilter.method,
                    ignoreDiacritics = searchFilter.ignoreDiacritics,
                    highlightColor = highlightBg,
                    highlightTextColor = highlightFg
                )
            }

            Text(
                text = highlightedText,
                fontSize = 13.sp,
                color = colors.cellTextColor,
                maxLines = if (expandFullCellText) Int.MAX_VALUE else 4,
                overflow = if (expandFullCellText) TextOverflow.Clip else TextOverflow.Ellipsis,
                textAlign = textAlign,
                lineHeight = 18.sp
            )
        }
    }
}

@Composable
internal fun ExcelTableSheetFooter(
    showExpandMore: Boolean,
    remainingRowsCount: Int,
    colors: ExcelTableThemeColors,
    onExpandMore: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (showExpandMore && remainingRowsCount > 0) {
            TextButton(
                onClick = onExpandMore,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.rowAltBg)
                    .padding(vertical = 4.dp)
            ) {
                Text(
                    text = "عرض المزيد (+$remainingRowsCount صف)",
                    color = Color(0xFF64B5F6),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        HorizontalDivider(color = colors.gridBorderColor, thickness = 1.dp)
    }
}

private fun shareRowText(context: Context, text: String) {
    try {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            putExtra(Intent.EXTRA_TEXT, text)
            type = "text/plain"
        }
        val shareIntent = Intent.createChooser(sendIntent, "مشاركة بيانات الصف")
        context.startActivity(shareIntent)
    } catch (_: Exception) {}
}

private fun formatSheetRowsText(
    results: List<SearchResult>,
    headers: List<String>,
    vertical: Boolean
): String {
    val delimiter = if (vertical) "\n----------------------------------------\n" else "\n"
    return results.joinToString(delimiter) { res ->
        val rowNum = res.rowNumber?.toString() ?: extractSheetAndRow(res.location).second
        val cells = TableCellHelper.splitIntoCells(res.snippet)
        val body = formatRowText(cells, headers, vertical = vertical)
        if (vertical) "صف $rowNum:\n$body" else "صف $rowNum: $body"
    }
}

private fun formatRowText(cells: List<String>, headers: List<String>, vertical: Boolean): String {
    val pairs = cells.mapIndexedNotNull { index, cell ->
        if (cell.isNotBlank()) {
            val colName = headers.getOrNull(index)?.takeIf { it.isNotBlank() } ?: "عمود ${index + 1}"
            "$colName: $cell"
        } else null
    }

    val delimiter = if (vertical) "\n" else " - "
    return if (pairs.isNotEmpty()) {
        pairs.joinToString(delimiter)
    } else {
        cells.filter { it.isNotBlank() }.joinToString(delimiter)
    }
}

private fun extractSheetAndRow(location: String): Pair<String, String> {
    var sheet = "ورقة 1"
    var row = "1"

    if (location.contains("ورقة:")) {
        val parts = location.split("،")
        sheet = parts.getOrNull(0)?.substringAfter("ورقة:")?.trim() ?: "ورقة 1"
        row = parts.getOrNull(1)?.replace("صف:", "")?.replace("صف", "")?.trim() ?: "1"
    } else if (location.contains("سطر")) {
        sheet = "بيانات جدولية"
        row = location.replace("سطر", "").replace(":", "").trim()
    } else {
        row = location.filter { it.isDigit() }.ifEmpty { "1" }
    }

    return Pair(sheet, row)
}
