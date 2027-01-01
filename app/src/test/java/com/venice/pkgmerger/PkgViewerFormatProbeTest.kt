package com.venice.pkgmerger

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PkgViewerFormatProbeTest {
    @Test
    fun recognizesPs4AndPs5PackageMagic() {
        for (magic in listOf(byteArrayOf(0x7f.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'H'.code.toByte()),
            byteArrayOf(0x7f, 'L'.code.toByte(), 'I'.code.toByte(), 'H'.code.toByte()),
            byteArrayOf(0x7f, 'C'.code.toByte(), 'N'.code.toByte(), 'T'.code.toByte()))) {
            assertEquals("pkg", PkgViewerFormatProbe.resolveFromHeader(magic, byteArrayOf(), "ffpkg"))
        }
    }

    @Test
    fun recognizesExfatBootSignature() {
        val header = ByteArray(16)
        "EXFAT".toByteArray(Charsets.US_ASCII).copyInto(header, 3)
        assertEquals("exfat", PkgViewerFormatProbe.resolveFromHeader(header, byteArrayOf(), "pkg"))
    }

    @Test
    fun distinguishesUfs2AndPfsImagesBySignatureAndHint() {
        val pfs = ByteArray(16)
        ByteBuffer.wrap(pfs, 8, 8).order(ByteOrder.LITTLE_ENDIAN).putLong(20130315L)
        assertEquals("ffpfsc", PkgViewerFormatProbe.resolveFromHeader(pfs, byteArrayOf(), "ffpfsc"))
        assertEquals("ffpfs", PkgViewerFormatProbe.resolveFromHeader(pfs, byteArrayOf(), "ffpfs"))

        val ufs = ByteArray(4)
        ByteBuffer.wrap(ufs).order(ByteOrder.LITTLE_ENDIAN).putInt(0x19540119)
        assertEquals("ffpkg", PkgViewerFormatProbe.resolveFromHeader(byteArrayOf(), ufs, "exfat"))
    }

    @Test
    fun retainsExtensionFallbackAndFpkgAlias() {
        assertEquals("pkg", PkgViewerFormatProbe.resolveFromHeader(byteArrayOf(), byteArrayOf(), "fpkg"))
        assertEquals("ffpfs", PkgViewerFormatProbe.resolveFromHeader(byteArrayOf(), byteArrayOf(), "ffpfs"))
        assertEquals("exfat", PkgViewerFormatProbe.resolveFromHeader(byteArrayOf(), byteArrayOf(), "exfat"))
    }
}
