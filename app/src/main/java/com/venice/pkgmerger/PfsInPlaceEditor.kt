package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Édition PFS directe limitée aux images simples : inode 32 bits non signé,
 * non chiffré. Remplacement et lecture sur blocs directs et single-indirect validés ;
 * retrait de fichiers réguliers par compactage du répertoire, sans récupération de blocs.
 * Les niveaux indirects multiples, images signées/chiffrées et compression sont refusés.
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
        val compressedSize: Long, val blockCount: Long, val direct: LongArray, val indirect:LongArray,
        val sourceOffset:Long,val rawBytes:ByteArray
    )
    private data class PfsMappedSegment(val sourceOffset:Long,val length:Int,val logicalOffset:Long)
    private data class PfsMappedRange(val segments:List<PfsMappedSegment>,val pointerGuards:List<SourceRangePatch>)

    data class DeleteResult(val inodeNumber:Long,val directoryRecordBytes:Int,val linkCountAfter:Int,val inodeAndDataReclaimed:Boolean)

    /**
     * Retire un fichier ordinaire en compactant son record de répertoire.
     * L'inode et ses blocs de données ne sont pas libérés : aucune bitmap PFS
     * d'allocation n'est encore modifiée par cet éditeur.
     */
    fun deleteFileByPath(internalPath:String):DeleteResult {
        val normalized=internalPath.replace('\\','/')
        if(normalized.isBlank() || normalized.startsWith('/') || normalized.endsWith('/') || normalized.contains(':')) {
            throw IOException("Chemin PFS invalide")
        }
        val parts=normalized.split('/')
        if(parts.isEmpty() || parts.any { it.isBlank() || it=="." || it==".." }) {
            throw IOException("Chemin PFS invalide")
        }
        val protected=normalized.lowercase(java.util.Locale.ROOT)
        // eboot.bin est un fichier ordinaire : seule l'identification du dump reste protégée.
        if(protected in setOf("sce_sys/param.sfo","sce_sys/param.json")) {
            throw IOException("Suppression refusée pour une métadonnée d'identification")
        }
        val geometry=loadGeometry()
        if(geometry.filesystemReadOnly) throw IOException("Le système de fichiers PFS est marqué en lecture seule")
        val superRoot=readInode(geometry,geometry.superRoot)
        if(!superRoot.isDirectory()) throw IOException("Le superroot PFS n'est pas un dossier")
        var parentNumber=findChild(geometry,superRoot,"uroot")
        for(part in parts.dropLast(1)) {
            val current=readInode(geometry,parentNumber)
            if(!current.isDirectory()) throw IOException("Un composant du chemin PFS n'est pas un dossier")
            parentNumber=findChild(geometry,current,part)
        }
        val parent=readInode(geometry,parentNumber)
        if(!parent.isDirectory()) throw IOException("Le parent PFS sélectionné n'est pas un dossier")
        if((parent.flags and READ_ONLY_FLAG)!=0L) throw IOException("Le répertoire parent PFS est marqué en lecture seule")
        val directoryBytes=readInodeData(geometry,parent)
        val parsed=NativeEngine.parsePfsDirectory(directoryBytes,geometry.inodeCount)
        if(!parsed.startsWith("OK:")) throw IOException(parsed.removePrefix("ERROR: ").ifBlank { parsed })
        val entries=JSONObject(parsed.removePrefix("OK:")).getJSONArray("entries")
        var logicalOffset=0
        var selected:JSONObject?=null
        var selectedOffset=-1
        for(index in 0 until entries.length()) {
            val entry=entries.getJSONObject(index)
            val recordSize=entry.getInt("recordSize")
            val name=entry.optString("name")
            val active=entry.getLong("inode")!=0L
            val matches=active && if(geometry.caseInsensitive) name.equals(parts.last(),ignoreCase=true) else name==parts.last()
            if(matches) {
                if(selected!=null) throw IOException("Chemin PFS ambigu : plusieurs entrées portent ce nom")
                selected=entry
                selectedOffset=logicalOffset
            }
            logicalOffset=try { Math.addExact(logicalOffset,recordSize) }
                catch(_:ArithmeticException) { throw IOException("Offset de répertoire PFS débordant") }
        }
        val entry=selected ?: throw IOException("Entrée PFS introuvable : "+parts.last())
        val targetNumber=entry.getLong("inode")
        val target=readInode(geometry,targetNumber)
        if(!target.isFile() || target.isDirectory()) throw IOException("Suppression PFS limitée aux fichiers réguliers")
        if((target.flags and READ_ONLY_FLAG)!=0L) throw IOException("Le fichier PFS est marqué en lecture seule")
        val linkCount=target.linkCount
        if(linkCount<=0) throw IOException("Nombre de liens PFS invalide")
        val recordSize=entry.getInt("recordSize")
        if(selectedOffset<0 || recordSize<16 || selectedOffset>directoryBytes.size-recordSize) {
            throw IOException("Record de répertoire PFS hors limites")
        }
        val record=directoryBytes.copyOfRange(selectedOffset,selectedOffset+recordSize)
        val recordView=ByteBuffer.wrap(record).order(ByteOrder.LITTLE_ENDIAN)
        val recordInode=recordView.getInt(0).toLong() and 0xffffffffL
        val recordType=recordView.getInt(4)
        val recordNameLength=recordView.getInt(8)
        val recordStoredSize=recordView.getInt(12)
        val recordName=String(record.copyOfRange(16,16+recordNameLength),Charsets.UTF_8)
        if(recordInode!=targetNumber || recordType!=entry.getInt("type") ||
            recordStoredSize!=recordSize || recordName!=entry.getString("name")) {
            throw IOException("Le record PFS a changé depuis son inspection")
        }

        // Compacte les enregistrements suivants, puis neutralise le padding final.
        val compacted=directoryBytes.copyOf()
        val moveStart=selectedOffset+recordSize
        val moveLength=directoryBytes.size-moveStart
        if(moveLength>0) System.arraycopy(directoryBytes,moveStart,compacted,selectedOffset,moveLength)
        java.util.Arrays.fill(compacted,directoryBytes.size-recordSize,directoryBytes.size,0.toByte())

        val parentMap=mapInodeRange(geometry,parent,0L,directoryBytes.size.toLong())
        val patches=ArrayList<SourceRangePatch>()
        val parentPhysicalRanges=ArrayList<Pair<Long,Long>>()
        val parentPointerRanges=parentMap.pointerGuards.map { it.offset to (it.offset+it.expected.size) }
        var covered=0L
        for(segment in parentMap.segments) {
            if(segment.logicalOffset!=covered || segment.length<=0 ||
                segment.length.toLong()>directoryBytes.size.toLong()-covered) {
                throw IOException("Cartographie de répertoire PFS incomplète")
            }
            val expected=source.readSourceRange(segment.sourceOffset,segment.length)
            if(!expected.contentEquals(directoryBytes.copyOfRange(covered.toInt(),covered.toInt()+segment.length))) {
                throw IOException("Le répertoire PFS a changé depuis son inspection")
            }
            patches+=SourceRangePatch(segment.sourceOffset,expected,
                compacted.copyOfRange(covered.toInt(),covered.toInt()+segment.length))
            parentPhysicalRanges+=segment.sourceOffset to (segment.sourceOffset+segment.length)
            covered+=segment.length.toLong()
        }
        if(covered!=directoryBytes.size.toLong()) throw IOException("Cartographie de répertoire PFS incomplète")
        if(target.size<0L || target.size>MAX_DELETE_FILE_BYTES) throw IOException("Fichier PFS trop volumineux pour vérifier ses références avant suppression")
        val targetMap=if(target.size==0L) PfsMappedRange(emptyList(),emptyList())
            else mapInodeRange(geometry,target,0L,target.size)
        for(segment in targetMap.segments) {
            val end=segment.sourceOffset+segment.length
            if(parentPhysicalRanges.any { segment.sourceOffset<it.second && end>it.first } ||
                parentPointerRanges.any { segment.sourceOffset<it.second && end>it.first }) {
                throw IOException("Les blocs du fichier PFS chevauchent les données ou pointeurs du répertoire parent")
            }
        }
        for(guard in targetMap.pointerGuards) {
            val end=guard.offset+guard.expected.size
            if(parentPhysicalRanges.any { guard.offset<it.second && end>it.first } ||
                parentPointerRanges.any { guard.offset<it.second && end>it.first }) {
                throw IOException("Le bloc indirect du fichier PFS chevauche les données ou pointeurs du répertoire parent")
            }
        }
        patches+=parentMap.pointerGuards
        patches+=targetMap.pointerGuards

        val targetLinkOffset=Math.addExact(target.sourceOffset,2L)
        val expectedLink=target.rawBytes.copyOfRange(2,4)
        val replacementLink=ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort((linkCount-1).toShort()).array()
        patches+=SourceRangePatch(targetLinkOffset,expectedLink,replacementLink)
        // Keep the superblock, parent inode and the rest of the target inode stable.
        patches+=SourceRangePatch(0L,geometry.superblockBytes,geometry.superblockBytes.copyOf())
        patches+=SourceRangePatch(parent.sourceOffset,parent.rawBytes,parent.rawBytes.copyOf())
        patches+=SourceRangePatch(target.sourceOffset,target.rawBytes.copyOfRange(0,2),target.rawBytes.copyOfRange(0,2))
        patches+=SourceRangePatch(target.sourceOffset+4L,target.rawBytes.copyOfRange(4,INODE_SIZE),target.rawBytes.copyOfRange(4,INODE_SIZE))
        source.writeSourceSegments(patches)
        return DeleteResult(targetNumber,recordSize,linkCount-1,false)
    }

    fun replaceFileByPath(internalPath: String, replacementUri: Uri): ReplaceResult {
        val normalized = internalPath.replace('\\', '/')
        if (normalized.isBlank() || normalized.startsWith('/') || normalized.endsWith('/') || normalized.contains(':')) {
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
        val indirect=LongArray(INDIRECT_COUNT) { i -> b.getInt(0x94+i*4).toLong() and 0xffffffffL }
        val mode = b.getShort(0).toInt() and 0xffff
        val linkCount = b.getShort(2).toInt() and 0xffff
        if (mode == 0 || linkCount == 0) throw IOException("L'inode PFS sélectionné est libre ou invalide")
        return Inode(number, mode, linkCount, b.getInt(4).toLong() and 0xffffffffL,
            b.getLong(8), b.getLong(16), b.getInt(0x60).toLong() and 0xffffffffL, direct,indirect,offset,bytes.copyOf())
    }

    /**
     * PFS stores twelve direct data-block indexes followed by five indirect roots.
     * This bounded editor resolves the first (single-indirect) level; deeper levels
     * are refused rather than guessed. The pointer block is returned as a transaction guard.
     */
    private fun mapInodeRange(g:Geometry,inode:Inode,logicalOffset:Long,rangeLength:Long):PfsMappedRange {
        if(inode.size<=0L || logicalOffset<0L || rangeLength<=0L ||
            logicalOffset>inode.size || rangeLength>inode.size-logicalOffset) {
            throw IOException("Plage logique PFS invalide")
        }
        val blockSize=g.blockSize.toLong()
        val requiredBlocks=Math.addExact(inode.size,blockSize-1L)/blockSize
        if(requiredBlocks<=0L || requiredBlocks>inode.blockCount ||
            requiredBlocks>DIRECT_COUNT.toLong()+blockSize/4L) {
            throw IOException("Nombre de blocs PFS incomplet ou au-delà du niveau indirect pris en charge")
        }
        val usesIndirect=requiredBlocks>DIRECT_COUNT
        val allowedBlockCount=requiredBlocks+(if(usesIndirect) 1L else 0L)
        if(inode.blockCount<requiredBlocks || inode.blockCount>allowedBlockCount) {
            throw IOException("Compteur de blocs PFS incompatible avec la cartographie simple prise en charge")
        }
        if(usesIndirect && inode.indirect[0] in setOf(0L,0xFFFF_FFFFL)) {
            throw IOException("Pointeur single-indirect PFS absent")
        }
        if(!usesIndirect && inode.indirect.any { it!=0L && it!=0xFFFF_FFFFL }) {
            throw IOException("Pointeurs indirects PFS inattendus pour un fichier court")
        }
        if(usesIndirect && inode.indirect.drop(1).any { it!=0L && it!=0xFFFF_FFFFL }) {
            throw IOException("Niveaux indirects PFS multiples non pris en charge par cet éditeur")
        }
        var pointerBytes:ByteArray?=null
        var pointerBlock=-1L
        val pointerGuards=ArrayList<SourceRangePatch>()
        if(usesIndirect) {
            pointerBlock=inode.indirect[0]
            if(g.blockSize>MAX_DIRECTORY_BYTES) throw IOException("Bloc indirect PFS supérieur à la limite de sécurité")
            if(pointerBlock>=g.dataBlockCount) throw IOException("Bloc single-indirect PFS hors limites")
            val physicalBlock=Math.addExact(Math.addExact(1L,g.inodeBlockCount),pointerBlock)
            val physical=Math.multiplyExact(physicalBlock,blockSize)
            if(physical<0L || physical>source.sourceSize() || blockSize>source.sourceSize()-physical) {
                throw IOException("Bloc single-indirect PFS hors de l'image")
            }
            pointerBytes=source.readSourceRange(physical,g.blockSize)
            if(pointerBytes.size!=g.blockSize) throw IOException("Lecture incomplète du bloc single-indirect PFS")
            pointerGuards+=SourceRangePatch(physical,pointerBytes,pointerBytes.copyOf())
        }
        val seen=HashSet<Long>()
        if(usesIndirect) seen+=pointerBlock
        val result=ArrayList<PfsMappedSegment>()
        var logical=logicalOffset
        val end=logicalOffset+rangeLength
        while(logical<end) {
            val blockIndex=logical/blockSize
            val dataBlock=if(blockIndex<DIRECT_COUNT) inode.direct[blockIndex.toInt()] else {
                val index=blockIndex-DIRECT_COUNT
                val bytes=pointerBytes ?: throw IOException("Bloc indirect PFS absent")
                if(index<0L || index>=blockSize/4L) throw IOException("Index single-indirect PFS hors limites")
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(Math.multiplyExact(index,4L).toInt()).toLong() and 0xFFFF_FFFFL
            }
            if(dataBlock==0xFFFF_FFFFL || dataBlock>=g.dataBlockCount || !seen.add(dataBlock)) {
                throw IOException("Pointeur de données PFS invalide, libre ou dupliqué")
            }
            val within=logical%blockSize
            val chunk=minOf(blockSize-within,end-logical)
            val physicalBlock=Math.addExact(Math.addExact(1L,g.inodeBlockCount),dataBlock)
            val physical=Math.addExact(Math.multiplyExact(physicalBlock,blockSize),within)
            if(physical<0L || physical>source.sourceSize() || chunk>source.sourceSize()-physical || chunk>Int.MAX_VALUE) {
                throw IOException("Bloc de données PFS hors de l'image")
            }
            result+=PfsMappedSegment(physical,chunk.toInt(),logical)
            logical+=chunk
        }
        return PfsMappedRange(result,pointerGuards)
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
        if (g.filesystemReadOnly) throw IOException("Le système de fichiers PFS est marqué en lecture seule")
        if ((inode.flags and READ_ONLY_FLAG) != 0L) throw IOException("Le fichier PFS est marqué en lecture seule")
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
        const val INDIRECT_COUNT = 5
        const val COMPRESSED_FLAG = 1L
        const val READ_ONLY_FLAG = 1L shl 4
        const val MAX_DIRECTORY_BYTES = 4 * 1024 * 1024
        const val MAX_EDIT_BYTES = 4 * 1024 * 1024
        const val MAX_DELETE_FILE_BYTES = 32L * 1024L * 1024L
    }
}
