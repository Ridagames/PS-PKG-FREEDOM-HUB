package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Validateurs natifs dédiés aux formats image FFPKG (UFS2) et FFPFS (PFS). */
internal class OtherFormatInspector(context: Context, sourceUri: Uri) {
    private val sourcePath = sourceUri.toString()
    private val source = SafSourceAdapter(context.applicationContext, sourceUri, sourcePath)

    private fun sourceSize(): Long {
        val stat = org.json.JSONObject(source.stat(sourcePath))
        if (stat.optBoolean("exists", false).not()) throw IOException("Source image inaccessible")
        return stat.optLong("size", 0L)
    }

    fun inspectFfpkg(): JSONObject {
        val size = sourceSize()
        val candidates = longArrayOf(65536L, 8192L, 0L, 262144L)
        var lastError = "Superbloc UFS2 introuvable"
        for (offset in candidates) {
            if (offset > size || UFS2_SUPERBLOCK_SIZE > size - offset) continue
            val bytes = try { source.readAt(sourcePath, offset, UFS2_SUPERBLOCK_SIZE) }
                catch (error: Exception) { lastError = error.message ?: lastError; continue }
            val result = NativeEngine.parseUfs2Superblock(bytes, 0L, offset)
            if (result.startsWith("OK:")) return JSONObject(result.removePrefix("OK:"))
            lastError = result.removePrefix("ERROR: ").ifBlank { lastError }
        }
        throw IOException("FFPKG non reconnu comme image UFS2 valide : $lastError")
    }

    fun inspectFfpfs(): JSONObject {
        val header = source.readAt(sourcePath, 0L, PFS_HEADER_SIZE)
        val result = NativeEngine.parsePfsSuperblock(header)
        if (!result.startsWith("OK:")) {
            throw IOException(result.removePrefix("ERROR: ").ifBlank { result })
        }
        return JSONObject(result.removePrefix("OK:"))
    }

    fun inspectExfat(): JSONObject {
        val size = sourceSize()
        val boot = source.readAt(sourcePath, 0L, 512)
        if (boot.size < 512 || !boot.copyOfRange(3, 11).contentEquals("EXFAT   ".toByteArray()) ||
            boot[510] != 0x55.toByte() || boot[511] != 0xAA.toByte()) {
            throw IOException("Signature du secteur de démarrage exFAT invalide")
        }
        val b = ByteBuffer.wrap(boot).order(ByteOrder.LITTLE_ENDIAN)
        val sectorShift = boot[108].toInt() and 0xff
        val clusterShift = boot[109].toInt() and 0xff
        if (sectorShift !in 9..12 || clusterShift > 25) throw IOException("Géométrie exFAT non prise en charge")
        val sectorSize = 1L shl sectorShift
        val sectorsPerCluster = 1L shl clusterShift
        val volumeLength = b.getLong(72)
        val fatOffset = b.getInt(80).toLong() and 0xffffffffL
        val fatLength = b.getInt(84).toLong() and 0xffffffffL
        val heapOffset = b.getInt(88).toLong() and 0xffffffffL
        val clusterCount = b.getInt(92).toLong() and 0xffffffffL
        val rootCluster = b.getInt(96).toLong() and 0xffffffffL
        val fatBytes = try { Math.multiplyExact(fatLength, sectorSize) }
            catch (_: ArithmeticException) { throw IOException("Taille FAT exFAT débordante") }
        val fatEnd = try { Math.addExact(fatOffset, fatLength) }
            catch (_: ArithmeticException) { throw IOException("Fin FAT exFAT débordante") }
        val heapEnd = try { Math.addExact(heapOffset, Math.multiplyExact(clusterCount, sectorsPerCluster)) }
            catch (_: ArithmeticException) { throw IOException("Fin du cluster heap exFAT débordante") }
        val volumeBytes = try { Math.multiplyExact(volumeLength, sectorSize) }
            catch (_: ArithmeticException) { throw IOException("Taille du volume exFAT débordante") }
        if (volumeLength <= 0L || clusterCount <= 0L || rootCluster < 2L ||
            rootCluster >= clusterCount + 2L || fatOffset == 0L || fatLength == 0L ||
            fatEnd > volumeLength || heapOffset < fatEnd || heapEnd > volumeLength ||
            fatBytes < Math.multiplyExact(clusterCount + 2L, 4L) ||
            volumeBytes > size || volumeBytes <= 0L) {
            throw IOException("Géométrie ou limites du volume exFAT invalides")
        }
        return JSONObject().apply {
            put("format", "exFAT")
            put("sectorSize", sectorSize)
            put("sectorsPerCluster", sectorsPerCluster)
            put("volumeLengthSectors", volumeLength)
            put("volumeBytes", volumeBytes)
            put("fatOffsetSectors", fatOffset)
            put("fatLengthSectors", fatLength)
            put("clusterHeapOffsetSectors", heapOffset)
            put("clusterCount", clusterCount)
            put("rootCluster", rootCluster)
        }
    }

    fun inspect(extension: String): JSONObject = when (extension.lowercase().removePrefix(".")) {
        "ffpkg" -> inspectFfpkg()
        "ffpfs" -> inspectFfpfs()
        "exfat" -> inspectExfat()
        "ffpfsc" -> throw IOException("FFPFSC est volontairement exclu de l'éditeur")
        else -> throw IOException("Format non pris en charge par ce validateur")
    }

    private companion object {
        const val UFS2_SUPERBLOCK_SIZE = 8192
        const val PFS_HEADER_SIZE = 0x50
    }
}
