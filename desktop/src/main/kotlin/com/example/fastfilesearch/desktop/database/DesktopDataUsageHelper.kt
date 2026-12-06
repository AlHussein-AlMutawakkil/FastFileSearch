package com.example.fastfilesearch.desktop.database

import com.example.fastfilesearch.desktop.storage.DesktopAppStorage
import java.io.File
import java.util.Locale

data class DesktopAppDataUsageBreakdown(
    val databaseBytes: Long,
    val aiModelsBytes: Long,
    val settingsAndOtherBytes: Long
) {
    val totalAppDataBytes: Long
        get() = databaseBytes + aiModelsBytes + settingsAndOtherBytes
}

object DesktopDataUsageHelper {

    fun computeBreakdown(
        baseDir: File = DesktopAppStorage.defaultAppDataDir()
    ): DesktopAppDataUsageBreakdown {
        val dbFile = File(baseDir, "index.db")
        val databaseBytes = sumExistingFiles(
            dbFile,
            File(baseDir, "index.db-wal"),
            File(baseDir, "index.db-shm"),
            File(baseDir, "index.db-journal")
        )

        val aiModelsDir = File(baseDir, "ai_models")
        val liteRtCacheDir = File(baseDir, "litertlm_cache")
        val aiModelsBytes = dirSizeRecursive(aiModelsDir) + dirSizeRecursive(liteRtCacheDir)

        val excludedDirs = setOf(
            aiModelsDir,
            liteRtCacheDir,
            File(baseDir, DesktopDatabaseTransferCleaner.TRANSFER_TEMP_DIR_NAME)
        )
        val excludedFiles = setOf(
            dbFile,
            File(baseDir, "index.db-wal"),
            File(baseDir, "index.db-shm"),
            File(baseDir, "index.db-journal"),
            File(baseDir, "index.db${DesktopDatabaseTransferCleaner.IMPORTING_TMP_SUFFIX}"),
            File(baseDir, "index.db${DesktopDatabaseTransferCleaner.ROLLBACK_SUFFIX}")
        )

        var otherBytes = 0L
        baseDir.listFiles()?.forEach { child ->
            if (child in excludedDirs || child in excludedFiles) return@forEach
            otherBytes += dirSizeRecursive(child)
        }

        return DesktopAppDataUsageBreakdown(
            databaseBytes = databaseBytes,
            aiModelsBytes = aiModelsBytes,
            settingsAndOtherBytes = otherBytes
        )
    }

    fun formatBytesEnglish(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe B"
            safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
            safe < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f MB", safe / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
        }
    }

    @Deprecated("Use formatBytesEnglish", ReplaceWith("formatBytesEnglish(bytes)"))
    fun formatBytesArabic(bytes: Long): String = formatBytesEnglish(bytes)

    private fun sumExistingFiles(vararg files: File): Long {
        var total = 0L
        for (file in files) {
            if (file.exists() && file.isFile) {
                total += file.length()
            }
        }
        return total
    }

    private fun dirSizeRecursive(dir: File): Long {
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        val children = dir.listFiles() ?: return 0L
        var total = 0L
        for (child in children) {
            total += dirSizeRecursive(child)
        }
        return total
    }
}
