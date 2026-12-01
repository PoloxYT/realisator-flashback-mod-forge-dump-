# Vérification Realisator 0.5.4.21

Tests autonomes exécutés avec `javac` et `java` :

- CameraPathRegressionTest : 82 vérifications réussies.
- FovRegressionTest : 409 vérifications réussies.
- TimelineUndoRegressionTest : 9 vérifications réussies.
- API AWT FileDialog : compilation isolée réussie.

La compilation Gradle complète n'a pas pu être lancée : le wrapper doit télécharger Gradle 8.1.1 depuis `services.gradle.org`, inaccessible depuis cet environnement (`UnknownHostException`). L'archive est un paquet de sources, pas un JAR compilé.

La manipulation des keyframes après réduction de la plage rose reste à reproduire : l'inspection statique ne montre pas de filtrage des keyframes par cette plage.
