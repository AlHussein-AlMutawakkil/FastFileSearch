package com.example.fastfilesearch.ai

import kotlinx.coroutines.flow.Flow

enum class AiBackendType(val displayNameArabic: String) {
    GPU("تسريع الرسوميات (GPU)"),
    CPU("المعالج المركزي (CPU)")
}

data class AiGenerationRequest(
    val modelPath: String,
    val systemPrompt: String,
    val userPrompt: String,
    val temperature: Double = 0.1,
    val topK: Int = 20,
    val topP: Double = 0.9,
    val maxNumTokens: Int = 4096,
    val maxOutputTokens: Int = 1024
)

sealed interface AiEngineStreamEvent {
    data class BackendSelected(
        val backend: AiBackendType,
        val fallbackReason: String? = null
    ) : AiEngineStreamEvent

    data class TokenChunk(val text: String) : AiEngineStreamEvent
    data object Completed : AiEngineStreamEvent
}

/**
 * Abstract boundary separating UI/ViewModel from the underlying on-device LLM runtime (LiteRT-LM).
 */
interface LocalAiEngine {
    fun generateStream(request: AiGenerationRequest): Flow<AiEngineStreamEvent>
    fun cancelActiveGeneration()
    fun unloadModel()
    fun onTrimMemory(level: Int)
    fun isModelLoaded(): Boolean
    fun activeBackend(): AiBackendType?
}
