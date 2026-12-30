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
        Capability(Operation.ADD, true, "Création directe dans le dump sélectionné"),
        Capability(Operation.DELETE, true, "Suppression directe de fichiers, y compris les métadonnées d'identification ; dossiers non vides supprimés entrée par entrée"),
        Capability(Operation.REPLACE, true, "Remplacement direct à taille variable, sauvegarde mémoire et restauration vérifiée, 32 Mio maximum")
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
                Capability(Operation.REPLACE, true, "ShadowMountPlus : remplacement d'un fichier interne à taille identique, 32 Mio maximum ; chaîne FAT et bitmap d'allocation validés"),
                Capability(Operation.ADD, true, "Ajout de fichiers et dossiers ShadowMountPlus dans un répertoire existant ; run contigu NoFatChain, checksum/up-case/name hash validés, bitmap et PercentInUse actualisés ; aucun agrandissement du répertoire, 32 Mio maximum"),
                Capability(Operation.DELETE, true, "Suppression dans l'image ShadowMountPlus : fichiers et dossiers vides ; entry-set désactivé, clusters libérés dans FAT/bitmap, VolumeDirty et PercentInUse gérés ; références croisées protégées")
            )
            "ffpkg" -> listOf(
                Capability(Operation.INSPECT, true, "ShadowMountPlus PS5 : image disque UFS2 (format recommandé pour la plupart des jeux) ; superbloc recherché aux offsets standards"),
                Capability(Operation.REPLACE, true, "Image UFS2 ShadowMountPlus : par inode connu, blocs directs et indirects simple/double/triple validés, taille identique, 4 Mio maximum ; blocs de pointeurs et données contrôlés contre les alias, superbloc et inode revérifiés dans la transaction"),
                Capability(Operation.ADD, false, "Allocation UFS2 et groupes de cylindres non implémentés ; l'image reste lisible et montable, mais cet éditeur ne sait pas encore allouer un nouvel inode/bloc"),
                Capability(Operation.DELETE, true, "Fichiers réguliers et liens symboliques : entrée retirée du répertoire UFS2 et compteur de liens décrémenté ; inode et blocs non libérés, dossiers refusés")
            )
            "ffpfs" -> listOf(
                Capability(Operation.INSPECT, true, "ShadowMountPlus PS5 : image disque PFS (prise en charge expérimentale côté ShadowMountPlus) ; superbloc, inodes 32 bits et entrées de répertoire"),
                Capability(Operation.REPLACE, true, "Image PFS ShadowMountPlus uniquement si profil simple non signé/non chiffré, inode 32 bits, non compressé, blocs directs et single-indirect validés, taille identique, 4 Mio maximum ; blocs de pointeurs revérifiés, alias refusés ; variantes incompatibles refusées"),
                Capability(Operation.ADD, true, "Ajout direct lorsque les inodes, blocs contigus et entrées de répertoire disponibles le permettent ; sinon ajout conservé en attente puis reconstruction vérifiée dans un nouveau .ffpfs, original préservé"),
                Capability(Operation.DELETE, true, "Fichiers réguliers : record de répertoire compacté et compteur de liens décrémenté ; inode/blocs non récupérés, dossiers refusés ; images signées/chiffrées/inode64 refusées ; CRC/manifestes non recalculés")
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
