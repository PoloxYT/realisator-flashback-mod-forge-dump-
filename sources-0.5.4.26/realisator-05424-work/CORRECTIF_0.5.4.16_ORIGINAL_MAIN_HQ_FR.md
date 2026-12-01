# Realisator 0.5.4.16 – rendu natif sans échange du framebuffer principal

Base : 0.5.4.12 (dernière version dont l’export était validé par le créateur).

## Pourquoi 0.5.4.13 et 0.5.4.15 ne rendaient que le ciel

Dans ces versions, la scène 3D était dessinée dans un TextureTarget temporaire qui remplaçait `Minecraft.mainRenderTarget`. Or les mods de shaders et d’optimisation peuvent conserver des références et des buffers de profondeur liés au framebuffer principal. Changer sa taille/son identité pendant un rendu n’est pas équivalent à changer la résolution d’un framebuffer de capture.

## Nouvelle voie Native main (HQ)

1. Conserver `mc.getMainRenderTarget()` (identité, attachments, cache shader).
2. Rétablir le rendu 3D à la taille physique de la fenêtre Minecraft.
3. Dessiner le monde **dans ce framebuffer original**, avec le même `GameRenderer.renderLevel` que l’aperçu.
4. Copier la couleur vers la texture du viewport par un `glBlitFramebuffer`. On capture ensuite cette texture, sans changer la synchronisation ou le code de FFmpeg de 0.5.4.12.
5. Le mode `Preview (safe)` utilise **exactement** le chemin original pour permettre le retour immédiat au rendu éprouvé.

Le rendu HQ est limité à la résolution réelle de la fenêtre (pas de SSAA 3D natif au-delà de cette taille). Pour une source 1080p, utiliser une fenêtre plein écran 1920 × 1080 et sélectionner `Native main (HQ)`.

## Réglages conseillés

- Fenêtre Minecraft 1920 × 1080 en plein écran
- Vidéo 1920 × 1080, 60 FPS, SSAA x1
- Export > Render pipeline : Native main (HQ)
- Entity movement : Preview (vanilla)
- CRF 16 ou 18, H.264

## Limites et validation

Cette version n’est pas compilée ni testée dans Minecraft/Oculus/Embeddium ici. L’architecture évite le swap du main target et ses problèmes de profondeur, mais il faut valider la sortie avec le modpack de l’utilisateur. Si Native main (HQ) échoue, utiliser Preview (safe) et conserver le JAR 0.5.4.12.
