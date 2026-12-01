package com.example.fastfilesearch.ai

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

/**
 * Local AI engine implementation backed by C++ llama.cpp via JNI.
 * Supports running .gguf quantized models 100% offline with ARM NEON acceleration.
 * - Threading: All native load, inference, and unload operations run strictly off Main Thread on [ioDispatcher].
 * - Cancellation: Non-blocking session-scoped cancellation propagates directly into ggml's abort_callback.
 * - Unloading: [unloadModel] signals immediate abort without blocking caller and frees native memory in background.
 * - Context: Dynamic n_ctx (3072 for <=6GB RAM devices, 4096 for higher devices).
 * - Streaming: Emits raw token bytes through StreamingUtf8Decoder and ThoughtStreamCleaner.
 */
class LlamaCppLocalAiEngine(
    private val bridge: LlamaNativeGateway = DefaultLlamaNativeGateway,
    private val memoryChecker: AiMemoryChecker? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : LocalAiEngine {

    private val unloadScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val modelLifecycleMutex = Mutex()
    private val generationMutex = Mutex()

    private val activeHandle = AtomicLong(0L)

    @Volatile
    private var loadedModelPath: String? = null

    private val isGenerating = AtomicBoolean(false)
    private val sessionCounter = AtomicLong(0L)
    private val activeSessionId = AtomicLong(0L)
    private val cancelledUpToSession = AtomicLong(0L)
    private val thoughtFilter = ThoughtStreamCleaner()

    override fun generateStream(request: AiGenerationRequest): Flow<AiEngineStreamEvent> = callbackFlow {
        val sessionId = sessionCounter.incrementAndGet()
        activeSessionId.set(sessionId)
        isGenerating.set(true)
        thoughtFilter.reset()
        val utf8Decoder = StreamingUtf8Decoder()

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

            trySend(
                AiEngineStreamEvent.BackendSelected(
                    backend = AiBackendType.CPU,
                    fallbackReason = "محرك C++ llama.cpp • تسريع معالج ARM NEON"
                )
            )

            generationMutex.withLock {
                if (isSessionCancelled(sessionId)) {
                    throw CancellationException("AI generation cancelled while waiting for engine")
                }

                val callback = object : LlamaStreamCallback {
                    override fun onTokenBytes(bytes: ByteArray) {
                        if (isSessionCancelled(sessionId)) return
                        val decodedChunk = utf8Decoder.decode(bytes)
                        if (decodedChunk.isNotEmpty()) {
                            val cleaned = thoughtFilter.filterChunk(decodedChunk)
                            if (cleaned.isNotEmpty()) {
                                trySend(AiEngineStreamEvent.TokenChunk(cleaned))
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
                                trySend(AiEngineStreamEvent.TokenChunk(cleaned))
                            }
                        }
                        val flushedThought = thoughtFilter.flush()
                        if (flushedThought.isNotEmpty()) {
                            trySend(AiEngineStreamEvent.TokenChunk(flushedThought))
                        }
                        trySend(AiEngineStreamEvent.Completed)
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

        val handleToFree = activeHandle.getAndSet(0L)
        if (handleToFree != 0L) {
            // Non-blocking abort signal so any active ggml compute unwinds immediately
            bridge.nativeRequestCancel(handleToFree, Long.MAX_VALUE)
            // Actual mutex-guarded native free always executes on background ioDispatcher
            unloadScope.launch {
                modelLifecycleMutex.withLock {
                    bridge.nativeUnloadModel(handleToFree)
                }
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        val busy = isGenerating.get()
        if (LocalAiTrimPolicy.shouldUnloadOnTrim(level, isOperationActive = busy)) {
            unloadModel()
        }
    }

    override fun isModelLoaded(): Boolean = activeHandle.get() != 0L

    override fun activeBackend(): AiBackendType = AiBackendType.CPU

    fun getLoadedModelPath(): String? = loadedModelPath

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
            bridge.nativeRequestCancel(currentHandle, Long.MAX_VALUE)
            bridge.nativeUnloadModel(currentHandle)
        }

        val file = File(path)
        if (!file.exists() || !file.isFile || file.length() <= 0L) {
            throw IllegalArgumentException("ملف النموذج المحدد غير موجود: $path")
        }

        val availableCores = Runtime.getRuntime().availableProcessors()
        val threads = (availableCores - 1).coerceIn(2, 4)

        val totalRamBytes = memoryChecker?.checkMemoryForModel(file.length(), isGguf = true)?.totalRamBytes
            ?: (6L * 1024L * 1024L * 1024L)
        val nCtx = if (totalRamBytes <= 6L * 1024L * 1024L * 1024L) 3072 else 4096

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

        activeHandle.set(handle)
        loadedModelPath = path
        return@withLock handle
    }
}
