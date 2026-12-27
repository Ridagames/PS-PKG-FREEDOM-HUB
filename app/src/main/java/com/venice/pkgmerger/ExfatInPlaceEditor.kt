package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Remplacement exFAT direct, sans reconstruction de l'image.
 * La table de répertoire doit fournir l'entry-set exact du fichier sélectionné.
 */
internal class ExfatInPlaceEditor(
    context: Context,
    sourceUri: Uri,
    onProgress: (doneBytes: Long, totalBytes: Long, stage: String) -> Unit = { _, _, _ -> }
) {
    private val app = context.applicationContext
    private val sourceUri = sourceUri
    private val source = SafWritableSourceAdapter(app, sourceUri, onProgress)

    data class ReplaceResult(val length: Int, val segmentCount: Int)

    fun replaceFileInDirectory(
        directoryBytes: ByteArray,
        entryName: String,
        partitionOffset: Long,
        replacementUri: Uri
    ): ReplaceResult {
        val parsed = NativeEngine.parseExfatDirectory(directoryBytes)
        if (!parsed.startsWith("OK:")) throw IOException(parsed.removePrefix("ERROR: ").ifBlank { parsed })
        val entries = JSONObject(parsed.removePrefix("OK:")).getJSONArray("entries")
        var selected: JSONObject? = null
        for (i in 0 until entries.length()) {
            val item = entries.getJSONObject(i)
            if (item.optString("name") == entryName) { selected = item; break }
        }
        val item = selected ?: throw IOException("Fichier absent du répertoire exFAT sélectionné")
        val recordOffset = item.getLong("recordOffset")
        if (recordOffset < 0L || recordOffset > Int.MAX_VALUE.toLong() ||
            recordOffset > directoryBytes.size.toLong() - ENTRY_SIZE) {
            throw IOException("Offset d'entry-set exFAT hors limites")
        }
        val offset = recordOffset.toInt()
        val secondaryCount = directoryBytes[offset + 1].toInt() and 0xFF
        val setLength = (secondaryCount + 1) * ENTRY_SIZE
        if (offset < 0 || offset > directoryBytes.size - setLength) {
            throw IOException("Entry-set exFAT hors limites")
        }
        return replaceFile(directoryBytes.copyOfRange(offset, offset + setLength), partitionOffset, replacementUri)
    }

    fun replaceFile(
        entrySet: ByteArray,
        partitionOffset: Long,
        replacementUri: Uri
    ): ReplaceResult {
        if (entrySet.size < 96 || partitionOffset < 0L) {
            throw IOException("Métadonnées exFAT invalides")
        }
        val attributes = ByteBuffer.wrap(entrySet, 4, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
        if ((attributes and 0x10) != 0) throw IOException("Remplacement direct d'un dossier exFAT interdit")
        val streamOffset = 32
        if ((entrySet[streamOffset].toInt() and 0xFF) != 0xC0) {
            throw IOException("Entrée stream exFAT absente")
        }
        val validDataLength = ByteBuffer.wrap(entrySet, streamOffset + 8, 8)
            .order(ByteOrder.LITTLE_ENDIAN).long
        val originalLength = ByteBuffer.wrap(entrySet, streamOffset + 24, 8)
            .order(ByteOrder.LITTLE_ENDIAN).long
        if (validDataLength != originalLength) {
            throw IOException("Fichier exFAT à données partiellement valides : remplacement direct refusé")
        }
        if (originalLength <= 0L || originalLength > MAX_EDIT_BYTES) {
            throw IOException("Ce fichier dépasse la limite actuelle de remplacement direct (32 Mio)")
        }
        val replacement = readReplacement(replacementUri)
        if (replacement.size.toLong() != originalLength) {
            throw IOException("Le remplacement doit avoir exactement la même taille que le fichier exFAT")
        }

        val boot = source.readSourceRange(partitionOffset, BOOT_SECTOR_SIZE)
        if (boot.size < 512 || !boot.copyOfRange(3, 11).contentEquals("EXFAT   ".toByteArray())) {
            throw IOException("Signature exFAT absente à l'emplacement sélectionné")
        }
        val sectorShift = boot[108].toInt() and 0xFF
        if (sectorShift !in 9..12) throw IOException("Taille de secteur exFAT invalide")
        val sectorSize = 1L shl sectorShift
        val fatOffset = ByteBuffer.wrap(boot, 80, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFF_FFFFL
        val fatLength = ByteBuffer.wrap(boot, 84, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFF_FFFFL
        val fatBytesLength = fatLength * sectorSize
        if (fatOffset <= 0L || fatBytesLength <= 0L || fatBytesLength > MAX_FAT_BYTES) {
            throw IOException("Taille ou position de FAT exFAT non prise en charge")
        }
        val noFatChain = (entrySet[streamOffset + 1].toInt() and 0x02) != 0
        val fat = if (noFatChain) {
            ByteArray(0)
        } else {
            val fatOffsetBytes = try { Math.addExact(partitionOffset, Math.multiplyExact(fatOffset, sectorSize)) }
            catch (_: ArithmeticException) { throw IOException("Offset FAT exFAT invalide") }
            source.readSourceRange(fatOffsetBytes, fatBytesLength.toInt())
        }
        val plan = NativeEngine.planExfatReplace(
            boot, entrySet, fat, partitionOffset, source.sourceSize(), 0L, replacement.size.toLong()
        )
        if (!plan.startsWith("OK:")) throw IOException(plan.removePrefix("ERROR: ").ifBlank { plan })
        val segments = JSONObject(plan.removePrefix("OK:")).getJSONArray("segments")
        val patches = ArrayList<SourceRangePatch>(segments.length())
        var covered = 0L
        val sourceSize = source.sourceSize()
        for (i in 0 until segments.length()) {
            val segment = segments.getJSONObject(i)
            val sourceOffset = segment.getLong("sourceOffset")
            val segmentLength = segment.getLong("length")
            val logicalOffset = segment.getLong("logicalOffset")
            if (segmentLength <= 0L || logicalOffset != covered ||
                segmentLength > replacement.size.toLong() - covered ||
                sourceOffset < 0L || sourceOffset > sourceSize ||
                segmentLength > sourceSize - sourceOffset || segmentLength > Int.MAX_VALUE) {
                throw IOException("Cartographie de remplacement exFAT incohérente")
            }
            val length = segmentLength.toInt()
            val expected = source.readSourceRange(sourceOffset, length)
            if (expected.size != length) throw IOException("Lecture exFAT incomplète avant écriture")
            val replacementPart = replacement.copyOfRange(logicalOffset.toInt(), logicalOffset.toInt() + length)
            patches += SourceRangePatch(sourceOffset, expected, replacementPart)
            covered += segmentLength
        }
        if (covered != replacement.size.toLong()) throw IOException("Cartographie exFAT incomplète")
        source.writeSourceSegments(patches)
        return ReplaceResult(replacement.size, patches.size)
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
                    throw IOException("Remplacement supérieur à 32 Mio : aucune modification effectuée")
                }
                output.write(buffer, 0, count)
            }
            if (output.size() == 0) throw IOException("Le fichier de remplacement est vide")
            return output.toByteArray()
        }
    }

    private companion object {
        const val ENTRY_SIZE = 32
        const val BOOT_SECTOR_SIZE = 512
        const val MAX_EDIT_BYTES = 32 * 1024 * 1024
        const val MAX_FAT_BYTES = 64 * 1024 * 1024
    }
}
