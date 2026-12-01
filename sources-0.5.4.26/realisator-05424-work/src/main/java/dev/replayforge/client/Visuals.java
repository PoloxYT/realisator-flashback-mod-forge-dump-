package dev.replayforge.client;

import dev.replayforge.playback.ReplayManager;
import dev.replayforge.edit.Fov;
import net.minecraft.client.Minecraft;

/** État du panneau « Visuals » : éléments d'interface et de monde affichés, surcharges manuelles et repères. */
public final class Visuals {
    // GUI (décoché = masqué, comme dans l'éditeur de Flashback)
    public static boolean chat, bossBar, titleText, scoreboard, actionBar;
    // World
    public static boolean entities = true, players = true, nametags = false;
    // Overrides
    public static boolean ovFog, ovFov, ovTime, ovRoll;
    public static double vFog = 128, vFov = 70, vTime = 6000, vRoll = 0;
    /** 0 = pas de surcharge, 1 = dégagé, 2 = pluie, 3 = orage. */
    public static int weather = 0;
    // Other
    public static boolean thirds, center, keepAspect = true, showPath = true;

    private static boolean prevFog, prevFov, prevRoll;

    private Visuals() {}

    public static void reset() {
        chat = bossBar = titleText = scoreboard = actionBar = false;
        entities = players = true;
        nametags = false;
        ovFog = ovFov = ovTime = ovRoll = false;
        prevFog = prevFov = prevRoll = false;
        weather = 0;
        thirds = center = false;
        keepAspect = true;
        showPath = true;
    }

    /** Vrai si l'élément d'interface vanilla (identifié par son chemin) doit être masqué. */
    public static boolean overlayHidden(String path) {
        return (path.contains("chat") && !chat)
                || (path.contains("boss") && !bossBar)
                || (path.contains("title") && !titleText)
                || (path.contains("scoreboard") && !scoreboard)
                || (path.contains("record") && !actionBar);
    }

    /** Applique les surcharges cochées ; une surcharge décochée libère la valeur qu'elle contrôlait. */
    public static void applyManual(Minecraft mc) {
        if (ovFov) { vFov = Fov.clamp(vFov, Fov.DEFAULT_DEGREES); ReplayManager.fovOverride = (float) vFov; } else if (prevFov) ReplayManager.fovOverride = 0f;
        prevFov = ovFov;
        if (ovRoll) ReplayManager.roll = (float) vRoll; else if (prevRoll) ReplayManager.roll = 0f;
        prevRoll = ovRoll;
        if (ovFog) ReplayManager.fogEnd = (float) vFog; else if (prevFog) ReplayManager.fogEnd = 0f;
        prevFog = ovFog;
        if (mc.level == null) return;
        if (ovTime) mc.level.setDayTime((long) vTime);
        if (weather != 0) {
            mc.level.setRainLevel(weather >= 2 ? 1.0F : 0.0F);
            mc.level.setThunderLevel(weather == 3 ? 1.0F : 0.0F);
        }
    }
}
