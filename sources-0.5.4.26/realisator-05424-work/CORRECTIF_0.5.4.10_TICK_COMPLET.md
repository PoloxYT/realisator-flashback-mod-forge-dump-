# Realisator 0.5.4.10 : mêmes ticks client en Play et à l’export

## Le défaut concret corrigé

La version 0.5.4.9 faisait tourner son monde pendant l’export avec seulement quatre appels manuels : `gameRenderer.tick()`, `ClientLevel.tickEntities()`, `tickBlockEntities()` et `ClientLevel.tick()`. Ces quatre opérations ne sont **pas** équivalentes à un tick complet du client Minecraft : des systèmes de joueur, d’entités, d’animations, d’autres mods et des callbacks Forge peuvent manquer. Simultanément, le vrai `Minecraft.tick()` continuait de s’exécuter sur l’horloge réelle du PC, même si les méthodes de tick du monde étaient bloquées par des mixins.

## Modification

- Nouveau mixin `MinecraftExportClockMixin` : annule **l’ensemble** des ticks clients déclenchés par l’horloge réelle pendant l’export, au lieu de bloquer seulement une partie des sous-systèmes.
- L’export invoque désormais **le véritable `Minecraft.tick()`**, via l’accesseur `MinecraftAccess.rf$tick()` déjà présent dans le projet, exactement **une fois à chaque frontière de 50 ms de temps vidéo**.
- Une fois le tick complet terminé, `ReplayManager.advanceTo(...)` livre les paquets de replay à la frontière correspondante. Entre les ticks, Minecraft rend les positions avec le `partialTick` calculé pour l’image vidéo.
- L’horloge de la caméra reste indépendante de la fréquence de calcul réelle du GPU / de FFmpeg.
- Le rendu de la 0.5.4, les chunks, l’enregistrement MP4, les keyframes et le mode `Entity movement = Preview (vanilla)` ne sont pas modifiés.
- Ajout de `hostTicksDiscarded` dans les diagnostics de `latest.log` pour vérifier que les ticks supplémentaires de l’ordinateur sont bien exclus.

Cette version supprime l’ancienne simulation *partielle*, elle n’ajoute aucun filtre de lissage artificiel. Si certains mods animent leurs objets à partir du temps réel (`System.nanoTime()` par exemple) plutôt que des ticks Minecraft, ils peuvent avoir besoin d’une correction distincte.

## Vérification

1. Sauvegarder l’ancienne version 0.5.4.9.
2. Compiler : `gradlew.bat clean build` (Java 17).
3. Installer uniquement le nouveau JAR de Realisator.
4. Dans Export Video, `Entity movement = Preview (vanilla)`, 60 FPS et SSAA x1.
5. Exporter la même séquence qu’avant. Le log doit afficher `vanillaClientTicks` et `hostTicksDiscarded` ; les premiers doivent correspondre aux ticks de la durée vidéo, indépendamment du temps réel d’export.

**Limite de validation** : ces modifications sont vérifiées au niveau du code et de l’horloge autonome, mais le rendu dans Minecraft ne peut être garanti sans un essai dans le modpack réel. Il faut conserver l’ancien JAR comme solution de repli.
