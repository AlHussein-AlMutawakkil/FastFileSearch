package com.example.fastfilesearch.ai

import androidx.annotation.Keep

@Keep
interface LlamaStreamCallback {
    fun onTokenBytes(bytes: ByteArray)
    fun onComplete()
    fun onError(errorMsg: String)
}

interface LlamaNativeGateway {
    fun isNativeAvailable(): Boolean
    fun nativeValidateGgufHeader(filePath: String): Boolean
    fun nativeLoadModel(
        modelPath: String,
        nCtx: Int,
        nThreads: Int,
        useMmap: Boolean
    ): Long
    fun nativeGetModelDescription(handle: Long): String
    fun nativeRequestCancel(handle: Long, sessionId: Long = Long.MAX_VALUE)
    fun nativeUnloadModel(handle: Long)
    fun nativeGenerateStream(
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
    ): Boolean
}

/**
 * JNI Bridge interface to native C++ llama.cpp runtime.
 */
@Keep
object LlamaCppNativeBridge {

    @Volatile
    private var isLibraryLoaded = false

    init {
        try {
            System.loadLibrary("llama_android_jni")
            nativeInit()
            isLibraryLoaded = true
        } catch (_: Throwable) {
            // Expected in host JVM unit test environment where Android native library is absent
            isLibraryLoaded = false
        }
    }

    fun isNativeAvailable(): Boolean = isLibraryLoaded

    @JvmStatic
    external fun nativeInit()

    @JvmStatic
    external fun nativeValidateGgufHeader(filePath: String): Boolean

    @JvmStatic
    external fun nativeLoadModel(
        modelPath: String,
        nCtx: Int,
        nThreads: Int,
        useMmap: Boolean
    ): Long

    @JvmStatic
    external fun nativeGetModelDescription(handle: Long): String

    @JvmStatic
    external fun nativeRequestCancel(handle: Long, sessionId: Long)

    @JvmStatic
    external fun nativeUnloadModel(handle: Long)

    @JvmStatic
    external fun nativeGenerateStream(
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
    ): Boolean
}

object DefaultLlamaNativeGateway : LlamaNativeGateway {
    override fun isNativeAvailable(): Boolean = LlamaCppNativeBridge.isNativeAvailable()

    override fun nativeValidateGgufHeader(filePath: String): Boolean =
        LlamaCppNativeBridge.nativeValidateGgufHeader(filePath)

    override fun nativeLoadModel(
        modelPath: String,
        nCtx: Int,
        nThreads: Int,
        useMmap: Boolean
    ): Long = LlamaCppNativeBridge.nativeLoadModel(modelPath, nCtx, nThreads, useMmap)

    override fun nativeGetModelDescription(handle: Long): String =
        LlamaCppNativeBridge.nativeGetModelDescription(handle)

    override fun nativeRequestCancel(handle: Long, sessionId: Long) =
        LlamaCppNativeBridge.nativeRequestCancel(handle, sessionId)

    override fun nativeUnloadModel(handle: Long) =
        LlamaCppNativeBridge.nativeUnloadModel(handle)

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
    ): Boolean = LlamaCppNativeBridge.nativeGenerateStream(
        handle = handle,
        sessionId = sessionId,
        systemPrompt = systemPrompt,
        userPrompt = userPrompt,
        temperature = temperature,
        topP = topP,
        topK = topK,
        repeatPenalty = repeatPenalty,
        maxTokens = maxTokens,
        callback = callback
    )
}
