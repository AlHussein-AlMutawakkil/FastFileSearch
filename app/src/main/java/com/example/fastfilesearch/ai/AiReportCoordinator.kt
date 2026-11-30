package com.example.fastfilesearch.ai

import com.example.fastfilesearch.model.SearchFilter
import com.example.fastfilesearch.model.SearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SearchResultsTab {
    TABLE,
    AI
}

data class AiReportUiState(
    val activeTab: SearchResultsTab = SearchResultsTab.TABLE,
    val reportStyle: AiReportStyle = AiReportStyle.CONCISE,
    val instructionPresets: List<AiInstructionPreset> = listOf(AiInstructionPreset.DEFAULT),
    val activeInstructionPreset: AiInstructionPreset = AiInstructionPreset.DEFAULT,
    val importedModel: LocalAiModelInfo? = null,
    val isImportingModel: Boolean = false,
    val importProgress: Float = 0f,
    val importStatusText: String = "",
    val preAnalysis: PreAnalysisReport? = null,
    val generatedReportText: String = "",
    val isLoadingModel: Boolean = false,
    val isGenerating: Boolean = false,
    val isGenerationStopped: Boolean = false,
    val isGenerationComplete: Boolean = false,
    val activeBackend: AiBackendType? = null,
    val backendFallbackNote: String? = null,
    val ramWarningStatus: RamStatus? = null,
    val errorMessage: String? = null,
    val isFromCache: Boolean = false
)

/**
 * Pure Kotlin state machine & coordinator managing:
 * - Bottom tab selection (defaults to TABLE on every new search)
 * - Lazy pre-analysis & LLM triggering ONLY when AI tab is selected
 * - In-memory cache lookup & invalidation
 * - Streaming generation, instant stop/cancel, RAM check warning, and zero-idle unloading
 */
