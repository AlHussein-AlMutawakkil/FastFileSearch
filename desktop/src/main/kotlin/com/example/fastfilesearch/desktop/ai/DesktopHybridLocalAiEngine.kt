package com.example.fastfilesearch.desktop.ai

import kotlinx.coroutines.flow.Flow
import java.util.Locale

class DesktopHybridLocalAiEngine(
    val liteRtEngine: DesktopLocalAiEngine,
    val llamaEngine: DesktopLocalAiEngine
) : DesktopLocalAiEngine {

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

    override fun generateStream(request: DesktopAiGenerationRequest): Flow<DesktopAiEngineStreamEvent> {
        val targetEngine = resolveEngineForPath(request.modelPath)
        val alternateEngine = if (targetEngine === llamaEngine) liteRtEngine else llamaEngine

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

    override fun isModelLoaded(): Boolean {
        return liteRtEngine.isModelLoaded() || llamaEngine.isModelLoaded()
    }

    override fun activeBackend(): DesktopAiBackendType? {
        return when {
            llamaEngine.isModelLoaded() -> llamaEngine.activeBackend()
            liteRtEngine.isModelLoaded() -> liteRtEngine.activeBackend()
            else -> null
        }
    }

    fun resolveEngineForPath(path: String): DesktopLocalAiEngine {
        return if (isGgufPath(path)) llamaEngine else liteRtEngine
    }
}
