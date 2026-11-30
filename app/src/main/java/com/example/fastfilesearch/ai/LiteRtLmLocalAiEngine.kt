package com.example.fastfilesearch.ai

import android.content.ComponentCallbacks2
import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Policy governing how Android [ComponentCallbacks2] trim signals affect the local LLM runtime.
 * Running-state pressure notifications (5/10/15) are frequently dispatched while a foreground
 * session loads a multi-gigabyte model on 6 GB RAM devices and must not abort active generation.
 */
internal object LocalAiTrimPolicy {
    @Suppress("DEPRECATION")
    fun shouldStopActiveWorkOnTrim(level: Int): Boolean {
        return level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
    }

    @Suppress("DEPRECATION")
    fun shouldUnloadOnTrim(level: Int, isOperationActive: Boolean): Boolean {
        return when {
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> true
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> !isOperationActive
            else -> false
        }
    }
}

/**
 * LiteRT-LM backed implementation of [LocalAiEngine].
 *
 * Guarantees:
 * - Lazy initialization: nothing is loaded until generation is explicitly requested.
 * - GPU-first initialization with safe automatic fallback to CPU if GPU fails or is unsupported.
 * - Instant cancellation via [Conversation.cancelProcess].
 * - Zero idle memory usage via automatic unload after [idleTimeoutMs] (default 2 minutes),
 *   explicit [unloadModel], or Android [onTrimMemory].
 */
