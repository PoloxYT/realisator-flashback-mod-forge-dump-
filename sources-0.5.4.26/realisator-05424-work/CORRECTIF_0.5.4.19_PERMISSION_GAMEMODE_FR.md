# Correctif Realisator 0.5.4.19 : permission du sélecteur de gamemode

## Symptôme

Dans un replay, Minecraft affiche `Unable to open game mode switcher; no permission` lorsque le sélecteur F3+F4 est demandé.

## Cause

Le joueur local du replay est créé sur une connexion cliente synthétique. Son niveau de permission reste normalement à 0, et le contrôle vanilla `hasPermissions(2)` refuse donc d'ouvrir le sélecteur.

## Correction

Ajout de `ReplayPermissionMixin` sur `LocalPlayer.getPermissionLevel()`. Le niveau minimal 2 est renvoyé uniquement lorsque `ReplayManager.isReady()` est vrai. En dehors d'un replay prêt, la méthode vanilla n'est pas modifiée. Le mixin `GameModeSwitcherMixin` existant continue d'appliquer le mode choisi localement au replay, sans envoyer de commande à un serveur.

## Portée

- Pas de changement de permissions en solo normal ou sur un serveur multijoueur.
- Pas de modification du moteur d'export, du rendu HQ ou des keyframes.
- La compilation Gradle complète doit encore être validée dans un environnement disposant de Gradle 8.1.1 et des dépendances Forge.
