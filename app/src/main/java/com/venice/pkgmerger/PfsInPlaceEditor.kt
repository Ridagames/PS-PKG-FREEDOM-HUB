package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Édition PFS directe strictement limitée aux images PFS simples :
 * inode 32 bits non signé, non chiffré, non compressé, blocs directs.
 * Les images signées/chiffrées et les fichiers à blocs indirects sont refusés.
 */
internal class PfsInPlaceEditor(context: Context, sourceUri: Uri) {
    private val app = context.applicationContext
    private val sourceUri = sourceUri
    private val source = SafWritableSourceAdapter(app, sourceUri)

    data class ReplaceResult(val inodeNumber: Long, val length: Int, val segmentCount: Int, val filesystemReadOnly: Boolean, val fileReadOnly: Boolean)

    private data class Geometry(
        val blockSize: Int, val inodeCount: Long, val dataBlockCount: Long,
        val inodeBlockCount: Long, val superRoot: Long, val filesystemReadOnly: Boolean, val caseInsensitive: Boolean,
        val superblockBytes:ByteArray
    )
    private data class Inode(
        val number: Long, val mode: Int, val linkCount: Int, val flags: Long, val size: Long,
        val compressedSize: Long, val blockCount: Long, val direct: LongArray,
        val sourceOffset:Long,val rawBytes:ByteArray
    )

    fun replaceFileByPath(internalPath: String, replacementUri: Uri): ReplaceResult {
        val normalized = internalPath.replace('\\', '/')
        if (normalized.isBlank() || normalized.startsWith('/') || normalized.contains(':')) {
            throw IOException("Chemin PFS invalide")
        }
        val parts = normalized.split('/')
        if (parts.isEmpty() || parts.any { it.isBlank() || it == "." || it == ".." }) {
            throw IOException("Chemin PFS invalide")
        }
        val geometry = loadGeometry()
        val superRoot = readInode(geometry, geometry.superRoot)
        if (!superRoot.isDirectory()) throw IOException("Le superroot PFS n'est pas un dossier")
        val rootNumber = findChild(geometry, superRoot, "uroot")
        var current = readInode(geometry, rootNumber)
        for ((index, part) in parts.withIndex()) {
            if (!current.isDirectory()) throw IOException("Un composant du chemin PFS n'est pas un dossier")
            val childNumber = findChild(geometry, current, part)
            if (index == parts.lastIndex) {
                val target = readInode(geometry, childNumber)
                if (!target.isFile()) throw IOException("Le chemin PFS sélectionné n'est pas un fichier")
                return replaceInode(geometry, target, replacementUri)
            }
            current = readInode(geometry, childNumber)
        }
        throw IOException("Chemin PFS non résolu")
    }

    private fun loadGeometry(): Geometry {
        val header = source.readSourceRange(0L, 0x50)
        val parsed = NativeEngine.parsePfsSuperblock(header)
        if (!parsed.startsWith("OK:")) throw IOException(parsed.removePrefix("ERROR: ").ifBlank { parsed })
        val json = JSONObject(parsed.removePrefix("OK:"))
        if (json.optBoolean("signed") || json.optBoolean("encrypted") || json.optBoolean("inode64")) {
            throw IOException("PFS signé, chiffré ou inode64 : écriture directe refusée")
        }
        val blockSize = json.getInt("blockSize")
        val inodeBlocks = json.getLong("inodeBlockCount")
        val dataBlocks = json.getLong("dataBlockCount")
        val inodeCount = json.getLong("inodeCount")
        val superRoot = json.getLong("superrootInode")
        val filesystemReadOnly = json.optBoolean("filesystemReadOnly")
        val caseInsensitive = json.optBoolean("caseInsensitive")
        if (blockSize < 4096 || blockSize > 32 * 1024 * 1024 || inodeBlocks <= 0 ||
            dataBlocks <= 0 || inodeCount <= 0 || superRoot !in 0 until inodeCount) {
            throw IOException("Géométrie PFS incohérente")
        }
        val inodeStartBlock = Math.addExact(1L, inodeBlocks)
        val inodeEnd = Math.multiplyExact(inodeStartBlock, blockSize.toLong())
        val dataEnd = Math.addExact(inodeEnd, Math.multiplyExact(dataBlocks, blockSize.toLong()))
        if (dataEnd > source.sourceSize()) throw IOException("Les blocs PFS dépassent la taille de l'image")
        return Geometry(blockSize, inodeCount, dataBlocks, inodeBlocks, superRoot, filesystemReadOnly, caseInsensitive,header.copyOf())
    }

