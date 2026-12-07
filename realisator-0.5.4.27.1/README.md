# Realisator 0.5.4.27.1

Mod client pour Minecraft **Forge 1.20.1** : enregistrement et lecture de replays `.mcpr`, caméra libre, éditeur de keyframes, filtres de rendu et export vidéo via FFmpeg.

## Version
- Mod : **0.5.4.27.1**
- Minecraft : 1.20.1
- Forge : 47.x
- Java : 17

## Compiler
Depuis ce dossier, avec un JDK 17 :

- Windows : `gradlew.bat build`
- Linux/macOS : `./gradlew build`

Le JAR est généré dans `build/libs/`.

## Tests
Les tests de régression sont inclus dans `gradle check`. Pour les exécuter :

- Windows : `gradlew.bat check`
- Linux/macOS : `./gradlew check`

## Compatibilité des replays
La lecture des inventaires utilise les identifiants de registre des items plutôt que de supposer que les mods enregistrent leurs items dans le même ordre. Si un mod requis est absent, l'item correspondant ne peut pas être recréé fidèlement.

La plage d'export de la timeline est normalisée pour conserver une borne de début et une borne de fin cohérentes, y compris lorsque la borne de fin est déplacée vers la gauche.

## Structure
- `src/main/java` : code source du mod
- `src/main/resources` : métadonnées Forge, mixins et traductions
- `tests` : tests de régression
- `tools` : outils de diagnostic
