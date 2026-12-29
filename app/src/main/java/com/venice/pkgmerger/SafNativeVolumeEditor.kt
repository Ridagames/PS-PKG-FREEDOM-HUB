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
        val resolver = context.applicationContext.contentResolver
        val sourcePfd = resolver.openFileDescriptor(sourceUri, "rw")
            ?: throw IOException("Le fournisseur SAF n'autorise pas l'accès direct en lecture/écriture")
        var replacementPfd: ParcelFileDescriptor? = null
        try {
            ensureSeekable(sourcePfd, "source")
            val sourceFd = sourcePfd.detachFd()
            var replacementFd = -1
            var replacementLength = 0L
            try {
                if (replacementUri != null) {
                    replacementPfd = resolver.openFileDescriptor(replacementUri, "r")
                        ?: throw IOException("Fichier de remplacement inaccessible")
                    ensureSeekable(replacementPfd!!, "remplacement")
                    replacementLength = Os.fstat(replacementPfd!!.fileDescriptor).st_size
                    replacementFd = replacementPfd!!.detachFd()
                }
                val raw = try {
                    NativeEngine.editFilesystem(
                        sourceFd, replacementFd, context.cacheDir.absolutePath,
                        format, operation, internalPath, replacementLength
                    )
                } catch (failure: Throwable) {
                    closeDetached(sourceFd)
                    closeDetached(replacementFd)
                    throw failure
                }
                if (!raw.startsWith("OK:")) {
                    throw IOException(raw.removePrefix("ERROR: ").ifBlank { "Édition $format refusée" })
                }
                return JSONObject(raw.removePrefix("OK:"))
            } catch (failure: Throwable) {
                // If native invocation was never reached, these descriptors are still ours.
                if (replacementFd >= 0) closeDetached(replacementFd)
                throw failure
            }
        } finally {
            try { replacementPfd?.close() } catch (_: Exception) {}
            try { sourcePfd.close() } catch (_: Exception) {}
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