class LiteRtLmLocalAiEngine(
    context: Context,
    private val idleTimeoutMs: Long = DEFAULT_IDLE_TIMEOUT_MS
) : LocalAiEngine {

    companion object {
        private const val TAG = "LiteRtLmLocalAiEngine"
        private const val LITERT_CACHE_DIR = "litertlm_cache"
        private const val CALLBACK_DRAIN_TIMEOUT_MS = 1500L
        const val DEFAULT_IDLE_TIMEOUT_MS = 2 * 60 * 1000L // 2 minutes
    }

    private sealed interface NativeMessageEvent {
        data class TextChunk(val text: String) : NativeMessageEvent
        data object Done : NativeMessageEvent
        data class Failed(val error: Throwable) : NativeMessageEvent
    }

    private val appContext = context.applicationContext

    private fun ensureCacheDirPath(): String {
        val dir = File(appContext.cacheDir, LITERT_CACHE_DIR)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir.absolutePath
    }

    private val engineExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "LiteRtLmEngineThread").apply { isDaemon = true }
    }
    private val engineDispatcher = engineExecutor.asCoroutineDispatcher()
    private val lifecycleScope = CoroutineScope(SupervisorJob() + engineDispatcher)
    private val engineMutex = Mutex()

    @Volatile
    private var loadedEngine: Engine? = null

    @Volatile
    private var loadedModelPath: String? = null

    @Volatile
    private var loadedBackend: AiBackendType? = null

    private val activeConversationRef = AtomicReference<Conversation?>(null)
    private val cancelRequested = AtomicBoolean(false)
    private val activeOperationCount = AtomicInteger(0)

    @Volatile
    private var idleUnloadJob: Job? = null

    override fun isModelLoaded(): Boolean = loadedEngine?.isInitialized() == true

    override fun activeBackend(): AiBackendType? = loadedBackend

    override fun generateStream(request: AiGenerationRequest): Flow<AiEngineStreamEvent> = flow {
        cancelIdleTimer()
        cancelRequested.set(false)

        val modelFile = File(request.modelPath)
        if (!modelFile.exists() || !modelFile.isFile || modelFile.length() <= 0L) {
            throw IllegalStateException("ملف النموذج غير موجود أو تالف")
        }

        var (backend, fallbackReason) = loadOrReuseEngine(
            modelPath = modelFile.absolutePath,
            maxNumTokens = request.maxNumTokens,
            forceCpu = false
        )
        emit(AiEngineStreamEvent.BackendSelected(backend, fallbackReason))

        var emittedAnyToken = false
        var attempt = 0
        while (true) {
            attempt++
            val engine = engineMutex.withLock {
                loadedEngine ?: throw IllegalStateException("تعذر تهيئة محرك الذكاء الاصطناعي")
            }

            val conversation = engineMutex.withLock {
                val convConfig = ConversationConfig(
                    systemInstruction = Contents.of(request.systemPrompt),
                    samplerConfig = SamplerConfig(
                        topK = request.topK,
                        topP = request.topP,
                        temperature = request.temperature
                    ),
                    maxOutputToken = request.maxOutputTokens,
                    thinkingConfig = ThinkingConfig(enableThinking = false)
                )
                engine.createConversation(convConfig).also {
                    activeConversationRef.set(it)
                }
            }

            val events = Channel<NativeMessageEvent>(Channel.UNLIMITED)
            val callbackCompleted = CountDownLatch(1)
            val callback = object : MessageCallback {
                override fun onMessage(message: Message) {
                    if (cancelRequested.get()) return
                    val chunk = extractVisibleText(message)
                    if (chunk.isNotEmpty()) {
                        events.trySend(NativeMessageEvent.TextChunk(chunk))
                    }
                }

                override fun onDone() {
                    try {
                        events.trySend(NativeMessageEvent.Done)
                        events.close(null)
                    } finally {
                        callbackCompleted.countDown()
                    }
                }

                override fun onError(throwable: Throwable) {
                    try {
                        events.trySend(NativeMessageEvent.Failed(throwable))
                        events.close(null)
                    } finally {
                        callbackCompleted.countDown()
                    }
                }
            }

            try {
                conversation.sendMessageAsync(Message.user(request.userPrompt), callback)
                for (signal in events) {
                    if (cancelRequested.get()) {
                        throw CancellationException("AI generation cancelled by user")
                    }
                    when (signal) {
                        is NativeMessageEvent.TextChunk -> {
                            emittedAnyToken = true
                            emit(AiEngineStreamEvent.TokenChunk(signal.text))
                        }

                        NativeMessageEvent.Done -> {
                            emit(AiEngineStreamEvent.Completed)
                        }

                        is NativeMessageEvent.Failed -> {
                            throw signal.error
                        }
                    }
                }
                break
            } catch (ce: CancellationException) {
                runCatching { conversation.cancelProcess() }
                throw ce
            } catch (t: Throwable) {
                if (cancelRequested.get()) {
                    throw CancellationException("AI generation cancelled")
                }
                // If GPU failed before emitting any tokens, safely fall back to CPU once.
                if (backend == AiBackendType.GPU && !emittedAnyToken && attempt == 1) {
                    Log.w(TAG, "GPU inference failed before first token; falling back to CPU", t)
                    awaitCallbackCompletionAndClose(conversation, callbackCompleted)
                    val cpuLoad = loadOrReuseEngine(
                        modelPath = modelFile.absolutePath,
                        maxNumTokens = request.maxNumTokens,
                        forceCpu = true,
                        gpuErrorHint = t.localizedMessage
                    )
                    backend = cpuLoad.first
                    fallbackReason = cpuLoad.second
                    emit(AiEngineStreamEvent.BackendSelected(backend, fallbackReason))
                    continue
                }
                throw t
            } finally {
                awaitCallbackCompletionAndClose(conversation, callbackCompleted)
            }
        }
    }.let { innerFlow ->
        flow {
            activeOperationCount.incrementAndGet()
            try {
                innerFlow.collect { emit(it) }
            } finally {
                activeOperationCount.decrementAndGet()
                scheduleIdleUnload()
            }
        }.flowOn(engineDispatcher)
    }

    override fun cancelActiveGeneration() {
        cancelRequested.set(true)
        val activeConv = activeConversationRef.get()
        if (activeConv != null) {
            // Invoke cancelProcess off main thread to interrupt native decoding immediately.
            CoroutineScope(Dispatchers.IO).launch {
                runCatching { activeConv.cancelProcess() }
            }
        }
    }

    override fun unloadModel() {
        cancelIdleTimer()
        cancelActiveGeneration()
        lifecycleScope.launch {
            engineMutex.withLock {
                closeActiveConversationLocked()
                closeLoadedEngineLocked()
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        val isBusy = activeOperationCount.get() > 0
        if (LocalAiTrimPolicy.shouldUnloadOnTrim(level, isOperationActive = isBusy)) {
            Log.i(TAG, "onTrimMemory(level=$level, busy=$isBusy) received — unloading local LLM from RAM")
            unloadModel()
        } else {
            Log.d(TAG, "onTrimMemory(level=$level, busy=$isBusy) ignored during active foreground session")
        }
    }

    private suspend fun loadOrReuseEngine(
        modelPath: String,
        maxNumTokens: Int,
        forceCpu: Boolean,
        gpuErrorHint: String? = null
    ): Pair<AiBackendType, String?> = engineMutex.withLock {
        val resolvedCacheDir = ensureCacheDirPath()
        val current = loadedEngine
        if (!forceCpu && current != null && current.isInitialized() && loadedModelPath == modelPath) {
            val currentBackend = loadedBackend ?: AiBackendType.CPU
            return@withLock Pair(currentBackend, null)
        }

        closeActiveConversationLocked()
        closeLoadedEngineLocked()

        runCatching { Engine.setNativeMinLogSeverity(LogSeverity.ERROR) }

        var gpuFailureReason: String? = gpuErrorHint
        if (!forceCpu) {
            val gpuEngine = Engine(
                EngineConfig(
                    modelPath = modelPath,
                    backend = Backend.GPU(),
                    maxNumTokens = maxNumTokens,
                    cacheDir = resolvedCacheDir
                )
            )
            try {
                gpuEngine.initialize()
                loadedEngine = gpuEngine
                loadedModelPath = modelPath
                loadedBackend = AiBackendType.GPU
                return@withLock Pair(AiBackendType.GPU, null)
            } catch (ce: CancellationException) {
                runCatching { gpuEngine.close() }
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "GPU backend initialization failed, falling back to CPU", t)
                gpuFailureReason = t.localizedMessage ?: t.javaClass.simpleName
                runCatching { gpuEngine.close() }
            }
        }

        val cpuThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
        val cpuEngine = Engine(
            EngineConfig(
                modelPath = modelPath,
                backend = Backend.CPU(threadCount = cpuThreads),
                maxNumTokens = maxNumTokens,
                cacheDir = resolvedCacheDir
            )
        )
        try {
            cpuEngine.initialize()
            loadedEngine = cpuEngine
            loadedModelPath = modelPath
            loadedBackend = AiBackendType.CPU
            Pair(AiBackendType.CPU, gpuFailureReason)
        } catch (t: Throwable) {
            runCatching { cpuEngine.close() }
            throw t
        }
    }

    private fun awaitCallbackCompletionAndClose(
        conversation: Conversation,
        callbackCompleted: CountDownLatch
    ) {
        if (activeConversationRef.compareAndSet(conversation, null)) {
            if (cancelRequested.get()) {
                runCatching { conversation.cancelProcess() }
            }
            if (callbackCompleted.count > 0) {
                runCatching {
                    callbackCompleted.await(CALLBACK_DRAIN_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                }
            }
            // Allow native callback_thread_pool a moment to unwind the JNI frame before delete.
            runCatching { Thread.sleep(15L) }
            runCatching { conversation.close() }
        }
    }

    private fun extractVisibleText(message: Message): String {
        val contents = message.contents.contents
        if (contents.isEmpty()) return ""
        return contents
            .filterIsInstance<Content.Text>()
            .joinToString(separator = "") { it.text }
    }

    private fun closeActiveConversationLocked() {
        val conv = activeConversationRef.getAndSet(null)
        if (conv != null) {
            runCatching { conv.cancelProcess() }
            runCatching { conv.close() }
        }
    }

    private fun closeLoadedEngineLocked() {
        val engine = loadedEngine
        loadedEngine = null
        loadedModelPath = null
        loadedBackend = null
        if (engine != null) {
            runCatching { engine.close() }
        }
    }

    private fun cancelIdleTimer() {
        idleUnloadJob?.cancel()
        idleUnloadJob = null
    }

    private fun scheduleIdleUnload() {
        cancelIdleTimer()
        if (idleTimeoutMs <= 0L) return
        idleUnloadJob = lifecycleScope.launch {
            delay(idleTimeoutMs)
            engineMutex.withLock {
                if (activeOperationCount.get() == 0 && activeConversationRef.get() == null && loadedEngine != null) {
                    Log.i(TAG, "Idle timeout elapsed ($idleTimeoutMs ms) — unloading local LLM")
                    closeLoadedEngineLocked()
                }
            }
        }
    }
}
