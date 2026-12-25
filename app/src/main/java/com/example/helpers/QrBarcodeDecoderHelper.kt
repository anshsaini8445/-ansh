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
 * High-Speed Real ZXing Square QR Code Decoder for CameraX YUV frames and ARGB Bitmaps.
 * Supports full-frame, center-reticle cropped (eliminating surrounding room/screen glare),
 * 90-degree rotated portrait camera sensors, and inverted dark-theme square QR codes.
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
                BarcodeFormat.EAN_8,
                BarcodeFormat.UPC_A,
                BarcodeFormat.DATA_MATRIX,
                BarcodeFormat.AZTEC
            )
        )
        put(DecodeHintType.TRY_HARDER, true)
        put(DecodeHintType.ALSO_INVERTED, true)
        put(DecodeHintType.CHARACTER_SET, "UTF-8")
    }

    private val threadLocalReader = ThreadLocal<MultiFormatReader>()
    private val threadLocalRawBuffer = ThreadLocal<ByteArray>()
    private val threadLocalDenseBuffer = ThreadLocal<ByteArray>()
    private val threadLocalRotBuffer = ThreadLocal<ByteArray>()
    private val threadLocalPixelBuffer = ThreadLocal<IntArray>()

    private fun obtainByteBuffer(slot: ThreadLocal<ByteArray>, requiredSize: Int): ByteArray {
        val current = slot.get()
        if (current != null && current.size >= requiredSize) return current
        val next = ByteArray(requiredSize)
        slot.set(next)
        return next
    }

    private fun obtainIntBuffer(requiredSize: Int): IntArray {
        val current = threadLocalPixelBuffer.get()
        if (current != null && current.size >= requiredSize) return current
        val next = IntArray(requiredSize)
        threadLocalPixelBuffer.set(next)
        return next
    }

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
        val remaining = buffer.remaining()
        if (remaining <= 0) return null
        val rawBytes = obtainByteBuffer(threadLocalRawBuffer, remaining)
        buffer.get(rawBytes, 0, remaining)

        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride.coerceAtLeast(1)

        // Normalize to tightly-packed 1-byte-per-pixel Y luminance plane
        val packedY: ByteArray = if (pixelStride == 1 && rowStride == width && remaining >= width * height) {
            rawBytes
        } else {
            val dense = obtainByteBuffer(threadLocalDenseBuffer, width * height)
            for (y in 0 until height) {
                val rowStart = y * rowStride
                val dstRow = y * width
                if (pixelStride == 1) {
                    val copyLen = minOf(width, (remaining - rowStart).coerceAtLeast(0))
                    if (copyLen > 0) {
                        System.arraycopy(rawBytes, rowStart, dense, dstRow, copyLen)
                    }
                } else {
                    for (x in 0 until width) {
                        val srcIdx = rowStart + x * pixelStride
                        if (srcIdx < remaining) {
                            dense[dstRow + x] = rawBytes[srcIdx]
                        }
                    }
                }
            }
            dense
        }

        return decodeYPlaneBytes(
            yBytes = packedY,
            width = width,
            height = height,
            rowStride = width,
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

        val packedY: ByteArray = if (rowStride == width && yBytes.size >= width * height) {
            yBytes
        } else {
            val dense = obtainByteBuffer(threadLocalDenseBuffer, width * height)
            val safeRowStride = rowStride.coerceAtLeast(width)
            for (y in 0 until height) {
                val srcStart = y * safeRowStride
                val copyLen = minOf(width, (yBytes.size - srcStart).coerceAtLeast(0))
                if (copyLen > 0) {
                    System.arraycopy(yBytes, srcStart, dense, y * width, copyLen)
                }
            }
            dense
        }

        // 1. Try full frame upright (0 deg)
        decodePackedGray(packedY, width, height, 0, 0, width, height)?.let { return it }

        // 2. Try center-cropped square (72% and 56% of minDimension) to isolate QR/Barcode from screen glare
        val cropSize = (minOf(width, height) * 0.72f).toInt().coerceAtLeast(32)
        if (cropSize < width || cropSize < height) {
            val left = (width - cropSize) / 2
            val top = (height - cropSize) / 2
            decodePackedGray(packedY, width, height, left, top, cropSize, cropSize)?.let { return it }
        }
        val tightCrop = (minOf(width, height) * 0.56f).toInt().coerceAtLeast(32)
        if (tightCrop < cropSize && (tightCrop < width || tightCrop < height)) {
            val left = (width - tightCrop) / 2
            val top = (height - tightCrop) / 2
            decodePackedGray(packedY, width, height, left, top, tightCrop, tightCrop)?.let { return it }
        }

        if (tryRotated90) {
            // Rotate 90 deg clockwise for portrait camera sensors
            val rotated = obtainByteBuffer(threadLocalRotBuffer, width * height)
            for (y in 0 until height) {
                val srcRow = y * width
                val dstCol = height - 1 - y
                for (x in 0 until width) {
                    rotated[x * height + dstCol] = packedY[srcRow + x]
                }
            }
            val rotW = height
            val rotH = width

            // 3. Try full frame & center-cropped square rotated 90 deg
            decodePackedGray(rotated, rotW, rotH, 0, 0, rotW, rotH)?.let { return it }
            if (cropSize < rotW || cropSize < rotH) {
                val left = (rotW - cropSize) / 2
                val top = (rotH - cropSize) / 2
                decodePackedGray(rotated, rotW, rotH, left, top, cropSize, cropSize)?.let { return it }
            }

            // 4. Try 270 deg counter-clockwise (mirror of 90 deg) for reverse-sensor devices
            for (y in 0 until height) {
                val srcRow = y * width
                for (x in 0 until width) {
                    rotated[(width - 1 - x) * height + y] = packedY[srcRow + x]
                }
            }
            if (cropSize < rotW || cropSize < rotH) {
                val left = (rotW - cropSize) / 2
                val top = (rotH - cropSize) / 2
                decodePackedGray(rotated, rotW, rotH, left, top, cropSize, cropSize)?.let { return it }
            }
            decodePackedGray(rotated, rotW, rotH, 0, 0, rotW, rotH)?.let { return it }

            // 5. Try 180 deg upside-down crop
            val total = width * height
            for (i in 0 until total) {
                rotated[total - 1 - i] = packedY[i]
            }
            if (cropSize < width || cropSize < height) {
                val left = (width - cropSize) / 2
                val top = (height - cropSize) / 2
                decodePackedGray(rotated, width, height, left, top, cropSize, cropSize)?.let { return it }
            }
        }

        return null
    }

    private fun decodePackedGray(
        gray: ByteArray,
        dataWidth: Int,
        dataHeight: Int,
        left: Int,
        top: Int,
        cropWidth: Int,
        cropHeight: Int
    ): String? {
        val reader = getReader()
        val source = try {
            PlanarYUVLuminanceSource(
                gray,
                dataWidth,
                dataHeight,
                left,
                top,
                cropWidth,
                cropHeight,
                false
            )
        } catch (_: Throwable) {
            return null
        }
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
        val isHw = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
            bitmap.config == Bitmap.Config.HARDWARE
        val readableBmp = if (isHw) bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null else bitmap
        val pixels = obtainIntBuffer(w * h)
        try {
            readableBmp.getPixels(pixels, 0, w, 0, 0, w, h)
        } finally {
            if (isHw) runCatching { readableBmp.recycle() }
        }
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
