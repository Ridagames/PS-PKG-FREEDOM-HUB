package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import android.system.Os
import androidx.documentfile.provider.DocumentFile
import java.io.IOException

/**
 * Accès SAF en écriture directe à un fichier source sélectionné.
 * Cette primitive ne crée, ne supprime, ne renomme et ne redimensionne jamais la source.
 */
internal class SafWritableSourceAdapter(context: Context, sourceUri: Uri) {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val source = DocumentFile.fromSingleUri(app, sourceUri)
        ?: throw IOException("Source SAF inaccessible")

    fun sourceSize(): Long {
        val descriptor = resolver.openFileDescriptor(source.uri, "rw")
            ?: throw IOException("Le fournisseur SAF n'autorise pas l'accès direct en lecture/écriture")
        descriptor.use { return Os.fstat(it.fileDescriptor).st_size }
    }

    fun readSourceRange(offset: Long, length: Int): ByteArray {
        if (offset < 0L || length < 0 || length > MAX_WRITE_BYTES) {
            throw IOException("Plage de lecture invalide")
        }
        val descriptor = resolver.openFileDescriptor(source.uri, "rw")
            ?: throw IOException("Le fournisseur SAF n'autorise pas l'accès direct en lecture/écriture")
        descriptor.use { pfd ->
            val fd = pfd.fileDescriptor
            val size = Os.fstat(fd).st_size
            if (offset > size || length.toLong() > size - offset) {
                throw IOException("Lecture refusée : la plage dépasse la taille de la source")
            }
            return ByteArray(length).also { readFully(fd, it, offset) }
        }
    }

    fun writeSourceRange(offset: Long, expected: ByteArray, replacement: ByteArray) {
        if (source.isDirectory) throw IOException("La source sélectionnée n'est pas un fichier")
        if (offset < 0L || expected.isEmpty() || expected.size != replacement.size ||
            replacement.size > MAX_WRITE_BYTES || offset > Long.MAX_VALUE - replacement.size.toLong()) {
            throw IOException("Plage d'écriture invalide")
        }

        val descriptor = resolver.openFileDescriptor(source.uri, "rw")
            ?: throw IOException("Le fournisseur SAF n'autorise pas l'écriture directe")
        descriptor.use { pfd ->
            val fd = pfd.fileDescriptor
            val size = Os.fstat(fd).st_size
            if (offset > size || expected.size.toLong() > size - offset) {
                throw IOException("Écriture refusée : la plage dépasse la taille actuelle de la source")
            }

            val current = ByteArray(expected.size)
            readFully(fd, current, offset)
            if (!current.contentEquals(expected)) {
                throw IOException("La source a changé depuis son inspection ; aucune écriture effectuée")
            }

            try {
                writeFully(fd, replacement, offset)
                Os.fsync(fd)
                val verify = ByteArray(replacement.size)
                readFully(fd, verify, offset)
                if (!verify.contentEquals(replacement)) throw IOException("La vérification après écriture a échoué")
            } catch (failure: Exception) {
                try {
                    writeFully(fd, expected, offset)
                    Os.fsync(fd)
                } catch (restoreFailure: Exception) {
                    throw IOException("Échec d'écriture et restauration impossible : source à vérifier immédiatement", restoreFailure)
                }
                throw IOException("Écriture annulée ; les octets d'origine ont été restaurés", failure)
            }
        }
    }

    private fun readFully(fd: java.io.FileDescriptor, buffer: ByteArray, offset: Long) {
        var done = 0
        while (done < buffer.size) {
            val count = Os.pread(fd, buffer, done, buffer.size - done, offset + done)
            if (count <= 0) throw IOException("Lecture incomplète de la source")
            done += count
        }
    }

    private fun writeFully(fd: java.io.FileDescriptor, buffer: ByteArray, offset: Long) {
        var done = 0
        while (done < buffer.size) {
            val count = Os.pwrite(fd, buffer, done, buffer.size - done, offset + done)
            if (count <= 0) throw IOException("Écriture incomplète de la source")
            done += count
        }
    }

    private companion object { const val MAX_WRITE_BYTES = 4 * 1024 * 1024 }
}
