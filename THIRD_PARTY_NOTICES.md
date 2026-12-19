# Moteur de conversion tiers

## PS5 Dump Forge

Le convertisseur Android utilise le moteur Rust **PS5 Dump Forge** du projet
[quer3q/ps5-dump-forge](https://github.com/quer3q/ps5-dump-forge).

- Licence : GNU GPL v3 ou ultérieure (GPL-3.0-or-later).
- Révision utilisée par le workflow Android : `5fd2ce865fcf6d51f1f29f46b57d57fd22a94c70`.
- Le pont JNI propre à PS PKG Freedom Hub se trouve dans `native/ps5-engine/` et est lui aussi distribué sous GPL-3.0-or-later.
- Le workflow récupère la révision 0.7.0, ajoute le pont Android au workspace Cargo amont, applique l'adaptation Android de `renameat2` et compile la bibliothèque ARM64 intégrée à l'APK.
- Le code source amont correspondant est consultable à la révision exacte indiquée ci-dessus. Les adaptations Android et le pont JNI sont fournis dans ce dépôt et dans le workflow.

Le moteur est utilisé pour convertir des dumps et paquets de développement que l'utilisateur est autorisé à traiter. Les paquets retail protégés ne sont pas pris en charge par cette intégration.
