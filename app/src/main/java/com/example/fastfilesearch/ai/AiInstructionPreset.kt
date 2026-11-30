package com.example.fastfilesearch.ai

import java.util.UUID

/**
 * Instruction preset for the local AI model (System Prompt Instructions).
 * Allows users to choose between default analytical guidelines or custom instructions
 * tailored to specific domains (e.g., Financial Audit, HR Records, Legal Summary).
 */
data class AiInstructionPreset(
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

        val DEFAULT = AiInstructionPreset(
            id = DEFAULT_PRESET_ID,
            title = DEFAULT_PRESET_TITLE,
            instructions = DEFAULT_INSTRUCTIONS_TEXT,
            isDefault = true
        )

        fun createCustom(title: String, instructions: String): AiInstructionPreset {
            return AiInstructionPreset(
                id = UUID.randomUUID().toString(),
                title = title.trim(),
                instructions = instructions.trim(),
                isDefault = false
            )
        }
    }
}

/**
 * Pure Kotlin, zero-dependency robust codec for persisting custom instruction presets.
 * Uses ASCII Record (\u001E) and Unit (\u001F) separators to safely preserve arbitrary multiline,
 * RTL Arabic, quotes, and markdown without JSON escaping or JVM test-stubbing overhead.
 */
object AiInstructionPresetCodec {
    private const val RECORD_SEPARATOR = "\u001E"
    private const val FIELD_SEPARATOR = "\u001F"

    fun encode(presets: List<AiInstructionPreset>): String {
        return presets.filterNot { it.isDefault }.joinToString(RECORD_SEPARATOR) { preset ->
            "${preset.id}$FIELD_SEPARATOR${preset.title}$FIELD_SEPARATOR${preset.instructions}"
        }
    }

    fun decode(raw: String?): List<AiInstructionPreset> {
        val list = mutableListOf<AiInstructionPreset>()
        list.add(AiInstructionPreset.DEFAULT)
        if (raw.isNullOrBlank()) return list

        raw.split(RECORD_SEPARATOR).forEach { record ->
            val parts = record.split(FIELD_SEPARATOR)
            if (parts.size >= 3) {
                val id = parts[0].trim()
                val title = parts[1].trim()
                val instructions = parts.subList(2, parts.size).joinToString(FIELD_SEPARATOR).trim()
                if (id.isNotBlank() && title.isNotBlank() && instructions.isNotBlank()) {
                    list.add(
                        AiInstructionPreset(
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
