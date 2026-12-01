package dev.replayforge.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** Small in-game PNG browser used instead of an AWT/Swing dialog. */
public final class SkinPickerScreen extends Screen {
    private static final int ROW_HEIGHT = 18;
    private final Screen parent;
    private final java.util.UUID playerId;
    private Path directory;
    private final List<Path> entries = new ArrayList<>();
    private int scroll;
    private String status = "Choose a 64x64 PNG skin";

    public SkinPickerScreen(Screen parent, java.util.UUID playerId) {
        super(Component.literal("Choose player skin"));
        this.parent = parent;
        this.playerId = playerId;
        this.directory = Path.of(System.getProperty("user.home", ".")).toAbsolutePath().normalize();
    }

    @Override
    protected void init() { refresh(); }

    private void refresh() {
        entries.clear();
        scroll = 0;
        try {
            if (directory == null) {
                File[] roots = File.listRoots();
                if (roots != null) for (File root : roots) entries.add(root.toPath());
            } else {
                try (Stream<Path> children = Files.list(directory)) {
                    entries.addAll(children
                            .filter(path -> Files.isDirectory(path) || isPng(path))
                            .sorted(Comparator.comparing((Path path) -> !Files.isDirectory(path))
                                    .thenComparing(path -> displayName(path).toLowerCase(Locale.ROOT)))
                            .toList());
                }
            }
            status = entries.isEmpty() ? "No folders or PNG files in this directory" : "Choose a PNG file";
        } catch (IOException | SecurityException e) {
            status = "Cannot read folder: " + e.getMessage();
            entries.clear();
        }
    }

    private static boolean isPng(Path path) {
        return path.getFileName() != null
                && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png")
                && Files.isRegularFile(path);
    }

    private static String displayName(Path path) {
        Path name = path.getFileName();
        return name == null ? path.toString() : name.toString();
    }

    private int listTop() { return 78; }
    private int listBottom() { return height - 34; }
    private int visibleRows() { return Math.max(0, (listBottom() - listTop()) / ROW_HEIGHT); }
    private int left() { return 12; }
    private int panelWidth() { return Math.max(120, width - 24); }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        int x = left(), w = panelWidth();
        g.fill(x, 8, x + w, height - 8, 0xF018181D);
        g.fill(x, 8, x + w, 10, 0xFFEB48B5);
        g.drawCenteredString(font, title, width / 2, 17, 0xFFFFFFFF);

        String location = directory == null ? "This PC / Drives" : directory.toString();
        if (font.width(location) > w - 20) location = "..." + font.plainSubstrByWidth(location, w - 44, true);
        g.drawString(font, location, x + 10, 34, 0xFFBDBDC7, false);

        drawButton(g, "Up", x + 8, 50, 42, 18, mouseX, mouseY, directory != null);
        drawButton(g, "Home", x + 54, 50, 48, 18, mouseX, mouseY, true);
        drawButton(g, "Drives", x + 106, 50, 54, 18, mouseX, mouseY, true);
        drawButton(g, "Cancel", x + w - 70, 50, 60, 18, mouseX, mouseY, true);

        int top = listTop(), bottom = listBottom();
        g.fill(x + 8, top - 4, x + w - 8, bottom, 0xFF101014);
        int rows = visibleRows();
        for (int row = 0; row < rows; row++) {
            int index = scroll + row;
            if (index >= entries.size()) break;
            Path entry = entries.get(index);
            int y = top + row * ROW_HEIGHT;
            boolean directoryEntry = Files.isDirectory(entry);
            boolean hovered = mouseX >= x + 9 && mouseX < x + w - 9 && mouseY >= y && mouseY < y + ROW_HEIGHT;
            g.fill(x + 9, y, x + w - 9, y + ROW_HEIGHT - 1,
                    hovered ? 0xFF39313B : (row % 2 == 0 ? 0xFF202026 : 0xFF1B1B20));
            String label = (directoryEntry ? "[DIR]  " : "[PNG]  ") + displayName(entry);
            if (font.width(label) > w - 36) label = font.plainSubstrByWidth(label, w - 36, true);
            g.drawString(font, label, x + 16, y + 5, directoryEntry ? 0xFFFFC7EA : 0xFFE7E7ED, false);
        }
        if (entries.isEmpty()) g.drawCenteredString(font, "No matching files", width / 2, top + 18, 0xFF9999A5);
        g.drawString(font, status, x + 10, height - 22, 0xFFBDBDC7, false);
        super.render(g, mouseX, mouseY, partialTick);
    }

    private void drawButton(GuiGraphics g, String label, int x, int y, int w, int h,
                            int mouseX, int mouseY, boolean enabled) {
        boolean hovered = enabled && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        g.fill(x, y, x + w, y + h, !enabled ? 0xFF25252A : hovered ? 0xFFEB48B5 : 0xFF393940);
        g.drawCenteredString(font, label, x + w / 2, y + 5, enabled ? 0xFFFFFFFF : 0xFF88888F);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        int x = left(), w = panelWidth();
        if (inside(mouseX, mouseY, x + 8, 50, 42, 18)) {
            if (directory == null) return true;
            Path parentDir = directory.getParent();
            directory = parentDir;
            refresh();
            return true;
        }
        if (inside(mouseX, mouseY, x + 54, 50, 48, 18)) {
            directory = Path.of(System.getProperty("user.home", ".")).toAbsolutePath().normalize();
            refresh();
            return true;
        }
        if (inside(mouseX, mouseY, x + 106, 50, 54, 18)) {
            directory = null;
            refresh();
            return true;
        }
        if (inside(mouseX, mouseY, x + w - 70, 50, 60, 18)) {
            onClose();
            return true;
        }
        int top = listTop();
        if (mouseX >= x + 9 && mouseX < x + w - 9 && mouseY >= top && mouseY < listBottom()) {
            int index = scroll + (int) ((mouseY - top) / ROW_HEIGHT);
            if (index >= 0 && index < entries.size()) {
                Path selected = entries.get(index);
                if (Files.isDirectory(selected)) {
                    directory = selected;
                    refresh();
                } else if (isPng(selected)) {
                    String error = PlayerSkins.loadLocal(playerId, selected);
                    if (error == null) {
                        minecraft.setScreen(parent);
                    } else {
                        status = error;
                    }
                }
            }
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (mouseX >= left() && mouseX < left() + panelWidth() && mouseY >= listTop() && mouseY < listBottom()) {
            int max = Math.max(0, entries.size() - visibleRows());
            scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(delta) * 3));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (key == GLFW.GLFW_KEY_BACKSPACE) {
            if (directory != null) {
                directory = directory.getParent();
                refresh();
            }
            return true;
        }
        if (key == GLFW.GLFW_KEY_HOME) {
            directory = Path.of(System.getProperty("user.home", ".")).toAbsolutePath().normalize();
            refresh();
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public void onClose() { minecraft.setScreen(parent); }

    @Override
    public boolean isPauseScreen() { return false; }
}
