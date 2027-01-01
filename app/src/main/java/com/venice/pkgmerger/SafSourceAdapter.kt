package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import android.system.Os
import android.os.ParcelFileDescriptor
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** Lecture seule d'un fichier image sélectionné via SAF. */
internal class SafSourceAdapter(context: Context, sourceUri: Uri, private val sourcePath: String) {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val source = DocumentFile.fromSingleUri(app, sourceUri)
        ?: throw IOException("Source SAF inaccessible")
    private val descriptorLock = Any()
    @Volatile private var cachedDescriptor: ParcelFileDescriptor? = null

    private fun sourceDescriptor(): ParcelFileDescriptor = synchronized(descriptorLock) {
        cachedDescriptor ?: (resolver.openFileDescriptor(source.uri, "r")
            ?: throw IOException("Ouverture SAF de la source impossible")).also { cachedDescriptor = it }
    }

    fun stat(path: String): String {
        if (path != sourcePath || source.isDirectory) return JSONObject().put("exists", false).toString()
        val providerSize = source.length().coerceAtLeast(0L)
        val descriptor = sourceDescriptor().fileDescriptor
        val descriptorSize = descriptorSize(descriptor)
        val size = maxOf(descriptorSize, providerSize)
        if (size == 0L) {
            val probe = ByteArray(1)
            if (Os.pread(descriptor, probe, 0, 1, 0L) > 0) {
                throw IOException("Le fournisseur SAF ne rapporte pas la taille du fichier source ; lecture refusée.")
            }
        }
        return JSONObject().put("exists", true).put("dir", false).put("size", size)
            .put("mtime", source.lastModified().takeIf { it > 0L } ?: JSONObject.NULL)
            .put("link", false).toString()
    }

    fun list(path: String): String = JSONArray().toString()

    fun readAt(path: String, offset: Long, length: Int): ByteArray {
        if (path != sourcePath || offset < 0L || length < 0 || length > MAX_READ_BYTES ||
            offset > Long.MAX_VALUE - length.toLong())
            throw IOException("Lecture SAF invalide")
        val descriptor = sourceDescriptor().fileDescriptor
        val actualSize = descriptorSize(descriptor)
        if (offset > actualSize || length.toLong() > actualSize - offset)
            throw IOException("Lecture SAF hors limites du fichier")
        val output = ByteArray(length)
        var done = 0
        var zeroReads = 0
        while (done < length) {
            val count = Os.pread(descriptor, output, done, length - done, offset + done)
            if (count < 0) break
            if (count == 0) {
                zeroReads++
                if (zeroReads >= 8) break
                try { Thread.sleep(10L) } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IOException("Lecture SAF interrompue", interrupted)
                }
                continue
            }
            zeroReads = 0
            done += count
        }
        if (done != length) throw IOException("Lecture SAF incomplète : $done/$length octets.")
        return output
    }

    private fun descriptorSize(fd: java.io.FileDescriptor): Long {
        try {
            Os.lseek(fd, 0L, android.system.OsConstants.SEEK_CUR)
        } catch (failure: Exception) {
            throw IOException("Le fournisseur SAF ne permet pas la lecture aléatoire requise", failure)
        }
        val statSize = Os.fstat(fd).st_size.coerceAtLeast(0L)
        val providerSize = source.length().coerceAtLeast(0L)
        if (statSize > 0L && providerSize > 0L && statSize != providerSize) {
            throw IOException("Les métadonnées SAF et le descripteur indiquent deux tailles différentes pour la source.")
        }
        return maxOf(statSize, providerSize)
    }

    // L'aperçu ne peut jamais modifier la source.
    fun mkdir(path: String): Unit = throw IOException("Source en lecture seule")
    fun create(path: String): Long = throw IOException("Source en lecture seule")
    fun writeAt(id: Long, offset: Long, bytes: ByteArray): Unit = throw IOException("Source en lecture seule")
    fun sync(id: Long): Unit = throw IOException("Source en lecture seule")
    fun close(id: Long): Unit = Unit
    fun reopen(id: Long): Unit = throw IOException("Source en lecture seule")
    fun renameNoReplace(from: String, to: String): Unit = throw IOException("Source en lecture seule")
    fun renameReplace(from: String, to: String): Unit = throw IOException("Source en lecture seule")
    fun remove(path: String): Unit = throw IOException("Source en lecture seule")
    fun freeSpace(path: String): Long = 0L
    fun close() {
        synchronized(descriptorLock) {
            runCatching { cachedDescriptor?.close() }
            cachedDescriptor = null
        }
    }

    private companion object { const val MAX_READ_BYTES = 4 * 1024 * 1024 }
}