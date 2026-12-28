package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.Os
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * SAF bridge used by Dump Forge's transactional image editor.
 * The selected image is writable only through the explicit edit job; an optional
 * second document is exposed read-only as the payload for an Add operation.
 */
internal class SafEditAdapter(
    context: Context,
    sourceUri: Uri,
    addUri: Uri?,
    private val sourcePath: String,
    private val addPath: String?
) {
    private val resolver = context.applicationContext.contentResolver
    private val source = DocumentFile.fromSingleUri(context.applicationContext, sourceUri)
        ?: throw IOException("Source SAF inaccessible")
    private val addition = addUri?.let {
        DocumentFile.fromSingleUri(context.applicationContext, it)
            ?: throw IOException("Fichier à ajouter inaccessible")
    }

    private data class Handle(val uri: Uri, var descriptor: ParcelFileDescriptor?)
    private val handles = ConcurrentHashMap<Long, Handle>()
    private val nextHandle = AtomicLong(1L)

    private fun document(path: String): DocumentFile? = when (path) {
        sourcePath -> source
        addPath -> addition
        else -> null
    }

    fun stat(path: String): String {
        val file = document(path) ?: return JSONObject().put("exists", false).toString()
        return JSONObject().put("exists", true).put("dir", file.isDirectory)
            .put("size", if (file.isFile) file.length().coerceAtLeast(0L) else 0L)
            .put("mtime", file.lastModified().takeIf { it > 0L } ?: JSONObject.NULL)
            .put("link", false).toString()
    }

    fun list(path: String): String {
        val file = document(path) ?: throw IOException("Chemin SAF introuvable")
        if (!file.isDirectory) return JSONArray().toString()
        val rows = JSONArray()
        file.listFiles().forEach { child ->
            val name = child.name ?: return@forEach
            rows.put(JSONObject().put("name", name).put("dir", child.isDirectory)
                .put("size", if (child.isFile) child.length().coerceAtLeast(0L) else 0L)
                .put("mtime", child.lastModified().takeIf { it > 0L } ?: JSONObject.NULL)
                .put("link", false).put("special", false).put("bad_name", false))
        }
        return rows.toString()
    }

    fun readAt(path: String, offset: Long, length: Int): ByteArray {
        val file = document(path)?.takeIf { it.isFile } ?: throw IOException("Fichier SAF introuvable")
        if (offset < 0L || length < 0 || length > 4 * 1024 * 1024) throw IOException("Lecture SAF invalide")
        val pfd = resolver.openFileDescriptor(file.uri, "r") ?: throw IOException("Ouverture SAF impossible")
        return pfd.use {
            val size = Os.fstat(it.fileDescriptor).st_size
            if (offset > size || length.toLong() > size - offset) throw IOException("Lecture SAF hors limites")
            ByteArray(length).also { bytes ->
                var done = 0
                while (done < length) {
                    val count = Os.pread(it.fileDescriptor, bytes, done, length - done, offset + done)
                    if (count <= 0) throw IOException("Lecture SAF incomplète")
                    done += count
                }
            }
        }
    }

    /** Dump Forge opens the existing image as a transaction handle; it never creates a new image here. */
    fun create(path: String): Long {
        if (path != sourcePath) throw IOException("Écriture SAF limitée à l'image sélectionnée")
        val pfd = resolver.openFileDescriptor(source.uri, "rw")
            ?: throw IOException("Le fournisseur SAF n'autorise pas l'écriture aléatoire")
        val id = nextHandle.getAndIncrement()
        handles[id] = Handle(source.uri, pfd)
        return id
    }

    fun writeAt(id: Long, offset: Long, bytes: ByteArray) {
        if (offset < 0L || bytes.isEmpty() || bytes.size > 4 * 1024 * 1024) throw IOException("Plage d'écriture invalide")
        val handle = handles[id] ?: throw IOException("Transaction SAF fermée")
        val pfd = handle.descriptor ?: throw IOException("Descripteur SAF fermé")
        val size = Os.fstat(pfd.fileDescriptor).st_size
        if (offset > size || bytes.size.toLong() > size - offset) throw IOException("L'édition ne peut pas redimensionner l'image")
        var done = 0
        while (done < bytes.size) {
            val count = Os.pwrite(pfd.fileDescriptor, bytes, done, bytes.size - done, offset + done)
            if (count <= 0) throw IOException("Écriture SAF incomplète")
            done += count
        }
    }

    fun sync(id: Long) {
        val pfd = handles[id]?.descriptor ?: throw IOException("Transaction SAF fermée")
        Os.fsync(pfd.fileDescriptor)
    }

    fun close(id: Long) {
        handles[id]?.descriptor?.close()
        handles[id]?.descriptor = null
    }

    fun reopen(id: Long) {
        val handle = handles[id] ?: throw IOException("Transaction SAF inconnue")
        handle.descriptor?.close()
        handle.descriptor = resolver.openFileDescriptor(handle.uri, "rw")
            ?: throw IOException("Réouverture SAF impossible")
    }

    fun mkdir(path: String): Unit = throw IOException("Création de dossiers non exposée par le pont SAF d'image")
    fun renameNoReplace(from: String, to: String): Unit = throw IOException("Renommage non autorisé dans une édition en place")
    fun renameReplace(from: String, to: String): Unit = throw IOException("Renommage non autorisé dans une édition en place")
    fun remove(path: String): Unit = throw IOException("Suppression de conteneur non autorisée par le pont SAF")
    fun freeSpace(path: String): Long = 0L
}
