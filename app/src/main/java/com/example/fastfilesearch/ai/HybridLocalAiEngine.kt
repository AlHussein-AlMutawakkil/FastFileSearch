package com.example.fastfilesearch.ai

import kotlinx.coroutines.flow.Flow
import java.util.Locale

/**
 * Hybrid Local AI Engine dispatcher that routes inference requests to either:
 * - [LiteRtLmLocalAiEngine] for .litertlm and .task models (NPU/GPU/CPU accelerated)
 * - [LlamaCppLocalAiEngine] for .gguf models (C++ with ARM NEON)
 *
 * Strict Zero-Overlap Guarantee:
 * Before an engine is loaded or executes generation, the alternate engine is synchronously
 * unloaded to ensure both runtimes NEVER coexist in memory simultaneously.
 */
class HybridLocalAiEngine(
    val liteRtEngine: LocalAiEngine,
    val llamaEngine: LocalAiEngine
) : LocalAiEngine {

    companion object {
        fun isGgufPath(path: String): Boolean {
            val lastDot = path.lastIndexOf('.')
            return if (lastDot != -1 && lastDot < path.length - 1) {
                path.substring(lastDot + 1).lowercase(Locale.ROOT) == "gguf"
            } else {
                false
            }
        }
    }

    override fun generateStream(request: AiGenerationRequest): Flow<AiEngineStreamEvent> {
        val targetEngine = resolveEngineForPath(request.modelPath)
        val alternateEngine = if (targetEngine === llamaEngine) liteRtEngine else llamaEngine

        // Zero-Overlap Invariant: Unload the other engine before starting generation
        if (alternateEngine.isModelLoaded()) {
            alternateEngine.unloadModel()
        }

        return targetEngine.generateStream(request)
    }

    override fun cancelActiveGeneration() {
        liteRtEngine.cancelActiveGeneration()
        llamaEngine.cancelActiveGeneration()
    }

    override fun unloadModel() {
        liteRtEngine.unloadModel()
        llamaEngine.unloadModel()
    }

    override fun onTrimMemory(level: Int) {
        liteRtEngine.onTrimMemory(level)
        llamaEngine.onTrimMemory(level)
    }

    override fun isModelLoaded(): Boolean {
        return liteRtEngine.isModelLoaded() || llamaEngine.isModelLoaded()
    }

    override fun activeBackend(): AiBackendType? {
        return when {
            llamaEngine.isModelLoaded() -> llamaEngine.activeBackend()
            liteRtEngine.isModelLoaded() -> liteRtEngine.activeBackend()
            else -> null
        }
    }

    fun getActiveEngineName(modelPath: String?): String {
        if (modelPath.isNullOrBlank()) return "Google LiteRT-LM / llama.cpp"
        return if (isGgufPath(modelPath)) {
            "C++ llama.cpp"
        } else {
            "Google LiteRT-LM"
        }
    }

    fun getActiveEngineSubtitle(modelPath: String?, defaultLiteRtSubtitle: String = "تسريع الرسوميات والمعالج (GPU/CPU)"): String {
        if (modelPath.isNullOrBlank()) return "يدعم ملفات .litertlm و .task و .gguf محلياً 100%"
        return if (isGgufPath(modelPath)) {
            "معالج C++ مع تسريع ARM NEON • تشغيل ملفات GGUF"
        } else {
            defaultLiteRtSubtitle
        }
    }

    fun resolveEngineForPath(path: String): LocalAiEngine {
        return if (isGgufPath(path)) {
            llamaEngine
        } else {
            liteRtEngine
        }
    }
}
