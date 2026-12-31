package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Inspection des images exFAT partitionnées, FFPKG (UFS2) et FFPFS (PFS). */
internal class OtherFormatInspector(context: Context, sourceUri: Uri) {
    private val sourcePath = sourceUri.toString()
    private val source = SafSourceAdapter(context.applicationContext, sourceUri, sourcePath)

    fun close() = source.close()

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

    private fun findExfatPartition():Pair<Long,Long?>? {
        fun isBoot(bytes:ByteArray?) = bytes!=null && bytes.size>=512 &&
            bytes.copyOfRange(3,11).contentEquals("EXFAT   ".toByteArray()) &&
            (ByteBuffer.wrap(bytes,510,2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xffff)==0xaa55
        val first=runCatching { source.readAt(sourcePath,0L,512) }.getOrNull() ?: return null
        if(isBoot(first)) return 0L to null
        if(first.size>=512 && (ByteBuffer.wrap(first,510,2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xffff)==0xaa55) {
            for(index in 0 until 4) {
                val at=446+index*16
                val type=first[at+4].toInt() and 0xff
                val startLba=ByteBuffer.wrap(first,at+8,4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffffffffL
                val sectors=ByteBuffer.wrap(first,at+12,4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffffffffL
                if(type==0x07 && startLba>0L && sectors>0L && startLba<=Long.MAX_VALUE/512L) {
                    val offset=startLba*512L
                    val length=runCatching { Math.multiplyExact(sectors,512L) }.getOrNull() ?: continue
                    if(isBoot(runCatching { source.readAt(sourcePath,offset,512) }.getOrNull())) return offset to length
                }
            }
        }
        val gpt=runCatching { source.readAt(sourcePath,512L,512) }.getOrNull() ?: return null
        if(gpt.size<512 || !gpt.copyOfRange(0,8).contentEquals("EFI PART".toByteArray())) return null
        val entriesLba=ByteBuffer.wrap(gpt,72,8).order(ByteOrder.LITTLE_ENDIAN).long
        val entryCount=ByteBuffer.wrap(gpt,80,4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffffffffL
        val entrySize=ByteBuffer.wrap(gpt,84,4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffffffffL
        if(entriesLba<0L || entriesLba>Long.MAX_VALUE/512L || entrySize !in 128L..4096L || entryCount<=0L) return null
        val count=minOf(entryCount,128L)
        val tableLength=try { Math.multiplyExact(count,entrySize) } catch(_:ArithmeticException) { return null }
        if(tableLength<=0L || tableLength>1024L*1024L) return null
        val table=runCatching { source.readAt(sourcePath,entriesLba*512L,tableLength.toInt()) }.getOrNull() ?: return null
        val basicDataGuid=byteArrayOf(0x28,0x73,0x2A,0xC1.toByte(),0x1F,0xF8.toByte(),0xD2.toByte(),0x11,0xBA.toByte(),0x4B,0x00,0xA0.toByte(),0xC9.toByte(),0x3E,0xC9.toByte(),0x3C)
        for(index in 0 until count.toInt()) {
            val at=index*entrySize.toInt()
            if(at<0 || at+48>table.size || !table.copyOfRange(at,at+16).contentEquals(basicDataGuid)) continue
            val startLba=ByteBuffer.wrap(table,at+32,8).order(ByteOrder.LITTLE_ENDIAN).long
            val lastLba=ByteBuffer.wrap(table,at+40,8).order(ByteOrder.LITTLE_ENDIAN).long
            if(startLba<=0L || lastLba<startLba || startLba>Long.MAX_VALUE/512L) continue
            val sectors=try { Math.addExact(lastLba-startLba,1L) } catch(_:ArithmeticException) { continue }
            val length=runCatching { Math.multiplyExact(sectors,512L) }.getOrNull() ?: continue
            val offset=startLba*512L
            if(isBoot(runCatching { source.readAt(sourcePath,offset,512) }.getOrNull())) return offset to length
        }
        return null
    }

    fun inspectExfat(): JSONObject {
        val size=sourceSize()
        val partition=findExfatPartition() ?: throw IOException("Aucun volume exFAT brut ou partition MBR/GPT valide")
        val partitionOffset=partition.first
        val partitionLength=partition.second
        if(partitionOffset<0L || partitionOffset>size) throw IOException("Offset de partition exFAT hors limites")
        val boot=source.readAt(sourcePath,partitionOffset,512)
        if(boot.size<512 || !boot.copyOfRange(3,11).contentEquals("EXFAT   ".toByteArray()) ||
            boot[510]!=0x55.toByte() || boot[511]!=0xAA.toByte()) {
            throw IOException("Signature du secteur de démarrage exFAT invalide")
        }
        val b=ByteBuffer.wrap(boot).order(ByteOrder.LITTLE_ENDIAN)
        val sectorShift=boot[108].toInt() and 0xff
        val clusterShift=boot[109].toInt() and 0xff
        if(sectorShift !in 9..12 || clusterShift>25) throw IOException("Géométrie exFAT non prise en charge")
        val sectorSize=1L shl sectorShift
        val sectorsPerCluster=1L shl clusterShift
        val clusterSize=try { Math.multiplyExact(sectorSize,sectorsPerCluster) }
            catch(_:ArithmeticException) { throw IOException("Taille de cluster exFAT débordante") }
        val volumeLength=b.getLong(72)
        val fatOffset=b.getInt(80).toLong() and 0xffffffffL
        val fatLength=b.getInt(84).toLong() and 0xffffffffL
        val heapOffset=b.getInt(88).toLong() and 0xffffffffL
        val clusterCount=b.getInt(92).toLong() and 0xffffffffL
        val rootCluster=b.getInt(96).toLong() and 0xffffffffL
        val numberOfFats=boot[110].toInt() and 0xff
        val percentInUse=boot[112].toInt() and 0xff
        val fatBytes=try { Math.multiplyExact(fatLength,sectorSize) }
            catch(_:ArithmeticException) { throw IOException("Taille FAT exFAT débordante") }
        val fatEnd=try { Math.addExact(fatOffset,fatLength) }
            catch(_:ArithmeticException) { throw IOException("Fin FAT exFAT débordante") }
        val heapEnd=try { Math.addExact(heapOffset,Math.multiplyExact(clusterCount,sectorsPerCluster)) }
            catch(_:ArithmeticException) { throw IOException("Fin du cluster heap exFAT débordante") }
        val volumeBytes=try { Math.multiplyExact(volumeLength,sectorSize) }
            catch(_:ArithmeticException) { throw IOException("Taille du volume exFAT débordante") }
        val remaining=size-partitionOffset
        if(volumeLength<=0L || clusterCount<=0L || rootCluster<2L || rootCluster>=clusterCount+2L ||
            fatOffset<24L || fatLength==0L || numberOfFats!=1 || (percentInUse>100 && percentInUse!=0xff) ||
            clusterSize>32L*1024L*1024L || fatEnd>volumeLength || heapOffset<fatEnd || heapEnd>volumeLength ||
            fatBytes<Math.multiplyExact(clusterCount+2L,4L) || volumeBytes<=0L || volumeBytes>remaining ||
            (partitionLength!=null && (partitionLength<=0L || volumeBytes>partitionLength || partitionLength>remaining))) {
            throw IOException("Géométrie ou limites du volume exFAT invalides")
        }
        return JSONObject().apply {
            put("format","exFAT")
            put("partitionOffset",partitionOffset)
            if(partitionLength!=null) put("partitionLength",partitionLength)
            put("sectorSize",sectorSize)
            put("sectorsPerCluster",sectorsPerCluster)
            put("clusterSize",clusterSize)
            put("volumeLengthSectors",volumeLength)
            put("volumeBytes",volumeBytes)
            put("fatOffsetSectors",fatOffset)
            put("fatLengthSectors",fatLength)
            put("clusterHeapOffsetSectors",heapOffset)
            put("clusterCount",clusterCount)
            put("rootCluster",rootCluster)
            put("numberOfFats",numberOfFats)
            put("percentInUse",percentInUse)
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
