package com.example.fastfilesearch.desktop.ai

import com.example.fastfilesearch.desktop.model.SearchFilter
import com.example.fastfilesearch.desktop.model.SearchResult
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

class DesktopAiReportCoordinator(
    private val scope: CoroutineScope,
    private val engine: DesktopLocalAiEngine,
    private val memoryChecker: DesktopAiMemoryChecker,
    private val cache: DesktopAiReportCache = DesktopAiReportCache(),
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    initialModel: DesktopLocalAiModelInfo? = null,
    initialInstructionPresets: List<DesktopAiInstructionPreset> = listOf(DesktopAiInstructionPreset.DEFAULT),
    initialActivePresetId: String = DesktopAiInstructionPreset.DEFAULT_PRESET_ID
) {

    private val _state = MutableStateFlow(
        DesktopAiReportUiState(
            importedModel = initialModel,
            instructionPresets = initialInstructionPresets,
            activeInstructionPreset = initialInstructionPresets.firstOrNull { it.id == initialActivePresetId }
                ?: DesktopAiInstructionPreset.DEFAULT
        )
    )
    val state: StateFlow<DesktopAiReportUiState> = _state.asStateFlow()

    private var generationJob: Job? = null
    private var preAnalysisJob: Job? = null
    private var activeContextToken: Long = 0L

    fun onSearchContextInvalidated() {
        activeContextToken++
        cancelActiveJobs()
        _state.update { current ->
            current.copy(
                activeTab = DesktopSearchResultsTab.TABLE,
                preAnalysis = null,
                generatedReportText = "",
                isLoadingModel = false,
                isGenerating = false,
                isGenerationStopped = false,
                isGenerationComplete = false,
                ramWarningStatus = null,
                errorMessage = null,
                isFromCache = false
            )
        }
    }

    companion object {
        internal const val STREAM_UI_THROTTLE_MS = 70L
    }

    fun selectTab(
        tab: DesktopSearchResultsTab,
        query: String,
        searchFilter: SearchFilter,
        displayedResults: List<SearchResult>,
        tableFilterSignature: String = ""
    ) {
        if (_state.value.activeTab == tab && tab == DesktopSearchResultsTab.TABLE) return
        _state.update { it.copy(activeTab = tab) }

        if (tab == DesktopSearchResultsTab.AI && query.isNotBlank() && displayedResults.isNotEmpty()) {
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

    fun changeReportStyle(
        style: DesktopAiReportStyle,
        query: String,
        searchFilter: SearchFilter,
        displayedResults: List<SearchResult>,
        tableFilterSignature: String = ""
    ) {
        if (_state.value.reportStyle == style) return
        cancelActiveJobs()
        _state.update {
            it.copy(
                reportStyle = style,
                isLoadingModel = false,
                isGenerating = false,
                isGenerationStopped = false
            )
        }
        if (_state.value.activeTab == DesktopSearchResultsTab.AI &&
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
        presets: List<DesktopAiInstructionPreset>,
        activePresetId: String
    ) {
        val active = presets.firstOrNull { it.id == activePresetId } ?: DesktopAiInstructionPreset.DEFAULT
        _state.update {
            it.copy(
                instructionPresets = presets,
                activeInstructionPreset = active
            )
        }
    }

    fun changeInstructionPreset(
        preset: DesktopAiInstructionPreset,
        query: String,
        searchFilter: SearchFilter,
        displayedResults: List<SearchResult>,
        tableFilterSignature: String = ""
    ) {
        _state.update { it.copy(activeInstructionPreset = preset) }
        if (_state.value.activeTab == DesktopSearchResultsTab.AI &&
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
        model: DesktopLocalAiModelInfo?,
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
                activeHardwareLabel = null,
                ramWarningStatus = null,
                errorMessage = null,
                isFromCache = false
            )
        }
        if (model != null &&
            _state.value.activeTab == DesktopSearchResultsTab.AI &&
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
            val hostTotalRamBytes = withContext(computeDispatcher) {
                memoryChecker.totalPhysicalMemoryBytes()
                    .takeIf { it > 0L }
                    ?: memoryChecker.checkMemoryForModel(
                        model?.sizeBytes ?: 0L,
                        isGguf = model?.isGguf == true
                    ).totalRamBytes
            }
            if (activeContextToken != contextSnapshotToken) return@launch

            val contextLimits = DesktopAiMemoryEvaluator.recommendedContextLimits(hostTotalRamBytes)
            val preAnalysis = withContext(computeDispatcher) {
                DesktopSearchResultsPreAnalyzer.analyze(
                    query = query,
                    results = displayedResults,
                    maxRecords = contextLimits.first,
                    maxContextTokens = contextLimits.second
                )
            }
            if (activeContextToken != contextSnapshotToken) return@launch

            _state.update { it.copy(preAnalysis = preAnalysis, errorMessage = null) }

            if (model == null) {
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
                DesktopAiReportCache.buildKey(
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
                            activeHardwareLabel = cached.hardwareLabel,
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

            if (!forceRegenerate && (_state.value.isGenerating || _state.value.isLoadingModel)) {
                return@launch
            }

            val ramStatus = if (!engine.isModelLoaded()) {
                withContext(computeDispatcher) {
                    memoryChecker.checkMemoryForModel(model.sizeBytes, isGguf = model.isGguf)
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
                totalRamBytes = ramStatus?.totalRamBytes?.takeIf { it > 0L } ?: hostTotalRamBytes
            )
        }
    }

    private fun startLlmGeneration(
        contextToken: Long,
        cacheKey: DesktopAiReportCacheKey,
        preAnalysis: DesktopPreAnalysisReport,
        model: DesktopLocalAiModelInfo,
        style: DesktopAiReportStyle,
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
                isFromCache = false
            )
        }

        val maxNumTokens = DesktopAiMemoryEvaluator.recommendedMaxNumTokens(totalRamBytes)
        val maxOutputTokens = when {
            style == DesktopAiReportStyle.CONCISE -> when {
                maxNumTokens <= 3072 -> 700
                maxNumTokens <= 4096 -> 750
                else -> 900
            }
            maxNumTokens <= 3072 -> 1100
            maxNumTokens <= 4096 -> 1400
            else -> 1800
        }

        val request = DesktopAiGenerationRequest(
            modelPath = model.path,
            systemPrompt = DesktopAiPromptBuilder.buildSystemPrompt(
                style = style,
                customInstructions = _state.value.activeInstructionPreset.instructions
            ),
            userPrompt = DesktopAiPromptBuilder.buildUserPrompt(preAnalysis.llmPayload, style),
            temperature = 0.18,
            topK = 20,
            topP = 0.9,
            maxNumTokens = maxNumTokens,
            maxOutputTokens = maxOutputTokens
        )

        generationJob = scope.launch {
            val buffer = StringBuilder()
            var selectedBackend: DesktopAiBackendType? = engine.activeBackend()
            var selectedHardwareLabel: String? = null
            var lastUiEmitMs = 0L

            try {
                engine.generateStream(request).collect { event ->
                    if (activeContextToken != contextToken) return@collect
                    when (event) {
                        is DesktopAiEngineStreamEvent.BackendSelected -> {
                            selectedBackend = event.backend
                            selectedHardwareLabel = event.fallbackReason?.trim()?.takeIf { it.isNotEmpty() }
                            _state.update {
                                it.copy(
                                    isLoadingModel = false,
                                    activeBackend = event.backend,
                                    activeHardwareLabel = selectedHardwareLabel
                                )
                            }
                        }

                        is DesktopAiEngineStreamEvent.TokenChunk -> {
                            buffer.append(event.text)
                            val nowMs = System.currentTimeMillis()
                            if (lastUiEmitMs == 0L || nowMs - lastUiEmitMs >= STREAM_UI_THROTTLE_MS) {
                                lastUiEmitMs = nowMs
                                _state.update {
                                    it.copy(
                                        isLoadingModel = false,
                                        generatedReportText = buffer.toString()
                                    )
                                }
                            }
                        }

                        DesktopAiEngineStreamEvent.Completed -> {
                            val finalText = buffer.toString().trim()
                            cache.put(
                                cacheKey,
                                DesktopCachedAiReportEntry(
                                    reportText = finalText,
                                    backendUsed = selectedBackend,
                                    hardwareLabel = selectedHardwareLabel
                                )
                            )
                            _state.update {
                                it.copy(
                                    isLoadingModel = false,
                                    isGenerating = false,
                                    isGenerationStopped = false,
                                    isGenerationComplete = true,
                                    activeBackend = selectedBackend,
                                    activeHardwareLabel = selectedHardwareLabel,
                                    generatedReportText = finalText,
                                    isFromCache = false
                                )
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                if (activeContextToken == contextToken) {
                    val partialText = buffer.toString()
                    _state.update {
                        it.copy(
                            isLoadingModel = false,
                            isGenerating = false,
                            isGenerationStopped = true,
                            generatedReportText = if (partialText.isNotEmpty()) partialText else it.generatedReportText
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
