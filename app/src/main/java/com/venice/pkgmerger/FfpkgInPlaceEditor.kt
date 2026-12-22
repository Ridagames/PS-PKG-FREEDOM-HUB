package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale

/** Remplacement direct d'un fichier UFS2 identifié par son numéro d'inode. */
internal class FfpkgInPlaceEditor(context: Context, sourceUri: Uri) {
    private val app = context.applicationContext
    private val sourceUri = sourceUri
    private val source = SafWritableSourceAdapter(app, sourceUri)

    data class ReplaceResult(val inodeNumber: Long, val length: Int, val segmentCount: Int)

    fun replaceFileByPath(internalPath: String, replacementUri: Uri): ReplaceResult {
        val parts = internalPath.replace('\\', '/').split('/')
        if (parts.isEmpty() || parts.any { it.isBlank() || it == "." || it == ".." }) {
            throw IOException("Chemin interne UFS2 invalide")
        }
        val (sb, sbOffset, inodeLimit) = loadSuperblock()
        var currentInode = 2L
        for (part in parts) {
            val inode = readInode(sb, sbOffset, currentInode)
            val directoryBytes = readInodeData(sb, sbOffset, inode)
            val parsed = NativeEngine.parseUfs2Directory(directoryBytes, inodeLimit)
            if (!parsed.startsWith("OK:")) throw IOException(parsed.removePrefix("ERROR: ").ifBlank { parsed })
            val entries = JSONObject(parsed.removePrefix("OK:")).getJSONArray("entries")
            var found:Long?=null
            for (i in 0 until entries.length()) {
                val entry = entries.getJSONObject(i)
                if (entry.optString("name") == part) {
                    if(found!=null) throw IOException("Chemin UFS2 ambigu : plusieurs entrées portent le nom '$part'")
                    found=entry.getLong("inode")
                }
            }
            currentInode = found ?: throw IOException("Entrée UFS2 introuvable : $part")
        }
        return replaceInode(currentInode, replacementUri)
    }

    private fun loadSuperblock(): Triple<ByteArray, Long, Long> {
        val size = source.sourceSize()
        for (candidate in SUPERBLOCK_CANDIDATES) {
            if (candidate > size || SUPERBLOCK_SIZE > size - candidate) continue
            val bytes = try { source.readSourceRange(candidate, SUPERBLOCK_SIZE) } catch (_: Exception) { continue }
            val result = NativeEngine.parseUfs2Superblock(bytes, 0L, candidate)
            if (result.startsWith("OK:")) {
                val json = JSONObject(result.removePrefix("OK:"))
                val perGroup = json.getLong("inodesPerGroup")
                val groups = json.getLong("cylinderGroups")
                val inodeLimit = try { Math.multiplyExact(perGroup, groups) }
                    catch (_: ArithmeticException) { throw IOException("Géométrie UFS2 : nombre d'inodes débordant") }
                if (perGroup <= 0L || groups <= 0L || inodeLimit <= 2L) {
                    throw IOException("Géométrie UFS2 : limite d'inodes invalide")
                }
                return Triple(bytes, candidate, inodeLimit)
            }
        }
        throw IOException("Superbloc UFS2 introuvable")
    }

    private fun readInode(sb: ByteArray, sbOffset: Long, inodeNumber: Long): ByteArray {
        val result = NativeEngine.ufs2InodeOffset(sb, 0L, sbOffset, inodeNumber)
        if (!result.startsWith("OK:")) throw IOException(result.removePrefix("ERROR: ").ifBlank { result })
        val offset = result.removePrefix("OK:").toLongOrNull() ?: throw IOException("Offset d'inode UFS2 invalide")
        return source.readSourceRange(offset, INODE_SIZE)
    }

