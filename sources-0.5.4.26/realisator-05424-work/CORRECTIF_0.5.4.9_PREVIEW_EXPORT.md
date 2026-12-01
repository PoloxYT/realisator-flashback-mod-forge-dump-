# Realisator 0.5.4.9 : la fluidité de Play pendant l'export

## Diagnostic

En mode Play, ReplayManager.tick avance le temps de lecture par ticks de 50 ms. Au début de la frame (RenderTick.START), ReplayManager.pump applique les paquets reçus pendant le tick et Minecraft rend les positions intermédiaires avec son `partialTick`.

Avant cette version, l'export faisait autrement :
- `advanceTo` livrait les paquets à **chaque image** (par exemple, tous les 16,67 ms à 60 FPS), alors que la simulation n'avançait que tous les 50 ms ;
- les paquets étaient appliqués **avant** `tickEntities`, à l'inverse de l'ordre observé dans le chemin normal Play ;
- l'export remplaçait en plus les poses des acteurs par des interpolations reconstruites, qui pouvaient diverger du rendu de Play.

## Correction

1. L'export commence au tick vidéo entier précédent l'instant choisi.
2. A chaque frontière de tick : avance la simulation du monde, **puis** applique les paquets correspondant à la frontière de 50 ms. Plus de mise à jour de cible réseau à chaque sous-image.
3. La caméra continue de s'échantillonner au temps exact de chaque image avec la précision submilliseconde précédente.
4. Un réglage **Entity movement** permet :
   - **Preview (vanilla)** (par défaut) : mêmes interpolations d'entités que l'aperçu normal et aucune substitution de pose via les trajectoires reconstruites ;
   - **Reconstructed (test)** : ancien chemin d'interpolation pour effectuer une comparaison A/B si besoin.
5. Le réglage « Entity smoothing » concerne uniquement le mode Reconstructed ; il est sans effet sur Preview (vanilla).
6. Le moteur de capture du framebuffer stable de la 0.5.4 et le chemin de sortie FFmpeg sont conservés.

## Comment tester

1. `gradlew.bat clean build`
2. Ne garder que le nouveau JAR de Realisator dans `mods`.
3. Dans Export Video, sélectionner **Entity movement = Preview (vanilla)**.
4. Exporter **exactement la même plage de 4,45 s à 60 FPS et SSAA x1**.
5. Si les acteurs sont encore saccadés, refaire le même essai en **Reconstructed (test)** : les deux vidéos permettront de comparer l'interpolation Minecraft et celle issue des positions enregistrées.
6. Le CSV `replay_videos/realisator_last_export_timing.csv` indique maintenant le temps de paquets réellement appliqué (multiple de 50 ms), distinct du temps submilliseconde de l'image et de la caméra.

## Validation honnête

Le test autonome `PreviewCadenceRegressionTest.java` vérifie le découpage temporel (42 120 assertions pour plusieurs points de départ et FPS). Les tests autonomes antérieurs sur les keyframes, l'horloge, les trajectoires et l'annulation continuent de passer. Il n'a pas été possible de compiler le mod complet avec Forge ni d'exécuter le rendu Minecraft dans cet environnement (Gradle Wrapper essaie de télécharger des dépendances réseau indisponibles).

Cette modification cible la divergence entre Play et Export ; elle ne constitue pas une garantie de fluidité en jeu. Certaines animations propres aux autres mods peuvent encore dépendre d'horloges différentes.