    private fun readInode(g: Geometry, number: Long): Inode {
        if (number !in 0 until g.inodeCount) throw IOException("Numéro d'inode PFS hors limites")
        val perBlock = g.blockSize / INODE_SIZE
        if (perBlock <= 0) throw IOException("Taille d'inode PFS invalide")
        val blockIndex = number / perBlock
        val slot = number % perBlock
        if (blockIndex >= g.inodeBlockCount) throw IOException("Inode PFS hors de la table")
        val offset = Math.addExact(g.blockSize.toLong(),
            Math.addExact(Math.multiplyExact(blockIndex, g.blockSize.toLong()), Math.multiplyExact(slot, INODE_SIZE.toLong())))
        val bytes = source.readSourceRange(offset, INODE_SIZE)
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val direct = LongArray(DIRECT_COUNT) { i -> b.getInt(0x64 + i * 4).toLong() and 0xffffffffL }
        val mode = b.getShort(0).toInt() and 0xffff
        val linkCount = b.getShort(2).toInt() and 0xffff
        if (mode == 0 || linkCount == 0) throw IOException("L'inode PFS sélectionné est libre ou invalide")
        return Inode(number, mode, linkCount, b.getInt(4).toLong() and 0xffffffffL,
            b.getLong(8), b.getLong(16), b.getInt(0x60).toLong() and 0xffffffffL, direct,offset,bytes.copyOf())
    }

    private fun readInodeData(g: Geometry, inode: Inode): ByteArray {
        if (inode.size <= 0 || inode.size > MAX_DIRECTORY_BYTES) throw IOException("Données de répertoire PFS vides ou trop volumineuses")
        if ((inode.flags and COMPRESSED_FLAG) != 0L || (inode.compressedSize != 0L && inode.compressedSize != inode.size)) throw IOException("Répertoire PFS compressé ou de taille stockée différente non pris en charge")
        val count = (inode.size + g.blockSize - 1) / g.blockSize
        if (count > DIRECT_COUNT || inode.blockCount < count) throw IOException("Répertoire PFS utilisant des blocs indirects ou incomplets")
        val out = ByteArray(inode.size.toInt())
        var logical = 0
        val seenBlocks = HashSet<Long>()
        for (i in 0 until count.toInt()) {
            val block = inode.direct[i]
            if (!seenBlocks.add(block)) throw IOException("Le répertoire PFS référence deux fois le même bloc")
            if (block >= g.dataBlockCount) throw IOException("Pointeur de bloc PFS hors limites")
            val physicalBlock = Math.addExact(Math.addExact(1L, g.inodeBlockCount), block)
            val physical = Math.multiplyExact(physicalBlock, g.blockSize.toLong())
            val length = minOf(g.blockSize, out.size - logical)
            val bytes = source.readSourceRange(physical, length)
            if (bytes.size != length) throw IOException("Lecture incomplète d'un bloc de répertoire PFS")
            bytes.copyInto(out, logical)
            logical += length
        }
        return out
    }

    private fun findChild(g: Geometry, directory: Inode, name: String): Long {
        val bytes = readInodeData(g, directory)
        val parsed = NativeEngine.parsePfsDirectory(bytes, g.inodeCount)
        if (!parsed.startsWith("OK:")) throw IOException(parsed.removePrefix("ERROR: ").ifBlank { parsed })
        val entries = JSONObject(parsed.removePrefix("OK:")).getJSONArray("entries")
        var match:Long?=null
        for (i in 0 until entries.length()) {
            val entry = entries.getJSONObject(i)
            if (if (g.caseInsensitive) entry.optString("name").equals(name, ignoreCase = true) else entry.optString("name") == name) {
                if(match!=null) throw IOException("Chemin PFS ambigu : plusieurs entrées correspondent à '$name'")
                match=entry.getLong("inode")
            }
        }
        return match ?: throw IOException("Entrée PFS introuvable : $name")
    }

