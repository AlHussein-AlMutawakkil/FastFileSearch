package com.example.fastfilesearch.desktop.ui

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
import java.util.Locale

private val ARABIC_INDIC_DIGITS = charArrayOf('٠', '١', '٢', '٣', '٤', '٥', '٦', '٧', '٨', '٩')

internal fun toDesktopArabicIndicDigits(text: String): String {
    val sb = StringBuilder(text.length)
    for (ch in text) {
        if (ch in '0'..'9') {
            sb.append(ARABIC_INDIC_DIGITS[ch - '0'])
        } else {
            sb.append(ch)
        }
    }
    return sb.toString()
}

@Composable
fun DesktopRamUsageBar(
    usedBytes: Long,
    totalBytes: Long,
    modifier: Modifier = Modifier,
    showTitle: Boolean = true,
    compact: Boolean = false
) {
    val colors = LocalDesktopColors.current

    val rawRatio = if (totalBytes > 0L) {
        (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val animatedRatio by animateFloatAsState(
        targetValue = rawRatio,
        animationSpec = tween(durationMillis = 350),
        label = "desktopRamRatio"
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
    val formattedMemoryString = toDesktopArabicIndicDigits("$usedGbStr جيجابايت \\ $totalGbStr جيجابايت")
    val formattedPercentString = toDesktopArabicIndicDigits("%$usedPercent مُستخدَم")

    val targetColor = when {
        rawRatio > 0.88f -> Color(0xFFE53935)
        rawRatio > 0.75f -> Color(0xFFFFA000)
        else -> Color(0xFF2979FF)
    }

    val animatedBarColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(durationMillis = 350),
        label = "desktopRamBarColor"
    )

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = if (compact) 4.dp else 6.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 9.dp)
        ) {
            if (showTitle) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Memory,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "الذاكرة",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.textPrimary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    text = if (totalBytes > 0L) formattedPercentString else "غير متاح",
                    fontSize = if (compact) 13.5.sp else 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )

                Text(
                    text = if (totalBytes > 0L) formattedMemoryString else "—",
                    fontSize = if (compact) 11.5.sp else 12.5.sp,
                    fontWeight = FontWeight.Normal,
                    color = colors.textSecondary
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) 8.dp else 10.dp)
                    .clip(CircleShape)
                    .background(colors.subCardBackground),
                contentAlignment = Alignment.CenterStart
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction = animatedRatio.coerceAtLeast(0.02f))
                        .fillMaxHeight()
                        .background(animatedBarColor)
                )
            }
        }
    }
}
