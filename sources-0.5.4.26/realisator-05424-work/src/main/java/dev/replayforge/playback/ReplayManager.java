package dev.replayforge.playback;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import dev.replayforge.ReplayForge;
import dev.replayforge.client.EditorScreen;
import dev.replayforge.client.Hud;
import dev.replayforge.client.RenderFilter;
import dev.replayforge.client.ReplayLoadingScreen;
import dev.replayforge.client.Visuals;
import dev.replayforge.edit.CameraPath;
import dev.replayforge.edit.Fov;
import dev.replayforge.edit.Keyframe;
import dev.replayforge.edit.ScalarTrack;
import dev.replayforge.edit.Timeline;
import dev.replayforge.edit.TimelineStorage;
import dev.replayforge.format.Marker;
import dev.replayforge.format.McprIO;
import dev.replayforge.format.ReplaySession;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.BundleDelimiterPacket;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.*;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.ForgeRegistries;
import com.mojang.datafixers.util.Pair;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Moteur de lecture d'un replay, conçu pour se déplacer sans temps de chargement une fois ouvert.
 *
 * À l'ouverture (une seule fois, avec barre de progression) : les paquets sont décodés et classés en arrière-plan, puis
 * tous les chunks du replay sont chargés d'un coup dans le monde (rayon et centre du cache agrandis), les changements de
 * blocs sont appliqués en enregistrant l'état précédent de chaque bloc (journal d'annulation) et ramenés à l'état initial.
 *
 * Ensuite : avancer = appliquer les paquets d'entités / de blocs ; reculer = annuler les blocs avec le journal puis
 * rejouer uniquement les paquets d'entités (petits). Tout est réparti sur plusieurs images par un budget de temps.
 * Les sons, particules et messages sont ignorés lors des sauts, pour ne pas jouer des minutes d'effets d'un coup.
 */
public final class ReplayManager {
    /** Identifiant réservé à la caméra, pour ne jamais entrer en collision avec un identifiant d'entité enregistré. */
    public static final int CAMERA_ID = Integer.MAX_VALUE - 1789;

    private static final byte K_DROP = 0, K_SEG = 1, K_LOAD = 2, K_ONCE = 3, K_BLOCK = 4, K_ENTITY = 5, K_EFFECT = 6;

    private enum Phase { NONE, DECODING, PRELOAD, UNDO, READY }

    private record Undo(int tl, BlockPos pos, BlockState old) {}

    /** Un segment = un monde (Login ou Respawn). */
    private static final class Seg {
        int start;
        long startTime;
        int[] load, once, tl;
        long[] tlTime;
        int cx, cz, radius, blockCount;
        List<Undo> undo = new ArrayList<>();
        Map<Integer, RecordedEntityMotion.Track> motions = Map.of();
    }

    private static final class Prepared {
        ReplaySession session;
        Packet<?>[] pk;
        long[] time;
        byte[] kind;
        int[] moveIds;
        List<Seg> segs = new ArrayList<>();
        long duration;
        RecordedEntityMotion.Track selfMotion;
    }

    private static boolean active;
    private static Phase phase = Phase.NONE;
    private static CompletableFuture<Prepared> future;
    private static final AtomicInteger decoded = new AtomicInteger();
    private static volatile int totalPackets = 1;
    private static Prepared prep;

    private static Connection conn;
    private static EmbeddedChannel channel;
    private static ClientPacketListener listener;

    private static int segIdx, preSub, preStep, preDone, preTotal;
    private static int appliedTl, blockFrontier, undoApplied;
    private static long targetTime;
    private static boolean restarting, firstReady, showScreenOnReady;
    /** Start time of a segment load that has not produced a ClientLevel yet. */
    private static long missingLevelSinceNanos;
    /** Empêche le chargement récursif provoqué par les rendus imbriqués dans handleLogin(). */
    private static boolean pumping;
    private static boolean cameraPlaced;
    // Le client vanilla continue d'incrémenter le jour même quand la lecture est en pause.
    private static Long pausedDayTime;
    private static ClientLevel pausedDayLevel;
    private static LocalPlayer lastPlayer;
    /** Mode de la caméra choisi avec F3+F4, conservé si le replay recrée son monde. */
    private static GameType editorMode = GameType.SPECTATOR;
    private static double[] pendingPose;   // x, y, z, yaw, pitch
    private static double[] lastPose;
    private static int errors;
    /** ID d'état enregistré -> état dans les registres locaux. Null = replay ancien sans palette. */
    private static volatile BlockState[] recordedStateIds;
    private static volatile boolean remapBlockStates;
    private static volatile Item[] recordedItemIds;
    private static volatile boolean remapItems;

    // Suivi d'un joueur (caméra liée à un joueur avec un décalage libre)
    private static UUID followUuid;
    private static Vec3 followOffset = Vec3.ZERO;
    private static Vec3 followLast;
    private static boolean followFirstPerson;

    public static boolean playing = true;
    public static boolean previewing = false;
    public static double speed = 1.0;
    /** Vitesse de vol de la caméra dans l'éditeur, en blocs par tick. */
    public static double flySpeed = 0.5;
    public static double sprintMul = 3.0;
    /** Sensibilité du regard à la souris dans l'éditeur (degrés par pixel). */
    public static double lookSens = 0.2;

    /** Surcharges lues par RenderEvents. 0 = pas de surcharge (valeur du jeu). */
    public static float fovOverride = 0f;
    public static float roll = 0f;
    public static float fogEnd = 0f;

    private ReplayManager() {}

    public static boolean isActive() { return active; }
    public static boolean isReady() { return active && phase == Phase.READY; }
    public static long timeMs() { return targetTime; }
    public static long duration() { return prep == null ? 0 : prep.duration; }
    public static List<Marker> markers() { return prep == null ? List.of() : prep.session.markers; }
    public static UUID followed() { return followUuid; }
    public static boolean isCreativeEditing() { return isReady() && editorMode == GameType.CREATIVE; }
    public static boolean isSpectatingAny() { return isReady() && followFirstPerson && followUuid != null; }
    public static boolean isSpectating(UUID id) {
        return isReady() && followFirstPerson && followUuid != null && followUuid.equals(id);
    }
    public static dev.replayforge.format.InventorySnapshot inventoryAt(UUID player, long timestamp) {
        return prep == null || prep.session == null ? null : prep.session.inventoryAt(player, timestamp);
    }

    public static float loadProgress() {
        return switch (phase) {
            case DECODING -> 0.4f * decoded.get() / Math.max(1, totalPackets);
            case PRELOAD -> 0.4f + 0.5f * preDone / Math.max(1, preTotal);
            case UNDO -> {
                int undoTotal = prep == null || segIdx < 0 || segIdx >= prep.segs.size()
                        ? 0 : prep.segs.get(segIdx).undo.size();
                yield undoTotal == 0 ? 0.99f
                        : 0.90f + 0.09f * (1f - (float) undoApplied / undoTotal);
            }
            default -> 1f;
        };
    }

    public static String loadLabel() {
        return switch (phase) {
            case DECODING -> "Reading replay...";
            case PRELOAD -> "Loading world...";
            case UNDO -> "Preparing timeline...";
            default -> "";
        };
    }

    // ---------------------------------------------------------------- ouverture / fermeture

    /** Ouvre un replay : lecture et décodage en arrière-plan, puis préchargement avec écran de progression. */
    public static void open(Minecraft mc, Path file) {
        close();
        if (mc.level != null) disconnect(mc);
        active = true;
        phase = Phase.DECODING;
        decoded.set(0);
        totalPackets = 1;
        prep = null;
        segIdx = 0;
        appliedTl = blockFrontier = undoApplied = 0;
        targetTime = 0;
        playing = true;
        previewing = false;
        speed = 1.0;
        cameraPlaced = false;
        pendingPose = null;
        lastPose = null;
        lastPlayer = null;
        editorMode = GameType.SPECTATOR;
        errors = 0;
        recordedStateIds = null;
        remapBlockStates = false;
        recordedItemIds = null;
        remapItems = false;
        firstReady = true;
        resetOverrides();
        stopFollow();
        Timeline.clear();
        TimelineStorage.open(file);
        RenderFilter.reset();
        dev.replayforge.client.PlayerSkins.reset();
        Visuals.reset();
        EditorScreen.forget();
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        future = CompletableFuture.supplyAsync(() -> prepare(file));
        mc.setScreen(new ReplayLoadingScreen());
    }