    private fun readInodeData(sb: ByteArray, sbOffset: Long, inode: ByteArray): ByteArray {
        val mode = ByteBuffer.wrap(inode).order(ByteOrder.LITTLE_ENDIAN).getShort(0).toInt() and 0xF000
        if (mode != 0x4000) throw IOException("Un composant du chemin UFS2 n'est pas un dossier")
        val length = ByteBuffer.wrap(inode).order(ByteOrder.LITTLE_ENDIAN).getLong(16)
        if (length <= 0L || length > MAX_DIRECTORY_BYTES) throw IOException("Répertoire UFS2 trop volumineux ou vide")
        val segments=mapInodeRange(sb,inode,sbOffset,0L,length).segments
        val output=ByteArray(length.toInt())
        var covered=0L
        for(segment in segments) {
            if(segment.logicalOffset!=covered || segment.length<=0 || segment.length.toLong()>length-covered) {
                throw IOException("Cartographie de répertoire UFS2 incohérente")
            }
            val bytes=source.readSourceRange(segment.sourceOffset,segment.length)
            if(bytes.size!=segment.length) throw IOException("Lecture UFS2 incomplète")
            bytes.copyInto(output,segment.logicalOffset.toInt())
            covered+=segment.length.toLong()
        }
        if(covered!=length) throw IOException("Cartographie UFS2 incomplète")
        return output
    }


    private data class Ufs2MappedSegment(val sourceOffset:Long,val length:Int,val logicalOffset:Long)
    private data class Ufs2MappedRange(val segments:List<Ufs2MappedSegment>,val pointerGuards:List<SourceRangePatch>)

