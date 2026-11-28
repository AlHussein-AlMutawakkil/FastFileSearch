package com.example.fastfilesearch.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FilterAltOff
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.fastfilesearch.model.SearchResult
import com.example.fastfilesearch.ui.ColumnSortOrder
import com.example.fastfilesearch.ui.ColumnTextFilter
import com.example.fastfilesearch.ui.TableCellHelper
import com.example.fastfilesearch.ui.TableSortFilterHelper
import com.example.fastfilesearch.ui.TableSortFilterState
import com.example.fastfilesearch.ui.TextFilterOperator
import com.example.fastfilesearch.ui.designsystem.AppDesignTokens
import com.example.fastfilesearch.ui.designsystem.AppPrimaryButton
import com.example.fastfilesearch.ui.designsystem.LocalAppColors
import com.example.fastfilesearch.util.ArabicNormalizer

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColumnSortFilterDialog(
    colIndex: Int,
    colTitle: String,
    rawResults: List<SearchResult>,
    sortFilterState: TableSortFilterState,
    accentColor: Color,
    onApplyState: (TableSortFilterState) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalAppColors.current
    val currentSortOrder = sortFilterState.getColumnSortOrder(colIndex)
    val isColFiltered = sortFilterState.isColumnFiltered(colIndex)
    val canClearColumn = currentSortOrder != ColumnSortOrder.NONE || isColFiltered
    val currentTextFilter = sortFilterState.textFilters[colIndex]

    val uniqueValues = remember(rawResults, colIndex, sortFilterState.activeFilters, sortFilterState.textFilters) {
        TableSortFilterHelper.extractUniqueColumnValues(
            items = rawResults,
            colIndex = colIndex,
            state = sortFilterState
        ) { res -> TableCellHelper.splitIntoCells(res.snippet) }
    }
    val allUniqueSet = remember(uniqueValues) { uniqueValues.toSet() }

    var searchText by remember(colIndex, uniqueValues) { mutableStateOf("") }
    var draftSelected by remember(colIndex, uniqueValues, sortFilterState.activeFilters) {
        mutableStateOf(
            sortFilterState.activeFilters[colIndex]?.intersect(allUniqueSet) ?: allUniqueSet
        )
    }
    var showTextConditionEditor by remember(colIndex) { mutableStateOf(currentTextFilter != null) }
    var selectedTextOp by remember(colIndex, currentTextFilter) {
        mutableStateOf(currentTextFilter?.operator ?: TextFilterOperator.CONTAINS)
    }
    var textConditionQuery by remember(colIndex, currentTextFilter) {
        mutableStateOf(currentTextFilter?.query.orEmpty())
    }

    val visibleValues = remember(uniqueValues, searchText) {
        val q = searchText.trim()
        if (q.isEmpty()) {
            uniqueValues
        } else {
            val normQ = ArabicNormalizer.normalize(q)
            uniqueValues.filter { valKey ->
                val label = TableSortFilterHelper.formatValueLabel(valKey)
                label.contains(q, ignoreCase = true) ||
                    ArabicNormalizer.normalize(label).contains(normQ)
            }
        }
    }
    val visibleSet = remember(visibleValues) { visibleValues.toSet() }
    val allVisibleSelected = visibleValues.isNotEmpty() && visibleValues.all { it in draftSelected }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .widthIn(max = 380.dp)
                    .clip(RoundedCornerShape(AppDesignTokens.MenuCornerRadius))
                    .background(colors.cardBackground)
                    .border(
                        AppDesignTokens.DividerThickness,
                        colors.divider,
                        RoundedCornerShape(AppDesignTokens.MenuCornerRadius)
                    )
                    .padding(16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = colTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SortActionButton(
                            label = "فرز تصاعدي",
                            selected = currentSortOrder == ColumnSortOrder.ASCENDING,
                            accentColor = accentColor,
                            icon = Icons.Outlined.ArrowUpward,
                            modifier = Modifier.weight(1f),
                            onClick = { onApplyState(sortFilterState.withSort(colIndex, ColumnSortOrder.ASCENDING)) }
                        )
                        SortActionButton(
                            label = "فرز تنازلي",
                            selected = currentSortOrder == ColumnSortOrder.DESCENDING,
                            accentColor = accentColor,
                            icon = Icons.Outlined.ArrowDownward,
                            modifier = Modifier.weight(1f),
                            onClick = { onApplyState(sortFilterState.withSort(colIndex, ColumnSortOrder.DESCENDING)) }
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = canClearColumn) {
                                onApplyState(sortFilterState.clearColumn(colIndex))
                            }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FilterAltOff,
                            contentDescription = null,
                            tint = if (canClearColumn) colors.textPrimary else colors.textSecondary.copy(alpha = 0.45f),
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "إلغاء التصفية من \"$colTitle\"",
                            fontSize = 13.sp,
                            color = if (canClearColumn) colors.textPrimary else colors.textSecondary.copy(alpha = 0.45f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    HorizontalDivider(color = colors.divider, thickness = AppDesignTokens.DividerThickness)

                    // Text Condition Filter Accordion
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showTextConditionEditor = !showTextConditionEditor }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "عوامل تصفية النصوص",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (currentTextFilter != null) accentColor else colors.textPrimary
                        )
                        Icon(
                            imageVector = if (showTextConditionEditor) {
                                Icons.Outlined.KeyboardArrowDown
                            } else {
                                Icons.AutoMirrored.Outlined.KeyboardArrowLeft
                            },
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    if (showTextConditionEditor) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.subCardBackground)
                                .border(AppDesignTokens.DividerThickness, colors.divider, RoundedCornerShape(10.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                TextFilterOperator.entries.forEach { op ->
                                    val selectedOp = selectedTextOp == op
                                    Text(
                                        text = op.label,
                                        fontSize = 12.sp,
                                        fontWeight = if (selectedOp) FontWeight.Bold else FontWeight.Normal,
                                        color = if (selectedOp) colors.controlActiveContent else colors.textPrimary,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (selectedOp) colors.controlActiveBackground else colors.cardBackground)
                                            .clickable { selectedTextOp = op }
                                            .padding(horizontal = 8.dp, vertical = 5.dp)
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(colors.cardBackground)
                                    .border(AppDesignTokens.DividerThickness, colors.divider, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                BasicTextField(
                                    value = textConditionQuery,
                                    onValueChange = { textConditionQuery = it },
                                    singleLine = true,
                                    textStyle = TextStyle(color = colors.textPrimary, fontSize = 13.sp),
                                    cursorBrush = SolidColor(colors.textPrimary),
                                    modifier = Modifier.fillMaxWidth(),
                                    decorationBox = { inner ->
                                        if (textConditionQuery.isEmpty()) {
                                            Text("قيمة التصفية...", fontSize = 13.sp, color = colors.textSecondary)
                                        }
                                        inner()
                                    }
                                )
                            }
                        }
                    }

                    // Search inside unique column values
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.subCardBackground)
                            .border(AppDesignTokens.DividerThickness, colors.divider, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        BasicTextField(
                            value = searchText,
                            onValueChange = { searchText = it },
                            singleLine = true,
                            textStyle = TextStyle(color = colors.textPrimary, fontSize = 13.sp),
                            cursorBrush = SolidColor(colors.textPrimary),
                            modifier = Modifier.weight(1f),
                            decorationBox = { inner ->
                                if (searchText.isEmpty()) {
                                    Text("بحث في قيم العمود...", fontSize = 13.sp, color = colors.textSecondary)
                                }
                                inner()
                            }
                        )
                        if (searchText.isNotEmpty()) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "مسح",
                                tint = colors.textSecondary,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { searchText = "" }
                            )
                        }
                    }

                    // Unique values checklist with bounded height
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.subCardBackground)
                            .border(AppDesignTokens.DividerThickness, colors.divider, RoundedCornerShape(10.dp))
                    ) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp)
                                .padding(vertical = 4.dp)
                        ) {
                            item(key = "__select_all__") {
                                ColumnValueCheckRow(
                                    label = "(تحديد الكل)",
                                    checked = allVisibleSelected,
                                    isBold = true,
                                    onToggle = {
                                        draftSelected = if (allVisibleSelected) {
                                            draftSelected - visibleSet
                                        } else {
                                            draftSelected + visibleSet
                                        }
                                    }
                                )
                            }

                            if (visibleValues.isEmpty()) {
                                item(key = "__empty__") {
                                    Text(
                                        text = "لا توجد قيم مطابقة",
                                        fontSize = 13.sp,
                                        color = colors.textSecondary,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                    )
                                }
                            } else {
                                items(visibleValues, key = { it }) { valKey ->
                                    val isChecked = valKey in draftSelected
                                    ColumnValueCheckRow(
                                        label = TableSortFilterHelper.formatValueLabel(valKey),
                                        checked = isChecked,
                                        isBold = false,
                                        onToggle = {
                                            draftSelected = if (isChecked) {
                                                draftSelected - valKey
                                            } else {
                                                draftSelected + valKey
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.subCardBackground)
                                .border(AppDesignTokens.DividerThickness, colors.divider, RoundedCornerShape(12.dp))
                                .clickable(onClick = onDismiss),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("إلغاء", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colors.textPrimary)
                        }

                        AppPrimaryButton(
                            text = "موافق",
                            modifier = Modifier.weight(1f).height(42.dp),
                            onClick = {
                                val effectiveSelected = if (searchText.isNotBlank()) {
                                    draftSelected.intersect(visibleSet)
                                } else {
                                    draftSelected
                                }
                                var nextState = sortFilterState.withColumnFilter(
                                    colIndex = colIndex,
                                    selectedValues = effectiveSelected,
                                    allUniqueValues = allUniqueSet
                                )
                                val cleanTextQ = textConditionQuery.trim()
                                nextState = if (showTextConditionEditor && cleanTextQ.isNotEmpty()) {
                                    nextState.withTextFilter(colIndex, ColumnTextFilter(selectedTextOp, cleanTextQ))
                                } else {
                                    nextState.withTextFilter(colIndex, null)
                                }
                                onApplyState(nextState)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SortActionButton(
    label: String,
    selected: Boolean,
    accentColor: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = LocalAppColors.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accentColor.copy(alpha = 0.14f) else colors.subCardBackground)
            .border(
                width = if (selected) 1.2.dp else AppDesignTokens.DividerThickness,
                color = if (selected) accentColor else colors.divider,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) accentColor else colors.textPrimary,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) accentColor else colors.textPrimary
        )
    }
}

@Composable
private fun ColumnValueCheckRow(
    label: String,
    checked: Boolean,
    isBold: Boolean,
    onToggle: () -> Unit
) {
    val colors = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(if (checked) colors.controlActiveBackground else Color.Transparent)
                .border(
                    width = 1.dp,
                    color = if (checked) colors.controlActiveBackground else colors.divider,
                    shape = RoundedCornerShape(5.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = colors.controlActiveContent,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (isBold) FontWeight.Bold else FontWeight.Normal,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}
