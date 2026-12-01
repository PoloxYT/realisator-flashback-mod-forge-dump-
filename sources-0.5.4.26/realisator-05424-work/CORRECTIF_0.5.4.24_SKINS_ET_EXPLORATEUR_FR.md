# Realisator 0.5.4.24 — Explorateur de skins et skins historiques

## Explorateur de fichiers

Le sélecteur AWT `FileDialog` est supprimé. Il était encore dépendant du système de fenêtres AWT et pouvait ne pas apparaître au-dessus de la fenêtre GLFW de Minecraft. Le choix du PNG se fait désormais dans un écran Minecraft : navigation dans les dossiers, accès au dossier utilisateur et aux lecteurs, liste des fichiers PNG, validation du format 64×64.

## Skins enregistrées dans le replay

Le pré-décodage inspecte les profils `ADD_PLAYER` de tous les paquets `ClientboundPlayerInfoUpdatePacket`. Pour chaque UUID, il récupère la propriété `textures` présente dans le flux du replay. Les profils initiaux sans texture sont toujours complétés avec le premier snapshot historique trouvé.

En complément, la texture PNG est téléchargée depuis l'URL immuable `textures.minecraft.net` contenue dans cette propriété, puis enregistrée comme texture dynamique propre à Realisator. Cette voie contourne le cache `SkinManager` de Minecraft, qui peut déjà contenir la skin actuelle pour le même UUID. L'URL est limitée à l'hôte `textures.minecraft.net` et convertie en HTTPS. Le modèle `slim` ou `default` est également conservé.

Les skins manuelles sélectionnées dans le navigateur ont priorité sur les skins historiques.

## Diagnostic

`latest.log` indique le nombre d'UUID avec propriétés de texture trouvées. Si aucune propriété n'existe dans le flux du `.mcpr`, la skin historique ne peut pas être reconstruite à partir de ces paquets. Un échec de téléchargement de la texture est aussi journalisé.

## Vérification de l'échantillon disponible

Le seul `.mcpr` présent dans les fichiers de travail est `2026-10-27_17-23-44.mcpr`. Son `metaData.json` annonce `generator: ReplayForge 0.1.0`, et non ReplayMod. Son flux contient néanmoins une propriété `textures` pour un UUID, avec une URL `textures.minecraft.net` et le modèle `slim`. Il permet de vérifier l'extraction d'une propriété historique, mais ne permet pas de certifier la compatibilité avec un enregistrement ReplayMod réel.

## Limite de compilation

La compilation Forge complète n'a pas pu être lancée : le wrapper Gradle doit télécharger Gradle 8.1.1 et l'accès réseau à `services.gradle.org` est indisponible dans cet environnement. L'archive livrée contient les sources, pas un JAR compilé.
