package com.venice.pkgmerger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InspectorFormatsTest {
    @Test
    fun acceptsEverySupportedPackageAndImageFormat() {
        assertEquals(
            setOf("pkg", "fpkg", "exfat", "ffpkg", "ffpfs", "ffpfsc"),
            InspectorFormats.readableExtensions
        )
    }

    @Test
    fun normalizesOnlyTheFpkgAlias() {
        assertEquals("pkg", InspectorFormats.normalize("FPKG"))
        assertEquals("pkg", InspectorFormats.normalize(".fpkg"))
        assertEquals("ffpfsc", InspectorFormats.normalize("FFPFSC"))
        assertTrue(InspectorFormats.readableExtensions.contains("ffpfsc"))
    }
}
