package com.example.helpers

import android.graphics.Bitmap
import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import java.util.EnumMap

/**
 * Real ZXing QR Code & 1D Barcode Decoder for CameraX YUV frames and ARGB Bitmaps.
 * Supports upright, rotated (portrait camera sensors), inverted dark-theme QR codes,
 * and standard Code-128 / Code-39 / EAN / UPC barcodes.
 */
object QrBarcodeDecoderHelper {

    private val decodeHints: Map<DecodeHintType, Any> = EnumMap<DecodeHintType, Any>(DecodeHintType::class.java).apply {
        put(
            DecodeHintType.POSSIBLE_FORMATS,
            listOf(
                BarcodeFormat.QR_CODE,
                BarcodeFormat.CODE_128,
                BarcodeFormat.CODE_39,
                BarcodeFormat.EAN_13,
                BarcodeFormat.UPC_A
            )
        )
        put(DecodeHintType.TRY_HARDER, true)
        put(DecodeHintType.ALSO_INVERTED, true)
    }

    private val threadLocalReader = ThreadLocal<MultiFormatReader>()

    private fun getReader(): MultiFormatReader {
        var reader = threadLocalReader.get()
        if (reader == null) {
            reader = MultiFormatReader().apply { setHints(decodeHints) }
            threadLocalReader.set(reader)
        }
        return reader
    }

    fun decodeImageProxy(imageProxy: ImageProxy): String? {
        val plane = imageProxy.planes.firstOrNull() ?: return null
        val width = imageProxy.width
        val height = imageProxy.height
        if (width <= 16 || height <= 16) return null

        val buffer = plane.buffer
        buffer.rewind()
        val yBytes = ByteArray(buffer.remaining())
        buffer.get(yBytes)

        return decodeYPlaneBytes(
            yBytes = yBytes,
            width = width,
            height = height,
            rowStride = plane.rowStride,
            tryRotated90 = true
        )
    }

    fun decodeYPlaneBytes(
        yBytes: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int = width,
        tryRotated90: Boolean = true
    ): String? {
        if (width <= 16 || height <= 16 || yBytes.isEmpty()) return null

        // Normalize tightly-packed Y array when rowStride > width (common on CameraX ImageProxy)
        val packedY: ByteArray = if (rowStride == width && yBytes.size >= width * height) {
            yBytes
        } else {
            val dense = ByteArray(width * height)
            val safeRowStride = rowStride.coerceAtLeast(width)
            for (y in 0 until height) {
                val srcStart = y * safeRowStride
                val copyLen = minOf(width, yBytes.size - srcStart)
                if (copyLen > 0) {
                    System.arraycopy(yBytes, srcStart, dense, y * width, copyLen)
                }
            }
            dense
        }

        decodePackedGray(packedY, width, height)?.let { return it }

        if (tryRotated90) {
            // Rotate 90 deg clockwise for vertical/1D barcodes scanned in portrait orientation
            val rotated = ByteArray(width * height)
            for (y in 0 until height) {
                val srcRow = y * width
                val dstCol = height - 1 - y
                for (x in 0 until width) {
                    rotated[x * height + dstCol] = packedY[srcRow + x]
                }
            }
            decodePackedGray(rotated, height, width)?.let { return it }
        }

        return null
    }

    private fun decodePackedGray(gray: ByteArray, width: Int, height: Int): String? {
        val reader = getReader()
        val source = PlanarYUVLuminanceSource(
            gray,
            width,
            height,
            0,
            0,
            width,
            height,
            false
        )
        return try {
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text?.takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            try {
                reader.decodeWithState(BinaryBitmap(GlobalHistogramBinarizer(source))).text?.takeIf { it.isNotBlank() }
            } catch (_: Throwable) {
                null
            }
        } finally {
            reader.reset()
        }
    }

    fun decodeArgbBitmap(bitmap: Bitmap): String? {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 8 || h <= 8) return null
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val reader = getReader()
        val source = RGBLuminanceSource(w, h, pixels)
        return try {
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text?.takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            try {
                reader.decodeWithState(BinaryBitmap(GlobalHistogramBinarizer(source))).text?.takeIf { it.isNotBlank() }
            } catch (_: Throwable) {
                null
            }
        } finally {
            reader.reset()
        }
    }
}
