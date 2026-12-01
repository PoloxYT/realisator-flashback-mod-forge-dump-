package dev.replayforge.export;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import dev.replayforge.ReplayForge;
import dev.replayforge.client.EditorScreen;
import dev.replayforge.client.ReplayConfig;
import dev.replayforge.client.ViewportRenderer;
import dev.replayforge.mixin.MinecraftAccess;
import dev.replayforge.edit.CameraPath;
import dev.replayforge.edit.Keyframe;
import dev.replayforge.edit.Timeline;
import dev.replayforge.playback.ReplayManager;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.IOException;
import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;

/**
 * Export stable : conserve l'éditeur actif et son framebuffer à sa taille
 * habituelle. Le framebuffer de capture ne sert qu'à rééchantillonner l'image
 * par glBlitFramebuffer avant lecture, sans toucher au rendu 3D.
 *
 * IMPORTANT : GameRenderer.renderLevel dans un framebuffer privé est déjà
 * utilisé par ViewportRenderer pour afficher les chunks et entités dans
 * l'éditeur. Les exporteurs 0.5.1 et 0.5.2 utilisaient chacun une seconde voie
 * de rendu (en contournant runTick ou en remplaçant le FBO principal). Ces voies
 * pouvaient produire du ciel sans géométrie. Nous supprimons cette divergence.
 *
 * Pour chaque frame Forge RenderTick START :
 *   1. ReplayManager avance au temps exact et applique la caméra.
 *   2. ViewportRenderer.render dessine dans SA texture, aux dimensions export.
 *   3. On capture le FBO de cette même texture et l'envoie à FFmpeg.
 * GameRenderer.render qui suit cette séquence ne recalcule pas le monde.
 */
public final class Exporter {
    private static boolean running;
    private static boolean nativeMainCapture;
    private static boolean preparing;
    private static boolean framePrepared;
    private static FfmpegPipe pipe;
    private static TextureTarget captureTarget;
    private static AsyncGpuReadback readback;
    private static Path output;
    private static int rw, rh, fps;
    private static long startMs, frame, totalFrames;
    private static int warmupFrames, missingViewportFrames;
    // Interpolation of replay entities at the *exported* frame time, not the host FPS.
    private static float exportPartialTick;
    /** Last replay tick deliberately advanced by the video timeline. */
    private static long simulationTick;
    /** True only while we ourselves run the client-world simulation. */
    private static boolean manualWorldTick;
    private static long exportStartNanos;
    private static long writtenFrames;
    private static double lastFrameTimeMs;
    private static VideoClock videoClock;
    /** Immutable per-output-frame instructions, calculated before any world tick. */
    private static OfflineFramePlan framePlan;
    private static long simulationTicksExecuted;
    /** Minecraft.tick() calls discarded from the host (wall) clock. */
    private static long realtimeClientTicksDiscarded;
    private static long previousFrameSignature;
    private static long identicalFrameSignatures;
    private static boolean loggedChunkDiagnostic, savedHideGui;
    private static BufferedWriter timingCsv;
    private static double sampleX, sampleY, sampleZ;
    private static float sampleYaw, samplePitch;
    private static long sampledTimeUs;
    private static long repeatedCameraPosFrames;
    private static double previousCameraX, previousCameraY, previousCameraZ;
    private static boolean havePreviousCamera;

    private Exporter() {}

    public static boolean isRunning() { return running; }
    public static boolean useNativeMainCapture() { return running && nativeMainCapture; }
    /** Restore the proven preview path if the new main-target rendering raises an error. */
    public static void disableNativeMainCapture() {
        nativeMainCapture = false;
        ReplayForge.LOGGER.warn("Native-main HQ disabled; continuing export with stable preview target");
    }
    public static boolean isFramePrepared() { return running && framePrepared && !preparing; }
    public static boolean isPreparing() { return preparing; }
    public static int progressPercent() { return totalFrames <= 0 ? 0 : (int) (100 * frame / totalFrames); }
    public static void cancel(Minecraft mc) { if (running) finish(mc, false); }
    public static int renderWidth() { return rw; }
    public static int renderHeight() { return rh; }
    public static float renderPartialTick() { return exportPartialTick; }
    /** Video-time elapsed per encoded frame, in vanilla 20-TPS tick units. */
    public static float videoFrameDeltaTicks() { return 20.0f / Math.max(1, fps); }
    /** Vanilla renderer and mods must see video time, even while an export tick is executing.
     * During a whole client tick, the fractional render clock is zero and the
     * client delta is exactly one tick. No wall-time partial is ever exposed. */
    public static float clockPartialTick() {
        return running && manualWorldTick ? 0f : exportPartialTick;
    }
    public static float clockDeltaTicks() {
        return manualWorldTick ? 1f : (framePrepared ? videoFrameDeltaTicks() : 0f);
    }
    public static double renderFrameTimeMs() { return videoClock == null ? 0 : videoClock.timeMs(frame); }

