package dev.replayforge.client;

import dev.replayforge.client.ui.Ui;
import dev.replayforge.client.PlayerSkins;
import dev.replayforge.edit.Interp;
import dev.replayforge.edit.Fov;
import dev.replayforge.edit.Keyframe;
import dev.replayforge.edit.ScalarKey;
import dev.replayforge.edit.ScalarTrack;
import dev.replayforge.edit.Timeline;
import dev.replayforge.export.ExportFormat;
import dev.replayforge.export.ExportSettings;
import dev.replayforge.export.Exporter;
import dev.replayforge.export.FfmpegPipe;
import dev.replayforge.playback.ReplayManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.*;

/** Contenu des fenêtres flottantes de l'éditeur. Chaque méthode retourne la hauteur de contenu utilisée. */
public final class EditorWindows {
    private static long exStart = 0, exEnd = 0;     // en ticks
    private static Set<String> encoders;

    private EditorWindows() {}

    /** Initialisations à l'ouverture d'une fenêtre. */
    public static void onOpen(String id) {
        if (id.equals("export")) {
            long[] r = Exporter.range();
            exStart = r != null ? r[0] / 50 : 0;
            exEnd = r != null ? r[1] / 50 : ReplayManager.duration() / 50;
            encoders = FfmpegPipe.encoders(ReplayConfig.FFMPEG.get());
        }
    }

    public static int draw(Ui ui, EditorScreen ed, Win w, int x, int y) {
        return switch (w.id) {
            case "export" -> export(ui, w, x, y);
            case "prefs" -> prefs(ui, ed, w, x, y);
            case "players" -> players(ui, w, x, y);
            case "player" -> playerContext(ui, ed, w, x, y);
            case "move" -> movement(ui, w, x, y);
            case "filter" -> filter(ui, w, x, y);
            default -> keyEdit(ui, ed, w, x, y);
        };
    }

    // ------------------------------------------------------------------ Export to video

