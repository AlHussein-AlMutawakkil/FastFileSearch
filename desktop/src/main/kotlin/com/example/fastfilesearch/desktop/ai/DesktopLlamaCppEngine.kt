package com.example.fastfilesearch.desktop.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class DesktopLlamaCppEngine(
    private val bridge: DesktopLlamaNativeGateway = DefaultDesktopLlamaNativeGateway,
    private val memoryChecker: DesktopAiMemoryChecker? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : DesktopLocalAiEngine {

    private val unloadScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val modelLifecycleMutex = Mutex()
    private val generationMutex = Mutex()

    private val activeHandle = AtomicLong(0L)

    @Volatile
    private var loadedModelPath: String? = null

    @Volatile
    private var loadedBackend: DesktopAiBackendType? = null

    @Volatile
    private var loadedHardwareSummary: String? = null

    private val isGenerating = AtomicBoolean(false)
    private val sessionCounter = AtomicLong(0L)
    private val activeSessionId = AtomicLong(0L)
    private val cancelledUpToSession = AtomicLong(0L)
    private val thoughtFilter = DesktopThoughtStreamCleaner()

    override fun generateStream(request: DesktopAiGenerationRequest): Flow<DesktopAiEngineStreamEvent> = callbackFlow {
        if (!bridge.isNativeAvailable()) {
            throw IllegalStateException("مكتبة تشغيل نماذج GGUF غير متاحة حالياً في هذا التشغيل")
        }

        val sessionId = sessionCounter.incrementAndGet()
        activeSessionId.set(sessionId)
        isGenerating.set(true)
        thoughtFilter.reset()
        val utf8Decoder = DesktopStreamingUtf8Decoder()

        val completionHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                cancelSession(sessionId)
            }
        }

        try {
            if (isSessionCancelled(sessionId)) {
                throw CancellationException("AI generation cancelled before start")
            }

            val handle = ensureModelLoaded(request.modelPath, sessionId)

            if (isSessionCancelled(sessionId)) {
                throw CancellationException("AI generation cancelled during model load")
            }

            val detectedBackend = loadedBackend ?: DesktopAiBackendType.CPU
            val hardwareSummary = loadedHardwareSummary
                ?: if (detectedBackend == DesktopAiBackendType.GPU) "Vulkan GPU" else "CPU"

            trySend(
                DesktopAiEngineStreamEvent.BackendSelected(
                    backend = detectedBackend,
                    fallbackReason = hardwareSummary
                )
            )

            generationMutex.withLock {
                if (isSessionCancelled(sessionId)) {
                    throw CancellationException("AI generation cancelled while waiting for engine")
                }

                val callback = object : DesktopLlamaStreamCallback {
                    override fun onTokenBytes(bytes: ByteArray) {
                        if (isSessionCancelled(sessionId)) return
                        val decodedChunk = utf8Decoder.decode(bytes)
                        if (decodedChunk.isNotEmpty()) {
                            val cleaned = thoughtFilter.filterChunk(decodedChunk)
                            if (cleaned.isNotEmpty()) {
                                trySend(DesktopAiEngineStreamEvent.TokenChunk(cleaned))
                            }
                        }
                    }

                    override fun onComplete() {
                        if (isSessionCancelled(sessionId)) {
                            close()
                            return
                        }
                        val remaining = utf8Decoder.flush()
                        if (remaining.isNotEmpty()) {
                            val cleaned = thoughtFilter.filterChunk(remaining)
                            if (cleaned.isNotEmpty()) {
                                trySend(DesktopAiEngineStreamEvent.TokenChunk(cleaned))
                            }
                        }
                        val flushedThought = thoughtFilter.flush()
                        if (flushedThought.isNotEmpty()) {
                            trySend(DesktopAiEngineStreamEvent.TokenChunk(flushedThought))
                        }
                        trySend(DesktopAiEngineStreamEvent.Completed)
                        close()
                    }

                    override fun onError(errorMsg: String) {
                        close(IllegalStateException(errorMsg))
                    }
                }

                val success = bridge.nativeGenerateStream(
                    handle = handle,
                    sessionId = sessionId,
                    systemPrompt = request.systemPrompt,
                    userPrompt = request.userPrompt,
                    temperature = request.temperature.toFloat().coerceIn(0.01f, 1.5f),
                    topP = request.topP.toFloat().coerceIn(0.1f, 1.0f),
                    topK = request.topK.coerceIn(1, 100),
                    repeatPenalty = 1.1f,
                    maxTokens = request.maxOutputTokens.coerceIn(16, 4096),
                    callback = callback
                )

                if (!success && !isSessionCancelled(sessionId)) {
                    close(IllegalStateException("فشل بدء توليد النص بواسطة محرك llama.cpp"))
                } else {
                    close()
                }
            }
        } catch (ce: CancellationException) {
            close(ce)
        } catch (t: Throwable) {
            close(t)
        } finally {
            completionHandle?.dispose()
            if (activeSessionId.get() == sessionId) {
                isGenerating.set(false)
            }
            close()
        }

        awaitClose {
            if (activeSessionId.get() == sessionId) {
                isGenerating.set(false)
                cancelSession(sessionId)
            }
        }
    }.flowOn(ioDispatcher)

    override fun cancelActiveGeneration() {
        val currentLatest = sessionCounter.get()
        cancelSession(currentLatest)
    }

    override fun unloadModel() {
        val currentLatest = sessionCounter.get()
        updateCancelledUpTo(currentLatest)
        isGenerating.set(false)
        loadedModelPath = null
        loadedBackend = null
        loadedHardwareSummary = null

        val handleToFree = activeHandle.getAndSet(0L)
        if (handleToFree != 0L) {
            bridge.nativeRequestCancel(handleToFree, Long.MAX_VALUE)
            unloadScope.launch {
                modelLifecycleMutex.withLock {
                    bridge.nativeUnloadModel(handleToFree)
                }
            }
        }
    }

    override fun isModelLoaded(): Boolean = activeHandle.get() != 0L

    override fun activeBackend(): DesktopAiBackendType? = loadedBackend

    private fun cancelSession(sessionId: Long) {
        if (sessionId > 0L) {
            updateCancelledUpTo(sessionId)
        }
        if (activeSessionId.get() <= sessionId) {
            isGenerating.set(false)
        }
        val h = activeHandle.get()
        if (h != 0L && sessionId > 0L) {
            bridge.nativeRequestCancel(h, sessionId)
        }
    }

    private fun isSessionCancelled(sessionId: Long): Boolean {
        return cancelledUpToSession.get() >= sessionId
    }

    private fun updateCancelledUpTo(targetSessionId: Long) {
        while (true) {
            val prev = cancelledUpToSession.get()
            if (prev >= targetSessionId) return
            if (cancelledUpToSession.compareAndSet(prev, targetSessionId)) return
        }
    }

    private suspend fun ensureModelLoaded(path: String, sessionId: Long): Long = modelLifecycleMutex.withLock {
        if (isSessionCancelled(sessionId)) {
            throw CancellationException("AI model load cancelled before acquiring handle")
        }

        val currentHandle = activeHandle.get()
        if (currentHandle != 0L && loadedModelPath == path) {
            return@withLock currentHandle
        }

        if (currentHandle != 0L) {
            activeHandle.set(0L)
            loadedModelPath = null
            loadedBackend = null
            loadedHardwareSummary = null
            bridge.nativeRequestCancel(currentHandle, Long.MAX_VALUE)
            bridge.nativeUnloadModel(currentHandle)
        }

        val file = File(path)
        if (!file.exists() || !file.isFile || file.length() <= 0L) {
            throw IllegalArgumentException("ملف النموذج المحدد غير موجود: $path")
        }

        val threads = computeOptimalCpuThreads()

        val totalRamBytes = memoryChecker?.checkMemoryForModel(file.length(), isGguf = true)?.totalRamBytes
            ?: (8L * 1024L * 1024L * 1024L)
        val nCtx = DesktopAiMemoryEvaluator.recommendedMaxNumTokens(totalRamBytes)

        val handle = bridge.nativeLoadModel(
            modelPath = file.absolutePath,
            nCtx = nCtx,
            nThreads = threads,
            useMmap = true
        )

        if (handle == 0L) {
            throw IllegalStateException("تعذر تحميل نموذج GGUF في الذاكرة عبر مكتبة llama.cpp")
        }

        if (isSessionCancelled(sessionId)) {
            bridge.nativeUnloadModel(handle)
            throw CancellationException("AI generation cancelled while model was loading")
        }

        val usingGpu = runCatching { bridge.nativeIsUsingGpu(handle) }.getOrDefault(false)
        val hwSummary = runCatching { bridge.nativeGetHardwareSummary(handle).trim() }
            .getOrDefault("")
            .ifEmpty { if (usingGpu) "Vulkan GPU" else "CPU" }

        loadedBackend = if (usingGpu) DesktopAiBackendType.GPU else DesktopAiBackendType.CPU
        loadedHardwareSummary = hwSummary
        activeHandle.set(handle)
        loadedModelPath = path
        return@withLock handle
    }

    companion object {
        /**
         * Uses half of logical processors (clamped to [2, 6]) so hybrid P/E-core CPUs avoid
         * E-core scheduling bottlenecks and keep Compose UI + Skiko threads completely responsive.
         */
        fun computeOptimalCpuThreads(
            availableProcessors: Int = Runtime.getRuntime().availableProcessors()
        ): Int = (availableProcessors / 2).coerceIn(2, 6)
    }
}
