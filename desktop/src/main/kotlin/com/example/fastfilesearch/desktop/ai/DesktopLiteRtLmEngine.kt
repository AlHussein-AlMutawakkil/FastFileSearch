package com.example.fastfilesearch.desktop.ai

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

class DesktopLiteRtLmEngine(
    private val cacheDirProvider: () -> File,
    private val idleTimeoutMs: Long = DEFAULT_IDLE_TIMEOUT_MS
) : DesktopLocalAiEngine {

    companion object {
        private const val CALLBACK_DRAIN_TIMEOUT_MS = 1500L
        const val DEFAULT_IDLE_TIMEOUT_MS = 2 * 60 * 1000L
    }

    private sealed interface NativeMessageEvent {
        data class TextChunk(val text: String) : NativeMessageEvent
        data object Done : NativeMessageEvent
        data class Failed(val error: Throwable) : NativeMessageEvent
    }

    private fun ensureCacheDirPath(): String {
        val dir = cacheDirProvider()
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir.absolutePath
    }

    private val engineExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "DesktopLiteRtLmEngineThread").apply { isDaemon = true }
    }
    private val engineDispatcher = engineExecutor.asCoroutineDispatcher()
    private val lifecycleScope = CoroutineScope(SupervisorJob() + engineDispatcher)
    private val engineMutex = Mutex()

    @Volatile
    private var loadedEngine: Engine? = null

    @Volatile
    private var loadedModelPath: String? = null

    @Volatile
    private var loadedBackend: DesktopAiBackendType? = null

    private val activeConversationRef = AtomicReference<Conversation?>(null)
    private val cancelRequested = AtomicBoolean(false)
    private val activeOperationCount = AtomicInteger(0)

    @Volatile
    private var idleUnloadJob: Job? = null

    override fun isModelLoaded(): Boolean = loadedEngine?.isInitialized() == true

    override fun activeBackend(): DesktopAiBackendType? = loadedBackend

    override fun generateStream(request: DesktopAiGenerationRequest): Flow<DesktopAiEngineStreamEvent> = flow {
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
        emit(DesktopAiEngineStreamEvent.BackendSelected(backend, fallbackReason))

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
                            emit(DesktopAiEngineStreamEvent.TokenChunk(signal.text))
                        }

                        NativeMessageEvent.Done -> {
                            emit(DesktopAiEngineStreamEvent.Completed)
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
                if (backend == DesktopAiBackendType.GPU && !emittedAnyToken && attempt == 1) {
                    awaitCallbackCompletionAndClose(conversation, callbackCompleted)
                    val cpuLoad = loadOrReuseEngine(
                        modelPath = modelFile.absolutePath,
                        maxNumTokens = request.maxNumTokens,
                        forceCpu = true,
                        gpuErrorHint = t.localizedMessage
                    )
                    backend = cpuLoad.first
                    fallbackReason = cpuLoad.second
                    emit(DesktopAiEngineStreamEvent.BackendSelected(backend, fallbackReason))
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

    private suspend fun loadOrReuseEngine(
        modelPath: String,
        maxNumTokens: Int,
        forceCpu: Boolean,
        gpuErrorHint: String? = null
    ): Pair<DesktopAiBackendType, String?> = engineMutex.withLock {
        val resolvedCacheDir = ensureCacheDirPath()
        val current = loadedEngine
        if (!forceCpu && current != null && current.isInitialized() && loadedModelPath == modelPath) {
            val currentBackend = loadedBackend ?: DesktopAiBackendType.CPU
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
                loadedBackend = DesktopAiBackendType.GPU
                return@withLock Pair(DesktopAiBackendType.GPU, null)
            } catch (ce: CancellationException) {
                runCatching { gpuEngine.close() }
                throw ce
            } catch (t: Throwable) {
                gpuFailureReason = t.localizedMessage ?: t.javaClass.simpleName
                runCatching { gpuEngine.close() }
            }
        }

        val cpuThreads = DesktopLlamaCppEngine.computeOptimalCpuThreads()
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
            loadedBackend = DesktopAiBackendType.CPU
            Pair(DesktopAiBackendType.CPU, gpuFailureReason)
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
                    closeLoadedEngineLocked()
                }
            }
        }
    }
}
