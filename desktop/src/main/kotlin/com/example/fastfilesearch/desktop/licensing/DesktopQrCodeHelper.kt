package com.example.fastfilesearch.desktop.licensing

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Minimal offline QR encoder for :desktop backed by ZXing Core.
 */
object DesktopQrCodeHelper {

    fun generateQrBufferedImage(content: String, sizePx: Int = 512): BufferedImage {
        val trimmed = content.trim()
        require(trimmed.isNotEmpty()) { "QR content is empty" }
        val resolvedSize = sizePx.coerceIn(160, 2048)

        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to 4
        )
        val matrix = QRCodeWriter().encode(trimmed, BarcodeFormat.QR_CODE, resolvedSize, resolvedSize, hints)
        val image = BufferedImage(matrix.width, matrix.height, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                image.setRGB(x, y, if (matrix.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
            }
        }
        return image
    }

    fun generateQrImageBitmap(content: String, sizePx: Int = 512): ImageBitmap {
        return generateQrBufferedImage(content, sizePx).toComposeImageBitmap()
    }

    fun saveQrPng(content: String, targetFile: File, sizePx: Int = 720): Result<File> {
        return runCatching {
            val image = generateQrBufferedImage(content, sizePx)
            targetFile.parentFile?.mkdirs()
            val ok = ImageIO.write(image, "PNG", targetFile)
            if (!ok) {
                throw IllegalStateException("PNG write failed")
            }
            targetFile
        }
    }
}
