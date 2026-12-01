# Realisator 0.5.3 - export utilise le framebuffer de l'aperçu

## Pourquoi la 0.5.2 pouvait encore exporter uniquement le ciel

L'aperçu de l'éditeur rend les chunks et les entités dans un `TextureTarget` via `ViewportRenderer.render()`. En revanche, la 0.5.2 créait un SECOND framebuffer et remplaçait `Minecraft.mainRenderTarget`, puis capturait à la fin de `GameRenderer.render()`. Le rendu de cet autre framebuffer n'était pas nécessairement identique à celui de l'aperçu.

## Ce qui change

- `Exporter` n'alloue plus son propre `TextureTarget` et ne modifie plus `Minecraft.mainRenderTarget`.
- Au RenderTick START, `Exporter` applique d'abord l'instant et la pose des keyframes ; ensuite `ViewportRenderer.render()` dessine dans le framebuffer **déjà utilisé par l'éditeur**, mais aux dimensions d'export (y compris SSAA) ; `Exporter.afterViewportFrame()` lit ce FBO immédiatement avant l'interface.
- `GameRendererMixin` ne capture plus l'export au TAIL de `GameRenderer.render`.
- La capture sauvegarde la toute première image sous `replay_videos/realisator_last_export_preview.png` (petit diagnostic 320px, indépendant de FFmpeg).
- `latest.log` contient `Realisator export 0.5.3`, les dimensions d'export, et les coordonnées/disponibilité du chunk de la caméra au premier rendu.
- Le reste de la logique de replay, de la caméra et des interpolations 0.5.1 reste inchangé.

## Installation

```powershell
.\gradlew.bat clean build
```

Installer UN SEUL JAR Realisator dans le dossier mods. Contrôler que le log indique `Realisator export 0.5.3` pendant le test.

## Test rapide

1. Ouvrir un replay où le terrain et les acteurs sont visibles dans l'éditeur.
2. Faire un export de 3 secondes, 1280x720, 30fps, SSAA x1.
3. Vérifier la vidéo et `replay_videos/realisator_last_export_preview.png`.
4. Si la vidéo est vide mais le PNG contient des blocs, le problème est après la capture / dans FFmpeg.
5. Si le PNG est vide lui aussi, consulter `logs/latest.log` (chercher `Export first rendered frame`, `Viewport rendering failed`, `Realisator export 0.5.3`) et l'envoyer avec le PNG.

## Vérifications effectuées

- 22 tests Java des interpolations réussis.
- Contrôles statiques : l'export lit `ViewportRenderer.frameTarget` et ne remplace pas le framebuffer principal ; les interpolations 0.5.1 sont inchangées.
- Impossible de compiler tout Forge sur cet environnement : le wrapper ne peut pas joindre `services.gradle.org` (`UnknownHostException`).
- Tests réels dans Minecraft / FFmpeg non effectués ici. Ce correctif ne peut pas être garanti avant validation par un essai en jeu.
