package dev.replayforge.client;

import dev.replayforge.client.ui.Ui;
import dev.replayforge.edit.Interp;
import dev.replayforge.edit.Keyframe;
import dev.replayforge.edit.ScalarKey;
import dev.replayforge.edit.ScalarTrack;
import dev.replayforge.edit.Timeline;
import dev.replayforge.export.Exporter;
import dev.replayforge.format.Marker;
import dev.replayforge.playback.ReplayManager;
import dev.replayforge.record.RecordingManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.client.gui.overlay.ForgeGui;

import java.util.Locale;

/** Timeline affichée en bas de l'écran pendant un replay, et pastille REC pendant un enregistrement. */
public final class Hud {
    private Hud() {}

    public static void render(ForgeGui gui, GuiGraphics g, float partialTick, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        if (Exporter.isRunning() || mc.options.hideGui || mc.screen instanceof EditorScreen) return;

        if (RecordingManager.isRecording() && !ReplayManager.isActive()) {
            String s = RecordingManager.isPaused() ? "|| REC" : "● REC";
            g.drawString(mc.font, s, 6, 6, RecordingManager.isPaused() ? 0xFFFFAA00 : 0xFFFF3333);
            return;
        }
        // La timeline appartient à l'éditeur. Dans la vue de jeu (notamment
        // en Créatif), elle ne doit jamais recouvrir la hotbar vanilla.
        if (ReplayManager.isActive()) return;

        long dur = Math.max(1, ReplayManager.duration());
        long now = ReplayManager.timeMs();
        int x0 = 20, x1 = w - 20, y = h - 36;
        g.fill(x0, y, x1, y + 6, 0xAA000000);
        int px = x0 + (int) ((x1 - x0) * (double) now / dur);
        g.fill(x0, y, px, y + 6, Ui.PINK);

        if (Timeline.inPoint >= 0) mark(g, x0, x1, y, Timeline.inPoint, dur, 0xFF55FF55, -2, 8);
        if (Timeline.outPoint >= 0) mark(g, x0, x1, y, Timeline.outPoint, dur, 0xFFFF5555, -2, 8);
        for (Marker m : ReplayManager.markers()) mark(g, x0, x1, y, m.time(), dur, 0xFFEB48B5, 8, 12);
        for (Keyframe k : Timeline.keyframes()) mark(g, x0, x1, y, k.time(), dur, 0xFFFFDD33, -2, 8);
        for (ScalarTrack t : ScalarTrack.values()) {
            for (ScalarKey k : Timeline.scalars(t)) mark(g, x0, x1, y, k.time(), dur, 0xFFFF9933, 6, 10);
        }
        g.fill(px - 1, y - 3, px + 1, y + 9, 0xFFFFFFFF);

        String txt = String.format(Locale.ROOT, "%s / %s   x%.2f%s   kf:%d   %s%s",
                fmt(now), fmt(dur), ReplayManager.speed, ReplayManager.playing ? "" : "  ||",
                Timeline.keyframes().size(), label(Timeline.current),
                ReplayManager.followed() != null ? "   FOLLOW" : "");
        g.drawString(mc.font, txt, x0, y - 14, 0xFFFFFFFF);
    }

    private static void mark(GuiGraphics g, int x0, int x1, int y, long t, long dur, int color, int top, int bottom) {
        int x = x0 + (int) ((x1 - x0) * (double) t / dur);
        g.fill(x - 1, y + top, x + 1, y + bottom, color);
    }

    public static String fmt(long ms) {
        long s = ms / 1000;
        return String.format(Locale.ROOT, "%d:%02d.%d", s / 60, s % 60, (ms % 1000) / 100);
    }

    public static String label(Interp i) {
        return switch (i) {
            case LINEAR -> "Linear";
            case SMOOTH -> "Smooth";
            case HERMITE -> "Hermite";
        };
    }
}
