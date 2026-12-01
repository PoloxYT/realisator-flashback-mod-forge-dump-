# Realisator (phase 2)

Mod **client uniquement** pour Minecraft **Forge 1.20.1** : enregistrement de replays au format **.mcpr**,
caméra libre, éditeur de keyframes, filtres de rendu et export vidéo via ffmpeg.

Implémentation indépendante : aucun code, asset ni texte de Flashback ou de Replay Mod n'est repris.
Le format .mcpr suit la structure publiquement documentée (archive ZIP : `metaData.json`, `recording.tmcpr`, `markers.json`).

- Les anciennes clés de chat signées ne sont pas revalidées lors de la lecture hors ligne d’un replay.

## Compiler
1. JDK 17 + Gradle 8.1.1 (`gradle wrapper --gradle-version 8.1.1` génère `gradlew`), ou ouvrir le dossier dans IntelliJ.
2. `./gradlew build` -> jar dans `build/libs/`. `./gradlew runClient` pour tester.

## Enregistrer
- Automatique à l'entrée dans un monde/serveur (config `autoRecord`). Fichiers dans `.minecraft/replay_recordings`.
- Menu pause : pause / **sauvegarder avec un nom** / annuler. Sauvegarde auto en quittant (`autoSave`).
- **M** : pose un marqueur (position de la caméra comprise).
- **Récupération après crash** : au prochain affichage de l'écran titre, tout enregistrement interrompu est converti en `recovered_<date>.mcpr`.

## Lire et éditer
Bouton « Replays » de l'écran titre : le replay s'ouvre directement dans l'**éditeur**, organisé comme celui de Flashback.

- **Barre de menus** : File (Export Video, fermer) · Preferences | Player List · Movement · Render Filter | Hide (F1).
- **Vue** : cadrée au format de l'export (bandes noires). Clic droit maintenu + glisser pour regarder, vos touches de
  déplacement pour voler (sprint = rapide), molette = vitesse. La trajectoire de la caméra est tracée dans le monde (tirets jaunes),
  avec une petite caméra à chaque keyframe.
- **Panneau Visuals** (à droite, défilant) : GUI (chat, boss bar, titre, scoreboard, action bar), World (entités, joueurs, pseudos),
  Overrides (fog, FOV, time, roll avec champ numérique, météo), Other (règle des tiers, guide central, ratio, trajectoire).
  Les lignes grisées (blocs, particules, ciel, beacons, couleur du fog, vision nocturne, tremblement) ne sont pas encore gérées.
- **Timeline** (en bas) : boutons de transport (début, keyframe précédent, lecture, keyframe suivant, fin), règle zoomable,
  pistes Camera / FOV / Camera roll / Time of day / Rain / Fog ajoutées avec « Add Element », chacune avec **+** (ajouter un keyframe à
  la tête de lecture), **−** (supprimer le plus proche) et un interrupteur d'activation. Clic droit sur une piste : retirer. Barre rose =
  plage d'export, poignées glissables (Maj : accroche aux keyframes).
- **Keyframes** : clic = sélection, Ctrl/Maj + clic = multi-sélection, glisser = déplacer, double-clic = aller à la pose, clic droit =
  menu (éditer, aller à, interpolation, supprimer ; sur une zone vide : ajouter ici), Ctrl+C / Ctrl+V = copier-coller.
- **Mode de jeu en replay** : F3+F4 ouvre le sélecteur vanilla; le changement est appliqué localement au replay, sans commande envoyée à un serveur.
- **Raccourcis** : Espace lecture/pause · ← → ±1 tick (Ctrl : 5 ticks, Maj : 1 s) · ↑ ↓ keyframe précédent/suivant · K keyframe caméra ·
  Suppr effacer · Ctrl+A tout sélectionner · I / O point d'entrée / de sortie (avec Ctrl : effacer) · P aperçu · = / − zoom · F1 masquer l'interface · Échap fermer.
