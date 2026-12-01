# Correctif Realisator 0.5.4.20 : clés de chat expirées dans les replays

## Diagnostic du log fourni

À l’ouverture du replay, les paquets `ClientboundPlayerInfoUpdatePacket` sont rejoués par `ReplayManager.applyPacket()`. Ils contiennent les anciennes données `RemoteChatSession.Data` des joueurs enregistrés. Minecraft tente alors de valider les clés publiques de chat comme si les joueurs venaient de se connecter. Le log répète `ProfilePublicKey$ValidationException: Expired profile public key` dans `ClientPacketListener.initializeChatSession()`.

Ces clés ne sont pas nécessaires pour restaurer les joueurs dans une lecture locale : Realisator ne rejoue pas les messages de chat signés.

## Correction

Ajout de `ReplayChatSessionMixin` sur `ClientPacketListener.initializeChatSession(...)`. Tant qu’un replay est actif, cette seule étape est ignorée. Le paquet `ClientboundPlayerInfoUpdatePacket` continue d’être traité par vanilla : les profils, la liste des joueurs, les latences, les noms affichés et les modes de jeu restent actualisés. En dehors d’un replay, le comportement vanilla reste inchangé.

Le correctif conserve aussi `ReplayPermissionMixin` de la 0.5.4.19 pour le sélecteur F3+F4.

## Limite de diagnostic

Le fichier fourni montre les erreurs de validation répétées et une fermeture du monde client, mais ne contient pas de rapport de crash ni de marqueur `FATAL` permettant d’affirmer que cette exception est l’unique cause de la fermeture. Le correctif supprime précisément le chemin d’erreur chat identifié. Une nouvelle trace après essai sera nécessaire si le replay se ferme encore.

## Validation

La configuration Mixin et la structure de l’archive sont contrôlées. La compilation Forge complète et un lancement réel du jeu restent à vérifier, car le wrapper Gradle doit télécharger Gradle 8.1.1 et les dépendances.
