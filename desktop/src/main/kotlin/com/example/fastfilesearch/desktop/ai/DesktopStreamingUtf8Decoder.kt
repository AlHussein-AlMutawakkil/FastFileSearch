package com.example.fastfilesearch.desktop.ai

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharsetDecoder
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

class DesktopStreamingUtf8Decoder {

    private val decoder: CharsetDecoder = StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)

    private var pendingBytes: ByteArray = ByteArray(0)

    @Synchronized
    fun decode(incoming: ByteArray): String {
        if (incoming.isEmpty()) return ""

        val combined = if (pendingBytes.isEmpty()) incoming else pendingBytes + incoming
        val inBuffer = ByteBuffer.wrap(combined)
        val outBuffer = CharBuffer.allocate(combined.size * 2 + 16)

        decoder.decode(inBuffer, outBuffer, false)
        val decodedText = outBuffer.flip().toString()

        if (inBuffer.hasRemaining()) {
            pendingBytes = ByteArray(inBuffer.remaining())
            inBuffer.get(pendingBytes)
        } else {
            pendingBytes = ByteArray(0)
        }

        return decodedText
    }

    @Synchronized
    fun flush(): String {
        if (pendingBytes.isEmpty()) return ""
        val inBuffer = ByteBuffer.wrap(pendingBytes)
        val outBuffer = CharBuffer.allocate(pendingBytes.size * 2 + 16)
        decoder.decode(inBuffer, outBuffer, true)
        decoder.flush(outBuffer)
        pendingBytes = ByteArray(0)
        decoder.reset()
        return outBuffer.flip().toString()
    }

    @Synchronized
    fun reset() {
        pendingBytes = ByteArray(0)
        decoder.reset()
    }
}
