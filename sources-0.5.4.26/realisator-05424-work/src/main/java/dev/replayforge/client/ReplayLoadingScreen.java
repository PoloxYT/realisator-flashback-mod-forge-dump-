package dev.replayforge.client;

import dev.replayforge.client.ui.Ui;
import dev.replayforge.playback.ReplayManager;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Écran de chargement affiché une seule fois à l'ouverture d'un replay. Échap annule. */
public class ReplayLoadingScreen extends Screen {
    public ReplayLoadingScreen() {
        super(Component.literal("Loading replay"));
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        g.fill(0, 0, width, height, 0xFF101016);
        int bw = Math.min(260, width - 40), bx = (width - bw) / 2, by = height / 2;
        g.drawCenteredString(font, "Preparing replay", width / 2, by - 24, 0xFFEAEAF2);
        g.drawCenteredString(font, ReplayManager.loadLabel(), width / 2, by - 10, 0xFF8C8CA0);
        g.fill(bx - 1, by - 1, bx + bw + 1, by + 9, Ui.BORDER);
        g.fill(bx, by, bx + bw, by + 8, Ui.FIELD);
        g.fill(bx, by, bx + (int) (bw * Math.min(1f, ReplayManager.loadProgress())), by + 8, Ui.PINK);
        g.drawCenteredString(font, "Esc to cancel", width / 2, by + 18, 0xFF6A6A7C);
    }

    @Override
    public boolean shouldCloseOnEsc() { return false; }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == 256) {
            ReplayManager.abort(minecraft);
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
