package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Façade SAF vers le planificateur PFS natif. L'allocation est dérivée des étendues
 * contiguës référencées par les inodes ; les blocs et inodes supprimés sont réutilisables
 * à la transaction suivante. Les ajouts exigent une entrée de répertoire et un inode libres.
 */
internal class PfsInPlaceEditor(
    context: Context,
    sourceUri: Uri,
    onProgress: (doneBytes: Long, totalBytes: Long, stage: String) -> Unit = { _, _, _ -> }
) {
    private val app = context.applicationContext
    private val sourceUri = sourceUri
    private val source = SafWritableSourceAdapter(app, sourceUri, onProgress)

    data class ReplaceResult(val inodeNumber: Long, val length: Long, val segmentCount: Int, val filesystemReadOnly: Boolean, val fileReadOnly: Boolean)

    private data class Geometry(
        val blockSize: Int, val inodeCount: Long, val imageBlockCount: Long,
        val inodeBlockCount: Long, val superRoot: Long, val filesystemReadOnly: Boolean, val caseInsensitive: Boolean,
        val superblockBytes:ByteArray
    )
    private data class Inode(
        val number: Long, val mode: Int, val linkCount: Int, val flags: Long, val size: Long,
        val compressedSize: Long, val blockCount: Long, val direct: LongArray, val indirect:LongArray,
        val sourceOffset:Long,val rawBytes:ByteArray
    )
    private data class PfsMappedSegment(val sourceOffset:Long,val length:Int,val logicalOffset:Long)
    private data class PfsMappedRange(val segments:List<PfsMappedSegment>,val pointerGuards:List<SourceRangePatch>)

    data class DeleteResult(val inodeNumber:Long,val directoryRecordBytes:Int,val linkCountAfter:Int,val inodeAndDataReclaimed:Boolean)

    /** Supprime via le planificateur PFS et rend l'inode ainsi que son étendue disponibles à la transaction suivante. */
    fun deleteFileByPath(internalPath:String):DeleteResult {
        SafNativeVolumeEditor.edit(app, sourceUri, "ffpfs", "delete", internalPath)
        return DeleteResult(0L, 0, 0, true)
    }

    fun replaceFileByPath(internalPath: String, replacementUri: Uri): ReplaceResult {
        val result = SafNativeVolumeEditor.edit(app, sourceUri, "ffpfs", "replace", internalPath, replacementUri)
        return ReplaceResult(
            result.optLong("inode"),
            result.optLong("replacementLength"),
            result.optInt("writes"),
            result.optBoolean("filesystemReadOnly"),
            result.optBoolean("fileReadOnly")
        )
    }

    fun addFileByPath(internalPath: String, replacementUri: Uri): ReplaceResult {
        val result = SafNativeVolumeEditor.edit(app, sourceUri, "ffpfs", "add", internalPath, replacementUri)
        return ReplaceResult(
            0L,
            result.optLong("replacementLength"),
            result.optInt("writes"),
            false,
            false
        )
    }

    fun createDirectory(internalPath: String) {
        val normalized=internalPath.replace('\\','/').trim('/')
        if(normalized.isBlank() || normalized.split('/').any { it.isBlank() || it=="." || it==".." }) {
            throw IOException("Chemin de dossier PFS invalide")
        }
        SafNativeVolumeEditor.edit(app, sourceUri, "ffpfs", "mkdir", normalized)
        // Ne jamais annoncer une création réussie sans relire le nouvel inode
        // et confirmer qu'il est réellement référencé comme dossier.
        verifyDirectoryExists(normalized)
    }

    fun verifyDirectoryExists(internalPath:String) {
        val g=loadGeometry()
        var current=readInode(g,g.superRoot)
        for(part in internalPath.replace('\\','/').trim('/').split('/')) {
            if(part.isBlank() || part=="." || part=="..") throw IOException("Chemin de dossier PFS invalide")
            if(!current.isDirectory()) throw IOException("Un composant du chemin PFS n'est pas un dossier : $part")
            current=readInode(g,findChild(g,current,part))
        }
        if(!current.isDirectory()) throw IOException("L'entrée PFS existe, mais ce n'est pas un dossier : $internalPath")
    }

    /** Retourne tous les dossiers PFS, y compris ceux qui sont vides. */
    fun listDirectories():List<String> {
        val g=loadGeometry()
        val result=ArrayList<String>()
        val visited=HashSet<Long>()
        fun walk(directory:Inode,prefix:String,depth:Int) {
            if(depth>1024) throw IOException("Arborescence PFS trop profonde")
            if(!directory.isDirectory()) throw IOException("Une entrée de l'arborescence PFS n'est pas un dossier")
            if(!visited.add(directory.number)) throw IOException("Référence de dossier PFS cyclique ou partagée")
            val bytes=readInodeData(g,directory)
            val parsed=NativeEngine.parsePfsDirectory(bytes,g.inodeCount)
            if(!parsed.startsWith("OK:")) throw IOException(parsed.removePrefix("ERROR: ").ifBlank { parsed })
            val entries=org.json.JSONObject(parsed.removePrefix("OK:")).getJSONArray("entries")
            for(index in 0 until entries.length()) {
                val entry=entries.getJSONObject(index)
                val name=entry.optString("name")
                val inodeNumber=entry.optLong("inode",0L)
                if(name.isBlank() || name=="." || name==".." || inodeNumber<=0L) continue
                val child=readInode(g,inodeNumber)
                if(child.isDirectory()) {
                    val path=if(prefix.isEmpty()) name else "$prefix/$name"
                    result.add(path)
                    walk(child,path,depth+1)
                }
            }
        }
        walk(readInode(g,g.superRoot),"",0)
        return result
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
        val imageBlockCount = json.getLong("imageBlockCount")
        val inodeCount = json.getLong("inodeCount")
        val superRoot = json.getLong("superrootInode")
        val filesystemReadOnly = json.optBoolean("filesystemReadOnly")
        val caseInsensitive = json.optBoolean("caseInsensitive")
        if (blockSize < 4096 || blockSize > 32 * 1024 * 1024 || inodeBlocks <= 0 ||
            imageBlockCount <= 0L || inodeCount <= 0 || superRoot !in 0 until inodeCount) {
            throw IOException("Géométrie PFS incohérente")
        }
        val inodeStartBlock = Math.addExact(1L, inodeBlocks)
        val inodeEnd = Math.multiplyExact(inodeStartBlock, blockSize.toLong())
        val imageEnd = Math.multiplyExact(imageBlockCount, blockSize.toLong())
        if (imageBlockCount <= inodeStartBlock || inodeEnd >= imageEnd || imageEnd > source.sourceSize()) {
            throw IOException("Géométrie PFS : table d'inodes ou taille totale de l'image incohérente")
        }
        return Geometry(blockSize, inodeCount, imageBlockCount, inodeBlocks, superRoot, filesystemReadOnly, caseInsensitive,header.copyOf())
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
        val indirect=LongArray(INDIRECT_COUNT) { i -> b.getInt(0x94+i*4).toLong() and 0xffffffffL }
        val mode = b.getShort(0).toInt() and 0xffff
        val linkCount = b.getShort(2).toInt() and 0xffff
        if (mode == 0 || linkCount == 0) throw IOException("L'inode PFS sélectionné est libre ou invalide")
        return Inode(number, mode, linkCount, b.getInt(4).toLong() and 0xffffffffL,
            b.getLong(8), b.getLong(16), b.getInt(0x60).toLong() and 0xffffffffL, direct,indirect,offset,bytes.copyOf())
    }

    /**
     * PFS D32 inodes store one absolute starting block (db[0]) and a contiguous
     * extent length. db[1..12] are fill sentinels (-1, or 0 for the super-root);
     * indirect slots are unused by this image layout. This mirrors Dump Forge's
     * PFS reader/writer rather than interpreting the fill values as block pointers.
     */
    private fun mapInodeRange(g:Geometry,inode:Inode,logicalOffset:Long,rangeLength:Long):PfsMappedRange {
        if(inode.size<=0L || logicalOffset<0L || rangeLength<=0L ||
            logicalOffset>inode.size || rangeLength>inode.size-logicalOffset) {
            throw IOException("Plage logique PFS invalide")
        }
        val blockSize=g.blockSize.toLong()
        val requiredBlocks=Math.addExact(inode.size,blockSize-1L)/blockSize
        if(requiredBlocks<=0L || requiredBlocks!=inode.blockCount) {
            throw IOException("Compteur de blocs PFS incompatible avec la taille de l'inode")
        }
        val firstBlock=inode.direct.firstOrNull() ?: throw IOException("Premier bloc PFS absent")
        val expectedFill=if(inode.number==g.superRoot) 0L else 0xFFFF_FFFFL
        if(inode.direct.drop(1).any { it!=expectedFill }) {
            throw IOException("Valeurs de remplissage db[1..12] PFS incohérentes")
        }
        if(inode.indirect.any { it!=0L && it!=0xFFFF_FFFFL }) {
            throw IOException("Pointeurs indirects PFS non pris en charge par le format D32")
        }
        val dataStart=Math.addExact(1L,g.inodeBlockCount)
        val dataEnd=Math.addExact(firstBlock,requiredBlocks)
        if(firstBlock<dataStart || dataEnd>g.imageBlockCount) {
            throw IOException("Étendue de données PFS hors des blocs de l'image")
        }
        val end=Math.addExact(logicalOffset,rangeLength)
        val result=ArrayList<PfsMappedSegment>()
        var logical=logicalOffset
        while(logical<end) {
            val blockIndex=logical/blockSize
            val within=logical%blockSize
            val chunk=minOf(blockSize-within,end-logical)
            val physicalBlock=Math.addExact(firstBlock,blockIndex)
            val physical=Math.addExact(Math.multiplyExact(physicalBlock,blockSize),within)
            if(physical<0L || physical>source.sourceSize() ||
                chunk>source.sourceSize()-physical || chunk>Int.MAX_VALUE) {
                throw IOException("Bloc de données PFS hors de l'image")
            }
            result+=PfsMappedSegment(physical,chunk.toInt(),logical)
            logical+=chunk
        }
        return PfsMappedRange(result,emptyList())
    }

    private fun readInodeData(g: Geometry, inode: Inode): ByteArray {
        if (inode.size <= 0 || inode.size > MAX_DIRECTORY_BYTES) throw IOException("Données de répertoire PFS vides ou trop volumineuses")
        if ((inode.flags and COMPRESSED_FLAG) != 0L || (inode.compressedSize != 0L && inode.compressedSize != inode.size)) throw IOException("Répertoire PFS compressé ou de taille stockée différente non pris en charge")
        val mapped=mapInodeRange(g,inode,0L,inode.size)
        val out=ByteArray(inode.size.toInt())
        var covered=0L
        for(segment in mapped.segments) {
            if(segment.logicalOffset!=covered || segment.length<=0 || segment.length.toLong()>out.size.toLong()-covered) {
                throw IOException("Cartographie de répertoire PFS incohérente")
            }
            val bytes=source.readSourceRange(segment.sourceOffset,segment.length)
            if(bytes.size!=segment.length) throw IOException("Lecture incomplète d'un bloc de répertoire PFS")
            bytes.copyInto(out,covered.toInt())
            covered+=segment.length.toLong()
        }
        if(covered!=out.size.toLong()) throw IOException("Cartographie de répertoire PFS incomplète")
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
            if(entry.optLong("inode",0L)==0L) continue
            if (if (g.caseInsensitive) entry.optString("name").equals(name, ignoreCase = true) else entry.optString("name") == name) {
                if(match!=null) throw IOException("Chemin PFS ambigu : plusieurs entrées correspondent à '$name'")
                match=entry.getLong("inode")
            }
        }
        return match ?: throw IOException("Entrée PFS introuvable : $name")
    }

    private fun replaceInode(g: Geometry, inode: Inode, replacementUri: Uri): ReplaceResult {
        if (inode.size > MAX_EDIT_BYTES || inode.size <= 0) throw IOException("Fichier PFS hors limite de 4 Mio")
        if ((inode.flags and COMPRESSED_FLAG) != 0L || inode.compressedSize != inode.size) throw IOException("Fichier PFS compressé ou de taille stockée différente : remplacement refusé")
        val replacement = readReplacement(replacementUri)
        if (replacement.size.toLong() != inode.size) throw IOException("Le remplacement PFS doit avoir exactement la même taille")
        val mapped=mapInodeRange(g,inode,0L,inode.size)
        val patches=ArrayList<SourceRangePatch>(mapped.segments.size+mapped.pointerGuards.size+2)
        var logical=0L
        for(segment in mapped.segments) {
            if(segment.logicalOffset!=logical || segment.length<=0 ||
                segment.length.toLong()>replacement.size.toLong()-logical) {
                throw IOException("Cartographie de remplacement PFS incohérente")
            }
            val expected=source.readSourceRange(segment.sourceOffset,segment.length)
            if(expected.size!=segment.length) throw IOException("Lecture PFS incomplète avant écriture")
            patches+=SourceRangePatch(segment.sourceOffset,expected,
                replacement.copyOfRange(logical.toInt(),logical.toInt()+segment.length))
            logical+=segment.length.toLong()
        }
        if(logical!=replacement.size.toLong()) throw IOException("Cartographie PFS incomplète")
        patches+=mapped.pointerGuards
        val dataSegmentCount=mapped.segments.size
        patches+=SourceRangePatch(0L,g.superblockBytes,g.superblockBytes.copyOf())
        patches+=SourceRangePatch(inode.sourceOffset,inode.rawBytes,inode.rawBytes.copyOf())
        source.writeSourceSegments(patches)
        return ReplaceResult(inode.number,replacement.size.toLong(),dataSegmentCount,g.filesystemReadOnly,(inode.flags and READ_ONLY_FLAG)!=0L)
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
        const val INDIRECT_COUNT = 5
        const val COMPRESSED_FLAG = 1L
        const val READ_ONLY_FLAG = 1L shl 4
        const val MAX_DIRECTORY_BYTES = 4 * 1024 * 1024
        const val MAX_EDIT_BYTES = 4 * 1024 * 1024
        const val MAX_DELETE_FILE_BYTES = 32L * 1024L * 1024L
    }
}
