package dev.replayforge.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.replayforge.ReplayForge;
import dev.replayforge.export.ExportOverride;
import dev.replayforge.export.Exporter;
import dev.replayforge.mixin.MinecraftAccess;
import dev.replayforge.playback.ReplayManager;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * Rend le monde dans une texture à la taille exacte du cadre de la vue de l'éditeur (au lieu de le dessiner plein écran
 * derrière l'interface), puis l'éditeur l'affiche dans son cadre. Le rendu vanilla du monde est désactivé pendant ce temps
 * (voir GameRendererMixin) pour ne pas le calculer deux fois.
 */
public final class ViewportRenderer {
    public static final ResourceLocation TEX = new ResourceLocation(ReplayForge.MOD_ID, "viewport");

    private static TextureTarget target;
    private static int tw, th, appliedW = -1, appliedH = -1, realW, realH;
    private static boolean wasActive, rendered, failed;
    // The high-resolution path draws into Minecraft's ORIGINAL main target.
    // Oculus/Iris and Embeddium use that target and its depth attachment as
    // persistent render pipeline state. Swapping it is what produced sky-only
    // exports in the previous experimental builds.
    private static boolean lastRenderUsedOriginalMain;

    private ViewportRenderer() {}

    /** Vrai si le monde de cette image a déjà été rendu dans la texture de la vue. */
    public static boolean skipVanillaLevel() { return rendered; }

    public static void frameEnd() { rendered = false; }

    public static boolean hasFrame() { return target != null && wasActive && rendered; }

    /** Le framebuffer réellement utilisé par l'aperçu. Sert également à la capture vidéo. */
    public static RenderTarget frameTarget() { return hasFrame() ? target : null; }

    public static boolean hasFailed() { return failed; }

    public static int textureWidth() { return tw; }

    public static int textureHeight() { return th; }

    /** Force un recalcul de la taille des cibles de rendu à la prochaine image (après un export, par exemple). */
    public static void invalidate() {
        appliedW = appliedH = -1;
    }

    /** Un échec pendant un ancien export ne doit pas rendre le viewport noir à vie. */
    public static void recover() {
        failed = false;
        rendered = false;
        invalidate();
    }

