package com.venice.pkgmerger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class InspectorTreeIndexTest {
    private fun info(
        files: List<DumpForgeFile>,
        emptyDirs: List<String> = emptyList(),
        kind: String = "pkg",
        titleId: String = ""
    ) = DumpForgeInfo(
        kind = kind,
        title = "",
        titleId = titleId,
        contentId = "",
        version = "",
        firmware = "",
        sdk = "",
        totalBytes = files.sumOf { it.size.coerceAtLeast(0L) },
        sourceBytes = 0L,
        ps4Kind = "",
        entitlementKey = "",
        coverDataUrl = "",
        details = emptyList(),
        findings = emptyList(),
        files = files,
        emptyDirs = emptyDirs
    )

    @Test
    fun createsEveryParentAndKeepsEmptyDirectories() {
        val (entries, children) = InspectorTreeIndex.build(
            info(listOf(DumpForgeFile("sce_sys/param.json", 32)), listOf("empty/deep"))
        )
        assertTrue(entries.any { it.directory && it.path == "sce_sys" })
        assertTrue(entries.any { it.directory && it.path == "empty" })
        assertTrue(entries.any { it.directory && it.path == "empty/deep" })
        assertEquals(listOf("sce_sys/param.json"), children["sce_sys"]?.map { it.path })
        assertTrue(children["empty/deep"].isNullOrEmpty())
    }

    @Test
    fun preservesZeroLengthAndUnreadableEntries() {
        val (entries, _) = InspectorTreeIndex.build(
            info(listOf(
                DumpForgeFile("zero.bin", 0L),
                DumpForgeFile("unknown.bin", -1L, readable = false)
            ))
        )
        assertTrue(entries.any { !it.directory && it.path == "zero.bin" && it.size == 0L })
        assertTrue(entries.any { !it.directory && it.path == "unknown.bin" && it.size == -1L && !it.readable })
    }

    @Test
    fun rejectsDuplicateFilesInsteadOfCreatingAmbiguousTree() {
        val error = runCatching {
            InspectorTreeIndex.build(info(listOf(
                DumpForgeFile("sce_sys/param.json", 10),
                DumpForgeFile("sce_sys/param.json", 12)
            )))
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(error?.message.orEmpty().contains("dupliqué"))
    }

    @Test
    fun rejectsTraversalAndAbsolutePaths() {
        listOf("../escape.bin", "folder/../../escape.bin", "/absolute.bin", "folder/./file.bin", "folder\\\\file.bin", "folder//file.bin", "folder/file.bin/").forEach { path ->
            val error = runCatching {
                InspectorTreeIndex.build(info(listOf(DumpForgeFile(path, 1))))
            }.exceptionOrNull()
            assertTrue("accepted unsafe path: $path", error is IOException)
        }
    }

    @Test
    fun rejectsDuplicateExplicitDirectories() {
        val error = runCatching {
            InspectorTreeIndex.build(info(emptyList(), listOf("empty", "empty")))
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(error?.message.orEmpty().contains("Dossier dupliqué"))
    }

    @Test
    fun rejectsFileDirectoryAndParentConflicts() {
        val directCollision = runCatching {
            InspectorTreeIndex.build(info(listOf(DumpForgeFile("same", 1)), listOf("same")))
        }.exceptionOrNull()
        assertTrue(directCollision is IOException)

        val parentCollision = runCatching {
            InspectorTreeIndex.build(info(listOf(
                DumpForgeFile("parent", 1),
                DumpForgeFile("parent/child.bin", 2)
            )))
        }.exceptionOrNull()
        assertTrue(parentCollision is IOException)
    }

    @Test
    fun rejectsInvalidSizesAndOverflowingSourceRanges() {
        val invalidSize = runCatching {
            InspectorTreeIndex.build(info(listOf(DumpForgeFile("bad.bin", -2L, readable = false))))
        }.exceptionOrNull()
        assertTrue(invalidSize is IOException)

        val readableUnknownSize = runCatching {
            InspectorTreeIndex.build(info(listOf(DumpForgeFile("unknown.bin", -1L))))
        }.exceptionOrNull()
        assertTrue(readableUnknownSize is IOException)

        val overflow = runCatching {
            InspectorTreeIndex.build(info(listOf(DumpForgeFile("overflow.bin", 1L, Long.MAX_VALUE))))
        }.exceptionOrNull()
        assertTrue(overflow is IOException)
    }

    @Test
    fun portsPs4Image0AndSc0ToPkgViewerLogicalLayoutAndKeepsPhysicalReadPaths() {
        val source = info(
            listOf(
                DumpForgeFile("Image0/eboot.bin", 100),
                DumpForgeFile("Sc0/param.sfo", 20),
                DumpForgeFile("Sc0/sce_sys/param.sfo", 24)
            ),
            emptyDirs = listOf("Image0/data/empty", "Sc0/trophy"),
            titleId = "CUSA12345"
        )
        val (entries, _) = InspectorTreeIndex.build(source)
        val files = entries.filter { !it.directory }
        assertTrue(files.any { it.path == "eboot.bin" && it.rawPath == "Image0/eboot.bin" })
        assertTrue(files.any { it.path == "sce_sys/param.sfo" && it.rawPath == "Sc0/sce_sys/param.sfo" })
        assertTrue(entries.any { it.directory && it.path == "data/empty" })
        assertTrue(entries.any { it.directory && it.path == "sce_sys/trophy" })
        assertTrue(PkgViewerTreePort.adapt(source).findings.any { it.contains("collision sur sce_sys/param.sfo") })
    }

    @Test
    fun rejectsCaseOnlyDuplicatePathsInPs4LikePkgViewer() {
        val error = runCatching {
            InspectorTreeIndex.build(info(listOf(
                DumpForgeFile("Image0/Foo.bin", 1),
                DumpForgeFile("Image0/foo.bin", 2)
            ), titleId = "CUSA12345"))
        }.exceptionOrNull()
        assertTrue(error is IOException)
    }

    @Test
    fun leavesPs5AndAlreadyFlattenedPs4TreesUnchanged() {
        val ps5 = info(listOf(DumpForgeFile("Image0/eboot.bin", 10)), titleId = "PPSA12345")
        assertEquals("Image0/eboot.bin", InspectorTreeIndex.build(ps5).first.single { !it.directory }.path)

        val flatPs4 = info(listOf(DumpForgeFile("sce_sys/param.sfo", 10)), titleId = "CUSA12345")
        assertEquals("sce_sys/param.sfo", InspectorTreeIndex.build(flatPs4).first.single { !it.directory }.path)
    }

    @Test
    fun portsPs5FfpkgAndExfatVirtualGameRootAndKeepsSourcePaths() {
        val source = info(
            listOf(
                DumpForgeFile("games/title/sce_sys/param.json", 40),
                DumpForgeFile("games/title/eboot.bin", 100),
                DumpForgeFile("other/readme.txt", 10)
            ),
            emptyDirs = listOf("games/title/data/empty"),
            titleId = "PPSA12345"
        )
        for (format in listOf("ffpkg", "exfat")) {
            val (entries, _) = InspectorTreeIndex.build(source, format)
            val files = entries.filter { !it.directory }
            assertEquals(2, files.size)
            assertTrue(files.any { it.path == "sce_sys/param.json" && it.rawPath == "games/title/sce_sys/param.json" })
            assertTrue(files.any { it.path == "eboot.bin" && it.rawPath == "games/title/eboot.bin" })
            assertTrue(entries.any { it.directory && it.path == "data/empty" })
        }
    }

    @Test
    fun rejectsMissingOrMultiplePs5GameRootsForFfpkgAndExfat() {
        val missing = runCatching {
            InspectorTreeIndex.build(info(listOf(DumpForgeFile("eboot.bin", 10)), titleId = "PPSA12345"), "exfat")
        }.exceptionOrNull()
        assertTrue(missing is IOException)

        val multiple = runCatching {
            InspectorTreeIndex.build(info(listOf(
                DumpForgeFile("one/sce_sys/param.json", 10),
                DumpForgeFile("two/sce_sys/param.json", 10)
            ), titleId = "PPSA12345"), "ffpkg")
        }.exceptionOrNull()
        assertTrue(multiple is IOException)
    }

    @Test
    fun acceptsCaseDistinctPathsForCaseSensitivePackageReaders() {
        val (entries, _) = InspectorTreeIndex.build(info(listOf(
            DumpForgeFile("Folder/A.bin", 1),
            DumpForgeFile("folder/a.bin", 2)
        ), kind = "ffpkg"))
        assertEquals(2, entries.count { !it.directory })
        assertFalse(entries.any { it.directory && it.path == "Folder/A.bin" })
    }
}
