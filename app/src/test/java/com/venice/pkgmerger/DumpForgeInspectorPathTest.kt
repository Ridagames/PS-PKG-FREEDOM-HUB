package com.venice.pkgmerger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DumpForgeInspectorPathTest {
    @Test
    fun acceptsNormalizedRelativePathsWithoutRewritingThem() {
        assertEquals("sce_sys/param.sfo", safeDumpInternalPath("sce_sys/param.sfo"))
        assertEquals("empty/deep", safeDumpInternalPath("empty/deep"))
    }

    @Test
    fun rejectsAmbiguousSeparatorsAndUnsafePaths() {
        listOf(
            "",
            "/absolute.bin",
            "C:/absolute.bin",
            "../escape.bin",
            "folder/../escape.bin",
            "folder//file.bin",
            "folder/file.bin/",
            "folder\\\\file.bin",
            "folder/./file.bin",
            "folder/\u0000file.bin"
        ).forEach { path ->
            assertNull("accepted unsafe internal path: $path", safeDumpInternalPath(path))
        }
    }
}
