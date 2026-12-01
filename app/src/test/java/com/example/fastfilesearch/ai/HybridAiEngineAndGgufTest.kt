package com.example.fastfilesearch.ai

import android.content.ComponentCallbacks2
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class HybridAiEngineAndGgufTest {

    private class FakeTestAiEngine(
        val name: String,
        var loaded: Boolean = false
    ) : LocalAiEngine {
        var generateCallCount = 0
        var unloadCallCount = 0
        var cancelCallCount = 0
        var lastRequestedModelPath: String? = null

        override fun generateStream(request: AiGenerationRequest): Flow<AiEngineStreamEvent> {
            generateCallCount++
            lastRequestedModelPath = request.modelPath
            loaded = true
            return flowOf(AiEngineStreamEvent.Completed)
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

        override fun activeBackend(): AiBackendType = AiBackendType.CPU
    }

    @Test
    fun testHybridRoutingAndZeroOverlapMutualExclusion() {
        val fakeLiteRt = FakeTestAiEngine("LiteRT")
        val fakeLlama = FakeTestAiEngine("llama.cpp")
        val hybrid = HybridLocalAiEngine(liteRtEngine = fakeLiteRt, llamaEngine = fakeLlama)

        // 1. Initial State: Neither is loaded
        assertFalse(hybrid.isModelLoaded())

        // 2. Request a .litertlm model -> Should route to fakeLiteRt
        val liteRtRequest = AiGenerationRequest(
            modelPath = "/data/models/gemma-2b.litertlm",
            systemPrompt = "sys",
            userPrompt = "usr"
        )
        hybrid.generateStream(liteRtRequest)

        assertEquals(1, fakeLiteRt.generateCallCount)
        assertEquals(0, fakeLlama.generateCallCount)
        assertTrue(fakeLiteRt.isModelLoaded())
        assertFalse(fakeLlama.isModelLoaded())

        // 3. Switch to a .gguf model -> Must enforce ZERO-OVERLAP by unloading fakeLiteRt first
        val ggufRequest = AiGenerationRequest(
            modelPath = "/data/models/qwen2.5-1.5b.gguf",
            systemPrompt = "sys",
            userPrompt = "usr"
        )
        hybrid.generateStream(ggufRequest)

        // Verify fakeLiteRt was unloaded before fakeLlama started
        assertEquals(1, fakeLiteRt.unloadCallCount)
        assertFalse(fakeLiteRt.isModelLoaded())
        assertEquals(1, fakeLlama.generateCallCount)
        assertTrue(fakeLlama.isModelLoaded())

        // 4. Switch back to a .task model -> Must unload fakeLlama
        val taskRequest = AiGenerationRequest(
            modelPath = "/data/models/model.task",
            systemPrompt = "sys",
            userPrompt = "usr"
        )
        hybrid.generateStream(taskRequest)

        assertEquals(1, fakeLlama.unloadCallCount)
        assertFalse(fakeLlama.isModelLoaded())
        assertEquals(2, fakeLiteRt.generateCallCount)
        assertTrue(fakeLiteRt.isModelLoaded())

        // 5. Explicit unload unloads both
        hybrid.unloadModel()
        assertFalse(hybrid.isModelLoaded())
    }

    @Test
    fun testGgufMagicHeaderValidation() {
        val tempDir = File(System.getProperty("java.io.tmpdir"), "gguf_test_${System.currentTimeMillis()}")
        tempDir.mkdirs()

        try {
            // Valid GGUF file (first 4 bytes: 'G', 'G', 'U', 'F')
            val validGgufFile = File(tempDir, "valid_model.gguf")
            validGgufFile.writeBytes(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte(), 0x03, 0x00, 0x00, 0x00))
            assertTrue(LocalAiModelManager.validateGgufHeader(validGgufFile))

            // Corrupted file (wrong magic bytes)
            val corruptedFile = File(tempDir, "corrupted.gguf")
            corruptedFile.writeBytes(byteArrayOf('B'.code.toByte(), 'A'.code.toByte(), 'D'.code.toByte(), '!'.code.toByte()))
            assertFalse(LocalAiModelManager.validateGgufHeader(corruptedFile))

            // Truncated file (< 4 bytes)
            val truncatedFile = File(tempDir, "short.gguf")
            truncatedFile.writeBytes(byteArrayOf('G'.code.toByte(), 'G'.code.toByte()))
            assertFalse(LocalAiModelManager.validateGgufHeader(truncatedFile))

            // Empty file
            val emptyFile = File(tempDir, "empty.gguf")
            emptyFile.writeBytes(byteArrayOf())
            assertFalse(LocalAiModelManager.validateGgufHeader(emptyFile))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testStreamingUtf8DecoderWithSplitArabicTokensAndEmoji() {
        val decoder = StreamingUtf8Decoder()

        // 1. Arabic character 'أ' has 2 bytes: 0xD8, 0xA3
        val rawArabicChar = "أ".toByteArray(StandardCharsets.UTF_8)
        assertEquals(2, rawArabicChar.size)

        // Send byte 1 alone -> Must wait and return empty string
        val chunk1 = decoder.decode(byteArrayOf(rawArabicChar[0]))
        assertEquals("", chunk1)

        // Send byte 2 -> Must complete the character and return "أ"
        val chunk2 = decoder.decode(byteArrayOf(rawArabicChar[1]))
        assertEquals("أ", chunk2)

        // 2. Stream an entire Arabic sentence split into 1-byte chunks
        decoder.reset()
        val arabicSentence = "تقرير فحص ملفات البحث الذكي 2026"
        val sentenceBytes = arabicSentence.toByteArray(StandardCharsets.UTF_8)
        val reconstructed = StringBuilder()

        for (byte in sentenceBytes) {
            val part = decoder.decode(byteArrayOf(byte))
            reconstructed.append(part)
        }
        reconstructed.append(decoder.flush())

        assertEquals(arabicSentence, reconstructed.toString())

        // 3. 4-byte Emoji: 📊 (Chart) has 4 bytes
        decoder.reset()
        val emoji = "📊"
        val emojiBytes = emoji.toByteArray(StandardCharsets.UTF_8)
        assertEquals(4, emojiBytes.size)

        // Split 2 bytes + 2 bytes
        val emojiPart1 = decoder.decode(emojiBytes.copyOfRange(0, 2))
        assertEquals("", emojiPart1)

        val emojiPart2 = decoder.decode(emojiBytes.copyOfRange(2, 4))
        assertEquals("📊", emojiPart2)
    }

    @Test
    fun testThoughtStreamCleanerFiltersThinkingBlocks() {
        val cleaner = ThoughtStreamCleaner()

        // 1. Tag inside a single chunk
        val output1 = cleaner.filterChunk("مقدمة التقرير <think>التفكير الداخلي هنا</think> النتيجة النهائية")
        assertEquals("مقدمة التقرير  النتيجة النهائية", output1)

        // 2. Tag split across multiple chunks
        cleaner.reset()
        val p1 = cleaner.filterChunk("بداية النص <thi")
        assertEquals("بداية النص ", p1)

        val p2 = cleaner.filterChunk("nk>جزء التفكير 1 ")
        assertEquals("", p2)

        val p3 = cleaner.filterChunk("جزء التفكير 2 </th")
        assertEquals("", p3)

        val p4 = cleaner.filterChunk("ink> والنص الحقيقي")
        assertEquals(" والنص الحقيقي", p4)

        // 3. Alternate <thought>...</thought> tag
        cleaner.reset()
        val t = cleaner.filterChunk("أهلاً <thought>خطة العمل</thought> وسهلاً")
        assertEquals("أهلاً  وسهلاً", t)

        // 4. Stray closing tag without an opening tag
        cleaner.reset()
        val stray = cleaner.filterChunk("خلاصة</th") + cleaner.filterChunk("ink> التقرير") + cleaner.flush()
        assertEquals("خلاصة التقرير", stray)
    }

    @Test
    fun testRamEvaluationAndContextForLowRamDevices() {
        // SM-G9600 (Galaxy S9) or SM-T878U: ~6 GB total RAM
        val sixGbRam = 6L * 1024L * 1024L * 1024L
        val maxTokens = AiMemoryEvaluator.recommendedMaxNumTokens(sixGbRam)
        assertEquals(3072, maxTokens)

        // 12 GB device: recommendedMaxNumTokens should be 4096
        val twelveGbRam = 12L * 1024L * 1024L * 1024L
        assertEquals(4096, AiMemoryEvaluator.recommendedMaxNumTokens(twelveGbRam))

        // GGUF mmap memory evaluation: 1.5 GB model on 6 GB device with 3 GB available
        val modelSize1_5Gb = (1.5 * 1024.0 * 1024.0 * 1024.0).toLong()
        val availableRam3Gb = 3L * 1024L * 1024L * 1024L

        val statusSafe = AiMemoryEvaluator.evaluate(
            availableRamBytes = availableRam3Gb,
            totalRamBytes = sixGbRam,
            isLowMemory = false,
            modelSizeBytes = modelSize1_5Gb,
            isGguf = true
        )
        assertTrue(statusSafe.isSufficient)
        assertFalse(statusSafe.isDangerousForLowRam)

        // Dangerous model: 5.0 GB model on a 6 GB device
        val modelSize5Gb = 5L * 1024L * 1024L * 1024L
        val statusDangerous = AiMemoryEvaluator.evaluate(
            availableRamBytes = availableRam3Gb,
            totalRamBytes = sixGbRam,
            isLowMemory = false,
            modelSizeBytes = modelSize5Gb,
            isGguf = true
        )
        assertFalse(statusDangerous.isSufficient)
        assertTrue(statusDangerous.isDangerousForLowRam)
        assertTrue(statusDangerous.buildWarningMessage().contains("ضخم جداً"))
    }

    @Test
    fun testLlamaEngineUnloadAndCancelAreNonBlockingAndRunNativeWorkOffCallerThread() = runBlocking {
        val tempFile = File.createTempFile("test_model", ".gguf")
        tempFile.writeBytes(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte(), 0x03, 0x00, 0x00, 0x00))

        try {
            val generationStarted = CountDownLatch(1)
            val generationAborted = CountDownLatch(1)
            val unloadCompleted = CountDownLatch(1)
            val cancelRequested = AtomicBoolean(false)
            val loadThreadName = AtomicReference<String>()
            val generateThreadName = AtomicReference<String>()
            val unloadThreadName = AtomicReference<String>()
            val cancelCalls = AtomicInteger(0)

            val fakeGateway = object : LlamaNativeGateway {
                override fun isNativeAvailable(): Boolean = true
                override fun nativeValidateGgufHeader(filePath: String): Boolean = true
                override fun nativeGetModelDescription(handle: Long): String = "Fake Qwen"

                override fun nativeLoadModel(modelPath: String, nCtx: Int, nThreads: Int, useMmap: Boolean): Long {
                    loadThreadName.set(Thread.currentThread().name)
                    return 42L
                }

                override fun nativeRequestCancel(handle: Long, sessionId: Long) {
                    cancelCalls.incrementAndGet()
                    cancelRequested.set(true)
                }

                override fun nativeUnloadModel(handle: Long) {
                    unloadThreadName.set(Thread.currentThread().name)
                    // Simulate mutex wait until generation exits
                    generationAborted.await(2, TimeUnit.SECONDS)
                    unloadCompleted.countDown()
                }

                override fun nativeGenerateStream(
                    handle: Long,
                    sessionId: Long,
                    systemPrompt: String,
                    userPrompt: String,
                    temperature: Float,
                    topP: Float,
                    topK: Int,
                    repeatPenalty: Float,
                    maxTokens: Int,
                    callback: LlamaStreamCallback
                ): Boolean {
                    generateThreadName.set(Thread.currentThread().name)
                    generationStarted.countDown()
                    // Poll until abort_callback flag flips
                    val deadline = System.currentTimeMillis() + 3000L
                    while (!cancelRequested.get() && System.currentTimeMillis() < deadline) {
                        Thread.sleep(5L)
                    }
                    generationAborted.countDown()
                    return true
                }
            }

            val callerThreadName = Thread.currentThread().name
            val engine = LlamaCppLocalAiEngine(bridge = fakeGateway, ioDispatcher = Dispatchers.IO)

            val collectJob = launch(Dispatchers.Default) {
                engine.generateStream(
                    AiGenerationRequest(
                        modelPath = tempFile.absolutePath,
                        systemPrompt = "sys",
                        userPrompt = "usr"
                    )
                ).collect()
            }

            assertTrue("Generation must start on background thread", generationStarted.await(2, TimeUnit.SECONDS))
            assertTrue(engine.isModelLoaded())

            // Calling unloadModel() on the caller thread MUST return immediately without blocking on nativeUnloadModel mutex
            val unloadCallStartNs = System.nanoTime()
            engine.unloadModel()
            val unloadCallElapsedMs = (System.nanoTime() - unloadCallStartNs) / 1_000_000L

            assertTrue("unloadModel() must not block caller thread (took ${unloadCallElapsedMs}ms)", unloadCallElapsedMs < 200L)
            assertFalse(engine.isModelLoaded())
            assertTrue("Cancel must be signaled immediately", cancelCalls.get() >= 1)
            assertTrue("Background unload must finish after abort", unloadCompleted.await(2, TimeUnit.SECONDS))

            collectJob.join()

            assertNotEquals(callerThreadName, loadThreadName.get())
            assertNotEquals(callerThreadName, generateThreadName.get())
            assertNotEquals(callerThreadName, unloadThreadName.get())
        } finally {
            tempFile.delete()
        }
    }

    @Test
    @Suppress("DEPRECATION")
    fun testLlamaEngineTrimMemoryRespectsForegroundGenerationAndUnloadsInBackground() = runBlocking {
        val tempFile = File.createTempFile("test_trim", ".gguf")
        tempFile.writeBytes(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte()))

        try {
            val generationStarted = CountDownLatch(1)
            val unloadFinished = CountDownLatch(1)
            val cancelRequested = AtomicBoolean(false)

            val fakeGateway = object : LlamaNativeGateway {
                override fun isNativeAvailable(): Boolean = true
                override fun nativeValidateGgufHeader(filePath: String): Boolean = true
                override fun nativeGetModelDescription(handle: Long): String = "Fake Gemma"
                override fun nativeLoadModel(modelPath: String, nCtx: Int, nThreads: Int, useMmap: Boolean): Long = 99L
                override fun nativeRequestCancel(handle: Long, sessionId: Long) {
                    cancelRequested.set(true)
                }
                override fun nativeUnloadModel(handle: Long) {
                    unloadFinished.countDown()
                }
                override fun nativeGenerateStream(
                    handle: Long,
                    sessionId: Long,
                    systemPrompt: String,
                    userPrompt: String,
                    temperature: Float,
                    topP: Float,
                    topK: Int,
                    repeatPenalty: Float,
                    maxTokens: Int,
                    callback: LlamaStreamCallback
                ): Boolean {
                    generationStarted.countDown()
                    val deadline = System.currentTimeMillis() + 3000L
                    while (!cancelRequested.get() && System.currentTimeMillis() < deadline) {
                        Thread.sleep(5L)
                    }
                    return true
                }
            }

            val engine = LlamaCppLocalAiEngine(bridge = fakeGateway, ioDispatcher = Dispatchers.IO)
            val job = launch(Dispatchers.Default) {
                engine.generateStream(
                    AiGenerationRequest(
                        modelPath = tempFile.absolutePath,
                        systemPrompt = "sys",
                        userPrompt = "usr"
                    )
                ).collect()
            }

            assertTrue(generationStarted.await(2, TimeUnit.SECONDS))

            // Running-critical trim while generating in foreground must NOT cancel/unload
            engine.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
            assertFalse(cancelRequested.get())
            assertTrue(engine.isModelLoaded())

            // Background trim MUST signal cancel & unload non-blockingly
            engine.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
            assertTrue(cancelRequested.get())
            assertFalse(engine.isModelLoaded())
            assertTrue(unloadFinished.await(2, TimeUnit.SECONDS))

            job.join()
        } finally {
            tempFile.delete()
        }
    }
}
