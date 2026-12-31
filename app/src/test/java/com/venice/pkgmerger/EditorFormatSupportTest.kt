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
        assertTrue(EditorFormatSupport.forExtension("fpkg").all { !it.enabled })
    }

    @Test
    fun pkgOperationsExposeTheirRealLimits() {
        val capabilities = EditorFormatSupport.forExtension("pkg").associateBy { it.operation }
        assertTrue(capabilities.getValue(EditorFormatSupport.Operation.INSPECT).enabled)
        assertTrue(capabilities.getValue(EditorFormatSupport.Operation.ADD).enabled)
        assertTrue(capabilities.getValue(EditorFormatSupport.Operation.DELETE).enabled)
        assertTrue(capabilities.getValue(EditorFormatSupport.Operation.REPLACE).enabled)
        assertTrue(capabilities.getValue(EditorFormatSupport.Operation.ADD).limit.contains("reconstruction complète"))
    }

    @Test
    fun fakePackagesUsePkgExtensionAndAreDistinctFromFfpkgFilesystemImages() {
        val pkg = EditorFormatSupport.forExtension(".pkg").associateBy { it.operation }
        assertTrue(pkg.getValue(EditorFormatSupport.Operation.INSPECT).enabled)
        assertTrue(pkg.getValue(EditorFormatSupport.Operation.REPLACE).enabled)
        assertTrue(pkg.getValue(EditorFormatSupport.Operation.ADD).enabled)
        assertTrue(pkg.getValue(EditorFormatSupport.Operation.DELETE).enabled)

        val ffpkg = EditorFormatSupport.forExtension("ffpkg").associateBy { it.operation }
        assertTrue(ffpkg.getValue(EditorFormatSupport.Operation.INSPECT).enabled)
        assertTrue(ffpkg.getValue(EditorFormatSupport.Operation.REPLACE).enabled)
        assertTrue(ffpkg.getValue(EditorFormatSupport.Operation.ADD).enabled)
        assertTrue(ffpkg.getValue(EditorFormatSupport.Operation.ADD).limit.contains("allocateur par groupes de cylindres"))
        assertTrue(ffpkg.getValue(EditorFormatSupport.Operation.DELETE).enabled)
    }

    @Test
    fun exfatSupportsOnlyDocumentedOperations() {
        val capabilities = EditorFormatSupport.forExtension("exfat").associateBy { it.operation }
        assertTrue(capabilities.values.all { it.enabled })
        assertTrue(capabilities.getValue(EditorFormatSupport.Operation.ADD).limit.contains("NoFatChain"))
        assertTrue(capabilities.getValue(EditorFormatSupport.Operation.REPLACE).limit.contains("taille identique"))
    }

    @Test
    fun officialRetailPackagesAreNeverWritable() {
        assertTrue(EditorFormatSupport.isOfficialPs4Package(Int.MIN_VALUE))
        assertFalse(EditorFormatSupport.isOfficialPs4Package(0))
        assertTrue(EditorFormatSupport.isOfficialPs5Fih(0x80))
        assertFalse(EditorFormatSupport.isOfficialPs5Fih(0x00))
    }

    @Test
    fun ffpkgAndFfpfsExposeTheirImplementedOperations() {
        val ufs2 = EditorFormatSupport.forExtension("ffpkg").associateBy { it.operation }
        assertTrue(ufs2.getValue(EditorFormatSupport.Operation.INSPECT).enabled)
        assertTrue(ufs2.getValue(EditorFormatSupport.Operation.REPLACE).enabled)
        assertTrue(ufs2.getValue(EditorFormatSupport.Operation.DELETE).enabled)
        assertTrue(ufs2.getValue(EditorFormatSupport.Operation.ADD).enabled)
        assertTrue(ufs2.getValue(EditorFormatSupport.Operation.ADD).limit.contains("allocateur par groupes de cylindres"))

        val pfs = EditorFormatSupport.forExtension("ffpfs").associateBy { it.operation }
        assertTrue(pfs.getValue(EditorFormatSupport.Operation.INSPECT).enabled)
        assertTrue(pfs.getValue(EditorFormatSupport.Operation.REPLACE).enabled)
        assertTrue(pfs.getValue(EditorFormatSupport.Operation.DELETE).enabled)
        assertTrue(pfs.getValue(EditorFormatSupport.Operation.ADD).enabled)
        assertTrue(ufs2.getValue(EditorFormatSupport.Operation.INSPECT).limit.contains("ShadowMountPlus"))
        assertTrue(pfs.getValue(EditorFormatSupport.Operation.INSPECT).limit.contains("ShadowMountPlus"))
        assertTrue(EditorFormatSupport.forExtension("exfat").first { it.operation == EditorFormatSupport.Operation.INSPECT }.limit.contains("ShadowMountPlus"))
    }

    @Test
    fun unknownFormatsAreRejected() {
        val capabilities = EditorFormatSupport.forExtension("unknown")
        assertTrue(capabilities.isNotEmpty())
        assertFalse(capabilities.any { it.enabled })
    }
}
