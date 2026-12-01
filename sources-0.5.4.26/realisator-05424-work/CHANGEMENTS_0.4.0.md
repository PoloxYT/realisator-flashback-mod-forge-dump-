# Realisator 0.4.0 : corrections demandées

## Contrôles de la caméra
- Le curseur est capturé au démarrage de l’éditeur (GLFW_CURSOR_DISABLED). La souris reste mobile sans atteindre un bord de fenêtre.
- Échap libère le pointeur et permet de cliquer sur l'interface. Recliquer dans la vue recapture la souris.
- La fermeture de l'éditeur rétablit systématiquement le curseur normal.

## Menu des joueurs
- Raycast contre la **hitbox réelle**, sans agrandissement arbitraire de 0,18 bloc.
- Test de collision avec les blocs pour ne pas choisir un joueur derrière un mur.
- Le panneau s'ouvre avec clic droit depuis le pointeur libre (après Échap).

## F3+F4 / Créatif
- Le sélecteur de modes Minecraft d'origine est conservé. Un Mixin détourne uniquement son action en mode replay pour changer le mode **local** plutôt que d'envoyer une commande à un serveur inexistant.
- Mode Créatif : menu de l'éditeur retiré, vol/créatif autorisés, casse/pose simples interceptées localement et reportées dans « Block override ».
- Retour Spectateur : réouverture de l'éditeur.
- Attention : le monde de replay n'est pas un serveur complet. Inventaires, interactions de blocs complexes (coffres, blocs avec NBT) et stockage des overrides entre sessions ne sont pas garantis.

## Spectate
- La vue active utilise l'entité du joueur visé, comme la caméra vanilla en première personne. La caméra n'affiche plus le modèle de tête de cet acteur.
- Affichage d'une hotbar visuelle avec les slots connus et l'objet réellement tenu.
- Enregistrer le replay ne transmet normalement pas l'inventaire complet des **autres** joueurs : les slots non enregistrés resteront vides.

## Thème
- Accent central `#EB48B5`, boutons et curseurs roses, ancien indicateur de progression bleu passé au rose.
- Fonds teintés bleu transformés en gris anthracite neutres.

## Installation / compilation
JDK 17 requis pour Forge 1.20.1 et Gradle 8.1.1. Dans PowerShell Windows :

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat clean build
```

Le JAR est ensuite dans `build\libs` si la compilation réussit. **Compilation et essai en jeu non effectués dans cet environnement** (Gradle distant inaccessible). L'archive est une version source de travail, pas un JAR validé.