- **Fenêtres flottantes** : Export to video (résolution, ticks de début/fin, FPS, supersampling, conteneur, codec, encodeur, débit),
  Preferences (interpolation de toutes les keyframes caméra, enregistrement auto, chemin d'ffmpeg), Player List, Movement, Render Filter, édition de keyframe.
- **Hors éditeur** (Échap) : touches V, [ ], PgUp/PgDn, K, etc. (modifiables dans Options > Contrôles) ; G rouvre l'éditeur, X l'export.


## Performances
À l'ouverture d'un replay, un écran de chargement (une seule fois) décode les paquets, charge tous les chunks et prépare un
journal d'annulation des blocs. Ensuite, la timeline se parcourt sans coupure : avancer applique les paquets d'entités et de blocs,
reculer annule les blocs et rejoue seulement les paquets d'entités, le tout réparti sur plusieurs images (10 ms max par image).
Les sons, particules et messages sont ignorés lors des sauts. Un replay très long ou très étendu demande plus de mémoire.
La vue 3D est rendue dans une texture au format du cadre (au lieu d'être cachée derrière l'interface).
Les trois séparateurs (panneau Visuals, hauteur de la timeline, colonne des pistes) se redimensionnent à la souris.
La caméra suit automatiquement les keyframes quand on lance la lecture ou qu'on déplace la tête de lecture ;
un clic droit dans la vue (pour voler) reprend la main.

## Exporter
Ffmpeg doit être installé (PATH, ou `ffmpegPath` dans la config). Réglages : format, résolution (720p à 4K), FPS,
supersampling x1/x2/x4 (limité à 8192 px de côté), qualité.
Formats : MP4 H.264, **MP4 NVENC / AMD AMF / Intel QSV**, WebM VP9, GIF, séquence PNG. Seuls les encodeurs présents dans
votre ffmpeg sont proposés. Vidéos dans `.minecraft/replay_videos`. Échap pendant l'export pour l'annuler.
Désactiver Embeddium/Rubidium et les shaders pour exporter.

## Pas encore implémenté
Démarrage d'un enregistrement en cours de session, audio, keyframes Speed / Freeze / Timelapse, Track Entity par keyframe
(le suivi actuel est un mode libre, pas animable), copier/coller et sélection multiple de keyframes, filtre des particules
et des entités non vivantes, ciel transparent, WebP, dossiers dans la liste des replays.


- 0.5.4.21 : sélecteur de skin natif via AWT EDT et validation centralisée des FOV.
- 0.5.4.22 : validation de la plage rose après chargement du replay, bornage des poignées et protection du dessin contre les coordonnées hors écran.

- 0.5.4.23 : restauration des propriétés de skin historiques présentes plus tard dans le flux .mcpr, avant la création du profil joueur par Minecraft.


## 0.5.4.24

- Remplacement du sélecteur AWT/Swing des skins par un navigateur PNG intégré à l'interface Minecraft.
- Restauration directe des textures de skin enregistrées dans les propriétés `textures` des profils du replay, sans réutiliser le cache de skins en ligne indexé par UUID.
- Restauration du modèle `slim` / `default` enregistré avec la texture.
- Diagnostic explicite dans `latest.log` lorsqu'aucune propriété de texture historique n'est présente dans le flux de paquets.

## 0.5.4.25

- Masquage des pseudos de tous les joueurs du replay directement dans `EntityRenderer.shouldShowName` lorsque **Render Nametags** est désactivé. Le masquage ne dépend plus de la visibilité ou de l'occlusion du joueur.


## 0.5.4.26

- Ajout d’un second verrou directement dans `EntityRenderer.renderNameTag`, en plus du contrôle `shouldShowName`. Le nom d’un joueur du replay est annulé au point où la plaque est effectivement dessinée. Une ligne de diagnostic unique est écrite dans `latest.log` lorsque ce chemin vanilla est bloqué.
