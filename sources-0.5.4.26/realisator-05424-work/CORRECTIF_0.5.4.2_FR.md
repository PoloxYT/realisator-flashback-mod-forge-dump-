# Realisator 0.5.4.2 : fluidité des exportations

Base : 0.5.4.1, elle-même basée sur le ZIP original 0.5.4 fonctionnel. Le rendu des chunks, la capture et FFmpeg sont conservés.

## Cause identifiée

Dans `ClientEvents.onRenderTick`, le code forçait `ViewportRenderer.render(..., 0.0f)` pendant tout l’export. Le paramètre `partialTick` sert à interpoler les positions des entités entre les mises à jour du monde (souvent 20 TPS). Un `0.0f` constant peut produire une vidéo 60 FPS où les personnages s’animent par à-coups, malgré les 60 images présentes.

## Correction

`Exporter.beforeFrame` calcule maintenant le timestamp exact de chaque image exportée, en double précision, et son sous-tick dans l’intervalle de 50 ms. `ClientEvents` transmet ce `partialTick` au **même ViewportRenderer** que celui de la 0.5.4. Aucune modification de framebuffer, de parcours des chunks, ni du chemin FFmpeg.

## Limites importantes

Le correctif améliore l’interpolation des entités dont le replay contient des mises à jour de positions suffisantes. Il ne peut pas recréer des positions entre de gros trous de données enregistrées, ni accélérer le rendu effectif du GPU. Certains mods d’entités peuvent ignorer cette interpolation. Le temps des keyframes de caméra utilise déjà un échantillonnage par image.

## Validation sur PC

1. Compiler avec `./gradlew.bat clean build` dans PowerShell.
2. Vérifier les blocs et entités dans l’aperçu et la vidéo.
3. Exporter 5 secondes à 60 FPS en x1 : le mouvement des entités doit être plus fluide, sans ciel seul.
4. Tester aussi des panoramiques de caméra. Si **la caméra elle-même** continue à saccader, fournir le MP4 de 5 secondes et `latest.log` pour distinguer duplications d’images, keyframes ou limites du replay.

Compilation Forge et test Minecraft non réalisés dans cet environnement. Garder le JAR fonctionnel 0.5.4.
