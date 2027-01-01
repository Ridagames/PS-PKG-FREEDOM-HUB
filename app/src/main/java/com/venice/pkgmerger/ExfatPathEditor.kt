package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID

/**
 * Résolution de chemins exFAT depuis la racine d'un volume/partition exFAT brut.
 * Aucun montage Android ni extraction : toutes les lectures/écritures ciblent l'URI source.
 */
internal class ExfatPathEditor(
    context: Context,
    sourceUri: Uri,
    private val partitionOffset: Long = 0L,
    private val partitionLength: Long? = null,
    private val onProgress: (doneBytes: Long, totalBytes: Long, stage: String) -> Unit = { _, _, _ -> }
) {
    private val app = context.applicationContext
    private val sourceUri = sourceUri
    private val source = SafWritableSourceAdapter(app, sourceUri, onProgress)
    private val direct = ExfatInPlaceEditor(app, sourceUri, onProgress)

    fun replacePath(internalPath: String, replacementUri: Uri): ExfatInPlaceEditor.ReplaceResult {
        if (replacementUri == sourceUri) throw IOException("L'image exFAT source ne peut pas être son propre fichier de remplacement")
        if (partitionOffset < 0L) throw IOException("Offset de partition exFAT invalide")
        val normalizedPath = internalPath.replace('\\', '/')
        val parts = normalizedPath.split('/')
        if (normalizedPath.isBlank() || normalizedPath.startsWith('/') ||
            parts.isEmpty() || parts.any { it.isBlank() || it == "." || it == ".." }) {
            throw IOException("Chemin interne exFAT invalide")
        }
        val boot = source.readSourceRange(partitionOffset, 512)
        if (boot.size < 512 || !boot.copyOfRange(3, 11).contentEquals("EXFAT   ".toByteArray()) ||
            boot[510] != 0x55.toByte() || boot[511] != 0xAA.toByte()) {
            throw IOException("La source sélectionnée ne commence pas par un volume exFAT valide")
        }
        val sectorShift = boot[108].toInt() and 0xff
        val clusterShift = boot[109].toInt() and 0xff
        if (sectorShift !in 9..12 || clusterShift > 25 ||
            (boot[110].toInt() and 0xff) != 1 ||
            !((boot[112].toInt() and 0xff) <= 100 || (boot[112].toInt() and 0xff) == 0xff)) {
            throw IOException("Géométrie exFAT non prise en charge (TexFAT ou métadonnées réservées)")
        }
        val sectorSize = 1L shl sectorShift
        val clusterSize = sectorSize * (1L shl clusterShift)
        if (clusterSize <= 0 || clusterSize > MAX_DIRECTORY_BYTES) throw IOException("Taille de cluster exFAT non prise en charge")
        val volumeLength = u64(boot, 72)
        val fatOffset = u32(boot, 80)
        val fatLength = u32(boot, 84)
        val heapOffset = u32(boot, 88)
        val clusterCount = u32(boot, 92)
        val rootCluster = u32(boot, 96).toLong()
        val sectorsPerCluster = 1L shl clusterShift
        val fatBytesLength = Math.multiplyExact(fatLength, sectorSize)
        val fatEnd = Math.addExact(fatOffset, fatLength)
        val heapEnd = Math.addExact(heapOffset, Math.multiplyExact(clusterCount, sectorsPerCluster))
        val volumeBytes = Math.multiplyExact(volumeLength, sectorSize)
        if (fatOffset < 24L || fatLength == 0L || clusterCount <= 0L || volumeLength <= 0L ||
            rootCluster < 2 || rootCluster >= clusterCount + 2 || fatBytesLength > MAX_FAT_BYTES ||
            fatEnd > volumeLength || heapOffset < fatEnd || heapEnd > volumeLength ||
            fatBytesLength < Math.multiplyExact(clusterCount + 2, 4L) ||
            volumeBytes <= 0L || volumeBytes > source.sourceSize() - partitionOffset ||
            (partitionLength!=null && (partitionLength<=0L || volumeBytes>partitionLength || partitionLength>source.sourceSize()-partitionOffset))) {
            throw IOException("Géométrie FAT/cluster exFAT invalide ou trop volumineuse")
        }
        val fat = source.readSourceRange(
            Math.addExact(partitionOffset, Math.multiplyExact(fatOffset, sectorSize)),
            fatBytesLength.toInt()
        )
        if(clusterCount>Int.MAX_VALUE.toLong()) throw IOException("Volume exFAT trop grand pour le validateur Android")
        val volume = Volume(sectorSize, clusterSize, heapOffset, clusterCount, fat)
        var directoryFirst=rootCluster
        var directoryNoFatChain=false
        val rootDirectory=volume.readDirectory(rootCluster)
        var directory=rootDirectory
        val bitmapInfoText=NativeEngine.parseExfatAllocationBitmap(directory,clusterCount.toInt())
        if(!bitmapInfoText.startsWith("OK:")) {
            throw IOException(bitmapInfoText.removePrefix("ERROR: ").ifBlank { bitmapInfoText })
        }
        val bitmapInfo=JSONObject(bitmapInfoText.removePrefix("OK:"))
        val bitmapFirst=bitmapInfo.getLong("firstCluster")
        val bitmapLength=bitmapInfo.getLong("dataLength")
        if(bitmapLength!=(clusterCount+7L)/8L || bitmapFirst<2L || bitmapFirst>=clusterCount+2L) {
            throw IOException("Métadonnées du bitmap d'allocation exFAT incohérentes")
        }
        // exFAT system files (allocation bitmap and up-case table) are contiguous streams;
        // their directory entries do not carry a NoFatChain flag and must not be followed through FAT.
        val allocationBitmap=volume.readDirectory(bitmapFirst,bitmapLength,true)
        if(allocationBitmap.size.toLong()!=bitmapLength) throw IOException("Lecture incomplète du bitmap exFAT")
        validateAllocationBitmap(allocationBitmap,clusterCount)
        val rootClusters=volume.fileClusters(rootCluster,rootDirectory.size.toLong(),false).toHashSet()
        val bitmapClusters=volume.fileClusters(bitmapFirst,bitmapLength,true).toHashSet()
        val upcaseClusters=HashSet<Long>()
        var systemOffset=0
        while(systemOffset+ENTRY_SIZE<=directory.size) {
            val kind=directory[systemOffset].toInt() and 0xff
            if(kind==0) break
            if(kind==0x82) {
                val first=u32(directory,systemOffset+20)
                val length=u64(directory,systemOffset+24)
                if(first<2L || first>=clusterCount+2L || length<=0L) throw IOException("Entrée de table up-case exFAT invalide")
                upcaseClusters.addAll(volume.fileClusters(first,length,true))
            }
            systemOffset+=ENTRY_SIZE
        }
        val systemClusters=HashSet<Long>().apply { addAll(rootClusters); addAll(bitmapClusters); addAll(upcaseClusters) }
        if(systemClusters.size!=rootClusters.size+bitmapClusters.size+upcaseClusters.size) {
            throw IOException("Les flux de métadonnées exFAT partagent des clusters")
        }
        ensureClustersAllocated(allocationBitmap,systemClusters)
        for (index in parts.indices) {
            val item = findEntry(directory, parts[index])
                ?: throw IOException("Entrée exFAT introuvable : ${parts[index]}")
            val isLast = index == parts.lastIndex
            if (isLast) {
                if ((item.optInt("attributes") and 0x10) != 0) throw IOException("Le chemin sélectionné est un dossier, pas un fichier")
                val first=item.getLong("firstCluster")
                val dataLength=item.getLong("dataLength")
                // Keep same-size replacements on the direct path; stage only when size is unknown or different.
                val knownReplacementLength=sourceLength(replacementUri)
                if(knownReplacementLength!=null && knownReplacementLength==dataLength) {
                    return direct.replaceFileInDirectory(directory, parts[index], partitionOffset, replacementUri)
                }
                val staged=File.createTempFile("exfat-replace-",".bin",app.cacheDir)
                try {
                    val replacementLength=copyAddSource(replacementUri,staged)
                    if(replacementLength<=0L) throw IOException("Le fichier de remplacement est vide")
                    if(replacementLength==dataLength) return direct.replaceFileInDirectory(directory, parts[index], partitionOffset, replacementUri)
                    if(replacementLength!=dataLength) {
                        val parentPath=parts.dropLast(1).joinToString("/")
                        val originalName=parts.last()
                        var temporaryPath:String?=null
                        repeat(64) {
                            if(temporaryPath!=null) return@repeat
                            val token=UUID.randomUUID().toString().replace("-","").uppercase(Locale.ROOT)
                            val tempName=if(originalName.length<=token.length) token.take(originalName.length)
                                else (token+"R".repeat(originalName.length-token.length))
                            val candidate=if(parentPath.isBlank()) tempName else "$parentPath/$tempName"
                            try {
                                addEntry(candidate,staged,replacementLength,false)
                                temporaryPath=candidate
                            } catch(error:Exception) {
                                if(!error.message.orEmpty().contains("existe déjà",true)) throw error
                            }
                        }
                        val stagedPath=temporaryPath ?: throw IOException("Impossible de réserver un nom temporaire exFAT pour le remplacement")
                        try {
                            deletePath(normalizedPath)
                        } catch(error:Exception) {
                            runCatching { deletePath(stagedPath) }.onFailure(error::addSuppressed)
                            throw IOException("Le fichier original est conservé ; remplacement impossible : "+(error.message ?: error.javaClass.simpleName),error)
                        }
                        try {
                            renameFilePath(stagedPath,normalizedPath)
                        } catch(error:Exception) {
                            throw IOException("Le nouveau fichier reste disponible sous « $stagedPath » ; renommage final impossible : "+(error.message ?: error.javaClass.simpleName),error)
                        }
                        return ExfatInPlaceEditor.ReplaceResult(replacementLength,1)
                    }
                } finally {
                    staged.delete()
                }
                if(dataLength<=0L) {
                    throw IOException("Fichier exFAT vide : remplacement direct impossible")
                }
                val clusters=volume.fileClusters(first,dataLength,item.optBoolean("noFatChain"))
                val parentClusters=volume.fileClusters(directoryFirst,directory.size.toLong(),directoryNoFatChain).toHashSet()
                ensureClustersAllocated(allocationBitmap,parentClusters)
                if(clusters.any { it in systemClusters || it in parentClusters }) {
                    throw IOException("Remplacement refusé : le fichier chevauche des métadonnées ou son répertoire parent")
                }
                assertNoOtherClusterReferences(
                    rootDirectory,rootCluster,internalPath.replace('\\','/').trim('/'),clusters.toHashSet(),volume
                )
                for(cluster in clusters) {
                    val bit=(cluster-2L).toInt()
                    if((allocationBitmap[bit/8].toInt() and (1 shl (bit%8)))==0) {
                        throw IOException("Le bitmap exFAT indique qu'un cluster du fichier est libre : $cluster")
                    }
                }
                val offset = item.getInt("recordOffset")
                val count = directory[offset + 1].toInt() and 0xff
                val length = (count + 1) * 32
                if (offset < 0 || offset > directory.size - length) throw IOException("Entry-set exFAT hors limites")
                val dirtyState=markVolumeDirty(boot,sectorSize)
                val result=try {
                    direct.replaceFile(directory.copyOfRange(offset, offset + length), partitionOffset, replacementUri)
                } catch(failure:Exception) {
                    if(!failure.message.orEmpty().contains("restauration impossible",ignoreCase=true)) {
                        runCatching { clearVolumeDirty(dirtyState,null) }.onFailure { failure.addSuppressed(it) }
                    }
                    throw IOException("Échec du remplacement direct exFAT : ${failure.message ?: failure.javaClass.simpleName}",failure)
                }
                try { clearVolumeDirty(dirtyState,null) }
                catch(failure:Exception) {
                    throw IOException("Remplacement effectué, mais le bit VolumeDirty du volume exFAT n'a pas pu être effacé.",failure)
                }
                return result
            }
            if ((item.optInt("attributes") and 0x10) == 0) throw IOException("Un composant du chemin n'est pas un dossier")
            val first = item.getLong("firstCluster")
            val size = item.getLong("dataLength")
            if (first < 2 || size <= 0) throw IOException("Dossier exFAT invalide")
            directoryFirst=first
            directoryNoFatChain=item.optBoolean("noFatChain")
            directory = volume.readDirectory(first, size, directoryNoFatChain)
        }
        throw IOException("Chemin exFAT non résolu")
    }

    data class DeleteResult(val path:String,val entrySetBytes:Int,val clustersReclaimed:Long)

    private data class DirtyVolumeState(
        val mainOffset:Long,
        val backupOffset:Long,
        val mainDirtyBoot:ByteArray,
        val backupDirtyBoot:ByteArray
    )

    /** Set VolumeDirty in both exFAT boot regions before changing allocation metadata. */
    private fun markVolumeDirty(mainBoot:ByteArray,sectorSize:Long):DirtyVolumeState {
        val backupOffset=try { Math.addExact(partitionOffset,Math.multiplyExact(12L,sectorSize)) }
            catch(_:ArithmeticException) { throw IOException("Offset du boot exFAT de secours débordant") }
        val verifiedMain=source.readSourceRange(partitionOffset,512)
        if(!verifiedMain.contentEquals(mainBoot)) {
            throw IOException("Le boot sector exFAT principal a changé depuis son inspection")
        }
        val backupBoot=source.readSourceRange(backupOffset,512)
        if(backupBoot.size<512 || !backupBoot.copyOfRange(3,11).contentEquals("EXFAT   ".toByteArray()) ||
            backupBoot[510]!=0x55.toByte() || backupBoot[511]!=0xAA.toByte()) {
            throw IOException("Boot sector exFAT de secours absent ou invalide ; écriture refusée")
        }
        if(!verifiedMain.copyOfRange(64,100).contentEquals(backupBoot.copyOfRange(64,100)) ||
            !verifiedMain.copyOfRange(104,112).contentEquals(backupBoot.copyOfRange(104,112))) {
            throw IOException("Les géométries des boot sectors exFAT principal et de secours divergent")
        }
        val mainFlags=u16(verifiedMain,106)
        val backupFlags=u16(backupBoot,106)
        // Single-FAT volumes must select FAT 0. Refuse dirty, media-failure or reserved flags.
        if(mainFlags!=0 || backupFlags!=0) {
            throw IOException("Volume exFAT déjà marqué, FAT active incohérente ou flags réservés ; édition refusée")
        }
        val mainDirty=ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort((mainFlags or 0x0002).toShort()).array()
        val backupDirty=ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort((backupFlags or 0x0002).toShort()).array()
        val mainOffset=partitionOffset
        val mainDirtyBoot=verifiedMain.copyOf().apply { mainDirty.copyInto(this,106) }
        val backupDirtyBoot=backupBoot.copyOf().apply { backupDirty.copyInto(this,106) }
        source.writeSourceSegments(listOf(
            SourceRangePatch(mainOffset,verifiedMain.copyOfRange(0,106),verifiedMain.copyOfRange(0,106)),
            SourceRangePatch(mainOffset+106L,verifiedMain.copyOfRange(106,108),mainDirty),
            SourceRangePatch(mainOffset+108L,verifiedMain.copyOfRange(108,512),verifiedMain.copyOfRange(108,512)),
            SourceRangePatch(backupOffset,backupBoot.copyOfRange(0,106),backupBoot.copyOfRange(0,106)),
            SourceRangePatch(backupOffset+106L,backupBoot.copyOfRange(106,108),backupDirty),
            SourceRangePatch(backupOffset+108L,backupBoot.copyOfRange(108,512),backupBoot.copyOfRange(108,512))
        ))
        return DirtyVolumeState(mainOffset,backupOffset,mainDirtyBoot,backupDirtyBoot)
    }

    /** Clear backup first and main last, so a crash leaves the main VolumeDirty bit set. */
    private fun clearVolumeDirty(state:DirtyVolumeState,newPercentInUse:Int?) {
        fun clearAt(offset:Long,dirtyBoot:ByteArray) {
            val dirtyFlags=dirtyBoot.copyOfRange(106,108)
            val cleanFlags=ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN)
                .putShort((u16(dirtyFlags,0) and 0xFFFD).toShort()).array()
            val oldPercent=byteArrayOf(dirtyBoot[112])
            val percentValue=newPercentInUse?.coerceIn(0,100) ?: (oldPercent[0].toInt() and 0xff)
            val percent=byteArrayOf(percentValue.toByte())
            source.writeSourceSegments(listOf(
                SourceRangePatch(offset,dirtyBoot.copyOfRange(0,106),dirtyBoot.copyOfRange(0,106)),
                SourceRangePatch(offset+106L,dirtyFlags,cleanFlags),
                SourceRangePatch(offset+108L,dirtyBoot.copyOfRange(108,112),dirtyBoot.copyOfRange(108,112)),
                SourceRangePatch(offset+112L,oldPercent,percent),
                SourceRangePatch(offset+113L,dirtyBoot.copyOfRange(113,512),dirtyBoot.copyOfRange(113,512))
            ))
        }
        // Clear backup first and main last, so a crash leaves the main VolumeDirty bit set.
        clearAt(state.backupOffset,state.backupDirtyBoot)
        clearAt(state.mainOffset,state.mainDirtyBoot)
    }


    data class AddResult(val path:String,val bytes:Long,val clusters:Int)

    /**
     * Ajoute un fichier dans un répertoire existant du volume sélectionné.
     * L'allocation utilise un run contigu et NoFatChain ; aucun cluster existant
     * n'est déplacé et aucune copie complète de l'image n'est créée.
     */
    fun addPath(internalPath:String,replacementUri:Uri):AddResult {
        if(replacementUri==sourceUri) throw IOException("La source exFAT ne peut pas être son propre fichier à ajouter")
        val staged = File.createTempFile("exfat-add-", ".bin", app.cacheDir)
        try {
            val replacementLength = copyAddSource(replacementUri, staged)
            if (replacementLength <= 0L) throw IOException("Le fichier à ajouter est vide")
            return addEntry(internalPath,staged,replacementLength,false)
        } finally {
            staged.delete()
        }
    }

    /** Crée un dossier exFAT vide dans un répertoire existant avec un cluster initial alloué. */
    fun createDirectory(internalPath:String):AddResult = addEntry(internalPath,null,0L,true)

    private fun addEntry(internalPath:String,replacementFile:File?,replacementLength:Long,isDirectory:Boolean):AddResult {
        if(partitionOffset<0L) throw IOException("Offset de partition exFAT invalide")
        val normalized=internalPath.replace('\\','/')
        val parts=normalized.split('/')
        if(normalized.isBlank() || normalized.startsWith('/') ||
            parts.isEmpty() || parts.any { it.isBlank() || it=="." || it==".." }) {
            throw IOException("Chemin interne exFAT invalide")
        }
        if(parts.any { part -> part.any { it.code<32 || it in "\"*/:<>?\\|" } }) {
            throw IOException("Le chemin contient un caractère interdit par exFAT")
        }
        val name=parts.last()
        if(name=="." || name==".." || name.endsWith(' ') || name.endsWith('.')) {
            throw IOException("Nom de fichier interdit par les règles de nommage exFAT prises en charge")
        }
        val nameUnits=name.toCharArray()
        if(nameUnits.isEmpty() || nameUnits.size>255) throw IOException("Nom exFAT trop long (255 unités UTF-16 maximum)")
        val boot=source.readSourceRange(partitionOffset,512)
        if(boot.size<512 || !boot.copyOfRange(3,11).contentEquals("EXFAT   ".toByteArray()) ||
            boot[510]!=0x55.toByte() || boot[511]!=0xAA.toByte()) {
            throw IOException("La source sélectionnée ne commence pas par un volume exFAT valide")
        }
        val sectorShift=boot[108].toInt() and 0xff
        val clusterShift=boot[109].toInt() and 0xff
        if(sectorShift !in 9..12 || clusterShift>25 ||
            (boot[110].toInt() and 0xff)!=1 ||
            !((boot[112].toInt() and 0xff)<=100 || (boot[112].toInt() and 0xff)==0xff)) {
            throw IOException("Géométrie exFAT non prise en charge (TexFAT ou métadonnées réservées)")
        }
        val sectorSize=1L shl sectorShift
        val clusterSize=sectorSize*(1L shl clusterShift)
        if(clusterSize<=0L || clusterSize>MAX_DIRECTORY_BYTES) throw IOException("Taille de cluster exFAT non prise en charge")
        val volumeLength=u64(boot,72)
        val fatOffset=u32(boot,80)
        val fatLength=u32(boot,84)
        val heapOffset=u32(boot,88)
        val clusterCount=u32(boot,92)
        val rootCluster=u32(boot,96)
        val sectorsPerCluster=1L shl clusterShift
        val fatBytesLength=Math.multiplyExact(fatLength,sectorSize)
        val fatEnd=Math.addExact(fatOffset,fatLength)
        val heapEnd=Math.addExact(heapOffset,Math.multiplyExact(clusterCount,sectorsPerCluster))
        val volumeBytes=Math.multiplyExact(volumeLength,sectorSize)
        if(fatOffset<24L || fatLength==0L || clusterCount<=0L || clusterCount>Int.MAX_VALUE.toLong() ||
            volumeLength<=0L || rootCluster<2L || rootCluster>=clusterCount+2L ||
            fatBytesLength>MAX_FAT_BYTES || fatEnd>volumeLength || heapOffset<fatEnd ||
            heapEnd>volumeLength || fatBytesLength<Math.multiplyExact(clusterCount+2L,4L) ||
            volumeBytes<=0L || partitionOffset>source.sourceSize() ||
            volumeBytes>source.sourceSize()-partitionOffset ||
            (partitionLength!=null && (partitionLength<=0L || volumeBytes>partitionLength ||
                partitionLength>source.sourceSize()-partitionOffset))) {
            throw IOException("Géométrie FAT/cluster exFAT invalide ou trop volumineuse")
        }
        val fatPhysical=Math.addExact(partitionOffset,Math.multiplyExact(fatOffset,sectorSize))
        val fat=source.readSourceRange(fatPhysical,fatBytesLength.toInt())
        val volume=Volume(sectorSize,clusterSize,heapOffset,clusterCount,fat)
        val rootDirectory=volume.readDirectory(rootCluster)
        val rootClusters=volume.fileClusters(rootCluster,rootDirectory.size.toLong(),false).toHashSet()

        val bitmapText=NativeEngine.parseExfatAllocationBitmap(rootDirectory,clusterCount.toInt())
        if(!bitmapText.startsWith("OK:")) throw IOException(bitmapText.removePrefix("ERROR: ").ifBlank { bitmapText })
        val bitmapInfo=JSONObject(bitmapText.removePrefix("OK:"))
        val bitmapFirst=bitmapInfo.getLong("firstCluster")
        val bitmapLength=bitmapInfo.getLong("dataLength")
        if(bitmapLength!=(clusterCount+7L)/8L || bitmapFirst<2L || bitmapFirst>=clusterCount+2L) {
            throw IOException("Métadonnées du bitmap d'allocation exFAT incohérentes")
        }
        val allocationBitmap=volume.readDirectory(bitmapFirst,bitmapLength,true)
        if(allocationBitmap.size.toLong()!=bitmapLength) throw IOException("Lecture incomplète du bitmap exFAT")
        validateAllocationBitmap(allocationBitmap,clusterCount)
        val bitmapClusters=volume.fileClusters(bitmapFirst,bitmapLength,true).toHashSet()

        var upcaseFirst=-1L
        var upcaseLength=-1L
        var upcaseChecksum=-1L
        var rootOffset=0
        while(rootOffset+ENTRY_SIZE<=rootDirectory.size) {
            val kind=rootDirectory[rootOffset].toInt() and 0xff
            if(kind==0) break
            if(kind==0x82) {
                if(upcaseFirst!=-1L) throw IOException("Plusieurs tables up-case exFAT actives")
                upcaseChecksum=u32(rootDirectory,rootOffset+4)
                upcaseFirst=u32(rootDirectory,rootOffset+20)
                upcaseLength=u64(rootDirectory,rootOffset+24)
            }
            rootOffset+=ENTRY_SIZE
        }
        if(upcaseFirst<2L || upcaseFirst>=clusterCount+2L || upcaseLength<=0L ||
            upcaseLength>MAX_UPCASE_BYTES || upcaseLength>Int.MAX_VALUE) {
            throw IOException("Table up-case exFAT absente ou trop volumineuse")
        }
        val upcaseBytes=volume.readDirectory(upcaseFirst,upcaseLength,true)
        if(upcaseBytes.size.toLong()!=upcaseLength) throw IOException("Lecture incomplète de la table up-case exFAT")
        val upcase=decodeUpcaseTable(upcaseBytes,upcaseChecksum)
        val upcaseClusters=volume.fileClusters(upcaseFirst,upcaseLength,true).toHashSet()
        val systemClusters=HashSet<Long>().apply {
            addAll(rootClusters); addAll(bitmapClusters); addAll(upcaseClusters)
        }
        if(systemClusters.size!=rootClusters.size+bitmapClusters.size+upcaseClusters.size) {
            throw IOException("Les flux de métadonnées exFAT partagent des clusters")
        }
        ensureClustersAllocated(allocationBitmap,systemClusters)

        var directoryFirst=rootCluster
        var directoryNoFatChain=false
        var directory=rootDirectory
        for(index in 0 until parts.lastIndex) {
            val item=findEntryWithUpcase(directory,parts[index],upcase) ?: throw IOException("Dossier parent exFAT introuvable : "+parts[index])
            if((item.optInt("attributes") and 0x10)==0) throw IOException("Un composant du chemin n'est pas un dossier")
            directoryFirst=item.getLong("firstCluster")
            val length=item.getLong("dataLength")
            directoryNoFatChain=item.optBoolean("noFatChain")
            if(directoryFirst<2L || length<=0L) throw IOException("Dossier parent exFAT invalide")
            directory=volume.readDirectory(directoryFirst,length,directoryNoFatChain)
        }
        val targetKey=exfatNameKey(name,upcase)
        val parsedDirectory=NativeEngine.parseExfatDirectory(directory)
        if(!parsedDirectory.startsWith("OK:")) throw IOException(parsedDirectory.removePrefix("ERROR: ").ifBlank { parsedDirectory })
        val existing=JSONObject(parsedDirectory.removePrefix("OK:")).getJSONArray("entries")
        for(i in 0 until existing.length()) {
            val existingName=existing.getJSONObject(i).optString("name")
            if(existingName.isNotBlank() && exfatNameKey(existingName,upcase)==targetKey) {
                throw IOException("Une entrée portant ce nom existe déjà dans le répertoire exFAT")
            }
        }

        val parentClusters=volume.fileClusters(directoryFirst,directory.size.toLong(),directoryNoFatChain).toHashSet()
        ensureClustersAllocated(allocationBitmap,parentClusters)
        if(directoryFirst!=rootCluster && parentClusters.any { it in systemClusters }) {
            throw IOException("Le répertoire parent chevauche les métadonnées système exFAT")
        }
        val neededClusters=if(isDirectory) 1L else try {
            Math.addExact(replacementLength,clusterSize-1L)/clusterSize
        } catch(_:ArithmeticException) { throw IOException("Nombre de clusters nécessaires débordant") }
        if(neededClusters<=0L || neededClusters>clusterCount || neededClusters>1_000_000L) {
            throw IOException("Le fichier dépasse la limite technique actuelle de 1 000 000 clusters exFAT")
        }
        if(!isDirectory && replacementFile==null) throw IOException("Fichier source temporaire absent")
        val allocatedBytes=Math.multiplyExact(neededClusters,clusterSize)
        val filenameEntries=(nameUnits.size+14)/15
        val secondaryCount=1+filenameEntries
        val entrySetLength=(secondaryCount+1)*ENTRY_SIZE

        var freeStart=-1L
        var freeRun=0L
        for(byteIndex in allocationBitmap.indices) {
            val remaining=clusterCount-byteIndex.toLong()*8L
            val validBits=minOf(8L,remaining).toInt()
            val value=allocationBitmap[byteIndex].toInt() and 0xff
            if(value==((1 shl validBits)-1)) {
                freeRun=0L
                freeStart=-1L
                continue
            }
            for(bit in 0 until validBits) {
                val free=(value and (1 shl bit))==0
                if(free) {
                    if(freeRun==0L) freeStart=byteIndex.toLong()*8L+bit
                    freeRun++
                    if(freeRun==neededClusters) break
                } else {
                    freeRun=0L
                    freeStart=-1L
                }
            }
            if(freeRun==neededClusters) break
        }
        if(freeRun<neededClusters || freeStart<0L) throw IOException("Aucun espace contigu libre suffisant dans le volume exFAT")
        val firstCluster=freeStart+2L
        val allocatedClusters: Set<Long> = object : AbstractSet<Long>() {
            override val size: Int = neededClusters.toInt()
            override fun contains(element: Long): Boolean =
                element >= firstCluster && element < firstCluster + neededClusters
            override fun iterator(): Iterator<Long> = object : Iterator<Long> {
                private var nextCluster = firstCluster
                override fun hasNext(): Boolean = nextCluster < firstCluster + neededClusters
                override fun next(): Long {
                    if (!hasNext()) throw NoSuchElementException()
                    return nextCluster++
                }
            }
        }
        if(systemClusters.any { it in allocatedClusters } || parentClusters.any { it in allocatedClusters }) {
            throw IOException("L'allocation exFAT proposée chevauche des métadonnées ou le répertoire parent")
        }
        assertNoOtherClusterReferences(rootDirectory,rootCluster,"\u0000",allocatedClusters,volume)

        // Reuse only inactive directory slots or the unused tail after the first end marker.
        val totalSlots=directory.size/ENTRY_SIZE
        val neededSlots=secondaryCount+1
        var slotStart=-1
        var inactiveRun=0
        for(slot in 0 until totalSlots) {
            val kind=directory[slot*ENTRY_SIZE].toInt() and 0xff
            if(kind==0) {
                // Bytes after the first end marker are not directory entries.
                // Reuse the tail only when one additional end-marker slot remains.
                if(totalSlots-slot>neededSlots) slotStart=slot
                break
            } else if((kind and 0x80)==0) {
                inactiveRun++
                if(inactiveRun>=neededSlots) { slotStart=slot-neededSlots+1; break }
            } else {
                inactiveRun=0
            }
        }
        if(slotStart<0) throw IOException("Le répertoire exFAT ne contient pas assez d'entrées libres contiguës ; agrandissement du répertoire non pris en charge")
        val directoryEntryOffset=slotStart*ENTRY_SIZE
        val entrySet=ByteArray(entrySetLength)
        entrySet[0]=0x85.toByte()
        entrySet[1]=secondaryCount.toByte()
        ByteBuffer.wrap(entrySet).order(ByteOrder.LITTLE_ENDIAN).putShort(4,(if(isDirectory) 0x10 else 0x20).toShort())
        val streamAt=ENTRY_SIZE
        entrySet[streamAt]=0xC0.toByte()
        entrySet[streamAt+1]=0x03
        entrySet[streamAt+3]=nameUnits.size.toByte()
        val nameHash=exfatNameHash(nameUnits,upcase)
        ByteBuffer.wrap(entrySet).order(ByteOrder.LITTLE_ENDIAN).putShort(streamAt+4,nameHash.toShort())
        ByteBuffer.wrap(entrySet).order(ByteOrder.LITTLE_ENDIAN).putLong(streamAt+8,if(isDirectory) allocatedBytes else replacementLength)
        ByteBuffer.wrap(entrySet).order(ByteOrder.LITTLE_ENDIAN).putInt(streamAt+20,firstCluster.toInt())
        ByteBuffer.wrap(entrySet).order(ByteOrder.LITTLE_ENDIAN).putLong(streamAt+24,if(isDirectory) allocatedBytes else replacementLength)
        for(index in 0 until filenameEntries) {
            val at=(2+index)*ENTRY_SIZE
            entrySet[at]=0xC1.toByte()
            for(unit in 0 until 15) {
                val nameIndex=index*15+unit
                if(nameIndex<nameUnits.size) {
                    val value=nameUnits[nameIndex].code
                    entrySet[at+2+unit*2]=(value and 0xff).toByte()
                    entrySet[at+3+unit*2]=((value ushr 8) and 0xff).toByte()
                }
            }
        }
        val setChecksum=exfatEntrySetChecksum(entrySet)
        ByteBuffer.wrap(entrySet).order(ByteOrder.LITTLE_ENDIAN).putShort(2,setChecksum.toShort())

        // NoFatChain impose une plage physique contiguë. Calcule son offset sans
        // créer de tableau contenant un élément par cluster.
        val dataStartSector=Math.addExact(heapOffset,Math.multiplyExact(firstCluster-2L,sectorsPerCluster))
        val dataStartOffset=Math.addExact(partitionOffset,Math.multiplyExact(dataStartSector,sectorSize))
        val sourceLength=source.sourceSize()
        if(dataStartOffset<0L || dataStartOffset>sourceLength || allocatedBytes>sourceLength-dataStartOffset) {
            throw IOException("La plage contiguë exFAT dépasse la source")
        }
        val patches=ArrayList<SourceRangePatch>()

        val directorySegments=volume.mapRange(directoryFirst,directory.size.toLong(),directoryNoFatChain,
            directoryEntryOffset.toLong(),entrySetLength.toLong())
        var directoryCovered=0
        for(segment in directorySegments) {
            val relative=segment.logicalOffset-directoryEntryOffset
            if(relative!=directoryCovered || segment.length<=0 || relative<0 ||
                relative>entrySet.size-segment.length) throw IOException("Cartographie du répertoire exFAT incohérente")
            val expected=source.readSourceRange(segment.sourceOffset,segment.length)
            val cached=directory.copyOfRange(segment.logicalOffset,segment.logicalOffset+segment.length)
            if(!expected.contentEquals(cached)) throw IOException("Le répertoire exFAT a changé depuis son inspection")
            patches+=SourceRangePatch(segment.sourceOffset,expected,
                entrySet.copyOfRange(relative,relative+segment.length))
            directoryCovered+=segment.length
        }
        if(directoryCovered!=entrySetLength) throw IOException("Écriture de l'entry-set exFAT incomplète")

        val updatedBitmap=allocationBitmap.copyOf()
        var bitCursor=freeStart
        val bitEnd=Math.addExact(freeStart,neededClusters)
        while(bitCursor<bitEnd) {
            val byteIndex=(bitCursor/8L).toInt()
            val bitOffset=(bitCursor%8L).toInt()
            val count=minOf((8-bitOffset).toLong(),bitEnd-bitCursor).toInt()
            val mask=((1 shl count)-1) shl bitOffset
            updatedBitmap[byteIndex]=(updatedBitmap[byteIndex].toInt() or mask).toByte()
            bitCursor+=count.toLong()
        }
        val firstBitmapByte=(freeStart/8L).toInt()
        val lastBitmapByte=((freeStart+neededClusters-1L)/8L).toInt()
        val bitmapReplacement=updatedBitmap.copyOfRange(firstBitmapByte,lastBitmapByte+1)
        val bitmapSegments=volume.mapRange(bitmapFirst,bitmapLength,true,firstBitmapByte.toLong(),bitmapReplacement.size.toLong())
        var bitmapCovered=0
        for(segment in bitmapSegments) {
            val relative=segment.logicalOffset-firstBitmapByte
            if(relative!=bitmapCovered || segment.length<=0 || relative<0 ||
                relative>bitmapReplacement.size-segment.length) throw IOException("Cartographie du bitmap exFAT incohérente")
            val expected=source.readSourceRange(segment.sourceOffset,segment.length)
            val cached=allocationBitmap.copyOfRange(segment.logicalOffset,segment.logicalOffset+segment.length)
            if(!expected.contentEquals(cached)) throw IOException("Le bitmap exFAT a changé depuis son inspection")
            patches+=SourceRangePatch(segment.sourceOffset,expected,
                bitmapReplacement.copyOfRange(relative,relative+segment.length))
            bitmapCovered+=segment.length
        }
        if(bitmapCovered!=bitmapReplacement.size) throw IOException("Mise à jour du bitmap exFAT incomplète")
        val transactionBytes=patches.sumOf { it.replacement.size.toLong() }
        if(transactionBytes>MAX_TRANSACTION_BYTES) throw IOException("Métadonnées de transaction exFAT trop volumineuses")

        var allocatedCount=0L
        for(index in updatedBitmap.indices) {
            var value=updatedBitmap[index].toInt() and 0xff
            val remaining=clusterCount-index.toLong()*8L
            if(remaining<8L) value=value and ((1 shl remaining.toInt())-1)
            allocatedCount+=Integer.bitCount(value).toLong()
        }
        val newPercent=((allocatedCount*100L+clusterCount/2L)/clusterCount).toInt().coerceIn(0,100)
        // Un nouveau dossier exFAT doit commencer par une entrée de fin nulle.
        // Ne jamais exposer les anciens octets d'un cluster libéré comme entrées de répertoire.
        val directoryPayload = if (isDirectory) {
            File.createTempFile("exfat-directory-", ".bin", app.cacheDir).also { zeroFile ->
                try {
                    java.io.RandomAccessFile(zeroFile, "rw").use { random ->
                        random.setLength(allocatedBytes)
                        random.fd.sync()
                    }
                } catch (failure: Exception) {
                    zeroFile.delete()
                    throw failure
                }
            }
        } else null
        try {
            val dirtyState=markVolumeDirty(boot,sectorSize)
            try {
                source.writeSourceFileRange(
                    dataStartOffset,
                    allocatedBytes,
                    directoryPayload ?: replacementFile ?: throw IOException("Fichier source temporaire absent")
                )
                source.writeSourceSegments(patches)
            } catch(failure:Exception) {
                if(!failure.message.orEmpty().contains("restauration impossible",ignoreCase=true)) {
                    runCatching { clearVolumeDirty(dirtyState,null) }.onFailure { failure.addSuppressed(it) }
                }
                throw IOException("Échec de l'ajout direct exFAT.",failure)
            }
            try { clearVolumeDirty(dirtyState,newPercent) }
            catch(failure:Exception) {
                throw IOException("Fichier ajouté, mais le volume exFAT reste marqué comme modifié ; une vérification est nécessaire.",failure)
            }
            return AddResult(internalPath,if(isDirectory) 0L else replacementLength,allocatedClusters.size)
        } finally {
            directoryPayload?.delete()
        }
    }

    /** Renomme un fichier après remplacement en conservant exactement le nombre d'entrées secondaires. */
    private fun renameFilePath(oldPath:String,newPath:String) {
        val oldParts=oldPath.replace('\\','/').trim('/').split('/')
        val newParts=newPath.replace('\\','/').trim('/').split('/')
        if(oldParts.size!=newParts.size || oldParts.dropLast(1)!=newParts.dropLast(1)) {
            throw IOException("Le renommage exFAT de remplacement doit rester dans le même dossier")
        }
        val oldName=oldParts.last()
        val newName=newParts.last()
        if(oldName.length!=newName.length) throw IOException("Le nom temporaire exFAT ne correspond pas à la longueur du nom original")
        val boot=source.readSourceRange(partitionOffset,512)
        if(boot.size<512 || !boot.copyOfRange(3,11).contentEquals("EXFAT   ".toByteArray())) throw IOException("Boot exFAT invalide pendant le renommage")
        val sectorShift=boot[108].toInt() and 255
        val clusterShift=boot[109].toInt() and 255
        if(sectorShift !in 9..12 || clusterShift>25 || (boot[110].toInt() and 255)!=1) throw IOException("Géométrie exFAT non prise en charge pendant le renommage")
        val sectorSize=1L shl sectorShift
        val clusterSize=sectorSize*(1L shl clusterShift)
        val volumeLength=u64(boot,72)
        val fatOffset=u32(boot,80)
        val fatLength=u32(boot,84)
        val heapOffset=u32(boot,88)
        val clusterCount=u32(boot,92)
        val rootCluster=u32(boot,96)
        val fatBytesLength=Math.multiplyExact(fatLength,sectorSize)
        val volumeBytes=Math.multiplyExact(volumeLength,sectorSize)
        val sectorsPerCluster=1L shl clusterShift
        val fatEnd=Math.addExact(fatOffset,fatLength)
        val heapEnd=Math.addExact(heapOffset,Math.multiplyExact(clusterCount,sectorsPerCluster))
        if(clusterSize<=0L || clusterSize>MAX_DIRECTORY_BYTES || fatOffset<24L || fatLength==0L ||
            clusterCount<=0L || rootCluster<2L || rootCluster>=clusterCount+2L ||
            fatBytesLength<=0L || fatBytesLength>MAX_FAT_BYTES || fatBytesLength>Int.MAX_VALUE ||
            fatBytesLength<Math.multiplyExact(clusterCount+2L,4L) || fatEnd>volumeLength ||
            heapOffset<fatEnd || heapEnd>volumeLength || volumeBytes<=0L ||
            partitionOffset>source.sourceSize() || volumeBytes>source.sourceSize()-partitionOffset ||
            (partitionLength!=null && (partitionLength<=0L || volumeBytes>partitionLength ||
                partitionLength>source.sourceSize()-partitionOffset))) {
            throw IOException("Géométrie exFAT invalide pendant le renommage")
        }
        val fatAt=Math.addExact(partitionOffset,Math.multiplyExact(fatOffset,sectorSize))
        val fat=source.readSourceRange(fatAt,fatBytesLength.toInt())
        val volume=Volume(sectorSize,clusterSize,heapOffset,clusterCount,fat)
        val rootDirectory=volume.readDirectory(rootCluster)
        var upcaseOffset=0
        var upcaseFirst=-1L
        var upcaseLength=-1L
        var upcaseChecksum=-1L
        while(upcaseOffset+ENTRY_SIZE<=rootDirectory.size) {
            val kind=rootDirectory[upcaseOffset].toInt() and 255
            if(kind==0) break
            if(kind==0x82) {
                upcaseChecksum=u32(rootDirectory,upcaseOffset+4)
                upcaseFirst=u32(rootDirectory,upcaseOffset+20)
                upcaseLength=u64(rootDirectory,upcaseOffset+24)
                break
            }
            upcaseOffset+=ENTRY_SIZE
        }
        if(upcaseFirst<2L || upcaseLength<=0L || upcaseLength>MAX_DIRECTORY_BYTES || upcaseLength>Int.MAX_VALUE) {
            throw IOException("Table up-case exFAT introuvable pendant le renommage")
        }
        val upcaseBytes=volume.readDirectory(upcaseFirst,upcaseLength,true)
        if(upcaseBytes.size.toLong()!=upcaseLength) throw IOException("Lecture de la table up-case exFAT incomplète")
        val upcase=decodeUpcaseTable(upcaseBytes,upcaseChecksum)
        var directoryFirst=rootCluster
        var directoryNoFatChain=false
        var directory=rootDirectory
        for(part in oldParts.dropLast(1)) {
            val folder=findEntryWithUpcase(directory,part,upcase) ?: throw IOException("Dossier parent exFAT introuvable : $part")
            if((folder.optInt("attributes") and 0x10)==0) throw IOException("Le parent du fichier n'est pas un dossier")
            directoryFirst=folder.getLong("firstCluster")
            val length=folder.getLong("dataLength")
            directoryNoFatChain=folder.optBoolean("noFatChain")
            if(directoryFirst<2L || length<=0L) throw IOException("Dossier parent exFAT invalide")
            directory=volume.readDirectory(directoryFirst,length,directoryNoFatChain)
        }
        if(findEntryWithUpcase(directory,newName,upcase)!=null) throw IOException("Un fichier portant déjà le nom original existe dans le dossier")
        val item=findEntryWithUpcase(directory,oldName,upcase) ?: throw IOException("Fichier temporaire exFAT introuvable après remplacement")
        val recordOffset=item.getLong("recordOffset")
        if(recordOffset<0L || recordOffset>directory.size.toLong()-ENTRY_SIZE) throw IOException("Entry-set exFAT hors limites pendant le renommage")
        val secondaryCount=directory[recordOffset.toInt()+1].toInt() and 255
        val entrySetLength=(secondaryCount+1)*ENTRY_SIZE
        val nameUnits=newName.toCharArray()
        val filenameEntries=(nameUnits.size+14)/15
        if(secondaryCount!=filenameEntries+1 || recordOffset>directory.size.toLong()-entrySetLength) {
            throw IOException("Entry-set exFAT incompatible avec le nom original")
        }
        val entrySet=directory.copyOfRange(recordOffset.toInt(),recordOffset.toInt()+entrySetLength)
        for(index in 0 until filenameEntries) {
            val at=(2+index)*ENTRY_SIZE
            for(unit in 0 until 15) {
                val nameIndex=index*15+unit
                val value=if(nameIndex<nameUnits.size) nameUnits[nameIndex].code else 0
                entrySet[at+2+unit*2]=(value and 255).toByte()
                entrySet[at+3+unit*2]=((value ushr 8) and 255).toByte()
            }
        }
        ByteBuffer.wrap(entrySet).order(ByteOrder.LITTLE_ENDIAN).putShort(ENTRY_SIZE+4,exfatNameHash(nameUnits,upcase).toShort())
        ByteBuffer.wrap(entrySet).order(ByteOrder.LITTLE_ENDIAN).putShort(2,exfatEntrySetChecksum(entrySet).toShort())
        val segments=volume.mapRange(directoryFirst,directory.size.toLong(),directoryNoFatChain,recordOffset,entrySetLength.toLong())
        val patches=ArrayList<SourceRangePatch>()
        var covered=0
        for(segment in segments) {
            val relative=segment.logicalOffset-recordOffset
            if(relative!=covered.toLong() || segment.length<=0 || relative<0L || relative>entrySet.size.toLong()-segment.length) {
                throw IOException("Cartographie de renommage exFAT incohérente")
            }
            val expected=source.readSourceRange(segment.sourceOffset,segment.length)
            val indexed=directory.copyOfRange(segment.logicalOffset.toInt(),segment.logicalOffset.toInt()+segment.length)
            if(!expected.contentEquals(indexed)) throw IOException("Le répertoire exFAT a changé pendant le renommage")
            patches+=SourceRangePatch(segment.sourceOffset,expected,entrySet.copyOfRange(relative.toInt(),relative.toInt()+segment.length))
            covered+=segment.length
        }
        if(covered!=entrySetLength) throw IOException("Renommage exFAT incomplet")
        val dirty=markVolumeDirty(boot,sectorSize)
        try { source.writeSourceSegments(patches) }
        catch(error:Exception) {
            if(!error.message.orEmpty().contains("restauration impossible",true)) runCatching { clearVolumeDirty(dirty,null) }.onFailure(error::addSuppressed)
            throw IOException("Échec du renommage final exFAT",error)
        }
        clearVolumeDirty(dirty,null)
    }

    private fun sourceLength(uri:Uri):Long? {
        runCatching {
            app.contentResolver.openFileDescriptor(uri,"r")?.use { descriptor ->
                if(descriptor.statSize>0L) return descriptor.statSize
            }
        }
        runCatching {
            app.contentResolver.query(uri,arrayOf(OpenableColumns.SIZE),null,null,null)?.use { cursor ->
                val index=cursor.getColumnIndex(OpenableColumns.SIZE)
                if(index>=0 && cursor.moveToFirst() && !cursor.isNull(index)) {
                    val size=cursor.getLong(index)
                    if(size>0L) return size
                }
            }
        }
        return DocumentFile.fromSingleUri(app,uri)?.length()?.takeIf { it>0L }
    }

    private fun copyAddSource(uri:Uri,destination:File):Long {
        val input=app.contentResolver.openInputStream(uri) ?: throw IOException("Fichier à ajouter inaccessible")
        var length=0L
        input.use { stream ->
            destination.outputStream().buffered(256*1024).use { output ->
                val buffer=ByteArray(256*1024)
                while(true) {
                    val count=stream.read(buffer)
                    if(count<0) break
                    length=Math.addExact(length,count.toLong())
                    output.write(buffer,0,count)
                    onProgress(length,0L,"Préparation du fichier exFAT")
                }
                output.flush()
            }
        }
        return length
    }

    private fun findEntryWithUpcase(bytes:ByteArray,name:String,upcase:IntArray):JSONObject? {
        val result=NativeEngine.parseExfatDirectory(bytes)
        if(!result.startsWith("OK:")) throw IOException(result.removePrefix("ERROR: ").ifBlank { result })
        val entries=JSONObject(result.removePrefix("OK:")).getJSONArray("entries")
        val key=exfatNameKey(name,upcase)
        var match:JSONObject?=null
        for(index in 0 until entries.length()) {
            val entry=entries.getJSONObject(index)
            val candidate=entry.optString("name")
            if(candidate.isNotBlank() && exfatNameKey(candidate,upcase)==key) {
                if(match!=null) throw IOException("Chemin exFAT ambigu selon la table up-case")
                match=entry
            }
        }
        return match
    }

    private fun decodeUpcaseTable(bytes:ByteArray,expectedChecksum:Long):IntArray {
        var checksum=0
        for(byte in bytes) checksum=Integer.rotateRight(checksum,1)+(byte.toInt() and 0xff)
        if((checksum.toLong() and 0xffffffffL)!=expectedChecksum) throw IOException("Checksum de la table up-case exFAT invalide")
        val mapping=IntArray(65536)
        var position=0
        var codePoint=0
        while(position+2<=bytes.size && codePoint<65536) {
            val value=u16(bytes,position)
            position+=2
            if(value==codePoint) {
                // U+FFFF peut être une entrée d'identité normale au dernier index.
                // Le marqueur RLE 0xFFFF n'est spécial que si la valeur diffère de l'index.
                mapping[codePoint]=codePoint
                codePoint++
            } else if(value==0xffff) {
                if(position+2>bytes.size) throw IOException("Table up-case exFAT tronquée")
                val run=u16(bytes,position)
                position+=2
                if(run<=0 || run>65536-codePoint) throw IOException("Compression de la table up-case exFAT invalide")
                for(index in 0 until run) mapping[codePoint+index]=codePoint+index
                codePoint+=run
            } else {
                mapping[codePoint]=value
                codePoint++
            }
        }
        if(codePoint!=65536 || position!=bytes.size) throw IOException("Table up-case exFAT incomplète ou contenant des données superflues")
        return mapping
    }

    private fun exfatNameKey(name:String,upcase:IntArray):String = buildString(name.length) {
        for(character in name) append(upcase[character.code].toChar())
    }

    private fun exfatNameHash(units:CharArray,upcase:IntArray):Int {
        var hash=0
        for(character in units) {
            val value=upcase[character.code]
            hash=((hash ushr 1) or (hash shl 15)) and 0xffff
            hash=(hash+(value and 0xff)) and 0xffff
            hash=((hash ushr 1) or (hash shl 15)) and 0xffff
            hash=(hash+((value ushr 8) and 0xff)) and 0xffff
        }
        return hash
    }

    private fun exfatEntrySetChecksum(bytes:ByteArray):Int {
        var checksum=0
        for(index in bytes.indices) {
            if(index==2 || index==3) continue
            checksum=((checksum ushr 1) or (checksum shl 15)) and 0xffff
            checksum=(checksum+(bytes[index].toInt() and 0xff)) and 0xffff
        }
        return checksum
    }

    fun deletePath(internalPath:String):DeleteResult {
        if(partitionOffset<0L) throw IOException("Offset de partition exFAT invalide")
        val normalizedPath=internalPath.replace('\\','/').trimStart('/').lowercase(Locale.ROOT)
        // Suppression volontairement libre : l'utilisateur confirme le risque dans l'interface.
        val parts=internalPath.replace('\\','/').split('/')
        if(parts.isEmpty() || parts.any { it.isBlank() || it=="." || it==".." }) {
            throw IOException("Chemin interne exFAT invalide")
        }
        val boot=source.readSourceRange(partitionOffset,512)
        if(boot.size<512 || !boot.copyOfRange(3,11).contentEquals("EXFAT   ".toByteArray()) ||
            boot[510]!=0x55.toByte() || boot[511]!=0xAA.toByte()) {
            throw IOException("La source sélectionnée ne commence pas par un volume exFAT valide")
        }
        val sectorShift=boot[108].toInt() and 0xff
        val clusterShift=boot[109].toInt() and 0xff
        if(sectorShift !in 9..12 || clusterShift>25 ||
            (boot[110].toInt() and 0xff)!=1 ||
            !((boot[112].toInt() and 0xff)<=100 || (boot[112].toInt() and 0xff)==0xff)) {
            throw IOException("Géométrie exFAT non prise en charge (TexFAT ou métadonnées réservées)")
        }
        val sectorSize=1L shl sectorShift
        val clusterSize=sectorSize*(1L shl clusterShift)
        if(clusterSize<=0L || clusterSize>MAX_DIRECTORY_BYTES) throw IOException("Taille de cluster exFAT non prise en charge")
        val volumeLength=u64(boot,72)
        val fatOffset=u32(boot,80)
        val fatLength=u32(boot,84)
        val heapOffset=u32(boot,88)
        val clusterCount=u32(boot,92)
        val rootCluster=u32(boot,96)
        val sectorsPerCluster=1L shl clusterShift
        val fatBytesLength=Math.multiplyExact(fatLength,sectorSize)
        val fatEnd=Math.addExact(fatOffset,fatLength)
        val heapEnd=Math.addExact(heapOffset,Math.multiplyExact(clusterCount,sectorsPerCluster))
        val volumeBytes=Math.multiplyExact(volumeLength,sectorSize)
        if(fatOffset<24L || fatLength==0L || clusterCount<=0L || volumeLength<=0L ||
            rootCluster<2L || rootCluster>=clusterCount+2L || fatBytesLength>MAX_FAT_BYTES ||
            fatEnd>volumeLength || heapOffset<fatEnd || heapEnd>volumeLength ||
            fatBytesLength<Math.multiplyExact(clusterCount+2L,4L) ||
            volumeBytes<=0L || partitionOffset>source.sourceSize() ||
            volumeBytes>source.sourceSize()-partitionOffset ||
            (partitionLength!=null && (partitionLength<=0L || volumeBytes>partitionLength || partitionLength>source.sourceSize()-partitionOffset))) {
            throw IOException("Géométrie FAT/cluster exFAT invalide ou trop volumineuse")
        }
        val fatOffsetBytes=Math.addExact(partitionOffset,Math.multiplyExact(fatOffset,sectorSize))
        val fat=source.readSourceRange(fatOffsetBytes,fatBytesLength.toInt())
        if(clusterCount>Int.MAX_VALUE.toLong()) throw IOException("Volume exFAT trop grand pour le validateur Android")
        val volume=Volume(sectorSize,clusterSize,heapOffset,clusterCount,fat)
        var directoryFirst=rootCluster
        var directoryNoFatChain=false
        val rootDirectory=volume.readDirectory(rootCluster)
        val rootClusters=volume.fileClusters(rootCluster,rootDirectory.size.toLong(),false).toHashSet()
        var directory=rootDirectory
        // Load and validate the active allocation bitmap before any destructive edit.
        val bitmapInfoText=NativeEngine.parseExfatAllocationBitmap(directory,clusterCount.toInt())
        if(!bitmapInfoText.startsWith("OK:")) {
            throw IOException(bitmapInfoText.removePrefix("ERROR: ").ifBlank { bitmapInfoText })
        }
        val bitmapInfo=JSONObject(bitmapInfoText.removePrefix("OK:"))
        val bitmapFirst=bitmapInfo.getLong("firstCluster")
        val bitmapLength=bitmapInfo.getLong("dataLength")
        val expectedBitmapLength=(clusterCount+7L)/8L
        if(bitmapLength!=expectedBitmapLength || bitmapFirst<2L || bitmapFirst>=clusterCount+2L) {
            throw IOException("Métadonnées du bitmap d'allocation exFAT incohérentes")
        }
        val allocationBitmap=volume.readDirectory(bitmapFirst,bitmapLength,true)
        if(allocationBitmap.size.toLong()!=bitmapLength) {
            throw IOException("Lecture incomplète du bitmap d'allocation exFAT")
        }
        validateAllocationBitmap(allocationBitmap,clusterCount)
        ensureClustersAllocated(allocationBitmap,rootClusters+volume.fileClusters(bitmapFirst,bitmapLength,true))
        for(index in parts.indices) {
            val item=findEntry(directory,parts[index])
                ?: throw IOException("Entrée exFAT introuvable : "+parts[index])
            if(index!=parts.lastIndex) {
                if((item.optInt("attributes") and 0x10)==0) throw IOException("Un composant du chemin n'est pas un dossier")
                directoryFirst=item.getLong("firstCluster")
                val directoryLength=item.getLong("dataLength")
                directoryNoFatChain=item.optBoolean("noFatChain")
                if(directoryFirst<2L || directoryLength<=0L) throw IOException("Dossier exFAT invalide")
                directory=volume.readDirectory(directoryFirst,directoryLength,directoryNoFatChain)
                continue
            }
            val isDirectory=(item.optInt("attributes") and 0x10)!=0
            val targetFirst=item.getLong("firstCluster")
            val targetLength=item.getLong("dataLength")
            val targetNoFatChain=item.optBoolean("noFatChain")
            val targetClusters=if(targetLength>0L) volume.fileClusters(targetFirst,targetLength,targetNoFatChain) else emptyList()
            if(targetClusters.size>MAX_DELETE_CLUSTERS) {
                throw IOException("Suppression exFAT trop volumineuse pour la transaction sécurisée actuelle")
            }
            ensureClustersAllocated(allocationBitmap,targetClusters)
            val bitmapClusters=volume.fileClusters(bitmapFirst,bitmapLength,true).toHashSet()
            val parentClusters=volume.fileClusters(directoryFirst,directory.size.toLong(),directoryNoFatChain).toHashSet()
            ensureClustersAllocated(allocationBitmap,parentClusters)
            val upcaseClusters=HashSet<Long>()
            // The active up-case table is another root-level system stream.
            var systemOffset=0
            while(systemOffset+ENTRY_SIZE<=rootDirectory.size) {
                val kind=rootDirectory[systemOffset].toInt() and 0xff
                if(kind==0) break
                if(kind==0x82) {
                    val first=u32(rootDirectory,systemOffset+20)
                    val length=u64(rootDirectory,systemOffset+24)
                    if(first<2L || first>=clusterCount+2L || length<=0L) {
                        throw IOException("Entrée de table up-case exFAT invalide")
                    }
                    upcaseClusters.addAll(volume.fileClusters(first,length,true))
                }
                systemOffset+=ENTRY_SIZE
            }
            val protectedMetadataClusters=HashSet<Long>().apply {
                addAll(rootClusters)
                addAll(bitmapClusters)
                addAll(upcaseClusters)
            }
            val metadataClusterCount=rootClusters.size+bitmapClusters.size+upcaseClusters.size
            if(protectedMetadataClusters.size!=metadataClusterCount) {
                throw IOException("Les flux de métadonnées exFAT partagent des clusters")
            }
            if(directoryFirst!=rootCluster && parentClusters.any { it in protectedMetadataClusters }) {
                throw IOException("Le répertoire parent chevauche les métadonnées système exFAT")
            }
            ensureClustersAllocated(allocationBitmap,protectedMetadataClusters)
            if(targetClusters.any { it in protectedMetadataClusters || it in parentClusters }) {
                throw IOException("Suppression refusée : les clusters du fichier chevauchent des métadonnées exFAT")
            }
            if(targetClusters.isNotEmpty()) {
                assertNoOtherClusterReferences(
                    rootDirectory,rootCluster,internalPath.replace('\\','/').trim('/'),targetClusters.toHashSet(),volume
                )
            }
            val reclaimPatches=ArrayList<SourceRangePatch>()
            // Build one release mask per bitmap byte in a single pass.
            // The previous filter-inside-loop implementation was O(clusters × bitmap bytes)
            // and could stall for minutes on large files near the supported transaction limit.
            val bitmapMasks=java.util.TreeMap<Int,Int>()
            for(cluster in targetClusters) {
                val bitIndex=cluster-2L
                val byteIndex=(bitIndex/8L).toInt()
                val bitMask=1 shl (bitIndex%8L).toInt()
                bitmapMasks[byteIndex]=(bitmapMasks[byteIndex] ?: 0) or bitMask
            }
            for((byteIndex,mask) in bitmapMasks) {
                if(byteIndex !in allocationBitmap.indices) {
                    throw IOException("Index du bitmap exFAT hors limites pendant la suppression")
                }
                val expectedByte=allocationBitmap[byteIndex]
                val replacementByte=(expectedByte.toInt() and mask.inv()).toByte()
                val bitmapSegments=volume.mapRange(bitmapFirst,bitmapLength,true,byteIndex.toLong(),1L)
                if(bitmapSegments.size!=1 || bitmapSegments[0].length!=1) {
                    throw IOException("Cartographie du bitmap exFAT incohérente")
                }
                val physical=bitmapSegments[0].sourceOffset
                reclaimPatches+=SourceRangePatch(physical,byteArrayOf(expectedByte),byteArrayOf(replacementByte))
            }
            // FAT chains are cleared only for files whose NoFatChain flag is not set.
            if(!targetNoFatChain) {
                for((index,cluster) in targetClusters.withIndex()) {
                    val fatAt=Math.multiplyExact(cluster,4L)
                    if(fatAt<0L || fatAt+4L>fat.size.toLong()) throw IOException("Entrée FAT exFAT hors limites")
                    val expectedFat=fat.copyOfRange(fatAt.toInt(),fatAt.toInt()+4)
                    val value=u32(fat,fatAt.toInt())
                    val last=index==targetClusters.lastIndex
                    if(last) {
                        if(value<0xfffffff8L) throw IOException("Fin de chaîne FAT exFAT invalide pendant la libération")
                    } else if(value>=0xfffffff8L || value==0xfffffff7L || value<2L || value>=clusterCount+2L) {
                        throw IOException("Chaîne FAT exFAT incohérente pendant la libération")
                    }
                    reclaimPatches+=SourceRangePatch(
                        Math.addExact(partitionOffset,Math.addExact(Math.multiplyExact(fatOffset,sectorSize),fatAt)),
                        expectedFat,ByteArray(4)
                    )
                }
            }
            if(isDirectory) {
                val childFirst=item.getLong("firstCluster")
                val childLength=item.getLong("dataLength")
                if(childFirst<2L || childLength<=0L) throw IOException("Dossier exFAT invalide")
                val childBytes=volume.readDirectory(childFirst,childLength,item.optBoolean("noFatChain"))
                var hasActiveEntry=false
                var childOffset=0
                while(childOffset+ENTRY_SIZE<=childBytes.size) {
                    val kind=childBytes[childOffset].toInt() and 0xff
                    if(kind==0) break
                    if((kind and 0x80)!=0) {
                        hasActiveEntry=true
                        break
                    }
                    childOffset+=ENTRY_SIZE
                }
                if(hasActiveEntry) throw IOException("Seuls les dossiers exFAT réellement vides peuvent être supprimés")
            }
            val recordOffset=item.getLong("recordOffset")
            if(recordOffset<0L || recordOffset>directory.size.toLong()-ENTRY_SIZE) throw IOException("Entry-set exFAT hors limites")
            val secondaryCount=directory[recordOffset.toInt()+1].toInt() and 0xff
            val setLength=(secondaryCount+1)*ENTRY_SIZE
            if(setLength<96 || recordOffset>directory.size.toLong()-setLength) throw IOException("Entry-set exFAT incomplet")
            val inactiveSet=directory.copyOfRange(recordOffset.toInt(),recordOffset.toInt()+setLength)
            for(slot in 0 until setLength step ENTRY_SIZE) {
                inactiveSet[slot]=(inactiveSet[slot].toInt() and 0x7f).toByte()
            }
            val segments=volume.mapRange(directoryFirst,directory.size.toLong(),directoryNoFatChain,recordOffset,setLength.toLong())
            val patches=ArrayList<SourceRangePatch>(segments.size)
            var covered=0
            for(segment in segments) {
                // mapRange preserves the absolute logical offset requested (recordOffset),
                // while inactiveSet is a slice whose first byte is relative to that offset.
                val relative=segment.logicalOffset-recordOffset
                if(relative!=covered.toLong() || segment.length<=0 || relative<0L ||
                    relative>inactiveSet.size.toLong()-segment.length ||
                    segment.logicalOffset>directory.size.toLong()-segment.length) {
                    throw IOException("Cartographie de suppression exFAT incohérente")
                }
                val start=segment.logicalOffset.toInt()
                val relativeStart=relative.toInt()
                val expected=source.readSourceRange(segment.sourceOffset,segment.length)
                if(expected.size!=segment.length) throw IOException("Lecture incomplète de l'entry-set exFAT")
                val indexedBytes=directory.copyOfRange(start,start+segment.length)
                if(!expected.contentEquals(indexedBytes)) throw IOException("Le répertoire exFAT a changé depuis son inspection")
                val replacement=inactiveSet.copyOfRange(relativeStart,relativeStart+segment.length)
                patches+=SourceRangePatch(segment.sourceOffset,expected,replacement)
                covered+=segment.length
            }
            if(covered!=setLength) throw IOException("Cartographie de l'entry-set exFAT incomplète")
            val dirtyState=markVolumeDirty(boot,sectorSize)
            try {
                source.writeSourceSegments(patches+reclaimPatches)
            } catch(failure:Exception) {
                if(!failure.message.orEmpty().contains("restauration impossible",ignoreCase=true)) {
                    runCatching { clearVolumeDirty(dirtyState,null) }.onFailure { failure.addSuppressed(it) }
                }
                throw IOException("Échec de suppression directe exFAT.",failure)
            }
            val updatedAllocationBitmap=volume.readDirectory(bitmapFirst,bitmapLength,true)
            if(updatedAllocationBitmap.size.toLong()!=bitmapLength) {
                throw IOException("Relecture du bitmap exFAT incomplète après suppression")
            }
            var allocatedClusters=0L
            for(index in updatedAllocationBitmap.indices) {
                var value=updatedAllocationBitmap[index].toInt() and 0xff
                val remaining=clusterCount-index.toLong()*8L
                if(remaining<8L) value=value and ((1 shl remaining.toInt())-1)
                allocatedClusters+=Integer.bitCount(value).toLong()
            }
            val newPercent=((allocatedClusters*100L+clusterCount/2L)/clusterCount).toInt().coerceIn(0,100)
            try { clearVolumeDirty(dirtyState,newPercent) }
            catch(failure:Exception) {
                throw IOException("Suppression effectuée, mais le volume exFAT reste marqué comme modifié ; une vérification du volume est nécessaire.",failure)
            }
            return DeleteResult(internalPath,setLength,targetClusters.size.toLong())
        }
        throw IOException("Chemin exFAT non résolu")
    }

    private fun validateAllocationBitmap(bitmap:ByteArray,clusterCount:Long) {
        val expected=(clusterCount+7L)/8L
        if(clusterCount<=0L || bitmap.size.toLong()!=expected) throw IOException("Taille du bitmap d'allocation exFAT invalide")
        val usedBits=(clusterCount%8L).toInt()
        if(usedBits!=0) {
            val invalidMask=(0xff shl usedBits) and 0xff
            if((bitmap.last().toInt() and 0xff and invalidMask)!=0) {
                throw IOException("Bits hors volume définis dans le bitmap d'allocation exFAT")
            }
        }
    }

    private fun ensureClustersAllocated(bitmap:ByteArray,clusters:Collection<Long>) {
        for(cluster in clusters) {
            if(cluster<2L) throw IOException("Cluster exFAT système invalide")
            val bit=cluster-2L
            val byteIndex=(bit/8L).toInt()
            if(byteIndex !in bitmap.indices || (bitmap[byteIndex].toInt() and (1 shl (bit%8L).toInt()))==0) {
                throw IOException("Le bitmap exFAT indique qu'un cluster nécessaire est libre : $cluster")
            }
        }
    }

    /**
     * Refuse d'écrire ou de libérer des clusters encore référencés par un autre élément.
     * exFAT ne possède pas de liens physiques : toute référence concurrente indique
     * une corruption ou un chevauchement de chaînes, donc l'édition doit s'arrêter.
     */
    private fun assertNoOtherClusterReferences(
        rootDirectory:ByteArray,
        rootFirstCluster:Long,
        targetPath:String,
        targetClusters:Set<Long>,
        volume:Volume
    ) {
        val visitedDirectories=HashSet<Long>().apply { add(rootFirstCluster) }
        var inspectedEntries=0
        var inspectedClusterReferences=0L
        fun scan(directoryBytes:ByteArray,parentPath:String,depth:Int) {
            if(depth>128) throw IOException("Arborescence exFAT trop profonde pour une suppression sûre")
            val parsed=NativeEngine.parseExfatDirectory(directoryBytes)
            if(!parsed.startsWith("OK:")) throw IOException(parsed.removePrefix("ERROR: ").ifBlank { parsed })
            val entries=JSONObject(parsed.removePrefix("OK:")).getJSONArray("entries")
            for(index in 0 until entries.length()) {
                inspectedEntries++
                if(inspectedEntries>200_000) throw IOException("Arborescence exFAT trop volumineuse pour vérifier les références")
                val item=entries.getJSONObject(index)
                val name=item.optString("name")
                if(name.isBlank() || name=="." || name=="..") throw IOException("Nom d'entrée exFAT invalide pendant le contrôle des références")
                val path=if(parentPath.isEmpty()) name else "$parentPath/$name"
                if(path.equals(targetPath,ignoreCase=true)) continue
                val first=item.getLong("firstCluster")
                val length=item.getLong("dataLength")
                if(length<=0L) continue
                val isDirectory=(item.optInt("attributes") and 0x10)!=0
                val noFatChain=item.optBoolean("noFatChain")
                val clusters=volume.fileClusters(first,length,noFatChain)
                inspectedClusterReferences+=clusters.size.toLong()
                if(inspectedClusterReferences>4_000_000L) {
                    throw IOException("Volume exFAT trop volumineux pour vérifier toutes les références de clusters")
                }
                if(clusters.any { it in targetClusters }) {
                    throw IOException("Opération refusée : un autre élément exFAT référence les mêmes clusters")
                }
                if(isDirectory) {
                    if(!visitedDirectories.add(first)) throw IOException("Référence de dossier exFAT cyclique ou partagée")
                    scan(volume.readDirectory(first,length,noFatChain),path,depth+1)
                }
            }
        }
        scan(rootDirectory,"",0)
    }

    private fun findEntry(bytes: ByteArray, name: String): JSONObject? {
        val result = NativeEngine.parseExfatDirectory(bytes)
        if (!result.startsWith("OK:")) throw IOException(result.removePrefix("ERROR: ").ifBlank { result })
        val entries = JSONObject(result.removePrefix("OK:")).getJSONArray("entries")
        var match:JSONObject?=null
        for (i in 0 until entries.length()) {
            val entry = entries.getJSONObject(i)
            if (entry.optString("name").equals(name, ignoreCase = true)) {
                if(match!=null) throw IOException("Chemin exFAT ambigu : plusieurs entrées correspondent à '$name'")
                match=entry
            }
        }
        return match
    }


    private data class PhysicalSegment(val sourceOffset:Long,val length:Int,val logicalOffset:Int)

    private inner class Volume(
        private val sectorSize: Long,
        private val clusterSize: Long,
        private val heapOffset: Long,
        private val clusterCount: Long,
        private val fat: ByteArray
    ) {
        fun fileClusters(first:Long,length:Long,noFatChain:Boolean):List<Long> {
            if(length<0L) throw IOException("Taille de fichier exFAT invalide")
            if(length==0L) return emptyList()
            val needed=try { Math.addExact(length,clusterSize-1)/clusterSize }
                catch(_:ArithmeticException) { throw IOException("Nombre de clusters exFAT débordant") }
            if(needed<=0L || needed>clusterCount || needed>1_000_000L || first<2L || first>=clusterCount+2L) {
                throw IOException("Chaîne de clusters exFAT invalide")
            }
            val result=ArrayList<Long>(needed.toInt())
            val visited=HashSet<Long>()
            var current=first
            repeat(needed.toInt()) { index ->
                if(current<2L || current>=clusterCount+2L || !visited.add(current)) {
                    throw IOException("Chaîne de clusters exFAT invalide ou cyclique")
                }
                result+=current
                if(noFatChain) {
                    current++
                } else {
                    val fatAt=try { Math.multiplyExact(current,4L) }
                        catch(_:ArithmeticException) { throw IOException("Index FAT exFAT débordant") }
                    if(fatAt<0L || fatAt+4L>fat.size) throw IOException("Entrée FAT exFAT hors limites")
                    val next=u32(fat,fatAt.toInt())
                    if(index==needed.toInt()-1) {
                        if(next<0xfffffff8L) throw IOException("Chaîne FAT du fichier plus longue que DataLength")
                    } else {
                        if(next>=0xfffffff8L || next==0xfffffff7L || next<2L || next>=clusterCount+2L) {
                            throw IOException("Chaîne FAT du fichier terminée prématurément")
                        }
                        current=next
                    }
                }
            }
            return result
        }

        fun mapRange(first:Long,length:Long,noFatChain:Boolean,logicalOffset:Long,rangeLength:Long):List<PhysicalSegment> {
            if(length<=0L || logicalOffset<0L || rangeLength<=0L ||
                logicalOffset>length || rangeLength>length-logicalOffset) {
                throw IOException("Plage de répertoire exFAT invalide")
            }
            val needed=try { Math.addExact(length,clusterSize-1)/clusterSize }
                catch(_:ArithmeticException) { throw IOException("Taille de répertoire exFAT débordante") }
            val maxClusters=(MAX_DIRECTORY_BYTES+clusterSize-1)/clusterSize
            if(needed<=0L || needed>maxClusters || needed>clusterCount) throw IOException("Répertoire exFAT trop volumineux")
            val clusters=LongArray(needed.toInt())
            val visited=HashSet<Long>()
            var current=first
            for(index in 0 until needed.toInt()) {
                if(current<2L || current>=clusterCount+2L || !visited.add(current)) {
                    throw IOException("Chaîne de clusters exFAT invalide ou cyclique")
                }
                clusters[index]=current
                if(noFatChain) {
                    current++
                    continue
                }
                val fatAt=try { Math.multiplyExact(current,4L) }
                    catch(_:ArithmeticException) { throw IOException("Index FAT exFAT débordant") }
                if(fatAt<0L || fatAt+4L>fat.size.toLong()) throw IOException("Entrée FAT exFAT hors limites")
                val next=u32(fat,fatAt.toInt())
                if(index.toLong()==needed-1L) {
                    if(next<0xfffffff8L) throw IOException("Chaîne FAT du répertoire plus longue que DataLength")
                } else {
                    if(next>=0xfffffff8L || next==0xfffffff7L || next<2L || next>=clusterCount+2L) {
                        throw IOException("Chaîne FAT du répertoire terminée prématurément")
                    }
                    current=next
                }
            }
            val end=try { Math.addExact(logicalOffset,rangeLength) }
                catch(_:ArithmeticException) { throw IOException("Fin de plage exFAT débordante") }
            val result=ArrayList<PhysicalSegment>()
            var logical=logicalOffset
            while(logical<end) {
                val clusterIndex=(logical/clusterSize).toInt()
                val within=logical%clusterSize
                val cluster=clusters.getOrNull(clusterIndex) ?: throw IOException("Cluster de répertoire exFAT absent")
                val sector=try { Math.addExact(heapOffset,Math.multiplyExact(cluster-2L,clusterSize/sectorSize)) }
                    catch(_:ArithmeticException) { throw IOException("Offset de cluster exFAT débordant") }
                val offset=try {
                    Math.addExact(partitionOffset,Math.addExact(Math.multiplyExact(sector,sectorSize),within))
                } catch(_:ArithmeticException) { throw IOException("Offset source exFAT débordant") }
                val chunk=minOf(clusterSize-within,end-logical).toInt()
                val sourceSize=source.sourceSize()
                if(offset<0L || offset>sourceSize || chunk.toLong()>sourceSize-offset) throw IOException("Plage source exFAT hors limites")
                result+=PhysicalSegment(offset,chunk,logical.toInt())
                logical=Math.addExact(logical,chunk.toLong())
            }
            return result
        }

        fun readDirectory(first: Long, length: Long = 0L, noFatChain: Boolean = false): ByteArray {
            val needed = try {
                if (length > 0) Math.addExact(length, clusterSize - 1) / clusterSize
                else MAX_DIRECTORY_BYTES / clusterSize
            } catch (_: ArithmeticException) {
                throw IOException("Taille de répertoire exFAT débordante")
            }
            if (needed <= 0 || needed > MAX_DIRECTORY_BYTES / clusterSize) throw IOException("Répertoire exFAT trop volumineux")
            val out = java.io.ByteArrayOutputStream()
            var cluster = first
            val visited = HashSet<Long>()
            var index = 0L
            var reachedEndOfChain = false
            while (index < needed) {
                if (cluster < 2 || cluster >= clusterCount + 2 || !visited.add(cluster)) {
                    throw IOException("Chaîne de clusters exFAT invalide ou cyclique")
                }
                val sector = try {
                    Math.addExact(heapOffset, Math.multiplyExact(cluster - 2, clusterSize / sectorSize))
                } catch (_: ArithmeticException) {
                    throw IOException("Offset de cluster exFAT débordant")
                }
                val offset = try {
                    Math.addExact(partitionOffset, Math.multiplyExact(sector, sectorSize))
                } catch (_: ArithmeticException) {
                    throw IOException("Offset source exFAT débordant")
                }
                val chunk = source.readSourceRange(offset, clusterSize.toInt())
                out.write(chunk)
                index++

                if (noFatChain) {
                    if (index < needed) cluster++
                    continue
                }

                val fatAt = try { Math.multiplyExact(cluster, 4L) }
                    catch (_: ArithmeticException) { throw IOException("Index FAT exFAT débordant") }
                if (fatAt < 0 || fatAt + 4 > fat.size) throw IOException("Entrée FAT exFAT hors limites")
                val next = u32(fat, fatAt.toInt())
                val isEnd = next >= 0xfffffff8L
                if (length == 0L && isEnd) {
                    reachedEndOfChain = true
                    break
                }
                if (index == needed) {
                    if (!isEnd) throw IOException("Chaîne FAT du répertoire plus longue que DataLength")
                    reachedEndOfChain = true
                    break
                }
                if (isEnd || next == 0xfffffff7L || next < 2 || next >= clusterCount + 2) {
                    throw IOException("Chaîne FAT du répertoire invalide ou terminée prématurément")
                }
                cluster = next
            }
            if (length == 0L && !reachedEndOfChain) {
                throw IOException("Répertoire exFAT supérieur à la limite de lecture autorisée")
            }
            val all = out.toByteArray()
            return if (length > 0) all.copyOf(length.coerceAtMost(all.size.toLong()).toInt()) else all
        }
    }

    private fun u16(bytes:ByteArray,offset:Int):Int =
        ByteBuffer.wrap(bytes,offset,2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xffff

    private fun u32(bytes: ByteArray, offset: Int): Long =
        ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffffffffL

    private fun u64(bytes: ByteArray, offset: Int): Long =
        ByteBuffer.wrap(bytes, offset, 8).order(ByteOrder.LITTLE_ENDIAN).long

    private companion object {
        const val ENTRY_SIZE = 32
        const val MAX_DELETE_CLUSTERS = 100_000
        const val MAX_UPCASE_BYTES = 4L * 1024 * 1024
        const val MAX_TRANSACTION_BYTES = 32L * 1024 * 1024
        const val MAX_FAT_BYTES = 64L * 1024 * 1024
        const val MAX_DIRECTORY_BYTES = 32L * 1024 * 1024
    }
}
