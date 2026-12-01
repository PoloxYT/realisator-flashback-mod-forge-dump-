# Correctif 0.5.4.23 — skins historiques des replays

## Cause identifiée

L'inspection d'un enregistrement `.mcpr` a montré deux mises à jour `ADD_PLAYER` pour le même UUID : la première ne contient aucune propriété `textures`, tandis qu'une mise à jour ultérieure contient bien la propriété `textures` signée du profil. Le lecteur les transmettait à Minecraft dans l'ordre chronologique. Le profil incomplet pouvait donc être initialisé en premier et déclencher la résolution de la skin actuelle du compte.

## Correction

Pendant la préparation du replay, Realisator parcourt les paquets `ClientboundPlayerInfoUpdatePacket` et collecte, pour chaque UUID, la première propriété `textures` réellement enregistrée. Avant de transmettre les paquets à Minecraft, il complète uniquement les profils `ADD_PLAYER` dépourvus de textures.

- Une texture déjà présente dans le paquet reste prioritaire.
- La valeur et la signature de la propriété historique sont copiées ensemble.
- Aucune skin n'est partagée entre deux UUID différents.
- Si le `.mcpr` ne contient aucune propriété `textures` pour un joueur, le correctif ne peut pas inventer son ancienne skin ; Minecraft garde alors son comportement habituel.

Le traitement est fait pendant la préparation, avant que Minecraft construise les `PlayerInfo`, afin que la skin historique soit disponible dès le premier affichage et pendant l'export.
