package dev.replayforge.client;

import dev.replayforge.ReplayForge;
import dev.replayforge.format.McprIO;
import dev.replayforge.format.ReplayMetadata;
import dev.replayforge.playback.ReplayManager;
import dev.replayforge.record.RecordingManager;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** Liste paginée des fichiers .mcpr du dossier replay_recordings. */
public class ReplaySelectScreen extends Screen {
    private static final int PAGE = 6;
    private final Screen parent;
    private List<Path> files = List.of();
    private int page = 0;

    public ReplaySelectScreen(Screen parent) {
        super(Component.translatable("gui.realisator.replays"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        Path dir = RecordingManager.recordingsDir(Minecraft.getInstance());
        try {
            Files.createDirectories(dir);
            try (Stream<Path> s = Files.list(dir)) {
                files = s.filter(f -> f.getFileName().toString().endsWith(".mcpr"))
                        .sorted(Comparator.comparingLong((Path f) -> f.toFile().lastModified()).reversed())
                        .toList();
            }
        } catch (IOException e) {
            ReplayForge.LOGGER.error("Cannot list replays", e);
        }
        int pages = Math.max(1, (files.size() + PAGE - 1) / PAGE);
        page = Math.min(page, pages - 1);

        int cx = width / 2;
        for (int i = 0; i < PAGE; i++) {
            int idx = page * PAGE + i;
            if (idx >= files.size()) break;
            Path f = files.get(idx);
            addRenderableWidget(Button.builder(Component.literal(label(f)), b -> open(f))
                    .bounds(cx - 150, 40 + i * 24, 300, 20).build());
        }
        int y = 40 + PAGE * 24 + 6;
        addRenderableWidget(Button.builder(Component.translatable("gui.realisator.prev"), b -> {
            page = Math.max(0, page - 1);
            rebuildWidgets();
        }).bounds(cx - 150, y, 90, 20).build()).active = page > 0;
        addRenderableWidget(Button.builder(Component.translatable("gui.realisator.next"), b -> {
            page++;
            rebuildWidgets();
        }).bounds(cx + 60, y, 90, 20).build()).active = page < pages - 1;
        addRenderableWidget(Button.builder(Component.translatable("gui.realisator.folder"),
                b -> Util.getPlatform().openFile(dir.toFile())).bounds(cx - 150, y + 24, 145, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.realisator.done"),
                b -> onClose()).bounds(cx + 5, y + 24, 145, 20).build());
    }

    private static String label(Path f) {
        String name = f.getFileName().toString();
        try {
            ReplayMetadata m = McprIO.readMetadata(f);
            return name + "  (" + Hud.fmt(m.duration) + ")";
        } catch (IOException e) {
            return name;
        }
    }

    private void open(Path f) {
        Minecraft mc = Minecraft.getInstance();
        try {
            ReplayManager.open(mc, f);
        } catch (Exception e) {
            ReplayForge.LOGGER.error("Cannot open replay", e);
            ReplayManager.close();
            mc.gui.getChat().addMessage(Component.translatable("gui.realisator.open_failed", String.valueOf(e.getMessage())));
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        renderBackground(g);
        g.drawCenteredString(font, title, width / 2, 16, 0xFFFFFF);
        if (files.isEmpty()) g.drawCenteredString(font, Component.translatable("gui.realisator.none"), width / 2, 60, 0xAAAAAA);
        super.render(g, mx, my, partial);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }
}
