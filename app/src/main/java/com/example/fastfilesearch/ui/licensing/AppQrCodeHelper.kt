package com.example.fastfilesearch.ui.licensing

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.camera.core.ImageProxy
import androidx.core.content.FileProvider
import com.example.fastfilesearch.ui.components.AppNotificationManager
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.File
import java.io.FileOutputStream

/**
 * Offline QR encoder/decoder helper for :app backed by ZXing Core.
 */
object AppQrCodeHelper {

    private const val MAX_DECODE_DIMENSION = 1600

    fun generateQrBitmap(content: String, sizePx: Int = 640): Bitmap {
        val trimmed = content.trim()
        require(trimmed.isNotEmpty()) { "محتوى الباركود فارغ" }
        val resolvedSize = sizePx.coerceIn(200, 2048)

        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to 2
        )
        val matrix = QRCodeWriter().encode(trimmed, BarcodeFormat.QR_CODE, resolvedSize, resolvedSize, hints)
        val w = matrix.width
        val h = matrix.height
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            val offset = y * w
            for (x in 0 until w) {
                pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    fun decodeQrFromBitmap(bitmap: Bitmap): Result<String> {
        return runCatching {
            val prepared = prepareOpaqueBitmap(bitmap)
            val w = prepared.width
            val h = prepared.height
            val pixels = IntArray(w * h)
            prepared.getPixels(pixels, 0, w, 0, 0, w, h)
            if (prepared !== bitmap) {
                prepared.recycle()
            }
            decodeFromLuminanceSource(RGBLuminanceSource(w, h, pixels))
                ?: throw IllegalStateException("لم يتم العثور على رمز QR صالح داخل الصورة")
        }
    }

    fun decodeQrFromUri(context: Context, uri: Uri): Result<String> {
        return runCatching {
            val rawBitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            } ?: throw IllegalArgumentException("تعذر فتح ملف الصورة المحددة")

            try {
                decodeQrFromBitmap(rawBitmap).getOrThrow()
            } finally {
                if (!rawBitmap.isRecycled) {
                    rawBitmap.recycle()
                }
            }
        }
    }

    fun decodeQrFromImageProxy(imageProxy: ImageProxy): String? {
        val plane = imageProxy.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val width = imageProxy.width
        val height = imageProxy.height
        if (width <= 0 || height <= 0) return null

        val yData = ByteArray(width * height)
        if (rowStride == width) {
            buffer.rewind()
            buffer.get(yData, 0, yData.size)
        } else {
            val rowBuffer = ByteArray(rowStride)
            for (row in 0 until height) {
                buffer.position(row * rowStride)
                val remaining = minOf(rowStride, buffer.remaining())
                if (remaining < width) break
                buffer.get(rowBuffer, 0, remaining)
                System.arraycopy(rowBuffer, 0, yData, row * width, width)
            }
        }

        val source = PlanarYUVLuminanceSource(yData, width, height, 0, 0, width, height, false)
        return decodeFromLuminanceSource(source)
    }

    fun saveQrBitmapToUri(context: Context, bitmap: Bitmap, destinationUri: Uri): Result<Unit> {
        return runCatching {
            context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IllegalStateException("فشل كتابة صورة PNG")
                }
                out.flush()
            } ?: throw IllegalStateException("تعذر فتح مسار الحفظ المحدد")
        }
    }

    fun shareQrBitmap(
        context: Context,
        bitmap: Bitmap,
        fileNamePrefix: String,
        chooserTitle: String
    ) {
        try {
            val exportDir = File(context.cacheDir, "qr_exports").apply { mkdirs() }
            exportDir.listFiles()?.forEach { old ->
                if (System.currentTimeMillis() - old.lastModified() > 24 * 60 * 60 * 1000L) {
                    old.delete()
                }
            }
            val safePrefix = fileNamePrefix.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "qr" }
            val outFile = File(exportDir, "${safePrefix}_${System.currentTimeMillis()}.png")
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
                fos.flush()
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, chooserTitle))
        } catch (t: Throwable) {
            AppNotificationManager.show("تعذر مشاركة صورة الباركود: ${t.localizedMessage}")
        }
    }

    private fun decodeFromLuminanceSource(source: LuminanceSource): String? {
        val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.CHARACTER_SET to "UTF-8"
        )
        val reader = MultiFormatReader()
        val attempts = listOf(
            BinaryBitmap(HybridBinarizer(source)),
            BinaryBitmap(GlobalHistogramBinarizer(source)),
            BinaryBitmap(HybridBinarizer(source.invert()))
        )
        for (binaryBitmap in attempts) {
            try {
                val res = reader.decode(binaryBitmap, hints)
                val text = res?.text?.trim().orEmpty()
                if (text.isNotEmpty()) return text
            } catch (_: Exception) {
                reader.reset()
            }
        }
        return null
    }

    private fun prepareOpaqueBitmap(src: Bitmap): Bitmap {
        val maxDim = maxOf(src.width, src.height).coerceAtLeast(1)
        val (targetW, targetH) = if (maxDim > MAX_DECODE_DIMENSION) {
            val scale = MAX_DECODE_DIMENSION.toFloat() / maxDim.toFloat()
            (src.width * scale).toInt().coerceAtLeast(1) to (src.height * scale).toInt().coerceAtLeast(1)
        } else {
            src.width.coerceAtLeast(1) to src.height.coerceAtLeast(1)
        }

        val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        val destRect = android.graphics.Rect(0, 0, targetW, targetH)
        canvas.drawBitmap(src, null, destRect, null)
        return out
    }
}
