# Realisator 0.5.4.17 - Plus de détails sans toucher au rendu HQ stable

Base : **0.5.4.16 Native main (HQ)**, confirmée fonctionnelle en jeu.

## Ce qui change

Uniquement l'encodage FFmpeg H.264 logiciel (`libx264`) et le formulaire d'export.
Le moteur Native main (HQ), `ViewportRenderer.java`, `Exporter.java`, le tick/replay, les keyframes et la synchronisation sont identiques à la 0.5.4.16.

Dans Export Video > Video Options :

- **Original (compatible)** : codec strictement identique à la 0.5.4.16 (mais le CRF reste modifiable).
- **Fine (HD)**, sélectionné par défaut : H.264 preset `slow`, tune `animation`, conversion BT.709 explicite, profil High, 4:2:0 compatible. Le CRF initial passe de 18 à 16.
- **Master (4:4:4)** : même compression de haute qualité, profil High 4:4:4. Conserve davantage d'informations de couleur aux contours nets de Minecraft. **Attention : tous les lecteurs et éditeurs n'acceptent pas le H.264 4:4:4**. Pour DaVinci/YouTube, préférer Fine et tester Master avant de l'utiliser en production.

Ces profils concernent uniquement **MP4 (H.264) / libx264** ; NVENC, AMF, QSV, VP9, PNG et GIF gardent leurs réglages précédents.

## Réglages recommandés

- Render pipeline : `Native main (HQ)`
- Minecraft en plein écran à la résolution physique souhaitée
- Résolution de sortie : 1920 x 1080 / 60 FPS
- Supersampling x1 pour préserver le chemin HQ validé
- Encoder : libx264
- Color/detail : `Fine (HD)`
- Quality (CRF) : 14 à 16 (plus petit = meilleure qualité / fichiers plus gros)
- Entity movement : Preview (vanilla)

Un codec ne peut pas ajouter des détails 3D que Minecraft n'a pas rendus. Les modes 4:4:4 et Fine améliorent la fidélité de compression et des contours colorés, pas la résolution du monde.

## Validation

Validation réalisée : trois encodages H.264 réels de 30 images, en modes Original, Fine et Master ; `ffprobe` confirme 30 images pour chacun et le profil `High 4:4:4 Predictive` pour Master. Les tests autonomes d’horloge, keyframes et annulation passent. La compilation Forge complète et le test Minecraft/Oculus/Embeddium restent non validés, faute de distribution Gradle téléchargeable dans cet environnement.
