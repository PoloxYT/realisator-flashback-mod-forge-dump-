# Realisator 0.5.4.26 — blocage direct des plaques de nom des joueurs

## Pourquoi un second verrou

Le correctif 0.5.4.25 bloquait `shouldShowName`, mais cela ne suffisait pas dans le cas signalé. Le nouveau correctif conserve ce filtre et ajoute un arrêt à l’entrée de `EntityRenderer.renderNameTag`, juste avant le rendu de la plaque de nom.

## Comportement

Pendant un replay, si **Render Nametags** est décoché, les plaques de nom des entités `Player` sont annulées directement dans le renderer vanilla. Les modèles des joueurs ne sont pas masqués. Le réglage reste réversible en recochant l’option.

## Diagnostic intégré

Au premier appel réellement bloqué, Realisator écrit une seule ligne dans `latest.log` :

`[Realisator] Disabled vanilla replay player nameplates (Render Nametags is off).`

Si des pseudos restent visibles sans cette ligne, ils ne passent pas par `EntityRenderer.renderNameTag` : il faudra alors identifier le mod ou le rendu alternatif qui les dessine au lieu de multiplier les injections à l’aveugle.

Version : 0.5.4.26 — Forge 1.20.1.
