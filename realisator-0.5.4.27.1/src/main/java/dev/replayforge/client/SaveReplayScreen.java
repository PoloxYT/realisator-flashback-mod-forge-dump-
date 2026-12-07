package dev.replayforge.client;

import dev.replayforge.record.RecordingManager;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.text.SimpleDateFormat;
import java.util.Date;

/** Demande un nom (128 caractères max) avant de sauvegarder l'enregistrement en cours. */
public class SaveReplayScreen extends Screen {
    private EditBox name;

    public SaveReplayScreen() {
        super(Component.translatable("gui.realisator.save_title"));
    }

    @Override
    protected void init() {
        name = new EditBox(font, width / 2 - 100, height / 2 - 10, 200, 20, Component.translatable("gui.realisator.save_name"));
        name.setMaxLength(128);
        name.setValue(new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new Date()));
        addRenderableWidget(name);
        setInitialFocus(name);
        addRenderableWidget(Button.builder(Component.translatable("gui.realisator.save_btn"), b -> {
            RecordingManager.saveNow(minecraft, name.getValue());
            minecraft.setScreen(null);
        }).bounds(width / 2 - 100, height / 2 + 20, 98, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.realisator.cancel"),
                b -> minecraft.setScreen(null)).bounds(width / 2 + 2, height / 2 + 20, 98, 20).build());
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        renderBackground(g);
        g.drawCenteredString(font, title, width / 2, height / 2 - 40, 0xFFFFFF);
        g.drawCenteredString(font, Component.translatable("gui.realisator.save_name"), width / 2, height / 2 - 24, 0xAAAAAA);
        super.render(g, mx, my, partial);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