    public static void onLogout() {
        if (restarting || !active) return;
        close();
    }

    public static void close() {
        TimelineStorage.close();
        if (future != null) future.cancel(true);
        future = null;
        active = false;
        phase = Phase.NONE;
        restarting = false;
        missingLevelSinceNanos = 0L;
        prep = null;
        recordedStateIds = null;
        remapBlockStates = false;
        recordedItemIds = null;
        remapItems = false;
        listener = null;
        conn = null;
        if (channel != null) channel.close();
        channel = null;
        playing = false;
        previewing = false;
        lastPlayer = null;
        resetOverrides();
        dev.replayforge.client.PlayerSkins.reset();
        stopFollow();
    }

    /** Annule le chargement en cours et revient à l'écran titre. */
    public static void abort(Minecraft mc) {
        close();
        disconnect(mc);
        mc.setScreen(new TitleScreen());
    }

    public static void resetOverrides() {
        fovOverride = 0f;
        roll = 0f;
        fogEnd = 0f;
    }

    private static void disconnect(Minecraft mc) {
        if (mc.level != null) {
            mc.level.disconnect();
            mc.clearLevel();
        }
    }

    // ---------------------------------------------------------------- préparation (thread d'arrière-plan)

    private static Prepared prepare(Path file) {
        try {
            ReplaySession s = McprIO.read(file);
            int n = s.count();
            totalPackets = Math.max(1, n);
            Packet<?>[] pk = new Packet<?>[n];
            long[] time = new long[n];
            byte[] kind = new byte[n];
            int[] moveIds = new int[n];
            java.util.Arrays.fill(moveIds, -1);
            for (int i = 0; i < n; i++) {
                time[i] = s.time(i);
                Packet<?> p = null;
                try {
                    p = decode(s.data(i));
                } catch (Throwable ignored) {
                }
                byte k = p == null ? K_DROP : classify(p);
                kind[i] = k;
                pk[i] = k == K_DROP ? null : p;
                // The 1.20.1 relative-motion packet carries its entity ID as
                // the first VarInt after the packet ID, but exposes no public
                // getEntityId() method. Read it BEFORE release without mixins.
                if (p instanceof ClientboundMoveEntityPacket) {
                    try {
                        FriendlyByteBuf motionData = new FriendlyByteBuf(Unpooled.wrappedBuffer(s.data(i)));
                        motionData.readVarInt();
                        moveIds[i] = motionData.readVarInt();
                    } catch (RuntimeException ex) {
                        ReplayForge.LOGGER.warn("Malformed relative entity movement at packet {}", i, ex);
                    }
                }
                s.release(i);
                decoded.incrementAndGet();
            }
            mergeRecordedSkinProperties(pk);
            return buildSegments(s, pk, time, kind, moveIds);
        } catch (IOException e) {
            throw new CompletionException(e);
        }
    }

    /**
     * Some recordings contain an early ADD_PLAYER entry without texture properties,
     * followed by a later ADD_PLAYER entry for the same UUID with the recorded skin.
     * Vanilla creates PlayerInfo from the first entry and may keep the online skin
     * resolved from that incomplete profile. Collect the first historical texture
     * property from the entire replay and seed earlier incomplete profiles before
     * any packet reaches ClientPacketListener.
     */
    private static void mergeRecordedSkinProperties(Packet<?>[] packets) {
        Map<UUID, List<Property>> recordedTextures = new HashMap<>();

        for (Packet<?> packet : packets) {
            if (!(packet instanceof ClientboundPlayerInfoUpdatePacket info)
                    || !info.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER)) continue;
            for (ClientboundPlayerInfoUpdatePacket.Entry entry : info.entries()) {
                GameProfile profile = entry.profile();
                if (profile == null) continue;
                var textures = profile.getProperties().get("textures");
                if (!textures.isEmpty()) {
                    recordedTextures.putIfAbsent(profile.getId(), List.copyOf(textures));
                    // Do not rely only on PlayerInfo/SkinManager: Minecraft may already have
                    // cached the current online skin for this UUID before the replay is opened.
                    dev.replayforge.client.PlayerSkins.captureRecordedProfile(profile);
                }
            }
        }

        if (recordedTextures.isEmpty()) {
            ReplayForge.LOGGER.warn("Realisator: no recorded player texture properties were found in this replay; historical skins cannot be restored from its packet stream.");
            return;
        }
        ReplayForge.LOGGER.info("Realisator: found recording-time texture properties for {} player UUID(s)", recordedTextures.size());

