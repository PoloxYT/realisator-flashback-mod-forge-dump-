package dev.replayforge.record;

import com.mojang.authlib.GameProfile;
import com.mojang.datafixers.util.Pair;
import dev.replayforge.ReplayForge;
import dev.replayforge.client.ReplayConfig;
import dev.replayforge.playback.ReplayManager;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/**
 * Gère l'enregistrement courant. Les paquets serveur sont capturés par un handler Netty installé
 * au passage en état PLAY (voir ConnectionMixin). Le joueur local n'apparaît jamais dans le flux
 * serveur : ses déplacements, animations et équipements sont donc synthétisés à chaque tick.
 */
public final class RecordingManager {
    private static RecordingSession session;
    private static boolean selfSpawned;
    private static ClientLevel lastLevel;
    private static double lx, ly, lz;
    private static float lyaw, lpitch;
    private static boolean lground, lswing;
    private static byte lhead;
    private static final ItemStack[] lastEquip = new ItemStack[EquipmentSlot.values().length];

    private RecordingManager() {}

    public static boolean isRecording() { return session != null; }
    public static boolean isPaused() { return session != null && session.isPaused(); }

    public static Path recordingsDir(Minecraft mc) {
        return mc.gameDirectory.toPath().resolve("replay_recordings");
    }

    /** Appelé (thread réseau) quand la connexion cliente passe en état PLAY. */
    public static void onPlayProtocol(Channel channel) {
        if (channel == null || session != null || ReplayManager.isActive() || !ReplayConfig.AUTO_RECORD.get()) return;
        try {
            Minecraft mc = Minecraft.getInstance();
            RecordingSession s = new RecordingSession(recordingsDir(mc).resolve(".tmp"));
            session = s;
            selfSpawned = false;
            lastLevel = null;
            channel.pipeline().addBefore("packet_handler", "replayforge_recorder", new Recorder(s));
        } catch (Exception e) {
            ReplayForge.LOGGER.error("Could not start recording", e);
            session = null;
        }
    }