    /** Block all host-clock Minecraft client ticks during export, not just the
     * ClientLevel subticks. Full vanilla client ticks are invoked exactly once
     * per video 50ms from advanceSimulationTo, with manualWorldTick=true. */
    public static boolean suppressRealtimeWorldTicks() { return running && !manualWorldTick; }
    public static void onRealtimeClientTickDiscarded() {
        if (running) realtimeClientTicksDiscarded++;
    }

    public static long[] range() {
        List<Keyframe> k = Timeline.keyframes();
        if (k.size() < 2) return null;
        long s = Timeline.inPoint >= 0 ? Timeline.inPoint : k.get(0).time();
        long e = Timeline.outPoint >= 0 ? Timeline.outPoint : k.get(k.size() - 1).time();
        // Keep invalid/negative timestamps out of VideoClock and frame-count math.
        return s >= 0L && e > s ? new long[]{s, e} : null;
    }

    public static void startFromTimeline(Minecraft mc) {
        if (running || !ReplayManager.isReady()) return;
        long[] r = range();
        if (r == null) {
            msg(mc, Component.translatable("gui.realisator.need_keyframes"));
            return;
        }
        try {
            start(mc, r[0], r[1], ExportSettings.current());
        } catch (Exception ex) {
            ReplayForge.LOGGER.error("Export start failed", ex);
            msg(mc, Component.translatable("gui.realisator.export_failed", String.valueOf(ex.getMessage())));
        }
    }

    public static void startRange(Minecraft mc, long s, long e) {
        if (running || !ReplayManager.isReady()) return;
        if (e <= s) {
            msg(mc, Component.translatable("gui.realisator.need_keyframes"));
            return;
        }
        try {
            start(mc, s, e, ExportSettings.current());
        } catch (Exception ex) {
            ReplayForge.LOGGER.error("Export start failed", ex);
            msg(mc, Component.translatable("gui.realisator.export_failed", String.valueOf(ex.getMessage())));
        }
    }

    private static void start(Minecraft mc, long s, long e, ExportSettings set) throws IOException {
        Path dir = mc.gameDirectory.toPath().resolve("replay_videos");
        Files.createDirectories(dir);
        String stamp = "realisator_" + new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new Date());
        Path destination;
        if (set.format.isSequence()) {
            output = dir.resolve(stamp);
            Files.createDirectories(output);
            destination = output.resolve("frame_%05d.png");
        } else {
            output = dir.resolve(stamp + "." + set.format.extension);
            destination = output;
        }
        nativeMainCapture = set.captureQuality == 1;
        rw = set.renderWidth();
        rh = set.renderHeight();
        fps = set.fps;
        pipe = FfmpegPipe.open(ReplayConfig.FFMPEG.get(), set, rw, rh, destination);
        // Pixel transfers are queued into GPU buffers, not stalled on glReadPixels(ByteBuffer).
        frame = 0;
        writtenFrames = 0;
        exportStartNanos = System.nanoTime();
        lastFrameTimeMs = s;
        // Flashback-style pre-roll: initialize the replay a few ticks before
        // the first encoded frame. Otherwise vanilla entity interpolation and
        // living animations begin with uninitialized previous-tick poses.
        long firstTick = Math.floorDiv(s, 50L);
        simulationTick = Math.max(0L, firstTick - 3L);
        manualWorldTick = false;
        exportPartialTick = (float) ((s % 50L) / 50.0);
        startMs = s;
        videoClock = new VideoClock(s, fps);
        framePlan = null;
        totalFrames = VideoClock.frameCount(s, e, fps);
        simulationTicksExecuted = 0;
        realtimeClientTicksDiscarded = 0;
        previousFrameSignature = 0;
        identicalFrameSignatures = 0;
        warmupFrames = 0;
        missingViewportFrames = 0;
        framePrepared = false;
        preparing = false;
        loggedChunkDiagnostic = false;
        repeatedCameraPosFrames = 0;
        havePreviousCamera = false;
        savedHideGui = mc.options.hideGui;
        // A per-frame timing/pose/signature trace makes remaining stutter diagnosable.
        // If another instance holds the file, export still works without diagnostics.
        try {
            timingCsv = Files.newBufferedWriter(dir.resolve("realisator_last_export_timing.csv"),
                    StandardCharsets.UTF_8);
            timingCsv.write("frame,video_time_us,packet_time_ms,world_tick,partial_tick,camera_x,camera_y,camera_z,yaw,pitch,gpu_signature,repeated_camera_position\n");
        } catch (IOException traceError) {
            timingCsv = null;
            ReplayForge.LOGGER.warn("Export timing CSV unavailable", traceError);
        }

