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
internal data class SourceRangePatch(val offset: Long, val expected: ByteArray, val replacement: ByteArray)

internal class SafWritableSourceAdapter(
    context: Context,
    sourceUri: Uri,
    private val onProgress: (doneBytes: Long, totalBytes: Long, stage: String) -> Unit = { _, _, _ -> },
    private val baseOffset: Long = 0L,
    private val boundedLength: Long? = null
) {
    init {
        if (baseOffset < 0L || boundedLength?.let { it < 0L } == true) throw IOException("Fenêtre source invalide")
    }

    private fun absoluteOffset(offset: Long): Long = try { Math.addExact(baseOffset, offset) }
        catch (_: ArithmeticException) { throw IOException("Offset absolu source débordant") }

    private fun logicalSize(physicalSize: Long): Long {
        if (baseOffset > physicalSize) throw IOException("Fenêtre source hors fichier")
        val available = physicalSize - baseOffset
        val length = boundedLength ?: available
        if (length > available) throw IOException("Fenêtre source hors fichier")
        return length
    }
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val source = DocumentFile.fromSingleUri(app, sourceUri)
        ?: throw IOException("Source SAF inaccessible")

    fun sourceSize(): Long {
        val descriptor = resolver.openFileDescriptor(source.uri, "rw")
            ?: throw IOException("Le fournisseur SAF n'autorise pas l'accès direct en lecture/écriture")
        descriptor.use { return logicalSize(Os.fstat(it.fileDescriptor).st_size) }
    }

    fun readSourceRange(offset: Long, length: Int): ByteArray {
        if (offset < 0L || length < 0 || length > MAX_READ_BYTES) {
            throw IOException("Plage de lecture invalide")
        }
        val descriptor = resolver.openFileDescriptor(source.uri, "rw")
            ?: throw IOException("Le fournisseur SAF n'autorise pas l'accès direct en lecture/écriture")
        descriptor.use { pfd ->
            val fd = pfd.fileDescriptor
            val size = logicalSize(Os.fstat(fd).st_size)
            if (offset > size || length.toLong() > size - offset) {
                throw IOException("Lecture refusée : la plage dépasse la taille de la source")
            }
            return ByteArray(length).also { readFully(fd, it, absoluteOffset(offset)) }
        }
    }

    fun writeSourceRange(offset: Long, expected: ByteArray, replacement: ByteArray) {
        writeSourceSegments(listOf(SourceRangePatch(offset, expected, replacement)))
    }

    /**
     * Écrit plusieurs segments disjoints dans le même fichier source.
     * Tous les originaux sont vérifiés avant la première écriture ; en cas d'erreur,
     * les segments déjà écrits sont restaurés avant de rendre la main.
     */
    fun writeSourceSegments(patches: List<SourceRangePatch>) {
        if (patches.isEmpty()) throw IOException("Aucune plage à écrire")
        val ordered = patches.map { patch -> patch.copy(offset = absoluteOffset(patch.offset)) }.sortedBy { it.offset }
        var total = 0L
        var previousEnd = -1L
        for (patch in ordered) {
            if (patch.offset < 0L || patch.expected.isEmpty() ||
                patch.expected.size != patch.replacement.size ||
                patch.replacement.size > MAX_WRITE_BYTES ||
                patch.offset > Long.MAX_VALUE - patch.replacement.size.toLong()) {
                throw IOException("Plage d'écriture invalide")
            }
            if (previousEnd > patch.offset) throw IOException("Les plages d'écriture se chevauchent")
            previousEnd = patch.offset + patch.replacement.size
            total = try { Math.addExact(total, patch.replacement.size.toLong()) }
                catch (_: ArithmeticException) { throw IOException("Taille de transaction débordante") }
            if (total > MAX_TRANSACTION_BYTES) throw IOException("Transaction supérieure à 32 Mio")
        }

        val descriptor = resolver.openFileDescriptor(source.uri, "rw")
            ?: throw IOException("Le fournisseur SAF n'autorise pas l'écriture directe")
        descriptor.use { pfd ->
            val fd = pfd.fileDescriptor
            // Android Os does not expose flock on all supported API levels.
            // Expected-range preflight and post-write verification protect each transaction.
            synchronized(WRITE_LOCK) {
            val physicalSize = Os.fstat(fd).st_size
            val size = logicalSize(physicalSize)
            val originals = ordered.map { patch ->
                if (patch.offset > size || patch.expected.size.toLong() > size - patch.offset) {
                    throw IOException("Écriture refusée : une plage dépasse la taille actuelle de la source")
                }
                ByteArray(patch.expected.size).also { readFully(fd, it, patch.offset) }
                    .also { if (!it.contentEquals(patch.expected)) {
                        throw IOException("La source a changé depuis son inspection ; aucune écriture effectuée")
                    } }
            }

            var written = 0
            try {
                var completedBytes = 0L
                ordered.forEachIndexed { index, patch ->
                    written = index + 1
                    writeFully(fd, patch.replacement, patch.offset) { chunk ->
                        completedBytes = Math.addExact(completedBytes, chunk.toLong())
                        onProgress(completedBytes, total * 2L, "Écriture des données")
                    }
                }
                Os.fsync(fd)
                val sizeAfterWrite = Os.fstat(fd).st_size
                if (sizeAfterWrite != size) {
                    throw IOException("La taille de la source a changé pendant l'édition directe")
                }
                var verifiedBytes = 0L
                ordered.forEach { patch ->
                    val verify = ByteArray(patch.replacement.size)
                    readFully(fd, verify, patch.offset) { chunk ->
                        verifiedBytes = Math.addExact(verifiedBytes, chunk.toLong())
                        onProgress(total + verifiedBytes, total * 2L, "Vérification des données")
                    }
                    if (!verify.contentEquals(patch.replacement)) {
                        throw IOException("La vérification après écriture a échoué")
                    }
                }
            } catch (failure: Exception) {
                try {
                    for (index in written - 1 downTo 0) {
                        writeFully(fd, originals[index], ordered[index].offset)
                    }
                    Os.fsync(fd)
                    val restoredSize = Os.fstat(fd).st_size
                    if (restoredSize != size) {
                        throw IOException("La taille de la source n'a pas été restaurée")
                    }
                    ordered.forEachIndexed { index, patch ->
                        val verify = ByteArray(originals[index].size)
                        readFully(fd, verify, patch.offset)
                        if (!verify.contentEquals(originals[index])) {
                            throw IOException("La restauration d'une plage n'a pas pu être vérifiée")
                        }
                    }
                } catch (restoreFailure: Exception) {
                    throw IOException("Échec d'écriture et restauration impossible : source à vérifier immédiatement", restoreFailure)
                }
                throw IOException("Transaction annulée ; les octets d'origine ont été restaurés et vérifiés", failure)
            }
            }
        }
    }

    private fun readFully(
        fd: java.io.FileDescriptor,
        buffer: ByteArray,
        offset: Long,
        onChunk: (Int) -> Unit = {}
    ) {
        var done = 0
        while (done < buffer.size) {
            val count = Os.pread(fd, buffer, done, buffer.size - done, offset + done)
            if (count <= 0) throw IOException("Lecture incomplète de la source")
            done += count
            onChunk(count)
        }
    }

    private fun writeFully(
        fd: java.io.FileDescriptor,
        buffer: ByteArray,
        offset: Long,
        onChunk: (Int) -> Unit = {}
    ) {
        var done = 0
        while (done < buffer.size) {
            val count = Os.pwrite(fd, buffer, done, buffer.size - done, offset + done)
            if (count <= 0) throw IOException("Écriture incomplète de la source")
            done += count
            onChunk(count)
        }
    }

    private companion object { val WRITE_LOCK = Any(); const val MAX_WRITE_BYTES = 32 * 1024 * 1024; const val MAX_READ_BYTES = 64 * 1024 * 1024; const val MAX_TRANSACTION_BYTES = 32L * 1024 * 1024 }
}
