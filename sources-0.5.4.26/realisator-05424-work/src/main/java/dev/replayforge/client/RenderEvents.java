package dev.replayforge.client;

import dev.replayforge.ReplayForge;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.replayforge.export.Exporter;
import dev.replayforge.edit.Fov;
import net.minecraft.world.entity.player.Player;
import net.minecraft.client.CameraType;
import dev.replayforge.playback.ReplayManager;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraft.client.Minecraft;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.client.event.RenderNameTagEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Surcharges de rendu pendant un replay : FOV, roll, brouillard, entités masquées et noms flottants. */
@Mod.EventBusSubscriber(modid = ReplayForge.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RenderEvents {
    private RenderEvents() {}

    @SubscribeEvent
    public static void onFov(ViewportEvent.ComputeFov e) {
        if (ReplayManager.isActive() && ReplayManager.fovOverride > 0)
            e.setFOV(Fov.clamp(ReplayManager.fovOverride, Fov.DEFAULT_DEGREES));
    }

    @SubscribeEvent
    public static void onAngles(ViewportEvent.ComputeCameraAngles e) {
        if (ReplayManager.isActive()) e.setRoll(ReplayManager.roll);
    }

    @SubscribeEvent
    public static void onFog(ViewportEvent.RenderFog e) {
        if (ReplayManager.isActive() && ReplayManager.fogEnd > 0) {
            e.setNearPlaneDistance(ReplayManager.fogEnd * 0.5f);
            e.setFarPlaneDistance(ReplayManager.fogEnd);
            e.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onPlayerPov(RenderPlayerEvent.Pre e) {
        Minecraft mc = Minecraft.getInstance();
        if (ReplayManager.isSpectating(e.getEntity().getUUID())
                && mc.getCameraEntity() == e.getEntity()
                && mc.options.getCameraType() == CameraType.FIRST_PERSON) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onLiving(RenderLivingEvent.Pre<?, ?> e) {
        if (!ReplayManager.isActive()) return;
        // Minecraft ne masque pas automatiquement un autre joueur utilisé comme caméra.
        // Sans ceci, la vue POV affiche l'intérieur de sa tête.
        Minecraft mc = Minecraft.getInstance();
        if (e.getEntity() == ReplayManager.spectatedPlayer(mc)
                && mc.getCameraEntity() == e.getEntity()
                && mc.options.getCameraType() == CameraType.FIRST_PERSON) {
            e.setCanceled(true);
            return;
        }
        if (RenderFilter.isHidden(e.getEntity())) {
            e.setCanceled(true);
            return;
        }
        if (!Exporter.isRunning() && e.getEntity() instanceof Player p
                && RenderFilter.exportHiddenPlayers.contains(p.getUUID())) {
            // En aperçu, laisser visible le fantôme du joueur masqué à l'export.
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1, 1, 1, 0.35f);
        }
    }

    @SubscribeEvent
    public static void onLivingDone(RenderLivingEvent.Post<?, ?> e) {
        if (!ReplayManager.isActive()) return;
        if (e.getEntity() instanceof Player p && RenderFilter.exportHiddenPlayers.contains(p.getUUID())) {
            RenderSystem.setShaderColor(1, 1, 1, 1);
        }
    }

    @SubscribeEvent
    public static void onOverlay(RenderGuiOverlayEvent.Pre e) {
        if (!ReplayManager.isActive()) return;
        var id = e.getOverlay().id();
        if (Visuals.overlayHidden(id.getPath())) {
            e.setCanceled(true);
            return;
        }
        // Some installed replay mods draw their own progress timeline above the game.
        // Keep the vanilla HUD in Creative but filter competing replay timelines.
        if (!id.getNamespace().equals("minecraft") && !id.getNamespace().equals("realisator")
                && (id.getPath().contains("timeline") || id.getPath().contains("replay_progress"))) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void afterGui(RenderGuiEvent.Post e) {
        if (!ReplayManager.isReady()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen == null && !Exporter.isRunning())
            SpectateHotbar.render(e.getGuiGraphics(), mc, 0, 0,
                    e.getGuiGraphics().guiWidth(), e.getGuiGraphics().guiHeight());
    }

    @SubscribeEvent
    public static void onNameTag(RenderNameTagEvent e) {
        if (ReplayManager.isActive() && !Visuals.nametags) e.setResult(Event.Result.DENY);
    }
}
