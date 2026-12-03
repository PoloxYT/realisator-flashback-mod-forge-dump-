package dev.replayforge.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.replayforge.client.ui.Ui;
import dev.replayforge.client.ui.Ui.MenuItem;
import dev.replayforge.edit.Interp;
import dev.replayforge.edit.Fov;
import dev.replayforge.edit.Keyframe;
import dev.replayforge.edit.ScalarKey;
import dev.replayforge.edit.ScalarTrack;
import dev.replayforge.edit.Timeline;
import dev.replayforge.edit.TimelineStorage;
import dev.replayforge.export.ExportSettings;
import dev.replayforge.export.Exporter;
import dev.replayforge.format.Marker;
import dev.replayforge.playback.ReplayManager;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.debug.GameModeSwitcherScreen;
import org.lwjgl.glfw.GLFW;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.ClipContext;

import java.util.*;

/**
 * Éditeur de replay organisé comme celui de Flashback : barre de menus, vue du jeu cadrée au format de l'export,
 * panneau « Visuals » à droite, timeline en bas (transport, règle, pistes, keyframes) et fenêtres flottantes
 * (Export to video, Preferences, Player List, Movement, Render Filter). Toute l'interface est dessinée en mode immédiat.
 */
public class EditorScreen extends Screen {
    public record KeyRef(int track, long time) {}
    private record Clip(int track, long rel, Object key) {}
    private enum Drag { NONE, SCRUB, KEYS, BOX, PAN, LOOK, WIN, IN, OUT, SPLIT_RP, SPLIT_TL, SPLIT_LABEL }

    private static EditorScreen instance;
    private static boolean open;
    /** Tailles choisies par l'utilisateur en glissant les séparateurs (0 = automatique). */
    private static int rpWidthPref = 0, tlHeightPref = 0, labelWidthPref = 0;

    /** Oublie l'éditeur précédent (à l'ouverture d'un nouveau replay). */
    public static void forget() {
        open = false;
        instance = null;
    }

    /** L'éditeur à rouvrir après un chargement de monde ou un export, ou null s'il a été fermé par l'utilisateur. */
    public static EditorScreen restorable() { return open ? instance : null; }

    private static final int MENU_H = 14, TAB_H = 14, TRANSPORT_H = 22, ROW_H = 14, TITLE_H = 14;
    private static final List<Clip> CLIPBOARD = new ArrayList<>();

    private final Ui ui = new Ui();
    private final boolean startWithExport;
    private boolean uiHidden, placed;
    private final List<Win> windows = new ArrayList<>();
    private final Win wExport = new Win("export", "Export to video", 0, 0, 290);
    private final Win wPrefs = new Win("prefs", "Preferences", 0, 0, 270);
    private final Win wPlayers = new Win("players", "Player List", 0, 0, 270);
    private final Win wMove = new Win("move", "Movement", 0, 0, 250);
    private final Win wFilter = new Win("filter", "Render Filter", 0, 0, 270);
    private final Win wKey = new Win("key", "Keyframe", 0, 0, 207);
    private final Win wPlayer = new Win("player", "Player", 0, 0, 257);
    private UUID contextPlayer;

    private final Set<KeyRef> selection = new LinkedHashSet<>();
    private record Action(Timeline.State state, Set<KeyRef> keys) {}
    private final Deque<Action> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private int lastLayoutW, lastLayoutH;

    /** An edit is transactional: one snapshot per operation, not per moved pixel. */
    public void checkpoint() {
        undo.push(new Action(Timeline.snapshot(), new LinkedHashSet<>(selection)));
        while (undo.size() > 80) undo.removeLast();
        redo.clear();
    }

    public void undoAction() {
        if (undo.isEmpty()) return;
        redo.push(new Action(Timeline.snapshot(), new LinkedHashSet<>(selection)));
        Action action = undo.pop();
        Timeline.restore(action.state());
        selection.clear(); selection.addAll(action.keys());
        dev.replayforge.edit.BlockOverrides.apply(minecraft);
    }

    public void redoAction() {
        if (redo.isEmpty()) return;
        undo.push(new Action(Timeline.snapshot(), new LinkedHashSet<>(selection)));
        Action action = redo.pop();
        Timeline.restore(action.state());
        selection.clear(); selection.addAll(action.keys());
        dev.replayforge.edit.BlockOverrides.apply(minecraft);
    }

    private double viewStart = 0, pxPerMs = 0.05, visScroll = 0;
    private boolean viewInit;
    private Drag drag = Drag.NONE;
    private double dragStartX, dragStartY, panStartView;
    private long dragDelta, lastClickTime;
    /** Offset between the mouse and the selected export-range handle, in replay milliseconds. */
    private double rangeDragOffsetMs;
    /** Mouse button owning the range-handle gesture; unrelated releases must not cancel it. */
    private int rangeDragButton = -1;
    private long rangeAutoPanNanos;
    private KeyRef lastClickKey;
    private Win dragWin;
    private int dragOffX, dragOffY;
    private boolean flying;
    /** Zone du dernier clic : la caméra ne prend la souris et le clavier que si la vue a le focus. */
    private boolean cameraFocus;
    /** Capture GLFW sans fermer Screen, contrairement à Minecraft.mouseHandler.grabMouse(). */
    private boolean cursorCaptured;
    private boolean timelineFocus;
    private double prevMouseX = Double.NaN, prevMouseY = Double.NaN;
    private final double[] physicalMouseX = new double[1], physicalMouseY = new double[1];
    private long previousFrameNanos;
    private double boxEndX, boxEndY;
    private boolean additiveBox;
    private final Set<KeyRef> boxBaseSelection = new LinkedHashSet<>();

    public EditorScreen() { this(false); }

    public EditorScreen(boolean openExport) {
        super(Component.translatable("gui.realisator.editor"));
        this.startWithExport = openExport;
    }

    // ------------------------------------------------------------------ mise en page

    private int rpW() {
        int def = Mth.clamp((int) (width * 0.18), 130, 200);
        return Mth.clamp(rpWidthPref > 0 ? rpWidthPref : def, 100, Math.max(100, width / 2));
    }

    private int tlH() {
        int def = Mth.clamp((int) (height * 0.30), 120, 210);
        return Mth.clamp(tlHeightPref > 0 ? tlHeightPref : def, 70, Math.max(70, height * 2 / 3));
    }

    private int tlTop() { return height - tlH(); }

    private int labelW() {
        int def = Mth.clamp((int) (width * 0.16), 100, 150);
        return Mth.clamp(labelWidthPref > 0 ? labelWidthPref : def, 70, Math.max(70, width / 3));
    }

    private int areaX() { return labelW(); }
    private int areaW() { return Math.max(50, width - labelW() - 6); }
    private int rulerY() { return tlTop() + TAB_H; }
    private int rowsY() { return rulerY() + TRANSPORT_H; }
    private double timeToX(double ms) { return areaX() + (ms - viewStart) * pxPerMs; }
    private double xToTime(double x) { return viewStart + (x - areaX()) / pxPerMs; }
    private double minPx() { return areaW() / (Math.max(1000.0, (double) ReplayManager.duration()) * 1.2); }

    private boolean inViewport(double mx, double my) { return my >= MENU_H && my < tlTop() && mx < width - rpW(); }

    private List<Integer> visibleRows() {
        List<Integer> rows = new ArrayList<>();
        for (int t = 0; t < Timeline.trackCount(); t++) if (Timeline.visible(t)) rows.add(t);
        return rows;
    }

    private int layerAt(double mx, double my) {
        if (ui.popupContains(mx, my)) return Ui.POPUP_LAYER;
        for (int i = windows.size() - 1; i >= 0; i--) {
            Win w = windows.get(i);
            if (w.open && mx >= w.x && mx < w.x + w.w && my >= w.y && my < w.y + w.h) return 10 + i;
        }
        return 0;
    }

    // ------------------------------------------------------------------ cycle de vie

    @Override
    protected void init() {
        instance = this;
        open = true;
        // Recalculate floating-window positions on GUI scale / fullscreen changes.
        // Minecraft may call init multiple times on the same Screen instance.
        if (lastLayoutW > 0 && (width != lastLayoutW || height != lastLayoutH)) {
            for (Win w : windows) {
                w.x = (int) Math.round(w.x * (double) width / lastLayoutW);
                w.y = (int) Math.round(w.y * (double) height / lastLayoutH);
            }
        }
        lastLayoutW = Math.max(1, width);
        lastLayoutH = Math.max(1, height);
        for (Win w : windows) keepWindowInside(w);
        if (!viewInit) {
            pxPerMs = areaW() / Math.max(1000.0, (double) ReplayManager.duration());
            viewStart = 0;
            viewInit = true;
        }
        // À chaque ouverture, la vue prend le contrôle. Échap libère la souris.
        if (Exporter.isRunning()) onExportStarted();
        else if (!ReplayManager.isSpectatingAny()) beginLook();
        else {
            cameraFocus = flying = false;
            releaseCursor();
        }
        if (!placed) {
            placed = true;
            Win[] all = {wExport, wPrefs, wPlayers, wMove, wFilter, wKey, wPlayer};
            for (int i = 0; i < all.length; i++) {
                all[i].x = Math.max(4, width / 2 - all[i].w / 2 - 60 + i * 14);
                all[i].y = MENU_H + 24 + i * 14;
                keepWindowInside(all[i]);
                windows.add(all[i]);
            }
            if (startWithExport) openWin(wExport);
        }
    }

