# Realisator 0.5.1 — interpolation des keyframes caméra

## Pourquoi le comportement précédent ne convenait pas
- **Smooth** appliquait `u*u*(3-2*u)` à chaque segment. Cette fonction a une vitesse dérivée nulle à `u=0` et `u=1`, et la caméra freinait donc jusqu'à s'arrêter à chaque keyframe intermédiaire.
- **Linear** calculait bien une droite, mais le menu **Preferences > Default interpolation** ne changeait que le type des prochaines keyframes. Les anciennes conservaient Smooth, d'où un changement sans effet visible.
- **Hermite** utilisait une formule Catmull-Rom sans tenir compte des écarts temporels entre keyframes.

## Nouveaux comportements
- **Linear** : droite entre deux positions successives. Position, orientation, FOV et roll varient linéairement avec le temps ; vitesse **constante dans chaque segment**. Lors d'un virage ou d'un changement de longueur/durée de segment, la direction/vitesse peut changer instantanément à une keyframe, c'est normal en Linear.
- **Smooth** : spline cubique de Hermite, tangentes estimées à partir des keyframes voisines avec prise en compte de leurs **vrais timestamps**. Entre deux segments Smooth, la tangente reste continue (classe C1). La caméra traverse les keyframes intermédiaires sans s'arrêter artificiellement.
- **Hermite** : variante avec tangentes plus courtes (facteur 0,65), courbe plus serrée. Les segments restent continus si tous deux sont Hermite.
- **Deux keyframes seulement** : Smooth suit volontairement la même droite que Linear, car il n'existe pas de point intermédiaire pour définir un virage. C'est mathématiquement attendu.

## Interface et sélection
- `Preferences > Camera interpolation` applique désormais le choix à **toutes** les keyframes caméra existantes et devient le défaut pour les nouvelles.
- Le raccourci de changement global d'interpolation hors éditeur fait la même chose.
- Pour mélanger plusieurs modes dans une trajectoire, sélectionner une keyframe et utiliser son champ `Curve` : son interpolation contrôle le segment **vers la suivante**.
- Les pistes d'effets FOV/pluie/heure/etc. ne sont pas modifiées par le réglage global caméra.
- Le même `CameraPath.sample(...)` est utilisé dans l'aperçu, la trajectoire affichée et l'export vidéo.

## Vérifications suggérées dans Minecraft
1. Placer trois keyframes (t=0, t=2s, t=4s) : (0,70,0), (10,70,0), (10,70,10).
2. Prévisualiser en **Smooth** : la caméra arrondit le virage et ne stoppe pas au point de 2 s.
3. Choisir **Linear** dans Preferences **sans recréer les keyframes** : le chemin devient deux segments droits et la vitesse dans chaque segment est constante.
4. Changer le mode de la deuxième keyframe via `Curve` puis visualiser la différence locale.
5. Tester une rotation de yaw 350° -> 10° et un espacement temporel inégal.
6. Exporter une séquence et contrôler que le trajet correspond à l'aperçu.

## Vérification de build
Les calculs d'interpolation, le changement global du mode et les chemins de rendu ont été vérifiés par **22 assertions exécutées avec Java 21** (test autonome : `tests\run_regression_tests.bat`, nécessite un JDK 17+).

La compilation complète Forge n'a **pas pu** être vérifiée dans cet environnement : le Gradle Wrapper tente de télécharger Gradle 8.1.1 depuis `services.gradle.org`, mais l'accès réseau est indisponible. Compilez avec `gradlew.bat clean build` sur votre ordinateur, où Gradle est déjà disponible.