class AiReportCoordinator(
    private val scope: CoroutineScope,
    private val engine: LocalAiEngine,
    private val memoryChecker: AiMemoryChecker,
    private val cache: AiReportCache = AiReportCache(),
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    initialModel: LocalAiModelInfo? = null,
    initialInstructionPresets: List<AiInstructionPreset> = listOf(AiInstructionPreset.DEFAULT),
    initialActivePresetId: String = AiInstructionPreset.DEFAULT_PRESET_ID
) {

    private val _state = MutableStateFlow(
        AiReportUiState(
            importedModel = initialModel,
            instructionPresets = initialInstructionPresets,
            activeInstructionPreset = initialInstructionPresets.firstOrNull { it.id == initialActivePresetId }
                ?: AiInstructionPreset.DEFAULT
        )
    )
    val state: StateFlow<AiReportUiState> = _state.asStateFlow()

    private var generationJob: Job? = null
    private var preAnalysisJob: Job? = null
    private var activeContextToken: Long = 0L

    fun onSearchContextInvalidated() {
        activeContextToken++
        cancelActiveJobs()
        _state.update { current ->
            current.copy(
                activeTab = SearchResultsTab.TABLE,
                preAnalysis = null,
                generatedReportText = "",
                isLoadingModel = false,
                isGenerating = false,
                isGenerationStopped = false,
                isGenerationComplete = false,
                backendFallbackNote = null,
                ramWarningStatus = null,
                errorMessage = null,
                isFromCache = false
            )
        }
    }

    fun selectTab(
        tab: SearchResultsTab,
        query: String,
        searchFilter: SearchFilter,
        displayedResults: List<SearchResult>,
        tableFilterSignature: String = ""
    ) {
        if (tab == SearchResultsTab.TABLE) {
            // Leaving AI tab cancels active generation immediately without losing cached complete report
            if (_state.value.isGenerating || _state.value.isLoadingModel) {
                stopGeneration()
            }
            _state.update { it.copy(activeTab = SearchResultsTab.TABLE) }
            return
        }

        _state.update { it.copy(activeTab = SearchResultsTab.AI) }
        if (query.isBlank() || displayedResults.isEmpty()) return

        triggerAnalysisForCurrentTab(
            query = query,
            searchFilter = searchFilter,
            displayedResults = displayedResults,
            tableFilterSignature = tableFilterSignature,
            forceRegenerate = false,
            ignoreRamWarning = false
        )
    }

    fun changeReportStyle(
        style: AiReportStyle,
        query: String,
        searchFilter: SearchFilter,
        displayedResults: List<SearchResult>,
        tableFilterSignature: String = ""
    ) {
        if (_state.value.reportStyle == style) return
        stopGeneration()
        _state.update {
            it.copy(
                reportStyle = style,
                generatedReportText = "",
                isGenerationStopped = false,
                isGenerationComplete = false,
                ramWarningStatus = null,
                errorMessage = null,
                isFromCache = false
            )
        }
        if (_state.value.activeTab == SearchResultsTab.AI &&
            query.isNotBlank() &&
            displayedResults.isNotEmpty()
        ) {
            triggerAnalysisForCurrentTab(
                query = query,
                searchFilter = searchFilter,
                displayedResults = displayedResults,
                tableFilterSignature = tableFilterSignature,
                forceRegenerate = false,
                ignoreRamWarning = false
            )
        }
    }

    fun setInstructionPresets(
        presets: List<AiInstructionPreset>,
        activePresetId: String
    ) {
        val active = presets.firstOrNull { it.id == activePresetId } ?: AiInstructionPreset.DEFAULT
        _state.update {
            it.copy(
                instructionPresets = presets,
                activeInstructionPreset = active
            )
        }
    }

    fun changeInstructionPreset(
        preset: AiInstructionPreset,
        query: String,
        searchFilter: SearchFilter,
        displayedResults: List<SearchResult>,
        tableFilterSignature: String = ""
    ) {
        _state.update { it.copy(activeInstructionPreset = preset) }
        if (_state.value.activeTab == SearchResultsTab.AI &&
            query.isNotBlank() &&
            displayedResults.isNotEmpty()
        ) {
            triggerAnalysisForCurrentTab(
                query = query,
                searchFilter = searchFilter,
                displayedResults = displayedResults,
                tableFilterSignature = tableFilterSignature,
                forceRegenerate = false,
                ignoreRamWarning = false
            )
        }
    }

    fun regenerateReport(
        query: String,
        searchFilter: SearchFilter,
        displayedResults: List<SearchResult>,
        tableFilterSignature: String = ""
    ) {
        if (query.isBlank() || displayedResults.isEmpty()) return
        triggerAnalysisForCurrentTab(
            query = query,
            searchFilter = searchFilter,
            displayedResults = displayedResults,
            tableFilterSignature = tableFilterSignature,
            forceRegenerate = true,
            ignoreRamWarning = false
        )
    }

    fun proceedDespiteLowRam(
        query: String,
        searchFilter: SearchFilter,
        displayedResults: List<SearchResult>,
        tableFilterSignature: String = ""
    ) {
        if (query.isBlank() || displayedResults.isEmpty()) return
        triggerAnalysisForCurrentTab(
            query = query,
            searchFilter = searchFilter,
            displayedResults = displayedResults,
            tableFilterSignature = tableFilterSignature,
            forceRegenerate = true,
            ignoreRamWarning = true
        )
    }

    fun stopGeneration() {
        val wasRunning = _state.value.isGenerating || _state.value.isLoadingModel
        cancelActiveJobs()
        if (wasRunning) {
            _state.update {
                it.copy(
                    isLoadingModel = false,
                    isGenerating = false,
                    isGenerationStopped = true
                )
            }
        }
    }

    fun updateImportProgress(isImporting: Boolean, progress: Float = 0f, statusText: String = "") {
        _state.update {
            it.copy(
                isImportingModel = isImporting,
                importProgress = progress,
                importStatusText = statusText
            )
        }
    }

    fun onModelUpdated(
        model: LocalAiModelInfo?,
        query: String,
        searchFilter: SearchFilter,
        displayedResults: List<SearchResult>,
        tableFilterSignature: String = ""
    ) {
        stopGeneration()
        engine.unloadModel()
        cache.clear()
        _state.update {
            it.copy(
                importedModel = model,
                isImportingModel = false,
                importProgress = 0f,
                importStatusText = "",
                generatedReportText = "",
                isLoadingModel = false,
                isGenerating = false,
                isGenerationStopped = false,
                isGenerationComplete = false,
                activeBackend = null,
                backendFallbackNote = null,
                ramWarningStatus = null,
                errorMessage = null,
                isFromCache = false
            )
        }
        if (model != null &&
            _state.value.activeTab == SearchResultsTab.AI &&
            query.isNotBlank() &&
            displayedResults.isNotEmpty()
        ) {
            triggerAnalysisForCurrentTab(
                query = query,
                searchFilter = searchFilter,
                displayedResults = displayedResults,
                tableFilterSignature = tableFilterSignature,
                forceRegenerate = false,
                ignoreRamWarning = false
            )
        }
    }

    fun onUnloadRequested() {
        stopGeneration()
        engine.unloadModel()
    }

    fun onTrimMemory(level: Int) {
        if (LocalAiTrimPolicy.shouldStopActiveWorkOnTrim(level) &&
            (_state.value.isGenerating || _state.value.isLoadingModel)
        ) {
            stopGeneration()
        }
        engine.onTrimMemory(level)
    }

    fun release() {
        cancelActiveJobs()
        engine.unloadModel()
        cache.clear()
    }

    private fun cancelActiveJobs() {
        generationJob?.cancel()
        generationJob = null
        preAnalysisJob?.cancel()
        preAnalysisJob = null
        engine.cancelActiveGeneration()
    }

    private fun triggerAnalysisForCurrentTab(
        query: String,
        searchFilter: SearchFilter,
        displayedResults: List<SearchResult>,
        tableFilterSignature: String,
        forceRegenerate: Boolean,
        ignoreRamWarning: Boolean
    ) {
        val currentState = _state.value
        val model = currentState.importedModel
        val style = currentState.reportStyle
        val contextSnapshotToken = activeContextToken

        preAnalysisJob?.cancel()
        if (forceRegenerate) {
            cancelActiveJobs()
        }

        preAnalysisJob = scope.launch {
            val preAnalysis = withContext(computeDispatcher) {
                SearchResultsPreAnalyzer.analyze(query = query, results = displayedResults)
            }
            if (activeContextToken != contextSnapshotToken) return@launch

            _state.update { it.copy(preAnalysis = preAnalysis, errorMessage = null) }

            if (model == null) {
                // Fast Kotlin statistical report only (no model imported yet)
                _state.update {
                    it.copy(
                        generatedReportText = "",
                        isLoadingModel = false,
                        isGenerating = false,
                        isGenerationStopped = false,
                        isGenerationComplete = false,
                        ramWarningStatus = null,
                        isFromCache = false
                    )
                }
                return@launch
            }

            val modelId = "${model.fileName}:${model.sizeBytes}"
            val activePreset = _state.value.activeInstructionPreset
            val cacheKey = withContext(computeDispatcher) {
                AiReportCache.buildKey(
                    query = query,
                    searchFilter = searchFilter,
                    tableFilterSignature = tableFilterSignature,
                    results = displayedResults,
                    reportStyle = style,
                    modelIdentifier = modelId,
                    instructionsPresetId = activePreset.id
                )
            }
            if (activeContextToken != contextSnapshotToken) return@launch

            if (!forceRegenerate) {
                val cached = cache.get(cacheKey)
                if (cached != null) {
                    _state.update {
                        it.copy(
                            generatedReportText = cached.reportText,
                            activeBackend = cached.backendUsed,
                            backendFallbackNote = cached.fallbackNote,
                            isLoadingModel = false,
                            isGenerating = false,
                            isGenerationStopped = false,
                            isGenerationComplete = true,
                            ramWarningStatus = null,
                            errorMessage = null,
                            isFromCache = true
                        )
                    }
                    return@launch
                }
            }

            // Avoid restarting duplicate job if already generating exact same context
            if (!forceRegenerate && (_state.value.isGenerating || _state.value.isLoadingModel)) {
                return@launch
            }

            // Check RAM and resolve safe KV token limits when model is not already loaded in RAM
            val ramStatus = if (!engine.isModelLoaded()) {
                withContext(computeDispatcher) {
                    memoryChecker.checkMemoryForModel(model.sizeBytes)
                }.also {
                    if (activeContextToken != contextSnapshotToken) return@launch
                }
            } else {
                null
            }

            if (ramStatus != null && !ignoreRamWarning && !ramStatus.isSufficient) {
                _state.update {
                    it.copy(
                        ramWarningStatus = ramStatus,
                        isLoadingModel = false,
                        isGenerating = false,
                        isGenerationStopped = false,
                        isGenerationComplete = false,
                        errorMessage = null
                    )
                }
                return@launch
            }

            startLlmGeneration(
                contextToken = contextSnapshotToken,
                cacheKey = cacheKey,
                preAnalysis = preAnalysis,
                model = model,
                style = style,
                totalRamBytes = ramStatus?.totalRamBytes ?: 0L
            )
        }
    }

    private fun startLlmGeneration(
        contextToken: Long,
        cacheKey: AiReportCacheKey,
        preAnalysis: PreAnalysisReport,
        model: LocalAiModelInfo,
        style: AiReportStyle,
        totalRamBytes: Long
    ) {
        generationJob?.cancel()
        engine.cancelActiveGeneration()

        val alreadyLoaded = engine.isModelLoaded()
        _state.update {
            it.copy(
                isLoadingModel = !alreadyLoaded,
                isGenerating = true,
                isGenerationStopped = false,
                isGenerationComplete = false,
                generatedReportText = "",
                ramWarningStatus = null,
                errorMessage = null,
                backendFallbackNote = null,
                isFromCache = false
            )
        }

        val maxNumTokens = AiMemoryEvaluator.recommendedMaxNumTokens(totalRamBytes)
        val maxOutputTokens = when {
            style == AiReportStyle.CONCISE -> if (maxNumTokens <= 3072) 700 else 750
            maxNumTokens <= 3072 -> 1100
            else -> 1400
        }

        val request = AiGenerationRequest(
            modelPath = model.path,
            systemPrompt = AiPromptBuilder.buildSystemPrompt(
                style = style,
                customInstructions = _state.value.activeInstructionPreset.instructions
            ),
            userPrompt = AiPromptBuilder.buildUserPrompt(preAnalysis.llmPayload, style),
            temperature = 0.18,
            topK = 20,
            topP = 0.9,
            maxNumTokens = maxNumTokens,
            maxOutputTokens = maxOutputTokens
        )

        generationJob = scope.launch {
            val buffer = StringBuilder()
            var selectedBackend: AiBackendType? = engine.activeBackend()
            var fallbackNote: String? = null

            try {
                engine.generateStream(request).collect { event ->
                    if (activeContextToken != contextToken) return@collect
                    when (event) {
                        is AiEngineStreamEvent.BackendSelected -> {
                            selectedBackend = event.backend
                            fallbackNote = event.fallbackReason?.let {
                                "تعذر تفعيل GPU على هذا الجهاز، تم التحويل تلقائياً إلى المعالج المركزي (CPU)."
                            }
                            _state.update {
                                it.copy(
                                    isLoadingModel = false,
                                    activeBackend = event.backend,
                                    backendFallbackNote = fallbackNote
                                )
                            }
                        }

                        is AiEngineStreamEvent.TokenChunk -> {
                            buffer.append(event.text)
                            _state.update {
                                it.copy(
                                    isLoadingModel = false,
                                    generatedReportText = buffer.toString()
                                )
                            }
                        }

                        AiEngineStreamEvent.Completed -> {
                            val finalText = buffer.toString().trim()
                            cache.put(
                                cacheKey,
                                CachedAiReportEntry(
                                    reportText = finalText,
                                    backendUsed = selectedBackend,
                                    fallbackNote = fallbackNote
                                )
                            )
                            _state.update {
                                it.copy(
                                    isLoadingModel = false,
                                    isGenerating = false,
                                    isGenerationStopped = false,
                                    isGenerationComplete = true,
                                    generatedReportText = finalText,
                                    isFromCache = false
                                )
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                if (activeContextToken == contextToken) {
                    _state.update {
                        it.copy(
                            isLoadingModel = false,
                            isGenerating = false,
                            isGenerationStopped = true
                        )
                    }
                }
                throw ce
            } catch (t: Throwable) {
                if (activeContextToken == contextToken) {
                    _state.update {
                        it.copy(
                            isLoadingModel = false,
                            isGenerating = false,
                            isGenerationStopped = false,
                            isGenerationComplete = false,
                            errorMessage = "تعذر إتمام التقرير الذكي: ${t.localizedMessage ?: "خطأ غير متوقع أثناء التشغيل المحلي"}"
                        )
                    }
                }
            }
        }
    }
}
