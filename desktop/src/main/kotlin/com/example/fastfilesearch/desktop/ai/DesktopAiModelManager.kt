package com.example.fastfilesearch.desktop.ai

import com.example.fastfilesearch.desktop.storage.DesktopAppStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Manages 100% offline desktop local AI model storage (.litertlm, .task, .gguf),
 * validation, persistence in SafeSearch settings.properties, and safe removal.
 */
class DesktopAiModelManager {

    companion object {
        private const val MODELS_DIR = "ai_models"
        private const val LITERT_CACHE_DIR = "litertlm_cache"
        private const val BUFFER_SIZE = 256 * 1024
        private const val STORAGE_SAFETY_MARGIN_BYTES = 64L * 1024L * 1024L

        private const val KEY_AI_ENABLED = "local_ai_enabled"
        private const val KEY_MODEL_PATH = "local_ai_model_path"
        private const val KEY_MODEL_NAME = "local_ai_model_name"
        private const val KEY_MODEL_SIZE = "local_ai_model_size"
        private const val KEY_MODEL_EXT = "local_ai_model_ext"
        private const val KEY_MODEL_IMPORTED_AT = "local_ai_model_imported_at"
        private const val KEY_INSTRUCTION_PRESETS = "local_ai_instruction_presets"
        private const val KEY_ACTIVE_PRESET_ID = "local_ai_active_preset_id"

        fun validateGgufHeader(file: File): Boolean {
            if (!file.exists() || !file.length().let { it >= 4L }) return false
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

    private val lock = Any()
    private val settingsFile: File get() = DesktopAppStorage.getSettingsFile()

    fun getModelsDirectory(): File {
        return File(DesktopAppStorage.defaultAppDataDir(), MODELS_DIR).apply { mkdirs() }
    }

    fun getLiteRtCacheDir(): File {
        return File(DesktopAppStorage.defaultAppDataDir(), LITERT_CACHE_DIR).apply { mkdirs() }
    }

    fun isAiEnabled(): Boolean = synchronized(lock) {
        DesktopAppStorage.loadProperties(settingsFile).getProperty(KEY_AI_ENABLED, "true").toBoolean()
    }

    fun setAiEnabled(enabled: Boolean) = synchronized(lock) {
        val props = DesktopAppStorage.loadProperties(settingsFile)
        props.setProperty(KEY_AI_ENABLED, enabled.toString())
        DesktopAppStorage.saveProperties(settingsFile, props)
    }

    fun getInstructionPresets(): List<DesktopAiInstructionPreset> = synchronized(lock) {
        val raw = DesktopAppStorage.loadProperties(settingsFile).getProperty(KEY_INSTRUCTION_PRESETS)
        DesktopAiInstructionPresetCodec.decode(raw)
    }

    fun getActiveInstructionPresetId(): String = synchronized(lock) {
        DesktopAppStorage.loadProperties(settingsFile)
            .getProperty(KEY_ACTIVE_PRESET_ID, DesktopAiInstructionPreset.DEFAULT_PRESET_ID)
            ?.ifBlank { DesktopAiInstructionPreset.DEFAULT_PRESET_ID }
            ?: DesktopAiInstructionPreset.DEFAULT_PRESET_ID
    }

    fun setActiveInstructionPresetId(id: String) = synchronized(lock) {
        val props = DesktopAppStorage.loadProperties(settingsFile)
        props.setProperty(KEY_ACTIVE_PRESET_ID, id)
        DesktopAppStorage.saveProperties(settingsFile, props)
    }

    fun saveInstructionPreset(preset: DesktopAiInstructionPreset): List<DesktopAiInstructionPreset> = synchronized(lock) {
        val current = getInstructionPresets().toMutableList()
        val existingIdx = current.indexOfFirst { it.id == preset.id }
        val updated = if (preset.isDefault) {
            current
        } else if (existingIdx >= 0) {
            current[existingIdx] = preset
            current
        } else {
            current.add(preset)
            current
        }
        val props = DesktopAppStorage.loadProperties(settingsFile)
        props.setProperty(KEY_INSTRUCTION_PRESETS, DesktopAiInstructionPresetCodec.encode(updated))
        DesktopAppStorage.saveProperties(settingsFile, props)
        updated
    }

    fun deleteInstructionPreset(id: String): Pair<List<DesktopAiInstructionPreset>, String> = synchronized(lock) {
        if (id == DesktopAiInstructionPreset.DEFAULT_PRESET_ID) {
            return@synchronized Pair(getInstructionPresets(), getActiveInstructionPresetId())
        }
        val updated = getInstructionPresets().filterNot { it.id == id }
        val currentActive = getActiveInstructionPresetId()
        val newActive = if (currentActive == id) DesktopAiInstructionPreset.DEFAULT_PRESET_ID else currentActive

        val props = DesktopAppStorage.loadProperties(settingsFile)
        props.setProperty(KEY_INSTRUCTION_PRESETS, DesktopAiInstructionPresetCodec.encode(updated))
        props.setProperty(KEY_ACTIVE_PRESET_ID, newActive)
        DesktopAppStorage.saveProperties(settingsFile, props)
        Pair(updated, newActive)
    }

    fun getImportedModel(): DesktopLocalAiModelInfo? = synchronized(lock) {
        val props = DesktopAppStorage.loadProperties(settingsFile)
        val path = props.getProperty(KEY_MODEL_PATH)?.trim().orEmpty()
        if (path.isBlank()) return@synchronized null

        val file = File(path)
        if (!file.exists() || !file.isFile || file.length() <= 0L) {
            clearModelPropertiesLocked()
            return@synchronized null
        }

        val name = props.getProperty(KEY_MODEL_NAME)?.takeIf { it.isNotBlank() } ?: file.name
        val ext = props.getProperty(KEY_MODEL_EXT)?.takeIf { it.isNotBlank() }
            ?: DesktopLocalModelValidator.getExtension(name)
        if (!DesktopLocalModelValidator.isSupportedModelFileName("dummy.$ext")) {
            clearModelPropertiesLocked()
            return@synchronized null
        }

        if (ext.equals("gguf", ignoreCase = true) && !validateGgufHeader(file)) {
            clearModelPropertiesLocked()
            return@synchronized null
        }

        val size = file.length()
        val importedAt = props.getProperty(KEY_MODEL_IMPORTED_AT)?.toLongOrNull() ?: file.lastModified()
        DesktopLocalAiModelInfo(
            path = file.absolutePath,
            fileName = name,
            sizeBytes = size,
            formatExtension = ext,
            importedAt = importedAt
        )
    }

    suspend fun importModelFile(
        sourceFile: File,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): DesktopLocalAiModelInfo = withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || !sourceFile.isFile) {
            throw IllegalArgumentException("ملف النموذج غير موجود")
        }

        val originalName = sourceFile.name
        if (!DesktopLocalModelValidator.isSupportedModelFileName(originalName)) {
            throw IllegalArgumentException("يرجى اختيار ملف نموذج بصيغة .litertlm أو .task أو .gguf فقط")
        }

        val ext = DesktopLocalModelValidator.getExtension(originalName)
        if (ext.equals("gguf", ignoreCase = true) && !validateGgufHeader(sourceFile)) {
            throw IllegalArgumentException("ملف GGUF المختار تالف أو غير صالح (توقيع GGUF مفقود)")
        }

        val fileSize = sourceFile.length()
        if (fileSize <= 0L) {
            throw IllegalArgumentException("ملف النموذج المختار فارغ")
        }

        val dir = getModelsDirectory()
        val usableBytes = dir.usableSpace
        if (usableBytes > 0L && usableBytes < fileSize + STORAGE_SAFETY_MARGIN_BYTES) {
            throw IllegalStateException("المساحة الحرة غير كافية لاستيراد النموذج محلياً")
        }

        val safeName = DesktopLocalModelValidator.sanitizeFileName(originalName)
        val tempFile = File(dir, "$safeName.importing")
        val targetFile = File(dir, safeName)

        try {
            if (tempFile.exists()) tempFile.delete()

            val buffer = ByteArray(BUFFER_SIZE)
            var copied = 0L
            var lastReportedPercent = -1

            sourceFile.inputStream().use { input ->
                FileOutputStream(tempFile).use { output ->
                    while (true) {
                        val bytesRead = input.read(buffer)
                        if (bytesRead == -1) break
                        output.write(buffer, 0, bytesRead)
                        copied += bytesRead

                        val percent = ((copied.toDouble() / fileSize.toDouble()) * 100.0).toInt().coerceIn(0, 100)
                        if (percent != lastReportedPercent) {
                            lastReportedPercent = percent
                            onProgress(
                                (copied.toFloat() / fileSize.toFloat()).coerceIn(0f, 1f),
                                "جارٍ استيراد النموذج ($percent%)..."
                            )
                        }
                    }
                    output.flush()
                }
            }

            if (tempFile.length() <= 0L) {
                throw IllegalStateException("فشل نسخ ملف النموذج أو الملف الناتج فارغ")
            }

            if (ext.equals("gguf", ignoreCase = true) && !validateGgufHeader(tempFile)) {
                throw IllegalArgumentException("فشل التحقق من بنية ملف GGUF بعد النسخ")
            }

            dir.listFiles()?.forEach { existing ->
                if (existing.isFile && existing.absolutePath != tempFile.absolutePath) {
                    existing.delete()
                }
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            clearLiteRtCache()

            val now = System.currentTimeMillis()
            val info = DesktopLocalAiModelInfo(
                path = targetFile.absolutePath,
                fileName = safeName,
                sizeBytes = targetFile.length(),
                formatExtension = ext,
                importedAt = now
            )

            synchronized(lock) {
                val props = DesktopAppStorage.loadProperties(settingsFile)
                props.setProperty(KEY_MODEL_PATH, info.path)
                props.setProperty(KEY_MODEL_NAME, info.fileName)
                props.setProperty(KEY_MODEL_SIZE, info.sizeBytes.toString())
                props.setProperty(KEY_MODEL_EXT, info.formatExtension)
                props.setProperty(KEY_MODEL_IMPORTED_AT, info.importedAt.toString())
                DesktopAppStorage.saveProperties(settingsFile, props)
            }

            onProgress(1f, "تم استيراد النموذج بنجاح")
            info
        } catch (t: Throwable) {
            if (tempFile.exists()) tempFile.delete()
            throw t
        }
    }

    suspend fun removeModel() = withContext(Dispatchers.IO) {
        synchronized(lock) {
            clearModelPropertiesLocked()
        }
        getModelsDirectory().listFiles()?.forEach { file ->
            runCatching { file.delete() }
        }
        clearLiteRtCache()
    }

    private fun clearModelPropertiesLocked() {
        val props = DesktopAppStorage.loadProperties(settingsFile)
        props.remove(KEY_MODEL_PATH)
        props.remove(KEY_MODEL_NAME)
        props.remove(KEY_MODEL_SIZE)
        props.remove(KEY_MODEL_EXT)
        props.remove(KEY_MODEL_IMPORTED_AT)
        DesktopAppStorage.saveProperties(settingsFile, props)
    }

    private fun clearLiteRtCache() {
        val cache = getLiteRtCacheDir()
        if (cache.exists()) {
            cache.listFiles()?.forEach { it.deleteRecursively() }
        }
    }
}
