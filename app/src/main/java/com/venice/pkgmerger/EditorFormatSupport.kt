package com.venice.pkgmerger

/** Source unique des capacités réellement disponibles pour l'éditeur. */
internal object EditorFormatSupport {
    enum class Operation { INSPECT, ADD, DELETE, REPLACE }
    data class Capability(val operation: Operation, val enabled: Boolean, val limit: String)

    /** Retail markers used by the direct PKG editor; only fake packages may be written. */
    fun isOfficialPs4Package(packageType: Int): Boolean = (packageType and Int.MIN_VALUE) != 0

    /** PS5 FIH byte 0x05 uses 0x80 for official packages. */
    fun isOfficialPs5Fih(flagsByte: Int): Boolean = (flagsByte and 0xFF) == 0x80

    fun forDump(): List<Capability> = listOf(
        Capability(Operation.INSPECT, true, "Dump PS4/PS5 identifié par sce_sys ; les métadonnées param.sfo/param.json peuvent aussi être supprimées"),
        Capability(Operation.ADD, true, "Ajout direct en flux dans le dump sélectionné, sans plafond fixe de taille ; création des dossiers parents et vérification SHA-256"),
        Capability(Operation.DELETE, true, "Suppression directe de fichiers, y compris les métadonnées d'identification ; dossiers non vides supprimés entrée par entrée"),
        Capability(Operation.REPLACE, true, "Remplacement direct à taille variable, sauvegarde temporaire sur disque, copie en flux et restauration SHA-256 vérifiée sans plafond fixe de taille")
    )

    fun forExtension(extension: String): List<Capability> {
        return when (extension.lowercase().removePrefix(".")) {
            "pkg" -> listOf(
                Capability(Operation.INSPECT, true, "Fake PKG PS4/PS5 : lecture, arborescence et extraction ; PKG retail exclus."),
                Capability(Operation.REPLACE, true, "Fake PKG : remplacement par reconstruction complète vers un nouveau fichier .pkg ; source originale conservée."),
                Capability(Operation.ADD, true, "Fake PKG : ajout de fichiers et création de dossiers par reconstruction complète vers un nouveau fichier .pkg ; source originale conservée."),
                Capability(Operation.DELETE, true, "Fake PKG : suppression de fichiers et dossiers par reconstruction complète vers un nouveau fichier .pkg ; source originale conservée.")
            )
            "exfat" -> listOf(
                Capability(Operation.INSPECT, true, "ShadowMountPlus PS5 : image disque exFAT ; format de compatibilité pour les jeux nécessitant un comportement de stockage externe ; volume brut ou partition MBR/GPT détectée"),
                Capability(Operation.REPLACE, true, "ShadowMountPlus : remplacement en flux sans plafond fixe de taille, à taille identique ; chaîne FAT et bitmap d'allocation validés, sauvegarde disque et restauration SHA-256"),
                Capability(Operation.ADD, true, "Ajout en flux sans plafond fixe de 32 Mio ; allocation contiguë NoFatChain (maximum technique de 1 000 000 clusters), checksum/up-case/name hash validés, bitmap et PercentInUse actualisés ; aucun agrandissement du répertoire"),
                Capability(Operation.DELETE, true, "Suppression dans l'image ShadowMountPlus : fichiers jusqu'à 100 000 clusters et dossiers vides ; entry-set désactivé, clusters libérés dans FAT/bitmap, VolumeDirty et PercentInUse gérés ; références croisées protégées")
            )
            "ffpkg" -> listOf(
                Capability(Operation.INSPECT, true, "ShadowMountPlus PS5 : image disque UFS2 (format recommandé pour la plupart des jeux) ; superbloc recherché aux offsets standards"),
                Capability(Operation.REPLACE, true, "Image UFS2 ShadowMountPlus : remplacement planifié par le moteur natif, avec lecture du fichier source en flux et journal de transaction récupérable ; taille et allocations validées par le planificateur UFS2"),
                Capability(Operation.ADD, true, "Ajout UFS2 planifié par le moteur natif avec allocateur par groupes de cylindres ; inode, blocs et entrée de répertoire gérés par le planificateur, sous réserve de l'espace disponible"),
                Capability(Operation.DELETE, true, "Suppression UFS2 planifiée par le moteur natif ; inode et blocs libérés pour les prochaines allocations lorsque le planificateur valide l'opération")
            )
            "ffpfs" -> listOf(
                Capability(Operation.INSPECT, true, "ShadowMountPlus PS5 : image disque PFS (prise en charge expérimentale côté ShadowMountPlus) ; superbloc, inodes 32 bits et entrées de répertoire"),
                Capability(Operation.REPLACE, true, "Image PFS ShadowMountPlus : remplacement planifié par le moteur natif avec lecture en flux et journal de transaction récupérable ; profils PFS incompatibles (signés, chiffrés ou inode64) refusés"),
                Capability(Operation.ADD, true, "Ajout planifié par le moteur natif PFS lorsque les inodes, blocs et entrées de répertoire disponibles le permettent ; sinon reconstruction de secours vers un nouveau .ffpfs, original préservé"),
                Capability(Operation.DELETE, true, "Suppression PFS planifiée par le moteur natif ; inode et étendue de blocs libérés pour les prochaines allocations ; profils signés, chiffrés ou inode64 refusés")
            )
            "ffpfsc" -> listOf(
                Capability(Operation.INSPECT, false, "Format volontairement exclu"),
                Capability(Operation.REPLACE, false, "Format volontairement exclu"),
                Capability(Operation.ADD, false, "Format volontairement exclu"),
                Capability(Operation.DELETE, false, "Format volontairement exclu")
            )
            else -> listOf(
                Capability(Operation.INSPECT, false, "Format non reconnu"),
                Capability(Operation.REPLACE, false, "Format non reconnu"),
                Capability(Operation.ADD, false, "Format non reconnu"),
                Capability(Operation.DELETE, false, "Format non reconnu")
            )
        }
    }
}
