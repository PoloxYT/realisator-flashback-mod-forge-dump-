# Realisator 0.5.0 : refonte caméra, entrée souris et hotbar

## Corrections réellement effectuées dans les sources

- POV: `ReplayManager.followTick()` laisse `Minecraft#setCameraEntity(target)` gérer directement la position, la hauteur des yeux et l'orientation du joueur. La copie incorrecte de position sur la caméra fictive a été retirée. Après un seek, le joueur est retrouvé par UUID et la caméra est rattachée. `RenderPlayerEvent.Pre` masque uniquement la géométrie du joueur servant de caméra en première personne.
- Spectate et UI: l'éditeur ne réinitialise plus le spectate automatiquement lors de son `init` si l'on revient après un changement d'écran. La vue suit le joueur; la souris reste libre après le clic sur "Spectate first-person".
- Souris: la caméra libre lit les positions *virtuelles GLFW* à chaque frame (`glfwGetCursorPos` avec `GLFW_CURSOR_DISABLED`) et applique leurs deltas à la rotation. Aucune rotation ne dépend de `Screen.mouseMoved()` ou du clic droit maintenu. Après `Esc`, un clic dans le viewport recapture. Un clic droit en mode caméra capturée tente une sélection exacte au centre du cadre; un clic droit en mode curseur utilise le pixel choisi.
- Creative: `switchLocalMode` ferme l'écran UI en choisissant CREATIVE, conserve `editorMode` et réapplique mode et abilities si le replay remplace la caméra. `ClientEvents` veille à ne pas laisser l'éditeur intercepter les touches de jeu. L'ancien événement de modification locale des blocs garde les modifications isolées du replay.
- Hotbar: les nouveaux enregistrements Realisator écrivent `realisator/inventory.json` dans le ZIP `.mcpr`. Ils prennent un snapshot uniquement quand un des neuf slots du joueur local ou la case sélectionnée change. À la lecture, la hotbar POV affiche les snapshots au bon temps. Un replay ancien ou le replay d'un joueur distant sans données complètes montre la main connue, les autres cases restent vides. Format optionnel et rétrocompatible avec les vieux .mcpr.
- UI: pas de progress bar Realisator plein écran pendant la lecture, les accents codés en dur connus sont roses. La timeline complète reste uniquement dans l'éditeur.

## Limites

- **Aucune compilation Forge ou exécution Minecraft n'a pu être faite dans cet environnement**. Vérifier avec Java 17 + Forge 1.20.1 et renvoyer *la première erreur* de Gradle en cas d'échec.
- Les autres joueurs sur un serveur ne transmettent généralement pas leur inventaire entier aux clients; aucune archive préexistante ne permet de deviner les neuf cases non enregistrées. Seule la main est normalement récupérable.
- Les modifications de blocs du mode Creative gèrent actuellement l'état simple du bloc, pas l'intégralité de la NBT des BlockEntities (coffres, machines complexes).
- Une barre bleue émise par un autre mod chargé dans la même instance ne peut être supprimée avec certitude sans identifier ce mod; la barre HUD propre à Realisator est désactivée durant tous les replays.

## Vérification demandée

1. **Installer UN SEUL JAR** Realisator compilé (supprimer les versions précédentes du dossier `mods`). Lancer Minecraft en Java 17 et Forge 1.20.1.
2. `Esc` depuis la caméra doit libérer la souris. Cliquer le cadre doit la capturer de nouveau. Bouger sans clic droit doit tourner le regard.
3. En mode souris libérée, clic droit précis sur le joueur et bouton "Spectate first-person". Déplacer la timeline, vérifier l'absence de tête et les objets visibles.
4. F3+F4 > Creative : l'écran de l'éditeur disparaît, la main et E doivent être disponibles. Prendre une pierre dans l'inventaire et poser/casser; revenir en spectator.
5. Enregistrer **un nouveau replay** en changeant plusieurs fois de slot et de blocs; spectate le joueur local, vérifier la hotbar au fil du temps.
6. Vérifier la timeline : aucune barre bleue n'est dessinée par `Hud.java` en mode replay. Si elle est visible en jeu, prendre une capture d'écran pour identifier la couche exacte.

Compiler : `./gradlew.bat clean build` sous PowerShell dans le dossier `realisator`. JAR produit dans `build/libs/` uniquement en cas de `BUILD SUCCESSFUL`.
