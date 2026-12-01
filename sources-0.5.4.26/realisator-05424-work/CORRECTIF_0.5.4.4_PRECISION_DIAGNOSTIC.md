# Realisator 0.5.4.4 : précision temporelle et diagnostic des micro-saccades

## Base

Cette version reprend intégralement Realisator 0.5.4.3, dont l'export montre bien les blocs, chunks et entités. Pas de nouveau framebuffer, pas de modification du pipeline FFmpeg ni du rendu du monde.

## Modifications

1. **Interpolation caméra fractionnaire** : `CameraPath.sample(keys, double milliseconds)` utilise le vrai instant de chaque image, plutôt que l'horodatage entier des paquets (arrondi vers le bas à la milliseconde). À 60 FPS, l'écart constant de 16,666... ms était auparavant réduit à une alternance de 16 et 17 ms. Position, orientation, FOV et roll en bénéficient.
2. **Pistes de valeurs sub-milliseconde** : même principe pour les pistes FOV, roll, météo, etc. Les changements d'heure en ticks demeurent nécessairement entiers.
3. **Horloge rationnelle pour simulation et paquets** : calculs exacts des frontières 50 ms sur des entiers afin d'éviter les erreurs d'arrondi flottant sur les frames clés.
4. **Diagnostic d'export détaillé** : `replay_videos/realisator_last_export_timing.csv` contient pour chaque image son temps exact en microsecondes, sa position caméra, le tick simulé et une signature de l'image issue du GPU. Chaque nouveau rendu remplace ce fichier. Il ne contient pas les textures de la vidéo.
5. Un analyseur autonome se trouve dans `tools/analyser_export.py`. Exemple, à lancer dans le dossier du projet :

```powershell
py tools\analyser_export.py "C:\Users\VOTRE_NOM\MultiMC\instances\MON_INSTANCE\.minecraft\replay_videos\realisator_last_export_timing.csv"
```

## Ce qui n'est PAS prouvé

Aucun test Minecraft avec ton modpack, et aucune vidéo exportée depuis celui-ci ne sont disponibles ici. L'accélération a été améliorée par la version précédente, mais le dernier résidu de saccade peut provenir d'autres causes : positions d'entités limitées par les paquets du replay, frames GPU effectivement répétées, mods de shaders, ou lecture de la vidéo. Le diagnostic sert à distinguer ces cas. Aucune promesse de 60 images uniques/s si les données source ou le rendu n'en permettent pas.

## Tests autonomes

`CameraPathRegressionTest`, `TimelineUndoRegressionTest`, `VideoClockRegressionTest` compilés en Java 17.

## Installation

`gradlew.bat clean build`, puis remplacer l'ancien JAR dans `mods`. Conserver une copie de la 0.5.4.3 fonctionnelle.
