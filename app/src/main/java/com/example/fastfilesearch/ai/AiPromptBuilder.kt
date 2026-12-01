package com.example.fastfilesearch.ai

object AiPromptBuilder {

    fun buildSystemPrompt(
        style: AiReportStyle,
        customInstructions: String? = null
    ): String {
        val styleInstruction = when (style) {
            AiReportStyle.CONCISE ->
                "في نمط «مختصر»: قدّم خلاصة مركزة في نقاط موجزة بلا حشو."
            AiReportStyle.DETAILED ->
                "في نمط «تفصيلي»: اعرض جميع الحقائق والأرقام والعلاقات المفيدة دون تكرار."
        }

        val baseInstructions = customInstructions?.trim()?.takeIf { it.isNotBlank() }
            ?: AiInstructionPreset.DEFAULT_INSTRUCTIONS_TEXT

        return """
$baseInstructions

القواعد الصارمة الملزمة:
1. صياغة مباشرة وشاملة: اشرح ما تدل عليه البيانات حول موضوع البحث، وادمج تفاصيل الكيان الواحد أو افصل بين الكيانات بإيجاز.
2. منع التكرار منعاً باتاً: لا تكرر أي معلومة أو رقم أو جملة افتتاحية.
3. حظر العناوين القالبية: يُمنع استخدام («تعريف الموضوع»، «طبيعة العمل»، «الصورة الكاملة»، «المعلومات الجوهرية»، «الاستنباطات والأنماط»، «المصادر»)، واكتب بصيغة Markdown سلسة.
4. حظر الإحصائيات وأسماء الملفات والمراجع: لا تذكر إجمالي السجلات أو الملفات أو أسماءها أو امتداداتها أو أرقام مراجع مثل [#1].
5. الأمانة المطلقة للبيانات: اعتمد حصراً على الحقائق الصريحة الواردة دون تخمين.
6. $styleInstruction
        """.trimIndent()
    }

    fun buildUserPrompt(
        payload: LlmContextPayload,
        style: AiReportStyle
    ): String {
        val styleLabel = style.displayNameArabic
        return buildString {
            append("أعدّ تقريراً تحليلياً ($styleLabel) حول السجلات التالية بصيغة Markdown مباشرة دون تكرار أو أرقام مراجع:\n\n")
            append(payload.contextText)
        }
    }
}
