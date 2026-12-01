# Realisator 0.5.4.12 : essai de synchronisation inspire de Flashback

## Ce qui a été lu dans le vrai code de Flashback

- `ExportJob` met le serveur de replay au tick correspondant a l'image, puis
  declenche les ticks client necessaires, puis rend l'image avec le *partial
  tick* du film. Le tout avance par images de sortie, pas par horloge PC.
- Flashback controle un `DeltaTracker.Timer` et attend la synchronisation de
  son serveur de replay. Cela suppose son architecture `ReplayServer`.
- Flashback possede aussi une capture GPU asynchrone et une file d'encodage.

Realisator n'a pas de `ReplayServer` : il reconstruit un monde client depuis les
paquets `.mcpr`. Cette version reprend la discipline de synchronisation mais
ne copie PAS les classes de Flashback.

## Changements Reellement Apportes

1. `OfflineFramePlan` devient le plan de rendu immuable de chaque image : heure
   de video, tick complet, partie fractionnaire du tick, timestamp de sortie.
2. A chaque frontiere de 50 ms, Realisator applique **d'abord** les paquets
   du replay jusqu'a cette frontiere, puis fait exactement un tick client complet.
   C'est le meme ordre serveur -> client -> render qu'emploie l'export de Flashback.
3. Lorsqu'un tick Minecraft s'execute, `Minecraft.getFrameTime()` retourne 0
   et `getDeltaFrameTime()` retourne 1. Pendant le rendu il retourne le partial
   tick de la video, et le delta d'une image. Plus aucun echantillon du temps
   reel ne transite par ces deux fonctions pendant l'export.
4. Un preroll de 3 ticks prepare les precedentes positions des entites et les
   animations avant la premiere image demandee.
5. La mise en tampon GPU, l'export FFmpeg, la texture de l'aperçu et la
   compilation des chunks sont conserves depuis 0.5.4.11.

## Tests

Pour lancer les tests d'horloge sans charger Forge :

```powershell
$classes = Join-Path $env:TEMP 'realisator-offline-tests'
New-Item -ItemType Directory -Force $classes | Out-Null
javac --release 17 -d $classes src/main/java/dev/replayforge/export/VideoClock.java src/main/java/dev/replayforge/export/OfflineFramePlan.java tests/standalone/VideoClockRegressionTest.java tests/standalone/OfflineFramePlanRegressionTest.java
java -cp $classes VideoClockRegressionTest
java -cp $classes OfflineFramePlanRegressionTest
```

Compilation Forge (Java 17) : `./gradlew clean build`.

## Important

Ce correctif est experimental. Les tests d'horloge ne sont pas des tests de
rendu Minecraft. Le code a ete modifie pour reproduire la strategie temporelle
de Flashback mais n'est **pas** une reproduction de son serveur de replay ou de
sa capture d'enregistrements precis d'entites.

Comparer une meme sequence en mode Play et export a 60 FPS, entites Preview
(vanilla). Conserver le JAR 0.5.4.11 pour revenir en arriere si besoin.
