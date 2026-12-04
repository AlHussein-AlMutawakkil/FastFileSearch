package com.example.fastfilesearch.desktop.ai

import com.example.fastfilesearch.desktop.storage.DesktopAppStorage
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.CRC32

interface DesktopLlamaStreamCallback {
    fun onTokenBytes(bytes: ByteArray)
    fun onComplete()
    fun onError(errorMsg: String)
}

interface DesktopLlamaNativeGateway {
    fun isNativeAvailable(): Boolean
    fun nativeValidateGgufHeader(filePath: String): Boolean
    fun nativeLoadModel(
        modelPath: String,
        nCtx: Int,
        nThreads: Int,
        useMmap: Boolean
    ): Long
    fun nativeIsUsingGpu(handle: Long): Boolean = false
    fun nativeGetHardwareSummary(handle: Long): String = ""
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
        callback: DesktopLlamaStreamCallback
    ): Boolean
}

object DesktopLlamaCppNativeBridge {

    private const val VULKAN_RESOURCE_PATH = "/native/win-x64/llama_desktop_jni.dll"
    private const val VULKAN_DLL_FILE_NAME = "llama_desktop_jni.dll"
    private const val CPU_RESOURCE_PATH = "/native/win-x64/llama_desktop_jni_cpu.dll"
    private const val CPU_DLL_FILE_NAME = "llama_desktop_jni_cpu.dll"

    @Volatile
    private var isLibraryLoaded = false

    @Volatile
    private var loadedVariantDescription: String = ""

    init {
        isLibraryLoaded = loadNativeLibrary()
    }

    private fun computeBytesCrc32(bytes: ByteArray): Long {
        val crc = CRC32()
        crc.update(bytes)
        return crc.value
    }

    private fun computeFileCrc32(file: File): Long {
        val crc = CRC32()
        val buffer = ByteArray(64 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                crc.update(buffer, 0, read)
            }
        }
        return crc.value
    }

    private fun tryLoadBundledDll(nativeDir: File, resourcePath: String, dllFileName: String): Boolean {
        return try {
            val resourceStream = DesktopLlamaCppNativeBridge::class.java.getResourceAsStream(resourcePath)
                ?: return false
            val targetDll = File(nativeDir, dllFileName)
            val resourceBytes = resourceStream.use { it.readBytes() }
            val expectedCrc = computeBytesCrc32(resourceBytes)
            val needsCopy = !targetDll.exists() ||
                targetDll.length() != resourceBytes.size.toLong() ||
                runCatching { computeFileCrc32(targetDll) != expectedCrc }.getOrDefault(true)

            if (needsCopy) {
                val tempFile = File(nativeDir, "$dllFileName.tmp")
                runCatching {
                    FileOutputStream(tempFile).use { out ->
                        out.write(resourceBytes)
                        out.flush()
                    }
                    if (!tempFile.renameTo(targetDll)) {
                        FileOutputStream(targetDll).use { out ->
                            out.write(resourceBytes)
                            out.flush()
                        }
                        tempFile.delete()
                    }
                }.onFailure {
                    tempFile.delete()
                }
            }

            if (targetDll.exists() && targetDll.length() > 0L) {
                System.load(targetDll.absolutePath)
                nativeInit()
                true
            } else {
                false
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun loadNativeLibrary(): Boolean {
        val nativeDir = File(DesktopAppStorage.defaultAppDataDir(), "native").apply { mkdirs() }

        // 1. Prefer bundled Vulkan-enabled Windows x64 DLL (automatically falls back to CPU if no GPU/VRAM)
        if (tryLoadBundledDll(nativeDir, VULKAN_RESOURCE_PATH, VULKAN_DLL_FILE_NAME)) {
            loadedVariantDescription = "Vulkan+CPU"
            return true
        }

        // 2. Fallback to bundled pure CPU DLL if vulkan-1.dll is absent on barebones Windows VMs
        if (tryLoadBundledDll(nativeDir, CPU_RESOURCE_PATH, CPU_DLL_FILE_NAME)) {
            loadedVariantDescription = "CPU-only fallback"
            return true
        }

        // 3. External fallback: load from java.library.path if configured externally
        return try {
            System.loadLibrary("llama_desktop_jni")
            nativeInit()
            loadedVariantDescription = "external"
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun isNativeAvailable(): Boolean = isLibraryLoaded

    fun loadedDllVariant(): String = loadedVariantDescription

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
    external fun nativeIsUsingGpu(handle: Long): Boolean

    @JvmStatic
    external fun nativeGetHardwareSummary(handle: Long): String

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
        callback: DesktopLlamaStreamCallback
    ): Boolean
}

object DefaultDesktopLlamaNativeGateway : DesktopLlamaNativeGateway {
    override fun isNativeAvailable(): Boolean = DesktopLlamaCppNativeBridge.isNativeAvailable()

    override fun nativeValidateGgufHeader(filePath: String): Boolean {
        return DesktopLlamaCppNativeBridge.nativeValidateGgufHeader(filePath)
    }

    override fun nativeLoadModel(
        modelPath: String,
        nCtx: Int,
        nThreads: Int,
        useMmap: Boolean
    ): Long {
        return DesktopLlamaCppNativeBridge.nativeLoadModel(modelPath, nCtx, nThreads, useMmap)
    }

    override fun nativeIsUsingGpu(handle: Long): Boolean {
        return DesktopLlamaCppNativeBridge.nativeIsUsingGpu(handle)
    }

    override fun nativeGetHardwareSummary(handle: Long): String {
        return DesktopLlamaCppNativeBridge.nativeGetHardwareSummary(handle)
    }

    override fun nativeGetModelDescription(handle: Long): String {
        return DesktopLlamaCppNativeBridge.nativeGetModelDescription(handle)
    }

    override fun nativeRequestCancel(handle: Long, sessionId: Long) {
        DesktopLlamaCppNativeBridge.nativeRequestCancel(handle, sessionId)
    }

    override fun nativeUnloadModel(handle: Long) {
        DesktopLlamaCppNativeBridge.nativeUnloadModel(handle)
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
        callback: DesktopLlamaStreamCallback
    ): Boolean {
        return DesktopLlamaCppNativeBridge.nativeGenerateStream(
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
}
