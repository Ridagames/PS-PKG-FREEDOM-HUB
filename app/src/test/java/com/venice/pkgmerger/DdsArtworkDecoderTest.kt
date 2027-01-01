package com.venice.pkgmerger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DdsArtworkDecoderTest {
    private fun dds(fourCc: String, payload: ByteArray, width: Int = 4, height: Int = 4): ByteArray {
        val bytes = ByteArray(128 + payload.size)
        bytes[0] = 'D'.code.toByte()
        bytes[1] = 'D'.code.toByte()
        bytes[2] = 'S'.code.toByte()
        bytes[3] = ' '.code.toByte()
        fun putInt(at: Int, value: Int) {
            for (i in 0 until 4) bytes[at + i] = (value ushr (i * 8)).toByte()
        }
        putInt(4, 124)
        putInt(12, height)
        putInt(16, width)
        putInt(76, 32)
        for (i in fourCc.indices) bytes[84 + i] = fourCc[i].code.toByte()
        payload.copyInto(bytes, 128)
        return bytes
    }

    @Test
    fun decodesBc1RedBlock() {
        val payload = byteArrayOf(
            0x00, 0xF8.toByte(), // red 565
            0xE0.toByte(), 0x07, // green 565
            0, 0, 0, 0 // all pixels use palette entry zero
        )
        val image = DdsArtworkDecoder.decode(dds("DXT1", payload))!!
        assertEquals(4, image.width)
        assertEquals(4, image.height)
        assertEquals(0xFFFF0000.toInt(), image.pixels[0])
        assertEquals(0xFFFF0000.toInt(), image.pixels[15])
    }

    @Test
    fun decodesBc2ExplicitAlpha() {
        val payload = ByteArray(16)
        for (i in 0 until 8) payload[i] = 0xFF.toByte()
        payload[8] = 0x00
        payload[9] = 0xF8.toByte()
        payload[10] = 0xE0.toByte()
        payload[11] = 0x07
        val image = DdsArtworkDecoder.decode(dds("DXT3", payload))!!
        assertEquals(0xFFFF0000.toInt(), image.pixels[0])
    }

    @Test
    fun decodesBc3InterpolatedAlpha() {
        val payload = ByteArray(16)
        payload[0] = 0xFF.toByte()
        payload[1] = 0
        payload[8] = 0x00
        payload[9] = 0xF8.toByte()
        payload[10] = 0xE0.toByte()
        payload[11] = 0x07
        val image = DdsArtworkDecoder.decode(dds("DXT5", payload))!!
        assertEquals(0xFFFF0000.toInt(), image.pixels[0])
    }

    @Test
    fun rejectsTruncatedDdsAndUnknownFormats() {
        assertNull(DdsArtworkDecoder.decode(ByteArray(32)))
        assertNull(DdsArtworkDecoder.decode(dds("DXT7", ByteArray(16))))
    }
}
