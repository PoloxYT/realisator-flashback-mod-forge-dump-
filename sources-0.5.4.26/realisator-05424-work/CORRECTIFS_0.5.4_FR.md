# Realisator 0.5.4 - export stabilisé et édition de keyframes

## Correctif export (priorité)

- La version 0.5.3 fermait l'écran de l'éditeur pendant l'export et redimensionnait directement le framebuffer du viewport. Cette intervention pouvait entraîner une image noire et aucune capture vidéo.
- La 0.5.4 garde désormais l'éditeur ouvert et le framebuffer du viewport à sa taille normale pendant la capture. Un framebuffer de sortie séparé reçoit **une copie OpenGL** de l'image déjà rendue, via `glBlitFramebuffer`. Ni les chunks ni les entités ne sont redessinés dans un pipeline concurrent.
- L'export n'intercepte plus la souris de l'éditeur, bloque les clics pendant l'encodage et accepte Échap pour annuler.
- Le viewport récupère automatiquement après un échec d'export (auparavant, `failed=true` pouvait rester bloqué et afficher du noir jusqu'au redémarrage).
- La première image est enregistrée avant FFmpeg dans `replay_videos/realisator_last_export_preview.png`. Le fichier de log peut être consulté dans `logs/latest.log`.

**Limite :** l'image provient du viewport à sa résolution actuelle, puis est rééchantillonnée à la résolution demandée. Cela vise d'abord la fiabilité de l'export, mais n'équivaut pas encore à un rendu 4K natif. L'export doit être validé sur une vraie session Minecraft avant d'être considéré comme garanti.

## Édition

- Sélection multiple : Shift+clic, Ctrl+clic ou encadré de sélection.
- Clic droit sur l'un des points sélectionnés pour ouvrir l'éditeur groupé.
- `Curve` affecte tous les points caméra/scalaires sélectionnés. Des offsets **relatifs** X/Y/Z, yaw/pitch/roll, FOV, valeur scalaire et temps (en ticks) sont proposés. Les valeurs individuelles sont conservées : par exemple X +3 déplace chaque point de +3.
- `P` : lecture/pause (et non plus activation de Preview). La touche V configurée dans Minecraft fonctionne encore pour lecture/pause.
- `Ctrl+X` : couper, `Ctrl+C` : copier, `Ctrl+V` : coller.
- `Ctrl+W` ou `Ctrl+Z` : annuler la dernière action sur les keyframes. `Ctrl+Y` ou `Ctrl+Shift+Z` : rétablir.
- L'historique mémorise jusqu'à 80 opérations dans la session. Il est réinitialisé au nouveau replay ; il n'est pas sauvegardé entre deux lancements.

## Sauvegarde persistante

- Sauvegarde **automatique toutes les 2 secondes si une modification a eu lieu**, ainsi qu'à la fermeture de l'éditeur et du replay.
- Fichiers JSON séparés dans le dossier `realisator_edits/` situé à côté du `.mcpr` original. Le nom combine celui du replay et un identifiant dérivé de son chemin complet.
- Sauvegarde des keyframes caméra, des pistes scalaires, du type d'interpolation, des marqueurs d'entrée/sortie, de la visibilité et activation des pistes et des overrides de blocs.
- **Ne supprimez pas ce dossier** : il contient le montage. Le `.mcpr` reste inchangé.
- En cas de JSON corrompu, la lecture signale l'erreur dans le log et interdit de réécrire ce JSON pendant la session, afin de ne pas détruire la seule sauvegarde.

## Interface adaptative

- Les fenêtres sont repositionnées et redimensionnées lors d'un changement de résolution ou d'échelle GUI, notamment en plein écran.
- Les fenêtres trop hautes sont rognées avec défilement de leur contenu.
- Sur les écrans étroits, la barre de menus condense « Player List », « Movement » et « Render Filter » dans « Panels ».

## Tests rapides

1. **Export** : afficher un terrain et des entités dans l'éditeur, puis exporter 3 secondes en 720p / 30 FPS / SSAA x1. Vérifier la vidéo ET `realisator_last_export_preview.png`.
2. **Annulation** : ajouter deux keyframes, les sélectionner, modifier leur interpolation via le panneau, `Ctrl+W`, puis `Ctrl+Y`.
3. **Couper/coller** : sélectionner des points, `Ctrl+X`, déplacer la tête de lecture, `Ctrl+V`.
4. **Persistance** : ajouter des keyframes, quitter entièrement Minecraft, relancer, rouvrir le **même replay au même emplacement**, vérifier les points et les réglages.
5. **Responsive** : ouvrir des panneaux, activer et désactiver le plein écran (F11), changer éventuellement l'échelle GUI, vérifier leur accessibilité.

## Vérifications réalisées lors de la création

- Syntaxe Java 17 analysée sur les 50 fichiers `.java` : zéro erreur syntaxique.
- Tests d'interpolation autonomes : 22/22.
- Tests de snapshots d'état et de restauration (base du undo/redo) : 9/9.
- **Compilation Forge 1.20.1 et test Minecraft NON réalisés** : l'environnement ne pouvait pas télécharger Gradle (échec réseau). Le résultat n'est donc pas annoncé comme validé en jeu.
