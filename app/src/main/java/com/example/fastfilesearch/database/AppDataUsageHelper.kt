package com.example.fastfilesearch.database

import android.content.Context
import java.io.File
import java.util.Locale

data class AppDataUsageBreakdown(
    val databaseBytes: Long,
    val aiModelsBytes: Long,
    val settingsAndOtherBytes: Long
) {
    val totalAppDataBytes: Long
        get() = databaseBytes + aiModelsBytes + settingsAndOtherBytes
}

/**
 * Computes internal app storage breakdown cleanly and supports JVM unit tests without Android dependencies.
 */
object AppDataUsageHelper {

    private const val TRANSFER_CACHE_FOLDER = "db_transfer"

    fun computeBreakdown(
        databaseFile: File,
        filesDir: File?,
        noBackupDir: File?,
        sharedPrefsDir: File?,
        cacheDir: File?
    ): AppDataUsageBreakdown {
        val dbDir = databaseFile.parentFile
        val baseDbName = databaseFile.name
        val databaseBytes = sumExistingFiles(
            databaseFile,
            dbDir?.let { File(it, "$baseDbName-wal") },
            dbDir?.let { File(it, "$baseDbName-shm") },
            dbDir?.let { File(it, "$baseDbName-journal") }
        )

        val aiModelsDir = filesDir?.let { File(it, "ai_models") }
        val liteRtCacheDir = cacheDir?.let { File(it, "litertlm_cache") }
        val aiModelsBytes = dirSizeRecursive(aiModelsDir) + dirSizeRecursive(liteRtCacheDir)

        val otherFilesBytes = dirSizeRecursive(
            filesDir,
            excludeDirs = setOfNotNull(aiModelsDir)
        )
        val otherCacheBytes = dirSizeRecursive(
            cacheDir,
            excludeDirs = setOfNotNull(
                liteRtCacheDir,
                cacheDir?.let { File(it, TRANSFER_CACHE_FOLDER) }
            )
        )
        val noBackupBytes = dirSizeRecursive(noBackupDir)
        val sharedPrefsBytes = dirSizeRecursive(sharedPrefsDir)

        return AppDataUsageBreakdown(
            databaseBytes = databaseBytes,
            aiModelsBytes = aiModelsBytes,
            settingsAndOtherBytes = otherFilesBytes + otherCacheBytes + noBackupBytes + sharedPrefsBytes
        )
    }

    fun fromContext(
        context: Context,
        dbName: String = SearchDatabaseHelper.DATABASE_NAME
    ): AppDataUsageBreakdown {
        val appCtx = context.applicationContext
        val dataDir = appCtx.dataDir ?: appCtx.filesDir.parentFile
        val sharedPrefsDir = dataDir?.let { File(it, "shared_prefs") }
        return computeBreakdown(
            databaseFile = appCtx.getDatabasePath(dbName),
            filesDir = appCtx.filesDir,
            noBackupDir = appCtx.noBackupFilesDir,
            sharedPrefsDir = sharedPrefsDir,
            cacheDir = appCtx.cacheDir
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

    private fun sumExistingFiles(vararg files: File?): Long {
        var total = 0L
        for (file in files) {
            if (file != null && file.exists() && file.isFile) {
                total += file.length()
            }
        }
        return total
    }

    private fun dirSizeRecursive(dir: File?, excludeDirs: Set<File> = emptySet()): Long {
        if (dir == null || !dir.exists()) return 0L
        if (dir in excludeDirs) return 0L
        if (dir.isFile) return dir.length()
        val children = dir.listFiles() ?: return 0L
        var total = 0L
        for (child in children) {
            if (child in excludeDirs) continue
            total += if (child.isDirectory) {
                dirSizeRecursive(child, excludeDirs)
            } else {
                child.length()
            }
        }
        return total
    }
}
