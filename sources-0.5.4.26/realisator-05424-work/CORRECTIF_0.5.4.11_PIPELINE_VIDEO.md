# Realisator 0.5.4.11 - Essai de correction du pipeline d'export

Base: sources Realisator 0.5.4.10. Les keyframes, le rendu existant
`ViewportRenderer` (chunks/entites), l'horloge rationnelle des frames
et la simulation 20 TPS sont conserves.

## Constats concrets dans la 0.5.4.10

1. `Exporter.capture` appelait `glReadPixels(..., ByteBuffer)` sur le thread
   graphique, obligeant parfois le CPU a attendre la fin du rendu GPU.
2. `FfmpegPipe.write` pouvait allouer un nouveau `ByteBuffer` direct de plusieurs
   megaoctets lorsqu'un encodeur prenait du retard, au lieu d'attendre un des
   buffers existants : risque de surcharge et de pauses du GC.
3. `ViewportRenderer` passe le bon `partialTick` a `renderLevel`, mais des
   renderers de mods peuvent utiliser `Minecraft.getFrameTime()` et
   `Minecraft.getDeltaFrameTime()` qui suivent alors l'horloge REELLE de la
   machine, pas celle de la video.

## Modifications

- `AsyncGpuReadback.java` : trois PBO OpenGL et des fences. Chaque transfert
  GPU est lance sans attendre immediatement son resultat; les images sont
  recuperees dans leur ordre original deux/trois frames plus tard, puis
  transferees sans omission a FFmpeg. La derniere tranche est videe a la fin
  de l'export. Les captures du framebuffer de l'apercu ne changent pas.
- `FfmpegPipe.java` : pool fixe de quatre buffers de sortie. Une file pleine
  bloque en attente du buffer suivant au lieu d'en allouer continuellement.
- `MinecraftFrameTimeMixin.java` : pendant la preparation/rendu d'une frame
  export, `getFrameTime()` renvoie son partial tick video et
  `getDeltaFrameTime()` renvoie la progression 20/fps ticks/image.
- `Exporter.java` : rattache les diagnostics (CSV/signature/miniature) aux
  images enregistrees a l'instant de leur demande, meme apres lecture GPU
  differee. Les derniers transferts sont vides AVANT `FFmpeg.close()`.

## Verifications reellement faites hors Minecraft

- Analyse syntaxique du code Java par l'API `JavacTask.parse()` : 61 fichiers OK.
- Simulation de la file PBO : 10 images transmises dans l'ordre avec metadata
  correctes (test Java avec implémentations OpenGL factices).
- Pipeline FFmpeg : 180 images distinctes a 60 FPS encodees en MP4 ; ffprobe
  detecte 180 images et une duree de 3 secondes.
- JSON des mixins valide.

## Ce qui reste NON valide

Aucun build Forge complet ni test sous Minecraft sur cette machine : le wrapper
ne peut pas telecharger Gradle (`UnknownHostException`). La file PBO n'a ete
simulee qu'avec des stubs. Aucun gain de FPS ni fluidite du MP4 n'est garanti.
Le modpack et les moteurs d'animation tiers peuvent avoir d'autres horloges.

## Essai recommande

Conserver l'ancien JAR, compiler avec `gradlew.bat clean build`, exporter
le meme extrait a 60 FPS, SSAA x1 et `Entity movement: Preview (vanilla)`.
Si `MP4 (NVENC)` est propose et fonctionne, tester ce format pour reduire la
charge CPU de libx264 (NVIDIA RTX 3050). Si la fluidite finale reste mauvaise,
comparer exactement les images exportees ; le fait que la preview ralentisse
pendant un calcul offline ne prouve pas a lui seul un MP4 defectueux.