    private fun replaceInode(g: Geometry, inode: Inode, replacementUri: Uri): ReplaceResult {
        if (g.filesystemReadOnly) throw IOException("Le système de fichiers PFS est marqué en lecture seule")
        if ((inode.flags and READ_ONLY_FLAG) != 0L) throw IOException("Le fichier PFS est marqué en lecture seule")
        if (inode.size > MAX_EDIT_BYTES || inode.size <= 0) throw IOException("Fichier PFS hors limite de 4 Mio")
        if ((inode.flags and COMPRESSED_FLAG) != 0L || inode.compressedSize != inode.size) throw IOException("Fichier PFS compressé ou de taille stockée différente : remplacement refusé")
        val count = (inode.size + g.blockSize - 1) / g.blockSize
        if (count > DIRECT_COUNT || inode.blockCount != count) throw IOException("Fichier PFS préalloué ou utilisant des blocs indirects")
        val replacement = readReplacement(replacementUri)
        if (replacement.size.toLong() != inode.size) throw IOException("Le remplacement PFS doit avoir exactement la même taille")
        val patches = ArrayList<SourceRangePatch>()
        val seenBlocks = HashSet<Long>()
        var logical = 0
        for (i in 0 until count.toInt()) {
            val block = inode.direct[i]
            if (block >= g.dataBlockCount) throw IOException("Pointeur de bloc PFS hors limites")
            if (!seenBlocks.add(block)) throw IOException("Le fichier PFS référence deux fois le même bloc ; écriture refusée")
            val physicalBlock = Math.addExact(Math.addExact(1L, g.inodeBlockCount), block)
            val physical = Math.multiplyExact(physicalBlock, g.blockSize.toLong())
            val length = minOf(g.blockSize, replacement.size - logical)
            val expected = source.readSourceRange(physical, length)
            if (expected.size != length) throw IOException("Lecture PFS incomplète avant écriture")
            patches += SourceRangePatch(physical, expected, replacement.copyOfRange(logical, logical + length))
            logical += length
        }
        if (logical != replacement.size) throw IOException("Cartographie directe PFS incomplète")
        val dataSegmentCount=patches.size
        // Guard the parsed superblock and inode record in the same write transaction.
        // This prevents stale geometry or block pointers from being used after inspection.
        patches+=SourceRangePatch(0L,g.superblockBytes,g.superblockBytes.copyOf())
        patches+=SourceRangePatch(inode.sourceOffset,inode.rawBytes,inode.rawBytes.copyOf())
        source.writeSourceSegments(patches)
        return ReplaceResult(inode.number, replacement.size, dataSegmentCount, g.filesystemReadOnly, (inode.flags and READ_ONLY_FLAG) != 0L)
    }

    private fun readReplacement(uri: Uri): ByteArray {
        if (uri == sourceUri) throw IOException("L'image sélectionnée ne peut pas servir de fichier de remplacement")
        val input = app.contentResolver.openInputStream(uri) ?: throw IOException("Fichier de remplacement inaccessible")
        input.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(32768)
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                if (out.size() + n > MAX_EDIT_BYTES) throw IOException("Remplacement supérieur à 4 Mio")
                out.write(buffer, 0, n)
            }
            if (out.size() == 0) throw IOException("Fichier de remplacement vide")
            return out.toByteArray()
        }
    }

    private fun Inode.isDirectory() = mode and 0x4000 != 0
    private fun Inode.isFile() = mode and 0x8000 != 0

    private companion object {
        const val INODE_SIZE = 0xA8
        const val DIRECT_COUNT = 12
        const val COMPRESSED_FLAG = 1L
        const val READ_ONLY_FLAG = 1L shl 4
        const val MAX_DIRECTORY_BYTES = 4 * 1024 * 1024
        const val MAX_EDIT_BYTES = 4 * 1024 * 1024
    }
}
