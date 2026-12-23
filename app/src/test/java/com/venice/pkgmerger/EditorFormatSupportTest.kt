package com.venice.pkgmerger

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorFormatSupportTest {
    @Test
    fun ffpfscIsExplicitlyUnsupported() {
        val capabilities = EditorFormatSupport.forExtension("ffpfsc")
        assertTrue(capabilities.isNotEmpty())
        assertTrue(capabilities.all { !it.enabled })
    }

    @Test
    fun pkgOperationsExposeTheirRealLimits() {
        val capabilities = EditorFormatSupport.forExtension("pkg").associateBy { it.operation }
        assertTrue(capabilities.getValue(EditorFormatSupport.Operation.INSPECT).enabled)
        assertTrue(capabilities.getValue(EditorFormatSupport.Operation.ADD).enabled)
        assertTrue(capabilities.getValue(EditorFormatSupport.Operation.DELETE).enabled)
        assertTrue(capabilities.getValue(EditorFormatSupport.Operation.REPLACE).enabled)
        assertTrue(capabilities.getValue(EditorFormatSupport.Operation.ADD).limit.contains("32 Mio"))
    }

    @Test
    fun exfatSupportsOnlyDocumentedOperations() {
        val capabilities = EditorFormatSupport.forExtension("exfat").associateBy { it.operation }
        assertTrue(capabilities.values.all { it.enabled })
        assertTrue(capabilities.getValue(EditorFormatSupport.Operation.ADD).limit.contains("NoFatChain"))
        assertTrue(capabilities.getValue(EditorFormatSupport.Operation.REPLACE).limit.contains("taille identique"))
    }

    @Test
    fun unknownFormatsAreRejected() {
        val capabilities = EditorFormatSupport.forExtension("unknown")
        assertTrue(capabilities.isNotEmpty())
        assertFalse(capabilities.any { it.enabled })
    }
}
