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
internal data class SourceFileSegment(val sourceOffset: Long, val logicalOffset: Long, val length: Long)

internal class SafWritableSourceAdapter(
    context: Context,
    sourceUri: Uri,
    private val onProgress: (doneBytes: Long, totalBytes: Long, stage: String) -> Unit = { _, _, _ -> }
) {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val source = DocumentFile.fromSingleUri(app, sourceUri)
        ?: throw IOException("Source SAF inaccessible")

    fun sourceSize(): Long {
        val descriptor = resolver.openFileDescriptor(source.uri, "rw")
            ?: throw IOException("Le fournisseur SAF n'autorise pas l'accès direct en lecture/écriture")
        descriptor.use { return descriptorSize(it.fileDescriptor) }
    }

    fun readSourceRange(offset: Long, length: Int): ByteArray {
        if (offset < 0L || length < 0 || length > MAX_READ_BYTES) {
            throw IOException("Plage de lecture invalide")
        }
        val descriptor = resolver.openFileDescriptor(source.uri, "rw")
            ?: throw IOException("Le fournisseur SAF n'autorise pas l'accès direct en lecture/écriture")
        descriptor.use { pfd ->
            val fd = pfd.fileDescriptor
            val size = descriptorSize(fd)
            if (offset > size || length.toLong() > size - offset) {
                throw IOException("Lecture refusée : la plage dépasse la taille de la source")
            }
            return ByteArray(length).also { readFully(fd, it, offset) }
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
        val ordered = patches.sortedBy { it.offset }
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
            val size = descriptorSize(fd)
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
                val sizeAfterWrite = descriptorSize(fd)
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
                    val restoredSize = descriptorSize(fd)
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
                    val recovery = runCatching { persistOriginalSegments(ordered, originals) }.getOrNull()
                    val recoveryPath = recovery?.absolutePath ?: "sauvegarde de récupération impossible"
                    throw IOException(
                        "Échec d'écriture et restauration impossible : source à vérifier immédiatement. Sauvegarde des octets originaux : $recoveryPath",
                        restoreFailure
                    )
                }
                throw IOException("Transaction annulée ; les octets d'origine ont été restaurés et vérifiés", failure)
            }
            }
        }
    }

    /**
     * Écrit un fichier en flux dans une plage préallouée. Une sauvegarde disque complète
     * est créée avant la première écriture et sert à restaurer la plage en cas d'échec.
     */
    fun writeSourceFileRange(offset: Long, length: Long, replacementFile: java.io.File) {
        if (offset < 0L || length <= 0L || replacementFile.length() <= 0L ||
            replacementFile.length() > length || length > Long.MAX_VALUE / 2L) {
            throw IOException("Plage de fichier à écrire invalide")
        }
        val backup = java.io.File.createTempFile("source-range-rollback-", ".bin", app.cacheDir)
        var preserveBackup = false
        try {
            val descriptor = resolver.openFileDescriptor(source.uri, "rw")
                ?: throw IOException("Le fournisseur SAF n'autorise pas l'accès direct en écriture")
            descriptor.use { pfd ->
                val fd = pfd.fileDescriptor
                synchronized(WRITE_LOCK) {
                    val size = descriptorSize(fd)
                    if (offset > size || length > size - offset) {
                        throw IOException("La plage à écrire dépasse la taille actuelle de la source")
                    }
                    val originalDigest = java.security.MessageDigest.getInstance("SHA-256")
                    val backupStream = java.io.FileOutputStream(backup)
                    try {
                        val output = java.io.BufferedOutputStream(backupStream, 256 * 1024)
                        val buffer = ByteArray(256 * 1024)
                        var done = 0L
                        while (done < length) {
                            val count = minOf(buffer.size.toLong(), length - done).toInt()
                            val read = preadWithRetry(fd, buffer, 0, count, offset + done)
                            if (read <= 0) throw IOException("Sauvegarde incomplète de la plage source")
                            output.write(buffer, 0, read)
                            originalDigest.update(buffer, 0, read)
                            done = Math.addExact(done, read.toLong())
                        }
                        output.flush()
                        backupStream.fd.sync()
                    } finally {
                        backupStream.close()
                    }
                    if (backup.length() != length) throw IOException("Sauvegarde temporaire de la plage incomplète")
                    val originalHash = originalDigest.digest()
                    if (!java.security.MessageDigest.isEqual(originalHash, digestFile(backup))) {
                        throw IOException("Vérification SHA-256 de la sauvegarde de la plage échouée")
                    }
                    try {
                        val replacementDigest = java.security.MessageDigest.getInstance("SHA-256")
                        var written = 0L
                        replacementFile.inputStream().buffered(256 * 1024).use { input ->
                            val buffer = ByteArray(256 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                if (count.toLong() > length - written) throw IOException("Le fichier temporaire dépasse la plage exFAT réservée")
                                replacementDigest.update(buffer, 0, count)
                                writeAt(fd, buffer, count, offset + written)
                                written = Math.addExact(written, count.toLong())
                                onProgress(written, length * 2L, "Écriture du fichier en flux")
                            }
                        }
                        if (written != replacementFile.length()) throw IOException("Le fichier temporaire a changé pendant l'écriture")
                        val zeroBuffer = ByteArray(256 * 1024)
                        while (written < length) {
                            val count = minOf(zeroBuffer.size.toLong(), length - written).toInt()
                            replacementDigest.update(zeroBuffer, 0, count)
                            writeAt(fd, zeroBuffer, count, offset + written)
                            written = Math.addExact(written, count.toLong())
                            onProgress(written, length * 2L, "Complément des clusters en flux")
                        }
                        Os.fsync(fd)
                        if (descriptorSize(fd) != size) throw IOException("La taille de la source a changé pendant l'écriture")
                        val actualDigest = java.security.MessageDigest.getInstance("SHA-256")
                        var verified = 0L
                        val verifyBuffer = ByteArray(256 * 1024)
                        while (verified < length) {
                            val count = minOf(verifyBuffer.size.toLong(), length - verified).toInt()
                            val read = preadWithRetry(fd, verifyBuffer, 0, count, offset + verified)
                            if (read <= 0) throw IOException("Vérification incomplète du fichier écrit")
                            actualDigest.update(verifyBuffer, 0, read)
                            verified = Math.addExact(verified, read.toLong())
                            onProgress(length + verified, length * 2L, "Vérification SHA-256")
                        }
                        if (!java.security.MessageDigest.isEqual(replacementDigest.digest(), actualDigest.digest())) {
                            throw IOException("Vérification SHA-256 du fichier écrit échouée")
                        }
                    } catch (failure: Exception) {
                        try {
                            backup.inputStream().buffered(256 * 1024).use { input ->
                                val buffer = ByteArray(256 * 1024)
                                var restored = 0L
                                while (restored < length) {
                                    val count = input.read(buffer, 0, minOf(buffer.size.toLong(), length - restored).toInt())
                                    if (count <= 0) throw IOException("Sauvegarde de restauration tronquée")
                                    writeAt(fd, buffer, count, offset + restored)
                                    restored = Math.addExact(restored, count.toLong())
                                }
                            }
                            Os.fsync(fd)
                            if (descriptorSize(fd) != size) throw IOException("La taille de la source n'a pas été restaurée")
                            val restoredDigest = java.security.MessageDigest.getInstance("SHA-256")
                            var checked = 0L
                            val buffer = ByteArray(256 * 1024)
                            while (checked < length) {
                                val count = minOf(buffer.size.toLong(), length - checked).toInt()
                                val read = preadWithRetry(fd, buffer, 0, count, offset + checked)
                                if (read <= 0) throw IOException("Vérification incomplète de la restauration")
                                restoredDigest.update(buffer, 0, read)
                                checked = Math.addExact(checked, read.toLong())
                            }
                            if (!java.security.MessageDigest.isEqual(originalHash, restoredDigest.digest())) {
                                throw IOException("La restauration de la plage source n'a pas été vérifiée")
                            }
                        } catch (rollback: Exception) {
                            val recovery = retainRecoveryBackup(backup, "range")
                            preserveBackup = true
                            throw IOException(
                                "Échec d'écriture et restauration impossible : source à vérifier immédiatement. Sauvegarde originale conservée : ${recovery.absolutePath} (offset $offset, longueur $length).",
                                rollback
                            )
                        }
                        throw IOException("Écriture annulée ; la plage d'origine a été restaurée et vérifiée", failure)
                    }
                }
            }
        } finally {
            if (!preserveBackup) backup.delete()
        }
    }

    private fun writeAt(fd: java.io.FileDescriptor, buffer: ByteArray, length: Int, offset: Long) {
        var done = 0
        while (done < length) {
            val count = pwriteWithRetry(fd, buffer, done, length - done, offset + done)
            if (count <= 0) throw IOException("Écriture incomplète de la plage source")
            done += count
        }
    }

    /** Transaction en flux multi-segments pour les fichiers exFAT fragmentés. */
    fun writeSourceFileSegments(segments: List<SourceFileSegment>, replacementFile: java.io.File, totalLength: Long) {
        if (segments.isEmpty() || totalLength <= 0L || totalLength > Long.MAX_VALUE / 2L ||
            replacementFile.length() != totalLength) throw IOException("Transaction de remplacement en flux invalide")
        val ordered = segments.sortedBy { it.logicalOffset }
        var logicalCursor = 0L
        for (segment in ordered) {
            if (segment.sourceOffset < 0L || segment.logicalOffset != logicalCursor || segment.length <= 0L ||
                segment.length > totalLength - logicalCursor ||
                segment.sourceOffset > Long.MAX_VALUE - segment.length) {
                throw IOException("Cartographie de remplacement en flux invalide")
            }
            logicalCursor = Math.addExact(logicalCursor, segment.length)
        }
        if (logicalCursor != totalLength) throw IOException("Cartographie de remplacement incomplète")
        val physical = ordered.sortedBy { it.sourceOffset }
        for (index in 1 until physical.size) {
            if (physical[index].sourceOffset < physical[index - 1].sourceOffset + physical[index - 1].length) {
                throw IOException("Les segments physiques du remplacement se chevauchent")
            }
        }

        val backup = java.io.File.createTempFile("source-segments-rollback-", ".bin", app.cacheDir)
        var preserveBackup = false
        try {
            val descriptor = resolver.openFileDescriptor(source.uri, "rw")
                ?: throw IOException("Le fournisseur SAF n'autorise pas l'accès direct en écriture")
            descriptor.use { pfd ->
                val fd = pfd.fileDescriptor
                synchronized(WRITE_LOCK) {
                    val sourceLength = descriptorSize(fd)
                    ordered.forEach { segment ->
                        if (segment.sourceOffset > sourceLength || segment.length > sourceLength - segment.sourceOffset) {
                            throw IOException("Un segment du remplacement dépasse la source")
                        }
                    }
                    val originalDigest = java.security.MessageDigest.getInstance("SHA-256")
                    val backupStream = java.io.FileOutputStream(backup)
                    try {
                        val output = java.io.BufferedOutputStream(backupStream, 256 * 1024)
                        val buffer = ByteArray(256 * 1024)
                        for (segment in ordered) {
                            var done = 0L
                            while (done < segment.length) {
                                val count = minOf(buffer.size.toLong(), segment.length - done).toInt()
                                val read = preadWithRetry(fd, buffer, 0, count, segment.sourceOffset + done)
                                if (read <= 0) throw IOException("Sauvegarde incomplète d'un segment source")
                                output.write(buffer, 0, read)
                                originalDigest.update(buffer, 0, read)
                                done = Math.addExact(done, read.toLong())
                            }
                        }
                        output.flush()
                        backupStream.fd.sync()
                    } finally {
                        backupStream.close()
                    }
                    if (backup.length() != totalLength) throw IOException("Sauvegarde temporaire des segments incomplète")
                    val originalHash = originalDigest.digest()
                    if (!java.security.MessageDigest.isEqual(originalHash, digestFile(backup))) {
                        throw IOException("Vérification SHA-256 de la sauvegarde des segments échouée")
                    }
                    try {
                        val replacementDigest = java.security.MessageDigest.getInstance("SHA-256")
                        java.io.RandomAccessFile(replacementFile, "r").use { input ->
                            val buffer = ByteArray(256 * 1024)
                            for (segment in ordered) {
                                input.seek(segment.logicalOffset)
                                var done = 0L
                                while (done < segment.length) {
                                    val count = minOf(buffer.size.toLong(), segment.length - done).toInt()
                                    val read = input.read(buffer, 0, count)
                                    if (read <= 0) throw IOException("Fichier de remplacement temporaire tronqué")
                                    replacementDigest.update(buffer, 0, read)
                                    writeAt(fd, buffer, read, segment.sourceOffset + done)
                                    done = Math.addExact(done, read.toLong())
                                    onProgress(segment.logicalOffset + done, totalLength * 2L, "Écriture du remplacement exFAT")
                                }
                            }
                            if (input.length() != totalLength) throw IOException("Le fichier temporaire a changé pendant l'écriture")
                        }
                        Os.fsync(fd)
                        if (descriptorSize(fd) != sourceLength) throw IOException("La taille de la source a changé pendant le remplacement")
                        val actualDigest = java.security.MessageDigest.getInstance("SHA-256")
                        var verified = 0L
                        val buffer = ByteArray(256 * 1024)
                        for (segment in ordered) {
                            var done = 0L
                            while (done < segment.length) {
                                val count = minOf(buffer.size.toLong(), segment.length - done).toInt()
                                val read = preadWithRetry(fd, buffer, 0, count, segment.sourceOffset + done)
                                if (read <= 0) throw IOException("Vérification incomplète d'un segment écrit")
                                actualDigest.update(buffer, 0, read)
                                done = Math.addExact(done, read.toLong())
                                verified = Math.addExact(verified, read.toLong())
                                onProgress(totalLength + verified, totalLength * 2L, "Vérification SHA-256 exFAT")
                            }
                        }
                        if (!java.security.MessageDigest.isEqual(replacementDigest.digest(), actualDigest.digest())) {
                            throw IOException("Vérification SHA-256 du remplacement exFAT échouée")
                        }
                    } catch (failure: Exception) {
                        try {
                            backup.inputStream().buffered(256 * 1024).use { input ->
                                val buffer = ByteArray(256 * 1024)
                                for (segment in ordered) {
                                    var done = 0L
                                    while (done < segment.length) {
                                        val count = input.read(buffer, 0, minOf(buffer.size.toLong(), segment.length - done).toInt())
                                        if (count <= 0) throw IOException("Sauvegarde de restauration tronquée")
                                        writeAt(fd, buffer, count, segment.sourceOffset + done)
                                        done = Math.addExact(done, count.toLong())
                                    }
                                }
                            }
                            Os.fsync(fd)
                            if (descriptorSize(fd) != sourceLength) throw IOException("La taille de la source n'a pas été restaurée")
                            val restoredDigest = java.security.MessageDigest.getInstance("SHA-256")
                            val buffer = ByteArray(256 * 1024)
                            for (segment in ordered) {
                                var done = 0L
                                while (done < segment.length) {
                                    val count = minOf(buffer.size.toLong(), segment.length - done).toInt()
                                    val read = preadWithRetry(fd, buffer, 0, count, segment.sourceOffset + done)
                                    if (read <= 0) throw IOException("Vérification incomplète de la restauration")
                                    restoredDigest.update(buffer, 0, read)
                                    done = Math.addExact(done, read.toLong())
                                }
                            }
                            if (!java.security.MessageDigest.isEqual(originalHash, restoredDigest.digest())) {
                                throw IOException("La restauration des segments exFAT n'a pas été vérifiée")
                            }
                        } catch (rollback: Exception) {
                            val recovery = retainRecoveryBackup(backup, "segments")
                            preserveBackup = true
                            val manifest = runCatching {
                                persistSegmentManifest(recovery, ordered, totalLength)
                            }.getOrNull()
                            val manifestPath = manifest?.absolutePath ?: "carte des segments non créée"
                            throw IOException(
                                "Échec du remplacement et restauration impossible : source à vérifier immédiatement. Sauvegarde originale : ${recovery.absolutePath} ; carte de restauration : $manifestPath",
                                rollback
                            )
                        }
                        throw IOException("Remplacement annulé ; les données originales ont été restaurées et vérifiées", failure)
                    }
                }
            }
        } finally {
            if (!preserveBackup) backup.delete()
        }
    }

    private fun descriptorSize(fd: java.io.FileDescriptor): Long {
        try {
            Os.lseek(fd, 0L, android.system.OsConstants.SEEK_CUR)
        } catch (failure: Exception) {
            throw IOException("Le fournisseur SAF ne permet pas l'accès aléatoire requis", failure)
        }
        val statSize = Os.fstat(fd).st_size.coerceAtLeast(0L)
        val providerSize = source.length().coerceAtLeast(0L)
        if (statSize > 0L && providerSize > 0L && statSize != providerSize) {
            throw IOException("Les métadonnées SAF et le descripteur indiquent deux tailles différentes pour la source.")
        }
        return maxOf(statSize, providerSize)
    }

    private fun digestFile(file: java.io.File): ByteArray {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(256 * 1024).use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count == 0) continue
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest()
    }

    private fun retainRecoveryBackup(backup: java.io.File, kind: String): java.io.File {
        val retained = java.io.File(
            app.filesDir,
            "pspkg-$kind-recovery-${System.currentTimeMillis()}-${backup.name}"
        )
        return if (backup.renameTo(retained)) retained else backup
    }

    private fun persistSegmentManifest(
        backup: java.io.File,
        segments: List<SourceFileSegment>,
        totalLength: Long
    ): java.io.File {
        val manifest = java.io.File.createTempFile("pspkg-segments-recovery-", ".map", app.filesDir)
        try {
            val raw = java.io.FileOutputStream(manifest)
            try {
                val output = java.io.DataOutputStream(java.io.BufferedOutputStream(raw))
                output.writeInt(0x50535053)
                output.writeInt(1)
                output.writeLong(totalLength)
                output.writeUTF(backup.absolutePath)
                output.writeInt(segments.size)
                segments.forEach { segment ->
                    output.writeLong(segment.sourceOffset)
                    output.writeLong(segment.logicalOffset)
                    output.writeLong(segment.length)
                }
                output.flush()
                raw.fd.sync()
                output.close()
            } finally {
                runCatching { raw.close() }
            }
            return manifest
        } catch (failure: Exception) {
            manifest.delete()
            throw failure
        }
    }

    private fun persistOriginalSegments(
        patches: List<SourceRangePatch>,
        originals: List<ByteArray>
    ): java.io.File {
        if (patches.size != originals.size) throw IOException("Métadonnées de sauvegarde incohérentes")
        val recovery = java.io.File.createTempFile("pspkg-metadata-recovery-", ".bin", app.filesDir)
        try {
            val raw = java.io.FileOutputStream(recovery)
            try {
                val output = java.io.DataOutputStream(java.io.BufferedOutputStream(raw))
                output.writeInt(0x5053504B)
                output.writeInt(1)
                output.writeInt(patches.size)
                for (index in patches.indices) {
                    val original = originals[index]
                    output.writeLong(patches[index].offset)
                    output.writeInt(original.size)
                    output.write(original)
                }
                output.flush()
                raw.fd.sync()
                output.close()
            } finally {
                runCatching { raw.close() }
            }
            return recovery
        } catch (failure: Exception) {
            recovery.delete()
            throw failure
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
            val count = preadWithRetry(fd, buffer, done, buffer.size - done, offset + done)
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
            val count = pwriteWithRetry(fd, buffer, done, buffer.size - done, offset + done)
            if (count <= 0) throw IOException("Écriture incomplète de la source")
            done += count
            onChunk(count)
        }
    }

    private fun preadWithRetry(
        fd: java.io.FileDescriptor,
        buffer: ByteArray,
        bufferOffset: Int,
        length: Int,
        fileOffset: Long
    ): Int {
        var zeroReads = 0
        while (true) {
            val count = Os.pread(fd, buffer, bufferOffset, length, fileOffset)
            if (count != 0) return count
            zeroReads++
            if (zeroReads >= 8) throw IOException("Lecture SAF sans progression après plusieurs tentatives")
            try {
                Thread.sleep(10L)
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("Lecture SAF interrompue", interrupted)
            }
        }
    }

    private fun pwriteWithRetry(
        fd: java.io.FileDescriptor,
        buffer: ByteArray,
        bufferOffset: Int,
        length: Int,
        fileOffset: Long
    ): Int {
        var zeroWrites = 0
        while (true) {
            val count = Os.pwrite(fd, buffer, bufferOffset, length, fileOffset)
            if (count != 0) return count
            zeroWrites++
            if (zeroWrites >= 8) throw IOException("Écriture SAF sans progression après plusieurs tentatives")
            try {
                Thread.sleep(10L)
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("Écriture SAF interrompue", interrupted)
            }
        }
    }

    private companion object { val WRITE_LOCK = Any(); const val MAX_WRITE_BYTES = 32 * 1024 * 1024; const val MAX_READ_BYTES = 64 * 1024 * 1024; const val MAX_TRANSACTION_BYTES = 32L * 1024 * 1024 }
}
