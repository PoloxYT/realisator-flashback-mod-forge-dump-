# Realisator 0.5.4.7 : trajectoires des entités et animations pendant l’export

Base : 0.5.4.6. Le framebuffer et le système FFmpeg stable restent strictement inchangés.

## Modifications
- Construction de trajectoires pour chaque entité enregistrée, à partir des paquets d’apparition, de déplacement relatif (unités 1/4096 bloc) et de téléportation absolue.
- Utilisation de la piste spécifique de la 0.5.4.6 pour le joueur local enregistré.
- Pose de rendu appliquée à toutes les entités actives, puis restaurée sans modifier le replay.
- Reconstruction de la phase d’animation des jambes à partir de la distance parcourue, plutôt que des ticks clients susceptibles de se désynchroniser.
- Sauvegarde et restauration des champs WalkAnimationState avant/après chaque image.
- Le replay et les chunks restent sur leur moteur d’export stable 0.5.4 ; les paquets d’origine ne sont jamais réécrits.

## Validation et limites
- Tests autonomes sur les trajectoires et transitions spawn/move/teleport ; test vidéo dans Minecraft requis.
- L’animation des mods qui emploient une horloge personnalisée peut encore être irrégulière.
- Le code n’est pas garanti compilable avec Forge tant que `gradlew build` n’a pas été exécuté.
- Les entités créées/supprimées plusieurs fois avec le même identifiant dans un segment ont une prise en charge limitée ; ce comportement est rare pour la plupart des replays.