        int repaired = 0;
        for (Packet<?> packet : packets) {
            if (!(packet instanceof ClientboundPlayerInfoUpdatePacket info)
                    || !info.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER)) continue;
            for (ClientboundPlayerInfoUpdatePacket.Entry entry : info.entries()) {
                GameProfile profile = entry.profile();
                if (profile == null) continue;
                if (RecordedSkinProfiles.mergeIfMissing(
                        profile.getId(), profile.getProperties().get("textures"), recordedTextures)) {
                    repaired++;
                }
            }
        }

        if (repaired > 0) {
            ReplayForge.LOGGER.info("Realisator: restored recorded skin properties in {} early player profile(s)", repaired);
        }
    }

    private static Prepared buildSegments(ReplaySession s, Packet<?>[] pk, long[] time, byte[] kind, int[] moveIds) {
        int n = pk.length;
        Prepared pr = new Prepared();
        pr.session = s;
        pr.pk = pk;
        pr.time = time;
        pr.kind = kind;
        pr.moveIds = moveIds;
        // The local player's movement is stored as absolute teleport packets.
        // This track does not replace network packets: only the exported image
        // samples its smoothly interpolated positions.
        List<RecordedEntityMotion.Sample> selfSamples = new ArrayList<>();
        int selfId = s.meta.selfId;
        for (int i = 0; i < n; i++) {
            if (pk[i] instanceof ClientboundTeleportEntityPacket tp && tp.getId() == selfId) {
                selfSamples.add(new RecordedEntityMotion.Sample(time[i],
                        tp.getX(), tp.getY(), tp.getZ(),
                        tp.getyRot() * (360f / 256f), tp.getxRot() * (360f / 256f)));
            }
        }
        if (selfSamples.size() >= 2) {
            pr.selfMotion = new RecordedEntityMotion.Track(selfSamples);
            ReplayForge.LOGGER.info("Recorded self motion: {} samples, {} short timestamp intervals ({} samples retimed)",
                    pr.selfMotion.sampleCount(), pr.selfMotion.correctedBursts(), pr.selfMotion.redistributedSamples());
        }
        List<Integer> starts = new ArrayList<>();
        for (int i = 0; i < n; i++) if (kind[i] == K_SEG) starts.add(i);
        if (starts.isEmpty() || !(pk[starts.get(0)] instanceof ClientboundLoginPacket)) {
            throw new IllegalStateException("This replay has no login packet");
        }
        for (int si = 0; si < starts.size(); si++) {
            Seg g = new Seg();
            g.start = starts.get(si);
            int end = si + 1 < starts.size() ? starts.get(si + 1) : n;
            g.startTime = time[g.start];
            IntArrayList load = new IntArrayList(), once = new IntArrayList(), tl = new IntArrayList();
            int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
            for (int i = g.start + 1; i < end; i++) {
                switch (kind[i]) {
                    case K_LOAD -> {
                        load.add(i);
                        if (pk[i] instanceof ClientboundLevelChunkWithLightPacket c) {
                            minX = Math.min(minX, c.getX());
                            maxX = Math.max(maxX, c.getX());
                            minZ = Math.min(minZ, c.getZ());
                            maxZ = Math.max(maxZ, c.getZ());
                        }
                    }
                    case K_ONCE -> once.add(i);
                    case K_BLOCK -> {
                        tl.add(i);
                        g.blockCount++;
                    }
                    case K_ENTITY, K_EFFECT -> tl.add(i);
                    default -> { }
                }
            }
            // Build independent rendering paths for EVERY moving recorded
            // entity, from spawn + relative deltas + absolute teleports. The
            // offline simulation still processes the original packets.
            RecordedMotionBuilder motionBuilder = new RecordedMotionBuilder();
            for (int i = g.start + 1; i < end; i++) {
                Packet<?> packet = pk[i];
                if (packet instanceof ClientboundAddPlayerPacket ap) {
                    motionBuilder.spawn(ap.getEntityId(), time[i],
                            ap.getX(), ap.getY(), ap.getZ(),
                            byteAngle(ap.getyRot()), byteAngle(ap.getxRot()));
                } else if (packet instanceof ClientboundAddEntityPacket ae) {
                    motionBuilder.spawn(ae.getId(), time[i],
                            ae.getX(), ae.getY(), ae.getZ(), ae.getYRot(), ae.getXRot());
                } else if (packet instanceof ClientboundTeleportEntityPacket tp) {
                    motionBuilder.teleport(tp.getId(), time[i],
                            tp.getX(), tp.getY(), tp.getZ(),
                            byteAngle(tp.getyRot()), byteAngle(tp.getxRot()));
                } else if (packet instanceof ClientboundMoveEntityPacket mp && moveIds[i] != -1) {
                    motionBuilder.move(moveIds[i], time[i], mp.hasPosition(),
                            mp.getXa(), mp.getYa(), mp.getZa(), mp.hasRotation(),
                            byteAngle(mp.getyRot()), byteAngle(mp.getxRot()));
                } else if (packet instanceof ClientboundRemoveEntitiesPacket rm) {
                    for (int id : rm.getEntityIds()) motionBuilder.remove(id);
                }
            }
            g.motions = motionBuilder.build();
            // The local player's synthetic teleport stream uses the dedicated
            // 0.5.4.6 correction, so keep it instead of any duplicate track.
            if (pr.selfMotion != null && g.motions.containsKey(s.meta.selfId)) {
                g.motions = new HashMap<>(g.motions);
                g.motions.put(s.meta.selfId, pr.selfMotion);
            }
            ReplayForge.LOGGER.info("Realisator: {} moving entity tracks in replay segment {}", g.motions.size(), si);
            g.load = load.toIntArray();
            g.once = once.toIntArray();
            g.tl = tl.toIntArray();
            g.tlTime = new long[g.tl.length];
            for (int k = 0; k < g.tl.length; k++) g.tlTime[k] = time[g.tl[k]];
            if (minX == Integer.MAX_VALUE) {
                g.cx = g.cz = 0;
                g.radius = 3;
            } else {
                g.cx = (minX + maxX) / 2;
                g.cz = (minZ + maxZ) / 2;
                g.radius = Math.min(128, Math.max(maxX - minX, maxZ - minZ) / 2 + 3);
            }
            pr.segs.add(g);
        }
        long last = n == 0 ? 0 : time[n - 1];
        pr.duration = Math.max(s.duration(), last);
        return pr;
    }

    private static Packet<?> decode(byte[] data) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(data));
        int id = buf.readVarInt();
        Packet<?> p = ConnectionProtocol.PLAY.createPacket(PacketFlow.CLIENTBOUND, id, buf);
        if (p instanceof ClientboundLoginPacket) {
            // Le premier champ de ce paquet est l'identifiant d'entité du joueur : on le remplace par celui de la caméra.
            byte[] copy = data.clone();
            int off = varIntSize(id);
            copy[off] = (byte) (CAMERA_ID >>> 24);
            copy[off + 1] = (byte) (CAMERA_ID >>> 16);
            copy[off + 2] = (byte) (CAMERA_ID >>> 8);
            copy[off + 3] = (byte) CAMERA_ID;
            FriendlyByteBuf b2 = new FriendlyByteBuf(Unpooled.wrappedBuffer(copy));
            b2.readVarInt();
            p = ConnectionProtocol.PLAY.createPacket(PacketFlow.CLIENTBOUND, id, b2);
        }
        return p;
    }

    private static float byteAngle(byte value) { return value * (360f / 256f); }

    private static int varIntSize(int v) {
        int n = 1;
        while ((v & ~0x7F) != 0) {
            v >>>= 7;
            n++;
        }
        return n;
    }

    // ---------------------------------------------------------------- classement des paquets

    private static byte classify(Packet<?> p) {
        // These are Netty bundle framing markers, not packets to deliver to a
        // ClientGamePacketListener. Old recordings may already contain them.
        if (p instanceof BundleDelimiterPacket) return K_DROP;
        if (p instanceof ClientboundLoginPacket || p instanceof ClientboundRespawnPacket) return K_SEG;
        if (filtered(p) || p instanceof ClientboundForgetLevelChunkPacket
                || p instanceof ClientboundSetChunkCacheCenterPacket || p instanceof ClientboundSetChunkCacheRadiusPacket) {
            return K_DROP;
        }
        if (p instanceof ClientboundLevelChunkWithLightPacket) return K_LOAD;
        if (p instanceof ClientboundBlockUpdatePacket || p instanceof ClientboundSectionBlocksUpdatePacket) return K_BLOCK;
        if (isEffect(p)) return K_EFFECT;
        if (isEntity(p)) return K_ENTITY;
        return K_ONCE;
    }

    /** Sons, particules, messages et animations ponctuelles : ignorés lors des sauts. */
    private static boolean isEffect(Packet<?> p) {
        return p instanceof ClientboundSoundPacket || p instanceof ClientboundSoundEntityPacket
                || p instanceof ClientboundStopSoundPacket || p instanceof ClientboundLevelParticlesPacket
                || p instanceof ClientboundLevelEventPacket || p instanceof ClientboundSystemChatPacket
                || p instanceof ClientboundPlayerChatPacket || p instanceof ClientboundDisguisedChatPacket
                || p instanceof ClientboundSetTitleTextPacket || p instanceof ClientboundSetSubtitleTextPacket
                || p instanceof ClientboundSetTitlesAnimationPacket || p instanceof ClientboundClearTitlesPacket
                || p instanceof ClientboundSetActionBarTextPacket || p instanceof ClientboundExplodePacket
                || p instanceof ClientboundAwardStatsPacket || p instanceof ClientboundUpdateAdvancementsPacket
                || p instanceof ClientboundBossEventPacket || p instanceof ClientboundKeepAlivePacket
                || p instanceof ClientboundPingPacket || p instanceof ClientboundBlockDestructionPacket
                || p instanceof ClientboundBlockEventPacket || p instanceof ClientboundHurtAnimationPacket
                || p instanceof ClientboundDamageEventPacket || p instanceof ClientboundTakeItemEntityPacket;
    }

    /** État dépendant du temps, petit et rejoué en entier lors d'un retour en arrière. */
    private static boolean isEntity(Packet<?> p) {
        return p instanceof ClientboundAddEntityPacket || p instanceof ClientboundAddPlayerPacket
                || p instanceof ClientboundAddExperienceOrbPacket || p instanceof ClientboundRemoveEntitiesPacket
                || p instanceof ClientboundMoveEntityPacket || p instanceof ClientboundRotateHeadPacket
                || p instanceof ClientboundTeleportEntityPacket || p instanceof ClientboundSetEntityDataPacket
                || p instanceof ClientboundSetEntityMotionPacket || p instanceof ClientboundSetEquipmentPacket
                || p instanceof ClientboundUpdateAttributesPacket || p instanceof ClientboundUpdateMobEffectPacket
                || p instanceof ClientboundRemoveMobEffectPacket || p instanceof ClientboundSetPassengersPacket
                || p instanceof ClientboundSetEntityLinkPacket || p instanceof ClientboundEntityEventPacket
                || p instanceof ClientboundAnimatePacket || p instanceof ClientboundPlayerInfoUpdatePacket
                || p instanceof ClientboundPlayerInfoRemovePacket || p instanceof ClientboundSetTimePacket
                || p instanceof ClientboundGameEventPacket;
    }

    /** Paquets qui agiraient sur le joueur local alors qu'il sert maintenant de caméra. */
    private static boolean filtered(Packet<?> p) {
        return p instanceof ClientboundPlayerPositionPacket
                || p instanceof ClientboundPlayerAbilitiesPacket
                || p instanceof ClientboundSetCarriedItemPacket
                || p instanceof ClientboundSetExperiencePacket
                || p instanceof ClientboundSetHealthPacket
                || p instanceof ClientboundPlayerCombatKillPacket
                || p instanceof ClientboundOpenScreenPacket
                || p instanceof ClientboundContainerSetContentPacket
                || p instanceof ClientboundContainerSetSlotPacket
                || p instanceof ClientboundContainerSetDataPacket
                || p instanceof ClientboundContainerClosePacket
                || p instanceof ClientboundDisconnectPacket
                || p instanceof ClientboundResourcePackPacket
                || p instanceof ClientboundCustomPayloadPacket
                || (p instanceof ClientboundGameEventPacket g && g.getEvent() == ClientboundGameEventPacket.CHANGE_GAME_MODE);
    }

    // ---------------------------------------------------------------- boucle de chargement et de lecture

    /** Appelé à chaque image avec un budget de temps : fait avancer le chargement ou le rattrapage du temps cible. */
    public static void pump(Minecraft mc, long budgetNanos) {
        pump(mc, budgetNanos, false);
    }

    private static void pump(Minecraft mc, long budget, boolean sync) {
        // Le paquet Login appelle Minecraft.updateLevel(), qui peut lancer des RenderTick imbriqués.
        // Tant que cette invocation n'est pas terminée, tout nouvel appel doit être ignoré.
        if (!active || pumping) return;
        pumping = true;
        try {
            pumpInternal(mc, budget, sync);
        } finally {
            pumping = false;
        }
    }

    private static void pumpInternal(Minecraft mc, long budget, boolean sync) {
        long deadline = budget == Long.MAX_VALUE ? Long.MAX_VALUE : System.nanoTime() + budget;
        while (active) {
            Phase before = phase;
            switch (phase) {
                case DECODING -> {
                    if (sync) {
                        try {
                            future.join();
                        } catch (Exception ignored) {
                        }
                    }
                    if (future != null && future.isDone()) onDecoded(mc, sync);
                }
                case PRELOAD -> preload(mc, deadline);
                case UNDO -> undoSlice(mc, deadline);
                case READY -> {
                    stepReady(mc, deadline, sync);
                    if (phase == Phase.READY) return;
                }
                default -> {
                    return;
                }
            }
            if (phase == before) return;                       // en attente ou budget épuisé
            if (!sync && System.nanoTime() >= deadline) return;
        }
    }

    private static void onDecoded(Minecraft mc, boolean sync) {
        try {
            prep = future.get();
        } catch (Exception e) {
            Throwable c = e.getCause() != null ? e.getCause() : e;
            ReplayForge.LOGGER.error("Could not read replay", c);
            mc.gui.getChat().addMessage(Component.translatable("gui.realisator.open_failed", String.valueOf(c.getMessage())));
            close();
            mc.setScreen(new TitleScreen());
            return;
        }
        prepareBlockRemapping();
        prepareItemRemapping();
        startSegmentLoad(mc, segmentAt(targetTime), sync);
    }

    private static void prepareBlockRemapping() {
        recordedStateIds = null;
        remapBlockStates = false;
        if (prep == null || prep.session.meta.blockStatePalette == null
                || prep.session.meta.blockStatePalette.isEmpty()) {
            ReplayForge.LOGGER.warn("This is an old replay without a block-state palette; modded block IDs cannot be safely remapped.");
            return;
        }
        List<String> names = prep.session.meta.blockStatePalette;
        BlockState[] mapped = new BlockState[names.size()];
        int changed = 0, missing = 0;
        for (int i = 0; i < names.size(); i++) {
            mapped[i] = dev.replayforge.format.RegistryPalette.parse(names.get(i));
            if (mapped[i] == null) { missing++; continue; }
            BlockState local = net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY.byId(i);
            if (local != mapped[i]) changed++;
        }
        if (changed > 0 && missing > 0) {
            ReplayForge.LOGGER.warn("{} block states differ; {} modded states are missing locally. Install the recording's original mods for complete playback.", changed, missing);
        }
        recordedStateIds = mapped;
        remapBlockStates = changed > 0;
        if (remapBlockStates) ReplayForge.LOGGER.info("Remapping {} block states by their saved registry names", changed);
    }

    private static void prepareItemRemapping() {
        remapItems = false;
        recordedItemIds = null;
        if (prep == null || prep.session.meta.itemPalette == null || prep.session.meta.itemPalette.isEmpty()) return;
        List<String> names = prep.session.meta.itemPalette;
        Item[] map = new Item[names.size()];
        int changed = 0, missing = 0;
        for (int i = 0; i < names.size(); i++) {
            ResourceLocation key = ResourceLocation.tryParse(names.get(i));
            if (key == null || !ForgeRegistries.ITEMS.containsKey(key)) { missing++; continue; }
            map[i] = ForgeRegistries.ITEMS.getValue(key);
            if (map[i] != BuiltInRegistries.ITEM.byId(i)) changed++;
        }
        recordedItemIds = map;
        remapItems = changed > 0;
        if (remapItems) ReplayForge.LOGGER.info("Remapping {} recorded item IDs; {} items unavailable", changed, missing);
    }

    private static ItemStack remapItem(ItemStack old) {
        if (!remapItems || old == null || old.isEmpty()) return old;
        Item[] map = recordedItemIds;
        int id = BuiltInRegistries.ITEM.getId(old.getItem());
        if (map == null || id < 0 || id >= map.length || map[id] == null) return old;
        Item corrected = map[id];
        if (corrected == old.getItem()) return old;
        ItemStack result = new ItemStack(corrected, old.getCount());
        if (old.hasTag()) result.setTag(old.getTag().copy());
        return result;
    }

    private static Packet<?> remapItemPacket(Packet<?> p) {
        if (!remapItems) return p;
        if (p instanceof ClientboundContainerSetSlotPacket slot) {
            return new ClientboundContainerSetSlotPacket(slot.getContainerId(), slot.getStateId(),
                    slot.getSlot(), remapItem(slot.getItem()));
        }
        if (p instanceof ClientboundContainerSetContentPacket content) {
            NonNullList<ItemStack> stacks = NonNullList.withSize(content.getItems().size(), ItemStack.EMPTY);
            for (int i = 0; i < stacks.size(); i++) stacks.set(i, remapItem(content.getItems().get(i)));
            return new ClientboundContainerSetContentPacket(content.getContainerId(), content.getStateId(),
                    stacks, remapItem(content.getCarriedItem()));
        }
        if (p instanceof ClientboundSetEquipmentPacket equipment) {
            List<Pair<EquipmentSlot, ItemStack>> slots = new ArrayList<>();
            for (Pair<EquipmentSlot, ItemStack> pair : equipment.getSlots())
                slots.add(Pair.of(pair.getFirst(), remapItem(pair.getSecond())));
            return new ClientboundSetEquipmentPacket(equipment.getEntity(), slots);
        }
        return p;
    }

    private static BlockState mapRecordedState(BlockState raw) {
        BlockState[] map = recordedStateIds;
        if (!remapBlockStates || map == null || raw == null) return raw;
        int id = net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY.getId(raw);
        return id >= 0 && id < map.length
                ? (map[id] == null ? net.minecraft.world.level.block.Blocks.AIR.defaultBlockState() : map[id]) : raw;
    }

    /** Vanilla chunk data uses raw global palette indexes; correct each section after decoding. */
    private static void remapLoadedChunk(ClientLevel lvl, ClientboundLevelChunkWithLightPacket packet) {
        if (!remapBlockStates) return;
        var chunk = lvl.getChunkSource().getChunkNow(packet.getX(), packet.getZ());
        if (chunk == null) return;
        for (var section : chunk.getSections()) {
            if (section == null || section.hasOnlyAir()) continue;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                BlockState state = section.getBlockState(x, y, z);
                BlockState mapped = mapRecordedState(state);
                if (state != mapped) section.setBlockState(x, y, z, mapped, false);
            }
        }
    }

    private static int segmentAt(long t) {
        for (int i = prep.segs.size() - 1; i > 0; i--) if (prep.segs.get(i).startTime <= t) return i;
        return 0;
    }

    /** Recrée le monde du segment demandé et lance son préchargement. */
    private static void startSegmentLoad(Minecraft mc, int seg, boolean sync) {
        restarting = true;
        missingLevelSinceNanos = 0L;
        boolean loadScheduled = false;
        try {
            disconnect(mc);
            if (channel != null) channel.close();
            build(mc);
            applyPacket(prep.pk[prep.segs.get(0).start]);
            for (int s = 1; s <= seg; s++) applyPacket(prep.pk[prep.segs.get(s).start]);

            Seg sg = prep.segs.get(seg);
            sg.undo = new ArrayList<>();
            // Le cache de chunks vanilla ne garde que ceux proches du joueur : on l'agrandit pour tout contenir.
            applyPacket(new ClientboundSetChunkCacheRadiusPacket(sg.radius));
            applyPacket(new ClientboundSetChunkCacheCenterPacket(sg.cx, sg.cz));
            segIdx = seg;
            preSub = 0;
            preStep = 0;
            preDone = 0;
            preTotal = sg.load.length + sg.once.length + sg.blockCount;
            appliedTl = blockFrontier = undoApplied = 0;
            lastPlayer = null;
            if (pendingPose == null) pendingPose = lastPose;
            phase = Phase.PRELOAD;
            showScreenOnReady = !sync;
            loadScheduled = true;
            ReplayForge.LOGGER.info(
                    "Loading replay segment {}/{} at {} ms ({} chunks, {} timeline packets)",
                    seg + 1, prep.segs.size(), sg.startTime, sg.load.length, sg.tl.length);
            if (!sync) mc.setScreen(new ReplayLoadingScreen());
        } finally {
            // Keep the logout guard active through PRELOAD and UNDO. Client
            // logout events can be delivered after clearLevel() has returned.
            if (!loadScheduled) restarting = false;
        }
    }

    /**
     * A failed Login/Respawn packet can leave the synthetic client without a level.
     * Do not silently spin forever at the loading screen in that case.
     */
    private static boolean requireReplayLevel(Minecraft mc, String stage) {
        if (mc.level != null) {
            missingLevelSinceNanos = 0L;
            return true;
        }

        long now = System.nanoTime();
        if (missingLevelSinceNanos == 0L) missingLevelSinceNanos = now;
        if (now - missingLevelSinceNanos >= 5_000_000_000L) {
            ReplayForge.LOGGER.error(
                    "Replay segment {} stalled during {}: no ClientLevel after 5 seconds (target={} ms, phase={})",
                    segIdx + 1, stage, targetTime, phase);
            mc.gui.getChat().addMessage(Component.literal(
                    "Realisator: replay segment failed to load (client world missing). See latest.log."));
            close();
            mc.setScreen(new TitleScreen());
        }
        return false;
    }

    private static void build(Minecraft mc) {
        conn = new Connection(PacketFlow.CLIENTBOUND);
        channel = new EmbeddedChannel(new DiscardOutbound(), conn);
        // UUID distinct : sinon le joueur enregistré (même UUID que vous) est rejeté comme doublon et reste invisible.
        GameProfile gp = new GameProfile(UUID.randomUUID(), mc.getUser().getName());
        listener = new ClientPacketListener(mc, new TitleScreen(), conn, null, gp,
                mc.getTelemetryManager().createWorldSessionManager(false, null, null));
        conn.setListener(listener);
    }

    /** Ignore tout ce que le client « envoie au serveur » pendant un replay. */
    private static final class DiscardOutbound extends ChannelOutboundHandlerAdapter {
        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
            // Le replay n'a pas de serveur pour valider les choix du menu Créatif.
            // Synchroniser les objets sélectionnés directement avec l'inventaire local.
            if (msg instanceof ServerboundSetCreativeModeSlotPacket creativeSlot) {
                Minecraft mc = Minecraft.getInstance();
                if (mc.player != null && mc.gameMode != null
                        && mc.gameMode.getPlayerMode() == GameType.CREATIVE) {
                    int slot = creativeSlot.getSlotNum();
                    int inv = slot >= 36 && slot < 45 ? slot - 36 : slot;
                    if (inv >= 0 && inv < mc.player.getInventory().getContainerSize()) {
                        mc.player.getInventory().setItem(inv, creativeSlot.getItem().copy());
                    }
                }
            }
            // Vanilla F3+F4 sends a /gamemode command; the replay has no server to process it.
            if (msg instanceof ServerboundChatCommandPacket cmd && cmd.command().startsWith("gamemode ")) {
                String mode = cmd.command().substring("gamemode ".length()).split(" ")[0];
                Minecraft.getInstance().execute(() -> {
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.gameMode == null) return;
                    if (mode.equals("creative")) switchLocalMode(mc, GameType.CREATIVE);
                    else if (mode.equals("spectator")) switchLocalMode(mc, GameType.SPECTATOR);
                    else if (mode.equals("survival")) switchLocalMode(mc, GameType.SURVIVAL);
                    else if (mode.equals("adventure")) switchLocalMode(mc, GameType.ADVENTURE);
                });
            }
            ReferenceCountUtil.release(msg);
            promise.setSuccess();
        }
    }

    private static void preload(Minecraft mc, long deadline) {
        Seg sg = prep.segs.get(segIdx);
        ClientLevel lvl = mc.level;
        if (lvl == null) {
            requireReplayLevel(mc, "preload");
            return;
        }
        missingLevelSinceNanos = 0L;
        int guard = 0;
        while (phase == Phase.PRELOAD) {
            if (preSub == 0) {
                if (preStep >= sg.load.length) {
                    preSub = 1;
                    preStep = 0;
                    continue;
                }
                applyPacket(prep.pk[sg.load[preStep++]]);
                preDone++;
            } else if (preSub == 1) {
                if (preStep >= sg.once.length) {
                    preSub = 2;
                    preStep = 0;
                    continue;
                }
                applyPacket(prep.pk[sg.once[preStep++]]);
                preDone++;
            } else {
                if (preStep >= sg.tl.length) {
                    blockFrontier = sg.tl.length;
                    undoApplied = sg.undo.size();
                    phase = Phase.UNDO;
                    break;
                }
                int k = preStep++;
                int i = sg.tl[k];
                if (prep.kind[i] == K_BLOCK) {
                    recordUndo(lvl, prep.pk[i], k, sg.undo);
                    applyPacket(prep.pk[i]);
                    preDone++;
                }
            }
            if ((++guard & 7) == 0 && System.nanoTime() >= deadline) break;
        }
    }

    /** Mémorise l'état actuel des blocs que le paquet va modifier (seulement dans les chunks chargés). */
    private static void recordUndo(ClientLevel lvl, Packet<?> p, int tl, List<Undo> out) {
        if (p instanceof ClientboundBlockUpdatePacket b) {
            addUndo(lvl, b.getPos(), tl, out);
        } else if (p instanceof ClientboundSectionBlocksUpdatePacket s) {
            s.runUpdates((pos, state) -> addUndo(lvl, pos.immutable(), tl, out));
        }
    }

    private static void addUndo(ClientLevel lvl, BlockPos pos, int tl, List<Undo> out) {
        if (lvl.getChunkSource().hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) {
            out.add(new Undo(tl, pos, lvl.getBlockState(pos)));
        }
    }

    private static void undoSlice(Minecraft mc, long deadline) {
        Seg sg = prep.segs.get(segIdx);
        ClientLevel lvl = mc.level;
        if (lvl == null) {
            requireReplayLevel(mc, "undo");
            return;
        }
        missingLevelSinceNanos = 0L;
        while (undoApplied > 0) {
            Undo u = sg.undo.get(--undoApplied);
            lvl.setServerVerifiedBlockState(u.pos(), u.old(), 19);
            if ((undoApplied & 63) == 0 && System.nanoTime() >= deadline) return;
        }
        blockFrontier = 0;
        appliedTl = 0;
        // The sidecar was read before the replay duration was available.
        // Validate its pink export-range markers now, before the editor draws them.
        long replayDuration = prep == null ? 0L : prep.duration;
        long savedIn = Timeline.inPoint, savedOut = Timeline.outPoint;
        if (Timeline.clampRangeToDuration(replayDuration)) {
            ReplayForge.LOGGER.warn("Repaired saved export range {}..{} ms for replay duration {} ms",
                    savedIn, savedOut, replayDuration);
        }
        phase = Phase.READY;
        restarting = false;
        missingLevelSinceNanos = 0L;
        ReplayForge.LOGGER.info("Replay segment {} is ready at {} ms", segIdx + 1, targetTime);
        if (showScreenOnReady) {
            Screen s = firstReady ? new EditorScreen() : EditorScreen.restorable();
            mc.setScreen(s);
        }
        firstReady = false;
    }

    private static void stepReady(Minecraft mc, long deadline, boolean sync) {
        if (mc.level == null) return;
        long tgt = targetTime;
        int wantSeg = segmentAt(tgt);
        if (wantSeg != segIdx) {
            startSegmentLoad(mc, wantSeg, sync);
            return;
        }
        Seg sg = prep.segs.get(segIdx);
        int tgtTl = upperBound(sg.tlTime, tgt);
        if (tgtTl < appliedTl) rewind(mc, sg, tgtTl);
        long effectCutoff = tgt - 250;
        int n = 0;
        while (appliedTl < tgtTl) {
            applyTl(sg, appliedTl++, effectCutoff);
            if ((++n & 31) == 0 && System.nanoTime() >= deadline) break;
        }
        ensureCamera(mc);
    }

    /** Nombre d'éléments de arr (triée) inférieurs ou égaux à t. */
    private static int upperBound(long[] arr, long t) {
        int lo = 0, hi = arr.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (arr[mid] <= t) lo = mid + 1; else hi = mid;
        }
        return lo;
    }

    /** Retour en arrière : annule les changements de blocs, retire les entités et rejoue les paquets d'entités. */
    private static void rewind(Minecraft mc, Seg sg, int tgtTl) {
        ClientLevel lvl = mc.level;
        while (undoApplied > 0 && sg.undo.get(undoApplied - 1).tl() >= tgtTl) {
            Undo u = sg.undo.get(--undoApplied);
            lvl.setServerVerifiedBlockState(u.pos(), u.old(), 19);
        }
        blockFrontier = Math.min(blockFrontier, tgtTl);
        List<Integer> ids = new ArrayList<>();
        for (Entity e : lvl.entitiesForRendering()) if (e.getId() != CAMERA_ID) ids.add(e.getId());
        for (int id : ids) lvl.removeEntity(id, Entity.RemovalReason.DISCARDED);
        appliedTl = 0;
    }

    private static void applyTl(Seg sg, int k, long effectCutoff) {
        int i = sg.tl[k];
        Packet<?> p = prep.pk[i];
        switch (prep.kind[i]) {
            case K_BLOCK -> {
                if (k >= blockFrontier) {          // sinon : déjà reflété dans le monde
                    applyPacket(p);
                    blockFrontier = k + 1;
                    while (undoApplied < sg.undo.size() && sg.undo.get(undoApplied).tl() <= k) undoApplied++;
                }
            }
            case K_EFFECT -> {
                if (prep.time[i] >= effectCutoff) applyPacket(p);
            }
            default -> applyPacket(p);
        }
    }

    private static ClientLevel mcLevel() { return Minecraft.getInstance().level; }

    @SuppressWarnings("unchecked")
    private static void applyPacket(Packet<?> p) {
        // Defensive guard for packets originating from old .mcpr files or
        // direct segment/preload paths. Bundle delimiters must only be handled
        // by the network pipeline; Packet.handle() deliberately asserts.
        if (p == null || listener == null || p instanceof BundleDelimiterPacket) return;
        try {
            if (remapBlockStates && mcLevel() != null && p instanceof ClientboundBlockUpdatePacket bu) {
                mcLevel().setBlock(bu.getPos(), mapRecordedState(bu.getBlockState()), 19);
            } else if (remapBlockStates && mcLevel() != null && p instanceof ClientboundSectionBlocksUpdatePacket bs) {
                bs.runUpdates((pos, state) -> mcLevel().setBlock(pos, mapRecordedState(state), 19));
            } else {
                ((Packet<ClientGamePacketListener>) remapItemPacket(p)).handle(listener);
                if (p instanceof ClientboundLevelChunkWithLightPacket chunk && mcLevel() != null)
                    remapLoadedChunk(mcLevel(), chunk);
            }
            if (!cameraPlaced && prep != null && p instanceof ClientboundAddPlayerPacket ap
                    && ap.getEntityId() == prep.session.meta.selfId) {
                pendingPose = new double[]{ap.getX(), ap.getY(), ap.getZ(), 0, 0};
                cameraPlaced = true;
            }
        } catch (Exception t) {
            if (errors++ < 20) ReplayForge.LOGGER.warn("Replay packet error", t);
        }
    }

    // ---------------------------------------------------------------- temps et lecture

    /** Appelé à chaque tick client. */
    public static void tick(Minecraft mc) {
        if (!active) return;
        if (phase != Phase.READY) {
            if (mc.screen instanceof ReceivingLevelScreen || mc.screen instanceof ProgressScreen) {
                mc.setScreen(new ReplayLoadingScreen());
            }
            return;
        }
        if (mc.screen instanceof ReceivingLevelScreen) mc.setScreen(EditorScreen.restorable());
        if (playing && !(mc.screen instanceof PauseScreen)) {
            long end = duration();
            long next = targetTime + Math.round(50 * speed);
            if (next >= end) {
                next = end;
                playing = false;
            }
            targetTime = next;
        }
        // Bloque l'horloge du monde quand la tête de lecture ne bouge plus.
        if (mc.level == null || playing) {
            pausedDayTime = null;
            pausedDayLevel = null;
        } else {
            if (pausedDayTime == null || pausedDayLevel != mc.level) {
                pausedDayTime = mc.level.getDayTime();
                pausedDayLevel = mc.level;
            }
            mc.level.setDayTime(pausedDayTime);
        }
        ensureCamera(mc);
    }

    /** Avance synchrone jusqu'à t (export vidéo). */
    public static void advanceTo(Minecraft mc, long t) {
        if (!active) return;
        targetTime = Math.max(0L, Math.min(t, duration()));
        pump(mc, Long.MAX_VALUE, true);
        // Les overrides font partie du rendu exporté, pas seulement de l'aperçu.
        dev.replayforge.edit.BlockOverrides.apply(mc);
    }

    public static void seekSync(Minecraft mc, long t) { advanceTo(mc, t); }

    /** Déplace la tête de lecture ; le monde rattrape en arrière-plan sans bloquer l'interface. */
    public static void seek(Minecraft mc, long t) {
        if (!active) return;
        targetTime = Math.max(0L, Math.min(t, duration()));
        pausedDayTime = null;  // réévaluer l'heure après le déplacement de la tête de lecture
        if (!Timeline.keyframes().isEmpty() && Timeline.enabled(0)) {
            previewing = true;      // la caméra suit la trajectoire dès que le temps change
            stopFollow();
        }
    }

    public static void seekRelative(Minecraft mc, long deltaMs) { seek(mc, targetTime + deltaMs); }

    public static void togglePlay() {
        if (!isReady()) return;
        if (playing) {
            playing = false;
            pausedDayTime = null;
            return;
        }
        if (targetTime >= duration()) targetTime = 0;
        playing = true;
        pausedDayTime = null;
        if (!Timeline.keyframes().isEmpty() && Timeline.enabled(0)) {
            previewing = true;
            stopFollow();
        }
    }

    /** Saute au marqueur suivant (next = true) ou précédent, et place la caméra à sa position. */
    public static void seekToMarker(Minecraft mc, boolean next) {
        if (!active) return;
        Marker target = null;
        for (Marker m : markers()) {
            if (next && m.time() > targetTime + 500) {
                target = m;
                break;
            }
            if (!next && m.time() < targetTime - 500) target = m;
        }
        if (target == null) return;
        seek(mc, target.time());
        previewing = false;
        if (mc.player != null) setPose(mc.player, target.x(), target.y(), target.z(), target.yaw(), target.pitch());
    }

    // ---------------------------------------------------------------- caméra

    private static void ensureCamera(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.gameMode == null) return;
        if (p != lastPlayer) {
            lastPlayer = p;
            if (pendingPose == null && lastPose != null) pendingPose = lastPose;
            mc.gameMode.setLocalMode(editorMode);
            editorMode.updatePlayerAbilities(p.getAbilities());
            p.onGameModeChanged(editorMode);
            if (editorMode == GameType.CREATIVE || editorMode == GameType.SPECTATOR)
                p.getAbilities().flying = true;
        }
        if (pendingPose != null) {
            double[] v = pendingPose;
            pendingPose = null;
            setPose(p, v[0], v[1], v[2], (float) v[3], (float) v[4]);
        }
        if (mc.gameMode.getPlayerMode() != editorMode) {
            mc.gameMode.setLocalMode(editorMode);
            editorMode.updatePlayerAbilities(p.getAbilities());
            p.onGameModeChanged(editorMode);
        }
        if (editorMode == GameType.SPECTATOR || editorMode == GameType.CREATIVE)
            p.getAbilities().flying = true;
        lastPose = new double[]{p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot()};
    }

    public static void setPose(LocalPlayer p, double x, double y, double z, float yaw, float pitch) {
        p.setPos(x, y, z);
        p.xo = p.xOld = x;
        p.yo = p.yOld = y;
        p.zo = p.zOld = z;
        p.setYRot(yaw);
        p.setXRot(pitch);
        p.yRotO = yaw;
        p.xRotO = pitch;
    }

    /** Applique une pose de la trajectoire : position, orientation, et surcharges de roll et de FOV. */
    public static void applyPose(Minecraft mc, CameraPath.Pose pose) {
        LocalPlayer p = mc.player;
        if (p == null) return;
        setPose(p, pose.x(), pose.y(), pose.z(), pose.yaw(), pose.pitch());
        roll = pose.roll();
        fovOverride = Fov.clamp(pose.fov(), mc.options.fov().get());
    }

    /** Applique les pistes heure / pluie / brouillard / FOV / roll à l'instant t. Les pistes vides ne changent rien. */
    public static void applyEnv(Minecraft mc, long t) {
        applyEnv(mc, (double) t);
    }

    /** Video exports sample environmental tracks at the exact fractional frame time. */
    public static void applyEnv(Minecraft mc, double t) {
        if (mc.level == null) return;
        Double v = Timeline.sampleScalar(ScalarTrack.TIME, t);
        if (v != null) mc.level.setDayTime(v.longValue());
        v = Timeline.sampleScalar(ScalarTrack.RAIN, t);
        if (v != null) mc.level.setRainLevel((float) Mth.clamp(v, 0.0, 1.0));
        v = Timeline.sampleScalar(ScalarTrack.FOG, t);
        if (v != null) fogEnd = (float) Math.max(8.0, v);
        v = Timeline.sampleScalar(ScalarTrack.FOV, t);
        if (v != null) fovOverride = Fov.clamp(v, fovOverride > 0 ? fovOverride : mc.options.fov().get());
        v = Timeline.sampleScalar(ScalarTrack.ROLL, t);
        if (v != null) roll = (float) v.doubleValue();
    }

    /** Ajoute un keyframe caméra à l'instant courant avec la pose, le roll et le FOV actuels. */
    public static void addCameraKey(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null) return;
        float fov = fovOverride > 0 ? fovOverride : mc.options.fov().get();
        Timeline.add(new Keyframe(targetTime, p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot(), roll, fov, Timeline.current));
        p.displayClientMessage(Component.translatable("gui.realisator.kf_added", Hud.fmt(targetTime)), true);
    }

    // Every entity's render pose is temporarily sampled from its ORIGINAL
    // recorded network motion (not the host game's three-tick lerp target).
    // Nothing is committed to the replay world. Restore even if render fails.
    private static final Map<Entity, EntityRenderSnapshot> exportSnapshots = new IdentityHashMap<>();

    private static final class EntityRenderSnapshot {
        final double x, y, z, xo, yo, zo, xOld, yOld, zOld;
        final float yaw, pitch, yawOld, pitchOld;
        final boolean living;
        final float head, headOld, body, bodyOld, walkSpeedOld, walkSpeed, walkPosition;

        EntityRenderSnapshot(Entity entity) {
            x = entity.getX(); y = entity.getY(); z = entity.getZ();
            xo = entity.xo; yo = entity.yo; zo = entity.zo;
            xOld = entity.xOld; yOld = entity.yOld; zOld = entity.zOld;
            yaw = entity.getYRot(); pitch = entity.getXRot();
            yawOld = entity.yRotO; pitchOld = entity.xRotO;
            living = entity instanceof net.minecraft.world.entity.LivingEntity;
            if (entity instanceof net.minecraft.world.entity.LivingEntity le) {
                head = le.yHeadRot; headOld = le.yHeadRotO;
                body = le.yBodyRot; bodyOld = le.yBodyRotO;
                var walking = (dev.replayforge.mixin.WalkAnimationStateAccess) le.walkAnimation;
                walkSpeedOld = walking.realisator$getOldSpeed();
                walkSpeed = walking.realisator$getSpeed();
                walkPosition = walking.realisator$getPosition();
            } else {
                head = headOld = body = bodyOld = walkSpeedOld = walkSpeed = walkPosition = 0;
            }
        }

        void restore(Entity entity) {
            entity.setPos(x, y, z);
            entity.xo = xo; entity.yo = yo; entity.zo = zo;
            entity.xOld = xOld; entity.yOld = yOld; entity.zOld = zOld;
            entity.setYRot(yaw); entity.setXRot(pitch);
            entity.yRotO = yawOld; entity.xRotO = pitchOld;
            if (living && entity instanceof net.minecraft.world.entity.LivingEntity le) {
                le.yHeadRot = head; le.yHeadRotO = headOld;
                le.yBodyRot = body; le.yBodyRotO = bodyOld;
                var walking = (dev.replayforge.mixin.WalkAnimationStateAccess) le.walkAnimation;
                walking.realisator$setOldSpeed(walkSpeedOld);
                walking.realisator$setSpeed(walkSpeed);
                walking.realisator$setPosition(walkPosition);
            }
        }
    }

    public static void beginExportEntityMotion(Minecraft mc, double frameTimeMs) {
        endExportEntityMotion();
        if (prep == null || mc.level == null || segIdx < 0 || segIdx >= prep.segs.size()) return;
        var tracks = prep.segs.get(segIdx).motions;
        for (var entry : tracks.entrySet()) {
            Entity entity = mc.level.getEntity(entry.getKey());
            if (entity == null || entity == mc.getCameraEntity() || entity.isRemoved()) continue;
            RecordedEntityMotion.Track track = entry.getValue();
            if (!track.contains(frameTimeMs)) continue;
            int smooth = dev.replayforge.export.ExportSettings.current().entitySmoothing;
            var pose = track.sampleSmoothed(frameTimeMs, smooth);
            // Exclude invalid poses rather than corrupting the render state.
            if (!Double.isFinite(pose.x()) || !Double.isFinite(pose.y()) || !Double.isFinite(pose.z())) continue;
            exportSnapshots.put(entity, new EntityRenderSnapshot(entity));
            entity.setPos(pose.x(), pose.y(), pose.z());
            entity.xo = entity.xOld = pose.x();
            entity.yo = entity.yOld = pose.y();
            entity.zo = entity.zOld = pose.z();
            entity.setYRot(pose.yaw()); entity.setXRot(pose.pitch());
            entity.yRotO = pose.yaw(); entity.xRotO = pose.pitch();
            if (entity instanceof net.minecraft.world.entity.LivingEntity le) {
                le.yHeadRot = le.yHeadRotO = pose.yaw();
                le.yBodyRot = le.yBodyRotO = pose.yaw();
                // Vanilla walkAnimation is advanced by discrete Minecraft
                // client ticks and packet catch-up bursts. Its limb phase can
                // therefore still jump even when the body position is smooth.
                // Reconstruct a continuous *render-only* phase from the actual
                // horizontal path length, retaining vanilla's ~4 units/block.
                var walking = (dev.replayforge.mixin.WalkAnimationStateAccess) le.walkAnimation;
                double phase = track.walkPhase(frameTimeMs, smooth);
                float speed = track.walkSpeed(frameTimeMs, smooth);
                walking.realisator$setOldSpeed(speed);
                walking.realisator$setSpeed(speed);
                // WalkAnimationState.position(partial) subtracts
                // speed*(1-partial). Compensate for it here, otherwise a
                // sawtooth reappears exactly every 3 frames at 60 FPS.
                walking.realisator$setPosition((float) phase + speed * (1.0f - dev.replayforge.export.Exporter.renderPartialTick()));
            }
        }
    }

    public static void endExportEntityMotion() {
        if (exportSnapshots.isEmpty()) return;
        try {
            for (var entry : exportSnapshots.entrySet()) {
                entry.getValue().restore(entry.getKey());
            }
        } finally {
            exportSnapshots.clear();
        }
    }

    /** Appelé à chaque image : trajectoire des keyframes si elle est active, sinon suivi de joueur. */
    public static void previewPose(Minecraft mc, float partialTick) {
        if (!isReady() || mc.player == null) return;
        if (previewing) {
            long t = targetTime + (playing ? Math.round(partialTick * 50 * speed) : 0);
            CameraPath.Pose pose = Timeline.enabled(0) ? CameraPath.sample(Timeline.keyframes(), t) : null;
            if (pose != null) applyPose(mc, pose);
            applyEnv(mc, t);
        } else {
            followTick(mc, partialTick);
        }
    }

    // ---------------------------------------------------------------- suivi de joueur

    public static void follow(Minecraft mc, Player target) {
        if (mc.player == null) return;
        followUuid = target.getUUID();
        followFirstPerson = false;
        followOffset = mc.player.position().subtract(target.position());
        followLast = null;
    }

    /** Vue strictement depuis les yeux du joueur sélectionné (compatible keyframes caméra). */
    public static Player spectatedPlayer(Minecraft mc) {
        return followFirstPerson && mc.level != null && followUuid != null
                ? mc.level.getPlayerByUUID(followUuid) : null;
    }

    /** Mode local à un replay : F3+F4 vanilla envoie sinon une commande à un serveur absent. */
    public static void switchLocalMode(Minecraft mc, GameType mode) {
        if (!isReady() || mc.gameMode == null || mc.player == null || mode == null) return;

        if (mode == GameType.CREATIVE) {
            playing = false;
            previewing = false;
            stopFollow();
        }

        // This is a local replay mode only. Do not call LocalPlayer.onGameModeChanged:
        // the replay's ClientPacketListener is synthetic and that vanilla callback
        // is not required to update the local interaction manager or abilities.
        editorMode = mode;
        mc.gameMode.setLocalMode(mode);
        mode.updatePlayerAbilities(mc.player.getAbilities());

        if (mode == GameType.SPECTATOR) {
            mc.player.getAbilities().flying = true;
        } else if (mode == GameType.CREATIVE) {
            mc.player.getAbilities().flying = true;
            mc.player.getAbilities().mayfly = true;
            mc.player.getAbilities().mayBuild = true;
            mc.player.getAbilities().instabuild = true;
        }

        if (mode == GameType.CREATIVE) {
            mc.execute(() -> {
                if (isCreativeEditing()) mc.setScreen(null);
            });
        } else if (mode == GameType.SPECTATOR) {
            mc.execute(() -> {
                if (isReady() && mc.screen == null && EditorScreen.restorable() != null)
                    mc.setScreen(EditorScreen.restorable());
            });
        }
    }

    public static void spectate(Minecraft mc, Player target) {
        if (mc.player == null) return;
        followUuid = target.getUUID();
        followFirstPerson = true;
        followOffset = Vec3.ZERO;
        followLast = null;
        previewing = false;
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.setCameraEntity(target);
        if (mc.screen instanceof EditorScreen editor) editor.onPlayerSpectate();
    }

    public static void stopFollow() {
        // Ne jamais conserver la caméra Minecraft attachée à un acteur du replay.
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.getCameraEntity() != mc.player) mc.setCameraEntity(mc.player);
        followUuid = null;
        followFirstPerson = false;
        followOffset = Vec3.ZERO;
        followLast = null;
    }

    private static void followTick(Minecraft mc, float partial) {
        if (followUuid == null || mc.level == null) return;
        Player target = mc.level.getPlayerByUUID(followUuid);
        LocalPlayer cam = mc.player;
        if (target == null || cam == null) {
            if (followFirstPerson) stopFollow();
            return;
        }
        if (followFirstPerson) {
            // Utiliser vraiment l'entité cible en tant que caméra : son eyeHeight,
            // yaw et pitch sont interpolés par Camera.setup() de Minecraft.
            // Déplacer notre LocalPlayer à l'intérieur de sa tête provoquait la
            // vue 'dans la tête' et des désaccords avec l'interpolation native.
            if (mc.getCameraEntity() != target) mc.setCameraEntity(target);
            if (mc.options.getCameraType() != CameraType.FIRST_PERSON)
                mc.options.setCameraType(CameraType.FIRST_PERSON);
            return;
        }
        if (mc.getCameraEntity() != cam) mc.setCameraEntity(cam);
        // Les déplacements manuels de la caméra modifient le décalage au lieu d'être écrasés.
        if (followLast != null) followOffset = followOffset.add(cam.position().subtract(followLast));
        Vec3 want = target.getPosition(partial).add(followOffset);
        setPose(cam, want.x, want.y, want.z, cam.getYRot(), cam.getXRot());
        followLast = want;
    }
}
