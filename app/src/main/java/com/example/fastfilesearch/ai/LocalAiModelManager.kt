package com.example.fastfilesearch.ai

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.example.fastfilesearch.ui.TableCellHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

data class LocalAiModelInfo(
    val path: String,
    val fileName: String,
    val sizeBytes: Long,
    val formatExtension: String,
    val importedAt: Long
) {
    val formattedSize: String
        get() = TableCellHelper.formatFileSize(sizeBytes)

    val isGguf: Boolean
        get() = formatExtension.equals("gguf", ignoreCase = true)

    val engineDisplayName: String
        get() = if (isGguf) "C++ llama.cpp" else "Google LiteRT-LM"
}

object LocalModelValidator {
    val SUPPORTED_MODEL_EXTENSIONS = setOf("litertlm", "task", "gguf")

    fun getExtension(fileName: String): String {
        val lastDot = fileName.lastIndexOf('.')
        return if (lastDot != -1 && lastDot < fileName.length - 1) {
            fileName.substring(lastDot + 1).lowercase(Locale.ROOT)
        } else {
            ""
        }
    }

    fun isSupportedModelFileName(fileName: String): Boolean {
        return getExtension(fileName) in SUPPORTED_MODEL_EXTENSIONS
    }

    fun sanitizeFileName(rawName: String): String {
        val ext = getExtension(rawName).ifEmpty { "litertlm" }
        val trimmed = rawName.trim().ifEmpty { "local_model.$ext" }
        val replaced = trimmed.replace(Regex("[^\\p{L}\\p{Nd}._-]"), "_")
        return replaced.takeLast(120).ifEmpty { "local_model.$ext" }
    }
}

/**
 * Manages 100% offline local AI model import (.litertlm / .task via SAF OpenDocument),
 * validation, storage persistence, and safe removal.
 */
class LocalAiModelManager(context: Context) {

    companion object {
        private const val PREFS_NAME = "fast_file_search_ai_prefs"
        private const val KEY_MODEL_PATH = "local_ai_model_path"
        private const val KEY_MODEL_NAME = "local_ai_model_name"
        private const val KEY_MODEL_SIZE = "local_ai_model_size"
        private const val KEY_MODEL_EXT = "local_ai_model_ext"
        private const val KEY_MODEL_IMPORTED_AT = "local_ai_model_imported_at"

        private const val MODELS_DIR = "ai_models"
        private const val LITERT_CACHE_DIR = "litertlm_cache"
        private const val BUFFER_SIZE = 256 * 1024
        private const val STORAGE_SAFETY_MARGIN_BYTES = 64L * 1024L * 1024L

        fun validateGgufHeader(file: File): Boolean {
            if (!file.exists() || file.length() < 4L) return false
            return try {
                file.inputStream().use { stream ->
                    val magic = ByteArray(4)
                    val read = stream.read(magic)
                    read == 4 && magic[0] == 'G'.code.toByte() &&
                            magic[1] == 'G'.code.toByte() &&
                            magic[2] == 'U'.code.toByte() &&
                            magic[3] == 'F'.code.toByte()
                }
            } catch (_: Exception) {
                false
            }
        }
    }

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun modelsDirectory(): File {
        return File(appContext.filesDir, MODELS_DIR).apply { mkdirs() }
    }

    fun getImportedModel(): LocalAiModelInfo? {
        val path = prefs.getString(KEY_MODEL_PATH, null)?.takeIf { it.isNotBlank() } ?: return null
        val file = File(path)
        if (!file.exists() || !file.isFile || file.length() <= 0L) {
            clearPrefs()
            return null
        }
        val name = prefs.getString(KEY_MODEL_NAME, null)?.takeIf { it.isNotBlank() } ?: file.name
        if (!LocalModelValidator.isSupportedModelFileName(name)) {
            clearPrefs()
            return null
        }
        val ext = prefs.getString(KEY_MODEL_EXT, null)?.takeIf { it.isNotBlank() }
            ?: LocalModelValidator.getExtension(name)
        val size = file.length()
        val importedAt = prefs.getLong(KEY_MODEL_IMPORTED_AT, file.lastModified())
        return LocalAiModelInfo(
            path = file.absolutePath,
            fileName = name,
            sizeBytes = size,
            formatExtension = ext,
            importedAt = importedAt
        )
    }

