package com.example.fastfilesearch

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.example.fastfilesearch.ui.components.AppNotificationManager
import com.example.fastfilesearch.ui.components.calculateBottomScreenPopupOffset
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AppBottomNotificationTest {

    @Before
    @After
    fun resetManagerState() {
        AppNotificationManager.dismiss()
        while (AppNotificationManager.dialogHostCount.value > 0) {
            AppNotificationManager.onDialogHostDetached()
        }
    }

    @Test
    fun showIgnoresBlankMessagesAndTrimsValidMessages() {
        AppNotificationManager.show("   ")
        assertNull(AppNotificationManager.currentNotification.value)

        AppNotificationManager.show("  تم دمج ٢ من جهات الاتصال المكررة.  ")
        val current = AppNotificationManager.currentNotification.value
        assertNotNull(current)
        assertEquals("تم دمج ٢ من جهات الاتصال المكررة.", current?.message)
        assertEquals(AppNotificationManager.SHORT_DURATION_MS, current?.durationMs)
    }

    @Test
    fun longDurationUsesExtendedTimeoutAndConsecutiveCallsReplaceWithNewId() {
        AppNotificationManager.show("إشعار قصير")
        val first = AppNotificationManager.currentNotification.value!!

        AppNotificationManager.show("إشعار طويل", longDuration = true)
        val second = AppNotificationManager.currentNotification.value!!

        assertTrue(second.id > first.id)
        assertEquals("إشعار طويل", second.message)
        assertEquals(AppNotificationManager.LONG_DURATION_MS, second.durationMs)
    }

    @Test
    fun dismissIgnoresStaleIdAndClearsMatchingId() {
        AppNotificationManager.show("الأول")
        val first = AppNotificationManager.currentNotification.value!!

        AppNotificationManager.show("الثاني")
        val second = AppNotificationManager.currentNotification.value!!

        AppNotificationManager.dismiss(first.id)
        assertEquals(second.id, AppNotificationManager.currentNotification.value?.id)

        AppNotificationManager.dismiss(second.id)
        assertNull(AppNotificationManager.currentNotification.value)
    }

    @Test
    fun dialogHostCountTracksAttachmentsAndClampsAtZero() {
        assertEquals(0, AppNotificationManager.dialogHostCount.value)
        AppNotificationManager.onDialogHostAttached()
        AppNotificationManager.onDialogHostAttached()
        assertEquals(2, AppNotificationManager.dialogHostCount.value)

        AppNotificationManager.onDialogHostDetached()
        AppNotificationManager.onDialogHostDetached()
        AppNotificationManager.onDialogHostDetached()
        assertEquals(0, AppNotificationManager.dialogHostCount.value)
    }

    @Test
    fun oneUiPillPaletteIsFixedDarkStyleInBothThemes() {
        assertEquals(Color(0xFF464648), AppNotificationManager.pillBackgroundColor)
        assertEquals(Color(0xFFF3F3F5), AppNotificationManager.pillTextColor)
    }

    @Test
    fun bottomScreenPopupOffsetCentersHorizontallyAndPinsToBottom() {
        val offset = calculateBottomScreenPopupOffset(
            windowSize = IntSize(width = 1080, height = 2200),
            popupContentSize = IntSize(width = 480, height = 260)
        )
        assertEquals(IntOffset(300, 1940), offset)

        val clampedOffset = calculateBottomScreenPopupOffset(
            windowSize = IntSize(width = 300, height = 200),
            popupContentSize = IntSize(width = 400, height = 250)
        )
        assertEquals(IntOffset(0, 0), clampedOffset)
    }
}
