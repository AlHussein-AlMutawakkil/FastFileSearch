package com.example.fastfilesearch.desktop

import com.example.fastfilesearch.desktop.ai.DesktopAiBackendType
import com.example.fastfilesearch.desktop.ai.DesktopAiEngineStreamEvent
import com.example.fastfilesearch.desktop.ai.DesktopAiGenerationRequest
import com.example.fastfilesearch.desktop.ai.DesktopAiInstructionPreset
import com.example.fastfilesearch.desktop.ai.DesktopAiInstructionPresetCodec
import com.example.fastfilesearch.desktop.ai.DesktopAiMemoryChecker
import com.example.fastfilesearch.desktop.ai.DesktopAiMemoryEvaluator
import com.example.fastfilesearch.desktop.ai.DesktopAiModelManager
import com.example.fastfilesearch.desktop.ai.DesktopAiReportCoordinator
import com.example.fastfilesearch.desktop.ai.DesktopAiReportStyle
import com.example.fastfilesearch.desktop.ai.DesktopHybridLocalAiEngine
import com.example.fastfilesearch.desktop.ai.DesktopLlamaCppEngine
import com.example.fastfilesearch.desktop.ai.DesktopLlamaCppNativeBridge
import com.example.fastfilesearch.desktop.ai.DesktopLlamaNativeGateway
import com.example.fastfilesearch.desktop.ai.DesktopLlamaStreamCallback
import com.example.fastfilesearch.desktop.ai.DesktopLocalAiEngine
import com.example.fastfilesearch.desktop.ai.DesktopLocalAiModelInfo
import com.example.fastfilesearch.desktop.ai.DesktopLocalModelValidator
import com.example.fastfilesearch.desktop.ai.DesktopRamStatus
import com.example.fastfilesearch.desktop.ai.DesktopSearchResultsPreAnalyzer
import com.example.fastfilesearch.desktop.ai.DesktopSearchResultsTab
import com.example.fastfilesearch.desktop.ai.DesktopStreamingUtf8Decoder
import com.example.fastfilesearch.desktop.ai.DesktopThoughtStreamCleaner
import com.example.fastfilesearch.desktop.ai.WindowsDesktopAiMemoryChecker
import com.example.fastfilesearch.desktop.model.SearchFilter
import com.example.fastfilesearch.desktop.model.SearchResult
import com.example.fastfilesearch.desktop.ui.DesktopAiMarkdownSanitizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class DesktopAiEngineAndCoordinatorTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    @Test
    fun `native llama_desktop_jni DLL loads and validates GGUF magic header`() {
        assertTrue(
            "Bundled llama_desktop_jni.dll should load cleanly on Windows x64",
            DesktopLlamaCppNativeBridge.isNativeAvailable()
        )

        val validGguf = tempFolder.newFile("valid.gguf")
        validGguf.writeBytes(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte(), 3, 0, 0, 0))
        assertTrue(DesktopLlamaCppNativeBridge.nativeValidateGgufHeader(validGguf.absolutePath))
        assertTrue(DesktopAiModelManager.validateGgufHeader(validGguf))
        assertFalse(DesktopLlamaCppNativeBridge.nativeIsUsingGpu(0L))
        assertEquals("CPU", DesktopLlamaCppNativeBridge.nativeGetHardwareSummary(0L))

        val invalidGguf = tempFolder.newFile("fake.gguf")
        invalidGguf.writeBytes("NOTGGUF".toByteArray())
        assertFalse(DesktopLlamaCppNativeBridge.nativeValidateGgufHeader(invalidGguf.absolutePath))
        assertFalse(DesktopAiModelManager.validateGgufHeader(invalidGguf))
    }

    @Test
    fun `model extension validator supports litertlm task and gguf`() {
        assertTrue(DesktopLocalModelValidator.isSupportedModelFileName("gemma.litertlm"))
        assertTrue(DesktopLocalModelValidator.isSupportedModelFileName("model.task"))
        assertTrue(DesktopLocalModelValidator.isSupportedModelFileName("qwen.GGUF"))
        assertFalse(DesktopLocalModelValidator.isSupportedModelFileName("weights.bin"))
        assertFalse(DesktopLocalModelValidator.isSupportedModelFileName("readme.txt"))
    }

    @Test
    fun `hybrid engine routes strictly and enforces zero overlap unload`() = runBlocking {
        var liteLoaded = true
        var llamaLoaded = false
        val fakeLite = object : DesktopLocalAiEngine {
            override fun generateStream(request: DesktopAiGenerationRequest): Flow<DesktopAiEngineStreamEvent> {
                liteLoaded = true
                return flowOf(DesktopAiEngineStreamEvent.TokenChunk("lite"), DesktopAiEngineStreamEvent.Completed)
            }
            override fun cancelActiveGeneration() {}
            override fun unloadModel() { liteLoaded = false }
            override fun isModelLoaded(): Boolean = liteLoaded
            override fun activeBackend(): DesktopAiBackendType = DesktopAiBackendType.GPU
        }
        val fakeLlama = object : DesktopLocalAiEngine {
            override fun generateStream(request: DesktopAiGenerationRequest): Flow<DesktopAiEngineStreamEvent> {
                llamaLoaded = true
                return flowOf(DesktopAiEngineStreamEvent.TokenChunk("llama"), DesktopAiEngineStreamEvent.Completed)
            }
            override fun cancelActiveGeneration() {}
            override fun unloadModel() { llamaLoaded = false }
            override fun isModelLoaded(): Boolean = llamaLoaded
            override fun activeBackend(): DesktopAiBackendType = DesktopAiBackendType.CPU
        }

        val hybrid = DesktopHybridLocalAiEngine(fakeLite, fakeLlama)
        val events = hybrid.generateStream(
            DesktopAiGenerationRequest("model.gguf", "sys", "usr")
        ).toList()

        assertFalse("LiteRT engine must be unloaded before GGUF runs", liteLoaded)
        assertTrue("Llama engine should handle .gguf", llamaLoaded)
        assertTrue(events.any { it is DesktopAiEngineStreamEvent.TokenChunk && it.text == "llama" })
    }

    @Test
    fun `streaming utf8 decoder and thought cleaner strip tags across token boundaries`() {
        val decoder = DesktopStreamingUtf8Decoder()
        val arabicBytes = "مرحبا بالعالم".toByteArray(Charsets.UTF_8)
        val decoded = buildString {
            for (b in arabicBytes) {
                append(decoder.decode(byteArrayOf(b)))
            }
            append(decoder.flush())
        }
        assertEquals("مرحبا بالعالم", decoded)

        val cleaner = DesktopThoughtStreamCleaner()
        val cleaned = buildString {
            append(cleaner.filterChunk("<thi"))
            append(cleaner.filterChunk("nk>internal reasoning</th"))
            append(cleaner.filterChunk("ink>النتيجة النهائية"))
            append(cleaner.flush())
        }
        assertEquals("النتيجة النهائية", cleaned)
        assertEquals("التقرير النهائي.", DesktopAiMarkdownSanitizer.sanitizeForDisplay("<thought>x</thought>التقرير النهائي [#1] ."))
    }

    @Test
    fun `llama engine unload returns immediately without blocking main thread`() = runBlocking {
        val loadCompleted = CountDownLatch(1)
        val releaseLock = CountDownLatch(1)
        val gateway = object : DesktopLlamaNativeGateway {
            override fun isNativeAvailable(): Boolean = true
            override fun nativeValidateGgufHeader(filePath: String): Boolean = true
            override fun nativeLoadModel(modelPath: String, nCtx: Int, nThreads: Int, useMmap: Boolean): Long = 42L
            override fun nativeGetModelDescription(handle: Long): String = "Mock"
            override fun nativeRequestCancel(handle: Long, sessionId: Long) {
                releaseLock.countDown()
            }
            override fun nativeUnloadModel(handle: Long) {
                loadCompleted.countDown()
            }
            override fun nativeGenerateStream(
                handle: Long,
                sessionId: Long,
                systemPrompt: String,
                userPrompt: String,
                temperature: Float,
                topP: Float,
                topK: Int,
                repeatPenalty: Float,
                maxTokens: Int,
                callback: DesktopLlamaStreamCallback
            ): Boolean {
                releaseLock.await(2, TimeUnit.SECONDS)
                return true
            }
        }

        val fakeModel = tempFolder.newFile("test.gguf").apply { writeBytes("GGUF1234".toByteArray()) }
        val engine = DesktopLlamaCppEngine(gateway, Dispatchers.IO.let { null }, Dispatchers.IO)
        val start = System.currentTimeMillis()
        engine.unloadModel()
        val elapsed = System.currentTimeMillis() - start
        assertTrue("unloadModel must be non-blocking", elapsed < 200L)
        assertNotNull(fakeModel)
    }

    @Test
    fun `windows memory checker and coordinator produce cached report`() = runBlocking {
        val checker = WindowsDesktopAiMemoryChecker()
        val ramStatus = checker.checkMemoryForModel(1_000_000_000L, isGguf = true)
        assertTrue("Host machine total RAM should be detected > 0", ramStatus.totalRamBytes > 0L)
        assertEquals(3072, DesktopAiMemoryEvaluator.recommendedMaxNumTokens(6_000_000_000L))
        assertEquals(4096, DesktopAiMemoryEvaluator.recommendedMaxNumTokens(8_000_000_000L))
        assertEquals(8192, DesktopAiMemoryEvaluator.recommendedMaxNumTokens(16_000_000_000L))
        assertEquals(20 to 2800, DesktopAiMemoryEvaluator.recommendedContextLimits(6_000_000_000L))
        assertEquals(30 to 3800, DesktopAiMemoryEvaluator.recommendedContextLimits(8_000_000_000L))
        assertEquals(45 to 5400, DesktopAiMemoryEvaluator.recommendedContextLimits(40_000_000_000L))
        assertEquals(6, DesktopLlamaCppEngine.computeOptimalCpuThreads(12))
        assertEquals(4, DesktopLlamaCppEngine.computeOptimalCpuThreads(8))
        assertEquals(2, DesktopLlamaCppEngine.computeOptimalCpuThreads(4))
        assertEquals(2, DesktopLlamaCppEngine.computeOptimalCpuThreads(1))

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var calls = 0
        val fakeEngine = object : DesktopLocalAiEngine {
            override fun generateStream(request: DesktopAiGenerationRequest): Flow<DesktopAiEngineStreamEvent> {
                calls++
                return flowOf(
                    DesktopAiEngineStreamEvent.BackendSelected(DesktopAiBackendType.CPU),
                    DesktopAiEngineStreamEvent.TokenChunk("**ملخص**: نتائج متطابقة."),
                    DesktopAiEngineStreamEvent.Completed
                )
            }
            override fun cancelActiveGeneration() {}
            override fun unloadModel() {}
            override fun isModelLoaded(): Boolean = false
            override fun activeBackend(): DesktopAiBackendType = DesktopAiBackendType.CPU
        }
        val fakeMemory = object : DesktopAiMemoryChecker {
            override fun checkMemoryForModel(modelSizeBytes: Long, isGguf: Boolean): DesktopRamStatus {
                return DesktopRamStatus(8_000_000_000L, 16_000_000_000L, false, 1_000_000_000L, true)
            }
        }
        val model = DesktopLocalAiModelInfo("C:\\models\\qwen.gguf", "qwen.gguf", 500_000_000L, "gguf", 1L)
        val coordinator = DesktopAiReportCoordinator(
            scope = scope,
            engine = fakeEngine,
            memoryChecker = fakeMemory,
            computeDispatcher = Dispatchers.Default,
            initialModel = model
        )

        val results = listOf(
            SearchResult(1L, "C:\\a.xlsx", "ws", "a.xlsx", "ورقة: البيانات، صف: 2", "أحمد\t1000", "أحمد", "البيانات", 2, listOf("الاسم", "القيمة"))
        )
        suspend fun awaitCondition(timeoutMs: Long = 3000L, condition: () -> Boolean) {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (!condition() && System.currentTimeMillis() < deadline) {
                delay(20)
            }
        }

        coordinator.selectTab(DesktopSearchResultsTab.AI, "أحمد", SearchFilter(), results)
        awaitCondition { coordinator.state.value.isGenerationComplete && calls == 1 }

        assertTrue(coordinator.state.value.isGenerationComplete)
        assertEquals("**ملخص**: نتائج متطابقة.", coordinator.state.value.generatedReportText)
        assertEquals(1, calls)

        // Switching back to TABLE then AI hits cache without invoking engine again
        coordinator.selectTab(DesktopSearchResultsTab.TABLE, "أحمد", SearchFilter(), results)
        coordinator.selectTab(DesktopSearchResultsTab.AI, "أحمد", SearchFilter(), results)
        awaitCondition { coordinator.state.value.isFromCache }
        assertEquals(1, calls)
        assertTrue(coordinator.state.value.isFromCache)

        // Style change triggers concise/detailed regeneration
        coordinator.changeReportStyle(DesktopAiReportStyle.DETAILED, "أحمد", SearchFilter(), results)
        awaitCondition { calls == 2 && coordinator.state.value.isGenerationComplete }
        assertEquals(2, calls)

        // Presets codec round-trip
        val preset = DesktopAiInstructionPreset.createCustom("تدقيق مالي", "تحقق من الفواتير")
        val decoded = DesktopAiInstructionPresetCodec.decode(DesktopAiInstructionPresetCodec.encode(listOf(preset)))
        assertEquals(2, decoded.size)
        assertEquals("تدقيق مالي", decoded[1].title)

        scope.cancel()
    }

    @Test
    fun `pre-analyzer keeps stats isolated from llm context`() {
        val results = listOf(
            SearchResult(1L, "C:\\rep.xlsx", "ws", "rep.xlsx", "ورقة: مبيعات، صف: 2", "شركة النور\t500", "النور", "مبيعات", 2, listOf("العميل", "المبلغ"))
        )
        val report = DesktopSearchResultsPreAnalyzer.analyze("النور", results)
        assertEquals(1, report.uiStats.totalRecords)
        assertEquals(1, report.uiStats.totalFiles)
        assertTrue(report.llmPayload.contextText.contains("شركة النور"))
        assertFalse(report.llmPayload.contextText.contains(".xlsx"))
    }

    @Test
    fun `llama engine surfaces GPU backend when gateway reports offload and coordinator preserves throttled stream`() = runBlocking {
        val fakeModel = tempFolder.newFile("qwen_gpu.gguf").apply { writeBytes("GGUF1234".toByteArray()) }
        var capturedThreads = 0
        var capturedCtx = 0
        val gpuGateway = object : DesktopLlamaNativeGateway {
            override fun isNativeAvailable(): Boolean = true
            override fun nativeValidateGgufHeader(filePath: String): Boolean = true
            override fun nativeLoadModel(modelPath: String, nCtx: Int, nThreads: Int, useMmap: Boolean): Long {
                capturedCtx = nCtx
                capturedThreads = nThreads
                return 99L
            }
            override fun nativeIsUsingGpu(handle: Long): Boolean = handle == 99L
            override fun nativeGetHardwareSummary(handle: Long): String = "NVIDIA GeForce MX550 (Vulkan)"
            override fun nativeGetModelDescription(handle: Long): String = "Mock Qwen"
            override fun nativeRequestCancel(handle: Long, sessionId: Long) {}
            override fun nativeUnloadModel(handle: Long) {}
            override fun nativeGenerateStream(
                handle: Long,
                sessionId: Long,
                systemPrompt: String,
                userPrompt: String,
                temperature: Float,
                topP: Float,
                topK: Int,
                repeatPenalty: Float,
                maxTokens: Int,
                callback: DesktopLlamaStreamCallback
            ): Boolean {
                val chunks = listOf("تقرير ", "مفصل ", "سريع ", "ومتكامل", " من ", "كرت ", "الشاشة.")
                for (chunk in chunks) {
                    callback.onTokenBytes(chunk.toByteArray(Charsets.UTF_8))
                }
                callback.onComplete()
                return true
            }
        }

        val memory40Gb = object : DesktopAiMemoryChecker {
            override fun totalPhysicalMemoryBytes(): Long = 40_000_000_000L
            override fun checkMemoryForModel(modelSizeBytes: Long, isGguf: Boolean): DesktopRamStatus {
                return DesktopRamStatus(24_000_000_000L, 40_000_000_000L, false, 1_000_000_000L, true)
            }
        }

        val engine = DesktopLlamaCppEngine(gpuGateway, memory40Gb, Dispatchers.IO)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val modelInfo = DesktopLocalAiModelInfo(fakeModel.absolutePath, "qwen_gpu.gguf", fakeModel.length(), "gguf", 1L)
        val coordinator = DesktopAiReportCoordinator(
            scope = scope,
            engine = engine,
            memoryChecker = memory40Gb,
            computeDispatcher = Dispatchers.Default,
            initialModel = modelInfo
        )

        val results = listOf(
            SearchResult(1L, "C:\\a.xlsx", "ws", "a.xlsx", "ورقة: البيانات، صف: 2", "أحمد\t1000", "أحمد", "البيانات", 2, listOf("الاسم", "القيمة"))
        )
        coordinator.selectTab(DesktopSearchResultsTab.AI, "أحمد", SearchFilter(), results)
        val deadline = System.currentTimeMillis() + 3000L
        while (!coordinator.state.value.isGenerationComplete && System.currentTimeMillis() < deadline) {
            delay(15)
        }

        assertTrue(coordinator.state.value.isGenerationComplete)
        assertEquals(8192, capturedCtx)
        assertEquals(DesktopLlamaCppEngine.computeOptimalCpuThreads(), capturedThreads)
        assertEquals(DesktopAiBackendType.GPU, coordinator.state.value.activeBackend)
        assertEquals("NVIDIA GeForce MX550 (Vulkan)", coordinator.state.value.activeHardwareLabel)
        assertEquals("تقرير مفصل سريع ومتكامل من كرت الشاشة.", coordinator.state.value.generatedReportText)

        // Switching tabs preserves both backend type and GPU hardware summary via cache
        coordinator.selectTab(DesktopSearchResultsTab.TABLE, "أحمد", SearchFilter(), results)
        coordinator.selectTab(DesktopSearchResultsTab.AI, "أحمد", SearchFilter(), results)
        val cacheDeadline = System.currentTimeMillis() + 2000L
        while (!coordinator.state.value.isFromCache && System.currentTimeMillis() < cacheDeadline) {
            delay(15)
        }
        assertTrue(coordinator.state.value.isFromCache)
        assertEquals(DesktopAiBackendType.GPU, coordinator.state.value.activeBackend)
        assertEquals("NVIDIA GeForce MX550 (Vulkan)", coordinator.state.value.activeHardwareLabel)

        scope.cancel()
    }
}