    suspend fun importModelFromUri(
        uri: Uri,
        onProgress: (progress: Float, statusText: String) -> Unit = { _, _ -> }
    ): Result<LocalAiModelInfo> = withContext(Dispatchers.IO) {
        val (displayName, reportedSize) = queryFileNameAndSize(uri)
        if (displayName.isBlank() || !LocalModelValidator.isSupportedModelFileName(displayName)) {
            return@withContext Result.failure(
                IllegalArgumentException("صيغة الملف غير مدعومة. يرجى اختيار ملف نموذج بامتداد .litertlm أو .task فقط.")
            )
        }

        val ext = LocalModelValidator.getExtension(displayName)
        val safeName = LocalModelValidator.sanitizeFileName(displayName)
        val dir = modelsDirectory()

        if (reportedSize > 0L) {
            val availableStorage = StatFs(dir.absolutePath).availableBytes
            if (availableStorage < reportedSize + STORAGE_SAFETY_MARGIN_BYTES) {
                val neededText = TableCellHelper.formatFileSize(reportedSize + STORAGE_SAFETY_MARGIN_BYTES)
                val availText = TableCellHelper.formatFileSize(availableStorage)
                return@withContext Result.failure(
                    IllegalStateException("مساحة التخزين الداخلية غير كافية ($availText متاحة، المطلوب ~$neededText).")
                )
            }
        }

        val tempFile = File(dir, "$safeName.importing.tmp")
        if (tempFile.exists()) {
            tempFile.delete()
        }

        try {
            val inputStream = appContext.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IllegalStateException("تعذر قراءة ملف النموذج المحدد"))

            var copiedBytes = 0L
            var lastReportedPct = -1

            inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        copiedBytes += read

                        if (reportedSize > 0L) {
                            val fraction = (copiedBytes.toFloat() / reportedSize.toFloat()).coerceIn(0f, 1f)
                            val pct = (fraction * 100).toInt()
                            if (pct != lastReportedPct) {
                                lastReportedPct = pct
                                onProgress(
                                    fraction,
                                    "جارٍ استيراد النموذج ($pct% — ${TableCellHelper.formatFileSize(copiedBytes)})"
                                )
                            }
                        } else {
                            onProgress(0f, "جارٍ استيراد النموذج (${TableCellHelper.formatFileSize(copiedBytes)})")
                        }
                    }
                    output.flush()
                }
            }

            if (copiedBytes <= 0L) {
                tempFile.delete()
                return@withContext Result.failure(IllegalStateException("الملف المختار فارغ"))
            }

            // GGUF Magic Header validation: check first 4 bytes ('G','G','U','F')
            if (ext.equals("gguf", ignoreCase = true)) {
                val isValid = validateGgufHeader(tempFile)
                if (!isValid) {
                    tempFile.delete()
                    return@withContext Result.failure(
                        IllegalArgumentException("الملف المختار ليس ملف GGUF صالحاً أو أنه تالف (بصمة الملف غير متطابقة).")
                    )
                }
            }

            val finalFile = File(dir, safeName)
            // Remove previous models cleanly before placing the new model
            dir.listFiles()?.forEach { existing ->
                if (existing.absolutePath != tempFile.absolutePath) {
                    runCatching { existing.delete() }
                }
            }

            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }

            clearRuntimeCache()

            val now = System.currentTimeMillis()
            val info = LocalAiModelInfo(
                path = finalFile.absolutePath,
                fileName = displayName,
                sizeBytes = finalFile.length(),
                formatExtension = ext,
                importedAt = now
            )

            prefs.edit()
                .putString(KEY_MODEL_PATH, info.path)
                .putString(KEY_MODEL_NAME, info.fileName)
                .putLong(KEY_MODEL_SIZE, info.sizeBytes)
                .putString(KEY_MODEL_EXT, info.formatExtension)
                .putLong(KEY_MODEL_IMPORTED_AT, info.importedAt)
                .apply()

            Result.success(info)
        } catch (t: Throwable) {
            runCatching { tempFile.delete() }
            Result.failure(t)
        }
    }

    fun removeModel(): Boolean {
        val dir = File(appContext.filesDir, MODELS_DIR)
        var deletedAny = true
        if (dir.exists()) {
            dir.listFiles()?.forEach { file ->
                if (!file.delete()) {
                    deletedAny = false
                }
            }
        }
        clearRuntimeCache()
        clearPrefs()
        return deletedAny
    }

    private fun clearRuntimeCache() {
        val cacheDir = File(appContext.cacheDir, LITERT_CACHE_DIR)
        if (cacheDir.exists()) {
            runCatching { cacheDir.deleteRecursively() }
        }
        runCatching { cacheDir.mkdirs() }
    }

    private fun clearPrefs() {
        prefs.edit()
            .remove(KEY_MODEL_PATH)
            .remove(KEY_MODEL_NAME)
            .remove(KEY_MODEL_SIZE)
            .remove(KEY_MODEL_EXT)
            .remove(KEY_MODEL_IMPORTED_AT)
            .apply()
    }

    private fun queryFileNameAndSize(uri: Uri): Pair<String, Long> {
        var name = ""
        var size = -1L
        runCatching {
            appContext.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        name = cursor.getString(nameIdx).orEmpty()
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx)
                    }
                }
            }
        }

        if (name.isBlank()) {
            val doc = runCatching { DocumentFile.fromSingleUri(appContext, uri) }.getOrNull()
            name = doc?.name ?: uri.lastPathSegment?.substringAfterLast('/') ?: ""
            if (size <= 0L) {
                size = doc?.length() ?: -1L
            }
        }
        return Pair(name.trim(), size)
    }
}
