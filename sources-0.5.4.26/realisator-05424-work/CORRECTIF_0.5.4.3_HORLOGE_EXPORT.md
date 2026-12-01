# Realisator 0.5.4.3 : horloge d'export deterministe

## Problème visé

Les versions 0.5.4.1 et 0.5.4.2 écrivaient bien les images à la fréquence choisie,
mais la simulation du monde client (entités, block entities et animations de caméra)
continuait à avancer au rythme **réel** de Minecraft, même quand l'encodage vidéo
prenait beaucoup de temps. Un export 60 FPS qui calcule seulement quelques images
par seconde réelle faisait donc accélérer certaines animations et pouvait créer
une saccade entre les images exportées.

## Correctif

- Conserve le **ViewportRenderer et l'export framebuffer de la base 0.5.4**,
  qui rendent correctement les chunks, les blocs et les entités.
- Nouvelle `VideoClock` indépendante du framerate de Minecraft : frame n à
  `debutMs + n * 1000/fps`, sans horloge réelle ni saut de frame.
- Pendant l'export, les ticks de `ClientLevel` (entités/monde), de `Level`
  (block entities) et de `GameRenderer` sont suspendus lorsqu'ils proviennent
  de la boucle **réelle** de Minecraft.
- Ils sont déclenchés au contraire exactement tous les 50 ms de **temps vidéo**
  (20 ticks/s exportée), puis le rendu utilise le `partialTick` de l'image.
- L'export garde sa politique de transmission ordonnée des images vers FFmpeg :
  aucune image n'est supprimée pour rattraper le temps réel.
- `latest.log` trace `Export timing: ... video=... wall=... replayTicks=...`
  ainsi que `identicalGPUFrames=...` (simple indicateur, une scène statique
  peut naturellement produire des images identiques).

## Vérifications effectuées hors Minecraft

- `VideoClockRegressionTest` : 1410 assertions réussies pour 24/30/60/120 FPS.
- Tests des mouvements de caméra : 22 assertions réussies.
- Tests Undo/Redo des keyframes : 9 assertions réussies.
- Analyse syntaxique Java 17 : 54 fichiers analysés sans erreur de syntaxe.
- Aucun test de rendu Minecraft/Forge, ni compilation Forge complète n'a pu
  être exécuté : la distribution Gradle n'est pas accessible à cet environnement.

## Test de validation en jeu

1. **Garder une copie du JAR 0.5.4**, qui fonctionnait pour les chunks et entités.
2. Compiler `gradlew.bat clean build`, remplacer l'ancien JAR dans `mods`.
3. Exporter environ 5 secondes d'une scène avec **caméra et joueurs en mouvement**
   à 60 FPS, SSAA x1. Vérifier la durée en secondes dans le lecteur vidéo.
4. Ouvrir `logs/latest.log` et rechercher `Export timing:`.
   Pour 5 secondes et 60 FPS, `video` doit être voisin de `5.000s`,
   `writtenFrames` voisin de 300 et `replayTicks` voisin de 100.
   La valeur `wall` peut être très différente : c'est normal pour un export offline.
5. Si le problème persiste, joindre **un extrait de la vidéo produite et la ligne
   `Export timing`**. L'accélération vient alors potentiellement d'une animation
   particulière pilotée directement par le temps réel dans un autre mod.

Cette version ne prétend pas résoudre à elle seule les animations de mods qui
ignorent les ticks de Minecraft et utilisent explicitement l'horloge système.
L'augmentation de résolution native demandée précédemment n'est pas incluse,
pour ne pas réintroduire l'export "ciel seulement" des versions 0.5.5/0.5.6.
