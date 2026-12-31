package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import org.json.JSONObject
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
    private val onProgress: (doneBytes: Long, totalBytes: Long, stage: String) -> Unit = { _, _, _ -> }
) {
    private val app = context.applicationContext
    private val sourceUri = sourceUri
    private val source = SafWritableSourceAdapter(app, sourceUri, onProgress)

    data class ReplaceResult(val length: Long, val segmentCount: Int)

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
        if (originalLength <= 0L) throw IOException("Le fichier exFAT est vide")
        if (replacementUri == sourceUri) throw IOException("L'image sélectionnée ne peut pas servir de fichier de remplacement")

        val replacementFile = java.io.File.createTempFile("exfat-replacement-", ".bin", app.cacheDir)
        try {
            val replacementLength = copyReplacementToFile(replacementUri, replacementFile)
            if (replacementLength <= 0L) throw IOException("Le fichier de remplacement est vide")
            if (replacementLength != originalLength) {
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
                boot, entrySet, fat, partitionOffset, source.sourceSize(), 0L, replacementLength
            )
            if (!plan.startsWith("OK:")) throw IOException(plan.removePrefix("ERROR: ").ifBlank { plan })
            val segments = JSONObject(plan.removePrefix("OK:")).getJSONArray("segments")
            val patches = ArrayList<SourceFileSegment>(segments.length())
            var covered = 0L
            val sourceSize = source.sourceSize()
            for (i in 0 until segments.length()) {
                val segment = segments.getJSONObject(i)
                val sourceOffset = segment.getLong("sourceOffset")
                val segmentLength = segment.getLong("length")
                val logicalOffset = segment.getLong("logicalOffset")
                if (segmentLength <= 0L || logicalOffset != covered ||
                    segmentLength > replacementLength - covered ||
                    sourceOffset < 0L || sourceOffset > sourceSize ||
                    segmentLength > sourceSize - sourceOffset) {
                    throw IOException("Cartographie de remplacement exFAT incohérente")
                }
                patches += SourceFileSegment(sourceOffset, logicalOffset, segmentLength)
                covered = Math.addExact(covered, segmentLength)
            }
            if (covered != replacementLength) throw IOException("Cartographie exFAT incomplète")
            source.writeSourceFileSegments(patches, replacementFile, replacementLength)
            return ReplaceResult(replacementLength, patches.size)
        } finally {
            replacementFile.delete()
        }
    }

    private fun copyReplacementToFile(uri: Uri, destination: java.io.File): Long {
        val input = app.contentResolver.openInputStream(uri)
            ?: throw IOException("Fichier de remplacement inaccessible")
        var length = 0L
        input.use { stream ->
            destination.outputStream().buffered(256 * 1024).use { output ->
                val buffer = ByteArray(256 * 1024)
                var zeroReads = 0
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    if (count == 0) {
                        zeroReads++
                        if (zeroReads >= 8) throw IOException("Le fournisseur SAF ne fournit aucune donnée pendant la préparation exFAT.")
                        try { Thread.sleep(10L) } catch (interrupted: InterruptedException) {
                            Thread.currentThread().interrupt()
                            throw interrupted
                        }
                        continue
                    }
                    zeroReads = 0
                    length = Math.addExact(length, count.toLong())
                    output.write(buffer, 0, count)
                    onProgress(length, 0L, "Préparation du remplacement exFAT")
                }
                output.flush()
            }
        }
        return length
    }

    private companion object {
        const val ENTRY_SIZE = 32
        const val BOOT_SECTOR_SIZE = 512
        const val MAX_FAT_BYTES = 64 * 1024 * 1024
    }
}
