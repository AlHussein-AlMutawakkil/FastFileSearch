package com.example.fastfilesearch.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fastfilesearch.ai.SearchResultsTab
import com.example.fastfilesearch.ui.designsystem.AppDesignTokens
import com.example.fastfilesearch.ui.designsystem.LocalAppColors

/**
 * Floating capsule pill tab bar styled exactly like Image 3:
 * - Active tab: filled primary pill capsule with Icon + Text ("الجدول" or "الذكاء الاصطناعي").
 * - Inactive tab: clean circular icon without text.
 * - Smooth animated transition as the active capsule shifts between tabs.
 */
@Composable
fun FloatingResultsTabBar(
    selectedTab: SearchResultsTab,
    onSelectTab: (SearchResultsTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Surface(
            modifier = modifier
                .wrapContentWidth()
                .height(56.dp)
                .shadow(
                    elevation = if (colors.isDark) 10.dp else 8.dp,
                    shape = CircleShape,
                    ambientColor = Color.Black.copy(alpha = if (colors.isDark) 0.60f else 0.12f),
                    spotColor = Color.Black.copy(alpha = if (colors.isDark) 0.65f else 0.15f)
                ),
            shape = CircleShape,
            color = colors.elevatedSurface
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .border(
                        width = AppDesignTokens.DividerThickness,
                        color = colors.divider,
                        shape = CircleShape
                    )
                    .padding(5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Tab 1: الجدول
                FloatingCapsuleTabItem(
                    label = "الجدول",
                    icon = Icons.Outlined.TableChart,
                    selected = selectedTab == SearchResultsTab.TABLE,
                    onClick = { onSelectTab(SearchResultsTab.TABLE) }
                )

                // Tab 2: الذكاء الاصطناعي
                FloatingCapsuleTabItem(
                    label = "الذكاء الاصطناعي",
                    icon = Icons.Default.AutoAwesome,
                    selected = selectedTab == SearchResultsTab.AI,
                    onClick = { onSelectTab(SearchResultsTab.AI) }
                )
            }
        }
    }
}

@Composable
private fun FloatingCapsuleTabItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current
    val interactionSource = remember { MutableInteractionSource() }

    val bgColor by animateColorAsState(
        targetValue = if (selected) colors.controlActiveBackground else Color.Transparent,
        animationSpec = tween(durationMillis = 220),
        label = "floatingCapsuleTabBgColor"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) colors.controlActiveContent else colors.textPrimary,
        animationSpec = tween(durationMillis = 220),
        label = "floatingCapsuleTabContentColor"
    )

    Row(
        modifier = modifier
            .height(46.dp)
            .clip(CircleShape)
            .background(bgColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = 0.85f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
            .padding(horizontal = if (selected) 16.dp else 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentColor,
            modifier = Modifier.size(20.dp)
        )

        AnimatedVisibility(
            visible = selected,
            enter = fadeIn(tween(140, delayMillis = 40)) + expandHorizontally(tween(180)),
            exit = fadeOut(tween(90)) + shrinkHorizontally(tween(130))
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(modifier = Modifier.width(7.dp))
                Text(
                    text = label,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
