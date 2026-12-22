package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.IOException

/** Validateurs natifs dédiés aux formats image FFPKG (UFS2) et FFPFS (PFS). */
internal class OtherFormatInspector(context: Context, sourceUri: Uri) {
    private val sourcePath = sourceUri.toString()
    private val source = SafSourceAdapter(context.applicationContext, sourceUri, sourcePath)

    private fun sourceSize(): Long {
        val stat = org.json.JSONObject(source.stat(sourcePath))
        if (stat.optBoolean("exists", false).not()) throw IOException("Source image inaccessible")
        return stat.optLong("size", 0L)
    }

    fun inspectFfpkg(): JSONObject {
        val size = sourceSize()
        val candidates = longArrayOf(65536L, 8192L, 0L, 262144L)
        var lastError = "Superbloc UFS2 introuvable"
        for (offset in candidates) {
            if (offset > size || UFS2_SUPERBLOCK_SIZE > size - offset) continue
            val bytes = try { source.readAt(sourcePath, offset, UFS2_SUPERBLOCK_SIZE) }
                catch (error: Exception) { lastError = error.message ?: lastError; continue }
            val result = NativeEngine.parseUfs2Superblock(bytes, 0L, offset)
            if (result.startsWith("OK:")) return JSONObject(result.removePrefix("OK:"))
            lastError = result.removePrefix("ERROR: ").ifBlank { lastError }
        }
        throw IOException("FFPKG non reconnu comme image UFS2 valide : $lastError")
    }

    fun inspectFfpfs(): JSONObject {
        val header = source.readAt(sourcePath, 0L, PFS_HEADER_SIZE)
        val result = NativeEngine.parsePfsSuperblock(header)
        if (!result.startsWith("OK:")) {
            throw IOException(result.removePrefix("ERROR: ").ifBlank { result })
        }
        return JSONObject(result.removePrefix("OK:"))
    }

    fun inspect(extension: String): JSONObject = when (extension.lowercase().removePrefix(".")) {
        "ffpkg" -> inspectFfpkg()
        "ffpfs" -> inspectFfpfs()
        "ffpfsc" -> throw IOException("FFPFSC est volontairement exclu de l'éditeur")
        else -> throw IOException("Format non pris en charge par ce validateur")
    }

    private companion object {
        const val UFS2_SUPERBLOCK_SIZE = 8192
        const val PFS_HEADER_SIZE = 0x50
    }
}
