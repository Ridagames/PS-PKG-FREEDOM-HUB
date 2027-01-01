package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/**
 * Kotlin port of PkgViewer.Core.Probing.PackageFormatProbe.
 * It checks signatures before trusting the extension and returns the extension
 * expected by the pinned Dump Forge reader.
 * Upstream project: pearlxcore/PkgViewer, licensed GPL-3.0: https://github.com/pearlxcore/PkgViewer
 */
internal object PkgViewerFormatProbe {
    private const val PFS_MAGIC = 20130315L
    private const val UFS2_MAGIC_OFFSET = 0x1055CL
    private const val UFS2_MAGIC = 0x19540119L

    fun resolveEngineExtension(context: Context, uri: Uri, extension: String): String {
        val ext = extension.lowercase(Locale.ROOT).removePrefix(".")
        val adapter = SafSourceAdapter(context, uri, "__source__/source.bin")
        return try {
            val header = runCatching {
                adapter.readAt("__source__/source.bin", 0L, 0x80)
            }.getOrDefault(ByteArray(0))
            val ufsMagic = runCatching {
                adapter.readAt("__source__/source.bin", UFS2_MAGIC_OFFSET, 4)
            }.getOrDefault(ByteArray(0))
            resolveFromHeader(header, ufsMagic, ext)
        } finally {
            adapter.close()
        }
    }

    internal fun resolveFromHeader(header: ByteArray, ufsMagic: ByteArray, extension: String): String {
        if (header.size >= 4) {
            when {
                header[0] == 0x7f.toByte() && header[1] == 'F'.code.toByte() &&
                    header[2] == 'I'.code.toByte() && header[3] == 'H'.code.toByte() -> return "pkg"
                header[0] == 0x7f.toByte() && header[1] == 'L'.code.toByte() &&
                    header[2] == 'I'.code.toByte() && header[3] == 'H'.code.toByte() -> return "pkg"
                header[0] == 0x7f.toByte() && header[1] == 'C'.code.toByte() &&
                    header[2] == 'N'.code.toByte() && header[3] == 'T'.code.toByte() -> return "pkg"
            }
        }

        if (header.size >= 8 && header[3] == 'E'.code.toByte() &&
            header[4] == 'X'.code.toByte() && header[5] == 'F'.code.toByte() &&
            header[6] == 'A'.code.toByte() && header[7] == 'T'.code.toByte()) return "exfat"

        if (header.size >= 16) {
            val pfs = ByteBuffer.wrap(header, 8, 8).order(ByteOrder.LITTLE_ENDIAN).getLong()
            if (pfs == PFS_MAGIC) return if (extension == "ffpfs") "ffpfs" else "ffpfsc"
        }

        if (ufsMagic.size == 4) {
            val magic = ByteBuffer.wrap(ufsMagic).order(ByteOrder.LITTLE_ENDIAN).getInt().toLong() and 0xffffffffL
            if (magic == UFS2_MAGIC) return "ffpkg"
        }

        return when (extension) {
            "fpkg" -> "pkg"
            "pkg", "ffpfsc", "ffpfs", "ffpkg", "exfat", "dump" -> extension
            else -> throw IOException("PkgViewer : signature de package inconnue pour l'extension ." + extension)
        }
    }
}
