package dev.replayforge.client.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Petite couche d'interface « en mode immédiat » dans le style de l'éditeur Flashback (ImGui) :
 * les widgets se dessinent et réagissent au clic dans le même appel. Les clics sont reçus par l'écran,
 * stockés dans {@link #click}, puis consommés par le premier widget touché de la bonne couche.
 */
public final class Ui {
    public static final int H = 14;               // hauteur standard d'un widget
    public static final int POPUP_LAYER = 100;

    // Palette relevée sur les captures de l'éditeur
    public static final int WIN_BG = 0xFF222225, WIN_TITLE = 0xFF141416, PANEL = 0xFF1B1B1E, PANEL_DARK = 0xFF151517;
    public static final int TAB = 0xFF2C2C30, BORDER = 0xFF424247, LINE = 0xFF54545B;
    public static final int FIELD = 0xFF303034, FIELD_HOVER = 0xFF3A3A40;
    public static final int TEXT = 0xFFF4F0F3, TEXT_DIM = 0xFFA7A0A6;
    public static final int PINK = 0xFFEB48B5, PINK_HOVER = 0xFFFF75D0;
    public static final int BTN = 0xFF3A3A40, BTN_HOVER = 0xFF4A4A50;

    public static final class Click {
        public final double x, y;
        public final int button;
        public int layer;
        public Click(double x, double y, int button) { this.x = x; this.y = y; this.button = button; }
    }

    public record MenuItem(String text, Runnable action, boolean enabled) {
        public MenuItem(String text, Runnable action) { this(text, action, true); }
    }

    public GuiGraphics g;
    public Font font;
    public int mx, my, sw, sh;
    public int layer;
    public int mouseLayer;
    public Click click;
    public double scroll;

    private int cx0, cy0, cx1, cy1;
    private int scissorDepth;

    // champ en cours d'édition
    private String focusId;
    private final StringBuilder buf = new StringBuilder();
    private boolean replace;
    private int fx, fy, fw, focusLayer;
    private String committedId, committedText;

    // menu contextuel / liste déroulante
    private List<MenuItem> popup;
    private int popX, popY, popW;
    private final Map<String, Integer> comboResults = new HashMap<>();

    // ------------------------------------------------------------------ cycle d'une image

    public void begin(GuiGraphics g, int mx, int my, int mouseLayer) {
        this.g = g;
        this.font = Minecraft.getInstance().font;
        this.mx = mx;
        this.my = my;
        this.sw = g.guiWidth();
        this.sh = g.guiHeight();
        this.mouseLayer = mouseLayer;
        this.layer = 0;
        this.scissorDepth = 0;
        resetClip();
        // clic ailleurs que sur le champ en cours d'édition : on valide et on quitte le champ
        if (click != null && focusId != null
                && !(click.layer == focusLayer && in(click.x, click.y, fx, fy, fw, H))) {
            committedId = focusId;
            committedText = buf.toString();
            focusId = null;
        }
    }

    public void end() {
        while (scissorDepth > 0) clearClip();
        click = null;
        scroll = 0;
    }

    // ------------------------------------------------------------------ zone de découpe

    private void resetClip() { cx0 = cy0 = 0; cx1 = sw; cy1 = sh; }

    public void setClip(int x, int y, int w, int h) {
        g.enableScissor(x, y, x + w, y + h);
        scissorDepth++;
        cx0 = x; cy0 = y; cx1 = x + w; cy1 = y + h;
    }

    public void clearClip() {
        if (scissorDepth > 0) {
            g.disableScissor();
            scissorDepth--;
        }
        resetClip();
    }

    private static boolean in(double px, double py, int x, int y, int w, int h) {
        return px >= x && px < x + w && py >= y && py < y + h;
    }

    private boolean inClip(double px, double py) { return px >= cx0 && px < cx1 && py >= cy0 && py < cy1; }

    public boolean hover(int x, int y, int w, int h) {
        return layer == mouseLayer && in(mx, my, x, y, w, h) && inClip(mx, my);
    }

    /** Vrai (et consomme le clic) si le clic en attente tombe dans ce rectangle, sur cette couche. */
    public boolean clicked(int x, int y, int w, int h, int button) {
        if (click == null || click.button != button || click.layer != layer) return false;
        if (!in(click.x, click.y, x, y, w, h) || !inClip(click.x, click.y)) return false;
        click = null;
        return true;
    }

    // ------------------------------------------------------------------ dessin de base

    public void text(String s, int x, int y, int color) { g.drawString(font, s, x, y, color, false); }

    public void textRight(String s, int right, int y, int color) {
        g.drawString(font, s, right - font.width(s), y, color, false);
    }

    public void border(int x, int y, int w, int h, int c) {
        g.fill(x, y, x + w, y + 1, c);
        g.fill(x, y + h - 1, x + w, y + h, c);
        g.fill(x, y, x + 1, y + h, c);
        g.fill(x + w - 1, y, x + w, y + h, c);
    }

    /** 0 = vers la droite, 1 = gauche, 2 = bas, 3 = haut. */
    public void tri(int x, int y, int w, int h, int dir, int c) {
        for (int r = 0; r < h; r++) {
            switch (dir) {
                case 0, 1 -> {
                    float f = 1f - Math.abs((r + 0.5f) - h / 2f) / (h / 2f);
                    int ww = Math.max(1, (int) (w * f));
                    if (dir == 0) g.fill(x, y + r, x + ww, y + r + 1, c);
                    else g.fill(x + w - ww, y + r, x + w, y + r + 1, c);
                }
                case 2 -> {
                    int ww = Math.max(1, (int) (w * (1 - r / (float) h)));
                    g.fill(x + (w - ww) / 2, y + r, x + (w + ww) / 2 + (w + ww) % 2, y + r + 1, c);
                }
                default -> {
                    int ww = Math.max(1, (int) (w * (r + 1) / (float) h));
                    g.fill(x + (w - ww) / 2, y + r, x + (w + ww) / 2 + (w + ww) % 2, y + r + 1, c);
                }
            }
        }
    }

    public void circle(int cx, int cy, int r, int c) {
        for (int dy = -r; dy <= r; dy++) {
            int half = (int) Math.round(Math.sqrt(r * r - dy * dy + r * 0.3));
            g.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, c);
        }
    }

    // ------------------------------------------------------------------ widgets

    public boolean button(String label, int x, int y, int w, int h, boolean primary, boolean enabled) {
        boolean hov = enabled && hover(x, y, w, h);
        int bg = !enabled ? PANEL_DARK : primary ? (hov ? PINK_HOVER : PINK) : (hov ? BTN_HOVER : BTN);
        g.fill(x, y, x + w, y + h, bg);
        g.drawString(font, label, x + (w - font.width(label)) / 2, y + (h - 8) / 2, enabled ? TEXT : TEXT_DIM, false);
        return enabled && clicked(x, y, w, h, 0);
    }

    public boolean button(String label, int x, int y, int w, boolean primary) {
        return button(label, x, y, w, H, primary, true);
    }

    /** Case à cocher ; retourne la nouvelle valeur. */
    public boolean checkbox(String label, int x, int y, boolean value, boolean enabled) {
        int tw = font.width(label);
        boolean hov = enabled && hover(x, y, 16 + tw, H);
        g.fill(x, y + 2, x + 10, y + 12, hov ? FIELD_HOVER : FIELD);
        if (value) {
            int c = enabled ? PINK_HOVER : TEXT_DIM;
            g.fill(x + 2, y + 6, x + 4, y + 8, c);
            g.fill(x + 3, y + 7, x + 5, y + 10, c);
            g.fill(x + 4, y + 6, x + 6, y + 9, c);
            g.fill(x + 5, y + 5, x + 7, y + 8, c);
            g.fill(x + 6, y + 4, x + 8, y + 7, c);
            g.fill(x + 7, y + 3, x + 9, y + 6, c);
        }
        g.drawString(font, label, x + 15, y + 3, enabled ? TEXT : TEXT_DIM, false);
        if (enabled && clicked(x, y, 16 + tw, H, 0)) return !value;
        return value;
    }

    /** Titre de section : « — Titre ———— ». */
    public void section(String label, int x, int y, int w) {
        int tw = font.width(label);
        g.fill(x, y + 7, x + 8, y + 8, LINE);
        g.drawString(font, label, x + 12, y + 3, TEXT_DIM, false);
        g.fill(x + 16 + tw, y + 7, x + w, y + 8, LINE);
    }

    // ------------------------------------------------------------------ champs de saisie

    private String field(String id, int x, int y, int w, String value) {
        boolean focus = id.equals(focusId);
        boolean hov = hover(x, y, w, H);
        g.fill(x, y, x + w, y + H, focus ? 0xFF4B3445 : hov ? FIELD_HOVER : FIELD);
        if (focus) border(x, y, w, H, PINK);
        String shown = focus ? buf + ((System.currentTimeMillis() / 500) % 2 == 0 ? "_" : " ") : value;
        if (font.width(shown) > w - 6) shown = font.plainSubstrByWidth(shown, w - 6, true);
        g.drawString(font, shown, x + 3, y + 3, TEXT, false);
        if (clicked(x, y, w, H, 0)) {
            focusId = id;
            buf.setLength(0);
            buf.append(value);
            replace = true;
            focus = true;
        }
        if (focus) {
            fx = x; fy = y; fw = w; focusLayer = layer;
        }
        String result = null;
        if (id.equals(committedId)) {
            result = committedText;
            committedId = null;
        }
        return result;
    }

    /** Champ numérique : Entrée ou clic ailleurs valide, la molette ajuste de « step ». Retourne la valeur courante. */
    public double numField(String id, int x, int y, int w, double value, double step) {
        String r = field(id, x, y, w, fmt(value));
        double out = value;
        if (r != null) {
            try {
                out = Double.parseDouble(r.trim().replace(',', '.'));
            } catch (NumberFormatException ignored) {
            }
        }
        if (step != 0 && scroll != 0 && hover(x, y, w, H)) {
            out = value + Math.signum(scroll) * step;
            scroll = 0;
        }
        return out;
    }

    public String textField(String id, int x, int y, int w, String value) {
        String r = field(id, x, y, w, value);
        return r == null ? value : r;
    }

    public boolean isEditing() { return focusId != null; }

    public boolean charTyped(char c) {
        if (focusId == null) return false;
        if (replace) {
            buf.setLength(0);
            replace = false;
        }
        if (c >= 32 && c != 127 && buf.length() < 64) buf.append(c);
        return true;
    }

    /** Touches pendant l'édition d'un champ. Retourne vrai si la touche a été absorbée. */
    public boolean keyPressed(int key, boolean ctrl) {
        if (focusId == null) return false;
        switch (key) {
            case 257, 335 -> {            // Entrée
                committedId = focusId;
                committedText = buf.toString();
                focusId = null;
            }
            case 256 -> focusId = null;   // Échap : annule
            case 259 -> {                 // Retour arrière
                if (replace) {
                    buf.setLength(0);
                    replace = false;
                } else if (buf.length() > 0) buf.setLength(buf.length() - 1);
            }
            case 86 -> {                  // Ctrl+V
                if (ctrl) {
                    if (replace) {
                        buf.setLength(0);
                        replace = false;
                    }
                    buf.append(Minecraft.getInstance().keyboardHandler.getClipboard().replaceAll("[\\r\\n]", ""));
                }
            }
            default -> { }
        }
        return true;
    }

    public static String fmt(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e9) return String.format(Locale.ROOT, "%.0f", v);
        String s = String.format(Locale.ROOT, "%.3f", v);
        while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        return s;
    }

    // ------------------------------------------------------------------ listes déroulantes et menus

    /** Liste déroulante ; retourne l'index choisi pendant cette image, sinon -1. */
    public int combo(String id, int x, int y, int w, String current, List<String> options) {
        boolean hov = hover(x, y, w, H);
        g.fill(x, y, x + w - H, y + H, hov ? FIELD_HOVER : FIELD);
        g.fill(x + w - H, y, x + w, y + H, hov ? PINK_HOVER : PINK);
        tri(x + w - H + 3, y + 5, 8, 5, 2, 0xFFFFFFFF);
        String shown = current;
        if (font.width(shown) > w - H - 6) shown = font.plainSubstrByWidth(shown, w - H - 6);
        g.drawString(font, shown, x + 3, y + 3, TEXT, false);
        if (clicked(x, y, w, H, 0)) {
            java.util.ArrayList<MenuItem> items = new java.util.ArrayList<>();
            for (int i = 0; i < options.size(); i++) {
                final int idx = i;
                items.add(new MenuItem(options.get(i), () -> comboResults.put(id, idx)));
            }
            openMenu(x, y + H, items, w);
        }
        Integer r = comboResults.remove(id);
        return r == null ? -1 : r;
    }

    public void openMenu(int x, int y, List<MenuItem> items) { openMenu(x, y, items, 0); }

    public void openMenu(int x, int y, List<MenuItem> items, int minW) {
        int w = minW;
        for (MenuItem it : items) w = Math.max(w, font.width(it.text()) + 16);
        popup = items;
        popW = w;
        popX = Math.max(0, Math.min(x, sw - w));
        popY = Math.max(0, Math.min(y, sh - items.size() * H - 4));
    }

    public boolean popupOpen() { return popup != null; }

    public void closePopup() { popup = null; }

    public boolean popupContains(double px, double py) {
        return popup != null && in(px, py, popX, popY, popW, popup.size() * H + 4);
    }

    public void drawPopup() {
        if (popup == null) return;
        layer = POPUP_LAYER;
        int h = popup.size() * H + 4;
        g.fill(popX - 1, popY - 1, popX + popW + 1, popY + h + 1, BORDER);
        g.fill(popX, popY, popX + popW, popY + h, WIN_BG);
        for (int i = 0; i < popup.size(); i++) {
            MenuItem it = popup.get(i);
            int ry = popY + 2 + i * H;
            boolean hov = it.enabled() && hover(popX, ry, popW, H);
            if (hov) g.fill(popX + 1, ry, popX + popW - 1, ry + H, PINK);
            g.drawString(font, it.text(), popX + 8, ry + 3, it.enabled() ? TEXT : TEXT_DIM, false);
            if (it.enabled() && clicked(popX, ry, popW, H, 0)) {
                Runnable a = it.action();
                popup = null;
                a.run();
                return;
            }
        }
        layer = 0;
    }
}