    private void keepWindowInside(Win w) {
        w.w = Math.max(92, Math.min(w.baseWidth, Math.max(92, width - 10)));
        w.x = Mth.clamp(w.x, 2, Math.max(2, width - w.w - 2));
        w.y = Mth.clamp(w.y, MENU_H, Math.max(MENU_H, height - Math.min(w.h, height - MENU_H) - 2));
    }

    private void openWin(Win w) {
        keepWindowInside(w);
        w.open = true;
        windows.remove(w);
        windows.add(w);
        EditorWindows.onOpen(w.id);
    }

    /** Export never owns the editor's mouse nor closes the 3D preview. */
    public void onExportStarted() {
        cameraFocus = flying = timelineFocus = false;
        releaseCursor();
    }

    @Override
    public void onClose() {
        open = false;
        flying = false;
        cameraFocus = false;
        timelineFocus = false;
        releaseCursor();
        TimelineStorage.save();
        super.onClose();
    }

    @Override
    public void removed() {
        releaseCursor();
        super.removed();
    }

    /** La caméra reste capturée même si une Screen est ouverte. */
    private void captureCursor() {
        if (minecraft == null) return;
        long handle = minecraft.getWindow().getWindow();
        // Minecraft.setScreen() appelle parfois releaseMouse() APRÈS init().
        // Ne jamais se fier uniquement au booléen : lire le mode GLFW réel.
        if (cursorCaptured && GLFW.glfwGetInputMode(handle, GLFW.GLFW_CURSOR) == GLFW.GLFW_CURSOR_DISABLED) return;
        // Point de départ du regard : centre du cadre vidéo, pas centre global de l'UI.
        int[] frame = frameRect();
        double scale = minecraft.getWindow().getGuiScale();
        GLFW.glfwSetCursorPos(handle, (frame[0] + frame[2] / 2.0) * scale,
                (frame[1] + frame[3] / 2.0) * scale);
        GLFW.glfwSetInputMode(handle, GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_DISABLED);
        if (GLFW.glfwRawMouseMotionSupported())
            GLFW.glfwSetInputMode(handle, GLFW.GLFW_RAW_MOUSE_MOTION, GLFW.GLFW_TRUE);
        cursorCaptured = true;
        GLFW.glfwGetCursorPos(handle, physicalMouseX, physicalMouseY);
        prevMouseX = physicalMouseX[0];
        prevMouseY = physicalMouseY[0];
    }

    /** Appelé lorsqu'un joueur devient la caméra : le curseur doit rester libre pour les panneaux. */
    public void onPlayerSpectate() {
        cameraFocus = false;
        flying = false;
        timelineFocus = false;
        releaseCursor();
    }

    private void releaseCursor() {
        if (minecraft == null) return;
        long handle = minecraft.getWindow().getWindow();
        if (GLFW.glfwRawMouseMotionSupported())
            GLFW.glfwSetInputMode(handle, GLFW.GLFW_RAW_MOUSE_MOTION, GLFW.GLFW_FALSE);
        GLFW.glfwSetInputMode(handle, GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_NORMAL);
        // Déverrouillé sur le centre de la vue, pas sur le centre de l'éditeur entier.
        int[] frame = frameRect();
        double scale = minecraft.getWindow().getGuiScale();
        GLFW.glfwSetCursorPos(handle, (frame[0] + frame[2] / 2.0) * scale,
                (frame[1] + frame[3] / 2.0) * scale);
        cursorCaptured = false;
        prevMouseX = prevMouseY = Double.NaN;
    }

    @Override
    public boolean isPauseScreen() { return false; }

