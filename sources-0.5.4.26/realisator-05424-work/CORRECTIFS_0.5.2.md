# Realisator 0.5.2 : export du monde

## Symptôme réparé dans le code

Les MP4/PNG de 0.5.1 pouvaient contenir le ciel ou une scène vide alors que le trajet de caméra était correct. La cause structurelle est que le mixin MinecraftMixin annulait le Minecraft#runTick normal pendant l’export, en appelant directement GameRenderer#renderLevel sans la boucle complète de rendu du jeu. Ceci pouvait empêcher les tâches GPU, les sections compilées, les entités et les autres étapes du moteur d’être traitées normalement.

## Refonte

- Désactivation du mixin qui annulait `Minecraft#runTick`.
- `ClientEvents.onRenderTick(START)` demande à `Exporter.beforeFrame` de synchroniser les paquets du replay, positionner la caméra et les effets.
- Le **rendu vanilla complet** produit l’image, au lieu d’un `renderLevel()` isolé.
- `GameRendererMixin` récupère l’image à `render(TAIL)` depuis la FBO de sortie puis l’envoie à FFmpeg.
- Les uploads et reconstructions de chunks continuent normalement d’être gérés par Minecraft. Une phase de préparation de 120 images maximum est ajoutée lorsque le moteur signale des sections non finalisées.
- Avertissement dans `latest.log` si la caméra se trouve dans un chunk absent du replay.
- Les changements d’interpolation 0.5.1 sont préservés.

## Validation sur ton PC

1. Dans le dossier `realisator`, exécute `.\gradlew.bat clean build` sous PowerShell.
2. Ne laisse qu’un JAR Realisator dans `mods`.
3. Ouvre un replay qui montre normalement des chunks, joueurs et blocs dans la fenêtre de prévisualisation.
4. Fais un export court de 3 secondes, en 720p, 30 FPS, SSAA x1, idéalement au milieu des chunks enregistrés.
5. Vérifie que le fichier vidéo affiche le terrain, les entités et le trajet caméra, et que `latest.log` ne contient pas `Export camera in an unloaded chunk`.
6. Si le problème persiste, joins `logs/latest.log`, les paramètres d’export et une capture d’une frame exportée.

**Limite :** compilation Forge et test Minecraft/FFmpeg impossibles dans cet environnement (dépendances Gradle indisponibles). La correction est fondée sur le code source, mais doit être confirmée avec un rendu en jeu. Un replay ne peut pas afficher les chunks et entités qu’il n’a jamais enregistrés.
