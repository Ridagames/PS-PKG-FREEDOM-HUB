package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import android.system.Os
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

    fun stat(path: String): String {
        if (path != sourcePath || source.isDirectory) return JSONObject().put("exists", false).toString()
        val providerSize = source.length().coerceAtLeast(0L)
        val descriptorSize = runCatching {
            resolver.openFileDescriptor(source.uri, "r")?.use { descriptorSize(it.fileDescriptor) } ?: 0L
        }.getOrDefault(0L)
        val size = maxOf(descriptorSize, providerSize)
        return JSONObject().put("exists", true).put("dir", false).put("size", size)
            .put("mtime", source.lastModified().takeIf { it > 0L } ?: JSONObject.NULL)
            .put("link", false).toString()
    }

    fun list(path: String): String = JSONArray().toString()

    fun readAt(path: String, offset: Long, length: Int): ByteArray {
        if (path != sourcePath || offset < 0L || length < 0 || length > MAX_READ_BYTES ||
            offset > Long.MAX_VALUE - length.toLong())
            throw IOException("Lecture SAF invalide")
        val pfd = resolver.openFileDescriptor(source.uri, "r")
            ?: throw IOException("Ouverture SAF de la source impossible")
        return pfd.use {
            val actualSize = descriptorSize(it.fileDescriptor)
            if (actualSize > 0L && (offset > actualSize || length.toLong() > actualSize - offset))
                throw IOException("Lecture SAF hors limites du fichier")
            val output = ByteArray(length)
            var done = 0
            while (done < length) {
                val count = Os.pread(it.fileDescriptor, output, done, length - done, offset + done)
                if (count <= 0) break
                done += count
            }
            if (done == output.size) output else output.copyOf(done)
        }
    }

    private fun descriptorSize(fd: java.io.FileDescriptor): Long {
        try {
            Os.lseek(fd, 0L, android.system.OsConstants.SEEK_CUR)
        } catch (failure: Exception) {
            throw IOException("Le fournisseur SAF ne permet pas la lecture aléatoire requise", failure)
        }
        val statSize = Os.fstat(fd).st_size.coerceAtLeast(0L)
        if (statSize > 0L) return statSize
        val seekSize = runCatching {
            Os.lseek(fd, 0L, android.system.OsConstants.SEEK_END)
        }.getOrNull()?.coerceAtLeast(0L) ?: 0L
        return maxOf(statSize, seekSize, source.length().coerceAtLeast(0L))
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
    fun close() = Unit

    private companion object { const val MAX_READ_BYTES = 4 * 1024 * 1024 }
}