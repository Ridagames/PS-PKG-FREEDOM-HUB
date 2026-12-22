package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException

/** Remplacement direct d'un fichier UFS2 identifié par son numéro d'inode. */
internal class FfpkgInPlaceEditor(context: Context, sourceUri: Uri) {
    private val app = context.applicationContext
    private val source = SafWritableSourceAdapter(app, sourceUri)

    data class ReplaceResult(val inodeNumber: Long, val length: Int, val segmentCount: Int)

    fun replaceInode(inodeNumber: Long, replacementUri: Uri): ReplaceResult {
        if (inodeNumber < 0L) throw IOException("Numéro d'inode UFS2 invalide")
        val size = source.sourceSize()
        var superblockOffset = -1L
        var superblock: ByteArray? = null
        var lastError = "Superbloc UFS2 introuvable"
        for (candidate in SUPERBLOCK_CANDIDATES) {
            if (candidate > size || SUPERBLOCK_SIZE > size - candidate) continue
            val bytes = try { source.readSourceRange(candidate, SUPERBLOCK_SIZE) }
                catch (error: Exception) { lastError = error.message ?: lastError; continue }
            val result = NativeEngine.parseUfs2Superblock(bytes, 0L, candidate)
            if (result.startsWith("OK:")) {
                superblockOffset = candidate
                superblock = bytes
                break
            }
            lastError = result.removePrefix("ERROR: ").ifBlank { lastError }
        }
        val sb = superblock ?: throw IOException("FFPKG UFS2 invalide : $lastError")
        val inodeOffsetResult = NativeEngine.ufs2InodeOffset(sb, 0L, superblockOffset, inodeNumber)
        if (!inodeOffsetResult.startsWith("OK:")) {
            throw IOException(inodeOffsetResult.removePrefix("ERROR: ").ifBlank { inodeOffsetResult })
        }
        val inodeOffset = inodeOffsetResult.removePrefix("OK:").toLongOrNull()
            ?: throw IOException("Offset d'inode UFS2 invalide")
        val inode = source.readSourceRange(inodeOffset, INODE_SIZE)
        val replacement = readReplacement(replacementUri)
        val plan = NativeEngine.planUfs2Replace(sb, inode, 0L, superblockOffset, size, replacement.size.toLong())
        if (!plan.startsWith("OK:")) throw IOException(plan.removePrefix("ERROR: ").ifBlank { plan })
        val segments = JSONObject(plan.removePrefix("OK:")).getJSONArray("segments")
        val patches = ArrayList<SourceRangePatch>(segments.length())
        for (i in 0 until segments.length()) {
            val segment = segments.getJSONObject(i)
            val offset = segment.getLong("sourceOffset")
            val length = segment.getLong("length").toInt()
            val logicalOffset = segment.getLong("logicalOffset").toInt()
            val expected = source.readSourceRange(offset, length)
            patches += SourceRangePatch(offset, expected, replacement.copyOfRange(logicalOffset, logicalOffset + length))
        }
        source.writeSourceSegments(patches)
        return ReplaceResult(inodeNumber, replacement.size, patches.size)
    }

    private fun readReplacement(uri: Uri): ByteArray {
        val input = app.contentResolver.openInputStream(uri)
            ?: throw IOException("Fichier de remplacement inaccessible")
        input.use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                if (output.size() + count > MAX_EDIT_BYTES) {
                    throw IOException("Remplacement supérieur à 4 Mio : aucune modification effectuée")
                }
                output.write(buffer, 0, count)
            }
            if (output.size() == 0) throw IOException("Le fichier de remplacement est vide")
            return output.toByteArray()
        }
    }

    private companion object {
        const val SUPERBLOCK_SIZE = 8192
        const val INODE_SIZE = 256
        const val MAX_EDIT_BYTES = 4 * 1024 * 1024
        val SUPERBLOCK_CANDIDATES = longArrayOf(65536L, 8192L, 0L, 262144L)
    }
}