    private static final class Recorder extends ChannelInboundHandlerAdapter {
        private final RecordingSession s;
        Recorder(RecordingSession s) { this.s = s; }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            try {
                if (msg instanceof Packet<?> p) s.record(p);
            } catch (Throwable t) {
                ReplayForge.LOGGER.error("Recording error", t);
            }
            ctx.fireChannelRead(msg);
        }
    }

    public static void togglePause() {
        RecordingSession s = session;
        if (s == null) return;
        if (s.isPaused()) s.resume(); else s.pause();
    }

    public static void cancel(Minecraft mc) {
        RecordingSession s = session;
        if (s == null) return;
        session = null;
        s.cancel();
        mc.gui.getChat().addMessage(Component.translatable("gui.realisator.rec_cancelled"));
    }

    public static void saveNow(Minecraft mc) {
        saveNow(mc, null);
    }

    public static void saveNow(Minecraft mc, String requestedName) {
        RecordingSession s = session;
        if (s == null) return;
        session = null;
        Path dir = recordingsDir(mc);
        String base = sanitize(requestedName);
        if (base.isEmpty()) base = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new Date());
        String name = uniqueName(dir, base);
        CompletableFuture.runAsync(() -> {
            try {
                Files.createDirectories(dir);
                s.finish(dir.resolve(name));
            } catch (Exception e) {
                ReplayForge.LOGGER.error("Could not save replay", e);
            }
        });
        mc.gui.getChat().addMessage(Component.translatable("gui.realisator.rec_saved", name));
    }

    private static String sanitize(String n) {
        if (n == null) return "";
        String t = n.trim().replaceAll("[\\\\/:*?\"<>|]", "_");
        return t.length() > 128 ? t.substring(0, 128) : t;
    }

    private static String uniqueName(Path dir, String base) {
        String name = base + ".mcpr";
        for (int i = 1; Files.exists(dir.resolve(name)); i++) name = base + "_" + i + ".mcpr";
        return name;
    }

    /** Pose un marqueur à la position courante du joueur. */
    public static void addMarker(Minecraft mc) {
        RecordingSession s = session;
        LocalPlayer p = mc.player;
        if (s == null || p == null || s.isPaused()) return;
        int n = s.addMarker(null, p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot());
        p.displayClientMessage(Component.translatable("gui.realisator.marker_added", "Marker " + n), true);
    }

    public static void onLogout() {
        Minecraft mc = Minecraft.getInstance();
        if (session == null) return;
        if (ReplayConfig.AUTO_SAVE.get()) saveNow(mc); else cancel(mc);
    }

    /** Synthétise le joueur local dans le flux enregistré. Thread principal, une fois par tick. */
    public static void onClientTick(Minecraft mc) {
        RecordingSession s = session;
        LocalPlayer p = mc.player;
        if (s == null || p == null || mc.level == null || s.isPaused()) return;
        try {
            if (mc.level != lastLevel) {
                lastLevel = mc.level;
                selfSpawned = false;
            }
            if (!selfSpawned) {
                spawnSelf(mc, s, p);
                selfSpawned = true;
            }
            if (p.getX() != lx || p.getY() != ly || p.getZ() != lz || p.getYRot() != lyaw
                    || p.getXRot() != lpitch || p.onGround() != lground) {
                s.record(new ClientboundTeleportEntityPacket(p));
                lx = p.getX(); ly = p.getY(); lz = p.getZ();
                lyaw = p.getYRot(); lpitch = p.getXRot(); lground = p.onGround();
            }
            byte head = (byte) Mth.floor(p.getYHeadRot() * 256.0F / 360.0F);
            if (head != lhead) {
                s.record(new ClientboundRotateHeadPacket(p, head));
                lhead = head;
            }
            List<SynchedEntityData.DataValue<?>> dirty = p.getEntityData().packDirty();
            if (dirty != null && !dirty.isEmpty()) s.record(new ClientboundSetEntityDataPacket(p.getId(), dirty));
            if (p.swinging && !lswing) s.record(new ClientboundAnimatePacket(p, 0));
            lswing = p.swinging;
            List<Pair<EquipmentSlot, ItemStack>> changes = new ArrayList<>();
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                ItemStack cur = p.getItemBySlot(slot);
                if (!ItemStack.matches(cur, lastEquip[slot.ordinal()])) {
                    lastEquip[slot.ordinal()] = cur.copy();
                    changes.add(Pair.of(slot, cur.copy()));
                }
            }
            if (!changes.isEmpty()) s.record(new ClientboundSetEquipmentPacket(p.getId(), changes));
            s.recordInventory(p);
        } catch (Throwable t) {
            ReplayForge.LOGGER.error("Self tracking error", t);
        }
    }

    private static void spawnSelf(Minecraft mc, RecordingSession s, LocalPlayer p) throws IOException {
        GameProfile gp = mc.getUser().getGameProfile();
        s.meta.selfId = p.getId();
        s.meta.singleplayer = mc.isLocalServer();
        s.meta.serverName = mc.getCurrentServer() != null ? mc.getCurrentServer().ip : "singleplayer";
        String uuid = gp.getId().toString();
        if (!s.meta.players.contains(uuid)) s.meta.players.add(uuid);
        s.writeSidecar();

        FriendlyByteBuf b = new FriendlyByteBuf(Unpooled.buffer());
        b.writeEnumSet(EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER),
                ClientboundPlayerInfoUpdatePacket.Action.class);
        b.writeVarInt(1);
        b.writeUUID(gp.getId());
        b.writeUtf(gp.getName(), 16);
        b.writeGameProfileProperties(mc.getProfileProperties());
        s.record(new ClientboundPlayerInfoUpdatePacket(b));
        s.record(new ClientboundAddPlayerPacket(p));
        Arrays.fill(lastEquip, ItemStack.EMPTY);
        lx = ly = lz = Double.NaN;
        lhead = 0;
    }
}
