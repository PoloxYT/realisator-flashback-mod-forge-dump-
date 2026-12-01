# Realisator 0.4.3 – Correctifs demandés

Cette archive contient le **projet source Forge Minecraft 1.20.1** à compiler. Elle ne contient pas de JAR recompilé.

## Changements

1. **Vue du joueur (POV)** : la caméra reste attachée à l'entité ciblée, mais son rendu 3D est supprimé quand elle est utilisée en première personne, pour éviter de voir l'intérieur de sa tête. La hotbar de spectate est dessinée dans la vue de l'éditeur et en plein écran. Son contenu ne peut être affiché que s'il figure dans les données du replay ; l'objet réellement tenu peut être affiché, mais l'inventaire complet d'autrui n'est pas systématiquement enregistré.
2. **Capture de souris** : dès l'arrivée dans l'éditeur et après un clic dans la vue, le code vérifie le mode GLFW réel à chaque rendu et remet la capture si Minecraft l'a relâchée à l'ouverture de l'écran. Échap libère le pointeur. Le point de départ est centré sur le cadre vidéo.
3. **Créatif hors ligne** : le mode sélectionné avec F3+F4 affecte les capacités et le statut « spectateur/créatif » du joueur-caméra. La sélection d'objets dans l'inventaire créatif est enregistrée localement au lieu d'être perdue dans le canal réseau simulé. Les clics de destruction/placement continuent à créer des Block Overrides. Le mode choisi reste actif lorsqu'un segment du replay recrée le joueur-caméra. Les placements complexes ou avec données de bloc (block entities) ne sont pas encore pris en charge complètement.
4. **Progression en bas de l'écran** : le HUD de timeline Realisator est désactivé hors de l'éditeur, pour éviter de recouvrir la hotbar du Créatif. Les indicateurs de timeline **dans** l'éditeur restent roses (#EB48B5). Les barres dessinées par d'autres mods peuvent subsister selon leurs identifiants ; certaines overlays d'autres mods de replay sont filtrées pendant une lecture Realisator.

## Compilation sous Windows / PowerShell

```
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat clean build
```

Si `BUILD SUCCESSFUL` apparaît, le JAR est créé dans `build\libs`.

## État de validation

Contrôles automatiques de cohérence des fichiers et de l'archive effectués.
**Compilation non effectuée sur l'environnement de préparation** : Gradle 8.1.1 tente de télécharger sa distribution et le réseau ne résout pas services.gradle.org. Il reste indispensable de valider la compilation Windows puis les comportements dans Minecraft.
