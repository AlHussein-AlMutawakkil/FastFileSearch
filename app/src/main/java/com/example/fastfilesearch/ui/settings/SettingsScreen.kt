package com.example.fastfilesearch.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatAlignRight
import androidx.compose.material.icons.automirrored.filled.WrapText
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.TableRows
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.fastfilesearch.SearchUiState
import com.example.fastfilesearch.ai.AiBackendType
import com.example.fastfilesearch.database.AppDataUsageHelper
import com.example.fastfilesearch.ui.designsystem.AppMonochromeSwitch
import com.example.fastfilesearch.ui.designsystem.AppNavigationRow
import com.example.fastfilesearch.ui.designsystem.AppSectionCard
import com.example.fastfilesearch.ui.designsystem.AppToggleRow
import com.example.fastfilesearch.ui.designsystem.AppTopBar
import com.example.fastfilesearch.ui.designsystem.LocalAppColors

@Composable
fun SettingsScreen(
    uiState: SearchUiState,
    onSelectFolderClick: () -> Unit,
    onRefreshClick: () -> Unit,
    onToggleStretchSingleColumn: (Boolean) -> Unit,
    onToggleShowAllRows: (Boolean) -> Unit,
    onToggleVerticalCopyFormat: (Boolean) -> Unit,
    onToggleExpandFullCellText: (Boolean) -> Unit,
    onNavigateToDatabase: () -> Unit = {},
    onNavigateToWorkspaces: () -> Unit = {},
    onToggleBackgroundSync: (Boolean) -> Unit = {},
    onNavigateToDefaultSearchMethod: () -> Unit = {},
    onToggleSearchHistoryEnabled: (Boolean) -> Unit = {},
    onClearSearchHistory: () -> Unit = {},
    onNavigateToTheme: () -> Unit,
    onNavigateToPermissions: () -> Unit,
    onNavigateToAppLock: () -> Unit = {},
    lockModeLabel: String = "معطّل",
    onNavigateToLicense: () -> Unit = {},
    licenseLabel: String = "",
    onNavigateToSupportedFormats: () -> Unit,
    onNavigateToAbout: () -> Unit,
    onNavigateToLocalAi: () -> Unit = {},
    onToggleAiEnabled: (Boolean) -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current

    BackHandler(onBack = onBack)

    val themeLabel = when (uiState.appTheme) {
        "light" -> "فاتح"
        "dark" -> "مظلم"
        else -> "النظام"
    }

    val folderDisplayName = if (uiState.activeWorkspace != null) {
        uiState.activeWorkspace.name
    } else if (uiState.workspaces.isNotEmpty()) {
        "الكل (${uiState.workspaces.size})"
    } else {
        "لم يُحدد بعد"
    }

    val statsText = "${uiState.filesCount} ملف، ${uiState.segmentsCount} مقطع"
    val aiReport = uiState.aiReport
    val aiStatusLabel = when {
        aiReport.isImportingModel -> "قيد الاستيراد"
        aiReport.isLoadingModel -> "قيد التحميل"
        aiReport.isGenerating -> "قيد التشغيل"
        aiReport.importedModel != null -> "جاهز"
        else -> "غير مُعدّ"
    }
    val aiModelSubtitle = aiReport.importedModel?.let {
        "${it.fileName} (${it.formattedSize})"
    } ?: "غير مُعدّ"

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.screenBackground)
            .navigationBarsPadding()
    ) {
        AppTopBar(
            title = "الإعدادات",
            onBack = onBack
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Card 1 (TOP): الذكاء الاصطناعي (مطابق لتصميم وضع الطيران في One UI)
            AppSectionCard {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onNavigateToLocalAi)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = colors.textPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(modifier = Modifier.padding(end = 12.dp)) {
                                Text(
                                    text = "الذكاء الاصطناعي",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "توليد تقارير ذكية وتلخيص نتائج البحث محلياً.",
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                    color = colors.textSecondary
                                )
                            }
                        }

                        AppMonochromeSwitch(
                            checked = uiState.isAiEnabled,
                            onCheckedChange = onToggleAiEnabled
                        )
                    }
                }
            }

            // Card 2: المجلدات والفهرسة
            AppSectionCard {
                item {
                    AppNavigationRow(
                        title = "قاعدة البيانات",
                        value = AppDataUsageHelper.formatBytesEnglish(uiState.dataUsageBreakdown.totalAppDataBytes),
                        icon = Icons.Default.Storage,
                        showChevron = false,
                        onClick = onNavigateToDatabase
                    )
                }

                item {
                    AppNavigationRow(
                        title = "المجلدات",
                        value = folderDisplayName,
                        icon = Icons.Default.FolderOpen,
                        showChevron = false,
                        onClick = onNavigateToWorkspaces
                    )
                }

                item {
                    AppToggleRow(
                        title = "المزامنة التلقائية في الخلفية",
                        checked = uiState.isBackgroundSyncEnabled,
                        onCheckedChange = onToggleBackgroundSync,
                        icon = Icons.Default.Sync
                    )
                }

                item {
                    AppNavigationRow(
                        title = "تحديث الفهرس",
                        value = statsText,
                        icon = Icons.Default.Refresh,
                        showChevron = false,
                        onClick = onRefreshClick
                    )
                }
            }

            // Card 2: إعدادات البحث
            AppSectionCard {
                item {
                    AppNavigationRow(
                        title = "طريقة البحث الافتراضية",
                        value = uiState.defaultSearchMethod.displayName,
                        icon = Icons.Outlined.Search,
                        showChevron = false,
                        onClick = onNavigateToDefaultSearchMethod
                    )
                }

                item {
                    AppToggleRow(
                        title = "حفظ سجل البحث",
                        subtitle = "حفظ آخر كلمات البحث للوصول السريع",
                        checked = uiState.isSearchHistoryEnabled,
                        onCheckedChange = onToggleSearchHistoryEnabled,
                        icon = Icons.Outlined.History
                    )
                }

                if (uiState.isSearchHistoryEnabled && uiState.searchHistory.isNotEmpty()) {
                    item {
                        AppNavigationRow(
                            title = "مسح سجل البحث",
                            value = "${uiState.searchHistory.size} عنصر",
                            icon = Icons.Outlined.DeleteSweep,
                            showChevron = false,
                            onClick = onClearSearchHistory
                        )
                    }
                }
            }

            // Card 3: عرض الجداول والنتائج
            AppSectionCard {
                item {
                    AppToggleRow(
                        title = "تمديد العمود الواحد في الجداول",
                        subtitle = "ملء العرض للعمود الواحد",
                        checked = uiState.stretchSingleColumn,
                        onCheckedChange = onToggleStretchSingleColumn,
                        icon = Icons.AutoMirrored.Filled.FormatAlignRight
                    )
                }

                item {
                    AppToggleRow(
                        title = "عرض جميع الصفوف مباشرة",
                        subtitle = "إظهار كامل صفوف  دون عرض المزيد",
                        checked = uiState.showAllRows,
                        onCheckedChange = onToggleShowAllRows,
                        icon = Icons.Default.TableRows
                    )
                }

                item {
                    AppToggleRow(
                        title = "نسخ عمودي بأسماء الأعمدة",
                        subtitle = "نسخ الصفوف بتنسيق",
                        checked = uiState.verticalCopyFormat,
                        onCheckedChange = onToggleVerticalCopyFormat,
                        icon = Icons.Default.ContentCopy
                    )
                }

                item {
                    AppToggleRow(
                        title = "توسيع نص الخلية بالكامل",
                        subtitle = "عرض النص كاملاً داخل الخلية",
                        checked = uiState.expandFullCellText,
                        onCheckedChange = onToggleExpandFullCellText,
                        icon = Icons.AutoMirrored.Filled.WrapText
                    )
                }
            }

            // Card 4: المظهر والأمان والترخيص
            AppSectionCard {
                item {
                    AppNavigationRow(
                        title = "المظهر",
                        value = themeLabel,
                        icon = Icons.Default.BrightnessMedium,
                        showChevron = false,
                        onClick = onNavigateToTheme
                    )
                }

                item {
                    AppNavigationRow(
                        title = "الأذونات",
                        icon = Icons.Default.Security,
                        showChevron = false,
                        onClick = onNavigateToPermissions
                    )
                }

                item {
                    AppNavigationRow(
                        title = "قفل التطبيق",
                        value = lockModeLabel,
                        icon = Icons.Outlined.Lock,
                        showChevron = false,
                        onClick = onNavigateToAppLock
                    )
                }

                item {
                    AppNavigationRow(
                        title = "الترخيص",
                        value = licenseLabel,
                        icon = Icons.Outlined.VerifiedUser,
                        showChevron = false,
                        onClick = onNavigateToLicense
                    )
                }
            }

            // Card 6: الصيغ المدعومة وحول التطبيق (منفصلة)
            AppSectionCard {
                item {
                    AppNavigationRow(
                        title = "الصيغ المدعومة",
                        icon = Icons.Default.Description,
                        showChevron = false,
                        onClick = onNavigateToSupportedFormats
                    )
                }

                item {
                    AppNavigationRow(
                        title = "حول التطبيق",
                        icon = Icons.Default.Info,
                        showChevron = false,
                        onClick = onNavigateToAbout
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
