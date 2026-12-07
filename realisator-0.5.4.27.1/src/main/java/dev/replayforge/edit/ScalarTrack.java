package dev.replayforge.edit;

/** Pistes de valeurs simples interpolées dans le temps. */
public enum ScalarTrack {
    TIME("Time of day"),   // ticks, 0-24000 (valeurs > 24000 autorisées pour passer plusieurs jours)
    RAIN("Rain"),          // 0 à 1
    FOG("Fog distance"),   // blocs
    FOV("FOV"),            // degrés
    ROLL("Camera roll");   // degrés

    public final String label;

    ScalarTrack(String label) { this.label = label; }
}