    // ------------------------------------------------------------------ rendu

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        pollRangeHandleDrag();
        if (cameraFocus) captureCursor();
        ui.begin(g, mx, my, layerAt(mx, my));
        if (!uiHidden) {
            drawViewport(g);
            drawMenuBar(g);
            drawVisuals(g);
            drawTimeline(g);
            for (int i = 0; i < windows.size(); i++) {
                Win w = windows.get(i);
                if (!w.open) continue;
                ui.layer = 10 + i;
                drawWindow(g, w);
            }
            ui.layer = 0;
            drawSplitters(g, mx, my);
            ui.drawPopup();
        }
        ui.end();
        if (Exporter.isRunning())
            g.drawString(font, "EXPORT " + Exporter.progressPercent() + "%  -  Esc: cancel", 8, MENU_H + 5, Ui.PINK);
        else if (cursorCaptured && !uiHidden)
            g.drawString(font, "Mouse captured - Esc: editor", 8, MENU_H + 5, Ui.PINK);
    }

    /** La vue 3D est rendue dans une texture que cet écran affiche (sauf quand l'interface est masquée avec F1). */
    public boolean viewportActive() { return !uiHidden; }

    /** Cadre de l'image (x, y, largeur, hauteur) en coordonnées GUI, au format de l'export si le ratio est conservé. */
    public int[] frameRect() {
        int vx = 0, vy = MENU_H, vw = Math.max(16, width - rpW()), vh = Math.max(16, tlTop() - MENU_H);
        if (!Visuals.keepAspect) return new int[]{vx, vy, vw, vh};
        ExportSettings s = ExportSettings.current();
        double ar = (double) s.width / Math.max(1, s.height);
        int fw = vw, fh = (int) (vw / ar);
        if (fh > vh) {
            fh = vh;
            fw = (int) (vh * ar);
        }
        return new int[]{vx + (vw - fw) / 2, vy + (vh - fh) / 2, Math.max(16, fw), Math.max(16, fh)};
    }

    private void drawViewport(GuiGraphics g) {
        int vx = 0, vy = MENU_H, vw = width - rpW(), vh = tlTop() - MENU_H;
        int[] f = frameRect();
        int fx = f[0], fy = f[1], fw = f[2], fh = f[3];
        g.fill(vx, vy, vx + vw, vy + vh, 0xFF000000);
        if (ViewportRenderer.hasFrame()) {
            int tw = ViewportRenderer.textureWidth(), th = ViewportRenderer.textureHeight();
            // texture de framebuffer : l'axe vertical est inversé
            g.blit(ViewportRenderer.TEX, fx, fy, fw, fh, 0, th, tw, -th, tw, th);
        }
        // Overlay de hotbar du joueur spectaté dans le cadre vidéo.
        SpectateHotbar.render(g, minecraft, fx, fy, fw, fh);
        if (Visuals.thirds) {
            for (int i = 1; i <= 2; i++) {
                g.fill(fx + fw * i / 3, fy, fx + fw * i / 3 + 1, fy + fh, 0x80FFFFFF);
                g.fill(fx, fy + fh * i / 3, fx + fw, fy + fh * i / 3 + 1, 0x80FFFFFF);
            }
        }
        if (Visuals.center) {
            g.fill(fx + fw / 2, fy, fx + fw / 2 + 1, fy + fh, 0x80FFFFFF);
            g.fill(fx, fy + fh / 2, fx + fw, fy + fh / 2 + 1, 0x80FFFFFF);
        }
    }

    private boolean onRpSplit(double mx, double my) { return Math.abs(mx - (width - rpW())) <= 3 && my >= MENU_H && my < tlTop(); }
    private boolean onTlSplit(double my) { return Math.abs(my - tlTop()) <= 3; }
    private boolean onLabelSplit(double mx, double my) { return my >= tlTop() + TAB_H && Math.abs(mx - labelW()) <= 3; }

    /** Surligne en rose le séparateur survolé ou en cours de déplacement. */
    private void drawSplitters(GuiGraphics g, int mx, int my) {
        if (ui.mouseLayer != 0 && drag == Drag.NONE) return;
        int c = Ui.PINK;
        if (drag == Drag.SPLIT_RP || (drag == Drag.NONE && onRpSplit(mx, my))) g.fill(width - rpW() - 1, MENU_H, width - rpW() + 1, tlTop(), c);
        if (drag == Drag.SPLIT_TL || (drag == Drag.NONE && onTlSplit(my))) g.fill(0, tlTop() - 1, width, tlTop() + 1, c);
        if (drag == Drag.SPLIT_LABEL || (drag == Drag.NONE && onLabelSplit(mx, my))) g.fill(labelW() - 1, tlTop() + TAB_H, labelW() + 1, height, c);
    }

    private void drawMenuBar(GuiGraphics g) {
        g.fill(0, 0, width, MENU_H, Ui.PANEL_DARK);
        g.fill(0, MENU_H - 1, width, MENU_H, Ui.BORDER);
        int x = 2;
        x = menuBtn("File", x, true, () -> ui.openMenu(2, MENU_H, List.of(
                new MenuItem("Export Video", () -> openWin(wExport)),
                new MenuItem("Close Editor (Esc)", this::onClose))));
        x = menuBtn("Edit", x, true, () -> ui.openMenu(xMenuAnchor(), MENU_H, List.of(
                new MenuItem("Undo (Ctrl+W / Ctrl+Z)", this::undoAction, !undo.isEmpty()),
                new MenuItem("Redo (Ctrl+Y)", this::redoAction, !redo.isEmpty()),
                new MenuItem("Cut (Ctrl+X)", this::cutSelection, !selection.isEmpty()),
                new MenuItem("Copy (Ctrl+C)", this::copySelection, !selection.isEmpty()),
                new MenuItem("Paste (Ctrl+V)", this::pasteClipboard, !CLIPBOARD.isEmpty()),
                new MenuItem("Select all (Ctrl+A)", this::selectAll))));
        x = menuBtn("Preferences", x, false, () -> openWin(wPrefs));
        x = sep(g, x);
        if (width >= 560) {
            x = menuBtn("Player List", x, false, () -> openWin(wPlayers));
            x = menuBtn("Movement", x, false, () -> openWin(wMove));
            x = menuBtn("Render Filter", x, false, () -> openWin(wFilter));
        } else {
            x = menuBtn("Panels", x, true, () -> ui.openMenu(Math.min(width - 130, 130), MENU_H, List.of(
                    new MenuItem("Player List", () -> openWin(wPlayers)),
                    new MenuItem("Movement", () -> openWin(wMove)),
                    new MenuItem("Render Filter", () -> openWin(wFilter)))));
        }
        if (width >= 440) {
            x = sep(g, x);
            menuBtn("Hide (F1)", x, false, () -> uiHidden = true);
        }
    }

    private int xMenuAnchor() { return 28; }

    private int sep(GuiGraphics g, int x) {
        g.fill(x + 2, 2, x + 3, MENU_H - 2, Ui.LINE);
        return x + 6;
    }

    private int menuBtn(String label, int x, boolean opensMenu, Runnable r) {
        int w = ui.font.width(label) + 12;
        if (ui.hover(x, 0, w, MENU_H - 1)) ui.g.fill(x, 0, x + w, MENU_H - 1, Ui.TAB);
        ui.text(label, x + 6, 3, Ui.TEXT);
        if (ui.clicked(x, 0, w, MENU_H - 1, 0)) r.run();
        return x + w;
    }

    // ------------------------------------------------------------------ panneau Visuals

    private void drawVisuals(GuiGraphics g) {
        int w = rpW(), x = width - w, y0 = MENU_H, h = tlTop() - MENU_H;
        g.fill(x, y0, width, y0 + h, Ui.PANEL);
        g.fill(x, y0, x + 1, y0 + h, Ui.BORDER);
        ui.tri(x + 5, y0 + 4, 7, 5, 2, Ui.TEXT);
        int tw = ui.font.width("Visuals");
        g.fill(x + 16, y0 + 1, x + 16 + tw + 12, y0 + TAB_H, Ui.TAB);
        ui.text("Visuals", x + 22, y0 + 4, Ui.TEXT);

        int viewH = h - TAB_H - 4;
        ui.setClip(x + 1, y0 + TAB_H + 2, w - 1, viewH);
        int cx = x + 8, cw = w - 22, start = y0 + TAB_H + 4 - (int) visScroll, cy = start;

        ui.section("GUI", cx, cy, cw);
        cy += 14;
        Visuals.chat = ui.checkbox("Chat", cx, cy, Visuals.chat, true);
        cy += 14;
        Visuals.bossBar = ui.checkbox("Boss Bar", cx, cy, Visuals.bossBar, true);
        cy += 14;
        Visuals.titleText = ui.checkbox("Title Text", cx, cy, Visuals.titleText, true);
        cy += 14;
        Visuals.scoreboard = ui.checkbox("Scoreboard", cx, cy, Visuals.scoreboard, true);
        cy += 14;
        Visuals.actionBar = ui.checkbox("Action Bar", cx, cy, Visuals.actionBar, true);
        cy += 14;

        ui.section("World", cx, cy, cw);
        cy += 14;
        ui.checkbox("Render Blocks", cx, cy, true, false);
        cy += 14;
        Visuals.entities = ui.checkbox("Render Entities", cx, cy, Visuals.entities, true);
        cy += 14;
        Visuals.players = ui.checkbox("Render Players", cx, cy, Visuals.players, true);
        cy += 14;
        ui.checkbox("Render Particles", cx, cy, true, false);
        cy += 14;
        ui.checkbox("Render Sky", cx, cy, true, false);
        cy += 14;
        Visuals.nametags = ui.checkbox("Render Nametags", cx, cy, Visuals.nametags, true);
        cy += 14;
        ui.checkbox("Render Beacon Beams", cx, cy, true, false);
        cy += 14;

        ui.section("Overrides", cx, cy, cw);
        cy += 14;
        Visuals.ovFog = ui.checkbox("Override Fog", cx, cy, Visuals.ovFog, true);
        cy += 14;
        if (Visuals.ovFog) {
            Visuals.vFog = Math.max(8, ui.numField("vFog", cx + 14, cy, cw - 14, Visuals.vFog, 8));
            cy += 16;
        }
        ui.checkbox("Override Fog Colour", cx, cy, false, false);
        cy += 14;
        Visuals.ovFov = ui.checkbox("Override FOV", cx, cy, Visuals.ovFov, true);
        cy += 14;
        if (Visuals.ovFov) {
            Visuals.vFov = Fov.clamp(ui.numField("vFov", cx + 14, cy, cw - 14, Visuals.vFov, 1), Visuals.vFov);
            cy += 16;
        }
        Visuals.ovTime = ui.checkbox("Override Time", cx, cy, Visuals.ovTime, true);
        cy += 14;
        if (Visuals.ovTime) {
            Visuals.vTime = ui.numField("vTime", cx + 14, cy, cw - 14, Visuals.vTime, 100);
            cy += 16;
        }
        ui.checkbox("Night Vision", cx, cy, false, false);
        cy += 14;
        ui.checkbox("Camera Shake", cx, cy, false, false);
        cy += 14;
        Visuals.ovRoll = ui.checkbox("Camera Roll", cx, cy, Visuals.ovRoll, true);
        cy += 14;
        if (Visuals.ovRoll) {
            Visuals.vRoll = ui.numField("vRoll", cx + 14, cy, cw - 14, Visuals.vRoll, 1);
            cy += 16;
        }
        List<String> weather = List.of("No Override", "Clear", "Rain", "Thunder");
        int cw2 = Math.max(60, cw - 46);
        int sel = ui.combo("vWeather", cx, cy, cw2, weather.get(Visuals.weather), weather);
        if (sel >= 0) Visuals.weather = sel;
        ui.text("Weather", cx + cw2 + 5, cy + 3, Ui.TEXT);
        cy += 17;

        ui.section("Other", cx, cy, cw);
        cy += 14;
        Visuals.thirds = ui.checkbox("Rule of Thirds Guide", cx, cy, Visuals.thirds, true);
        cy += 14;
        Visuals.center = ui.checkbox("Center Guide", cx, cy, Visuals.center, true);
        cy += 14;
        Visuals.keepAspect = ui.checkbox("Keep Aspect Ratio", cx, cy, Visuals.keepAspect, true);
        cy += 14;
        Visuals.showPath = ui.checkbox("Show Camera Path", cx, cy, Visuals.showPath, true);
        cy += 14;

        int contentH = cy - start;
        ui.clearClip();
        double max = Math.max(0, contentH - viewH + 4);
        if (ui.hover(x, y0, w, h) && ui.scroll != 0) {
            visScroll -= ui.scroll * 14;
            ui.scroll = 0;
        }
        visScroll = Mth.clamp(visScroll, 0, max);
        if (max > 0) {
            int bh = Math.max(16, (int) (viewH * viewH / (double) contentH));
            int by = y0 + TAB_H + 2 + (int) ((viewH - bh) * (visScroll / max));
            g.fill(width - 4, by, width - 1, by + bh, Ui.LINE);
        }
    }

    // ------------------------------------------------------------------ fenêtres

    private void drawWindow(GuiGraphics g, Win w) {
        g.fill(w.x - 1, w.y - 1, w.x + w.w + 1, w.y + w.h + 1, Ui.BORDER);
        g.fill(w.x, w.y, w.x + w.w, w.y + w.h, Ui.WIN_BG);
        g.fill(w.x, w.y, w.x + w.w, w.y + TITLE_H, Ui.WIN_TITLE);
        ui.text(w.title, w.x + 6, w.y + 3, Ui.TEXT);
        int cx = w.x + w.w - 12, cy = w.y + 4;
        for (int i = 0; i < 6; i++) {
            g.fill(cx + i, cy + i, cx + i + 2, cy + i + 1, Ui.TEXT);
            g.fill(cx + 5 - i, cy + i, cx + 7 - i, cy + i + 1, Ui.TEXT);
        }
        int contentViewport = Math.max(12, w.h - TITLE_H - 4);
        if (ui.hover(w.x, w.y, w.w, w.h) && ui.scroll != 0 &&
                (w.contentScroll > 0 || contentViewport < TITLE_H + 6 + 300)) {
            w.contentScroll = Math.max(0, w.contentScroll - ui.scroll * 16);
            ui.scroll = 0;
        }
        ui.setClip(w.x + 1, w.y + TITLE_H + 1, w.w - 2, contentViewport);
        int used = EditorWindows.draw(ui, this, w, w.x + 8,
                w.y + TITLE_H + 6 - (int)w.contentScroll);
        ui.clearClip();
        w.h = Math.max(TITLE_H + 14, Math.min(Math.max(40, height - MENU_H - 6), TITLE_H + 6 + used + 8));
        w.contentScroll = Mth.clamp(w.contentScroll, 0, Math.max(0, TITLE_H + 6 + used + 8 - w.h));
        keepWindowInside(w);
    }

    // ------------------------------------------------------------------ timeline

    private static String mmss(long ms) {
        long s = Math.max(0, ms) / 1000;
        return String.format(Locale.ROOT, "%02d:%02d", s / 60, s % 60);
    }

    private void drawTimeline(GuiGraphics g) {
        int top = tlTop(), lw = labelW();
        g.fill(0, top, width, height, Ui.PANEL_DARK);
        g.fill(0, top, width, top + 1, Ui.BORDER);
        g.fill(0, top + TAB_H, lw, height, 0xFF18181F);
        g.fill(lw - 1, top + TAB_H, lw, height, Ui.BORDER);

        String title = "Timeline (" + mmss(ReplayManager.timeMs()) + "/" + ReplayManager.timeMs() / 50 + ")";
        ui.tri(5, top + 4, 7, 5, 2, Ui.TEXT);
        g.fill(16, top + 1, 16 + ui.font.width(title) + 12, top + TAB_H, Ui.TAB);
        ui.text(title, 22, top + 4, Ui.TEXT);

        drawTransport(top + TAB_H + 3);

        List<Integer> rows = visibleRows();
        int by = rowsY();
        for (int i = 0; i < rows.size(); i++) {
            int t = rows.get(i), ry = by + i * ROW_H;
            boolean en = Timeline.enabled(t);
            g.fill(0, ry, lw - 1, ry + ROW_H, i % 2 == 0 ? 0xFF1B1B23 : 0xFF18181F);
            ui.text(Timeline.trackName(t), 6, ry + 3, en ? Ui.TEXT : Ui.TEXT_DIM);
            int bx = lw - 3 * 13 - 3;
            if (miniButton(bx, ry + 2, 0)) addKeyAt(t, ReplayManager.timeMs());
            if (miniButton(bx + 13, ry + 2, 1)) removeNearest(t);
            if (miniButton(bx + 26, ry + 2, en ? 2 : 3)) Timeline.setEnabled(t, !en);
            if (ui.clicked(0, ry, bx, ROW_H, 1)) {
                ui.openMenu(ui.mx, ui.my, List.of(new MenuItem("Remove track", () -> {
                    Timeline.removeTrack(t);
                    selection.removeIf(k -> k.track() == t);
                })));
            }
        }
        List<MenuItem> hidden = new ArrayList<>();
        for (int t = 0; t < Timeline.trackCount(); t++) {
            final int track = t;
            if (!Timeline.visible(t)) hidden.add(new MenuItem(Timeline.trackName(t), () -> Timeline.setVisible(track, true)));
        }
        int addY = by + rows.size() * ROW_H + 4;
        if (ui.button("Add Element", 6, addY, 84, Ui.H, true, !hidden.isEmpty())) ui.openMenu(6, addY + Ui.H, hidden);

        drawCanvas(g, rows);
    }

    /** kind : 0 = +, 1 = -, 2 = activé, 3 = désactivé. */
    private boolean miniButton(int x, int y, int kind) {
        boolean hov = ui.hover(x, y, 11, 11);
        int bg = hov ? Ui.PINK_HOVER : Ui.PINK;
        ui.g.fill(x, y, x + 11, y + 11, bg);
        int c = 0xFFFFFFFF;
        switch (kind) {
            case 0 -> {
                ui.g.fill(x + 2, y + 5, x + 9, y + 6, c);
                ui.g.fill(x + 5, y + 2, x + 6, y + 9, c);
            }
            case 1 -> ui.g.fill(x + 2, y + 5, x + 9, y + 6, c);
            case 2 -> ui.circle(x + 5, y + 5, 3, c);
            default -> {
                ui.circle(x + 5, y + 5, 3, c);
                ui.circle(x + 5, y + 5, 1, bg);
            }
        }
        return ui.clicked(x, y, 11, 11, 0);
    }

    private void drawTransport(int y) {
        int x = 4;
        for (int i = 0; i < 5; i++) {
            int bx = x + i * 19;
            boolean hov = ui.hover(bx, y, 17, 16);
            if (hov) ui.g.fill(bx, y, bx + 17, y + 16, Ui.TAB);
            int c = Ui.TEXT;
            switch (i) {
                case 0 -> {
                    ui.g.fill(bx + 3, y + 3, bx + 5, y + 13, c);
                    ui.tri(bx + 6, y + 3, 8, 10, 1, c);
                }
                case 1 -> {
                    ui.tri(bx + 2, y + 3, 7, 10, 1, c);
                    ui.tri(bx + 9, y + 3, 7, 10, 1, c);
                }
                case 2 -> {
                    if (ReplayManager.playing) {
                        ui.g.fill(bx + 4, y + 3, bx + 7, y + 13, c);
                        ui.g.fill(bx + 10, y + 3, bx + 13, y + 13, c);
                    } else {
                        ui.tri(bx + 4, y + 2, 10, 12, 0, c);
                    }
                }
                case 3 -> {
                    ui.tri(bx + 1, y + 3, 7, 10, 0, c);
                    ui.tri(bx + 8, y + 3, 7, 10, 0, c);
                }
                default -> {
                    ui.tri(bx + 3, y + 3, 8, 10, 0, c);
                    ui.g.fill(bx + 12, y + 3, bx + 14, y + 13, c);
                }
            }
            if (ui.clicked(bx, y, 17, 16, 0)) {
                switch (i) {
                    case 0 -> ReplayManager.seek(minecraft, Math.max(0, Timeline.inPoint));
                    case 1 -> jumpKey(false);
                    case 2 -> ReplayManager.togglePlay();
                    case 3 -> jumpKey(true);
                    default -> ReplayManager.seek(minecraft, Timeline.outPoint >= 0 ? Timeline.outPoint : ReplayManager.duration());
                }
            }
        }
    }

    private long[] shownRange() {
        return Timeline.visibleRange(ReplayManager.duration());
    }

    /**
     * Keep range handles reachable when the timeline is zoomed or panned and
     * the real marker lies outside the viewport. The handle is pinned to the
     * nearest visible edge; dragging it will auto-pan the timeline.
     */
    private int rangeHandleX(long time) {
        double x = timeToX(time);
        double min = areaX() + 4.0;
        double max = Math.max(min, width - 4.0);
        if (!Double.isFinite(x)) return (int) Math.round(min);
        return (int) Math.round(Math.max(min, Math.min(max, x)));
    }

    private void drawRangeHandle(GuiGraphics g, long time, int rb) {
        int px = rangeHandleX(time);
        g.fill(px - 4, rb - 11, px + 5, rb + 1, 0xFFFFFFFF);
        g.fill(px - 1, rb - 9, px + 2, rb - 1, Ui.PINK);
    }

    /**
     * The range gesture is polled directly from GLFW while its owning button is
     * down. Screen.mouseDragged is not the sole source of truth: Forge/vanilla
     * can route a transient drag/release to an overlay, which used to leave the
     * handle visually present but no longer updating.
     */
    private void pollRangeHandleDrag() {
        if (drag != Drag.IN && drag != Drag.OUT || rangeDragButton < 0
                || minecraft == null || Exporter.isRunning()) return;
        long window = minecraft.getWindow().getWindow();
        if (GLFW.glfwGetMouseButton(window, rangeDragButton) != GLFW.GLFW_PRESS) return;
        GLFW.glfwGetCursorPos(window, physicalMouseX, physicalMouseY);
        double scale = minecraft.getWindow().getGuiScale();
        updateRangeHandleDrag(physicalMouseX[0] / scale, true);
    }

    private void updateRangeHandleDrag(double mx, boolean allowAutoPan) {
        if (drag != Drag.IN && drag != Drag.OUT) return;

        if (allowAutoPan) {
            long now = System.nanoTime();
            double elapsed = Math.max(0L, now - rangeAutoPanNanos) / 1_000_000_000.0;
            rangeAutoPanNanos = now;
            double direction = drag == Drag.OUT && mx >= width - 18.0 ? 1.0
                    : drag == Drag.IN && mx <= areaX() + 18.0 ? -1.0 : 0.0;
            if (direction != 0.0) {
                double edge = direction > 0.0
                        ? Mth.clamp((mx - (width - 18.0)) / 18.0, 0.15, 1.0)
                        : Mth.clamp(((areaX() + 18.0) - mx) / 18.0, 0.15, 1.0);
                viewStart = Math.max(0.0, viewStart + direction * elapsed * 1500.0 * edge);
            }
        }

        long duration = Math.max(0L, ReplayManager.duration());
        if (duration == 0L) {
            Timeline.inPoint = Timeline.outPoint = -1L;
            Timeline.touch();
            return;
        }

        long minSpan = Math.min(50L, duration);
        long wanted = Math.max(0L, Math.min(rangeDragTime(mx), duration));
        if (drag == Drag.IN) {
            long end = Timeline.outPoint >= 0L
                    ? Math.min(Timeline.outPoint, duration)
                    : Math.min(shownRange()[1], duration);
            end = Math.max(minSpan, end);
            Timeline.outPoint = end;
            Timeline.inPoint = Math.max(0L, Math.min(wanted, end - minSpan));
        } else {
            long start = Timeline.inPoint >= 0L
                    ? Math.min(Timeline.inPoint, duration)
                    : Math.max(0L, Math.min(shownRange()[0], duration));
            start = Math.min(start, duration - minSpan);
            Timeline.inPoint = start;
            Timeline.outPoint = Math.min(duration, Math.max(wanted, start + minSpan));
        }
        Timeline.touch();
    }

    private long rangeDragTime(double mx) {
        return Math.round((xToTime(mx) + rangeDragOffsetMs) / 50.0) * 50L;
    }

    private void drawCanvas(GuiGraphics g, List<Integer> rows) {
        int top = tlTop(), ax = areaX(), ry0 = rulerY(), rb = ry0 + TRANSPORT_H;
        ui.setClip(ax, top + TAB_H, width - ax, tlH() - TAB_H);
        g.fill(ax, ry0, width, rb, 0xFF17171E);
        g.fill(ax, rb - 1, width, rb, Ui.BORDER);

        double[] steps = {50, 100, 250, 500, 1000, 2000, 5000, 10000, 15000, 30000, 60000, 120000, 300000, 600000, 1800000};
        double step = steps[steps.length - 1];
        for (double s : steps) {
            if (s * pxPerMs >= 70) {
                step = s;
                break;
            }
        }
        for (double t = Math.floor(viewStart / step) * step; timeToX(t) < width + 40; t += step) {
            int x = (int) timeToX(t);
            if (t >= 0) {
                g.fill(x, ry0 + 12, x + 1, rb - 1, Ui.TEXT_DIM);
                String label = mmss((long) t);
                if (step < 1000) label += String.format(Locale.ROOT, ".%d", ((long) t % 1000) / 100);
                ui.text(label, x + 3, ry0 + 2, Ui.TEXT);
            }
            for (int m = 1; m < 4; m++) {
                double tm = t + step * m / 4.0;
                if (tm >= 0) g.fill((int) timeToX(tm), rb - 6, (int) timeToX(tm) + 1, rb - 1, 0xFF55556A);
            }
        }

        // Plage d'export (barre rose sous la règle). Les poignées peuvent être
        // hors écran, mais ne doivent jamais produire de coordonnées int débordantes.
        long[] rg = shownRange();
        double x0 = timeToX(rg[0]), x1 = timeToX(rg[1]);
        if (Double.isFinite(x0) && Double.isFinite(x1)) {
            int left = (int) Math.max(ax, Math.min(width, x0));
            int right = (int) Math.max(ax, Math.min(width, x1));
            if (right > left) g.fill(left, rb - 5, right, rb - 1, Ui.PINK);
            drawRangeHandle(g, rg[0], rb);
            drawRangeHandle(g, rg[1], rb);
        }

        for (Marker m : ReplayManager.markers()) {
            int x = (int) timeToX(m.time());
            g.fill(x, ry0 + 1, x + 1, ry0 + 9, 0xFFEB48B5);
            g.fill(x + 1, ry0 + 1, x + 5, ry0 + 5, 0xFFEB48B5);
        }

        int by = rowsY();
        for (int i = 0; i < rows.size(); i++) {
            int track = rows.get(i), ry = by + i * ROW_H;
            g.fill(ax, ry, width, ry + ROW_H, i % 2 == 0 ? 0xFF16161C : 0xFF191920);
            g.fill(ax, ry + ROW_H - 1, width, ry + ROW_H, 0xFF101015);
            boolean en = Timeline.enabled(track);
            for (long t : Timeline.times(track)) {
                boolean sel = selection.contains(new KeyRef(track, t));
                long shift = sel && drag == Drag.KEYS ? dragDelta : 0;
                int x = (int) timeToX(t + shift);
                if (x < ax - 8 || x > width + 8) continue;
                int cy = ry + ROW_H / 2;
                int c = en ? (sel ? Ui.PINK_HOVER : 0xFFFFFFFF) : 0xFF8A8A98;
                Interp interp = interpOf(new KeyRef(track, t));
                // Linear = losange, Smooth = cercle, Hermite = carré : types immédiatement visibles.
                if (sel) ui.circle(x, cy, 6, Ui.PINK);
                switch (interp) {
                    case LINEAR -> {
                        for (int d = -4; d <= 4; d++) {
                            int half = 4 - Math.abs(d);
                            g.fill(x - half, cy + d, x + half + 1, cy + d + 1, c);
                        }
                    }
                    case SMOOTH -> ui.circle(x, cy, 4, c);
                    case HERMITE -> g.fill(x - 4, cy - 4, x + 5, cy + 5, c);
                }
            }
        }

        // Sélection rectangulaire multi-pistes avec glisser gauche sur le fond de timeline.
        if (drag == Drag.BOX) {
            int bx0 = (int) Math.max(ax, Math.min(dragStartX, boxEndX));
            int bx1 = (int) Math.min(width, Math.max(dragStartX, boxEndX));
            int by0 = (int) Math.max(rowsY(), Math.min(dragStartY, boxEndY));
            int by1 = (int) Math.min(height, Math.max(dragStartY, boxEndY));
            if (bx1 > bx0 && by1 > by0) {
                g.fill(bx0, by0, bx1, by1, 0x44EB48B5);
                ui.border(bx0, by0, bx1 - bx0, by1 - by0, Ui.PINK);
            }
        }
        int px = (int) timeToX(ReplayManager.timeMs());
        g.fill(px, rb - 1, px + 1, height, 0xFFFFFFFF);
        ui.tri(px - 4, rb - 10, 9, 8, 2, 0xFFFFFFFF);
        ui.clearClip();
    }

    // ------------------------------------------------------------------ clics sur la timeline

    private boolean timelineClick(double mx, double my, int button) {
        int rb = rowsY();
        if (button == 2) {
            drag = Drag.PAN;
            dragStartX = mx;
            panStartView = viewStart;
            return true;
        }
        if (my < rb) {
            if (button != 0) return true;
            long[] rg = shownRange();
            int xin = rangeHandleX(rg[0]), xout = rangeHandleX(rg[1]);
            double din = Math.abs(mx - xin), dout = Math.abs(mx - xout);
            boolean inHit = my >= rb - 13 && my <= rb + 2 && din <= 10.0;
            boolean outHit = my >= rb - 13 && my <= rb + 2 && dout <= 10.0;
            if (inHit || outHit) {
                checkpoint();
                // If the handles overlap on a short range, pick the one nearest
                // the cursor instead of always selecting the start marker.
                drag = inHit && (!outHit || din < dout) ? Drag.IN : Drag.OUT;
                long marker = drag == Drag.IN ? rg[0] : rg[1];
                rangeDragOffsetMs = marker - xToTime(mx);
                rangeDragButton = button;
                rangeAutoPanNanos = System.nanoTime();
                dragStartX = mx;
            } else {
                drag = Drag.SCRUB;
                scrubTo(mx, false);
            }
            return true;
        }
        List<Integer> rows = visibleRows();
        int idx = (int) ((my - rb) / ROW_H);
        if (idx < 0 || idx >= rows.size()) {
            if (button == 0) {
                startBox(mx, my);
            }
            return true;
        }
        int track = rows.get(idx);
        KeyRef hit = hitKey(track, mx);
        if (button == 0) {
            if (hit != null) {
                long now = System.currentTimeMillis();
                boolean dbl = hit.equals(lastClickKey) && now - lastClickTime < 350;
                lastClickKey = hit;
                lastClickTime = now;
                if (hasShiftDown() || hasControlDown()) {
                    if (!selection.remove(hit)) selection.add(hit);
                } else if (!selection.contains(hit)) {
                    selection.clear();
                    selection.add(hit);
                }
                if (dbl) goToRef(hit);
                drag = Drag.KEYS;
                dragStartX = mx;
                dragDelta = 0;
            } else {
                startBox(mx, my);
            }
        } else if (button == 1) {
            long at = Math.max(0, Math.round(xToTime(mx) / 50.0) * 50);
            if (hit != null) {
                if (!selection.contains(hit)) {
                    selection.clear();
                    selection.add(hit);
                }
                // Directement le panneau d'édition compact, sans menu intermédiaire.
                wKey.x = Mth.clamp((int) mx + 8, 0, Math.max(0, width - wKey.w));
                wKey.y = Mth.clamp((int) my - 14, MENU_H, Math.max(MENU_H, height - 180));
                openWin(wKey);
            } else {
                ui.openMenu((int) mx, (int) my, List.of(
                        new MenuItem("Add " + Timeline.trackName(track) + " keyframe here", () -> addKeyAt(track, at))));
            }
        }
        return true;
    }

    private void startBox(double mx, double my) {
        drag = Drag.BOX;
        dragStartX = boxEndX = mx;
        dragStartY = boxEndY = my;
        additiveBox = hasControlDown() || hasShiftDown();
        boxBaseSelection.clear();
        if (additiveBox) boxBaseSelection.addAll(selection);
        else selection.clear();
    }

    private void updateBox(double mx, double my) {
        boxEndX = mx;
        boxEndY = my;
        selection.clear();
        selection.addAll(boxBaseSelection);
        double minX = Math.min(dragStartX, boxEndX), maxX = Math.max(dragStartX, boxEndX);
        double minY = Math.min(dragStartY, boxEndY), maxY = Math.max(dragStartY, boxEndY);
        List<Integer> rows = visibleRows();
        for (int i = 0; i < rows.size(); i++) {
            double ry = rowsY() + i * ROW_H + ROW_H / 2.0;
            if (ry < minY || ry > maxY) continue;
            int track = rows.get(i);
            for (long t : Timeline.times(track)) {
                double kx = timeToX(t);
                if (kx >= minX && kx <= maxX) selection.add(new KeyRef(track, t));
            }
        }
    }

    private KeyRef hitKey(int track, double mx) {
        for (long t : Timeline.times(track)) if (Math.abs(timeToX(t) - mx) <= 6) return new KeyRef(track, t);
        return null;
    }

    private void scrubTo(double mx, boolean finalSeek) {
        long t = (long) Math.max(0, Math.min(xToTime(mx), ReplayManager.duration()));
        ReplayManager.seek(minecraft, t);     // le monde rattrape en arrière-plan : aucun gel pendant le glisser
    }

    private long snap(double mx) {
        long t = Math.max(0, Math.round(xToTime(mx) / 50.0) * 50);
        if (hasShiftDown()) {
            for (long k : Timeline.allTimes()) if (Math.abs(timeToX(k) - mx) <= 8) return k;
        }
        return t;
    }

    // ------------------------------------------------------------------ souris

    private void beginLook() {
        drag = Drag.NONE;
        cameraFocus = true;
        timelineFocus = false;
        flying = true;
        prevMouseX = prevMouseY = Double.NaN;
        previousFrameNanos = 0L;
        ReplayManager.previewing = false;
        ReplayManager.stopFollow();
        captureCursor();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (Exporter.isRunning()) return true;
        if (cursorCaptured) {
            if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                int[] frame = frameRect();
                if (openPlayerAt(frame[0] + frame[2] / 2.0, frame[1] + frame[3] / 2.0)) {
                    onPlayerSpectate();
                }
            }
            return true;
        }
        if (uiHidden) {
            beginLook();
            return true;
        }
        // Un clic hors de la vue rend immédiatement le contrôle à la timeline / aux panneaux.
        cameraFocus = false;
        timelineFocus = !ui.popupOpen() && layerAt(mx, my) == 0 && my >= tlTop();
        flying = false;
        if (ui.popupOpen() && !ui.popupContains(mx, my)) {
            ui.closePopup();
            return true;
        }
        int layer = layerAt(mx, my);
        if (layer >= 10 && layer < Ui.POPUP_LAYER) {
            Win w = windows.get(layer - 10);
            windows.remove(w);
            windows.add(w);
            layer = 10 + windows.size() - 1;
            if (button == 0 && my < w.y + TITLE_H) {
                if (mx >= w.x + w.w - 16) {
                    w.open = false;
                } else {
                    dragWin = w;
                    dragOffX = (int) (mx - w.x);
                    dragOffY = (int) (my - w.y);
                    drag = Drag.WIN;
                }
                return true;
            }
        } else if (layer == 0) {
            if (button == 0) {
                if (onRpSplit(mx, my)) { drag = Drag.SPLIT_RP; return true; }
                if (onTlSplit(my)) { drag = Drag.SPLIT_TL; return true; }
                if (onLabelSplit(mx, my)) { drag = Drag.SPLIT_LABEL; return true; }
            }
            if (inViewport(mx, my)) {
                if (button == 1 && openPlayerAt(mx, my)) return true;
                beginLook(); // clic gauche OU droit : verrouillage logique de la caméra
                return true;
            }
            if (my >= rulerY() && mx >= areaX()) return timelineClick(mx, my, button);
        }
        Ui.Click c = new Ui.Click(mx, my, button);
        c.layer = layer;
        ui.click = c;
        return true;
    }

    /** Picking depuis le pixel de la vue, pas seulement le réticule central. */
    private boolean openPlayerAt(double mx, double my) {
        if (minecraft == null || minecraft.level == null || minecraft.player == null) return false;
        int[] r = frameRect();
        if (mx < r[0] || mx >= r[0] + r[2] || my < r[1] || my >= r[1] + r[3]) return false;
        Vec3 forward = minecraft.player.getLookAngle().normalize();
        Vec3 right = new Vec3(0, 1, 0).cross(forward).normalize();
        Vec3 up = forward.cross(right).normalize();
        double fov = Fov.clamp(ReplayManager.fovOverride > 0 ? ReplayManager.fovOverride : minecraft.options.fov().get(), Fov.DEFAULT_DEGREES);
        double vertical = Math.tan(Math.toRadians(fov / 2.0));
        double aspect = (double) r[2] / r[3];
        double sx = ((mx - r[0]) / r[2] * 2 - 1) * vertical * aspect;
        double sy = (1 - (my - r[1]) / r[3] * 2) * vertical;
        Vec3 direction = forward.add(right.scale(sx)).add(up.scale(sy)).normalize();
        Vec3 origin = minecraft.player.getEyePosition();
        Player nearest = null;
        double best = Double.POSITIVE_INFINITY;
        for (Player target : minecraft.level.players()) {
            if (target == minecraft.player || target.isRemoved()) continue;
            // Hitbox réelle : aucune marge invisible autour du joueur.
            AABB bounds = target.getBoundingBox();
            var intersect = bounds.clip(origin, origin.add(direction.scale(8)));
            if (intersect.isEmpty()) continue;
            // Un mur opaque entre la caméra et le joueur empêche la sélection.
            var wall = minecraft.level.clip(new ClipContext(origin, intersect.get(),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, minecraft.player));
            if (wall.getType() != net.minecraft.world.phys.HitResult.Type.MISS
                    && wall.getLocation().distanceToSqr(origin) + 0.0001 < intersect.get().distanceToSqr(origin)) continue;
            double d = intersect.get().distanceToSqr(origin);
            if (d < best) { best = d; nearest = target; }
        }
        if (nearest == null) return false;
        contextPlayer = nearest.getUUID();
        wPlayer.x = Mth.clamp((int) mx + 6, 0, Math.max(0, width - wPlayer.w));
        wPlayer.y = Mth.clamp((int) my - 10, MENU_H, Math.max(MENU_H, height - 145));
        openWin(wPlayer);
        return true;
    }

    public UUID selectedPlayer() { return contextPlayer; }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        switch (drag) {
            case SCRUB -> scrubTo(mx, false);
            case KEYS -> {
                long min = Long.MAX_VALUE;
                for (KeyRef r : selection) min = Math.min(min, r.time());
                dragDelta = Math.max(-min, Math.round((mx - dragStartX) / pxPerMs / 50.0) * 50L);
            }
            case BOX -> updateBox(mx, my);
            case PAN -> viewStart = Math.max(0, panStartView - (mx - dragStartX) / pxPerMs);
            case WIN -> {
                dragWin.x = Mth.clamp((int) mx - dragOffX, 0, Math.max(0, width - dragWin.w));
                dragWin.y = Mth.clamp((int) my - dragOffY, 0, Math.max(0, height - 20));
            }
            case IN, OUT -> {
                // Updated from the frame poll below so intermittent mouse-drag callbacks
                // cannot silently drop the active range-handle gesture.
            }
            case SPLIT_RP -> rpWidthPref = Mth.clamp(width - (int) mx, 100, Math.max(100, width / 2));
            case SPLIT_TL -> tlHeightPref = Mth.clamp(height - (int) my, 70, Math.max(70, height * 2 / 3));
            case SPLIT_LABEL -> labelWidthPref = Mth.clamp((int) mx, 70, Math.max(70, width / 3));
            case LOOK -> rotateCamera(dx, dy);
            default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        Drag d = drag;
        // A release from another mouse button must not terminate the active
        // left-button range drag. This was an intermittent source of a stuck end handle.
        if ((d == Drag.IN || d == Drag.OUT) && button != rangeDragButton) return false;
        if (d == Drag.IN || d == Drag.OUT) {
            updateRangeHandleDrag(mx, false);
            drag = Drag.NONE;
            rangeDragButton = -1;
            return true;
        }

        drag = Drag.NONE;
        // Ne pas couper le vol au relâchement : le focus persiste jusqu'au clic dans une autre zone.
        dragWin = null;
        if (d == Drag.SCRUB) scrubTo(mx, true);
        else if (d == Drag.KEYS) commitDrag();
        else if (d == Drag.BOX) updateBox(mx, my);
        return d != Drag.NONE;
    }

    @Override
    public void mouseMoved(double mx, double my) {
        // Un Screen ne reçoit pas les deltas souris comme le jeu normal.
        // La caméra lit les coordonnées virtuelles GLFW directement au rendu.
        super.mouseMoved(mx, my);
    }

    private void pollCapturedLook() {
        if (!cameraFocus || minecraft == null) return;
        long window = minecraft.getWindow().getWindow();
        if (GLFW.glfwGetInputMode(window, GLFW.GLFW_CURSOR) != GLFW.GLFW_CURSOR_DISABLED) {
            captureCursor();
            return;
        }
        GLFW.glfwGetCursorPos(window, physicalMouseX, physicalMouseY);
        double mx = physicalMouseX[0], my = physicalMouseY[0];
        if (!Double.isNaN(prevMouseX)) {
            double scale = minecraft.getWindow().getGuiScale();
            double dx = (mx - prevMouseX) / scale;
            double dy = (my - prevMouseY) / scale;
            if (Math.abs(dx) < 500 && Math.abs(dy) < 500) rotateCamera(dx, dy);
        }
        prevMouseX = mx;
        prevMouseY = my;
    }

    private void rotateCamera(double dx, double dy) {
        LocalPlayer p = minecraft.player;
        if (p == null) return;
        p.setYRot(p.getYRot() + (float) (dx * ReplayManager.lookSens));
        p.setXRot(Mth.clamp(p.getXRot() + (float) (dy * ReplayManager.lookSens), -90f, 90f));
        p.yRotO = p.getYRot();
        p.xRotO = p.getXRot();
    }

    private void commitDrag() {
        if (dragDelta != 0) {
            checkpoint();
            List<Object[]> moved = new ArrayList<>();
            for (KeyRef r : selection) moved.add(new Object[]{r.track(), Timeline.take(r.track(), r.time()), r.time()});
            selection.clear();
            for (Object[] m : moved) {
                int track = (Integer) m[0];
                long nt = Math.max(0, (Long) m[2] + dragDelta);
                if (m[1] != null) {
                    Timeline.putAt(track, m[1], nt);
                    selection.add(new KeyRef(track, nt));
                }
            }
        }
        dragDelta = 0;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (Exporter.isRunning()) return true;
        if (uiHidden) {
            adjustFlySpeed(delta);
            return true;
        }
        ui.scroll = delta;     // consommé par le widget survolé (champ numérique, liste, panneau) à la prochaine image
        if (layerAt(mx, my) == 0) {
            if (my >= tlTop() && mx >= areaX()) {
                if (hasShiftDown()) {
                    viewStart = Math.max(0, viewStart - delta * 60 / pxPerMs);
                } else {
                    double anchor = xToTime(mx);
                    pxPerMs = Mth.clamp(pxPerMs * Math.pow(1.2, delta), minPx(), 2.0);
                    viewStart = Math.max(0, anchor - (mx - areaX()) / pxPerMs);
                }
                ui.scroll = 0;
            } else if (inViewport(mx, my)) {
                adjustFlySpeed(delta);
                ui.scroll = 0;
            }
        }
        return true;
    }

    private void adjustFlySpeed(double delta) {
        ReplayManager.flySpeed = Mth.clamp(ReplayManager.flySpeed * (delta > 0 ? 1.2 : 1 / 1.2), 0.02, 20.0);
    }

    // ------------------------------------------------------------------ clavier

    @Override
    public boolean charTyped(char c, int mods) {
        return ui.charTyped(c) || super.charTyped(c, mods);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (Exporter.isRunning()) {
            if (key == InputConstants.KEY_ESCAPE) Exporter.cancel(minecraft);
            return true;
        }
        boolean ctrl = hasControlDown(), shift = hasShiftDown();
        // Vanilla debug gamemode selector, without any extra Realisator button.
        if (key == GLFW.GLFW_KEY_F4 && InputConstants.isKeyDown(minecraft.getWindow().getWindow(), GLFW.GLFW_KEY_F3)) {
            releaseCursor();
            cameraFocus = flying = false;
            minecraft.setScreen(new GameModeSwitcherScreen());
            return true;
        }
        if (ctrl && (key == GLFW.GLFW_KEY_W || key == GLFW.GLFW_KEY_Z) && !shift) {
            undoAction(); return true;
        }
        if (ctrl && (key == GLFW.GLFW_KEY_Y || (key == GLFW.GLFW_KEY_Z && shift))) {
            redoAction(); return true;
        }
        if (ui.isEditing()) {
            ui.keyPressed(key, ctrl);
            return true;
        }
        if (key == InputConstants.KEY_ESCAPE) {
            if (cameraFocus) {
                cameraFocus = flying = false;
                releaseCursor();
                return true;
            }
            if (ui.popupOpen()) {
                ui.closePopup();
            } else if (uiHidden) {
                uiHidden = false;
                cameraFocus = flying = false;
            } else {
                Win top = null;
                for (Win w : windows) if (w.open) top = w;
                if (top != null) top.open = false; else onClose();
            }
            return true;
        }
        long step = ctrl ? 250 : shift ? 1000 : 50;
        switch (key) {
            case InputConstants.KEY_F1 -> uiHidden = !uiHidden;
            case InputConstants.KEY_SPACE -> {
                if (timelineFocus) ReplayManager.togglePlay();
                // Seulement le dernier clic dans la timeline donne accès au raccourci Play.
            }
            case InputConstants.KEY_LEFT -> ReplayManager.seekRelative(minecraft, -step);
            case InputConstants.KEY_RIGHT -> ReplayManager.seekRelative(minecraft, step);
            case InputConstants.KEY_UP -> jumpKey(true);
            case InputConstants.KEY_DOWN -> jumpKey(false);
            case InputConstants.KEY_K -> addKeyAt(0, ReplayManager.timeMs());
            case InputConstants.KEY_DELETE, InputConstants.KEY_BACKSPACE -> deleteSelection();
            case InputConstants.KEY_C -> {
                if (ctrl) copySelection();
            }
            case InputConstants.KEY_V -> {
                if (ctrl) pasteClipboard();
            }
            case InputConstants.KEY_A -> {
                if (ctrl) selectAll();
            }
            case InputConstants.KEY_I -> { checkpoint(); Timeline.inPoint = ctrl ? -1 : ReplayManager.timeMs(); Timeline.touch(); }
            case InputConstants.KEY_O -> { checkpoint(); Timeline.outPoint = ctrl ? -1 : ReplayManager.timeMs(); Timeline.touch(); }
            case InputConstants.KEY_P -> {
                ReplayManager.previewing = false;
                ReplayManager.togglePlay();
            }
            case InputConstants.KEY_X -> {
                if (ctrl) cutSelection();
            }
            case 61 -> zoomAround(1.25);          // touche « = »
            case InputConstants.KEY_MINUS -> zoomAround(0.8);
            default -> {
                return super.keyPressed(key, scan, mods);
            }
        }
        return true;
    }

    private void zoomAround(double f) {
        double anchor = ReplayManager.timeMs();
        double rel = (timeToX(anchor) - areaX());
        pxPerMs = Mth.clamp(pxPerMs * f, minPx(), 2.0);
        viewStart = Math.max(0, anchor - rel / pxPerMs);
    }

    // ------------------------------------------------------------------ actions sur les keyframes

    private double currentScalar(ScalarTrack st) {
        var level = minecraft.level;
        return switch (st) {
            case TIME -> level == null ? 0 : level.getDayTime();
            case RAIN -> level == null ? 0 : level.getRainLevel(1.0F);
            case FOG -> ReplayManager.fogEnd > 0 ? ReplayManager.fogEnd : minecraft.options.getEffectiveRenderDistance() * 16;
            case FOV -> ReplayManager.fovOverride > 0 ? ReplayManager.fovOverride : minecraft.options.fov().get();
            case ROLL -> ReplayManager.roll;
        };
    }

    private void addKeyAt(int track, long t) {
        checkpoint();
        if (track == 0) {
            LocalPlayer p = minecraft.player;
            if (p == null) return;
            float fov = ReplayManager.fovOverride > 0 ? ReplayManager.fovOverride : minecraft.options.fov().get();
            Timeline.add(new Keyframe(t, p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot(), ReplayManager.roll, fov, Timeline.current));
        } else if (track == Timeline.BLOCK_TRACK) {
            dev.replayforge.edit.BlockOverrides.addEmpty(t);
        } else {
            ScalarTrack st = ScalarTrack.values()[track - 1];
            Timeline.addScalar(st, new ScalarKey(t, currentScalar(st), Timeline.current));
        }
        Timeline.setVisible(track, true);
    }

    private void removeNearest(int track) {
        long now = ReplayManager.timeMs(), best = -1;
        for (long t : Timeline.times(track)) if (best < 0 || Math.abs(t - now) < Math.abs(best - now)) best = t;
        if (best >= 0) {
            checkpoint();
            Timeline.remove(track, best);
            selection.remove(new KeyRef(track, best));
        }
    }

    private Interp interpOf(KeyRef r) {
        Object o = Timeline.get(r.track(), r.time());
        if (o instanceof Keyframe k) return k.interp();
        if (o instanceof ScalarKey s) return s.interp();
        return Timeline.current;
    }

    private void cycleInterp(KeyRef r) {
        Object o = Timeline.get(r.track(), r.time());
        if (o instanceof Keyframe k) {
            replaceCamera(r, new Keyframe(k.time(), k.x(), k.y(), k.z(), k.yaw(), k.pitch(), k.roll(), k.fov(), k.interp().next()));
        } else if (o instanceof ScalarKey s) {
            replaceScalar(r, new ScalarKey(s.time(), s.value(), s.interp().next()));
        }
    }

    /** Applies one property update to all selected camera/scalar keyframes. */
    public int selectedCount() { return selection.size(); }

    public void bulkCurve(Interp curve) {
        List<KeyRef> items = new ArrayList<>(selection);
        if (items.isEmpty()) return;
        checkpoint();
        for (KeyRef ref : items) {
            Object obj = Timeline.get(ref.track(), ref.time());
            if (obj instanceof Keyframe k) {
                Timeline.remove(0, ref.time());
                Timeline.add(new Keyframe(k.time(), k.x(), k.y(), k.z(), k.yaw(), k.pitch(), k.roll(), k.fov(), curve));
            } else if (obj instanceof ScalarKey sk) {
                Timeline.remove(ref.track(), ref.time());
                Timeline.addScalar(ScalarTrack.values()[ref.track() - 1], new ScalarKey(sk.time(), sk.value(), curve));
            }
        }
    }

    /** Deltas preserve each keyframe's relative position, rotation and time. */
    public void bulkOffset(int component, double amount) {
        if (amount == 0 || selection.isEmpty()) return;
        checkpoint();
        List<KeyRef> items = new ArrayList<>(selection);
        // Remove first: moving multiple times must not delete neighbors.
        List<Object> values = new ArrayList<>();
        for (KeyRef ref : items) values.add(Timeline.get(ref.track(), ref.time()));
        for (KeyRef ref : items) if (component == 0) Timeline.remove(ref.track(), ref.time());
        selection.clear();
        for (int i = 0; i < items.size(); i++) {
            KeyRef ref = items.get(i);
            Object item = values.get(i);
            long time = Math.max(0, ref.time() + (component == 0 ? Math.round(amount * 50.0) : 0));
            if (item instanceof Keyframe k) {
                double x = k.x() + (component == 1 ? amount : 0);
                double y = k.y() + (component == 2 ? amount : 0);
                double z = k.z() + (component == 3 ? amount : 0);
                float yaw = k.yaw() + (component == 4 ? (float)amount : 0);
                float pitch = k.pitch() + (component == 5 ? (float)amount : 0);
                float roll = k.roll() + (component == 6 ? (float)amount : 0);
                float fov = k.fov() + (component == 7 ? (float)amount : 0);
                if (component != 0) Timeline.remove(0, ref.time());
                Timeline.add(new Keyframe(time, x, y, z, yaw, pitch, roll, fov, k.interp()));
                selection.add(new KeyRef(0, time));
            } else if (item instanceof ScalarKey sk) {
                if (component != 0) Timeline.remove(ref.track(), ref.time());
                double value = sk.value() + (component == 8 ? amount : 0);
                Timeline.addScalar(ScalarTrack.values()[ref.track() - 1], new ScalarKey(time, value, sk.interp()));
                selection.add(new KeyRef(ref.track(), time));
            } else if (item instanceof dev.replayforge.edit.BlockOverrides.Frame f) {
                if (component != 0) Timeline.remove(ref.track(), ref.time());
                Timeline.putAt(ref.track(), f, time);
                selection.add(new KeyRef(ref.track(), time));
            }
        }
    }

    public KeyRef singleSelection() { return selection.size() == 1 ? selection.iterator().next() : null; }

    public void replaceCamera(KeyRef old, Keyframe nk) {
        checkpoint();
        Timeline.remove(old.track(), old.time());
        Timeline.add(nk);
        selection.clear();
        selection.add(new KeyRef(0, nk.time()));
    }

    public void replaceScalar(KeyRef old, ScalarKey nk) {
        checkpoint();
        Timeline.remove(old.track(), old.time());
        Timeline.addScalar(ScalarTrack.values()[old.track() - 1], nk);
        selection.clear();
        selection.add(new KeyRef(old.track(), nk.time()));
    }

    public void gotoKey(Keyframe k) {
        ReplayManager.seek(minecraft, k.time());
        if (minecraft.player != null) {
            ReplayManager.setPose(minecraft.player, k.x(), k.y(), k.z(), k.yaw(), k.pitch());
            ReplayManager.roll = k.roll();
            ReplayManager.fovOverride = k.fov();
        }
    }

    public void cameraIntoKey(Keyframe old) {
        LocalPlayer p = minecraft.player;
        if (p == null) return;
        float fov = ReplayManager.fovOverride > 0 ? ReplayManager.fovOverride : minecraft.options.fov().get();
        replaceCamera(new KeyRef(0, old.time()), new Keyframe(old.time(), p.getX(), p.getY(), p.getZ(),
                p.getYRot(), p.getXRot(), ReplayManager.roll, fov, old.interp()));
    }

    private void goToRef(KeyRef r) {
        Object o = Timeline.get(r.track(), r.time());
        if (o instanceof Keyframe k) gotoKey(k); else ReplayManager.seek(minecraft, r.time());
    }

    private void jumpKey(boolean next) {
        long now = ReplayManager.timeMs(), target = -1;
        for (long t : Timeline.allTimes()) {
            if (next && t > now + 1) {
                target = t;
                break;
            }
            if (!next && t < now - 1) target = t;
        }
        if (target >= 0) ReplayManager.seek(minecraft, target);
    }

    /** Appelé depuis le panneau compact, identique à la touche Suppr. */
    public void deleteSelectionFromPanel() { deleteSelection(); }

    private void deleteSelection() {
        checkpoint();
        if (selection.isEmpty()) {
            Timeline.removeNearest(ReplayManager.timeMs());
        } else {
            for (KeyRef r : selection) Timeline.remove(r.track(), r.time());
            selection.clear();
        }
    }

    private void copySelection() {
        if (selection.isEmpty()) return;
        long base = Long.MAX_VALUE;
        for (KeyRef r : selection) base = Math.min(base, r.time());
        CLIPBOARD.clear();
        for (KeyRef r : selection) {
            Object o = Timeline.get(r.track(), r.time());
            if (o != null) CLIPBOARD.add(new Clip(r.track(), r.time() - base, o));
        }
    }

    private void pasteClipboard() {
        if (CLIPBOARD.isEmpty()) return;
        checkpoint();
        selection.clear();
        for (Clip c : CLIPBOARD) {
            long nt = ReplayManager.timeMs() + c.rel();
            Timeline.putAt(c.track(), c.key(), nt);
            Timeline.setVisible(c.track(), true);
            selection.add(new KeyRef(c.track(), nt));
        }
    }

    private void cutSelection() {
        if (selection.isEmpty()) return;
        copySelection();
        deleteSelection();
    }

    private void selectAll() {
        selection.clear();
        for (int r = 0; r < Timeline.trackCount(); r++) for (long t : Timeline.times(r)) selection.add(new KeyRef(r, t));
    }

    // ------------------------------------------------------------------ boucle

    @Override
    public void tick() {
        super.tick();
        // Le mouvement est mis à jour chaque image via frameMovement(), pas à 20 Hz.
        if (ReplayManager.playing && drag != Drag.SCRUB) {
            double x = timeToX(ReplayManager.timeMs());
            if (x > width - 30) viewStart += (x - (areaX() + areaW() * 0.3)) / pxPerMs;
        }
    }

    /** Mouvement libre calculé à la fréquence d'affichage pour éviter les sauts à 20 Hz. */
    public void frameMovement() {
        if (!flying || !cameraFocus || minecraft == null || !ReplayManager.isReady()) {
            previousFrameNanos = 0L;
            return;
        }
        pollCapturedLook();
        long now = System.nanoTime();
        double ticks = previousFrameNanos == 0 ? 0 : Math.min(2.0, (now - previousFrameNanos) / 50_000_000.0);
        previousFrameNanos = now;
        if (ticks > 0) fly(ticks);
    }

    private void fly(double ticks) {
        LocalPlayer p = minecraft.player;
        if (p == null) return;
        double yaw = Math.toRadians(p.getYRot());
        double fx = -Math.sin(yaw), fz = Math.cos(yaw), rx = -Math.cos(yaw), rz = -Math.sin(yaw);
        double dx = 0, dz = 0, dy = 0;
        if (down(minecraft.options.keyUp)) { dx += fx; dz += fz; }
        if (down(minecraft.options.keyDown)) { dx -= fx; dz -= fz; }
        if (down(minecraft.options.keyRight)) { dx += rx; dz += rz; }
        if (down(minecraft.options.keyLeft)) { dx -= rx; dz -= rz; }
        if (down(minecraft.options.keyJump)) dy += 1;
        if (down(minecraft.options.keyShift)) dy -= 1;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len > 0) {
            dx /= len;
            dz /= len;
        }
        double speed = ReplayManager.flySpeed * ticks * (down(minecraft.options.keySprint) ? ReplayManager.sprintMul : 1);
        double nx = p.getX() + dx * speed, ny = p.getY() + dy * speed, nz = p.getZ() + dz * speed;
        p.setPos(nx, ny, nz);
        // Pas d'interpolation vanilla entre deux positions calculées à chaque image :
        // sinon son partialTick réinitialisé à 20 Hz introduit un tremblement visible.
        p.xo = p.xOld = nx;
        p.yo = p.yOld = ny;
        p.zo = p.zOld = nz;
    }

    private boolean down(KeyMapping km) {
        InputConstants.Key k = km.getKey();
        return k.getType() == InputConstants.Type.KEYSYM
                && InputConstants.isKeyDown(minecraft.getWindow().getWindow(), k.getValue());
    }
}
