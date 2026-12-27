package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CodingErrorAction
import java.util.Locale

/**
 * Opérations directes sur la table externe du PKG source sélectionné :
 * ajout dans des zones préallouées nulles, remplacement à taille identique/réduction/croissance
 * dans un espace adjacent vérifié nul, et suppression d'une entrée ordinaire de l'index.
 *
 * Aucun fichier PKG temporaire n'est créé. Une suppression laisse les octets du payload
 * orphelins dans le conteneur ; signatures et empreintes ne sont pas recalculées.
 */
internal class PkgInPlaceEditor(
    context: Context,
    sourceUri: Uri,
    onProgress: (doneBytes: Long, totalBytes: Long, stage: String) -> Unit = { _, _, _ -> }
) {
    private val app = context.applicationContext
    private val sourceUri = sourceUri
    private val source = SafWritableSourceAdapter(app, sourceUri, onProgress)

    private data class PkgContainerLayout(val baseOffset: Long, val containerSize: Long, val header: ByteArray)

    // PS4 packages begin with CNT. A finalized PS5 package begins with FIH and
    // embeds its CNT metadata container at the little-endian offset stored in FIH.
    private fun locateContainerLayout(): PkgContainerLayout {
        val fileSize = source.sourceSize()
        if (fileSize < PKG_HEADER_SIZE) throw IOException("PKG incomplet")
        val firstHeader = source.readSourceRange(0L, PKG_HEADER_SIZE)
        val magic = ByteBuffer.wrap(firstHeader).order(ByteOrder.BIG_ENDIAN).getInt(0)
        if (magic == PKG_MAGIC) {
            // PS4 CNT: bit 31 of the package type marks official/retail packages.
            // Never allow the direct editor to write to retail content, regardless
            // of the file extension or which UI entry point invoked this editor.
            val packageType = ByteBuffer.wrap(firstHeader).order(ByteOrder.BIG_ENDIAN).getInt(0x04)
            if (EditorFormatSupport.isOfficialPs4Package(packageType)) {
                throw IOException("PKG retail officiel détecté : modification directe interdite. Seuls les FPKG fake sont modifiables.")
            }
            return PkgContainerLayout(0L, fileSize, firstHeader)
        }
        if (magic == LIH_MAGIC) throw IOException("Package PS5 LIH détecté : son conteneur doit être décodé par le moteur LIH dédié.")
        if (magic != FIH_MAGIC) throw IOException(invalidPkgHeaderMessage(magic))
        // PS5 FIH classification is stored in the FIH header itself. The
        // official marker must be rejected before even locating its CNT region.
        if (firstHeader.size > 5 && EditorFormatSupport.isOfficialPs5Fih(firstHeader[5].toInt())) {
            throw IOException("PKG PS5 retail officiel détecté : modification directe interdite. Seuls les FPKG fake sont modifiables.")
        }

        val fih = ByteBuffer.wrap(firstHeader).order(ByteOrder.LITTLE_ENDIAN)
        val cntOffset = fih.getLong(FIH_CNT_OFFSET_FIELD)
        val cntSize = fih.getLong(FIH_CNT_SIZE_FIELD)
        if (cntOffset < FIH_HEADER_SIZE.toLong() || cntSize < PKG_HEADER_SIZE.toLong() ||
            cntOffset > fileSize || cntSize > fileSize - cntOffset) {
            throw IOException("En-tête FIH PS5 invalide : segment CNT hors des limites du package")
        }
        val cntHeader = source.readSourceRange(cntOffset, PKG_HEADER_SIZE)
        val cntMagic = ByteBuffer.wrap(cntHeader).order(ByteOrder.BIG_ENDIAN).getInt(0)
        if (cntMagic != PKG_MAGIC) {
            throw IOException("Conteneur CNT intégré au package PS5 invalide : magic 0x"+
                String.format(Locale.ROOT,"%08X",cntMagic))
        }
        val cntType = ByteBuffer.wrap(cntHeader).order(ByteOrder.BIG_ENDIAN).getInt(0x04)
        if (EditorFormatSupport.isOfficialPs4Package(cntType)) {
            throw IOException("Conteneur CNT PS5 retail officiel détecté : modification directe interdite.")
        }
        return PkgContainerLayout(cntOffset, cntSize, cntHeader)
    }

    data class ReplaceResult(
        val entryId: Int,
        val offset: Long,
        val length: Int,
        val signatureInvalidated: Boolean,
        val integrityDigestsUpdated: Boolean
    )

    fun replaceEntryByName(
        internalPath: String,
        replacementUri: Uri,
        allowIntegrityInvalidation: Boolean = false
    ): ReplaceResult {
        val layout = locateContainerLayout()
        val size = layout.containerSize
        val base = layout.baseOffset
        val header = layout.header
        val headerView = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
        val count = headerView.getInt(0x10)
        val tableOffset = headerView.getInt(0x18).toLong() and 0xFFFF_FFFFL
        if (count < 0 || count > MAX_ENTRY_COUNT) throw IOException("Nombre d'entrées PKG invalide")
        val tableLength = count.toLong() * ENTRY_SIZE
        if (tableLength > MAX_TABLE_BYTES || tableOffset < MIN_CNT_TABLE_OFFSET ||
            tableOffset > size || tableLength > size - tableOffset) {
            throw IOException("Table PKG invalide")
        }
        val table = source.readSourceRange(Math.addExact(base,tableOffset), tableLength.toInt())
        val tableView = ByteBuffer.wrap(table).order(ByteOrder.BIG_ENDIAN)
        var namesOffset = -1L
        var namesLength = -1L
        for (i in 0 until count) {
            val record = i * ENTRY_SIZE
            if (tableView.getInt(record) == 0x200) {
                namesOffset = tableView.getInt(record + 16).toLong() and 0xFFFF_FFFFL
                namesLength = tableView.getInt(record + 20).toLong() and 0xFFFF_FFFFL
                break
            }
        }
        if (namesOffset < PKG_HEADER_SIZE.toLong() || namesLength <= 0L || namesLength > MAX_METADATA_BYTES ||
            namesOffset > size || namesLength > size - namesOffset) {
            throw IOException("Table des noms PKG absente ou invalide")
        }
        val names = source.readSourceRange(Math.addExact(base,namesOffset), namesLength.toInt())
        var matchingEntryId: Int? = null
        for (i in 0 until count) {
            val record = i * ENTRY_SIZE
            val id = tableView.getInt(record)
            val nameOffset = tableView.getInt(record + 4).toLong() and 0xFFFF_FFFFL
            if (nameOffset == 0L || id == 0x1 || id == 0x10 || id == 0x20 ||
                id == 0x80 || id == 0x100 || id == 0x200) continue
            if (nameOffset >= names.size.toLong()) continue
            var end = nameOffset.toInt()
            while (end < names.size && names[end].toInt() != 0) end++
            if (end == names.size) continue
            val name = try {
                Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(names, nameOffset.toInt(), end - nameOffset.toInt())).toString()
            } catch (_: Exception) {
                throw IOException("Nom UTF-8 invalide dans la table des noms PKG")
            }
            if (name == internalPath) {
                if (matchingEntryId != null) throw IOException("Chemin PKG ambigu : plusieurs entrées portent ce nom")
                matchingEntryId = id
            }
        }
        val entryId = matchingEntryId ?: throw IOException("Chemin « $internalPath » absent de la table CNT externe ; le PFS interne du PKG n’est pas modifié par cet éditeur.")
        return replaceExistingEntry(entryId, replacementUri, allowIntegrityInvalidation, layout)
    }


    data class AddResult(val entryId:Int,val offset:Long,val length:Int,val newEntryCount:Int)

    /**
     * Adds one ordinary entry without resizing or copying the selected PKG.
     * It succeeds only when the source already contains zero-filled room for the
     * extra index record, name string, and payload. Otherwise it fails unchanged.
     */
    fun addEntry(internalPath:String,replacementUri:Uri,allowIntegrityInvalidation:Boolean=false):AddResult {
        if(!allowIntegrityInvalidation) throw IOException("L'ajout invalide les signatures et empreintes PKG ; confirmation experte requise")
        if(internalPath.startsWith('/') || internalPath.startsWith('\\')) throw IOException("Chemin interne PKG absolu interdit")
        val normalized=internalPath.replace('\\','/')
        if(normalized.isBlank() || normalized.length>1024 || normalized.any { it.code<32 } ||
            normalized.split('/').any { it.isBlank() || it=="." || it==".." }) {
            throw IOException("Chemin interne PKG invalide")
        }
        val replacement=readReplacement(replacementUri)
        val layout=locateContainerLayout()
        val size=layout.containerSize
        val base=layout.baseOffset
        val header=layout.header
        val headerView=ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
        val count=headerView.getInt(0x10)
        val tableOffset=headerView.getInt(0x18).toLong() and 0xFFFF_FFFFL
        if(count<=0 || count>=MAX_ENTRY_COUNT) throw IOException("Nombre d'entrées PKG invalide pour un ajout")
        val tableLength=Math.multiplyExact(count.toLong(),ENTRY_SIZE.toLong())
        if(tableLength>MAX_TABLE_BYTES || tableOffset<MIN_CNT_TABLE_OFFSET ||
            tableOffset>size || tableLength>size-tableOffset) {
            throw IOException("Table PKG invalide ou trop volumineuse")
        }
        val expandedTableLength=Math.addExact(tableLength,ENTRY_SIZE.toLong())
        val tableEnd=Math.addExact(tableOffset,expandedTableLength)
        if(tableEnd>size || expandedTableLength>MAX_TABLE_BYTES) {
            throw IOException("Aucun emplacement préalloué après la table PKG ; la source ne sera pas redimensionnée")
        }
        val table=source.readSourceRange(Math.addExact(base,tableOffset),tableLength.toInt())
        val extendedTable=source.readSourceRange(Math.addExact(base,tableOffset),expandedTableLength.toInt())
        val emptySlot=extendedTable.copyOfRange(tableLength.toInt(),expandedTableLength.toInt())
        if(emptySlot.any { it!=0.toByte() }) {
            throw IOException("Aucun emplacement d'index PKG nul après la table ; ajout refusé sans déplacement")
        }
        val view=ByteBuffer.wrap(table).order(ByteOrder.BIG_ENDIAN)
        val seenIds=HashSet<Int>(count)
        val payloadRanges=ArrayList<Triple<Long,Long,Int>>()
        var namesIndex=-1
        var namesOffset=-1L
        var namesLength=-1L
        for(index in 0 until count) {
            val record=index*ENTRY_SIZE
            val id=view.getInt(record)
            if(!seenIds.add(id)) throw IOException("Identifiant PKG dupliqué : conteneur incohérent")
            val offset=view.getInt(record+16).toLong() and 0xFFFF_FFFFL
            val storedLength=view.getInt(record+20).toLong() and 0xFFFF_FFFFL
            if(storedLength>0L) {
                val end=Math.addExact(offset,storedLength)
                if(offset<PKG_HEADER_SIZE || end>size ||
                    (offset<tableOffset+tableLength && end>tableOffset)) {
                    throw IOException("Une entrée PKG pointe hors du conteneur ou chevauche sa table")
                }
                payloadRanges+=Triple(offset,end,id)
            }
            if(id==0x200) {
                if(namesIndex>=0) throw IOException("Plusieurs tables de noms PKG actives")
                namesIndex=index
                namesOffset=offset
                namesLength=storedLength
            }
        }
        if(namesIndex<0 || namesLength<=0L || namesLength>MAX_METADATA_BYTES ||
            namesOffset<PKG_HEADER_SIZE || namesOffset>size || namesLength>size-namesOffset) {
            throw IOException("Table des noms PKG absente ou invalide")
        }
        val nameBytes=normalized.toByteArray(Charsets.UTF_8)+byteArrayOf(0)
        if(nameBytes.size>4096 || namesLength+nameBytes.size>MAX_METADATA_BYTES ||
            namesLength+nameBytes.size>0xFFFF_FFFFL) {
            throw IOException("Nom PKG trop volumineux pour la table existante")
        }
        val names=source.readSourceRange(Math.addExact(base,namesOffset),namesLength.toInt())
        for(index in 0 until count) {
            val record=index*ENTRY_SIZE
            val nameOffset=view.getInt(record+4).toLong() and 0xFFFF_FFFFL
            if(nameOffset==0L || index==namesIndex) continue
            if(nameOffset>=names.size.toLong()) throw IOException("Offset de nom PKG hors de la table")
            var end=nameOffset.toInt()
            while(end<names.size && names[end].toInt()!=0) end++
            if(end==names.size) throw IOException("Chaîne de nom PKG non terminée")
            val existing=try {
                Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(names,nameOffset.toInt(),end-nameOffset.toInt())).toString()
            } catch(_:Exception) { throw IOException("Nom UTF-8 invalide dans la table PKG") }
            if(existing==normalized) throw IOException("Une entrée PKG porte déjà ce chemin")
        }
        val namesEnd=Math.addExact(namesOffset,Math.addExact(namesLength,nameBytes.size.toLong()))
        val nameAppendOffset=Math.addExact(namesOffset,namesLength)
        if(namesEnd>size) throw IOException("La table des noms PKG ne possède pas assez d'espace préalloué")
        val nameGap=source.readSourceRange(Math.addExact(base,nameAppendOffset),nameBytes.size)
        if(nameGap.any { it!=0.toByte() }) {
            throw IOException("La table des noms PKG ne possède pas de zone nulle contiguë pour ce nom")
        }
        val newNamesRange=namesOffset to namesEnd
        val expandedTableRange=tableOffset to tableEnd
        val occupied=ArrayList<Pair<Long,Long>>()
        occupied+=0L to PKG_HEADER_SIZE.toLong()
        occupied+=expandedTableRange
        for((start,end,id) in payloadRanges) {
            val range=if(id==0x200) newNamesRange else start to end
            if(range.first<tableEnd && range.second>tableOffset) {
                throw IOException("L'extension de la table PKG chevauche un payload existant")
            }
            if(id!=0x200 && range.first<namesEnd && range.second>nameAppendOffset) {
                throw IOException("L'extension de la table des noms PKG chevauche un payload existant")
            }
            occupied+=range
        }
        occupied.sortBy { it.first }
        for(index in 1 until occupied.size) {
            if(occupied[index].first<occupied[index-1].second) {
                throw IOException("Plages PKG existantes chevauchantes ; ajout refusé")
            }
        }
        val required=replacement.size.toLong()
        var scanBudget=0L
        fun findZeroRun(start:Long,end:Long):Long? {
            var runStart=-1L
            var runLength=0L
            var cursor=start
            while(cursor<end) {
                val chunkLength=minOf(256L*1024L,end-cursor).toInt()
                scanBudget=Math.addExact(scanBudget,chunkLength.toLong())
                if(scanBudget>MAX_ADD_SCAN_BYTES) throw IOException("Recherche d'espace libre PKG limitée à 256 Mio ; aucune écriture effectuée")
                val bytes=source.readSourceRange(Math.addExact(base,cursor),chunkLength)
                for(index in bytes.indices) {
                    if(bytes[index]==0.toByte()) {
                        if(runLength==0L) runStart=cursor+index
                        runLength++
                        val aligned=(runStart+15L) and -16L
                        if(aligned+required<=cursor+index+1L) return aligned
                    } else {
                        runStart=-1L
                        runLength=0L
                    }
                }
                cursor+=chunkLength
            }
            return null
        }
        var dataOffset:Long?=null
        var cursor=PKG_HEADER_SIZE.toLong()
        for((rangeStart,rangeEnd) in occupied) {
            if(rangeStart>cursor && rangeStart-cursor>=required) {
                dataOffset=findZeroRun(cursor,rangeStart)
                if(dataOffset!=null) break
            }
            cursor=maxOf(cursor,rangeEnd)
        }
        if(dataOffset==null && size>cursor && size-cursor>=required) dataOffset=findZeroRun(cursor,size)
        val allocatedOffset=dataOffset ?: throw IOException("Aucun espace libre contigu entièrement nul trouvé dans le PKG ; source inchangée")
        if(allocatedOffset>0xFFFF_FFFFL || replacement.size.toLong()>0xFFFF_FFFFL ||
            allocatedOffset>size || required>size-allocatedOffset) {
            throw IOException("Offset ou taille du nouveau payload PKG hors limites 32 bits")
        }
        val newId=(1..MAX_ENTRY_COUNT).firstOrNull { it !in seenIds && it !in setOf(0x1,0x10,0x20,0x80,0x100,0x200) }
            ?: throw IOException("Aucun identifiant libre dans la table PKG")
        val updatedTable=extendedTable.copyOf()
        val updated=ByteBuffer.wrap(updatedTable).order(ByteOrder.BIG_ENDIAN)
        val newRecord=count*ENTRY_SIZE
        updated.putInt(newRecord,newId)
        updated.putInt(newRecord+4,namesLength.toInt())
        updated.putInt(newRecord+8,0)
        updated.putInt(newRecord+12,0)
        updated.putInt(newRecord+16,allocatedOffset.toInt())
        updated.putInt(newRecord+20,replacement.size)
        updated.putInt(namesIndex*ENTRY_SIZE+20,(namesLength+nameBytes.size).toInt())
        val updatedHeader=header.copyOf()
        ByteBuffer.wrap(updatedHeader).order(ByteOrder.BIG_ENDIAN).putInt(0x10,count+1)
        val transactionBytes=Math.addExact(required,Math.addExact(nameBytes.size.toLong(),
            Math.addExact(expandedTableLength,PKG_HEADER_SIZE.toLong())))
        if(transactionBytes>MAX_TRANSACTION_BYTES) {
            throw IOException("Ajout PKG trop volumineux pour une transaction directe sécurisée")
        }
        val expectedData=source.readSourceRange(Math.addExact(base,allocatedOffset),replacement.size)
        if(expectedData.any { it!=0.toByte() }) throw IOException("L'espace de payload PKG a changé depuis sa sélection")
        source.writeSourceSegments(listOf(
            SourceRangePatch(Math.addExact(base,allocatedOffset),expectedData,replacement),
            SourceRangePatch(Math.addExact(base,nameAppendOffset),nameGap,nameBytes),
            SourceRangePatch(Math.addExact(base,tableOffset),extendedTable,updatedTable),
            SourceRangePatch(base,header,updatedHeader)
        ))
        return AddResult(newId,Math.addExact(base,allocatedOffset),replacement.size,count+1)
    }

    data class DeleteResult(val entryId:Int,val newEntryCount:Int,val tableBytesWritten:Int,val signatureInvalidated:Boolean,val payloadReclaimed:Boolean)

    fun deleteEntryByName(
        internalPath:String,
        allowIntegrityInvalidation:Boolean=false,
        expectedSize:Long=-1L
    ):DeleteResult {
        val normalizedPath=internalPath.replace('\\','/').trimStart('/')
        val layout=locateContainerLayout()
        val size=layout.containerSize
        val base=layout.baseOffset
        val header=layout.header
        val view=ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
        val count=view.getInt(0x10)
        val tableOffset=view.getInt(0x18).toLong() and 0xFFFF_FFFFL
        if(count<=1 || count>MAX_ENTRY_COUNT) throw IOException("Nombre d'entrées PKG invalide pour une suppression")
        val tableLength=count.toLong()*ENTRY_SIZE
        if(tableLength>MAX_DELETE_TABLE_BYTES || tableOffset<MIN_CNT_TABLE_OFFSET ||
            tableOffset>size || tableLength>size-tableOffset ||
            tableLength+PKG_HEADER_SIZE>MAX_TRANSACTION_BYTES) {
            throw IOException("Table PKG trop volumineuse ou invalide pour une suppression")
        }
        val table=source.readSourceRange(Math.addExact(base,tableOffset),tableLength.toInt())
        val tableView=ByteBuffer.wrap(table).order(ByteOrder.BIG_ENDIAN)

        // La table des noms n'est qu'une méthode de résolution. Si elle est absente
        // ou endommagée, on retrouve l'entrée affichée grâce à sa taille physique
        // remontée par l'arborescence Dump Forge.
        var matchingIndex=-1
        var matchingEntryId:Int?=null
        var namesOffset=-1L
        var namesLength=-1L
        for(i in 0 until count) {
            val record=i*ENTRY_SIZE
            if(tableView.getInt(record)==0x200) {
                namesOffset=tableView.getInt(record+16).toLong() and 0xFFFF_FFFFL
                namesLength=tableView.getInt(record+20).toLong() and 0xFFFF_FFFFL
                break
            }
        }
        val namesValid=namesOffset>=PKG_HEADER_SIZE.toLong() && namesLength>0L && namesLength<=MAX_METADATA_BYTES &&
            namesOffset<=size && namesLength<=size-namesOffset
        if(namesValid) {
            val names=source.readSourceRange(Math.addExact(base,namesOffset),namesLength.toInt())
            for(i in 0 until count) {
                val record=i*ENTRY_SIZE
                val id=tableView.getInt(record)
                val nameOffset=tableView.getInt(record+4).toLong() and 0xFFFF_FFFFL
                if(nameOffset==0L || id==0x1 || id==0x10 || id==0x20 || id==0x80 || id==0x100 || id==0x200) continue
                if(nameOffset>=names.size.toLong()) continue
                var end=nameOffset.toInt()
                while(end<names.size && names[end].toInt()!=0) end++
                if(end==names.size) continue
                val name=runCatching {
                    Charsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(names,nameOffset.toInt(),end-nameOffset.toInt())).toString()
                }.getOrNull() ?: continue
                if(name==normalizedPath || name==internalPath) {
                    if(matchingEntryId!=null) throw IOException("Plusieurs entrées PKG correspondent à ce chemin")
                    matchingEntryId=id
                    matchingIndex=i
                }
            }
        }
        if(matchingEntryId==null && normalizedPath.substringAfterLast('/').equals("eboot.bin",true)) {
            throw IOException("eboot.bin se trouve dans le système de fichiers interne du jeu, pas dans la table CNT externe modifiable ici. Aucune autre entrée de même taille ne sera supprimée à sa place.")
        }
        // Ne jamais supprimer une entrée externe sur la seule base de sa taille :
        // le fichier sélectionné peut appartenir au PFS interne du jeu.
        val entryId=matchingEntryId ?: throw IOException(
            if(!namesValid) "Table des noms CNT absente/invalide ; aucune entrée externe exacte n'a pu être identifiée pour « $normalizedPath »."
            else "Chemin « $normalizedPath » absent de la table CNT externe. Il peut appartenir au système de fichiers interne chiffré ; aucune entrée de même taille ne sera choisie."
        )
        val plan=NativeEngine.planPkgDelete(header,table,size,entryId)
        if(!plan.startsWith("OK:")) throw IOException(plan.removePrefix("ERROR: ").ifBlank { plan })
        val json=JSONObject(plan.removePrefix("OK:"))
        val plannedIndex=json.getInt("entryIndex")
        val plannedTableOffset=json.getLong("tableOffset")
        val plannedTableLength=json.getLong("tableLength")
        val newCount=json.getInt("newEntryCount")
        if(plannedIndex!=matchingIndex || plannedTableOffset!=tableOffset ||
            plannedTableLength!=tableLength || newCount!=count-1) {
            throw IOException("Plan de suppression PKG incohérent")
        }
        val newTable=table.copyOf()
        val sourceIndex=(matchingIndex+1)*ENTRY_SIZE
        val destinationIndex=matchingIndex*ENTRY_SIZE
        val remaining=(count-matchingIndex-1)*ENTRY_SIZE
        if(remaining>0) System.arraycopy(table,sourceIndex,newTable,destinationIndex,remaining)
        java.util.Arrays.fill(newTable,newTable.size-ENTRY_SIZE, newTable.size,0.toByte())
        val newHeader=header.copyOf()
        ByteBuffer.wrap(newHeader).order(ByteOrder.BIG_ENDIAN).putInt(0x10,newCount)
        source.writeSourceSegments(listOf(
            SourceRangePatch(base,header,newHeader),
            SourceRangePatch(Math.addExact(base,tableOffset),table,newTable)
        ))
        return DeleteResult(entryId,newCount,newTable.size,true,false)
    }

    fun replaceExistingEntry(entryId: Int, replacementUri: Uri, allowIntegrityInvalidation: Boolean = false): ReplaceResult =
        replaceExistingEntry(entryId, replacementUri, allowIntegrityInvalidation, locateContainerLayout())

    private fun replaceExistingEntry(
        entryId: Int,
        replacementUri: Uri,
        allowIntegrityInvalidation: Boolean,
        layout: PkgContainerLayout
    ): ReplaceResult {
        val sourceSize = layout.containerSize
        val base = layout.baseOffset
        val header = layout.header
        val view = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
        val entryCount = view.getInt(0x10)
        val tableOffset = view.getInt(0x18).toLong() and 0xFFFF_FFFFL
        if (entryCount < 0 || entryCount > MAX_ENTRY_COUNT) {
            throw IOException("Nombre d'entrées PKG invalide")
        }
        val tableLength = entryCount.toLong() * ENTRY_SIZE
        if (tableLength > MAX_WRITE_BYTES || tableOffset < MIN_CNT_TABLE_OFFSET ||
            tableOffset > sourceSize || tableLength > sourceSize - tableOffset) {
            throw IOException("Table des entrées PKG invalide ou trop volumineuse")
        }
        val table = source.readSourceRange(Math.addExact(base,tableOffset), tableLength.toInt())
        val replacement = readReplacement(replacementUri)

        if (!allowIntegrityInvalidation) {
            throw IOException("Attention : ce remplacement invalide les empreintes PKG et la signature. Confirme explicitement cette opération pour continuer.")
        }
        if (entryId == 0x1 || entryId == 0x10 || entryId == 0x20 ||
            entryId == 0x80 || entryId == 0x100 || entryId == 0x200) {
            throw IOException("Une entrée de métadonnées PKG protégée ne peut pas être remplacée comme un fichier ordinaire")
        }
        val tableView = ByteBuffer.wrap(table).order(ByteOrder.BIG_ENDIAN)
        val ranges = ArrayList<Pair<Long, Long>>()
        val seenIds = HashSet<Int>(entryCount)
        var selectedRecord = -1
        var selectedOffset = -1L
        var selectedSize = -1L
        for (index in 0 until entryCount) {
            val record = index * ENTRY_SIZE
            val id = tableView.getInt(record)
            if (!seenIds.add(id)) throw IOException("Identifiant PKG dupliqué : conteneur incohérent")
            val flags1 = tableView.getInt(record + 8)
            val flags2 = tableView.getInt(record + 12)
            val offset = tableView.getInt(record + 16).toLong() and 0xFFFF_FFFFL
            val storedSize = tableView.getInt(record + 20).toLong() and 0xFFFF_FFFFL
            if (storedSize > 0L) {
                val end = try { Math.addExact(offset, storedSize) }
                    catch (_: ArithmeticException) { throw IOException("Plage d'entrée PKG débordante") }
                if (offset < PKG_HEADER_SIZE || end > sourceSize ||
                    (offset < tableOffset + tableLength && end > tableOffset)) {
                    throw IOException("Une entrée PKG pointe hors du conteneur ou chevauche sa table")
                }
                ranges += offset to end
            }
            if (id == entryId) {
                if (selectedRecord >= 0) throw IOException("Identifiant PKG dupliqué : modification refusée")
                if (flags1 != 0 || flags2 != 0) throw IOException("Flags PKG nécessitant un déchiffrement non pris en charge")
                selectedRecord = record
                selectedOffset = offset
                selectedSize = storedSize
            }
        }
        if (selectedRecord < 0) throw IOException("Entrée PKG introuvable")
        if (selectedSize <= 0L || replacement.size.toLong() > 0xFFFF_FFFFL) {
            throw IOException("Le remplacement PKG doit être non vide et sa taille doit tenir sur 32 bits")
        }
        ranges.sortBy { it.first }
        for (i in 1 until ranges.size) {
            if (ranges[i].first < ranges[i - 1].second) {
                throw IOException("Les plages de données PKG se chevauchent ; écriture refusée")
            }
        }

        // Une croissance n'est autorisée que dans un espace libre contigu dont chaque octet
        // est nul. Cela évite d'écraser une autre entrée ou des données non indexées.
        val replacementEnd = try { Math.addExact(selectedOffset, replacement.size.toLong()) }
            catch (_: ArithmeticException) { throw IOException("Fin du remplacement PKG débordante") }
        val selectedEnd = try { Math.addExact(selectedOffset, selectedSize) }
            catch (_: ArithmeticException) { throw IOException("Fin de l'entrée PKG débordante") }
        if (replacement.size.toLong() > selectedSize) {
            val nextEntryStart = ranges.firstOrNull { it.first >= selectedEnd }?.first ?: sourceSize
            val tableEnd = try { Math.addExact(tableOffset, tableLength) }
                catch (_: ArithmeticException) { throw IOException("Fin de table PKG débordante") }
            if (replacementEnd > nextEntryStart ||
                (selectedOffset < tableEnd && replacementEnd > tableOffset)) {
                throw IOException("Croissance PKG refusée : l'espace adjacent est occupé par une autre entrée ou la table")
            }
            val growthLength = replacement.size.toLong() - selectedSize
            if (growthLength > MAX_WRITE_BYTES.toLong()) throw IOException("Espace de croissance PKG trop volumineux")
            val gap = source.readSourceRange(Math.addExact(base,selectedEnd), growthLength.toInt())
            if (gap.any { it != 0.toByte() }) {
                throw IOException("Croissance PKG refusée : l'espace libre adjacent n'est pas entièrement nul")
            }
        }
        val transactionBytes=try {
            Math.addExact(replacement.size.toLong(),Math.addExact(tableLength,PKG_HEADER_SIZE.toLong()))
        } catch(_:ArithmeticException) { throw IOException("Taille de transaction PKG débordante") }
        if(transactionBytes>MAX_TRANSACTION_BYTES) {
            throw IOException("Remplacement et table PKG trop volumineux pour une transaction directe sécurisée")
        }
        val expectedPayload=source.readSourceRange(Math.addExact(base,selectedOffset),replacement.size)
        if(expectedPayload.size!=replacement.size) throw IOException("Lecture PKG incomplète avant remplacement")
        val updatedTable=table.copyOf()
        ByteBuffer.wrap(updatedTable).order(ByteOrder.BIG_ENDIAN).putInt(selectedRecord+20,replacement.size)
        val transaction=arrayListOf(
            SourceRangePatch(Math.addExact(base,selectedOffset),expectedPayload,replacement),
            SourceRangePatch(base,header,header.copyOf()),
            SourceRangePatch(Math.addExact(base,tableOffset),table,updatedTable)
        )
        source.writeSourceSegments(transaction)
        return ReplaceResult(entryId, Math.addExact(base,selectedOffset), replacement.size, signatureInvalidated = true, integrityDigestsUpdated = false)
    }

    private fun invalidPkgHeaderMessage(magic:Int):String =
        "En-tête PKG invalide : magic 0x"+String.format(Locale.ROOT,"%08X",magic)+
            " (attendu CNT 0x7F434E54 ou FIH PS5 0x7F464948). Vérifie le package complet."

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
                if (output.size() + count > MAX_WRITE_BYTES) {
                    throw IOException("Remplacement supérieur à 32 Mio : opération refusée sans modification")
                }
                output.write(buffer, 0, count)
            }
            if (output.size() == 0) throw IOException("Le fichier de remplacement est vide")
            return output.toByteArray()
        }
    }

    private companion object {
        const val PKG_HEADER_SIZE = 0x1000
        const val MIN_CNT_TABLE_OFFSET = 0x5A0
        const val FIH_HEADER_SIZE = 0x10000
        const val FIH_CNT_OFFSET_FIELD = 0x58
        const val FIH_CNT_SIZE_FIELD = 0xA0
        const val PKG_MAGIC = 0x7F434E54
        const val FIH_MAGIC = 0x7F464948
        const val LIH_MAGIC = 0x7F4C4948
        const val ENTRY_SIZE = 32
        const val MAX_METADATA_BYTES = 4 * 1024 * 1024
        const val MAX_TABLE_BYTES = 32 * 1024 * 1024
        const val MAX_DELETE_TABLE_BYTES = 32 * 1024 * 1024 - PKG_HEADER_SIZE
        const val MAX_TRANSACTION_BYTES = 32 * 1024 * 1024
        const val MAX_ADD_SCAN_BYTES = 256L * 1024L * 1024L
        const val MAX_ENTRY_COUNT = 1_000_000
        const val MAX_WRITE_BYTES = 32 * 1024 * 1024
    }
}
