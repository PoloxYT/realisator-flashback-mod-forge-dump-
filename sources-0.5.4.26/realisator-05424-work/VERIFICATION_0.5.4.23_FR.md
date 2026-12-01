# Vérifications 0.5.4.23

- Test autonome du transfert d'une propriété `textures` historique vers un profil incomplet.
- Vérification qu'un profil qui possède déjà ses propres textures n'est jamais écrasé.
- Vérification qu'un UUID sans snapshot ne reçoit aucune texture.
- Vérification de l'archive `.mcpr` d'exemple : un premier paquet `ADD_PLAYER` pour le profil enregistré ne contient pas de propriété `textures`, tandis qu'un paquet ultérieur pour le même UUID en contient une.

La compilation Forge complète et le test en jeu restent à effectuer dans un environnement disposant de Gradle 8.1.1 et du JDK 17.
