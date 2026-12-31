package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import org.json.JSONObject
import java.io.IOException

/** Passes seekable SAF descriptors to the format-native Rust editors without copying large images. */
internal object SafNativeVolumeEditor {
    fun edit(
        context: Context,
        sourceUri: Uri,
        format: String,
        operation: String,
        internalPath: String,
        replacementUri: Uri? = null
    ): JSONObject {
        if (replacementUri != null && replacementUri == sourceUri) {
            throw IOException("Le fichier de remplacement ne peut pas être l'image source elle-même")
        }
        val resolver = context.applicationContext.contentResolver
        val sourcePfd = resolver.openFileDescriptor(sourceUri, "rw")
            ?: throw IOException("Le fournisseur SAF n'autorise pas l'accès direct en lecture/écriture")
        var replacementPfd: ParcelFileDescriptor? = null
        try {
            ensureSeekable(sourcePfd, "source")
            if (replacementUri != null) {
                replacementPfd = resolver.openFileDescriptor(replacementUri, "r")
                    ?: throw IOException("Fichier de remplacement inaccessible")
                ensureSeekable(replacementPfd!!, "remplacement")
            }
            val replacementLength = replacementPfd?.let { pfd ->
                val descriptor = pfd.fileDescriptor
                val statSize = Os.fstat(descriptor).st_size.coerceAtLeast(0L)
                val providerSize = replacementUri?.let { uri ->
                    androidx.documentfile.provider.DocumentFile.fromSingleUri(context.applicationContext, uri)?.length()?.coerceAtLeast(0L)
                } ?: 0L
                if (statSize > 0L && providerSize > 0L && statSize != providerSize) {
                    throw IOException("Les métadonnées SAF et le descripteur indiquent deux tailles différentes pour le remplacement.")
                }
                val reportedSize = maxOf(statSize, providerSize)
                if (reportedSize == 0L) {
                    val probe = ByteArray(1)
                    if (preadWithRetry(descriptor, probe) > 0) {
                        throw IOException("Le fournisseur SAF ne rapporte pas la taille du fichier de remplacement ; opération refusée pour éviter un fichier tronqué.")
                    }
                }
                reportedSize
            } ?: 0L
            if (replacementLength < 0L) throw IOException("Taille du fichier de remplacement invalide")
            val replacementFd = replacementPfd?.detachFd() ?: -1
            val sourceFd = try {
                sourcePfd.detachFd()
            } catch (failure: Exception) {
                closeDetached(replacementFd)
                throw failure
            }
            val raw = try {
                NativeEngine.editFilesystem(
                    sourceFd, replacementFd, context.filesDir.absolutePath, sourceUri.toString(),
                    format, operation, internalPath, replacementLength
                )
            } catch (failure: LinkageError) {
                closeDetached(sourceFd)
                closeDetached(replacementFd)
                throw failure
            }
            if (!raw.startsWith("OK:")) {
                throw IOException(raw.removePrefix("ERROR: ").ifBlank { "Édition $format refusée" })
            }
            return JSONObject(raw.removePrefix("OK:"))
        } finally {
            try { replacementPfd?.close() } catch (_: Exception) {}
            try { sourcePfd.close() } catch (_: Exception) {}
        }
    }

    private fun preadWithRetry(fd: java.io.FileDescriptor, buffer: ByteArray): Int {
        var zeroReads = 0
        while (true) {
            val count = Os.pread(fd, buffer, 0, buffer.size, 0L)
            if (count != 0) return count
            zeroReads++
            if (zeroReads >= 8) throw IOException("Le fournisseur SAF ne permet pas de mesurer le fichier de remplacement.")
            try { Thread.sleep(10L) } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("Mesure du fichier de remplacement interrompue.", interrupted)
            }
        }
    }

    private fun ensureSeekable(pfd: ParcelFileDescriptor, label: String) {
        try {
            Os.lseek(pfd.fileDescriptor, 0L, OsConstants.SEEK_CUR)
        } catch (failure: Exception) {
            throw IOException("Le fournisseur SAF ne fournit pas un fichier $label à accès direct et aléatoire", failure)
        }
    }

    private fun closeDetached(fd: Int) {
        if (fd < 0) return
        try { ParcelFileDescriptor.adoptFd(fd).close() } catch (_: Exception) {}
    }
}
