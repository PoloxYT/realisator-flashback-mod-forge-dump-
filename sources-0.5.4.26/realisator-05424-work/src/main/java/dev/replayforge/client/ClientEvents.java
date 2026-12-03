package dev.replayforge.client;

import dev.replayforge.ReplayForge;
import dev.replayforge.edit.Timeline;
import dev.replayforge.edit.TimelineStorage;
import dev.replayforge.export.Exporter;
import dev.replayforge.playback.ReplayManager;
import dev.replayforge.record.Recovery;
import dev.replayforge.record.RecordingManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Blocks;
import org.lwjgl.glfw.GLFW;
import dev.replayforge.edit.BlockOverrides;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = ReplayForge.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ClientEvents {
    private static boolean creativeEditing;
    private ClientEvents() {}

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        PlayerSkins.tickPicker(mc);
        RecordingManager.onClientTick(mc);
        if (ReplayManager.isActive()) TimelineStorage.tick();
        if (ReplayManager.isActive()) {
            if (!Exporter.isRunning()) {
                if (ReplayManager.isReady() && ReplayManager.isCreativeEditing()
                        && mc.screen instanceof EditorScreen) mc.setScreen(null);
                handleReplayKeys(mc);
                ReplayManager.tick(mc);
                if (ReplayManager.isReady() && mc.gameMode != null) {
                    boolean creative = mc.gameMode.getPlayerMode() == GameType.CREATIVE;
                    if (creative && !creativeEditing) {
                        creativeEditing = true;
                        if (mc.screen instanceof EditorScreen) mc.setScreen(null);
                    } else if (!creative && creativeEditing) {
                        creativeEditing = false;
                        if (mc.screen == null && EditorScreen.restorable() != null)
                            mc.setScreen(EditorScreen.restorable());
                    }
                }
            }
        } else if (RecordingManager.isRecording() && mc.screen == null) {
            while (Keys.MARK.consumeClick()) RecordingManager.addMarker(mc);
        }
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent e) {
        Minecraft mc = Minecraft.getInstance();
        if (e.phase == TickEvent.Phase.START) {
            if (Exporter.isRunning()) {
                // N'abandonner ni le screen de l'éditeur ni le pipeline viewport normal.
                Exporter.beforeFrame(mc);
                if (Exporter.isPreparing()) return; // nested world-load render
            } else if (ReplayManager.isActive()) {
                ReplayManager.pump(mc, 10_000_000L);      // 10 ms par image maximum pour charger / rattraper le temps cible
                if (ReplayManager.isReady()) {
                    Visuals.applyManual(mc);
                    ReplayManager.previewPose(mc, e.renderTickTime);
                    BlockOverrides.apply(mc);
                }
            }
            if (!Exporter.isRunning() && mc.screen instanceof EditorScreen editor) editor.frameMovement();
            ViewportRenderer.render(mc, Exporter.isRunning() ? Exporter.renderPartialTick() : e.renderTickTime);
            if (Exporter.isRunning()) Exporter.afterViewportFrame(mc);
        } else {
            ViewportRenderer.frameEnd();
        }
    }

    /** En mode créatif du replay, les paquets de modification n'ont pas de vrai serveur :
     * on applique localement les blocs et on crée une keyframe déplaçable. */
    @SubscribeEvent
    public static void onReplayBuild(InputEvent.MouseButton.Pre e) {
        Minecraft mc = Minecraft.getInstance();
        if (!ReplayManager.isReady() || mc.gameMode == null || mc.gameMode.getPlayerMode() != GameType.CREATIVE
                || mc.screen != null || !(mc.hitResult instanceof BlockHitResult hit)
                || e.getAction() != GLFW.GLFW_PRESS || mc.level == null || mc.player == null) return;
        if (e.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            BlockOverrides.capture(mc, hit.getBlockPos(), Blocks.AIR.defaultBlockState());
            e.setCanceled(true);
        } else if (e.getButton() == GLFW.GLFW_MOUSE_BUTTON_RIGHT && mc.player.getMainHandItem().getItem() instanceof BlockItem item) {
            BlockPlaceContext context = new BlockPlaceContext(new UseOnContext(mc.player, InteractionHand.MAIN_HAND, hit));
            var state = item.getBlock().getStateForPlacement(context);
            if (state != null && context.canPlace()) BlockOverrides.capture(mc, context.getClickedPos(), state);
            e.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut e) {
        RecordingManager.onLogout();
        ReplayManager.onLogout();
        creativeEditing = false;
    }

    private static void handleReplayKeys(Minecraft mc) {
        if (mc.screen != null || mc.player == null) return;
        LocalPlayer p = mc.player;
        while (Keys.PLAY.consumeClick()) ReplayManager.togglePlay();
        while (Keys.BACK.consumeClick()) ReplayManager.seekRelative(mc, -5000);
        while (Keys.FWD.consumeClick()) ReplayManager.seekRelative(mc, 5000);
        while (Keys.PREV_MARKER.consumeClick()) ReplayManager.seekToMarker(mc, false);
        while (Keys.NEXT_MARKER.consumeClick()) ReplayManager.seekToMarker(mc, true);
        while (Keys.SLOWER.consumeClick()) ReplayManager.speed = Math.max(0.125, ReplayManager.speed / 2);
        while (Keys.FASTER.consumeClick()) ReplayManager.speed = Math.min(16, ReplayManager.speed * 2);
        while (Keys.PREVIEW.consumeClick()) {
            ReplayManager.previewing = false;
            ReplayManager.togglePlay();
        }
        while (Keys.IN.consumeClick()) Timeline.setInPoint(ReplayManager.timeMs(), ReplayManager.duration());
        while (Keys.OUT.consumeClick()) Timeline.setOutPoint(ReplayManager.timeMs(), ReplayManager.duration());
        while (Keys.INTERP.consumeClick()) {
            Timeline.setCameraInterpolation(Timeline.current.next());
            p.displayClientMessage(Component.translatable("gui.realisator.interp", Hud.label(Timeline.current)), true);
        }
        while (Keys.KEYFRAME.consumeClick()) ReplayManager.addCameraKey(mc);
        while (Keys.DELETE.consumeClick()) {
            if (Timeline.removeNearest(ReplayManager.timeMs())) {
                p.displayClientMessage(Component.translatable("gui.realisator.kf_removed"), true);
            }
        }
        while (Keys.EDITOR.consumeClick()) if (ReplayManager.isReady()) mc.setScreen(new EditorScreen());
        while (Keys.EXPORT.consumeClick()) if (ReplayManager.isReady()) mc.setScreen(new EditorScreen(true));
    }

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post e) {
        Screen s = e.getScreen();
        Minecraft mc = Minecraft.getInstance();

        if (s instanceof TitleScreen) {
            Recovery.runOnce(mc);
            e.addListener(Button.builder(Component.translatable("gui.realisator.replays"),
                    b -> mc.setScreen(new ReplaySelectScreen(s))).bounds(6, 6, 70, 20).build());
        } else if (s instanceof PauseScreen) {
            int x = 6, y = s.height - 26 * 3 - 6;
            if (RecordingManager.isRecording()) {
                e.addListener(Button.builder(Component.translatable(RecordingManager.isPaused()
                                ? "gui.realisator.rec_resume" : "gui.realisator.rec_pause"), b -> {
                    RecordingManager.togglePause();
                    mc.setScreen(null);
                }).bounds(x, y, 160, 20).build());
                e.addListener(Button.builder(Component.translatable("gui.realisator.rec_save"),
                        b -> mc.setScreen(new SaveReplayScreen())).bounds(x, y + 24, 160, 20).build());
                e.addListener(Button.builder(Component.translatable("gui.realisator.rec_cancel"), b -> {
                    RecordingManager.cancel(mc);
                    mc.setScreen(null);
                }).bounds(x, y + 48, 160, 20).build());
            } else if (ReplayManager.isActive()) {
                e.addListener(Button.builder(Component.translatable("gui.realisator.editor"),
                        b -> mc.setScreen(new EditorScreen())).bounds(x, y + 24, 160, 20).build());
                e.addListener(Button.builder(Component.translatable("gui.realisator.export_btn"),
                        b -> mc.setScreen(new EditorScreen(true))).bounds(x, y + 48, 160, 20).build());
            }
        }
    }
}
