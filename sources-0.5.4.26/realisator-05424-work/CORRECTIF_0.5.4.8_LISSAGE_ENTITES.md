# Realisator 0.5.4.8 : lissage temporel des entités

Base : **0.5.4.7**, sans remplacement du framebuffer, de la capture FFmpeg, de l'horloge vidéo, ni des keyframes.

## Pourquoi le mouvement pouvait encore saccader

La 0.5.4.7 reconstruisait une trajectoire pour chaque acteur et calculait une pose par image exportée. Mais cette trajectoire reposait encore sur les points reçus à environ 20 Hz. Les petites irrégularités de ces points pouvaient créer des changements de vitesse aux frontières des ticks, même dans un MP4 parfaitement encodé à 60 FPS.

## Ce qui change

- Ajout de **Export Video > Capture Options > Entity smoothing** :
  - `Off` : interpolation de la version 0.5.4.7, sans nouveau filtre.
  - `Light` : lissage léger (sigma 17 ms).
  - `Strong` : lissage renforcé (sigma 33 ms).
  - `Maximum` : lissage maximal (sigma 55 ms), **sélectionné par défaut**.
- Filtre gaussien symétrique appliqué à la position **et à la rotation des entités rendues**, échantillonné au temps exact de la vidéo. Il ne réécrit ni les paquets `.mcpr` ni l'état permanent du monde.
- La distance d'animation des jambes et leur vitesse utilisent la même fenêtre temporelle pour limiter les micro-saccades résiduelles.
- Préservation des téléportations véritables, des longues pauses et des poses au début/à la fin d'une piste grâce à des frontières de filtrage explicites.
- L'export continue à utiliser le **framebuffer stable de la 0.5.4**, sans modifier les chunks, les keyframes ou les réglages d'encodage.

## Tests exécutés

- `RecordedEntityMotionTest` : 219 assertions OK.
- `RecordedMotionBuilderTest` : 9 assertions OK.
- `RecordedEntitySmoothingTest` : 1 424 assertions OK, dont trajectoire bruitée à 60 FPS, ancrage des extrémités, téléportations et pauses.
- `VideoClockRegressionTest` : 8 430 assertions OK.
- `CameraPathRegressionTest` : 82 assertions OK.
- `TimelineUndoRegressionTest` : 9 assertions OK.
- Sur un **test artificiel**, la variation RMS de vitesse diminue avec le réglage de lissage (Maximum environ 87 % de moins que Off). **Ce chiffre ne prédit pas le gain obtenu sur une vidéo réelle.**

## Limites

Une trajectoire lissée peut légèrement arrondir les virages, surtout en Maximum. Passer sur `Strong` ou `Light` pour des actions rapides où il faut conserver la précision de mouvement. Les animations de mods basées sur une autre horloge ne sont pas nécessairement corrigées.

**La compilation intégrale Forge et l'essai en jeu restent non validés** : le wrapper Gradle n'a pas accès à `services.gradle.org` dans cet environnement (`UnknownHostException`).

Compilation sur Windows :

```powershell
.\gradlew.bat clean build
```

Conserver une copie du JAR 0.5.4.7 pour revenir en arrière au besoin. Un seul JAR Realisator doit être présent dans `mods`.
