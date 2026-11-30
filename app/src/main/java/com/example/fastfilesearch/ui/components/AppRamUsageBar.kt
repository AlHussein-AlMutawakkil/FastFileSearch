package com.example.fastfilesearch.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fastfilesearch.ui.designsystem.LocalAppColors
import java.util.Locale

/**
 * RAM Usage Bar styled directly after Samsung One UI Device Care (Memory / الذاكرة):
 * - Header: "الذاكرة" with Memory chip icon.
 * - Value Row:
 *   - Right (in RTL): "%51 مُستخدَم" (Bold prominent text).
 *   - Left (in RTL): "6.1 جيجابايت \ 12 جيجابايت".
 * - Rounded horizontal bar:
 *   - Dynamically animated progress.
 *   - Dynamic color based on capacity:
 *     - Blue (Color(0xFF2979FF)) under 75% (matching reference image)
 *     - Amber (Color(0xFFFFA000)) between 75% and 88%
 *     - Red (Color(0xFFE53935)) above 88%
 */
@Composable
fun AppRamUsageBar(
    usedBytes: Long,
    totalBytes: Long,
    modifier: Modifier = Modifier,
    showTitle: Boolean = true,
    compact: Boolean = false,
    horizontalPadding: Int = 16
) {
    val colors = LocalAppColors.current

    val rawRatio = if (totalBytes > 0L) {
        (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val animatedRatio by animateFloatAsState(
        targetValue = rawRatio,
        animationSpec = tween(durationMillis = 350),
        label = "ramRatio"
    )

    val usedPercent = (rawRatio * 100).toInt().coerceIn(0, 100)

    val usedGbDouble = usedBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
    val totalGbDouble = totalBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)

    val usedGbStr = String.format(Locale.US, "%.1f", usedGbDouble)
    val totalGbStr = if (kotlin.math.abs(totalGbDouble - kotlin.math.round(totalGbDouble)) < 0.08) {
        kotlin.math.round(totalGbDouble).toLong().toString()
    } else {
        String.format(Locale.US, "%.1f", totalGbDouble)
    }
    val formattedMemoryString = toArabicIndicDigits("$usedGbStr جيجابايت \\ $totalGbStr جيجابايت")
    val formattedPercentString = toArabicIndicDigits("%$usedPercent مُستخدَم")

    val targetColor = when {
        rawRatio > 0.88f -> Color(0xFFE53935)
        rawRatio > 0.75f -> Color(0xFFFFA000)
        else -> Color(0xFF2979FF) // Calm One UI blue matching reference image
    }

    val animatedBarColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(durationMillis = 350),
        label = "ramBarColor"
    )

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding.dp, vertical = if (compact) 6.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)
        ) {
            if (showTitle) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Memory,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "الذاكرة",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Normal,
                        color = colors.textSecondary
                    )
                }
            }

            // Values row: "%٥١ مُستخدَم" on right, "٦٫١ جيجابايت \ ١٢ جيجابايت" on left
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formattedPercentString,
                    fontSize = if (compact) 14.sp else 16.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                Text(
                    text = formattedMemoryString,
                    fontSize = if (compact) 12.sp else 13.5.sp,
                    color = colors.textSecondary
                )
            }

            // Rounded Progress Track & Bar (capsule, fills from right to left in RTL)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) 6.dp else 8.dp)
                    .clip(CircleShape)
                    .background(colors.segmentedContainer),
                contentAlignment = Alignment.CenterStart
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction = animatedRatio.coerceAtLeast(0.01f))
                        .fillMaxHeight()
                        .background(animatedBarColor)
                )
            }
        }
    }
}

/**
 * Converts Western digits to Eastern Arabic digits and standardizes decimal separator for RTL One UI layout.
 */
private fun toArabicIndicDigits(text: String): String {
    val arabicDigits = charArrayOf('٠', '١', '٢', '٣', '٤', '٥', '٦', '٧', '٨', '٩')
    val sb = StringBuilder(text.length)
    for (ch in text) {
        when (ch) {
            in '0'..'9' -> sb.append(arabicDigits[ch - '0'])
            '.' -> sb.append('٫')
            else -> sb.append(ch)
        }
    }
    return sb.toString()
}
