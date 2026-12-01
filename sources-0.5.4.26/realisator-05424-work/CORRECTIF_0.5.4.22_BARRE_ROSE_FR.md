# Realisator 0.5.4.22 — sécurisation de la plage rose

## Défaut identifié dans le code

Les bornes d'entrée/sortie de la barre rose sont enregistrées dans le sidecar du replay. Elles étaient rechargées avant que la durée du replay soit connue, puis utilisées sans validation contre cette durée. Le déplacement des poignées ne bornait pas non plus les valeurs à la durée du replay.

Un sidecar ancien ou une plage enregistrée hors durée pouvait donc réintroduire le même état invalide à chaque ouverture.

## Correctifs

- Nettoyage des marqueurs négatifs invalides et des paires inversées lors du chargement du sidecar.
- Validation/clamp de la plage dès que le replay a fini son préchargement, avant l'ouverture de l'éditeur.
- Poignées de la barre rose limitées à la durée du replay, avec un intervalle minimal de 50 ms quand la durée le permet.
- Dessin de la barre et de ses poignées protégé contre les coordonnées hors écran et les débordements d'entiers.
- Fermeture d'un replay : sauvegarde du sidecar puis nettoyage de l'état de timeline en mémoire, afin de ne pas réutiliser les anciens marqueurs hors replay.
- Les plages caméra négatives ou inversées ne sont plus envoyées au calcul de durée d'export.

Les corrections skin/FOV de la 0.5.4.21 et les correctifs chat/F3+F4 précédents sont conservés.
