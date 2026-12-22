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
 * remplacement à taille identique, réduction ou croissance dans un espace adjacent vérifié nul, et suppression d'une entrée ordinaire de l'index.
 *
 * Aucun fichier PKG temporaire n'est créé. Une suppression laisse les octets du payload
 * orphelins dans le conteneur ; signatures et empreintes ne sont pas recalculées.
 */
internal class PkgInPlaceEditor(context: Context, sourceUri: Uri) {
    private val app = context.applicationContext
    private val sourceUri = sourceUri
    private val source = SafWritableSourceAdapter(app, sourceUri)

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
        val size = source.sourceSize()
        val header = source.readSourceRange(0L, PKG_HEADER_SIZE)
        val headerView = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
        val count = headerView.getInt(0x10)
        val tableOffset = headerView.getInt(0x18).toLong() and 0xFFFF_FFFFL
        if (count < 0 || count > MAX_ENTRY_COUNT) throw IOException("Nombre d'entrées PKG invalide")
        val tableLength = count.toLong() * ENTRY_SIZE
        if (tableLength > MAX_TABLE_BYTES || tableOffset > size || tableLength > size - tableOffset) {
            throw IOException("Table PKG invalide")
        }
        val table = source.readSourceRange(tableOffset, tableLength.toInt())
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
        if (namesOffset < 0L || namesLength <= 0L || namesLength > MAX_METADATA_BYTES ||
            namesOffset > size || namesLength > size - namesOffset) {
            throw IOException("Table des noms PKG absente ou invalide")
        }
        val names = source.readSourceRange(namesOffset, namesLength.toInt())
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
        val entryId = matchingEntryId ?: throw IOException("Entrée PKG introuvable : $internalPath")
        return replaceExistingEntry(entryId, replacementUri, allowIntegrityInvalidation)
    }

    data class DeleteResult(val entryId:Int,val newEntryCount:Int,val tableBytesWritten:Int,val signatureInvalidated:Boolean,val payloadReclaimed:Boolean)

    fun deleteEntryByName(internalPath:String,allowIntegrityInvalidation:Boolean=false):DeleteResult {
        val normalizedPath=internalPath.replace('\\','/').trimStart('/').lowercase(Locale.ROOT)
        if(normalizedPath in setOf("sce_sys/param.sfo","sce_sys/param.json","sce_sys/eboot.bin","eboot.bin")) {
            throw IOException("Suppression refusée pour un fichier d'identité ou d'exécution essentiel du package")
        }
        val size=source.sourceSize()
        if(size<PKG_HEADER_SIZE) throw IOException("PKG incomplet")
        val header=source.readSourceRange(0L,PKG_HEADER_SIZE)
        val view=ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
        val count=view.getInt(0x10)
        val tableOffset=view.getInt(0x18).toLong() and 0xFFFF_FFFFL
        if(count<=1 || count>MAX_ENTRY_COUNT) throw IOException("Nombre d'entrées PKG invalide pour une suppression")
        val tableLength=count.toLong()*ENTRY_SIZE
        if(tableLength>MAX_DELETE_TABLE_BYTES || tableOffset<PKG_HEADER_SIZE ||
            tableOffset>size || tableLength>size-tableOffset ||
            tableLength+PKG_HEADER_SIZE>MAX_TRANSACTION_BYTES) {
            throw IOException("Table PKG trop volumineuse ou invalide pour une suppression transactionnelle")
        }
        val table=source.readSourceRange(tableOffset,tableLength.toInt())
        val tableView=ByteBuffer.wrap(table).order(ByteOrder.BIG_ENDIAN)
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
        if(namesOffset<0L || namesLength<=0L || namesLength>MAX_METADATA_BYTES ||
            namesOffset>size || namesLength>size-namesOffset) {
            throw IOException("Table des noms PKG absente ou invalide")
        }
        if(tableLength+PKG_HEADER_SIZE+namesLength>MAX_TRANSACTION_BYTES) {
            throw IOException("Table PKG et table des noms trop volumineuses pour une transaction sûre")
        }
        val names=source.readSourceRange(namesOffset,namesLength.toInt())
        var matchingEntryId:Int?=null
        var matchingIndex=-1
        for(i in 0 until count) {
            val record=i*ENTRY_SIZE
            val id=tableView.getInt(record)
            val nameOffset=tableView.getInt(record+4).toLong() and 0xFFFF_FFFFL
            if(nameOffset==0L || id==0x1 || id==0x10 || id==0x20 || id==0x80 || id==0x100 || id==0x200) continue
            if(nameOffset>=names.size.toLong()) continue
            var end=nameOffset.toInt()
            while(end<names.size && names[end].toInt()!=0) end++
            if(end==names.size) continue
            val name=try {
                Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(names,nameOffset.toInt(),end-nameOffset.toInt())).toString()
            } catch(_:Exception) { throw IOException("Nom UTF-8 invalide dans la table des noms PKG") }
            if(name==internalPath) {
                if(matchingEntryId!=null) throw IOException("Chemin PKG ambigu : plusieurs entrées portent ce nom")
                matchingEntryId=id
                matchingIndex=i
            }
        }
        val entryId=matchingEntryId ?: throw IOException("Entrée PKG introuvable : $internalPath")
        if(!allowIntegrityInvalidation) {
            throw IOException("Attention : la suppression invalide la signature et les empreintes PKG. Confirme explicitement cette opération.")
        }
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
        java.util.Arrays.fill(newTable,newTable.size-ENTRY_SIZE,newTable.size,0.toByte())
        val newHeader=header.copyOf()
        ByteBuffer.wrap(newHeader).order(ByteOrder.BIG_ENDIAN).putInt(0x10,newCount)
        source.writeSourceSegments(listOf(
            SourceRangePatch(0L,header,newHeader),
            SourceRangePatch(tableOffset,table,newTable),
            SourceRangePatch(namesOffset,names,names)
        ))
        return DeleteResult(entryId,newCount,newTable.size,true,false)
    }

    fun replaceExistingEntry(entryId: Int, replacementUri: Uri, allowIntegrityInvalidation: Boolean = false): ReplaceResult {
        val sourceSize = source.sourceSize()
        if (sourceSize < PKG_HEADER_SIZE) throw IOException("PKG incomplet")

        val header = source.readSourceRange(0, PKG_HEADER_SIZE)
        val view = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
        if (view.getInt(0) != 0x7F434E54) throw IOException("Signature PKG invalide")
        val entryCount = view.getInt(0x10)
        val tableOffset = view.getInt(0x18).toLong() and 0xFFFF_FFFFL
        if (entryCount < 0 || entryCount > MAX_ENTRY_COUNT) {
            throw IOException("Nombre d'entrées PKG invalide")
        }
        val tableLength = entryCount.toLong() * ENTRY_SIZE
        if (tableLength > MAX_WRITE_BYTES || tableOffset < PKG_HEADER_SIZE ||
            tableOffset > sourceSize || tableLength > sourceSize - tableOffset) {
            throw IOException("Table des entrées PKG invalide ou trop volumineuse")
        }
        val table = source.readSourceRange(tableOffset, tableLength.toInt())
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
            val gap = source.readSourceRange(selectedEnd, growthLength.toInt())
            if (gap.any { it != 0.toByte() }) {
                throw IOException("Croissance PKG refusée : l'espace libre adjacent n'est pas entièrement nul")
            }
        }
        val transactionOverhead = PKG_HEADER_SIZE.toLong() + ENTRY_SIZE.toLong()
        if (replacement.size.toLong() + transactionOverhead > MAX_TRANSACTION_BYTES) {
            throw IOException("Remplacement trop volumineux pour la transaction directe sécurisée")
        }
        val sizeFieldOffset = Math.addExact(tableOffset, selectedRecord.toLong() + 20L)
        val expectedPayload = source.readSourceRange(selectedOffset, replacement.size)
        if (expectedPayload.size != replacement.size) throw IOException("Lecture PKG incomplète avant remplacement")
        val expectedSizeField = source.readSourceRange(sizeFieldOffset, 4)
        val currentSize = ByteBuffer.wrap(expectedSizeField).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFF_FFFFL
        if (currentSize != selectedSize) throw IOException("La table PKG a changé depuis son inspection")
        val newSizeField = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN)
            .putInt(replacement.size).array()
        val selectedRecordOffset=Math.addExact(tableOffset,selectedRecord.toLong())
        val selectedRecordBytes=table.copyOfRange(selectedRecord,selectedRecord+ENTRY_SIZE)
        val beforeSize=selectedRecordBytes.copyOfRange(0,20)
        val afterSize=selectedRecordBytes.copyOfRange(24,ENTRY_SIZE)
        val transaction=ArrayList<SourceRangePatch>(5)
        transaction+=SourceRangePatch(selectedOffset,expectedPayload,replacement)
        transaction+=SourceRangePatch(sizeFieldOffset,expectedSizeField,newSizeField)
        transaction+=SourceRangePatch(0L,header,header.copyOf())
        transaction+=SourceRangePatch(selectedRecordOffset,beforeSize,beforeSize.copyOf())
        transaction+=SourceRangePatch(selectedRecordOffset+24L,afterSize,afterSize.copyOf())
        source.writeSourceSegments(transaction)
        return ReplaceResult(entryId, selectedOffset, replacement.size, signatureInvalidated = true, integrityDigestsUpdated = false)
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
        const val ENTRY_SIZE = 32
        const val MAX_METADATA_BYTES = 4 * 1024 * 1024
        const val MAX_TABLE_BYTES = 32 * 1024 * 1024
        const val MAX_DELETE_TABLE_BYTES = 32 * 1024 * 1024 - PKG_HEADER_SIZE
        const val MAX_TRANSACTION_BYTES = 32 * 1024 * 1024
        const val MAX_ENTRY_COUNT = 1_000_000
        const val MAX_WRITE_BYTES = 32 * 1024 * 1024
    }
}