    /**
     * Maps direct, single-, double- and triple-indirect UFS2 blocks without modifying
     * allocation metadata. All pointer blocks and data extents are bounds/alias checked.
     */
    private fun mapInodeRange(
        sb:ByteArray,
        inode:ByteArray,
        sbOffset:Long,
        logicalOffset:Long,
        rangeLength:Long
    ):Ufs2MappedRange {
        val parsed=NativeEngine.parseUfs2Superblock(sb,0L,sbOffset)
        if(!parsed.startsWith("OK:")) throw IOException(parsed.removePrefix("ERROR: ").ifBlank { parsed })
        val geometry=JSONObject(parsed.removePrefix("OK:"))
        val blockSize=geometry.getLong("blockSize")
        val fragmentSize=geometry.getLong("fragmentSize")
        val fragmentsPerBlock=geometry.getLong("fragmentsPerBlock")
        val filesystemFragments=geometry.getLong("filesystemFragments")
        val fragmentsPerGroup=geometry.getLong("fragmentsPerGroup")
        val cylinderGroups=geometry.getLong("cylinderGroups")
        val cgOffset=ByteBuffer.wrap(sb).order(ByteOrder.LITTLE_ENDIAN).getInt(24).toLong() and 0xffffffffL
        val cgMask=ByteBuffer.wrap(sb).order(ByteOrder.LITTLE_ENDIAN).getInt(28).toLong() and 0xffffffffL
        val dataStartInGroup=ByteBuffer.wrap(sb).order(ByteOrder.LITTLE_ENDIAN).getInt(20).toLong() and 0xffffffffL
        val fileSize=ByteBuffer.wrap(inode).order(ByteOrder.LITTLE_ENDIAN).getLong(16)
        if(blockSize !in 4096L..65536L || fragmentSize<=0L || fragmentsPerBlock<=0L ||
            blockSize!=fragmentSize*fragmentsPerBlock || fileSize<=0L ||
            logicalOffset<0L || rangeLength<=0L || logicalOffset>fileSize || rangeLength>fileSize-logicalOffset) {
            throw IOException("Géométrie ou plage de fichier UFS2 invalide")
        }
        val filesystemBytes=try { Math.multiplyExact(filesystemFragments,fragmentSize) }
            catch(_:ArithmeticException) { throw IOException("Taille du système UFS2 débordante") }
        if(filesystemBytes>source.sourceSize() || fragmentsPerGroup<=0L || cylinderGroups<=0L ||
            dataStartInGroup<=0L || dataStartInGroup>=fragmentsPerGroup) {
            throw IOException("Géométrie des groupes de cylindres UFS2 invalide")
        }
        fun validateDataExtent(fragment:Long,count:Long) {
            if(fragment<=0L || count<=0L || fragment>filesystemFragments || count>filesystemFragments-fragment) {
                throw IOException("Étendue UFS2 hors du système de fichiers")
            }
            val group=fragment/fragmentsPerGroup
            if(group>=cylinderGroups) throw IOException("Groupe de cylindres UFS2 hors limites")
            val groupBase=Math.multiplyExact(group,fragmentsPerGroup)
            val skew=Math.multiplyExact(group and cgMask.inv(),cgOffset)
            val groupStart=Math.addExact(groupBase,skew)
            val dataStart=Math.addExact(groupStart,dataStartInGroup)
            val groupEnd=Math.addExact(groupBase,fragmentsPerGroup)
            val extentEnd=Math.addExact(fragment,count)
            if(fragment<dataStart || extentEnd>groupEnd) {
                throw IOException("Pointeur UFS2 situé dans les métadonnées réservées d'un groupe de cylindres")
            }
        }
        val pointersPerBlock=(blockSize/8L).toLong()
        val maximumBlocks=try {
            Math.addExact(12L,Math.addExact(pointersPerBlock,
                Math.addExact(Math.multiplyExact(pointersPerBlock,pointersPerBlock),
                    Math.multiplyExact(Math.multiplyExact(pointersPerBlock,pointersPerBlock),pointersPerBlock))))
        } catch(_:ArithmeticException) { Long.MAX_VALUE }
        val blockCount=try { Math.addExact(fileSize,blockSize-1L)/blockSize }
            catch(_:ArithmeticException) { throw IOException("Nombre de blocs UFS2 débordant") }
        if(blockCount<=0L || blockCount>maximumBlocks || blockCount>1_000_000L) {
            throw IOException("Arborescence d'indirection UFS2 trop volumineuse ou invalide")
        }
        val pointerBlocks=LinkedHashMap<Long,ByteArray>()
        val pointerRanges=ArrayList<Pair<Long,Long>>()
        fun readPointerBlock(fragment:Long):ByteArray {
            if(fragment%fragmentsPerBlock!=0L) {
                throw IOException("Pointeur de bloc indirect UFS2 non aligné")
            }
            validateDataExtent(fragment,fragmentsPerBlock)
            pointerBlocks[fragment]?.let { return it }
            val offset=try { Math.multiplyExact(fragment,fragmentSize) }
                catch(_:ArithmeticException) { throw IOException("Offset de bloc indirect UFS2 débordant") }
            if(offset<0L || offset>filesystemBytes || blockSize>filesystemBytes-offset ||
                offset>source.sourceSize() || blockSize>source.sourceSize()-offset) {
                throw IOException("Bloc indirect UFS2 hors de l'image")
            }
            val end=Math.addExact(offset,blockSize)
            if(pointerRanges.any { offset<it.second && end>it.first }) {
                throw IOException("Les blocs de pointeurs indirects UFS2 se chevauchent")
            }
            val bytes=source.readSourceRange(offset,blockSize.toInt())
            if(bytes.size!=blockSize.toInt()) throw IOException("Lecture incomplète d'un bloc indirect UFS2")
            pointerBlocks[fragment]=bytes
            pointerRanges+=offset to end
            return bytes
        }
        fun indirectValue(bytes:ByteArray,index:Long):Long {
            if(index<0L || index>=pointersPerBlock) throw IOException("Index de bloc indirect UFS2 hors limites")
            val at=Math.multiplyExact(index,8L).toInt()
            return ByteBuffer.wrap(bytes,at,8).order(ByteOrder.LITTLE_ENDIAN).long
        }
        val direct=LongArray(12) { index ->
            ByteBuffer.wrap(inode).order(ByteOrder.LITTLE_ENDIAN).getLong(112+index*8)
        }
        val indirect=LongArray(3) { index ->
            ByteBuffer.wrap(inode).order(ByteOrder.LITTLE_ENDIAN).getLong(208+index*8)
        }
        val indirectRoots=indirect.filter { it!=0L }
        if(indirectRoots.distinct().size!=indirectRoots.size) {
            throw IOException("Les racines d'indirection UFS2 se chevauchent")
        }
        fun dataFragmentFor(blockIndex:Long):Long {
            if(blockIndex<12L) return direct[blockIndex.toInt()]
            var relative=blockIndex-12L
            if(relative<pointersPerBlock) {
                if(indirect[0]==0L) throw IOException("Pointeur UFS2 single-indirect absent")
                return indirectValue(readPointerBlock(indirect[0]),relative)
            }
            relative-=pointersPerBlock
            val doubleCapacity=Math.multiplyExact(pointersPerBlock,pointersPerBlock)
            if(relative<doubleCapacity) {
                if(indirect[1]==0L) throw IOException("Pointeur UFS2 double-indirect absent")
                val root=indirect[1]
                val first=indirectValue(readPointerBlock(root),relative/pointersPerBlock)
                if(first==0L || first in indirectRoots) throw IOException("Pointeur UFS2 double-indirect intermédiaire absent ou cyclique")
                return indirectValue(readPointerBlock(first),relative%pointersPerBlock)
            }
            relative-=doubleCapacity
            val tripleCapacity=Math.multiplyExact(doubleCapacity,pointersPerBlock)
            if(relative>=tripleCapacity || indirect[2]==0L) throw IOException("Pointeur UFS2 triple-indirect absent ou hors limites")
            val root=indirect[2]
            val first=indirectValue(readPointerBlock(root),relative/doubleCapacity)
            if(first==0L || first in indirectRoots) throw IOException("Pointeur UFS2 triple-indirect de premier niveau absent ou cyclique")
            val remainder=relative%doubleCapacity
            val second=indirectValue(readPointerBlock(first),remainder/pointersPerBlock)
            if(second==0L || second in indirectRoots || second==first) throw IOException("Pointeur UFS2 triple-indirect de deuxième niveau absent ou cyclique")
            return indirectValue(readPointerBlock(second),remainder%pointersPerBlock)
        }
        val dataRanges=ArrayList<Pair<Long,Long>>()
        val result=ArrayList<Ufs2MappedSegment>()
        var logical=logicalOffset
        val requestedEnd=Math.addExact(logicalOffset,rangeLength)
        while(logical<requestedEnd) {
            val blockIndex=logical/blockSize
            val within=logical%blockSize
            val fragment=dataFragmentFor(blockIndex)
            if(fragment<=0L || fragment%fragmentsPerBlock!=0L) {
                throw IOException("Pointeur de données UFS2 invalide ou non aligné")
            }
            val chunk=minOf(blockSize-within,requestedEnd-logical)
            val blockExtent=Math.addExact(within,chunk)
            val fragmentCount=Math.addExact(blockExtent,fragmentSize-1L)/fragmentSize
            validateDataExtent(fragment,fragmentCount)
            val offset=Math.addExact(Math.multiplyExact(fragment,fragmentSize),within)
            if(offset<0L || offset>filesystemBytes || chunk>filesystemBytes-offset ||
                offset>source.sourceSize() || chunk>source.sourceSize()-offset || chunk>Int.MAX_VALUE) {
                throw IOException("Plage physique UFS2 hors limites")
            }
            val end=Math.addExact(offset,chunk)
            if(dataRanges.any { offset<it.second && end>it.first }) {
                throw IOException("Les blocs de données UFS2 se chevauchent")
            }
            if(pointerRanges.any { offset<it.second && end>it.first }) {
                throw IOException("Les données UFS2 chevauchent un bloc indirect")
            }
            dataRanges+=offset to end
            result+=Ufs2MappedSegment(offset,chunk.toInt(),logical)
            logical=Math.addExact(logical,chunk)
        }
        if(dataRanges.any { data -> pointerRanges.any { pointer -> data.first<pointer.second && data.second>pointer.first } }) {
            throw IOException("Les données UFS2 chevauchent un bloc de pointeurs indirects")
        }
        val pointerGuards=pointerBlocks.map { (fragment,bytes) ->
            val offset=Math.multiplyExact(fragment,fragmentSize)
            SourceRangePatch(offset,bytes,bytes.copyOf())
        }
        return Ufs2MappedRange(result,pointerGuards)
    }

