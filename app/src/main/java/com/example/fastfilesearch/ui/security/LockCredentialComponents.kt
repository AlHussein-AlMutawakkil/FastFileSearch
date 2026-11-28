package com.example.fastfilesearch.ui.security

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fastfilesearch.security.LockCredentialHelper
import com.example.fastfilesearch.ui.designsystem.LocalAppColors
import kotlin.math.hypot

/**
 * Samsung-inspired 3x3 pattern grid: small clean dots, crisp connecting lines,
 * and zero outer halo/circle rings around selected nodes.
 */
@Composable
fun PatternLockCanvas(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isError: Boolean = false,
    previewNodes: List<Int> = emptyList(),
    onPatternChanged: (List<Int>) -> Unit = {},
    onPatternComplete: (List<Int>) -> Unit
) {
    val colors = LocalAppColors.current
    val haptic = LocalHapticFeedback.current
    val latestEnabled by rememberUpdatedState(enabled)
    val latestOnChanged by rememberUpdatedState(onPatternChanged)
    val latestOnComplete by rememberUpdatedState(onPatternComplete)

    var activeNodes by remember { mutableStateOf<List<Int>>(emptyList()) }
    var currentTouchOffset by remember { mutableStateOf<Offset?>(null) }

    val displayedNodes = if (activeNodes.isNotEmpty()) activeNodes else previewNodes
    val errorColor = if (colors.isDark) Color(0xFFFF6B6B) else Color(0xFFB3261E)
    val activeAccent = if (isError) errorColor else colors.textPrimary
    val idleDotColor = colors.textSecondary.copy(alpha = 0.55f)

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Canvas(
            modifier = modifier
                .aspectRatio(1f)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!latestEnabled) return@awaitEachGesture
                        down.consume()

                        val gridWidth = size.width.toFloat()
                        val gridHeight = size.height.toFloat()
                        val hitRadius = minOf(gridWidth, gridHeight) / 6f * 0.72f

                        fun nodeCenter(index: Int): Offset {
                            val row = index / 3
                            val col = index % 3
                            val stepX = gridWidth / 3f
                            val stepY = gridHeight / 3f
                            return Offset(
                                x = stepX * (col + 0.5f),
                                y = stepY * (row + 0.5f)
                            )
                        }

                        fun distanceToSegment(p: Offset, a: Offset, b: Offset): Float {
                            val abX = b.x - a.x
                            val abY = b.y - a.y
                            val lenSq = abX * abX + abY * abY
                            if (lenSq <= 0.0001f) return hypot(p.x - a.x, p.y - a.y)
                            val t = (((p.x - a.x) * abX + (p.y - a.y) * abY) / lenSq).coerceIn(0f, 1f)
                            val projX = a.x + t * abX
                            val projY = a.y + t * abY
                            return hypot(p.x - projX, p.y - projY)
                        }

                        fun hitTestPoint(point: Offset): Int? {
                            for (idx in 0..8) {
                                val center = nodeCenter(idx)
                                if (hypot(point.x - center.x, point.y - center.y) <= hitRadius) {
                                    return idx
                                }
                            }
                            return null
                        }

                        fun hitNodesAlongSegment(start: Offset, end: Offset): List<Int> {
                            val hits = mutableListOf<Pair<Int, Float>>()
                            val abX = end.x - start.x
                            val abY = end.y - start.y
                            val lenSq = abX * abX + abY * abY
                            for (idx in 0..8) {
                                val center = nodeCenter(idx)
                                if (distanceToSegment(center, start, end) <= hitRadius) {
                                    val t = if (lenSq <= 0.0001f) 0f else {
                                        (((center.x - start.x) * abX + (center.y - start.y) * abY) / lenSq).coerceIn(0f, 1f)
                                    }
                                    hits.add(idx to t)
                                }
                            }
                            return hits.sortedBy { it.second }.map { it.first }
                        }

                        var drawn = emptyList<Int>()
                        hitTestPoint(down.position)?.let { firstNode ->
                            drawn = listOf(firstNode)
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            latestOnChanged(drawn)
                        }
                        activeNodes = drawn
                        currentTouchOffset = down.position
                        var prevTouch = down.position

                        drag(down.id) { change ->
                            change.consume()
                            val nextTouch = change.position
                            currentTouchOffset = nextTouch
                            val traversed = hitNodesAlongSegment(prevTouch, nextTouch)
                            var updated = drawn
                            for (hit in traversed) {
                                if (hit !in updated) {
                                    updated = LockCredentialHelper.appendPatternNode(updated, hit)
                                }
                            }
                            if (updated != drawn) {
                                drawn = updated
                                activeNodes = drawn
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                latestOnChanged(drawn)
                            }
                            prevTouch = nextTouch
                        }

                        val completed = drawn
                        activeNodes = emptyList()
                        currentTouchOffset = null
                        if (completed.isNotEmpty()) {
                            latestOnComplete(completed)
                        }
                    }
                }
        ) {
            val stepX = size.width / 3f
            val stepY = size.height / 3f
            val idleRadius = 3.5.dp.toPx()
            val selectedRadius = 4.5.dp.toPx()

            fun centerOf(index: Int): Offset {
                val row = index / 3
                val col = index % 3
                return Offset(stepX * (col + 0.5f), stepY * (row + 0.5f))
            }

            // Crisp connecting lines (Samsung One UI style, no rings/halos around nodes)
            if (displayedNodes.size >= 2) {
                for (i in 0 until displayedNodes.size - 1) {
                    drawLine(
                        color = activeAccent.copy(alpha = 0.85f),
                        start = centerOf(displayedNodes[i]),
                        end = centerOf(displayedNodes[i + 1]),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }

            // Live trailing segment to current finger position
            val finger = currentTouchOffset
            if (activeNodes.isNotEmpty() && finger != null) {
                drawLine(
                    color = activeAccent.copy(alpha = 0.55f),
                    start = centerOf(activeNodes.last()),
                    end = finger,
                    strokeWidth = 2.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Small, clean dots without any surrounding selection circles
            for (index in 0..8) {
                val selected = index in displayedNodes
                drawCircle(
                    color = if (selected) activeAccent else idleDotColor,
                    radius = if (selected) selectedRadius else idleRadius,
                    center = centerOf(index)
                )
            }
        }
    }
}

/**
 * Reusable flexible PIN keypad (minimum 4 digits, unlimited/flexible length)
 * without pre-rendered 4 empty slot circles.
 */
@Composable
fun PinCodeEntrySection(
    pin: String,
    onPinChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isError: Boolean = false,
    maxLength: Int? = null,
    keySize: Dp = 62.dp,
    surfaceColor: Color? = null
) {
    val colors = LocalAppColors.current
    val haptic = LocalHapticFeedback.current
    val keyBg = surfaceColor ?: colors.cardBackground
    val errorColor = if (colors.isDark) Color(0xFFFF6B6B) else Color(0xFFB3261E)
    val canSubmit = enabled && LockCredentialHelper.isValidPin(pin)
    val dotsScrollState = rememberScrollState()

    LaunchedEffect(pin.length) {
        dotsScrollState.animateScrollTo(dotsScrollState.maxValue)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Dynamic PIN dots indicator: grows cleanly with each entered digit (no fixed 4-slot circles)
        Box(
            modifier = Modifier
                .widthIn(min = 120.dp, max = 260.dp)
                .height(36.dp)
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            if (pin.isEmpty()) {
                Box(
                    modifier = Modifier
                        .size(width = 72.dp, height = 2.dp)
                        .background(
                            if (isError) errorColor else colors.divider,
                            CircleShape
                        )
                )
            } else {
                Row(
                    modifier = Modifier.horizontalScroll(dotsScrollState),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(pin.length) {
                        Box(
                            modifier = Modifier
                                .size(11.dp)
                                .clip(CircleShape)
                                .background(if (isError) errorColor else colors.textPrimary)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Numeric Keypad (LTR 1-9 layout)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9")
                )
                val canAppend = enabled && (maxLength == null || pin.length < maxLength)

                rows.forEach { rowDigits ->
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        rowDigits.forEach { digit ->
                            PinDigitKey(
                                label = digit,
                                enabled = canAppend,
                                size = keySize,
                                backgroundColor = keyBg,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onPinChange(pin + digit)
                                }
                            )
                        }
                    }
                }

                // Bottom row: Backspace, 0, Confirm
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        modifier = Modifier
                            .size(keySize)
                            .clip(CircleShape)
                            .background(keyBg)
                            .border(1.dp, colors.divider, CircleShape)
                            .clickable(enabled = enabled && pin.isNotEmpty()) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onPinChange(pin.dropLast(1))
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Backspace,
                            contentDescription = "مسح",
                            tint = if (pin.isNotEmpty()) colors.textPrimary else colors.textSecondary.copy(alpha = 0.4f),
                            modifier = Modifier.size(21.dp)
                        )
                    }

                    PinDigitKey(
                        label = "0",
                        enabled = canAppend,
                        size = keySize,
                        backgroundColor = keyBg,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPinChange(pin + "0")
                        }
                    )

                    Box(
                        modifier = Modifier
                            .size(keySize)
                            .clip(CircleShape)
                            .background(
                                if (canSubmit) colors.controlActiveBackground else keyBg
                            )
                            .border(
                                width = 1.dp,
                                color = if (canSubmit) colors.controlActiveBackground else colors.divider,
                                shape = CircleShape
                            )
                            .clickable(enabled = canSubmit) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onSubmit()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "تأكيد",
                            tint = if (canSubmit) colors.controlActiveContent else colors.textSecondary.copy(alpha = 0.4f),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PinDigitKey(
    label: String,
    enabled: Boolean,
    size: Dp,
    backgroundColor: Color,
    onClick: () -> Unit
) {
    val colors = LocalAppColors.current
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(backgroundColor)
            .border(1.dp, colors.divider, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 21.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) colors.textPrimary else colors.textSecondary.copy(alpha = 0.45f)
        )
    }
}
