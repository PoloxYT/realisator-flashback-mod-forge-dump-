# Correctif Realisator 0.5.4.21

## Sélecteur de skin

Le sélecteur Swing était construit et affiché depuis un thread secondaire. Les composants Swing/AWT doivent être créés et pilotés sur l'Event Dispatch Thread. En outre, `JFileChooser` n'utilisait pas la boîte de dialogue native Windows demandée.

Le code utilise désormais `java.awt.FileDialog`, lancé avec `EventQueue.invokeLater`. Le thread de rendu Minecraft n'est pas bloqué, un seul sélecteur peut être ouvert à la fois, et le fichier choisi est chargé sur le thread client.

## FOV

La valeur FOV des keyframes et les résultats de l'interpolation n'étaient pas validés de manière centralisée. `RenderEvents.onFov` transmettait directement la valeur à Minecraft. Les champs keyframe et les pistes scalar pouvaient donc fournir une valeur non finie ou hors plage, et les splines Smooth/Hermite pouvaient dépasser les valeurs de leurs keyframes.

Une validation commune borne désormais la FOV à 5–170 degrés et remplace les valeurs non finies par une valeur de repli sûre. Elle est appliquée à la construction des keyframes, à l'échantillonnage caméra, aux pistes FOV, aux overrides manuels et au dernier point d'entrée du rendu.

## Timeline

L'inspection de 0.5.4.20 n'a pas révélé de dépendance entre la plage rose et le hit-test/déplacement des keyframes : `hitKey` parcourt les keyframes de la piste sans consulter `Exporter.range()`, et `Drag.KEYS` calcule un décalage indépendant des points in/out. Le problème n'est donc pas attribuable à la plage rose à partir de ces sources seules. Il faut une reproduction vidéo ou un log ciblé avant de modifier cette logique.

## Vérifications

- À faire : compilation Gradle et essai dans Minecraft/Forge.
- La compilation n'est pas déclarée réussie tant que le wrapper Gradle et les dépendances ne sont pas disponibles.