    data class DeleteResult(val parentInode:Long,val targetInode:Long,val recordOffset:Long,val directoryBytesPatched:Int,val inodeAndDataReclaimed:Boolean)

    fun deleteFileByPath(internalPath:String):DeleteResult {
        val normalizedPath=internalPath.replace('\\','/').trimStart('/').lowercase(Locale.ROOT)
        if(normalizedPath in setOf("sce_sys/param.sfo","sce_sys/param.json","sce_sys/eboot.bin","eboot.bin")) {
            throw IOException("Suppression refusée pour un fichier d'identité ou d'exécution essentiel")
        }
        val parts=internalPath.replace('\\','/').split('/')
        if(parts.isEmpty() || parts.any { it.isBlank() || it=="." || it==".." }) {
            throw IOException("Chemin interne UFS2 invalide")
        }
        val (sb,sbOffset,inodeLimit)=loadSuperblock()
        var parentNumber=2L
        for(part in parts.dropLast(1)) {
            val parentInode=readInode(sb,sbOffset,parentNumber)
            val directoryBytes=readInodeData(sb,sbOffset,parentInode)
            val parsed=NativeEngine.parseUfs2Directory(directoryBytes,inodeLimit)
            if(!parsed.startsWith("OK:")) throw IOException(parsed.removePrefix("ERROR: ").ifBlank { parsed })
            val entries=JSONObject(parsed.removePrefix("OK:")).getJSONArray("entries")
            val matches=(0 until entries.length()).map { entries.getJSONObject(it) }
                .filter { it.optString("name")==part }
            if(matches.size>1) throw IOException("Chemin UFS2 ambigu : plusieurs entrées portent le nom '$part'")
            val parentEntry=matches.singleOrNull() ?: throw IOException("Dossier UFS2 introuvable : "+part)
            if(parentEntry.optInt("type")!=4) throw IOException("L'entrée '$part' n'est pas déclarée comme dossier UFS2")
            parentNumber=parentEntry.getLong("inode")
        }

        val parentBytes=readInode(sb,sbOffset,parentNumber)
        val directoryBytes=readInodeData(sb,sbOffset,parentBytes)
        val parsed=NativeEngine.parseUfs2Directory(directoryBytes,inodeLimit)
        if(!parsed.startsWith("OK:")) throw IOException(parsed.removePrefix("ERROR: ").ifBlank { parsed })
        val entries=JSONObject(parsed.removePrefix("OK:")).getJSONArray("entries")
        val matches=(0 until entries.length()).map { entries.getJSONObject(it) }
            .filter { it.optString("name")==parts.last() }
        if(matches.size>1) throw IOException("Chemin UFS2 ambigu : plusieurs entrées portent le nom '"+parts.last()+"'")
        val entry=matches.singleOrNull() ?: throw IOException("Entrée UFS2 introuvable : "+parts.last())
        if(entry.optInt("type")!=8) throw IOException("Seules les entrées UFS2 de type fichier régulier peuvent être supprimées")
        val targetInode=entry.getLong("inode")
        val targetBytes=readInode(sb,sbOffset,targetInode)
        val targetMode=ByteBuffer.wrap(targetBytes).order(ByteOrder.LITTLE_ENDIAN).getShort(0).toInt() and 0xF000
        if(targetMode!=0x8000) throw IOException("Suppression directe limitée aux fichiers réguliers UFS2 ; dossiers et liens spéciaux refusés")
        val recordOffset=entry.getLong("recordOffset")
        val recordLength=entry.getInt("recordLength")
        if(recordOffset<0L || recordLength<8 || recordOffset>directoryBytes.size.toLong()-recordLength.toLong()) {
            throw IOException("Offset ou taille d'entrée de répertoire UFS2 hors limites")
        }
        val parentMap=mapInodeRange(sb,parentBytes,sbOffset,0L,directoryBytes.size.toLong())
        val fullSegments=mapInodeRange(sb,parentBytes,sbOffset,recordOffset,recordLength.toLong()).segments
        val currentRecord=ByteArray(recordLength)
        val recordGuardPatches=ArrayList<SourceRangePatch>()
        var recordCovered=0L
        for(segment in fullSegments) {
            if(segment.logicalOffset!=recordCovered || segment.length<=0 ||
                segment.length.toLong()>recordLength.toLong()-recordCovered) {
                throw IOException("Cartographie de l'entrée UFS2 incohérente")
            }
            val bytes=source.readSourceRange(segment.sourceOffset,segment.length)
            if(bytes.size!=segment.length) throw IOException("Lecture incomplète de l'entrée UFS2")
            bytes.copyInto(currentRecord,segment.logicalOffset.toInt())
            val guardStart=maxOf(4L,segment.logicalOffset)
            val guardEnd=minOf(recordLength.toLong(),segment.logicalOffset+segment.length)
            if(guardStart<guardEnd) {
                val localStart=(guardStart-segment.logicalOffset).toInt()
                val localEnd=(guardEnd-segment.logicalOffset).toInt()
                val guardBytes=bytes.copyOfRange(localStart,localEnd)
                recordGuardPatches+=SourceRangePatch(segment.sourceOffset+localStart,guardBytes,guardBytes.copyOf())
            }
            recordCovered+=segment.length.toLong()
        }
        if(recordCovered!=recordLength.toLong() ||
            !currentRecord.contentEquals(directoryBytes.copyOfRange(recordOffset.toInt(),recordOffset.toInt()+recordLength))) {
            throw IOException("Le répertoire UFS2 a changé depuis son inspection")
        }
        val segments=mapInodeRange(sb,parentBytes,sbOffset,recordOffset,4L).segments
        val patches=ArrayList<SourceRangePatch>(segments.size+recordGuardPatches.size+parentMap.pointerGuards.size+6)
        val currentEntryBytes=ByteArray(4)
        var covered=0L
        for(segment in segments) {
            if(segment.length<=0 || segment.logicalOffset!=covered || segment.length.toLong()>4L-covered) {
                throw IOException("Cartographie de suppression UFS2 incohérente")
            }
            val expected=source.readSourceRange(segment.sourceOffset,segment.length)
            if(expected.size!=segment.length) throw IOException("Lecture incomplète de l'entrée UFS2")
            expected.copyInto(currentEntryBytes,covered.toInt())
            patches+=SourceRangePatch(segment.sourceOffset,expected,ByteArray(segment.length))
            covered+=segment.length.toLong()
        }
        if(covered!=4L) throw IOException("Cartographie de l'entrée UFS2 incomplète")
        val foundInode=ByteBuffer.wrap(currentEntryBytes).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFF_FFFFL
        if(foundInode!=targetInode) throw IOException("L'entrée UFS2 a changé depuis son inspection")
        val linkCount=ByteBuffer.wrap(targetBytes).order(ByteOrder.LITTLE_ENDIAN).getShort(2).toInt() and 0xFFFF
        if(linkCount<=0) throw IOException("Nombre de liens UFS2 invalide")
        val inodeOffsetResult=NativeEngine.ufs2InodeOffset(sb,0L,sbOffset,targetInode)
        if(!inodeOffsetResult.startsWith("OK:")) throw IOException(inodeOffsetResult.removePrefix("ERROR: ").ifBlank { inodeOffsetResult })
        val inodeOffset=inodeOffsetResult.removePrefix("OK:").toLongOrNull()
            ?: throw IOException("Offset d'inode UFS2 invalide")
        val expectedLinkCount=source.readSourceRange(inodeOffset+2L,2)
        if(!expectedLinkCount.contentEquals(targetBytes.copyOfRange(2,4))) {
            throw IOException("L'inode UFS2 a changé depuis son inspection")
        }
        val replacementLinkCount=ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort((linkCount-1).toShort()).array()
        patches+=SourceRangePatch(inodeOffset+2L,expectedLinkCount,replacementLinkCount)
        val parentInodeOffsetResult=NativeEngine.ufs2InodeOffset(sb,0L,sbOffset,parentNumber)
        if(!parentInodeOffsetResult.startsWith("OK:")) throw IOException(parentInodeOffsetResult.removePrefix("ERROR: ").ifBlank { parentInodeOffsetResult })
        val parentInodeOffset=parentInodeOffsetResult.removePrefix("OK:").toLongOrNull()
            ?: throw IOException("Offset de l'inode parent UFS2 invalide")
        // Guard all metadata used to resolve the path, except the exact fields being changed.
        patches+=recordGuardPatches
        patches+=parentMap.pointerGuards
        patches+=SourceRangePatch(sbOffset,sb,sb.copyOf())
        patches+=SourceRangePatch(parentInodeOffset,parentBytes,parentBytes.copyOf())
        patches+=SourceRangePatch(inodeOffset,targetBytes.copyOfRange(0,2),targetBytes.copyOfRange(0,2))
        patches+=SourceRangePatch(inodeOffset+4L,targetBytes.copyOfRange(4,INODE_SIZE),targetBytes.copyOfRange(4,INODE_SIZE))
        source.writeSourceSegments(patches)
        return DeleteResult(parentNumber,targetInode,recordOffset,6,false)
    }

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
        val mode=ByteBuffer.wrap(inode).order(ByteOrder.LITTLE_ENDIAN).getShort(0).toInt() and 0xF000
        val linkCount=ByteBuffer.wrap(inode).order(ByteOrder.LITTLE_ENDIAN).getShort(2).toInt() and 0xFFFF
        val inodeSize=ByteBuffer.wrap(inode).order(ByteOrder.LITTLE_ENDIAN).getLong(16)
        if(mode!=0x8000 || linkCount<=0) throw IOException("Remplacement UFS2 limité aux fichiers réguliers actifs")
        if(inodeSize!=replacement.size.toLong()) throw IOException("Le remplacement UFS2 doit conserver exactement la taille du fichier")
        val mapped=mapInodeRange(sb,inode,superblockOffset,0L,inodeSize)
        val segments=mapped.segments
        val patches=ArrayList<SourceRangePatch>(segments.size+mapped.pointerGuards.size+2)
        var covered=0L
        for(segment in segments) {
            if(segment.length<=0 || segment.logicalOffset!=covered ||
                segment.length.toLong()>replacement.size.toLong()-covered) {
                throw IOException("Cartographie de remplacement UFS2 incohérente")
            }
            val expected=source.readSourceRange(segment.sourceOffset,segment.length)
            if(expected.size!=segment.length) throw IOException("Lecture UFS2 incomplète avant écriture")
            patches+=SourceRangePatch(segment.sourceOffset,expected,
                replacement.copyOfRange(covered.toInt(),covered.toInt()+segment.length))
            covered+=segment.length.toLong()
        }
        if(covered!=replacement.size.toLong()) throw IOException("Cartographie UFS2 incomplète")
        val dataSegmentCount=segments.size
        // Keep all indirect pointer blocks, the parsed superblock and inode stable until commit.
        patches+=mapped.pointerGuards
        patches+=SourceRangePatch(superblockOffset,sb,sb.copyOf())
        patches+=SourceRangePatch(inodeOffset,inode,inode.copyOf())
        source.writeSourceSegments(patches)
        return ReplaceResult(inodeNumber, replacement.size, dataSegmentCount)
    }

    private fun readReplacement(uri: Uri): ByteArray {
        if (uri == sourceUri) throw IOException("L'image sélectionnée ne peut pas servir de fichier de remplacement")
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
        const val MAX_DIRECTORY_BYTES = 4 * 1024 * 1024
        const val MAX_EDIT_BYTES = 4 * 1024 * 1024
        val SUPERBLOCK_CANDIDATES = longArrayOf(65536L, 8192L, 0L, 262144L)
    }
}
