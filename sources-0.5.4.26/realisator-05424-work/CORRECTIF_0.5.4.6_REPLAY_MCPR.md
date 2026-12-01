# Realisator 0.5.4.6 : export des mouvements enregistrés

## Diagnostic appuyé sur le `.mcpr` fourni

- `metaData.json` indique un enregistrement ReplayForge 0.1.0, Minecraft 1.20.1, identifiant du joueur local 50.
- `recording.tmcpr` contient 3 241 paquets et 535 paquets de téléportation absolue du joueur local (ID de paquet 0x68 dans ce fichier).
- Les paquets de mouvement du joueur sont horodatés à l’horloge murale, sans cadence garantie à 50 ms. Au moins huit intervalles sont inférieurs à 25 ms. Ex. 9 195, 9 200, 9 204, 9 208 ms : quatre positions successives en 13 ms.
- Le correctif 0.5.4.5 ne modifiait que les paquets *relatifs*, pas les `ClientboundTeleportEntityPacket` du joueur principal.

## Correctif

1. Lecture des `ClientboundTeleportEntityPacket` du joueur local pendant la préparation du replay (sans modifier les paquets ni leurs timestamps originaux).
2. Création d’une piste temporelle indépendante, avec régularisation locale des horodatages autour de 20 ticks/s, limitée aux séquences continues (pas de rééchantillonnage à travers les longues pauses ni les grandes téléportations).
3. Interpolation de la position (courbe cubique préservant les bornes), rotation angulaire sur l’arc le plus court, et positions à la cadence exacte des images vidéo.
4. Juste pendant `ViewportRenderer.renderLevel`, application temporaire de cette pose de l’acteur, puis restauration intégrale de sa position et de ses angles après le rendu, y compris si le rendu échoue.
5. Rendu des chunks, export FFmpeg, horloge vidéo et interpolation des keyframes inchangés.

## Limites

- L’amélioration concerne l’acteur qui correspond au joueur local enregistré (`meta.selfId`). Les autres joueurs ou entités animées nécessitent éventuellement des pistes de mouvement équivalentes, en tenant compte de leurs paquets relatifs.
- Le modèle peut encore présenter des variations de l’animation des jambes, car l’animation Minecraft dépend de ticks discrets. Le correctif cible d’abord la **position apparente** du personnage.
- La sortie doit être testée dans Minecraft. Les tests autonomes ne remplacent ni une compilation Forge complète ni un contrôle visuel de l’export.

## Validation

```powershell
.\gradlew.bat clean build
```

Tester le même extrait (7,05 à 11,5 secondes à 60 FPS). Garder le JAR 0.5.4.5 comme sauvegarde et ne pas installer les deux versions ensemble.
