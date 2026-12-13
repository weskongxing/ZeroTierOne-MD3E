package io.legado.app.feature.zerotier.ui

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
import io.legado.app.feature.zerotier.data.ZeroTierValidators

internal object ZeroTierQrDecoder {
    private val HEX_16_REGEX = Regex("(?<![0-9a-fA-F])([0-9a-fA-F]{16})(?![0-9a-fA-F])")

    private val decodeHints = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.CHARACTER_SET to "UTF-8",
    )

    fun extractNetworkId(rawText: String?): String? {
        val text = rawText?.trim().orEmpty()
        if (text.isEmpty()) return null
        val compact = text.filterNot { it.isWhitespace() || it == '-' }
        if (ZeroTierValidators.isValidNetworkId(compact)) {
            return compact.lowercase()
        }
        val match = HEX_16_REGEX.find(text)?.groupValues?.getOrNull(1)
        if (match != null && ZeroTierValidators.isValidNetworkId(match)) {
            return match.lowercase()
        }
        return null
    }

    fun decodeImageProxy(image: ImageProxy): String? {
        val plane = image.planes.firstOrNull() ?: return null
        val width = image.width
        val height = image.height
        val rowStride = plane.rowStride
        val buffer = plane.buffer
        val data = ByteArray(buffer.remaining())
        buffer.get(data)

        // Compact Y-plane rows when rowStride > width so PlanarYUVLuminanceSource matches cleanly.
        val yBytes = if (rowStride == width) {
            data
        } else {
            ByteArray(width * height).also { out ->
                val maxRows = minOf(height, data.size / rowStride)
                for (row in 0 until maxRows) {
                    System.arraycopy(data, row * rowStride, out, row * width, width)
                }
            }
        }

        val source = PlanarYUVLuminanceSource(
            yBytes,
            width,
            height,
            0,
            0,
            width,
            height,
            false,
        )
        return decodeLuminanceSource(source)
    }

    fun decodeBitmap(bitmap: Bitmap): String? {
        val maxDim = 1280
        val scaled = if (bitmap.width > maxDim || bitmap.height > maxDim) {
            val scale = maxDim.toFloat() / maxOf(bitmap.width, bitmap.height).toFloat()
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true,
            )
        } else {
            bitmap
        }
        val w = scaled.width
        val h = scaled.height
        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)
        if (scaled !== bitmap) {
            scaled.recycle()
        }
        val source = RGBLuminanceSource(w, h, pixels)
        return decodeLuminanceSource(source)
    }

    private fun decodeLuminanceSource(source: com.google.zxing.LuminanceSource): String? {
        val reader = MultiFormatReader().apply { setHints(decodeHints) }
        val primary = runCatching {
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
        }.getOrNull()
        if (!primary.isNullOrBlank()) return primary

        reader.reset()
        return runCatching {
            reader.decodeWithState(BinaryBitmap(GlobalHistogramBinarizer(source))).text
        }.getOrNull()
    }
}
