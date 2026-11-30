package com.example.fastfilesearch.ai

import android.app.ActivityManager
import android.content.Context
import com.example.fastfilesearch.ui.TableCellHelper

data class RamStatus(
    val availableRamBytes: Long,
    val totalRamBytes: Long,
    val isLowMemory: Boolean,
    val requiredRamBytes: Long,
    val isSufficient: Boolean
) {
    fun buildWarningMessage(): String {
        val availText = TableCellHelper.formatFileSize(availableRamBytes)
        val reqText = TableCellHelper.formatFileSize(requiredRamBytes)
        val totalText = TableCellHelper.formatFileSize(totalRamBytes)
        return buildString {
            append("الذاكرة العشوائية الحرة حالياً ($availText من أصل $totalText) قد لا تكفي لتحميل هذا النموذج بأمان ")
            append("(المقدّر المطلوب: $reqText على الأقل).")
            if (isLowMemory) {
                append("\nالنظام يبلّغ عن انخفاض حاد في الذاكرة المتاحة.")
            }
            append("\nيُنصح بإغلاق التطبيقات المفتوحة في الخلفية أو استخدام نموذج أخف لتفادي إغلاق التطبيق.")
        }
    }
}

interface AiMemoryChecker {
    fun checkMemoryForModel(modelSizeBytes: Long): RamStatus
}

object AiMemoryEvaluator {

    private const val MIN_HEADROOM_BYTES = 350L * 1024L * 1024L
    private const val MIN_REQUIRED_FLOOR_BYTES = 750L * 1024L * 1024L
    private const val LOW_RAM_DEVICE_THRESHOLD_BYTES = 6_800_000_000L

    fun recommendedMaxNumTokens(totalRamBytes: Long): Int {
        return if (totalRamBytes in 1L..LOW_RAM_DEVICE_THRESHOLD_BYTES) 3072 else 4096
    }

    fun estimateRequiredAvailableRamBytes(modelSizeBytes: Long): Long {
        if (modelSizeBytes <= 0L) return MIN_REQUIRED_FLOOR_BYTES
        val workingSet = (modelSizeBytes * 0.60).toLong() + MIN_HEADROOM_BYTES
        return workingSet.coerceAtLeast(MIN_REQUIRED_FLOOR_BYTES)
    }

    fun evaluate(
        availableRamBytes: Long,
        totalRamBytes: Long,
        isLowMemory: Boolean,
        modelSizeBytes: Long
    ): RamStatus {
        val required = estimateRequiredAvailableRamBytes(modelSizeBytes)
        val sufficient = !isLowMemory && availableRamBytes >= required
        return RamStatus(
            availableRamBytes = availableRamBytes,
            totalRamBytes = totalRamBytes,
            isLowMemory = isLowMemory,
            requiredRamBytes = required,
            isSufficient = sufficient
        )
    }
}

class AndroidAiMemoryChecker(context: Context) : AiMemoryChecker {
    private val appContext = context.applicationContext

    override fun checkMemoryForModel(modelSizeBytes: Long): RamStatus {
        val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return AiMemoryEvaluator.evaluate(
                availableRamBytes = 0L,
                totalRamBytes = 0L,
                isLowMemory = true,
                modelSizeBytes = modelSizeBytes
            )

        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        return AiMemoryEvaluator.evaluate(
            availableRamBytes = memInfo.availMem,
            totalRamBytes = memInfo.totalMem,
            isLowMemory = memInfo.lowMemory,
            modelSizeBytes = modelSizeBytes
        )
    }
}