    private static int export(Ui ui, Win w, int x, int y) {
        ExportSettings s = ExportSettings.current();
        int cw = w.w - 16, lab = 84, fw = cw - lab, half = (fw - 4) / 2, cy = y;
        Minecraft mc = Minecraft.getInstance();

        ui.section("Capture Options", x, cy, cw);
        cy += 17;
        int nw = (int) ui.numField("exW", x, cy, half, s.width, 0);
        int nh = (int) ui.numField("exH", x + half + 4, cy, half, s.height, 0);
        if (nw != s.width) s.width = Math.max(16, Math.min(8192, nw & ~1));
        if (nh != s.height) s.height = Math.max(16, Math.min(8192, nh & ~1));
        ui.text("Resolution", x + fw + 6, cy + 3, Ui.TEXT);
        cy += 17;
        exStart = Math.max(0, (long) ui.numField("exS", x, cy, half, exStart, 1));
        exEnd = Math.max(0, (long) ui.numField("exE", x + half + 4, cy, half, exEnd, 1));
        ui.text("Start/end tick", x + fw + 6, cy + 3, Ui.TEXT);
        cy += 17;
        s.fps = (int) Math.max(1, Math.min(240, ui.numField("exF", x, cy, fw, s.fps, 1)));
        ui.text("Framerate", x + fw + 6, cy + 3, Ui.TEXT);
        cy += 17;
        List<String> captureModes = List.of("Preview (safe)", "Native main (HQ)");
        s.captureQuality = Math.max(0, Math.min(1, s.captureQuality));
        int cm = ui.combo("exCaptureQuality", x, cy, fw, captureModes.get(s.captureQuality), captureModes);
        if (cm >= 0) s.captureQuality = cm;
        ui.text("Render pipeline", x + fw + 6, cy + 3, Ui.TEXT);
        cy += 17;
        int ssaa = ui.combo("exA", x, cy, fw, "x" + s.ssaa, List.of("x1", "x2", "x4"));
        if (ssaa >= 0) s.ssaa = ExportSettings.SSAA[ssaa];
        ui.text("Supersampling", x + fw + 6, cy + 3, Ui.TEXT);
        cy += 17;
        // Keep the same native entity-motion path as Play by default.
        // The old recorded-track override is available only for comparison.
        List<String> motionModes = List.of("Preview (vanilla)", "Reconstructed (test)");
        s.entityMotionMode = Math.max(0, Math.min(1, s.entityMotionMode));
        int motion = ui.combo("exEntityMode", x, cy, fw,
                motionModes.get(s.entityMotionMode), motionModes);
        if (motion >= 0) s.entityMotionMode = motion;
        ui.text("Entity movement", x + fw + 6, cy + 3, Ui.TEXT);
        cy += 17;
        // The filter is only effective for reconstructed tracks. It was wrongly
        // presented as a general fix, but it cannot affect vanilla preview motion.
        List<String> smoothingModes = List.of("Off", "Light", "Strong", "Maximum");
        s.entitySmoothing = Math.max(0, Math.min(3, s.entitySmoothing));
        int smooth = ui.combo("exEntitySmooth", x, cy, fw,
                smoothingModes.get(s.entitySmoothing), smoothingModes);
        if (smooth >= 0) s.entitySmoothing = smooth;
        ui.text(s.entityMotionMode == 1 ? "Entity smoothing" : "Smoothing (test)",
                x + fw + 6, cy + 3, s.entityMotionMode == 1 ? Ui.TEXT : Ui.TEXT_DIM);
        cy += 20;

        ui.section("Video Options", x, cy, cw);
        cy += 17;
        List<String> containers = List.of("MP4", "WebM", "GIF", "PNG sequence");
        int c = ui.combo("exC", x, cy, fw, containers.get(s.format.container()), containers);
        if (c >= 0 && c != s.format.container()) s.format = firstFormat(c);
        ui.text("Container", x + fw + 6, cy + 3, Ui.TEXT);
        cy += 17;
        String codec = switch (s.format.container()) {
            case 0 -> "H264 (AVC)";
            case 1 -> "VP9";
            case 2 -> "GIF";
            default -> "PNG";
        };
        ui.combo("exK", x, cy, fw, codec, List.of(codec));
        ui.text("Codec", x + fw + 6, cy + 3, Ui.TEXT);
        cy += 17;
        List<String> encs = encodersFor(s.format.container());
        int e = ui.combo("exN", x, cy, fw, s.format.encoder, encs);
        if (e >= 0) s.format = ExportFormat.forEncoder(encs.get(e));
        ui.text("Encoder", x + fw + 6, cy + 3, Ui.TEXT);
        cy += 18;
        // Only software x264 is guaranteed to support High 4:4:4. Preserve
        // the existing NVENC/AMF/QSV encoder settings and their compatibility.
        if (s.format == ExportFormat.MP4_H264) {
            List<String> details = List.of("Original (compatible)", "Fine (HD)", "Master (4:4:4)");
            s.encodingDetail = Math.max(0, Math.min(2, s.encodingDetail));
            int detail = ui.combo("exEncodingDetail", x, cy, fw,
                    details.get(s.encodingDetail), details);
            if (detail >= 0) s.encodingDetail = detail;
            ui.text("Color/detail", x + fw + 6, cy + 3, Ui.TEXT);
            cy += 17;
            if (s.encodingDetail == 2) {
                ui.text("4:4:4 may not play in every editor", x + 2, cy + 1, Ui.TEXT_DIM);
                cy += 12;
            }
        }

        boolean video = s.format.container() <= 1;
        s.maxBitrate = ui.checkbox("Use Maximum Bitrate", x, cy, s.maxBitrate, video);
        cy += 16;
        if (video && s.maxBitrate) {
            s.crf = (int) Math.max(0, Math.min(51, ui.numField("exQ", x, cy, fw, s.crf, 1)));
            ui.text("Quality (CRF)", x + fw + 6, cy + 3, Ui.TEXT);
        } else {
            s.bitrate = ui.textField("exB", x, cy, fw, s.bitrate);
            ui.text("Bitrate", x + fw + 6, cy + 3, video ? Ui.TEXT : Ui.TEXT_DIM);
        }
        cy += 20;

        ui.section("Audio Options", x, cy, cw);
        cy += 17;
        ui.checkbox("Record Audio (soon)", x, cy, false, false);
        cy += 22;

        int bw = (cw - 6) / 2;
        boolean ok = exEnd > exStart;
        if (ui.button("Start Export", x, cy, bw, Ui.H + 4, true, ok)) {
            w.open = false;
            final long a = exStart * 50, b = exEnd * 50;
            mc.execute(() -> Exporter.startRange(mc, a, b));
        }
        if (ui.button("Reset range", x + bw + 6, cy, bw, Ui.H + 4, false, true)) onOpen("export");
        cy += 20;
        if (ok) {
            long frames = Math.max(1, (exEnd - exStart) * 50 * s.fps / 1000);
            ui.text(frames + " frames - " + s.renderWidth() + "x" + s.renderHeight() + " render", x, cy + 2, Ui.TEXT_DIM);
            cy += 12;
        }
        if (encoders != null && encoders.isEmpty()) {
            ui.text("ffmpeg not found: " + ReplayConfig.FFMPEG.get(), x, cy + 2, 0xFFFF6666);
            cy += 12;
        }
        return cy - y;
    }

