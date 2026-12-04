package com.example.fastfilesearch.desktop.ai

import com.example.fastfilesearch.desktop.ui.DesktopTableCellHelper
import kotlinx.coroutines.flow.Flow
import java.util.Locale
import java.util.UUID

enum class DesktopAiBackendType(val displayNameArabic: String) {
    GPU("تسريع الرسوميات (GPU)"),
    CPU("المعالج المركزي (CPU)")
}

enum class DesktopAiReportStyle(val displayNameArabic: String) {
    CONCISE("مختصر"),
    DETAILED("تفصيلي")
}

enum class DesktopSearchResultsTab(val displayNameArabic: String) {
    TABLE("الجدول"),
    AI("الذكاء الاصطناعي")
}

data class DesktopAiGenerationRequest(
    val modelPath: String,
    val systemPrompt: String,
    val userPrompt: String,
    val temperature: Double = 0.18,
    val topK: Int = 20,
    val topP: Double = 0.9,
    val maxNumTokens: Int = 4096,
    val maxOutputTokens: Int = 1024
)

sealed interface DesktopAiEngineStreamEvent {
    data class BackendSelected(
        val backend: DesktopAiBackendType,
        val fallbackReason: String? = null
    ) : DesktopAiEngineStreamEvent

    data class TokenChunk(val text: String) : DesktopAiEngineStreamEvent
    data object Completed : DesktopAiEngineStreamEvent
}

interface DesktopLocalAiEngine {
    fun generateStream(request: DesktopAiGenerationRequest): Flow<DesktopAiEngineStreamEvent>
    fun cancelActiveGeneration()
    fun unloadModel()
    fun isModelLoaded(): Boolean
    fun activeBackend(): DesktopAiBackendType?
}

data class DesktopLocalAiModelInfo(
    val path: String,
    val fileName: String,
    val sizeBytes: Long,
    val formatExtension: String,
    val importedAt: Long
) {
    val formattedSize: String
        get() = DesktopTableCellHelper.formatFileSize(sizeBytes)

    val isGguf: Boolean
        get() = formatExtension.equals("gguf", ignoreCase = true)

    val engineDisplayName: String
        get() = if (isGguf) "C++ llama.cpp" else "Google LiteRT-LM"
}

object DesktopLocalModelValidator {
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

data class DesktopAiInstructionPreset(
    val id: String,
    val title: String,
    val instructions: String,
    val isDefault: Boolean = false
) {
    companion object {
        const val DEFAULT_PRESET_ID = "default_instructions"
        const val DEFAULT_PRESET_TITLE = "الافتراضية"

        val DEFAULT_INSTRUCTIONS_TEXT = """
أنت محلل بيانات ذكي وخبير استنباط باللغة العربية الفصحى. مهمتك قراءة سجلات البيانات المرفقة وكتابة تقرير تحليلي ذكي ومتماسك ومباشر حول موضوع البحث بصيغة Markdown.

القواعد الأساسية:
- صياغة مباشرة وشاملة: اشرح ما تدل عليه البيانات حول موضوع البحث مباشرة. إذا كانت البيانات تعود لكيان واحد (شخص، صنف، فاتورة، معاملة...) ادمج معلوماته وتفاصيله بوضوح؛ وإذا كانت لأكثر من كيان افصل بينها بإيجاز وبلا حشو.
- منع التكرار منعاً باتاً: يُحظر تماماً تكرار نفس المعلومة أو الاسم أو الرقم أو القيمة بأي صيغة كانت، وتجنب تكرار الجمل الافتتاحية أو الاستنتاجات العامة.
        """.trimIndent()

        val DEFAULT = DesktopAiInstructionPreset(
            id = DEFAULT_PRESET_ID,
            title = DEFAULT_PRESET_TITLE,
            instructions = DEFAULT_INSTRUCTIONS_TEXT,
            isDefault = true
        )

        fun createCustom(title: String, instructions: String): DesktopAiInstructionPreset {
            return DesktopAiInstructionPreset(
                id = UUID.randomUUID().toString(),
                title = title.trim(),
                instructions = instructions.trim(),
                isDefault = false
            )
        }
    }
}

object DesktopAiInstructionPresetCodec {
    private const val RECORD_SEPARATOR = "\u001E"
    private const val FIELD_SEPARATOR = "\u001F"

    fun encode(presets: List<DesktopAiInstructionPreset>): String {
        return presets.filterNot { it.isDefault }.joinToString(RECORD_SEPARATOR) { preset ->
            "${preset.id}$FIELD_SEPARATOR${preset.title}$FIELD_SEPARATOR${preset.instructions}"
        }
    }

    fun decode(raw: String?): List<DesktopAiInstructionPreset> {
        val list = mutableListOf<DesktopAiInstructionPreset>()
        list.add(DesktopAiInstructionPreset.DEFAULT)
        if (raw.isNullOrBlank()) return list

        raw.split(RECORD_SEPARATOR).forEach { record ->
            val parts = record.split(FIELD_SEPARATOR)
            if (parts.size >= 3) {
                val id = parts[0].trim()
                val title = parts[1].trim()
                val instructions = parts.subList(2, parts.size).joinToString(FIELD_SEPARATOR).trim()
                if (id.isNotBlank() && title.isNotBlank() && instructions.isNotBlank()) {
                    list.add(
                        DesktopAiInstructionPreset(
                            id = id,
                            title = title,
                            instructions = instructions,
                            isDefault = false
                        )
                    )
                }
            }
        }
        return list
    }
}

data class DesktopAiReportUiState(
    val activeTab: DesktopSearchResultsTab = DesktopSearchResultsTab.TABLE,
    val reportStyle: DesktopAiReportStyle = DesktopAiReportStyle.CONCISE,
    val instructionPresets: List<DesktopAiInstructionPreset> = listOf(DesktopAiInstructionPreset.DEFAULT),
    val activeInstructionPreset: DesktopAiInstructionPreset = DesktopAiInstructionPreset.DEFAULT,
    val importedModel: DesktopLocalAiModelInfo? = null,
    val isImportingModel: Boolean = false,
    val importProgress: Float = 0f,
    val importStatusText: String = "",
    val preAnalysis: DesktopPreAnalysisReport? = null,
    val generatedReportText: String = "",
    val isLoadingModel: Boolean = false,
    val isGenerating: Boolean = false,
    val isGenerationStopped: Boolean = false,
    val isGenerationComplete: Boolean = false,
    val activeBackend: DesktopAiBackendType? = null,
    val activeHardwareLabel: String? = null,
    val ramWarningStatus: DesktopRamStatus? = null,
    val errorMessage: String? = null,
    val isFromCache: Boolean = false
)
