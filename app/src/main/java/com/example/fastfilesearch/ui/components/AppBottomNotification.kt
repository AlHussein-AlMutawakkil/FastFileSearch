package com.example.fastfilesearch.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

data class AppBottomNotificationData(
    val id: Long,
    val message: String,
    val durationMs: Long
)

/**
 * Unified app-wide bottom floating pill notification controller matching One UI style.
 */
object AppNotificationManager {
    internal const val SHORT_DURATION_MS = 2300L
    internal const val LONG_DURATION_MS = 3500L

    /**
     * Fixed One UI dark-mode capsule palette used identically in both Light and Dark themes.
     */
    internal val pillBackgroundColor: Color = Color(0xFF464648)
    internal val pillTextColor: Color = Color(0xFFF3F3F5)

    private val nextId = AtomicLong(0L)
    private val _currentNotification = MutableStateFlow<AppBottomNotificationData?>(null)
    val currentNotification: StateFlow<AppBottomNotificationData?> = _currentNotification.asStateFlow()

    private val _dialogHostCount = MutableStateFlow(0)
    val dialogHostCount: StateFlow<Int> = _dialogHostCount.asStateFlow()

    fun show(message: String, longDuration: Boolean = false) {
        val clean = message.trim()
        if (clean.isEmpty()) return
        _currentNotification.value = AppBottomNotificationData(
            id = nextId.incrementAndGet(),
            message = clean,
            durationMs = if (longDuration) LONG_DURATION_MS else SHORT_DURATION_MS
        )
    }

    fun dismiss(id: Long? = null) {
        val current = _currentNotification.value ?: return
        if (id == null || current.id == id) {
            _currentNotification.value = null
        }
    }

    internal fun onDialogHostAttached() {
        _dialogHostCount.value = _dialogHostCount.value + 1
    }

    internal fun onDialogHostDetached() {
        _dialogHostCount.value = (_dialogHostCount.value - 1).coerceAtLeast(0)
    }
}

@Composable
fun AppOneUiNotificationPill(
    text: String,
    modifier: Modifier = Modifier
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = AppNotificationManager.pillBackgroundColor,
            contentColor = AppNotificationManager.pillTextColor,
            shadowElevation = 2.dp,
            modifier = modifier.widthIn(max = 340.dp)
        ) {
            Text(
                text = text,
                color = AppNotificationManager.pillTextColor,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Normal,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 11.dp)
            )
        }
    }
}

/**
 * Root-level non-blocking notification overlay attached inside MainActivity.
 * Keeps auto-dismiss timer active across all destinations.
 */
@Composable
fun AppBottomNotificationOverlay(
    modifier: Modifier = Modifier
) {
    val notification by AppNotificationManager.currentNotification.collectAsState()
    val activeDialogHosts by AppNotificationManager.dialogHostCount.collectAsState()
    var lastRenderedText by remember { mutableStateOf("") }
    if (notification != null) {
        lastRenderedText = notification!!.message
    }

    LaunchedEffect(notification?.id) {
        val active = notification ?: return@LaunchedEffect
        delay(active.durationMs)
        AppNotificationManager.dismiss(active.id)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 24.dp)
            .padding(bottom = 68.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        AnimatedVisibility(
            visible = notification != null && activeDialogHosts == 0,
            enter = fadeIn(animationSpec = tween(180)) + scaleIn(
                initialScale = 0.94f,
                animationSpec = tween(180)
            ),
            exit = fadeOut(animationSpec = tween(180))
        ) {
            if (lastRenderedText.isNotEmpty()) {
                AppOneUiNotificationPill(text = lastRenderedText)
            }
        }
    }
}

internal fun calculateBottomScreenPopupOffset(
    windowSize: IntSize,
    popupContentSize: IntSize
): IntOffset {
    val x = ((windowSize.width - popupContentSize.width) / 2).coerceAtLeast(0)
    val y = (windowSize.height - popupContentSize.height).coerceAtLeast(0)
    return IntOffset(x, y)
}

/**
 * Floating popup host for Compose Dialog windows so notifications triggered while a dialog
 * is open still render cleanly above the dialog window at the exact bottom pill position.
 */
@Composable
fun AppDialogNotificationOverlay() {
    DisposableEffect(Unit) {
        AppNotificationManager.onDialogHostAttached()
        onDispose {
            AppNotificationManager.onDialogHostDetached()
        }
    }

    val notification by AppNotificationManager.currentNotification.collectAsState()
    var lastRenderedText by remember { mutableStateOf("") }
    if (notification != null) {
        lastRenderedText = notification!!.message
    }

    if (notification != null) {
        val bottomWindowPositionProvider = remember {
            object : PopupPositionProvider {
                override fun calculatePosition(
                    anchorBounds: IntRect,
                    windowSize: IntSize,
                    layoutDirection: LayoutDirection,
                    popupContentSize: IntSize
                ): IntOffset = calculateBottomScreenPopupOffset(windowSize, popupContentSize)
            }
        }
        Popup(
            popupPositionProvider = bottomWindowPositionProvider,
            properties = PopupProperties(
                focusable = false,
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
                clippingEnabled = true
            )
        ) {
            Box(
                modifier = Modifier
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 68.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                if (lastRenderedText.isNotEmpty()) {
                    AppOneUiNotificationPill(text = lastRenderedText)
                }
            }
        }
    }
}