    /** Appelé juste avant le rendu vanilla de chaque image. */
    public static void render(Minecraft mc, float partial) {
        rendered = false;
        EditorScreen ed = mc.screen instanceof EditorScreen e ? e : EditorScreen.restorable();
        boolean exporting = Exporter.isRunning();
        boolean active = (exporting || (ed != null && ed.viewportActive()))
                && ReplayManager.isReady() && mc.level != null && mc.player != null && !failed;
        if (!active) {
            if (wasActive) {
                wasActive = false;
                mc.gameRenderer.resize(mc.getWindow().getWidth(), mc.getWindow().getHeight());
                invalidate();
            }
            return;
        }
        int[] r = ed != null ? ed.frameRect() : new int[]{0, 0,
                mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight()};
        double scale = mc.getWindow().getGuiScale();
        // Never render the world into a substitute main target in HQ mode.
        // Draw directly into the original framebuffer (the exact one that
        // shader mods expect), and only afterwards copy its pixels to the
        // texture displayed in the editor.  This does not exceed the native
        // game-window resolution, but unlike upscaling the editor preview it
        // gives real 3D detail at e.g. fullscreen 1920x1080.
        boolean nativeMain = exporting && Exporter.useNativeMainCapture();
        int pw = nativeMain ? mc.getWindow().getWidth()
                : Math.max(16, (int) Math.round(r[2] * scale));
        int ph = nativeMain ? mc.getWindow().getHeight()
                : Math.max(16, (int) Math.round(r[3] * scale));
        pw = Math.max(16, pw);
        ph = Math.max(16, ph);
        RenderTarget orig = mc.getMainRenderTarget();
        MinecraftAccess acc = (MinecraftAccess) mc;
        try {
            boolean resized = false;
            if (target == null || tw != pw || th != ph) {
                if (target != null) target.destroyBuffers();
                target = new TextureTarget(pw, ph, true, Minecraft.ON_OSX);
                tw = pw;
                th = ph;
                mc.getTextureManager().register(TEX, new TargetTexture(target.getColorTextureId()));
                resized = true;
            }
            int windowW = mc.getWindow().getWidth();
            int windowH = mc.getWindow().getHeight();
            if (nativeMain) {
                // Do not swap Minecraft.mainRenderTarget, do not spoof Window
                // dimensions and do not resize the renderer to a dummy export
                // framebuffer.  Restore normal native-size renderer state on
                // entry; this can prompt shader mods to refresh their own FBOs.
                if (resized || appliedW != windowW || appliedH != windowH
                        || !lastRenderUsedOriginalMain || windowW != realW || windowH != realH) {
                    ExportOverride.width = 0;
                    ExportOverride.height = 0;
                    mc.gameRenderer.resize(windowW, windowH);
                    appliedW = windowW;
                    appliedH = windowH;
                }
                realW = windowW;
                realH = windowH;
                if (!lastRenderUsedOriginalMain) {
                    ReplayForge.LOGGER.info("HQ original-main rendering: mainFBO={} size={}x{}, preview copy={}x{} (Minecraft window={}x{})",
                            orig.frameBufferId, orig.width, orig.height, pw, ph, windowW, windowH);
                    if (orig.width != windowW || orig.height != windowH)
                        ReplayForge.LOGGER.warn("Minecraft main framebuffer differs from physical window; native export is limited to {}x{} source pixels",
                                orig.width, orig.height);
                }
                lastRenderUsedOriginalMain = true;

                // The main framebuffer identity and depth attachment never
                // change during the render, unlike the broken HQ experiments.
                orig.setClearColor(0f, 0f, 0f, 1f);
                orig.clear(Minecraft.ON_OSX);
                orig.bindWrite(true);
                GL11.glViewport(0, 0, orig.width, orig.height);
                renderReplayWorld(mc, partial, exporting);

                // Copy the fully rendered main framebuffer into the viewport
                // texture WITHOUT swapping targets inside shader pipelines.
                // After the copy, the editor is free to draw the UI over the
                // original main framebuffer in the usual Minecraft pass.
                int oldRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
                int oldDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
                int oldReadBuffer = GL11.glGetInteger(GL11.GL_READ_BUFFER);
                try {
                    GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, orig.frameBufferId);
                    GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
                    GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target.frameBufferId);
                    GL30.glBlitFramebuffer(0, 0, orig.width, orig.height,
                            0, 0, pw, ph, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
                } finally {
                    GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, oldRead);
                    GL11.glReadBuffer(oldReadBuffer);
                    GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, oldDraw);
                }
                orig.bindWrite(true);
            } else {
                // Unmodified, proven 0.5.4.12 preview pipeline.  Preserve a
                // fallback at any time if the native source is unavailable.
                if (resized || appliedW != pw || appliedH != ph || windowW != realW
                        || windowH != realH || lastRenderUsedOriginalMain) {
                    ExportOverride.width = pw;
                    ExportOverride.height = ph;
                    mc.gameRenderer.resize(pw, ph);
                    appliedW = pw;
                    appliedH = ph;
                }
                realW = windowW;
                realH = windowH;
                lastRenderUsedOriginalMain = false;
                ExportOverride.width = pw;
                ExportOverride.height = ph;
                acc.rf$setMainRenderTarget(target);
                target.setClearColor(0f, 0f, 0f, 1f);
                target.clear(Minecraft.ON_OSX);
                target.bindWrite(true);
                renderReplayWorld(mc, partial, exporting);
            }
            rendered = true;
            wasActive = true;
        } catch (Throwable t) {
            if (nativeMain) {
                // Prefer a working preview export over a black/single-sky
                // output when a mod rejects the native-main rendering path.
                ReplayForge.LOGGER.error("Native-main HQ rendering failed; returning to proven preview renderer", t);
                Exporter.disableNativeMainCapture();
                failed = false;
                rendered = false;
                invalidate();
            } else {
                failed = true;
                ReplayForge.LOGGER.error("Viewport rendering failed, falling back to vanilla view", t);
            }
        } finally {
            ExportOverride.width = 0;
            ExportOverride.height = 0;
            // In native-main mode this is the exact same object, intentionally.
            acc.rf$setMainRenderTarget(orig);
            orig.bindWrite(true);
        }
    }

    private static void renderReplayWorld(Minecraft mc, float partial, boolean exporting) {
        try {
            if (exporting && dev.replayforge.export.ExportSettings.current().useRecordedEntityMotion())
                ReplayManager.beginExportEntityMotion(mc, Exporter.renderFrameTimeMs());
            mc.gameRenderer.renderLevel(partial, Util.getNanos(), new PoseStack());
        } finally {
            if (exporting && dev.replayforge.export.ExportSettings.current().useRecordedEntityMotion())
                ReplayManager.endExportEntityMotion();
        }
    }
}
