package com.example.fastfilesearch.ai

import com.example.fastfilesearch.model.SearchFilter
import com.example.fastfilesearch.model.SearchMethod
import com.example.fastfilesearch.model.SearchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiInstructionPresetTest {

    @Test
    fun testDefaultPresetIntegrity() {
        val defaultPreset = AiInstructionPreset.DEFAULT
        assertEquals(AiInstructionPreset.DEFAULT_PRESET_ID, defaultPreset.id)
        assertEquals("الافتراضية", defaultPreset.title)
        assertTrue(defaultPreset.isDefault)
        assertTrue(defaultPreset.instructions.contains("أنت محلل بيانات ذكي"))
    }

    @Test
    fun testCustomPresetCreation() {
        val custom = AiInstructionPreset.createCustom(
            title = "تدقيق مالي",
            instructions = "ركز على مبالغ الفواتير، واكتشف أي فوارق مالية غير مسددة."
        )
        assertFalse(custom.isDefault)
        assertEquals("تدقيق مالي", custom.title)
        assertEquals("ركز على مبالغ الفواتير، واكتشف أي فوارق مالية غير مسددة.", custom.instructions)
        assertTrue(custom.id.isNotBlank())
    }

    @Test
    fun testCodecEncodeAndDecode() {
        val custom1 = AiInstructionPreset.createCustom("تدقيق مالي", "تعليمات مالية...")
        val custom2 = AiInstructionPreset.createCustom("شؤون موظفين", "تعليمات الموارد البشرية...")
        val list = listOf(AiInstructionPreset.DEFAULT, custom1, custom2)

        val encoded = AiInstructionPresetCodec.encode(list)
        assertNotNull(encoded)
        assertTrue(encoded.contains("تدقيق مالي"))
        assertTrue(encoded.contains("شؤون موظفين"))

        val decoded = AiInstructionPresetCodec.decode(encoded)
        assertEquals(3, decoded.size)
        assertEquals(AiInstructionPreset.DEFAULT_PRESET_ID, decoded[0].id)
        assertEquals(custom1.id, decoded[1].id)
        assertEquals(custom1.title, decoded[1].title)
        assertEquals(custom1.instructions, decoded[1].instructions)
        assertEquals(custom2.id, decoded[2].id)
        assertEquals(custom2.title, decoded[2].title)
        assertEquals(custom2.instructions, decoded[2].instructions)
    }

    @Test
    fun testCodecHandlesNullAndEmptyGracefully() {
        val decodedNull = AiInstructionPresetCodec.decode(null)
        assertEquals(1, decodedNull.size)
        assertEquals(AiInstructionPreset.DEFAULT_PRESET_ID, decodedNull[0].id)

        val decodedEmpty = AiInstructionPresetCodec.decode("")
        assertEquals(1, decodedEmpty.size)
        assertEquals(AiInstructionPreset.DEFAULT_PRESET_ID, decodedEmpty[0].id)

        val decodedCorrupt = AiInstructionPresetCodec.decode("invalid json string {[[")
        assertEquals(1, decodedCorrupt.size)
        assertEquals(AiInstructionPreset.DEFAULT_PRESET_ID, decodedCorrupt[0].id)
    }

    @Test
    fun testAiPromptBuilderWithDefaultInstructions() {
        val promptConcise = AiPromptBuilder.buildSystemPrompt(
            style = AiReportStyle.CONCISE,
            customInstructions = null
        )
        assertTrue(promptConcise.contains("أنت محلل بيانات ذكي"))
        assertTrue(promptConcise.contains("القواعد الصارمة الملزمة:"))
        assertTrue(promptConcise.contains("صياغة مباشرة وشاملة"))
        assertTrue(promptConcise.contains("منع التكرار منعاً باتاً"))
        assertTrue(promptConcise.contains("حظر العناوين القالبية"))
        assertTrue(promptConcise.contains("حظر الإحصائيات وأسماء الملفات والمراجع"))
        assertTrue(promptConcise.contains("الأمانة المطلقة للبيانات"))
        assertTrue(promptConcise.contains("في نمط «مختصر»"))
    }

    @Test
    fun testAiPromptBuilderWithCustomInstructions() {
        val customInstructions = "أنت مدقق حسابات محترف. مهمتك فحص الأرقام واستخراج الفروقات بين الإيرادات والمصروفات."
        val promptDetailed = AiPromptBuilder.buildSystemPrompt(
            style = AiReportStyle.DETAILED,
            customInstructions = customInstructions
        )
        assertTrue(promptDetailed.contains(customInstructions))
        // Verify non-negotiable stability guardrails are still enforced
        assertTrue(promptDetailed.contains("القواعد الصارمة الملزمة:"))
        assertTrue(promptDetailed.contains("الأمانة المطلقة للبيانات"))
        assertTrue(promptDetailed.contains("منع التكرار منعاً باتاً"))
        assertTrue(promptDetailed.contains("في نمط «تفصيلي»"))
    }

    @Test
    fun testCacheKeyDifferentiatesPresetId() {
        val baseFilter = SearchFilter(method = SearchMethod.CONTAINS)
        val dummyResults = listOf(
            SearchResult(
                id = 1L,
                fileUri = "content://docs/f1.xlsx",
                fileName = "f1.xlsx",
                location = "row 1",
                snippet = "data",
                query = "أحمد"
            )
        )

        val keyDefault = AiReportCache.buildKey(
            query = "أحمد",
            searchFilter = baseFilter,
            tableFilterSignature = "",
            results = dummyResults,
            reportStyle = AiReportStyle.CONCISE,
            modelIdentifier = "model1:500",
            instructionsPresetId = AiInstructionPreset.DEFAULT_PRESET_ID
        )

        val keyCustom = AiReportCache.buildKey(
            query = "أحمد",
            searchFilter = baseFilter,
            tableFilterSignature = "",
            results = dummyResults,
            reportStyle = AiReportStyle.CONCISE,
            modelIdentifier = "model1:500",
            instructionsPresetId = "custom_financial_audit"
        )

        assertNotEquals(keyDefault, keyCustom)

        val cache = AiReportCache()
        cache.put(
            keyDefault,
            CachedAiReportEntry(
                reportText = "تقرير افتراضي",
                backendUsed = AiBackendType.GPU,
                fallbackNote = null
            )
        )

        assertNotNull(cache.get(keyDefault))
        assertNull(cache.get(keyCustom))
    }
}
