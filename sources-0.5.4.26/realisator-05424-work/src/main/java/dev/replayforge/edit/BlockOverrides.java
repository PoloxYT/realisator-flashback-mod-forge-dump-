package dev.replayforge.edit;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.Blocks;

import java.util.*;

/** Modifications locales du décor par keyframe, indépendantes des paquets enregistrés. */
public final class BlockOverrides {
    public record Frame(long time, Map<BlockPos, BlockState> changes) { }
    private static final NavigableMap<Long, Map<BlockPos, BlockState>> FRAMES = new TreeMap<>();
    private static final Map<BlockPos, BlockState> BASE = new HashMap<>();
    private static long lastApplied = -1;
    private BlockOverrides() {}
    public record State(NavigableMap<Long, Map<BlockPos, BlockState>> frames,
                        Map<BlockPos, BlockState> originals) {}
    public static State snapshot() {
        NavigableMap<Long, Map<BlockPos, BlockState>> frames = new TreeMap<>();
        FRAMES.forEach((time, changes) -> frames.put(time, new LinkedHashMap<>(changes)));
        return new State(frames, new HashMap<>(BASE));
    }
    public static void restore(State state) {
        FRAMES.clear(); BASE.clear();
        state.frames().forEach((time, changes) -> FRAMES.put(time, new LinkedHashMap<>(changes)));
        BASE.putAll(state.originals());
        lastApplied = -1;
        Timeline.touch();
    }
    public static void clear() { FRAMES.clear(); BASE.clear(); lastApplied = -1; Timeline.touch(); }
    public static List<Long> times() { return List.copyOf(FRAMES.navigableKeySet()); }
    public static Frame get(long t) {
        Map<BlockPos, BlockState> frame = FRAMES.get(t);
        return frame == null ? null : new Frame(t, Map.copyOf(frame));
    }
    public static void remove(long t) { FRAMES.remove(t); lastApplied = -1; Timeline.touch(); }
    public static void putAt(Frame k, long t) {
        if (k != null) FRAMES.put(t, new LinkedHashMap<>(k.changes()));
        lastApplied = -1;
        Timeline.touch();
    }
    public static void addEmpty(long t) { FRAMES.putIfAbsent(t, new LinkedHashMap<>()); Timeline.touch(); }
    public static void capture(Minecraft mc, BlockPos pos, BlockState after) {
        if (mc.level == null || !dev.replayforge.playback.ReplayManager.isReady()) return;
        BlockPos immutable = pos.immutable();
        BASE.putIfAbsent(immutable, mc.level.getBlockState(immutable));
        long now = dev.replayforge.playback.ReplayManager.timeMs();
        FRAMES.computeIfAbsent(now, k -> new LinkedHashMap<>()).put(immutable, after);
        Timeline.touch();
        apply(mc);
    }
    /** Applique l'état cumulé des keyframes au temps courant. */
    public static void apply(Minecraft mc) {
        if (mc.level == null) return;
        // After re-opening an edit sidecar, originals have to be reconstructed
        // from the replay's restored world before applying stored block edits.
        // Only touch loaded chunks, or missing ones would get air placeholders.
        if (BASE.isEmpty() && !FRAMES.isEmpty()) {
            for (Map<BlockPos, BlockState> changes : FRAMES.values()) {
                for (BlockPos pos : changes.keySet()) {
                    if (!BASE.containsKey(pos) && mc.level.hasChunkAt(pos))
                        BASE.put(pos, mc.level.getBlockState(pos));
                }
            }
        }
        if (BASE.isEmpty()) return;
        long t = dev.replayforge.playback.ReplayManager.timeMs();
        // Le client peut avoir reçu des paquets de bloc entre deux images : réappliquer l'override.
        Map<BlockPos, BlockState> target = new LinkedHashMap<>(BASE);
        for (Map<BlockPos, BlockState> change : FRAMES.headMap(t, true).values()) target.putAll(change);
        for (var en : target.entrySet()) {
            if (!mc.level.getBlockState(en.getKey()).equals(en.getValue()))
                mc.level.setBlock(en.getKey(), en.getValue(), 3);
        }
        lastApplied = t;
    }
}
