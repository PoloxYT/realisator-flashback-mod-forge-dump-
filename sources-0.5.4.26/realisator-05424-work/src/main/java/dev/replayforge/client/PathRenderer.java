package dev.replayforge.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.replayforge.ReplayForge;
import dev.replayforge.edit.CameraPath;
import dev.replayforge.edit.Keyframe;
import dev.replayforge.edit.Timeline;
import dev.replayforge.export.Exporter;
import dev.replayforge.playback.ReplayManager;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.List;

/** Trace dans le monde la trajectoire de la caméra (tirets jaunes) et une petite caméra à chaque keyframe. */
@Mod.EventBusSubscriber(modid = ReplayForge.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class PathRenderer {
    private PathRenderer() {}

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        if (!ReplayManager.isActive() || Exporter.isRunning() || !Visuals.showPath) return;
        if (EditorScreen.restorable() == null || !Timeline.enabled(0)) return;
        List<Keyframe> keys = Timeline.keyframes();
        if (keys.isEmpty()) return;

        Vec3 cam = e.getCamera().getPosition();
        Matrix4f m = e.getPoseStack().last().pose();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.lineWidth(2.0F);
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);

        if (keys.size() >= 2) {
            long t0 = keys.get(0).time(), t1 = keys.get(keys.size() - 1).time();
            long step = Math.max(50, (t1 - t0) / 1500);
            CameraPath.Pose prev = CameraPath.sample(keys, t0);
            boolean draw = true;
            for (long t = t0 + step; t <= t1 + step; t += step) {
                CameraPath.Pose cur = CameraPath.sample(keys, Math.min(t, t1));
                if (draw) line(b, m, cam, prev.x(), prev.y() + 1.62, prev.z(), cur.x(), cur.y() + 1.62, cur.z(), 255, 220, 60);
                draw = !draw;
                prev = cur;
            }
        }
        for (Keyframe k : keys) frustum(b, m, cam, k);

        BufferUploader.drawWithShader(b.end());
        RenderSystem.lineWidth(1.0F);
        RenderSystem.enableDepthTest();
    }

    private static void line(BufferBuilder b, Matrix4f m, Vec3 cam, double x0, double y0, double z0,
                             double x1, double y1, double z1, int r, int g, int bl) {
        b.vertex(m, (float) (x0 - cam.x), (float) (y0 - cam.y), (float) (z0 - cam.z)).color(r, g, bl, 255).endVertex();
        b.vertex(m, (float) (x1 - cam.x), (float) (y1 - cam.y), (float) (z1 - cam.z)).color(r, g, bl, 255).endVertex();
    }

    /** Pyramide « caméra » : sommet à la position de l'œil, base 0,9 bloc devant. */
    private static void frustum(BufferBuilder b, Matrix4f m, Vec3 cam, Keyframe k) {
        double yaw = Math.toRadians(k.yaw()), pitch = Math.toRadians(k.pitch());
        double fx = -Math.sin(yaw) * Math.cos(pitch), fy = -Math.sin(pitch), fz = Math.cos(yaw) * Math.cos(pitch);
        double rx = -Math.cos(yaw), rz = -Math.sin(yaw);
        double ux = -rz * fy, uy = rz * fx - rx * fz, uz = rx * fy;
        double ox = k.x(), oy = k.y() + 1.62, oz = k.z();
        double d = 0.9, hw = 0.4, hh = 0.25;
        double[][] c = new double[4][3];
        int[][] sg = {{-1, 1}, {1, 1}, {1, -1}, {-1, -1}};
        for (int i = 0; i < 4; i++) {
            c[i][0] = ox + fx * d + rx * hw * sg[i][0] + ux * hh * sg[i][1];
            c[i][1] = oy + fy * d + uy * hh * sg[i][1];
            c[i][2] = oz + fz * d + rz * hw * sg[i][0] + uz * hh * sg[i][1];
        }
        for (int i = 0; i < 4; i++) {
            double[] a = c[i], n = c[(i + 1) % 4];
            line(b, m, cam, ox, oy, oz, a[0], a[1], a[2], 255, 220, 60);
            line(b, m, cam, a[0], a[1], a[2], n[0], n[1], n[2], 255, 220, 60);
        }
    }
}