    private static ExportFormat firstFormat(int container) {
        for (ExportFormat f : ExportFormat.values()) if (f.container() == container) return f;
        return ExportFormat.MP4_H264;
    }

    private static List<String> encodersFor(int container) {
        List<String> out = new ArrayList<>();
        for (ExportFormat f : ExportFormat.values()) {
            if (f.container() != container) continue;
            if (container == 0 && encoders != null && !encoders.isEmpty() && !encoders.contains(f.encoder)) continue;
            out.add(f.encoder);
        }
        if (out.isEmpty()) out.add(firstFormat(container).encoder);
        return out;
    }

    // ------------------------------------------------------------------ Preferences

    private static int prefs(Ui ui, EditorScreen ed, Win w, int x, int y) {
        int cw = w.w - 16, cy = y;
        ui.section("Editor", x, cy, cw);
        cy += 17;
        List<String> interps = new ArrayList<>();
        for (Interp i : Interp.values()) interps.add(Hud.label(i));
        ui.text("Camera interpolation (all keyframes)", x + 2, cy + 2, Ui.TEXT);
        cy += 15;
        int sel = ui.combo("pI", x, cy, cw, Hud.label(Timeline.current), interps);
        if (sel >= 0) { ed.checkpoint(); Timeline.setCameraInterpolation(Interp.values()[sel]); }
        cy += 20;
        Visuals.showPath = ui.checkbox("Show camera path", x, cy, Visuals.showPath, true);
        cy += 20;

        ui.section("Recording", x, cy, cw);
        cy += 17;
        boolean ar = ui.checkbox("Record automatically on join", x, cy, ReplayConfig.AUTO_RECORD.get(), true);
        if (ar != ReplayConfig.AUTO_RECORD.get()) ReplayConfig.AUTO_RECORD.set(ar);
        cy += 16;
        boolean as = ui.checkbox("Save automatically on leave", x, cy, ReplayConfig.AUTO_SAVE.get(), true);
        if (as != ReplayConfig.AUTO_SAVE.get()) ReplayConfig.AUTO_SAVE.set(as);
        cy += 20;

        ui.section("Export", x, cy, cw);
        cy += 17;
        String cur = ReplayConfig.FFMPEG.get();
        String nv = ui.textField("pF", x, cy, cw - 52, cur);
        if (!nv.equals(cur)) ReplayConfig.FFMPEG.set(nv);
        ui.text("ffmpeg", x + cw - 46, cy + 3, Ui.TEXT);
        cy += 18;
        return cy - y;
    }

    // ------------------------------------------------------------------ Movement

    private static int movement(Ui ui, Win w, int x, int y) {
        int cw = w.w - 16, fw = cw - 90, cy = y;
        ui.section("Camera movement", x, cy, cw);
        cy += 17;
        ReplayManager.flySpeed = Math.max(0.01, Math.min(20, ui.numField("mF", x, cy, fw, ReplayManager.flySpeed, 0.05)));
        ui.text("Fly speed", x + fw + 6, cy + 3, Ui.TEXT);
        cy += 17;
        ReplayManager.sprintMul = Math.max(1, Math.min(20, ui.numField("mS", x, cy, fw, ReplayManager.sprintMul, 0.5)));
        ui.text("Sprint x", x + fw + 6, cy + 3, Ui.TEXT);
        cy += 17;
        ReplayManager.lookSens = Math.max(0.02, Math.min(2, ui.numField("mL", x, cy, fw, ReplayManager.lookSens, 0.02)));
        ui.text("Look sens.", x + fw + 6, cy + 3, Ui.TEXT);
        cy += 20;
        return cy - y;
    }

