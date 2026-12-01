# Realisator 0.5.4.18 — correction du crash BundleDelimiterPacket

## Diagnostic issu du log fourni

Le crash se produit dans `ReplayManager.applyPacket()` :

`java.lang.AssertionError: This packet should be handled by pipeline`

La classe fautive est `net.minecraft.network.protocol.BundleDelimiterPacket`. Le recorder est inséré avant `packet_handler` et peut donc observer les marqueurs qui encadrent les paquets groupés Netty. Ces marqueurs sont des éléments de transport, pas des paquets de jeu à transmettre directement à `ClientPacketListener`.

## Correctifs

- `RecordingSession.record()` ignore les marqueurs `BundleDelimiterPacket` au moment de l'enregistrement.
- `ReplayManager.classify()` les classe en `K_DROP` pour protéger les anciens `.mcpr` qui en contiennent déjà.
- `ReplayManager.applyPacket()` contient une garde supplémentaire avant tout appel à `Packet.handle()`.
- L'horloge d'export, le rendu `Native main (HQ)`, FFmpeg, les keyframes et les interpolations ne sont pas modifiés.

Les erreurs Oculus relatives à `BIOME_PALE_GARDEN` et les avertissements Embeddium/Oculus présents dans le même log sont distincts du crash fatal ci-dessus. Ils peuvent indiquer une incompatibilité du shaderpack avec les biomes disponibles, mais ne sont pas la cause de l'assertion dans `BundleDelimiterPacket`.

## Limite de validation

Les correctifs sont vérifiés dans le code source et les tests autonomes du projet. Une compilation Forge complète et un lancement Minecraft avec le modpack de l'utilisateur restent nécessaires pour valider l'intégration.
