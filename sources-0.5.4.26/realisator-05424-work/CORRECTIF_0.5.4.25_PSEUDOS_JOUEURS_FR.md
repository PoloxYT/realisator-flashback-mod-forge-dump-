# Realisator 0.5.4.25 — masquage global des pseudos des joueurs

## Problème

Le filtre de noms reposait uniquement sur `RenderNameTagEvent`. Selon le chemin de rendu utilisé, certains pseudos de joueurs du replay pouvaient encore apparaître, notamment lorsqu'ils étaient dessinés à travers les murs.

## Correction

Ajout de `ReplayNameTagMixin` sur `EntityRenderer.shouldShowName`.

Quand un replay est actif et que **Render Nametags** est désactivé, le renderer refuse désormais les noms de tous les objets `Player` avant même de décider si leur modèle ou leur nom est visible à l'écran. Le filtre ne dépend donc plus de la visibilité, de la distance ou de l'occlusion du joueur.

Le filtre Forge `RenderNameTagEvent` existant est conservé pour maintenir le comportement précédent sur les autres entités.

## Portée

- Tous les joueurs présents dans le replay sont concernés, y compris ceux hors champ ou derrière un bloc.
- Les modèles des joueurs restent affichés si **Render Players** est activé.
- Réactiver **Render Nametags** restaure le comportement normal.
- Hors replay, le rendu vanilla n'est pas modifié.

Version : `0.5.4.25` (Forge 1.20.1 / 47.3.0 / Java 17).