    // ------------------------------------------------------------------ Player List

    private static int players(Ui ui, Win w, int x, int y) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        int cw = w.w - 16, listH = 190;
        if (level == null) return 20;
        List<AbstractClientPlayer> list = level.players().stream().filter(p -> p != mc.player).toList();
        ui.setClip(x, y, cw, listH);
        int cy = y - (int) w.scroll;
        for (AbstractClientPlayer p : list) {
            boolean vis = !RenderFilter.hiddenPlayers.contains(p.getUUID());
            boolean nv = ui.checkbox("", x, cy, vis, true);
            if (nv != vis) {
                if (nv) RenderFilter.hiddenPlayers.remove(p.getUUID()); else RenderFilter.hiddenPlayers.add(p.getUUID());
            }
            ui.text(p.getName().getString(), x + 18, cy + 3, Ui.TEXT);
            boolean following = p.getUUID().equals(ReplayManager.followed());
            if (ui.button("TP", x + cw - 82, cy, 24, Ui.H, false, true)) {
                var look = p.getLookAngle();
                ReplayManager.stopFollow();
                if (mc.player != null) {
                    ReplayManager.setPose(mc.player, p.getX() + look.x * 3, p.getY() + 1.8, p.getZ() + look.z * 3, p.getYRot() + 180f, 10f);
                }
            }
            if (ui.button(following ? "Stop" : "Follow", x + cw - 54, cy, 50, Ui.H, following, true)) {
                if (following) ReplayManager.stopFollow(); else ReplayManager.follow(mc, p);
            }
            cy += 16;
        }
        int total = list.size() * 16;
        if (list.isEmpty()) ui.text("No other player in the replay", x, y + 3, Ui.TEXT_DIM);
        ui.clearClip();
        scrollList(ui, w, x, y, cw, listH, total);
        return listH;
    }

    /** Context menu du joueur ciblé par clic droit dans la vue 3D. */
    private static int playerContext(Ui ui, EditorScreen ed, Win w, int x, int y) {
        Minecraft mc = Minecraft.getInstance();
        UUID id = ed.selectedPlayer();
        AbstractClientPlayer p = id == null || mc.level == null ? null : mc.level.getPlayerByUUID(id) instanceof AbstractClientPlayer a ? a : null;
        int cw = w.w - 16, cy = y;
        if (id == null) return 16;
        ui.section(p != null ? p.getName().getString() : "Player (not loaded)", x, cy, cw);
        cy += 19;
        ui.text(id.toString(), x, cy + 3, Ui.TEXT_DIM);
        cy += 16;
        if (ui.button("Copy UUID", x, cy, cw, Ui.H + 1, false, true)) mc.keyboardHandler.setClipboard(id.toString());
        cy += 20;
        if (ui.button("Spectate first-person", x, cy, cw, Ui.H + 1, true, p != null)) {
            ReplayManager.spectate(mc, p);
            w.open = false;
        }
        cy += 20;
        if (ui.button("Choose skin PNG...", x, cy, cw, Ui.H + 1, false, true)) PlayerSkins.chooseFile(id);
        cy += 20;
        boolean invis = RenderFilter.exportHiddenPlayers.contains(id);
        if (ui.button(invis ? "Visible during export" : "Invisible during export", x, cy, cw, Ui.H + 1, false, true)) {
            if (invis) RenderFilter.exportHiddenPlayers.remove(id);
            else RenderFilter.exportHiddenPlayers.add(id);
        }
        cy += 20;
        ui.text("Invisible players stay visible while editing", x, cy + 2, Ui.TEXT_DIM);
        return cy + 14 - y;
    }

    // ------------------------------------------------------------------ Render Filter

    private static int filter(Ui ui, Win w, int x, int y) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        int cw = w.w - 16, listH = 190;
        if (level == null) return 20;
        Map<ResourceLocation, Integer> counts = new TreeMap<>();
        Map<ResourceLocation, EntityType<?>> types = new HashMap<>();
        for (Entity e : level.entitiesForRendering()) {
            if (e == mc.player) continue;
            ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
            if (id == null) continue;
            counts.merge(id, 1, Integer::sum);
            types.put(id, e.getType());
        }
        ui.setClip(x, y, cw, listH);
        int cy = y - (int) w.scroll;
        for (Map.Entry<ResourceLocation, Integer> en : counts.entrySet()) {
            ResourceLocation id = en.getKey();
            boolean vis = !RenderFilter.hiddenTypes.contains(id);
            String label = types.get(id).getDescription().getString() + " (" + en.getValue() + ")";
            boolean nv = ui.checkbox(label, x, cy, vis, true);
            if (nv != vis) {
                if (nv) RenderFilter.hiddenTypes.remove(id); else RenderFilter.hiddenTypes.add(id);
            }
            cy += 16;
        }
        if (counts.isEmpty()) ui.text("No entity to show", x, y + 3, Ui.TEXT_DIM);
        ui.clearClip();
        scrollList(ui, w, x, y, cw, listH, counts.size() * 16);
        return listH;
    }

    private static void scrollList(Ui ui, Win w, int x, int y, int cw, int listH, int total) {
        double max = Math.max(0, total - listH);
        if (ui.hover(x, y, cw, listH) && ui.scroll != 0) {
            w.scroll = Math.max(0, Math.min(max, w.scroll - ui.scroll * 16));
            ui.scroll = 0;
        }
        w.scroll = Math.max(0, Math.min(max, w.scroll));
    }

    /** Batch edit operates on the SELECTION, not just the last-clicked key. */
    private static int batchEdit(Ui ui, EditorScreen ed, Win w, int x, int y) {
        int cy = y, cw = w.w - 16;
        ui.section(ed.selectedCount() + " selected keyframes", x, cy, cw);
        cy += 18;
        ui.text("Change curve for all:", x, cy + 2, Ui.TEXT_DIM);
        cy += 15;
        List<String> interps = new ArrayList<>();
        for (Interp i : Interp.values()) interps.add(Hud.label(i));
        int curve = ui.combo("bulkCurve", x, cy, cw, "Choose curve...", interps);
        if (curve >= 0) ed.bulkCurve(Interp.values()[curve]);
        cy += 22;
        ui.text("Offsets (+/-), relative to each key:", x, cy + 2, Ui.TEXT_DIM);
        cy += 17;
        String[] labels = {"Time (ticks)", "X", "Y", "Z", "Yaw", "Pitch", "Roll", "FOV", "Scalar value"};
        for (int i = 0; i < labels.length; i++) {
            int idx = i;
            double offset = ui.numField("bulk" + i, x, cy, cw - 84, 0, 0);
            ui.text(labels[i], x + cw - 78, cy + 3, Ui.TEXT_DIM);
            if (offset != 0) ed.bulkOffset(idx, offset);
            cy += 17;
        }
        cy += 4;
        if (ui.button("Delete selection", x, cy, cw, Ui.H + 2, false, true)) {
            ed.deleteSelectionFromPanel();
            w.open = false;
        }
        return cy + 21 - y;
    }

    // ------------------------------------------------------------------ édition d'un keyframe

    /** Éditeur compact : les groupes XYZ et angles sont sur une seule rangée. */
    private static int keyEdit(Ui ui, EditorScreen ed, Win w, int x, int y) {
        EditorScreen.KeyRef sel = ed.singleSelection();
        Object obj = sel == null ? null : Timeline.get(sel.track(), sel.time());
        int cw = w.w - 16, cy = y;
        if (ed.selectedCount() > 1) return batchEdit(ui, ed, w, x, y);
        if (obj == null) {
            ui.text("Select a keyframe", x, cy + 3, Ui.TEXT_DIM);
            return 18;
        }
        if (obj instanceof Keyframe k) {
            ui.section("Camera keyframe", x, cy, cw);
            cy += 16;
            double tick = ui.numField("k0", x, cy, cw - 46, k.time() / 50.0, 1);
            ui.text("Tick", x + cw - 41, cy + 3, Ui.TEXT);
            cy += 18;
            int col = (cw - 6) / 3;
            ui.text("X", x + 3, cy, Ui.TEXT_DIM);
            ui.text("Y", x + col + 6, cy, Ui.TEXT_DIM);
            ui.text("Z", x + 2 * (col + 3) + 3, cy, Ui.TEXT_DIM);
            cy += 10;
            double xx = ui.numField("k1", x, cy, col, k.x(), 0.25);
            double yy = ui.numField("k2", x + col + 3, cy, col, k.y(), 0.25);
            double zz = ui.numField("k3", x + 2 * (col + 3), cy, col, k.z(), 0.25);
            cy += 17;
            ui.text("Yaw", x + 3, cy, Ui.TEXT_DIM);
            ui.text("Pitch", x + col + 6, cy, Ui.TEXT_DIM);
            ui.text("Roll", x + 2 * (col + 3) + 3, cy, Ui.TEXT_DIM);
            cy += 10;
            double yaw = ui.numField("k4", x, cy, col, k.yaw(), 1);
            double pitch = ui.numField("k5", x + col + 3, cy, col, k.pitch(), 1);
            double roll = ui.numField("k6", x + 2 * (col + 3), cy, col, k.roll(), 1);
            cy += 17;
            double fov = Fov.clamp(ui.numField("k7", x, cy, cw - 46, k.fov(), 1), k.fov());
            ui.text("FOV", x + cw - 41, cy + 3, Ui.TEXT);
            cy += 17;
            List<String> il = new ArrayList<>();
            for (Interp i : Interp.values()) il.add(Hud.label(i));
            int ip = ui.combo("kI", x, cy, cw - 53, Hud.label(k.interp()), il);
            ui.text("Curve", x + cw - 47, cy + 3, Ui.TEXT);
            cy += 19;
            Interp interp = ip >= 0 ? Interp.values()[ip] : k.interp();
            boolean changed = tick != k.time() / 50.0 || xx != k.x() || yy != k.y() || zz != k.z()
                    || yaw != k.yaw() || pitch != k.pitch() || roll != k.roll() || fov != k.fov() || ip >= 0;
            if (changed) {
                ed.replaceCamera(sel, new Keyframe(Math.max(0, Math.round(tick * 50)), xx, yy, zz,
                        (float) yaw, (float) pitch, (float) roll, (float) fov, interp));
            }
            int half = (cw - 4) / 2;
            if (ui.button("Go to", x, cy, half, Ui.H, false, true)) ed.gotoKey(k);
            if (ui.button("From camera", x + half + 4, cy, half, Ui.H, false, true)) ed.cameraIntoKey(k);
            cy += 17;
        } else if (obj instanceof dev.replayforge.edit.BlockOverrides.Frame frame) {
            ui.section("Block override", x, cy, cw);
            cy += 18;
            ui.text(frame.changes().size() + " edited block(s)", x, cy, Ui.TEXT);
            cy += 16;
            ui.text("Drag the keyframe to retime edits", x, cy, Ui.TEXT_DIM);
            cy += 19;
        } else if (obj instanceof ScalarKey v) {
            ScalarTrack tr = ScalarTrack.values()[sel.track() - 1];
            ui.section(tr.label + " keyframe", x, cy, cw);
            cy += 17;
            double tick = ui.numField("s0", x, cy, cw - 47, v.time() / 50.0, 1);
            ui.text("Tick", x + cw - 41, cy + 3, Ui.TEXT);
            cy += 17;
            double value = ui.numField("s1", x, cy, cw - 47, v.value(), tr == ScalarTrack.TIME ? 100 : tr == ScalarTrack.RAIN ? 0.1 : 1);
            ui.text("Value", x + cw - 41, cy + 3, Ui.TEXT);
            cy += 17;
            List<String> il = new ArrayList<>();
            for (Interp i : Interp.values()) il.add(Hud.label(i));
            int ip = ui.combo("sI", x, cy, cw - 53, Hud.label(v.interp()), il);
            ui.text("Curve", x + cw - 47, cy + 3, Ui.TEXT);
            cy += 19;
            if (tick != v.time() / 50.0 || value != v.value() || ip >= 0) {
                ed.replaceScalar(sel, new ScalarKey(Math.max(0, Math.round(tick * 50)), value,
                        ip >= 0 ? Interp.values()[ip] : v.interp()));
            }
        }
        if (ui.button("Delete keyframe", x, cy, cw, Ui.H + 2, false, true)) {
            ed.deleteSelectionFromPanel();
            w.open = false;
        }
        cy += 19;
        return cy - y;
    }
}
