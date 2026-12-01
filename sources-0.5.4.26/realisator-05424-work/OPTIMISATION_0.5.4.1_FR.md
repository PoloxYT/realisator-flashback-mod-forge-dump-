# Realisator 0.5.4.1 : optimisation prudente depuis la version fonctionnelle 0.5.4

Cette archive est reconstruite **depuis la 0.5.4 fournie par l'utilisateur**, et non depuis la 0.5.5/0.5.6.

## Intouché : rendu des chunks, blocs et entités
- `ViewportRenderer.java` conservé tel quel, y compris son framebuffer d'aperçu.
- `Exporter.capture()` conserve son `glBlitFramebuffer()` du viewport vers la sortie.
- Aucun redimensionnement du framebuffer monde, aucun nouveau rendu 3D, aucun shader ajouté.
- Timeline, keyframes, sauvegardes et menus inchangés.

## Modifications précises
1. `FfmpegPipe.java` : écriture FFmpeg déplacée sur un thread dédié ; images copiées dans une petite file bornée, sans sauter les images ni modifier leurs timestamps. Le rendu attend si l'encodeur est trop lent.
2. `ExportSettings.java` : `maxBitrate=true` par défaut, ce qui active le mode qualité constante (CRF) déjà présent pour H.264.
3. `ExportFormat.java` : H.264 libx264 passe de `medium` à `fast`, pour une meilleure rapidité d'encodage à qualité CRF comparable (le fichier peut être plus volumineux).
4. `Exporter.java` : une erreur à la fermeture de FFmpeg n'affiche plus « export terminé ».

## Limites à connaître
- La qualité spatiale reste limitée par la **résolution de l'aperçu** : l'image exportée est agrandie, et ce correctif ne recrée pas les détails manquants.
- Le transfert `glReadPixels` bloque encore le GPU/CPU, et un encodeur plus lent que le producteur peut encore ralentir l'export. Le thread dédié optimise surtout le blocage pendant l'écriture des images.
- La régularité finale dépend aussi des données du replay et du temps de frame exporté.
- La compilation complète sous Forge/Minecraft et les tests en jeu ne sont pas réalisés dans cet environnement.

## Vérification conseillée
1. Sauvegarder le JAR 0.5.4 qui marche avant de changer.
2. Compiler avec `gradlew.bat clean build` sous Java 17 et mettre le JAR seul dans `mods`.
3. Exporter 5 secondes en 720p puis 1080p à 60 FPS, SSAA x1.
4. Vérifier que les chunks et personnages sont présents et que le film possède le nombre attendu d'images.
5. Pour améliorer visuellement les détails **sans toucher au moteur du mod** : agrandir la fenêtre Minecraft et la vue caméra de l'éditeur, et utiliser CRF 16 à 18. SSAA x2 ne recrée pas la géométrie manquante d'un aperçu trop petit.

## Validation autonome
`FfmpegPipe` compilé séparément avec Java et testé avec FFmpeg : 120 images RGBA -> MP4 H.264 -> 120 images décodables (320x180, 60 fps). Il ne s'agit **pas** d'une compilation Forge complète.
