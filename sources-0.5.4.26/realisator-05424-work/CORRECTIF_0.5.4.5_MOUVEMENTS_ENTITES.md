# Realisator 0.5.4.5 : diagnostic du clip et essai ciblé sur le mouvement des entités

Source : Realisator 0.5.4.4. Aucun changement au framebuffer, à l'encodage, à la caméra ni à l'horloge vidéo.

## Observations sur le clip fourni
- 267 images, 60 images/s, 4,45 s, 1920x1080 H.264.
- Le CSV trace une caméra continue, 60 horodatages/s et des signatures GPU distinctes.
- Sur les images où un personnage court, les mouvements sont moins réguliers que ceux du décor. Une analyse optique exploratoire voit des pics à environ 20 Hz, mais elle n'identifie pas à elle seule la cause.

## Hypothèse ciblée et modification
La lecture hors ligne utilise une horloge déterministe à 20 ticks/s. Minecraft applique à certains paquets de déplacement distant une interpolation réseau sur 3 ticks, prévue pour une connexion réelle. Des paquets d'un replay peuvent arriver plus souvent et l'entité doit « rattraper » en permanence.

Dans `ReplayEntityInterpolationMixin`, lors de l'export uniquement, la durée de l'interpolation des déplacements relatifs est remplacée par **un tick**. Le rendu du monde et la récupération des images restent inchangés. Les téléportations ne sont pas retouchées.

L'injection Mixin est volontairement facultative (`require = 0`) pour éviter un plantage au chargement si une combinaison de mappings/mods a transformé la méthode cible. Une injection non appliquée ne procure pas l'amélioration recherchée.

## Validation nécessaire
1. Compiler avec JDK 17 et `gradlew.bat clean build`.
2. Garder le même replay, les mêmes keyframes et les mêmes paramètres export que l'ancien MP4.
3. Exporter 5 secondes à 60 images/s, comparer la course du personnage et le décor.
4. Tester aussi un mouvement avec téléportation et les animations du mod Mocap.
5. Si le personnage reste saccadé, la piste suivante est de rééchantillonner explicitement les positions contenues dans les paquets `.mcpr`, ou d'examiner les animations dont l'horloge appartient à un autre mod.

Ce correctif n'a pas été exécuté en jeu ni compilé avec Forge dans l'environnement de préparation. Il est expérimental : conserver la 0.5.4.4 en sauvegarde.
