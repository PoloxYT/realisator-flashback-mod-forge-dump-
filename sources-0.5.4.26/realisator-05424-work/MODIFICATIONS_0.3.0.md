# Realisator 0.3.0 : code source modifie

## Compiler avec Java 17

`Unsupported class file major version 69` correspond a Java 25, incompatible avec Gradle 8.1.1. Le `gradlew.bat` du ZIP privilegie automatiquement `C:\Program Files\Java\jdk-17` s'il existe sur Windows. Aucun changement de ton installation Java 25 n'est necessaire.

Depuis PowerShell, dans le dossier `realisator` :

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat --stop
.\gradlew.bat clean build
```

Le .jar ne sera present dans `build\libs` qu'apres compilation reussie.

## Joueurs

- Clic droit sur un joueur dans le viewport : popup avec UUID, Copy UUID, Spectate first-person, selection d'un PNG local 64x64 pour sa skin, et option Invisible during export.
- Le suivi Spectate colle le point de vue de la camera au joueur, compatible avec les keyframes.
- La transparence de preview est tentee via le rendu shader, mais elle depend des autres mods et reste a verifier dans Minecraft.

## Creative et Block override

- La camera n'est plus forcee en spectateur chaque tick. F3+F4 utilise le selecteur vanilla et les commandes locales interceptees dans la connexion de replay.
- En creatif, l'editeur se masque et le rendu passe en plein ecran. Le retour en Spectateur rouvre l'editeur.
- Clic gauche retire localement le bloc cible ; clic droit place le bloc correspondant a l'objet BlockItem tenu en main.
- Une piste Block override apparait automatiquement avec une keyframe au temps des modifications. On peut deplacer ses keyframes avec le systeme de glisser-deposer existant. Les blocs modifies sont egalement appliques durant l'export.
- LIMITES : seuls les placements simples sont geres, pas les placements multiblocs, proprietes d'orientation complexes, blocs avec NBT, ni le stockage des overrides sur disque apres fermeture de l'editeur. Certaines modifications concurrentes du replay peuvent entrer en conflit avec les overrides. Conserver une copie des enregistrements.

## Blocs et items moddes

- A partir des nouveaux enregistrements, `metaData.json` inclut une palette nommee des BlockStates (namespace, nom et proprietes) et des items.
- Le lecteur tente de remapper les identifiants numeriques : chunks, mises a jour de blocs, equipement des entites et paquets d'inventaire.
- Anciennes archives .mcpr : sans palette, impossible de retrouver de facon certaine les anciens IDs. L'effet n'est pas retroactivement garanti.
- Mod manquant : impossible de recreer ses blocs ou items, il faut reinstalle les mods requis.

## Etat de verification

Modifications des sources et verification de l'archive effectuees, mais compilation Forge et lancement Minecraft NON testes. Le Gradle Wrapper ne peut pas telecharger Gradle ici (UnknownHostException: services.gradle.org). Aucun JAR 0.3.0 n'est fourni ni annonce comme teste.
