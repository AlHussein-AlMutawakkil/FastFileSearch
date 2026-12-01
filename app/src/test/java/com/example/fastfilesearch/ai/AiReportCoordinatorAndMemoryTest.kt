package com.example.fastfilesearch.ai

import android.content.ComponentCallbacks2
import com.example.fastfilesearch.model.SearchFilter
import com.example.fastfilesearch.model.SearchResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiReportCoordinatorAndMemoryTest {

    private class FakeLocalAiEngine(
        private val delayPerTokenMs: Long = 0L,
        private val tokens: List<String> = listOf(
            "تقرير تحليلي ذكي حول الموظف أحمد\n",
            "- تم التحقق من الراتب والبيانات المالية.",
            ""
        )
    ) : LocalAiEngine {
        var generateCallCount = 0
        var cancelCallCount = 0
        var unloadCallCount = 0
        var lastRequest: AiGenerationRequest? = null
        var loaded = false

        override fun generateStream(request: AiGenerationRequest): Flow<AiEngineStreamEvent> = flow {
            generateCallCount++
            lastRequest = request
            loaded = true
            emit(AiEngineStreamEvent.BackendSelected(AiBackendType.GPU))
            for (token in tokens) {
                if (delayPerTokenMs > 0L) delay(delayPerTokenMs)
                emit(AiEngineStreamEvent.TokenChunk(token))
            }
            emit(AiEngineStreamEvent.Completed)
        }

        override fun cancelActiveGeneration() {
            cancelCallCount++
        }

        override fun unloadModel() {
            unloadCallCount++
            loaded = false
        }

        override fun onTrimMemory(level: Int) {
            unloadModel()
        }

        override fun isModelLoaded(): Boolean = loaded
        override fun activeBackend(): AiBackendType? = if (loaded) AiBackendType.GPU else null
    }

    private class FakeAiMemoryChecker(
        var ramStatus: RamStatus
    ) : AiMemoryChecker {
        override fun checkMemoryForModel(modelSizeBytes: Long, isGguf: Boolean): RamStatus = ramStatus
        override fun checkMemoryForModel(modelSizeBytes: Long): RamStatus = ramStatus
    }

    private val sampleResults = listOf(
        SearchResult(
            id = 1L,
            fileUri = "uri://file",
            fileName = "ملف.xlsx",
            location = "ورقة: 1، صف: 2",
            snippet = "أحمد\t1000",
            query = "أحمد",
            sheetName = "ورقة 1",
            rowNumber = 2,
            columnHeaders = listOf("الاسم", "القيمة")
        )
    )

    private val dummyModel = LocalAiModelInfo(
        path = "/tmp/gemma4.litertlm",
        fileName = "gemma-4-E2B.litertlm",
        sizeBytes = 1024L * 1024L * 1024L,
        formatExtension = "litertlm",
        importedAt = 1L
    )

    private val abundantRam = AiMemoryEvaluator.evaluate(
        availableRamBytes = 4L * 1024L * 1024L * 1024L,
        totalRamBytes = 8L * 1024L * 1024L * 1024L,
        isLowMemory = false,
        modelSizeBytes = dummyModel.sizeBytes
    )

    private val tightRam = AiMemoryEvaluator.evaluate(
        availableRamBytes = 350L * 1024L * 1024L,
        totalRamBytes = 4L * 1024L * 1024L * 1024L,
        isLowMemory = false,
        modelSizeBytes = dummyModel.sizeBytes
    )

    @Test
    fun testDefaultTabIsTableAndAiOnlyRunsWhenAiTabIsSelected() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val engine = FakeLocalAiEngine()
        val coordinator = AiReportCoordinator(
            scope = scope,
            engine = engine,
            memoryChecker = FakeAiMemoryChecker(abundantRam),
            computeDispatcher = Dispatchers.Unconfined,
            initialModel = dummyModel
        )

        // Default state is TABLE and engine is untouched
        assertEquals(SearchResultsTab.TABLE, coordinator.state.value.activeTab)
        assertEquals(0, engine.generateCallCount)
        assertNull(coordinator.state.value.preAnalysis)

        // Selecting AI tab runs pre-analyzer & triggers LLM with temperature = 0.18
        coordinator.selectTab(
            tab = SearchResultsTab.AI,
            query = "أحمد",
            searchFilter = SearchFilter(),
            displayedResults = sampleResults
        )
        delay(50)

        assertEquals(SearchResultsTab.AI, coordinator.state.value.activeTab)
        assertEquals(1, engine.generateCallCount)
        assertEquals(0.18, engine.lastRequest?.temperature ?: -1.0, 0.0001)
        assertFalse((engine.lastRequest?.userPrompt ?: "").contains("[#1]"))
        assertTrue((engine.lastRequest?.userPrompt ?: "").contains("سياق البيانات"))
        assertFalse((engine.lastRequest?.userPrompt ?: "").contains(".xlsx"))
        assertTrue(coordinator.state.value.isGenerationComplete)
        assertFalse(coordinator.state.value.isFromCache)
        assertTrue(coordinator.state.value.generatedReportText.contains("تقرير تحليلي"))

        // Switching back to TABLE and returning to AI hits cache without re-running engine
        coordinator.selectTab(
            tab = SearchResultsTab.TABLE,
            query = "أحمد",
            searchFilter = SearchFilter(),
            displayedResults = sampleResults
        )
        assertEquals(SearchResultsTab.TABLE, coordinator.state.value.activeTab)

        coordinator.selectTab(
            tab = SearchResultsTab.AI,
            query = "أحمد",
            searchFilter = SearchFilter(),
            displayedResults = sampleResults
        )
        delay(30)
        assertEquals(1, engine.generateCallCount)
        assertTrue(coordinator.state.value.isFromCache)

        // New search invalidates active context and returns tab automatically to TABLE
        coordinator.onSearchContextInvalidated()
        assertEquals(SearchResultsTab.TABLE, coordinator.state.value.activeTab)
        assertEquals("", coordinator.state.value.generatedReportText)
        assertNull(coordinator.state.value.preAnalysis)
    }

    @Test
    fun testNoImportedModelShowsPreAnalysisWithoutCallingEngine() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val engine = FakeLocalAiEngine()
        val coordinator = AiReportCoordinator(
            scope = scope,
            engine = engine,
            memoryChecker = FakeAiMemoryChecker(abundantRam),
            computeDispatcher = Dispatchers.Unconfined,
            initialModel = null
        )

        coordinator.selectTab(
            tab = SearchResultsTab.AI,
            query = "أحمد",
            searchFilter = SearchFilter(),
            displayedResults = sampleResults
        )
        delay(30)

        assertEquals(0, engine.generateCallCount)
        assertNotNull(coordinator.state.value.preAnalysis)
        assertEquals(1, coordinator.state.value.preAnalysis?.uiStats?.totalRecords)
        assertEquals("", coordinator.state.value.generatedReportText)
    }

    @Test
    fun testLeavingAiTabOrStopCancelsActiveGeneration() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val engine = FakeLocalAiEngine(delayPerTokenMs = 120L)
        val coordinator = AiReportCoordinator(
            scope = scope,
            engine = engine,
            memoryChecker = FakeAiMemoryChecker(abundantRam),
            computeDispatcher = Dispatchers.Unconfined,
            initialModel = dummyModel
        )

        coordinator.selectTab(
            tab = SearchResultsTab.AI,
            query = "أحمد",
            searchFilter = SearchFilter(),
            displayedResults = sampleResults
        )
        delay(80)
        assertTrue(coordinator.state.value.isGenerating)

        // Leaving AI tab back to TABLE cancels active generation immediately
        coordinator.selectTab(
            tab = SearchResultsTab.TABLE,
            query = "أحمد",
            searchFilter = SearchFilter(),
            displayedResults = sampleResults
        )
        assertEquals(SearchResultsTab.TABLE, coordinator.state.value.activeTab)
        assertFalse(coordinator.state.value.isGenerating)
        assertTrue(engine.cancelCallCount > 0)
    }

    @Test
    fun testInsufficientRamShowsPoliteWarningBeforeLoadingAndAllowsOverride() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val engine = FakeLocalAiEngine()
        val coordinator = AiReportCoordinator(
            scope = scope,
            engine = engine,
            memoryChecker = FakeAiMemoryChecker(tightRam),
            computeDispatcher = Dispatchers.Unconfined,
            initialModel = dummyModel
        )

        coordinator.selectTab(
            tab = SearchResultsTab.AI,
            query = "أحمد",
            searchFilter = SearchFilter(),
            displayedResults = sampleResults
        )
        delay(30)

        assertEquals(0, engine.generateCallCount)
        assertNotNull(coordinator.state.value.ramWarningStatus)
        assertFalse(coordinator.state.value.ramWarningStatus?.isSufficient ?: true)

        coordinator.proceedDespiteLowRam(
            query = "أحمد",
            searchFilter = SearchFilter(),
            displayedResults = sampleResults
        )
        delay(30)

        assertNull(coordinator.state.value.ramWarningStatus)
        assertEquals(1, engine.generateCallCount)
        assertTrue(coordinator.state.value.isGenerationComplete)
    }

    @Test
    fun testModelFileExtensionValidator() {
        assertTrue(LocalModelValidator.isSupportedModelFileName("gemma-4-E2B-it.litertlm"))
        assertTrue(LocalModelValidator.isSupportedModelFileName("Qwen2.5-1.5B.TASK"))
        assertFalse(LocalModelValidator.isSupportedModelFileName("document.pdf"))
        assertFalse(LocalModelValidator.isSupportedModelFileName("weights.bin"))
        assertFalse(LocalModelValidator.isSupportedModelFileName("no_extension"))
    }

    @Suppress("DEPRECATION")
    @Test
    fun testTrimMemoryPolicyProtectsActiveForegroundGenerationAndFreesIdleOrBackground() {
        // Running pressure levels (5, 10) must never abort foreground model usage
        assertFalse(LocalAiTrimPolicy.shouldStopActiveWorkOnTrim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
        assertFalse(LocalAiTrimPolicy.shouldStopActiveWorkOnTrim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
        assertFalse(LocalAiTrimPolicy.shouldStopActiveWorkOnTrim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
        assertFalse(LocalAiTrimPolicy.shouldStopActiveWorkOnTrim(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))

        assertFalse(LocalAiTrimPolicy.shouldUnloadOnTrim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE, isOperationActive = false))
        assertFalse(LocalAiTrimPolicy.shouldUnloadOnTrim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW, isOperationActive = false))
        assertFalse(LocalAiTrimPolicy.shouldUnloadOnTrim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL, isOperationActive = true))
        assertTrue(LocalAiTrimPolicy.shouldUnloadOnTrim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL, isOperationActive = false))
        assertTrue(LocalAiTrimPolicy.shouldUnloadOnTrim(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, isOperationActive = false))

        // Background trim (40+) always stops work & unloads
        assertTrue(LocalAiTrimPolicy.shouldStopActiveWorkOnTrim(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND))
        assertTrue(LocalAiTrimPolicy.shouldUnloadOnTrim(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND, isOperationActive = true))
        assertTrue(LocalAiTrimPolicy.shouldUnloadOnTrim(ComponentCallbacks2.TRIM_MEMORY_COMPLETE, isOperationActive = true))
    }

    @Suppress("DEPRECATION")
    @Test
    fun testCoordinatorIgnoresRunningTrimDuringGenerationAndStopsOnBackgroundTrim() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val engine = FakeLocalAiEngine(delayPerTokenMs = 120L)
        val coordinator = AiReportCoordinator(
            scope = scope,
            engine = engine,
            memoryChecker = FakeAiMemoryChecker(abundantRam),
            computeDispatcher = Dispatchers.Unconfined,
            initialModel = dummyModel
        )

        coordinator.selectTab(
            tab = SearchResultsTab.AI,
            query = "أحمد",
            searchFilter = SearchFilter(),
            displayedResults = sampleResults
        )
        delay(80)
        assertTrue(coordinator.state.value.isGenerating)
        val cancelCallsBeforeTrim = engine.cancelCallCount

        // Running-critical memory pressure in foreground must not interrupt generation
        coordinator.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertTrue(coordinator.state.value.isGenerating)
        assertEquals(cancelCallsBeforeTrim, engine.cancelCallCount)

        // Background trim stops generation cleanly
        coordinator.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        assertFalse(coordinator.state.value.isGenerating)
        assertTrue(engine.cancelCallCount > cancelCallsBeforeTrim)
    }

    @Test
    fun testRecommendedMaxNumTokensAdaptsFor6GbRamDevices() {
        val sixGbBytes = 6L * 1024L * 1024L * 1024L
        val eightGbBytes = 8L * 1024L * 1024L * 1024L
        assertEquals(3072, AiMemoryEvaluator.recommendedMaxNumTokens(sixGbBytes))
        assertEquals(4096, AiMemoryEvaluator.recommendedMaxNumTokens(eightGbBytes))
        assertEquals(4096, AiMemoryEvaluator.recommendedMaxNumTokens(0L))
    }
}
