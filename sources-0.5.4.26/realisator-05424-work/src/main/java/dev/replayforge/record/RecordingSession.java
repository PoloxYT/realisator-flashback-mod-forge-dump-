package dev.replayforge.record;

import com.google.gson.Gson;
import dev.replayforge.format.Marker;
import dev.replayforge.format.McprIO;
import dev.replayforge.format.ReplayMetadata;
import dev.replayforge.format.InventorySnapshot;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import io.netty.buffer.Unpooled;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.BundleDelimiterPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Une session d'enregistrement : écrit les paquets clients reçus dans un .tmcpr temporaire
 * (sur disque au fil de l'eau), puis l'assemble en .mcpr à la sauvegarde.
 * Un fichier .meta.json voisin permet de récupérer l'enregistrement après un crash.
 * En pause, les paquets restent enregistrés mais leur horodatage est figé.
 */
public final class RecordingSession {
    public final ReplayMetadata meta = new ReplayMetadata();
    private final Path tmp;
    private final Path sidecar;
    private final DataOutputStream out;
    private final List<Marker> markers = new ArrayList<>();
    private final List<InventorySnapshot> inventories = new ArrayList<>();
    private final ItemStack[] previousHotbar = new ItemStack[9];
    private int previousSelected = -1;
    private java.util.UUID previousPlayer;
    private final long startMs = System.currentTimeMillis();
    private long pausedTotal = 0;
    private long pauseStart = -1;
    private long lastTs = 0;
    private boolean closed = false;

    public RecordingSession(Path tmpDir) throws IOException {
        Files.createDirectories(tmpDir);
        this.tmp = tmpDir.resolve(startMs + ".tmcpr");
        this.sidecar = tmpDir.resolve(startMs + ".meta.json");
        this.out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp), 1 << 16));
        meta.date = startMs;
        meta.blockStatePalette = dev.replayforge.format.RegistryPalette.capture();
        meta.itemPalette = dev.replayforge.format.RegistryPalette.captureItems();
    }

    private int timestamp() {
        long now = System.currentTimeMillis();
        long t = (pauseStart >= 0 ? pauseStart : now) - startMs - pausedTotal;
        if (t < lastTs) t = lastTs;
        lastTs = t;
        return (int) t;
    }

    public synchronized void pause() {
        if (pauseStart < 0) pauseStart = System.currentTimeMillis();
    }

    public synchronized void resume() {
        if (pauseStart >= 0) {
            pausedTotal += System.currentTimeMillis() - pauseStart;
            pauseStart = -1;
        }
    }

    public synchronized boolean isPaused() { return pauseStart >= 0; }

    /** Ajoute un marqueur à l'instant courant. Retourne le nombre de marqueurs après ajout. */
    public synchronized int addMarker(String name, double x, double y, double z, float yaw, float pitch) {
        String n = (name == null || name.isBlank()) ? "Marker " + (markers.size() + 1) : name;
        markers.add(new Marker(timestamp(), n, x, y, z, yaw, pitch));
        return markers.size();
    }

    /** Écrit les métadonnées à côté du .tmcpr pour une récupération après crash. */
    public synchronized void writeSidecar() {
        try {
            Files.writeString(sidecar, new Gson().toJson(meta), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    public synchronized void record(Packet<?> packet) throws IOException {
        if (closed || packet == null) return;
        // BundleDelimiterPacket is a transport-only marker consumed by Netty's
        // bundle pipeline. It is not a game-state packet and calling handle()
        // on it directly throws AssertionError during replay. The recorder is
        // installed before packet_handler, so it can observe these markers.
        if (packet instanceof BundleDelimiterPacket) return;
        if (packet instanceof ClientboundBundlePacket bundle) {
            for (Packet<?> sub : bundle.subPackets()) record(sub);
            return;
        }
        Integer id = ConnectionProtocol.PLAY.getPacketId(PacketFlow.CLIENTBOUND, packet);
        if (id == null) return;
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buf.writeVarInt(id);
            packet.write(buf);
            int len = buf.readableBytes();
            out.writeInt(timestamp());
            out.writeInt(len);
            buf.getBytes(buf.readerIndex(), out, len);
        } finally {
            buf.release();
        }
    }

    /** Capturer uniquement quand un slot ou la sélection change, au temps du replay. */
    public synchronized void recordInventory(LocalPlayer player) {
        if (closed || isPaused() || player == null) return;
        List<ItemStack> slots = new ArrayList<>(9);
        boolean changed = !player.getUUID().equals(previousPlayer)
                || player.getInventory().selected != previousSelected;
        for (int i = 0; i < 9; i++) {
            ItemStack now = player.getInventory().getItem(i);
            if (!ItemStack.matches(now, previousHotbar[i])) changed = true;
            slots.add(now.copy());
        }
        if (!changed) return;
        inventories.add(new InventorySnapshot(timestamp(), player.getUUID(), player.getInventory().selected, slots));
        previousPlayer = player.getUUID();
        previousSelected = player.getInventory().selected;
        for (int i = 0; i < 9; i++) previousHotbar[i] = slots.get(i);
    }

    /** Termine l'enregistrement et écrit l'archive .mcpr. */
    public synchronized void finish(Path target) throws IOException {
        if (closed) return;
        closed = true;
        out.close();
        meta.duration = lastTs;
        McprIO.write(tmp, meta, markers, inventories, target);
        Files.deleteIfExists(sidecar);
    }

    public synchronized void cancel() {
        if (closed) return;
        closed = true;
        try {
            out.close();
            Files.deleteIfExists(tmp);
            Files.deleteIfExists(sidecar);
        } catch (IOException ignored) {
        }
    }
}
