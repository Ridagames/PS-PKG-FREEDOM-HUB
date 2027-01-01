package com.venice.pkgmerger

import android.graphics.Bitmap
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Bounded DDS decoder for the BC1/BC2/BC3 artwork commonly carried by PS4/PS5 packages. */
internal object DdsArtworkDecoder {
    data class Image(val width: Int, val height: Int, val pixels: IntArray) {
        fun toBitmap(): Bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private const val MAX_PIXELS = 16_777_216L

    fun decode(bytes: ByteArray): Image? {
        if (bytes.size < 128 || bytes[0] != 'D'.code.toByte() ||
            bytes[1] != 'D'.code.toByte() || bytes[2] != 'S'.code.toByte() ||
            bytes[3] != ' '.code.toByte()) return null
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (b.getInt(4) != 124 || b.getInt(76) != 32) return null
        val height = b.getInt(12)
        val width = b.getInt(16)
        if (width <= 0 || height <= 0 || width.toLong() * height.toLong() > MAX_PIXELS) return null

        val fourCc = String(bytes, 84, 4, Charsets.US_ASCII)
        var dataAt = 128
        val format = when (fourCc) {
            "DXT1" -> "BC1"
            "DXT3" -> "BC2"
            "DXT5" -> "BC3"
            "DX10" -> {
                if (bytes.size < 148) return null
                dataAt = 148
                when (b.getInt(128)) {
                    71, 72 -> "BC1"
                    74, 75 -> "BC2"
                    77, 78 -> "BC3"
                    else -> return null
                }
            }
            else -> if ((b.getInt(80) and 0x40) != 0 && b.getInt(88) == 32) "RGBA32" else return null
        }

        val pixels = IntArray(width * height)
        if (format == "RGBA32") {
            val rMask = b.getInt(92).toLong() and 0xFFFF_FFFFL
            val gMask = b.getInt(96).toLong() and 0xFFFF_FFFFL
            val bMask = b.getInt(100).toLong() and 0xFFFF_FFFFL
            val aMask = b.getInt(104).toLong() and 0xFFFF_FFFFL
            if (rMask == 0L || gMask == 0L || bMask == 0L) return null
            val required = width.toLong() * height.toLong() * 4L
            if (required > bytes.size.toLong() - dataAt) return null
            var at = dataAt
            for (i in pixels.indices) {
                val value = b.getInt(at).toLong() and 0xFFFF_FFFFL
                at += 4
                val red = channel(value, rMask)
                val green = channel(value, gMask)
                val blue = channel(value, bMask)
                val alpha = if (aMask == 0L) 255 else channel(value, aMask)
                pixels[i] = (alpha shl 24) or (red shl 16) or (green shl 8) or blue
            }
            return Image(width, height, pixels)
        }

        val blockBytes = if (format == "BC1") 8 else 16
        val blocksX = (width + 3) / 4
        val blocksY = (height + 3) / 4
        val required = blocksX.toLong() * blocksY.toLong() * blockBytes
        if (required > bytes.size.toLong() - dataAt) return null
        var at = dataAt
        for (by in 0 until blocksY) {
            for (bx in 0 until blocksX) {
                val alpha = when (format) {
                    "BC2" -> decodeBc2Alpha(bytes, at).also { at += 8 }
                    "BC3" -> decodeBc3Alpha(bytes, at).also { at += 8 }
                    else -> null
                }
                val c0 = u16(bytes, at)
                val c1 = u16(bytes, at + 2)
                val indices = u32(bytes, at + 4)
                val palette = colorPalette(c0, c1, format != "BC1")
                at += 8
                for (py in 0 until 4) {
                    for (px in 0 until 4) {
                        val x = bx * 4 + px
                        val y = by * 4 + py
                        if (x >= width || y >= height) continue
                        val p = py * 4 + px
                        val colorIndex = ((indices ushr (p * 2)) and 3L).toInt()
                        val color = palette[colorIndex]
                        val a = alpha?.get(p) ?: (color ushr 24)
                        pixels[y * width + x] = (a shl 24) or (color and 0x00FF_FFFF)
                    }
                }
            }
        }
        return Image(width, height, pixels)
    }

    private fun u16(bytes: ByteArray, at: Int): Int =
        (bytes[at].toInt() and 255) or ((bytes[at + 1].toInt() and 255) shl 8)

    private fun u32(bytes: ByteArray, at: Int): Long =
        (bytes[at].toLong() and 255L) or
            ((bytes[at + 1].toLong() and 255L) shl 8) or
            ((bytes[at + 2].toLong() and 255L) shl 16) or
            ((bytes[at + 3].toLong() and 255L) shl 24)

    private fun channel(value: Long, mask: Long): Int {
        val shift = java.lang.Long.numberOfTrailingZeros(mask)
        val max = mask ushr shift
        return (((value and mask) ushr shift) * 255L / max).toInt().coerceIn(0, 255)
    }

    private fun rgb565(value: Int): Int {
        val r = ((value ushr 11) and 31) * 255 / 31
        val g = ((value ushr 5) and 63) * 255 / 63
        val bl = (value and 31) * 255 / 31
        return (255 shl 24) or (r shl 16) or (g shl 8) or bl
    }

    private fun mix(a: Int, b: Int, wa: Int, wb: Int, divisor: Int): Int {
        val r = (((a ushr 16) and 255) * wa + ((b ushr 16) and 255) * wb) / divisor
        val g = (((a ushr 8) and 255) * wa + ((b ushr 8) and 255) * wb) / divisor
        val bl = ((a and 255) * wa + (b and 255) * wb) / divisor
        return (255 shl 24) or (r shl 16) or (g shl 8) or bl
    }

    private fun colorPalette(c0: Int, c1: Int, forceFour: Boolean): IntArray {
        val a = rgb565(c0)
        val b = rgb565(c1)
        return if (forceFour || c0 > c1) {
            intArrayOf(a, b, mix(a, b, 2, 1, 3), mix(a, b, 1, 2, 3))
        } else {
            intArrayOf(a, b, mix(a, b, 1, 1, 2), 0)
        }
    }

    private fun decodeBc2Alpha(bytes: ByteArray, at: Int): IntArray {
        var bits = 0L
        for (i in 0 until 8) bits = bits or ((bytes[at + i].toLong() and 255L) shl (i * 8))
        return IntArray(16) { i -> (((bits ushr (i * 4)) and 15L) * 17L).toInt() }
    }

    private fun decodeBc3Alpha(bytes: ByteArray, at: Int): IntArray {
        val a0 = bytes[at].toInt() and 255
        val a1 = bytes[at + 1].toInt() and 255
        val palette = IntArray(8)
        palette[0] = a0
        palette[1] = a1
        if (a0 > a1) {
            for (i in 1..6) palette[i + 1] = ((7 - i) * a0 + i * a1) / 7
        } else {
            for (i in 1..4) palette[i + 1] = ((5 - i) * a0 + i * a1) / 5
            palette[6] = 0
            palette[7] = 255
        }
        var indices = 0L
        for (i in 0 until 6) indices = indices or ((bytes[at + 2 + i].toLong() and 255L) shl (i * 8))
        return IntArray(16) { i -> palette[((indices ushr (i * 3)) and 7L).toInt()] }
    }
}
