package com.example.fastfilesearch.desktop.ai

import com.example.fastfilesearch.desktop.ui.DesktopTableCellHelper
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinBase
import java.lang.management.ManagementFactory

data class DesktopRamStatus(
    val availableRamBytes: Long,
    val totalRamBytes: Long,
    val isLowMemory: Boolean,
    val requiredRamBytes: Long,
    val isSufficient: Boolean,
    val isDangerousForLowRam: Boolean = false
) {
    fun buildWarningMessage(): String {
        val availText = DesktopTableCellHelper.formatFileSize(availableRamBytes)
        val reqText = DesktopTableCellHelper.formatFileSize(requiredRamBytes)
        val totalText = DesktopTableCellHelper.formatFileSize(totalRamBytes)
        return buildString {
            append("الذاكرة العشوائية الحرة حالياً ($availText من أصل $totalText) قد لا تكفي لتحميل هذا النموذج بأمان ")
            append("(المقدّر المطلوب: $reqText على الأقل).")
            if (isLowMemory) {
                append("\nالنظام يبلّغ عن انخفاض حاد في الذاكرة المتاحة.")
            }
            if (isDangerousForLowRam) {
                append("\nتنبيه هام: حجم هذا النموذج ضخم جداً مقارنة بذاكرة الجهاز، مما يعرّض التشغيل للبطء أو الفشل. يُفضّل اختيار نموذج أصغر حجماً.")
            }
            append("\nيُنصح بإغلاق البرامج المفتوحة أو استخدام نموذج أخف.")
        }
    }
}

interface DesktopAiMemoryChecker {
    fun checkMemoryForModel(modelSizeBytes: Long, isGguf: Boolean): DesktopRamStatus
    fun checkMemoryForModel(modelSizeBytes: Long): DesktopRamStatus = checkMemoryForModel(modelSizeBytes, false)
    fun totalPhysicalMemoryBytes(): Long = 0L
}

object DesktopAiMemoryEvaluator {

    private const val MIN_HEADROOM_BYTES = 350L * 1024L * 1024L
    private const val MIN_REQUIRED_FLOOR_BYTES = 750L * 1024L * 1024L
    private const val LOW_RAM_DEVICE_THRESHOLD_BYTES = 6_800_000_000L
    private const val MID_RAM_DEVICE_THRESHOLD_BYTES = 11_500_000_000L
    private const val LOW_RAM_DANGEROUS_MODEL_SIZE_BYTES = 4_200_000_000L

    fun recommendedMaxNumTokens(totalRamBytes: Long): Int {
        return when {
            totalRamBytes in 1L..LOW_RAM_DEVICE_THRESHOLD_BYTES -> 3072
            totalRamBytes <= 0L || totalRamBytes <= MID_RAM_DEVICE_THRESHOLD_BYTES -> 4096
            else -> 8192
        }
    }

    /** Returns `(maxSelectedRecords, maxPackedContextTokens)` scaled to total host RAM. */
    fun recommendedContextLimits(totalRamBytes: Long): Pair<Int, Int> {
        return when {
            totalRamBytes in 1L..LOW_RAM_DEVICE_THRESHOLD_BYTES -> 20 to 2800
            totalRamBytes <= 0L || totalRamBytes <= MID_RAM_DEVICE_THRESHOLD_BYTES -> 30 to 3800
            else -> 45 to 5400
        }
    }

    fun estimateRequiredAvailableRamBytes(modelSizeBytes: Long, isGguf: Boolean = false): Long {
        if (modelSizeBytes <= 0L) return MIN_REQUIRED_FLOOR_BYTES
        return if (isGguf) {
            val residentWeights = (modelSizeBytes * 0.35).toLong()
            val kvCacheAndHeadroom = 300L * 1024L * 1024L + MIN_HEADROOM_BYTES
            (residentWeights + kvCacheAndHeadroom).coerceAtLeast(MIN_REQUIRED_FLOOR_BYTES)
        } else {
            val workingSet = (modelSizeBytes * 0.60).toLong() + MIN_HEADROOM_BYTES
            workingSet.coerceAtLeast(MIN_REQUIRED_FLOOR_BYTES)
        }
    }

    fun evaluate(
        availableRamBytes: Long,
        totalRamBytes: Long,
        isLowMemory: Boolean,
        modelSizeBytes: Long,
        isGguf: Boolean = false
    ): DesktopRamStatus {
        val required = estimateRequiredAvailableRamBytes(modelSizeBytes, isGguf)
        val isDangerous = totalRamBytes in 1L..LOW_RAM_DEVICE_THRESHOLD_BYTES &&
            modelSizeBytes >= LOW_RAM_DANGEROUS_MODEL_SIZE_BYTES
        val sufficient = !isLowMemory && availableRamBytes >= required && !isDangerous
        return DesktopRamStatus(
            availableRamBytes = availableRamBytes,
            totalRamBytes = totalRamBytes,
            isLowMemory = isLowMemory,
            requiredRamBytes = required,
            isSufficient = sufficient,
            isDangerousForLowRam = isDangerous
        )
    }
}

class WindowsDesktopAiMemoryChecker : DesktopAiMemoryChecker {

    override fun totalPhysicalMemoryBytes(): Long = queryPhysicalMemoryBytes().first

    override fun checkMemoryForModel(modelSizeBytes: Long, isGguf: Boolean): DesktopRamStatus {
        val (totalBytes, availBytes) = queryPhysicalMemoryBytes()
        val isLowMemory = totalBytes > 0L && availBytes in 1L until (500L * 1024L * 1024L)
        return DesktopAiMemoryEvaluator.evaluate(
            availableRamBytes = availBytes,
            totalRamBytes = totalBytes,
            isLowMemory = isLowMemory,
            modelSizeBytes = modelSizeBytes,
            isGguf = isGguf
        )
    }

    private fun queryPhysicalMemoryBytes(): Pair<Long, Long> {
        try {
            val memStatus = WinBase.MEMORYSTATUSEX()
            if (Kernel32.INSTANCE.GlobalMemoryStatusEx(memStatus)) {
                val total = memStatus.ullTotalPhys.toLong().coerceAtLeast(0L)
                val avail = memStatus.ullAvailPhys.toLong().coerceAtLeast(0L)
                if (total > 0L) {
                    return Pair(total, avail)
                }
            }
        } catch (_: Throwable) {
            // Fall through to OperatingSystemMXBean fallback
        }

        return try {
            val osBean = ManagementFactory.getOperatingSystemMXBean() as? com.sun.management.OperatingSystemMXBean
            if (osBean != null) {
                Pair(
                    osBean.totalMemorySize.coerceAtLeast(0L),
                    osBean.freeMemorySize.coerceAtLeast(0L)
                )
            } else {
                Pair(0L, 0L)
            }
        } catch (_: Throwable) {
            Pair(0L, 0L)
        }
    }
}