        ReplayManager.playing = false;
        ReplayManager.previewing = false;
        ReplayManager.stopFollow();
        // Start from the preceding 50 ms simulation boundary, as when Play
        // advances in normal 20 TPS client ticks. The cinematic camera still
        // starts at the exact user-selected fractional timestamp.
        ReplayManager.seekSync(mc, simulationTick * 50L);

        // Conserver le screen et le framebuffer viewport ! Les versions 0.5.2
        // et 0.5.3 les remplaçaient / redimensionnaient, ce qui effaçait le monde.
        EditorScreen editor = EditorScreen.restorable();
        if (editor != null) {
            if (mc.screen != editor) mc.setScreen(editor);
            editor.onExportStarted();
        }
        if (ViewportRenderer.hasFailed()) ViewportRenderer.recover();
        try {
            captureTarget = new TextureTarget(rw, rh, false, Minecraft.ON_OSX);
            readback = new AsyncGpuReadback(rw, rh);
        } catch (Throwable ex) {
            pipe.abort();
            pipe = null;
            throw new IOException("Could not allocate capture framebuffer " + rw + "x" + rh, ex);
        }
        running = true;
        ReplayForge.LOGGER.info("Realisator export: {} source -> {}x{} at {} fps, entity motion={}, smoothing={}",
                nativeMainCapture ? "original Minecraft main target (HQ)" : "stable preview",
                rw, rh, fps,
                ExportSettings.current().useRecordedEntityMotion() ? "reconstructed" : "vanilla-preview",
                ExportSettings.current().entitySmoothing);
        msg(mc, Component.translatable("gui.realisator.export_started"));
    }

    /** Premier appel au début d'une nouvelle frame. Ne pas avancer deux fois en cas d'appel imbriqué. */
    public static void beforeFrame(Minecraft mc) {
        if (!running || preparing || framePrepared) return;
        preparing = true;
        try {
            if (org.lwjgl.glfw.GLFW.glfwGetKey(mc.getWindow().getWindow(),
                    org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) == org.lwjgl.glfw.GLFW.GLFW_PRESS) {
                finish(mc, false);
                return;
            }
            if (frame >= totalFrames || mc.player == null || mc.level == null) {
                finish(mc, frame >= totalFrames);
                return;
            }

            // A video at 60 FPS needs three distinct sub-tick poses between
            // Minecraft's 20 TPS entity updates. Using partialTick=0 for every
            // image makes entities jump 20 times/second despite a 60 FPS file.
            // Compute in double precision to avoid drift at e.g. 30/60/120 FPS.
            // An offline export is not a realtime recording. Never derive its
            // state from Minecraft's host/client-tick rate or wall time.
            // Rational frame timing avoids accumulated rounding drift.
            OfflineFramePlan plan = OfflineFramePlan.at(videoClock, frame);
            if (framePlan != null && plan.index() != framePlan.index()
                    && plan.index() != framePlan.index() + 1)
                throw new IOException("Export skipped or repeated a frame: " + plan.index());
            framePlan = plan;
            double timeMs = plan.timeMs();
            if (timeMs + 1e-7 < lastFrameTimeMs)
                throw new IOException("Export timeline moved backwards at frame " + frame);
            lastFrameTimeMs = timeMs;

            // ClientLevel normally ticks at 20 Hz in Minecraft.tick(), which
            // keeps running while a slow GPU renders/encodes frames. At e.g.
            // 5 rendered frames per real second this makes entity animation
            // race ahead of the 60fps movie. We suppress those realtime ticks
            // and execute them ONLY at the 50ms boundaries in the video.
            // Keep the same replay packet cadence as interactive Play.
            // Previously we applied network packets at 16.7 ms intervals at
            // 60 FPS, even though entity ticks only advance every 50 ms.
            // This repeatedly reset vanilla lerp targets *between* ticks and
            // generated the characteristic motion jitter seen only in exports.
            // Re-use the same discrete playback state for every sub-tick frame.
            // Only complete client ticks change replay state; between them only
            // the continuous camera and render partial tick change.
            advanceSimulationTo(mc, plan.simulationTick());
            exportPartialTick = plan.partialTick();
            if (!ReplayManager.isReady() || mc.player == null || mc.level == null) {
                throw new IOException("Replay world not ready at " + simulationTick * 50L + " ms");
            }
            CameraPath.Pose pose = Timeline.enabled(0) ? CameraPath.sample(Timeline.keyframes(), timeMs) : null;
            if (pose != null) ReplayManager.applyPose(mc, pose);
            ReplayManager.applyEnv(mc, timeMs);
            sampledTimeUs = Math.round(timeMs * 1000.0);
            if (mc.player != null) {
                sampleX = mc.player.getX(); sampleY = mc.player.getY(); sampleZ = mc.player.getZ();
                sampleYaw = mc.player.getYRot(); samplePitch = mc.player.getXRot();
            }
            EditorScreen editor = EditorScreen.restorable();
            if (editor != null && mc.screen != editor) {
                mc.setScreen(editor);
                editor.onExportStarted();
            }
            framePrepared = true;
        } catch (Throwable ex) {
            ReplayForge.LOGGER.error("Export frame preparation failed", ex);
            finish(mc, false);
            msg(mc, Component.translatable("gui.realisator.export_failed", String.valueOf(ex.getMessage())));
        } finally {
            preparing = false;
        }
    }

    /** Flashback-inspired offline replay step. Server/replay packets are first
     * advanced to this 50 ms boundary; only then is one complete client tick
     * executed. The actual wall clock never drives either operation.
     *
     * Unlike Flashback's ReplayServer, Realisator has a client-side .mcpr packet
     * stream. This mirrors the ordering, NOT Flashback's replay server code. */
    private static void advanceSimulationTo(Minecraft mc, long desiredTick) {
        while (simulationTick < desiredTick && running && mc.level != null) {
            long boundaryMs = (simulationTick + 1L) * 50L;
            // This order matters. With client tick -> replay packets, the
            // renderer interpolates a target applied after tick bookkeeping.
            // The next image then mixes two different simulation boundaries.
            ReplayManager.advanceTo(mc, boundaryMs);
            if (!ReplayManager.isReady() || mc.level == null) break;
            manualWorldTick = true;
            try {
                ((MinecraftAccess) mc).rf$tick();
            } finally {
                manualWorldTick = false;
            }
            if (!ReplayManager.isReady() || mc.level == null) break;
            simulationTick++;
            simulationTicksExecuted++;
        }
    }

    /** Appelé au même RenderTick START immédiatement après ViewportRenderer.render. */
    public static void afterViewportFrame(Minecraft mc) {
        if (!isFramePrepared()) return;
        framePrepared = false;
        try {
            RenderTarget rendered = ViewportRenderer.frameTarget();
            if (rendered == null) {
                if (++missingViewportFrames <= 2) {
                    ReplayForge.LOGGER.error("Export: no viewport framebuffer: render failed={}, replay ready={}, level={}.",
                            ViewportRenderer.hasFailed(), ReplayManager.isReady(), mc.level != null);
                }
                if (missingViewportFrames >= 3) throw new IOException(
                        "Camera preview framebuffer unavailable; see latest.log (Viewport rendering failed)");
                return;
            }
            missingViewportFrames = 0;

            // Les mêmes chunks que dans l'aperçu doivent être visibles. Permet
            // quelques frames de préparation GPU sans répéter ou sauter de temps.
            if (!mc.levelRenderer.hasRenderedAllChunks() && warmupFrames++ < 12) return;
            if (warmupFrames >= 12 && !mc.levelRenderer.hasRenderedAllChunks() && frame == 0)
                ReplayForge.LOGGER.warn("Export: mesh compilation still pending after 12 redraws");
            warmupFrames = 0;

            if (!loggedChunkDiagnostic) {
                loggedChunkDiagnostic = true;
                BlockPos camera = mc.getCameraEntity() != null ? mc.getCameraEntity().blockPosition() : mc.player.blockPosition();
                boolean loaded = mc.level.getChunkSource().hasChunk(camera.getX() >> 4, camera.getZ() >> 4);
                ReplayForge.LOGGER.info("Export first rendered frame: viewport={}x{}, cameraChunk=({}, {}), loaded={}, meshReady={}",
                        ViewportRenderer.textureWidth(), ViewportRenderer.textureHeight(),
                        camera.getX() >> 4, camera.getZ() >> 4, loaded, mc.levelRenderer.hasRenderedAllChunks());
                if (!loaded) ReplayForge.LOGGER.warn("Export camera points to a chunk missing in the recorded replay");
            }

            capture(rendered);
            frame++;
            org.lwjgl.glfw.GLFW.glfwSetWindowTitle(mc.getWindow().getWindow(),
                    "Realisator - export " + (100 * frame / totalFrames) + " %");
            if (frame >= totalFrames) finish(mc, true);
        } catch (Throwable ex) {
            ReplayForge.LOGGER.error("Export viewport capture failed", ex);
            finish(mc, false);
            msg(mc, Component.translatable("gui.realisator.export_failed", String.valueOf(ex.getMessage())));
        }
    }

    /** Video-frame metadata is attached when we issue the GPU readback request,
     * not when it finishes two/three frames later. */
    private record CapturedFrame(long index, long videoUs, long tick, float partial,
                                 double x, double y, double z, float yaw, float pitch) {}

    /** Copy the existing, working preview framebuffer. Only GPU -> CPU readback
     * is pipelined; world rendering and the capture resolution are unchanged. */
    private static void capture(RenderTarget viewport) throws IOException {
        if (captureTarget == null || readback == null) throw new IOException("No export framebuffer");
        int oldRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int oldDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int oldReadBuffer = GL11.glGetInteger(GL11.GL_READ_BUFFER);
        try {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, viewport.frameBufferId);
            GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, captureTarget.frameBufferId);
            GL30.glBlitFramebuffer(0, 0, viewport.width, viewport.height,
                    0, 0, rw, rh, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, captureTarget.frameBufferId);
            GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
            readback.submit(rw, rh,
                    new CapturedFrame(frame, sampledTimeUs, simulationTick, exportPartialTick,
                            sampleX, sampleY, sampleZ, sampleYaw, samplePitch),
                    Exporter::writeCapturedFrame);
        } finally {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, oldRead);
            GL11.glReadBuffer(oldReadBuffer);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, oldDraw);
        }
    }

    private static void writeCapturedFrame(ByteBuffer pixels, Object metadata) throws IOException {
        CapturedFrame f = (CapturedFrame) metadata;
        long signature = sampleGpuFrameSignature(pixels);
        if (f.index() > 0 && signature == previousFrameSignature) identicalFrameSignatures++;
        previousFrameSignature = signature;
        if (f.index() == 0) saveDiagnosticThumbnail(pixels);
        boolean repeatedCamera = havePreviousCamera
                && f.x() == previousCameraX && f.y() == previousCameraY && f.z() == previousCameraZ;
        if (repeatedCamera) repeatedCameraPosFrames++;
        previousCameraX = f.x(); previousCameraY = f.y(); previousCameraZ = f.z();
        havePreviousCamera = true;
        if (timingCsv != null) {
            try {
                timingCsv.write(String.format(Locale.ROOT,
                    "%d,%d,%d,%d,%.9f,%.9f,%.9f,%.9f,%.6f,%.6f,%016x,%b%n",
                    f.index(), f.videoUs(), f.tick() * 50L, f.tick(),
                    f.partial(), f.x(), f.y(), f.z(), f.yaw(), f.pitch(), signature, repeatedCamera));
            } catch (IOException traceError) {
                ReplayForge.LOGGER.warn("Export timing CSV disabled after write failure", traceError);
                try { timingCsv.close(); } catch (IOException ignored) {}
                timingCsv = null;
            }
        }
        pixels.rewind();
        pipe.write(pixels);
        writtenFrames++;
    }

    /** Tiny per-frame GPU diagnostic: detects exact duplicates across a grid
     * without copying the entire RGBA buffer. Static scenes naturally repeat. */
    private static long sampleGpuFrameSignature(ByteBuffer rgba) {
        long h = 0xcbf29ce484222325L;
        for (int gy = 0; gy < 16; gy++) for (int gx = 0; gx < 16; gx++) {
            int x = (int) ((gx + 0.5) * rw / 16.0);
            int y = (int) ((gy + 0.5) * rh / 16.0);
            int offset = ((Math.min(rh - 1, y) * rw) + Math.min(rw - 1, x)) * 4;
            for (int channel = 0; channel < 3; channel++) {
                h ^= (rgba.get(offset + channel) & 255);
                h *= 0x100000001b3L;
            }
        }
        return h;
    }

    /** Image diagnostic indépendante de l'encodeur (320 px maximum). */
    private static void saveDiagnosticThumbnail(ByteBuffer rgba) {
        try {
            int width = Math.min(320, rw);
            int height = Math.max(1, (int) Math.round((double) rh * width / rw));
            BufferedImage thumb = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < height; y++) {
                int sourceY = Math.min(rh - 1, y * rh / height);
                for (int x = 0; x < width; x++) {
                    int sourceX = Math.min(rw - 1, x * rw / width);
                    int offset = (sourceY * rw + sourceX) * 4;
                    int rgb = (rgba.get(offset) & 0xff) << 16
                            | (rgba.get(offset + 1) & 0xff) << 8
                            | (rgba.get(offset + 2) & 0xff);
                    thumb.setRGB(x, height - 1 - y, rgb);
                }
            }
            Path diagnostic = output.getParent().resolve("realisator_last_export_preview.png");
            ImageIO.write(thumb, "png", diagnostic.toFile());
            ReplayForge.LOGGER.info("Export first-frame diagnostic image: {}", diagnostic);
        } catch (Exception ex) {
            ReplayForge.LOGGER.warn("Could not save export preview PNG", ex);
        }
    }

    private static void finish(Minecraft mc, boolean ok) {
        if (!running) return;
        if (ok && readback != null) {
            try {
                readback.flush(Exporter::writeCapturedFrame);
            } catch (IOException ex) {
                ReplayForge.LOGGER.error("Failed to drain GPU frames", ex);
                ok = false;
            }
        }
        running = false;
        manualWorldTick = false;
        framePrepared = false;
        double elapsedWall = (System.nanoTime() - exportStartNanos) / 1.0e9;
        double elapsedVideo = writtenFrames / (double) Math.max(1, fps);
        ReplayForge.LOGGER.info("Export timing: {} frames of {} requested, video={}s at {}fps, wall={}s, replayTicks={}, identicalGPUFrames={}/{}, replayRange={}ms. {}",
                writtenFrames, totalFrames, String.format(java.util.Locale.ROOT, "%.3f", elapsedVideo), fps,
                String.format(java.util.Locale.ROOT, "%.3f", elapsedWall), simulationTicksExecuted,
                identicalFrameSignatures, Math.max(0L, writtenFrames - 1),
                (totalFrames * 1000.0 / Math.max(1, fps)), ok ? "complete" : "aborted");
        ReplayForge.LOGGER.info("Export motion diagnostics: repeatedCameraPositions={}/{}; vanillaClientTicks={}, hostTicksDiscarded={}, CSV=replay_videos/realisator_last_export_timing.csv",
                repeatedCameraPosFrames, Math.max(0L, writtenFrames - 1),
                simulationTicksExecuted, realtimeClientTicksDiscarded);
        if (timingCsv != null) {
            try { timingCsv.close(); } catch (IOException ex) { ReplayForge.LOGGER.warn("Closing export timing CSV", ex); }
            timingCsv = null;
        }
        exportPartialTick = 0f;
        videoClock = null;
        framePlan = null;
        // Ne jamais restaurer un FBO principal remplacé : cette version n'y touche pas.
        ExportOverride.width = 0;
        ExportOverride.height = 0;
        try {
            if (pipe != null) {
                if (ok) pipe.close();
                else pipe.abort();
            }
        } catch (Throwable ex) {
            ok = false;
            ReplayForge.LOGGER.error("FFmpeg failed while closing export", ex);
        } finally {
            pipe = null;
        }
        if (readback != null) {
            readback.close();
            readback = null;
        }
        if (captureTarget != null) {
            captureTarget.destroyBuffers();
            captureTarget = null;
        }
        mc.options.hideGui = savedHideGui;
        ReplayManager.resetOverrides();
        mc.updateTitle();
        if (ViewportRenderer.hasFailed()) ViewportRenderer.recover();
        else ViewportRenderer.invalidate();
        EditorScreen editor = EditorScreen.restorable();
        if (editor != null && mc.screen != editor) mc.setScreen(editor);
        msg(mc, ok ? Component.translatable("gui.realisator.export_done", output.getFileName().toString())
                : Component.translatable("gui.realisator.export_aborted"));
    }

    private static void msg(Minecraft mc, Component c) {
        mc.gui.getChat().addMessage(c);
    }
}
