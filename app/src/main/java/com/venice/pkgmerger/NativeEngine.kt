package com.venice.pkgmerger

internal interface NativeProgressCallback {
    fun onProgress(stage: String, done: Long, total: Long)
}

internal object NativeEngine {
    init {
        System.loadLibrary("ps5engine")
    }

    external fun inspect(sourcePath: String): String

    external fun inspectRemote(sourcePath: String, adapter: Any): String

    /** Lit les métadonnées NPDRM PS3 à distance sans copier le PKG en mémoire. */
    external fun inspectPs3Remote(sourcePath: String, adapter: Any): String

    /** Déchiffre un fichier PS3 indexé (limite native de 8 Mio). */
    external fun readPs3ItemRemote(sourcePath: String, adapter: Any, internalPath: String): ByteArray?

    /** Lit un bloc déchiffré borné d'un fichier interne PS3. */
    external fun readPs3ItemRangeRemote(sourcePath: String, adapter: Any, absoluteFileOffset: Long, fileOffset: Long, fileSize: Long, length: Int): ByteArray?

    external fun extractCover(sourcePath: String, adapter: SafSourceAdapter): String

    external fun readFileRange(sourcePath: String, adapter: SafSourceAdapter, internalPath: String, offset: Long, length: Int): ByteArray

    /** Écrase une plage existante après vérification des octets attendus ; ne redimensionne jamais la source. */
    external fun writeSourceRange(adapter: SafWritableSourceAdapter, offset: Long, expected: ByteArray, replacement: ByteArray): String

    /**
     * Applique une transaction multi-plages au fichier source sélectionné.
     * Les plages sont vérifiées puis écrites/restaurées par l'adaptateur SAF ;
     * aucune sortie ou copie de package n'est créée.
     */
    fun writeSourceSegments(adapter: SafWritableSourceAdapter, patches: List<SourceRangePatch>) {
        adapter.writeSourceSegments(patches)
    }

    /** Prépare une plage de remplacement de même taille dans un PKG existant. */
    external fun planPkgReplace(header: ByteArray, table: ByteArray, sourceSize: Long, entryId: Int, replacementSize: Long): String

    /** Prépare la suppression directe d'une entrée ordinaire du tableau PKG. */
    external fun planPkgDelete(header: ByteArray, table: ByteArray, sourceSize: Long, entryId: Int): String

    /** Calcule les plages physiques d’un remplacement exFAT à taille identique. */
    external fun planExfatReplace(boot: ByteArray, entrySet: ByteArray, fat: ByteArray, partitionOffset: Long, sourceSize: Long, logicalOffset: Long, replacementLength: Long): String

    external fun parseExfatDirectory(bytes: ByteArray): String

    /** Détecte le bitmap d'allocation actif d'un volume exFAT à une seule FAT. */
    external fun parseExfatAllocationBitmap(directory: ByteArray, clusterCount: Int): String

    external fun parseUfs2Superblock(bytes: ByteArray, imageOffset: Long, superblockOffset: Long): String

    external fun planUfs2InodeRange(superblock: ByteArray, inodeBytes: ByteArray, imageOffset: Long, superblockOffset: Long, sourceSize: Long, logicalOffset: Long, length: Long): String

    external fun parseUfs2Directory(bytes: ByteArray, inodeLimit: Long): String

    external fun ufs2InodeOffset(superblock: ByteArray, imageOffset: Long, superblockOffset: Long, inodeNumber: Long): String

    external fun planUfs2Replace(superblock: ByteArray, inodeBytes: ByteArray, imageOffset: Long, superblockOffset: Long, sourceSize: Long, replacementLength: Long): String

    external fun parsePfsSuperblock(bytes: ByteArray): String

    external fun parsePfsDirectory(bytes: ByteArray, inodeLimit: Long): String

    /** Éditeur format-natif UFS2/PFS avec allocation et journal de récupération. */
    external fun editFilesystem(
        imageFd: Int,
        replacementFd: Int,
        journalDirectory: String,
        journalKey: String,
        format: String,
        operation: String,
        internalPath: String,
        replacementLength: Long
    ): String

    external fun cancel()

    external fun convert(
        sourcePath: String,
        outputPath: String,
        targetFormat: String,
        innerFormat: String,
        patchBasePath: String,
        callback: NativeProgressCallback,
        adapter: SafOutputAdapter
    ): String

    /** Reconstruit un Fake PKG vers un nouveau fichier ; le PKG source reste intact. */
    external fun rebuildFakePkg(
        sourcePath: String,
        outputPath: String,
        editsJson: String,
        callback: NativeProgressCallback,
        adapter: SafOutputAdapter
    ): String

    /** Reconstruit une image PFS vers un nouveau .ffpfs ; la source originale reste intacte. */
    external fun rebuildPfs(
        sourcePath: String,
        outputPath: String,
        editsJson: String,
        callback: NativeProgressCallback,
        adapter: SafOutputAdapter
    ): String
}
