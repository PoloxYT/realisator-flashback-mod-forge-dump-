# Realisator 0.2.0 (sources modifiées)

Projet Forge 1.20.1. Cette archive contient les **sources**, et non un JAR compilé.

## Changements
1. Caméra : le joueur est déjà placé en mode SPECTATOR dans ReplayManager.ensureCamera(). Le déplacement libre est désormais calculé à chaque rendu (delta en secondes), plutôt qu'à 20 ticks/s.
2. Espace démarre la lecture **uniquement** si le dernier clic concernait la timeline ; dans la vue caméra, Espace fait monter la caméra.
3. Accentuation GUI rose #EB48B5 (survol #FF75D0). **La police Arial exacte n'est pas fournie/activée** : le système de polices du client Minecraft charge toujours la police du jeu. Ne pas prétendre qu'Arial est déjà opérationnelle.
4. Un clic dans la vue active le contrôle par mouvement de souris sans maintenir le bouton droit ; un clic dans une autre zone restitue le contrôle aux panneaux. Échap libère le focus caméra. Le pointeur n'est pas capturé/recentré automatiquement : son mouvement est limité par les bords de la vue.
5. Sélection rectangulaire des keyframes par clic gauche + glisser sur l'arrière-plan des pistes. Maj/Ctrl préserve la sélection antérieure.
6. Icônes d'interpolation : losange=LINEAR, cercle=SMOOTH, carré=HERMITE. Clic droit sur une keyframe = fenêtre d'édition immédiate ; fenêtre plus étroite et champs regroupés ; bouton Delete en bas.
7. Lors d'une pause, le temps du monde est remis à sa valeur fixe à chaque tick. Mod affiché « Realisator », identifiant Forge `realisator`, fichiers lang/mixins déplacés et renommés.

Protection anti-récursion du chargement ReplayManager provenant du ZIP corrigé précédent conservée.

## Compiler sous Windows

- Utiliser JDK 17 pour la compilation du mod Forge 1.20.1.
- Exécuter `gradlew.bat build` depuis ce dossier une fois Gradle et les dépendances Forge accessibles à Internet.
- Le JAR doit apparaître sous `build/libs/realisator-1.20.1-0.2.0.jar` si la compilation réussit.
- Retirer l'ancien `replayforge-1.20.1-0.1.0.jar` du répertoire Minecraft `mods` avant d'installer Realisator.

**Important :** dans l'environnement où ces sources ont été modifiées, Gradle n'a pas pu être téléchargé (`UnknownHostException: services.gradle.org`), donc ni compilation réussie ni essai de démarrage Minecraft n'ont été effectués.
